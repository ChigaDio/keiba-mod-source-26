package com.keiba.mc.world;

import com.keiba.core.*;
import com.keiba.mc.block.ModBlocks;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.entity.ModEntities;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.properties.WallSide;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.*;
import java.util.function.Consumer;

/**
 * 競馬場をワールドに生成する。大きな構造物なので、配置リストを作ってから tick ごとに時間予算の範囲で少しずつ置く。
 * 地面は venue.origin の高さで平らにならす(下3ブロックを土で埋め、上4ブロックを空気にする)。
 * 芝/ダートのコース面・ラチ・ゴール板・スタンド・券売所・パドック・厩舎を作り、場内スタッフ(VenueStaff)を置き、Venue.spots
 * に記録する。
 * 見た目は実在の競馬場に寄せる: 白いラチ、ハロン棒、ガラス張りの多層スタンドと庇、券売場、楕円のパドックと並木、
 * 切妻屋根の厩舎、内馬場の池と大型ビジョン、遊歩道と花壇。木材・葉・花は燃えるが、火は Protection が着いた瞬間に消す。
 * UNVERIFIED: コンパイル・実機確認はこの環境では未実施。
 */
public final class TrackBuilder {
    private TrackBuilder() {
    }

    private static final Deque<Job> JOBS = new ArrayDeque<>();
    private static final long BUDGET_NS = 12_000_000L; // 1tick あたり 12ms まで
    /** コース上空の片付け: コース面からこの高さ(ブロック)まで、砂・砂利・木・山などをすべて消す。落下ブロックが後から降ってこないように。 */
    private static final int CLEAR_UP = 300;
    /** 地下競馬場: ワールドの最下層(岩盤の上)から、コース面までの高さ。岩盤は最大で下から5段。 */
    private static final int UG_FLOOR_ABOVE_MIN = 9;
    /** 地下競馬場: 空洞の高さ(コース面から天井まで)。スタンドの屋根より十分に高く。 */
    private static final int UG_CAVE_HEIGHT = 44;
    /** ラチの上に置く灯りの間隔(ラチ沿いのブロック数)。 */
    private static final int RAIL_LIGHT_EVERY = 8;

    public static boolean busy() {
        return !JOBS.isEmpty();
    }

    /** この競馬場は、いま生成の最中(順番待ちを含む)か。生成は数分かけて段階的に進み、位置や施設の記録は最初から入るため、建ち終わったかの判定に使う。 */
    public static boolean isBuilding(Venue v) {
        if (v == null)
            return false;
        for (Job j : JOBS)
            if (j.v == v || (j.v != null && j.v.id != null && j.v.id.equals(v.id)))
                return true;
        return false;
    }

    private static final class Op {
        final long pos;
        final BlockState st;

        Op(long p, BlockState s) {
            pos = p;
            st = s;
        }
    }

    private static final class Job {
        ServerLevel lv;
        Venue v;
        BlockPos base;
        Consumer<String> say;
        Runnable onDone;
        final List<Op> ops = new ArrayList<>();
        final List<Runnable> tasks = new ArrayList<>();
        Map<Long, BlockState> layer = new LinkedHashMap<>();
        int next;
        int lastPct = -1;
        double mpb;
        /** 列(x,z)ごとに、こちらが置いた一番高いブロックの y。後で、その上に残る自然ブロックを片付ける起点になる。 */
        final Map<Long, Integer> colTop = new HashMap<>();
        /** 列(x,z)ごとに、こちらが置いた一番低いブロックの y。空中に建てるときは、その下を石で埋める起点になる。 */
        final Map<Long, Integer> colBottom = new HashMap<>();
        long[] fillKeys;
        int fillIdx, fillCount;
        boolean fillAnnounced;
        long[] clearKeys;
        int clearIdx;
        /** コースの外側の輪: 列と、外側へ何ブロック目か(1〜)。上空の片付けと、流体の堰き止めに使う。 */
        long[] ringKeys;
        int[] ringDist;
        int ringIdx;
        int damCount, ringCleared;
        boolean ringDone;
        Purge purge;
        /** 内馬場のくり抜き(コースの内側の上空を片付ける)の作業状態 */
        boolean hollowDone;
        /** 置いた列のあいだの取り残し(広場の縦の筋・コーナーのすき間)を片付ける作業の状態 */
        long[] gapKeys;
        int gapIdx, gapCleared;
        boolean gapDone;
        /** 仕上げの片付け(全部置いたあと、範囲全体の上空を必ず片付ける)の状態 */
        boolean postDone, postAnnounced;
        int px0, pz0, pw, ph;
        long pIdx, pCells, pCleared;
        int hx0, hz0, hw, hh, hHead, hTail;
        java.util.BitSet hSeen;
        int[] hQueue;
        int hCleared;
        /** 地下競馬場か(世界の最下層に空洞を掘って建て、見た目を黒系・マグマ系に置き換える)。 */
        boolean ug;
        /** カスタム競馬場か(東京と同じ形で、内馬場が湖。桜・島・橋・あずまや・灯台などの景色を作る)。 */
        boolean custom;
        /** コース面から上を片付ける高さ。地上は CLEAR_UP、地下は空洞の高さ。 */
        int clearUp = CLEAR_UP;

        void put(int x, int y, int z, BlockState s) {
            layer.put(new BlockPos(x, y, z).asLong(), s);
            long ck = (((long) x) << 32) | (z & 0xFFFFFFFFL);
            colTop.merge(ck, y, Math::max);
            colBottom.merge(ck, y, Math::min);
        }

        /** 置かないが、上空だけは片付けたい列(広場の隙間など)。 */
        void clearOnly(int x, int z) {
            colTop.merge((((long) x) << 32) | (z & 0xFFFFFFFFL), base.getY(), Math::max);
        }

        void commit() {
            if (ug) {
                for (Map.Entry<Long, BlockState> e : layer.entrySet()) {
                    BlockState t = UndergroundStyle.theme(e.getValue());
                    if (t != e.getValue())
                        e.setValue(t);
                }
            }
            // 柵・壁は隣とつながるように向きを設定する(setBlock は隣接更新をしないため)
            for (Map.Entry<Long, BlockState> e : layer.entrySet()) {
                BlockState s = e.getValue();
                if (!(s.getBlock() instanceof WallBlock))
                    continue;
                BlockPos p = BlockPos.of(e.getKey());
                e.setValue(s.setValue(BlockStateProperties.NORTH_WALL, wallAt(p.north()) ? WallSide.LOW : WallSide.NONE)
                        .setValue(BlockStateProperties.SOUTH_WALL, wallAt(p.south()) ? WallSide.LOW : WallSide.NONE)
                        .setValue(BlockStateProperties.EAST_WALL, wallAt(p.east()) ? WallSide.LOW : WallSide.NONE)
                        .setValue(BlockStateProperties.WEST_WALL, wallAt(p.west()) ? WallSide.LOW : WallSide.NONE));
            }
            for (Map.Entry<Long, BlockState> e : layer.entrySet()) {
                BlockState s = e.getValue();
                if (!(s.getBlock() instanceof FenceBlock))
                    continue;
                BlockPos p = BlockPos.of(e.getKey());
                e.setValue(s.setValue(BlockStateProperties.NORTH, fenceAt(p.north()))
                        .setValue(BlockStateProperties.SOUTH, fenceAt(p.south()))
                        .setValue(BlockStateProperties.EAST, fenceAt(p.east()))
                        .setValue(BlockStateProperties.WEST, fenceAt(p.west())));
            }
            List<Map.Entry<Long, BlockState>> l = new ArrayList<>(layer.entrySet());
            l.sort(Comparator.comparingLong((Map.Entry<Long, BlockState> e) -> {
                BlockPos p = BlockPos.of(e.getKey());
                return (((long) (p.getX() >> 4)) << 32) ^ ((p.getZ() >> 4) & 0xFFFFFFFFL);
            }));
            for (Map.Entry<Long, BlockState> e : l)
                ops.add(new Op(e.getKey(), e.getValue()));
            layer = new LinkedHashMap<>();
        }

        private boolean wallAt(BlockPos p) {
            BlockState n = layer.get(p.asLong());
            return n != null && (n.getBlock() instanceof WallBlock || n.getBlock() instanceof FenceGateBlock);
        }

        private boolean fenceAt(BlockPos p) {
            BlockState n = layer.get(p.asLong());
            return n != null && (n.getBlock() instanceof FenceBlock || n.getBlock() instanceof FenceGateBlock);
        }

        /** ローカルのブロック座標 (bx,bz) の、地面から dy の高さに置く。 */
        void lput(int bx, int bz, int dy, BlockState s) {
            BlockPos p = lp(bx, bz, 0);
            put(p.getX(), base.getY() + dy, p.getZ(), s);
        }

        /** UiBlock の正面を、ローカル(bx,bzFrom)から(bx,bzTo)へ向く世界の向きにする。 */
        BlockState facing(BlockState s, int bx, int bzFrom, int bzTo) {
            BlockPos a = lp(bx, bzFrom, 0), b = lp(bx, bzTo, 0);
            int ddx = b.getX() - a.getX(), ddz = b.getZ() - a.getZ();
            // Direction#getNearest は 1.21.2 で getApproximateNearest に改名・形も変わったので、自前で水平4方向を決める
            net.minecraft.core.Direction dir = Math.abs(ddx) >= Math.abs(ddz)
                    ? (ddx >= 0 ? net.minecraft.core.Direction.EAST : net.minecraft.core.Direction.WEST)
                    : (ddz >= 0 ? net.minecraft.core.Direction.SOUTH : net.minecraft.core.Direction.NORTH);
            if (ddx == 0 && ddz == 0)
                dir = net.minecraft.core.Direction.NORTH;
            if (dir.getAxis().isHorizontal() && s.hasProperty(com.keiba.mc.block.UiBlock.FACING))
                return s.setValue(com.keiba.mc.block.UiBlock.FACING, dir);
            return s;
        }

        BlockPos lp(double bx, double bz, int dy) {
            double[] w = VenueGeometry.toWorld(v, bx * mpb, bz * mpb);
            return new BlockPos((int) Math.floor(w[0]), base.getY() + dy, (int) Math.floor(w[1]));
        }
    }

    // ------------------------------------------------------------------ 公開API

    /** 競馬場を生成する。origin の y は「コース面のブロック」の高さ。 */
    public static void generate(ServerLevel lv, Venue v, BlockPos base, int rotationQuarter, Consumer<String> say,
            Runnable onDone) {
        VisionService.clear(lv, v); // 作り直すときは古いビジョンの表示を消す
        boolean ug = Underground.isVenue(v);
        if (ug) // 地下競馬場: プレイヤーの高さではなく、ワールドのいちばん下(岩盤のすぐ上)から建てる
            base = new BlockPos(base.getX(), lv.getMinY() + UG_FLOOR_ABOVE_MIN, base.getZ());
        v.origin = new int[] { base.getX(), base.getY(), base.getZ() };
        v.dimension = lv.dimension().identifier().toString();
        v.rotationQuarter = ((rotationQuarter % 4) + 4) % 4;
        Job j = new Job();
        j.lv = lv;
        j.v = v;
        j.base = base;
        j.say = say;
        j.onDone = onDone;
        j.mpb = VenueGeometry.metersPerBlock();
        if (ug) {
            j.ug = true;
            j.clearUp = UG_CAVE_HEIGHT;
        }
        j.custom = !ug && com.keiba.core.CustomRaces.isVenue(v);
        plan(j);
        JOBS.add(j);
        Protection.invalidate(); // 建て始めた時点から保護範囲に入れる(出来上がりを待たない)
        say.accept("§6[競馬場] §f" + v.name + " の生成を開始します(配置 " + j.ops.size() + " ブロック)。完了まで数分かかります。");
    }

    /** 生成の最中と、終わって2分間、範囲内の落ちているアイテムと落下ブロックを消す。 */
    private static final class Purge {
        final ServerLevel lv;
        final net.minecraft.world.phys.AABB box;
        long until = Long.MAX_VALUE;

        Purge(ServerLevel lv, net.minecraft.world.phys.AABB box) {
            this.lv = lv;
            this.box = box;
        }
    }

    private static final List<Purge> PURGES = new ArrayList<>();
    private static int purgeTick;

    private static void tickPurges() {
        if (PURGES.isEmpty() || ++purgeTick % 20 != 0)
            return;
        long now = System.currentTimeMillis();
        for (Iterator<Purge> it = PURGES.iterator(); it.hasNext();) {
            Purge p = it.next();
            if (now > p.until) {
                it.remove();
                continue;
            }
            for (net.minecraft.world.entity.item.ItemEntity e : p.lv
                    .getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, p.box))
                e.discard();
            for (net.minecraft.world.entity.item.FallingBlockEntity e : p.lv
                    .getEntitiesOfClass(net.minecraft.world.entity.item.FallingBlockEntity.class, p.box))
                e.discard();
        }
    }

    public static void tickJobs(MinecraftServer server) {
        tickPurges();
        Job j = JOBS.peek();
        if (j == null)
            return;
        long t0 = System.nanoTime();
        if (!preClear(j, t0))
            return; // 置く前の上空の片付けが次の tick に続く
        while (j.next < j.ops.size() && System.nanoTime() - t0 < BUDGET_NS) {
            Op o = j.ops.get(j.next++);
            j.lv.setBlock(BlockPos.of(o.pos), o.st, Block.UPDATE_CLIENTS);
        }
        int pct = j.ops.isEmpty() ? 100 : (int) (100L * j.next / j.ops.size());
        if (pct / 10 != j.lastPct / 10) {
            j.lastPct = pct;
            j.say.accept("§7[競馬場] 生成中 " + pct + "%");
        }
        if (j.next >= j.ops.size() && !postClear(j, t0))
            return; // 仕上げの片付けが次の tick に続く
        if (j.next >= j.ops.size()) {
            JOBS.poll();
            if (j.purge != null)
                j.purge.until = System.currentTimeMillis() + 120_000L; // 終わったあとも2分は、遅れて落ちるアイテムを消す
            for (Runnable r : j.tasks) {
                try {
                    r.run();
                } catch (RuntimeException e) {
                    j.say.accept("§c[競馬場] 後処理に失敗: " + e);
                }
            }
            KeibaServer k = KeibaServer.get();
            if (k != null)
                k.data().saveVenue(j.v);
            j.say.accept("§a[競馬場] " + j.v.name + " の生成が完了しました。");
            if (j.onDone != null)
                j.onDone.run();
        }
    }

    // ------------------------------------------------------------------ 計画

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState SOIL = Blocks.DIRT.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState RAIL = Blocks.BIRCH_FENCE.defaultBlockState(); // 白いラチ
    /**
     * 26.x では色違いのブロック(コンクリート・羊毛・色付きガラス等)が「色コレクション」にまとまり、
     * Blocks.WHITE_CONCRETE のような個別の定数は無くなった。登録名で引けば版が変わっても動く。
     */
    private static BlockState vb(String id) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK
                .getValue(net.minecraft.resources.Identifier.fromNamespaceAndPath("minecraft", id)).defaultBlockState();
    }

    private static final BlockState WHITE = vb("white_concrete");
    private static final BlockState GRAY = vb("light_gray_concrete");
    private static final BlockState GLASS = vb("light_gray_stained_glass");
    private static final BlockState RED_CONCRETE = vb("red_concrete");
    private static final BlockState RED_WOOL = vb("red_wool");
    private static final BlockState WHITE_WOOL = vb("white_wool");
    private static final BlockState DARK_GRAY_CONCRETE = vb("gray_concrete");
    private static final BlockState BLACK_CONCRETE = vb("black_concrete");
    private static final BlockState PAVING = Blocks.POLISHED_ANDESITE.defaultBlockState();
    private static final BlockState LAMP = Blocks.SEA_LANTERN.defaultBlockState();
    private static final BlockState RAIL_LAMP = Blocks.LANTERN.defaultBlockState(); // ラチの上の灯り
    private static final BlockState LEAVES = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT,
            true);
    private static final BlockState[] FLOWERS = {
            Blocks.POPPY.defaultBlockState(), Blocks.DANDELION.defaultBlockState(),
            Blocks.RED_TULIP.defaultBlockState(),
            Blocks.WHITE_TULIP.defaultBlockState(), Blocks.CORNFLOWER.defaultBlockState(),
            Blocks.OXEYE_DAISY.defaultBlockState(),
            Blocks.ALLIUM.defaultBlockState(), Blocks.AZURE_BLUET.defaultBlockState() };

    private static BlockState stair(net.minecraft.world.level.block.Block b, Direction facing) {
        return b.defaultBlockState().setValue(StairBlock.FACING, facing);
    }

    private static void plan(Job j) {
        Venue v = j.v;
        int by = j.base.getY();
        Random rnd = new Random(v.name == null ? 1L : v.name.hashCode());
        BlockState turf = ModBlocks.TRACK_TURF.get().defaultBlockState(),
                dirt = ModBlocks.TRACK_DIRT.get().defaultBlockState();
        if (j.ug) { // ターフは黒曜石、ダートは玄武岩(滑らか)
            turf = Blocks.OBSIDIAN.defaultBlockState();
            Block sb = UndergroundStyle.named("smooth_basalt");
            dirt = (sb == null ? Blocks.BLACKSTONE : sb).defaultBlockState();
        }
        BlockState soil = SOIL;

        // 1) コース面(整地+舗装)
        Set<Long> trackCols = new HashSet<>();
        for (Map.Entry<Enums.Surface, CourseLayout> me : v.courses.entrySet()) {
            Enums.Surface s = me.getKey();
            CourseLayout c = me.getValue();
            double[] sh = VenueGeometry.shift(v, s);
            double step = j.mpb * 0.5;
            BlockState top = s == Enums.Surface.TURF ? turf : dirt;
            for (double u = 0; u < c.loopLength(); u += step) {
                for (double lane = 0; lane <= c.width; lane += step) {
                    BlockPos p = pointPos(j, c, sh, u, lane);
                    if (trackCols.add(new BlockPos(p.getX(), 0, p.getZ()).asLong()))
                        column(j, p.getX(), p.getZ(), top, soil);
                }
            }
        }
        j.commit();
        // 2) 白いラチ(内側・外側)、ハロン棒(残り200mごと)、ゴール板
        Set<Long> railCols = new HashSet<>();
        for (Map.Entry<Enums.Surface, CourseLayout> me : v.courses.entrySet()) {
            CourseLayout c = me.getValue();
            double[] sh = VenueGeometry.shift(v, me.getKey());
            double step = j.mpb * 0.5;
            int innerCnt = 0, outerCnt = 0;
            for (double u = 0; u < c.loopLength(); u += step) {
                for (double lane : new double[] { -j.mpb, c.width + j.mpb }) {
                    BlockPos p = pointPos(j, c, sh, u, lane);
                    long k = new BlockPos(p.getX(), 0, p.getZ()).asLong();
                    if (trackCols.contains(k) || !railCols.add(k))
                        continue;
                    j.put(p.getX(), by, p.getZ(), soil);
                    j.put(p.getX(), by + 1, p.getZ(), RAIL);
                    // 夜でも見やすいように、ラチの上に一定間隔で灯り(ランタン)を置く。内ラチと外ラチは別々に数える
                    int cnt = lane < 0 ? ++innerCnt : ++outerCnt;
                    int every = j.ug ? 2 : RAIL_LIGHT_EVERY; // 地下はもっと細かく灯す
                    j.put(p.getX(), by + 2, p.getZ(), cnt % every == 0 ? RAIL_LAMP : AIR);
                    if (j.ug && cnt % every == 0) // 見えない明かり(光源ブロック)で、コース全体を明るくする
                        j.put(p.getX(), by + 5, p.getZ(), Blocks.LIGHT.defaultBlockState());
                }
            }
            // ハロン棒: ゴールまで残り 200m,400m,... 。1000m の倍数は赤、それ以外は白。
            // 実際の競馬場と同じく、内ラチの内側(内馬場側)に立てる。外側はスタンド・観客の場所なので空ける。
            double L = c.loopLength();
            for (int m = 200; m < L; m += 200) {
                double u = (((c.finishU() - m) % L) + L) % L;
                BlockPos p = markerPos(j, c, sh, u, trackCols, railCols);
                if (p == null)
                    continue;
                j.put(p.getX(), by, p.getZ(), soil);
                for (int y = 1; y <= 3; y++)
                    j.put(p.getX(), by + y, p.getZ(), Blocks.QUARTZ_PILLAR.defaultBlockState());
                j.put(p.getX(), by + 4, p.getZ(), m % 1000 == 0 ? RED_CONCRETE : WHITE);
            }
            // ゴール板: 白い支柱+赤い頭
            // これも内ラチの内側(内馬場側)。スタンド側にあると観客席の前に一本だけ塔が立って見えてしまう。
            BlockPos g = markerPos(j, c, sh, c.finishU(), trackCols, railCols);
            if (g == null)
                g = pointPos(j, c, sh, c.finishU(), c.width + 2.5 * j.mpb);
            j.put(g.getX(), by, g.getZ(), soil);
            for (int y = 1; y <= 5; y++)
                j.put(g.getX(), by + y, g.getZ(), Blocks.QUARTZ_PILLAR.defaultBlockState());
            j.put(g.getX(), by + 6, g.getZ(), RED_CONCRETE);
            j.put(g.getX(), by + 7, g.getZ(), Blocks.GOLD_BLOCK.defaultBlockState());
        }
        j.commit();

        // 3) 施設: 主コース(芝があれば芝)の本馬場側に建てる
        CourseLayout main = v.has(Enums.Surface.TURF) ? v.course(Enums.Surface.TURF)
                : v.courses.values().iterator().next();
        int scale = 2;
        VenueTemplates.Template tpl = VenueTemplates.get(v.templateId);
        if (tpl != null)
            scale = tpl.scale;
        double o = main.clockwise ? -1 : 1; // 外側の向き(ローカル z)
        double[] shMain = VenueGeometry.shift(v, main.surface);
        int oz = (int) o;
        int[] standInfo = standGeometry(j, main, shMain, scale);
        int cx = standInfo[0], bz0 = standInfo[1], R = standInfo[2], len = standInfo[3], K = standInfo[4];
        int H = K + 1, RB = standBack(R);
        // スタンド裏の遊歩道の手前端。スタンドの裏に入口の大階段(奥行き H-1)が出るので、その先に遊歩道を置く
        int pd0 = RB + H + 2;
        int PD = pd0 + 19; // パドックの中心の奥行き
        int mx0 = motelX0(cx, len, scale), mmid = mx0 + 12;

        // 3a) 敷地を整地して芝生に(スタンドの裏〜パドック〜厩舎の手前)。後の施設がその上に重なる。
        int gx0 = cx - len / 2 - 8, gx1 = mx0 + 28;
        for (int x = gx0; x <= gx1; x++)
            for (int d = R + 1; d <= PD + 30; d++) { // スタンドの裏(階段の置き場)から芝生にならす
                int bz = bz0 + oz * d;
                j.lput(x, bz, -2, SOIL);
                j.lput(x, bz, -1, SOIL);
                j.lput(x, bz, 0, GRASS);
                for (int y = 1; y <= 7; y++)
                    j.lput(x, bz, y, AIR);
            }
        // 広場の外接(隙間の列も含む)の上空を、建てる前に片付ける。木・山・張り出した葉が、広場のどこにも残らないように
        for (int x = gx0 - 4; x <= gx1 + 4; x++)
            for (int d = -1; d <= PD + 34; d++) {
                BlockPos cp = j.lp(x, bz0 + oz * d, 0);
                j.clearOnly(cp.getX(), cp.getZ());
            }
        // 遊歩道: スタンド裏を横断、券売場の裏口からつなぎ、スタンド中央からパドックへ
        for (int x = cx - len / 2 - 2; x <= mx0 + 26; x++)
            for (int d = pd0; d <= pd0 + 2; d++)
                j.lput(x, bz0 + oz * d, 0, PAVING);
        // スタンドの入口(大階段)から遊歩道までの舗装
        for (int[] en : entrances(cx, len))
            for (int x = en[0] - en[1]; x <= en[0] + en[1]; x++)
                for (int d = RB + H; d < pd0; d++)
                    j.lput(x, bz0 + oz * d, 0, PAVING);
        int hallMid = mmid;
        for (int x = hallMid - 1; x <= hallMid + 1; x++) // モーテルの裏口から遊歩道へ
            for (int d = MOTEL_DEPTH + 1; d < pd0; d++)
                j.lput(x, bz0 + oz * d, 0, PAVING);
        for (int x = cx - 2; x <= cx + 2; x++)
            for (int d = pd0 + 3; d <= PD - 11; d++)
                j.lput(x, bz0 + oz * d, 0, PAVING);
        j.commit();

        // 3b) スタンド(ダートが別ループなら、そちらにも小さなスタンド)
        stand(j, main, shMain, scale, "stand");
        for (Map.Entry<Enums.Surface, CourseLayout> me : v.courses.entrySet()) {
            if (me.getKey() == main.surface)
                continue;
            if (VenueGeometry.isNested(v, me.getKey()))
                continue; // 芝の内側にあるダートは、同じスタンドから見える
            stand(j, me.getValue(), VenueGeometry.shift(v, me.getKey()), Math.max(1, scale - 1), "stand_dirt");
        }
        ticketHall(j, cx, bz0, oz, R, scale, len);
        link(j, bz0, oz, cx, len, R, K, mx0);
        crossing(j, main, shMain, (main.finishU() - (len / 5) * j.mpb));
        // モーテルの前からも、コースを横切って内馬場(芝)へ出られるように(外ラチ・内ラチの通用門)。直線でない場所では作られない
        crossing(j, main, shMain, (main.finishU() - (len / 5) * j.mpb) + (mmid - cx) * j.mpb);
        paddock(j, cx, bz0 + oz * PD, oz, rnd);
        BlockPos stableAnchor = j.lp(cx - 10, bz0 + oz * (PD + 24), 0);
        stable(j, stableAnchor, oz);
        // パドック(厩舎側の出入口)から厩舎の手前の通路までの道(幅3)。ワールド軸のL字でつなぐ
        BlockPos pFrom = j.lp(cx, bz0 + oz * (PD + 11), 0);
        BlockPos pTo = new BlockPos(stableAnchor.getX() + 10, by, stableAnchor.getZ() + (oz > 0 ? -2 : 6));
        path(j, pFrom, pTo);
        j.commit();

        // 3c) 景観: 遊歩道の並木と花壇、内馬場の池・大型ビジョン
        for (int x = cx - len / 2 + 2; x <= mx0 + 24; x += 9) {
            if (Math.abs(x - cx) <= 4 || Math.abs(x - hallMid) <= 3)
                continue;
            if (j.ug)
                ugLamp(j, x, bz0 + oz * (pd0 + 5)); // 地下には木も花も無い。かわりに灯り
            else
                tree(j, x, bz0 + oz * (pd0 + 5), rnd);
        }
        for (int x = cx - len / 2 + 6; x <= mx0 + 20; x += 9) {
            if (Math.abs(x - cx) <= 4 || Math.abs(x - hallMid) <= 3)
                continue;
            if (!j.ug)
                flowerBed(j, x - 1, bz0 + oz * (pd0 + 4), 3, 2, rnd);
        }
        double dirtInset = 0; // 芝の内側にダートがあるときは、ダートの内ラチのさらに内側へビジョンを置く
        for (Enums.Surface sf : v.courses.keySet())
            if (sf != main.surface && VenueGeometry.isNested(v, sf))
                dirtInset = Math.max(dirtInset, Math.abs(VenueGeometry.shift(v, sf)[1]));
        infield(j, main, shMain, o, oz, rnd, dirtInset);
        j.commit();

        // 4) 基準点の記録
        BlockPos goal = pointPos(j, main, shMain, main.finishU(), main.width + 3 * j.mpb);
        v.spots.put("goal", new int[] { goal.getX(), by + 1, goal.getZ() });
        BlockPos pad = j.lp(cx, bz0 + oz * PD, 1);
        v.spots.put("paddock", new int[] { pad.getX(), pad.getY(), pad.getZ() });
        v.spots.put("stable", new int[] { stableAnchor.getX(), by + 1, stableAnchor.getZ() });
        // 俯瞰: 内馬場の中央(ローカル座標で、前直線の中央・半径の位置)の高所
        double[] mc = main.center();
        double[] cw = VenueGeometry.toWorld(v, mc[0] + shMain[0], mc[1] + shMain[1]);
        v.spots.put("camera", new int[] { (int) Math.floor(cw[0]), by + (j.ug ? UG_CAVE_HEIGHT - 8 : 55), (int) Math.floor(cw[1]) });
        // 券売所(モーテルのロビー)の中のスタッフ位置(ticketHall と同じ配置: 左端 mx0、中央 mmid)
        putSpot(j, "ticket", j.lp(mmid, bz0 + oz * 5, 1));
        putSpot(j, "npc_reception1", j.lp(mmid - 4, bz0 + oz * 4, 1));
        putSpot(j, "npc_reception2", j.lp(mmid + 4, bz0 + oz * 4, 1));
        putSpot(j, "npc_clerk1", j.lp(mx0 + 2, bz0 + oz * 4, 1));
        putSpot(j, "npc_clerk2", j.lp(mx0 + 22, bz0 + oz * 4, 1));
        putSpot(j, "npc_attendant", j.lp(mmid, bz0 + oz * 7, 1));
        putSpot(j, "npc_trainer", j.lp(cx + 5, bz0 + oz * (PD - 6), 1));
        v.spots.put("npc_stable1", new int[] { stableAnchor.getX() + 4, by + 1, stableAnchor.getZ() + 2 });
        v.spots.put("npc_stable2", new int[] { stableAnchor.getX() + 14, by + 1, stableAnchor.getZ() + 2 });

        // 4b) 地下競馬場: 内馬場のマグマとネザー風の地形、まわりの床、天井の下まで掘る範囲の登録
        if (j.ug) {
            ugCavern(j, main);
            j.commit();
        }
        // 4c) カスタム競馬場: 内馬場いっぱいの湖と、島・橋・鳥居・あずまや・灯台・桜
        if (j.custom) {
            customLake(j, main);
            j.commit();
            putSpot(j, "npc_host", j.lp(mmid + 8, bz0 + oz * 4, 1)); // レース開催受付のスタッフ(券売所の中)
        }

        // 5) 場内スタッフ(受付・店員・厩舎員・調教師・係員)。いなくなったら VenueStaff が定期的に補充する。
        j.tasks.add(() -> {
            Protection.invalidate();
            KeibaServer k = KeibaServer.get();
            if (k != null)
                k.staff().ensure(j.v);
        });
    }


    // ------------------------------------------------------------------ 地下競馬場

    /** 天井の1枚上を石で塞ぐ(掘った空洞に、上の洞窟の水や溶岩が落ちてこないように)。 */
    private static void sealCeiling(Job j, BlockPos.MutableBlockPos mp, int x, int z, int y) {
        if (y > j.lv.getMaxY())
            return;
        mp.set(x, y, z);
        BlockState st = j.lv.getBlockState(mp);
        if (st.isAir() || !st.getFluidState().isEmpty())
            j.lv.setBlock(mp, Blocks.DEEPSLATE.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    /** 地下の灯り柱(黒い石の壁+シュルームライト)。木や花のかわり。 */
    private static void ugLamp(Job j, int bx, int bz) {
        BlockState wall = Blocks.POLISHED_BLACKSTONE_WALL.defaultBlockState();
        j.lput(bx, bz, 0, Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
        j.lput(bx, bz, 1, wall);
        j.lput(bx, bz, 2, wall);
        j.lput(bx, bz, 3, wall);
        j.lput(bx, bz, 4, Blocks.SHROOMLIGHT.defaultBlockState());
    }

    private static int hash2(int x, int z) {
        int h = x * 73856093 ^ z * 19349663;
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        h ^= h >>> 15;
        return h & 0x7fffffff;
    }

    /**
     * 地下競馬場の仕上げ: (1) ターフの内側すべてをマグマ(溶岩)にして、パーリンノイズで盛り上げたネザー風の地形(ネザーラック・玄武岩・
     * ブラックストーン・ソウルサンド・グロウストーン)を作る。スタンドからコースの向こう側が見えるように、高さは低く、コースの近くはさらに低く抑える。
     * (2) 施設とコースのあいだの空き地に、黒い石の床と灯りを敷く(空洞の底)。(3) 空洞を掘る範囲に、置かなかった列も加える。
     */
    private static void ugCavern(Job j, CourseLayout main) {
        int by = j.base.getY();
        double mpb = j.mpb;
        Venue v = j.v;
        // いちばん内側のコース(ダートが芝の内側にあれば、ダート)
        CourseLayout in = main;
        double[] ish = VenueGeometry.shift(v, main.surface);
        for (CourseLayout c : v.courses.values()) {
            double[] sh = VenueGeometry.shift(v, c.surface);
            if (c.geoRadius() < in.geoRadius() || (c != main && VenueGeometry.isNested(v, c.surface))) {
                in = c;
                ish = sh;
            }
        }
        long seed = v.name == null ? 7L : v.name.hashCode() * 31L + 17;
        UndergroundStyle.Perlin big = new UndergroundStyle.Perlin(seed), fine = new UndergroundStyle.Perlin(seed ^ 0x9E3779B9L);
        BlockState lava = Blocks.LAVA.defaultBlockState();
        BlockState netherrack = Blocks.NETHERRACK.defaultBlockState(), blackstone = Blocks.BLACKSTONE.defaultBlockState();
        BlockState basalt = Blocks.BASALT.defaultBlockState(), smooth = Blocks.SMOOTH_BASALT.defaultBlockState();
        BlockState soul = Blocks.SOUL_SAND.defaultBlockState(), glow = Blocks.GLOWSTONE.defaultBlockState(), magma = Blocks.MAGMA_BLOCK.defaultBlockState();
        Set<Long> infield = new HashSet<>();
        int[] visionSpot = v.spots.get("vision");
        double R = in.geoRadius(), S = in.geoStraight(), cz = in.center()[1] + ish[1], x0 = ish[0], x1 = ish[0] + S;
        double margin = 3.0 * mpb;
        int bx0 = (int) Math.floor((x0 - R) / mpb) - 1, bx1 = (int) Math.ceil((x1 + R) / mpb) + 1;
        int bz0 = (int) Math.floor((cz - R) / mpb) - 1, bz1 = (int) Math.ceil((cz + R) / mpb) + 1;
        int lavaCols = 0, landCols = 0;
        for (int bx = bx0; bx <= bx1; bx++)
            for (int bz = bz0; bz <= bz1; bz++) {
                double lx = bx * mpb, lz = bz * mpb;
                double dz = lz - cz, depth; // 内ラチからの内側への深さ[m]
                if (lx >= x0 && lx <= x1)
                    depth = R - Math.abs(dz);
                else
                    depth = R - Math.hypot(lx - (lx < x0 ? x0 : x1), dz);
                if (depth < margin)
                    continue;
                BlockPos wp = j.lp(bx, bz, 0);
                int x = wp.getX(), z = wp.getZ();
                long k = ck(x, z);
                if (j.colBottom.containsKey(k) || !infield.add(k))
                    continue;
                if (visionSpot != null && ((Math.abs(x - visionSpot[0]) <= 13 && Math.abs(z - visionSpot[2]) <= 4)
                        || (Math.abs(x - visionSpot[0]) <= 4 && Math.abs(z - visionSpot[2]) <= 13)))
                    continue; // 大型ビジョンの壁と手前の足場は、地形で埋めない
                double fade = Math.max(0, Math.min(1, (depth / mpb - 3) / 14.0)); // コースの近くは低く、中央に向かって高く
                double n = big.fbm(x / 30.0, z / 30.0, 4);
                double raw = (n - 0.03) * 16;
                int hgt = raw <= 0.6 ? 0 : (int) Math.round(raw * (0.2 + 0.8 * fade));
                hgt = Math.min(hgt, 1 + (int) Math.round(6 * fade));
                if (hgt <= 0) { // マグマの海
                    j.put(x, by - 3, z, blackstone);
                    j.put(x, by - 2, z, lava);
                    j.put(x, by - 1, z, lava);
                    lavaCols++;
                    continue;
                }
                landCols++;
                int top = by - 1 + hgt;
                for (int y = by - 3; y <= top; y++)
                    j.put(x, y, z, netherrack);
                double r = fine.noise(x / 8.0, z / 8.0);
                BlockState cap;
                int hh = hash2(x, z);
                if (hh % 97 == 0 && hgt >= 2)
                    cap = glow;
                else if (hgt <= 1)
                    cap = r > 0.15 ? soul : netherrack;
                else if (hgt >= 5)
                    cap = r > 0 ? smooth : blackstone;
                else
                    cap = r > 0.5 ? magma : r < -0.45 ? blackstone : r > 0.2 ? basalt : netherrack;
                j.put(x, top, z, cap);
                // ときどき、細い玄武岩の柱(ネザーの玄武岩の三角州のように)
                if (fade >= 0.6 && hgt >= 3 && hh % 163 == 1)
                    for (int y = top + 1; y <= Math.min(top + 5, by + 9); y++)
                        j.put(x, y, z, basalt);
            }
        // 施設とコースのまわりの空き地: 黒い石の床+灯り。掘る範囲に入れる
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (Long k : j.colTop.keySet()) {
            int x = (int) (k >> 32), z = (int) k.longValue();
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        int M = 10, floorCols = 0;
        BlockState deepslate = Blocks.DEEPSLATE.defaultBlockState(), shroom = Blocks.SHROOMLIGHT.defaultBlockState();
        for (int x = minX - M; x <= maxX + M; x++)
            for (int z = minZ - M; z <= maxZ + M; z++) {
                long k = ck(x, z);
                if (j.colBottom.containsKey(k))
                    continue; // 置いた列(コース・施設・内馬場)
                j.clearOnly(x, z); // 置かない列も、天井まで掘る
                int hh = hash2(x, z);
                BlockState f = hh % 61 == 0 ? shroom : fine.noise(x / 12.0, z / 12.0) > 0.25 ? basalt : blackstone;
                j.put(x, by - 1, z, deepslate);
                j.put(x, by, z, f);
                floorCols++;
            }
        // 地下は真っ暗なので、空洞全体に見えない明かり(光源ブロック)を格子状に置く(コース面の上3ブロック。施設や丘の列は除く)。
        // あとから置く施設(スタンド・厩舎の壁など)は、同じ場所を上書きするので邪魔にならない
        int lights = 0;
        BlockState lightBlock = Blocks.LIGHT.defaultBlockState();
        for (int x = minX - M; x <= maxX + M; x++)
            for (int z = minZ - M; z <= maxZ + M; z++) {
                if (z % 5 != 0 || Math.floorMod(x + (Math.floorMod(z / 5, 2)) * 2, 5) != 0)
                    continue;
                Integer top = j.colTop.get(ck(x, z));
                if (top != null && top >= by + 3)
                    continue;
                j.put(x, by + 3, z, lightBlock);
                lights++;
            }
        j.say.accept("§7[競馬場] 地下の明かり: " + lights + " か所に光源を置きます。");
        j.say.accept("§7[競馬場] 内馬場: マグマの海 " + lavaCols + " 列・ネザー風の陸 " + landCols + " 列、まわりの床 " + floorCols + " 列を計画しました。");
    }


    // ------------------------------------------------------------------ カスタム競馬場

    private static final BlockState CHERRY_LOG = vb("cherry_log");
    private static final BlockState CHERRY_LEAVES = persistent(vb("cherry_leaves"));

    private static BlockState persistent(BlockState s) {
        return s.hasProperty(LeavesBlock.PERSISTENT) ? s.setValue(LeavesBlock.PERSISTENT, true) : s;
    }

    /** 桜の木。幹の高さ h、ふっくらした薄ピンクの樹冠。足もとは土と草にする。 */
    private static void cherryTree(Job j, int bx, int bz, int h) {
        for (int dx = -3; dx <= 3; dx++)
            for (int dz = -3; dz <= 3; dz++) {
                if (dx * dx + dz * dz > 10)
                    continue;
                j.lput(bx + dx, bz + dz, -1, SOIL);
                j.lput(bx + dx, bz + dz, 0, GRASS);
                for (int y = 1; y <= h + 4; y++)
                    j.lput(bx + dx, bz + dz, y, AIR);
            }
        for (int dx = -3; dx <= 3; dx++)
            for (int dz = -3; dz <= 3; dz++)
                for (int dy = h - 2; dy <= h + 2; dy++) {
                    int ddy = dy - h;
                    if (dx * dx + dz * dz + ddy * ddy * 2 <= 10)
                        j.lput(bx + dx, bz + dz, dy, CHERRY_LEAVES);
                }
        for (int y = 1; y <= h; y++)
            j.lput(bx, bz, y, CHERRY_LOG);
    }

    /** 石灯籠(石レンガの柱+灯り)。 */
    private static void stoneLantern(Job j, int bx, int bz) {
        j.lput(bx, bz, 1, Blocks.STONE_BRICK_WALL.defaultBlockState());
        j.lput(bx, bz, 2, Blocks.STONE_BRICK_WALL.defaultBlockState());
        j.lput(bx, bz, 3, Blocks.LANTERN.defaultBlockState());
    }

    private static void disc(Job j, int cx, int cz, double r, int dy, BlockState s) {
        int ri = (int) Math.ceil(r);
        for (int dx = -ri; dx <= ri; dx++)
            for (int dz = -ri; dz <= ri; dz++)
                if (dx * dx + dz * dz <= r * r + 0.3)
                    j.lput(cx + dx, cz + dz, dy, s);
    }

    /**
     * カスタム競馬場の仕上げ: 内馬場いっぱいに湖を作る(岸は砂と草。水面はコース面より1低い)。湖の中央に、あずまやのある島と、
     * そこへ渡る木の橋(端に鳥居)、灯台のある小島、桜の小島。岸には桜並木と石灯籠・花。スタンドからコースの向こう側と湖の景色が見える。
     */
    private static void customLake(Job j, CourseLayout main) {
        int by = j.base.getY();
        double mpb = j.mpb;
        Venue v = j.v;
        CourseLayout in = main;
        double[] ish = VenueGeometry.shift(v, main.surface);
        for (CourseLayout c : v.courses.values()) {
            double[] sh = VenueGeometry.shift(v, c.surface);
            if (c.geoRadius() < in.geoRadius() || (c != main && VenueGeometry.isNested(v, c.surface))) {
                in = c;
                ish = sh;
            }
        }
        long seed = v.name == null ? 11L : v.name.hashCode() * 29L + 5;
        UndergroundStyle.Perlin shoreN = new UndergroundStyle.Perlin(seed ^ 0x51EDL), fine = new UndergroundStyle.Perlin(seed ^ 0x9E3779B9L);
        BlockState water = Blocks.WATER.defaultBlockState(), sand = Blocks.SAND.defaultBlockState(), gravel = Blocks.GRAVEL.defaultBlockState();
        BlockState clay = Blocks.CLAY.defaultBlockState(), dirt = SOIL, stone = STONE, grass = GRASS;
        double R = in.geoRadius(), S = in.geoStraight(), cz = in.center()[1] + ish[1], x0 = ish[0], x1 = ish[0] + S;
        double margin = 3.0 * mpb;
        int bx0 = (int) Math.floor((x0 - R) / mpb) - 1, bx1 = (int) Math.ceil((x1 + R) / mpb) + 1;
        int bz0 = (int) Math.floor((cz - R) / mpb) - 1, bz1 = (int) Math.ceil((cz + R) / mpb) + 1;
        int W = bx1 - bx0 + 1, H = bz1 - bz0 + 1;
        double[][] dep = new double[W][H]; // 内ラチから内側への深さ(ブロック)。使えない列は -1
        double[][] shoreW = new double[W][H]; // 岸の幅(ブロック)
        Set<Long> seen = new HashSet<>();
        for (int bx = bx0; bx <= bx1; bx++)
            for (int bz = bz0; bz <= bz1; bz++) {
                dep[bx - bx0][bz - bz0] = -1;
                double lx = bx * mpb, lz = bz * mpb, dz = lz - cz, depth;
                if (lx >= x0 && lx <= x1)
                    depth = R - Math.abs(dz);
                else
                    depth = R - Math.hypot(lx - (lx < x0 ? x0 : x1), dz);
                if (depth < 0)
                    continue;
                BlockPos wp = j.lp(bx, bz, 0);
                long k = ck(wp.getX(), wp.getZ());
                if (j.colBottom.containsKey(k) || !seen.add(k))
                    continue; // コース・ラチ・施設・ビジョンの列は触らない
                dep[bx - bx0][bz - bz0] = depth / mpb;
                shoreW[bx - bx0][bz - bz0] = 7.0 + 2.5 * shoreN.noise(bx / 16.0, bz / 16.0);
            }
        double rB = R / mpb, halfS = S / mpb / 2;
        double cxB = (x0 + x1) / 2 / mpb, czB = cz / mpb;
        int icx = (int) Math.round(cxB), icz = (int) Math.round(czB);
        boolean big = rB >= 20;
        // 島の形(橋・灯台・桜の小島)
        double ri = Math.max(5, Math.min(10, rB * 0.18));
        int lhx = icx + (int) Math.round(Math.min(halfS * 0.5, rB * 1.2)), lhz = icz - (int) Math.round(rB * 0.1);
        int chx = icx - (int) Math.round(Math.min(halfS * 0.5, rB * 1.2)), chz = icz + (int) Math.round(rB * 0.15);
        int lakeCols = 0, bankCols = 0, islandCols = 0;
        List<int[]> trees = new ArrayList<>(), lanterns = new ArrayList<>();
        for (int bx = bx0; bx <= bx1; bx++)
            for (int bz = bz0; bz <= bz1; bz++) {
                double d = dep[bx - bx0][bz - bz0];
                if (d < 0)
                    continue;
                BlockPos wp = j.lp(bx, bz, 0);
                int x = wp.getX(), z = wp.getZ();
                int hh = hash2(x, z);
                double sw = shoreW[bx - bx0][bz - bz0];
                double ex = (bx - cxB) / (ri * 1.5), ez = (bz - czB) / ri;
                boolean island = big && ex * ex + ez * ez < 1 + 0.35 * fine.noise(bx / 6.0, bz / 6.0);
                boolean islet1 = big && Math.hypot(bx - lhx, bz - lhz) < 3.6, islet2 = big && Math.hypot(bx - chx, bz - chz) < 3.0;
                boolean lake = d > sw;
                if (!lake) { // 岸: 草。湖のすぐ脇は砂浜
                    j.put(x, by - 2, z, dirt);
                    j.put(x, by - 1, z, dirt);
                    boolean beach = d > sw - 1.3 && d > margin + 0.5;
                    j.put(x, by, z, beach ? sand : grass);
                    if (beach)
                        j.put(x, by - 1, z, sand);
                    bankCols++;
                    if (!beach && d > 1.5 && hh % 13 == 0)
                        j.put(x, by + 1, z, FLOWERS[hh / 13 % FLOWERS.length]);
                    if (!beach && d >= 3.5 && d <= sw - 3.2 && hh % 31 == 0)
                        trees.add(new int[] { bx, bz });
                    else if (!beach && d >= 3.2 && d <= 4.2 && hh % 43 == 0)
                        lanterns.add(new int[] { bx, bz });
                    continue;
                }
                if (island || islet1 || islet2) { // 島: 水の中から土を盛って、草の頂
                    for (int y = by - 5; y <= by - 1; y++)
                        j.put(x, y, z, y == by - 5 ? stone : dirt);
                    boolean beachI = island && ex * ex + ez * ez > 0.72;
                    j.put(x, by, z, beachI ? sand : grass);
                    if (!beachI && hh % 9 == 0)
                        j.put(x, by + 1, z, FLOWERS[hh / 9 % FLOWERS.length]);
                    islandCols++;
                    continue;
                }
                // 湖: 岸から離れるほど深く(1〜4)。底は砂→砂利・粘土
                int dd = Math.max(1, Math.min(4, 1 + (int) Math.floor((d - sw) / 1.5)));
                int bedY = by - 1 - dd;
                double r = fine.noise(x / 9.0, z / 9.0);
                BlockState bed = dd <= 1 ? sand : r > 0.35 ? clay : r < -0.3 ? gravel : dd >= 3 ? gravel : sand;
                if (dd >= 3 && hh % 97 == 0)
                    bed = Blocks.SEA_LANTERN.defaultBlockState(); // 湖底の灯り(夜の水面がほんのり光る)
                j.put(x, bedY - 1, z, stone);
                j.put(x, bedY, z, bed);
                for (int y = bedY + 1; y <= by - 1; y++)
                    j.put(x, y, z, water);
                j.put(x, by, z, AIR);
                if (dd >= 2 && hh % 11 == 0)
                    j.put(x, by, z, Blocks.LILY_PAD.defaultBlockState());
                lakeCols++;
            }
        // 岸の並木(桜と、ふつうの木を交互に)と石灯籠
        int ti = 0;
        Random rnd = new Random(seed);
        for (int[] t : trees) {
            if (ti++ % 2 == 0)
                cherryTree(j, t[0], t[1], 5 + rnd.nextInt(2));
            else
                tree(j, t[0], t[1], rnd);
        }
        for (int[] l : lanterns)
            stoneLantern(j, l[0], l[1]);
        // 中央の島: あずまや(7×7の床・4本の柱・段になった屋根)と、東側(橋)の入り口
        if (big) {
            for (int dx = -3; dx <= 3; dx++)
                for (int dz = -3; dz <= 3; dz++) {
                    j.lput(icx + dx, icz + dz, 0, PAVING);
                    for (int y = 1; y <= 12; y++)
                        j.lput(icx + dx, icz + dz, y, AIR);
                }
            BlockState post = Blocks.SPRUCE_LOG.defaultBlockState(), roof = Blocks.DARK_OAK_PLANKS.defaultBlockState(), slab = Blocks.DARK_OAK_SLAB.defaultBlockState();
            for (int sx : new int[] { -3, 3 })
                for (int sz : new int[] { -3, 3 })
                    for (int y = 1; y <= 4; y++)
                        j.lput(icx + sx, icz + sz, y, post);
            BlockState fence = Blocks.SPRUCE_FENCE.defaultBlockState();
            for (int k = -2; k <= 2; k++) { // 手すり(橋側の東は真ん中を開ける)
                j.lput(icx + k, icz - 3, 1, fence);
                j.lput(icx + k, icz + 3, 1, fence);
                j.lput(icx - 3, icz + k, 1, fence);
                if (Math.abs(k) >= 2)
                    j.lput(icx + 3, icz + k, 1, fence);
            }
            for (int dx = -4; dx <= 4; dx++)
                for (int dz = -4; dz <= 4; dz++)
                    j.lput(icx + dx, icz + dz, 5, slab);
            for (int dx = -3; dx <= 3; dx++)
                for (int dz = -3; dz <= 3; dz++)
                    j.lput(icx + dx, icz + dz, 6, roof);
            for (int dx = -2; dx <= 2; dx++)
                for (int dz = -2; dz <= 2; dz++)
                    j.lput(icx + dx, icz + dz, 7, slab);
            for (int dx = -1; dx <= 1; dx++)
                for (int dz = -1; dz <= 1; dz++)
                    j.lput(icx + dx, icz + dz, 8, roof);
            j.lput(icx, icz, 9, slab);
            j.lput(icx, icz, 10, Blocks.LANTERN.defaultBlockState());
            j.lput(icx, icz, 4, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
            j.lput(icx, icz, 3, AIR);
            // 木の橋: あずまやの東の入り口から、東の岸へ。幅5・両側に手すりと灯り・鳥居
            BlockState plank = Blocks.SPRUCE_PLANKS.defaultBlockState(), pil = Blocks.SPRUCE_LOG.defaultBlockState();
            int endBx = icx + 4;
            for (int bx = icx + 4; bx <= bx1; bx++) {
                int ix = bx - bx0, iz = icz - bz0;
                if (ix < 0 || ix >= W || iz < 1 || iz >= H - 1)
                    break;
                double d = dep[ix][iz];
                if (d < 0)
                    break;
                boolean onBank = d <= shoreW[ix][iz];
                int i = bx - (icx + 4);
                for (int dz = -2; dz <= 2; dz++)
                    j.lput(bx, icz + dz, 0, plank);
                for (int dz : new int[] { -2, 2 }) {
                    j.lput(bx, icz + dz, 1, fence);
                    if (i % 5 == 0) {
                        j.lput(bx, icz + dz, 2, fence);
                        j.lput(bx, icz + dz, 3, Blocks.LANTERN.defaultBlockState());
                    }
                    if (i % 4 == 0 && !onBank)
                        for (int y = -5; y <= -1; y++)
                            j.lput(bx, icz + dz, y, pil);
                }
                endBx = bx;
                if (onBank && i > 3)
                    break;
            }
            // 橋のたもとの鳥居(赤い2本の柱と、渡した梁)
            BlockState red = RED_CONCRETE, black = BLACK_CONCRETE;
            int tx = endBx - 2;
            for (int sz : new int[] { -2, 2 })
                for (int y = 1; y <= 5; y++)
                    j.lput(tx, icz + sz, y, red);
            for (int dz = -3; dz <= 3; dz++) {
                j.lput(tx, icz + dz, 6, black);
                if (Math.abs(dz) <= 2)
                    j.lput(tx, icz + dz, 4, red);
            }
            // 灯台の小島: 白と赤のしま模様の塔、見晴らし台、ガラスの灯室、赤い屋根
            int ix = lhx - bx0, iz = lhz - bz0;
            if (ix >= 6 && ix < W - 6 && iz >= 6 && iz < H - 6 && dep[ix][iz] > shoreW[ix][iz] + 6) {
                for (int y = 1; y <= 19; y++)
                    disc(j, lhx, lhz, 4, y, AIR);
                for (int y = 1; y <= 12; y++)
                    disc(j, lhx, lhz, 2.2, y, (y + 1) % 4 >= 2 ? RED_CONCRETE : WHITE);
                disc(j, lhx, lhz, 3.2, 13, PAVING);
                for (int a = 0; a < 360; a += 20)
                    j.lput(lhx + (int) Math.round(Math.cos(Math.toRadians(a)) * 3.2), lhz + (int) Math.round(Math.sin(Math.toRadians(a)) * 3.2), 14, fence);
                for (int y = 14; y <= 16; y++) {
                    disc(j, lhx, lhz, 1.6, y, Blocks.GLASS.defaultBlockState());
                }
                j.lput(lhx, lhz, 15, Blocks.SEA_LANTERN.defaultBlockState());
                disc(j, lhx, lhz, 2.4, 17, RED_CONCRETE);
                disc(j, lhx, lhz, 1.5, 18, RED_CONCRETE);
                j.lput(lhx, lhz, 19, Blocks.LANTERN.defaultBlockState());
                for (int y = 1; y <= 4; y++)
                    j.lput(lhx, lhz - 2, y, y <= 2 ? Blocks.AIR.defaultBlockState() : WHITE); // 入口のへこみ
            }
            // 桜の小島
            ix = chx - bx0;
            iz = chz - bz0;
            if (ix >= 6 && ix < W - 6 && iz >= 6 && iz < H - 6 && dep[ix][iz] > shoreW[ix][iz] + 5) {
                cherryTree(j, chx, chz, 6);
                j.lput(chx + 2, chz + 1, 1, Blocks.LANTERN.defaultBlockState());
            }
        }
        j.say.accept("§7[競馬場] 内馬場: 湖 " + lakeCols + " 列・島 " + islandCols + " 列・岸 " + bankCols + " 列と、並木 " + trees.size() + " 本・灯籠 " + lanterns.size() + " 基を計画しました。");
    }

    private static void putSpot(Job j, String key, BlockPos p) {
        j.v.spots.put(key, new int[] { p.getX(), p.getY(), p.getZ() });
    }

    private static BlockPos pointPos(Job j, CourseLayout c, double[] sh, double u, double lane) {
        double[] p = c.pointAt(u, lane);
        double[] w = VenueGeometry.toWorld(j.v, p[0] + sh[0], p[1] + sh[1]);
        return new BlockPos((int) Math.floor(w[0]), j.base.getY(), (int) Math.floor(w[1]));
    }

    /** ハロン棒・ゴール板の位置: 内ラチの内側(内馬場側)。そこがコースやラチで埋まっていれば null。 */
    private static BlockPos markerPos(Job j, CourseLayout c, double[] sh, double u, Set<Long> trackCols,
            Set<Long> railCols) {
        BlockPos p = pointPos(j, c, sh, u, -2.5 * j.mpb);
        long k = new BlockPos(p.getX(), 0, p.getZ()).asLong();
        if (trackCols.contains(k) || railCols.contains(k))
            return null;
        return p;
    }

    /**
     * 置く前に、コース・施設の列の上にある自然のブロック(山・木・砂・砂利など)を、
     * コース面から CLEAR_UP ブロックの高さまで消す。地中に建てたときも、スタンドの前や券売所のまわりが埋まらない。1列ずつ「地表の高さ」を見て、そこまでだけ消すので軽い。
     * 落下ブロック(砂・砂利)が上から降ってきてコースに積もるのを防ぐ。時間予算の範囲で行い、終われば true。
     */
    private static boolean preClear(Job j, long t0) {
        if (j.clearKeys == null) {
            // 範囲(置く列の外接)を求めて、アイテム・落下ブロックの掃除も始める
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
            for (Long k : j.colTop.keySet()) {
                int x = (int) (k >> 32), z = (int) k.longValue();
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minZ = Math.min(minZ, z);
                maxZ = Math.max(maxZ, z);
            }
            if (minX <= maxX) {
                j.purge = new Purge(j.lv, new net.minecraft.world.phys.AABB(minX - 4, j.base.getY() - 8, minZ - 4,
                        maxX + 5, Math.min(j.base.getY() + j.clearUp + 10, j.lv.getMaxY() + 1), maxZ + 5));
                PURGES.add(j.purge);
            }
            j.clearKeys = new long[j.colTop.size()];
            int i = 0;
            for (Long k : j.colTop.keySet())
                j.clearKeys[i++] = k;
            Arrays.sort(j.clearKeys);
            buildRings(j);
            j.say.accept(j.ug ? "§7[競馬場] 世界の最下層に、地下の大空洞を掘っています(コース面から " + j.clearUp + " ブロックの高さ)。"
                    : "§7[競馬場] 上空の障害物を片付けています(コース面から " + CLEAR_UP + " ブロックまで)。");
        }
        int limit = Math.min(j.base.getY() + j.clearUp, j.lv.getMaxY());
        while (j.clearIdx < j.clearKeys.length) {
            if (System.nanoTime() - t0 > BUDGET_NS)
                return false;
            long k = j.clearKeys[j.clearIdx++];
            int x = (int) (k >> 32), z = (int) k;
            int from = j.base.getY() + 1; // 置く前に、コース面より上をすべて消す(あとから置く)
            // 地表の高さ(いちばん上の非空気ブロックの1つ上)。ここまでに何も無ければ消すものは無い。
            int top = Math.min(limit, j.lv.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1);
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            for (int y = from; y <= top; y++) {
                mp.set(x, y, z);
                if (!j.lv.getBlockState(mp).isAir())
                    j.lv.setBlock(mp, AIR, Block.UPDATE_CLIENTS);
            }
            if (j.ug)
                sealCeiling(j, mp, x, z, limit + 1);
        }
        return ringPass(j, t0) && hollowPass(j, t0) && gapPass(j, t0) && fillUnder(j, t0);
    }

    /**
     * 内馬場のくり抜き: コースの内側(内馬場)の上空を、コース面より上すべて片付ける(山・木・張り出した地形)。
     * 内馬場の中心から、置く列(コース・ラチ)にぶつかるまで広げていく。ラチに切れ目があっても、置く列の外接の範囲より外へは出ない。
     * 時間予算の範囲で行い、終われば true。地下競馬場には使わない(ugCavern が掘る)。
     */
    private static boolean hollowPass(Job j, long t0) {
        if (j.hollowDone)
            return true;
        if (j.ug || TradeSettings.i("build.hollowInfield") == 0) {
            j.hollowDone = true;
            return true;
        }
        int by = j.base.getY();
        if (j.hQueue == null) {
            int[] cam = j.v.spots.get("camera");
            if (cam == null || j.colTop.isEmpty()) {
                j.hollowDone = true;
                return true;
            }
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
            for (Long k : j.colTop.keySet()) {
                int x = (int) (k >> 32), z = (int) k.longValue();
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minZ = Math.min(minZ, z);
                maxZ = Math.max(maxZ, z);
            }
            j.hx0 = minX;
            j.hz0 = minZ;
            j.hw = maxX - minX + 1;
            j.hh = maxZ - minZ + 1;
            long cells = (long) j.hw * j.hh;
            int sx = cam[0] - j.hx0, sz = cam[2] - j.hz0;
            if (cells > 6_000_000L || sx < 0 || sz < 0 || sx >= j.hw || sz >= j.hh) {
                j.hollowDone = true; // 想定外に広い・中心が範囲外: 何もしない
                return true;
            }
            j.hSeen = new java.util.BitSet((int) cells);
            j.hQueue = new int[(int) cells];
            int i0 = sz * j.hw + sx;
            j.hSeen.set(i0);
            j.hQueue[j.hTail++] = i0;
        }
        int limit = Math.min(by + j.clearUp, j.lv.getMaxY());
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int[][] d4 = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };
        while (j.hHead < j.hTail) {
            if (System.nanoTime() - t0 > BUDGET_NS)
                return false;
            int idx = j.hQueue[j.hHead++];
            int cx = idx % j.hw, cz = idx / j.hw;
            int x = j.hx0 + cx, z = j.hz0 + cz;
            int top = Math.min(limit, j.lv.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1);
            for (int y = by + 1; y <= top; y++) {
                mp.set(x, y, z);
                BlockState st = j.lv.getBlockState(mp);
                if (!st.isAir() && st.getFluidState().isEmpty()) {
                    j.lv.setBlock(mp, AIR, Block.UPDATE_CLIENTS);
                    j.hCleared++;
                }
            }
            for (int[] d : d4) {
                int nx = cx + d[0], nz = cz + d[1];
                if (nx < 0 || nz < 0 || nx >= j.hw || nz >= j.hh)
                    continue;
                int ni = nz * j.hw + nx;
                if (j.hSeen.get(ni))
                    continue;
                j.hSeen.set(ni);
                if (j.colTop.containsKey(ck(j.hx0 + nx, j.hz0 + nz)))
                    continue; // コース・ラチ・施設の列は、ここでは広げない(それぞれの片付けで済んでいる)
                j.hQueue[j.hTail++] = ni;
            }
        }
        j.hollowDone = true;
        j.hQueue = null;
        j.hSeen = null;
        if (j.hCleared > 0)
            j.say.accept("§7[競馬場] 内馬場の上空もくり抜きました(" + j.hCleared + " ブロック)。");
        return true;
    }

    /**
     * 仕上げの片付け: コースも施設もすべて置き終わったあとで、もう一度、範囲(置いた列の外接 + clearMargin)の全部の列について、
     * 置いたブロックの一番上(なければコース面)より上を、最上階の高さまで必ず消す。事前の片付けで取りこぼした山・木・張り出した地形・
     * 流れ込んだ水などを、置いた列かどうかに関係なく消す。時間予算の範囲で行い、終われば true。失敗しても建設は止めない。
     */
    private static boolean postClear(Job j, long t0) {
        if (j.postDone)
            return true;
        try {
            int by = j.base.getY();
            if (j.pw == 0) {
                if (j.colTop.isEmpty()) {
                    j.postDone = true;
                    return true;
                }
                int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
                for (Long k : j.colTop.keySet()) {
                    int x = (int) (k >> 32), z = (int) k.longValue();
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minZ = Math.min(minZ, z);
                    maxZ = Math.max(maxZ, z);
                }
                int m = Math.max(0, TradeSettings.i("build.clearMargin"));
                j.px0 = minX - m;
                j.pz0 = minZ - m;
                j.pw = maxX - minX + 1 + 2 * m;
                j.ph = maxZ - minZ + 1 + 2 * m;
                j.pCells = (long) j.pw * j.ph;
                if (!j.postAnnounced) {
                    j.postAnnounced = true;
                    j.say.accept("§7[競馬場] 仕上げ: 範囲全体(" + j.pw + "×" + j.ph + ")の上空をもう一度片付けています。");
                }
            }
            int limit = Math.min(by + j.clearUp, j.lv.getMaxY());
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            while (j.pIdx < j.pCells) {
                if (System.nanoTime() - t0 > BUDGET_NS)
                    return false;
                int i = (int) j.pIdx++;
                int x = j.px0 + i % j.pw, z = j.pz0 + i / j.pw;
                if (!j.lv.isLoaded(new BlockPos(x, by, z)))
                    continue;
                Integer placed = j.colTop.get(ck(x, z));
                int from = Math.max(by, placed == null ? by : placed) + 1;
                int top = Math.min(limit, j.lv.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1);
                for (int y = from; y <= top; y++) {
                    mp.set(x, y, z);
                    if (!j.lv.getBlockState(mp).isAir()) {
                        j.lv.setBlock(mp, AIR, Block.UPDATE_CLIENTS);
                        j.pCleared++;
                    }
                }
                if (j.ug)
                    sealCeiling(j, mp, x, z, limit + 1);
            }
            j.say.accept("§7[競馬場] 仕上げの片付けが終わりました(" + j.pCleared + " ブロックを消しました)。");
        } catch (RuntimeException e) {
            j.say.accept("§e[競馬場] 仕上げの片付けを途中でやめました: " + e);
        }
        j.postDone = true;
        return true;
    }

    /**
     * 置いた列のあいだに取り残された細いすき間(広場の縦の筋・コーナーのすき間)の片付け: 同じ行(z)・同じ列(x)で、置いた列に
     * 長さ GAP_MAX 以下ではさまれている列の上空を、コース面より上すべて片付ける(水・溶岩は残す。内馬場のような広い所は hollowPass の仕事)。
     * 地下競馬場は ugCavern が掘るので対象外。読み込まれていないチャンクには触れない。時間予算の範囲で行い、終われば true。
     * ここで失敗しても建設を止めない(例外は記録して終わる)。
     */
    private static final int GAP_MAX = 24;

    private static boolean gapPass(Job j, long t0) {
        if (j.ug || j.gapDone || j.colTop.isEmpty())
            return true;
        try {
            if (j.gapKeys == null) {
                Map<Integer, java.util.ArrayList<Integer>> rows = new HashMap<>(), cols = new HashMap<>();
                for (Long k : j.colTop.keySet()) {
                    int x = (int) (k >> 32), z = (int) k.longValue();
                    rows.computeIfAbsent(z, q -> new java.util.ArrayList<>()).add(x);
                    cols.computeIfAbsent(x, q -> new java.util.ArrayList<>()).add(z);
                }
                java.util.LinkedHashSet<Long> gaps = new java.util.LinkedHashSet<>();
                for (Map.Entry<Integer, java.util.ArrayList<Integer>> e : rows.entrySet()) {
                    java.util.ArrayList<Integer> l = e.getValue();
                    Collections.sort(l);
                    for (int i = 1; i < l.size(); i++) {
                        int len = l.get(i) - l.get(i - 1) - 1;
                        if (len > 0 && len <= GAP_MAX)
                            for (int x = l.get(i - 1) + 1; x < l.get(i); x++)
                                gaps.add(ck(x, e.getKey()));
                    }
                }
                for (Map.Entry<Integer, java.util.ArrayList<Integer>> e : cols.entrySet()) {
                    java.util.ArrayList<Integer> l = e.getValue();
                    Collections.sort(l);
                    for (int i = 1; i < l.size(); i++) {
                        int len = l.get(i) - l.get(i - 1) - 1;
                        if (len > 0 && len <= GAP_MAX)
                            for (int z = l.get(i - 1) + 1; z < l.get(i); z++)
                                gaps.add(ck(e.getKey(), z));
                    }
                }
                j.gapKeys = new long[gaps.size()];
                int i = 0;
                for (Long k : gaps)
                    j.gapKeys[i++] = k;
                Arrays.sort(j.gapKeys);
            }
            int by = j.base.getY(), limit = Math.min(by + j.clearUp, j.lv.getMaxY());
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            while (j.gapIdx < j.gapKeys.length) {
                if (System.nanoTime() - t0 > BUDGET_NS)
                    return false;
                long k = j.gapKeys[j.gapIdx++];
                int x = (int) (k >> 32), z = (int) k;
                if (j.colTop.containsKey(k) || !j.lv.isLoaded(new BlockPos(x, by, z)))
                    continue;
                int top = Math.min(limit, j.lv.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1);
                for (int y = by + 1; y <= top; y++) {
                    mp.set(x, y, z);
                    BlockState st = j.lv.getBlockState(mp);
                    if (!st.isAir() && st.getFluidState().isEmpty()) {
                        j.lv.setBlock(mp, AIR, Block.UPDATE_CLIENTS);
                        j.gapCleared++;
                    }
                }
            }
            if (j.gapCleared > 0)
                j.say.accept("§7[競馬場] 広場・コーナーのすき間の上空もくり抜きました(" + j.gapCleared + " ブロック)。");
        } catch (RuntimeException e) {
            j.say.accept("§e[競馬場] すき間の片付けを飛ばしました: " + e);
        }
        j.gapDone = true;
        j.gapKeys = null;
        return true;
    }

    /**
     * 空中・崖の上に建てたときの下側: 置いた列の、いちばん下のブロックのさらに下が空気・水・溶岩・草・葉なら、
     * 下の地面にぶつかる(固いブロックに当たる)まで石で埋める。広場・スタンド・コースとスタンドのあいだも、宙に浮かない。
     * 地面があればほとんど何もしない。深さは build.fillUnderMax まで。時間予算の範囲で行い、終われば true。
     */
    private static boolean fillUnder(Job j, long t0) {
        int maxDepth = TradeSettings.i("build.fillUnderMax");
        if (maxDepth <= 0)
            return true;
        if (j.fillKeys == null) {
            j.fillKeys = new long[j.colBottom.size()];
            int i = 0;
            for (Long k : j.colBottom.keySet())
                j.fillKeys[i++] = k;
            Arrays.sort(j.fillKeys);
        }
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int minY = j.lv.getMinY();
        while (j.fillIdx < j.fillKeys.length) {
            if (System.nanoTime() - t0 > BUDGET_NS)
                return false;
            long k = j.fillKeys[j.fillIdx++];
            int x = (int) (k >> 32), z = (int) k;
            int y0 = j.colBottom.get(k) - 1;
            int lowest = Math.max(minY, y0 - maxDepth);
            // まず下へたどって、固い地面の高さを探す
            int ground = Integer.MIN_VALUE;
            for (int y = y0; y >= lowest; y--) {
                mp.set(x, y, z);
                if (isGround(j.lv.getBlockState(mp), j.lv, mp)) {
                    ground = y;
                    break;
                }
            }
            if (ground == y0)
                continue; // すぐ下が地面
            int from = ground == Integer.MIN_VALUE ? lowest : ground + 1; // 深すぎる穴は、深さの上限までだけ埋める
            for (int y = from; y <= y0; y++) {
                mp.set(x, y, z);
                BlockState s = j.lv.getBlockState(mp);
                if (s.getBlock() != (j.ug ? Blocks.DEEPSLATE : Blocks.STONE)) {
                    j.lv.setBlock(mp, j.ug ? Blocks.DEEPSLATE.defaultBlockState() : STONE, Block.UPDATE_CLIENTS);
                    j.fillCount++;
                }
            }
        }
        if (j.fillCount > 0 && !j.fillAnnounced) {
            j.fillAnnounced = true;
            j.say.accept("§7[競馬場] 浮いている部分の下を石で埋めました(" + j.fillCount + " ブロック)。");
        }
        return true;
    }

    /** 下へ埋めるのを止める「地面」: 空気・流体・草花・葉・氷ではない、体が当たるブロック。 */
    private static boolean isGround(BlockState s, net.minecraft.world.level.BlockGetter lv, BlockPos mp) {
        if (s.isAir() || !s.getFluidState().isEmpty() || s.getBlock() instanceof LeavesBlock)
            return false;
        return !s.getCollisionShape(lv, mp).isEmpty();   // 体が当たる(当たり判定がある)ブロック
    }

    private static long ck(int x, int z) {
        return (((long) x) << 32) | (z & 0xFFFFFFFFL);
    }

    /** 置く列の外側を、幅 max(clearMargin, damRadius) まで輪(外側へ何ブロック目か)として求める。 */
    private static void buildRings(Job j) {
        int w = Math.max(TradeSettings.i("build.clearMargin"), TradeSettings.i("build.damRadius"));
        if (w <= 0) {
            j.ringKeys = new long[0];
            j.ringDist = new int[0];
            return;
        }
        Map<Long, Integer> dist = new HashMap<>();
        List<Long> frontier = new ArrayList<>();
        int[][] d4 = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };
        for (Long k : j.colTop.keySet()) {
            int x = (int) (k >> 32), z = (int) k.longValue();
            for (int[] d : d4) {
                long n = ck(x + d[0], z + d[1]);
                if (!j.colTop.containsKey(n) && !dist.containsKey(n)) {
                    dist.put(n, 1);
                    frontier.add(n);
                }
            }
        }
        // 斜めのすき間(コーナー)も輪に入れるため、8近傍で広げる
        for (int r = 2; r <= w; r++) {
            List<Long> next = new ArrayList<>();
            for (Long k : frontier) {
                int x = (int) (k >> 32), z = (int) k.longValue();
                for (int dx = -1; dx <= 1; dx++)
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dz == 0)
                            continue;
                        long n = ck(x + dx, z + dz);
                        if (!j.colTop.containsKey(n) && !dist.containsKey(n)) {
                            dist.put(n, r);
                            next.add(n);
                        }
                    }
            }
            frontier = next;
        }
        List<Long> keys = new ArrayList<>(dist.keySet());
        Collections.sort(keys);
        j.ringKeys = new long[keys.size()];
        j.ringDist = new int[keys.size()];
        for (int i = 0; i < keys.size(); i++) {
            j.ringKeys[i] = keys.get(i);
            j.ringDist[i] = dist.get(keys.get(i));
        }
    }

    private static final BlockState DAM = Blocks.STONE_BRICKS.defaultBlockState();

    /**
     * コースの外側の輪の仕事: (1) clearMargin 以内は、コース面より上の自然ブロックを消す
     * (コーナーのすき間や、柵の上にはみ出した木の葉)。(2) damRadius 以内の流体(水・溶岩)を石レンガにして、
     * いちばん外側の輪では、さらに外側から流れ込む流体を石レンガで止める。
     */
    private static boolean ringPass(Job j, long t0) {
        if (j.ringKeys == null || j.ringDone)
            return true;
        int clearM = TradeSettings.i("build.clearMargin"), dam = TradeSettings.i("build.damRadius");
        int by = j.base.getY();
        int limit = Math.min(by + j.clearUp, j.lv.getMaxY());
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos np = new BlockPos.MutableBlockPos();
        int[][] d4 = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };
        while (j.ringIdx < j.ringKeys.length) {
            if (System.nanoTime() - t0 > BUDGET_NS)
                return false;
            int i = j.ringIdx++;
            long k = j.ringKeys[i];
            int r = j.ringDist[i], x = (int) (k >> 32), z = (int) k;
            if (r <= clearM) {
                int top = Math.min(limit, j.lv.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1);
                for (int y = by + 1; y <= top; y++) {
                    mp.set(x, y, z);
                    BlockState s = j.lv.getBlockState(mp);
                    if (!s.isAir() && s.getFluidState().isEmpty()) {
                        j.lv.setBlock(mp, AIR, Block.UPDATE_CLIENTS);
                        j.ringCleared++;
                    }
                }
            }
            if (r <= dam) {
                for (int y = by - 4; y <= (j.ug ? limit : by + 12); y++) {
                    mp.set(x, y, z);
                    BlockState s = j.lv.getBlockState(mp);
                    if (!s.getFluidState().isEmpty()) {
                        j.lv.setBlock(mp, j.ug ? Blocks.DEEPSLATE_BRICKS.defaultBlockState() : DAM, Block.UPDATE_CLIENTS);
                        j.damCount++;
                    } else if (r == dam && s.isAir()) {
                        // いちばん外側: すぐ外側に流体があれば、同じ高さを石レンガで塞ぐ
                        for (int[] d : d4) {
                            np.set(x + d[0], y, z + d[1]);
                            if (!j.lv.getBlockState(np).getFluidState().isEmpty()) {
                                j.lv.setBlock(mp, j.ug ? Blocks.DEEPSLATE_BRICKS.defaultBlockState() : DAM, Block.UPDATE_CLIENTS);
                                j.damCount++;
                                break;
                            }
                        }
                    }
                }
            }
        }
        j.ringDone = true;
        if (j.damCount > 0)
            j.say.accept("§7[競馬場] 外側の水・溶岩を堰き止めました(" + j.damCount + " ブロック)。");
        return true;
    }

    /** 1列を整地: 下3ブロックを土、面ブロック、上4ブロックを空気。 */
    private static void column(Job j, int x, int z, BlockState top, BlockState soil) {
        int by = j.base.getY();
        j.put(x, by - 3, z, soil);
        j.put(x, by - 2, z, soil);
        j.put(x, by - 1, z, soil);
        j.put(x, by, z, top);
        for (int y = 1; y <= 4; y++)
            j.put(x, by + y, z, AIR);
    }

    /**
     * コースを歩いて横切る入口: スタンド中央の正面で、外ラチと内ラチに柵の扉(3ブロック幅)を付ける。
     * 外の扉から出てコースを渡り、内の扉から内馬場へ入れる。扉は手で開け閉めできる。
     */
    private static void crossing(Job j, CourseLayout c, double[] sh, double uc) {
        int by = j.base.getY();
        for (double lane : new double[] { -j.mpb, c.width + j.mpb }) {
            BlockPos a = pointPos(j, c, sh, uc - j.mpb, lane), b = pointPos(j, c, sh, uc + j.mpb, lane);
            Direction t = dirOf(a, b);
            if (t == null)
                continue; // 直線でなければ作らない
            Direction face = t.getAxis() == Direction.Axis.X ? Direction.NORTH : Direction.EAST;
            BlockState gate = Blocks.BIRCH_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.FACING, face);
            for (int i = -1; i <= 1; i++) {
                BlockPos p = pointPos(j, c, sh, uc + i * j.mpb, lane);
                j.put(p.getX(), by, p.getZ(), SOIL);
                j.put(p.getX(), by + 1, p.getZ(), gate);
                j.put(p.getX(), by + 2, p.getZ(), AIR);
            }
        }
    }

    /** 2点をつなぐ舗装の道(幅3)。x 方向 → z 方向のL字。空気も開ける。 */
    private static void path(Job j, BlockPos a, BlockPos b) {
        int by = j.base.getY();
        int sx = Integer.signum(b.getX() - a.getX()), sz = Integer.signum(b.getZ() - a.getZ());
        int x = a.getX(), z = a.getZ();
        while (true) {
            for (int dx = -1; dx <= 1; dx++)
                for (int dz = -1; dz <= 1; dz++) {
                    j.put(x + dx, by - 1, z + dz, SOIL);
                    j.put(x + dx, by, z + dz, PAVING);
                    for (int y = 1; y <= 3; y++)
                        j.put(x + dx, by + y, z + dz, AIR);
                }
            if (x != b.getX())
                x += sx;
            else if (z != b.getZ())
                z += sz;
            else
                break;
        }
    }

    private static Direction dirOf(BlockPos a, BlockPos b) {
        // Direction#fromDelta は 26.x で無くなったので、水平の符号から自前で決める(両方0なら null)
        int sx = Integer.signum(b.getX() - a.getX()), sz = Integer.signum(b.getZ() - a.getZ());
        if (sx != 0 && sz == 0)
            return sx > 0 ? Direction.EAST : Direction.WEST;
        if (sz != 0 && sx == 0)
            return sz > 0 ? Direction.SOUTH : Direction.NORTH;
        return null;
    }

    // ------------------------------------------------------------------ スタンド

    /** ローカルの (x, 奥行き d) の高さ y にブロックを置く。d は bz0 から地面側(コースの反対)へ。 */
    private static void L(Job j, int bz0, int oz, int x, int d, int y, BlockState s) {
        j.lput(x, bz0 + oz * d, y, s);
    }

    /** 箱を埋める(x0..x1, d0..d1, y0..y1)。 */
    private static void fillBox(Job j, int bz0, int oz, int x0, int x1, int d0, int d1, int y0, int y1, BlockState s) {
        for (int x = x0; x <= x1; x++)
            for (int d = d0; d <= d1; d++)
                for (int y = y0; y <= y1; y++)
                    L(j, bz0, oz, x, d, y, s);
    }

    /** スタンドの寸法。{中心x, 基準z, 席の奥行きR, 横幅len, 段数K}。 */
    private static int[] standGeometry(Job j, CourseLayout c, double[] sh, int scale) {
        double o = c.clockwise ? -1 : 1;
        int K = 6 + 2 * scale; // 段数(2ブロック奥で1段上がる)
        int R = 2 * K; // 席の奥行き
        int len = 40 + 24 * scale;
        int lim = (int) (c.frontStraightLength() / j.mpb); // 直線より長くしない(曲がり角にはみ出さない)
        if (lim >= 40)
            len = Math.min(len, lim);
        len -= len % 2;
        int cx = (int) Math.round((c.finishU() + sh[0]) / j.mpb) - len / 5;
        int bz0 = (int) Math.round((sh[1] + o * (c.width + 6)) / j.mpb);
        return new int[] { cx, bz0, R, len, K };
    }

    /** 席の奥(ラウンジの後ろの壁)までの奥行き。 */
    private static int standBack(int R) {
        return R + 5;
    }

    /** 観客席の通路(階段)の位置か。 */
    private static boolean isAisle(int x, int x0) {
        return (x - x0) % 12 == 6;
    }

    /** スタンドの入口の位置と半幅。{中心x, 半幅}。中央は大階段(幅5)、左右に小さめの階段(幅3)。 */
    private static int[][] entrances(int cx, int len) {
        return new int[][] { { cx, 2 }, { cx - len / 4, 1 }, { cx + len / 4, 1 } };
    }

    private static final String[] SEAT_COLORS = { "red", "orange", "yellow", "lime", "cyan", "blue", "purple", "pink" };

    /**
     * 直線の外側にスタンドを建てる(大きな競馬場の多層スタンド)。
     * 2ブロック奥ごとに1段上がる深い階段席(座席の色は区画ごとに変える・最上段の3列は赤い指定席・12ブロックごとに通路の階段)、
     * 席の後ろの屋根つきラウンジ(赤い絨毯・窓・柱・灯り)、前へ張り出す大屋根、両端の塔と袖壁、裏からの入口の大階段。
     */
    private static int[] stand(Job j, CourseLayout c, double[] sh, int scale, String key) {
        int[] g = standGeometry(j, c, sh, scale);
        int cx = g[0], bz0 = g[1], R = g[2], len = g[3], K = g[4];
        int oz = c.clockwise ? -1 : 1;
        int H = K + 1; // ラウンジの床の高さ(表面)
        int RB = standBack(R); // ラウンジの後ろの壁
        int ry = H + 7; // 屋根の高さ
        Direction toTrack = dirOf(j.lp(cx, bz0, 0), j.lp(cx, bz0 - oz, 0));
        Direction rear = toTrack.getOpposite();
        BlockState seatA = stair(Blocks.DARK_PRISMARINE_STAIRS, rear), seatB = stair(Blocks.PRISMARINE_BRICK_STAIRS, rear);
        BlockState aisle = stair(Blocks.SMOOTH_QUARTZ_STAIRS, rear);
        BlockState premium = stair(Blocks.RED_NETHER_BRICK_STAIRS, rear); // 最上段3列は指定席(赤)
        BlockState gold = Blocks.GOLD_BLOCK.defaultBlockState();
        BlockState carpet = vb("red_carpet");
        BlockState roof = Blocks.SMOOTH_STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
        BlockState pillar = Blocks.QUARTZ_PILLAR.defaultBlockState();
        BlockState floorA = Blocks.SMOOTH_QUARTZ.defaultBlockState(), floorB = Blocks.POLISHED_ANDESITE.defaultBlockState();
        int x0 = cx - len / 2, x1 = cx + len / 2;
        boolean main = "stand".equals(key);
        for (int x = x0; x <= x1; x++) {
            boolean asl = isAisle(x, x0);
            BlockState seat = ((x - x0) / 12) % 2 == 0 ? seatA : seatB;
            // 階段席: d=2k が足元(床)、d=2k+1 が座席。k+1 の高さまで積む
            for (int d = 0; d < R; d++) {
                int k = d / 2;
                boolean odd = d % 2 == 1;
                L(j, bz0, oz, x, d, -1, SOIL);
                // 足元(偶数の奥行き)の床に、一定間隔で光る床(シーランタン)を埋める。屋根の灯りは高く、前の席は暗くなるため
                boolean floorLamp = !odd && !asl && (x - x0) % 6 == 3 && k % 2 == 0;
                for (int y = 0; y <= k; y++)
                    L(j, bz0, oz, x, d, y, (y == k && floorLamp) ? LAMP : (k % 2 == 0) ? GRAY : WHITE);
                for (int y = k + 1; y <= ry + 12; y++)
                    L(j, bz0, oz, x, d, y, AIR);
                boolean prem = k >= K - 3;
                if (odd)
                    L(j, bz0, oz, x, d, k + 1, asl ? aisle : prem ? premium : seat);
                else if (prem && !asl)
                    L(j, bz0, oz, x, d, k + 1, carpet);
            }
            // 席の後ろのラウンジ(屋根つきの広い通路)。床は市松、中央に赤い絨毯
            for (int d = R; d <= RB; d++) {
                L(j, bz0, oz, x, d, -1, SOIL);
                for (int y = 0; y <= K - 1; y++)
                    L(j, bz0, oz, x, d, y, WHITE);
                L(j, bz0, oz, x, d, K, ((x + d) % 2 == 0) ? floorA : floorB);
                for (int y = K + 1; y <= ry + 12; y++)
                    L(j, bz0, oz, x, d, y, AIR);
            }
            if (x >= x0 + 2 && x <= x1 - 2)
                L(j, bz0, oz, x, R + 2, K + 1, carpet);
            // ラウンジの前縁の手すり(通路の位置は空ける)
            if (!asl)
                L(j, bz0, oz, x, R, K + 1, RAIL);
            // 後ろの壁: 白い柱とガラス窓、最上段は光る帯(夜に映える)
            for (int y = K + 1; y <= ry - 1; y++) {
                BlockState s;
                if ((x - x0) % 4 == 0)
                    s = pillar;
                else if (y == ry - 1)
                    s = LAMP;
                else if (y >= K + 2 && y <= K + 5)
                    s = GLASS;
                else
                    s = WHITE;
                L(j, bz0, oz, x, RB, y, s);
            }
            // 屋根の張り出し(前の3ブロック)の下は、地面まで空ける。ここに何も置かないと、「浮いている部分の下を石で埋める」処理が
            // 屋根の高さから地面まで石で埋めてしまい、観覧席からコースが見えなくなる(石の壁ができる)
            for (int d = -3; d <= -1; d++) {
                L(j, bz0, oz, x, d, -1, SOIL);
                L(j, bz0, oz, x, d, 0, GRASS);
                for (int y = 1; y <= ry - 1; y++)
                    L(j, bz0, oz, x, d, y, AIR);
            }
            // 大屋根(前へ3ブロック張り出す)。縁は白(6ごとに金)、下に照明
            for (int d = -3; d <= RB + 1; d++) {
                BlockState s = d == -3 ? ((x - x0) % 6 == 0 ? gold : WHITE) : (d == RB + 1 ? WHITE : roof);
                L(j, bz0, oz, x, d, ry, s);
                if (d >= 0 && d <= RB - 1 && (x - x0) % 6 == 3 && (d % 7 == 3 || d == RB - 2))
                    L(j, bz0, oz, x, d, ry - 1, LAMP);
            }
            L(j, bz0, oz, x, -3, ry + 1, ((x - x0) % 2 == 0) ? Blocks.SMOOTH_QUARTZ_SLAB.defaultBlockState() : AIR); // 前縁の胸壁
            if ((x - x0) % 8 == 4) { // ラウンジ前縁の柱(屋根を支える)
                for (int y = K + 1; y <= ry - 1; y++)
                    L(j, bz0, oz, x, R, y, pillar);
            }
        }
        // 両端の袖壁(席の高さに沿う壁)とラウンジの側壁
        for (int x : new int[] { x0, x1 }) {
            for (int d = 0; d < R; d++)
                for (int y = d / 2 + 2; y <= d / 2 + 4; y++)
                    L(j, bz0, oz, x, d, y, (d % 8 == 0) ? pillar : WHITE);
            for (int d = R; d <= RB; d++)
                for (int y = K + 1; y <= ry - 1; y++)
                    L(j, bz0, oz, x, d, y, (d == R || d == RB) ? pillar : (y >= K + 2 && y <= K + 5 ? GLASS : WHITE));
        }
        // 屋根の上の旗竿
        for (int x = x0 + 4; x <= x1 - 4; x += 12) {
            for (int y = 1; y <= 5; y++)
                L(j, bz0, oz, x, RB, ry + y, Blocks.BIRCH_FENCE.defaultBlockState());
            L(j, bz0, oz, x + 1, RB, ry + 5, ((x - x0) / 12) % 2 == 0 ? RED_WOOL : WHITE_WOOL);
            L(j, bz0, oz, x + 2, RB, ry + 5, ((x - x0) / 12) % 2 == 0 ? RED_WOOL : WHITE_WOOL);
            L(j, bz0, oz, x, RB, ry + 6, gold);
        }
        // 両端の塔(主スタンドだけ)
        if (main) {
            for (int side = 0; side < 2; side++) {
                int tx0 = side == 0 ? x0 - 6 : x1 + 2, tx1 = tx0 + 4;
                for (int x = tx0; x <= tx1; x++)
                    for (int d = R - 2; d <= RB + 3; d++) {
                        boolean edge = x == tx0 || x == tx1 || d == R - 2 || d == RB + 3;
                        L(j, bz0, oz, x, d, -1, SOIL);
                        for (int y = 0; y <= ry + 9; y++) {
                            BlockState s;
                            if (!edge)
                                s = y <= K ? WHITE : AIR;
                            else if ((x == tx0 || x == tx1) && (d == R - 2 || d == RB + 3))
                                s = pillar;
                            else if (y > K + 1 && y % 5 >= 2 && y % 5 <= 3)
                                s = GLASS;
                            else
                                s = WHITE;
                            L(j, bz0, oz, x, d, y, s);
                        }
                        L(j, bz0, oz, x, d, ry + 10, edge ? gold : LAMP);
                        L(j, bz0, oz, x, d, ry + 11, edge && (x + d) % 2 == 0 ? Blocks.SMOOTH_QUARTZ_SLAB.defaultBlockState() : AIR);
                    }
                int tcx = (tx0 + tx1) / 2, tcd = (R - 2 + RB + 3) / 2;
                for (int y = 12; y <= 16; y++)
                    L(j, bz0, oz, tcx, tcd, ry + y - 1, y == 16 ? gold : Blocks.BIRCH_FENCE.defaultBlockState());
            }
        }
        // 入口: 裏の大階段 → 扉口 → ラウンジ(赤い絨毯)。観客席に入れるのは主スタンドだけ(ダートの小スタンドは前から)
        if (main) {
            for (int[] en : entrances(cx, len)) {
                int hw = en[1];
                for (int x = en[0] - hw - 1; x <= en[0] + hw + 1; x++) {
                    boolean side = x == en[0] - hw - 1 || x == en[0] + hw + 1;
                    if (side) {
                        for (int y = K + 1; y <= ry - 1; y++)
                            L(j, bz0, oz, x, RB, y, y == K + 3 ? LAMP : pillar);
                    } else {
                        for (int y = H; y <= H + 2; y++)
                            L(j, bz0, oz, x, RB, y, AIR);
                        L(j, bz0, oz, x, RB, H + 3, x == en[0] ? LAMP : gold);
                        for (int d = R; d < RB; d++)
                            L(j, bz0, oz, x, d, K + 1, carpet);
                        L(j, bz0, oz, x, R, K + 1, carpet); // 手すりを抜く
                    }
                    // 裏の大階段: 扉口に向かって登る。段の下は詰め、両脇は白い壁+欄干+灯り
                    for (int k = 1; k <= H - 1; k++) {
                        int d = RB + k, sy = H - k;
                        L(j, bz0, oz, x, d, -1, SOIL);
                        for (int y = 0; y < sy; y++)
                            L(j, bz0, oz, x, d, y, WHITE);
                        if (side) {
                            L(j, bz0, oz, x, d, sy, WHITE);
                            L(j, bz0, oz, x, d, sy + 1, k % 3 == 1 ? LAMP : RAIL);
                        } else {
                            L(j, bz0, oz, x, d, sy, stair(Blocks.SMOOTH_QUARTZ_STAIRS, toTrack));
                        }
                    }
                }
            }
        }
        int sx = isAisle(cx, x0) ? cx + 1 : cx;
        BlockPos top = j.lp(sx, bz0 + oz * (R - 1), K + 1);
        j.v.spots.put(key, new int[] { top.getX(), top.getY(), top.getZ() });
        j.v.spots.put(key + "_dim", new int[] { len, R, K });
        return g;
    }

    // ------------------------------------------------------------------
    // 券売所(モーテル)・パドック・厩舎

    private static void door(Job j, int bz0, int oz, int x, int d, int y, Direction facing, boolean rightHinge) {
        BlockState lo = Blocks.DARK_OAK_DOOR.defaultBlockState().setValue(net.minecraft.world.level.block.DoorBlock.FACING, facing)
                .setValue(net.minecraft.world.level.block.DoorBlock.HINGE,
                        rightHinge ? net.minecraft.world.level.block.state.properties.DoorHingeSide.RIGHT
                                : net.minecraft.world.level.block.state.properties.DoorHingeSide.LEFT)
                .setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                        net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER);
        L(j, bz0, oz, x, d, y, lo);
        L(j, bz0, oz, x, d, y + 1,
                lo.setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                        net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
    }

    /**
     * 券売所(モーテル)とスタンドをつなぐ豪華な屋根つき通路。観覧席の階段の途中には入らず、スタンドの「ラウンジ」
     * (席の後ろの広い通路。床の高さ K)に、東の塔を通って入る。
     * ラウンジ東の壁の扉口 → 塔の中 → 塔の東の扉(両開き) → 絨毯の大階段(東へ下る・屋根つき) → 地上の回廊(市松の床・天窓) → モーテルのロビー西の扉(両開き)。
     */
    private static void link(Job j, int bz0, int oz, int cx, int len, int R, int K, int xs) {
        int x1 = cx + len / 2, tx0 = x1 + 2, tx1 = x1 + 6;
        int dA = R + 1, dB = R + 4; // 通路の内側の幅(4)。両側の壁は R と R+5
        Direction ex = dirOf(j.lp(0, bz0, 0), j.lp(1, bz0, 0));
        if (ex == null)
            ex = Direction.EAST;
        Direction wx = ex.getOpposite();
        BlockState gold = Blocks.GOLD_BLOCK.defaultBlockState(), pillar = Blocks.QUARTZ_PILLAR.defaultBlockState();
        BlockState floorA = Blocks.SMOOTH_QUARTZ.defaultBlockState(), floorB = Blocks.POLISHED_BLACKSTONE.defaultBlockState();
        BlockState slabTop = Blocks.SMOOTH_STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
        BlockState carpet = vb("red_carpet"), skylight = vb("white_stained_glass");
        // 1) ラウンジ東の壁(x1)の扉口と、塔までの1ブロックの橋(x1+1)・塔の西の扉口(tx0)
        for (int d = dA; d <= dB; d++) {
            for (int y = K + 1; y <= K + 3; y++)
                L(j, bz0, oz, x1, d, y, AIR);
            L(j, bz0, oz, x1, d, K + 4, gold);
        }
        for (int d = R; d <= R + 5; d++) {
            L(j, bz0, oz, x1 + 1, d, -1, SOIL);
            for (int y = 0; y <= K - 1; y++)
                L(j, bz0, oz, x1 + 1, d, y, WHITE);
            boolean inner = d >= dA && d <= dB;
            L(j, bz0, oz, x1 + 1, d, K, inner ? (((d) % 2 == 0) ? floorA : floorB) : WHITE);
            for (int y = K + 1; y <= K + 4; y++)
                L(j, bz0, oz, x1 + 1, d, y, inner ? AIR : (y == K + 2 || y == K + 3 ? GLASS : WHITE));
            L(j, bz0, oz, x1 + 1, d, K + 5, inner ? skylight : gold);
        }
        for (int d = dA; d <= dB; d++) {
            for (int y = K + 1; y <= K + 3; y++)
                L(j, bz0, oz, tx0, d, y, AIR);
            L(j, bz0, oz, tx0, d, K + 4, gold);
        }
        // 2) 塔の中の床(絨毯と市松)と、塔の東の扉口 + 両開きの扉
        for (int x = x1; x <= tx1; x++)
            for (int d = dA; d <= dB; d++) {
                if (x >= tx0)
                    L(j, bz0, oz, x, d, K, ((x + d) % 2 == 0) ? floorA : floorB);
                if (d == R + 2 || d == R + 3)
                    L(j, bz0, oz, x, d, K + 1, carpet);
            }
        for (int d = dA; d <= dB; d++) {
            for (int y = K + 1; y <= K + 3; y++)
                L(j, bz0, oz, tx1, d, y, AIR);
            L(j, bz0, oz, tx1, d, K + 4, gold);
        }
        for (int t = 0; t < 4; t++)
            door(j, bz0, oz, tx1, dA + t, K + 1, wx, t % 2 == 1);
        // 塔の中に照明
        L(j, bz0, oz, tx0 + 2, R + 1, K + 4, LAMP);
        L(j, bz0, oz, tx0 + 2, R + 4, K + 4, LAMP);
        // 3) 東へ下る大階段(屋根つき)。tx1+1 〜 tx1+K。段の高さ surf = K - i(最後は地上 0)
        BlockState stA = stair(Blocks.SMOOTH_QUARTZ_STAIRS, wx), stB = stair(Blocks.RED_NETHER_BRICK_STAIRS, wx);
        for (int i = 1; i <= K; i++) {
            int x = tx1 + i, surf = K - i;
            for (int d = R; d <= R + 5; d++) {
                boolean wallCol = d == R || d == R + 5;
                L(j, bz0, oz, x, d, -1, SOIL);
                if (wallCol) {
                    for (int y = 0; y <= surf + 5; y++) {
                        BlockState w2 = (i % 4 == 0) ? pillar : ((y == surf + 2 || y == surf + 3) ? GLASS : WHITE);
                        L(j, bz0, oz, x, d, y, w2);
                    }
                    L(j, bz0, oz, x, d, surf + 6, gold);
                    continue;
                }
                for (int y = 0; y < surf; y++)
                    L(j, bz0, oz, x, d, y, WHITE);
                L(j, bz0, oz, x, d, surf, (d == R + 2 || d == R + 3) ? stB : stA);
                for (int y = surf + 1; y <= surf + 5; y++)
                    L(j, bz0, oz, x, d, y, AIR);
                boolean center = d == R + 2 || d == R + 3;
                L(j, bz0, oz, x, d, surf + 6, center ? skylight : slabTop);
                if (!center && i % 3 == 1)
                    L(j, bz0, oz, x, d, surf + 5, LAMP);
            }
        }
        // 4) 地上の回廊(x: tx1+K+1 〜 xs-1、d: 1 〜 R+4)。市松の床・赤い絨毯・窓・天窓・照明。東の壁はモーテル(ロビーの壁)
        int xl0 = tx1 + K + 1, xl1 = xs - 1;
        for (int x = xl0 - 1; x <= xs; x++)
            for (int d = 0; d <= R + 5; d++) {
                boolean westWall = x == xl0 - 1, eastWall = x == xs;
                boolean endWall = d == 0 || d == R + 5;
                boolean stairMouth = westWall && d >= R && d <= R + 5; // 階段ホールとつながる口(階段の最後の列)
                boolean wall = (westWall || eastWall || endWall) && !(eastWall && d <= 9) && !stairMouth; // 東の壁のロビー部分は既存の壁
                boolean skyRow = !wall && x >= xl0 + 1 && x <= xl1 - 1 && d >= 2 && d <= R + 3 && d % 4 != 0;
                if (!(eastWall && d <= 9) && !stairMouth) {
                    L(j, bz0, oz, x, d, -1, SOIL);
                    L(j, bz0, oz, x, d, 0, wall ? WHITE : (((x + d) % 2 == 0) ? floorA : floorB));
                }
                if (eastWall && d <= 9)
                    continue;
                if (stairMouth) {
                    continue; // 最後の階段の列(x = xl0-1)はそのまま
                }
                for (int y = 1; y <= 6; y++) {
                    BlockState b;
                    if (wall) {
                        boolean corner = (westWall || eastWall) && endWall;
                        b = corner || ((x + d) % 5 == 0) ? pillar : (y >= 2 && y <= 4 ? GLASS : WHITE);
                    } else
                        b = AIR;
                    L(j, bz0, oz, x, d, y, b);
                }
                BlockState rf = wall ? gold : skyRow ? skylight : slabTop;
                L(j, bz0, oz, x, d, 7, rf);
                if (!wall && (x - xl0) % 2 == 1 && d % 5 == 2)
                    L(j, bz0, oz, x, d, 6, LAMP);
            }
        // 床の中央に赤い絨毯(回廊の長い方向と、階段への曲がり角)
        int xm = (xl0 + xl1) / 2;
        for (int d = 1; d <= R + 4; d++)
            L(j, bz0, oz, xm, d, 1, carpet);
        for (int x = xl0; x <= xl1; x++)
            for (int d = R + 2; d <= R + 3; d++)
                L(j, bz0, oz, x, d, 1, carpet);
        for (int x = xm; x <= xs; x++)
            for (int d = 4; d <= 5; d++)
                L(j, bz0, oz, x, d, 1, carpet);
        // 壁際の観葉植物と、並ぶ照明柱
        for (int d = 3; d <= R + 1; d += 4) {
            L(j, bz0, oz, xl0, d, 1, Blocks.POTTED_FERN.defaultBlockState());
            if (d > 9)
                L(j, bz0, oz, xl1, d, 1, Blocks.POTTED_FERN.defaultBlockState());
        }
        // 5) モーテルのロビー西の壁(xs)に出入口(幅4)と、両開きの扉
        for (int d = 3; d <= 6; d++) {
            for (int y = 1; y <= 3; y++)
                L(j, bz0, oz, xs, d, y, AIR);
            L(j, bz0, oz, xs, d, 4, gold);
        }
        for (int t = 0; t < 4; t++)
            door(j, bz0, oz, xs, 3 + t, 1, ex, t % 2 == 1);
        // 回廊と階段ホールの境を示す門(金の梁)
        for (int d = R + 1; d <= R + 4; d++)
            L(j, bz0, oz, xl0 - 1, d, 5, gold);
    }

    /** モーテルの左端 x。スタンド(両端の塔)の外側。 */
    private static int motelX0(int cx, int len, int scale) {
        // スタンド東端の塔(+6)の先に、東へ下る大階段(段数 K = 6+2*scale)と、地上の回廊(幅5)を置いた先
        return cx + len / 2 + 6 + (6 + 2 * scale) + 6;
    }

    /** モーテル全体の奥行き(最後の壁の d)。 */
    static final int MOTEL_DEPTH = 24;

    /**
     * 券売所(モーテル型)。手前に大きなロビー(券売機7台・端末2台・新聞スタンド・受付デスク・窓口)、
     * その奥に、中庭を挟んで勝負師の小部屋8室(窓口つき)。ロビーの奥の通路で中庭へ、中庭の反対側の通路で裏の遊歩道へ出られる。
     */
    private static void ticketHall(Job j, int cx, int bz0, int oz, int R, int scale, int len) {
        int xs = motelX0(cx, len, scale), xe = xs + 24, mid = xs + 12;
        BlockState wall = WHITE, trim = Blocks.GOLD_BLOCK.defaultBlockState(), pillar = Blocks.QUARTZ_PILLAR.defaultBlockState();
        BlockState floorA = Blocks.SMOOTH_QUARTZ.defaultBlockState(), floorB = Blocks.POLISHED_BLACKSTONE.defaultBlockState();
        BlockState slabTop = Blocks.SMOOTH_STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
        BlockState counter = Blocks.SMOOTH_QUARTZ.defaultBlockState();
        BlockState carpet = vb("red_carpet");
        // 地ならし(周りを含めて舗装)
        for (int x = xs - 2; x <= xe + 2; x++)
            for (int d = -1; d <= MOTEL_DEPTH + 1; d++) {
                L(j, bz0, oz, x, d, -1, SOIL);
                L(j, bz0, oz, x, d, 0, PAVING);
                for (int y = 1; y <= 10; y++)
                    L(j, bz0, oz, x, d, y, AIR);
            }
        // ===== ロビー(d=0..9, 内部の高さ y=1..6、屋根 y=7)
        for (int x = xs; x <= xe; x++)
            for (int d = 0; d <= 9; d++) {
                boolean edge = x == xs || x == xe || d == 0 || d == 9;
                boolean corner = (x == xs || x == xe) && (d == 0 || d == 9);
                L(j, bz0, oz, x, d, 0, ((x + d) % 2 == 0) ? floorA : floorB);
                for (int y = 1; y <= 6; y++) {
                    BlockState s = AIR;
                    if (edge) {
                        boolean window = !corner && y >= 2 && y <= 4
                                && ((x == xs || x == xe) ? d % 3 == 1 : d == 0 && (x - xs) % 4 != 0);
                        s = (x - xs) % 6 == 0 && (d == 0 || d == 9) || corner ? pillar : window ? GLASS : wall;
                    }
                    L(j, bz0, oz, x, d, y, s);
                }
                L(j, bz0, oz, x, d, 7, edge ? trim : slabTop);
                if (!edge && (x - xs) % 4 == 2 && d % 3 == 2)
                    L(j, bz0, oz, x, d, 6, LAMP); // 天井の照明
            }
        // 中央の赤い絨毯(入口 → 奥の通路)
        for (int x = mid - 1; x <= mid + 1; x++)
            for (int d = 1; d <= 8; d++)
                L(j, bz0, oz, x, d, 1, carpet);
        // 入口(正面の中央)と、奥の通路(中庭へ)
        for (int x = mid - 1; x <= mid + 1; x++)
            for (int y = 1; y <= 3; y++)
                L(j, bz0, oz, x, 0, y, AIR);
        for (int x = mid - 1; x <= mid + 1; x++)
            for (int y = 1; y <= 3; y++)
                L(j, bz0, oz, x, 9, y, AIR);
        // 正面のラチ(d=-2)に、入口の前の通用門(幅3)を開ける
        Direction tdir = dirOf(j.lp(mid, bz0, 0), j.lp(mid + 1, bz0, 0));
        if (tdir != null) {
            Direction face = tdir.getAxis() == Direction.Axis.X ? Direction.NORTH : Direction.EAST;
            BlockState gate = Blocks.BIRCH_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.FACING, face);
            for (int x = mid - 1; x <= mid + 1; x++) {
                L(j, bz0, oz, x, -2, 0, SOIL);
                L(j, bz0, oz, x, -2, 1, gate);
                L(j, bz0, oz, x, -2, 2, AIR);
            }
            // 「コース入口」の門: 石英の柱・金の梁・シーランタン(通用門の前を飾る)
            for (int sgn : new int[] { -2, 2 }) {
                L(j, bz0, oz, mid + sgn, -2, 0, SOIL);
                for (int y = 1; y <= 6; y++)
                    L(j, bz0, oz, mid + sgn, -2, y, y == 6 ? LAMP : pillar);
            }
            for (int x = mid - 1; x <= mid + 1; x++) {
                L(j, bz0, oz, x, -2, 3, AIR);
                L(j, bz0, oz, x, -2, 4, trim);
                L(j, bz0, oz, x, -2, 5, x == mid ? LAMP : RED_CONCRETE);
            }
            // 通用門の先(コース側)の1列を石の道に(コースの縁まで足元がつながる)
            for (int x = mid - 1; x <= mid + 1; x++)
                L(j, bz0, oz, x, -3, 0, PAVING);
        }
        // 正面の看板帯(赤い帯+光る灯り)
        for (int x = mid - 6; x <= mid + 6; x++) {
            L(j, bz0, oz, x, -1, 5, (x - mid) % 2 == 0 ? LAMP : RED_CONCRETE);
            L(j, bz0, oz, x, -1, 6, RED_CONCRETE);
            L(j, bz0, oz, x, -1, 7, trim);
            L(j, bz0, oz, x, -1, 4, AIR);
        }
        for (int x = mid - 6; x <= mid + 6; x += 12)
            for (int y = 1; y <= 7; y++)
                L(j, bz0, oz, x, -1, y, y == 7 ? LAMP : pillar);
        // 奥の壁沿い: 券売機7台、端末2台、新聞スタンド(機械の正面は部屋の中へ)
        int back = bz0 + oz * 8;
        for (int dx : new int[] { 2, 4, 6, 8, 16, 18, 20 })
            j.lput(xs + dx, back, 1, j.facing(ModBlocks.TICKET_MACHINE.get().defaultBlockState(), xs + dx, back, back - oz));
        for (int dx : new int[] { 22, 23 })
            j.lput(xs + dx, back, 1, j.facing(ModBlocks.TERMINAL.get().defaultBlockState(), xs + dx, back, back - oz));
        for (int dx : new int[] { 3, 7, 17, 19 })
            j.lput(xs + dx, back, 1, j.facing(ModBlocks.NEWSPAPER_STAND.get().defaultBlockState(), xs + dx, back, back - oz));
        // 受付デスク(中央の左右、手前に向けて店員が立つ)と、側壁の窓口カウンター
        for (int dx = 3; dx <= 6; dx++)
            for (int sgn : new int[] { -1, 1 }) {
                L(j, bz0, oz, mid + sgn * dx, 3, 1, counter);
                L(j, bz0, oz, mid + sgn * dx, 3, 2, Blocks.SMOOTH_QUARTZ_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM));
            }
        for (int d = 3; d <= 6; d++) {
            L(j, bz0, oz, xs + 3, d, 1, counter);
            L(j, bz0, oz, xe - 3, d, 1, counter);
        }
        // 角の観葉植物とベンチ
        for (int sgn : new int[] { 0, 1 }) {
            int px = sgn == 0 ? xs + 1 : xe - 1;
            L(j, bz0, oz, px, 1, 1, Blocks.POTTED_FERN.defaultBlockState());
            L(j, bz0, oz, px, 8, 1, Blocks.POTTED_FERN.defaultBlockState());
        }
        // ===== モーテル棟(d=9..24)。部屋の仕切りは x の 0,5,10,14,19,24。部屋の内側は 1..4, 6..9, 15..18, 20..23。通路は 11..13
        int[] walls = { 0, 5, 10, 14, 19, 24 };
        int[][] rooms = { { 1, 4 }, { 6, 9 }, { 15, 18 }, { 20, 23 } };
        // 列A: 内部 d=10..13、窓口の壁 d=14(正面は中庭側 +d)。 列B: 窓口の壁 d=19、内部 d=20..23、裏の壁 d=24
        for (int row = 0; row < 2; row++) {
            int winD = row == 0 ? 14 : 19, d0 = row == 0 ? 10 : 20, d1 = row == 0 ? 13 : 23, backD = row == 0 ? 9 : 24;
            int npcD = row == 0 ? 13 : 20; // 窓口のすぐ内側
            for (int ri = 0; ri < 4; ri++) {
                int idx = row * 4 + ri; // 0..7
                String col = SEAT_COLORS[idx];
                int rx0 = xs + rooms[ri][0], rx1 = xs + rooms[ri][1];
                for (int x = rx0; x <= rx1; x++) {
                    for (int d = d0; d <= d1; d++) {
                        L(j, bz0, oz, x, d, 0, vb(col + "_terracotta"));
                        for (int y = 1; y <= 4; y++)
                            L(j, bz0, oz, x, d, y, AIR);
                        L(j, bz0, oz, x, d, 5, wall); // 天井
                    }
                    // 窓口: カウンター(y=1)・開口(y=2..3)・まぐさ(y=4、勝負師の色)
                    L(j, bz0, oz, x, winD, 0, PAVING);
                    L(j, bz0, oz, x, winD, 1, counter);
                    L(j, bz0, oz, x, winD, 2, AIR);
                    L(j, bz0, oz, x, winD, 3, AIR);
                    L(j, bz0, oz, x, winD, 4, vb(col + "_concrete"));
                    L(j, bz0, oz, x, winD, 5, wall);
                    // 裏の壁(ロビーの奥の壁 / 外壁)
                    for (int y = 1; y <= 4; y++)
                        L(j, bz0, oz, x, backD, y, row == 1 && (y == 1 || y == 2) ? Blocks.BOOKSHELF.defaultBlockState() : wall);
                    L(j, bz0, oz, x, backD, 5, wall);
                    // 部屋の灯り(天井から吊るしたランタン)と、手前の机
                    if (x == (rx0 + rx1) / 2)
                        L(j, bz0, oz, x, (d0 + d1) / 2, 4, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
                }
                // 机(勝負師の斜め後ろ)。窓口の前は空けておく
                L(j, bz0, oz, rx1, row == 0 ? d0 : d1, 1, Blocks.LECTERN.defaultBlockState());
                // 窓口の上の看板灯(部屋の番号がわかるように、まぐさの上に光る石)
                for (int x = rx0; x <= rx1; x++)
                    L(j, bz0, oz, x, winD, 6, (x == rx0 || x == rx1) ? vb(col + "_concrete") : LAMP);
            }
            // 仕切りの壁(部屋と部屋の間、通路の両脇)
            for (int w : walls)
                for (int d = (row == 0 ? 9 : 19); d <= (row == 0 ? 14 : 24); d++)
                    for (int y = 0; y <= 5; y++)
                        L(j, bz0, oz, xs + w, d, y, y == 0 ? PAVING : (w == 0 || w == 24) && y >= 2 && y <= 3 && d % 2 == 0 ? GLASS : wall);
            // 通路(部屋の列を貫く 3 ブロック): 床と天井と灯り
            for (int x = xs + 11; x <= xs + 13; x++)
                for (int d = (row == 0 ? 9 : 19); d <= (row == 0 ? 14 : 24); d++) {
                    L(j, bz0, oz, x, d, 0, PAVING);
                    for (int y = 1; y <= 4; y++)
                        L(j, bz0, oz, x, d, y, AIR);
                    L(j, bz0, oz, x, d, 5, d % 3 == 0 && x == mid ? LAMP : wall);
                }
            if (row == 0) { // ロビー奥の壁 d=9 の通路を空ける(上のロビー側で空けた分と同じ)
                for (int x = xs + 11; x <= xs + 13; x++)
                    for (int y = 1; y <= 3; y++)
                        L(j, bz0, oz, x, 9, y, AIR);
            } else { // 裏の壁 d=24 に出口
                for (int x = xs + 11; x <= xs + 13; x++)
                    for (int y = 1; y <= 3; y++)
                        L(j, bz0, oz, x, 24, y, AIR);
                for (int x = xs + 11; x <= xs + 13; x++)
                    L(j, bz0, oz, x, 24, 4, trim);
            }
            // 窓口側の庇(1ブロック): 中庭に向かって張り出す
            int eaveD = row == 0 ? 15 : 18;
            for (int x = xs; x <= xe; x++) {
                if (x >= xs + 10 && x <= xs + 14)
                    continue;
                L(j, bz0, oz, x, eaveD, 5, slabTop);
                int off = x - xs;
                if (off == 0 || off == 5 || off == 19 || off == 24)
                    for (int y = 1; y <= 4; y++)
                        L(j, bz0, oz, x, eaveD, y, y == 4 ? LAMP : pillar);
            }
        }
        // 外壁の屋根の縁(金)
        for (int x = xs; x <= xe; x++) {
            L(j, bz0, oz, x, 24, 6, trim);
        }
        // ===== 中庭(d=15..18、空が見える): 床の模様、花壇、灯り
        for (int x = xs; x <= xe; x++)
            for (int d = 15; d <= 18; d++) {
                L(j, bz0, oz, x, d, 0, (d == 16 || d == 17) ? ((x + d) % 2 == 0 ? floorA : floorB) : PAVING);
            }
        for (int x = xs + 3; x <= xe - 3; x += 6) {
            L(j, bz0, oz, x, 16, 1, Blocks.COBBLESTONE_WALL.defaultBlockState());
            L(j, bz0, oz, x, 16, 2, Blocks.LANTERN.defaultBlockState());
            L(j, bz0, oz, x, 17, 1, Blocks.POTTED_RED_TULIP.defaultBlockState());
        }
        // ===== スポット(窓口の勝負師が立つ場所 = 部屋の窓口のすぐ内側の中央)
        for (int row = 0; row < 2; row++)
            for (int ri = 0; ri < 4; ri++) {
                int px = xs + (rooms[ri][0] + rooms[ri][1]) / 2;
                BlockPos p = j.lp(px, bz0 + oz * (row == 0 ? 13 : 20), 1);
                j.v.spots.put("npc_tipster" + (row * 4 + ri + 1), new int[] { p.getX(), p.getY(), p.getZ() });
            }
        BlockPos t = j.lp(mid, bz0 + oz * 3, 1);
        j.v.spots.put("terminal", new int[] { t.getX(), t.getY(), t.getZ() });
        if (!j.ug) // 地下競馬場には闇市は無い(世界の底で、床を掘り下げられない)
            secretRoom(j, bz0, oz, xs, mid);
    }

    /**
     * 地下の怪しい部屋(券売所のロビーの真下)。入口は、券売機の並ぶ奥の壁のすみにある棚(blk_door)。
     * 裏パスポートを持った持ち主が右クリックしたときだけ開く(サーバー側で判定。持っていなければ何も起きない・何も表示しない)。
     * 中は豪華な内装で、怪しい商店(強いエサ)と地下の勝負師が立つ。NPC の名札は地上から透けて見えないよう、サーバー側で非表示にしている。
     * 地上の部屋とは壁・床で完全に分けてあり(窓なし)、音も光も外へ漏れない。
     */
    private static void secretRoom(Job j, int bz0, int oz, int xs, int mid) {
        BlockState brick = Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(), floor = Blocks.POLISHED_BLACKSTONE.defaultBlockState();
        BlockState gold = Blocks.GOLD_BLOCK.defaultBlockState(), carpet = vb("red_carpet"), shelf = Blocks.BOOKSHELF.defaultBlockState();
        int x0 = xs + 3, x1 = xs + 21, d0 = 0, d1 = 9, yF = -6, yC = -1;
        for (int x = x0; x <= x1; x++)
            for (int d = d0; d <= d1; d++) {
                boolean edge = x == x0 || x == x1 || d == d0 || d == d1;
                L(j, bz0, oz, x, d, yF, floor);
                for (int y = yF + 1; y < yC; y++)
                    L(j, bz0, oz, x, d, y, edge ? brick : AIR);
                L(j, bz0, oz, x, d, yC, brick);
            }
        // 床の赤い絨毯と金の縁
        for (int x = x0 + 2; x <= x1 - 2; x++)
            for (int d = 2; d <= 7; d++)
                L(j, bz0, oz, x, d, yF + 1, (x == x0 + 2 || x == x1 - 2 || d == 2 || d == 7) ? vb("black_carpet") : carpet);
        // 柱と灯り
        for (int x : new int[] { x0 + 1, x1 - 1, mid - 3, mid + 3 })
            for (int d : new int[] { d0 + 1, d1 - 1 })
                for (int y = yF + 1; y < yC; y++)
                    L(j, bz0, oz, x, d, y, y == yC - 1 ? gold : Blocks.QUARTZ_PILLAR.defaultBlockState());
        for (int x = x0 + 3; x <= x1 - 3; x += 4)
            for (int d : new int[] { 3, 6 })
                L(j, bz0, oz, x, d, yC - 1, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
        // 商店のカウンター(奥) と、勝負師の机
        for (int x = mid - 2; x <= mid + 2; x++)
            L(j, bz0, oz, x, 7, yF + 1, Blocks.POLISHED_BLACKSTONE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP));
        for (int x = mid - 2; x <= mid + 2; x++)
            for (int y = yF + 2; y <= yF + 3; y++)
                L(j, bz0, oz, x, d1, y, shelf);   // 商店の背の棚
        L(j, bz0, oz, x0 + 3, 7, yF + 1, Blocks.LECTERN.defaultBlockState());
        L(j, bz0, oz, x1 - 3, 7, yF + 1, Blocks.LECTERN.defaultBlockState());
        L(j, bz0, oz, x0 + 3, 3, yF + 1, Blocks.LECTERN.defaultBlockState());
        // 出口の棚(中から開ける。裏パスポートは要らない)
        for (int y = yF + 1; y <= yF + 2; y++)
            L(j, bz0, oz, mid, d0, y, shelf);
        // 入口の棚: ロビーの奥の壁、券売機と通路のあいだ。見た目は、ふつうの棚
        for (int y = 1; y <= 2; y++)
            L(j, bz0, oz, xs + 10, 8, y, shelf);
        // 地下競馬場へ続く特別な扉: 黒曜石の枠と泣く黒曜石の扉(東の壁ぎわ)。ランク3以上の裏パスポートを持って右クリック
        for (int y = yF + 1; y <= yF + 3; y++) {
            L(j, bz0, oz, x1 - 1, 4, y, Blocks.OBSIDIAN.defaultBlockState());
            L(j, bz0, oz, x1 - 1, 6, y, Blocks.OBSIDIAN.defaultBlockState());
        }
        L(j, bz0, oz, x1 - 1, 5, yF + 3, Blocks.OBSIDIAN.defaultBlockState());
        L(j, bz0, oz, x1 - 1, 5, yF + 1, Blocks.CRYING_OBSIDIAN.defaultBlockState());
        L(j, bz0, oz, x1 - 1, 5, yF + 2, Blocks.CRYING_OBSIDIAN.defaultBlockState());
        L(j, bz0, oz, x1 - 1, 3, yF + 1, Blocks.SHROOMLIGHT.defaultBlockState());
        L(j, bz0, oz, x1 - 1, 7, yF + 1, Blocks.SHROOMLIGHT.defaultBlockState());
        // スポット
        putSpot(j, "ug_door", j.lp(x1 - 1, bz0 + oz * 5, yF + 1));
        putSpot(j, "blk_door", j.lp(xs + 10, bz0 + oz * 8, 1));
        putSpot(j, "blk_up", j.lp(xs + 10, bz0 + oz * 6, 1));
        putSpot(j, "blk_in", j.lp(mid, bz0 + oz * 3, yF + 1));
        putSpot(j, "blk_out", j.lp(mid, bz0 + oz * d0, yF + 1));
        putSpot(j, "ug_shop", j.lp(mid, bz0 + oz * 8, yF + 1));
        putSpot(j, "ug_tip1", j.lp(x0 + 2, bz0 + oz * 7, yF + 1));
        putSpot(j, "ug_tip2", j.lp(x1 - 2, bz0 + oz * 7, yF + 1));
        putSpot(j, "ug_tip3", j.lp(x0 + 2, bz0 + oz * 3, yF + 1));
        // 見た目の少しちがう観客(裏パスポートを売る人)。券売機のそば
        putSpot(j, "npc_odd", j.lp(xs + 14, bz0 + oz * 6, 1));
    }

    /** パドック: 周回路(土の道)と芝の中庭、白い柵(スタンド側に出入口)、街灯と並木。 */
    private static void paddock(Job j, int cx, int cz, int oz, Random rnd) {
        int r = 10;
        for (int dx = -r - 1; dx <= r + 1; dx++)
            for (int dz = -r - 1; dz <= r + 1; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > r + 0.7)
                    continue;
                BlockState floor = d >= 6 && d <= 8.5 ? Blocks.DIRT_PATH.defaultBlockState() : GRASS;
                j.lput(cx + dx, cz + dz, -1, SOIL);
                j.lput(cx + dx, cz + dz, 0, floor);
                for (int y = 1; y <= 4; y++)
                    j.lput(cx + dx, cz + dz, y, AIR);
                boolean gate = Math.abs(dx) <= 1 && dz != 0 && Math.abs(dz) * 2 > r; // スタンド側と、厩舎側の2か所の出入口
                if (d > r - 0.6 && !gate) {
                    j.lput(cx + dx, cz + dz, 1, RAIL);
                    if ((dx + dz + 100) % 6 == 0)
                        j.lput(cx + dx, cz + dz, 2, Blocks.LANTERN.defaultBlockState());
                }
            }
        // 中庭の花壇
        flowerBed(j, cx - 2, cz - 2, 5, 5, rnd);
        // 並木(スタンド側の出入口は避ける)
        for (int a = 0; a < 360; a += 24) {
            int dx = (int) Math.round(Math.cos(Math.toRadians(a)) * (r + 3)),
                    dz = (int) Math.round(Math.sin(Math.toRadians(a)) * (r + 3));
            if (Math.abs(dx) <= 3 && Math.abs(dz) * 2 > r)
                continue;
            tree(j, cx + dx, cz + dz, rnd);
        }
    }

    /**
     * 厩舎: ワールド軸に平行な切妻屋根の馬小屋(RaceDirector の stableSpot は +x へ 2.5 間隔、8頭で折り返し +z へ
     * 3)。
     */
    private static void stable(Job j, BlockPos a, int oz) {
        int by = j.base.getY();
        BlockState log = Blocks.DARK_OAK_LOG.defaultBlockState(), plank = Blocks.DARK_OAK_PLANKS.defaultBlockState();
        BlockState half = Blocks.DARK_OAK_FENCE.defaultBlockState();
        for (int x = -2; x <= 22; x++)
            for (int z = -3; z <= 7; z++) {
                // oz<0 のときは、手前(パドック側)の壁が +z 側に来るよう、z を折り返して置く
                int wx = a.getX() + x, wz = a.getZ() + (oz > 0 ? z : 4 - z);
                j.put(wx, by - 1, wz, SOIL);
                boolean inside = z >= -2 && z <= 6;
                j.put(wx, by, wz, inside ? ((x + z) % 5 == 0 ? Blocks.HAY_BLOCK.defaultBlockState()
                        : Blocks.COARSE_DIRT.defaultBlockState()) : GRASS);
                for (int y = 1; y <= 10; y++)
                    j.put(wx, by + y, wz, AIR);
                int k = Math.abs(z - 2);
                // 屋根: 軒(k=5)から棟(k=0)へ1段ずつ上がる
                int ry = 9 - k;
                if (k == 0)
                    j.put(wx, by + ry, wz, plank);
                else
                    j.put(wx, by + ry, wz, stair(Blocks.DARK_OAK_STAIRS,
                            (z < 2) == (oz > 0) ? Direction.SOUTH : Direction.NORTH));
                if (!inside)
                    continue;
                boolean endWall = x == -2 || x == 22;
                boolean pillar = (x == -2 || x == 22 || (x + 2) % 8 == 0) && (z == -2 || z == 6);
                if (pillar) {
                    for (int y = 1; y <= 4; y++)
                        j.put(wx, by + y, wz, log);
                    continue;
                }
                if (z == 6) { // 奥の壁(白、明かり取りの窓)
                    for (int y = 1; y <= 4; y++)
                        j.put(wx, by + y, wz, (y == 3 && (x + 2) % 4 == 2) ? GLASS : WHITE);
                } else if (z == -2) { // 手前は腰壁(馬が顔を出せる)。中央の3ブロックはパドックからの通路で、開けておく
                    if (x >= 9 && x <= 11)
                        j.put(wx, by + 1, wz, AIR);
                    else
                        j.put(wx, by + 1, wz, half);
                } else if (endWall) { // 妻壁(出入口は中央3ブロック)
                    boolean door = z >= 1 && z <= 3;
                    for (int y = 1; y <= 8 - k; y++) {
                        if (door && y <= 3)
                            continue;
                        j.put(wx, by + y, wz, WHITE);
                    }
                }
                // 梁の下の吊りランタン
                if (z == 2 && (x + 2) % 6 == 3)
                    j.put(wx, by + 8, wz, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
                // 厩舎の中は、見えない明かり(光源ブロック)で明るくする
                if (z == 2 && (x + 2) % (j.ug ? 2 : 4) == 0)
                    j.put(wx, by + 6, wz, Blocks.LIGHT.defaultBlockState());
                if (j.ug && (z == 0 || z == 4) && (x + 2) % 3 == 0)
                    j.put(wx, by + 4, wz, Blocks.LIGHT.defaultBlockState());
            }
        // 妻壁の上の三角部分(床に近い順に切り妻の隙間を埋める)
        for (int x : new int[] { -2, 22 })
            for (int z = -2; z <= 6; z++) {
                int k = Math.abs(z - 2);
                for (int y = 5; y <= 8 - k; y++)
                    j.put(a.getX() + x, by + y, a.getZ() + (oz > 0 ? z : 4 - z), WHITE);
            }
    }

    // ------------------------------------------------------------------ 景観

    /** 木(オーク風)。足元を芝にならし、葉は自然に枯れない設定にする。 */
    private static void tree(Job j, int bx, int bz, Random rnd) {
        if (j.ug)
            return; // 地下には木も花も無い
        if (j.custom && (Math.floorMod(bx / 9 + bz, 2) == 0)) { // カスタム競馬場: 並木は桜と普通の木を交互に
            cherryTree(j, bx, bz, 5 + rnd.nextInt(2));
            return;
        }
        int h = 4 + rnd.nextInt(2);
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++) {
                if (dx * dx + dz * dz > 5)
                    continue;
                j.lput(bx + dx, bz + dz, -1, SOIL);
                j.lput(bx + dx, bz + dz, 0, GRASS);
                for (int y = 1; y <= h + 3; y++)
                    j.lput(bx + dx, bz + dz, y, AIR);
            }
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++)
                for (int dy = h - 2; dy <= h + 1; dy++) {
                    int ddy = dy - (h - 1);
                    if (dx * dx + dz * dz + ddy * ddy <= 6)
                        j.lput(bx + dx, bz + dz, dy, LEAVES);
                }
        for (int y = 1; y <= h; y++)
            j.lput(bx, bz, y, Blocks.OAK_LOG.defaultBlockState());
    }

    private static void flowerBed(Job j, int bx, int bz, int w, int d, Random rnd) {
        if (j.ug)
            return; // 地下には木も花も無い
        for (int x = 0; x < w; x++)
            for (int z = 0; z < d; z++) {
                j.lput(bx + x, bz + z, -1, SOIL);
                j.lput(bx + x, bz + z, 0, GRASS);
                j.lput(bx + x, bz + z, 1, rnd.nextInt(10) < 8 ? FLOWERS[rnd.nextInt(FLOWERS.length)] : AIR);
            }
    }

    /** 内馬場: 池と木立(東京競馬場の庭園風)と、スタンドに向けた大型ビジョン。 */
    private static void infield(Job j, CourseLayout main, double[] sh, double o, int oz, Random rnd,
            double dirtInset) {
        double mpb = j.mpb;
        // 大型ビジョン: 内ラチの内側9ブロック、ゴール板の少し手前。スタンド側(+oz)に向ける。
        // 黒い壁(内側は幅17×高さ8)の手前に、文字を映す表示(VisionService)を重ねる。
        int sx = (int) Math.round((main.finishU() + sh[0]) / mpb) - 20;
        int sz = (int) Math.round((sh[1] - oz * dirtInset) / mpb) - oz * 9;
        for (int x = sx - 11; x <= sx + 11; x++)
            for (int z = sz - 2; z <= sz + 2; z++) {
                j.lput(x, z, -1, SOIL);
                j.lput(x, z, 0, GRASS);
                for (int y = 1; y <= 16; y++)
                    j.lput(x, z, y, AIR);
            }
        for (int x = sx - 9; x <= sx + 9; x++)
            for (int y = 4; y <= 13; y++) {
                boolean frame = x == sx - 9 || x == sx + 9 || y == 4 || y == 13;
                BlockState s = frame ? DARK_GRAY_CONCRETE : BLACK_CONCRETE;
                j.lput(x, sz, y, s);
                j.lput(x, sz - oz, y, DARK_GRAY_CONCRETE); // 裏の骨組み
            }
        for (int x : new int[] { sx - 6, sx + 6 })
            for (int y = 1; y <= 3; y++)
                j.lput(x, sz, y, Blocks.QUARTZ_PILLAR.defaultBlockState());
        // 表示の位置: 壁の手前(スタンド側)のブロックの中心、壁の高さの真ん中。向きは壁から観客席へ。
        BlockPos vf = j.lp(sx, sz + oz, 0), vw = j.lp(sx, sz, 0);
        j.v.spots.put("vision", new int[] { vf.getX(), j.base.getY() + 9, vf.getZ() });
        j.v.spots.put("vision_dir",
                new int[] { Integer.signum(vf.getX() - vw.getX()), 0, Integer.signum(vf.getZ() - vw.getZ()) });
        if (j.ug || j.custom)
            return; // 地下は池のかわりに、ugCavern がマグマとネザー風の地形を作る。カスタムは customLake が湖を作る
        // 池
        double[] mc = main.center();
        double[] cw = { mc[0] + sh[0], mc[1] + sh[1] };
        int px = (int) Math.round(cw[0] / mpb), pz = (int) Math.round(cw[1] / mpb);
        int pr = (int) Math.min(7, main.geoRadius() / mpb / 5);
        if (pr < 3)
            return;
        for (int dx = -pr - 4; dx <= pr + 4; dx++)
            for (int dz = -pr - 4; dz <= pr + 4; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > pr + 3.5)
                    continue;
                j.lput(px + dx, pz + dz, -2, SOIL);
                for (int y = 1; y <= 6; y++)
                    j.lput(px + dx, pz + dz, y, AIR);
                if (d <= pr) {
                    j.lput(px + dx, pz + dz, -1, Blocks.SAND.defaultBlockState());
                    j.lput(px + dx, pz + dz, 0, Blocks.WATER.defaultBlockState());
                } else if (d <= pr + 1.4) {
                    j.lput(px + dx, pz + dz, -1, SOIL);
                    j.lput(px + dx, pz + dz, 0, Blocks.SAND.defaultBlockState());
                } else {
                    j.lput(px + dx, pz + dz, -1, SOIL);
                    j.lput(px + dx, pz + dz, 0, GRASS);
                }
            }
        for (int a = 20; a < 360; a += 60) {
            tree(j, px + (int) Math.round(Math.cos(Math.toRadians(a)) * (pr + 5)),
                    pz + (int) Math.round(Math.sin(Math.toRadians(a)) * (pr + 5)), rnd);
        }
    }
}