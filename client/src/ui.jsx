import { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react';

// ---- 表示の小道具
export const GATE = {
  1: ['#FFFFFF', '#14213D', '#C9CED6'], 2: ['#141414', '#FFFFFF'], 3: ['#E0302F', '#FFFFFF'], 4: ['#1D5FD0', '#FFFFFF'],
  5: ['#F4C400', '#14213D'], 6: ['#1B9A48', '#FFFFFF'], 7: ['#F08418', '#14213D'], 8: ['#F26BA6', '#14213D'],
};
export function gateColors(g) { return GATE[Math.min(8, Math.max(1, g || 1))]; }

/** 枠色のゼッケン(馬番)。 */
export function Bib({ n, gate, size = 'm' }) {
  const [bg, fg, bd] = gateColors(gate || n);
  return <span className={'bib bib-' + size} style={{ background: bg, color: fg, borderColor: bd || bg }}>{n}</span>;
}

export const fmtG = n => (Number(n) || 0).toLocaleString('ja-JP') + 'G';
export function fmtTime(sec) {
  if (!sec) return '-';
  const m = Math.floor(sec / 60), s = sec - m * 60;
  return m > 0 ? `${m}:${s.toFixed(1).padStart(4, '0')}` : s.toFixed(1);
}
export function fmtDur(ms) {
  if (ms == null) return '-';
  if (ms < 0) return 'まもなく';
  const s = Math.ceil(ms / 1000), h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60);
  if (h > 0) return `${h}時間${String(m).padStart(2, '0')}分`;
  return m > 0 ? `${m}分${String(s % 60).padStart(2, '0')}秒` : `${s}秒`;
}
export function fmtDate(ms) {
  if (!ms) return '';
  const d = new Date(ms);
  return `${d.getMonth() + 1}/${d.getDate()} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
}
/** 実際の時計の時刻。今日なら HH:MM、別の日なら M/D HH:MM。 */
export function fmtClock(ms) {
  if (!ms) return '--:--';
  const d = new Date(ms), n = new Date();
  const hm = `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
  return d.toDateString() === n.toDateString() ? hm : `${d.getMonth() + 1}/${d.getDate()} ${hm}`;
}

/** レースの時刻表。登録の締切(=馬券の発売開始)→馬券の締切→発走→ゴール。順番待ちや先のレースは「ごろ」。 */
export function TimeStrip({ t, stateKey }) {
  if (!t || !t.tStart) return null;
  const inReg = stateKey === 'REGISTRATION';
  const now = Date.now();
  const stops = [
    { k: 'open', label: '馬券受付', ms: t.tBetOpen },
    { k: 'close', label: '馬券締切', ms: t.tBetClose },
    { k: 'start', label: '発走', ms: t.tStart },
    { k: 'end', label: 'ゴール', ms: t.tEnd },
  ];
  return (
    <ol className={'tstrip' + (t.approx ? ' approx' : '')} aria-label="レースの時刻">
      {stops.map(s => <li key={s.k} className={s.ms < now ? 'past' : ''}><span className="tl">{s.label}</span><time className="mono">{fmtClock(s.ms)}{t.approx ? <small>ごろ</small> : null}</time></li>)}
    </ol>
  );
}

export const rankClass = r => (r === 1 ? 'r1' : r === 2 ? 'r2' : r === 3 ? 'r3' : '');

/** 取得した時点の残り時間から、画面上で1秒ごとに減らす。 */
export function Countdown({ ms, at, prefix = '' }) {
  const [, tick] = useState(0);
  useEffect(() => { const t = setInterval(() => tick(x => x + 1), 1000); return () => clearInterval(t); }, []);
  if (ms == null) return null;
  return <span className="mono">{prefix}{fmtDur(ms - (Date.now() - (at || Date.now())))}</span>;
}

/** 一定間隔で取得する。fn は毎回呼ばれ、結果と取得時刻を返す。 */
export function usePoll(fn, ms, deps = []) {
  const [st, setSt] = useState({ data: null, err: null, at: 0, loading: true });
  const alive = useRef(true);
  const ref = useRef(fn);
  ref.current = fn;
  const reload = useCallback(async () => {
    try { const data = await ref.current(); if (alive.current) setSt({ data, err: null, at: Date.now(), loading: false }); }
    catch (err) { if (alive.current) setSt(s => ({ ...s, err, loading: false })); }
  }, []);
  useEffect(() => {
    alive.current = true; setSt(s => ({ ...s, loading: true }));
    reload();
    const t = ms ? setInterval(() => { if (!document.hidden) reload(); }, ms) : null;
    return () => { alive.current = false; if (t) clearInterval(t); };
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);
  return { ...st, reload };
}

// ---- 通知
const ToastCtx = createContext(() => {});
export const useToast = () => useContext(ToastCtx);
export function ToastHost({ children }) {
  const [t, setT] = useState(null);
  const timer = useRef(0);
  const show = useCallback((msg, bad) => { setT({ msg, bad }); clearTimeout(timer.current); timer.current = setTimeout(() => setT(null), 3600); }, []);
  return <ToastCtx.Provider value={show}>{children}{t && <div className={'toast' + (t.bad ? ' bad' : '')} role="status" aria-live="polite">{t.msg}</div>}</ToastCtx.Provider>;
}

export function Empty({ children }) { return <div className="empty">{children}</div>; }
export function Err({ e }) { return e ? <div className="empty bad">{e.message || String(e)}</div> : null; }
/** キャリーオーバー付きの大型レースの飾り。積み立て(持ち越し)額を大きく見せる。 */
export function JackpotBanner({ jp, big }) {
  if (!jp || !jp.on) return null;
  return (
    <div className={'jp-banner' + (big ? ' big' : '')} aria-label="キャリーオーバー">
      <div className="jp-lead"><span className="jp-mark">◆</span> キャリーオーバー　{jp.typeLabel}の的中者で山分け</div>
      <div className="jp-pot"><small>ジャックポット</small><b>{jp.potText}</b></div>
      <div className="jp-sub">
        {jp.carried > 0 ? <span className="jp-chain">{jp.carried}回持ち越し中</span> : <span>初回の元手 {jp.seedText}</span>}
        {big && <span>1着賞金 {jp.prizeText}</span>}
        {big && jp.hits > 0 && <span>これまでの最高額 {jp.biggestText}</span>}
        {big && jp.lastHitMs > 0 && <span>前回の的中 {jp.lastHitText}({(jp.lastHitNames || []).join('・')})</span>}
      </div>
    </div>
  );
}
export function Grade({ g, label }) { return <span className={'grade g-' + (g || 'X')}>{label || g}</span>; }

export function useAction() {
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const run = useCallback(async (fn, okMsg) => {
    if (busy) return null;
    setBusy(true);
    try { const r = await fn(); if (okMsg !== false) toast(okMsg || (r && r.message) || '完了しました'); return r || true; }
    catch (e) { toast(e.message, true); return null; }
    finally { setBusy(false); }
  }, [busy, toast]);
  return [run, busy];
}
