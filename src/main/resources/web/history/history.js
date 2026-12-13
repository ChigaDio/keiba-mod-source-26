(function () {
  'use strict';
  var API = ((window.KEIBA_CONFIG || {}).api || '').replace(/\/+$/, '');
  var view = document.getElementById('view');
  var listState = { q: '', sort: 'g1' }, seq = 0;

  function comma(n) { return Math.round(n).toLocaleString('ja-JP'); }
  function fmtG(v) {
    v = Math.round(v); if (v < 10000) return comma(v) + 'G';
    var oku = Math.floor(v / 1e8), man = Math.floor((v % 1e8) / 1e4), rest = v % 1e4, s = '';
    if (oku) s += comma(oku) + '億'; if (man) s += comma(man) + '万'; if (rest && !oku) s += comma(rest);
    return s + 'G';
  }
  function sx(s) { return s && s.length === 1 ? s + '馬' : s; }
  function two(n) { return (n < 10 ? '0' : '') + n; }
  function ymd(ms) { var d = new Date(ms); return d.getFullYear() + '/' + two(d.getMonth() + 1) + '/' + two(d.getDate()); }
  function el(tag, attrs, kids) {
    var e = document.createElement(tag);
    for (var k in (attrs || {})) { if (k === 'class') e.className = attrs[k]; else if (k.slice(0, 2) === 'on') e.addEventListener(k.slice(2), attrs[k]); else e.setAttribute(k, attrs[k]); }
    (kids || []).forEach(function (c) { if (c != null) e.appendChild(typeof c === 'string' ? document.createTextNode(c) : c); });
    return e;
  }
  function get(path) { return fetch(API + '/v/api/' + path, { credentials: 'same-origin' }).then(function (r) { return r.json().then(function (j) { if (!r.ok) throw new Error(j.error || '読み込めませんでした'); return j; }); }); }
  function show(nodes) { view.textContent = ''; nodes.forEach(function (n) { view.appendChild(n); }); window.scrollTo(0, 0); }

  // ---------- 一覧
  function renderList() {
    var my = ++seq;
    var input = el('input', { type: 'search', placeholder: '馬の名前で探す', value: listState.q, 'aria-label': '馬の名前', autocomplete: 'off' });
    var timer; input.addEventListener('input', function () { clearTimeout(timer); timer = setTimeout(function () { listState.q = input.value.trim(); load(); }, 250); });
    var seg = el('div', { class: 'seg', role: 'group', 'aria-label': '並べ方' });
    [['g1', 'G1の勝利'], ['wins', '勝利数'], ['earn', '獲得賞金'], ['new', '新しい馬']].forEach(function (s) {
      seg.appendChild(el('button', { type: 'button', class: listState.sort === s[0] ? 'on' : '', onclick: function () { listState.sort = s[0]; renderList(); } }, [s[1]]));
    });
    var ul = el('ul', { class: 'ledger' });
    var note = el('p', { class: 'sub' }, ['読み込み中…']);
    show([el('h1', { class: 'lead' }, ['歴代の競走馬たち']), el('p', { class: 'sub' }, ['馬を選ぶと、これまでの歩みを章立ての物語と年表で読めます。']), el('div', { class: 'tools' }, [input, seg]), note, ul]);
    function load() {
      get('history?q=' + encodeURIComponent(listState.q) + '&sort=' + listState.sort).then(function (j) {
        if (my !== seq) return;
        ul.textContent = '';
        note.textContent = j.total ? j.total + '頭' + (j.total > j.items.length ? '(上位' + j.items.length + '頭)' : '') : '';
        if (!j.items.length) ul.appendChild(el('li', { class: 'empty' }, ['まだ該当する馬がいません。レースに出ると、ここに載ります。']));
        j.items.forEach(function (h, i) {
          var chips = [];
          if (h.hof) chips.push(el('span', { class: 'chip hof' }, ['殿堂入り']));
          if (h.g1Wins) chips.push(el('span', { class: 'chip g1' }, ['G1 ' + h.g1Wins + '勝']));
          chips.push(el('span', { class: 'chip' + (h.deceased ? ' gone' : '') }, [h.deceased ? '故馬' : h.retired ? '引退' : '現役']));
          ul.appendChild(el('li', {}, [el('a', { href: '#/h/' + encodeURIComponent(h.id) }, [
            el('span', { class: 'no' }, [String(i + 1)]),
            el('span', { class: 'nm' }, [h.name]),
            el('span', { class: 'meta' }, [sx(h.sex) + (h.owner ? ' ・ ' + h.owner : '') + (h.title ? ' ・ 「' + h.title + '」' : '') + ' '].concat(chips)),
            el('span', { class: 'rec' }, [h.runs + '戦' + h.wins + '勝', el('small', {}, [fmtG(h.earnings)])])])]));
        });
      }).catch(function (e) { note.textContent = e.message; });
    }
    load();
  }

  // ---------- 馬ごと
  function rankChart(races) {
    var n = races.length; if (n < 2) return null;
    var W = 800, H = 96, pad = 10, ns = 'http://www.w3.org/2000/svg';
    var svg = document.createElementNS(ns, 'svg'); svg.setAttribute('viewBox', '0 0 ' + W + ' ' + H); svg.setAttribute('class', 'rank-chart'); svg.setAttribute('role', 'img'); svg.setAttribute('aria-label', '着順の推移');
    var maxR = Math.max.apply(null, races.map(function (r) { return Math.min(r.rank, 12); }));
    function X(i) { return pad + i * (W - 2 * pad) / (n - 1); } function Y(r) { return pad + (Math.min(r, maxR) - 1) / Math.max(1, maxR - 1) * (H - 2 * pad); }
    var pts = races.map(function (r, i) { return X(i) + ',' + Y(r.rank); }).join(' ');
    var line = document.createElementNS(ns, 'polyline'); line.setAttribute('points', pts); line.setAttribute('fill', 'none'); line.setAttribute('stroke', '#5f7869'); line.setAttribute('stroke-width', '1.5'); svg.appendChild(line);
    races.forEach(function (r, i) {
      var c = document.createElementNS(ns, 'circle'); c.setAttribute('cx', X(i)); c.setAttribute('cy', Y(r.rank)); c.setAttribute('r', r.rank === 1 ? 5 : 3);
      c.setAttribute('fill', r.rank === 1 ? (r.grade === 'G1' ? '#e0574f' : '#d6b25e') : '#93a89a');
      var t = document.createElementNS(ns, 'title'); t.textContent = r.race + ' ' + r.rank + '着'; c.appendChild(t); svg.appendChild(c);
    });
    return svg;
  }
  function pedCells(p) {
    // 14マス: 父・母(1代前)、その父母4、さらに8。表の行に合わせて並べる
    var g = el('div', { class: 'ped' });
    function cell(name, col, row, span, cls, label) { var d = el('div', { class: cls || '', style: 'grid-column:' + col + ';grid-row:' + row + '/span ' + span }, [el('em', {}, [label || '']), name || '不明']); g.appendChild(d); }
    cell(p[0], 1, 1, 4, 's', '父'); cell(p[1], 1, 5, 4, 'm', '母');
    cell(p[2], 2, 1, 2, 's', '父父'); cell(p[3], 2, 3, 2, 'm', '父母'); cell(p[4], 2, 5, 2, 's', '母父'); cell(p[5], 2, 7, 2, 'm', '母母');
    for (var i = 0; i < 8; i++) cell(p[6 + i], 3, i + 1, 1, i % 2 ? 'm' : 's', '');
    return g;
  }
  function renderHorse(id) {
    var my = ++seq;
    show([el('p', { class: 'empty' }, ['読み込み中…'])]);
    get('history/' + encodeURIComponent(id)).then(function (h) {
      if (my !== seq) return;
      document.title = h.name + ' - 競馬ヒストリー';
      var chips = [h.sex];
      var status = h.deceased ? '故馬' : h.retired ? '引退' : '現役';
      var rc = h.record;
      var nodes = [];
      nodes.push(el('p', { class: 'back' }, [el('a', { href: '#/' }, ['← 歴代の競走馬たち'])]));
      var who = [sx(h.sex) + ' ・ ' + status + ' ・ ' + h.age.toFixed(1) + '歳'];
      if (h.owner) who.push('馬主 ' + h.owner); if (h.breeder) who.push('生産 ' + h.breeder); if (h.sire) who.push('父 ' + h.sire + (h.dam ? ' / 母 ' + h.dam : '')); if (h.coat) who.push(h.coat);
      var hero = el('section', { class: 'hero' }, [
        el('div', {}, [h.catch ? el('p', { class: 'catch' }, [h.catch]) : null, el('h1', {}, [h.name]),
          el('div', { class: 'who' }, [who.join(' ・ ')]),
          el('div', { class: 'who' }, [].concat(h.hof ? [el('span', { class: 'chip hof' }, ['殿堂入り'])] : [], rc.g1Wins ? [el('span', { class: 'chip g1' }, ['G1 ' + rc.g1Wins + '勝'])] : [], (h.titles || []).map(function (t) { return el('span', { class: 'chip' }, ['「' + t + '」']); }))) ]),
        el('div', { class: 'plate' }, [el('div', { class: 'big' }, [rc.runs + '戦' + rc.wins + '勝', el('small', {}, ['2着' + rc.seconds + ' 3着' + rc.thirds])]),
          el('dl', {}, [el('dt', {}, ['獲得賞金']), el('dd', {}, [fmtG(rc.earnings)]), el('dt', {}, ['G1']), el('dd', {}, [rc.g1Wins + '勝']), el('dt', {}, ['連勝中']), el('dd', {}, [rc.streak > 0 ? rc.streak + '連勝' : '-']), el('dt', {}, ['応援']), el('dd', {}, [comma(h.cheers || 0)])])])]);
      nodes.push(hero);
      var P = { story: [], log: [], blood: [] };
      // 紹介文(文のまとまりごとに段落)
      var intro = el('div', { class: 'intro' });
      var s = h.sentences || [], i = 0;
      while (i < s.length) { var take = i === 0 ? 2 : 3; intro.appendChild(el('p', { style: 'margin-bottom:.9em' }, [s.slice(i, i + take).join('')])); i += take; }
      nodes.push(intro);
      // 年表
      P.log.push(el('div', { class: 'sec' }, [el('h2', {}, ['年表'])]));
      var tl = el('ol', { class: 'tl' });
      (h.timeline || []).forEach(function (e) {
        tl.appendChild(el('li', { class: e.kind }, [el('div', { class: 'd' }, [ymd(e.ms)]), el('div', { class: 't' }, [e.title]), el('div', { class: 'x' }, [e.text])]));
      });
      P.log.push(tl);
      // 戦績
      var races = (h.races || []).slice().reverse();   // 新しい順
      P.log.push(el('div', { class: 'sec' }, [el('h2', {}, ['戦績']), el('small', {}, [h.shown ? '直近' + h.shown + '走' : ''])]));
      var filter = 'all', box = el('div', { class: 'races' });
      var seg = el('div', { class: 'seg filters', role: 'group', 'aria-label': '絞り込み' });
      function draw() {
        box.textContent = '';
        races.filter(function (r) { return filter === 'all' || (filter === 'win' && r.rank === 1) || (filter === 'grade' && /^G[123]$/.test(r.grade)); }).forEach(function (r) {
          var cls = 'race' + (r.rank === 1 ? ' w' : '') + (r.grade === 'G1' && r.rank === 1 ? ' g1' : '');
          var nums = [['人気', r.pop ? r.pop + '番' : '-'], ['オッズ', r.odds ? r.odds + '倍' : '-'], ['頭数', r.field + '頭'], ['タイム', r.time ? r.time + '秒' : '-'], ['上がり', r.last3f ? r.last3f + '秒' : '-'], ['着差', r.margin ? r.margin + '秒' : '-'], ['脚質', r.style || '-']];
          box.appendChild(el('article', { class: cls }, [
            el('div', { class: 'rk' }, [String(r.rank), el('small', {}, ['着'])]),
            el('div', {}, [el('div', { class: 'tt' }, [r.race, el('span', { class: 'gr ' + r.grade }, [r.gradeLabel || r.grade])]),
              el('div', { class: 'dt' }, [ymd(r.ms) + ' ・ ' + r.venue + ' ・ ' + r.surface + r.distance + 'm ・ ' + r.age.toFixed(1) + '歳'])]),
            el('div', { class: 'nums', style: 'grid-column:2' }, nums.map(function (n) { return el('span', {}, [n[0], el('b', {}, [n[1]])]); })),
            r.remark ? el('div', { class: 'rm' }, [r.remark]) : null]));
        });
        if (!box.children.length) box.appendChild(el('div', { class: 'empty' }, ['該当するレースはありません']));
      }
      [['all', 'すべて'], ['win', '勝利のみ'], ['grade', '重賞のみ']].forEach(function (f) {
        seg.appendChild(el('button', { type: 'button', class: f[0] === 'all' ? 'on' : '', onclick: function (ev) { filter = f[0]; Array.prototype.forEach.call(seg.children, function (b) { b.className = ''; }); ev.currentTarget.className = 'on'; draw(); } }, [f[1]]));
      });
      var chart = rankChart(h.races || []);
      if (chart) P.log.push(chart);
      if (!races.length) P.log.push(el('p', { class: 'empty' }, ['記録に残っているレースはまだありません。レースに出ると、ここに1走ごとの記録とひとことが並びます。']));
      else { P.log.push(seg); P.log.push(box); draw(); }
      // ライバル
      if ((h.rivals || []).length) {
        P.blood.push(el('div', { class: 'sec' }, [el('h2', {}, ['ライバル'])]));
        P.blood.push(el('div', { class: 'rivals' }, h.rivals.map(function (r) {
          return el('div', { class: 'rival' }, [el('div', { class: 't' }, ['「' + r.title + '」']), el('div', { class: 'n' }, [el('a', { href: '#/h/' + encodeURIComponent(r.otherId) }, [r.otherName])]),
            el('div', { class: 'x' }, [r.meets + '度の対決 ・ ' + r.myWins + '勝' + r.otherWins + '敗' + (r.estRace ? ' ・ 成立 ' + r.estRace : '')])]);
        })));
      }
      // 血統
      if ((h.pedigree || []).some(function (p) { return p; })) { P.blood.push(el('div', { class: 'sec' }, [el('h2', {}, ['血統'])])); P.blood.push(pedCells(h.pedigree)); }
      // 物語(章立て)
      (h.story || []).forEach(function (c) {
        var facts = (c.facts || []).map(function (f) { return el('span', { class: 'fact' }, [f.k + ' ', el('b', {}, [f.v])]); });
        P.story.push(el('article', { class: 'ch k-' + c.kind, id: c.id }, [
          el('div', { class: 'no', 'aria-hidden': 'true' }, [String(c.no)]),
          el('div', { class: 'card' }, [
            el('p', { class: 'kick' }, ['第' + c.no + '章 ・ ' + c.age + ' ・ ' + ymd(c.ms)]),
            el('h3', {}, [c.title])]
            .concat((c.body || []).map(function (t) { return el('p', { class: 'tx' }, [t]); }), facts.length ? [el('div', { class: 'facts' }, facts)] : [])
            .concat(c.race ? [el('p', { class: 'at' }, ['舞台 ' + c.race])] : []))]));
      });
      if (!P.story.length) P.story.push(el('p', { class: 'empty' }, ['まだ物語は始まっていません。レースに出ると、ここに章が増えていきます。']));
      var tabDefs = [['story', '物語', P.story], ['log', '年表と戦績', P.log], ['blood', 'ライバルと血統', P.blood]].filter(function (t) { return t[2].length; });
      var tabBar = el('div', { class: 'tabs', role: 'tablist', 'aria-label': '表示' }), body = el('div', { class: 'pane' });
      function openTab(k) {
        Array.prototype.forEach.call(tabBar.children, function (b) { var on = b.getAttribute('data-k') === k; b.setAttribute('aria-selected', on ? 'true' : 'false'); b.className = on ? 'on' : ''; });
        body.textContent = ''; tabDefs.forEach(function (t) { if (t[0] === k) t[2].forEach(function (n) { body.appendChild(n); }); });
      }
      tabDefs.forEach(function (t) { tabBar.appendChild(el('button', { type: 'button', role: 'tab', 'data-k': t[0], onclick: function () { openTab(t[0]); } }, [t[1]])); });
      nodes.push(tabBar); nodes.push(body); openTab('story');
      nodes.push(el('div', { class: 'links2' }, [el('a', { href: '../app/#/horse/' + encodeURIComponent(h.id) }, ['視聴者ページの馬のページ']), el('a', { href: '../paper/' }, ['ターフスポーツの記事'])]));
      show(nodes);
    }).catch(function (e) { show([el('p', { class: 'back' }, [el('a', { href: '#/' }, ['← 歴代の競走馬たち'])]), el('p', { class: 'empty' }, [e.message])]); });
  }

  function route() {
    document.title = '競馬ヒストリー';
    var m = /^#\/h\/([^/?]+)/.exec(location.hash || '');
    if (m) renderHorse(decodeURIComponent(m[1])); else renderList();
  }
  window.addEventListener('hashchange', route);
  route();
})();
