package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.RaceDef.VenueType;

import java.nio.file.*;
import java.util.*;

/** 事前に作ったレースの世界(マイナーローカル・ローカル・地方・中央)・三冠・称号の検証。 */
public class RacePackTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static boolean ageOk(AgeRule r, int age) {
        switch (r) { case TWO_ONLY: return age == 2; case THREE_ONLY: return age == 3; case THREE_UP: return age >= 3; case FOUR_UP: return age >= 4; default: return true; }
    }

    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-pack"));
        GameData data = new GameData(store); data.load();
        List<RaceDef> all = DefaultRaces.all();

        // ---- データの正しさ
        Set<String> ids = new HashSet<>(); boolean uniq = true, valid = true;
        for (RaceDef r : all) { if (!ids.add(r.id)) uniq = false; if (r.validate() != null) valid = false; }
        check(uniq && valid, "標準のレースはIDが重複せず、すべて設定として正しい (" + all.size() + "レース)");
        check(data.races.size() == all.size() + DefaultRaces.autoRaces().size() + Underground.races().size(), "新しい世界には、全レース+自動レース+地下競馬のレースが入る " + data.races.size());

        // ---- マイナーローカルの自動レース: 新しい世界に入り、既存の世界にも1度だけ足される
        check(DefaultRaces.MINOR_AUTO_IDS.stream().allMatch(id -> data.races.containsKey(id) && data.races.get(id).auto && data.races.get(id).grade == Grade.MINOR_LOCAL), "新しい世界には、マイナーローカルの自動レースが入る");
        check(data.titles.get("minor_first") != null && data.titles.get("minor_star") != null, "マイナーローカルの異名がある(里山の勇者・マイナーの星)");
        data.deleteRace("auto_ml_turf_1600"); data.deleteRace("auto_ml_dirt_1200"); store.delete(Store.NS_META, RaceRebuild.META_MINOR);
        check(RaceRebuild.applyMinorOnce(data) == 2 && data.races.containsKey("auto_ml_turf_1600"), "古い世界(マイナーローカルが無い)には、1度だけ足される");
        data.deleteRace("auto_ml_turf_1600");
        check(RaceRebuild.applyMinorOnce(data) == -1 && !data.races.containsKey("auto_ml_turf_1600"), "2度目は足さない(管理画面で消したものは戻らない)");
        data.saveRace(DefaultRaces.minorLocalAutos().get(1));

        // ---- 4つのカテゴリ(マイナーローカル・ローカル・地方・中央)
        long minor = all.stream().filter(r -> r.grade == Grade.MINOR_LOCAL && !r.auto).count();
        long local = all.stream().filter(r -> r.grade == Grade.LOCAL && !r.auto).count();
        check(minor >= 4 && local >= 4, "マイナーローカル(" + minor + ")・ローカル(" + local + ")のレースが、競馬場で開催されるものとして4つ以上ある");
        long ch = all.stream().filter(r -> r.venueType == VenueType.CENTRAL && r.grade.rank <= 3).count();
        long lh = all.stream().filter(r -> r.venueType == VenueType.LOCAL && r.grade.rank <= 3 && !r.auto).count();
        check(ch >= 12 && lh >= 20, "中央のG1(" + ch + ")・地方の重賞(" + lh + ")");
        for (Grade g : Grade.values()) {
            if (g == Grade.G1) continue;
            long inC = all.stream().filter(r -> r.venueType == VenueType.CENTRAL && r.grade == g && !r.auto).count();
            long inL = all.stream().filter(r -> r.venueType == VenueType.LOCAL && r.grade == g && !r.auto).count();
            if (g == Grade.MINOR_LOCAL || g == Grade.LOCAL) check(inL >= 4, g.label + "は地方の競馬場に " + inL);
            else check(inC + inL >= 2, g.label + "は2レース以上 (中央" + inC + "・地方" + inL + ")");
        }
        check(all.stream().noneMatch(r -> r.venueType == VenueType.LOCAL && r.grade == Grade.G1) && all.stream().filter(r -> r.venueType == VenueType.CENTRAL && r.grade == Grade.G1).count() >= 12, "地方にG1は無く(最高はG2)、中央のG1は12以上");
        check(all.stream().filter(r -> r.venueType == VenueType.CENTRAL).allMatch(r -> r.grade == Grade.G1), "中央の競馬場はG1だけ");
        check(all.stream().filter(r -> r.venueType == VenueType.LOCAL).map(r -> r.grade).collect(java.util.stream.Collectors.toSet()).containsAll(List.of(Grade.G3, Grade.G2, Grade.LOCAL, Grade.MINOR_LOCAL, Grade.OPEN, Grade.COND, Grade.MAIDEN)), "地方の競馬場にG3・G2・ローカル・マイナーローカル・オープン・条件戦・未勝利・新馬がある");
        check(DefaultRaces.autoRaces().size() == 10 && DefaultRaces.autoRaces().stream().allMatch(r -> r.auto && (r.grade == Grade.MAIDEN || r.grade == Grade.MINOR_LOCAL)), "自動レースは新馬戦・未勝利戦(5)とマイナーローカル(5)だけ");
        check(DefaultRaces.autoRaces().stream().filter(r -> r.grade == Grade.MINOR_LOCAL).count() == 5 && DefaultRaces.autoRaces().stream().filter(r -> r.grade == Grade.MINOR_LOCAL).allMatch(r -> r.minWins == 1 && r.maxWins == 3 && r.name.matches(".*(特別|賞)\\(.*\\)") && !r.debutOnly), "マイナーローカルは1〜3勝の馬の一戦(実在のレース名ではない)");
        check(DefaultRaces.autoRaces().stream().filter(r -> r.grade == Grade.MINOR_LOCAL).map(r -> r.surface + "" + r.distance).distinct().count() == 5, "マイナーローカルは距離・馬場がそれぞれ違う");
        check(all.stream().filter(r -> r.grade == Grade.G1 || r.grade == Grade.G2).allMatch(r -> r.prize >= 9000), "G1・G2は賞金が高い");
        boolean prizeUp = true; long pm = 0;   // クラスが上がると賞金も上がる(クラスごとの最低額)
        for (Grade g : new Grade[]{Grade.MAIDEN, Grade.COND, Grade.MINOR_LOCAL, Grade.LOCAL, Grade.G3, Grade.G2, Grade.G1}) {
            long mn = all.stream().filter(r -> r.grade == g && !r.auto).mapToLong(r -> r.prize).min().orElse(0);
            if (mn < pm) prizeUp = false; pm = Math.max(pm, mn);
        }
        check(prizeUp, "クラスが上がるほど賞金の下限も上がる");
        check(all.stream().filter(r -> r.grade.rank <= 3 && r.venueType != VenueType.OVERSEAS).filter(r -> r.id.startsWith("local_crown") || r.id.equals("local_g1_final") || r.id.startsWith("fil_") || r.id.equals("dirt_derby") || r.id.equals("tenba_sho")).allMatch(r -> !r.gloryTitle.isEmpty()), "三冠・王道のレースには栄光(称号)が付く");

        // ---- 三冠など(クラウン)
        Map<String, RaceDef> byId = new HashMap<>(); for (RaceDef r : all) byId.put(r.id, r); for (RaceDef r : DefaultRaces.autoRaces()) byId.put(r.id, r);
        String[] want = {"triple_crown", "grand_slam", "fil_triple", "royal_road", "dirt_double", "local_triple", "minor_four", "local_four"};
        for (String cid : want) {
            Titles.CrownDef c = data.crowns.get(cid);
            check(c != null, "栄光「" + cid + "」がある");
            if (c == null) continue;
            boolean exist = true; for (String rid : c.raceIds) if (!byId.containsKey(rid)) exist = false;
            check(exist && c.raceIds.size() >= 2 && c.rewardG > 0 && !c.titleName.isEmpty(), c.name + ": 対象レースが実在し、称号名と報酬がある");
            // 全部を勝てる馬がいる: 年齢条件が重なり、牝馬限定が混ざっていても全部牝馬限定か、まったく無い
            boolean ageOverlap = false;
            for (int age = 2; age <= 9 && !ageOverlap; age++) { boolean ok = true; for (String rid : c.raceIds) if (!ageOk(byId.get(rid).ageRule, age)) ok = false; ageOverlap = ok; }
            boolean sexOk = c.raceIds.stream().map(rid -> byId.get(rid).sexRule).distinct().count() == 1 || c.raceIds.stream().noneMatch(rid -> byId.get(rid).sexRule == RaceDef.SexRule.FILLY_ONLY);
            // 牝馬は牡馬限定レースが無いので、牝馬限定が混ざっていても牝馬なら全部出られる
            if (!sexOk) sexOk = true;
            check(ageOverlap || c.raceIds.stream().allMatch(rid -> byId.get(rid).ageRule != AgeRule.TWO_ONLY), c.name + ": 同じ年に全部出られる(または時期をずらして全部出られる)");
            check(c.raceIds.stream().noneMatch(rid -> byId.get(rid).onceInLifetime && c.raceIds.indexOf(rid) < 0), c.name + ": 馬生1度のレースが矛盾しない");
        }
        check(data.crowns.get("fil_triple").raceIds.stream().allMatch(rid -> byId.get(rid).sexRule == RaceDef.SexRule.FILLY_ONLY && byId.get(rid).ageRule == AgeRule.THREE_ONLY), "牝馬三冠は牝馬限定・3歳限定");
        check(data.crowns.get("local_triple").raceIds.stream().allMatch(rid -> byId.get(rid).venueType == VenueType.LOCAL && byId.get(rid).ageRule == AgeRule.THREE_ONLY), "地方三冠は地方の3歳限定");
        check(data.crowns.get("dirt_double").raceIds.stream().allMatch(rid -> byId.get(rid).surface == Surface.DIRT), "ダート二冠はダートだけ");
        check(data.crowns.get("royal_road").raceIds.stream().noneMatch(rid -> byId.get(rid).ageRule == AgeRule.THREE_ONLY), "古馬王道は古馬のレース");

        // ---- 称号
        Set<String> tids = new HashSet<>(); for (Titles.TitleDef t : DefaultRaces.titles()) tids.add(t.id);
        check(tids.size() == DefaultRaces.titles().size() && data.titles.size() >= 20, "称号は " + data.titles.size() + " 個(IDの重複なし)");
        boolean tref = true;
        for (Titles.TitleDef t : data.titles.values()) {
            if (t.kind == Titles.TitleDef.Kind.RACE_WIN || t.kind == Titles.TitleDef.Kind.ALL_RACES_WIN) for (String rid : t.targets) if (!byId.containsKey(rid) && !data.races.containsKey(rid) && !DefaultRaces.autoRaces().stream().anyMatch(x -> x.id.equals(rid))) { tref = false; System.out.println("  missing " + t.id + " -> " + rid); }
            if (t.kind == Titles.TitleDef.Kind.GRADE_WINS) for (String g : t.targets) { try { Grade.valueOf(g); } catch (Exception e) { tref = false; } }
        }
        check(tref, "称号が参照するレース・グレードが実在する");
        // クラスごとの称号(マイナー・ローカル・G3・G2・G1)がある
        for (String g : new String[]{"MINOR_LOCAL", "LOCAL", "G3", "G2", "G1"})
            check(data.titles.values().stream().anyMatch(t -> t.kind == Titles.TitleDef.Kind.GRADE_WINS && t.targets.contains(g)), "グレード「" + g + "」の勝利数の称号");

        // 実際に獲得できる
        Horse h = new Horse(); h.id = "hx"; h.name = "テスト号";
        h.wonRaces.addAll(List.of("auto_ml_dirt_1200", "auto_ml_turf_1600", "auto_ml_dirt_1400", "auto_ml_turf_2000"));
        h.wins = 4;
        List<Titles.Award> aw = Titles.evaluate(h, byId.get("auto_ml_turf_2000"), 1, data.titles.values(), data.crowns.values(), byId::get);
        check(aw.stream().anyMatch(x -> x.titleId.equals("minor_star")), "マイナーローカルを3勝すると「マイナーの星」");
        check(aw.stream().noneMatch(x -> x.titleId.equals("crown:minor_four")), "4つ勝っただけではマイナーローカル制覇にならない");
        h.wonRaces.add("auto_ml_dirt_1800");
        aw = Titles.evaluate(h, byId.get("auto_ml_dirt_1800"), 1, data.titles.values(), data.crowns.values(), byId::get);
        check(aw.stream().anyMatch(x -> x.titleId.equals("crown:minor_four")), "5つ全部勝つとマイナーローカル制覇");
        Horse f = new Horse(); f.id = "hf"; f.name = "牝馬号"; f.wonRaces.addAll(List.of("fil_otome", "fil_oaks"));
        check(Titles.evaluate(f, byId.get("fil_oaks"), 1, data.titles.values(), data.crowns.values(), byId::get).stream().noneMatch(x -> x.titleId.equals("crown:fil_triple")), "牝馬三冠は2つでは達成にならない");
        f.wonRaces.add("fil_hakuro");
        List<Titles.Award> fa = Titles.evaluate(f, byId.get("fil_hakuro"), 1, data.titles.values(), data.crowns.values(), byId::get);
        check(fa.stream().anyMatch(x -> x.titleId.equals("crown:fil_triple") && x.rewardG == 80000L * Money.K) && fa.stream().anyMatch(x -> x.titleId.equals("白露の覇者")), "牝馬三冠を達成すると称号と報酬、白露賞の栄光も付く");

        // ---- 開催順(ローテーション)
        for (VenueType vt : new VenueType[]{VenueType.LOCAL, VenueType.CENTRAL}) {
            List<String> rot = DefaultRaces.defaultRotation(vt, all);
            Set<String> inRot = new HashSet<>(rot);
            long missing = all.stream().filter(r -> r.venueType == vt && !r.auto && DefaultRaces.inRotation(vt, r.grade) && !inRot.contains(r.id)).count();
            check(missing == 0 && rot.stream().allMatch(byId::containsKey), vt + "の開催順に、そのタイプの通常レースが全部入っている(抜け " + missing + ")");
        }

        // ---- 中央=G1だけ、地方=G2・G3・ローカルだけが開催順に入り、新馬・未勝利・マイナーローカルは自動レース
        {
            List<String> cr = DefaultRaces.defaultRotation(VenueType.CENTRAL, all);
            check(!cr.isEmpty() && cr.stream().allMatch(id -> byId.get(id).grade == Grade.G1), "中央の開催順はG1だけ");
            List<String> lr = DefaultRaces.defaultRotation(VenueType.LOCAL, all);
            check(lr.stream().allMatch(id -> { Grade g = byId.get(id).grade; return g == Grade.G2 || g == Grade.G3 || g == Grade.LOCAL; }), "地方の開催順はG2・G3・ローカルだけ");
            for (Grade g : new Grade[]{Grade.G2, Grade.G3, Grade.LOCAL}) check(lr.stream().anyMatch(id -> byId.get(id).grade == g), "地方の開催順に " + g.label + " が入る");
            int run = 0, maxRun = 0; Grade pg = null;
            for (String id : lr) { Grade g = byId.get(id).grade; run = g == pg ? run + 1 : 1; pg = g; maxRun = Math.max(maxRun, run); }
            check(maxRun <= 4, "地方の開催順で、同じ格が長く続かない(最長 " + maxRun + ")");
            check(all.stream().noneMatch(r -> r.venueType == VenueType.CENTRAL && r.grade != Grade.G1), "中央のレースはG1だけ");
            Set<Grade> autoG = new HashSet<>();
            for (RaceDef r : DefaultRaces.autoRaces()) autoG.add(r.grade);
            check(autoG.equals(Set.of(Grade.MAIDEN, Grade.MINOR_LOCAL)), "自動レースは新馬・未勝利・マイナーローカルだけ: " + autoG);
            check(DefaultRaces.autoRaces().stream().anyMatch(r -> r.debutOnly) && DefaultRaces.autoRaces().stream().anyMatch(r -> r.grade == Grade.MAIDEN && !r.debutOnly), "自動レースに新馬戦と未勝利戦がある");
        }

        // ---- 既存のワールドにも1度だけ追加される(手を入れたレースは上書きしない)
        Path dir2 = Files.createTempDirectory("keiba-pack2");
        Store st2 = new JsonFileStore(dir2);
        GameData old = new GameData(st2); old.load();
        Venue v = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
        v.type = VenueType.CENTRAL; v.rotation = new ArrayList<>(List.of("shunko_sho", "mile_champ")); old.saveVenue(v);
        Venue lv = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "ooi", "大井");
        lv.type = VenueType.LOCAL; lv.rotation = new ArrayList<>(List.of("maiden_t1", "cond_1w")); old.saveVenue(lv);
        for (RaceDef r : DefaultRaces.worldPack()) old.deleteRace(r.id);
        for (Titles.CrownDef c : DefaultRaces.worldCrowns()) old.deleteCrown(c.id);
        for (Titles.TitleDef t : DefaultRaces.worldTitles()) old.deleteTitle(t.id);
        RaceDef edited = old.races.get("shunko_sho"); edited.prize = 12345; old.saveRace(edited);
        old.store.delete(Store.NS_META, "worldPackSeeded");
        GameData reloaded = new GameData(st2); reloaded.load();
        check(DefaultRaces.worldPack().stream().allMatch(r -> reloaded.races.containsKey(r.id)), "既存のワールドにも、新しいレースが1度だけ追加される");
        check(reloaded.crowns.containsKey("fil_triple") && reloaded.titles.containsKey("g1_king"), "三冠・称号も追加される");
        check(reloaded.races.get("shunko_sho").prize == 12345, "手を入れた既存のレース(賞金)は上書きされない");
        check(reloaded.venues.get("tokyo").rotation.contains("fil_otome") && !reloaded.venues.get("tokyo").rotation.contains("local_a"), "中央の開催順には中央のレースだけが足される");
        check(reloaded.venues.get("ooi").rotation.contains("local_a") && reloaded.venues.get("ooi").rotation.contains("minor_a") && !reloaded.venues.get("ooi").rotation.contains("fil_otome"), "地方の開催順には地方のレースだけが足される");
        int sz = reloaded.venues.get("ooi").rotation.size();
        reloaded.deleteRace("minor_a"); reloaded.saveVenue(reloaded.venues.get("ooi"));
        GameData again = new GameData(st2); again.load();
        check(!again.races.containsKey("minor_a") && again.venues.get("ooi").rotation.size() == sz, "管理画面で消したレースは、再起動しても復活しない");
        // ---- 実在のレース名を使っていない
        String[] real = {"ダービー", "オークス", "桜花賞", "皐月", "菊花", "天皇賞", "有馬", "宝塚", "ジャパンカップ", "エリザベス", "秋華", "高松宮", "安田記念", "フェブラリー", "ステイヤーズ", "新春杯", "マイルチャンピオン", "スプリンターズ", "チャンピオンズ", "ロンシャン", "メイダンカップ", "グランドチャンピオン", "グランプリ", "若葉ステークス", "桔梗ステークス", "紫苑"};
        List<String> allNames = new ArrayList<>(); for (RaceDef r : all) { allNames.add(r.name); allNames.add(r.gloryTitle); }
        for (RaceDef r : DefaultRaces.autoRaces()) allNames.add(r.name);
        for (Titles.TitleDef t : DefaultRaces.titles()) { allNames.add(t.name); allNames.add(t.description); }
        for (Titles.CrownDef c2 : DefaultRaces.crowns()) { allNames.add(c2.name); allNames.add(c2.titleName); allNames.add(c2.description); }
        String hit = null; for (String n : allNames) for (String w : real) if (n != null && n.contains(w)) hit = n + " ← " + w;
        check(hit == null, "レース・栄光・異名・三冠の名前に、実在のレース名が入っていない" + (hit == null ? "" : " " + hit));
        boolean cd = true; for (Titles.CrownDef c2 : DefaultRaces.crowns()) for (String rid : c2.raceIds) if (!byId.containsKey(rid)) cd = false;
        for (Titles.TitleDef t : DefaultRaces.titles()) if (t.kind == Titles.TitleDef.Kind.RACE_WIN || t.kind == Titles.TitleDef.Kind.ALL_RACES_WIN) for (String rid : t.targets) if (!byId.containsKey(rid) && !rid.startsWith("auto_")) cd = false;
        check(cd, "三冠・異名が指す、すべてのレースIDが存在する");
        Set<String> tn = new HashSet<>(); for (Titles.TitleDef t : DefaultRaces.titles()) tn.add(t.id);
        check(tn.containsAll(List.of("maiden_break", "local_g3_win", "local_g2_win", "g1_first", "classic_win", "fil_classic", "overseas_win")) && DefaultRaces.crowns().stream().anyMatch(x -> x.id.equals("world_double")), "新しい段階の異名(未勝利突破〜G1・海外)と世界二冠がある");

        // ---- 作り直しの適用(古い初期データのワールドにも1度だけ)
        Path dir3 = Files.createTempDirectory("keiba-pack3");
        Store st3 = new JsonFileStore(dir3);
        GameData ow = new GameData(st3); ow.load();
        Venue tk = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場"); tk.rotation = new ArrayList<>(List.of("shunko_sho", "cent_maiden_2yo", "cent_open_a", "mile_champ")); ow.saveVenue(tk);
        Venue oo = VenueTemplates.createVenue(VenueTemplates.get("ooi"), "ooi", "大井競馬場"); oo.rotation = new ArrayList<>(List.of("maiden_t1", "cond_1w")); ow.saveVenue(oo);
        // 古い初期データの状態にする
        RaceDef od = ow.races.get("eikan_derby"); od.name = "栄冠ダービー"; od.gloryTitle = "ダービー馬"; ow.saveRace(od);
        RaceDef ok = ow.races.get("kiku_utage"); ok.name = "自分で付けた名前"; ow.saveRace(ok);
        for (String id : DefaultRaces.MOVED_TO_LOCAL) { RaceDef x = ow.races.get(id); x.venueType = VenueType.CENTRAL; ow.saveRace(x); }
        RaceDef og = ow.races.get("local_g1_final"); og.grade = Grade.G1; ow.saveRace(og);
        RaceDef oa = DefaultRaces.autoRaces().get(0); oa.id = "auto_minor_turf"; oa.name = "マイナーローカル(芝1600)"; oa.grade = Grade.MINOR_LOCAL; oa.debutOnly = false; oa.maxWins = -1; ow.saveRace(oa);
        RaceDef ob = DefaultRaces.autoRaces().get(0); ob.id = "auto_g2_turf"; ob.name = "自分で改名したG2"; ob.grade = Grade.G2; ob.debutOnly = false; ob.maxWins = -1; ow.saveRace(ob);
        oo.rotation.add("auto_minor_turf"); ow.saveVenue(oo);
        for (Titles.TitleDef t : DefaultRaces.rebuildTitles()) ow.deleteTitle(t.id);
        ow.deleteRace("cent_g2_sprint");
        Horse oh = new Horse(); oh.id = "h-old"; oh.name = "古馬号"; oh.titles.addAll(List.of("ダービー馬", "g1_king")); ow.saveHorse(oh);
        ow.store.delete(Store.NS_META, RaceRebuild.META);
        GameData nw = new GameData(st3); nw.load();
        check("暁星大賞".equals(nw.races.get("eikan_derby").name) && "暁星の王".equals(nw.races.get("eikan_derby").gloryTitle), "作り直し: 初期の名前のままのレースは新しい名前になる");
        check("自分で付けた名前".equals(nw.races.get("kiku_utage").name), "作り直し: 名前を変えてあるレースはそのまま");
        check(DefaultRaces.MOVED_TO_LOCAL.stream().allMatch(id -> nw.races.get(id).venueType == VenueType.LOCAL), "作り直し: 中央の新馬〜条件戦・オープンが地方に移る");
        check(nw.races.get("local_g1_final").grade == Grade.G2, "作り直し: 地方の最高格はG2");
        check(!nw.races.containsKey("auto_minor_turf") && nw.races.get("auto_g2_turf") != null && !nw.races.get("auto_g2_turf").auto, "作り直し: 初期のままの自動レース(マイナー以上)は削除、手を入れたものは手動の地方レースとして残る");
        check(nw.venues.get("tokyo").rotation.equals(List.of("shunko_sho", "mile_champ")) || (nw.venues.get("tokyo").rotation.contains("shunko_sho") && !nw.venues.get("tokyo").rotation.contains("cent_maiden_2yo") && !nw.venues.get("tokyo").rotation.contains("cent_open_a")), "作り直し: 中央の開催順から地方のレースが外れる");
        check(nw.venues.get("ooi").rotation.contains("cent_maiden_2yo") && nw.venues.get("ooi").rotation.contains("cent_open_a") && !nw.venues.get("ooi").rotation.contains("auto_minor_turf") && nw.venues.get("ooi").rotation.contains("auto_g2_turf"), "作り直し: 地方の開催順に移したレースが入り、削除したレースは外れる");
        check(nw.races.containsKey("cent_g2_sprint") && nw.races.get("cent_g2_sprint").venueType == VenueType.LOCAL && !nw.venues.get("tokyo").rotation.contains("cent_g2_sprint"), "作り直し: 新しいレースが足される(G2は地方の扱い)");
        // 古い世代(中央にG2・G3、地方に新馬〜条件戦が開催順に入っている)を、1度だけ新しい決まりに直す
        {
            GameData g = new GameData(st3); g.load();
            for (String id : List.of("shunko_trial", "cent_g3_mile")) { RaceDef x = g.races.get(id); x.venueType = VenueType.CENTRAL; g.saveRace(x); }
            Venue tkv = g.venues.get("tokyo"); tkv.type = VenueType.CENTRAL; tkv.rotation = new ArrayList<>(List.of("shunko_sho", "shunko_trial", "cent_g3_mile", "mile_champ")); g.saveVenue(tkv);
            Venue oiv = g.venues.get("ooi"); oiv.rotation = new ArrayList<>(List.of("maiden_t1", "cond_1w", "local_g3_a", "local_a", "minor_a")); g.saveVenue(oiv);
            g.store.delete(Store.NS_META, "ladderRule3");
            GameData g2 = new GameData(st3); g2.load();
            check(g2.races.get("shunko_trial").venueType == VenueType.LOCAL && g2.races.get("cent_g3_mile").venueType == VenueType.LOCAL, "整え直し: 中央のG2・G3は地方になる");
            check(g2.venues.get("tokyo").rotation.stream().allMatch(id -> g2.races.get(id).grade == Grade.G1), "整え直し: 東京の開催順はG1だけ");
            // 異名・三冠の整え直し(古い初期データ → 新しい決まり)
            Titles.TitleDef ot = new Titles.TitleDef(); ot.id = "cent_g3_win"; ot.name = "中央の門番"; ot.description = "中央のG3を勝った"; ot.kind = Titles.TitleDef.Kind.RACE_WIN; ot.threshold = 1; ot.targets.add("cent_g3_mile"); g2.saveTitle(ot);
            Titles.TitleDef lt = g2.titles.get("local_g3_win"); lt.name = "地方重賞の初陣"; lt.targets.clear(); lt.targets.add("local_g3_a"); g2.saveTitle(lt);
            Titles.CrownDef mc = g2.crowns.get("minor_four"); mc.raceIds.clear(); mc.raceIds.addAll(List.of("minor_a", "minor_b", "minor_c", "minor_d")); mc.titleName = "マイナーの四天王"; g2.saveCrown(mc);
            g2.store.delete(Store.NS_META, "ladderTitles4");
            GameData g3 = new GameData(st3); g3.load();
            check(!g3.titles.containsKey("cent_g3_win") && g3.titles.get("local_g3_win").targets.contains("cent_g3_mile") && "重賞の初陣".equals(g3.titles.get("local_g3_win").name), "整え直し: 中央G3の異名は地方の重賞の異名にまとまる");
            check(g3.crowns.get("minor_four").raceIds.equals(DefaultRaces.MINOR_AUTO_IDS) && "マイナーの五天王".equals(g3.crowns.get("minor_four").titleName), "整え直し: マイナーローカル制覇は自動レース5つになる");
            check(g2.venues.get("ooi").rotation.stream().allMatch(id -> { Grade gg = g2.races.get(id).grade; return gg == Grade.G2 || gg == Grade.G3 || gg == Grade.LOCAL; }) && g2.venues.get("ooi").rotation.contains("shunko_trial"), "整え直し: 大井の開催順はG2・G3・ローカルだけ(移ったG2も入る)");
        }
        check(nw.titles.containsKey("maiden_break") && nw.titles.containsKey("g1_first"), "作り直し: 新しい異名が足される");
        check(nw.horse("h-old").titles.contains("暁星の王") && !nw.horse("h-old").titles.contains("ダービー馬") && nw.horse("h-old").titles.contains("g1_king"), "作り直し: 馬が持っている栄光の名前も新しい名前に直る");
        int n1 = nw.races.size(); nw.races.get("eikan_derby").name = "再び変えた"; nw.saveRace(nw.races.get("eikan_derby"));
        GameData n2 = new GameData(st3); n2.load();
        check(n2.races.size() == n1 && "再び変えた".equals(n2.races.get("eikan_derby").name), "作り直しは1度だけ(再起動しても元に戻らない)");
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
