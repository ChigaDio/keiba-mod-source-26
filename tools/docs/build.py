# -*- coding: utf-8 -*-
"""撮影した画像と説明(spec_*.py)から、docs/*.html を作る。
使い方: python3 build.py <画像のディレクトリ(capture.pyの出力)> <出力先(web/docs)>"""
import sys, os, json, re, html, shutil
from PIL import Image
sys.path.insert(0, os.path.dirname(__file__))

DOCS = [('admin', '管理ドキュメント', '管理ページ'), ('my', 'マイページドキュメント', 'マイページ'), ('viewer', '視聴者ページドキュメント', '視聴者ページ')]

def esc(t): return html.escape(t, quote=False)
def rich(t):
    t = esc(t)
    return re.sub(r'`([^`]+)`', r'<code>\1</code>', t)

def build(kind, imgdir, out):
    mod = __import__('spec_' + kind)
    kept = json.load(open(os.path.join(imgdir, '_kept_' + kind + '.json'), encoding='utf-8'))
    title = mod.TITLE
    secs = [s for s in mod.S if s['id'] in kept and os.path.exists(os.path.join(imgdir, s['id'] + '.jpg'))]
    toc = ''.join('<li><a href="#%s">%s</a></li>' % (s['id'], esc(s['title'])) for s in secs)
    others = ''.join('<a href="%s.html"%s>%s</a>' % (k, ' aria-current="page"' if k == kind else '', n) for k, n, _ in DOCS)
    body = []
    body.append('<section id="intro"><h2>はじめに</h2>' + ''.join('<p>%s</p>' % rich(p) for p in mod.INTRO) + '</section>')
    body.append('<section id="common"><h2>共通の使い方</h2><ul class="plain">' + ''.join('<li>%s</li>' % rich(p) for p in mod.COMMON) + '</ul></section>')
    for s in secs:
        im = Image.open(os.path.join(imgdir, s['id'] + '.jpg')); w, h = im.size
        texts = kept[s['id']]
        ol = ''.join('<li><span class="n">%d</span><span>%s</span></li>' % (i + 1, rich(t)) for i, t in enumerate(texts))
        tips = ''.join('<p class="tip">%s</p>' % rich(t) for t in s['tips'])
        body.append(
            '<section id="%s"><h2>%s</h2><p class="lead">%s</p>'
            '<figure><a href="img/%s.jpg" target="_blank" rel="noopener"><img src="img/%s.jpg" width="%d" height="%d" loading="lazy" alt="%s の画面"></a></figure>'
            '<ol class="callouts">%s</ol>%s</section>' % (s['id'], esc(s['title']), rich(s['lead']), s['id'], s['id'], w, h, esc(s['title']), ol, tips))
    page = PAGE.replace('{{TITLE}}', esc(title)).replace('{{SUB}}', esc(mod.SUB)).replace('{{TOC}}', toc).replace('{{OTHERS}}', others).replace('{{BODY}}', '\n'.join(body)).replace('{{KIND}}', kind)
    os.makedirs(out, exist_ok=True)
    open(os.path.join(out, kind + '.html'), 'w', encoding='utf-8').write(page)
    return len(secs)

PAGE = open(os.path.join(os.path.dirname(__file__), 'page.html'), encoding='utf-8').read()

if __name__ == '__main__':
    imgdir, out = sys.argv[1:3]
    os.makedirs(os.path.join(out, 'img'), exist_ok=True)
    for kind, _, _ in DOCS:
        n = build(kind, imgdir, out)
        print(kind, n, 'sections')
        mod = __import__('spec_' + kind)
        for s in mod.S:
            f = os.path.join(imgdir, s['id'] + '.jpg')
            if os.path.exists(f): shutil.copy(f, os.path.join(out, 'img', s['id'] + '.jpg'))
    shutil.copy(os.path.join(os.path.dirname(__file__), 'docs.css'), os.path.join(out, 'docs.css'))
    shutil.copy(os.path.join(os.path.dirname(__file__), 'docs.js'), os.path.join(out, 'docs.js'))
    idx = open(os.path.join(os.path.dirname(__file__), 'index.html'), encoding='utf-8').read()
    open(os.path.join(out, 'index.html'), 'w', encoding='utf-8').write(idx)
