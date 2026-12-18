package com.ipflix.app

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom

/**
 * Einrichten mit dem Handy: Solange die Anmeldung offen ist, läuft im WLAN eine kleine Seite
 * (http://<Stick>:8765/<Code>). Das Handy öffnet sie über den QR-Code, man fügt die Nachricht des Anbieters
 * (oder den M3U-Link) ein und schickt sie an den Fernseher. Nur mit dem zufälligen Code in der Adresse erreichbar,
 * nur im eigenen Netz und nur solange die Anmeldung offen ist.
 */
class PairServer(private val onText: (String) -> Unit) {
  private var server: ServerSocket? = null
  private var token = ""
  var url: String? = null; private set

  @Synchronized fun start(): String? {
    url?.let { if (server?.isClosed == false) return it }
    val ip = lanIp() ?: return null
    val s = ServerSocket()
    s.reuseAddress = true
    try { s.bind(InetSocketAddress(PORT)) } catch (e: Exception) { s.bind(InetSocketAddress(0)) }
    val rnd = SecureRandom()
    token = (1..6).map { ALPHA[rnd.nextInt(ALPHA.length)] }.joinToString("")
    server = s
    val u = "http://$ip:${s.localPort}/$token"
    url = u
    Thread({ loop(s) }, "ipflix-pair").apply { isDaemon = true }.start()
    return u
  }

  @Synchronized fun stop() {
    try { server?.close() } catch (e: Exception) {}
    server = null; url = null
  }

  private fun loop(s: ServerSocket) {
    while (!s.isClosed) {
      val c = try { s.accept() } catch (e: Exception) { break }
      Thread({ handle(c) }, "ipflix-pair-c").apply { isDaemon = true }.start()
    }
  }

  private fun handle(c: Socket) {
    try {
      c.soTimeout = 10000
      val inp = c.getInputStream()
      val head = readHead(inp) ?: return
      val lines = head.split("\r\n")
      val parts = lines[0].split(" ")
      if (parts.size < 2) return
      val method = parts[0]; val path = parts[1].substringBefore('?').trimEnd('/')
      val len = lines.firstOrNull { it.startsWith("content-length:", true) }?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
      if (path != "/$token" || token.isEmpty()) return respond(c, 404, "<p>Nicht gefunden.</p>")
      if (method == "POST") {
        if (len <= 0 || len > 16384) return respond(c, 400, page("Zu lang oder leer. Bitte nur die Zugangsdaten einfügen."))
        val body = ByteArray(len); var got = 0
        while (got < len) { val n = inp.read(body, got, len - got); if (n < 0) break; got += n }
        val form = String(body, 0, got, Charsets.UTF_8)
        val t = form.split('&').firstOrNull { it.startsWith("t=") }?.let { URLDecoder.decode(it.substring(2), "UTF-8") } ?: ""
        if (t.isBlank()) return respond(c, 200, page("Das Feld war leer. Bitte die Zugangsdaten einfügen.", true))
        onText(t)
        return respond(c, 200, page("✓ Gesendet. Schau auf den Fernseher: IPFLIX meldet sich jetzt an."))
      }
      respond(c, 200, page(null, true))
    } catch (e: Exception) {
    } finally { try { c.close() } catch (e: Exception) {} }
  }

  private fun readHead(inp: InputStream): String? {
    val buf = ByteArrayOutputStream()
    var last4 = 0
    while (buf.size() < 16384) {
      val b = inp.read(); if (b < 0) return null
      buf.write(b)
      last4 = (last4 shl 8) or b
      if (last4 == 0x0D0A0D0A) return String(buf.toByteArray(), Charsets.ISO_8859_1)
    }
    return null
  }

  private fun respond(c: Socket, code: Int, html: String) {
    val body = html.toByteArray(Charsets.UTF_8)
    val status = when (code) { 200 -> "OK"; 400 -> "Bad Request"; else -> "Not Found" }
    val h = "HTTP/1.1 $code $status\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\n" +
      "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n"
    val o = c.getOutputStream(); o.write(h.toByteArray(Charsets.ISO_8859_1)); o.write(body); o.flush()
  }

  private fun page(msg: String?, form: Boolean = false): String {
    val f = if (!form) "" else """
<form method="post"><label for="t">Zugangsdaten einfügen</label>
<textarea id="t" name="t" rows="8" placeholder="Die ganze Nachricht des Anbieters (Username, Password, Portal URL) oder nur den M3U-Link" autocomplete="off" autocapitalize="off" autocorrect="off" spellcheck="false"></textarea>
<button type="submit">An den Fernseher senden</button></form>
<p class="s">Tipp: In der Notiz oder Nachricht alles markieren, kopieren und hier lange drücken → Einsetzen. Die Daten gehen nur an deinen Fernseher im eigenen WLAN.</p>"""
    val m = if (msg == null) "" else "<p class=\"m\">${msg.replace("<", "&lt;")}</p>"
    return """<!doctype html><html lang="de"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>IPFLIX einrichten</title><style>
body{margin:0;background:#141414;color:#fff;font:17px/1.45 -apple-system,system-ui,sans-serif;padding:24px 18px}
h1{color:#e50914;font-size:30px;margin:0 0 4px;letter-spacing:1px}label{display:block;margin:18px 0 8px;color:#bbb}
textarea{width:100%;box-sizing:border-box;background:#2a2a2a;color:#fff;border:1px solid #444;border-radius:8px;padding:12px;font:16px/1.4 ui-monospace,monospace}
button{margin-top:14px;width:100%;padding:15px;border:0;border-radius:8px;background:#e50914;color:#fff;font-size:18px;font-weight:700}
.m{background:#1f3a1f;border-radius:8px;padding:12px;margin-top:16px}.s{color:#999;font-size:14px}
</style></head><body><h1>IPFLIX</h1><p>Fernseher einrichten</p>$m$f</body></html>"""
  }

  companion object {
    const val PORT = 8765
    private const val ALPHA = "abcdefghjkmnpqrstuvwxyz23456789"

    // eigene Adresse im Heimnetz (WLAN oder LAN)
    fun lanIp(): String? = try {
      NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && !it.isVirtual }
        .sortedBy { if (it.name.startsWith("wlan")) 0 else if (it.name.startsWith("eth")) 1 else 2 }
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    } catch (e: Exception) { null }

    // QR-Code als PNG (data:-Adresse) für die Anmeldeseite
    fun qrDataUrl(text: String, px: Int = 8): String {
      val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0,
        mapOf(EncodeHintType.MARGIN to 2, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M))
      val w = m.width * px; val h = m.height * px
      val pixels = IntArray(w * h)
      for (y in 0 until h) for (x in 0 until w) pixels[y * w + x] = if (m.get(x / px, y / px)) Color.BLACK else Color.WHITE
      val bmp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.RGB_565)
      val out = ByteArrayOutputStream()
      bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
      bmp.recycle()
      return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
  }
}
