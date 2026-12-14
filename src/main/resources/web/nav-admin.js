'use strict';
// 管理Webの左メニュー: 似たタブをグループにまとめ、アイコンをつけて、検索で絞り込める。
// ここに書かれるタブのキーは app.js の TABS と同じ(テストで一致を確かめる)。
const NAVG = [
  ['概要', 'home', ['dashboard', 'kpi', 'rankings', 'paper', 'docs']],
  ['レース', 'flag', ['races', 'auto', 'racectl', 'raceresults', 'coverage', 'venues']],
  ['馬', 'horse', ['horses', 'stallions', 'cpu', 'dummies', 'titles', 'crowns', 'skills']],
  ['ユーザー', 'user', ['userinfo', 'players', 'owners', 'farms']],
  ['お金・市場', 'coin', ['salevenues', 'trademon', 'exchange', 'bank', 'casino', 'stocks', 'tipsters', 'black']],
  ['バベル・街', 'tower', ['babel', 'jobs', 'wild', 'gang', 'concierge', 'world']],
  ['運営', 'gear', ['ops', 'tradeset', 'broadcast', 'guard', 'backup', 'settings']],
];
const NAVIC = {
  dashboard: 'home', kpi: 'chart', rankings: 'podium', paper: 'newspaper', docs: 'book',
  races: 'flag', auto: 'swap', racectl: 'tv', raceresults: 'trophy', coverage: 'target', venues: 'stable',
  horses: 'horse', stallions: 'dna', cpu: 'rival', dummies: 'palette', titles: 'medal', crowns: 'crown', skills: 'sparkle',
  userinfo: 'search', players: 'user', owners: 'building', farms: 'farm',
  salevenues: 'gavel', trademon: 'market', exchange: 'swap', bank: 'coin', casino: 'dice', stocks: 'chart', tipsters: 'crystal', black: 'mask',
  babel: 'tower', jobs: 'briefcase', wild: 'pin', gang: 'scroll', concierge: 'bell', world: 'calendar',
  ops: 'clock', tradeset: 'tag', broadcast: 'megaphone', guard: 'lock', backup: 'list', settings: 'gear',
};
const navIc = (n, cls) => { const i = document.createElement('i'); i.className = 'ic' + (cls ? ' ' + cls : ''); i.setAttribute('data-n', n); i.setAttribute('aria-hidden', 'true'); return i; };
const navOpen = (() => {
  let set = null;
  const load = () => { if (set) return set; set = new Set(); try { for (const k of JSON.parse(localStorage.getItem('keiba.admin.nav') || '[]')) set.add(k); } catch (e) { /* 保存できない環境では毎回ひらき直し */ } return set; };
  return { has: k => load().has(k), toggle: k => { const s = load(); if (s.has(k)) s.delete(k); else s.add(k); try { localStorage.setItem('keiba.admin.nav', JSON.stringify([...s])); } catch (e) { /* ignore */ } } };
})();
let navFilter = '';

/** 左メニューを描き直す。tab=いまのタブ、labels={key:名前}、go=開く関数。 */
function drawNav(tab, labels, go) {
  const side = document.getElementById('side');
  if (!side) return;
  const keepScroll = side.scrollTop;
  const q = navFilter.trim().toLowerCase();
  const box = document.createElement('div'); box.className = 'nv';
  const inp = document.createElement('input');
  inp.type = 'search'; inp.className = 'nv-q'; inp.placeholder = 'メニューを探す'; inp.value = navFilter; inp.setAttribute('aria-label', 'メニューを探す');
  inp.addEventListener('input', () => { navFilter = inp.value; drawNav(tab, labels, go); const n = document.querySelector('#side .nv-q'); if (n) { n.focus(); n.setSelectionRange(n.value.length, n.value.length); } });
  box.append(inp);
  let shown = 0;
  for (const [gname, gic, keys] of NAVG) {
    const hit = keys.filter(k => labels[k] && (!q || labels[k].toLowerCase().includes(q) || gname.toLowerCase().includes(q) || k.includes(q)));
    if (!hit.length) continue;
    const here = keys.includes(tab);
    const open = q ? true : (here || navOpen.has(gname));
    const g = document.createElement('section'); g.className = 'nv-g' + (open ? ' open' : '') + (here ? ' here' : '');
    const head = document.createElement('button'); head.type = 'button'; head.className = 'nv-h'; head.setAttribute('aria-expanded', open ? 'true' : 'false');
    const nm = document.createElement('span'); nm.textContent = gname;
    const ct = document.createElement('small'); ct.textContent = hit.length;
    const ch = document.createElement('i'); ch.className = 'nv-chev'; ch.setAttribute('aria-hidden', 'true');
    head.append(navIc(gic, 'nv-gi'), nm, ct, ch);
    head.addEventListener('click', () => { if (q) return; navOpen.toggle(gname); drawNav(tab, labels, go); });
    g.append(head);
    if (open) {
      const ul = document.createElement('div'); ul.className = 'nv-l';
      for (const k of hit) {
        const b = document.createElement('button'); b.type = 'button'; b.className = 'nv-i' + (k === tab ? ' on' : '');
        if (k === tab) b.setAttribute('aria-current', 'page');
        const t = document.createElement('span'); t.textContent = labels[k];
        b.append(navIc(NAVIC[k] || 'list'), t);
        b.addEventListener('click', () => { document.body.classList.remove('nv-show'); go(k); });
        ul.append(b); shown++;
      }
      g.append(ul);
    }
    box.append(g);
  }
  if (q && !shown) { const e = document.createElement('p'); e.className = 'hint nv-none'; e.textContent = '見つかりません'; box.append(e); }
  side.replaceChildren(box);
  side.scrollTop = keepScroll;
}
