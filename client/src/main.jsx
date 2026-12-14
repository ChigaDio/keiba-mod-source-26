import { StrictMode, useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { AuthProvider, useAuth } from './auth.jsx';
import { Admin } from './admin.jsx';
import { ObsHelp, ObsLive, ObsNews, ObsRanking } from './obs.jsx';
import { Player } from './player.jsx';
import { ToastHost, fmtG } from './ui.jsx';
import './broadcast.js';
import { Badges, Profile } from './badges.jsx';
import { Syndicates, SyndicateDetail } from './syndicate.jsx';
import { Quests } from './quests.jsx';
import { UgEventBanner } from './ugevent.jsx';
import { ClubDetail, Clubs, Hof, Home, Horse, Me, Owner, Race, Ranking, ResultDetail, Results, Search, Watch } from './viewer.jsx';

function route() {
  const h = (location.hash.slice(1) || '/').split('?')[0];
  const seg = h.split('/').filter(Boolean).map(decodeURIComponent);
  return seg;
}

const NAV = [['/', 'レース'], ['/results', '結果'], ['/clubs', '一口馬主'], ['/syndicates', 'シンジケート'], ['/quests', 'クエスト'], ['/ranking', 'ランキング'], ['/hof', '殿堂'], ['/search', '探す']];

function Shell({ seg, children }) {
  const { me } = useAuth();
  const cur = '/' + (seg[0] || '');
  return (
    <>
      <header className="top">
        <a className="brand" href="#/"><span className="brand-mark" aria-hidden="true">馬</span><span>競馬ストリーマーサーバー</span></a>
        <nav aria-label="メイン">{NAV.map(([to, l]) => <a key={to} href={'#' + to} aria-current={cur === to || (to !== '/' && cur.startsWith(to)) ? 'page' : undefined}>{l}</a>)}</nav>
        <a className="me-pill" href="#/me">{me ? <><b>{me.name}</b><span className="mono">{fmtG(me.balance)}</span></> : 'ログイン / はじめる'}</a>
      </header>
      <main><UgEventBanner />{children}</main>
      <footer className="foot"><a href="#/my">オーナー</a><a href="#/admin">管理</a><a href="#/obs">OBS用</a></footer>
    </>
  );
}

function App() {
  const [seg, setSeg] = useState(route());
  useEffect(() => { const f = () => { setSeg(route()); window.scrollTo(0, 0); }; window.addEventListener('hashchange', f); return () => window.removeEventListener('hashchange', f); }, []);
  const [a, b, c] = seg;
  if (a === 'obs') {
    if (b === 'live') return <ObsLive />;
    if (b === 'ranking') return <ObsRanking />;
    if (b === 'news') return <ObsNews />;
  }
  let page;
  switch (a) {
    case undefined: page = <Home />; break;
    case 'race': page = <Race id={b} key={b} />; break;
    case 'watch': page = <Watch id={b} key={b} />; break;
    case 'results': page = <Results />; break;
    case 'result': page = <ResultDetail id={b} key={b} />; break;
    case 'horse': page = <Horse id={b} key={b} />; break;
    case 'search': page = <Search />; break;
    case 'owner': page = <Owner id={decodeURIComponent(b || '')} key={b} />; break;
    case 'clubs': page = <Clubs />; break;
    case 'club': page = <ClubDetail id={b} key={b} />; break;
    case 'syndicates': page = b ? <SyndicateDetail id={b} key={b} /> : <Syndicates />; break;
    case 'quests': page = <Quests />; break;
    case 'ranking': page = <Ranking />; break;
    case 'hof': page = <Hof />; break;
    case 'me': page = <Me />; break;
    case 'badges': page = <Badges />; break;
    case 'u': page = <Profile name={b} key={b} />; break;
    case 'my': page = b === 'race' ? <Race id={c} mode="player" key={c} /> : <Player />; break;
    case 'admin': page = <Admin />; break;
    case 'obs': page = <ObsHelp />; break;
    default: page = <div className="empty">ページが見つかりません。<a href="#/">トップへ</a></div>;
  }
  return <Shell seg={seg}>{page}</Shell>;
}

createRoot(document.getElementById('root')).render(<StrictMode><ToastHost><AuthProvider><App /></AuthProvider></ToastHost></StrictMode>);
