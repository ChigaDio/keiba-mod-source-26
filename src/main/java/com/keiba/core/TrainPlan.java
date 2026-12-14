package com.keiba.core;

import java.util.*;

/**
 * ジョブ訓練場(騎手・調教師のトレーニング施設)の設計図(Minecraft に依存しない幾何だけ)。ブロックの置き方は mc.world.TrainingBuilder。
 * ローカル座標: u=左右(入口から奥を向いて右が +u)、w=奥行き(入口の前の道が負)、h=高さ(床の上が 0)。
 * 建物は u=-16..16, w=0..44。中央が大ホール(坂路ダッシュの3レーン)、西が騎手の棟、東が調教師の棟、入口の近くが受付ロビー。
 */
public final class TrainPlan {
    private TrainPlan() {}

    public static final int HALF_WIDTH = 18;   // 外まわりを含めた左右(u=-18..18)
    public static final int W_MIN = -4, W_MAX = 48;
    public static final int HEIGHT = 12;       // 保護する高さ
    public static final int BODY_U = 16, BODY_W0 = 0, BODY_W1 = 44, WALL_H = 6, NAVE_H = 9;

    /** 種目。world=true は建物の中を走る・押すなど世界で行うもの、false は画面で遊ぶもの。 */
    public enum Game {
        GATE("ゲート反応", Jobs.Job.JOCKEY, "gate", true, "ランプがつく瞬間を狙って、ゲートのレバーを右クリック。最初の右クリックで準備、ランプが点いたらもう一度。早すぎるとフライング"),
        SPRINT("坂路ダッシュ", Jobs.Job.JOCKEY, "kick", true, "スタートの台を右クリックして、レーンの先のゴールの台まで走って右クリック。ダッシュで走るほど良い成績"),
        RHYTHM("リズム騎乗", Jobs.Job.JOCKEY, "calm", false, "手綱の合図(赤・青・黄・緑)の順番を覚えて、同じ順番で押す。ラウンドが進むほど長くなる"),
        MASH("追い比べ", Jobs.Job.JOCKEY, "pace", true, "木馬を右クリックし続けて追う。決められた時間のあいだに、何回追えたかで成績が決まる"),
        POSTS("ポスト巡り", Jobs.Job.JOCKEY, "position", true, "1番のポストから順に、最後のポストまで右クリックして回る。無駄なく内を回るほど良い成績"),
        MENU("調教メニュー判断", Jobs.Job.TRAINER, "efficiency", false, "馬の状態を見て、いちばん良い調教を選ぶ。疲労が高いときは休ませ、そうでなければ一番低い能力を鍛える"),
        EYE("馬体チェック", Jobs.Job.TRAINER, "eye", false, "並んだ馬のようすから、悪いところが2つ以上ある馬を見つける"),
        BLEND("飼葉ブレンド", Jobs.Job.TRAINER, "peak", false, "材料を組み合わせて、目標の栄養にぴったり合わせる"),
        GROWTH("成長の見極め", Jobs.Job.TRAINER, "growth", false, "馬のようすから、成長のタイプ(早熟〜晩成)を見抜く"),
        CARE("ケアの手順", Jobs.Job.TRAINER, "care", false, "状況に合った手順を、正しい順番で選ぶ");
        public final String label, stat, howto; public final Jobs.Job job; public final boolean world;
        Game(String l, Jobs.Job j, String s, boolean w, String h) { label = l; job = j; stat = s; world = w; howto = h; }
        public static Game of(String s) { for (Game g : values()) if (g.name().equalsIgnoreCase(s)) return g; return null; }
    }

    /** 台(ステーション)の種類。ブロックの kind 値になる。 */
    public enum Kind {
        DESK(null, "受付", 0), GATE(Game.GATE, "ゲート反応台", 0), SPRINT_START(Game.SPRINT, "坂路スタート台", 1), SPRINT_GOAL(Game.SPRINT, "坂路ゴール台", 2),
        MASH(Game.MASH, "追い比べ木馬", 0), POST(Game.POSTS, "ポスト", 0), RHYTHM(Game.RHYTHM, "リズム騎乗台", 0),
        MENU(Game.MENU, "メニュー判断台", 0), EYE(Game.EYE, "馬体チェック台", 0), BLEND(Game.BLEND, "飼葉ブレンド台", 0), GROWTH(Game.GROWTH, "成長見極め台", 0), CARE(Game.CARE, "ケア手順台", 0);
        public final Game game; public final String label; public final int role;
        Kind(Game g, String l, int r) { game = g; label = l; role = r; }
        public static Kind of(int i) { Kind[] k = values(); return i >= 0 && i < k.length ? k[i] : DESK; }
    }

    public static final class Station {
        public final Kind kind; public final int lane, idx, u, w, h;
        Station(Kind k, int lane, int idx, int u, int w, int h) { kind = k; this.lane = lane; this.idx = idx; this.u = u; this.w = w; this.h = h; }
    }

    private static final List<Station> STATIONS = new ArrayList<>();
    private static void st(Kind k, int lane, int idx, int u, int w) { STATIONS.add(new Station(k, lane, idx, u, w, 0)); }
    static {
        st(Kind.DESK, 0, 0, 0, 7);
        // 大ホール(中央): 坂路ダッシュ 3レーン、スタートは手前(w=11)、ゴールは奥(w=41)
        for (int lane = 0; lane < 3; lane++) { st(Kind.SPRINT_START, lane + 1, 0, -4 + 4 * lane, 11); st(Kind.SPRINT_GOAL, lane + 1, 0, -4 + 4 * lane, 41); }
        // 西(騎手の棟): ゲート反応 3、リズム騎乗 2、追い比べ 2、ポスト巡り(2コース×4ポスト)
        for (int i = 0; i < 3; i++) st(Kind.GATE, i + 1, 0, -14, 12 + 3 * i);
        st(Kind.RHYTHM, 1, 0, -14, 22); st(Kind.RHYTHM, 2, 0, -14, 24);
        st(Kind.MASH, 1, 0, -14, 28); st(Kind.MASH, 2, 0, -14, 30);
        int[][] posts = {{-12, 34}, {-8, 36}, {-12, 40}, {-8, 42}};
        for (int i = 0; i < 4; i++) st(Kind.POST, 1, i + 1, posts[i][0], posts[i][1]);
        int[][] posts2 = {{-14, 33}, {-10, 38}, {-14, 41}, {-10, 44 - 1}};
        for (int i = 0; i < 4; i++) st(Kind.POST, 2, i + 1, posts2[i][0] - 0, posts2[i][1]);
        // 東(調教師の棟): 種目ごとに2台
        Kind[] tk = {Kind.MENU, Kind.EYE, Kind.BLEND, Kind.GROWTH, Kind.CARE};
        for (int i = 0; i < 5; i++) { st(tk[i], 1, 0, 14, 12 + 6 * i); st(tk[i], 2, 0, 14, 14 + 6 * i); }
    }
    public static List<Station> stations() { return Collections.unmodifiableList(STATIONS); }

    /** ローカル(u,w,h) → ワールド。 */
    public static int[] world(int ox, int oy, int oz, int rot, int u, int w, int h) { return SaleHallPlan.world(ox, oy, oz, rot, u, w, h); }
    public static int[] local(int ox, int oz, int rot, int x, int z) { return SaleHallPlan.local(ox, oz, rot, x, z); }

    /** ワールドの座標が台なら、その台(なければ null)。 */
    public static Station stationAtWorld(int ox, int oy, int oz, int rot, int x, int y, int z) {
        int[] l = local(ox, oz, rot, x, z);
        for (Station s : STATIONS) if (s.u == l[0] && s.w == l[1] && oy + s.h == y) return s;
        return null;
    }

    /** 全体の範囲 [minX, minZ, maxX, maxZ](余白 pad つき)。 */
    public static int[] bounds(int ox, int oz, int rot, int pad) {
        int[][] c = {{-HALF_WIDTH, W_MIN}, {HALF_WIDTH, W_MIN}, {-HALF_WIDTH, W_MAX}, {HALF_WIDTH, W_MAX}};
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int[] p : c) {
            int[] w = world(ox, 0, oz, rot, p[0], p[1], 0);
            minX = Math.min(minX, w[0]); maxX = Math.max(maxX, w[0]); minZ = Math.min(minZ, w[2]); maxZ = Math.max(maxZ, w[2]);
        }
        return new int[]{minX - pad, minZ - pad, maxX + pad, maxZ + pad};
    }

    /** 入口(建物の外)を向くヨー角(度)。 */
    public static float yawToGate(int rot) { return FarmPlan.yawToGate(rot); }

    /** 2つの台のあいだの水平の距離(ブロック)。 */
    public static double dist(Station a, Station b) { return Math.sqrt((double) (a.u - b.u) * (a.u - b.u) + (double) (a.w - b.w) * (a.w - b.w)); }

    /** 同じコースのポストを番号順に並べた一覧。 */
    public static List<Station> posts(int lane) {
        List<Station> l = new ArrayList<>();
        for (Station s : STATIONS) if (s.kind == Kind.POST && s.lane == lane) l.add(s);
        l.sort(Comparator.comparingInt(s -> s.idx));
        return l;
    }
}
