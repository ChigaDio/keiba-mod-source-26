#!/usr/bin/env python3
"""第10版のブロック・アイテムのテクスチャ/モデル/ブロックステート/レシピ/ルートテーブル/言語を作る(PIL)。
使い方: python3 tools/gen_assets10.py  (リポジトリのルートで)"""
import json, os, sys
from PIL import Image, ImageDraw

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main', 'resources')
A = os.path.join(ROOT, 'assets', 'keiba')
D = os.path.join(ROOT, 'data', 'keiba')

def w(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w', encoding='utf-8') as f:
        json.dump(obj, f, indent=1, ensure_ascii=False)

def png(rel, img):
    p = os.path.join(A, 'textures', rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    img.save(p)

def hexc(s, a=255):
    s = s.lstrip('#')
    return (int(s[0:2], 16), int(s[2:4], 16), int(s[4:6], 16), a)

# ---------------------------------------------------------------- 望遠鏡(アイテム)
def telescope():
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    # 斜めの筒(左下→右上): 3つの太さの真鍮の筒
    segs = [((2, 13), (6, 9), 3, '#8a5a1e', '#c8923a'), ((6, 9), (10, 5), 3, '#a06a24', '#e0b050'), ((10, 5), (13, 2), 2, '#7a4a18', '#d0a040')]
    for (x0, y0), (x1, y1), th, dark, light in segs:
        n = max(abs(x1 - x0), abs(y1 - y0))
        for i in range(n + 1):
            x = x0 + (x1 - x0) * i // max(1, n); y = y0 + (y1 - y0) * i // max(1, n)
            for dx in range(-th // 2, th // 2 + 1):
                d.point((x + dx, y), fill=hexc(light if dx <= 0 else dark))
                d.point((x, y + dx), fill=hexc(light if dx <= 0 else dark))
    # 接合部のリング
    for (x, y) in [(6, 9), (10, 5)]:
        d.rectangle((x - 1, y - 1, x + 1, y + 1), outline=hexc('#4a2c0c'))
    # レンズ(対物側は青白い光)と接眼部
    d.rectangle((12, 1, 14, 3), fill=hexc('#bfe8ff'), outline=hexc('#2a2a2a'))
    d.point((12, 1), fill=hexc('#ffffff'))
    d.rectangle((1, 12, 3, 14), fill=hexc('#2a2a2a'))
    d.point((2, 13), fill=hexc('#6a6a6a'))
    png('item/telescope.png', im)

# ---------------------------------------------------------------- 野生馬のスポーンブロック
def wild_spawn():
    im = Image.new('RGBA', (16, 16), hexc('#5a9a3a'))
    d = ImageDraw.Draw(im)
    for i in range(0, 16):
        for j in range(0, 16):
            if (i * 7 + j * 13) % 11 == 0: d.point((i, j), fill=hexc('#4a8a2e'))
            if (i * 5 + j * 3) % 17 == 0: d.point((i, j), fill=hexc('#74b84e'))
    d.rectangle((0, 0, 15, 15), outline=hexc('#3a6a24'))
    # 蹄鉄(U字)
    gold = hexc('#f0c040'); dark = hexc('#8a6a10')
    for (x, y) in [(5, 4), (4, 5), (4, 6), (4, 7), (4, 8), (5, 9), (6, 10), (9, 10), (10, 9), (11, 8), (11, 7), (11, 6), (11, 5), (10, 4)]:
        d.point((x, y), fill=gold)
    for (x, y) in [(5, 5), (5, 6), (5, 7), (5, 8), (10, 5), (10, 6), (10, 7), (10, 8)]:
        d.point((x, y), fill=dark)
    d.point((7, 11), fill=gold); d.point((8, 11), fill=gold)
    png('block/wild_spawn.png', im)

# ---------------------------------------------------------------- 馬鉄屋の作業台
def farrier_bench():
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 255))
    d = ImageDraw.Draw(im)
    # 左上 8x8: 天板(板目の木)
    d.rectangle((0, 0, 7, 7), fill=hexc('#a8783c'))
    for y in (1, 3, 5, 7): d.line((0, y, 7, y), fill=hexc('#8a5e2a'))
    for (x, y) in [(2, 0), (5, 2), (1, 4), (6, 6)]: d.point((x, y), fill=hexc('#c89a58'))
    # 右上 8x8: 側面(濃い木+鉄の帯)
    d.rectangle((8, 0, 15, 7), fill=hexc('#6a4420'))
    d.rectangle((8, 0, 15, 1), fill=hexc('#4a4a50')); d.rectangle((8, 6, 15, 7), fill=hexc('#4a4a50'))
    for x in (9, 12, 15): d.line((x, 2, x, 5), fill=hexc('#4e3016'))
    # 左下 8x8: 鉄(金床)
    d.rectangle((0, 8, 7, 15), fill=hexc('#555a62'))
    for y in range(8, 16):
        for x in range(0, 8):
            if (x + y) % 5 == 0: d.point((x, y), fill=hexc('#6e747e'))
            if (x * 3 + y) % 7 == 0: d.point((x, y), fill=hexc('#3e4248'))
    d.line((0, 8, 7, 8), fill=hexc('#8a9098'))
    # 右下 8x8: 熱した鉄・蹄鉄(橙〜赤)
    d.rectangle((8, 8, 15, 15), fill=hexc('#c85a1a'))
    for y in range(8, 16):
        for x in range(8, 16):
            if (x + y) % 3 == 0: d.point((x, y), fill=hexc('#f0902a'))
            if (x * 2 + y) % 7 == 0: d.point((x, y), fill=hexc('#8a2a0a'))
    png('block/farrier_bench.png', im)

def box(frm, to, faces):
    return {'from': frm, 'to': to, 'faces': faces}

def uvset(uv):
    return {f: {'uv': uv, 'texture': '#t'} for f in ('north', 'south', 'east', 'west', 'up', 'down')}

TOP = [0, 0, 8, 8]; SIDE = [8, 0, 16, 8]; IRON = [0, 8, 8, 16]; HOT = [8, 8, 16, 16]

def bench_model():
    els = []
    # 天板
    els.append(box([0, 10, 1], [16, 13, 15], {**uvset(SIDE), 'up': {'uv': TOP, 'texture': '#t'}, 'down': {'uv': SIDE, 'texture': '#t'}}))
    # 4本の脚
    for (x, z) in [(1, 2), (12, 2), (1, 11), (12, 11)]:
        els.append(box([x, 0, z], [x + 3, 10, z + 3], uvset(SIDE)))
    # 脚のあいだの貫(鉄の補強)
    els.append(box([1, 3, 4], [15, 5, 6], uvset(IRON)))
    els.append(box([1, 3, 10], [15, 5, 12], uvset(IRON)))
    # 金床(台座+胴+角)
    els.append(box([4, 13, 5], [10, 14, 11], uvset(IRON)))
    els.append(box([5, 14, 6], [9, 16, 10], uvset(IRON)))
    els.append(box([3, 15, 6.5], [5, 16, 9.5], uvset(IRON)))
    # 熱した蹄鉄(天板の右)
    els.append(box([11, 13, 6], [14, 13.6, 10], uvset(HOT)))
    # 金槌(柄と頭)
    els.append(box([2, 13, 12], [9, 14, 13], uvset(SIDE)))
    els.append(box([8, 13, 11.5], [11, 15, 13.5], uvset(IRON)))
    # 後ろの工具かけ板と火床
    els.append(box([0, 13, 14], [16, 16, 15], uvset(SIDE)))
    for x in (2, 6, 10):
        els.append(box([x, 12.2, 13], [x + 1, 13, 14], uvset(IRON)))
    return {'textures': {'t': 'keiba:block/farrier_bench', 'particle': 'keiba:block/farrier_bench'}, 'elements': els,
            'display': {'gui': {'rotation': [30, 225, 0], 'scale': [0.62, 0.62, 0.62]}, 'fixed': {'rotation': [0, 180, 0], 'scale': [0.6, 0.6, 0.6]},
                        'thirdperson_righthand': {'scale': [0.35, 0.35, 0.35]}, 'firstperson_righthand': {'rotation': [0, 45, 0], 'scale': [0.4, 0.4, 0.4]}, 'ground': {'scale': [0.35, 0.35, 0.35]}}}

def wild_model():
    t = {f: {'uv': [0, 0, 16, 16], 'texture': '#t'} for f in ('north', 'south', 'east', 'west', 'up', 'down')}
    t['north']['uv'] = t['south']['uv'] = t['east']['uv'] = t['west']['uv'] = [0, 0, 16, 2]
    return {'textures': {'t': 'keiba:block/wild_spawn', 'particle': 'keiba:block/wild_spawn'},
            'elements': [box([0, 0, 0], [16, 2, 16], t)],
            'display': {'gui': {'rotation': [30, 225, 0], 'scale': [0.7, 0.7, 0.7]}, 'fixed': {'scale': [0.8, 0.8, 0.8]}}}

# ---------------------------------------------------------------- 訓練場の台(12種×消灯/点灯)
KINDS = ['desk', 'gate', 'sprint_start', 'sprint_goal', 'mash', 'post', 'rhythm', 'menu', 'eye', 'blend', 'growth', 'care']
KCOL = ['#3a6ea8', '#d8a020', '#2a9a4a', '#c83a3a', '#b86a2a', '#7a4aaa', '#2a9aaa', '#4a7a3a', '#6a6aa8', '#aa7a3a', '#5aaa3a', '#c85a8a']

def icon(d, k, c, lit):
    """12x12 の中身(2,2)-(13,13)に絵を描く。"""
    wh = hexc('#ffffff'); col = hexc(c); dk = hexc('#202830')
    name = KINDS[k]
    if name == 'desk':      # クリップボード
        d.rectangle((4, 3, 11, 13), fill=wh, outline=dk); d.rectangle((6, 2, 9, 4), fill=col, outline=dk)
        for y in (6, 8, 10): d.line((5, y, 10, y), fill=col)
    elif name == 'gate':    # ゲートとランプ
        d.rectangle((3, 6, 12, 13), fill=hexc('#4a4a50'), outline=dk)
        for x in (5, 7, 9, 11): d.line((x, 7, x, 12), fill=hexc('#a0a0a8'))
        d.ellipse((6, 2, 9, 5), fill=hexc('#ff4040') if lit else hexc('#601818'), outline=dk)
    elif name == 'sprint_start':  # 緑の旗と矢印
        d.line((4, 3, 4, 13), fill=dk); d.polygon([(5, 3), (12, 5), (5, 8)], fill=col)
        d.polygon([(7, 11), (12, 11), (10, 9)], fill=wh)
    elif name == 'sprint_goal':   # チェッカー旗
        d.line((3, 3, 3, 13), fill=dk)
        for yy in range(4):
            for xx in range(5):
                d.rectangle((4 + xx * 2, 3 + yy * 2, 5 + xx * 2, 4 + yy * 2), fill=dk if (xx + yy) % 2 == 0 else wh)
    elif name == 'mash':    # 木馬(頭と首)
        d.polygon([(4, 12), (4, 6), (7, 3), (11, 4), (12, 7), (9, 7), (9, 12)], fill=col, outline=dk); d.point((9, 5), fill=wh)
    elif name == 'post':    # ポスト(縞のポール)
        for y in range(2, 14):
            d.line((7, y, 8, y), fill=wh if (y // 2) % 2 == 0 else col)
        d.ellipse((5, 1, 10, 4), fill=col, outline=dk)
    elif name == 'rhythm':  # 4色の丸
        for (x, y, cc) in [(4, 4, '#e03030'), (9, 4, '#3060e0'), (4, 9, '#e0c030'), (9, 9, '#30b050')]:
            d.ellipse((x, y, x + 3, y + 3), fill=hexc(cc), outline=dk)
    elif name == 'menu':    # チェックリスト
        for y in (4, 8, 12):
            d.rectangle((3, y - 1, 5, y + 1), outline=wh); d.line((7, y, 12, y), fill=wh)
        d.point((4, 4), fill=col); d.point((4, 8), fill=col)
    elif name == 'eye':     # 目
        d.ellipse((2, 5, 13, 11), fill=wh, outline=dk); d.ellipse((6, 6, 9, 10), fill=col, outline=dk); d.point((7, 7), fill=wh)
    elif name == 'blend':   # バケツと穀物
        d.polygon([(4, 7), (11, 7), (10, 13), (5, 13)], fill=hexc('#7a5a30'), outline=dk)
        for (x, y) in [(5, 5), (7, 4), (9, 5), (6, 6), (8, 6)]: d.point((x, y), fill=hexc('#f0d060'))
    elif name == 'growth':  # 芽
        d.line((7, 13, 7, 7), fill=hexc('#3a7a2a')); d.polygon([(7, 8), (3, 5), (6, 4)], fill=col); d.polygon([(8, 7), (12, 4), (9, 3)], fill=col)
    elif name == 'care':    # 十字とハート
        d.rectangle((6, 3, 9, 12), fill=wh); d.rectangle((3, 6, 12, 9), fill=wh); d.rectangle((6, 6, 9, 9), fill=col)

def station_textures():
    base = Image.new('RGBA', (16, 16), hexc('#1c2230'))
    d = ImageDraw.Draw(base)
    d.rectangle((0, 0, 15, 15), outline=hexc('#0c1018'))
    d.rectangle((1, 1, 14, 14), outline=hexc('#c8a040'))
    for i in range(0, 16, 4): d.point((i, 7), fill=hexc('#2c3446'))
    png('block/train_base.png', base)
    for k, name in enumerate(KINDS):
        for lit in (False, True):
            im = Image.new('RGBA', (16, 16), hexc('#202838') if not lit else hexc('#2a3450'))
            d = ImageDraw.Draw(im)
            d.rectangle((0, 0, 15, 15), outline=hexc('#c8a040') if not lit else hexc('#ffe070'))
            d.rectangle((1, 1, 14, 14), outline=hexc(KCOL[k]))
            icon(d, k, KCOL[k], lit)
            png('block/train_%s%s.png' % (name, '_on' if lit else ''), im)

def station_model(name, lit):
    tex = 'keiba:block/train_%s%s' % (name, '_on' if lit else '')
    full = {'uv': [0, 0, 16, 16], 'texture': '#icon'}
    metal = {'uv': [0, 0, 16, 16], 'texture': '#base'}
    pillar = box([4, 0, 4], [12, 9, 12], {f: metal for f in ('north', 'south', 'east', 'west', 'up', 'down')})
    foot = box([2, 0, 2], [14, 2, 14], {f: metal for f in ('north', 'south', 'east', 'west', 'up', 'down')})
    # 斜めの表示板(手前=north側へ傾ける)
    head = box([2, 9, 3], [14, 14, 13], {'north': full, 'south': metal, 'east': metal, 'west': metal, 'up': full, 'down': metal})
    head['rotation'] = {'angle': -22.5, 'axis': 'x', 'origin': [8, 9, 8]}
    return {'textures': {'icon': tex, 'base': 'keiba:block/train_base', 'particle': 'keiba:block/train_base'}, 'elements': [foot, pillar, head],
            'display': {'gui': {'rotation': [30, 225, 0], 'scale': [0.62, 0.62, 0.62]}, 'fixed': {'scale': [0.6, 0.6, 0.6]}}}

def facing_variants(prefix_state, model, extra=None):
    out = {}
    for f, y in (('north', 0), ('east', 90), ('south', 180), ('west', 270)):
        v = {'model': model}
        if y: v['y'] = y
        out[prefix_state(f)] = v
    return out

def main():
    telescope(); wild_spawn(); farrier_bench(); station_textures()
    # --- ブロックのモデル
    w(os.path.join(A, 'models/block/farrier_bench.json'), bench_model())
    w(os.path.join(A, 'models/block/wild_spawn.json'), wild_model())
    for k, name in enumerate(KINDS):
        for lit in (False, True):
            w(os.path.join(A, 'models/block/train_station_%s%s.json' % (name, '_on' if lit else '')), station_model(name, lit))
    # --- ブロックステート
    w(os.path.join(A, 'blockstates/farrier_bench.json'), {'variants': facing_variants(lambda f: 'facing=' + f, 'keiba:block/farrier_bench')})
    w(os.path.join(A, 'blockstates/wild_spawn.json'), {'variants': {'': {'model': 'keiba:block/wild_spawn'}}})
    vs = {}
    for k, name in enumerate(KINDS):
        for lit in (False, True):
            m = 'keiba:block/train_station_%s%s' % (name, '_on' if lit else '')
            vs.update(facing_variants(lambda f: 'facing=%s,kind=%d,lit=%s' % (f, k, 'true' if lit else 'false'), m))
    w(os.path.join(A, 'blockstates/train_station.json'), {'variants': vs})
    # --- アイテム(定義とモデル)
    for n, parent in (('farrier_bench', 'keiba:block/farrier_bench'), ('wild_spawn', 'keiba:block/wild_spawn'), ('train_station', 'keiba:block/train_station_desk')):
        w(os.path.join(A, 'items/%s.json' % n), {'model': {'type': 'minecraft:model', 'model': 'keiba:item/%s' % n}})
        w(os.path.join(A, 'models/item/%s.json' % n), {'parent': parent})
    w(os.path.join(A, 'items/telescope.json'), {'model': {'type': 'minecraft:model', 'model': 'keiba:item/telescope'}})
    w(os.path.join(A, 'models/item/telescope.json'), {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'keiba:item/telescope'}})
    # --- ルートテーブル(壊すと自分が落ちる)
    for n in ('farrier_bench', 'wild_spawn', 'train_station'):
        w(os.path.join(D, 'loot_table/blocks/%s.json' % n), {'type': 'minecraft:block', 'pools': [{'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': 'keiba:%s' % n}], 'conditions': [{'condition': 'minecraft:survives_explosion'}]}]})
    # --- レシピ: 馬鉄屋の作業台は、ふつうの作業台から作る
    w(os.path.join(D, 'recipe/farrier_bench.json'), {'type': 'minecraft:crafting_shaped', 'category': 'misc', 'pattern': ['III', 'ICI', 'P P'],
                                                      'key': {'I': 'minecraft:iron_ingot', 'C': 'minecraft:crafting_table', 'P': 'minecraft:oak_planks'},
                                                      'result': {'id': 'keiba:farrier_bench', 'count': 1}})
    # --- 言語
    ja = {'block.keiba.farrier_bench': '馬鉄屋の作業台', 'block.keiba.wild_spawn': '野生馬のスポーンブロック', 'block.keiba.train_station': 'ジョブ訓練場の台', 'item.keiba.telescope': '馬探屋の望遠鏡'}
    en = {'block.keiba.farrier_bench': "Farrier's Bench", 'block.keiba.wild_spawn': 'Wild Horse Spawn Block', 'block.keiba.train_station': 'Job Training Station', 'item.keiba.telescope': "Scout's Telescope"}
    for f, add in (('ja_jp', ja), ('en_us', en)):
        p = os.path.join(A, 'lang/%s.json' % f)
        d = json.load(open(p, encoding='utf-8'))
        d.update(add)
        open(p, 'w', encoding='utf-8').write(json.dumps(d, indent=1, ensure_ascii=False))
    print('ok')

if __name__ == '__main__':
    main()
