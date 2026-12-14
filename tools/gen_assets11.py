#!/usr/bin/env python3
"""第11版のブロック(馬探放牧ブロック・スロット台)のテクスチャ/モデル/ブロックステート/アイテム/言語を作る(PIL)。
使い方: python3 tools/gen_assets11.py  (リポジトリのルートで)
スロット台は 幅1・高さ2 の専用ブロック。上段=リール窓+上部の台番号の看板、下段=ボタン・コイントレイ・レバー。
台番号(1〜24)ごとに看板の絵(slot_num_N / VIP は slot_numv_N)とモデルを作る。"""
import json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from PIL import Image, ImageDraw
from gen_assets10 import w, png, hexc, A, D, box

# ---------------------------------------------------------------- 馬探放牧ブロック
def paddock_tex():
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 255))
    d = ImageDraw.Draw(im)
    # 左上: 干し草
    d.rectangle((0, 0, 7, 7), fill=hexc('#d8b44a'))
    for y in range(0, 8, 2): d.line((0, y, 7, y), fill=hexc('#b8923a'))
    for (x, y) in [(1, 1), (4, 3), (6, 5), (2, 6)]: d.point((x, y), fill=hexc('#f0d880'))
    # 右上: 木
    d.rectangle((8, 0, 15, 7), fill=hexc('#8a5a2a'))
    for x in (9, 11, 13, 15): d.line((x, 0, x, 7), fill=hexc('#6a4220'))
    # 左下: 看板(緑地に蹄鉄)
    d.rectangle((0, 8, 7, 15), fill=hexc('#2f7a3c'), outline=hexc('#f4ecd0'))
    gold = hexc('#f4d050')
    for (x, y) in [(2, 10), (2, 11), (2, 12), (3, 13), (4, 13), (5, 13), (5, 12), (5, 11), (5, 10)]: d.point((x, y), fill=gold)
    # 右下: 濃い木(帽子・ふち)
    d.rectangle((8, 8, 15, 15), fill=hexc('#5a3a1a'))
    png('block/scout_paddock.png', im)

def paddock_model():
    HAY = [0, 0, 8, 8]; WOOD = [8, 0, 16, 8]; SIGN = [0, 8, 8, 16]; DARK = [8, 8, 16, 16]
    def u(uv): return {f: {'uv': uv, 'texture': '#t'} for f in ('north', 'south', 'east', 'west', 'up', 'down')}
    board = u(WOOD); board['north'] = {'uv': SIGN, 'texture': '#t'}; board['south'] = {'uv': SIGN, 'texture': '#t'}
    els = [box([1, 0, 1], [15, 4, 15], u(HAY)),          # 干し草の台
           box([7, 4, 7], [9, 13, 9], u(WOOD)),          # 支柱
           box([3, 8, 9], [13, 13, 10], board),          # 看板(蹄鉄)
           box([6.5, 13, 6.5], [9.5, 14, 9.5], u(DARK))]  # 帽子
    return {'textures': {'t': 'keiba:block/scout_paddock', 'particle': 'keiba:block/scout_paddock'}, 'elements': els,
            'display': {'gui': {'rotation': [30, 225, 0], 'scale': [0.7, 0.7, 0.7]}, 'fixed': {'scale': [0.8, 0.8, 0.8]}}}

# ---------------------------------------------------------------- スロット台
FONT = {'0': ['111', '101', '101', '101', '111'], '1': ['010', '110', '010', '010', '111'], '2': ['111', '001', '111', '100', '111'],
        '3': ['111', '001', '111', '001', '111'], '4': ['101', '101', '111', '001', '001'], '5': ['111', '100', '111', '001', '111'],
        '6': ['111', '100', '111', '101', '111'], '7': ['111', '001', '010', '010', '010'], '8': ['111', '101', '111', '101', '111'],
        '9': ['111', '101', '111', '001', '111'], '-': ['000', '000', '111', '000', '000']}

def text_w(s, sc): return len(s) * 3 * sc + (len(s) - 1) * sc

def draw_text(d, s, x, y, sc, col):
    for ch in s:
        for r, row in enumerate(FONT[ch]):
            for c, v in enumerate(row):
                if v == '1': d.rectangle((x + c * sc, y + r * sc, x + c * sc + sc - 1, y + r * sc + sc - 1), fill=col)
        x += 4 * sc

def cell(c, r, cw=1, ch=1): return [4 * c, 4 * r, 4 * (c + cw), 4 * (r + ch)]

def cab_tex(vip):
    im = Image.new('RGBA', (64, 64), (0, 0, 0, 255))
    d = ImageDraw.Draw(im)
    body = '#7a2ab0' if vip else '#c4232c'; bodyd = '#531a7c' if vip else '#8a1218'; bodyl = '#a65ad8' if vip else '#ec5a52'
    def px(c, r): return (16 * c, 16 * r, 16 * c + 15, 16 * r + 15)
    # (0,0) 本体
    x0, y0, x1, y1 = px(0, 0); d.rectangle((x0, y0, x1, y1), fill=hexc(body))
    d.line((x0, y0, x1, y0), fill=hexc(bodyl)); d.line((x0, y0, x0, y1), fill=hexc(bodyl)); d.line((x0, y1, x1, y1), fill=hexc(bodyd)); d.line((x1, y0, x1, y1), fill=hexc(bodyd))
    for y in range(y0 + 3, y1, 4): d.line((x0 + 2, y, x1 - 2, y), fill=hexc(bodyd))
    # (1,0) 金のふち
    x0, y0, x1, y1 = px(1, 0); d.rectangle((x0, y0, x1, y1), fill=hexc('#e6b83c'))
    d.line((x0, y0 + 1, x1, y0 + 1), fill=hexc('#fff0a0')); d.line((x0, y1 - 1, x1, y1 - 1), fill=hexc('#9a7418'))
    # (2,0) 黒
    x0, y0, x1, y1 = px(2, 0); d.rectangle((x0, y0, x1, y1), fill=hexc('#1c1c24'))
    for (x, y) in [(3, 3), (9, 6), (5, 11), (12, 12)]: d.point((x0 + x, y0 + y), fill=hexc('#2c2c38'))
    # (3,0) 銀
    x0, y0, x1, y1 = px(3, 0); d.rectangle((x0, y0, x1, y1), fill=hexc('#a8b0ba'))
    d.line((x0, y0, x1, y0), fill=hexc('#e8eef4')); d.line((x0, y1, x1, y1), fill=hexc('#6a727c'))
    # (0,1) ボタンデッキ(上から見た絵): 黒地に色ボタン5つ+大きなスタート
    x0, y0, x1, y1 = px(0, 1); d.rectangle((x0, y0, x1, y1), fill=hexc('#26262e'))
    for i, c in enumerate(['#f04a4a', '#f0a030', '#f0e040', '#40c860', '#4a8af0']):
        bx = x0 + 1 + i * 3; d.rectangle((bx, y0 + 2, bx + 1, y0 + 4), fill=hexc(c))
    d.rectangle((x0 + 4, y0 + 8, x0 + 11, y0 + 13), fill=hexc('#e8e8f0'), outline=hexc('#808090'))
    d.rectangle((x0 + 6, y0 + 10, x0 + 9, y0 + 11), fill=hexc('#40c860'))
    # (1,1) コイントレイ前面: 受け口
    x0, y0, x1, y1 = px(1, 1); d.rectangle((x0, y0, x1, y1), fill=hexc('#3a3a44'))
    d.rectangle((x0 + 2, y0 + 5, x1 - 2, y0 + 10), fill=hexc('#0a0a0e'), outline=hexc('#b8c0c8'))
    # (2,1) レバーの玉
    x0, y0, x1, y1 = px(2, 1); d.rectangle((x0, y0, x1, y1), fill=hexc('#d02020'))
    d.rectangle((x0 + 3, y0 + 3, x0 + 6, y0 + 6), fill=hexc('#ff8a80'))
    # (3,1) ランプ
    x0, y0, x1, y1 = px(3, 1); d.rectangle((x0, y0, x1, y1), fill=hexc('#ff7ae8' if vip else '#ffe070'))
    for i in range(0, 16, 4): d.rectangle((x0 + i, y0 + 5, x0 + i + 1, y0 + 10), fill=hexc('#ffffff'))
    # (0..1,2) リール窓(32x16): 黒い枠・3本のリール・ペイライン
    x0, y0 = 0, 32
    d.rectangle((x0, y0, x0 + 31, y0 + 15), fill=hexc('#101014'))
    for i in range(3):
        rx = x0 + 2 + i * 10; d.rectangle((rx, y0 + 2, rx + 8, y0 + 13), fill=hexc('#f4f4f0'))
        d.line((rx, y0 + 2, rx, y0 + 13), fill=hexc('#c8c8c0')); d.line((rx + 8, y0 + 2, rx + 8, y0 + 13), fill=hexc('#a8a8a0'))
    # 7(赤) / BAR(黒帯) / さくらんぼ
    r0 = x0 + 2
    for (a, b) in [(2, 0), (3, 0), (4, 0), (5, 0), (6, 0), (6, 1), (5, 2), (5, 3), (4, 4), (4, 5), (4, 6)]:
        d.rectangle((r0 + a, y0 + 4 + b, r0 + a, y0 + 4 + b + (1 if b in (0, 1) else 0)), fill=hexc('#d82020'))
    r1 = x0 + 12
    for yy in (4, 7, 10): d.rectangle((r1 + 1, y0 + yy, r1 + 7, y0 + yy + 1), fill=hexc('#202028'))
    r2 = x0 + 22
    d.ellipse((r2 + 1, y0 + 8, r2 + 4, y0 + 11), fill=hexc('#e02030')); d.ellipse((r2 + 5, y0 + 8, r2 + 8, y0 + 11), fill=hexc('#e02030'))
    d.line((r2 + 3, y0 + 8, r2 + 5, y0 + 4), fill=hexc('#2a8a2a')); d.line((r2 + 6, y0 + 8, r2 + 5, y0 + 4), fill=hexc('#2a8a2a'))
    d.line((x0 + 1, y0 + 8, x0 + 30, y0 + 8), fill=hexc('#ff3030'))   # ペイライン
    d.rectangle((x0, y0, x0 + 31, y0 + 15), outline=hexc('#e6b83c'))
    # (2,2) 配当表
    x0, y0, x1, y1 = px(2, 2); d.rectangle((x0, y0, x1, y1), fill=hexc('#14141a'), outline=hexc('#e6b83c'))
    for i, c in enumerate(['#d82020', '#f0e040', '#40c860', '#4a8af0']):
        yy = y0 + 2 + i * 3; d.rectangle((x0 + 2, yy, x0 + 4, yy + 1), fill=hexc(c)); d.line((x0 + 7, yy, x1 - 2, yy), fill=hexc('#c8c8d0'))
    png('block/slot_cab%s.png' % ('_vip' if vip else ''), im)

def num_tex(n, vip):
    s = '--' if n == 0 else str(n)
    im = Image.new('RGBA', (64, 64), hexc('#0c0c12'))
    d = ImageDraw.Draw(im)
    col = hexc('#ff8aff' if vip else '#ffd24a'); edge = hexc('#c05ac0' if vip else '#b88a20')
    # 看板(正面): 56x20 (uv 1,0〜15,5)
    d.rectangle((4, 0, 59, 19), fill=hexc('#14141c'), outline=edge)
    draw_text(d, s, 4 + (56 - text_w(s, 3)) // 2, 2, 3, col)
    # 天面: 56x32 (uv 1,8〜15,16)。奥(上)が看板の上になる向きの絵なので、手前から見て読めるように 180度回して貼る
    d.rectangle((4, 32, 59, 63), fill=hexc('#14141c'), outline=edge)
    draw_text(d, s, 4 + (56 - text_w(s, 5)) // 2, 32 + (32 - 25) // 2, 5, col)
    png('block/slot_num%s_%d.png' % ('v' if vip else '', n), im)

def slot_parts():
    BODY = cell(0, 0); TRIM = cell(1, 0); DARK = cell(2, 0); METAL = cell(3, 0)
    BTN = cell(0, 1); TRAY = cell(1, 1); KNOB = cell(2, 1); LAMP = cell(3, 1); REEL = cell(0, 2, 2, 1); PAY = cell(2, 2)
    def u(uv, tex='#cab'): return {f: {'uv': uv, 'texture': tex} for f in ('north', 'south', 'east', 'west', 'up', 'down')}
    def with_(base, **kw):
        out = dict(base)
        for k, v in kw.items(): out[k] = v
        return out
    def f(uv, tex='#cab', **extra): d = {'uv': uv, 'texture': tex}; d.update(extra); return d
    lower = [
        box([1, 0, 2], [15, 2, 16], u(DARK)),                                              # 土台
        box([2, 2, 5], [14, 10, 16], with_(u(BODY), down=f(DARK))),                        # 本体
        box([4, 2.5, 3], [12, 5, 5], with_(u(METAL), north=f(TRAY), up=f(DARK))),          # コイントレイ
        box([2, 10, 2], [14, 12, 11], with_(u(BODY), north=f(DARK), up=f(BTN), down=f(DARK))),   # ボタンデッキ
        box([2, 12, 5], [14, 16, 16], with_(u(BODY), north=f(PAY))),                       # 配当表
        box([14, 6, 9], [15, 14, 10], u(METAL)),                                           # レバーの軸
        box([14, 14, 8], [16, 16, 10], u(KNOB)),                                           # レバーの玉
    ]
    upper = [
        box([2, 0, 5], [14, 11, 16], with_(u(BODY), north=f(REEL))),                       # リール窓
        box([1, 11, 3], [15, 16, 16], with_(u(TRIM), north=f([1, 0, 15, 5], '#num'), up=f([1, 8, 15, 16], '#num', rotation=180), down=f(DARK))),   # 上部の看板(台番号)
        box([1, 11, 2.9], [15, 12, 3], with_(u(LAMP), east=f(LAMP), west=f(LAMP))),         # 看板の下の電球の帯
    ]
    return lower, upper

DISPLAY = {'gui': {'rotation': [30, 225, 0], 'scale': [0.55, 0.55, 0.55]}, 'fixed': {'scale': [0.6, 0.6, 0.6]},
           'thirdperson_righthand': {'scale': [0.3, 0.3, 0.3]}, 'ground': {'scale': [0.3, 0.3, 0.3]}}

def slot_main():
    cab_tex(False); cab_tex(True)
    for v in (False, True):
        for n in range(0, 25): num_tex(n, v)
    lower, upper = slot_parts()
    for v in (False, True):
        suf = '_vip' if v else ''
        w(os.path.join(A, 'models/block/slot_lower%s.json' % suf),
          {'textures': {'cab': 'keiba:block/slot_cab%s' % suf, 'particle': 'keiba:block/slot_cab%s' % suf}, 'elements': lower, 'display': DISPLAY})
        for n in range(0, 25):
            w(os.path.join(A, 'models/block/slot_upper%s_%d.json' % (suf, n)),
              {'textures': {'cab': 'keiba:block/slot_cab%s' % suf, 'num': 'keiba:block/slot_num%s_%d' % ('v' if v else '', n), 'particle': 'keiba:block/slot_cab%s' % suf},
               'elements': upper, 'display': DISPLAY})
    parts = []
    for f, y in (('north', 0), ('east', 90), ('south', 180), ('west', 270)):
        for v in (False, True):
            suf = '_vip' if v else ''
            ap = {'model': 'keiba:block/slot_lower%s' % suf}
            if y: ap['y'] = y
            parts.append({'when': {'half': 'lower', 'facing': f, 'vip': 'true' if v else 'false'}, 'apply': ap})
            for n in range(0, 25):
                ap = {'model': 'keiba:block/slot_upper%s_%d' % (suf, n)}
                if y: ap['y'] = y
                parts.append({'when': {'half': 'upper', 'facing': f, 'vip': 'true' if v else 'false', 'num': str(n)}, 'apply': ap})
    w(os.path.join(A, 'blockstates/slot_machine.json'), {'multipart': parts})
    w(os.path.join(A, 'items/slot_machine.json'), {'model': {'type': 'minecraft:model', 'model': 'keiba:item/slot_machine'}})
    w(os.path.join(A, 'models/item/slot_machine.json'), {'parent': 'keiba:block/slot_upper_1'})

def main():
    paddock_tex()
    w(os.path.join(A, 'models/block/scout_paddock.json'), paddock_model())
    w(os.path.join(A, 'blockstates/scout_paddock.json'), {'variants': {'': {'model': 'keiba:block/scout_paddock'}}})
    w(os.path.join(A, 'items/scout_paddock.json'), {'model': {'type': 'minecraft:model', 'model': 'keiba:item/scout_paddock'}})
    w(os.path.join(A, 'models/item/scout_paddock.json'), {'parent': 'keiba:block/scout_paddock'})
    w(os.path.join(D, 'loot_table/blocks/scout_paddock.json'), {'type': 'minecraft:block', 'pools': [{'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': 'keiba:scout_paddock'}], 'conditions': [{'condition': 'minecraft:survives_explosion'}]}]})
    slot_main()
    ja = {'block.keiba.scout_paddock': '馬探放牧ブロック', 'block.keiba.slot_machine': 'スロット台'}
    en = {'block.keiba.scout_paddock': "Scout's Paddock Block", 'block.keiba.slot_machine': 'Slot Machine'}
    for fn, add in (('ja_jp', ja), ('en_us', en)):
        p = os.path.join(A, 'lang/%s.json' % fn)
        dd = json.load(open(p, encoding='utf-8'))
        dd.update(add)
        open(p, 'w', encoding='utf-8').write(json.dumps(dd, indent=1, ensure_ascii=False))
    print('ok')

if __name__ == '__main__':
    main()
