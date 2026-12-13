// 管理Web「営業時間」: 営業時間の設定・営業時間外も入れる人・設定のプリセット
'use strict';

const OPS_HOURS = Array.from({ length: 24 }, (_, i) => i);
const opsFmt = (v) => (Math.abs(v - Math.round(v)) < 1e-9 ? String(Math.round(v)) : String(Math.round(v * 100) / 100));
const opsDt = (ms) => { const d = new Date(ms); return `${d.getMonth() + 1}/${d.getDate()} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`; };

// ---- 設定のプリセット(「営業時間」と「取引の設定」のどちらにも出す)
function presetsCard(presets, reload) {
  const name = h('input', { placeholder: 'プリセットの名前(例: 通常運営 / 初心者向け)', style: 'width:260px', maxlength: 40 });
  const note = h('input', { placeholder: 'メモ(任意)', style: 'width:300px', maxlength: 100 });
  return h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '設定のプリセット'),
    h('p', { class: 'hint' }, '「取引の設定」の全項目(営業時間・レースの荒れやすさ・CPU馬主・世界イベントなど)を、名前をつけていくつでも保存できます。読み込むと、いまの設定をその内容に置き換えます(いまの設定は「(直前の設定)」に自動で残ります)。馬の年齢は変わりません。闇市のアイテム設定・レースの定義・馬のデータは含みません。'),
    h('div', { class: 'bar' }, name, note, h('button', { class: 'primary', onclick: async () => {
      if (!name.value.trim()) { toast('名前を入れてください'); return; }
      const r = await call(() => api('POST', 'ops/preset-save', { name: name.value, note: note.value }), null);
      if (r) { toast(`「${r.saved}」を保存しました`); reload(); } } }, 'いまの設定を保存')),
    presets.length ? h('table', {}, h('tr', {}, ['名前', 'メモ', '保存した日時', '項目', ''].map(x => h('th', {}, x))),
      ...presets.map(p => h('tr', {}, h('td', {}, h('b', {}, p.name)), h('td', { class: 'hint' }, p.note), h('td', {}, opsDt(p.savedMs)), h('td', {}, p.count + '件'),
        h('td', {}, h('button', { onclick: async () => {
          if (!confirm(`「${p.name}」を読み込みます。いまの設定は「(直前の設定)」に残ります。よいですか?`)) return;
          const r = await call(() => api('POST', 'ops/preset-load', { name: p.name }), null);
          if (r) { toast(`「${p.name}」を読み込みました(${r.result.changed}件・馬の年齢を付け替えた馬 ${r.result.agesKept}頭)`); reload(); } } }, '読み込む'),
          h('button', { class: 'danger', style: 'margin-left:6px', onclick: async () => {
            if (!confirm(`「${p.name}」を削除しますか?`)) return;
            const r = await call(() => api('POST', 'ops/preset-delete', { name: p.name }), null); if (r) reload(); } }, '削除'))))) : h('p', { class: 'hint' }, 'まだプリセットがありません。'));
}

async function renderOps() {
  const d = await api('GET', 'ops');
  const st = d.status, v = d.values;
  const wrap = h('div', {});
  const reload = () => go('ops');

  // ---- 状態
  const win = st.windowMin / 60;
  wrap.append(h('div', { class: 'card' }, h('h2', { style: 'margin-top:0' }, '営業時間'),
    st.active
      ? h('p', {}, h('b', { style: 'color:' + (st.open ? 'var(--green,#5fb88a)' : 'var(--gold)') }, st.open ? '営業中' : (st.frozen ? '営業時間外(処理を止めています)' : '営業時間外')), `  ${st.text}(${opsFmt(win)}時間)`,
          st.open ? `  / 閉店 ${opsDt(st.closeAt)}` : `  / 次の開店 ${opsDt(st.nextOpen)}`, st.lastCall ? '  / ラストコール中(新しいレースは始めません)' : '', `  / 営業日 ${st.dayKey}`)
      : h('p', {}, '営業時間は使っていません(24時間動かします)。'),
    h('p', { class: 'hint' }, `いまの馬の1歳 = 営業 ${opsFmt(d.yearHours)} 時間(「取引の設定」の horse.yearHours)。営業時間は、このWebだけで決めます(設定ファイルにはありません)。レースの数値などは、営業時間を変えても自動では変わりません。`)));

  // ---- 設定フォーム
  const f = {};
  const num = (k, label, hint, min, max, step) => { const it = d.items.find(x => x.key === k); f[k] = h('input', { type: 'number', value: v[k], min: min ?? it.min, max: max ?? it.max, step: step || 1, style: 'width:90px' }); return h('div', { class: 'field' }, h('label', {}, label), f[k], h('div', { class: 'hint' }, hint ?? it.note)); };
  const chk = (k, label, hint) => { const it = d.items.find(x => x.key === k); f[k] = h('input', { type: 'checkbox' }); f[k].checked = v[k] === 1; return h('label', { style: 'display:block;margin:6px 0' }, f[k], ' ', label, h('div', { class: 'hint' }, hint ?? it.note)); };
  const hourSel = (k, label) => { f[k] = h('select', {}, ...OPS_HOURS.map(x => h('option', { value: x }, x + '時'))); f[k].value = String(v[k]); return h('div', { class: 'field' }, h('label', {}, label), f[k]); };
  const fit = h('input', { type: 'checkbox' }); fit.checked = true;
  const collect = () => { const o = {}; for (const [k, i] of Object.entries(f)) o[k] = i.type === 'checkbox' ? (i.checked ? 1 : 0) : +i.value; return o; };
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '営業時間を決める'),
    chk('ops.enabled', '営業時間を使う'),
    h('div', { class: 'row' }, hourSel('ops.openHour', '開店(時)'), hourSel('ops.closeHour', '閉店(時)'), num('ops.zoneOffsetMin', '時刻の基準(UTCからの分・日本=540)', '', undefined, undefined, 60)),
    h('p', { class: 'hint' }, '開店と閉店が同じ時刻なら24時間営業です。19時開店・2時閉店なら7時間です。'),
    chk('ops.freeze', '営業時間の外は、サーバーの処理をすべて止める'),
    chk('ops.kick', '営業時間の外は、管理人以外をキックする'),
    h('div', { class: 'row' }, num('ops.lastCallMin', 'ラストコール(閉店の何分前)'), num('ops.warnMin', '閉店のお知らせ(閉店の何分前)')),
    h('h3', {}, '世界イベントの回数'),
    h('div', { class: 'row' }, num('world.auto.perDay', '世界イベント: 自動開催(営業1回あたり)', '標準3回。0なら自動では開きません'), num('world.host.dailyLimit', '世界イベント: 闇開催人が開ける回数(1人・営業1回あたり)', '標準3回。最大50')),
    h('div', { class: 'bar' },
      h('label', {}, fit, ' 営業時間の外にあるセールと開催枠も、営業時間の中へ寄せる'),
      h('button', { class: 'primary', onclick: async () => {
        if (!confirm('営業時間を保存します。いまいる馬の年齢は変わりません。よいですか?')) return;
        const body = collect(); body.fit = fit.checked;
        const r = await call(() => api('POST', 'ops/save', body), null);
        if (r) { toast(`保存しました(馬の年齢を付け替えた馬 ${r.result.agesKept}頭・予定を寄せた ${r.result.fitted}件)`); reload(); } } }, '保存して適用')),
    ));

  // ---- 営業時間の外にある予定
  if (d.warnings.length) wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '営業時間の外にある予定'),
    h('p', { class: 'hint' }, 'サーバーが止まっている時間に決まっている予定は開かれません。「営業時間の中へ寄せる」で、外にある時刻だけを営業時間の中へ動かせます(単発の開催枠は動かしません)。'),
    h('table', {}, h('tr', {}, ['種類', '名前', '時刻'].map(x => h('th', {}, x))), ...d.warnings.map(x => h('tr', {}, h('td', {}, x.kind), h('td', {}, x.name), h('td', {}, x.time)))),
    h('div', { class: 'bar' }, h('button', { onclick: async () => { if (!confirm('営業時間の外にあるセールと開催枠の時刻を、営業時間の中へ動かします。よいですか?')) return; const r = await call(() => api('POST', 'ops/fit', {}), null); if (r) { toast(`${r.fixed}件を寄せました`); reload(); } } }, '営業時間の中へ寄せる'))));

  // ---- 営業時間外も入れる人
  const ta = h('textarea', { rows: 5, style: 'width:260px', placeholder: 'Minecraftのユーザー名(1行に1人)' }); ta.value = d.allow.join('\n');
  wrap.append(h('div', { class: 'card' }, h('h3', { style: 'margin-top:0' }, '営業時間外も入れる人'),
    h('p', { class: 'hint' }, 'OP(権限レベル2以上)は、いつでも入れます。OPではない管理人は、ここにユーザー名を入れてください(大文字小文字は区別しません)。それ以外の人は、営業時間の外に入ろうとするとキックされます。'),
    ta, h('div', { class: 'bar' }, h('button', { class: 'primary', onclick: async () => { const r = await call(() => api('POST', 'ops/allow', { names: ta.value.split('\n').map(x => x.trim()).filter(Boolean) }), null); if (r) toast(`${r.allow.length}人を保存しました`); } }, '保存'))));

  wrap.append(presetsCard(d.presets, reload));
  return wrap;
}
