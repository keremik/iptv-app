package com.ipflix.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/* Bedienung im Player: links unten „Besetzung“, darunter Zeitleiste mit Zeiten, kleine Knöpfe und bei Serien die Folgen.
   Die Folgenreihe schaut unten nur hervor und fährt hoch, sobald man sie auswählt. Filme haben keine Folgenreihe, Live-TV
   auch keine Zeitleiste. Die Auswahl führt die Klasse selbst (kein Android-Fokus): die Tasten kommen aus MainActivity. */
@SuppressLint("ViewConstructor")
class PlayerUi(ctx: Context, private val host: Host) : FrameLayout(ctx) {
  interface Host {
    fun uiPosition(): Long; fun uiDuration(): Long; fun uiBuffered(): Long; fun uiPlaying(): Boolean
    fun uiSeek(ms: Long); fun uiAction(id: Int); fun uiEpisode(i: Int); fun uiPerson(i: Int); fun uiShown(on: Boolean)
  }
  class Card(val title: String, val sub: String, val img: String, val progress: Int, val current: Boolean)
  private enum class Row { BAR, PILL, ICONS, CARDS }

  companion object { const val RESTART = 1; const val TEXT = 2; const val AUDIO = 3; const val CHANNELS = 4 }

  var shown = false; private set
  // Auswahl liegt auf einem Knopf oder einer Karte (nicht auf der Zeitleiste): Pfeile und OK gehören dann der Bedienung
  val inButtons get() = shown && row != Row.BAR
  private var row = Row.BAR
  private var live = false
  private var episodes = listOf<Card>(); private var cast = listOf<Card>()
  private var epHead = "Folgen"
  private var showCast = false
  private var iconAt = 0; private var cardAt = 0
  private val cards get() = if (showCast) cast else episodes

  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
  private fun round(color: Int, r: Int) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(color) }
  private fun text(size: Float, bold: Boolean = false) = TextView(context).apply {
    setTextColor(Color.WHITE); textSize = size; includeFontPadding = false; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    if (bold) typeface = Typeface.DEFAULT_BOLD
    setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), 0x99000000.toInt())
  }

  private val side = dp(48)
  // Auf der Zeitleiste bleibt das Bild frei, nur ganz unten ein leichter Schatten, damit die weiße Schrift lesbar ist;
  // kräftiger erst, wenn die Reihe mit Folgen oder Besetzung offen ist
  private val shade = View(context)
  private var shadeRow: Boolean? = null
  private fun shade(cards: Boolean) {
    if (shadeRow == cards) return
    shadeRow = cards
    shade.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
      if (cards) intArrayOf(0x00000000, 0x99000000.toInt(), 0xD9000000.toInt()) else intArrayOf(0x00000000, 0x73000000))
    (shade.layoutParams as LayoutParams).let { it.height = dp(if (cards) 330 else 200); shade.layoutParams = it }
  }
  private val pausedIcon = ImageView(context).apply {
    setImageResource(R.drawable.pl_pause); background = round(0x99000000.toInt(), 60); setPadding(dp(22), dp(22), dp(22), dp(22)); visibility = GONE
  }
  private val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
  private val pill = LinearLayout(context).apply {
    gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(16), 0); contentDescription = "Besetzung"
    addView(ImageView(context).apply { setImageResource(R.drawable.pl_person) }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { rightMargin = dp(8) })
    addView(text(15f, true).apply { text = "Besetzung"; setShadowLayer(0f, 0f, 0f, 0) })
    setOnClickListener { row = Row.PILL; activate() }
  }
  private val posText = text(14f, true); private val durText = text(14f, true)
  private val bar = Bar(context)
  private val barRow = LinearLayout(context).apply {
    gravity = Gravity.CENTER_VERTICAL
    addView(posText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(12) })
    addView(bar, LinearLayout.LayoutParams(0, dp(28), 1f))
    addView(durText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(12) })
  }
  private class Icon(val id: Int, val label: String, val view: ImageView)
  private var icons = listOf<Icon>()
  private val iconRow = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
  private val iconLabel = text(15f)
  private val head = text(17f, true)
  private val lm = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
  private val list = RecyclerView(context).apply {
    layoutManager = lm; clipToPadding = false; clipChildren = false; setPadding(side, dp(4), side, 0); itemAnimator = null; isFocusable = false
  }

  init {
    clipChildren = false; visibility = GONE; alpha = 0f
    addView(shade, LayoutParams(LayoutParams.MATCH_PARENT, dp(330), Gravity.BOTTOM))
    addView(pausedIcon, LayoutParams(dp(84), dp(84), Gravity.CENTER))
    fun lp(h: Int, top: Int, w: Int = ViewGroup.LayoutParams.MATCH_PARENT) = LinearLayout.LayoutParams(w, h).apply { leftMargin = side; rightMargin = side; topMargin = dp(top) }
    panel.addView(pill, lp(dp(36), 0, ViewGroup.LayoutParams.WRAP_CONTENT))
    panel.addView(barRow, lp(dp(28), 12))
    panel.addView(iconRow, lp(dp(42), 6))
    panel.addView(head, lp(ViewGroup.LayoutParams.WRAP_CONTENT, 14))
    panel.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(166)).apply { topMargin = dp(8) })
    addView(panel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
    list.adapter = Cards()
    bar.onSeek = { f -> val d = host.uiDuration(); if (d > 0) { host.uiSeek((d * f).toLong()); tick.run() }; bump() }
  }

  // ---------- Inhalt ----------
  fun start(isLive: Boolean) {
    live = isLive; episodes = emptyList(); cast = emptyList(); showCast = false; row = Row.BAR; iconAt = 0; cardAt = 0
    icons = (if (live) listOf(Triple(CHANNELS, "Senderliste", R.drawable.pl_list)) else listOf(Triple(RESTART, "Von vorn", R.drawable.pl_restart)))
      .plus(listOf(Triple(TEXT, "Untertitel", R.drawable.pl_cc), Triple(AUDIO, if (live) "Ton und Schlaf-Timer" else "Ton, Tempo und Schlaf-Timer", R.drawable.pl_audio)))
      .map { (id, label, res) -> Icon(id, label, ImageView(context).apply {
        setImageResource(res); setPadding(dp(10), dp(10), dp(10), dp(10)); contentDescription = label
        setOnClickListener { row = Row.ICONS; iconAt = icons.indexOfFirst { x -> x.id == id }; activate() }
      }) }
    iconRow.removeAllViews()
    icons.forEachIndexed { i, x ->
      iconRow.addView(x.view, LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(12); if (i == 0) leftMargin = -dp(10) })
      if (i == 0) iconRow.addView(View(context).apply { setBackgroundColor(0x99FFFFFF.toInt()) }, LinearLayout.LayoutParams(dp(1), dp(16)).apply { rightMargin = dp(12) })
    }
    iconRow.addView(iconLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(6) })
    list.adapter?.notifyDataSetChanged(); isPaused = false
    paint()
  }
  fun setEpisodes(title: String, l: List<Card>) {
    val first = episodes.isEmpty()
    epHead = title; episodes = l
    if (first && !showCast) cardAt = maxOf(0, l.indexOfFirst { it.current })
    if (!showCast) { cardAt = cardAt.coerceIn(0, maxOf(0, l.size - 1)); list.adapter?.notifyDataSetChanged(); if (row != Row.CARDS) scrollTo(false) }
    paint()
  }
  fun setCast(l: List<Card>) { cast = l; if (showCast) list.adapter?.notifyDataSetChanged(); paint() }

  // ---------- Ein- und Ausblenden ----------
  private val hideTask = Runnable { autoHide() }
  private fun autoHide() { if (host.uiPlaying()) hide() else postDelayed(hideTask, 2000) }   // pausiert: Bedienung bleibt stehen
  private fun bump() { removeCallbacks(hideTask); postDelayed(hideTask, if (row == Row.CARDS) 12_000L else 5_000L) }
  private val tick: Runnable = object : Runnable {
    override fun run() {
      removeCallbacks(this)
      if (!shown) return
      if (!live) {
        val d = host.uiDuration(); val p = host.uiPosition()
        posText.text = time(p); durText.text = if (d > 0) time(d) else ""
        bar.set(if (d > 0) p.toFloat() / d else 0f, if (d > 0) host.uiBuffered().toFloat() / d else 0f)
      }
      postDelayed(this, 500)
    }
  }
  private fun time(ms: Long): String {
    val s = maxOf(0L, ms) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
  }
  fun show() {
    bump()
    if (!shown) { shown = true; visibility = VISIBLE; animate().cancel(); animate().alpha(1f).setDuration(160).start(); paint(); host.uiShown(true) }
    tick.run()
  }
  fun hide() {
    removeCallbacks(hideTask); removeCallbacks(tick)
    if (!shown) return
    shown = false; row = Row.BAR
    if (showCast) leaveCast() else { cardAt = maxOf(0, episodes.indexOfFirst { it.current }); scrollTo(false) }   // beim nächsten Öffnen wieder bei der laufenden Folge
    paint()
    animate().cancel(); animate().alpha(0f).setDuration(160).withEndAction { if (!shown) visibility = GONE }.start()
    host.uiShown(false)
  }
  private var isPaused = false
  fun paused(on: Boolean) { isPaused = on; paint() }
  // Platz, den die Bedienung unten braucht (Knöpfe wie „Nächste Folge“ und Hinweise stehen darüber)
  fun height(): Int = if (!shown) 0 else maxOf(0, height - (panel.top + restY() + (if (live) iconRow.top else barRow.top)))
  private fun restY() = if (hasRow() && row != Row.CARDS) list.height - dp(34) else 0
  private fun hasRow() = cards.isNotEmpty() && !live && (!showCast || row == Row.CARDS)

  // ---------- Auswahl ----------
  fun focusIcons() { show(); if (row != Row.ICONS) { row = Row.ICONS; iconAt = 0 }; paint() }
  fun focusTop() { show(); if (pill.visibility == VISIBLE) { row = Row.PILL; paint() } }
  // Pfeiltaste, solange die Auswahl auf Knöpfen oder Karten liegt
  fun move(dir: Int) {
    when (dir) {
      View.FOCUS_LEFT -> if (row == Row.ICONS) iconAt = maxOf(0, iconAt - 1) else if (row == Row.CARDS && cardAt > 0) { cardAt--; scrollTo(true) }
      View.FOCUS_RIGHT -> if (row == Row.ICONS) iconAt = minOf(icons.size - 1, iconAt + 1) else if (row == Row.CARDS && cardAt < cards.size - 1) { cardAt++; scrollTo(true) }
      View.FOCUS_UP -> when (row) {
        Row.CARDS -> if (showCast) { row = Row.PILL; leaveCast() } else row = Row.ICONS
        Row.ICONS -> if (live) return hide() else row = Row.BAR
        else -> {}
      }
      View.FOCUS_DOWN -> when (row) {
        Row.PILL -> row = Row.BAR
        Row.ICONS -> if (episodes.isNotEmpty() && !live) { row = Row.CARDS; scrollTo(false) }
        else -> {}
      }
    }
    show(); paint()
  }
  // Zurück: aus der Besetzung nur einen Schritt zurück; sonst Bedienung ausblenden
  fun back() { if (row == Row.CARDS && showCast) move(View.FOCUS_UP) else hide() }
  fun activate() {
    show()
    when (row) {
      Row.PILL -> { showCast = true; cardAt = 0; row = Row.CARDS; list.adapter?.notifyDataSetChanged(); list.scrollToPosition(0); bump(); paint() }
      Row.ICONS -> icons.getOrNull(iconAt)?.let { host.uiAction(it.id) }
      Row.CARDS -> { val i = cardAt; if (i in cards.indices) { if (showCast) host.uiPerson(i) else if (episodes[i].current) hide() else host.uiEpisode(i) } }
      Row.BAR -> {}
    }
  }
  private fun leaveCast() {
    if (!showCast) return
    showCast = false; cardAt = maxOf(0, episodes.indexOfFirst { it.current }); list.adapter?.notifyDataSetChanged(); scrollTo(false)
  }
  private fun scrollTo(smooth: Boolean) {
    if (!smooth) { lm.scrollToPositionWithOffset(cardAt, 0); return }
    lm.startSmoothScroll(object : LinearSmoothScroller(context) { override fun getHorizontalSnapPreference() = SNAP_TO_START }.apply { targetPosition = cardAt })
  }
  private var slide: ValueAnimator? = null
  private fun paint() {
    shade(row == Row.CARDS)
    pausedIcon.visibility = if (isPaused && !live && row != Row.CARDS) VISIBLE else GONE   // nicht über der Zeitleiste
    pill.visibility = if (cast.isNotEmpty() && !live) VISIBLE else GONE
    val pOn = row == Row.PILL
    pill.background = round(if (pOn) Color.WHITE else 0xB3202020.toInt(), 18)
    (pill.getChildAt(1) as TextView).setTextColor(if (pOn) Color.BLACK else Color.WHITE)
    (pill.getChildAt(0) as ImageView).setColorFilter(if (pOn) Color.BLACK else Color.WHITE)
    barRow.visibility = if (live) GONE else VISIBLE
    bar.strong = row == Row.BAR; bar.invalidate()
    icons.forEachIndexed { i, x ->
      val on = row == Row.ICONS && i == iconAt
      x.view.background = if (on) round(Color.WHITE, 21) else null
      x.view.setColorFilter(if (on) Color.BLACK else Color.WHITE)
    }
    iconLabel.text = if (row == Row.ICONS) icons.getOrNull(iconAt)?.label ?: "" else ""
    val r = hasRow()
    head.text = if (showCast) "Besetzung" else epHead
    head.visibility = if (r) VISIBLE else GONE; list.visibility = if (r) VISIBLE else GONE
    panel.setPadding(0, 0, 0, if (!r) dp(34) else if (row == Row.CARDS) dp(18) else 0)
    for (i in 0 until list.childCount) (list.getChildViewHolder(list.getChildAt(i)) as? Holder)?.mark()
    post {
      val to = restY().toFloat()
      slide?.cancel()
      if (!shown || alpha < 0.5f) panel.translationY = to
      else if (panel.translationY != to) slide = ValueAnimator.ofFloat(panel.translationY, to).apply { duration = 200; addUpdateListener { panel.translationY = it.animatedValue as Float }; start() }
    }
  }

  // ---------- Karten ----------
  private inner class Holder(val v: LinearLayout, val pic: ImageView, val frame: FrameLayout, val prog: View, val tag: TextView, val a: TextView, val b: TextView) : RecyclerView.ViewHolder(v) {
    fun mark() {
      val on = row == Row.CARDS && bindingAdapterPosition == cardAt
      frame.foreground = if (on) GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setStroke(dp(3), Color.WHITE) } else null
      a.alpha = if (on) 1f else 0.85f
    }
  }
  private inner class Cards : RecyclerView.Adapter<Holder>() {
    override fun getItemCount() = cards.size
    override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
      val pic = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
      val prog = View(context).apply { setBackgroundColor(0xFFE50914.toInt()) }
      val tag = text(12f, true).apply { background = round(0xCC000000.toInt(), 4); setPadding(dp(7), dp(4), dp(7), dp(4)) }
      val frame = FrameLayout(context).apply {
        background = round(0xFF2B2B2B.toInt(), 8)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(8).toFloat()) } }
        addView(pic, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(tag, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(8), 0, 0) })
        addView(prog, LayoutParams(0, dp(4), Gravity.BOTTOM or Gravity.START))
      }
      val a = text(14f, true); val b = text(13f).apply { setTextColor(0xFFC8C8C8.toInt()) }
      val v = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(frame); addView(a, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) })
      }
      return Holder(v, pic, frame, prog, tag, a, b)
    }
    override fun onBindViewHolder(h: Holder, i: Int) {
      val c = cards[i]; val w = dp(if (showCast) 124 else 196)
      h.v.layoutParams = RecyclerView.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(12) }
      h.frame.layoutParams = LinearLayout.LayoutParams(w, dp(110))
      h.a.text = c.title; h.b.text = c.sub; h.b.visibility = if (c.sub.isEmpty()) GONE else VISIBLE
      h.tag.text = "Läuft gerade"; h.tag.visibility = if (c.current) VISIBLE else GONE
      h.prog.layoutParams = (h.prog.layoutParams as LayoutParams).apply { width = w * c.progress.coerceIn(0, 100) / 100 }
      h.v.contentDescription = c.title
      h.v.setOnClickListener { val p = h.bindingAdapterPosition; if (p >= 0) { row = Row.CARDS; cardAt = p; activate() } }
      load(h.pic, c.img); h.mark()
    }
  }

  // ---------- Bilder ----------
  private val pool = Executors.newFixedThreadPool(2) { r -> Thread(r).apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
  private val memory = object : LruCache<String, Bitmap>(10 * 1024 * 1024) { override fun sizeOf(k: String, b: Bitmap) = b.byteCount }
  private fun load(v: ImageView, url: String) {
    v.setImageDrawable(null); v.tag = url
    if (url.isEmpty()) return
    memory.get(url)?.let { v.setImageBitmap(it); return }
    try {
      pool.execute {
        if (v.tag != url) return@execute       // inzwischen weitergeblättert
        val b = try { fetch(url) } catch (e: Throwable) { null } ?: return@execute
        memory.put(url, b)
        post { if (v.tag == url) v.setImageBitmap(b) }
      }
    } catch (e: Exception) {}
  }
  private fun fetch(url: String): Bitmap? {
    var u = URL(url)
    for (hop in 0..4) {
      if (u.protocol != "http" && u.protocol != "https") return null
      val c = u.openConnection() as HttpURLConnection
      try {
        c.instanceFollowRedirects = false; c.useCaches = true; c.connectTimeout = 6000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", MainActivity.UA)
        val code = c.responseCode
        if (code in 300..399) { u = URL(u, c.getHeaderField("Location") ?: return null); continue }
        if (code != 200 || c.contentLength > 6_000_000) return null
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384)
        c.inputStream.use { s -> while (true) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > 6_000_000) return null } }
        val raw = out.toByteArray()
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, o)
        o.inSampleSize = 1; while (o.outWidth / (o.inSampleSize * 2) >= dp(196)) o.inSampleSize *= 2
        o.inJustDecodeBounds = false; o.inPreferredConfig = Bitmap.Config.RGB_565
        return BitmapFactory.decodeByteArray(raw, 0, raw.size, o)
      } finally { c.disconnect() }
    }
    return null
  }
  fun close() { try { pool.shutdownNow() } catch (e: Exception) {} }

  // Zeitleiste: weiß mit rundem Knopf
  private class Bar(ctx: Context) : View(ctx) {
    var strong = true; var onSeek: (Float) -> Unit = {}
    private var played = 0f; private var loaded = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    fun set(p: Float, b: Float) { played = p.coerceIn(0f, 1f); loaded = b.coerceIn(0f, 1f); invalidate() }
    override fun onDraw(c: Canvas) {
      val y = height / 2f; val h = 2.5f * d; val k = (if (strong) 8f else 5f) * d; val l = k; val w = width - 2 * k
      fun line(f: Float, color: Int) { paint.color = color; c.drawRoundRect(l, y - h, l + w * f, y + h, h, h, paint) }
      line(1f, 0x59FFFFFF); line(maxOf(played, loaded), 0x59FFFFFF); line(played, Color.WHITE)
      paint.color = Color.WHITE; c.drawCircle(l + w * played, y, k, paint)
    }
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
      if (e.actionMasked == MotionEvent.ACTION_UP) onSeek((e.x / width).coerceIn(0f, 1f))
      return true
    }
  }
}
