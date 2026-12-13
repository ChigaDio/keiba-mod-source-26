package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.core.CpuOwner.Cat;
import com.keiba.core.Enums.Location;
import com.keiba.mc.KeibaConfig;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.entity.KeibaNpcEntity.Role;
import com.keiba.mc.entity.ModEntities;
import com.keiba.mc.entity.RaceHorseEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * 生産牧場の「舞台」。建った牧場に、牧場主(母屋の中)と厩務員(厩舎の中)のNPCを出し、
 * 放牧地に持ち馬を(最大 8 頭)放す。NPC に触ると牧場の画面(友好度・馬のコメント・頼み込み)が開く。
 * プレイヤーが近くにいないときは NPC も馬も出さない(馬のデータはコアが管理しているので、見えなくても取引は進む)。
 * セールに出た馬は SaleStage の搬入が引き取る。買われた馬は SaleStage.relocate が買い手の牧場へ送る。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。
 */
public final class FarmStage {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private static final int SHOW_MAX = 8;

    private final KeibaServer ks;
    private final Map<String, List<String>> shown = new HashMap<>(); // farmId → 放牧地に出している馬のID
    private final Map<String, Long> refreshAt = new HashMap<>();
    private long nextAt = 0;

    public FarmStage(KeibaServer ks) {
        this.ks = ks;
    }

    private ServerLevel levelOf(String dim) {
        try {
            return ks.server().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String key(String farmId, String tag) {
        return "farm:" + farmId + ":" + tag;
    }

    private Vec3 spot(CpuOwner o, String name) {
        FarmProfile f = o.farm;
        int[] w = FarmPlan.spotWorld(f.x, f.y, f.z, f.rot, name);
        return w == null ? null : new Vec3(w[0] + 0.5, w[1], w[2] + 0.5);
    }

    private boolean playerNear(ServerLevel lv, Vec3 p) {
        double r = KeibaConfig.SALE_NPC_RANGE.get();
        for (ServerPlayer sp : lv.players()) {
            double dx = sp.getX() - p.x, dz = sp.getZ() - p.z;
            if (dx * dx + dz * dz <= r * r)
                return true;
        }
        return false;
    }

    private KeibaNpcEntity findNpc(ServerLevel lv, Vec3 near, String key) {
        List<KeibaNpcEntity> l = lv.getEntitiesOfClass(KeibaNpcEntity.class, new AABB(near, near).inflate(100),
                n -> key.equals(n.getStaffKey()));
        if (l.isEmpty())
            return null;
        for (int i = 1; i < l.size(); i++)
            l.get(i).discard();
        return l.get(0);
    }

    private KeibaNpcEntity ensureNpc(ServerLevel lv, Vec3 at, String key, Role role, String name, int silks,
            float yaw) {
        if (!lv.isLoaded(BlockPos.containing(at.x, at.y, at.z)))
            return null;
        KeibaNpcEntity n = findNpc(lv, at, key);
        if (n != null)
            return n;
        n = ModEntities.NPC.get().create(lv, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (n == null)
            return null;
        n.setPos(at.x, at.y, at.z);
        n.setYRot(yaw);
        n.setXRot(0f);
        n.setYHeadRot(yaw);
        n.setRole(role);
        n.setDisplayName(name);
        if (silks != 0)
            n.setSilks(silks);
        n.setStaffKey(key);
        n.setSpectator(true); // 保存しない・遠くなら消える
        n.setIdleWander(false);
        n.setHome(BlockPos.containing(at.x, at.y, at.z), 3);
        lv.addFreshEntity(n);
        return n;
    }

    /** 毎tick(KeibaServer から)。2秒ごとに様子を見る。 */
    public void tick(long now) {
        if (ks.trade() == null || now < nextAt)
            return;
        nextAt = now + 2_000L;
        for (CpuOwner o : ks.trade().farms.list()) {
            try {
                tickFarm(o, now);
            } catch (Throwable t) {
                LOG.error("[keiba] 生産牧場の舞台でエラー: " + o.id, t);
            }
        }
    }

    private void tickFarm(CpuOwner o, long now) {
        FarmProfile f = o.farm;
        if (!f.placed || !f.built || !o.enabled) {
            clearHorses(o.id);
            return;
        }
        ServerLevel lv = levelOf(f.dim);
        Vec3 door = spot(o, "door");
        if (lv == null || door == null)
            return;
        if (!KeibaConfig.SALE_NPCS.get() || !playerNear(lv, door)) {
            clearHorses(o.id);
            return;
        }
        Vec3 owner = spot(o, "owner"), groom = spot(o, "groom");
        String shop = o.ranchName.isEmpty() ? o.name : o.ranchName;
        if (owner != null)
            ensureNpc(lv, owner, key(o.id, "owner"), Role.CLERK, o.name + "(" + shop + ")", 0,
                    FarmPlan.yawToGate(f.rot));
        if (groom != null)
            ensureNpc(lv, groom, key(o.id, "groom"), Role.STABLEHAND, "厩務員", 0, FarmPlan.yawToBack(f.rot));
        if (now >= refreshAt.getOrDefault(o.id, 0L)) {
            refreshAt.put(o.id, now + 15_000L);
            refreshHorses(o, lv, now);
        }
    }

    private static int order(Cat c) {
        return c == Cat.STALLION ? 0 : c == Cat.MARE ? 1 : c == Cat.FOAL ? 2 : 3;
    }

    /** 放牧地に出す馬を選び直す(売れた・出品された馬は外し、足りなければ補う)。 */
    private void refreshHorses(CpuOwner o, ServerLevel lv, long now) {
        FarmProfile f = o.farm;
        List<String> cur = shown.computeIfAbsent(o.id, k -> new ArrayList<>());
        // 外す: もう農場にいない・出品された・他人の馬になった馬(エンティティは SaleStage が扱うので、ここでは消さない)
        cur.removeIf(id -> {
            Horse h = ks.data().horse(id);
            return h == null || !o.uuid().equals(h.ownerUuid) || !h.saleRef.isEmpty() || h.location != Location.FARM
                    || h.deceased;
        });
        if (cur.size() >= SHOW_MAX) {
            keepInPaddock(o, lv, cur);
            return;
        }
        List<Horse> cand = new ArrayList<>();
        for (Horse h : ks.trade().cpus.loadAll(o)) {
            if (cur.contains(h.id) || !h.saleRef.isEmpty() || h.location != Location.FARM || h.pregnantUntilMs > 0
                    || !h.registeredRaceId.isEmpty())
                continue;
            Cat c = CpuOwner.catOf(h, now, Training.CFG.yearMs);
            if (c != null)
                cand.add(h);
        }
        cand.sort(Comparator.comparingInt((Horse h) -> order(CpuOwner.catOf(h, now, Training.CFG.yearMs)))
                .thenComparing(h -> h.id));
        for (Horse h : cand) {
            if (cur.size() >= SHOW_MAX)
                break;
            cur.add(h.id);
        }
        keepInPaddock(o, lv, cur);
    }

    private void keepInPaddock(CpuOwner o, ServerLevel lv, List<String> ids) {
        FarmProfile f = o.farm;
        for (int i = 0; i < ids.size(); i++) {
            Horse h = ks.data().horse(ids.get(i));
            if (h == null)
                continue;
            RaceHorseEntity e = ks.ranch().entityOf(h.id);
            if (e != null && e.level() == lv) {
                int[] lp = FarmPlan.local(f.x, f.z, f.rot, (int) Math.floor(e.getX()), (int) Math.floor(e.getZ()));
                if (FarmPlan.inside(lp[0], lp[1]))
                    continue; // 柵の中にいる馬はそのまま
            }
            int[] ps = FarmPlan.paddockSlot(i);
            int[] w = FarmPlan.world(f.x, f.y, f.z, f.rot, ps[0], ps[1], 0);
            if (!lv.isLoaded(new BlockPos(w[0], w[1], w[2])))
                continue;
            ks.ranch().spawnEntity(lv, h, new Vec3(w[0] + 0.5, w[1], w[2] + 0.5));
        }
    }

    /** プレイヤーが離れた・牧場がなくなったとき: 放牧地の馬を引っ込める。 */
    private void clearHorses(String farmId) {
        List<String> cur = shown.remove(farmId);
        refreshAt.remove(farmId);
        if (cur == null)
            return;
        for (String id : cur) {
            Horse h = ks.data().horse(id);
            if (h != null && h.saleRef.isEmpty() && h.location == Location.FARM)
                ks.ranch().despawnEntity(id);
        }
    }

    public void onBuilt(String farmId) {
        nextAt = 0;
        refreshAt.remove(farmId);
    }

    /** 牧場を削除・場所を外したとき: NPC と馬を片づける。 */
    public void clear(CpuOwner o) {
        clearHorses(o.id);
        FarmProfile f = o.farm;
        ServerLevel lv = levelOf(f.dim);
        Vec3 door = spot(o, "door");
        if (lv == null || door == null)
            return;
        String pre = "farm:" + o.id + ":";
        for (KeibaNpcEntity n : lv.getEntitiesOfClass(KeibaNpcEntity.class, new AABB(door, door).inflate(100),
                x -> x.getStaffKey().startsWith(pre)))
            n.discard();
    }

    /** NPC に触ったとき(KeibaNpcEntity から)。 */
    public void interact(ServerPlayer sp, String staffKey) {
        String[] p = staffKey.split(":");
        if (p.length < 3) {
            ks.ui().open(sp, "pfarms", "");
            return;
        }
        CpuOwner o = ks.trade().farms.get(p[1]);
        if (o == null) {
            ks.ui().open(sp, "pfarms", "");
            return;
        }
        ks.ui().open(sp, "pfarm", o.id);
    }

    /** 牧場の保護範囲(Protection から)。 */
    public static int[] protectBounds(FarmProfile f) {
        return FarmPlan.bounds(f.x, f.z, f.rot, 3);
    }
}
