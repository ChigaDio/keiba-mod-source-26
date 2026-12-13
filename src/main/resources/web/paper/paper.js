// ターフスポーツ: 誰でも読める記事ページ(ログイン不要)。記事は /v/api/paper、ライバルは /v/api/rivals、ランキングは /v/api/ranks。
(function () {
  var KIND = { preview: '出走前', result: '結果', rival: 'ライバル', sale: 'セリ', market: '売買', news: 'ニュース', pickup: 'ピックアップ' };
  // 記事の種類ごとの見出し札(tag)。知らない tag は札を出さない。
  var TAG = {
    sale: { lineup: '出品馬が決定', hammer: '落札速報', end: 'セール終了' },
    market: { listed: '売り出し', bought: '成約' },
    pickup: { horse: 'この馬に注目', owner: '馬主に注目', farm: '牧場に注目' },
    news: { daily: '本日のまとめ', weekly: '今週のまとめ' },
    rival: { 'new': 'ライバル成立', rematch: '再戦' },
    result: { g1: 'G1', upset: '波乱', streak: '連勝', debut: '初陣', photo: '写真判定', dominant: '圧勝', flop: '人気落ち' },
    preview: { favorite: '本命', duel: '一騎打ち', open: '混戦', rival: '因縁の対決' }
  };
  var BOARD = [
    { type: 'owner', label: '馬主' },
    { type: 'farm', label: '生産牧場' },
    { type: 'horse', label: '競走馬' },
    { type: 'sire', label: 'サイアー' },
    { type: 'foal', label: '幼駒' }
  ];
  var top = document.getElementById('top'), feed = document.getElementById('feed'), side = document.getElementById('side'),
    reader = document.getElementById('reader'), boardEl = document.getElementById('board');
  var kind = '', items = [], last = 0, lastFocus = null, canMore = true;
  var bs = { type: 'horse', period: 'daily', offset: 0, age: '', sex: 'colt' }, bdata = null, bseq = 0;

  function esc(s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]; }); }
  function api(path) { var h = {}; try { var t = localStorage.getItem('keiba.v.token'); if (t) h['X-Session'] = t; } catch (e) { /* 保存できない環境 */ } return fetch('/v/api/' + path, { headers: h }).then(function (r) { if (!r.ok) throw new Error(r.status); return r.json(); }); }
  function list(j) { return (j && (j.items || j.articles)) || []; }
  function p2(n) { return (n < 10 ? '0' : '') + n; }
  function ago(ms) {
    var s = Math.max(0, (Date.now() - ms) / 1000);
    if (s < 60) return 'たった今'; if (s < 3600) return Math.floor(s / 60) + '分前';
    if (s < 86400) return Math.floor(s / 3600) + '時間前'; return Math.floor(s / 86400) + '日前';
  }
  function stamp(ms) { var d = new Date(ms); return (d.getMonth() + 1) + '月' + d.getDate() + '日 ' + p2(d.getHours()) + ':' + p2(d.getMinutes()); }
  function hue(id) { var h = 7; id = String(id); for (var i = 0; i < id.length; i++) h = (h * 31 + id.charCodeAt(i)) >>> 0; return h % 360; }
  function silk(id) { var h = hue(id); return 'background:linear-gradient(180deg,hsl(' + h + ' 55% 38%) 0 50%,hsl(' + ((h + 150) % 360) + ' 60% 58%) 50% 100%)'; }
  function tagLabel(a) { var t = TAG[a.kind]; return t && a.tag && t[a.tag] ? t[a.tag] : ''; }

  // ------------------------------------------------------------------ 題字の日付
  (function () {
    var d = new Date(), w = '日月火水木金土'.charAt(d.getDay()), h = d.getHours();
    var ed = h < 5 ? '深夜版' : h < 11 ? '朝版' : h < 16 ? '昼版' : h < 20 ? '夕版' : '夜版';
    document.getElementById('issueDate').textContent = d.getFullYear() + '年' + (d.getMonth() + 1) + '月' + d.getDate() + '日(' + w + ') ' + ed;
  })();
  function touch() { var s = document.getElementById('stamp'); if (s) s.textContent = '更新 ' + p2(new Date().getHours()) + ':' + p2(new Date().getMinutes()); }

  // ------------------------------------------------------------------ 記事
  function kick(a, big) {
    var tl = tagLabel(a);
    return '<span class="kick' + (big ? ' big' : '') + '" data-kind="' + esc(a.kind) + '">' + esc(KIND[a.kind] || '記事') + '</span>' +
      (tl ? '<span class="subtag">' + esc(tl) + '</span>' : '');
  }
  function meta(a) {
    var place = a.race ? a.race + (a.venue ? '(' + a.venue + ')' : '') : (a.venue || '');
    return '<span class="meta">' + (place ? '<span>' + esc(place) + '</span>' : '') + '<time>' + esc(ago(a.ms)) + '</time></span>';
  }
  function mark(a) {
    var h = a.horses && a.horses[0];
    return h ? '<span class="silk" style="' + silk(h) + '" aria-hidden="true"></span>' : '';
  }

  function render() {
    if (!items.length) {
      top.innerHTML = '';
      feed.innerHTML = '<div class="empty-box"><p class="empty-t">まだ記事がありません</p><p>レースが始まると、出走前の予想と結果が。セールや売買が動くと、その速報がここに載ります。</p></div>';
      return;
    }
    var head = items[0], rest = items.slice(1);
    top.innerHTML =
      '<button class="story" data-id="' + head.id + '">' +
      '<span class="story-k">' + kick(head, true) + meta(head) + '</span>' +
      '<h2>' + esc(head.headline) + '</h2>' +
      '<p class="story-lead">' + esc(head.lead) + '</p>' +
      '<span class="readmore">記事を読む</span></button>';
    feed.innerHTML = '<div class="cols">' + rest.map(function (a) {
      return '<button class="item" data-kind="' + esc(a.kind) + '" data-id="' + a.id + '">' +
        '<span class="item-k">' + mark(a) + kick(a) + '</span>' +
        '<h3>' + esc(a.headline) + '</h3><p>' + esc(a.lead) + '</p>' + meta(a) + '</button>';
    }).join('') + '</div>' +
      (canMore ? '<button class="more" id="more">もっと読む</button>' : '<p class="end">これより古い記事は残っていません</p>');
    var m = document.getElementById('more');
    if (m) m.onclick = loadMore;
  }

  function load() {
    return api('paper?limit=21' + (kind ? '&kind=' + kind : '')).then(function (j) {
      items = list(j); last = j.last || 0; canMore = items.length >= 21; render(); touch();
    }).catch(function () {
      top.innerHTML = '';
      feed.innerHTML = '<div class="empty-box err"><p class="empty-t">記事を読み込めませんでした</p><p>通信が途切れたようです。少し待って、ページを開き直してください。</p><button class="more" id="retry">もう一度読み込む</button></div>';
      var r = document.getElementById('retry'); if (r) r.onclick = function () { load(); };
    });
  }
  function loadMore() {
    if (!items.length) return;
    var before = items[items.length - 1].id;
    api('paper?limit=20&before=' + before + (kind ? '&kind=' + kind : '')).then(function (j) {
      var more = list(j);
      if (more.length < 20) canMore = false;
      items = items.concat(more); render();
    }).catch(function () { var b = document.getElementById('more'); if (b) b.textContent = '読み込めませんでした。もう一度押してください'; });
  }

  // ------------------------------------------------------------------ 記事リーダー
  function open(a, from) {
    lastFocus = from || document.activeElement;
    var body = (a.body || []).map(function (p) {
      var box = /^【/.test(p) || /^[◎○▲△☆]/.test(p);
      return '<p' + (box ? ' class="box"' : '') + '>' + esc(p).replace(/\n/g, '<br>') + '</p>';
    }).join('');
    var names = a.horseNames || [];
    var hs = (a.horses || []).map(function (id, i) {
      return '<a class="hchip" href="../app/#/horse/' + encodeURIComponent(id) + '"><span class="silk" style="' + silk(id) + '"></span>' + esc(names[i] || '関連馬' + (i + 1)) + '</a><a class="hchip hhist" title="競馬ヒストリー" href="../history/#/h/' + encodeURIComponent(id) + '">史</a>';
    }).join('');
    var place = a.race ? esc(a.race) + (a.venue ? '(' + esc(a.venue) + ')' : '') : '';
    var race = a.inst ? '<a class="racelink" href="../app/#/race/' + encodeURIComponent(a.inst) + '">レースのページを開く</a>' : '';
    reader.innerHTML = '<article class="sheet" role="dialog" aria-modal="true" aria-label="' + esc(a.headline) + '">' +
      '<div class="sheet-bar"><span class="sheet-k">' + kick(a, true) + '<time>' + esc(stamp(a.ms)) + '</time></span><button class="close" id="close">閉じる</button></div>' +
      '<h2>' + esc(a.headline) + '</h2><p class="lede">' + esc(a.lead) + '</p>' +
      '<div class="text">' + body + '</div>' +
      (hs ? '<div class="rel"><span class="rel-t">関連馬</span>' + hs + '</div>' : '') +
      (place || race ? '<p class="foot">' + (place ? '<span>' + place + '</span>' : '') + race + '</p>' : '') + '</article>';
    reader.hidden = false; document.body.style.overflow = 'hidden'; reader.scrollTop = 0;
    var c = document.getElementById('close'); c.focus(); c.onclick = closeReader;
  }
  function closeReader() { reader.hidden = true; document.body.style.overflow = ''; if (lastFocus && lastFocus.focus) lastFocus.focus(); }
  reader.addEventListener('click', function (e) { if (e.target === reader) closeReader(); });
  document.addEventListener('keydown', function (e) {
    if (reader.hidden) return;
    if (e.key === 'Escape') { closeReader(); return; }
    if (e.key === 'Tab') {   // ダイアログの中でだけフォーカスを回す
      var f = reader.querySelectorAll('a[href],button'); if (!f.length) return;
      var first = f[0], lastEl = f[f.length - 1];
      if (e.shiftKey && document.activeElement === first) { e.preventDefault(); lastEl.focus(); }
      else if (!e.shiftKey && document.activeElement === lastEl) { e.preventDefault(); first.focus(); }
    }
  });

  function openById(b) {
    var id = Number(b.getAttribute('data-id'));
    api('paper/' + id).then(function (a) { open(a, b); }).catch(function () { var a = items.filter(function (x) { return x.id === id; })[0]; if (a) open(a, b); });
  }
  top.addEventListener('click', function (e) { var b = e.target.closest('[data-id]'); if (b) openById(b); });
  feed.addEventListener('click', function (e) { var b = e.target.closest('.item[data-id]'); if (b) openById(b); });

  document.getElementById('tabs').addEventListener('click', function (e) {
    var b = e.target.closest('button'); if (!b) return;
    kind = b.getAttribute('data-kind') || '';
    Array.prototype.forEach.call(this.querySelectorAll('button'), function (x) { var on = x === b; x.classList.toggle('on', on); x.setAttribute('aria-pressed', on ? 'true' : 'false'); });
    load();
  });

  // ------------------------------------------------------------------ ランキング(電光掲示板)
  function bquery() {
    var q = 'ranks?type=' + bs.type + '&period=' + bs.period + '&offset=' + bs.offset;
    if (bs.type === 'horse' && bs.age) q += '&age=' + bs.age;
    if (bs.type === 'sire') q += '&sex=' + bs.sex;
    return q;
  }
  function loadBoard(animate) {
    var seq = ++bseq;
    return api(bquery()).then(function (j) { if (seq !== bseq) return; bdata = j; drawBoard(animate); })
      .catch(function () { if (seq !== bseq) return; bdata = { error: true }; drawBoard(false); });
  }
  function chips(items2, cur, attr) {
    return items2.map(function (x) { return '<button class="bchip' + (String(x[0]) === String(cur) ? ' on' : '') + '" ' + attr + '="' + esc(x[0]) + '" aria-pressed="' + (String(x[0]) === String(cur)) + '">' + esc(x[1]) + '</button>'; }).join('');
  }
  function moveCell(r) {
    var m = r.move;
    if (m === 'new' || m === 'NEW' || (r.prev === 0 && m == null)) return '<span class="mv new">NEW</span>';
    var n = typeof m === 'number' ? m : (r.prev ? r.prev - r.rank : 0);
    if (n > 0) return '<span class="mv up" title="' + n + '位上昇">▲' + n + '</span>';
    if (n < 0) return '<span class="mv dn" title="' + (-n) + '位下降">▼' + (-n) + '</span>';
    return '<span class="mv eq" title="変わらず">―</span>';
  }
  function drawBoard(animate) {
    var d = bdata || {}, title = d.title || ((BOARD.filter(function (b) { return b.type === bs.type; })[0] || {}).label + 'ランキング');
    var html = '<div class="bd-frame"><div class="bd-head"><h3>' + esc(title) + '</h3><span class="bd-led" aria-hidden="true"></span></div>';
    html += '<div class="bd-tabs" role="tablist">' + BOARD.map(function (b) { return '<button role="tab" class="btab' + (b.type === bs.type ? ' on' : '') + '" aria-selected="' + (b.type === bs.type) + '" data-type="' + b.type + '">' + b.label + '</button>'; }).join('') + '</div>';
    html += '<div class="bd-sub">';
    if (bs.type === 'horse') {
      var ages = [['', '全年齢']]; for (var a = 2; a <= 9; a++) ages.push([a, a + '歳']);
      html += '<div class="bd-row scroll" aria-label="年齢">' + chips(ages, bs.age, 'data-age') + '</div>';
    }
    if (bs.type === 'sire') html += '<div class="bd-row" aria-label="性別">' + chips([['colt', '牡馬サイアー'], ['filly', '牝馬サイアー']], bs.sex, 'data-sex') + '</div>';
    html += '<div class="bd-row">' + chips([['daily', 'デイリー'], ['weekly', 'ウィーク']], bs.period, 'data-period') + '</div></div>';
    var maxO = d.maxOffset == null ? 0 : d.maxOffset;
    html += '<div class="bd-pager"><button class="pg" data-step="1" aria-label="ひとつ前" ' + (bs.offset >= maxO ? 'disabled' : '') + '>◀</button>' +
      '<span class="pg-label">' + esc(d.label || (bs.offset === 0 ? (bs.period === 'daily' ? '今日' : '今週') : bs.offset + (bs.period === 'daily' ? '日前' : '週前'))) + '</span>' +
      '<button class="pg" data-step="-1" aria-label="ひとつ先" ' + (bs.offset <= 0 ? 'disabled' : '') + '>▶</button></div>';
    if (bs.period === 'daily' && d.days && d.days.length > 1) {
      html += '<div class="bd-days">' + d.days.map(function (l, i) { return '<button class="bday' + (i === bs.offset ? ' on' : '') + '" data-offset="' + i + '" aria-pressed="' + (i === bs.offset) + '">' + esc(l) + '</button>'; }).join('') + '</div>';
    }
    if (d.error) {
      html += '<div class="bd-empty"><b>ランキングを読み込めませんでした</b><p>少し待つと、自動でもう一度読み込みます。</p></div>';
    } else if (!d.rows || !d.rows.length) {
      html += '<div class="bd-empty"><b>この日のランキングはまだありません</b><p>' + (bs.period === 'daily' ? '日付をさかのぼるか、ウィークに切り替えてみてください。' : 'レースや取引が集まると、ここに並びます。') + '</p></div>';
    } else {
      html += '<ol class="bd-list' + (animate ? ' lit' : '') + '">' + d.rows.map(function (r, i) {
        var nm = esc(r.name);
        var link = r.horseId ? '<a href="../app/#/horse/' + encodeURIComponent(r.horseId) + '">' + nm + '</a>' : nm;
        var val = r.valueLabel != null && r.valueLabel !== '' ? r.valueLabel : (typeof r.value === 'number' ? r.value.toLocaleString('ja-JP') : (r.value == null ? '' : r.value));
        return '<li class="bd-r r' + Math.min(r.rank, 4) + '" style="--i:' + i + '"><span class="rk">' + esc(r.rank) + '</span>' + moveCell(r) +
          '<span class="nm"><b>' + link + '</b>' + (r.sub || r.ownerName ? '<small>' + esc(r.sub || r.ownerName) + '</small>' : '') + '</span>' +
          '<span class="vl">' + esc(val) + (d.unit && r.valueLabel == null ? '<i>' + esc(d.unit) + '</i>' : '') + '</span></li>';
      }).join('') + '</ol>';
    }
    html += '</div>';
    boardEl.innerHTML = html;
  }
  boardEl.addEventListener('click', function (e) {
    var b = e.target.closest('button'); if (!b || b.disabled) return;
    var anim = true;
    if (b.hasAttribute('data-type')) { bs.type = b.getAttribute('data-type'); bs.offset = 0; }
    else if (b.hasAttribute('data-age')) { bs.age = b.getAttribute('data-age'); }
    else if (b.hasAttribute('data-sex')) { bs.sex = b.getAttribute('data-sex'); }
    else if (b.hasAttribute('data-period')) { bs.period = b.getAttribute('data-period'); bs.offset = 0; }
    else if (b.hasAttribute('data-step')) { bs.offset = Math.max(0, bs.offset + Number(b.getAttribute('data-step'))); }
    else if (b.hasAttribute('data-offset')) { bs.offset = Number(b.getAttribute('data-offset')); }
    else return;
    var key = ['data-type', 'data-age', 'data-sex', 'data-period', 'data-step', 'data-offset'].filter(function (k) { return b.hasAttribute(k); })[0];
    var val = b.getAttribute(key);
    loadBoard(anim).then(function () {
      var again = boardEl.querySelector('[' + key + '="' + val + '"]'); if (again) again.focus();
    });
  });

  // ------------------------------------------------------------------ ライバル
  function loadSide() {
    api('rivals?limit=8').then(function (j) {
      var l = list(j);
      side.innerHTML = '<h3 class="sec-h">いま注目のライバル</h3>' + (l.length ? l.map(function (r) {
        return '<button class="rv" data-horse="' + esc(r.aId) + '"><b>' + esc(r.title) + '</b><span>' + esc(r.aName) + ' × ' + esc(r.bName) + '</span><small>通算' + r.meets + '度の対戦 ' + r.aWins + '勝' + r.bWins + '敗' + (r.level >= 2 ? ' 因縁' + '★'.repeat(r.level) : '') + '</small></button>';
      }).join('') : '<p class="note">同じ相手と接戦を重ねた2頭が、ここにライバルとして載ります。</p>');
    }).catch(function () { side.innerHTML = '<h3 class="sec-h">いま注目のライバル</h3><p class="note">読み込めませんでした。</p>'; });
  }
  side.addEventListener('click', function (e) {
    var b = e.target.closest('[data-horse]'); if (!b) return;
    api('paper?limit=1&kind=rival&horse=' + encodeURIComponent(b.getAttribute('data-horse'))).then(function (j) { var l = list(j); if (l[0]) open(l[0], b); });
  });

  load(); loadSide(); loadBoard(true);
  var tick = 0;
  setInterval(function () {
    tick++;
    api('paper?limit=1' + (kind ? '&kind=' + kind : '')).then(function (j) {
      if ((j.last || 0) !== last && reader.hidden) { load(); loadSide(); loadBoard(false); }
      else if (tick % 4 === 0 && reader.hidden) loadBoard(false);
    }).catch(function () { if (reader.hidden) { if (!items.length) load(); if (bdata && bdata.error) loadBoard(false); } });
  }, 15000);
})();
