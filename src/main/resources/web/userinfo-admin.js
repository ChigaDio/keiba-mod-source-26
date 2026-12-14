'use strict';
// 管理Web「ユーザー情報」: 1人ぶんの全部を見る画面(見るだけ)。検索・お気に入り・上のバーからの検索に対応。
const uiState = { q: '', sel: '', list: null, favs: null };
const uiAgo = ms => { if (!ms) return '記録なし'; const s = Math.max(0, Math.floor((Date.now() - ms) / 1000)); if (s < 90) return 'たったいま'; if (s < 5400) return Math.round(s / 60) + '分前'; if (s < 129600) return Math.round(s / 3600) + '時間前'; return Math.round(s / 86400) + '日前'; };
const uiKv = (k, v, cls) => h('div', { class: 'ui-kv' }, h('span', {}, k), h('b', { class: cls || '' }, v));
const uiMoney = n => (typeof kMoney === 'function' ? kMoney(n) : String(n)) ;
const uiBlock = (title, ic, ...kids) => h('section', { class: 'card ui-b' }, h('h3', {}, navIc(ic), title), ...kids);

function uiCard(u, onOpen) {
  const star = h('button', { type: 'button', class: 'ui-star' + (u.fav ? ' on' : ''), title: u.fav ? 'お気に入りから外す' : 'お気に入りに入れる', 'aria-pressed': u.fav ? 'true' : 'false',
    onclick: async e => { e.stopPropagation(); const r = await call(() => api('POST', 'userinfo/fav', { uuid: u.uuid, on: !u.fav }), u.fav ? 'お気に入りから外しました' : 'お気に入りに入れました'); if (r) { u.fav = r.fav; await uiReload(); } } }, u.fav ? '★' : '☆');
  const sub = [uiMoney(u.wallet) + ' / 預金 ' + uiMoney(u.bank), '馬' + u.horses + '頭'];
  if (u.gang) sub.push(u.gang);
  if (u.job) sub.push(u.job);
  return h('div', { class: 'ui-c' + (uiState.sel === u.uuid ? ' on' : ''), role: 'button', tabindex: '0', onclick: () => onOpen(u.uuid), onkeydown: e => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); onOpen(u.uuid); } } },
    h('span', { class: 'ui-dot' + (u.online ? ' on' : ''), title: u.online ? 'オンライン' : 'オフライン' }),
    h('span', { class: 'ui-cn' }, h('b', {}, u.name), h('small', {}, sub.join(' ・ ')), h('small', {}, u.online ? 'いまオンライン' : '最後に来た: ' + uiAgo(u.lastSeen))), star);
}

let uiRoot = null;
async function uiReload() {
  if (!uiRoot) return;
  const left = uiRoot.querySelector('.ui-list');
  const q = uiState.q.trim();
  let fav = [], res = null;
  try {
    const f = await api('GET', 'userinfo'); fav = f.favorites;
    if (q || uiState.searched) res = (await api('GET', 'userinfo/search?q=' + encodeURIComponent(q))).items;
  } catch (e) { toast(e.message, true); return; }
  uiState.favs = fav;
  const open = uuid => uiOpen(uuid);
  const kids = [];
  kids.push(h('h4', { class: 'ui-h' }, navIc('star'), 'お気に入り', h('small', {}, fav.length + '人')));
  kids.push(...(fav.length ? fav.map(u => uiCard(u, open)) : [h('p', { class: 'hint' }, '★を押すと、ここに並びます。')]));
  if (res) {
    kids.push(h('h4', { class: 'ui-h' }, navIc('search'), q ? `「${q}」の結果` : '最近来た順', h('small', {}, res.length + '人')));
    kids.push(...(res.length ? res.map(u => uiCard(u, open)) : [h('p', { class: 'hint' }, '見つかりませんでした。名前の一部か、UUIDの先頭を入れてください。')]));
  }
  left.replaceChildren(...kids);
}

async function uiOpen(uuid) {
  uiState.sel = uuid;
  const pane = uiRoot.querySelector('.ui-detail');
  pane.replaceChildren(h('p', { class: 'hint' }, '読み込み中…'));
  let d;
  try { d = await api('GET', 'userinfo/' + encodeURIComponent(uuid)); } catch (e) { pane.replaceChildren(h('p', { class: 'err' }, e.message)); return; }
  uiRoot.querySelectorAll('.ui-c').forEach(c => c.classList.remove('on'));
  pane.replaceChildren(uiDetail(d));
  uiRoot.querySelectorAll('.ui-c').forEach(c => { if (c.querySelector('b') && c.querySelector('b').textContent === d.name) c.classList.add('on'); });
}

function uiDetail(d) {
  const fav = h('button', { type: 'button', class: 'ui-favbtn' + (d.fav ? ' on' : ''), onclick: async () => { const r = await call(() => api('POST', 'userinfo/fav', { uuid: d.uuid, on: !d.fav }), d.fav ? 'お気に入りから外しました' : 'お気に入りに入れました'); if (r) { await uiReload(); await uiOpen(d.uuid); } } }, d.fav ? '★ お気に入り' : '☆ お気に入りに入れる');
  const copy = h('button', { type: 'button', class: 'ui-copy', onclick: async () => { try { await navigator.clipboard.writeText(d.uuid); toast('UUIDをコピーしました'); } catch (e) { toast(d.uuid); } } }, 'UUIDをコピー');
  const head = h('header', { class: 'ui-head' }, h('div', {}, h('h2', {}, d.name, h('span', { class: 'ui-dot big' + (d.online ? ' on' : '') })), h('div', { class: 'hint' }, d.uuid),
    h('div', { class: 'hint' }, (d.online ? 'いまオンライン' : '最後に来た: ' + uiAgo(d.lastSeen) + '(' + kdt(d.lastSeen) + ')') + (d.down ? ' ・ ダウン中' : '') + (d.account ? ' ・ マイページのアカウントあり' : ' ・ マイページ未登録')), h('div', { class: 'bar' }, fav, copy,
      h('button', { type: 'button', onclick: () => { window.__playerJump = d.uuid; go('players'); } }, '「プレイヤー」で編集'))));
  // お金
  const b = d.bank || {};
  const money = uiBlock('お金・銀行', 'coin',
    h('div', { class: 'ui-big' }, h('span', {}, '所持金'), h('b', {}, uiMoney(d.wallet))),
    b.on === undefined ? h('p', { class: 'hint' }, '銀行のデータはありません') : h('div', {},
      uiKv('預金', uiMoney(b.balance)), uiKv('銀行ランク', b.rankName + '(' + b.rank + ')'), uiKv('信用スコア', n0(b.score)),
      uiKv('借金', b.loan > 0 ? uiMoney(b.loan) + '(利息込み ' + uiMoney(b.owed) + ')' : 'なし', b.overdue ? 'err' : ''),
      b.loan > 0 ? uiKv('返済期限', b.overdue ? '期限切れ' : 'あと' + n0(b.dueMin) + '分', b.overdue ? 'err' : '') : null,
      uiKv('借りられる額', uiMoney(b.loanLimit)), uiKv('受け取った利息', uiMoney(b.interestTotal))));
  // 馬
  const hs = d.horses || {}, items = hs.items || [];
  const horses = uiBlock(`馬(${hs.count || 0}頭)`, 'horse',
    h('div', { class: 'ui-chips' }, h('span', {}, `現役 ${hs.active || 0}`), h('span', {}, `引退 ${hs.retired || 0}`), h('span', {}, `${hs.wins || 0}勝/${hs.runs || 0}戦`), h('span', {}, `G1 ${hs.g1Wins || 0}勝`), h('span', {}, '賞金 ' + uiMoney(hs.earnings))),
    items.length ? h('div', { class: 'ui-scroll' }, h('table', {}, items.map(x => h('tr', {}, h('td', {}, (x.hallOfFame ? '🏆' : '') + x.name), h('td', {}, x.retired ? '引退' : x.location), h('td', {}, `${x.wins}勝/${x.runs}戦`), h('td', {}, x.g1Wins ? 'G1:' + x.g1Wins : ''), h('td', {}, uiMoney(x.earnings)))))) : h('p', { class: 'hint' }, '馬はいません'));
  // 馬券
  const t = d.tickets || {}, hit = t.settledCount ? Math.round(100 * t.hitCount / t.settledCount) : 0;
  const tickets = uiBlock('馬券', 'ticket', uiKv('買った枚数', n0(t.ticketCount)), uiKv('購入額', uiMoney(t.totalBet)), uiKv('払戻', uiMoney(t.totalPayout)),
    uiKv('収支', (t.totalPayout - t.totalBet >= 0 ? '+' : '') + uiMoney(t.totalPayout - t.totalBet), t.totalPayout - t.totalBet >= 0 ? 'ok' : 'err'), uiKv('的中', `${t.hitCount || 0}/${t.settledCount || 0}(${hit}%)`),
    (t.tickets || []).length ? h('div', { class: 'ui-scroll' }, h('table', {}, t.tickets.map(x => h('tr', {}, h('td', {}, kdt(x.created)), h('td', {}, x.raceName || x.race), h('td', {}, x.label), h('td', {}, uiMoney(x.amount)), h('td', {}, x.settled ? (x.payout > 0 ? '的中 ' + uiMoney(x.payout) : 'はずれ') : '結果待ち'))))) : null);
  // ギャング
  const g = d.gang || {};
  const gang = uiBlock('ギャング組織', 'scroll', !g.in ? h('p', { class: 'hint' }, 'どの組織にも入っていません') : h('div', {},
    uiKv('組織', g.name), uiKv('役職', g.role), uiKv('組織ランク', g.rank + ' / 評判 ' + n0(g.rep)), uiKv('資金', uiMoney(g.treasury)), uiKv('組員', g.members + '人'), uiKv('手下', g.npcCount + '人'),
    (g.npcs || []).length ? h('div', { class: 'ui-chips' }, g.npcs.map(n => h('span', {}, `${n.name} Lv${n.lv} ・ ${n.task}`))) : null));
  // ジョブ
  const j = d.job || {};
  const job = uiBlock('ジョブ', 'briefcase', !j.has ? h('p', { class: 'hint' }, 'ジョブにはついていません' + (j.past ? `(過去に ${j.past} 種類の経験あり)` : '')) : h('div', {},
    uiKv('ジョブ', j.label), uiKv('ランク', j.rankName + '(' + j.rank + ')'), uiKv('経験値', n0(j.xp)), uiKv('評価', j.rating), uiKv('信用点', n0(j.rep)), uiKv('働いた回数', n0(j.totalWork)),
    j.job === 'JOCKEY' ? uiKv('騎乗', `${j.rides}回 ${j.rideWins}勝(3着内 ${j.rideTop3})`) : null,
    j.job === 'TRAINER' ? uiKv('調教', `${j.trainRuns}走 ${j.trainWins}勝 / 預かり ${j.held}/${j.cap}頭`) : null,
    (j.skills || []).length ? h('div', { class: 'ui-chips' }, j.skills.map(s => h('span', {}, s))) : null), d.down ? h('p', { class: 'err' }, 'いまダウン中です') : null);
  // バベル
  const bb = d.babel || {};
  const babel = uiBlock('バベルの塔', 'tower', bb.none ? h('p', { class: 'hint' }, 'バベルのデータはありません') : h('div', {},
    uiKv('入場の権利', bb.right ? 'あり' : 'なし'), uiKv('パスポート', bb.passport ? 'あり' : 'なし'), uiKv('チップ', n0(bb.chips)), uiKv('遊んだ回数', n0(bb.plays)), uiKv('賭けた総額', n0(bb.totalBet)), uiKv('勝った総額', n0(bb.totalWon)), uiKv('大当たり', n0(bb.bigWins)),
    uiKv('部屋', (bb.rooms || []).length ? bb.rooms.map(r => r.number + '号室').join('、') : 'なし')));
  // 牧場
  const farm = uiBlock('牧場の施設', 'farm', h('div', { class: 'ui-chips' }, (d.farm || []).map(f => h('span', {}, `${f.label} Lv${f.level}`))));
  // 遊んだ記録
  const k = d.kpi || {};
  const top = o => Object.entries(o || {}).sort((a, b) => b[1] - a[1]).slice(0, 10);
  const kpi = uiBlock('遊んだ記録', 'chart', k.none ? h('p', { class: 'hint' }, '記録はまだありません') : h('div', {},
    uiKv('初めて来た', kdt(k.firstSeen)), uiKv('遊んだ日数', n0(k.days) + '日'),
    top(k.counts).length ? h('div', { class: 'ui-chips' }, top(k.counts).map(([a, n]) => h('span', {}, `${a} ${n0(n)}回`))) : null));
  return h('div', {}, head, h('div', { class: 'ui-grid' }, money, horses, tickets, gang, job, babel, farm, kpi));
}

async function renderUserInfo() {
  const root = h('div', { class: 'ui-wrap' });
  uiRoot = root;
  if (window.__uiQuery) { uiState.q = window.__uiQuery; uiState.searched = true; window.__uiQuery = ''; }
  let timer = 0;
  const inp = h('input', { type: 'search', class: 'ui-q', placeholder: '名前の一部、またはUUIDの先頭', value: uiState.q, 'aria-label': 'ユーザーを検索',
    oninput: e => { uiState.q = e.target.value; uiState.searched = true; clearTimeout(timer); timer = setTimeout(uiReload, 220); } });
  const left = h('div', { class: 'card ui-left' }, h('h2', {}, 'ユーザー情報'), h('div', { class: 'ui-search' }, navIc('search'), inp), h('div', { class: 'ui-list' }));
  const right = h('div', { class: 'ui-detail' }, h('div', { class: 'card' }, h('p', { class: 'hint' }, '左で探すか、お気に入り(★)から選ぶと、所持金・銀行・馬・ギャング・ジョブ・バベルの情報がまとめて出ます。この画面は見るだけです。')));
  root.append(left, right);
  setTimeout(async () => { await uiReload(); const first = uiState.sel || ((uiState.favs || [])[0] || {}).uuid; if (first) uiOpen(first); }, 0);
  return root;
}
