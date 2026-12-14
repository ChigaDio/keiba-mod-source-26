#!/usr/bin/env python3
"""スロットの絵(リールの絵柄・ステージを走る馬)を、あとから差し替えるためのツール。

絵はゲームのコードに「文字のドット絵」として入っている(ファイル: SlotArtData.java)。このツールで
  1. export  … いまの絵を PNG にして取り出す(images/ に出る。差し替えの下書きにする)
  2. (images/ の PNG を、同じ大きさのまま描き直す・入れ替える)
  3. import  … PNG を読み込んで、SlotArtData.java を作り直す(コードに入る)
  4. check   … PNG の大きさ・色の数を確かめる(import の前に)
  5. sheet   … 全部を並べた確認用の画像(images/_sheet.png)を作る

大きさ(ぴったりこの大きさ。背景は透明):
  絵柄 symbol_0〜6_*.png ………… 14x14   (赤7・馬・BAR・ベル・スイカ・チェリー・リプレイ。リールに3倍で描く)
  走る馬 run_0.png, run_1.png ……… 26x16 (2コマ。ステージで交互に出す。右向き)
色は自由(透明=半透明も含め、アルファ128未満は「何もなし」)。色は文字のコードにして入れるので、全部で最大 %d 色まで。

使い方(リポジトリのルートで):
  python3 tools/slot_art/slot_art.py export
  python3 tools/slot_art/slot_art.py check
  python3 tools/slot_art/slot_art.py import
  python3 tools/slot_art/slot_art.py sheet
必要: Pillow(PIL)。
"""
import os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, '..', '..'))
DATA = os.path.join(ROOT, 'src', 'main', 'java', 'com', 'keiba', 'mc', 'client', 'ui', 'SlotArtData.java')
IMG = os.path.join(HERE, 'images')
SYMS = ['seven', 'horse', 'bar', 'bell', 'melon', 'cherry', 'replay']
SYM_SIZE = (14, 14)
RUN_SIZE = (26, 16)
RUN_FRAMES = 2
CHARS = 'kwrRtyYogGlbBcnNhsSpmMaAdDeEfFiIjJqQuUvVxXzZ0123456789@#$%&*+=?!~^'
MAXC = len(CHARS)
__doc__ = __doc__ % MAXC


def need_pil():
    try:
        from PIL import Image
        return Image
    except ImportError:
        sys.exit('Pillow(PIL)が必要です。 pip install pillow')


def parse_java(path):
    s = open(path, encoding='utf-8').read()
    pal = {}
    for m in re.finditer(r"case '(.)': return 0x([0-9A-Fa-f]{8});", s):
        pal[m.group(1)] = int(m.group(2), 16)

    def arr(name):
        i = s.index('static final String[][] %s = {' % name)
        j = s.index('};', i)
        body = s[i:j]
        frames, cur = [], None
        for line in body.split('\n')[1:]:
            t = line.strip()
            if t.startswith('{'):
                cur = []
            elif t.startswith('}'):
                if cur is not None:
                    frames.append(cur); cur = None
            else:
                m = re.match(r'"([^"]*)"', t)
                if m and cur is not None:
                    cur.append(m.group(1))
        return frames
    return pal, arr('ICON'), arr('HORSE_RUN')


def argb(v): return ((v >> 16) & 255, (v >> 8) & 255, v & 255, (v >> 24) & 255)


def frame_to_img(Image, rows, pal):
    h = len(rows); w = max(len(r) for r in rows)
    im = Image.new('RGBA', (w, h), (0, 0, 0, 0))
    for y, r in enumerate(rows):
        for x, ch in enumerate(r):
            if ch != '.' and ch in pal:
                im.putpixel((x, y), argb(pal[ch]))
    return im


def names():
    out = [('symbol_%d_%s.png' % (i, n), SYM_SIZE) for i, n in enumerate(SYMS)]
    out += [('run_%d.png' % i, RUN_SIZE) for i in range(RUN_FRAMES)]
    return out


def cmd_export():
    Image = need_pil()
    pal, icons, runs = parse_java(DATA)
    os.makedirs(IMG, exist_ok=True)
    frames = icons + runs
    for (fn, size), rows in zip(names(), frames):
        frame_to_img(Image, rows, pal).save(os.path.join(IMG, fn))
    print('取り出しました: %s (%d枚)' % (IMG, len(frames)))


def load_all(Image):
    errs, imgs = [], []
    for fn, size in names():
        p = os.path.join(IMG, fn)
        if not os.path.exists(p):
            errs.append('ない: %s (%dx%d)' % (fn, size[0], size[1])); imgs.append(None); continue
        im = Image.open(p).convert('RGBA')
        if im.size != size:
            errs.append('大きさがちがう: %s は %dx%d (正しくは %dx%d)' % (fn, im.size[0], im.size[1], size[0], size[1]))
        imgs.append(im)
    return errs, imgs


def colors_of(imgs):
    cs = []
    for im in imgs:
        if im is None: continue
        for y in range(im.size[1]):
            for x in range(im.size[0]):
                r, g, b, a = im.getpixel((x, y))
                if a >= 128 and (r, g, b) not in cs:
                    cs.append((r, g, b))
    return cs


def cmd_check():
    Image = need_pil()
    errs, imgs = load_all(Image)
    n = len(colors_of(imgs))
    for e in errs: print('NG ' + e)
    print('色の数: %d / %d' % (n, MAXC))
    if n > MAXC: errs.append('色が多すぎます')
    print('OK' if not errs else 'NG: 直してからもう一度')
    return not errs


def cmd_import():
    Image = need_pil()
    errs, imgs = load_all(Image)
    if errs:
        for e in errs: print('NG ' + e)
        sys.exit('取り込めません')
    old_pal = parse_java(DATA)[0] if os.path.exists(DATA) else {}
    by_rgb = {}
    for ch, v in old_pal.items():
        by_rgb.setdefault(argb(v)[:3], ch)   # 前と同じ色は同じ文字のまま(差分が小さくなる)
    cs = colors_of(imgs)
    if len(cs) > MAXC:
        sys.exit('色が多すぎます(%d色。最大 %d色)。減色してください' % (len(cs), MAXC))
    pal = {}
    free = [c for c in CHARS]
    for rgb in cs:
        if rgb in by_rgb and by_rgb[rgb] not in pal:
            pal[by_rgb[rgb]] = rgb; free.remove(by_rgb[rgb])
    inv = {v: k for k, v in pal.items()}
    for rgb in cs:
        if rgb not in inv:
            ch = free.pop(0); pal[ch] = rgb; inv[rgb] = ch
    def rows_of(im):
        out = []
        for y in range(im.size[1]):
            r = ''
            for x in range(im.size[0]):
                px = im.getpixel((x, y))
                r += inv[px[:3]] if px[3] >= 128 else '.'
            out.append(r)
        return out
    all_rows = [rows_of(im) for im in imgs]
    write_java(pal, all_rows[:len(SYMS)], all_rows[len(SYMS):])
    print('SlotArtData.java を作りました(色 %d)。ゲームを作り直すと反映されます' % len(pal))


def write_java(pal, icons, runs):
    L = []
    L.append('package com.keiba.mc.client.ui;\n')
    L.append('/**\n * スロットの絵(リールの絵柄 14x14 ×7・走る馬 26x16 ×2コマ)のデータ。**このファイルは tools/slot_art/slot_art.py が作る**(手で直さない)。')
    L.append(' * 差し替えるときは: python3 tools/slot_art/slot_art.py export → images/ の PNG を描き直す → import。')
    L.append(' * 文字 1 つ = 1ドット。 "." は何もなし。色は color(char)。並びは Slot.SYM と同じ(赤7・馬・BAR・ベル・スイカ・チェリー・リプレイ)。\n */')
    L.append('final class SlotArtData {\n    private SlotArtData() {}\n')
    L.append('    static int color(char c) {\n        switch (c) {')
    for ch, (r, g, b) in pal.items():
        L.append("            case '%s': return 0xFF%02X%02X%02X;" % (ch, r, g, b))
    L.append('            default: return 0;\n        }\n    }\n')
    def emit(name, frames, label):
        L.append('    static final String[][] %s = {' % name)
        for i, rows in enumerate(frames):
            L.append('        { // ' + label(i))
            for r in rows: L.append('            "%s",' % r.replace('\\', '\\\\').replace('"', '\\"'))
            L.append('        },')
        L.append('    };\n')
    emit('ICON', icons, lambda i: SYMS[i].upper())
    emit('HORSE_RUN', runs, lambda i: 'RUN%d' % i)
    L.append('}')
    open(DATA, 'w', encoding='utf-8').write('\n'.join(L) + '\n')


def cmd_sheet():
    Image = need_pil()
    errs, imgs = load_all(Image)
    if errs:
        for e in errs: print('NG ' + e)
    imgs = [i for i in imgs if i is not None]
    S = 8
    W = sum(i.size[0] * S + 8 for i in imgs[:len(SYMS)]) + 8
    H = 14 * S + 16 + 16 * S + 16
    sheet = Image.new('RGBA', (max(W, 2 * (26 * S + 8) + 8), H), (60, 60, 70, 255))
    x = 8
    for i in imgs[:len(SYMS)]:
        sheet.alpha_composite(i.resize((i.size[0] * S, i.size[1] * S), Image.NEAREST), (x, 8)); x += i.size[0] * S + 8
    x = 8
    for i in imgs[len(SYMS):]:
        sheet.alpha_composite(i.resize((i.size[0] * S, i.size[1] * S), Image.NEAREST), (x, 14 * S + 16)); x += i.size[0] * S + 8
    sheet.save(os.path.join(IMG, '_sheet.png'))
    print('確認用の画像: ' + os.path.join(IMG, '_sheet.png'))


if __name__ == '__main__':
    cmd = sys.argv[1] if len(sys.argv) > 1 else ''
    if cmd == 'export': cmd_export()
    elif cmd == 'import': cmd_import()
    elif cmd == 'check': sys.exit(0 if cmd_check() else 1)
    elif cmd == 'sheet': cmd_sheet()
    else: print(__doc__)
