(function () {
  'use strict';
  var API = ((window.KEIBA_CONFIG || {}).api || '').replace(/\/+$/, '');
  var $ = function (s) { return document.querySelector(s); };
  var state = { mode: null, me: null, races: [], inst: '', items: [], tab: 'row', hist: null, open: null, busy: false };
  var store = {
    get: function (k) { try { return localStorage.getItem(k); } catch (e) { return null; } },
    set: function (k, v) { try { if (v == null) localStorage.removeItem(k); else localStorage.setItem(k, v); } catch (e) { } }
  };
  var embed = /[?&]as=player/.test(location.search);
  if (embed) document.body.classList.add('embed');

  function comma(n) { return Math.round(n).toLocaleString('ja-JP'); }
  function fmtG(v) {
    v = Math.round(v); if (v < 0) return '-' + fmtG(-v);
    if (v < 10000) return comma(v) + 'G';
    var oku = Math.floor(v / 1e8), man = Math.floor((v % 1e8) / 1e4), rest = v % 1e4, s = '';
    if (oku) s += comma(oku) + '億'; if (man) s += comma(man) + '万'; if (rest && !oku) s += comma(rest);
    return s + 'G';
  }
  function pct(x) { return Math.round(x * 100) + '%'; }
  function el(tag, attrs, kids) {
    var e = document.createElement(tag);
    for (var k in (attrs || {})) { if (k === 'class') e.className = attrs[k]; else if (k.slice(0, 2) === 'on') e.addEventListener(k.slice(2), attrs[k]); else if (k === 'style') e.style.cssText = attrs[k]; else e.setAttribute(k, attrs[k]); }
    (kids || []).forEach(function (c) { if (c != null) e.appendChild(typeof c === 'string' ? document.createTextNode(c) : c); });
    return e;
  }
  function toast(msg, err) { var t = $('#toast'); t.textContent = msg; t.className = 'toast on' + (err ? ' err' : ''); clearTimeout(toast.t); toast.t = setTimeout(function () { t.className = 'toast'; }, 3200); }
  function mmss(ms) { var s = Math.max(0, Math.round(ms / 1000)); return Math.floor(s / 60) + '分' + (s % 60 < 10 ? '0' : '') + (s % 60) + '秒'; }

  // ---------- 通信(視聴者=トークン、プレイヤー=クッキー。株のページと同じ)
  function req(path, body) {
    var h = {}, o = { headers: h, credentials: 'same-origin' };
    var tok = store.get('keiba.v.token');
    if (state.mode === 'v' && tok) h['X-Session'] = tok;
    if (body !== undefined) { o.method = 'POST'; h['Content-Type'] = 'application/json'; h['X-Requested-With'] = 'keiba'; o.body = JSON.stringify(body); }
    var pre = state.mode === 'p' ? '/my/api/' : '/v/api/';
    return fetch(API + pre + path, o).then(function (r) { return r.json().catch(function () { return {}; }).then(function (j) { return { ok: r.ok, status: r.status, j: j }; }); });
  }
  function whoami() {
    var tok = store.get('keiba.v.token');
    function tryPlayer() {
      return fetch(API + '/my/api/me', { credentials: 'same-origin' }).then(function (r) { return r.ok ? r.json() : null; }).then(function (j) {
        if (j && j.name) { state.mode = 'p'; state.me = { name: j.name, balance: j.balance }; } else { state.mode = 'v'; state.me = null; }
      }).catch(function () { state.mode = 'v'; });
    }
    function viewer(t) {
      return fetch(API + '/v/api/me', { headers: { 'X-Session': t } }).then(function (r) { return r.ok ? r.json() : null; }).then(function (j) {
        if (j && j.name) { state.mode = 'v'; state.me = { name: j.name, balance: j.balance }; return true; } return false;
      }).catch(function () { return false; });
    }
    if (embed) return tryPlayer();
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

  function renderWho() {
    var w = $('#who'); w.textContent = '';
    if (state.me) { w.appendChild(el('span', {}, [state.me.name + ' さん'])); w.appendChild(el('b', {}, [fmtG(state.me.balance || 0)])); return; }
    var nm = el('input', { placeholder: '名前', 'aria-label': '名前', autocomplete: 'username' }), pw = el('input', { type: 'password', placeholder: 'パスワード', 'aria-label': 'パスワード', autocomplete: 'current-password' });
    w.appendChild(el('form', { class: 'login', onsubmit: function (e) { e.preventDefault(); loginViewer(nm.value.trim(), pw.value, false).then(function (ok) { if (ok) refresh(); }); } }, [nm, pw, el('button', { class: 'btn', type: 'submit' }, ['ログイン'])]));
  }

  // ---------- データ
  function refresh() {
    return req('tipsters' + (state.inst ? '?inst=' + encodeURIComponent(state.inst) : '')).then(function (r) {
      var j = r.j || {};
      if (!j.items) { $('#row').textContent = ''; $('#row').appendChild(el('p', { class: 'empty' }, [j.error || '読み込めませんでした'])); return; }
      state.items = j.items; state.races = j.races || [];
      if (state.me) state.me.balance = j.balance;
      if (!state.inst || !state.races.some(function (x) { return x.id === state.inst; })) {
        var first = state.races.length ? state.races[0].id : '';
        if (first !== state.inst) { state.inst = first; if (first) return refresh(); }
      }
      renderWho(); renderRaces(); renderRow();
    });
  }
  function loadHist() {
    if (!state.me) { state.hist = { items: [] }; renderHist(); return; }
    req('tipsters/mine').then(function (r) { state.hist = r.j || { items: [] }; renderHist(); });
  }

  // ---------- 画面
  function renderRaces() {
    var box = $('#races'); box.textContent = '';
    if (!state.races.length) { box.appendChild(el('p', { class: 'empty' }, ['いま聞けるレースはありません。出走表ができて、馬券が買える間だけ窓口が開きます。'])); return; }
    state.races.forEach(function (r) {
      var b = el('button', { class: 'stub', role: 'option', 'aria-selected': r.id === state.inst ? 'true' : 'false', onclick: function () { state.inst = r.id; refresh(); } }, [
        el('span', { class: 'g' }, [r.gradeLabel || r.grade]), el('span', { class: 'n' }, [r.race]),
        el('span', { class: 'm' }, [(r.venue ? r.venue + ' ・ ' : '') + (r.conditions || '') + ' ・ ' + r.heads + '頭']),
        el('span', { class: 'm' }, [r.state + '(あと' + mmss(r.remainingMs) + ')'])]);
      box.appendChild(b);
    });
  }
  function stars(n) { return '★★★★★'.slice(0, n) + '☆☆☆☆☆'.slice(0, 5 - n); }
  function window_(t) {
    var s = t.stats || {};
    var card = el('article', { class: 'win', style: '--c:' + t.color }, [
      el('div', { class: 'sign', 'aria-hidden': 'true' }, [el('span', {}, [t.name])]),
      el('div', { class: 'body' }, [
        el('div', {}, [el('h3', { style: 'margin:0;font:800 20px/1.3 var(--serif);color:var(--paper)' }, [t.name]), el('div', { class: 'ttl' }, [t.title])]),
        el('p', { class: 'cc' }, [t.catchcopy]),
        el('div', { class: 'chips' }, [el('span', { class: 'chip style' }, [t.styleLabel]), el('span', { class: 'chip' }, [el('span', { class: 'stars', title: '腕前' }, [stars(t.stars)])])]),
        el('div', { class: 'stat' }, s.judged ? [el('span', {}, ['◎が1着 ', el('b', {}, [pct(s.winRate)])]), el('span', {}, ['3着内 ', el('b', {}, [pct(s.top3Rate)])]), el('span', {}, [s.judged + '回の実績'])] : [el('span', {}, ['まだ実績がありません'])]),
        el('div', { class: 'foot' }, [
          el('span', { class: 'fee' }, [fmtG(t.fee), el('small', {}, ['1レースごと'])]),
          t.bought ? el('span', { class: 'got' }, ['聞いた(無料で見直せます)']) : null,
          el('button', { class: 'btn' + (t.bought ? '' : ' primary'), disabled: state.inst ? null : 'disabled', onclick: function () { openBooth(t); } }, [t.bought ? '見直す' : '窓口で聞く'])])])]);
    return card;
  }
  function renderRow() {
    var box = $('#row'); box.textContent = '';
    if (!state.items.length) { box.appendChild(el('p', { class: 'empty' }, ['いまは窓口が閉まっています。'])); return; }
    state.items.forEach(function (t) { box.appendChild(window_(t)); });
  }
  function slip(rec) {
    var picks = rec.picks || [], bets = rec.bets || [];
    var s = el('div', { class: 'slip stamp' }, [
      el('h4', {}, [rec.race + (rec.venue ? '(' + rec.venue + ')' : '')]),
      el('p', { class: 'cm' }, [rec.comment]),
      el('ul', { class: 'picks' }, picks.map(function (p) {
        return el('li', { class: 'pk' }, [el('span', { class: 'mk' }, [p.mark]), el('span', { class: 'no' }, [String(p.number)]),
          el('span', { class: 'nm' }, [p.name + '(' + p.pop + '番人気)', el('span', { class: 'rs' }, [p.reason])])]);
      })),
      el('div', { class: 'bets' }, bets.map(function (b) {
        return el('div', { class: 'bet' }, [el('span', { class: 't' }, [b.label]), el('span', { class: 'p' }, [(b.picks || []).join(' - ')]), el('span', { class: 'n' }, [b.note]), rec.judged ? el('span', { class: 'h' }, [b.hit ? '的中!' : 'ハズレ']) : null]);
      }))]);
    return s;
  }
  function openBooth(t) {
    state.open = t;
    var sc = $('#scrim'), bo = $('#booth'); bo.textContent = ''; bo.style.setProperty('--c', t.color);
    var race = state.races.filter(function (r) { return r.id === state.inst; })[0];
    var pane = el('div', { class: 'pane' });
    bo.appendChild(el('div', { class: 'booth-h' }, [
      el('div', { class: 'sign', style: '--c:' + t.color, 'aria-hidden': 'true' }, [el('span', {}, [t.name])]),
      el('div', { class: 'who2' }, [el('h3', { id: 'b-name' }, [t.name]), el('div', { class: 'ttl' }, [t.title + ' ・ ' + t.styleLabel + ' ・ ' + t.styleDesc])]),
      el('button', { class: 'x', 'aria-label': '窓口を閉じる', onclick: closeBooth }, ['×'])]));
    bo.appendChild(pane);
    pane.appendChild(el('p', { class: 'say', style: '--c:' + t.color }, [t.catchcopy]));
    function showTip(rec, paid) {
      pane.textContent = '';
      pane.appendChild(el('p', { class: 'say', style: '--c:' + t.color }, [paid ? 'まいど。' + (rec.comment ? '' : '') : 'さっき教えた通りだ。']));
      pane.appendChild(slip(rec));
      pane.appendChild(el('p', { class: 'note' }, ['この予想は、出走表と勝率の予測をもとにしたものです。当たるとは限りません。馬券は「馬券」の画面で買います。']));
    }
    if (t.bought) {
      req('tipsters/buy', { tipster: t.id, inst: state.inst }).then(function (r) { if (r.j && r.j.ok) showTip(r.j.tip, false); else pane.appendChild(el('p', { class: 'err' }, [(r.j && r.j.error) || '見直せませんでした'])); });
    } else {
      var ok = el('button', { class: 'btn primary', onclick: pay }, [fmtG(t.fee) + ' を払って聞く']);
      if (!state.me) ok.disabled = true;
      pane.appendChild(el('div', { class: 'pay' }, [
        el('div', {}, [el('div', { style: 'font-size:12px;color:var(--mute)' }, [race ? race.race + ' の予想' : '予想']), el('div', { class: 'amt' }, [fmtG(t.fee)]),
          el('div', { class: 'bal' }, [state.me ? 'いまの残高 ' + fmtG(state.me.balance || 0) : 'ログインすると聞けます'])]), ok]));
      pane.appendChild(el('p', { class: 'note' }, ['料金はレースごとに必要です。同じレースで同じ勝負師に聞き直すぶんは無料です。']));
    }
    function pay() {
      if (state.busy) return; state.busy = true; ok.disabled = true;
      req('tipsters/buy', { tipster: t.id, inst: state.inst }).then(function (r) {
        state.busy = false; var j = r.j || {};
        if (j.ok) { if (state.me && j.balance != null) state.me.balance = j.balance; renderWho(); showTip(j.tip, j.paid); refresh(); }
        else { ok.disabled = false; pane.appendChild(el('p', { class: 'err' }, [j.error || '聞けませんでした'])); }
      });
    }
    sc.hidden = false; (bo.querySelector('.btn') || bo.querySelector('.x')).focus();
  }
  function closeBooth() { $('#scrim').hidden = true; state.open = null; }
  function renderHist() {
    var box = $('#hist'); box.textContent = '';
    var h = state.hist;
    if (!state.me) { box.appendChild(el('p', { class: 'empty' }, ['ログインすると、聞いた予想の履歴が見られます。'])); return; }
    if (!h || !h.items.length) { box.appendChild(el('p', { class: 'empty' }, ['まだ聞いた予想はありません。'])); return; }
    box.appendChild(el('div', { class: 'sum' }, [h.items.length + '件 ・ 使った料金 ' + fmtG(h.spent || 0) + (h.judged ? ' ・ 結果が出た予想のうち買い目が当たったのは ' + (h.hit || 0) + '/' + h.judged : '')]));
    h.items.forEach(function (m) {
      var res = !m.judged ? el('span', { class: 'res wait' }, ['結果待ち']) : m.betHit ? el('span', { class: 'res ok' }, ['的中']) : el('span', { class: 'res ng' }, ['ハズレ']);
      var row = el('div', { class: 'hrow', style: '--c:' + (m.color || '#d8b45a'), tabindex: '0', role: 'button', onclick: function () { openRec(m); }, onkeydown: function (e) { if (e.key === 'Enter') openRec(m); } },
        [el('div', { class: 'l1' }, [el('b', {}, [m.tipsterName]), el('span', {}, [m.race + (m.venue ? '(' + m.venue + ')' : '')]), res]),
          el('div', { class: 'sum' }, [(m.picks || []).map(function (p) { return p.mark + p.number; }).join(' ') + ' ・ ' + fmtG(m.fee)])]);
      box.appendChild(row);
    });
  }
  function openRec(m) {
    var sc = $('#scrim'), bo = $('#booth'); bo.textContent = ''; bo.style.setProperty('--c', m.color || '#d8b45a');
    bo.appendChild(el('div', { class: 'booth-h' }, [el('div', { class: 'sign', style: '--c:' + (m.color || '#d8b45a'), 'aria-hidden': 'true' }, [el('span', {}, [m.tipsterName])]),
      el('div', { class: 'who2' }, [el('h3', { id: 'b-name' }, [m.tipsterName]), el('div', { class: 'ttl' }, [m.style])]),
      el('button', { class: 'x', 'aria-label': '閉じる', onclick: closeBooth }, ['×'])]));
    bo.appendChild(el('div', { class: 'pane' }, [slip(m)]));
    sc.hidden = false; bo.querySelector('.x').focus();
  }

  function setTab(t) {
    state.tab = t;
    $('#t-row').setAttribute('aria-selected', t === 'row'); $('#t-hist').setAttribute('aria-selected', t === 'hist');
    $('#row').hidden = t !== 'row'; $('#hist').hidden = t !== 'hist';
    if (t === 'hist') loadHist();
  }
  $('#t-row').onclick = function () { setTab('row'); };
  $('#t-hist').onclick = function () { setTab('hist'); };
  $('#scrim').addEventListener('click', function (e) { if (e.target === this) closeBooth(); });
  document.addEventListener('keydown', function (e) { if (e.key === 'Escape' && !$('#scrim').hidden) closeBooth(); });

  whoami().then(function () { renderWho(); return refresh(); });
  setInterval(function () { if ($('#scrim').hidden && state.tab === 'row' && !document.hidden) refresh(); }, 15000);
})();
