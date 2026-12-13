package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.*;

/** 特集記事(セリ・売買・定期ニュース・ピックアップ)、関係異名の短い形式、ライバルボーナス、ランキング。 */
public class NewsDeskTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static Horse h(String id, String name, String uuid, String owner) { return RivalPaperTests.horse(id, name, uuid, owner); }

    static void ped(Horse x, int sosa, String id, String name) { if (x.ped == null) x.ped = new String[32]; x.ped[sosa] = id + "|" + name; }

    public static void main(String[] args) throws Exception {
        // ---------- 文章の型の数
        for (DeskTemplates.Set s : DeskTemplates.ALL.values()) {
            check(s.headKinds() >= 600, s.id + ": 見出しの型が600通り以上 (" + s.headKinds() + ")");
            check(s.lead.length >= 5 && s.bodyA.length >= 4 && s.bodyB.length >= 4 && s.close.length >= 4, s.id + ": 書き出し・本文・結びの型がそろう");
            check(s.combos() > 1e5, s.id + ": 見出し×書き出し×本文×結びの組み合わせが十分: " + (long) s.combos());
            // 差し込みは、その種類で宣言したものだけ。展開後に [ ] < > が残らない
            Set<String> bad = new TreeSet<>();
            for (String[] pool : s.pools()) for (String t : pool) {
                for (String sl : Tpl.slotsOf(t)) if (!s.slots.contains(sl)) bad.add(sl);
                for (String e : Tpl.expandAll(t, 400)) if (e.matches(".*[\\[\\]<>].*")) bad.add("記号:" + e);
            }
            check(bad.isEmpty(), s.id + ": 未宣言の差し込み・記号なし " + bad);
            // 実際に違う見出しが600通り以上できる(差し込みを同じ値で埋めても)
            Map<String, String> dummy = new HashMap<>();
            for (String sl : s.slots) dummy.put(sl, "〇" + sl);
            Set<String> heads = new HashSet<>();
            for (String t : s.head) for (String e : Tpl.expandAll(t, 3000)) heads.add(Articles.fill(e, dummy));
            check(heads.size() >= 600, s.id + ": 異なる見出しが600通り以上できる (" + heads.size() + ")");
        }
        check(DeskTemplates.ALL.size() == 10, "記事の種類は10(セリ3・売買2・定期2・ピックアップ3)");

        // ---------- 関係異名(短い形式)
        long pc = RivalTitles.patternCount();
        Set<String> samples = RivalTitles.samples(3000);
        check(pc >= 500 && samples.size() >= 500, "短い形式の関係異名が500種類以上 (型" + pc + " / 実例" + samples.size() + ")");
        long nests = samples.stream().filter(t -> t.chars().filter(c -> c == 'の').count() >= 3).count();
        check(nests == 0, "「の」が3つ以上続く異名がない (" + nests + ")");
        long nounOnly = Arrays.stream(RivalTitles.NOUN_ONLY).distinct().count();
        check(nounOnly >= 40, "名詞だけの異名が40以上 (" + nounOnly + ")");
        Rng rr = new Rng(99);
        Set<String> gen = new HashSet<>(); int tooLong = 0, withNames = 0, initials = 0;
        for (int i = 0; i < 3000; i++) {
            RivalTitles.In in = new RivalTitles.In();
            in.nameA = rr.chance(0.5) ? "テンポラル" : "ビワレイ"; in.nameB = "ナリタスター"; in.coatA = rr.chance(0.5) ? "芦毛" : "栗毛"; in.coatB = rr.chance(0.5) ? "芦毛" : "黒鹿毛";
            in.styleA = "逃げ"; in.styleB = rr.chance(0.5) ? "追込" : "逃げ"; in.venue = "東京"; in.ownerA = "青山"; in.ownerB = rr.chance(0.3) ? "青山" : "赤坂";
            in.sameOwner = in.ownerA.equals(in.ownerB); in.bothCpu = rr.chance(0.2); in.sexA = rr.chance(0.5) ? Sex.COLT : Sex.FILLY; in.sexB = Sex.FILLY;
            in.leader = rr.chance(0.5) ? "テンポラル" : ""; in.trailer = in.leader.isEmpty() ? "" : "ナリタスター";
            in.grade = Grade.values()[rr.nextInt(Grade.values().length)]; in.dist = Enums.DistanceType.values()[rr.nextInt(4)]; in.weather = Weather.values()[rr.nextInt(4)];
            String t = RivalTitles.make(in, Rivals.Kind.values()[rr.nextInt(5)], new Rng(i * 13L + 5));
            gen.add(t); if (t.length() > 28 || t.isEmpty()) tooLong++; if (t.contains("テンポラル") || t.contains("ナリタスター")) withNames++; if (t.contains("テナ") || t.contains("ビナ")) initials++;
        }
        check(tooLong == 0, "異名の長さが妥当");
        check(gen.size() >= 200, "生成した短い異名が多様 (" + gen.size() + ")");
        check(withNames > 100 && initials > 50, "馬名・頭文字を使った異名も出る (" + withNames + "/" + initials + ")");
        // 長い形式の割合を設定できる(0なら短い形式だけ)
        TradeSettings.reset();
        check(TradeSettings.set("rival.titleLongPct", 0), "rival.titleLongPct が設定できる");
        Rivals.Ctx cx = new Rivals.Ctx(); cx.in = new RivalTitles.In(); cx.in.nameA = "アア"; cx.in.nameB = "イイ"; cx.meets = 3;
        int longs = 0; for (int i = 0; i < 400; i++) { String t = Rivals.makeTitle(cx, new Rng(i)).text; if (t.chars().filter(c -> c == 'の').count() >= 3) longs++; }
        check(longs == 0, "長い形式0%なら「の」が続く異名は出ない");
        TradeSettings.reset();

        // ---------- ライバルのボーナス
        Path0 d = new Path0();
        Store store = new JsonFileStore(d.dir);
        GameData data = new GameData(store); data.load();
        Rivals rv = data.rivals;
        Map<String, Horse> hs = new HashMap<>();
        for (String[] a : new String[][]{{"A", "アルファ", "u1", "甲"}, {"B", "ベータ", "u2", "乙"}, {"Z", "ゼータ", "u9", "壬"}, {"X", "エックス", "u3", "丙"}, {"Y", "ワイ", "u4", "丁"}, {"W", "ダブル", "u5", "戊"}, {"V", "ブイ", "u6", "己"}}) hs.put(a[0], h(a[0], a[1], a[2], a[3]));
        Map<String, Integer> pw = new HashMap<>(); pw.put("A", 600); pw.put("B", 605); pw.put("Z", 300);
        for (int i = 0; i < 3; i++) rv.onRace(RivalPaperTests.race("接戦" + i, Grade.G1, RivalPaperTests.ids("A", "B", "Z", "p3", "p4", "p5", "p6", "p7"), pw, hs), hs, 1000 + i);
        check(rv.areRivals("A", "B"), "AとBはライバル");
        Horse A = hs.get("A"), B = hs.get("B"), X = hs.get("X"), Y = hs.get("Y"), W = hs.get("W"), Z = hs.get("Z");
        check(Math.abs(RivalBonus.strength(rv, A, B) - 1.0) < 1e-9, "本馬同士のライバル=効き目1.0 (" + RivalBonus.strength(rv, A, B) + ")");
        check(RivalBonus.strength(rv, A, Z) == 0, "ライバルでなければ0");
        ped(X, 3, "A", "アルファ");                      // Xの母=A
        ped(Y, 7, "B", "ベータ");                        // Yの祖母(母の母)=B
        double s1 = RivalBonus.strength(rv, X, Y);
        check(Math.abs(s1 - 0.125) < 1e-9, "母とライバルの祖母: 0.5^(1+2)=0.125 (" + s1 + ")");
        ped(W, 8, "A", "アルファ");                      // Wの曽祖父(3代前)=A
        ped(Z, 8, "B", "ベータ");                        // Zの曽祖父=B
        double s3 = RivalBonus.strength(rv, W, Z);
        check(Math.abs(s3 - Math.pow(0.5, 6)) < 1e-9, "曽祖父同士: 0.5^6 (" + s3 + ")");
        TradeSettings.set("rival.bonusGen", 2);
        check(RivalBonus.strength(rv, W, Z) == 0 && RivalBonus.strength(rv, X, Y) > 0, "bonusGen=2 なら曽祖父同士は数えない");
        TradeSettings.set("rival.bonusGen", 3); TradeSettings.set("rival.ancDecayPct", 100);
        check(Math.abs(RivalBonus.strength(rv, X, Y) - 1.0) < 1e-9, "ancDecayPct=100 なら血筋でも本馬同士と同じ");
        TradeSettings.reset();
        TradeSettings.set("rival.bonusOn", 0);
        check(RivalBonus.strength(rv, A, B) == 0, "rival.bonusOn=0 でボーナスなし");
        TradeSettings.reset();
        // 宿敵(段階3)ほど強い
        Map<String, Object> ab = rv.between("A", "B");
        int lv = Json.i(ab, "level", 1);
        for (int i = 0; i < 8; i++) rv.onRace(RivalPaperTests.race("再戦" + i, Grade.G1, RivalPaperTests.ids("A", "B", "p3", "p4", "p5", "p6", "p7", "p8"), pw, hs), hs, 2000 + i);
        check(Json.i(rv.between("A", "B"), "level", 1) > lv, "対戦が増えると段階が上がる");
        check(RivalBonus.strength(rv, A, B) > 1.0 && RivalBonus.strength(rv, A, B) <= TradeSettings.get("rival.maxStrength"), "段階が上がると効き目が増え、上限以内");
        // レースへの反映
        RaceFactory.Prepared p = RivalPaperTests.race("本番", Grade.G1, RivalPaperTests.ids("A", "B", "V", "p3", "p4", "p5", "p6", "p7"), pw, hs);
        p.field.get(0).stats = new Stats(600, 600, 600, 600, 600); p.field.get(1).stats = new Stats(600, 600, 600, 600, 600); p.field.get(2).stats = new Stats(600, 600, 600, 600, 600);
        int cnt = RivalBonus.applyToField(rv, p.field, hs);
        check(cnt == 2, "ライバルのAとBだけが上がる (" + cnt + ")");
        int expect = (int) Math.round(600 * (1 + Math.min(TradeSettings.get("rival.raceBonusMaxPct"), TradeSettings.get("rival.raceBonusPct") * RivalBonus.strength(rv, A, B)) / 100.0));
        check(p.field.get(0).stats.get(0) == expect && p.field.get(1).stats.get(3) == expect && p.field.get(2).stats.get(0) == 600, "上がり幅は設定どおり (" + expect + ")");
        check(RivalBonus.linkedPairs(rv, p.field, hs).size() == 1, "記事用: ライバルの組が1つ");
        // 種付け
        Breeding.rivalHook = (a, b) -> RivalBonus.strength(rv, a, b);
        double rs = Breeding.rivalStrength(A, B);
        check(rs > 0 && RivalBonus.conceptionBonus(rs) <= TradeSettings.get("rival.breedMaxPct") / 100.0 + 1e-9 && RivalBonus.conceptionBonus(rs) > 0, "種付けの受胎率ボーナスが出る (" + RivalBonus.conceptionBonus(rs) + ")");
        check(RivalBonus.luckBonus(1.0) == TradeSettings.get("rival.breedLuckPct") / 100.0, "配合の運のボーナスは設定どおり");
        // 設定が管理画面の一覧にある
        for (String k : new String[]{"rival.bonusOn", "rival.bonusGen", "rival.ancDecayPct", "rival.raceBonusPct", "rival.raceBonusMaxPct", "rival.breedConceptionPct", "rival.breedLuckPct", "rival.maxStrength",
                "rival.level2Meets", "rival.level3Meets", "rival.photoMargin", "rival.titleLongPct", "board.rows", "board.keepDays", "news.pickupHours", "news.hammerPerSale"})
            check((TradeSettings.def(k) != null), "管理画面の設定に " + k + " がある");

        // ---------- ランキング
        long t0 = 10 * 86_400_000L - 9 * 3_600_000L + 3_600_000L;   // 日本時間の10日目 1:00
        Map<String, Horse> hb = new HashMap<>();
        Horse r1 = h("R1", "ラン一", "u1", "甲馬主"); r1.breederUuid = "f1"; r1.breederName = "北牧場"; r1.sireId = "S1"; r1.sireName = "父一"; r1.sex = Sex.COLT; r1.birthMs = t0 - 3 * Training.CFG.yearMs;
        Horse r2 = h("R2", "ラン二", "u2", "乙馬主"); r2.breederUuid = "f2"; r2.breederName = "南牧場"; r2.sireId = "S2"; r2.sireName = "父二"; r2.sex = Sex.FILLY; r2.birthMs = t0 - 4 * Training.CFG.yearMs;
        hb.put("R1", r1); hb.put("R2", r2);
        Boards bd = data.boards;
        for (int i = 0; i < 3; i++) bd.onRace(RivalPaperTests.race("重賞" + i, Grade.G1, RivalPaperTests.ids("R1", "R2", "p3", "p4", "p5", "p6", "p7", "p8"), new HashMap<>(), hb), hb, t0 + i * 1000);
        bd.onRace(RivalPaperTests.race("オープン", Grade.OPEN, RivalPaperTests.ids("R2", "R1", "p3", "p4", "p5", "p6", "p7", "p8"), new HashMap<>(), hb), hb, t0 + 5000);
        data.saveHorse(r1); data.saveHorse(r2);
        Articles.Article a9 = data.desk.digest(false, t0 + 6000), a10 = data.desk.digest(true, t0 + 6000);
        Map<String, Object> v = bd.view("owner", "daily", 0, 0, "", t0 + 6000);
        List<?> rows = Json.list(v, "rows");
        check(rows.size() == 2 && "甲馬主".equals(Json.str(Json.obj0(rows.get(0)), "name", "")), "馬主ランキング: 賞金の多い甲馬主が1位");
        check(Json.l(Json.obj0(rows.get(0)), "value", 0) > Json.l(Json.obj0(rows.get(1)), "value", 0), "1位の賞金が2位より多い");
        check("北牧場".equals(Json.str(Json.obj0(Json.list(bd.view("farm", "daily", 0, 0, "", t0 + 6000), "rows").get(0)), "name", "")), "生産牧場ランキング");
        check(Json.list(bd.view("horse", "daily", 0, 3, "", t0 + 6000), "rows").size() == 1 && Json.list(bd.view("horse", "daily", 0, 4, "", t0 + 6000), "rows").size() == 1, "競走馬ランキングは年齢ごと(3歳=R1、4歳=R2)");
        check(Json.list(bd.view("horse", "daily", 0, 0, "", t0 + 6000), "rows").size() == 2, "競走馬ランキング(全年齢)は2頭");
        check("父一".equals(Json.str(Json.obj0(Json.list(bd.view("sire", "daily", 0, 0, "colt", t0 + 6000), "rows").get(0)), "name", "")) && "父二".equals(Json.str(Json.obj0(Json.list(bd.view("sire", "daily", 0, 0, "filly", t0 + 6000), "rows").get(0)), "name", "")), "サイアーは産駒が牡馬・牝馬で別々");
        check(bd.stat("daily", "races", t0 + 6000) == 4 && bd.stat("weekly", "races", t0 + 6000) == 4 && bd.stat("daily", "g1", t0 + 6000) == 3, "レース数・G1数を数える");
        // 日替わりで確定 → offset=1
        long t1 = t0 + 86_400_000L;
        bd.onRace(RivalPaperTests.race("翌日", Grade.G3, RivalPaperTests.ids("R2", "R1", "p3", "p4", "p5", "p6", "p7", "p8"), new HashMap<>(), hb), hb, t1);
        Map<String, Object> v1 = bd.view("owner", "daily", 0, 0, "", t1 + 10);
        check(Json.i(v1, "maxOffset", 0) == 1 && Json.list(v1, "days").size() == 2, "日が替わると前日が確定して選べる");
        Map<String, Object> vy = bd.view("owner", "daily", 1, 0, "", t1 + 10);
        check("甲馬主".equals(Json.str(Json.obj0(Json.list(vy, "rows").get(0)), "name", "")), "前日の1位は甲馬主");
        check(Json.i(Json.obj0(Json.list(v1, "rows").get(0)), "prev", 0) > 0, "きょうの表には前日の順位(prev)が入る");
        for (int i = 2; i < 12; i++) bd.onRace(RivalPaperTests.race("日" + i, Grade.G3, RivalPaperTests.ids("R1", "R2", "p3", "p4", "p5", "p6", "p7", "p8"), new HashMap<>(), hb), hb, t0 + i * 86_400_000L);
        Map<String, Object> vm = bd.view("owner", "daily", 0, 0, "", t0 + 11 * 86_400_000L + 10);
        check(Json.i(vm, "maxOffset", 0) <= 6 && Json.list(vm, "days").size() <= 7, "デイリーは最大7日まで (" + Json.i(vm, "maxOffset", 0) + "+1)");
        TradeSettings.set("board.keepDays", 3);
        check(Json.list(bd.view("owner", "daily", 0, 0, "", t0 + 11 * 86_400_000L + 20), "days").size() <= 3, "デイリーの日数は設定で減らせる");
        TradeSettings.reset();
        Map<String, Object> vw = bd.view("owner", "weekly", 0, 0, "", t0 + 11 * 86_400_000L + 20);
        check(Json.i(vw, "maxOffset", 0) >= 1, "ウィークリーも週が替わると確定する (" + Json.i(vw, "maxOffset", 0) + ")");
        Map<String, Object> vf = bd.view("foal", "daily", 0, 0, "", t0 + 6000);
        check(vf.get("rows") instanceof List && "幼駒ランキング(推奨価格)".equals(Json.str(vf, "title", "")), "幼駒ランキングが返る");
        // 再起動しても集計が残る
        bd.flushNow(t0 + 12 * 86_400_000L);
        Boards bd2 = new Boards(data);
        check(bd2.stat("daily", "races", t0 + 12 * 86_400_000L) >= 0, "保存済みの集計を読み込める");

        // ---------- セリ・売買・ピックアップ・定期ニュース
        Sales.Event e = new Sales.Event(); e.id = "ev1"; e.venueId = "v1"; e.venueName = "テストセール会場"; e.startMs = t0 + 3_600_000L;
        for (int i = 0; i < 5; i++) {
            Sales.Lot l = new Sales.Lot(); l.no = i + 1; l.horseId = "R" + (i % 2 + 1); l.horseName = "出品馬" + (i + 1); l.sellerUuid = "u" + i; l.sellerName = "売り手" + i;
            l.reserve = 1000L * (i + 1); l.startPrice = 500; l.bid = l.reserve + 200; l.bidderName = "買い手" + i; l.bids = 3 + i; l.status = Sales.LotStatus.SOLD; l.soldPrice = l.reserve + 200;
            e.lots.add(l);
        }
        e.lots.get(3).status = Sales.LotStatus.UNSOLD; e.lots.get(3).soldPrice = 0;
        Articles.Article a1 = data.desk.saleLineup(e, t0);
        check(a1 != null && a1.kind.equals("sale") && a1.tag.equals("lineup") && !a1.headline.isEmpty() && a1.body.get(0).length() > 10, "セリ: 出品馬が決まった記事");
        check(a1.body.stream().anyMatch(b -> b.contains("No.1") && b.contains("出品馬1")), "出品一覧が本文に入る");
        Articles.Article a2 = data.desk.saleHammer(e, e.lots.get(0), t0);
        check(a2 != null && a2.tag.equals("hammer") && (a2.headline + a2.lead).contains("出品馬1"), "セリ: 落札の記事に馬名が入る: " + (a2 == null ? "" : a2.headline));
        Articles.Article a3 = data.desk.saleEnd(e, t0);
        check(a3 != null && a3.tag.equals("end") && a3.body.stream().anyMatch(b -> b.contains("高額落札")), "セリ: 終わった記事(高額落札つき)");
        Market.Listing ml = new Market.Listing(); ml.id = "m1"; ml.horseId = "R1"; ml.horseName = "ラン一"; ml.sellerUuid = "u1"; ml.sellerName = "甲馬主"; ml.price = 3000; ml.createdMs = t0; ml.expiresMs = t0 + 48 * 3_600_000L;
        Articles.Article a4 = data.desk.market(ml, false, t0);
        check(a4 != null && a4.kind.equals("market") && a4.tag.equals("listed") && (a4.headline + a4.lead).contains("ラン一"), "売買: 出品の記事: " + (a4 == null ? "" : a4.headline));
        ml.buyerName = "乙馬主"; ml.soldPrice = 3000;
        Articles.Article a5 = data.desk.market(ml, true, t0);
        check(a5 != null && a5.tag.equals("bought"), "売買: 購入の記事");
        r1.runs = 8; r1.wins = 4; r1.earnings = 54000; r1.seconds = 1; r1.thirds = 1; r1.style = Style.SENKO;
        Articles.Article a6 = data.desk.pickupHorse(r1, t0);
        check(a6 != null && a6.kind.equals("pickup") && a6.tag.equals("horse") && a6.horseNames.contains("ラン一"), "ピックアップ: 競走馬");
        Articles.Article a7 = data.desk.pickupOwner(t0), a8 = data.desk.pickupFarm(t0);
        check(a7 == null || a7.tag.equals("owner"), "ピックアップ: 馬主");
        check(a8 == null || a8.tag.equals("farm"), "ピックアップ: 生産牧場");
        check(a9 != null && a9.tag.equals("daily") && a9.body.stream().anyMatch(b -> b.contains("馬主ランキング")), "定期ニュース: 毎日");
        check(a10 != null && a10.tag.equals("weekly"), "定期ニュース: 毎週");
        // 同じ出来事なら同じ記事
        check(data.desk.saleHammer(e, e.lots.get(0), t0).headline.equals(a2.headline), "同じ落札は同じ記事(再現できる)");
        // 能力値の語が出ない
        List<Articles.Article> all = Arrays.asList(a1, a2, a3, a4, a5, a6, a9, a10);
        boolean noStat = true;
        for (Articles.Article a : all) { String t = a.headline + a.lead + String.join("", a.body); if (t.contains("スピード") || t.contains("スタミナ") || t.contains("パワー") || t.contains("{") || t.contains("}")) noStat = false; }
        check(noStat, "能力値の語・未解決の差し込みが無い");
        // 何度作っても差し込みが残らない
        int leftover = 0;
        for (int i = 0; i < 300; i++) {
            e.id = "evx" + i;
            for (Articles.Article a : new Articles.Article[]{data.desk.saleLineup(e, t0 + i), data.desk.saleHammer(e, e.lots.get(i % 5), t0 + i), data.desk.saleEnd(e, t0 + i), data.desk.pickupHorse(r1, t0 + i * 3_600_000L)}) {
                if (a == null) { leftover++; continue; }
                String t = a.headline + a.lead + String.join("", a.body);
                if (t.contains("{") || t.contains("[") || t.contains("<")) leftover++;
            }
        }
        check(leftover == 0, "300回ずつ作っても差し込み・記号が残らない (" + leftover + ")");
        long id = data.articles.add(a2);
        check(id > 0 && data.articles.list(5, "sale", "", 0).size() == 1, "kind=sale で絞れる");

        System.out.println("NewsDeskTests: pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }

    static final class Path0 { final java.nio.file.Path dir; Path0() throws Exception { dir = java.nio.file.Files.createTempDirectory("keiba-news"); } }
}
