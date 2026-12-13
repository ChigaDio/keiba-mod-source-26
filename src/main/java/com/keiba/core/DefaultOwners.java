package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.*;

/**
 * レベルデザイン済みのコンピューター馬主・生産牧場の初期データ。
 * 強さの階段(名門→実力派→中堅→新興・個人)と、好み・性格(手放さない/すぐ売る/強気/慎重)が散らばるように作ってある。
 * 初回起動で自動投入され、管理画面の「標準の馬主・牧場を追加」でも(名前が無いものだけ)追加できる。
 */
public final class DefaultOwners {
    private DefaultOwners() {}

    private static CpuOwner o(String name, String crown, int eye, int judge, int breed, int trade, int wealth, int lv,
                              int attach, int seller, int activity, int risk, String note) {
        CpuOwner c = new CpuOwner();
        c.name = name; c.crown = crown; c.eye = eye; c.judge = judge; c.breed = breed; c.trade = trade; c.wealth = wealth; c.ranchLevel = lv;
        c.attachment = attach; c.seller = seller; c.activity = activity; c.risk = risk; c.note = note;
        return c;
    }

    /** コンピューター馬主(普通の馬主)。 */
    public static List<CpuOwner> owners() {
        List<CpuOwner> l = new ArrayList<>();
        CpuOwner a = o("名門・黄金牧場", "ゴールド", 88, 82, 88, 70, 92, 5, 75, 20, 60, 55, "名門。強い馬ほど手放さず、良い種牡馬を高くても買う。");
        a.favStyles.add(Style.SASHI); a.favSurface = Surface.TURF; a.favDistance = DistanceType.MIDDLE; a.favLines.add("ハート系"); l.add(a);
        CpuOwner b = o("老舗・白樺ステーブル", "シラカバ", 80, 85, 82, 60, 78, 5, 80, 15, 45, 35, "老舗。判断が堅く、長距離の晩成馬を好む。滅多に売らない。");
        b.favStyles.add(Style.SENKO); b.favSurface = Surface.TURF; b.favDistance = DistanceType.LONG; b.favGrowth = Growth.LATE; b.favLines.add("ホライズン系"); l.add(b);
        CpuOwner c = o("実業家の青嵐", "セイラン", 72, 70, 68, 75, 85, 4, 40, 50, 75, 70, "資金力で攻める実力派。短距離・ダートの逃げ馬が好き。");
        c.favStyles.add(Style.NIGE); c.favSurface = Surface.DIRT; c.favDistance = DistanceType.SPRINT; c.favLines.add("ロード系"); l.add(c);
        CpuOwner d = o("研究家の血統屋", "ケンキュウ", 78, 72, 90, 55, 55, 3, 60, 35, 40, 30, "配合の知識は一流だが資金は普通。血統を見て配合する。");
        d.favGrowth = Growth.LATE; d.favLines.add("ダンサー系"); l.add(d);
        CpuOwner e = o("マイルの目利き", "マイラー", 82, 65, 60, 80, 52, 3, 45, 45, 65, 55, "目は確か。マイルの差し馬に目がない。値切りも上手。");
        e.favStyles.add(Style.SASHI); e.favDistance = DistanceType.MILE; e.favSurface = Surface.TURF; l.add(e);
        CpuOwner f = o("堅実な中堅オーナー", "サクラ", 55, 55, 52, 55, 50, 3, 50, 45, 55, 40, "平均的な馬主。標準の目安になる。");
        f.favGrowth = Growth.LATE; l.add(f);
        CpuOwner g = o("地方の名士", "ミナト", 52, 60, 45, 60, 58, 3, 55, 40, 65, 45, "地方競馬が地盤。ダートのマイルが好き。");
        g.favSurface = Surface.DIRT; g.favDistance = DistanceType.MILE; l.add(g);
        l.add(o("義理堅い老馬主", "ワカバ", 48, 58, 40, 40, 45, 2, 90, 10, 30, 20, "愛着が強く、ほとんど手放さない。セールにも出てこない。"));
        l.add(o("新興の成金馬主", "ニューリッチ", 35, 40, 38, 45, 82, 4, 30, 60, 92, 92, "お金はあるが目が利かない。高値で買い、気前よく入札する。"));
        l.add(o("勝負師の相場師", "ダイス", 40, 35, 35, 65, 60, 3, 25, 75, 85, 95, "冒険心が強く、高い種付け料も払うが、すぐ売る。"));
        l.add(o("道楽の素人馬主", "ミドリ", 14, 15, 18, 20, 32, 2, 40, 85, 70, 70, "能力を見誤る。掘り出し物を安く手放すことがある。"));
        l.add(o("駆け出し個人馬主", "ヒヨコ", 28, 30, 25, 30, 25, 1, 35, 70, 60, 50, "資金も経験も少ない。安い馬を買って育てる。"));
        return l;
    }

    private static CpuOwner farm(String name, String crown, int eye, int judge, int breed, int trade, int wealth, int lv,
                                 int attach, int seller, int activity, int risk, int greed, int friend, String note) {
        CpuOwner c = o(name, crown, eye, judge, breed, trade, wealth, lv, attach, seller, activity, risk, note);
        c.farm = new FarmProfile(); c.farm.greed = greed; c.farm.friendliness = friend;
        return c;
    }

    /** 生産牧場(コンピューター生産施設)。 */
    public static List<CpuOwner> farms() {
        List<CpuOwner> l = new ArrayList<>();
        CpuOwner a = farm("北斗ファーム", "ホクト", 85, 80, 90, 75, 88, 5, 70, 35, 70, 50, 70, 40, "名門の大手生産牧場。良血の幼駒をたくさん出す。");
        a.favStyles.add(Style.SENKO); a.favSurface = Surface.TURF; a.favDistance = DistanceType.MIDDLE; a.farm.minStallions = 8; a.farm.minMares = 30; l.add(a);
        CpuOwner b = farm("銀河ブリーディング", "ギンガ", 90, 78, 95, 70, 70, 4, 65, 30, 55, 40, 85, 30, "少数精鋭。血統を最優先で配合し、高く売る。仲良くなりにくい。");
        b.favLines.add("ダンサー系"); b.farm.capTotal = 40; b.farm.minStallions = 4; b.farm.minMares = 14; l.add(b);
        CpuOwner c = farm("サンライズ量産牧場", "サンライズ", 55, 60, 58, 60, 80, 4, 30, 85, 80, 60, 40, 60, "数で勝負。毎週のようにセールへ出す。質は平均的。");
        c.farm.capTotal = 100; c.farm.minStallions = 6; c.farm.minMares = 40; c.farm.marketPct = 25; l.add(c);
        CpuOwner d = farm("ひだまり牧場", "ヒダマリ", 55, 50, 55, 50, 55, 3, 50, 55, 55, 40, 40, 80, "人の良い牧場。仲良くなると種付け料を負けてくれる。");
        d.favGrowth = Growth.LATE; d.favSurface = Surface.DIRT; l.add(d);
        CpuOwner e = farm("湾岸ダート牧場", "ワンガン", 60, 62, 58, 62, 62, 3, 40, 60, 65, 55, 55, 55, "ダートの短距離・マイル向きを作る。");
        e.favSurface = Surface.DIRT; e.favDistance = DistanceType.SPRINT; e.favStyles.add(Style.NIGE); l.add(e);
        CpuOwner f = farm("長距離の里", "ロンゲスト", 62, 66, 64, 55, 58, 3, 60, 45, 50, 35, 50, 65, "スタミナ型・晩成の長距離馬を作る。");
        f.favDistance = DistanceType.LONG; f.favGrowth = Growth.LATE; f.favSurface = Surface.TURF; l.add(f);
        l.add(farm("町の小さな牧場", "マチ", 38, 40, 36, 40, 38, 2, 45, 70, 50, 45, 45, 75, "小さな牧場。素朴で、値引きにも応じてくれる。"));
        l.add(farm("駆け出し生産者の牧場", "カケダシ", 22, 25, 20, 30, 30, 2, 30, 80, 70, 75, 55, 60, "経験が浅く、血統を見誤る。時々掘り出し物が出る。"));
        return l;
    }

    /** 名前が無いものだけ追加する。追加した数を返す。 */
    public static int seed(CpuOwners cpus, boolean owners, boolean farms, long now) {
        Set<String> have = new HashSet<>();
        for (CpuOwner x : cpus.list()) have.add(x.name);
        for (CpuOwner x : cpus.farmList()) have.add(x.name);
        int n = 0;
        List<CpuOwner> all = new ArrayList<>();
        if (owners) all.addAll(owners());
        if (farms) all.addAll(farms());
        for (CpuOwner x : all) {
            if (have.contains(x.name)) continue;
            cpus.save(x, true, now); n++;
        }
        return n;
    }
}
