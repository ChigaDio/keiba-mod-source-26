package com.keiba.core;

import java.util.*;

/**
 * 世界イベント(地下の侵略・賞金大感謝祭・種付け強化週間・餌とアイテムの大特価)が始まるときなどのニュースの文。
 * 「書き出し × 本文 × 結び」の組み合わせで、イベント1種類につき 12×10×8=960 通り(4種類で3840通り)の開始ニュースを作る。
 * 終了のニュースは 8×6=48通り/種類、予約の知らせは 6×4=24 通り。同じ番号(seed)なら同じ文になる。
 */
public final class WorldNews {
    private WorldNews() {}

    /** 書き出し(どのイベントでも使える)。 */
    private static final String[] OPEN = {
            "【速報】", "【臨時ニュース】", "【号外】", "【緊急告知】", "【お知らせ】", "【ただいま開幕】",
            "【競馬場より中継】", "【注目】", "【ビッグニュース】", "【新聞速報】", "【場内放送】", "【たったいま入った情報】"
    };
    /** 結び(どのイベントでも使える)。 */
    private static final String[] CLOSE = {
            "見逃すな!", "この機会は、そう何度もない。", "急げば、まだ間に合う。", "競馬場は、いつにない熱気に包まれている。",
            "終了時刻は、タブレットのバナーで確かめられる。", "気になる人は、いますぐ厩舎へ。", "場内は大騒ぎだ。", "さあ、波乱の幕開けだ。"
    };

    private static final Map<WorldEvents.Kind, String[]> BODY = new EnumMap<>(WorldEvents.Kind.class);
    private static final Map<WorldEvents.Kind, String[]> END = new EnumMap<>(WorldEvents.Kind.class);
    private static final String[] END_OPEN = { "【終了】", "【閉幕】", "【お知らせ】", "【速報】", "【ひと段落】", "【場内放送】", "【イベント終了】", "【ご報告】" };
    private static final String[] WARN_OPEN = { "【予告】", "【まもなく】", "【お知らせ】", "【開催決定】", "【準備中】", "【ご案内】" };
    private static final String[] WARN_CLOSE = { "準備はいいか。", "いまのうちに馬を整えておこう。", "詳しくはタブレットのバナーで。", "備えあれば憂いなし。" };

    static {
        BODY.put(WorldEvents.Kind.INVASION, new String[] {
                "地下の悪魔たちが地上に這い出した! 出走レースに、1〜3頭の「地下の馬」が紛れ込んでいる。",
                "地の底から、あの馬たちが戻ってきた。自動レース以外の地上のレースが、侵略を受けている。",
                "地下の闇競馬の怪物たちが、地上のターフを狙っている。勝てば賞金は桁違いだ。",
                "「地下の悪魔」が地上に侵攻。出走馬たちは震えている。ただし賞金は破格の倍率だ。",
                "地上のレース場に、見たことのない影が現れた。地下のダミー馬による侵略イベントが始まった。",
                "闇の世界の覇者たちが、地上のレースに殴り込み。撃退すれば、賞金は大きく跳ね上がる。",
                "悪魔の馬が地上に襲来。馬券は買えないが、迎え撃つ馬主には破格の賞金が待っている。",
                "地下から来た侵略者に、場内がどよめいている。出走登録が多いときは、侵略者が抽選で優先される。",
                "ターフの下から、悪魔たちが這い上がってきた。地上の名馬よ、いまこそ誇りを見せるとき。",
                "地下競馬の影が、地上の空を覆う。侵略者を退けた馬には、倍々の賞金が約束されている。"
        });
        BODY.put(WorldEvents.Kind.PRIZE_FEST, new String[] {
                "賞金大感謝祭が開幕。地上のレースの賞金が、期間中ずっと大幅アップする。",
                "競馬場が太っ腹に。いまから期間中、賞金に大きな倍率がかかる。",
                "「勝てば天国」。賞金が通常の何倍にもなる大感謝祭が、今日から始まった。",
                "運営からの大盤振る舞い。出走するなら、いまがチャンスだ。",
                "賞金アップのお祭りが始まった。参加賞にも倍率が乗るという。",
                "全レースの賞金を引き上げる特別期間に突入。厩舎は連日大忙しだ。",
                "賞金の山が積み上がる大感謝祭。馬主たちの目の色が変わった。",
                "期間限定の賞金倍増フェスティバル。出走登録が殺到している。",
                "賞金が跳ね上がる特別な時間が始まった。調子のいい馬は、迷わず出走させよう。",
                "いつもより豪華な賞金で開催。レース場に歓声が戻ってきた。"
        });
        BODY.put(WorldEvents.Kind.BREEDING_BOOM, new String[] {
                "種付け強化週間が始まった。期間中の配合は、受胎しやすく、仔の能力も上がりやすい。",
                "牧場に春が来た。いまの配合は、仔の能力の伸びに追い風がふいている。",
                "配合のチャンスが到来。受胎率と配合の運が、期間中ぐっと上がる。",
                "「いい仔が生まれる」と評判の特別期間。名馬の血統を残すなら、いまだ。",
                "種牡馬たちの調子は絶好調。期間限定で、配合のボーナスが効いている。",
                "生産牧場が大にぎわい。期間中の種付けは、仔の素質が伸びやすい。",
                "血統ファン待望の強化期間が開幕。配合の運に、上乗せがつく。",
                "牝馬たちも万全の様子。いまの配合は、受胎の確率が高まっている。",
                "期間限定の種付けボーナス。次世代のスターを狙う馬主が、牧場に集まっている。",
                "「仔の能力がいつもより高い」。そんな噂がたつ強化期間が、いま始まった。"
        });
        BODY.put(WorldEvents.Kind.FEED_SALE, new String[] {
                "餌とアイテムの大特価セールが始まった。ショップ・闇市の品が、期間中は割引になる。",
                "厩舎の財布に優しい特別期間。餌の値段が大きく下がっている。",
                "闇市もショップも、一斉に値下げ。期間中だけの大放出だ。",
                "「買うなら今」。餌とアイテムが、期間限定の特別価格で並んでいる。",
                "商人たちが在庫一掃セールを開始。強い餌も、いまなら手が届く。",
                "餌屋に長い行列ができている。期間中は、まとめ買いがお得だ。",
                "全品割引の特別期間。馬を育てるなら、いまが仕込みどき。",
                "期間限定の大特価。厩舎の倉庫を満たすなら、このタイミングで。",
                "ショップの棚が一斉に値札を書き換えた。餌・アイテムが大幅値下げだ。",
                "「財布のひもをゆるめよう」。値引きの大セールが、競馬場の街を沸かせている。"
        });
        END.put(WorldEvents.Kind.INVASION, new String[] {
                "地下の悪魔たちは、闇の底へ帰っていった。",
                "侵略は終わった。ターフに、静けさが戻る。",
                "悪魔たちは撤退。地上のレースは、いつもの顔ぶれに戻った。",
                "侵略者の姿は消えた。賞金の倍率も元に戻っている。",
                "地の底への扉が閉じた。次の侵略は、いつか。",
                "地上は守られた。名勝負の余韻が、まだ場内に残っている。"
        });
        END.put(WorldEvents.Kind.PRIZE_FEST, new String[] {
                "賞金大感謝祭が閉幕。賞金は、通常の額に戻った。",
                "お祭りの時間は終わり。また次の開催を待とう。",
                "賞金アップの期間が終了した。ご参加ありがとうございました。",
                "感謝祭は幕を閉じた。懐は潤っただろうか。",
                "賞金の特別倍率は終了。ふだんの賞金に戻る。",
                "祭りのあとの静けさ。厩舎は次のレースへ向かう。"
        });
        END.put(WorldEvents.Kind.BREEDING_BOOM, new String[] {
                "種付け強化週間が終了。配合のボーナスは元に戻った。",
                "強化期間が終わり、牧場は落ち着きを取り戻した。",
                "配合の追い風は止んだ。次の期間を待とう。",
                "期間中に生まれた縁は、きっと名馬を育てる。強化週間は終了。",
                "種付けボーナスの期間が終わった。生まれてくる仔に期待したい。",
                "牧場の特別な一週間が、静かに幕を閉じた。"
        });
        END.put(WorldEvents.Kind.FEED_SALE, new String[] {
                "大特価セールが終了。餌とアイテムの値段は元に戻った。",
                "値引きの期間が終わった。買い逃した人は、次の機会に。",
                "セール終了。商人たちは、新しい仕入れに戻っていく。",
                "特別価格は終わり。通常の値札が並んでいる。",
                "在庫一掃セールは閉幕。倉庫の中身は足りているだろうか。",
                "大特価の期間が終了した。次のセールの噂は、まだない。"
        });
    }

    private static <T> T at(T[] a, long seed, int salt) {
        long h = seed * 0x9E3779B97F4A7C15L + salt * 0xBF58476D1CE4E5B9L;
        h ^= (h >>> 31); h *= 0x94D049BB133111EBL; h ^= (h >>> 29);
        return a[(int) Math.floorMod(h, (long) a.length)];
    }

    /** 開始のニュース。seed(イベントの通し番号など)で文が決まる。 */
    public static String start(WorldEvents.Kind k, long seed) {
        String[] body = BODY.get(k);
        return at(OPEN, seed, 1) + k.icon + " " + k.label + ": " + at(body, seed, 2) + at(CLOSE, seed, 3);
    }

    /** 開始のニュースの総数(イベント1種類あたり)。 */
    public static int startVariants(WorldEvents.Kind k) { return OPEN.length * BODY.get(k).length * CLOSE.length; }

    /** 全種類の開始ニュースの総数。 */
    public static int startVariantsTotal() { int s = 0; for (WorldEvents.Kind k : WorldEvents.Kind.values()) s += startVariants(k); return s; }

    /** n番目の開始ニュース(0〜startVariants-1)。テスト・管理画面のプレビュー用。 */
    public static String startAt(WorldEvents.Kind k, int n) {
        String[] body = BODY.get(k);
        int c = CLOSE.length, b = body.length;
        int ci = n % c, bi = (n / c) % b, oi = (n / (c * b)) % OPEN.length;
        return OPEN[oi] + k.icon + " " + k.label + ": " + body[bi] + CLOSE[ci];
    }

    public static String end(WorldEvents.Kind k, long seed) {
        return at(END_OPEN, seed, 4) + k.icon + " " + k.label + ": " + at(END.get(k), seed, 5);
    }

    public static String warn(WorldEvents.Kind k, String when, long seed) {
        return at(WARN_OPEN, seed, 6) + k.icon + " " + k.label + "を" + when + "に開催します。" + at(WARN_CLOSE, seed, 7);
    }
}
