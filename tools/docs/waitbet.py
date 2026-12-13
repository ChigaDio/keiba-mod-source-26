import sys, time, subprocess
sys.path.insert(0, '.')
from playwright.sync_api import sync_playwright
import spec_my as m
pw = open('/tmp/claude-0/shots/pw.txt').read().strip()
with sync_playwright() as p:
    b = p.chromium.launch(); pg = b.new_page(locale='ja-JP')
    m.login(pg, 'http://127.0.0.1:18800', pw); m.BASE['pw'] = pw
    pg.locator('#lname').fill('Steve'); pg.locator('#lpass').fill(pw); pg.keyboard.press('Enter'); pg.wait_for_timeout(1500)
    t0 = time.time()
    while time.time() - t0 < 95:
        it = m.api(pg, 'betting').get('items', [])
        if it: print('betting open', len(it)); break
        time.sleep(2)
    b.close()
