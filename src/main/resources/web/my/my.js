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
  mail: 'M3 6h18v12H3zM3 7l9 6 9-6',
  bill: 'M6 3h12v18l-3-2-3 2-3-2-3 2zM9 8h6M9 12h6',
  set: 'M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6zM19 12l2-1-1-3-2 .5-1.5-1.5.5-2-3-1-1 2h-2l-1-2-3 1 .5 2L5.5 8.5 3.5 8l-1 3 2 1v2l-2 1 1 3 2-.5 1.5 1.5-.5 2 3 1 1-2h2l1 2 3-1-.5-2 1.5-1.5 2 .5 1-3-2-1z'
};
const NAV_BLACK = ['black', '闇市', 'mask'];
// 3つめ=アイコン名(web/icons.css の名前)
const NAV = [['home', 'ホーム', 'home'], ['stable', '厩舎', 'horse'], ['races', '出走', 'flag'], ['custom', 'カスタムレース', 'swap'], ['bet', '馬券', 'ticket'], ['betlog', '馬券履歴', 'ticket'], ['lookup', 'ユーザー・馬を探す', 'people'], ['breeding', '種付け', 'dna'], ['sales', 'セール', 'gavel'], ['market', '売買', 'market'], ['farms', '生産', 'tower'], ['syndicate', 'シンジケート', 'people'], ['quests', 'クエスト', 'scroll'], ['badges', 'バッジ', 'medal'], ['letters', 'ファンレター', 'mail'], ['invoices', '請求書', 'receipt'], ['farm', '牧場', 'farm'], ['exchange', '換金所', 'coin'], ['bank', '銀行', 'building'], ['gang', '組織', 'people'], ['stocks', '株', 'chart'], ['tipsters', '勝負師', 'crystal'], ['jobs', 'ジョブ', 'briefcase'], ['company', '上場', 'building'], ['shop', 'ショップ', 'bag'], ['livery', '勝負服', 'j_jockey'], ['results', '結果', 'trophy'], ['settings', '設定', 'gear'], ['paper', 'ターフスポーツ', 'newspaper'], ['docs', 'マイページドキュメント', 'book']];
// スキルのアイコン: 属性(効果の種類)で絵と色、レア度で枠が変わる
const TR_IC = { SPEED: 't_speed', STAMINA: 't_stamina', POWER: 't_power', WIT: 't_wit', FLEX: 't_flex', REST: 't_rest' };
const GEAR_IC = { SHOE_TURF: 'g_turf', SHOE_DIRT: 'g_dirt', SHOE_WET: 'g_wet', BIT: 'g_bit', SADDLE: 'g_saddle', LIGHT_SHOE: 'g_shoe', HEAVY_SHOE: 'g_shoe', SNAFFLE: 'g_bit', RACING_SADDLE: 'g_saddle', BLINKERS: 'g_face', HOOD: 'g_face', SHADOW_ROLL: 'g_face', BANDAGE: 'g_leg', PROTECTOR: 'g_leg', COOLING_BOOTS: 'g_leg', BLANKET: 'g_body', GIRTH: 'g_body', NUMBER_CLOTH: 'g_body', CHARM_LUCK: 'g_charm', BELL: 'g_charm' };
const fdIc = i => i && i.icon ? `<span class="fd-ic" data-i="${esc(i.icon)}">${KI(i.icon)}</span>` : '';
const SK_LABEL = { sk_speed: '速度', sk_accel: '加速', sk_recover: '回復', sk_lane: '進路', sk_start: 'スタート', sk_calm: '折り合い', sk_debuff: '妨害', sk_stat: '能力アップ' };
const skIc = s => `<span class="sk-ic ${esc(s.rarity || 'NORMAL')}" data-k="${esc(s.icon || 'sk_stat')}" title="${esc(SK_LABEL[s.icon] || 'スキル')}${s.rarity === 'UNIQUE' ? '・固有' : s.rarity === 'RARE' ? '・レア' : ''}">${KI(s.icon || 'sk_stat')}</span>`;
const skLegend = () => `<div class="sk-legend">${Object.keys(SK_LABEL).map(k => `<span>${skIc({ icon: k })}${SK_LABEL[k]}</span>`).join('')}<span class="small muted">枠: 金=レア・虹=固有</span></div>`;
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
const jpOn = r => !!(r && r.jp && r.jp.on);
const jpBanner = (jp, big) => !jp || !jp.on ? '' : `<div class="jp-banner${big ? ' big' : ''}"><div class="jp-lead"><span class="jp-mark">◆</span> キャリーオーバー　${esc(jp.typeLabel)}の的中者で山分け</div><div class="jp-pot"><small>ジャックポット</small><b>${esc(jp.potText)}</b></div><div class="jp-sub">${jp.carried > 0 ? `<span class="jp-chain">${jp.carried}回持ち越し中</span>` : `<span>初回の元手 ${esc(jp.seedText)}</span>`}${big ? `<span>1着賞金 ${esc(jp.prizeText)}</span>` : ''}${big && jp.hits > 0 ? `<span>これまでの最高額 ${esc(jp.biggestText)}</span>` : ''}${big && jp.lastHitMs > 0 ? `<span>前回の的中 ${esc(jp.lastHitText)}(${(jp.lastHitNames || []).map(esc).join('・')})</span>` : ''}</div></div>`;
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
function ugBanner() {
  const e = ME && ME.ugev; if (!e) return '';
  if (!fastMs || fastMs > 8000) fastMs = 8000;
  const tone = { RAID: 'raid', SEIZE: 'tax', GANG: 'gang', INFORMANT: 'inf', TYCOON: 'tyc', BROKER: 'brk', ORGANIZER: 'org' }[e.kind] || 'raid';
  const detail = e.kind === 'RAID' ? '地下の馬券・出走登録は止まっています(手を回した人は除く)'
    : e.kind === 'SEIZE' ? `対象レースの払戻から ${e.seizePct}% が特捜に押収されます` : e.kind === 'GANG' ? `対象レースの賞金の ${e.gangPct}% を持っていかれます`
    : e.kind === 'ORGANIZER' ? (e.host && e.host.can ? `お金を払えば、地下の悪魔の侵略をいますぐ開催できます(1日${e.host.limit}回まで)` : esc((e.host && e.host.why) || '')) : e.kind === 'BROKER' ? `闇市の品が ${e.discountPct}% 引き` : e.kind === 'TYCOON' ? `優勝馬の馬主に祝儀 ${esc(e.bonusText)}` : (e.tipBought ? '' : '対象レースの有力馬を教えてくれます');
  const btn = e.canBribe ? `<button class="btn pri" data-act="ugbribe">手を回す(${esc(e.bribeText || '')})</button>` : e.bribed ? '<span class="chip ok">手を回し済み</span>' : '';
  const btnH = e.kind === 'ORGANIZER' && e.host && e.host.can ? `<button class="btn pri" data-act="worldhost">侵略を開催する(${esc(e.host.feeText || '')})</button>` : '';
  const btn2 = e.canBuyTip ? `<button class="btn pri" data-act="ugtip">情報を買う(${esc(e.tipText || '')})</button>` : '';
  const tip = e.tipBought ? `<div class="ugtip">${e.tip ? esc(e.tip) : '出走表が決まるまでお待ちください。決まるとここに表示されます。'}</div>` : '';
  return `<div class="ugev ${tone}" role="status"><span class="ugi">${esc(e.icon)}</span><div class="ugt"><b>${esc(e.label)}${e.race ? `<small>「${esc(e.race)}」</small>` : ''}</b><span>${esc(e.headline)}</span><span class="ugd">${detail}</span>${tip}</div><div class="ugr"><span class="cd" data-end="${Date.now() + e.remainingMs}">${ms(e.remainingMs)}</span>${btn}${btn2}${btnH}</div></div>`;
}
// 世界イベントのバナー(ホームは大きく、ほかの画面は細く)
function worldBanner(big) {
  const w = ME && ME.world; if (!w || !w.enabled) return '';
  const a = w.active, n = w.next;
  if (!a && !n) return '';
  if (!fastMs || fastMs > 20000) fastMs = 20000;
  if (a) {
    const left = Math.max(0, a.remainingMs - (Date.now() - (ME._at || Date.now())));
    const lines = (a.lines || []).map(x => `<li>${esc(x)}</li>`).join('');
    const by = a.mode === 'player' ? `${esc(a.byName || 'だれか')}が闇開催人に頼んで開催` : a.mode === 'admin' ? '管理者が開催' : a.mode === 'reserved' ? '予約どおりに開催' : '自動で開催';
    return `<div class="wev ${a.kind.toLowerCase()}${big ? ' big' : ''}" style="--wc:${esc(a.color)}" role="status"><span class="wi">${esc(a.icon)}</span><div class="wt"><b>開催中: ${esc(a.label)}</b><span class="ws">${esc(a.summary)}${big ? '' : ''}</span>${big ? `<ul class="wl">${lines}</ul><span class="wby">${by}</span>` : ''}</div><div class="wr"><span>残り <span class="cd" data-end="${Date.now() + left}">${ms(left)}</span></span>${a.kind === 'INVASION' && a.invaded ? `<span class="wby">これまでに${a.invaded}頭が侵略</span>` : ''}</div></div>`;
  }
  const inMs = Math.max(0, n.inMs - (Date.now() - (ME._at || Date.now())));
  return `<div class="wev next${big ? ' big' : ''}" style="--wc:${esc(n.color)}" role="status"><span class="wi">${esc(n.icon)}</span><div class="wt"><b>開催予定: ${esc(n.label)}</b><span class="ws">もうすぐ始まります。準備はいいですか</span></div><div class="wr"><span>開始まで <span class="cd" data-end="${Date.now() + inMs}">${ms(inMs)}</span></span></div></div>`;
}
function bcBanner() {
  const seen = bcSeen();
  return (ME.announce || []).filter(a => !seen.includes(a.id)).map(a => `<div class="bcast ${esc(a.kind)}" role="status"><span class="bk">${esc(BC_KIND[a.kind] || 'お知らせ')}</span><div class="bt">${a.title ? `<b>${esc(a.title)}</b> ` : ''}${esc(a.text).replace(/\n/g, '<br>')}</div><button class="x" data-bc="${a.id}" aria-label="閉じる">×</button></div>`).join('');
}
document.addEventListener('click', e => {
  const gh = e.target.closest && e.target.closest('.rail .grp > .gh');
  if (gh) { const g = gh.parentElement, set = navOpenSet(), n = g.dataset.g; const o = !g.classList.contains('open'); g.classList.toggle('open', o); gh.setAttribute('aria-expanded', o); if (o) set.add(n); else set.delete(n); navSave(set); return; }
  const b = e.target.closest && e.target.closest('[data-bc]');
  if (!b) return;
  try { const s = bcSeen(); s.push(+b.dataset.bc); localStorage.setItem('keiba.bc.seen', JSON.stringify(s.slice(-100))); } catch (x) { }
  b.closest('.bcast').remove();
});
const NAV_GROUPS = [
  ['', null, ['home']],
  ['育成・出走', 'flag', ['stable', 'races', 'custom', 'bet', 'betlog', 'results', 'livery']],
  ['繁殖・売買', 'gavel', ['breeding', 'sales', 'market', 'farms', 'syndicate', 'lookup']],
  ['牧場', 'farm', ['farm']],
  ['ジョブ', 'briefcase', ['jobs']],
  ['お金・まち', 'coin', ['exchange', 'bank', 'gang', 'stocks', 'company', 'shop', 'black', 'tipsters']],
  ['記録・連絡', 'list', ['quests', 'badges', 'letters', 'invoices']],
  ['読みもの', 'book', ['paper', 'docs']],
  ['', null, ['settings']]
];
function navOpenSet() { try { return new Set(JSON.parse(localStorage.getItem('keiba.nav.open') || '[]')); } catch (e) { return new Set(); } }
function navSave(set) { try { localStorage.setItem('keiba.nav.open', JSON.stringify([...set])); } catch (e) { } }
function shell(route, title, body) {
  const all = ME && ME.blackEver ? NAV.concat([NAV_BLACK]) : NAV;
  const by = {}; all.forEach(n => { by[n[0]] = n; });
  const opened = navOpenSet();
  const item = ([r, l, ic]) => `<a class="nav ${route === r ? 'on' : ''}" href="#/${r}" data-r="${r}"><span class="nic">${KI(ic)}</span><span>${l.replace('マイページドキュメント', 'マイページ<br>ドキュメント')}</span>${(r === 'letters' && ME.lettersUnread > 0) || (r === 'invoices' && ME.invoicesPending > 0) ? '<i class="nbang">!</i>' : ''}</a>`;
  const prevScroll = (document.querySelector('.rail .navs') || {}).scrollTop || 0;
  const nav = '<div class="navs">' + NAV_GROUPS.map(([gn, gic, ids]) => {
    const items = ids.filter(r => by[r]).map(r => by[r]);
    if (!items.length) return '';
    if (!gn) return `<div class="grp solo open"><div class="gb"><div class="gi">${items.map(item).join('')}</div></div></div>`;
    const has = items.some(n => n[0] === route), open = has || opened.has(gn);
    const bang = items.some(n => (n[0] === 'letters' && ME.lettersUnread > 0) || (n[0] === 'invoices' && ME.invoicesPending > 0));
    return `<div class="grp ${open ? 'open' : ''} ${has ? 'has-on' : ''}" data-g="${gn}"><button type="button" class="gh" aria-expanded="${open}"><span class="gn">${KI(gic, 'gicon')}${gn}</span>${bang ? '<i class="nbang" style="position:static">!</i>' : ''}<i class="gc">${items.length}</i><span class="gv"></span></button><div class="gb"><div class="gi">${items.map(item).join('')}</div></div></div>`;
  }).join('') + '</div>';
  app.innerHTML = `<div class="shell"><aside class="rail"><div class="brand"><b>マイ厩舎</b><span>競馬MOD</span></div>${nav}<div class="who"><b>${esc(ME.name)}</b>Minecraft ID</div></aside>
  <main class="main">${ugBanner()}${worldBanner(route === 'home')}${bcBanner()}<div class="topbar"><h2>${title}</h2><div class="purse" title="所持金"><b class="num">${G(ME.balance)}</b><span>G</span></div></div>${body}</main></div>`;
  { const nv = document.querySelector('.rail .navs'); if (nv) { nv.style.scrollBehavior = 'auto'; nv.scrollTop = prevScroll; const on = nv.querySelector('a.nav.on'); if (on) { const r = on.getBoundingClientRect(), q = nv.getBoundingClientRect(); if (r.top < q.top || r.bottom > q.bottom) nv.scrollTop += (r.top - q.top) - q.height / 3; } nv.style.scrollBehavior = ''; } }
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
    <div><div class="panel"><h3>発売中のレース</h3>${bl.length ? bl.map(r => `<div class="row sb${jpOn(r) ? ' jp-line' : ''}" style="padding:7px 0;border-top:1px dashed var(--line)"><div>${gradeChip(r.grade, r.gradeLabel)} <a href="#/bet/${esc(r.instance)}"><b>${esc(r.race)}</b></a>${jpOn(r) ? ` <span class="chip jp">◆ ${esc(r.jp.potText)}</span>` : ''}<div class="small muted">${esc(r.venue)} ・ ${esc(r.conditions)}</div></div><div class="small">${esc(r.state)} 残り${cd(r.remainingMs)}</div></div>`).join('') : '<div class="empty"><b>発売中のレースはありません</b>次のレースの出走表ができるとここに出ます。</div>'}</div>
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
  const tbtn = ([k, l, i]) => { const why = can[k]; return `<button class="btn" ${why ? 'disabled' : ''} data-act="train" data-id="${esc(h.id)}" data-k="${k}">${KI(TR_IC[k])}${l}<small>${why ? esc(why) : (i >= 0 ? `${STAT[i]} ${h.stats[i]} / ${h.limit[i]}` : '疲労を回復・やる気UP')}</small></button>`; };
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
    ${stock.length ? `<div class="row">${stock.map(i => `<button class="btn" ${can.FEED ? 'disabled' : ''} data-act="feed" data-id="${esc(h.id)}" data-f="${esc(i.id)}">${fdIc(i)}${esc(i.label)} ×${i.stock}</button>`).join('')}</div>${can.FEED ? `<div class="small muted" style="margin-top:6px">${esc(can.FEED)}</div>` : ''}` : '<div class="small muted">エサの在庫がありません。<a href="#/shop">ショップで買う</a></div>'}</div>
  <div class="panel" style="margin-top:16px"><h3>おすすめのレース <small>登録受付中で、この馬が出られるもの</small></h3>${(h.recommend || []).length ? h.recommend.map(r => `<div class="entry-row"><div style="flex:1"><b>[${esc(r.gradeLabel)}] ${esc(r.race)}</b> <small class="muted">${esc(r.surface)}${r.distance}m ・ ${esc(r.note)}</small></div><button class="btn pri sm" data-act="enterRec" data-i="${esc(r.instance)}" data-id="${esc(h.id)}" data-st="${esc(h.bestStyle || 'SENKO')}">出走登録</button></div>`).join('') : `<div class="small muted">${h.registered ? 'すでにレースに登録されています' : 'いま出られるレースはありません'}</div>`}</div>
  ${(h.rivals || []).length ? `<div class="panel" style="margin-top:16px"><h3>ライバル <small>同じレースで実力も着順も近かった相手</small></h3>${h.rivals.map(r => `<div class="entry-row" style="align-items:flex-start"><div style="flex:1"><b>${esc(r.otherName)}</b> <small class="muted">${esc(r.otherOwner)}</small><div class="small" style="color:var(--green,#1d6b4a)">「${esc(r.title)}」</div></div><div class="small num" style="text-align:right">通算${r.meets}度の対戦<br>${r.myWins}勝${r.otherWins}敗</div></div>`).join('')}</div>` : ''}
  <div class="grid g2" style="margin-top:16px"><div class="panel"><h3>スキル <small>SP ${h.skillPoints}</small></h3>${skLegend()}${h.skills.length ? h.skills.map(s => `<div class="skill">${skIc(s)}<span class="nm ${esc(s.rarity)}">${esc(s.name)}</span><span class="ds">${esc(s.desc)}</span></div>`).join('') : '<div class="small muted">まだスキルを覚えていません</div>'}
    <details style="margin-top:10px"><summary>覚えられるスキル(${h.learnable.length})</summary>${h.learnable.slice(0, 40).map(s => `<div class="skill">${skIc(s)}<span class="nm ${esc(s.rarity)}">${esc(s.name)}</span><span class="ds">${esc(s.desc)}${s.hint ? ' ・ ヒントで割引' : ''}</span><button class="btn sm" data-act="skill" data-id="${esc(h.id)}" data-s="${esc(s.id)}" ${h.skillPoints < s.cost ? 'disabled' : ''}>${s.cost}SP</button></div>`).join('')}</details></div>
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
      ${r.upgradeCost < 0 ? '<span class="chip ok">最高レベル</span>' : `<button class="btn ${r.canUpgrade ? 'pri' : ''}" data-act="rupgrade" ${r.canUpgrade ? '' : 'disabled'}>Lv${r.level + 1}へ改築(見た目も新しく) ${G(r.upgradeCost)}G</button> <button class="btn" data-act="rexpand" ${r.canUpgrade ? '' : 'disabled'}>土地だけ広げる(建物はそのまま)</button>`}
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
  const card = i => `<div class="panel feed"><span class="stock num">在庫 ${i.stock}</span><div class="nm">${fdIc(i)}${esc(i.label)}</div><div class="eff">${[i.fatigue ? `疲労-${i.fatigue}` : '', i.health ? `健康+${i.health}` : '', i.mood ? 'やる気UP' : '', i.fullness ? `満腹+${i.fullness}` : '', i.buff].filter(Boolean).join(' ・ ')}</div>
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
      ${passport ? '' : hostile ? `<div class="small muted" style="margin-top:6px">妨害は、実物を手に持って、相手の馬を直接右クリックして使います(「取り出す」で実物にできます)</div>` : s.useViaUi === false ? `<div class="row" style="gap:6px;margin-top:6px"><button class="btn sm" disabled>${hostile ? '妨害する' : '使う'}</button><span class="small muted">いまは、ここからは使えません。馬を右クリックして出る画面から使えます</span></div>` : `<div class="row" style="gap:6px;margin-top:6px">${sel}<button class="btn pri sm" data-act="${hostile ? 'bksab' : 'bkuse'}" data-i="${esc(it.id)}">${hostile ? '妨害する' : '使う'}</button></div>`}</div></div>`;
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

function entrantBlock(r) {
  const l = r.entrantList || [];
  if (!l.length) return `<div class="small muted" style="margin:4px 0">まだ登録している馬はいません。</div>`;
  return `<details class="entrants" ${l.length <= 6 ? 'open' : ''}><summary class="small">いま登録されている馬(${l.length}頭)</summary><div class="chips">${l.map(e => `<span class="chip ${e.mine ? 'ok' : ''}" title="馬主 ${esc(e.owner)}">${esc(e.name)}<span class="small muted"> ${esc(e.owner)} ・ ${esc(e.style)}</span></span>`).join('')}</div></details>`;
}
function raceCard(r) {
  raceIdx[r.instance] = r;
  const ok = r.horses.filter(h => h.ok), entered = r.horses.filter(h => h.entered), ng = r.horses.filter(h => !h.ok && !h.entered);
  const formOpts = ok.map(h => `<option value="${esc(h.id)}">${esc(h.name)}</option>`).join('');
  const styleOpts = h => h ? h.styles.map(s => `<option value="${s.style}" ${s.style === h.best ? 'selected' : ''}>${s.label}(${s.apt})</option>`).join('') : '';
  return `<div class="panel race${jpOn(r) ? ' jackpot' : ''}" data-inst="${esc(r.instance)}"><div class="row sb"><h3>${gradeChip(r.grade, r.gradeLabel)} ${esc(r.race)}${r.ug ? ' <span class="chip ug">地下</span>' : ''}</h3><div class="small muted">${r.auto ? '結果まで' : '受付残り'}</div></div>${jpBanner(r.jp, true)}
  <div class="row sb"><div class="meta">${esc(r.venue)} ・ ${esc(r.surface)}${r.distance}m ・ ${esc(r.age)} ・ 賞金 ${G(r.prize)}G ・ 登録料 ${G(r.fee)}G ・ ${r.entries}/${r.max}頭</div>${cd(r.remainingMs)}</div>
  ${r.desc ? `<div class="small muted" style="margin-bottom:6px">${esc(r.desc)}</div>` : ''}
  ${entrantBlock(r)}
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
  ${s.live.length ? `<div class="panel" style="margin-top:16px"><h3>開催中</h3>${s.live.map(l => `<div class="row sb entry-row${jpOn(l) ? ' jp-line' : ''}"><div>${gradeChip(l.grade, l.gradeLabel)} <b>${esc(l.race)}</b>${jpOn(l) ? ` <span class="chip jp">◆ ${esc(l.jp.potText)}</span>` : ''} <span class="small muted">${esc(l.venue)}</span>${l.mine ? ' <span class="chip warn">あなたの馬が出走</span>' : ''}</div><div class="small">${esc(l.state)} ${cd(l.remainingMs)} ${l.watch ? `<a class="btn sm pri" href="#/watch/${esc(l.instance)}">実況を見る</a>` : ''} ${l.bet ? `<a href="#/bet/${esc(l.instance)}">馬券</a>` : ''}</div></div>`).join('')}</div>` : ''}
  ${s.rotation.length ? `<div class="panel"><h3>このあとの予定</h3>${s.rotation.map(v => `<div class="entry-row"><b>${esc(v.venue)}</b><span class="small muted">${v.next.map(n => esc(n.race)).join(' → ')}</span></div>`).join('')}</div>` : ''}`);
}


// ---------------------------------------------------------------- カスタムレース
let customTab = 'list';
function cuConditions(r) { return (r.conditions || []).map(c => `<span class="chip">${esc(c)}</span>`).join(' '); }
function cuCard(r) {
  const ok = (r.horses || []).filter(h => h.ok), entered = (r.horses || []).filter(h => h.entered), ng = (r.horses || []).filter(h => !h.ok && !h.entered);
  const styleOpts = h => h ? h.styles.map(s => `<option value="${s.style}" ${s.style === h.best ? 'selected' : ''}>${s.label}(${s.apt})</option>`).join('') : '';
  const host = r.mine ? `<div class="cu-host"><div class="small"><b>あなたが開くレースです</b>。登録が定員(${r.field}頭)より多いときは、出す馬を先に決められます(ユーザーの馬が優先で、決めなければ抽選)。</div>
    ${(r.entrantList || []).length ? `<div class="cu-picks">${r.entrantList.map(e => `<label class="chip pickchip"><input type="checkbox" data-role="pick" value="${esc(e.horseId)}" ${e.picked ? 'checked' : ''}> ${esc(e.horseName)}<span class="small muted"> ${esc(e.owner)}${e.cpu ? '(CPU)' : ''}</span></label>`).join('')}</div>
    <div class="row" style="gap:8px;margin-top:6px"><button class="btn sm" data-act="cupicks" data-id="${esc(r.id)}">この馬を先に出走させる</button><button class="btn sm bad" data-act="cucancel" data-id="${esc(r.id)}">レースを取り消す</button></div>` : `<div class="row" style="margin-top:6px"><button class="btn sm bad" data-act="cucancel" data-id="${esc(r.id)}">レースを取り消す</button></div>`}</div>` : '';
  return `<div class="panel race" data-inst="${esc(r.instId)}"><div class="row sb"><h3>${gradeChip(r.grade, r.gradeLabel)} ${esc(r.name)}</h3><div class="small muted">登録は ${esc(r.closeText)} まで</div></div>
  <div class="meta">主催 ${esc(r.host)} ・ 発走 <b>${esc(r.startText)}</b> ・ ${esc(r.surfaceLabel)}${r.distance}m ・ ${r.field}頭立て ・ 登録料 ${r.entryFee ? G(r.entryFee) + 'G' : '無料'}</div>
  <div class="meta">総賞金 <b>${G(r.prize)}G</b>(登録料が集まるほど増えます。1着〜5着に配られます) ・ 登録 ${r.entrants}頭${r.over ? ' <span class="chip warn">定員超え</span>' : ''}</div>
  <div style="margin:6px 0">${cuConditions(r)}</div>${host}
  ${entered.map(h => `<div class="entry-row"><span class="chip ok">登録済み</span><b>${esc(h.name)}</b><span class="why"></span>${r.registrationOpen ? `<button class="btn sm" data-act="cancel" data-i="${esc(r.instId)}" data-h="${esc(h.id)}">取り消す</button>` : ''}</div>`).join('')}
  ${r.registrationOpen && ok.length ? `<div class="entry-row"><select data-role="horse" aria-label="馬">${ok.map(h => `<option value="${esc(h.id)}">${esc(h.name)}</option>`).join('')}</select><select data-role="style" aria-label="脚質">${styleOpts(ok[0])}</select><button class="btn pri sm" data-act="enter" data-i="${esc(r.instId)}">出走登録</button></div>` : ''}
  ${ng.length ? `<details style="margin-top:6px"><summary class="small muted">出走できない馬(${ng.length})</summary>${ng.map(h => `<div class="entry-row"><b>${esc(h.name)}</b><span class="why">${esc(h.reason)}</span></div>`).join('')}</details>` : ''}</div>`;
}
// 営業時間の中で、開催できる時刻か(営業時間を使っていなければ常に true)。ms は実時刻
function cuOk(o, ms) {
  if (!o.opsActive) return true;
  const DAY = 1440, rel = (((Math.floor(ms / 60000) + o.opsZoneMin - o.opsOpenMin) % DAY) + DAY) % DAY;
  return rel < o.opsWinMin && rel + o.opsHoldMin <= o.opsWinMin;
}
// ms 以降で、最初に開催できる時刻(10分きざみ)
function cuFirstOk(o, ms) {
  let t = Math.ceil(ms / 600000) * 600000;
  for (let i = 0; i < 6 * 24 * 3 && !cuOk(o, t + 20 * 60000) ; i++) t += 600000;   // 受付の準備ぶん(20分)も同じ営業の中におさめる
  return t;
}
function cuForm(o) {
  const man = n => Math.round(n / 10000);
  const d0 = new Date(cuFirstOk(o, Date.now() + (o.minLeadMin + 30) * 60000));
  const pad = n => String(n).padStart(2, '0');
  const dv = `${d0.getFullYear()}-${pad(d0.getMonth() + 1)}-${pad(d0.getDate())}`, tv = `${pad(d0.getHours())}:${pad(Math.ceil(d0.getMinutes() / 10) % 6 * 10)}`;
  const sel = (id, arr, def) => `<select id="${id}">${arr.map(x => `<option value="${esc(x.id)}" ${x.id === def ? 'selected' : ''}>${esc(x.label)}</option>`).join('')}</select>`;
  const fields = []; for (let n = o.fieldMin; n <= o.fieldMax; n++) fields.push(n);
  return `<div class="panel cu-form"><h3>開催するレースを決める</h3>
  <div class="cu-grid">
   <label>レース名<input id="cu-name" maxlength="20" placeholder="例: 湖畔ステークス"></label>
   <label>コース${sel('cu-surface', o.surfaces, 'TURF')}</label>
   <label>距離<select id="cu-dist">${o.distances.map(d => `<option value="${d}" ${d === 1600 ? 'selected' : ''}>${d}m</option>`).join('')}</select></label>
   <label>クラス<select id="cu-grade">${o.classes.map(c => `<option value="${c.id}" ${c.id === 'OPEN' ? 'selected' : ''}>${esc(c.label)}</option>`).join('')}</select></label>
   <label>出走頭数<select id="cu-field">${fields.map(n => `<option value="${n}" ${n === 12 ? 'selected' : ''}>${n}頭</option>`).join('')}</select></label>
   <label>出走登録料(万G)<input id="cu-fee" type="number" min="0" max="${man(o.entryFeeMax)}" value="0"></label>
   <label>開催日<input id="cu-date" type="date" value="${dv}"></label>
   <label>開催時刻<input id="cu-time" type="time" step="600" value="${tv}"></label>
  </div>
  ${o.opsActive ? `<div class="small muted" style="margin-top:6px">開催できるのは、${esc(o.opsRule)}だけです(別の日でもかまいません)。</div><div class="small" id="cu-opswarn" style="color:#c0392b;margin-top:2px"></div>` : ''}
  <h4 style="margin:14px 0 6px">出走できる馬の条件</h4>
  <div class="cu-grid">
   <label>年齢${sel('cu-age', o.ages, 'THREE_UP')}</label>
   <label>性別${sel('cu-sex', o.sexes, 'ALL')}</label>
   <label>勝利数(以上)<input id="cu-minw" type="number" min="0" value="0"></label>
   <label>勝利数(以下・空欄で制限なし)<input id="cu-maxw" type="number" min="0" value=""></label>
   <label>生涯獲得賞金(万G以上)<input id="cu-mine" type="number" min="0" value="0"></label>
   <label>生涯獲得賞金(万G以下・0で制限なし)<input id="cu-maxe" type="number" min="0" value="0"></label>
   <label class="cu-check"><input id="cu-cpu" type="checkbox" checked> CPUの馬も出走できる</label>
  </div>
  <div class="small muted" id="cu-preview" style="margin-top:10px"></div>
  <div class="small muted">出走する馬が足りないときは、クラスに合うダミー馬が出ます。カスタムレースに出せるのは、1人につき自分の馬1頭だけです。出走時刻の${o.minLeadMin}分以上前から${o.maxLeadDays}日先まで予約でき、同時に${o.maxActive}つまで開けます。登録は発走の約16分前に締め切られます。</div>
  <div class="row" style="margin-top:10px"><button class="btn pri" data-act="cucreate">このレースを開催する</button></div></div>`;
}
async function vCustom() {
  const j = await api('custom');
  const o = j.options; window.__cuo = o;
  const tabs = `<div class="tabs">${[['list', '開催レース予定'], ['make', '開催カスタムレース']].map(([k, l]) => `<button class="${customTab === k ? 'on' : ''}" data-act="cutab" data-v="${k}">${l}</button>`).join('')}</div>`;
  const note = j.built ? '' : '<div class="panel warn small">カスタム競馬場がまだワールドに建てられていません。建てられるまで、予約はできません。</div>';
  let body;
  if (customTab === 'make') body = !o.enabled ? '<div class="panel empty"><b>いま、新しいカスタムレースは受け付けていません</b></div>' : cuForm(o);
  else body = `<div class="small muted" style="margin-bottom:10px">予約されたレースに、自分の馬を登録できます(受付が終わる前なら取り消しもできます)。同じ時間帯に走る別のレースに出ている馬は、先にそちらの登録を取り消してください。</div>
    <div class="grid g2">${j.upcoming.length ? j.upcoming.map(cuCard).join('') : '<div class="panel empty"><b>開催予定のカスタムレースはありません</b>「開催カスタムレース」から、日時と条件を決めて予約できます。</div>'}</div>
    ${j.past.length ? `<div class="panel" style="margin-top:16px"><h3>最近のあなたのレース</h3>${j.past.map(p => `<div class="entry-row"><b>${esc(p.name)}</b><span class="small muted">${esc(p.startText)}</span><span class="chip ${p.status === 'DONE' ? 'ok' : 'bad'}">${p.status === 'DONE' ? '開催済み' : '中止'}</span><span class="why">${esc(p.why)}</span></div>`).join('')}</div>` : ''}`;
  shell('custom', 'カスタムレース', `${tabs}${note}${body}`);
  cuPreview(o); cuWarn(o);
}
function cuWarn(o) {
  const w = $('#cu-opswarn'); if (!w) return;
  const spec = cuSpec();
  w.textContent = spec.startMs && !cuOk(o, spec.startMs) ? 'この時刻は営業時間の外です。' + o.opsRule + 'にしてください。' : '';
}
function cuPreview(o) {
  const g = $('#cu-grade'), pv = $('#cu-preview');
  if (!g || !pv) return;
  const c = o.classes.find(x => x.id === g.value);
  pv.textContent = c ? `${c.label}クラス: システムが出す賞金 ${G(c.systemPrize)}G(+ 集まった登録料の${o.feeSharePct}%)。1着〜5着の配分は ${(c.places || []).map((x, i) => (i + 1) + '着 ' + G(x) + 'G').join(' / ')}(登録料が集まると増えます)。主催料は賞金の${c.hostPct}%で ${G(c.hostFee)}G、予約するときに払います(中止にすると${o.cancelRefundPct}%が戻ります)。` : '';
}
function cuSpec() {
  const v = id => ($('#' + id) || {}).value;
  const man = id => Math.max(0, Math.round(Number(v(id) || 0))) * 10000;
  const date = v('cu-date'), time = v('cu-time');
  const startMs = date && time ? new Date(`${date}T${time}:00`).getTime() : 0;
  const mw = v('cu-maxw');
  return { name: v('cu-name'), surface: v('cu-surface'), distance: Number(v('cu-dist')), grade: v('cu-grade'), field: Number(v('cu-field')), entryFee: man('cu-fee'),
    ageRule: v('cu-age'), sexRule: v('cu-sex'), minWins: Number(v('cu-minw') || 0), maxWins: mw === '' || mw === undefined ? -1 : Number(mw), minEarnings: man('cu-mine'), maxEarnings: man('cu-maxe'),
    cpuOk: !!($('#cu-cpu') || {}).checked, startMs };
}

async function vBet(inst) {
  if (!inst) {
    const b = await api('betting');
    shell('bet', '馬券', b.items.length ? `<div class="grid g2">${b.items.map(r => `<a class="panel race${jpOn(r) ? ' jackpot' : ''}" style="text-decoration:none;color:inherit" href="#/bet/${esc(r.instance)}"><h3>${gradeChip(r.grade, r.gradeLabel)} ${esc(r.race)}${r.ug ? ' <span class="chip ug">地下</span>' : ''}</h3>${jpBanner(r.jp)}<div class="meta">${esc(r.venue)} ・ ${esc(r.conditions)} ・ ${r.field}頭</div><div class="row sb"><span class="small">${esc(r.state)}</span>${cd(r.remainingMs)}</div><div class="small muted" style="margin-top:6px">${esc(r.headline)}</div></a>`).join('')}</div>` : '<div class="panel empty"><b>いま発売中のレースはありません</b>出走表が決まってから、レースが始まるまでの間だけ馬券を買えます。</div>');
    return;
  }
  const r = await api('betting/' + encodeURIComponent(inst));
  if (r.error) { shell('bet', '馬券', `<div class="panel empty"><b>このレースの馬券は終了しました</b><a href="#/bet">発売中のレースを見る</a></div>`); return; }
  if (betState.inst !== inst) { betState.inst = inst; betState.picks = []; betState.type = 'WIN'; betState.amount = 100; }
  const total = r.entrants.length, bt = r.betTypes.find(t => t.type === betState.type) || r.betTypes[0];
  const sum = r.nige + r.senko + r.sashi + r.oikomi || 1;
  const ordered = bt.ordered, lab = ordered ? betState.picks.join(' → ') : betState.picks.slice().sort((a, b) => a - b).join(' - ');
  shell('bet', '馬券', `<p class="small"><a href="#/bet">← 発売中のレース</a></p>
  <div class="panel${jpOn(r) ? ' jackpot' : ''}">${jpBanner(r.jp, true)}<div class="row sb"><div><h3>${gradeChip(r.grade, r.gradeLabel)} ${esc(r.race)}${r.ug ? ' <span class="chip ug">地下</span>' : ''}</h3><div class="meta">${esc(r.venue)} ・ ${esc(r.conditions)} ・ ${total}頭 ・ 控除率${Math.round(r.takeout * 100)}%</div></div><div style="text-align:right"><div class="small muted">${esc(r.state)}</div>${cd(r.remainingMs)}</div></div>
  <div style="font-family:var(--serif);font-size:17px">${esc(r.headline)}</div><div class="small muted">展開予想: ${esc(r.pace)} ・ 馬場: ${esc(r.trackNote)}</div>
  <div class="pace" title="逃げ${r.nige} 先行${r.senko} 差し${r.sashi} 追込${r.oikomi}"><i style="width:${r.nige / sum * 100}%;background:#C4313B"></i><i style="width:${r.senko / sum * 100}%;background:#E48A3A"></i><i style="width:${r.sashi / sum * 100}%;background:#4E7FB5"></i><i style="width:${r.oikomi / sum * 100}%;background:#2c6b53"></i></div><div class="small muted">脚質: 逃げ${r.nige} / 先行${r.senko} / 差し${r.sashi} / 追込${r.oikomi}</div></div>
  <div class="panel" style="margin-top:16px"><h3>出馬表・パドック <small>◎=本命 ▲=対抗 の印は新聞予想です</small></h3><div class="scroll"><table class="board"><thead><tr><th>枠</th><th>番</th><th></th><th>馬名</th><th>脚質</th><th>パドック</th><th>単勝</th><th>複勝</th><th>人気</th><th>評</th></tr></thead><tbody>
  ${r.entrants.map(e => `<tr class="${e.player && e.owner === ME.name ? 'mine' : ''} ${betState.picks.includes(e.number) ? 'pick' : ''}"><td><span class="gate g${e.gate}">${e.gate}</span></td><td class="num"><b>${e.number}</b></td><td class="mark">${esc(e.mark)}</td><td><div class="nm">${esc(e.name)}</div><div class="small muted">${esc(e.sexAge)} ${esc(e.jockey)}${e.player ? ` ・ 馬主 ${esc(e.owner)}` : ''}</div></td><td>${esc(e.style)}</td><td class="small">${esc(e.look)}<div class="muted">${esc(e.coat)}${e.coat ? ' ・ ' : ''}${esc(e.temper)}</div></td><td class="o">${e.winOdds ? e.winOdds.toFixed(1) : '—'}</td><td class="o">${e.placeOdds ? e.placeOdds.toFixed(1) : '—'}</td><td class="num">${e.pop || ''}</td><td class="cm">${esc(e.comment)}</td></tr>`).join('')}</tbody></table></div></div>
  <div class="slip" style="margin-top:16px"><div class="grid g3" style="gap:12px"><div><label>券種</label><select data-role="bettype">${r.betTypes.map(t => `<option value="${t.type}" ${t.type === betState.type ? 'selected' : ''}>${esc(t.label)}</option>`).join('')}</select></div>
    <div><label>1枚の金額(${r.unit}G単位)</label><input type="number" data-role="amount" min="${r.unit}" step="${r.unit}" max="${r.maxBet}" value="${betState.amount}"></div><div><label>所持金</label><span class="total num">${G(r.balance)}G</span></div></div>
    <div style="margin:12px 0 6px;font-size:13px;color:#9BB8A8">${esc(bt.label)}: ${bt.count}頭を${ordered ? '着順に' : ''}選んでください</div>
    ${r.entrants.some(e => e.invader) ? '<div class="small" style="color:#E7867F;margin-bottom:6px">👹 地下から侵略してきた馬(うすい番号)は、馬券を買えません。複勝・ワイドなどの的中にも数えません。</div>' : ''}<div class="picks">${r.entrants.map(e => e.invader ? `<button type="button" disabled class="inv" title="地下の侵略馬(馬券は買えません)" aria-label="${e.number}番 ${esc(e.name)} 侵略馬(馬券は買えません)">${e.number}</button>` : `<button type="button" data-act="pick" data-n="${e.number}" class="${betState.picks.includes(e.number) ? 'sel' : ''}" aria-pressed="${betState.picks.includes(e.number)}" aria-label="${e.number}番 ${esc(e.name)}">${e.number}</button>`).join('')}</div>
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

// ---------------------------------------------------------------- 馬券履歴(レースごとの買った総額・当たり/外れの券種別の金額)
const blSgn = v => (v > 0 ? '+' : v < 0 ? '-' : '') + G(Math.abs(v)) + 'G';
const blCls = v => v > 0 ? 'ok' : v < 0 ? 'bad' : '';
function blTypeTable(rows) {
  return `<div class="tbl-wrap"><table class="bl-t"><thead><tr><th>券種</th><th>枚数</th><th>賭け金</th><th>当たり</th><th>外れ</th><th>結果待ち</th><th>払い戻し</th><th>収支</th></tr></thead><tbody>${(rows || []).map(b => `<tr><td>${esc(b.type)}</td><td>${b.count}</td><td>${G(b.amount)}G</td>
  <td>${b.hitCount ? `${b.hitCount}枚 ${G(b.hitAmount)}G` : '-'}</td><td>${b.missCount ? `${b.missCount}枚 ${G(b.missAmount)}G` : '-'}</td><td>${b.pendingCount ? `${b.pendingCount}枚 ${G(b.pendingAmount)}G` : '-'}</td><td>${G(b.payout)}G</td><td><span class="chip ${blCls(b.net)}">${blSgn(b.net)}</span></td></tr>`).join('')}</tbody></table></div>`;
}
async function vBetLog() {
  const d = await api('betlog');
  const t = d.totals || {};
  const races = (d.races || []).map(r => {
    const tt = r.totals || {};
    return `<details class="panel bl-race"><summary><b>${esc(r.race)}</b> ${r.grade ? `<span class="chip">${esc(r.grade)}</span>` : ''} <span class="small muted">${esc(r.venue || '')} ・ ${r.settled ? '結果 ' + (r.finish || []).map((n, i) => (i + 1) + '着' + n + '番').join(' ') : '結果待ち'}</span>
      <span class="small" style="display:block;margin-top:4px">${tt.count}枚 買った総額 <b>${G(tt.amount)}G</b> → 払い戻し <b>${G(tt.payout)}G</b> ・ 収支 <span class="chip ${blCls(tt.net)}">${blSgn(tt.net)}</span></span></summary>
      <div style="margin-top:10px">${blTypeTable(r.byType)}
      <div class="small muted" style="margin:8px 0 4px">買った馬券${(r.tickets || []).length < tt.count ? `(新しい${(r.tickets || []).length}枚まで)` : ''}</div>
      <ul class="bl-tk">${(r.tickets || []).map(k => `<li><span>${esc(k.label)}</span><span>${G(k.amount)}G</span><span>${!k.settled ? '結果待ち' : k.payout > 0 ? `<b class="ok-t">的中 ${G(k.payout)}G</b>` : '外れ'}</span></li>`).join('')}</ul></div></details>`;
  }).join('');
  shell('betlog', '馬券履歴', `<p class="small muted" style="margin:0 0 10px">買った馬券を、レースごとに見られます。当たった券・外れた券を券種ごとに分けて、金額と収支を出しています(自動で記録されます)。</p>
  <div class="panel"><h3>これまでの合計</h3><div class="row" style="gap:18px;flex-wrap:wrap"><span>${d.raceCount || 0}レース ${t.count || 0}枚</span><span>買った総額 <b>${G(t.amount)}G</b></span><span>払い戻し <b>${G(t.payout)}G</b></span><span>収支 <span class="chip ${blCls(t.net)}">${blSgn(t.net || 0)}</span></span></div>
  ${(d.byType || []).length ? `<div style="margin-top:10px">${blTypeTable(d.byType)}</div>` : ''}</div>
  <h3 style="margin:16px 0 8px">レースごと(新しい順)</h3>${races || '<div class="panel empty"><b>まだ馬券を買っていません</b></div>'}`);
}

// ---------------------------------------------------------------- ユーザー・CPU馬主・馬を探す(他人の馬は能力・スキルが見えない。コメントの精度は牧場レベルで上がる)
let lkQ = '';
const lkTime = t => { t = Number(t || 0); return t > 0 ? `${Math.floor(t / 60)}:${(t % 60).toFixed(1).padStart(4, '0')}` : '-'; };
const lkOwnerLink = (key, name) => key ? `<a href="#/owner/${encodeURIComponent(key)}">${esc(name)}</a>` : esc(name || '-');
async function vLookup() {
  const d = await api('lookup?q=' + encodeURIComponent(lkQ));
  shell('lookup', 'ユーザー・馬を探す', `<p class="small muted" style="margin:0 0 10px">ユーザー・CPU馬主・馬の名前の一部で探せます(地下競馬のダミー馬は出ません)。他の人の馬は、能力やスキルは見えず、牧場の人のコメントだけです。牧場レベルが高いほど、コメントの当たりが良くなります。</p>
  <div class="panel"><div class="row" style="gap:8px"><input id="lk-q" value="${esc(lkQ)}" placeholder="名前の一部" aria-label="探す名前" style="flex:1"><button class="btn pri" data-act="lkgo">探す</button></div></div>
  <div class="grid g2" style="margin-top:12px"><div class="panel"><h3>馬主(${(d.owners || []).length})</h3>${(d.owners || []).length ? (d.owners || []).map(o => `<div class="row sb" style="padding:5px 0;border-top:1px dashed var(--line)"><span>${lkOwnerLink(o.key, o.name)} ${o.kind === 'cpu' ? '<span class="chip">CPU</span>' : ''}</span><span class="small">${o.horses}頭 ${o.wins}勝</span></div>`).join('') : '<div class="small muted">見つかりません</div>'}</div>
  <div class="panel"><h3>馬(${(d.horses || []).length})</h3>${(d.horses || []).length ? (d.horses || []).map(h => `<div class="row sb" style="padding:5px 0;border-top:1px dashed var(--line)"><span><a href="#/lhorse/${encodeURIComponent(h.id)}">${esc(h.name)}</a> <span class="small muted">${esc(h.sex)} ・ ${lkOwnerLink(h.ownerKey, h.owner)}</span></span><span class="small">${h.runs}戦${h.wins}勝${h.g1Wins ? ` G1 ${h.g1Wins}` : ''}</span></div>`).join('') : '<div class="small muted">見つかりません</div>'}</div></div>`);
  const inp = document.getElementById('lk-q');
  if (inp) inp.addEventListener('keydown', e => { if (e.key === 'Enter') { lkQ = inp.value; render(); } });
}
async function vOwner(key) {
  const o = await api('lookup/owner/' + encodeURIComponent(key));
  const rows = (o.entries || []).map(r => `<tr><td>${dayTxt(r.ms)}</td><td>${esc(r.race)} <span class="small muted">${esc(r.gradeLabel)}</span></td><td><a href="#/lhorse/${encodeURIComponent(r.horseId)}">${esc(r.horse)}</a></td><td>${r.rank}/${r.field}着</td><td>${lkTime(r.time)}</td></tr>`).join('');
  shell('lookup', o.name, `<p class="small"><a href="#/lookup">← 探すにもどる</a></p>
  <div class="panel"><h3>${esc(o.name)} ${o.kind === 'cpu' ? '<span class="chip">CPU馬主</span>' : ''}</h3><div class="row" style="gap:18px;flex-wrap:wrap"><span>持ち馬 <b>${o.horseCount}頭</b></span><span>通算 <b>${o.runs}戦${o.wins}勝</b>(G1 ${o.g1Wins}勝)</span><span>獲得賞金 <b>${G(o.earnings)}G</b></span></div><div class="small muted" style="margin-top:6px">${esc(o.note)}</div></div>
  <div class="grid g2" style="margin-top:12px"><div class="panel"><h3>クラスごとの勝利</h3>${(o.byClass || []).length ? o.byClass.map(c => `<div class="row sb small"><span>${esc(c.grade)}</span><b>${c.wins}勝</b></div>`).join('') : '<div class="small muted">まだ勝っていません</div>'}
    <h3 style="margin-top:14px">直近の勝ち</h3>${(o.recentWins || []).length ? o.recentWins.map(r => `<div class="small" style="padding:3px 0">${dayTxt(r.ms)} ${esc(r.race)} <span class="muted">${esc(r.gradeLabel)}</span> <a href="#/lhorse/${encodeURIComponent(r.horseId)}">${esc(r.horse)}</a></div>`).join('') : '<div class="small muted">なし</div>'}
    <h3 style="margin-top:14px">売り出し中の馬(売買・セール)</h3>${(o.forSale || []).length ? o.forSale.map(s => `<div class="row sb small" style="padding:3px 0"><span><a href="#/lhorse/${encodeURIComponent(s.horseId)}">${esc(s.horse)}</a> <span class="muted">${esc(s.kind)} ${esc(s.note)}</span></span><b>${G(s.price)}G</b></div>`).join('') : '<div class="small muted">なし</div>'}</div>
  <div class="panel"><h3>持ち馬</h3>${(o.horses || []).length ? o.horses.map(h => `<div class="row sb small" style="padding:3px 0"><span><a href="#/lhorse/${encodeURIComponent(h.id)}">${esc(h.name)}</a> <span class="muted">${esc(h.sex)} ${esc(h.role)}</span></span><b>${h.runs}戦${h.wins}勝</b></div>`).join('') : '<div class="small muted">いません</div>'}</div></div>
  <div class="panel" style="margin-top:12px"><h3>出たレースと着順(新しい順)</h3>${rows ? `<div class="tbl-wrap"><table class="bl-t"><thead><tr><th>日時</th><th>レース</th><th>馬</th><th>着順</th><th>タイム</th></tr></thead><tbody>${rows}</tbody></table></div>` : '<div class="small muted">まだ出走していません</div>'}</div>`);
}
async function vLHorse(id) {
  const h = await api('horseinfo/' + encodeURIComponent(id));
  const rec = h.record || {};
  const rs = (h.results || []).map(r => `<tr><td>${dayTxt(r.ms)}</td><td>${esc(r.race)} <span class="small muted">${esc(r.gradeLabel)} ${esc(r.surface)}${r.distance}m</span></td><td>${r.rank}/${r.field}着</td><td>${lkTime(r.time)}</td><td>${r.pop || '-'}</td></tr>`).join('');
  const kids = (h.children || []).map(k => `<div class="row sb small" style="padding:3px 0"><span><a href="#/lhorse/${encodeURIComponent(k.id)}">${esc(k.name)}</a> <span class="muted">${esc(k.sex)} ・ ${esc(k.owner || '-')}</span></span><b>${k.runs}戦${k.wins}勝</b></div>`).join('');
  shell('lookup', h.name, `<p class="small"><a href="#/lookup">← 探すにもどる</a></p>
  <div class="panel"><h3>${esc(h.name)} <small>牧場レベル ${h.viewerLevel ?? 0}${h.own ? ' ・ あなたの馬' : ''}</small></h3>
  <div class="small muted">${esc(h.sexLabel || '')} ${h.age != null ? h.age + '歳' : ''} ・ ${esc(h.coat || '')} ・ 馬主 ${lkOwnerLink(h.ownerKey, h.owner)}${h.retired ? ' ・ 引退' : ''}</div>
  <div style="margin-top:6px">通算 <b>${rec.runs || 0}戦${rec.wins || 0}勝</b>(G1 ${rec.g1Wins || 0}勝) 獲得賞金 <b>${G(rec.earnings)}G</b></div>
  <div class="small" style="margin-top:6px">父 ${h.sireId ? `<a href="#/lhorse/${encodeURIComponent(h.sireId)}">${esc(h.sireName || '?')}</a>` : esc(h.sireName || '不明')} ・ 母 ${h.damId ? `<a href="#/lhorse/${encodeURIComponent(h.damId)}">${esc(h.damName || '?')}</a>` : esc(h.damName || '不明')}</div>
  ${h.comments && h.comments.length ? `<div class="comments" style="margin-top:8px">${h.comments.map(c => `<div>${esc(c)}</div>`).join('')}</div>` : '<div class="small muted" style="margin-top:8px">牧場の人のコメントはありません</div>'}
  ${h.own && h.ownStats ? `<div class="small" style="margin-top:6px">あなたの馬の能力: ${['speed:スピード', 'stamina:スタミナ', 'power:パワー', 'wit:賢さ', 'flex:柔軟'].map(s => { const [k, l] = s.split(':'); return `${l} ${h.ownStats[k]}`; }).join(' / ')}</div>` : ''}</div>
  <div class="panel" style="margin-top:12px"><h3>これまでのレース(着順・タイム)</h3>${rs ? `<div class="tbl-wrap"><table class="bl-t"><thead><tr><th>日時</th><th>レース</th><th>着順</th><th>タイム</th><th>人気</th></tr></thead><tbody>${rs}</tbody></table></div>` : '<div class="small muted">まだ走っていません</div>'}</div>
  ${kids ? `<div class="panel" style="margin-top:12px"><h3>子ども(${h.childCount}頭)</h3>${kids}</div>` : ''}`);
}

// ---------------------------------------------------------------- シンジケート(種牡馬の共同保有)
const manG = v => Math.round(Number(v) * 10000);
function synCard(o, own) {
  const sell = Math.max(1, o.total - o.ownerKeep), pct = Math.round(o.sold / sell * 100), m = o.mine || {};
  const listRows = (o.listings || []).map(l => `<div class="row sb small" style="padding:4px 0;border-top:1px dashed var(--line)"><span>${esc(l.seller)} ${l.n}口 ・ 1口 ${esc(l.priceText)}</span>${l.mine ? `<button class="btn sm" data-act="synunlist" data-id="${esc(o.id)}" data-l="${esc(l.id)}">取り下げる</button>` : (m.owner ? '' : `<button class="btn sm pri" data-act="synbl" data-id="${esc(o.id)}" data-l="${esc(l.id)}">1口買う</button>`)}</div>`).join('');
  const spare = (m.shares || 0) - (m.listed || 0);
  return `<div class="panel syn-card"><div class="row sb"><h3>${esc(o.horseName)}${m.owner ? ' <span class="chip ok">あなたが馬主</span>' : ''}${m.shares > 0 ? ` <span class="chip warn">${m.shares}口 出資中</span>` : ''}${o.state !== 'ACTIVE' ? ' <span class="chip">終了</span>' : ''}</h3><div class="small muted">${esc(o.ownerName)}</div></div>
  <div class="meta">1口 <b>${esc(o.priceText)}</b> ・ 全${o.total}口(合計 ${esc(o.valueText)}) ・ 種付け料 ${G(o.studFee)}G ・ 産駒の勝利 ${o.wins}(G1 ${o.g1}) ・ 種付け ${o.matings}回 ・ 配当の累計 ${G(o.paid)}G</div>
  <div class="bar" style="height:8px;background:var(--line);border-radius:4px;margin:8px 0"><i style="display:block;height:100%;width:${pct}%;background:var(--gold);border-radius:4px"></i></div>
  <div class="small muted">売り出し ${o.sold}/${sell}口 ・ 出資者 ${o.holderCount}人 ・ 出資者の種付け料 ${Math.round(o.discountPct)}%引き ・ 種付け料の${Math.round(o.feeSharePct)}%を配当${m.shares > 0 ? ` ・ あなたの配当 ${G(m.earned)}G` : ''}</div>
  ${o.state === 'ACTIVE' && !m.owner && o.available > 0 ? `<div class="row" style="margin-top:8px;gap:8px"><input type="number" id="synq-${esc(o.id)}" min="1" max="${Math.max(1, Math.min(o.available, o.maxHold - (m.shares || 0)))}" value="1" style="width:70px"><button class="btn pri" data-act="synbuy" data-id="${esc(o.id)}">口を買う(${esc(o.priceText)}/口)</button></div>` : ''}
  ${m.shares > 0 && o.state === 'ACTIVE' && spare > 0 ? `<div class="row" style="margin-top:8px;gap:6px;flex-wrap:wrap"><input type="number" id="synln-${esc(o.id)}" min="1" max="${spare}" value="1" style="width:60px">口を1口<input type="number" id="synlp-${esc(o.id)}" min="1" value="${Math.round(o.price / 10000)}" style="width:100px">万Gで<button class="btn" data-act="synlist" data-id="${esc(o.id)}">転売に出す</button></div>` : ''}
  ${listRows ? `<div style="margin-top:8px"><div class="small muted">口の掲示板</div>${listRows}</div>` : ''}
  ${m.owner && o.state === 'ACTIVE' && o.sold === 0 ? `<div style="margin-top:8px"><button class="btn" data-act="syndis" data-id="${esc(o.id)}">解散する</button></div>` : ''}</div>`;
}
async function vSyndicate() {
  const d = await api('syndicate'), lim = d.limits || {};
  const stal = (d.stallions || []).map(s => s.ok ? `<div class="row sb entry-row" style="gap:8px;flex-wrap:wrap"><div><b>${esc(s.name)}</b> <span class="small muted">産駒の勝利 ${s.wins}(G1 ${s.g1}) ・ 種付け料の目安 ${G(s.suggest.fair)}G</span></div>
    <div class="row" style="gap:6px;flex-wrap:wrap">口数<input type="number" id="syot-${esc(s.id)}" min="2" max="${lim.maxShares}" value="${s.suggest.total}" style="width:60px">1口<input type="number" id="syop-${esc(s.id)}" min="1" value="${Math.round(s.suggest.price / 10000)}" style="width:90px">万G<button class="btn pri" data-act="synopen" data-h="${esc(s.id)}">シンジケートを組む</button></div></div>`
    : `<div class="small muted" style="padding:4px 0">${esc(s.name)}: ${esc(s.why)}</div>`).join('');
  shell('syndicate', 'シンジケート', `<p class="small muted" style="margin:0 0 10px">引退した種牡馬の「口」を、みんなで持つ仕組みです。種付けがあるたびに種付け料の${Math.round(lim.feeSharePct)}%が口数に応じて出資者へ配当され、出資者はその種付け料が${Math.round(lim.discountPct)}%安くなります。視聴者の人も口を買えます。馬主は最低${Math.round(lim.keepPct)}%の口を持ちます。口の転売には手数料${Math.round(lim.tradeFeePct)}%がかかります。</p>
  ${d.enabled ? '' : '<div class="panel empty"><b>シンジケートは、いまお休み中です</b></div>'}
  <div class="panel"><h3>種牡馬でシンジケートを組む</h3>${stal || '<div class="empty"><b>引退した牡馬がいません</b>引退した牡馬(種牡馬)を持つと、ここから口を売り出せます。</div>'}</div>
  ${d.mine.length ? `<h3 style="margin:16px 0 8px">あなたのシンジケート</h3><div class="grid g2">${d.mine.map(o => synCard(o)).join('')}</div>` : ''}
  ${d.holdings.length ? `<h3 style="margin:16px 0 8px">あなたの出資</h3><div class="grid g2">${d.holdings.map(o => synCard(o)).join('')}</div>` : ''}
  <h3 style="margin:16px 0 8px">出資できるシンジケート</h3>${d.open.length ? `<div class="grid g2">${d.open.map(o => synCard(o)).join('')}</div>` : '<div class="panel empty"><b>いまはありません</b></div>'}`);
}
// ---------------------------------------------------------------- クエスト(日替わり・週替わり)
function questItem(q) {
  const pct = Math.min(100, Math.round(q.progress / Math.max(1, q.target) * 100));
  return `<li class="qst t${q.tier}${q.done ? ' done' : ''}"><div class="qst-head"><span class="qst-tier">${esc(q.tierLabel)}</span><b>${esc(q.title.replace(/^【[^】]*】/, ''))}</b></div>
  <div class="qst-bar"><i style="width:${pct}%"></i></div><div class="qst-foot"><span class="num">${q.done ? '達成!' : esc(q.progressText)}</span><span>${q.done ? '受け取り済み ' : '報酬 '}<b>${esc(q.rewardText)}</b></span></div></li>`;
}
async function vQuests() {
  fastMs = 8000;
  const d = await api('quests');
  if (!d.enabled) { shell('quests', 'クエスト', '<div class="panel empty"><b>クエストは、いまお休み中です</b></div>'); return; }
  shell('quests', 'クエスト', `<p class="small muted" style="margin:0 0 10px">日替わり${d.poolDaily}種・週替わり${d.poolWeekly}種の中から、あなた用に毎日・毎週、自動で選ばれます。達成すると報酬がすぐ入り、全部達成するとボーナスがあります。</p>
  <div class="grid g2" style="margin-bottom:12px"><div class="panel"><div class="small muted">全達成の連続</div><b class="num" style="font-size:22px">${d.streak}日</b></div><div class="panel"><div class="small muted">達成した合計 / 日替わり全達成 / 週替わり全達成</div><b class="num" style="font-size:18px">${d.stats.done}個 / ${d.stats.allDays}日 / ${d.stats.allWeeks}週</b></div></div>
  <div class="panel"><div class="row sb"><h3>きょうのクエスト ${d.dailyDone}/${d.daily.length}</h3><div class="small muted">入れ替わりまで ${cd(d.dayResetMs)}</div></div><ul class="qst-list">${d.daily.map(questItem).join('')}</ul><div class="small muted">全部達成のボーナス ${esc(d.dailyBonusText)}(連続するほど増えます)</div></div>
  <div class="panel" style="margin-top:12px"><div class="row sb"><h3>今週のクエスト ${d.weeklyDone}/${d.weekly.length}</h3><div class="small muted">入れ替わりまで ${cd(d.weekResetMs)}</div></div><ul class="qst-list">${d.weekly.map(questItem).join('')}</ul><div class="small muted">全部達成のボーナス ${esc(d.weeklyBonusText)}</div></div>`);
}
// ---------------------------------------------------------------- ファンレター
let ltOpen = '';
const LT_TIER = ['', '★', '★★', '★★★', '★★★★'];
async function vLetters() {
  fastMs = 20000;
  const d = await api('letters');
  ME.lettersUnread = d.unread;
  if (!d.enabled) { shell('letters', 'ファンレター', '<div class="panel empty"><b>ファンレターは、いまお休み中です</b></div>'); return; }
  const rows = d.items.slice().sort((a, b) => b.ms - a.ms).map(m => {
    const open = ltOpen === m.id, hasGift = (m.gifts || []).length > 0;
    const tag = !hasGift ? '' : m.claimed ? '<span class="chip">受取済</span>' : `<span class="chip warn">贈り物 ${LT_TIER[m.tier] || ''}</span>`;
    const body = open ? `<div class="lt-body"><p>${esc(m.text).replace(/\n/g, '<br>')}</p>${hasGift ? `<div class="lt-gift"><b>贈り物</b> ${esc(m.giftText)}${m.claimed ? '' : `<div class="small muted">${m.giftSlots > 0 ? `持ち物に空きが ${m.giftSlots} スロット以上ないと受け取れません(ゲームにログインしている必要があります)` : '闇市のアイテムなので、持ち物の空きは要りません'} ・ 保管あと ${Math.ceil(m.remainingMs / 86400000)}日</div><button class="btn pri" data-act="ltclaim" data-id="${esc(m.id)}">贈り物を受け取る</button>`}</div>` : `<div class="small muted">この手紙は ${Math.ceil(m.remainingMs / 86400000)}日後に片付けられます</div>`}</div>` : '';
    return `<li class="lt ${m.read ? '' : 'new'} ${open ? 'open' : ''}"><button class="lt-head" data-act="ltopen" data-id="${esc(m.id)}">${m.read ? '' : '<span class="bang" title="未読">!</span>'}<b>${esc(m.title)}</b>${tag}<span class="small muted">${esc(when(m.ms))}</span></button>${body}</li>`;
  }).join('');
  shell('letters', 'ファンレター', `<p class="small muted" style="margin:0 0 10px">あなたや、あなたの馬(幼駒・種牡馬・繁殖牝馬も)を見ているファンから、ときどき手紙が届きます。手紙は ${G(d.total)} 通りの組み合わせから自動で作られ、贈り物がついていることもあります。</p>
  <div class="panel"><div class="row sb"><h3>手紙 ${d.items.length}通 <small>未読 ${d.unread} ・ 贈り物の未受取 ${d.unclaimed}</small></h3><button class="btn" data-act="ltall" ${d.unread ? '' : 'disabled'}>すべて既読にする</button></div>
  ${d.mc ? '' : '<div class="small muted" style="margin-bottom:8px">※このサーバーではマイクラの鉱石やブロックの贈り物は受け取れません(闇市のアイテムのみ)</div>'}
  ${rows ? `<ul class="lt-list">${rows}</ul>` : '<div class="empty"><b>まだ手紙は届いていません</b>しばらくすると、ファンから届きます。</div>'}</div>`);
}
// ---------------------------------------------------------------- 請求書
async function vBank() {
  fastMs = 10000;
  const d = await api('bank');
  if (!d.on) { shell('bank', '銀行', '<div class="panel empty"><b>銀行は、いまお休み中です</b></div>'); return; }
  const built = (d.branches || []).filter(b => b.built);
  const rk = d.rank || {};
  const rkHex = '#' + ('000000' + (rk.rgb || 0x9AA3AE).toString(16)).slice(-6);
  const ladder = (rk.ladder || []).map(l => `<tr${l.rank === rk.rank ? ' style="font-weight:700;background:rgba(255,201,40,.12)"' : ''}><td>ランク${l.rank} ${esc(l.name)}</td><td class="num">${l.cost ? G(l.cost) + ' G' : '無料'}</td><td>${l.pct}%</td><td>${l.feeMul}%</td><td>${l.loan ? l.loanMul + '%' : '—'}</td><td>${l.remote ? 'できる' : '見るだけ'}</td></tr>`).join('');
  const rankPanel = rk.on ? `<div class="panel" style="margin-top:12px"><h3>会員ランク <span style="color:${rkHex}">ランク${rk.rank} ${esc(rk.name)}</span></h3>
      <div class="small muted">${rk.rank >= rk.max ? 'いちばん上のランクです。' : '次のランク「' + esc(rk.nextName) + '」に上がる費用: <b class="num">' + G(rk.nextCost) + '</b> G(銀行の窓口の人に話しかけると、上がれます)'}</div>
      ${d.remoteLocked ? '' : `<div class="small" style="margin-top:6px">いまの間隔(${rk.periodMin}分・残り${rk.perLeftMin}分): 入金 ${G(rk.perIn)} G − 引き出し ${G(rk.perOut)} G → 見込みの利子 <b class="num">${G(rk.perEst)}</b> G(利率 ${rk.pct}%) ・ これまでの利子 ${G(rk.interestTotal)} G</div>`}
      <table class="tbl small" style="margin-top:8px"><thead><tr><th>ランク</th><th>費用</th><th>利率(間隔ごと)</th><th>手数料の倍率</th><th>融資枠</th><th>タブレット・マイページ</th></tr></thead><tbody>${ladder}</tbody></table></div>` : '';
  if (d.remoteLocked) {
    shell('bank', '銀行', `<div class="panel"><h3>あなたの口座</h3><div class="row sb"><span>預金 <b class="num" style="font-size:1.4em">${G(d.balance)}</b> G</span></div>
      <div class="small" style="margin-top:8px;color:var(--warn,#c80)">${esc(d.lockMsg || '')}</div></div>${rankPanel}
      <div class="panel" style="margin-top:12px"><h3>銀行の場所</h3>${built.length ? '<ul class="small">' + built.map(b => `<li>${esc(b.name)}(${b.size === 'L' ? '大' : '小'}) <span class="muted">${esc(b.dim)} ${b.x}, ${b.y}, ${b.z}</span></li>`).join('') + '</ul>' : '<span class="small muted">まだ銀行が建っていません</span>'}</div>`);
    return;
  }
  const branches = built.length ? `<ul class="small">${built.map(b => `<li>${esc(b.name)}(${b.size === 'L' ? '大' : '小'}) <span class="muted">${esc(b.dim)} ${b.x}, ${b.y}, ${b.z}</span></li>`).join('')}</ul>` : '<span class="small muted">まだ銀行が建っていません</span>';
  const loan = d.loan > 0 ? `<div class="panel" style="margin-top:12px"><h3>借りているお金 ${d.overdue ? '<small style="color:var(--bad)">期限切れ</small>' : ''}</h3>
      <div class="row sb"><span>元金 <b class="num">${G(d.loan)}</b> G ・ いま返す額 <b class="num">${G(d.owed)}</b> G</span><span class="small muted">期限まで あと${Math.max(0, Math.floor(d.dueMin / 60))}時間(営業時間)</span></div>
      <div class="row" style="margin-top:8px"><button class="btn pri" data-act="bkrepay">財布から返す</button></div></div>` : '';
  const hist = (d.history || []).map(h => `<li class="small muted">${esc(h)}</li>`).join('');
  shell('bank', '銀行', `<div class="panel"><h3>あなたの口座</h3>
      <div class="row sb"><span>預金 <b class="num" style="font-size:1.4em">${G(d.balance)}</b> G</span><span>財布 <b class="num">${G(d.wallet)}</b> G</span></div>
      <div class="small muted" style="margin-top:6px">預金は、死んでも失わず、金庫破りにも盗まれません。死ぬと、財布の現金の一部を失います(安全地帯をのぞく)。</div>
      <div class="row" style="margin-top:10px"><label>金額 <input type="number" id="bk-amt" min="0" style="width:160px"> 万G</label>
        <button class="btn" data-act="bkall" data-what="wallet">財布ぜんぶ</button><button class="btn" data-act="bkall" data-what="bank">預金ぜんぶ</button></div>
      <div class="row" style="margin-top:8px"><button class="btn pri" data-act="bkdep">預ける${d.feeDeposit ? '(手数料 ' + d.feeDeposit + '%)' : ''}</button><button class="btn" data-act="bkwd">引き出す(手数料 ${d.feeRemote}%)</button>
        <button class="btn" data-act="bkborrow">借りる(限度額 ${G(d.loanLimit)} G)</button></div>
      <div class="small muted" style="margin-top:6px">銀行の窓口なら、引き出しの手数料は ${d.feeWithdraw}% です。融資の利息は1営業日 ${d.loanPct}%。預金の利息は1営業日 ${d.interestPct}%(金庫から払います)。信用 ${d.score}</div></div>
    ${loan}${rankPanel}
    <div class="panel" style="margin-top:12px"><h3>銀行の場所</h3>${branches}</div>
    ${hist ? `<div class="panel" style="margin-top:12px"><h3>最近のできごと</h3><ul>${hist}</ul></div>` : ''}`);
}
// ---------------------------------------------------------------- ギャング(組織)
const GGSKIN = ['#F0C8A0', '#E2B48C', '#D2A074', '#B98660'], GGHAIR = ['#1A1410', '#4A3322', '#6A6A6A', '#B07A2A', '#8A2A2A', '#D8D8D8'], GGSUIT = ['#15161B', '#2B2F45', '#3A2A2A', '#2E3B2E', '#4A4A52', '#5B2A2A', '#22344A', '#3B3326'];
function ggLook(look, color) {
  const p = [look & 3, (look >> 2) & 7, (look >> 5) & 3, (look >> 7) & 7, (look >> 10) & 7, (look >> 13) & 3];
  const skin = GGSKIN[p[0]], hair = GGHAIR[p[1] % 6], suit = GGSUIT[p[3] % 8], acc = '#' + ('000000' + (color || 0x7A1F1F).toString(16)).slice(-6);
  const hat = p[4] % 5, tie = p[5];
  return `<svg width="44" height="56" viewBox="0 0 44 56" aria-hidden="true"><rect x="10" y="26" width="24" height="26" rx="3" fill="${suit}"/><rect x="19" y="26" width="6" height="14" fill="#EEE"/><rect x="21" y="28" width="2" height="12" fill="${tie === 0 ? '#AA1F1F' : tie === 1 ? acc : tie === 2 ? '#222' : '#C9A227'}"/><rect x="12" y="8" width="20" height="20" rx="4" fill="${skin}"/>${p[2] === 0 ? '' : `<rect x="12" y="8" width="20" height="${p[2] === 1 ? 5 : p[2] === 2 ? 8 : 4}" fill="${hair}"/>`}<rect x="16" y="16" width="3" height="3" fill="#222"/><rect x="25" y="16" width="3" height="3" fill="#222"/>${hat === 1 ? `<rect x="9" y="5" width="26" height="5" rx="2" fill="#111"/><rect x="13" y="0" width="18" height="7" fill="#111"/><rect x="13" y="5" width="18" height="2" fill="${acc}"/>` : hat === 2 ? `<rect x="12" y="2" width="20" height="8" rx="3" fill="${acc}"/>` : hat === 3 ? `<rect x="10" y="5" width="24" height="4" fill="#222"/><rect x="14" y="0" width="16" height="6" fill="#222"/>` : hat === 4 ? `<rect x="12" y="14" width="20" height="3" fill="#111"/>` : ''}<rect x="10" y="26" width="24" height="3" fill="${acc}"/></svg>`;
}
const ggBar = (v, max, col) => `<span class="gg-bar"><span style="width:${Math.max(0, Math.min(100, v * 100 / max))}%;background:${col || 'var(--pri,#4a7)'}"></span></span>`;
const ggHex = c => '#' + ('000000' + (c || 0x7A1F1F).toString(16)).slice(-6);
function ggRadar(ab, labels, col) {
  const n = ab.length || 5, R = 44, cx = 60, cy = 58;
  const pt = (i, k) => { const a = -Math.PI / 2 + i * 2 * Math.PI / n; return [Math.round((cx + Math.cos(a) * R * k) * 10) / 10, Math.round((cy + Math.sin(a) * R * k) * 10) / 10]; };
  const ring = k => Array.from({ length: n }, (_, i) => pt(i, k).join(',')).join(' ');
  const poly = ab.map((v, i) => pt(i, Math.max(0.06, Math.min(1, v / 100))).join(',')).join(' ');
  const axes = ab.map((v, i) => { const e = pt(i, 1); const l = pt(i, 1.3); return `<line x1="${cx}" y1="${cy}" x2="${e[0]}" y2="${e[1]}" stroke="rgba(255,255,255,.14)"/><text x="${l[0]}" y="${l[1] + 3}" text-anchor="middle" font-size="9" fill="#C9C2AE">${esc((labels || [])[i] || '')}</text>`; }).join('');
  return `<svg class="gg-radar" viewBox="0 0 120 118" width="132" height="130" aria-hidden="true">${[0.34, 0.67, 1].map(k => `<polygon points="${ring(k)}" fill="none" stroke="rgba(255,255,255,.14)"/>`).join('')}${axes}<polygon points="${poly}" fill="${col}" fill-opacity=".42" stroke="${col}" stroke-width="1.6"/></svg>`;
}
// ---- 組織ページ(作り直し): 左に名簿、右に選んだ手下の詳細と指令。色は組織の色が主役。入力欄は必ず濃い地に白い字。
const ggUI = { tab: 'org', sel: '' };
const GX_IC = {
  org: '<path d="M4 20V9l8-5 8 5v11M9 20v-6h6v6"/>', npc: '<circle cx="9" cy="8" r="3"/><path d="M3 20c0-3.3 2.7-6 6-6s6 2.7 6 6M16 6.5a3 3 0 0 1 0 5.5M18 14.5c2 .7 3.5 2.6 3.5 5.5"/>',
  hire: '<circle cx="10" cy="8" r="3.2"/><path d="M4 20c0-3.5 2.7-6 6-6s6 2.5 6 6M18 8v6M15 11h6"/>', ops: '<path d="M4 4l16 16M14 4h6v6M10 20H4v-6M4 10V4h6M20 14v6h-6"/>',
  log: '<path d="M6 3h9l4 4v14H6zM14 3v5h5M9 12h7M9 16h7"/>', IDLE: '<path d="M8 5v14M16 5v14"/>', WATCH: '<path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>',
  ERRAND: '<path d="M5 8h14l-1 12H6zM9 8V6a3 3 0 0 1 6 0v2"/>', GUARD: '<path d="M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z"/><path d="M9 12l2 2 4-4"/>',
  AID: '<path d="M8 12V5.5a1.5 1.5 0 0 1 3 0V11M11 10V4.5a1.5 1.5 0 0 1 3 0V11M14 10V6a1.5 1.5 0 0 1 3 0v8c0 4-2.5 7-6 7-3 0-5-2-6.5-4.5L3 13.5a1.5 1.5 0 0 1 2.4-1.6L8 14"/>',
  coin: '<circle cx="12" cy="12" r="8"/><path d="M12 7v10M9.5 9.5c0-1 1-1.7 2.5-1.7s2.5.7 2.5 1.7-1 1.5-2.5 1.7-2.5.8-2.5 1.8 1 1.7 2.5 1.7 2.5-.7 2.5-1.7"/>',
  shield: '<path d="M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z"/>', star: '<path d="M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z"/>',
};
const gxIc = (k, s) => `<svg class="gx-ic" width="${s || 18}" height="${s || 18}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${GX_IC[k] || ''}</svg>`;
const GX_TASKS = [
  ['IDLE', '待機', '何もせず待ちます。組織の守りに数えられます'],
  ['WATCH', '観戦(賭け)', '建っている競馬場の「ねらい目」のレースへ向かい、役職ランクに応じた馬券を買います。終わったら次のレースへ'],
  ['ERRAND', 'お使い', 'しばらく出かけて、報酬を持ち帰ります(1日の回数に上限があります)'],
  ['GUARD', '護衛', 'あなたのそばについて守ります(守りが2倍。そばに姿が出るのは護衛のときだけ)'],
  ['AID', 'お手伝い', '金庫破りの手伝いに備えて待ちます'],
];
const GX_RANKS = ['見習い', '下っ端', '兄貴分', '若頭', '右腕'];
const gxSigned = v => (v >= 0 ? '+' : '-') + G(Math.abs(v));
const gxWhen = ms => ms ? new Date(ms).toLocaleString('ja-JP', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' }) : '-';
/** 手下の賭けの1件: 賭けた内容・払戻・組織の取り分・収支 */
const gxBet = (b, withNpc) => `<li class="gx-bet ${b.done ? (b.payout > 0 ? 'hit' : 'miss') : 'wait'}"><div class="gx-bet-h"><b>${esc(b.race)}</b><small>${esc(b.venue)} ・ ${gxWhen(b.ms)}</small></div>
  <div class="gx-bet-b">${withNpc ? `<span>${esc(b.npcName)}</span>` : ''}<span>${esc(b.type)} ${esc(b.picks)}</span><span>賭け ${G(b.stake)}</span>${b.done ? `<span>払戻 ${G(b.payout)}</span><span>取り分 ${G(b.share)}</span><b class="${b.share - b.stake >= 0 ? 'up' : 'down'}">収支 ${gxSigned(b.share - b.stake)}</b>` : '<span class="gx-dim">結果待ち</span>'}</div></li>`;
const gxBetSum = t => `<div class="gx-stats"><span>賭け <b>${t.count}件</b>${t.pending ? `(結果待ち ${t.pending})` : ''}</span><span>当たり <b>${t.hit}件</b></span><span>賭けた額 <b>${G(t.stake)}</b></span><span>払戻 <b>${G(t.payout)}</b></span><span>組織の取り分 <b>${G(t.share)}</b></span><span>収支 <b class="${t.net >= 0 ? 'up' : 'down'}">${gxSigned(t.net)}</b></span></div>`;
const gxStars = (n, max) => Array.from({ length: max || 5 }, (_, i) => `<i class="${i < n ? 'on' : ''}"></i>`).join('');
async function vGang() {
  fastMs = 8000;
  const d = await api('gang');
  const L = d.label || '組織';
  if (!d.on) { shell('gang', L, `<div class="gx"><div class="gx-empty"><b>${esc(L)}は、いまお休み中です</b></div></div>`); return; }
  const o = d.org;
  const inv = (d.invites || []).map(i => `<div class="gx-invite"><span>「${esc(i.name)}」から誘い(${i.members}人)</span><span><button class="gx-btn pri" data-act="gg" data-op="accept" data-id="${esc(i.id)}">入る</button><button class="gx-btn" data-act="gg" data-op="decline" data-id="${esc(i.id)}">断る</button></span></div>`).join('');
  if (!o) {
    shell('gang', L, `<div class="gx">${inv ? `<section class="gx-card"><h3>誘い</h3>${inv}</section>` : ''}
      <section class="gx-start"><div class="gx-start-mark">${gxIc('org', 40)}</div><div><h2>${esc(L)}を作る</h2>
        <p>仲間を集め、手下(NPC)を雇って、競馬場で賭けさせたり、お使い・襲撃・取り立てに出したりできます。費用 <b class="num">${G(d.createCost)}</b> G(消えます)。</p>
        <div class="gx-row"><input type="text" id="gg-name" maxlength="${d.nameMax}" placeholder="名前(${d.nameMax}文字まで)"><button class="gx-btn pri" data-act="gg" data-op="create">作る</button></div>
        <p class="gx-note">襲撃は、相手の同意なしに行われます(財布の現金だけ・預金は奪えません・安全な場所やオフラインの人は対象外・クールダウンあり)。お金は銀行に預けて守りましょう。</p></div></section></div>`);
    return;
  }
  const can = o.can || {};
  const gc = ggHex(o.color), prog = o.nextRep ? Math.min(100, o.rep * 100 / o.nextRep) : 100;
  if (!o.npcs.some(n => n.id === ggUI.sel)) ggUI.sel = (o.npcs[0] || {}).id || '';
  const nav = [{ k: 'org', t: L }, { k: 'npc', t: `手下 ${o.npcs.length}/${o.slots}` }, { k: 'hire', t: '雇う' }, { k: 'ops', t: '作戦' }, { k: 'log', t: '記録' }]
    .map(x => `<button class="gx-tab ${ggUI.tab === x.k ? 'on' : ''}" data-act="ggtab" data-tab="${x.k}">${gxIc(x.k)}<span>${x.t}</span></button>`).join('');
  const hero = `<section class="gx-hero"><div class="gx-mono" aria-hidden="true"><span>${esc(o.name.slice(0, 1))}</span></div>
    <div class="gx-who"><h2>${esc(o.name)}</h2><div class="gx-rankline"><span class="gx-stars" title="ランク${o.rank}">${gxStars(o.rank, 5)}</span><b>${esc(o.rankName)}</b><span>あなたは ${esc(o.roleLabel)}</span></div>
      <div class="gx-meter" role="img" aria-label="評判 ${G(o.rep)}"><i style="width:${prog}%"></i></div><div class="gx-meter-t">評判 ${G(o.rep)}${o.nextRep ? ' ・ 次のランクまであと ' + G(Math.max(0, o.nextRep - o.rep)) : ' ・ 最高ランク'}</div></div>
    <div class="gx-fig"><div><small>${gxIc('coin', 14)} 組織の資金</small><b class="num">${G(o.treasury)}<em> G</em></b></div>
      <div class="gx-fig2"><span>${gxIc('shield', 14)} 守り <b>${o.defense}%</b></span><span>${gxIc('npc', 14)} 手下 <b>${o.npcs.length}/${o.slots}</b></span></div></div></section>`;
  let body = '';
  if (ggUI.tab === 'org') {
    const mem = o.members.map(m => `<li class="gx-mem ${m.online ? 'on' : ''}"><span class="gx-av">${esc(m.name.slice(0, 1))}<i title="${m.online ? 'オンライン' : 'オフライン'}"></i></span><span class="gx-mn"><b>${esc(m.name)}</b><small class="r-${esc(m.role)}">${esc(m.roleLabel)}</small></span><span class="gx-acts">${can.promote && m.role === 'MEMBER' ? `<button class="gx-btn sm" data-act="gg" data-op="promote" data-uuid="${esc(m.uuid)}" data-role="CAPTAIN">幹部にする</button>` : ''}${can.promote && m.role === 'CAPTAIN' ? `<button class="gx-btn sm" data-act="gg" data-op="promote" data-uuid="${esc(m.uuid)}" data-role="MEMBER">組員に戻す</button><button class="gx-btn sm" data-act="gg" data-op="transfer" data-uuid="${esc(m.uuid)}" data-sure="ボスを ${esc(m.name)} に譲りますか?">ボスを譲る</button>` : ''}${can.kick && m.role !== 'BOSS' && !(m.role === 'CAPTAIN' && o.role !== 'BOSS') ? `<button class="gx-btn sm bad" data-act="gg" data-op="kick" data-uuid="${esc(m.uuid)}" data-sure="${esc(m.name)} を追い出しますか?">追い出す</button>` : ''}</span></li>`).join('');
    body = `<div class="gx-grid"><section class="gx-card"><h3>仲間</h3><ul class="gx-list">${mem}</ul>
        ${can.invite ? `<div class="gx-row"><input type="text" id="gg-inv" placeholder="誘うプレイヤーの名前"><button class="gx-btn" data-act="gg" data-op="invite">誘う</button></div>` : ''}</section>
      <div class="gx-stack"><section class="gx-card"><h3>資金</h3><div class="gx-row"><label>金額 <input type="number" id="gg-amt" min="0" placeholder="0"> 万G</label><button class="gx-btn pri" data-act="gg" data-op="donate">入れる</button>${can.withdraw ? '<button class="gx-btn" data-act="gg" data-op="withdraw">引き出す(ボス)</button>' : ''}</div>
        <p class="gx-note">資金は、手下の給料・雇う費用・訓練・賭けの元手に使われます。ボスの引き出しは1日に上限があります。</p></section>
      <section class="gx-card"><h3>設定</h3><div class="gx-row">${o.role === 'BOSS' ? `<input type="text" id="gg-ren" maxlength="${d.nameMax}" value="${esc(o.name)}"><button class="gx-btn" data-act="gg" data-op="rename">名前を変える</button>` : ''}
        <button class="gx-btn" data-act="gg" data-op="leave" data-sure="${esc(L)}を抜けますか?">抜ける</button>${can.dissolve ? `<button class="gx-btn bad" data-act="gg" data-op="dissolve" data-sure="解散しますか?(資金は組員で分け、手下は去ります)">解散する</button>` : ''}</div>
        <p class="gx-note">ボスが長く来ないと、幹部(いなければ古参の組員)がボスを引き継ぎます。</p></section>
      <section class="gx-card"><h3>賭けの報告</h3><div class="gx-row"><button class="gx-btn ${o.betChat ? 'pri' : ''}" data-act="gg" data-op="betchat" data-on="${o.betChat ? '0' : '1'}">チャットで受け取る: ${o.betChat ? 'オン' : 'オフ'}</button></div>
        <p class="gx-note">手下が賭けたとき・結果が出たとき(当たり/はずれ・払戻・収支)を、あなたのゲーム内チャットに送ります。あなただけの設定で、初期はオフです。履歴は「記録」タブにいつでも残ります。</p></section></div></div>`;
  } else if (ggUI.tab === 'npc') {
    const dot = t => ({ IDLE: '#8A97A0', WATCH: '#5FB6E8', ERRAND: '#E8B85F', GUARD: '#5FD08F', AID: '#C58AE8', TRAIN: '#E8825F', RAID: '#E85F6B', COLLECT: '#E8825F' }[t] || '#8A97A0');
    const roster = o.npcs.map(n => `<button class="gx-rrow ${n.id === ggUI.sel ? 'on' : ''}" data-act="ggsel" data-npc="${n.id}"><span class="gx-rph">${ggLook(n.look, o.color)}</span><span class="gx-rtx"><b>${esc(n.name)} <small>Lv${n.lv}</small></b><span class="gx-stars sm">${gxStars(n.rank, 5)}</span></span><span class="gx-rtask"><i style="background:${dot(n.task)}"></i>${esc(n.taskLabel)}</span></button>`).join('');
    const n = o.npcs.find(x => x.id === ggUI.sel);
    let det = '<div class="gx-empty"><b>手下はまだいません</b><span>「雇う」から、候補を雇いましょう</span></div>';
    if (n) {
      const free = ['IDLE', 'WATCH', 'GUARD', 'AID'].includes(n.task);
      const why = !can.assign ? '指令は幹部以上が出せます' : !free ? `いま「${n.taskLabel}」の最中です${n.leftMin ? '(あと' + n.leftMin + '分)' : ''}` : '';
      const tiles = GX_TASKS.map(([t, lb, ds]) => `<button class="gx-tile ${n.task === t ? 'on' : ''}" data-act="gg" data-op="assign" data-npc="${n.id}" data-task="${t}" ${why ? 'disabled' : ''} title="${esc(ds)}">${gxIc(t, 22)}<b>${lb}</b><small>${n.task === t ? '実行中' : ''}</small></button>`).join('');
      const cur = GX_TASKS.find(x => x[0] === n.task);
      const ab = n.ab.map((v, i) => `<div class="gx-ab"><span>${esc(d.abil[i])}</span>${ggBar(v, 100, gc)}<b class="num">${v}</b>${can.train && n.task !== 'TRAIN' ? `<button class="gx-btn xs" data-act="gg" data-op="train" data-npc="${n.id}" data-what="a:${i}" title="${esc(d.abil[i])}を鍛える">+</button>` : ''}</div>`).join('');
      const sk = n.skills.map(s => `<span class="gx-chip" title="${esc(s.desc)}">${esc(s.name)} Lv${s.lv}</span>`).join('') || '<span class="gx-dim">スキルなし</span>';
      const lrn = n.learn || [];
      const okOpts = lrn.filter(s => s.ok).map(s => `<option value="s:${s.id}">${esc(s.cat)} / ${esc(s.name)} ${s.cur ? 'Lv' + s.cur + ' → Lv' + s.next : '(新しく覚える→Lv1)'}</option>`).join('');
      const lockOpts = lrn.filter(s => !s.ok && s.cur < 5).map(s => `<option value="" disabled>${esc(s.cat)} / ${esc(s.name)}(段階${s.tier}) — ${esc(s.why)}</option>`).join('');
      const skillOpts = okOpts + (lockOpts ? `<optgroup label="まだ選べない">${lockOpts}</optgroup>` : '');
      const ex = Math.min(100, n.xp * 100 / Math.max(1, n.need));
      det = `<article class="gx-det"><div class="gx-dtop"><div class="gx-photo">${ggLook(n.look, o.color)}<span>No.${esc(String(n.id).slice(-3))}</span></div>
          <div class="gx-dname"><h3>${esc(n.name)} <small>Lv${n.lv}</small></h3><div class="gx-rankline"><span class="gx-stars">${gxStars(n.rank, 5)}</span><b>${esc(n.rankName)}</b></div>
            <div class="gx-kv"><span>経験 <i class="gx-xp"><b style="width:${ex}%"></b></i> ${n.xp}/${n.need}</span><span>信頼 ${n.trust}${ggBar(n.trust, 100, n.trust < 30 ? '#E85F6B' : '#5FD08F')}</span><span>給料 ${G(n.wage)}/日${n.unpaid ? ` <b class="bad">未払い${n.unpaid}日</b>` : ''}</span></div></div>
          ${ggRadar(n.ab, d.abil, gc)}</div>
        <div class="gx-sec"><h4>指令</h4><div class="gx-tiles">${tiles}</div>
          <p class="gx-why ${why ? 'warn' : ''}">${why ? esc(why) : esc(cur ? cur[2] : '')}</p>
          ${n.watching ? `<p class="gx-live">${n.arrived ? '● 競馬場で観戦中' : '● 競馬場へ移動中'}</p>` : ''}</div>
        <div class="gx-sec"><h4>役職 <small>賭ける額・買える券種・給料が変わります</small></h4>
          <div class="gx-rankrow"><button class="gx-btn" data-act="gg" data-op="rank" data-npc="${n.id}" data-rank="${n.rank - 1}" ${can.assign && n.rank > 1 ? '' : 'disabled'}>▼ ${n.rank > 1 ? GX_RANKS[n.rank - 2] : '-'}</button>
            <span class="gx-rankcur"><span class="gx-stars">${gxStars(n.rank, 5)}</span><b>${esc(n.rankName)}</b></span>
            <button class="gx-btn" data-act="gg" data-op="rank" data-npc="${n.id}" data-rank="${n.rank + 1}" ${can.assign && n.rank < 5 ? '' : 'disabled'}>▲ ${n.rank < 5 ? GX_RANKS[n.rank] : '-'}${n.rank < 5 && !n.canRankUp ? `<small>(Lv${n.rankNeedLv}〜)</small>` : ''}</button></div>
          <div class="gx-stats"><span>賭け額 <b>${G(n.stake)}</b></span><span>券種 <b>${n.betTier}段階まで</b></span><span>目利き <b>${n.sense}%</b></span><span>今日 <b>${n.betsToday}回</b></span><span>賭け <b>${n.bets}回(当たり${n.wins})</b></span><span>稼ぎ <b>${G(n.earned)}</b></span></div></div>
        <div class="gx-sec"><h4>賭けの成績 <small>${(n.betStats || {}).count || 0}件</small></h4>${gxBetSum(Object.assign({ count: 0, hit: 0, pending: 0, stake: 0, payout: 0, share: 0, net: 0 }, n.betStats || {}))}
          ${(n.betLog || []).length ? `<ul class="gx-bets">${n.betLog.slice(0, 8).map(b => gxBet(b, false)).join('')}</ul>` : '<p class="gx-note">まだ賭けていません。「観戦(賭け)」を命じると、競馬場へ行って馬券を買います。</p>'}</div>
        <div class="gx-sec"><h4>能力</h4><div class="gx-abs">${ab}</div></div>
        <div class="gx-sec"><h4>スキル <small>${n.skills.length}/${n.slots}</small></h4><div>${sk}</div>
          ${can.train ? `<div class="gx-row"><select id="gg-sk-${n.id}" ${n.task === 'TRAIN' ? 'disabled' : ''}>${skillOpts || '<option value="">(いま訓練できるスキルなし)</option>'}</select><button class="gx-btn" data-act="gg" data-op="trainsel" data-npc="${n.id}">スキルを訓練</button></div><p class="gx-note">段階の高いスキルは、同じ系統の1つ下の段階のスキルを覚えてから選べます。</p>` : ''}</div>
        ${can.hire ? `<div class="gx-sec gx-end"><button class="gx-btn bad sm" data-act="gg" data-op="fire" data-npc="${n.id}" data-sure="${esc(n.name)} を辞めさせますか?">辞めさせる</button></div>` : ''}</article>`;
    }
    body = `<div class="gx-split"><aside class="gx-roster">${roster || '<div class="gx-dim pad">手下はいません</div>'}</aside>${det}</div>`;
  } else if (ggUI.tab === 'ops') {
    const idle = o.npcs.filter(n => ['IDLE', 'WATCH', 'GUARD', 'AID'].includes(n.task));
    const ops = (o.ops || []).map(r => `<li>${esc(r.target)} のもとへ ${r.npcs}人(あと${r.leftMin}分)</li>`).join('');
    body = `<div class="gx-grid">${ops ? `<section class="gx-card wide"><h3>出ている襲撃</h3><ul class="gx-plain">${ops}</ul></section>` : ''}
      <section class="gx-card"><h3>襲撃${can.raid ? '' : ' <small>(幹部以上)</small>'}</h3>
        <p class="gx-note">オンラインで、安全な場所にいない人だけが対象です。着くまで数分かかり、そのあいだ相手に知らせが出ます。奪えるのは財布の現金の一部だけ(預金は奪えません)。成功率は手下の能力・スキルと、相手の組織の守りで決まります。</p>
        <div class="gx-row"><select id="gg-tg"><option value="">相手をえらぶ</option>${(d.targets || []).map(t => `<option value="${esc(t.uuid)}">${esc(t.name)}</option>`).join('')}</select></div>
        <div class="gx-row">${idle.map(n => `<label class="gx-pick"><input type="checkbox" class="gg-rn" value="${n.id}"><span>${esc(n.name)}</span></label>`).join('') || '<span class="gx-dim">向かえる手下がいません</span>'}</div>
        <div class="gx-row"><button class="gx-btn pri" data-act="gg" data-op="raid" ${can.raid ? '' : 'disabled'}>襲撃に向かわせる</button></div></section>
      <section class="gx-card"><h3>取り立て</h3><p class="gx-note">銀行の借金を期限までに返せなかった人から、財布の現金を取り立てます(手数料は銀行の金庫から)。いま対象: <b>${d.debtors}人</b></p>
        <div class="gx-row">${idle.map(n => `<button class="gx-btn sm" data-act="gg" data-op="collect" data-npc="${n.id}" ${can.assign && d.debtors ? '' : 'disabled'}>${esc(n.name)}を行かせる</button>`).join('') || '<span class="gx-dim">向かえる手下がいません</span>'}</div></section></div>`;
  } else if (ggUI.tab === 'hire') {
    body = `<section class="gx-card"><h3>今日の候補 <small>1営業日ごとに入れ替わります・手下 ${o.npcs.length}/${o.slots}人 ・ ランクが上がると持てる手下が増えます</small></h3>
      <div class="gx-cands">${o.recruits.map(c => `<div class="gx-cand"><div class="gx-photo sm">${ggLook(c.look, o.color)}</div><div class="gx-cmain"><b>${esc(c.name)}</b><span class="gx-dim">${c.ab.map((v, i) => d.abil[i] + v).join(' ・ ')}</span><div>${c.skills.length ? c.skills.map(s => `<span class="gx-chip">${esc(s)}</span>`).join('') : '<span class="gx-dim">スキルなし</span>'}</div></div><div class="gx-cbuy"><b class="num">${G(c.cost)} G</b><button class="gx-btn pri" data-act="gg" data-op="hire" data-idx="${c.idx}" ${c.hired || !can.hire ? 'disabled' : ''}>${c.hired ? '雇った' : '雇う'}</button></div></div>`).join('')}</div></section>
      <section class="gx-card"><h3>スキル一覧 <small>${d.skills.length}種類</small></h3>${[...new Set(d.skills.map(s => s.cat))].map(c => `<div class="gx-skrow"><b>${esc(c)}</b>${d.skills.filter(s => s.cat === c).map(s => `<span class="gx-chip" title="${esc(s.desc)}(${esc(s.abilName)} ${s.need}以上)">${esc(s.name)}</span>`).join('')}</div>`).join('')}<p class="gx-note">スキルは、必要な能力があれば訓練で覚えられ、最大Lv5まで育ちます。</p></section>`;
  } else {
    body = `<section class="gx-card"><h3>賭けの履歴 <small>新しい順・最大60件</small></h3>${gxBetSum(Object.assign({ count: 0, hit: 0, pending: 0, stake: 0, payout: 0, share: 0, net: 0 }, o.betTotals || {}))}
      ${(o.bets || []).length ? `<ul class="gx-bets">${o.bets.map(b => gxBet(b, true)).join('')}</ul>` : '<p class="gx-note">まだ賭けていません。</p>'}</section>
      <section class="gx-card"><h3>できごと</h3><ul class="gx-log">${o.log.map(l => `<li>${esc(l)}</li>`).join('') || '<li class="gx-dim">まだありません</li>'}</ul></section>`;
  }
  shell('gang', L, `<div class="gx" style="--gc:${gc}">${inv ? `<section class="gx-card"><h3>誘い</h3>${inv}</section>` : ''}${hero}<nav class="gx-nav" aria-label="組織のメニュー">${nav}</nav>${body}</div>`);
}
const inv = { tab: 'pay', to: '', toName: '', money: '', lines: [], found: null, foundKind: '' };
const invSum = m => (m.summary || '');
const invState = s => ({ PAID: '支払い済み', DECLINED: '断られた', CANCELED: '取り下げ', EXPIRED: '期限切れ' }[s] || '未払い');
async function vInvoices() {
  fastMs = 10000;
  const d = await api('invoices');
  ME.invoicesPending = d.pending;
  if (!d.enabled) { shell('invoices', '請求書', '<div class="panel empty"><b>請求書は、いまお休み中です</b></div>'); return; }
  const tabs = `<div class="row" style="margin-bottom:12px">${[['pay', `支払う${d.inbox.pending.length ? ' (' + d.inbox.pending.length + ')' : ''}`], ['make', '請求する'], ['sent', '請求した一覧']].map(([k, l]) => `<button class="btn ${inv.tab === k ? 'pri' : ''}" data-act="invtab" data-t="${k}">${l}</button>`).join('')}<span class="small muted" style="margin-left:auto">所持金 <b class="num">${G(d.balance)}</b> G</span></div>`;
  let body = '';
  if (inv.tab === 'pay') {
    const hist = d.inbox.history.slice(0, 10).map(h => `<li class="small muted">${esc(h.fromName)} ${esc(invSum(h))} [${invState(h.state)}]</li>`).join('');
    body = (d.inbox.pending.length ? d.inbox.pending.map(v => `<div class="panel inv ${v.canPay ? '' : 'blocked'}"><div class="row sb"><h3>${esc(v.fromName)} さんから <small>あと ${Math.max(1, Math.floor(v.remainingMs / 3600000))}時間</small></h3></div>
      <ul class="inv-lines">${v.money > 0 ? `<li class="${v.moneyOk ? 'ok' : 'ng'}">${v.moneyOk ? '✔' : '✘'} お金 <b class="num">${esc(v.moneyText)}</b></li>` : ''}${(v.lines || []).map(l => `<li class="${l.ok ? 'ok' : 'ng'}">${l.ok ? '✔' : '✘'} ${esc(l.name)} ×${l.n}${l.k === 'sp' ? '(闇市)' : ''} <span class="small muted">持っている: ${l.have < 0 ? '?' : l.have}</span></li>`).join('')}</ul>
      ${v.note ? `<div class="small muted">メモ: ${esc(v.note)}</div>` : ''}${v.blockReason ? `<div class="small" style="color:var(--bad)">${esc(v.blockReason)}</div>` : ''}
      <div class="row" style="margin-top:8px"><button class="btn pri" data-act="invpay" data-id="${esc(v.id)}" ${v.canPay ? '' : 'disabled'}>支払う</button><button class="btn" data-act="invdecline" data-id="${esc(v.id)}">断る</button></div></div>`).join('') : '<div class="panel empty"><b>請求されているものはありません</b></div>')
      + (hist ? `<div class="panel" style="margin-top:12px"><h3>これまで</h3><ul class="inv-hist">${hist}</ul></div>` : '');
  } else if (inv.tab === 'sent') {
    const hist = d.sent.history.slice(0, 15).map(h => `<li class="small muted">${esc(h.toName)} さんへ ${esc(invSum(h))} [${invState(h.state)}]</li>`).join('');
    body = `<div class="panel"><h3>未払いの請求</h3>${d.sent.pending.length ? `<ul class="inv-hist">${d.sent.pending.map(v => `<li class="row sb"><span>${esc(v.toName)} さんへ ${esc(invSum(v))} <span class="small muted">あと${Math.max(1, Math.floor(v.remainingMs / 3600000))}時間</span></span><button class="btn sm" data-act="invcancel" data-id="${esc(v.id)}">取り下げ</button></li>`).join('')}</ul>` : '<div class="small muted">ありません</div>'}</div>${hist ? `<div class="panel" style="margin-top:12px"><h3>これまで</h3><ul class="inv-hist">${hist}</ul></div>` : ''}`;
  } else {
    const nearby = (d.nearby || []).map(n => `<button class="btn sm" data-act="invto" data-u="${esc(n.uuid)}" data-n="${esc(n.name)}">近く: ${esc(n.name)}</button>`).join(' ');
    let found = '';
    if (inv.found) found = inv.foundKind === 'player'
      ? `<div class="inv-found">${inv.found.length ? inv.found.map(f => `<button class="btn sm" data-act="invto" data-u="${esc(f.uuid)}" data-n="${esc(f.name)}">${esc(f.name)}${f.online ? '(オンライン)' : ''}</button>`).join(' ') : '<span class="small muted">見つかりませんでした</span>'}</div>`
      : `<div class="inv-found">${inv.found.length ? inv.found.map((f, i) => `<div class="row"><span>${esc(f.name)}</span><button class="btn sm" data-act="invadd" data-i="${i}" data-n="1">+1</button><button class="btn sm" data-act="invadd" data-i="${i}" data-n="16">+16</button><button class="btn sm" data-act="invadd" data-i="${i}" data-n="64">+64</button></div>`).join('') : '<span class="small muted">見つかりませんでした</span>'}</div>`;
    body = `<div class="panel"><h3>1. 請求する相手 <small>${inv.toName ? esc(inv.toName) + ' さん' : 'まだ選んでいません'}</small></h3>
      <div class="row">${nearby || '<span class="small muted">近くにプレイヤーはいません</span>'}</div>
      <div class="row" style="margin-top:8px"><input type="text" id="inv-q" placeholder="名前・アイテム名(日本語 or 英語)で検索" style="flex:1;min-width:180px"><button class="btn" data-act="invsearch" data-k="player">相手を探す</button><button class="btn" data-act="invsearch" data-k="item">アイテムを探す</button></div>${found}</div>
      <div class="panel" style="margin-top:12px"><h3>2. 請求する内容 <small>お金とアイテムは同時にできます</small></h3>
      <label class="row">お金 <input type="number" id="inv-money" min="0" value="${esc(inv.money)}" style="width:140px"> 万G</label>
      ${inv.lines.length ? `<ul class="inv-lines" style="margin-top:8px">${inv.lines.map((l, i) => `<li class="row sb"><span>${esc(l.name)} ×<input type="number" class="inv-n" data-i="${i}" min="1" value="${l.n}" style="width:80px"></span><button class="btn sm" data-act="invdel" data-i="${i}">消す</button></li>`).join('')}</ul>` : '<div class="small muted" style="margin-top:6px">アイテムは、上の「アイテムを探す」から追加します(マイクラの全アイテムと、闇市のアイテム)</div>'}
      <label class="row" style="margin-top:8px">メモ <input type="text" id="inv-note" maxlength="60" placeholder="(なくてもOK)" style="flex:1"></label>
      <div class="row" style="margin-top:10px"><button class="btn pri" data-act="invsend">請求書を送る</button></div>
      ${d.mc ? '' : '<div class="small muted" style="margin-top:6px">※このサーバーではマイクラのアイテムは請求できません(お金と闇市のアイテムのみ)</div>'}</div>`;
  }
  shell('invoices', '請求書', `${tabs}${body}`);
}
// ---------------------------------------------------------------- ジョブ
const jb = { tab: 'main' };
const JB_ICON = { VET: KI('j_vet'), TRAINER: KI('j_trainer'), JOCKEY: KI('j_jockey'), FARRIER: KI('j_farrier'), SCOUT: KI('j_scout') };
const JB_STYLES = [['NIGE', '逃げ'], ['SENKO', '先行'], ['SASHI', '差し'], ['OIKOMI', '追込']];
function jbBar(v, max, w) { const p = Math.max(0, Math.min(100, Math.round(v / Math.max(1, max) * 100))); return `<span class="jb-bar"><i style="width:${p}%"></i></span>`; }
async function vJobs() {
  fastMs = 10000;
  const d = await api('jobs');
  if (!d.enabled) { shell('jobs', 'ジョブ', '<div class="panel empty"><b>ジョブは、いまお休み中です</b></div>'); return; }
  const me = d.me, pend = d.contracts.filter(c => c.canAccept).length + d.reqs.length;
  const tabs = [['main', me ? me.label : 'ジョブ'], ['hire', '契約をたのむ'], ['contracts', `契約${pend ? ' (' + pend + ')' : ''}`], ['board', '依頼ボード'], ['leaders', 'リーディング']];
  if (me && me.job === 'TRAINER') { tabs.push(['entry', '出走登録']); tabs.push(['care', '預かった馬の世話']); }
  if (me && me.job === 'SCOUT') tabs.push(['wild', `捕まえた馬${(d.caught || []).length ? ' (' + d.caught.length + ')' : ''}`]);
  if (me && (me.job === 'JOCKEY' || me.job === 'TRAINER')) tabs.push(['train', '訓練場']);
  if (me && (me.job === 'FARRIER' || (d.gears || []).length || (d.shelf || []).length)) tabs.push(['gear', `装備${(d.shelf || []).length ? ' (' + d.shelf.length + ')' : ''}`]);
  tabs.push(['fair', `ジョブフェス${((d.fair || {}).active || []).some(x => x.mine) ? ' ●' : ''}`]);
  if (me) tabs.push(['fac', '施設']);
  if (!tabs.some(t => t[0] === jb.tab)) jb.tab = 'main';
  const tb = `<div class="row" style="margin-bottom:12px">${tabs.map(([k, l]) => `<button class="btn ${jb.tab === k ? 'pri' : ''}" data-act="jbtab" data-t="${k}">${esc(l)}</button>`).join('')}</div>`;
  let body = '';
  if (jb.tab === 'main') body = jbMain(d, me);
  else if (jb.tab === 'hire') body = jbHire(d);
  else if (jb.tab === 'contracts') body = jbContracts(d);
  else if (jb.tab === 'board') body = jbBoard(d, me);
  else if (jb.tab === 'leaders') body = jbLeaders(d);
  else if (jb.tab === 'care') body = jbCare(d);
  else if (jb.tab === 'wild') body = jbWild(d);
  else if (jb.tab === 'train') body = jbTrain(d);
  else if (jb.tab === 'gear') body = jbGear(d);
  else if (jb.tab === 'fair') body = jbFair(d);
  else if (jb.tab === 'fac') body = jbFac(d, me);
  else body = jbEntry(d);
  shell('jobs', 'ジョブ', tb + (jb.tab === 'main' ? jbFairBanner(d) : '') + body);
}
function jbMain(d, me) {
  if (!me) {
    const rem = (d.remembered || []).map(r => `${esc(r.label)}(ランク${r.rank})`).join('、');
    return `<div class="panel"><h3>ジョブに就く <small>登録料 ${G(d.joinFee)}G</small></h3><p class="small muted">メインは馬主、ジョブはサブです。ひとつだけ就けます。ジョブチェンジは1日 ${d.changeMax}回まで(きょうはあと <b>${d.changeLeft}回</b>・毎朝${d.resetHour}時に戻ります)。辞めても、ランクと能力は記録されます${rem ? '(いま記録があるジョブ: ' + rem + ')' : ''}。</p>
      <div class="grid g2">${d.jobs.map(j => `<div class="panel"><h3>${JB_ICON[j.id] || ''} ${esc(j.label)} <small>${j.count}人</small></h3><p class="small muted">${esc(j.desc)}</p><button class="btn pri" data-act="jbjoin" data-job="${j.id}">${esc(j.label)}になる</button></div>`).join('')}</div></div>`;
  }
  const next = me.rank >= 5 ? '最高ランクです' : `次のランクまで あと ${G(Math.max(0, me.nextXp - me.xp))}(経験値 ${G(me.xp)} / ${G(me.nextXp)})`;
  let h = `<div class="grid g2"><div class="panel"><h3>${JB_ICON[me.job] || ''} ${esc(me.label)} <small>ランク${me.rank} ${esc(me.rankName)}</small></h3>
    ${jbBar(me.xp - me.prevXp, Math.max(1, me.nextXp - me.prevXp))}<p class="small muted">${next}</p>
    <dl class="kv"><dt>スキルポイント</dt><dd class="num">${me.points}</dd><dt>これまでの仕事</dt><dd class="num">${me.totalWork}回</dd><dt>ジョブチェンジ</dt><dd>きょうはあと ${d.changeLeft} / ${d.changeMax}回</dd>${me.job === 'VET' ? `<dt>医療費(1回)</dt><dd class="num">${G(me.vetFee)}G</dd>` : ''}</dl>
    <div class="row" style="margin-top:10px"><button class="btn" data-act="jbleave">ジョブを辞める</button></div></div>`;
  if (me.statList.length) {
    h += `<div class="panel"><h3>能力 <small>いまのランクの上限 ${me.cap}</small></h3><ul class="jb-stats">${me.statList.map(s => `<li><span>${esc(s.label)}</span>${jbBar(s.value, 100)}<b class="num">${s.value}</b><button class="btn sm" data-act="jbspecial" data-stat="${s.id}" title="${G(s.cost)}G">特訓</button></li>`).join('')}</ul>
      <p class="small muted">特訓は ${me.specialWaitMin > 0 ? '<b>あと' + me.specialWaitMin + '分</b>あとに' : 'いまできます'}(1回 ${G(me.statList[0].cost)}G〜・能力が高いほど高くなります)。総合力 <b>${me.rating}</b></p>
      ${me.itemList.length ? `<h4 style="margin:10px 0 4px">能力アイテム <small>きょうはあと ${me.itemLeft}個</small></h4><ul class="small muted">${me.itemList.map(i => `<li>${esc(i.name)} → ${esc(i.stat)} +${i.gain}(ランク${i.minRank}から)</li>`).join('')}</ul><p class="small muted">ジョブ手帳(マイクラ内)で、持ち物のアイテムを使えます。</p>` : ''}</div>`;
  } else h += `<div class="panel"><h3>このジョブについて</h3><p class="small muted">${esc((d.jobs.find(j => j.id === me.job) || {}).desc || '')}</p><p class="small muted">${me.job === 'VET' ? '倒れた人(ダウン)がいると、ジョブ手帳とログに知らせが届きます。受けると場所と距離がわかり、近づいて、倒れている人を右クリックで手当てして、蘇生します。' : 'このジョブの道具・作業は、順次ふえていきます。'}</p></div>`;
  h += '</div>';
  if (me.skillList.length) {
    const have = me.skillList.filter(s => s.have).length;
    h += `<div class="panel"><h3>スキル <small>ポイント ${me.points} ・ 覚えた ${have}/${me.skillList.length}</small></h3>
      <p class="small muted">「前に必要」があるスキルは、そのスキルを先に覚えると解放されます。ランクが上がるほど深いスキルが出ます。覚えたスキルは、${G(me.skillResetFee || 0)}G で全部忘れて、ポイントを取り戻せます。</p>
      <div class="grid g2">${me.skillList.map(s => `<div class="jb-skill ${s.have ? 'have' : ''}"><b>${esc(s.name)}</b> <small>ランク${s.minRank}〜 / ${s.cost}pt</small>${s.req ? `<div class="small muted">前に必要: ${esc(s.reqName || s.req)}${s.locked ? ' (まだ)' : ' (済)'}</div>` : ''}<div class="small muted">${esc(s.desc)}</div>${s.have ? '<span class="small">覚えています</span>' : `<button class="btn sm" data-act="jbskill" data-id="${s.id}" ${me.rank >= s.minRank && me.points >= s.cost && !s.locked ? '' : 'disabled'}>覚える</button>`}</div>`).join('')}</div>
      ${have ? `<div class="row" style="margin-top:10px"><button class="btn" data-act="jbskillreset">スキルをリセットする</button></div>` : ''}</div>`;
  }
  if (me.job === 'TRAINER' || me.job === 'JOCKEY') {
    h += `<div class="panel"><h3>依頼の受け付け</h3><div class="row"><button class="btn ${me.accepting ? 'pri' : ''}" data-act="jbacc" data-on="${me.accepting ? 0 : 1}">${me.accepting ? '受け付けています(押すと停止)' : '停止中(押すと再開)'}</button></div>
      ${me.job === 'JOCKEY' ? `<label class="row" style="margin-top:8px">騎乗料(1レース・万G) <input type="number" id="jb-fee" min="0" max="${Math.floor(me.feeMax / 10000)}" value="${Math.floor(me.rideFee / 10000)}" style="width:140px"><button class="btn" data-act="jbfee">決める</button></label><p class="small muted">新しい契約から使われます。いまの契約を変えるには、馬主の承認が要ります。</p>`
        : `<label class="row" style="margin-top:8px">希望する賞金の分け前(%) <input type="number" id="jb-wish" min="${me.shareMin}" max="${me.shareMax}" value="${me.shareWish}" style="width:100px"><button class="btn" data-act="jbwish">決める</button></label><p class="small muted">預かっている馬 ${me.held} / ${me.trainerCap}頭まで</p>`}</div>`;
  }
  return h;
}
const BD_STATE = { OPEN: '受付中', DONE: '完了', CANCELLED: '取り消し', EXPIRED: '期限切れ' };
const JB_GROWTH = [['EARLY', '早熟'], ['SEMI_EARLY', '早め'], ['NORMAL', '普通'], ['SEMI_LATE', '遅め'], ['LATE', '晩成']];
function jbBoard(d, me) {
  const b = d.board || { mine: [], open: [], standing: [] };
  const rankOpt = [1, 2, 3, 4, 5].map(r => `<option value="${r}">ランク${r}以上</option>`).join('');
  const horseOpt = d.horses.map(h => `<option value="${esc(h.id)}">${esc(h.name)}</option>`).join('');
  const kindOpt = (d.gearKinds || []).map(k => `<option value="${esc(k.id)}">${esc(k.label)}</option>`).join('');
  const C = d.candidates || { FARRIER: [], SCOUT: [] };
  const cand = (lbl, l) => l.length ? `<optgroup label="${lbl}">${l.map(c => `<option value="${esc(c.uuid)}">${esc(c.name)}(ランク${c.rank}・信用${c.rep})</option>`).join('')}</optgroup>` : '';
  const sel = (id, opts, any) => `<select id="${id}"><option value="">${any}</option>${opts.map(([k, l]) => `<option value="${k}">${esc(l)}</option>`).join('')}</select>`;
  const form = `<div class="panel"><h3>${KI('scroll')} 依頼を出す <small>報酬は出すときに預かり、完了で相手へ(手数料${b.feePct}%を引いて)・取り消しや期限切れで返ります</small></h3>
    <div class="row"><select id="bd-type"><option value="GEAR">馬鉄屋へ: 装備を作って納めてほしい</option><option value="APPRAISE">馬探屋へ: 自分の馬を見立ててほしい</option><option value="HUNT">馬探屋へ: 条件に合う野生の馬を探して渡してほしい(血統探し)</option></select></div>
    <div class="row" style="margin-top:6px"><label>装備 <select id="bd-kind">${kindOpt}</select></label><label>最低ランク <select id="bd-rank">${rankOpt}</select></label>
      <label>鑑定する馬 <select id="bd-horse">${horseOpt || '<option value="">(馬がいません)</option>'}</select></label></div>
    <div class="row" style="margin-top:6px"><label>血統探し:</label>${sel('bd-sex', [['COLT', '牡'], ['FILLY', '牝']], '性別を問わない')}${sel('bd-style', JB_STYLES, '脚質を問わない')}${sel('bd-growth', JB_GROWTH, '成長型を問わない')}
      <label>素質 <select id="bd-q">${[1, 2, 3, 4, 5].map(q => `<option value="${q}">★${q}以上</option>`).join('')}</select></label></div>
    <div class="row" style="margin-top:6px"><label>指名 <select id="bd-target"><option value="">だれでも(掲示板に出す)</option>${cand('馬鉄屋', C.FARRIER)}${cand('馬探屋', C.SCOUT)}</select></label>
      <label>継続注文(回数) <input type="number" id="bd-times" min="1" max="${b.standTimes}" value="1" style="width:80px" title="2回以上にすると、前の依頼が終わるたびに、同じ依頼を自動で出し続けます"></label></div>
    <label class="row" style="margin-top:8px">報酬(1回・万G) <input type="number" id="bd-reward" min="0" value="${Math.max(30, Math.floor(b.rewardMin / 10000))}" style="width:140px"><button class="btn pri" data-act="bdpost">依頼を出す</button></label>
    <p class="small muted">同時に${b.maxOpen}件まで・${b.expireHours}時間で期限切れ。装備は、納められると あなたの持ち物(装備)になり、血統探しの馬は、あなたの牧場に届きます(牧場に空きが必要)。血統探しの報酬は ${G(b.huntRewardMin)}G 以上。
      指名すると、その人にだけ見えます。継続注文は、回数ぶんの報酬を先に預かり(同時に${b.standMax}件まで・${b.standEveryMin}分あけて1件ずつ)、やめると残りが返ります。馬の鑑定は継続注文にできません。</p></div>`;
  const stand = (b.standing || []).length ? `<div class="panel"><h3>継続注文</h3>${b.standing.map(s => `<div class="row sb" style="padding:6px 0;border-bottom:1px solid var(--line)"><span><b>${esc(s.what)}</b> ・ 1回 ${G(s.reward)}G ・ ${s.active ? `残り ${s.remaining}回(全${s.total}回)・預かり ${G(s.escrow)}G${s.target ? ' ・ 指名 ' + esc(s.target) : ''}` : '<span class="muted">終了</span>'}</span>${s.active ? `<button class="btn sm" data-act="bdstandcancel" data-id="${esc(s.id)}">やめる</button>` : ''}</div>`).join('')}</div>` : '';
  const mine = b.mine.length ? `<div class="panel"><h3>自分の依頼</h3>${b.mine.map(r => `<div class="row sb" style="padding:6px 0;border-bottom:1px solid var(--line)"><span><b>${esc(r.jobLabel)}へ: ${esc(r.what)}</b>${r.minRank > 1 ? ' (ランク' + r.minRank + '以上)' : ''}${r.target ? ' ・ 指名 ' + esc(r.target) : ''} ・ 報酬 ${G(r.reward)}G ・ ${BD_STATE[r.state] || r.state}${r.state === 'OPEN' ? ' ・ あと' + Math.floor(r.leftMin / 60) + '時間' + (r.leftMin % 60) + '分' : ''}${r.worker ? ' ・ ' + esc(r.worker) + ' さん' : ''}${r.standing ? ' ・ 継続注文' : ''}${(r.result || []).length ? '<div class="small muted">' + r.result.map(esc).join(' / ') + '</div>' : ''}</span>${r.state === 'OPEN' ? `<button class="btn sm" data-act="bdcancel" data-id="${esc(r.id)}">${r.standing ? '注文をやめる' : '取り消す'}</button>` : ''}</div>`).join('')}</div>` : '';
  const free = (d.gears || []).filter(g => !g.horseId && !g.broken);
  const hunters = (r) => (d.caughtHorses || []).filter(h => (!r.sex || r.sex === h.sex) && (!r.style || r.style === h.style) && (!r.growth || r.growth === h.growth) && h.q >= (r.minQ || 1));
  const open = (me && (me.job === 'FARRIER' || me.job === 'SCOUT')) ? `<div class="panel"><h3>引き受けられる依頼 <small>${esc(me.label)}向け・信用 ${b.rep}</small></h3>${b.open.length ? b.open.map(r => {
    let act;
    if (r.type === 'GEAR') { const ok = free.filter(g => g.kind === r.kind && g.makerRank >= r.minRank); act = ok.length ? `<select id="bd-g-${esc(r.id)}">${ok.map(g => `<option value="${esc(g.id)}">${esc(g.label)} ランク${g.makerRank}作・耐久${g.dur}</option>`).join('')}</select><button class="btn pri sm" data-act="bdgear" data-id="${esc(r.id)}">納めて引き受ける</button>` : '<span class="small muted">合う装備がありません</span>'; }
    else if (r.type === 'HUNT') { const ok = hunters(r); act = ok.length ? `<select id="bd-h-${esc(r.id)}">${ok.map(h => `<option value="${esc(h.id)}">${esc(h.name)}(${esc(h.sexLabel)}・${esc(h.styleLabel)}・${esc(h.growthLabel)}・★${h.q})</option>`).join('')}</select><button class="btn pri sm" data-act="bdhunt" data-id="${esc(r.id)}">渡して引き受ける</button>` : '<span class="small muted">条件に合う、捕まえた馬がいません</span>'; }
    else act = `<button class="btn pri sm" data-act="bdappraise" data-id="${esc(r.id)}">鑑定して引き受ける</button>`;
    return `<div class="row sb" style="padding:6px 0;border-bottom:1px solid var(--line)"><span>${r.toMe ? '<span class="tag">あなたへ指名</span> ' : ''}${r.npc ? '<span class="tag">街の依頼</span> ' : ''}<b>${esc(r.what)}</b>${r.minRank > 1 ? ' (ランク' + r.minRank + '以上)' : ''} ・ ${esc(r.owner)}${r.npc ? '' : ' さん'} ・ 受け取り ${G(r.pay)}G${r.bonusPct > 0 ? ' <b>(+' + r.bonusPct + '%の上乗せ中)</b>' : ''} ・ あと${Math.floor(r.leftMin / 60)}時間${r.leftMin % 60}分</span><span class="row">${act}</span></div>`;
  }).join('') : '<div class="small muted">いま引き受けられる依頼はありません</div>'}</div>` : '<div class="panel"><p class="small muted">馬鉄屋・馬探屋に就くと、ここで他の人の依頼を引き受けられます(街の人の依頼も出ます)。</p></div>';
  return jbFairBanner(d) + form + stand + mine + open;
}
function jbFairBanner(d) {
  const f = ((d.fair || {}).active || []).filter(x => x.mine);
  return f.map(x => `<div class="panel" style="border-left:4px solid ${esc(x.color)}"><b>${esc(x.icon)} ${esc(x.label)} 開催中</b> <small>あと${x.leftMin}分 ・ 経験値 +${x.xpPct}%</small><div class="small muted">${esc(x.summary)} ・ あなたは <b>${x.my}pt</b>${x.myRank ? '(' + x.myRank + '位)' : ''}</div></div>`).join('');
}
function jbFair(d) {
  const F = d.fair || { active: [], next: [], recent: [] };
  if (!F.enabled) return '<div class="panel empty"><b>ジョブフェスは、いまお休み中です</b></div>';
  const act = F.active.length ? F.active.map(x => `<div class="panel" style="border-left:4px solid ${esc(x.color)}"><h3>${esc(x.icon)} ${esc(x.label)} <small>${esc(x.jobLabel)}・あと${x.leftMin}分・参加${x.players}人${x.mine ? '・あなた ' + x.my + 'pt' + (x.myRank ? '(' + x.myRank + '位)' : '') : ''}</small></h3>
    <p class="small muted">${esc(x.summary)}。${esc(x.jobLabel)}の経験値 +${x.xpPct}%。仕事をした分がポイントになります。</p>
    ${x.top.length ? `<table class="board"><tbody>${x.top.map(t => `<tr${t.me ? ' class="me"' : ''}><td>${t.rank}位</td><td>${esc(t.name)}</td><td class="num">${t.pts}pt</td></tr>`).join('')}</tbody></table>` : '<div class="small muted">まだだれもポイントがありません</div>'}</div>`).join('') : '<div class="panel empty"><b>いま開催中のフェスはありません</b></div>';
  const nx = `<div class="panel"><h3>次のフェス <small>${F.everyMin}分おき・${F.durMin}分間(営業時間のみで数えます)</small></h3><div class="grid g2">${F.next.map(n => `<div class="small"><b>${esc(n.icon)} ${esc(n.label)}</b> <span class="muted">(${esc(n.jobLabel)})</span> ・ ${n.inMin < 0 ? 'まもなく' : '約' + n.inMin + '分後'}<div class="muted">${esc(n.summary)}</div></div>`).join('')}</div></div>`;
  const rec = (F.recent || []).length ? `<div class="panel"><h3>最近の結果</h3>${F.recent.map(r => `<div class="small" style="padding:4px 0;border-bottom:1px solid var(--line)"><b>${esc(r.label)}</b> ${(r.results || []).filter(x => x.place).map(x => `${x.place}位 ${esc(x.name)}(${x.pts}pt)`).join(' / ') || '<span class="muted">入賞者なし</span>'}</div>`).join('')}</div>` : '';
  return act + nx + rec;
}
function jbFac(d, me) {
  const L = d.facilities || [];
  if (!L.length) return '<div class="panel empty"><b>施設を建てるには、ジョブに就いてください</b></div>';
  return `<div class="panel"><p class="small muted">ジョブごとの専用施設です。お金を払ってレベルを上げると、そのジョブで働くときの効果が上がります(レベルNにはランクN以上が必要)。施設はジョブを辞めても残ります。</p></div>
    <div class="grid g2">${L.map(f => `<div class="panel"><h3>${KI(f.icon)} ${esc(f.name)} <small>${esc(f.jobLabel)}・レベル ${f.level} / ${f.max}</small></h3>${jbBar(f.level, f.max)}
      <ul class="small">${f.effects.map(e => `<li>${esc(e)}</li>`).join('')}</ul>
      ${f.level < f.max ? `<div class="small muted">次(レベル${f.level + 1}): ${f.nextEffects.map(esc).join('・')}</div><div class="row" style="margin-top:6px"><button class="btn pri sm" data-act="facup" data-job="${esc(f.job)}" ${f.canUpgrade ? '' : 'disabled'}>強化する(${G(f.nextCost)}G)</button>${f.reason ? `<span class="small muted">${esc(f.reason)}</span>` : ''}</div>` : '<div class="small muted">最大レベルです</div>'}</div>`).join('')}</div>`;
}
function jbLeaders(d) {
  const tbl = (rows, jockey) => rows.length ? `<table class="board"><thead><tr><th>順位</th><th>名前</th><th>ランク</th><th>${jockey ? '騎乗' : '出走'}</th><th>勝ち</th>${jockey ? '<th>3着内</th>' : ''}<th>勝率</th></tr></thead><tbody>${rows.map(r => `<tr><td class="num">${r.rank}</td><td>${esc(r.name)}</td><td class="num">${r.jobRank}</td><td class="num">${r.runs}</td><td class="num">${r.wins}</td>${jockey ? `<td class="num">${r.top3}</td>` : ''}<td class="num">${r.winRate}%</td></tr>`).join('')}</tbody></table>` : '<div class="small muted">まだ記録がありません(レースに出ると記録されます)</div>';
  const L = d.leaders || {};
  return `<div class="panel"><h3 data-ic="j_jockey">騎手リーディング</h3>${tbl(L.JOCKEY || [], true)}</div><div class="panel"><h3 data-ic="j_trainer">調教師リーディング <small>預かった馬の成績</small></h3>${tbl(L.TRAINER || [], false)}</div>`;
}
function jbCare(d) {
  if (!d.held.length) return '<div class="panel empty"><b>預かっている馬がいません</b></div>';
  const fl = (d.feedList || []).map(f => `<option value="${esc(f.id)}">${esc(f.label)}</option>`).join('');
  return `<div class="panel"><p class="small muted">預かった馬を調教し、エサをあげられます。牧場の設備とエサの在庫は馬主のものを使います(エサが無いとあげられません)。調教の間隔は馬主の調教と共通です。やるたびに経験値が入ります。</p></div>
    <div class="grid g2">${d.held.map((c, i) => `<div class="panel"><h3>${esc(c.name)} <small>馬主 ${esc(c.owner)}</small></h3>
      <div class="row">${(d.trainKinds || []).map(k => `<button class="btn sm" data-act="jbtrain" data-h="${esc(c.horse)}" data-kind="${k.id}">${KI(TR_IC[k.id])} ${esc(k.label)}</button>`).join('')}</div>
      <div class="row" style="margin-top:6px"><select id="jb-f-${i}">${fl}</select><button class="btn sm" data-act="jbfeed" data-h="${esc(c.horse)}" data-i="${i}">エサをあげる</button></div></div>`).join('')}</div>`;
}
function jbWild(d) {
  const w = d.caught || [];
  return `<div class="panel"><h3>捕まえた馬 <small>${w.length} / ${d.herdCap || 0}頭 ・ 望遠鏡のレベル ${d.scopeLevel || 0}</small></h3>
    <p class="small muted">馬を探して捕まえるのは、マイクラの世界の中でします。馬の出現ブロックのまわりにいる野生馬を、望遠鏡(バベルの受付でもらえます)でのぞいて様子を見て、気に入った馬に近づいて右クリックで捕まえます。捕まえた馬は、ここで確認して、売る・セリに出す・逃がすができます。</p></div>
    ${w.length ? `<div class="grid g2">${w.map(x => `<div class="panel"><h3>${esc(x.name || '名無し')} <small>${esc(x.rank)} ・ ${esc(x.sexLabel)} ${x.age}歳</small></h3>
      <dl class="kv"><dt>系統</dt><dd>${esc(x.lineage)}</dd><dt>脚質</dt><dd>${esc(x.styleLabel)}</dd><dt>成長</dt><dd>${esc(x.growthLabel)}</dd><dt>毛色</dt><dd>${esc(x.coat)}</dd></dl>
      <div class="row" style="margin-top:8px"><a class="btn sm pri" href="#/market">売る(売買)</a><a class="btn sm" href="#/sales">セリに出す</a>
        <button class="btn sm" data-act="jbrelease" data-h="${esc(x.id)}" ${x.canRelease ? '' : 'disabled'}>逃がす</button></div>
      ${x.onSale ? '<p class="small muted">いま出品中です</p>' : ''}${!x.canRelease && x.releaseNote ? `<p class="small muted">${esc(x.releaseNote)}</p>` : ''}</div>`).join('')}</div>` : '<div class="panel empty">捕まえている馬はいません</div>'}`;
}
function jbTrain(d) {
  const t = d.train || {};
  if (!t.on) return '<div class="panel empty">ジョブ訓練場は、いまお休みです</div>';
  const sites = (t.sites || []).filter(s => s.built);
  const gs = t.games || [];
  return `<div class="panel"><h3>ジョブ訓練場 <small>きょうはあと ${t.left ?? 0} / ${t.max ?? 0}回 ・ これまで ${t.total ?? 0}回</small></h3>
    <p class="small muted">広間にならぶトレーニング台で、ミニゲームを遊ぶと、成績に応じて能力の経験がたまり、いっぱいになると能力が上がります。台は、マイクラの中の訓練場で右クリックします(参加費 ${G(t.fee || 0)}G)。</p>
    ${sites.length ? `<ul class="small">${sites.map(s => `<li>${esc(s.name)}: ${esc(s.dim)} ${s.x}, ${s.y}, ${s.z}</li>`).join('')}</ul>` : '<p class="small muted">まだ建っている訓練場がありません(管理者が建てます)。</p>'}</div>
    ${gs.length ? `<div class="grid g2">${gs.map(g => `<div class="panel"><h3>${esc(g.label)} <small>${esc(g.statLabel)} ${g.value}</small></h3>
      ${jbBar(Math.min(g.exp, g.need), Math.max(1, g.need))}<p class="small muted">経験 ${g.exp} / ${g.need}${g.best ? ' ・ 自己ベスト ' + esc(g.best) : ''}</p><p class="small">${esc(g.howto)}</p><p class="small muted">${g.world ? '世界の中で遊ぶ(台のまわりを使う)' : '画面で遊ぶ'}</p></div>`).join('')}</div>` : ''}`;
}
function jbGear(d) {
  const mine = d.gears || [], shelf = d.shelf || [];
  const horses = d.horses.map(h => `<option value="${esc(h.id)}">${esc(h.name)}</option>`).join('');
  const item = (g, shop) => `<div class="panel"><h3><span class="gear-ic" data-k="${esc(g.kind)}">${KI(GEAR_IC[g.kind] || 'g_shoe')}</span>${esc(g.label)} <small>${esc(g.makerName)}作(ランク${g.makerRank}) ・ 効果 +${g.effectPct}%${g.tough ? ' ・ 丈夫' : ''}</small></h3>
    ${jbBar(g.dur, Math.max(1, g.maxDur))}<p class="small muted">耐久 ${g.dur} / ${g.maxDur}${g.broken ? '(壊れています)' : ''} ・ ${esc(g.desc)}${g.horse ? ' ・ 着けている馬: <b>' + esc(g.horse) + '</b>' : ''}${shop ? ' ・ <b>' + G(g.price) + 'G</b>' : g.price ? ' ・ 店に出し中 ' + G(g.price) + 'G' : ''}</p>
    <div class="row">${shop ? (g.mine ? '<span class="small muted">自分の出品です</span>' : `<button class="btn pri sm" data-act="jbgbuy" data-id="${esc(g.id)}">買う</button>`)
      : `${g.broken ? '' : `<select id="jb-gh-${esc(g.id)}">${horses}</select><button class="btn sm" data-act="jbgequip" data-id="${esc(g.id)}">着ける</button>`}${g.horseId ? `<button class="btn sm" data-act="jbgoff" data-id="${esc(g.id)}">はずす</button>` : ''}
      ${!g.horseId && !g.price && !g.broken ? `<input type="number" id="jb-gp-${esc(g.id)}" min="0" placeholder="値段(万G)" style="width:130px"><button class="btn sm" data-act="jbglist" data-id="${esc(g.id)}">店に並べる</button>` : ''}
      ${g.dur < g.maxDur ? `<select id="jb-gs-${esc(g.id)}"><option value="${esc(g.holder)}">自分で直す(馬鉄屋のとき)</option>${(d.smiths || []).map(p => `<option value="${esc(p.uuid)}">${esc(p.name)}(ランク${p.rank})</option>`).join('')}</select><button class="btn sm" data-act="jbgrep" data-id="${esc(g.id)}">直す</button>` : ''}`}</div></div>`;
  return `<div class="panel"><p class="small muted">装備は馬鉄屋が材料から作り(マイクラの中・ジョブ手帳)、馬の蹄鉄・ハミ・鞍に着けると、能力が少し上がります。レースのたびにすり減り、壊れると効果がなくなります。馬を手放すと装備は外れます。</p></div>
    <h3 style="margin:10px 0 6px">持っている装備</h3>${mine.length ? `<div class="grid g2">${mine.map(g => item(g, false)).join('')}</div>` : '<div class="panel empty">装備を持っていません</div>'}
    <h3 style="margin:14px 0 6px">店の棚</h3>${shelf.length ? `<div class="grid g2">${shelf.map(g => item(g, true)).join('')}</div>` : '<div class="panel empty">いま売られている装備はありません</div>'}`;
}
function jbHire(d) {
  if (!d.horses.length) return '<div class="panel empty"><b>契約できる馬がいません</b></div>';
  const opt = id => `<select id="${id}">${d.horses.map(h => `<option value="${esc(h.id)}">${esc(h.name)}</option>`).join('')}</select>`;
  const card = (p, i, type) => `<div class="panel"><h3>${esc(p.name)} <small>${esc(p.rankName)}(ランク${p.rank})・総合力 ${p.rating}</small></h3>
    <div class="small muted">${type === 'TRAINER' ? `希望の分け前 ${p.shareWish}% / 預かっている ${p.held}頭(最大${p.cap})` : `騎乗料 ${G(p.rideFee)}G / 1レース`}</div>
    <ul class="jb-mini">${Object.entries(p.stats).map(([k, v]) => `<li><span>${esc(STATL[k] || k)}</span>${jbBar(v, 100)}<b class="num">${v}</b></li>`).join('')}</ul>
    <div class="row" style="margin-top:6px">${opt('jb-h-' + i)}${type === 'TRAINER' ? `<label>分け前% <input type="number" id="jb-v-${i}" min="1" max="50" step="0.5" value="${p.shareWish}" style="width:80px"></label>` : `<label>騎乗料(万G) <input type="number" id="jb-v-${i}" min="0" value="${Math.floor(p.rideFee / 10000)}" style="width:110px"></label>`}</div>
    ${type === 'TRAINER' ? `<div class="small muted" style="margin-top:6px">調教師が承認なしで登録してよい格: ${d.grades.map(g => `<label style="margin-right:6px"><input type="checkbox" class="jb-g-${i}" value="${g.id}">${esc(g.label)}</label>`).join('')}</div>` : ''}
    <div class="row" style="margin-top:8px"><button class="btn pri" data-act="jbhire" data-type="${type}" data-pro="${esc(p.uuid)}" data-i="${i}">契約を申し込む</button></div></div>`;
  return `<div class="panel"><h3>調教師</h3><p class="small muted">任せた馬を鍛え、レースに登録してもらえます。賞金の一部(10〜15%)が調教師のものになります。同じ調教師には5頭まで。</p></div>
    <div class="grid g2">${d.trainers.length ? d.trainers.map((p, i) => card(p, 't' + i, 'TRAINER')).join('') : '<div class="panel empty">いま依頼を受け付けている調教師はいません</div>'}</div>
    <div class="panel" style="margin-top:12px"><h3>騎手(主戦)</h3><p class="small muted">主戦に決めると、その馬の騎乗を任せます。名前はニュースに載ります。騎乗料はレースに登録するときに預かり、走ったあとに騎手へ払います。</p></div>
    <div class="grid g2">${d.jockeys.length ? d.jockeys.map((p, i) => card(p, 'j' + i, 'JOCKEY')).join('') : '<div class="panel empty">いま依頼を受け付けている騎手はいません</div>'}</div>`;
}
const STATL = { efficiency: '調教効率', eye: '見立て', peak: '仕上げ', growth: '成長の見極め', care: '怪我の予防', pace: '仕掛け', calm: '折り合い', position: '位置取り', gate: 'ゲート', kick: '終いの伸び' };
const CST = { PENDING: '承認待ち', ACTIVE: '契約中', ENDED: '終了' };
function jbContracts(d) {
  let h = '';
  if (d.reqs.length) h += `<div class="panel"><h3>出走登録の承認 <small>調教師からのお願い</small></h3>${d.reqs.map(r => `<div class="row sb"><span>${esc(r.trainer)} さん → <b>${esc(r.horse)}</b> を「${esc(r.race)}」に出したい</span><span><button class="btn pri sm" data-act="jbreqok" data-id="${esc(r.id)}">承認して登録</button> <button class="btn sm" data-act="jbreqno" data-id="${esc(r.id)}">断る</button></span></div>`).join('')}</div>`;
  if (!d.contracts.length) return h + '<div class="panel empty"><b>契約はありません</b><p class="small muted">「契約をたのむ」から、調教師や騎手に申し込めます。</p></div>';
  h += d.contracts.map((c, i) => {
    const mineOwner = c.mine === 'owner', other = mineOwner ? c.proName : c.ownerName;
    const btn = [];
    if (c.canAccept) btn.push(`<button class="btn pri sm" data-act="jbacpt" data-id="${c.id}">承認する</button><button class="btn sm" data-act="jbdecl" data-id="${c.id}">断る</button>`);
    else if (c.state === 'PENDING') btn.push(`<button class="btn sm" data-act="jbdecl" data-id="${c.id}">取り下げ</button>`);
    if (c.state === 'ACTIVE') { btn.push(`<button class="btn sm" data-act="jbchg" data-id="${c.id}" data-type="${c.type}">条件を変える</button>`); btn.push(`<button class="btn sm" data-act="jbend" data-id="${c.id}">解除</button>`); }
    const ag = c.type === 'TRAINER' && mineOwner && c.state !== 'ENDED' ? `<div class="small muted" style="margin-top:6px">承認なしで登録してよい格: ${d.grades.map(g => `<label style="margin-right:6px"><input type="checkbox" class="jb-ag-${i}" value="${g.id}" ${c.autoGrades.includes(g.id) ? 'checked' : ''}>${esc(g.label)}</label>`).join('')}<button class="btn sm" data-act="jbgr" data-id="${c.id}" data-i="${i}">保存</button></div>` : (c.type === 'TRAINER' && c.autoGrades.length ? `<div class="small muted">自動承認の格: ${c.autoGrades.map(g => esc((d.grades.find(x => x.id === g) || {}).label || g)).join('、')}</div>` : '');
    return `<div class="panel ${c.state === 'ENDED' ? 'dim' : ''}"><div class="row sb"><h3>${esc(c.typeLabel)} <small>${esc(c.horse)} ・ ${mineOwner ? (c.type === 'TRAINER' ? '調教師' : '騎手') : '馬主'}: ${esc(other)}</small></h3><span class="small">${CST[c.state]}</span></div>
      <div class="small">条件: <b>${esc(c.valueText)}</b>${c.pendingText ? ` <span class="muted">(変更の申し込み: ${esc(c.pendingText)}${c.canAccept ? ' ・承認待ち' : ''})</span>` : ''}${c.state === 'ENDED' && c.endReason ? ` <span class="muted">(${esc(c.endReason)})</span>` : ''}</div>${ag}<div class="row" style="margin-top:8px">${btn.join('')}</div></div>`;
  }).join('');
  return h;
}
function jbEntry(d) {
  if (!d.held.length) return '<div class="panel empty"><b>預かっている馬がいません</b><p class="small muted">馬主から契約の申し込みが届くと、ここに出ます。</p></div>';
  if (!d.races.length) return '<div class="panel empty"><b>いま登録を受け付けているレースはありません</b></div>';
  return `<div class="panel"><p class="small muted">契約で「承認なし」にしてもらった格のレースは、すぐ登録されます。それ以外は、馬主が承認すると登録されます。登録料は馬主が払います。地下レースは、馬主と調教師の両方が裏パスポートを持っているときだけ出せます。</p></div>
    ${d.held.map((c, i) => `<div class="panel"><h3>${esc(c.name)} <small>馬主 ${esc(c.owner)} ・ 分け前 ${c.share}%</small></h3>${c.registered ? '<p class="small muted">すでにレースに登録されています</p>' : ''}
      <div class="row"><select id="jb-r-${i}">${d.races.map(r => `<option value="${esc(r.id)}">${esc(r.name)}(${esc(r.gradeLabel)}${r.ug ? '・地下' : ''}) あと${ms(r.remainingMs)}</option>`).join('')}</select>
      <select id="jb-s-${i}">${JB_STYLES.map(([k, l]) => `<option value="${k}" ${k === c.style ? 'selected' : ''}>${l}</option>`).join('')}</select>
      <button class="btn pri" data-act="jbenter" data-id="${c.contract}" data-i="${i}">登録する</button></div></div>`).join('')}`;
}
// ---------------------------------------------------------------- 左下のログ(時間が経つと消える)
let logLast = 0, logBusy = false;
async function pollLog() {
  if (!ME || document.hidden || logBusy) return;
  logBusy = true;
  try {
    const r = await fetch('/my/api/logs?since=' + logLast);
    if (!r.ok) return;
    const j = await r.json();
    if (j.last != null) logLast = Math.max(logLast, j.last);
    const box = $('#logbox');
    (j.items || []).slice(-5).forEach(it => {
      const el = document.createElement('div');
      el.className = 'lg ' + (it.kind || 'info'); el.textContent = it.text;
      box.appendChild(el);
      while (box.children.length > 6) box.firstChild.remove();
      setTimeout(() => el.classList.add('out'), 8000);
      setTimeout(() => el.remove(), 9500);
    });
  } catch (e) { } finally { logBusy = false; }
}
// ---------------------------------------------------------------- バッジ・プロフィールカード
let badgeGroup = '', badgeOnly = false, cardVer = 0;
const BTIER = ['', 'ブロンズ', 'シルバー', 'ブルー', 'パープル', 'ゴールド'];
const cardUrl = name => '/v/api/profile/' + encodeURIComponent(name) + '.svg';
const profileUrl = name => location.origin + '/app/#/u/' + encodeURIComponent(name);
function badgeTile(b, pinned) {
  const got = b.at != null, pct = Math.min(100, Math.round(b.value / b.need * 100));
  return `<li class="bd t${b.tier}${got ? ' got' : ' lock'}${pinned ? ' pin' : ''}" title="${esc(b.desc)}"><span class="bd-ico">${esc(b.icon)}</span><b>${esc(b.name)}</b><small>${esc(b.desc)}</small>
  ${got ? `<small class="bd-meta">${esc(when(b.at))} 獲得</small>` : `<span class="bd-bar"><i style="width:${pct}%"></i></span><small class="bd-meta num">${G(b.value)} / ${G(b.need)}</small>`}
  <small class="bd-rare">${BTIER[b.tier]}・獲得 ${b.rarity}%</small>${got ? `<button class="btn sm ${pinned ? 'pri' : ''}" data-act="bdpin" data-id="${esc(b.id)}">${pinned ? 'カードに表示中' : 'カードに載せる'}</button>` : ''}</li>`;
}
async function vBadges() {
  fastMs = 60000;
  const d = await api('badges');
  const pins = d.pin || [];
  window.__badgePins = pins;
  const items = d.items.filter(b => (!badgeGroup || b.group === badgeGroup) && (!badgeOnly || b.at != null));
  const typing = document.activeElement && document.activeElement.id === 'bd-bio';
  shell('badges', 'バッジ・プロフィールカード', `<div class="grid g2" style="margin-bottom:12px">
    <div class="panel"><h3>プロフィールカード</h3>
      <label class="small">ひとこと(40字まで)<input id="bd-bio" maxlength="40" value="${esc(d.bio || '')}" placeholder="例: 牧場を育てています" style="width:100%"></label>
      <label class="small" style="display:block;margin:8px 0"><input type="checkbox" id="bd-pub" ${d.pub ? 'checked' : ''}> プロフィールを公開する(オフの間は、あなた以外に見えません)</label>
      <div class="small muted">公開されるのは、名前・ひとこと・載せたバッジ・獲得数・成績だけです。残高や馬券の中身は出ません。</div>
      <div class="row" style="gap:8px;margin-top:8px;flex-wrap:wrap"><button class="btn pri" data-act="bdsave">保存</button><button class="btn" data-act="bdlink">リンクをコピー</button><button class="btn" data-act="bdpng">画像を保存</button></div></div>
    <div class="panel" style="display:grid;place-items:center">${d.pub ? `<img src="${cardUrl(ME.name)}?v=${cardVer}" alt="プロフィールカード" style="max-width:100%;border-radius:12px;border:1px solid var(--line)">` : '<div class="empty"><b>公開すると、ここにカードが出ます</b></div>'}</div></div>
  <div class="row" style="gap:6px;flex-wrap:wrap;margin-bottom:8px"><span class="small muted">獲得 <b class="num">${d.earned} / ${d.total}</b></span>
    <button class="btn sm ${badgeGroup === '' ? 'pri' : ''}" data-act="bdgrp" data-g="">すべて</button>${d.groups.map(g => `<button class="btn sm ${badgeGroup === g ? 'pri' : ''}" data-act="bdgrp" data-g="${esc(g)}">${esc(g)}</button>`).join('')}
    <label class="small"><input type="checkbox" id="bd-only" ${badgeOnly ? 'checked' : ''}> 獲得済みだけ</label></div>
  ${items.length ? `<ul class="bd-grid">${items.map(b => badgeTile(b, pins.includes(b.id))).join('')}</ul>` : '<div class="panel empty"><b>該当するバッジはまだありません</b></div>'}`);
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
function invKeep() { const m = $('#inv-money'); if (m) inv.money = m.value; document.querySelectorAll('.inv-n').forEach(e => { const l = inv.lines[+e.dataset.i]; if (l) l.n = Math.max(1, Math.min(2304, +e.value || 1)); }); }
async function doAct(el) {
  const d = el.dataset, a = d.act;
  const run = async (path, body, after) => { const j = await api(path, body); if (j.balance !== undefined && ME) ME.balance = j.balance; toast(j.ok ? j.message : j.error, !j.ok); if (j.ok && after) after(j); await render(); };
  switch (a) {
    case 'rbuild': if (!confirm('牧場を建てますか?(ひとり1つ。場所は自動で決まります)')) return; return run('ranchsite/build', { rot: 0 });
    case 'rupgrade': if (!confirm('牧場を改築しますか?(家・厩舎・放牧場が大きくなります。家のチェストの中身は新しい家に移します)')) return; return run('ranchsite/upgrade', {});
    case 'rexpand': if (!confirm('土地だけ広げますか?(建物はいまの見た目のまま、敷地が広がります。施設のレベルは上がります)')) return; return run('ranchsite/upgrade', { expand: true });
    case 'rmove': if (!confirm('引っ越しますか?(新しい場所に同じレベルの牧場を建て、古い牧場は取り壊します。家のチェストの中身と馬は新しい牧場に移ります)')) return; return run('ranchsite/move', { rot: 0 });
    case 'synopen': return run('syndicate/open', { horse: d.h, total: Number($('#syot-' + d.h).value), price: manG($('#syop-' + d.h).value), keep: 0 });
    case 'synbuy': return run('syndicate/buy', { syn: d.id, n: Number($('#synq-' + d.id).value) });
    case 'synlist': return run('syndicate/list', { syn: d.id, n: Number($('#synln-' + d.id).value), price: manG($('#synlp-' + d.id).value) });
    case 'synunlist': return run('syndicate/unlist', { syn: d.id, listing: d.l });
    case 'synbl': return run('syndicate/buyListing', { syn: d.id, listing: d.l, n: 1 });
    case 'syndis': if (!confirm('このシンジケートを解散しますか?')) return; return run('syndicate/dissolve', { syn: d.id });
    case 'ltopen': ltOpen = ltOpen === d.id ? '' : d.id; if (ltOpen) await api('letters/read', { id: d.id }); return render();
    case 'ltall': await api('letters/readall', {}); return render();
    case 'ltclaim': return run('letters/claim', { id: d.id }, render);
    case 'jbtab': jb.tab = d.t; return render();
    case 'jbjoin': if (!confirm('このジョブに就きます(登録料がかかります)。よろしいですか?')) return; return run('jobs/join', { job: d.job }, render);
    case 'bdpost': return run('jobs/boardpost', { type: $('#bd-type').value, kind: $('#bd-kind').value, minRank: +$('#bd-rank').value, horse: $('#bd-horse').value, reward: manG($('#bd-reward').value || 0),
      target: $('#bd-target').value, times: +$('#bd-times').value || 1, sex: $('#bd-sex').value, style: $('#bd-style').value, growth: $('#bd-growth').value, minQ: +$('#bd-q').value || 1 }, render);
    case 'bdstandcancel': if (!confirm('継続注文をやめます(残りの預かりが返ります)。よろしいですか?')) return; return run('jobs/boardstandcancel', { id: d.id }, render);
    case 'bdhunt': return run('jobs/boardhunt', { id: d.id, horse: $('#bd-h-' + d.id).value }, render);
    case 'facup': if (!confirm('この施設を強化します(建設費がかかります)。よろしいですか?')) return; return run('jobs/facup', { job: d.job }, render);
    case 'bdcancel': return run('jobs/boardcancel', { id: d.id }, render);
    case 'bdgear': return run('jobs/boardgear', { id: d.id, gear: $('#bd-g-' + d.id).value }, render);
    case 'bdappraise': return run('jobs/boardappraise', { id: d.id }, render);
    case 'jbtrain': return run('jobs/train', { horse: d.h, kind: d.kind }, render);
    case 'jbfeed': return run('jobs/feed', { horse: d.h, feed: $('#jb-f-' + d.i).value }, render);
    case 'jbgbuy': if (!confirm('この装備を買いますか?')) return; return run('jobs/gearbuy', { id: d.id }, render);
    case 'jbgequip': return run('jobs/gearequip', { id: d.id, horse: $('#jb-gh-' + d.id).value }, render);
    case 'jbgoff': return run('jobs/gearoff', { id: d.id }, render);
    case 'jbglist': return run('jobs/gearlist', { id: d.id, price: manG($('#jb-gp-' + d.id).value || 0) }, render);
    case 'jbgrep': return run('jobs/gearrepair', { id: d.id, smith: $('#jb-gs-' + d.id).value }, render);
    case 'jbleave': if (!confirm('ジョブを辞めます。契約は終わりますが、ランクと能力は記録されます。よろしいですか?')) return; return run('jobs/leave', {}, render);
    case 'jbspecial': return run('jobs/special', { stat: d.stat }, render);
    case 'jbskill': return run('jobs/skill', { id: d.id }, render);
    case 'jbskillreset': if (!confirm('覚えたスキルをすべて忘れます(リセット代がかかります)。よろしいですか?')) return; return run('jobs/skillreset', {}, render);
    case 'jbrelease': if (!confirm('この馬を野に逃がします。もう戻りません。よろしいですか?')) return; return run('jobs/release', { horse: d.h }, render);
    case 'jbacc': return run('jobs/accepting', { on: d.on === '1' }, render);
    case 'jbfee': return run('jobs/ridefee', { fee: manG(($('#jb-fee') || {}).value || 0) }, render);
    case 'jbwish': return run('jobs/sharewish', { pct: +(($('#jb-wish') || {}).value || 12) }, render);
    case 'jbhire': {
      const horse = ($('#jb-h-' + d.i) || {}).value, grades = [...document.querySelectorAll('.jb-g-' + d.i + ':checked')].map(x => x.value);
      if (!horse) return toast('馬を選んでください', true);
      const body = d.type === 'TRAINER' ? { type: 'TRAINER', pro: d.pro, horse, pct: +(($('#jb-v-' + d.i) || {}).value || 0), grades } : { type: 'JOCKEY', pro: d.pro, horse, fee: manG(($('#jb-v-' + d.i) || {}).value || 0) };
      return run('jobs/propose', body, render);
    }
    case 'jbacpt': return run('jobs/accept', { id: d.id }, render);
    case 'jbdecl': return run('jobs/decline', { id: d.id }, render);
    case 'jbend': if (!confirm('この契約を解除します。登録済みのレースには、そのまま出ます。よろしいですか?')) return; return run('jobs/end', { id: d.id }, render);
    case 'jbchg': { const v = prompt(d.type === 'TRAINER' ? '新しい分け前(%)を入力' : '新しい騎乗料(万G)を入力'); if (v === null || v === '') return; return run('jobs/change', d.type === 'TRAINER' ? { id: d.id, pct: +v } : { id: d.id, fee: manG(v) }, render); }
    case 'jbgr': { const grades = [...document.querySelectorAll('.jb-ag-' + d.i + ':checked')].map(x => x.value); return run('jobs/grades', { id: d.id, grades }, render); }
    case 'jbenter': { const inst = ($('#jb-r-' + d.i) || {}).value, style = ($('#jb-s-' + d.i) || {}).value; if (!inst) return toast('レースを選んでください', true); return run('jobs/enter', { contract: d.id, inst, style }, render); }
    case 'jbreqok': return run('jobs/reqok', { id: d.id }, render);
    case 'jbreqno': return run('jobs/reqno', { id: d.id }, render);
    case 'invtab': inv.tab = d.t; return render();
    case 'invto': inv.to = d.u; inv.toName = d.n; return render();
    case 'invdel': inv.lines.splice(+d.i, 1); return render();
    case 'invadd': { const f = (inv.found || [])[+d.i]; if (!f) return; const ex = inv.lines.find(l => l.k === f.k && l.id === f.id); if (ex) ex.n += +d.n; else if (inv.lines.length < 8) inv.lines.push({ k: f.k, id: f.id, name: f.name, n: +d.n }); invKeep(); return render(); }
    case 'invsearch': { invKeep(); const q = ($('#inv-q') || {}).value || ''; const j = await api('psearch?kind=' + d.k + '&q=' + encodeURIComponent(q)); inv.found = j.items || []; inv.foundKind = d.k; return render(); }
    case 'invsend': { invKeep(); const j = await api('invoices/create', { to: inv.to, money: manG(inv.money || 0), lines: inv.lines.map(l => ({ k: l.k, id: l.id, n: l.n })), note: ($('#inv-note') || {}).value || '' }); toast(j.ok ? j.message : j.error, !j.ok); if (j.ok) { inv.to = ''; inv.toName = ''; inv.money = ''; inv.lines = []; inv.found = null; inv.tab = 'sent'; } return render(); }
    case 'invpay': if (!confirm('この請求を支払いますか?')) return; return run('invoices/pay', { id: d.id }, render);
    case 'invdecline': return run('invoices/decline', { id: d.id }, render);
    case 'bkdep': case 'bkwd': case 'bkborrow': { const el = document.getElementById('bk-amt'); const v = Math.round(Number(el && el.value) * 10000); if (!(v > 0)) { toast('金額(万G)を入れてください', true); return; } const path = a === 'bkdep' ? 'deposit' : a === 'bkwd' ? 'withdraw' : 'borrow'; return run('bank/' + path, { amount: v }, render); }
    case 'ggtab': ggUI.tab = d.tab; return render();
    case 'ggsel': ggUI.sel = d.npc; return render();
    case 'gg': {
      const op = d.op, v = id => { const e = document.getElementById(id); return e ? e.value : ''; };
      if (d.sure && !confirm(d.sure)) return;
      const body = {};
      for (const k of ['id', 'uuid', 'role', 'npc', 'task', 'what', 'idx', 'rank']) if (d[k] !== undefined) body[k] = (k === 'idx' || k === 'rank') ? Number(d[k]) : d[k];
      let path = op;
      if (op === 'create') body.name = v('gg-name');
      else if (op === 'invite') body.name = v('gg-inv');
      else if (op === 'rename') body.name = v('gg-ren');
      else if (op === 'donate' || op === 'withdraw') { body.amount = Math.round(Number(v('gg-amt')) * 10000); if (!(body.amount > 0)) { toast('金額(万G)を入れてください', true); return; } }
      else if (op === 'betchat') body.on = d.on === '1';
      else if (op === 'trainsel') { path = 'train'; body.what = v('gg-sk-' + d.npc); if (!body.what) { toast('スキルをえらんでください', true); return; } }
      else if (op === 'raid') { body.target = v('gg-tg'); body.npcs = [...document.querySelectorAll('.gg-rn:checked')].map(e => e.value); if (!body.target || !body.npcs.length) { toast('相手と手下をえらんでください', true); return; } }
      return run('gang/' + path, body, render);
    }
    case 'bkall': { const j = await api('bank'); const el = document.getElementById('bk-amt'); if (el) el.value = Math.floor((d.what === 'wallet' ? j.wallet : j.balance) / 10000); return; }
    case 'bkrepay': return run('bank/repay', {}, render);
    case 'invcancel': return run('invoices/cancel', { id: d.id }, render);
    case 'worldhost': { const j = await api('world/host', {}); toast(j.ok ? j.message : (j.error || j.message), !j.ok); return render(); }
    case 'ugbribe': { const j = await api('ugevent/bribe', {}); toast(j.ok ? j.message : (j.error || j.message), !j.ok); return render(); }
    case 'ugtip': { const j = await api('ugevent/tip', {}); toast(j.ok ? j.message : (j.error || j.message), !j.ok); return render(); }
    case 'bdgrp': badgeGroup = d.g; return render();
    case 'bdsave': { const j = await api('profile', { bio: $('#bd-bio').value, pub: $('#bd-pub').checked }); toast(j.ok === false ? j.error : '保存しました', j.ok === false); cardVer++; return render(); }
    case 'bdpin': { const p = window.__badgePins || []; const next = p.includes(d.id) ? p.filter(x => x !== d.id) : p.concat([d.id]).slice(-3); const j = await api('profile', { pin: next }); toast(j.ok === false ? j.error : 'カードに反映しました', j.ok === false); cardVer++; return render(); }
    case 'bdlink': { try { await navigator.clipboard.writeText(profileUrl(ME.name)); toast('リンクをコピーしました'); } catch (e) { toast(profileUrl(ME.name)); } api('share', {}); return; }
    case 'bdpng': {
      try {
        const svgText = await (await fetch(cardUrl(ME.name))).text(); const img = new Image(); const url = URL.createObjectURL(new Blob([svgText], { type: 'image/svg+xml' }));
        await new Promise((ok, ng) => { img.onload = ok; img.onerror = ng; img.src = url; });
        const cv = document.createElement('canvas'); cv.width = 1200; cv.height = 630; cv.getContext('2d').drawImage(img, 0, 0, 1200, 630); URL.revokeObjectURL(url);
        const a = document.createElement('a'); a.download = 'keiba-profile-' + ME.name + '.png'; a.href = cv.toDataURL('image/png'); a.click(); api('share', {});
      } catch (e) { toast('画像にできませんでした。公開をオンにして、カードを長押し(右クリック)で保存してください', true); }
      return;
    }
    case 'cutab': customTab = d.v; return render();
    case 'cucreate': { const j = await api('custom/create', cuSpec()); toast(j.ok ? j.message : j.error, !j.ok); if (j.balance !== undefined && ME) ME.balance = j.balance; if (j.ok) customTab = 'list'; return render(); }
    case 'cucancel': if (!confirm('このレースを取り消しますか?(登録した人には登録料を返し、主催料の一部が戻ります)')) return; return run('custom/cancel', { id: d.id });
    case 'cupicks': { const ids = [...el.closest('.cu-host').querySelectorAll('[data-role=pick]:checked')].map(x => x.value); return run('custom/picks', { id: d.id, horses: ids }); }
    case 'filter': stableFilter = d.v; return render();
    case 'scope': resultScope = d.v; return render();
    case 'lkgo': lkQ = (document.getElementById('lk-q') || {}).value || ''; if (location.hash !== '#/lookup') location.hash = '#/lookup'; else render(); return;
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
    case 'enterRec': return run('race/enter', { instance: d.i, horse: d.id, style: d.st });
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
app.addEventListener('change', e => { if (e.target && e.target.id === 'bd-only') { badgeOnly = e.target.checked; render(); return; } if (e.target && e.target.id === 'cu-grade' && window.__cuo) cuPreview(window.__cuo); if (e.target && (e.target.id === 'cu-date' || e.target.id === 'cu-time') && window.__cuo) cuWarn(window.__cuo);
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
    ${myHs.length ? `<div class="row"><select data-role="mkhorse">${myHs.map(x => `<option value="${esc(x.horseId)}" ${x.busy ? 'disabled' : ''}>${esc(x.name)}(${esc(x.catLabel)}・相場${G(x.fair)}G)${x.busy ? ' ※移動中・出走が決まっている' : x.entered ? ' ※出走登録は、出すと自動で取り消されます' : ''}</option>`).join('')}</select>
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
    ME = Object.assign(ME, await api('me')); ME._at = Date.now();
    switch (route) {
      case 'stable': await vStable(); break; case 'horse': await vHorse(decodeURIComponent(arg || '')); break; case 'races': await vRaces(); break; case 'custom': await vCustom(); break;
      case 'watch': await vWatch(decodeURIComponent(arg || '')); break; case 'bet': await vBet(arg ? decodeURIComponent(arg) : ''); break; case 'breeding': await vBreeding(); break; case 'farm': await vFarm(); break; case 'shop': await vShop(); break; case 'exchange': await vExchange(); break; case 'livery': await vLivery(); break;
      case 'sales': await vSales(); break; case 'sale': await vSale(decodeURIComponent(arg || '')); break; case 'market': await vMarket(); break; case 'farms': await vFarms(); break; case 'pfarm': await vPFarm(decodeURIComponent(arg || '')); break;
      case 'syndicate': await vSyndicate(); break; case 'quests': await vQuests(); break; case 'letters': await vLetters(); break; case 'invoices': await vInvoices(); break; case 'bank': await vBank(); break; case 'gang': await vGang(); break; case 'badges': await vBadges(); break; case 'black': await vBlack(); break; case 'results': await vResults(); break; case 'betlog': await vBetLog(); break; case 'lookup': await vLookup(); break; case 'owner': await vOwner(decodeURIComponent(arg || '')); break; case 'lhorse': await vLHorse(decodeURIComponent(arg || '')); break; case 'settings': await vSettings(); break; case 'paper': await vPaper(); break; case 'stocks': await vStocks(); break; case 'tipsters': await vTipsters(); break; case 'jobs': await vJobs(); break; case 'company': await vCompany(); break; case 'docs': await vDocs(); break; default: await vHome();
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
  ME = await r.json(); clearInterval(timer); timer = setInterval(tick, 1000); render(); logLast = ME.logLast || 0; setInterval(pollLog, 4000);
}
boot();
})();
