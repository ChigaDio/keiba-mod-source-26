package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.core.Enums.Location;
import com.keiba.mc.KeibaConfig;
import com.keiba.mc.entity.RaceHorseEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * 牧場の馬の暮らし。RanchSchedule(1日の予定表)に従って、馬を厩舎・放牧場・放牧地・調教コースへ歩かせる。
 * - レースに出ている馬・乗られている馬・リードで引かれている馬・怪我の馬の移動は邪魔しない(怪我は厩舎の予定)。
 * - 歩けない(道が無い)ときや、一定時間たどり着けないときは、その場へ移す。
 * - 牧場の時計は、マイクラの昼夜(コンフィグで現実時刻にもできる)。
 * UNVERIFIED: この環境で Minecraft/NeoForge に対してコンパイルしていない。PathNavigation#moveTo
 * の戻り値、
 * ServerLevel#isLoaded/hasChunk の挙動は実機で確認が必要。
 */
public final class RanchLife {
    private static final long STEP_MS = 120_000L; // 2分ごとに目的地を変える(うろうろする)
    private static final long GIVE_UP_MS = 45_000L; // たどり着けなければ移す

    private final KeibaServer ks;
    private int ticks;

    /** 馬ごとの直近の指示(同じ指示を何度も出さない・たどり着かなければ移す)。 */
    private static final class Order {
        String key = "";
        long at;
        int[] to;
    }

    private final Map<String, Order> orders = new HashMap<>();
    private final Map<String, Integer> missing = new HashMap<>();

    public RanchLife(KeibaServer ks) {
        this.ks = ks;
    }

    // ------------------------------------------------------------------ 時計

    /** 牧場の時計を更新する(毎秒)。マイクラの時刻 0 は 6:00。 */
    public void updateClock() {
        if (!KeibaConfig.RANCH_WORLD_CLOCK.get()) {
            RanchSites.clockHour = -1;
            return;
        }
        ServerLevel ow = ks.server().overworld();
        if (ow == null) {
            RanchSites.clockHour = -1;
            return;
        }
        long t = ow.getLevelData().getGameTime() % 24000L;
        RanchSites.clockHour = ((t / 1000.0) + 6.0) % 24.0;
    }

    // ------------------------------------------------------------------
    // 毎tick(KeibaServer から1秒ごと)

    public void tick(long now) {
        ticks++;
        updateClock();
        if (!KeibaConfig.RANCH_HORSES_MOVE.get())
            return;
        if (ticks % 5 != 0)
            return; // 5秒ごと
        RanchSites rs = ks.sites();
        for (RanchSite s : rs.all()) {
            if (!s.built() || !s.placed())
                continue; // 工事中は動かさない
            try {
                manage(s, now, false);
            } catch (RuntimeException e) {
                /* 次の周期で再開 */ }
        }
    }

    // ------------------------------------------------------------------ 配置

    /** 建築・引っ越し・改築のあと: その牧場の馬を、いまの予定の場所へ置く(エンティティが無ければ出す)。 */
    public void settle(RanchSite s, boolean force) {
        try {
            manage(s, ks.now(), force);
        } catch (RuntimeException ignored) {
        }
    }

    private ServerLevel levelOf(String dim) {
        try {
            return ks.server().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private List<Horse> residents(String uuid) {
        List<Horse> l = new ArrayList<>();
        for (Horse h : ks.data().horsesOf(uuid))
            if (!h.deceased && h.location == Location.FARM && !ks.paddock().holds(h.id))   // 馬探放牧ブロックで見ている馬は、牧場の自動移動に入れない
                l.add(h);
        l.sort(Comparator.comparing(h -> h.id));
        return l;
    }

    /** force=true: 距離に関わらず目的地へ置く(新築・引っ越し直後)。 */
    private void manage(RanchSite s, long now, boolean force) {
        ServerLevel lv = levelOf(s.dim);
        if (lv == null)
            return;
        RanchBlueprint.Plan plan = RanchBlueprint.build(s.appearance());
        int[] yardL = plan.spot1("yard");
        if (yardL == null)
            return;
        int[] yw = s.world(yardL[0], yardL[1], yardL[2]);
        if (!force && !lv.hasChunk(yw[0] >> 4, yw[2] >> 4))
            return; // 誰もいなくて読み込まれていない牧場は動かさない
        double hour = RanchSites.hourNow(now);
        int day = (int) (Ops.active() ? Ops.dayIndex(now) : now / 86_400_000L);
        int step = (int) (now / STEP_MS);
        int[] bb = s.bounds(4);
        int idx = 0;
        for (Horse h : residents(s.ownerUuid)) {
            int myIdx = idx++;
            boolean injured = h.injuredUntilMs > now, tired = h.fatigue >= 70;
            RanchSchedule.Activity a = RanchSchedule.activityAt(hour, h.id, s.appearance(), day, injured, tired);
            int[] tl = RanchSchedule.target(plan, a, myIdx, step);
            if (tl == null)
                tl = yardL;
            int[] tw = s.world(tl[0], tl[1], tl[2]);
            Vec3 to = new Vec3(tw[0] + 0.5, tw[1], tw[2] + 0.5);

            RaceHorseEntity e = ks.ranch().entityOf(h.id);
            if (e == null) {
                // 見つからない。読み込まれている牧場の中で、2回続けて見つからなければ出す(別のチャンクにいるだけのとき二重に出さない)
                int n = missing.merge(h.id, 1, Integer::sum);
                if (force || n >= 3) {
                    ks.ranch().spawnEntity(lv, h, to);
                    missing.remove(h.id);
                    orders.remove(h.id);
                }
                continue;
            }
            missing.remove(h.id);
            if (e.isRaceScript() || e.isVehicle() || e.isLeashed())
                continue;
            if (e.level() != lv) {
                if (force)
                    e.teleportTo(lv, to.x, to.y, to.z, java.util.Set.of(), e.getYRot(), e.getXRot(), false);
                continue;
            }
            boolean inside = e.getX() >= bb[0] && e.getX() <= bb[2] + 1 && e.getZ() >= bb[1] && e.getZ() <= bb[3] + 1;
            if (!inside && !force)
                continue; // 牧場の外へ連れ出されている馬は、そのままにする

            Order o = orders.computeIfAbsent(h.id, k -> new Order());
            String key = a.name() + ":" + tw[0] + ":" + tw[2];
            double d2 = e.distanceToSqr(to);
            if (force) {
                e.teleportTo(to.x, to.y, to.z);
                e.getNavigation().stop();
                o.key = key;
                o.at = now;
                o.to = tw;
                continue;
            }
            if (!key.equals(o.key)) {
                o.key = key;
                o.at = now;
                o.to = tw;
                if (d2 > 4.0) {
                    boolean ok = e.getNavigation().moveTo(to.x, to.y, to.z, 0.9);
                    if (!ok) {
                        e.teleportTo(to.x, to.y, to.z);
                        e.getNavigation().stop();
                    }
                }
            } else if (d2 > 36.0 && now - o.at > GIVE_UP_MS) {
                e.teleportTo(to.x, to.y, to.z);
                e.getNavigation().stop();
                o.at = now; // 道が塞がれているとき
            }
        }
    }

    /** 馬が別の持ち主・別の場所に変わったときなどに、古い指示を捨てる。 */
    public void forget(String horseId) {
        orders.remove(horseId);
        missing.remove(horseId);
    }
}
