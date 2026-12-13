import { useEffect } from 'react';
import { v } from './api.js';
import { Bib, Countdown, fmtTime, usePoll } from './ui.jsx';

// OBSのブラウザソースに貼る、背景が透明の配信用画面。解像度 1920x1080 を想定(拡大縮小も効く)。
function useTransparent() {
  useEffect(() => { document.documentElement.classList.add('obs'); return () => document.documentElement.classList.remove('obs'); }, []);
}
const qs = () => new URLSearchParams((location.hash.split('?')[1]) || '');

export function ObsLive() {
  useTransparent();
  const venue = qs().get('venue') || '';
  const { data: d, at } = usePoll(() => v.get('live/' + encodeURIComponent(venue)), 1500, [venue]);
  if (!d) return null;
  if (!d.instance) return <div className="obs-wrap"><div className="obs-idle">次のレースを準備しています</div><Ticker news={d.news} casts={d.casts} /></div>;
  const ent = d.entrants || [];
  const order = d.order;
  return (
    <div className="obs-wrap">
      <header className="obs-head">
        <div><span className="obs-grade">{d.grade}</span><h1>{d.race}</h1>
          <p>{d.venue}　{d.surface}{d.distance}m{d.conditions ? '　' + d.conditions : ''}{d.slot ? `　【${d.slot}】` : ''}{d.sponsor ? `　提供 ${d.sponsor}` : ''}</p></div>
        <div className={'obs-state s-' + d.state}><b>{d.stateLabel}</b><span className="mono"><Countdown ms={d.remainingMs} at={at} /></span></div>
      </header>
      {order ? (
        <ol className="obs-board result">{order.map(o => <li key={o.number}><span className={'ord r' + o.rank}>{o.rank}</span><Bib n={o.number} gate={ent.find(e => e.number === o.number)?.gate} size="l" /><span className="nm">{o.name}</span><span className="mono">{fmtTime(o.time)}</span></li>)}</ol>
      ) : (
        <ol className="obs-board">{[...ent].sort((a, b) => a.number - b.number).map(e => <li key={e.number}><Bib n={e.number} gate={e.gate} size="l" /><span className="nm">{e.name}<small>{e.jockey}</small></span><span className="mk">{e.mark}</span><span className="pop">{e.pop}人気</span><b className="mono">{e.winOdds.toFixed(1)}</b></li>)}</ol>
      )}
      <Ticker news={d.news} casts={d.casts} />
    </div>
  );
}

function Ticker({ news, casts }) {
  const lines = [...(casts || []).map(c => `🎙 ${c.name}: ${c.text}`), ...(news || []).map(n => n.text)];
  if (!lines.length) return null;
  return <footer className="obs-ticker"><div className="track">{[...lines, ...lines].map((l, i) => <span key={i}>{l}</span>)}</div></footer>;
}

export function ObsRanking() {
  useTransparent();
  const { data } = usePoll(() => v.get('ranking/pred?period=month&sort=profit&who=all'), 10000, []);
  const items = (data?.items || []).slice(0, 8);
  return (
    <div className="obs-wrap compact"><h1 className="obs-title">今月の予想ランキング</h1>
      <ol className="obs-board">{items.map(r => <li key={r.rank}><span className={'ord r' + r.rank}>{r.rank}</span><span className="nm">{r.name}</span><b className={'mono ' + (r.profit >= 0 ? 'win' : 'lose')}>{r.profit >= 0 ? '+' : ''}{r.profit.toLocaleString()}G</b><span className="mono">{r.rate}%</span></li>)}</ol></div>
  );
}

export function ObsNews() {
  useTransparent();
  const { data } = usePoll(() => v.get('news?limit=8'), 5000, []);
  const items = data?.items || [];
  return <div className="obs-wrap compact"><ol className="obs-news">{items.map(n => <li key={n.id}>{n.text}</li>)}</ol></div>;
}

export function ObsHelp() {
  const base = location.origin + location.pathname;
  return (
    <div className="stack"><h2 className="sec">OBS用の画面</h2>
      <p className="note">OBSの「ブラウザ」ソースにアドレスを貼り、幅1920・高さ1080にします。背景は透明です。</p>
      <ul className="comments">
        <li><b>レース中継</b><br /><code>{base}#/obs/live</code>　(競馬場を絞るなら <code>?venue=tokyo</code>)</li>
        <li><b>予想ランキング</b><br /><code>{base}#/obs/ranking</code></li>
        <li><b>ニュース</b><br /><code>{base}#/obs/news</code></li>
      </ul>
    </div>
  );
}
