import { v } from './api.js';
import { Countdown, usePoll, useAction } from './ui.jsx';
import { useAuth } from './auth.jsx';

const TONE = { RAID: 'raid', SEIZE: 'tax', GANG: 'gang', INFORMANT: 'inf', TYCOON: 'tyc', BROKER: 'brk' };

// 地下競馬のイベント(警察の手入れ・査察・ギャング・情報屋・大富豪・闇商人)。裏パスポートの持ち主にだけ出る。
export function UgEventBanner() {
  const { me } = useAuth();
  const { data, at, reload } = usePoll(() => (me ? v.get('ugevent') : Promise.resolve(null)), 8000, [me?.name]);
  const [run, busy] = useAction();
  const e = data && data.active;
  if (!e) return null;
  const detail = e.kind === 'RAID' ? '地下の馬券・出走登録は止まっています(手を回した人は除く)'
    : e.kind === 'SEIZE' ? `対象レースの払戻から ${e.seizePct}% が特捜に押収されます`
    : e.kind === 'GANG' ? `対象レースの賞金の ${e.gangPct}% を持っていかれます`
    : e.kind === 'BROKER' ? `闇市の品が ${e.discountPct}% 引き`
    : e.kind === 'TYCOON' ? `優勝馬の馬主に祝儀 ${e.bonusText}` : (e.tipBought ? '' : '対象レースの有力馬を教えてくれます');
  const go = async (what) => { const r = await run(() => v.post('ugevent/' + what)); if (r) reload(); };
  return (
    <div className={'ugev ' + (TONE[e.kind] || 'raid')} role="status">
      <span className="ugi" aria-hidden="true">{e.icon}</span>
      <div className="ugt">
        <b>{e.label}{e.race ? <small>「{e.race}」</small> : null}</b>
        <span>{e.headline}</span>
        {detail ? <span className="ugd">{detail}</span> : null}
        {e.tipBought ? <div className="ugtip">{e.tip || '出走表が決まるまでお待ちください。決まるとここに表示されます。'}</div> : null}
      </div>
      <div className="ugr">
        <span className="mono"><Countdown ms={e.remainingMs} at={at} /></span>
        {e.canBribe ? <button className="btn pri" disabled={busy} onClick={() => go('bribe')}>手を回す({e.bribeText})</button> : e.bribed ? <span className="chip">手を回し済み</span> : null}
        {e.canBuyTip ? <button className="btn pri" disabled={busy} onClick={() => go('tip')}>情報を買う({e.tipText})</button> : null}
      </div>
    </div>
  );
}
