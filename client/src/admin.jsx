import { useState } from 'react';
import { a } from './api.js';
import { Empty, Err, fmtDate, fmtG, useAction, usePoll } from './ui.jsx';

const legacyAdmin = (window.KEIBA_CONFIG && window.KEIBA_CONFIG.legacyAdmin) || '/';
const DAYS = ['月', '火', '水', '木', '金', '土', '日'];

export function Admin() {
  const [authed, setAuthed] = useState(a.hasToken());
  const [tab, setTab] = useState('slots');
  const [tok, setTok] = useState('');
  const [run, busy] = useAction();
  if (!authed) {
    return (
      <div className="stack"><h2 className="sec">管理者</h2>
        <form className="panel login" onSubmit={async e => { e.preventDefault(); if (await run(() => a.login(tok.trim()), 'ログインしました')) setAuthed(true); }}>
          <p className="note">管理トークンを入力します(ゲーム内の <code>/keiba web token</code>)。このブラウザにだけ保存されます。</p>
          <label>トークン<input type="password" value={tok} onChange={e => setTok(e.target.value)} autoComplete="off" required /></label>
          <button className="btn primary" disabled={busy}>ログイン</button></form></div>
    );
  }
  const tabs = [['slots', '開催枠'], ['viewers', '視聴者'], ['clubs', '一口'], ['teams', '事務所'], ['news', 'ニュース']];
  return (
    <div className="stack">
      <header className="race-head"><h1>管理</h1><p className="note">レース・競馬場・馬・設定などの詳細は従来の<a href={legacyAdmin}>管理画面</a>です。ここには配信向けの機能があります。</p></header>
      <div className="seg">{tabs.map(([k, l]) => <button key={k} className={tab === k ? 'on' : ''} onClick={() => setTab(k)}>{l}</button>)}<button onClick={() => { a.logout(); setAuthed(false); }}>ログアウト</button></div>
      {tab === 'slots' && <Slots />}{tab === 'viewers' && <Viewers />}{tab === 'clubs' && <Clubs />}{tab === 'teams' && <Teams />}{tab === 'news' && <News />}
    </div>
  );
}

const toLocal = ms => { const d = new Date(ms), p = n => String(n).padStart(2, '0'); return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`; };
const blank = () => ({ id: '', name: '', venueId: '', raceId: '', sponsor: '', note: '', enabled: true, dayMask: 0, minuteOfDay: 21 * 60, onceMs: Date.now() + 3 * 3600_000, leadMin: 120, bonusPrize: 0, invite: [] });

function Slots() {
  const { data, err, reload } = usePoll(() => a.get('slots'), 0, []);
  const { data: venues } = usePoll(() => a.get('venues'), 0, []);
  const { data: races } = usePoll(() => a.get('races'), 0, []);
  const [f, setF] = useState(null);
  const [run, busy] = useAction();
  const set = (k, v) => setF(x => ({ ...x, [k]: v }));
  const save = async e => {
    e.preventDefault();
    const body = { ...f, zoneOffsetMin: f.zoneOffsetMin === '' ? undefined : f.zoneOffsetMin };
    if (await run(() => a.post('slots', body), '保存しました')) { setF(null); reload(); }
  };
  const del = async s => { if (confirm(`「${s.name}」を削除しますか?`) && await run(() => a.del('slots/' + s.id), '削除しました')) reload(); };
  return (
    <div className="two">
      <section><h2 className="sec">競馬の日・配信者ダービー</h2>
        <p className="note">決めた日時に、このレースを開きます。発走の「登録を開く時間」前から出走登録を受け付け、時刻ちょうどに締め切ります。招待制にすると、名前を入れた人の馬だけ出走できます。</p>
        <Err e={err} />{data && data.items.length === 0 && <Empty>まだありません。</Empty>}
        <ul className="holders">{(data?.items || []).map(s => <li key={s.id}><span><b>{s.name}</b><small> {s.dayMask ? '毎週' + DAYS.filter((_, i) => s.dayMask & (1 << i)).join('') + ' ' + String(Math.floor(s.minuteOfDay / 60)).padStart(2, '0') + ':' + String(s.minuteOfDay % 60).padStart(2, '0') : fmtDate(s.onceMs)} / {s.venueId} / {s.raceId}{s.invite.length ? ' / 招待制' : ''}{s.enabled ? '' : ' / 停止中'}</small></span>
          <span className="row"><button className="btn" onClick={() => setF({ ...blank(), ...s, zoneOffsetMin: s.zoneOffsetMin })}>編集</button><button className="btn quiet" onClick={() => del(s)}>削除</button></span></li>)}</ul>
        {!f && <button className="btn primary" onClick={() => setF({ ...blank(), zoneOffsetMin: '' })}>枠を追加</button>}</section>
      <section>{f && <form className="panel" onSubmit={save}><h3>{data?.items.some(s => s.id === f.id) ? '枠を編集' : '新しい枠'}</h3>
        <div className="grid2">
          <label>ID(英数字)<input value={f.id} onChange={e => set('id', e.target.value)} pattern="[A-Za-z0-9_-]{1,40}" required /></label>
          <label>名前<input value={f.name} onChange={e => set('name', e.target.value)} required /></label>
          <label>競馬場<select value={f.venueId} onChange={e => set('venueId', e.target.value)} required><option value="">選ぶ</option>{(venues?.items || []).map(v => <option key={v.id} value={v.id}>{v.name || v.id}</option>)}</select></label>
          <label>レース<select value={f.raceId} onChange={e => set('raceId', e.target.value)} required><option value="">選ぶ</option>{(races?.items || []).map(r => <option key={r.id} value={r.id}>{r.name || r.id}</option>)}</select></label>
          <label>提供(スポンサー名)<input value={f.sponsor} onChange={e => set('sponsor', e.target.value)} /></label>
          <label>スポンサー賞(G・優勝馬の馬主へ)<input type="number" min={0} value={f.bonusPrize} onChange={e => set('bonusPrize', +e.target.value)} /></label>
          <label>出走登録を開く(発走の何分前)<input type="number" min={5} value={f.leadMin} onChange={e => set('leadMin', +e.target.value)} /></label>
          <label>ひとこと<input value={f.note} onChange={e => set('note', e.target.value)} /></label>
        </div>
        <fieldset><legend>いつ開くか</legend>
          <div className="row wrap">{DAYS.map((d, i) => <label key={d} className="check"><input type="checkbox" checked={!!(f.dayMask & (1 << i))} onChange={e => set('dayMask', e.target.checked ? f.dayMask | (1 << i) : f.dayMask & ~(1 << i))} />{d}</label>)}<small className="note">何も選ばなければ「単発」</small></div>
          {f.dayMask ? <label>時刻<input type="time" value={`${String(Math.floor(f.minuteOfDay / 60)).padStart(2, '0')}:${String(f.minuteOfDay % 60).padStart(2, '0')}`} onChange={e => { const [h, m] = e.target.value.split(':'); set('minuteOfDay', +h * 60 + +m); }} /></label>
            : <label>日時<input type="datetime-local" value={toLocal(f.onceMs)} onChange={e => set('onceMs', new Date(e.target.value).getTime())} /></label>}</fieldset>
        <label>招待(名前をカンマ区切り。空なら誰でも)<input value={f.invite.join(', ')} onChange={e => set('invite', e.target.value.split(/[,、]/).map(x => x.trim()).filter(Boolean))} /></label>
        <label className="check"><input type="checkbox" checked={f.enabled} onChange={e => set('enabled', e.target.checked)} />有効</label>
        <div className="row"><button className="btn primary" disabled={busy}>保存</button><button type="button" className="btn quiet" onClick={() => setF(null)}>やめる</button></div></form>}</section>
    </div>
  );
}

function Viewers() {
  const { data, err, reload } = usePoll(() => a.get('viewers'), 15000, []);
  const [run, busy] = useAction();
  const [pw, setPw] = useState(null);
  const act = async (fn, msg) => { const r = await run(fn, msg); if (r) reload(); return r; };
  return (
    <div className="stack"><h2 className="sec">視聴者 {data ? `(${data.count}人)` : ''}</h2><Err e={err} />
      {pw && <div className="callout">{pw.name} の新しいパスワード: <code>{pw.password}</code>(この画面でだけ見られます)</div>}
      <table className="tbl big"><thead><tr><th>ID</th><th>残高</th><th>登録</th><th>実況席</th><th></th></tr></thead>
        <tbody>{(data?.items || []).map(v => <tr key={v.uuid}><td>{v.name}</td><td className="mono">{fmtG(v.balance)}</td><td>{fmtDate(v.created)}</td>
          <td><input type="checkbox" checked={v.caster} onChange={e => act(() => a.post(`viewers/${encodeURIComponent(v.name)}/caster`, { on: e.target.checked }), '変更しました')} aria-label="実況席" /></td>
          <td className="row"><button className="btn" disabled={busy} onClick={async () => { const r = await act(() => a.post(`viewers/${encodeURIComponent(v.name)}/reset`), '再発行しました'); if (r) setPw({ name: v.name, password: r.password }); }}>パスワード再発行</button>
            <button className="btn" disabled={busy} onClick={() => { const n = prompt('残高を何Gにしますか?', v.balance); if (n != null) act(() => a.post(`viewers/${encodeURIComponent(v.name)}/balance`, { set: +n }), '変更しました'); }}>残高</button>
            <button className="btn quiet" disabled={busy} onClick={() => confirm(`${v.name} を削除しますか?`) && act(() => a.del('viewers/' + encodeURIComponent(v.name)), '削除しました')}>削除</button></td></tr>)}</tbody></table>
      <p className="note">初期の残高・定期収入・馬券の上限などは従来の管理画面の「売買設定」にある「視聴者・配信」グループで変えられます。</p></div>
  );
}

function Clubs() {
  const { data, err, reload } = usePoll(() => a.get('clubs'), 10000, []);
  const [run, busy] = useAction();
  return (
    <div className="stack"><h2 className="sec">一口馬主</h2><Err e={err} />
      <table className="tbl big"><thead><tr><th>馬</th><th>馬主</th><th>状態</th><th>出資</th><th>1口</th><th>賞金累計</th><th></th></tr></thead>
        <tbody>{(data?.items || []).map(o => <tr key={o.id}><td>{o.horseName}</td><td>{o.ownerName}</td><td>{o.state}</td><td className="mono">{o.sold}/{o.total}</td><td className="mono">{fmtG(o.price)}</td><td className="mono">{fmtG(o.totalPrize)}</td>
          <td>{o.state === 'OPEN' && <button className="btn quiet" disabled={busy} onClick={async () => { if (confirm('募集を取り消して返金しますか?') && await run(() => a.post(`clubs/${o.id}/cancel`), '取り消しました')) reload(); }}>取り消す</button>}</td></tr>)}</tbody></table></div>
  );
}

function Teams() {
  const { data, err, reload } = usePoll(() => a.get('teams'), 15000, []);
  const [run, busy] = useAction();
  return (
    <div className="stack"><h2 className="sec">事務所</h2><Err e={err} />{data && data.items.length === 0 && <Empty>まだありません。</Empty>}
      <ul className="holders">{(data?.items || []).map(t => <li key={t.id}><span><i className="swatch" style={{ background: t.color }} />{t.name}<small> {t.members.map(m => m.name).join('、')}</small></span>
        <button className="btn quiet" disabled={busy} onClick={async () => { if (confirm(`${t.name} を解散しますか?`) && await run(() => a.del('teams/' + t.id), '解散しました')) reload(); }}>解散</button></li>)}</ul></div>
  );
}

function News() {
  const { data, reload } = usePoll(() => a.get('news'), 10000, []);
  const [text, setText] = useState('');
  const [run, busy] = useAction();
  return (
    <div className="stack"><h2 className="sec">ニュースを流す</h2>
      <form className="row" onSubmit={async e => { e.preventDefault(); if (await run(() => a.post('news', { text }), '流しました')) { setText(''); reload(); } }}>
        <input value={text} onChange={e => setText(e.target.value)} maxLength={200} placeholder="例: 今夜21時から配信者ダービー!" required /><button className="btn primary" disabled={busy}>流す</button></form>
      <ol className="news">{(data?.items || []).map(n => <li key={n.id}><time>{fmtDate(n.ms)}</time><span>{n.text}</span></li>)}</ol></div>
  );
}
