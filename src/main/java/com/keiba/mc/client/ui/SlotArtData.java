package com.keiba.mc.client.ui;

/**
 * スロットの絵(リールの絵柄 14x14 ×7・走る馬 26x16 ×2コマ)のデータ。**このファイルは tools/slot_art/slot_art.py が作る**(手で直さない)。
 * 差し替えるときは: python3 tools/slot_art/slot_art.py export → images/ の PNG を描き直す → import。
 * 文字 1 つ = 1ドット。 "." は何もなし。色は color(char)。並びは Slot.SYM と同じ(赤7・馬・BAR・ベル・スイカ・チェリー・リプレイ)。
 */
final class SlotArtData {
    private SlotArtData() {}

    static int color(char c) {
        switch (c) {
            case 'k': return 0xFF1A1410;
            case 'r': return 0xFFD8322B;
            case 't': return 0xFFFF7A6A;
            case 'R': return 0xFF8E1B1B;
            case 'N': return 0xFF4A2A10;
            case 'n': return 0xFF9A5A28;
            case 'w': return 0xFFFFFFFF;
            case 'h': return 0xFFC98A52;
            case 'Y': return 0xFFC9962A;
            case 'y': return 0xFFFFD34D;
            case 'g': return 0xFF3FAE4F;
            case 'G': return 0xFF1F6B2F;
            case 'b': return 0xFF3A78D8;
            case 'c': return 0xFF8FC4FF;
            default: return 0;
        }
    }

    static final String[][] ICON = {
        { // SEVEN
            "..............",
            ".kkkkkkkkkkkk.",
            ".krrrrrrrrrrk.",
            ".krttttttrrRk.",
            ".kkkkkkkrrrRk.",
            "......krrrRk..",
            ".....krrrRk...",
            ".....krtrRk...",
            "....krrrRk....",
            "....krtrRk....",
            "...krrrRk.....",
            "...krrrRk.....",
            "...kkkkkk.....",
            "..............",
        },
        { // HORSE
            "....NN........",
            "...NnnN.......",
            "..NNnnnN......",
            "..NNnnnnN.....",
            ".NNNnnnnnN....",
            ".NNNnkwnnnN...",
            ".NNNnnnnnnnN..",
            ".NNNnnnnnnnnN.",
            "NNNNnnnnnnnhhN",
            "NNNNnnnnnnhhhN",
            "NNNNnnnnnnhkhN",
            "NNNNnnnnnnnhhN",
            ".NNNnnnnnnnNN.",
            ".NNNNnnnnNN...",
        },
        { // BAR
            "..............",
            "..............",
            "kkkkkkkkkkkkkk",
            "kYyyyyyyyyyyyk",
            "kYkkyyykyykkyY",
            "kYkykykykykykY",
            "kYkkyykkkykkyY",
            "kYkykykykykykY",
            "kYkkyykykykykY",
            "kYyyyyyyyyyyyk",
            "kkkkkkkkkkkkkk",
            "..............",
            "..............",
            "..............",
        },
        { // BELL
            "......yy......",
            ".....yYYy.....",
            "....yyyyyy....",
            "...yywwyyyY...",
            "...ywyyyyyY...",
            "..yywyyyyyyY..",
            "..yyyyyyyyyY..",
            "..yyyyyyyyyY..",
            ".yyyyyyyyyyYY.",
            ".yyyyyyyyyyYY.",
            ".YYYYYYYYYYYY.",
            "....kYYYYk....",
            ".....kyyk.....",
            "......kk......",
        },
        { // MELON
            "..............",
            "..............",
            "..............",
            ".rrrrrrrrrrrr.",
            ".rrkrrrrkrrrr.",
            "..rrrrrrrrrr..",
            "..rrrkrrrkrr..",
            "...rrrrrrrr...",
            "..wwwwwwwwww..",
            "...gggggggg...",
            "....GGGGGG....",
            "..............",
            "..............",
            "..............",
        },
        { // CHERRY
            "..........GG..",
            ".........GgG..",
            "........GgG...",
            ".......GgG....",
            "......GgG.....",
            ".....GgG.G....",
            "..rrrG..GrrR..",
            ".rrrrrR.rrrrR.",
            ".rtwrrR.rtwrR.",
            ".rrrrrR.rrrrR.",
            "..rrrR...rrR..",
            "..............",
            "..............",
            "..............",
        },
        { // REPLAY
            "..............",
            "...bbbbbbbb...",
            "..bbcccccbbb..",
            ".bbc......bbb.",
            ".bc.......bbbb",
            ".bc......bbbbb",
            ".bc.......bbb.",
            ".bc........b..",
            ".bbc..........",
            "..bbc.....c...",
            "...bbbbbbbb...",
            "..............",
            "..............",
            "..............",
        },
    };

    static final String[][] HORSE_RUN = {
        { // RUN0
            "..........................",
            ".................NN.......",
            "................NnnN......",
            "...............NnnnnN.....",
            "..............NnnnnkwN....",
            "......NNNNNNNNnnnnnnhN....",
            "....NNnnnnnnnnnnnnnhhN....",
            "...NnnnnnnnnnnnnnnnnNN....",
            "..NNnnnnnnnnnnnnnnnnN.....",
            "..NnnnnnnnnnnnnNNNNN......",
            "..NnNN.NnnNN.NnN..........",
            ".NnN...NnN...NnN..NN......",
            ".NN...NnN....NnN.NnN......",
            "NN...NnN......NNNNnN......",
            "N....NN..........NN.......",
            "..........................",
        },
        { // RUN1
            "..........................",
            ".................NN.......",
            "................NnnN......",
            "...............NnnnnN.....",
            "..............NnnnnkwN....",
            "......NNNNNNNNnnnnnnhN....",
            "....NNnnnnnnnnnnnnnhhN....",
            "...NnnnnnnnnnnnnnnnnNN....",
            "..NNnnnnnnnnnnnnnnnnN.....",
            "..NnnnnnnnnnnnnnNNNNN.....",
            "..NnnNnnnnnnnnnNnN........",
            "...NN.NnnNN..NnnN.........",
            "....N..NnnN.NnnN..........",
            ".......NnN...NN.NN........",
            "........NN.....NnN........",
            "..........................",
        },
    };

}
