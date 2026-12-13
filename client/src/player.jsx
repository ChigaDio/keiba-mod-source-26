import { useState } from 'react';
import { p } from './api.js';
import { Countdown, Empty, Err, Grade, TimeStrip, fmtClock, fmtG, useAction, usePoll, useToast } from './ui.jsx';

const legacy = (window.KEIBA_CONFIG && window.KEIBA_CONFIG.legacy) || '/my/';

function PlayerLogin({ onDone }) {
  const [name, setName] = useState('');
  const [pw, setPw] = useState('');
  const [run, busy] = useAction();
  return (
    <form className="panel login" onSubmit={async e => { e.preventDefault(); if (await run(() => p.login(name.trim(), pw), 'ログインしました')) onDone(); }}>
      <p className="note">ゲーム内で案内されたマイページのIDとパスワードです。</p>
      <label>ID<input value={name} onChange={e => setName(e.target.value)} autoComplete="username" required /></label>
      <label>パスワード<input type="password" value={pw} onChange={e => setPw(e.target.value)} autoComplete="current-password" required /></label>
      <button className="btn primary" disabled={busy}>ログイン</button>
    </form>
  );
}

export function Player() {
  const [authed, setAuthed] = useState(p.hasToken());
  const [tab, setTab] = useState('races');
  const { data: me, err } = usePoll(() => (authed ? p.get('me') : Promise.resolve(null)), 30000, [authed]);
  if (!authed || (err && err.status === 401)) return <div className="stack"><h2 className="sec">オーナーのページ</h2><PlayerLogin onDone={() => setAuthed(true)} /></div>;
  return (
    <div className="stack">
      <header className="race-head"><h1>{me ? me.name : 'オーナーのページ'}</h1>{me && <div className="rr-meta">残高 {fmtG(me.balance)}</div>}
        <p className="note">牧場・育成・売買などは従来の<a href={legacy}>マイ厩舎</a>で行えます。ここではレースの登録と馬券、一口馬主、事務所を使えます。</p></header>
      <div className="seg"><button className={tab === 'races' ? 'on' : ''} onClick={() => setTab('races')}>レース</button><button className={tab === 'club' ? 'on' : ''} onClick={() => setTab('club')}>一口馬主を募集</button><button className={tab === 'team' ? 'on' : ''} onClick={() => setTab('team')}>事務所</button>
        <button onClick={async () => { await p.logout(); setAuthed(false); }}>ログアウト</button></div>
      {tab === 'races' ? <Races /> : tab === 'club' ? <ClubManage /> : <TeamManage />}
    </div>
  );
}

function ClubManage() {
  const toast = useToast();
  const { data, err, at, reload } = usePoll(() => p.get('club'), 10000, []);
  const [run, busy] = useAction();
  const [f, setF] = useState({ horse: '', total: 20, price: 100, keep: 2, hours: 24, namePoll: true });
  if (err) return <Err e={err} />;
  if (!data) return <Empty>読み込み中…</Empty>;
  const L = data.limits;
  const sel = data.offerable.find(h => h.id === f.horse);
  const offer = async e => { e.preventDefault(); if (await run(() => p.post('club/offer', f), '募集を始めました')) reload(); };
  const cancel = async o => { if (confirm(`「${o.horseName}」の募集を取り消します(出資者へ返金します)。よろしいですか?`) && await run(() => p.post('club/cancel', { offer: o.id }))) reload(); };
  return (
    <div className="two">
      <section>
        <h2 className="sec">新しく募集する</h2>
        <p className="note">幼駒、またはまだ1度も走っていない競走馬を出せます。締切になると、幼駒もすぐ競走馬(2歳)になります。賞金は馬主に{L.ownerCutPct}%、残りは口数に応じて分配されます。</p>
        <form className="panel" onSubmit={offer}>
          <label>馬<select value={f.horse} onChange={e => { const h = data.offerable.find(x => x.id === e.target.value); setF({ ...f, horse: e.target.value, price: h && h.fair ? Math.max(L.minPrice, Math.round(h.fair / f.total)) : f.price }); }} required>
            <option value="">選んでください</option>{data.offerable.map(h => <option key={h.id} value={h.id} disabled={!h.ok}>{h.name}（{h.age}歳）{h.ok ? '' : ' × ' + h.why}</option>)}</select></label>
          {sel && sel.fair > 0 && <p className="note small">目安の価値 {fmtG(sel.fair)} ÷ 口数 ＝ 1口 約{fmtG(Math.round(sel.fair / Math.max(1, f.total)))}</p>}
          <div className="grid2">
            <label>全体の口数(2〜{L.maxShares})<input type="number" min={2} max={L.maxShares} value={f.total} onChange={e => setF({ ...f, total: +e.target.value })} /></label>
            <label>1口の値段(G)<input type="number" min={L.minPrice} value={f.price} onChange={e => setF({ ...f, price: +e.target.value })} /></label>
            <label>自分で持つ口数(最低{L.keepPct}%)<input type="number" min={0} value={f.keep} onChange={e => setF({ ...f, keep: +e.target.value })} /></label>
            <label>募集の長さ(時間・最大{L.maxHours})<input type="number" min={1} max={L.maxHours} value={f.hours} onChange={e => setF({ ...f, hours: +e.target.value })} /></label>
          </div>
          <label className="check"><input type="checkbox" checked={f.namePoll} onChange={e => setF({ ...f, namePoll: e.target.checked })} />出資者から馬名を募集する</label>
          <button className="btn primary" disabled={busy}>募集を始める</button>
        </form>
      </section>
      <section>
        <h2 className="sec">自分の募集</h2>
        {data.mine.length === 0 ? <Empty>募集はありません。</Empty> : <ul className="holders">{data.mine.map(o => <li key={o.id}><span><a href={'#/club/' + o.id}>{o.horseName}</a><small> {o.state === 'OPEN' ? <>{o.sold}/{o.total - o.ownerKeep}口 あと<Countdown ms={o.remainingMs} at={at} /></> : o.state === 'ACTIVE' ? `走行中 賞金${fmtG(o.totalPrize)}` : o.state}</small></span>{o.state === 'OPEN' && <button className="btn quiet" onClick={() => cancel(o)} disabled={busy}>取り消す</button>}</li>)}</ul>}
        <h2 className="sec">出資している馬</h2>
        {data.holdings.length === 0 ? <Empty>ありません。<a href="#/clubs"> 一口馬主を見る</a></Empty> : <ul className="holders">{data.holdings.map(o => <li key={o.id}><a href={'#/club/' + o.id}>{o.horseName}</a><b>{o.mine.shares}口 / 配当 {fmtG(o.mine.earned)}</b></li>)}</ul>}
        {data.open.length > 0 && <><h2 className="sec">ほかの人の募集</h2><ul className="holders">{data.open.slice(0, 8).map(o => <li key={o.id}><a href={'#/club/' + o.id}>{o.horseName}</a><b>1口 {fmtG(o.price)}</b></li>)}</ul></>}
      </section>
    </div>
  );
}

function TeamManage() {
  const { data, err, reload } = usePoll(() => p.get('team'), 15000, []);
  const [run, busy] = useAction();
  const [name, setName] = useState('');
  const [color, setColor] = useState('#2f6fda');
  const act = async (path, body, msg) => { if (await run(() => p.post('team/' + path, body), msg)) reload(); };
  if (err) return <Err e={err} />;
  if (!data) return <Empty>読み込み中…</Empty>;
  const mine = data.mine;
  return (
    <div className="two">
      <section>
        {mine ? <div className="panel"><h3><i className="swatch" style={{ background: mine.color }} />{mine.name}</h3>
          <ul className="holders">{mine.members.map(m => <li key={m.name}>{m.name}{m.leader && <small> 代表</small>}</li>)}</ul>
          <p className="note">通算 {mine.all?.runs || 0}走 {mine.all?.wins || 0}勝 / 賞金 {fmtG(mine.all?.prize || 0)}</p>
          <button className="btn quiet" disabled={busy} onClick={() => confirm('事務所を抜けますか?') && act('leave', {}, '抜けました')}>抜ける</button></div>
          : <form className="panel" onSubmit={e => { e.preventDefault(); act('create', { name, color }, '事務所を作りました'); }}><h3>事務所を作る</h3>
            <p className="note">所属する人たちの馬の成績が合算されて、事務所対抗ランキングに載ります。</p>
            <label>名前<input value={name} onChange={e => setName(e.target.value)} maxLength={16} required /></label>
            <label>色<input type="color" value={color} onChange={e => setColor(e.target.value)} /></label>
            <button className="btn primary" disabled={busy}>作る</button></form>}
      </section>
      <section><h2 className="sec">事務所の一覧</h2>
        {data.teams.length === 0 ? <Empty>まだありません。</Empty> : <ul className="holders">{data.teams.map(t => <li key={t.id}><span><i className="swatch" style={{ background: t.color }} />{t.name}<small> {t.members.length}人</small></span>{!mine && <button className="btn" disabled={busy} onClick={() => act('join', { team: t.id }, '参加しました')}>入る</button>}</li>)}</ul>}
        <h2 className="sec">今月のランキング</h2>
        <ol className="comments">{data.ranking.slice(0, 5).map(r => <li key={r.id}>{r.rank}位 {r.name} — {fmtG(r.prize)}({r.wins}勝)</li>)}</ol></section>
    </div>
  );
}

// ================================================================= レース(登録・取り消し・馬券)
function Races() {
  const { data, err, at, reload } = usePoll(() => p.get('schedule'), 4000, []);
  const [openId, setOpenId] = useState('');
  if (err) return <Err e={err} />;
  if (!data) return <Empty>読み込み中…</Empty>;
  const mine = [];
  for (const r of [...data.registration, ...data.auto]) for (const h of r.horses) if (h.entered) mine.push({ r, h });
  return (
    <div className="two">
      <section>
        <h2 className="sec">出走登録</h2>
        <p className="note">出走登録は、そのレースの受付が締め切られるまでいつでも取り消せます(登録料は戻ります)。先のレースにも登録できて、いま走っている馬も次のレースへ登録できます。定員を超えたら抽選で、ユーザーの馬が優先して残ります。</p>
        {data.registration.length === 0 && <Empty>受付中のレースはまだありません。</Empty>}
        <div className="cards">{data.registration.map(r => <EntryCard key={r.instance} r={r} at={at} open={openId === r.instance} onToggle={() => setOpenId(openId === r.instance ? '' : r.instance)} reload={reload} />)}</div>
        {data.auto.length > 0 && <>
          <h2 className="sec">自動開催(定員がそろえば開く)</h2>
          <div className="cards">{data.auto.map(r => <EntryCard key={r.instance} r={r} at={at} open={openId === r.instance} onToggle={() => setOpenId(openId === r.instance ? '' : r.instance)} reload={reload} />)}</div>
        </>}
      </section>
      <section>
        <h2 className="sec">登録中の馬</h2>
        {mine.length === 0 ? <Empty>登録している馬はいません。</Empty> :
          <ul className="holders">{mine.map(({ r, h }) => <li key={r.instance + h.id}><span>{h.name}<small> {r.race}　{r.times && r.times.tStart ? fmtClock(r.times.tStart) + (r.times.approx ? 'ごろ発走' : '発走') : ''}</small></span><b>{(h.styles.find(s => s.style === h.enteredStyle) || {}).label || ''}</b></li>)}</ul>}
        <h2 className="sec">開催中のレース</h2>
        {data.live.length === 0 ? <Empty>いま走路を使っているレースはありません。</Empty> :
          <ul className="holders live-list">{data.live.map(l => <li key={l.instance}><span><Grade g={l.grade} label={l.gradeLabel} /> {l.race}<small> {l.venue}　{l.state}　<Countdown ms={l.remainingMs} at={at} />{l.mine && l.mine.length ? '　あなたの馬が出走' : ''}</small></span>
            <span className="acts">{l.bet && <a className="btn primary" href={'#/my/race/' + l.instance}>馬券を買う</a>}<a className="btn" href={'#/watch/' + l.instance}>観戦</a></span></li>)}</ul>}
        {data.rotation.length > 0 && <><h2 className="sec">このあとの予定</h2><ul className="holders">{data.rotation.map(v => <li key={v.venue}><span>{v.venue}</span><small>{v.next.map(n => n.race).join(' → ')}</small></li>)}</ul></>}
      </section>
    </div>
  );
}

function EntryCard({ r, at, open, onToggle, reload }) {
  const [run, busy] = useAction();
  const [styles, setStyles] = useState({});
  const t = r.times;
  const enteredN = r.horses.filter(h => h.entered).length;
  const act = async (path, h, msg) => { if (await run(() => p.post('race/' + path, { instance: r.instance, horse: h.id, style: styles[h.id] || h.best }), msg)) reload(); };
  return (
    <article className="race-row tone-reg entry-card">
      <div className="rr-main">
        <div className="rr-title"><Grade g={r.grade} label={r.gradeLabel} /><h3>{r.race}</h3>{r.slot && <span className="tag event">{r.slot}</span>}{r.auto && <span className="tag">自動開催</span>}{enteredN > 0 && <span className="tag">あなたの馬 {enteredN}頭</span>}</div>
        <div className="rr-meta">{r.venue}　{r.surface}{r.distance}m　{r.age}　賞金 {fmtG(r.prize)}　登録料 {fmtG(r.fee)}</div>
        {t && <TimeStrip t={t} stateKey={r.state} />}
        <div className="rr-meta">{t && t.queuePos > 0 ? `${t.queuePos}つ先のレース　` : ''}登録 {r.entries}頭 / 定員{r.max}頭{r.entries > r.max ? '　抽選になります' : ''}</div>
        {open && <ul className="entry-horses">
          {r.horses.length === 0 && <li className="note">登録できる馬がいません。</li>}
          {r.horses.map(h => <li key={h.id} className={h.entered ? 'in' : ''}>
            <span className="hn">{h.name}</span>
            {h.entered ? <><small className="note">{(h.styles.find(s => s.style === h.enteredStyle) || {}).label}で登録済み</small><button className="btn quiet" disabled={busy} onClick={() => act('cancel', h, '登録を取り消しました')}>取り消す</button></>
              : h.ok ? <><select aria-label={h.name + 'の脚質'} value={styles[h.id] || h.best} onChange={e => setStyles({ ...styles, [h.id]: e.target.value })}>{h.styles.map(s => <option key={s.style} value={s.style}>{s.label}(適性{s.apt})</option>)}</select>
                <button className="btn primary" disabled={busy} onClick={() => act('enter', h, h.name + 'を登録しました')}>登録</button></>
                : <small className="note">{h.reason}</small>}
          </li>)}
        </ul>}
      </div>
      <div className="rr-side">
        <div className="count"><Countdown ms={r.remainingMs} at={at} /></div><small className="note">登録締切まで</small>
        <button className="btn" onClick={onToggle} aria-expanded={open}>{open ? '閉じる' : '馬を登録'}</button>
      </div>
    </article>
  );
}
