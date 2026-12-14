package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.core.Enums.Location;
import com.keiba.mc.KeibaConfig;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.entity.KeibaNpcEntity.Role;
import com.keiba.mc.entity.ModEntities;
import com.keiba.mc.entity.RaceHorseEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * セールの「舞台」。コアの Sales/Trade が出す出来事(hook)を、Minecraft の NPC・馬・席の動きにする。
 *
 * 搬入(RECEIVING): 受け取り係が出品者の牧場へ馬を引き取りに行き(牧場にいない馬は会場の入口に出る)、会場の放牧地へ離す。
 * 競り(AUCTION) :
 * 司会がリングの正面の台に立つ。コンピューター馬主のNPCが席に座る。1頭ずつ引き手が馬をリングへ連れて行き、司会が口上と値を読み上げる。
 * 結果(RESULT) : 落札なら買い手の牧場へ、売れ残りなら出品者の牧場へ、引き手が出口まで連れて行ってから送り届ける。
 *
 * コアのフックは別スレッド(Web)から呼ばれることがあるので、出来事はキューに積んでサーバースレッドで処理する。
 * プレイヤーが近くにいないときは演出を省いて、馬のデータと位置だけを正しくする。
 * UNVERIFIED: この環境では Minecraft/NeoForge
 * に対してコンパイルしていない。PathNavigation・リード・ArmorStand の座席・
 * teleportTo の署名は実機のビルドで確認が必要。
 */
public final class SaleStage {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");

    private final KeibaServer ks;
    private int ticks;

    /** コアの出来事(必要な値はその場で写しておく)。 */
    private static final class Ev {
        String eventId, venueId, kind;
        int lotNo;
        String horseId = "", horseName = "", bidderUuid = "", bidderName = "", sellerName = "", status = "";
        long bid, price;
    }

    private final ConcurrentLinkedQueue<Ev> evQ = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<String> relocQ = new ConcurrentLinkedQueue<>();

    /** 搬入中の馬1頭の動き。 */
    private static final class Move {
        String horseId, venueId;
        int slot;
        long startAt, until;
        int stage;
        UUID npc;
        long walkSince;
    }

    private final Map<String, Move> moves = new LinkedHashMap<>();
    /** リングに出ている馬(横取りされないよう、送り出すまで牧場へは戻さない) → 会場ID */
    private final Map<String, String> holding = new HashMap<>();
    /** 送り出しの予約(馬ID → 実際に牧場へ送る時刻) */
    private final Map<String, Long> relocAt = new HashMap<>();
    /** 引き手の動き(会場ID → 馬ID) */
    private final Map<String, String> ringHorse = new HashMap<>();
    private final Map<String, Long> ringSince = new HashMap<>();
    private final Map<String, Long> cleanupAt = new HashMap<>();
    private final Map<String, Integer> paddockCount = new HashMap<>();

    private static final class Seat {
        UUID player;
        UUID stand;
        String venueId;
    }

    private final Map<UUID, Seat> seated = new HashMap<>();

    public SaleStage(KeibaServer ks) {
        this.ks = ks;
    }

    // ------------------------------------------------------------------ 取り付け

    /** コアのフックをつなぐ(サーバー起動時に1回)。 */
    public void install() {
        TradeHub t = ks.trade();
        if (t == null)
            return;
        t.trade.notifier = (uuid, msg) -> ks.ranch().notifyOwner(uuid, "§6[取引] §f" + msg);
        t.trade.onMoved = (h, from, to) -> {
            if (h.location != Location.SALE)
                relocQ.add(h.id);
        };
        ks.data().board.onMoved = t.trade.onMoved;   // ジョブ依頼ボード(血統探し)で馬を引き渡したときも、牧場の居場所を直す
        ks.data().fair.announce = msg -> {   // ジョブフェスの開始・終了のお知らせ
            ks.server().execute(() -> {   // メインスレッドで送る
                for (net.minecraft.server.level.ServerPlayer sp : ks.server().getPlayerList().getPlayers())
                    sp.sendSystemMessage(net.minecraft.network.chat.Component.literal(msg));
            });
        };
        t.sales.hook = (e, kind) -> {
            Ev ev = new Ev();
            ev.eventId = e.id;
            ev.venueId = e.venueId;
            ev.kind = kind;
            Sales.Lot l = e.lot();
            if (l != null) {
                ev.lotNo = l.no;
                ev.horseId = l.horseId;
                ev.horseName = l.horseName;
                ev.bidderUuid = l.bidderUuid;
                ev.bidderName = l.bidderName;
                ev.sellerName = l.sellerName;
                ev.status = l.status.name();
                ev.bid = l.bid;
                ev.price = l.soldPrice;
            }
            evQ.add(ev);
        };
    }

    // ------------------------------------------------------------------ 座標・NPC の部品

    private ServerLevel levelOf(String dim) {
        try {
            return ks.server().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 会場の入口(テレポートの行き先)。 */
    public Vec3 doorSpot(SaleVenue v) {
        return spot(v, "door");
    }

    private Vec3 spot(SaleVenue v, String name) {
        int[] w = SaleHallPlan.spotWorld(v.x, v.y, v.z, v.facing, name);
        return w == null ? null : new Vec3(w[0] + 0.5, w[1], w[2] + 0.5);
    }

    private Vec3 localVec(SaleVenue v, int u, int w, int h) {
        int[] p = SaleHallPlan.world(v.x, v.y, v.z, v.facing, u, w, h);
        return new Vec3(p[0] + 0.5, p[1], p[2] + 0.5);
    }

    /** 会場の「奥」へ向く向き(Y軸の回転、度)。reverse=true なら入口側(客席)を向く。 */
    private float yaw(SaleVenue v, boolean reverse) {
        int[] f = SaleHallPlan.forward(v.facing);
        double dx = reverse ? -f[0] : f[0], dz = reverse ? -f[1] : f[1];
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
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

    private static String key(String venueId, String tag) {
        return "sale:" + venueId + ":" + tag;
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

    private KeibaNpcEntity spawnNpc(ServerLevel lv, Vec3 at, String key, Role role, String name, int silks, float yaw,
            boolean temporary) {
        KeibaNpcEntity n = ModEntities.NPC.get().create(lv, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (n == null)
            return null;
        n.setPos(at.x, at.y, at.z);
        n.setYRot(yaw);
        n.setXRot(0f);
        n.setYHeadRot(yaw);
        n.setRole(role);
        if (name != null && !name.isEmpty())
            n.setDisplayName(name);
        if (silks != 0)
            n.setSilks(silks);
        n.setStaffKey(key);
        n.setSpectator(temporary); // 保存しない・遠くなら消える
        n.setIdleWander(false);
        n.setHome(BlockPos.containing(at.x, at.y, at.z), 40);
        lv.addFreshEntity(n);
        return n;
    }

    private KeibaNpcEntity ensureNpc(ServerLevel lv, Vec3 at, String key, Role role, String name, int silks, float yaw,
            boolean temporary) {
        if (!lv.isLoaded(BlockPos.containing(at.x, at.y, at.z)))
            return null;
        KeibaNpcEntity n = findNpc(lv, at, key);
        if (n != null) {
            // 床の高さがずれて埋まっている(古い建物のときに置いたNPC等)なら、持ち場へ戻す
            double dx = n.getX() - at.x, dz = n.getZ() - at.z;
            if (Math.abs(n.getY() - at.y) > 0.3 && dx * dx + dz * dz < 9 && !n.isIdleWander())
                n.teleportTo(at.x, at.y, at.z);
            return n;
        }
        return spawnNpc(lv, at, key, role, name, silks, yaw, temporary);
    }

    private static String g(long v) {
        return String.format("%,d", v);
    }

    // ------------------------------------------------------------------ 毎tick

    public void tick(long now) {
        ticks++;
        try {
            drain(now);
        } catch (Throwable t) {
            LOG.error("[keiba] sale stage drain", t);
        }
        if (ticks % 5 == 0) {
            try {
                tickMoves(now);
            } catch (Throwable t) {
                LOG.error("[keiba] sale moves", t);
            }
        }
        if (ticks % 5 == 0) {
            try {
                tickRing(now);
            } catch (Throwable t) {
                LOG.error("[keiba] sale ring", t);
            }
        }
        if (ticks % 5 == 0) {
            try {
                tickReloc(now);
            } catch (Throwable t) {
                LOG.error("[keiba] sale reloc", t);
            }
        }
        if (ticks % 40 == 0) {
            try {
                ensureStaff(now);
            } catch (Throwable t) {
                LOG.error("[keiba] sale staff", t);
            }
        }
        if (ticks % 10 == 0) {
            try {
                tickSeats();
            } catch (Throwable t) {
                LOG.error("[keiba] sale seats", t);
            }
        }
        if (ticks % 40 == 0) {
            try {
                purgeHallLeads();
            } catch (Throwable t) {
                LOG.error("[keiba] sale leads", t);
            }
        }
        if (ticks % 40 == 0) {
            try {
                tickCleanup(now);
            } catch (Throwable t) {
                LOG.error("[keiba] sale cleanup", t);
            }
        }
    }

    private void drain(long now) {
        Ev ev;
        while ((ev = evQ.poll()) != null) {
            try {
                handle(ev, now);
            } catch (RuntimeException e) {
                LOG.warn("[keiba] sale event {}: {}", ev.kind, e.toString());
            }
        }
        String id;
        while ((id = relocQ.poll()) != null) {
            if (holding.containsKey(id))
                relocAt.putIfAbsent(id, now + 7000L); // 引き手が出口へ連れて行ってから
            else
                relocate(id);
        }
    }

    // ------------------------------------------------------------------ 出来事

    private void handle(Ev ev, long now) {
        SaleVenue v = ks.trade().sales.venue(ev.venueId);
        if (v == null || !v.built || !v.placed() || !KeibaConfig.SALE_NPCS.get()) {
            if ("lot_end".equals(ev.kind) || "done".equals(ev.kind) || "cancel".equals(ev.kind))
                releaseAll(ev.venueId, now);
            return;
        }
        ServerLevel lv = levelOf(v.dim);
        if (lv == null)
            return;
        Vec3 door = spot(v, "door");
        if (!playerNear(lv, door)) {
            if ("lot_end".equals(ev.kind) || "done".equals(ev.kind) || "cancel".equals(ev.kind))
                releaseAll(ev.venueId, now);
            return;
        }
        switch (ev.kind) {
            case "receiving":
                startReceiving(ev, v, lv, now);
                break;
            case "auction":
                ensureAuctioneer(v, lv);
                say(v, lv, "auctioneer", "皆さま、お待たせいたしました。ただいまより「" + v.name + "」を開催いたします!", 120);
                break;
            case "lot_start":
                lotStart(ev, v, lv, now);
                break;
            case "lot_bid":
                lotBid(ev, v, lv);
                break;
            case "lot_end":
                lotEnd(ev, v, lv, now);
                break;
            case "done":
                say(v, lv, "auctioneer", "以上をもちまして本日のセールを終了いたします。ありがとうございました。", 120);
                cleanupAt.put(v.id, now + 20_000L);
                break;
            case "cancel":
                say(v, lv, "auctioneer", "本日のセールは中止となりました。", 100);
                releaseAll(v.id, now);
                cleanupAt.put(v.id, now + 5_000L);
                break;
            default:
                break;
        }
    }

    private void say(SaleVenue v, ServerLevel lv, String tag, String text, int ticks) {
        Vec3 p = "auctioneer".equals(tag) ? spot(v, "podium") : spot(v, tag);
        if (p == null)
            return;
        KeibaNpcEntity n = findNpc(lv, p, key(v.id, tag));
        if (n != null)
            n.say(text, ticks);
        // 司会のチャットは全体には流さない。会場の近くにいる人(sale.chatRange ブロック以内)と、
        // 席に座っている人、いま競っている人・出品者だけに送る。
        if (!"auctioneer".equals(tag))
            return;
        Vec3 pod = spot(v, "podium");
        double r = TradeSettings.get("sale.chatRange");
        Set<UUID> to = new HashSet<>();
        if (pod != null)
            for (ServerPlayer sp : lv.players())
                if (sp.level() == lv && sp.distanceToSqr(pod.x, pod.y, pod.z) <= r * r)
                    to.add(sp.getUUID());
        for (Seat s : seated.values())
            if (v.id.equals(s.venueId))
                to.add(s.player);
        Sales.Event ae = ks.trade().sales.activeAt(v.id);
        Sales.Lot al = ae == null ? null : ae.lot();
        if (al != null) {
            for (String u : new String[] { al.bidderUuid, al.sellerUuid }) {
                try {
                    if (u != null && !u.isEmpty())
                        to.add(UUID.fromString(u));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        for (UUID u : to) {
            ServerPlayer sp = ks.server().getPlayerList().getPlayer(u);
            if (sp != null)
                sp.sendSystemMessage(Component.literal("§6[司会] §f" + text));
        }
    }

    private void ensureAuctioneer(SaleVenue v, ServerLevel lv) {
        Vec3 p = spot(v, "podium");
        if (p == null)
            return;
        ensureNpc(lv, p, key(v.id, "auctioneer"), Role.ATTENDANT, "司会", 0, yaw(v, true), true);
    }

    // ---------------- 搬入

    private void startReceiving(Ev ev, SaleVenue v, ServerLevel lv, long now) {
        Sales.Event e = ks.trade().sales.get(ev.eventId);
        if (e == null)
            return;
        ensureAuctioneer(v, lv);
        long span = Math.max(20_000L, TradeSettings.l("sales.receiveSec") * 1000L - 40_000L);
        long gap = Math.min(4_000L, e.lots.isEmpty() ? 4_000L : span / Math.max(1, e.lots.size()));
        int i = 0;
        for (Sales.Lot l : e.lots) {
            if (l.status != Sales.LotStatus.LISTED)
                continue;
            Move m = new Move();
            m.horseId = l.horseId;
            m.venueId = v.id;
            m.startAt = now + 2_000L + gap * i++;
            m.slot = paddockCount.merge(v.id, 1, Integer::sum);
            moves.put(l.horseId, m);
        }
    }

    private void tickMoves(long now) {
        Iterator<Move> it = moves.values().iterator();
        while (it.hasNext()) {
            Move m = it.next();
            SaleVenue v = ks.trade().sales.venue(m.venueId);
            Horse h = ks.data().horse(m.horseId);
            if (v == null || !v.built || h == null
                    || h.location != Location.SALE && m.stage < 3 && now > m.startAt + 60_000L) {
                dropMove(m);
                it.remove();
                continue;
            }
            ServerLevel lv = levelOf(v.dim);
            if (lv == null) {
                it.remove();
                continue;
            }
            if (now < m.startAt)
                continue;
            KeibaNpcEntity npc = m.npc == null ? null : npcByUuid(lv, m.npc);
            RaceHorseEntity e = ks.ranch().entityOf(m.horseId);
            Vec3 door = spot(v, "door"), receiver = spot(v, "receiver");
            int[] ps = SaleHallPlan.paddockSlot(m.slot);
            Vec3 pad = localVec(v, ps[0], ps[1], 0);
            switch (m.stage) {
                case 0: { // 引き取りに行く
                    if (e != null && e.level() instanceof ServerLevel el && !isInHall(v, e)) {
                        npc = spawnNpc(el, e.position().add(1.5, 0, 0), key(v.id, "recv:" + m.horseId), Role.GROOM,
                                "受け取り係", 0, 0f, true);
                        if (npc == null) {
                            it.remove();
                            break;
                        }
                        npc.leadHorse(e);
                        npc.say("「" + h.name + "」をお預かりします。", 70);
                        m.npc = npc.getUUID();
                        m.until = now + 3_500L;
                        m.stage = 1;
                    } else {
                        // 牧場にいない(コンピューター馬主の馬など): 会場の入口に馬と受け取り係が現れる
                        e = ks.ranch().spawnEntity(lv, h, door.add(0, 0, 0));
                        npc = spawnNpc(lv, door.add(1.5, 0, 0), key(v.id, "recv:" + m.horseId), Role.GROOM, "受け取り係", 0,
                                yaw(v, false), true);
                        if (e == null || npc == null) {
                            it.remove();
                            break;
                        }
                        npc.leadHorse(e);
                        m.npc = npc.getUUID();
                        m.stage = 2;
                        m.walkSince = now;
                    }
                    break;
                }
                case 1: { // 牧場で少し待つ → 会場の入口へ
                    if (now < m.until)
                        break;
                    if (npc == null || e == null) {
                        it.remove();
                        break;
                    }
                    npc.teleportTo(lv, door.x + 1.5, door.y, door.z, Set.of(), 0f, 0f, false);
                    e.teleportTo(lv, door.x, door.y, door.z, Set.of(), 0f, 0f, false);
                    ks.life().forget(m.horseId);
                    m.stage = 2;
                    m.walkSince = now;
                    break;
                }
                case 2: { // 放牧地へ歩く
                    if (npc == null || e == null) {
                        it.remove();
                        break;
                    }
                    double d2 = e.distanceToSqr(pad.x, pad.y, pad.z);
                    reattach(npc, e);
                    if (d2 < 9.0 || now - m.walkSince > 25_000L) {
                        if (d2 >= 9.0) {
                            npc.teleportTo(pad.x + 1.0, pad.y, pad.z);
                            e.teleportTo(pad.x, pad.y, pad.z);
                        }
                        m.stage = 3;
                        m.until = now + 1_500L;
                    } else if (((now - m.walkSince) / 2000L) != ((now - m.walkSince - 200L) / 2000L)
                            || npc.getNavigation().isDone()) {
                        npc.walkTo(pad, 0.7);
                    }
                    break;
                }
                case 3: { // 離す
                    if (now < m.until)
                        break;
                    if (npc != null) {
                        npc.leadHorse(null);
                        npc.say("お預かりしました。", 50);
                        npc.walkTo(door, 0.6);
                    }
                    m.stage = 4;
                    m.until = now + 8_000L;
                    break;
                }
                default: {
                    if (now >= m.until) {
                        if (npc != null)
                            npc.discard();
                        it.remove();
                    }
                }
            }
        }
    }

    private boolean isInHall(SaleVenue v, net.minecraft.world.entity.Entity e) {
        if (!(e.level() instanceof ServerLevel el) || !v.dim.equals(el.dimension().identifier().toString()))
            return false;
        int[] b = SaleHallPlan.bounds(v.x, v.z, v.facing, 2);
        return e.getX() >= b[0] && e.getX() <= b[2] && e.getZ() >= b[1] && e.getZ() <= b[3];
    }

    private KeibaNpcEntity npcByUuid(ServerLevel lv, UUID id) {
        net.minecraft.world.entity.Entity e = lv.getEntity(id);
        return e instanceof KeibaNpcEntity n && !n.isRemoved() ? n : null;
    }

    private void dropMove(Move m) {
        try {
            for (ServerLevel lv : ks.server().getAllLevels()) {
                if (m.npc == null)
                    break;
                KeibaNpcEntity n = npcByUuid(lv, m.npc);
                if (n != null) {
                    n.leadHorse(null);
                    n.discard();
                }
            }
        } catch (RuntimeException ignored) {
        }
    }

    // ---------------- 競り

    private void lotStart(Ev ev, SaleVenue v, ServerLevel lv, long now) {
        ensureAuctioneer(v, lv);
        ensureBuyers(ev.eventId, v, lv);
        Horse h = ks.data().horse(ev.horseId);
        if (h == null)
            return;
        holding.put(ev.horseId, v.id);
        ringHorse.put(v.id, ev.horseId);
        ringSince.put(v.id, now);
        Vec3 hs = spot(v, "handler"), ring = spot(v, "ring"), pad;
        int[] ps = SaleHallPlan.paddockSlot(paddockCount.getOrDefault(v.id, 0));
        pad = localVec(v, ps[0], ps[1], 0);
        RaceHorseEntity e = ks.ranch().entityOf(ev.horseId);
        if (e == null || !isInHall(v, e))
            e = ks.ranch().spawnEntity(lv, h, pad); // 搬入の演出が間に合わなかった馬は放牧地に出す
        if (e == null)
            return;
        KeibaNpcEntity handler = ensureNpc(lv, hs, key(v.id, "handler"), Role.GROOM, "引き手", 0, yaw(v, true), true);
        if (handler != null) {
            if (!isInHall(v, handler))
                handler.teleportTo(hs.x, hs.y, hs.z);
            Vec3 at = e.position();
            handler.teleportTo(at.x + 1.2, at.y, at.z);
            handler.leadHorse(e);
            handler.walkTo(ring, 0.7);
        }
        String sex = h.sex.label + String.format("%.0f", h.ageYears(now, Training.CFG.yearMs)) + "歳";
        say(v, lv, "auctioneer", "第" + ev.lotNo + "番、「" + h.name + "」" + sex + "。" + ev.sellerName + "さんからの出品です。スタートは"
                + g(startPriceOf(ev)) + "Gから!", 160);
    }

    private long startPriceOf(Ev ev) {
        Sales.Event e = ks.trade().sales.get(ev.eventId);
        if (e == null)
            return 0;
        for (Sales.Lot l : e.lots)
            if (l.horseId.equals(ev.horseId))
                return l.startPrice;
        return 0;
    }

    /**
     * 会場のまわりに落ちた「リード」アイテムを消す。引き手が手を離す・リードが伸びて切れる・引き手が消えるたびに、
     * バニラはリードをアイテムとして落とす。競りが続くと溜まっていくので、動きがあるあいだは2秒おきに掃除する。
     */
    private void purgeHallLeads() {
        if (holding.isEmpty() && moves.isEmpty() && ringHorse.isEmpty() && relocAt.isEmpty() && ticks % 400 != 0)
            return;
        for (SaleVenue v : ks.trade().sales.venues()) {
            if (!v.built)
                continue;
            ServerLevel lv = levelOf(v.dim);
            Vec3 ring = spot(v, "ring");
            if (lv == null || ring == null || !lv.isLoaded(BlockPos.containing(ring)))
                continue;
            KeibaNpcEntity.purgeLeads(lv, ring, 60.0);
        }
    }

    /** 引き手と馬がリードで結ばれていなければ(切れた・外れた)、引き手を馬のそばへ呼んで付け直す。 */
    private void reattach(KeibaNpcEntity hd, RaceHorseEntity e) {
        if (hd == null || e == null || e.isRemoved() || e.getLeashHolder() == hd)
            return;
        hd.getNavigation().stop();
        hd.teleportTo(e.getX() + 1.2, e.getY(), e.getZ());
        hd.leadHorse(e);
    }

    private void tickRing(long now) {
        for (Map.Entry<String, String> me : new ArrayList<>(ringHorse.entrySet())) {
            SaleVenue v = ks.trade().sales.venue(me.getKey());
            if (v == null || !v.built) {
                ringHorse.remove(me.getKey());
                continue;
            }
            ServerLevel lv = levelOf(v.dim);
            RaceHorseEntity e = ks.ranch().entityOf(me.getValue());
            Vec3 ring = spot(v, "ring");
            if (lv == null || e == null || ring == null)
                continue;
            KeibaNpcEntity hd = findNpc(lv, ring, key(v.id, "handler"));
            if (hd == null)
                continue;
            double d2 = e.distanceToSqr(ring.x, ring.y, ring.z);
            long since = now - ringSince.getOrDefault(v.id, now);
            if (d2 > 9.0) {
                reattach(hd, e);
                if (since > 15_000L) {
                    // 歩いて着かない(段差・柵・リードが切れた等)ときは、リングへ直接連れて行く
                    hd.teleportTo(ring.x + 1.2, ring.y, ring.z);
                    e.teleportTo(ring.x, ring.y, ring.z);
                    hd.leadHorse(e);
                } else if (hd.getNavigation().isDone())
                    hd.walkTo(ring, 0.7);
            } else {
                hd.getNavigation().stop();
            }
        }
    }

    private void lotBid(Ev ev, SaleVenue v, ServerLevel lv) {
        String who = ev.bidderName.isEmpty() ? "どなたか" : ev.bidderName;
        say(v, lv, "auctioneer", who + "さま、" + Money.fmt(g(ev.bid)) + "!", 60);
        if (ev.bidderUuid.startsWith("cpu:")) {
            int[] s = seatFor(ev.eventId, ev.bidderUuid.substring(4), v);
            Vec3 p = localVec(v, s[0], s[1], s[2]);
            KeibaNpcEntity n = findNpc(lv, p, key(v.id, "buyer:" + ev.bidderUuid.substring(4)));
            if (n != null)
                n.say(g(ev.bid) + "G!", 40);
        }
    }

    private void lotEnd(Ev ev, SaleVenue v, ServerLevel lv, long now) {
        boolean sold = "SOLD".equals(ev.status);
        say(v, lv, "auctioneer",
                sold ? "落札!「" + ev.horseName + "」は" + (ev.bidderName.isEmpty() ? "" : ev.bidderName + "さまが")
                        + g(ev.price) + "Gで落札されました!"
                        : "「" + ev.horseName + "」は売れ残りとなりました。",
                120);
        // 引き手が馬を出口まで連れて行く。牧場へ送るのは relocAt の時刻
        Vec3 exit = spot(v, "exit"), ring = spot(v, "ring");
        KeibaNpcEntity hd = ring == null ? null : findNpc(lv, ring, key(v.id, "handler"));
        if (hd != null && exit != null)
            hd.walkTo(exit, 0.7);
        ringHorse.remove(v.id);
        if (holding.containsKey(ev.horseId))
            relocAt.putIfAbsent(ev.horseId, now + 7_000L);
        else
            relocate(ev.horseId);
    }

    private void tickReloc(long now) {
        for (Map.Entry<String, Long> me : new ArrayList<>(relocAt.entrySet())) {
            if (now < me.getValue())
                continue;
            relocAt.remove(me.getKey());
            String vid = holding.remove(me.getKey());
            if (vid != null) {
                SaleVenue v = ks.trade().sales.venue(vid);
                ServerLevel lv = v == null ? null : levelOf(v.dim);
                Vec3 ring = v == null ? null : spot(v, "ring");
                if (lv != null && ring != null) {
                    KeibaNpcEntity hd = findNpc(lv, ring, key(vid, "handler"));
                    if (hd != null) {
                        hd.leadHorse(null);
                        Vec3 hs = spot(v, "handler");
                        if (hs != null)
                            hd.walkTo(hs, 0.6);
                    }
                }
            }
            relocate(me.getKey());
        }
    }

    /** 競り・搬入が途中で終わったとき: 会場に留めている馬をすべて送り返す。 */
    private void releaseAll(String venueId, long now) {
        for (Move m : new ArrayList<>(moves.values()))
            if (m.venueId.equals(venueId)) {
                dropMove(m);
                moves.remove(m.horseId);
            }
        for (Map.Entry<String, String> me : new ArrayList<>(holding.entrySet())) {
            if (!me.getValue().equals(venueId))
                continue;
            Horse h = ks.data().horse(me.getKey());
            if (h == null || h.location != Location.SALE) {
                relocAt.putIfAbsent(me.getKey(), now + 1_000L);
            }
        }
        ringHorse.remove(venueId);
        paddockCount.remove(venueId);
    }

    /** 馬を、いまの持ち主の牧場へ送る(コンピューター馬主・持ち主なしの馬なら、エンティティを消す)。 */
    private void relocate(String horseId) {
        Horse h = ks.data().horse(horseId);
        RaceHorseEntity e = ks.ranch().entityOf(horseId);
        if (h == null) {
            ks.ranch().despawnEntity(horseId);
            return;
        }
        if (h.location == Location.SALE)
            return;
        // 引き手の手を離す
        if (e != null && e.isLeashed()) {
            try {
                e.dropLeash();
                KeibaNpcEntity.purgeLeads(e.level(), e.position(), 4.0);
            } catch (RuntimeException ignored) {
            }
        }
        String owner = h.ownerUuid == null ? "" : h.ownerUuid;
        if (owner.isEmpty() || owner.startsWith("cpu:") || h.deceased) {
            ks.ranch().despawnEntity(horseId);
            ks.life().forget(horseId);
            return;
        }
        RanchSite s = ks.sites().get(owner);
        if (s != null && s.built() && s.placed()) {
            ServerLevel lv = levelOf(s.dim);
            Vec3 yard = ks.ranch().siteSpot(s, "yard");
            if (lv != null && yard != null) {
                ks.ranch().spawnEntity(lv, h, yard);
                ks.life().forget(horseId);
                return;
            }
        }
        try {
            ServerPlayer sp = ks.server().getPlayerList().getPlayer(UUID.fromString(owner));
            if (sp != null) {
                ks.ranch().spawnEntity(sp.level(), h, sp.position());
                ks.life().forget(horseId);
                return;
            }
        } catch (IllegalArgumentException ignored) {
        }
        ks.ranch().despawnEntity(horseId); // 牧場がなく、持ち主もいない: 次にログインしたときに牧場の暮らしが出す
        ks.life().forget(horseId);
    }

    // ---------------- スタッフ・コンピューター馬主

    /** 完成した会場の常駐スタッフ(受付・係員)。 */
    public void onHallBuilt(String venueId) {
        try {
            ensureStaff(ks.now());
        } catch (Throwable ignored) {
        }
    }

    private void ensureStaff(long now) {
        if (!KeibaConfig.SALE_NPCS.get() || ks.trade() == null)
            return;
        for (SaleVenue v : ks.trade().sales.venues()) {
            if (!v.built || !v.placed())
                continue;
            ServerLevel lv = levelOf(v.dim);
            Vec3 door = lv == null ? null : spot(v, "door");
            if (door == null || !playerNear(lv, door))
                continue;
            float inward = yaw(v, true);
            Vec3 r1 = spot(v, "reception1"), r2 = spot(v, "reception2"), cl = spot(v, "clerk");
            if (r1 != null)
                ensureNpc(lv, r1, key(v.id, "reception1"), Role.RECEPTION, "セール受付", 0, yaw(v, true), false);
            if (r2 != null)
                ensureNpc(lv, r2, key(v.id, "reception2"), Role.RECEPTION, "売買受付", 0, yaw(v, true), false);
            if (cl != null) {
                KeibaNpcEntity n = ensureNpc(lv, cl, key(v.id, "clerk"), Role.ATTENDANT, "場内係員", 0, inward, false);
                if (n != null)
                    n.setIdleWander(true);
            }
            // 地下の怪しい部屋の商人(名札なし。裏パスポートがないと、地下へ入れないので会えない)
            Vec3 bs = spot(v, "blk_shop");
            if (bs != null && com.keiba.core.SpecialItems.enabled()) {
                KeibaNpcEntity bn = ensureNpc(lv, bs, "blk:" + v.id + ":saleshop", Role.EXCHANGER, "ご用の方", 0x2B1B1B, yaw(v, true), false);
                if (bn != null && !bn.isNameHidden())
                    bn.setNameHidden(true);
            }
            Sales.Event e = ks.trade().sales.activeAt(v.id);
            if (e != null && (e.state == Sales.State.AUCTION || e.state == Sales.State.RECEIVING)) {
                ensureAuctioneer(v, lv);
                if (e.state == Sales.State.AUCTION)
                    ensureBuyers(e.id, v, lv);
            }
        }
    }

    private int[] seatFor(String eventId, String cpuId, SaleVenue v) {
        Sales.Event e = ks.trade().sales.get(eventId);
        long seed = (e == null ? 0 : e.seed) ^ cpuId.hashCode();
        List<SaleHallPlan.Seat> pool = new ArrayList<>();
        for (SaleHallPlan.Seat s : SaleHallPlan.seats())
            if (s.row >= 1 && s.row <= 6 && Math.abs(s.u) <= 10)
                pool.add(s);
        // 参加者ごとに別の席になるよう、参加者の並びで席を割り当てる
        List<String> att = e == null ? List.of(cpuId) : e.attendees;
        int idx = Math.max(0, att.indexOf(cpuId));
        Collections.shuffle(pool, new Random(e == null ? seed : e.seed));
        SaleHallPlan.Seat s = pool.get(idx % pool.size());
        return new int[] { s.u, s.w, s.h };
    }

    private void ensureBuyers(String eventId, SaleVenue v, ServerLevel lv) {
        Sales.Event e = ks.trade().sales.get(eventId);
        if (e == null)
            return;
        int n = 0;
        for (String id : e.attendees) {
            if (n++ >= 14)
                break;
            CpuOwner o = ks.trade().cpus.get(id);
            if (o == null)
                continue;
            int[] s = seatFor(eventId, id, v);
            Vec3 p = localVec(v, s[0], s[1], s[2]).add(0, 0.5, 0);
            int silks = 0x202020 | (int) ((Math.abs(id.hashCode() * 2654435761L)) & 0xFFFFFF);
            KeibaNpcEntity npc = ensureNpc(lv, p, key(v.id, "buyer:" + id), Role.SPECTATOR, o.name, silks,
                    yaw(v, false), true);
            if (npc != null) {
                npc.setHome(BlockPos.containing(p.x, p.y, p.z), 2);
            }
        }
    }

    private void tickCleanup(long now) {
        for (Map.Entry<String, Long> me : new ArrayList<>(cleanupAt.entrySet())) {
            if (now < me.getValue())
                continue;
            cleanupAt.remove(me.getKey());
            SaleVenue v = ks.trade().sales.venue(me.getKey());
            if (v == null || !v.placed())
                continue;
            if (ks.trade().sales.activeAt(v.id) != null && ks.trade().sales.activeAt(v.id).state == Sales.State.AUCTION)
                continue;
            ServerLevel lv = levelOf(v.dim);
            Vec3 door = spot(v, "door");
            if (lv == null || door == null)
                continue;
            String pre = "sale:" + v.id + ":";
            for (KeibaNpcEntity n : lv.getEntitiesOfClass(KeibaNpcEntity.class, new AABB(door, door).inflate(100),
                    x -> x.getStaffKey().startsWith(pre))) {
                String k = n.getStaffKey().substring(pre.length());
                if (k.equals("auctioneer") || k.equals("handler") || k.startsWith("buyer:") || k.startsWith("recv:")) {
                    n.leadHorse(null);
                    n.discard();
                }
            }
            paddockCount.remove(v.id);
        }
    }

    /** NPC に触ったとき(KeibaNpcEntity から)。 */
    public void interact(ServerPlayer sp, String staffKey) {
        String[] p = staffKey.split(":");
        if (p.length < 3) {
            ks.ui().open(sp, "sales", "");
            return;
        }
        String venueId = p[1], tag = p[2];
        Sales.Event e = ks.trade().sales.activeAt(venueId);
        if (tag.equals("auctioneer") && e != null)
            ks.ui().open(sp, "sale", e.id);
        else if (tag.equals("reception2"))
            ks.ui().open(sp, "market", "");
        else
            ks.ui().open(sp, "sales", "");
    }

    // ------------------------------------------------------------------ 席

    /** 席を右クリックしたとき。席ならtrue(元の操作は止める)。 */
    public boolean seatInteract(ServerPlayer sp, BlockPos pos) {
        if (ks.trade() == null)
            return false;
        for (SaleVenue v : ks.trade().sales.venues()) {
            if (!v.built || !v.placed() || !v.dim.equals(sp.level().dimension().identifier().toString()))
                continue;
            int[] l = SaleHallPlan.local(v.x, v.z, v.facing, pos.getX(), pos.getZ());
            SaleHallPlan.Seat seat = null;
            for (SaleHallPlan.Seat s : SaleHallPlan.seats())
                if (s.u == l[0] && s.w == l[1] && v.y + s.h == pos.getY()) {
                    seat = s;
                    break;
                }
            if (seat == null)
                continue;
            Sales.Event e = ks.trade().sales.activeAt(v.id);
            if (e == null) {
                sp.sendSystemMessage(
                        Component
                                .literal("§6[セール] §f" + v.name + "は今は開催されていません。"
                                        + (v.nextStart(ks.now()) > 0
                                                ? "次回は " + new java.text.SimpleDateFormat("M/d H:mm")
                                                        .format(new java.util.Date(v.nextStart(ks.now()))) + " です。"
                                                : "")));
                return true;
            }
            if (KeibaConfig.SALE_SEATS_SIT.get())
                sit(sp, v, pos);
            Seat st = seated.computeIfAbsent(sp.getUUID(), k -> new Seat());
            st.player = sp.getUUID();
            st.venueId = v.id;
            // 画面全体を覆うタブレットは開かない。席に座ると、画面上にいまの馬と値段が出て(StateBars)、
            // キー(B=入札 / N=+10% / G=ボタン画面)で入札できる。詳しい血統などはタブレット(ターミナルのセール)で見る。
            sp.sendSystemMessage(Component.literal("§6[セール] §f席に座りました。画面の上にセリ馬と値段が出ます。 §7B=最低額で入札 / N=+10%上乗せ / G=入札ボタン画面"));
            return true;
        }
        return false;
    }

    private void sit(ServerPlayer sp, SaleVenue v, BlockPos pos) {
        try {
            Seat old = seated.get(sp.getUUID());
            if (old != null && old.stand != null) {
                net.minecraft.world.entity.Entity en = sp.level().getEntity(old.stand);
                if (en != null)
                    en.discard();
            }
            ArmorStand as = new ArmorStand(sp.level(), pos.getX() + 0.5, pos.getY() + 0.1, pos.getZ() + 0.5);
            as.setYRot(yaw(v, false));
            as.setXRot(0f);
            as.setInvisible(true);
            as.setNoGravity(true);
            sp.level().addFreshEntity(as);
            sp.startRiding(as, true, true);
            Seat st = seated.computeIfAbsent(sp.getUUID(), k -> new Seat());
            st.stand = as.getUUID();
        } catch (RuntimeException e) {
            LOG.warn("[keiba] 席に座れませんでした: {}", e.toString());
        }
    }

    private void tickSeats() {
        for (Iterator<Map.Entry<UUID, Seat>> it = seated.entrySet().iterator(); it.hasNext();) {
            Map.Entry<UUID, Seat> me = it.next();
            Seat s = me.getValue();
            ServerPlayer sp = ks.server().getPlayerList().getPlayer(me.getKey());
            if (sp == null) {
                discardStand(s, null);
                it.remove();
                continue;
            }
            if (s.stand != null) {
                net.minecraft.world.entity.Entity as = sp.level().getEntity(s.stand);
                if (as == null || as.isRemoved()) {
                    s.stand = null;
                } else if (!as.hasPassenger(sp)) {
                    as.discard();
                    s.stand = null;
                }
            }
            SaleVenue v = ks.trade().sales.venue(s.venueId);
            Vec3 door = v == null ? null : spot(v, "door");
            // 座っていなくて会場からも離れたら、席の扱いをやめる
            if (s.stand == null && (door == null || sp.position().distanceToSqr(door) > 90.0 * 90.0))
                it.remove();
        }
    }

    private void discardStand(Seat s, ServerPlayer sp) {
        if (s.stand == null)
            return;
        for (ServerLevel lv : ks.server().getAllLevels()) {
            net.minecraft.world.entity.Entity e = lv.getEntity(s.stand);
            if (e != null)
                e.discard();
        }
    }

    /** 入札してよい場所にいるか(会場の席に座っている)。Web なら不要。 */
    public boolean isSeated(ServerPlayer sp, String venueId) {
        Seat s = seated.get(sp.getUUID());
        return s != null && venueId.equals(s.venueId) && (s.stand != null || !KeibaConfig.SALE_SEATS_SIT.get());
    }

    /** いま席に座っている会場のID(座っていなければ null)。 */
    public String seatVenue(ServerPlayer sp) {
        Seat s = seated.get(sp.getUUID());
        return s != null && (s.stand != null || !KeibaConfig.SALE_SEATS_SIT.get()) ? s.venueId : null;
    }

    public void onLogout(ServerPlayer sp) {
        Seat s = seated.remove(sp.getUUID());
        if (s != null)
            discardStand(s, sp);
    }
}
