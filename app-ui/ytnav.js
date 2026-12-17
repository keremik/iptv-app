/* IPFLIX: Fernbedienung für die YouTube-Suche im eingebauten Browser.
   Die App spritzt dieses Skript in jede geladene Seite. Die App ruft __ipfx.key('up'|'down'|'left'|'right'|'ok'|'playpause')
   und __ipfx.back() auf. key() liefert 'native', wenn die Taste normal an die Seite gehen soll (Tippen im Suchfeld).
   Videos werden umrahmt; OK spielt das Video im Vollbild (offizieller YouTube-Player), Zurück führt zur Trefferliste.
   Bewusst altes JavaScript (ES5), damit es auch auf alten Fernseh-WebViews läuft. */
(function () {
  if (window.__ipfx) return;
  var cur = null, box = null, player = null, frame = null, ytTime = 0, ytState = -1, tip = null, lastKeyAt = 0;
  var lang = /[?&]hl=tr\b/.test(location.search) ? 'tr' : 'de';

  function size(r) { return r && r.width > 4 && r.height > 4; }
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
  function rectOf(it) { return it.kind === 'video' ? union(it.els) : (it.el.isConnected ? it.el.getBoundingClientRect() : null); }
  function shown(el) {
    var q = el.getBoundingClientRect();
    if (!size(q)) return false;
    var s = window.getComputedStyle(el);
    return s.visibility !== 'hidden' && s.display !== 'none' && +s.opacity !== 0;
  }

  // Auswahlziele: Videos (Bild und Titel zusammen) und das Suchfeld; ohne Videos (z. B. Zustimmungsseite) alle Knöpfe und Links
  function items() {
    var list = [], groups = {}, as = document.querySelectorAll('a[href*="watch?v="]');
    for (var i = 0; i < as.length; i++) {
      var a = as[i], id = vidOf(a);
      if (!id || /googleadservices|doubleclick/.test(a.href)) continue;
      var q = a.getBoundingClientRect();
      if (!size(q)) continue;
      // dasselbe Video an weit entfernter Stelle (z. B. in einer Playlist) ist ein eigener Eintrag
      var g = null, gs = groups[id] || (groups[id] = []);
      for (var j = 0; j < gs.length; j++) { var u = union(gs[j].els); if (u && Math.abs(u.top - q.top) < 320 && Math.abs(u.left - q.left) < 700) { g = gs[j]; break; } }
      if (g) g.els.push(a); else { g = { kind: 'video', id: id, els: [a] }; gs.push(g); list.push(g); }
    }
    if (list.length) {
      var inp = document.querySelector('input[name="search_query"], input[type="search"], input.searchbox-input');
      if (inp && shown(inp)) list.push({ kind: 'el', el: inp });
      else {
        var sb = document.querySelector('button[aria-label*="Such"], button[aria-label*="Search"], button[aria-label*="Ara"]');
        if (sb && shown(sb)) list.push({ kind: 'el', el: sb });
      }
      return list;
    }
    var els = document.querySelectorAll('a[href], button, input:not([type="hidden"]), [role="button"], [role="link"], [tabindex]:not([tabindex="-1"])');
    for (var k = 0; k < els.length; k++) if (!els[k].disabled && shown(els[k])) list.push({ kind: 'el', el: els[k] });
    return list;
  }
  function same(a, b) { return a && b && a.kind === b.kind && (a.kind === 'video' ? a.id === b.id && a.els[0] === b.els[0] : a.el === b.el); }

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
    box.style.display = 'block';
    box.style.top = (r.top - 6) + 'px'; box.style.left = (r.left - 6) + 'px';
    box.style.width = (r.width + 4) + 'px'; box.style.height = (r.height + 4) + 'px';
  }
  function select(it, smooth) {
    cur = it;
    if (it.kind === 'el' && it.el.focus && !/^(INPUT|TEXTAREA)$/.test(it.el.tagName)) { try { it.el.focus({ preventScroll: true }); } catch (e) {} }
    var r = rectOf(it);
    if (r) {
      var mid = r.top + r.height / 2 - window.innerHeight * 0.45;
      if (r.top < 70 || r.bottom > window.innerHeight - 70) window.scrollBy(0, mid);
    }
    paint();
  }
  function first() {
    var l = items(), best = null, bs = 1e9, vids = l.some(function (x) { return x.kind === 'video'; });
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
  function play(id) {
    var vs = document.querySelectorAll('video');
    for (var i = 0; i < vs.length; i++) { try { vs[i].pause(); } catch (e) {} }
    player = document.createElement('div');
    player.style.cssText = 'position:fixed;top:0;left:0;right:0;bottom:0;z-index:2147483647;background:#000';
    frame = document.createElement('iframe');
    frame.setAttribute('allow', 'autoplay; encrypted-media; fullscreen');
    frame.setAttribute('allowfullscreen', '');
    frame.style.cssText = 'width:100%;height:100%;border:0';
    frame.src = 'https://www.youtube.com/embed/' + id + '?autoplay=1&enablejsapi=1&rel=0&playsinline=1&fs=0&hl=' + lang + '&cc_lang_pref=' + lang;
    frame.onload = function () {
      try { frame.contentWindow.postMessage(JSON.stringify({ event: 'listening', id: 1, channel: 'widget' }), '*'); } catch (e) {}
      cmd('addEventListener', ['onError']);
    };
    tip = document.createElement('div');
    tip.textContent = 'OK: Pause/Weiter · ◀ ▶: 10 Sekunden · Zurück: zur Trefferliste';
    tip.style.cssText = 'position:absolute;top:18px;left:50%;transform:translateX(-50%);background:rgba(0,0,0,.7);color:#ddd;' +
      'font:16px sans-serif;padding:8px 16px;border-radius:6px;pointer-events:none;transition:opacity .6s';
    player.appendChild(frame); player.appendChild(tip);
    document.documentElement.appendChild(player);
    ytTime = 0; ytState = -1;
    setTimeout(function () { if (tip) tip.style.opacity = '0'; }, 5000);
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
    try {
      var d = typeof e.data === 'string' ? JSON.parse(e.data) : e.data;
      if (d && d.event === 'onError') {
        // Video darf nicht außerhalb von YouTube laufen (oder ist gesperrt): Hinweis, dann zurück zur Trefferliste
        if (tip) { tip.textContent = 'Dieses Video lässt sich hier nicht abspielen. Bitte ein anderes wählen.'; tip.style.opacity = '1'; }
        var p0 = player; setTimeout(function () { if (player === p0) stop(); }, 3500);
        return;
      }
      if (d && d.info) { if (typeof d.info.currentTime === 'number') ytTime = d.info.currentTime; if (typeof d.info.playerState === 'number') ytState = d.info.playerState; }
    } catch (err) {}
  });

  function typing() { var a = document.activeElement; return a && (a.tagName === 'INPUT' || a.tagName === 'TEXTAREA' || a.isContentEditable); }

  window.__ipfx = {
    key: function (k) {
      lastKeyAt = Date.now();
      if (player) {
        if (k === 'ok' || k === 'playpause') cmd(ytState === 1 ? 'pauseVideo' : 'playVideo');
        else if (k === 'left' || k === 'right') { ytTime = Math.max(0, ytTime + (k === 'left' ? -10 : 10)); cmd('seekTo', [ytTime, true]); }
        return 'handled';
      }
      if (typing()) {
        if (k === 'left' || k === 'right' || k === 'ok') return 'native';
        try { document.activeElement.blur(); } catch (e) {}
      }
      if (k === 'ok') {
        if (!cur || !rectOf(cur)) { move('down'); return 'handled'; }
        if (cur.kind === 'video') { play(cur.id); return 'handled'; }
        var el = cur.el;
        if (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA') { el.focus(); return 'native'; }   // Tastatur öffnen
        el.click();
        return 'handled';
      }
      if (k === 'playpause') return 'handled';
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
  var tries = 0;
  (function auto() {
    if (cur || Date.now() - lastKeyAt < 1500) return;
    var l = items(), hasVideo = false;
    for (var i = 0; i < l.length; i++) if (l[i].kind === 'video') hasVideo = true;
    if (hasVideo || tries > 25) { var f = first(); if (f) { if (typing()) { try { document.activeElement.blur(); } catch (e) {} } select(f); return; } }
    tries++; setTimeout(auto, 400);
  })();
  window.addEventListener('scroll', paint, { passive: true });
  setInterval(function () { if (cur && !rectOf(cur)) { cur = null; } paint(); }, 500);
})();
