(() => {
'use strict';
const $ = (s, r = document) => r.querySelector(s);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
// 金額は実際の競馬のように「1億2,345万」と読みやすく(1万未満はそのまま)。単位の「G」は呼び出し側で付ける
const G = n => { n = Math.round(Number(n || 0)); const neg = n < 0; n = Math.abs(n); const L = v => v.toLocaleString('ja-JP'); let s;
  if (n < 10000) s = L(n); else { const oku = Math.floor(n / 1e8), man = Math.floor((n % 1e8) / 1e4), rest = n % 1e4; s = (oku ? L(oku) + '億' : '') + (man ? L(man) + '万' : '') + (rest && !oku ? L(rest) : ''); }
  return (neg ? '-' : '') + s; };
const app = $('#app');
let ME = null, loginInfo = '';
let timer = null, refreshAt = 0;
const betState = { inst: '', type: 'WIN', picks: [], amount: 100 };
const raceIdx = {};
let farmMsg = null, farmCat = '', stableFilter = 'active', resultScope = 'mine', breedMare = '', marketTab = 'buy', marketCat = '', lotSel = '', fastMs = 0, bidAmt = 0;

const ICON = {
  book: 'M5 4h11a3 3 0 0 1 3 3v13H8a3 3 0 0 1-3-3zM5 17a3 3 0 0 1 3-3h11',
  home: 'M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z',
  stable: 'M3 20V9l9-5 9 5v11M8 20v-6h8v6M3 9h18',
  breed: 'M12 20s-7-4.5-7-10a4 4 0 0 1 7-2.5A4 4 0 0 1 19 10c0 5.500-7 10-7 10z',
  farm: 'M4 20h16M6 20V10l6-5 6 5v10M10 20v-5h4v5',
  shop: 'M5 8h14l-1 12H6zM9 8a3 3 0 0 1 6 0',
  race: 'M5 21V4M5 5h13l-3 4 3 4H5',
  bet: 'M4 7h16v10H4zM4 11h16M9 7v10',
  result: 'M6 4h12v4a6 6 0 0 1-12 0zM12 14v4M8 20h8',
  sale: 'M4 20h16M7 20V9l5-5 5 5v11M10 13h4',
  market: 'M3 9l2-5h14l2 5M3 9v11h18V9M3 9h18M9 20v-6h6v6',
  black: 'M5 4c1 3 2 4 4 5M19 4c-1 3-2 4-4 5M12 21c-4 0-7-3-7-7 0-3 2-5 4-5h6c2 0 4 2 4 5 0 4-3 7-7 7zM9 14h.01M15 14h.01M10 17c1 1 3 1 4 0',
  set: 'M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM19 12l2-1-1-3-2 .5-1.5-1.5.5-2-3-1-1 2h-2l-1-2-3 1 .5 2L5.5 8.5 3.5 8l-1 3 2 1v2l-2 1 1 3 2-.5 1.5 1.5-.5 2 3 1 1-2h2l1 2 3-1-.5-2 1.5-1.5 2 .5 1-3-2-1z'
};
const NAV_BLACK = ['black', '闇市', 'black'];
const NAV = [['home', 'ホーム', 'home'], ['stable', '厩舎', 'stable'], ['races', '出走', 'race'], ['bet', '馬券', 'bet'], ['breeding', '種付け', 'breed'], ['sales', 'セール', 'sale'], ['market', '売買', 'market'], ['farms', '生産', 'farm'], ['farm', '牧場', 'farm'], ['exchange', '換金所', 'shop'], ['stocks', '株', 'market'], ['tipsters', '勝負師', 'bet'], ['company', '上場', 'farm'], ['shop', 'ショップ', 'shop'], ['livery', '勝負服', 'result'], ['results', '結果', 'result'], ['settings', '設定', 'set'], ['paper', 'ターフスポーツ', 'book'], ['docs', 'マイページドキュメント', 'book']];
const BK_SHAPE = { PASSPORT: 'M6 3h12v18H6zM9 8h6M9 12h6', FEED: 'M12 6c-4-3-9 0-7 6 1 4 4 8 7 6 3 2 6-2 7-6 2-6-3-9-7-6zM12 6V3', COAT: 'M9 3h6v3l3 4v9a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2v-9l3-4z', SEX: 'M12 5a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM12 13v8M9 18h6', AGE: 'M7 3h10M7 21h10M8 3c0 5 8 5 8 9s-8 4-8 9M16 3c0 5-8 5-8 9', BREED: 'M12 20C4 14 3 9 6 6c2-2 5-1 6 1 1-2 4-3 6-1 3 3 2 8-6 14z', BOOST: 'M12 3l7 9h-4v9H9v-9H5z', TUNE: 'M9 3h6v5l4 10a3 3 0 0 1-3 3H8a3 3 0 0 1-3-3l4-10z', SABOTAGE: 'M12 3c5 0 8 4 8 8 0 3-2 4-3 5v3H7v-3c-1-1-3-2-3-5 0-4 3-8 8-8zM9 11h.01M15 11h.01', WARD: 'M12 3l8 3v6c0 5-4 8-8 9-4-1-8-4-8-9V6z' };
// 説明の行(「効果: ……」)を、ラベルと本文に分けて読みやすく並べる
const bkLines = it => (it.lines && it.lines.length ? it.lines : String(it.text || '').split('\n')).map(l => { const k = l.indexOf(':'); return k > 0 && k < 8 ? `<div class="bk-line"><b class="${l.startsWith('注意') ? 'warn' : ''}">${esc(l.slice(0, k))}</b><span>${esc(l.slice(k + 1).trim())}</span></div>` : `<div class="bk-line"><span>${esc(l)}</span></div>`; }).join('');
const bkIcon = it => { const c = '#' + ('000000' + (it.color || 0x9e9e9e).toString(16)).slice(-6); return `<span class="bk-ic" style="--c:${c}" title="${esc(it.name)}"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"><path d="${BK_SHAPE[it.kind] || BK_SHAPE.TUNE}"/></svg><i>${esc(it.glyph || '')}</i></span>`; };
const svg = k => `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="${ICON[k]}"/></svg>`;

// ---------------------------------------------------------------- util
function toast(msg, bad) { const t = $('#toast'); t.textContent = msg; t.className = 'show' + (bad ? ' bad' : ''); clearTimeout(toast.t); toast.t = setTimeout(() => t.className = '', 3200); }
async function api(path, body) {
  const o = body === undefined ? {} : { method: 'POST', headers: { 'Content-Type': 'application/json', 'X-Requested-With': 'keiba' }, body: JSON.stringify(body) };
  const r = await fetch('/my/api/' + path, o);
  let j = {}; try { j = await r.json(); } catch (e) { }
  if (r.status === 401 && j.login) { ME = null; showLogin(); throw new Error('login'); }
  if (!r.ok && !j.error) j.error = '通信に失敗しました(' + r.status + ')';
  return j;
}
function cdText(m) { return m >= 60 && m % 60 === 0 ? (m / 60) + '時間' : m + '分'; }
function ms(v) { v = Math.max(0, Math.round(v / 1000)); const h = Math.floor(v / 3600), m = Math.floor(v % 3600 / 60), s = v % 60; return h ? `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}` : `${m}:${String(s).padStart(2, '0')}`; }
function cd(remainMs) { return `<span class="cd num" data-end="${Date.now() + remainMs}">${ms(remainMs)}</span>`; }
function when(t) { const d = new Date(t); const p = n => String(n).padStart(2, '0'); const today = new Date().toDateString() === d.toDateString(); return (today ? '' : `${d.getMonth() + 1}/${d.getDate()} `) + `${p(d.getHours())}:${p(d.getMinutes())}`; }
function hue(id) { let h = 7; for (const c of id) h = (h * 31 + c.charCodeAt(0)) >>> 0; return h % 360; }
function silk(id) { const h = hue(id); return `background:linear-gradient(180deg,hsl(${h} 55% 38%) 0 50%,hsl(${(h + 150) % 360} 60% 58%) 50% 100%)`; }
const gradeChip = (g, l) => `<span class="chip ${esc(g)}">${esc(l || g)}</span>`;
const STAT = ['スピード', 'スタミナ', 'パワー', '賢さ', '柔軟'];
const gateOf = (n, total) => { if (total <= 8) return n; const base = Math.floor(total / 8), rem = total % 8; let idx = 0; for (let g = 1; g <= 8; g++) { const c = base + (g > 8 - rem ? 1 : 0); if (n <= idx + c) return g; idx += c; } return 8; };
function meter(label, v, kind) { const cls = kind === 'rev' ? (v >= 70 ? 'bad' : v >= 45 ? 'warn' : '') : (v <= 30 ? 'bad' : v <= 60 ? 'warn' : ''); return `<div class="meter-row"><span>${label}</span><div class="meter ${cls}"><i style="width:${Math.max(0, Math.min(100, v))}%"></i></div><b class="num">${v}</b></div>`; }

function lifeLine(h, labels) {
  const L = Math.max(h.lifespan, 12), pct = y => Math.min(100, y / L * 100);
  const seg = (a, b, c) => `<div class="seg ${c}" style="width:${pct(b) - pct(a)}%"></div>`;
  const now = Math.min(h.age, L);
  let s = `<div class="life" title="${h.age.toFixed(1)}歳 / 寿命 ${h.lifespan}歳"><div class="bar">${seg(0, 2, 's-young')}${seg(2, 10, 's-race')}${seg(10, 22, 's-stud')}${seg(22, L, 's-end')}<span class="now" style="left:calc(${pct(now)}% - 1px)"></span></div>`;
  if (labels) s += `<div class="lab"><span style="left:${pct(2)}%">デビュー</span><span style="left:${pct(10)}%">競走〜9歳</span><span style="left:${pct(22)}%">繁殖〜21歳</span><span class="rt" style="left:100%">寿命${h.lifespan}</span></div>`;
  return s + '</div>';
}

function radar(h) {
  const max = Math.max(400, Math.ceil(Math.max(...h.limit, ...h.stats) / 100) * 100), C = 150, R = 96;
  const pt = (i, v) => { const a = -Math.PI / 2 + i * 2 * Math.PI / 5, r = R * Math.min(1, v / max); return [C + r * Math.cos(a), C + r * Math.sin(a)]; };
  const poly = arr => arr.map((v, i) => pt(i, v).join(',')).join(' ');
  let g = '';
  for (let k = 1; k <= 4; k++) g += `<polygon points="${[0, 1, 2, 3, 4].map(i => pt(i, max * k / 4).join(',')).join(' ')}" fill="none" stroke="#D9DFD7"/>`;
  for (let i = 0; i < 5; i++) { const [x, y] = pt(i, max); g += `<line x1="${C}" y1="${C}" x2="${x}" y2="${y}" stroke="#D9DFD7"/>`; }
  let lab = '';
  for (let i = 0; i < 5; i++) { const a = -Math.PI / 2 + i * 2 * Math.PI / 5, x = C + (R + 22) * Math.cos(a), y = C + (R + 20) * Math.sin(a); lab += `<text x="${x}" y="${y}" text-anchor="middle" font-size="12" fill="#4A5750">${STAT[i]}</text><text x="${x}" y="${y + 14}" text-anchor="middle" font-size="13" font-weight="700" fill="#18211C" font-family="serif">${h.stats[i]}</text>`; }
  return `<svg class="radar" viewBox="0 0 300 300" role="img" aria-label="能力レーダー">${g}<polygon points="${poly(h.limit)}" fill="rgba(179,139,46,.12)" stroke="#B38B2E" stroke-dasharray="4 3"/><polygon points="${poly(h.stats)}" fill="rgba(44,107,83,.35)" stroke="#2c6b53" stroke-width="2"/>${lab}</svg>`;
}

// ---------------------------------------------------------------- shell
// 管理人からの全体通知(バナー)。閉じたものは、この端末に覚えておく
const BC_KIND = { info: 'お知らせ', event: 'イベント', warn: '注意', maint: 'メンテナンス' };
function bcSeen() { try { return JSON.parse(localStorage.getItem('keiba.bc.seen') || '[]'); } catch (e) { return []; } }
function bcBanner() {
  const seen = bcSeen();
  return (ME.announce || []).filter(a => !seen.includes(a.id)).map(a => `<div class="bcast ${esc(a.kind)}" role="status"><span class="bk">${esc(BC_KIND[a.kind] || 'お知らせ')}</span><div class="bt">${a.title ? `<b>${esc(a.title)}</b> ` : ''}${esc(a.text).replace(/\n/g, '<br>')}</div><button class="x" data-bc="${a.id}" aria-label="閉じる">×</button></div>`).join('');
}
document.addEventListener('click', e => {
  const b = e.target.closest && e.target.closest('[data-bc]');
  if (!b) return;
  try { const s = bcSeen(); s.push(+b.dataset.bc); localStorage.setItem('keiba.bc.seen', JSON.stringify(s.slice(-100))); } catch (x) { }
  b.closest('.bcast').remove();
});
function shell(route, title, body) {
  const nav = (ME && ME.blackEver ? NAV.slice(0, 13).concat([NAV_BLACK], NAV.slice(13)) : NAV).map(([r, l, ic]) => `<a class="nav ${route === r ? 'on' : ''}" href="#/${r}">${svg(ic)}<span>${l.replace('マイページドキュメント', 'マイページ<br>ドキュメント')}</span></a>`).join('');
  app.innerHTML = `<div class="shell"><aside class="rail"><div class="brand"><b>マイ厩舎</b><span>競馬MOD</span></div>${nav}<div class="who"><b>${esc(ME.name)}</b>Minecraft ID</div></aside>
  <main class="main">${bcBanner()}<div class="topbar"><h2>${title}</h2><div class="purse" title="所持金"><b class="num">${G(ME.balance)}</b><span>G</span></div></div>${body}</main></div>`;
}
function showLogin(msg) {
  clearInterval(timer);
  app.innerHTML = `<div class="login"><div class="art"><svg class="track" viewBox="0 0 400 300" preserveAspectRatio="xMidYMid slice" aria-hidden="true"><g fill="none" stroke="#2c6b53" stroke-width="1.4">${[0, 1, 2, 3, 4, 5, 6].map(i => `<ellipse cx="260" cy="180" rx="${80 + i * 26}" ry="${46 + i * 15}"/>`).join('')}</g></svg>
    <h1>あなたの厩舎へ、<br>どこからでも。</h1><p>育成・出走・馬券まで、ゲームに入らなくてもここで進められます。</p></div>
    <div class="form"><form id="lf" autocomplete="on"><h2>ログイン</h2>
    <label>ID(Minecraftのユーザー名)<input id="lname" type="text" name="username" autocomplete="username" required maxlength="32"></label>
    <label>パスワード<input id="lpass" type="password" name="password" autocomplete="current-password" required></label>
    <div class="err" id="lerr">${esc(msg || '')}</div><button class="btn pri" id="lbtn">ログイン</button>
    <div class="help">パスワードは、はじめてゲームに入ったときにチャットへ表示されます。忘れたときはゲーム内で <code>/keiba web password</code> を実行すると新しく発行されます。</div></form></div></div>`;
  $('#lf').onsubmit = async e => {
    e.preventDefault(); $('#lbtn').disabled = true;
    try { const j = await api('login', { name: $('#lname').value, password: $('#lpass').value }); if (j.ok) { await boot(); return; } $('#lerr').textContent = j.error + (j.retryAfterMs ? `(あと${Math.ceil(j.retryAfterMs / 60000)}分)` : ''); }
    catch (x) { }
    $('#lbtn').disabled = false;
  };
}

// ---------------------------------------------------------------- views
async function vHome() {
  const [hs, sc, bt, nt] = await Promise.all([api('horses'), api('schedule'), api('betting'), api('notices')]);
  const horses = hs.items || [], live = horses.filter(h => !h.deceased);
  const care = [];
  for (const h of live) {
    if (h.injuredMs > 0) care.push([h, `怪我の療養中(あと${ms(h.injuredMs)})`, 'bad']);
    else if (!h.retired && h.fatigue >= 60) care.push([h, `疲労が溜まっています(${h.fatigue})`, 'warn']);
    else if (!h.retired && h.raceAge >= 9) care.push([h, `${h.raceAge}歳。競走は9歳までです`, 'warn']);
    else if (h.age >= 20 && h.age < 22) care.push([h, '繁殖・種付けは21歳までです', 'warn']);
    else if (h.lifespan - h.age < 2) care.push([h, `寿命が近づいています(${h.lifespan}歳)`, 'warn']);
  }
  const entered = [...(sc.registration || []), ...(sc.auto || [])].flatMap(r => (r.horses || []).filter(x => x.entered).map(x => ({ r, x })));
  const bl = (bt.items || []).slice(0, 4);
  shell('home', `${esc(ME.name)}の厩舎`, `
  <div class="grid g3">
    <div class="panel"><div class="small muted">所属馬</div><div style="font-family:var(--serif);font-size:30px;font-weight:800" class="num">${live.length}<small style="font-size:14px;font-weight:400"> / ${ME.maxHorses}頭</small></div><div class="small muted">現役 ${ME.racing} ・ 引退 ${ME.retired}</div></div>
    <div class="panel"><div class="small muted">通算</div><div style="font-family:var(--serif);font-size:30px;font-weight:800" class="num">${live.concat(horses.filter(h => h.deceased)).reduce((a, h) => a + h.wins, 0)}<small style="font-size:14px;font-weight:400"> 勝</small></div><div class="small muted">獲得賞金 ${G(horses.reduce((a, h) => a + h.earnings, 0))}G</div></div>
    <div class="panel"><div class="small muted">いま馬券を買えるレース</div><div style="font-family:var(--serif);font-size:30px;font-weight:800" class="num">${(bt.items || []).length}<small style="font-size:14px;font-weight:400"> 件</small></div><div class="small muted"><a href="#/bet">馬券売り場へ</a></div></div>
  </div>
  <div class="grid g2" style="margin-top:16px">
    <div><div class="panel"><h3>発売中のレース</h3>${bl.length ? bl.map(r => `<div class="row sb" style="padding:7px 0;border-top:1px dashed var(--line)"><div>${gradeChip(r.grade, r.gradeLabel)} <a href="#/bet/${esc(r.instance)}"><b>${esc(r.race)}</b></a><div class="small muted">${esc(r.venue)} ・ ${esc(r.conditions)}</div></div><div class="small">${esc(r.state)} 残り${cd(r.remainingMs)}</div></div>`).join('') : '<div class="empty"><b>発売中のレースはありません</b>次のレースの出走表ができるとここに出ます。</div>'}</div>
    <div class="panel"><h3>出走登録中</h3>${entered.length ? entered.map(({ r, x }) => `<div class="row sb" style="padding:6px 0;border-top:1px dashed var(--line)"><div><b>${esc(x.name)}</b> <span class="small muted">→ ${esc(r.race)}</span></div><div class="small">${r.auto ? '結果まで ' : '受付残り '}${cd(r.remainingMs)}</div></div>`).join('') : '<div class="empty"><b>登録中の馬はいません</b><a href="#/races">出走できるレースを見る</a></div>'}</div></div>
    <div><div class="panel"><h3>気にかけたい馬</h3>${care.length ? care.slice(0, 8).map(([h, t, k]) => `<div class="row sb" style="padding:6px 0;border-top:1px dashed var(--line)"><a href="#/horse/${esc(h.id)}"><b>${esc(h.name)}</b></a><span class="chip ${k}">${esc(t)}</span></div>`).join('') : '<div class="empty"><b>みんな元気です</b></div>'}</div>
    <div class="panel"><h3>お知らせ</h3>${noticeList((nt.items || []).slice(0, 6))}</div></div>
  </div>`);
}
function noticeList(items) {
  if (!items.length) return '<div class="empty"><b>お知らせはまだありません</b>レースの結果などがここに届きます。</div>';
  return items.map(n => `<div class="notice ${esc(n.kind)}"><time>${when(n.ms)}</time><span>${esc(n.text)}</span></div>`).join('');
}

function horseCard(h) {
  const tags = [h.deceased ? '<span class="chip dead">故馬</span>' : h.retired ? '<span class="chip">引退</span>' : '', h.hallOfFame ? '<span class="chip G1">殿堂</span>' : '', h.injuredMs > 0 ? '<span class="chip bad">怪我</span>' : '', h.pregnant ? '<span class="chip ok">妊娠中</span>' : '', h.registered ? `<span class="chip warn">登録中</span>` : ''].join(' ');
  return `<a class="horse ${h.deceased ? 'dead' : ''}" href="#/horse/${esc(h.id)}"><span class="silk" style="${silk(h.id)}"></span><div class="in">
  <h3>${esc(h.name)} ${tags}</h3><div class="sub">${esc(h.sexLabel)}${h.age.toFixed(1)}歳 ・ ${esc(h.coat)} ・ ${esc(h.temper)} ・ ${esc(h.growth)} ・ ${esc(h.styleLabel)}</div>
  <div class="stats">${h.stats.map((v, i) => `<div>${STAT[i]}<b class="num">${v}</b></div>`).join('')}</div>${lifeLine(h, false)}
  <div class="row sb small" style="margin-top:6px"><span>${h.wins}勝 / ${h.runs}戦 ${h.g1Wins ? ` ・ G1 ${h.g1Wins}勝` : ''}</span><span class="num" style="color:var(--gold);font-weight:700">${G(h.earnings)}G</span></div>${h.canDebut ? `<div style="margin-top:8px"><button class="btn sm" data-act="debut" data-id="${esc(h.id)}" data-n="${esc(h.name)}">競走馬(2歳)にする</button></div>` : ''}</div></a>`;
}
async function vStable() {
  const hs = (await api('horses')).items || [];
  const f = { active: h => !h.retired && !h.deceased, retired: h => h.retired && !h.deceased, dead: h => h.deceased, all: () => true }[stableFilter];
  const list = hs.filter(f), c = k => hs.filter({ active: h => !h.retired && !h.deceased, retired: h => h.retired && !h.deceased, dead: h => h.deceased, all: () => true }[k]).length;
  shell('stable', '厩舎', `<div class="tabs">${[['active', '現役'], ['retired', '引退(繁殖・種牡馬)'], ['dead', '故馬'], ['all', 'すべて']].map(([k, l]) => `<button class="${stableFilter === k ? 'on' : ''}" data-act="filter" data-v="${k}">${l} ${c(k)}</button>`).join('')}</div>
  ${list.length ? `<div class="grid g-auto">${list.map(horseCard).join('')}</div>` : '<div class="panel empty"><b>この区分の馬はいません</b>ゲーム内で <code>/keiba starter</code> から幼駒を迎えられます。</div>'}`);
}

async function vHorse(id) {
  const [h, sh] = await Promise.all([api('horses/' + encodeURIComponent(id)), api('shop')]);
  if (h.error) { shell('stable', '厩舎', `<div class="panel empty"><b>馬が見つかりません</b><a href="#/stable">厩舎に戻る</a></div>`); return; }
  const can = h.can, stock = (sh.items || []).filter(i => i.stock > 0);
  const K = [['SPEED', 'スピード訓練', 0], ['STAMINA', 'スタミナ訓練', 1], ['POWER', 'パワー訓練', 2], ['WIT', '賢さ訓練', 3], ['FLEX', '柔軟訓練', 4], ['REST', '放牧(休養)', -1]];
  const tbtn = ([k, l, i]) => { const why = can[k]; return `<button class="btn" ${why ? 'disabled' : ''} data-act="train" data-id="${esc(h.id)}" data-k="${k}">${l}<small>${why ? esc(why) : (i >= 0 ? `${STAT[i]} ${h.stats[i]} / ${h.limit[i]}` : '疲労を回復・やる気UP')}</small></button>`; };
  const gone = h.deceased;
  shell('stable', '厩舎', `
  <p class="small"><a href="#/stable">← 厩舎に戻る</a> ・ <a href="/history/#/h/${encodeURIComponent(h.id)}" target="_blank" rel="noopener">📜 競馬ヒストリーを見る</a></p>
  <div class="panel"><div class="hd"><span class="silkbig" style="${silk(h.id)}"></span><div style="flex:1;min-width:230px">
    <h2>${esc(h.name)}${h.nickname ? ` <small class="muted" style="font-size:15px">「${esc(h.nickname)}」</small>` : ''}</h2>
    <div class="row" style="margin:6px 0">${h.deceased ? '<span class="chip dead">故馬</span>' : ''}<span class="chip">${esc(h.stage)}</span>${h.hallOfFame ? '<span class="chip G1">殿堂入り</span>' : ''}${h.injuredMs > 0 ? `<span class="chip bad">怪我 あと${ms(h.injuredMs)}</span>` : ''}${h.registered ? `<span class="chip warn">${esc(h.registered)}に登録中</span>` : ''}${h.buff ? `<span class="chip ok">${esc(h.buff)}</span>` : ''}${h.titles.map(t => `<span class="chip G1">${esc(t)}</span>`).join('')}</div>
    <div class="small muted">${esc(h.sexLabel)} ・ ${h.age.toFixed(1)}歳 ・ ${esc(h.coat)} ・ 気性 ${esc(h.temper)} ・ 成長 ${esc(h.growth)}${h.growthNote ? `(${esc(h.growthNote)})` : ''} ・ 脚質 ${esc(h.styleLabel)}${h.sire ? ` ・ 父 ${esc(h.sire)} 母 ${esc(h.dam)}` : ''}</div>
    ${lifeLine(h, true)}<div style="height:12px"></div></div>
    <div style="text-align:right"><div class="small muted">戦績</div><div style="font-family:var(--serif);font-size:24px;font-weight:800" class="num">${h.wins}-${h.seconds}-${h.thirds}-${h.runs - h.wins - h.seconds - h.thirds}</div><div class="num" style="color:var(--gold);font-weight:700">${G(h.earnings)}G</div></div></div></div>
  <div class="grid g2" style="margin-top:16px"><div class="panel"><h3>能力 <small>実線=現在 / 斜線=いま伸ばせる上限</small></h3>${radar(h)}
    ${h.stats.map((v, i) => `<div class="statbar"><span>${STAT[i]}</span><div class="track"><div class="lim" style="width:${Math.min(100, h.limit[i] / 1200 * 100 * 1.6)}%"></div><div class="cur" style="width:${Math.min(100, v / 1200 * 100 * 1.6)}%"></div></div><span class="v num">${v}<small> / ${h.limit[i]}${h.natural ? ` (才能${h.natural[i]}+訓練${Math.max(0, v - h.natural[i])})` : ''}</small></span></div>`).join('')}
    <div class="small muted" style="margin-top:6px">上限は、馬の素質・成長段階・牧場施設で決まります。</div></div>
  <div><div class="panel"><h3>コンディション</h3>${meter('疲労', h.fatigue, 'rev')}${meter('健康', h.health)}${meter('満腹', h.fullness)}<div class="row small" style="margin-top:6px"><span>やる気</span><b>${esc(h.moodLabel)}</b></div></div>
  <div class="panel"><h3>適性</h3><div class="apt">${[['芝', h.apt.turf], ['ダート', h.apt.dirt], ['短距離', h.apt.sprint], ['マイル', h.apt.mile], ['中距離', h.apt.middle]].map(([l, v]) => `<div>${l}<b class="${v}">${v}</b></div>`).join('')}</div>
  <div class="apt" style="margin-top:6px">${[['長距離', h.apt.long], ['逃げ', h.apt.nige], ['先行', h.apt.senko], ['差し', h.apt.sashi], ['追込', h.apt.oikomi]].map(([l, v]) => `<div>${l}<b class="${v}">${v}</b></div>`).join('')}</div></div></div></div>
  ${gone ? `<div class="panel empty"><b>${esc(h.name)}は天寿をまっとうしました</b>これまでの成績は記録に残ります。</div>` : `
  <div class="panel"><h3>訓練・放牧</h3><div class="actions">${K.map(tbtn).join('')}</div>
    <div class="small muted" style="margin-top:8px">訓練は${cdText(can.cooldownSettings.trainMin)}、放牧は${cdText(can.cooldownSettings.restMin)}、エサは${cdText(can.cooldownSettings.feedMin)}に1回(1頭ごと)</div>
    <div class="row" style="margin-top:12px"><button class="btn" data-act="vet" data-id="${esc(h.id)}" ${can.VET ? 'disabled' : ''}>獣医に診てもらう(${G(can.VET_FEE)}G)</button><span class="small muted">${can.VET ? esc(can.VET) : '健康と疲労が回復。怪我の療養が早まります'}</span></div></div>
  <div class="panel"><h3>エサ <small>ショップで買ったエサを与えます</small></h3>
    ${stock.length ? `<div class="row">${stock.map(i => `<button class="btn" ${can.FEED ? 'disabled' : ''} data-act="feed" data-id="${esc(h.id)}" data-f="${esc(i.id)}">${esc(i.label)} ×${i.stock}</button>`).join('')}</div>${can.FEED ? `<div class="small muted" style="margin-top:6px">${esc(can.FEED)}</div>` : ''}` : '<div class="small muted">エサの在庫がありません。<a href="#/shop">ショップで買う</a></div>'}</div>
  ${(h.rivals || []).length ? `<div class="panel" style="margin-top:16px"><h3>ライバル <small>同じレースで実力も着順も近かった相手</small></h3>${h.rivals.map(r => `<div class="entry-row" style="align-items:flex-start"><div style="flex:1"><b>${esc(r.otherName)}</b> <small class="muted">${esc(r.otherOwner)}</small><div class="small" style="color:var(--green,#1d6b4a)">「${esc(r.title)}」</div></div><div class="small num" style="text-align:right">通算${r.meets}度の対戦<br>${r.myWins}勝${r.otherWins}敗</div></div>`).join('')}</div>` : ''}
  <div class="grid g2" style="margin-top:16px"><div class="panel"><h3>スキル <small>SP ${h.skillPoints}</small></h3>${h.skills.length ? h.skills.map(s => `<div class="skill"><span class="nm ${esc(s.rarity)}">${esc(s.name)}</span><span class="ds">${esc(s.desc)}</span></div>`).join('') : '<div class="small muted">まだスキルを覚えていません</div>'}
    <details style="margin-top:10px"><summary>覚えられるスキル(${h.learnable.length})</summary>${h.learnable.slice(0, 40).map(s => `<div class="skill"><span class="nm ${esc(s.rarity)}">${esc(s.name)}</span><span class="ds">${esc(s.desc)}${s.hint ? ' ・ ヒントで割引' : ''}</span><button class="btn sm" data-act="skill" data-id="${esc(h.id)}" data-s="${esc(s.id)}" ${h.skillPoints < s.cost ? 'disabled' : ''}>${s.cost}SP</button></div>`).join('')}</details></div>
  <div class="panel"><h3>血統・因子</h3><dl class="kv"><dt>父</dt><dd>${esc(h.sire || '—')}</dd><dt>母</dt><dd>${esc(h.dam || '—')}</dd><dt>近親度</dt><dd>${(h.inbreedF * 100).toFixed(1)}%</dd>${h.bloodNote ? `<dt>血統メモ</dt><dd>${esc(h.bloodNote)}</dd>` : ''}${h.studCount ? `<dt>種付け</dt><dd>${h.studCount}回 ・ 産駒 ${h.offspringWins}勝(G1 ${h.offspringG1})</dd>` : ''}</dl>
    ${h.factors.length ? `<div class="row" style="margin-top:8px">${h.factors.map(f => `<span class="chip warn">${esc(f.label)}</span>`).join('')}</div>` : ''}
    <div class="row" style="margin-top:14px"><button class="btn" data-act="rename" data-id="${esc(h.id)}" data-n="${esc(h.name)}">改名${h.renameFree ? '(無料)' : `(${G(h.renameFee)}G)`}</button>${h.canDebut ? `<button class="btn" data-act="debut" data-id="${esc(h.id)}" data-n="${esc(h.name)}">競走馬(2歳)にする</button>` : ''}${h.canRetire ? `<button class="btn" data-act="retire" data-id="${esc(h.id)}" data-n="${esc(h.name)}">引退させる</button>` : ''}</div></div></div>`}`);
}


async function vBreeding() {
  const b = await api('breeding' + (breedMare ? '?mare=' + encodeURIComponent(breedMare) : ''));
  const sel = b.mares.find(m => m.id === b.selected);
  const sireCard = x => {
    const p = x.potential || {};
    const nick = x.nick >= 0.5 ? '<span class="chip ok">ニックス良</span>' : x.nick <= -0.3 ? '<span class="chip bad">相性悪い</span>' : '';
    return `<div class="panel sire"><div class="row sb"><b style="font-family:var(--serif);font-size:18px">${esc(x.name)}</b><span class="price num">${x.fee ? G(x.fee) + 'G' : '無料'}</span></div>
      <div class="small muted">${esc(x.owner)} ・ ${esc(x.lineage)} ・ 気性 ${esc(x.temper)} ・ 成長 ${esc(x.growth)} ・ 産駒 ${x.offspringWins}勝</div>
      ${x.note ? `<div class="small" style="margin:4px 0">${esc(x.note)}</div>` : ''}
      ${x.skills.length ? `<div class="small muted">スキル: ${x.skills.slice(0, 4).map(esc).join('、')}</div>` : ''}
      ${sel ? `<div class="row small" style="margin-top:6px;gap:10px"><span>受胎率 <b class="num">${x.conception}%</b></span><span>近親度 <b class="num">${x.inbreed}%</b></span>${x.miracle ? '<span class="chip G1">奇跡の血量</span>' : ''}${x.outbreed ? '<span class="chip ok">アウトブリード</span>' : ''}${x.rivalBlood > 0 ? '<span class="chip ok" title="ライバルの血筋がつながっているため、受胎率と配合の運が上がります">ライバルの血筋</span>' : ''}${nick}</div>
      <div class="small muted">${esc(x.pairSummary || '')}</div>
      <div class="row" style="margin-top:8px"><button class="btn pri" data-act="breed" data-sire="${esc(x.id)}" data-t="${x.template ? 1 : 0}" ${x.blocked ? 'disabled' : ''}>${esc(sel.name)}と種付け</button>${x.blocked ? `<span class="small muted">${esc(x.blocked)}</span>` : ''}</div>` : ''}</div>`;
  };
  shell('breeding', '種付け', `
  <div class="panel"><h3>繁殖牝馬 <small>引退した牝馬が対象です。妊娠は約${Math.round(b.pregnancyHours * 10) / 10}時間で出産します</small></h3>
  ${b.mares.length ? `<div class="tabs">${b.mares.map(m => `<button class="${m.id === b.selected ? 'on' : ''}" data-act="selmare" data-id="${esc(m.id)}">${esc(m.name)}${m.pregnant ? '(妊娠中)' : ''}</button>`).join('')}</div>
  ${sel ? `<div class="small muted">${sel.age}歳 ・ 産駒 ${sel.foals}頭${sel.pregnant ? ` ・ 妊娠中(父 ${esc(sel.sire)})出産まで ${cd(sel.dueMs)}` : sel.restMs > 0 ? ` ・ 休養中 あと ${cd(sel.restMs)}` : ' ・ 種付けできます'}</div>` : ''}`
  : '<div class="empty"><b>引退した牝馬がいません</b>厩舎で牝馬を引退させると、ここで種付けできます。</div>'}</div>
  <div class="grid g2" style="margin-top:16px">${b.sires.map(sireCard).join('') || '<div class="panel empty"><b>種牡馬がいません</b></div>'}</div>
  <div class="panel" style="margin-top:16px"><h3>あなたの種牡馬 <small>公開すると、他のプレイヤーが種付け料を払って使えます(料金はあなたに入ります)</small></h3>
  ${b.mine.length ? b.mine.map(m => `<div class="entry-row"><b>${esc(m.name)}</b><span class="small muted">評価 ${m.rating} ・ 種付け${m.count}回 ・ 産駒${m.offspringWins}勝</span><span class="why"></span>
    <input type="number" min="0" max="1000000000000" step="10000" value="${m.fee || m.suggested}" style="width:150px" aria-label="種付け料" id="sf-${esc(m.id)}" data-role="advice" data-kind="stud" data-horse="${esc(m.id)}">G
    <span class="small adv" style="flex-basis:100%"><b>適正 ${G(m.fair)}G</b> ・ ${esc(m.advice.comment)}${m.advice.breakdown ? `<span class="muted">(能力${m.advice.breakdown.ability}・戦績${m.advice.breakdown.race}・血統${m.advice.breakdown.pedigree}・きょうだい${m.advice.breakdown.siblings}・産駒${m.advice.breakdown.offspring})</span>` : ''}</span>
    <button class="btn sm ${m.available ? '' : 'pri'}" data-act="studset" data-id="${esc(m.id)}" data-a="1">${m.available ? '料金を変更' : '公開する'}</button>${m.available ? `<button class="btn sm" data-act="studset" data-id="${esc(m.id)}" data-a="0">公開をやめる</button>` : ''}</div>`).join('')
  : '<div class="small muted">引退した牡馬がいません。引退した牡馬は種牡馬になります。</div>'}</div>`);
}

const ACT_COLOR = { STABLE: '#8A9A8F', FEED: '#D68A1F', PADDOCK: '#2C6B53', PASTURE: '#6FA86B', TRAIN: '#C4313B' };
function dayBar(tl, hour) {
  const seg = tl.map(b => `<i title="${esc(b.label)} ${Math.floor(b.from)}時〜${Math.floor(b.to)}時" style="width:${(b.to - b.from) / 24 * 100}%;background:${ACT_COLOR[b.act] || '#999'}"></i>`).join('');
  return `<div class="daybar">${seg}<u style="left:${hour / 24 * 100}%"></u></div>`;
}
function ranchPanel(r) {
  const lv = r.levels || [];
  const lvTable = `<details style="margin-top:12px"><summary class="small muted">レベルごとの牧場を見る</summary><div class="lvs">${lv.map(x => `<div class="lvc ${r.has && r.level === x.level ? 'cur' : ''}"><b>Lv${x.level} ${esc(x.name)}</b><div class="small muted">${x.cost > 0 ? G(x.cost) + 'G' : '無料'}</div><ul>${x.features.map(f => `<li>${esc(f)}</li>`).join('')}</ul></div>`).join('')}</div></details>`;
  if (!r.has) return `<div class="panel ranch"><h3>あなたの牧場 <small>まだありません</small></h3>
    <p style="margin:6px 0 12px">牧場を建てると、家・厩舎・放牧場ができ、馬たちがそこで暮らします。牧場は<b>ひとり1つ</b>で、あとから引っ越しもできます。</p>
    <button class="btn pri" data-act="rbuild">牧場を建てる(無料)</button> <span class="small muted">場所は自動で決まります。建てたあと、ゲーム内で /keiba ranch home で行けます</span>${lvTable}</div>`;
  const pos = r.y == null ? '場所を決めています…' : `${esc(r.dim.replace('minecraft:', ''))} X ${r.x} / Y ${r.y} / Z ${r.z}`;
  const nxt = r.next ? `<div class="small" style="margin-top:6px">次のレベル: <b>Lv${r.next.level} ${esc(r.next.name)}</b> — ${r.next.features.map(esc).join(' / ')}</div>` : '';
  const busy = r.pending ? `<div class="chip warn" style="margin:8px 0">${esc(r.stateLabel)}: ゲームのサーバーが工事します(オンラインの間に進みます)</div>` : '';
  return `<div class="panel ranch"><div class="row sb"><h3>あなたの牧場 <small>Lv${r.level} ${esc(r.levelName)}</small></h3><span class="chip ${r.pending ? 'warn' : 'ok'}">${esc(r.stateLabel)}</span></div>
    <div class="pips">${Array.from({ length: r.maxLevel }, (_, i) => `<i class="${i < r.level ? 'on' : ''}"></i>`).join('')}</div>
    <div class="small">${esc(pos)} ・ 敷地 ${esc(r.size)} ・ 厩舎 ${r.stalls}頭分 ・ 放牧場 ${r.paddocks}か所</div>
    <ul class="feat">${r.features.map(f => `<li>${esc(f)}</li>`).join('')}</ul>${nxt}${busy}${r.message ? `<div class="small" style="color:var(--bad)">前回の工事: ${esc(r.message)}</div>` : ''}
    <div class="row" style="gap:8px;margin-top:10px;flex-wrap:wrap">
      ${r.upgradeCost < 0 ? '<span class="chip ok">最高レベル</span>' : `<button class="btn ${r.canUpgrade ? 'pri' : ''}" data-act="rupgrade" ${r.canUpgrade ? '' : 'disabled'}>Lv${r.level + 1}へ改築 ${G(r.upgradeCost)}G</button>`}
      <button class="btn" data-act="rmove" ${r.canMove ? '' : 'disabled'}>引っ越し ${G(r.moveFee)}G</button>
      ${r.moveLeftMs > 0 ? `<span class="small muted">引っ越しはあと ${esc(r.moveLeftText)}</span>` : ''}
    </div>${lvTable}</div>`;
}
function ranchLife(r) {
  if (!r.has || !r.horses) return '';
  if (!r.horses.length) return `<div class="panel"><h3>馬たちの1日</h3><div class="small muted">牧場にいる馬がいません</div></div>`;
  return `<div class="panel"><h3>馬たちの1日 <small>いまは牧場の時計で ${esc(r.hourText)}</small></h3>
    <div class="legend">${Object.entries({ STABLE: '厩舎', FEED: 'ごはん', PADDOCK: '放牧場', PASTURE: '放牧地', TRAIN: '調教コース' }).map(([k, v]) => `<span><i style="background:${ACT_COLOR[k]}"></i>${v}</span>`).join('')}</div>
    ${r.horses.map(h => `<div class="life"><div class="row sb"><b>${esc(h.name)}</b><span class="small">${esc(h.away ? 'レースに出ています' : h.now)}${h.housed ? '' : ' <span class="muted">(馬房があふれています)</span>'}</span></div>${dayBar(h.timeline, r.hour)}</div>`).join('')}
    <div class="small muted" style="margin-top:6px">0時〜24時。細い白線が「いま」です。怪我をしている馬は厩舎で休み、疲れた馬は軽い放牧だけになります。</div></div>`;
}
async function vFarm() {
  const [f, r] = await Promise.all([api('farm'), api('ranchsite')]);
  shell('farm', '牧場', `${ranchPanel(r)}${ranchLife(r)}<div class="panel"><h3>施設 <small>レベルが上がるほど訓練の効きと、伸ばせる上限が増えます</small></h3>
  ${f.facilities.map(x => `<div class="fac"><div><b style="font-family:var(--serif);font-size:18px">${esc(x.label)}</b><div class="small muted">Lv ${x.level} / ${x.max}</div></div>
    <div><div class="pips">${Array.from({ length: x.max }, (_, i) => `<i class="${i < x.level ? 'on' : ''}"></i>`).join('')}</div><div class="small">${esc(x.note)}</div><div class="small muted">上限係数 ${Math.round(x.cap * 100)}%${x.level < x.max ? ` → ${Math.round(x.nextCap * 100)}%` : '(最大)'}</div></div>
    <div>${x.cost < 0 ? '<span class="chip ok">最大レベル</span>' : `<button class="btn ${x.affordable ? 'pri' : ''}" data-act="upgrade" data-f="${esc(x.id)}" ${x.affordable ? '' : 'disabled'}>強化 ${G(x.cost)}G</button>`}</div></div>`).join('')}</div>`);
}

async function vExchange() {
  const j = await api('exchange');
  const n0 = G;
  const rows = j.rates.map(r => `<tr><td>${esc(r.label)}</td><td>${n0(r.today)}G</td><td><b>${n0(r.yours)}G</b></td><td style="color:${r.swing >= 0 ? "#1B7F3B" : "#B3261E"}">${r.swing >= 0 ? '+' : ''}${r.swing}%</td></tr>`).join('');
  const rem = j.remaining < 0 ? '上限なし' : `残り ${n0(j.remaining)}G`;
  shell('exchange', '換金所', `<div class="small muted" style="margin-bottom:10px">マイクラの中にある換金所の両替商に話しかけると、持ち物のエメラルド・金・ダイヤモンド(ブロック・金塊も)がまとめてGになります。コマンド: <code>/keiba exchange</code>。${j.enabled ? '' : '<b>いまはお休み中です。</b>'}</div>
    <div class="panel"><table class="board"><tr><th>鉱物</th><th>今日の基準</th><th>あなたのレート</th><th>相場</th></tr>${rows}</table>
    <div class="small muted" style="margin-top:8px">手数料 ${j.feePct}% ・ 今日の換金 ${n0(j.todayG)}G(${rem}) ・ 会員ランク ${j.rank}(レート +${j.bonusPct}%)・ 累計 ${n0(j.totalG)}G / ${j.times}回。累計が増えるとランクが上がり、レートが良くなります。</div></div>`);
}

// ---------------------------------------------------------------- 勝負服・メンコ・ゼッケン
let LV = null, LVHorse = '';
const LVOPT = (arr, cur) => arr.map(o => `<option value="${o.id}" ${o.id === cur ? 'selected' : ''}>${esc(o.label)}</option>`).join('');
function lvColor(key, val, pal) {
  const sw = pal.map(c => `<button type="button" class="lv-sw ${(val & 0xFFFFFF) === c ? 'on' : ''}" data-lv="${key}" data-c="${c}" style="background:${Livery.css(c)}" aria-label="${Livery.css(c)}"></button>`).join('');
  return `<div class="lv-colors">${sw}<input type="color" data-lvpick="${key}" value="${Livery.css(val)}" aria-label="自由な色"></div>`;
}
async function vLivery() {
  LV = await api('livery');
  if (!LVHorse || !LV.horses.some(h => h.id === LVHorse)) LVHorse = LV.horses.length ? LV.horses[0].id : '';
  drawLivery();
}
function drawLivery() {
  const o = LV.options, S = LV.silks, pal = o.palette;
  const horse = LV.horses.find(h => h.id === LVHorse);
  const M = horse ? horse.menko : { pattern: 'NONE', color: 0xFFFFFF, accent: 0x1565C0 };
  const sect = (title, inner) => `<div class="lv-part"><b>${title}</b>${inner}</div>`;
  const cloth = LV.cloth.map(c => `<div class="lv-cloth"><canvas data-cloth="${c.gate}" style="width:56px;height:39px"></canvas><span class="small muted">${c.gate}枠 ${c.name}</span></div>`).join('');
  shell('livery', '勝負服・メンコ', `<div class="small muted" style="margin-bottom:10px">勝負服は馬主(あなた)ごとに1つ、メンコは馬ごとに決められます。保存すると、次のレースから出走表・パドック・レース中の騎手と馬に反映されます。ゼッケンの色は枠番で決まります。</div>
  <div class="panel"><h3>勝負服 <small>${LV.registered ? '登録済み' : 'まだ登録していません(いまは名前から決まる自動の柄です)'}</small></h3>
    <div class="lv-grid"><div class="lv-view"><canvas id="lv-j" style="width:192px;height:256px"></canvas></div>
    <div class="lv-form">
      ${sect('胴', `<div class="row" style="gap:8px;flex-wrap:wrap"><label class="small">柄 <select id="lv-pat">${LVOPT(o.patterns, S.pattern)}</select></label></div>
        <div class="small muted">地の色</div>${lvColor('body', S.body, pal)}<div class="small muted">柄の色</div>${lvColor('pattern2', S.pattern2, pal)}`)}
      ${sect('袖', `<label class="small">柄 <select id="lv-slp">${LVOPT(o.sleevePatterns, S.sleevePattern)}</select></label>
        <div class="small muted">地の色</div>${lvColor('sleeve', S.sleeve, pal)}<div class="small muted">柄の色</div>${lvColor('sleeve2', S.sleeve2, pal)}`)}
      ${sect('帽子', `<label class="small">柄 <select id="lv-cpp">${LVOPT(o.capPatterns, S.capPattern)}</select></label>
        <div class="small muted">地の色</div>${lvColor('cap', S.cap, pal)}<div class="small muted">柄の色</div>${lvColor('cap2', S.cap2, pal)}`)}
      <div class="row" style="gap:8px;margin-top:10px"><button class="btn pri" id="lv-save">勝負服を保存</button><button class="btn" id="lv-rand">ランダム</button><button class="btn" id="lv-reset">初期の柄に戻す</button></div>
    </div></div></div>
  <div class="panel"><h3>メンコ <small>馬ごとに決めます</small></h3>
    ${LV.horses.length ? `<div class="row" style="gap:8px;margin-bottom:8px"><label class="small">馬 <select id="lv-horse">${LV.horses.map(h => `<option value="${esc(h.id)}" ${h.id === LVHorse ? 'selected' : ''}>${esc(h.name)}</option>`).join('')}</select></label></div>
    <div class="lv-grid"><div class="lv-view"><canvas id="lv-m" style="width:192px;height:256px"></canvas></div>
    <div class="lv-form"><label class="small">柄 <select id="lv-mkp">${LVOPT(o.menkoPatterns, M.pattern)}</select></label>
      <div class="small muted">地の色</div>${lvColor('m.color', M.color, pal)}<div class="small muted">柄の色</div>${lvColor('m.accent', M.accent, pal)}
      <div class="row" style="gap:8px;margin-top:10px"><button class="btn pri" id="lv-msave">メンコを保存</button></div></div></div>` : '<div class="small muted">馬がいません。馬を迎えると、メンコを決められます。</div>'}</div>
  <div class="panel"><h3>ゼッケン <small>鞍の布。枠番で色が決まります(JRAと同じ配色)</small></h3><div class="row" style="gap:12px;flex-wrap:wrap">${cloth}</div></div>`);
  const redraw = () => {
    Livery.drawJockey($('#lv-j'), S);
    if ($('#lv-m')) Livery.drawMenko($('#lv-m'), M, horse && horse.coat != null ? horse.coat : null);
    document.querySelectorAll('canvas[data-cloth]').forEach(cv => Livery.drawCloth(cv, +cv.dataset.cloth, +cv.dataset.cloth));
  };
  redraw();
  const setColor = (key, v) => { if (key.startsWith('m.')) M[key.slice(2)] = v; else S[key] = v; drawLivery(); };
  document.querySelectorAll('[data-lv]').forEach(b => b.onclick = () => setColor(b.dataset.lv, +b.dataset.c));
  document.querySelectorAll('[data-lvpick]').forEach(i => i.onchange = () => setColor(i.dataset.lvpick, parseInt(i.value.slice(1), 16)));
  const sel = (id, f) => { const e = $(id); if (e) e.onchange = () => { f(e.value); drawLivery(); }; };
  sel('#lv-pat', v => S.pattern = v); sel('#lv-slp', v => S.sleevePattern = v); sel('#lv-cpp', v => S.capPattern = v); sel('#lv-mkp', v => M.pattern = v);
  const hs = $('#lv-horse'); if (hs) hs.onchange = () => { LVHorse = hs.value; drawLivery(); };
  const send = async (path, body) => { const j = await api(path, body); toast(j.ok ? j.message : j.error, !j.ok); if (j.ok) { LV = j; drawLivery(); } };
  $('#lv-save').onclick = () => send('livery/silks', { silks: S });
  $('#lv-reset').onclick = () => { if (confirm('勝負服を初期の柄に戻しますか?')) send('livery/reset', {}); };
  $('#lv-rand').onclick = () => {
    const pk = () => pal[Math.floor(Math.random() * pal.length)], any = a => a[Math.floor(Math.random() * a.length)].id;
    S.body = pk(); S.pattern = any(o.patterns); do { S.pattern2 = pk(); } while (S.pattern2 === S.body);
    S.sleeve = Math.random() < .5 ? S.body : S.pattern2; S.sleeve2 = Math.random() < .5 ? S.pattern2 : S.body; S.sleevePattern = any(o.sleevePatterns);
    S.cap = Math.random() < .6 ? S.body : S.pattern2; S.cap2 = S.cap === S.body ? S.pattern2 : S.body; S.capPattern = any(o.capPatterns); drawLivery();
  };
  const ms = $('#lv-msave'); if (ms) ms.onclick = () => send('livery/menko/' + encodeURIComponent(LVHorse), { menko: M });
}
async function vShop() {
  const s = await api('shop');
  s.items = (s.items || []).filter(i => !i.notForSale);   // 非売品の強いエサはショップに出さない(持っていれば馬の画面から与えられる)
  const groups = [...new Set(s.items.map(i => i.group))];
  const card = i => `<div class="panel feed"><span class="stock num">在庫 ${i.stock}</span><div class="nm">${esc(i.label)}</div><div class="eff">${[i.fatigue ? `疲労-${i.fatigue}` : '', i.health ? `健康+${i.health}` : '', i.mood ? 'やる気UP' : '', i.fullness ? `満腹+${i.fullness}` : '', i.buff].filter(Boolean).join(' ・ ')}</div>
    <div class="row sb"><span class="price num">${G(i.price)}G</span><span class="row" style="gap:6px"><input type="number" min="1" max="200" value="1" style="width:64px" aria-label="個数" id="q-${esc(i.id)}"><button class="btn pri sm" data-act="buy" data-f="${esc(i.id)}">買う</button></span></div></div>`;
  shell('shop', 'ショップ', `<div class="panel"><h3>エサ <small>${s.items.length}種類。買ったエサは倉庫に入り、馬の画面から与えます</small></h3>
  ${groups.map(g => `<h4 style="margin:14px 0 6px">${esc(g)}</h4><div class="grid g-auto">${s.items.filter(i => i.group === g).sort((a, b) => a.price - b.price).map(card).join('')}</div>`).join('')}</div>`);
}

let bkSel = {};
async function vBlack() {
  const s = await api('black');
  if (!s.ever) { shell('black', '闇市', `<div class="panel empty"><b>ここは、まだ見えない</b>競馬場のどこかに、裏の話を知っている人がいるらしい。</div>`); return; }
  const horses = s.horses || [], targets = s.targets || [];
  const rankRow = s.ranks.map(r => `<div class="bk-rank ${r.reached ? 'on' : ''}"><b>ランク${r.rank}</b><span class="small muted">${r.rank === 1 ? '最初から' : G(r.cost) + 'G'}</span><div class="small">${(r.items || []).slice(0, 8).map(esc).join('、')}${(r.items || []).length > 8 ? ' ほか' + ((r.items || []).length - 8) + '種' : ''}</div></div>`).join('');
  const bag = (s.bag || []).map(it => {
    const hostile = it.kind === 'SABOTAGE', passport = it.kind === 'PASSPORT';
    const sel = hostile ? `<select data-role="bkt-${esc(it.id)}">${targets.length ? targets.map(t => `<option value="${esc(t.horseId)}">${esc(t.name)}(${esc(t.owner)}・${esc(t.race)})${t.ward ? ' 🛡' : ''}</option>`).join('') : '<option value="">いま狙える馬がいません</option>'}</select>`
      : `<select data-role="bkh-${esc(it.id)}">${horses.map(h => `<option value="${esc(h.id)}">${esc(h.name)}(${esc(h.sex)}・${h.age}歳${h.retired ? '・引退' : ''})${it.raceRelated && h.locked ? ' 出走確定' : ''}</option>`).join('')}</select>`;
    return `<div class="panel bk-card ${hostile ? 'hostile' : ''}">${bkIcon(it)}<div class="bk-body"><div class="nm">${esc(it.name)} <span class="small muted">×${it.count}　ランク${it.rank}</span></div><div class="bk-lines">${bkLines(it)}</div>
      ${passport ? '' : s.useViaUi === false ? `<div class="row" style="gap:6px;margin-top:6px"><button class="btn sm" disabled>${hostile ? '妨害する' : '使う'}</button><span class="small muted">いまは、ここからは使えません。馬を右クリックして出る画面から使えます</span></div>` : `<div class="row" style="gap:6px;margin-top:6px">${sel}<button class="btn pri sm" data-act="${hostile ? 'bksab' : 'bkuse'}" data-i="${esc(it.id)}">${hostile ? '妨害する' : '使う'}</button></div>`}</div></div>`;
  }).join('');
  const hv = horses.filter(h => (h.fx || []).length).map(h => `<div class="panel"><b>${esc(h.name)}</b> <span class="small muted">${esc(h.sex)}・${h.age}歳${h.locked ? '・出走確定ずみ' : ''}</span><div class="small">${h.fx.map(f => `<span class="bk-fx ${f.hostile ? 'bad' : ''}">${f.hostile ? '妨害: ' : ''}${esc(f.label)}　${esc(f.effect)}${f.left ? '(' + esc(f.left) + ')' : ''}</span>`).join('')}</div></div>`).join('');
  shell('black', '闇市', `<div class="panel bk-head"><h3>裏パスポート　ランク${s.rank} / ${s.maxRank}</h3>
    <div class="bk-ranks">${rankRow}</div>
    <div class="row sb" style="margin-top:10px"><span class="small muted">アイテムを買えるのは、競馬場とセール会場の地下のお店だけです。ここでは、持っているアイテムを使い、パスポートのランクを上げられます。</span>
    ${s.rank < s.maxRank ? `<button class="btn pri" data-act="bkrank">ランク${s.rank + 1}に上げる(${G(s.nextCost)}G)</button>` : '<span class="small">ランクは最高です</span>'}</div>
    <p class="small muted" style="margin:8px 0 0">※能力・調子・疲れに関わるアイテムは、出走受付中にだけ使えます。</p></div>
  <h3 style="margin:16px 0 8px">持ち物</h3>${bag ? `<div class="grid g-auto bk-bag">${bag}</div>` : '<div class="panel empty">持っているアイテムはありません。地下のお店で買えます。</div>'}
  ${hv ? `<h3 style="margin:16px 0 8px">馬にかかっている効果</h3><div class="grid g-auto">${hv}</div>` : ''}`);
}

function raceCard(r) {
  raceIdx[r.instance] = r;
  const ok = r.horses.filter(h => h.ok), entered = r.horses.filter(h => h.entered), ng = r.horses.filter(h => !h.ok && !h.entered);
  const formOpts = ok.map(h => `<option value="${esc(h.id)}">${esc(h.name)}</option>`).join('');
  const styleOpts = h => h ? h.styles.map(s => `<option value="${s.style}" ${s.style === h.best ? 'selected' : ''}>${s.label}(${s.apt})</option>`).join('') : '';
  return `<div class="panel race" data-inst="${esc(r.instance)}"><div class="row sb"><h3>${gradeChip(r.grade, r.gradeLabel)} ${esc(r.race)}</h3><div class="small muted">${r.auto ? '結果まで' : '受付残り'}</div></div>
  <div class="row sb"><div class="meta">${esc(r.venue)} ・ ${esc(r.surface)}${r.distance}m ・ ${esc(r.age)} ・ 賞金 ${G(r.prize)}G ・ 登録料 ${G(r.fee)}G ・ ${r.entries}/${r.max}頭</div>${cd(r.remainingMs)}</div>
  ${r.desc ? `<div class="small muted" style="margin-bottom:6px">${esc(r.desc)}</div>` : ''}
  ${entered.map(h => `<div class="entry-row"><span class="chip ok">登録済み</span><b>${esc(h.name)}</b><span class="why"></span>${r.auto || r.state === 'REGISTRATION' ? `<button class="btn sm" data-act="cancel" data-i="${esc(r.instance)}" data-h="${esc(h.id)}">取り消す</button>` : ''}</div>`).join('')}
  ${ok.length ? `<div class="entry-row"><select data-role="horse" aria-label="馬">${formOpts}</select><select data-role="style" aria-label="脚質">${styleOpts(ok[0])}</select><button class="btn pri sm" data-act="enter" data-i="${esc(r.instance)}">出走登録</button></div>` : ''}
  ${ng.length ? `<details style="margin-top:6px"><summary class="small muted">出走できない馬(${ng.length})</summary>${ng.map(h => `<div class="entry-row"><b>${esc(h.name)}</b><span class="why">${esc(h.reason)}</span></div>`).join('')}</details>` : ''}
  ${!r.horses.length ? '<div class="small muted">出走できる馬がいません</div>' : ''}</div>`;
}
async function vRaces() {
  const s = await api('schedule');
  shell('races', '出走', `
  <h3 style="margin-bottom:10px">自動開催レース <small class="muted" style="font-family:var(--sans);font-weight:400;font-size:13px">登録しておけば、時間になると結果だけが出ます(演出なし・馬券なし)</small></h3>
  <div class="grid g2">${s.auto.length ? s.auto.map(raceCard).join('') : '<div class="panel empty"><b>自動開催のレースはありません</b></div>'}</div>
  <h3 style="margin:24px 0 10px">競馬場のレース <small class="muted" style="font-family:var(--sans);font-weight:400;font-size:13px">受付中のものに登録できます。出走するとゲーム内で観戦・馬券もできます</small></h3>
  <div class="grid g2">${s.registration.length ? s.registration.map(raceCard).join('') : '<div class="panel empty"><b>いま受付中のレースはありません</b>次のレースが開くとここに出ます。</div>'}</div>
  ${s.live.length ? `<div class="panel" style="margin-top:16px"><h3>開催中</h3>${s.live.map(l => `<div class="row sb entry-row"><div>${gradeChip(l.grade, l.gradeLabel)} <b>${esc(l.race)}</b> <span class="small muted">${esc(l.venue)}</span>${l.mine ? ' <span class="chip warn">あなたの馬が出走</span>' : ''}</div><div class="small">${esc(l.state)} ${cd(l.remainingMs)} ${l.watch ? `<a class="btn sm pri" href="#/watch/${esc(l.instance)}">実況を見る</a>` : ''} ${l.bet ? `<a href="#/bet/${esc(l.instance)}">馬券</a>` : ''}</div></div>`).join('')}</div>` : ''}
  ${s.rotation.length ? `<div class="panel"><h3>このあとの予定</h3>${s.rotation.map(v => `<div class="entry-row"><b>${esc(v.venue)}</b><span class="small muted">${v.next.map(n => esc(n.race)).join(' → ')}</span></div>`).join('')}</div>` : ''}`);
}

async function vBet(inst) {
  if (!inst) {
    const b = await api('betting');
    shell('bet', '馬券', b.items.length ? `<div class="grid g2">${b.items.map(r => `<a class="panel race" style="text-decoration:none;color:inherit" href="#/bet/${esc(r.instance)}"><h3>${gradeChip(r.grade, r.gradeLabel)} ${esc(r.race)}</h3><div class="meta">${esc(r.venue)} ・ ${esc(r.conditions)} ・ ${r.field}頭</div><div class="row sb"><span class="small">${esc(r.state)}</span>${cd(r.remainingMs)}</div><div class="small muted" style="margin-top:6px">${esc(r.headline)}</div></a>`).join('')}</div>` : '<div class="panel empty"><b>いま発売中のレースはありません</b>出走表が決まってから、レースが始まるまでの間だけ馬券を買えます。</div>');
    return;
  }
  const r = await api('betting/' + encodeURIComponent(inst));
  if (r.error) { shell('bet', '馬券', `<div class="panel empty"><b>このレースの馬券は終了しました</b><a href="#/bet">発売中のレースを見る</a></div>`); return; }
  if (betState.inst !== inst) { betState.inst = inst; betState.picks = []; betState.type = 'WIN'; betState.amount = 100; }
  const total = r.entrants.length, bt = r.betTypes.find(t => t.type === betState.type) || r.betTypes[0];
  const sum = r.nige + r.senko + r.sashi + r.oikomi || 1;
  const ordered = bt.ordered, lab = ordered ? betState.picks.join(' → ') : betState.picks.slice().sort((a, b) => a - b).join(' - ');
  shell('bet', '馬券', `<p class="small"><a href="#/bet">← 発売中のレース</a></p>
  <div class="panel"><div class="row sb"><div><h3>${gradeChip(r.grade, r.gradeLabel)} ${esc(r.race)}</h3><div class="meta">${esc(r.venue)} ・ ${esc(r.conditions)} ・ ${total}頭 ・ 控除率${Math.round(r.takeout * 100)}%</div></div><div style="text-align:right"><div class="small muted">${esc(r.state)}</div>${cd(r.remainingMs)}</div></div>
  <div style="font-family:var(--serif);font-size:17px">${esc(r.headline)}</div><div class="small muted">展開予想: ${esc(r.pace)} ・ 馬場: ${esc(r.trackNote)}</div>
  <div class="pace" title="逃げ${r.nige} 先行${r.senko} 差し${r.sashi} 追込${r.oikomi}"><i style="width:${r.nige / sum * 100}%;background:#C4313B"></i><i style="width:${r.senko / sum * 100}%;background:#E48A3A"></i><i style="width:${r.sashi / sum * 100}%;background:#4E7FB5"></i><i style="width:${r.oikomi / sum * 100}%;background:#2c6b53"></i></div><div class="small muted">脚質: 逃げ${r.nige} / 先行${r.senko} / 差し${r.sashi} / 追込${r.oikomi}</div></div>
  <div class="panel" style="margin-top:16px"><h3>出馬表・パドック <small>◎=本命 ▲=対抗 の印は新聞予想です</small></h3><div class="scroll"><table class="board"><thead><tr><th>枠</th><th>番</th><th></th><th>馬名</th><th>脚質</th><th>パドック</th><th>単勝</th><th>複勝</th><th>人気</th><th>評</th></tr></thead><tbody>
  ${r.entrants.map(e => `<tr class="${e.player && e.owner === ME.name ? 'mine' : ''} ${betState.picks.includes(e.number) ? 'pick' : ''}"><td><span class="gate g${e.gate}">${e.gate}</span></td><td class="num"><b>${e.number}</b></td><td class="mark">${esc(e.mark)}</td><td><div class="nm">${esc(e.name)}</div><div class="small muted">${esc(e.sexAge)} ${esc(e.jockey)}${e.player ? ` ・ 馬主 ${esc(e.owner)}` : ''}</div></td><td>${esc(e.style)}</td><td class="small">${esc(e.look)}<div class="muted">${esc(e.coat)}${e.coat ? ' ・ ' : ''}${esc(e.temper)}</div></td><td class="o">${e.winOdds ? e.winOdds.toFixed(1) : '—'}</td><td class="o">${e.placeOdds ? e.placeOdds.toFixed(1) : '—'}</td><td class="num">${e.pop || ''}</td><td class="cm">${esc(e.comment)}</td></tr>`).join('')}</tbody></table></div></div>
  <div class="slip" style="margin-top:16px"><div class="grid g3" style="gap:12px"><div><label>券種</label><select data-role="bettype">${r.betTypes.map(t => `<option value="${t.type}" ${t.type === betState.type ? 'selected' : ''}>${esc(t.label)}</option>`).join('')}</select></div>
    <div><label>1枚の金額(${r.unit}G単位)</label><input type="number" data-role="amount" min="${r.unit}" step="${r.unit}" max="${r.maxBet}" value="${betState.amount}"></div><div><label>所持金</label><span class="total num">${G(r.balance)}G</span></div></div>
    <div style="margin:12px 0 6px;font-size:13px;color:#9BB8A8">${esc(bt.label)}: ${bt.count}頭を${ordered ? '着順に' : ''}選んでください</div>
    <div class="picks">${r.entrants.map(e => `<button type="button" data-act="pick" data-n="${e.number}" class="${betState.picks.includes(e.number) ? 'sel' : ''}" aria-pressed="${betState.picks.includes(e.number)}" aria-label="${e.number}番 ${esc(e.name)}">${e.number}</button>`).join('')}</div>
    <div class="row sb" style="margin-top:14px"><div>買い目: <b class="num" style="font-size:18px;color:#F3DA90">${lab || '—'}</b></div><div class="row"><button class="btn sm" data-act="clearpick">選び直す</button><button class="btn pri" data-act="bet" ${betState.picks.length === bt.count && r.open ? '' : 'disabled'}>購入する</button></div></div></div>
  <div class="panel" style="margin-top:16px"><h3>このレースの自分の馬券</h3>${r.tickets.length ? `<div class="tkgrid" style="margin-top:12px">${r.tickets.map(t => t.face ? window.ticketHtml(t.face) : `<div class="entry-row"><b>${esc(t.label)}</b><span class="num">${G(t.amount)}G</span></div>`).join('')}</div>` : '<div class="small muted">まだ買っていません</div>'}</div>`);
}

async function vResults() {
  const [r, nt] = await Promise.all([api('results?scope=' + resultScope), api('notices')]);
  shell('results', '結果', `<div class="tabs">${[['mine', 'あなたの馬が出走した回'], ['all', 'すべて']].map(([k, l]) => `<button class="${resultScope === k ? 'on' : ''}" data-act="scope" data-v="${k}">${l}</button>`).join('')}</div>
  <div class="grid g2">${r.auto.length ? r.auto.map(x => `<div class="panel res"><div class="row sb"><b style="font-family:var(--serif);font-size:17px">${gradeChip(x.grade, x.gradeLabel)} ${esc(x.name)}</b><span class="small muted">${when(x.closeMs)}</span></div><div class="small muted">${x.surface === 'TURF' ? '芝' : 'ダート'}${x.distance}m ・ ${x.field}頭 ・ ${esc(x.pace || '')}</div>
    <ol>${x.order.map((o, i) => `<li class="${o.player && o.owner === ME.name ? 'mine' : ''}" ${i >= 5 ? 'hidden data-more' : ''}><span class="rk r${o.rank}">${o.rank}</span><span class="gate g${gateOf(o.number, x.field)}">${o.number}</span><span>${esc(o.name)} <span class="small muted">${esc(o.owner)}</span></span><span class="small num">${Number(o.time).toFixed(1)}</span></li>`).join('')}</ol>
    ${x.order.length > 5 ? `<button class="btn sm" style="margin-top:6px" data-act="more">全着順を見る</button>` : ''}</div>`).join('') : '<div class="panel empty"><b>自動開催レースの結果はまだありません</b><a href="#/races">出走登録する</a></div>'}</div>
  <div class="panel" style="margin-top:16px"><h3>お知らせ</h3>${noticeList(nt.items || [])}</div>`);
}

async function vTipsters() {
  fastMs = 3600000;
  shell('tipsters', '勝負師横丁', `<p class="small muted" style="margin:0 0 10px">競馬場のモーテルにいる予想屋たちの窓口です。レースごとに料金を払うと、おすすめ馬券を教えてくれます。</p>
  <iframe src="/tipsters/?as=player" title="勝負師横丁" style="width:100%;height:calc(100vh - 150px);min-height:640px;border:1px solid var(--line-2);border-radius:12px"></iframe>`);
}
async function vStocks() {
  fastMs = 3600000;
  shell('stocks', '株', `<p class="small muted" style="margin:0 0 10px">ゲーム内の仮想の株です。値段は決まった間隔で少しずつ動き、あなたの残高(G)で売り買いできます。</p>
  <iframe src="/stocks/?as=player" title="株" style="width:100%;height:calc(100vh - 150px);min-height:640px;border:1px solid var(--line-2);border-radius:12px"></iframe>`);
}

async function vPaper() {
  fastMs = 3600000;
  shell('paper', 'ターフスポーツ', `<p class="small muted" style="margin:0 0 10px">出走前の予想、レース結果、ライバル、セリ、売買、ニュース、ランキングが載ります。誰でも読めるページです。 <a href="/paper/" target="_blank" rel="noopener">別ウィンドウで開く</a></p>
  <iframe src="/paper/" title="ターフスポーツ" style="width:100%;height:calc(100vh - 150px);min-height:520px;border:1px solid var(--line-2);border-radius:12px"></iframe>`);
}

async function vDocs() {
  fastMs = 3600000;      // 読んでいる途中で画面が更新されないようにする
  shell('docs', 'マイページドキュメント', `<p class="small muted" style="margin:0 0 10px">各画面の写真と、番号つきの説明です。 <a href="/docs/my.html" target="_blank" rel="noopener">別ウィンドウで開く</a></p>
  <iframe src="/docs/my.html" title="マイページドキュメント" style="width:100%;height:calc(100vh - 150px);min-height:520px;border:1px solid var(--line-2);border-radius:12px;background:#f3f6f3"></iframe>`);
}

async function vSettings() {
  const t = await api('tickets');
  shell('settings', '設定', `<div class="grid g2"><div class="panel"><h3>パスワードを変更</h3><form id="pf" class="grid" style="gap:10px" autocomplete="off"><label class="small">いまのパスワード<input type="password" id="po" autocomplete="current-password" required style="width:100%"></label>
  <label class="small">新しいパスワード(8文字以上・英字と数字)<input type="password" id="pn" autocomplete="new-password" required minlength="8" style="width:100%"></label><div class="err" id="perr"></div><button class="btn pri">変更する</button></form>
  <p class="small muted">変更すると、他の端末ではログアウトされます。</p></div>
  <div><div class="panel"><h3>アカウント</h3><dl class="kv"><dt>ID</dt><dd>${esc(ME.name)}</dd><dt>最終ログイン</dt><dd>${ME.lastSeen ? when(ME.lastSeen) : '—'}</dd></dl><div style="margin-top:12px"><button class="btn" data-act="logout">ログアウト</button></div></div>
  <div class="panel"><h3>馬券の成績</h3><dl class="kv"><dt>購入</dt><dd class="num">${t.ticketCount}枚 / ${G(t.totalBet)}G</dd><dt>的中</dt><dd class="num">${t.hitCount}枚</dd><dt>払戻</dt><dd class="num">${G(t.totalPayout)}G</dd></dl></div></div></div>
  <div class="panel" style="margin-top:16px"><h3>最近の馬券 <small>新しい順に最大100枚</small></h3>${t.tickets.length ? `<div class="tkgrid" style="margin-top:12px">${t.tickets.slice(0, 24).map(x => x.face ? window.ticketHtml(x.face) : `<div class="entry-row"><b>${esc(x.raceName || '—')}</b><span>${esc(x.label)}</span><span class="num">${G(x.amount)}G</span></div>`).join('')}</div>` : '<div class="small muted">まだ馬券を買っていません</div>'}</div>`);
  $('#pf').onsubmit = async e => { e.preventDefault(); const j = await api('password', { old: $('#po').value, new: $('#pn').value }); if (j.ok) { toast('パスワードを変更しました'); $('#pf').reset(); $('#perr').textContent = ''; } else $('#perr').textContent = j.error; };
}


// ---------------------------------------------------------------- 上場(牧場・馬主の株式会社)
async function vCompany() {
  const j = await api('stocks/company');
  if (!j.ok) { shell('company', '上場', `<div class="panel"><p>${esc(j.error || '読み込めませんでした')}</p></div>`); return; }
  const v = j.value || {}, st = j.stock || {}, co = st.company || {};
  const parts = `<dl class="kv"><dt>基礎価値</dt><dd class="num">${G(v.base)}G</dd><dt>所有馬 ${v.horses}頭 × ${G(v.horseValue)}G</dt><dd class="num">${G(v.horses * v.horseValue)}G</dd>
    <dt>通算賞金 ${G(v.earnings)}G × ${v.earnMult}倍</dt><dd class="num">${G(v.earnings * v.earnMult)}G</dd><dt>通算 ${v.wins}勝 × ${G(v.winValue)}G</dt><dd class="num">${G(v.wins * v.winValue)}G</dd>
    <dt>G1 ${v.g1}勝 × ${G(v.g1Value)}G</dt><dd class="num">${G(v.g1 * v.g1Value)}G</dd><dt><b>会社の評価額</b></dt><dd class="num"><b>${G(v.total)}G</b></dd></dl>`;
  const form = (listed) => `<form id="cf" class="grid" style="gap:10px" autocomplete="off">
    <label class="small">会社の名前(24文字まで)<input id="cn" maxlength="24" required style="width:100%" value="${esc(st.name || '')}" placeholder="例: 桜ホース株式会社"></label>
    <label class="small">コード(英大文字と数字で2〜6文字。株の「銘柄コード」になります)<input id="cc" maxlength="6" required style="width:100%;text-transform:uppercase" value="${esc(st.code || '')}" placeholder="例: SAKR"></label>
    <label class="small">会社の紹介(200文字まで)<textarea id="cd" maxlength="200" rows="3" style="width:100%">${esc(st.desc || '')}</textarea></label>
    <label class="small">配当率(%): 受け取った賞金の何%を株主に配るか(0〜${j.dividendMax}%。賞金から差し引かれます)<input id="cv" type="number" min="0" max="${j.dividendMax}" step="0.5" style="width:100%" value="${co.dividendPct ?? 0}"></label>
    <div class="err" id="cerr"></div><button class="btn primary" type="submit">${listed ? '変更を保存' : '上場する'}</button></form>`;
  let body;
  if (!j.listed) {
    const ok = v.horses >= j.minHorses && v.wins >= j.minWins && j.balance >= j.fee && j.enabled;
    body = `<div class="grid g2"><div class="panel"><h3>会社を上場する</h3>
      <p class="small muted" style="margin:0 0 10px">あなたの牧場・馬主を株式会社にして、みんなに株を買ってもらえます。株価は、馬・賞金・勝ち数から決まる会社の評価額に近づいていきます。名前とコードは、自分で決められます。</p>
      <ul class="small" style="margin:0 0 12px;padding-left:18px"><li>上場手数料 <b>${G(j.fee)}G</b>(1回だけ・返りません)${j.balance >= j.fee ? '' : ' <span class="err">残高が足りません</span>'}</li>
      <li>所有馬 ${j.minHorses}頭以上(いま${v.horses}頭)</li><li>通算 ${j.minWins}勝以上(いま${v.wins}勝)</li><li>発行株数 ${G(j.shares)}株 → 株価の目安は <b>${G(j.estPrice)}G</b></li>
      <li>オーナー本人は、自分の会社の株を売り買いできません</li></ul>${j.enabled ? form(false) : '<p class="err">いまは新しい上場を受け付けていません。</p>'}</div>
      <div class="panel"><h3>会社の評価額</h3>${parts}<p class="small muted">所有馬は、いま持っている馬だけが数えられます。馬を手放すと評価額も下がります。</p>${ok ? '' : '<p class="small err">まだ上場の条件を満たしていません。</p>'}</div></div>`;
  } else {
    body = `<div class="grid g2"><div class="panel"><h3>${esc(st.name)} <small>${esc(st.code)}</small></h3>
      <dl class="kv"><dt>株価</dt><dd class="num">${G(st.price)}G</dd><dt>時価総額</dt><dd class="num">${G(co.cap)}G</dd><dt>株主</dt><dd class="num">${j.holders}人 / ${G(j.heldShares)}株</dd>
      <dt>これまでに払った配当</dt><dd class="num">${G(co.divTotal)}G</dd></dl>
      <p class="small muted">名前とコードを変えられるのは${j.renameHours}時間に1回です。${j.renameWaitMs > 0 ? `次に変えられるのは あと${Math.floor(j.renameWaitMs / 3600000)}時間${Math.floor(j.renameWaitMs / 60000) % 60}分後。` : '<b>いま変えられます。</b>'}</p>
      ${form(true)}<hr style="border:0;border-top:1px solid var(--line-2);margin:14px 0"><button class="btn" id="delist">上場をやめる</button>
      <p class="small muted">上場をやめると、株主には、そのときの株価で株を買い取って返します(手数料は返りません)。</p></div>
      <div><div class="panel"><h3>会社の評価額</h3>${parts}</div><div class="panel" style="margin-top:16px"><h3>株のページで見る</h3><p class="small muted">チャートや売買の記録は、<a href="#stocks">株</a>のページで見られます。</p></div></div></div>`;
  }
  shell('company', '上場', body);
  const f = $('#cf');
  if (f) f.onsubmit = async e => {
    e.preventDefault();
    const r = await api(j.listed ? 'stocks/company/update' : 'stocks/company/list', { name: $('#cn').value, code: $('#cc').value, desc: $('#cd').value, dividendPct: Number($('#cv').value) });
    if (r.ok) { toast(r.message); await render(); } else { $('#cerr').textContent = r.error || '失敗しました'; }
  };
  const dl = $('#delist');
  if (dl) dl.onclick = async () => { if (!confirm('上場をやめますか?株主には、そのときの株価で買い取って返します。')) return; const r = await api('stocks/company/delist', {}); toast(r.ok ? r.message : r.error, !r.ok); await render(); };
}

// ---------------------------------------------------------------- actions
async function doAct(el) {
  const d = el.dataset, a = d.act;
  const run = async (path, body, after) => { const j = await api(path, body); if (j.balance !== undefined && ME) ME.balance = j.balance; toast(j.ok ? j.message : j.error, !j.ok); if (j.ok && after) after(j); await render(); };
  switch (a) {
    case 'rbuild': if (!confirm('牧場を建てますか?(ひとり1つ。場所は自動で決まります)')) return; return run('ranchsite/build', { rot: 0 });
    case 'rupgrade': if (!confirm('牧場を改築しますか?(家・厩舎・放牧場が大きくなります。家のチェストの中身は新しい家に移します)')) return; return run('ranchsite/upgrade', {});
    case 'rmove': if (!confirm('引っ越しますか?(新しい場所に同じレベルの牧場を建て、古い牧場は取り壊します。家のチェストの中身と馬は新しい牧場に移ります)')) return; return run('ranchsite/move', { rot: 0 });
    case 'filter': stableFilter = d.v; return render();
    case 'scope': resultScope = d.v; return render();
    case 'more': el.closest('.res').querySelectorAll('[data-more]').forEach(x => x.hidden = false); el.remove(); return;
    case 'train': return run(`horses/${d.id}/train`, { kind: d.k });
    case 'feed': return run(`horses/${d.id}/feed`, { feed: d.f });
    case 'vet': return run(`horses/${d.id}/vet`, {});
    case 'skill': return run(`horses/${d.id}/skill`, { skill: d.s });
    case 'rename': { const n = prompt('新しい名前(1〜12文字)', d.n); if (n === null) return; return run(`horses/${d.id}/rename`, { name: n }); }
    case 'debut': if (!confirm(`${d.n}をいますぐ競走馬(2歳)にしますか?\n年齢が2歳になり、レースに登録できます。2歳より前の訓練期間はとばされます(元には戻せません)。`)) return; return run(`horses/${d.id}/debut`, {});
    case 'retire': if (!confirm(`${d.n}を引退させますか?引退すると競走には出られませんが、繁殖・種牡馬として使えます。`)) return; return run(`horses/${d.id}/retire`, {});
    case 'selmare': breedMare = d.id; return render();
    case 'breed': { if (!confirm('種付けしますか?(種付け料が必要な場合は、ここで支払われます)')) return; const j = await api('breeding/breed', { mare: breedMare || (await api('breeding')).selected, sire: d.sire, template: d.t === '1' }); if (j.balance !== undefined) ME.balance = j.balance; toast(j.ok ? j.message : j.error, !j.ok); return render(); }
    case 'studset': { const fee = parseInt(($('#sf-' + CSS.escape(d.id)) || {}).value, 10) || 0; return run(`horses/${d.id}/stud`, { fee, available: d.a === '1' }); }
    case 'salelist': { const box = el.closest('.listbox'); const horse = box.querySelector('[data-role=salehorse]').value; const reserve = parseInt(box.querySelector('[data-role=advice]').value, 10) || 0; return run(`sales/${encodeURIComponent(d.id)}/list`, { horseId: horse, reserve }); }
    case 'salewithdraw': return run(`sales/${encodeURIComponent(d.id)}/withdraw`, { horseId: d.h });
    case 'lotsel': lotSel = d.id; return render();
    case 'bid': {
      const id = decodeURIComponent(location.hash.replace(/^#\//, '').split('/')[1] || '');
      const amt = d.custom ? parseInt((document.querySelector('[data-role=bidamt]') || {}).value, 10) || 0 : parseInt(d.amt, 10);
      if (!amt) return; bidAmt = amt;
      return run(`sales/${encodeURIComponent(id)}/bid`, { amount: amt });
    }
    case 'fcat': farmCat = d.v; return render();
    case 'fnego': {
      const offer = parseInt(d.q === '1' ? d.p : prompt(`${d.n}にいくら出しますか?(G)\n牧場主の目利きしだいで、提示される値段は変わります`, d.p), 10);
      if (!offer || offer < 10) return;
      if (d.q === '1' && !confirm(`${d.n}を${G(offer)}Gで譲ってもらいますか?`)) return;
      const j = await api(`farms/${encodeURIComponent(d.farm)}/negotiate`, { horseId: d.id, offer });
      if (j.balance !== undefined && ME) ME.balance = j.balance;
      farmMsg = { ok: !!j.ok, text: j.message || j.error || '' };
      toast(farmMsg.text, !j.ok); return render();
    }
    case 'mtab': marketTab = d.v; return render();
    case 'mcat': marketCat = d.v; return render();
    case 'mbuy': if (!confirm(`${d.n}を${G(d.p)}Gで購入しますか?`)) return; return run(`market/${encodeURIComponent(d.id)}/buy`, {});
    case 'mcancel': return run(`market/${encodeURIComponent(d.id)}/cancel`, {});
    case 'mreprice': { const p = prompt('新しい売値(G)', d.p); if (p === null) return; return run(`market/${encodeURIComponent(d.id)}/reprice`, { price: parseInt(p, 10) || 0 }); }
    case 'mlist': {
      const horse = ($('[data-role=mkhorse]') || {}).value, price = parseInt(($('#mk-price') || {}).value, 10) || 0;
      const buyers = (($('#mk-buyers') || {}).value || '').split(',').map(x => x.trim()).filter(Boolean), hours = parseInt(($('#mk-hours') || {}).value, 10) || 0;
      return run('market/list', { horseId: horse, price, buyers, hours });
    }
    case 'upgrade': return run('farm/upgrade', { facility: d.f });
    case 'bkrank': if (!confirm('パスポートのランクを上げますか?(費用がかかります)')) return; return run('black/rank', {});
    case 'bkuse': { const h = ($(`[data-role="bkh-${CSS.escape(d.i)}"]`) || {}).value; if (!h) { toast('馬を選んでください', true); return; } return run('black/use', { item: d.i, horse: h }); }
    case 'bksab': { const t = ($(`[data-role="bkt-${CSS.escape(d.i)}"]`) || {}).value; if (!t) { toast('狙う馬がいません', true); return; } if (!confirm('他の人の馬に妨害を仕掛けますか?(相手には誰がやったかは分かりません)')) return; return run('black/sabotage', { item: d.i, target: t }); }
    case 'buy': return run('shop/buy', { feed: d.f, count: parseInt($('#q-' + CSS.escape(d.f)).value, 10) || 1 });
    case 'enter': { const card = el.closest('.race'); return run('race/enter', { instance: d.i, horse: card.querySelector('[data-role=horse]').value, style: card.querySelector('[data-role=style]').value }); }
    case 'cancel': return run('race/cancel', { instance: d.i, horse: d.h });
    case 'pick': {
      const n = parseInt(d.n, 10), r = await api('betting/' + encodeURIComponent(betState.inst)); const bt = r.betTypes.find(t => t.type === betState.type);
      const i = betState.picks.indexOf(n); if (i >= 0) betState.picks.splice(i, 1); else if (betState.picks.length < bt.count) betState.picks.push(n); else { toast(`${bt.label}は${bt.count}頭までです`, true); return; }
      return render();
    }
    case 'clearpick': betState.picks = []; return render();
    case 'bet': {
      const j = await api('bet', { instance: betState.inst, type: betState.type, picks: betState.picks, amount: betState.amount });
      if (j.balance !== undefined) ME.balance = j.balance; toast(j.ok ? j.message : j.error, !j.ok); if (j.ok) betState.picks = []; return render();
    }
    case 'logout': await api('logout', {}); ME = null; return showLogin();
  }
}
app.addEventListener('click', e => { const el = e.target.closest('[data-act]'); if (el && !el.disabled) { e.preventDefault(); doAct(el).catch(x => { if (x.message !== 'login') toast(String(x.message || x), true); }); } });
app.addEventListener('change', e => {
  const t = e.target, role = t.dataset.role;
  if (role === 'bettype') { betState.type = t.value; betState.picks = []; render(); }
  else if (role === 'amount') { betState.amount = Math.max(100, parseInt(t.value, 10) || 100); }
  else if (role === 'horse') { const card = t.closest('.race'), r = raceIdx[card.dataset.inst], h = r && r.horses.find(x => x.id === t.value); if (h) card.querySelector('[data-role=style]').innerHTML = h.styles.map(s => `<option value="${s.style}" ${s.style === h.best ? 'selected' : ''}>${s.label}(${s.apt})</option>`).join(''); }
});


// ---------------------------------------------------------------- セール・売買
const PH = { PRESENT: '紹介中', BID: '競り中', RESULT: '結果' };
function pedTable(p) {
  if (!p || p.length < 14 || p.every(x => !x || x === '—')) return '';
  const c = i => `<td ${i >= 6 ? '' : i >= 2 ? 'rowspan="2"' : 'rowspan="4"'}>${esc(p[i] || '—')}</td>`;
  const rows = [];
  // p[0]=父 p[1]=母 p[2]=父父 p[3]=父母 p[4]=母父 p[5]=母母 p[6..13]=3代前
  for (let r = 0; r < 8; r++) rows.push(`<tr>${r % 4 === 0 ? c(r / 4) : ''}${r % 2 === 0 ? c(2 + r / 2) : ''}${c(6 + r)}</tr>`);
  return `<table class="ped">${rows.join('')}</table>`;
}
function wonList(p) { return (p.wonRaces || []).length ? `勝ち鞍: ${p.wonRaces.map(esc).join('、')}` : '重賞・指定レースの勝ちなし'; }
function horseInfo(hv) {
  if (!hv) return '';
  const sire = hv.sire || {}, dam = hv.dam || {};
  const sibs = hv.siblings || [];
  return `<div class="hinfo">
    <div class="small muted">${esc(hv.sexLabel)}${hv.age}歳 ・ ${esc(hv.coat)}${hv.lineage ? ' ・ 系統 ' + esc(hv.lineage) : ''} ・ 戦績 ${hv.record ? `${hv.record.wins}勝/${hv.record.runs}戦` : ''}${hv.record && hv.record.g1Wins ? ` G1 ${hv.record.g1Wins}勝` : ''}</div>
    ${hv.comments ? `<div class="comments">${hv.comments.map(c => `<div>${esc(c)}</div>`).join('')}</div>` : ''}
    <details open><summary>血統</summary>${pedTable(hv.pedigree)}
      <div class="small"><b>父 ${esc(sire.name)}</b> ${sire.known ? `(${sire.wins}勝/${sire.runs}戦)` : ''} ・ ${wonList(sire)}</div>
      <div class="small"><b>母 ${esc(dam.name)}</b> ${dam.known ? `(${dam.wins}勝/${dam.runs}戦)` : ''} ・ ${wonList(dam)}</div></details>
    <details><summary>きょうだい(${sibs.length})</summary>${sibs.length ? sibs.map(x => `<div class="small">${esc(x.name)} ${esc(x.sex)}${x.full ? '(全きょうだい)' : '(半きょうだい)'} ・ ${x.active ? '現役' : '引退'} ${x.wins}勝/${x.runs}戦${x.g1Wins ? ' G1 ' + x.g1Wins + '勝' : ''}</div>`).join('') : '<div class="small muted">記録のあるきょうだいはいません</div>'}</details>
    ${hv.offspring ? `<div class="small">産駒 ${hv.offspring.count}頭 ・ 産駒の勝ち ${hv.offspring.wins}勝(G1 ${hv.offspring.g1Wins}勝)</div>` : ''}</div>`;
}
function adviceHtml(a) { return a ? `<span class="adv-${a.level}"><b>適正 ${G(a.fair)}G</b>(妥当な幅 ${G(a.low)}〜${G(a.high)}G)・${esc(a.comment)}</span>` : ''; }
const dayTxt = t => { const d = new Date(t); return `${d.getMonth() + 1}/${d.getDate()} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`; };

async function vSales() {
  const j = await api('sales');
  fastMs = 0;
  const evs = j.items || [];
  const card = e => {
    const listing = e.state === 'LISTING';
    const when = listing ? `受付 あと${cd(e.receivingMs - j.now)}(開始 ${dayTxt(e.startMs)})` : e.state === 'RECEIVING' ? `搬入中 開始 あと${cd(e.startMs - j.now)}` : `セール中(${e.cur + 1}/${e.lotCount}頭目 ${esc(e.currentHorse)})`;
    const hs = e.myHorses || [];
    return `<div class="panel sale"><div class="row sb"><div><h3 style="margin:0">${esc(e.venueName)} <span class="chip ${e.state === 'AUCTION' ? 'ok' : listing ? 'warn' : ''}">${esc(e.stateLabel)}</span></h3><div class="small muted">${esc(e.condition)} ・ 出品 ${e.lotCount}頭${e.myLots ? `(うちあなた ${e.myLots}頭)` : ''}</div></div>
      <div class="small">${when}</div></div>
      <div class="row" style="margin-top:10px"><a class="btn pri" href="#/sale/${esc(e.id)}">${e.state === 'AUCTION' ? '会場に入る(入札する)' : '出品馬を見る'}</a></div>
      ${listing ? (hs.length ? `<div class="listbox" data-event="${esc(e.id)}"><div class="small muted" style="margin:10px 0 4px">この会場に出せるあなたの馬と、最低価格を決めてください。最低価格に届かなければ売れ残り、馬は戻ってきます。手数料は落札額の${j.commission ?? 5}%です。</div>
        <div class="row"><select data-role="salehorse">${hs.map(x => `<option value="${esc(x.horseId)}" data-fair="${x.fair}">${esc(x.name)}(${esc(x.sex)}${x.age}歳・適正${G(x.fair)}G)</option>`).join('')}</select>
        <input type="number" min="${e.minReserve}" step="10000" value="${hs[0].fair}" style="width:160px" data-role="advice" data-kind="sale" data-horse="${esc(hs[0].horseId)}" data-follow="salehorse" aria-label="最低価格">G
        <button class="btn pri" data-act="salelist" data-id="${esc(e.id)}">出品する</button></div><div class="small adv" style="margin-top:6px"></div></div>` : '<div class="small muted" style="margin-top:10px">この会場に出せるあなたの馬はいません</div>') : ''}</div>`;
  };
  shell('sales', 'セール', `${evs.length ? evs.map(card).join('') : '<div class="panel empty"><b>いま開催中・受付中のセールはありません</b>次のセールの予定は下の一覧です。</div>'}
    <div class="panel"><h3>セール会場と開催予定 <small>牧場レベル ${j.level}:${j.level ? '他人の馬の様子がコメントで分かります' : '牧場を建てると他人の馬の様子が分かります'}</small></h3>
    ${(j.venues || []).map(v => `<div class="row sb" style="padding:6px 0;border-top:1px dashed var(--line)"><div><b>${esc(v.name)}</b><div class="small muted">${esc(v.description)} ${esc(v.condition)}</div></div><div class="small">${esc(v.schedule)}<br>次回 ${v.nextStartMs > 0 ? dayTxt(v.nextStartMs) : '未定'}</div></div>`).join('') || '<div class="small muted">会場がありません</div>'}</div>`);
}

async function vSale(id) {
  const j = await api('sales/' + encodeURIComponent(id));
  if (j.error) { shell('sales', 'セール', `<div class="panel empty"><b>${esc(j.error)}</b><a href="#/sales">セール一覧へ</a></div>`); return; }
  const off = Date.now() - j.now;
  const lots = j.lots || [];
  const cur = j.state === 'AUCTION' ? lots[j.cur] : null;
  const sel = lots.find(l => l.horseId === lotSel) || cur || lots[0];
  fastMs = j.state === 'AUCTION' ? 1500 : j.state === 'DONE' || j.state === 'CANCELLED' ? 0 : 5000;
  const stat = l => l.status === 'SOLD' ? `<span class="chip ok">落札 ${G(l.soldPrice)}G</span>` : l.status === 'UNSOLD' ? '<span class="chip">売れ残り</span>' : l.status === 'WITHDRAWN' ? '<span class="chip">中止</span>' : (cur && l.no === cur.no ? '<span class="chip warn">競り中</span>' : '');
  const stage = cur ? `<div class="panel stage"><div class="row sb"><h3 style="margin:0">第${cur.no}番 ${esc(cur.name)} <span class="chip">${esc(cur.catLabel)}</span></h3><div class="small">${PH[j.phase] || ''} <b class="num">${cd(j.phaseEndMs - j.now)}</b></div></div>
      <div class="small muted">売り主 ${esc(cur.seller)}${cur.mine ? '(あなた)' : ''}</div>
      <div class="bidbox"><div><div class="small muted">現在の最高額</div><div class="big num">${cur.bid ? G(cur.bid) : '—'}<small>G</small></div><div class="small">${cur.bidder ? `${esc(cur.bidder)}${cur.leading ? '(あなた)' : ''}` : `開始 ${G(cur.startPrice)}G`} ・ ${cur.reserveMet ? '<span class="chip ok">最低価格に到達</span>' : '<span class="chip warn">最低価格に未到達</span>'}</div></div>
      ${j.phase === 'BID' && !cur.mine ? `<div><div class="small muted">次の入札は ${G(cur.minNext)}G から</div><div class="row"><button class="btn pri" data-act="bid" data-amt="${cur.minNext}" ${cur.leading ? 'disabled' : ''}>${G(cur.minNext)}Gで入札</button>
        <input type="number" min="${cur.minNext}" value="${Math.max(bidAmt, cur.minNext)}" style="width:160px" data-role="bidamt" aria-label="入札額">G<button class="btn" data-act="bid" data-custom="1">この額で入札</button></div>
        <div class="small muted">入札するとお金を預かり、上回られたら返します。所持金 ${G(j.balance)}G</div></div>` : j.phase === 'BID' ? '<div class="small muted">あなたの出品馬です(入札できません)</div>' : '<div class="small muted">競りの開始をお待ちください</div>'}</div></div>`
    : `<div class="panel"><h3>${esc(j.venueName)} <span class="chip">${esc(j.stateLabel)}</span></h3><div class="small">${j.state === 'LISTING' ? `出品受付 あと${cd(j.receivingMs - j.now)}。開始は ${dayTxt(j.startMs)} です。` : j.state === 'RECEIVING' ? `馬を会場へ搬入しています。開始 あと${cd(j.startMs - j.now)}` : j.state === 'DONE' ? `終了しました。落札 ${j.soldCount}頭 / 合計 ${G(j.soldTotal)}G` : esc(j.cancelReason)}</div></div>`;
  shell('sales', esc(j.venueName), `<div class="row" style="margin-bottom:10px"><a href="#/sales">← セール一覧</a><span class="small muted">${esc(j.condition)}</span></div>${stage}
    <div class="grid g2" style="margin-top:16px"><div class="panel"><h3>出品馬(${lots.length}頭)</h3>${lots.map(l => `<div class="lotrow ${sel && sel.horseId === l.horseId ? 'on' : ''}" data-act="lotsel" data-id="${esc(l.horseId)}"><span class="num">${l.no}</span><b>${esc(l.name)}</b><span class="small muted">${esc(l.catLabel)}${l.mine ? '・あなた' : ''}</span><span style="margin-left:auto" class="small">${l.bid ? G(l.bid) + 'G' : ''} ${stat(l)}</span></div>`).join('') || '<div class="small muted">まだ出品がありません</div>'}</div>
      <div class="panel"><h3>${sel ? esc(sel.name) : '馬の情報'} <small>牧場レベル${j.level}</small></h3>${sel ? `${sel.mine ? `<div class="small">最低価格 ${G(sel.reserve)}G ${sel.advice ? '・ ' + adviceHtml(sel.advice) : ''}</div>` : ''}${horseInfo(sel.horse)}
      ${sel.mine && j.state === 'LISTING' ? `<div class="row" style="margin-top:8px"><button class="btn" data-act="salewithdraw" data-id="${esc(j.id)}" data-h="${esc(sel.horseId)}">出品を取り下げる</button></div>` : ''}` : '<div class="small muted">馬を選ぶと詳しい情報が出ます</div>'}</div></div>`);
}

async function vMarket() {
  const j = await api('market');
  fastMs = 0;
  const cats = [['', 'すべて'], ['FOAL', '幼駒'], ['RACER', '競走馬'], ['STALLION', '牡馬(種牡馬)'], ['MARE', '繁殖牝馬']];
  const lvl = x => x.priceLevel <= -1 ? '<span class="chip ok">相場より安い</span>' : x.priceLevel >= 1 ? '<span class="chip warn">相場より高め</span>' : '<span class="chip">相場どおり</span>';
  const buy = (j.open || []).filter(x => !marketCat || x.cat === marketCat);
  const buyHtml = buy.map(x => `<div class="panel mk"><div class="row sb"><div><h3 style="margin:0">${esc(x.name)} <span class="chip">${esc(x.catLabel)}</span> ${x.forMe ? '<span class="chip G3">あなた限定</span>' : ''}</h3><div class="small muted">売り主 ${esc(x.seller)} ・ 掲載あと${cd(x.expiresMs - j.now)}</div></div>
      <div style="text-align:right"><div class="big num">${G(x.price)}<small>G</small></div><div class="small">${lvl(x)} <span class="muted">相場 ${G(x.fair)}G</span></div></div></div>
      <details style="margin-top:8px"><summary>血統・きょうだい・様子を見る</summary>${horseInfo(x.horse)}</details>
      <div class="row" style="margin-top:8px"><button class="btn pri" data-act="mbuy" data-id="${esc(x.id)}" data-n="${esc(x.name)}" data-p="${x.price}">購入する</button></div></div>`).join('') || '<div class="panel empty"><b>買える馬がいません</b>出品されるとここに並びます。</div>';
  const myHs = j.myHorses || [];
  const sellHtml = `<div class="panel"><h3>馬を売る <small>手数料は売値の${j.commissionPct}%。売れたらお知らせします</small></h3>
    ${myHs.length ? `<div class="row"><select data-role="mkhorse">${myHs.map(x => `<option value="${esc(x.horseId)}" ${x.busy ? 'disabled' : ''}>${esc(x.name)}(${esc(x.catLabel)}・相場${G(x.fair)}G)${x.busy ? ' ※移動中・登録中' : ''}</option>`).join('')}</select>
      <input type="number" min="10000" step="10000" value="${myHs[0].fair}" style="width:160px" data-role="advice" data-kind="market" data-horse="${esc(myHs[0].horseId)}" data-follow="mkhorse" id="mk-price" aria-label="売値">G</div>
      <div class="small adv" style="margin-top:6px"></div>
      <div class="row" style="margin-top:8px"><input id="mk-buyers" placeholder="特定の人にだけ売る場合: プレイヤー名(カンマ区切り。空なら誰でも)" style="min-width:300px;flex:1"><input type="number" id="mk-hours" min="1" max="720" placeholder="掲載時間(時間)" style="width:130px"><button class="btn pri" data-act="mlist">出品する</button></div>`
      : '<div class="small muted">売れる馬がいません(出品中・亡くなった馬・セン馬の引退馬は出せません)</div>'}
    ${(j.mine || []).length ? '<h3 style="margin-top:16px">あなたの出品</h3>' + j.mine.map(x => `<div class="row sb" style="padding:6px 0;border-top:1px dashed var(--line)"><div><b>${esc(x.name)}</b> ${G(x.price)}G ${x.restricted ? `<span class="chip G3">限定: ${esc((x.buyerNames || []).join('、'))}</span>` : ''}<div class="small muted">${x.advice ? adviceHtml(x.advice) : ''} ・ あと${cd(x.expiresMs - j.now)}</div></div>
      <div class="row"><button class="btn sm" data-act="mreprice" data-id="${esc(x.id)}" data-p="${x.price}">値段を変える</button><button class="btn sm" data-act="mcancel" data-id="${esc(x.id)}">取り下げる</button></div></div>`).join('') : ''}</div>`;
  const st = j.stats || {};
  const statHtml = `<div class="panel"><h3>相場 <small>直近に成立した値段の平均</small></h3><table class="ptab"><tr><th>区分</th><th>成立</th><th>平均</th><th>販売中</th><th>最安</th></tr>${Object.values(st).map(x => `<tr><td>${esc(x.label)}</td><td class="num">${x.sold}件</td><td class="num">${x.sold ? G(x.avgSold) + 'G' : '—'}</td><td class="num">${x.open}件</td><td class="num">${x.open ? G(x.lowest) + 'G' : '—'}</td></tr>`).join('')}</table></div>`;
  const hist = (j.history || []).map(x => `<div class="row sb small" style="padding:5px 0;border-top:1px dashed var(--line)"><span>${dayTxt(x.soldMs)} <b>${esc(x.name)}</b> ${x.mine ? '→ ' + esc(x.buyer) + ' に売却' : '← ' + esc(x.seller) + ' から購入'}</span><b class="num">${G(x.soldPrice)}G</b></div>`).join('') || '<div class="small muted">取引の履歴はまだありません</div>';
  const body = marketTab === 'buy' ? `<div class="tabs">${cats.map(([k, l]) => `<button class="${marketCat === k ? 'on' : ''}" data-act="mcat" data-v="${k}">${l}</button>`).join('')}</div>${buyHtml}` : marketTab === 'sell' ? sellHtml : `${statHtml}<div class="panel"><h3>取引の履歴</h3>${hist}</div>`;
  shell('market', '売買サイト', `<div class="tabs">${[['buy', '買う'], ['sell', '売る'], ['info', '相場・履歴']].map(([k, l]) => `<button class="${marketTab === k ? 'on' : ''}" data-act="mtab" data-v="${k}">${l}</button>`).join('')}</div><div class="small muted" style="margin-bottom:10px">他人の馬の能力は見えません。牧場レベル(${j.level})に応じた様子のコメントと、血統・きょうだい・両親の勝ち鞍を手がかりにしてください。</div>${body}`);
}

// 値付けのコメント(入力するたびに問い合わせる)
let advTimer = null;
document.addEventListener('input', e => {
  const t = e.target; if (!t.dataset || t.dataset.role !== 'advice') return;
  clearTimeout(advTimer);
  advTimer = setTimeout(async () => {
    const box = t.closest('.panel, .listbox') ? (t.closest('.listbox') || t.closest('.panel')).querySelector('.adv') : null; if (!box) return;
    let horse = t.dataset.horse;
    if (t.dataset.follow) { const sel = t.parentElement.querySelector('[data-role=' + t.dataset.follow + ']'); if (sel) horse = sel.value; }
    const price = parseInt(t.value, 10); if (!price || price < 1) return;
    const a = await api(`advice?kind=${t.dataset.kind}&horseId=${encodeURIComponent(horse)}&price=${price}`);
    if (a.comment) box.innerHTML = adviceHtml(a) + (a.breakdown ? ` <span class="muted">(能力${a.breakdown.ability}・戦績${a.breakdown.race}・血統${a.breakdown.pedigree}・きょうだい${a.breakdown.siblings}・産駒${a.breakdown.offspring})</span>` : '');
  }, 350);
});
document.addEventListener('change', e => {
  const t = e.target; if (!t.dataset || (t.dataset.role !== 'salehorse' && t.dataset.role !== 'mkhorse')) return;
  const price = t.parentElement.querySelector('[data-role=advice]'); const opt = t.selectedOptions[0];
  if (price && opt && opt.dataset.fair) price.value = opt.dataset.fair;
  else if (price) { const f = (opt.textContent.match(/相場([\d,]+)G/) || [])[1]; if (f) price.value = f.replace(/,/g, ''); }
  if (price) price.dispatchEvent(new Event('input', { bubbles: true }));
});

// ---------------------------------------------------------------- 生産牧場
const LV_NAMES = ['初対面', '顔なじみ', '常連', 'お得意様', '親友', '盟友'];
function friendBar(x) {
  const pct = x.nextAt > 0 ? Math.min(100, Math.round(x.points / x.nextAt * 100)) : 100;
  return `<div class="small"><b>友好度 ${esc(x.levelLabel)}</b> <span class="muted">${x.points}${x.nextAt > 0 ? ' / ' + x.nextAt : ' (最高)'}</span></div><div class="meter"><i style="width:${pct}%"></i></div>`;
}
async function vFarms() {
  farmMsg = null;
  const j = await api('farms');
  fastMs = 0;
  const cards = (j.items || []).map(x => `<div class="panel mk"><div class="row sb"><div><h3 style="margin:0"><a href="#/pfarm/${encodeURIComponent(x.id)}">${esc(x.ranchName || x.name)}</a></h3>
      <div class="small muted">牧場主 ${esc(x.name)} ・ ${esc(x.wealthLabel)} ・ ${esc(x.eyeLabel)}</div></div>
      <div style="text-align:right" class="small">幼駒 ${x.counts.FOAL} ・ 競走馬 ${x.counts.RACER} ・ 牡馬 ${x.counts.STALLION} ・ 繁殖牝馬 ${x.counts.MARE}<div class="muted">合計 ${x.total}/${x.cap}頭</div></div></div>
      <div class="small" style="margin-top:6px">${(x.likes || []).map(l => `<span class="chip">${esc(l)}</span>`).join(' ') || '<span class="muted">好みは特にありません</span>'}</div>
      <div style="margin-top:8px">${friendBar(x)}</div>
      <div class="small muted" style="margin-top:4px">${x.discountPct > 0 ? `種付け料 ${x.discountPct}%引き ・ ` : ''}${x.site ? `場所 ${esc(x.site.dim.replace('minecraft:', ''))} ${x.site.x}, ${x.site.y}, ${x.site.z}${x.site.built ? '' : '(建築中)'}` : '建物はまだありません'}</div></div>`).join('');
  shell('farms', '生産牧場', `<div class="small muted" style="margin-bottom:10px">生産牧場は幼駒・牡馬・繁殖牝馬を育ててセールや売買サイトに出す牧場です。仲良くなると種付け料を負けてくれたり、売りに出していない馬を譲ってくれます(頼み込みはマイクラの1日に${j.negoPerDay}回まで・今日は残り${j.negoLeft}回)。馬の能力は見えません。あなたの牧場レベル(${j.level})に応じた様子のコメントを手がかりにしてください。</div>${cards || '<div class="panel empty"><b>生産牧場はまだありません</b>管理者が作ると、ここに並びます。</div>'}`);
}
async function vPFarm(id) {
  const j = await api('farms/' + encodeURIComponent(id));
  if (j.error) { shell('farms', '生産牧場', `<div class="panel empty"><b>${esc(j.error)}</b><a href="#/farms">牧場一覧へ</a></div>`); return; }
  fastMs = 0;
  const cats = [['', 'すべて'], ['FOAL', '幼駒'], ['RACER', '競走馬'], ['STALLION', '牡馬(種牡馬)'], ['MARE', '繁殖牝馬']];
  const hs = (j.horses || []).filter(x => !farmCat || x.cat === farmCat);
  const msg = farmMsg ? `<div class="panel ${farmMsg.ok ? '' : 'empty'}"><b>${esc(farmMsg.text)}</b></div>` : '';
  const rows = hs.map(x => {
    const act = x.quote ? `<button class="btn pri" data-act="fnego" data-q="1" data-farm="${esc(j.id)}" data-id="${esc(x.id)}" data-n="${esc(x.name)}" data-p="${x.quote}">提示の${G(x.quote)}Gで買う</button>`
      : x.canAsk ? `<button class="btn" data-act="fnego" data-farm="${esc(j.id)}" data-id="${esc(x.id)}" data-n="${esc(x.name)}" data-p="${Math.round(x.fair / 10) * 10}">頼み込む</button>`
      : x.status === '交渉できる' ? `<span class="small muted">友好度「${esc(x.needLabel)}」以上で頼めます</span>` : `<span class="small muted">${esc(x.status)}</span>`;
    const stud = x.studFee !== undefined ? `<div class="small">種付け料 <b>${G(x.studFee)}G</b>${x.studFee < x.studFeeBase ? `<span class="muted">(通常 ${G(x.studFeeBase)}G)</span>` : ''}${x.studNote ? ` ・ <span class="muted">${esc(x.studNote)}</span>` : ''}${x.vip ? ' <span class="chip G3">名馬</span>' : ''}</div>` : '';
    return `<div class="panel mk"><div class="row sb"><div><h3 style="margin:0">${esc(x.name)} <span class="chip">${esc(x.catLabel)}</span></h3><div class="small muted">${esc(x.sexLabel)}${x.age}歳 ・ 相場 ${G(x.fair)}G</div></div><div style="text-align:right">${act}</div></div>${stud}
      <details style="margin-top:8px"><summary>血統・きょうだい・様子を見る</summary>${horseInfo(x)}</details></div>`;
  }).join('') || '<div class="panel empty"><b>該当する馬がいません</b></div>';
  shell('farms', esc(j.ranchName || j.name), `<div class="row" style="margin-bottom:10px"><a href="#/farms">← 牧場一覧</a><span class="small muted">牧場主 ${esc(j.name)} ・ ${esc(j.wealthLabel)} ・ ${esc(j.eyeLabel)}</span></div>
    <div class="panel"><div class="small">${(j.likes || []).map(l => `<span class="chip">${esc(l)}</span>`).join(' ') || '好みは特にありません'}</div><div style="margin-top:8px">${friendBar(j)}</div>
      <div class="small muted" style="margin-top:4px">頼み込み 今日はあと${j.negoLeft}/${j.negoPerDay}回(あと${cd(j.negoResetMs)}で戻ります) ・ 所持金 ${G(j.balance)}G ・ あなたの牧場レベル ${j.playerLevel}</div></div>${msg}
    <div class="tabs">${cats.map(([k, l]) => `<button class="${farmCat === k ? 'on' : ''}" data-act="fcat" data-v="${k}">${l}</button>`).join('')}</div>${rows}`);
}


// ---------------------------------------------------------------- 観戦(順位 + 実況をリアルタイム表示)
let watchLoop = null;
function watchPos(h, simT, fps) {
  const f = Math.max(0, simT * fps), i = Math.floor(f), a = Math.min(h.pos.length - 1, i), b = Math.min(h.pos.length - 1, a + 1), k = Math.min(1, f - i);
  return (h.pos[a] + (h.pos[b] - h.pos[a]) * k) / 10;
}
async function vWatch(inst) {
  clearInterval(watchLoop); fastMs = 600000;
  const back = '<p class="small"><a href="#/races">← 出走・開催中のレース</a></p>';
  const j = await api('watch/' + encodeURIComponent(inst));
  if (j.error) {
    shell('races', '実況', `${back}<div class="panel empty"><b>${esc(j.error)}</b>レースが始まると、ここに順位と実況がリアルタイムで出ます。<br><button class="btn" onclick="render()">もう一度確認</button></div>`);
    if (/まだ始まっていません/.test(j.error)) { fastMs = 3000; }
    return;
  }
  const start = j.elapsedMs > j.horses.reduce((m, h) => Math.max(m, h.finish), 0) * 1000 + 15000 ? Date.now() : Date.now() - j.elapsedMs;
  const total = j.horses.reduce((m, h) => Math.max(m, h.finish), 0);
  shell('races', esc(j.race), `${back}
  <div class="panel"><div class="row sb"><b id="w-state"></b><span class="small muted">${j.distance}m ・ ${j.horses.length}頭</span></div>
  <div id="w-bc" style="margin-bottom:14px"></div>
  <div class="watch"><div><h3 style="margin-bottom:6px">いまの順位</h3><div id="w-order" class="worder"></div></div>
  <div><h3 style="margin-bottom:6px">実況</h3><div id="w-feed" class="wfeed" aria-live="polite"></div></div></div></div>`);
  let shown = 0;
  // 放送風のトラッキング(順位帯+先頭集団を追うカメラ+全景バー)
  if (window.KeibaBroadcast && j.horses.every(h => h.pos && h.pos.length)) { const bcEl = $('#w-bc'); const bc = KeibaBroadcast.mount(bcEl, j, () => (Date.now() - start) / 1000); bcEl._bc = bc; }
  const feed = $('#w-feed'), ord = $('#w-order'), st = $('#w-state');
  const tickW = () => {
    if (!location.hash.startsWith('#/watch/') || !feed.isConnected) { clearInterval(watchLoop); return; }
    const t = Math.max(0, (Date.now() - start) / 1000), sim = t / j.timeScale;
    const rows = j.horses.map(h => { const fin = t >= h.finish; return { h, fin, p: fin ? j.distance : Math.min(j.distance, watchPos(h, sim, j.fps)) }; });
    rows.sort((a, b) => a.fin && b.fin ? a.h.finish - b.h.finish : a.fin !== b.fin ? (a.fin ? -1 : 1) : b.p - a.p);
    const lead = rows[0].p;
    ord.innerHTML = rows.map((r, i) => `<div class="wrow ${r.fin ? 'fin' : ''}"><span class="rk num">${i + 1}</span><span class="gate g${r.h.gate}">${r.h.number}</span><span class="wn">${esc(r.h.name)}<small class="muted"> ${esc(r.h.style)}</small></span><span class="wb"><i style="width:${(r.p / j.distance * 100).toFixed(1)}%"></i></span><span class="wm num">${r.fin ? 'ゴール' : i === 0 ? `残り${Math.max(0, Math.round(j.distance - r.p))}m` : `${((lead - r.p) / 2.4).toFixed(1)}馬身`}</span></div>`).join('');
    st.textContent = t < 0.5 ? 'スタート!' : t >= total ? 'レース終了' : `残り${Math.max(0, Math.round(j.distance - lead))}m`;
    const ls = j.commentary.filter(l => l.t <= t);
    if (ls.length !== shown) {
      shown = ls.length;
      feed.innerHTML = ls.slice(-40).reverse().map((l, i) => `<p class="${l.emphasis ? 'em' : ''} ${l.kind === 1 ? 'ord' : ''} ${i === 0 ? 'new' : ''}">${esc(l.text)}</p>`).join('');
    }
    if (t > total + 30) clearInterval(watchLoop);
  };
  tickW(); watchLoop = setInterval(tickW, 200);
}

// ---------------------------------------------------------------- router
async function render() {
  if (!ME) return;
  fastMs = 0;
  const [route, arg] = location.hash.replace(/^#\//, '').split('/');
  try {
    ME = Object.assign(ME, await api('me'));
    switch (route) {
      case 'stable': await vStable(); break; case 'horse': await vHorse(decodeURIComponent(arg || '')); break; case 'races': await vRaces(); break;
      case 'watch': await vWatch(decodeURIComponent(arg || '')); break; case 'bet': await vBet(arg ? decodeURIComponent(arg) : ''); break; case 'breeding': await vBreeding(); break; case 'farm': await vFarm(); break; case 'shop': await vShop(); break; case 'exchange': await vExchange(); break; case 'livery': await vLivery(); break;
      case 'sales': await vSales(); break; case 'sale': await vSale(decodeURIComponent(arg || '')); break; case 'market': await vMarket(); break; case 'farms': await vFarms(); break; case 'pfarm': await vPFarm(decodeURIComponent(arg || '')); break;
      case 'black': await vBlack(); break; case 'results': await vResults(); break; case 'settings': await vSettings(); break; case 'paper': await vPaper(); break; case 'stocks': await vStocks(); break; case 'tipsters': await vTipsters(); break; case 'company': await vCompany(); break; case 'docs': await vDocs(); break; default: await vHome();
    }
  } catch (x) { if (x.message !== 'login') { app.innerHTML = `<div class="main"><div class="panel empty"><b>読み込めませんでした</b>${esc(x.message || x)}<br><button class="btn" onclick="location.reload()">再読み込み</button></div></div>`; } }
  refreshAt = Date.now() + (fastMs || 15000);
}
function tick() {
  const now = Date.now(); let zero = false;
  document.querySelectorAll('.cd[data-end]').forEach(el => { const left = el.dataset.end - now; el.textContent = ms(left); if (left <= 0 && !el.dataset.z) { el.dataset.z = 1; zero = true; } });
  const typing = /INPUT|SELECT|TEXTAREA/.test((document.activeElement || {}).tagName || '');
  if ((zero && now > refreshAt - 12000) || now > refreshAt) { if (!typing && !document.hidden) render(); else refreshAt = now + 5000; }
}
window.addEventListener('hashchange', () => { window.scrollTo(0, 0); render(); });
async function boot() {
  const r = await fetch('/my/api/me'); 
  if (r.status === 401) { showLogin(); return; }
  ME = await r.json(); clearInterval(timer); timer = setInterval(tick, 1000); render();
}
boot();
})();
