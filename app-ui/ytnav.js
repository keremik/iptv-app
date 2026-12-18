/* IPFLIX: Fernbedienung für die YouTube-Suche im eingebauten Browser.
   Die App spritzt dieses Skript in jede geladene Seite. Die App ruft __ipfx.key('up'|'down'|'left'|'right'|'ok'|'playpause')
   und __ipfx.back() auf. key() liefert 'native', wenn die Taste normal an die Seite gehen soll (Tippen im Suchfeld).
   Videos werden umrahmt; OK spielt das Video im Vollbild (offizieller YouTube-Player), Zurück führt zur Trefferliste.
   Bewusst altes JavaScript (ES5), damit es auch auf alten Fernseh-WebViews läuft. */
(function () {
  if (window.__ipfx) return;
  var cur = null, box = null, player = null, frame = null, ytTime = 0, ytState = -1, tip = null, lastKeyAt = 0;
  var autoSel = true;        // Auswahl kam nicht vom Nutzer: darf auf ein besseres Ziel (erstes Video) wechseln
  var lostAt = Date.now();   // seit wann nichts gewählt ist
  var lang = /[?&]hl=tr\b/.test(location.search) ? 'tr' : 'de';

  // Treffer von YouTube (Bild, Titel und Kanalzeile gehören zusammen)
  var CARD = 'ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-video-card-renderer, ytm-media-item, ' +
    'ytm-playlist-video-renderer, ytm-grid-video-renderer, ytm-rich-item-renderer, yt-lockup-view-model, ' +
    'ytd-video-renderer, ytd-compact-video-renderer, ytd-rich-item-renderer';
  // Werbung (gesponserte Videos sehen aus wie Treffer, verlinken aber auch auf watch?v=)
  var ADS = 'ytm-ad-slot-renderer, ytm-promoted-video-renderer, ytm-promoted-sparkles-web-renderer, ' +
    'ytm-promoted-sparkles-text-search-renderer, ytm-in-feed-ad-layout-renderer, ytm-display-ad-renderer, ytm-companion-slot, ' +
    'ad-slot-renderer, ytd-ad-slot-renderer, ytd-promoted-video-renderer, ytd-in-feed-ad-layout-renderer';
  // Dialoge über der Seite (z. B. Zustimmung zu Cookies): solange sichtbar, nur deren Knöpfe wählen
  var DIALOG = 'ytm-consent-bump-v2-renderer, tp-yt-paper-dialog, dialog[open], [aria-modal="true"], [role="dialog"], [role="alertdialog"]';
  var CTRL = 'a[href], button, input:not([type="hidden"]), [role="button"], [role="link"], [tabindex]:not([tabindex="-1"])';
  var CONSENT = /^\s*(alle (ablehnen|akzeptieren)|(reject|accept) all|tümünü (reddet|kabul et))/i;

  function size(r) { return r && r.width > 4 && r.height > 4; }
  function up(el, sel) { try { return el.closest ? el.closest(sel) : null; } catch (e) { return null; } }
  function vidOf(a) { var m = /[?&]v=([\w-]{11})/.exec(a.getAttribute('href') || ''); return m ? m[1] : ''; }
  function union(els) {
    var t = 1e9, l = 1e9, b = -1e9, r = -1e9, n = 0;
    for (var i = 0; i < els.length; i++) {
      if (!els[i].isConnected) continue;
      var q = els[i].getBoundingClientRect();
      if (!size(q)) continue;
      n++; t = Math.min(t, q.top); l = Math.min(l, q.left); b = Math.max(b, q.bottom); r = Math.max(r, q.right);
    }
    return n ? { top: t, left: l, bottom: b, right: r, width: r - l, height: b - t } : null;
  }
  function rectOf(it) {
    if (it.kind === 'video') {
      if (it.card && it.card.isConnected) { var c = it.card.getBoundingClientRect(); if (size(c)) return c; }
      return union(it.els);
    }
    if (!it.el.isConnected) return null;
    var q = it.el.getBoundingClientRect();
    return size(q) ? q : null;   // unsichtbar geworden: keine Auswahl mehr (sonst Rahmen-Rest oben links)
  }
  function shown(el) {
    var q = el.getBoundingClientRect();
    if (!size(q)) return false;
    var s = window.getComputedStyle(el);
    return s.visibility !== 'hidden' && s.display !== 'none' && +s.opacity !== 0;
  }
  function label(el) { return (el.getAttribute('aria-label') || el.textContent || '').replace(/\s+/g, ' '); }
  function pref(it) { return it.kind === 'el' && CONSENT.test(label(it.el)); }

  function dialog() {
    var ds = document.querySelectorAll(DIALOG), area = window.innerWidth * window.innerHeight * 0.15;
    for (var i = 0; i < ds.length; i++) {
      var d = ds[i];
      if (!shown(d)) continue;
      var r = d.getBoundingClientRect();
      if (r.width * r.height < area || !d.querySelector('button, a[href], [role="button"]')) continue;
      return d;
    }
    return null;
  }
  function controls(root) {
    var list = [], els = root.querySelectorAll(CTRL);
    for (var k = 0; k < els.length; k++) if (!els[k].disabled && shown(els[k])) list.push({ kind: 'el', el: els[k] });
    return list;
  }
  // Lupe in der Kopfleiste (nicht Sprachsuche oder „Suchanfrage löschen“)
  function searchButton() {
    var bs = document.querySelectorAll('button[aria-label], [role="button"][aria-label]');
    for (var i = 0; i < bs.length; i++) {
      var l = bs[i].getAttribute('aria-label');
      if (/such|search|\bara\b|arama/i.test(l) && !/sprach|voice|sesli|lösch|clear|temizle|mikro/i.test(l) && shown(bs[i])) return bs[i];
    }
    return null;
  }

  // Auswahlziele: Videos (ganzer Treffer) und das Suchfeld; ohne Videos (z. B. Zustimmungsseite) alle Knöpfe und Links
  function items() {
    var dlg = dialog();
    if (dlg) return controls(dlg);
    var list = [], groups = {}, as = document.querySelectorAll('a[href*="watch?v="]');
    for (var i = 0; i < as.length; i++) {
      var a = as[i], id = vidOf(a);
      if (!id || /googleadservices|doubleclick/.test(a.href) || up(a, ADS)) continue;
      var q = a.getBoundingClientRect();
      if (!size(q)) continue;
      var card = up(a, CARD), g = null, gs = groups[id] || (groups[id] = []);
      for (var j = 0; j < gs.length; j++) {
        if (card ? gs[j].card === card : !gs[j].card && near(gs[j].els, q)) { g = gs[j]; break; }
      }
      if (g) g.els.push(a); else { g = { kind: 'video', id: id, els: [a], card: card }; gs.push(g); list.push(g); }
    }
    if (list.length) {
      var inp = document.querySelector('input[name="search_query"], input[name="search"], input[type="search"], input.searchbox-input');
      if (inp && shown(inp)) list.push({ kind: 'el', el: inp });
      else { var sb = searchButton(); if (sb) list.push({ kind: 'el', el: sb }); }
      return list;
    }
    return controls(document);
  }
  // ohne Treffer-Container: dasselbe Video an weit entfernter Stelle (z. B. in einer Playlist) ist ein eigener Eintrag
  function near(els, q) { var u = union(els); return u && Math.abs(u.top - q.top) < 320 && Math.abs(u.left - q.left) < 700; }
  function same(a, b) {
    return a && b && a.kind === b.kind && (a.kind === 'video' ? a.id === b.id && (a.card || a.els[0]) === (b.card || b.els[0]) : a.el === b.el);
  }

  // feste Leisten oben und unten (Kopfleiste, Filter, „In der App öffnen“), die Treffer verdecken
  function pinned(el) {
    for (var n = 0; el && el.nodeType === 1 && n < 25; n++, el = el.parentElement) if (window.getComputedStyle(el).position === 'fixed') return true;
    return false;
  }
  function barAt(y) {
    var e = document.elementFromPoint(window.innerWidth / 2, y);
    for (var n = 0; e && e !== document.body && e !== document.documentElement && n < 25; n++, e = e.parentElement) {
      var p = window.getComputedStyle(e).position;
      if (p === 'fixed' || p === 'sticky') return e.getBoundingClientRect();
    }
    return null;
  }
  function insets() {
    var H = window.innerHeight, top = 0, bot = 0, y, r, n;
    for (y = 2, n = 0; y < H * 0.4 && n < 6; n++) {
      r = barAt(y);
      if (!r || r.bottom <= y || r.height > H * 0.3) break;
      top = r.bottom; y = r.bottom + 1;
    }
    for (y = H - 2, n = 0; y > H * 0.6 && n < 6; n++) {
      r = barAt(y);
      if (!r || r.top >= y || r.height > H * 0.3) break;
      bot = H - r.top; y = r.top - 1;
    }
    return { top: top, bot: bot };
  }
  // waagerecht scrollbare Reihe (Regal): Treffer ins Bild schieben
  function hscroll(el, r) {
    for (var s = el.parentElement, n = 0; s && s !== document.body && n < 12; n++, s = s.parentElement) {
      if (s.scrollWidth <= s.clientWidth + 2) continue;
      var ox = window.getComputedStyle(s).overflowX;
      if (ox !== 'auto' && ox !== 'scroll') continue;
      var sr = s.getBoundingClientRect(), lo = Math.max(sr.left, 0), hi = Math.min(sr.right, window.innerWidth);
      if (r.left < lo) s.scrollLeft -= lo - r.left + 16;
      else if (r.right > hi) s.scrollLeft += r.right - hi + 16;
      return;
    }
  }

  // Rahmen um die Auswahl
  function paint() {
    if (!box) {
      box = document.createElement('div');
      box.style.cssText = 'position:fixed;z-index:2147483646;pointer-events:none;border:4px solid #fff;border-radius:10px;' +
        'box-shadow:0 0 0 4px #e50914,0 0 24px rgba(0,0,0,.7);transition:top .12s,left .12s,width .12s,height .12s;display:none';
      document.documentElement.appendChild(box);
    }
    var r = cur && !player ? rectOf(cur) : null;
    if (!r) { box.style.display = 'none'; return; }
    // seitlich im Bild halten (Treffer über die ganze Breite)
    var L = Math.max(4, r.left - 6), R = Math.min(window.innerWidth - 4, r.right + 6);
    box.style.display = 'block';
    box.style.top = (r.top - 6) + 'px'; box.style.left = L + 'px';
    box.style.width = Math.max(8, R - L - 8) + 'px'; box.style.height = (r.height + 4) + 'px';
  }
  function select(it) {
    cur = it;
    if (it.kind === 'el' && it.el.focus && !/^(INPUT|TEXTAREA)$/.test(it.el.tagName)) { try { it.el.focus({ preventScroll: true }); } catch (e) {} }
    var r = rectOf(it), el = it.kind === 'video' ? it.card || it.els[0] : it.el;
    if (r && !pinned(el)) {
      if (r.left < 0 || r.right > window.innerWidth) { hscroll(el, r); r = rectOf(it) || r; }
      // sichtbar zwischen den festen Leisten, sonst in die Mitte holen
      var ins = insets(), lo = ins.top + 8, hi = window.innerHeight - ins.bot - 8;
      if (r.top < lo || r.bottom > hi) window.scrollBy(0, r.height > hi - lo ? r.top - lo : r.top + r.height / 2 - (lo + hi) / 2);
    }
    paint();
  }
  function first() {
    var l = items(), best = null, bs = 1e9, vids = false;
    for (var k = 0; k < l.length; k++) if (l[k].kind === 'video') vids = true;
    // Zustimmung: gleich den ersten der Knöpfe „Alle ablehnen“/„Alle akzeptieren“
    if (!vids) for (k = 0; k < l.length; k++) if (pref(l[k])) return l[k];
    for (var i = 0; i < l.length; i++) {
      if (vids && l[i].kind !== 'video') continue;
      var r = rectOf(l[i]); if (!r) continue;
      var s = (r.bottom < 0 ? 1e6 : 0) + Math.max(0, r.top) * 3 + r.left;
      if (s < bs) { bs = s; best = l[i]; }
    }
    return best;
  }
  function move(dir) {
    var l = items();
    if (!cur || !rectOf(cur)) { var f = first(); if (f) select(f); return; }
    var a = rectOf(cur), ax = a.left + a.width / 2, ay = a.top + a.height / 2, best = null, score = 1e12;
    for (var i = 0; i < l.length; i++) {
      if (same(l[i], cur)) continue;
      var b = rectOf(l[i]); if (!b) continue;
      var dx = b.left + b.width / 2 - ax, dy = b.top + b.height / 2 - ay, main, cross;
      if (dir === 'left' || dir === 'right') {
        if (dir === 'left' ? dx > -4 : dx < 4) continue;
        if (b.bottom <= a.top || b.top >= a.bottom) continue;
        main = Math.abs(dx); cross = Math.abs(dy) * 4;
      } else {
        if (dir === 'up' ? dy > -4 : dy < 4) continue;
        // nur Ziele, die nicht seitlich neben der Auswahl liegen (Bild und Titel sind ein Ziel)
        if (dir === 'up' ? b.bottom > a.top + 4 : b.top < a.bottom - 4) continue;
        main = Math.abs(dy); cross = Math.abs(dx) * 1.5;
      }
      if (main + cross < score) { score = main + cross; best = l[i]; }
    }
    if (best) select(best);
    else if (dir === 'down') { window.scrollBy(0, window.innerHeight * 0.6); setTimeout(paint, 300); }   // weitere Treffer nachladen
    else if (dir === 'up') window.scrollTo(0, 0);
  }

  // Video im Vollbild mit dem offiziellen YouTube-Player
  function cmd(func, args) { try { frame.contentWindow.postMessage(JSON.stringify({ event: 'command', func: func, args: args || [] }), '*'); } catch (e) {} }
  function pauseAll() {
    var vs = document.querySelectorAll('video');
    for (var i = 0; i < vs.length; i++) { try { if (!vs[i].paused) vs[i].pause(); } catch (e) {} }
  }
  function play(id) {
    pauseAll();
    player = document.createElement('div');
    player.style.cssText = 'position:fixed;top:0;left:0;right:0;bottom:0;z-index:2147483647;background:#000';
    frame = document.createElement('iframe');
    frame.setAttribute('allow', 'autoplay; encrypted-media; fullscreen');
    frame.setAttribute('allowfullscreen', '');
    // Herkunft mitschicken: ohne Referer verweigert YouTube die Einbettung (Fehler 153)
    frame.setAttribute('referrerpolicy', 'strict-origin-when-cross-origin');
    frame.style.cssText = 'width:100%;height:100%;border:0';
    frame.src = 'https://www.youtube.com/embed/' + id + '?autoplay=1&enablejsapi=1&rel=0&playsinline=1&fs=0&hl=' + lang + '&cc_lang_pref=' + lang +
      '&origin=' + encodeURIComponent(location.protocol + '//' + location.host);
    tip = document.createElement('div');
    tip.textContent = 'OK: Pause/Weiter · ◀ ▶: 10 Sekunden · Zurück: zur Trefferliste';
    tip.style.cssText = 'position:absolute;top:18px;left:50%;transform:translateX(-50%);background:rgba(0,0,0,.7);color:#ddd;' +
      'font:16px sans-serif;padding:8px 16px;border-radius:6px;pointer-events:none;transition:opacity .6s';
    player.appendChild(frame); player.appendChild(tip);
    document.documentElement.appendChild(player);
    ytTime = 0; ytState = -1;
    // beim Player anmelden, bis er antwortet (er ist beim „load“ des Rahmens oft noch nicht bereit)
    var p0 = player, f0 = frame, n = 0;
    p0.heard = false; p0.played = false;
    (function hello() {
      if (player !== p0 || p0.heard || n++ > 40) return;
      try { f0.contentWindow.postMessage(JSON.stringify({ event: 'listening', id: 1, channel: 'widget' }), '*'); } catch (e) {}
      cmd('addEventListener', ['onError']);
      setTimeout(hello, 500);
    })();
    setTimeout(function () { if (tip && player === p0) tip.style.opacity = '0'; }, 5000);
    // startet gar nicht (gesperrt, keine Verbindung): Hinweis statt endlos schwarzem Bild
    setTimeout(function () {
      if (player !== p0 || p0.played || !tip) return;
      tip.textContent = 'Das Video startet nicht? Zurück und ein anderes wählen.'; tip.style.opacity = '1';
    }, 15000);
    paint();
  }
  function stop() {
    if (!player) return false;
    try { player.parentNode.removeChild(player); } catch (e) {}
    player = frame = tip = null;
    paint();
    return true;
  }
  window.addEventListener('message', function (e) {
    if (!frame || e.source !== frame.contentWindow) return;
    player.heard = true;
    try {
      var d = typeof e.data === 'string' ? JSON.parse(e.data) : e.data;
      if (d && d.event === 'onError') {
        // Video darf nicht außerhalb von YouTube laufen (oder ist gesperrt): Hinweis, dann zurück zur Trefferliste
        if (tip) { tip.textContent = 'Dieses Video lässt sich hier nicht abspielen. Bitte ein anderes wählen.'; tip.style.opacity = '1'; }
        var p0 = player; setTimeout(function () { if (player === p0) stop(); }, 3500);
        return;
      }
      if (d && d.info) {
        if (typeof d.info.currentTime === 'number') ytTime = d.info.currentTime;
        if (typeof d.info.playerState === 'number') { ytState = d.info.playerState; if (ytState === 1 || ytState === 2 || ytState === 3) player.played = true; }
      }
    } catch (err) {}
  });

  function typing() { var a = document.activeElement; return a && (a.tagName === 'INPUT' || a.tagName === 'TEXTAREA' || a.isContentEditable); }

  window.__ipfx = {
    key: function (k) {
      lastKeyAt = Date.now(); autoSel = false;
      if (player) {
        if (k === 'ok' || k === 'playpause') cmd(ytState === 1 ? 'pauseVideo' : 'playVideo');
        else if (k === 'left' || k === 'right') { ytTime = Math.max(0, ytTime + (k === 'left' ? -10 : 10)); cmd('seekTo', [ytTime, true]); }
        return 'handled';
      }
      if (typing()) {
        if (k === 'left' || k === 'right' || k === 'ok') return 'native';
        try { document.activeElement.blur(); } catch (e) {}
      }
      if (k === 'ok' || k === 'playpause') {
        if (!cur || !rectOf(cur)) { move('down'); return 'handled'; }
        if (cur.kind === 'video') { play(cur.id); return 'handled'; }
        if (k === 'playpause') return 'handled';
        var el = cur.el;
        if (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA') { el.focus(); return 'native-ime'; }   // Tastatur öffnen
        el.click();
        // Lupe geöffnet: YouTube setzt den Cursor ins Suchfeld, dann wie OK im Suchfeld (Tastatur)
        if (typing()) { cur = { kind: 'el', el: document.activeElement }; paint(); return 'native-ime'; }
        return 'handled';
      }
      move(k);
      return 'handled';
    },
    back: function () {
      if (stop()) return true;
      if (typing()) { try { document.activeElement.blur(); } catch (e) {} return true; }
      return false;
    },
  };

  // Hinweis und erste Auswahl, sobald Treffer da sind; Rahmen folgt beim Scrollen und Nachladen
  function hint() {
    var h = document.createElement('div');
    h.textContent = '▲ ▼ ◀ ▶ auswählen · OK abspielen · Zurück schließen';
    h.style.cssText = 'position:fixed;bottom:18px;left:50%;transform:translateX(-50%);z-index:2147483646;background:rgba(0,0,0,.8);' +
      'color:#fff;font:bold 16px sans-serif;padding:10px 18px;border-radius:8px;pointer-events:none;transition:opacity .8s';
    document.documentElement.appendChild(h);
    setTimeout(function () { h.style.opacity = '0'; }, 6000);
  }
  hint();
  if (typing()) { try { document.activeElement.blur(); } catch (e) {} }
  // Auswahl verschwunden (YouTube hat die Liste neu gebaut): dasselbe Video wiederfinden, sonst neu wählen
  function relink() {
    var old = cur; cur = null; lostAt = Date.now();
    if (!old || old.kind !== 'video') return;
    var l = items();
    for (var i = 0; i < l.length; i++) if (l[i].kind === 'video' && l[i].id === old.id) { cur = l[i]; return; }
  }
  function tick() {
    if (player) { pauseAll(); return; }   // Vorschau-Videos der Seite nicht neben dem Vollbild laufen lassen
    if (cur && !rectOf(cur)) relink();
    // automatisch wählen, wenn nichts gewählt ist oder der Nutzer noch nichts gedrückt hat; nie beim Tippen im Suchfeld
    if ((!cur || autoSel) && !typing()) {
      var f = first();
      if (f && !same(f, cur) && (f.kind === 'video' || pref(f) || (!cur && Date.now() - lostAt > 10000))) { select(f); autoSel = true; }
    }
    paint();
  }
  tick();
  setInterval(tick, 400);
  window.addEventListener('scroll', paint, { passive: true });
  window.addEventListener('resize', paint);
})();
