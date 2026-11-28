(function () {
  'use strict';
  if (window.__kaleLoaded) return;
  window.__kaleLoaded = true;
  var B = window.KaleBridge;
  if (!B) return;

  var cfg = {};
  function loadCfg() {
    try { cfg = JSON.parse(B.getConfig()); } catch (e) { }
  }
  loadCfg();

  var host = location.hostname || '';
  var isYT = /(^|\.)youtube\.com$|(^|\.)youtube-nocookie\.com$/.test(host);
  var isTop = window.top === window;

  function ready(fn) {
    if (document.documentElement) fn();
    else document.addEventListener('DOMContentLoaded', fn);
  }

  /* ---------- Cerez uyarilarini gizle (sadece ust cerceve) ---------- */
  function cookieCss() {
    if (!isTop || !cfg.cookieBanner) return;
    ready(function () {
      if (document.getElementById('kale-cookie-css')) return;
      var st = document.createElement('style');
      st.id = 'kale-cookie-css';
      st.textContent = [
        '#onetrust-banner-sdk', '#onetrust-consent-sdk', '.cc-window', '.cc-banner', '#cookie-banner',
        '#cookieBanner', '.cookie-banner', '.cookie-notice', '#cookie-notice', '#CybotCookiebotDialog',
        '#CybotCookiebotDialogBodyUnderlay', '.fc-consent-root', '#didomi-host', '.truste_overlay',
        '#cmpbox', '.qc-cmp2-container', '#sp_message_container_', '[id^="sp_message_container"]',
        '[class*="cookie-consent"]', '[id*="cookie-consent"]', '[class*="cookieconsent"]',
        '[aria-label*="cookie" i][role="dialog"]', '.cmp-container', '#gdpr-cookie-message'
      ].join(',') + '{display:none !important;}';
      document.documentElement.appendChild(st);
    });
  }

  /* ---------- Goruntu filtreleri, oran ve yakinlastirma ---------- */
  var SVGNS = 'http://www.w3.org/2000/svg';
  function num(x, d) { return (typeof x === 'number' && isFinite(x)) ? x : d; }

  function needSvg(f) {
    return Math.abs(num(f.r, 1) - 1) > 0.005 || Math.abs(num(f.gg, 1) - 1) > 0.005 ||
      Math.abs(num(f.bb, 1) - 1) > 0.005 || Math.abs(num(f.temp, 0)) > 0.005 ||
      num(f.blue, 0) > 0.005 || Math.abs(num(f.g, 1) - 1) > 0.005 || num(f.sharp, 0) > 0.005;
  }

  function buildSvgFilter(id, f) {
    var rg = num(f.r, 1) * (1 + num(f.temp, 0) / 3);
    var gg = num(f.gg, 1) * (1 - num(f.blue, 0) / 6);
    var bg = num(f.bb, 1) * (1 - num(f.temp, 0) / 3) * (1 - num(f.blue, 0) / 2);
    var gamma = num(f.g, 1);
    var exp = gamma > 0 ? (1 / gamma) : 1;
    var sh = num(f.sharp, 0);
    var s = '<filter id="' + id + '" color-interpolation-filters="sRGB" x="0" y="0" width="100%" height="100%">' +
      '<feColorMatrix type="matrix" values="' + rg + ' 0 0 0 0  0 ' + gg + ' 0 0 0  0 0 ' + bg + ' 0 0  0 0 0 1 0"/>' +
      '<feComponentTransfer>' +
      '<feFuncR type="gamma" amplitude="1" exponent="' + exp + '" offset="0"/>' +
      '<feFuncG type="gamma" amplitude="1" exponent="' + exp + '" offset="0"/>' +
      '<feFuncB type="gamma" amplitude="1" exponent="' + exp + '" offset="0"/>' +
      '</feComponentTransfer>';
    if (sh > 0.005) {
      var a = sh * 0.8;
      s += '<feConvolveMatrix order="3" kernelMatrix="0 ' + (-a) + ' 0 ' + (-a) + ' ' + (1 + 4 * a) + ' ' + (-a) +
        ' 0 ' + (-a) + ' 0" divisor="1" edgeMode="duplicate" preserveAlpha="true"/>';
    }
    return s + '</filter>';
  }

  function filterValue(f, svgId) {
    if (!f || !f.on) return 'none';
    var parts = [
      'brightness(' + num(f.b, 1) + ')',
      'contrast(' + num(f.c, 1) + ')',
      'saturate(' + num(f.s, 1) + ')'
    ];
    if (Math.abs(num(f.hue, 0)) > 0.5) parts.push('hue-rotate(' + num(f.hue, 0) + 'deg)');
    if (needSvg(f)) parts.push('url(#' + svgId + ')');
    return parts.join(' ');
  }

  function applyStyle() {
    if (!document.documentElement) return;
    var vf = cfg.vf || {};
    var low = cfg.low || {};
    var zoom = num(cfg.zoom, 1);
    var aspect = cfg.aspect || 'fit';
    var fit = aspect === 'fill' ? 'cover' : (aspect === 'stretch' ? 'fill' : '');
    var css = '';
    var normal = filterValue(vf, 'kale-svg-main');
    if (normal !== 'none') css += 'video.kale-vf{filter:' + normal + ' !important;}';
    if (cfg.autoLow) {
      var lowv = filterValue(low, 'kale-svg-low');
      css += 'video.kale-vl{filter:' + lowv + ' !important;}';
    }
    var extra = '';
    if (fit) extra += 'object-fit:' + fit + ' !important;';
    if (zoom > 1.001) extra += 'transform:scale(' + zoom + ') !important;';
    if (extra) css += 'video.kale-vx{' + extra + '}';

    var st = document.getElementById('kale-style');
    if (!st) {
      st = document.createElement('style');
      st.id = 'kale-style';
      document.documentElement.appendChild(st);
    }
    if (st.textContent !== css) st.textContent = css;

    var holder = document.getElementById('kale-svg-holder');
    var svgText = '';
    if (needSvg(vf)) svgText += buildSvgFilter('kale-svg-main', vf);
    if (cfg.autoLow && needSvg(low)) svgText += buildSvgFilter('kale-svg-low', low);
    if (!holder) {
      holder = document.createElementNS(SVGNS, 'svg');
      holder.setAttribute('id', 'kale-svg-holder');
      holder.setAttribute('width', '0');
      holder.setAttribute('height', '0');
      holder.style.position = 'absolute';
      holder.style.pointerEvents = 'none';
      document.documentElement.appendChild(holder);
    }
    if (holder.getAttribute('data-k') !== svgText) {
      holder.setAttribute('data-k', svgText);
      holder.innerHTML = svgText;
    }
  }

  function tagVideos() {
    var vids = document.getElementsByTagName('video');
    var vfOn = cfg.vf && cfg.vf.on;
    for (var i = 0; i < vids.length; i++) {
      var v = vids[i];
      var isLow = cfg.autoLow && v.videoHeight > 0 && v.videoHeight <= 720;
      if (isLow) {
        v.classList.add('kale-vl');
        v.classList.remove('kale-vf');
      } else {
        v.classList.remove('kale-vl');
        if (vfOn) v.classList.add('kale-vf'); else v.classList.remove('kale-vf');
      }
      var wantExtra = (cfg.aspect && cfg.aspect !== 'fit') || num(cfg.zoom, 1) > 1.001;
      if (wantExtra) v.classList.add('kale-vx'); else v.classList.remove('kale-vx');
    }
    return vids.length;
  }

  function refresh() {
    loadCfg();
    applyStyle();
    tagVideos();
  }

  /* ---------- Ekranda gosterge ---------- */
  var osdEl = null, osdTimer = 0;
  function osd(text) {
    if (!cfg.osd) return;
    var parent = document.fullscreenElement || document.documentElement;
    if (!parent || parent.tagName === 'VIDEO') return;
    if (!osdEl || osdEl.parentNode !== parent) {
      osdEl = document.createElement('div');
      osdEl.style.cssText = 'position:fixed;left:50%;top:18%;transform:translateX(-50%);' +
        'background:rgba(0,0,0,.72);color:#fff;font:600 18px sans-serif;padding:8px 16px;' +
        'border-radius:10px;z-index:2147483647;pointer-events:none;transition:opacity .2s;';
      parent.appendChild(osdEl);
    }
    osdEl.textContent = text;
    osdEl.style.opacity = '1';
    clearTimeout(osdTimer);
    osdTimer = setTimeout(function () { if (osdEl) osdEl.style.opacity = '0'; }, 800);
  }

  function fmt(t) {
    t = Math.max(0, Math.floor(t));
    var h = Math.floor(t / 3600), m = Math.floor((t % 3600) / 60), s = t % 60;
    function p(n) { return n < 10 ? '0' + n : '' + n; }
    return (h > 0 ? h + ':' + p(m) : m) + ':' + p(s);
  }

  /* ---------- Hareketler ---------- */
  function gesturesAllowed() {
    return cfg.layer && (!isYT || cfg.onYoutube);
  }

  function findVideo(x, y) {
    var vids = document.getElementsByTagName('video');
    var best = null, bestArea = 0;
    for (var i = 0; i < vids.length; i++) {
      var r = vids[i].getBoundingClientRect();
      if (r.width < 150 || r.height < 90) continue;
      if (x >= r.left && x <= r.right && y >= r.top && y <= r.bottom) {
        var a = r.width * r.height;
        if (a > bestArea) { best = vids[i]; bestArea = a; }
      }
    }
    return best;
  }

  function clamp(v, lo, hi) { return Math.max(lo, Math.min(hi, v)); }

  function zoneFor(rect, x, y) {
    var xr = (x - rect.left) / rect.width;
    var yr = (y - rect.top) / rect.height;
    var edge = num(cfg.edge, 30) / 100;
    var layout = cfg.zoneLayout || 'split';
    if (layout === 'split') {
      if (xr < edge) return cfg.zoneA;
      if (xr > 1 - edge) return cfg.zoneB;
      return 'off';
    }
    if (layout === 'right') {
      if (xr > 1 - edge) return yr < 0.5 ? cfg.zoneA : cfg.zoneB;
      return 'off';
    }
    if (xr < edge) return yr < 0.5 ? cfg.zoneA : cfg.zoneB;
    return 'off';
  }

  function doubleTapAction(v, rect, x) {
    var xr = (x - rect.left) / rect.width;
    var fn = xr < 0.33 ? cfg.dtL : (xr > 0.67 ? cfg.dtR : cfg.dtC);
    if (!fn || fn === 'off') return false;
    if (fn === 'seek_back') {
      v.currentTime = Math.max(0, v.currentTime - num(cfg.back, 10));
      osd('-' + num(cfg.back, 10) + ' sn');
    } else if (fn === 'seek_fwd') {
      var dur = isFinite(v.duration) ? v.duration : v.currentTime + 1e6;
      v.currentTime = Math.min(dur, v.currentTime + num(cfg.fwd, 10));
      osd('+' + num(cfg.fwd, 10) + ' sn');
    } else if (fn === 'play_pause') {
      if (v.paused) { v.play(); osd('Oynat'); } else { v.pause(); osd('Duraklat'); }
    } else if (fn === 'fullscreen') {
      try {
        if (document.fullscreenElement) document.exitFullscreen();
        else (v.parentElement && v.parentElement.requestFullscreen ? v.parentElement : v).requestFullscreen();
      } catch (e) { }
    }
    return true;
  }

  var g = null;
  var lastTap = null;

  function endGesture() {
    if (!g) return;
    clearTimeout(g.lpTimer);
    if (g.mode === 'lp') {
      try { g.v.playbackRate = g.rate0; } catch (e) { }
    }
    g = null;
  }

  function onStart(e) {
    if (!gesturesAllowed()) return;
    if (e.touches.length !== 1) { endGesture(); return; }
    var t = e.touches[0];
    var v = findVideo(t.clientX, t.clientY);
    if (!v) { endGesture(); return; }
    loadCfg();
    g = {
      v: v, rect: v.getBoundingClientRect(), x0: t.clientX, y0: t.clientY, t0: Date.now(),
      mode: null, zone: null, start: 0, rate0: v.playbackRate, secs: 0, moved: false, lpTimer: 0
    };
    if (cfg.longpress) {
      var cur = g;
      g.lpTimer = setTimeout(function () {
        if (g === cur && !cur.moved && !cur.mode) {
          cur.mode = 'lp';
          cur.rate0 = cur.v.playbackRate;
          cur.v.playbackRate = num(cfg.lpRate, 2);
          osd(num(cfg.lpRate, 2) + 'x');
        }
      }, 500);
    }
  }

  function onMove(e) {
    if (!g || e.touches.length !== 1) return;
    var t = e.touches[0];
    var dx = t.clientX - g.x0, dy = t.clientY - g.y0;
    if (!g.mode) {
      if (Math.abs(dx) < 12 && Math.abs(dy) < 12) return;
      g.moved = true;
      clearTimeout(g.lpTimer);
      if (Math.abs(dy) > Math.abs(dx)) {
        var z = zoneFor(g.rect, g.x0, g.y0);
        if (!z || z === 'off') { g.mode = 'none'; return; }
        g.mode = 'zone';
        g.zone = z;
        if (z === 'bright') { var b0 = num(B.getBrightness(), 0.5); g.start = b0 < 0 ? 0.5 : b0; }
        else if (z === 'volume') g.start = num(B.getVolume(), 0.5);
        else g.start = g.v.playbackRate;
      } else {
        if (!cfg.hswipe) { g.mode = 'none'; return; }
        g.mode = 'hseek';
        g.start = g.v.currentTime;
      }
    }
    if (g.mode === 'zone') {
      var delta = -dy / (g.rect.height * 0.8);
      if (g.zone === 'bright') {
        var nb = clamp(g.start + delta, 0.02, 1);
        B.setBrightness(nb);
        osd('Parlaklık %' + Math.round(nb * 100));
      } else if (g.zone === 'volume') {
        var nv = clamp(g.start + delta, 0, 1);
        B.setVolume(nv);
        try { g.v.muted = false; } catch (er) { }
        osd('Ses %' + Math.round(nv * 100));
      } else if (g.zone === 'speed') {
        var nr = clamp(Math.round((g.start + delta * 3) * 20) / 20, 0.25, 4);
        g.v.playbackRate = nr;
        osd(nr + 'x');
      }
      e.preventDefault();
      e.stopPropagation();
    } else if (g.mode === 'hseek') {
      g.secs = dx / g.rect.width * 120 * (num(cfg.hsens, 5) / 5);
      var target = clamp(g.start + g.secs, 0, isFinite(g.v.duration) ? g.v.duration : g.start + 1e6);
      osd((g.secs >= 0 ? '+' : '-') + Math.abs(Math.round(g.secs)) + ' sn  ' + fmt(target));
      e.preventDefault();
      e.stopPropagation();
    } else if (g.mode === 'lp') {
      e.preventDefault();
    }
  }

  function onEnd(e) {
    if (!g) return;
    var cur = g;
    var handled = false;
    if (cur.mode === 'hseek') {
      var dur = isFinite(cur.v.duration) ? cur.v.duration : cur.start + 1e6;
      cur.v.currentTime = clamp(cur.start + cur.secs, 0, dur);
      handled = true;
    } else if (!cur.mode && !cur.moved && Date.now() - cur.t0 < 300) {
      var now = Date.now();
      if (lastTap && now - lastTap.t < 320 && Math.abs(cur.x0 - lastTap.x) < 70 && Math.abs(cur.y0 - lastTap.y) < 70) {
        lastTap = null;
        if (doubleTapAction(cur.v, cur.rect, cur.x0)) handled = true;
      } else {
        lastTap = { t: now, x: cur.x0, y: cur.y0 };
      }
    } else if (cur.mode === 'zone' || cur.mode === 'lp') {
      handled = true;
    }
    if (handled) {
      e.preventDefault();
      e.stopPropagation();
    }
    endGesture();
  }

  var opts = { capture: true, passive: false };
  window.addEventListener('touchstart', onStart, opts);
  window.addEventListener('touchmove', onMove, opts);
  window.addEventListener('touchend', onEnd, opts);
  window.addEventListener('touchcancel', function () { endGesture(); }, opts);

  /* ---------- YouTube kalite kilidi ---------- */
  var QORDER = ['highres', 'hd2880', 'hd2160', 'hd1440', 'hd1080', 'hd720', 'large', 'medium', 'small', 'tiny'];
  var lastQ = 0;
  function ytQuality() {
    if (!isYT || !cfg.ytLock) return;
    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    if (!p || !p.getAvailableQualityLevels || !p.setPlaybackQualityRange) return;
    var levels;
    try { levels = p.getAvailableQualityLevels(); } catch (e) { return; }
    if (!levels || !levels.length) return;
    var cap = 0;
    if (cfg.ytMax && cfg.ytMax !== 'max') {
      var ci = QORDER.indexOf(cfg.ytMax);
      if (ci >= 0) cap = ci;
    }
    var target = null;
    for (var i = 0; i < levels.length; i++) {
      var qi = QORDER.indexOf(levels[i]);
      if (qi >= cap) { target = levels[i]; break; }
    }
    if (!target) return;
    var curQ = '';
    try { curQ = p.getPlaybackQuality(); } catch (e) { }
    if (curQ !== target && Date.now() - lastQ > 3000) {
      lastQ = Date.now();
      try { p.setPlaybackQualityRange(target, target); } catch (e) { }
      try { p.setPlaybackQuality(target); } catch (e) { }
    }
  }

  /* ---------- Baslat ---------- */
  cookieCss();
  ready(function () {
    refresh();
    setInterval(function () {
      if (document.hidden) return;
      refresh();
      ytQuality();
    }, 2500);
    document.addEventListener('loadedmetadata', function () { tagVideos(); }, true);
  });
})();
