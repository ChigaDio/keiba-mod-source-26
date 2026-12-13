package com.keiba.mc.world;

import com.keiba.core.Exchange;
import com.keiba.core.ExchangePlan;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.*;

/**
 * 換金所の建築。石レンガの小さな店: 入口の前に金・エメラルド・ダイヤのブロックの柱、中に受付カウンターと展示台。
 * 置き方は FarmBuilder と同じ(空にする → 土台 → 店 → 形の補正)で、1tickに時間予算(約8ms)だけ置く。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。ブロック名・プロパティ名は 1.21.1
 * の想定。
 */
public final class ExchangeBuilder {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private static final int FLAGS = Block.UPDATE_CLIENTS;
    private static final long BUDGET_NS = 8_000_000L;

    private final KeibaServer ks;
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private Job job;

    public ExchangeBuilder(KeibaServer ks) {
        this.ks = ks;
    }

    public boolean busy() {
        return job != null || !queue.isEmpty();
    }

    /** 毎tick。管理画面・コマンドから出された建築の依頼(buildRequested)を拾って工事する。 */
    public void tick() {
        try {
            if (job == null) {
                String id;
                synchronized (this) {
                    if (queue.isEmpty() && ks.trade() != null)
                        for (Exchange.Shop s : ks.trade().exchange.pendingBuilds())
                            if (!queue.contains(s.id))
                                queue.add(s.id);
                    id = queue.poll();
                }
                if (id == null)
                    return;
                Exchange.Shop s = ks.trade().exchange.shop(id);
                ServerLevel lv = s == null ? null : levelOf(s.dim);
                if (s == null || lv == null || !s.placed) {
                    if (s != null)
                        ks.trade().exchange.markBuilt(id, false);
                    return;
                }
                job = new Job(s, lv);
            }
            if (job.step(System.nanoTime() + BUDGET_NS))
                job = null;
        } catch (Throwable t) {
            LOG.error("[keiba] 換金所の工事でエラー", t);
            if (job != null) {
                try {
                    ks.trade().exchange.markBuilt(job.shopId, false);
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
        final String shopId;
        final ServerLevel lv;
        final int ox, oy, oz, rot;
        int phase = 0, idx = 0, chunkIdx = 0;
        final List<int[]> chunks = new ArrayList<>();
        final List<Op> ops = new ArrayList<>();
        final List<BlockPos> fix = new ArrayList<>();
        final Map<Long, Integer> last = new HashMap<>();

        Job(Exchange.Shop s, ServerLevel lv) {
            this.shopId = s.id;
            this.lv = lv;
            this.ox = s.x;
            this.oy = s.y;
            this.oz = s.z;
            this.rot = s.rot;
        }

        boolean step(long deadline) {
            switch (phase) {
                case 0: {
                    if (chunks.isEmpty()) {
                        int[] b = ExchangePlan.bounds(ox, oz, rot, 2);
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
            ks.trade().exchange.markBuilt(shopId, true);
            Protection.invalidate();
            LOG.info("[keiba] 換金所「" + shopId + "」が完成しました");
        }

        private BlockPos at(int u, int w, int h) {
            int[] p = ExchangePlan.world(ox, oy, oz, rot, u, w, h);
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

        private void pane(int u, int w, int h) {
            put(u, w, h, Blocks.GLASS_PANE);
            fix.add(at(u, w, h));
        }

        private void lantern(int u, int w, int h, boolean hanging) {
            put(u, w, h, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, hanging), false);
        }

        private void generate() {
            final int HW = ExchangePlan.HALF_WIDTH, D = ExchangePlan.DEPTH, U = ExchangePlan.WALL_U,
                    W0 = ExchangePlan.WALL_W0, W1 = ExchangePlan.WALL_W1, WH = ExchangePlan.WALL_H;
            // 1. 空にする
            box(-HW, HW, -2, D - 1, 0, 10, Blocks.AIR);
            // 2. 土台と地面
            BlockState dirt = Blocks.DIRT.defaultBlockState();
            for (int w = -2; w < D; w++)
                for (int u = -HW; u <= HW; u++)
                    for (int h = -5; h <= -2; h++)
                        put(u, w, h, dirt, true);
            box(-HW, HW, -2, D - 1, -1, -1, Blocks.GRASS_BLOCK);
            for (int w = -2; w <= W0; w++)
                for (int u = -1; u <= 1; u++)
                    put(u, w, -1, Blocks.DIRT_PATH);
            // 3. 床(市松模様)
            for (int w = W0; w <= W1; w++)
                for (int u = -U; u <= U; u++)
                    put(u, w, -1, ((u + w) & 1) == 0 ? Blocks.POLISHED_ANDESITE : Blocks.STONE_BRICKS);
            // 4. 壁(石レンガ)・角柱
            for (int h = 0; h < WH; h++) {
                for (int u = -U; u <= U; u++) {
                    put(u, W0, h, Blocks.STONE_BRICKS);
                    put(u, W1, h, Blocks.STONE_BRICKS);
                }
                for (int w = W0; w <= W1; w++) {
                    put(-U, w, h, Blocks.STONE_BRICKS);
                    put(U, w, h, Blocks.STONE_BRICKS);
                }
            }
            for (int h = 0; h < WH; h++)
                for (int[] c : new int[][] { { -U, W0 }, { U, W0 }, { -U, W1 }, { U, W1 } })
                    put(c[0], c[1], h, Blocks.CHISELED_STONE_BRICKS);
            // 入口(幅3・高さ3)
            box(-1, 1, W0, W0, 0, 2, Blocks.AIR);
            // 窓
            for (int h = 1; h <= 2; h++)
                for (int u : new int[] { -4, -3, 3, 4 })
                    pane(u, W0, h);
            for (int h = 1; h <= 2; h++)
                for (int w : new int[] { 5, 6, 9, 10 }) {
                    pane(-U, w, h);
                    pane(U, w, h);
                }
            // 5. 屋根(木の板+縁)
            box(-U - 1, U + 1, W0 - 1, W1 + 1, WH, WH, Blocks.DARK_OAK_PLANKS);
            for (int u = -U - 1; u <= U + 1; u++) {
                put(u, W0 - 1, WH + 1, Blocks.STONE_BRICK_WALL);
                put(u, W1 + 1, WH + 1, Blocks.STONE_BRICK_WALL);
            }
            for (int w = W0 - 1; w <= W1 + 1; w++) {
                put(-U - 1, w, WH + 1, Blocks.STONE_BRICK_WALL);
                put(U + 1, w, WH + 1, Blocks.STONE_BRICK_WALL);
            }
            // 6. 内装: 受付カウンター(クォーツ+ガラス板)・展示台・明かり
            for (int u = -4; u <= 4; u++) {
                put(u, ExchangePlan.COUNTER_W, 0, Blocks.QUARTZ_BLOCK);
                if (u != 0)
                    pane(u, ExchangePlan.COUNTER_W, 1);
            }
            put(0, ExchangePlan.COUNTER_W, 1, Blocks.AIR);
            int dw = W1 - 1;
            put(-4, dw, 0, Blocks.STONE_BRICKS);
            put(-4, dw, 1, Blocks.EMERALD_BLOCK);
            put(0, dw, 0, Blocks.STONE_BRICKS);
            put(0, dw, 1, Blocks.GOLD_BLOCK);
            put(4, dw, 0, Blocks.STONE_BRICKS);
            put(4, dw, 1, Blocks.DIAMOND_BLOCK);
            for (int u : new int[] { -4, 0, 4 })
                for (int w : new int[] { 4, 11 })
                    lantern(u, w, WH - 1, true);
            // 7. 店の前: 金・エメラルド・ダイヤの柱と明かり
            Block[] pillar = { Blocks.EMERALD_BLOCK, Blocks.GOLD_BLOCK, Blocks.DIAMOND_BLOCK };
            for (int i = 0; i < 3; i++) {
                int u = -7 + 0, w = -1 + i; // 左側に3本
                put(u, w, 0, Blocks.STONE_BRICKS);
                put(u, w, 1, Blocks.STONE_BRICK_WALL);
                put(u, w, 2, pillar[i]);
                put(-u, w, 0, Blocks.STONE_BRICKS);
                put(-u, w, 1, Blocks.STONE_BRICK_WALL);
                put(-u, w, 2, pillar[2 - i]);
            }
            lantern(-7, -1, 3, false);
            lantern(7, -1, 3, false);
            put(-2, W0 - 1, 0, Blocks.POPPY);
            put(2, W0 - 1, 0, Blocks.DANDELION);
        }
    }
}
