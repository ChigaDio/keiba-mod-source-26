'use strict';
// 競馬MOD 管理コンソール(依存ライブラリなし)
const $ = (s, el = document) => el.querySelector(s);
const h = (tag, attrs = {}, ...kids) => {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (k === 'class') e.className = v; else if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else if (v !== false && v != null) e.setAttribute(k, v === true ? '' : v);
  }
  for (const k of kids.flat()) if (k != null) e.append(k.nodeType ? k : document.createTextNode(k));
  return e;
};
let META = null, tab = 'dashboard';
const toast = (m, bad) => { const t = $('#toast'); t.textContent = m; t.className = 'show' + (bad ? ' bad' : ''); clearTimeout(toast.t); toast.t = setTimeout(() => t.className = '', 3500); };

async function api(method, path, body) {
  const r = await fetch('/api/' + path, { method, headers: body ? { 'Content-Type': 'application/json' } : {}, body: body ? JSON.stringify(body) : undefined, credentials: 'same-origin' });
  if (r.status === 401) { showLogin(); throw new Error('認証が必要です'); }
  const j = await r.json().catch(() => ({ ok: false, error: '応答を解釈できません' }));
  if (!r.ok || j.ok === false) throw new Error(j.error || ('HTTP ' + r.status));
  return j;
}
const call = async (fn, okMsg) => { try { const r = await fn(); if (okMsg) toast(okMsg); return r; } catch (e) { toast(e.message, true); } };

function showLogin() { $('#login').classList.remove('hidden'); }
$('#loginForm').addEventListener('submit', async e => {
  e.preventDefault();
  const t = $('#tokenInput').value.trim();
  const r = await fetch('/api/meta', { headers: { Authorization: 'Bearer ' + t } });
  if (!r.ok) return toast('トークンが違います', true);
  document.cookie = 'keiba_token=' + encodeURIComponent(t) + '; path=/; SameSite=Strict';
  $('#login').classList.add('hidden'); start();
});

// ---------------------------------------------------------------- スキーマ
const APT = () => META.aptGrades;
const STAT_KEYS = [['speed', 'スピード'], ['stamina', 'スタミナ'], ['power', 'パワー'], ['wit', '賢さ'], ['flex', '柔軟']];
const APT_KEYS = [['turf', '芝'], ['dirt', 'ダート'], ['sprint', '短距離'], ['mile', 'マイル'], ['middle', '中距離'], ['long', '長距離'], ['nige', '逃げ'], ['senko', '先行'], ['sashi', '差し'], ['oikomi', '追込']];
const SCHEMA = {
  races: { title: 'レース', label: o => `${o.name}`, sub: o => `${o.grade} ${o.surface === 'TURF' ? '芝' : 'ダ'}${o.distance}`, blank: () => ({ id: '', name: '', grade: 'COND', venueType: 'LOCAL', venueId: '', surface: 'TURF', distance: 1600, ageRule: 'THREE_UP', sexRule: 'ALL', minWins: 0, maxWins: -1, minEarnings: 0, requiredTitles: [], requiredWins: [], onceInLifetime: false, setsSenior: false, prize: 3000, prizeShare: [0.6, 0.2, 0.1, 0.06, 0.04], entryFee: 0, minField: 8, maxField: 16, gloryTitle: '', winSkillPoints: 40, description: '', rainBias: -1, comLevel: 0, auto: false, autoIntervalMin: 30, debutOnly: false, requiredWinsNote: '' }),
    fields: () => [
      ['id', 'ID(英数字)', 'text'], ['name', 'レース名', 'text'], ['grade', 'グレード', 'enum', 'grades'], ['venueType', '開催区分(中央/地方/海外)', 'enum', 'venueTypes'],
      ['venueId', '開催競馬場ID(空=ローテーション任せ)', 'text'], ['surface', '馬場', 'enum', 'surfaces'], ['distance', '距離(m)', 'num'],
      ['ageRule', '年齢条件', 'enum', 'ageRules'], ['sexRule', '性別条件', 'enum', 'sexRules'], ['minWins', '最低勝利数', 'num'], ['maxWins', '最大勝利数(-1=無制限)', 'num'],
      ['minEarnings', '最低累計賞金(G)', 'num'], ['requiredTitles', '必要な称号ID', 'idsfree'], ['requiredWins', '必要な勝利レース(いずれか)', 'idsof', 'raceIds'],
      ['onceInLifetime', '馬生で一度きり', 'bool'], ['setsSenior', '出走すると古馬になる', 'bool'], ['prize', '賞金総額(G)', 'num'], ['prizeShare', '賞金配分(1〜5着)', 'numlist5'],
      ['entryFee', '登録料(G)', 'num'], ['minField', '最小頭数', 'num'], ['maxField', '最大頭数', 'num'], ['gloryTitle', '勝利時の栄光(称号名)', 'text'],
      ['jackpot', 'キャリーオーバー付き大型レース(的中者が出るまで積み立てが持ち越される)', 'bool'], ['jackpotSeed', '大型レース: 毎回の元手(G)', 'num'], ['jackpotType', '大型レース: 対象の券種(TRIFECTA=三連単 / TRIO=三連複 / EXACTA / QUINELLA / WIDE / WIN / PLACE)', 'text'],
      ['winSkillPoints', '勝利SP', 'num'], ['rainBias', '雨の傾向(0〜1、-1=競馬場任せ)', 'num', null, 0.05], ['comLevel', 'COM強さ(0=自動)', 'num'],
      ['auto', '自動処理レース(競馬場なし・結果だけ・別スケジュール)', 'bool'], ['autoIntervalMin', '自動レースの開催間隔(分)', 'num'], ['debutOnly', '新馬戦(未出走の馬だけ)', 'bool'], ['requiredWinsNote', '出走条件を満たさないとき表示する文', 'text'], ['description', '説明', 'textarea']] },
  stallions: { title: '種牡馬', label: o => o.name, sub: o => `${o.fee}G`, blank: () => ({ id: '', name: '', lineage: '', description: '', fee: 300, potential: { speed: 700, stamina: 700, power: 700, wit: 700, flex: 700 }, apt: Object.fromEntries(APT_KEYS.map(([k]) => [k, 'B'])), skills: [], wins: 8, g1Wins: 1, factors: [], ancestors: [] }),
    fields: () => [['id', 'ID', 'text'], ['name', '馬名', 'text'], ['lineage', '系統', 'text'], ['fee', '種付け料(G)', 'num'], ['wins', '勝利数', 'num'], ['g1Wins', 'G1勝利数', 'num'],
      ['potential', '素質(能力の上限の目安)', 'stats'], ['apt', '適性', 'apt'], ['temper', '気性', 'enum', 'tempers'], ['growth', '成長型', 'enum', 'growths'], ['skills', '保有スキル', 'idsof', 'skillIds'], ['description', '説明', 'textarea']] },
  cpu: { title: 'CPU馬', label: o => o.name, sub: o => o.nickname || '', blank: () => ({ id: '', name: '', description: '', nickname: '', stats: { speed: 600, stamina: 600, power: 600, wit: 600, flex: 600 }, apt: Object.fromEntries(APT_KEYS.map(([k]) => [k, 'B'])), style: 'SENKO', skills: [], silks: 0xCC3333, jockeyName: '', raceIds: [], chance: 1 }),
    fields: () => [['id', 'ID', 'text'], ['name', '馬名', 'text'], ['nickname', '異名', 'text'], ['style', '脚質', 'enum', 'styles'], ['temper', '気性', 'enum', 'tempers'], ['stats', '能力', 'stats'], ['apt', '適性', 'apt'],
      ['skills', 'スキル', 'idsof', 'skillIds'], ['silks', '勝負服の色', 'color'], ['jockeyName', '騎手名(空=自動)', 'text'], ['raceIds', '出走するレース(空=汎用)', 'idsof', 'raceIds'], ['chance', '出現確率(0〜1)', 'num', null, 0.05], ['description', '説明', 'textarea']] },
  titles: { title: '異名・称号', label: o => o.name, sub: o => o.kind, blank: () => ({ id: '', name: '', description: '', kind: 'WINS', threshold: 1, targets: [], rewardG: 0, rewardSkillPoints: 0, color: 0xFFD54A }),
    fields: () => [['id', 'ID', 'text'], ['name', '称号名', 'text'], ['kind', '獲得条件', 'enum', 'titleKinds'], ['threshold', '閾値(勝利数/賞金など)', 'num'],
      ['targets', '対象(レースID / グレード名)', 'idsfree'], ['rewardG', '報酬G', 'num'], ['rewardSkillPoints', '報酬SP', 'num'], ['color', '表示色', 'color'], ['description', '説明', 'textarea']] },
  crowns: { title: '三冠・栄光', label: o => o.name, sub: o => o.raceIds.length + 'レース', blank: () => ({ id: '', name: '', description: '', raceIds: [], titleName: '', rewardG: 50000, rewardSkillPoints: 100, hallOfFame: true }),
    fields: () => [['id', 'ID', 'text'], ['name', '名称(例: 三冠)', 'text'], ['titleName', '達成者の称号(例: 三冠馬)', 'text'], ['raceIds', '制覇すべきレース(全て勝つ)', 'idsof', 'raceIds'], ['rewardG', '報酬G', 'num'], ['rewardSkillPoints', '報酬SP', 'num'], ['hallOfFame', '殿堂入り(仔の素質に加点)', 'bool'], ['description', '説明', 'textarea']] },
  skills: { title: 'スキル', label: o => o.name, sub: o => o.rarity, blank: () => ({ id: '', name: '', description: '', rarity: 'NORMAL', cost: 100, precondition: '', condition: 'phase>=2', windowStart: 0, windowEnd: 1, cooldown: 0, effects: [{ type: 'TARGET_SPEED', value: 0.15, duration: 3, target: 'SELF', range: 0, count: 0 }] }),
    fields: () => [['id', 'ID', 'text'], ['name', 'スキル名', 'text'], ['rarity', 'レアリティ', 'enum', 'rarities'], ['cost', '必要SP', 'num'], ['precondition', '事前条件式(空=常に真)', 'expr'], ['condition', '発動条件式', 'expr'],
      ['windowStart', '発動範囲の開始(0〜1)', 'num', null, 0.05], ['windowEnd', '発動範囲の終了(0〜1)', 'num', null, 0.05], ['cooldown', 'クールダウン(秒)', 'num'], ['effects', '効果', 'effects'], ['description', '説明', 'textarea']] },
};

// ---------------------------------------------------------------- 入力部品
const grade = v => Object.assign({}, v);
function field(obj, [key, label, type, src, step]) {
  const wrap = h('div', {}, h('label', {}, label));
  const set = v => { obj[key] = v; };
  let ctl;
  if (type === 'text') ctl = h('input', { value: obj[key] ?? '', oninput: e => set(e.target.value) });
  else if (type === 'num') ctl = h('input', { type: 'number', step: step || 1, value: obj[key] ?? 0, oninput: e => set(parseFloat(e.target.value)) });
  else if (type === 'textarea') ctl = h('textarea', { oninput: e => set(e.target.value) }, obj[key] ?? '');
  else if (type === 'bool') { ctl = h('input', { type: 'checkbox', checked: !!obj[key], onchange: e => set(e.target.checked) }); }
  else if (type === 'enum') ctl = h('select', { onchange: e => set(e.target.value) }, META[src].map(o => h('option', { value: o, selected: obj[key] === o }, o)));
  else if (type === 'color') ctl = h('input', { type: 'color', value: '#' + (obj[key] >>> 0 & 0xFFFFFF).toString(16).padStart(6, '0'), oninput: e => set(parseInt(e.target.value.slice(1), 16)) });
  else if (type === 'numlist5') { ctl = h('div', { class: 'row' }, [0, 1, 2, 3, 4].map(i => h('input', { type: 'number', step: 0.01, value: obj[key][i] ?? 0, oninput: e => { obj[key][i] = parseFloat(e.target.value); } }))); }
  else if (type === 'stats') ctl = h('div', { class: 'row' }, STAT_KEYS.map(([k, l]) => h('div', {}, h('label', {}, l), h('input', { type: 'number', value: obj[key][k], oninput: e => { obj[key][k] = parseInt(e.target.value); } }))));
  else if (type === 'apt') ctl = h('div', { class: 'row' }, APT_KEYS.map(([k, l]) => h('div', {}, h('label', {}, l), h('select', { onchange: e => { obj[key][k] = e.target.value; } }, APT().map(g => h('option', { value: g, selected: obj[key][k] === g }, g))))));
  else if (type === 'idsof') ctl = chips(obj, key, META[src] || []);
  else if (type === 'idsfree') ctl = h('input', { value: (obj[key] || []).join(','), placeholder: 'カンマ区切り', oninput: e => set(e.target.value.split(',').map(s => s.trim()).filter(Boolean)) });
  else if (type === 'expr') { const msg = h('div', { class: 'hint' }); ctl = h('div', {}, h('input', { value: obj[key] ?? '', oninput: async e => { set(e.target.value); try { const r = await api('POST', 'skills-validate', { expr: e.target.value }); msg.textContent = '式OK'; msg.className = 'hint ok'; } catch (x) { msg.textContent = x.message; msg.className = 'hint err'; } } }), msg, exprHelp()); }
  else if (type === 'effects') ctl = effects(obj);
  wrap.append(ctl); return wrap;
}
function chips(obj, key, all) {
  const box = h('div', { class: 'chips' });
  const draw = () => { box.replaceChildren(...all.map(id => h('span', { class: 'chip' + (obj[key].includes(id) ? ' on' : ''), onclick: () => { const a = obj[key]; const i = a.indexOf(id); i < 0 ? a.push(id) : a.splice(i, 1); draw(); } }, id))); };
  draw(); return box;
}
function exprHelp() {
  const d = h('details', {}, h('summary', { class: 'hint' }, '使える変数・書き方'), h('div', { class: 'hint' }, '演算子: == != < <= > >= && || ! ( ) + - * /  定数: ' + META.exprConstants.join(' ')),
    h('table', {}, META.exprVars.map(v => h('tr', {}, h('td', {}, h('code', {}, v.name)), h('td', {}, v.desc)))));
  return d;
}
function effects(obj) {
  const box = h('div', {});
  const draw = () => {
    box.replaceChildren(...obj.effects.map((e, i) => h('div', { class: 'card' },
      h('div', { class: 'row' },
        h('div', {}, h('label', {}, '種類'), h('select', { onchange: x => e.type = x.target.value }, META.effectTypes.map(t => h('option', { value: t, selected: e.type === t }, t)))),
        h('div', {}, h('label', {}, '値'), h('input', { type: 'number', step: 0.01, value: e.value, oninput: x => e.value = parseFloat(x.target.value) })),
        h('div', {}, h('label', {}, '持続(秒)'), h('input', { type: 'number', step: 0.5, value: e.duration, oninput: x => e.duration = parseFloat(x.target.value) })),
        h('div', {}, h('label', {}, '対象'), h('select', { onchange: x => e.target = x.target.value }, META.targetKinds.map(t => h('option', { value: t, selected: e.target === t }, t)))),
        h('div', {}, h('label', {}, '範囲(m)'), h('input', { type: 'number', value: e.range, oninput: x => e.range = parseFloat(x.target.value) })),
        h('div', {}, h('label', {}, '頭数'), h('input', { type: 'number', value: e.count, oninput: x => e.count = parseInt(x.target.value) }))),
      h('div', { class: 'bar' }, h('button', { class: 'danger', onclick: () => { obj.effects.splice(i, 1); draw(); } }, '効果を削除')))),
      h('button', { class: 'ghost', onclick: () => { obj.effects.push({ type: 'TARGET_SPEED', value: 0.1, duration: 3, target: 'SELF', range: 0, count: 0 }); draw(); } }, '+ 効果を追加'));
  };
  draw(); return box;
}

// ---------------------------------------------------------------- 一覧+編集
async function renderCollection(name) {
  const sc = SCHEMA[name];
  const items = (await api('GET', name)).items;
  const root = h('div', { class: 'split' });
  const list = h('div', { class: 'card list' });
  const editor = h('div', { class: 'card' });
  let current = null, isNew = false;
  const open = (o, nw) => { current = JSON.parse(JSON.stringify(o)); isNew = nw; drawEditor(); drawList(); };
  const drawList = () => list.replaceChildren(h('button', { class: 'primary', onclick: () => open(sc.blank(), true) }, '+ 新規作成'), h('div', { style: 'height:8px' }),
    ...items.map(o => h('div', { class: 'it' + (current && current.id === o.id ? ' on' : ''), onclick: () => open(o, false) }, h('span', {}, sc.label(o)), h('small', {}, sc.sub(o)))));
  const drawEditor = () => {
    if (!current) { editor.replaceChildren(h('h2', {}, sc.title), h('p', { class: 'hint' }, '左の一覧から選ぶか、新規作成してください。')); return; }
    const kids = [h('h2', {}, sc.title + (isNew ? '(新規)' : ' / ' + current.id)), h('div', { class: 'row' }, sc.fields().filter(f => !['textarea', 'stats', 'apt', 'idsof', 'idsfree', 'effects', 'expr', 'numlist5'].includes(f[2])).map(f => field(current, f)))];
    for (const f of sc.fields().filter(f => ['stats', 'apt', 'idsof', 'idsfree', 'numlist5', 'expr', 'effects', 'textarea'].includes(f[2]))) kids.push(field(current, f));
    const out = h('div', { class: 'hint' });
    kids.push(h('div', { class: 'bar' },
      h('button', { class: 'primary', onclick: async () => { const r = await call(() => api('PUT', name + '/' + encodeURIComponent(current.id), current), '保存しました'); if (r) { const i = items.findIndex(x => x.id === current.id); if (i < 0) items.push(r.item); else items[i] = r.item; isNew = false; drawList(); } } }, '保存'),
      !isNew && h('button', { class: 'danger', onclick: async () => { if (!confirm(current.id + ' を削除しますか?')) return; if (await call(() => api('DELETE', name + '/' + encodeURIComponent(current.id)), '削除しました')) { items.splice(items.findIndex(x => x.id === current.id), 1); current = null; drawList(); drawEditor(); } } }, '削除'),
      name === 'races' && h('button', { class: 'ghost', onclick: async () => { out.textContent = '計算中…'; const r = await call(() => api('POST', 'races/' + encodeURIComponent(current.id || 'tmp') + '/preview', Object.assign({}, current, { seed: Date.now() }))); if (r) out.replaceChildren(h('div', {}, `試走: コース ${r.courseName} / 勝ちタイム ${r.winnerTime.toFixed(1)}秒`), h('table', {}, r.order.slice(0, 8).map(o => h('tr', {}, h('td', {}, o.rank), h('td', {}, o.number), h('td', {}, o.name), h('td', {}, o.style), h('td', {}, o.time.toFixed(1)))))); } }, 'COM馬で試走'),
      out));
    editor.replaceChildren(...kids);
  };
  drawList(); drawEditor(); root.append(list, editor); return root;
}

// ---------------------------------------------------------------- ダッシュボード / 競馬場 / 設定
const fmt = ms => { const s = Math.ceil(ms / 1000); return Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0'); };
async function renderDashboard() {
  const sc = await api('GET', 'schedule');
  const root = h('div', {});
  for (const v of sc.venues) {
    root.append(h('div', { class: 'card' }, h('h2', {}, `${v.name} `, h('span', { class: 'tag' }, v.type), v.generated ? h('span', { class: 'tag' }, '建設済み') : h('span', { class: 'tag' }, '未建設')),
      h('h3', {}, '進行中'),
      v.active.length ? h('table', {}, v.active.map(a => h('tr', {}, h('td', {}, a.name), h('td', {}, a.stateLabel), h('td', {}, fmt(a.remainingMs)), h('td', {}, `参加 ${a.players}人(計${a.entries}頭)`)))) : h('p', { class: 'hint' }, 'なし'),
      h('h3', {}, 'ローテーション(ドラッグで並べ替え → 保存)'), rotation(v, sc)));
  }
  if (!sc.venues.length) root.append(h('div', { class: 'card' }, '競馬場がありません。「競馬場」タブでテンプレートから作成してください。'));
  return root;
}
function rotation(v) {
  let rot = v.rotation.slice();
  const box = h('div', { class: 'rot' });
  let drag = null;
  const draw = () => {
    box.replaceChildren(...rot.map((id, i) => {
      const it = h('div', { class: 'ri' + (i === v.cursor ? ' cur' : ''), draggable: 'true' }, h('span', {}, i + 1), h('b', {}, (META.races && META.races[id]) || id), h('small', { class: 'hint' }, id),
        h('span', { style: 'margin-left:auto' }, h('button', { class: 'danger', onclick: () => { rot.splice(i, 1); draw(); } }, '×')));
      it.addEventListener('dragstart', () => { drag = i; it.classList.add('drag'); }); it.addEventListener('dragend', () => it.classList.remove('drag'));
      it.addEventListener('dragover', e => e.preventDefault());
      it.addEventListener('drop', e => { e.preventDefault(); if (drag == null || drag === i) return; const [m] = rot.splice(drag, 1); rot.splice(i, 0, m); drag = null; draw(); });
      return it;
    }));
  };
  const sel = h('select', {}, META.raceIds.map(id => h('option', { value: id }, id)));
  draw();
  return h('div', {}, box, h('div', { class: 'bar' }, sel, h('button', { class: 'ghost', onclick: () => { rot.push(sel.value); draw(); } }, '+ 追加'),
    h('button', { class: 'primary', onclick: () => call(() => api('POST', 'venue-rotation', { venueId: v.id, rotation: rot }), 'ローテーションを保存しました(先頭から再開)') }, '保存')));
}
async function renderVenues() {
  const items = (await api('GET', 'venues')).items;
  const root = h('div', {});
  const idIn = h('input', { placeholder: '新しい競馬場ID(英数字)' }), nmIn = h('input', { placeholder: '表示名(空=テンプレ名)' });
  const sel = h('select', {}, META.templates.map(t => h('option', { value: t.id }, `${t.name} [${t.type}] 芝${t.turf}m/ダ${t.dirt}m`)));
  root.append(h('div', { class: 'card' }, h('h2', {}, '競馬場の追加'), h('p', { class: 'hint' }, '実在競馬場風のテンプレートから競馬場データを作ります(寸法は概算)。ワールドへの建設はゲーム内で /keiba venue generate <ID> here を実行します。'),
    h('div', { class: 'row' }, h('div', {}, h('label', {}, 'テンプレート'), sel), h('div', {}, h('label', {}, 'ID'), idIn), h('div', {}, h('label', {}, '名前'), nmIn)),
    h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => { const r = await call(() => api('POST', 'venue-from-template', { templateId: sel.value, id: idIn.value, name: nmIn.value })); if (r) { toast(r.message); go('venues'); } } }, '作成'))));
  for (const v of items) root.append(h('div', { class: 'card' }, h('h2', {}, `${v.name} (${v.id})`), h('div', { class: 'hint' }, `${v.type} / テンプレ ${v.templateId} / 位置 ${v.origin && v.origin.length ? v.origin.join(',') : '未建設'} / 雨傾向 ${v.rainBias}`),
    h('div', { class: 'bar' }, h('label', {}, h('input', { type: 'checkbox', checked: v.enabled, onchange: e => { v.enabled = e.target.checked; call(() => api('PUT', 'venues/' + v.id, v), '更新しました'); } }), ' 開催する'),
      h('button', { class: 'danger', onclick: async () => { if (confirm(v.id + ' を削除しますか?(建物は残ります)') && await call(() => api('DELETE', 'venues/' + v.id), '削除しました')) go('venues'); } }, '削除'))));
  return root;
}
async function renderSettings() {
  const t = await api('GET', 'timing');
  const labels = { registration: '出走登録受付', prep: '出走表確定', transfer: '競馬場へ輸送', stable: '厩舎入り', paddock: 'パドック', gate: 'ゲート入り', result: '結果発表', back: '牧場へ帰還', betOpenDelay: '馬券発売の開始(出走表確定からの遅れ)', betCloseLead: '馬券の締切(発走の何秒前・0=ゲート入りと同時)', lookAhead: '出走登録を受け付けるレース数(先のレースまで)' };
  const root = h('div', { class: 'card' }, h('h2', {}, '開催タイミング(秒)'), h('p', { class: 'hint' }, 'レース本体の時間はタイム(約2分)+余白です。変更は保存され、再起動しても残ります(次の段階から反映)。馬券の発売開始・締切は、準備が始まる時刻と発走時刻を基準にします。このほかの進行の数値(休み・余白・登録の上限など)は「取引の設定」の「レース進行・馬券」にあります。'));
  const row = h('div', { class: 'row' });
  for (const k of Object.keys(labels)) row.append(h('div', {}, h('label', {}, labels[k]), h('input', { type: 'number', value: t[k], oninput: e => t[k] = parseInt(e.target.value) })));
  root.append(row, h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: () => call(() => api('PUT', 'timing', t), '保存しました') }, '保存')));
  const w = h('div', { class: 'card' }, h('h2', {}, 'ウォレット(サポート用)'));
  const u = h('input', { placeholder: 'プレイヤーUUID' }), a = h('input', { type: 'number', placeholder: '付与額(G)' }), out = h('div', { class: 'hint' });
  w.append(h('div', { class: 'row' }, h('div', {}, h('label', {}, 'UUID'), u), h('div', {}, h('label', {}, '付与額'), a)),
    h('div', { class: 'bar' }, h('button', { class: 'ghost', onclick: async () => { const r = await call(() => api('GET', 'wallet/' + u.value)); if (r) out.textContent = '残高 ' + r.balance + 'G'; } }, '残高確認'),
      h('button', { class: 'primary', onclick: async () => { const r = await call(() => api('POST', 'wallet/' + u.value, { amount: parseInt(a.value) })); if (r) out.textContent = '残高 ' + r.balance + 'G'; } }, '付与'), out));
  return h('div', {}, root, w);
}


// ---------------------------------------------------------------- 馬(閲覧・編集)
const TEMPER = { FIERCE: '激しい', NORMAL: '普通', CALM: '穏やか' }, GROWTH = { EARLY: '早熟', SEMI_EARLY: '早め', NORMAL: '普通', SEMI_LATE: '遅め', LATE: '晩成' };
const yen = n => (n ?? 0).toLocaleString() + 'G';
const dt = ms => ms ? new Date(ms).toLocaleString('ja-JP') : '-';
async function renderHorses() {
  const items = (await api('GET', 'horses')).items;
  const root = h('div', { class: 'split' });
  const list = h('div', { class: 'card list' }), editor = h('div', { class: 'card' });
  let q = '', current = null;
  const search = h('input', { placeholder: '馬名・馬主で検索', oninput: e => { q = e.target.value; drawList(); } });
  const drawList = () => list.replaceChildren(search, h('div', { style: 'height:8px' }),
    ...items.filter(o => !q || (o.name + o.owner).includes(q)).map(o => h('div', { class: 'it' + (current && current.id === o.id ? ' on' : ''), onclick: () => open(o.id) },
      h('span', {}, (o.hallOfFame ? '🏆 ' : '') + o.name), h('small', {}, `${o.owner || '-'} ${o.wins}勝/${o.runs}戦`))));
  const open = async id => { current = await call(() => api('GET', 'horses/' + encodeURIComponent(id))); drawList(); drawEditor(); };
  const drawEditor = () => {
    if (!current) { editor.replaceChildren(h('h2', {}, '馬'), h('p', { class: 'hint' }, '左の一覧から馬を選んでください。能力・気性・成長型・疲労・所有者などを編集できます。')); return; }
    const c = current;
    const num = (k, l, step) => h('div', {}, h('label', {}, l), h('input', { type: 'number', step: step || 1, value: c[k] ?? 0, oninput: e => { c[k] = parseFloat(e.target.value); } }));
    const sel = (k, l, opts, lab) => h('div', {}, h('label', {}, l), h('select', { onchange: e => { c[k] = e.target.value; } }, opts.map(o => h('option', { value: o, selected: c[k] === o }, lab ? lab[o] || o : o))));
    const txt = (k, l) => h('div', {}, h('label', {}, l), h('input', { value: c[k] ?? '', oninput: e => { c[k] = e.target.value; } }));
    const bool = (k, l) => h('div', {}, h('label', {}, l), h('input', { type: 'checkbox', checked: !!c[k], onchange: e => { c[k] = e.target.checked; } }));
    const stats = k => h('div', { class: 'row' }, STAT_KEYS.map(([s, l]) => h('div', {}, h('label', {}, l), h('input', { type: 'number', value: c[k][s], oninput: e => { c[k][s] = parseInt(e.target.value); } }))));
    editor.replaceChildren(
      h('h2', {}, c.name + (c.hallOfFame ? ' 🏆殿堂入り' : '')),
      h('div', { class: 'hint' }, `${c.id} / 気性: ${c.temperLabel} / 成長型: ${c.growthLabel} / 近交係数 ${(c.inbreedF || 0).toFixed(3)}${c.bloodNote ? ' / ' + c.bloodNote : ''}`),
      h('div', { class: 'row' }, txt('name', '馬名'), txt('nickname', '異名'), sel('sex', '性別', META.sexes), sel('style', '脚質', META.styles),
        sel('temper', '気性', META.tempers, TEMPER), sel('growth', '成長型', META.growths, GROWTH), txt('ownerUuid', '所有者UUID'), txt('ownerName', '所有者名')),
      h('h3', {}, '能力'), stats('stats'), h('h3', {}, '素質(上限)'), stats('potential'),
      h('h3', {}, '状態'), h('div', { class: 'row' }, num('fatigue', '疲労(0-100)'), num('mood', 'やる気(-2〜2)'), num('health', '健康(0-100)'), num('frailty', '虚弱度', 0.05), num('skillPoints', 'スキルポイント'),
        num('lifespan', '寿命(歳・0=標準24〜30)', 0.5), bool('deceased', '死亡'), bool('retired', '引退'), bool('studAvailable', '種付け公開'), num('studFee', '種付け料(G)'), bool('hallOfFame', '殿堂入り'), bool('clearInjury', '怪我を治す')),
      h('h3', {}, '戦績'), h('div', { class: 'row' }, num('runs', '出走'), num('wins', '勝利'), num('seconds', '2着'), num('thirds', '3着'), num('g1Wins', 'G1勝利'), num('earnings', '賞金(G)'), num('offspringWins', '産駒の勝利'), num('offspringG1', '産駒のG1勝利')),
      h('h3', {}, '適性'), h('div', { class: 'row' }, APT_KEYS.map(([k, l]) => h('div', {}, h('label', {}, l), h('select', { onchange: e => { c.apt[k] = e.target.value; } }, APT().map(g => h('option', { value: g, selected: c.apt[k] === g }, g)))))),
      h('h3', {}, '因子(青=能力 赤=適性 緑=スキル 白=勝利実績)'), h('div', { class: 'chips' }, (c.factorLabels || []).map(f => h('span', { class: 'chip on' }, `${f.label} ★${f.stars}`))),
      h('h3', {}, '血統'), h('div', { class: 'hint' }, `父: ${c.sireName || '-'} / 母: ${c.damName || '-'} / 父父: ${(c.pedNames || [])[3] || '-'} 母父: ${(c.pedNames || [])[4] || '-'}`),
      h('div', { class: 'bar' },
        h('button', { class: 'primary', onclick: async () => { const r = await call(() => api('PUT', 'horses/' + encodeURIComponent(c.id), c), '保存しました'); if (r) { current = r; const i = items.findIndex(x => x.id === c.id); if (i >= 0) Object.assign(items[i], { name: r.name, owner: r.ownerName, wins: r.wins, runs: r.runs }); drawList(); drawEditor(); } } }, '保存'),
        h('button', { class: 'danger', onclick: async () => { if (!confirm(c.name + ' を削除しますか?')) return; if (await call(() => api('DELETE', 'horses/' + encodeURIComponent(c.id)), '削除しました')) { items.splice(items.findIndex(x => x.id === c.id), 1); current = null; drawList(); drawEditor(); } } }, '削除')));
  };
  drawList(); drawEditor(); root.append(list, editor); return root;
}

// ---------------------------------------------------------------- プレイヤー(所持金・牧場・馬券)
async function renderPlayers() {
  const items = (await api('GET', 'players')).items;
  const root = h('div', { class: 'split' });
  const list = h('div', { class: 'card list' }), detail = h('div', { class: 'card' });
  let current = null;
  const drawList = () => list.replaceChildren(...items.map(o => h('div', { class: 'it' + (current && current.uuid === o.uuid ? ' on' : ''), onclick: () => open(o.uuid) }, h('span', {}, o.name), h('small', {}, `${yen(o.balance)} / 馬${o.horses}頭 / 馬券${o.tickets}枚`))));
  const open = async uuid => { current = await call(() => api('GET', 'players/' + encodeURIComponent(uuid))); drawList(); drawDetail(); };
  const drawDetail = () => {
    if (!current) { detail.replaceChildren(h('h2', {}, 'プレイヤー'), h('p', { class: 'hint' }, '左の一覧からプレイヤーを選んでください。所持金・牧場施設・購入した馬券を確認/編集できます。')); return; }
    const c = current;
    const bal = h('input', { type: 'number', value: c.balance });
    const farm = {};
    const fr = h('div', { class: 'row' }, Object.entries(c.farm).map(([k, f]) => h('div', {}, h('label', {}, `${f.label}(次の費用 ${f.upgradeCost < 0 ? '最大' : yen(f.upgradeCost)})`),
      h('input', { type: 'number', min: 1, max: 5, value: f.level, oninput: e => { farm[k] = parseInt(e.target.value); } }))));
    const hit = c.settledCount ? Math.round(100 * c.hitCount / c.settledCount) : 0;
    detail.replaceChildren(
      h('h2', {}, c.name), h('div', { class: 'hint' }, c.uuid),
      h('h3', {}, '所持金'), h('div', { class: 'bar' }, bal, h('button', { class: 'primary', onclick: async () => { const r = await call(() => api('PUT', 'players/' + c.uuid, { balance: parseInt(bal.value) }), '所持金を更新しました'); if (r) { current = r; const it = items.find(x => x.uuid === c.uuid); if (it) it.balance = r.balance; drawList(); drawDetail(); } } }, '設定')),
      h('h3', {}, 'マイページ(Web)'), h('div', { class: 'bar' }, h('span', { class: 'hint' }, 'ID は Minecraft ユーザー名 /mypage'.replace(' /mypage', '') + ': ' + c.name), h('button', { onclick: async () => { if (!confirm('パスワードを再発行します。いまのパスワードは使えなくなります。')) return; const r = await call(() => api('POST', 'accounts/' + encodeURIComponent(c.uuid), { name: c.name })); if (r) prompt('新しいパスワード(この画面でしか表示されません。本人に伝えてください)\nID: ' + r.name, r.password); } }, 'パスワードを再発行')),
      h('h3', {}, '牧場施設のレベル(1〜5)'), fr,
      h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => { const r = await call(() => api('PUT', 'players/' + c.uuid, { farm }), '施設を更新しました'); if (r) { current = r; drawDetail(); } } }, '施設を保存')),
      h('h3', {}, `馬(${c.horses.length}頭)`), h('table', {}, c.horses.map(x => h('tr', {}, h('td', {}, (x.hallOfFame ? '🏆' : '') + x.name), h('td', {}, x.sex), h('td', {}, `${x.wins}勝/${x.runs}戦 G1:${x.g1Wins}`), h('td', {}, yen(x.earnings)), h('td', {}, `${x.temper}/${x.growth}`), h('td', {}, x.retired ? '引退' : '現役')))),
      h('h3', {}, `馬券(${c.ticketCount}枚) 購入額 ${yen(c.totalBet)} / 払戻 ${yen(c.totalPayout)} / 的中 ${c.hitCount}/${c.settledCount}(${hit}%)`),
      h('table', {}, c.tickets.slice(0, 100).map(t => h('tr', {}, h('td', {}, dt(t.created)), h('td', {}, t.raceName || t.race), h('td', {}, t.label), h('td', {}, yen(t.amount)), h('td', {}, t.settled ? (t.payout > 0 ? '的中 ' + yen(t.payout) : 'ハズレ') : '結果待ち')))));
  };
  drawList(); drawDetail(); root.append(list, detail);
  if (window.__playerJump) { const u = window.__playerJump; window.__playerJump = ''; open(u); }
  return root;
}

// ---------------------------------------------------------------- 自動レース
async function renderAuto() {
  const d = await api('GET', 'auto-races');
  const root = h('div', {});
  root.append(h('div', { class: 'card' }, h('h2', {}, '自動処理レース'),
    h('p', { class: 'hint' }, '競馬場も演出もなく、締め切りになると計算して結果だけが出るレースです。通常の競馬場のレースとは別のスケジュールで動きます。レース定義の「自動処理レース」にチェックを入れると追加できます。' + (d.running ? '' : '(この環境では自動レースが動いていません)')),
    h('table', {}, h('tr', {}, h('th', {}, 'レース'), h('th', {}, '締め切りまで'), h('th', {}, '登録(プレイヤー馬)')),
      ...d.open.map(o => h('tr', {}, h('td', {}, o.name), h('td', {}, Math.floor(o.remainingMs / 60000) + '分' + Math.floor(o.remainingMs / 1000 % 60) + '秒'), h('td', {}, o.players + '頭'))))));
  root.append(h('div', { class: 'card' }, h('h3', {}, '最近の結果'),
    ...(d.results.length ? d.results.slice(0, 20).map(r => h('div', {}, h('b', {}, `${r.name} `), h('span', { class: 'hint' }, dt(r.closeMs) + ' ' + r.field + '頭'),
      h('div', {}, r.order.slice(0, 3).map(o => `${o.rank}着 ${o.name}(${o.owner})`).join(' / ')))) : [h('p', { class: 'hint' }, 'まだ結果がありません')])));
  return root;
}

// ---------------------------------------------------------------- ランキング・殿堂
async function renderRankings() {
  const r = await api('GET', 'rankings?limit=20');
  const horseTable = (rows, cols) => h('table', {}, h('tr', {}, cols.map(c => h('th', {}, c[0]))), rows.map((x, i) => h('tr', {}, h('td', {}, i + 1), cols.map(c => h('td', {}, c[1](x))))));
  const sireCols = [['馬名', x => x.name], ['馬主', x => x.owner], ['産駒G1', x => x.offspringG1], ['産駒勝利', x => x.offspringWins], ['種付け', x => x.studCount], ['種付け料', x => yen(x.studFee)]];
  const horseCols = [['馬名', x => (x.hallOfFame ? '🏆' : '') + x.name], ['馬主', x => x.owner], ['賞金', x => yen(x.earnings)], ['勝利', x => x.wins + '/' + x.runs], ['G1', x => x.g1Wins]];
  return h('div', {},
    h('div', { class: 'card' }, h('h2', {}, '殿堂'), h('p', { class: 'hint' }, '引退した馬が、G1 2勝以上・通算10勝以上・賞金10万G以上・産駒のG1が3勝以上のいずれかを満たすと殿堂入りします。'),
      r.hallOfFame.length ? horseTable(r.hallOfFame, [['馬名', x => x.name], ['馬主', x => x.owner], ['G1', x => x.g1Wins], ['勝利', x => x.wins], ['賞金', x => yen(x.earnings)], ['産駒G1', x => x.offspringG1]]) : h('p', { class: 'hint' }, 'まだいません'),
      h('div', { class: 'bar' }, h('button', { class: 'ghost', onclick: async () => { const x = await call(() => api('POST', 'hall-induct', {})); if (x) { toast(x.inducted + '頭を殿堂入りにしました'); go('rankings'); } } }, '条件を満たす引退馬を殿堂入りにする'))),
    h('div', { class: 'card' }, h('h2', {}, 'リーディングサイアー(種牡馬)'), r.sires.length ? horseTable(r.sires, sireCols) : h('p', { class: 'hint' }, 'まだいません')),
    h('div', { class: 'card' }, h('h2', {}, 'リーディング繁殖牝馬'), r.broodmares.length ? horseTable(r.broodmares, sireCols) : h('p', { class: 'hint' }, 'まだいません')),
    h('div', { class: 'card' }, h('h2', {}, '賞金ランキング(馬)'), horseTable(r.horses, horseCols)),
    h('div', { class: 'card' }, h('h2', {}, 'リーディングオーナー'), horseTable(r.owners, [['馬主', x => x.owner], ['賞金', x => yen(x.earnings)], ['勝利', x => x.wins], ['G1', x => x.g1Wins], ['所有馬', x => x.horses]])));
}


// ---------------------------------------------------------------- KPI
let kpiSub = 'summary', kpiDays = 14, kpiOpen = null;
const KPI_SUBS = [['summary', '概要'], ['ops', '営業'], ['retention', '定着'], ['economy', '経済'], ['rstats', 'レース分析'], ['users', 'ユーザー'], ['events', '行動ログ'], ['races', 'レース記録'], ['casino', 'カジノ'], ['bank', '銀行'], ['train', '訓練ミニゲーム'], ['settings', '保存・出力']];
const n0 = x => (x || 0).toLocaleString('ja-JP');
const mins = ms => ms >= 3600000 ? Math.floor(ms / 3600000) + '時間' + Math.floor(ms % 3600000 / 60000) + '分' : Math.round(ms / 60000) + '分';
const kdt = ms => ms ? new Date(ms).toLocaleString('ja-JP', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' }) : '-';

/** 日ごとの棒グラフ(SVG)。値は <title> でも読める。 */
function barChart(rows, get, label, color = '#e3b64f', fmt = n0) {
  const W = 640, H = 150, pad = 26, max = Math.max(1, ...rows.map(get)), bw = (W - pad) / rows.length;
  const NS = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(NS, 'svg');
  svg.setAttribute('viewBox', `0 0 ${W} ${H + 18}`); svg.setAttribute('role', 'img'); svg.setAttribute('aria-label', label); svg.style.width = '100%';
  const add = (tag, a, txt) => { const e = document.createElementNS(NS, tag); for (const k in a) e.setAttribute(k, a[k]); if (txt != null) e.textContent = txt; svg.append(e); return e; };
  add('line', { x1: pad, x2: W, y1: H, y2: H, stroke: '#2b3a31' });
  add('text', { x: 0, y: 10, fill: '#8aa090', 'font-size': 10 }, fmt(max));
  rows.forEach((r, i) => {
    const v = get(r), bh = Math.round((H - 14) * v / max), x = pad + i * bw;
    const b = add('rect', { x: x + 2, y: H - bh, width: Math.max(2, bw - 4), height: bh, fill: color, rx: 2 });
    b.append(Object.assign(document.createElementNS(NS, 'title'), { textContent: `${r.day.slice(4, 6)}/${r.day.slice(6)}: ${fmt(v)}` }));
    if (rows.length <= 16 || i % Math.ceil(rows.length / 12) === 0) add('text', { x: x + bw / 2, y: H + 13, 'text-anchor': 'middle', fill: '#8aa090', 'font-size': 9 }, r.day.slice(6));
  });
  return svg;
}
const kTile = (label, val, note) => h('div', { class: 'card', style: 'margin:0;padding:12px' }, h('div', { class: 'hint' }, label), h('div', { style: 'font-size:24px;font-weight:700;color:var(--gold)' }, val), note ? h('div', { class: 'hint' }, note) : null);
const kGrid = (...tiles) => h('div', { style: 'display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:10px;margin-bottom:16px' }, tiles);
const dl = (kind, days) => h('a', { class: 'ghost', style: 'padding:7px 12px;border:1px solid var(--line);border-radius:8px;text-decoration:none;color:var(--text)', href: `/api/kpi/export?kind=${kind}` + (days ? '&days=' + days : ''), download: '' }, 'CSV: ' + ({ events: '行動ログ', users: 'ユーザー', days: '日次集計', races: 'レース' })[kind]);

async function renderKpi() {
  const root = h('div', {});
  root.append(h('div', { class: 'bar', style: 'margin:0 0 14px' }, KPI_SUBS.map(([k, l]) => h('button', { class: k === kpiSub ? '' : 'ghost', onclick: () => { kpiSub = k; kpiOpen = null; go('kpi'); } }, l))));
  const fn = { summary: kpiSummary, ops: kpiOps, retention: kpiRetention, economy: kpiEconomy, rstats: kpiRaceStats, users: kpiUsers, events: kpiEvents, races: kpiRaces, casino: kpiCasino, bank: kpiBank, train: kpiTrain, settings: kpiSettings }[kpiSub];
  root.append(await fn());
  return root;
}

async function kpiSummary() {
  const s = await api('GET', 'kpi/summary?days=' + kpiDays);
  const t = s.today, c = s.totals, sm = s.sumTotals, L = s.live;
  const wrap = h('div', {});
  wrap.append(h('div', { class: 'bar', style: 'margin:0 0 12px' }, [7, 14, 30, 90].map(d => h('button', { class: d === kpiDays ? '' : 'ghost', onclick: () => { kpiDays = d; go('kpi'); } }, d + '日'))));
  wrap.append(kGrid(kTile('今日のアクティブ', n0(t.active) + '人', '新規 ' + n0(t.newUsers) + '人'), kTile('今日の行動', n0(Object.entries(t.counts).filter(([k]) => !['web_view', 'leave', 'race_finish', 'login_fail'].includes(k)).reduce((a, [, v]) => a + v, 0)) + '回'),
    kTile('今日の馬券購入', n0(t.sums.bet || 0) + 'G', '払戻 ' + n0(t.sums.payout || 0) + 'G'), kTile(s.days + '日間のユニーク', n0(s.periodActive) + '人'), kTile('1時間以内に動いた人', n0(L.activeLastHour) + '人', '記録のあるユーザー ' + n0(L.trackedUsers) + '人')));
  const chart = (title, node, hint) => h('div', { class: 'card' }, h('h3', {}, title), hint ? h('p', { class: 'hint' }, hint) : null, node);
  const ser = s.series;
  wrap.append(h('div', { style: 'display:grid;grid-template-columns:repeat(auto-fit,minmax(340px,1fr));gap:16px' },
    chart('アクティブユーザー(日)', barChart(ser, r => r.active, 'アクティブユーザー', '#5fb88a'), '1日に何か1つでも行動した人数'),
    chart('新規ユーザー(日)', barChart(ser, r => r.newUsers, '新規ユーザー', '#7aa8e0')),
    chart('前日から続けて来た人', barChart(ser, r => r.returning, '継続ユーザー', '#c98bd8'), '前の日もアクティブだった人数。前日のアクティブ数に対する割合は下の表'),
    chart('育成の行動(訓練・エサ・放牧・獣医)', barChart(ser, r => ['train', 'feed', 'rest', 'vet'].reduce((a, k) => a + (r.counts[k] || 0), 0), '育成の行動', '#e3b64f')),
    chart('馬券の購入額(G)', barChart(ser, r => r.sums.bet || 0, '馬券の購入額', '#e3b64f')),
    chart('払戻額(G)', barChart(ser, r => r.sums.payout || 0, '払戻額', '#5fb88a'), '購入額より払戻が大きい日が続くと、お金が増えすぎています')));
  const rate = ser.filter(r => r.prevActive > 0).map(r => `${r.day.slice(4, 6)}/${r.day.slice(6)} ${Math.round(100 * r.returning / r.prevActive)}%`).join('  ');
  if (rate) wrap.append(h('p', { class: 'hint' }, '前日からの継続率: ' + rate));
  const f = s.funnel, fmax = Math.max(1, f.users);
  const frow = (l, v) => h('div', { style: 'display:flex;align-items:center;gap:8px;margin:5px 0' }, h('div', { style: 'width:150px' }, l), h('div', { style: `height:16px;border-radius:4px;background:var(--gold);width:${Math.max(2, 100 * v / fmax * 0.6)}%` }), h('b', {}, n0(v) + '人(' + Math.round(100 * v / fmax) + '%)'));
  wrap.append(h('div', { class: 'card' }, h('h3', {}, 'ユーザーの進み具合(これまで全期間)'), h('p', { class: 'hint' }, '記録のあるユーザーのうち、各行動を一度でもした人。どこで離れているかの目安です。'),
    frow('記録されたユーザー', f.users), frow('Webにログインした', f.web), frow('訓練・エサをした', f.trained), frow('レースに出走させた', f.entered), frow('馬券を買った', f.bet), frow('的中した', f.won), frow('種付けをした', f.bred)));
  wrap.append(h('div', { class: 'card' }, h('h3', {}, 'ゲームの現状'), kGrid(kTile('生きている馬', n0(L.horsesAlive) + '頭', `現役 ${n0(L.racing)} / 引退 ${n0(L.retired)}`), kTile('亡くなった馬', n0(L.horsesDead) + '頭'), kTile('妊娠中', n0(L.pregnant) + '頭', '公開中の種牡馬 ' + n0(L.studsPublic) + '頭'),
    kTile('流通しているお金', n0(L.moneyTotal) + 'G', '財布 ' + n0(L.wallets) + '人分'), kTile('Webアカウント', n0(L.accounts) + '人'))));
  const types = s.types;
  wrap.append(h('div', { class: 'card' }, h('h3', {}, `行動の内訳(${s.days}日間)`), h('table', {}, h('tr', {}, h('th', {}, '行動'), h('th', {}, '回数'), h('th', {}, '金額・数量の合計')),
    ...Object.keys(c).sort((a, b) => c[b] - c[a]).map(k => h('tr', {}, h('td', {}, types[k] || k), h('td', {}, n0(c[k])), h('td', {}, sm[k] ? n0(sm[k]) + (k === 'leave' ? '' : '') : ''))))));
  return wrap;
}


// ---- KPI: 営業・定着・経済・レース分析
/** お金を「1億2,345万G」の形で。 */
const kMoney = n => { n = Math.round(n || 0); const a = Math.abs(n), sg = n < 0 ? '-' : ''; if (a >= 1e8) { const o = Math.floor(a / 1e8), m = Math.floor(a % 1e8 / 1e4); return sg + o.toLocaleString('ja-JP') + '億' + (m ? m.toLocaleString('ja-JP') + '万' : '') + 'G'; } if (a >= 1e4) return sg + Math.floor(a / 1e4).toLocaleString('ja-JP') + '万' + (a % 1e4 ? (a % 1e4).toLocaleString('ja-JP') : '') + 'G'; return sg + a.toLocaleString('ja-JP') + 'G'; };
const kDays = (cur, set) => h('div', { class: 'bar', style: 'margin:0 0 12px' }, [7, 14, 30].map(d => h('button', { class: d === cur ? '' : 'ghost', onclick: () => { set(d); go('kpi'); } }, d + '営業日')));
const kCard = (title, node, hint) => h('div', { class: 'card' }, h('h3', {}, title), hint ? h('p', { class: 'hint' }, hint) : null, node);
const kGridCards = (...c) => h('div', { style: 'display:grid;grid-template-columns:repeat(auto-fit,minmax(340px,1fr));gap:16px' }, c);
const kHRow = (label, v, max, color, text) => h('div', { style: 'display:flex;align-items:center;gap:8px;margin:4px 0' }, h('div', { style: 'width:130px;font-size:13px' }, label), h('div', { style: `height:14px;border-radius:4px;background:${color || 'var(--gold)'};width:${Math.max(1, 100 * v / Math.max(1, max) * 0.55)}%` }), h('b', { style: 'font-size:13px' }, text != null ? text : n0(v)));
function kHeat(rows, get, label, fmt = n0) {
  const max = Math.max(1, ...rows.map(get));
  return h('div', { style: 'display:grid;grid-template-columns:repeat(24,1fr);gap:3px' }, rows.map(r => { const v = get(r), a = v / max; return h('div', { title: `${r.hour}時: ${fmt(v)}${r.open ? '' : '(営業時間外)'}`, style: `text-align:center;font-size:10px;padding:6px 0;border-radius:4px;background:rgba(227,182,79,${0.08 + 0.85 * a});color:${a > 0.5 ? '#16120a' : 'var(--text)'};${r.open ? '' : 'opacity:.45;'}` }, h('div', {}, String(r.hour)), h('div', { style: 'font-weight:700' }, v ? fmt(v) : '')); }));
}

let kpiOpsDays = 14, kpiEcoDays = 14, kpiRsDays = 14;
async function kpiOps() {
  const o = await api('GET', 'kpi/ops?days=' + kpiOpsDays), st = o.ops, a = o.avg;
  const wrap = h('div', {});
  const hh = x => String(x).padStart(2, '0') + ':00';
  wrap.append(h('div', { class: 'card' }, h('h3', {}, '営業時間'),
    st.active ? h('p', {}, h('b', { style: 'color:' + (st.open ? 'var(--green,#5fb88a)' : 'var(--gold)') }, st.open ? '営業中' : '閉店中'), `  ${hh(st.openHour)} 〜 ${hh(st.closeHour)}(${(st.windowMin / 60).toFixed(1)}時間)`,
      st.open ? `  / 閉店 ${kdt(st.closeAt)}` : `  / 次の開店 ${kdt(st.nextOpen)}`, `  / 今の営業日 ${st.dayKey}`)
      : h('p', {}, '営業時間は使っていません(24時間で動かす設定)。設定の「営業時間」で変えられます。'),
    h('p', { class: 'hint' }, '営業時間を使うと、閉店のあいだは馬が年を取らず、日課(クエスト・換金の上限・ランキング)とKPIの「日」は開店から次の開店までになります。')));
  const ow = await api('GET', 'ops').catch(() => null);
  if (ow && ow.warnings.length) wrap.append(h('div', { class: 'card' }, h('h3', {}, '営業時間の外にある予定'), h('p', { class: 'hint' }, 'サーバーが止まっている時間に決まっている予定は、開かれません。「営業時間の中へ寄せる」で、外にある時刻だけを営業時間の中へ動かせます(単発の開催枠は動かしません)。'),
    h('table', {}, h('tr', {}, ['種類', '名前', '時刻'].map(x => h('th', {}, x))), ...ow.warnings.map(x => h('tr', {}, h('td', {}, x.kind), h('td', {}, x.name), h('td', {}, x.time)))),
    h('div', { class: 'bar' }, h('button', { onclick: async () => { if (!confirm('営業時間の外にあるセールと開催枠の時刻を、営業時間の中へ動かします。よいですか?')) return; await call(() => api('POST', 'ops/fit', {})); go('kpi'); } }, '営業時間の中へ寄せる'))));
  wrap.append(kDays(kpiOpsDays, d => kpiOpsDays = d));
  wrap.append(kGrid(kTile('営業した日数', n0(a.sessions) + '日', '期間内に動きがあった日'), kTile('1営業のユニーク人数', a.active + '人', '平均'), kTile('同時接続のピーク', a.peak + '人', '1営業の平均'),
    kTile('1人あたりのプレイ時間', mins(a.playMinPerUser * 60000), '1営業日あたり'), kTile('1営業のレース数', a.races + '回'), kTile('1営業の馬券購入', kMoney(a.bet)), kTile('営業時間外の行動', n0(a.off) + '回', 'Webなどで')));
  const rows = o.rows;
  wrap.append(kGridCards(kCard('ユニーク人数(営業日)', barChart(rows, r => r.active, '人数', '#5fb88a')), kCard('同時接続のピーク(人)', barChart(rows, r => r.peak, 'ピーク', '#7aa8e0'), '30秒ごとの計測の最大。ゲーム内のみ'),
    kCard('1人あたりのプレイ時間(分)', barChart(rows, r => r.playPerUser, 'プレイ時間', '#c98bd8')), kCard('レース数(営業日)', barChart(rows, r => r.races, 'レース', '#e3b64f')),
    kCard('馬券の購入額', barChart(rows, r => r.bet, '馬券', '#e3b64f', kMoney)), kCard('新規ユーザー', barChart(rows, r => r.newUsers, '新規', '#7aa8e0'))));
  wrap.append(kCard('時間帯ごとの行動数', kHeat(o.hours, x => x.actions, '行動'), '色が濃いほど多い。薄く表示された時間は営業時間外。営業時間のはじめ・おわりに偏りがないかを見ます。'));
  wrap.append(kCard('時間帯ごとの平均同時接続(人)', kHeat(o.hours, x => x.avgOnline, '同時接続', x => x.toFixed(1))));
  wrap.append(h('div', { class: 'card' }, h('h3', {}, '営業日ごとの一覧'), h('table', {}, h('tr', {}, ['日', 'ユニーク', '新規', '参加', 'ピーク', '平均同時', 'プレイ(分/人)', '行動', 'レース', '馬券', '払戻', '営業時間外'].map(x => h('th', {}, x))),
    ...rows.slice().reverse().map(r => h('tr', {}, h('td', {}, r.day.slice(4, 6) + '/' + r.day.slice(6)), h('td', {}, n0(r.active)), h('td', {}, n0(r.newUsers)), h('td', {}, n0(r.joins)), h('td', {}, n0(r.peak)), h('td', {}, r.avgOnline), h('td', {}, n0(r.playPerUser)),
      h('td', {}, n0(r.actions)), h('td', {}, n0(r.races)), h('td', {}, kMoney(r.bet)), h('td', {}, kMoney(r.payout)), h('td', {}, n0(r.off)))))));
  return wrap;
}

async function kpiRetention() {
  const r = await api('GET', 'kpi/retention'), wrap = h('div', {});
  wrap.append(kGrid(kTile('直近7営業日の平均DAU', r.dau + '人', '1営業日あたりのユニーク'), kTile('WAU(7営業日)', n0(r.wau) + '人'), kTile('MAU(30営業日)', n0(r.mau) + '人'),
    kTile('DAU / WAU', r.dauWau + '%', '高いほど毎日来る人が多い'), kTile('DAU / MAU', r.dauMau + '%'), kTile('1回のプレイ時間', mins(r.avgSessionMin * 60000), `1人あたり ${r.sessionsPerUser}回参加`),
    kTile('3営業日以上来ていない', n0(r.churned3) + '人', `記録のある ${n0(r.users)}人のうち。最近来た人 ${n0(r.recent3)}人`), kTile('1日だけで来なくなった人', n0(r.onlyOnce) + '人')));
  const pc = v => v < 0 ? h('td', { style: 'text-align:center;opacity:.35' }, '-') : h('td', { style: `text-align:center;background:rgba(95,184,138,${0.08 + 0.6 * v / 100});font-weight:700` }, v + '%');
  wrap.append(kCard('初日ごとの定着率(その人が最初に来た日から○日後に来たか)', h('table', {}, h('tr', {}, h('th', {}, '初日'), h('th', {}, '人数'), ...r.marks.map(m => h('th', {}, m + '日後'))),
    h('tr', { style: 'font-weight:700' }, h('td', {}, '全体'), h('td', {}, n0(r.users)), ...r.overall.map(pc)),
    ...r.cohorts.map(c => h('tr', {}, h('td', {}, c.day.slice(4, 6) + '/' + c.day.slice(6)), h('td', {}, n0(c.size)), ...c.pct.map(pc)))), '「営業日」で数えます(開店から次の開店まで)。-は、まだその日が来ていないものです。'));
  const dist = (title, labels, vals) => kCard(title, h('div', {}, labels.map((l, i) => kHRow(l, vals[i], Math.max(...vals), '#7aa8e0', n0(vals[i]) + '人'))));
  wrap.append(kGridCards(dist('来た日数の分布', ['1日', '2日', '3〜4日', '5〜9日', '10日以上'], r.byDays), dist('参加回数の分布', ['1回', '2回', '3〜4回', '5〜9回', '10回以上'], r.bySessions)));
  return wrap;
}

async function kpiEconomy() {
  const e = await api('GET', 'kpi/economy?days=' + kpiEcoDays), wrap = h('div', {});
  wrap.append(kDays(kpiEcoDays, d => kpiEcoDays = d));
  wrap.append(kGrid(kTile('入ったお金(収入)', kMoney(e.in), '賞金・払戻・報酬・両替など'), kTile('出たお金(支出)', kMoney(e.out), '馬券購入・エサ・施設・手数料など'), kTile('差し引き', kMoney(e.net), e.net >= 0 ? '増えています' : '減っています'),
    kTile('人と人のあいだ', kMoney(e.move), '売買・種付け料・請求書(増減なし)')));
  wrap.append(kGridCards(kCard('1日の収入(G)', barChart(e.series, r => r.in, '収入', '#5fb88a', kMoney)), kCard('1日の支出(G)', barChart(e.series, r => r.out, '支出', '#e3b64f', kMoney)),
    kCard('1日の差し引き(G・プラスだけ)', barChart(e.series, r => Math.max(0, r.net), '差し引き', '#c98bd8', kMoney), '収入が支出を上回る日が続くと、ゲーム全体でお金が増え続けています(インフレ)')));
  const KIND = { IN: '収入', OUT: '支出', MOVE: '人と人', REF: '参考' };
  wrap.append(h('div', { class: 'card' }, h('h3', {}, '内訳'), h('p', { class: 'hint' }, 'おおよその分類です。馬券は「購入(支出)」と「払戻(収入)」を別に数えるので、差が馬券で動いた純増減です。'),
    h('table', {}, h('tr', {}, ['種類', '区分', '回数', '金額・数量'].map(x => h('th', {}, x))), ...e.rows.map(r => h('tr', {}, h('td', {}, r.label), h('td', {}, KIND[r.kind] || r.kind), h('td', {}, n0(r.count)), h('td', {}, r.sum ? (r.kind === 'REF' ? n0(r.sum) : kMoney(r.sum)) : ''))))));
  const wt = (title, d) => kCard(title, h('table', {}, ...[['人数', n0(d.n) + '人'], ['合計', kMoney(d.total)], ['中央値', kMoney(d.median)], ['平均', kMoney(d.mean)], ['上位10%の財布', kMoney(d.p90) + ' 以上'], ['上位1%の財布', kMoney(d.p99) + ' 以上'], ['最大', kMoney(d.max)],
    ['下位25%の平均', kMoney(d.bottom25)], ['上位10%が持つ割合', d.top10Share + '%'], ['ジニ係数', d.gini + '(0=みんな同じ・1=ひとり占め)']].map(([k, v]) => h('tr', {}, h('td', {}, k), h('td', {}, v)))));
  wrap.append(h('h3', {}, 'お金の持ち方(いまの財布)'), kGridCards(wt('プレイヤー', e.wealth.players), wt('視聴者', e.wealth.viewers), wt('CPU馬主', e.wealth.cpu)));
  return wrap;
}

async function kpiRaceStats() {
  const r = await api('GET', 'kpi/raceStats?days=' + kpiRsDays), wrap = h('div', {}), t = r.total;
  wrap.append(kDays(kpiRsDays, d => kpiRsDays = d));
  wrap.append(kGrid(kTile('レース数', n0(t.races) + '回', `平均 ${t.field}頭`), kTile('1番人気の勝率', t.favPct + '%', '馬券の対象馬のうち'), kTile('荒れた割合', t.roughPct + '%', '勝ち馬の単勝が10倍以上'), kTile('勝ち馬の平均オッズ', t.winOdds + '倍'),
    kTile('払戻率', t.backPct + '%', '馬券の払戻÷購入。売上から引かれる分を除いた返り'), kTile('ユーザー馬の勝率', t.userWinPct + '%', `1レース ${t.userHorses}頭`), kTile('侵略レース', n0(t.invRaces) + '回', `侵略馬の勝利 ${n0(t.invWins)}回`)));
  const gr = r.grades.filter(g => g.races);
  wrap.append(h('div', { class: 'card' }, h('h3', {}, 'クラス別'), h('table', {}, h('tr', {}, ['クラス', 'レース', '頭数', '1番人気勝率', '荒れ', '勝ち馬オッズ', '1番人気オッズ', '1レースの馬券', '払戻率', 'ユーザー馬/レース', 'ユーザー勝率', '侵略(勝)'].map(x => h('th', {}, x))),
    ...gr.map(g => h('tr', {}, h('td', {}, g.label), h('td', {}, n0(g.races)), h('td', {}, g.field), h('td', {}, g.favPct + '%'), h('td', {}, g.roughPct + '%'), h('td', {}, g.winOdds + '倍'), h('td', {}, g.favOdds + '倍'), h('td', {}, kMoney(g.bet)), h('td', {}, g.backPct + '%'), h('td', {}, g.userHorses), h('td', {}, g.userWinPct + '%'), h('td', {}, g.invRaces ? `${g.invRaces}(${g.invWins})` : '-')))),
    h('p', { class: 'hint' }, '目安: 1番人気の勝率は35〜45%・荒れは10〜25%くらいがちょうどよい。1番人気が堅すぎると馬券が退屈に、荒れすぎるとオッズが信用できなくなります。')));
  wrap.append(kGridCards(kCard('1番人気の勝率(%)', barChart(r.series, x => x.favPct, '1番人気', '#e3b64f', x => x + '%')), kCard('荒れた割合(%)', barChart(r.series, x => x.roughPct, '荒れ', '#c98bd8', x => x + '%')),
    kCard('払戻率(%)', barChart(r.series, x => x.backPct, '払戻率', '#5fb88a', x => x + '%')), kCard('レース数', barChart(r.series, x => x.races, 'レース', '#7aa8e0'))));
  wrap.append(h('div', { class: 'card' }, h('h3', {}, '馬券の種類'), h('table', {}, h('tr', {}, ['種類', '枚数', '購入', '払戻', '購入の割合', '払戻率'].map(x => h('th', {}, x))),
    ...r.types.sort((a, b) => b.bet - a.bet).map(x => h('tr', {}, h('td', {}, x.label), h('td', {}, n0(x.count)), h('td', {}, kMoney(x.bet)), h('td', {}, kMoney(x.payout)), h('td', {}, x.sharePct + '%'), h('td', {}, x.backPct + '%'))))));
  return wrap;
}

async function kpiUsers() {
  const sort = kpiUsers.sort || 'lastSeen';
  const d = await api('GET', 'kpi/users?sort=' + sort);
  const wrap = h('div', {});
  const sel = h('select', { style: 'width:auto', onchange: e => { kpiUsers.sort = e.target.value; go('kpi'); } }, [['lastSeen', '最後に来た順'], ['actions', '行動が多い順'], ['bet', '馬券購入が多い順'], ['balance', '所持金が多い順'], ['playtime', 'プレイ時間が長い順'], ['first', '新しい順']].map(([v, l]) => h('option', { value: v, selected: v === sort }, l)));
  wrap.append(h('div', { class: 'card' }, h('div', { class: 'bar', style: 'margin:0 0 10px' }, h('h3', { style: 'margin:0;flex:1' }, `ユーザー(${d.total}人)`), sel, dl('users')),
    h('table', {}, h('tr', {}, ['名前', '最終', '活動日', '参加', 'プレイ時間', '訓練', 'エサ', '馬券(購入)', '払戻', '所持金', '馬'].map(x => h('th', {}, x))),
      ...d.items.map(u => h('tr', { style: 'cursor:pointer', onclick: () => { kpiOpen = u.uuid; go('kpi'); } }, h('td', {}, h('b', {}, u.name || u.uuid.slice(0, 8))), h('td', {}, kdt(u.lastSeen)), h('td', {}, u.days), h('td', {}, u.sessions), h('td', {}, mins(u.playMs)), h('td', {}, u.train), h('td', {}, u.feed), h('td', {}, n0(u.betAmount) + 'G'), h('td', {}, n0(u.payout) + 'G'), h('td', {}, n0(u.balance) + 'G'), h('td', {}, u.horses)))),
    d.items.length ? null : h('p', { class: 'hint' }, 'まだ記録がありません。プレイヤーが遊ぶとここに出ます。')));
  if (kpiOpen) {
    const u = await api('GET', 'kpi/users/' + encodeURIComponent(kpiOpen)).catch(e => null);
    if (u) wrap.append(h('div', { class: 'card' }, h('div', { class: 'bar', style: 'margin:0 0 10px' }, h('h3', { style: 'margin:0;flex:1' }, u.user.name + ' の詳細'), h('button', { class: 'ghost', onclick: () => { kpiOpen = null; go('kpi'); } }, '閉じる')),
      h('p', { class: 'hint' }, `初回 ${kdt(u.user.firstSeen)} / 最終 ${kdt(u.user.lastSeen)} / 活動 ${u.user.days}日 / 参加 ${u.user.sessions}回 / プレイ ${mins(u.user.playMs)} / 出走 ${u.user.entries}回 / 種付け ${u.user.breeds}回 / 使ったお金 ${n0(u.user.spend)}G`),
      h('h3', {}, '行動の回数'), h('p', {}, Object.entries(u.counts).sort((a, b) => b[1] - a[1]).map(([k, v]) => `${(u.types[k] || k)} ${n0(v)}`).join(' ・ ')),
      h('h3', {}, '所有馬'), h('p', {}, u.horses.map(x => `${x.name}(${x.sex}${x.deceased ? '・死亡' : x.retired ? '・引退' : ''} ${x.wins}勝/${x.runs}戦)`).join('、') || 'なし'),
      h('h3', {}, '最近の行動'), eventTable(u.events, u.types)));
  }
  return wrap;
}

function eventTable(items, types) {
  return h('table', {}, h('tr', {}, ['日時', '行動', 'ユーザー', '対象', '数量・金額', '内容', '元'].map(x => h('th', {}, x))),
    ...items.map(e => h('tr', {}, h('td', {}, kdt(e.t)), h('td', {}, types[e.ty] || e.ty), h('td', {}, e.n || ''), h('td', { class: 'hint' }, e.h || ''), h('td', {}, e.a ? n0(e.a) : ''), h('td', {}, e.d || ''), h('td', { class: 'hint' }, e.s || ''))));
}

async function kpiEvents() {
  const f = kpiEvents.f || (kpiEvents.f = { type: '', uuid: '' });
  const d = await api('GET', `kpi/events?limit=200&type=${encodeURIComponent(f.type)}&uuid=${encodeURIComponent(f.uuid)}`);
  const sel = h('select', { style: 'width:auto', onchange: e => { f.type = e.target.value; go('kpi'); } }, h('option', { value: '' }, 'すべての行動'), ...Object.entries(d.types).map(([k, l]) => h('option', { value: k, selected: k === f.type }, l)));
  const inp = h('input', { style: 'width:240px', placeholder: 'ユーザーのUUID(ユーザー詳細で確認)', value: f.uuid, onchange: e => { f.uuid = e.target.value.trim(); go('kpi'); } });
  return h('div', { class: 'card' }, h('div', { class: 'bar', style: 'margin:0 0 10px' }, h('h3', { style: 'margin:0;flex:1' }, '行動ログ(新しい順・200件)'), sel, inp, dl('events')),
    d.items.length ? eventTable(d.items, d.types) : h('p', { class: 'hint' }, '該当する記録がありません'));
}

async function kpiRaces() {
  const d = await api('GET', 'kpi/races?limit=100');
  const wrap = h('div', {});
  wrap.append(h('div', { class: 'card' }, h('div', { class: 'bar', style: 'margin:0 0 10px' }, h('h3', { style: 'margin:0;flex:1' }, `レース記録(${d.total}件)`), dl('races')),
    h('table', {}, h('tr', {}, ['終了', 'レース', '格', '競馬場', '種別', '頭数', '勝ち馬', '馬券', '購入', '払戻'].map(x => h('th', {}, x))),
      ...d.items.map(r => h('tr', { style: 'cursor:pointer', onclick: () => { kpiOpen = r.id; go('kpi'); } }, h('td', {}, kdt(r.ms)), h('td', {}, h('b', {}, r.name)), h('td', {}, r.gradeLabel), h('td', {}, r.venue || '-'), h('td', {}, r.auto ? '自動' : '通常'), h('td', {}, r.field), h('td', {}, r.winner), h('td', {}, r.tickets), h('td', {}, n0(r.bet) + 'G'), h('td', {}, n0(r.payout) + 'G')))),
    d.items.length ? null : h('p', { class: 'hint' }, 'まだ終わったレースがありません')));
  if (kpiOpen) {
    const r = await api('GET', 'kpi/races/' + encodeURIComponent(kpiOpen)).catch(e => { toast(e.message, true); return null; });
    if (r) {
      const b = r.betting || {};
      wrap.append(h('div', { class: 'card' }, h('div', { class: 'bar', style: 'margin:0 0 10px' }, h('h3', { style: 'margin:0;flex:1' }, `${r.name}(${r.gradeLabel}) ${r.surface === 'TURF' ? '芝' : 'ダート'}${r.distance}m`), h('button', { class: 'ghost', onclick: () => { kpiOpen = null; go('kpi'); } }, '閉じる')),
        h('p', { class: 'hint' }, `${r.venue || '(競馬場なし)'} / 天候 ${r.weather} / 馬場 ${r.ground} / ペース ${r.pace} / シード ${r.seed} / ${r.auto ? '結果だけの自動レース' : '通常レース'}`),
        r.headline ? h('p', {}, h('b', {}, '見出し: '), r.headline) : null,
        h('h3', {}, '着順'), h('table', {}, h('tr', {}, ['着', '馬番', '馬名', '馬主', '脚質', 'タイム', '賞金'].map(x => h('th', {}, x))),
          ...r.order.map(o => h('tr', {}, h('td', {}, o.rank), h('td', {}, o.number), h('td', {}, h('b', {}, o.name)), h('td', {}, o.owner), h('td', {}, o.style), h('td', {}, Number(o.time).toFixed(1) + '秒'), h('td', {}, o.prize ? n0(o.prize) + 'G' : '')))),
        h('h3', {}, '馬券'), h('p', {}, `${n0(b.tickets)}枚 / 購入 ${n0(b.bet)}G / 払戻 ${n0(b.payout)}G / 購入者 ${(b.bettors || []).length}人${(b.bettors || []).length ? '(' + b.bettors.join('、') + ')' : ''}`),
        Object.keys(b.byType || {}).length ? h('table', {}, h('tr', {}, ['券種', '枚数', '購入', '払戻'].map(x => h('th', {}, x))), ...Object.values(b.byType).map(t => h('tr', {}, h('td', {}, t.label), h('td', {}, t.count), h('td', {}, n0(t.bet) + 'G'), h('td', {}, n0(t.payout) + 'G')))) : null,
        h('h3', {}, '払戻金(100Gあたり)'), h('p', {}, Object.entries(r.payouts || {}).map(([k, v]) => k + ': ' + Object.entries(v).map(([c, y]) => `${c}→${n0(y)}G`).join(', ')).join(' / ') || 'なし'),
        h('h3', {}, '実況ログ'), h('div', { style: 'max-height:260px;overflow:auto;font-size:13px' }, (r.commentary || []).map(l => h('div', { class: l.em ? '' : 'hint' }, `${l.t}s  ${l.text}`))),
        (r.events || []).length ? h('details', {}, h('summary', {}, `レース中の出来事(${r.events.length})`), r.events.map(e => h('div', { class: 'hint' }, `${e.t}s [${e.kind}] ${e.horse} ${e.text}`))) : null));
    }
  }
  return wrap;
}

async function kpiSettings() {
  const st = (await api('GET', 'kpi/settings'));
  const en = h('input', { type: 'checkbox', checked: st.enabled }), ret = h('input', { type: 'number', min: 1, max: 3650, value: st.retentionDays }), rm = h('input', { type: 'number', min: 10, max: 5000, value: st.raceLogMax });
  return h('div', {},
    h('div', { class: 'card' }, h('h2', {}, '記録の設定'), h('p', { class: 'hint' }, '行動ログは数秒おきにまとめて保存します。1回の行動ごとにファイルが増えることはありません。日ごとの集計とユーザーごとの累計は、行動ログを消したあとも残ります。'),
      h('label', { style: 'display:flex;gap:8px;align-items:center;margin:8px 0' }, en, 'KPIを記録する'),
      h('label', {}, '行動ログを残す日数', ret), h('label', {}, 'レース記録を残す件数', rm),
      h('p', { class: 'hint' }, `日ごとの集計は ${st.dayRetentionDays} 日分を残します。記録の失敗回数: ${st.errors}`),
      h('div', { class: 'bar' }, h('button', { onclick: async () => { if (await call(() => api('POST', 'kpi/settings', { enabled: en.checked, retentionDays: +ret.value, raceLogMax: +rm.value }), '保存しました')) go('kpi'); } }, '保存'))),
    h('div', { class: 'card' }, h('h2', {}, 'CSVで出力'), h('p', { class: 'hint' }, 'Excelや表計算ソフトで開けます(UTF-8・BOM付き)。行動ログは新しいものから最大5000件です。'), h('div', { class: 'bar' }, ['events', 'users', 'days', 'races'].map(k => dl(k, 90)))),
    h('div', { class: 'card' }, h('h2', {}, '記録を全部消す'), h('p', { class: 'hint' }, '行動ログ・日次集計・ユーザー累計・レース記録をすべて削除します。元に戻せません。ゲームのデータ(馬・お金)は消えません。'),
      h('div', { class: 'bar' }, h('button', { class: 'danger', onclick: async () => { if (prompt('本当に削除するなら DELETE と入力してください') !== 'DELETE') return; if (await call(() => api('POST', 'kpi/clear', { confirm: 'DELETE' }), '削除しました')) go('kpi'); } }, 'KPIの記録を全部消す'))));
}

// ---------------------------------------------------------------- 起動
const TABS = [['dashboard', 'ダッシュボード'], ['races', 'レース'], ['coverage', '出走の穴'], ['venues', '競馬場'], ['stallions', '種牡馬'], ['cpu', 'CPU馬'], ['dummies', 'ダミー馬'], ['titles', '異名・称号'], ['crowns', '三冠・栄光'], ['skills', 'スキル'], ['auto', '自動レース'], ['horses', '馬'], ['userinfo', 'ユーザー情報'], ['players', 'プレイヤー'], ['owners', 'CPU馬主'], ['farms', '生産牧場'], ['salevenues', 'セール会場'], ['trademon', 'セール・売買'], ['exchange', '換金所'], ['babel', 'バベルの塔'], ['casino', 'カジノ'], ['bank', '銀行'], ['jobs', 'ジョブ・訓練場'], ['wild', '野生馬'], ['gang', 'ギャング'], ['concierge', 'コンシェルジュ・倉庫番'], ['racectl', 'レース進行'], ['raceresults', 'レース結果'], ['stocks', '株'], ['tipsters', '勝負師'], ['black', '闇市'], ['world', '世界イベント'], ['ops', '営業時間'], ['tradeset', '取引の設定'], ['broadcast', '全体通知'], ['guard', '荒らし対策'], ['backup', 'バックアップ'], ['kpi', 'KPI'], ['rankings', 'ランキング・殿堂'], ['paper', 'スポーツ紙・ライバル'], ['settings', '設定'], ['docs', '管理ドキュメント']];
async function go(t) {
  tab = t;
  drawNav(tab, Object.fromEntries(TABS), go);
  const main = $('#main'); main.replaceChildren(h('p', { class: 'hint' }, '読み込み中…'));
  try {
    META = await api('GET', 'meta');
    META.races = Object.fromEntries((await api('GET', 'races')).items.map(r => [r.id, r.name]));
    const view = t === 'dashboard' ? await renderDashboard() : t === 'venues' ? await renderVenues() : t === 'settings' ? await renderSettings() : t === 'horses' ? await renderHorses() : t === 'players' ? await renderPlayers() : t === 'auto' ? await renderAuto() : t === 'rankings' ? await renderRankings() : t === 'kpi' ? await renderKpi() : t === 'owners' ? await renderOwners() : t === 'farms' ? await renderFarms() : t === 'salevenues' ? await renderSaleVenues() : t === 'trademon' ? await renderTradeMon() : t === 'tradeset' ? await renderTradeSet() : t === 'coverage' ? await renderCoverage() : t === 'stocks' ? await renderStocks() : t === 'tipsters' ? await renderTipsters() : t === 'black' ? await renderBlack() : t === 'ops' ? await renderOps() : t === 'world' ? await renderWorld() : t === 'casino' ? await renderCasino() : ['bank', 'jobs', 'wild', 'gang', 'concierge'].includes(t) ? await renderWorld(t) : t === 'racectl' ? await renderRaceCtl() : t === 'raceresults' ? await renderRaceResults() : t === 'exchange' ? await renderExchange() : t === 'babel' ? await renderBabel() : t === 'broadcast' ? await renderBroadcast() : t === 'guard' ? await renderGuard() : t === 'backup' ? await renderBackup() : t === 'dummies' ? await renderDummies() : t === 'docs' ? await renderDocs() : t === 'paper' ? await renderPaper() : t === 'userinfo' ? await renderUserInfo() : await renderCollection(t);
    main.replaceChildren(view);
  } catch (e) { main.replaceChildren(h('p', { class: 'err' }, e.message)); }
}
$('#nvBtn').addEventListener('click', () => document.body.classList.toggle('nv-show'));
$('#uiGo').addEventListener('submit', e => { e.preventDefault(); const q = $('#uiGoQ').value.trim(); window.__uiQuery = q; uiState.q = q; uiState.searched = true; uiState.sel = ''; go('userinfo'); });
async function start() { try { await go(tab); $('#status').textContent = '接続中'; } catch (e) { showLogin(); } }
start();
