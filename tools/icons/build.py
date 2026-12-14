# -*- coding: utf-8 -*-
"""iconset.py から、Web(web/icons.css)・PNGテクスチャ・タブレット用(PixelIcons.java)を作り直す。
使い方: python3 tools/icons/build.py"""
import os, sys, re, urllib.parse, io
sys.path.insert(0, os.path.dirname(__file__))
from iconset import ICONS, COLORS
from playwright.sync_api import sync_playwright
from PIL import Image

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..'))
WEB = os.path.join(ROOT, 'src/main/resources/web')
TEX = os.path.join(ROOT, 'src/main/resources/assets/keiba/textures/gui/icon')
JAVA = os.path.join(ROOT, 'src/main/java/com/keiba/mc/client/ui/PixelIcons.java')
SW = 1.8

def svg(inner, color='#000', size=24, sw=SW):
    inner = inner.replace('currentColor', color)
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="%d" height="%d" fill="none" stroke="%s" stroke-width="%s" '
            'stroke-linecap="round" stroke-linejoin="round">%s</svg>') % (size, size, color, sw, inner)

def web_css():
    out = ['/* 自動生成: tools/icons/build.py (元データは tools/icons/iconset.py)。線画アイコン。色は文字色(currentColor)に従います */',
           '.ic,[data-ic]::before{display:inline-block;width:1.15em;height:1.15em;vertical-align:-.2em;background:var(--ic-c,currentColor);'
           '-webkit-mask:var(--m) center/contain no-repeat;mask:var(--m) center/contain no-repeat}',
           '[data-ic]::before{content:"";margin-right:.42em;flex:none}',
           '[data-ic][data-ic-only]::before{margin-right:0}',
           '.ic.big{width:1.6em;height:1.6em}.ic.xl{width:2.4em;height:2.4em}']
    for k, v in ICONS.items():
        u = urllib.parse.quote(svg(v), safe="/:=' ")
        sel = '.ic[data-n="%s"],[data-ic="%s"]::before' % (k, k)
        out.append('%s{--m:url("data:image/svg+xml,%s")}' % (sel, u))
    return '\n'.join(out) + '\n'

def main():
    os.makedirs(TEX, exist_ok=True)
    open(os.path.join(WEB, 'icons.css'), 'w', encoding='utf-8').write(web_css())
    rows = {}
    with sync_playwright() as p:
        b = p.chromium.launch()
        pg = b.new_page(viewport={'width': 64, 'height': 64}, device_scale_factor=1)
        for k, v in ICONS.items():
            col = COLORS.get(k, 0xE8EEE9)
            # PNGテクスチャ(32px・色つき)
            pg.set_content('<body style="margin:0;background:transparent">' + svg(v, '#%06x' % col, 32, 2.3))
            png = pg.screenshot(clip={'x': 0, 'y': 0, 'width': 32, 'height': 32}, omit_background=True)
            open(os.path.join(TEX, k + '.png'), 'wb').write(png)
            # タブレット用(18px・白で描いて透明度だけ使う)
            pg.set_content('<body style="margin:0;background:transparent">' + svg(v, '#fff', 18, 2.0))
            im = Image.open(io.BytesIO(pg.screenshot(clip={'x': 0, 'y': 0, 'width': 18, 'height': 18}, omit_background=True))).convert('RGBA')
            s = ''
            for y in range(18):
                for x in range(18):
                    a = im.getpixel((x, y))[3]
                    s += '0' if a < 40 else '1' if a < 110 else '2' if a < 190 else '3'
            rows[k] = s
        b.close()
    lines = ['package com.keiba.mc.client.ui;', '', 'import net.minecraft.client.gui.GuiGraphicsExtractor;', '', 'import java.util.HashMap;', 'import java.util.Map;', '',
             '/** タブレットの画面で使う、小さなアイコン(18x18)。自動生成: tools/icons/build.py。画像ファイルを使わず fill だけで描くので、描画APIの違いに左右されません。 */',
             'public final class PixelIcons {', '    private PixelIcons() { }', '', '    public static final int N = 18;',
             '    private static final Map<String, String> DATA = new HashMap<>();',
             '    private static final Map<String, Integer> COLOR = new HashMap<>();', '    static {']
    for k, s in rows.items():
        lines.append('        DATA.put("%s", "%s");' % (k, s))
    for k, c in COLORS.items():
        lines.append('        COLOR.put("%s", 0x%06X);' % (k, c))
    lines += ['    }', '',
              '    public static boolean has(String name) { return DATA.containsKey(name); }', '',
              '    /** 既定の色(装備・訓練・スキルなど色の決まったもの)。なければ null。 */',
              '    public static Integer colorOf(String name) { return COLOR.get(name); }', '',
              '    /** name のアイコンを (x,y) から N x N の大きさで描く。rgb は 0xRRGGBB。同じ濃さが横に続く所は1回の fill にまとめる。 */',
              '    public static void draw(GuiGraphicsExtractor g, String name, int x, int y, int rgb) {',
              '        String d = DATA.get(name);',
              '        if (d == null) return;',
              '        int[] al = {0, 0x55, 0xAA, 0xFF};',
              '        for (int r = 0; r < N; r++) {',
              '            int c = 0;',
              '            while (c < N) {',
              '                int lv = d.charAt(r * N + c) - \'0\';',
              '                int e = c + 1;',
              '                while (e < N && d.charAt(r * N + e) - \'0\' == lv) e++;',
              '                if (lv > 0) g.fill(x + c, y + r, x + e, y + r + 1, (al[lv] << 24) | (rgb & 0xFFFFFF));',
              '                c = e;',
              '            }',
              '        }',
              '    }', '}', '']
    open(JAVA, 'w', encoding='utf-8').write('\n'.join(lines))
    print('icons:', len(ICONS))

main()
