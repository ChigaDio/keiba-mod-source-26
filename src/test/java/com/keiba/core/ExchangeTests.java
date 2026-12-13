package com.keiba.core;

import java.nio.file.Files;
import java.util.*;

/** 換金所(レート・手数料・上限・相場・会員ランク・場所の登録・管理画面の設定)の検証。 */
public class ExchangeTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static final long K = Money.K;
    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-ex"));
        Economy eco = new Economy(store);
        Kpi kpi = new Kpi(store);
        Exchange ex = new Exchange(store, eco, kpi);
        long now = 1_800_000_000_000L;
        TradeSettings.set("exchange.swingPct", 0);

        Map<String, Integer> bag = new LinkedHashMap<>();
        bag.put("minecraft:emerald", 10); bag.put("minecraft:gold_ingot", 20); bag.put("minecraft:diamond", 3); bag.put("minecraft:dirt", 64);
        Exchange.Plan p = ex.plan("u1", bag, now);
        // 10×50 + 20×25 + 3×200 = 1600、手数料5% = 80
        check(p.ok && p.gross == 1600 * K && p.fee == 80 * K && p.net == 1520 * K, "標準レートで 1600G・手数料80G・受取1520G (gross=" + p.gross + " net=" + p.net + ")");
        check(!p.accepted.containsKey("minecraft:dirt"), "対象外のアイテムは受け付けない");
        long before = eco.balance("u1");
        long paid = ex.commit("u1", "Steve", p, now);
        check(paid == 1520 * K && eco.balance("u1") == before + 1520 * K, "入金される");
        check(ex.member("u1", now).totalG == 1600 * K && ex.member("u1", now).times == 1, "会員の記録が残る");

        // ブロック・金塊の換算
        Map<String, Integer> blk = new LinkedHashMap<>();
        blk.put("minecraft:diamond_block", 1); blk.put("minecraft:gold_nugget", 9);
        Exchange.Plan pb = ex.plan("u2", blk, now);
        check(pb.gross == (1800 + 25) * K, "ダイヤブロック=9個ぶん、金塊9個=インゴット1個ぶん (" + pb.gross + ")");

        // 1日の上限
        TradeSettings.set("exchange.dailyCapG", 1000 * K);
        Map<String, Integer> big = new LinkedHashMap<>(); big.put("minecraft:diamond", 50);
        Exchange.Plan pl = ex.plan("u3", big, now);
        check(pl.ok && pl.limited && pl.accepted.get("minecraft:diamond") == 5 && pl.gross == 1000 * K, "上限1000Gなら ダイヤ5個まで (" + pl.accepted + ")");
        ex.commit("u3", "Alex", pl, now);
        Exchange.Plan again = ex.plan("u3", big, now);
        check(!again.ok && again.limited, "上限に達したら同じ日はもう換金できない");
        check(ex.plan("u3", big, now + 86_400_000L).ok, "翌日は上限がリセットされる");
        TradeSettings.set("exchange.dailyCapG", 0);
        check(ex.plan("u3", big, now).accepted.get("minecraft:diamond") == 50, "上限0=無制限");
        TradeSettings.set("exchange.dailyCapG", 20000 * K);

        // 設定が効く
        TradeSettings.set("exchange.diamond", 300 * K); TradeSettings.set("exchange.feePct", 0);
        Map<String, Integer> d1 = new LinkedHashMap<>(); d1.put("minecraft:diamond", 2);
        Exchange.Plan pd = ex.plan("u4", d1, now);
        check(pd.gross == 600 * K && pd.net == 600 * K, "レート・手数料を設定で変えられる");
        TradeSettings.set("exchange.enabled", 0);
        check(!ex.plan("u4", d1, now).ok, "お休み中は換金できない");
        TradeSettings.set("exchange.enabled", 1);
        TradeSettings.set("exchange.diamond", 200 * K); TradeSettings.set("exchange.feePct", 5);

        // 相場の日替わり
        TradeSettings.set("exchange.swingPct", 20);
        double s1 = Exchange.swing("diamond", now), s2 = Exchange.swing("diamond", now + 86_400_000L), s1b = Exchange.swing("diamond", now + 1000);
        check(s1 == s1b, "同じ日の相場は同じ");
        double mn = 9, mx = 0; for (int i = 0; i < 60; i++) { double x = Exchange.swing("emerald", now + i * 86_400_000L); mn = Math.min(mn, x); mx = Math.max(mx, x); }
        check(mn >= 0.8 - 1e-9 && mx <= 1.2 + 1e-9 && mx - mn > 0.15, "相場は ±20% の範囲で日ごとに動く (" + String.format("%.2f〜%.2f", mn, mx) + ")");
        check(s1 != s2 || Exchange.swing("gold", now) != Exchange.swing("gold", now + 86_400_000L), "日が変わると相場が変わる");
        TradeSettings.set("exchange.swingPct", 0);

        // 会員ランク
        TradeSettings.set("exchange.rankStepG", 1000 * K); TradeSettings.set("exchange.rankBonusPct", 2); TradeSettings.set("exchange.rankMaxBonusPct", 6);
        Map<String, Integer> e1 = new LinkedHashMap<>(); e1.put("minecraft:emerald", 100);
        Exchange.Plan r0 = ex.plan("u5", e1, now);
        ex.commit("u5", "Z", r0, now);                  // 5000G → ランク5 → +10% だが上限+6%
        Map<String, Integer> e2 = new LinkedHashMap<>(); e2.put("minecraft:emerald", 10);
        Exchange.Plan r1 = ex.plan("u5", e2, now + 86_400_000L);
        check(ex.member("u5", now).rank() == 5 && Math.abs(ex.member("u5", now).bonusPct() - 6) < 1e-9, "ランクの上乗せは上限まで");
        check(r1.gross == Math.round(500 * K * 1.06), "ランクが上がるとレートが良くなる (" + r1.gross + ")");
        TradeSettings.reset(); TradeSettings.set("exchange.swingPct", 0);

        // 画面用の表示
        Map<String, Object> v = ex.view("u1", now);
        check(((List<?>) v.get("rates")).size() == 3, "レート表は エメラルド・金・ダイヤ の3行");

        // 場所の登録
        Exchange.Shop s = new Exchange.Shop(); s.x = 10; s.y = 64; s.z = -5; s.placed = true; s.buildRequested = true;
        ex.saveShop(s);
        check(s.id.startsWith("x") && ex.shops().size() == 1 && ex.pendingBuilds().size() == 1, "場所を登録すると建築待ちになる");
        ex.markBuilt(s.id, true);
        check(ex.shop(s.id).built && ex.pendingBuilds().isEmpty(), "建築が終わると完成になる");
        ex.deleteShop(s.id);
        check(ex.shops().isEmpty(), "登録を消せる");

        // 設計図
        int[] b = ExchangePlan.bounds(0, 0, 0, 0);
        check(b[2] - b[0] >= 2 * ExchangePlan.HALF_WIDTH && ExchangePlan.spotWorld(0, 64, 0, 0, "teller") != null, "設計図の範囲と両替商の位置がある");
        TradeSettings.reset();
        System.out.println("passed " + pass + " failed " + fail);
        if (fail > 0) System.exit(1);
    }
}
