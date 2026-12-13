import { v } from './api.js';
import { Countdown, Empty, Err, usePoll } from './ui.jsx';
import { LoginPanel, useAuth } from './auth.jsx';

function Quest({ q }) {
  const pct = Math.min(100, Math.round(q.progress / Math.max(1, q.target) * 100));
  return (
    <li className={'qst t' + q.tier + (q.done ? ' done' : '')}>
      <div className="qst-head"><span className="qst-tier">{q.tierLabel}</span><b>{q.title.replace(/^【[^】]*】/, '')}</b></div>
      <div className="qst-bar" role="progressbar" aria-valuenow={pct} aria-valuemin={0} aria-valuemax={100}><i style={{ width: pct + '%' }} /></div>
      <div className="qst-foot"><span className="mono">{q.done ? '達成!' : q.progressText}</span><span className="qst-reward">{q.done ? '受け取り済み ' : '報酬 '}<b>{q.rewardText}</b></span></div>
    </li>
  );
}

// ================================================================= クエスト(日替わり・週替わり)
export function Quests() {
  const { me } = useAuth();
  const { data, err, at } = usePoll(() => (me ? v.get('quests') : Promise.resolve(null)), 8000, [me?.name]);
  if (!me) return <div className="stack"><h2 className="sec">クエスト</h2><p className="note">毎日・毎週、あなた用のクエストが自動で選ばれます。達成すると報酬が自動で入ります。</p><LoginPanel /></div>;
  if (err && !data) return <Err e={err} />;
  if (!data) return <Empty>読み込み中…</Empty>;
  if (!data.enabled) return <Empty>クエストは、いまお休み中です。</Empty>;
  return (
    <div className="stack quests"><h2 className="sec">クエスト</h2>
      <p className="note">日替わり{data.poolDaily}種・週替わり{data.poolWeekly}種の中から、あなた用に毎日・毎週、自動で選ばれます。達成すると報酬がすぐ入り、全部達成するとボーナスがあります。</p>
      <div className="wallet"><div><small>全達成の連続</small><b className="mono">{data.streak}日</b></div><div><small>達成した合計</small><b className="mono">{data.stats.done}個</b></div>
        <div><small>日替わり全達成</small><b className="mono">{data.stats.allDays}日</b></div><div><small>週替わり全達成</small><b className="mono">{data.stats.allWeeks}週</b></div></div>
      <section className="panel"><h3>きょうのクエスト <small>{data.dailyDone}/{data.daily.length}　あと <Countdown ms={data.dayResetMs} at={at} /></small></h3>
        <ul className="qst-list">{data.daily.map(q => <Quest key={q.id} q={q} />)}</ul>
        <p className="note small">全部達成のボーナス {data.dailyBonusText}(連続するほど増えます)</p></section>
      <section className="panel"><h3>今週のクエスト <small>{data.weeklyDone}/{data.weekly.length}　あと <Countdown ms={data.weekResetMs} at={at} /></small></h3>
        <ul className="qst-list">{data.weekly.map(q => <Quest key={q.id} q={q} />)}</ul>
        <p className="note small">全部達成のボーナス {data.weeklyBonusText}</p></section>
    </div>
  );
}
