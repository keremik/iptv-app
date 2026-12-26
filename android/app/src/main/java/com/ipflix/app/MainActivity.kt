package com.ipflix.app

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.http.HttpResponseCache
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

// Die komplette Oberflaeche laeuft in einer WebView (dieselbe, getestete App).
// Nur die Wiedergabe uebernimmt ein nativer Player (ExoPlayer), damit auch
// mkv, Live-TS und HLS fluessig laufen. Der Stream geht direkt an den Anbieter.
@UnstableApi
class MainActivity : AppCompatActivity() {

  private lateinit var root: FrameLayout
  private lateinit var webView: WebView
  private lateinit var overlay: FrameLayout
  private lateinit var playerView: PlayerView
  private lateinit var titleView: TextView
  private lateinit var subtitleView: TextView
  private lateinit var infoBar: View
  private lateinit var ui: PlayerUi
  private var player: ExoPlayer? = null
  private lateinit var assetLoader: WebViewAssetLoader
  private val main = Handler(Looper.getMainLooper())

  private var isLive = false
  // Senderliste im Player (Live): Namen, aktuelle Position, vorheriger Sender
  private lateinit var chanPanel: LinearLayout
  private lateinit var chanList: android.widget.ListView
  private var chanItems = listOf<String>()
  private var chanHasPrev = false
  private var chanIdx = 0
  private var digits = ""
  private var swallowOkUp = false
  // eigenes Menü für Untertitel/Tonspur (das Menü des Players blieb hängen, wenn sich die Leiste ausblendete)
  private lateinit var trackPanel: LinearLayout
  private lateinit var trackTitle: TextView
  private lateinit var trackList: android.widget.ListView
  private var trackActions = listOf<() -> Unit>()
  // nächste Folge: Hinweis mit Countdown in den letzten Sekunden
  private var nextLabel = ""; private var nextHead = "Nächste Folge"
  private lateinit var nextView: TextView
  private lateinit var nextFill: android.graphics.drawable.ClipDrawable
  private var nextDismissed = false
  // Intro überspringen (gelernt): Zeitfenster der Serie in ms
  private lateinit var introView: TextView
  private var introS = 0L; private var introE = 0L; private var introDismissed = false
  private var skipFromMs = -1L
  private var skipTo = -1L          // Ziel des laufenden Spulens; gesprungen wird erst, wenn kurz keine Taste mehr kommt
  // Schlaf-Timer: Ende als uptimeMillis (0 = aus)
  private var sleepAt = 0L
  private var sleepWarned = false
  // Ausfallsicherheit: Adressen dieses Senders (HLS, TS), Wiederholversuche, Hänger-Erkennung
  private var urls = listOf<String>()
  private var urlIdx = 0
  private var attempts = 0
  private var authRetry = false
  private var stallSince = 0L
  private var lastBuffered = 0L
  private var lastProgress = 0L
  private var bufStart = 0L
  @Volatile private var lastBytesAt = 0L
  @Volatile private var bytesTotal = 0L
  // Messung der tatsächlichen Stream-Qualität (Live): Auflösung, Bildrate, Datenrate, Hänger
  private var qUrl = ""; private var qT0 = 0L; private var qB0 = 0L; private var qF0 = -1L; private var qD0 = 0
  private var qStalls = 0; private var qReady = false; private var qToken = -1
  private lateinit var qualityView: TextView
  private var loadStartAt = 0L
  private var retryTask: Runnable? = null
  private lateinit var statusView: TextView
  // Bildwiederholrate an die Sendung anpassen (50 Hz für Fernsehen, 24 Hz für Filme)
  private var afrEnabled = true
  @Volatile private var syncSink: SyncSink? = null
  private val syncMeter = SyncMeter { syncSink }
  private var avOffsetMs = 0
  private var subScale = 1f
  private fun applySubSize() {
    try { playerView.subtitleView?.setFractionalTextSize(androidx.media3.ui.SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subScale) } catch (e: Exception) {}
  }
  // Aussehen der Untertitel (Einstellungen): Farbe und Hintergrund; beides leer = Vorgabe des Fernsehers
  private var subColor = ""; private var subBack = ""
  private fun applySubStyle() {
    val v = try { playerView.subtitleView } catch (e: Exception) { null } ?: return
    if (subColor.isEmpty() && subBack.isEmpty()) { v.setApplyEmbeddedStyles(true); v.setUserDefaultStyle(); applySubSize(); return }
    val std = androidx.media3.ui.CaptionStyleCompat.DEFAULT
    val fg = try { if (subColor.isEmpty()) std.foregroundColor else Color.parseColor(subColor) } catch (e: Exception) { std.foregroundColor }
    val bg = when (subBack) { "outline", "shadow" -> Color.TRANSPARENT; "box" -> 0x99000000.toInt(); else -> Color.BLACK }
    val edge = when (subBack) { "outline" -> androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE; "shadow" -> androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW; else -> androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE }
    v.setApplyEmbeddedStyles(false)   // sonst gewinnt die Farbe aus der Datei
    v.setStyle(androidx.media3.ui.CaptionStyleCompat(fg, bg, Color.TRANSPARENT, edge, Color.BLACK, null))
    applySubSize()
  }
  // Gemerkte Ton- und Untertitelwahl der Serie (null = keine). Wird gesetzt, sobald die Spuren der Folge bekannt sind.
  private class Want(val lang: String?, val label: String?, val ch: Int, val idx: Int, val off: Boolean)
  private var wantAudio: Want? = null; private var wantText: Want? = null
  private fun parseWant(o: org.json.JSONObject?): Want? = if (o == null) null else Want(
    if (o.isNull("l")) null else o.optString("l").ifEmpty { null }, if (o.isNull("n")) null else o.optString("n").ifEmpty { null },
    o.optInt("c", 0), o.optInt("i", -1), o.optBoolean("off", false))
  private fun applyWants() {
    wantAudio?.let { if (applyWant(C.TRACK_TYPE_AUDIO, it)) wantAudio = null }
    wantText?.let { if (applyWant(C.TRACK_TYPE_TEXT, it)) wantText = null }
  }
  // true = erledigt (auch wenn diese Folge keine passende Spur hat), false = Spuren noch nicht bekannt
  private fun applyWant(type: Int, w: Want): Boolean {
    val p = player ?: return true
    if (p.currentTracks.groups.isEmpty()) return false
    if (w.off) {
      p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverridesOfType(type).setTrackTypeDisabled(type, true).build()
      return true
    }
    var best: androidx.media3.common.TrackSelectionOverride? = null; var bestScore = 0; var n = 0
    for (g in p.currentTracks.groups) {
      if (g.type != type) continue
      for (i in 0 until g.length) {
        if (!g.isTrackSupported(i)) continue
        val f = g.getTrackFormat(i); val at = n++
        val sameLabel = !w.label.isNullOrEmpty() && w.label == f.label
        // gleiche Sprache ist Bedingung; ohne Sprachangabe entscheidet der Name, sonst der Platz in der Liste
        val score = when {
          !w.lang.isNullOrEmpty() && w.lang != "und" -> if (w.lang == f.language) 10 else 0
          sameLabel -> 10
          w.label.isNullOrEmpty() && f.label.isNullOrEmpty() && (f.language.isNullOrEmpty() || f.language == "und") && at == w.idx -> 10
          else -> 0
        }
        if (score == 0) continue
        val s = score + (if (sameLabel) 4 else 0) + (if (w.ch > 0 && w.ch == f.channelCount) 2 else 0) + (if (at == w.idx) 1 else 0)
        if (s > bestScore) { bestScore = s; best = androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, i) }
      }
    }
    best?.let { p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false).setOverrideForType(it).build() }
    return true
  }
  // Auswahl im Player: der Oberfläche melden, sie merkt sie je Serie
  private fun tellTrack(type: Int, f: androidx.media3.common.Format?, idx: Int) {
    if (isLive) return
    val o = org.json.JSONObject()
    if (f == null) o.put("off", true) else o.put("l", f.language ?: "").put("n", f.label ?: "").put("c", maxOf(0, f.channelCount)).put("i", idx)
    runJs("window.__player&&__player.track&&__player.track('${if (type == C.TRACK_TYPE_TEXT) "t" else "a"}',$o,$shownSeq)")
  }
  private var syncTest = false
  // "Schaust du noch?": nach langer Zeit ohne Tastendruck nachfragen (spart Daten und die Anbieter-Verbindung)
  private var lastInputAt = SystemClock.uptimeMillis()
  private var stillAsk = false
  private var stillAfterMs = 3 * 3600_000L
  private val stillTick: Runnable = object : Runnable {
    override fun run() {
      main.postDelayed(this, 30_000)
      if (overlay.visibility != View.VISIBLE || syncTest) return
      val p = player ?: return
      val idle = SystemClock.uptimeMillis() - lastInputAt
      if (!stillAsk && p.playWhenReady && idle > stillAfterMs) {
        stillAsk = true
        // Live: Verbindung freigeben; Film: anhalten
        if (isLive) { reportQuality(true); qReady = false; qToken = -1; main.removeCallbacks(watchdog); retryTask?.let { main.removeCallbacks(it) }; retryTask = null; p.stop() } else p.pause()
        showStatus("Schaust du noch?\nOK = weiterschauen  ·  Zurück = beenden")
      } else if (stillAsk && idle > stillAfterMs + 10 * 60_000L) {
        // keine Antwort: Player schließen
        stillAsk = false; showStatus(null); reportTime(); hidePlayer(); runJs("window.__player&&__player.back&&__player.back()")
      }
    }
  }
  private fun stillAnswer(go: Boolean) {
    stillAsk = false; showStatus(null)
    val p = player ?: return
    if (!go) { reportTime(); hidePlayer(); runJs("window.__player&&__player.back&&__player.back()"); return }
    if (isLive) { reload(play = true); main.removeCallbacks(watchdog); main.postDelayed(watchdog, 1000) } else p.play()
  }
  @Volatile private var playSeq = 0
  private var shownSeq = 0
  // ---------- Eingebauter Browser (z. B. YouTube-Suche nach einem Trailer) ----------
  private var browser: WebView? = null
  // Fernbedienung für die Seite (Videos umrahmen, OK spielt im Vollbild): assets/web/ytnav.js
  private val ytNav: String by lazy { try { assets.open("web/ytnav.js").bufferedReader().use { it.readText() } } catch (e: Exception) { "" } }
  private var browserKeyAt = 0L
  private var browserPending = false   // Taste wird gerade von ytnav.js verarbeitet: gehaltene Taste nicht stauen
  // noch keine Taste im Browser gedrückt: eine von der Seite selbst geöffnete Bildschirmtastatur wieder schließen
  private var browserTouched = false
  private fun injectNav(view: WebView) {
    if (ytNav.isNotEmpty()) try { view.evaluateJavascript(ytNav, null) } catch (e: Exception) {}
    // Setzt die Seite den Fokus ins Suchfeld und öffnet die Tastatur, landen alle Pfeiltasten in der Tastatur
    // (man kann dann nur den Suchtext ändern, aber keine Videos auswählen). Bis zum ersten Tastendruck schließen.
    if (!browserTouched && view === browser) try {
      (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
        .hideSoftInputFromWindow(view.windowToken, 0)
    } catch (e: Exception) {}
  }
  private fun openBrowser(url: String) {
    if (!url.startsWith("https://") && !url.startsWith("http://")) return
    closeBrowser()
    browserTouched = false
    browserPending = false
    val b = WebView(this)
    b.settings.apply {
      javaScriptEnabled = true; domStorageEnabled = true
      mediaPlaybackRequiresUserGesture = false
      setSupportMultipleWindows(false)
    }
    b.setBackgroundColor(Color.BLACK)
    b.webChromeClient = WebChromeClient()
    b.webViewClient = object : WebViewClient() {
      // nur Webseiten im Browser; App-Links (intent:, vnd.youtube:) nicht öffnen, damit IPFLIX vorne bleibt
      override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val sch = request.url.scheme ?: ""
        return !(sch == "https" || sch == "http")
      }
      override fun onPageCommitVisible(view: WebView, url: String) { injectNav(view) }
      override fun onPageFinished(view: WebView, url: String) { injectNav(view) }
      override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
        main.post { if (browser === view) { browser = null; try { root.removeView(view); view.destroy() } catch (e: Exception) {} ; webView.requestFocus() } }
        return true
      }
    }
    root.addView(b, matchParent())
    b.bringToFront()
    browser = b
    b.isFocusable = true; b.isFocusableInTouchMode = true
    b.requestFocus()
    b.loadUrl(url)
  }
  private fun closeBrowser() {
    val b = browser ?: return
    browser = null
    try { b.loadUrl("about:blank"); root.removeView(b); b.destroy() } catch (e: Exception) {}
    webView.requestFocus()
    runJs("window.__player&&__player.browserClosed&&__player.browserClosed()")
  }
  // ---------- Senderstatus (Ampel) ----------
  private val probeExec = java.util.concurrent.Executors.newSingleThreadExecutor()
  @Volatile private var probeConn: HttpURLConnection? = null
  @Volatile private var playerOpen = false
  private fun doProbe(target: String): String {
    val t0 = SystemClock.uptimeMillis()
    var ttfb = -1L; var bytes = 0L; var maxGap = 0L; var code = 0; var first = 0L; var last = 0L
    var conn: HttpURLConnection? = null
    try {
      if (playerOpen) return "{\"skip\":true}"
      conn = (URL(target).openConnection() as HttpURLConnection).apply {
        connectTimeout = 5000; readTimeout = 3000; instanceFollowRedirects = true
        setRequestProperty("User-Agent", UA)
      }
      probeConn = conn
      if (playerOpen) return "{\"skip\":true}"   // Player ging genau jetzt auf: keine zweite Verbindung öffnen
      code = conn.responseCode
      if (code in 200..299) {
        val ins = conn.inputStream
        val buf = ByteArray(16 * 1024)
        while (!playerOpen) {
          val n = ins.read(buf)
          if (n < 0) break
          val now = SystemClock.uptimeMillis()
          if (ttfb < 0) { ttfb = now - t0; first = now } else maxGap = maxOf(maxGap, now - last)
          last = now; bytes += n
          if (now - first > 4000 || bytes > 8_000_000) break
        }
      }
    } catch (e: Exception) {
      if (last > 0) maxGap = maxOf(maxGap, SystemClock.uptimeMillis() - last)
    } finally {
      try { conn?.disconnect() } catch (e: Exception) {}
      probeConn = null
    }
    if (playerOpen) return "{\"skip\":true}"
    val secs = if (last > first) (last - first) / 1000.0 else 0.0
    val kbps = if (secs > 0.5) (bytes * 8 / 1000.0 / secs).toInt() else 0
    return "{\"code\":$code,\"ttfb\":$ttfb,\"bytes\":$bytes,\"gap\":$maxGap,\"kbps\":$kbps}"
  }
  private fun setAvOffset(ms: Int) { avOffsetMs = ms.coerceIn(-500, 500); syncSink?.offsetUs = avOffsetMs * 1000L }
  private fun offsetText(ms: Int) = when { ms > 0 -> "Ton $ms ms später"; ms < 0 -> "Ton ${-ms} ms früher"; else -> "Ton unverändert (0 ms)" }
  private fun startSyncTest() {
    showPlayer("asset:///synctest.ts", false, "Ton-Test", 0, "")
    syncTest = true
    syncMeter.active = true
    player?.repeatMode = Player.REPEAT_MODE_ONE
    showSyncInfo()
    main.postDelayed(syncTick, 3000)
  }
  private val syncTick: Runnable = object : Runnable {
    override fun run() { if (!syncTest) return; showSyncInfo(); main.postDelayed(this, 3000) }
  }
  private fun showSyncInfo() {
    qualityView.visibility = View.VISIBLE
    qualityView.text = "◀ ▶ 10 ms · ▲ ▼ 50 ms · OK = 0 · Zurück = speichern\n" + (syncMeter.last.ifEmpty { "Messung läuft …" })
    titleView.text = "Ton-Test: " + offsetText(avOffsetMs)
    showInfo(0)
  }
  private var origModeId = 0
  private var modeChanged = false
  private var fpsToken = -1
  // Doppelklick links/rechts: 10 Sekunden springen (wie bei Netflix)
  private lateinit var skipView: TextView
  private var skipDir = 0
  private var lastTap = 0L
  private var skipActive = false
  private var skipSum = 0
  private var playToken = 0

  @SuppressLint("SetJavaScriptEnabled")
  override fun onCreate(saved: Bundle?) {
    super.onCreate(saved)
    // Zwischenspeicher fuer Bilder (Poster/Logos), damit sie nicht jedes Mal neu geladen werden
    try { HttpResponseCache.install(File(cacheDir, "http"), 30L * 1024 * 1024) } catch (e: Exception) {}
    // Der Zwischenspeicher gilt sonst für jede Verbindung der App, auch für den Player: Ein Live-Sender (eine einzige,
    // endlose Antwort) landete vollständig auf dem Gerätespeicher, mehrere GB je Stunde. Nur Bilder schalten ihn ein.
    try { URL("http://localhost/").openConnection().defaultUseCaches = false } catch (e: Exception) {}
    // Speicher schonen: sind die Zwischenspeicher zusammen über 150 MB gewachsen, beim Start aufräumen
    Thread { try { if (dirSize(cacheDir) > 150L * 1024 * 1024) main.post { clearCaches() } } catch (e: Exception) {} }.start()
    assetLoader = WebViewAssetLoader.Builder()
      .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
      .build()
    root = FrameLayout(this)

    webView = WebView(this)
    webView.settings.apply {
      javaScriptEnabled = true
      domStorageEnabled = true
      databaseEnabled = true
      mediaPlaybackRequiresUserGesture = false
      cacheMode = WebSettings.LOAD_DEFAULT
      allowFileAccess = true
      allowContentAccess = true
      mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
    }
    webView.webViewClient = object : WebViewClient() {
      // Die Oberflaeche bleibt in der App; echte Links (z. B. App Store) oeffnen extern,
      // damit ein versehentlicher Klick die App nicht ersetzt.
      override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (request.url.host == WebViewAssetLoader.DEFAULT_DOMAIN) return false
        val scheme = request.url.scheme ?: ""
        if (scheme == "http" || scheme == "https") {
          try { startActivity(Intent(Intent.ACTION_VIEW, request.url)) } catch (e: Exception) {}
          return true
        }
        return false
      }

      // Die Oberflaeche liegt unter https://appassets.androidplatform.net/assets/web/ (eigene, sichere Adresse).
      // /proxy?u=... holt Daten und Bilder direkt beim Anbieter des Nutzers, ohne fremden Server.
      override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        if (url.host == WebViewAssetLoader.DEFAULT_DOMAIN && url.path == "/proxy") {
          val target = url.getQueryParameter("u") ?: return textResponse(400, "Adresse fehlt")
          return proxyFetch(target)
        }
        return assetLoader.shouldInterceptRequest(url)
      }

      // Beendet Android die Oberfläche (z. B. Speicher knapp), nicht die ganze App abstürzen lassen,
      // sondern die Oberfläche neu aufbauen.
      override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
        android.util.Log.w("IPFLIX", "Oberfläche beendet (crash=${detail.didCrash()}), baue neu auf")
        try { root.removeView(view); view.destroy() } catch (e: Exception) {}
        // stürzt sie sofort wieder ab, nicht endlos neu starten
        val now = SystemClock.elapsedRealtime()
        val again = now - lastUiGone < 20000
        lastUiGone = now
        main.post { if (again) finish() else recreate() }
        return true
      }
    }
    webView.webChromeClient = WebChromeClient()
    webView.setBackgroundColor(Color.BLACK)
    webView.overScrollMode = View.OVER_SCROLL_NEVER   // kein Überzieh-Glühen, spart Zeichenaufwand
    webView.addJavascriptInterface(Bridge(), "NativePlayer")
    root.addView(webView, matchParent())

    // Puffer für flüssige Wiedergabe: schneller Start (1,5 s), danach bis 50 s vorladen; nach einem Hänger 3 s sammeln
    // Live braucht einen Vorlauf-Polster wie bei TiviMate/VLC: Start nach 2,5 s, nach einem Aussetzer 5 s sammeln.
    // Filme starten weiter nach 1 s.
    // Vorpuffer nach Arbeitsspeicher: 4K-Filme brauchen viel (60 Mbit/s = 7,5 MB je Sekunde). Beim Stick
    // (Grenze ca. 512 MB) rund 200 MB = 30 s 4K. Filme starten nach 2,5 s Vorlauf, nach einem Hänger erst bei 5 s.
    val bufBytes = (Runtime.getRuntime().maxMemory() * 2 / 5).coerceIn(64L * 1024 * 1024, 220L * 1024 * 1024).toInt()
    val loadControl = object : DefaultLoadControl(
      androidx.media3.exoplayer.upstream.DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
      30_000, 60_000, 2_500, 5_000, bufBytes, false, 0, false) {
      override fun shouldStartPlayback(timeline: androidx.media3.common.Timeline,
                                       id: androidx.media3.exoplayer.source.MediaSource.MediaPeriodId,
                                       bufferedDurationUs: Long, playbackSpeed: Float, rebuffering: Boolean,
                                       targetLiveOffsetUs: Long): Boolean {
        if (!isLive) return super.shouldStartPlayback(timeline, id, bufferedDurationUs, playbackSpeed, rebuffering, targetLiveOffsetUs)
        return bufferedDurationUs >= (if (rebuffering) LIVE_REBUFFER_US else LIVE_START_US)
      }
    }
    // Beste Qualität von Anfang an: hohe Startschätzung der Bandbreite statt mit der kleinsten Stufe zu beginnen
    val meter = DefaultBandwidthMeter.Builder(this).setInitialBitrateEstimate(25_000_000L).build()
    // Bei Streams mit mehreren Stufen (HLS): schneller hoch auf die beste Stufe (5 s statt 10 s),
    // mehr der gemessenen Bandbreite nutzen (85 % statt 70 %), nur bei echtem Engpass herunter.
    val adaptive = androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection.Factory(5_000, 25_000, 25_000, 0.85f)
    val selector = DefaultTrackSelector(this, adaptive).apply {
      setParameters(buildUponParameters()
        // keine Begrenzung auf die aktuelle Bildschirmauflösung: immer die höchste Stufe, die der Decoder schafft
        .clearViewportSizeConstraints()
        .setExceedRendererCapabilitiesIfNecessary(true))
    }
    // Hardware-Decoder zuerst, bei Problemen automatisch auf einen anderen Decoder ausweichen
    val renderers = object : DefaultRenderersFactory(this) {
      // Ton-Uhr mit einstellbarem Versatz (Einstellungen → Ton-Versatz)
      override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink? =
        super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)?.let { SyncSink(it).also { s -> s.offsetUs = avOffsetMs * 1000L; syncSink = s } }
    }.setEnableDecoderFallback(true)
    player = ExoPlayer.Builder(this, renderers).setMediaSourceFactory(mediaSourceFactory())
      .setLoadControl(loadControl).setBandwidthMeter(meter).setTrackSelector(selector)
      .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build().also {
      it.addListener(playerListener)
      it.setVideoFrameMetadataListener(syncMeter)
      // Sauberer Ton-Fokus: bei Anrufen/anderem Ton automatisch pausieren.
      it.setAudioAttributes(
        AudioAttributes.Builder()
          .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
          .setUsage(C.USAGE_MEDIA).build(),
        true)
      it.setHandleAudioBecomingNoisy(true)
      // Untertitel nie automatisch (auch nicht, wenn die Datei sie als "Standard" markiert); erzwungene bleiben
      it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
        .setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
      // WLAN-Energiesparen während der Wiedergabe aus (sonst Datenlücken = Hänger), Gerät bleibt wach
      it.setWakeMode(C.WAKE_MODE_NETWORK)
    }
    playerView = PlayerView(this).apply {
      player = this@MainActivity.player
      useController = false                // eigene Bedienung: PlayerUi
      resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
      setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
      setBackgroundColor(Color.BLACK)
      isFocusable = true
      isFocusableInTouchMode = true
      // requestFocus() soll den Player selbst auswählen, nicht irgendeinen Knopf (sonst landete die Auswahl auf dem Zahnrad)
      descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
    }
    overlay = FrameLayout(this).apply {
      visibility = View.GONE
      setBackgroundColor(Color.BLACK)
    }
    overlay.addView(playerView, matchParent())
    ui = PlayerUi(this, uiHost)

    val bar = LinearLayout(this).apply {
      visibility = View.GONE
      orientation = LinearLayout.VERTICAL
      setPadding(dp(48), dp(30), dp(48), dp(56))
      background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x99000000.toInt(), 0x00000000))
    }
    fun line(size: Float, color: Int, bold: Boolean) = TextView(this).apply {
      setTextColor(color); textSize = size; if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
      setShadowLayer(dp(2).toFloat(), 0f, dp(1).toFloat(), 0x99000000.toInt())
    }
    titleView = line(28f, Color.WHITE, true)
    subtitleView = line(16f, Color.WHITE, true).apply { visibility = View.GONE }
    qualityView = line(13f, 0xFFC8C8C8.toInt(), false).apply { visibility = View.GONE }
    bar.addView(titleView)
    bar.addView(subtitleView)
    bar.addView(qualityView)
    overlay.addView(bar, FrameLayout.LayoutParams(
      ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
    overlay.addView(ui, matchParent())
    skipView = TextView(this).apply {
      setTextColor(Color.WHITE); textSize = 24f
      setPadding(dp(26), dp(14), dp(26), dp(14))
      background = GradientDrawable().apply { cornerRadius = dp(40).toFloat(); setColor(0xA6000000.toInt()) }
      visibility = View.GONE
    }
    overlay.addView(skipView, FrameLayout.LayoutParams(
      ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.START))
    statusView = TextView(this).apply {
      setTextColor(Color.WHITE); textSize = 18f
      setPadding(dp(24), dp(12), dp(24), dp(12))
      background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(0xCC000000.toInt()) }
      visibility = View.GONE
    }
    overlay.addView(statusView, FrameLayout.LayoutParams(
      ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
      bottomMargin = dp(90)
    })
    watchNetwork()
    // Touch-Geräte: Doppeltippen links/rechts
    val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
      override fun onDoubleTap(e: MotionEvent): Boolean {
        if (isLive) return false
        skip(if (e.x < playerView.width / 2f) -1 else 1); return true
      }
      override fun onSingleTapConfirmed(e: MotionEvent): Boolean { if (ui.shown) ui.hide() else ui.show(); return true }
    })
    playerView.setOnTouchListener { _, e -> taps.onTouchEvent(e); true }
    // Senderliste links (OK im Live-TV), wie bei TiviMate
    chanPanel = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setBackgroundColor(0xE6101010.toInt())
      setPadding(dp(12), dp(20), dp(12), dp(20))
      visibility = View.GONE
    }
    chanPanel.addView(TextView(this).apply { text = "Sender"; setTextColor(Color.WHITE); textSize = 20f; setPadding(dp(14), 0, 0, dp(10)) })
    chanList = android.widget.ListView(this).apply {
      divider = null
      setSelector(GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(0x40FFFFFF) })
      isFocusable = true
      setOnItemClickListener { _, _, pos, _ -> pickChannel(pos) }
      setOnItemSelectedListener(object : android.widget.AdapterView.OnItemSelectedListener {
        override fun onItemSelected(a: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) { bumpChanTimer() }
        override fun onNothingSelected(a: android.widget.AdapterView<*>?) {}
      })
    }
    chanPanel.addView(chanList, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    overlay.addView(chanPanel, FrameLayout.LayoutParams(dp(420), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
    trackPanel = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setBackgroundColor(0xE6101010.toInt())
      setPadding(dp(12), dp(20), dp(12), dp(20))
      visibility = View.GONE
    }
    trackTitle = TextView(this).apply { setTextColor(Color.WHITE); textSize = 20f; setPadding(dp(14), 0, 0, dp(10)) }
    trackPanel.addView(trackTitle)
    trackList = android.widget.ListView(this).apply {
      divider = null
      setSelector(GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(0x40FFFFFF) })
      isFocusable = true
      setOnItemClickListener { _, _, pos, _ -> val a = trackActions.getOrNull(pos); hideTracks(); a?.invoke() }
    }
    trackPanel.addView(trackList, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    overlay.addView(trackPanel, FrameLayout.LayoutParams(dp(380), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))
    // "Nächste Folge" wie bei Netflix: heller Knopf, der sich während des Countdowns von links weiß füllt
    nextFill = android.graphics.drawable.ClipDrawable(
      GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(Color.WHITE) }, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL)
    nextView = TextView(this).apply {
      setTextColor(Color.BLACK); textSize = 18f
      setPadding(dp(24), dp(14), dp(24), dp(14))
      background = android.graphics.drawable.LayerDrawable(arrayOf(
        GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(0xFFB3B3B3.toInt()) }, nextFill))
      visibility = View.GONE
    }
    overlay.addView(nextView, FrameLayout.LayoutParams(
      ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
      bottomMargin = dp(110); rightMargin = dp(48)
    })
    introView = TextView(this).apply {
      setTextColor(Color.WHITE); textSize = 18f; text = "Intro überspringen  ›"
      typeface = android.graphics.Typeface.DEFAULT_BOLD
      setPadding(dp(24), dp(14), dp(24), dp(14))
      background = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor(0xB3000000.toInt()); setStroke(dp(2), Color.WHITE) }
      visibility = View.GONE
    }
    overlay.addView(introView, FrameLayout.LayoutParams(
      ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
      bottomMargin = dp(110); rightMargin = dp(48)
    })
    root.addView(overlay, matchParent())
    infoBar = bar
    showSplash()
    setContentView(root)
    // Fernbedienung soll sofort in der Oberflaeche landen (sonst reagiert der erste Tastendruck nicht)
    webView.requestFocus()
    if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) WebView.setWebContentsDebuggingEnabled(true)
    webView.loadUrl("https://" + WebViewAssetLoader.DEFAULT_DOMAIN + "/assets/web/index.html")
    updater.cleanup()
  }

  // ---------- Startanimation ----------
  // Der Schriftzug wird von Android selbst gezeichnet: Er läuft flüssig, auch während die Oberfläche startet und Listen lädt.
  private var splash: View? = null
  private var splashAt = 0L
  private val splashOff = Runnable { hideSplash() }
  private fun showSplash() {
    fun art(res: Int) = android.widget.ImageView(this).apply { setImageResource(res) }
    val logo = art(R.drawable.splash_logo); val line = art(R.drawable.splash_line).apply { alpha = 0f }
    val v = FrameLayout(this).apply {
      setBackgroundColor(Color.BLACK)
      addView(logo, FrameLayout.LayoutParams(dp(540), dp(216), Gravity.CENTER))
      addView(line, FrameLayout.LayoutParams(dp(180), dp(4), Gravity.CENTER).apply { topMargin = dp(82) })
    }
    splash = v; root.addView(v, matchParent())
    v.post {
      splashAt = SystemClock.uptimeMillis()
      (logo.drawable as? android.graphics.drawable.Animatable)?.start()
      (line.drawable as? android.graphics.drawable.Animatable)?.start()
      line.animate().alpha(1f).setStartDelay(1100).setDuration(300).start()
    }
    main.postDelayed(splashOff, 15_000)      // Notausgang, falls die Oberfläche sich nicht meldet
  }
  // Startseite steht: ausblenden, aber den Schriftzug erst zu Ende laufen lassen
  private fun hideSplash() {
    val v = splash ?: return
    val rest = if (splashAt == 0L) 1300L else splashAt + 1300 - SystemClock.uptimeMillis()
    main.removeCallbacks(splashOff)
    if (rest > 0) { main.postDelayed(splashOff, rest); return }
    splash = null
    v.animate().alpha(0f).setDuration(300).withLayer().withEndAction { root.removeView(v) }.start()
  }

  // Holt eine Adresse beim Anbieter (folgt Weiterleitungen, auch auf IP-Adressen) und gibt sie an die Oberflaeche.
  private fun proxyFetch(target: String): WebResourceResponse {
    return try {
      var u = URL(target)
      if (u.protocol != "http" && u.protocol != "https") return textResponse(400, "Nur http/https")
      var conn: HttpURLConnection
      var hops = 0
      while (true) {
        conn = u.openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.useCaches = !target.contains("player_api.php")   // Listen speichert die Oberfläche selbst; hier verdrängten sie die Bilder
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Accept", "*/*")
        val code = conn.responseCode
        val loc = conn.getHeaderField("Location")
        if (code in 300..399 && loc != null && hops < 5) {
          conn.disconnect(); u = URL(u, loc); hops++; continue
        }
        break
      }
      val code = conn.responseCode
      if (code in 300..399) return textResponse(502, "Zu viele Weiterleitungen")
      val ct = conn.contentType ?: "application/octet-stream"
      val mime = ct.substringBefore(";").trim().ifEmpty { "application/octet-stream" }
      val charset = Regex("charset=([^;]+)", RegexOption.IGNORE_CASE).find(ct)?.groupValues?.get(1)?.trim() ?: "utf-8"
      val stream = if (code >= 400) (conn.errorStream ?: ByteArrayInputStream(ByteArray(0))) else conn.inputStream
      val reason = conn.responseMessage?.takeIf { it.isNotBlank() } ?: (if (code < 400) "OK" else "Error")
      WebResourceResponse(mime, charset, code, reason, mapOf("Access-Control-Allow-Origin" to "*"), stream)
    } catch (e: Exception) {
      textResponse(502, "Anbieter nicht erreichbar: " + (e.message ?: e.javaClass.simpleName))
    }
  }

  private fun textResponse(code: Int, msg: String) = WebResourceResponse(
    "text/plain", "utf-8", code, if (code < 400) "OK" else "Error",
    mapOf("Access-Control-Allow-Origin" to "*"), ByteArrayInputStream(msg.toByteArray()))

  private fun mediaSourceFactory(): DefaultMediaSourceFactory {
    val http = DefaultHttpDataSource.Factory()
      .setUserAgent(UA)
      .setAllowCrossProtocolRedirects(true)
      .setConnectTimeoutMs(6000)
      // 3 s ohne ein einziges Byte = Leitung steht: sofort neue Verbindung (Puffer bleibt erhalten)
      .setReadTimeoutMs(3000)
      // misst, wann zuletzt Daten vom Anbieter kamen (Grundlage der Hänger-Erkennung)
      .setTransferListener(object : androidx.media3.datasource.TransferListener {
        override fun onTransferInitializing(source: androidx.media3.datasource.DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) {}
        override fun onTransferStart(source: androidx.media3.datasource.DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) { lastBytesAt = SystemClock.uptimeMillis() }
        override fun onBytesTransferred(source: androidx.media3.datasource.DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean, bytesTransferred: Int) { lastBytesAt = SystemClock.uptimeMillis(); bytesTotal += bytesTransferred }
        override fun onTransferEnd(source: androidx.media3.datasource.DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) {}
      })
      .setKeepPostFor302Redirects(true)
    // Kurze Aussetzer überbrückt der Player selbst (ohne Puffer zu verlieren): schnell und mehrfach neu versuchen
    val retry = object : DefaultLoadErrorHandlingPolicy(2) {
      override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val e = info.exception
        if (e is HttpDataSource.InvalidResponseCodeException && e.responseCode in listOf(401, 403, 404)) return C.TIME_UNSET
        return minOf(info.errorCount * 300L, 800L)
      }
    }
    // Hinweis: FLAG_DETECT_ACCESS_UNITS bewusst NICHT gesetzt. Es zerlegt bei Halbbild-Sendern (1080i, viele deutsche
    // und türkische Kanäle) jedes Bild in zwei, das Bild ruckelt dann und läuft dem Ton davon.
    return DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)).setLoadErrorHandlingPolicy(retry)
  }

  // ---------- Ausfallsicherheit ----------
  private fun httpCode(e: PlaybackException?): Int {
    var c: Throwable? = e?.cause
    while (c != null) { if (c is HttpDataSource.InvalidResponseCodeException) return c.responseCode; c = c.cause }
    return 0
  }
  @Suppress("DEPRECATION")
  private fun isOnline(): Boolean = try {
    val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    if (android.os.Build.VERSION.SDK_INT < 23) cm.activeNetworkInfo?.isConnected == true   // Android 5 kennt activeNetwork nicht
    else {
      val n = cm.activeNetwork
      n != null && (cm.getNetworkCapabilities(n)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true)
    }
  } catch (e: Exception) { true }

  private fun openWifiSettings(): Boolean {
    for (a in arrayOf(Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_SETTINGS)) {
      try { startActivity(Intent(a)); return true } catch (e: Exception) {}   // nicht jedes Gerät kennt jede Seite
    }
    return false
  }

  // Aktueller Statustext (Verbindung, „Schaust du noch?“ …). Ein Hinweis mit Ablaufzeit legt sich nur darüber
  // und stellt danach den vorherigen Status wieder her, sofern er nicht inzwischen ersetzt wurde.
  private var statusText: String? = null
  private var noticeText: String? = null
  private var statusBeforeNotice: String? = null
  private fun showStatus(t: String?) {
    statusText = t
    if (t == null) statusView.visibility = View.GONE
    else { statusView.text = t; statusView.visibility = View.VISIBLE }
  }
  private fun later(ms: Long, f: () -> Unit) {
    retryTask?.let { main.removeCallbacks(it) }
    val tok = playToken
    val r = Runnable { retryTask = null; if (tok == playToken && overlay.visibility == View.VISIBLE) f() }
    retryTask = r; main.postDelayed(r, ms)
  }
  // Stream frisch laden (nicht den alten Puffer wiederholen); Filme an derselben Stelle, Live am aktuellen Punkt.
  // play = null: Zustand beibehalten. Hatte der Nutzer pausiert (oder die App liegt im Hintergrund), bleibt die
  // Wiedergabe nach dem Neuverbinden angehalten – vorher lief ein pausierter Film nach einem Verbindungsfehler
  // plötzlich von selbst weiter (auch im Hintergrund mit Ton).
  private fun reload(url: String? = null, play: Boolean? = null, atMs: Long = -1L) {
    val p = player ?: return
    val u = url ?: urls.getOrNull(urlIdx) ?: return
    val pos = if (atMs >= 0) atMs else p.currentPosition
    val wantPlay = play ?: p.playWhenReady
    if (isLive) p.setMediaItem(MediaItem.fromUri(u)) else p.setMediaItem(MediaItem.fromUri(u), pos)
    p.prepare(); p.playWhenReady = wantPlay && !stillAsk   // bei offener Frage "Schaust du noch?" angehalten lassen
    stallSince = 0; lastBuffered = 0; lastProgress = SystemClock.uptimeMillis(); loadStartAt = lastProgress
  }

  // Verbindung weg, Anbieter-Fehler oder Hänger: erst schnell neu verbinden, dann andere Adresse (HLS/TS),
  // dann (Live) automatisch eine andere Variante desselben Senders, die dasselbe zeigt.
  private fun recover(err: PlaybackException?) {
    android.util.Log.i("IPFLIX", "Wiederherstellen: " + (err?.errorCodeName ?: "Hänger/Ende") + " Versuch=$attempts url=$urlIdx")
    if (player == null || overlay.visibility != View.VISIBLE) return
    stallSince = 0
    if (!isOnline()) {
      showStatus("Keine Internetverbindung. Die Wiedergabe startet automatisch, sobald sie zurück ist.\nMit Zurück kommst du zu den WLAN-Einstellungen.")
      later(5000) { recover(err) }
      return
    }
    val code = httpCode(err)
    if ((code == 401 || code == 403) && !authRetry) {
      // oft nur die alte Verbindung beim Anbieter noch offen: kurz warten, dann nochmal
      authRetry = true
      showStatus(RECONNECT)
      later(2000) { reload() }
      return
    }
    // Server antwortet, liefert aber nichts (5xx): schneller zur nächsten Adresse bzw. zum Ersatzsender
    val maxTries = if (isLive) (if (code >= 500) 1 else 2) else 6
    if (code != 401 && code != 403 && code != 404 && attempts < maxTries) {
      attempts++
      showStatus(RECONNECT)
      later(longArrayOf(250, 1000, 2000, 3000, 4000, 5000)[attempts - 1]) { reload() }
      return
    }
    if (isLive && urlIdx + 1 < urls.size) {
      urlIdx++; attempts = 0
      showStatus(RECONNECT)
      later(200) { reload(urls[urlIdx]) }
      return
    }
    val msg = if (err != null) friendlyError(err) else "Der Stream hat aufgehört zu senden."
    if (isLive) {
      showStatus("Sender gestört, suche gleichwertigen Ersatz …")
      runJs("window.__player&&__player.failover?__player.failover(" + jsStr(msg) + ",$shownSeq):(window.__player&&__player.error&&__player.error(" + jsStr(msg) + ",$shownSeq))")
    } else {
      hidePlayer()
      runJs("window.__player&&__player.error&&__player.error(" + jsStr(msg) + ",$shownSeq)")
    }
  }

  // Hänger erkennen: Live > 10 s am Puffern, Filme > 20 s -> neu verbinden
  private val watchdog = object : Runnable {
    override fun run() {
      if (overlay.visibility != View.VISIBLE) return
      val p = player
      val now = SystemClock.uptimeMillis()
      // Kommen noch Daten vom Anbieter an? Dann nur warten. Steht die Verbindung (keine neuen Daten), neu verbinden.
      lastProgress = maxOf(lastProgress, lastBytesAt)
      if (DEBUG_LOG && p != null && (now / 1000) % 3 == 0L) android.util.Log.d("IPFLIX", "st=${p.playbackState} playing=${p.isPlaying} pos=${p.currentPosition} buf=${p.bufferedPosition} bytesAgo=${now - lastBytesAt}")
      if (p != null && p.playWhenReady && p.playbackState == Player.STATE_BUFFERING) {
        // erst ab Beginn des Ladens zählen (vorher war der Puffer evtl. voll und es kamen zu Recht keine Daten)
        if (stallSince == 0L) { stallSince = now; lastProgress = maxOf(lastProgress, now) }
        // TS liefert laufend Daten (4 s ohne Daten = tot); HLS kommt in Stücken, dort länger warten
        val ts = urls.getOrNull(urlIdx)?.substringBefore('?')?.endsWith(".ts") == true
        // vor den ersten Daten großzügiger (manche Anbieter brauchen ein paar Sekunden, bis ein Sender anläuft)
        val started = lastBytesAt > loadStartAt
        val dead = now - lastProgress > (if (!started) 9_000 else if (isLive && ts) 4_000 else if (isLive) 12_000 else 8_000)
        val long = now - stallSince > (if (isLive) 20_000 else 30_000)        // kommt zu langsam
        if (dead || long) recover(null)
      } else stallSince = 0
      main.postDelayed(this, 1000)
    }
  }

  // Internet wieder da: sofort weiter (nicht erst auf den nächsten Versuch warten)
  private fun watchNetwork() {
    if (android.os.Build.VERSION.SDK_INT < 24) return   // Android 5/6 kennt den Aufruf nicht (NoSuchMethodError: Absturz beim Start)
    try {
      val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
      val cb = object : ConnectivityManager.NetworkCallback() {
        // Oberfläche: Hinweis „Kein Internet“ mit Weg in die WLAN-Einstellungen bzw. von selbst weiterladen
        override fun onLost(network: Network) { runJs("window.__player&&__player.net&&__player.net(false)") }
        override fun onAvailable(network: Network) {
          runJs("window.__player&&__player.net&&__player.net(true)")
          main.post {
            val p = player ?: return@post
            // nur im Vordergrund (im Hintergrund ist Live absichtlich getrennt)
            if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) || stillAsk) return@post
            // nicht bei einem zu Ende gelaufenen Film (sonst meldet er sich ein zweites Mal als beendet)
            if (overlay.visibility == View.VISIBLE && (p.playerError != null ||
                  (p.playbackState != Player.STATE_READY && p.playbackState != Player.STATE_ENDED))) {
              retryTask?.let { main.removeCallbacks(it) }; retryTask = null
              attempts = 0; showStatus(RECONNECT); reload()
            }
          }
        }
      }
      cm.registerDefaultNetworkCallback(cb)
      netCallback = cb
    } catch (e: Exception) {}
  }
  private var netCallback: ConnectivityManager.NetworkCallback? = null

  // ---------- Tatsächliche Qualität messen ----------
  private fun decodedFrames(): Long = player?.videoDecoderCounters?.let {
    it.ensureUpdated(); (it.renderedOutputBufferCount + it.skippedOutputBufferCount + it.droppedBufferCount).toLong() } ?: -1L
  private fun startQuality() {
    if (qUrl.isEmpty() || qToken == playToken) return
    qToken = playToken
    val tok = playToken
    // erst nach dem Anlaufen messen (der Startpuffer würde die Datenrate verfälschen)
    main.postDelayed({
      if (tok != playToken || qUrl.isEmpty()) return@postDelayed
      qReady = true; qT0 = SystemClock.uptimeMillis(); qB0 = bytesTotal; qF0 = decodedFrames(); qStalls = 0
      qD0 = player?.videoDecoderCounters?.droppedBufferCount ?: 0
      main.postDelayed({ if (tok == playToken) reportQuality(false) }, 20_000)
    }, 8_000)
  }
  // final = Sender wird verlassen: Ergebnis mit Hängern an die Oberfläche (wählt danach die beste Variante)
  private fun reportQuality(final: Boolean) {
    val p = player ?: return
    if (qUrl.isEmpty() || qT0 == 0L) return
    val secs = (SystemClock.uptimeMillis() - qT0) / 1000.0
    if (secs < 15) return
    val f = p.videoFormat
    val w = f?.width ?: -1; val h = f?.height ?: -1
    val frames = decodedFrames()
    // Bildrate aus dem Stream; fehlt sie (oft bei TS), aus den dekodierten Bildern
    val fps = if ((f?.frameRate ?: -1f) > 1f) f!!.frameRate.toDouble() else if (qF0 >= 0 && frames > qF0) (frames - qF0) / secs else -1.0
    val kbps = ((bytesTotal - qB0) * 8 / 1000.0 / secs).toInt()
    val mime = f?.sampleMimeType ?: ""
    val codec = when { mime.contains("hevc") -> "HEVC"; mime.contains("avc") -> "H.264"; mime.contains("mpeg2") -> "MPEG-2"; mime.contains("av01") -> "AV1"; else -> mime.substringAfter('/').uppercase() }
    val dropped = maxOf(0, (p.videoDecoderCounters?.droppedBufferCount ?: 0) - qD0)
    if (!final && h > 0) {
      val res = if (h >= 2000) "4K" else if (h >= 1000) "1080" else if (h >= 700) "720" else "${h}"
      val fpsTxt = if (fps > 10) " · ${Math.round(fps)} fps" else ""
      qualityView.text = "Empfangen: ${res}${if (res == "4K") "" else "p"}$fpsTxt · $codec · ${"%.1f".format(kbps / 1000.0).replace('.', ',')} Mbit/s"
      qualityView.visibility = View.VISIBLE
    }
    val js = org.json.JSONObject().apply {
      put("u", qUrl); put("w", w); put("h", h); put("fps", Math.round(fps * 10) / 10.0); put("kbps", kbps)
      put("codec", codec); put("stalls", qStalls); put("secs", Math.round(secs)); put("dropped", dropped); put("final", final)
    }
    if (final) { qT0 = 0L; qReady = false }
    runJs("window.__player&&__player.quality&&__player.quality(" + org.json.JSONObject.quote(js.toString()) + ")")
  }

  // ---------- Bildwiederholrate (ruckelfreie Bewegungen, z. B. Fußball mit 50 Bildern/s) ----------
  private fun measureFps() {
    val p = player ?: return
    val tok = playToken
    if (!afrEnabled || fpsToken == tok) return
    fpsToken = tok
    val f = p.videoFormat?.frameRate ?: -1f
    if (f > 10f) { applyFps(f); return }
    fun frames(): Long = p.videoDecoderCounters?.let {
      it.ensureUpdated(); (it.renderedOutputBufferCount + it.skippedOutputBufferCount + it.droppedBufferCount).toLong() } ?: -1L
    val c0 = frames(); val t0 = SystemClock.uptimeMillis()
    main.postDelayed({
      if (tok != playToken || overlay.visibility != View.VISIBLE || !p.isPlaying) { fpsToken = -1; return@postDelayed }
      val c1 = frames()
      if (c0 >= 0 && c1 > c0) applyFps((c1 - c0) * 1000f / (SystemClock.uptimeMillis() - t0)) else switchMode(0f)
    }, 4000)
  }
  private fun applyFps(raw: Float) {
    if (!afrEnabled || android.os.Build.VERSION.SDK_INT < 23) return
    val std = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f)
    val fps = std.minByOrNull { Math.abs(it - raw) } ?: return
    // Bildrate unklar oder (Live) nicht 25/50: nur ggf. auf 4K-Ausgabe wechseln, Bildrate lassen
    if (Math.abs(fps - raw) > 1.5f || (isLive && fps != 25f && fps != 50f)) { switchMode(0f); return }
    // gewünschte Rate: 24p als 24 Hz, 25/30p doppelt (50/60 Hz), 50/60p direkt
    val want = if (fps < 24.5f || fps >= 49f) fps else fps * 2
    switchMode(want)
  }
  // Bildschirm-Modus wählen: passende Bildrate (want, 0 = beibehalten) und bei 4K-Inhalten 4K-Ausgabe,
  // wenn der Fernseher gerade nur 1080p ausgibt. Während der Fernseher umschaltet, pausiert die Wiedergabe kurz
  // (sonst verlieren manche Fernseher dabei Ton oder Bild).
  private fun switchMode(wantRate: Float) {
    if (!afrEnabled || android.os.Build.VERSION.SDK_INT < 23) return
    @Suppress("DEPRECATION") val d = windowManager.defaultDisplay
    val cur = d.mode
    val vh = player?.videoFormat?.height ?: 0
    val modes = d.supportedModes
    val uhd = vh >= 2000 && cur.physicalHeight < 2160 && modes.any { it.physicalHeight >= 2160 }
    val w = if (uhd) modes.filter { it.physicalHeight >= 2160 }.minOf { it.physicalWidth } else cur.physicalWidth
    val h = if (uhd) 2160 else cur.physicalHeight
    val rate = if (wantRate > 0) wantRate else cur.refreshRate
    val m = modes.filter { it.physicalWidth == w && it.physicalHeight == h }.minByOrNull { Math.abs(it.refreshRate - rate) } ?: return
    if (m.modeId == cur.modeId) return
    if (wantRate > 0 && Math.abs(m.refreshRate - wantRate) > 0.1f && !uhd) return
    if (!modeChanged) origModeId = cur.modeId
    modeChanged = true
    window.attributes = window.attributes.also { it.preferredDisplayModeId = m.modeId }
    val p = player ?: return
    if (p.playWhenReady) {
      val tok = playToken
      p.pause(); showStatus("Bildschirm wird angepasst …")
      main.postDelayed({
        if (tok == playToken && overlay.visibility == View.VISIBLE) {
          showStatus(null)
          // nur im Vordergrund weiterspielen: wurde die App während der Umschaltung verlassen (Home-Taste),
          // lief der Film sonst im Hintergrund mit Ton weiter
          if (!stillAsk && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) p.play()
        }
      }, 2500)
    }
  }
  private val restoreLater = Runnable { restoreMode() }
  private fun restoreMode() {
    if (!modeChanged) return
    modeChanged = false
    window.attributes = window.attributes.also { it.preferredDisplayModeId = origModeId }
  }

  private val playerListener = object : Player.Listener {
    override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) {
      ui.paused(!on && playerOpen && !stillAsk)
      if (!on && playerOpen && !stillAsk && trackPanel.visibility != View.VISIBLE && chanPanel.visibility != View.VISIBLE) ui.show()
    }
    override fun onTracksChanged(tracks: androidx.media3.common.Tracks) { applyWants() }
    override fun onPlayerError(error: PlaybackException) {
      val p = player
      // Live zu lange pausiert ("hinter dem Live-Fenster"): einfach wieder am aktuellen Live-Punkt einsteigen
      if (p != null && error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
        p.seekToDefaultPosition(); p.prepare()   // angehalten bleibt angehalten
        return
      }
      // Format/Decoder-Fehler: anderer Weg (TS statt HLS) kann helfen, Wiederholen nicht
      val decode = error.errorCode in 4000..4999 || error.errorCode in 3000..3999
      if (decode && !(isLive && urlIdx + 1 < urls.size)) attempts = 99
      recover(error)
    }

    // Erstes Bild laeuft: erst ab jetzt zaehlt die Sehzeit fuer "Deine Sender"
    override fun onIsPlayingChanged(isPlaying: Boolean) {
      if (isPlaying) {
        runJs("window.__player&&__player.playing&&__player.playing()")
        if (stillAsk) { stillAsk = false; lastInputAt = SystemClock.uptimeMillis() }
        // ein Hinweis mit Ablaufzeit (z. B. „Weiter auf …“) bleibt stehen, bis er gelesen werden konnte
        if (noticeText != null && statusText == noticeText) statusBeforeNotice = null else showStatus(null)
        measureFps()
        startQuality()
        // stabil gelaufen: Zähler für Wiederholversuche zurücksetzen
        val tok = playToken
        main.postDelayed({ if (tok == playToken && player?.isPlaying == true) { attempts = 0; authRetry = false } }, 15_000)
      }
    }

    override fun onPlaybackStateChanged(state: Int) {
      // Protokoll (logcat "IPFLIX"): Pufferphasen mit Dauer, um Hänger zu messen
      val now = SystemClock.uptimeMillis()
      if (state == Player.STATE_BUFFERING) { bufStart = now; if (qReady && isLive) qStalls++ }
      if (state == Player.STATE_READY && bufStart > 0) {
        android.util.Log.i("IPFLIX", "Puffern beendet nach ${now - bufStart} ms (live=$isLive)"); bufStart = 0
      }
      if (state == Player.STATE_READY) {
        startTimer()
        // nach dem Neuverbinden eines pausierten Titels: Hinweis nicht stehen lassen (er verschwand sonst erst beim Abspielen)
        if (player?.playWhenReady == false && !stillAsk && statusView.text?.toString() == RECONNECT) showStatus(null)
      }
      if (state == Player.STATE_ENDED) {
        if (isLive) {
          // Live-Stream bricht ab (Anbieter trennt die Verbindung): neu verbinden statt aufhören
          recover(null)
        } else {
          val tok = playToken
          runJs("window.__player&&__player.ended&&__player.ended($shownSeq)")
          // Spielt die Oberflaeche nichts Neues an (z. B. Film zu Ende), Player schliessen.
          main.postDelayed({
            if (playToken == tok && shownSeq == playSeq && player?.playbackState == Player.STATE_ENDED) {   // Nächstes nicht schon bestellt
              hidePlayer(); runJs("window.__player&&__player.back&&__player.back()")
            }
          }, 1500)
        }
      }
    }
  }

  // Verstaendliche Fehlermeldung statt technischem Code
  private fun friendlyError(e: PlaybackException): String {
    var c: Throwable? = e.cause
    while (c != null) {
      if (c is HttpDataSource.InvalidResponseCodeException) {
        val code = c.responseCode
        return when (code) {
          401, 403 -> "Der Anbieter lehnt den Stream ab (HTTP $code). Oft läuft schon ein Stream auf einem anderen Gerät, oder das Abo ist abgelaufen."
          404 -> "Diesen Stream gibt es beim Anbieter nicht mehr (HTTP 404)."
          else -> "Der Anbieter meldet einen Fehler (HTTP $code)."
        }
      }
      c = c.cause
    }
    return when (e.errorCode) {
      PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
      PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Keine Verbindung zum Anbieter. Internet prüfen und erneut versuchen."
      PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
      PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
      PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
      PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
      PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
      PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> "Dieses Format kann das Gerät nicht abspielen. Eine andere Variante (z. B. HD statt 4K) probieren."
      else -> "Wiedergabe nicht möglich. Bitte erneut versuchen."
    }
  }

  // Aktuelle Position an die Oberflaeche melden (fuer "Weiterschauen")
  private fun reportTime() {
    val p = player ?: return
    if (isLive || overlay.visibility != View.VISIBLE) return
    flushSkip()   // gespult und sofort beendet: die neue Stelle zählt
    val pos = p.currentPosition / 1000.0
    val dur = if (p.duration > 0) p.duration / 1000.0 else 0.0
    if (pos > 0) runJs("window.__player&&__player.time&&__player.time($pos,$dur,$shownSeq)")
  }

  // Bevorzugte Tonspur/Untertitel nach den gewaehlten Sprachen (z. B. Deutsch vor Tuerkisch)
  private val ISO = mapOf("de" to listOf("de"), "tr" to listOf("tr"), "en" to listOf("en"), "fr" to listOf("fr"),
    "ar" to listOf("ar"), "ku" to listOf("ku"), "es" to listOf("es"), "it" to listOf("it"), "pl" to listOf("pl"),
    "nl" to listOf("nl"), "pt" to listOf("pt"), "ru" to listOf("ru"), "bk" to listOf("sr", "hr", "bs"), "al" to listOf("sq"))
  private fun applyLangs(csv: String) {
    val p = player ?: return
    val codes = csv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.flatMap { ISO[it] ?: listOf(it) }
    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
      .setPreferredAudioLanguages(*codes.toTypedArray())
      // Untertitel nicht automatisch einschalten (nur erzwungene, z. B. für fremdsprachige Stellen);
      // einschalten/ausschalten über den Untertitel-Knopf in der Leiste
      .setPreferredTextLanguages()
      .setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT)
      .build()
  }

  // Einrichten mit dem Handy (QR-Code auf der Anmeldeseite), siehe PairServer
  private val pair = PairServer { text ->
    main.post { runJs("window.__pair&&__pair(" + org.json.JSONObject.quote(text) + ")") }
  }
  private val pairTimeout = Runnable { pair.stop() }

  // Update aus der App heraus, siehe Updater
  private val updater by lazy { Updater(this) { json -> main.post { runJs("window.__update&&__update($json)") } } }

  inner class Bridge {
    // startet die Einrichtungs-Seite im WLAN; liefert {"url":…, "qr":…} oder "" (kein Netz)
    @JavascriptInterface fun pairStart(): String {
      return try {
        val u = pair.start() ?: return ""
        main.removeCallbacks(pairTimeout); main.postDelayed(pairTimeout, 20 * 60_000L)   // höchstens 20 Minuten
        org.json.JSONObject().put("url", u).put("qr", PairServer.qrDataUrl(u)).toString()
      } catch (e: Exception) { "" }
    }
    @JavascriptInterface fun pairStop() { main.removeCallbacks(pairTimeout); try { pair.stop() } catch (e: Exception) {} }
    // eigene Version {"code":…, "name":…, "update":true/false}; Update suchen, laden+installieren, abbrechen
    @JavascriptInterface fun appVersion(): String = try { updater.version() } catch (e: Exception) { "" }
    @JavascriptInterface fun updateCheck() { updater.check() }
    @JavascriptInterface fun updateStart() { updater.start() }
    @JavascriptInterface fun updateCancel() { updater.cancel() }
    @JavascriptInterface fun updateTestBase(url: String) { updater.testBase(url) }   // wirkt nur in der Debug-Version
    @JavascriptInterface fun langs(csv: String) { main.post { applyLangs(csv) } }
    @JavascriptInterface fun isApp(): Boolean = true
    // Verbindung da? WLAN-Einstellungen des Geräts öffnen (Zurück führt wieder in die App); false = nichts davon vorhanden
    @JavascriptInterface fun online(): Boolean = isOnline()
    @JavascriptInterface fun wifiSettings(): Boolean {
      val t = java.util.concurrent.FutureTask { openWifiSettings() }   // Seiten öffnet nur der Haupt-Thread
      main.post(t)
      return try { t.get(3, java.util.concurrent.TimeUnit.SECONDS) } catch (e: Exception) { true }
    }
    // Schwaches Geraet? Dann schaltet die Oberflaeche teure Effekte ab und laedt weniger auf einmal.
    @JavascriptInterface fun lite(): Boolean {
      return try {
        val am = applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        if (am.isLowRamDevice) return true
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        // bis 2,5 GB (z. B. Xiaomi TV Stick 4K mit 2 GB): sparsame Darstellung, damit das Scrollen flüssig bleibt
        mi.totalMem in 1..2_600_000_000L
      } catch (e: Exception) { false }
    }
    @JavascriptInterface fun play(url: String, live: Boolean, title: String, startSec: Int, alt: String): Int {
      // Nummer dieses Startbefehls: Positionsmeldungen tragen sie, damit eine späte Meldung des vorigen Titels
      // nicht für den neuen gilt (sonst z. B. neue Folge fälschlich als "gesehen")
      val seq = ++playSeq
      main.post { shownSeq = seq; showPlayer(url, live, title, startSec, alt) }
      return seq
    }
    // Adresse des Anbieters vorab auflösen (DNS), damit der erste Sender schneller startet
    @JavascriptInterface fun warm(url: String) {
      Thread { try { java.net.InetAddress.getAllByName(URL(url).host) } catch (e: Exception) {} }.start()
    }
    // Ton-Versatz in ms: positiv = Ton später, negativ = Ton früher
    @JavascriptInterface fun avOffset(ms: Int) { main.post { setAvOffset(ms) } }
    // Ton-Test: Testbild mit Blitz und Piepton (exakt gleichzeitig), Versatz mit links/rechts einstellen
    @JavascriptInterface fun syncTest() { main.post { startSyncTest() } }
    // Untertitel-Größe (1 = normal)
    @JavascriptInterface fun subSize(f: Float) { main.post { subScale = f.coerceIn(0.5f, 2.5f); applySubSize() } }
    // nur zum Testen (Debug-Version): "Schaust du noch?" schneller auslösen
    @JavascriptInterface fun subStyle(color: String, back: String) { main.post { subColor = color; subBack = back; applySubStyle() } }
    // gemerkte Ton-/Untertitelwahl der Serie: {"a":{…},"t":{…}}, direkt nach play()
    @JavascriptInterface fun tracks(json: String) {
      main.post {
        try { val o = org.json.JSONObject(json); wantAudio = parseWant(o.optJSONObject("a")); wantText = parseWant(o.optJSONObject("t")); applyWants() } catch (e: Exception) {}
      }
    }
    @JavascriptInterface fun stillAfter(ms: Long) {
      if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) main.post { stillAfterMs = ms.coerceAtLeast(5_000L) }
    }
    // Speicherbedarf der App in Bytes: Zwischenspeicher (Bilder, Oberfläche) und gespeicherte Daten (Listen, Einstellungen)
    @JavascriptInterface fun storageInfo(): String {
      val cache = dirSize(cacheDir)
      val data = dirSize(filesDir) + dirSize(File(applicationInfo.dataDir, "app_webview"))
      return "{\"cache\":$cache,\"data\":$data}"
    }
    @JavascriptInterface fun clearCache() { main.post { clearCaches() } }
    @JavascriptInterface fun browse(url: String) { main.post { openBrowser(url) } }
    // Senderstatus ohne Abspielen: Stream kurz öffnen und messen, wie schnell und gleichmäßig Daten kommen
    @JavascriptInterface fun probe(id: String, url: String) {
      probeExec.execute {
        val r = doProbe(url)
        runJs("window.__player&&__player.probe&&__player.probe(" + jsStr(id) + "," + jsStr(r) + ")")
      }
    }
    @JavascriptInterface fun syncStats(): String = syncMeter.last
    @JavascriptInterface fun afr(on: Boolean) { main.post { afrEnabled = on; if (!on) restoreMode() } }
    @JavascriptInterface fun stop() { main.post { hidePlayer() } }
    // Senderliste: [[Nummer, Name, Variante], ...], aktuelle Position, Name des vorherigen Senders
    @JavascriptInterface fun channels(json: String, idx: Int, prev: String) {
      val items = try {
        val a = org.json.JSONArray(json)
        (0 until a.length()).map { i ->
          val r = a.getJSONArray(i)
          val num = r.optString(0); val name = r.optString(1); val q = r.optString(2)
          (if (num.isNotEmpty()) "$num   " else "") + name + (if (q.isNotEmpty()) "   ·  $q" else "")
        }
      } catch (e: Exception) { emptyList() }
      main.post { chanItems = items; chanIdx = maxOf(0, idx); prevName = prev; chanHasPrev = prev.isNotEmpty() }
    }
    @JavascriptInterface fun notice(text: String) { main.post { if (overlay.visibility == View.VISIBLE) notice(text, 5000) } }
    @JavascriptInterface fun next(label: String) { main.post { nextHead = "Nächste Folge"; nextLabel = label } }
    @JavascriptInterface fun nextPart(label: String) { main.post { nextHead = "Nächster Teil"; nextLabel = label } }
    // gelerntes Intro dieser Serie (Sekunden): Knopf "Intro überspringen" in diesem Bereich
    @JavascriptInterface fun intro(startSec: Int, endSec: Int) { main.post { if (endSec > startSec) { introS = startSec * 1000L; introE = endSec * 1000L } } }
    @JavascriptInterface fun splashDone() { main.post { hideSplash() } }
    @JavascriptInterface fun voice(lang: String) { main.post { startVoice(lang) } }
    @JavascriptInterface fun voiceStop() { main.post { endVoice() } }
    // Reihe „Folgen“ und Besetzung im Player: { h: Überschrift, l: [{ t, s, i: Bild, p: Fortschritt, c: läuft gerade }] } bzw. [{ t, s, i }]
    @JavascriptInterface fun episodes(json: String) {
      val o = try { org.json.JSONObject(json) } catch (e: Exception) { return }
      val l = try { parseCards(o.optJSONArray("l")) } catch (e: Exception) { return }
      main.post { if (overlay.visibility == View.VISIBLE && !isLive) { ui.setEpisodes(o.optString("h", "Folgen"), l); overlay.post { liftHints() } } }
    }
    @JavascriptInterface fun cast(json: String) {
      val l = try { parseCards(org.json.JSONArray(json)) } catch (e: Exception) { return }
      main.post { if (overlay.visibility == View.VISIBLE && !isLive) ui.setCast(l) }
    }
    @JavascriptInterface fun subtitle(text: String) {
      main.post {
        subtitleView.text = text
        subtitleView.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        if (overlay.visibility == View.VISIBLE && text.isNotEmpty() && !ui.shown) showInfo(6000)
      }
    }
  }

  private fun showPlayer(url: String, live: Boolean, title: String, startSec: Int, alt: String) {
    val p = player ?: return
    lastInputAt = SystemClock.uptimeMillis(); stillAsk = false
    main.removeCallbacks(stillTick); main.postDelayed(stillTick, 30_000)
    main.removeCallbacks(bgRelease); bgStopped = false
    applySubStyle()
    wantAudio = null; wantText = null
    reportQuality(true)
    endSyncTest()
    p.setPlaybackSpeed(1f)
    // laufende Senderprüfung sofort beenden: viele Anbieter erlauben nur eine Verbindung
    playerOpen = true
    probeConn?.let { c -> Thread { try { c.disconnect() } catch (e: Exception) {} }.start() }
    p.repeatMode = Player.REPEAT_MODE_OFF
    qUrl = if (live) url else ""; qReady = false; qT0 = 0L; qStalls = 0
    qualityView.text = ""; qualityView.visibility = View.GONE
    playToken++
    isLive = live
    urls = listOf(url, alt).filter { it.isNotEmpty() }.distinct()
    urlIdx = 0; attempts = 0; authRetry = false; stallSince = 0
    lastBuffered = 0; lastProgress = SystemClock.uptimeMillis(); loadStartAt = lastProgress
    retryTask?.let { main.removeCallbacks(it) }; retryTask = null
    main.removeCallbacks(noticeOff); noticeText = null; statusBeforeNotice = null
    showStatus(null)
    titleView.text = title
    ui.hide(); ui.start(live)
    main.removeCallbacks(restoreLater)
    subtitleView.text = ""; subtitleView.visibility = View.GONE
    p.setMediaItem(MediaItem.fromUri(url))
    // App inzwischen verlassen (Home-Taste, während die Folgenliste noch lud): nicht im Hintergrund mit Ton losspielen,
    // onResume verbindet erst bei der Rückkehr (Film an der gemerkten Stelle, angehalten)
    val front = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    if (front) p.prepare() else if (!live) { bgPosMs = startSec * 1000L; bgStopped = true }
    if (!live && startSec > 0) p.seekTo(startSec * 1000L)
    p.playWhenReady = front
    overlay.visibility = View.VISIBLE
    overlay.bringToFront()
    webView.isFocusable = false
    webView.isFocusableInTouchMode = false
    playerView.requestFocus()
    showInfo(6000)
    main.removeCallbacks(watchdog); main.postDelayed(watchdog, 1000)
    hideChannels(); hideTracks(); nextLabel = ""; nextView.visibility = View.GONE; nextDismissed = false
    introS = 0; introE = 0; introDismissed = false; introView.visibility = View.GONE; skipFromMs = -1; dropSkip()
    // jeder neue Titel startet ohne Untertitel (nur erzwungene); bei Serien stellt tracks() die gemerkte Auswahl wieder her
    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
      .clearOverridesOfType(C.TRACK_TYPE_TEXT).clearOverridesOfType(C.TRACK_TYPE_AUDIO)
      .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
    main.removeCallbacks(nextTick); main.postDelayed(nextTick, 1000)
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    startTimer()
    if (!front) toBackground()
  }

  // Bedienung im Player (PlayerUi): Daten und Aktionen
  private val uiHost = object : PlayerUi.Host {
    override fun uiPosition() = if (skipTo >= 0) skipTo else player?.currentPosition ?: 0L
    override fun uiDuration() = player?.duration?.takeIf { it > 0 } ?: 0L
    override fun uiBuffered() = player?.bufferedPosition ?: 0L
    override fun uiPlaying() = player?.playWhenReady == true
    override fun uiSeek(ms: Long) { if (canSeek()) { dropSkip(); player?.seekTo(ms) } }
    override fun uiAction(id: Int) { when (id) {
      PlayerUi.RESTART -> { dropSkip(); player?.let { it.seekTo(0); it.play() }; ui.hide() }
      PlayerUi.TEXT -> { swallowOkUp = true; showTracks(C.TRACK_TYPE_TEXT) }
      PlayerUi.AUDIO -> { swallowOkUp = true; showTracks(C.TRACK_TYPE_AUDIO) }
      PlayerUi.CHANNELS -> { swallowOkUp = true; showChannels() }
    } }
    override fun uiEpisode(i: Int) { ui.hide(); swallowOkUp = true; reportTime(); runJs("window.__player&&__player.episode&&__player.episode($i)") }
    override fun uiPerson(i: Int) {
      reportTime(); hidePlayer()
      runJs("window.__player&&__player.back&&__player.back()"); runJs("window.__player&&__player.person&&__player.person($i)")
    }
    // Titel/Programm zusammen mit der Bedienung zeigen (und kurz nach Start oder Senderwechsel)
    override fun uiShown(on: Boolean) { if (on) showInfo(0) else if (!syncTest) showInfo(300); overlay.post { liftHints() } }
  }
  // Hinweise und Knöpfe unten rechts stehen über der Zeitleiste, solange die Bedienung sichtbar ist
  private fun liftHints() {
    val h = if (ui.shown) ui.height() + dp(14) else 0
    for ((v, base) in listOf(statusView to 60, nextView to 56, introView to 56)) {
      val lp = v.layoutParams as FrameLayout.LayoutParams; val m = maxOf(dp(base), h)
      if (lp.bottomMargin != m) { lp.bottomMargin = m; v.layoutParams = lp }
    }
  }
  private fun parseCards(a: org.json.JSONArray?) = (0 until (a?.length() ?: 0)).map { i ->
    val o = a!!.getJSONObject(i); PlayerUi.Card(o.optString("t"), o.optString("s"), o.optString("i"), o.optInt("p"), o.optBoolean("c")) }

  private val hideInfo = Runnable { if (!ui.shown) infoBar.visibility = View.GONE }
  // ms = 0: sichtbar lassen (Steuerung offen); sonst nach ms ausblenden
  private fun showInfo(ms: Long) {
    main.removeCallbacks(hideInfo)
    infoBar.visibility = View.VISIBLE
    if (ms > 0) main.postDelayed(hideInfo, ms)
  }

  private val endSkip = Runnable {
    // vorwärts über den Anfang gesprungen (20 s bis gut 3 Min., innerhalb der ersten 8 Min.): vermutlich das Intro
    val p = player
    if (p != null && skipActive && !isLive && skipDir > 0 && skipFromMs in 0..(8 * 60_000L)) {
      val to = p.currentPosition
      if (to - skipFromMs in 20_000L..200_000L) runJs("window.__player&&__player.skipped&&__player.skipped(${skipFromMs / 1000},${to / 1000})")
    }
    skipActive = false; skipSum = 0; skipFromMs = -1; skipView.visibility = View.GONE
  }
  // In den Knöpfen der Steuerleiste bewegen (Zahnrad: Tonspur/Untertitel)
  private fun focusButtons() {
    ui.focusIcons()
  }
  // Datei ohne Suchindex bzw. Archiv ohne Längenangabe: jeder Sprung landete dort am Anfang des Films
  private fun fixed(): Boolean {
    val t = player?.currentTimeline ?: return false
    if (t.isEmpty) return false
    val w = t.getWindow(player!!.currentMediaItemIndex, androidx.media3.common.Timeline.Window())
    return !w.isPlaceholder && !w.isSeekable
  }
  private fun canSeek(): Boolean { if (fixed()) { notice("Dieser Titel lässt sich beim Anbieter nicht spulen."); return false }; return true }
  private val doSkip = Runnable { flushSkip() }
  private fun flushSkip() { val to = skipTo; dropSkip(); if (to >= 0) player?.seekTo(to) }
  private fun dropSkip() { main.removeCallbacks(doSkip); skipTo = -1 }
  private fun skip(dir: Int, sec: Int = 10, hold: Boolean = false) {
    val p = player ?: return
    if (!canSeek()) return
    val from = if (skipTo >= 0) skipTo else p.currentPosition
    if (!skipActive || skipDir != dir) { skipSum = 0; skipFromMs = from }
    skipActive = true; skipDir = dir
    val dur = if (p.duration > 0) p.duration else Long.MAX_VALUE
    skipTo = (from + dir * sec * 1000L).coerceIn(0L, maxOf(0L, dur - 1_000L))
    // mehrere schnelle Drücke ergeben einen einzigen Sprung: das Video läuft so lange weiter, statt bei jedem Druck neu zu laden
    main.removeCallbacks(doSkip); main.postDelayed(doSkip, 300)
    skipSum += ((kotlin.math.abs(skipTo - from) + 500) / 1000).toInt()   // am Anfang und Ende des Films nur, was wirklich gesprungen wird
    val t = if (skipSum >= 60) "${skipSum / 60}:${"%02d".format(skipSum % 60)} Min." else "$skipSum Sek."
    skipView.text = if (dir > 0) "$t  »" else "«  $t"
    (skipView.layoutParams as FrameLayout.LayoutParams).apply {
      gravity = Gravity.CENTER_VERTICAL or (if (dir > 0) Gravity.END else Gravity.START)
      setMargins(dp(90), 0, dp(90), 0)
      skipView.layoutParams = this
    }
    skipView.visibility = View.VISIBLE
    // Antippen: Video bleibt im Vollbild, nur die Sekunden sind zu sehen. Die Zeitleiste kommt nur bei gehaltener Taste dazu
    // (sonst spult man blind) oder bleibt stehen, wenn sie schon offen ist
    if (hold || ui.shown) ui.show()
    main.removeCallbacks(endSkip); main.postDelayed(endSkip, 1300)
  }

  // ---------- Senderliste ----------
  private val hideChans = Runnable { hideChannels() }
  private fun bumpChanTimer() { main.removeCallbacks(hideChans); main.postDelayed(hideChans, 20_000) }
  private fun showChannels() {
    if (chanItems.isEmpty()) { ui.show(); return }
    val rows = (if (chanHasPrev) listOf("↩  Vorheriger Sender: $prevName") else emptyList()) + chanItems
    chanList.adapter = object : android.widget.BaseAdapter() {
      override fun getCount() = rows.size
      override fun getItem(i: Int) = rows[i]
      override fun getItemId(i: Int) = i.toLong()
      override fun getView(i: Int, cv: View?, parent: ViewGroup?): View {
        val tv = (cv as? TextView) ?: TextView(this@MainActivity).apply {
          textSize = 17f; setPadding(dp(14), dp(11), dp(14), dp(11)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        tv.text = rows[i]
        val cur = i == chanIdx + (if (chanHasPrev) 1 else 0)
        tv.setTextColor(if (cur) 0xFFFF6B70.toInt() else Color.WHITE)
        tv.setTypeface(null, if (cur) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        return tv
      }
    }
    ui.hide()
    chanPanel.visibility = View.VISIBLE
    chanList.requestFocus()
    chanList.setSelection(chanIdx + (if (chanHasPrev) 1 else 0))
    bumpChanTimer()
  }
  private fun hideChannels() {
    main.removeCallbacks(hideChans)
    if (chanPanel.visibility != View.VISIBLE) return
    chanPanel.visibility = View.GONE
    playerView.requestFocus()
  }
  private fun pickChannel(pos: Int) {
    hideChannels()
    if (chanHasPrev && pos == 0) runJs("window.__player&&__player.prev&&__player.prev()")
    else runJs("window.__player&&__player.pick&&__player.pick(" + (pos - (if (chanHasPrev) 1 else 0)) + ")")
  }
  private var prevName = ""
  private val digitGo = Runnable {
    val n = digits; digits = ""
    if (n.isNotEmpty()) runJs("window.__player&&__player.num&&__player.num(${n.toInt()})")   // „010“ wäre in JavaScript die 8
  }
  // Ablauf eines Hinweises: den vorherigen Status (z. B. „Verbindung wird wiederhergestellt …“) wieder zeigen,
  // aber nur, wenn der Hinweis noch angezeigt wird (sonst hat ein neuerer Status ihn ersetzt).
  private val noticeOff = Runnable {
    val n = noticeText
    noticeText = null
    if (n != null && statusText == n) showStatus(statusBeforeNotice)
  }
  private fun notice(t: String, ms: Long = 4000) {
    if (stillAsk) return
    if (noticeText == null) statusBeforeNotice = statusText   // beim ersten Hinweis den Status davor merken
    noticeText = t
    showStatus(t); main.removeCallbacks(noticeOff); main.postDelayed(noticeOff, ms)
  }

  // ---------- Untertitel / Tonspur ----------
  private fun langName(code: String?): String {
    if (code.isNullOrEmpty() || code == "und") return "Standard"
    return try { java.util.Locale(code).getDisplayLanguage(java.util.Locale.GERMAN).replaceFirstChar { it.uppercase() } } catch (e: Exception) { code }
  }
  private fun showTracks(type: Int) {
    val p = player ?: return
    val rows = mutableListOf<String>(); val acts = mutableListOf<() -> Unit>()
    var sel = 0
    val textOff = p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
    if (type == C.TRACK_TYPE_TEXT) {
      rows += "Aus"; acts += {
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
          .clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        wantText = null; tellTrack(type, null, -1)
      }
    }
    var anySelected = false; var count = 0
    for (g in p.currentTracks.groups) {
      if (g.type != type) continue
      for (i in 0 until g.length) {
        if (!g.isTrackSupported(i)) continue
        val f = g.getTrackFormat(i); val at = count++
        var label = langName(f.language)
        if (!f.label.isNullOrEmpty() && f.label != f.language) label += " · " + f.label
        if (type == C.TRACK_TYPE_AUDIO && f.channelCount > 0) label += when (f.channelCount) { 1 -> " · Mono"; 2 -> " · Stereo"; 6 -> " · 5.1"; 8 -> " · 7.1"; else -> " · ${f.channelCount} Kanäle" }
        if ((f.selectionFlags and C.SELECTION_FLAG_FORCED) != 0) label += " (erzwungen)"
        val on = g.isTrackSelected(i) && !(type == C.TRACK_TYPE_TEXT && textOff)
        if (on) { sel = rows.size; anySelected = true }
        rows += label
        val mg = g.mediaTrackGroup; val idx = i
        acts += {
          p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(type, false)
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(mg, idx)).build()
          if (type == C.TRACK_TYPE_AUDIO) wantAudio = null else wantText = null
          tellTrack(type, f, at)
        }
      }
    }
    if (type == C.TRACK_TYPE_TEXT && !anySelected) sel = 0
    if (type == C.TRACK_TYPE_TEXT && rows.size <= 1) { notice("Dieser Titel hat keine Untertitel.", 3000); return }
    if (type == C.TRACK_TYPE_AUDIO) {
      // Zahnrad: Tonspuren und Schlaf-Timer
      if (rows.isEmpty()) { rows += "Tonspur: Standard"; acts += {} }
      // Wiedergabegeschwindigkeit (nur Filme/Serien; gilt wie bei Netflix nur für diesen Titel)
      if (!isLive) {
        val cur = p.playbackParameters.speed
        for (sp in floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f)) {
          val lbl = (if (sp == 1f) "1× (normal)" else (sp.toString().replace('.', ',').trimEnd('0').trimEnd(',') + "×"))
          rows += (if (Math.abs(cur - sp) < 0.01f) "▸  Tempo: " else "    Tempo: ") + lbl
          acts += { p.setPlaybackSpeed(sp); notice("Tempo: $lbl", 2500) }
        }
      }
      rows += "☾  " + sleepLabel(); acts += { setSleep(0) }
      for (m in intArrayOf(30, 60, 90, 120)) { rows += "☾  Schlaf-Timer: $m Minuten"; acts += { setSleep(m) } }
    }
    trackTitle.text = if (type == C.TRACK_TYPE_TEXT) "Untertitel" else if (isLive) "Tonspur & Schlaf-Timer" else "Ton, Tempo & Schlaf-Timer"
    trackActions = acts
    val chosen = sel
    trackList.adapter = object : android.widget.BaseAdapter() {
      override fun getCount() = rows.size
      override fun getItem(i: Int) = rows[i]
      override fun getItemId(i: Int) = i.toLong()
      override fun getView(i: Int, cv: View?, parent: ViewGroup?): View {
        val tv = (cv as? TextView) ?: TextView(this@MainActivity).apply { textSize = 17f; setPadding(dp(14), dp(11), dp(14), dp(11)) }
        tv.text = (if (i == chosen) "✓  " else "     ") + rows[i]
        tv.setTextColor(if (i == chosen) 0xFFFF6B70.toInt() else Color.WHITE)
        return tv
      }
    }
    ui.hide()
    trackPanel.visibility = View.VISIBLE
    trackList.requestFocus()
    trackList.setSelection(sel)
  }
  private fun hideTracks() {
    if (trackPanel.visibility != View.VISIBLE) return
    trackPanel.visibility = View.GONE
    playerView.requestFocus()
  }

  // ---------- nächste Folge ----------
  private val nextTick = object : Runnable {
    override fun run() {
      if (overlay.visibility != View.VISIBLE) return
      val p = player
      if (p != null && !isLive && introE > 0 && !introDismissed && !fixed()) {
        val pos = p.currentPosition
        introView.visibility = if (pos in (introS - 3000)..(introE - 4000) && nextView.visibility != View.VISIBLE) View.VISIBLE else View.GONE
      } else if (introView.visibility == View.VISIBLE) introView.visibility = View.GONE
      if (p != null && nextLabel.isNotEmpty() && !isLive && p.duration > 0) {
        val left = (p.duration - p.currentPosition) / 1000
        // Zeitpunkt nach Länge der Folge: 3,5 % (Abspann), mindestens 45 s, höchstens 100 s
        val win = (p.duration / 1000 * 35 / 1000).coerceIn(45L, 100L)
        // im Abspann (letzte 40 s): Knopf mit Countdown. OK startet die nächste Folge, sonst endet die Folge normal.
        if (left in 0..win && !nextDismissed && p.playbackState != Player.STATE_ENDED && p.duration > 3 * 60_000) {
          val head = "▶  $nextHead  ·  $left s"
          val sp = android.text.SpannableString(head + "\n" + nextLabel)
          sp.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, head.length, 0)
          sp.setSpan(android.text.style.RelativeSizeSpan(0.75f), head.length + 1, sp.length, 0)
          nextView.text = sp
          nextFill.level = (((win - left).coerceIn(0, win) * 10000) / win).toInt()
          nextView.visibility = View.VISIBLE
        } else nextView.visibility = View.GONE
      }
      main.postDelayed(this, 1000)
    }
  }

  // ---------- Speicher ----------
  private fun dirSize(f: File?): Long {
    if (f == null || !f.exists()) return 0
    if (f.isFile) return f.length()
    return (f.listFiles() ?: return 0).sumOf { dirSize(it) }
  }
  // Bilder- und Oberflächen-Zwischenspeicher leeren (Anmeldung, Einstellungen, Verlauf und Listen bleiben)
  private fun clearCaches() {
    try { webView.clearCache(true) } catch (e: Exception) {}
    Thread {
      try { HttpResponseCache.getInstalled()?.delete() } catch (e: Exception) {}
      try { cacheDir.listFiles()?.forEach { if (it.name != "WebView") it.deleteRecursively() } } catch (e: Exception) {}
      try { HttpResponseCache.install(File(cacheDir, "http"), 30L * 1024 * 1024) } catch (e: Exception) {}
    }.start()
  }

  // ---------- Schlaf-Timer ----------
  private fun setSleep(min: Int) {
    main.removeCallbacks(sleepTick); sleepWarned = false
    sleepAt = if (min > 0) SystemClock.uptimeMillis() + min * 60_000L else 0L
    notice(if (min > 0) "Schlaf-Timer: Wiedergabe endet in $min Minuten." else "Schlaf-Timer aus.", 3000)
    if (min > 0) main.postDelayed(sleepTick, 5000)
  }
  private val sleepTick: Runnable = object : Runnable {
    override fun run() {
      if (sleepAt == 0L) return
      val left = sleepAt - SystemClock.uptimeMillis()
      if (left <= 0) {
        sleepAt = 0; sleepWarned = false
        if (overlay.visibility == View.VISIBLE) {
          reportTime(); hidePlayer()
          runJs("window.__player&&__player.back&&__player.back()")
          runJs("window.__player&&__player.slept&&__player.slept()")
        }
        return
      }
      if (left <= 60_000 && !sleepWarned && overlay.visibility == View.VISIBLE) {
        sleepWarned = true
        notice("Schlaf-Timer: Wiedergabe endet in 1 Minute. Beliebige Taste = 15 Minuten länger.", 15_000)
      }
      main.postDelayed(this, if (left <= 70_000) 1000 else 5000)
    }
  }
  private fun sleepLabel(): String {
    if (sleepAt == 0L) return "Schlaf-Timer: aus"
    val m = ((sleepAt - SystemClock.uptimeMillis()) / 60_000L).coerceAtLeast(0) + 1
    return "Schlaf-Timer: noch $m Min."
  }

  private fun endSyncTest() {
    if (!syncTest) return
    syncTest = false; syncMeter.active = false
    main.removeCallbacks(syncTick)
    player?.repeatMode = Player.REPEAT_MODE_OFF
    runJs("window.__player&&__player.avOffset&&__player.avOffset($avOffsetMs)")
  }
  private fun hidePlayer() {
    main.removeCallbacks(stillTick); stillAsk = false
    main.removeCallbacks(noticeOff); noticeText = null; statusBeforeNotice = null
    main.removeCallbacks(bgRelease); bgStopped = false
    reportQuality(true)
    endSyncTest(); ui.hide()
    if (sleepAt > 0) { sleepAt = 0; sleepWarned = false; main.removeCallbacks(sleepTick) }
    playerOpen = false
    qUrl = ""
    playToken++
    dropSkip(); main.removeCallbacks(endSkip); endSkip.run()
    hideChannels(); hideTracks(); nextView.visibility = View.GONE; nextLabel = ""; main.removeCallbacks(nextTick)
    // eingetippte Sendernummer nicht nach dem Schließen noch umsetzen (sonst startet ein Sender ohne Player)
    main.removeCallbacks(digitGo); digits = ""
    introView.visibility = View.GONE; introE = 0
    retryTask?.let { main.removeCallbacks(it) }; retryTask = null
    main.removeCallbacks(watchdog); showStatus(null)
    // Bildrate erst nach einer Minute ohne Wiedergabe zurückstellen: beim Umschalten kein erneutes Schwarzbild
    main.removeCallbacks(restoreLater); main.postDelayed(restoreLater, 60_000); fpsToken = -1
    val wasShown = overlay.visibility == View.VISIBLE
    player?.let { it.playWhenReady = false; it.stop(); it.clearMediaItems() }
    overlay.visibility = View.GONE
    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    // Fokus nur zurueckgeben, wenn der Player wirklich offen war (sonst springt die Auswahl unnoetig)
    if (wasShown || !webView.isFocusable) {
      webView.isFocusable = true
      webView.isFocusableInTouchMode = true
      webView.requestFocus()
    }
  }

  private val ticker = object : Runnable {
    override fun run() {
      if (overlay.visibility != View.VISIBLE) return   // gestoppt bis zum naechsten showPlayer
      val p = player
      if (p != null && p.isPlaying && !isLive) {
        val pos = p.currentPosition / 1000.0
        val dur = if (p.duration > 0) p.duration / 1000.0 else 0.0
        if (shownSeq == playSeq) runJs("window.__player&&__player.time&&__player.time($pos,$dur,$shownSeq)")
      }
      main.postDelayed(this, 5000)
    }
  }
  private fun startTimer() { main.removeCallbacks(ticker); main.postDelayed(ticker, 5000) }

  private fun runJs(js: String) { webView.post { webView.evaluateJavascript(js, null) } }
  private fun jsStr(s: String?): String = org.json.JSONObject.quote(s ?: "")   // auch Zeilenumbrüche (Sprachsuche)

  // Berührung (Handy/Tablet) zählt als Bedienung; Tippen beantwortet "Schaust du noch?" mit weiterschauen
  override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
    if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
      lastInputAt = SystemClock.uptimeMillis()
      if (stillAsk && overlay.visibility == View.VISIBLE) { stillAnswer(true); return true }
    }
    return super.dispatchTouchEvent(ev)
  }
  override fun dispatchKeyEvent(event: KeyEvent): Boolean {
    val k = event.keyCode
    val down = event.action == KeyEvent.ACTION_DOWN
    if (down) lastInputAt = SystemClock.uptimeMillis()
    // "Schaust du noch?" offen: OK = weiter, Zurück = beenden, andere Tasten = weiter (Lautstärke bleibt beim System)
    if (stillAsk && overlay.visibility == View.VISIBLE &&
        k != KeyEvent.KEYCODE_VOLUME_UP && k != KeyEvent.KEYCODE_VOLUME_DOWN && k != KeyEvent.KEYCODE_VOLUME_MUTE) {
      if (down && event.repeatCount == 0) stillAnswer(k != KeyEvent.KEYCODE_BACK)
      return true
    }
    // Eingebauter Browser (YouTube-Trailer): die Pfeile wählen Videos (ytnav.js), OK spielt, Zurück schließt den Player,
    // geht eine Seite zurück bzw. schließt den Browser. Nur beim Tippen im Suchfeld gehen links/rechts/OK an die Seite.
    browser?.let { b ->
      if (down) browserTouched = true
      val name = when (k) {
        KeyEvent.KEYCODE_DPAD_UP -> "up"; KeyEvent.KEYCODE_DPAD_DOWN -> "down"
        KeyEvent.KEYCODE_DPAD_LEFT -> "left"; KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> "ok"
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> "playpause"
        else -> ""
      }
      if (name.isNotEmpty()) {
        if (!down) return true
        // gehaltene Taste: höchstens alle 120 ms ein Schritt
        val now = SystemClock.uptimeMillis()
        if (event.repeatCount > 0 && (name == "ok" || browserPending || now - browserKeyAt < 120)) return true
        browserKeyAt = now
        val ev = KeyEvent(event)
        browserPending = true
        b.evaluateJavascript("window.__ipfx?__ipfx.key('$name'):'native'") { r ->
          browserPending = false
          if (browser !== b || r == null || !r.contains("native")) return@evaluateJavascript
          b.dispatchKeyEvent(ev)
          b.dispatchKeyEvent(KeyEvent.changeAction(ev, KeyEvent.ACTION_UP))
          // OK auf dem Suchfeld: Bildschirmtastatur sicher öffnen
          if (r.contains("native-ime")) try {
            b.requestFocus()
            (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(b, 0)
          } catch (e: Exception) {}
        }
        return true
      }
      when (k) {
        KeyEvent.KEYCODE_BACK -> {
          if (down && event.repeatCount == 0) b.evaluateJavascript("window.__ipfx?__ipfx.back():false") { r ->
            if (browser !== b || r == "true") return@evaluateJavascript
            // die Zustimmungsseite (consent.youtube.com) beim Zurückgehen überspringen
            val h = b.copyBackForwardList()
            var steps = 1
            while (h.currentIndex - steps >= 0 && (h.getItemAtIndex(h.currentIndex - steps)?.url ?: "").contains("consent.")) steps++
            if (h.currentIndex - steps >= 0) b.goBackOrForward(-steps) else closeBrowser()
          }
          return true
        }
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> return super.dispatchKeyEvent(event)
        else -> { b.dispatchKeyEvent(event); return true }
      }
    }
    if (overlay.visibility == View.VISIBLE) {
      // Lautstaerke & Co. bleiben beim System
      if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE) {
        return super.dispatchKeyEvent(event)
      }
      val p = player
      // Schlaf-Timer läuft gleich ab: jede Taste verlängert um 15 Minuten
      if (sleepWarned && sleepAt > 0 && down) {
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_MEDIA_STOP) { sleepAt = 0; sleepWarned = false; showStatus(null) }
        else {
          if (event.repeatCount == 0) { sleepAt = SystemClock.uptimeMillis() + 15 * 60_000L; sleepWarned = false; notice("Schlaf-Timer um 15 Minuten verlängert.", 3000) }
          return true
        }
      }
      // Ton-Test: links/rechts verschiebt den Ton in 10-ms-Schritten, hoch/runter in 50 ms
      if (syncTest) {
        val step = when (k) { KeyEvent.KEYCODE_DPAD_LEFT -> -10; KeyEvent.KEYCODE_DPAD_RIGHT -> 10; KeyEvent.KEYCODE_DPAD_DOWN -> -50; KeyEvent.KEYCODE_DPAD_UP -> 50; else -> 0 }
        if (step != 0) {
          if (down) { setAvOffset(avOffsetMs + step); showSyncInfo() }
          return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) {
          if (!down) { setAvOffset(0); showSyncInfo() }
          return true
        }
      }
      val ctrl = ui.shown
      val skipping = skipActive && !isLive && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)
      val inButtons = ui.inButtons && !skipping     // Nutzer bewegt sich in den Knöpfen, der Besetzung oder den Folgen
      val first = down && event.repeatCount == 0
      // Wiedergabe-Tasten (Play/Pause der Fernbedienung) wirken immer: auch bei offener Senderliste oder Tonspur-Menü
      // und wenn ein Knopf der Leiste ausgewählt ist (vorher ging die Taste dort ins Leere)
      if (k == KeyEvent.KEYCODE_MEDIA_PLAY || k == KeyEvent.KEYCODE_MEDIA_PAUSE || k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
        if (first && p != null) {
          val playing = p.isPlaying || (p.playWhenReady && p.playbackState == Player.STATE_BUFFERING)
          if (k == KeyEvent.KEYCODE_MEDIA_PLAY || (k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && !playing)) p.play() else p.pause()
          if (trackPanel.visibility != View.VISIBLE && chanPanel.visibility != View.VISIBLE) ui.show()
        }
        return true
      }
      // "Nächste Folge" / "Intro überspringen" sichtbar: OK gilt diesem Knopf, auch wenn die Leiste gerade
      // eingeblendet ist (außer man hat dort bewusst einen anderen Knopf als Play/Pause gewählt)
      val okKey0 = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER
      val onDefault = !inButtons
      if (okKey0 && !down && swallowOkUp && trackPanel.visibility != View.VISIBLE && chanPanel.visibility != View.VISIBLE) { swallowOkUp = false; return true }
      if (okKey0 && onDefault && trackPanel.visibility != View.VISIBLE && chanPanel.visibility != View.VISIBLE) {
        if (introView.visibility == View.VISIBLE && p != null) {
          if (first) { introView.visibility = View.GONE; introDismissed = true; dropSkip(); p.seekTo(introE); ui.hide(); swallowOkUp = true }
          return true
        }
        if (nextView.visibility == View.VISIBLE) {
          if (first) { nextView.visibility = View.GONE; nextLabel = ""; swallowOkUp = true; reportTime(); runJs("window.__player&&__player.next&&__player.next()") }
          return true
        }
      }
      if (DEBUG_LOG) android.util.Log.d("IPFLIX", "key=$k down=$down list=${chanPanel.visibility} focus=${window.currentFocus?.javaClass?.simpleName} ctrl=$ctrl inButtons=$inButtons")
      // Untertitel-/Tonspur-Menü offen: Android bewegt die Auswahl; Zurück schließt es
      if (trackPanel.visibility == View.VISIBLE) {
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_DPAD_RIGHT) { if (first) hideTracks(); return true }
        val okKey = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (okKey && swallowOkUp) { if (!down) swallowOkUp = false; return true }
        return super.dispatchKeyEvent(event)
      }
      // Senderliste offen: Android bewegt die Auswahl; Zurück/links schließt sie
      if (chanPanel.visibility == View.VISIBLE) {
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_DPAD_LEFT) { if (first) hideChannels(); return true }
        // das Loslassen der OK-Taste, die die Liste geöffnet hat, darf keinen Sender auswählen
        val okKey = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (okKey && swallowOkUp) { if (!down) swallowOkUp = false; return true }
        bumpChanTimer()
        return super.dispatchKeyEvent(event)
      }
      // Menütaste: Zahnrad-Menü (Tonspur, Tempo, Schlaf-Timer), wie der Zahnrad-Knopf
      if (k == KeyEvent.KEYCODE_MENU) { if (first && p != null) showTracks(C.TRACK_TYPE_AUDIO); return true }
      // Sendernummer eintippen (Fernbedienungen mit Zifferntasten)
      if (isLive && k >= KeyEvent.KEYCODE_0 && k <= KeyEvent.KEYCODE_9) {
        if (first && digits.length < 4) {
          digits += (k - KeyEvent.KEYCODE_0).toString()
          notice("Sender $digits", 1800)
          main.removeCallbacks(digitGo); main.postDelayed(digitGo, 1500)
        }
        return true
      }
      if (isLive && k == KeyEvent.KEYCODE_LAST_CHANNEL) { if (first) runJs("window.__player&&__player.prev&&__player.prev()"); return true }
      if (k == KeyEvent.KEYCODE_BACK) {
        if (first && !inButtons && nextView.visibility == View.VISIBLE) { nextDismissed = true; nextView.visibility = View.GONE; return true }
        if (first && !inButtons && introView.visibility == View.VISIBLE) { introDismissed = true; introView.visibility = View.GONE; return true }
        if (first) {
          if (inButtons) ui.back()
          else { reportTime(); hidePlayer(); runJs("window.__player&&__player.back&&__player.back()") }
        }
        return true
      }
      if (first) {
        when (k) {
          KeyEvent.KEYCODE_CHANNEL_UP -> { runJs("window.__player&&__player.switch&&__player.switch(1)"); return true }
          KeyEvent.KEYCODE_CHANNEL_DOWN -> { runJs("window.__player&&__player.switch&&__player.switch(-1)"); return true }
          KeyEvent.KEYCODE_MEDIA_NEXT -> if (isLive) { runJs("window.__player&&__player.switch&&__player.switch(1)"); return true }
          KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (isLive) { runJs("window.__player&&__player.switch&&__player.switch(-1)"); return true }
        }
      }
      // In den Knöpfen, der Besetzung oder den Folgen: PlayerUi führt die Auswahl selbst
      // (Spul-Tasten gehören immer zum Überspringen unten, auch wenn ein Knopf ausgewählt ist)
      if (inButtons && k != KeyEvent.KEYCODE_MEDIA_FAST_FORWARD && k != KeyEvent.KEYCODE_MEDIA_REWIND) {
        val dir = when (k) {
          KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT; KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
          KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP; KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN; else -> 0
        }
        if (dir != 0) {
          // hoch/runter nur einmal je Druck, links/rechts blättert beim Halten weiter
          if (down && (first || dir == View.FOCUS_LEFT || dir == View.FOCUS_RIGHT)) { ui.move(dir); overlay.post { liftHints() } }
          return true
        }
        if (okKey0) { if (first) ui.activate(); return true }
        return super.dispatchKeyEvent(event)
      }
      val isOk = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                 k == KeyEvent.KEYCODE_SPACE
      when (k) {
        KeyEvent.KEYCODE_DPAD_UP -> {
          if (first) { if (isLive && !ctrl) runJs("window.__player&&__player.switch&&__player.switch(1)") else if (ctrl) ui.focusTop() else ui.show() }
          return true
        }
        KeyEvent.KEYCODE_DPAD_DOWN -> {
          if (first) { if (isLive && !ctrl) runJs("window.__player&&__player.switch&&__player.switch(-1)") else focusButtons() }
          return true
        }
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND -> {
          if (down) {
            // Live: nur spulen, wenn der Anbieter ein Zeitfenster liefert; sonst Leiste zeigen
            if (isLive && p?.isCurrentMediaItemSeekable != true) { if (first) ui.focusIcons() }
            else {
              // Filme/Serien: jeder Druck 10 s; gedrückt halten spult immer schneller (30 s, dann 60 s)
              val now = SystemClock.uptimeMillis()
              if (first || now - lastTap >= 220) {
                val dir = if (k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) 1 else -1
                val step = when { event.repeatCount >= 25 -> 60; event.repeatCount >= 8 -> 30; else -> 10 }
                skip(dir, step, event.repeatCount >= 8); lastTap = now
              }
            }
          }
          return true
        }
      }
      if (isOk) {
        // OK: Live = Senderliste öffnen; Filme = Pause/Weiter
        if (first && p != null) {
          if (isLive && !ctrl) { swallowOkUp = true; showChannels() }
          else { if (p.isPlaying || (p.playWhenReady && p.playbackState == Player.STATE_BUFFERING)) p.pause() else p.play(); ui.show() }
        }
        return true
      }
      playerView.dispatchKeyEvent(event)
      return true
    }
    // Menütaste: Konto-Menü der Oberfläche (wie das Profil-Symbol)
    if (k == KeyEvent.KEYCODE_MENU) {
      if (down && event.repeatCount == 0) runJs("window.__menuKey&&window.__menuKey()")
      return true
    }
    if (k == KeyEvent.KEYCODE_BACK) {
      if (down && event.repeatCount == 0) {
        webView.evaluateJavascript("(window.__appBack&&window.__appBack())?'1':'0'") { r ->
          // Auf der Startseite die App nur in den Hintergrund legen (Zustand bleibt erhalten).
          if (r == null || r.trim('"') != "1") moveTaskToBack(true)
        }
      }
      return true
    }
    // OK auf einem Eingabefeld oeffnet die Bildschirmtastatur: Oberflaeche schiebt das Feld nach oben
    if (!down && (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
      val handled = super.dispatchKeyEvent(event)
      runJs("window.__kbd&&__kbd()")
      return handled
    }
    return super.dispatchKeyEvent(event)
  }

  // App verlassen (z. B. Home-Taste): Sehzeit und Fortschritt sichern; beim Zurueckkommen neu beginnen
  override fun onPause() {
    reportTime()
    runJs("window.__player&&__player.hidden&&__player.hidden()")
    super.onPause(); player?.pause()
    // YouTube-Trailer im eingebauten Browser nicht im Hintergrund weiterlaufen lassen (Ton lief sonst weiter)
    browser?.let { try { it.onPause() } catch (e: Exception) {} }
  }
  // Film/Serie im Hintergrund: nach kurzer Zeit Puffer (bis ca. 200 MB) und Anbieter-Verbindung freigeben.
  // Auf dem 2-GB-Stick beendet Android sonst gern die ganze App im Hintergrund; viele Anbieter erlauben
  // außerdem nur eine Verbindung. Beim Zurückkommen lädt onResume an derselben Stelle neu (weiter pausiert).
  private var bgStopped = false
  private var bgPosMs = 0L
  private val bgRelease = Runnable {
    val p = player ?: return@Runnable
    if (isLive || syncTest || overlay.visibility != View.VISIBLE || bgStopped) return@Runnable
    if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return@Runnable
    if (p.playbackState == Player.STATE_ENDED) return@Runnable
    // auch mitten im Wiederverbinden nach einem Fehler: sonst liefen die Versuche weiter und die neue Verbindung
    // blieb im Hintergrund offen
    bgPosMs = p.currentPosition; bgStopped = true
    main.removeCallbacks(watchdog); retryTask?.let { main.removeCallbacks(it) }; retryTask = null
    p.playWhenReady = false; p.stop()
    android.util.Log.i("IPFLIX", "Hintergrund: Puffer freigegeben bei ${bgPosMs / 1000} s")
  }
  override fun onStop() {
    super.onStop()
    main.removeCallbacks(restoreLater); restoreMode()   // App verlassen: Fernseher wieder auf die normale Bildrate
    // Bildrate beim nächsten Abspielen erneut anpassen (sonst lief z. B. ein 24p-Film nach der Rückkehr mit 60 Hz)
    fpsToken = -1
    toBackground()
  }
  private fun toBackground() {
    main.removeCallbacks(bgRelease)
    if (overlay.visibility != View.VISIBLE) return
    player?.pause()   // auch, wenn der Start erst zwischen onPause und onStop kam
    if (!isLive) main.postDelayed(bgRelease, BG_RELEASE_MS)
    // Live im Hintergrund (Home-Taste, Fernseher aus): Verbindung zum Anbieter freigeben (oft nur eine erlaubt).
    // Beim Zurückkommen verbindet onResume neu.
    else { reportQuality(true); qReady = false; qToken = -1; main.removeCallbacks(watchdog); retryTask?.let { main.removeCallbacks(it) }; retryTask = null; player?.stop() }
  }
  override fun onResume() {
    super.onResume()
    runJs("window.__player&&__player.shown&&__player.shown()")
    updater.resumed()
    // Rückkehr zählt als Bedienung (sonst käme nach einer Nacht im Standby sofort „Schaust du noch?“)
    if (!stillAsk) lastInputAt = SystemClock.uptimeMillis()
    browser?.let { try { it.onResume() } catch (e: Exception) {} }
    main.removeCallbacks(bgRelease)
    val p = player
    // Live nach der Rückkehr frisch verbinden (die alte Verbindung ist oft schon weg)
    if (p != null && isLive && overlay.visibility == View.VISIBLE && !stillAsk) { reload(play = true); main.removeCallbacks(watchdog); main.postDelayed(watchdog, 1000) }
    // Film, dessen Puffer im Hintergrund freigegeben wurde: an derselben Stelle neu laden, pausiert lassen
    if (bgStopped) {
      bgStopped = false
      if (p != null && !isLive && overlay.visibility == View.VISIBLE) {
        if (!stillAsk) showStatus(null)   // z. B. „Keine Internetverbindung“ von vorher
        reload(play = false, atMs = bgPosMs)
        main.removeCallbacks(watchdog); main.postDelayed(watchdog, 1000)
        ui.show()
      }
    }
  }

  // ---------- Sprachsuche ----------
  // Zuerst die Spracherkennung direkt (SpeechRecognizer, Anzeige „Sprich jetzt“ in der Oberfläche). Geht das auf dem
  // Gerät nicht, das Spracheingabe-Fenster von Google. Klappt beides nicht, sagt die Oberfläche es mit Grund.
  private var speech: android.speech.SpeechRecognizer? = null
  private var voiceTag = "de-DE"
  private var voiceWhy = ""        // warum der direkte Weg nicht ging (steht in der Meldung)
  private var voiceWindowAt = 0L
  private val voiceGuard = Runnable { voiceFailed("Zeit") }

  private fun voiceUi(state: String, text: String = "") = runJs("window.__player&&__player.voiceUi&&__player.voiceUi(" + jsStr(state) + "," + jsStr(text) + ")")
  private fun voiceIntent() = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
    putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, voiceTag)
    putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Film, Serie oder Sender sagen")
  }

  private fun startVoice(lang: String) {
    voiceTag = when (lang) { "tr" -> "tr-TR"; "en" -> "en-US"; "fr" -> "fr-FR"; "es" -> "es-ES"; "it" -> "it-IT"; "pl" -> "pl-PL"
                             "nl" -> "nl-NL"; "pt" -> "pt-PT"; "ru" -> "ru-RU"; "ar" -> "ar-SA"; else -> "de-DE" }
    voiceWhy = ""
    if (!android.speech.SpeechRecognizer.isRecognitionAvailable(this)) return voiceFailed("kein Dienst")
    if (android.os.Build.VERSION.SDK_INT >= 23 && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
      requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), VOICE_REQ)
      return
    }
    listen()
  }

  override fun onRequestPermissionsResult(req: Int, perms: Array<out String>, res: IntArray) {
    super.onRequestPermissionsResult(req, perms, res)
    if (req != VOICE_REQ || res.isEmpty()) return
    if (res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) listen() else voiceFailed("Mikrofon nicht erlaubt")
  }

  private fun listen() {
    endVoice()
    val sr = try { android.speech.SpeechRecognizer.createSpeechRecognizer(this) } catch (e: Exception) { return voiceFailed("Start") }
    speech = sr
    fun texts(b: Bundle?) = b?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull { !it.isNullOrBlank() }
    sr.setRecognitionListener(object : android.speech.RecognitionListener {
      private var heard = ""
      private fun mine() = speech === sr
      override fun onReadyForSpeech(p: Bundle?) { if (mine()) { voiceUi("listen"); guard(15_000) } }
      override fun onBeginningOfSpeech() { if (mine()) guard(20_000) }
      override fun onRmsChanged(v: Float) {}
      override fun onBufferReceived(b: ByteArray?) {}
      override fun onEndOfSpeech() { if (mine()) { voiceUi("work", heard); guard(10_000) } }
      override fun onPartialResults(b: Bundle?) { if (mine()) texts(b)?.let { heard = it; voiceUi("partial", it) } }
      override fun onEvent(t: Int, b: Bundle?) {}
      override fun onResults(b: Bundle?) {
        if (!mine()) return
        val t = texts(b) ?: heard
        endVoice()
        if (t.isBlank()) voiceUi("error", "Nichts verstanden. Bitte noch einmal versuchen.") else voiceResult(t)
      }
      override fun onError(code: Int) {
        if (!mine()) return
        endVoice()
        when (code) {
          android.speech.SpeechRecognizer.ERROR_NO_MATCH, android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
            if (heard.isNotBlank()) voiceResult(heard) else voiceUi("error", "Nichts verstanden. Bitte noch einmal versuchen und nah am Mikrofon der Fernbedienung sprechen.")
          android.speech.SpeechRecognizer.ERROR_NETWORK, android.speech.SpeechRecognizer.ERROR_NETWORK_TIMEOUT, android.speech.SpeechRecognizer.ERROR_SERVER ->
            voiceUi("error", "Die Spracherkennung von Google antwortet nicht. Bitte die Internetverbindung prüfen.")
          else -> voiceFailed("Fehler $code")
        }
      }
    })
    voiceUi("wait")
    guard(8_000)
    try { sr.startListening(voiceIntent().putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra("calling_package", packageName)) }
    catch (e: Exception) { voiceFailed("Start") }
  }
  private fun guard(ms: Long) { main.removeCallbacks(voiceGuard); main.postDelayed(voiceGuard, ms) }

  private fun endVoice() {
    main.removeCallbacks(voiceGuard)
    val sr = speech ?: return
    speech = null
    try { sr.cancel() } catch (e: Exception) {}
    try { sr.destroy() } catch (e: Exception) {}   // manche Geräte melden hier „Service not registered“
  }
  private fun voiceResult(t: String) {
    voiceUi("end")
    runJs("window.__player&&__player.voice&&__player.voice(" + jsStr(t) + ")")
  }
  // Der direkte Weg ging nicht: Spracheingabe-Fenster von Google versuchen
  private fun voiceFailed(why: String) {
    endVoice()
    voiceWhy = why
    voiceUi("end")
    voiceWindowAt = SystemClock.uptimeMillis()
    try { @Suppress("DEPRECATION") startActivityForResult(voiceIntent(), VOICE_REQ) } catch (e: Exception) { voiceGaveUp() }
  }
  private fun voiceGaveUp() = voiceUi("none", voiceWhy)

  @Deprecated("startActivityForResult")
  override fun onActivityResult(req: Int, res: Int, data: Intent?) {
    @Suppress("DEPRECATION") super.onActivityResult(req, res, data)
    if (req != VOICE_REQ) return
    val text = data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull { !it.isNullOrBlank() }
    if (res == RESULT_OK && text != null) return voiceResult(text)
    // sofort wieder zu: das Fenster gibt es zwar, es funktioniert auf diesem Gerät aber nicht. Sonst hat man selbst abgebrochen.
    if (SystemClock.uptimeMillis() - voiceWindowAt < 1500 || res != RESULT_CANCELED) voiceGaveUp()
  }

  override fun onDestroy() {
    endVoice()
    closeBrowser()
    try { pair.stop() } catch (e: Exception) {}
    try { updater.close() } catch (e: Exception) {}
    ui.close()
    try { probeExec.shutdownNow() } catch (e: Exception) {}   // sonst bleibt bei jedem Neuaufbau ein Thread zurück
    main.removeCallbacksAndMessages(null)
    player?.release(); player = null
    try { webView.destroy() } catch (e: Exception) {}
    netCallback?.let { try { (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it) } catch (e: Exception) {} }
    netCallback = null
    super.onDestroy()
  }

  companion object {
    const val UA = "IPTVSmartersPro"
    const val VOICE_REQ = 42
    const val LIVE_START_US = 2_500_000L
    const val LIVE_REBUFFER_US = 6_000_000L
    const val DEBUG_LOG = false
    const val RECONNECT = "Verbindung wird wiederhergestellt …"
    // so lange darf ein pausierter Film im Hintergrund seinen Puffer und die Anbieter-Verbindung behalten
    const val BG_RELEASE_MS = 20_000L
    private var lastUiGone = -100000L
  }

  private fun matchParent() = FrameLayout.LayoutParams(
    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
