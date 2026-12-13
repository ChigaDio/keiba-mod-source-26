package com.keiba.mc.world;

import net.minecraft.core.registries.BuiltInRegistries;

import com.keiba.core.SaleHallPlan;
import com.keiba.core.SaleVenue;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.*;

/**
 * セール会場の建築。豪華なホール(石英と金の柱・赤い絨毯・シャンデリア・階段状の観覧席・リングと司会台)と、
 * 裏の放牧地(柵・芝・木・水飲み場)を、SaleHallPlan の座標どおりに置く。
 * 置き方: 空にする → 土台 → 床 → 壁・柱・窓 → 観覧席 → リング・司会台 → 天井・照明 → 玄関・受付 → 放牧地 →
 * 形の補正(柵・ガラス板)。
 * ブロックは1tickに時間予算(約8ms)だけ置く。イベントを通さないので Protection には止められない。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。ブロック名・ブロック状態のプロパティ名は
 * 1.21.1 の想定。Block#updateFromNeighbourShapes の署名は実機で確認が必要。
 */
public final class SaleHallBuilder {
    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.parse("minecraft:" + name));
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private static final int FLAGS = Block.UPDATE_CLIENTS;
    private static final long BUDGET_NS = 8_000_000L;
    private static final int HW = SaleHallPlan.HALF_WIDTH, D = SaleHallPlan.HALL_DEPTH, YD = SaleHallPlan.YARD_DEPTH,
            WH = SaleHallPlan.WALL_H;

    private final KeibaServer ks;
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private Job job;

    public SaleHallBuilder(KeibaServer ks) {
        this.ks = ks;
    }

    public boolean busy() {
        return job != null || !queue.isEmpty();
    }

    /** 建築を予約する。会場の dim/x/y/z/facing は設定済みであること。 */
    public synchronized String request(String venueId) {
        SaleVenue v = ks.trade().sales.venue(venueId);
        if (v == null)
            return "その会場はありません";
        if (!v.placed())
            return "会場の場所が決まっていません(/keiba sale place)";
        if (levelOf(v.dim) == null)
            return "ディメンションが見つかりません: " + v.dim;
        if (queue.contains(venueId) || (job != null && job.venueId.equals(venueId)))
            return "すでに工事中です";
        queue.add(venueId);
        return null;
    }

    public void tick() {
        try {
            if (job == null) {
                String id;
                synchronized (this) {
                    id = queue.poll();
                }
                if (id == null)
                    return;
                SaleVenue v = ks.trade().sales.venue(id);
                ServerLevel lv = v == null ? null : levelOf(v.dim);
                if (v == null || lv == null)
                    return;
                job = new Job(v, lv);
            }
            if (job.step(System.nanoTime() + BUDGET_NS))
                job = null;
        } catch (Throwable t) {
            LOG.error("[keiba] セール会場の工事でエラー", t);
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

    // ------------------------------------------------------------------ 注文1件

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
        final String venueId;
        final ServerLevel lv;
        final int ox, oy, oz, rot;
        int phase = 0, idx = 0, chunkIdx = 0;
        List<int[]> chunks = new ArrayList<>();
        final List<Op> ops = new ArrayList<>();
        final List<BlockPos> fix = new ArrayList<>();
        final Set<Long> placedKeys = new HashSet<>();
        final Map<Long, Integer> last = new HashMap<>(); // 同じ位置は後から置いたものが勝つ

        Job(SaleVenue v, ServerLevel lv) {
            this.venueId = v.id;
            this.lv = lv;
            this.ox = v.x;
            this.oy = v.y;
            this.oz = v.z;
            this.rot = v.facing;
        }

        boolean step(long deadline) {
            switch (phase) {
                case 0: { // チャンクを読み込む
                    if (chunks.isEmpty()) {
                        int[] b = SaleHallPlan.bounds(ox, oz, rot, 2);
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
                            continue; // 上書きされるものは置かない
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
                case 3: { // 柵・ガラス板の接続を直す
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
            SaleVenue v = ks.trade().sales.venue(venueId);
            if (v != null) {
                v.built = true;
                ks.trade().sales.saveVenue(v);
            }
            Protection.invalidate();
            ks.stage().onHallBuilt(venueId);
            LOG.info("[keiba] セール会場「" + venueId + "」が完成しました");
        }

        // ---------------------------------------------------------------- 設計

        private BlockPos at(int u, int w, int h) {
            int[] p = SaleHallPlan.world(ox, oy, oz, rot, u, w, h);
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

        private void boxS(int u0, int u1, int w0, int w1, int h0, int h1, BlockState s) {
            for (int h = h0; h <= h1; h++)
                for (int w = w0; w <= w1; w++)
                    for (int u = u0; u <= u1; u++)
                        put(u, w, h, s, false);
        }

        /** ローカルの向き(前方 +w を 0、右 +u を 1、後方 2、左 3)をワールドの向きへ。 */
        private Direction dir(int localDir) {
            int[] f = SaleHallPlan.forward(rot), r = SaleHallPlan.right(rot);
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

        private BlockState stairs(Block b, int ascendLocalDir, boolean top) {
            return b.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, dir(ascendLocalDir))
                    .setValue(BlockStateProperties.HALF, top ? Half.TOP : Half.BOTTOM);
        }

        private BlockState slab(Block b, boolean top) {
            return b.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, top ? SlabType.TOP : SlabType.BOTTOM);
        }

        private BlockState pillar(Block b) {
            return b.defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.Y);
        }

        private BlockState hangingLantern() {
            return Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true);
        }

        private BlockState chain() {
            return Blocks.IRON_CHAIN.defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.Y);
        }

        private void chandelier(int u, int w, int topH) {
            for (int h = topH; h >= topH - 1; h--)
                put(u, w, h, chain(), false);
            int hub = topH - 2;
            put(u, w, hub, Blocks.GOLD_BLOCK);
            put(u, w, hub - 1, hangingLantern(), false);
            int[][] arms = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };
            for (int[] a : arms) {
                put(u + a[0], w + a[1], hub, Blocks.QUARTZ_BRICKS);
                put(u + a[0], w + a[1], hub - 1, hangingLantern(), false);
            }
        }

        private void generate() {
            final int top = WH + 6;
            // ---- 1. 空にする(建物・放牧地・前庭)
            final int FC = SaleHallPlan.FORECOURT;
            box(-HW - 1, HW + 1, -FC, YD + 1, 0, top + 2, Blocks.AIR);
            // ---- 2. 土台(地面が空洞・水のときだけ石レンガで埋める)と床
            BlockState found = Blocks.STONE_BRICKS.defaultBlockState();
            for (int w = -FC; w <= YD + 1; w++)
                for (int u = -HW - 1; u <= HW + 1; u++) {
                    for (int h = -7; h <= -2; h++)
                        put(u, w, h, found, true);
                    // さらに下が空洞(崖・洞窟・水中・溶岩)なら、最初の固い地面にぶつかるまで土で埋める
                    for (int h = -8; h >= -200; h--) {
                        BlockPos p = at(u, w, h);
                        if (p.getY() <= lv.getMinY())
                            break;
                        BlockState cur = lv.getBlockState(p);
                        if (!cur.isAir() && cur.getFluidState().isEmpty() && !cur.canBeReplaced())
                            break;
                        put(u, w, h, Blocks.DIRT.defaultBlockState(), true);
                    }
                }
            // 前庭〜玄関ホール
            for (int w = -FC; w <= 9; w++)
                for (int u = -HW - 1; u <= HW + 1; u++) {
                    boolean outside = w < 0;
                    BlockState f = outside ? Blocks.SMOOTH_QUARTZ.defaultBlockState()
                            : (((u + w) & 1) == 0 ? Blocks.POLISHED_DIORITE.defaultBlockState()
                                    : Blocks.POLISHED_BLACKSTONE.defaultBlockState());
                    put(u, w, -1, f, false);
                }
            // 競り場
            box(-HW, HW, 10, D - 1, -1, -1, Blocks.POLISHED_DEEPSLATE);
            // 裏の放牧地と、建物の裏側(後ろの壁の外)
            box(-HW - 1, HW + 1, D, YD + 1, -1, -1, Blocks.GRASS_BLOCK);
            // ---- 3. 外壁
            for (int h = 0; h < WH; h++) {
                BlockState wall = (h == 0) ? Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState()
                        : (h == WH - 1) ? Blocks.GOLD_BLOCK.defaultBlockState()
                                : Blocks.QUARTZ_BRICKS.defaultBlockState();
                for (int w = 0; w <= D - 1; w++) {
                    put(-HW, w, h, wall, false);
                    put(HW, w, h, wall, false);
                }
                for (int u = -HW; u <= HW; u++) {
                    put(u, 0, h, wall, false);
                    put(u, D - 1, h, wall, false);
                }
            }
            // 柱(外壁の外側に半分出る柱)と窓
            for (int w = 0; w <= D - 1; w += 6)
                for (int s = -1; s <= 1; s += 2)
                    for (int h = 0; h < WH; h++)
                        put(s * HW, w, h, (h == 0 || h == WH - 1) ? Blocks.GOLD_BLOCK.defaultBlockState()
                                : pillar(Blocks.QUARTZ_PILLAR), false);
            for (int w = 2; w <= D - 3; w++) {
                if (w % 6 <= 1 || w % 6 == 5)
                    continue;
                for (int s = -1; s <= 1; s += 2)
                    for (int h = 3; h <= WH - 4; h++) {
                        boolean arch = h == WH - 4 && (w % 6 == 2 || w % 6 == 4);
                        if (arch)
                            continue;
                        put(s * HW, w, h, Blocks.GLASS_PANE);
                        fix.add(at(s * HW, w, h));
                    }
            }
            // 後ろの壁の大きな窓は作らず、司会台の背景にする。馬の出入り口(アーチ)
            for (int s = -1; s <= 1; s += 2) {
                int gu = s * 12;
                for (int u = gu - 1; u <= gu + 1; u++)
                    for (int h = 0; h <= 4; h++)
                        put(u, D - 1, h, Blocks.AIR);
                for (int u = gu - 2; u <= gu + 2; u++)
                    put(u, D - 1, 5, Blocks.GOLD_BLOCK);
                for (int h = 0; h <= 4; h++) {
                    put(gu - 2, D - 1, h, pillar(Blocks.QUARTZ_PILLAR), false);
                    put(gu + 2, D - 1, h, pillar(Blocks.QUARTZ_PILLAR), false);
                }
            }
            // 玄関ホールと競り場の仕切り(w=10)。中央に大扉の開口
            for (int h = 0; h < WH; h++)
                for (int u = -HW + 1; u <= HW - 1; u++)
                    put(u, 10, h, h == 0 ? Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState()
                            : Blocks.QUARTZ_BRICKS.defaultBlockState(), false);
            for (int u = -3; u <= 3; u++)
                for (int h = 0; h <= 7; h++) {
                    if (h == 7 && Math.abs(u) == 3)
                        continue;
                    put(u, 10, h, Blocks.AIR);
                }
            for (int u = -4; u <= 4; u++)
                put(u, 10, 8, Blocks.GOLD_BLOCK);
            for (int h = 0; h <= 7; h++) {
                put(-4, 10, h, pillar(Blocks.QUARTZ_PILLAR), false);
                put(4, 10, h, pillar(Blocks.QUARTZ_PILLAR), false);
            }
            // 正面の大きな玄関(幅7・高さ9のアーチ)
            for (int u = -3; u <= 3; u++)
                for (int h = 0; h <= 8; h++) {
                    if (h >= 7 && Math.abs(u) == 3)
                        continue;
                    put(u, 0, h, Blocks.AIR);
                }
            for (int u = -5; u <= 5; u++)
                put(u, 0, 9, Blocks.GOLD_BLOCK);
            for (int h = 0; h <= 8; h++) {
                put(-4, 0, h, pillar(Blocks.QUARTZ_PILLAR), false);
                put(4, 0, h, pillar(Blocks.QUARTZ_PILLAR), false);
            }
            // ポーチ: 柱4本と屋根、赤い絨毯
            for (int u : new int[] { -8, -4, 4, 8 }) {
                put(u, -4, 0, Blocks.GOLD_BLOCK);
                for (int h = 1; h <= 10; h++)
                    put(u, -4, h, pillar(Blocks.QUARTZ_PILLAR), false);
                put(u, -4, 11, Blocks.GOLD_BLOCK);
            }
            box(-9, 9, -5, -1, 12, 12, Blocks.QUARTZ_BRICKS);
            for (int u = -9; u <= 9; u++) {
                put(u, -5, 13, slab(Blocks.DEEPSLATE_TILE_SLAB, false), false);
            }
            for (int w = -FC; w <= 9; w++)
                for (int u = -2; u <= 2; u++) {
                    if (w >= -13 && w <= -7)
                        continue; // 噴水の場所(左右に回り込む)
                    put(u, w, 0, block("red_carpet"));
                }
            for (int u : new int[] { -6, 6 })
                for (int w : new int[] { -3, -6 }) {
                    put(u, w, 0, Blocks.POLISHED_BLACKSTONE_BRICKS);
                    put(u, w, 1, Blocks.LANTERN);
                }

            // ---- 4. 観覧席(階段状・8列)
            for (int row = 0; row < SaleHallPlan.SEAT_ROWS; row++) {
                int ws = SaleHallPlan.seatW(row);
                for (int u = -16; u <= 16; u++)
                    for (int w = ws; w <= ws + 1; w++) {
                        boolean aisle = u == 0;
                        int solidTop = (aisle && w == ws + 1) ? row - 1 : row;
                        for (int h = 0; h <= solidTop; h++)
                            put(u, w, h, Blocks.POLISHED_DEEPSLATE);
                        if (aisle && w == ws + 1)
                            put(u, w, row, stairs(Blocks.QUARTZ_STAIRS, 2, false), false);
                        else if (w == ws && (u & 1) == 0 && Math.abs(u) <= 14)
                            put(u, w, row + 1, stairs(Blocks.CRIMSON_STAIRS, 2, false), false); // 席:
                                                                                                // 背もたれが奥(-w)側、座った人はリング(+w)を向く
                        else if (w == ws + 1)
                            put(u, w, row + 1, block("red_carpet"));
                    }
            }
            // ---- 5. リングと司会台
            int rw = SaleHallPlan.RING_W;
            for (int w = rw - 7; w <= rw + 7; w++)
                for (int u = -8; u <= 8; u++) {
                    double r = Math.hypot(u, w - rw);
                    if (r <= SaleHallPlan.RING_R + 0.4)
                        put(u, w, -1, Blocks.SAND);
                    else if (r <= SaleHallPlan.RING_R + 1.4)
                        put(u, w, -1, Blocks.POLISHED_BLACKSTONE_BRICKS);
                    else if (r <= SaleHallPlan.RING_R + 2.4 && w >= 29)
                        put(u, w, -1, Blocks.QUARTZ_BLOCK);
                }
            // 司会台(奥・幅17・高さ2)と赤い絨毯の階段、演台
            box(-8, 8, 39, D - 2, 0, 1, Blocks.POLISHED_BLACKSTONE_BRICKS);
            for (int u = -8; u <= 8; u++)
                put(u, 39, 1, slab(Blocks.QUARTZ_SLAB, false), false);
            box(-7, 7, 40, D - 2, 2, 2, Blocks.AIR);
            for (int u = -7; u <= 7; u++)
                for (int w = 40; w <= D - 2; w++)
                    put(u, w, 1, block("red_concrete"));
            put(0, 39, 2, Blocks.LECTERN);
            // 司会台の背景(奥の壁): 金の額縁と赤い幕
            for (int u = -7; u <= 7; u++)
                for (int h = 2; h <= 9; h++)
                    put(u, D - 1, h, (u == -7 || u == 7 || h == 2 || h == 9) ? Blocks.GOLD_BLOCK.defaultBlockState()
                            : block("red_concrete").defaultBlockState(), false);
            put(0, D - 2, 6, Blocks.SEA_LANTERN);

            // ---- 6. 室内の柱と床の絨毯
            for (int w = 12; w <= 36; w += 6)
                for (int s = -1; s <= 1; s += 2) {
                    int u = s * 18;
                    put(u, w, 0, Blocks.GOLD_BLOCK);
                    for (int h = 1; h < WH - 1; h++)
                        put(u, w, h, pillar(Blocks.QUARTZ_PILLAR), false);
                    put(u, w, WH - 1, Blocks.GOLD_BLOCK);
                }
            for (int sd = -1; sd <= 1; sd += 2)
                for (int w = 11; w <= 38; w++)
                    for (int a = 19; a <= 20; a++)
                        put(sd * a, w, 0, block("red_carpet"));

            // ---- 7. 天井・屋根・照明
            box(-HW, HW, 0, D - 1, WH, WH, Blocks.SMOOTH_QUARTZ);
            for (int w = 0; w <= D - 1; w += 6)
                for (int u = -HW; u <= HW; u++)
                    put(u, w, WH, Blocks.GOLD_BLOCK); // 格子の梁
            for (int u = -HW; u <= HW; u += 6)
                for (int w = 0; w <= D - 1; w++)
                    put(u, w, WH, Blocks.GOLD_BLOCK);
            box(-HW, HW, 0, D - 1, WH + 1, WH + 1, Blocks.DEEPSLATE_TILES);
            for (int u = -HW - 1; u <= HW + 1; u++) {
                put(u, -1, WH + 1, slab(Blocks.DEEPSLATE_TILE_SLAB, false), false);
                put(u, D, WH + 1, slab(Blocks.DEEPSLATE_TILE_SLAB, false), false);
            }
            for (int w = -1; w <= D; w++) {
                put(-HW - 1, w, WH + 1, slab(Blocks.DEEPSLATE_TILE_SLAB, false), false);
                put(HW + 1, w, WH + 1, slab(Blocks.DEEPSLATE_TILE_SLAB, false), false);
            }
            // リングの真上は天窓
            for (int u = -3; u <= 3; u++)
                for (int w = rw - 3; w <= rw + 3; w++) {
                    put(u, w, WH, Blocks.GLASS);
                    put(u, w, WH + 1, Blocks.GLASS);
                }
            // 天井の埋め込み照明
            for (int u = -27; u <= 27; u += 6)
                for (int w = 15; w <= 39; w += 6)
                    if (!(Math.abs(u) <= 3 && Math.abs(w - rw) <= 4))
                        put(u, w, WH, Blocks.GLOWSTONE);
            for (int u = -27; u <= 27; u += 6)
                for (int w = 3; w <= 9; w += 6)
                    put(u, w, WH, Blocks.GLOWSTONE);
            // シャンデリア
            chandelier(0, 6, WH - 1);
            chandelier(0, 20, WH - 1);
            chandelier(-10, 24, WH - 1);
            chandelier(10, 24, WH - 1);
            chandelier(-12, 36, WH - 1);
            chandelier(12, 36, WH - 1);

            // ---- 8. 玄関ホールの受付と飾り
            for (int s = -1; s <= 1; s += 2) {
                for (int u = s * 3; u != s * 7; u += s)
                    put(u, 4, 0, Blocks.QUARTZ_BLOCK);
                for (int u = s * 3; u != s * 7; u += s)
                    put(u, 4, 1, slab(Blocks.QUARTZ_SLAB, false), false);
                put(s * 6, 5, 0, Blocks.QUARTZ_BLOCK);
                put(s * 8, 8, 0, Blocks.POTTED_FERN);
                for (int h = 0; h < WH - 1; h++)
                    put(s * 12, 3, h, h == 0 ? Blocks.GOLD_BLOCK.defaultBlockState() : pillar(Blocks.QUARTZ_PILLAR),
                            false);
                put(s * 12, 3, 1, Blocks.LANTERN);
            }

            // ---- 8b. 左右のラウンジ(翼): 市松の床・丸テーブル・噴水・柱・天井のシャンデリア
            for (int s = -1; s <= 1; s += 2) {
                for (int a = 21; a <= HW - 1; a++)
                    for (int w = 11; w <= D - 2; w++)
                        put(s * a, w, -1, (((a + w) & 1) == 0) ? Blocks.POLISHED_DIORITE.defaultBlockState()
                                : Blocks.POLISHED_BLACKSTONE.defaultBlockState(), false);
                // 金の縁取りの赤い絨毯(翼の中央を縦に)
                for (int w = 11; w <= D - 2; w++)
                    for (int a = 24; a <= 26; a++)
                        put(s * a, w, 0, block("red_carpet"));
                // 丸テーブル(石英の柱+板)を等間隔に。まわりに椅子(階段)は置かず、花と灯りで飾る
                for (int w = 16; w <= 40; w += 6)
                    for (int a : new int[] { 22, 28 }) {
                        put(s * a, w, 0, pillar(Blocks.QUARTZ_PILLAR), false);
                        put(s * a, w, 1, slab(Blocks.QUARTZ_SLAB, false), false);
                        put(s * a, w, 2, (w / 6 + a) % 2 == 0 ? Blocks.LANTERN : Blocks.POTTED_RED_TULIP);
                    }
                // 噴水(翼の手前): 3×3 の水盤と、中央の金の柱+シーランタン
                int fu = s * 25, fw = 14;
                for (int du = -2; du <= 2; du++)
                    for (int dw = -2; dw <= 2; dw++) {
                        boolean rim = Math.abs(du) == 2 || Math.abs(dw) == 2;
                        put(fu + du, fw + dw, -1, Blocks.STONE_BRICKS);
                        put(fu + du, fw + dw, 0, rim ? Blocks.QUARTZ_BLOCK.defaultBlockState() : Blocks.WATER.defaultBlockState(),
                                false);
                    }
                for (int h = 0; h <= 2; h++)
                    put(fu, fw, h, h == 0 ? Blocks.GOLD_BLOCK.defaultBlockState() : pillar(Blocks.QUARTZ_PILLAR), false);
                put(fu, fw, 3, Blocks.SEA_LANTERN);
                // 柱(外側の列)
                for (int w = 18; w <= 36; w += 6) {
                    put(s * 26, w, 0, Blocks.GOLD_BLOCK);
                    for (int h = 1; h < WH - 1; h++)
                        put(s * 26, w, h, pillar(Blocks.QUARTZ_PILLAR), false);
                    put(s * 26, w, WH - 1, Blocks.GOLD_BLOCK);
                }
                chandelier(s * 24, 20, WH - 1);
                chandelier(s * 24, 32, WH - 1);
            }
            // ---- 8c. 玄関前の広場: 噴水・並木・花壇・街灯(赤い絨毯のアプローチの両脇)
            for (int du = -3; du <= 3; du++)
                for (int dw = -3; dw <= 3; dw++) {
                    boolean rim = Math.abs(du) == 3 || Math.abs(dw) == 3;
                    if (Math.abs(du) == 3 && Math.abs(dw) == 3)
                        continue;
                    put(du, -10 + dw, -1, Blocks.STONE_BRICKS);
                    put(du, -10 + dw, 0, rim ? Blocks.QUARTZ_BLOCK.defaultBlockState() : Blocks.WATER.defaultBlockState(), false);
                }
            for (int h = 0; h <= 3; h++)
                put(0, -10, h, h == 0 ? Blocks.GOLD_BLOCK.defaultBlockState() : pillar(Blocks.QUARTZ_PILLAR), false);
            put(0, -10, 4, Blocks.SEA_LANTERN);
            for (int s = -1; s <= 1; s += 2)
                for (int w = -FC + 1; w <= -2; w += 4) {
                    put(s * 7, w, 0, Blocks.POLISHED_BLACKSTONE_BRICKS);
                    for (int h = 1; h <= 3; h++)
                        put(s * 7, w, h, Blocks.POLISHED_BLACKSTONE_WALL);
                    put(s * 7, w, 4, Blocks.LANTERN);
                    put(s * 10, w + 1, -1, Blocks.GRASS_BLOCK);
                    put(s * 10, w + 1, 0, w % 8 == 0 ? Blocks.POPPY : Blocks.OXEYE_DAISY);
                    tree(s * 14, w);
                }

            lighting();

            // ---- 9. 裏の放牧地: 芝・柵・木・水飲み場・干し草
            for (int u = -HW; u <= HW; u++) {
                put(u, YD, 0, Blocks.DARK_OAK_FENCE);
                fix.add(at(u, YD, 0));
            }
            for (int w = D; w <= YD; w++)
                for (int s = -1; s <= 1; s += 2) {
                    put(s * HW, w, 0, Blocks.DARK_OAK_FENCE);
                    fix.add(at(s * HW, w, 0));
                }
            tree(-17, D + 4);
            tree(17, D + 4);
            tree(-17, YD - 4);
            tree(17, YD - 4);
            tree(0, YD - 3);
            // 水飲み場
            for (int u = -15; u <= -12; u++)
                for (int w = 56; w <= 58; w++) {
                    put(u, w, -1, Blocks.STONE_BRICKS);
                }
            for (int u = -14; u <= -13; u++)
                put(u, 57, -1, Blocks.WATER);
            put(12, 56, 0, Blocks.HAY_BLOCK);
            put(13, 56, 0, Blocks.HAY_BLOCK);
            put(13, 57, 0, Blocks.HAY_BLOCK);

            // ---- 10. 地下の怪しい部屋(土台の中。左のラウンジの壁ぎわの棚から。裏パスポートがないと入れない)
            blackRoom();
        }

        /** 地下の怪しくて豪華な部屋: 黒い石レンガ・深紅の絨毯・金の柱。窓なし。入口の棚は、ふつうの棚に見える。 */
        private void blackRoom() {
            BlockState brick = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
            final int u0 = -28, u1 = -16, w0 = 14, w1 = 25, hF = -7, hC = -2;
            for (int u = u0 - 1; u <= u1 + 1; u++)
                for (int w = w0 - 1; w <= w1 + 1; w++) {
                    boolean edge = u == u0 - 1 || u == u1 + 1 || w == w0 - 1 || w == w1 + 1;
                    put(u, w, hF, Blocks.POLISHED_BLACKSTONE.defaultBlockState(), false);
                    for (int h = hF + 1; h < hC; h++)
                        put(u, w, h, edge ? brick : Blocks.AIR.defaultBlockState(), false);
                    put(u, w, hC, brick, false);
                }
            for (int u = u0 + 2; u <= u1 - 2; u++)
                for (int w = w0 + 2; w <= w1 - 2; w++)
                    put(u, w, hF + 1, (u == u0 + 2 || u == u1 - 2 || w == w0 + 2 || w == w1 - 2) ? block("black_carpet").defaultBlockState() : block("red_carpet").defaultBlockState(), false);
            for (int u : new int[] { u0, u1 })
                for (int w : new int[] { w0, w1 })
                    for (int h = hF + 1; h < hC; h++)
                        put(u, w, h, h == hC - 1 ? Blocks.GOLD_BLOCK.defaultBlockState() : Blocks.QUARTZ_PILLAR.defaultBlockState(), false);
            for (int u = u0 + 3; u <= u1 - 3; u += 4)
                for (int w : new int[] { w0 + 4, w1 - 4 })
                    put(u, w, hC - 1, hangingLantern(), false);
            // 商人のカウンターと背の棚
            for (int u = -24; u <= -20; u++) {
                put(u, 21, hF + 1, Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState().setValue(net.minecraft.world.level.block.SlabBlock.TYPE,
                        net.minecraft.world.level.block.state.properties.SlabType.TOP), false);
                put(u, w1 + 1, hF + 2, Blocks.BOOKSHELF.defaultBlockState(), false);
                put(u, w1 + 1, hF + 3, Blocks.BOOKSHELF.defaultBlockState(), false);
            }
            // 入口の棚(地上・壁ぎわ)と、出口の棚(部屋の中)
            for (int h = 0; h <= 1; h++)
                put(-29, 20, h, Blocks.BOOKSHELF.defaultBlockState(), false);
            for (int h = hF + 1; h <= hF + 2; h++)
                put(-28, 19, h, Blocks.BOOKSHELF.defaultBlockState(), false);
            // 地下競馬場へ続く特別な扉: 黒曜石の枠と、泣く黒曜石の扉(東の壁ぎわ)。ランク3以上の裏パスポートを持って右クリック
            for (int h = hF + 1; h <= hF + 3; h++) {
                put(u1, 17, h, Blocks.OBSIDIAN.defaultBlockState(), false);
                put(u1, 19, h, Blocks.OBSIDIAN.defaultBlockState(), false);
            }
            put(u1, 18, hF + 3, Blocks.OBSIDIAN.defaultBlockState(), false);
            put(u1, 18, hF + 1, Blocks.CRYING_OBSIDIAN.defaultBlockState(), false);
            put(u1, 18, hF + 2, Blocks.CRYING_OBSIDIAN.defaultBlockState(), false);
            put(u1 - 1, 16, hF + 1, Blocks.SHROOMLIGHT.defaultBlockState(), false);
            put(u1 - 1, 20, hF + 1, Blocks.SHROOMLIGHT.defaultBlockState(), false);
        }

        /** 吊り下げ照明: 天井の梁からチェーンで下げ、床に光が届く高さ(WH-len-1)にランタンを置く。 */
        private void pendant(int u, int w, int len) {
            for (int h = WH - 1; h >= WH - len; h--)
                put(u, w, h, chain(), false);
            put(u, w, WH - len - 1, hangingLantern(), false);
        }

        /**
         * 会場の照明を足す。天井(高さ16)の光だけでは床まで届かず暗かったので、床・席の段・柱・吊り照明など、人の高さに近いところに
         * 光るブロックを埋める(シーランタンを基本に、アクセントとしてキノコライトをまぜる)。
         */
        private void lighting() {
            BlockState sea = Blocks.SEA_LANTERN.defaultBlockState(), shroom = Blocks.SHROOMLIGHT.defaultBlockState();
            // 玄関ホールの床: 市松に光るブロック
            for (int u = -24; u <= 24; u += 6)
                for (int w : new int[] { 2, 6 })
                    put(u, w, -1, ((u / 6 + w) & 1) == 0 ? sea : shroom, false);
            // 競り場の通路(左右の赤い絨毯の下)
            for (int sd = -1; sd <= 1; sd += 2)
                for (int w = 14; w <= 38; w += 6)
                    put(sd * 19, w, -1, sea, false);
            // 観覧席: 各列の段差(絨毯の下)に光るブロック。列ごとに位置をずらして、席全体が均等に明るくなる
            for (int row = 0; row < SaleHallPlan.SEAT_ROWS; row++) {
                int ws = SaleHallPlan.seatW(row);
                int[] us = (row % 2 == 0) ? new int[] { -12, -4, 4, 12 } : new int[] { -16, -8, 8, 16 };
                for (int u : us)
                    put(u, ws + 1, row, (row % 4 == 0) ? shroom : sea, false);
            }
            // リングのまわり(石レンガの縁)と司会台の前
            int rw = SaleHallPlan.RING_W;
            for (int w = rw - 7; w <= rw + 7; w++)
                for (int u = -8; u <= 8; u++) {
                    double r = Math.hypot(u, w - rw);
                    if (r > SaleHallPlan.RING_R + 0.6 && r <= SaleHallPlan.RING_R + 1.3 && ((u + w) & 1) == 0)
                        put(u, w, -1, sea, false);
                }
            for (int u = -8; u <= 8; u += 4)
                put(u, 38, -1, sea, false);
            // 柱: 人の目の高さと、上の方に光る帯(石英の柱を光るブロックに)
            for (int w = 12; w <= 36; w += 6)
                for (int sd = -1; sd <= 1; sd += 2) {
                    put(sd * 18, w, 4, sea, false);
                    put(sd * 18, w, 10, sea, false);
                }
            for (int w = 18; w <= 36; w += 6)
                for (int sd = -1; sd <= 1; sd += 2) {
                    put(sd * 26, w, 4, sea, false);
                    put(sd * 26, w, 10, sea, false);
                }
            // 左右のラウンジの床(絨毯の外側と内側)
            for (int sd = -1; sd <= 1; sd += 2)
                for (int w = 19; w <= 37; w += 6) {
                    put(sd * 29, w, -1, sea, false);
                    put(sd * 21, w, -1, shroom, false);
                }
            // 吊り下げ照明(床の近くまで下げる): 玄関ホールとラウンジ
            for (int sd = -1; sd <= 1; sd += 2) {
                for (int u : new int[] { 8, 16 })
                    for (int w : new int[] { 3, 7 })
                        pendant(sd * u, w, 6);
                for (int u : new int[] { 21, 27 })
                    for (int w : new int[] { 16, 28, 40 })
                        pendant(sd * u, w, 6);
            }
        }

        private void tree(int u, int w) {
            for (int h = 0; h <= 4; h++)
                put(u, w, h, Blocks.OAK_LOG);
            for (int du = -2; du <= 2; du++)
                for (int dw = -2; dw <= 2; dw++)
                    for (int h = 3; h <= 6; h++) {
                        if (Math.abs(du) + Math.abs(dw) > 3 || (h == 6 && Math.abs(du) + Math.abs(dw) > 1))
                            continue;
                        if (du == 0 && dw == 0 && h <= 4)
                            continue;
                        put(u + du, w + dw, h, Blocks.OAK_LEAVES);
                    }
        }
    }
}
