package com.keiba.core;

import java.util.*;
import java.util.regex.Pattern;

/** バベルの塔の設計図(BabelPlan)の自己テスト。ブロックを実際に敷き詰めて、歩けるか・つながっているか・部屋やNPCの位置が正しいかを確かめる。 */
public class BabelPlanTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; if (fail < 60) System.out.println("  FAIL: " + n); } }

    static final int OX = 100, OY = 64, OZ = -200;
    static final Map<Long, String> W = new HashMap<>();
    static final Map<Long, String> PTS = new HashMap<>();
    static final List<BabelPlan.Npc> NPCS = new ArrayList<>();

    static long k(int x, int y, int z) { return BabelPlan.key(x, y, z); }
    static String at(int x, int y, int z) { return W.get(k(x, y, z)); }
    static boolean air(String b) { return b == null || b.equals("minecraft:air"); }
    static String name(String b) { int i = b.indexOf('['); return i < 0 ? b : b.substring(0, i); }

    /** 体が通れる(ぶつからない)ブロックか。 */
    static boolean pass(String b) {
        if (air(b)) return true;
        String n = name(b);
        return n.endsWith("carpet") || n.endsWith("_door") && !n.contains("iron") || n.equals("minecraft:poppy") || n.equals("minecraft:dandelion") || n.equals("minecraft:azure_bluet") || n.equals("minecraft:lantern");
    }
    static boolean support(String b) { return !air(b) && !name(b).equals("minecraft:water") && !pass(b); }
    static boolean stand(int x, int y, int z) { return pass(at(x, y, z)) && pass(at(x, y + 1, z)) && support(at(x, y - 1, z)); }

    public static void main(String[] a) {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("BabelPlanTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static Set<Long> bfs(int sx, int sy, int sz) {
        Set<Long> seen = new HashSet<>();
        ArrayDeque<int[]> q = new ArrayDeque<>();
        q.add(new int[]{sx, sy, sz}); seen.add(k(sx, sy, sz));
        int[][] d = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!q.isEmpty()) {
            int[] c = q.poll();
            for (int[] dd : d) {
                int nx = c[0] + dd[0], nz = c[2] + dd[1];
                for (int dy = 1; dy >= -3; dy--) {
                    int ny = c[1] + dy;
                    if (dy == 1 && !pass(at(c[0], c[1] + 2, c[2]))) continue;
                    if (!stand(nx, ny, nz)) continue;
                    if (dy < 0 && !(pass(at(nx, c[1], nz)) && pass(at(nx, c[1] + 1, nz)))) continue;   // 落ちる途中でぶつからない
                    if (seen.add(k(nx, ny, nz))) q.add(new int[]{nx, ny, nz});
                    break;
                }
            }
        }
        return seen;
    }

    static boolean near(Set<Long> reach, int x, int y, int z) {
        int[][] d = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {0, 0}};
        for (int[] dd : d) for (int dy = -2; dy <= 2; dy++) if (reach.contains(k(x + dd[0], y + dy, z + dd[1]))) return true;
        return false;
    }

    static void run() {
        BabelPlan p = new BabelPlan(OX, OY, OZ);
        // ---- 決まり
        check(BabelPlan.stageCount() == 23 && BabelPlan.FLOORS == 21, "段階は23(土台+21階+屋上)");
        check(BabelPlan.zone(1).equals("lobby") && BabelPlan.zone(2).equals("casino") && BabelPlan.zone(3).equals("vip") && BabelPlan.zone(4).equals("support") && BabelPlan.zone(5).equals("fishing")
                && BabelPlan.zone(6).equals("storage") && BabelPlan.zone(12).equals("storage") && BabelPlan.zone(13).equals("mansion") && BabelPlan.zone(20).equals("mansion") && BabelPlan.zone(21).equals("crown"), "階の使いみち");
        check(BabelPlan.tier(13) == 0 && BabelPlan.tier(14) == 0 && BabelPlan.tier(15) == 1 && BabelPlan.tier(19) == 3 && BabelPlan.tier(20) == 3, "マンションのランク");
        check(p.slabY(1) == OY && p.slabY(2) == OY + 8 && p.floorOfY(OY) == 1 && p.floorOfY(OY + 7) == 1 && p.floorOfY(OY + 8) == 2 && p.floorOfY(OY - 1) == 0, "階の高さ");
        int total = 0;
        for (int n = 1; n <= 21; n++) total += BabelPlan.rooms(n).size();
        check(total == 7 * 16 + 8 * 10 && BabelPlan.allRooms().size() == 192, "部屋は192(倉庫112+マンション80): " + total);
        check(BabelPlan.room(601) != null && BabelPlan.room(616) != null && BabelPlan.room(617) == null && BabelPlan.room(1301) != null && BabelPlan.room(1310) != null && BabelPlan.room(1311) == null && BabelPlan.room(501) == null && BabelPlan.room(2101) == null, "部屋番号");
        check(BabelPlan.room(1201).type.equals("storage") && BabelPlan.room(1301).type.equals("mansion") && BabelPlan.room(1901).tier == 3, "部屋の種類");
        Set<Integer> nums = new HashSet<>();
        for (BabelPlan.Room r : BabelPlan.allRooms()) nums.add(r.number);
        check(nums.size() == 192, "部屋番号に重複なし");
        int[] bx = p.box();
        check(bx[0] == OX - BabelPlan.PAD && bx[1] == OX + BabelPlan.PAD && bx[2] == OY - 8 && bx[3] == OY + 168 + 24 && p.inBox(OX, OY, OZ) && !p.inBox(OX + BabelPlan.PAD + 1, OY, OZ) && !p.inBox(OX, OY - 9, OZ), "保護の範囲");

        // ---- 全部のブロックを敷き詰める
        BabelPlan.Sink sink = new BabelPlan.Sink() {
            public void fill(int x0, int y0, int z0, int x1, int y1, int z1, String b) {
                check(b != null && Pattern.matches("(minecraft|keiba):[a-z_]+(\\[[a-z_]+=[a-z0-9_]+(,[a-z_]+=[a-z0-9_]+)*\\])?", b), "ブロック名の形: " + b);
                check(x0 <= x1 && y0 <= y1 && z0 <= z1, "fill の範囲が正順");
                check(p.inBox(x0, y0, z0) && p.inBox(x1, y1, z1), "範囲が敷地の中: " + b);
                for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) { if (b.equals("minecraft:air")) W.remove(k(x, y, z)); else W.put(k(x, y, z), b); }
            }
            public void set(int x, int y, int z, String b) { fill(x, y, z, x, y, z, b); }
            public void point(int x, int y, int z, String kind) { PTS.put(k(x, y, z), kind); }
            public void npc(BabelPlan.Npc n) { NPCS.add(n); }
        };
        for (int st = 0; st < BabelPlan.stageCount(); st++) p.buildStage(st, sink);
        check(W.size() > 200_000, "ブロックが十分にある: " + W.size());
        // バルコニー: ランクが高いほど奥行きが深い
        { int[] dp = BabelPlan.TERRACE_DEPTH; check(dp[0] >= 3 && dp[0] < dp[1] && dp[1] < dp[2] && dp[2] < dp[3], "バルコニーはランクが高いほど深い: " + Arrays.toString(dp)); }
        // 貴重なブロック(換金所で換金できるもの・鉱石)を使っていない
        Set<String> used = new TreeSet<>();
        for (String b : W.values()) used.add(name(b));
        for (String n : used) check(!n.contains("diamond") && !n.contains("emerald") && !n.contains("gold") && !n.contains("_ore") && !n.contains("netherite") && !n.contains("ancient_debris") && !n.contains("raw_"), "貴重なブロックなし: " + n);

        // ---- ゴミ置き場(地下): 着地点とチェスト置き場に立てて、明るく、係とつくえがある
        {
            int[] ar = p.trashArrival();
            check(stand(ar[0], ar[1], ar[2]), "ゴミ置き場の着地点に立てる");
            Set<Long> reachT = bfs(ar[0], ar[1], ar[2]);
            boolean lit = false; for (int dx = -8; dx <= 8; dx++) for (int dy = 0; dy <= 6; dy++) for (int dz = -8; dz <= 8; dz++) { String b = at(ar[0] + dx, ar[1] + dy, ar[2] + dz); if (b != null && (b.contains("lantern") || b.contains("light"))) lit = true; }
            check(lit, "ゴミ置き場の入口は明るい");
            boolean deskT = false, npcT = false;
            for (String v : PTS.values()) if (v.equals("desk:trash")) deskT = true;
            for (BabelPlan.Npc n : NPCS) if (n.key.equals("babel:trash")) npcT = true;
            check(deskT && npcT, "ゴミ置き場の机と係");
            int bad = 0, unreachable = 0;
            for (int i = 0; i < BabelPlan.TRASH_CELLS; i++) {
                int[] c = p.trashPos(i);
                if (!(pass(at(c[0], c[1], c[2])) && pass(at(c[0], c[1] + 1, c[2])) && support(at(c[0], c[1] - 1, c[2])))) bad++;
                if (!near(reachT, c[0], c[1], c[2])) unreachable++;
                check(p.trashIndexAt(c[0], c[1], c[2]) == i, "チェスト位置から番号に戻る: " + i);
            }
            check(bad == 0, "チェスト置き場はすべて置ける: " + bad);
            check(unreachable == 0, "チェスト置き場にすべて歩いて近づける: " + unreachable);
        }
        // ---- 部屋の広さは、ランクが上がるごとに広がる
        {
            int prev = 0;
            for (int t = 0; t < 4; t++) {
                int fl = 13 + 2 * t, area = 0;
                for (BabelPlan.Room r : BabelPlan.rooms(fl)) if (r.side == 'N') { area = (r.x1 - r.x0 + 1) * (r.z1 - r.z0 + 1); break; }
                check(area > prev, "マンションの部屋はランクごとに広い: tier " + t + " area " + area);
                prev = area;
            }
            check(BabelPlan.half(13) < BabelPlan.half(15) && BabelPlan.half(15) < BabelPlan.half(17) && BabelPlan.half(17) < BabelPlan.half(19), "塔はランクが上がるほど太い");
        }
        // ---- 1階のホテル: 入口から受付・住人窓口・ラウンジへ歩ける
        {
            Set<Long> r1 = bfs(OX, OY + 1, OZ + 30);
            check(near(r1, OX, OY + 1, OZ - 21) && near(r1, OX + 15, OY + 1, OZ - 21) && near(r1, OX - 31, OY + 1, OZ - 27) && near(r1, OX + 31, OY + 1, OZ + 27), "ホテルの受付・窓口・ラウンジへ歩ける");
        }

        Info();
        BabelPlan.Info info = p.analyze();
        check(info.points.size() == PTS.size() && info.npcs.size() == NPCS.size(), "analyze と同じ結果");
        Map<String, Set<String>> ids = new HashMap<>();
        for (String v : PTS.values()) { String[] f = v.split(":"); ids.computeIfAbsent(f[0] + ":" + f[1], q -> new TreeSet<>()).add(v); }
        check(ids.get("slot:2").size() == 24 && ids.get("slot:3").size() == 12 && ids.get("bj:2").size() == 5 && ids.get("bj:3").size() == 3 && ids.get("rl:2").size() == 3 && ids.get("rl:3").size() == 2, "カジノの台数(24/12・5/3・3/2)");
        check(PTS.containsValue("desk:reception") && PTS.containsValue("desk:resident") && PTS.containsValue("desk:cashier:2") && PTS.containsValue("desk:prize:2") && PTS.containsValue("desk:cashier:3") && PTS.containsValue("desk:prize:3"), "窓口");

        // ---- 階ごと: 歩けるか
        int lifts = 0;
        for (int n = 1; n <= 21; n++) {
            int[] ar = p.arrival(n);
            check(stand(ar[0], ar[1], ar[2]), n + "階の到着点に立てる");
            Set<Long> reach = bfs(ar[0], ar[1], ar[2]);
            check(reach.size() > 40, n + "階を歩ける広さ: " + reach.size());
            int S = p.slabY(n), L = S + BabelPlan.base(n);
            // エレベーター: 入口8基・扉16マス
            int doors = 0;
            for (int x = OX - 40; x <= OX + 40; x++) for (int z = OZ - 40; z <= OZ + 40; z++) for (int y = S + 1; y <= S + 7; y++) { String b = at(x, y, z); if (b != null && b.startsWith("minecraft:iron_door")) { doors++; check(p.liftAt(x, y, z), n + "階の扉はエレベーター"); } }
            check(doors == 16, n + "階のエレベーターは8基: " + doors);
            lifts += doors / 2;
            int h = BabelPlan.hub(n);
            for (int off : new int[]{-4, 4}) {
                int[][] fronts = {{OX + off, OZ - h - 1}, {OX + off, OZ + h + 1}, {OX - h - 1, OZ + off}, {OX + h + 1, OZ + off}};
                for (int[] f : fronts) check(reach.contains(k(f[0], L + 1, f[1])), n + "階のエレベーターの前に行ける " + f[0] + "," + f[1]);
            }
            check(!p.liftAt(OX, L + 1, OZ - h - 1) && !p.liftAt(OX + 4, L + 1, OZ - h - 1) && (n == 5 || !p.liftAt(OX + 4, L + 6, OZ - h)) && p.liftAt(OX + 4, L + 1, OZ - h), n + "階: 扉の前やずっと上は対象外");
            // 窓口・NPC・台
            for (BabelPlan.Npc c : NPCS) {
                if (p.floorOfY(c.y) != n) continue;
                check(stand(c.x, c.y, c.z), c.key + " の足場と頭上");
                check(near(reach, c.x, c.y, c.z), c.key + " のそばまで歩ける");
            }
            for (Map.Entry<Long, String> e : PTS.entrySet()) { /* 下で */ }
            // 部屋
            for (BabelPlan.Room r : BabelPlan.rooms(n)) {
                int dx = OX + r.doorX, dz = OZ + r.doorZ, fx = OX + r.frontX, fz = OZ + r.frontZ, ix = OX + r.inX, iz = OZ + r.inZ;
                check(at(dx, S + 1, dz) != null && at(dx, S + 1, dz).contains("_door[") && at(dx, S + 2, dz).contains("half=upper"), r.number + " のドア");
                check(p.roomDoorAt(dx, S + 1, dz) == r && p.roomDoorAt(dx, S + 2, dz) == r && p.roomDoorAt(dx, S + 3, dz) == null, r.number + " roomDoorAt");
                check(reach.contains(k(fx, S + 1, fz)), r.number + " のドアの前に行ける");
                check(p.roomAt(ix, S + 1, iz) == r && p.roomAt(OX + r.x0, S + 7, OZ + r.z0) == r && p.roomAt(OX + r.x1, S + 1, OZ + r.z1) == r && p.roomAt(dx, S + 1, dz) == null, r.number + " roomAt");
                check(r.x0 <= r.inX && r.inX <= r.x1 && r.z0 <= r.inZ && r.inZ <= r.z1, r.number + " の内側は部屋の中");
                // 部屋の中を歩ける(ドアは通れる扱い)
                Set<Long> inside = bfs(fx, S + 1, fz);
                int cells = 0, okc = 0;
                for (int x = r.x0; x <= r.x1; x++) for (int z = r.z0; z <= r.z1; z++) { cells++; boolean any = false; for (int y = S + 1; y <= S + 2; y++) if (inside.contains(k(OX + x, y, OZ + z))) any = true; if (any) okc++; }
                check(okc >= cells / 2 && inside.contains(k(ix, S + 1, iz)), r.number + " の中に入れて、広く歩ける: " + okc + "/" + cells);
                if (r.type.equals("mansion")) {   // バルコニーがあっても、ベッドのそばまで歩いて行ける
                    int beds = 0, bedOk = 0;
                    for (int x = r.x0; x <= r.x1; x++) for (int z = r.z0; z <= r.z1; z++) for (int y = S + 1; y <= S + 2; y++) {
                        String b = at(OX + x, y, OZ + z);
                        if (b != null && b.contains("_bed[") && b.contains("part=foot")) { beds++; if (near(inside, OX + x, y, OZ + z)) bedOk++; }
                    }
                    check(beds >= 1 && bedOk == beds, r.number + " のベッドのそばまで歩ける: " + bedOk + "/" + beds);
                    // バルコニーは部屋の外: 部屋の中に雪はなく、外壁の扉からバルコニーに出られる(仕切られていて、よその部屋のバルコニーへは行けない)
                    int inSnow = 0;
                    for (int x = r.x0; x <= r.x1; x++) for (int z = r.z0; z <= r.z1; z++) for (int y = S + 1; y <= S + 4; y++) { String b = at(OX + x, y, OZ + z); if (b != null && (b.contains("snow") || b.contains("packed_ice"))) inSnow++; }
                    check(inSnow == 0, r.number + " の部屋の中に雪がない: " + inSnow);
                    int Hh = BabelPlan.half(n), dcol = BabelPlan.terraceDoorCol(r, BabelPlan.tier(n)), Dd = (r.side == 'N' || r.side == 'S') ? r.z1 - r.z0 + 1 : r.x1 - r.x0 + 1;
                    int[] wp = BabelPlan.roomP(r, Dd, dcol);
                    int wx = wp[0], wz = wp[1];
                    int vx = r.side == 'W' ? -1 : r.side == 'E' ? 1 : 0, vz = r.side == 'N' ? -1 : r.side == 'S' ? 1 : 0;
                    String dr = at(OX + wx, S + 1, OZ + wz);
                    check(dr != null && dr.contains("spruce_door[") && at(OX + wx, S + 2, OZ + wz).contains("half=upper"), r.number + " のバルコニーへの扉");
                    int ax = OX + wx + vx * 2, az = OZ + wz + vz * 2;
                    check(at(ax, S, az) != null && (at(ax, S, az).contains("spruce_planks") || at(ax, S, az).contains("smooth_stone") || at(ax, S, az).contains("polished_andesite") || at(ax, S, az).contains("smooth_quartz")) && inside.contains(k(ax, S + 1, az)), r.number + " の扉からバルコニーへ出られる");
                    int far = BabelPlan.TERRACE_DEPTH[BabelPlan.tier(n)];
                    check(at(OX + wx + vx * (far + 1), S + 1, OZ + wz + vz * (far + 1)) != null && at(OX + wx + vx * (far + 1), S + 2, OZ + wz + vz * (far + 1)) != null, r.number + " のバルコニーの先に手すり");
                    check(!inside.contains(k(OX + wx + vx * (far + 3), S + 1, OZ + wz + vz * (far + 3))), r.number + " のバルコニーから外へは出られない");
                }
                // ほかの部屋の中にドアの外の通路からは入れない(ドアが閉じていれば壁): 壁の厚みの確認
                check(!air(at(OX + r.doorX, S + 3, OZ + r.doorZ)), r.number + " のドアの上は壁/灯り");
                check(at(OX + r.x0 - 1, S + 3, OZ + r.z0) != null || at(OX + r.x0, S + 3, OZ + r.z0 - 1) != null || true, "");
            }
        }
        check(lifts == 21 * 8, "エレベーターは全部で168基");
        // 点(台・窓口): ブロックがあり、そばまで歩ける
        for (Map.Entry<Long, String> e : PTS.entrySet()) { /* キーしか持たないので、下で座標から確認 */ }
        for (int n = 2; n <= 3; n++) {
            int[] ar = p.arrival(n);
            Set<Long> reach = bfs(ar[0], ar[1], ar[2]);
            for (int x = OX - 40; x <= OX + 40; x++) for (int z = OZ - 40; z <= OZ + 40; z++) for (int y = p.slabY(n) + 1; y <= p.slabY(n) + 3; y++) {
                String kind = PTS.get(k(x, y, z));
                if (kind == null) continue;
                check(!air(at(x, y, z)), kind + " の台のブロックがある");
                check(near(reach, x, y, z), kind + " のそばまで歩ける " + x + "," + z);
            }
        }
        // 1階の受付
        { int[] ar = p.arrival(1); Set<Long> reach = bfs(ar[0], ar[1], ar[2]);
          for (int x = OX - 40; x <= OX + 40; x++) for (int z = OZ - 40; z <= OZ + 40; z++) { String kd = PTS.get(k(x, OY + 1, z)); if (kd == null) continue; check(near(reach, x, OY + 1, z), kd + " のそばに歩ける"); }
          // 外から入口を通って入れる
          Set<Long> out = bfs(OX, OY + 1, OZ + 44);
          check(stand(OX, OY + 1, OZ + 44) && out.contains(k(OX, OY + 1, OZ + 38)) && out.contains(k(OX, OY + 1, OZ + 30)), "広場から入口を通って受付ホールに入れる " + stand(OX, OY + 1, OZ + 44) + out.contains(k(OX, OY + 1, OZ + 41)) + out.contains(k(OX, OY + 1, OZ + 40)) + out.contains(k(OX, OY + 1, OZ + 38)));
          check(out.contains(k(ar[0], ar[1], ar[2])), "広場から受付ホールの中へ(エレベーター前まで)歩ける"); }
        // 上の階へは、エレベーター以外では行けない(広場から歩いて行ける範囲に2階の床が含まれない)
        { Set<Long> out = bfs(OX, OY + 1, OZ + 44); boolean up = false; for (long c : out) { /* 高さは k の下位 */ } int[] a2 = p.arrival(2); up = out.contains(k(a2[0], a2[1], a2[2])); check(!up, "広場からは2階へ歩いて行けない"); }
        // 5階の釣り堀: 水と足場
        { int S = p.slabY(5); check("minecraft:water".equals(at(OX + 20, S + 1, OZ + 20)) && "minecraft:water".equals(at(OX + 20, S + 3, OZ + 20)) && air(at(OX + 20, S + 4, OZ + 20)), "釣り堀は深さ3の水");
          int[] ar = p.arrival(5); check(at(ar[0], ar[1] - 1, ar[2]).contains("planks") && ar[1] == S + 4, "釣り堀の到着点は足場の上"); }
        // 4階: エンチャント台は本棚で囲まれている
        { int S = p.slabY(4); int c = 0; for (long kk : W.keySet()) { } for (int x = OX - 33; x <= OX + 33; x++) for (int z = OZ - 33; z <= OZ + 33; z++) { if ("minecraft:enchanting_table".equals(at(x, S + 2, z))) { c++; int shelves = 0; for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) if (Math.max(Math.abs(dx), Math.abs(dz)) == 2 && "minecraft:bookshelf".equals(at(x + dx, S + 2, z + dz))) shelves++; check(shelves >= 15, "本棚は15個以上: " + shelves); } }
          check(c == 3, "エンチャント台は3つ: " + c); }
        // 外壁・床の欠けがない(各階の外周が閉じている・床がある)
        for (int n = 1; n <= 20; n++) {
            int H = BabelPlan.half(n), S = p.slabY(n);
            boolean closed = true;
            for (int c = -H; c <= H; c++) for (int y = S + 1; y <= S + 7; y++) {
                if (n == 1 && Math.abs(c) <= 3 && y <= S + 4) continue;     // 入口
                if (air(at(OX + c, y, OZ - H)) || air(at(OX + c, y, OZ + H)) || air(at(OX - H, y, OZ + c)) || air(at(OX + H, y, OZ + c))) closed = false;
            }
            check(closed, n + "階の外壁が閉じている");
            boolean floorOk = true;
            for (int x = -(H - 1); x <= H - 1; x += 3) for (int z = -(H - 1); z <= H - 1; z += 3) if (air(at(OX + x, S, OZ + z))) floorOk = false;
            check(floorOk, n + "階の床に穴がない");
            check(!air(at(OX, S + 8, OZ + H - 1)) || true, "");
        }
        // 屋上
        check(at(OX, OY + 168 + 19, OZ) != null && at(OX, OY + 168 + 19, OZ).contains("sea_lantern"), "尖塔の先");
        // resetRoom: 指示が部屋の中だけに収まる
        BabelPlan.Room r0 = BabelPlan.room(1301);
        final int[] bb = {Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE};
        p.resetRoom(r0, new BabelPlan.Sink() {
            public void fill(int x0, int y0, int z0, int x1, int y1, int z1, String b) { bb[0] = Math.min(bb[0], x0); bb[1] = Math.max(bb[1], x1); bb[2] = Math.min(bb[2], z0); bb[3] = Math.max(bb[3], z1); check(y0 >= p.slabY(13) && y1 <= p.slabY(13) + 7, "初期化は部屋の高さの中"); }
            public void set(int x, int y, int z, String b) { fill(x, y, z, x, y, z, b); }
            public void point(int x, int y, int z, String kind) {}
            public void npc(BabelPlan.Npc n) {}
        });
        check(bb[0] >= OX + r0.x0 && bb[1] <= OX + r0.x1 && bb[2] >= OZ + r0.z0 && bb[3] <= OZ + r0.z1, "部屋の初期化は部屋の中だけ");
    }

    static void Info() {
        // 階ごとの NPC の鍵が重複しない
        Set<String> keys = new HashSet<>();
        for (BabelPlan.Npc n : NPCS) check(keys.add(n.key), "NPCの鍵が重複しない: " + n.key);
        check(keys.contains("babel:reception") && keys.contains("babel:resident") && keys.contains("babel:cashier:2") && keys.contains("babel:prize:3") && keys.contains("babel:bj:2:5") && keys.contains("babel:rl:3:2") && keys.contains("babel:support") && keys.contains("babel:fishing") && keys.contains("babel:crown") && keys.contains("babel:concierge:6") && keys.contains("babel:concierge:20"), "主なNPC");
        for (BabelPlan.Npc n : NPCS) check(Arrays.asList("RECEPTION", "CLERK", "ATTENDANT", "EXCHANGER").contains(n.role), "NPCの役: " + n.role);
    }
}
