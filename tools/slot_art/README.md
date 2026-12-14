# スロットの絵の差し替えツール

スロットの絵(リールの絵柄・ステージを走る馬)を、PNG で描き直してゲームに入れ替えるためのツールです。
絵は、ゲームのコードの中に「文字のドット絵」として入っています(`SlotArtData.java`)。
このツールが、PNG ⇄ コードの文字 を行き来させます。

## 絵の大きさ(ぴったりこの大きさ。背景は透明)

| ファイル(`tools/slot_art/images/`) | 大きさ | 使われ方 |
|---|---|---|
| `symbol_0_seven.png` 赤7 | 14 x 14 | リールの絵柄(画面では 3倍) |
| `symbol_1_horse.png` 馬 | 14 x 14 | 同上 |
| `symbol_2_bar.png` BAR | 14 x 14 | 同上 |
| `symbol_3_bell.png` ベル | 14 x 14 | 同上 |
| `symbol_4_melon.png` スイカ | 14 x 14 | 同上 |
| `symbol_5_cherry.png` チェリー | 14 x 14 | 同上 |
| `symbol_6_replay.png` リプレイ | 14 x 14 | 同上 |
| `run_0.png`, `run_1.png` 走る馬 | 26 x 16 | ステージで交互に出す2コマ(右向き) |

- 色は自由です。アルファが 128 未満のドットは「何もなし」になります。
- 色は文字のコードにして入れるので、全部の絵あわせて **最大 66 色** までです(`check` で数を確かめられます)。

## 手順(リポジトリのルートで。Pillow が必要)

1. `python3 tools/slot_art/slot_art.py export` … いまの絵を `images/` に PNG で取り出す(下書きにする)
2. `images/` の PNG を、**同じ名前・同じ大きさ**で描き直す・入れ替える
3. `python3 tools/slot_art/slot_art.py check` … 大きさと色の数を確かめる
4. `python3 tools/slot_art/slot_art.py sheet` … 全部を並べた確認用の画像(`images/_sheet.png`)を作って見る
5. `python3 tools/slot_art/slot_art.py import` … `SlotArtData.java` を作り直す
6. ゲームを作り直して(ビルドして)反映する

`SlotArtData.java` は自動で作られるファイルなので、手で直さないでください(直すときは PNG のほうを直します)。
前と同じ色は同じ文字のままになるので、差分は変えたところだけになります。

## ほかの絵について

リールのドット絵いがい(ルーレットの盤・トランプ・スロット台のブロックの見た目)は別の仕組みです。
- スロット台(ブロック)の見た目: `python3 tools/gen_assets11.py` が `assets/keiba/textures/block/slot_*.png` と、モデルを作ります。
- ルーレットの盤: `CasinoScreen.java` のコードで描いています(画像ファイルはありません)。
