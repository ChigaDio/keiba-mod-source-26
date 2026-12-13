# -*- coding: utf-8 -*-
"""使い方: python3 capture.py <admin|my|viewer> <base> <outdir> [id,id,...]  (デモサーバーを動かしておく)"""
import sys, json, os
from playwright.sync_api import sync_playwright
sys.path.insert(0, os.path.dirname(__file__))
from shotlib import Shooter

def run(kind, base, outdir, only=None, pw=None):
    mod = __import__('spec_' + kind)
    res = {}
    with sync_playwright() as p:
        b = p.chromium.launch()
        ctx = b.new_context(viewport={'width': 1280, 'height': 800}, locale='ja-JP', device_scale_factor=1)
        pg = ctx.new_page()
        sh = Shooter(pg, outdir)
        if hasattr(mod, 'login'): mod.login(pg, base, pw)
        else: pg.goto(base); pg.wait_for_timeout(1500)
        if only and hasattr(mod, 'ensure_login'): mod.ensure_login(pg, base)
        for s in mod.S:
            if only and s['id'] not in only: continue
            pg.set_viewport_size({'width': s.get('w', 1280), 'height': s['h']})
            if s.get('open'):
                if s['open'](pg, base) is False:
                    print('skip', s['id']); continue
            elif s.get('tab'): mod.tab(pg, s['tab'])
            if s['prep']: s['prep'](pg)
            kept = sh.shoot(s['id'], s['callouts'], full=s['full'])
            res[s['id']] = kept
            print('shot', s['id'], len(kept), '/', len(s['callouts']))
        b.close()
    for m in sh.missing: print('MISSING', m)
    kp = os.path.join(outdir, '_kept_' + kind + '.json')
    old = json.load(open(kp, encoding='utf-8')) if os.path.exists(kp) else {}
    old.update(res)                      # 一部だけ撮り直したときは、前の分を残して上書きする
    json.dump(old, open(kp, 'w'), ensure_ascii=False)

if __name__ == '__main__':
    kind, base, outdir = sys.argv[1:4]
    only = sys.argv[4].split(',') if len(sys.argv) > 4 else None
    run(kind, base, outdir, only, open('/tmp/claude-0/shots/pw.txt').read().strip())
