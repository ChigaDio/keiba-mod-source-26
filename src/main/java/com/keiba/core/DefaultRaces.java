package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.RaceDef.VenueType;

import java.util.ArrayList;
import java.util.List;

/**
 * 初期レース・三冠・異名のセット(すべてオリジナル名。実在のレース名は使わない。管理画面で自由に変更可能)。
 * 競馬場のタイプで、走るレースの格が決まる:
 * 中央(東京など)=G1だけ。地方(大井など)=G2・G3・ローカル(この3つだけが、競馬場で走る通常の開催順に入る)。
 * 海外=海外G1。「結果だけ自動処理」のレース(自動レース)は新馬戦・未勝利戦・マイナーローカル。
 */
public final class DefaultRaces {
    private DefaultRaces() {}

    private static RaceDef r(String id, String name, Grade g, VenueType vt, Surface s, int dist, AgeRule age, long prize) {
        RaceDef d = new RaceDef();
        d.id = id; d.name = name; d.grade = g; d.venueType = (vt == VenueType.CENTRAL && g != Grade.G1) ? VenueType.LOCAL : vt; /* 中央(東京など)はG1だけ。G2・G3・ローカルは地方 */ d.surface = s; d.distance = dist; d.ageRule = age; d.prize = Money.racePrize(g, prize);
        d.setsSenior = age == AgeRule.FOUR_UP;
        return d;
    }

    public static List<RaceDef> all() {
        List<RaceDef> l = new ArrayList<>();
        // ---- 中央 ----
        RaceDef shunko = r("shunko_sho", "春光賞", Grade.G1, VenueType.CENTRAL, Surface.TURF, 2000, AgeRule.THREE_ONLY, 40000);
        shunko.gloryTitle = "春光の覇者"; shunko.description = "3歳クラシック第1戦。"; l.add(shunko);
        RaceDef derby = r("eikan_derby", "暁星大賞", Grade.G1, VenueType.CENTRAL, Surface.TURF, 2400, AgeRule.THREE_ONLY, 60000);
        derby.gloryTitle = "暁星の王"; derby.onceInLifetime = true; derby.description = "3歳馬の頂点を決める一戦。馬生で一度きり。"; l.add(derby);
        RaceDef kiku = r("kiku_utage", "錦秋の宴", Grade.G1, VenueType.CENTRAL, Surface.TURF, 3000, AgeRule.THREE_ONLY, 40000);
        kiku.gloryTitle = "錦秋の覇者"; kiku.description = "3歳クラシック最終戦。長距離で真の強さが問われる。"; l.add(kiku);
        RaceDef tenku = r("tenku_sho", "蒼穹賞", Grade.G1, VenueType.CENTRAL, Surface.TURF, 3200, AgeRule.FOUR_UP, 50000);
        tenku.gloryTitle = "蒼穹の王者"; tenku.description = "古馬の長距離王決定戦。"; l.add(tenku);
        RaceDef queen = r("jooh_hai", "白百合杯", Grade.G1, VenueType.CENTRAL, Surface.TURF, 2200, AgeRule.THREE_UP, 30000);
        queen.sexRule = RaceDef.SexRule.FILLY_ONLY; queen.gloryTitle = "白百合の女王"; l.add(queen);
        RaceDef mile = r("mile_champ", "銀河マイル", Grade.G1, VenueType.CENTRAL, Surface.TURF, 1600, AgeRule.THREE_UP, 35000);
        mile.gloryTitle = "マイル王"; l.add(mile);
        RaceDef sprint = r("sprint_champ", "疾風スプリント", Grade.G1, VenueType.CENTRAL, Surface.TURF, 1200, AgeRule.THREE_UP, 30000);
        sprint.gloryTitle = "スプリント王"; l.add(sprint);
        RaceDef dirt = r("dirt_champ", "黒曜杯", Grade.G1, VenueType.CENTRAL, Surface.DIRT, 1800, AgeRule.THREE_UP, 35000);
        dirt.gloryTitle = "ダート王"; l.add(dirt);
        RaceDef grand = r("year_grand", "暮れの大賞", Grade.G1, VenueType.CENTRAL, Surface.TURF, 2500, AgeRule.THREE_UP, 70000);
        grand.gloryTitle = "年度代表馬"; grand.description = "1年の総決算。"; l.add(grand);
        l.add(r("shunko_trial", "春光賞トライアル", Grade.G2, VenueType.CENTRAL, Surface.TURF, 1800, AgeRule.THREE_ONLY, 12000));
        l.add(r("derby_trial", "暁星トライアル", Grade.G2, VenueType.CENTRAL, Surface.TURF, 2200, AgeRule.THREE_ONLY, 12000));
        l.add(r("cent_g2_mid", "湾岸記念", Grade.G2, VenueType.CENTRAL, Surface.TURF, 2000, AgeRule.THREE_UP, 14000));
        l.add(r("cent_g3_mile", "湾岸マイルカップ", Grade.G3, VenueType.CENTRAL, Surface.TURF, 1600, AgeRule.THREE_UP, 8000));
        l.add(r("cent_g3_dirt", "湾岸ダート杯", Grade.G3, VenueType.CENTRAL, Surface.DIRT, 1700, AgeRule.THREE_UP, 8000));
        l.add(r("cent_open_sprint", "春霞ステークス", Grade.OPEN, VenueType.LOCAL, Surface.TURF, 1400, AgeRule.THREE_UP, 5000));
        RaceDef overseas = r("overseas_arc", "星海大賞", Grade.G1, VenueType.OVERSEAS, Surface.TURF, 2400, AgeRule.THREE_UP, 80000);
        overseas.minWins = 3; overseas.gloryTitle = "世界の頂点"; overseas.onceInLifetime = true; overseas.description = "海外の大一番。馬生で一度きり。"; l.add(overseas);
        RaceDef dubai = r("overseas_dubai", "砂海カップ", Grade.G1, VenueType.OVERSEAS, Surface.DIRT, 2000, AgeRule.FOUR_UP, 70000);
        dubai.minWins = 3; dubai.gloryTitle = "砂の王者"; l.add(dubai);
        // ---- 地方・条件戦 ----
        for (int i = 0; i < 3; i++) {
            RaceDef m = r("maiden_t" + (i + 1), "新馬戦" + (i == 0 ? "(芝)" : i == 1 ? "(ダート)" : "(マイル)"), Grade.MAIDEN, VenueType.LOCAL,
                    i == 1 ? Surface.DIRT : Surface.TURF, i == 2 ? 1600 : 1400, AgeRule.TWO_ONLY, 1200);
            m.maxWins = 0; m.debutOnly = true; l.add(m);
        }
        RaceDef mai3 = r("maiden_3yo", "未勝利戦", Grade.MAIDEN, VenueType.LOCAL, Surface.DIRT, 1600, AgeRule.THREE_ONLY, 1200);
        mai3.maxWins = 0; l.add(mai3);
        RaceDef c1 = r("cond_1w", "1勝クラス", Grade.COND, VenueType.LOCAL, Surface.TURF, 1800, AgeRule.ANY, 2000);
        c1.minWins = 1; c1.maxWins = 1; l.add(c1);
        RaceDef c2 = r("cond_2w", "2勝クラス", Grade.COND, VenueType.LOCAL, Surface.DIRT, 1400, AgeRule.THREE_UP, 3000);
        c2.minWins = 2; c2.maxWins = 2; l.add(c2);
        RaceDef c3 = r("cond_3w", "3勝クラス", Grade.COND, VenueType.LOCAL, Surface.TURF, 2000, AgeRule.THREE_UP, 4000);
        c3.minWins = 3; c3.maxWins = 3; l.add(c3);
        l.add(r("local_g3_a", "地方記念", Grade.G3, VenueType.LOCAL, Surface.DIRT, 1800, AgeRule.THREE_UP, 6000));
        l.add(r("local_g3_b", "港湾ステークス", Grade.G3, VenueType.LOCAL, Surface.DIRT, 1400, AgeRule.THREE_UP, 6000));
        l.add(r("local_g2_a", "地方王者決定戦", Grade.G2, VenueType.LOCAL, Surface.DIRT, 2000, AgeRule.THREE_UP, 9000));
        l.add(r("local_open_a", "夕映えオープン", Grade.OPEN, VenueType.LOCAL, Surface.TURF, 1600, AgeRule.THREE_UP, 3500));
        l.add(r("local_open_b", "宵の明星オープン", Grade.OPEN, VenueType.LOCAL, Surface.DIRT, 1200, AgeRule.THREE_UP, 3500));
        l.addAll(ladderGapFillers());
        l.addAll(worldPack());
        l.add(Jackpot.defaultRace());
        return l;
    }

    /**
     * 「出られるレースがない」を防ぐための補充レース(既存データにも1度だけ追加される)。
     * 2歳でデビュー戦に負けた馬・2歳で勝った馬・古馬になっても未勝利の馬の行き先。
     */
    public static List<RaceDef> ladderGapFillers() {
        List<RaceDef> l = new ArrayList<>();
        RaceDef m2 = r("maiden_2yo", "2歳未勝利戦", Grade.MAIDEN, VenueType.LOCAL, Surface.TURF, 1600, AgeRule.TWO_ONLY, 1200);
        m2.maxWins = 0; m2.description = "デビュー戦で勝てなかった2歳馬の再挑戦。"; l.add(m2);
        RaceDef y2 = r("young_2yo", "若駒ステークス", Grade.COND, VenueType.LOCAL, Surface.DIRT, 1400, AgeRule.TWO_ONLY, 2500);
        y2.minWins = 1; y2.description = "2歳で勝ち上がった馬の一戦。"; l.add(y2);
        RaceDef m2d = r("maiden_2yo_dirt", "2歳未勝利戦(ダート)", Grade.MAIDEN, VenueType.LOCAL, Surface.DIRT, 1200, AgeRule.TWO_ONLY, 1200);
        m2d.maxWins = 0; m2d.description = "デビュー戦で勝てなかった2歳馬の再挑戦(ダート)。"; l.add(m2d);
        RaceDef y2t = r("young_2yo_turf", "2歳オープン(芝)", Grade.COND, VenueType.LOCAL, Surface.TURF, 1600, AgeRule.TWO_ONLY, 2500);
        y2t.minWins = 1; y2t.description = "2歳で勝ち上がった馬の一戦(芝)。"; l.add(y2t);
        RaceDef mo = r("maiden_open", "未勝利戦(芝1800・年齢不問)", Grade.MAIDEN, VenueType.LOCAL, Surface.TURF, 1800, AgeRule.ANY, 1200);
        mo.maxWins = 0; mo.description = "年齢を問わず、まだ勝てていない馬の行き先。"; l.add(mo);
        RaceDef md = r("maiden_dirt", "未勝利戦(ダート1400・年齢不問)", Grade.MAIDEN, VenueType.LOCAL, Surface.DIRT, 1400, AgeRule.ANY, 1200);
        md.maxWins = 0; md.description = "年齢を問わず、まだ勝てていない馬の行き先(ダート)。"; l.add(md);
        RaceDef cd = r("cond_1w_dirt", "1勝クラス(ダート1600・年齢不問)", Grade.COND, VenueType.LOCAL, Surface.DIRT, 1600, AgeRule.ANY, 2000);
        cd.minWins = 1; cd.maxWins = 1; l.add(cd);
        RaceDef c2o = r("cent_2yo_open", "2歳ステークス(芝1600)", Grade.OPEN, VenueType.LOCAL, Surface.TURF, 1600, AgeRule.TWO_ONLY, 5000);
        c2o.description = "2歳で勝ち上がった馬の一戦。"; c2o.minWins = 1; l.add(c2o);
        RaceDef cm2 = r("cent_maiden_2yo", "2歳未勝利(芝1400)", Grade.MAIDEN, VenueType.LOCAL, Surface.TURF, 1400, AgeRule.TWO_ONLY, 1500);
        cm2.maxWins = 0; cm2.description = "まだ勝てていない2歳馬の行き先。"; l.add(cm2);
        RaceDef c2d = r("cond_2w_turf", "2勝クラス(芝1600)", Grade.COND, VenueType.LOCAL, Surface.TURF, 1600, AgeRule.THREE_UP, 3000);
        c2d.minWins = 2; c2d.maxWins = 2; l.add(c2d);
        return l;
    }

    /** 「結果だけ自動処理」レースの初期セット。自動レースは新馬戦・未勝利戦と、小さな地方のマイナーローカル(1〜3勝)。それより上のクラスは手動の競馬場で走る。 */
    public static List<RaceDef> autoRaces() {
        List<RaceDef> l = new ArrayList<>();
        List<String> debutIds = new ArrayList<>(List.of("maiden_t1", "maiden_t2", "maiden_t3", "maiden_3yo", "auto_debut_turf", "auto_debut_dirt", "auto_debut_mile", "auto_maiden_turf", "auto_maiden_dirt"));
        String note = "新馬戦(デビュー戦)か未勝利戦に勝つと出走できます";
        l.add(auto("auto_debut_turf", "新馬戦(芝1400)", Grade.MAIDEN, Surface.TURF, 1400, AgeRule.TWO_ONLY, 1500, 20, debutIds, false, note));
        l.add(auto("auto_debut_dirt", "新馬戦(ダート1200)", Grade.MAIDEN, Surface.DIRT, 1200, AgeRule.TWO_ONLY, 1500, 20, debutIds, false, note));
        l.add(auto("auto_debut_mile", "新馬戦(芝1600)", Grade.MAIDEN, Surface.TURF, 1600, AgeRule.TWO_ONLY, 1600, 25, debutIds, false, note));
        RaceDef mt = auto("auto_maiden_turf", "未勝利戦(芝1800)", Grade.MAIDEN, Surface.TURF, 1800, AgeRule.ANY, 1000, 20, debutIds, false, note);
        mt.debutOnly = false; mt.maxWins = 0; mt.description = "デビュー戦で勝てなかった馬の再挑戦の場。未勝利の馬だけが出走できます。結果だけ自動処理。";
        l.add(mt);
        RaceDef md = auto("auto_maiden_dirt", "未勝利戦(ダート1600)", Grade.MAIDEN, Surface.DIRT, 1600, AgeRule.ANY, 1000, 20, debutIds, false, note);
        md.debutOnly = false; md.maxWins = 0; md.description = mt.description;
        l.add(md);
        l.addAll(minorLocalAutos());
        return l;
    }

    /** 自動レースのマイナーローカル(小さな地方の1〜3勝の馬の一戦)のID。 */
    public static final List<String> MINOR_AUTO_IDS = List.of("auto_ml_dirt_1200", "auto_ml_turf_1600", "auto_ml_dirt_1400", "auto_ml_turf_2000", "auto_ml_dirt_1800");

    /**
     * 自動レースのマイナーローカル。新馬戦か未勝利戦を勝ち上がった馬(1〜3勝)が出られる、小さな地方の一戦。結果だけ自動処理。
     * 4勝以上の馬は、条件戦・ローカル・重賞のある地方の競馬場(手動)へ進む。
     */
    public static List<RaceDef> minorLocalAutos() {
        List<RaceDef> l = new ArrayList<>();
        String desc = "新馬戦・未勝利戦を勝ち上がった、1〜3勝の馬が出られる、小さな地方の一戦。結果だけ自動処理。";
        Object[][] defs = {
                {"auto_ml_dirt_1200", "里山特別(ダート1200)", Surface.DIRT, 1200, 2000L, 25},
                {"auto_ml_turf_1600", "朝霧特別(芝1600)", Surface.TURF, 1600, 2200L, 25},
                {"auto_ml_dirt_1400", "川原特別(ダート1400)", Surface.DIRT, 1400, 2200L, 30},
                {"auto_ml_turf_2000", "鎮守の杜賞(芝2000)", Surface.TURF, 2000, 2500L, 30},
                {"auto_ml_dirt_1800", "夕凪特別(ダート1800)", Surface.DIRT, 1800, 2500L, 30}};
        for (Object[] x : defs) {
            RaceDef d = auto((String) x[0], (String) x[1], Grade.MINOR_LOCAL, (Surface) x[2], (Integer) x[3], AgeRule.ANY, (Long) x[4], (Integer) x[5], List.of(), false, "");
            d.debutOnly = false; d.minWins = 1; d.maxWins = 3; d.description = desc;
            l.add(d);
        }
        return l;
    }

    private static RaceDef auto(String id, String name, Grade g, Surface s, int dist, AgeRule age, long prize, int intervalMin,
                                List<String> debutIds, boolean needDebutWin, String note) {
        RaceDef d = r(id, name, g, VenueType.LOCAL, s, dist, age, prize);
        d.auto = true; d.autoIntervalMin = intervalMin; d.setsSenior = false;
        d.minField = 8; d.maxField = 12;
        if (needDebutWin) { d.requiredWins = new ArrayList<>(debutIds); d.requiredWinsNote = note; }
        else { d.debutOnly = true; d.maxWins = 0; }
        d.description = "結果だけ自動処理のレース。出走登録をしておくと、時間が来たら自動で結果が出ます。";
        return d;
    }

    // ------------------------------------------------------------------------------------------------
    // 事前に作ってあるレースの世界(マイナーローカル・ローカル・地方・中央)と、称号・三冠
    // ------------------------------------------------------------------------------------------------

    private static RaceDef pk(String id, String name, Grade g, VenueType vt, Surface s, int dist, AgeRule age, long prize, String glory, String desc) {
        RaceDef d = r(id, name, g, vt, s, dist, age, prize);
        d.gloryTitle = glory == null ? "" : glory; d.description = desc == null ? "" : desc;
        return d;
    }

    /**
     * マイナーローカル・ローカル・地方(三冠・G1)・中央(牝馬三冠・古馬王道・ダート二冠・重賞・条件戦)のレース。
     * 既存のワールドにも1度だけ追加される。賞金・強さ(COM馬の強さ)は、クラスごとの標準(RaceDef.comLevelEffective)に合わせてある。
     */
    public static List<RaceDef> worldPack() {
        List<RaceDef> l = new ArrayList<>();
        // ---- マイナーローカル(勝ち上がったばかり。1〜3勝) ----
        String[][] minor = {{"minor_a", "野ばら特別", "DIRT", "1200", "短距離の登竜門。"}, {"minor_b", "つくし特別", "TURF", "1400", "芝の短いところで力を試す一戦。"},
                {"minor_c", "霧笛特別", "DIRT", "1800", "港町のダート中距離戦。"}, {"minor_d", "蛍火特別", "TURF", "1800", "夏の夜に灯る、芝の中距離戦。"}};
        for (String[] m : minor) {
            RaceDef d = pk(m[0], m[1], Grade.MINOR_LOCAL, VenueType.LOCAL, Surface.valueOf(m[2]), Integer.parseInt(m[3]), AgeRule.ANY, 2500, "", m[4] + "1〜3勝の馬が出られる。");
            d.minWins = 1; d.maxWins = 3; l.add(d);
        }
        // ---- ローカル(2勝以上の地方の実力馬) ----
        String[][] local = {{"local_a", "藤袴特別", "DIRT", "1400", "藤袴の花の頃に行われる短い一戦。"}, {"local_b", "白鷺特別", "TURF", "1600", "芝のマイル。切れ味が問われる。"},
                {"local_c", "朱雀特別", "DIRT", "1800", "ダート中距離。地方の主役が集まる。"}, {"local_d", "玄武特別", "TURF", "2000", "どっしり構えた芝の中距離戦。"}};
        for (String[] m : local) {
            RaceDef d = pk(m[0], m[1], Grade.LOCAL, VenueType.LOCAL, Surface.valueOf(m[2]), Integer.parseInt(m[3]), AgeRule.THREE_UP, 4500, "", m[4] + "2勝以上の馬が出られる。");
            d.minWins = 2; l.add(d);
        }
        // ---- 地方三冠(3歳限定) と 地方G1 ----
        l.add(pk("local_crown_1", "若桜賞", Grade.G3, VenueType.LOCAL, Surface.DIRT, 1600, AgeRule.THREE_ONLY, 7000, "若桜の覇者", "地方三冠の第1戦。"));
        l.add(pk("local_crown_2", "紫電賞", Grade.G2, VenueType.LOCAL, Surface.DIRT, 2000, AgeRule.THREE_ONLY, 10000, "紫電の覇者", "地方三冠の第2戦。3歳の地方王を決める。"));
        l.add(pk("local_crown_3", "金冠杯", Grade.G2, VenueType.LOCAL, Surface.DIRT, 2400, AgeRule.THREE_ONLY, 10000, "金冠の覇者", "地方三冠の最終戦。"));
        RaceDef lg1 = pk("local_g1_final", "覇道杯", Grade.G2, VenueType.LOCAL, Surface.DIRT, 2000, AgeRule.FOUR_UP, 20000, "地方の頂点", "地方競馬の頂点を決める一戦(地方の最高格)。");
        lg1.minWins = 3; l.add(lg1);
        // ---- 中央: 牝馬三冠 ----
        RaceDef f1 = pk("fil_otome", "乙女桜賞", Grade.G1, VenueType.CENTRAL, Surface.TURF, 1600, AgeRule.THREE_ONLY, 30000, "乙女桜の覇者", "牝馬三冠の第1戦。");
        RaceDef f2 = pk("fil_oaks", "紫雲賞", Grade.G1, VenueType.CENTRAL, Surface.TURF, 2400, AgeRule.THREE_ONLY, 32000, "紫雲の覇者", "牝馬三冠の第2戦。");
        RaceDef f3 = pk("fil_hakuro", "白露賞", Grade.G1, VenueType.CENTRAL, Surface.TURF, 2000, AgeRule.THREE_ONLY, 30000, "白露の覇者", "牝馬三冠の最終戦。");
        for (RaceDef f : new RaceDef[]{f1, f2, f3}) f.sexRule = RaceDef.SexRule.FILLY_ONLY;
        l.add(f1); l.add(f2); l.add(f3);
        // ---- 中央: 古馬王道・ダート二冠 ----
        l.add(pk("tenba_sho", "天馬賞", Grade.G1, VenueType.CENTRAL, Surface.TURF, 2000, AgeRule.FOUR_UP, 45000, "天馬の覇者", "古馬王道の一戦。秋の中距離王を決める。"));
        l.add(pk("dirt_derby", "砂塵大賞", Grade.G1, VenueType.CENTRAL, Surface.DIRT, 2000, AgeRule.THREE_ONLY, 35000, "砂塵の覇者", "3歳ダート馬の頂点。ダート二冠の第1戦。"));
        // ---- 中央: トライアル・重賞・オープン・条件戦 ----
        l.add(pk("kiku_trial", "錦秋トライアル", Grade.G2, VenueType.CENTRAL, Surface.TURF, 2400, AgeRule.THREE_ONLY, 12000, "", "錦秋の宴へ向かう3歳の前哨戦。"));
        l.add(pk("cent_g3_sprint", "夏風ステークス", Grade.G3, VenueType.CENTRAL, Surface.TURF, 1200, AgeRule.THREE_UP, 7500, "", "夏のスプリント重賞。"));
        l.add(pk("cent_g3_long", "長駆カップ", Grade.G3, VenueType.CENTRAL, Surface.TURF, 2800, AgeRule.THREE_UP, 8000, "", "長距離の重賞。スタミナ自慢が集まる。"));
        l.add(pk("cent_g3_new", "初日の出杯", Grade.G3, VenueType.CENTRAL, Surface.TURF, 2000, AgeRule.FOUR_UP, 7500, "", "1年の最初を飾る中距離の重賞。"));
        l.add(pk("cent_g2_dirt", "ダート記念", Grade.G2, VenueType.CENTRAL, Surface.DIRT, 1900, AgeRule.THREE_UP, 13000, "", "ダートの中距離王を目指す重賞。"));
        l.addAll(rebuildRaces());
        l.add(pk("cent_open_a", "若草ステークス", Grade.OPEN, VenueType.LOCAL, Surface.TURF, 1800, AgeRule.THREE_ONLY, 5000, "", "3歳のオープン戦。"));
        l.add(pk("cent_open_b", "夕凪ステークス", Grade.OPEN, VenueType.LOCAL, Surface.DIRT, 1700, AgeRule.THREE_UP, 5000, "", "ダートのオープン戦。"));
        RaceDef cm2d = pk("cent_maiden_2yo_dirt", "2歳未勝利(ダート1200)", Grade.MAIDEN, VenueType.LOCAL, Surface.DIRT, 1200, AgeRule.TWO_ONLY, 1500, "", "まだ勝てていない2歳馬の行き先(ダート)。");
        cm2d.maxWins = 0; l.add(cm2d);
        RaceDef c2g3 = pk("cent_2yo_g3", "2歳ジュニアカップ", Grade.G3, VenueType.CENTRAL, Surface.TURF, 1600, AgeRule.TWO_ONLY, 7000, "ジュニアの覇者", "2歳の重賞。勝ち上がった馬の最初の大舞台。");
        c2g3.minWins = 1; l.add(c2g3);
        RaceDef cc1 = pk("cent_cond_1w", "1勝クラス(芝1600・年齢不問)", Grade.COND, VenueType.LOCAL, Surface.TURF, 1600, AgeRule.ANY, 2800, "", "1勝の馬が出られる条件戦。");
        cc1.minWins = 1; cc1.maxWins = 1; l.add(cc1);
        RaceDef cc2 = pk("cent_cond_2w", "2勝クラス(ダート1800)", Grade.COND, VenueType.LOCAL, Surface.DIRT, 1800, AgeRule.THREE_UP, 4000, "", "2勝の馬が出られる条件戦。");
        cc2.minWins = 2; cc2.maxWins = 2; l.add(cc2);
        return l;
    }

    /** 「作り直し」で新しく足したレース(既存のワールドにも1度だけ足す)。中央は重賞だけ、地方はG3・G2・オープンなど。 */
    public static List<RaceDef> rebuildRaces() {
        List<RaceDef> l = new ArrayList<>();
        l.add(pk("cent_g2_sprint", "電光ステークス", Grade.G2, VenueType.CENTRAL, Surface.TURF, 1400, AgeRule.THREE_UP, 12000, "", "短距離の重賞。電光石火の脚が試される。"));
        RaceDef fg2 = pk("cent_g2_fil", "芙蓉賞", Grade.G2, VenueType.CENTRAL, Surface.TURF, 1800, AgeRule.THREE_UP, 12000, "", "牝馬限定の重賞。");
        fg2.sexRule = RaceDef.SexRule.FILLY_ONLY; l.add(fg2);
        l.add(pk("cent_g2_long", "長月賞", Grade.G2, VenueType.CENTRAL, Surface.TURF, 2600, AgeRule.THREE_UP, 13000, "", "長めの距離で行われる秋の重賞。"));
        l.add(pk("cent_g3_turf2", "大樹賞", Grade.G3, VenueType.CENTRAL, Surface.TURF, 2200, AgeRule.THREE_UP, 8000, "", "芝の中距離の重賞。"));
        RaceDef fg3 = pk("cent_g3_fil", "桃花賞", Grade.G3, VenueType.CENTRAL, Surface.TURF, 1600, AgeRule.THREE_UP, 7500, "", "牝馬限定のマイル重賞。");
        fg3.sexRule = RaceDef.SexRule.FILLY_ONLY; l.add(fg3);
        l.add(pk("local_g3_c", "潮騒賞", Grade.G3, VenueType.LOCAL, Surface.TURF, 1600, AgeRule.THREE_UP, 6000, "", "地方の芝の重賞。"));
        l.add(pk("local_g2_b", "月虹記念", Grade.G2, VenueType.LOCAL, Surface.TURF, 2000, AgeRule.THREE_UP, 9000, "", "地方の芝の上位重賞。"));
        // 中央が重賞だけになったので、新馬〜条件戦の「出られるレース」は地方に厚めに用意する
        RaceDef mb = pk("maiden_open_b", "未勝利戦(芝1400・年齢不問)", Grade.MAIDEN, VenueType.LOCAL, Surface.TURF, 1400, AgeRule.ANY, 1200, "", "年齢を問わず、まだ勝てていない馬の行き先(芝の短い距離)。");
        mb.maxWins = 0; l.add(mb);
        RaceDef mdb = pk("maiden_dirt_b", "未勝利戦(ダート1800・年齢不問)", Grade.MAIDEN, VenueType.LOCAL, Surface.DIRT, 1800, AgeRule.ANY, 1200, "", "年齢を問わず、まだ勝てていない馬の行き先(ダートの中距離)。");
        mdb.maxWins = 0; l.add(mdb);
        RaceDef c2y = pk("cond_2yo_dirt", "2歳1勝クラス(ダート1600)", Grade.COND, VenueType.LOCAL, Surface.DIRT, 1600, AgeRule.TWO_ONLY, 2500, "", "2歳で勝ち上がった馬の条件戦(ダート)。");
        c2y.minWins = 1; l.add(c2y);
        RaceDef c1b = pk("cond_1w_b", "1勝クラス(芝1400・年齢不問)", Grade.COND, VenueType.LOCAL, Surface.TURF, 1400, AgeRule.ANY, 2000, "", "1勝の馬が出られる条件戦(芝の短い距離)。");
        c1b.minWins = 1; c1b.maxWins = 1; l.add(c1b);
        return l;
    }

    /** 「作り直し」で、実在のレース名をやめて名前を替えたレースの、替える前の名前(id → 前の名前)。手で名前を変えていないものだけ、新しい名前に直す。 */
    public static java.util.Map<String, String> oldRaceNames() {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        String[][] t = {{"eikan_derby", "栄冠ダービー"}, {"kiku_utage", "菊の宴"}, {"tenku_sho", "天空賞"}, {"jooh_hai", "女王杯"}, {"mile_champ", "マイルチャンピオン"},
                {"sprint_champ", "スプリントチャンピオン"}, {"dirt_champ", "ダートチャンピオン"}, {"year_grand", "年末グランプリ"}, {"derby_trial", "ダービートライアル"},
                {"overseas_arc", "ロンシャン大賞"}, {"overseas_dubai", "メイダンカップ"}, {"fil_oaks", "紫雲オークス"}, {"dirt_derby", "ダートダービー"},
                {"kiku_trial", "菊の宴トライアル"}, {"cent_g3_long", "ステイヤーズカップ"}, {"cent_g3_new", "新春杯"}, {"local_crown_1", "地方桜花賞"},
                {"local_crown_2", "地方優駿"}, {"local_crown_3", "地方王冠杯"}, {"local_g1_final", "グランドチャンピオン"}, {"local_a", "紫苑特別"},
                {"cent_2yo_open", "2歳ステークス(芝1600)"}, {"cent_maiden_2yo", "中央2歳未勝利(芝1400)"}, {"cent_open_sprint", "春風ステークス"},
                {"cent_open_a", "若葉ステークス"}, {"cent_open_b", "桔梗ステークス"}, {"cent_maiden_2yo_dirt", "中央2歳未勝利(ダート1200)"},
                {"cent_cond_1w", "中央1勝クラス(芝1600)"}, {"cent_cond_2w", "中央2勝クラス(ダート1800)"}};
        for (String[] x : t) m.put(x[0], x[1]);
        return m;
    }
    /** 同じく、栄光(レース優勝の称号)の替える前の名前。 */
    public static java.util.Map<String, String> oldGlories() {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        String[][] t = {{"eikan_derby", "ダービー馬"}, {"kiku_utage", "菊の覇者"}, {"tenku_sho", "天空の王者"}, {"jooh_hai", "女王"}, {"dirt_derby", "砂のダービー馬"},
                {"local_crown_1", "地方桜花の覇者"}, {"local_crown_2", "地方優駿の覇者"}, {"local_crown_3", "地方王冠の覇者"}};
        for (String[] x : t) m.put(x[0], x[1]);
        return m;
    }
    /** 中央から地方に移したレース(新馬〜条件戦・オープンは地方の競馬場で走る)。 */
    public static final List<String> MOVED_TO_LOCAL = List.of("cent_maiden_2yo", "cent_maiden_2yo_dirt", "cent_2yo_open", "cent_cond_1w", "cent_cond_2w",
            "cent_open_sprint", "cent_open_a", "cent_open_b");
    /** 自動レースをやめたもの(自動レースは新馬戦と未勝利戦だけにした)と、もとの名前。手を入れていなければ削除、手を入れていれば手動の地方レースとして残す。 */
    public static final java.util.Map<String, String> DE_AUTOED_NAMES = java.util.Map.of(
            "auto_minor_dirt", "マイナーローカル(ダート1400)", "auto_minor_turf", "マイナーローカル(芝1600)", "auto_local_dirt", "ローカル(ダート1800)",
            "auto_local_turf", "ローカル(芝2000)", "auto_g3_turf", "ひまわり賞(G3・芝1800)", "auto_g3_dirt", "こがね杯(G3・ダート1600)", "auto_g2_turf", "しらかば記念(G2・芝2000)");
    public static final List<String> DE_AUTOED = List.copyOf(DE_AUTOED_NAMES.keySet());

    public static List<Titles.CrownDef> worldCrowns() {
        List<Titles.CrownDef> l = new ArrayList<>();
        l.add(crown("fil_triple", "牝馬三冠", "三冠牝馬", List.of("fil_otome", "fil_oaks", "fil_hakuro"), 80000, 250, "乙女桜賞・紫雲賞・白露賞をすべて制した牝馬に贈られる栄誉。"));
        l.add(crown("royal_road", "古馬王道", "王道の覇者", List.of("tenku_sho", "tenba_sho", "year_grand"), 70000, 220, "蒼穹賞・天馬賞・暮れの大賞を制した古馬の王。"));
        l.add(crown("dirt_double", "ダート二冠", "砂の二冠馬", List.of("dirt_derby", "dirt_champ"), 50000, 160, "砂塵大賞と黒曜杯を制したダートの王者。"));
        l.add(crown("local_triple", "地方三冠", "地方三冠馬", List.of("local_crown_1", "local_crown_2", "local_crown_3"), 40000, 150, "若桜賞・紫電賞・金冠杯をすべて制した、地方の英雄。"));
        l.add(crown("minor_four", "マイナーローカル制覇", "マイナーの五天王", MINOR_AUTO_IDS, 12000, 60, "自動レースのマイナーローカル5つの特別をすべて勝った馬。"));
        l.add(crown("local_four", "ローカル四神", "四神獣", List.of("local_a", "local_b", "local_c", "local_d"), 25000, 100, "ローカルの4つの特別をすべて勝った地方の実力馬。"));
        l.add(crown("world_double", "世界二冠", "世界二冠馬", List.of("overseas_arc", "overseas_dubai"), 90000, 280, "星海大賞と砂海カップ、海外の2つの大舞台を制した世界の王者。"));
        return l;
    }

    private static Titles.CrownDef crown(String id, String name, String title, List<String> races, long g, int sp, String desc) {
        Titles.CrownDef c = new Titles.CrownDef();
        c.id = id; c.name = name; c.titleName = title; c.raceIds.addAll(races); c.rewardG = g * Money.K; c.rewardSkillPoints = sp; c.description = desc;
        return c;
    }

    public static List<Titles.TitleDef> worldTitles() {
        List<Titles.TitleDef> l = new ArrayList<>();
        Titles.TitleDef t;
        t = t("debut_star", "新馬の星", "新馬戦で初陣を飾った", Titles.TitleDef.Kind.RACE_WIN, 1, 800, 0xB2EBF2); t.targets.addAll(List.of("maiden_t1", "maiden_t2", "maiden_t3", "auto_debut_turf", "auto_debut_dirt", "auto_debut_mile")); l.add(t);
        t = t("minor_star", "マイナーの星", "マイナーローカルを3勝", Titles.TitleDef.Kind.GRADE_WINS, 3, 3000, 0x90CAF9); t.targets.add("MINOR_LOCAL"); l.add(t);
        t = t("local_king", "ローカルの帝王", "ローカルを3勝", Titles.TitleDef.Kind.GRADE_WINS, 3, 8000, 0xFFCC80); t.targets.add("LOCAL"); l.add(t);
        t = t("g3_winner", "重賞ウィナー", "G3を2勝", Titles.TitleDef.Kind.GRADE_WINS, 2, 10000, 0xA5D6A7); t.targets.add("G3"); l.add(t);
        t = t("g2_master", "G2の覇者", "G2を3勝", Titles.TitleDef.Kind.GRADE_WINS, 3, 18000, 0xCE93D8); t.targets.add("G2"); l.add(t);
        t = t("g1_king", "G1の王", "G1を5勝", Titles.TitleDef.Kind.GRADE_WINS, 5, 60000, 0xFF8A65); t.targets.add("G1"); l.add(t);
        l.add(t("wins_20", "不世出の名馬", "通算20勝", Titles.TitleDef.Kind.WINS, 20, 20000, 0xFFD740));
        l.add(t("streak7", "七連勝の伝説", "7連勝", Titles.TitleDef.Kind.STREAK_WINS, 7, 25000, 0xEA80FC));
        l.add(t("earn_500k", "賞金王", "累計賞金" + Money.fmt(500000L * Money.K), Titles.TitleDef.Kind.EARNINGS, 500000, 30000, 0xFFF176));
        l.add(t("earn_1m", "伝説の稼ぎ頭", "累計賞金" + Money.fmt(1000000L * Money.K), Titles.TitleDef.Kind.EARNINGS, 1000000, 80000, 0xFFEE58));
        t = t("sprint_master", "韋駄天", "短距離のG1・G3を勝った", Titles.TitleDef.Kind.RACE_WIN, 1, 6000, 0xFF8A80); t.targets.addAll(List.of("sprint_champ", "cent_g3_sprint")); l.add(t);
        t = t("stayer", "ステイヤー", "長距離の大一番を勝った", Titles.TitleDef.Kind.RACE_WIN, 1, 8000, 0x80CBC4); t.targets.addAll(List.of("tenku_sho", "kiku_utage", "cent_g3_long")); l.add(t);
        l.addAll(rebuildTitles());
        t = t("local_hero", "地方の英雄", "地方の頂点(覇道杯)を勝った", Titles.TitleDef.Kind.RACE_WIN, 1, 12000, 0xBCAAA4); t.targets.add("local_g1_final"); l.add(t);
        return l;
    }

    /** 地方のG3・G2(もとは中央にあったものを含む)。重賞の異名の対象。 */
    public static final List<String> LOCAL_G3_IDS = List.of("local_g3_a", "local_g3_b", "local_g3_c", "local_crown_1", "cent_g3_mile", "cent_g3_dirt", "cent_g3_sprint", "cent_g3_long", "cent_g3_new", "cent_2yo_g3", "cent_g3_turf2", "cent_g3_fil");
    public static final List<String> LOCAL_G2_IDS = List.of("local_g2_a", "local_g2_b", "local_crown_2", "local_crown_3", "local_g1_final", "shunko_trial", "derby_trial", "cent_g2_mid", "kiku_trial", "cent_g2_dirt", "cent_g2_sprint", "cent_g2_fil", "cent_g2_long");

    /** 「作り直し」で新しく足した異名(称号)。新馬・未勝利の突破から、地方重賞・中央重賞・G1・海外まで、段階ごとに用意してある。 */
    public static List<Titles.TitleDef> rebuildTitles() {
        List<Titles.TitleDef> l = new ArrayList<>();
        Titles.TitleDef t;
        t = t("minor_first", "里山の勇者", "マイナーローカルを初めて勝った", Titles.TitleDef.Kind.GRADE_WINS, 1, 1500, 0xA5D6A7); t.targets.add("MINOR_LOCAL"); l.add(t);
        t = t("maiden_break", "未勝利突破", "未勝利戦を勝ち上がった", Titles.TitleDef.Kind.RACE_WIN, 1, 800, 0xB3E5FC);
        t.targets.addAll(List.of("maiden_3yo", "maiden_2yo", "maiden_2yo_dirt", "maiden_open", "maiden_dirt", "cent_maiden_2yo", "cent_maiden_2yo_dirt", "auto_maiden_turf", "auto_maiden_dirt")); l.add(t);
        t = t("local_g3_win", "重賞の初陣", "G3(地方の重賞)を勝った", Titles.TitleDef.Kind.RACE_WIN, 1, 4000, 0xC5E1A5);
        t.targets.addAll(LOCAL_G3_IDS); l.add(t);
        t = t("local_g2_win", "地方の実力者", "G2(地方の上の重賞)を勝った", Titles.TitleDef.Kind.RACE_WIN, 1, 9000, 0xFFE082);
        t.targets.addAll(LOCAL_G2_IDS); l.add(t);
        t = t("g1_first", "G1ウィナー", "G1を初めて勝った", Titles.TitleDef.Kind.GRADE_WINS, 1, 25000, 0xFFAB40); t.targets.add("G1"); l.add(t);
        t = t("classic_win", "クラシックホース", "3歳クラシック(春光賞・暁星大賞・錦秋の宴)のどれかを勝った", Titles.TitleDef.Kind.RACE_WIN, 1, 20000, 0xF48FB1);
        t.targets.addAll(List.of("shunko_sho", "eikan_derby", "kiku_utage")); l.add(t);
        t = t("fil_classic", "桜の姫君", "牝馬三冠のどれかを勝った", Titles.TitleDef.Kind.RACE_WIN, 1, 18000, 0xF8BBD0);
        t.targets.addAll(List.of("fil_otome", "fil_oaks", "fil_hakuro")); l.add(t);
        t = t("overseas_win", "海を越えた者", "海外のG1を勝った", Titles.TitleDef.Kind.RACE_WIN, 1, 40000, 0x4DD0E1);
        t.targets.addAll(List.of("overseas_arc", "overseas_dubai")); l.add(t);
        return l;
    }

    public static List<Titles.CrownDef> crowns() {
        List<Titles.CrownDef> l = new ArrayList<>();
        Titles.CrownDef c = new Titles.CrownDef();
        c.id = "triple_crown"; c.name = "三冠"; c.titleName = "三冠馬";
        c.raceIds.add("shunko_sho"); c.raceIds.add("eikan_derby"); c.raceIds.add("kiku_utage");
        c.rewardG = 100000L * Money.K; c.rewardSkillPoints = 300; c.description = "春光賞・暁星大賞・錦秋の宴をすべて制した馬に贈られる最高の栄誉。";
        l.add(c);
        Titles.CrownDef c2 = new Titles.CrownDef();
        c2.id = "grand_slam"; c2.name = "中央G1グランドスラム"; c2.titleName = "グランドスラム";
        c2.raceIds.add("mile_champ"); c2.raceIds.add("sprint_champ"); c2.raceIds.add("dirt_champ");
        c2.rewardG = 60000L * Money.K; c2.rewardSkillPoints = 200; c2.description = "銀河マイル・疾風スプリント・黒曜杯の王者を全て制覇。";
        l.add(c2);
        l.addAll(worldCrowns());
        return l;
    }

    public static List<Titles.TitleDef> titles() {
        List<Titles.TitleDef> l = new ArrayList<>();
        l.add(t("first_win", "初勝利", "初めての勝利を挙げた", Titles.TitleDef.Kind.WINS, 1, 500, 0xA5D6A7));
        l.add(t("five_wins", "常勝の旗手", "通算5勝", Titles.TitleDef.Kind.WINS, 5, 2000, 0x81D4FA));
        l.add(t("ten_wins", "百戦錬磨", "通算10勝", Titles.TitleDef.Kind.WINS, 10, 6000, 0xFFD54F));
        l.add(t("streak3", "不敗の疾風", "3連勝", Titles.TitleDef.Kind.STREAK_WINS, 3, 1500, 0xFFAB91));
        l.add(t("streak5", "無敗の覇王", "5連勝", Titles.TitleDef.Kind.STREAK_WINS, 5, 6000, 0xE040FB));
        Titles.TitleDef g = t("g1_hunter", "G1ハンター", "G1を3勝", Titles.TitleDef.Kind.GRADE_WINS, 3, 20000, 0xFFC107);
        g.targets.add("G1"); l.add(g);
        l.add(t("rich", "億万長者", "累計賞金" + Money.fmt(100000L * Money.K), Titles.TitleDef.Kind.EARNINGS, 100000, 10000, 0xFFEB3B));
        l.addAll(worldTitles());
        return l;
    }

    private static Titles.TitleDef t(String id, String name, String desc, Titles.TitleDef.Kind k, long th, long reward, int color) {
        Titles.TitleDef d = new Titles.TitleDef();
        d.id = id; d.name = name; d.description = desc; d.kind = k; d.threshold = k == Titles.TitleDef.Kind.EARNINGS ? th * Money.K : th; d.rewardG = reward * Money.K; d.color = color;
        return d;
    }

    /**
     * 競馬場タイプに合わせた初期ローテーション(レースIDの順番)。
     * 馬の大半は下のクラスなので、未勝利・条件戦・ローカルは1周のうちに2回出し、重賞(G1〜G3)の合間に挟む。
     * こうすると、どのクラスの馬も「次に出られるレース」までの待ちが短くなる。
     */
    /** 競馬場ごとの既定の順番。特定の競馬場(venueId)を指定したレースは、その競馬場(IDかテンプレートが一致)だけに入る。 */
    public static List<String> defaultRotation(Venue v, List<RaceDef> all) {
        List<RaceDef> use = new ArrayList<>();
        for (RaceDef r : all) {
            if (!r.venueId.isEmpty() && r.venueType != VenueType.CUSTOM && !(r.venueId.equals(v.id) || r.venueId.equals(v.templateId))) continue;
            use.add(r);
        }
        return defaultRotation(v.type, use);
    }

    /**
     * 重賞だけの競馬場(中央など)の順番。G3→G2→G1とかたまって並ぶと「G1ばかり」になるので、
     * 格ごとの出番の数(ローカル=5回・G3=3回・G2=2回・G1=1回)を、1周の中で等間隔に散らす。G1は特別な日だけ、G2・G3が日常。
     */
    public static List<String> spreadGraded(List<RaceDef> high) {
        List<Object[]> slots = new ArrayList<>();
        int order = 0;
        List<RaceDef> sorted = new ArrayList<>(high);
        sorted.sort(java.util.Comparator.comparingInt((RaceDef r) -> -r.grade.rank).thenComparing(r -> r.id));
        for (RaceDef r : sorted) {
            int n = r.jackpot ? 2 : r.grade == Grade.G1 ? 1 : r.grade == Grade.G2 ? 2 : r.grade == Grade.G3 ? 3 : 5;   // キャリーオーバーつきの大型レースは、東京の目玉として1周に2回
            // 同じ格のレースが同じ位置に重ならないよう、レースごとに少しずらす
            double shift = (order * 0.618034) % 1.0;
            for (int k = 0; k < n; k++) slots.add(new Object[]{(k + shift) / n, order, r.id});
            order++;
        }
        slots.sort((x, y) -> { int c = Double.compare((Double) x[0], (Double) y[0]); return c != 0 ? c : Integer.compare((Integer) x[1], (Integer) y[1]); });
        List<String> out = new ArrayList<>();
        for (Object[] sl : slots) out.add((String) sl[2]);
        return out;
    }

    /** 競馬場の通常の開催順に入る格か(中央=G1、地方=G2・G3・ローカル)。 */
    public static boolean inRotation(VenueType type, Grade g) {
        if (type == VenueType.CENTRAL) return g == Grade.G1;
        if (type == VenueType.LOCAL) return g == Grade.G2 || g == Grade.G3 || g == Grade.LOCAL;
        return true;
    }

    public static List<String> defaultRotation(VenueType type, List<RaceDef> all) {
        if (type == VenueType.CENTRAL || type == VenueType.LOCAL) {
            // 中央=G1だけ。地方=G2・G3・ローカルだけ(新馬・未勝利・マイナーローカルは自動処理のレースが受け持つ)
            List<RaceDef> use = new ArrayList<>();
            for (RaceDef r : all) {
                if (r.venueType != type || r.auto || !r.customId.isEmpty()) continue;
                if (inRotation(type, r.grade)) use.add(r);
            }
            return spreadGraded(use);
        }
        List<RaceDef> low = new ArrayList<>(), high = new ArrayList<>();
        for (RaceDef r : all) {
            if (r.venueType != type || r.auto || !r.customId.isEmpty() || type == VenueType.CUSTOM) continue;   // カスタムレースは、順番(ローテーション)には入れない
            if (r.grade.rank <= Grade.G3.rank) high.add(r); else low.add(r);
        }
        java.util.Comparator<RaceDef> byClass = java.util.Comparator.comparingInt((RaceDef r) -> r.grade.rank).reversed().thenComparing(r -> r.id);
        low.sort(byClass); high.sort(java.util.Comparator.comparingInt((RaceDef r) -> -r.grade.rank).thenComparing(r -> r.id));
        List<String> out = new ArrayList<>();
        if (low.isEmpty() && !high.isEmpty()) return spreadGraded(high);
        if (high.isEmpty()) {
            for (RaceDef r : low) out.add(r.id);
            for (RaceDef r : low) out.add(r.id);
            return out;
        }
        // 下のクラスを2周ぶん並べ、重賞を等間隔に差し込む
        List<String> lows = new ArrayList<>();
        for (int pass = 0; pass < 2; pass++) for (RaceDef r : low) lows.add(r.id);
        // 馬の大半はまだ勝てていない馬(デビュー戦・未勝利)なので、未勝利クラスはさらに1周ぶん入れる
        for (int pass = 0; pass < 3; pass++) for (RaceDef r : low) if (r.grade == Grade.MAIDEN) lows.add(r.id);
        // 2歳限定の勝ち上がり戦(若駒S・2歳オープンなど)も1周ぶん足す(2歳馬は、中央が重賞だけになったぶん地方で走るため)
        for (RaceDef r : low) if (r.ageRule == AgeRule.TWO_ONLY && r.grade != Grade.MAIDEN) lows.add(r.id);
        // 同じレースが固まらないように、同じレースの出番を1周の中で等間隔に散らす(固まると、その間「出られるレースがない」クラスが出る)
        java.util.Map<String, Integer> copies = new java.util.LinkedHashMap<>();
        for (String id : lows) copies.merge(id, 1, Integer::sum);
        List<Object[]> slots = new ArrayList<>();
        int order = 0;
        for (java.util.Map.Entry<String, Integer> e : copies.entrySet()) {
            int n = e.getValue();
            for (int k = 0; k < n; k++) slots.add(new Object[]{(k + 0.5) / n, order, e.getKey()});
            order++;
        }
        for (int k = 0; k < high.size(); k++) slots.add(new Object[]{(k + 0.5) / high.size(), 1000 + k, high.get(k).id});
        slots.sort((x, y) -> { int c = Double.compare((Double) x[0], (Double) y[0]); return c != 0 ? c : Integer.compare((Integer) x[1], (Integer) y[1]); });
        for (Object[] sl : slots) out.add((String) sl[2]);
        return out;
    }
}
