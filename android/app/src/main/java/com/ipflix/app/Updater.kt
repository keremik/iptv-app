package com.ipflix.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

// Update aus der App heraus: version.json auf GitHub mit der eigenen Version vergleichen, tv.apk laden, prüfen
// (Prüfsumme, Paketname, höhere Version, gleicher Signaturschlüssel) und an den Android-Installer geben.
// Die Adressen stehen fest im Code, die Oberfläche kann keine andere Quelle angeben.
// Rückmeldungen an die Oberfläche als JSON: {"s":"avail|none|progress|ready|open|error", …}
class Updater(private val act: Activity, private val send: (String) -> Unit) {
  private class Info(val code: Long, val name: String, val size: Long, val sha: String, val notes: String)

  private val exec = Executors.newSingleThreadExecutor()
  private val dir = File(act.filesDir, "update")
  private var bases = listOf(
    "https://keremik.github.io/iptv-app/",
    "https://raw.githubusercontent.com/keremik/iptv-app/main/")
  @Volatile private var info: Info? = null
  @Volatile private var cancelled = false
  @Volatile private var conn: HttpURLConnection? = null

  private val pm get() = act.packageManager
  private val own: PackageInfo by lazy { pm.getPackageInfo(act.packageName, sigFlags()) }

  // content://-Übergabe an den Installer gibt es ab Android 7
  fun supported() = Build.VERSION.SDK_INT >= 24
  fun version(): String = JSONObject().put("code", code(own)).put("name", own.versionName ?: "").put("update", supported()).toString()

  // nur zum Testen (Debug-Version): andere Quelle
  fun testBase(url: String) {
    if (act.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) bases = listOf(url)
  }

  // Reste eines bereits installierten Updates löschen (eine Datei belegt ca. 6 MB)
  fun cleanup() = run {
    val f = dir.listFiles() ?: return@run
    f.forEach { if ((it.name.removePrefix("ipflix-").removeSuffix(".apk").toLongOrNull() ?: 0) <= code(own)) it.delete() }
  }

  fun check() = run {
    if (!supported()) { say("none"); return@run }
    try {
      val i = fetchInfo()
      info = i
      if (i.code > code(own)) say("avail", "name" to i.name, "code" to i.code, "size" to i.size, "notes" to i.notes)
      else say("none")
    } catch (e: Exception) { say("error", "at" to "check", "msg" to why(e)) }
  }

  fun start() {
    cancelled = false
    run {
      try {
        val i = info ?: fetchInfo().also { info = it }
        if (i.code <= code(own)) { say("none"); return@run }
        val f = File(dir, fileName(i.code))
        // schon geladen (z. B. weil Android die App nach der Freigabe „Unbekannte Apps“ neu gestartet hat): nicht noch einmal
        if (!(f.isFile && f.length() == i.size && sha(f) == i.sha)) load(i, f)
        verify(f, i)
        if (cancelled) return@run
        say("ready")
        act.runOnUiThread { install(f) }
      } catch (e: Exception) {
        info = null   // beim nächsten Versuch die Angaben frisch holen
        if (!cancelled) say("error", "at" to "load", "msg" to why(e))
      }
    }
  }

  fun cancel() { cancelled = true; waiting = null; val c = conn; Thread { try { c?.disconnect() } catch (e: Exception) {} }.start() }
  fun close() { cancel(); exec.shutdownNow() }

  private fun run(f: () -> Unit) { try { exec.execute { try { f() } catch (e: Exception) { android.util.Log.w("IPFLIX", "Update: $e") } } } catch (e: Exception) {} }

  private fun fetchInfo(): Info {
    var last: Exception? = null
    for (b in bases) try {
      val c = open(b + "version.json?t=" + System.currentTimeMillis())
      val txt = try { c.inputStream.use { s -> String(s.readBytes().also { if (it.size > 20_000) throw Fail("Unerwartete Antwort vom Update-Server.") }) } } finally { c.disconnect() }
      val o = JSONObject(txt)
      val i = Info(o.getLong("code"), o.getString("name"), o.getLong("size"), o.getString("sha256").lowercase(), o.optString("notes"))
      if (i.size !in 1..200_000_000L || !Regex("[0-9a-f]{64}").matches(i.sha)) throw Fail("Unerwartete Antwort vom Update-Server.")
      return i
    } catch (e: Exception) { last = e }
    throw last ?: IOException("keine Adresse")
  }

  private fun load(i: Info, out: File) {
    dir.mkdirs()
    dir.listFiles()?.forEach { it.delete() }
    // Platz für die Datei selbst und für die Installation daneben
    if (dir.usableSpace < i.size * 5) throw Fail("Zu wenig freier Speicher. Bitte in den Android-Einstellungen Platz schaffen und noch einmal versuchen.")
    var last: Exception? = null
    for (b in bases) {
      val part = File(dir, "laden.tmp")
      try {
        val c = open(b + "tv.apk?v=" + i.code); conn = c
        val md = MessageDigest.getInstance("SHA-256")
        var n = 0L; var pct = -1
        try {
          c.inputStream.use { ins -> part.outputStream().use { os ->
            val buf = ByteArray(64 * 1024)
            while (true) {
              if (cancelled) throw IOException("abgebrochen")
              val r = ins.read(buf); if (r < 0) break
              os.write(buf, 0, r); md.update(buf, 0, r); n += r
              if (n > i.size) throw Fail(MISMATCH)
              val p = (n * 100 / i.size).toInt()
              if (p != pct) { pct = p; say("progress", "p" to p) }
            }
          } }
        } finally { conn = null; c.disconnect() }
        if (n < i.size) throw IOException("Übertragung abgebrochen ($n von ${i.size})")
        if (hex(md.digest()) != i.sha) throw Fail(MISMATCH)
        if (!part.renameTo(out)) throw IOException("Datei lässt sich nicht speichern")
        return
      } catch (e: Exception) {
        part.delete(); last = e
        if (cancelled) throw e
      }
    }
    throw last ?: IOException("keine Adresse")
  }

  // Android prüft die Signatur beim Installieren selbst; hier vorab, damit eine falsche Datei gar nicht erst angeboten wird
  private fun verify(f: File, i: Info) {
    val p = pm.getPackageArchiveInfo(f.path, sigFlags())
    if (p == null || p.packageName != act.packageName || code(p) != i.code) { f.delete(); throw Fail(MISMATCH) }
    val a = certs(own); val b = certs(p)
    // manche Android-Versionen liefern bei einer Datei keine Signaturen: dann entscheidet der Installer
    if (b.isNotEmpty() && a != b) { f.delete(); throw Fail("Das Update ist nicht mit dem IPFLIX-Schlüssel signiert und wird nicht installiert.") }
  }

  // Android TV kehrt nach der Freigabe „Unbekannte Apps“ nicht in den Installer zurück, sondern in die App:
  // war sie beim Öffnen des Installers noch nicht erteilt und ist es jetzt, geht es von selbst weiter.
  private var waiting: File? = null
  private fun allowed() = Build.VERSION.SDK_INT < 26 || try { pm.canRequestPackageInstalls() } catch (e: Exception) { true }
  fun resumed() {
    val f = waiting ?: return
    if (allowed()) { waiting = null; if (!cancelled && f.isFile) install(f) }
  }

  private fun install(f: File) {
    waiting = if (allowed()) null else f
    try {
      val uri = FileProvider.getUriForFile(act, act.packageName + ".update", f)
      act.startActivity(Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, "application/vnd.android.package-archive")
        // eigenes Fenster: in dem der App schlösse Android den Installer beim Ersetzen mit, und „Öffnen“ am Ende fehlte
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
      say("open", "ask" to (waiting != null))
    } catch (e: ActivityNotFoundException) {
      say("error", "at" to "install", "msg" to "Auf diesem Gerät fehlt der Android-Installer.")
    } catch (e: Exception) {
      say("error", "at" to "install", "msg" to "Der Android-Installer ließ sich nicht öffnen.")
    }
  }

  private fun open(url: String): HttpURLConnection {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 15_000; c.readTimeout = 30_000; c.useCaches = false
    c.setRequestProperty("User-Agent", "IPFLIX"); c.setRequestProperty("Accept-Encoding", "identity")
    val code = try { c.responseCode } catch (e: Exception) { c.disconnect(); throw e }
    if (code != 200) { c.disconnect(); throw Fail("Der Update-Server antwortet gerade nicht richtig (Fehler $code). Bitte später noch einmal versuchen.") }
    return c
  }

  private class Fail(msg: String) : Exception(msg)
  private fun why(e: Exception) = if (e is Fail) e.message!! else "Keine Verbindung zum Update-Server. Bitte das Internet prüfen und noch einmal versuchen."

  private fun say(s: String, vararg kv: Pair<String, Any>) {
    val o = JSONObject().put("s", s); kv.forEach { o.put(it.first, it.second) }
    send(o.toString())
  }
  private fun fileName(code: Long) = "ipflix-$code.apk"
  private fun sha(f: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    f.inputStream().use { s -> val b = ByteArray(64 * 1024); while (true) { val r = s.read(b); if (r < 0) break; md.update(b, 0, r) } }
    return hex(md.digest())
  }
  private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

  @Suppress("DEPRECATION")
  private fun code(p: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()
  // Android 9 liefert bei APK-Dateien nur über das ältere GET_SIGNATURES etwas, daher beide abfragen
  @Suppress("DEPRECATION")
  private fun sigFlags() = PackageManager.GET_SIGNATURES or (if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0)
  @Suppress("DEPRECATION")
  private fun certs(p: PackageInfo): Set<String> {
    val s = (if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else null)?.takeIf { it.isNotEmpty() } ?: p.signatures
    return s?.map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }?.toSet() ?: emptySet()
  }

  companion object {
    // z. B. direkt nach einer Veröffentlichung, wenn GitHub noch die alte Datei ausliefert
    const val MISMATCH = "Die geladene Datei passt nicht zur neuen Version. Bitte in ein paar Minuten noch einmal versuchen."
  }
}
