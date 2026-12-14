import { useEffect, useMemo, useRef, useState } from 'react';
import { p, v } from './api.js';
import { Bib, Countdown, Empty, Err, Grade, JackpotBanner, TimeStrip, fmtDate, fmtDur, fmtG, fmtTime, gateColors, rankClass, useAction, usePoll, useToast } from './ui.jsx';
import { LoginPanel, NeedLogin, useAuth } from './auth.jsx';
import { UndergroundOffer } from './underground.jsx';

export const go = path => { location.hash = '#' + path; };
const Link = ({ to, children, className }) => <a href={'#' + to} className={className}>{children}</a>;

const STATE_TONE = { REGISTRATION: 'reg', PREP: 'bet', TRANSFER: 'bet', STABLE: 'bet', PADDOCK: 'bet', GATE: 'live', RACING: 'live', RESULT: 'done', RETURN: 'done' };

// ================================================================= ホーム
export function Home() {
  const { data: board, err, at } = usePoll(() => v.get('board'), 3000, []);
  const { data: slots } = usePoll(() => v.get('slots'), 20000, []);
  const { data: news } = usePoll(() => v.get('news?limit=12'), 8000, []);
  const items = board?.items || [];
  return (
    <div className="home">
      <section className="main-col">
        <h2 className="sec">いまのレース</h2>
        <Err e={err} />
        {board && items.length === 0 && <Empty>いま受け付け中のレースはありません。次のレースの準備ができるまでお待ちください。</Empty>}
        <div className="cards">{items.map(r => <RaceRow key={r.instance} r={r} at={at} />)}</div>
        {(slots?.items || []).length > 0 && <>
          <h2 className="sec">競馬の日</h2>
          <div className="cards">{slots.items.map(s => <SlotRow key={s.id} s={s} />)}</div>
        </>}
      </section>
      <aside className="side-col">
        <h2 className="sec">ニュース</h2>
        <NewsList items={news?.items || []} />
      </aside>
    </div>
  );
}

function RaceRow({ r, at }) {
  const tone = STATE_TONE[r.stateKey] || 'reg';
  const watch = ['RACING', 'RESULT', 'RETURN', 'GATE'].includes(r.stateKey);
  return (
    <article className={'race-row tone-' + tone + (r.jp && r.jp.on ? ' jackpot' : '')}>
      <div className="rr-main">
        <div className="rr-title">
          <Grade g={r.grade} label={r.gradeLabel} />
          <h3>{r.race}</h3>
          {r.slot && <span className="tag event">{r.slot}</span>}
          {r.invite && <span className="tag">招待制</span>}
        </div>
        <JackpotBanner jp={r.jp} />
        <div className="rr-meta">{r.venue}　{r.surface}{r.distance}m　{r.stateKey === 'REGISTRATION' ? '' : r.field + '頭立て　'}{r.sponsor ? `　提供: ${r.sponsor}` : ''}{r.bonus ? `　スポンサー賞 ${fmtG(r.bonus)}` : ''}</div>
        <TimeStrip t={r.times} stateKey={r.stateKey} />
        {r.headline && <p className="rr-head">{r.headline}</p>}
        {r.stateKey === 'REGISTRATION' && <div className="rr-meta">{r.times && r.times.queuePos > 0 ? `${r.times.queuePos}つ先のレース　` : ''}登録 {r.entryCount}頭 / 定員{r.maxField}頭{r.entryCount > r.maxField ? '(抽選になります)' : ''}</div>}
        {r.entries.length > 0 && <div className="rr-entries">{r.entries.map(e => <span key={e.horseId} className="chip">{e.name}</span>)}</div>}
      </div>
      <div className="rr-side">
        <div className="state"><span className={'dot ' + tone} />{r.state}</div>
        <div className="count"><Countdown ms={r.remainingMs} at={at} /></div>
        {r.stateKey === 'REGISTRATION' && <small className="note">登録締切まで</small>}
        {r.betting && <Link to={'/race/' + r.instance} className="btn primary">出馬表・馬券</Link>}
        {watch && <Link to={'/watch/' + r.instance} className="btn">観戦する</Link>}
      </div>
    </article>
  );
}

function SlotRow({ s }) {
  const when = new Date(s.startMs);
  return (
    <article className="race-row tone-event">
      <div className="rr-main">
        <div className="rr-title"><span className="tag event">競馬の日</span><h3>{s.name}</h3></div>
        <div className="rr-meta">{s.race}({s.grade})　{s.venue}　{when.getMonth() + 1}/{when.getDate()} {String(when.getHours()).padStart(2, '0')}:{String(when.getMinutes()).padStart(2, '0')} 発走　{s.when}</div>
        <p className="rr-head">{s.note}{s.sponsor ? `  提供: ${s.sponsor}` : ''}{s.bonus ? `  スポンサー賞 ${fmtG(s.bonus)}` : ''}</p>
        {s.invite.length > 0 && <div className="rr-entries">招待: {s.invite.map(n => <span key={n} className="chip">{n}</span>)}</div>}
      </div>
      <div className="rr-side"><div className="count"><Countdown ms={s.startMs - Date.now()} at={Date.now()} prefix="発走まで " /></div>
        {s.instance && <Link to={'/race/' + s.instance} className="btn">出走表を見る</Link>}</div>
    </article>
  );
}

export function NewsList({ items }) {
  if (!items.length) return <Empty>まだニュースはありません。</Empty>;
  return (
    <ol className="news">{items.map(n => (
      <li key={n.id} className={'news-' + n.kind}>
        <time>{fmtDate(n.ms)}</time>
        <span>{n.link && n.link.startsWith('race:') ? <Link to={'/result/' + n.link.slice(5)}>{n.text}</Link> : n.link && n.link.startsWith('club:') ? <Link to={'/club/' + n.link.slice(5)}>{n.text}</Link> : n.link && n.link.startsWith('horse:') ? <Link to={'/horse/' + n.link.slice(6)}>{n.text}</Link> : n.text}</span>
      </li>))}</ol>
  );
}

// ================================================================= 出馬表・馬券
const TYPE_HINT = { WIN: '1着の馬', PLACE: '3着以内の馬', QUINELLA: '1・2着の2頭(順不同)', EXACTA: '1着→2着(順番どおり)', WIDE: '3着以内の2頭', TRIO: '1〜3着の3頭(順不同)', TRIFECTA: '1着→2着→3着(順番どおり)' };

/** 馬券の画面。視聴者(mode なし)も、オーナー(mode="player")も同じ画面。オーナーは自分の馬の能力が見え、残高はマイページの残高。 */
export function Race({ id, mode }) {
  const player = mode === 'player';
  const auth = useAuth();
  const me = player ? { name: 'owner', balance: 0 } : auth.me;
  const { refresh, setBalance } = auth;
  const { data: d, err, at, reload } = usePoll(() => (player ? p.get('betting/' + id) : v.get('race/' + id)), 4000, [id, me?.name, player]);
  const [open, setOpen] = useState(null);
  const [type, setType] = useState('WIN');
  const [picks, setPicks] = useState([]);
  const [amount, setAmount] = useState(100);
  const [loginOpen, setLoginOpen] = useState(false);
  const [run, busy] = useAction();
  const bt = useMemo(() => (d?.betTypes || []).find(t => t.type === type) || { count: 1, ordered: false }, [d, type]);
  useEffect(() => setPicks([]), [type]);
  if (err && !d) return <div className="stack"><Err e={err} />{player ? <Link to="/my" className="btn">オーナーのページへ</Link> : <Link to="/results" className="btn">結果を見る</Link>}</div>;
  if (!d) return <Empty>読み込み中…</Empty>;
  const toggle = n => setPicks(ps => {
    if (ps.includes(n)) return ps.filter(x => x !== n);
    if (ps.length >= bt.count) return bt.count === 1 ? [n] : [...ps.slice(1), n];
    return [...ps, n];
  });
  const balance = player ? d.balance : me?.balance;
  const maxBet = Math.min(d.maxBet || 1e9, me ? balance : 1e9);
  const cost = amount;
  const buy = async () => {
    if (!me) return setLoginOpen(true);
    if (picks.length !== bt.count) return run(async () => { throw new Error(`${bt.count}頭選んでください`); });
    const r = await run(() => (player ? p : v).post('bet', { instance: id, type, picks, amount }), '馬券を買いました');
    if (r) { if (!player && r.balance != null) setBalance(r.balance); setPicks([]); reload(); if (!player) refresh(); }
  };
  const entrants = d.entrants;
  return (
    <div className="race-page">
      <header className="race-head">
        {player && <Link to="/my" className="back">← オーナーのページ</Link>}
        <div className="rr-title"><Grade g={d.grade} label={d.gradeLabel} /><h1>{d.race}</h1>{d.slot && <span className="tag event">{d.slot}</span>}</div>
        <JackpotBanner jp={d.jp} big />
        <div className="rr-meta">{d.venue}　{d.surface}{d.distance}m　{d.conditions}　<span className="state-pill">{d.state}</span> <Countdown ms={d.remainingMs} at={at} /></div>
        <TimeStrip t={d.times} stateKey={d.stateKey} />
        {d.open ? <p className="bet-clock">馬券の締切まで <b className="mono"><Countdown ms={d.betRemainingMs} at={at} /></b></p>
          : d.betOpensInMs > 0 ? <p className="bet-clock">馬券の発売開始まで <b className="mono"><Countdown ms={d.betOpensInMs} at={at} /></b></p> : null}
        {d.headline && <p className="rr-head">{d.headline}</p>}
        {(d.pace || d.trackNote) && <p className="note">{d.pace}　{d.trackNote}</p>}
        {d.sponsor && <p className="note">提供: {d.sponsor}{d.bonus ? `　スポンサー賞 ${fmtG(d.bonus)}` : ''}</p>}
        {!d.open && <div className="callout">この レースの馬券はもう買えません。 <Link to={'/watch/' + id}>観戦する</Link></div>}
      </header>
      <div className="race-grid">
        <section className="entrants">
          <h2 className="sec">出馬表</h2>
          <p className="note">能力の数字は見られません。過去の成績と、牧場の人たちのコメントが手がかりです。{d.appraisalLevel <= 0 ? '' : ''}</p>
          <ul className="entrant-list">
            {entrants.map(e => (
              <li key={e.number} className={'entrant' + (picks.includes(e.number) ? ' picked' : '') + (e.own ? ' own' : '')}>
                <div className="e-row">
                  <button className="pick" aria-pressed={picks.includes(e.number)} aria-label={`${e.number}番 ${e.name} を選ぶ`} onClick={() => d.open && toggle(e.number)} disabled={!d.open}>
                    <Bib n={e.number} gate={e.gate} size="l" />
                    {picks.includes(e.number) && bt.ordered && <span className="order">{picks.indexOf(e.number) + 1}</span>}
                  </button>
                  <div className="e-main">
                    <div className="e-name"><Link to={'/horse/' + e.horseId}>{e.name}</Link>{e.mark && <span className="mark">{e.mark}</span>}{e.own && <span className="tag">あなたの馬</span>}{e.club && <Link to={'/club/' + e.club.offer} className="tag event">一口 {e.club.sold}/{e.club.total}</Link>}</div>
                    <div className="e-sub">{e.sexAge}　{e.jockey}　{e.style}　{e.owner && <span>馬主 {e.owner}</span>}</div>
                    <div className="e-form">
                      <span className="rec">{e.record.runs}戦{e.record.wins}勝{e.record.g1Wins ? `(G1 ${e.record.g1Wins})` : ''}</span>
                      <span className="spark" aria-label="直近の着順">{(e.results || []).slice(0, 5).map((r, i) => <i key={i} className={'sp ' + rankClass(r.rank)} title={`${r.race} ${r.rank}着`}>{r.rank}</i>)}</span>
                      <span className="look">{e.look}</span>
                    </div>
                  </div>
                  <div className="e-odds"><b className="mono">{e.winOdds.toFixed(1)}</b><small>単勝</small><span className="pop">{e.pop}番人気</span></div>
                  <button className="more" aria-expanded={open === e.number} onClick={() => setOpen(open === e.number ? null : e.number)}>{open === e.number ? '閉じる' : '詳しく'}</button>
                </div>
                {open === e.number && <EntrantDetail e={e} />}
              </li>))}
          </ul>
        </section>
        <aside className="slip">
          <div className="slip-box">
            <h2 className="sec">馬券</h2>
            <div className="types">{d.betTypes.map(t => <button key={t.type} className={type === t.type ? 'on' : ''} onClick={() => setType(t.type)}>{t.label}</button>)}</div>
            <p className="note">{TYPE_HINT[type]}。{bt.count}頭選びます。</p>
            <div className="slip-picks">{picks.length === 0 ? <span className="note">左の馬番を押して選びます</span> : picks.map((n, i) => <span key={n} className="pk">{bt.ordered && <small>{i + 1}着</small>}<Bib n={n} gate={entrants.find(x => x.number === n)?.gate} /></span>)}</div>
            <div className="amount">
              <label>金額<input type="number" min={d.unit} step={d.unit} max={maxBet} value={amount} onChange={e => setAmount(Math.max(0, Math.floor(+e.target.value / d.unit) * d.unit))} /></label>
              <div className="presets">{[100, 300, 500, 1000].map(a => <button key={a} onClick={() => setAmount(a)}>{a}</button>)}</div>
            </div>
            <div className="sumline"><span>払い込み</span><b>{fmtG(cost)}</b></div>
            <div className="sumline"><span>残高</span><b>{me ? fmtG(balance) : '—'}</b></div>
            <button className="btn primary wide" disabled={busy || !d.open || amount < d.unit} onClick={buy}>{me ? '買う' : 'ログインして買う'}</button>
            {d.maxBet < 1e8 && <p className="note small">1枚あたり {fmtG(d.maxBet)} まで</p>}
            {loginOpen && !me && <LoginPanel compact onDone={() => setLoginOpen(false)} />}
          </div>
          {d.tickets.length > 0 && <div className="slip-box"><h2 className="sec">このレースの馬券</h2><ul className="tickets">{d.tickets.map((t, i) => <li key={i}><span>{t.label}</span><b>{fmtG(t.amount)}</b>{t.settled && <em className={t.payout ? 'win' : ''}>{t.payout ? '+' + fmtG(t.payout) : 'はずれ'}</em>}</li>)}</ul></div>}
        </aside>
      </div>
    </div>
  );
}

function EntrantDetail({ e }) {
  return (
    <div className="e-detail">
      <div className="e-comments">
        <h4>牧場の人のコメント</h4>
        {e.own && e.ownStats ? <p className="own-stats">あなたの馬の能力: {['speed:スピード', 'stamina:スタミナ', 'power:パワー', 'wit:賢さ', 'flex:柔軟'].map(s => { const [k, l] = s.split(':'); return `${l} ${e.ownStats[k]}`; }).join(' / ')}</p> : null}
        {e.comments && e.comments.length ? <ul>{e.comments.map((c, i) => <li key={i}>{c}</li>)}</ul> : <p className="note">{e.comment || 'この馬のコメントはまだありません。'}</p>}
        {e.comment && e.comments && e.comments.length > 0 && <p className="note">新聞: {e.comment}</p>}
      </div>
      {e.profile && e.profile.note ? <div className="e-profile"><h4>今日のレースに向けた見立て</h4><p>{e.profile.note}</p></div> : null}
      <div className="e-results">
        <h4>過去のレース</h4>
        {e.results && e.results.length ? <table className="tbl"><thead><tr><th>日付</th><th>レース</th><th>距離</th><th>着</th><th>タイム</th><th>上り</th><th>人気</th></tr></thead>
          <tbody>{e.results.map((r, i) => <tr key={i}><td>{fmtDate(r.ms)}</td><td>{r.race}<small> {r.gradeLabel}</small></td><td>{r.surface}{r.distance}</td><td className={rankClass(r.rank)}>{r.rank}/{r.field}</td><td className="mono">{fmtTime(r.time)}</td><td className="mono">{r.last3f ? r.last3f.toFixed(1) : '-'}</td><td>{r.pop || '-'}</td></tr>)}</tbody></table>
          : <p className="note">まだ走っていません。</p>}
      </div>
    </div>
  );
}

// ================================================================= 観戦(リプレイ)
export function Watch({ id }) {
  const [rp, setRp] = useState(null);
  const [wait, setWait] = useState(null);
  const startRef = useRef(0);
  const canvas = useRef(null);
  const [now, setNow] = useState(0);
  const [zoom, setZoom] = useState(false);
  const zoomRef = useRef(false); zoomRef.current = zoom;
  const { data: board, at } = usePoll(() => v.get('board'), 3000, []);
  const inst = (board?.items || []).find(x => x.instance === id);
  useEffect(() => {
    let alive = true, timer = 0;
    const load = async () => {
      try {
        const j = await v.get('replay/' + id);
        if (!alive) return;
        const total = Math.max(...j.horses.map(h => h.finish)) * 1000;
        startRef.current = j.elapsedMs > total + 15000 ? Date.now() : Date.now() - j.elapsedMs;
        setRp(j); setWait(null);
      } catch (e) {
        if (!alive) return;
        if (e.status === 409) { setWait('発走までお待ちください'); timer = setTimeout(load, 2000); } else setWait(e.message);
      }
    };
    load();
    return () => { alive = false; clearTimeout(timer); };
  }, [id]);
  const total = rp ? Math.max(...rp.horses.map(h => h.finish)) : 0;
  const elapsed = rp ? (Date.now() - startRef.current) / 1000 : 0;
  useEffect(() => {
    if (!rp) return undefined;
    let raf = 0;
    const draw = () => {
      const t = (Date.now() - startRef.current) / 1000;
      drawRace(canvas.current, rp, t, zoomRef.current);
      setNow(Math.floor(t * 4));
      if (t < total + 6) raf = requestAnimationFrame(draw); else drawRace(canvas.current, rp, total + 6, zoomRef.current);
    };
    raf = requestAnimationFrame(draw);
    return () => cancelAnimationFrame(raf);
  }, [rp, total]);
  useEffect(() => { if (rp && canvas.current && (Date.now() - startRef.current) / 1000 > total + 6) drawRace(canvas.current, rp, total + 6, zoom); }, [zoom]);
  // 放送風のトラッキング(上部の順位帯+先頭集団を追うカメラ+全景バー)。重なった馬は少しずらして描く
  const bc = useRef(null);
  useEffect(() => {
    if (!rp || !bc.current || !window.KeibaBroadcast) return undefined;
    const h = window.KeibaBroadcast.mount(bc.current, rp, () => (Date.now() - startRef.current) / 1000);
    return () => h.destroy();
  }, [rp]);
  const lines = rp ? rp.commentary.filter(l => l.t <= elapsed).slice(-4) : [];
  const done = rp && elapsed >= total;
  const order = rp ? orderAt(rp, elapsed) : [];
  return (
    <div className="watch">
      <header className="race-head"><div className="rr-title"><h1>{rp ? rp.race : inst ? inst.race : 'レース観戦'}</h1></div>
        <div className="rr-meta">{rp ? `${rp.distance}m` : ''}　{inst && <><span className="state-pill">{inst.state}</span> <Countdown ms={inst.remainingMs} at={at} /></>}</div></header>
      {!rp && <div className="callout live">{wait || '読み込み中…'}{inst && inst.betting && <> 　<Link to={'/race/' + id}>出馬表へ</Link></>}</div>}
      {rp && <div className="broadcast" ref={bc} />}
      {rp && <div className="watch-grid">
        <div className="track-wrap"><h3 className="sec small">コース全体</h3><canvas ref={canvas} className="track" role="img" aria-label="レースの再生" />
          {rp.course && <button className="btn quiet zoom-btn" onClick={() => setZoom(z => !z)} aria-pressed={zoom}>{zoom ? 'コース全体' : '先頭を拡大'}</button>}</div>
        <ol className="live-order" aria-live="off">{order.map((o, i) => <li key={o.number}><span className="ord">{i + 1}</span><Bib n={o.number} gate={o.gate} /><span className="nm">{o.name}</span><small className="mono">{o.rem > 0 ? `残り${Math.max(0, Math.round(o.rem))}m` : fmtTime(o.finish)}</small></li>)}</ol>
        <div className="commentary" aria-live="polite">{lines.map((l, i) => <p key={l.t + '-' + i} className={l.emphasis ? 'em' : ''}>{l.text}</p>)}</div>
      </div>}
      {done && <div className="callout">ゴール! <Link to={'/result/' + id}>結果を見る</Link></div>}
      <p className="note small">{now >= 0 ? '' : ''}リプレイは約4コマ/秒の記録を滑らかにつないで表示しています。</p>
    </div>
  );
}

function posAt(h, simT, fps) {
  const f = simT * fps, i = Math.floor(f), a = Math.min(h.pos.length - 1, Math.max(0, i)), b = Math.min(h.pos.length - 1, a + 1), k = Math.min(1, Math.max(0, f - i));
  return { pos: (h.pos[a] + (h.pos[b] - h.pos[a]) * k) / 10, lane: (h.lane[a] + (h.lane[b] - h.lane[a]) * k) / 10 };
}
function orderAt(rp, t) {
  const sim = t / rp.timeScale;
  const arr = rp.horses.map(h => {
    const p = posAt(h, sim, rp.fps).pos;
    const fin = t >= h.finish;
    return { number: h.number, gate: h.gate, name: h.name, finish: h.finish, rem: fin ? 0 : rp.distance - p, key: fin ? 1e6 - h.finish : p };
  });
  arr.sort((x, y) => y.key - x.key);
  return arr;
}
/** コース上の位置 → 平面座標[m]。core/CourseLayout.pointAt と同じ式(直線2本+半円コーナー2つの周回路)。 */
function coursePoint(c, u, lane) {
  u = ((u % c.loop) + c.loop) % c.loop;
  const R = c.radius, F = c.front, K = Math.PI * R;
  let x, z, th;
  if (u < F) { x = u; z = -lane; th = 0; }
  else if (u < F + K) { const a = (u - F) / R, r = R + lane; x = F + r * Math.sin(a); z = R - r * Math.cos(a); th = a; }
  else if (u < F + K + c.back) { x = F - (u - F - K); z = 2 * R + lane; th = Math.PI; }
  else { const a = (u - F - K - c.back) / R, r = R + lane; x = -r * Math.sin(a); z = R + r * Math.cos(a); th = Math.PI + a; }
  if (!c.clockwise) { z = -z; th = -th; }
  return [x, z, th];
}

function drawRace(cv, rp, t, zoom) {
  if (!cv) return;
  const c = rp.course;
  if (!c || !c.loop) return drawStraight(cv, rp, t);
  const dpr = window.devicePixelRatio || 1, W = cv.clientWidth;
  // 外ラチまで含む外形から、縮尺を決める
  const pts = [];
  for (let u = 0; u < c.loop; u += c.loop / 240) { pts.push(coursePoint(c, u, 0)); pts.push(coursePoint(c, u, c.width)); }
  let minX = 1e9, maxX = -1e9, minZ = 1e9, maxZ = -1e9;
  for (const [x, z] of pts) { minX = Math.min(minX, x); maxX = Math.max(maxX, x); minZ = Math.min(minZ, z); maxZ = Math.max(maxZ, z); }
  const pad = 22, sc = (W - pad * 2) / (maxX - minX), H = Math.round((maxZ - minZ) * sc + pad * 2);
  if (cv.width !== Math.round(W * dpr) || cv.height !== Math.round(H * dpr)) { cv.width = Math.round(W * dpr); cv.height = Math.round(H * dpr); cv.style.height = H + 'px'; }
  const g = cv.getContext('2d');
  g.setTransform(dpr, 0, 0, dpr, 0, 0);
  const css = getComputedStyle(document.documentElement);
  const turf = css.getPropertyValue('--turf').trim() || '#1E6B4A', ink = css.getPropertyValue('--ink').trim() || '#111';
  const dirt = c.surface === 'DIRT';
  let P = (u, lane) => { const [x, z, th] = coursePoint(c, u, lane); return [pad + (x - minX) * sc, pad + (z - minZ) * sc, th]; };
  let rad = Math.max(8, Math.min(13, sc * 4.2));
  const sim = t / rp.timeScale;
  if (zoom) {   // 先頭の馬を中心に拡大(コースはそのまま周回路として描く)
    let lead = 0, ll = c.width / 3; for (const h of rp.horses) { const q = posAt(h, sim, rp.fps), pp = t >= h.finish ? rp.distance : q.pos; if (pp >= lead) { lead = pp; ll = q.lane; } }
    const [lx, lz] = coursePoint(c, c.startU + Math.min(lead, rp.distance + 40), Math.max(1, Math.min(c.width - 1, ll))), k = sc * 6;
    P = (u, lane) => { const [x, z, th] = coursePoint(c, u, lane); return [W / 2 + (x - lx) * k, H / 2 + (z - lz) * k, th]; };
    rad = Math.max(9, Math.min(15, k * 1.6));
  }
  g.clearRect(0, 0, W, H);
  const ring = lane => { g.beginPath(); const n = 360; for (let i = 0; i <= n; i++) { const [x, y] = P(c.loop * i / n, lane); i ? g.lineTo(x, y) : g.moveTo(x, y); } g.closePath(); };
  // 馬場: 外周と内周のあいだ(偶奇塗り)
  g.save(); g.beginPath();
  for (const lane of [c.width, 0]) { const n = 360; for (let i = 0; i <= n; i++) { const [x, y] = P(c.loop * i / n, lane); i ? g.lineTo(x, y) : g.moveTo(x, y); } g.closePath(); }
  g.fillStyle = dirt ? '#9a7550' : turf; g.fill('evenodd'); g.restore();
  // 内馬場
  ring(0); g.fillStyle = css.getPropertyValue('--card').trim() ? 'rgba(30,107,74,.12)' : '#eef'; g.fill();
  // ラチ
  g.lineWidth = 1.6; g.strokeStyle = '#fff'; ring(0); g.stroke(); ring(c.width); g.stroke();
  // ハロン棒(200mごと、ゴールからの残り距離)
  g.font = '10px "Zen Kaku Gothic New", sans-serif'; g.textAlign = 'center'; g.textBaseline = 'middle';
  for (let m = 200; m < rp.distance; m += 200) {
    const u = c.finishU - m, [x, y] = P(u, 0), [x2, y2] = P(u, c.width);
    g.strokeStyle = 'rgba(255,255,255,.35)'; g.lineWidth = 1; g.beginPath(); g.moveTo(x, y); g.lineTo(x2, y2); g.stroke();
  }
  // スタート線とゴール板
  const [sx, sy] = P(c.startU, 0), [sx2, sy2] = P(c.startU, c.width);
  g.strokeStyle = '#ffd34d'; g.lineWidth = 2; g.beginPath(); g.moveTo(sx, sy); g.lineTo(sx2, sy2); g.stroke();
  const [gx, gy] = P(c.finishU, 0), [gx2, gy2] = P(c.finishU, c.width);
  for (let i = 0; i < 8; i++) { const a = i / 8, b = (i + 1) / 8; g.strokeStyle = i % 2 ? '#fff' : '#111'; g.lineWidth = 4; g.beginPath(); g.moveTo(gx + (gx2 - gx) * a, gy + (gy2 - gy) * a); g.lineTo(gx + (gx2 - gx) * b, gy + (gy2 - gy) * b); g.stroke(); }
  g.fillStyle = '#fff'; if (!zoom) g.fillText(`${c.name}　周長${Math.round(c.loop)}m　${c.clockwise ? '右回り' : '左回り'}`, W / 2, H / 2);
  // 馬: スタート地点から、記録された位置とレーンのとおりに走る
  const r = rad;
  const sorted = [...rp.horses].sort((a, b) => b.number - a.number);
  for (const h of sorted) {
    const { pos, lane } = posAt(h, sim, rp.fps);
    const fin = t >= h.finish;
    if (fin && t - h.finish > 8) continue;   // ゴール後は少し流して、画面から外す
    const run = fin ? rp.distance + Math.min(1, (t - h.finish) / 4) * 45 : Math.min(rp.distance, pos);
    const [x, y] = P(c.startU + run, Math.max(0.6, Math.min(c.width - 0.6, lane)));
    const [bg, fg, bd] = gateColors(h.gate);
    g.beginPath(); g.arc(x, y, r, 0, Math.PI * 2); g.fillStyle = bg; g.fill(); g.lineWidth = 1.6; g.strokeStyle = bd || 'rgba(255,255,255,.9)'; g.stroke();
    g.fillStyle = fg; g.font = `700 ${Math.round(r * 1.05)}px "Zen Kaku Gothic New", sans-serif`; g.fillText(String(h.number), x, y + 0.5);
  }
  g.textBaseline = 'alphabetic';
  g.fillStyle = ink;
}

/** コース情報がないときの予備(まっすぐなレーン表示) */
function drawStraight(cv, rp, t) {
  if (!cv) return;
  const dpr = window.devicePixelRatio || 1, W = cv.clientWidth, n = rp.horses.length, laneH = Math.max(26, Math.min(40, 360 / n)), H = laneH * n + 44;
  if (cv.width !== Math.round(W * dpr) || cv.height !== Math.round(H * dpr)) { cv.width = Math.round(W * dpr); cv.height = Math.round(H * dpr); cv.style.height = H + 'px'; }
  const g = cv.getContext('2d');
  g.setTransform(dpr, 0, 0, dpr, 0, 0);
  const css = getComputedStyle(document.documentElement);
  const turf = css.getPropertyValue('--turf').trim() || '#1E6B4A', rail = css.getPropertyValue('--rail').trim() || '#ddd', ink = css.getPropertyValue('--ink').trim() || '#111';
  g.clearRect(0, 0, W, H);
  const x0 = 38, x1 = W - 26, top = 28;
  for (let i = 0; i < n; i++) { g.fillStyle = i % 2 ? turf : turf + 'DD'; g.globalAlpha = 0.9; g.fillRect(x0 - 10, top + i * laneH, x1 - x0 + 20, laneH); }
  g.globalAlpha = 1;
  g.fillStyle = ink; g.font = '11px "Zen Kaku Gothic New", sans-serif'; g.textAlign = 'center';
  for (let m = 0; m <= rp.distance; m += 200) { const x = x0 + (x1 - x0) * m / rp.distance; g.fillStyle = 'rgba(255,255,255,.28)'; g.fillRect(x, top, 1, laneH * n); g.fillStyle = ink; g.fillText(m === 0 ? 'START' : String(rp.distance - m), x, 16); }
  // ゴール板(市松)
  for (let i = 0; i < n * 2; i++) { g.fillStyle = i % 2 ? '#fff' : '#111'; g.fillRect(x1, top + i * laneH / 2, 5, laneH / 2); }
  const sim = t / rp.timeScale;
  const sorted = [...rp.horses].sort((a, b) => a.gate - b.gate || a.number - b.number);
  sorted.forEach((h, i) => {
    const { pos, lane } = posAt(h, sim, rp.fps);
    const fin = t >= h.finish;
    const frac = fin ? 1 : Math.min(1, pos / rp.distance);
    const over = fin ? Math.min(1, (t - h.finish) / 3) * 0.04 : 0;
    const x = x0 + (x1 - x0) * (frac + over), y = top + i * laneH + laneH / 2 + Math.max(-1, Math.min(1, (lane - 3) * 0.05)) * laneH * 0.15;
    const [bg, fg, bd] = gateColors(h.gate);
    g.beginPath(); g.arc(x, y, laneH * 0.36, 0, Math.PI * 2); g.fillStyle = bg; g.fill(); g.lineWidth = 2; g.strokeStyle = bd || 'rgba(255,255,255,.85)'; g.stroke();
    g.fillStyle = fg; g.font = `700 ${Math.round(laneH * 0.38)}px "Zen Kaku Gothic New", sans-serif`; g.textAlign = 'center'; g.textBaseline = 'middle'; g.fillText(String(h.number), x, y + 1);
    g.textBaseline = 'alphabetic';
  });
  g.fillStyle = rail;
}

// ================================================================= 結果
export function Results() {
  const { data, err } = usePoll(() => v.get('results?limit=40'), 8000, []);
  const items = data?.items || [];
  return (
    <div className="stack"><h2 className="sec">レース結果</h2><Err e={err} />
      {data && items.length === 0 && <Empty>まだ結果がありません。</Empty>}
      <div className="cards">{items.filter(r => !r.auto).map(r => (
        <Link key={r.instance} to={'/result/' + r.instance} className={'result-card' + (r.jackpot ? ' jackpot' : '')}>
          <div className="rr-title"><Grade g={r.grade} label={r.gradeLabel} /><h3>{r.name}</h3>{r.slot && <span className="tag event">競馬の日</span>}</div>
          <div className="rr-meta">{r.venue}　{r.surface}{r.distance}m　{fmtDate(r.ms)}</div>
          <div className="podium">{r.order.slice(0, 3).map(o => <span key={o.rank}><i className={rankClass(o.rank)}>{o.rank}</i><Bib n={o.number} gate={o.gate} size="s" />{o.name}</span>)}</div>
        </Link>))}</div>
    </div>
  );
}

export function ResultDetail({ id }) {
  const { data: r, err } = usePoll(() => v.get('result/' + id), 0, [id]);
  if (err) return <Err e={err} />;
  if (!r) return <Empty>読み込み中…</Empty>;
  return (
    <div className="stack">
      <header className="race-head"><div className="rr-title"><Grade g={r.grade} label={r.gradeLabel} /><h1>{r.name}</h1></div>
        <div className="rr-meta">{r.venue}　{r.surface}{r.distance}m　{fmtDate(r.ms)}　{r.pace}</div>{r.headline && <p className="rr-head">{r.headline}</p>}</header>
      <table className="tbl big"><thead><tr><th>着</th><th>馬番</th><th>馬名</th><th>騎手</th><th>脚質</th><th>タイム</th><th>着差</th><th>上り3F</th><th>人気</th><th>単勝</th></tr></thead>
        <tbody>{r.order.map(o => <tr key={o.number}><td className={rankClass(o.rank)}>{o.rank}</td><td><Bib n={o.number} gate={o.gate} /></td><td><Link to={'/horse/' + o.horseId}>{o.name}</Link><small> {o.owner}</small></td><td>{o.jockey}</td><td>{o.style}</td><td className="mono">{fmtTime(o.time)}</td><td className="mono">{o.margin || ''}</td><td className="mono">{o.last3f ? o.last3f.toFixed(1) : '-'}</td><td>{o.pop || '-'}</td><td className="mono">{o.odds ? o.odds.toFixed(1) : '-'}</td></tr>)}</tbody></table>
    </div>
  );
}

// ================================================================= 馬
export function Horse({ id }) {
  const { me, refresh } = useAuth();
  const { data: h, err, reload } = usePoll(() => v.get('horse/' + id), 0, [id, me?.name]);
  const [run, busy] = useAction();
  if (err) return <Err e={err} />;
  if (!h) return <Empty>読み込み中…</Empty>;
  const cheer = async () => { if (await run(() => v.post('cheer', { horse: id }), '応援しました!')) { reload(); refresh(); } };
  return (
    <div className="stack">
      <header className="race-head"><h1>{h.name}</h1>
        <div className="rr-meta">{h.sexLabel || ''}　{h.age ? h.age + '歳' : ''}　{h.coat}　{h.owner ? <>馬主 {h.ownerKey ? <Link to={'/owner/' + encodeURIComponent(h.ownerKey)}>{h.owner}</Link> : h.owner}</> : ''}　{h.retired ? '引退' : ''}</div>
        {h.record && <p className="rr-head">{h.record.runs}戦{h.record.wins}勝(G1 {h.record.g1Wins}勝)　獲得賞金 {fmtG(h.record.earnings)}</p>}
        <div className="row"><button className="btn" disabled={busy || !me} onClick={cheer}>📣 応援する ({h.cheers})</button>{!me && <span className="note">応援はログインが必要です</span>}{h.club && <Link to={'/club/' + h.club.offer} className="tag event">一口馬主 {h.club.sold}/{h.club.total}口</Link>}</div></header>
      <div className="two">
        <section><h2 className="sec">牧場の人のコメント</h2>{h.comments && h.comments.length ? <ul className="comments">{h.comments.map((c, i) => <li key={i}>{c}</li>)}</ul> : <Empty>コメントはありません</Empty>}
          {h.ownStats && <p className="own-stats">あなたの馬の能力: {['speed:スピード', 'stamina:スタミナ', 'power:パワー', 'wit:賢さ', 'flex:柔軟'].map(s => { const [k, l] = s.split(':'); return `${l} ${h.ownStats[k]}`; }).join(' / ')}</p>}
          {h.pedigree && <><h2 className="sec">血統</h2><p className="note">{h.lineage}　父 {h.sireId ? <Link to={'/horse/' + h.sireId}>{h.sireName || h.sire?.name || '?'}</Link> : (h.sire?.name || '?')}　母 {h.damId ? <Link to={'/horse/' + h.damId}>{h.damName || h.dam?.name || '?'}</Link> : (h.dam?.name || '?')}</p></>}
          {h.children && h.children.length > 0 && <><h2 className="sec">子ども({h.childCount}頭)</h2><ul className="holders">{h.children.map(k => <li key={k.id}><Link to={'/horse/' + k.id}>{k.name}</Link><small> {k.sex} 馬主 {k.owner || '-'}</small><b>{k.runs}戦{k.wins}勝</b></li>)}</ul></>}</section>
        <section><h2 className="sec">これまでのレース</h2>
          {h.results && h.results.length ? <table className="tbl"><thead><tr><th>日付</th><th>レース</th><th>着</th><th>タイム</th><th>人気</th></tr></thead>
            <tbody>{h.results.map((r, i) => <tr key={i}><td>{fmtDate(r.ms)}</td><td>{r.instance ? <Link to={'/result/' + r.instance}>{r.race}</Link> : r.race}<small> {r.gradeLabel} {r.surface}{r.distance}</small></td><td className={rankClass(r.rank)}>{r.rank}/{r.field}</td><td className="mono">{fmtTime(r.time)}</td><td>{r.pop || '-'}</td></tr>)}</tbody></table> : <Empty>まだ走っていません</Empty>}</section>
      </div>
    </div>
  );
}

// ================================================================= ユーザー・馬主・馬の検索
export function Search({ base }) {
  const [q, setQ] = useState('');
  const [k, setK] = useState('');
  const { data, err } = usePoll(() => v.get('lookup?q=' + encodeURIComponent(k)), 0, [k]);
  return (
    <div className="stack"><h2 className="sec">ユーザー・馬を探す</h2>
      <p className="note">ユーザー、CPU馬主、馬の名前の一部で探せます。馬の能力は見られません(牧場の人のコメントだけです)。</p>
      <form className="row" onSubmit={e => { e.preventDefault(); setK(q.trim()); }}><input value={q} onChange={e => setQ(e.target.value)} placeholder="名前の一部" aria-label="探す名前" /><button className="btn">探す</button></form>
      <Err e={err} />{!data && <Empty>読み込み中…</Empty>}
      {data && <div className="two">
        <section><h2 className="sec">馬主({data.owners.length})</h2>{data.owners.length === 0 ? <Empty>見つかりません</Empty> : <ul className="holders">{data.owners.map(o => <li key={o.key}><span><Link to={'/owner/' + encodeURIComponent(o.key)}>{o.name}</Link> {o.kind === 'cpu' && <span className="tag">CPU</span>}</span><b>{o.horses}頭 {o.wins}勝</b></li>)}</ul>}</section>
        <section><h2 className="sec">馬({data.horses.length})</h2>{data.horses.length === 0 ? <Empty>見つかりません</Empty> : <ul className="holders">{data.horses.map(h => <li key={h.id}><span><Link to={'/horse/' + h.id}>{h.name}</Link><small> {h.sex} 馬主 {h.owner || '-'}</small></span><b>{h.runs}戦{h.wins}勝{h.g1Wins ? `(G1 ${h.g1Wins})` : ''}</b></li>)}</ul>}</section>
      </div>}
    </div>
  );
}

export function Owner({ id }) {
  const { data: o, err } = usePoll(() => v.get('lookup/owner/' + encodeURIComponent(id)), 0, [id]);
  if (err) return <Err e={err} />;
  if (!o) return <Empty>読み込み中…</Empty>;
  return (
    <div className="stack">
      <header className="race-head"><h1>{o.name}</h1><div className="rr-meta">{o.kind === 'cpu' ? 'CPU馬主' : 'ユーザー'}　持ち馬 {o.horseCount}頭</div>
        <p className="rr-head">通算 {o.runs}戦{o.wins}勝(G1 {o.g1Wins}勝)　獲得賞金 {fmtG(o.earnings)}</p><p className="note">{o.note}</p></header>
      <div className="two">
        <section><h2 className="sec">クラスごとの勝利</h2>{o.byClass.length ? <ul className="holders">{o.byClass.map(c => <li key={c.grade}><span>{c.grade}</span><b>{c.wins}勝</b></li>)}</ul> : <Empty>まだ勝っていません</Empty>}
          <h2 className="sec">直近の勝ち</h2>{o.recentWins.length ? <ul className="holders">{o.recentWins.map((r, i) => <li key={i}><span>{fmtDate(r.ms)} {r.race}<small> {r.gradeLabel}</small></span><Link to={'/horse/' + r.horseId}>{r.horse}</Link></li>)}</ul> : <Empty>なし</Empty>}
          <h2 className="sec">売り出し中の馬</h2>{o.forSale.length ? <ul className="holders">{o.forSale.map((s, i) => <li key={i}><span><Link to={'/horse/' + s.horseId}>{s.horse}</Link><small> {s.kind} {s.note}</small></span><b>{fmtG(s.price)}</b></li>)}</ul> : <Empty>なし</Empty>}</section>
        <section><h2 className="sec">持ち馬</h2><ul className="holders">{o.horses.map(h => <li key={h.id}><span><Link to={'/horse/' + h.id}>{h.name}</Link><small> {h.sex} {h.role}</small></span><b>{h.runs}戦{h.wins}勝</b></li>)}</ul>
          <h2 className="sec">出たレースと着順</h2>{o.entries.length ? <table className="tbl"><thead><tr><th>日付</th><th>レース</th><th>馬</th><th>着</th><th>タイム</th></tr></thead><tbody>{o.entries.map((r, i) => <tr key={i}><td>{fmtDate(r.ms)}</td><td>{r.race}<small> {r.gradeLabel}</small></td><td><Link to={'/horse/' + r.horseId}>{r.horse}</Link></td><td className={rankClass(r.rank)}>{r.rank}/{r.field}</td><td className="mono">{fmtTime(r.time)}</td></tr>)}</tbody></table> : <Empty>まだ出走していません</Empty>}</section>
      </div>
    </div>
  );
}

// ================================================================= 一口馬主
export function Clubs() {
  const [tab, setTab] = useState('open');
  const { data, err, at } = usePoll(() => v.get('clubs?state=' + tab), 5000, [tab]);
  return (
    <div className="stack"><h2 className="sec">一口馬主</h2>
      <p className="note">まだ走っていない馬に、1口ずつ出資します。募集が締まると馬はすぐ競走馬になり、賞金は口数に応じて配当されます。</p>
      <div className="seg"><button className={tab === 'open' ? 'on' : ''} onClick={() => setTab('open')}>募集中</button><button className={tab === 'active' ? 'on' : ''} onClick={() => setTab('active')}>走っている馬</button></div>
      <Err e={err} />{data && data.items.length === 0 && <Empty>{tab === 'open' ? '募集中の馬はいません。' : 'まだいません。'}</Empty>}
      <div className="cards">{(data?.items || []).map(o => <ClubCard key={o.id} o={o} at={at} />)}</div></div>
  );
}
function ClubCard({ o, at }) {
  const pct = Math.round((o.sold / Math.max(1, o.total - o.ownerKeep)) * 100);
  return (
    <Link to={'/club/' + o.id} className="club-card">
      <div className="rr-title"><h3>{o.horseName}</h3>{o.namePoll && <span className="tag">馬名募集</span>}{o.mine.shares > 0 && <span className="tag event">{o.mine.shares}口 出資中</span>}</div>
      <div className="rr-meta">馬主 {o.ownerName || '—'}　1口 {fmtG(o.price)}</div>
      <div className="bar" aria-label={`${pct}%`}><i style={{ width: pct + '%' }} /></div>
      <div className="rr-meta">{o.state === 'OPEN' ? <>{o.sold}/{o.total - o.ownerKeep}口　あと <Countdown ms={o.remainingMs} at={at} /></> : <>出資 {o.sold}口　累計賞金 {fmtG(o.totalPrize)}</>}</div>
    </Link>
  );
}

export function ClubDetail({ id }) {
  const { me, refresh, setBalance } = useAuth();
  const { data: o, err, at, reload } = usePoll(() => v.get('club/' + id), 5000, [id, me?.name]);
  const [n, setN] = useState(1);
  const [nm, setNm] = useState('');
  const [run, busy] = useAction();
  if (err && !o) return <Err e={err} />;
  if (!o) return <Empty>読み込み中…</Empty>;
  const hr = o.horse || {};
  const act = async (path, body, msg) => { const r = await run(() => v.post('club/' + path, { offer: id, ...body }), msg); if (r) { if (r.balance != null) setBalance(r.balance); reload(); refresh(); } };
  const room = Math.min(o.available, Math.max(0, o.maxHold - o.mine.shares));
  return (
    <div className="stack">
      <header className="race-head"><div className="rr-title"><h1>{o.horseName}</h1>{o.namePoll && o.state === 'OPEN' && <span className="tag">馬名を募集中</span>}</div>
        <div className="rr-meta">馬主 {o.ownerName}　1口 {fmtG(o.price)}　全{o.total}口(馬主 {o.ownerKeep}口)　出資者 {o.holderCount}人</div>
        <div className="bar big"><i style={{ width: Math.round(o.sold / Math.max(1, o.total - o.ownerKeep) * 100) + '%' }} /></div>
        <p className="rr-head">{o.state === 'OPEN' ? <>残り {o.available}口　締切まで <Countdown ms={o.remainingMs} at={at} /></> : o.state === 'ACTIVE' ? <>走っています。累計賞金 {fmtG(o.totalPrize)}</> : o.state === 'CANCELLED' ? '募集は取り消されました' : '終了しました'}</p></header>
      <div className="two">
        <section>
          {o.state === 'OPEN' && <NeedLogin why="出資するにはログインしてください。">
            <div className="panel"><h3>出資する</h3>
              {o.mine.owner ? <p className="note">あなたの募集です。</p> : <>
                <p className="note">いま {o.mine.shares}口 持っています(上限 {o.maxHold}口)。残高 {fmtG(me?.balance)}</p>
                <div className="row"><label>口数<input type="number" min={1} max={Math.max(1, room)} value={n} onChange={e => setN(Math.max(1, Math.min(room || 1, +e.target.value)))} /></label><b>{fmtG(n * o.price)}</b>
                  <button className="btn primary" disabled={busy || room < 1} onClick={() => act('buy', { n }, '出資しました')}>出資する</button></div></>}
            </div></NeedLogin>}
          {o.namePoll && (o.state === 'OPEN' || o.finalName) && <div className="panel"><h3>馬名{o.finalName ? `: ${o.finalName} に決まりました` : 'の投票'}</h3>
            <ul className="cands">{o.candidates.map(c => <li key={c.name}><b>{c.name}</b><span>{c.votes}票</span>{o.state === 'OPEN' && o.mine.shares > 0 && <button className="btn" disabled={busy || o.mine.vote === c.name} onClick={() => act('vote', { name: c.name }, '投票しました')}>{o.mine.vote === c.name ? '投票済み' : '投票'}</button>}</li>)}
              {o.candidates.length === 0 && <li className="note">まだ候補がありません。</li>}</ul>
            {o.state === 'OPEN' && o.mine.shares > 0 && <form className="row" onSubmit={e => { e.preventDefault(); act('name', { name: nm }, '候補を出しました'); setNm(''); }}><input value={nm} onChange={e => setNm(e.target.value)} placeholder="馬名の候補(2〜9文字)" maxLength={9} /><button className="btn" disabled={busy || nm.length < 2}>候補を出す</button></form>}
            {o.state === 'OPEN' && o.mine.shares === 0 && <p className="note small">出資すると候補を出して投票できます(票の重みは持ち口数)。</p>}</div>}
          {o.state !== 'OPEN' && o.mine.shares > 0 && <div className="panel"><h3>あなたの出資</h3><p>{o.mine.shares}口　これまでの配当 {fmtG(o.mine.earned)}</p></div>}
          {o.holders.length > 0 && <div className="panel"><h3>出資者</h3><ul className="holders">{o.holders.map((h, i) => <li key={i}>{h.name}<b>{h.shares}口</b></li>)}</ul></div>}
        </section>
        <section><h2 className="sec">馬の情報</h2>
          <p className="note">能力は見られません。コメントと血統が手がかりです。</p>
          {hr.comments && hr.comments.length ? <ul className="comments">{hr.comments.map((c, i) => <li key={i}>{c}</li>)}</ul> : <Empty>コメントなし</Empty>}
          {hr.pedigree && <p className="note">{hr.lineage}　父 {hr.sire?.name || '?'}　母 {hr.dam?.name || '?'}</p>}
          {hr.siblings && hr.siblings.length > 0 && <><h3>きょうだい</h3><ul className="holders">{hr.siblings.slice(0, 6).map(s => <li key={s.id}><Link to={'/horse/' + s.id}>{s.name}</Link><b>{s.runs}戦{s.wins}勝</b></li>)}</ul></>}
        </section>
      </div>
    </div>
  );
}

// ================================================================= ランキング・殿堂
export function Ranking() {
  const [tab, setTab] = useState('pred');
  const [period, setPeriod] = useState('month');
  const [sort, setSort] = useState('profit');
  const [who, setWho] = useState('all');
  const { data, err } = usePoll(() => v.get(tab === 'pred' ? `ranking/pred?period=${period}&sort=${sort}&who=${who}` : `ranking/teams?period=${period}`), 10000, [tab, period, sort, who]);
  const items = data?.items || [];
  return (
    <div className="stack"><h2 className="sec">ランキング</h2>
      <div className="row wrap"><div className="seg"><button className={tab === 'pred' ? 'on' : ''} onClick={() => setTab('pred')}>予想</button><button className={tab === 'teams' ? 'on' : ''} onClick={() => setTab('teams')}>事務所対抗</button></div>
        <div className="seg"><button className={period === 'month' ? 'on' : ''} onClick={() => setPeriod('month')}>今月</button><button className={period === 'all' ? 'on' : ''} onClick={() => setPeriod('all')}>通算</button></div>
        {tab === 'pred' && <><div className="seg">{[['profit', '収支'], ['rate', '回収率'], ['hits', '的中数']].map(([k, l]) => <button key={k} className={sort === k ? 'on' : ''} onClick={() => setSort(k)}>{l}</button>)}</div>
          <div className="seg"><button className={who === 'all' ? 'on' : ''} onClick={() => setWho('all')}>みんな</button><button className={who === 'viewers' ? 'on' : ''} onClick={() => setWho('viewers')}>視聴者だけ</button></div></>}</div>
      <Err e={err} />{data && items.length === 0 && <Empty>まだ記録がありません。</Empty>}
      {tab === 'pred' ? <table className="tbl big"><thead><tr><th>順位</th><th>名前</th><th>収支</th><th>回収率</th><th>的中</th><th>購入</th></tr></thead>
        <tbody>{items.map(r => <tr key={r.rank}><td className={rankClass(r.rank)}>{r.rank}</td><td>{r.name}{r.viewer && <small> 視聴者</small>}</td><td className={'mono ' + (r.profit >= 0 ? 'win' : 'lose')}>{r.profit >= 0 ? '+' : ''}{r.profit.toLocaleString()}G</td><td className="mono">{r.rate}%</td><td className="mono">{r.hits}/{r.n}</td><td className="mono">{fmtG(r.staked)}</td></tr>)}</tbody></table>
        : <table className="tbl big"><thead><tr><th>順位</th><th>事務所</th><th>賞金</th><th>勝利</th><th>G1</th><th>出走</th><th>所属</th></tr></thead>
          <tbody>{items.map(r => <tr key={r.id}><td className={rankClass(r.rank)}>{r.rank}</td><td><i className="swatch" style={{ background: r.color || '#888' }} />{r.name}</td><td className="mono">{fmtG(r.prize)}</td><td className="mono">{r.wins}</td><td className="mono">{r.g1}</td><td className="mono">{r.runs}</td><td className="mono">{r.members}人</td></tr>)}</tbody></table>}
    </div>
  );
}

export function Hof() {
  const { data, err } = usePoll(() => v.get('hof'), 20000, []);
  const items = data?.items || [];
  return (
    <div className="stack"><h2 className="sec">引退式・殿堂</h2><p className="note">G1を勝つなど、実績を残して引退した馬の記録です。</p><Err e={err} />
      {data && items.length === 0 && <Empty>まだ引退式を迎えた馬はいません。</Empty>}
      <div className="cards">{items.map(c => (
        <article key={c.horseId + c.ms} className="hof-card"><div className="rr-title"><h3><Link to={'/horse/' + c.horseId}>{c.name}</Link></h3><span className="tag">{c.sex}</span>{c.club && <span className="tag event">一口馬</span>}</div>
          <div className="rr-meta">{c.owner ? '馬主 ' + c.owner + '　' : ''}{fmtDate(c.ms)} 引退</div>
          <p className="rr-head">{c.runs}戦{c.wins}勝(G1 {c.g1Wins}勝)　獲得賞金 {fmtG(c.earnings)}</p>
          {c.titles.length > 0 && <div className="rr-entries">{c.titles.map(t => <span key={t} className="chip">{t}</span>)}</div>}</article>))}</div></div>
  );
}

// ================================================================= マイ(視聴者)
export function Me() {
  const auth = useAuth();
  const { me } = auth;
  const { data: t, reload } = usePoll(() => (me ? v.get('tickets') : Promise.resolve(null)), 15000, [me?.name]);
  const { data: n } = usePoll(() => (me ? v.get('notices') : Promise.resolve(null)), 15000, [me?.name]);
  const [old, setOld] = useState('');
  const [nw, setNw] = useState('');
  const [run, busy] = useAction();
  const toast = useToast();
  const [ugOpen, setUgOpen] = useState(false);   // 裏パスポートの場面。出たら、閉じるまで出したままにする(買ったあとの一言も見せる)
  const ugOffer = !!me?.ug?.offer;
  useEffect(() => { if (ugOffer) setUgOpen(true); }, [ugOffer]);
  if (!auth.ready) return <Empty>読み込み中…</Empty>;
  if (!me) return <div className="stack"><h2 className="sec">はじめる</h2><LoginPanel /></div>;
  const st = me.pred?.all || {};
  const ug = me.ug || {};
  return (
    <div className="stack">
      {ugOpen && <UndergroundOffer ug={ug} onClose={() => { setUgOpen(false); auth.refresh(); }} />}
      <header className="race-head"><h1>{me.name}</h1>
        <div className="wallet"><div><small>残高</small><b className="mono">{fmtG(me.balance)}</b></div>
          <div><small>次の収入</small><b className="mono"><Countdown ms={me.nextIncomeMs - Date.now()} at={Date.now()} /> / +{fmtG(me.incomeG)}</b></div>
          <div><small>通算成績</small><b className="mono">{st.hits || 0}的中 / {st.n || 0}枚</b></div>
          <div><small>今日の応援</small><b className="mono">あと{me.cheersLeft}回</b></div>
          {ug.has && <div className="ug-have"><small>裏パスポート</small><b>所持</b></div>}</div>
</header>
      <div className="two">
        <section><h2 className="sec">馬券の履歴</h2>
          {t && t.items.length === 0 && <Empty>まだ馬券を買っていません。</Empty>}
          <ul className="tickets long">{(t?.items || []).map(x => <li key={x.id}><span>{x.race}<small> {x.label}</small></span><b>{fmtG(x.amount)}</b>{x.settled ? <em className={x.payout > 0 ? 'win' : ''}>{x.payout > 0 ? (x.refund ? '返金 ' : '+') + fmtG(x.payout) : 'はずれ'}</em> : <em className="wait">結果待ち</em>}</li>)}</ul></section>
        <section><h2 className="sec">出資中の馬</h2>
          {me.holdings.length === 0 ? <Empty>まだ出資していません。<Link to="/clubs"> 一口馬主を見る</Link></Empty> : <ul className="holders">{me.holdings.map(o => <li key={o.id}><Link to={'/club/' + o.id}>{o.horseName}</Link><b>{o.mine.shares}口 / 配当 {fmtG(o.mine.earned)}</b></li>)}</ul>}
          <h2 className="sec">お知らせ</h2>
          {(n?.items || []).length === 0 ? <Empty>お知らせはありません。</Empty> : <ul className="comments">{n.items.slice(0, 12).map((x, i) => <li key={i}><small>{fmtDate(x.ms)}</small> {x.text}</li>)}</ul>}
          <h2 className="sec">パスワードを変える</h2>
          <form className="panel" onSubmit={async e => { e.preventDefault(); const r = await run(() => v.post('password', { old, new: nw })); if (r) { toast('パスワードを変更しました。ログインし直します'); const name = me.name; await auth.logout(); try { await auth.login(name, nw); } catch { /* 手動で */ } setOld(''); setNw(''); reload(); } }}>
            <label>いまのパスワード<input type="password" value={old} onChange={e => setOld(e.target.value)} autoComplete="current-password" required /></label>
            <label>新しいパスワード<input type="password" value={nw} onChange={e => setNw(e.target.value)} autoComplete="new-password" minLength={8} required /></label>
            <button className="btn" disabled={busy}>変更する</button></form>
          <Link to="/badges" className="btn">バッジとプロフィールカード</Link> <button className="btn quiet" onClick={() => auth.logout()}>ログアウト(この端末の保存も消す)</button></section>
      </div>
    </div>
  );
}
