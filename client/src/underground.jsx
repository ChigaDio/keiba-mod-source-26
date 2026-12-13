import { useCallback, useEffect, useRef, useState } from 'react';
import { v } from './api.js';
import { fmtG, useAction } from './ui.jsx';

// 視聴者が「裏パスポート」を買う場面。観戦したレース数と買った馬券の枚数が条件(管理Webの「地下競馬」で変えられる)を超えると、
// 自分のページで、地面に亀裂が走って地の底が開く演出から始まる。亀裂 → 4行の語り → 値段と選択、の順。
const LINES = [
  'ここまで通ってきたお前に、見せたいものがある。',
  'この競馬場のさらに下。世界の底に、もうひとつのコースがある。',
  '芝はマグマ、ターフは黒曜石。走るのは、どれも怪物だ。',
  '入口を通るには、裏パスポートがいる。',
];

export function UndergroundOffer({ ug, onClose, onBought }) {
  const [shown, setShown] = useState(0);              // 見せた行の数
  const [done, setDone] = useState(null);             // 買ったあとのメッセージ
  const [run, busy] = useAction();
  const buyRef = useRef(null);
  const reduce = typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches;

  useEffect(() => {
    if (reduce) { setShown(LINES.length); return undefined; }
    if (shown >= LINES.length) return undefined;
    const t = setTimeout(() => setShown(n => n + 1), shown === 0 ? 1500 : 1300);   // 亀裂が開くまで待ってから、1行ずつ
    return () => clearTimeout(t);
  }, [shown, reduce]);

  const decline = useCallback(async () => {
    try { await v.post('ug/decline'); } catch { /* 断れなくても閉じる */ }
    onClose();
  }, [onClose]);

  useEffect(() => {
    const k = e => { if (e.key === 'Escape' && !done) decline(); };
    addEventListener('keydown', k);
    return () => removeEventListener('keydown', k);
  }, [decline, done]);

  useEffect(() => { if (shown >= LINES.length && buyRef.current) buyRef.current.focus(); }, [shown]);

  const buy = async () => {
    const r = await run(() => v.post('ug/buy'), false);
    if (r && r.ok !== false) { setDone(r.message || '裏パスポートを手に入れました。'); onBought && onBought(r); }
  };
  const ready = shown >= LINES.length;
  return (
    <div className="ug-veil" role="dialog" aria-modal="true" aria-labelledby="ug-title" onClick={e => { if (e.target === e.currentTarget && ready && !done) decline(); }}>
      <div className={'ug-stage' + (reduce ? ' still' : '')}>
        <span className="ug-crack" aria-hidden="true" />
        <div className="ug-body">
          <h2 id="ug-title" className="ug-title">裏パスポート</h2>
          {done ? (
            <>
              <p className="ug-line on">……ようこそ、地の底へ。</p>
              <p className="ug-note">{done}</p>
              <p className="ug-note">地下競馬場そのものへ行けるのは、ランクが上がってからです(ゲーム内の闇市で扱っています)。</p>
              <button className="ug-btn" onClick={onClose}>閉じる</button>
            </>
          ) : (
            <>
              <div className="ug-lines" aria-live="polite">
                {LINES.map((t, i) => <p key={i} className={'ug-line' + (i < shown ? ' on' : '')}>{t}</p>)}
              </div>
              {ready && (
                <div className="ug-offer">
                  <p className="ug-price"><small>値段</small><b className="mono">{fmtG(ug.price)}</b></p>
                  <p className="ug-note">買うと、地下競馬のレース・ニュース・結果が見られるようになり、馬券も買えます。賞金の桁がちがいます。</p>
                  <div className="ug-actions">
                    <button ref={buyRef} className="ug-btn hot" disabled={busy} onClick={buy}>買う</button>
                    <button className="ug-btn" disabled={busy} onClick={decline}>いまはやめておく</button>
                  </div>
                </div>
              )}
              {!ready && <button className="ug-skip" onClick={() => setShown(LINES.length)}>スキップ</button>}
            </>
          )}
        </div>
      </div>
    </div>
  );
}
