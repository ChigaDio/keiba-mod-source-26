// 勝負服・メンコ・ゼッケンの描画。柄の判定式は Java の core/Livery.java と同じ(同じ見た目になるよう揃えてある)。
const Livery = (() => {
  const PATTERNS = ['SOLID', 'VSTRIPE', 'HSTRIPE', 'SASH', 'BELT', 'DIAMOND', 'CHECK', 'POLKA', 'STAR', 'CROSS', 'HALVED', 'CHEVRON'];
  const SLEEVES = ['SOLID', 'STRIPE', 'HOOPS', 'CHECK'];
  const CAPS = ['SOLID', 'STRIPE', 'DOT', 'HALVED'];
  const MENKOS = ['NONE', 'SOLID', 'STRIPE', 'DOT', 'CHECK'];
  const CLOTH = [0xFFFFFF, 0x111111, 0xE53935, 0x1E88E5, 0xFDD835, 0x43A047, 0xFB8C00, 0xF48FB1];
  const fl = Math.floor;

  function accent(p, x, y, w, h) {
    const fx = (x + 0.5) / w, fy = (y + 0.5) / h;
    switch (p) {
      case 'VSTRIPE': return fl(fx * 6) % 2 === 1;
      case 'HSTRIPE': return fl(fy * 6) % 2 === 1;
      case 'SASH': return Math.abs((fx + fy) - 1.0) < 0.16;
      case 'BELT': return Math.abs(fx - fy) < 0.16;
      case 'DIAMOND': return Math.abs(fx - 0.5) + Math.abs(fy - 0.5) < 0.32;
      case 'CHECK': return (fl(fx * 4) + fl(fy * 4)) % 2 === 0;
      case 'POLKA': { const cx = (fl(fx * 3) + 0.5) / 3, cy = (fl(fy * 3) + 0.5) / 3; return Math.hypot(fx - cx, fy - cy) < 0.12; }
      case 'STAR': { const cx = (fl(fx * 3) + 0.5) / 3, cy = (fl(fy * 3) + 0.5) / 3; const dx = Math.abs(fx - cx), dy = Math.abs(fy - cy);
        return (dx < 0.035 && dy < 0.13) || (dy < 0.035 && dx < 0.13) || (dx + dy < 0.10); }
      case 'CROSS': return Math.abs(fx - 0.5) < 0.12 || Math.abs(fy - 0.45) < 0.12;
      case 'HALVED': return fx >= 0.5;
      case 'CHEVRON': return fl((fy + Math.abs(fx - 0.5) * 0.9) * 4) % 2 === 1;
      default: return false;
    }
  }
  function sleeveAccent(p, x, y, w, h) {
    const fx = (x + 0.5) / w, fy = (y + 0.5) / h;
    switch (p) { case 'STRIPE': return fl(fx * 4) % 2 === 1; case 'HOOPS': return fl(fy * 4) % 2 === 1; case 'CHECK': return (fl(fx * 2) + fl(fy * 4)) % 2 === 0; default: return false; }
  }
  function capAccent(p, x, y, w, h) {
    const fx = (x + 0.5) / w, fy = (y + 0.5) / h;
    switch (p) {
      case 'STRIPE': return fl(fx * 4) % 2 === 1;
      case 'DOT': return (fl(fx * 4) + fl(fy * 4)) % 2 === 0 && Math.hypot((fx * 4) % 1 - 0.5, (fy * 4) % 1 - 0.5) < 0.35;
      case 'HALVED': return fx >= 0.5;
      default: return false;
    }
  }
  function menkoAccent(p, x, y, w, h) {
    const fx = (x + 0.5) / w, fy = (y + 0.5) / h;
    switch (p) {
      case 'STRIPE': return fl(fy * 4) % 2 === 1;
      case 'DOT': return Math.hypot((fx * 3) % 1 - 0.5, (fy * 3) % 1 - 0.5) < 0.28;
      case 'CHECK': return (fl(fx * 4) + fl(fy * 4)) % 2 === 0;
      default: return false;
    }
  }

  const css = c => '#' + (c & 0xFFFFFF).toString(16).padStart(6, '0');
  const hex = s => parseInt(s, 16) & 0xFFFFFF;
  /** サーバーの短いコード("胴:柄:柄色:袖:袖柄:袖色:帽:帽柄:帽色")を分解 */
  function parseSilks(code) {
    const p = String(code || '').split(':');
    if (p.length < 9) return { body: 0xC62828, pattern: 'SOLID', pattern2: 0xFFFFFF, sleeve: 0xC62828, sleevePattern: 'SOLID', sleeve2: 0xFFFFFF, cap: 0xC62828, capPattern: 'SOLID', cap2: 0xFFFFFF };
    return { body: hex(p[0]), pattern: PATTERNS[+p[1]] || 'SOLID', pattern2: hex(p[2]), sleeve: hex(p[3]), sleevePattern: SLEEVES[+p[4]] || 'SOLID', sleeve2: hex(p[5]), cap: hex(p[6]), capPattern: CAPS[+p[7]] || 'SOLID', cap2: hex(p[8]) };
  }
  function parseMenko(code) {
    const p = String(code || '').split(':');
    if (p.length < 3) return { pattern: 'NONE', color: 0xFFFFFF, accent: 0x1565C0 };
    return { pattern: MENKOS[+p[0]] || 'NONE', color: hex(p[1]), accent: hex(p[2]) };
  }
  /** 編集中の値(オブジェクト)から画面表示用にそのまま使う形へ */
  const silksColor = (s, x, y, w, h) => accent(s.pattern, x, y, w, h) ? s.pattern2 : s.body;

  function px(g, x, y, w, h, c) { g.fillStyle = css(c); g.fillRect(x, y, w, h); }
  /** 矩形を画素ごとに塗る(柄の判定式をそのまま使う) */
  function fillPattern(g, x0, y0, w, h, f) { for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) px(g, x0 + x, y0 + y, 1, 1, f(x, y, w, h)); }

  /** 騎手(勝負服)を描く。canvas の論理サイズは 48x64。 */
  function drawJockey(canvas, s) {
    canvas.width = 48; canvas.height = 64;
    const g = canvas.getContext('2d'); g.imageSmoothingEnabled = false; g.clearRect(0, 0, 48, 64);
    const skin = 0xF1C9A0, white = 0xF5F5F5, boot = 0x2B1B12;
    // 脚・ブーツ
    px(g, 16, 42, 7, 14, white); px(g, 25, 42, 7, 14, white); px(g, 15, 54, 8, 8, boot); px(g, 25, 54, 8, 8, boot);
    // 胴
    fillPattern(g, 14, 20, 20, 24, (x, y, w, h) => silksColor(s, x, y, w, h));
    // 袖(左右対称)
    fillPattern(g, 6, 21, 8, 20, (x, y, w, h) => sleeveAccent(s.sleevePattern, x, y, w, h) ? s.sleeve2 : s.sleeve);
    fillPattern(g, 34, 21, 8, 20, (x, y, w, h) => sleeveAccent(s.sleevePattern, x, y, w, h) ? s.sleeve2 : s.sleeve);
    px(g, 6, 41, 8, 4, skin); px(g, 34, 41, 8, 4, skin);   // 手
    // 顔
    px(g, 18, 8, 12, 12, skin); px(g, 21, 13, 2, 2, 0x222222); px(g, 26, 13, 2, 2, 0x222222);
    // 帽子(つばは帽子の色)
    fillPattern(g, 16, 1, 16, 9, (x, y, w, h) => capAccent(s.capPattern, x, y, w, h) ? s.cap2 : s.cap);
    px(g, 14, 9, 20, 2, s.cap);
    // 輪郭
    g.strokeStyle = 'rgba(0,0,0,.35)'; g.lineWidth = 1; g.strokeRect(14.5, 20.5, 19, 23);
  }

  /** 馬の顔(正面)とメンコ。coat は毛色(RGB int)。canvas の論理サイズは 48x64。 */
  function drawMenko(canvas, m, coat) {
    canvas.width = 48; canvas.height = 64;
    const g = canvas.getContext('2d'); g.imageSmoothingEnabled = false; g.clearRect(0, 0, 48, 64);
    const c = coat == null ? 0x7A4A2B : coat, dark = 0x2A1A10;
    // 耳
    px(g, 12, 2, 6, 12, c); px(g, 30, 2, 6, 12, c);
    // 頭〜鼻先(だんだん細く)
    px(g, 12, 12, 24, 22, c); px(g, 15, 34, 18, 16, c); px(g, 17, 50, 14, 10, c);
    px(g, 19, 55, 3, 3, dark); px(g, 26, 55, 3, 3, dark);   // 鼻の穴
    if (m && m.pattern !== 'NONE') {
      // メンコ: 耳から額・頬・あごの手前まで。目の穴をあける
      fillPattern(g, 12, 2, 6, 12, (x, y, w, h) => menkoAccent(m.pattern, x, y, w, h) ? m.accent : m.color);
      fillPattern(g, 30, 2, 6, 12, (x, y, w, h) => menkoAccent(m.pattern, x, y, w, h) ? m.accent : m.color);
      fillPattern(g, 12, 12, 24, 22, (x, y, w, h) => menkoAccent(m.pattern, x, y, w, h) ? m.accent : m.color);
      fillPattern(g, 15, 34, 18, 6, (x, y, w, h) => menkoAccent(m.pattern, x, y, w, h) ? m.accent : m.color);
      px(g, 14, 20, 6, 5, c); px(g, 28, 20, 6, 5, c);        // 目の部分は毛色のまま
      px(g, 16, 21, 3, 3, dark); px(g, 29, 21, 3, 3, dark);
    } else {
      px(g, 16, 21, 3, 3, dark); px(g, 29, 21, 3, 3, dark);
    }
    g.strokeStyle = 'rgba(0,0,0,.3)'; g.strokeRect(12.5, 12.5, 23, 21);
  }

  /** ゼッケン(枠番の色)を1枚。 */
  function drawCloth(canvas, gate, number) {
    canvas.width = 40; canvas.height = 28;
    const g = canvas.getContext('2d'); const c = CLOTH[((gate || 1) - 1) % 8];
    px(g, 0, 0, 40, 28, c); g.strokeStyle = 'rgba(0,0,0,.4)'; g.strokeRect(0.5, 0.5, 39, 27);
    const lum = 0.299 * ((c >> 16) & 255) + 0.587 * ((c >> 8) & 255) + 0.114 * (c & 255);
    g.fillStyle = lum > 150 ? '#111' : '#fff'; g.font = 'bold 18px sans-serif'; g.textAlign = 'center'; g.textBaseline = 'middle';
    g.fillText(String(number || gate || 1), 20, 15);
  }

  /** 一覧用の小さな勝負服の絵(<canvas>要素)。 */
  function swatch(code, size) {
    const cv = document.createElement('canvas'); drawJockey(cv, parseSilks(code));
    cv.style.width = (size || 24) + 'px'; cv.style.height = Math.round((size || 24) * 64 / 48) + 'px'; cv.style.imageRendering = 'pixelated';
    return cv;
  }

  return { PATTERNS, SLEEVES, CAPS, MENKOS, CLOTH, accent, sleeveAccent, capAccent, menkoAccent, css, parseSilks, parseMenko, drawJockey, drawMenko, drawCloth, swatch };
})();
if (typeof module !== 'undefined') module.exports = Livery;
