(function () {
  'use strict';
  var API = ((window.KEIBA_CONFIG || {}).api || '').replace(/\/+$/, '');
  var $ = function (s) { return document.querySelector(s); };
  var state = { type: 'line', jp: false, items: [], sel: null, detail: null, me: null, mode: null, fee: 0.3, merge: 1, count: 80, ma: true, lim: true, vol: true, nextPoll: 0, lastNow: 0, offset: 0 };
  var store = {
    get: function (k) { try { return localStorage.getItem(k); } catch (e) { return null; } },
    set: function (k, v) { try { if (v == null) localStorage.removeItem(k); else localStorage.setItem(k, v); } catch (e) { } }
  };

  // ---------- 色(CSSの変数から読む。明るい/暗いの切り替えと、色の向きの切り替えに自動でついてくる)
  function P() {
    var cs = getComputedStyle(document.body);
    function g(n) { return cs.getPropertyValue(n).trim(); }
    return { up: g('--up'), down: g('--down'), mute: g('--mute'), dim: g('--dim'), grid: g('--grid'), acc: g('--acc'), amber: g('--amber'), ink: g('--ink'), card: g('--card'), line: g('--line2') };
  }
  function applyJp() {
    document.body.classList.toggle('jp', state.jp);
    var b = $('#cj'); if (b) b.textContent = state.jp ? '色: 上がる=赤(日本式)' : '色: 上がる=緑';
  }

  // ---------- 表示の整形
  function comma(n) { return Math.round(n).toLocaleString('ja-JP'); }
  function fmtG(v) {          // 1億2,345万G の形(ゲーム側の Money.fmt と同じ)
    v = Math.round(v); if (v < 0) return '-' + fmtG(-v);
    if (v < 10000) return comma(v) + 'G';
    var oku = Math.floor(v / 1e8), man = Math.floor((v % 1e8) / 1e4), rest = v % 1e4, s = '';
    if (oku) s += comma(oku) + '億'; if (man) s += comma(man) + '万'; if (rest && !oku) s += comma(rest);
    return s + 'G';
  }
  function sgn(n) { return n > 0 ? '+' : n < 0 ? '-' : '±'; }
  function cls(n) { return n > 0 ? 'up' : n < 0 ? 'down' : 'flat'; }
  function span(min) { return min % 1440 === 0 ? (min / 1440) + '日' : min % 60 === 0 ? (min / 60) + '時間' : min + '分'; }
  function two(n) { return (n < 10 ? '0' : '') + n; }
  function hm(t) { var d = new Date(t); return two(d.getHours()) + ':' + two(d.getMinutes()); }
  function md(t) { var d = new Date(t); return (d.getMonth() + 1) + '/' + d.getDate(); }
  function el(tag, attrs, kids) {
    var e = document.createElement(tag);
    for (var k in (attrs || {})) { if (k === 'class') e.className = attrs[k]; else if (k.slice(0, 2) === 'on') e.addEventListener(k.slice(2), attrs[k]); else e.setAttribute(k, attrs[k]); }
    (kids || []).forEach(function (c) { if (c != null) e.appendChild(typeof c === 'string' ? document.createTextNode(c) : c); });
    return e;
  }
  function toast(msg, err) { var t = $('#toast'); t.textContent = msg; t.className = 'toast on' + (err ? ' err' : ''); clearTimeout(toast.t); toast.t = setTimeout(function () { t.className = 'toast'; }, 3200); }

  // ---------- 通信(視聴者=トークン、プレイヤー=クッキー)
  function req(path, body, tokenOk) {
    var h = {}, o = { headers: h, credentials: 'same-origin' };
    var tok = store.get('keiba.v.token');
    if (state.mode === 'v' && tok) h['X-Session'] = tok;
    if (body !== undefined) { o.method = 'POST'; h['Content-Type'] = 'application/json'; h['X-Requested-With'] = 'keiba'; o.body = JSON.stringify(body); }
    var pre = state.mode === 'p' ? '/my/api/' : '/v/api/';
    return fetch(API + pre + path, o).then(function (r) { return r.json().catch(function () { return {}; }).then(function (j) { return { ok: r.ok, status: r.status, j: j }; }); });
  }
  function pub(path) { return fetch(API + '/v/api/' + path, { credentials: 'same-origin' }).then(function (r) { return r.json(); }); }

  function whoami() {
    var tok = store.get('keiba.v.token');
    function tryPlayer() {
      return fetch(API + '/my/api/me', { credentials: 'same-origin' }).then(function (r) { return r.ok ? r.json() : null; }).then(function (j) {
        if (j && j.name) { state.mode = 'p'; state.me = { name: j.name, balance: j.balance }; } else { state.mode = null; state.me = null; }
      }).catch(function () { state.mode = null; });
    }
    function viewer(t) {
      return fetch(API + '/v/api/me', { headers: { 'X-Session': t } }).then(function (r) { return r.ok ? r.json() : null; }).then(function (j) {
        if (j && j.name) { state.mode = 'v'; state.me = { name: j.name, balance: j.balance }; return true; } return false;
      }).catch(function () { return false; });
    }
    if (/[?&]as=player/.test(location.search)) return tryPlayer();
    var p = tok ? viewer(tok) : Promise.resolve(false);
    return p.then(function (ok) {
      if (ok) return;
      var cred; try { cred = JSON.parse(store.get('keiba.v.cred') || 'null'); } catch (e) { cred = null; }
      if (cred && cred.name) return loginViewer(cred.name, cred.password, true).then(function (ok2) { if (!ok2) return tryPlayer(); });
      return tryPlayer();
    });
  }
  function loginViewer(name, pw, silent) {
    return fetch(API + '/v/api/login', { method: 'POST', headers: { 'Content-Type': 'application/json', 'X-Requested-With': 'keiba' }, body: JSON.stringify({ name: name, password: pw }) })
      .then(function (r) { return r.json().then(function (j) { return { ok: r.ok, j: j }; }); })
      .then(function (r) {
        if (r.ok && r.j.token) { store.set('keiba.v.token', r.j.token); store.set('keiba.v.cred', JSON.stringify({ name: name, password: pw })); state.mode = 'v'; state.me = { name: r.j.name, balance: r.j.balance }; return true; }
        if (!silent) toast(r.j.error || 'ログインできませんでした', true);
        return false;
      }).catch(function () { if (!silent) toast('つながりませんでした', true); return false; });
  }

  // ---------- データ取得
  function loadList() {
    var p = state.me ? req('stocks') : pub('stocks');
    return p.then(function (r) {
      var j = r.j || r;
      if (r.status === 401) { state.me = null; state.mode = null; return pub('stocks').then(function (x) { return x; }); }
      return j;
    }).then(function (j) {
      if (!j || !j.items) return;
      state.items = j.items; state.enabledOff = j.enabled === false; state.fee = j.feePct; state.maxOrder = j.maxOrder; state.maxHold = j.maxHold; state.lastNow = j.now; state.offset = j.now - Date.now();
      if (state.me && j.balance != null) state.me.balance = j.balance;
      if (!state.sel || !j.items.some(function (x) { return x.id === state.sel; })) state.sel = j.items.length ? j.items[0].id : null;
      renderList(); renderTicker(); renderWho();
    });
  }
  function loadDetail() {
    if (!state.sel) { state.detail = null; renderAll(); return Promise.resolve(); }
    var path = 'stocks/' + encodeURIComponent(state.sel) + '?n=' + state.count + '&merge=' + state.merge;
    var p = state.me ? req(path) : pub(path);
    return p.then(function (r) { return r.j || r; }).then(function (j) {
      if (j && j.id) { state.detail = j; if (state.me && j.balance != null) state.me.balance = j.balance; }
      renderAll();
    });
  }
  function loadPortfolio() {
    if (!state.me) { state.pf = null; renderHold(); return Promise.resolve(); }
    return req('stocks/me').then(function (r) { state.pf = r.ok ? r.j : null; renderHold(); });
  }
  function refresh() { return loadList().then(function () { return Promise.all([loadDetail(), loadPortfolio()]); }); }

  // ---------- 一覧・ティッカー・ヘッダー
  function spark(cv, vals, up) {
    var w = cv.clientWidth || 200, h = cv.clientHeight || 26, dpr = window.devicePixelRatio || 1;
    cv.width = w * dpr; cv.height = h * dpr; var c = cv.getContext('2d'); c.scale(dpr, dpr);
    var mn = Math.min.apply(null, vals), mx = Math.max.apply(null, vals); if (mx === mn) { mx += 1; mn -= 1; }
    var pl = P(); c.strokeStyle = up > 0 ? pl.up : up < 0 ? pl.down : pl.mute; c.lineWidth = 1.5; c.lineJoin = 'round'; c.beginPath();
    vals.forEach(function (v, i) { var x = vals.length < 2 ? 0 : i * (w - 2) / (vals.length - 1) + 1, y = h - 3 - (v - mn) / (mx - mn) * (h - 6); if (i) c.lineTo(x, y); else c.moveTo(x, y); });
    c.stroke();
  }
  function renderList() {
    var ul = $('#list'); ul.textContent = '';
    state.items.forEach(function (s) {
      var cv = el('canvas', { 'aria-hidden': 'true' });
      var li = el('li', {}, [el('button', { class: 'row' + (s.id === state.sel ? ' on' : ''), type: 'button', onclick: function () { state.sel = s.id; renderList(); loadDetail(); } }, [
        el('div', {}, [el('div', { class: 'nm' }, [s.name]), el('div', { class: 'cd' }, [s.company ? el('span', { class: 'tag' }, ['上場']) : null, s.code + (s.sector && !s.company ? ' ・ ' + s.sector : s.company ? ' ・ ' + s.company.owner : '') + (s.holding && s.holding.qty > 0 ? ' ・ ' + comma(s.holding.qty) + '株' : '')])]),
        el('div', {}, [el('div', { class: 'px ' + cls(s.chg) }, [comma(s.price)]), el('div', { class: 'ch ' + cls(s.chg) }, [sgn(s.chg) + Math.abs(s.chgPct).toFixed(2) + '%'])]),
        cv])]);
      ul.appendChild(li);
      spark(cv, s.spark, s.chg);
    });
    if (!state.items.length) ul.appendChild(el('li', { class: 'empty', style: 'padding:14px' }, ['まだ銘柄がありません。管理ページの「株」で作れます。']));
  }
  function renderTicker() {
    var t = $('#ticker'); t.textContent = '';
    state.items.forEach(function (s) {
      t.appendChild(el('span', {}, [el('b', {}, [s.code]), el('span', { class: cls(s.chg), style: 'margin:0' }, [comma(s.price) + ' ' + (s.chg > 0 ? '▲' : s.chg < 0 ? '▼' : '■') + Math.abs(s.chgPct).toFixed(2) + '%'])]));
    });
  }
  function renderWho() {
    var w = $('#who'); w.textContent = '';
    if (state.me) {
      w.appendChild(el('span', {}, [state.me.name + (state.mode === 'p' ? '(プレイヤー)' : '')]));
      w.appendChild(el('span', { class: 'bal' }, [fmtG(state.me.balance)]));
      if (state.mode === 'v') w.appendChild(el('button', { class: 'pill', type: 'button', onclick: function () { store.set('keiba.v.token', null); store.set('keiba.v.cred', null); state.me = null; state.mode = null; state.pf = null; refresh(); } }, ['ログアウト']));
    } else w.appendChild(el('span', { style: 'color:var(--mute)' }, ['ログインすると売買できます']));
  }

  function renderHead() {
    var d = state.detail, h = $('#head'); h.textContent = '';
    if (!d) { h.appendChild(el('div', { class: 'empty' }, ['銘柄を選んでください'])); return; }
    var pos = d.max > d.min ? (d.price - d.min) / (d.max - d.min) : 0.5;
    h.appendChild(el('div', { class: 't1' }, [el('div', { class: 'nm' }, [d.name]), el('div', { class: 'meta' }, [d.code + (d.company ? ' ・ 上場企業(オーナー ' + d.company.owner + ')' : d.sector ? ' ・ ' + d.sector : '') + (d.desc ? ' ・ ' + d.desc : '')])]));
    h.appendChild(el('div', { class: 'big' }, [comma(d.price)]));
    h.appendChild(el('div', { class: 'chg ' + cls(d.chg) }, [sgn(d.chg) + comma(Math.abs(d.chg)) + '(' + sgn(d.chg) + Math.abs(d.chgPct).toFixed(2) + '%)' + ' 前回比']));
    var st = el('div', { class: 'stats' }, [
      el('div', {}, ['24時間の高値', el('b', {}, [comma(d.hi24)])]), el('div', {}, ['24時間の安値', el('b', {}, [comma(d.lo24)])]),
      el('div', {}, ['24時間の変化', el('b', { class: cls(d.chg24) }, [sgn(d.chg24) + Math.abs(d.chg24Pct).toFixed(2) + '%'])]),
      d.company ? el('div', {}, ['時価総額', el('b', {}, [fmtG(d.company.cap)])]) : null,
      el('div', {}, ['値動きの間隔', el('b', {}, [span(d.intervalMin)])]),
      el('div', {}, ['次の値動きまで', el('b', { id: 'cd' }, ['--:--'])])]);
    h.appendChild(st);
    if (d.company) { h.appendChild(el('div', { class: 'gauge', style: 'grid-template-columns:1fr' }, [el('span', {}, ['評価額 ' + fmtG(d.company.value) + ' ÷ 発行 ' + comma(d.company.issued) + '株 に向かって、株価が動きます'])])); tickClock(); return; }
    var g = el('div', { class: 'gauge', title: '最低値と最大値のあいだの、いまの位置' }, [el('span', {}, ['最低値 ' + comma(d.min)]), el('div', { class: 'trk' }, [el('div', { class: 'dot', style: 'left:' + (pos * 100).toFixed(1) + '%' })]), el('span', {}, ['最大値 ' + comma(d.max)])]);
    h.appendChild(g);
    tickClock();
  }
  function tickClock() {
    var now = Date.now() + state.offset, c = $('#clock'); if (c) c.textContent = hm(now) + ':' + two(new Date(now).getSeconds());
    var cd = $('#cd'); if (cd && state.detail) {
      var left = Math.max(0, Math.round((state.detail.nextMs - now) / 1000));
      cd.textContent = state.detail.enabled === false ? '停止中' : (left >= 3600 ? Math.floor(left / 3600) + ':' : '') + two(Math.floor(left / 60) % 60) + ':' + two(left % 60);
      if (left === 0 && Date.now() > state.nextPoll) { state.nextPoll = Date.now() + 4000; setTimeout(refresh, 1500); }
    }
  }

  // ---------- チャート
  function renderBar() {
    var d = state.detail, b = $('#bar'); b.textContent = '';
    var iv = d ? d.intervalMin : 60;
    var mseg = el('div', { class: 'seg', role: 'group', 'aria-label': '足の長さ' });
    [1, 4, 12, 24].forEach(function (m) { mseg.appendChild(el('button', { type: 'button', class: state.merge === m ? 'on' : '', title: '1本=' + span(iv * m), onclick: function () { state.merge = m; loadDetail(); } }, [span(iv * m)])); });
    var tseg = el('div', { class: 'seg', role: 'group', 'aria-label': 'チャートの種類' });
    [['line', 'ライン'], ['candle', 'ローソク足']].forEach(function (t) { tseg.appendChild(el('button', { type: 'button', class: state.type === t[0] ? 'on' : '', onclick: function () { state.type = t[0]; store.set('keiba.stock.type', t[0]); renderBar(); drawChart(); } }, [t[1]])); });
    var cseg = el('div', { class: 'seg', role: 'group', 'aria-label': '表示する本数' });
    [40, 80, 160, 300].forEach(function (n) { cseg.appendChild(el('button', { type: 'button', class: state.count === n ? 'on' : '', onclick: function () { state.count = n; loadDetail(); } }, [n + '本'])); });
    function chk(label, key) { var i = el('input', { type: 'checkbox' }); i.checked = state[key]; i.addEventListener('change', function () { state[key] = i.checked; drawChart(); }); return el('label', {}, [i, label]); }
    b.appendChild(tseg); b.appendChild(el('span', { style: 'margin-left:6px' }, ['1本の長さ'])); b.appendChild(mseg); b.appendChild(el('span', { style: 'margin-left:10px' }, ['表示'])); b.appendChild(cseg);
    b.appendChild(el('span', { class: 'sp' })); b.appendChild(chk('移動平均', 'ma')); b.appendChild(chk('最低値・最大値の線', 'lim')); b.appendChild(chk('出来高', 'vol'));
  }

  var hit = { rects: [], hover: -1 };
  function drawChart() {
    var cv = $('#cv'), d = state.detail; if (!cv) return;
    var W = cv.clientWidth, H = cv.clientHeight, dpr = window.devicePixelRatio || 1;
    cv.width = W * dpr; cv.height = H * dpr; var c = cv.getContext('2d'); c.setTransform(dpr, 0, 0, dpr, 0, 0); c.clearRect(0, 0, W, H);
    var cs = d ? d.candles : [];
    var pl = P();
    if (!cs.length) { c.fillStyle = pl.mute; c.font = '14px sans-serif'; c.fillText('チャートがまだありません', 20, 40); return; }
    var padL = 12, padR = 70, padT = 14, padB = 24, volH = state.vol ? Math.round(H * 0.17) : 0;
    var pw = W - padL - padR, ph = H - padT - padB - volH - (state.vol ? 8 : 0);
    var lo = Infinity, hi = -Infinity; cs.forEach(function (k) { lo = Math.min(lo, k[3]); hi = Math.max(hi, k[2]); });
    var rng = hi - lo || 1; lo -= rng * 0.08; hi += rng * 0.08;
    var limLines = [];
    if (state.lim) { if (d.max <= hi + rng * 0.15 && d.max >= lo) limLines.push([d.max, '最大値']); if (d.min >= lo - rng * 0.15 && d.min <= hi) limLines.push([d.min, '最低値']); }
    limLines.forEach(function (l) { hi = Math.max(hi, l[0]); lo = Math.min(lo, l[0]); }); rng = hi - lo || 1;
    function Y(v) { return padT + (hi - v) / rng * ph; }
    var n = cs.length, step = pw / n, bw = Math.max(2, Math.min(18, step * 0.62));
    function X(i) { return padL + step * (i + 0.5); }
    // 格子
    c.font = '11px "Roboto","Noto Sans JP",sans-serif'; c.textBaseline = 'middle';
    var ticks = 6; for (var i = 0; i <= ticks; i++) {
      var v = lo + rng * i / ticks, y = Y(v);
      c.strokeStyle = pl.grid; c.lineWidth = 1; c.beginPath(); c.moveTo(padL, y + .5); c.lineTo(W - padR, y + .5); c.stroke();
      c.fillStyle = pl.mute; c.textAlign = 'left'; c.fillText(comma(v), W - padR + 8, y);
    }
    var lw = state.merge * d.intervalMin >= 1440 ? 46 : 92, every = Math.max(1, Math.ceil(lw / step)); c.textAlign = 'center'; c.textBaseline = 'top';
    for (var j = 0; j < n; j += every) { var x = X(j); c.strokeStyle = pl.grid; c.beginPath(); c.moveTo(x + .5, padT); c.lineTo(x + .5, padT + ph); c.stroke(); c.fillStyle = pl.dim; var t = cs[j][0]; c.fillText((state.merge * d.intervalMin >= 1440 ? md(t) : md(t) + ' ' + hm(t)), x, H - padB + 6); }
    // 最低値・最大値の線
    limLines.forEach(function (l) {
      var y = Y(l[0]); c.save(); c.setLineDash([6, 5]); c.strokeStyle = pl.amber; c.lineWidth = 1; c.beginPath(); c.moveTo(padL, y + .5); c.lineTo(W - padR, y + .5); c.stroke(); c.restore();
      c.fillStyle = pl.amber; c.textAlign = 'left'; c.textBaseline = 'middle'; c.fillText(l[1] + ' ' + comma(l[0]), padL + 4, y - 8);
    });
    // 出来高
    if (state.vol) {
      var vm = Math.max.apply(null, cs.map(function (k) { return k[5]; })) || 1, vy = padT + ph + 8;
      cs.forEach(function (k, i) { var up = k[4] >= k[1]; c.globalAlpha = .35; c.fillStyle = up ? pl.up : pl.down; var hh = Math.max(1, k[5] / vm * (volH - 2)); c.fillRect(X(i) - bw / 2, vy + volH - hh, bw, hh); c.globalAlpha = 1; });
    }
    // 移動平均
    if (state.ma) [[5, pl.acc], [20, pl.amber]].forEach(function (m) {
      if (n < m[0]) return; c.strokeStyle = m[1]; c.lineWidth = 1.3; c.beginPath(); var started = false;
      for (var i = m[0] - 1; i < n; i++) { var s = 0; for (var q = i - m[0] + 1; q <= i; q++) s += cs[q][4]; var y = Y(s / m[0]); if (!started) { c.moveTo(X(i), y); started = true; } else c.lineTo(X(i), y); }
      c.stroke(); c.shadowBlur = 0;
    });
    // 値段の線(既定)かローソク足
    hit.rects = [];
    var trend = cs[n - 1][4] >= cs[0][1] ? pl.up : pl.down;
    if (state.type === 'line') {
      c.beginPath(); cs.forEach(function (k, i) { var x = X(i), y = Y(k[4]); if (i) c.lineTo(x, y); else c.moveTo(x, y); });
      c.strokeStyle = trend; c.lineWidth = 2; c.lineJoin = 'round'; c.stroke();
      c.lineTo(X(n - 1), padT + ph); c.lineTo(X(0), padT + ph); c.closePath();
      var gr = c.createLinearGradient(0, padT, 0, padT + ph); gr.addColorStop(0, trend); gr.addColorStop(1, 'transparent');
      c.globalAlpha = .16; c.fillStyle = gr; c.fill(); c.globalAlpha = 1;
      cs.forEach(function (k, i) { hit.rects.push([X(i) - step / 2, X(i) + step / 2]); });
    } else cs.forEach(function (k, i) {
      var up = k[4] >= k[1], col = up ? pl.up : pl.down, x = X(i);
      c.strokeStyle = col; c.fillStyle = col; c.lineWidth = 1.3;
      c.beginPath(); c.moveTo(x, Y(k[2])); c.lineTo(x, Y(k[3])); c.stroke();
      var y1 = Y(Math.max(k[1], k[4])), y2 = Y(Math.min(k[1], k[4])); c.fillRect(x - bw / 2, y1, bw, Math.max(1.5, y2 - y1));
      hit.rects.push([x - step / 2, x + step / 2]);
    });
    // 現在値の線
    var last = cs[n - 1][4], ly = Y(last), lc = cs[n - 1][4] >= cs[n - 1][1] ? pl.up : pl.down;
    c.save(); c.setLineDash([2, 3]); c.strokeStyle = lc; c.beginPath(); c.moveTo(padL, ly + .5); c.lineTo(W - padR, ly + .5); c.stroke(); c.restore();
    c.fillStyle = lc; c.fillRect(W - padR + 2, ly - 9, padR - 4, 18); c.fillStyle = '#fff'; c.font = '500 12px "Roboto","Noto Sans JP",sans-serif'; c.textAlign = 'left'; c.textBaseline = 'middle'; c.fillText(comma(last), W - padR + 7, ly);
    // 十字線
    if (hit.hover >= 0 && hit.hover < n) {
      var x = X(hit.hover), k = cs[hit.hover]; c.strokeStyle = pl.line; c.lineWidth = 1; c.beginPath(); c.moveTo(x + .5, padT); c.lineTo(x + .5, padT + ph + volH + 8); c.stroke();
      var tip = $('#tip'); tip.hidden = false; var up = k[4] >= k[1];
      tip.textContent = ''; [['時刻', md(k[0]) + ' ' + hm(k[0])], ['始値', comma(k[1])], ['高値', comma(k[2])], ['安値', comma(k[3])], ['終値', comma(k[4])], ['前足比', sgn(k[4] - k[1]) + comma(Math.abs(k[4] - k[1]))], ['出来高', comma(k[5])]].forEach(function (r) {
        var line = el('div', {}, [el('span', { class: 'k' }, [r[0]]), el('span', { class: r[0] === '終値' || r[0] === '前足比' ? (up ? 'up' : 'down') : '' }, [r[1]])]); tip.appendChild(line);
      });
      var tx = x + 14; if (tx + 150 > W) tx = x - 160; tip.style.left = Math.max(4, tx) + 'px'; tip.style.top = '10px';
    } else $('#tip').hidden = true;
  }
  function bindChart() {
    var cv = $('#cv');
    function move(ev) {
      var r = cv.getBoundingClientRect(), x = (ev.touches ? ev.touches[0].clientX : ev.clientX) - r.left, idx = -1;
      for (var i = 0; i < hit.rects.length; i++) if (x >= hit.rects[i][0] && x < hit.rects[i][1]) { idx = i; break; }
      if (idx !== hit.hover) { hit.hover = idx; drawChart(); }
    }
    cv.addEventListener('mousemove', move); cv.addEventListener('touchstart', move, { passive: true }); cv.addEventListener('touchmove', move, { passive: true });
    cv.addEventListener('mouseleave', function () { hit.hover = -1; drawChart(); });
    window.addEventListener('resize', function () { renderList(); drawChart(); });
  }

  // ---------- 売買・持ち株・取引の記録
  var qtyVal = 10;
  function renderTrade() {
    var d = state.detail, box = $('#trade'); box.textContent = '';
    box.appendChild(el('h2', {}, ['売買', el('small', {}, ['手数料 ' + state.fee + '%'])]));
    if (!d) { box.appendChild(el('div', { class: 'empty' }, ['銘柄を選んでください'])); return; }
    if (!state.me) {
      var nm = el('input', { placeholder: 'ID', autocomplete: 'username', 'aria-label': 'ID' }), pw = el('input', { type: 'password', placeholder: 'パスワード', autocomplete: 'current-password', 'aria-label': 'パスワード' });
      var f = el('form', { class: 'login', onsubmit: function (e) { e.preventDefault(); loginViewer(nm.value.trim(), pw.value, false).then(function (ok) { if (ok) refresh(); }); } }, [nm, pw, el('button', { type: 'submit' }, ['視聴者としてログイン'])]);
      box.appendChild(f);
      box.appendChild(el('p', { class: 'hint' }, ['アカウントがない人は ', el('a', { href: '../app/' }, ['視聴者ページ']), ' で作れます。プレイヤーは ', el('a', { href: '../my/' }, ['マイページ']), ' にログインしてから、このページを開き直してください。']));
      return;
    }
    var h = d.holding || { qty: 0 };
    var inp = el('input', { type: 'number', min: '1', step: '1', value: String(qtyVal), 'aria-label': '株数', inputmode: 'numeric' });
    var est = el('div', { class: 'est' });
    function qv() { var v = Math.floor(+inp.value); return isFinite(v) && v > 0 ? v : 0; }
    function upd() {
      qtyVal = qv() || qtyVal; var q = qv(), gross = q * d.price, fee = q ? Math.max(1, Math.ceil(gross * state.fee / 100)) : 0;
      est.textContent = ''; est.appendChild(el('div', {}, ['値段 ', el('b', {}, [comma(d.price) + 'G']), ' × ' + comma(q) + '株 = ', el('b', {}, [fmtG(gross)])]));
      est.appendChild(el('div', {}, ['手数料 ', el('b', {}, [fmtG(fee)])]));
      est.appendChild(el('div', {}, ['買うと ', el('b', { class: 'up' }, [fmtG(gross + fee)]), ' / 売ると ', el('b', { class: 'down' }, [fmtG(Math.max(0, gross - fee))])]));
      est.appendChild(el('div', {}, ['持っている株 ', el('b', {}, [comma(h.qty) + '株']), ' ・ 残高 ', el('b', {}, [fmtG(state.me.balance)])]));
      buy.disabled = !q || state.enabledOff; sell.disabled = !q || h.qty <= 0;
    }
    function step(delta) { inp.value = Math.max(1, (qv() || 1) + delta); upd(); }
    var minus = el('button', { type: 'button', 'aria-label': '減らす', onclick: function () { step(-10); } }, ['−']), plus = el('button', { type: 'button', 'aria-label': '増やす', onclick: function () { step(10); } }, ['＋']);
    box.appendChild(el('div', { class: 'qty' }, [minus, inp, plus]));
    var quick = el('div', { class: 'quick' });
    [1, 10, 100, 1000].forEach(function (q) { quick.appendChild(el('button', { type: 'button', onclick: function () { inp.value = q; upd(); } }, [comma(q)])); });
    quick.appendChild(el('button', { type: 'button', onclick: function () { var per = d.price * (1 + state.fee / 100); inp.value = Math.max(1, Math.min(state.maxOrder, Math.floor(state.me.balance / per))); upd(); } }, ['買える分']));
    quick.appendChild(el('button', { type: 'button', onclick: function () { inp.value = Math.max(1, h.qty); upd(); } }, ['全部']));
    box.appendChild(quick); box.appendChild(est);
    var buy = el('button', { class: 'buy', type: 'button', onclick: function () { trade('buy', d.id, qv()); } }, ['買う']);
    var sell = el('button', { class: 'sell', type: 'button', onclick: function () { trade('sell', d.id, qv()); } }, ['売る']);
    box.appendChild(el('div', { class: 'go' }, [buy, sell]));
    box.appendChild(el('p', { class: 'hint' }, ['1回に' + comma(state.maxOrder) + '株まで・1銘柄で' + comma(state.maxHold) + '株まで持てます。']));
    inp.addEventListener('input', upd); upd();
  }
  function trade(side, id, qty) {
    req('stocks/' + encodeURIComponent(id) + '/' + side, { qty: qty }).then(function (r) {
      if (r.status === 401) { state.me = null; state.mode = null; refresh(); toast('ログインしなおしてください', true); return; }
      toast(r.j.message || r.j.error || '失敗しました', !r.j.ok);
      if (r.j.ok && state.me && r.j.balance != null) state.me.balance = r.j.balance;
      refresh();
    }).catch(function () { toast('つながりませんでした', true); });
  }
  function renderHold() {
    var box = $('#hold'); box.textContent = '';
    box.appendChild(el('h2', {}, ['持ち株', el('small', {}, ['評価は、いまの値段で'])]));
    if (!state.me) { box.appendChild(el('div', { class: 'empty' }, ['ログインすると、持っている株と損益が出ます'])); return; }
    var pf = state.pf;
    if (!pf) { box.appendChild(el('div', { class: 'empty' }, ['読み込み中…'])); return; }
    box.appendChild(el('div', { class: 'sumline' }, [
      el('div', {}, ['評価額', el('b', {}, [fmtG(pf.value)])]),
      el('div', {}, ['含み損益', el('b', { class: cls(pf.pl) }, [sgn(pf.pl) + fmtG(Math.abs(pf.pl))])]),
      el('div', {}, ['確定した損益', el('b', { class: cls(pf.realized) }, [sgn(pf.realized) + fmtG(Math.abs(pf.realized))])])]));
    if (!pf.items.length) { box.appendChild(el('div', { class: 'empty' }, ['まだ株を持っていません。気になる銘柄を買ってみましょう。'])); return; }
    var tb = el('table', {}, [el('thead', {}, [el('tr', {}, ['銘柄', '株数', '平均', '損益'].map(function (t) { return el('th', {}, [t]); }))])]);
    var body = el('tbody');
    pf.items.forEach(function (it) {
      body.appendChild(el('tr', { style: 'cursor:pointer', onclick: function () { state.sel = it.id; renderList(); loadDetail(); } }, [
        el('td', {}, [it.name]), el('td', {}, [comma(it.qty)]), el('td', {}, [comma(it.avg)]),
        el('td', { class: cls(it.pl) }, [sgn(it.pl) + fmtG(Math.abs(it.pl))])]));
    });
    tb.appendChild(body); box.appendChild(tb);
  }
  function renderTape() {
    var box = $('#tapecard'), d = state.detail; box.textContent = '';
    box.appendChild(el('h2', {}, ['みんなの売買', el('small', {}, [d ? d.code : ''])]));
    var ul = el('ul', { class: 'tl' });
    ((d && d.tape) || []).forEach(function (t) {
      ul.appendChild(el('li', {}, [el('span', { class: 't' }, [hm(t.t)]), el('span', {}, [t.who + ' ', el('b', { class: t.side === 'B' ? 'up' : 'down' }, [t.side === 'B' ? '買い' : '売り']), ' ' + comma(t.qty) + '株']), el('span', { class: 'flat' }, [comma(t.price)])]));
    });
    if (!ul.children.length) ul.appendChild(el('li', { class: 'empty' }, ['まだ売買はありません']));
    box.appendChild(ul);
  }
  function renderAbout() {
    var box = $('#about'), d = state.detail; if (!box) return;
    if (!d || !d.company) { box.hidden = true; return; }
    var c = d.company; box.hidden = false; box.textContent = '';
    box.appendChild(el('h2', {}, ['会社の情報', el('small', {}, ['牧場・馬主の株式会社'])]));
    box.appendChild(el('p', {}, [d.desc || 'まだ紹介文はありません。']));
    function it(k, v) { return el('div', {}, [el('dt', {}, [k]), el('dd', {}, [v])]); }
    var dl = el('dl'); [it('オーナー', c.owner), it('時価総額', fmtG(c.cap)), it('評価額(馬・賞金・勝ち数から)', fmtG(c.value)), it('発行株数', comma(c.issued) + '株'),
      it('配当', c.dividendPct > 0 ? '賞金の' + c.dividendPct + '%を株主へ' : 'なし'), it('これまでに払った配当', fmtG(c.divTotal))].forEach(function (n) { dl.appendChild(n); });
    box.appendChild(dl);
  }
  function renderAll() { renderHead(); renderBar(); drawChart(); renderTrade(); renderHold(); renderTape(); renderAbout(); }

  var savedType = store.get('keiba.stock.type'); if (savedType === 'candle' || savedType === 'line') state.type = savedType;
  state.jp = store.get('keiba.stock.jp') === '1'; applyJp();
  $('#cj').addEventListener('click', function () { state.jp = !state.jp; store.set('keiba.stock.jp', state.jp ? '1' : '0'); applyJp(); renderList(); renderTicker(); renderAll(); });
  bindChart();
  whoami().then(function () { return refresh(); }).then(function () {
    setInterval(function () { loadList().then(function () { loadDetail(); loadPortfolio(); }); }, 6000);
    setInterval(tickClock, 1000);
  });
})();
