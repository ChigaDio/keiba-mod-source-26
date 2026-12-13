import { useState } from 'react';
import { v } from './api.js';
import { Empty, Err, useAction, usePoll } from './ui.jsx';
import { NeedLogin, useAuth } from './auth.jsx';

const Link = ({ to, className, children }) => <a href={'#' + to} className={className}>{children}</a>;

// ================================================================= シンジケート(種牡馬の共同保有)
export function Syndicates() {
  const { me } = useAuth();
  const { data, err } = usePoll(() => v.get('syndicates'), 6000, [me?.name]);
  if (err && !data) return <Err e={err} />;
  if (!data) return <Empty>読み込み中…</Empty>;
  const lim = data.limits || {};
  return (
    <div className="stack"><h2 className="sec">シンジケート</h2>
      <p className="note">引退した種牡馬の「口」を、みんなで持ちます。種付けがあるたびに、種付け料の{lim.feeSharePct}%が口数に応じて出資者に配当されます。出資者は、そのお馬さんの種付け料が{lim.discountPct}%安くなります。口は出資者どうしで売り買いもできます(手数料{lim.tradeFeePct}%)。</p>
      {!data.enabled && <Empty>シンジケートは、いまお休み中です。</Empty>}
      {(data.holdings || []).length > 0 && <><h3>あなたの出資</h3><div className="cards">{data.holdings.map(o => <SynCard key={o.id} o={o} />)}</div></>}
      <h3>出資できるシンジケート</h3>
      {data.open.length === 0 && <Empty>いまはありません。種牡馬を持つオーナーがシンジケートを組むと、ここに並びます。</Empty>}
      <div className="cards">{data.open.map(o => <SynCard key={o.id} o={o} />)}</div>
    </div>
  );
}

function SynCard({ o }) {
  const sell = Math.max(1, o.total - o.ownerKeep);
  const pct = Math.round(o.sold / sell * 100);
  return (
    <Link to={'/syndicates/' + o.id} className="club-card syn-card">
      <div className="rr-title"><h3>{o.horseName}</h3>{o.mine.shares > 0 && <span className="tag event">{o.mine.shares}口 出資中</span>}{o.mine.owner && <span className="tag">あなたが馬主</span>}{o.available === 0 && <span className="tag">完売</span>}</div>
      <div className="rr-meta">馬主 {o.ownerName || '—'}　1口 <b>{o.priceText}</b>　種付け料 {fmtMoney(o.studFee)}</div>
      <div className="bar" aria-label={`${pct}%`}><i style={{ width: pct + '%' }} /></div>
      <div className="rr-meta">{o.sold}/{sell}口　種付け {o.matings}回　産駒の勝利 {o.wins}(G1 {o.g1})　配当の累計 {fmtMoney(o.paid)}</div>
    </Link>
  );
}

function fmtMoney(n) {
  n = Number(n) || 0;
  if (n < 10000) return n.toLocaleString('ja-JP') + 'G';
  const oku = Math.floor(n / 1e8), man = Math.floor((n % 1e8) / 1e4);
  return (oku ? oku.toLocaleString('ja-JP') + '億' : '') + (man ? man.toLocaleString('ja-JP') + '万' : '') + 'G';
}

export function SyndicateDetail({ id }) {
  const { me, refresh, setBalance } = useAuth();
  const { data: o, err, reload } = usePoll(() => v.get('syndicate/' + id), 6000, [id, me?.name]);
  const [n, setN] = useState(1);
  const [ln, setLn] = useState(1);
  const [lp, setLp] = useState('');
  const [run, busy] = useAction();
  if (err && !o) return <Err e={err} />;
  if (!o) return <Empty>読み込み中…</Empty>;
  const hr = o.horse || {};
  const act = async (path, body, msg) => { const r = await run(() => v.post('syndicate/' + path, { syn: id, ...body }), msg); if (r) { if (r.balance != null) setBalance(r.balance); reload(); refresh(); } };
  const active = o.state === 'ACTIVE';
  const room = Math.min(o.available, Math.max(0, o.maxHold - o.mine.shares));
  const spare = o.mine.shares - o.mine.listed;
  return (
    <div className="stack">
      <header className="race-head"><div className="rr-title"><h1>{o.horseName}</h1>{!active && <span className="tag">終了</span>}</div>
        <div className="rr-meta">馬主 {o.ownerName}　1口 <b>{o.priceText}</b>　全{o.total}口(馬主 {o.ownerKeep}口・合計 {o.valueText})　出資者 {o.holderCount}人</div>
        <div className="bar big"><i style={{ width: Math.round(o.sold / Math.max(1, o.total - o.ownerKeep) * 100) + '%' }} /></div>
        <p className="rr-head">{active ? <>売り出しの残り {o.available}口　種付け料 {fmtMoney(o.studFee)}(出資者は {o.discountPct}%引き)　種付け料の {o.feeSharePct}% を配当</> : <>終了しました({o.endReason})　配当の累計 {fmtMoney(o.paid)}</>}</p>
      </header>
      <div className="two">
        <section>
          {active && <NeedLogin why="出資するにはログインしてください。">
            {!o.mine.owner && <div className="panel"><h3>口を買う</h3>
              <p className="note">いま {o.mine.shares}口 持っています(上限 {o.maxHold}口)。残高 {fmtMoney(me?.balance)}</p>
              <div className="row"><label>口数<input type="number" min={1} max={Math.max(1, room)} value={n} onChange={e => setN(Math.max(1, Math.min(room || 1, +e.target.value)))} /></label><b>{fmtMoney(n * o.price)}</b>
                <button className="btn primary" disabled={busy || room < 1} onClick={() => act('buy', { n }, '出資しました')}>出資する</button></div></div>}
            {o.mine.owner && <div className="panel"><h3>あなたのシンジケート</h3><p className="note">種付けのたびに、出資者へ配当が入ります。出資者がいる間は解散できません。</p></div>}
            {o.mine.shares > 0 && <div className="panel"><h3>あなたの出資</h3><p>{o.mine.shares}口　これまでの配当 {fmtMoney(o.mine.earned)}</p>
              <form className="row" onSubmit={e => { e.preventDefault(); act('list', { n: ln, price: Number(lp) }, '掲示しました'); }}>
                <label>口数<input type="number" min={1} max={Math.max(1, spare)} value={ln} onChange={e => setLn(Math.max(1, Math.min(spare || 1, +e.target.value)))} /></label>
                <label>1口の希望価格(G)<input type="number" min={10000} value={lp} onChange={e => setLp(e.target.value)} placeholder={String(o.price)} /></label>
                <button className="btn" disabled={busy || spare < 1 || !lp}>転売に出す</button></form></div>}
          </NeedLogin>}
          <div className="panel"><h3>口の掲示板</h3>
            {o.listings.length === 0 ? <p className="note">出ている口はありません。</p> :
              <ul className="holders">{o.listings.map(l => <li key={l.id}>{l.seller}　{l.n}口　1口 {l.priceText}
                {l.mine ? <button className="btn" disabled={busy} onClick={() => act('unlist', { listing: l.id }, '取り下げました')}>取り下げる</button>
                  : active && me && !o.mine.owner && <button className="btn primary" disabled={busy} onClick={() => act('buyListing', { listing: l.id, n: 1 }, '1口買いました')}>1口買う</button>}</li>)}</ul>}
          </div>
          {o.holders.length > 0 && <div className="panel"><h3>出資者</h3><ul className="holders">{o.holders.map((h, i) => <li key={i}>{h.name}<b>{h.shares}口</b></li>)}</ul></div>}
        </section>
        <section><h2 className="sec">種牡馬の情報</h2>
          <p className="note">産駒の勝利 {o.wins}(G1 {o.g1})　種付け {o.matings}回</p>
          {hr.comments && hr.comments.length ? <ul className="comments">{hr.comments.map((c, i) => <li key={i}>{c}</li>)}</ul> : <Empty>コメントなし</Empty>}
          {hr.pedigree && <p className="note">{hr.lineage}　父 {hr.sire?.name || '?'}　母 {hr.dam?.name || '?'}</p>}
          <p><Link to={'/horse/' + o.horseId}>馬のページを見る</Link></p>
        </section>
      </div>
    </div>
  );
}
