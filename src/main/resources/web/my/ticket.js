/* 馬券の券面(競馬場の馬券と同じ並び): 左=開催日・競馬場・R・2次元コード・レース名・発売所・購入日 / 中央=券種 / 右=買い目と金額 / 下=通し番号。
   face は TicketFace(Java)が作る。この関数は文字を決めず、並べるだけ。 */
(function () {
  const esc = s => String(s == null ? '' : s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const G = n => Number(n || 0).toLocaleString('ja-JP');

  /* 2次元コード: 行の文字列("0101…")を、黒の連続ごとの長方形にまとめて1つのpathで描く */
  function qrSvg(rows) {
    if (!rows || !rows.length) return '';
    const n = rows.length; let d = '';
    for (let y = 0; y < n; y++) {
      const r = rows[y];
      for (let x = 0; x < n;) {
        if (r[x] === '1') { let e = x; while (e < n && r[e] === '1') e++; d += `M${x} ${y}h${e - x}v1h${x - e}z`; x = e; } else x++;
      }
    }
    return `<svg class="tk-qr" viewBox="-2 -2 ${n + 4} ${n + 4}" shape-rendering="crispEdges" role="img" aria-label="馬券の2次元コード"><rect x="-2" y="-2" width="${n + 4}" height="${n + 4}" fill="#fff"/><path d="${d}" fill="#111"/></svg>`;
  }

  window.ticketHtml = function (f) {
    if (!f) return '';
    const horse = f.horse ? `<div class="tk-horse">${esc(f.horse)}</div>` : '';
    const names = !f.horse && f.picks ? f.picks.filter(p => p.name).map(p => `<div class="tk-horse"><span class="tk-no">${String(p.no).padStart(2, '0')}</span> ${esc(p.name)}</div>`).join('') : '';
    const cond = (f.surface || '') + (f.distance ? f.distance + 'm' : '');
    const state = f.status === 'HIT' ? `<span class="tk-state hit">的中 ${G(f.payout)}G</span>` : f.status === 'MISS' ? `<span class="tk-state miss">はずれ</span>` : `<span class="tk-state wait">結果待ち</span>`;
    return `<figure class="tk" style="--tk:${esc(f.color || '#f6e6b8')}" aria-label="馬券 ${esc(f.typeLabel)} ${esc(f.combo)}">
  <div class="tk-paper">
    <div class="tk-left">
      <div class="tk-meet"><b>${esc(String(f.date || '').replace(/^\d+年/, ''))}</b></div>
      <div class="tk-where"><span class="tk-venue">${esc(f.venueShort || '—')}</span><span class="tk-r">${f.raceNo}<small>R</small></span></div>
      <div class="tk-kai">第${f.kai}回 ${f.nichi}日目</div>
      <div class="tk-mid">${qrSvg(f.qr)}<div class="tk-race"><div class="tk-rname">${esc(f.raceName || '')}</div><div class="tk-rsub">${esc(f.grade || '')}${cond ? ' ' + esc(cond) : ''}</div></div></div>
      <div class="tk-seller">${esc(f.seller)}</div>
      <div class="tk-when">${esc(f.date)} ${esc(f.time)} 発売</div>
    </div>
    <div class="tk-type"><span>${esc(f.typeLabel)}</span></div>
    <div class="tk-right">
      <div class="tk-combo ${String(f.combo).length > 7 ? 'l3' : String(f.combo).length > 5 ? 'l2' : ''}">${esc(f.combo)}</div>
      ${horse}${names}
      <div class="tk-amt">${G(f.amount)}<small>G</small></div>
    </div>
    <div class="tk-foot"><span>No.${esc(f.serial)}</span><span>${esc(f.player || '')}</span></div>
  </div>
  <figcaption>${state}</figcaption>
</figure>`;
  };
})();
