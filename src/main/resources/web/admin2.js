'use strict';
// 管理コンソール(追加): レース進行(管理タブレットと同じ操作)・KPIのカジノ/銀行/訓練ミニゲーム。
// (app.js の h / api / call / toast / go と、trade-admin.js の tn0 / tfield を使う)

// ---------------------------------------------------------------- レース進行
async function renderRaceCtl() {
  const d = await api('GET', 'race-ctl');
  const wrap = h('div', {});
  const act = (path, body, msg) => async () => { const r = await call(() => api('POST', 'race-ctl/' + path, body), null); if (r) { toast(r.message || msg || 'OK', r.ok === false); go('racectl'); } };
  const min = ms => { ms = Math.max(0, ms); const s = Math.round(ms / 1000); return s >= 60 ? Math.floor(s / 60) + '分' + (s % 60) + '秒' : s + '秒'; };
  wrap.append(h('div', { class: 'card' }, h('h2', { style: 'margin-top:0' }, 'レース進行(管理タブレットと同じ操作)'),
    h('p', { class: 'hint' }, '待ち時間を飛ばして進めたり、次のレースや開催枠をいますぐ開いたりします。結果の確定や賞金の支払いは、いつもどおり行われます。数秒で切り替わります。')));
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '進行中のレース'),
    d.races.length ? h('table', {}, h('tr', {}, ['競馬場', 'レース', 'いまの段階', '残り', '出走', '操作'].map(x => h('th', {}, x))),
      ...d.races.map(r => {
        const sel = h('select', {}, ...r.to.map(t => h('option', { value: t.key }, t.label)));
        return h('tr', {}, h('td', {}, r.venue), h('td', {}, r.race + ' (' + r.instance + ')'), h('td', {}, r.stateLabel), h('td', {}, min(r.remainingMs)), h('td', {}, r.entries + '頭'),
          h('td', {}, h('button', { onclick: act('next', { instance: r.instance }) }, '次の段階へ'), ' ', sel, h('button', { onclick: act('skip', { instance: r.instance, to: sel.value }) }, 'そこまで飛ばす')));
      })) : h('p', { class: 'hint' }, '進行中のレースはありません。')));
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '次のレースをいますぐ開く(競馬場ごと)'),
    d.venues.length ? h('table', {}, h('tr', {}, ['競馬場', '次のレース', ''].map(x => h('th', {}, x))),
      ...d.venues.map(v => h('tr', {}, h('td', {}, v.name), h('td', {}, v.next || '-'), h('td', {}, h('button', { disabled: !v.next, onclick: act('open', { venue: v.id, race: '' }) }, '出走登録を開く'))))) : h('p', { class: 'hint' }, '有効な競馬場がありません。')));
  const mins = h('input', { type: 'number', value: 10, min: 1, max: 600, style: 'width:80px' });
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '開催枠をいますぐ開く'),
    d.slots.length ? h('div', {}, h('div', { class: 'bar' }, h('span', {}, '締め切りまで(分): '), mins),
      h('table', {}, h('tr', {}, ['開催枠', 'レース', '競馬場', ''].map(x => h('th', {}, x))),
        ...d.slots.map(s => h('tr', {}, h('td', {}, s.name), h('td', {}, s.race), h('td', {}, s.venue), h('td', {}, h('button', { onclick: act('slot', { slot: s.id, minutes: +mins.value }) }, 'いま開く')))))) : h('p', { class: 'hint' }, '開催枠がありません。')));
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '掃除'),
    h('p', { class: 'hint' }, 'ゲームの世界に残った、進行に属さない馬・厩務員・騎手・リードを片付けます(ゲームが動いているときだけ)。馬1頭ずつの回復は「馬」のタブから、または下の欄に馬のIDを入れて行えます。'),
    (() => { const hid = h('input', { placeholder: '馬のID', style: 'width:220px' });
      return h('div', { class: 'bar' }, h('button', { class: 'danger', onclick: act('sweep', {}) }, 'いま掃除する'), hid,
        h('button', { onclick: async () => { const r = await call(() => api('POST', 'race-ctl/heal', { horse: hid.value.trim() }), null); if (r) toast(r.message, r.ok === false); } }, '馬を回復')); })()));
  return wrap;
}

// ---------------------------------------------------------------- レース結果(受付終了直後のレース+過去のレース。検索つき)
let rrFilter = { from: '', to: '', name: '', grade: '', venue: '', horse: '', auto: '' }, rrOpen = null, rrBetsOpen = null;
// レースごとの「ユーザーごとの賭け」(受付が終わってから見られる)。賭けた券種・金額・払い戻し・収支。
async function rrBetsCard(instId) {
  const d = await api('GET', 'race-results/bets/' + encodeURIComponent(instId)).catch(e => { toast(e.message, true); return null; });
  if (!d) return h('div', {});
  if (d.hidden) return h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, 'ユーザーごとの賭け'), h('p', { class: 'hint' }, d.message || '馬券の受付が終わると見られます'));
  const sg = v => (v > 0 ? '+' : '') + n0(v) + 'G';
  const col = v => 'color:' + (v > 0 ? '#3fcf8e' : v < 0 ? '#e5484d' : 'inherit');
  const t = d.totals || {};
  const typeTable = rows => h('table', {}, h('tr', {}, ['券種', '枚数', '賭け金', '当たり', '外れ', '結果待ち', '払い戻し', '収支'].map(x => h('th', {}, x))),
    ...rows.map(b => h('tr', {}, h('td', {}, b.type), h('td', {}, n0(b.count)), h('td', {}, n0(b.amount) + 'G'), h('td', {}, b.hitCount ? `${n0(b.hitCount)}枚 ${n0(b.hitAmount)}G` : '-'),
      h('td', {}, b.missCount ? `${n0(b.missCount)}枚 ${n0(b.missAmount)}G` : '-'), h('td', {}, b.pendingCount ? `${n0(b.pendingCount)}枚 ${n0(b.pendingAmount)}G` : '-'), h('td', {}, n0(b.payout) + 'G'), h('td', { style: col(b.net) }, sg(b.net)))));
  return h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, `ユーザーごとの賭け(${(d.users || []).length}人)`),
    h('p', { class: 'hint' }, `${d.race || ''} ${d.settled ? '(結果が出ています)' : '(結果待ち)'} / 全体 ${n0(t.count)}枚 賭け ${n0(t.amount)}G / 払い戻し ${n0(t.payout)}G / 収支 ${sg(t.net || 0)}。組員(NPC)の賭けは「組員」と出ます。`),
    (d.users || []).length ? h('div', {}, ...(d.users || []).map(u => h('details', { style: 'margin:6px 0' },
      h('summary', {}, h('b', {}, u.name), u.gang ? ' [組員]' : '', `  ${n0(u.totals.count)}枚 賭け ${n0(u.totals.amount)}G → 払い戻し ${n0(u.totals.payout)}G `, h('span', { style: col(u.totals.net) }, '収支 ' + sg(u.totals.net))),
      typeTable(u.byType || []),
      h('table', {}, h('tr', {}, ['馬券', '賭け金', '結果'].map(x => h('th', {}, x))),
        ...(u.tickets || []).map(k => h('tr', {}, h('td', {}, k.label), h('td', {}, n0(k.amount) + 'G'), h('td', {}, !k.settled ? '結果待ち' : k.payout > 0 ? `的中 ${n0(k.payout)}G` : '外れ'))))))) : h('p', { class: 'hint' }, 'このレースの馬券はありません。'),
    (d.byType || []).length ? h('div', {}, h('b', {}, '全体の券種ごと'), typeTable(d.byType)) : null);
}
async function renderRaceResults() {
  const base = await api('GET', 'race-results');
  const f = rrFilter;
  const qs = Object.entries(f).filter(([, v]) => v !== '').map(([k, v]) => k + '=' + encodeURIComponent(v)).join('&');
  const found = await api('GET', 'race-results/search?limit=200' + (qs ? '&' + qs : ''));
  const wrap = h('div', {});
  const orderTable = rows => h('table', {}, h('tr', {}, ['着', '馬番', '馬名', '馬主', '脚質', '騎手'].map(x => h('th', {}, x))),
    ...rows.map(o => h('tr', {}, h('td', {}, o.rank), h('td', {}, o.number), h('td', {}, h('b', {}, o.name)), h('td', {}, o.owner), h('td', {}, o.style || ''), h('td', {}, o.jockey || ''))));
  const rrBetsBox = rrBetsOpen ? await rrBetsCard(rrBetsOpen) : null;
  // 1) 受付を締め切ったばかりのレース(着順は準備の時点で決まっている)
  wrap.append(h('div', { class: 'card' }, h('h2', { style: 'margin-top:0' }, '受付を締め切ったレースの結果'),
    h('p', { class: 'hint' }, '出走登録を締め切ったあとのレースです。着順は準備のときにもう決まっているので、まだ走っていなくても確認できます(管理者だけが見られる情報です)。'),
    base.closed.length ? h('div', {}, ...base.closed.map(r => h('div', { class: 'card', style: 'margin:8px 0' },
      h('b', {}, `${r.race}`), `  (${r.gradeLabel || '-'}) ${r.venue || '(競馬場なし)'} ・ ${r.stateLabel} ・ ${r.field}頭 ・ ${r.instance}`,
      r.preparing ? h('p', { class: 'hint' }, '出走表を準備中です。少し待ってから開き直してください。') : orderTable(r.order.slice(0, 8)),
      !r.preparing && r.order.length > 8 ? h('p', { class: 'hint' }, `…ほか${r.order.length - 8}頭`) : null,
      h('button', { class: 'ghost', onclick: () => { rrBetsOpen = rrBetsOpen === r.instance ? null : r.instance; go('raceresults'); } }, rrBetsOpen === r.instance ? '賭けを閉じる' : 'ユーザーごとの賭けを見る'),
      rrBetsOpen === r.instance ? rrBetsBox : null))) : h('p', { class: 'hint' }, 'いま、受付を締め切ったあとで終わっていないレースはありません。')));
  // 2) 過去のレース(検索)
  const inp = (key, ph, w, type) => h('input', { type: type || 'text', placeholder: ph, value: f[key], style: `width:${w}px`, onchange: e => { f[key] = e.target.value.trim(); } });
  const nameIn = h('input', { list: 'rr-names', placeholder: 'レース名(入力して絞り込み・候補から選択)', value: f.name, style: 'width:300px', onchange: e => { f.name = e.target.value.trim(); } });
  const dl = h('datalist', { id: 'rr-names' }, ...base.options.names.map(n => h('option', { value: n })));
  const venueSel = h('select', { onchange: e => { f.venue = e.target.value; } }, h('option', { value: '' }, '競馬場: すべて'), ...base.options.venues.map(v => h('option', { value: v, selected: v === f.venue }, v)));
  const gradeSel = h('select', { onchange: e => { f.grade = e.target.value; } }, h('option', { value: '' }, 'クラス: すべて'), ...base.options.grades.map(g => h('option', { value: g.key, selected: g.key === f.grade }, g.label)));
  const autoSel = h('select', { onchange: e => { f.auto = e.target.value; } }, ...[['', '通常・自動どちらも'], ['0', '通常レースのみ'], ['1', '自動(結果だけ)のみ']].map(([v, l]) => h('option', { value: v, selected: v === f.auto }, l)));
  wrap.append(h('div', { class: 'card' }, h('h2', { style: 'margin-top:0' }, '過去のレース結果'),
    h('p', { class: 'hint' }, `新しい順。保存されている ${n0(found.stored)} 件(上限 ${n0(found.max)} 件。KPIの「記録の設定」で変えられます)のうち ${n0(found.total)} 件が条件に合います。`),
    h('div', { class: 'bar', style: 'margin:0 0 8px;flex-wrap:wrap' }, h('span', {}, '日付'), inp('from', '', 140, 'date'), h('span', {}, '〜'), inp('to', '', 140, 'date'), nameIn, dl),
    h('div', { class: 'bar', style: 'margin:0 0 8px;flex-wrap:wrap' }, gradeSel, venueSel, autoSel, inp('horse', '勝ち馬の名前', 180),
      h('button', { class: 'primary', onclick: () => go('raceresults') }, '検索'),
      h('button', { class: 'ghost', onclick: () => { rrFilter = { from: '', to: '', name: '', grade: '', venue: '', horse: '', auto: '' }; go('raceresults'); } }, '条件をクリア')),
    found.items.length ? h('table', {}, h('tr', {}, ['日付', '終了', 'レース', 'クラス', '競馬場', '種別', '頭数', '勝ち馬', '購入', '払戻'].map(x => h('th', {}, x))),
      ...found.items.map(r => h('tr', { style: 'cursor:pointer', onclick: () => { rrOpen = rrOpen === r.id ? null : r.id; go('raceresults'); } }, h('td', {}, r.day), h('td', {}, kdt(r.ms)), h('td', {}, h('b', {}, r.name)), h('td', {}, r.gradeLabel),
        h('td', {}, r.venue || '-'), h('td', {}, r.auto ? '自動' : '通常'), h('td', {}, r.field), h('td', {}, r.winner), h('td', {}, n0(r.bet) + 'G'), h('td', {}, n0(r.payout) + 'G')))) : h('p', { class: 'hint' }, '条件に合うレースがありません。')));
  if (rrOpen) {
    const r = await api('GET', 'race-results/detail/' + encodeURIComponent(rrOpen)).catch(e => { toast(e.message, true); return null; });
    if (r) {
      const b = r.betting || {};
      const pastBets = await rrBetsCard(rrOpen);
      wrap.append(h('div', { class: 'card' }, h('div', { class: 'bar', style: 'margin:0 0 8px' }, h('h3', { style: 'margin:0;flex:1' }, `${r.name}(${r.gradeLabel}) ${r.surface === 'TURF' ? '芝' : 'ダート'}${r.distance}m`),
        h('button', { class: 'ghost', onclick: () => { rrOpen = null; go('raceresults'); } }, '閉じる')),
        h('p', { class: 'hint' }, `${r.venue || '(競馬場なし)'} / 天候 ${r.weather} / 馬場 ${r.ground} / ペース ${r.pace} / ${r.auto ? '結果だけの自動レース' : '通常レース'}`),
        r.headline ? h('p', {}, h('b', {}, '見出し: '), r.headline) : null,
        h('table', {}, h('tr', {}, ['着', '馬番', '馬名', '馬主', '脚質', 'タイム', '賞金'].map(x => h('th', {}, x))),
          ...r.order.map(o => h('tr', {}, h('td', {}, o.rank), h('td', {}, o.number), h('td', {}, h('b', {}, o.name)), h('td', {}, o.owner), h('td', {}, o.style), h('td', {}, Number(o.time).toFixed(1) + '秒'), h('td', {}, o.prize ? n0(o.prize) + 'G' : '')))),
        h('p', {}, `馬券 ${n0(b.tickets)}枚 / 購入 ${n0(b.bet)}G / 払戻 ${n0(b.payout)}G / 購入者 ${(b.bettors || []).length}人`),
        pastBets,
        Object.keys(r.payouts || {}).length ? h('p', {}, h('b', {}, '払戻金(100Gあたり): '), Object.entries(r.payouts).map(([k, v]) => k + ': ' + Object.entries(v).map(([c, y]) => `${c}→${n0(y)}G`).join(', ')).join(' / ')) : null));
    }
  }
  return wrap;
}

// ---------------------------------------------------------------- KPI: カジノ(スロット・スマスロ・ブラックジャック・ルーレット)
async function kpiCasino() {
  const d = await api('GET', 'babel');
  const wrap = h('div', {});
  wrap.append(casinoKpiCard(d));
  const tot = d.totals || {};
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, 'チップ・パスポート'),
    h('p', {}, `チップ総数 ${tn0(tot.chips)}枚 ・ 賭けの合計 ${tn0(tot.totalBet)}枚 ・ 払い戻し ${tn0(tot.totalWon)}枚 ・ 権利書 ${tn0(tot.rights)}人 ・ パスポート ${tn0(tot.passports)}人`),
    h('p', { class: 'hint' }, '台ごとの数字・設定の変更・還元率の変更は、上のタブ「カジノ」にあります。')));
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, 'スロット台の成績(差枚の大きい順)'),
    h('table', {}, h('tr', {}, ['台', '設定', '遊んだ数', '賭け合計', '払い戻し', '還元率', '差枚', '当日差枚'].map(q => h('th', {}, q))),
      ...(d.slots || []).slice().sort((a, b) => Math.abs(b.diff || 0) - Math.abs(a.diff || 0)).map(x => h('tr', {}, h('td', {}, (x.floor === 3 ? 'VIP ' : '') + x.id + '番(' + x.floor + '階)'), h('td', {}, x.setting), h('td', {}, tn0(x.games)), h('td', {}, tn0(x.sumBet)), h('td', {}, tn0(x.sumOut !== undefined ? x.sumOut : (x.sumBet || 0) + (x.diff || 0))),
        h('td', {}, x.sumBet ? (x.rtp * 100).toFixed(1) + '%' : '-'), h('td', { style: 'color:' + (x.diff >= 0 ? '#3fcf8e' : '#e5484d') }, (x.diff > 0 ? '+' : '') + tn0(x.diff)), h('td', {}, (x.todayDiff > 0 ? '+' : '') + tn0(x.todayDiff)))))));
  return wrap;
}

// ---------------------------------------------------------------- KPI: 銀行
async function kpiBank() {
  const b = await api('GET', 'bank');
  const wrap = h('div', {});
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '銀行(全体)'),
    kGrid(kTile('預金の合計', kMoney(b.deposits), `${tn0(b.accounts)}口座`), kTile('貸出中', kMoney(b.loans), `借りている人 ${tn0(b.borrowers || 0)}人`), kTile('金庫の合計', kMoney(b.vaultTotal)), kTile('払った時間利子(累計)', kMoney(b.interestTotal || 0)))));
  const max = Math.max(1, ...(b.ranks || []).map(r => r.accounts));
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '会員ランクごとの人数と預金'),
    ...(b.ranks || []).map(r => kHRow(`ランク${r.rank} ${r.name}`, r.accounts, max, 'var(--gold)', `${tn0(r.accounts)}人 ・ 預金 ${kMoney(r.deposits)}`)),
    h('p', { class: 'hint' }, 'ランクの昇格費用・利率・手数料・融資の倍率・タブレット解禁ランクは、タブ「銀行」の「銀行の設定」で変えられます。')));
  return wrap;
}

// ---------------------------------------------------------------- KPI: 訓練ミニゲーム(回数と平均の成績)
async function kpiTrain() {
  const s = await api('GET', 'kpi/summary?days=' + kpiDays);
  const games = ['GATE', 'SPRINT', 'RHYTHM', 'MASH', 'POSTS', 'MENU', 'EYE', 'BLEND', 'GROWTH', 'CARE'];
  const wrap = h('div', {});
  wrap.append(h('div', { class: 'bar', style: 'margin:0 0 12px' }, [7, 14, 30, 90].map(x => h('button', { class: x === kpiDays ? '' : 'ghost', onclick: () => { kpiDays = x; go('kpi'); } }, x + '日'))));
  const rows = games.map(g => { const k = 'train_' + g, n = (s.totals || {})[k] || 0, sum = (s.sumTotals || {})[k] || 0; return { g, label: (s.types || {})[k] || k, n, avg: n ? sum / n - 1 : null }; });
  const gl = ['D', 'C', 'B', 'A', 'S'];
  const max = Math.max(1, ...rows.map(r => r.n));
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, `訓練ミニゲームの遊ばれ方(${s.days}日間)`),
    h('p', { class: 'hint' }, '平均の成績は D=0 〜 S=4 の平均です。遊ばれない種目や、いつもSの種目(簡単すぎる)・いつもDの種目(難しすぎる)は、タブ「ジョブ・訓練場」の「ミニゲーム別の設定」で調整します。'),
    ...rows.map(r => kHRow(r.label.replace('訓練: ', ''), r.n, max, 'var(--gold)', `${tn0(r.n)}回` + (r.avg === null ? '' : ` ・ 平均 ${r.avg.toFixed(2)}(${gl[Math.max(0, Math.min(4, Math.round(r.avg)))]}あたり)`)))));
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '1日ごとの訓練の回数'),
    h('table', {}, h('tr', {}, ['日', ...rows.map(r => r.label.replace('訓練: ', ''))].map(q => h('th', {}, q))),
      ...(s.series || []).slice().reverse().map(r => h('tr', {}, h('td', {}, r.day.slice(4, 6) + '/' + r.day.slice(6)), ...rows.map(q => h('td', {}, tn0((r.counts || {})['train_' + q.g] || 0))))))));
  return wrap;
}
