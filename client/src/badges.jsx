import { useEffect, useMemo, useRef, useState } from 'react';
import { BASE, v } from './api.js';
import { Empty, Err, fmtDate, useAction, usePoll, useToast } from './ui.jsx';
import { LoginPanel, useAuth } from './auth.jsx';

const TIER = ['', 'ブロンズ', 'シルバー', 'ブルー', 'パープル', 'ゴールド'];
const cardUrl = name => BASE + '/v/api/profile/' + encodeURIComponent(name) + '.svg';
const pageUrl = name => location.origin + location.pathname + '#/u/' + encodeURIComponent(name);

function Tile({ b, pinned, onPin }) {
  const got = b.at != null;
  const pct = Math.min(100, Math.round((b.value / b.need) * 100));
  return (
    <li className={'bd t' + b.tier + (got ? ' got' : ' lock') + (pinned ? ' pin' : '')} title={b.desc}>
      <span className="bd-ico" aria-hidden="true">{b.icon}</span>
      <b>{b.name}</b>
      <small>{b.desc}</small>
      {got ? <small className="bd-meta">{fmtDate(b.at)} 獲得</small>
        : <><span className="bd-bar" role="progressbar" aria-valuenow={pct} aria-valuemin={0} aria-valuemax={100}><i style={{ width: pct + '%' }} /></span><small className="bd-meta mono">{b.value.toLocaleString('ja-JP')} / {b.need.toLocaleString('ja-JP')}</small></>}
      <small className="bd-rare">{TIER[b.tier]}・獲得 {b.rarity}%</small>
      {got && onPin && <button className={'btn quiet bd-pin' + (pinned ? ' on' : '')} onClick={() => onPin(b.id)} aria-pressed={pinned}>{pinned ? 'カードに表示中' : 'カードに載せる'}</button>}
    </li>
  );
}

async function savePng(name, toast) {
  try {
    const svg = await (await fetch(cardUrl(name))).text();
    const img = new Image();
    const url = URL.createObjectURL(new Blob([svg], { type: 'image/svg+xml' }));
    await new Promise((ok, ng) => { img.onload = ok; img.onerror = ng; img.src = url; });
    const cv = document.createElement('canvas'); cv.width = 1200; cv.height = 630;
    cv.getContext('2d').drawImage(img, 0, 0, 1200, 630);
    URL.revokeObjectURL(url);
    const a = document.createElement('a'); a.download = 'keiba-profile-' + name + '.png'; a.href = cv.toDataURL('image/png'); a.click();
    return true;
  } catch { toast('画像にできませんでした。カードを長押し(右クリック)で保存してください', true); return false; }
}

// ================================================================= 自分のバッジとプロフィール
export function Badges() {
  const auth = useAuth();
  const { me } = auth;
  const { data, err, reload } = usePoll(() => (me ? v.get('badges') : Promise.resolve(null)), 20000, [me?.name]);
  const [grp, setGrp] = useState('');
  const [onlyGot, setOnlyGot] = useState(false);
  const [bio, setBio] = useState(null);
  const [run, busy] = useAction();
  const toast = useToast();
  const [ver, setVer] = useState(0);
  useEffect(() => { if (data && bio === null) setBio(data.bio || ''); }, [data, bio]);
  const items = useMemo(() => (data?.items || []).filter(b => (!grp || b.group === grp) && (!onlyGot || b.at != null)), [data, grp, onlyGot]);
  if (!auth.ready) return <Empty>読み込み中…</Empty>;
  if (!me) return <div className="stack"><h2 className="sec">バッジを集めるには</h2><LoginPanel /></div>;
  const pins = data?.pin || [];
  const save = async patch => { const r = await run(() => v.post('profile', patch)); if (r) { reload(); setVer(x => x + 1); } return r; };
  const togglePin = id => {
    const next = pins.includes(id) ? pins.filter(x => x !== id) : [...pins, id].slice(-3);
    save({ pin: next });
  };
  const share = async what => {
    if (!data?.pub) { toast('先に「プロフィールを公開する」をオンにしてください', true); return; }
    let ok = true;
    if (what === 'link') { try { await navigator.clipboard.writeText(pageUrl(me.name)); toast('リンクをコピーしました'); } catch { toast(pageUrl(me.name)); } }
    else ok = await savePng(me.name, toast);
    if (ok) { v.post('share', {}).then(reload).catch(() => {}); }
  };
  return (
    <div className="stack badges">
      <header className="race-head"><h1>バッジ</h1>
        <div className="wallet"><div><small>獲得</small><b className="mono">{data ? data.earned : '–'} / {data ? data.total : '–'}</b></div>
          <div><small>的中率</small><b className="mono">{data ? data.stats.hitRate : '–'}%</b></div>
          <div><small>観戦</small><b className="mono">{data ? data.stats.watch : '–'}レース</b></div></div></header>
      <Err e={err} />
      {data && <section className="two">
        <div className="panel">
          <h2 className="sec">プロフィールカード</h2>
          <label>ひとこと(40字まで)<input value={bio ?? ''} maxLength={40} onChange={e => setBio(e.target.value)} placeholder="例: 穴馬が好きです" /></label>
          <label className="check"><input type="checkbox" checked={!!data.pub} onChange={e => save({ pub: e.target.checked })} /> プロフィールを公開する(オフの間は、あなた以外に見えません)</label>
          <p className="note small">公開されるのは、名前・ひとこと・載せたバッジ・獲得数・的中率などの成績だけです。残高や馬券の中身は出ません。</p>
          <div className="row wrap">
            <button className="btn primary" disabled={busy} onClick={() => save({ bio: bio ?? '' })}>ひとことを保存</button>
            <button className="btn" onClick={() => share('link')}>リンクをコピー</button>
            <button className="btn" onClick={() => share('png')}>画像を保存</button>
          </div>
        </div>
        <div className="panel card-prev">
          {data.pub ? <img key={ver} src={cardUrl(me.name) + '?v=' + ver} alt={me.name + 'のプロフィールカード'} width="600" height="315" /> : <Empty>公開すると、ここにカードが出ます。</Empty>}
        </div>
      </section>}
      <div className="row wrap">
        <div className="seg"><button className={grp === '' ? 'on' : ''} onClick={() => setGrp('')}>すべて</button>{(data?.groups || []).map(g => <button key={g} className={grp === g ? 'on' : ''} onClick={() => setGrp(g)}>{g}</button>)}</div>
        <label className="check"><input type="checkbox" checked={onlyGot} onChange={e => setOnlyGot(e.target.checked)} /> 獲得済みだけ</label>
      </div>
      {data && items.length === 0 && <Empty>該当するバッジはまだありません。</Empty>}
      <ul className="bd-grid">{items.map(b => <Tile key={b.id} b={b} pinned={pins.includes(b.id)} onPin={togglePin} />)}</ul>
    </div>
  );
}

// ================================================================= 公開プロフィール(だれでも見られる)
export function Profile({ name }) {
  const { data, err } = usePoll(() => v.get('profile/' + encodeURIComponent(name)), 0, [name]);
  if (err) return <div className="stack"><Empty>このプロフィールは公開されていません。</Empty></div>;
  if (!data) return <Empty>読み込み中…</Empty>;
  return (
    <div className="stack badges">
      <header className="race-head"><h1>{data.name}</h1><p className="note">{data.bio || '競馬を楽しんでいます'}</p>
        <div className="wallet"><div><small>獲得バッジ</small><b className="mono">{data.earned} / {data.total}</b></div>
          {data.kind === 'owner' ? <>
            <div><small>出走</small><b className="mono">{data.stats.entries}回</b></div>
            <div><small>調教</small><b className="mono">{data.stats.trains}回</b></div>
            <div><small>クエスト</small><b className="mono">{data.stats.questDone}個</b></div></> : <>
            <div><small>馬券</small><b className="mono">{data.stats.bets}枚</b></div>
            <div><small>的中率</small><b className="mono">{data.stats.hitRate}%</b></div>
            <div><small>観戦</small><b className="mono">{data.stats.watch}レース</b></div></>}</div></header>
      <h2 className="sec">いちおしバッジ</h2>
      <ul className="bd-grid">{data.pins.map(b => <Tile key={b.id} b={b} />)}</ul>
      <img className="card-img" src={cardUrl(data.name)} alt={data.name + 'のプロフィールカード'} width="600" height="315" />
    </div>
  );
}
