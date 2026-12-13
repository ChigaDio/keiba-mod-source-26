package com.keiba.mc.world;

import com.keiba.core.Babel;
import com.keiba.core.BabelPlan;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.entity.RaceHorseEntity;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;

import java.util.*;

/**
 * 競馬協会(バベルの塔)の建築。BabelPlan が「どこに何を置くか」を段階(土台→1階→…→21階→屋上)ごとに出力するので、
 * それを1tickに約8msだけ、少しずつ置く(数分かかる)。すでに同じブロックなら置かない(建て直しが速い・再開しても重複しない)。
 * 部屋の手放し・初期化(Babel#needReset)も、同じ仕組みで部屋の中だけを作り直す。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。ブロック名・プロパティ名は 26.4 の想定。
 */
public final class BabelBuilder {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private static final int FLAGS = Block.UPDATE_CLIENTS;
    private static final long BUDGET_NS = 8_000_000L;

    private final KeibaServer ks;
    private Job job;
    private RoomJob roomJob;
    private final Map<String, BlockState> cache = new HashMap<>();
    private final Set<String> unknown = new HashSet<>();

    public BabelBuilder(KeibaServer ks) { this.ks = ks; }

    public boolean busy() { return job != null || roomJob != null; }

    /** 建築の進み(0〜1)。建てていないときは -1。 */
    public double progress() { return job == null ? -1 : job.progress(); }

    private ServerLevel levelOf(String dim) {
        try { return ks.server().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim))); } catch (RuntimeException e) { return null; }
    }

    // ---- 建築中と、終わって2分のあいだ、塔の範囲に落ちているアイテム(壊れたブロックのドロップ)と落下ブロックを消す
    private long purgeUntil;
    private int purgeTick;
    private ServerLevel purgeLv;
    private BabelPlan purgePlan;

    private void purgeTick() {
        if (purgeLv == null || purgePlan == null) return;
        if (System.currentTimeMillis() > purgeUntil) { purgeLv = null; purgePlan = null; return; }
        if (++purgeTick % 10 != 0) return;
        int[] b = purgePlan.box();
        AABB box = new AABB(b[0], b[2], b[4], b[1] + 1, b[3] + 1, b[5] + 1);
        try {
            for (net.minecraft.world.entity.item.ItemEntity e : purgeLv.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box)) e.discard();
            for (net.minecraft.world.entity.item.FallingBlockEntity e : purgeLv.getEntitiesOfClass(net.minecraft.world.entity.item.FallingBlockEntity.class, box)) e.discard();
        } catch (RuntimeException ex) { /* 次のtickでまた試す */ }
    }

    /** 毎tick。 */
    public void tick() {
        if (ks.trade() == null) return;
        if (job != null) { purgeLv = job.lv; purgePlan = job.plan; purgeUntil = System.currentTimeMillis() + 120_000L; }
        purgeTick();
        Babel babel = ks.trade().babel;
        try {
            if (job == null && roomJob == null) {
                if (babel.pendingBuild()) {
                    Babel.Tower t = babel.tower();
                    ServerLevel lv = levelOf(t.dim);
                    if (lv == null || !t.placed) { babel.markBuilt(false); return; }
                    job = new Job(t, lv);
                } else if (babel.tower().built) {
                    List<Integer> need = babel.needReset();
                    if (!need.isEmpty()) {
                        Babel.Tower t = babel.tower();
                        ServerLevel lv = levelOf(t.dim);
                        BabelPlan.Room r = BabelPlan.room(need.get(0));
                        if (lv == null || r == null) { babel.markReset(need.get(0)); return; }
                        roomJob = new RoomJob(t, lv, r);
                    }
                }
            }
            if (job != null && job.step(System.nanoTime() + BUDGET_NS)) job = null;
            else if (roomJob != null && roomJob.step(System.nanoTime() + BUDGET_NS)) roomJob = null;
        } catch (Throwable e) {
            LOG.error("[keiba] バベルの塔の工事でエラー", e);
            try { if (job != null) babel.markBuilt(false); if (roomJob != null) babel.markReset(roomJob.room.number); } catch (Throwable ignored) { }
            job = null; roomJob = null;
        }
    }

    // ---- ブロック名 → BlockState
    private BlockState parse(String key) {
        BlockState c = cache.get(key);
        if (c != null) return c;
        String name = key, props = "";
        int i = key.indexOf('[');
        if (i >= 0) { name = key.substring(0, i); props = key.substring(i + 1, key.length() - 1); }
        Block b = null;
        try { b = BuiltInRegistries.BLOCK.getValue(Identifier.parse(name)); } catch (RuntimeException e) { /* 下で扱う */ }
        if (b == null || b == Blocks.AIR && !name.equals("minecraft:air")) {
            if (unknown.add(name)) LOG.warn("[keiba] バベルの塔: 知らないブロック名です(石レンガにします): " + name);
            b = Blocks.STONE_BRICKS;
        }
        BlockState st = b.defaultBlockState();
        if (!props.isEmpty()) {
            for (String kv : props.split(",")) {
                int e = kv.indexOf('=');
                if (e < 0) continue;
                Property<?> p = b.getStateDefinition().getProperty(kv.substring(0, e));
                if (p != null) st = with(st, p, kv.substring(e + 1));
            }
        }
        cache.put(key, st);
        return st;
    }

    private static <T extends Comparable<T>> BlockState with(BlockState st, Property<T> p, String v) {
        Optional<T> o = p.getValue(v);
        return o.isPresent() ? st.setValue(p, o.get()) : st;
    }

    private static boolean connectable(String key) { return key.contains("_wall") || key.contains("glass_pane") || key.contains("fence") || key.contains("iron_bars"); }

    /** 範囲の指示(fill)。 */
    private static final class Op {
        final int x0, y0, z0, x1, y1, z1; final BlockState st; final boolean fix;
        int cx, cy, cz; boolean started;
        Op(int x0, int y0, int z0, int x1, int y1, int z1, BlockState st, boolean fix) { this.x0 = x0; this.y0 = y0; this.z0 = z0; this.x1 = x1; this.y1 = y1; this.z1 = z1; this.st = st; this.fix = fix; cx = x0; cy = y0; cz = z0; }
    }

    private final class Collect implements BabelPlan.Sink {
        final List<Op> ops = new ArrayList<>();
        public void fill(int x0, int y0, int z0, int x1, int y1, int z1, String block) { ops.add(new Op(x0, y0, z0, x1, y1, z1, parse(block), connectable(block))); }
        public void set(int x, int y, int z, String block) { fill(x, y, z, x, y, z, block); }
        public void point(int x, int y, int z, String kind) { }
        public void npc(BabelPlan.Npc n) { }
    }

    /** ops を時間予算のあいだだけ進める。終われば true。 */
    private boolean run(ServerLevel lv, List<Op> ops, int[] cur, List<BlockPos> fix, long deadline) {
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int counter = 0;
        while (cur[0] < ops.size()) {
            Op o = ops.get(cur[0]);
            while (o.cx <= o.x1) {
                while (o.cz <= o.z1) {
                    while (o.cy <= o.y1) {
                        mp.set(o.cx, o.cy, o.cz);
                        if (lv.getBlockState(mp) != o.st) lv.setBlock(mp, o.st, FLAGS);
                        if (o.fix) fix.add(mp.immutable());
                        o.cy++;
                        if ((++counter & 255) == 0 && System.nanoTime() > deadline) return false;
                    }
                    o.cy = o.y0; o.cz++;
                }
                o.cz = o.z0; o.cx++;
            }
            cur[0]++;
        }
        return true;
    }

    private void fixShapes(ServerLevel lv, List<BlockPos> fix) {
        for (BlockPos p : fix) {
            BlockState s = lv.getBlockState(p);
            BlockState n = Block.updateFromNeighbourShapes(s, lv, p);
            if (n != s) lv.setBlock(p, n, FLAGS);
        }
        fix.clear();
    }

    private final class Job {
        final Babel.Tower t; final ServerLevel lv; final BabelPlan plan;
        int phase = 0, stage = 0, chunkIdx = 0;
        final List<int[]> chunks = new ArrayList<>();
        Collect col; final int[] cur = {0}; final List<BlockPos> fix = new ArrayList<>();

        Job(Babel.Tower t, ServerLevel lv) { this.t = t; this.lv = lv; this.plan = t.plan(); }

        /** 塔の範囲にいる馬・厩務員・騎手・観客を、範囲の外(西側)へ移す。建てたあとで地中に埋まらないように。 */
        void relocateEntities() {
            int[] b = plan.box();
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(b[0], b[2], b[4], b[1] + 1, b[3] + 1, b[5] + 1);
            int moved = 0;
            for (net.minecraft.world.entity.Entity e : lv.getEntities((net.minecraft.world.entity.Entity) null, box, x -> true)) {
                boolean mine = e instanceof com.keiba.mc.entity.RaceHorseEntity;
                if (e instanceof com.keiba.mc.entity.KeibaNpcEntity n) {
                    com.keiba.mc.entity.KeibaNpcEntity.Role r = n.getRole();
                    mine = r == com.keiba.mc.entity.KeibaNpcEntity.Role.GROOM || r == com.keiba.mc.entity.KeibaNpcEntity.Role.JOCKEY
                            || r == com.keiba.mc.entity.KeibaNpcEntity.Role.SPECTATOR || r == com.keiba.mc.entity.KeibaNpcEntity.Role.STABLEHAND
                            || r == com.keiba.mc.entity.KeibaNpcEntity.Role.TRAINER;
                }
                if (!mine) continue;
                if (e.isPassenger()) e.stopRiding();
                double nx = b[0] - 4 - (moved % 5) * 2, nz = e.getZ();
                lv.getChunk((int) Math.floor(nx) >> 4, (int) Math.floor(nz) >> 4);
                int gy = lv.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(nx), (int) Math.floor(nz));
                e.teleportTo(nx, gy, nz);
                moved++;
            }
            if (moved > 0) LOG.info("[keiba] バベルの塔の建設範囲にいた馬・係員 {} 体を、範囲の外へ移しました", moved);
        }

        double progress() { return Math.min(1.0, (stage + (col == null || col.ops.isEmpty() ? 0 : cur[0] / (double) col.ops.size())) / BabelPlan.stageCount()); }

        boolean step(long deadline) {
            if (phase == 0) {                       // 範囲のチャンクを読み込む
                if (chunks.isEmpty()) {
                    int[] b = plan.box();
                    for (int cx = b[0] >> 4; cx <= b[1] >> 4; cx++) for (int cz = b[4] >> 4; cz <= b[5] >> 4; cz++) chunks.add(new int[]{cx, cz});
                }
                while (chunkIdx < chunks.size() && System.nanoTime() < deadline) { int[] c = chunks.get(chunkIdx++); lv.getChunk(c[0], c[1]); }
                if (chunkIdx >= chunks.size()) { relocateEntities(); phase = 1; }
                return false;
            }
            if (stage >= BabelPlan.stageCount()) { finish(); return true; }
            if (col == null) { col = new Collect(); plan.buildStage(stage, col); cur[0] = 0; }
            if (!run(lv, col.ops, cur, fix, deadline)) return false;
            fixShapes(lv, fix);
            col = null; stage++;
            ks.trade().babel.setStage(stage);
            return false;
        }

        void finish() {
            ks.trade().babel.markBuilt(true);
            Protection.invalidate();
            if (ks.babel() != null) ks.babel().invalidate();
            LOG.info("[keiba] バベルの塔が完成しました");
        }
    }

    private final class RoomJob {
        final Babel.Tower t; final ServerLevel lv; final BabelPlan.Room room; Collect col; final int[] cur = {0}; final List<BlockPos> fix = new ArrayList<>();
        RoomJob(Babel.Tower t, ServerLevel lv, BabelPlan.Room r) { this.t = t; this.lv = lv; this.room = r; }

        /** 初期化の前に、部屋の荷物を集めて、引っ越し先の部屋の真ん中か、地下のゴミ置き場のチェストへ入れる。 */
        private void harvest(BabelPlan plan) {
            Babel babel = ks.trade().babel;
            String hv = babel.harvestOf(room.number);
            if (hv.isEmpty()) return;
            Map<Long, BlockState> expected = new HashMap<>();
            int S = plan.slabY(room.floor);
            for (Op o : col.ops) {
                int ax0 = Math.max(o.x0, plan.ox + room.x0), ax1 = Math.min(o.x1, plan.ox + room.x1), az0 = Math.max(o.z0, plan.oz + room.z0), az1 = Math.min(o.z1, plan.oz + room.z1);
                int ay0 = Math.max(o.y0, S + 1), ay1 = Math.min(o.y1, S + BabelPlan.FH - 1);
                for (int x = ax0; x <= ax1; x++) for (int y = ay0; y <= ay1; y++) for (int z = az0; z <= az1; z++) expected.put(BlockPos.asLong(x, y, z), o.st);
            }
            BabelHarvest.Haul haul = BabelHarvest.collect(lv, plan, room, expected);
            List<net.minecraft.world.item.ItemStack> items = haul.all();
            String owner = ""; String msg;
            if (hv.startsWith("move:")) {
                BabelPlan.Room to = BabelPlan.room(Integer.parseInt(hv.substring(5)));
                if (to == null) return;
                Babel.RoomDoc dt = babel.roomDoc(to.number);
                owner = dt.owner;
                if (items.isEmpty()) { msg = "引っ越しが終わりました(荷物はありませんでした)"; }
                else {
                    List<BlockPos> spots = BabelHarvest.spotsNearCenter(lv, plan, to, BabelHarvest.chestsNeeded(items.size()));
                    List<net.minecraft.world.item.ItemStack> left = BabelHarvest.fill(lv, spots, items);
                    int S2 = plan.slabY(to.floor);
                    BabelHarvest.dropAt(lv, plan.ox + (to.x0 + to.x1) / 2 + 0.5, S2 + 1, plan.oz + (to.z0 + to.z1) / 2 + 0.5, left);
                    msg = "引っ越しが終わりました。" + to.number + "号室の真ん中のチェストに荷物 " + haul.items + " 個が入っています";
                }
            } else if (hv.startsWith("trash:")) {
                String binId = hv.substring(6);
                Babel.Bin bin = babel.bin(binId);
                if (bin == null) return;
                owner = bin.owner;
                if (items.isEmpty()) { babel.dropBin(binId); msg = room.number + "号室の片づけが終わりました(荷物はありませんでした)"; }
                else {
                    List<Integer> cells = babel.allocCells(binId, BabelHarvest.chestsNeeded(items.size()));
                    List<BlockPos> spots = new ArrayList<>();
                    for (int idx : cells) { int[] pp = plan.trashPos(idx); spots.add(new BlockPos(pp[0], pp[1], pp[2])); }
                    List<net.minecraft.world.item.ItemStack> left = BabelHarvest.fill(lv, spots, items);
                    int[] ar = plan.trashArrival();
                    BabelHarvest.dropAt(lv, ar[0] + 0.5, ar[1], ar[2] + 0.5, left);
                    babel.binReady(binId, haul.items);
                    msg = room.number + "号室の荷物 " + haul.items + " 個を、地下のゴミ置き場の " + cells.size() + " 個のチェストに入れました(エレベーターの「ゴミ置き場」から取りに行けます)";
                }
            } else return;
            LOG.info("[keiba] バベル荷物集め {} 号室 {} → {} 個", room.number, hv, haul.items);
            try {
                net.minecraft.server.level.ServerPlayer sp = owner.isEmpty() ? null : ks.server().getPlayerList().getPlayer(UUID.fromString(owner));
                if (sp != null) sp.sendSystemMessage(net.minecraft.network.chat.Component.literal("§6[バベルの塔] §f" + msg));
            } catch (RuntimeException ignored) { }
        }

        boolean step(long deadline) {
            BabelPlan plan = t.plan();
            if (col == null) {
                col = new Collect(); plan.resetRoom(room, col); cur[0] = 0;
                try { harvest(plan); } catch (Throwable ex) { LOG.error("[keiba] バベルの荷物集めに失敗: " + room.number + "号室", ex); }
                int S = plan.slabY(room.floor);
                AABB box = new AABB(plan.ox + room.x0, S + 1, plan.oz + room.z0, plan.ox + room.x1 + 1, S + BabelPlan.FH, plan.oz + room.z1 + 1);
                for (Entity e : lv.getEntitiesOfClass(Entity.class, box, x -> !(x instanceof Player) && !(x instanceof KeibaNpcEntity) && !(x instanceof RaceHorseEntity))) e.discard();
            }
            if (!run(lv, col.ops, cur, fix, deadline)) return false;
            fixShapes(lv, fix);
            // ドアは閉じた状態に戻す
            ks.trade().babel.markReset(room.number);
            return true;
        }
    }
}
