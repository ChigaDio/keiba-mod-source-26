package com.keiba.core;

import java.nio.file.*;
import java.util.*;

/** 銀行の設計図: 寸法・階段・金庫の扉・窓口・警備員の持ち場の整合、建築コードに本物の貴重なブロックを使っていないこと。 */
public class BankPlanTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static void guardSettings() {
        TradeSettings.reset();
        int d = BankPlan.guardCount("L", 3);
        TradeSettings.set("bank.guard.max", 0); BankTests_ok(BankPlan.guardCount("L", 5) == 0, "門番の上限0なら出ない");
        TradeSettings.set("bank.guard.max", 8); TradeSettings.set("bank.guard.base", 0); TradeSettings.set("bank.guard.perLevel", 1);
        BankTests_ok(BankPlan.guardCount("L", 3) == Math.min(3, BankPlan.guardSpots("L").size()), "門番の人数 = 基本 + レベル×増え分");
        TradeSettings.set("bank.guard.perLevel", 4); BankTests_ok(BankPlan.guardCount("L", 5) == BankPlan.guardSpots("L").size(), "持ち場の数が最大");
        TradeSettings.reset(); BankTests_ok(BankPlan.guardCount("L", 3) == d && d == 4, "既定は 1+レベル(" + d + ")");
    }
    static void BankTests_ok(boolean ok, String n) { check(ok, n); }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("BankPlanTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        guardSettings();
        for (String size : new String[]{"S", "L"}) {
            BankPlan.Dim d = BankPlan.dim(size);
            String n = size + ": ";
            check(d.large() == "L".equals(size), n + "大きさの判定");
            // 階段: 地下の殻の中、天井・床とぶつからない
            check(d.stairU0 > d.partU && d.stairU1 <= d.bu - 1, n + "階段は金庫の仕切りより手前(廊下側)、地下の壁の内側");
            check(d.stairW0 + BankPlan.STEPS < d.bw1, n + "階段の下に、廊下の奥行きが残る");
            check(d.stairU1 <= d.u - 1, n + "階段は地上の壁の内側");
            check(d.stairW0 > BankPlan.W0, n + "階段の入口は、建物の入口の壁より奥");
            // 窓口: カウンターは壁から壁、行員の席は奥の壁より手前
            check(d.counterU0 == -(d.u - 1) && d.counterU1 == d.u - 1, n + "カウンターは壁から壁まで(裏に回れない)");
            check(d.counterW + 2 < d.w1, n + "行員の立つ位置は奥の壁より手前");
            check(d.counterW > d.stairW0 + 3, n + "階段の穴(手すり)はカウンターより手前");
            for (int t : d.tellers) check(Math.abs(t) <= d.counterU1 - 1, n + "窓口の位置はカウンターの上");
            check(BankPlan.isTeller(size, 0, d.counterW, 0) && !BankPlan.isTeller(size, 0, d.counterW + 1, 0) && BankPlan.isTeller(size, 0, d.counterW, 1) && BankPlan.isTeller(size, 0, d.counterW - 1, 1) && !BankPlan.isTeller(size, 0, d.counterW, 3) && !BankPlan.isTeller(size, 0, d.counterW - 2, 0), n + "窓口の判定(カウンター・窓・客側の机)");
            // 金庫の扉
            check(BankPlan.isVaultLock(size, d.partU, d.doorW, -7) && BankPlan.isVaultDoor(size, d.partU, d.doorW + 1, -8) && !BankPlan.isVaultDoor(size, d.partU, d.doorW + 2, -7), n + "金庫の扉の判定(3×3)");
            check(d.doorW + 2 < d.bw1 && d.doorW - 2 > BankPlan.W0, n + "扉の枠が地下の壁に入る");
            // 持ち場
            List<BankPlan.Spot> g = BankPlan.guardSpots(size);
            Set<String> seen = new HashSet<>();
            for (BankPlan.Spot s : g) {
                check(seen.add(s.u + "," + s.w + "," + s.h), n + "警備員の持ち場が重ならない " + s.name);
                check(Math.abs(s.u) < d.u && s.w > BankPlan.W0 && s.w < d.w1, n + "警備員は建物の中 " + s.name);
                if (s.h == -8) check(s.u > d.partU && s.u < d.bu && s.w > BankPlan.W0 && s.w < d.bw1, n + "地下の警備員は廊下の中 " + s.name);
                if (s.h == -8) check(!(s.u >= d.stairU0 && s.u <= d.stairU1 && s.w >= d.stairW0 && s.w < d.stairW0 + BankPlan.STEPS), n + "警備員が階段の上に立たない " + s.name);
                if (s.h == 0) check(!(s.u >= d.stairU0 - 1 && s.u <= d.stairU1 && s.w >= d.stairW0 - 1 && s.w <= d.stairW0 + 4), n + "警備員が階段の穴に立たない " + s.name);
                if (s.h == 0) check(s.w < d.counterW || s.w > d.counterW, n + "警備員がカウンターの上に立たない " + s.name);
            }
            for (BankPlan.Spot s : BankPlan.tellerSpots(size)) check(s.w == d.counterW + 2 && s.h == 0, n + "窓口係の位置 " + s.name);
            for (int lv = 1; lv <= 5; lv++) check(BankPlan.guardCount(size, lv) == Math.min(g.size(), 1 + lv), n + "警備員の数 Lv" + lv);
            check(BankPlan.guardCount(size, 0) == BankPlan.guardCount(size, 1) && BankPlan.guardCount(size, 99) == BankPlan.guardCount(size, 5), n + "レベルの範囲外は丸める");
            // 範囲(保護)に、地下の金庫と屋根の看板が入る
            int[] b = BankPlan.bounds(size, 100, 200, 0, 0);
            check(b[0] <= 100 - d.halfWidth() && b[2] >= 100 + d.halfWidth() && b[3] - b[1] >= d.depth() + 2, n + "範囲が建物を含む");
            for (int rot = 0; rot < 4; rot++) {
                int[] p = BankPlan.world(100, 64, 200, rot, d.partU, d.doorW, -7), q = BankPlan.world(100, 64, 200, rot, 0, 0, 0);
                int[] bb = BankPlan.bounds(size, 100, 200, rot, 0);
                check(p[0] >= bb[0] && p[0] <= bb[2] && p[2] >= bb[1] && p[2] <= bb[3] && p[1] == 57, n + "向き" + rot + ": 金庫の扉は範囲の中");
                int[] l = SaleHallPlan.local(100, 200, rot, p[0], p[2]);
                check(l[0] == d.partU && l[1] == d.doorW, n + "向き" + rot + ": ワールド→ローカルの往復");
                check(BankPlan.spotWorld(g.get(0), 100, 64, 200, rot)[1] == 56, n + "警備員(金庫前)の高さ");
            }
        }
        check(BankPlan.dim("L").u > BankPlan.dim("S").u && BankPlan.dim("L").w1 > BankPlan.dim("S").w1 && BankPlan.dim("L").wh > BankPlan.dim("S").wh, "大きな銀行は大きい");
        check(BankPlan.guardSpots("L").size() == BankPlan.guardSpots("S").size() && BankPlan.guardSpots("S").size() >= 6, "警備員の持ち場は6か所以上(Lv5で6人)");
        check(BankPlan.rankName(1).equals("見習い警備") && BankPlan.rankName(5).equals("特別警備隊") && BankPlan.rankColor(1) != BankPlan.rankColor(5), "ランク名と色");
        Set<Integer> cols = new HashSet<>(); for (int lv = 1; lv <= 5; lv++) cols.add(BankPlan.rankColor(lv));
        check(cols.size() == 5, "ランクごとに色が違う");
        // 建築コードに、本物の貴重なブロックを使っていない(金色は黄色いコンクリート)
        String src = new String(Files.readAllBytes(Paths.get(System.getProperty("keiba.src", ".") + "/src/main/java/com/keiba/mc/world/BankBuilder.java")), "UTF-8");
        for (String bad : new String[]{"DIAMOND", "EMERALD", "GOLD_BLOCK", "GOLD_ORE", "NETHERITE", "RAW_", "_ORE", "IRON_BLOCK", "COPPER_BLOCK", "ANCIENT_DEBRIS"})
            check(!src.contains("Blocks." + bad) && !src.matches("(?s).*Blocks\\.[A-Z_]*" + bad + ".*"), "建築に " + bad + " を使わない");
        check(src.contains("\"yellow_concrete\"") && src.contains("\"black_concrete\"") && !src.contains("Blocks.YELLOW_CONCRETE") && !src.contains("Blocks.BLACK_CONCRETE") && !src.contains("Blocks.RED_CARPET"), "金色=黄色いコンクリート、看板の文字=黒(26.xでは登録名で引く)");
        // 設計図の保管庫(行員が建物の外に出ない)
        check(!src.contains("CHEST") && !src.contains("BARREL"), "開けられる入れ物を置かない(金庫の中身を取れない)");
    }
}
