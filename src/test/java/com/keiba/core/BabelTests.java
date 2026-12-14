package com.keiba.core;

import java.nio.file.Files;
import java.util.*;

/** バベルの塔(権利書・パスポート・部屋・チップ・カジノの精算・景品・塔の場所)の検証。 */
public class BabelTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        TradeSettings.reset();
        System.out.println("BabelTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    /** 引っ越し・退去(ゴミ置き場)の検証。 */
    static void moveTests() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-babel-mv"));
        Economy eco = new Economy(store);
        Babel b = new Babel(store, eco, new Kpi(store));
        long now = 1_800_000_000_000L;
        b.place("minecraft:overworld", 0, 70, 0); b.requestBuild(); b.markBuilt(true);
        String u = "m1", v = "m2", w = "m3";
        eco.deposit(u, 10_000_000_000_000L); eco.deposit(v, 10_000_000_000_000L); eco.deposit(w, 10_000_000_000_000L);
        for (String x : new String[]{u, v, w}) b.buyRight(x, x, now);
        check(b.buyRoom(u, "A", 601, now).ok && b.buyRoom(u, "A", 1301, now).ok, "部屋を借りる");
        // 引っ越し
        check(!b.move(v, "B", 601, 602, now).ok, "他人の部屋からは引っ越せない");
        check(!b.move(u, "A", 601, 601, now).ok && !b.move(u, "A", 601, 9999, now).ok, "同じ部屋・無い部屋へは不可");
        check(!b.move(u, "A", 601, 1302, now).ok, "種類のちがう部屋(倉庫→マンション)へは不可");
        check(b.buyRoom(v, "B", 602, now).ok && !b.move(u, "A", 601, 602, now).ok, "借りられている部屋へは不可");
        long before = eco.balance(u), price = Babel.roomPrice(BabelPlan.room(603)), paid = b.roomDoc(601).paid;
        long net = price - Math.round(paid * TradeSettings.get("babel.refundPct") / 100.0);
        check(b.move(u, "A", 601, 603, now).ok, "引っ越せる");
        check(b.owns(u, 603) && !b.owns(u, 601) && b.roomDoc(601).needsReset && b.roomDoc(601).harvest.equals("move:603") && b.roomDoc(603).harvest.isEmpty(), "新しい部屋は持ち主になり、前の部屋は掃除待ち(荷物の行き先つき)");
        check(eco.balance(u) == before - net, "差額だけを払う");
        check(b.harvestOf(601).equals("move:603"), "荷物の行き先を引ける");
        check(!b.buyRoom(w, "C", 601, now).ok, "掃除が終わるまで借りられない");
        b.markReset(601);
        check(b.roomDoc(601).vacant() && b.harvestOf(601).isEmpty(), "掃除が終わると行き先も消える");
        // 退去 → ゴミ置き場
        check(b.release(u, "A", 603, now).ok && b.roomDoc(603).harvest.startsWith("trash:"), "退去すると荷物の行き先はゴミ置き場");
        String id1 = b.roomDoc(603).harvest.substring(6);
        check(b.release(v, "B", 602, now).ok, "別の人も同時に退去");
        String id2 = b.roomDoc(602).harvest.substring(6);
        check(!id1.equals(id2) && b.bin(id1) != null && b.bin(id2) != null && b.bin(id1).owner.equals(u) && b.bin(id2).owner.equals(v), "荷物はそれぞれ別の記録");
        List<Integer> c1 = b.allocCells(id1, 5), c2 = b.allocCells(id2, 7);
        Set<Integer> all = new HashSet<>(c1); all.addAll(c2);
        check(c1.size() == 5 && c2.size() == 7 && all.size() == 12, "同時に退去しても、チェストのマスは重ならない");
        check(b.binAtCell(c1.get(0)).id.equals(id1) && b.binAtCell(c2.get(6)).id.equals(id2) && b.binAtCell(500) == null, "マスから荷物の持ち主が引ける");
        b.binReady(id1, 123);
        check(b.bin(id1).state.equals("ready") && b.bin(id1).items == 123 && b.binsOf(u).size() == 1 && b.binsOf(w).isEmpty(), "荷物の準備ができた");
        check(!b.destinations(u).isEmpty() && b.destinations(u).toString().contains("trash") && !b.destinations(w).toString().contains("trash"), "荷物がある人だけ、行き先にゴミ置き場が出る");
        // 片づけるとマスが空く
        List<Integer> freed = b.dropBin(id1);
        check(freed.equals(c1) && b.bin(id1) == null, "片づけるとマスが戻る");
        String id3 = "x";
        b.release(u, "A", 1301, now);
        id3 = b.roomDoc(1301).harvest.substring(6);
        List<Integer> c3 = b.allocCells(id3, 5);
        check(c3.equals(c1), "空いた若い番号から再利用される");
        // 満杯
        List<Integer> big = b.allocCells(id3, BabelPlan.TRASH_CELLS);
        check(big.size() == BabelPlan.TRASH_CELLS - 12 && b.allocCells(id3, 3).isEmpty(), "足りなければ、あるだけ返す(満杯なら空)");
        // 期限
        TradeSettings.set("babel.trashDays", 1);
        b.binReady(id3, 1);
        final String fid = id3;
        check(b.expiredBins(now + 2 * 86_400_000L).stream().anyMatch(x -> x.id.equals(fid)) && b.expiredBins(now + 1000).isEmpty(), "期限をすぎた荷物");
        // 管理者の退去も荷物は元の持ち主へ
        b.buyRoom(w, "C", 604, now);
        check(b.adminRelease(604, now).ok && b.bin(b.roomDoc(604).harvest.substring(6)).owner.equals(w), "管理者が空けても荷物は持ち主のゴミ置き場へ");
        // 幾何
        BabelPlan pl = new BabelPlan(10, 70, -20);
        Set<Long> seen = new HashSet<>();
        boolean geo = true;
        for (int i = 0; i < BabelPlan.TRASH_CELLS; i++) {
            int[] p = pl.trashPos(i);
            if (pl.trashIndexAt(p[0], p[1], p[2]) != i) geo = false;
            if (!seen.add(BabelPlan.key(p[0], p[1], p[2]))) geo = false;
            if (!pl.inTrashHall(p[0], p[1], p[2]) || pl.inBox(p[0], p[1], p[2]) == false) geo = false;
        }
        check(geo, "ゴミ置き場のマスは、番号と座標が1対1で、塔の範囲の中");
        check(pl.trashIndexAt(10, 70, -20) == -1 && pl.trashIndexAt(11, 66, -50) == -1, "チェストのマス以外は -1");
    }

    static void run() throws Exception {
        moveTests();
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-babel"));
        Economy eco = new Economy(store);
        Kpi kpi = new Kpi(store);
        Babel b = new Babel(store, eco, kpi);
        long now = 1_800_000_000_000L;
        Random rng = new Random(1);

        // ---- 塔の場所
        check(!b.tower().placed && b.plan() == null && !b.pendingBuild(), "最初は未設定");
        check(!b.place("minecraft:overworld", 0, -60, 0).ok && !b.place("minecraft:overworld", 0, 200, 0).ok, "高さが範囲外なら決められない");
        check(b.place("minecraft:overworld", 10, 70, -20).ok && b.tower().placed && b.plan().oy == 70 && b.plan().ox == 10 && b.plan().oz == -20, "場所を決める");
        check(!b.pendingBuild() && b.requestBuild().ok && b.pendingBuild() && !b.requestBuild().ok, "建築の依頼(二重にはできない)");
        b.setStage(5);
        check(b.tower().stage == 5, "建築の進み");
        b.markBuilt(true);
        check(b.tower().built && !b.pendingBuild() && b.tower().stage == BabelPlan.stageCount(), "建築の完了");
        check(!b.place("minecraft:overworld", 0, 70, 0).ok, "建てたあとは、場所を変えられない");
        check(b.remove().ok && !b.tower().placed && !b.remove().ok, "登録を消す");
        b.place("minecraft:overworld", 10, 70, -20); b.requestBuild(); b.markBuilt(true);

        // ---- 権利書
        String u = "u1", n = "Steve";
        check(!b.buyRight(u, n, now).ok && !b.hasRight(u), "お金がないと買えない");
        long rp = TradeSettings.l("babel.rightPrice");
        check(rp == 100_000_000L, "標準の権利書は1億");
        eco.deposit(u, rp * 10);
        check(b.buyRight(u, n, now).ok && b.hasRight(u) && eco.balance(u) == rp * 9, "権利書を買う");
        check(!b.buyRight(u, n, now).ok && eco.balance(u) == rp * 9, "二重に買えない");
        // ---- 入れる階
        check(b.canEnterFloor(u, 1) && b.canEnterFloor(u, 2) && !b.canEnterFloor(u, 3) && b.canEnterFloor(u, 4) && b.canEnterFloor(u, 5) && b.canEnterFloor(u, 21) && !b.canEnterFloor(u, 6) && !b.canEnterFloor(u, 13), "権利書だけでは、3階・倉庫・マンションは不可");
        check(!b.canEnterFloor("nobody", 4) && b.canEnterFloor("nobody", 2) && b.canEnterFloor("nobody", 1) && !b.canEnterFloor("nobody", 21), "権利書がなければ4階より上は不可");
        check(!b.canEnterFloor(u, 0) && !b.canEnterFloor(u, 22), "範囲外の階");

        // ---- 部屋
        check(!b.buyRoom("nobody", "X", 601, now).ok, "権利書がないと部屋は借りられない");
        check(!b.buyRoom(u, n, 9999, now).ok, "そんな部屋はない");
        long sp = TradeSettings.l("babel.storagePrice");
        check(b.buyRoom(u, n, 601, now).ok && b.owns(u, 601) && eco.balance(u) == rp * 9 - sp && b.roomDoc(601).paid == sp, "倉庫を借りる");
        check(!b.buyRoom(u, n, 601, now).ok && !b.buyRoom("u2", "Alex", 601, now).ok, "借りられた部屋は借りられない");
        check(b.canEnterFloor(u, 6) && !b.canEnterFloor(u, 7) && b.mayEnterRoom(u, 601) && !b.mayEnterRoom(u, 602) && !b.mayEnterRoom("u2", 601), "自分の部屋の階だけ入れる");
        check(!b.buyRoom(u, n, 705, now).ok && !b.buyRoom(u, n, 1203, now).ok, "倉庫は1人1つまで");
        long mp0 = TradeSettings.l("babel.mansionPrice0"), mp3 = TradeSettings.l("babel.mansionPrice3");
        check(mp0 == 200_000_000L && mp3 == 1_600_000_000L, "マンションの標準価格");
        eco.deposit(u, 10_000_000_000L);
        check(Babel.roomPrice(BabelPlan.room(1301)) == mp0 && Babel.roomPrice(BabelPlan.room(1401)) == mp0 && Babel.roomPrice(BabelPlan.room(1501)) == TradeSettings.l("babel.mansionPrice1") && Babel.roomPrice(BabelPlan.room(1901)) == mp3 && Babel.roomPrice(BabelPlan.room(602)) == sp, "ランクごとの値段");
        long bal = eco.balance(u);
        check(b.buyRoom(u, n, 1901, now).ok && eco.balance(u) == bal - mp3 && !b.buyRoom(u, n, 1902, now).ok, "マンションは1室まで");
        check(b.canEnterFloor(u, 19) && !b.canEnterFloor(u, 13), "マンションの階");
        check(b.roomsOf(u).size() == 2, "持ち部屋の一覧(倉庫1・マンション1)");
        // 手放す
        long before = eco.balance(u);
        check(!b.release("u2", "Alex", 601, now).ok, "他人は手放せない");
        check(b.release(u, n, 601, now).ok && eco.balance(u) == before + Math.round(sp * 0.7) && !b.owns(u, 601) && b.roomDoc(601).needsReset, "手放すと7割戻り、掃除が必要になる");
        check(b.needReset().contains(601) && !b.buyRoom(u, n, 601, now).ok, "掃除が終わるまでは借りられない");
        b.markReset(601);
        check(b.needReset().isEmpty() && b.roomDoc(601).vacant() && b.buyRoom(u, n, 601, now).ok, "掃除が終わると借りられる");
        TradeSettings.set("babel.maxStorage", 1);
        check(!b.buyRoom(u, n, 602, now).ok, "設定で上限を変えられる");
        TradeSettings.reset();
        // 空き
        check(b.vacantCount("storage") == 112 - 1 && b.vacantCount("mansion") == 80 - 1, "空き部屋の数: " + b.vacantCount("storage") + "/" + b.vacantCount("mansion"));
        check(b.vacancies("mansion").size() == 79 && Json.l(b.vacancies("storage").get(0), "price", 0) == sp, "空き部屋の一覧");
        // 管理
        check(b.adminRelease(601, now).ok && !b.adminRelease(601, now).ok && b.roomDoc(601).needsReset, "管理者が空ける");
        b.markReset(601);
        check(b.adminAssign(601, "u3", "Alex", now).ok && b.owns("u3", 601) && b.hasRight("u3") && !b.adminAssign(601, "u4", "Bob", now).ok, "管理者が割り当てる(権利書も付く)");
        check(b.adminResetRoom(601).ok && b.needReset().contains(601) && !b.adminResetRoom(9999).ok, "部屋の初期化の依頼");
        b.markReset(601);
        check(b.adminGrant("u5", "Cat", true, true, now).ok && b.hasRight("u5") && b.hasPassport("u5") && b.canEnterFloor("u5", 3), "権利書・パスポートを付ける");
        b.adminGrant("u5", "Cat", false, null, now);
        check(!b.hasRight("u5") && b.hasPassport("u5"), "権利書だけ外す");

        // ---- 行き先
        List<Object> dest = b.destinations(u);
        int floors = 0, rooms = 0;
        for (Object o : dest) { Map<String, Object> m = Json.obj0(o); String kd = Json.str(m, "kind", ""); if (kd.equals("floor")) floors++; else if (kd.equals("room")) rooms++; }
        check(floors == 6 && rooms == b.roomsOf(u).size(), "行き先: 公共の階6つと自分の部屋");
        Map<String, Object> f3 = null;
        for (Object o : b.destinations("nobody")) { Map<String, Object> m = Json.obj0(o); if (Json.str(m, "id", "").equals("3")) f3 = m; }
        check(f3 != null && !Json.b(f3, "ok", true) && Json.str(f3, "why", "").contains("パスポート"), "3階はパスポートが必要と出る");

        // ---- チップ
        String c = "c1", cn = "Gambler";
        long cp = TradeSettings.l("casino.chipPrice");
        check(cp == 50_000 && !b.buyChips(c, cn, 10, now).ok, "お金がないとチップは買えない");
        check(!b.buyChips(c, cn, 0, now).ok && !b.buyChips(c, cn, 2_000_000, now).ok, "枚数の範囲");
        eco.deposit(c, 100 * cp);
        check(b.buyChips(c, cn, 100, now).ok && b.chips(c) == 100 && eco.balance(c) == 0, "チップを買う");
        check(!b.sellChips(c, cn, 101, now).ok && b.sellChips(c, cn, 100, now).ok && b.chips(c) == 0 && eco.balance(c) == Math.round(100 * cp * 0.9), "チップを9割で戻す");
        check(b.adminChips(c, 5000) == 5000 && b.adminChips(c, -99999) == 0, "管理者がチップを増減(0未満にならない)");

        // ---- パスポート
        b.adminChips(c, 3000);
        check(!b.slot(c, cn, true, 100, now, rng).ok, "パスポートがないとVIPは遊べない");
        check(b.buyPassport(c, cn, now).ok && b.chips(c) == 0 && b.hasPassport(c) && !b.buyPassport(c, cn, now).ok, "パスポートを買う(チップ3000枚)");
        check(!b.buyPassport("c2", "Z", now).ok, "チップが足りないと買えない");

        // ---- スロット
        b.adminChips(c, 1_000_000);
        check(!b.slot(c, cn, false, 4, now, rng).ok && !b.slot(c, cn, false, 501, now, rng).ok && b.slot(c, cn, false, 5, now, rng).ok && b.slot(c, cn, false, 500, now, rng).ok, "スロットの賭け金の範囲(5〜500)");
        check(!b.slot(c, cn, true, 99, now, rng).ok && b.slot(c, cn, true, 100, now, rng).ok && !b.slot(c, cn, true, 10_001, now, rng).ok && b.slot(c, cn, true, 10_000, now, rng).ok, "VIPは20倍(100〜10,000)");
        long start = b.chips(c), spent = 0, won = 0;
        for (int i = 0; i < 20000; i++) {
            long cb = b.chips(c);
            Babel.Res r = b.slot(c, cn, false, 100, now, rng);
            check(r.ok, "スロット1回");
            long delta = b.chips(c) - cb;
            check(delta == Json.l(r.data, "payout", -1) - Json.l(r.data, "charged", -1), "チップの増減は 払戻-かかった賭け金");
            spent += Json.l(r.data, "charged", 0); won += Json.l(r.data, "payout", 0);
        }
        check(won / (double) spent > 0.8 && won / (double) spent < 1.1, "スロットの還元率: " + won / (double) spent);
        b.slotRelease("2:0", c, now, rng);   // 途中のボーナスは精算して席を空ける
        Babel.P pl = b.player(c);
        check(pl.plays >= 20000 && pl.totalBet >= spent && pl.totalWon >= won, "遊んだ記録");
        b.adminChips(c, -b.chips(c));
        b.adminChips(c, 3);
        check(!b.slot(c, cn, false, 5, now, rng).ok && b.chips(c) == 3, "チップが足りないと遊べない(減らない)");
        TradeSettings.set("babel.enabled", 0);
        b.adminChips(c, 1000);
        check(!b.slot(c, cn, false, 5, now, rng).ok && !b.buyChips(c, cn, 1, now).ok && !b.buyRight("q", "q", now).ok, "お休み中はカジノも購入も止まる");
        TradeSettings.set("babel.enabled", 1);

        // ---- ルーレット
        b.adminChips(c, 100_000);
        List<Casino.RlBet> bets = Arrays.asList(new Casino.RlBet("red", 0, 50), new Casino.RlBet("straight", 7, 10));
        long cb = b.chips(c);
        Babel.Res rr = b.roulette(c, cn, false, bets, now, rng);
        check(rr.ok && b.chips(c) == cb - 60 + Json.l(rr.data, "payout", -1) && Json.l(rr.data, "totalBet", 0) == 60, "ルーレットの精算");
        check(!b.roulette(c, cn, false, new ArrayList<>(), now, rng).ok && !b.roulette(c, cn, false, Arrays.asList(new Casino.RlBet("red", 0, 4)), now, rng).ok
                && !b.roulette(c, cn, false, Arrays.asList(new Casino.RlBet("red", 0, 1500), new Casino.RlBet("black", 0, 600)), now, rng).ok
                && !b.roulette(c, cn, false, Arrays.asList(new Casino.RlBet("straight", 99, 10)), now, rng).ok, "ルーレットの賭けの検証");
        check(b.chips(c) == cb - 60 + Json.l(rr.data, "payout", 0), "失敗した賭けでチップは減らない");

        // ---- ブラックジャック
        long cb2 = b.chips(c);
        Babel.Res d = b.bjDeal(c, cn, false, 100, now, rng);
        check(d.ok, "配る");
        if (Json.b(d.data, "active", false)) {
            check(b.chips(c) == cb2 - 100 && b.bjOf(c) != null && !b.bjDeal(c, cn, false, 100, now, rng).ok && !b.slot(c, cn, false, 5, now, rng).ok, "途中は二重に始められず、他のゲームもできない");
            check(((List<?>) Json.obj0(b.bjView(c)).get("dealer")).get(1).equals(-1L), "途中の画面では伏せ札が隠れる");
            Babel.Res h = b.bjAct(c, cn, "stand", now, rng);
            check(h.ok && !Json.b(h.data, "active", true) && b.bjOf(c) == null, "ステイで終わる");
        }
        check(b.bjOf(c) == null, "ゲームは終わっている");
        // 席を離れる・放置
        int guard = 0;
        while (guard++ < 100) { Babel.Res g = b.bjDeal(c, cn, false, 10, now, rng); if (Json.b(g.data, "active", false)) break; }
        check(b.bjOf(c) != null, "進行中の状態を作る");
        long cb3 = b.chips(c);
        check(b.bjFinish(c, now, rng) && b.bjOf(c) == null && !b.bjFinish(c, now, rng), "席を離れたらステインで終わる");
        guard = 0;
        while (guard++ < 100) { Babel.Res g = b.bjDeal(c, cn, false, 10, now, rng); if (Json.b(g.data, "active", false)) break; }
        check(b.bjSweep(now + 60_000, rng) == 0 && b.bjOf(c) != null, "10分たつまで掃除されない");
        check(b.bjSweep(now + 11 * 60_000L, rng) == 1 && b.bjOf(c) == null, "10分すぎたゲームは自動で終わる");
        // ダブルダウン
        for (int i = 0; i < 300; i++) {
            Babel.Res g = b.bjDeal(c, cn, false, 10, now, rng);
            if (!Json.b(g.data, "active", false)) continue;
            long ch = b.chips(c);
            Babel.Res dd = b.bjAct(c, cn, "double", now, rng);
            check(dd.ok && !Json.b(dd.data, "active", true) && Json.l(dd.data, "extra", 0) == 10 && b.chips(c) == ch - 10 + Json.l(dd.data, "payout", 0), "ダブルダウンの精算");
            check(!b.bjAct(c, cn, "hit", now, rng).ok, "終わったゲームには続けられない");
            break;
        }
        // 大当たりの記録
        TradeSettings.set("casino.bigWinChips", 1);
        for (int i = 0; i < 200; i++) b.slot(c, cn, false, 5, now, rng);
        check(b.player(c).bigWins > 0, "大当たりの回数が数えられる");
        TradeSettings.reset();

        // ---- カジノKPI・台のデータカウンタ
        {
            b.adminChips(c, 1_000_000);
            Map<String, Object> k0 = b.casinoKpi(now);
            long rl0 = Json.l(Json.obj(k0, "rl"), "n", 0), bj0 = Json.l(Json.obj(k0, "bj"), "n", 0), sl0 = Json.l(Json.obj(Json.obj(k0, "slot"), "normal"), "games", 0);
            String mk = Babel.slotKey(2, 7);
            long g0 = b.slotMachine(mk).games;
            for (int i = 0; i < 40; i++) b.slot(c, cn, false, mk, 5, now, rng);
            Slot.Machine mm = b.slotMachine(mk);
            check(mm.games - g0 == 40, "KPI: 台の総回転が増える " + (mm.games - g0));
            check(mm.diff() == mm.sumOut - mm.sumBet && mm.todayGames() == 40 && mm.todayDiff() == mm.diff(), "KPI: 差枚と当日の数え方 " + mm.todayGames());
            check(mm.maxOut >= 0 && mm.dayKey == Jobs.dayKey(now) && mm.maxOut <= mm.sumOut, "KPI: 日の区切りと最大払出");
            Map<String, Object> pi = mm.publicInfo();
            check(pi.containsKey("diff") && pi.containsKey("today") && pi.containsKey("maxOut") && pi.containsKey("prev"), "KPI: お客さんに見せる台データに差枚・当日・最大がある");
            check(!pi.containsKey("setting") && !pi.containsKey("flag"), "KPI: 台データに設定・内部当選は出ない");
            // 日が変わると、前日の数字にまわる
            long beforeG = mm.todayGames();
            mm.roll(Jobs.dayKey(now) + 1);
            check(mm.prevG == beforeG && mm.todayGames() == 0 && mm.todayDiff() == 0, "KPI: 日が変わると前日にまわる");
            // ルーレットとブラックジャックの集計
            List<Casino.RlBet> rb = Arrays.asList(new Casino.RlBet("red", 0, 10));
            int rlOk = 0; for (int i = 0; i < 12; i++) if (b.roulette(c, cn, false, rb, now, rng).ok) rlOk++;
            int bjOk = 0;
            for (int i = 0; i < 6; i++) {
                Babel.Res dl = b.bjDeal(c, cn, false, 10, now, rng);
                if (!dl.ok) continue;
                for (int k = 0; k < 8 && b.bjOf(c) != null; k++) b.bjAct(c, cn, "stand", now, rng);
                bjOk++;
            }
            Map<String, Object> k1 = b.casinoKpi(now);
            Map<String, Object> rl = Json.obj(k1, "rl"), bj = Json.obj(k1, "bj"), nm = Json.obj(Json.obj(k1, "slot"), "normal");
            check(Json.l(rl, "n", 0) - rl0 == rlOk && rlOk > 0, "KPI: ルーレットの回数 " + rlOk);
            check(Json.l(rl, "bet", 0) >= rlOk * 10L && Json.l(rl, "out", 0) >= 0 && Json.l(rl, "diff", 0) == Json.l(rl, "out", 0) - Json.l(rl, "bet", 0), "KPI: ルーレットの賭け・払い戻し・差枚");
            check(Json.l(bj, "n", 0) - bj0 == bjOk && bjOk > 0, "KPI: ブラックジャックの回数 " + bjOk);
            check(Json.l(bj, "win", 0) + Json.l(bj, "push", 0) + Json.l(bj, "lose", 0) == Json.l(bj, "n", 0), "KPI: ブラックジャックの勝ち・引分・負けの合計が回数と同じ");
            check(Json.l(nm, "games", 0) - sl0 >= 40, "KPI: スロット全体の回転数が増える");
            check(Json.list(k1, "days").size() == 14, "KPI: 14日ぶんの推移");
            Map<String, Object> today = Json.obj0(Json.list(k1, "days").get(13));
            check(Json.l(Json.obj(today, "slot"), "n", 0) >= 40 && Json.l(Json.obj(today, "rl"), "n", 0) >= rlOk, "KPI: きょうの推移に入る");
            // データカウンタ
            Map<String, Object> cn1 = b.slotCounter(mk, now);
            List<Object> ln = Json.list(cn1, "lines");
            check(ln.size() == 6 && Json.list(cn1, "colors").size() == 6, "カウンタ: 6行");
            check(String.valueOf(ln.get(0)).contains("7番台"), "カウンタ: 台番号が出る: " + ln.get(0));
            check(String.valueOf(ln.get(1)).contains("総回転") && String.valueOf(ln.get(3)).contains("BIG") && String.valueOf(ln.get(5)).contains("差枚"), "カウンタ: 総回転・BIG・差枚が出る");
            String vipMk = Babel.slotKey(3, 2);
            check(String.valueOf(Json.list(b.slotCounter(vipMk, now), "lines").get(3)).contains("AT"), "カウンタ: スマスロはCZ/AT/ZERO");
            check(String.valueOf(Json.list(b.slotCounter(vipMk, now), "lines").get(0)).contains("VIP"), "カウンタ: VIPの表示");
            String all = String.valueOf(cn1);
            check(!all.contains("設定") && !all.contains("内部"), "カウンタ: 設定・内部当選は出さない");
            BabelPlan bpl = new BabelPlan(0, 64, 0);
            int[] p1 = bpl.slotPos(2, 1), p13 = bpl.slotPos(2, 13), pv = bpl.slotPos(3, 12);
            check(p1 != null && p13 != null && pv != null && p1[3] == 1 && p13[3] == -1 && p1[2] != p13[2] && bpl.slotPos(3, 13) == null && bpl.slotPos(2, 25) == null, "カウンタの位置: 向きと範囲");
            check(Json.list(b.adminView(), "slots").size() == 36 && Json.obj(b.adminView(), "kpi").containsKey("days"), "管理画面にKPIが入る");
        }

        // ---- 景品
        List<Babel.Prize> pz = b.prizes();
        check(pz.size() == 15, "標準の景品は15個");
        for (Babel.Prize p : pz) check(!Exchange.accepts(p.item) && p.item.startsWith("minecraft:") && p.chips >= 1, "景品に換金できる鉱物はない: " + p.item);
        b.adminChips(c, -b.chips(c)); b.adminChips(c, 100);
        Babel.Prize hay = pz.get(0);
        Babel.Res pr = b.buyPrize(c, cn, hay.id, 2, now);
        check(pr.ok && b.chips(c) == 100 - 2 * hay.chips && Json.str(pr.data, "item", "").equals(hay.item) && Json.l(pr.data, "count", 0) == 2L * hay.count, "景品を交換する");
        check(!b.buyPrize(c, cn, "totem", 1, now).ok && !b.buyPrize(c, cn, "nothing", 1, now).ok && !b.buyPrize(c, cn, hay.id, 0, now).ok && !b.buyPrize(c, cn, hay.id, 65, now).ok, "足りない・ない・個数の範囲");
        Babel.Prize np = new Babel.Prize(); np.id = "apple"; np.name = "リンゴ"; np.item = "minecraft:apple"; np.count = 8; np.chips = 3;
        check(b.savePrizes(Arrays.asList(np)).ok && b.prizes().size() == 1 && b.prizes().get(0).id.equals("apple"), "景品を保存する");
        Babel.Prize bad = new Babel.Prize(); bad.id = "gem"; bad.item = "minecraft:diamond"; bad.count = 1; bad.chips = 1;
        check(!b.savePrizes(Arrays.asList(bad)).ok, "ダイヤは景品にできない");
        bad.item = "minecraft:emerald_block";
        check(!b.savePrizes(Arrays.asList(bad)).ok, "エメラルドブロックも不可");
        bad.item = "Diamond"; check(!b.savePrizes(Arrays.asList(bad)).ok, "アイテムIDの形");
        bad.item = "minecraft:stick"; bad.id = "A B"; check(!b.savePrizes(Arrays.asList(bad)).ok, "IDの形");
        Babel.Prize dup = new Babel.Prize(); dup.id = "apple"; dup.item = "minecraft:stick"; dup.count = 1; dup.chips = 1;
        check(!b.savePrizes(Arrays.asList(np, dup)).ok, "IDの重複");
        check(b.resetPrizes().ok && b.prizes().size() == 15, "標準に戻す");

        // ---- 状態・管理画面
        Map<String, Object> st = b.status(u);
        check(Json.b(st, "right", false) && Json.b(st, "built", false) && ((List<?>) st.get("rooms")).size() == b.roomsOf(u).size() && b.roomsOf(u).size() >= 1, "プレイヤーの状態: " + ((List<?>) st.get("rooms")).size());
        Map<String, Object> av = b.adminView();
        check(((List<?>) av.get("floors")).size() == 21 && Json.obj(av, "totals").containsKey("chips") && ((List<?>) av.get("prizes")).size() == 15, "管理画面のデータ");
        check(Json.parseObject(Json.write(av)).containsKey("tower"), "JSONにできる");

        // ---- 設定・KPI
        check(Kpi.TYPES.containsKey("babel_room") && Kpi.TYPES.containsKey("casino_big") && "OUT".equals(Kpi.MONEY_KIND.get("babel_room")) && "IN".equals(Kpi.MONEY_KIND.get("casino_chip_sell")) && "OUT".equals(Kpi.MONEY_KIND.get("casino_chip_buy")), "KPIの種類");
        check(BabelGuide.topics().size() == 6 && BabelGuide.topics().get(0).containsKey("lines"), "初心者講座は6項目");
        for (Map<String, Object> t : BabelGuide.topics()) check(!Json.str(t, "title", "").isEmpty() && !Json.list(t, "lines").isEmpty(), "講座の中身: " + t.get("id"));
        // 再起動後も記録が残る
        Babel b2 = new Babel(store, eco, kpi);
        check(b2.hasRight(u) && b2.owns(u, 1901) && b2.tower().built, "保存した記録が残る");
    }
}
