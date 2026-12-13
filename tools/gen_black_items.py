#!/usr/bin/env python3
"""闇市アイテムの絵・モデル・items定義・言語ファイルを、カタログ(JSON)から自動で作る。

使い方:
  java -cp <core classes> com.keiba.core.CatalogExport catalog.json
  python3 tools/gen_black_items.py catalog.json src/main/resources/assets/keiba

作るもの:
  textures/item/black/<id>.png   (32x32。種類ごとの形 × アイテムの色 × ランクの点)
  models/item/black/<id>.json
  items/special_item.json        (custom_model_data の文字列=アイテムID で絵を切り替える select)
  lang/ja_jp.json, en_us.json    (item.keiba.special_item / back_passport を追記)
カタログが変わったら(エサの倍率・アイテムの追加など)もう一度実行する。
"""
import json, os, sys, re
from PIL import Image, ImageDraw

S = 32

def rgb(c):
    return ((c >> 16) & 255, (c >> 8) & 255, c & 255)

def shade(c, f):
    return tuple(max(0, min(255, int(v * f))) for v in c)

def safe(i):
    return re.sub(r'[^a-z0-9_]', '_', i.lower())

def plate(d, base):
    # 角を落とした暗い台座(色は種類ではなくアイテムの色から)
    d.rounded_rectangle((1, 1, S - 2, S - 2), 5, fill=shade(base, 0.28), outline=shade(base, 0.7))
    d.rounded_rectangle((3, 3, S - 4, S - 4), 4, outline=shade(base, 0.45))

def bottle(d, c, label=None):
    d.rectangle((13, 5, 18, 9), fill=(150, 110, 70), outline=(60, 40, 20))        # 栓
    d.rectangle((14, 9, 17, 12), fill=(210, 230, 240), outline=(90, 110, 120))    # 首
    d.polygon([(14, 12), (17, 12), (24, 20), (24, 25), (21, 27), (10, 27), (7, 25), (7, 20)], fill=(205, 225, 235), outline=(90, 110, 120))
    d.polygon([(9, 20), (22, 20), (22, 25), (20, 26), (11, 26), (9, 25)], fill=c)  # 中身
    d.line((10, 20, 21, 20), fill=shade(c, 1.4))
    d.line((12, 14, 10, 19), fill=(255, 255, 255))                                 # つや

def hourglass(d, c, up):
    d.rectangle((8, 5, 23, 7), fill=(120, 85, 50)); d.rectangle((8, 24, 23, 26), fill=(120, 85, 50))
    d.polygon([(9, 8), (22, 8), (17, 16), (22, 23), (9, 23), (14, 16)], fill=(215, 235, 245), outline=(90, 110, 120))
    d.polygon([(11, 22), (20, 22), (16, 18)], fill=c)
    d.polygon([(11, 9), (20, 9), (16, 13)], fill=c)
    # 矢印(上=加齢、下=若返り)
    if up:
        d.polygon([(26, 11), (29, 15), (27, 15), (27, 20), (25, 20), (25, 15), (23, 15)], fill=(255, 220, 90))
    else:
        d.polygon([(26, 20), (29, 16), (27, 16), (27, 11), (25, 11), (25, 16), (23, 16)], fill=(120, 220, 255))

def apple(d, c):
    d.ellipse((6, 9, 25, 27), fill=c, outline=shade(c, 0.45))
    d.ellipse((9, 11, 15, 16), fill=shade(c, 1.45))
    d.line((16, 9, 17, 4), fill=(90, 60, 30), width=2)
    d.polygon([(17, 6), (23, 3), (22, 8)], fill=(90, 170, 80))

def shield(d, c):
    d.polygon([(16, 4), (26, 8), (26, 16), (16, 28), (6, 16), (6, 8)], fill=c, outline=shade(c, 0.4))
    d.polygon([(16, 7), (23, 10), (23, 15), (16, 24), (9, 15), (9, 10)], outline=shade(c, 1.5))
    d.line((16, 9, 16, 21), fill=shade(c, 1.5))

def passport(d, c):
    d.rectangle((7, 4, 25, 28), fill=(28, 28, 32), outline=(190, 150, 60))
    d.rectangle((9, 6, 23, 26), outline=(120, 95, 40))
    d.ellipse((12, 9, 20, 17), outline=(210, 170, 70))                              # 紋章
    d.line((16, 9, 16, 17), fill=(210, 170, 70)); d.line((12, 13, 20, 13), fill=(210, 170, 70))
    d.polygon([(11, 20), (13, 18), (15, 20), (17, 18), (19, 20), (21, 20), (16, 25)], fill=(170, 40, 40))  # 角のような飾り

def symbol(d, kind, it):
    k = it.get('id', '')
    if kind == 'SEX':
        if 'filly' in k:   # ♀
            d.ellipse((20, 4, 27, 11), outline=(255, 170, 200), width=1); d.line((23, 11, 23, 17), fill=(255, 170, 200)); d.line((20, 14, 26, 14), fill=(255, 170, 200))
        elif 'colt' in k:  # ♂
            d.ellipse((20, 6, 25, 11), outline=(140, 190, 255)); d.line((24, 7, 28, 3), fill=(140, 190, 255)); d.line((25, 3, 28, 3), fill=(140, 190, 255)); d.line((28, 3, 28, 6), fill=(140, 190, 255))
        else:              # セン馬(斜線)
            d.line((20, 4, 28, 12), fill=(220, 220, 220))
    if kind == 'SABOTAGE':
        d.line((22, 4, 28, 10), fill=(255, 90, 140)); d.line((28, 4, 22, 10), fill=(255, 90, 140))
    if kind == 'BREED':
        d.polygon([(25, 4), (28, 7), (25, 11), (22, 7)], fill=(255, 120, 160))
    if kind == 'BOOST':
        d.polygon([(25, 3), (28, 8), (26, 8), (26, 12), (24, 12), (24, 8), (22, 8)], fill=(255, 235, 120))
    if kind == 'COAT':
        d.ellipse((21, 4, 28, 11), fill=rgb(it['color']), outline=(255, 255, 255))

def pips(d, rank):
    for i in range(rank):
        x = 16 - (rank * 4) // 2 + i * 4 + 1
        d.rectangle((x, 29, x + 1, 30), fill=(255, 215, 90))

def draw(it):
    c = rgb(it['color'])
    im = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    plate(d, c)
    k = it['kind']
    if k == 'FEED': apple(d, c)
    elif k == 'AGE': hourglass(d, c, 'up' in it['id'])
    elif k == 'WARD': shield(d, c)
    elif k == 'PASSPORT': passport(d, c)
    else: bottle(d, c)
    symbol(d, k, it)
    if k != 'PASSPORT': pips(d, it['rank'])
    return im

def main():
    cat = json.load(open(sys.argv[1], encoding='utf-8'))['items']
    # 管理画面で追加したアイテム用の、種類ごとの共通の絵(IDは kind:<種類>)
    for kind, col in (('COAT', 0xB388FF), ('SEX', 0x42A5F5), ('AGE', 0x80DEEA), ('BREED', 0xF48FB1), ('BOOST', 0xFFA726), ('TUNE', 0x4DD0E1), ('SABOTAGE', 0x7B1FA2), ('WARD', 0xFFD54F), ('FEED', 0xFFC107)):
        cat.append({'id': 'kind:' + kind, 'kind': kind, 'color': col, 'rank': 1, 'glyph': '?'})
    root = sys.argv[2]
    for sub in ('textures/item/black', 'models/item/black', 'items', 'lang'):
        os.makedirs(os.path.join(root, sub), exist_ok=True)
    cases = []
    for it in cat:
        n = safe(it['id'])
        draw(it).save(os.path.join(root, 'textures/item/black', n + '.png'))
        json.dump({'parent': 'minecraft:item/generated', 'textures': {'layer0': 'keiba:item/black/' + n}},
                  open(os.path.join(root, 'models/item/black', n + '.json'), 'w'))
        cases.append({'when': it['id'], 'model': {'type': 'minecraft:model', 'model': 'keiba:item/black/' + n}})
    sel = lambda cs, fb: {'model': {'type': 'minecraft:select', 'property': 'minecraft:custom_model_data', 'index': 0, 'cases': cs,
                                    'fallback': {'type': 'minecraft:model', 'model': 'keiba:item/black/' + fb}}}
    other = [c for c in cases if c['when'] != 'passport']
    json.dump(sel(other, 'tune_mood'), open(os.path.join(root, 'items/special_item.json'), 'w'), indent=1)
    json.dump({'model': {'type': 'minecraft:model', 'model': 'keiba:item/black/passport'}}, open(os.path.join(root, 'items/black_passport.json'), 'w'), indent=1)
    for lang, names in (('ja_jp', ('特殊アイテム', '裏パスポート')), ('en_us', ('Special Item', 'Back Passport'))):
        p = os.path.join(root, 'lang', lang + '.json')
        d = json.load(open(p, encoding='utf-8')) if os.path.exists(p) else {}
        d['item.keiba.special_item'] = names[0]; d['item.keiba.black_passport'] = names[1]
        json.dump(d, open(p, 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
    print('items', len(cat))

main()
