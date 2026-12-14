package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.core.Jobs.Job;
import com.keiba.core.ScoutPaddock.Rec;
import com.keiba.mc.block.ModBlocks;
import com.keiba.mc.entity.RaceHorseEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * 馬探放牧ブロックのゲーム側: 置いた馬探屋の「捕まえた馬」を、ブロックの上へ瞬間移動で集め、設定した半径の中だけで動くように見張る。
 * ブロックを壊すと見張りは止まり、馬はそのまま残る。別の場所に置き直すと、そこへ集まる(ひとり1つ)。
 * 置ける・設定できるのは持ち主(馬探屋)だけ。壊せるのも持ち主と管理者だけ(Protection)。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。
 */
public final class PaddockService {
    private final KeibaServer ks;
    private final Map<String, Integer> missing = new HashMap<>();
    private final Random rnd = new Random();
    private int beat;

    public PaddockService(KeibaServer ks) { this.ks = ks; }

    private GameData data() { return ks.data(); }
    private static String dimOf(ServerLevel lv) { return lv.dimension().identifier().toString(); }

    private ServerLevel levelOf(String dim) {
        try {
            return ks.server().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 名簿に載っている馬(牧場の自動移動から外す)。 */
    public boolean holds(String horseId) { return data().paddock.holds(horseId); }

    public boolean isActive(String uuid) { return data().paddock.isActive(uuid); }

    // ------------------------------------------------------------------ 置く・壊れる

    /** ブロックが置かれた。置けなければ false(呼んだ側がブロックを取り除いて返す)。 */
    public boolean onPlaced(ServerPlayer sp, ServerLevel lv, BlockPos pos) {
        String me = sp.getStringUUID();
        Rec old = data().paddock.get(me);
        if (old != null && old.active) {   // 本当にまだ残っているか(別の場所のブロックが消えていれば、置き直しとして扱う)
            ServerLevel ol = levelOf(old.dim);
            BlockPos op = new BlockPos(old.x, old.y, old.z);
            boolean same = old.dim.equals(dimOf(lv)) && op.equals(pos);
            boolean stillThere = ol != null && ol.hasChunkAt(op) && ol.getBlockState(op).is(ModBlocks.SCOUT_PADDOCK.get());
            if (!same && !stillThere) data().paddock.deactivate(me);
        }
        Jobs.Res r = data().paddock.place(me, dimOf(lv), pos.getX(), pos.getY(), pos.getZ(), ks.now());
        if (!r.ok) {
            sp.sendSystemMessage(KeibaServer.line("§c[放牧ブロック] " + r.msg));
            return false;
        }
        gather(sp.getStringUUID(), lv, pos);
        sp.sendSystemMessage(KeibaServer.line("§6[放牧ブロック] §f" + r.msg + "。ブロックを右クリックで、範囲を変えられます"));
        return true;
    }

    /** 持ち主の捕まえた馬を、全員ブロックのまわりへ集める。 */
    public void gather(String uuid, ServerLevel lv, BlockPos pos) {
        Rec r = data().paddock.get(uuid);
        if (r == null) return;
        for (Horse h : data().scout.caught(uuid)) {
            data().paddock.addHeld(uuid, h.id);
            moveInto(h, lv, pos, Math.max(1, r.radius * 0.6));
        }
    }

    private void moveInto(Horse h, ServerLevel lv, BlockPos c, double r) {
        double[] s = Spots.around(lv, c.getX(), c.getY(), c.getZ(), r, rnd);
        RaceHorseEntity e = ks.ranch().entityOf(h.id);
        if (e != null && !e.isRemoved() && e.level() == lv) e.teleportTo(s[0], s[1], s[2]);
        else ks.ranch().spawnEntity(lv, h, new Vec3(s[0], s[1], s[2]));
    }

    /** 捕まえた馬を迎える: ブロックを置いていれば、そこへ。置いていなければ false(ふつうの迎え方にする)。 */
    public boolean receiveCaught(ServerPlayer sp, Horse h) {
        String me = sp.getStringUUID();
        Rec r = data().paddock.get(me);
        if (r == null || !r.active) return false;
        ServerLevel lv = levelOf(r.dim);
        if (lv == null || !lv.hasChunkAt(new BlockPos(r.x, r.y, r.z))) return false;
        data().saveHorse(h);
        data().paddock.addHeld(me, h.id);
        moveInto(h, lv, new BlockPos(r.x, r.y, r.z), Math.max(1, r.radius * 0.6));
        return true;
    }

    // ------------------------------------------------------------------ 見張り(毎秒)

    public void tick(long now) {
        beat++;
        for (Rec r : data().paddock.all()) {
            if (!r.active) continue;
            ServerLevel lv = levelOf(r.dim);
            if (lv == null) continue;
            BlockPos c = new BlockPos(r.x, r.y, r.z);
            if (!lv.hasChunkAt(c)) continue;
            if (!lv.getBlockState(c).is(ModBlocks.SCOUT_PADDOCK.get())) {   // 壊された: 馬はそのまま
                data().paddock.deactivate(r.uuid);
                continue;
            }
            double rad = r.radius;
            for (Horse h : data().scout.caught(r.uuid)) {
                RaceHorseEntity e = ks.ranch().entityOf(h.id);
                if (e == null) {
                    int n = missing.merge(h.id, 1, Integer::sum);
                    if (n >= 4) { missing.remove(h.id); moveInto(h, lv, c, Math.max(1, rad * 0.6)); }
                    continue;
                }
                missing.remove(h.id);
                if (e.isRaceScript() || e.isVehicle() || e.isLeashed()) continue;
                if (e.level() != lv) { moveInto(h, lv, c, Math.max(1, rad * 0.6)); continue; }
                double dx = e.getX() - (c.getX() + 0.5), dz = e.getZ() - (c.getZ() + 0.5);
                double d2 = dx * dx + dz * dz;
                if (d2 > (rad + 4) * (rad + 4)) moveInto(h, lv, c, Math.max(1, rad * 0.6));
                else if (d2 > rad * rad) e.getNavigation().moveTo(c.getX() + 0.5, c.getY() + 1, c.getZ() + 0.5, 1.0);
            }
        }
    }

    // ------------------------------------------------------------------ 画面(持ち主だけ)

    public void open(ServerPlayer sp, ServerLevel lv, BlockPos pos) {
        Rec r = data().paddock.at(dimOf(lv), pos.getX(), pos.getY(), pos.getZ());
        if (r == null) { sp.sendSystemMessage(KeibaServer.line("§7この放牧ブロックは、まだ働いていません(置いた馬探屋が壊して置き直すと働きます)")); return; }
        if (!r.uuid.equals(sp.getStringUUID())) {
            sp.sendSystemMessage(KeibaServer.line("§7これは、ほかの馬探屋の放牧ブロックです。設定できるのは置いた人だけです"));
            return;
        }
        ks.ui().openJob(sp, "job:paddock");
    }

    private static List<Object> blocks() { return new ArrayList<>(); }
    private static Map<String, Object> h(String t) { return Json.map("t", "h", "text", t); }
    private static Map<String, Object> p(String t) { return Json.map("t", "p", "text", t); }
    private static Map<String, Object> dim(String t) { return Json.map("t", "dim", "text", t); }
    private static Map<String, Object> kv(String k, String v) { return Json.map("t", "kv", "k", k, "v", v); }
    private static Map<String, Object> gap() { return Json.map("t", "gap"); }
    @SafeVarargs
    private static Map<String, Object> btns(Map<String, Object>... items) { return Json.map("t", "btns", "items", new ArrayList<Object>(Arrays.asList((Object[]) items))); }
    private static Map<String, Object> btn(String label, String action, Object... args) { return Json.map("label", label, "action", action, "args", Json.map(args), "on", true); }
    private static Map<String, Object> panel(String title, List<Object> bl) { return Json.map("title", title, "blocks", bl); }
    private static Map<String, Object> res(String msg, boolean ok) { return Json.map("msg", msg, "ok", ok, "next", "babel", "nextArg", "job:paddock"); }

    public Map<String, Object> screen(ServerPlayer pl) {
        List<Object> bl = blocks();
        Rec r = data().paddock.get(pl.getStringUUID());
        if (r == null || !r.active) {
            bl.add(p("放牧ブロックを置いていません。バベルの受付で受け取って、好きな場所に置いてください(ひとり1つ)。"));
            bl.add(btns(btn("閉じる", "babel.job.close")));
            return panel("馬探放牧ブロック", bl);
        }
        int held = 0; for (Horse h : data().scout.caught(r.uuid)) held++;
        bl.add(p("捕まえた馬が、このブロックのまわりに集まります。馬は、下の範囲の外へは出られません(出ると戻されます)。"));
        bl.add(kv("場所", r.x + ", " + r.y + ", " + r.z));
        bl.add(kv("集まっている馬", held + "頭"));
        bl.add(kv("範囲(半径)", r.radius + " ブロック(" + ScoutPaddock.rMin() + "〜" + ScoutPaddock.rMax() + ")"));
        bl.add(btns(btn("-5", "babel.job.pdr", "d", -5), btn("-1", "babel.job.pdr", "d", -1), btn("+1", "babel.job.pdr", "d", 1), btn("+5", "babel.job.pdr", "d", 5)));
        bl.add(gap());
        bl.add(btns(btn("全員をここに集める", "babel.job.pdgather"), btn("閉じる", "babel.job.close")));
        bl.add(dim("ブロックを壊すと、馬はその場所に残ります。別の場所に置き直すと、そこへ全員が集まります。置けるのは1つだけで、設定できるのは置いた人だけです。"));
        return panel("馬探放牧ブロック", bl);
    }

    public Map<String, Object> action(ServerPlayer pl, String act, Map<String, Object> a) {
        String me = pl.getStringUUID();
        Rec r = data().paddock.get(me);
        if (r == null || !r.active) return res("放牧ブロックを置いていません", false);
        switch (act) {
            case "pdr": {
                Jobs.Res x = data().paddock.setRadius(me, r.radius + Json.i(a, "d", 0));
                return res(x.msg, x.ok);
            }
            case "pdgather": {
                ServerLevel lv = levelOf(r.dim);
                if (lv == null || !lv.hasChunkAt(new BlockPos(r.x, r.y, r.z))) return res("ブロックの場所が読み込まれていません。近づいてください", false);
                gather(me, lv, new BlockPos(r.x, r.y, r.z));
                return res("捕まえた馬を集めました", true);
            }
            default: return res("そんな操作はありません", false);
        }
    }
}
