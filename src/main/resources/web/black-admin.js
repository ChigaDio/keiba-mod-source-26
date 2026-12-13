'use strict';
// 管理コンソール: 闇市(特殊アイテム・強いエサの効果/価格/追加、全体の倍率)
// (app.js の h / api / call / toast / go と、trade-admin.js の tn0 / tfield / tnum を使う)

let blkEdit = null;      // 編集中のアイテム: {id, isNew, row}
let feedEdit = null;     // 編集中のエサ: {id, isNew}
let blkKind = '';
let blkScroll = false;   // 編集を開いたとき、編集欄まで画面を動かす        // 一覧の絞り込み

const BLK_STATE = r => r.custom ? '追加' : r.item.hidden ? '販売停止' : r.changed ? '変更あり' : '標準';
const effectLine = it => (it.lines || []).find(l => l.startsWith('効果')) || (it.lines || [])[0] || '';

// 全体の倍率(値段・効き目・持続・エサ)
function scaleCard(scales, after) {
  const names = { price: 'アイテムの値段', effect: 'アイテムの効き目', duration: 'アイテムの持続', feedMarkup: '強いエサの闇市価格', feedShop: 'ふつうのエサの値段(ショップ)' };
  const hints = {
    price: '闇市のアイテムすべての値段に掛けます(エサも含む)。',
    effect: '能力の増減(%)・調子・疲れ・種付けの上乗せに掛けます。説明文も自動で変わります。',
    duration: '時間(分)と出走回数に掛けます。説明文も自動で変わります。',
    feedMarkup: '非売品の強いエサを、ふつうのエサの値段の何倍で売るか。',
    feedShop: 'マイページ・餌屋で売るふつうのエサの値段に掛けます。'
  };
  const box = h('div', { class: 'card' }, h('h2', { style: 'margin-top:0' }, '全体の倍率'),
    h('p', { class: 'hint' }, '一律で上げ下げするときは、ここを変えます。ボタンは「いまの倍率に掛ける」ものです。'));
  const row = h('div', { class: 'row' });
  for (const k of Object.keys(names)) {
    const s = scales[k]; if (!s) continue;
    const inp = tnum(s.value, s.min, s.max, 0.05);
    const apply = async (body) => { const r = await call(() => api('POST', 'black-items/scale', Object.assign({ key: k }, body)), null); if (r) { toast(r.message || '変えました'); after(); } };
    row.append(h('div', { class: 'blk-scale' }, h('label', {}, names[k] + `(いま ×${+s.value.toFixed(3)})`), inp,
      h('div', { class: 'bar', style: 'margin:6px 0 0;gap:4px;flex-wrap:wrap' },
        h('button', { onclick: () => apply({ value: +inp.value }) }, 'この倍率にする'),
        ...[0.5, 0.8, 1.25, 1.5, 2].map(m => h('button', { class: 'ghost', onclick: () => apply({ mult: m }) }, '×' + m)),
        h('button', { class: 'ghost', onclick: () => apply({ value: s.def }) }, '標準に戻す')),
      h('div', { class: 'hint' }, hints[k])));
  }
  box.append(row);
  return box;
}

// 裏パスポート: 値段などの設定と、付与(自分に・補填)
async function passportCard(after) {
  const pv = await api('GET', 'black-passport');
  const pl = await api('GET', 'players');
  const box = h('div', { class: 'card' }, h('h2', { style: 'margin-top:0' }, '裏パスポート'),
    h('p', { class: 'hint' }, '値段やランクアップの費用を変えられます(単位はG。1億=100,000,000)。保存するとすぐ反映されます。'));
  const row = h('div', { class: 'row' });
  for (const s of pv.settings) {
    const inp = tnum(s.value, s.min, s.max, 1);
    const show = h('span', { class: 'hint' }, s.money ? '= ' + tn0(s.value) + 'G' : '');
    inp.oninput = () => { if (s.money) show.textContent = '= ' + tn0(+inp.value) + 'G'; };
    const save = async v => { const r = await call(() => api('POST', 'black-passport/setting', { key: s.key, value: v }), null); if (r) { toast(r.message || '変えました'); after(); } };
    row.append(h('div', { class: 'blk-scale' }, h('label', {}, s.label), inp, show,
      h('div', { class: 'bar', style: 'margin:6px 0 0;gap:4px;flex-wrap:wrap' },
        h('button', { onclick: () => save(+inp.value) }, '保存'),
        h('button', { class: 'ghost', onclick: () => save(s.def) }, '標準に戻す(' + (s.money ? tn0(s.def) + 'G' : s.def) + ')')),
      s.note ? h('div', { class: 'hint' }, s.note) : null));
  }
  box.append(row);
  // 付与
  const sel = h('select', {}, h('option', { value: '' }, '(プレイヤーを選ぶ)'), ...(pl.items || []).sort((a, b) => (a.name || '').localeCompare(b.name || '')).map(p => h('option', { value: p.uuid }, p.name || p.uuid)));
  const rk = h('select', {}, ...Array.from({ length: pv.maxRank }, (_, i) => h('option', { value: i + 1 }, 'ランク' + (i + 1))));
  box.append(h('h3', {}, '付与(補填・自分用)'),
    h('p', { class: 'hint' }, 'お金も話しかけも要りません。まだ持っていない人は入手済みになり、持っている人(なくした人)にはもう一度渡します。ランクは下がりません。アイテムは、その人がゲームにいるあいだに持ち物へ入ります(いないときは、次に入ったとき)。'),
    h('div', { class: 'bar', style: 'gap:6px;flex-wrap:wrap' }, sel, rk,
      h('button', { class: 'primary', onclick: async () => { if (!sel.value) { toast('プレイヤーを選んでください', true); return; } const r = await call(() => api('POST', 'black-passport/grant', { uuid: sel.value, rank: +rk.value }), null); if (r) toast(r.message || '付与しました'); } }, '付与する')));
  return box;
}

// ------------------------------------------------------------ アイテムの編集
const KIND_FIELDS = {
  COAT: ['coat'], SEX: ['sex'], AGE: ['ageDelta'], BREED: ['conc', 'luckPct', 'uses'], BOOST: ['stat', 'pct', 'minutes', 'races'],
  TUNE: ['mood', 'fatigue', 'health'], SABOTAGE: ['sabType', 'stat', 'pct', 'cond', 'fatigue', 'mood', 'minutes', 'races'], WARD: ['uses', 'minutes']
};
const SAB_FIELDS = { stat: ['stat', 'pct', 'minutes', 'races'], cond: ['cond', 'minutes', 'races'], tired: ['fatigue'], mood: ['mood'] };
const FLD = {
  coat: '毛色', sex: '性別', ageDelta: '年齢の変化(歳。−で若返り)', conc: '受胎率の上乗せ(ポイント)', luckPct: '配合の運の上乗せ(%)', uses: '効く回数',
  stat: '対象の能力', pct: '割合(%)', minutes: '続く時間(分。0=時間では切れない)', races: '続くレース数(0=レース数では切れない)', mood: '調子(段階)', fatigue: '疲れ', health: '健康', cond: 'レースの調子(段階)', sabType: '妨害のしかた'
};
const FLD_HINT = { pct: '標準の効き目(倍率1のとき)の値です。全体の「効き目の倍率」がさらに掛かります。', minutes: '「続く時間」と「続くレース数」の両方を入れると、早く切れる方で終わります。', mood: '調子の段階(強いほど大きく変わります)', fatigue: '0〜100' };

function itemForm(d, row, isNew) {
  const sp = row ? row.spec : null, it = row ? row.item : null;
  const feed = !!(row && row.feed);
  const f = {};   // 入力欄
  const wrap = h('div', { class: 'card blk-edit' });
  const title = isNew ? '新しいアイテム' : `${it.name} の設定`;
  wrap.append(h('div', { class: 'bar', style: 'margin:0 0 8px' }, h('h2', { style: 'margin:0;flex:1' }, title), h('button', { class: 'ghost', onclick: () => { blkEdit = null; go('black'); } }, '閉じる')));
  const top = h('div', { class: 'row' });
  const src = sp || {};
  if (isNew) {
    f.id = h('input', { value: '', placeholder: 'boost_x(半角英小文字・数字・_)' }); top.append(tfield('ID(あとから変えられません)', f.id));
    f.kind = h('select', {}, ...d.kinds.map(k => h('option', { value: k.kind }, k.label)));
    top.append(tfield('種類', f.kind));
  } else top.append(tfield('ID / 種類', h('div', { class: 'hint' }, `${it.id} / ${it.kindLabel}${row.custom ? '(追加)' : feed ? '(強いエサ)' : ''}`)));
  f.name = h('input', { value: it ? it.name : '', maxlength: 40 }); top.append(tfield('名前', f.name));
  f.rank = tnum(it ? it.rank : 1, 1, d.maxRank); top.append(tfield(`ランク(1〜${d.maxRank})`, f.rank, 'このランクのパスポートから買えます'));
  if (!feed) { f.price = tnum(sp ? sp.price : 30000000, 0, 9e12, 1000); top.append(tfield('基準の値段(G)', f.price, '全体の「値段の倍率」を掛ける前の値段です')); }
  f.hidden = h('input', { type: 'checkbox' }); if (it && it.hidden) f.hidden.checked = true;
  top.append(tfield('販売停止', h('label', { class: 'chk' }, f.hidden, ' お店に並べない(持っている人は使える)')));
  wrap.append(top);

  const fields = h('div', { class: 'row blk-fields' });
  const draw = () => {
    fields.replaceChildren();
    if (feed) { fields.append(h('p', { class: 'hint', style: 'grid-column:1/-1' }, 'このアイテムの効果と値段は、下の「エサ」の欄で変えます。ここでは名前・ランク・販売停止を変えられます。')); return; }
    const kind = f.kind ? f.kind.value : it.kind;
    let names = KIND_FIELDS[kind] || [];
    if (kind === 'SABOTAGE') names = (SAB_FIELDS[f.sabType ? f.sabType.value : (src.sabType || 'stat')] || []).concat(['sabType']);
    for (const n of ['sabType'].concat(names.filter(x => x !== 'sabType'))) {
      if (!names.includes(n)) continue;
      if (!f[n]) {
        const cur = n === 'luckPct' ? Math.round((src.luck || 0) * 1000) / 10 : src[n];
        if (n === 'coat') f[n] = h('select', {}, ...d.coats.map(c => h('option', { value: c.id, selected: c.id === (cur || 'chestnut') }, c.label)));
        else if (n === 'sex') f[n] = h('select', {}, ...[['COLT', '牡馬'], ['FILLY', '牝馬'], ['GELDING', 'セン馬']].map(([v, l]) => h('option', { value: v, selected: v === (cur || 'COLT') }, l)));
        else if (n === 'stat') f[n] = h('select', {}, ...d.stats.map(s => h('option', { value: s.id, selected: s.id === (cur == null ? -1 : cur) }, s.label)));
        else if (n === 'sabType') f[n] = h('select', {}, ...[['stat', '能力を下げる'], ['cond', 'レースの調子を下げる'], ['tired', '疲れさせる(すぐ)'], ['mood', '調子を下げる(すぐ)']].map(([v, l]) => h('option', { value: v, selected: v === (cur || 'stat') }, l)));
        else f[n] = tnum(cur == null ? (n === 'uses' ? 1 : 0) : cur, n === 'ageDelta' ? -10 : 0, n === 'ageDelta' ? 10 : 9999, n === 'conc' || n === 'luckPct' || n === 'pct' ? 0.5 : 1);
        f[n].addEventListener('change', () => { if (n === 'sabType') draw(); schedulePreview(); });
        f[n].addEventListener('input', schedulePreview);
      }
      fields.append(tfield(FLD[n] || n, f[n], FLD_HINT[n]));
    }
  };
  if (f.kind) f.kind.addEventListener('change', () => { draw(); schedulePreview(); });
  wrap.append(fields);

  const pv = h('div', { class: 'blk-preview' });
  const body = () => {
    const b = { name: f.name.value.trim(), rank: +f.rank.value, hidden: f.hidden.checked };
    if (isNew) { b.create = true; b.id = f.id.value.trim(); b.kind = f.kind.value; } else b.id = it.id;
    if (f.price) b.price = Math.round(+f.price.value || 0);
    if (!feed) {
      const kind = f.kind ? f.kind.value : it.kind;
      let names = KIND_FIELDS[kind] || [];
      if (kind === 'SABOTAGE') names = (SAB_FIELDS[f.sabType.value] || []).concat(['sabType']);
      for (const n of names) {
        if (!f[n]) continue;
        const v = f[n].value;
        if (n === 'luckPct') b.luck = (+v || 0) / 100; else if (n === 'coat' || n === 'sex' || n === 'sabType') b[n] = v; else b[n] = +v;
      }
    }
    return b;
  };
  let timer = null;
  const preview = async () => {
    if (feed) { pv.replaceChildren(h('div', { class: 'hint' }, (it.lines || []).join(' / '))); return; }
    try {
      const r = await api('POST', 'black-items/preview', body());
      const x = r.item;
      pv.replaceChildren(h('div', { class: 'blk-pv-name' }, `${x.name}`, h('span', { class: 'hint' }, `  ランク${x.rank} ・ 売値 ${tn0(x.price)}G ・ ${x.kindLabel}`)), ...(x.lines || []).map(l => h('div', { class: 'blk-pv-line' }, l)));
    } catch (e) { pv.replaceChildren(h('div', { class: 'err' }, e.message)); }
  };
  const schedulePreview = () => { clearTimeout(timer); timer = setTimeout(preview, 250); };
  for (const n of ['name', 'rank', 'price', 'hidden']) if (f[n]) f[n].addEventListener('input', schedulePreview);
  draw();
  wrap.append(h('h3', {}, '効果の説明(ゲーム内・マイページに出る文章。数値から自動で作られます)'), pv);
  preview();
  wrap.append(h('div', { class: 'bar' },
    h('button', { class: 'primary', onclick: async () => { const r = await call(() => api('POST', 'black-items', body()), null); if (r) { toast(r.message || '保存しました'); blkEdit = null; go('black'); } } }, isNew ? '追加する' : '保存'),
    isNew ? null : row.custom ? h('button', { class: 'danger', onclick: async () => { if (confirm(`「${it.name}」を削除しますか?持っている人のアイテムは使えなくなります。やめるだけなら「販売停止」が安全です。`)) { const r = await call(() => api('DELETE', 'black-items/' + encodeURIComponent(it.id)), null); if (r) { toast(r.message); blkEdit = null; go('black'); } } } }, '削除')
      : (row.changed ? h('button', { class: 'danger', onclick: async () => { if (confirm('標準の値に戻しますか?')) { const r = await call(() => api('DELETE', 'black-items/' + encodeURIComponent(it.id)), null); if (r) { toast(r.message); blkEdit = null; go('black'); } } } }, '標準に戻す') : null)));
  return wrap;
}

// ------------------------------------------------------------ エサの編集
function feedForm(fd, feed, isNew) {
  const f = {};
  const wrap = h('div', { class: 'card blk-edit' });
  wrap.append(h('div', { class: 'bar', style: 'margin:0 0 8px' }, h('h2', { style: 'margin:0;flex:1' }, isNew ? '新しいエサ' : `${feed.label} の設定`), h('button', { class: 'ghost', onclick: () => { feedEdit = null; go('black'); } }, '閉じる')));
  const r = h('div', { class: 'row' });
  const s = feed || { id: '', label: '', fatigue: 10, health: 1, mood: 0, fullness: 10, buffKind: -1, buffMul: 1, buffMin: 0, price: 30 * 3000, premiumSetting: -1 };
  if (isNew) { f.id = h('input', { value: '', placeholder: 'minecraft:cookie' }); r.append(tfield('マイクラのアイテム名(ID)', f.id, '馬に持たせるアイテムです。あとから変えられません')); }
  else r.append(tfield('ID', h('div', { class: 'hint' }, s.id)));
  f.label = h('input', { value: s.label, maxlength: 30 }); r.append(tfield('名前', f.label));
  f.fatigue = tnum(s.fatigue, 0, 100); r.append(tfield('疲れを減らす', f.fatigue));
  f.health = tnum(s.health, 0, 100); r.append(tfield('健康を増やす', f.health));
  f.mood = tnum(s.mood, 0, 2); r.append(tfield('調子を上げる(段階)', f.mood));
  f.fullness = tnum(s.fullness, 0, 100); r.append(tfield('満腹になる量', f.fullness));
  f.buffKind = h('select', {}, ...fd.stats.map(x => h('option', { value: x.id, selected: x.id === s.buffKind }, x.label)));
  r.append(tfield('訓練を強める能力', f.buffKind, '「なし」だと訓練の強化は付きません'));
  f.buffMul = tnum(s.buffMul, 1, 3, 0.05); r.append(tfield('訓練の効果(倍率)', f.buffMul, '例: 1.3 = 訓練の効果が30%増し'));
  f.buffMin = tnum(s.buffMin, 0, 240); r.append(tfield('訓練強化が続く時間(分)', f.buffMin));
  f.price = tnum(s.price, 0, 9e12, 1000); r.append(tfield('基準の値段(G)', f.price, 'ショップの値段。闇市では「強いエサの闇市価格」と全体の倍率が掛かります'));
  f.premium = h('select', {}, ...[[-1, '自動(効果の倍率が目安以上なら非売品)'], [1, '非売品にする(闇市だけで売る)'], [0, 'ふつうに売る']].map(([v, l]) => h('option', { value: v, selected: v === s.premiumSetting }, l)));
  r.append(tfield('売り方', f.premium));
  wrap.append(r);
  const body = () => {
    const b = { id: isNew ? f.id.value.trim() : s.id, label: f.label.value.trim(), fatigue: +f.fatigue.value, health: +f.health.value, mood: +f.mood.value, fullness: +f.fullness.value,
      buffKind: +f.buffKind.value, buffMul: +f.buffMul.value, buffMin: +f.buffMin.value, price: Math.round(+f.price.value || 0), premium: +f.premium.value };
    if (isNew) b.create = true;
    return b;
  };
  wrap.append(h('div', { class: 'bar' },
    h('button', { class: 'primary', onclick: async () => { const x = await call(() => api('POST', 'black-feeds', body()), null); if (x) { toast(x.message || '保存しました'); feedEdit = null; go('black'); } } }, isNew ? '追加する' : '保存'),
    !isNew && (feed.changed || !feed.builtin) ? h('button', { class: 'danger', onclick: async () => { if (confirm(feed.builtin ? '標準の効果に戻しますか?' : 'このエサを削除しますか?')) { const x = await call(() => api('DELETE', 'black-feeds/' + encodeURIComponent(s.id)), null); if (x) { toast(x.message); feedEdit = null; go('black'); } } } }, feed.builtin ? '標準に戻す' : '削除') : null));
  return wrap;
}

// ------------------------------------------------------------ 画面
async function renderBlack() {
  const d = await api('GET', 'black-items');
  const fd = await api('GET', 'black-feeds');
  const wrap = h('div', {});
  wrap.append(h('div', { class: 'card' }, h('h2', { style: 'margin-top:0' }, '闇市(裏パスポート・特殊アイテム・強いエサ)'),
    h('p', { class: 'hint' }, 'ここで、アイテムの効果・値段・ランクを変えたり、新しいアイテムやエサを足したりできます。保存するとすぐ反映され、マイページ・タブレット・地下のお店の説明文も新しい数値に自動で変わります。パスポートの値段・ランクアップの費用・話しかける回数と、パスポートの付与(補填)は、下の「裏パスポート」の欄でできます(「取引の設定」の「闇市」でも変えられます)。'),
    h('p', { class: 'hint' }, '※ 追加したアイテムは、ゲーム内では種類ごとの共通の絵で表示されます(マイページには色つきのアイコンが出ます)。標準のアイテムの絵は自動で作られています。')));
  wrap.append(await passportCard(() => go('black')));
  wrap.append(scaleCard(d.scales, () => go('black')));

  // ---- アイテム一覧
  const kindOpts = [['', 'すべて']].concat(d.kinds.map(k => [k.kind, k.label])).concat([['FEED', '強いエサ']]);
  const rows = d.items.filter(r => !blkKind || r.item.kind === blkKind);
  const list = h('div', { class: 'card' }, h('div', { class: 'bar', style: 'margin:0 0 8px' }, h('h2', { style: 'margin:0;flex:1' }, `アイテム(${rows.length})`),
    h('select', { onchange: e => { blkKind = e.target.value; go('black'); } }, ...kindOpts.map(([v, l]) => h('option', { value: v, selected: v === blkKind }, l))),
    h('button', { class: 'primary', onclick: () => { blkEdit = { isNew: true }; feedEdit = null; blkScroll = true; go('black'); } }, '新しいアイテム')));
  list.append(h('table', {}, h('tr', {}, ['ランク', '名前', '種類', '効果', '基準の値段', '売値', '状態', ''].map(x => h('th', {}, x))),
    ...rows.map(r => h('tr', { class: r.item.hidden ? 'dim' : '' },
      h('td', {}, r.item.rank), h('td', {}, r.item.name), h('td', {}, r.item.kindLabel), h('td', {}, effectLine(r.item).replace(/^効果: /, '')),
      h('td', {}, r.spec ? tn0(r.spec.price) + 'G' : '(エサの欄)'), h('td', {}, tn0(r.item.price) + 'G'), h('td', {}, BLK_STATE(r)),
      h('td', {}, h('button', { onclick: () => { blkEdit = { id: r.item.id }; feedEdit = null; blkScroll = true; go('black'); } }, '編集'))))));
  if (blkEdit) {
    const row = blkEdit.isNew ? null : d.items.find(r => r.item.id === blkEdit.id);
    if (blkEdit.isNew || row) wrap.append(itemForm(d, row, !!blkEdit.isNew));
  }
  wrap.append(list);

  // ---- エサ
  if (feedEdit) {
    const feed = feedEdit.isNew ? null : fd.items.find(x => x.id === feedEdit.id);
    if (feedEdit.isNew || feed) wrap.append(feedForm(fd, feed, !!feedEdit.isNew));
  }
  const fcard = h('div', { class: 'card' }, h('div', { class: 'bar', style: 'margin:0 0 8px' }, h('h2', { style: 'margin:0;flex:1' }, `エサ(${fd.items.length})`),
    h('button', { class: 'primary', onclick: () => { feedEdit = { isNew: true }; blkEdit = null; blkScroll = true; go('black'); } }, '新しいエサ')),
    h('p', { class: 'hint' }, '「非売品」のエサは、マイページ・餌屋には出ず、地下のお店(闇市)だけで売られます。効果の倍率が目安(取引の設定「非売品にする強いエサの目安」)以上のエサが自動で非売品になります。この表で、エサごとに売り方を決めることもできます。'));
  fcard.append(h('table', {}, h('tr', {}, ['名前', 'ID', '効果', '基準の値段', '売り方', '状態', ''].map(x => h('th', {}, x))),
    ...fd.items.map(x => h('tr', {}, h('td', {}, x.label), h('td', { class: 'hint' }, x.id), h('td', {}, x.text), h('td', {}, tn0(x.price) + 'G'),
      h('td', {}, x.premium ? '非売品(闇市)' : 'ショップ'), h('td', {}, x.builtin ? (x.changed ? '変更あり' : '標準') : '追加'),
      h('td', {}, h('button', { onclick: () => { feedEdit = { id: x.id }; blkEdit = null; blkScroll = true; go('black'); } }, '編集'))))));
  wrap.append(fcard);
  if (blkScroll) { blkScroll = false; setTimeout(() => { const e = document.querySelector('.blk-edit'); if (e) e.scrollIntoView({ block: 'start' }); }, 60); }
  return wrap;
}
