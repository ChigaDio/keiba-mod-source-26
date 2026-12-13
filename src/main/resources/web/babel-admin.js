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
