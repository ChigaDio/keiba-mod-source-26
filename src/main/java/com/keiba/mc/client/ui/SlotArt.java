package com.keiba.mc.client.ui;

/**
 * スロットの絵柄(ドット絵)の入り口。絵のデータそのものは SlotArtData(tools/slot_art/slot_art.py が作る)に入っていて、ここは参照するだけ。
 * 絵柄は 14x14、ステージの走る馬は 26x16(2コマ)。色は1文字のコード。
 * 並びは Slot.SYM と同じ: 赤7・馬・BAR・ベル・スイカ・チェリー・リプレイ。
 * 絵を差し替えるには tools/slot_art/README.md を見てください(PNG を入れ替えて、ツールでコードにする)。
 */
final class SlotArt {
    private SlotArt() {}

    static int color(char c) {
        return SlotArtData.color(c);
    }

    static final String[][] ICON = SlotArtData.ICON;
    static final String[][] HORSE_RUN = SlotArtData.HORSE_RUN;
}
