package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.RanchBlueprint.Cell;
import com.keiba.core.RanchBlueprint.Plan;

import java.nio.file.Files;
import java.util.*;

/** 牧場(設計図・日課・土地の管理)の自己テスト。 */
public class RanchTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) throws Exception {
        try { blueprint(); schedule(); sites(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static String key(int x, int y, int z) { return x + "," + y + "," + z; }

    static void blueprint() {
        int prevStalls = 0, prevW = 0, prevFeatures = 0;
        for (int lv = 1; lv <= RanchBlueprint.MAX_LEVEL; lv++) {
            Plan p = RanchBlueprint.build(lv);
            String t = "Lv" + lv + ": ";
            Map<String, Cell> last = new HashMap<>();
            boolean inBounds = true, nonNeg = true;
            for (Cell c : p.cells) {
                if (c.x < p.minX - 6 || c.x > p.maxX + 6 || c.z < p.minZ - 6 || c.z > p.maxZ + 6) inBounds = false;
                if (c.y < 0) nonNeg = false;
                last.put(key(c.x, c.y, c.z), c);
            }
            check(inBounds, t + "全セルが敷地(+余白6)の中");
            check(nonNeg, t + "地面より下にセルがない");
            check(p.stalls() == RanchBlueprint.STALLS[lv], t + "馬房数 " + p.stalls());
            check(p.paddocks() == RanchBlueprint.PADDOCKS[lv], t + "放牧場数 " + p.paddocks());
            check(!p.spots("pasture").isEmpty(), t + "放牧地の地点がある");
            check(p.spots("oval").isEmpty() == (lv < 4), t + "調教コースは Lv4 から");
            check(p.spots("storage").size() >= lv, t + "家のチェスト数 " + p.spots("storage").size());
            check(p.spots("desk").size() == 1, t + "牧場の受付台が1つある");
            boolean deskCell = false; for (RanchBlueprint.Cell c : p.cells) if (c.m.equals("desk")) deskCell = true;
            check(deskCell, t + "受付台のセルがある");
            // 地点は構造物の中に埋まっていない
            Set<String> solid = new HashSet<>(Arrays.asList("fence", "wall", "wall_hi", "pillar", "stable_wall", "hay", "leaves", "log", "hedge", "stone", "chest", "barrel", "bookshelf", "crafting", "furnace", "pole", "fence_post", "glass", "chimney", "roof_block"));
            int buried = 0, onWater = 0, outside = 0;
            for (String k : new String[]{"stall", "paddock", "pasture", "oval", "yard", "door", "home", "gate", "aisle"}) {
                for (int[] s : p.spots(k)) {
                    Cell c = last.get(key(s[0], s[1], s[2]));
                    Cell g = last.get(key(s[0], 0, s[2]));
                    Cell head = last.get(key(s[0], s[1] + 1, s[2]));
                    if (c != null && solid.contains(c.m)) { buried++; System.out.println("    " + t + k + " が " + c.m + " に埋まっている " + Arrays.toString(s)); }
                    if (head != null && solid.contains(head.m)) buried++;
                    if (g != null && (g.m.equals("water") || g.m.equals("trough_edge"))) onWater++;
                    if (s[0] < p.minX || s[0] > p.maxX || s[2] < p.minZ || s[2] > p.maxZ) outside++;
                }
            }
            check(buried == 0, t + "地点が壁や柵に埋まっていない(" + buried + ")");
            check(onWater == 0, t + "地点が水場の上ではない(" + onWater + ")");
            check(outside == 0, t + "地点が敷地の中");
            // 門から玄関までが石畳でつながる
            int[] gate = p.spot1("gate"), door = p.spot1("door");
            Set<String> path = new HashSet<>();
            for (Map.Entry<String, Cell> e : last.entrySet()) if (e.getValue().y == 0 && e.getValue().m.equals("path")) path.add(key(e.getValue().x, 0, e.getValue().z));
            boolean reach = reachable(path, gate[0], gate[2] , door[0], door[2]);
            check(reach, t + "門から玄関まで石畳がつながる");
            // 厩舎の入口(通路の端)にも
            int[] aisle = p.spot1("aisle");
            check(reachable(path, gate[0], gate[2], aisle[0] - 1, aisle[2]), t + "門から厩舎の入口まで石畳がつながる");
            // 馬房は2頭分ずつ重ならない
            Set<String> st = new HashSet<>();
            for (int[] s : p.spots("stall")) st.add(key(s[0], 0, s[2]));
            check(st.size() == p.stalls(), t + "馬房の位置が重ならない");
            // 家にドアとベッドがある
            boolean door1 = false, bed = false;
            for (Cell c : p.cells) { if (c.m.equals("door_lower")) door1 = true; if (c.m.equals("bed_foot")) bed = true; }
            check(door1 && bed, t + "家にドアとベッド");
            // 成長
            check(p.stalls() > prevStalls && RanchBlueprint.width(lv) > prevW, t + "レベルが上がると広く・馬房が増える");
            check(RanchBlueprint.features(lv).size() >= prevFeatures, t + "特徴の説明");
            prevStalls = p.stalls(); prevW = RanchBlueprint.width(lv); prevFeatures = RanchBlueprint.features(lv).size();
            // 同じレベルは同じ設計図(決定的)
            Plan p2 = RanchBlueprint.build(lv);
            check(p2.cells.size() == p.cells.size() && p2.height == p.height, t + "設計図は決定的");
            check(p.height >= 6 && p.height < 40, t + "高さ " + p.height);
        }
        // 高いレベルほど凝っている(セル数)
        check(RanchBlueprint.build(5).cells.size() > RanchBlueprint.build(1).cells.size() * 2, "Lv5 は Lv1 の2倍以上の部品");
        // 敷地が大きくなっても、牧場どうしの最小間隔(96)以内
        check(RanchBlueprint.width(5) + 4 < RanchSites.spacing && RanchBlueprint.depth(5) + 4 < RanchSites.spacing, "Lv5 の敷地が最小間隔に収まる");
        // 回転
        int[] r = RanchBlueprint.rotate(3, -2, 0);
        check(r[0] == 3 && r[1] == -2, "回転0");
        int[] back = {3, -2};
        for (int i = 0; i < 4; i++) back = RanchBlueprint.rotate(back[0], back[1], 1);
        check(back[0] == 3 && back[1] == -2, "90度×4で元に戻る");
        int[] e = RanchBlueprint.rotate(1, 0, 1);
        check(e[0] == 0 && e[1] == 1, "東は南へ回る");
        check(RanchBlueprint.rotateFacing("N", 1).equals("E") && RanchBlueprint.rotateFacing("W", 1).equals("N") && RanchBlueprint.rotateFacing("S", 2).equals("N"), "向きの回転");
        int[] w = RanchSite.world(2, 1, 3, 100, 64, 200, 1);
        check(w[0] == 100 - 3 && w[1] == 65 && w[2] == 200 + 2, "ワールド座標への変換");
        int[] bnd = RanchSite.bounds(1, 0, 0, 1, 0);
        check(bnd[2] - bnd[0] == 2 * (RanchBlueprint.depth(1) / 2 + 2) && bnd[3] - bnd[1] == 2 * (RanchBlueprint.width(1) / 2 + 2), "回転すると保護範囲の縦横が入れ替わる");
    }

    static boolean reachable(Set<String> path, int sx, int sz, int tx, int tz) {
        // path は y=0 の石畳。始点・終点の周り(±1)の石畳に触れていればよい
        Deque<int[]> q = new ArrayDeque<>(); Set<String> seen = new HashSet<>();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (path.contains(key(sx + dx, 0, sz + dz))) { q.add(new int[]{sx + dx, sz + dz}); seen.add(key(sx + dx, 0, sz + dz)); }
        while (!q.isEmpty()) {
            int[] c = q.poll();
            if (Math.abs(c[0] - tx) <= 1 && Math.abs(c[1] - tz) <= 1) return true;
            int[][] d = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] dd : d) { String k = key(c[0] + dd[0], 0, c[1] + dd[1]); if (path.contains(k) && seen.add(k)) q.add(new int[]{c[0] + dd[0], c[1] + dd[1]}); }
        }
        return false;
    }

    static void schedule() {
        for (int lv : new int[]{1, 3, 5}) {
            Plan p = RanchBlueprint.build(lv);
            boolean night = true, covers = true, train = false, paddock = false, pasture = false, feed = false;
            for (int i = 0; i < 20; i++) {
                String id = "horse-" + i;
                List<RanchSchedule.Block> tl = RanchSchedule.timeline(id, lv, 3 + i, false, false);
                double end = 0;
                for (RanchSchedule.Block b : tl) { if (Math.abs(b.from - end) > 1e-9 || b.to < b.from) covers = false; end = b.to; }
                if (Math.abs(end - 24) > 1e-9) covers = false;
                if (RanchSchedule.activityAt(2.0, id, lv, 3, false, false) != RanchSchedule.Activity.STABLE) night = false;
                if (RanchSchedule.activityAt(23.0, id, lv, 3, false, false) != RanchSchedule.Activity.STABLE) night = false;
                for (RanchSchedule.Block b : tl) {
                    if (b.activity == RanchSchedule.Activity.TRAIN) train = true;
                    if (b.activity == RanchSchedule.Activity.PADDOCK) paddock = true;
                    if (b.activity == RanchSchedule.Activity.PASTURE) pasture = true;
                    if (b.activity == RanchSchedule.Activity.FEED) feed = true;
                }
                check(RanchSchedule.activityAt(10.0, id, lv, 3, true, false) == RanchSchedule.Activity.STABLE, "怪我の馬は昼も厩舎(" + id + ")");
            }
            check(covers, "Lv" + lv + ": 予定表が24時間を隙間なく覆う");
            check(night, "Lv" + lv + ": 夜は厩舎");
            check(paddock && pasture && feed, "Lv" + lv + ": 放牧場・放牧地・ごはんがある");
            check(train == (lv >= 4), "Lv" + lv + ": 調教コースは Lv4 から(" + train + ")");
            // 目的地は設計図の地点
            Set<String> valid = new HashSet<>();
            for (List<int[]> l : p.spots.values()) for (int[] s : l) valid.add(key(s[0], s[1], s[2]));
            boolean ok = true;
            for (RanchSchedule.Activity ac : RanchSchedule.Activity.values()) for (int idx = 0; idx < 20; idx++) for (int step = 0; step < 6; step++) {
                int[] t = RanchSchedule.target(p, ac, idx, step);
                if (t == null || !valid.contains(key(t[0], t[1], t[2]))) ok = false;
            }
            check(ok, "Lv" + lv + ": 目的地がすべて設計図の地点");
            // 馬房の数だけ別々の馬房に入る
            Set<String> used = new HashSet<>();
            for (int idx = 0; idx < p.stalls(); idx++) { int[] t = RanchSchedule.target(p, RanchSchedule.Activity.STABLE, idx, 0); used.add(key(t[0], t[1], t[2])); }
            check(used.size() == p.stalls(), "Lv" + lv + ": 馬ごとに別の馬房");
            int[] over = RanchSchedule.target(p, RanchSchedule.Activity.STABLE, p.stalls() + 3, 0);
            check(!p.spots("stall").stream().anyMatch(s -> Arrays.equals(s, over)), "Lv" + lv + ": 馬房があふれた馬は放牧地にいる");
        }
        // 疲れた馬は調教しない
        Plan p5 = RanchBlueprint.build(5);
        boolean tr = false;
        for (int i = 0; i < 30; i++) for (RanchSchedule.Block b : RanchSchedule.timeline("t" + i, 5, 2, false, true)) if (b.activity == RanchSchedule.Activity.TRAIN) tr = true;
        check(!tr, "疲れた馬は調教コースに出ない");
        check(RanchSchedule.hourText(13.5).equals("13:30") && RanchSchedule.hourText(25).equals("1:00"), "時刻の表示");
    }

    static void sites() throws Exception {
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-ranch"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        RanchSites rs = new RanchSites(data, eco);
        long now = 1_000_000_000L;
        RanchSites.landX = 0; RanchSites.landZ = 0; RanchSites.blocked = null;
        eco.setBalance("u1", 100_000L * Money.K); eco.setBalance("u2", 100_000L * Money.K); eco.setBalance("u3", 500);

        Ranch.Res r = rs.requestBuild("u1", "Alice", "minecraft:overworld", null, null, 0, now);
        check(r.ok, "自動で建設を申請");
        RanchSite s1 = rs.get("u1");
        check(s1 != null && s1.state.equals(RanchSite.P_BUILD) && !s1.placed() && s1.level == 1, "建設待ちの状態");
        check(!rs.requestBuild("u1", "Alice", "minecraft:overworld", null, null, 0, now).ok, "1人1つまで");
        check(rs.pending().size() == 1, "待ちの注文が1件");
        check(!rs.requestUpgrade("u1", now).ok, "工事中はアップグレードできない");
        rs.complete("u1", 70, now + 1000);
        s1 = rs.get("u1");
        check(s1.built() && s1.y == 70 && rs.pending().isEmpty(), "完成すると営業中");

        // 2人目は間隔をあけて自動配置
        check(rs.requestBuild("u2", "Bob", "minecraft:overworld", null, null, 1, now).ok, "2人目の申請");
        RanchSite s2 = rs.get("u2");
        check(Math.max(Math.abs(s2.x - s1.x), Math.abs(s2.z - s1.z)) >= RanchSites.spacing, "牧場どうしが最小間隔以上はなれる");
        rs.complete("u2", 65, now + 2000);
        check(rs.get("u2").rot == 1, "向きを保存");
        // 手動指定: 近すぎる・遠い
        check(!rs.requestBuild("u3", "Carol", "minecraft:overworld", s1.x + 30, s1.z + 10, 0, now).ok, "近すぎる場所は不可");
        RanchSites.blocked = (x, z) -> x > 1000;
        // 26.4版の仕様: 明示座標は競馬場・端の判定で事前に拒否しない(建築側が近くの安全な陸地へ再配置する)。自動配置と canPlace は従来どおり避ける
        check(!rs.canPlace("minecraft:overworld", 2000, 2000, "u3"), "置けない場所(競馬場など)は canPlace で不可");
        check(rs.canPlace("minecraft:overworld", -500, -500, "u3"), "離れた場所は canPlace で可");
        check(rs.canPlaceNearby("minecraft:overworld", 2000, 2000, "u3"), "再探索用は別牧場との距離だけ見る");
        check(rs.requestBuild("u3", "Carol", "minecraft:overworld", 2000, 2000, 0, now).ok, "明示座標は受け付け(建築側で再配置)");
        rs.setLocation("u3", -500, 64, -500);
        check(rs.get("u3").x == -500 && rs.get("u3").y == 64, "再配置した座標を保存");
        rs.complete("u3", 64, now);
        RanchSites.blocked = null;

        // アップグレード
        long b0 = eco.balance("u1");
        check(rs.requestUpgrade("u1", now).ok, "Lv2へ申請");
        check(eco.balance("u1") == b0 - RanchBlueprint.costTo(2), "費用を引き落とす(" + RanchBlueprint.costTo(2) + "G)");
        check(rs.get("u1").state.equals(RanchSite.P_UPGRADE) && rs.get("u1").level == 1, "完成までレベルは変わらない");
        rs.complete("u1", 70, now + 5000);
        check(rs.get("u1").level == 2 && rs.get("u1").built(), "完成でLv2");
        // 失敗すると返金して元に戻る
        long b1 = eco.balance("u1");
        rs.requestUpgrade("u1", now);
        rs.fail("u1", "テスト失敗", now);
        check(eco.balance("u1") == b1 && rs.get("u1").level == 2 && rs.get("u1").built() && rs.get("u1").message.equals("テスト失敗"), "失敗で返金・元の状態");
        // 所持金不足
        check(!rs.requestUpgrade("u3", now).ok, "所持金が足りないとアップグレードできない");
        check(eco.balance("u3") == 500, "不足のときは引き落とさない");
        // 最高レベルまで
        eco.setBalance("u2", 10_000_000L * Money.K);
        for (int i = 0; i < 4; i++) { check(rs.requestUpgrade("u2", now).ok, "u2 のアップグレード" + i); rs.complete("u2", 65, now + 10_000 + i); }
        check(rs.get("u2").level == 5 && !rs.requestUpgrade("u2", now).ok, "最高レベル(5)で止まる");

        // 引っ越し
        Horse h = StarterHorses.foal(11, Sex.FILLY, now - 100_000_000L, "h-u2", data.skills);
        h.ownerUuid = "u2"; h.ownerName = "Bob"; h.farmPos = "old,0,0,0"; data.saveHorse(h);
        long bal = eco.balance("u2");
        RanchSite o = rs.get("u2"); int ox = o.x, oz = o.z;
        check(rs.requestMove("u2", "minecraft:overworld", null, null, 2, now + 20_000).ok, "引っ越しの申請");
        check(eco.balance("u2") == bal - RanchSites.moveFee, "引っ越し代を引き落とす");
        RanchSite mv = rs.get("u2");
        check(mv.state.equals(RanchSite.P_MOVE) && mv.hasPrev && mv.prevX == ox && mv.prevZ == oz && mv.prevLevel == 5 && mv.level == 5, "旧い場所を覚えている・レベルは維持");
        check(Math.max(Math.abs(mv.x - ox), Math.abs(mv.z - oz)) >= 0 && (mv.x != ox || mv.z != oz), "新しい場所は別の場所");
        rs.complete("u2", 80, now + 30_000);
        mv = rs.get("u2");
        check(mv.built() && !mv.hasPrev && mv.y == 80 && mv.moves == 1 && mv.lastMoveMs == now + 30_000, "引っ越し完了");
        Horse hh = data.horse("h-u2");
        int[] yard = RanchBlueprint.build(5).spot1("yard");
        int[] ww = mv.world(yard[0], yard[1], yard[2]);
        check(hh.farmPos.equals("minecraft:overworld," + ww[0] + "," + ww[1] + "," + ww[2]), "馬の帰る場所が新しい牧場の庭に: " + hh.farmPos);
        check(!rs.requestMove("u2", "minecraft:overworld", null, null, 0, now + 40_000).ok, "引っ越しの間隔(クールタイム)");
        check(RanchSites.moveLeftMs(mv, now + 40_000) > 0 && RanchSites.moveLeftMs(mv, now + 30_000 + RanchSites.moveCooldownMs + 1) == 0, "クールタイムの計算");
        // 引っ越しの失敗: 元の場所に戻り返金
        eco.setBalance("u1", 50_000L * Money.K);
        RanchSite a1 = rs.get("u1"); int ax = a1.x, az = a1.z;
        long cooldown = RanchSites.moveCooldownMs; RanchSites.moveCooldownMs = 0;
        long bb = eco.balance("u1");
        check(rs.requestMove("u1", "minecraft:overworld", null, null, 3, now + 50_000).ok, "u1 の引っ越し申請");
        rs.fail("u1", "場所が悪い", now + 51_000);
        RanchSite af = rs.get("u1");
        check(af.x == ax && af.z == az && af.built() && !af.hasPrev && eco.balance("u1") == bb, "引っ越し失敗で元の場所・返金");
        RanchSites.moveCooldownMs = cooldown;
        // 所持金不足の引っ越し
        eco.setBalance("u3", 10);
        RanchSites.moveCooldownMs = 0;
        check(!rs.requestMove("u3", "minecraft:overworld", null, null, 0, now).ok && eco.balance("u3") == 10, "引っ越し代が足りない");
        RanchSites.moveCooldownMs = cooldown;
        // 取り壊し
        check(rs.requestDemolish("u3", now).ok && rs.get("u3").state.equals(RanchSite.P_DEMOLISH), "取り壊しを申請");
        rs.complete("u3", 0, now);
        check(rs.get("u3") == null, "取り壊したら土地が空く");
        check(rs.requestBuild("u3", "Carol", "minecraft:overworld", null, null, 0, now).ok, "取り壊し後は建て直せる");
        // 建設の失敗は記録を消して返金
        rs.fail("u3", "x", now);
        check(rs.get("u3") == null, "建設に失敗したら記録を消す");
        // 永続化
        RanchSites again = new RanchSites(data, eco);
        check(again.get("u1") != null && again.get("u2").level == 5 && again.get("u2").y == 80, "再読み込みしても残る");
        // 画面用
        Map<String, Object> v = rs.view("u1", now + 100_000);
        check(Json.b(v, "has", false) && Json.i(v, "level", 0) == 2 && Json.l(v, "upgradeCost", 0) == RanchBlueprint.costTo(3) && v.get("next") != null, "view: レベルと次の費用");
        Map<String, Object> v0 = rs.view("nobody", now);
        check(!Json.b(v0, "has", true) && Json.b(v0, "canBuild", false) && Json.list(v0, "levels").size() == 5, "view: 牧場がない人");
        Map<String, Object> v5 = rs.view("u2", now + 100_000);
        check(v5.get("next") == null && Json.l(v5, "upgradeCost", 0) == -1, "view: 最高レベルでは次がない");
        // 時計
        RanchSites.clockHour = 13.25;
        check(Math.abs(RanchSites.hourNow(now) - 13.25) < 1e-9, "牧場の時計");
        RanchSites.clockHour = -1;
    }
}
