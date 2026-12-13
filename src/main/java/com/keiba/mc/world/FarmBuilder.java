package com.keiba.mc.world;

import com.keiba.core.CpuOwner;
import com.keiba.core.FarmPlan;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.*;

/**
 * 生産牧場の建築。柵で囲んだ敷地に、母屋(オークの家)・厩舎・放牧地・小道・木を FarmPlan の座標どおりに置く。
 * 置き方は SaleHallBuilder と同じ: 空にする → 土台 → 地面・小道 → 母屋 → 厩舎 → 放牧地 → 形の補正(柵・ガラス板)。
 * ブロックは1tickに時間予算(約8ms)だけ置く。イベントを通さないので Protection には止められない。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。ブロック名・ブロック状態のプロパティ名は
 * 1.21.1 の想定。
 */
public final class FarmBuilder {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private static final int FLAGS = Block.UPDATE_CLIENTS;
    private static final long BUDGET_NS = 8_000_000L;
    private static final int HW = FarmPlan.HALF_WIDTH, D = FarmPlan.DEPTH;

    private final KeibaServer ks;
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private Job job;

    public FarmBuilder(KeibaServer ks) {
        this.ks = ks;
    }

    public boolean busy() {
        return job != null || !queue.isEmpty();
    }

    /** 建築を予約する。牧場の場所(dim/x/y/z/rot)は設定済みであること。エラーなら文章を返す。 */
    public synchronized String request(String farmId) {
        CpuOwner o = ks.trade().farms.get(farmId);
        if (o == null)
            return "その牧場はありません";
        if (!o.farm.placed)
            return "牧場の場所が決まっていません(/keiba farm place)";
        if (levelOf(o.farm.dim) == null)
            return "ディメンションが見つかりません: " + o.farm.dim;
        if (queue.contains(farmId) || (job != null && job.farmId.equals(farmId)))
            return "すでに工事中です";
        queue.add(farmId);
        return null;
    }

    /** 毎tick。Web・コマンドから出された建築の依頼(buildRequested)を拾って工事する。 */
    public void tick() {
        try {
            if (job == null) {
                String id;
                synchronized (this) {
                    if (queue.isEmpty() && ks.trade() != null)
                        for (CpuOwner o : ks.trade().farms.pendingBuilds())
                            if (!queue.contains(o.id))
                                queue.add(o.id);
                    id = queue.poll();
                }
                if (id == null)
                    return;
                CpuOwner o = ks.trade().farms.get(id);
                ServerLevel lv = o == null ? null : levelOf(o.farm.dim);
                if (o == null || lv == null || !o.farm.placed) {
                    if (o != null)
                        ks.trade().farms.markBuilt(id, false);
                    return;
                }
                job = new Job(o, lv);
            }
            if (job.step(System.nanoTime() + BUDGET_NS))
                job = null;
        } catch (Throwable t) {
            LOG.error("[keiba] 生産牧場の工事でエラー", t);
            if (job != null) {
                try {
                    ks.trade().farms.markBuilt(job.farmId, false);
                } catch (Throwable ignored) {
                }
            }
            job = null;
        }
    }

    private ServerLevel levelOf(String dim) {
        try {
            return ks.server().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static final class Op {
        final BlockPos pos;
        final BlockState st;
        final boolean soft;

        Op(BlockPos p, BlockState s, boolean soft) {
            pos = p;
            st = s;
            this.soft = soft;
        }
    }

    private final class Job {
        final String farmId;
        final ServerLevel lv;
        final int ox, oy, oz, rot;
        int phase = 0, idx = 0, chunkIdx = 0;
        final List<int[]> chunks = new ArrayList<>();
        final List<Op> ops = new ArrayList<>();
        final List<BlockPos> fix = new ArrayList<>();
        final Map<Long, Integer> last = new HashMap<>();

        Job(CpuOwner o, ServerLevel lv) {
            this.farmId = o.id;
            this.lv = lv;
            this.ox = o.farm.x;
            this.oy = o.farm.y;
            this.oz = o.farm.z;
            this.rot = o.farm.rot;
        }

        boolean step(long deadline) {
            switch (phase) {
                case 0: {
                    if (chunks.isEmpty()) {
                        int[] b = FarmPlan.bounds(ox, oz, rot, 2);
                        for (int cx = b[0] >> 4; cx <= b[2] >> 4; cx++)
                            for (int cz = b[1] >> 4; cz <= b[3] >> 4; cz++)
                                chunks.add(new int[] { cx, cz });
                    }
                    while (chunkIdx < chunks.size() && System.nanoTime() < deadline) {
                        int[] c = chunks.get(chunkIdx++);
                        lv.getChunk(c[0], c[1]);
                    }
                    if (chunkIdx >= chunks.size())
                        phase = 1;
                    return false;
                }
                case 1:
                    generate();
                    phase = 2;
                    return false;
                case 2: {
                    while (idx < ops.size()) {
                        if ((idx & 255) == 0 && System.nanoTime() > deadline)
                            return false;
                        Op o = ops.get(idx++);
                        if (last.get(o.pos.asLong()) != idx - 1)
                            continue;
                        if (o.soft) {
                            BlockState cur = lv.getBlockState(o.pos);
                            if (!(cur.isAir() || cur.canBeReplaced() || !cur.getFluidState().isEmpty()))
                                continue;
                        }
                        lv.setBlock(o.pos, o.st, FLAGS);
                    }
                    phase = 3;
                    idx = 0;
                    return false;
                }
                case 3: {
                    while (idx < fix.size()) {
                        if ((idx & 63) == 0 && System.nanoTime() > deadline)
                            return false;
                        BlockPos p = fix.get(idx++);
                        BlockState s = lv.getBlockState(p);
                        BlockState n = Block.updateFromNeighbourShapes(s, lv, p);
                        if (n != s)
                            lv.setBlock(p, n, FLAGS);
                    }
                    phase = 4;
                    return false;
                }
                default:
                    finish();
                    return true;
            }
        }

        private void finish() {
            ks.trade().farms.markBuilt(farmId, true);
            Protection.invalidate();
            if (ks.farmStage() != null)
                ks.farmStage().onBuilt(farmId);
            LOG.info("[keiba] 生産牧場「" + farmId + "」が完成しました");
        }

        // ---------------------------------------------------------------- 部品

        private BlockPos at(int u, int w, int h) {
            int[] p = FarmPlan.world(ox, oy, oz, rot, u, w, h);
            return new BlockPos(p[0], p[1], p[2]);
        }

        private void put(int u, int w, int h, BlockState s, boolean soft) {
            BlockPos p = at(u, w, h);
            last.put(p.asLong(), ops.size());
            ops.add(new Op(p, s, soft));
        }

        private void put(int u, int w, int h, Block b) {
            put(u, w, h, b.defaultBlockState(), false);
        }

        private void box(int u0, int u1, int w0, int w1, int h0, int h1, Block b) {
            BlockState s = b.defaultBlockState();
            for (int h = h0; h <= h1; h++)
                for (int w = w0; w <= w1; w++)
                    for (int u = u0; u <= u1; u++)
                        put(u, w, h, s, false);
        }

        private void fence(int u, int w, int h) {
            put(u, w, h, Blocks.OAK_FENCE);
            fix.add(at(u, w, h));
        }

        private void pane(int u, int w, int h) {
            put(u, w, h, Blocks.GLASS_PANE);
            fix.add(at(u, w, h));
        }

        private Direction dir(int localDir) {
            int[] f = com.keiba.core.SaleHallPlan.forward(rot), r = com.keiba.core.SaleHallPlan.right(rot);
            int dx, dz;
            switch (Math.floorMod(localDir, 4)) {
                case 0:
                    dx = f[0];
                    dz = f[1];
                    break;
                case 1:
                    dx = r[0];
                    dz = r[1];
                    break;
                case 2:
                    dx = -f[0];
                    dz = -f[1];
                    break;
                default:
                    dx = -r[0];
                    dz = -r[1];
            }
            // Direction#getNearest は 1.21.2 で改名されたので、水平の大きい方の軸で決める
            if (dx == 0 && dz == 0)
                return Direction.NORTH;
            return Math.abs(dx) >= Math.abs(dz) ? (dx > 0 ? Direction.EAST : Direction.WEST)
                    : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
        }

        private BlockState stairs(Block b, int ascendLocalDir) {
            return b.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, dir(ascendLocalDir))
                    .setValue(BlockStateProperties.HALF, Half.BOTTOM);
        }

        private BlockState slab(Block b, boolean top) {
            return b.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, top ? SlabType.TOP : SlabType.BOTTOM);
        }

        private BlockState log(Block b) {
            return b.defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.Y);
        }

        private BlockState leaves() {
            return Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        }

        /**
         * 切妻屋根。棟は w 方向。u0..u1 が壁の外側の幅、hBase は壁の上(屋根の最初の段の高さ)、w0..w1 は壁の奥行き(軒を1ブロック出す)。
         */
        private void gable(int u0, int u1, int w0, int w1, int hBase, Block stair, Block plank) {
            int lu = u0 - 1, ru = u1 + 1;
            for (int k = 0; lu + k <= ru - k; k++) {
                int l = lu + k, r = ru - k, h = hBase + k;
                for (int w = w0 - 1; w <= w1 + 1; w++) {
                    if (l == r) {
                        put(l, w, h, slab(stair == Blocks.SPRUCE_STAIRS ? Blocks.SPRUCE_SLAB : Blocks.OAK_SLAB, false),
                                false);
                        continue;
                    }
                    put(l, w, h, stairs(stair, 1), false);
                    put(r, w, h, stairs(stair, 3), false);
                }
            }
            for (int u = u0; u <= u1; u++) { // 妻側(前後の壁の三角)
                int top = Math.min(u - lu, ru - u);
                for (int h = hBase; h < hBase + top; h++) {
                    put(u, w0, h, plank.defaultBlockState(), false);
                    put(u, w1, h, plank.defaultBlockState(), false);
                }
            }
        }

        private void tree(int u, int w) {
            for (int h = 0; h <= 4; h++)
                put(u, w, h, log(Blocks.OAK_LOG), false);
            for (int du = -2; du <= 2; du++)
                for (int dw = -2; dw <= 2; dw++)
                    for (int h = 3; h <= 6; h++) {
                        if (Math.abs(du) == 2 && Math.abs(dw) == 2)
                            continue;
                        if (h == 6 && (Math.abs(du) > 1 || Math.abs(dw) > 1))
                            continue;
                        if (du == 0 && dw == 0 && h <= 4)
                            continue;
                        put(u + du, w + dw, h, leaves(), true);
                    }
        }

        private void generate() {
            final int top = 16;
            // ---- 1. 空にする
            box(-HW - 1, HW + 1, -4, D, 0, top, Blocks.AIR);
            // ---- 2. 土台と地面
            BlockState dirt = Blocks.DIRT.defaultBlockState();
            for (int w = -4; w <= D; w++)
                for (int u = -HW - 1; u <= HW + 1; u++)
                    for (int h = -6; h <= -2; h++)
                        put(u, w, h, dirt, true);
            // 下が空洞(崖・洞窟・水中・溶岩)なら、最初の固い地面にぶつかるまで土で埋める
            for (int w = -4; w <= D; w++)
                for (int u = -HW - 1; u <= HW + 1; u++)
                    for (int h = -7; h >= -200; h--) {
                        BlockPos p = at(u, w, h);
                        if (p.getY() <= lv.getMinY())
                            break;
                        BlockState cur = lv.getBlockState(p);
                        if (!cur.isAir() && cur.getFluidState().isEmpty() && !cur.canBeReplaced())
                            break;
                        put(u, w, h, dirt, true);
                    }
            box(-HW - 1, HW + 1, -4, D, -1, -1, Blocks.GRASS_BLOCK);
            // 小道: 門 → 玄関、玄関前 → 厩舎・放牧地
            for (int w = -4; w <= HOUSE_W0(); w++)
                for (int u = -1; u <= 1; u++)
                    put(u, w, -1, Blocks.DIRT_PATH);
            for (int u = -10; u <= 11; u++)
                for (int w = 18; w <= 19; w++)
                    put(u, w, -1, Blocks.DIRT_PATH);
            for (int w = HOUSE_W0(); w <= 19; w++)
                put(0, w, -1, Blocks.DIRT_PATH);
            // ---- 3. 外柵(門は u=-2..2 を空ける)
            for (int u = -HW; u <= HW; u++) {
                if (Math.abs(u) > 2)
                    fence(u, 0, 0);
                fence(u, D - 1, 0);
            }
            for (int w = 0; w <= D - 1; w++) {
                fence(-HW, w, 0);
                fence(HW, w, 0);
            }
            for (int s = -1; s <= 1; s += 2) { // 門柱とランタン
                for (int h = 0; h <= 2; h++)
                    put(s * 3, 0, h, log(Blocks.OAK_LOG), false);
                put(s * 3, 0, 3, Blocks.LANTERN);
            }
            // ---- 4. 母屋
            house();
            // ---- 5. 厩舎
            barn();
            // ---- 6. 放牧地
            paddock();
            // ---- 7. 木と花壇
            tree(-15, 9);
            tree(15, 6);
            tree(-15, 40);
            tree(1, 38);
            for (int u : new int[] { -5, -3, 3, 5 }) {
                put(u, 3, 0, Blocks.POPPY);
                put(u, 4, 0, Blocks.DANDELION);
            }
        }

        private int HOUSE_W0() {
            return FarmPlan.HOUSE_W0;
        }

        private void house() {
            final int u0 = FarmPlan.HOUSE_U0, u1 = FarmPlan.HOUSE_U1, w0 = FarmPlan.HOUSE_W0, w1 = FarmPlan.HOUSE_W1,
                    wall = FarmPlan.HOUSE_WALL;
            box(u0, u1, w0, w1, -1, -1, Blocks.SPRUCE_PLANKS);
            for (int h = 0; h < wall; h++) {
                for (int w = w0; w <= w1; w++) {
                    put(u0, w, h, Blocks.OAK_PLANKS);
                    put(u1, w, h, Blocks.OAK_PLANKS);
                }
                for (int u = u0; u <= u1; u++) {
                    put(u, w0, h, Blocks.OAK_PLANKS);
                    put(u, w1, h, Blocks.OAK_PLANKS);
                }
            }
            for (int u : new int[] { u0, u1 })
                for (int w : new int[] { w0, w1 })
                    for (int h = 0; h < wall; h++)
                        put(u, w, h, log(Blocks.STRIPPED_OAK_LOG), false);
            // 玄関(幅1・高さ2の開口)と窓
            put(0, w0, 0, Blocks.AIR);
            put(0, w0, 1, Blocks.AIR);
            put(-1, w0, 3, Blocks.LANTERN);
            put(1, w0, 3, Blocks.LANTERN);
            for (int u : new int[] { -4, -3, 3, 4 })
                pane(u, w0, 1);
            for (int w : new int[] { 9, 10, 13 }) {
                pane(u0, w, 1);
                pane(u1, w, 1);
                pane(u0, w, 2);
                pane(u1, w, 2);
            }
            gable(u0, u1, w0, w1, wall, Blocks.SPRUCE_STAIRS, Blocks.OAK_PLANKS);
            // 内装: 絨毯・カウンター・本棚・ランタン
            box(-1, 1, w0 + 1, w1 - 1, 0, 0, Blocks.CARPET.red());
            for (int u = -5; u <= 5; u++)
                put(u, w0 + 4, 0, Blocks.SPRUCE_PLANKS); // カウンター(牧場主のうしろ)
            put(0, w0 + 4, 0, Blocks.AIR);
            for (int w = w0 + 1; w <= w1 - 1; w++) {
                put(u0 + 1, w, 0, Blocks.BOOKSHELF);
                put(u0 + 1, w, 1, Blocks.BOOKSHELF);
            }
            put(u1 - 1, w1 - 1, 0, Blocks.CRAFTING_TABLE);
            put(u1 - 1, w1 - 2, 0, Blocks.BARREL);
            put(-3, w0 + 2, wall - 1, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true),
                    false);
            put(3, w0 + 2, wall - 1, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true),
                    false);
            put(0, w1 - 2, wall - 1, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true),
                    false);
        }

        private void barn() {
            final int u0 = FarmPlan.BARN_U0, u1 = FarmPlan.BARN_U1, w0 = FarmPlan.BARN_W0, w1 = FarmPlan.BARN_W1,
                    wall = FarmPlan.BARN_WALL;
            box(u0, u1, w0, w1, -1, -1, Blocks.DIRT_PATH);
            for (int h = 0; h < wall; h++) {
                for (int w = w0; w <= w1; w++) {
                    put(u0, w, h, Blocks.SPRUCE_PLANKS);
                    put(u1, w, h, Blocks.SPRUCE_PLANKS);
                }
                for (int u = u0; u <= u1; u++) {
                    put(u, w0, h, Blocks.SPRUCE_PLANKS);
                    put(u, w1, h, Blocks.SPRUCE_PLANKS);
                }
            }
            for (int u : new int[] { u0, u1 })
                for (int w : new int[] { w0, w1 })
                    for (int h = 0; h < wall; h++)
                        put(u, w, h, log(Blocks.DARK_OAK_LOG), false);
            for (int w = w0 + 2; w < w1; w += 4)
                for (int h = 0; h < wall; h++) {
                    put(u0, w, h, log(Blocks.DARK_OAK_LOG), false);
                    put(u1, w, h, log(Blocks.DARK_OAK_LOG), false);
                }
            // 入口(手前の壁の中ほど、幅3・高さ3)。窓
            for (int u = -12; u <= -9; u++)
                for (int h = 0; h <= 2; h++)
                    put(u, w0, h, Blocks.AIR);
            for (int w = w0 + 3; w <= w1 - 2; w += 4) {
                pane(u0, w, 2);
                pane(u1, w, 2);
            }
            gable(u0, u1, w0, w1, wall, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_PLANKS);
            // 馬房: 仕切りの柵と干し草
            for (int row = 0; row < 2; row++) {
                int w = w0 + 3 + row * 6;
                for (int s = 0; s < 5; s++) {
                    int u = u0 + 1 + s * 2;
                    fence(u + 1, w - 1, 0);
                    fence(u + 1, w + 1, 0);
                    put(u, w + 2, 0, Blocks.HAY_BLOCK);
                }
            }
            put(u0 + 1, w1 - 1, 0, Blocks.BARREL);
            put(u0 + 2, w1 - 1, 0, Blocks.HAY_BLOCK);
            for (int w = w0 + 2; w <= w1 - 2; w += 6)
                put(u1 - 1, w, wall - 1,
                        Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true), false);
            put(-11, w0 - 1, 3, Blocks.LANTERN);
            put(-9, w0 - 1, 3, Blocks.LANTERN);
        }

        private void paddock() {
            final int u0 = FarmPlan.PAD_U0, u1 = FarmPlan.PAD_U1, w0 = FarmPlan.PAD_W0, w1 = FarmPlan.PAD_W1;
            for (int u = u0; u <= u1; u++) {
                if (u != 10 && u != 11)
                    fence(u, w0 - 1, 0);
            } // 手前の柵(出入り口 u=10..11)
            for (int w = w0 - 1; w <= w1; w++) {
                if (w < 26 || w > 27)
                    fence(u0 - 1, w, 0);
            } // 左の柵(厩舎のほうの出入り口)
              // 水飲み場
            for (int u = u1 - 2; u <= u1 - 1; u++)
                for (int w = w1 - 2; w <= w1 - 1; w++) {
                    put(u, w, -1, Blocks.WATER);
                }
            for (int u = u1 - 3; u <= u1; u++)
                for (int w = w1 - 3; w <= w1; w++)
                    if (u < u1 - 2 || u > u1 - 1 || w < w1 - 2 || w > w1 - 1)
                        put(u, w, -1, Blocks.STONE_BRICKS);
            put(u0 + 1, w1 - 1, 0, Blocks.HAY_BLOCK);
            put(u0 + 2, w1 - 1, 0, Blocks.HAY_BLOCK);
        }
    }
}
