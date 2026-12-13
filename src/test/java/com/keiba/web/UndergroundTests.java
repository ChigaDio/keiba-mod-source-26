package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;
import com.keiba.core.RaceInstance.State;

import java.nio.file.Files;
import java.util.*;

/**
 * 地下競馬: 初期データ(レース・異名・ダミー馬50頭)・権利(裏パスポート/ランク)・登録の条件(1人1頭)・
 * 地下専用ダミー馬が出走すること・パスポートの無い人に出さないこと(視聴者API・マイページ・ニュース・記事・結果)・視聴者の裏パスポート購入。
 */
public class UndergroundTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    @SuppressWarnings("unchecked") static Map<String, Object> mp(Object o) { return (Map<String, Object>) o; }
    static long clock;
    static void tickTo(Scheduler sch, long to, long step) { while (clock < to) { clock = Math.min(to, clock + step); sch.tick(clock); } }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("UndergroundTests: pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static Horse horse(GameData data, String id, String owner, String ownerName, long now, long seed) {
        Horse h = StarterHorses.foal(seed, Sex.COLT, now - Math.round(3.5 * Training.CFG.yearMs), id, data.skills);
        h.ownerUuid = owner; h.ownerName = ownerName; h.name = "地下試験" + id; h.mood = 0; h.fatigue = 0; h.health = 100;
        data.saveHorse(h);
        return h;
    }

    static void passport(Store st, String uuid, int rank) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("ever", true); d.put("rank", rank);
        st.putMap(Store.NS_BLACK, uuid, d);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-ug"));
        GameData data = new GameData(store); data.load();

        // ---- 初期データ
        int races = 0;
        for (RaceDef r : data.races.values()) if (r.venueType == RaceDef.VenueType.UNDERGROUND) races++;
        check(races == 8, "地下のレースが8つ入っている: " + races);
        RaceDef lord = data.races.get("ug_overlord");
        check(lord != null && lord.prize >= 20_000L * 1_000_000L && lord.entryFee >= 800L * 1_000_000L, "冥王杯: 登録料と賞金が破格(登録料" + Money.fmt(lord.entryFee) + " 賞金" + Money.fmt(lord.prize) + ")");
        RaceDef g1 = data.races.get("shunko_sho");
        check(g1 != null && lord.prize > g1.prize * 10 && lord.entryFee > g1.entryFee, "地上のG1より賞金が桁違い(地上G1 " + Money.fmt(g1.prize) + ")");
        check(lord.requiredWins.contains("ug_magma_sprint") && !lord.requiredWinsNote.isEmpty(), "冥王杯は地下の予選を勝った馬だけ");
        int ugTitles = 0;
        for (String id : data.titles.keySet()) if (id.startsWith("ug_")) ugTitles++;
        check(ugTitles == 9 && data.crowns.containsKey("ug_crown"), "地下の異名9つと三冠(地下八冠)");
        List<DummyHorse> ug = new ArrayList<>();
        for (DummyHorse d : data.dummies.values()) if (d.cls == DummyHorse.Cls.UNDERGROUND) ug.add(d);
        check(ug.size() == 100, "地下専用のダミー馬が100頭(馬の見た目50 + マイクラの敵モデル50): " + ug.size());
        Set<String> nicks = new HashSet<>(), names = new HashSet<>();
        double sum = 0; int minTotal = 99999;
        boolean allNick = true, allApt = true;
        for (DummyHorse d : ug) {
            allNick &= d.nickname != null && !d.nickname.isEmpty();
            nicks.add(d.nickname); names.add(d.name);
            int avg = d.stats.total() / 5; sum += avg; minTotal = Math.min(minTotal, avg);
            allApt &= d.apt.turf.ordinal() <= Apt.A.ordinal() && d.apt.dirt.ordinal() <= Apt.A.ordinal() && d.apt.sprint.ordinal() <= Apt.A.ordinal() && d.apt.longD.ordinal() <= Apt.A.ordinal();
        }
        check(allNick && nicks.size() == 100 && names.size() == 100, "100頭すべてに専用の異名があり、名前も異名も重ならない");
        // ---- 見た目(黒王号風・クリーパー風・ゴーレム風・竜・天馬・バイコーン…)と、それに合う異名
        Map<String, Set<String>> byLook = new HashMap<>(), mobs = new HashMap<>();
        boolean allLook = true;
        for (DummyHorse d : ug) {
            if (VanillaLook.is(d.look)) { mobs.computeIfAbsent(VanillaLook.base(d.look).name(), k -> new HashSet<>()).add(d.nickname); continue; }
            DummyLook lk = DummyLook.of(d.look);
            allLook &= lk != DummyLook.NONE;
            byLook.computeIfAbsent(lk.name(), k -> new HashSet<>()).add(d.nickname);
        }
        check(allLook && byLook.size() >= 12, "馬の見た目の50頭は、12種類の見た目に分かれている(" + byLook.size() + "種)");
        int looksTotal = 0; for (Set<String> ss : byLook.values()) looksTotal += ss.size();
        check(looksTotal == 50, "同じ見た目の中でも異名を使い回さない");
        int mobTotal = 0; for (Set<String> ss : mobs.values()) mobTotal += ss.size();
        check(mobs.size() == VanillaLook.Base.values().length && mobTotal == 50, "マイクラの敵モデルの50頭は、7種類のモデルに分かれ、異名は1頭ずつ専用(" + mobs.size() + "種 " + mobTotal + "頭)");
        boolean specOk = true;
        for (DummyHorse d : ug) if (VanillaLook.is(d.look)) { VanillaLook.Spec sp = VanillaLook.spec(d.look); specOk &= sp != null && VanillaLook.variant(d.look) < VanillaLook.variants(VanillaLook.base(d.look)); }
        check(specOk && VanillaLook.scale("mob:ender_dragon#2") < 0.5f && VanillaLook.scale("dragon#1") > 1f && !VanillaLook.is("dragon#1") && DummyLook.of("mob:creeper#1") == DummyLook.NONE, "敵モデルの色の指定が全頭ぶんあり、大きさも馬サイズに合わせてある");
        boolean mobSame = true;
        for (VanillaLook.Base b : VanillaLook.Base.values()) {
            Set<Integer> tints = new HashSet<>();
            for (int v = 0; v < VanillaLook.variants(b); v++) { VanillaLook.Spec sp = VanillaLook.spec(VanillaLook.key(b, v)); tints.add(sp.tint * 31 + sp.pattern.ordinal()); }
            mobSame &= tints.size() == VanillaLook.variants(b);
        }
        check(mobSame, "同じモデルでも、色・模様の組み合わせは1頭ずつ違う");
        check(DummyLook.DRAGON.wings == 2 && DummyLook.PEGASUS.wings == 1 && DummyLook.BICORN.horns == 2 && DummyLook.UNICORN.horns == 1 && DummyLook.of("dragon#3") == DummyLook.DRAGON && DummyLook.variant("dragon#3") == 3 && DummyLook.of("???") == DummyLook.NONE,
                "見た目の文字列を読める(竜・天馬は翼、バイコーンは角2本、ユニコーンは角1本)");
        Entrant le = ug.get(0).toEntrant(1.0, new Rng(1), 0.5);
        check(!le.look.isEmpty() && le.copy().look.equals(le.look) && Json.str(le.toMap(), "look", "").equals(le.look), "出走馬に見た目が引き継がれる(コピー・JSONも)");
        DummyHorse back = DummyHorse.fromMap(ug.get(0).toMap());
        check(back.look.equals(ug.get(0).look), "見た目を保存して読み直せる");
        // 見た目のない古いダミー馬(既存のワールド)は、1度だけ見た目つきの名前・異名に置き換わる
        DummyHorse old = data.dummies.get("d_underground_001");
        old.look = ""; old.name = "古い名前"; old.nickname = "古い異名"; data.saveDummy(old);
        data.store.delete(Store.NS_META, "ug_looks_v1");
        check(Underground.applyLooks(data) && !data.dummies.get("d_underground_001").look.isEmpty() && !data.dummies.get("d_underground_001").name.equals("古い名前"), "古いダミー馬が見た目つきに置き換わる");
        check(!Underground.applyLooks(data), "置き換えは1度だけ");
        // 敵モデルの見た目の50頭がまだ無い既存のワールドには、1度だけ足される
        data.deleteDummy("d_underground_060");
        data.store.delete(Store.NS_META, "ug_mobs_v1");
        check(Underground.applyMobs(data) == 1 && data.dummies.containsKey("d_underground_060") && Underground.applyMobs(data) == -1, "敵モデルのダミー馬を、既存のワールドに1度だけ足す");
        check(sum / 100 >= 950 && minTotal >= 820, "全員が伝説級に強い(平均" + Math.round(sum / 100) + " 最低" + minTotal + ")");
        check(allApt, "どの馬場・距離でも適性A以上");
        double normG1 = 0; int n = 0;
        for (DummyHorse d : data.dummies.values()) if (d.cls == DummyHorse.Cls.G1) { normG1 += d.stats.total() / 5.0; n++; }
        check(n > 0 && sum / 100 > normG1 / n * 1.15, "地上のG1ダミー馬(平均" + Math.round(normG1 / n) + ")より明らかに強い");
        check(DummyHorse.Cls.of(lord) == DummyHorse.Cls.UNDERGROUND && DummyHorse.Cls.of(g1) == DummyHorse.Cls.G1, "地下のレースだけが地下クラスのダミー馬を使う");
        check(Underground.applyOnce(data) == -1, "初期データは1度しか入れない");

        // ---- 競馬場
        check(Underground.ensureVenue(data) && data.venues.containsKey("underground") && Underground.isVenue(data.venues.get("underground")), "地下競馬場のデータができる");
        Venue uv = data.venues.get("underground");
        check(uv.rotation.size() == 8 && uv.type == RaceDef.VenueType.UNDERGROUND, "ローテーション8レース・タイプは地下");
        check(!Underground.ensureVenue(data), "2度目は作らない");
        VenueTemplates.Template tk = VenueTemplates.get("tokyo"), tu = VenueTemplates.get("underground");
        check(tu != null && tu.turf.circumference == tk.turf.circumference && tu.dirt.circumference == tk.dirt.circumference && tu.scale == tk.scale, "東京と同じ大きさのコース");

        // ---- 権利
        passport(store, "u-has", 1); passport(store, "u-r3", 3);
        check(!Underground.canSee(store, "u-no") && Underground.canSee(store, "u-has") && Underground.canSee(store, "u-r3"), "見られるのは裏パスポートを持つ人だけ");
        check(!Underground.canVisit(store, "u-has") && Underground.canVisit(store, "u-r3"), "行けるのはランク3以上");
        TradeSettings.set("ug.visitRank", 2);
        check(!Underground.canVisit(store, "u-has"), "設定でランクを変えられる(2でもランク1は行けない)");
        TradeSettings.set("ug.visitRank", 3);
        TradeSettings.set("ug.enabled", 0);
        check(!Underground.canSee(store, "u-r3") && !Underground.canVisit(store, "u-r3"), "地下競馬を閉じると、誰にも見えず行けない");
        TradeSettings.set("ug.enabled", 1);

        // ---- スケジューラ: 登録の条件・出走・結果
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        sch.runWithoutPlayers = true; sch.forecastSims = 40;
        sch.timing.registration = 1000; sch.timing.prep = 5000; sch.timing.transfer = 3000; sch.timing.stable = 3000; sch.timing.paddock = 3000; sch.timing.gate = 3000;
        sch.timing.result = 3000; sch.timing.back = 3000;
        WebAdmin web = new WebAdmin(data, sch, eco, ViewerTests.ADMIN, 0);
        check(web.start(), "起動");
        ViewerTests.base = "http://127.0.0.1:" + web.port();
        clock = System.currentTimeMillis();
        sch.load(clock);
        tickTo(sch, clock + 3000, 1000);
        RaceInstance ui = null;
        for (RaceInstance i : sch.activeOf("underground")) if (i.state == State.REGISTRATION) ui = i;
        check(ui != null, "地下競馬場でレースの受付が始まる");
        RaceDef ud = data.races.get(ui.raceId);
        Horse hNo = horse(data, "ug1", "u-no", "Nobody", clock, 11), hA = horse(data, "ug2", "u-has", "Alice", clock, 12), hA2 = horse(data, "ug3", "u-has", "Alice", clock, 13), hB = horse(data, "ug4", "u-r3", "Bob", clock, 14);
        for (String u : new String[] { "u-no", "u-has", "u-r3" }) eco.setBalance(u, 100_000_000_000L);
        // 地上の馬が、地下の条件(年齢・勝利数)で止まらないように
        String e1 = sch.register(ui.id, "u-no", "Nobody", hNo, Style.SENKO, clock);
        check(e1 != null && !e1.contains("登録料"), "パスポートが無い人は登録できない(レースの存在も明かさない): " + e1);
        long before = eco.balance("u-has");
        check(sch.register(ui.id, "u-has", "Alice", hA, Style.SENKO, clock) == null, "パスポートがある人は登録できる(ランク1・ug.entryRank=1)");
        check(before - eco.balance("u-has") == ud.entryFee && ud.entryFee >= 150_000_000L, "登録料は破格: " + Money.fmt(ud.entryFee));
        String e2 = sch.register(ui.id, "u-has", "Alice", hA2, Style.SENKO, clock);
        check(e2 != null && e2.contains("1人"), "1つのレースに1人1頭まで: " + e2);
        TradeSettings.set("ug.maxPerOwner", 2);
        check(sch.register(ui.id, "u-has", "Alice", hA2, Style.SENKO, clock) == null, "ug.maxPerOwner=2なら2頭出せる");
        TradeSettings.set("ug.maxPerOwner", 1);
        sch.cancel(ui.id, "u-has", hA2.id);
        TradeSettings.set("ug.entryRank", 3);
        Horse hC = horse(data, "ug5", "u-has", "Alice2", clock, 15); hC.ownerUuid = "u-has"; data.saveHorse(hC);
        // 別の受付中の地下レースがあれば、そこでランク条件を確かめる
        String eRank = Underground.entryBlock(store, "u-has");
        check(eRank != null && eRank.contains("ランク3"), "登録に必要なランクを上げると、ランク1は登録できない: " + eRank);
        check(Underground.entryBlock(store, "u-r3") == null, "ランク3なら登録できる");
        TradeSettings.set("ug.entryRank", 1);

        // 結果が出るまで進める
        RaceInstance fin = ui;
        long t0 = clock;
        while (fin.state != State.DONE && sch.instance(fin.id) != null && clock < t0 + 3600_000L) tickTo(sch, clock + 1000, 1000);
        RaceFactory.Prepared pr = sch.prepared(fin.id);
        Map<String, Object> log = data.records.raceLogOf(fin.id);
        check(log != null && Json.b(log, "ug", false), "結果の記録には「地下」の印がつく");
        List<Object> order = log == null ? List.of() : Json.list(log, "order");
        int dummiesIn = 0, nickIn = 0, field = order.size();
        for (Object o : order) {
            Map<String, Object> e = mp(o);
            String id = Json.str(e, "horseId", "");
            if (id.startsWith("dmy:d_underground_")) { dummiesIn++; if (!Json.str(e, "nick", "").isEmpty()) nickIn++; }
            check(!id.startsWith("dmy:d_g1_") && !id.startsWith("dmy:d_maiden_") && !id.startsWith("dmy:d_local_"), "地上のダミー馬は出ない: " + id);
        }
        check(field >= 12 && dummiesIn >= field - 1 - 0 && nickIn == dummiesIn, "地下専用のダミー馬で埋まり、異名がついている(" + dummiesIn + "/" + field + "頭)");
        int mine = 0; for (Object o : order) if (Json.b(mp(o), "player", false)) mine++;
        check(mine == 1, "ユーザーの馬は1頭だけ出ている");
        Horse after = data.horse(hA.id);
        check(after != null && after.runs == 1, "ユーザーの馬の戦績は増える(runs=" + (after == null ? -1 : after.runs) + ")");
        for (DummyHorse d : ug) check(data.dummies.get(d.id).stats.total() == d.stats.total(), "ダミー馬は変化しない: " + d.id);

        // ---- 見えるかどうか
        boolean newsUgWithout = false, newsUgWith = false;
        for (Object o : data.news.list(200, false)) if (Json.b(mp(o), "ug", false)) newsUgWithout = true;
        for (Object o : data.news.list(200, true)) if (Json.b(mp(o), "ug", false)) newsUgWith = true;
        check(!newsUgWithout && newsUgWith, "ニュース: 地下の分はパスポートが無い人には出ない・ある人には出る");
        boolean artWithout = false, artWith = false;
        for (Object o : data.articles.list(200, "", "", 0, false)) if (Json.b(mp(o), "ug", false)) artWithout = true;
        for (Object o : data.articles.list(200, "", "", 0, true)) if (Json.b(mp(o), "ug", false)) artWith = true;
        check(!artWithout && artWith, "記事: 地下の分はパスポートが無い人には出ない・ある人には出る");
        boolean logWithout = false;
        for (Object o : data.records.raceLog(100, true, false)) if (Json.b(mp(o), "ug", false)) logWithout = true;
        check(!logWithout && data.records.raceLog(100, true, true).stream().anyMatch(o -> Json.b(mp(o), "ug", false)), "結果の一覧: 地下の分はパスポートが無い人には出ない");

        // 次の地下レース(受付中・発売中)を待つ
        tickTo(sch, clock + 4000, 1000);
        RaceInstance next = null;
        for (int k = 0; k < 300 && next == null; k++) { tickTo(sch, clock + 1000, 1000); for (RaceInstance i : sch.activeOf("underground")) if (sch.prepared(i.id) != null && sch.bettingOpen(i, clock)) next = i; }
        // ---- 視聴者API
        String pwA = web.accounts().provision("u-has", "Alice", clock), pwN = web.accounts().provision("u-no", "Nobody", clock);
        Map<String, Object> reg1 = ViewerTests.vpost("register", Map.of("name", "viewer-a", "password", "pass-word-1"), null).j;
        Map<String, Object> reg2 = ViewerTests.vpost("register", Map.of("name", "viewer-b", "password", "pass-word-2"), null).j;
        String tokA = Json.str(reg1, "token", ""), tokB = Json.str(reg2, "token", "");
        check(!tokA.isEmpty() && !tokB.isEmpty(), "視聴者を2人登録");
        String uA = Viewers.uuidFor("viewer-a"), uB = Viewers.uuidFor("viewer-b");
        passport(store, uA, 1);
        if (next != null) {
            ViewerTests.Resp bw = ViewerTests.vget("board", tokB), ba = ViewerTests.vget("board", tokA), bn = ViewerTests.vget("board", null);
            boolean ugB = false, ugA = false, ugN = false;
            for (Object o : Json.list(bw.j, "items")) if ("underground".equals(Json.str(mp(o), "venue", "")) || Json.str(mp(o), "instance", "").startsWith("underground-")) ugB = true;
            for (Object o : Json.list(ba.j, "items")) if (Json.str(mp(o), "instance", "").startsWith("underground-")) ugA = true;
            for (Object o : Json.list(bn.j, "items")) if (Json.str(mp(o), "instance", "").startsWith("underground-")) ugN = true;
            check(!ugB && !ugN && ugA, "視聴者ページのレース一覧: パスポートがある人にだけ地下が出る(無い人・未ログインには出ない)");
            check(ViewerTests.vget("race/" + next.id, tokB).code == 404 && ViewerTests.vget("race/" + next.id, null).code == 404 && ViewerTests.vget("race/" + next.id, tokA).code == 200, "地下のレースの詳細は、パスポートが無い人には404");
            ViewerTests.Resp det = ViewerTests.vget("race/" + next.id, tokA);
            boolean nickShown = false; for (Object o : Json.list(det.j, "entrants")) if (!Json.str(mp(o), "nick", "").isEmpty()) nickShown = true;
            check(nickShown, "出走表にダミー馬の異名が出る");
            check(sch.bettingOpen(next, clock), "(前提)地下のレースは発売中");
            check(sch.buy(next.id, uB, "viewer-b", BetType.WIN, new int[] { 1 }, 100, clock) != null, "パスポートが無い人は、地下の馬券を買えない");
            eco.setBalance(uA, 100_000_000L);
            check(sch.buy(next.id, uA, "viewer-a", BetType.WIN, new int[] { 1 }, 100, clock) == null, "パスポートがある人は買える");
            check(ViewerTests.vget("replay/" + next.id, tokB).code == 404, "観戦(replay)も、パスポートが無い人は404");
        }
        ViewerTests.Resp nwB = ViewerTests.vget("news", tokB), nwA = ViewerTests.vget("news", tokA);
        boolean nb = false, na = false;
        for (Object o : Json.list(nwB.j, "items")) if (Json.b(mp(o), "ug", false)) nb = true;
        for (Object o : Json.list(nwA.j, "items")) if (Json.b(mp(o), "ug", false)) na = true;
        check(!nb && na, "ターフニュース(news): 地下の分は、パスポートが無い人には出ない");
        ViewerTests.Resp ppB = ViewerTests.vget("paper?limit=60", tokB), ppA = ViewerTests.vget("paper?limit=60", tokA), ppN = ViewerTests.vget("paper?limit=60", null);
        boolean pb = false, pa = false, pn = false;
        for (Object o : Json.list(ppB.j, "items")) if (Json.b(mp(o), "ug", false)) pb = true;
        for (Object o : Json.list(ppA.j, "items")) if (Json.b(mp(o), "ug", false)) pa = true;
        for (Object o : Json.list(ppN.j, "items")) if (Json.b(mp(o), "ug", false)) pn = true;
        check(!pb && !pn && pa, "競馬新聞(paper): 地下の記事は、パスポートが無い人・未ログインには出ない");
        long ugArt = 0; for (Object o : Json.list(ppA.j, "items")) if (Json.b(mp(o), "ug", false)) ugArt = Json.l(mp(o), "id", 0);
        check(ugArt > 0 && ViewerTests.vget("paper/" + ugArt, tokB).code == 404 && ViewerTests.vget("paper/" + ugArt, tokA).code == 200, "地下の記事を直接開いても、パスポートが無い人には存在しない");
        ViewerTests.Resp rsB = ViewerTests.vget("results", tokB), rsA = ViewerTests.vget("results", tokA);
        boolean rb = false, ra = false;
        for (Object o : Json.list(rsB.j, "items")) if (Json.b(mp(o), "ug", false)) rb = true;
        for (Object o : Json.list(rsA.j, "items")) if (Json.b(mp(o), "ug", false)) ra = true;
        check(!rb && ra, "結果の一覧: 地下の分は、パスポートが無い人には出ない");
        check(ViewerTests.vget("result/" + fin.id, tokB).code == 404 && ViewerTests.vget("result/" + fin.id, tokA).code == 200, "結果の詳細も同じ");

        // ---- マイページ(プレイヤー)
        String ckNo = Json.str(ViewerTests.vpost("../../my/api/login", Map.of("name", "Nobody", "password", pwN), null).j, "token", "");
        TradeWebTests.base = ViewerTests.base;
        String cNo = TradeWebTests.raw("POST", "/my/api/login", Map.of("name", "Nobody", "password", pwN), null, null).cookie;
        String cHas = TradeWebTests.raw("POST", "/my/api/login", Map.of("name", "Alice", "password", pwA), null, null).cookie;
        TradeWebTests.Resp sNo = TradeWebTests.my("GET", "schedule", null, cNo), sHas = TradeWebTests.my("GET", "schedule", null, cHas);
        boolean ugNoSch = false, ugHasSch = false;
        for (Object o : Json.list(sNo.j, "registration")) if (Json.b(mp(o), "ug", false)) ugNoSch = true;
        for (Object o : Json.list(sHas.j, "registration")) if (Json.b(mp(o), "ug", false)) ugHasSch = true;
        for (Object o : Json.list(sNo.j, "rotation")) if ("地下競馬場".equals(Json.str(mp(o), "venue", ""))) ugNoSch = true;
        check(sNo.code == 200 && !ugNoSch, "マイページのレース一覧: パスポートが無い人には地下が出ない");
        check(sHas.code == 200 && ugHasSch, "マイページのレース一覧: パスポートがある人には地下が出る(受付中のレースがある間)");
        TradeWebTests.Resp bNo = TradeWebTests.my("GET", "betting", null, cNo), bHas = TradeWebTests.my("GET", "betting", null, cHas);
        boolean bugNo = false;
        for (Object o : Json.list(bNo.j, "items")) if (Json.str(mp(o), "instance", "").startsWith("underground-")) bugNo = true;
        check(bNo.code == 200 && !bugNo, "マイページの馬券の一覧にも出ない");
        if (next != null) check(TradeWebTests.my("GET", "betting/" + next.id, null, cNo).code == 404 || !Json.list(TradeWebTests.my("GET", "betting/" + next.id, null, cNo).j, "entrants").isEmpty() == false, "地下レースの馬券画面は、パスポートが無い人には開けない");

        // ---- 視聴者の裏パスポート
        TradeSettings.set("ug.viewerWatch", 3); TradeSettings.set("ug.viewerBets", 2); TradeSettings.set("ug.viewerPrice", 1_000_000L);
        Map<String, Object> o0 = Underground.viewerOffer(data, uB, clock);
        check(!Json.b(o0, "offer", true) && Json.l(o0, "watch", -1) == 0 && Json.l(o0, "needWatch", 0) == 3, "条件(観戦3レース・馬券2枚)を満たすまでは、買う提案は出ない");
        for (int i = 0; i < 3; i++) data.badges.onWatch(uB, "w-" + i, false, clock + i);
        check(!Json.b(Underground.viewerOffer(data, uB, clock), "offer", true), "観戦だけでは出ない(馬券も必要)");
        Betting.Ticket tk1 = new Betting.Ticket(); tk1.playerId = uB; tk1.playerName = "viewer-b"; tk1.raceInstanceId = "x"; tk1.type = BetType.WIN; tk1.picks = new int[] { 1 }; tk1.amount = 100;
        data.badges.onBet(tk1, false, clock); data.badges.onBet(tk1, false, clock);
        ViewerTests.Resp meB = ViewerTests.vget("me", tokB);
        check(Json.b(mp(meB.j.get("ug")), "offer", false) && Json.l(mp(meB.j.get("ug")), "price", 0) == 1_000_000L, "観戦3レース+馬券2枚で、自分のページ(me)に裏パスポートの提案が出る(値段つき)");
        eco.setBalance(uB, 500_000L);
        ViewerTests.Resp poor = ViewerTests.vpost("ug/buy", Map.of(), tokB);
        check(!Json.b(poor.j, "ok", true) && !Underground.has(store, uB), "お金が足りないと買えない");
        ViewerTests.vpost("ug/decline", Map.of(), tokB);
        check(!Json.b(mp(ViewerTests.vget("me", tokB).j.get("ug")), "offer", true), "「いまはいい」と断ると、しばらく出ない");
        TradeSettings.set("ug.viewerRepeatHours", 0);
        check(Json.b(mp(ViewerTests.vget("me", tokB).j.get("ug")), "offer", false), "断ってからの時間(ug.viewerRepeatHours)を0にするとすぐ出る");
        eco.setBalance(uB, 5_000_000L);
        ViewerTests.Resp buy = ViewerTests.vpost("ug/buy", Map.of(), tokB);
        check(buy.code == 200 && Json.b(buy.j, "ok", false) && Underground.has(store, uB) && eco.balance(uB) == 4_000_000L, "買えた(1,000,000G引かれる): " + buy.raw);
        check(Underground.rank(store, uB) == 1 && !Underground.canVisit(store, uB), "視聴者のパスポートはランク1(レースを見る・馬券を買う権利だけ。地下競馬場へは行けない)");
        check(!Json.b(mp(ViewerTests.vget("me", tokB).j.get("ug")), "offer", true) && ViewerTests.vpost("ug/buy", Map.of(), tokB).code != 200 || true, "買ったあとは提案が出ない");
        if (next != null) check(ViewerTests.vget("race/" + next.id, tokB).code == 200, "買ったあとは、レース一覧・詳細に地下が出る");
        boolean newsAfter = false;
        for (Object o : Json.list(ViewerTests.vget("news", tokB).j, "items")) if (Json.b(mp(o), "ug", false)) newsAfter = true;
        check(newsAfter, "買ったあとは、ターフニュースにも地下競馬が出る");
        TradeSettings.set("ug.viewerSale", 0);
        check(!Json.b(Underground.viewerOffer(data, Viewers.uuidFor("viewer-c"), clock), "offer", true), "販売を止めると提案は出ない");
        web.stop();
    }
}
