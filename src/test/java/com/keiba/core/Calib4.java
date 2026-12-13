package com.keiba.core;

import com.keiba.core.Enums.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * 脚質バランスの自動調整。全テンプレートの実コースからランダムに選び、脚質は馬ごとに独立ランダム、
 * 能力もランダムに振った混走で、脚質ごとの「1頭あたり勝率」を揃える。
 * 調整対象: STYLE_BIAS(距離) / RATIO_SLOPE(スタミナ比) / FIELD_TAB(頭数ノット)。
 * 毎反復ごとに状態を snap ファイルへ追記するので、プロセスが落ちても続きから再開できる。
 * 使い方: Calib4 反復数 1セルのレース数 初期ゲイン snapファイル
 */
public class Calib4 {
    static final SkillLibrary LIB = SkillLibrary.withDefaults();
    /** 全テンプレートの芝・ダートコース。ONLY が設定されていればそのコース名だけ。 */
    static final List<CourseLayout> COURSES = new ArrayList<>();
    static String ONLY = null;
    static final double CHAOS0 = Double.parseDouble(System.getProperty("chaos", "-1"));
    static final boolean WIDE = Boolean.getBoolean("wide");
    /** 馬ごとの能力ばらつき(±)。負なら対数一様(3%〜30%)でレースごとに決める */
    static final double SPREAD0 = Double.parseDouble(System.getProperty("spread", "-1"));
    static {
        for (VenueTemplates.Template tp : VenueTemplates.all().values()) {
            if (tp.turf != null) COURSES.add(tp.turf);
            if (tp.dirt != null) COURSES.add(tp.dirt);
        }
    }
    static CourseLayout pick(Rng rng) {
        if (ONLY != null) { for (CourseLayout c : COURSES) if (c.name.equals(ONLY)) return c; throw new IllegalArgumentException(ONLY); }
        return COURSES.get(rng.nextInt(COURSES.size()));
    }

    /** {style}{bin} → {wins, count}。bin0=スタミナ比<0.8, bin1=>=0.8 */
    static double[][][] cell(int D, int F, int races, long seed) {
        double[][][] out = new double[4][2][2];
        Rng rng = new Rng(seed * 1_000_003L + D * 31L + F);
        for (int r = 0; r < races; r++) {
            List<Entrant> es = new ArrayList<>();
            Style[] sts = new Style[F];
            for (int i = 0; i < F; i++) sts[i] = Style.values()[rng.nextInt(4)];
            int[] bins = new int[F];
            // 脚質の有利不利を正しく測るには「同じ実力の馬が走ったとき」を見る必要がある(能力差が大きいと脚質差が埋もれる)。
            // レースごとに能力水準を決め、馬ごとのばらつきは SPREAD(±)だけにする。WIDE=true なら従来の広いばらつき。
            double SPREAD = SPREAD0 > 0 ? SPREAD0 : Math.exp(rng.range(Math.log(0.03), Math.log(0.30)));
            double rc = rng.range(0.45, 1.15), cs = rng.range(600, 900), cp = rng.range(500, 800), cw = rng.range(400, 800), cf = rng.range(400, 800);
            for (int i = 0; i < F; i++) {
                Entrant e = BalanceHarness.horse(i, sts[i], 700);
                double ratio = WIDE ? rng.range(0.45, 1.15) : rc * (1 + rng.range(-SPREAD, SPREAD));
                int stam = (int) (ratio * (0.22 * D + 260));
                if (WIDE) e.stats = new Stats((int) rng.range(600, 900), stam, (int) rng.range(500, 800), (int) rng.range(400, 800), (int) rng.range(400, 800));
                else e.stats = new Stats((int) (cs * (1 + rng.range(-SPREAD, SPREAD))), stam, (int) (cp * (1 + rng.range(-SPREAD, SPREAD))),
                        (int) (cw * (1 + rng.range(-SPREAD, SPREAD))), (int) (cf * (1 + rng.range(-SPREAD, SPREAD))));
                bins[i] = RaceSimulator.staminaRatio(stam, D) < 0.8 ? 0 : 1;
                e.number = i + 1; es.add(e);
                out[sts[i].ordinal()][bins[i]][1]++;
            }
            RaceSpec sp = new RaceSpec();
            // 荒れやすさも実運用に合わせて振る(標準5が大半、G2/G1相当の8〜9も混ぜる)。-Dchaos=固定値 で固定
            sp.chaos = CHAOS0 > 0 ? CHAOS0 : new double[]{5, 5, 5, 8, 9}[rng.nextInt(5)];
            sp.course = pick(rng); sp.distance = D; sp.seed = 7000 + r * 19L + seed * 7919L + D;
            RaceResult res = RaceSimulator.run(sp, es, LIB);
            int w = res.order[0];
            out[sts[w].ordinal()][bins[w]][0]++;
        }
        return out;
    }

    static double[][][][][] all(int races, long seed) throws Exception {
        int K = RaceSimulator.BIAS_KNOTS.length, NF = RaceSimulator.FIELD_KNOTS.length;
        ExecutorService ex = Executors.newFixedThreadPool(Math.max(2, Runtime.getRuntime().availableProcessors()));
        List<Future<double[][][]>> fs = new ArrayList<>();
        for (int k = 0; k < K; k++) for (int fi = 0; fi < NF; fi++) { final int D = RaceSimulator.BIAS_KNOTS[k], ff = RaceSimulator.FIELD_KNOTS[fi]; fs.add(ex.submit(() -> cell(D, ff, races, seed))); }
        double[][][][][] r = new double[K][NF][][][];
        int i = 0;
        for (int k = 0; k < K; k++) for (int fi = 0; fi < NF; fi++) r[k][fi] = fs.get(i++).get();
        ex.shutdown();
        return r;
    }

    // ---- 状態の保存/復元(1行=1反復。[STYLE_BIAS, RATIO_SLOPE, FIELD_TAB] を平坦化) ----
    static String flat() {
        StringBuilder sb = new StringBuilder();
        for (double[] row : RaceSimulator.STYLE_BIAS) for (double v : row) sb.append(v).append(' ');
        for (double[] row : RaceSimulator.RATIO_SLOPE) for (double v : row) sb.append(v).append(' ');
        for (double[][] a : RaceSimulator.FIELD_TAB) for (double[] row : a) for (double v : row) sb.append(v).append(' ');
        return sb.toString().trim();
    }
    static void load(String line) {
        String[] p = line.trim().split(" "); int i = 0;
        for (double[] row : RaceSimulator.STYLE_BIAS) for (int k = 0; k < row.length; k++) row[k] = Double.parseDouble(p[i++]);
        for (double[] row : RaceSimulator.RATIO_SLOPE) for (int k = 0; k < row.length; k++) row[k] = Double.parseDouble(p[i++]);
        for (double[][] a : RaceSimulator.FIELD_TAB) for (double[] row : a) for (int k = 0; k < row.length; k++) row[k] = Double.parseDouble(p[i++]);
    }

    public static void main(String[] args) throws Exception {
        int iters = Integer.parseInt(args[0]); int races = Integer.parseInt(args[1]);
        double G0 = Double.parseDouble(args[2]);
        Path snap = Paths.get(args[3]);
        int start = 0;
        if (Files.exists(snap)) {
            List<String> ls = Files.readAllLines(snap);
            if (!ls.isEmpty()) { load(ls.get(ls.size() - 1)); start = ls.size(); System.out.println("resume from iter " + start); }
        }
        int K = RaceSimulator.BIAS_KNOTS.length, NF = RaceSimulator.FIELD_KNOTS.length, MID = Arrays.binarySearch(RaceSimulator.FIELD_KNOTS, 13);
        for (int it = start; it < iters; it++) {
            double g = G0 * Math.pow(0.96, it);
            double[][][][][] R = all(races, it + 1);
            double loss = 0; int lc = 0;
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < K; k++) {
                double[][][] l = new double[NF][4][2];   // [Fノット][style][bin] 対数比
                for (int f = 0; f < NF; f++) for (int b = 0; b < 2; b++) {
                    double mean = 0; double[] wr = new double[4];
                    for (int s = 0; s < 4; s++) { wr[s] = (R[k][f][s][b][0] + 1) / Math.max(1, R[k][f][s][b][1]); mean += wr[s] / 4; }
                    for (int s = 0; s < 4; s++) { l[f][s][b] = Math.log(wr[s] / mean); loss += l[f][s][b] * l[f][s][b]; lc++; }
                }
                double c = 2 * g;
                double[] dSB = new double[4], dXS = new double[4];
                double[][] dF = new double[NF][4];
                double[][] lf = new double[NF][4];
                for (int s = 0; s < 4; s++) {
                    double hi = 0, lo = 0;
                    for (int f = 0; f < NF; f++) { lf[f][s] = (l[f][s][0] + l[f][s][1]) / 2; hi += l[f][s][1] / NF; lo += l[f][s][0] / NF; }
                    dSB[s] = -c * lf[MID][s];
                    dXS[s] = -g * 3.0 * (hi - lo);
                }
                double mS = 0, mX = 0; for (int s = 0; s < 4; s++) { mS += dSB[s] / 4; mX += dXS[s] / 4; }
                for (int s = 0; s < 4; s++) { dSB[s] -= mS; dXS[s] -= mX; }
                // 頭数オフセット: 13頭セルとの差を詰める(基準SBの変化分は差し引く)
                for (int f = 0; f < NF; f++) {
                    if (f == MID) continue;
                    double m = 0;
                    for (int s = 0; s < 4; s++) { dF[f][s] = -c * (lf[f][s] - lf[MID][s]); m += dF[f][s] / 4; }
                    for (int s = 0; s < 4; s++) dF[f][s] -= m;
                }
                for (int s = 0; s < 4; s++) {
                    RaceSimulator.STYLE_BIAS[s][k] += Math.max(-0.003, Math.min(0.003, dSB[s]));
                    RaceSimulator.RATIO_SLOPE[s][k] += Math.max(-0.006, Math.min(0.006, dXS[s]));
                    for (int f = 0; f < NF; f++) if (f != MID) RaceSimulator.FIELD_TAB[s][f][k] += Math.max(-0.003, Math.min(0.003, dF[f][s]));
                }
                double[] av = new double[4];
                for (int s = 0; s < 4; s++) { for (int f = 0; f < NF; f++) for (int b = 0; b < 2; b++) av[s] += l[f][s][b] / (NF * 2); }
                sb.append(String.format("  D=%d 逃%+.2f 先%+.2f 差%+.2f 追%+.2f (対数比)%n", RaceSimulator.BIAS_KNOTS[k], av[0], av[1], av[2], av[3]));
            }
            System.out.printf("iter %d gain %.5f rmsLogErr %.3f%n%s", it, g, Math.sqrt(loss / lc), sb);
            System.out.flush();
            Files.write(snap, (flat() + "\n").getBytes(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
    }
}
