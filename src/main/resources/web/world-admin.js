'use strict';
// 管理コンソール: 世界イベント(地下の悪魔の侵略・賞金大感謝祭・種付け強化週間・餌とアイテムの大特価)
// 予約・いますぐ開催・中止と、数値の設定。(app.js の h / api / call / toast / go と、trade-admin.js の tn0 / tfield / tnum を使う)

const WE_FMT = ms => { ms = Math.max(0, ms); const m = Math.floor(ms / 60000); return m >= 60 ? `${Math.floor(m / 60)}時間${m % 60}分` : `${m}分`; };
const WE_TIME = t => new Date(t).toLocaleString('ja-JP', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' });
const WE_LOCAL = t => { const d = new Date(t); const p = n => String(n).padStart(2, '0'); return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`; };

let gangOpenOrg = null;
// 組織の中身: 組員・手下ごとの能力/スキル/状態/賭けの成績・組織の賭け履歴
function gangDetailCard(d) {
  const G0 = n => Number(n || 0).toLocaleString('ja-JP');
  const sg = v => (v > 0 ? '+' : '') + G0(v);
  const col = v => 'color:' + (v > 0 ? '#3fcf8e' : v < 0 ? '#e5484d' : 'inherit');
  const bt = d.betTotals || {};
  const betRow = b => h('tr', {}, h('td', {}, kdt(b.ms)), h('td', {}, b.npcName), h('td', {}, `${b.race || ''} ${b.venue || ''}`), h('td', {}, `${b.type} ${b.picks}`), h('td', {}, G0(b.stake)), h('td', {}, b.done ? G0(b.payout) : '結果待ち'), h('td', {}, b.done ? G0(b.share) : '-'), h('td', { style: b.done ? col(b.share - b.stake) : '' }, b.done ? sg(b.share - b.stake) : '-'));
  return h('div', { class: 'card' }, h('div', { class: 'bar', style: 'margin:0 0 8px' }, h('h3', { style: 'margin:0;flex:1' }, `組織「${d.name}」の中身`), h('button', { class: 'ghost', onclick: () => { gangOpenOrg = null; go(TAB); } }, '閉じる')),
    h('p', { class: 'hint' }, `ボス ${d.boss} / 資金 ${G0(d.treasury)} / 評判 ${G0(d.rep)}`),
    h('h4', {}, `組員(${(d.members || []).length}人)`),
    h('table', {}, h('tr', {}, ['名前', '役職', '参加', '最後に見た', '賭けの報告'].map(x => h('th', {}, x))), ...(d.members || []).map(m => h('tr', {}, h('td', {}, m.name), h('td', {}, m.role), h('td', {}, kdt(m.joinMs)), h('td', {}, m.seenMs ? kdt(m.seenMs) : '-'), h('td', {}, m.betChat ? 'オン' : 'オフ')))),
    h('h4', {}, `手下(NPC ${(d.npcs || []).length}人)`),
    (d.npcs || []).length ? h('div', {}, ...(d.npcs || []).map(n => { const s = n.betStats || {}; return h('details', { style: 'margin:6px 0' },
      h('summary', {}, h('b', {}, n.name), ` Lv${n.lv} ・ ${n.rankName || ''} ・ 仕事:${n.task} ・ 賭け ${s.count || 0}件(当たり ${s.hit || 0}) 収支 `, h('span', { style: col(s.net || 0) }, sg(s.net || 0))),
      h('p', {}, (d.abil || []).map((a, i) => `${a} ${(n.ab || [])[i] ?? '-'}`).join(' / '), ` ・ 信頼 ${n.trust} ・ 勘 ${n.sense}% ・ 日給 ${G0(n.wage)} ・ 未払い ${n.unpaid} ・ 賭け ${n.bets}回 勝ち ${n.wins} ・ 襲撃 ${n.raids} ・ 用事 ${n.errands}`),
      h('p', {}, h('b', {}, 'スキル: '), (n.skills || []).length ? n.skills.map(k => `${k.cat}/${k.name} Lv${k.lv}`).join(', ') : 'まだ覚えていません', `(枠 ${(n.skills || []).length}/${n.slots})`),
      h('p', {}, h('b', {}, '賭けの成績: '), `賭けた額 ${G0(s.stake || 0)} ・ 払戻 ${G0(s.payout || 0)} ・ 組織の取り分 ${G0(s.share || 0)} ・ 結果待ち ${s.pending || 0}件`),
      (n.betLog || []).length ? h('table', {}, h('tr', {}, ['時刻', '', 'レース', '券', '賭け', '払戻', '取り分', '収支'].map(x => h('th', {}, x))), ...n.betLog.map(betRow)) : null); })) : h('p', { class: 'hint' }, '手下はいません。'),
    h('h4', {}, '組織の賭け履歴(新しい順・最大100件)'),
    h('p', { class: 'hint' }, `終わった賭け ${bt.count || 0}件 / 賭けた額 ${G0(bt.stake || 0)} / 払戻 ${G0(bt.payout || 0)} / 取り分 ${G0(bt.share || 0)} / 収支 ${sg(bt.net || 0)}`),
    (d.bets || []).length ? h('table', {}, h('tr', {}, ['時刻', '手下', 'レース', '券', '賭け', '払戻', '取り分', '収支'].map(x => h('th', {}, x))), ...d.bets.map(betRow)) : h('p', { class: 'hint' }, 'まだ賭けていません。'));
}
async function renderWorld(want) {
  want = want || 'events'; const TAB = want === 'events' ? 'world' : want;
  const sec = {}; let cur = 'events'; const put = (...c) => { (sec[cur] = sec[cur] || []).push(...c); };
  const d = await api('GET', 'world-events');
  const set = await api('GET', 'trade-settings');
  const a = d.active;

  cur = 'events';
  // ---- いまの状態
  const now = h('div', { class: 'card' }, h('h2', { style: 'margin-top:0' }, '世界イベント'),
    h('p', { class: 'hint' }, 'いまから1時間〜1時間半(設定で変えられます)開かれる、全員に見えるイベントです。同時に開けるのは1つだけ。プレイヤーのバナー(マイページ・タブレットのトップ)に出て、始まるとニュースが流れます。'));
  if (a) {
    now.append(h('div', { class: 'row', style: `border-left:6px solid ${a.color};padding:8px 12px;background:rgba(0,0,0,.04)` },
      h('div', { style: 'font-size:28px' }, a.icon),
      h('div', { style: 'flex:1' }, h('b', {}, `開催中: ${a.label}`), h('div', { class: 'hint' }, `${WE_TIME(a.start)} 〜 ${WE_TIME(a.end)}(残り${WE_FMT(a.remainingMs)}) / ${({ admin: '管理者が開催', player: `${a.byName || 'プレイヤー'}が闇開催人に頼んで開催`, reserved: '予約どおりに開催', auto: '自動で開催' })[a.mode] || a.mode}`),
        h('ul', { class: 'hint', style: 'margin:4px 0 0 18px' }, ...(a.lines || []).map(x => h('li', {}, x)))),
      h('button', { class: 'danger', onclick: async () => { if (confirm('開催中のイベントを、いますぐ終わらせますか?')) { const r = await call(() => api('POST', 'world-events/stop', {}), null); if (r) { toast(r.message || '終わらせました'); go(TAB); } } } }, 'いますぐ終わらせる')));
  } else now.append(h('p', {}, 'いまは開催していません。'));
  put(now);

  // ---- 即時開催・予約
  const kindSel = () => h('select', {}, ...d.kinds.map(k => h('option', { value: k.kind }, `${k.icon} ${k.label}`)));
  const k1 = kindSel(), dur1 = tnum('', 1, 1440, 1); dur1.placeholder = `空欄なら${d.durMin}〜${d.durMax}分でランダム`;
  const k2 = kindSel(), dur2 = tnum('', 1, 1440, 1); dur2.placeholder = '空欄ならランダム';
  const at = h('input', { type: 'datetime-local', value: WE_LOCAL(Date.now() + 30 * 60000) });
  put(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, 'いますぐ開催'),
    h('div', { class: 'row' }, tfield('種類', k1), tfield('長さ(分)', dur1)),
    h('div', { class: 'bar' }, h('button', { class: 'primary', disabled: !!a, onclick: async () => { const r = await call(() => api('POST', 'world-events/start', { kind: k1.value, durMin: +dur1.value || 0 }), null); if (r) { toast(r.message, !r.ok); go(TAB); } } }, a ? '開催中は開けません' : 'いますぐ開催')),
    h('h3', {}, '予約'),
    h('div', { class: 'row' }, tfield('種類', k2), tfield('開始する時刻', at), tfield('長さ(分)', dur2)),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => { const t = new Date(at.value).getTime(); if (!t) { toast('時刻を入れてください', true); return; } const r = await call(() => api('POST', 'world-events/reserve', { kind: k2.value, at: t, durMin: +dur2.value || 0 }), null); if (r) { toast(r.message, !r.ok); go(TAB); } } }, '予約する')),
    h('p', { class: 'hint' }, '予約の約10分前に、予告のニュースが流れます。前のイベントが続いていると、終わってから始まります。'),
    d.reserved.length ? h('table', {}, h('tr', {}, ['開始', '種類', '長さ', ''].map(x => h('th', {}, x))),
      ...d.reserved.map(r => h('tr', {}, h('td', {}, WE_TIME(r.at)), h('td', {}, `${r.icon} ${r.label}`), h('td', {}, r.durMin ? r.durMin + '分' : 'ランダム'),
        h('td', {}, h('button', { onclick: async () => { if (await call(() => api('POST', 'world-events/cancel', { id: r.id }), '取り消しました')) go(TAB); } }, '取り消す'))))) : h('p', { class: 'hint' }, '予約はありません。')));

  // ---- 種類の説明
  put(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, 'イベントの種類と効果'),
    h('table', {}, h('tr', {}, ['種類', '効果(いまの設定)'].map(x => h('th', {}, x))),
      ...d.kinds.map(k => h('tr', {}, h('td', {}, h('b', {}, `${k.icon} ${k.label}`)), h('td', {}, h('ul', { style: 'margin:0 0 0 16px' }, ...k.lines.map(x => h('li', {}, x))))))),
    h('p', { class: 'hint' }, `開始ニュースの文は、全部で${d.newsVariants}通りです(1種類あたり960通りの組み合わせ)。例: ${d.sample || ''}`),
    h('p', { class: 'hint' }, '地下競馬のイベントに「闇開催人」が加わりました。来ている間だけ、プレイヤーがお金を払って「地下の悪魔の侵略」をいますぐ開けます(1人1日1回・開催中は不可)。起きやすさは「設定」の「地下競馬のイベント」にあります。')));

  // ---- 履歴
  put(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '開催の履歴'),
    d.history.length ? h('table', {}, h('tr', {}, ['種類', '開始', '終了', '開催した人', '侵略馬の数'].map(x => h('th', {}, x))),
      ...d.history.map(x => h('tr', {}, h('td', {}, `${x.icon} ${x.label}`), h('td', {}, WE_TIME(x.start)), h('td', {}, WE_TIME(x.end)),
        h('td', {}, ({ admin: '管理者', player: x.byName || 'プレイヤー', reserved: '予約', auto: '自動' })[x.mode] || x.mode), h('td', {}, x.invaded || '')))) : h('p', { class: 'hint' }, 'まだありません。')));

  cur = 'jobs';
  // ---- ジョブフェス(ジョブごとのミニイベント)
  const jf = await api('GET', 'job-fair');
  const jfBtn = (kind, path, label, cls) => h('button', { class: cls || '', onclick: async () => { const r = await call(() => api('POST', 'job-fair/' + path, { kind }), null); if (r) { toast(r.message, !r.ok); go(TAB); } } }, label);
  put(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, 'ジョブフェス(ジョブごとのミニイベント)'),
    h('p', { class: 'hint' }, `ジョブごとに ${jf.everyMin}分おき(営業時間だけで数えます)に自動で開き、${jf.durMin}分続きます。期間中は経験値ボーナスと専用の効果が効き、活動がポイントになって、終わると上位3人が表彰されます。数値は「ジョブ」の設定で変えられます。`),
    h('div', { class: 'row' }, ...jf.active.map(f => h('div', { class: 'card', style: 'min-width:240px' }, h('b', {}, `${f.icon} ${f.label}`), h('div', { class: 'hint' }, `${f.jobLabel} ・ 残り${f.leftMin}分 ・ 参加${f.players}人`),
      h('div', {}, ...f.top.map(t => h('div', { class: 'hint' }, `${t.rank}位 ${t.name} ${t.pts}pt`))), jfBtn(f.kind, 'stop', 'いま締める', 'danger'))),
      ...jf.next.map(f => h('div', { class: 'card', style: 'min-width:240px' }, h('b', {}, `${f.icon} ${f.label}`), h('div', { class: 'hint' }, `${f.jobLabel} ・ 次は約${f.inMin < 0 ? '?' : f.inMin}分後`), jfBtn(f.kind, 'start', 'いますぐ開く', 'primary'))))));

  cur = 'wild';
  // ---- 野生馬の出現地点(馬探屋)
  const wd = await api('GET', 'wild-points');
  const wInputs = {};
  const wset = (wd.settings || []).map(it => { const i = tnum(it.value, it.min, it.max, Number.isInteger(it.def) && Number.isInteger(it.min) ? 1 : 0.01); i.dataset.cur = it.value; wInputs[it.key] = i; return tfield(it.label, i, it.note); });
  const wAct = (path, body, okMsg) => async () => { const r = await call(() => api('POST', 'wild-points/' + path, body), null); if (r) { toast(r.message || okMsg || 'OK', r.ok === false); go(TAB); } };
  const wRate = (label, names, rates) => h('div', { class: 'hint' }, `${label}: ` + names.map((n, i) => `${n} ${rates[i] ?? 0}%`).join(' / '));
  put(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '野生馬の出現地点(馬探屋)'),
    h('p', { class: 'hint' }, '馬が出る場所は、ゲーム内の「馬の出現ブロック」を置いて決めます(管理者だけ置けます。/keiba wild block で受け取れます)。ここでは、出ている馬の確認、いますぐ出す・入れ替える、地点ごとの数や時間の上書き、全体の設定ができます。ランクごとの出やすさ・○○系・脚質・毛色の割合は、下の「全体の設定」で変えます。'),
    wd.points.length ? '' : h('p', {}, 'まだ地点がありません。ゲーム内でブロックを置くか、/keiba wild add を使ってください。'),
    ...wd.points.map(p => {
      const nm = h('input', { value: p.name, style: 'width:140px' });
      const ovIn = {};
      const ovRow = (wd.settings || []).filter(it => it.perPoint && ['wild.perPoint', 'wild.rotateMin', 'wild.respawnMin', 'wild.radius'].includes(it.key)).map(it => {
        const i = tnum(p.ov && p.ov[it.key] !== undefined ? p.ov[it.key] : '', it.min, it.max, Number.isInteger(it.def) && Number.isInteger(it.min) ? 1 : 0.01); i.placeholder = `全体: ${it.value}`; ovIn[it.key] = i;
        const cur = () => (i.value === '' ? +it.value : +i.value);
        const bump = d => h('button', { class: 'step', title: (d > 0 ? '+' : '') + d, onclick: wAct('override', { id: p.id, key: it.key, value: Math.max(it.min, Math.min(it.max, Math.round((cur() + d) * 100) / 100)) }, '変えました') }, (d > 0 ? '+' : '') + d);
        return h('div', {}, tfield(it.label, i), h('button', { onclick: wAct('override', { id: p.id, key: it.key, value: i.value === '' ? null : +i.value }, '変えました') }, i.value === '' ? '全体にもどす' : '上書き'),
          h('span', { style: 'margin-left:6px;white-space:nowrap' }, ...[-50, -10, -1, 1, 10, 50].map(bump)));
      });
      return h('div', { class: 'card', style: 'margin:8px 0' },
        h('div', { class: 'row' }, h('b', {}, `${p.name}(${p.id})`), h('span', { class: 'hint' }, `${p.dim} ${p.x}, ${p.y}, ${p.z} ・ いま ${p.now}/${p.count}頭 ・ 補充待ち ${p.waiting} ・ 入れ替わり ${p.rotateMin}分 ・ 半径 ${p.radius}`)),
        h('div', { class: 'row' }, nm, h('button', { onclick: wAct('rename', { id: p.id, name: nm.value }) }, '名前を変える'),
          h('button', { class: 'primary', onclick: wAct('fill', { id: p.id }) }, '足りない馬をいま出す'),
          h('button', { onclick: async () => { if (confirm('この地点の馬をすべて入れ替えますか?')) await wAct('reroll', { id: p.id })(); } }, '全部入れ替える'),
          h('button', { class: 'danger', onclick: async () => { if (confirm('この地点を外しますか?(ブロックは残ります)')) await wAct('remove', { id: p.id })(); } }, '地点を外す')),
        wRate('ランク', wd.rankNames, p.rankRates), wRate('○○系', wd.lineNames, p.lineRates), wRate('脚質', wd.styleNames, p.styleRates), wRate('毛色', wd.coatNames, p.coatRates), wRate('成長タイプ', wd.growthNames || [], p.growthRates || []), wRate('姿', wd.lookNames || [], p.lookRates || []),
        h('div', { class: 'row' }, ...ovRow),
        p.wilds.length ? h('table', {}, h('tr', {}, ['ID', 'ランク', '性別', '○○系', '脚質', '成長', '姿', '毛色', '残り'].map(x => h('th', {}, x))),
          ...p.wilds.map(w => h('tr', {}, h('td', {}, w.id), h('td', {}, w.rank), h('td', {}, w.sex), h('td', {}, w.lineage), h('td', {}, w.style), h('td', {}, w.growth), h('td', {}, w.look), h('td', {}, w.coat), h('td', {}, `${w.leftMin}分`)))) : h('p', { class: 'hint' }, 'いま馬はいません。'));
    }),
    h('p', { class: 'hint' }, `いま野生馬は全部で ${wd.total ?? 0}頭(全地点の上限 ${wd.maxTotal ?? '-'}頭)。1地点の最大数は「1地点の馬の数」、全体の上限は「野生馬の総数の上限」で変えます。`),
    h('h4', {}, '馬探放牧ブロックを置いている人'),
    (wd.paddocks || []).length ? h('table', {}, h('tr', {}, ['持ち主', '場所', '半径', '集めた馬', '状態'].map(x => h('th', {}, x))),
      ...wd.paddocks.map(q => h('tr', {}, h('td', {}, q.name), h('td', {}, `${q.dim} ${q.x}, ${q.y}, ${q.z}`), h('td', {}, q.radius), h('td', {}, `${q.held}頭`), h('td', {}, q.active ? '置いてある' : '壊した(馬はそのまま)')))) : h('p', { class: 'hint' }, 'まだ誰も置いていません。'),
    h('h4', {}, '全体の設定(野生馬)'), h('p', { class: 'hint' }, '地点ごとの上書きがない地点は、ここの値で動きます。ランク・○○系・脚質・毛色の「出やすさ」は、数字が大きいほど出やすくなります(合計が100である必要はありません)。'),
    h('div', { class: 'row' }, ...wset),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => {
      const values = {}; for (const [k, i] of Object.entries(wInputs)) if (i.value !== '' && +i.value !== +i.dataset.cur) values[k] = +i.value;
      const r = await call(() => api('PUT', 'trade-settings', { values }), null); if (r) { toast(`${r.changed}件を保存しました`); go(TAB); } } }, '野生馬の設定を保存'))));

  cur = 'jobs';
  // ---- ジョブ訓練場(騎手・調教師)
  const tc = await api('GET', 'train-sites');
  const tInputs = {};
  const tset = (tc.settings || []).map(it => { const i = tnum(it.value, it.min, it.max, Number.isInteger(it.def) && Number.isInteger(it.min) ? 1 : 0.01); i.dataset.cur = it.value; tInputs[it.key] = i; return tfield(it.label, i, it.note); });
  const tAct = (path, body) => async () => { const r = await call(() => api('POST', 'train-sites/' + path, body), null); if (r) { toast(r.message || 'OK', r.ok === false); go(TAB); } };
  const aName = h('input', { placeholder: '名前(省略可)' }), aDim = h('input', { value: 'minecraft:overworld' });
  const aX = tnum('', -30000000, 30000000, 1), aY = tnum(64, -64, 320, 1), aZ = tnum('', -30000000, 30000000, 1), aRot = tnum(0, 0, 3, 1);
  put(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, 'ジョブ訓練場(騎手・調教師の特訓の建物)'),
    h('p', { class: 'hint' }, '広間に12種類のトレーニング台とミニゲームが並ぶ、大きな建物です。ゲーム内では /keiba traincenter place で、立っている場所の前に建てられます。座標を指定してここから足すこともできます(足もとは整地されます)。'),
    tc.sites.length ? h('table', {}, h('tr', {}, ['ID', '名前', '場所', '状態', ''].map(x => h('th', {}, x))),
      ...tc.sites.map(s => h('tr', {}, h('td', {}, s.id), h('td', {}, s.name), h('td', {}, `${s.dim} ${s.x}, ${s.y}, ${s.z} 向き${s.rot}`), h('td', {}, s.built ? '建築済み' : s.wantBuild ? '建築待ち' : '場所のみ'),
        h('td', {}, h('button', { onclick: tAct('build', { id: s.id }) }, '建て直す'), h('button', { class: 'danger', onclick: async () => { if (confirm('登録から外しますか?(建物は残ります)')) await tAct('remove', { id: s.id })(); } }, '外す'))))) : h('p', { class: 'hint' }, 'まだ訓練場はありません。'),
    h('h4', {}, '座標を指定して建てる'),
    h('div', { class: 'row' }, tfield('名前', aName), tfield('ディメンション', aDim), tfield('X', aX), tfield('Y', aY), tfield('Z', aZ), tfield('向き(0〜3)', aRot)),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: () => { if (aX.value === '' || aZ.value === '') { toast('X と Z を入れてください', true); return; } return tAct('add', { name: aName.value, dim: aDim.value, x: +aX.value, y: +aY.value, z: +aZ.value, rot: +aRot.value })(); } }, '登録して建てる')),
    h('h4', {}, '設定(1日の回数・経験値・報酬など)'),
    h('div', { class: 'row' }, ...tset),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => {
      const values = {}; for (const [k, i] of Object.entries(tInputs)) if (i.value !== '' && +i.value !== +i.dataset.cur) values[k] = +i.value;
      const r = await call(() => api('PUT', 'trade-settings', { values }), null); if (r) { toast(`${r.changed}件を保存しました`); go(TAB); } } }, '訓練場の設定を保存'))));

  cur = 'bank';
  // ---- 銀行(支店・金庫・設定)
  const bk = await api('GET', 'bank');
  const bInputs = {};
  const bset = (bk.settings || []).map(it => { const i = tnum(it.value, it.min, it.max, Number.isInteger(it.def) && Number.isInteger(it.min) ? 1 : 0.01); i.dataset.cur = it.value; bInputs[it.key] = i; return tfield(it.label, i, it.note); });
  const bAct = (path, body) => async () => { const r = await call(() => api('POST', 'bank/' + path, body), null); if (r) { toast(r.message || 'OK', r.ok === false); go(TAB); } };
  const bName = h('input', { placeholder: '名前(省略可)' }), bSize = h('select', {}, h('option', { value: 'S' }, '小さな銀行'), h('option', { value: 'L' }, '大きな銀行'));
  const bDim = h('input', { value: 'minecraft:overworld' }), bX = tnum('', -30000000, 30000000, 1), bY = tnum(64, -64, 320, 1), bZ = tnum('', -30000000, 30000000, 1), bRot = tnum(0, 0, 3, 1);
  const G0 = n => Number(n || 0).toLocaleString('ja-JP');
  put(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '銀行(預金・金庫・融資・金庫破り)'),
    h('p', { class: 'hint' }, `預金の合計 ${G0(bk.deposits)} G(${bk.accounts}口座) ・ 貸出中 ${G0(bk.loans)} G ・ 金庫の合計 ${G0(bk.vaultTotal)} G。金庫には、馬券の売上の一部・手数料・死亡で失ったお金が積まれ、強盗(金庫破り)・利息・融資で出ていきます。預金は金庫とは別の帳簿で、強盗では減りません。建物はゲーム内で建ちます(/keiba bank place small|large でも作れます)。`),
    (bk.branches || []).length ? h('table', {}, h('tr', {}, ['ID', '名前', '大きさ', 'レベル', '場所', '状態', '金庫(上限)', ''].map(x => h('th', {}, x))),
      ...bk.branches.map(b => { const lv = tnum(b.level, 1, 5, 1), vt = tnum(b.vault, 0, 1e15, 1); return h('tr', {}, h('td', {}, b.id), h('td', {}, b.name), h('td', {}, b.size === 'L' ? '大' : '小'), h('td', {}, lv, h('button', { onclick: bAct('level', { id: b.id, level: +lv.value }) }, '変更')),
        h('td', {}, `${b.dim} ${b.x}, ${b.y}, ${b.z} 向き${b.rot}`), h('td', {}, b.built ? '建築済み' : b.wantBuild ? '建築待ち' : '場所のみ'),
        h('td', {}, vt, ` / ${G0(b.cap)}`, h('button', { onclick: bAct('vault', { id: b.id, amount: +vt.value }) }, '金庫を設定')),
        h('td', {}, h('button', { onclick: bAct('build', { id: b.id }) }, '建て直す'), h('button', { class: 'danger', onclick: async () => { if (confirm('登録から外しますか?(建物は残ります)')) await bAct('remove', { id: b.id })(); } }, '外す'))); })) : h('p', { class: 'hint' }, 'まだ銀行がありません。'),
    h('h4', {}, '座標を指定して作る'),
    h('div', { class: 'row' }, tfield('名前', bName), tfield('大きさ', bSize), tfield('ディメンション', bDim), tfield('X', bX), tfield('Y', bY), tfield('Z', bZ), tfield('向き(0〜3)', bRot)),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: bAct('add', { name: bName.value, size: bSize.value, dim: bDim.value, x: +bX.value, y: +bY.value, z: +bZ.value, rot: +bRot.value }) }, '銀行を足す')),
    h('h4', {}, '銀行の設定'), h('div', { class: 'row' }, ...bset),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => {
      const values = {}; for (const [k, i] of Object.entries(bInputs)) if (i.value !== '' && +i.value !== +i.dataset.cur) values[k] = +i.value;
      const r = await call(() => api('PUT', 'trade-settings', { values }), null); if (r) { toast(`${r.changed}件を保存しました`); go(TAB); } } }, '銀行の設定を保存'))));

  cur = 'gang';
  // ---- ギャング(組織・手下・襲撃・賭け)
  const gk = await api('GET', 'gang');
  const gdet = gangOpenOrg ? await api('GET', 'gang/org/' + encodeURIComponent(gangOpenOrg)).catch(e => { toast(e.message, true); gangOpenOrg = null; return null; }) : null;
  const gInputs = {};
  const gset = (gk.settings || []).map(it => { const i = tnum(it.value, it.min, it.max, Number.isInteger(it.def) && Number.isInteger(it.min) ? 1 : 0.01); i.dataset.cur = it.value; gInputs[it.key] = i; return tfield(it.label, i, it.note); });
  put(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, 'ギャング(組織・手下・襲撃・賭け)'),
    h('p', { class: 'hint' }, `プレイヤーが作る組織です。手下(NPC)は5つの能力と${gk.skillCount}種類のスキルを持ちます。襲撃は相手の同意なしに行われますが、財布の現金の一部だけ・預金は奪えない・安全な場所やオフラインの人は対象外・クールダウンありです。お金は、賭けの元手(組織の資金)・給料・訓練で出ていき、勝ちの一部だけが組織に戻ります。`),
    (gk.orgs || []).length ? h('table', {}, h('tr', {}, ['ID', '名前', 'ボス', '人数', '手下', '資金', '評判', 'ランク', ''].map(x => h('th', {}, x))),
      ...gk.orgs.map(o => h('tr', {}, h('td', {}, o.id), h('td', {}, o.name), h('td', {}, o.boss), h('td', {}, String(o.members)), h('td', {}, String(o.npcs)), h('td', {}, G0(o.treasury)), h('td', {}, G0(o.rep)), h('td', {}, String(o.rank)),
        h('td', {}, h('button', { class: 'ghost', onclick: () => { gangOpenOrg = gangOpenOrg === o.id ? null : o.id; go(TAB); } }, gangOpenOrg === o.id ? '詳細を閉じる' : '詳細'), ' ', h('button', { class: 'danger', onclick: async () => { if (confirm(`「${o.name}」を解散しますか?(資金は組員に分けられます)`)) { const r = await call(() => api('POST', 'gang/dissolve', { id: o.id }), null); if (r) { toast(r.message || 'OK', r.ok === false); go(TAB); } } } }, '解散'))))) : h('p', { class: 'hint' }, 'まだ組織がありません。'),
    h('h4', {}, 'ギャングの設定'), h('div', { class: 'row' }, ...gset),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => {
      const values = {}; for (const [k, i] of Object.entries(gInputs)) if (i.value !== '' && +i.value !== +i.dataset.cur) values[k] = +i.value;
      const r = await call(() => api('PUT', 'trade-settings', { values }), null); if (r) { toast(`${r.changed}件を保存しました`); go(TAB); } } }, 'ギャングの設定を保存'))));
  if (gdet) put(gangDetailCard(gdet));

  cur = 'concierge';
  // ---- コンシェルジュ・倉庫番(清掃・朝の届け物・ルームサービス・通報・見回り・迷子の馬)
  const cInputs = {};
  const cset = (set.items || []).filter(it => it.group === 'コンシェルジュ・倉庫番').map(it => { const i = tnum(it.value, it.min, it.max, Number.isInteger(it.def) && Number.isInteger(it.min) ? 1 : 0.01); i.dataset.cur = it.value; cInputs[it.key] = i; return tfield(it.label, i, it.note); });
  put(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, 'コンシェルジュ・倉庫番(バベルの塔)'),
    h('p', { class: 'hint' }, 'マンションの階のコンシェルジュ(清掃・朝の届け物・ルームサービス)と、倉庫の階の倉庫番(見回り・壁の補修・迷子の馬)、不審者の通報の設定です。係はその階にプレイヤーがいるときだけ出ます。'),
    h('div', { class: 'row' }, ...cset),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => {
      const values = {}; for (const [k, i] of Object.entries(cInputs)) if (i.value !== '' && +i.value !== +i.dataset.cur) values[k] = +i.value;
      const r = await call(() => api('PUT', 'trade-settings', { values }), null); if (r) { toast(`${r.changed}件を保存しました`); go(TAB); } } }, 'コンシェルジュ・倉庫番の設定を保存'))));

  cur = 'events';
  // ---- 数値の設定
  const items = set.items.filter(it => it.group === '世界イベント');
  const inputs = {};
  put(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '数値の設定'),
    h('p', { class: 'hint' }, '長さ・自動で開く頻度・賞金の倍率・侵略馬の頭数(最大3頭)・値引き・配合ボーナス・闇開催人の費用などです。保存するとすぐ反映されます。'),
    h('div', { class: 'row' }, ...items.map(it => { const i = tnum(it.value, it.min, it.max, Number.isInteger(it.def) && Number.isInteger(it.min) ? 1 : 0.01); i.dataset.cur = it.value; inputs[it.key] = i; return tfield(it.label, i, it.note); })),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => {
      const values = {}; for (const [k, i] of Object.entries(inputs)) if (i.value !== '' && +i.value !== +i.dataset.cur) values[k] = +i.value;
      const r = await call(() => api('PUT', 'trade-settings', { values }), null); if (r) { toast(`${r.changed}件を保存しました`); go(TAB); } } }, '設定を保存'))));
  const wrap = h('div', {}, ...(sec[want] || []));
  if (want === 'jobs') wrap.append(await minigameCard(set));
  return wrap;
}


// ---- 訓練場のミニゲーム別の設定(難易度・制限時間・成績の線)。種目ごとに小さな表にして並べる
async function minigameCard(set) {
  const items = set.items.filter(it => it.group === '訓練場: ミニゲーム別');
  const inputs = {}, games = {};
  for (const it of items) { const g = (it.label.split(':')[0] || '').trim(); (games[g] = games[g] || []).push(it); }
  const card = h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '訓練場のミニゲーム別の設定(難易度)'),
    h('p', { class: 'hint' }, '種目ごとに、成績(S/A/B/C)の線・問題数・1問の制限時間・紛らわしさなどを変えられます。数字が簡単すぎる/難しすぎるときはここで調整します。保存するとすぐ反映されます。'));
  for (const [g, its] of Object.entries(games)) {
    card.append(h('h4', {}, g), h('div', { class: 'row' }, ...its.map(it => {
      const i = tnum(it.value, it.min, it.max, Number.isInteger(it.def) && Number.isInteger(it.min) ? 1 : 0.1); i.dataset.cur = it.value; inputs[it.key] = i;
      return tfield(it.label.replace(g + ':', '').trim() + '(標準 ' + it.def + ')', i, it.note || '');
    })));
  }
  card.append(h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => {
    const values = {}; for (const [k, i] of Object.entries(inputs)) if (i.value !== '' && +i.value !== +i.dataset.cur) values[k] = +i.value;
    const r = await call(() => api('PUT', 'trade-settings', { values }), null); if (r) { toast(`${r.changed}件を保存しました`); go('jobs'); } } }, 'ミニゲームの設定を保存')));
  return card;
}
