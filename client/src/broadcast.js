/*
 * 放送風の観戦ビュー(視聴者ページ・マイページ共通)。
 *   ・上部の順位帯: テレビの中継のように、先頭から6頭の「順位・馬番・馬名・着差」と、全景バー(全頭の位置)
 *   ・トラッキング: 先頭集団を追いかけるカメラ。横向きの視点で、重なった馬は少しずらして描く
 *   ・切り替え: 先頭集団 / 全頭 / 先頭アップ
 * 使い方: KeibaBroadcast.mount(要素, replayのJSON, () => 発走からの経過秒) → { destroy(), setMode(m) }
 * このファイルは client/src/broadcast.js と src/main/resources/web/broadcast.js で同じ内容にしておく(テストで確認)。
 */
(function (root) {
  'use strict';
  var GATE = { 1: ['#ffffff', '#111111', '#b9b9b9'], 2: ['#222222', '#ffffff'], 3: ['#d9333f', '#ffffff'], 4: ['#2f6fc6', '#ffffff'], 5: ['#f2c230', '#111111'], 6: ['#2e9a55', '#ffffff'], 7: ['#ef8a2c', '#111111'], 8: ['#ee86b5', '#111111'] };
  function gate(g) { return GATE[Math.min(8, Math.max(1, g || 1))]; }
  var LENGTH_M = 2.4;   // 1馬身

  var CSS = '' +
    '.kb{--kb-ink:#1b2430;--kb-sub:#667085;--kb-line:#dfe5ec;--kb-bg:#fff;--kb-accent:#0b7a53;font-family:"Zen Kaku Gothic New",system-ui,sans-serif;color:var(--kb-ink);background:var(--kb-bg);border:1px solid var(--kb-line);border-radius:14px;overflow:hidden}' +
    '.kb *{box-sizing:border-box}' +
    '.kb-bar{display:flex;align-items:stretch;gap:0;background:#fff;border-bottom:1px solid var(--kb-line);overflow-x:auto;scrollbar-width:thin}' +
    '.kb-status{flex:none;min-width:108px;padding:8px 14px;background:var(--kb-accent);color:#fff;display:flex;flex-direction:column;justify-content:center}' +
    '.kb-status small{font-size:11px;opacity:.85}.kb-status b{font-size:20px;line-height:1.15;font-variant-numeric:tabular-nums}' +
    '.kb-cell{flex:none;display:flex;align-items:center;gap:7px;padding:6px 12px;border-left:1px solid var(--kb-line);min-width:132px}' +
    '.kb-cell .rk{font-weight:800;font-size:18px;width:18px;text-align:center;font-variant-numeric:tabular-nums}' +
    '.kb-cell.r1 .rk{color:#c9971c}.kb-cell.r2 .rk{color:#8a97a6}.kb-cell.r3 .rk{color:#b46a3a}' +
    '.kb-cell .tx{display:flex;flex-direction:column;min-width:0;line-height:1.2}' +
    '.kb-cell .nm{font-weight:700;font-size:13px;max-width:9.5em;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}' +
    '.kb-cell .gp{font-size:11px;color:var(--kb-sub);font-variant-numeric:tabular-nums}' +
    '.kb-cell.fin{background:#f4faf6}' +
    '.kb-bib{flex:none;display:inline-grid;place-items:center;width:24px;height:24px;border-radius:50%;font-weight:800;font-size:13px;border:2px solid rgba(0,0,0,.18)}' +
    '.kb-stage{position:relative;background:#eaf3ec}' +
    '.kb-stage canvas{display:block;width:100%}' +
    '.kb-modes{position:absolute;right:8px;top:8px;display:flex;gap:4px;z-index:2}' +
    '.kb-modes button{font:inherit;font-size:12px;padding:4px 10px;border-radius:999px;border:1px solid rgba(0,0,0,.16);background:rgba(255,255,255,.92);color:var(--kb-ink);cursor:pointer}' +
    '.kb-modes button[aria-pressed="true"]{background:var(--kb-accent);border-color:var(--kb-accent);color:#fff}' +
    '.kb-modes button:focus-visible{outline:2px solid #1f5fbf;outline-offset:2px}' +
    '.kb-mini{display:block;width:100%;height:60px;border-top:1px solid var(--kb-line);background:#fff}' +
    '@media (prefers-color-scheme:dark){:root:not([data-theme="light"]) .kb{--kb-ink:#e8edf3;--kb-sub:#9aa7b6;--kb-line:#2b3440;--kb-bg:#161c24}:root:not([data-theme="light"]) .kb-bar,:root:not([data-theme="light"]) .kb-mini{background:#161c24}:root:not([data-theme="light"]) .kb-cell.fin{background:#1c2a24}}' +
    ':root[data-theme="dark"] .kb{--kb-ink:#e8edf3;--kb-sub:#9aa7b6;--kb-line:#2b3440;--kb-bg:#161c24}:root[data-theme="dark"] .kb-bar,:root[data-theme="dark"] .kb-mini{background:#161c24}:root[data-theme="dark"] .kb-cell.fin{background:#1c2a24}';

  function ensureCss() {
    if (typeof document === 'undefined' || document.getElementById('kb-css')) return;
    var s = document.createElement('style'); s.id = 'kb-css'; s.textContent = CSS; document.head.appendChild(s);
  }

  /** 着差(馬身)の読み。ハナ・アタマ・クビ・1/2…の競馬の言い方。 */
  function lengthsText(m) {
    var L = m / LENGTH_M;
    if (L < 0.12) return 'ハナ';
    if (L < 0.25) return 'アタマ';
    if (L < 0.45) return 'クビ';
    if (L >= 10) return Math.round(L) + '馬身';
    var q = Math.round(L * 4) / 4, w = Math.floor(q), f = q - w;
    var fr = f === 0.25 ? '1/4' : f === 0.5 ? '1/2' : f === 0.75 ? '3/4' : '';
    if (w === 0) return fr;
    return w + (fr ? ' ' + fr : '') + (fr ? '' : '馬身');
  }
  function timeText(sec) { var m = Math.floor(sec / 60), s = sec - m * 60; return m + ':' + (s < 10 ? '0' : '') + s.toFixed(1); }

  function posAt(h, simT, fps) {
    var f = simT * fps, i = Math.floor(f), a = Math.min(h.pos.length - 1, Math.max(0, i)), b = Math.min(h.pos.length - 1, a + 1), k = Math.min(1, Math.max(0, f - i));
    return { pos: (h.pos[a] + (h.pos[b] - h.pos[a]) * k) / 10, lane: ((h.lane ? h.lane[a] + (h.lane[b] - h.lane[a]) * k : 30)) / 10 };
  }

  /** 時刻 t(経過秒)の全頭の状態と順位。 */
  function snapshot(rp, t) {
    var sim = t / rp.timeScale;
    var arr = rp.horses.map(function (h) {
      var q = posAt(h, sim, rp.fps), fin = t >= h.finish;
      var run = fin ? rp.distance + Math.min(1, (t - h.finish) / 4) * 45 : Math.min(rp.distance, q.pos);
      return { h: h, fin: fin, pos: q.pos, run: run, lane: q.lane, key: fin ? 1e6 - h.finish : q.pos };
    });
    arr.sort(function (a, b) { return b.key - a.key; });
    arr.forEach(function (o, i) { o.rank = i + 1; });
    return arr;
  }

  function mount(el, rp, getT, opts) {
    opts = opts || {};
    ensureCss();
    var n = rp.horses.length, distance = rp.distance;
    var total = 0; rp.horses.forEach(function (h) { total = Math.max(total, h.finish); });
    var width = (rp.course && rp.course.width) || 24;
    var mode = opts.mode || 'pack';
    el.innerHTML = '';
    var box = document.createElement('div'); box.className = 'kb';
    box.innerHTML = '<div class="kb-bar" role="list" aria-label="現在の順位"></div>' +
      '<div class="kb-stage"><div class="kb-modes" role="group" aria-label="カメラ">' +
      '<button type="button" data-m="pack" aria-pressed="true">先頭集団</button><button type="button" data-m="field" aria-pressed="false">全頭</button><button type="button" data-m="leader" aria-pressed="false">先頭アップ</button></div>' +
      '<canvas class="kb-main" role="img" aria-label="トラッキングカメラ(先頭集団を追う横からの映像)"></canvas></div>' +
      '<canvas class="kb-mini" role="img" aria-label="全頭の位置(スタートからゴールまで)"></canvas>';
    el.appendChild(box);
    var bar = box.querySelector('.kb-bar'), cv = box.querySelector('.kb-main'), mini = box.querySelector('.kb-mini');
    var btns = box.querySelectorAll('.kb-modes button');
    function setMode(m) { mode = m; for (var i = 0; i < btns.length; i++) btns[i].setAttribute('aria-pressed', btns[i].getAttribute('data-m') === m ? 'true' : 'false'); }
    for (var bi = 0; bi < btns.length; bi++) (function (b) { b.addEventListener('click', function () { setMode(b.getAttribute('data-m')); }); })(btns[bi]);
    setMode(mode);

    var cam = { left: -20, span: 90 }, camInit = false;
    var raf = 0, lastStrip = -1, alive = true, doneAt = total + 8;

    function strip(snap, t) {
      var lead = snap[0];
      var rem = Math.max(0, Math.round(distance - lead.pos));
      var statusSmall = t < 0.5 ? 'スタート' : t >= total ? 'レース終了' : (lead.fin ? 'ゴール' : '残り');
      var statusBig = t < 0.5 ? '発走!' : t >= total ? '確定' : (lead.fin ? '1着入線' : rem + 'm');
      var html = '<div class="kb-status" role="listitem"><small>' + statusSmall + '</small><b>' + statusBig + '</b></div>';
      var top = Math.min(6, snap.length);
      for (var i = 0; i < top; i++) {
        var o = snap[i], c = gate(o.h.gate), gp;
        if (o.fin) gp = timeText(o.h.finish / rp.timeScale);
        else if (i === 0) gp = '先頭';
        else gp = lengthsText(lead.pos - o.pos);
        html += '<div class="kb-cell r' + (i + 1) + (o.fin ? ' fin' : '') + '" role="listitem"><span class="rk">' + (i + 1) + '</span>' +
          '<span class="kb-bib" style="background:' + c[0] + ';color:' + c[1] + ';border-color:' + (c[2] || c[0]) + '">' + o.h.number + '</span>' +
          '<span class="tx"><span class="nm">' + esc(o.h.name) + '</span><span class="gp">' + gp + '</span></span></div>';
      }
      bar.innerHTML = html;
    }
    function esc(s) { return String(s).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }

    function fit(c, W, H) {
      var dpr = window.devicePixelRatio || 1;
      if (c.width !== Math.round(W * dpr) || c.height !== Math.round(H * dpr)) { c.width = Math.round(W * dpr); c.height = Math.round(H * dpr); c.style.height = H + 'px'; }
      var g = c.getContext('2d'); g.setTransform(dpr, 0, 0, dpr, 0, 0); return g;
    }

    function drawMain(snap, t) {
      var W = cv.clientWidth || 640, H = n > 12 ? 250 : 220;
      var g = fit(cv, W, H);
      var lead = snap[0].run, tailIdx = mode === 'field' ? snap.length - 1 : Math.min(snap.length - 1, 7);
      var tail = snap[tailIdx].run;
      var tgtSpan, tgtLeft;
      if (mode === 'leader') { tgtSpan = 46; tgtLeft = lead - tgtSpan * 0.72; }
      else {
        var need = Math.max(mode === 'field' ? 70 : 55, lead - tail + 22);
        tgtSpan = Math.min(need, mode === 'field' ? 700 : 260); tgtLeft = lead - tgtSpan * 0.86;
      }
      // ゴール前は、ゴール板が画面に入るよう右を空ける
      if (!camInit) { cam.left = tgtLeft; cam.span = tgtSpan; camInit = true; }
      else { var k = 0.12; cam.left += (tgtLeft - cam.left) * k; cam.span += (tgtSpan - cam.span) * k; }
      var padT = 26, padB = 22, plotH = H - padT - padB;
      var X = function (m) { return (m - cam.left) / cam.span * W; };
      var Y = function (lane) { return padT + (1 - Math.max(0, Math.min(width, lane)) / width) * plotH; };   // 内ラチが下
      var dirt = rp.course && rp.course.surface === 'DIRT';
      // 馬場: 10mごとの刈り縞(カメラに合わせて流れるので、走っている感じが出る)
      g.fillStyle = dirt ? '#c9a878' : '#7fbf8d'; g.fillRect(0, 0, W, H);
      var s0 = Math.floor(cam.left / 10) * 10;
      for (var m = s0; m < cam.left + cam.span + 10; m += 10) {
        if (Math.round(m / 10) % 2) continue;
        g.fillStyle = dirt ? 'rgba(120,80,40,.10)' : 'rgba(255,255,255,.12)';
        g.fillRect(X(m), padT - 8, X(m + 10) - X(m) + 0.5, plotH + 16);
      }
      // ラチ
      g.fillStyle = '#fff'; g.fillRect(0, padT - 8, W, 3); g.fillRect(0, padT + plotH + 6, W, 3);
      g.fillStyle = 'rgba(0,0,0,.18)'; g.fillRect(0, padT - 5, W, 1); g.fillRect(0, padT + plotH + 9, W, 1);
      // 距離標(ゴールまで100mごと)と、ゴール板・スタート線
      g.font = '11px "Zen Kaku Gothic New",sans-serif'; g.textAlign = 'center'; g.textBaseline = 'alphabetic';
      for (var r = 100; r < distance; r += 100) {
        var x = X(distance - r); if (x < -20 || x > W + 20) continue;
        var major = r % 200 === 0;
        g.fillStyle = 'rgba(255,255,255,' + (major ? '.95' : '.6') + ')'; g.fillRect(x - 0.5, padT - 8, 1.5, plotH + 17);
        if (major) { g.fillStyle = '#12301f'; g.fillText('残り' + r + 'm', x, 14); }
      }
      var gx = X(distance);
      if (gx > -10 && gx < W + 10) {
        for (var i = 0; i < 12; i++) { g.fillStyle = i % 2 ? '#fff' : '#111'; g.fillRect(gx - 3, padT - 8 + i * (plotH + 17) / 12, 6, (plotH + 17) / 12 + 0.5); }
        g.fillStyle = '#12301f'; g.fillText('ゴール', gx, 14);
      }
      var sx = X(0);
      if (sx > -10 && sx < W + 10) { g.fillStyle = '#ffd34d'; g.fillRect(sx - 1, padT - 8, 3, plotH + 17); g.fillStyle = '#12301f'; g.fillText('スタート', sx, 14); }
      // 馬: 後ろから描く(先頭が一番手前)
      var rad = Math.max(8, Math.min(13, plotH / Math.max(8, n) * 0.95 + 3));
      var items = [];
      snap.forEach(function (o) {
        if (o.fin && t - o.h.finish > 9) return;
        var x = X(o.run), y = Y(o.lane);
        if (x < -rad * 2 || x > W + rad * 2) return;
        items.push({ o: o, x: x, y: y, ox: x, oy: y });
      });
      // 重なりをほどく(近い馬どうしを縦に少しずらす)
      for (var it = 0; it < 10; it++) {
        for (var a = 0; a < items.length; a++) for (var b = a + 1; b < items.length; b++) {
          var A = items[a], B = items[b], dx = B.x - A.x, dy = B.y - A.y, d = Math.sqrt(dx * dx + dy * dy), min = rad * 1.9;
          if (d >= min) continue;
          if (d < 0.01) { dx = 0.01; dy = (a < b ? 1 : -1); d = 1; }
          var push = (min - d) / 2, ux = dx / d, uy = dy / d;
          // 横はあまり動かさず、縦に逃がす
          A.x -= ux * push * 0.35; B.x += ux * push * 0.35; A.y -= uy * push * 1.15; B.y += uy * push * 1.15;
        }
        items.forEach(function (p) { p.y = Math.max(padT - 4, Math.min(padT + plotH + 4, p.y)); });
      }
      g.textAlign = 'center'; g.textBaseline = 'middle';
      for (var q = items.length - 1; q >= 0; q--) {
        var p = items[q], o = p.o, c = gate(o.h.gate);
        if (Math.abs(p.x - p.ox) + Math.abs(p.y - p.oy) > 4) { g.strokeStyle = 'rgba(0,0,0,.28)'; g.lineWidth = 1; g.beginPath(); g.moveTo(p.ox, p.oy); g.lineTo(p.x, p.y); g.stroke(); g.fillStyle = 'rgba(0,0,0,.35)'; g.beginPath(); g.arc(p.ox, p.oy, 2, 0, 6.3); g.fill(); }
        g.beginPath(); g.arc(p.x, p.y, rad, 0, Math.PI * 2); g.fillStyle = c[0]; g.fill();
        g.lineWidth = o.rank <= 3 ? 3 : 1.6; g.strokeStyle = o.rank === 1 ? '#e0a81c' : o.rank === 2 ? '#9fb0c0' : o.rank === 3 ? '#c27b4a' : (c[2] || 'rgba(255,255,255,.9)'); g.stroke();
        g.fillStyle = c[1]; g.font = '800 ' + Math.round(rad * 1.05) + 'px "Zen Kaku Gothic New",sans-serif'; g.fillText(String(o.h.number), p.x, p.y + 0.5);
        if (o.rank <= 3 && !o.fin) {   // 上位3頭には順位の小さな札
          g.fillStyle = '#1b2430'; g.font = '700 10px "Zen Kaku Gothic New",sans-serif'; g.fillText(String(o.rank), p.x, p.y - rad - 6);
        }
      }
      g.textBaseline = 'alphabetic';
    }

    function drawMini(snap) {
      var W = mini.clientWidth || 640, H = 60, g = fit(mini, W, H), x0 = 14, x1 = W - 14;
      g.clearRect(0, 0, W, H);
      g.fillStyle = '#d6e3da'; g.fillRect(x0, H - 14, x1 - x0, 3);
      g.font = '10px "Zen Kaku Gothic New",sans-serif'; g.textAlign = 'center'; g.textBaseline = 'alphabetic'; g.fillStyle = '#667085';
      g.fillText('スタート', x0 + 14, H - 1); g.fillText('ゴール', x1 - 10, H - 1);
      for (var i = 0; i < 8; i++) { g.fillStyle = i % 2 ? '#fff' : '#111'; g.fillRect(x1 - 2, 3 + i * 3.6, 4, 3.6); }
      // 近い馬は上下に段をずらして重ならないようにする
      var placed = [];
      for (var q = snap.length - 1; q >= 0; q--) {
        var o = snap[q], x = x0 + (x1 - x0) * Math.min(1, o.run / distance), row = 0;
        while (row < 3 && placed.some(function (p) { return p.row === row && Math.abs(p.x - x) < 13; })) row++;
        placed.push({ x: x, row: row });
        var y = H - 20 - row * 11, c = gate(o.h.gate);
        g.beginPath(); g.arc(x, y, 6, 0, Math.PI * 2); g.fillStyle = c[0]; g.fill(); g.lineWidth = 1.2; g.strokeStyle = o.rank === 1 ? '#e0a81c' : (c[2] || 'rgba(0,0,0,.3)'); g.stroke();
        g.fillStyle = c[1]; g.font = '700 8px "Zen Kaku Gothic New",sans-serif'; g.textBaseline = 'middle'; g.fillText(String(o.h.number), x, y + 0.5);
      }
      g.textBaseline = 'alphabetic';
    }

    function frame() {
      if (!alive || !box.isConnected) { alive = false; return; }
      var t = Math.max(0, getT());
      var snap = snapshot(rp, t);
      drawMain(snap, t);
      var tick = Math.floor(t * 4);
      if (tick !== lastStrip) { lastStrip = tick; strip(snap, t); drawMini(snap); }
      if (t < doneAt) raf = requestAnimationFrame(frame);
    }
    raf = requestAnimationFrame(frame);
    return {
      setMode: setMode,
      destroy: function () { alive = false; cancelAnimationFrame(raf); el.innerHTML = ''; },
      /** 描画だけやり直す(画面サイズが変わったときなど) */
      redraw: function () { var t = Math.max(0, getT()), s = snapshot(rp, t); drawMain(s, t); drawMini(s); strip(s, t); }
    };
  }

  var api = { mount: mount, lengthsText: lengthsText, snapshot: snapshot, gate: gate };
  root.KeibaBroadcast = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
})(typeof window !== 'undefined' ? window : this);
