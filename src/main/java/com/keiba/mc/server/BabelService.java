package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.entity.KeibaNpcEntity.Role;
import com.keiba.mc.entity.ModEntities;
import com.keiba.mc.world.Protection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

import java.util.*;

/**
 * 競馬協会「バベルの塔」の舞台と窓口。
 *  ・建った塔にNPC(受付・窓口・ディーラー・係)を出す(近くに人がいるときだけ)
 *  ・エレベーター(扉)・カジノ台・窓口を右クリック → 専用の画面
 *  ・入れない階・他人の部屋に入った人を、1階へ戻す
 *  ・部屋のドア(持ち主だけが開けられる。開けたら少しして自動で閉まる)
 *  ・カジノの演出(音・パーティクル・大当たりのお知らせ)
 * お金・チップ・部屋の持ち主・勝負の計算はコア(Babel/Casino)。ここは世界とのやりとりだけ。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない(構文のみ検査)。音・パーティクル・ブロック状態の名前は 26.4 の想定。
 */
public final class BabelService {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private final KeibaServer ks;
    private final Random rng = new Random();

    private Babel.Tower tower = new Babel.Tower();
    private BabelPlan plan;
    private BabelPlan.Info info;
    private long planAt;
    private long nextNpcAt, nextWatchAt, nextDoorAt, nextSweepAt;
    private final Map<UUID, Long> tpLast = new HashMap<>();
    private final Map<UUID, Long> warnAt = new HashMap<>();

    private static final class Door {
        final String dim; final BlockPos pos; long closeAt;
        Door(String d, BlockPos p, long c) { dim = d; pos = p; closeAt = c; }
    }
    private final Map<Long, Door> doors = new HashMap<>();

    private static final class Fx {
        final long at; final UUID who; final String sound; final float vol, pitch; final String particle; final int count;
        Fx(long at, UUID who, String sound, float vol, float pitch, String particle, int count) { this.at = at; this.who = who; this.sound = sound; this.vol = vol; this.pitch = pitch; this.particle = particle; this.count = count; }
    }
    private final List<Fx> fx = new ArrayList<>();

    /** 空に上がる花火(世界の座標つき)。kind 0=打ち上げの火花、1以上=開く花火(粒の種類)。 */
    private static final class Burst {
        final long at; final double x, y, z; final int kind; final double size; final String sound; final float vol, pitch;
        Burst(long at, double x, double y, double z, int kind, double size, String sound, float vol, float pitch) { this.at = at; this.x = x; this.y = y; this.z = z; this.kind = kind; this.size = size; this.sound = sound; this.vol = vol; this.pitch = pitch; }
    }
    private final List<Burst> bursts = new ArrayList<>();
    private final java.util.Random frng = new java.util.Random();

    public BabelService(KeibaServer ks) { this.ks = ks; }

    private Babel babel() { return ks.trade() == null ? null : ks.trade().babel; }

    private ServerLevel levelOf(String dim) {
        try { return ks.server().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim))); } catch (RuntimeException e) { return null; }
    }

    /** 塔の設定が変わった(建築が終わった・消した)。 */
    public void invalidate() { planAt = 0; signed.clear(); }

    private void refresh(long now) {
        if (now - planAt < 1500 && planAt != 0) return;
        planAt = now;
        Babel b = babel();
        if (b == null) { plan = null; info = null; return; }
        tower = b.tower();
        if (tower.placed) { // 建築の途中・未完でも、置かれていれば出入りの制限は効かせる
            if (plan == null || plan.ox != tower.x || plan.oy != tower.y || plan.oz != tower.z) { plan = tower.plan(); info = plan.analyze(); }
        } else { plan = null; info = null; }
    }

    public boolean active() { return plan != null; }

    private boolean inTower(net.minecraft.world.level.Level lv, int x, int y, int z) {
        if (plan == null || !(lv instanceof ServerLevel sl)) return false;
        return sl.dimension().identifier().toString().equals(tower.dim) && plan.inBox(x, y, z);
    }

    private static ServerLevel lvl(ServerPlayer p) { return (ServerLevel) p.level(); }
    /** 制限を素通りできるのは、管理者(OP)が創造モードかスペクテイターのとき。OPでもサバイバルなら、ふつうの人と同じ制限を受ける(テストで「誰でも入れる」ように見えないように)。 */
    private static boolean isAdmin(ServerPlayer p) { return TradeSettings.l("babel.adminBypass") != 0 && AdminService.isAdmin(p) && (p.isCreative() || p.isSpectator()); }
    private static void say(ServerPlayer p, String s) { p.sendSystemMessage(Component.literal(s)); }

    // ================================================================== 毎tick

    public void tick(long now) {
        if (babel() == null) return;
        refresh(now);
        if (plan == null) return;
        try {
            if (now >= nextNpcAt) { nextNpcAt = now + 2_000L; ensureNpcs(); }
            if (now >= nextWatchAt) { nextWatchAt = now + 250L; watch(now); }
            if (now >= nextDoorAt) { nextDoorAt = now + 500L; closeDoors(now); }
            if (now >= nextSignAt) { nextSignAt = now + 3_000L; ensureSigns(now); }
            if (now >= nextCounterAt) { nextCounterAt = now + 2_000L; ensureCounters(now); }
            if (now >= nextSweepAt) { nextSweepAt = now + 30_000L; babel().bjSweep(now, rng); babel().slotSweep(now, rng); sweepSeats(now); }
            if (now >= nextTrashAt) { nextTrashAt = now + 600_000L; sweepTrash(now); }
            conciergeTick(now);
            runFx(now);
        } catch (Throwable t) {
            LOG.error("[keiba] バベルの塔の舞台でエラー", t);
        }
    }

    // ---- ゴミ置き場の荷物の片づけ
    private long nextTrashAt;

    /** 荷物のチェストを空にして消し、マスを空ける。 */
    private void clearBin(Babel.Bin bin) {
        ServerLevel lv = levelOf(tower.dim);
        List<Integer> cells = babel().dropBin(bin.id);
        if (lv == null || plan == null) return;
        for (int idx : cells) { int[] pp = plan.trashPos(idx); try { com.keiba.mc.world.BabelHarvest.clearChest(lv, new BlockPos(pp[0], pp[1], pp[2])); } catch (RuntimeException e) { LOG.warn("[keiba] 荷物のチェストを消せませんでした: " + e); } }
    }

    /** 期限をすぎた荷物を処分する。 */
    private void sweepTrash(long now) {
        for (Babel.Bin bin : babel().expiredBins(now)) { LOG.info("[keiba] バベルの荷物 {}({} さん・{}号室)の期限が切れたので処分しました", bin.id, bin.ownerName, bin.room); clearBin(bin); }
    }

    // ---- NPC
    private void ensureNpcs() {
        ServerLevel lv = levelOf(tower.dim);
        if (lv == null || info == null) return;
        List<ServerPlayer> ps = lv.players();
        if (ps.isEmpty()) return;
        // 塔の中にいるバベルのNPCを、鍵ごとに集める(遠くへ動いたもの・古い配置のものも見つけて、増殖を防ぐ)
        Map<String, List<KeibaNpcEntity>> have = new HashMap<>();
        int[] bx = plan.box();
        AABB all = new AABB(bx[0], bx[2] - 12, bx[4], bx[1] + 1, bx[3] + 1, bx[5] + 1);
        Set<String> valid = new HashSet<>();
        for (BabelPlan.Npc n : info.npcs) valid.add(n.key);
        try {
            for (KeibaNpcEntity e : lv.getEntitiesOfClass(KeibaNpcEntity.class, all, x -> x.getStaffKey() != null && x.getStaffKey().startsWith("babel:"))) {
                if (!valid.contains(e.getStaffKey())) { e.discard(); continue; }   // 今の設計に無い鍵(古い配置のNPC)は片づける
                have.computeIfAbsent(e.getStaffKey(), q -> new ArrayList<>()).add(e);
            }
        } catch (RuntimeException ex) { LOG.warn("[keiba] バベルのNPCの一覧を取れませんでした: " + ex); return; }
        for (BabelPlan.Npc n : info.npcs) {
            boolean near = false;
            for (ServerPlayer sp : ps) {
                double dx = sp.getX() - n.x, dy = sp.getY() - n.y, dz = sp.getZ() - n.z;
                if (dx * dx + dz * dz <= 28 * 28 && Math.abs(dy) <= 5) { near = true; break; }   // 同じ階の人が近くにいるときだけ(別の階のNPCを下の階へ出さない)
            }
            if (!near) continue;
            try { ensureNpc(lv, n, have.getOrDefault(n.key, List.of())); } catch (RuntimeException e) { LOG.warn("[keiba] バベルのNPCを出せませんでした: " + n.key + " " + e); }
        }
    }

    private void ensureNpc(ServerLevel lv, BabelPlan.Npc n, List<KeibaNpcEntity> l) {
        BlockPos bp = new BlockPos(n.x, n.y, n.z);
        if (!lv.isLoaded(bp)) return;
        if (!l.isEmpty()) {
            for (int i = 1; i < l.size(); i++) l.get(i).discard();   // 同じ鍵が2体以上いたら1体にする
            KeibaNpcEntity e = l.get(0);
            double dx = e.getX() - (n.x + 0.5), dy = e.getY() - n.y, dz = e.getZ() - (n.z + 0.5);
            if (dx * dx + dz * dz > 9 || Math.abs(dy) > 2) {   // 持ち場から離れたら(落ちた・押された)、持ち場へ戻す
                e.teleportTo(n.x + 0.5, n.y, n.z + 0.5);
                e.setYRot(n.yaw);
            }
            return;
        }
        // 足元がまだ建っていない(建築の途中)ときは出さない。落ちて下の階にたまるのを防ぐ
        if (!lv.getBlockState(bp.below()).isSolid()) return;
        KeibaNpcEntity e = ModEntities.NPC.get().create(lv, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (e == null) return;
        e.setPos(n.x + 0.5, n.y, n.z + 0.5);
        e.setYRot(n.yaw);
        e.setYHeadRot(n.yaw);
        Role r;
        try { r = Role.valueOf(n.role); } catch (IllegalArgumentException ex) { r = Role.ATTENDANT; }
        e.setRole(r);
        e.setDisplayName(n.name);
        e.setStaffKey(n.key);
        e.setSpectator(true);
        e.setIdleWander(false);
        e.setHome(bp, 2);
        lv.addFreshEntity(e);
    }

    // ---- 入れない場所にいる人を戻す
    private void watch(long now) {
        ServerLevel lv = levelOf(tower.dim);
        if (lv == null) return;
        Babel b = babel();
        for (ServerPlayer sp : new ArrayList<>(lv.players())) {
            if (isAdmin(sp)) continue;
            int x = (int) Math.floor(sp.getX()), y = (int) Math.floor(sp.getY()), z = (int) Math.floor(sp.getZ());
            if (!plan.inBox(x, y, z)) continue;
            int f = plan.floorOfY(y);
            if (f < 1 || f > BabelPlan.FLOORS) continue;
            String uuid = sp.getStringUUID();
            String why = null;
            BabelPlan.Room r = plan.roomAt(x, y, z);
            if (r != null && !b.owns(uuid, r.number)) why = "そこは他の人の部屋です";
            else if (!b.canEnterFloor(uuid, f) && r == null) why = f == 3 ? "3階はハイランクパスポートを持つ人だけです" : "その階は、権利書や部屋を持つ人だけです";
            else if (!b.canEnterFloor(uuid, f)) why = "その階は入れません";
            if (why == null) continue;
            int[] a = plan.arrival(1);
            sp.teleportTo(lv, a[0] + 0.5, a[1] + 0.1, a[2] + 0.5, Set.of(), a[3], 0f, false);
            LOG.info("[keiba] バベルの入場制限: {} を {} 階から戻しました({})", sp.getGameProfile().name(), f, why);
            Long w = warnAt.get(sp.getUUID());
            if (w == null || now - w > 3000) { say(sp, "§c[バベルの塔] " + why + "。1階へ戻しました"); warnAt.put(sp.getUUID(), now); }
        }
    }

    // ---- 部屋番号(ドアの上の文字)。プレイヤーのいる階の部屋だけ、文字の表示を出す(ブロックの看板だと文字を持てないため、文字の表示を使う)
    private long nextSignAt, signResetAt, nextCounterAt, counterResetAt;
    private final Map<String, Integer> counterSig = new HashMap<>();
    private final Set<Integer> signed = new HashSet<>();

    private void ensureSigns(long now) {
        if (plan == null) return;
        if (now - signResetAt > 120_000L) { signResetAt = now; signed.clear(); } // 消えていたら作り直す
        ServerLevel lv = levelOf(tower.dim);
        if (lv == null) return;
        net.minecraft.server.MinecraftServer server = ks.server();
        Set<Integer> floors = new HashSet<>();
        for (ServerPlayer sp : lv.players()) {
            int f = plan.floorOfY((int) Math.floor(sp.getY()));
            if (f >= BabelPlan.STORAGE_FIRST && f <= BabelPlan.MANSION_LAST && plan.inBox((int) Math.floor(sp.getX()), (int) Math.floor(sp.getY()), (int) Math.floor(sp.getZ()))) floors.add(f);
        }
        for (int f : floors) {
            for (BabelPlan.Room r : BabelPlan.rooms(f)) {
                if (!signed.add(r.number)) continue;
                int fdx = Integer.signum(r.frontX - r.doorX), fdz = Integer.signum(r.frontZ - r.doorZ);
                double x = plan.ox + r.doorX + 0.5 + fdx * 0.53, y = plan.slabY(f) + 3.35, z = plan.oz + r.doorZ + 0.5 + fdz * 0.53;
                String slot = "d" + r.number;
                try {
                    var src = server.createCommandSourceStack().withSuppressedOutput();
                    server.getCommands().performPrefixedCommand(src, VisionLayout.summon(tower.dim, "babel", slot, x, y, z, 0.8, "center", VisionLayout.yaw(fdx, fdz)));
                    server.getCommands().performPrefixedCommand(src, VisionLayout.setText(tower.dim, "babel", slot,
                            VisionLayout.compSnbt(List.of(String.valueOf(r.number)), List.of(r.type.equals("storage") ? "aqua" : "gold"))));
                } catch (RuntimeException ignored) { signed.remove(r.number); }
            }
        }
    }

    /** カジノの台の上の「データカウンタ」(台番号・総回転・ボーナス回数・確率・差枚)。そのフロアに人がいる間だけ、数字が変わった台を書き換える。 */
    private void ensureCounters(long now) {
        if (plan == null || babel() == null) return;
        ServerLevel lv = levelOf(tower.dim);
        if (lv == null) return;
        if (now - counterResetAt > 120_000L) { counterResetAt = now; counterSig.clear(); }   // 消えていたら作り直す
        Set<Integer> floors = new HashSet<>();
        for (ServerPlayer sp : lv.players()) {
            int f = plan.floorOfY((int) Math.floor(sp.getY()));
            if ((f == 2 || f == 3) && plan.inBox((int) Math.floor(sp.getX()), (int) Math.floor(sp.getY()), (int) Math.floor(sp.getZ()))) floors.add(f);
        }
        if (floors.isEmpty()) return;
        net.minecraft.server.MinecraftServer server = ks.server();
        for (int f : floors) {
            for (int id = 1; id <= BabelPlan.slotCount(f); id++) {
                String key = Babel.slotKey(f, id);
                Map<String, Object> c;
                synchronized (ks.ranchLock()) { c = babel().slotCounter(key, now); }
                List<String> lines = new ArrayList<>(), colors = new ArrayList<>();
                for (Object o : Json.list(c, "lines")) lines.add(String.valueOf(o));
                for (Object o : Json.list(c, "colors")) colors.add(String.valueOf(o));
                String text = VisionLayout.compSnbt(lines, colors);
                Integer old = counterSig.get(key);
                if (old != null && old == text.hashCode()) continue;
                int[] pos = plan.slotPos(f, id);
                if (pos == null) continue;
                String slot = "m" + f + "_" + id;
                try {
                    var src = server.createCommandSourceStack().withSuppressedOutput();
                    server.getCommands().performPrefixedCommand(src, VisionLayout.summon(tower.dim, "babelslot", slot, pos[0] + 0.5, pos[1] + 1.62, pos[2] + 0.5, 0.5, "center", VisionLayout.yaw(0, pos[3])));
                    server.getCommands().performPrefixedCommand(src, VisionLayout.setText(tower.dim, "babelslot", slot, text));
                    server.getCommands().performPrefixedCommand(src, "execute in " + tower.dim + " run data merge entity " + VisionLayout.selector("babelslot", slot) + " {background:1342177280,shadow:1b,see_through:0b}");
                    counterSig.put(key, text.hashCode());
                } catch (RuntimeException ignored) { counterSig.remove(key); }
            }
        }
    }

    // ---- ドアの自動閉め
    private void trackDoor(String dim, BlockPos lower, long now) {
        doors.put(lower.asLong(), new Door(dim, lower, now + 2500L));
    }

    private void closeDoors(long now) {
        if (doors.isEmpty()) return;
        for (java.util.Iterator<Door> it = doors.values().iterator(); it.hasNext(); ) {
            Door d = it.next();
            if (now < d.closeAt) continue;
            ServerLevel lv = levelOf(d.dim);
            if (lv == null || !lv.isLoaded(d.pos)) { it.remove(); continue; }
            boolean busy = false;
            for (ServerPlayer sp : lv.players())
                if (!sp.isSpectator() && sp.distanceToSqr(d.pos.getX() + 0.5, d.pos.getY() + 0.5, d.pos.getZ() + 0.5) < 2.6 * 2.6) { busy = true; break; }
            if (busy) { d.closeAt = now + 1500L; continue; }
            setDoorOpen(lv, d.pos, false);
            it.remove();
        }
    }

    private void setDoorOpen(ServerLevel lv, BlockPos lower, boolean open) {
        for (int dy = 0; dy <= 1; dy++) {
            BlockPos p = lower.above(dy);
            BlockState st = lv.getBlockState(p);
            if (st.hasProperty(BlockStateProperties.OPEN) && st.getValue(BlockStateProperties.OPEN) != open)
                lv.setBlock(p, st.setValue(BlockStateProperties.OPEN, open), Block.UPDATE_CLIENTS);
        }
        BlockState st = lv.getBlockState(lower);
        boolean iron = st.getBlock() == Blocks_IRON_DOOR();
        snd(lv, lower.getX() + 0.5, lower.getY() + 1, lower.getZ() + 0.5, iron ? (open ? "block.iron_door.open" : "block.iron_door.close") : (open ? "block.wooden_door.open" : "block.wooden_door.close"), 1f, 1f);
    }

    private static Block Blocks_IRON_DOOR() { return net.minecraft.world.level.block.Blocks.IRON_DOOR; }

    // ================================================================== 右クリック

    /** ブロックを右クリックしたとき。true=この処理で受け付けた(通常の動作は止める)。 */
    public boolean onRightClick(ServerPlayer sp, BlockPos pos) {
        if (plan == null || babel() == null) return false;
        ServerLevel lv = lvl(sp);
        if (!inTower(lv, pos.getX(), pos.getY(), pos.getZ())) return false;
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        if (plan.liftAt(x, y, z)) { ks.ui().open(sp, "babel", "lift"); return true; }
        int ti = plan.trashIndexAt(x, y, z);
        if (ti >= 0) {   // 地下のゴミ置き場のチェスト: 荷物の持ち主だけが開ける
            Babel.Bin bin = babel().binAtCell(ti);
            if (bin == null || bin.owner.equals(sp.getStringUUID()) || isAdmin(sp)) return false;
            say(sp, "§c[バベルの塔] これは他の人の荷物です(" + bin.ownerName + " さんの荷物)");
            return true;
        }
        String kind = info == null ? null : info.points.get(BabelPlan.key(x, y, z));
        if (kind != null) {
            if (kind.equals("desk:trash")) { ks.ui().open(sp, "babel", "trash"); return true; }
            if (kind.startsWith("slot:") || kind.startsWith("bj:") || kind.startsWith("rl:")) ks.ui().open(sp, "casino", kind);
            else if (kind.equals("desk:reception")) ks.ui().open(sp, "babel", "reception");
            else if (kind.equals("desk:resident")) ks.ui().open(sp, "babel", "resident");
            else if (kind.startsWith("desk:cashier:")) ks.ui().open(sp, "babel", "cashier:" + kind.substring(13));
            else if (kind.startsWith("desk:prize:")) ks.ui().open(sp, "babel", "prize:" + kind.substring(11));
            return true;
        }
        BabelPlan.Room r = plan.roomDoorAt(x, y, z);
        if (r != null) {
            String uuid = sp.getStringUUID();
            if (isAdmin(sp) || babel().owns(uuid, r.number)) {
                BlockPos lower = y - plan.slabY(plan.floorOfY(y)) == 2 ? pos.below() : pos;
                boolean wasOpen = lv.getBlockState(lower).hasProperty(BlockStateProperties.OPEN) && lv.getBlockState(lower).getValue(BlockStateProperties.OPEN);
                setDoorOpen(lv, lower, !wasOpen);
                if (!wasOpen) trackDoor(tower.dim, lower, ks.now());
                else doors.remove(lower.asLong());
            } else {
                long now = ks.now();
                Long w = warnAt.get(sp.getUUID());
                if (w == null || now - w > 1500) { say(sp, "§c[バベルの塔] " + r.number + "号室は鍵がかかっています(持ち主だけが入れます)"); warnAt.put(sp.getUUID(), now); }
                snd(lv, x + 0.5, y + 0.5, z + 0.5, "block.chest.locked", 0.8f, 1f);
            }
            return true;
        }
        return false;
    }

    /** NPC に触ったとき。 */
    public void interactNpc(ServerPlayer sp, String key) {
        if (plan == null) return;
        if (key.equals("babel:reception") || key.startsWith("babel:guide")) ks.ui().open(sp, "babel", "reception");
        else if (key.startsWith("babel:resident")) ks.ui().open(sp, "babel", "resident");
        else if (key.startsWith("babel:cashier:")) ks.ui().open(sp, "babel", "cashier:" + key.substring(14));
        else if (key.startsWith("babel:prize:")) ks.ui().open(sp, "babel", "prize:" + key.substring(12));
        else if (key.equals("babel:trash")) ks.ui().open(sp, "babel", "trash");
        else if (key.startsWith("babel:concierge:")) ks.ui().open(sp, "babel", "concierge:" + key.substring(16));
        else if (key.startsWith("babel:bj:")) ks.ui().open(sp, "casino", "bj:" + key.substring(9));
        else if (key.startsWith("babel:rl:")) ks.ui().open(sp, "casino", "rl:" + key.substring(9));
        else if (key.equals("babel:support")) {
            say(sp, "§6[サポート係] §f4階は、冒険の道具をそろえる階です。作業台・かまど・金床・砥石・醸造台・織機・石切台・エンチャント台(本棚つき)が並んでいます。好きに使ってください。");
            say(sp, "§7ここで作ったものは持ち帰れます。置いてある道具は壊れません。");
        } else if (key.equals("babel:fishing")) {
            say(sp, "§6[釣り堀の係] §f5階は釣り堀です。足場から釣り竿を垂らしてください。のんびり釣れます。");
            say(sp, "§7釣り竿は、協会の受付などで手に入れるか、作業台(4階)で作れます。");
        } else if (key.equals("babel:crown")) {
            say(sp, "§6[王冠の庭の係] §f21階は、住人だけの空中庭園です。景色を楽しんでください。");
        }
    }

    // ================================================================== 荒らし防止: 持ち主だけは自分の部屋の中を編集できる

    public boolean mayEditAt(ServerPlayer sp, BlockPos pos) {
        if (plan == null || babel() == null) return false;
        ServerLevel lv = lvl(sp);
        if (!inTower(lv, pos.getX(), pos.getY(), pos.getZ())) return false;
        BabelPlan.Room r = plan.roomAt(pos.getX(), pos.getY(), pos.getZ());
        return r != null && babel().owns(sp.getStringUUID(), r.number);
    }

    /** 台に座っているはずの人が、いなくなっていたり、階から離れていたら、台を空ける(ボーナスは自動で消化して精算)。 */
    private void sweepSeats(long now) {
        Babel b = babel();
        if (b == null || plan == null) return;
        for (Map.Entry<String, String> e : b.slotOccupants().entrySet()) {
            String key = e.getKey(), uuid = e.getValue();
            ServerPlayer p = null;
            try { p = ks.server().getPlayerList().getPlayer(java.util.UUID.fromString(uuid)); } catch (RuntimeException ignored) { }
            boolean away = p == null;
            if (!away) { try { away = !seated(p, Integer.parseInt(key.split(":")[0])); } catch (RuntimeException ignored) { away = true; } }
            if (away) b.slotRelease(key, uuid, now, rng);
        }
    }

    public void leave(ServerPlayer sp) {
        try {
            if (babel() != null) {
                babel().bjFinish(sp.getStringUUID(), ks.now(), rng);
                babel().slotReleaseAll(sp.getStringUUID(), ks.now(), rng);   // 強制ログアウト・切断: 台の「使用中」を外し、ボーナスは自動で消化して精算する
            }
        } catch (RuntimeException ignored) { }
    }

    // ================================================================== 移動

    /** @return {メッセージ, "1"成功/"0"失敗}。target = floor:N / room:NNN */
    public String[] teleport(ServerPlayer p, String target) {
        Babel b = babel();
        if (b == null || plan == null) return new String[]{"バベルの塔は、まだ建っていません", "0"};
        if (!Babel.enabled() && !isAdmin(p)) return new String[]{"バベルの塔は今お休みです", "0"};
        if (ks.director().isWatching(p.getUUID())) return new String[]{"観戦中は移動できません(スニークで観戦をやめてから)", "0"};
        long now = System.currentTimeMillis();
        Long last = tpLast.get(p.getUUID());
        if (last != null && now - last < 1200) return new String[]{"少しお待ちください", "0"};
        String uuid = p.getStringUUID();
        ServerLevel lv = levelOf(tower.dim);
        if (lv == null) return new String[]{"その場所はいま読み込めません", "0"};
        double x, y, z; float yaw; String label;
        try {
            if (target.startsWith("floor:")) {
                int n = Integer.parseInt(target.substring(6));
                if (n < 1 || n > BabelPlan.FLOORS) return new String[]{"そんな階はありません", "0"};
                if (!isAdmin(p) && !b.canEnterFloor(uuid, n)) return new String[]{"その階には、まだ入れません", "0"};
                int[] a = plan.arrival(n);
                x = a[0] + 0.5; y = a[1] + 0.1; z = a[2] + 0.5; yaw = a[3];
                label = n + "階 " + BabelPlan.floorName(n);
            } else if (target.startsWith("room:")) {
                int n = Integer.parseInt(target.substring(5));
                BabelPlan.Room r = BabelPlan.room(n);
                if (r == null) return new String[]{"そんな部屋はありません", "0"};
                if (!isAdmin(p) && !b.owns(uuid, n)) return new String[]{"その部屋は、あなたの部屋ではありません", "0"};
                x = plan.ox + r.inX + 0.5; y = plan.slabY(r.floor) + 1.1; z = plan.oz + r.inZ + 0.5; yaw = r.yawIn;
                label = n + "号室";
            } else if (target.startsWith("trash:")) {
                if (!isAdmin(p) && b.binsOf(uuid).isEmpty()) return new String[]{"あなたの荷物は、ゴミ置き場にありません", "0"};
                int[] a = plan.trashArrival();
                int ci = 0;
                try { ci = Integer.parseInt(target.substring(6)); } catch (NumberFormatException ex) { ci = 0; }
                if (ci > 0) { int[] cp = plan.trashPos(ci - 1); x = cp[0] + 0.5; y = cp[1] + 0.1; z = cp[2] + 1.5; yaw = 180; }
                else { x = a[0] + 0.5; y = a[1] + 0.1; z = a[2] + 0.5; yaw = a[3]; }
                label = "地下のゴミ置き場";
            } else return new String[]{"行き先が分かりません", "0"};
        } catch (NumberFormatException e) {
            return new String[]{"行き先が分かりません", "0"};
        }
        if (!lv.isLoaded(BlockPos.containing(x, y, z))) lv.getChunk((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
        if (p.isPassenger()) p.stopRiding();
        snd(lv, p.getX(), p.getY(), p.getZ(), "block.piston.extend", 0.6f, 1.4f);
        p.teleportTo(lv, x, y, z, Set.of(), yaw, 0f, false);
        tpLast.put(p.getUUID(), now);
        snd(lv, x, y, z, "block.note_block.chime", 1f, 1.5f);
        lv.sendParticles(ParticleTypes.END_ROD, x, y + 1, z, 12, 0.4, 0.6, 0.4, 0.02);
        ks.bars().toast(p.getUUID(), "§6" + label + " に着きました", ks.now());
        return new String[]{label + " へ移動しました", "1"};
    }

    // ================================================================== 画面(ブロックの並び)

    private static Map<String, Object> h(String t) { return Json.map("t", "h", "text", t); }
    private static Map<String, Object> p(String t) { return Json.map("t", "p", "text", t); }
    private static Map<String, Object> dim(String t) { return Json.map("t", "dim", "text", t); }
    private static Map<String, Object> kv(String k, String v) { return Json.map("t", "kv", "k", k, "v", v); }
    private static Map<String, Object> gap() { return Json.map("t", "gap"); }
    private static Map<String, Object> btns(Map<String, Object>... items) { return Json.map("t", "btns", "items", new ArrayList<Object>(Arrays.asList((Object[]) items))); }
    private static Map<String, Object> btn(String label, String action, Object... args) { return Json.map("label", label, "action", action, "args", Json.map(args), "on", true); }
    private static Map<String, Object> off(Map<String, Object> b, String note) { b.put("on", false); b.put("note", note); return b; }
    private static Map<String, Object> color(Map<String, Object> b, String c) { b.put("color", c); return b; }
    private static Map<String, Object> view(String label, String arg) { return btn(label, "babel.view", "arg", arg); }

    private Map<String, Object> panel(String title, List<Object> blocks) {
        return Json.map("title", title, "blocks", blocks);
    }

    private List<Object> statusBlocks(String uuid) {
        Babel b = babel();
        Map<String, Object> s = b.status(uuid);
        List<Object> l = new ArrayList<>();
        l.add(kv("チップ", Json.l(s, "chips", 0) + "枚"));
        l.add(kv("住人の権利書", Json.b(s, "right", false) ? "持っています" : "まだありません"));
        l.add(kv("ハイランクパスポート", Json.b(s, "passport", false) ? "持っています" : "まだありません"));
        return l;
    }

    public Map<String, Object> screen(ServerPlayer pl, String arg) {
        Babel b = babel();
        if (b == null || plan == null) return panel("バベルの塔", new ArrayList<>(List.of(p("バベルの塔は、まだ建っていません。管理者に聞いてください。"))));
        String uuid = pl.getStringUUID();
        if (arg == null || arg.isEmpty()) arg = "lift";
        String[] a = arg.split(":");
        switch (a[0]) {
            case "lift": return liftScreen(pl);
            case "reception": return receptionScreen(a);
            case "resident": return residentScreen(pl, a);
            case "trash": return trashScreen(pl);
            case "concierge": return conciergeScreen(pl, a.length > 1 ? a[1] : "");
            case "cashier": return cashierScreen(pl, a.length > 1 ? Integer.parseInt(a[1]) : 2);
            case "prize": return prizeScreen(pl, a.length > 1 ? Integer.parseInt(a[1]) : 2);
            default: return liftScreen(pl);
        }
    }

    // ---- コンシェルジュ(マンション・倉庫の階ごと。グレードが上がるほどサービスが増える)
    /** id, 名前, 使えるグレード(0〜3), 料金の倍率 */
    private static final String[][] SERVICES = {
            {"meal", "軽食を届けてもらう", "0", "1"},
            {"rest", "体を休める(体力・満腹の回復)", "0", "1"},
            {"tea", "ティータイム(やすらぎの香りと回復)", "0", "1"},
            {"gift", "きょうのお土産を受け取る", "0", "0"},
            {"night", "暗視のお茶(10分)", "1", "2"},
            {"terrace", "バルコニーのティーセット(お菓子と夜景の暗視 5分)", "1", "2"},
            {"swift", "快速のマッサージ(10分)", "2", "3"},
            {"stars", "星空ショー(階全体に光と音の演出)", "2", "3"},
            {"luck", "幸運のおまじない(10分)", "2", "4"},
            {"course", "フルコース(回復と各種の効果 10分)", "3", "6"},
            {"music", "音楽会(階全体にメロディー)", "0", "1"},
            {"lottery", "福引(ランダムな景品)", "1", "2"},
            {"terraceparty", "バルコニーパーティ(階全体に灯りとお菓子)", "1", "3"},
            {"spa", "温泉気分(回復と火・ダメージへの守り 5分)", "2", "3"},
            {"meteor", "流れ星のショー(窓の外の空に)", "2", "4"},
            {"fireworks", "花火大会(窓の外の空に、本格的な打ち上げ)", "3", "6"},
            {"finale", "特大花火(フィナーレつきの大花火大会)", "3", "10"} };

    private static long svcPrice(String[] sv) { return Money.mul(TradeSettings.l("babel.svc.base"), Long.parseLong(sv[3])); }

    private Map<String, Object> conciergeScreen(ServerPlayer pl, String floorArg) {
        int fl;
        try { fl = Integer.parseInt(floorArg); } catch (NumberFormatException e) { fl = plan.floorOfY((int) Math.floor(pl.getY())); }
        boolean mansion = BabelPlan.zone(fl).equals("mansion");
        int tier = mansion ? BabelPlan.tier(fl) : 0;
        List<Object> bl = new ArrayList<>();
        bl.add(p((mansion ? "いらっしゃいませ。" + BabelPlan.TIER_NAME[tier] + "階のコンシェルジュです。" : "倉庫の管理人です。")
                + "ご用命をどうぞ。料金は、その場でお支払いいただきます。"));
        List<Map<String, Object>> items = new ArrayList<>();
        for (String[] sv : SERVICES) {
            int need = Integer.parseInt(sv[2]);
            Map<String, Object> bt = btn(sv[1] + "  " + Money.fmt(svcPrice(sv)), "babel.svc", "svc", sv[0], "floor", String.valueOf(fl));
            if (need > tier) off(bt, mansion ? "上のグレードの階のサービスです" : "マンションの階のサービスです");
            items.add(bt);
        }
        bl.add(h("サービス"));
        bl.add(Json.map("t", "btns", "items", new ArrayList<Object>(items), "column", true));
        bl.add(gap());
        if (mansion && Concierge.enabled() && TradeSettings.l("conc.order.on") != 0) {
            bl.add(h("ルームサービス(お部屋のあるお客様へ)"));
            List<Map<String, Object>> rs = new ArrayList<>();
            rs.add(btn("新聞を届けてもらう  " + Money.fmt(Concierge.priceOf("news")), "babel.rs", "kind", "news", "floor", String.valueOf(fl)));
            for (String[] dk : Concierge.DRINKS) rs.add(btn(dk[1] + "  " + Money.fmt(Concierge.priceOf("drink")), "babel.rs", "kind", "drink", "item", dk[0], "floor", String.valueOf(fl)));
            bl.add(Json.map("t", "btns", "items", new ArrayList<Object>(rs), "column", true));
            bl.add(dim("頼むと、係がお客様のそばへお持ちします(この階にいるとき)。"));
            bl.add(gap());
        }
        bl.add(btns(view("住人の手続き(権利書・引っ越し・退去)", "resident"), view("エレベーターを呼ぶ", "lift")));
        bl.add(dim("グレードの高い階ほど、サービスが増えます(ロイヤルでは、フルコースが受けられます)。"));
        return panel(mansion ? "コンシェルジュ" : "倉庫の管理人", bl);
    }

    private Map<String, Object> serviceAction(ServerPlayer pl, Map<String, Object> a) {
        String svc = Json.str(a, "svc", ""), fa = Json.str(a, "floor", "");
        String back = "concierge:" + fa;
        int fl;
        try { fl = Integer.parseInt(fa); } catch (NumberFormatException e) { return res("そのサービスは受けられません", false, "babel", "lift"); }
        boolean mansion = BabelPlan.zone(fl).equals("mansion");
        int tier = mansion ? BabelPlan.tier(fl) : 0;
        if (!Babel.enabled() && !isAdmin(pl)) return res("バベルの塔は今お休みです", false, "babel", back);
        if (!isAdmin(pl) && !babel().canEnterFloor(pl.getStringUUID(), fl)) return res("この階のサービスは受けられません", false, "babel", "lift");
        String[] sv = null;
        for (String[] s : SERVICES) if (s[0].equals(svc)) sv = s;
        if (sv == null || Integer.parseInt(sv[2]) > tier) return res("そのサービスは、この階では受けられません", false, "babel", back);
        long price = svcPrice(sv);
        if (price > 0 && !ks.economy().withdraw(pl.getStringUUID(), price)) return res("お金が足りません(" + Money.fmt(price) + ")", false, "babel", back);
        int t10 = 20 * 60 * 10;
        switch (svc) {
            case "meal": {
                ItemStack st = new ItemStack(tier >= 3 ? Items.GOLDEN_CARROT : tier >= 1 ? Items.COOKED_BEEF : Items.BREAD, tier >= 3 ? 16 : 12);
                if (!pl.getInventory().add(st)) pl.drop(st, false, net.minecraft.util.Prediction.SERVER_ONLY);
                break;
            }
            case "rest":
                pl.setHealth(pl.getMaxHealth());
                pl.getFoodData().setFoodLevel(20);
                break;
            case "tea":
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.REGENERATION, 20 * (10 + 5 * tier), 0));
                pl.getFoodData().setFoodLevel(Math.min(20, pl.getFoodData().getFoodLevel() + 6 + 2 * tier));
                later(pl, 0, "block.brewing_stand.brew", 0.8f, 1.2f, "happy", 12);
                later(pl, 600, "block.note_block.chime", 0.8f, 1.5f, "note", 8);
                break;
            case "gift": {
                long gap = TradeSettings.l("babel.gift.hours") * 3600_000L, nowMs = System.currentTimeMillis();
                Long last = gifts.get(pl.getStringUUID());
                if (last != null && nowMs - last < gap) {
                    if (price > 0) ks.economy().deposit(pl.getStringUUID(), price);
                    long m = (gap - (nowMs - last)) / 60_000L;
                    return res("お土産は、あと " + (m / 60) + "時間" + (m % 60) + "分 でお渡しできます", false, "babel", back);
                }
                gifts.put(pl.getStringUUID(), nowMs);
                giveGift(pl, tier);
                break;
            }
            case "night":
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION, t10, 0));
                break;
            case "terrace": {
                ItemStack st = new ItemStack(Items.COOKIE, 8);
                if (!pl.getInventory().add(st)) pl.drop(st, false, net.minecraft.util.Prediction.SERVER_ONLY);
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION, 20 * 60 * 5, 0, true, false));
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.REGENERATION, 20 * 20, 0, true, false));
                later(pl, 0, "block.brewing_stand.brew", 0.8f, 1.1f, "sparkle", 10);
                break;
            }
            case "stars":
                starShow(pl, false);
                break;
            case "fireworks":
                starShow(pl, true);
                break;
            case "finale": {
                int ff = plan.floorOfY((int) Math.floor(pl.getY()));
                skyFireworks(pl.getX(), pl.getY(), pl.getZ(), ff, 36, true);
                for (ServerPlayer o : lvl(pl).players()) if (inTower(lvl(o), (int) Math.floor(o.getX()), (int) Math.floor(o.getY()), (int) Math.floor(o.getZ())) && plan.floorOfY((int) Math.floor(o.getY())) == ff) say(o, "§d[コンシェルジュ] §f特大花火の始まりです。最後の大輪まで、どうぞごゆっくり。");
                break;
            }
            case "music": musicShow(pl, tier); break;
            case "lottery": lottery(pl, tier); break;
            case "terraceparty": terraceParty(pl, tier); break;
            case "meteor": meteorShow(pl, tier); break;
            case "spa":
                pl.setHealth(pl.getMaxHealth());
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.REGENERATION, 20 * 60 * 5, 1));
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE, 20 * 60 * 5, 0));
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.RESISTANCE, 20 * 60 * 5, 0));
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.ABSORPTION, 20 * 60 * 5, 1));
                for (int i = 0; i < 6; i++) later(pl, 400L * i, "block.bubble_column.upwards_ambient", 0.8f, 1.0f, "happy", 14);
                break;
            case "luck":
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.LUCK, t10, tier >= 3 ? 2 : 1));
                later(pl, 0, "block.amethyst_block.chime", 0.8f, 1.3f, "glow", 14);
                break;
            case "swift":
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SPEED, t10, 1));
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.HASTE, t10, 1));
                break;
            default: // course
                pl.setHealth(pl.getMaxHealth());
                pl.getFoodData().setFoodLevel(20);
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.REGENERATION, t10, 1));
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION, t10, 0));
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SPEED, t10, 1));
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.HASTE, t10, 1));
                pl.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.LUCK, t10, 1));
        }
        snd(lvl(pl), pl.getX(), pl.getY(), pl.getZ(), "block.note_block.bell", 0.8f, 1.4f);
        return res("「" + sv[1] + "」をお受けしました" + (price > 0 ? "(" + Money.fmt(price) + ")" : ""), true, "babel", back);
    }

    private final Map<String, Long> gifts = new HashMap<>();
    private final Map<UUID, Integer> greeted = new HashMap<>();
    private long nextSupportAt, nextEventAt;
    private int eventRot;

    /** 贈り物(グレードが高いほど豪華)。 */
    private void giveGift(ServerPlayer pl, int tier) {
        ItemStack[] set;
        switch (tier) {
            case 0: set = new ItemStack[]{ new ItemStack(Items.BREAD, 16), new ItemStack(Items.COOKIE, 16) }; break;
            case 1: set = new ItemStack[]{ new ItemStack(Items.COOKED_BEEF, 16), new ItemStack(Items.GOLDEN_APPLE, 1) }; break;
            case 2: set = new ItemStack[]{ new ItemStack(Items.GOLDEN_CARROT, 24), new ItemStack(Items.GOLDEN_APPLE, 3), new ItemStack(Items.FIREWORK_ROCKET, 16) }; break;
            default: set = new ItemStack[]{ new ItemStack(Items.GOLDEN_CARROT, 32), new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 1), new ItemStack(Items.FIREWORK_ROCKET, 32), new ItemStack(Items.EXPERIENCE_BOTTLE, 16) };
        }
        for (ItemStack st : set) if (!pl.getInventory().add(st)) pl.drop(st, false, net.minecraft.util.Prediction.SERVER_ONLY);
        later(pl, 0, "entity.item.pickup", 0.8f, 1.0f, "happy", 10);
    }

    /** 星空ショー/花火: 階にいる人みんなに、光と音の演出。 */
    private void starShow(ServerPlayer pl, boolean fire) {
        int f = plan.floorOfY((int) Math.floor(pl.getY()));
        if (fire) skyFireworks(pl.getX(), pl.getY(), pl.getZ(), f, 14 + 4 * Math.max(0, Math.min(3, BabelPlan.tier(f))), true);
        for (ServerPlayer o : lvl(pl).players()) {
            if (!inTower(lvl(o), (int) Math.floor(o.getX()), (int) Math.floor(o.getY()), (int) Math.floor(o.getZ())) || plan.floorOfY((int) Math.floor(o.getY())) != f) continue;
            if (fire) {
                say(o, "§d[コンシェルジュ] §f花火が上がります。窓の外・バルコニーの空をご覧ください。");
                later(o, 0, "entity.firework_rocket.launch", 1.0f, 1.0f, "firework", 16);
            } else {
                for (int i = 0; i < 10; i++) later(o, 450L * i, "block.amethyst_block.chime", 0.7f, 0.8f + 0.08f * i, "sparkle", 20);
                say(o, "§b[コンシェルジュ] §f星空をお楽しみください。");
            }
        }
    }

    /** 音楽会: 階にいる人に、音階のメロディーと音符。 */
    private void musicShow(ServerPlayer pl, int tier) {
        int f = plan.floorOfY((int) Math.floor(pl.getY()));
        float[] mel = {1.0f, 1.12f, 1.26f, 1.5f, 1.68f, 1.5f, 1.26f, 1.12f, 1.0f, 1.26f, 1.5f, 2.0f};
        String[] inst = {"block.note_block.harp", "block.note_block.bell", "block.note_block.flute", "block.note_block.chime"};
        for (ServerPlayer o : lvl(pl).players()) {
            if (!inTower(lvl(o), (int) Math.floor(o.getX()), (int) Math.floor(o.getY()), (int) Math.floor(o.getZ())) || plan.floorOfY((int) Math.floor(o.getY())) != f) continue;
            for (int i = 0; i < mel.length; i++) later(o, 380L * i, inst[(i / 3) % (1 + Math.min(3, tier))], 0.9f, mel[i], "note", 6);
            o.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.REGENERATION, 20 * 6, 0, true, false));
            say(o, "§e[コンシェルジュ] §f音楽会の時間です。ごゆっくりお聴きください。");
        }
    }

    /** 福引: ランダムな景品(グレードが高いほど当たりが良い)。 */
    private void lottery(ServerPlayer pl, int tier) {
        int r = frng.nextInt(100) - tier * 6;
        ItemStack st;
        if (r < 8) st = new ItemStack(Items.ENCHANTED_GOLDEN_APPLE, 1);
        else if (r < 25) st = new ItemStack(Items.GOLDEN_APPLE, 2 + tier);
        else if (r < 45) st = new ItemStack(Items.EXPERIENCE_BOTTLE, 8 + 4 * tier);
        else if (r < 65) st = new ItemStack(Items.FIREWORK_ROCKET, 8 + 4 * tier);
        else if (r < 85) st = new ItemStack(Items.COOKED_BEEF, 12);
        else st = new ItemStack(Items.COOKIE, 8);
        if (!pl.getInventory().add(st)) pl.drop(st, false, net.minecraft.util.Prediction.SERVER_ONLY);
        later(pl, 0, "block.note_block.bell", 1.0f, 1.5f, "happy", 12);
        later(pl, 300, "entity.player.levelup", 0.8f, 1.0f, "sparkle", 20);
        say(pl, "§6[コンシェルジュ] §f福引の結果は… " + st.getHoverName().getString() + " ×" + st.getCount() + " です。");
    }

    /** バルコニーパーティ: 階の人に灯りとお菓子、ゆっくり再生する効果。 */
    private void terraceParty(ServerPlayer pl, int tier) {
        int f = plan.floorOfY((int) Math.floor(pl.getY()));
        for (ServerPlayer o : lvl(pl).players()) {
            if (!inTower(lvl(o), (int) Math.floor(o.getX()), (int) Math.floor(o.getY()), (int) Math.floor(o.getZ())) || plan.floorOfY((int) Math.floor(o.getY())) != f) continue;
            for (int i = 0; i < 8; i++) later(o, 600L * i, i % 2 == 0 ? "block.note_block.chime" : "block.amethyst_block.chime", 0.8f, 1.0f + 0.06f * i, i % 2 == 0 ? "glow" : "sparkle", 20);
            o.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.REGENERATION, 20 * 20, 0, true, false));
            ItemStack sb = new ItemStack(Items.COOKIE, 6);
            if (!o.getInventory().add(sb)) o.drop(sb, false, net.minecraft.util.Prediction.SERVER_ONLY);
            say(o, "§b[コンシェルジュ] §fバルコニーパーティです。灯りの下で、お菓子をどうぞ。");
        }
    }

    /** 流れ星: 窓の外の空に、光の尾をひいて流れる。 */
    private void meteorShow(ServerPlayer pl, int tier) {
        int f = plan.floorOfY((int) Math.floor(pl.getY()));
        double ox = tower.x + 0.5, oz = tower.z + 0.5, base = Math.atan2(pl.getZ() - oz, pl.getX() - ox);
        long t0 = System.currentTimeMillis();
        int n = 5 + 2 * tier;
        for (int m = 0; m < n; m++) {
            double ang = base + (frng.nextDouble() - 0.5) * 1.2, rad = BabelPlan.half(f) + 16 + frng.nextDouble() * 14;
            double sx = ox + Math.cos(ang) * rad, sz = oz + Math.sin(ang) * rad, sy = pl.getY() + 22 + frng.nextDouble() * 10;
            double dx = (frng.nextDouble() - 0.5) * 10, dz = (frng.nextDouble() - 0.5) * 10;
            long at = t0 + 900L * m;
            for (int k = 0; k < 12; k++) bursts.add(new Burst(at + 70L * k, sx + dx * k / 12.0, sy - 14.0 * k / 12.0, sz + dz * k / 12.0, 0, 0, k == 0 ? "block.amethyst_block.chime" : null, 2.0f, 1.2f + 0.04f * m));
            bursts.add(new Burst(at + 900, sx + dx, sy - 14, sz + dz, 2, 0.25, "entity.firework_rocket.twinkle", 2.0f, 1.4f));
        }
        for (ServerPlayer o : lvl(pl).players()) {
            if (!inTower(lvl(o), (int) Math.floor(o.getX()), (int) Math.floor(o.getY()), (int) Math.floor(o.getZ())) || plan.floorOfY((int) Math.floor(o.getY())) != f) continue;
            say(o, "§b[コンシェルジュ] §f流れ星が見られます。窓の外の空をご覧ください。願いごとをどうぞ。");
            o.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.LUCK, 20 * 60 * 3, 0, true, false));
        }
    }

    /** マンションの階にいる人への、挨拶・自動サポート・催し。 */
    private void conciergeTick(long now) {
        if (now < nextSupportAt) return;
        nextSupportAt = now + 5_000L;
        ServerLevel lv = levelOf(tower.dim);
        if (lv == null) return;
        boolean support = TradeSettings.l("babel.support.on") != 0;
        Map<Integer, List<ServerPlayer>> byFloor = new TreeMap<>();
        Set<UUID> here = new HashSet<>();
        for (ServerPlayer sp : lv.players()) {
            if (!inTower(lv, (int) Math.floor(sp.getX()), (int) Math.floor(sp.getY()), (int) Math.floor(sp.getZ()))) continue;
            int f = plan.floorOfY((int) Math.floor(sp.getY()));
            if (f < BabelPlan.MANSION_FIRST || f > BabelPlan.MANSION_LAST) continue;
            here.add(sp.getUUID());
            byFloor.computeIfAbsent(f, k -> new ArrayList<>()).add(sp);
            int tier = BabelPlan.tier(f);
            Integer g = greeted.get(sp.getUUID());
            if (g == null || g != f) {
                greeted.put(sp.getUUID(), f);
                String[] hello = {
                        "いらっしゃいませ。ごゆっくりお過ごしください。",
                        "おかえりなさいませ。バルコニーのティーセットをご用意できます。",
                        "おかえりなさいませ。星空ショーと幸運のおまじないを承ります。",
                        "ようこそ、ロイヤルフロアへ。花火もフルコースも、ご用命ください。" };
                say(sp, "§6[コンシェルジュ] §f" + hello[tier]);
                later(sp, 0, "block.note_block.bell", 0.6f, 1.2f + 0.1f * tier, tier >= 2 ? "sparkle" : "happy", 6 + 4 * tier);
            }
            if (support) supportFor(sp, f, tier);
        }
        greeted.keySet().retainAll(here);
        // 催し(階ごと。グレードで中身が変わる)
        long gapMs = Math.max(1, TradeSettings.l("babel.event.minutes")) * 60_000L;
        if (nextEventAt == 0) nextEventAt = now + gapMs;
        if (now < nextEventAt || byFloor.isEmpty()) return;
        nextEventAt = now + gapMs;
        eventRot++;
        for (Map.Entry<Integer, List<ServerPlayer>> e : byFloor.entrySet()) {
            int tier = BabelPlan.tier(e.getKey());
            List<String> pool = new ArrayList<>(List.of("tea", "music"));
            if (tier >= 1) pool.addAll(List.of("lights", "party", "lottery", "dance"));
            if (tier >= 2) pool.addAll(List.of("stars", "meteor"));
            if (tier >= 3) pool.add("fireworks");
            String pick = pool.get(Math.floorMod(eventRot + e.getKey(), pool.size()));
            ServerPlayer lead = e.getValue().get(0);
            switch (pick) {
                case "tea":
                    for (ServerPlayer sp : e.getValue()) {
                        say(sp, "§6[コンシェルジュ] §fティータイムです。温かいお茶をどうぞ。");
                        for (int i = 0; i < 4 + 2 * tier; i++) later(sp, 500L * i, "block.brewing_stand.brew", 0.7f, 1.0f + 0.05f * i, "happy", 12 + 4 * tier);
                        sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.REGENERATION, 20 * 10, 0));
                        sp.getFoodData().setFoodLevel(Math.min(20, sp.getFoodData().getFoodLevel() + 4));
                    }
                    break;
                case "music": musicShow(lead, tier); break;
                case "lights":
                    for (ServerPlayer sp : e.getValue()) {
                        say(sp, "§e[コンシェルジュ] §fバルコニーのライトアップが始まりました。");
                        for (int i = 0; i < 6 + 2 * tier; i++) later(sp, 400L * i, "block.beacon.activate", 0.6f, 1.0f + 0.05f * i, "glow", 18);
                        sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION, 20 * 40, 0, true, false));
                    }
                    break;
                case "party": terraceParty(lead, tier); break;
                case "lottery":
                    for (ServerPlayer sp : e.getValue()) if (frng.nextInt(3) == 0) lottery(sp, tier);
                    for (ServerPlayer sp : e.getValue()) say(sp, "§6[コンシェルジュ] §f福引大会です。運のいい方に景品をお届けしました。");
                    break;
                case "dance":
                    for (ServerPlayer sp : e.getValue()) {
                        say(sp, "§d[コンシェルジュ] §fダンスタイムです。音楽に合わせてどうぞ。");
                        for (int i = 0; i < 8; i++) later(sp, 350L * i, "block.note_block.bit", 0.8f, i % 2 == 0 ? 1.0f : 1.5f, "note", 6);
                        sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SPEED, 20 * 30, 1, true, false));
                        sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.JUMP_BOOST, 20 * 30, 1, true, false));
                    }
                    break;
                case "stars":
                    starShow(lead, false);
                    break;
                case "meteor": meteorShow(lead, tier); break;
                default: // fireworks
                    starShow(lead, true);
                    for (ServerPlayer sp : e.getValue()) sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.LUCK, 20 * 120, 0));
            }
        }
    }

    /** 自動サポート(5秒ごと)。グレードが高いほど手厚い。バルコニーでは、夜景を楽しめるよう暗視と再生もつける。 */
    private void supportFor(ServerPlayer sp, int floor, int tier) {
        if (sp.getHealth() < sp.getMaxHealth()) sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.REGENERATION, 120, tier >= 3 ? 1 : 0, true, false));
        int food = sp.getFoodData().getFoodLevel();
        if (food < (tier >= 1 ? 18 : 12)) sp.getFoodData().setFoodLevel(food + 1 + (tier >= 2 ? 1 : 0));
        if (tier >= 1) {   // 悪い効果をそっと治す
            sp.removeEffect(net.minecraft.world.effect.MobEffects.POISON);
            sp.removeEffect(net.minecraft.world.effect.MobEffects.NAUSEA);
            sp.removeEffect(net.minecraft.world.effect.MobEffects.BLINDNESS);
            sp.removeEffect(net.minecraft.world.effect.MobEffects.WEAKNESS);
            sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SLOW_FALLING, 120, 0, true, false));   // 高い階でも落ちてもけがをしない
        }
        if (tier >= 2) {
            sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION, 20 * 15, 0, true, false));
            sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SATURATION, 40, 0, true, false));
            sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.WATER_BREATHING, 120, 0, true, false));
        }
        if (tier >= 3) {
            sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SPEED, 120, 0, true, false));
            sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.RESISTANCE, 120, 0, true, false));
            sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.LUCK, 120, 0, true, false));
        }
        // バルコニー(外壁の外側)にいるあいだ
        double dx = Math.abs(sp.getX() - (tower.x + 0.5)), dz = Math.abs(sp.getZ() - (tower.z + 0.5));
        if (Math.max(dx, dz) > BabelPlan.half(floor) + 0.5) {
            sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.NIGHT_VISION, 20 * 12, 0, true, false));
            sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.REGENERATION, 120, tier >= 2 ? 1 : 0, true, false));
        }
    }

    private Map<String, Object> liftScreen(ServerPlayer pl) {
        Babel b = babel();
        String uuid = pl.getStringUUID();
        List<Object> bl = new ArrayList<>();
        int here = plan.floorOfY((int) Math.floor(pl.getY()));
        bl.add(p("行き先を選ぶと、エレベーターで移動します。" + (here >= 1 && here <= BabelPlan.FLOORS ? "(いま " + here + "階)" : "")));
        List<Map<String, Object>> items = new ArrayList<>();
        boolean admin = isAdmin(pl);
        if (admin) {
            for (int n = 1; n <= BabelPlan.FLOORS; n++) items.add(btn(n + "階 " + BabelPlan.floorName(n), "babel.go", "target", "floor:" + n));
            items.add(btn("地下のゴミ置き場", "babel.go", "target", "trash:0"));
        } else {
            for (Object o : b.destinations(uuid)) {
                Map<?, ?> d = (Map<?, ?>) o;
                String kind = String.valueOf(d.get("kind")), id = String.valueOf(((Number) d.get("id")).longValue());
                Map<String, Object> bt = btn(String.valueOf(d.get("label")), "babel.go", "target", kind + ":" + id);
                if (!Boolean.TRUE.equals(d.get("ok"))) off(bt, String.valueOf(d.get("why")));
                if (kind.equals("floor")) bt.put("label", id + "階 " + d.get("label"));
                items.add(bt);
            }
        }
        bl.add(h("行ける場所"));
        bl.add(Json.map("t", "btns", "items", new ArrayList<Object>(items), "column", true));
        bl.add(gap());
        bl.addAll(statusBlocks(uuid));
        bl.add(dim("4階から上は、1階の住人窓口で「バベル住人の権利書」を買うと入れます。部屋に入るには、その部屋を借りる(買う)必要があります。"));
        return panel("エレベーター", bl);
    }

    private Map<String, Object> receptionScreen(String[] a) {
        List<Object> bl = new ArrayList<>();
        if (a.length >= 3 && a[1].equals("topic")) {
            for (Map<String, Object> t : BabelGuide.topics()) {
                if (!a[2].equals(t.get("id"))) continue;
                bl.add(h(String.valueOf(t.get("title"))));
                for (Object ln : (List<?>) t.get("lines")) bl.add(p(String.valueOf(ln)));
            }
            bl.add(gap());
            bl.add(btns(view("講座の一覧へ戻る", "reception")));
            return panel("競馬協会 受付", bl);
        }
        bl.add(p("ようこそ、競馬協会へ。はじめての方は、まず講座をどうぞ。"));
        bl.add(h("講座・ヘルプ"));
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> t : BabelGuide.topics()) items.add(view(String.valueOf(t.get("title")), "reception:topic:" + t.get("id")));
        bl.add(Json.map("t", "btns", "items", new ArrayList<Object>(items), "column", true));
        bl.add(gap());
        bl.add(h("道具を受け取る"));
        bl.add(btns(btn("タブレット", "babel.give", "what", "tablet"), btn("観戦双眼鏡", "babel.give", "what", "binoculars"), btn("馬探屋の望遠鏡", "babel.give", "what", "telescope"), btn("馬探放牧ブロック", "babel.give", "what", "paddock")));
        bl.add(dim("なくしたときは、もう一度ここで受け取れます(持っているときは渡しません)。望遠鏡を使えるのは、馬探屋のジョブに就いている人だけです。"));
        bl.add(gap());
        bl.add(h("ジョブの窓口"));
        bl.add(p("獣医・調教師・騎手・馬鉄屋・馬探屋。就く・辞める・特訓は、ジョブ手帳で行います。"));
        bl.add(btns(view("ジョブ手帳を開く", "job")));
        bl.add(gap());
        bl.add(h("住人の手続き"));
        bl.add(btns(view("権利書・引っ越し・退去", "resident"), view("ゴミ置き場(荷物の受け取り)", "trash")));
        return panel("競馬協会 受付", bl);
    }

    private Map<String, Object> trashScreen(ServerPlayer pl) {
        Babel b = babel();
        String uuid = pl.getStringUUID();
        List<Object> bl = new ArrayList<>();
        bl.add(p("退去・引っ越しのときに出た荷物は、地下のゴミ置き場のチェストに入っています。あなたの荷物は、あなただけが開けられます。"));
        List<Babel.Bin> mine = b.binsOf(uuid);
        long ttl = TradeSettings.l("babel.trashDays") * 86_400_000L;
        if (mine.isEmpty()) bl.add(dim("いま、預かっている荷物はありません。"));
        for (Babel.Bin bin : mine) {
            bl.add(h(bin.room + "号室の荷物"));
            bl.add(kv("状態", bin.state.equals("ready") ? "取りに来れます" : "準備中(少し待ってください)"));
            bl.add(kv("個数", bin.items + " 個(チェスト " + bin.cells.size() + " 個)"));
            long left = Math.max(0, (bin.at + ttl - ks.now()) / 86_400_000L);
            bl.add(kv("処分まで", "あと約 " + left + " 日"));
            if (!bin.cells.isEmpty()) {
                int first = bin.cells.get(0);
                int row = first / BabelPlan.TRASH_COLS, col = first % BabelPlan.TRASH_COLS;
                bl.add(kv("場所", "地下の " + (char) ('A' + row) + " 列 " + (col + 1) + " 番から"));
            }
            List<Map<String, Object>> items = new ArrayList<>();
            if (!bin.cells.isEmpty()) items.add(btn("チェストの近くへ行く", "babel.go", "target", "trash:" + (bin.cells.get(0) + 1)));
            items.add(color(btn("取り終えた(片づける)", "babel.trash.drop", "id", bin.id), "red"));
            bl.add(Json.map("t", "btns", "items", new ArrayList<Object>(items), "column", true));
        }
        bl.add(gap());
        boolean below = plan.inTrashHall((int) Math.floor(pl.getX()), (int) Math.floor(pl.getY()), (int) Math.floor(pl.getZ()));
        List<Map<String, Object>> nav = new ArrayList<>();
        if (!below && !mine.isEmpty()) nav.add(btn("ゴミ置き場へ行く", "babel.go", "target", "trash:0"));
        nav.add(btn("1階へ戻る", "babel.go", "target", "floor:1"));
        bl.add(Json.map("t", "btns", "items", new ArrayList<Object>(nav)));
        bl.add(dim("「取り終えた」を押すと、チェストの中身は消えて、場所が空きます。中身が残っていても消えるので、取り忘れに注意してください。"));
        return panel("ゴミ置き場", bl);
    }

    private Map<String, Object> residentScreen(ServerPlayer pl, String[] a) {
        Babel b = babel();
        String uuid = pl.getStringUUID();
        Map<String, Object> st = b.status(uuid);
        boolean right = Json.b(st, "right", false);
        List<Object> bl = new ArrayList<>();
        String mode = a.length > 1 ? a[1] : "";
        long rightPrice = TradeSettings.l("babel.rightPrice");
        switch (mode) {
            case "confirm": {   // resident:confirm:right
                bl.add(h("バベル住人の権利書"));
                bl.add(p("4階から上(サポート・釣り堀・倉庫・マンション・王冠の庭)に入れる権利です。一度買えば、ずっと有効です。"));
                bl.add(kv("値段", Money.fmt(rightPrice)));
                bl.add(kv("所持金", Money.fmt(ks.economy().balance(uuid))));
                bl.add(gap());
                bl.add(btns(color(btn("買う", "babel.right", "arg", "resident"), "green"), view("やめる", "resident")));
                return panel("住人窓口", bl);
            }
            case "list": {   // resident:list:storage|mansion  → 階を選ぶ
                String type = a.length > 2 ? a[2] : "storage";
                boolean sto = type.equals("storage");
                bl.add(h(sto ? "貸し倉庫(6〜12階)" : "マンション(13〜20階)"));
                bl.add(p(sto ? "1階に16室。自分だけの倉庫です。" : "1階に10室。高い階ほど豪華です。"));
                long price = sto ? TradeSettings.l("babel.storagePrice") : 0;
                List<Map<String, Object>> items = new ArrayList<>();
                for (int n = sto ? BabelPlan.STORAGE_FIRST : BabelPlan.MANSION_FIRST; n <= (sto ? BabelPlan.STORAGE_LAST : BabelPlan.MANSION_LAST); n++) {
                    int vac = 0;
                    for (BabelPlan.Room r : BabelPlan.rooms(n)) { Babel.RoomDoc d = b.roomDoc(r.number); if (d.vacant() && !d.needsReset) vac++; }
                    String lab = n + "階" + (sto ? "" : "(" + BabelPlan.TIER_NAME[BabelPlan.tier(n)] + " " + Money.fmt(TradeSettings.l("babel.mansionPrice" + BabelPlan.tier(n))) + ")") + "  空き " + vac + "室";
                    Map<String, Object> bt = view(lab, "resident:floor:" + n);
                    if (vac == 0) off(bt, "空きなし");
                    items.add(bt);
                }
                if (sto) bl.add(kv("1室の値段", Money.fmt(price)));
                bl.add(Json.map("t", "btns", "items", new ArrayList<Object>(items), "column", true));
                bl.add(gap());
                bl.add(btns(view("戻る", "resident")));
                return panel("住人窓口", bl);
            }
            case "floor": {  // resident:floor:N → 空き部屋
                int n = a.length > 2 ? Integer.parseInt(a[2]) : 6;
                bl.add(h(n + "階 " + BabelPlan.floorName(n)));
                List<Map<String, Object>> items = new ArrayList<>();
                for (BabelPlan.Room r : BabelPlan.rooms(n)) {
                    Babel.RoomDoc d = b.roomDoc(r.number);
                    String lab = r.number + "号室(" + sideName(r.side) + ") " + Money.fmt(Babel.roomPrice(r));
                    Map<String, Object> bt = view(lab, "resident:room:" + r.number);
                    if (!d.vacant()) off(bt, "借りられています"); else if (d.needsReset) off(bt, "掃除中");
                    items.add(bt);
                }
                bl.add(Json.map("t", "btns", "items", new ArrayList<Object>(items), "column", true));
                bl.add(gap());
                bl.add(btns(view("階の一覧へ戻る", "resident:list:" + (BabelPlan.zone(n).equals("storage") ? "storage" : "mansion"))));
                return panel("住人窓口", bl);
            }
            case "room": {   // resident:room:NNN → 確認
                int num = a.length > 2 ? Integer.parseInt(a[2]) : 0;
                BabelPlan.Room r = BabelPlan.room(num);
                if (r == null) { bl.add(p("そんな部屋はありません")); bl.add(btns(view("戻る", "resident"))); return panel("住人窓口", bl); }
                bl.add(h(r.number + "号室"));
                bl.add(kv("種類", r.type.equals("storage") ? "貸し倉庫" : "マンション(" + BabelPlan.TIER_NAME[r.tier] + ")"));
                bl.add(kv("階・向き", r.floor + "階 " + sideName(r.side) + "側"));
                bl.add(kv("値段", Money.fmt(Babel.roomPrice(r))));
                bl.add(kv("所持金", Money.fmt(ks.economy().balance(uuid))));
                bl.add(p("手放すときは、払った額の" + (long) TradeSettings.get("babel.refundPct") + "%が戻ります。中は自由に模様替えできます(壁とドアは壊せません)。"));
                bl.add(gap());
                Map<String, Object> buy = color(btn("借りる(買う)", "babel.room.buy", "number", (long) num), "green");
                if (!right) off(buy, "先に権利書が必要です");
                bl.add(btns(buy, view("やめる", "resident")));
                return panel("住人窓口", bl);
            }
            case "release": {   // resident:release:NNN
                int num = a.length > 2 ? Integer.parseInt(a[2]) : 0;
                bl.add(h(num + "号室を手放しますか?"));
                bl.add(p("払った額の" + (long) TradeSettings.get("babel.refundPct") + "%が戻ります。部屋の中のもの(置いたブロックも、チェストの中身も)は、すべて地下の「ゴミ置き場」のチェストに入ります。エレベーターの行き先から取りに行けます(" + TradeSettings.l("babel.trashDays") + "日で処分されます)。"));
                bl.add(gap());
                bl.add(btns(color(btn("手放す", "babel.room.release", "number", (long) num), "red"), view("やめる", "resident")));
                return panel("住人窓口", bl);
            }
            case "move": {   // resident:move:NNN → 引っ越し先の階を選ぶ
                int num = a.length > 2 ? Integer.parseInt(a[2]) : 0;
                BabelPlan.Room from = BabelPlan.room(num);
                if (from == null || !b.owns(uuid, num)) { bl.add(p("あなたの部屋ではありません")); bl.add(btns(view("戻る", "resident"))); return panel("住人窓口", bl); }
                bl.add(h(num + "号室から引っ越す"));
                bl.add(p("同じ種類の空き部屋へ移れます。いまの部屋の中のものは、すべて新しい部屋の真ん中のチェストに入り、いまの部屋は初期の状態に戻ります。新しい部屋の値段から、いまの部屋の返金(" + (long) TradeSettings.get("babel.refundPct") + "%)を引いた差額を払います。"));
                boolean sto = from.type.equals("storage");
                List<Map<String, Object>> items = new ArrayList<>();
                for (int n = sto ? BabelPlan.STORAGE_FIRST : BabelPlan.MANSION_FIRST; n <= (sto ? BabelPlan.STORAGE_LAST : BabelPlan.MANSION_LAST); n++) {
                    int vac = 0;
                    for (BabelPlan.Room r : BabelPlan.rooms(n)) { Babel.RoomDoc d = b.roomDoc(r.number); if (d.vacant() && !d.needsReset) vac++; }
                    Map<String, Object> bt = view(n + "階" + (sto ? "" : "(" + BabelPlan.TIER_NAME[BabelPlan.tier(n)] + ")") + "  空き " + vac + "室", "resident:movefloor:" + num + ":" + n);
                    if (vac == 0) off(bt, "空きなし");
                    items.add(bt);
                }
                bl.add(Json.map("t", "btns", "items", new ArrayList<Object>(items), "column", true));
                bl.add(gap());
                bl.add(btns(view("戻る", "resident")));
                return panel("住人窓口", bl);
            }
            case "movefloor": {   // resident:movefloor:FROM:N → 空き部屋
                int num = a.length > 2 ? Integer.parseInt(a[2]) : 0, n = a.length > 3 ? Integer.parseInt(a[3]) : 6;
                bl.add(h(num + "号室 → " + n + "階"));
                List<Map<String, Object>> items = new ArrayList<>();
                for (BabelPlan.Room r : BabelPlan.rooms(n)) {
                    Babel.RoomDoc d = b.roomDoc(r.number);
                    Map<String, Object> bt = view(r.number + "号室(" + sideName(r.side) + ") " + Money.fmt(Babel.roomPrice(r)), "resident:moveto:" + num + ":" + r.number);
                    if (!d.vacant()) off(bt, "借りられています"); else if (d.needsReset) off(bt, "掃除中");
                    items.add(bt);
                }
                bl.add(Json.map("t", "btns", "items", new ArrayList<Object>(items), "column", true));
                bl.add(gap());
                bl.add(btns(view("階の一覧へ戻る", "resident:move:" + num)));
                return panel("住人窓口", bl);
            }
            case "moveto": {   // resident:moveto:FROM:TO → 確認
                int from = a.length > 2 ? Integer.parseInt(a[2]) : 0, to = a.length > 3 ? Integer.parseInt(a[3]) : 0;
                BabelPlan.Room rf = BabelPlan.room(from), rt = BabelPlan.room(to);
                if (rf == null || rt == null) { bl.add(p("そんな部屋はありません")); bl.add(btns(view("戻る", "resident"))); return panel("住人窓口", bl); }
                Babel.RoomDoc df = b.roomDoc(from);
                long back = Math.round(df.paid * TradeSettings.get("babel.refundPct") / 100.0), net = Babel.roomPrice(rt) - back;
                bl.add(h(from + "号室 → " + to + "号室 に引っ越しますか?"));
                bl.add(kv("新しい部屋の値段", Money.fmt(Babel.roomPrice(rt))));
                bl.add(kv("いまの部屋の返金", Money.fmt(back)));
                bl.add(kv(net >= 0 ? "差額(払う)" : "差額(戻る)", Money.fmt(Math.abs(net))));
                bl.add(kv("所持金", Money.fmt(ks.economy().balance(uuid))));
                bl.add(p("いまの部屋のものは、すべて " + to + "号室の真ん中のチェストに入ります(置いたブロックはアイテムになります)。いまの部屋は、初期の状態に戻ります。"));
                bl.add(gap());
                Map<String, Object> go = color(btn("引っ越す", "babel.room.move", "from", (long) from, "to", (long) to), "green");
                if (net > 0 && ks.economy().balance(uuid) < net) off(go, "お金が足りません");
                bl.add(btns(go, view("やめる", "resident:move:" + from)));
                return panel("住人窓口", bl);
            }
            default:
        }
        bl.add(p("バベルの塔の住人になる手続きをします。"));
        bl.addAll(statusBlocks(uuid));
        bl.add(gap());
        if (!right) {
            bl.add(btns(color(btn("住人の権利書を買う(" + Money.fmt(rightPrice) + ")", "babel.view", "arg", "resident:confirm:right"), "green")));
        } else {
            bl.add(h("部屋を借りる"));
            bl.add(kv("貸し倉庫の空き", Json.l(st, "storageVacant", 0) + "室"));
            bl.add(kv("マンションの空き", Json.l(st, "mansionVacant", 0) + "室"));
            bl.add(btns(view("貸し倉庫を見る", "resident:list:storage"), view("マンションを見る", "resident:list:mansion")));
            List<?> mine = (List<?>) st.get("rooms");
            if (mine != null && !mine.isEmpty()) {
                bl.add(h("あなたの部屋"));
                List<Map<String, Object>> items = new ArrayList<>();
                for (Object o : mine) {
                    Map<?, ?> r = (Map<?, ?>) o;
                    long num = ((Number) r.get("number")).longValue();
                    items.add(btn(num + "号室 から引っ越す", "babel.view", "arg", "resident:move:" + num));
                    items.add(btn(num + "号室 を手放す(退去)", "babel.view", "arg", "resident:release:" + num));
                }
                bl.add(Json.map("t", "btns", "items", new ArrayList<Object>(items), "column", true));
            }
        }
        bl.add(dim("入れる階は「権利書」で決まり、部屋に入れるのは持ち主だけです。マンションは階が上がるほど豪華で高くなります。"));
        return panel("住人窓口", bl);
    }

    private static String sideName(char s) { return s == 'N' ? "北" : s == 'E' ? "東" : s == 'S' ? "南" : "西"; }

    private Map<String, Object> cashierScreen(ServerPlayer pl, int floor) {
        Babel b = babel();
        String uuid = pl.getStringUUID();
        long price = TradeSettings.l("casino.chipPrice");
        double sellPct = TradeSettings.get("casino.sellPct");
        long chips = b.chips(uuid);
        List<Object> bl = new ArrayList<>();
        bl.add(p("チップは、カジノの中だけで使うコインです。お金と替えます。"));
        bl.addAll(statusBlocks(uuid));
        bl.add(kv("所持金", Money.fmt(ks.economy().balance(uuid))));
        bl.add(kv("チップ1枚", "買う " + Money.fmt(price) + " / 売る " + Money.fmt(Math.round(price * sellPct / 100.0))));
        bl.add(h("チップを買う"));
        List<Map<String, Object>> buys = new ArrayList<>();
        for (long n : new long[]{100, 500, 1000, 5000, 20000}) buys.add(btn(n + "枚(" + Money.fmt(Money.mul(n, price)) + ")", "babel.chips.buy", "n", n, "arg", "cashier:" + floor));
        bl.add(Json.map("t", "btns", "items", new ArrayList<Object>(buys)));
        bl.add(h("チップをお金に替える"));
        List<Map<String, Object>> sells = new ArrayList<>();
        for (long n : new long[]{100, 500, 1000, 5000}) sells.add(chips >= n ? btn(n + "枚", "babel.chips.sell", "n", n, "arg", "cashier:" + floor) : off(btn(n + "枚", "babel.chips.sell", "n", n), "チップが足りません"));
        sells.add(chips > 0 ? btn("ぜんぶ(" + chips + "枚)", "babel.chips.sell", "n", chips, "arg", "cashier:" + floor) : off(btn("ぜんぶ", "babel.chips.sell", "n", 1L), "チップがありません"));
        bl.add(Json.map("t", "btns", "items", new ArrayList<Object>(sells)));
        if (BabelPlan.zone(floor).equals("casino")) {
            bl.add(h("ハイランクパスポート"));
            long cost = TradeSettings.l("casino.passportChips");
            bl.add(p("チップ " + cost + "枚で、3階のハイランクカジノに入れるパスポートが手に入ります(一度きり・ずっと有効)。"));
            if (Json.b(b.status(uuid), "passport", false)) bl.add(p("§aもう持っています"));
            else bl.add(btns(chips >= cost ? btn("パスポートを手に入れる(" + cost + "枚)", "babel.passport", "arg", "cashier:" + floor) : off(btn("パスポートを手に入れる(" + cost + "枚)", "babel.passport"), "チップが足りません(あと" + (cost - chips) + "枚)")));
        }
        bl.add(dim("賭けごとは、遊びの範囲で。やりすぎにはご注意ください。"));
        return panel(BabelPlan.zone(floor).equals("vip") ? "VIPチップ交換所" : "チップ交換所", bl);
    }

    private Map<String, Object> prizeScreen(ServerPlayer pl, int floor) {
        Babel b = babel();
        String uuid = pl.getStringUUID();
        long chips = b.chips(uuid);
        List<Object> bl = new ArrayList<>();
        bl.add(p("チップを景品と交換します。"));
        bl.add(kv("チップ", chips + "枚"));
        for (Babel.Prize pr : b.prizes()) {
            bl.add(Json.map("t", "kv", "k", pr.name + (pr.count > 1 ? " ×" + pr.count : ""), "v", pr.chips + "枚"));
            List<Map<String, Object>> items = new ArrayList<>();
            for (int q : new int[]{1, 5, 10}) {
                long cost = pr.chips * q;
                Map<String, Object> bt = btn("×" + q + "(" + cost + "枚)", "babel.prize", "id", pr.id, "qty", (long) q, "arg", "prize:" + floor);
                if (chips < cost) off(bt, "チップが足りません");
                items.add(bt);
            }
            bl.add(Json.map("t", "btns", "items", new ArrayList<Object>(items)));
        }
        return panel(BabelPlan.zone(floor).equals("vip") ? "VIP景品交換所" : "景品交換所", bl);
    }

    // ================================================================== 画面の操作

    /** @return {msg, ok, next("!close"なら閉じる), nextArg} */
    public Map<String, Object> action(ServerPlayer pl, String action, Map<String, Object> a) {
        Babel b = babel();
        if (b == null || plan == null) return res("バベルの塔は、まだ建っていません", false, "babel", "lift");
        String uuid = pl.getStringUUID(), name = pl.getGameProfile().name();
        long now = ks.now();
        String arg = Json.str(a, "arg", "lift");
        switch (action) {
            case "babel.view": return res("", true, "babel", arg);
            case "babel.svc": return serviceAction(pl, a);
            case "babel.rs": return ks.concierge().orderAction(pl, a);
            case "babel.go": {
                String[] r = teleport(pl, Json.str(a, "target", ""));
                return res(r[0], r[1].equals("1"), r[1].equals("1") ? "!close" : "babel", "lift");
            }
            case "babel.give": {
                String what = Json.str(a, "what", "");
                Item it = what.equals("tablet") ? com.keiba.mc.item.ModItems.TABLET.get() : what.equals("binoculars") ? com.keiba.mc.item.ModItems.BINOCULARS.get() : what.equals("telescope") ? com.keiba.mc.item.ModItems.TELESCOPE.get() : what.equals("paddock") ? com.keiba.mc.block.ModBlocks.SCOUT_PADDOCK_ITEM.get() : null;
                if (what.equals("paddock") && !ks.data().jobs.is(uuid, com.keiba.core.Jobs.Job.SCOUT)) return res("馬探放牧ブロックは、馬探屋のジョブに就いている人に渡します", false, "babel", "reception");
                if (what.equals("paddock") && ks.data().paddock.isActive(uuid)) return res("放牧ブロックは、ひとり1つまでです(もう置いています)。先にそれを壊してください", false, "babel", "reception");
                if (it == null) return res("そのものは渡せません", false, "babel", "reception");
                Inventory inv = pl.getInventory();
                for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).is(it)) return res("もう持っています", false, "babel", "reception");
                if (!inv.add(new ItemStack(it))) return res("持ち物がいっぱいです。空けてからもう一度どうぞ", false, "babel", "reception");
                pl.containerMenu.broadcastChanges();
                snd(lvl(pl), pl.getX(), pl.getY(), pl.getZ(), "entity.item.pickup", 0.8f, 1f);
                return res(what.equals("tablet") ? "タブレットを渡しました。右クリックで開きます" : what.equals("telescope") ? "望遠鏡を渡しました。野生の馬に向けて右クリックでのぞけます(馬探屋だけが使えます)" : what.equals("paddock") ? "馬探放牧ブロックを渡しました。好きな場所に置くと、捕まえた馬がそこへ集まります(ひとり1つ)" : "観戦双眼鏡を渡しました。右クリックで観戦できます", true, "babel", "reception");
            }
            case "babel.right": {
                Babel.Res r = b.buyRight(uuid, name, now);
                if (r.ok) { snd(lvl(pl), pl.getX(), pl.getY(), pl.getZ(), "ui.toast.challenge_complete", 0.8f, 1f); announceRight(pl); }
                return res(r.msg, r.ok, "babel", "resident");
            }
            case "babel.room.buy": {
                int num = Json.i(a, "number", 0);
                Babel.Res r = b.buyRoom(uuid, name, num, now);
                if (r.ok) snd(lvl(pl), pl.getX(), pl.getY(), pl.getZ(), "block.note_block.bell", 1f, 1.2f);
                return res(r.msg, r.ok, "babel", "resident");
            }
            case "babel.room.release": {
                Babel.Res r = b.release(uuid, name, Json.i(a, "number", 0), now);
                return res(r.msg, r.ok, "babel", "resident");
            }
            case "babel.room.move": {
                Babel.Res r = b.move(uuid, name, Json.i(a, "from", 0), Json.i(a, "to", 0), now);
                if (r.ok) snd(lvl(pl), pl.getX(), pl.getY(), pl.getZ(), "block.note_block.bell", 1f, 1.5f);
                return res(r.msg, r.ok, "babel", "resident");
            }
            case "babel.trash.drop": {
                Babel.Bin bin = b.bin(Json.str(a, "id", ""));
                if (bin == null || !bin.owner.equals(uuid) && !isAdmin(pl)) return res("その荷物はありません", false, "babel", "trash");
                clearBin(bin);
                return res("荷物を片づけました", true, "babel", "trash");
            }
            case "babel.chips.buy": {
                Babel.Res r = b.buyChips(uuid, name, Json.l(a, "n", 0), now);
                if (r.ok) snd(lvl(pl), pl.getX(), pl.getY(), pl.getZ(), "block.amethyst_block.chime", 1f, 1.3f);
                return res(r.msg, r.ok, "babel", arg);
            }
            case "babel.chips.sell": {
                Babel.Res r = b.sellChips(uuid, name, Json.l(a, "n", 0), now);
                if (r.ok) snd(lvl(pl), pl.getX(), pl.getY(), pl.getZ(), "entity.experience_orb.pickup", 1f, 1f);
                return res(r.msg, r.ok, "babel", arg);
            }
            case "babel.passport": {
                Babel.Res r = b.buyPassport(uuid, name, now);
                if (r.ok) { snd(lvl(pl), pl.getX(), pl.getY(), pl.getZ(), "ui.toast.challenge_complete", 1f, 1f); lvl(pl).sendParticles(ParticleTypes.TOTEM_OF_UNDYING, pl.getX(), pl.getY() + 1, pl.getZ(), 30, 0.5, 0.8, 0.5, 0.3); }
                return res(r.msg, r.ok, "babel", arg);
            }
            case "babel.prize": {
                String id = Json.str(a, "id", "");
                int qty = Json.i(a, "qty", 1);
                Babel.Res r = b.buyPrize(uuid, name, id, qty, now);
                if (!r.ok) return res(r.msg, false, "babel", arg);
                String item = String.valueOf(r.data.get("item"));
                int count = ((Number) r.data.get("count")).intValue();
                if (!deliver(pl, item, count)) {   // 渡せなかった(アイテム名が違う): チップを戻す
                    for (Babel.Prize pr : b.prizes()) if (pr.id.equals(id)) b.adminChips(uuid, pr.chips * qty);
                    return res("この景品は、いま渡せません。チップは戻しました", false, "babel", arg);
                }
                snd(lvl(pl), pl.getX(), pl.getY(), pl.getZ(), "entity.item.pickup", 0.9f, 1f);
                return res(r.msg, true, "babel", arg);
            }
            default: return res("その操作はできません", false, "babel", arg);
        }
    }

    private static Map<String, Object> res(String msg, boolean ok, String next, String nextArg) { return Json.map("msg", msg, "ok", ok, "next", next, "nextArg", nextArg); }

    private void announceRight(ServerPlayer pl) {
        for (ServerPlayer o : lvl(pl).players()) if (plan != null && o != pl && inTower(lvl(o), (int) o.getX(), (int) o.getY(), (int) o.getZ()))
            say(o, "§6[バベルの塔] §f" + pl.getGameProfile().name() + " さんが、バベルの住人になりました");
    }

    /** アイテムを持ち物へ。入らない分は足元へ。アイテム名が不明なら false。 */
    private boolean deliver(ServerPlayer pl, String id, int count) {
        Identifier rl = Identifier.tryParse(id);
        Optional<Item> o = rl == null ? Optional.empty() : BuiltInRegistries.ITEM.getOptional(rl);
        if (o.isEmpty() || o.get() == Items.AIR) return false;
        Item it = o.get();
        int max = Math.max(1, new ItemStack(it).getMaxStackSize());
        int left = count;
        while (left > 0) {
            int n = Math.min(max, left);
            ItemStack st = new ItemStack(it, n);
            if (!pl.getInventory().add(st) && !st.isEmpty()) pl.drop(st, false, net.minecraft.util.Prediction.SERVER_ONLY);
            left -= n;
        }
        pl.containerMenu.broadcastChanges();
        return true;
    }

    // ================================================================== カジノ

    private boolean vipOf(int floor) { return BabelPlan.zone(floor).equals("vip"); }

    /** arg = slot:<階>:<台> / bj:<階>:<台> / rl:<階>:<台> */
    public Map<String, Object> casinoScreen(ServerPlayer pl, String arg) {
        Babel b = babel();
        Map<String, Object> vm = new LinkedHashMap<>();
        String[] a = arg.split(":");
        if (b == null || plan == null || a.length < 2) { vm.put("error", "カジノは、まだ使えません"); return vm; }
        String game = a[0];
        int floor = Integer.parseInt(a[1]);
        boolean vip = vipOf(floor);
        String uuid = pl.getStringUUID();
        vm.put("game", game); vm.put("floor", (long) floor); vm.put("table", a.length > 2 ? a[2] : "1"); vm.put("vip", vip); vm.put("arg", arg);
        vm.put("chips", b.chips(uuid));
        vm.put("min", Babel.limitMin(game, vip)); vm.put("max", Babel.limitMax(game, vip));
        vm.put("enabled", Babel.enabled());
        vm.put("title", (vip ? "VIP " : "") + (game.equals("slot") ? "スロット" : game.equals("bj") ? "ブラックジャック" : "ルーレット"));
        if (vip && !b.hasPassport(uuid) && !isAdmin(pl)) vm.put("error", "ハイランクパスポートが必要です");
        if (game.equals("bj")) vm.put("bj", b.bjView(uuid));
        if (game.equals("slot")) {
            if (vip) { vm.put("symbols", SmartSlot.symList()); vm.put("strips", SmartSlot.stripList()); vm.put("smart", true); }
            else { vm.put("symbols", Slot.symList()); vm.put("strips", Slot.stripList()); }
            String key = floor + ":" + (a.length > 2 ? a[2] : "1");
            String busy = b.slotClaim(key, uuid, pl.getGameProfile().name(), ks.now(), rng);
            if (busy != null) { vm.put("error", busy); vm.put("errorHint", "ほかの台か、空くまでお待ちください"); }
            else { Slot.Machine m = b.slotMachine(key); vm.put("min", Babel.slotMin(m, vip)); vm.put("max", Babel.slotMax(m, vip)); vm.put("info", m.publicInfo()); vm.put("last", Arrays.asList((long) m.last[0], (long) m.last[1], (long) m.last[2])); vm.put("slotKey", key); }
        }
        vm.put("seq", System.currentTimeMillis());
        return vm;
    }

    private boolean seated(ServerPlayer pl, int floor) {
        int f = plan.floorOfY((int) Math.floor(pl.getY()));
        return inTower(lvl(pl), (int) Math.floor(pl.getX()), (int) Math.floor(pl.getY()), (int) Math.floor(pl.getZ())) && f == floor;
    }

    public Map<String, Object> casinoAction(ServerPlayer pl, String action, Map<String, Object> a) {
        Babel b = babel();
        String arg = Json.str(a, "arg", "");
        Map<String, Object> vm = casinoScreen(pl, arg);
        if (vm.containsKey("error")) return vm;
        String[] t = arg.split(":");
        int floor = Integer.parseInt(t[1]);
        boolean vip = vipOf(floor);
        String uuid = pl.getStringUUID(), name = pl.getGameProfile().name();
        long now = ks.now();
        if (action.equals("casino.leave")) {
            b.bjFinish(uuid, now, rng);
            if (t[0].equals("slot")) { long pay = b.slotRelease(floor + ":" + (t.length > 2 ? t[2] : "1"), uuid, now, rng); if (pay > 0) say(pl, "§6[カジノ] §fボーナスの残りを自動で消化して、§e" + pay + "枚§fを受け取りました。"); return Json.map("closed", true); }
            return casinoScreen(pl, arg);
        }
        if (!seated(pl, floor)) { vm.put("msg", "この台から離れています"); vm.put("ok", false); return vm; }
        Babel.Res r;
        long chipsBefore = b.chips(uuid);
        switch (action) {
            case "casino.slot": {
                r = b.slot(uuid, name, vip, floor + ":" + (t.length > 2 ? t[2] : "1"), Json.l(a, "bet", 0), now, rng);
                if (r.ok) { vm.put("slot", r.data); vm.put("info", r.data.get("info")); fxSlot(pl, r.data); announceSlot(pl, r.data); }
                break;
            }
            case "casino.bj.deal": {
                r = b.bjDeal(uuid, name, vip, Json.l(a, "bet", 0), now, rng);
                if (r.ok) fxBj(pl, r.data, true);
                break;
            }
            case "casino.bj.hit": case "casino.bj.stand": case "casino.bj.double": {
                String act = action.substring("casino.bj.".length());
                r = b.bjAct(uuid, name, act, now, rng);
                if (r.ok) fxBj(pl, r.data, false);
                break;
            }
            case "casino.rl.spin": {
                List<Casino.RlBet> bets = new ArrayList<>();
                for (Object o : Json.list(a, "bets")) {
                    Map<String, Object> m = Json.obj0(o);
                    bets.add(new Casino.RlBet(Json.str(m, "type", ""), Json.i(m, "n", 0), Json.l(m, "amount", 0)));
                }
                r = b.roulette(uuid, name, vip, bets, now, rng);
                if (r.ok) { vm.put("rl", r.data); fxRoulette(pl, r.data); announceBig(pl, "ルーレット", r.data); }
                break;
            }
            default: vm.put("msg", "その操作はできません"); vm.put("ok", false); return vm;
        }
        vm.put("ok", r.ok);
        vm.put("msg", r.msg);
        vm.put("chipsBefore", chipsBefore);
        vm.put("chips", b.chips(uuid));
        if (action.startsWith("casino.bj.")) vm.put("bj", b.bjView(uuid));
        if (r.ok && action.startsWith("casino.bj.")) vm.put("bjResult", r.data);
        vm.put("action", action);
        vm.put("seq", System.currentTimeMillis());
        return vm;
    }

    // ---- 演出(音・パーティクル・お知らせ)

    private void later(ServerPlayer pl, long delayMs, String sound, float vol, float pitch, String particle, int count) {
        fx.add(new Fx(System.currentTimeMillis() + delayMs, pl.getUUID(), sound, vol, pitch, particle, count));
    }

    private static net.minecraft.core.particles.ParticleOptions burstParticle(int kind) {
        switch (kind) {
            case 1: return ParticleTypes.FIREWORK;
            case 2: return ParticleTypes.END_ROD;
            case 3: return ParticleTypes.FLAME;
            case 4: return ParticleTypes.SOUL_FIRE_FLAME;
            case 5: return ParticleTypes.TOTEM_OF_UNDYING;
            case 6: return ParticleTypes.ELECTRIC_SPARK;
            default: return ParticleTypes.GLOW;
        }
    }

    /** 花火を開く: 球状に粒を飛ばす(count=0 の粒は、向きと速さで飛ぶ)。内側にもう1枚、小さな球を重ねる。 */
    private void runBursts() {
        if (bursts.isEmpty()) return;
        ServerLevel lv = levelOf(tower.dim);
        long t = System.currentTimeMillis();
        for (java.util.Iterator<Burst> it = bursts.iterator(); it.hasNext(); ) {
            Burst b = it.next();
            if (b.at > t) continue;
            it.remove();
            if (lv == null) continue;
            if (b.sound != null) snd(lv, b.x, b.y, b.z, b.sound, b.vol, b.pitch);
            if (b.kind == 0) {
                lv.sendParticles(ParticleTypes.FIREWORK, b.x, b.y, b.z, 6, 0.08, 0.3, 0.08, 0.02);
                lv.sendParticles(ParticleTypes.FLAME, b.x, b.y, b.z, 3, 0.05, 0.2, 0.05, 0.01);
                continue;
            }
            for (int layer = 0; layer < 2; layer++) {
                int n = layer == 0 ? 70 : 36;
                double sp = b.size * (layer == 0 ? 1.0 : 0.55);
                net.minecraft.core.particles.ParticleOptions po = burstParticle(layer == 0 ? b.kind : (b.kind % 6) + 1);
                for (int i = 0; i < n; i++) {
                    double yy = 1.0 - 2.0 * (i + 0.5) / n, rr = Math.sqrt(Math.max(0, 1 - yy * yy)), th = i * 2.399963;
                    lv.sendParticles(po, b.x, b.y, b.z, 0, Math.cos(th) * rr, yy, Math.sin(th) * rr, sp);
                }
            }
            lv.sendParticles(ParticleTypes.FIREWORK, b.x, b.y, b.z, 20, 0.4, 0.4, 0.4, 0.08);
        }
        if (bursts.size() > 400) bursts.clear();
    }

    /**
     * 塔の外の空に、本格的な花火を上げる(階の窓・バルコニーから見える)。n発。grand なら最後に大輪を重ねる。
     * 打ち上げの火花→少しあとに開く、を1発ずつずらして並べる。
     */
    private void skyFireworks(double cx, double cy, double cz, int floor, int n, boolean grand) {
        int H = BabelPlan.half(floor);
        double ox = tower.x + 0.5, oz = tower.z + 0.5, base = Math.atan2(cz - oz, cx - ox);
        long t0 = System.currentTimeMillis();
        String[] blast = {"entity.firework_rocket.large_blast", "entity.firework_rocket.blast", "entity.firework_rocket.twinkle"};
        for (int i = 0; i < n; i++) {
            double ang = frng.nextDouble() < 0.75 ? base + (frng.nextDouble() - 0.5) * 1.6 : frng.nextDouble() * Math.PI * 2;
            double rad = H + 12 + frng.nextDouble() * 16;
            double bx = ox + Math.cos(ang) * rad, bz = oz + Math.sin(ang) * rad, by = cy + 12 + frng.nextDouble() * 14;
            long at = t0 + 600L * i + frng.nextInt(300);
            for (int k = 0; k < 5; k++) bursts.add(new Burst(at + 90L * k, bx, by - 14 + k * 2.6, bz, 0, 0, k == 0 ? "entity.firework_rocket.launch" : null, 3.0f, 1.0f));
            int kind = 1 + frng.nextInt(6);
            double size = 0.45 + frng.nextDouble() * 0.35 + (grand ? 0.15 : 0);
            bursts.add(new Burst(at + 520, bx, by, bz, kind, size, blast[frng.nextInt(3)], 4.0f, 0.9f + frng.nextFloat() * 0.3f));
            if (frng.nextInt(3) == 0) bursts.add(new Burst(at + 780, bx + 3, by + 2, bz - 3, 1 + frng.nextInt(6), size * 0.7, "entity.firework_rocket.twinkle", 3.0f, 1.2f));
        }
        if (grand) {   // フィナーレ: 一斉に大輪
            long end = t0 + 600L * n + 1200;
            for (int j = 0; j < 7; j++) {
                double ang = base + (j - 3) * 0.35, rad = H + 14 + (j % 2) * 8;
                bursts.add(new Burst(end + 120L * j, ox + Math.cos(ang) * rad, cy + 16 + (j % 3) * 5, oz + Math.sin(ang) * rad, 1 + j % 6, 0.9, j % 2 == 0 ? "entity.firework_rocket.large_blast" : "entity.firework_rocket.blast_far", 4.0f, 0.8f + 0.05f * j));
            }
        }
    }

    private void runFx(long now) {
        runBursts();
        if (fx.isEmpty()) return;
        long t = System.currentTimeMillis();
        for (java.util.Iterator<Fx> it = fx.iterator(); it.hasNext(); ) {
            Fx f = it.next();
            if (f.at > t) continue;
            it.remove();
            ServerPlayer sp = ks.server().getPlayerList().getPlayer(f.who);
            if (sp == null) continue;
            ServerLevel lv = lvl(sp);
            if (f.sound != null) snd(lv, sp.getX(), sp.getY(), sp.getZ(), f.sound, f.vol, f.pitch);
            if (f.particle != null) {
                net.minecraft.core.particles.ParticleOptions po = f.particle.equals("totem") ? ParticleTypes.TOTEM_OF_UNDYING : f.particle.equals("note") ? ParticleTypes.NOTE
                        : f.particle.equals("firework") ? ParticleTypes.FIREWORK : f.particle.equals("sparkle") ? ParticleTypes.END_ROD
                        : f.particle.equals("flame") ? ParticleTypes.FLAME : f.particle.equals("snow") ? ParticleTypes.SNOWFLAKE : f.particle.equals("glow") ? ParticleTypes.GLOW : ParticleTypes.HAPPY_VILLAGER;
                lv.sendParticles(po, sp.getX(), sp.getY() + 1.6, sp.getZ(), f.count, 0.6, 0.5, 0.6, f.particle.equals("totem") ? 0.4 : 0.05);
            }
        }
        if (fx.size() > 500) fx.clear();
    }

    private void fxSlot(ServerPlayer pl, Map<String, Object> d) {
        long payout = Json.l(d, "payout", 0), bet = Math.max(1, Json.l(d, "bet", 1));
        String role = Json.str(d, "role", "NONE"), yoku = Json.str(d, "yokoku", "");
        int lv = Json.i(d, "yokokuLv", 0);
        boolean free = Json.b(d, "free", false), bonusRole = role.equals("BIG") || role.equals("REG") || role.equals("RUSH");
        // レバー → リールが回って順に止まる(回転の音 → 停止のコツン)
        later(pl, 0, "block.lever.click", 0.8f, 1f, null, 0);
        for (int i = 0; i < 9; i++) later(pl, 120 + i * 130L, "block.note_block.hat", 0.35f, 0.9f + i * 0.04f, null, 0);
        // 予告: 強いほど派手(音と光の粒)
        if (!yoku.isEmpty()) {
            later(pl, 300, lv >= 3 ? "entity.lightning_bolt.thunder" : lv == 2 ? "block.beacon.activate" : "block.note_block.chime", lv >= 3 ? 0.5f : 0.8f, 1f, lv >= 2 ? "glow" : "sparkle", 6 + 6 * lv);
            if (lv >= 3) later(pl, 700, "entity.warden.heartbeat", 0.9f, 1.0f, "flame", 10);
        }
        later(pl, 1300, "block.note_block.hat", 0.8f, 1.2f, null, 0);
        later(pl, 1800, "block.note_block.hat", 0.8f, 1.4f, null, 0);
        later(pl, 2400, "block.note_block.bell", 0.9f, 1.5f, null, 0);
        if (Json.b(d, "chance", false)) later(pl, 2500, "block.note_block.chime", 1f, 1.6f, "sparkle", 10);
        if (bonusRole) {
            // ボーナス成立: 駆け上がる音階と、花火・トーテム・炎の柱
            for (int i = 0; i < 12; i++) later(pl, 2700 + i * 130L, "block.note_block.chime", 0.9f, 0.6f + i * 0.1f, i % 2 == 0 ? "firework" : "sparkle", 10);
            for (int i = 0; i < 6; i++) later(pl, 2800 + i * 250L, "entity.experience_orb.pickup", 0.9f, 0.8f + i * 0.1f, "flame", 8);
            later(pl, 2900, "ui.toast.challenge_complete", 1f, 1f, "totem", 40);
            later(pl, 3400, "entity.firework_rocket.blast", 1f, 1f, "firework", 24);
            later(pl, 3900, "entity.firework_rocket.twinkle", 1f, 1f, "firework", 24);
        } else if (payout <= 0) {
            later(pl, 2600, "block.note_block.bass", 0.5f, 0.8f, null, 0);
        } else if (free) {
            later(pl, 2600, "entity.experience_orb.pickup", 0.7f, 1.0f + 0.3f * Math.min(1.0f, payout / (bet * 6f)), "happy", 4);
        } else {
            // 小役: チップが戻る小さな音だけ(大当たり扱いにしない)
            later(pl, 2600, "entity.experience_orb.pickup", 0.7f, 1.0f, "happy", 3);
        }
        // ボーナス中のイベント(バトル・ラッシュ・終了)
        long base = 3200;
        for (Object o : Json.list(d, "events")) {
            Map<String, Object> e = Json.obj0(o);
            String t = Json.str(e, "t", "");
            if (t.equals("battle")) {
                for (int i = 0; i < 6; i++) later(pl, base + i * 220L, "block.anvil.land", 0.5f, 0.6f + i * 0.12f, "flame", 6);
                if (Json.b(e, "win", false)) { later(pl, base + 1500, "ui.toast.challenge_complete", 1f, 1f, "totem", 40); later(pl, base + 1800, "entity.firework_rocket.blast", 1f, 1f, "firework", 24); }
                else later(pl, base + 1500, "block.note_block.bass", 0.8f, 0.6f, null, 0);
            } else if (t.equals("rushSet")) {
                if (Json.b(e, "cont", false)) { for (int i = 0; i < 4; i++) later(pl, base + i * 150L, "block.note_block.chime", 0.9f, 1.0f + i * 0.2f, "firework", 12); }
            } else if (t.equals("czStart")) {
                for (int i = 0; i < 5; i++) later(pl, base + i * 120L, "block.note_block.pling", 0.8f, 0.8f + i * 0.15f, "sparkle", 8);
            } else if (t.equals("czEnd") && !Json.b(e, "win", false)) {
                later(pl, base, "block.note_block.bass", 0.8f, 0.7f, null, 0);
            } else if (t.equals("add")) {
                long n = Json.l(e, "n", 0);
                for (int i = 0; i < (n >= 30 ? 6 : n >= 10 ? 4 : 2); i++) later(pl, base + i * 110L, "block.note_block.chime", 0.9f, 1.0f + i * 0.12f, "glow", 8);
            } else if (t.equals("overdrive")) {
                for (int i = 0; i < 5; i++) later(pl, base + i * 130L, "block.beacon.power_select", 0.7f, 0.8f + i * 0.1f, "flame", 8);
            } else if (t.equals("atJudge")) {
                for (int i = 0; i < 6; i++) later(pl, base + i * 200L, "block.anvil.land", 0.5f, 0.6f + i * 0.12f, "flame", 6);
                if (Json.b(e, "win", false)) { later(pl, base + 1400, "ui.toast.challenge_complete", 1f, 1f, "totem", 40); later(pl, base + 1700, "entity.firework_rocket.blast", 1f, 1f, "firework", 24); }
                else later(pl, base + 1400, "block.note_block.bass", 0.8f, 0.6f, null, 0);
            } else if (t.equals("zeroStart") || t.equals("jackpot") || t.equals("blackout")) {
                for (int i = 0; i < 10; i++) later(pl, base + i * 110L, "block.note_block.bell", 0.9f, 0.6f + i * 0.14f, i % 2 == 0 ? "firework" : "totem", 14);
                later(pl, base + 1200, "entity.ender_dragon.growl", 0.6f, 1.2f, "sparkle", 30);
            } else if (t.equals("zeroSet")) {
                if (Json.b(e, "cont", false)) { for (int i = 0; i < 4; i++) later(pl, base + i * 120L, "block.note_block.chime", 0.9f, 1.2f + i * 0.2f, "firework", 12); }
            } else if (t.equals("bonusEnd")) {
                long total = Json.l(e, "total", 0);
                later(pl, base, "entity.player.levelup", 1f, 1f, "happy", 12);
                if (total >= TradeSettings.l("casino.bigWinChips")) for (int i = 0; i < 3; i++) later(pl, base + 300 + i * 500L, "entity.firework_rocket.blast", 1f, 1f, "firework", 24);
            }
        }
    }

    /** スロット: ボーナスを打ち切ったときの合計か、通常時の大きな払い出しだけを、同じ階の人に知らせる。 */
    private void announceSlot(ServerPlayer pl, Map<String, Object> d) {
        long end = Json.l(d, "endTotal", 0), payout = Json.l(d, "payout", 0), bet = Json.l(d, "bet", 0), big = TradeSettings.l("casino.bigWinChips");
        if (end >= big) announceBigText(pl, "スロットのボーナス", end);
        else if (!Json.b(d, "free", false) && payout >= big && payout > bet) announceBigText(pl, "スロット", payout);
    }

    private void fxBj(ServerPlayer pl, Map<String, Object> d, boolean deal) {
        if (deal) {
            for (int i = 0; i < 4; i++) later(pl, i * 280L, "item.book.page_turn", 0.7f, 1.2f, null, 0);
        } else {
            later(pl, 0, "item.book.page_turn", 0.7f, 1.2f, null, 0);
        }
        if (!Json.b(d, "active", true)) {
            String oc = Json.str(d, "outcome", "");
            long delay = deal ? 1300 : 700;
            switch (oc) {
                case "BLACKJACK": later(pl, delay, "ui.toast.challenge_complete", 1f, 1f, "totem", 25); break;
                case "WIN": case "DEALER_BUST":
                    for (int i = 0; i < 3; i++) later(pl, delay + i * 180L, "entity.experience_orb.pickup", 0.9f, 1.0f + i * 0.2f, i == 0 ? "happy" : null, 6);
                    break;
                case "PUSH": later(pl, delay, "block.note_block.chime", 0.8f, 1.0f, null, 0); break;
                default: later(pl, delay, "block.note_block.bass", 0.9f, 0.6f, null, 0);
            }
            long payout = Json.l(d, "payout", 0), bet = Json.l(d, "bet", 1);
            if (payout >= TradeSettings.l("casino.bigWinChips") && payout > bet) announceBigText(pl, "ブラックジャック", payout);
        }
    }

    private void fxRoulette(ServerPlayer pl, Map<String, Object> d) {
        for (int i = 0; i < 20; i++) later(pl, i * 190L, "block.note_block.hat", 0.5f, 0.8f + i * 0.04f, null, 0);
        later(pl, 4000, "block.note_block.bell", 1f, 1.0f, null, 0);
        long payout = Json.l(d, "payout", 0), total = Json.l(d, "totalBet", 1);
        if (payout <= 0) { later(pl, 4300, "block.note_block.bass", 0.8f, 0.7f, null, 0); return; }
        later(pl, 4300, "entity.experience_orb.pickup", 1f, 1.2f, "happy", 8);
        if (payout >= total * 10) { later(pl, 4400, "ui.toast.challenge_complete", 1f, 1f, "totem", 30); }
    }

    private void announceBig(ServerPlayer pl, String game, Map<String, Object> d) {
        long payout = Json.l(d, "payout", 0), bet = Json.l(d, "bet", Json.l(d, "totalBet", 0));
        if (payout >= TradeSettings.l("casino.bigWinChips") && payout > bet) announceBigText(pl, game, payout);
    }

    private void announceBigText(ServerPlayer pl, String game, long payout) {
        if (plan == null) return;
        int f = plan.floorOfY((int) Math.floor(pl.getY()));
        String msg = "§6[カジノ] §e" + pl.getGameProfile().name() + " §fさんが" + game + "で §6" + payout + "枚 §fの大当たり!";
        for (ServerPlayer o : lvl(pl).players())
            if (inTower(lvl(o), (int) Math.floor(o.getX()), (int) Math.floor(o.getY()), (int) Math.floor(o.getZ())) && plan.floorOfY((int) Math.floor(o.getY())) == f) say(o, msg);
    }

    private void snd(net.minecraft.world.level.Level lv, double x, double y, double z, String id, float vol, float pitch) {
        try {
            SoundEvent ev = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.parse("minecraft:" + id));
            if (ev != null && lv instanceof ServerLevel sl) sl.playSound(null, x, y, z, ev, SoundSource.PLAYERS, vol, pitch);
        } catch (RuntimeException ignored) { }
    }

    // ================================================================== /keiba babel status

    public List<String> statusLines() {
        List<String> l = new ArrayList<>();
        Babel b = babel();
        if (b == null) { l.add("バベルの塔: 取引機能が無効です"); return l; }
        Babel.Tower t = b.tower();
        l.add("バベルの塔: " + (t.placed ? t.dim + " " + t.x + "," + t.y + "," + t.z + (t.built ? "(建築済み)" : t.buildRequested ? "(建築待ち/工事中 " + t.stage + "/" + BabelPlan.stageCount() + ")" : "(場所のみ)") : "未設置"));
        l.add("空き: 貸し倉庫 " + b.vacantCount("storage") + "室 / マンション " + b.vacantCount("mansion") + "室(" + (b.allRoomDocs().size()) + "室が使用中)");
        return l;
    }
}
