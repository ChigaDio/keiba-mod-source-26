package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.entity.KeibaNpcEntity.Role;
import com.keiba.mc.entity.ModEntities;
import com.keiba.mc.entity.RaceHorseEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * バベルの塔の係の暮らし: マンション階のコンシェルジュ(清掃・朝の届け物・ルームサービス)、倉庫階の倉庫番(見回り・壁の補修・迷子の馬)、
 * 全階の不審者の通報。計算は core の {@link Concierge}。ここは係のNPCの動き・演出・品物の受け渡し。
 * 軽さのための決まり: 係の姿は「その階にプレイヤーがいるとき」だけ出す(いなければ消す・保存しない)。サーバー全体で conc.entity.cap 体まで。
 * 清掃は演出だけ(ブロックは一切動かさない)。壁の補修の「ひび」は、破壊の進み具合の表示だけで、ブロックは壊れない。
 * UNVERIFIED: Minecraft/NeoForge に対してコンパイルしていない。
 */
public final class ConciergeService {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private final KeibaServer ks;
    private long lastTick, lastEye, lastExpire;
    private final Map<Integer, Crew> crews = new HashMap<>();
    private final Random rnd = new Random();
    private final Map<String, Long> horseSeen = new HashMap<>(), horseSkip = new HashMap<>();

    private static final class Crew {
        final int floor; KeibaNpcEntity npc; String mode = "idle"; long until, nextAt, nextRepair, begin, work; int stage, idx, room; double[] dest;
        String parcel = ""; String ownerId = ""; List<int[]> path = new ArrayList<>(); int[] spot; UUID horse;
        Crew(int floor) { this.floor = floor; }
    }

    public ConciergeService(KeibaServer ks) { this.ks = ks; }

    private Babel babel() { return ks.trade() == null ? null : ks.trade().babel; }
    private Concierge conc() { return ks.trade() == null ? null : ks.trade().conc; }

    private ServerLevel level(String dim) {
        try { return ks.server().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim))); } catch (RuntimeException e) { return null; }
    }

    // ================================================================== 毎秒

    public void tick(long now) {
        if (now - lastTick < 1000) return;
        lastTick = now;
        Babel b = babel(); Concierge c = conc();
        if (b == null || c == null || !Concierge.enabled()) { cleanup(); return; }
        BabelPlan plan = b.plan(); Babel.Tower tw = b.tower();
        if (plan == null || !tw.built) { cleanup(); return; }
        ServerLevel lv = level(tw.dim);
        if (lv == null) { cleanup(); return; }
        try {
            Map<Integer, List<ServerPlayer>> by = new TreeMap<>();
            for (ServerPlayer sp : lv.players()) {
                if (sp.isSpectator()) continue;
                int x = (int) Math.floor(sp.getX()), y = (int) Math.floor(sp.getY()), z = (int) Math.floor(sp.getZ());
                if (!plan.inBox(x, y, z)) continue;
                int f = plan.floorOfY(y);
                if (f < BabelPlan.STORAGE_FIRST || f > BabelPlan.MANSION_LAST) continue;
                by.computeIfAbsent(f, k -> new ArrayList<>()).add(sp);
            }
            eyes(plan, by, now);
            if (now - lastExpire > 60_000L) { lastExpire = now; int n = c.expire(now); if (n > 0) LOG.info("[keiba] ルームサービスの期限切れを返金: " + n + "件"); }
            Set<Integer> want = new HashSet<>();
            int cap = (int) TradeSettings.l("conc.entity.cap");
            for (Map.Entry<Integer, List<ServerPlayer>> e : by.entrySet()) {
                int f = e.getKey();
                boolean mansion = BabelPlan.zone(f).equals("mansion");
                if (!mansion && (TradeSettings.l("conc.keeper.on") == 0)) continue;
                Crew cr = crews.get(f);
                if (cr == null) { if (crews.size() >= cap) continue; cr = new Crew(f); crews.put(f, cr); }
                want.add(f);
                if (!alive(cr)) { spawn(lv, plan, cr, mansion); if (!alive(cr)) continue; }
                if (cr.mode.equals("warn")) { stepWarn(lv, cr, now); continue; }
                if (mansion) stepConcierge(lv, plan, c, cr, e.getValue(), now); else stepKeeper(lv, plan, c, cr, e.getValue(), now);
            }
            for (Iterator<Map.Entry<Integer, Crew>> it = crews.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<Integer, Crew> e = it.next();
                if (!want.contains(e.getKey())) { drop(e.getValue()); it.remove(); }
            }
        } catch (RuntimeException ex) { LOG.warn("[keiba] コンシェルジュ・倉庫番のtickに失敗: " + ex); }
    }

    private boolean alive(Crew c) { return c.npc != null && !c.npc.isRemoved(); }

    private void drop(Crew c) { if (alive(c)) c.npc.discard(); c.npc = null; }

    private void cleanup() { for (Crew c : crews.values()) drop(c); crews.clear(); }

    private int[] post(BabelPlan plan, int floor, boolean mansion) {
        int h = BabelPlan.hub(floor);
        return new int[]{plan.ox + (mansion ? 3 : -3), plan.slabY(floor) + 1 + BabelPlan.base(floor), plan.oz - (h + 1)};
    }

    private void spawn(ServerLevel lv, BabelPlan plan, Crew cr, boolean mansion) {
        int[] p = post(plan, cr.floor, mansion);
        BlockPos at = new BlockPos(p[0], p[1], p[2]);
        if (!lv.isLoaded(at) || !lv.getBlockState(at.below()).isSolid()) return;
        KeibaNpcEntity e = ModEntities.NPC.get().create(lv, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (e == null) return;
        e.setSpectator(true);   // 保存しない(消えても困らない)
        e.setPos(p[0] + 0.5, p[1], p[2] + 0.5);
        e.setRole(mansion ? Role.ATTENDANT : Role.STABLEHAND);
        e.setSilks(mansion ? 0x7A5C2E : 0x3F6B4A);
        e.setDisplayName(mansion ? "§6ルームサービス" : "§e倉庫番");
        e.setStaffKey("conc:" + cr.floor);
        e.setIdleWander(false);
        lv.addFreshEntity(e);
        cr.npc = e; cr.mode = "idle"; cr.until = 0;
    }

    // ================================================================== 不審者の通報(全階)

    private void eyes(BabelPlan plan, Map<Integer, List<ServerPlayer>> by, long now) {
        if (now - lastEye < 2000) return;
        lastEye = now;
        Concierge c = conc();
        if (TradeSettings.l("conc.report.on") == 0) return;
        for (List<ServerPlayer> l : by.values()) for (ServerPlayer sp : l) {
            int x = (int) Math.floor(sp.getX()), y = (int) Math.floor(sp.getY()), z = (int) Math.floor(sp.getZ());
            BabelPlan.Room in = plan.roomAt(x, y, z);
            int room = 0; boolean inside = false;
            if (in != null) { room = in.number; inside = true; }
            else {
                int f = plan.floorOfY(y);
                for (BabelPlan.Room r : BabelPlan.rooms(f)) {
                    double dx = sp.getX() - (plan.ox + r.frontX + 0.5), dz = sp.getZ() - (plan.oz + r.frontZ + 0.5);
                    double rad = TradeSettings.get("conc.report.radius");
                    if (dx * dx + dz * dz <= rad * rad) { room = r.number; break; }
                }
            }
            int wl = c.warnLevel(sp.getStringUUID(), room, inside, AdminService.isAdmin(sp) || sp.isCreative(), now);
            if (wl > 0) warn(plan, sp, room, inside, wl, now);
            Concierge.Report rep = c.watch(sp.getStringUUID(), sp.getGameProfile().name(), room, inside, AdminService.isAdmin(sp) || sp.isCreative(), now);
            if (rep == null) continue;
            announce(rep, sp);
        }
    }

    /** 他人の部屋の前・中にいる人への注意: 言葉と音、そして階の係が歩いてそばまで来て声をかける(いそがしい係は来ない)。 */
    private void warn(BabelPlan plan, ServerPlayer sp, int room, boolean inside, int level, long now) {
        Babel.RoomDoc d = babel().roomDoc(room);
        String who = d.ownerName == null || d.ownerName.isEmpty() ? "他のお客様" : d.ownerName + "様";
        String say = level == 1
                ? (inside ? "お客様、こちらは" + who + "のお部屋の中でございます。お出になってください" : "お客様、こちらは" + who + "のお部屋でございます。ご用でしょうか?")
                : (inside ? "恐れ入りますが、すぐにお部屋からお出になってください。このままですと、持ち主にお知らせします" : "恐れ入りますが、お引き取りください。このままですと、持ち主にお知らせします");
        sp.sendSystemMessage(KeibaServer.line((level == 1 ? "§e[コンシェルジュ] §f" : "§c[コンシェルジュ] §f") + say));
        Snd.play(sp.level(), sp.getX(), sp.getY(), sp.getZ(), "block.note_block.bell", 0.7f, level == 1 ? 1.2f : 0.7f);
        Crew cr = crews.get(room / 100);
        if (cr == null || !alive(cr)) return;
        if (TradeSettings.l("conc.warn.walk") == 0 || !(cr.mode.equals("idle") || cr.mode.equals("walk"))) { cr.npc.say(say.length() > 24 ? say.substring(0, 24) + "…" : say, 80); return; }
        cr.mode = "warn"; cr.ownerId = sp.getStringUUID(); cr.begin = now; cr.work = 0; cr.stage = 0; cr.until = now + 15_000L; cr.room = room; cr.idx = level;
    }

    /** 注意に向かう: 相手のそばまで歩く → 向き合って声をかける → しばらくそばにいて、持ち場へ戻る。 */
    private void stepWarn(ServerLevel lv, Crew cr, long now) {
        KeibaNpcEntity n = cr.npc;
        net.minecraft.world.entity.player.Player pl = null;
        try { pl = lv.getPlayerByUUID(UUID.fromString(cr.ownerId)); } catch (IllegalArgumentException e) { }
        if (pl == null || pl.isRemoved() || now > cr.until + (cr.stage == 1 ? 4000L : 0L)) { cr.mode = "idle"; cr.nextAt = now + 1500L; return; }
        double d2 = n.distanceToSqr(pl.getX(), pl.getY(), pl.getZ());
        if (cr.stage == 0) {
            if (d2 > 9.0) {
                if (now - cr.work > 1000L) { cr.work = now; n.walkTo(pl.position(), WALK + 0.1); }
                return;
            }
            n.getNavigation().stop();
            n.getLookControl().setLookAt(pl, 30f, 30f);
            Babel.RoomDoc d = babel().roomDoc(cr.room);
            String who = d.ownerName == null || d.ownerName.isEmpty() ? "他のお客様" : d.ownerName + "様";
            n.say(cr.idx == 1 ? "こちらは" + who + "のお部屋です" : "お引き取りください!", 90);
            cr.stage = 1; cr.work = now + 3500L; cr.until = now + 4000L;
            return;
        }
        n.getNavigation().stop();
        n.getLookControl().setLookAt(pl, 30f, 30f);
        if (now >= cr.work) { cr.mode = "idle"; cr.nextAt = now + 1500L; }
    }

    private void announce(Concierge.Report rep, ServerPlayer culprit) {
        String t = "§c[コンシェルジュ] §f不審な方を見かけました: " + rep.text();
        ServerPlayer owner = ks.server().getPlayerList().getPlayer(UUID.fromString(rep.owner));
        if (owner != null) owner.sendSystemMessage(KeibaServer.line(t));
        for (ServerPlayer ad : ks.server().getPlayerList().getPlayers()) if (ad != owner && AdminService.isAdmin(ad)) ad.sendSystemMessage(KeibaServer.line(t));
        culprit.sendSystemMessage(KeibaServer.line("§e[コンシェルジュ] §fここは他のお客様のお部屋です。警備に伝えました。お引き取りください"));
        Snd.play(culprit.level(), culprit.getX(), culprit.getY(), culprit.getZ(), "block.bell.use", 0.9f, 0.8f);
        Crew cr = crews.get(rep.room / 100);
        if (cr != null && alive(cr)) cr.npc.say("不審な方がいます!", 80);
    }

    // ================================================================== コンシェルジュ(マンション)

    private static final double WALK = 1.25;   // 係の歩く速さ(1.0 が ふつう)

    private void stepConcierge(ServerLevel lv, BabelPlan plan, Concierge c, Crew cr, List<ServerPlayer> here, long now) {
        KeibaNpcEntity n = cr.npc;
        Set<String> onFloor = new HashSet<>(); for (ServerPlayer sp : here) onFloor.add(sp.getStringUUID());
        // 頼まれた品が用意できたら、掃除の途中でも先にお届け(掃除はあとでやり直す)
        if (cr.mode.equals("clean")) {
            for (Concierge.Parcel p : c.deliverable(cr.floor, now))
                if (!p.isMorning() && onFloor.contains(p.owner)) { abortClean(lv, plan, cr); startDeliver(cr, p, now); break; }
        }
        switch (cr.mode) {
            case "deliver": deliver(lv, plan, c, cr, here, now); return;
            case "clean": clean(lv, plan, c, cr, here, now); return;
            default: break;
        }
        if (now < cr.nextAt) return;
        // 1) 届け物(持ち主がこの階にいるもの)
        for (Concierge.Parcel p : c.deliverable(cr.floor, now)) {
            if (!onFloor.contains(p.owner)) continue;
            startDeliver(cr, p, now);
            n.say("お届けにあがります", 60);
            return;
        }
        // 2) 清掃(住人がこの階にいる部屋)
        List<Integer> due = c.dueRooms(cr.floor, onFloor::contains, now);
        if (!due.isEmpty()) {
            BabelPlan.Room r = BabelPlan.room(due.get(0));
            if (r != null) {
                cr.mode = "clean"; cr.room = r.number; cr.stage = 0; cr.begin = now; cr.until = now + 45_000L; cr.path = Concierge.cleanPath(plan, r);
                n.walkTo(new Vec3(plan.ox + r.frontX + 0.5, plan.slabY(cr.floor) + 1, plan.oz + r.frontZ + 0.5), WALK);
                return;
            }
        }
        // 3) 待機(持ち場から離れていたら、歩いて戻る)
        int[] po = post(plan, cr.floor, true);
        if (n.distanceToSqr(po[0] + 0.5, po[1], po[2] + 0.5) > 16) n.walkTo(new Vec3(po[0] + 0.5, po[1], po[2] + 0.5), 1.0);
        cr.nextAt = now + 2000L;
    }

    private void startDeliver(Crew cr, Concierge.Parcel p, long now) {
        cr.mode = "deliver"; cr.parcel = p.id; cr.ownerId = p.owner; cr.begin = now; cr.until = now + TradeSettings.l("conc.deliver.sec") * 1000L; cr.stage = 0;
    }

    /** 部屋のドアを開け閉めする(係は合鍵をもつ)。 */
    private void door(ServerLevel lv, BabelPlan plan, BabelPlan.Room r, boolean open) {
        int y = plan.slabY(r.floor) + 1;
        BlockPos lo = new BlockPos(plan.ox + r.doorX, y, plan.oz + r.doorZ);
        if (!lv.isLoaded(lo)) return;
        boolean did = false;
        for (int k = 0; k < 2; k++) {
            BlockPos p = lo.above(k);
            net.minecraft.world.level.block.state.BlockState st = lv.getBlockState(p);
            if (st.getBlock() instanceof net.minecraft.world.level.block.DoorBlock && st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN)
                    && st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN) != open) {
                lv.setBlock(p, st.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN, open), 3);
                did = true;
            }
        }
        if (did) Snd.play(lv, lo.getX() + 0.5, lo.getY(), lo.getZ() + 0.5, open ? "block.wooden_door.open" : "block.wooden_door.close", 0.6f, 1.0f);
    }

    private void abortClean(ServerLevel lv, BabelPlan plan, Crew cr) {
        BabelPlan.Room r = BabelPlan.room(cr.room);
        if (r != null) door(lv, plan, r, false);
        cr.mode = "idle"; cr.nextAt = 0;
    }

    /**
     * 清掃: ①ドアの前まで歩く → ②ドアを開けて、部屋に入る(住人が中にいても入る) → ③部屋の中をまわって掃除 → ④歩いて出て、ドアを閉める。
     * テレポートは使わない(長く動けないときの最後の手段だけ)。
     */
    private void clean(ServerLevel lv, BabelPlan plan, Concierge c, Crew cr, List<ServerPlayer> here, long now) {
        KeibaNpcEntity n = cr.npc;
        BabelPlan.Room r = BabelPlan.room(cr.room);
        if (r == null) { cr.mode = "idle"; return; }
        double fx = plan.ox + r.frontX + 0.5, fz = plan.oz + r.frontZ + 0.5, fy = plan.slabY(cr.floor) + 1;
        if (now - cr.begin > 120_000L) {   // 2分たっても終わらない(ひっかかった): 外へ出して、掃除は済んだことにする
            door(lv, plan, r, false); n.teleportTo(fx, fy, fz); c.finishClean(cr.room, now); cr.mode = "idle"; cr.nextAt = now + 2000L; return;
        }
        switch (cr.stage) {
            case 0: {   // ドアの前へ歩く
                if (n.distanceToSqr(fx, fy, fz) > 5 && now < cr.until) { if (now % 5000 < 1000) n.walkTo(new Vec3(fx, fy, fz), WALK); return; }
                n.say("お掃除に参ります。失礼いたします", 80);
                door(lv, plan, r, true);
                Babel.RoomDoc d = babel().roomDoc(cr.room);
                ServerPlayer owner = d.vacant() ? null : ks.server().getPlayerList().getPlayer(UUID.fromString(d.owner));
                if (owner != null) owner.sendSystemMessage(KeibaServer.line("§6[コンシェルジュ] §f" + cr.room + "号室のお掃除に入ります(そのままでどうぞ)"));
                cr.stage = 1; cr.idx = 0; cr.until = now + 15_000L;
                int[] p0 = cr.path.get(0);
                n.walkTo(new Vec3(p0[0] + 0.5, p0[1], p0[2] + 0.5), 1.0);
                return;
            }
            case 1: {   // 部屋の中をまわる
                int[] p = cr.path.get(Math.min(cr.idx, cr.path.size() - 1));
                boolean there = n.distanceToSqr(p[0] + 0.5, p[1], p[2] + 0.5) < 2.5;
                if (!there && now < cr.until) { spark(lv, n); return; }
                if (there) { Snd.play(lv, p[0] + 0.5, p[1], p[2] + 0.5, "block.wool.hit", 0.5f, 1.0f + 0.1f * cr.idx); cr.work = now + stepMs(); cr.stage = 2; }
                else { cr.idx++; cr.until = now + 15_000L; }   // 行けない地点は飛ばす
                if (cr.idx >= cr.path.size()) { cr.stage = 3; cr.until = now + 20_000L; n.walkTo(new Vec3(fx, fy, fz), 1.0); }
                return;
            }
            case 2: {   // その場で掃く
                spark(lv, n);
                if (now < cr.work) return;
                cr.idx++;
                if (cr.idx >= cr.path.size()) { cr.stage = 3; cr.until = now + 20_000L; n.say("お掃除が終わりました", 60); n.walkTo(new Vec3(fx, fy, fz), 1.0); return; }
                int[] p = cr.path.get(cr.idx);
                n.walkTo(new Vec3(p[0] + 0.5, p[1], p[2] + 0.5), 0.9);
                cr.stage = 1; cr.until = now + 15_000L;
                return;
            }
            default: {   // ドアの外へ歩いて出る
                if (n.distanceToSqr(fx, fy, fz) > 5 && now < cr.until) return;
                door(lv, plan, r, false);
                Concierge.Parcel p = c.finishClean(cr.room, now);
                Snd.play(lv, fx, fy, fz, "entity.player.levelup", 0.4f, 1.6f);
                lv.sendParticles(ParticleTypes.HAPPY_VILLAGER, n.getX(), n.getY() + 1.2, n.getZ(), 8, 0.6, 0.5, 0.6, 0.0);
                cr.mode = "idle"; cr.nextAt = now + 1000L;
                if (p != null) startDeliver(cr, p, now);
            }
        }
    }

    private long stepMs() { return Math.max(1200L, TradeSettings.l("conc.clean.sec") * 1000L / 6); }

    private void spark(ServerLevel lv, KeibaNpcEntity n) {
        lv.sendParticles(ParticleTypes.HAPPY_VILLAGER, n.getX(), n.getY() + 1.0, n.getZ(), 2, 0.5, 0.4, 0.5, 0.0);
        if (rnd.nextInt(3) == 0) lv.sendParticles(ParticleTypes.CLOUD, n.getX(), n.getY() + 0.3, n.getZ(), 1, 0.4, 0.1, 0.4, 0.01);
    }

    /** お届け: お客様のそばまで歩いて渡す。長く着けないときだけ、そばへ移る。 */
    private void deliver(ServerLevel lv, BabelPlan plan, Concierge c, Crew cr, List<ServerPlayer> here, long now) {
        KeibaNpcEntity n = cr.npc;
        Concierge.Parcel p = c.parcel(cr.parcel);
        ServerPlayer owner = null; for (ServerPlayer sp : here) if (sp.getStringUUID().equals(cr.ownerId)) owner = sp;
        if (p == null || owner == null) { cr.mode = "idle"; cr.nextAt = now + 1000L; return; }
        double d2 = n.distanceToSqr(owner);
        if (d2 > 6) {
            if (now < cr.until) { n.walkTo(owner.position(), WALK); return; }
            n.teleportTo(owner.getX() + 1.5, owner.getY(), owner.getZ() + 1.5);   // 長く着けなかったときの最後の手段
        }
        handOver(lv, c, p, owner, n, now);
        cr.mode = "idle"; cr.nextAt = now + 1000L;
    }

    /** 品物を渡す(持ち物がいっぱいなら足元に置く)。 */
    private void handOver(ServerLevel lv, Concierge c, Concierge.Parcel p, ServerPlayer owner, KeibaNpcEntity n, long now) {
        String name = owner.getGameProfile().name();
        if (p.isMorning()) {
            for (String s : p.items) {
                String[] q = s.split(":"); Item it = item(q[0]); if (it == null) continue;
                give(owner, new ItemStack(it, Math.max(1, Integer.parseInt(q[1]))));
            }
            owner.sendSystemMessage(KeibaServer.line("§6[コンシェルジュ] §f朝のお届けです。今日もよい一日を"));
            n.say("おはようございます。朝のお届けです", 80);
        } else if (p.kind.equals("news")) {
            String why = ks.givePaperTo(owner);
            if (why != null) {
                c.cancel(p.owner, p.id);
                owner.sendSystemMessage(KeibaServer.line("§e[コンシェルジュ] §f新聞は、いま出ていません(" + why + ")。料金はお返ししました"));
                return;
            }
            n.say("新聞をお持ちしました", 60);
        } else {
            drink(owner, p.item);
            owner.sendSystemMessage(KeibaServer.line("§6[コンシェルジュ] §f" + Concierge.drinkName(p.item) + "をお持ちしました"));
            n.say(Concierge.drinkName(p.item) + "をどうぞ", 60);
        }
        Snd.play(lv, owner.getX(), owner.getY(), owner.getZ(), "entity.item.pickup", 0.6f, 1.0f);
        c.delivered(p.id, now);
    }

    private void drink(ServerPlayer o, String key) {
        Snd.play(o.level(), o.getX(), o.getY(), o.getZ(), "entity.generic.drink", 0.7f, 1.0f);
        switch (key) {
            case "coffee": o.addEffect(new MobEffectInstance(MobEffects.SPEED, 20 * 60, 0, true, false)); break;
            case "tea": o.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 20 * 15, 0, true, false)); break;
            case "cocoa": o.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 20 * 60, 0, true, false)); break;
            default: o.getFoodData().setFoodLevel(Math.min(20, o.getFoodData().getFoodLevel() + 6)); break;
        }
    }

    private static Item item(String id) {
        try { Item it = BuiltInRegistries.ITEM.getValue(Identifier.parse("minecraft:" + id)); return it; } catch (RuntimeException e) { return null; }
    }

    private static void give(ServerPlayer p, ItemStack st) {
        if (!p.getInventory().add(st)) p.drop(st, false, net.minecraft.util.Prediction.SERVER_ONLY);
    }

    // ================================================================== 倉庫番(倉庫の階)

    private void stepKeeper(ServerLevel lv, BabelPlan plan, Concierge c, Crew cr, List<ServerPlayer> here, long now) {
        KeibaNpcEntity n = cr.npc;
        switch (cr.mode) {
            case "repair": repair(lv, cr, now); return;
            case "horse": fetchHorse(lv, plan, c, cr, now); return;
            case "walk": {
                int[] t = cr.path.get(cr.idx % cr.path.size());
                if (n.distanceToSqr(t[0] + 0.5, t[1], t[2] + 0.5) < 6 || now > cr.until) { cr.mode = "idle"; cr.nextAt = now + 2500L; cr.idx++; }
                return;
            }
            default: break;
        }
        if (now < cr.nextAt) return;
        // 1) 迷子の馬
        RaceHorseEntity lost = findLost(lv, plan, cr, now);
        if (lost != null) { cr.mode = "horse"; cr.horse = lost.getUUID(); cr.stage = 0; cr.until = now + 40_000L; n.say("迷子の馬ですね。お連れします", 80); n.walkTo(lost.position(), 1.1); return; }
        // 2) 壁の補修
        if (TradeSettings.l("conc.keeper.on") != 0 && now >= cr.nextRepair) {
            int ri = rnd.nextInt(Math.max(1, BabelPlan.roomCount(cr.floor)));
            List<int[]> sp = Concierge.wallSpots(plan, cr.floor, ri);
            List<BabelPlan.Room> rs = BabelPlan.rooms(cr.floor);
            if (!sp.isEmpty() && !rs.isEmpty()) {
                BabelPlan.Room r = rs.get(Math.floorMod(ri, rs.size()));
                cr.spot = sp.get(rnd.nextInt(sp.size())); cr.mode = "repair"; cr.stage = 0; cr.begin = now; cr.work = 0; cr.until = now + 30_000L;
                // 立つ場所: 廊下側(ドアの前の位置を、傷の横にずらした所)。壁の中へは入れないので、必ずこの廊下側から直す
                int sx = cr.spot[0] + (plan.ox + r.frontX - (plan.ox + r.doorX)), sz = cr.spot[2] + (plan.oz + r.frontZ - (plan.oz + r.doorZ));
                cr.dest = new double[]{sx + 0.5, plan.slabY(cr.floor) + 1, sz + 0.5};
                n.setIdleWander(false);
                n.walkTo(new Vec3(cr.dest[0], cr.dest[1], cr.dest[2]), 1.1);
                return;
            }
        }
        // 3) 見回り
        if (cr.path.isEmpty() || cr.path.size() != BabelPlan.roomCount(cr.floor)) cr.path = Concierge.patrol(plan, cr.floor);
        if (cr.path.isEmpty()) return;
        int[] t = cr.path.get(cr.idx % cr.path.size());
        n.walkTo(new Vec3(t[0] + 0.5, t[1], t[2] + 0.5), 0.9);
        cr.mode = "walk"; cr.until = now + 12_000L;
    }

    /** 壁の傷をなおす: 近づいて、壁に「ひび」(破壊の進み具合の表示)を出し、直して消す。ブロックは壊れない。 */
    private void repair(ServerLevel lv, Crew cr, long now) {
        KeibaNpcEntity n = cr.npc;
        BlockPos wall = new BlockPos(cr.spot[0], cr.spot[1], cr.spot[2]);
        int id = n.getId();
        if (cr.stage == 0) {   // 傷の前まで歩く(着くまで直さない。30秒たっても着けなければ、今回はあきらめる)
            if (n.distanceToSqr(cr.dest[0], cr.dest[1], cr.dest[2]) > 4.0) {
                if (now > cr.until) { cr.mode = "idle"; cr.nextRepair = now + 60_000L; cr.nextAt = now + 2000L; return; }
                if (now - cr.work > 1500L) { cr.work = now; n.walkTo(new Vec3(cr.dest[0], cr.dest[1], cr.dest[2]), 1.1); }
                return;
            }
            n.getNavigation().stop();
            n.say("壁の傷をなおしています", 80);
            cr.stage = 1; cr.until = now + 700L; return;
        }
        // 作業中は、傷のほうを向いて、その場から動かない(押されて離れたら、歩いて戻る)
        n.getLookControl().setLookAt(wall.getX() + 0.5, wall.getY() + 0.5, wall.getZ() + 0.5);
        if (n.distanceToSqr(cr.dest[0], cr.dest[1], cr.dest[2]) > 9.0) { if (lv.isLoaded(wall)) lv.destroyBlockProgress(id, wall, -1); cr.stage = 0; cr.begin = now; cr.until = now + 30_000L; return; }
        if (now < cr.until) return;
        if (cr.stage <= 9) {
            if (lv.isLoaded(wall)) lv.destroyBlockProgress(id, wall, Math.min(9, cr.stage));
            Snd.play(lv, wall.getX() + 0.5, wall.getY(), wall.getZ() + 0.5, "block.stone.hit", 0.6f, 0.9f + 0.05f * cr.stage);
            lv.sendParticles(ParticleTypes.CLOUD, wall.getX() + 0.5, wall.getY() + 0.5, wall.getZ() + 0.5, 1, 0.3, 0.3, 0.3, 0.0);
            cr.stage++; cr.until = now + 600L; return;
        }
        if (lv.isLoaded(wall)) lv.destroyBlockProgress(id, wall, -1);   // ひびを消す(直った)
        Snd.play(lv, wall.getX() + 0.5, wall.getY(), wall.getZ() + 0.5, "block.anvil.use", 0.4f, 1.4f);
        lv.sendParticles(ParticleTypes.HAPPY_VILLAGER, wall.getX() + 0.5, wall.getY() + 0.5, wall.getZ() + 0.5, 6, 0.4, 0.4, 0.4, 0.0);
        cr.mode = "idle"; cr.nextRepair = now + TradeSettings.l("conc.repair.sec") * 1000L + rnd.nextInt(30_000); cr.nextAt = now + 2000L;
    }

    /** 迷子の馬: 持ち主から遠い・持ち主がいない・乗られていない・リードもない馬を見つけたら、少し置いて、連れ戻す。 */
    private RaceHorseEntity findLost(ServerLevel lv, BabelPlan plan, Crew cr, long now) {
        int y0 = plan.slabY(cr.floor);
        AABB box = new AABB(plan.ox - 60, y0, plan.oz - 60, plan.ox + 61, y0 + BabelPlan.FH, plan.oz + 61);
        for (RaceHorseEntity h : lv.getEntitiesOfClass(RaceHorseEntity.class, box)) {
            if (h.isRemoved() || h.isVehicle() || h.isLeashed() || h.isRaceScript() || h.isWild() || h.isUnbound()) continue;
            Horse hd = ks.data().horse(h.getHorseId());
            if (hd == null || hd.ownerUuid == null || hd.ownerUuid.isEmpty()) continue;
            String key = h.getUUID().toString();
            Long skip = horseSkip.get(key); if (skip != null && now < skip) continue;
            ServerPlayer owner = null;
            try { owner = ks.server().getPlayerList().getPlayer(UUID.fromString(hd.ownerUuid)); } catch (IllegalArgumentException e) { continue; }
            boolean near = owner != null && owner.level() == lv && owner.distanceToSqr(h) < TradeSettings.get("conc.horse.dist") * TradeSettings.get("conc.horse.dist");
            if (near) { horseSeen.remove(key); continue; }
            Long first = horseSeen.putIfAbsent(key, now);
            if (first == null || now - first < TradeSettings.l("conc.horse.waitSec") * 1000L) continue;   // しばらく置かれていたら迷子とみなす
            return h;
        }
        return null;
    }

    /** 迷子の馬: 馬のそばへ歩き、持ち主の所へ一緒に歩いて連れていく(馬も歩く)。長くかかるときだけ、最後に馬を移す。 */
    private void fetchHorse(ServerLevel lv, BabelPlan plan, Concierge c, Crew cr, long now) {
        KeibaNpcEntity n = cr.npc;
        net.minecraft.world.entity.Entity ent = lv.getEntity(cr.horse);
        if (!(ent instanceof RaceHorseEntity h) || h.isRemoved()) { cr.mode = "idle"; cr.nextAt = now + 2000L; return; }
        Horse hd = ks.data().horse(h.getHorseId());
        String key = h.getUUID().toString();
        if (hd == null) { cr.mode = "idle"; return; }
        if (cr.stage == 0) {   // 馬のそばへ歩く
            if (n.distanceToSqr(h) > 9 && now < cr.until) { n.walkTo(h.position(), WALK); return; }
            Jobs.Res r = c.lostHorse(hd.ownerUuid, hd.ownerName, now);
            if (!r.ok) { horseSkip.put(key, now + 120_000L); cr.mode = "idle"; cr.nextAt = now + 3000L; return; }   // 間隔・料金のため、しばらく見送る
            // 行き先: 持ち主がこの階にいればそのそば・なければ借りている部屋の前・なければ階の到着点
            int y = plan.slabY(cr.floor) + 1;
            BabelPlan.Room mine = null;
            for (Babel.RoomDoc d : babel().roomsOf(hd.ownerUuid)) if (d.number / 100 == cr.floor) mine = BabelPlan.room(d.number);
            ServerPlayer owner = null; try { owner = ks.server().getPlayerList().getPlayer(UUID.fromString(hd.ownerUuid)); } catch (IllegalArgumentException e) { /* ignore */ }
            double tx, ty, tz;
            if (owner != null && owner.level() == lv && plan.floorOfY((int) Math.floor(owner.getY())) == cr.floor) { tx = owner.getX() + 2; ty = owner.getY(); tz = owner.getZ() + 2; }
            else if (mine != null) { tx = plan.ox + mine.frontX + 0.5; ty = y; tz = plan.oz + mine.frontZ + 0.5; }
            else { int[] ar = plan.arrival(cr.floor); tx = ar[0] + 0.5; ty = ar[1]; tz = ar[2] + 0.5; }
            cr.dest = new double[]{tx, ty, tz}; cr.stage = 1; cr.until = now + 60_000L;
            n.say("こちらへどうぞ。お連れします", 80);
            if (owner != null) owner.sendSystemMessage(KeibaServer.line("§e[倉庫番] §f迷子の馬「" + hd.name + "」をお連れします"));
            return;
        }
        double[] d = cr.dest;
        n.walkTo(new Vec3(d[0], d[1], d[2]), 1.0);
        h.getNavigation().moveTo(d[0], d[1], d[2], 1.1);
        double dd = h.distanceToSqr(d[0], d[1], d[2]);
        if (dd > 12 && now < cr.until) return;
        if (dd > 12) h.teleportTo(d[0], d[1], d[2]);   // 60秒かけても着けなかった(道がふさがれている): 最後の手段
        Snd.play(lv, d[0], d[1], d[2], "entity.horse.ambient", 0.8f, 1.0f);
        lv.sendParticles(ParticleTypes.HAPPY_VILLAGER, d[0], d[1] + 1.2, d[2], 8, 0.6, 0.5, 0.6, 0.0);
        n.say("連れ戻しました", 60);
        horseSeen.remove(key);
        cr.mode = "idle"; cr.nextAt = now + 3000L;
    }

    // ================================================================== ルームサービスの注文(画面)

    /** babel.rs: 新聞・飲み物を頼む。部屋はその階に借りている部屋。 */
    public Map<String, Object> orderAction(ServerPlayer pl, Map<String, Object> a) {
        int floor; try { floor = Integer.parseInt(Json.str(a, "floor", "")); } catch (NumberFormatException e) { floor = 0; }
        String back = "concierge:" + floor;
        Concierge c = conc(); Babel b = babel();
        if (c == null || b == null) return Json.map("msg", "ルームサービスは今お休みです", "ok", false, "next", "babel", "nextArg", "lift");
        int room = 0;
        for (Babel.RoomDoc d : b.roomsOf(pl.getStringUUID())) if (d.number / 100 == floor) room = d.number;
        if (room == 0) return Json.map("msg", "この階にお部屋をお持ちの方のサービスです", "ok", false, "next", "babel", "nextArg", back);
        Jobs.Res r = c.order(pl.getStringUUID(), pl.getGameProfile().name(), room, Json.str(a, "kind", ""), Json.str(a, "item", ""), ks.now());
        return Json.map("msg", r.msg, "ok", r.ok, "next", "babel", "nextArg", back);
    }

    public int crewCount() { return crews.size(); }
}
