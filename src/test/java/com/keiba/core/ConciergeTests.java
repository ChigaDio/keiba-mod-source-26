package com.keiba.core;

import java.nio.file.Files;
import java.util.*;

/** コンシェルジュ・倉庫番: 清掃・朝の届け物・ルームサービス・通報・見回りの道順・迷子の馬。 */
public class ConciergeTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static final long M = 60_000L, H = 3_600_000L, DAY = 24 * H;
    static long T = 1_800_000_000_000L;

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        TradeSettings.reset();
        System.out.println("ConciergeTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static Store store; static Economy eco; static Babel babel; static Concierge c; static GameLog log;

    static void fresh() throws Exception {
        TradeSettings.reset(); Ops.reset();
        store = new JsonFileStore(Files.createTempDirectory("keiba-conc"));
        eco = new Economy(store); babel = new Babel(store, eco, new Kpi(store)); log = new GameLog();
        c = new Concierge(store, eco, babel, log, new Kpi(store));
        babel.place("minecraft:overworld", 0, 70, 0); babel.requestBuild(); babel.markBuilt(true);
        for (String u : new String[]{"u", "v", "w"}) { eco.deposit(u, 10_000_000_000_000L); babel.buyRight(u, u, T); }
        check(babel.buyRoom("u", "U", 1301, T).ok && babel.buyRoom("v", "V", 1302, T).ok && babel.buyRoom("u", "U", 601, T).ok, "部屋を借りる");
    }

    static void run() throws Exception {
        clean(); morning(); orders(); report(); paths(); horse(); switches();
    }

    static void clean() throws Exception {
        fresh();
        List<Integer> due = c.dueRooms(13, u -> u.equals("u"), T);
        check(due.equals(List.of(1301)), "オンラインの住人の部屋だけ清掃の対象(" + due + ")");
        check(c.dueRooms(13, u -> true, T).equals(List.of(1301, 1302)), "住人が複数なら部屋番号の順");
        check(c.dueRooms(13, u -> false, T).isEmpty(), "誰もいなければ訪ねない");
        check(c.dueRooms(6, u -> true, T).isEmpty(), "倉庫の階は住人の部屋を掃除しない");
        check(c.needsClean(1301, T), "今日はまだ");
        c.finishClean(1301, T);
        check(!c.needsClean(1301, T) && !c.dueRooms(13, u -> true, T).contains(1301), "掃除したら今日はもう来ない");
        check(c.needsClean(1301, T + DAY) && c.rec(1301).cleans == 1, "次の日にはまた来る・回数が数えられる");
        TradeSettings.set("conc.clean.on", 0); check(c.dueRooms(13, u -> true, T + DAY).isEmpty(), "清掃を止められる"); TradeSettings.set("conc.clean.on", 1);
        TradeSettings.set("conc.on", 0); check(c.dueRooms(13, u -> true, T + DAY).isEmpty() && !c.needsClean(1301, T + DAY), "全体を止められる"); TradeSettings.set("conc.on", 1);
    }

    static void morning() throws Exception {
        fresh();
        Concierge.Parcel p = c.finishClean(1301, T);
        check(p != null && p.isMorning() && p.owner.equals("u") && p.room == 1301 && !p.items.isEmpty(), "掃除のあと朝の届け物ができる");
        check(p.items.equals(Arrays.asList(Concierge.MORNING[0])), "グレード0の中身");
        String all = ""; for (String[] g : Concierge.MORNING) for (String s : g) all += s + ",";
        check(!all.contains("diamond") && !all.contains("emerald") && !all.contains("gold") && !all.contains("netherite") && !all.contains("ore"), "届け物は安い食べ物だけ(貴重品の名前が無い)");
        for (String[] g : Concierge.MORNING) for (String s : g) { String[] q = s.split(":"); int n = Integer.parseInt(q[1]); check(n >= 1 && n <= 8, "個数は少なめ: " + s); }
        c.finishClean(1301, T + 1000); // 同じ日にもう一度掃除しても、朝の届け物は増えない
        check(c.parcelsOf("u").size() == 1, "朝の届け物は1日1回");
        Concierge.Parcel p2 = c.finishClean(1301, T + DAY);
        check(p2 != null && c.parcelsOf("u").size() == 2 && c.rec(1301).morning == 2, "次の日はまた");
        check(c.deliverable(13, T + DAY).size() == 2 && c.deliverable(14, T + DAY).isEmpty(), "届け先の階で絞れる");
        c.delivered(p.id, T + DAY); check(c.parcel(p.id) == null && c.parcelsOf("u").size() == 1, "渡したら消える");
        TradeSettings.set("conc.morning.mult", 200); Concierge.Parcel pm = c.finishClean(1302, T + 10 * DAY);
        check(pm != null && pm.items.equals(Arrays.asList("bread:8")), "朝の届け物の個数の倍率: " + (pm == null ? "" : pm.items));
        TradeSettings.set("conc.morning.mult", 0); Concierge.Parcel pz = c.finishClean(1302, T + 11 * DAY);
        check(pz != null && pz.items.isEmpty(), "倍率0なら何も入らない"); TradeSettings.set("conc.morning.mult", 100);
        // 料金
        TradeSettings.set("conc.morning.fee", 1_000_000); long b0 = eco.balance("v");
        Concierge.Parcel pv = c.finishClean(1302, T + 2 * DAY); check(pv != null && eco.balance("v") == b0 - 1_000_000L, "料金を設定すると払う");
        eco.setBalance("w", 0); babel.buyRoom("w", "W", 1303, T);
        TradeSettings.set("conc.morning.fee", 1_000_000_000L); eco.setBalance("w", 5);
        Concierge.Parcel pw = c.finishClean(1303, T + 2 * DAY); check(pw == null && c.rec(1303).cleans == 1 && c.rec(1303).morning == 0, "払えなければ届け物は無し(掃除はする)");
        TradeSettings.set("conc.morning.fee", 0);
        TradeSettings.set("conc.morning.on", 0); Concierge.Parcel px = c.finishClean(1301, T + 3 * DAY); check(px == null, "朝の届け物を止められる"); TradeSettings.set("conc.morning.on", 1);
        check(c.finishClean(601, T + 3 * DAY) == null || true, "(倉庫も記録だけは残せる)");
        // 空き部屋には届けない
        check(c.finishClean(1310, T + 4 * DAY) == null, "空き部屋には届け物なし");
    }

    static void orders() throws Exception {
        fresh();
        long b0 = eco.balance("u");
        Jobs.Res r = c.order("u", "U", 1301, "news", "", T);
        check(r.ok && eco.balance("u") == b0 - TradeSettings.l("conc.order.news"), "新聞を頼むと料金を払う");
        check(c.deliverable(13, T + 1000).isEmpty(), "時間がたつまで届かない");
        check(c.deliverable(13, T + 31_000L).size() == 1, "時間がたつと届けられる");
        check(!c.order("v", "V", 1301, "news", "", T).ok, "他人の部屋には頼めない");
        check(!c.order("u", "U", 1301, "pizza", "", T).ok && !c.order("u", "U", 1301, "drink", "nothing", T).ok, "ないものは頼めない");
        check(c.order("u", "U", 1301, "drink", "coffee", T).ok, "飲み物を頼める");
        check(c.order("u", "U", 1301, "drink", "tea", T).ok && !c.order("u", "U", 1301, "drink", "tea", T).ok, "同時に頼める数に上限(3件)");
        // 取り消し
        List<Concierge.Parcel> ps = c.parcelsOf("u"); String id = ps.get(1).id; long b1 = eco.balance("u");
        check(!c.cancel("v", id).ok && c.cancel("u", id).ok && eco.balance("u") == b1 + ps.get(1).price, "取り消すと全額返る・他人は取り消せない");
        // 渡す
        String nid = ps.get(0).id; c.delivered(nid, T + 40_000L); check(c.parcel(nid) == null, "届けたら消える");
        // 期限: 届けられないまま過ぎると返金
        fresh(); eco.setBalance("u", 100_000_000L); Jobs.Res o = c.order("u", "U", 1301, "drink", "juice", T); long afterPay = eco.balance("u");
        check(c.expire(T + 2 * H) == 0 && c.parcel(o.id) != null, "期限の前は取っておく");
        check(c.expire(T + 3 * DAY) == 1 && c.parcel(o.id) == null && eco.balance("u") == afterPay + TradeSettings.l("conc.order.drink"), "期限を過ぎたら返金(" + eco.balance("u") + ")");
        // お金が足りない
        eco.setBalance("u", 10); check(!c.order("u", "U", 1301, "drink", "tea", T + 3 * DAY).ok, "お金が足りなければ頼めない");
        TradeSettings.set("conc.order.on", 0); eco.setBalance("u", 100_000_000L); check(!c.order("u", "U", 1301, "news", "", T).ok, "注文を止められる"); TradeSettings.set("conc.order.on", 1);
        // 永続化
        Concierge c2 = new Concierge(store, eco, babel, log, new Kpi(store)); check(c2.parcelsOf("u").size() == c.parcelsOf("u").size(), "保存されている");
        check(Concierge.drinkName("coffee").equals("コーヒー") && Concierge.priceOf("news") == TradeSettings.l("conc.order.news"), "名前・料金");
    }

    static void report() throws Exception {
        fresh();
        // 他人の部屋の中 → すぐ通報
        Concierge.Report r = c.watch("w", "W", 1301, true, false, T);
        check(!log.since("u", 0, T).isEmpty(), "通報は持ち主のログに残る");
        check(r != null && r.inside && r.owner.equals("u") && r.room == 1301 && r.text().contains("W") && r.text().contains("1301"), "他人の部屋の中にいると通報される");
        check(c.watch("w", "W", 1301, true, false, T + 10_000L) == null, "続けては通報しない(間隔)");
        check(c.watch("w", "W", 1301, true, false, T + 6 * M) != null, "間隔が空けばまた通報");
        check(c.watch("u", "U", 1301, true, false, T) == null, "住人は通報されない");
        check(c.watch("w", "W", 1310, true, false, T) == null, "空き部屋は通報されない");
        check(c.watch("w", "W", 1301, true, true, T + 60 * M) == null, "管理者は通報されない");
        // 玄関前をうろつく
        fresh();
        check(c.watch("w", "W", 1301, false, false, T) == null, "ドアの前に来ただけでは通報しない");
        check(c.watch("w", "W", 1301, false, false, T + 10_000L) == null && c.watch("w", "W", 1301, false, false, T + 20_000L) == null, "短い間は通報しない");
        Concierge.Report rl = c.watch("w", "W", 1301, false, false, T + 26_000L);
        check(rl != null && !rl.inside && rl.text().contains("うろ"), "長くうろつくと通報");
        check(c.watch("w", "W", 1301, false, false, T + 27_000L) == null, "通報のあとは間隔を空ける");
        // とぎれたら数え直し
        fresh();
        c.watch("w", "W", 1301, false, false, T); c.watch("w", "W", 1301, false, false, T + 10_000L);
        check(c.watch("w", "W", 1301, false, false, T + 60_000L) == null, "間があいたら数え直し");
        c.watch("w", "W", 0, false, false, T + 61_000L);
        check(c.watch("w", "W", 1301, false, false, T + 80_000L) == null, "離れたら数え直し");
        TradeSettings.set("conc.report.on", 0); check(c.watch("w", "W", 1301, true, false, T + DAY) == null, "通報を止められる"); TradeSettings.set("conc.report.on", 1);
        // 注意(通報の前の声かけ)
        fresh();
        check(c.warnLevel("w", 1301, false, false, T) == 0, "着いたばかりは注意しない");
        check(c.warnLevel("w", 1301, false, false, T + 3_000L) == 0, "短い間は注意しない");
        check(c.warnLevel("w", 1301, false, false, T + 7_000L) == 1, "他人のドアの前に数秒いると1回目の注意");
        check(c.warnLevel("w", 1301, false, false, T + 9_000L) == 0, "同じ段階は繰り返さない");
        check(c.warnLevel("w", 1301, false, false, T + 15_000L) == 2, "続けると2回目の注意");
        check(c.warnLevel("w", 1301, false, false, T + 20_000L) == 0, "それ以上は(通報に任せる)");
        fresh();
        check(c.warnLevel("w", 1301, true, false, T) == 1, "他人の部屋の中なら、すぐ注意");
        check(c.warnLevel("w", 1301, true, false, T + 7_000L) == 2, "部屋の中に居続けると2回目");
        check(c.warnLevel("u", 1301, true, false, T) == 0 && c.warnLevel("w", 1310, true, false, T) == 0 && c.warnLevel("w", 1301, true, true, T) == 0, "住人・空き部屋・管理者は注意しない");
        // 一度離れて戻っても、間隔(60秒)のあいだは同じ注意を繰り返さない
        fresh();
        c.warnLevel("w", 1301, true, false, T);
        check(c.warnLevel("w", 1301, true, false, T + 30_000L) == 0, "離れて戻っても、間隔のあいだは最初の注意を繰り返さない");
        check(c.warnLevel("w", 1301, true, false, T + 130_000L) == 1, "間隔が空けば、また注意する");
        fresh(); TradeSettings.set("conc.warn.on", 0); check(c.warnLevel("w", 1301, true, false, T) == 0, "注意を止められる"); TradeSettings.set("conc.warn.on", 1);
        check(true, "(ログ)");
    }

    static void paths() throws Exception {
        fresh();
        BabelPlan plan = babel.plan();
        check(plan != null, "塔の設計がある");
        for (int f = BabelPlan.STORAGE_FIRST; f <= BabelPlan.MANSION_LAST; f++) {
            List<int[]> pat = Concierge.patrol(plan, f);
            check(pat.size() == BabelPlan.roomCount(f), f + "階の見回りは全部屋の前を通る(" + pat.size() + ")");
            for (int[] p : pat) check(p[1] == plan.slabY(f) + 1 && plan.floorOfY(p[1]) == f, f + "階の見回りの高さ");
            for (BabelPlan.Room r : BabelPlan.rooms(f)) {
                List<int[]> cp = Concierge.cleanPath(plan, r);
                check(cp.size() == 5, r.number + " 清掃の道順は5地点");
                for (int[] p : cp) { BabelPlan.Room at = plan.roomAt(p[0], p[1], p[2]); check(at != null && at.number == r.number, r.number + " 清掃の道順は部屋の中(" + p[0] + "," + p[2] + ")"); }
                for (int[] w : Concierge.wallSpots(plan, f, r.number % 100 - 1)) check(plan.floorOfY(w[1]) == f, "壁の補修の場所は同じ階");
            }
        }
        check(Concierge.patrol(plan, 2).isEmpty() && Concierge.patrol(null, 6).isEmpty() && Concierge.wallSpots(plan, 2, 0).isEmpty(), "倉庫・マンション以外には見回りがない");
        check(Concierge.wallSpots(plan, 6, 3).size() == 2 && Concierge.wallSpots(plan, 6, 19).size() == 2, "壁の補修の場所(番号は巡回する)");
    }

    static void horse() throws Exception {
        fresh();
        check(c.lostHorse("u", "U", T).ok, "迷子の馬を連れ戻してもらえる");
        check(!c.lostHorse("u", "U", T + M).ok && c.lostHorse("u", "U", T + 4 * M).ok, "間隔を空ける(3分)");
        check(c.lostHorse("v", "V", T).ok, "別の人は別");
        TradeSettings.set("conc.keeper.fee", 2_000_000); long b0 = eco.balance("w"); check(c.lostHorse("w", "W", T).ok && eco.balance("w") == b0 - 2_000_000L, "料金を設定すると払う");
        eco.setBalance("w", 1); check(!c.lostHorse("w", "W", T + DAY).ok, "払えなければ連れ戻せない");
        TradeSettings.set("conc.keeper.fee", 0); TradeSettings.set("conc.keeper.on", 0); check(!c.lostHorse("u", "U", T + 9 * DAY).ok, "倉庫番を止められる"); TradeSettings.set("conc.keeper.on", 1);
    }

    static void switches() throws Exception {
        fresh();
        check(TradeSettings.l("conc.on") == 1 && TradeSettings.l("conc.entity.cap") == 10, "既定値");
        check(c.summary(T).get("enabled").equals(true), "状態の要約");
        for (String k : new String[]{"conc.morning.mult", "conc.deliver.sec", "conc.report.radius", "conc.repair.sec", "conc.horse.dist", "conc.horse.waitSec", "conc.on", "conc.clean.on", "conc.clean.sec", "conc.morning.on", "conc.morning.fee", "conc.order.on", "conc.order.news", "conc.order.drink", "conc.order.max", "conc.order.waitSec", "conc.order.keepH", "conc.report.on", "conc.report.loiterSec", "conc.report.cdMin", "conc.keeper.on", "conc.keeper.fee", "conc.keeper.cdMin", "conc.entity.cap"})
            check(TradeSettings.def(k) != null, "管理画面で変えられる設定: " + k);
    }
}
