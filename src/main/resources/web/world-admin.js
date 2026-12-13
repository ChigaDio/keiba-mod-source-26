'use strict';
// 管理コンソール: 世界イベント(地下の悪魔の侵略・賞金大感謝祭・種付け強化週間・餌とアイテムの大特価)
// 予約・いますぐ開催・中止と、数値の設定。(app.js の h / api / call / toast / go と、trade-admin.js の tn0 / tfield / tnum を使う)

const WE_FMT = ms => { ms = Math.max(0, ms); const m = Math.floor(ms / 60000); return m >= 60 ? `${Math.floor(m / 60)}時間${m % 60}分` : `${m}分`; };
const WE_TIME = t => new Date(t).toLocaleString('ja-JP', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' });
const WE_LOCAL = t => { const d = new Date(t); const p = n => String(n).padStart(2, '0'); return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`; };

async function renderWorld() {
  const d = await api('GET', 'world-events');
  const set = await api('GET', 'trade-settings');
  const wrap = h('div', {});
  const a = d.active;

  // ---- いまの状態
  const now = h('div', { class: 'card' }, h('h2', { style: 'margin-top:0' }, '世界イベント'),
    h('p', { class: 'hint' }, 'いまから1時間〜1時間半(設定で変えられます)開かれる、全員に見えるイベントです。同時に開けるのは1つだけ。プレイヤーのバナー(マイページ・タブレットのトップ)に出て、始まるとニュースが流れます。'));
  if (a) {
    now.append(h('div', { class: 'row', style: `border-left:6px solid ${a.color};padding:8px 12px;background:rgba(0,0,0,.04)` },
      h('div', { style: 'font-size:28px' }, a.icon),
      h('div', { style: 'flex:1' }, h('b', {}, `開催中: ${a.label}`), h('div', { class: 'hint' }, `${WE_TIME(a.start)} 〜 ${WE_TIME(a.end)}(残り${WE_FMT(a.remainingMs)}) / ${({ admin: '管理者が開催', player: `${a.byName || 'プレイヤー'}が闇開催人に頼んで開催`, reserved: '予約どおりに開催', auto: '自動で開催' })[a.mode] || a.mode}`),
        h('ul', { class: 'hint', style: 'margin:4px 0 0 18px' }, ...(a.lines || []).map(x => h('li', {}, x)))),
      h('button', { class: 'danger', onclick: async () => { if (confirm('開催中のイベントを、いますぐ終わらせますか?')) { const r = await call(() => api('POST', 'world-events/stop', {}), null); if (r) { toast(r.message || '終わらせました'); go('world'); } } } }, 'いますぐ終わらせる')));
  } else now.append(h('p', {}, 'いまは開催していません。'));
  wrap.append(now);

  // ---- 即時開催・予約
  const kindSel = () => h('select', {}, ...d.kinds.map(k => h('option', { value: k.kind }, `${k.icon} ${k.label}`)));
  const k1 = kindSel(), dur1 = tnum('', 1, 1440, 1); dur1.placeholder = `空欄なら${d.durMin}〜${d.durMax}分でランダム`;
  const k2 = kindSel(), dur2 = tnum('', 1, 1440, 1); dur2.placeholder = '空欄ならランダム';
  const at = h('input', { type: 'datetime-local', value: WE_LOCAL(Date.now() + 30 * 60000) });
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, 'いますぐ開催'),
    h('div', { class: 'row' }, tfield('種類', k1), tfield('長さ(分)', dur1)),
    h('div', { class: 'bar' }, h('button', { class: 'primary', disabled: !!a, onclick: async () => { const r = await call(() => api('POST', 'world-events/start', { kind: k1.value, durMin: +dur1.value || 0 }), null); if (r) { toast(r.message, !r.ok); go('world'); } } }, a ? '開催中は開けません' : 'いますぐ開催')),
    h('h3', {}, '予約'),
    h('div', { class: 'row' }, tfield('種類', k2), tfield('開始する時刻', at), tfield('長さ(分)', dur2)),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => { const t = new Date(at.value).getTime(); if (!t) { toast('時刻を入れてください', true); return; } const r = await call(() => api('POST', 'world-events/reserve', { kind: k2.value, at: t, durMin: +dur2.value || 0 }), null); if (r) { toast(r.message, !r.ok); go('world'); } } }, '予約する')),
    h('p', { class: 'hint' }, '予約の約10分前に、予告のニュースが流れます。前のイベントが続いていると、終わってから始まります。'),
    d.reserved.length ? h('table', {}, h('tr', {}, ['開始', '種類', '長さ', ''].map(x => h('th', {}, x))),
      ...d.reserved.map(r => h('tr', {}, h('td', {}, WE_TIME(r.at)), h('td', {}, `${r.icon} ${r.label}`), h('td', {}, r.durMin ? r.durMin + '分' : 'ランダム'),
        h('td', {}, h('button', { onclick: async () => { if (await call(() => api('POST', 'world-events/cancel', { id: r.id }), '取り消しました')) go('world'); } }, '取り消す'))))) : h('p', { class: 'hint' }, '予約はありません。')));

  // ---- 種類の説明
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, 'イベントの種類と効果'),
    h('table', {}, h('tr', {}, ['種類', '効果(いまの設定)'].map(x => h('th', {}, x))),
      ...d.kinds.map(k => h('tr', {}, h('td', {}, h('b', {}, `${k.icon} ${k.label}`)), h('td', {}, h('ul', { style: 'margin:0 0 0 16px' }, ...k.lines.map(x => h('li', {}, x))))))),
    h('p', { class: 'hint' }, `開始ニュースの文は、全部で${d.newsVariants}通りです(1種類あたり960通りの組み合わせ)。例: ${d.sample || ''}`),
    h('p', { class: 'hint' }, '地下競馬のイベントに「闇開催人」が加わりました。来ている間だけ、プレイヤーがお金を払って「地下の悪魔の侵略」をいますぐ開けます(1人1日1回・開催中は不可)。起きやすさは「設定」の「地下競馬のイベント」にあります。')));

  // ---- 履歴
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '開催の履歴'),
    d.history.length ? h('table', {}, h('tr', {}, ['種類', '開始', '終了', '開催した人', '侵略馬の数'].map(x => h('th', {}, x))),
      ...d.history.map(x => h('tr', {}, h('td', {}, `${x.icon} ${x.label}`), h('td', {}, WE_TIME(x.start)), h('td', {}, WE_TIME(x.end)),
        h('td', {}, ({ admin: '管理者', player: x.byName || 'プレイヤー', reserved: '予約', auto: '自動' })[x.mode] || x.mode), h('td', {}, x.invaded || '')))) : h('p', { class: 'hint' }, 'まだありません。')));

  // ---- 数値の設定
  const items = set.items.filter(it => it.group === '世界イベント');
  const inputs = {};
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '数値の設定'),
    h('p', { class: 'hint' }, '長さ・自動で開く頻度・賞金の倍率・侵略馬の頭数(最大3頭)・値引き・配合ボーナス・闇開催人の費用などです。保存するとすぐ反映されます。'),
    h('div', { class: 'row' }, ...items.map(it => { const i = tnum(it.value, it.min, it.max, Number.isInteger(it.def) && Number.isInteger(it.min) ? 1 : 0.01); i.dataset.cur = it.value; inputs[it.key] = i; return tfield(it.label, i, it.note); })),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => {
      const values = {}; for (const [k, i] of Object.entries(inputs)) if (i.value !== '' && +i.value !== +i.dataset.cur) values[k] = +i.value;
      const r = await call(() => api('PUT', 'trade-settings', { values }), null); if (r) { toast(`${r.changed}件を保存しました`); go('world'); } } }, '設定を保存'))));
  return wrap;
}
