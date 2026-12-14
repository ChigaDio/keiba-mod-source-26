package com.keiba.core;

import com.keiba.core.Enums.Apt;
import com.keiba.core.Enums.DistanceType;
import com.keiba.core.Enums.Style;
import com.keiba.core.Enums.Surface;
import com.keiba.core.Skill.Effect;
import com.keiba.core.Skill.EffectType;
import com.keiba.core.Skill.TargetKind;

import java.util.ArrayList;
import java.util.List;

/**
 * レースシミュレーター(15fps固定ステップ)。
 * 同じ RaceSpec(シード含む) + 同じ出走馬 + 同じスキル定義 なら、常にビット単位で同じ結果とリプレイを返す。
 * 乱数はすべて {@link Rng}(xoshiro256**) から、超越関数は StrictMath を使う。
 */
public final class RaceSimulator {

    public static final double DT = 1.0 / RaceResult.FPS;
    private static final int SECTIONS = 24;
    private static final double MAX_TIME = 420.0;

    // フェーズ係数 [脚質][序盤,中盤,終盤]
    public static final double[][] SPEED_COEF = {
        {1.063, 0.962, 0.950}, {0.972, 0.985, 0.975}, {0.932, 0.998, 0.994}, {0.931, 1.000, 1.000}};
    public static final double[][] ACCEL_COEF = {
        {1.000, 1.000, 0.996}, {0.985, 1.000, 0.996}, {0.975, 1.000, 1.000}, {0.945, 1.000, 0.997}};
    public static final double[] HP_COEF = {1.0, 1.0, 1.0, 1.0};
    /** 距離2000mからの差(km)あたりのHP係数・中盤速度係数の補正(バランス調整用)。 */
    public static final double[] HP_SLOPE = {0, 0, 0, 0};
    /**
     * 脚質バランスの調整表。すべて [脚質][BIAS_KNOTS の距離] で、距離の間は線形補間。値は Calib4(src/test)が自動調整した結果(docs/BALANCE.md)。
     *  STYLE_BIAS : 中盤・終盤の速度係数への加算(13頭・スタミナ比0.8の基準)
     *  HP_BIAS    : 最大HP係数への加算
     *  RATIO_SLOPE: スタミナ比((スタミナ)/(0.22×距離+260))が基準0.8から1上がるごとの速度係数補正
     *  FIELD_TAB  : 出走頭数(6/8/9/10/13/16/17/18頭ノット)ごとの速度係数補正(13頭=0)
     */
    public static final int[] BIAS_KNOTS = {1000, 1200, 1400, 1500, 1600, 1700, 1800, 2000, 2200, 2400, 2600, 3000, 3400, 3600};
    public static final double[][] HP_BIAS = {{0.000000, 0.000000, -0.000905, -0.001357, -0.001810, -0.000661, 0.000487, 0.002784, -0.023394, -0.049572, -0.034827, -0.005338, 0.009406, 0.009406},
        {-0.000101, -0.000101, -0.000383, -0.000524, -0.000665, -0.004026, -0.007387, -0.014110, -0.017289, -0.020468, -0.009742, 0.011710, 0.022436, 0.022436},
        {-0.000201, -0.000201, 0.000588, 0.000982, 0.001377, 0.004734, 0.008092, 0.014807, 0.021395, 0.027983, 0.038069, 0.058241, 0.068327, 0.068327},
        {0.000302, 0.000302, 0.000700, 0.000899, 0.001098, -0.000046, -0.001191, -0.003480, 0.019289, 0.042057, 0.029043, 0.003014, -0.010000, -0.010000}};
    public static final double[] MID_SLOPE = {0, 0, 0, 0};
    public static final double[][] STYLE_BIAS = {{-0.008193, -0.007907, -0.006738, -0.007217, -0.001408, -0.001628, -0.001082, -0.001325, -0.000346, -0.000294, -0.000616, -0.002260, -0.005416, -0.003766},
        {-0.019826, -0.017959, -0.015708, -0.014667, -0.014205, -0.013350, -0.012656, -0.011613, -0.010941, -0.010887, -0.011243, -0.013599, -0.014666, -0.014195},
        {0.000310, 0.001136, 0.000801, 0.000219, -0.000536, -0.001073, -0.001826, -0.001632, -0.002026, -0.002664, -0.003274, -0.006276, -0.006581, -0.007123},
        {0.024354, 0.021626, 0.019074, 0.017537, 0.014217, 0.014042, 0.012336, 0.012535, 0.011618, 0.010402, 0.009555, 0.006245, 0.007426, 0.006991}};
    public static final double[][] RATIO_SLOPE = {{-0.001221, -0.000124, -0.001019, -0.001689, -0.001512, -0.002698, -0.002749, -0.004737, -0.008219, -0.012834, -0.012816, -0.005667, 0.008042, 0.012263},
        {-0.001076, 0.000051, 0.001303, 0.000717, 0.000253, 0.000852, 0.000252, 0.002492, 0.002707, 0.004275, 0.002766, 0.003729, 0.005728, 0.005186},
        {0.000921, -0.000122, -0.000432, 0.000228, 0.001157, 0.000938, 0.001748, 0.002060, 0.003227, 0.003626, 0.004108, 0.004131, -0.003372, -0.007517},
        {0.001377, 0.000191, 0.000144, 0.000740, 0.000102, 0.000907, 0.000748, 0.000185, 0.002284, 0.004935, 0.005941, -0.002193, -0.010398, -0.009933}};
    /** 頭数の補正表 FIELD_TAB[脚質][FIELD_KNOTS の頭数][距離ノット]: 13頭を基準(=0)とした速度係数への加算。頭数の間は線形補間。 */
    public static final int[] FIELD_KNOTS = {6, 8, 9, 10, 13, 16, 17, 18};
    public static final double[][][] FIELD_TAB = {{{0.014632, 0.014022, 0.012794, 0.012261, 0.011633, 0.012074, 0.010484, 0.010528, 0.010236, 0.010769, 0.010844, 0.009277, 0.010058, 0.010617},
          {0.007084, 0.007347, 0.007020, 0.007954, 0.006522, 0.007026, 0.006461, 0.005983, 0.005373, 0.006253, 0.006444, 0.004510, 0.005834, 0.006396},
          {0.009580, 0.009975, 0.009187, 0.008472, 0.008301, 0.008856, 0.007371, 0.008004, 0.006956, 0.007365, 0.007694, 0.006295, 0.007433, 0.006925},
          {0.007351, 0.007258, 0.006503, 0.006860, 0.005419, 0.006470, 0.005958, 0.005654, 0.005088, 0.005771, 0.005990, 0.004095, 0.005786, 0.005268},
          {0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000},
          {-0.006596, -0.004978, -0.005066, -0.005491, -0.005583, -0.004741, -0.004903, -0.004555, -0.005717, -0.004269, -0.003745, -0.004521, -0.003741, -0.003951},
          {-0.003039, -0.002259, -0.003924, -0.003342, -0.003174, -0.003213, -0.002795, -0.002590, -0.003631, -0.003628, -0.002571, -0.003939, -0.003524, -0.002270},
          {-0.004900, -0.004262, -0.005388, -0.004927, -0.004646, -0.004416, -0.004736, -0.004617, -0.004614, -0.004822, -0.003862, -0.005804, -0.003675, -0.003642}},
{{0.010563, 0.009506, 0.008890, 0.008410, 0.008815, 0.007845, 0.007492, 0.006815, 0.006239, 0.005659, 0.005767, 0.005095, 0.003603, 0.002738},
          {0.004609, 0.004977, 0.004976, 0.004817, 0.004654, 0.004031, 0.003810, 0.003614, 0.003870, 0.003119, 0.003328, 0.002171, 0.002214, 0.001353},
          {0.005369, 0.005409, 0.005927, 0.005360, 0.005617, 0.004662, 0.004806, 0.004284, 0.003933, 0.004179, 0.004388, 0.003910, 0.003205, 0.002785},
          {0.003045, 0.004112, 0.004324, 0.003525, 0.003218, 0.002742, 0.002990, 0.002674, 0.002790, 0.002870, 0.003133, 0.002994, 0.002778, 0.001379},
          {0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000},
          {-0.002036, -0.000699, -0.000301, -0.000805, 0.000130, -0.000952, -0.000299, -0.001776, -0.001075, -0.000988, -0.001455, -0.000999, -0.001370, -0.001701},
          {-0.003061, -0.002183, -0.001121, -0.002359, -0.002068, -0.002733, -0.002377, -0.001978, -0.001543, -0.001539, -0.001125, -0.001639, -0.001240, -0.001820},
          {-0.004400, -0.002283, -0.001429, -0.002627, -0.002246, -0.002805, -0.001956, -0.002252, -0.001830, -0.002051, -0.001477, -0.002129, -0.001705, -0.001993}},
{{-0.005396, -0.005510, -0.004761, -0.004225, -0.006132, -0.005721, -0.004222, -0.004048, -0.003567, -0.002893, -0.003944, -0.003833, -0.004145, -0.004949},
          {-0.003629, -0.004433, -0.004688, -0.003607, -0.004366, -0.003789, -0.003578, -0.003247, -0.003044, -0.003151, -0.003122, -0.002972, -0.003495, -0.003742},
          {-0.004474, -0.005068, -0.005142, -0.004121, -0.006450, -0.004988, -0.004528, -0.004260, -0.003749, -0.003336, -0.003647, -0.003356, -0.003704, -0.003675},
          {-0.003629, -0.004890, -0.004199, -0.002850, -0.003953, -0.004391, -0.003673, -0.003470, -0.002511, -0.003399, -0.003897, -0.002640, -0.003338, -0.002647},
          {0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000},
          {0.005514, 0.004212, 0.003429, 0.003839, 0.003640, 0.004236, 0.003637, 0.004387, 0.004684, 0.003945, 0.004076, 0.003113, 0.002703, 0.003439},
          {0.003118, 0.002213, 0.002441, 0.001843, 0.002356, 0.002701, 0.002720, 0.002191, 0.002661, 0.002315, 0.001755, 0.001800, 0.001700, 0.001694},
          {0.004364, 0.002971, 0.003297, 0.003647, 0.003351, 0.003701, 0.003111, 0.003430, 0.003475, 0.003399, 0.002695, 0.003330, 0.002572, 0.002912}},
{{-0.018031, -0.017689, -0.016016, -0.014571, -0.014128, -0.014317, -0.012384, -0.012945, -0.012837, -0.011591, -0.012158, -0.008605, -0.009513, -0.008402},
          {-0.008013, -0.007881, -0.007307, -0.007389, -0.006808, -0.007265, -0.006420, -0.006356, -0.006191, -0.006215, -0.006634, -0.003701, -0.004546, -0.004001},
          {-0.010464, -0.010306, -0.009856, -0.009145, -0.007464, -0.008529, -0.007708, -0.007819, -0.007134, -0.007986, -0.008421, -0.006843, -0.006417, -0.006033},
          {-0.006762, -0.006474, -0.006627, -0.006785, -0.004680, -0.004820, -0.005276, -0.004861, -0.005361, -0.005240, -0.005217, -0.004446, -0.005224, -0.003999},
          {0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000, 0.000000},
          {0.002858, 0.001464, 0.001938, 0.002457, 0.001810, 0.001456, 0.001563, 0.001941, 0.002109, 0.001306, 0.001123, 0.002406, 0.002409, 0.002214},
          {0.002982, 0.002227, 0.002605, 0.003854, 0.002884, 0.003241, 0.002449, 0.002378, 0.002378, 0.002845, 0.001937, 0.003776, 0.003066, 0.002397},
          {0.004933, 0.003574, 0.003520, 0.003903, 0.003537, 0.003514, 0.003576, 0.002995, 0.002969, 0.003463, 0.002638, 0.004604, 0.002813, 0.002725}}};

    /** 距離ノット間の線形補間(範囲外は端の値)。 */
    static double interp(double[] b, double dist) {
        if (dist <= BIAS_KNOTS[0]) return b[0];
        for (int i = 1; i < BIAS_KNOTS.length; i++) {
            if (dist <= BIAS_KNOTS[i]) {
                double t = (dist - BIAS_KNOTS[i - 1]) / (double) (BIAS_KNOTS[i] - BIAS_KNOTS[i - 1]);
                return b[i - 1] * (1 - t) + b[i] * t;
            }
        }
        return b[BIAS_KNOTS.length - 1];
    }

    static double hpBias(int style, double dist) { return interp(HP_BIAS[style], dist); }
    static double ratioSlope(int style, double dist) { return interp(RATIO_SLOPE[style], dist); }

    /** スタミナ比(クランプ)。脚質バランスは能力配分に左右されないよう、これで補正する。 */
    static double staminaRatio(double stamina, double dist) {
        return Math.max(0.3, Math.min(1.6, stamina / (0.22 * dist + 260.0)));
    }

    /** 距離+頭数による速度係数補正。 */
    static double bias(int style, double dist, int fieldSize) {
        double base = interp(STYLE_BIAS[style], dist);
        int[] fk = FIELD_KNOTS;
        double f = Math.max(fk[0], Math.min(fk[fk.length - 1], fieldSize));
        int i = 1;
        while (i < fk.length - 1 && f > fk[i]) i++;
        double t = (f - fk[i - 1]) / (double) (fk[i] - fk[i - 1]);
        return base + interp(FIELD_TAB[style][i - 1], dist) * (1 - t) + interp(FIELD_TAB[style][i], dist) * t;
    }

    /** 調整用パラメータ(BALANCE.md参照)。 */
    public static final class Tuning {
        public double paceUp = 1.035;
        public double paceDown = 0.95;
        public double bandTolerance = 0.12;
        public double kakariSpeed = 1.04;
        public double kakariHp = 1.6;
        public double cornerLoss = 0.012;
        public double spurtBonus = 0.01;
        public double tuck = 0.985;
        /** その日の調子(馬ごとの速度の揺らぎ σ) */
        public double dayForm = 0.0025;
        /**
         * ペースの駆け引き。逃げ・先行馬が多いほどハイペース(前の馬のスタミナ消費が増え、差し・追込が有利)、
         * 少ないほどスローペース(前の馬が楽に運べて前残り)になる。脚質ごとの「ペース指数1あたり」の係数。
         * paceScale=0 で無効。
         */
        public double paceScale = 1.0;
        public double[] paceHp = {0.10, 0.06, -0.03, -0.05};
        public double[] paceSpeed = {0.0, 0.0, 0.0, 0.0};
        /** 終盤(phase>=2)の速度係数への加算(ペース指数1あたり)。ハイペース→前が止まり後ろが届く/スロー→前が残る */
        public double[] paceLate = {-0.008, -0.0025, 0.002, 0.002};
    }

    public static final Tuning TUNING = new Tuning();

    // ---- 馬ごとの状態 ----
    private static final class Active {
        final EffectType type;
        final double value;
        final double end;
        Active(EffectType t, double v, double e) { type = t; value = v; end = e; }
    }

    private static final class SkillState {
        Skill skill;
        boolean enabled;
        double checkPos;
        double endPos;
        double cooldownUntil;
        boolean fired;
    }

    private final class H implements Expr.Env {
        int idx;
        Entrant e;
        double pos, lane, targetLane, v, hp, maxHp;
        boolean started, finished;
        double startDelay, finishTime = Double.NaN, time3f = Double.NaN;
        double blockedFor;
        boolean blocked, overtaking;
        // かかり
        boolean kakariPending, kakari;
        /** 主戦騎手の腕(jfx)から決まる補正: 賢さの倍率への上乗せ・終いの速度への上乗せ・位置取りの上手さ(騎手がいなければ全部0) */
        double jPace, jKick, jPos;
        double kakariStartPos, kakariEnd;
        // 位置取り
        int posMode; // 0 通常 1 ペースアップ 2 ペースダウン
        double posModeEnd;
        // ラストスパート
        boolean spurt;
        // 区間ごとの速度ゆらぎ
        int section = -1;
        double noise;
        double lastLaneDecision;
        double spurtRatio;
        double form = 1.0;
        double tuckUntil;
        final List<Active> actives = new ArrayList<>();
        final List<SkillState> skills = new ArrayList<>();
        Rng rng;
        // 毎フレームの派生値
        int phase, rankNow;
        double speedEff, powerEff, witEff, flexEff, mood;
        double statBuff;
        int bandLo, bandHi;
        double slopeNow;

        @Override
        public double get(int i) { return exprVar(this, i); }
    }

    private final RaceSpec spec;
    private final List<Entrant> field;
    private final SkillLibrary lib;
    private final int n;
    private final H[] hs;
    private final double D, base, startU;
    /** ペース指数(逃げ・先行の多さ)。+ならハイペース、-ならスロー。 */
    private double pace;
    private final double[] snapPos, snapLane, snapV;
    private final int[] ordIdx, rankOf;
    private final double[] hpGround = new double[1];
    private final double groundHp, groundSpeedMod, groundPowerMod;
    private final DistanceType dtype;
    private double nowT;
    private final List<RaceResult.Event> events = new ArrayList<>();

    private RaceSimulator(RaceSpec spec, List<Entrant> field, SkillLibrary lib) {
        this.spec = spec;
        this.field = field;
        this.lib = lib;
        this.n = field.size();
        this.hs = new H[n];
        this.D = spec.distance;
        this.base = 20.0 - (D - 2000.0) / 1000.0;
        this.startU = spec.course.startU(D);
        this.snapPos = new double[n];
        this.snapLane = new double[n];
        this.snapV = new double[n];
        this.ordIdx = new int[n];
        this.rankOf = new int[n];
        this.dtype = DistanceType.of(spec.distance);
        Surface sf = spec.surface();
        int g = spec.ground.ordinal();
        double[] hpT = sf == Surface.TURF ? new double[]{1.0, 1.02, 1.02, 1.02} : new double[]{1.0, 1.01, 1.01, 1.02};
        double[] spdT = sf == Surface.TURF ? new double[]{0, 0, -50, -50} : new double[]{0, 0, 0, 0};
        double[] powT = sf == Surface.TURF ? new double[]{0, -50, -50, -60} : new double[]{0, -50, -50, -50};
        double snowPow = spec.weather == Enums.Weather.SNOW ? -20 : 0;
        this.groundHp = hpT[g] * (spec.weather == Enums.Weather.SNOW ? 1.02 : 1.0);
        this.groundSpeedMod = spdT[g];
        this.groundPowerMod = powT[g] + snowPow;
    }

    public static RaceResult run(RaceSpec spec, List<Entrant> field, SkillLibrary lib) {
        if (field.size() < 1) throw new IllegalArgumentException("出走馬が必要です");
        return new RaceSimulator(spec, field, lib).simulate();
    }

    // ---------------------------------------------------------------- 本体
    private RaceResult simulate() {
        init();
        int maxFrames = (int) (MAX_TIME * RaceResult.FPS) + 2;
        float[][] pos = new float[n][maxFrames];
        float[][] lane = new float[n][maxFrames];
        float[][] spd = new float[n][maxFrames];
        int frame = 0;
        double lastFinish = -1;
        int finishedCount = 0;
        while (frame < maxFrames) {
            double t = frame * DT;
            nowT = t;
            for (int i = 0; i < n; i++) {
                pos[i][frame] = (float) hs[i].pos;
                lane[i][frame] = (float) hs[i].lane;
                spd[i][frame] = (float) hs[i].v;
            }
            if (finishedCount == n && t >= lastFinish + 5.0) { frame++; break; }
            if (t >= MAX_TIME) { frame++; break; }
            step(t);
            int fc = 0;
            for (H h : hs) if (h.finished) { fc++; if (h.finishTime > lastFinish) lastFinish = h.finishTime; }
            finishedCount = fc;
            frame++;
        }
        return finish(pos, lane, spd, frame);
    }

    private void init() {
        // 脚質ごとの頭数(隊列の帯の計算用)
        int[] styleCount = new int[4];
        for (Entrant e : field) styleCount[e.style.ordinal()]++;
        int[] bandStart = new int[4];
        int acc = 0;
        for (int s = 0; s < 4; s++) { bandStart[s] = acc; acc += styleCount[s]; }
        int tol = (int) Math.ceil(n * TUNING.bandTolerance) + 1;
        this.pace = paceIndex(styleCount, n);

        for (int i = 0; i < n; i++) {
            H h = new H();
            Entrant e = field.get(i);
            h.idx = i; h.e = e;
            if (e.jfx != null) { double jm = Jobs.jockeyMax(); h.jPace = jm * 2.0 * e.jfx[0]; h.jKick = 0.10 * jm * e.jfx[4]; h.jPos = 0.20 * e.jfx[2]; }
            h.rng = Rng.derive(spec.seed, i * 1000003L + 17);
            h.mood = 1.0 + 0.02 * e.condition;
            h.form = 1.0 + TUNING.dayForm * spec.chaos() * h.rng.gaussian();
            double witBase = e.stats.wit * h.mood * e.apt.style(e.style).styleWitMul() * (1.0 + 0.02 * e.jockey);
            h.lane = Math.min(spec.course.width - 1.0, 0.8 + (Math.max(1, e.number) - 1) * 0.95);
            h.targetLane = h.lane;
            h.maxHp = D + 0.8 * e.stats.stamina * (HP_COEF[e.style.ordinal()] + HP_SLOPE[e.style.ordinal()] * (D - 2000.0) / 1000.0 + hpBias(e.style.ordinal(), D));
            h.hp = h.maxHp;
            // 出遅れ
            double flex = e.stats.flex;
            double delay = h.rng.range(0, 0.10) * Math.max(0.5, 1.3 - flex * 0.0005);
            double stumble = 0.015 * Math.max(0.3, 1.5 - flex / 800.0);
            if (h.rng.chance(stumble)) {
                delay += h.rng.range(0.3, 0.7);
                events.add(new RaceResult.Event(0, i, "START_LATE", e.name + "は出遅れた!"));
            }
            if (e.jfx != null) delay *= 1.0 - 0.30 * e.jfx[3];   // 主戦騎手のゲート
            h.startDelay = delay;
            // かかり判定
            double lg = StrictMath.log10(0.1 * Math.max(witBase, 1) + 1.0);
            double pk = (6.5 / lg) * (6.5 / lg) / 100.0;
            h.kakariPending = h.rng.chance(Math.min(pk * e.temper.kakariMul * (e.jfx == null ? 1.0 : 1.0 - 0.60 * e.jfx[1]), 0.6));   // 騎手の折り合い
            h.kakariStartPos = D * h.rng.range(2.0, 10.0) / SECTIONS;
            // 隊列の帯
            int s = e.style.ordinal();
            h.bandLo = Math.max(0, bandStart[s] - tol);
            h.bandHi = Math.min(n - 1, bandStart[s] + styleCount[s] - 1 + tol);
            // スキル準備
            double rate = 0;
            for (String id : e.skills) {
                Skill sk = lib.get(id);
                if (sk == null) continue;
                SkillState ss = new SkillState();
                ss.skill = sk;
                h.witEff = witBase;
                h.phase = 0;
                boolean pre;
                try { pre = sk.pre().test(h); } catch (RuntimeException ex) { pre = false; }
                double p = sk.activationRate(witBase) + (e.player ? spec.playerSkillEdge : 0);
                boolean roll = sk.isUnique() || h.rng.chance(Math.min(p, 1.0));
                ss.enabled = pre && roll;
                double ws = sk.windowStart, we = Math.max(sk.windowEnd, ws + 0.01);
                ss.checkPos = D * (ws + h.rng.nextDouble() * (we - ws) * 0.9);
                ss.endPos = D * we;
                h.skills.add(ss);
            }
            hs[i] = h;
        }
        // START_DELAY 系スキルはスタート前に適用
        for (H h : hs) {
            for (SkillState ss : h.skills) {
                if (!ss.enabled || ss.fired) continue;
                boolean hasStart = false;
                for (Effect ef : ss.skill.effects) if (ef.type == EffectType.START_DELAY) hasStart = true;
                if (hasStart) {
                    for (Effect ef : ss.skill.effects) if (ef.type == EffectType.START_DELAY) h.startDelay *= ef.value;
                    ss.fired = true;
                    events.add(new RaceResult.Event(0, h.idx, "SKILL", h.e.name + "のスキル「" + ss.skill.name + "」発動!"));
                }
            }
        }
    }

    // ---------------------------------------------------------------- 式の変数
    private double exprVar(H h, int i) {
        double u = startU + h.pos;
        switch (i) {
            case 0: return h.phase;
            case 1: return h.pos;
            case 2: return Math.max(0, D - h.pos);
            case 3: return h.pos / D;
            case 4: return h.rankNow + 1;
            case 5: return n <= 1 ? 0 : 100.0 * h.rankNow / (n - 1);
            case 6: return spec.course.cornerNo(u);
            case 7: return spec.course.isHomeStretch(u) && h.pos > D * 0.5 ? 1 : 0;
            case 8: return h.slopeNow;
            case 9: return h.maxHp <= 0 ? 0 : 100.0 * Math.max(h.hp, 0) / h.maxHp;
            case 10: return h.e.style.ordinal();
            case 11: return spec.surface().ordinal();
            case 12: return spec.weather.ordinal();
            case 13: return spec.ground.ordinal();
            case 14: return h.blocked ? 1 : 0;
            case 15: return h.kakari ? 1 : 0;
            case 16: return n;
            case 17: return dtype.ordinal();
            case 18: return h.lane;
            case 19: return gap(h, true);
            case 20: return gap(h, false);
            case 21: return h.spurt ? 1 : 0;
            case 22: return D;
            case 23: return h.rankNow + 1;
            case 24: return nowT;
            case 25: return 1;
            case 26: return spec.course.isStraight(u) ? 1 : 0;
            case 27: return h.slopeNow > 0.2 ? 1 : 0;
            case 28: return h.slopeNow < -0.2 ? 1 : 0;
            case 29: return h.overtaking ? 1 : 0;
            default: return 0;
        }
    }

    /** 前(true)/後ろ(false)の最も近い馬との距離[m]。いなければ 999。 */
    private double gap(H h, boolean ahead) {
        double best = 999;
        for (int k = 0; k < n; k++) {
            if (k == h.idx) continue;
            double d = ahead ? snapPos[k] - h.pos : h.pos - snapPos[k];
            if (d > 0 && d < best) best = d;
        }
        return best;
    }

    // ---------------------------------------------------------------- 1フレーム
    private void step(double t) {
        // スナップショットと順位
        for (int i = 0; i < n; i++) { snapPos[i] = hs[i].pos; snapLane[i] = hs[i].lane; snapV[i] = hs[i].v; ordIdx[i] = i; }
        // 挿入ソート(進行距離の降順、同値は馬番の若い方が上)
        for (int a = 1; a < n; a++) {
            int x = ordIdx[a], b = a - 1;
            while (b >= 0 && (snapPos[ordIdx[b]] < snapPos[x])) { ordIdx[b + 1] = ordIdx[b]; b--; }
            ordIdx[b + 1] = x;
        }
        for (int r = 0; r < n; r++) rankOf[ordIdx[r]] = r;

        int frame = (int) Math.round(t * RaceResult.FPS);
        for (H h : hs) {
            h.rankNow = rankOf[h.idx];
            stepHorse(h, t, frame);
        }
    }

    private void stepHorse(H h, double t, int frame) {
        // 終了した馬は惰性で走る
        if (h.finished) {
            h.v = Math.max(8.0, h.v - 1.2 * DT);
            double u = startU + h.pos;
            h.pos += h.v * DT * spec.course.progressFactor(u, h.lane);
            return;
        }
        if (!h.started) {
            if (t + 1e-9 >= h.startDelay) { h.started = true; h.v = 3.0; }
            else return;
        }
        double ratio = h.pos / D;
        int phase = ratio < 1.0 / 6 ? 0 : ratio < 2.0 / 3 ? 1 : ratio < 5.0 / 6 ? 2 : 3;
        h.phase = phase;
        double u = startU + h.pos;
        h.slopeNow = spec.course.gradeAt(u);

        // 期限切れ効果の削除、能力補正の集計
        double buff = 0, tgtAdd = 0, accAdd = 0, laneAdd = 0;
        for (int k = h.actives.size() - 1; k >= 0; k--) {
            Active a = h.actives.get(k);
            if (a.end < t) { h.actives.remove(k); continue; }
            switch (a.type) {
                case STAT_BUFF: buff += a.value; break;
                case TARGET_SPEED: tgtAdd += a.value; break;
                case SPEED_DEBUFF: tgtAdd -= a.value; break;
                case ACCEL: accAdd += a.value; break;
                case ACCEL_DEBUFF: accAdd -= a.value; break;
                case LANE_SPEED: laneAdd += a.value; break;
                default: break;
            }
        }
        Entrant e = h.e;
        Aptitudes ap = e.apt;
        Apt aSurf = ap.surface(spec.surface()), aDist = ap.distance(dtype), aStyle = ap.style(e.style);
        double sb = h.mood * (1.0 + buff);
        h.speedEff = Math.max(1, e.stats.speed * sb + groundSpeedMod);
        h.powerEff = Math.max(1, e.stats.power * sb * aSurf.surfaceMul() + groundPowerMod);
        h.witEff = Math.max(1, e.stats.wit * sb * aStyle.styleWitMul() * (1.0 + 0.02 * e.jockey) * (1.0 + h.jPace));
        h.flexEff = Math.max(1, e.stats.flex * sb);

        // 区間ごとの速度ゆらぎ(賢さが高いほど良い側に寄る)
        int sec = (int) Math.min(SECTIONS - 1, Math.floor(ratio * SECTIONS));
        if (sec != h.section) {
            h.section = sec;
            double upper = (h.witEff / 5500.0) * StrictMath.log10(h.witEff * 0.1);
            double lower = upper - 0.65;
            // 荒れやすさ(chaos)は「平均からのぶれ」だけを拡大する。平均(=全馬が少し遅くなる分)まで倍率を掛けると、
            // 脚質ごとの有利不利が崩れて逃げ・先行に偏るため(調整表は chaos=1 の平均速度で合わせてある)
            double mid = (lower + upper) / 2;
            h.noise = (mid + (h.rng.range(lower, upper) - mid) * spec.chaos()) / 100.0;
        }

        // かかり
        if (h.kakariPending && !h.kakari && h.pos >= h.kakariStartPos && phase <= 1) {
            h.kakari = true; h.kakariPending = false;
            h.kakariEnd = t + h.rng.range(3.0, 9.0);
            events.add(new RaceResult.Event(t, h.idx, "KAKARI", e.name + "は行きたがる!(かかり)"));
        }
        if (h.kakari && t >= h.kakariEnd) {
            h.kakari = false;
            events.add(new RaceResult.Event(t, h.idx, "CALM", e.name + "は落ち着きを取り戻した"));
        }

        // ラストスパート開始判定
        double styleBias = bias(e.style.ordinal(), D, n)
                + ratioSlope(e.style.ordinal(), D) * (staminaRatio(e.stats.stamina, D) - 0.8);
        double aptSpeed = aDist.distSpeedMul();
        double vNormalBonus = StrictMath.sqrt(500.0 * h.speedEff) * aptSpeed * 0.002;
        double cs = SPEED_COEF[e.style.ordinal()][2] + styleBias;
        double vSpurt = base * (cs + TUNING.spurtBonus) + vNormalBonus
                + StrictMath.sqrt(450.0 * (h.powerEff + h.flexEff) / 2.0) * 0.002;
        if (h.jKick > 0) vSpurt *= 1.0 + h.jKick;   // 騎手の終いの伸び
        // 残りHPでスパートを最後まで維持できるか。足りない分は「部分スパート」(連続的に速度が落ちる)
        h.spurtRatio = 0;
        if (phase >= 2 && h.hp > 0) {
            double remain = D - h.pos;
            double need = hpPerSec(vSpurt, false) * (remain / vSpurt);
            double hpRatio = need <= 0 ? 1 : h.hp / need;
            h.spurtRatio = Math.max(0.0, Math.min(1.0, (hpRatio - 0.75) / 0.25));
            if (!h.spurt && h.spurtRatio >= 0.999) {
                h.spurt = true;
                events.add(new RaceResult.Event(t, h.idx, "SPURT", e.name + "がスパートをかけた!"));
            }
        }

        // 位置取り(ペースアップ/ダウン)
        if (phase <= 1 && !h.kakari && (frame + h.idx * 3) % RaceResult.FPS == 0) {
            int r = h.rankNow;
            double skill = 0.55 + 0.4 * Math.min(1.0, h.witEff / 1200.0) + h.jPos;
            if (h.rng.chance(skill)) {
                if (r < h.bandLo) { h.posMode = 2; h.posModeEnd = t + h.rng.range(1.5, 4.0); }
                else if (r > h.bandHi) { h.posMode = 1; h.posModeEnd = t + h.rng.range(1.5, 5.0); }
                else if (t > h.posModeEnd) h.posMode = 0;
            }
        }
        if (h.posMode != 0 && (t > h.posModeEnd || phase >= 2)) h.posMode = 0;

        // 目標速度
        double vt;
        vt = base * (SPEED_COEF[e.style.ordinal()][Math.min(phase, 2)] + (phase >= 1 ? styleBias : 0));
        if (phase >= 1) vt += vNormalBonus;
        if (phase <= 1 && TUNING.paceScale != 0) vt *= 1.0 + TUNING.paceScale * TUNING.paceSpeed[e.style.ordinal()] * pace;
        if (phase >= 2) {
            double r = h.spurt ? 1.0 : h.spurtRatio;
            if (r > 0) vt = vt + (vSpurt - vt) * r;
        }
        if (phase >= 2 && TUNING.paceScale != 0) vt *= 1.0 + TUNING.paceScale * TUNING.paceLate[e.style.ordinal()] * pace;
        vt += base * h.noise;
        // 坂
        if (h.slopeNow > 0) vt -= h.slopeNow * 100.0 / h.powerEff;
        else if (h.slopeNow < 0) vt += (-h.slopeNow) * 0.10;
        // コーナー
        int seg = spec.course.segment(u);
        if (seg == 1 || seg == 3) {
            double rr = spec.course.radius() + h.lane;
            vt *= 1.0 - TUNING.cornerLoss * (1.0 - Math.min(1.0, h.flexEff / 1400.0)) * (140.0 / rr);
        }
        if (t < h.tuckUntil) vt *= TUNING.tuck;
        if (h.kakari) vt *= TUNING.kakariSpeed;
        if (h.posMode == 1) vt *= TUNING.paceUp;
        else if (h.posMode == 2) vt *= TUNING.paceDown;
        vt += tgtAdd;
        vt *= h.form;
        if (e.player) vt *= 1.0 + spec.playerSpeedEdge;

        // HP切れ
        boolean exhausted = h.hp <= 0;
        double minSpeed = 0.85 * base + StrictMath.sqrt(200.0 * (h.powerEff + h.flexEff) / 2.0) * 0.001;
        if (exhausted) vt = Math.min(vt, minSpeed);

        // 加速
        double accel;
        boolean dash = phase == 0 && h.v < 0.85 * base && h.pos < 60;
        if (dash) {
            accel = 24.0;
        } else {
            accel = 0.0006 * StrictMath.sqrt(500.0 * h.powerEff) * ACCEL_COEF[e.style.ordinal()][Math.min(phase, 2)] * aDist.distAccelMul()
                    + accAdd;
            if (h.slopeNow > 0) accel -= h.slopeNow * 0.02;
            accel = Math.max(accel, 0.02);
        }
        double decel = exhausted ? 1.2 : (phase <= 1 ? 0.8 : 1.0);
        double v = h.v;
        if (v < vt) v = Math.min(vt, v + accel * DT);
        else v = Math.max(vt, v - decel * DT);

        // 前が詰まっている(壁)
        int front = -1;
        double frontGap = 999;
        for (int k = 0; k < n; k++) {
            if (k == h.idx) continue;
            double d = snapPos[k] - h.pos;
            if (d > 0 && d < 1.8 && Math.abs(snapLane[k] - h.lane) < 1.0 && d < frontGap) { frontGap = d; front = k; }
        }
        boolean wasBlocked = h.blocked;
        h.blocked = false;
        if (front >= 0 && !hs[front].finished) {
            double vf = snapV[front];
            if (v > vf) {
                v = Math.max(vf * (frontGap < 1.1 ? 0.985 : 1.0), v - 4.0 * DT);
                h.blocked = true;
            }
        }
        if (h.blocked) h.blockedFor += DT; else h.blockedFor = 0;
        if (h.blocked && !wasBlocked) { /* 状態遷移のみ。イベントは多すぎるので記録しない */ }
        h.overtaking = front < 0 && frameHasNear(h);

        // HP消費
        if (h.hp > 0) {
            double c = hpPerSec(v, h.kakari);
            if (phase <= 1 && TUNING.paceScale != 0) c *= 1.0 + TUNING.paceScale * TUNING.paceHp[e.style.ordinal()] * pace;
            h.hp -= c * DT;
            if (h.hp < 0) h.hp = 0;
        }
        h.v = v;

        // 進路
        decideLane(h, t, frame);
        double ls = 1.2 + 0.6 * Math.min(1.0, h.flexEff / 1200.0) + laneAdd;
        double dl = h.targetLane - h.lane;
        double maxMove = ls * DT;
        h.lane += Math.max(-maxMove, Math.min(maxMove, dl));

        // 前進
        double prev = h.pos;
        h.pos += h.v * DT * spec.course.progressFactor(u, h.lane);

        // 上がり3F計測
        if (Double.isNaN(h.time3f) && h.pos >= D - 600 && prev < D - 600) {
            h.time3f = t + DT * (D - 600 - prev) / Math.max(h.pos - prev, 1e-9);
        }
        // ゴール
        if (h.pos >= D) {
            h.finished = true;
            h.finishTime = t + DT * (D - prev) / Math.max(h.pos - prev, 1e-9);
            events.add(new RaceResult.Event(h.finishTime, h.idx, "FINISH", e.name + "ゴール"));
            return;
        }

        // スキル発動
        for (SkillState ss : h.skills) {
            if (!ss.enabled) continue;
            if (ss.fired && ss.skill.cooldownSec <= 0) continue;
            if (h.pos < ss.checkPos || h.pos > ss.endPos) continue;
            if (t < ss.cooldownUntil) continue;
            boolean ok;
            try { ok = ss.skill.cond().test(h); } catch (RuntimeException ex) { ok = false; }
            if (ok) fireSkill(h, ss, t);
        }
    }

    private boolean frameHasNear(H h) {
        // 前方 3m 以内に外側の馬がいる = 競り合い中
        for (int k = 0; k < n; k++) {
            if (k == h.idx) continue;
            double d = snapPos[k] - h.pos;
            if (d > 0 && d < 3.0 && snapV[k] < h.v) return true;
        }
        return false;
    }

    /** ペース指数: 逃げ1頭=1、先行1頭=0.35 として、均等な編成のときを0とした差を頭数で割った値(±1.5に制限)。 */
    public static double paceIndex(int[] styleCount, int n) {
        double front = styleCount[0] + 0.35 * styleCount[1];
        double expected = n * 1.35 / 4.0;
        return Math.max(-1.5, Math.min(1.5, (front - expected) / Math.max(1.5, n / 8.0)));
    }

    private double hpPerSec(double v, boolean kakari) {
        double x = v - base + 12.0;
        double c = 20.0 * x * x / 144.0 * groundHp;
        return kakari ? c * TUNING.kakariHp : c;
    }

    // ---------------------------------------------------------------- 進路
    private boolean laneFree(H h, double L) {
        if (L < 0.5 || L > spec.course.width - 0.6) return false;
        for (int k = 0; k < n; k++) {
            if (k == h.idx) continue;
            double d = snapPos[k] - h.pos;
            if (d > -1.2 && d < 2.2 && Math.abs(snapLane[k] - L) < 1.0) return false;
        }
        return true;
    }

    private void decideLane(H h, double t, int frame) {
        if ((frame + h.idx) % 6 != 0) return;
        double lane = h.lane;
        if (h.blocked && h.blockedFor > 0.3) {
            double[] cand = h.phase >= 2
                    ? new double[]{lane + 1.2, lane + 2.4, lane - 1.2}
                    : new double[]{lane - 1.2, lane + 1.2, lane + 2.4};
            for (double c : cand) {
                if (c < 0.5) c = 0.5;
                if (laneFree(h, c)) { h.targetLane = c; return; }
            }
            return;
        }
        // 詰まっていない: 序盤〜中盤は内へ寄る。終盤は現状維持
        if (h.phase <= 1 && lane > 0.9) {
            double c = Math.max(0.6, lane - 1.2);
            if (laneFree(h, c)) { h.targetLane = c; return; }
            double comfort = 2.5 + 0.12 * n;
            if (lane > comfort) {
                // 外すぎる馬は、内側の馬が少し前にいれば一瞬控えて内に潜り込む
                boolean aheadBlocker = false, sideBlocker = false;
                for (int k = 0; k < n; k++) {
                    if (k == h.idx) continue;
                    double d = snapPos[k] - h.pos;
                    if (Math.abs(snapLane[k] - c) < 1.0) {
                        if (d > 0 && d < 2.2) aheadBlocker = true;
                        else if (d > -1.2 && d <= 0) sideBlocker = true;
                    }
                }
                if (aheadBlocker && !sideBlocker) h.tuckUntil = t + 0.6;
            }
        }
    }

    // ---------------------------------------------------------------- スキル
    private void fireSkill(H h, SkillState ss, double t) {
        Skill sk = ss.skill;
        ss.fired = true;
        ss.cooldownUntil = t + sk.cooldownSec;
        double dur = D / 1000.0;
        boolean visible = false;
        for (Effect ef : sk.effects) {
            double end = t + ef.durationSec * dur;
            switch (ef.target) {
                case SELF:
                    applyEffect(h, ef, t, end);
                    visible = true;
                    break;
                case AHEAD_RANGE:
                    for (H o : hs) if (o != h && !o.finished && o.pos > h.pos && o.pos - h.pos <= ef.range) { applyEffect(o, ef, t, end); }
                    break;
                case BEHIND_RANGE:
                    for (H o : hs) if (o != h && !o.finished && o.pos < h.pos && h.pos - o.pos <= ef.range) { applyEffect(o, ef, t, end); }
                    break;
                case NEAREST_AHEAD: {
                    int cnt = Math.max(1, ef.count);
                    // 自分より前の馬を近い順に
                    List<H> ahead = new ArrayList<>();
                    for (H o : hs) if (o != h && !o.finished && o.pos > h.pos) ahead.add(o);
                    ahead.sort((a, b) -> Double.compare(a.pos, b.pos));
                    for (int k = 0; k < Math.min(cnt, ahead.size()); k++) applyEffect(ahead.get(k), ef, t, end);
                    break;
                }
                case ALL_OTHERS:
                    for (H o : hs) if (o != h && !o.finished) applyEffect(o, ef, t, end);
                    break;
                default: break;
            }
        }
        events.add(new RaceResult.Event(t, h.idx, "SKILL", h.e.name + "のスキル「" + sk.name + "」発動!"));
    }

    private void applyEffect(H target, Effect ef, double t, double end) {
        switch (ef.type) {
            case CURRENT_SPEED:
                target.v = Math.max(0, target.v + ef.value);
                break;
            case HP_RECOVER:
                target.hp = Math.min(target.maxHp, target.hp + target.maxHp * ef.value);
                break;
            case CALM:
                if (target.kakari) {
                    target.kakari = false;
                    events.add(new RaceResult.Event(t, target.idx, "CALM", target.e.name + "は冷静さを取り戻した"));
                }
                break;
            case START_DELAY:
                break; // スタート前に処理済み
            default:
                target.actives.add(new Active(ef.type, ef.value, end));
        }
    }

    // ---------------------------------------------------------------- 結果
    private RaceResult finish(float[][] pos, float[][] lane, float[][] spd, int frames) {
        RaceResult r = new RaceResult();
        r.n = n; r.pace = pace; r.distance = (int) D; r.frames = frames;
        r.pos = new float[n][]; r.lane = new float[n][]; r.speed = new float[n][];
        for (int i = 0; i < n; i++) {
            r.pos[i] = java.util.Arrays.copyOf(pos[i], frames);
            r.lane[i] = java.util.Arrays.copyOf(lane[i], frames);
            r.speed[i] = java.util.Arrays.copyOf(spd[i], frames);
        }
        r.finishTime = new double[n];
        r.last3f = new double[n];
        Integer[] idx = new Integer[n];
        for (int i = 0; i < n; i++) {
            idx[i] = i;
            // ゴールしていない馬(時間切れ)は距離の残りから推定
            double ft = hs[i].finishTime;
            if (Double.isNaN(ft)) ft = MAX_TIME + (D - hs[i].pos);
            r.finishTime[i] = ft;
            r.last3f[i] = Double.isNaN(hs[i].time3f) || Double.isNaN(hs[i].finishTime) ? Double.NaN : hs[i].finishTime - hs[i].time3f;
        }
        java.util.Arrays.sort(idx, (a, b) -> {
            int c = Double.compare(r.finishTime[a], r.finishTime[b]);
            return c != 0 ? c : Integer.compare(a, b);
        });
        r.order = new int[n];
        r.rank = new int[n];
        r.margin = new double[n];
        for (int k = 0; k < n; k++) {
            r.order[k] = idx[k];
            r.rank[idx[k]] = k + 1;
            r.margin[idx[k]] = r.finishTime[idx[k]] - r.finishTime[idx[0]];
        }
        events.sort((a, b) -> Double.compare(a.time, b.time));
        r.events = events;
        r.passing = new int[n][4];
        double[] fr = {0.25, 0.5, 0.75, 1.0};
        for (int q = 0; q < 4; q++) {
            double target = D * fr[q];
            double[] tc = new double[n];
            for (int i = 0; i < n; i++) {
                tc[i] = Double.MAX_VALUE;
                for (int f = 0; f < frames; f++) if (r.pos[i][f] >= target) { tc[i] = f * DT; break; }
            }
            for (int i = 0; i < n; i++) {
                int rk = 1;
                for (int j = 0; j < n; j++) if (tc[j] < tc[i] || (tc[j] == tc[i] && j < i)) rk++;
                r.passing[i][q] = rk;
            }
        }
        return r;
    }
}
