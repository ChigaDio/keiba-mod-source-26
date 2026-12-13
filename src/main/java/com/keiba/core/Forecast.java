package com.keiba.core;

import java.util.ArrayList;
import java.util.List;

/**
 * レース前の予想。実際のシミュレーターを異なるシードで N 回走らせ、
 * 各馬の勝率・複勝率・平均着順を求める(オッズ・新聞の印・ファン投票の元データ)。
 * 本番のシードとは別の乱数を使うので、予想から結果は分からない。
 */
public final class Forecast {
    public final int n;
    public final double[] winProb, placeProb, avgRank;
    public final double[] avgLast3f;
    /** 本命度の順位(0=最も勝ちやすい) */
    public final int[] popularityRank;
    public final int sims;

    private Forecast(int n, int sims) {
        this.n = n; this.sims = sims;
        winProb = new double[n]; placeProb = new double[n]; avgRank = new double[n]; avgLast3f = new double[n];
        popularityRank = new int[n];
    }

    public static Forecast run(RaceSpec spec, List<Entrant> field, SkillLibrary lib, int sims, long salt) {
        int n = field.size();
        Forecast f = new Forecast(n, sims);
        double[] l3 = new double[n]; int[] l3n = new int[n];
        for (int s = 0; s < sims; s++) {
            RaceSpec sp = new RaceSpec();
            sp.course = spec.course; sp.distance = spec.distance; sp.ground = spec.ground; sp.weather = spec.weather;
            sp.chaos = spec.chaos; sp.playerSpeedEdge = spec.playerSpeedEdge; sp.playerSkillEdge = spec.playerSkillEdge;
            sp.seed = Rng.derive(spec.seed ^ salt, s + 1).nextLong();
            RaceResult r = RaceSimulator.run(sp, field, lib);
            for (int i = 0; i < n; i++) {
                int rk = r.rank[i];
                if (rk == 1) f.winProb[i]++;
                if (rk <= (n <= 7 ? 2 : 3)) f.placeProb[i]++;
                f.avgRank[i] += rk;
                if (!Double.isNaN(r.last3f[i])) { l3[i] += r.last3f[i]; l3n[i]++; }
            }
        }
        for (int i = 0; i < n; i++) {
            f.winProb[i] /= sims; f.placeProb[i] /= sims; f.avgRank[i] /= sims;
            f.avgLast3f[i] = l3n[i] == 0 ? Double.NaN : l3[i] / l3n[i];
        }
        Integer[] idx = new Integer[n];
        for (int i = 0; i < n; i++) idx[i] = i;
        java.util.Arrays.sort(idx, (a, b) -> {
            int c = Double.compare(f.winProb[b] + 0.2 * f.placeProb[b], f.winProb[a] + 0.2 * f.placeProb[a]);
            return c != 0 ? c : Double.compare(f.avgRank[a], f.avgRank[b]);
        });
        for (int k = 0; k < n; k++) f.popularityRank[idx[k]] = k;
        return f;
    }

    /** ファン投票用の強さ(確率に少し偏見を加える)。 */
    public double[] crowdStrength(Rng rng) {
        double[] w = new double[n];
        for (int i = 0; i < n; i++) {
            double p = winProb[i] * 0.85 + placeProb[i] * 0.05 + 0.006;
            w[i] = p * Math.exp(rng.gaussian() * 0.30);
        }
        return w;
    }
}
