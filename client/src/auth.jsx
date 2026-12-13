import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { v, viewerCred } from './api.js';
import { fmtG, useAction, usePoll } from './ui.jsx';

const AuthCtx = createContext({ me: null, ready: false });
export const useAuth = () => useContext(AuthCtx);

export function AuthProvider({ children }) {
  const [me, setMe] = useState(null);
  const [ready, setReady] = useState(false);
  const refresh = useCallback(async () => {
    try { setMe(await v.get('me')); } catch (e) { if (e.status === 401) setMe(null); }
  }, []);
  useEffect(() => {
    (async () => { if (viewerCred.get() || v.hasToken()) await refresh(); setReady(true); })();
    const t = setInterval(() => { if (!document.hidden && v.hasToken()) refresh(); }, 20000);
    return () => clearInterval(t);
  }, [refresh]);
  const value = {
    me, ready, refresh,
    async login(n, pw) { await v.login(n, pw); await refresh(); },
    async register(n, pw) { await v.register(n, pw); await refresh(); },
    async logout() { await v.logout(); setMe(null); },
    setBalance(b) { setMe(m => (m ? { ...m, balance: b } : m)); },
  };
  return <AuthCtx.Provider value={value}>{children}</AuthCtx.Provider>;
}

/** ID・パスワードを自分で決めて作る/ログインする。保存先はこのブラウザだけ。 */
export function LoginPanel({ onDone, compact }) {
  const auth = useAuth();
  const { data: info } = usePoll(() => v.get('info'), 0, []);
  const [mode, setMode] = useState(viewerCred.get() ? 'login' : 'new');
  const [name, setName] = useState(viewerCred.get()?.name || '');
  const [pw, setPw] = useState('');
  const [pw2, setPw2] = useState('');
  const [run, busy] = useAction();
  const submit = async e => {
    e.preventDefault();
    if (mode === 'new' && pw !== pw2) return run(async () => { throw new Error('パスワードが一致しません'); });
    const ok = await run(() => (mode === 'new' ? auth.register(name.trim(), pw) : auth.login(name.trim(), pw)), mode === 'new' ? '登録しました。はじめの資金を受け取りました' : 'ログインしました');
    if (ok && onDone) onDone();
  };
  return (
    <form className={'panel login' + (compact ? ' compact' : '')} onSubmit={submit}>
      <div className="seg" role="tablist">
        <button type="button" role="tab" aria-selected={mode === 'new'} className={mode === 'new' ? 'on' : ''} onClick={() => setMode('new')}>はじめて</button>
        <button type="button" role="tab" aria-selected={mode === 'login'} className={mode === 'login' ? 'on' : ''} onClick={() => setMode('login')}>ログイン</button>
      </div>
      {mode === 'new' && <p className="note">IDとパスワードを自分で決めてください。{info ? `登録すると ${fmtG(info.startG)} からスタートし、${info.incomeMin}分ごとに ${fmtG(info.incomeG)} が増えます。` : ''}<br />この端末のブラウザに保存されるので、次からは自動でログインします。</p>}
      <label>ID<input value={name} onChange={e => setName(e.target.value)} autoComplete="username" minLength={3} maxLength={16} required placeholder="3〜16文字(英数字・日本語・_ -)" /></label>
      <label>パスワード<input type="password" value={pw} onChange={e => setPw(e.target.value)} autoComplete={mode === 'new' ? 'new-password' : 'current-password'} minLength={8} required /></label>
      {mode === 'new' && <label>パスワード(もう一度)<input type="password" value={pw2} onChange={e => setPw2(e.target.value)} autoComplete="new-password" minLength={8} required /></label>}
      <button className="btn primary" disabled={busy}>{mode === 'new' ? '登録してはじめる' : 'ログイン'}</button>
      {mode === 'new' && <p className="note small">パスワードを忘れても再発行はできません(管理者に頼めば再発行されます)。他のサービスと同じものは使わないでください。</p>}
    </form>
  );
}

/** ログインが必要な場所で包む。 */
export function NeedLogin({ children, why }) {
  const { me, ready } = useAuth();
  if (!ready) return <div className="empty">読み込み中…</div>;
  if (me) return children;
  return (<div className="need"><p>{why || 'この操作にはログインが必要です。'}</p><LoginPanel compact /></div>);
}
