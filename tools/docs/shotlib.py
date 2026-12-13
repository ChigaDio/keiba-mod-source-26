# -*- coding: utf-8 -*-
"""ドキュメント用の画面撮影の共通部品。番号つきの赤い丸と枠を実画面に重ねて撮る。"""
import json, os, re

BADGE_JS = """
(items) => {
  document.querySelectorAll('.kdoc-ov').forEach(e => e.remove());
  const out = [];
  items.forEach((it, i) => {
    const r = it.box;
    const f = document.createElement('div'); f.className = 'kdoc-ov';
    f.style.cssText = `position:fixed;left:${r.x - 3}px;top:${r.y - 3}px;width:${r.width + 6}px;height:${r.height + 6}px;border:3px solid #d6372b;border-radius:8px;z-index:2147483000;pointer-events:none;box-shadow:0 0 0 2px rgba(255,255,255,.7)`;
    const b = document.createElement('div'); b.className = 'kdoc-ov';
    const bx = Math.max(4, Math.min(window.innerWidth - 30, r.x - 14)), by = Math.max(4, r.y - 14);
    b.style.cssText = `position:fixed;left:${bx}px;top:${by}px;width:26px;height:26px;border-radius:50%;background:#d6372b;color:#fff;font:700 15px/26px system-ui,sans-serif;text-align:center;z-index:2147483001;pointer-events:none;box-shadow:0 1px 4px rgba(0,0,0,.5);border:2px solid #fff;box-sizing:border-box;line-height:22px`;
    b.textContent = String(i + 1);
    document.body.appendChild(f); document.body.appendChild(b);
  });
}
"""

class Shooter:
    def __init__(self, page, outdir):
        self.pg = page; self.outdir = outdir; self.missing = []
        os.makedirs(outdir, exist_ok=True)

    def box(self, sel):
        loc = self.pg.locator(sel).first
        try:
            loc.wait_for(state='visible', timeout=2500)
            return loc.bounding_box()
        except Exception:
            return None

    def shoot(self, fid, callouts, full=False):
        """callouts: [(selector, text)]。見つからないものは記録して飛ばす(番号は詰めない=テキスト側で検出)。"""
        self.pg.evaluate("document.querySelectorAll('.kdoc-ov').forEach(e=>e.remove())")
        self.pg.evaluate('window.scrollTo(0,0)'); self.pg.wait_for_timeout(150)
        items = []
        kept2 = []
        for sel, text in callouts:
            b = self.pg.locator(sel).first.bounding_box() if self.pg.locator(sel).count() else None
            if b and b['width'] >= 2 and b['height'] >= 2:
                if (not full) and (b['y'] > self.pg.viewport_size['height'] - 10 or b['y'] + b['height'] < 0):
                    self.missing.append((fid, sel + ' (画面の外)')); continue
                items.append({'box': b}); kept2.append(text)
            else:
                self.missing.append((fid, sel))
        self.pg.evaluate(BADGE_JS, items)
        path = os.path.join(self.outdir, fid + '.jpg')
        self.pg.screenshot(path=path, type='jpeg', quality=78, full_page=full)
        self.pg.evaluate("document.querySelectorAll('.kdoc-ov').forEach(e=>e.remove())")
        return kept2
