// ---------------------------------------------------------------- 競馬協会「バベルの塔」
async function renderBabel() {
  const d = await api('GET', 'babel');
  const t = d.tower, tot = d.totals;
  const wrap = h('div', {});
  const state = !t.placed ? '場所が未設定' : t.built ? '建築済み' : t.buildRequested ? `建築中(${t.stage}/${d.stages})` : '場所のみ(まだ建てていません)';
  wrap.append(h('div', { class: 'card' }, h('h2', {}, '競馬協会「バベルの塔」'),
    h('p', { class: 'hint' }, '21階建ての協会です。1階 受付 / 2階 カジノ / 3階 ハイランクカジノ / 4階 サポート / 5階 釣り堀 / 6〜12階 貸し倉庫(各16室) / 13〜20階 マンション(各10室) / 21階 王冠の庭。値段・チップ・賭け金の範囲は「取引の設定」の「バベルの塔・カジノ」で変えられます。'),
    h('p', {}, `状態: ${state}` + (t.placed ? ` ・ ${t.dim} ${t.x},${t.y},${t.z}` : '') + ` ・ ${d.enabled ? '営業中' : 'お休み中'}`),
    h('p', { class: 'hint' }, `権利書 ${tot.rights}人 ・ パスポート ${tot.passports}人 ・ チップ総数 ${tn0(tot.chips)}枚 ・ 賭けの合計 ${tn0(tot.totalBet)}枚 / 払い戻し ${tn0(tot.totalWon)}枚(還元率 ${tot.totalBet > 0 ? (tot.totalWon / tot.totalBet * 100).toFixed(1) : '-'}%) ・ 空き: 倉庫 ${tot.storageVacant}室 / マンション ${tot.mansionVacant}室`),
    h('div', { class: 'bar' },
      h('button', { class: 'primary', disabled: !t.placed || t.buildRequested && !t.built, onclick: async () => { if (await call(() => api('POST', 'babel/build', {}), '建築を依頼しました(ゲームが動いている間に、数分かけて建ちます)')) go('babel'); } }, t.built ? '建て直す(同じ場所)' : '建築を依頼'),
      h('button', { class: 'danger', disabled: !t.placed, onclick: async () => { if (confirm('塔の登録を消しますか?(建物のブロックはワールドに残ります)') && await call(() => api('POST', 'babel/remove', {}), '登録を消しました')) go('babel'); } }, '塔の登録を消す'))));
  // 場所
  const dim = h('input', { value: t.dim || 'minecraft:overworld' }), x = tnum(t.x || 0, -30000000, 30000000, 1), y = tnum(t.y || 64, -56, 126, 1), z = tnum(t.z || 0, -30000000, 30000000, 1);
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '塔の場所(中心)'),
    h('p', { class: 'hint' }, 'Yは地面の高さ(広場の面)。敷地は中心から±46ブロック・高さ約190ブロックで、中のブロックは置き換わります。コマンド /keiba babel place でも、立っている場所に決められます。'),
    h('div', { class: 'row' }, tfield('ディメンション', dim), tfield('X', x), tfield('Y', y), tfield('Z', z)),
    h('div', { class: 'bar' },
      h('button', { onclick: async () => { if (await call(() => api('POST', 'babel/place', { dim: dim.value, x: +x.value, y: +y.value, z: +z.value }), '場所を決めました')) go('babel'); } }, '場所を決める'),
      h('button', { class: 'primary', onclick: async () => { if (await call(() => api('POST', 'babel/place', { dim: dim.value, x: +x.value, y: +y.value, z: +z.value, build: true }), '場所を決めて、建築を依頼しました')) go('babel'); } }, '場所を決めて建築を依頼'))));
  // 階
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '階'),
    h('table', {}, h('tr', {}, ['階', '使いみち', '部屋', '借りられている'].map(q => h('th', {}, q))),
      ...d.floors.map(f => h('tr', {}, h('td', {}, f.floor), h('td', {}, f.name), h('td', {}, f.rooms || ''), h('td', {}, f.rooms ? `${f.used}/${f.rooms}` : ''))))));
  // 部屋
  const num = tnum(601, 100, 3000, 1), pname = h('input', { placeholder: 'プレイヤー名' });
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, `借りられている部屋(${d.rooms.length})`),
    h('table', {}, h('tr', {}, ['部屋', '持ち主', '支払い', '状態', ''].map(q => h('th', {}, q))),
      ...d.rooms.map(r => h('tr', {}, h('td', {}, r.number + '号室'), h('td', {}, r.ownerName || '(空き)'), h('td', {}, r.paid ? tn0(r.paid) + 'G' : ''), h('td', {}, r.needsReset ? '掃除待ち' : ''),
        h('td', {}, h('button', { onclick: async () => { if (confirm(r.number + '号室を空けますか?(返金なし・中は初期化されます)') && await call(() => api('POST', 'babel/release', { number: r.number }), '空けました')) go('babel'); } }, '空ける'),
          h('button', { onclick: async () => { if (confirm(r.number + '号室の中を初期化しますか?(置いたものは消えます)') && await call(() => api('POST', 'babel/reset', { number: r.number }), '初期化を依頼しました')) go('babel'); } }, '初期化'))))),
    h('div', { class: 'row' }, tfield('部屋番号', num), tfield('プレイヤー名(割り当て)', pname)),
    h('div', { class: 'bar' },
      h('button', { onclick: async () => { if (await call(() => api('POST', 'babel/assign', { number: +num.value, name: pname.value }), '割り当てました(権利書も付きます)')) go('babel'); } }, '空き部屋に割り当てる'),
      h('button', { onclick: async () => { if (await call(() => api('POST', 'babel/reset', { number: +num.value }), '初期化を依頼しました')) go('babel'); } }, '部屋の中を初期化'))));
  // プレイヤー
  const gn = h('input', { placeholder: 'プレイヤー名' }), delta = tnum(1000, -100000000, 100000000, 1);
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, `プレイヤー(チップの多い順・上位${d.players.length})`),
    h('table', {}, h('tr', {}, ['名前', 'チップ', '権利書', 'パスポート', '遊んだ回数', '賭け合計', '払い戻し', '大当たり'].map(q => h('th', {}, q))),
      ...d.players.map(p => h('tr', {}, h('td', {}, p.name), h('td', {}, tn0(p.chips)), h('td', {}, p.right ? '○' : ''), h('td', {}, p.passport ? '○' : ''), h('td', {}, p.plays), h('td', {}, tn0(p.totalBet)), h('td', {}, tn0(p.totalWon)), h('td', {}, p.bigWins)))),
    h('div', { class: 'row' }, tfield('プレイヤー名', gn), tfield('チップの増減(枚)', delta)),
    h('div', { class: 'bar' },
      h('button', { onclick: async () => { if (await call(() => api('POST', 'babel/chips', { name: gn.value, delta: +delta.value }), 'チップを増減しました')) go('babel'); } }, 'チップを増減'),
      h('button', { onclick: async () => { if (await call(() => api('POST', 'babel/grant', { name: gn.value, right: true }), '権利書を渡しました')) go('babel'); } }, '権利書を渡す'),
      h('button', { onclick: async () => { if (await call(() => api('POST', 'babel/grant', { name: gn.value, right: false }), '権利書を外しました')) go('babel'); } }, '権利書を外す'),
      h('button', { onclick: async () => { if (await call(() => api('POST', 'babel/grant', { name: gn.value, passport: true }), 'パスポートを渡しました')) go('babel'); } }, 'パスポートを渡す'),
      h('button', { onclick: async () => { if (await call(() => api('POST', 'babel/grant', { name: gn.value, passport: false }), 'パスポートを外しました')) go('babel'); } }, 'パスポートを外す'))));
  wrap.append(h('div', { class: 'card' }, h('p', { class: 'hint' }, 'カジノのKPI・スロット台の設定・設定1〜6の還元率は、上のタブ「カジノ」に移しました。')));
  // 景品
  const rows = d.prizes.map(p => ({ ...p }));
  const box = h('div', {});
  function draw() {
    box.replaceChildren(h('table', {}, h('tr', {}, ['ID', '名前', 'アイテムID', '個数', 'チップ', ''].map(q => h('th', {}, q))),
      ...rows.map((p, i) => h('tr', {},
        h('td', {}, h('input', { value: p.id, style: 'width:80px', oninput: e => { p.id = e.target.value; } })),
        h('td', {}, h('input', { value: p.name, style: 'width:150px', oninput: e => { p.name = e.target.value; } })),
        h('td', {}, h('input', { value: p.item, style: 'width:230px', oninput: e => { p.item = e.target.value; } })),
        h('td', {}, h('input', { type: 'number', value: p.count, style: 'width:70px', oninput: e => { p.count = +e.target.value; } })),
        h('td', {}, h('input', { type: 'number', value: p.chips, style: 'width:90px', oninput: e => { p.chips = +e.target.value; } })),
        h('td', {}, h('button', { class: 'danger', onclick: () => { rows.splice(i, 1); draw(); } }, '消す'))))));
  }
  draw();
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, `景品交換所の景品(${rows.length})`),
    h('p', { class: 'hint' }, 'チップをアイテムに替えます。換金所で換金できるアイテム(エメラルド・金・ダイヤ)は、お金が増え続けてしまうので景品にできません。'),
    box,
    h('div', { class: 'bar' },
      h('button', { onclick: () => { rows.push({ id: 'item' + (rows.length + 1), name: '', item: 'minecraft:', count: 1, chips: 10 }); draw(); } }, '景品を足す'),
      h('button', { class: 'primary', onclick: async () => { if (await call(() => api('POST', 'babel/prizes', { prizes: rows }), '景品を保存しました')) go('babel'); } }, '保存'),
      h('button', { onclick: async () => { if (confirm('景品を標準に戻しますか?') && await call(() => api('POST', 'babel/prizes-default', {}), '標準に戻しました')) go('babel'); } }, '標準に戻す'))));
  return wrap;
}


// カジノKPI(スロット・スマスロ・ブラックジャック・ルーレット)の表。カジノのタブと、KPIのタブで使う。差枚はお客さん側(マイナス=店の勝ち)
function casinoKpiCard(d) {
  const wrap = h('div', {});
    const k = d.kpi || {}, sl = k.slot || {}, nrm = sl.normal || {}, smt = sl.smart || {}, bj = k.bj || {}, rl = k.rl || {};
    const pct = (v, bet) => bet ? (v * 100).toFixed(1) + '%' : '-';
    const sg = v => (v > 0 ? '+' : '') + tn0(v || 0);
    const col = v => 'color:' + ((v || 0) >= 0 ? '#3fcf8e' : '#e5484d');
    const slotRow = (name, s) => h('tr', {}, h('td', {}, name), h('td', {}, tn0(s.games) + 'G'), h('td', {}, tn0(s.bet)), h('td', {}, tn0(s.out)), h('td', { style: col(s.diff) }, sg(s.diff)), h('td', {}, pct(s.rtp, s.bet)),
      h('td', {}, `${s.machines || 0}台 当り${tn0(s.bonuses)}回(` + (s.bonuses ? '1/' + tn0(Math.round(s.bonusRate)) : '-') + `) 本日 ${tn0(s.today)}G ${sg(s.todayDiff)} 最大払出${tn0(s.maxOut)}`));
    const tabRow = (name, s, extra) => h('tr', {}, h('td', {}, name), h('td', {}, tn0(s.n) + '回'), h('td', {}, tn0(s.bet)), h('td', {}, tn0(s.out)), h('td', { style: col(s.diff) }, sg(s.diff)), h('td', {}, pct(s.rtp, s.bet)), h('td', {}, extra));
    const days = (k.days || []).slice().reverse().map(r => {
      const rel = (k.day || 0) - r.day, one = (x) => x && x.bet ? `${tn0(x.n)}回 ${sg(x.diff)}` : '-';
      return h('tr', {}, h('td', {}, rel === 0 ? 'きょう' : rel + '日前'), h('td', {}, one(r.slot)), h('td', {}, one(r.bj)), h('td', {}, one(r.rl)));
    });
    wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, 'カジノKPI(店全体の数字)'),
      h('p', { class: 'hint' }, '差枚=お客さん側の増減(払い戻し−賭け)。マイナスは店の勝ちです。スロットは台ごとの数字(下の表)の合計、ブラックジャック・ルーレットは1回ごとに集計しています。1日の区切りは、ジョブの「1日の切り替え時刻」と同じです。'),
      h('table', {}, h('tr', {}, ['ゲーム', '回数', '賭け合計', '払い戻し', '差枚', '還元率', '内訳'].map(q => h('th', {}, q))),
        slotRow('スロット(2階)', nrm), slotRow('スマスロ(3階)', smt),
        tabRow('ブラックジャック', bj, `勝${tn0(bj.win)} 引分${tn0(bj.push)} 負${tn0(bj.lose)} ブラックジャック${tn0(bj.bj)} バースト${tn0(bj.bust)} ダブル${tn0(bj.dbl)} 最大払出${tn0(bj.max)}`),
        tabRow('ルーレット', rl, `当たり${tn0(rl.win)} 0が出た${tn0(rl.zero)} 最大払出${tn0(rl.max)}`)),
      h('h4', {}, '日ごとの推移(回数と差枚)'),
      h('table', {}, h('tr', {}, ['日', 'スロット', 'ブラックジャック', 'ルーレット'].map(q => h('th', {}, q))), ...days)));
  return wrap;
}

// ---------------------------------------------------------------- カジノ(スロット・ブラックジャック・ルーレット): KPI・台の設定・還元率
async function renderCasino() {
  const d = await api('GET', 'babel');
  const set = await api('GET', 'trade-settings');
  const wrap = h('div', {});
  wrap.append(h('div', { class: 'card' }, h('h2', {}, 'カジノ'), h('p', { class: 'hint' }, '2階(スロット・ブラックジャック・ルーレット)と3階(スマスロ)の数字と設定です。塔そのものの場所・建築・部屋・景品は「バベルの塔」のタブにあります。')));
  wrap.append(casinoKpiCard(d));
  const labels = ['', '1(低め)', '2', '3', '4', '5', '6(高め)'];
  const slotBox = h('div', {});
  const allSel = h('select', {}, ...[1, 2, 3, 4, 5, 6].map(v => h('option', { value: v, selected: v === d.slotDefault }, labels[v]))), allFloor = h('select', {}, h('option', { value: 0 }, 'すべての台'), h('option', { value: 2 }, '2階(通常カジノ)'), h('option', { value: 3 }, '3階(ハイランク)'));
  const fmtMode = x => x.smart ? (x.mode === 'NORMAL' ? (x.flag ? `通常(前兆 あと${x.flagLeft}G)` : `通常 ${x.since}G`) : `${x.mode} 残り${x.left}G` + (x.mode === 'AT' ? ` ${x.loop}連` : x.mode === 'ZERO' ? ` ${x.sets}セット目` : '')) : (x.mode === 'NORMAL' ? (x.flag ? `通常(内部:${x.flag} あと${x.flagLeft}G)` : '通常') : `${x.mode} 残り${x.left}G` + (x.mode === 'RUSH' ? ` ${x.sets}セット目` : ''));
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, `スロットの台(${d.slots.length}台)`),
    h('p', { class: 'hint' }, '台ごとに設定1〜6をつけられます(お客さんには見えません)。設定が大きいほど、ボーナスのあとのバトルや連チャンに勝ちやすく、還元率が上がります(設定ごとの還元率の数字は、設定(グループ「バベルの塔・カジノ」)の「スロット(通常)設定N・スマスロ(VIP)設定Nの還元率」で変えられます。100%を超えると、遊ぶほど増えます。払い戻し係数もかかります)。変えていない台は「バベルの塔の設定」の標準の設定(いま ' + d.slotDefault + ')。ボーナス中の台は、変更しても進行中の分には影響しません。'),
    h('div', { class: 'bar' }, h('span', {}, 'まとめて: '), allFloor, allSel,
      h('button', { onclick: async () => { if (confirm('選んだ台の設定を、すべて ' + allSel.value + ' にしますか?') && await call(() => api('POST', 'babel/slot-all', { floor: +allFloor.value, setting: +allSel.value }), '設定を変えました')) go('casino'); } }, 'まとめて変える')),
    slotBox));
  slotBox.append(h('table', {}, h('tr', {}, ['台', '設定', '状態', '遊んだ数', '賭け合計', '払い戻し', '還元率', '差枚', '当日', '当日差枚', '前日', '当り確率', 'BIG', 'REG', 'ラッシュ', '最大連', '最大払出', '使用中'].map(q => h('th', {}, q))),
    ...d.slots.map(x => {
      const sel = h('select', { onchange: async e => { if (await call(() => api('POST', 'babel/slot', { key: x.key, setting: +e.target.value }), x.key + ' 番を設定' + e.target.value + ' にしました')) { x.setting = +e.target.value; } } }, ...[1, 2, 3, 4, 5, 6].map(v => h('option', { value: v, selected: v === x.setting }, labels[v])));
      return h('tr', {}, h('td', {}, (x.floor === 3 ? 'VIP ' : '') + x.id + '番(' + x.floor + '階)'), h('td', {}, sel), h('td', {}, fmtMode(x)), h('td', {}, tn0(x.games)), h('td', {}, tn0(x.sumBet)), h('td', {}, tn0(x.sumOut)),
        h('td', {}, x.sumBet ? (x.rtp * 100).toFixed(1) + '%' : '-'), h('td', { style: 'color:' + (x.diff >= 0 ? '#3fcf8e' : '#e5484d') }, (x.diff > 0 ? '+' : '') + tn0(x.diff)), h('td', {}, tn0(x.today) + 'G'),
        h('td', { style: 'color:' + (x.todayDiff >= 0 ? '#3fcf8e' : '#e5484d') }, (x.todayDiff > 0 ? '+' : '') + tn0(x.todayDiff)), h('td', {}, tn0(x.prev) + 'G'), h('td', {}, x.bonuses ? '1/' + tn0(Math.round(x.games / x.bonuses)) : '-'), h('td', {}, x.smart ? 'CZ' + x.cz : x.big), h('td', {}, x.smart ? '-' : x.reg), h('td', {}, x.smart ? 'AT' + x.at : x.rush), h('td', {}, tn0(x.maxChain)), h('td', {}, tn0(x.maxOut)), h('td', {}, x.occupant || ''));
    })));
  // 台ごとの個別設定(設定1〜6のほかに、確率・ゲーム数・賭け金などを台ごとに変えられる)
  const ovrBox = h('div', {});
  const mSel = h('select', {}, ...d.slots.map(x => h('option', { value: x.key }, (x.floor === 3 ? 'VIP(スマスロ) ' : '通常 ') + x.id + '番(' + x.floor + '階)' + (Object.keys(x.ovr || {}).length ? ' ★' : ''))));
  function drawOvr() {
    const x = d.slots.find(q => q.key === mSel.value) || d.slots[0];
    if (!x) { ovrBox.replaceChildren(); return; }
    const defs = x.smart ? d.slotOvrSmart : d.slotOvrNormal;
    const inputs = {};
    ovrBox.replaceChildren(h('table', {}, h('tr', {}, ['項目', '値', '標準', '説明', ''].map(q => h('th', {}, q))),
      ...defs.map(df => {
        const cur = (x.ovr && x.ovr[df.key] !== undefined) ? x.ovr[df.key] : df.def;
        const i = h('input', { type: 'number', value: cur, min: df.min, max: df.max, step: 'any', style: 'width:110px' }); inputs[df.key] = i;
        return h('tr', {}, h('td', {}, df.label), h('td', {}, i), h('td', {}, String(df.def)), h('td', { class: 'hint' }, df.note),
          h('td', {}, h('button', { onclick: async () => { if (confirm('この項目を、' + (x.smart ? 'VIP' : '通常') + 'の台ぜんぶに入れますか?') && await call(() => api('POST', 'babel/slot-ovr-all', { floor: x.floor, ovr: df.key, value: +i.value }), '台ぜんぶに入れました')) go('casino'); } }, 'この階の全台に')));
      }),
    ), h('div', { class: 'bar' },
      h('button', { class: 'primary', onclick: async () => {
        let n = 0;
        for (const df of defs) { const i = inputs[df.key]; const cur = (x.ovr && x.ovr[df.key] !== undefined) ? x.ovr[df.key] : df.def; if (+i.value !== +cur) { const r = await call(() => api('POST', 'babel/slot-ovr', { key: x.key, ovr: df.key, value: +i.value }), null); if (r) n++; else return; } }
        toast(n + '項目を保存しました'); go('casino'); } }, 'この台の個別設定を保存'),
      h('button', { onclick: async () => { for (const df of defs) { if (x.ovr && x.ovr[df.key] !== undefined) await call(() => api('POST', 'babel/slot-ovr', { key: x.key, ovr: df.key, value: df.def }), null); } toast('標準に戻しました'); go('casino'); } }, 'この台を、すべて標準に戻す')));
  }
  mSel.onchange = drawOvr; drawOvr();
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '台ごとの個別設定'),
    h('p', { class: 'hint' }, '設定1〜6のほかに、台ごとに「払い戻し係数・ボーナスの入りやすさ・賭け金の範囲・天井・ボーナスのゲーム数」などを変えられます(★は、標準から変えてある台)。VIPの台は、スマスロ用の項目(ATのゲーム数・継続率・上乗せ・ジャックポットなど)が出ます。'),
    h('div', { class: 'bar' }, h('span', {}, '台: '), mSel), ovrBox));
  // 還元率(設定1〜6)と、そのほかのカジノの数値
  const rtpKeys = [];
  for (const sm of [["slot", "スロット(2階・通常)"], ["smart", "スマスロ(3階・VIP)"]]) for (let i = 1; i <= 6; i++) rtpKeys.push("casino." + sm[0] + ".rtp" + i);
  const byKey = Object.fromEntries(set.items.map(it => [it.key, it]));
  const inputs = {};
  const mk = it => { const i = tnum(it.value, it.min, it.max, 0.1); i.dataset.cur = it.value; inputs[it.key] = i; return i; };
  const rtpRow = (title, kind) => h('tr', {}, h('td', {}, title), ...[1, 2, 3, 4, 5, 6].map(n => { const it = byKey["casino." + kind + ".rtp" + n]; return h('td', {}, it ? mk(it) : '-'); }));
  const saveVals = async () => { const values = {}; for (const [k, i] of Object.entries(inputs)) if (i.value !== '' && +i.value !== +i.dataset.cur) values[k] = +i.value; const r = await call(() => api('PUT', 'trade-settings', { values }), null); if (r) { toast(`${r.changed}件を保存しました`); go('casino'); } };
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '設定1〜6の還元率(%)'),
    h('p', { class: 'hint' }, '設定ごとの目標の還元率です(標準は計算機上のシミュレーション平均。100を超えるとお客さんが勝ちやすい設定)。払い出しの大きさをこの比率で変えるだけで、当たる確率は変わりません。台ごとの「払い戻し係数」や全体の払い戻し率は、下の数値や「台ごとの個別設定」と掛け合わさります。'),
    h('table', {}, h('tr', {}, ['', ...[1, 2, 3, 4, 5, 6].map(n => '設定' + n)].map(q => h('th', {}, q))), rtpRow('スロット(2階)', 'slot'), rtpRow('スマスロ(3階)', 'smart')),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: saveVals }, '還元率を保存'))));
  const others = set.items.filter(it => it.group === 'バベルの塔・カジノ' && !rtpKeys.includes(it.key));
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, 'カジノの数値(バベルの塔・カジノ)'),
    h('div', { class: 'row' }, ...others.map(it => tfield(it.label + (it.note ? '(' + it.note + ')' : ''), mk(it)))),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: saveVals }, '数値を保存'))));
  return wrap;
}

