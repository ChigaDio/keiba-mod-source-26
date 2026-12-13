package com.keiba.core;
/** MC側(コンパイルできない環境)が呼ぶコアの関数の形を、コンパイルだけで固定しておく(実行はしない)。mc 側でコアを呼ぶ式を変えたらここも合わせる。 */
import java.util.*;
public final class McBridgeCheck {
    static void f(TradeHub t, long now, String id, String uuid, Horse h, GameData data) {
        ProducerFarms farms = t.farms; CpuOwners cpus = t.cpus;
        CpuOwner o = farms.get(id);
        for (CpuOwner x : farms.list()) { String s = x.id; }
        for (CpuOwner x : farms.pendingBuilds()) { }
        farms.markBuilt(id, true);
        Ranch.Res r = farms.placeSite(id, "minecraft:overworld", 1, 2, 3, 0, true); boolean ok = r.ok; String m = r.message;
        r = farms.unplaceSite(id); r = farms.delete(id, now);
        int g = farms.generateNow(id, now); int b = farms.breedNow(id, now);
        farms.addPoints(uuid, id, 5, now);
        double p = farms.points(uuid, id); String lab = ProducerFarms.levelLabel(farms.level(uuid, id));
        String u = t.uuidByName("x");
        Map<String, Object> n = cpus.counts(o, now); Object foal = n.get("FOAL");
        CpuOwner sv = cpus.save(CpuOwner.fromMap(Json.map("name", "a")), true, now);
        List<Horse> hs = cpus.loadAll(o);
        CpuOwner.Cat c = CpuOwner.catOf(h, now, Training.CFG.yearMs);
        FarmProfile fp = o.farm; boolean pl = fp.placed && fp.built; String dim = fp.dim; int x = fp.x, y = fp.y, z = fp.z, rot = fp.rot;
        String uu = o.uuid(); String nm = o.name, rn = o.ranchName; boolean en = o.enabled;
        int[] sw = FarmPlan.spotWorld(x, y, z, rot, "door"); int[] bd = FarmPlan.bounds(x, z, rot, 3); int[] lp = FarmPlan.local(x, z, rot, 1, 2);
        int[] pw = FarmPlan.world(x, y, z, rot, 1, 2, 3); float yaw = FarmPlan.yawToGate(rot) + FarmPlan.yawToBack(rot);
        int[] ps = FarmPlan.paddockSlot(3); boolean ins = FarmPlan.inside(1, 2);
        int[] fw = SaleHallPlan.forward(rot), rt = SaleHallPlan.right(rot);
        cpus.runSlotNow(now);
        h.saleRef.isEmpty(); h.pregnantUntilMs++; h.registeredRaceId.isEmpty(); h.deceased = h.deceased; Enums.Location lc = h.location;
        String fs = FarmRules.studDeny(uuid, h, now); long fee = FarmRules.studFee(uuid, h); FarmRules.onStud(uuid, h, fee, now);
        Map<String, Object> tf = TicketFace.lookup(data, "id", false); List<String> tl = TicketFace.lines(tf);
        String tt = Json.str(tf, "typeLabel", "") + Json.str(tf, "combo", "") + Json.str(tf, "id", ""); int tx = Json.i(tf, "typeIndex", 1); List<Object> tq = Json.list(tf, "qr");
    }

    /** 新聞・大型ビジョン(MC側が使う形)の署名確認 */
    static void g(RaceFactory.Prepared pr, long now, RaceInstance inst, RaceDef def, Venue v) {
        Map<String, Object> pf = PaperFace.build(pr, now); List<String> pl = PaperFace.lines(pf); boolean ho = PaperFace.hasOdds(pf);
        String pid = PaperFace.instanceId(pf); String ttl = PaperFace.TITLE;
        VisionBoard.Board b = VisionBoard.build(inst, def, v, pr, 0L, true);
        VisionBoard.Phase ph = b.phase; String sg = b.signature(); int nr = b.rows.size();
        for (VisionLayout.Slot s : VisionLayout.layout(b)) { String a = s.name + s.align + s.off + s.dy + s.scale + VisionLayout.comp(s.lines, s.colors); }
        String c1 = VisionLayout.summon("d", "v", "t", 0, 0, 0, 1, "center", VisionLayout.yaw(0, 1)); String c2 = VisionLayout.setText("d", "v", "t", "[]"); String c3 = VisionLayout.killAll("d", "v");
        int[] r = VisionLayout.right(0, 1);
    }
}
