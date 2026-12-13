package com.keiba.mc.world;

import com.keiba.core.CourseLayout;
import com.keiba.core.Entrant;
import com.keiba.core.RaceDef;
import com.keiba.core.VisionLayout;
import com.keiba.core.Venue;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.*;

/**
 * レースごとの発馬機(スタートゲート)。距離・馬場でスタート位置が変わるので、レースのたびにスタート地点へ建てる。
 * 各馬の位置は VenueGeometry#gateStall と同じ(内ラチ側から馬番順)。枠ごとの色の梁をつけ、前は鉄格子の扉。
 * 発走したら扉(前面)を外し、数秒後に残りも撤去する。置くのは空気のところだけで、撤去も自分が置いたところだけ。
 * UNVERIFIED: 26.x の実機では未確認。
 */
public final class StartGateBuilder {
    private StartGateBuilder() {
    }

    /** 建てたゲート。front=前面の扉と梁(発走で外す)、rest=残り(数秒後に外す)。 */
    public static final class Gate {
        public final ServerLevel lv;
        public final List<BlockPos> front = new ArrayList<>();
        public final List<BlockPos> rest = new ArrayList<>();
        public boolean opened;
        public long removeAt;
        /** 一緒に消す表示エンティティ(ゴールの文字など)を消すコマンド。空なら何もしない。 */
        public String killCmd = "";

        Gate(ServerLevel lv) {
            this.lv = lv;
        }
    }

    private static final String[] FRAME_COLORS = { "white", "black", "red", "blue", "yellow", "green", "orange",
            "pink" }; // 枠番の色(JRAと同じ)

    private static BlockState vb(String id) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK
                .getValue(net.minecraft.resources.Identifier.fromNamespaceAndPath("minecraft", id)).defaultBlockState();
    }

    /** ゲートを建てる。 */
    public static Gate build(ServerLevel lv, Venue v, RaceDef def, List<Entrant> field) {
        Gate g = new Gate(lv);
        CourseLayout c = v.course(def.surface);
        double mpb = VenueGeometry.metersPerBlock();
        int n = Math.max(1, field.size());
        double u0 = c.startU(def.distance);
        double usable = Math.max(4.0, c.width - 3.0);
        // 馬は u0-1 に立つ。後ろの壁は馬の尻の後ろ、前の扉は鼻先の前
        double uRear = u0 - 1.0 - 2.2, uFront = u0 - 1.0 + 1.4;
        double lane0 = 1.5, lane1 = 1.5 + usable;
        BlockState bars = Blocks.IRON_BARS.defaultBlockState();
        BlockState beam = vb("gray_concrete");
        Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
        Set<BlockPos> frontSet = new HashSet<>();
        double step = mpb * 0.5;

        // 前後の面(レーンを横切る線)
        for (double lane = lane0; lane <= lane1 + 1e-6; lane += step) {
            for (int side = 0; side < 2; side++) {
                double u = side == 0 ? uRear : uFront;
                BlockPos p = cell(v, def, u, lane);
                for (int y = 0; y < 3; y++)
                    put(plan, frontSet, side == 1, p.above(y), bars);
                // 前の梁は、その位置の馬の枠の色にする(後ろは灰色)
                BlockState top = beam;
                if (side == 1) {
                    int stall = (int) Math.min(n - 1, Math.max(0, Math.floor((lane - lane0) / usable * n)));
                    int gate = stall < field.size() ? field.get(stall).gate : stall + 1;
                    top = vb(FRAME_COLORS[Math.floorMod(Math.max(1, gate) - 1, FRAME_COLORS.length)] + "_concrete");
                }
                put(plan, frontSet, side == 1, p.above(3), top);
            }
        }
        // 仕切り: 馬の間の壁。1ブロックに満たない幅なら間引く(2ブロック以上あけて置く)
        double last = -1e9;
        for (int k = 0; k <= n; k++) {
            double lane = lane0 + usable * k / n;
            if (k != 0 && k != n && (lane - last) / mpb < 2.0)
                continue;
            last = lane;
            for (double u = uRear; u <= uFront + 1e-6; u += step) {
                BlockPos p = cell(v, def, u, lane);
                for (int y = 0; y < 3; y++)
                    put(plan, frontSet, false, p.above(y), bars);
                put(plan, frontSet, false, p.above(3), beam);
            }
        }
        // 鉄格子のつながり(setBlock は隣接更新をしないので、周りに置く物に合わせて向きを決める)
        for (Map.Entry<BlockPos, BlockState> e : plan.entrySet()) {
            BlockState s = e.getValue();
            if (!s.is(Blocks.IRON_BARS))
                continue;
            BlockPos p = e.getKey();
            e.setValue(s.setValue(BlockStateProperties.NORTH, plan.containsKey(p.north()))
                    .setValue(BlockStateProperties.SOUTH, plan.containsKey(p.south()))
                    .setValue(BlockStateProperties.EAST, plan.containsKey(p.east()))
                    .setValue(BlockStateProperties.WEST, plan.containsKey(p.west())));
        }
        for (Map.Entry<BlockPos, BlockState> e : plan.entrySet()) {
            BlockPos p = e.getKey();
            if (!lv.isLoaded(p) || !lv.getBlockState(p).isAir())
                continue; // 何か置いてあるところには置かない(撤去もしない)
            lv.setBlock(p, e.getValue(), Block.UPDATE_CLIENTS);
            (frontSet.contains(p) ? g.front : g.rest).add(p);
        }
        return g;
    }

    private static void put(Map<BlockPos, BlockState> plan, Set<BlockPos> frontSet, boolean front, BlockPos p,
            BlockState s) {
        BlockPos q = p.immutable();
        if (!plan.containsKey(q) && front)
            frontSet.add(q); // 先に置かれた(仕切りなど)ものは、前面ではなく残りとして扱う
        plan.putIfAbsent(q, s);
    }

    /** コース上の位置(u[m], lane[m])のブロック座標。高さはコース面の1つ上。 */
    private static BlockPos cell(Venue v, RaceDef def, double u, double lane) {
        double[] p = VenueGeometry.trackPoint(v, def.surface, u, lane);
        return new BlockPos((int) Math.floor(p[0]), (int) Math.floor(p[1]), (int) Math.floor(p[2]));
    }

    /**
     * ゴールの看板(ゴール板)を建てる(レースごとに作って、終わったら消す)。実際の競馬場のように、コースをまたがず、
     * 内ラチの内側に、スタンドへ向けた大きな金縁の看板(「GOAL ゴール」)を両端の石英の柱で掲げる。
     * ゴール線にだけ細い白黒の線を引く。コースの上には何も立てないので、カメラにも馬にも邪魔にならない。
     */
    public static Gate buildGoal(ServerLevel lv, Venue v, RaceDef def) {
        Gate g = new Gate(lv);
        CourseLayout c = v.course(def.surface);
        double mpb = VenueGeometry.metersPerBlock();
        double u = c.finishU();
        double step = mpb * 0.5;
        BlockState white = vb("white_carpet"), black = vb("black_carpet");
        BlockState gold = Blocks.GOLD_BLOCK.defaultBlockState(), board = vb("black_concrete");
        BlockState lamp = Blocks.SEA_LANTERN.defaultBlockState(), post = Blocks.QUARTZ_PILLAR.defaultBlockState();
        BlockState trim = vb("chiseled_quartz_block"), red = vb("red_concrete");
        Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
        // ゴール線(市松1列)
        int ix = 0;
        for (double lane = 0; lane <= c.width + 1e-6; lane += step, ix++)
            plan.putIfAbsent(cell(v, def, u, lane), (ix % 2 == 0) ? white : black);
        // 看板は内ラチの少し内側。コースの進行方向に長く、スタンド側(コース側)へ面を向ける
        final double laneBoard = -2.5 * mpb;
        final int HALF = 6; // 柱は ±6、看板は ±5(ブロック)
        final int Y0 = 4, Y1 = 9; // 看板の高さ(下の縁 y=4 〜 上の縁 y=9)
        for (int i = -HALF; i <= HALF; i++) {
            BlockPos b = cell(v, def, u + i * mpb, laneBoard);
            if (Math.abs(i) == HALF) { // 柱: 金の台座 + 石英の柱 + 先端のランタン
                plan.putIfAbsent(b, gold);
                plan.putIfAbsent(b.above(1), gold);
                for (int y = 2; y <= Y1 + 1; y++)
                    plan.putIfAbsent(b.above(y), post);
                plan.putIfAbsent(b.above(Y1 + 2), lamp);
                continue;
            }
            boolean edge = Math.abs(i) == HALF - 1;
            for (int y = Y0; y <= Y1; y++) {
                BlockState st = (y == Y0 || y == Y1 || edge) ? gold : board;
                if (y == Y1 - 1 && !edge && i % 2 == 0)
                    st = red; // 上の縁の下に赤の飾り
                plan.putIfAbsent(b.above(y), st);
            }
            plan.putIfAbsent(b.above(Y1 + 1), i % 2 == 0 ? trim : lamp); // 看板の上の飾りと照明
            if (i % 3 == 0)
                plan.putIfAbsent(b.above(Y0 - 1), lamp); // 看板の下の照明
        }
        for (Map.Entry<BlockPos, BlockState> e : plan.entrySet()) {
            BlockPos p = e.getKey();
            if (!lv.isLoaded(p) || !lv.getBlockState(p).isAir())
                continue;
            lv.setBlock(p, e.getValue(), Block.UPDATE_CLIENTS);
            g.rest.add(p);
        }
        // 看板の文字(テキスト表示)。コース側と内馬場側の両面に、看板から少し浮かせて出す
        double[] pa = VenueGeometry.trackPoint(v, def.surface, u, laneBoard);
        double[] pb = VenueGeometry.trackPoint(v, def.surface, u, laneBoard - mpb);
        double nx = pb[0] - pa[0], nz = pb[2] - pa[2];
        double nl = Math.sqrt(nx * nx + nz * nz);
        if (nl < 1e-6) {
            nx = 0;
            nz = 1;
            nl = 1;
        }
        nx /= nl;
        nz /= nl; // (nx,nz) は内馬場の方向。コース側へ向く面はその逆
        BlockPos mid = cell(v, def, u, laneBoard);
        String tag = "keiba_goal_" + VisionLayout.safe(v.id);
        String dim = lv.dimension().identifier().toString();
        g.killCmd = "execute in " + dim + " run kill @e[type=minecraft:text_display,tag=" + tag + "]";
        final double scale = 6.0;
        double ty = mid.getY() + (Y0 + Y1 + 1) / 2.0 - 0.25 * scale / 2.0; // 看板の真ん中あたり(文字の下端が基準)
        for (int side = 0; side < 2; side++) {
            double dx = side == 0 ? -nx : nx, dz = side == 0 ? -nz : nz; // 面の向き
            double yaw = Math.toDegrees(Math.atan2(-dx, dz));
            run(lv, "execute in " + dim + " run summon minecraft:text_display " + (mid.getX() + 0.5 + dx * 0.56) + " " + ty
                    + " " + (mid.getZ() + 0.5 + dz * 0.56) + " {Tags:[\"keiba_goal\",\"" + tag + "\"],billboard:\"fixed\","
                    + "Rotation:[" + (float) yaw + "f,0f],text:{text:\"GOAL  ゴール\",color:\"gold\",bold:true},background:0,"
                    + "shadow:1b,view_range:12.0f,transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
                    + "translation:[0f,0f,0f],scale:[" + scale + "f," + scale + "f," + scale + "f]}}");
        }
        return g;
    }

    private static void run(ServerLevel lv, String cmd) {
        try {
            net.minecraft.server.MinecraftServer s = lv.getServer();
            s.getCommands().performPrefixedCommand(s.createCommandSourceStack().withSuppressedOutput(), cmd);
        } catch (RuntimeException ignored) {
        }
    }

    /** 前面の扉と梁を外す(発走)。 */
    public static void open(Gate g, long removeAt) {
        if (g == null || g.opened)
            return;
        g.opened = true;
        g.removeAt = removeAt;
        clear(g.lv, g.front);
        g.front.clear();
    }

    /** 残りを全部外す。 */
    public static void removeAll(Gate g) {
        if (g == null)
            return;
        clear(g.lv, g.front);
        clear(g.lv, g.rest);
        g.front.clear();
        g.rest.clear();
        if (!g.killCmd.isEmpty()) {
            run(g.lv, g.killCmd);
            g.killCmd = "";
        }
    }

    private static void clear(ServerLevel lv, List<BlockPos> ps) {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (BlockPos p : ps)
            if (lv.isLoaded(p) && !lv.getBlockState(p).isAir())
                lv.setBlock(p, air, Block.UPDATE_CLIENTS);
    }
}
