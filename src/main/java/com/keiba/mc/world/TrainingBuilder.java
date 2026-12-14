package com.keiba.mc.world;

import com.keiba.core.TrainCenter;
import com.keiba.core.TrainPlan;
import com.keiba.mc.block.ModBlocks;
import com.keiba.mc.block.TrainStationBlock;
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
 * ジョブ訓練場の建築。黒と黄色(金)のトレーニングジム風の大ホール: 黄色いラインの黒い床、鏡の壁(色つきガラス)、バーベルの看板、
 * 中央に坂路ダッシュの3レーン(ガラスと明かりの天井)、西が騎手の棟(ゲート・リズム・追い比べ・ポスト巡り+スクワットラック・ベンチ・ランニングマシン)、
 * 東が調教師の棟(ダンベルラックとプレート棚と、5種目の台)、入口の近くに受付。器具は台のまわり1マスとレーンには置かない。
 * 置き方は ExchangeBuilder と同じ(空にする → 土台 → 建物 → 形の補正)で、1tickに時間予算(約8ms)だけ置く。
 * 台は専用ブロック(TRAIN_STATION)で、種類は kind(core の TrainPlan.Kind の順)。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。ブロック名・プロパティ名は想定。
 */
public final class TrainingBuilder {
    /** 26.x では色違いのブロックの個別の定数(Blocks.YELLOW_CONCRETE など)が無くなったので、登録名で引く。 */
    private static Block vb(String id) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("minecraft", id));
    }

    private static final Block CC_BLACK = vb("black_concrete"),
            CC_BLUE = vb("blue_concrete"),
            CC_BROWN = vb("brown_concrete"),
            CC_CYAN = vb("cyan_concrete"),
            CC_GREEN = vb("green_concrete"),
            CC_LIGHT_BLUE = vb("light_blue_concrete"),
            CC_LIME = vb("lime_concrete"),
            CC_ORANGE = vb("orange_concrete"),
            CC_PINK = vb("pink_concrete"),
            CC_PURPLE = vb("purple_concrete"),
            CC_RED = vb("red_concrete"),
            CC_WHITE = vb("white_concrete"),
            CC_YELLOW = vb("yellow_concrete");

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private static final int FLAGS = Block.UPDATE_CLIENTS;
    private static final long BUDGET_NS = 8_000_000L;

    private final KeibaServer ks;
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private Job job;

    public TrainingBuilder(KeibaServer ks) {
        this.ks = ks;
    }

    public boolean busy() {
        return job != null || !queue.isEmpty();
    }

    /** 毎tick。コマンドから出された建築の依頼を拾って工事する。 */
    public void tick() {
        try {
            if (job == null) {
                String id;
                synchronized (this) {
                    if (queue.isEmpty())
                        for (TrainCenter.Site s : ks.data().train.pendingBuilds())
                            if (!queue.contains(s.id))
                                queue.add(s.id);
                    id = queue.poll();
                }
                if (id == null)
                    return;
                TrainCenter.Site s = ks.data().train.site(id);
                ServerLevel lv = s == null ? null : levelOf(s.dim);
                if (s == null || lv == null) {
                    if (s != null)
                        ks.data().train.markBuilt(id, false);
                    return;
                }
                job = new Job(s, lv);
            }
            if (job.step(System.nanoTime() + BUDGET_NS))
                job = null;
        } catch (Throwable t) {
            LOG.error("[keiba] ジョブ訓練場の工事でエラー", t);
            if (job != null) {
                try {
                    ks.data().train.markBuilt(job.siteId, false);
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
        final String siteId;
        final ServerLevel lv;
        final int ox, oy, oz, rot;
        int phase = 0, idx = 0, chunkIdx = 0;
        final List<int[]> chunks = new ArrayList<>();
        final List<Op> ops = new ArrayList<>();
        final List<BlockPos> fix = new ArrayList<>();
        final Map<Long, Integer> last = new HashMap<>();

        Job(TrainCenter.Site s, ServerLevel lv) {
            this.siteId = s.id;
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
                        int[] b = TrainPlan.bounds(ox, oz, rot, 2);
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
            ks.data().train.markBuilt(siteId, true);
            Protection.invalidate();
            LOG.info("[keiba] ジョブ訓練場「" + siteId + "」が完成しました");
        }

        private BlockPos at(int u, int w, int h) {
            int[] p = TrainPlan.world(ox, oy, oz, rot, u, w, h);
            return new BlockPos(p[0], p[1], p[2]);
        }

        /** ローカルの向き(du, dw)を、ワールドの水平の向きにする。 */
        private Direction dir(int du, int dw) {
            int[] a = TrainPlan.world(0, 0, 0, rot, 0, 0, 0), b = TrainPlan.world(0, 0, 0, rot, du, dw, 0);
            int dx = b[0] - a[0], dz = b[2] - a[2];
            if (Math.abs(dx) > Math.abs(dz))
                return dx > 0 ? Direction.EAST : Direction.WEST;
            return dz > 0 ? Direction.SOUTH : Direction.NORTH;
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

        private Block padOf(TrainPlan.Kind k) {
            switch (k) {
                case GATE: return CC_YELLOW;
                case SPRINT_START: return CC_LIME;
                case SPRINT_GOAL: return CC_RED;
                case MASH: return CC_ORANGE;
                case POST: return CC_PURPLE;
                case RHYTHM: return CC_CYAN;
                case MENU: return CC_GREEN;
                case EYE: return CC_LIGHT_BLUE;
                case BLEND: return CC_BROWN;
                case GROWTH: return CC_LIME;
                case CARE: return CC_PINK;
                default: return CC_BLUE;
            }
        }

        /** 台(ステーション)のまわり(1マスの余白つき)か。装備を置いてはいけない場所の判定。 */
        private boolean nearStation(int u, int w) {
            for (TrainPlan.Station st : TrainPlan.stations())
                if (Math.abs(st.u - u) <= 1 && Math.abs(st.w - w) <= 1)
                    return true;
            return false;
        }

        /** 装備を置いてよい床か: 建物の中で、中央のレーンでも入口の通りでも、台のそばでもない。 */
        private boolean freeCell(int u, int w) {
            if (w < 2 || w > TrainPlan.BODY_W1 - 2 || Math.abs(u) > TrainPlan.BODY_U - 1) return false;
            if (Math.abs(u) <= 8 && w >= 8) return false;   // 中央の大ホール(坂路レーン)
            if (Math.abs(u) <= 4 && w < 12) return false;   // 入口から受付への通り道
            return !nearStation(u, w);
        }

        private boolean freeArea(int u0, int u1, int w0, int w1) {
            for (int u = u0; u <= u1; u++)
                for (int w = w0; w <= w1; w++)
                    if (!freeCell(u, w)) return false;
            return true;
        }

        private void bars(int u, int w, int h) {
            put(u, w, h, vb("iron_bars"));
            fix.add(at(u, w, h));
        }

        /** スクワットラック(パワーラック): 鉄格子の柱2本+バー+左右の黒いプレート、下にベンチ(赤い座面)。 */
        private void powerRack(int u, int w) {
            if (!freeArea(u - 2, u + 2, w, w)) return;
            for (int h = 0; h <= 2; h++) { bars(u - 1, w, h); bars(u + 1, w, h); }
            for (int x = u - 1; x <= u + 1; x++) bars(x, w, 2);
            put(u - 2, w, 2, CC_BLACK);
            put(u + 2, w, 2, CC_BLACK);
            put(u - 2, w, 1, vb("iron_block"));
            put(u + 2, w, 1, vb("iron_block"));
            put(u, w, 0, vb("crimson_slab"));
        }

        /** フラットベンチとバーベル: 赤い座面のベンチの上に、プレートのついたバー。 */
        private void benchPress(int u, int w) {
            if (!freeArea(u - 2, u + 2, w, w + 1)) return;
            put(u, w, 0, vb("crimson_slab"));
            put(u, w + 1, 0, vb("crimson_slab"));
            put(u - 1, w, 1, vb("iron_bars"));
            put(u, w, 1, vb("iron_bars"));
            put(u + 1, w, 1, vb("iron_bars"));
            fix.add(at(u - 1, w, 1)); fix.add(at(u, w, 1)); fix.add(at(u + 1, w, 1));
            put(u - 2, w, 1, CC_BLACK);
            put(u + 2, w, 1, CC_BLACK);
            put(u - 2, w, 0, CC_BLACK);
            put(u + 2, w, 0, CC_BLACK);
        }

        /** ダンベルラック: 黒い台に、鉄とグレーのウエイトが並ぶ(壁ぎわ)。 */
        private void dumbbellRack(int u, int w0, int w1) {
            for (int w = w0; w <= w1; w++)   // 壁ぎわなので、台そのものの場所だけ避ける(台の使い方は妨げない)
                for (TrainPlan.Station st : TrainPlan.stations())
                    if (st.u == u && st.w == w) return;
            if (w1 > TrainPlan.BODY_W1 - 2 || w0 < 2) return;
            for (int w = w0; w <= w1; w++) {
                put(u, w, 0, CC_BLACK);
                put(u, w, 1, ((w - w0) & 1) == 0 ? vb("iron_block") : vb("light_gray_concrete"));
            }
        }

        /** ランニングマシン: 黒いベルトと、両側の手すり、うしろにモニター。 */
        private void treadmill(int u, int w) {
            if (!freeArea(u - 1, u + 1, w, w + 2)) return;
            for (int x = w; x <= w + 1; x++) {
                put(u, x, 0, vb("polished_blackstone_slab"));
                bars(u - 1, x, 0);
                bars(u + 1, x, 0);
            }
            put(u, w + 2, 0, CC_BLACK);
            put(u, w + 2, 1, CC_BLACK);
            put(u, w + 2, 2, vb("black_stained_glass"));
        }

        /** 看板のバーベル(壁に貼る): 黄色い大きなプレートと金のバー。向きは「ローカルのu方向に並べて、手前(w)に面を向ける」。 */
        private void barbellSign(int cu, int w, int cy, int half) {
            for (int u = cu - half; u <= cu + half; u++)
                put(u, w, cy, Blocks.GOLD_BLOCK);
            for (int d = 0; d < 2; d++) {
                int u1 = cu - half + d, u2 = cu + half - d;
                for (int h = cy - 2 + d; h <= cy + 2 - d; h++) {
                    put(u1, w, h, CC_YELLOW);
                    put(u2, w, h, CC_YELLOW);
                }
            }
            for (int h = cy - 1; h <= cy + 1; h++) {
                put(cu - half - 1, w, h, CC_YELLOW);
                put(cu + half + 1, w, h, CC_YELLOW);
            }
        }

        private void generate() {
            final int HW = TrainPlan.HALF_WIDTH, U = TrainPlan.BODY_U, W1 = TrainPlan.BODY_W1, WH = TrainPlan.WALL_H, NH = TrainPlan.NAVE_H;
            final int WMIN = TrainPlan.W_MIN, WMAX = TrainPlan.W_MAX;
            final Block TINT = vb("tinted_glass"), FROG = vb("ochre_froglight");
            // 1. 空にする
            box(-HW, HW, WMIN, WMAX, 0, 12, Blocks.AIR);
            // 2. 土台と地面
            BlockState dirt = Blocks.DIRT.defaultBlockState();
            for (int w = WMIN; w <= WMAX; w++)
                for (int u = -HW; u <= HW; u++)
                    for (int h = -6; h <= -2; h++)
                        put(u, w, h, dirt, true);
            box(-HW, HW, WMIN, WMAX, -1, -1, Blocks.GRASS_BLOCK);
            // 前庭: 黒と黄色の縞の参道
            for (int w = WMIN; w < 0; w++)
                for (int u = -3; u <= 3; u++)
                    put(u, w, -1, (u == -3 || u == 3 || (w & 3) == 0) ? CC_YELLOW : CC_BLACK);
            // 3. 床: 黒いゴムの床に、黄色いライン(翼は4マスごとの横線と、壁ぎわの線)
            for (int w = 0; w <= W1; w++)
                for (int u = -U; u <= U; u++) {
                    boolean line = (w % 8 == 0) || u == -U + 1 || u == U - 1;
                    put(u, w, -1, line ? CC_YELLOW : ((u + w) & 1) == 0 ? CC_BLACK : Blocks.POLISHED_BLACKSTONE);
                }
            // 中央の坂路ダッシュ: 3レーン(芝)と黄色の白線、スタートとゴールのライン
            for (int w = 9; w <= 43; w++) {
                for (int u = -5; u <= 5; u++)
                    put(u, w, -1, ModBlocks.TRACK_TURF.get().defaultBlockState(), false);
                for (int u : new int[] { -6, -2, 2, 6 })
                    put(u, w, -1, CC_YELLOW);
            }
            for (int u = -6; u <= 6; u++) {
                put(u, 10, -1, CC_YELLOW);
                put(u, 42, -1, ((u & 1) == 0) ? CC_BLACK : CC_YELLOW);
            }
            // 4. 外壁(黒いコンクリート+黄色い柱・帯)・入口・窓
            for (int h = 0; h < WH; h++) {
                for (int u = -U; u <= U; u++) {
                    put(u, 0, h, CC_BLACK);
                    put(u, W1, h, CC_BLACK);
                }
                for (int w = 0; w <= W1; w++) {
                    put(-U, w, h, CC_BLACK);
                    put(U, w, h, CC_BLACK);
                }
            }
            for (int h = 0; h < WH; h++) {
                for (int w = 0; w <= W1; w += 4) {
                    put(-U, w, h, CC_YELLOW);
                    put(U, w, h, CC_YELLOW);
                }
                for (int u = -U; u <= U; u += 4) {
                    put(u, 0, h, CC_YELLOW);
                    put(u, W1, h, CC_YELLOW);
                }
            }
            // 壁の上の黄色い帯
            for (int u = -U; u <= U; u++) {
                put(u, 0, WH - 1, CC_YELLOW);
                put(u, W1, WH - 1, CC_YELLOW);
            }
            for (int w = 0; w <= W1; w++) {
                put(-U, w, WH - 1, CC_YELLOW);
                put(U, w, WH - 1, CC_YELLOW);
            }
            // 窓: 低いところは「鏡」(色つきガラス)、高いところは明かり取りの窓
            for (int w = 1; w < W1; w++) {
                if (w % 4 == 0) continue;
                for (int h = 1; h <= 2; h++) {
                    put(-U, w, h, TINT);
                    put(U, w, h, TINT);
                }
                pane(-U, w, 3);
                pane(U, w, 3);
                pane(-U, w, 4);
                pane(U, w, 4);
            }
            for (int u = -U + 1; u < U; u++) {
                if ((u + U) % 4 == 0) continue;
                for (int h = 1; h <= 2; h++) put(u, W1, h, TINT);
                pane(u, W1, 3);
                pane(u, W1, 4);
                if (Math.abs(u) > 3) {
                    for (int h = 1; h <= 2; h++) put(u, 0, h, TINT);
                    pane(u, 0, 3);
                    pane(u, 0, 4);
                }
            }
            // 入口: 幅7・高さ5の大きなアーチ(黄色)
            box(-3, 3, 0, 0, 0, 4, Blocks.AIR);
            for (int u = -3; u <= 3; u++)
                put(u, 0, 5, CC_YELLOW);
            for (int h = 0; h <= 4; h++) {
                put(-3, 0, h, CC_YELLOW);
                put(3, 0, h, CC_YELLOW);
            }
            // 5. 中央の大ホール: 仕切りの柱(黒+黄)と、高い窓(クリアストーリー)
            for (int w = 0; w <= W1; w += 4) {
                for (int h = 0; h <= NH - 1; h++) {
                    put(-8, w, h, (h % 3 == 2) ? CC_YELLOW : CC_BLACK);
                    put(8, w, h, (h % 3 == 2) ? CC_YELLOW : CC_BLACK);
                }
            }
            for (int w = 1; w < W1; w++) {
                if (w % 4 == 0) continue;
                put(-8, w, WH, CC_YELLOW);
                put(8, w, WH, CC_YELLOW);
                for (int h = WH + 1; h <= NH - 1; h++) {
                    pane(-8, w, h);
                    pane(8, w, h);
                }
            }
            // 6. 屋根
            //   翼: 黒い屋根(縁は黄色)
            for (int w = -1; w <= W1 + 1; w++) {
                for (int u = -U - 1; u <= -9; u++)
                    put(u, w, WH, CC_BLACK);
                for (int u = 9; u <= U + 1; u++)
                    put(u, w, WH, CC_BLACK);
                put(-U - 1, w, WH + 1, CC_YELLOW);
                put(U + 1, w, WH + 1, CC_YELLOW);
            }
            for (int u = -U - 1; u <= -9; u++) {
                put(u, -1, WH + 1, CC_YELLOW);
                put(u, W1 + 1, WH + 1, CC_YELLOW);
            }
            for (int u = 9; u <= U + 1; u++) {
                put(u, -1, WH + 1, CC_YELLOW);
                put(u, W1 + 1, WH + 1, CC_YELLOW);
            }
            //   大ホール: ガラスと、あたたかい色の明かりの天井
            for (int w = -1; w <= W1 + 1; w++)
                for (int u = -8; u <= 8; u++)
                    put(u, w, NH, ((u + w) % 4 == 0 && Math.abs(u) < 8 && w >= 0 && w <= W1) ? FROG : Blocks.GLASS);
            for (int u = -8; u <= 8; u++) {
                put(u, -1, NH, CC_BLACK);
                put(u, W1 + 1, NH, CC_BLACK);
            }
            // 大ホールの妻壁(手前と奥): 黒い壁と窓。手前には大きなバーベルの看板
            for (int h = WH; h <= NH - 1; h++)
                for (int u = -8; u <= 8; u++)
                    for (int w : new int[] { 0, W1 }) {
                        if (h >= WH + 1 && h <= NH - 1 && u > -7 && u < 7 && (u & 1) != 0 && w == W1) pane(u, w, h);
                        else put(u, w, h, CC_BLACK);
                    }
            barbellSign(0, 0, WH + 1, 4);   // 手前の壁(外から見える)
            // 7. 内装: 明かり(翼は吊りランタン)
            for (int w = 2; w < W1; w += 4)
                for (int u : new int[] { -12, 12 })
                    lantern(u, w, WH - 1, true);
            // 受付(入口を入ってすぐ): 黒いカウンターと、金の飾り
            for (int u = -4; u <= 4; u++) {
                put(u, 8, 0, CC_BLACK);
                put(u, 8, 1, (u & 1) == 0 ? CC_YELLOW : CC_BLACK);
            }
            put(-4, 8, 1, Blocks.GOLD_BLOCK);
            put(4, 8, 1, Blocks.GOLD_BLOCK);
            for (int u : new int[] { -4, 4 })
                lantern(u, 8, 2, false);
            put(0, 8, 0, Blocks.AIR);
            put(0, 8, 1, Blocks.AIR);
            // 奥の壁: 大きなバーベル(金とプレート)
            barbellSign(0, W1 - 1, 5, 5);
            // 8. ジムの器具(台やレーンをふさがない所だけに置く)
            //   東(調教師の棟): 壁ぎわのダンベルラックと、ランニングマシン
            for (int w = 4; w <= 40; w += 4)
                dumbbellRack(U - 1, w, w + 2);
            for (int w = 3; w <= 30; w += 5)
                treadmill(11, w);
            //   西(騎手の棟): スクワットラックとベンチプレス
            for (int w = 4; w <= 28; w += 6)
                powerRack(-10, w);
            for (int w = 7; w <= 25; w += 6)
                benchPress(-10, w);
            //   壁ぎわの鏡の前に、ダンベルラック(西)
            for (int w = 4; w <= 40; w += 4)
                dumbbellRack(-U + 1, w, w + 2);
            // 9. 台(専用ブロック)と、足もとの色つきの床
            for (TrainPlan.Station st : TrainPlan.stations()) {
                put(st.u, st.w, -1, padOf(st.kind).defaultBlockState(), false);
                BlockState bs = ModBlocks.TRAIN_STATION.get().defaultBlockState()
                        .setValue(TrainStationBlock.KIND, st.kind.ordinal()).setValue(TrainStationBlock.FACING, facing(st));
                put(st.u, st.w, st.h, bs, false);
            }
            // 10. 前庭の飾り: 黄色い柱と黒い旗竿(+ランタン)
            for (int u : new int[] { -5, 5 }) {
                put(u, -2, 0, CC_YELLOW);
                for (int h = 1; h <= 4; h++)
                    put(u, -2, h, CC_BLACK);
                lantern(u, -2, 5, false);
            }
        }

        private Direction facing(TrainPlan.Station st) {
            switch (st.kind) {
                case SPRINT_START: case SPRINT_GOAL: case DESK: return dir(0, -1);
                case GATE: case RHYTHM: case MASH: case POST: return dir(1, 0);
                default: return dir(-1, 0);
            }
        }
    }
}
