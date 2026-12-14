'use strict';
// 管理コンソール: CPU馬主 / セール会場 / セール・売買の監視 / 取引の設定
// (app.js の h / api / call / toast / go を使う)
// 金額は実際の競馬のように「1億2,345万」と読みやすく(1万未満はそのまま)。単位の「G」は呼び出し側で付ける
const tn0 = n => { n = Math.round(Number(n || 0)); const neg = n < 0; n = Math.abs(n); const L = v => v.toLocaleString('ja-JP'); let s;
  if (n < 10000) s = L(n); else { const oku = Math.floor(n / 1e8), man = Math.floor((n % 1e8) / 1e4), rest = n % 1e4; s = (oku ? L(oku) + '億' : '') + (man ? L(man) + '万' : '') + (rest && !oku ? L(rest) : ''); }
  return (neg ? '-' : '') + s; };

const tdt = ms => { if (!ms || ms < 0) return '-'; const d = new Date(ms); return `${d.getMonth() + 1}/${d.getDate()} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`; };
const DAYS = ['月', '火', '水', '木', '金', '土', '日'];
let ownerOpen = null;

function tfield(label, input, hint) { return h('div', {}, h('label', {}, label), input, hint ? h('div', { class: 'hint' }, hint) : null); }
function tnum(v, min, max, step) { return h('input', { type: 'number', value: v, min, max, step: step || 1 }); }
function chipSet(options, labels, selected) {
  const sel = new Set(selected);
  const box = h('div', { class: 'chips' });
  for (const o of options) {
    const c = h('span', { class: 'chip' + (sel.has(o) ? ' on' : ''), onclick: () => { sel.has(o) ? sel.delete(o) : sel.add(o); c.classList.toggle('on'); } }, labels[o] || o);
    box.append(c);
  }
  box.value = () => options.filter(o => sel.has(o));
  return box;
}
function selectOf(options, labels, value, blank) {
  return h('select', {}, blank != null ? h('option', { value: '' }, blank) : null, ...options.map(o => h('option', { value: o, selected: o === value }, labels[o] || o)));
}

// ---------------------------------------------------------------- CPU馬主
async function renderOwners() {
  const d = await api('GET', 'cpu-owners');
  const wrap = h('div', {});
  const head = h('div', { class: 'card' }, h('div', { class: 'bar', style: 'margin:0' }, h('h2', { style: 'margin:0;flex:1' }, `CPU馬主(${d.items.length}人)`),
    h('button', { onclick: async () => { const r = await call(() => api('POST', 'seed-defaults', { owners: true, farms: false }), null); if (r) { toast(`標準の馬主を${r.added}件追加しました`); go('owners'); } } }, '標準の馬主を追加'), h('button', { class: 'primary', onclick: () => { ownerOpen = '__new'; go('owners'); } }, '馬主を追加')),
    h('p', { class: 'hint' }, 'CPU馬主は幼駒・競走馬・牡馬(種牡馬)・繁殖牝馬を持ち、レースへの自動出走、成長・引退の判断(6・12・18・0時)、種付け(16時ごろ)、セールと売買サイトへの参加を自動で行います。能力が低いほど判断が下手になります。'),
    h('table', {}, h('tr', {}, ['名前', '冠名', '牧場', '能力', '所持金', '幼駒', '競走馬', '牡馬', '繁殖牝馬', '状態'].map(x => h('th', {}, x))),
      ...d.items.map(o => h('tr', { style: 'cursor:pointer', onclick: () => { ownerOpen = o.id; go('owners'); } },
        h('td', {}, h('b', {}, o.name)), h('td', {}, o.crown), h('td', {}, o.ranchName), h('td', { class: 'hint' }, o.summary), h('td', {}, tn0(o.balance) + 'G'),
        ...['FOAL', 'RACER', 'STALLION', 'MARE'].map(c => h('td', {}, `${o.counts[c]}/${o.cap}`)), h('td', {}, o.enabled ? h('span', { class: 'ok' }, '活動中') : h('span', { class: 'hint' }, '停止中'))))),
    d.items.length ? null : h('p', { class: 'hint' }, 'まだCPU馬主がいません。「馬主を追加」から作れます。'));
  wrap.append(head);
  if (ownerOpen) wrap.append(await ownerEditor(d, ownerOpen));
  return wrap;
}

async function ownerEditor(d, id) {
  const isNew = id === '__new';
  const o = isNew ? { id: '', name: '', crown: '', ranchName: '', enabled: true, eye: 50, judge: 50, breed: 50, trade: 50, wealth: 50, ranchLevel: 2, attachment: 50, seller: 50, activity: 50, risk: 50, favLines: [], favStyles: [], favSurface: '', favDistance: '', favGrowth: '', favCoat: '', capOverride: 0, note: '', log: [] }
    : await api('GET', 'cpu-owners/' + encodeURIComponent(id));
  const op = d.options;
  const f = {};
  const num = (k, label, hint, max) => { f[k] = tnum(o[k], 0, max || 100); return tfield(label, f[k], hint); };
  f.name = h('input', { value: o.name }); f.crown = h('input', { value: o.crown, placeholder: '例: サクラ(産駒の馬名の頭につきます)' }); f.ranchName = h('input', { value: o.ranchName });
  f.enabled = h('input', { type: 'checkbox', checked: o.enabled });
  f.favLines = h('input', { value: (o.favLines || []).join(','), placeholder: '系統名をカンマ区切り(例: サンデー,ミスプロ)' });
  f.favStyles = chipSet(op.styles, op.styleLabels, o.favStyles || []);
  f.favSurface = selectOf(op.surfaces, op.surfaceLabels, o.favSurface, 'こだわらない');
  f.favDistance = selectOf(op.distances, op.distanceLabels, o.favDistance, 'こだわらない');
  f.favGrowth = selectOf(op.growths, op.growthLabels, o.favGrowth, 'こだわらない');
  f.favCoat = h('input', { value: o.favCoat, placeholder: '例: 芦毛(空=こだわらない)' });
  f.note = h('textarea', {}, o.note || '');
  f.capOverride = tnum(o.capOverride, 0, 500);
  f.seed = h('input', { type: 'checkbox', checked: isNew });
  const save = async () => {
    const body = { id: o.id, name: f.name.value, crown: f.crown.value, ranchName: f.ranchName.value, enabled: f.enabled.checked,
      favLines: f.favLines.value.split(',').map(x => x.trim()).filter(Boolean), favStyles: f.favStyles.value(),
      favSurface: f.favSurface.value, favDistance: f.favDistance.value, favGrowth: f.favGrowth.value, favCoat: f.favCoat.value.trim(), note: f.note.value, capOverride: +f.capOverride.value, seed: f.seed.checked,
      createdMs: o.createdMs, lastBreedDay: o.lastBreedDay, incomeMs: o.incomeMs, log: o.log };
    for (const k of ['eye', 'judge', 'breed', 'trade', 'wealth', 'attachment', 'seller', 'activity', 'risk']) body[k] = +f[k].value;
    body.ranchLevel = +f.ranchLevel.value;
    const r = await call(() => api('POST', 'cpu-owners', body), '保存しました');
    if (r) { ownerOpen = r.item.id; go('owners'); }
  };
  const card = h('div', { class: 'card' },
    h('div', { class: 'bar', style: 'margin:0 0 8px' }, h('h2', { style: 'margin:0;flex:1' }, isNew ? '新しいCPU馬主' : o.name + ' の設定'), h('button', { class: 'ghost', onclick: () => { ownerOpen = null; go('owners'); } }, '閉じる')),
    h('div', { class: 'row' }, tfield('名前', f.name), tfield('冠名', f.crown, '産駒の名前の頭につく'), tfield('牧場の名前', f.ranchName), tfield('活動する', f.enabled)),
    h('h3', {}, '能力'), h('p', { class: 'hint' }, '0〜100。低いほど判断を誤ります。'),
    h('div', { class: 'row' },
      num('eye', '目利き', '馬の値打ちを見抜く力。低いと値打ちを間違える'), num('judge', '判断力', '引退・入れ替えの判断'), num('breed', '配合', '種付けの相手選び'), num('trade', '交渉', '入札・値付けのうまさ'),
      num('wealth', '金持ち度', '所持金の目安。高いほど高い馬を買い、外から幼駒が来る'), (f.ranchLevel = tnum(o.ranchLevel, 0, 5), tfield('牧場レベル', f.ranchLevel, '0〜5。他人の馬のコメントの精度')),
      num('attachment', '愛着', '高いほど強い馬・好みの馬を手放さない'), num('seller', '売る気', '高いほどセールや売買に出す'), num('activity', '活発さ', '高いほど出走・売買・入札が多い'), num('risk', '強気', '高いほど高値で入札する')),
    h('h3', {}, '好きな馬'),
    h('div', { class: 'row' }, tfield('好きな系統', f.favLines), tfield('好きな馬場', f.favSurface), tfield('好きな距離', f.favDistance), tfield('好きな成長型', f.favGrowth), tfield('好きな毛色', f.favCoat)),
    tfield('好きな脚質', f.favStyles),
    h('h3', {}, 'その他'),
    h('div', { class: 'row' }, tfield('頭数の上限を変える(0=標準)', f.capOverride, '標準は区分ごとに30頭'), isNew ? tfield('最初の馬をつくる', f.seed, '所持金と持ち馬を自動で用意する') : null),
    tfield('メモ', f.note),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: save }, '保存'),
      isNew ? null : [h('button', { class: 'ghost', onclick: async () => { if (await call(() => api('POST', `cpu-owners/${o.id}/slot`, {}), '判断を実行しました')) go('owners'); } }, '成長・引退の判断を今すぐ'),
        h('button', { class: 'ghost', onclick: async () => { const r = await call(() => api('POST', `cpu-owners/${o.id}/breed`, {})); if (r) { toast(r.message); go('owners'); } } }, '種付けを今すぐ'),
        h('button', { class: 'ghost', onclick: async () => { const a = prompt('所持金を増やす額(G)', '100000'); if (a && await call(() => api('POST', `cpu-owners/${o.id}/fund`, { amount: +a }), '入金しました')) go('owners'); } }, '入金'),
        h('button', { class: 'danger', onclick: async () => { if (!confirm(o.name + ' を削除しますか?持ち馬は完全引退になります(血統の記録は残ります)')) return; if (await call(() => api('DELETE', 'cpu-owners/' + encodeURIComponent(o.id)), '削除しました')) { ownerOpen = null; go('owners'); } } }, '削除')]));
  if (!isNew) {
    card.append(h('h3', {}, `持ち馬(${(o.horses || []).length}頭) 所持金 ${tn0(o.balance)}G`),
      h('table', {}, h('tr', {}, ['馬名', '区分', '性', '年齢', '能力', '素質', '戦績', '成長', '系統', '相場', '状態'].map(x => h('th', {}, x))),
        ...(o.horses || []).map(x => h('tr', {}, h('td', {}, h('b', {}, x.name)), h('td', {}, x.catLabel), h('td', {}, x.sex), h('td', {}, x.age), h('td', {}, x.total), h('td', {}, x.potential), h('td', {}, `${x.wins}勝/${x.runs}戦${x.g1Wins ? ' G1 ' + x.g1Wins : ''}`), h('td', {}, x.growth), h('td', {}, x.lineage),
          h('td', {}, tn0(x.fair) + 'G'), h('td', { class: 'hint' }, [x.saleRef ? '取引中 ' : '', x.pregnant ? '妊娠中 ' : '', x.registered ? '出走登録中 ' : '', x.studFee >= 0 ? `種付け ${tn0(x.studFee)}G` : ''].join(''))))),
      (o.log || []).length ? h('details', {}, h('summary', {}, `最近の出来事(${o.log.length})`), o.log.map(l => h('div', { class: 'hint' }, l))) : null);
  }
  return card;
}

// ---------------------------------------------------------------- セール会場
let venueOpen = null;
async function renderSaleVenues() {
  const d = await api('GET', 'sale-venues');
  const wrap = h('div', {});
  wrap.append(h('div', { class: 'card' }, h('div', { class: 'bar', style: 'margin:0' }, h('h2', { style: 'margin:0;flex:1' }, `セール会場(${d.items.length})`), h('button', { class: 'primary', onclick: () => { venueOpen = '__new'; go('salevenues'); } }, '会場を追加')),
    h('p', { class: 'hint' }, '会場ごとに「どんな馬が出られるか」と「開催する曜日・時刻」を決めます。会場の建物はゲーム内で /keiba sale で設置します(設置前でも、Web上のセールは動きます)。'),
    h('table', {}, h('tr', {}, ['会場', '出せる馬', '開催', '次回', 'いまの状態', '建物'].map(x => h('th', {}, x))),
      ...d.items.map(v => h('tr', { style: 'cursor:pointer', onclick: () => { venueOpen = v.id; go('salevenues'); } }, h('td', {}, h('b', {}, v.name), v.enabled ? '' : h('span', { class: 'hint' }, '(停止中)')), h('td', {}, v.condition), h('td', {}, v.schedule), h('td', {}, tdt(v.nextStartMs)),
        h('td', {}, v.active ? `${v.active.stateLabel} ${v.active.lotCount}頭` : '-'), h('td', {}, v.built ? `${v.dim} ${v.x},${v.y},${v.z}` : h('span', { class: 'hint' }, '未設置')))))));
  if (venueOpen) wrap.append(venueEditor(d, venueOpen));
  return wrap;
}

function venueEditor(d, id) {
  const isNew = id === '__new';
  const v = isNew ? { id: '', name: '', description: '', enabled: true, cats: ['FOAL'], minAge: 0, maxAge: 0, minWins: 0, maxWins: -1, minG1: 0, sexRule: '', wildOnly: false, minReserve: 100, maxLots: 24, lineage: '', startMinutes: [1200], intervalMin: 180, offsetMin: 0, dayMask: 127, listingMin: 60, zoneOffsetMin: '', note: '' } : d.items.find(x => x.id === id);
  if (!v) return h('p', { class: 'err' }, '会場が見つかりません');
  const f = {};
  f.name = h('input', { value: v.name }); f.description = h('input', { value: v.description, placeholder: '会場の説明(マイページに出ます)' }); f.enabled = h('input', { type: 'checkbox', checked: v.enabled }); f.wildOnly = h('input', { type: 'checkbox', checked: !!v.wildOnly });
  f.cats = chipSet(d.cats, d.catLabels, v.cats);
  f.sexRule = selectOf(['COLT', 'FILLY'], { COLT: '牡馬のみ', FILLY: '牝馬のみ' }, v.sexRule, '性別は問わない');
  f.lineage = h('input', { value: v.lineage, placeholder: '空=問わない' });
  f.times = h('input', { value: (v.startMinutes || []).map(m => `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`).join(','), placeholder: '例: 12:00,20:00' });
  f.days = chipSet(DAYS.map((_, i) => String(i)), Object.fromEntries(DAYS.map((x, i) => [String(i), x])), DAYS.map((_, i) => i).filter(i => v.dayMask & (1 << i)).map(String));
  const nums = { minAge: ['年齢の下限(0=なし)'], maxAge: ['年齢の上限(0=なし)'], minWins: ['最低勝利数'], maxWins: ['最大勝利数(-1=なし)'], minG1: ['G1勝利の最低数'], minReserve: ['最低価格の下限(G)'], maxLots: ['最大出品頭数'], listingMin: ['受付時間(開始の何分前から受け付ける)'] };
  for (const k of Object.keys(nums)) f[k] = tnum(v[k], k === 'maxWins' ? -1 : 0, 100000000);
  f.intervalMin = tnum(v.intervalMin || 0, 0, 10080); f.offsetMin = tnum(v.offsetMin || 0, 0, 10080);
  f.zone = tnum(v.zoneOffsetMin, -720, 840); f.zone.placeholder = '空=サーバーの時間';
  f.note = h('input', { value: v.note });
  const save = async () => {
    const mins = []; for (const t of f.times.value.split(',')) { const m = t.trim().match(/^(\d{1,2}):(\d{2})$/); if (m) mins.push(+m[1] * 60 + +m[2]); }
    let mask = 0; for (const i of f.days.value()) mask |= 1 << +i;
    const body = { id: v.id, name: f.name.value, description: f.description.value, enabled: f.enabled.checked, wildOnly: f.wildOnly.checked, cats: f.cats.value(), sexRule: f.sexRule.value, lineage: f.lineage.value, startMinutes: mins, intervalMin: +f.intervalMin.value, offsetMin: +f.offsetMin.value, dayMask: mask, note: f.note.value };
    for (const k of Object.keys(nums)) body[k] = +f[k].value;
    if (f.zone.value !== '') body.zoneOffsetMin = +f.zone.value;
    if (!body.cats.length) return toast('出せる馬の種類を1つ以上選んでください', true);
    const r = await call(() => api('POST', 'sale-venues', body), '保存しました');
    if (r) { venueOpen = r.item.id; go('salevenues'); }
  };
  return h('div', { class: 'card' }, h('div', { class: 'bar', style: 'margin:0 0 8px' }, h('h2', { style: 'margin:0;flex:1' }, isNew ? '新しいセール会場' : v.name), h('button', { class: 'ghost', onclick: () => { venueOpen = null; go('salevenues'); } }, '閉じる')),
    h('div', { class: 'row' }, tfield('会場の名前', f.name), tfield('説明', f.description), tfield('開催する', f.enabled), tfield('野生の馬だけ(馬探屋が捕まえた馬)', f.wildOnly)),
    h('h3', {}, 'どんな馬のセールか'), tfield('出せる馬の種類', f.cats),
    h('div', { class: 'row' }, tfield('年齢の下限', f.minAge), tfield('年齢の上限', f.maxAge), tfield('最低勝利数', f.minWins), tfield('最大勝利数', f.maxWins), tfield('G1勝利の最低数', f.minG1), tfield('性別', f.sexRule), tfield('系統', f.lineage)),
    h('h3', {}, '開催の予定'),
    h('div', { class: 'row' }, tfield('間隔(分)', f.intervalMin, '営業時間のなかで、この分ごとに開きます(例: 180=3時間ごと)。止まっているあいだは数えません。0なら、下の「曜日・開始時刻」で開きます'), tfield('最初の開始(分)', f.offsetMin, '営業時間の数え始めから何分後に最初を開くか(会場ごとにずらすと、重なりません)')),
    h('p', { class: 'hint' }, '▼ 間隔が0のときだけ使います(指定した時刻に開く)'), tfield('開催する曜日', f.days), tfield('開始時刻(カンマ区切りで複数可)', f.times),
    h('div', { class: 'row' }, tfield('受付時間(分)', f.listingMin, '開始のこの分数前から出品を受け付ける'), tfield('最大出品頭数', f.maxLots, '多すぎる分は最低価格の低い順に残す'), tfield('最低価格の下限(G)', f.minReserve), tfield('時刻の基準(UTCからの分、空=サーバー)', f.zone, '日本時間は 540')),
    tfield('メモ', f.note),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: save }, '保存'),
      isNew ? null : [h('button', { class: 'primary', onclick: async () => { if (await call(() => api('POST', 'sales/open', { venueId: v.id, startInMin: 0 }), '開きました(最短で開始します)')) go('salevenues'); } }, 'いますぐ開く(最短)'),
        h('button', { class: 'ghost', onclick: async () => { const m = prompt('何分後に開始しますか?', '10'); if (m !== null && await call(() => api('POST', 'sales/open', { venueId: v.id, startInMin: +m || 0 }), '開きました')) go('salevenues'); } }, '今すぐ開く(臨時開催)'),
        h('button', { class: 'danger', onclick: async () => { if (confirm(v.name + ' を削除しますか?(開催中のセールは中止)') && await call(() => api('DELETE', 'sale-venues/' + encodeURIComponent(v.id)), '削除しました')) { venueOpen = null; go('salevenues'); } } }, '削除')]));
}

// ---------------------------------------------------------------- セール・売買の監視
// セールの進行を飛ばすボタン(状態ごとに出すものが変わる)
function saleSkips(e) {
  const skip = (step, label, ask) => h('button', { onclick: async () => { if ((!ask || confirm(ask)) && await call(() => api('POST', `sales/${e.id}/skip`, { step }), '進めました')) go('trademon'); } }, label);
  const out = [];
  if (e.state === 'LISTING') out.push(skip('receiving', '受付を締め切る', '出品の受付をいま締め切ります。よろしいですか?'));
  if (e.state === 'LISTING' || e.state === 'RECEIVING') out.push(skip('auction', '競りをいま始める', '搬入を待たずに、競りをいま始めます。よろしいですか?'));
  if (e.state === 'AUCTION') {
    const next = e.phase === 'PRESENT' ? '紹介を飛ばして競りへ' : e.phase === 'BID' ? 'この馬の競りを終える' : '次の馬へ';
    out.push(skip('lot', next, e.phase === 'BID' ? 'いまの最高額で、この馬の競りを終わらせます。よろしいですか?' : null));
    out.push(skip('finish', '競りを全部終える', '残りの馬を飛ばして、セールを終わらせます(残りの馬は出品者に戻ります)。よろしいですか?'));
  }
  return out;
}

async function renderTradeMon() {
  const [s, m] = await Promise.all([api('GET', 'sales'), api('GET', 'market')]);
  const wrap = h('div', {});
  wrap.append(h('div', { class: 'card' }, h('h2', {}, 'セール(新しい順)'),
    h('table', {}, h('tr', {}, ['会場', '状態', '開始', '頭数', '落札', '合計', '中の馬', ''].map(x => h('th', {}, x))),
      ...s.items.map(e => h('tr', {}, h('td', {}, h('b', {}, e.venueName)), h('td', {}, e.stateLabel + (e.cancelReason ? ` (${e.cancelReason})` : '')), h('td', {}, tdt(e.startMs)), h('td', {}, e.lotCount), h('td', {}, e.soldCount), h('td', {}, tn0(e.soldTotal) + 'G'), h('td', {}, e.currentHorse), 
        h('td', {}, ['LISTING', 'RECEIVING', 'AUCTION'].includes(e.state) ? h('div', { class: 'bar', style: 'margin:0;gap:4px;flex-wrap:wrap' }, ...saleSkips(e), h('button', { class: 'danger', onclick: async () => { if (confirm('このセールを中止しますか?(預けた馬は返し、入札金は戻ります)') && await call(() => api('POST', `sales/${e.id}/cancel`, {}), '中止しました')) go('trademon'); } }, '中止')) : '')))),
    s.items.length ? null : h('p', { class: 'hint' }, 'まだセールがありません')));
  wrap.append(h('div', { class: 'card' }, h('h2', {}, '売買サイト'),
    h('table', {}, h('tr', {}, ['区分', '成立', '平均', '販売中', '最安'].map(x => h('th', {}, x))), ...Object.values(m.stats).map(x => h('tr', {}, h('td', {}, x.label), h('td', {}, x.sold + '件'), h('td', {}, x.sold ? tn0(x.avgSold) + 'G' : '-'), h('td', {}, x.open + '件'), h('td', {}, x.open ? tn0(x.lowest) + 'G' : '-')))),
    h('h3', {}, '出品(新しい順・200件まで)'),
    h('table', {}, h('tr', {}, ['馬', '区分', '売り主', '売値', '相場', '状態', '期限', '限定', ''].map(x => h('th', {}, x))),
      ...m.items.map(x => h('tr', {}, h('td', {}, h('b', {}, x.name)), h('td', {}, x.catLabel), h('td', {}, x.seller), h('td', {}, tn0(x.soldPrice || x.price) + 'G'), h('td', {}, tn0(x.fair) + 'G'), h('td', {}, x.statusLabel + (x.buyer ? ` → ${x.buyer}` : '')), h('td', {}, tdt(x.expiresMs)), h('td', {}, x.restricted ? (x.buyerNames || []).join('、') : ''),
        h('td', {}, x.status === 'OPEN' ? h('button', { class: 'danger', onclick: async () => { if (await call(() => api('POST', `market/${x.id}/cancel`, {}), '取り下げました')) go('trademon'); } }, '取り下げ') : '')))),
    m.items.length ? null : h('p', { class: 'hint' }, '出品はありません')));
  return wrap;
}

// ---------------------------------------------------------------- 取引の設定
let tsGroup = null, tsQuery = '';
async function renderTradeSet() {
  const d = await api('GET', 'trade-settings');
  const groups = {}; for (const it of d.items) (groups[it.group] = groups[it.group] || []).push(it);
  const inputs = {};
  const wrap = h('div', {});
  try { const od = await api('GET', 'ops'); wrap.append(presetsCard(od.presets, () => go('tradeset'))); } catch (e) { /* プリセットが出せなくても設定は変えられる */ }
  wrap.append(h('div', { class: 'card' }, h('h2', {}, '取引の設定'), h('p', { class: 'hint' }, 'CPU馬主・セール・売買サイト・値付けの細かい数値です。保存するとすぐ反映されます。薄い文字は初期値です。'),
    h('div', { class: 'bar', style: 'margin:0' }, h('button', { class: 'primary', onclick: async () => {
      const values = {}; for (const [k, i] of Object.entries(inputs)) if (i.value !== '' && +i.value !== +i.dataset.cur) values[k] = +i.value;
      const r = await call(() => api('PUT', 'trade-settings', { values }), null); if (r) { toast(`${r.changed}件を保存しました`); go('tradeset'); } } }, '変更を保存'),
      h('button', { class: 'danger', onclick: async () => { if (confirm('すべて初期値に戻しますか?') && await call(() => api('POST', 'trade-settings/reset', {}), '初期値に戻しました')) go('tradeset'); } }, '初期値に戻す'))));
  // 管理タブレットの「数値の設定」と同じ並びで、グループごとのタブ(+ぜんぶを横断する検索)
  const names = Object.keys(groups);
  if (!tsGroup || !groups[tsGroup]) tsGroup = names.includes('銀行') ? '銀行' : names[0];
  const q = tsQuery.trim().toLowerCase();
  const search = h('input', { placeholder: '数値を検索(名前・説明・キー。例: 還元率 / 制限時間 / bank.rank)', value: tsQuery, style: 'width:420px', onkeydown: e => { if (e.key === 'Enter') { tsQuery = e.target.value; go('tradeset'); } } });
  wrap.append(h('div', { class: 'card' }, h('div', { class: 'bar', style: 'margin:0 0 8px' }, search, h('button', { onclick: () => { tsQuery = search.value; go('tradeset'); } }, '検索'), q ? h('button', { class: 'ghost', onclick: () => { tsQuery = ''; go('tradeset'); } }, '検索をやめる') : null),
    h('div', { class: 'bar', style: 'margin:0;flex-wrap:wrap' },
      ...names.map(g => h('button', { class: !q && g === tsGroup ? '' : 'ghost', title: groups[g].length + '件', onclick: () => { tsGroup = g; tsQuery = ''; go('tradeset'); } }, `${g}(${groups[g].length})`)),
      h('button', { class: 'ghost', title: 'スロット台ごとの設定は「カジノ」のタブにあります', onclick: () => go('casino') }, 'スロット台(通常・VIP) →カジノ'))));
  const field = it => { const i = tnum(it.value, it.min, it.max, Number.isInteger(it.def) && Number.isInteger(it.min) ? 1 : 0.01); i.dataset.cur = it.value; inputs[it.key] = i; return tfield(it.label, i, `${it.note ? it.note + ' ・ ' : ''}初期値 ${it.def}(${it.min}〜${it.max}) ・ ${it.key}`); };
  if (q) {
    let n = 0;
    for (const [g, items] of Object.entries(groups)) {
      const hit = items.filter(it => (it.label + ' ' + (it.note || '') + ' ' + it.key + ' ' + g).toLowerCase().includes(q));
      if (!hit.length) continue; n += hit.length;
      wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, g + `(${hit.length}件)`), h('div', { class: 'row' }, ...hit.map(field))));
    }
    if (!n) wrap.append(h('div', { class: 'card' }, h('p', { class: 'hint' }, '見つかりませんでした。')));
  } else {
    wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, tsGroup), h('div', { class: 'row' }, ...groups[tsGroup].map(field))));
  }
  return wrap;
}

// ---------------------------------------------------------------- 生産牧場(コンピューター生産施設)
let farmOpen = null;
async function renderFarms() {
  const d = await api('GET', 'farms');
  const wrap = h('div', {});
  wrap.append(h('div', { class: 'card' }, h('div', { class: 'bar', style: 'margin:0' }, h('h2', { style: 'margin:0;flex:1' }, `生産牧場(${d.items.length})`),
    h('button', { onclick: async () => { const r = await call(() => api('POST', 'seed-defaults', { owners: false, farms: true }), null); if (r) { toast(`標準の牧場を${r.added}件追加しました`); go('farms'); } } }, '標準の牧場を追加'), h('button', { class: 'primary', onclick: () => { farmOpen = '__new'; go('farms'); } }, '牧場を建てる')),
    h('p', { class: 'hint' }, '生産牧場はいくつでも作れます。牡馬・繁殖牝馬・幼駒を自動で用意し、種付け→育成→セール/売買サイトへの出品までを自分で行います。牧場主の能力と好みで判断が変わります。建物はゲーム内に建てます(場所を決めて「建築を依頼」するとゲームが動いている間に自動で建ちます。コマンド: /keiba farm)。'),
    h('table', {}, h('tr', {}, ['牧場', '牧場主の能力', '幼駒', '競走馬', '牡馬', '繁殖牝馬', '合計', '所持金', '友人', '建物', '状態'].map(x => h('th', {}, x))),
      ...d.items.map(o => h('tr', { style: 'cursor:pointer', onclick: () => { farmOpen = o.id; go('farms'); } },
        h('td', {}, h('b', {}, o.ranchName || o.name), h('div', { class: 'hint' }, o.name)), h('td', { class: 'hint' }, o.summary),
        ...['FOAL', 'RACER', 'STALLION', 'MARE'].map(c => h('td', {}, o.counts[c])), h('td', {}, `${o.total}/${o.cap}`), h('td', {}, tn0(o.balance) + 'G'), h('td', {}, o.friends + '人'),
        h('td', {}, o.farm.placed ? `${o.farm.built ? '建築済' : o.farm.buildRequested ? '建築待ち' : '場所のみ'} ${o.farm.x},${o.farm.y},${o.farm.z}` : h('span', { class: 'hint' }, '未設置')),
        h('td', {}, o.enabled ? h('span', { class: 'ok' }, '稼働中') : h('span', { class: 'hint' }, '停止中'))))),
    d.items.length ? null : h('p', { class: 'hint' }, 'まだ生産牧場がありません。「牧場を建てる」から作れます。')));
  if (farmOpen) wrap.append(await farmEditor(d, farmOpen));
  return wrap;
}

async function farmEditor(d, id) {
  const isNew = id === '__new';
  const o = isNew ? { id: '', name: '', crown: '', ranchName: '', enabled: true, eye: 60, judge: 60, breed: 60, trade: 60, wealth: 60, ranchLevel: 3, attachment: 40, seller: 70, activity: 60, risk: 50, favLines: [], favStyles: [], favSurface: '', favDistance: '', favGrowth: '', favCoat: '', favSkills: [], note: '', log: [],
    farm: { minStallions: -1, minMares: -1, capTotal: 0, marketPct: -1, trainYears: -1, incomePerDay: -1, greed: 50, friendliness: 50, placed: false, built: false, dim: 'minecraft:overworld', x: 0, y: 64, z: 0, rot: 0 }, friendList: [] }
    : await api('GET', 'farms/' + encodeURIComponent(id));
  const op = d.options, fm = o.farm;
  const f = {};
  const num = (k, label, hint) => { f[k] = tnum(o[k], 0, 100); return tfield(label, f[k], hint); };
  const fnum = (k, label, hint, min, max, step) => { f['f_' + k] = tnum(fm[k], min, max, step); return tfield(label, f['f_' + k], hint); };
  f.name = h('input', { value: o.name, placeholder: '牧場主の名前' }); f.crown = h('input', { value: o.crown, placeholder: '冠名(産駒の馬名の頭)' }); f.ranchName = h('input', { value: o.ranchName, placeholder: '例: ○○ファーム' });
  f.enabled = h('input', { type: 'checkbox', checked: o.enabled });
  f.favLines = h('input', { value: (o.favLines || []).join(','), placeholder: '系統名をカンマ区切り(例: サンデー,ミスプロ)' });
  f.favStyles = chipSet(op.styles, op.styleLabels, o.favStyles || []);
  f.favSurface = selectOf(op.surfaces, op.surfaceLabels, o.favSurface, 'こだわらない');
  f.favDistance = selectOf(op.distances, op.distanceLabels, o.favDistance, 'こだわらない');
  f.favGrowth = selectOf(op.growths, op.growthLabels, o.favGrowth, 'こだわらない');
  f.favCoat = h('input', { value: o.favCoat, placeholder: '例: 芦毛(空=こだわらない)' });
  const skillIds = (op.skills || []).map(s => s.id), skillLabels = Object.fromEntries((op.skills || []).map(s => [s.id, s.name]));
  f.favSkills = chipSet(skillIds, skillLabels, o.favSkills || []);
  f.note = h('textarea', {}, o.note || '');
  f.seed = h('input', { type: 'checkbox', checked: isNew });
  const save = async () => {
    const farm = {};
    for (const [k, step] of [['minStallions'], ['minMares'], ['capTotal'], ['marketPct'], ['trainYears', 0.1], ['incomePerDay'], ['greed'], ['friendliness']]) farm[k] = +f['f_' + k].value;
    const body = { id: o.id, name: f.name.value, crown: f.crown.value, ranchName: f.ranchName.value, enabled: f.enabled.checked,
      favLines: f.favLines.value.split(',').map(x => x.trim()).filter(Boolean), favStyles: f.favStyles.value(), favSkills: f.favSkills.value(),
      favSurface: f.favSurface.value, favDistance: f.favDistance.value, favGrowth: f.favGrowth.value, favCoat: f.favCoat.value.trim(), note: f.note.value, seed: f.seed.checked,
      createdMs: o.createdMs, log: o.log, farm };
    for (const k of ['eye', 'judge', 'breed', 'trade', 'wealth', 'attachment', 'seller', 'activity', 'risk']) body[k] = +f[k].value;
    body.ranchLevel = +f.ranchLevel.value;
    const r = await call(() => api('POST', 'farms', body), '保存しました');
    if (r) { farmOpen = r.item.id; go('farms'); }
  };
  f.ranchLevel = tnum(o.ranchLevel, 0, 5);
  const act = (label, path, msg, cls, bodyFn) => h('button', { class: cls || 'ghost', onclick: async () => { const r = await call(() => api('POST', `farms/${o.id}/${path}`, bodyFn ? bodyFn() : {}), msg); if (r) { if (r.message) toast(r.message); go('farms'); } } }, label);
  const card = h('div', { class: 'card' },
    h('div', { class: 'bar', style: 'margin:0 0 8px' }, h('h2', { style: 'margin:0;flex:1' }, isNew ? '新しい生産牧場' : (o.ranchName || o.name) + ' の設定'), h('button', { class: 'ghost', onclick: () => { farmOpen = null; go('farms'); } }, '閉じる')),
    h('div', { class: 'row' }, tfield('牧場主の名前', f.name), tfield('冠名', f.crown, '産駒の名前の頭につく'), tfield('牧場の名前', f.ranchName), tfield('稼働する', f.enabled)),
    h('h3', {}, '牧場主の能力'), h('p', { class: 'hint' }, '0〜100。能力が高いほど、血統や価格の見極めが上手になり、良い種付けを選びます。'),
    h('div', { class: 'row' },
      num('eye', '目利き', '馬の値打ちを見抜く力。低いと価格を読み違える'), num('judge', '判断力', '馬を手放す・残す判断。余った馬を整理する時の選び方'), num('breed', '配合', '種付け相手の選び方。高いほど血統(ボーナス)を重く見る'), num('trade', '交渉', '入札・値付けのうまさ'),
      num('wealth', '金持ち度', '高いほど所持金が大きく、定期収入も増える'), tfield('牧場レベル', f.ranchLevel, '0〜5。他の牧場の馬のコメントの精度'),
      num('attachment', '愛着', '高いほど強い馬・好みの馬を手元に残す'), num('seller', '売る気', '高いほどセール・売買に出す'), num('activity', '活発さ', '高いほど入札・売買が多い'), num('risk', '強気', '高いほど高値で入札する')),
    h('h3', {}, '好み'),
    h('div', { class: 'row' }, tfield('好きな系統', f.favLines), tfield('好きな馬場', f.favSurface), tfield('好きな距離', f.favDistance), tfield('好きな成長型', f.favGrowth), tfield('好きな毛色', f.favCoat)),
    tfield('好きな脚質', f.favStyles),
    tfield('好きなスキル', f.favSkills, '選ぶと、そのスキルを持つ馬を高く評価します'),
    h('h3', {}, '牧場の運営'), h('p', { class: 'hint' }, '空欄にしたい項目は「-1」にすると、取引の設定にある標準値が使われます(頭数の上限は0=標準)。'),
    h('div', { class: 'row' },
      fnum('minStallions', '牡馬の最低頭数', '下回ると指定の時刻に自動で用意(-1=標準)', -1, 100), fnum('minMares', '繁殖牝馬の最低頭数', '-1=標準', -1, 100),
      fnum('capTotal', '所持頭数の上限', '最大100頭(0=標準)。超えると好みと能力で不要な馬を手放す', 0, 100),
      fnum('marketPct', '売買サイトに出す割合(%)', '残りはセールに出す(-1=標準)', -1, 100), fnum('trainYears', '幼駒の育成期間(年)', 'この期間のあとセール・売買へ(-1=標準)', -1, 5, 0.1),
      fnum('incomePerDay', '定期収入(G/日)', '-1=金持ち度から自動', -1, 100000000), fnum('greed', '欲深さ', '高いほど高く売りたがり、種付け料・値引きが渋い', 0, 100), fnum('friendliness', '人なつこさ', '高いほど友好度が上がりやすく、値引きも大きい', 0, 100)),
    h('div', { class: 'row' }, isNew ? tfield('最初の馬をつくる', f.seed, '所持金と牡馬・繁殖牝馬・幼駒を自動で用意する') : null),
    tfield('メモ', f.note),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: save }, '保存'),
      isNew ? null : [act('育成・整理を今すぐ', 'slot', '実行しました'), act('種付けを今すぐ', 'breed'), act('不足分を生成', 'generate'),
        h('button', { class: 'ghost', onclick: async () => { const a = prompt('所持金を増やす額(G)', '100000'); if (a && await call(() => api('POST', `farms/${o.id}/fund`, { amount: +a }), '入金しました')) go('farms'); } }, '入金'),
        h('button', { class: 'danger', onclick: async () => { if (!confirm((o.ranchName || o.name) + ' を削除しますか?馬は完全引退になります(血統の記録は残ります)')) return; if (await call(() => api('DELETE', 'farms/' + encodeURIComponent(o.id)), '削除しました')) { farmOpen = null; go('farms'); } } }, '削除')]));
  if (!isNew) {
    // 建物
    const s = {};
    s.dim = h('input', { value: fm.dim || 'minecraft:overworld' }); s.x = tnum(fm.x, -30000000, 30000000); s.y = tnum(fm.y, -64, 320); s.z = tnum(fm.z, -30000000, 30000000);
    s.rot = selectOf(['0', '1', '2', '3'], { 0: '南向き', 1: '西向き', 2: '北向き', 3: '東向き' }, String(fm.rot || 0));
    s.build = h('input', { type: 'checkbox', checked: true });
    card.append(h('h3', {}, '建物'), h('p', { class: 'hint' }, fm.placed ? `現在: ${fm.dim} (${fm.x}, ${fm.y}, ${fm.z}) ${fm.built ? '建築済み' : fm.buildRequested ? '建築待ち(ゲームが動くと自動で建ちます)' : '場所だけ決まっています'}` : 'まだ場所が決まっていません。座標を入れて「場所を決める」を押してください。ゲーム内では /keiba farm place <牧場> でも決められます。'),
      h('div', { class: 'row' }, tfield('ディメンション', s.dim), tfield('X', s.x), tfield('Y', s.y), tfield('Z', s.z), tfield('向き', s.rot), tfield('すぐ建てる', s.build)),
      h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => { if (await call(() => api('POST', `farms/${o.id}/place`, { dim: s.dim.value, x: +s.x.value, y: +s.y.value, z: +s.z.value, rot: +s.rot.value, build: s.build.checked }), '場所を決めました')) go('farms'); } }, '場所を決める'),
        fm.placed ? [act('建築を依頼', 'build', '依頼しました'), act('場所を取り消す', 'unplace', '取り消しました')] : null));
    // 友好度
    const fn = h('input', { placeholder: 'プレイヤー名' }), fp = tnum(10, -100000, 100000);
    card.append(h('h3', {}, `友好度(${(o.friendList || []).length}人)`), h('p', { class: 'hint' }, 'プレイヤーが牧場と取引するほど上がります。上がると種付け料の値引き、頼み込みで買える馬が増え、牧場主の牡馬での繁殖もしてもらえます。'),
      h('div', { class: 'row' }, tfield('プレイヤー', fn), tfield('増減(ポイント)', fp)),
      h('div', { class: 'bar' }, h('button', { class: 'ghost', onclick: async () => { const r = await call(() => api('POST', `farms/${o.id}/friend`, { name: fn.value.trim(), delta: +fp.value }), null); if (r) { toast(r.message); go('farms'); } } }, '友好度を増減'),
        h('button', { class: 'ghost', onclick: async () => { const r = await call(() => api('POST', `farms/${o.id}/friend`, { name: fn.value.trim(), set: true, points: +fp.value }), null); if (r) { toast(r.message); go('farms'); } } }, 'この値にする')),
      (o.friendList || []).length ? h('table', {}, h('tr', {}, ['プレイヤー', '友好度', 'ポイント'].map(x => h('th', {}, x))), ...o.friendList.map(x => h('tr', {}, h('td', {}, x.name), h('td', {}, x.levelLabel), h('td', {}, x.points)))) : '');
    card.append(h('h3', {}, `持ち馬(${(o.horses || []).length}頭) 所持金 ${tn0(o.balance)}G`),
      h('table', {}, h('tr', {}, ['馬名', '区分', '性', '年齢', '能力', '素質', '戦績', '成長', '系統', '相場', '状態'].map(x => h('th', {}, x))),
        ...(o.horses || []).map(x => h('tr', {}, h('td', {}, h('b', {}, x.name)), h('td', {}, x.catLabel), h('td', {}, x.sex), h('td', {}, x.age), h('td', {}, x.total), h('td', {}, x.potential), h('td', {}, `${x.wins}勝/${x.runs}戦${x.g1Wins ? ' G1 ' + x.g1Wins : ''}`), h('td', {}, x.growth), h('td', {}, x.lineage),
          h('td', {}, tn0(x.fair) + 'G'), h('td', { class: 'hint' }, [x.saleRef ? '取引中 ' : '', x.pregnant ? '妊娠中 ' : '', x.registered ? '出走登録中 ' : '', x.studFee >= 0 ? `種付け ${tn0(x.studFee)}G` : ''].join(''))))),
      (o.log || []).length ? h('details', {}, h('summary', {}, `最近の出来事(${o.log.length})`), o.log.map(l => h('div', { class: 'hint' }, l))) : '');
  }
  return card;
}

// ---------------------------------------------------------------- 出走の穴(出られるレースがない馬がいないか)
async function renderCoverage() {
  const d = await api('GET', 'race-coverage');
  const wrap = h('div', {});
  wrap.append(h('div', { class: 'card' }, h('h2', {}, '出走できるレースの穴'),
    h('p', { class: 'hint' }, `馬の典型(年齢×勝ち数×性別)ごとに、いまのレース一覧で出走資格を満たすレースの数を数えます。${d.min}件未満の行は穴(または薄い所)です。レースの条件を直すか、レースを足してください。`),
    d.problems.length ? h('div', {}, h('p', { class: 'err' }, `穴・薄い所: ${d.problems.length}件`), h('ul', {}, ...d.problems.map(x => h('li', {}, x)))) : h('p', { class: 'ok' }, 'どの馬にも出られるレースがあります')));
  const rows = d.rows.filter(r => r.sex === '牡');
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '出走できるレース数(牡馬。牝馬は牝馬限定戦のぶんだけ増えます)'),
    h('table', {}, h('tr', {}, ['年齢', '勝ち数', '通常レース', '自動処理レース', '合計'].map(x => h('th', {}, x))),
      ...rows.map(r => h('tr', {}, h('td', {}, r.age + '歳'), h('td', {}, r.wins + '勝'), h('td', {}, r.manual), h('td', {}, r.auto), h('td', { class: r.count < d.min ? 'err' : '' }, r.count))))));
  return wrap;
}

// ---------------------------------------------------------------- 株
async function renderStocks() {
  const d = await api('GET', 'stocks');
  const wrap = h('div', {});
  const kindLabel = Object.fromEntries(d.kinds.map(k => [k.id, k.label]));
  wrap.append(h('div', { class: 'card' }, h('h2', {}, '株'),
    h('p', { class: 'hint' }, '銘柄を作ると、決めた間隔(1時間ごとなど)で値段が少しずつ動きます。動き方は「定額(±100Gなど)」「定率(±10%など)」「どちらか」から選べ、値段は銘柄ごとの最低値・最大値を超えません。プレイヤーも視聴者も、公開ページ /stocks/ で売り買いできます(手数料などは「取引の設定」の「株」)。'),
    h('p', { class: 'hint' }, `公開ページ: ${location.origin}/stocks/ ・ いま ${d.enabled ? '売買できます' : '止めています(「取引の設定」→「株」)'}`),
    d.items.length ? h('table', {}, h('tr', {}, ['コード', '名前', '値段', '最低〜最大', '間隔', '動き', '24h', '状態', ''].map(x => h('th', {}, x))),
      ...d.items.map(s => h('tr', {},
        h('td', {}, s.code), h('td', {}, s.name), h('td', {}, tn0(s.price) + 'G'), h('td', { class: 'hint' }, `${tn0(s.min)}〜${tn0(s.max)}`), h('td', {}, s.intervalMin + '分'),
        h('td', { class: 'hint' }, `${kindLabel[s.kind] || s.kind} ${s.kind !== 'PCT' ? '±' + tn0(s.moveAbs) + 'G ' : ''}${s.kind !== 'ABS' ? '±' + s.movePct + '%' : ''}`),
        h('td', { class: s.chg24 >= 0 ? 'ok' : 'err' }, (s.chg24 >= 0 ? '+' : '') + s.chg24Pct + '%'),
        h('td', {}, s.enabled ? h('span', { class: 'ok' }, '動いている') : '停止中'),
        h('td', {},
          h('button', { onclick: async () => { if (await call(() => api('POST', 'stocks/' + s.id + '/step', { n: 1 }), '1回動かしました')) go('stocks'); } }, '今すぐ動かす'), ' ',
          h('button', { onclick: () => editStock(s) }, '編集'), ' ',
          h('button', { class: 'danger', onclick: async () => { if (confirm(`「${s.name}」を消しますか?\n持っている人には、いまの値段で返金します。`) && await call(() => api('DELETE', 'stocks/' + s.id), '消しました')) go('stocks'); } }, '消す'))))) : h('p', { class: 'hint' }, 'まだ銘柄がありません。下から作ってください。')));
  const box = h('div', {});
  wrap.append(box);
  function editStock(s) {
    const o = s || { name: '', code: '', sector: '', desc: '', price: 1000, min: 500, max: 3000, intervalMin: 60, kind: 'BOTH', moveAbs: 100, movePct: 5, upBias: 50, pull: 0.15, spikePct: 2, enabled: true };
    const f = {};
    f.name = h('input', { value: o.name, maxlength: 24 }); f.code = h('input', { value: o.code, maxlength: 6, placeholder: '空なら自動' }); f.sector = h('input', { value: o.sector, maxlength: 16 });
    f.desc = h('input', { value: o.desc, maxlength: 200 });
    f.price = tnum(o.price, 1, 1e12, 1); f.min = tnum(o.min, 1, 1e12, 1); f.max = tnum(o.max, 2, 1e12, 1);
    f.intervalMin = tnum(o.intervalMin, 1, 10080, 1);
    f.kind = h('select', {}, ...d.kinds.map(k => h('option', { value: k.id, selected: k.id === o.kind }, k.label)));
    f.moveAbs = tnum(o.moveAbs, 0, 1e12, 1); f.movePct = tnum(o.movePct, 0, 90, 0.5);
    f.upBias = tnum(o.upBias, 0, 100, 1); f.pull = tnum(o.pull, 0, 1, 0.05); f.spikePct = tnum(o.spikePct, 0, 50, 0.5);
    f.enabled = h('input', { type: 'checkbox' }); f.enabled.checked = !!o.enabled;
    f.backfill = tnum(96, 0, 500, 1);
    box.replaceChildren(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, s ? `「${s.name}」を編集` : '銘柄を作る'),
      h('div', { class: 'row' }, tfield('名前', f.name), tfield('コード(英数字2〜6)', f.code), tfield('業種', f.sector), tfield('説明', f.desc)),
      h('div', { class: 'row' }, tfield('いまの値段(G)', f.price, '最低値〜最大値に収まります'), tfield('最低値(G)', f.min), tfield('最大値(G)', f.max), tfield('値段が動く間隔(分)', f.intervalMin, '60=1時間ごと')),
      h('div', { class: 'row' }, tfield('動き方', f.kind), tfield('定額の上限(±G)', f.moveAbs, '例: 100 → 1回に最大±100G'), tfield('定率の上限(±%)', f.movePct, '例: 10 → 1回に最大±10%'), tfield('上がる確率(%)', f.upBias, '50で上下とも同じ')),
      h('div', { class: 'row' }, tfield('真ん中へ戻す強さ(0〜1)', f.pull, '0だと端に張り付きやすい'), tfield('急騰・急落の起きやすさ(%)', f.spikePct, '起きると動きが最大3倍'), tfield('動かす', f.enabled), s ? null : tfield('過去のローソク足(本)', f.backfill, '作った直後のグラフ用')),
      h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => {
        const body = { id: s ? s.id : '', name: f.name.value, code: f.code.value, sector: f.sector.value, desc: f.desc.value, price: +f.price.value, min: +f.min.value, max: +f.max.value,
          intervalMin: +f.intervalMin.value, kind: f.kind.value, moveAbs: +f.moveAbs.value, movePct: +f.movePct.value, upBias: +f.upBias.value, pull: +f.pull.value, spikePct: +f.spikePct.value, enabled: f.enabled.checked };
        if (!s) body.backfill = +f.backfill.value;
        const r = await call(() => api('POST', 'stocks', body));
        if (r && r.ok) { toast(r.message); go('stocks'); } else if (r) toast(r.error || '保存できませんでした', true);
      } }, s ? '保存' : '作る'), ' ', h('button', { onclick: () => box.replaceChildren(createBtn()) }, 'やめる'),
        s ? [' ', h('button', { onclick: async () => { const p = prompt('いまの値段を直接決めます(G)', s.price); if (p && await call(() => api('POST', 'stocks/' + s.id + '/price', { price: +p }), '値段を変えました')) go('stocks'); } }, '値段を直接決める'),
          ' ', h('button', { onclick: async () => { if (await call(() => api('POST', 'stocks/' + s.id + '/step', { n: 10 }), '10回動かしました')) go('stocks'); } }, '10回動かす')] : null)));
  }
  function createBtn() { return h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: () => editStock(null) }, '銘柄を作る')); }
  box.append(createBtn());
  return wrap;
}

// ---------------------------------------------------------------- 換金所
async function renderExchange() {
  const d = await api('GET', 'exchange');
  const wrap = h('div', {});
  wrap.append(h('div', { class: 'card' }, h('h2', {}, '換金所'),
    h('p', { class: 'hint' }, 'マイクラのエメラルド・金・ダイヤモンドをGに替える施設です。レート・手数料・1日の上限・相場の変動・会員ランクは「取引の設定」の「換金所」で変えられます。建物はゲーム内に建ち、中の両替商NPCに話しかけると持ち物の鉱物がまとめて換金されます(コマンド: /keiba exchange)。'),
    h('table', {}, h('tr', {}, ['鉱物', '基準レート', '今日のレート', '相場'].map(x => h('th', {}, x))),
      ...d.rates.map(r => h('tr', {}, h('td', {}, r.label), h('td', {}, r.base + 'G'), h('td', {}, r.today + 'G'), h('td', { class: r.swing >= 0 ? 'ok' : 'err' }, (r.swing >= 0 ? '+' : '') + r.swing + '%')))),
    h('p', { class: 'hint' }, `手数料 ${d.feePct}% ・ 1日の上限 ${d.dailyCap > 0 ? tn0(d.dailyCap) + 'G' : 'なし'} ・ ${d.enabled ? '営業中' : 'お休み中'}`)));
  const name = h('input', { value: '換金所', placeholder: '名前' });
  const x = tnum(0, -30000000, 30000000, 1), y = tnum(64, -64, 320, 1), z = tnum(0, -30000000, 30000000, 1), rot = tnum(0, 0, 3, 1);
  const dim = h('input', { value: 'minecraft:overworld' });
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, `換金所の場所(${d.shops.length})`),
    h('table', {}, h('tr', {}, ['名前', '場所', '状態', ''].map(q => h('th', {}, q))),
      ...d.shops.map(s => h('tr', {}, h('td', {}, s.name), h('td', { class: 'hint' }, s.placed ? `${s.dim} ${s.x},${s.y},${s.z} 向き${s.rot}` : '未設置'),
        h('td', {}, s.built ? h('span', { class: 'ok' }, '建築済') : s.buildRequested ? '建築待ち' : s.placed ? '場所のみ' : ''),
        h('td', {}, h('button', { onclick: async () => { if (await call(() => api('POST', 'exchange/shop', { id: s.id, build: true }), '建築を依頼しました(ゲームが動いている間に建ちます)')) go('exchange'); } }, s.built ? '建て直す' : '建築を依頼'),
          h('button', { class: 'danger', onclick: async () => { if (confirm('この換金所の登録を消しますか?(建物は残ります)') && await call(() => api('DELETE', 'exchange/shop/' + s.id), '消しました')) go('exchange'); } }, '登録を消す'))))),
    h('div', { class: 'row' }, tfield('名前', name), tfield('ディメンション', dim), tfield('X', x), tfield('Y', y), tfield('Z', z), tfield('向き(0〜3)', rot)),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => {
      if (await call(() => api('POST', 'exchange/shop', { name: name.value, dim: dim.value, x: +x.value, y: +y.value, z: +z.value, rot: +rot.value, build: true }), '登録して建築を依頼しました')) go('exchange'); } }, '登録して建築を依頼'))));
  return wrap;
}

// ---------------------------------------------------------------- バックアップ(世代ローテーション)
function bkSize(b) { return b >= 1073741824 ? (b / 1073741824).toFixed(2) + ' GB' : b >= 1048576 ? (b / 1048576).toFixed(1) + ' MB' : Math.max(1, Math.round(b / 1024)) + ' KB'; }
function bkTime(ms) { const d = new Date(ms); const p = n => String(n).padStart(2, '0'); return `${d.getFullYear()}/${p(d.getMonth() + 1)}/${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`; }
const BK_REASON = { auto: '自動', manual: '手動', prerestore: '復元の直前' };
async function renderBackup() {
  const wrap = h('div', {});
  let d;
  try { d = await api('GET', 'backup'); } catch (e) { return h('div', { class: 'card' }, h('h2', {}, 'バックアップ'), h('p', { class: 'hint' }, 'バックアップは有効になっていません。')); }
  const ts = await api('GET', 'trade-settings');
  const mine = ts.items.filter(it => it.group === 'バックアップ');
  const inputs = {};
  wrap.append(h('div', { class: 'card' }, h('h2', {}, 'バックアップ'),
    h('p', { class: 'hint' }, `決めた間隔ごとに、ゲームのデータ${d.hasWorld ? 'とMinecraftのワールド' : ''}をzipで保存し、古いものから消します(ログのローテーションと同じ)。復元は「次の起動のとき」に行われます。復元の直前の状態も自動で保存されるので、戻しすぎても元に戻せます。`),
    h('div', { class: 'row' }, ...mine.map(it => { const i = tnum(it.value, it.min, it.max, 1); i.dataset.cur = it.value; inputs[it.key] = i; return tfield(it.label, i, `${it.note ? it.note + ' ・ ' : ''}初期値 ${it.def}`); })),
    h('div', { class: 'bar' },
      h('button', { class: 'primary', onclick: async () => {
        const values = {}; for (const [k, i] of Object.entries(inputs)) if (i.value !== '' && +i.value !== +i.dataset.cur) values[k] = +i.value;
        if (!Object.keys(values).length) { toast('変更はありません'); return; }
        const r = await call(() => api('PUT', 'trade-settings', { values }), null); if (r) { toast('設定を保存しました'); go('backup'); } } }, '設定を保存'),
      h('button', { disabled: d.busy, onclick: async () => { const r = await call(() => api('POST', 'backup/now', {}), null); if (r) { toast('保存しました: ' + r.item.name); go('backup'); } } }, d.busy ? '保存中…' : 'いますぐ保存'),
      h('button', { onclick: () => go('backup') }, '更新')),
    h('p', { class: 'hint' }, `保存場所: ${d.backupDir} ・ ${d.items.length}件 ・ 合計 ${bkSize(d.totalBytes)} ・ ` +
      (d.enabled ? `次の自動保存: ${bkTime(d.nextMs)}` : '自動保存は止めています') + (d.lastError ? ` ・ 直近のエラー: ${d.lastError}` : ''))));
  if (d.pending) {
    wrap.append(h('div', { class: 'card', style: 'border-color:#d9a400' }, h('b', {}, '復元の予約があります: '), d.pending,
      h('div', { class: 'hint' }, '次にサーバーを起動するとき(自動で再起動する環境なら、停止した直後)に、このバックアップへ戻ります。'),
      h('div', { class: 'bar' }, h('button', { onclick: async () => { if (await call(() => api('POST', 'backup/cancel', {}), '予約を取り消しました')) go('backup'); } }, '予約を取り消す'))));
  }
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, `保存されているバックアップ(${d.items.length})`),
    d.items.length ? h('table', {}, h('tr', {}, ['日時', '種類', '内容', 'サイズ', '名前', ''].map(x => h('th', {}, x))),
      ...d.items.map(b => h('tr', {}, h('td', {}, bkTime(b.createdMs)), h('td', {}, BK_REASON[b.reason] || b.reason), h('td', {}, b.world ? 'データ+ワールド' : 'データのみ'), h('td', {}, bkSize(b.sizeBytes)), h('td', { class: 'hint' }, b.name),
        h('td', {},
          h('button', { onclick: async () => {
            const msg = `${bkTime(b.createdMs)} の状態に戻します。\n\n・戻すのは次の起動のときです\n・いまの状態は「復元の直前」として自動保存されます\n\n予約しますか?`;
            if (!confirm(msg)) return;
            if (await call(() => api('POST', 'backup/restore', { name: b.name }), '復元を予約しました。次の起動で戻ります')) go('backup'); } }, '復元を予約'),
          d.canRestart ? h('button', { class: 'danger', onclick: async () => {
            if (!confirm(`${bkTime(b.createdMs)} の状態に戻して、サーバーを再起動します。\n(自動で再起動する環境=Dockerなどでのみ使ってください。止まったまま起動しない場合は手動で起動すれば戻ります)\n\nよろしいですか?`)) return;
            await call(() => api('POST', 'backup/restore', { name: b.name, restart: true }), '予約して停止します。少し待ってから開き直してください'); } }, '復元して再起動') : null,
          h('button', { class: 'danger', onclick: async () => { if (confirm('このバックアップを消しますか?') && await call(() => api('POST', 'backup/delete', { name: b.name }), '消しました')) go('backup'); } }, '消す')))))
      : h('p', { class: 'hint' }, 'まだありません。「いますぐ保存」で作れます。')));
  return wrap;
}

// ---------------------------------------------------------------- ダミー馬(クラスごとの穴埋め馬)
const DM_STYLE = { NIGE: '逃げ', SENKO: '先行', SASHI: '差し', OIKOMI: '追込' };
const DM_TEMPER = { FIERCE: '激しい', NORMAL: '普通', CALM: '穏やか' };
let dmCls = 'G1';
async function renderDummies() {
  const wrap = h('div', {});
  const d = await api('GET', 'dummies?cls=' + encodeURIComponent(dmCls));
  const keys = Object.keys(d.classes);
  const cnt = h('input', { type: 'number', value: 10, min: 1, max: 500, style: 'width:80px' });
  wrap.append(h('div', { class: 'card' }, h('h2', {}, 'ダミー馬'),
    h('p', { class: 'hint' }, 'レースで規定の頭数が埋まらないとき、プレイヤーの馬・CPU馬主の馬・指定のCPU馬のあとに、そのレースのクラスのダミー馬から足します。上のクラスほど能力が高く、同じクラスの中では弱い方に作ってあります。馬場・距離が合う馬が選ばれやすく、同じ馬は1レースに1回だけ出ます。' +
      (d.enabled ? '' : ' 【いまは「使わない」設定です(取引の設定→ダミー馬)。その場でCOM馬を作ります】')),
    h('div', { class: 'row' }, ...keys.map(k => { const c = d.classes[k];
      return h('button', { class: k === dmCls ? 'primary' : '', onclick: () => { dmCls = k; go('dummies'); } }, `${c.label} ${c.count}体 ・平均${c.avg}`); })),
    h('p', { class: 'hint' }, (() => { const c = d.classes[dmCls]; return `${c.label}クラスの標準の強さ(COM馬) ${c.base} に対して、ダミー馬は平均 ${c.avg}(最弱 ${c.min} 〜 最強 ${c.max})`; })()),
    h('div', { class: 'bar' }, cnt,
      h('button', { class: 'primary', onclick: async () => { const r = await call(() => api('POST', 'dummies/add', { cls: dmCls, count: +cnt.value }), null); if (r) { toast(r.added + '体を追加しました'); go('dummies'); } } }, 'このクラスに自動で追加'),
      h('button', { class: 'danger', onclick: async () => { if (!confirm(`${d.classes[dmCls].label}クラスのダミー馬を全部消しますか?(消したぶんは自動では補充されません)`)) return; const r = await call(() => api('POST', 'dummies/delete', { cls: dmCls, all: true }), null); if (r) { toast(r.deleted + '体を消しました'); go('dummies'); } } }, 'このクラスを全部消す'),
      h('button', { onclick: async () => { const r = await call(() => api('POST', 'dummies/reseed', {}), null); if (r) { toast('標準のダミー馬を ' + r.added + '体 足しました'); go('dummies'); } } }, '標準のダミー馬を入れ直す(足りないぶんだけ)'))));
  const form = h('div', {});
  wrap.append(form);
  const editor = async id => {
    const e = id ? await api('GET', 'dummies/' + encodeURIComponent(id)) : { cls: dmCls, name: '', style: 'SENKO', temper: 'NORMAL', stats: { speed: 400, stamina: 400, power: 400, wit: 400, flex: 400 }, apt: {}, skills: [] };
    const nm = h('input', { type: 'text', value: e.name, maxlength: 30 });
    const nk = h('input', { type: 'text', value: e.nickname || '', maxlength: 20, placeholder: '(地下のダミー馬は専用の異名)' });
    const st = h('select', {}, ...Object.entries(DM_STYLE).map(([k, v]) => h('option', { value: k, selected: k === e.style }, v)));
    const tp = h('select', {}, ...Object.entries(DM_TEMPER).map(([k, v]) => h('option', { value: k, selected: k === e.temper }, v)));
    const nums = {}; const names = { speed: 'スピード', stamina: 'スタミナ', power: 'パワー', wit: '賢さ', flex: '柔軟' };
    for (const k of Object.keys(names)) nums[k] = tnum(e.stats[k], 1, 1200, 1);
    form.replaceChildren(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, id ? `編集: ${e.name}` : `${d.classes[dmCls].label}クラスのダミー馬を1頭つくる`),
      h('div', { class: 'row' }, tfield('名前', nm), tfield('異名', nk), tfield('脚質', st), tfield('気性', tp), ...Object.keys(names).map(k => tfield(names[k], nums[k]))),
      h('div', { class: 'hint' }, '適性・スキルは、いまの値のまま残ります(新しく作る場合は標準的な値)。'),
      h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => {
        const stats = {}; for (const k of Object.keys(names)) stats[k] = +nums[k].value;
        const horse = Object.assign({}, e, { name: nm.value.trim(), nickname: nk.value.trim(), style: st.value, temper: tp.value, stats, cls: e.cls || dmCls });
        if (!id) delete horse.id;
        const r = await call(() => api('POST', 'dummies/save', { horse }), null); if (r) { toast('保存しました'); go('dummies'); } } }, '保存'),
        h('button', { onclick: () => form.replaceChildren() }, '閉じる'))));
    form.scrollIntoView({ behavior: 'smooth' });
  };
  wrap.append(h('div', { class: 'card' }, h('div', { class: 'bar' }, h('h3', { style: 'margin:0' }, `${d.classes[dmCls].label}クラスのダミー馬(${d.items.length}体)`), h('button', { onclick: () => editor(null) }, '1頭つくる')),
    d.items.length ? h('table', {}, h('tr', {}, ['名前', '異名', '能力平均', 'スピ', 'スタ', 'パワ', '賢さ', '柔軟', '脚質', '気性', 'スキル', ''].map(x => h('th', {}, x))),
      ...d.items.map(m => h('tr', {}, h('td', {}, m.name), h('td', {}, m.nickname || ''), h('td', {}, Math.round(m.total / 5)), h('td', {}, m.stats.speed), h('td', {}, m.stats.stamina), h('td', {}, m.stats.power), h('td', {}, m.stats.wit), h('td', {}, m.stats.flex),
        h('td', {}, DM_STYLE[m.style] || m.style), h('td', {}, DM_TEMPER[m.temper] || m.temper), h('td', {}, m.skills),
        h('td', {}, h('button', { onclick: () => editor(m.id) }, '編集'),
          h('button', { class: 'danger', onclick: async () => { if (await call(() => api('POST', 'dummies/delete', { id: m.id }), '消しました')) go('dummies'); } }, '消す')))))
      : h('p', { class: 'hint' }, 'このクラスのダミー馬がいません。「自動で追加」か「標準のダミー馬を入れ直す」で作れます。このままだと、足りない枠はその場で作るCOM馬になります。')));
  return wrap;
}

// ---- ドキュメント(コマンド・画面・設定の使い方)。内容はサーバーの AdminDocs が返す ----
let docSel = 'overview';
let docQ = '';
function docInline(text) {   // `コード` だけを <code> にする(HTMLは使わない)
  const out = String(text).split('`');
  return out.map((s, i) => i % 2 ? h('code', {}, s) : s);
}
function docBlock(b) {
  if (b.t === 'p') return h('p', {}, ...docInline(b.text));
  if (b.t === 'h') return h('h3', { class: 'doc-h' }, b.text);
  if (b.t === 'note') return h('div', { class: 'doc-note' }, ...docInline(b.text));
  if (b.t === 'list') return h('ul', { class: 'doc-list' }, ...b.items.map(x => h('li', {}, ...docInline(x))));
  if (b.t === 'cmd') return h('div', {},
    b.op ? h('div', { class: 'hint' }, '権限レベル2(OP)が必要') : null,
    h('table', { class: 'doc-cmd' }, ...b.items.map(it => h('tr', {},
      h('td', { class: 'doc-c' }, h('code', {}, it.cmd)), h('td', {}, ...docInline(it.desc))))));
  if (b.t === 'table') return h('table', {},
    h('tr', {}, ...b.head.map(x => h('th', {}, x))),
    ...b.rows.map(r => h('tr', {}, ...r.map(c => h('td', {}, ...docInline(c))))));
  return null;
}

// ---- スポーツ紙の記事とライバル
let paperKind = '';
async function renderPaper() {
  const [rv, pa] = await Promise.all([api('GET', 'rivals?limit=100'), api('GET', 'paper?limit=40' + (paperKind ? '&kind=' + paperKind : ''))]);
  const ago = ms => { const s = Math.max(0, (Date.now() - ms) / 1000); return s < 3600 ? Math.floor(s / 60) + '分前' : s < 86400 ? Math.floor(s / 3600) + '時間前' : Math.floor(s / 86400) + '日前'; };
  const KIND = { preview: '出走前', result: '結果', rival: 'ライバル', sale: 'セリ', market: '売買', news: 'ニュース', pickup: 'ピックアップ' };
  const wrap = h('div', {});
  wrap.append(h('div', { class: 'card' }, h('h2', {}, 'スポーツ紙「ターフスポーツ」とライバル'),
    h('p', { class: 'hint' }, '出走表ができると「出走前」の記事、レースが終わると「結果」の記事、2頭が同じレースで実力も着順も近い対戦を重ねると「ライバル」の記事が自動で載ります(文章は500種類以上のテンプレートから組み立てます)。読む画面は誰でも開けます。'),
    h('p', { class: 'hint' }, `記事 ${pa.count}件 ・ 成立したライバル ${rv.count}組。成立の条件・記事の件数は「取引の設定」の「ライバル・スポーツ紙」で変えられます。`),
    h('p', {}, h('a', { href: '/paper/', target: '_blank', rel: 'noopener', style: 'color:#e8b84a;text-decoration:underline' }, '読む画面を別ウィンドウで開く'))));
  const rl = h('div', { class: 'card' }, h('h2', {}, `成立したライバル(新しい順 ${rv.items.length}組)`));
  if (!rv.items.length) rl.append(h('p', { class: 'hint' }, 'まだ成立していません。同じ2頭が接戦を数回重ねると成立します。'));
  else rl.append(h('table', {}, h('thead', {}, h('tr', {}, ...['関係異名', '馬A', '馬B', '対戦', 'A勝-B勝', '因縁', '最近のレース'].map(t => h('th', {}, t)))),
    h('tbody', {}, ...rv.items.map(r => h('tr', {}, h('td', {}, r.title), h('td', {}, `${r.aName}(${r.aOwner})`), h('td', {}, `${r.bName}(${r.bOwner})`),
      h('td', {}, String(r.meets)), h('td', {}, `${r.aWins}-${r.bWins}`), h('td', {}, '★'.repeat(r.level)), h('td', {}, r.lastRace))))));
  const al = h('div', { class: 'card' }, h('h2', {}, '最近の記事'),
    h('div', { class: 'bar' }, ...[['', 'すべて'], ['preview', '出走前'], ['result', '結果'], ['rival', 'ライバル'], ['sale', 'セリ'], ['market', '売買'], ['news', 'ニュース'], ['pickup', 'ピックアップ']].map(([k, l]) =>
      h('button', { class: k === paperKind ? 'primary' : '', onclick: () => { paperKind = k; go('paper'); } }, l))));
  if (!pa.items.length) al.append(h('p', { class: 'hint' }, 'まだ記事がありません。レースが進むと載ります。'));
  for (const a of pa.items) al.append(h('details', { style: 'margin:6px 0' }, h('summary', {}, `【${KIND[a.kind] || a.kind}】${a.headline}  (${ago(a.ms)})`),
    h('p', { class: 'hint' }, a.lead), ...a.body.map(b => h('p', { style: 'white-space:pre-line;margin:4px 0' }, b))));
  wrap.append(rl, al);
  return wrap;
}
let docMode = 'guide';
async function renderDocs() {
  const d = await api('GET', 'docs');
  const wrap = h('div', { class: 'doc-wrap' });
  const side = h('div', { class: 'doc-side' });
  const body = h('div', { class: 'doc-body' });
  const search = h('input', { type: 'search', placeholder: 'コマンドや言葉で検索(例: ranch, バックアップ)', value: docQ });
  const draw = () => {
    const q = docQ.trim().toLowerCase();
    const hit = s => !q || (s.title + ' ' + s.summary + ' ' + JSON.stringify(s.blocks)).toLowerCase().includes(q);
    const shown = d.sections.filter(hit);
    side.replaceChildren(...d.sections.map(s => h('button', {
      class: (s.id === docSel && !q ? 'on ' : '') + (hit(s) ? '' : 'dim'),
      onclick: () => { docSel = s.id; docQ = ''; search.value = ''; draw(); } }, s.title)));
    const list = q ? shown : d.sections.filter(s => s.id === docSel);
    body.replaceChildren(...(list.length ? list : [h('div', { class: 'card' }, h('p', { class: 'hint' }, '見つかりませんでした。別の言葉で探してください。'))])
      .map(s => s.blocks ? h('div', { class: 'card' }, h('h2', {}, s.title), h('p', { class: 'hint' }, s.summary), ...s.blocks.map(docBlock)) : s));
  };
  search.oninput = () => { docQ = search.value; draw(); };
  draw();
  const text = h('div', {}, h('div', { class: 'card' }, search), h('div', { class: 'doc-cols' }, side, body));
  // 画像つきのガイド(/docs/admin.html)と、コマンド・設定の文章版を切り替える
  const guide = h('div', { class: 'card' },
    h('p', { class: 'hint' }, '各タブの画面の写真と、番号つきの説明です。別のウィンドウで開く場合は「別ウィンドウで開く」を押してください。'),
    h('iframe', { src: '/docs/admin.html', title: '管理ドキュメント(画像つき)', style: 'width:100%;height:calc(100vh - 230px);min-height:560px;border:1px solid var(--line, #2c4a3d);border-radius:10px;background:#f3f6f3' }));
  const bar = h('div', { class: 'bar' });
  const show = () => {
    bar.replaceChildren(
      h('button', { class: docMode === 'guide' ? 'primary' : 'ghost', onclick: () => { docMode = 'guide'; show(); } }, '画像つきガイド'),
      h('button', { class: docMode === 'text' ? 'primary' : 'ghost', onclick: () => { docMode = 'text'; show(); } }, 'コマンド・設定(文章)'),
      h('a', { href: '/docs/admin.html', target: '_blank', rel: 'noopener', style: 'align-self:center;margin-left:8px;color:#e8b84a;text-decoration:underline' }, '別ウィンドウで開く'));
    guide.style.display = docMode === 'guide' ? '' : 'none';
    text.style.display = docMode === 'text' ? '' : 'none';
  };
  show();
  wrap.append(h('div', { class: 'card' }, h('h2', {}, '管理ドキュメント'), bar), guide, text);
  return wrap;
}

// ---------------------------------------------------------------- 全体通知
const BC_KIND = { info: 'お知らせ', event: 'イベント', warn: '注意', maint: 'メンテナンス' };
async function renderBroadcast() {
  const d = await api('GET', 'broadcasts');
  const wrap = h('div', {});
  const kind = h('select', {}, Object.entries(d.kinds).map(([k, l]) => h('option', { value: k }, l)));
  const title = h('input', { placeholder: '(なくてもOK)例: 今夜21時', maxlength: 40 });
  const text = h('textarea', { rows: 3, maxlength: 300, placeholder: '全員に届けるメッセージ(300文字まで)' });
  const hours = tnum(24, 0, 8760, 1);
  const game = h('input', { type: 'checkbox', checked: true });
  wrap.append(h('div', { class: 'card' }, h('h2', {}, '全体通知'),
    h('p', { class: 'hint' }, '書いて送ると、マイページ(画面の上のバナー)と視聴者ページに表示され、「ゲーム中にも出す」にチェックがあれば、いまゲームに入っている人にチャットとタイトルで届きます(あとから入った人にも、期限内なら入った時に届きます)。'),
    h('div', { class: 'row' }, tfield('種類', kind), tfield('タイトル', title), tfield('表示する期間(時間・0=ずっと)', hours, '期間が過ぎると表示から消えます')),
    tfield('本文', text),
    h('label', { style: 'display:flex;gap:8px;align-items:center;margin:8px 0' }, game, 'ゲーム中にも出す(チャット+画面中央のタイトル)'),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => {
      if (!text.value.trim()) { toast('本文を入力してください'); return; }
      if (!confirm('全員に送ります。よろしいですか?\n\n' + text.value.trim())) return;
      const r = await call(() => api('POST', 'broadcasts', { kind: kind.value, title: title.value, text: text.value, hours: +hours.value, game: game.checked }), null);
      if (r) { toast('送りました'); go('broadcast'); } } }, '全員に送る'))));
  const now = d.now;
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, `送った通知(${d.items.length})`),
    d.items.length ? h('table', {}, h('tr', {}, ['日時', '種類', '内容', '期限', 'ゲーム中', ''].map(x => h('th', {}, x))),
      ...d.items.map(b => h('tr', {}, h('td', {}, bkTime(b.ms)), h('td', {}, BC_KIND[b.kind] || b.kind),
        h('td', {}, b.title ? h('b', {}, b.title + ' ') : null, b.text),
        h('td', {}, b.untilMs === 0 ? 'ずっと' : (b.untilMs > now ? bkTime(b.untilMs) + ' まで' : h('span', { class: 'hint' }, '終了'))), h('td', {}, b.game ? '出す' : '出さない'),
        h('td', {}, h('button', { class: 'danger', onclick: async () => { if (confirm('この通知を消しますか?(表示からも消えます)') && await call(() => api('DELETE', 'broadcasts/' + b.id), '消しました')) go('broadcast'); } }, '消す')))))
      : h('p', { class: 'hint' }, 'まだ送っていません。')));
  return wrap;
}

// ---------------------------------------------------------------- 荒らし対策
async function renderGuard() {
  const d = await api('GET', 'guard');
  const ts = await api('GET', 'trade-settings');
  const wrap = h('div', {});
  const now = d.now, until = ms => ms === 0 ? 'ずっと' : bkTime(ms) + ' まで';
  const reload = () => go('guard');
  const act = (path, body, msg) => async () => { if (await call(() => api('POST', 'guard/' + path, body()), msg)) reload(); };

  wrap.append(h('div', { class: 'card' }, h('h2', {}, '荒らし対策'),
    h('p', { class: 'hint' }, 'Webへの大量アクセス・ログイン総当たり、チャットの荒らし、ブロックの連続破壊・放火・TNTを、設定した数字で自動的に止めます。数字は下の「設定」で変えられ、保存するとすぐ反映されます。OP(管理者)のチャット・破壊は対象外です。'),
    h('p', {}, `Web: 止めた回数 ${tn0(d.web.blocked)} ・ BAN ${tn0(d.web.banned)}回 ・ 覚えているIP ${tn0(d.web.tracked)} / チャット: 止めた発言 ${tn0(d.chat.blockedCount)} / 破壊: 上限超え ${tn0(d.grief.violations)}回`),
    h('p', { class: 'hint' }, `ログ出力先(AlmaLinuxのfail2banが読みます): ${d.logFile || '(未設定)'} ・ リバースプロキシの後ろ: ${d.trustProxy ? 'はい(IPはプロキシのヘッダーから取ります)' : 'いいえ'}`),
    h('p', { class: 'hint' }, '回線そのものを埋める大規模なDDoSは、この画面(アプリ)では防げません。サーバー側の防御(docs/ALMALINUX.md: ファイアウォール・fail2ban・nginx・上流の防御)と組み合わせて使ってください。')));

  // ---- 設定(数字)
  const groups = {}; for (const it of ts.items) if (it.group.startsWith('荒らし対策')) (groups[it.group] = groups[it.group] || []).push(it);
  const inputs = {};
  for (const [g, items] of Object.entries(groups))
    wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '設定 ― ' + g.replace('荒らし対策: ', '')),
      h('div', { class: 'row' }, ...items.map(it => { const i = tnum(it.value, it.min, it.max, 1); i.dataset.cur = it.value; inputs[it.key] = i; return tfield(it.label, i, `${it.note ? it.note + ' ・ ' : ''}初期値 ${it.def}`); }))));
  wrap.append(h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => {
    const values = {}; for (const [k, i] of Object.entries(inputs)) if (i.value !== '' && +i.value !== +i.dataset.cur) values[k] = +i.value;
    if (!Object.keys(values).length) { toast('変更はありません'); return; }
    const r = await call(() => api('PUT', 'trade-settings', { values }), null); if (r) { toast(`${r.changed}件を保存しました`); reload(); } } }, '設定を保存')));

  // ---- Web: BAN・許可
  const bkey = h('input', { placeholder: 'IPアドレス 例 203.0.113.5 / 範囲 例 203.0.113.0/24' }), bmin = tnum(60, 0, 525600, 1), breason = h('input', { placeholder: '理由(メモ)' });
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, `BANされているIP(${d.web.bans.length})`),
    d.web.bans.length ? h('table', {}, h('tr', {}, ['IP/範囲', '理由', '種類', '期限', ''].map(x => h('th', {}, x))),
      ...d.web.bans.map(b => h('tr', {}, h('td', {}, h('b', {}, b.key)), h('td', {}, b.reason), h('td', {}, b.auto ? '自動' : '手動'), h('td', {}, until(b.untilMs)),
        h('td', {}, h('button', { onclick: act('unban', () => ({ key: b.key }), '解除しました') }, '解除'))))) : h('p', { class: 'hint' }, 'いまBANされているIPはありません。'),
    h('div', { class: 'row' }, tfield('IP / 範囲', bkey), tfield('期間(分・0=ずっと)', bmin), tfield('理由', breason)),
    h('div', { class: 'bar' }, h('button', { onclick: act('ban', () => ({ key: bkey.value, minutes: +bmin.value, reason: breason.value }), 'BANしました') }, 'このIPをBANする'))));
  const akey = h('input', { placeholder: '許可するIP 例 203.0.113.5(自宅・配信所など)' });
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, `許可リスト(${d.web.allow.length}) ― 回数制限・BANの対象外`),
    h('p', { class: 'hint' }, '管理者の自宅や、配信イベントで大勢が同じ回線から見る会場など。ここに入れたIPは、アクセス回数の制限も自動BANも受けません(手動BANより優先)。'),
    d.web.allow.length ? h('div', { class: 'chips' }, d.web.allow.map(a => h('span', { class: 'chip' }, a + ' ', h('a', { href: '#', onclick: e => { e.preventDefault(); act('disallow', () => ({ key: a }), '外しました')(); } }, '×')))) : null,
    h('div', { class: 'row' }, tfield('IP / 範囲', akey)), h('div', { class: 'bar' }, h('button', { onclick: act('allow', () => ({ key: akey.value }), '許可リストに入れました') }, '許可リストに入れる'))));
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '最近のBAN'),
    d.web.events.length ? h('table', {}, h('tr', {}, ['日時', 'IP', '内容'].map(x => h('th', {}, x))), ...d.web.events.slice(0, 30).map(e => h('tr', {}, h('td', {}, bkTime(e.ms)), h('td', {}, e.ip), h('td', {}, e.what)))) : h('p', { class: 'hint' }, 'まだありません。')));

  // ---- チャット
  const mname = h('input', { placeholder: 'プレイヤー名(Minecraft)' }), mmin = tnum(30, 0, 525600, 1), mreason = h('input', { placeholder: '理由' });
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, `ミュート中のプレイヤー(${d.chat.mutes.length})`),
    d.chat.mutes.length ? h('table', {}, h('tr', {}, ['プレイヤー', '理由', '種類', '期限', ''].map(x => h('th', {}, x))),
      ...d.chat.mutes.map(m => h('tr', {}, h('td', {}, h('b', {}, m.name)), h('td', {}, m.reason), h('td', {}, m.auto ? '自動' : '手動(' + m.by + ')'), h('td', {}, until(m.untilMs)),
        h('td', {}, h('button', { onclick: act('unmute', () => ({ uuid: m.uuid }), '解除しました') }, '解除'))))) : h('p', { class: 'hint' }, 'いまミュート中の人はいません。'),
    h('div', { class: 'row' }, tfield('プレイヤー名', mname), tfield('期間(分・0=ずっと)', mmin), tfield('理由', mreason)),
    h('div', { class: 'bar' }, h('button', { onclick: act('mute', () => ({ name: mname.value, minutes: +mmin.value, reason: mreason.value }), 'ミュートしました') }, 'ミュートする'))));
  const words = h('textarea', { rows: 8, style: 'width:100%' }); words.value = d.chat.words.join('\n');
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, `禁止ワード(${d.chat.words.length})`),
    h('p', { class: 'hint' }, '1行に1つ。大文字小文字・全角半角・空白や記号を変えても見つけます(例: 「discord.gg」は「ＤＩＳＣＯＲＤ．ＧＧ」「d i s c o r d . g g」も止まります)。初期の語は最低限なので、サーバーに合わせて足してください。'),
    words, h('div', { class: 'bar' }, h('button', { onclick: act('words', () => ({ words: words.value.split('\n') }), '保存しました') }, 'ワードを保存'))));
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '最近止めた発言'),
    d.chat.blocked.length ? h('table', {}, h('tr', {}, ['日時', 'プレイヤー', '発言', '理由'].map(x => h('th', {}, x))), ...d.chat.blocked.slice(0, 40).map(b => h('tr', {}, h('td', {}, bkTime(b.ms)), h('td', {}, b.name), h('td', {}, b.text), h('td', {}, b.why)))) : h('p', { class: 'hint' }, 'まだありません。')));

  // ---- 破壊・設置
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '破壊・設置の上限超え'),
    d.grief.locks.length ? h('div', { class: 'bar' }, ...d.grief.locks.map(l => h('button', { onclick: act('unlock', () => ({ uuid: l.uuid }), 'ロックを解除しました') }, `ロック解除 ${l.uuid.slice(0, 8)}(${until(l.untilMs)})`))) : null,
    d.grief.events.length ? h('table', {}, h('tr', {}, ['日時', 'プレイヤー', '種類', '内容', '対応', '累計'].map(x => h('th', {}, x))), ...d.grief.events.slice(0, 40).map(e => h('tr', {}, h('td', {}, bkTime(e.ms)), h('td', {}, e.name), h('td', {}, e.kind), h('td', {}, e.why), h('td', {}, ({ WARN: '警告', CANCEL: '取り消し', LOCK: '一時ロック', KICK: 'キック' })[e.act] || e.act), h('td', {}, e.strikes + '回')))) : h('p', { class: 'hint' }, 'まだありません。'),
    h('p', { class: 'hint' }, '止めるだけで、壊された後の巻き戻しはできません。巻き戻しが必要なら、CoreProtect系のMODを一緒に入れてください。')));

  // ---- キック・BAN(プレイヤー)
  const pname = h('input', { placeholder: 'プレイヤー名(Minecraft)' }), preason = h('input', { placeholder: '理由(本人に表示されます)' });
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, 'プレイヤーのキック・BAN'),
    h('p', { class: 'hint' }, 'ゲームのサーバーにお願いして、1秒ほどで実行します。BANはサーバーのBANリストに入ります(解除は「BANを解除」)。'),
    h('div', { class: 'row' }, tfield('プレイヤー名', pname), tfield('理由', preason)),
    h('div', { class: 'bar' },
      h('button', { onclick: act('kick', () => ({ name: pname.value, reason: preason.value }), 'キックを依頼しました') }, 'キック'),
      h('button', { class: 'danger', onclick: async () => { if (confirm(pname.value + ' をBANします。よろしいですか?') && await call(() => api('POST', 'guard/ban-player', { name: pname.value, reason: preason.value }), 'BANを依頼しました') ) reload(); } }, 'BAN'),
      h('button', { onclick: act('pardon', () => ({ name: pname.value }), 'BAN解除を依頼しました') }, 'BANを解除')),
    h('p', { class: 'hint' }, `依頼 待ち ${d.moderation.pending}件 ・ 実行済み ${d.moderation.processed}件`),
    d.moderation.history.length ? h('table', {}, h('tr', {}, ['日時', '操作', 'プレイヤー', '理由'].map(x => h('th', {}, x))), ...d.moderation.history.slice(0, 10).map(m => h('tr', {}, h('td', {}, bkTime(m.ms)), h('td', {}, ({ kick: 'キック', ban: 'BAN', pardon: 'BAN解除' })[m.type] || m.type), h('td', {}, m.name), h('td', {}, m.reason)))) : null));
  return wrap;
}

// ---------------------------------------------------------------- 勝負師(予想屋)
let tipOpen = null;
async function renderTipsters() {
  const d = await api('GET', 'tipsters');
  const wrap = h('div', {});
  const styleLabels = {}; d.styles.forEach(s => styleLabels[s.name] = `${s.label} — ${s.desc}`);
  wrap.append(h('div', { class: 'card' }, h('h2', {}, '勝負師(予想屋)'),
    h('p', { class: 'hint' }, '競馬場のモーテルにいる予想屋です。プレイヤー・視聴者は、レースごとに料金を払うと、おすすめ馬券(◎○▲△と買い目)を教えてもらえます。「得意な型」で選ぶ馬の好みが変わり、「腕前」が高いほど実力どおりに見抜き、低いほど好みや勘に流されます。「こだわり」が強いほど得意な型に偏ります。騎手の名前は予想に出ません。'),
    h('p', { class: 'hint' }, `いまの状態: ${d.enabled ? '営業中' : 'お休み中'} ・ 料金の倍率 ×${d.feeMult}(「取引の設定」の「勝負師」で変えられます) ・ 窓口の数は「いる人の数」ぶんだけ、モーテルの小部屋に並びます(部屋は最大8室。営業中の人を order の順に割り当てます)`),
    h('div', { class: 'bar' },
      h('button', { onclick: async () => { const r = await call(() => api('POST', 'tipsters/seed', {}), null); if (r) { toast(`標準の勝負師を${r.added}人追加しました`); go('tipsters'); } } }, '標準の勝負師を足す'),
      h('button', { class: 'primary', onclick: () => { tipOpen = '__new'; go('tipsters'); } }, '勝負師を追加'))));
  const items = tipOpen === '__new' ? [{ id: '', name: '', title: '', catchcopy: '', style: 'BALANCED', skill: 50, bias: 60, fee: 50000, enabled: true, color: '#c8a24a', order: d.items.length, stats: {}, __new: true }, ...d.items] : d.items;
  for (const t of items) {
    const f = {
      id: h('input', { value: t.id, placeholder: '半角英数(例: kuroda)', disabled: t.__new ? null : 'disabled' }),
      name: h('input', { value: t.name, placeholder: '名前(16字まで)' }), title: h('input', { value: t.title, placeholder: '肩書き(例: 人気馬一筋の古株)' }),
      catchcopy: h('input', { value: t.catchcopy, placeholder: '決めゼリフ' }),
      style: selectOf(d.styles.map(s => s.name), styleLabels, t.style),
      skill: tnum(t.skill, 0, 100, 1), bias: tnum(t.bias, 0, 100, 1), fee: tnum(t.fee, 0, 1000000000000, 1000), order: tnum(t.order, 0, 99, 1),
      color: h('input', { type: 'color', value: /^#[0-9a-fA-F]{6}$/.test(t.color) ? t.color : '#c8a24a' }),
      enabled: h('input', { type: 'checkbox', checked: t.enabled ? 'checked' : null }),
      underground: h('input', { type: 'checkbox', checked: t.underground ? 'checked' : null }), minRank: tnum(t.minRank || 1, 1, 5, 1),
    };
    const st = t.stats || {};
    const out = h('div', { class: 'hint' });
    const raceSel = h('select', {}, ...(d.races.length ? d.races.map(r => h('option', { value: r.id }, `${r.race}(${r.venue} ${r.state})`)) : [h('option', { value: '' }, '聞けるレースがありません')]));
    wrap.append(h('div', { class: 'card', style: `border-left:6px solid ${t.color}` },
      h('h3', { style: 'margin-top:0' }, t.__new ? '新しい勝負師' : `${t.name}(${t.id})${t.enabled ? '' : ' — お休み中'}`),
      t.__new ? null : h('p', { class: 'hint' }, `これまでに ${st.sold || 0}回 聞かれ、料金の合計 ${tn0(st.revenue || 0)}G ・ 結果が出た予想 ${st.judged || 0}回のうち ◎が1着 ${Math.round((st.winRate || 0) * 100)}% ・ ◎が3着内 ${Math.round((st.top3Rate || 0) * 100)}% ・ 買い目が当たった ${Math.round((st.betRate || 0) * 100)}%`),
      h('div', { class: 'row' }, tfield('ID', f.id), tfield('名前', f.name), tfield('肩書き', f.title), tfield('決めゼリフ', f.catchcopy)),
      h('div', { class: 'row' }, tfield('得意な型(好み)', f.style), tfield('腕前(0〜100)', f.skill, '高いほど実力どおりに見抜く'), tfield('こだわり(0〜100)', f.bias, '高いほど得意な型に偏る'),
        tfield('料金(G・1レース)', f.fee, `いまの請求額は ${tn0(t.feeNow == null ? t.fee : t.feeNow)}G(倍率込み)`), tfield('並び順', f.order), tfield('色', f.color), tfield('営業中', f.enabled)),
      h('div', { class: 'row' }, tfield('地下の勝負師(競馬場の地下の怪しい部屋)', f.underground, 'チェックすると、モーテルではなく地下にいて、裏パスポートがないと雇えません'), tfield('必要な裏パスポートのランク(1〜5)', f.minRank)),
      h('div', { class: 'bar' },
        h('button', { class: 'primary', onclick: async () => {
          const body = { id: f.id.value.trim(), name: f.name.value, title: f.title.value, catchcopy: f.catchcopy.value, style: f.style.value, skill: +f.skill.value, bias: +f.bias.value, fee: +f.fee.value, order: +f.order.value, color: f.color.value, enabled: f.enabled.checked, underground: f.underground.checked, minRank: +f.minRank.value };
          if (await call(() => api('POST', 'tipsters', body), '保存しました')) { tipOpen = null; go('tipsters'); } } }, '保存'),
        t.__new ? h('button', { class: 'ghost', onclick: () => { tipOpen = null; go('tipsters'); } }, 'やめる') : h('button', { class: 'danger', onclick: async () => { if (confirm(`${t.name} を削除しますか?(過去に聞かれた予想の記録は残ります)`) && await call(() => api('DELETE', 'tipsters/' + t.id), '削除しました')) go('tipsters'); } }, '削除'),
        t.__new ? null : raceSel,
        t.__new ? null : h('button', { class: 'ghost', onclick: async () => {
          if (!raceSel.value) { toast('聞けるレースがありません', true); return; }
          const r = await call(() => api('POST', `tipsters/${t.id}/sample`, { inst: raceSel.value }), null);
          if (r) out.textContent = `【${r.race}】${r.comment}  ` + r.picks.map(p => `${p.mark}${p.number}番${p.name}(${p.pop}番人気)`).join(' ') + '  買い目: ' + r.bets.map(b => `${b.label} ${b.picks.join('-')}`).join(' / ');
        } }, '今のレースの予想を試し見(無料)')),
      out));
  }
  return wrap;
}
