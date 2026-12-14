package com.keiba.mc.world;

import com.keiba.core.Bank;
import com.keiba.core.BankPlan;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.*;

/**
 * 銀行の建築。小さな銀行(S)と大きな銀行(L)。石レンガ+クォーツの古典的な建物で、正面に「BANK」の看板、ロビー・窓口・
 * 赤いじゅうたん・シャンデリア風の明かり、右手前の階段から、地下の廊下と金庫室(鉄格子の扉ではなく、灰色の大きな金庫扉)へ降りる。
 * 金色に見えるブロックは、黄色いコンクリート(本物の金ブロックなどは使わない)。
 * 置き方は ExchangeBuilder と同じ(空にする → 土台 → 建物 → 形の補正)で、1tickに時間予算(約8ms)だけ置く。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。ブロック名・プロパティ名は想定。
 */
public final class BankBuilder {
    /**
     * 26.x では色違いのブロック(コンクリート・カーペット等)の個別の定数(黄色いコンクリートなど)が無くなったので、登録名で引く。
     * (TrackBuilder と同じ方式。登録名は版が変わっても同じ)
     */
    private static Block vb(String id) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("minecraft", id));
    }

    private static final Block C_YELLOW = vb("yellow_concrete"), C_BLACK = vb("black_concrete"), C_GRAY = vb("gray_concrete"),
            C_LGRAY = vb("light_gray_concrete"), C_GREEN = vb("green_concrete"), CARPET_RED = vb("red_carpet"),
            CARPET_YELLOW = vb("yellow_carpet"), B_BELL = vb("bell"), B_CANDLE = vb("candle"), B_SAPLING_POT = vb("potted_oak_sapling");

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private static final int FLAGS = Block.UPDATE_CLIENTS;
    private static final long BUDGET_NS = 8_000_000L;

    private final KeibaServer ks;
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private Job job;

    public BankBuilder(KeibaServer ks) { this.ks = ks; }

    public boolean busy() { return job != null || !queue.isEmpty(); }

    /** 毎tick。管理画面・コマンドから出された建築の依頼(wantBuild)を拾って工事する。 */
    public void tick() {
        try {
            if (job == null) {
                String id;
                synchronized (this) {
                    if (queue.isEmpty() && ks.data() != null)
                        for (Bank.Branch b : ks.data().bank.branches())
                            if (b.wantBuild && !queue.contains(b.id)) queue.add(b.id);
                    id = queue.poll();
                }
                if (id == null) return;
                Bank.Branch b = ks.data().bank.branch(id);
                ServerLevel lv = b == null ? null : levelOf(b.dim);
                if (b == null || lv == null) {
                    if (b != null) { ks.data().bank.markBuilt(id, false); ks.data().bank.giveUpBuild(id); }
                    return;
                }
                job = new Job(b, lv);
            }
            if (job.step(System.nanoTime() + BUDGET_NS)) job = null;
        } catch (Throwable t) {
            LOG.error("[keiba] 銀行の工事でエラー", t);
            if (job != null) {
                try { ks.data().bank.markBuilt(job.id, false); ks.data().bank.giveUpBuild(job.id); } catch (Throwable ignored) { }
            }
            job = null;
        }
    }

    private ServerLevel levelOf(String dim) {
        try { return ks.server().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim))); } catch (RuntimeException e) { return null; }
    }

    private static final class Op {
        final BlockPos pos; final BlockState st; final boolean soft;
        Op(BlockPos p, BlockState s, boolean soft) { pos = p; st = s; this.soft = soft; }
    }

    // 「BANK」の文字(3×5)。行は上から。
    private static final String[][] GLYPH = {
            {"110", "101", "110", "101", "110"},   // B
            {"010", "101", "111", "101", "101"},   // A
            {"101", "111", "111", "111", "101"},   // N
            {"101", "101", "110", "101", "101"},   // K
    };

    private final class Job {
        final String id; final ServerLevel lv; final int ox, oy, oz, rot; final BankPlan.Dim d;
        int phase = 0, idx = 0, chunkIdx = 0;
        final List<int[]> chunks = new ArrayList<>();
        final List<Op> ops = new ArrayList<>();
        final List<BlockPos> fix = new ArrayList<>();
        final Map<Long, Integer> last = new HashMap<>();

        Job(Bank.Branch b, ServerLevel lv) {
            this.id = b.id; this.lv = lv; ox = b.x; oy = b.y; oz = b.z; rot = b.rot; d = BankPlan.dim(b.size);
        }

        boolean step(long deadline) {
            switch (phase) {
                case 0: {
                    if (chunks.isEmpty()) {
                        int[] b = BankPlan.bounds(d.size, ox, oz, rot, 2);
                        for (int cx = b[0] >> 4; cx <= b[2] >> 4; cx++)
                            for (int cz = b[1] >> 4; cz <= b[3] >> 4; cz++) chunks.add(new int[]{cx, cz});
                    }
                    while (chunkIdx < chunks.size() && System.nanoTime() < deadline) { int[] c = chunks.get(chunkIdx++); lv.getChunk(c[0], c[1]); }
                    if (chunkIdx >= chunks.size()) phase = 1;
                    return false;
                }
                case 1: generate(); phase = 2; return false;
                case 2: {
                    while (idx < ops.size()) {
                        if ((idx & 255) == 0 && System.nanoTime() > deadline) return false;
                        Op o = ops.get(idx++);
                        if (last.get(o.pos.asLong()) != idx - 1) continue;
                        if (o.soft) {
                            BlockState cur = lv.getBlockState(o.pos);
                            if (!(cur.isAir() || cur.canBeReplaced() || !cur.getFluidState().isEmpty())) continue;
                        }
                        lv.setBlock(o.pos, o.st, FLAGS);
                    }
                    phase = 3; idx = 0; return false;
                }
                case 3: {
                    while (idx < fix.size()) {
                        if ((idx & 63) == 0 && System.nanoTime() > deadline) return false;
                        BlockPos p = fix.get(idx++);
                        BlockState s = lv.getBlockState(p);
                        BlockState n = Block.updateFromNeighbourShapes(s, lv, p);
                        if (n != s) lv.setBlock(p, n, FLAGS);
                    }
                    phase = 4; return false;
                }
                default: finish(); return true;
            }
        }

        private void finish() {
            ks.data().bank.markBuilt(id, true);
            Protection.invalidate();
            LOG.info("[keiba] 銀行「" + id + "」が完成しました");
        }

        // ---- 置く道具
        private BlockPos at(int u, int w, int h) { int[] p = BankPlan.world(ox, oy, oz, rot, u, w, h); return new BlockPos(p[0], p[1], p[2]); }
        private void put(int u, int w, int h, BlockState s, boolean soft) { BlockPos p = at(u, w, h); last.put(p.asLong(), ops.size()); ops.add(new Op(p, s, soft)); }
        private void put(int u, int w, int h, Block b) { put(u, w, h, b.defaultBlockState(), false); }
        private void box(int u0, int u1, int w0, int w1, int h0, int h1, Block b) {
            BlockState s = b.defaultBlockState();
            for (int h = h0; h <= h1; h++) for (int w = w0; w <= w1; w++) for (int u = u0; u <= u1; u++) put(u, w, h, s, false);
        }
        private void pane(int u, int w, int h) { put(u, w, h, Blocks.GLASS_PANE); fix.add(at(u, w, h)); }
        private void fence(int u, int w, int h) { put(u, w, h, Blocks.DARK_OAK_FENCE); fix.add(at(u, w, h)); }
        private void lantern(int u, int w, int h, boolean hanging) { put(u, w, h, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, hanging), false); }

        /** ローカルの向き(du,dw)をワールドの向きにする。 */
        private Direction dirOf(int du, int dw) {
            int[] a = BankPlan.world(ox, oy, oz, rot, 0, 0, 0), b = BankPlan.world(ox, oy, oz, rot, du, dw, 0);
            int dx = b[0] - a[0], dz = b[2] - a[2];
            if (Math.abs(dx) >= Math.abs(dz)) return dx > 0 ? Direction.EAST : Direction.WEST;
            return dz > 0 ? Direction.SOUTH : Direction.NORTH;
        }
        private void stairs(int u, int w, int h, Block b, int du, int dw) {
            put(u, w, h, b.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, dirOf(du, dw)), false);
        }

        private void generate() {
            final int U = d.u, W0 = BankPlan.W0, W1 = d.w1, WH = d.wh, CW = d.counterW, HW = d.halfWidth(), DP = d.depth();
            final boolean big = d.large();
            final int BU = d.bu, BW1 = d.bw1, PU = d.partU, DW = d.doorW;
            // ---- 1. 空にする(地上と地下)
            box(-HW, HW, -2, DP - 1, 0, WH + 9, Blocks.AIR);
            box(-BU - 1, BU + 1, W0 - 1, BW1 + 1, -12, -1, Blocks.AIR);
            // ---- 2. 土台と地面
            BlockState dirt = Blocks.DIRT.defaultBlockState();
            for (int w = -2; w < DP; w++) for (int u = -HW; u <= HW; u++) for (int h = -5; h <= -2; h++) put(u, w, h, dirt, true);
            box(-HW, HW, -2, DP - 1, -1, -1, Blocks.GRASS_BLOCK);
            box(-BU - 1, BU + 1, W0 - 1, BW1 + 1, -12, -10, Blocks.STONE);
            // 前の広場と道
            for (int w = -2; w < W0; w++) for (int u = -3; u <= 3; u++) put(u, w, -1, ((u + w) & 1) == 0 ? Blocks.POLISHED_ANDESITE : Blocks.STONE_BRICKS);
            // ---- 3. 地下の殻(壁・床・天井)と内側
            box(-BU, BU, W0, BW1, BankPlan.BASE_H, -1, Blocks.POLISHED_BLACKSTONE_BRICKS);
            box(-BU + 1, BU - 1, W0 + 1, BW1 - 1, -8, -4, Blocks.AIR);
            box(-BU + 1, BU - 1, W0 + 1, BW1 - 1, BankPlan.BASE_H, BankPlan.BASE_H, Blocks.POLISHED_ANDESITE);
            // ---- 4. 地上の床(市松)
            for (int w = W0; w <= W1; w++) for (int u = -U; u <= U; u++)
                put(u, w, -1, ((u + w) & 1) == 0 ? Blocks.POLISHED_DIORITE : Blocks.POLISHED_BLACKSTONE);
            // ---- 5. 壁・角柱
            for (int h = 0; h < WH; h++) {
                for (int u = -U; u <= U; u++) { put(u, W0, h, Blocks.STONE_BRICKS); put(u, W1, h, Blocks.STONE_BRICKS); }
                for (int w = W0; w <= W1; w++) { put(-U, w, h, Blocks.STONE_BRICKS); put(U, w, h, Blocks.STONE_BRICKS); }
            }
            for (int h = 0; h < WH; h++)
                for (int[] c : new int[][]{{-U, W0}, {U, W0}, {-U, W1}, {U, W1}}) put(c[0], c[1], h, Blocks.QUARTZ_PILLAR);
            // 入口
            int dh = big ? 5 : 3, dwid = big ? 2 : 1;
            box(-dwid, dwid, W0, W0, 0, dh - 1, Blocks.AIR);
            for (int u = -dwid - 1; u <= dwid + 1; u++) put(u, W0, dh, C_YELLOW);
            // 正面の柱(クォーツ)
            for (int u = -U + 2; u <= U - 2; u += big ? 4 : 3) {
                if (Math.abs(u) <= dwid + 1) continue;
                for (int h = 0; h < WH; h++) put(u, W0 - 1, h, Blocks.QUARTZ_PILLAR);
                put(u, W0 - 1, WH, Blocks.CHISELED_QUARTZ_BLOCK);
            }
            for (int u = -U; u <= U; u++) put(u, W0 - 1, WH, u % 2 == 0 ? Blocks.QUARTZ_BRICKS : Blocks.SMOOTH_QUARTZ);
            // 窓
            int win0 = 1, win1 = big ? 4 : 3;
            for (int h = win0; h <= win1; h++) {
                for (int u = -U + 1; u <= U - 1; u++) if (Math.abs(u) > dwid + 1 && (u + U) % (big ? 4 : 3) != 2) pane(u, W0, h);
                for (int w = W0 + 3; w <= W1 - 3; w++) if (w % 4 != 0) { pane(-U, w, h); pane(U, w, h); }
            }
            // ---- 6. 屋根・ひさし・看板
            box(-U - 1, U + 1, W0 - 1, W1 + 1, WH, WH, Blocks.DARK_OAK_PLANKS);
            for (int u = -U - 1; u <= U + 1; u++) { put(u, W0 - 1, WH + 1, Blocks.STONE_BRICK_WALL); put(u, W1 + 1, WH + 1, Blocks.STONE_BRICK_WALL); }
            for (int w = W0 - 1; w <= W1 + 1; w++) { put(-U - 1, w, WH + 1, Blocks.STONE_BRICK_WALL); put(U + 1, w, WH + 1, Blocks.STONE_BRICK_WALL); }
            for (int u = -U - 1; u <= U + 1; u++) put(u, W0 - 1, WH, C_YELLOW);   // 金色の縁
            if (big) {   // 大きな銀行: 天窓
                for (int w = W0 + 5; w <= CW - 4; w++) for (int u = -4; u <= 4; u++) put(u, w, WH, Blocks.GLASS);
            }
            // 看板「BANK」: 黄色い板に黒い文字
            int sp = big ? 3 : 1, signW = 4 * 3 + 3 * sp, su0 = -signW / 2;
            int sh0 = WH + 2;
            for (int h = sh0 - 1; h <= sh0 + 5; h++) for (int u = su0 - 1; u <= su0 + signW; u++) put(u, W0, h, C_YELLOW);
            for (int g = 0; g < 4; g++) for (int r = 0; r < 5; r++) for (int c = 0; c < 3; c++)
                if (GLYPH[g][r].charAt(c) == '1') put(su0 + g * (3 + sp) + c, W0, sh0 + 4 - r, C_BLACK);
            // ---- 7. 内装: じゅうたん・柱・明かり・窓口
            for (int w = W0 + 1; w <= CW - 1; w++) for (int u = -1; u <= 1; u++) put(u, w, 0, CARPET_RED);
            int[] colsU = big ? new int[]{-7, -4, 4, 7} : new int[]{-4, 4};
            for (int cw = W0 + 4; cw <= CW - 3; cw += 5) for (int cu : colsU) { for (int h = 0; h < WH; h++) put(cu, cw, h, Blocks.QUARTZ_PILLAR); put(cu, cw, WH - 1, Blocks.CHISELED_QUARTZ_BLOCK); }
            // 窓口のカウンター(壁から壁まで)
            for (int u = d.counterU0; u <= d.counterU1; u++) {
                put(u, CW, 0, Blocks.QUARTZ_BLOCK);
                boolean near = false;
                for (int t : d.tellers) if (Math.abs(u - t) <= 1) near = true;
                put(u, CW, 1, near ? Blocks.GLASS_PANE : Blocks.QUARTZ_BRICKS);
                put(u, CW, 2, near ? Blocks.GLASS_PANE : Blocks.QUARTZ_BRICKS);
                put(u, CW, 3, near ? C_YELLOW : Blocks.DARK_OAK_PLANKS);   // 窓の上は金色の梁
                if (near) { fix.add(at(u, CW, 1)); fix.add(at(u, CW, 2)); }
                put(u, CW - 1, 0, Blocks.DARK_OAK_PLANKS);   // 客側の机の天板
            }
            // 窓口ごとの飾り: 看板の板(中央は海のランタンで光る)・客側の机の上のベルとろうそく・手前の金色の待ち位置
            for (int t : d.tellers) {
                for (int u = t - 1; u <= t + 1; u++) put(u, CW, 4, u == t ? Blocks.SEA_LANTERN : Blocks.DARK_OAK_PLANKS);
                put(t - 1, CW, 5, Blocks.DARK_OAK_SLAB); put(t, CW, 5, Blocks.DARK_OAK_SLAB); put(t + 1, CW, 5, Blocks.DARK_OAK_SLAB);
                put(t - 1, CW - 1, 1, B_BELL);
                put(t + 1, CW - 1, 1, B_CANDLE);
                put(t, CW - 2, 0, CARPET_YELLOW);
                put(t, CW - 1, 0, Blocks.LECTERN);   // 窓口ごとの台
            }
            // 奥の事務室(行員の机と本棚)
            for (int u = -U + 1; u <= U - 1; u++) { put(u, W1 - 1, 0, Blocks.BOOKSHELF); put(u, W1 - 1, 1, Blocks.BOOKSHELF); }
            for (int t : d.tellers) {   // 行員の机: 机・作業台・書類棚の代わりの本棚・鉢
                put(t, CW + 1, 0, Blocks.DARK_OAK_PLANKS); put(t - 1, CW + 1, 0, Blocks.CRAFTING_TABLE); put(t + 1, CW + 1, 0, Blocks.DARK_OAK_PLANKS);
                put(t + 1, CW + 1, 1, Blocks.POTTED_FERN);
            }
            put(-U + 1, W1 - 3, 0, Blocks.POTTED_FERN); put(U - 1 - 2, W1 - 3, 0, B_SAPLING_POT);
            // ベンチ(階段ブロック)と鉢
            for (int s : new int[]{-1, 1}) {
                int bu = s * (U - 2);
                if (s > 0 && d.stairU0 <= bu + 1) bu = d.stairU0 - 2;
                for (int w : new int[]{W0 + 3, W0 + 4}) stairs(bu, w, 0, Blocks.DARK_OAK_STAIRS, s > 0 ? -1 : 1, 0);
                put(bu, W0 + 2, 0, Blocks.POTTED_FERN);
            }
            // 明かり(天井からつるした角灯+天井の埋め込み)
            int lstep = big ? 5 : 4;
            for (int u = -U + 2; u <= U - 2; u += lstep) for (int w = W0 + 2; w <= W1 - 2; w += lstep) {
                lantern(u, w, WH - 1, true);
                if (big) { put(u, w + 1, WH, Blocks.GLOWSTONE); }
            }
            for (int w = W0 + 2; w <= W1 - 2; w += lstep) { put(0, w, WH, Blocks.GLOWSTONE); }
            // ---- 8. 大きな銀行: 2階の回廊(飾り)
            if (big) {
                for (int s : new int[]{-1, 1}) for (int w = W0 + 2; w <= CW - 2; w++) {
                    for (int u : new int[]{s * (U - 1), s * (U - 2), s * (U - 3)}) { if (s > 0 && u >= d.stairU0 - 1) continue; put(u, w, 4, Blocks.DARK_OAK_PLANKS); }
                    int ru = s * (U - 4); if (!(s > 0 && ru >= d.stairU0 - 1)) fence(ru, w, 5);
                    if ((w - W0) % 4 == 2) { int cu = s * (U - 4); if (!(s > 0 && cu >= d.stairU0 - 1)) for (int h = 0; h < 4; h++) put(cu, w, h, Blocks.QUARTZ_PILLAR); }
                }
            }
            // ---- 9. 階段(右手前から地下へ。降りる向きは +w、上る向きは -w)
            for (int i = 0; i < BankPlan.STEPS; i++) {
                int w = d.stairW0 + i, h = -(i + 1);
                for (int u = d.stairU0; u <= d.stairU1; u++) {
                    for (int hh = h + 1; hh <= h + 3; hh++) put(u, w, hh, Blocks.AIR);
                    stairs(u, w, h, Blocks.QUARTZ_STAIRS, 0, -1);
                }
            }
            for (int i = 1; i <= 3; i++) fence(d.stairU0 - 1, d.stairW0 + i, 0);   // 床の穴の手すり
            // ---- 10. 地下: 廊下・金庫・明かり
            for (int w = W0 + 1; w <= BW1 - 1; w++) for (int u = PU + 1; u <= BU - 1; u++) if (u != d.stairU0 && u != d.stairU1 || w >= d.stairW0 + BankPlan.STEPS) put(u, w, -8, CARPET_RED);
            box(PU - 1, PU, W0 + 1, BW1 - 1, -8, -4, Blocks.POLISHED_BLACKSTONE_BRICKS);   // 仕切りの壁(2枚)
            // 金庫の扉: 3×3の灰色の板+金色の枠+中央の錠
            for (int w = DW - 1; w <= DW + 1; w++) for (int h = -8; h <= -6; h++) {
                put(PU, w, h, C_LGRAY); put(PU - 1, w, h, C_GRAY);
            }
            put(PU, DW, -7, Blocks.CHISELED_POLISHED_BLACKSTONE);
            for (int w = DW - 2; w <= DW + 2; w++) { put(PU, w, -5, C_YELLOW); }
            for (int h = -8; h <= -5; h++) { put(PU, DW - 2, h, C_YELLOW); put(PU, DW + 2, h, C_YELLOW); }
            put(PU, DW - 1, -6, C_GRAY); put(PU, DW + 1, -6, C_GRAY); put(PU, DW - 1, -8, C_GRAY); put(PU, DW + 1, -8, C_GRAY);
            // 金庫の中: 札束(緑)と金色の山
            int vu0 = -BU + 1, vu1 = PU - 2;
            for (int w = W0 + 2; w <= BW1 - 2; w += 2) {
                for (int u = vu0; u <= vu0 + 1; u++) { put(u, w, -8, C_YELLOW); put(u, w, -7, w % 4 == 0 ? C_YELLOW : C_GREEN); }
                if (big) for (int u = vu1 - 1; u <= vu1; u++) { put(u, w, -8, C_GREEN); put(u, w, -7, w % 4 == 2 ? C_YELLOW : C_GREEN); }
            }
            if (big) for (int w = W0 + 2; w <= BW1 - 2; w += 4) for (int u = (vu0 + vu1) / 2 - 1; u <= (vu0 + vu1) / 2; u++) { put(u, w, -8, C_GRAY); put(u, w, -7, Blocks.IRON_BARS); fix.add(at(u, w, -7)); }
            for (int w = W0 + 2; w <= BW1 - 2; w += 3) for (int u = vu0 + 2; u <= vu1 - 1; u += 3) put(u, w, -3, Blocks.SEA_LANTERN);
            // 地下の廊下の明かり(階段の上・まわりには置かない: 階段の中に光るブロックが浮いて見えるため)
            for (int w = W0 + 2; w <= BW1 - 2; w += 3) for (int u = PU + 3; u <= BU - 2; u += 3) {
                if (u >= d.stairU0 - 1 && u <= d.stairU1 + 1 && w >= d.stairW0 - 1 && w <= d.stairW0 + BankPlan.STEPS) continue;
                put(u, w, -3, Blocks.SEA_LANTERN);
            }
            put(PU + 1, DW - 2, -7, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, false), false);
            put(PU + 1, DW + 2, -7, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, false), false);
            // 警備室(廊下の奥の机)
            put(BU - 1, BW1 - 1, -8, Blocks.CRAFTING_TABLE); put(BU - 2, BW1 - 1, -8, Blocks.BOOKSHELF); put(BU - 1, BW1 - 2, -8, Blocks.BOOKSHELF);
            // ---- 11. 店の前: 街灯と花
            for (int s : new int[]{-1, 1}) { put(s * 4, -1, 0, Blocks.DARK_OAK_FENCE); put(s * 4, -1, 1, Blocks.DARK_OAK_FENCE); lantern(s * 4, -1, 2, false); }
            put(-2, W0 - 2, 0, Blocks.POPPY); put(2, W0 - 2, 0, Blocks.DANDELION);
        }
    }
}
