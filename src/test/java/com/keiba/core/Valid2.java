package com.keiba.core;

import java.util.*;

/** Calib4 と同じ条件(ランダム能力混走)の検証。調整に使っていないシード。 args: 距離リスト(,区切り) 頭数リスト レース数 */
public class Valid2 {
    public static void main(String[] a) throws Exception {
        String[] ds = a[0].split(","), fs = a[1].split(",");
        int races = Integer.parseInt(a[2]);
        long seed = a.length > 3 ? Long.parseLong(a[3]) : 9001;
        String[] nm = {"逃", "先", "差", "追"};
        double worst = 0, sq = 0; int n = 0;
        for (String d : ds) for (String f : fs) {
            double[][][] r = Calib4.cell(Integer.parseInt(d), Integer.parseInt(f), races, seed);
            StringBuilder sb = new StringBuilder(String.format("D=%s F=%s ", d, f));
            double[] w = new double[4]; double tot = 0;
            // 脚質ごとの頭数が10頭などで均等に割れないため、「1頭あたりの勝率」を正規化して比べる
            for (int s = 0; s < 4; s++) { w[s] = (r[s][0][0] + r[s][1][0]) / Math.max(1, r[s][0][1] + r[s][1][1]); tot += w[s]; }
            sb.append("1頭あたり勝率の正規化シェア ");
            for (int s = 0; s < 4; s++) { double sh = 100 * w[s] / tot; sb.append(String.format("%s%.1f ", nm[s], sh)); worst = Math.max(worst, Math.abs(sh - 25)); sq += (sh - 25) * (sh - 25); n++; }
            for (int b = 0; b < 2; b++) {
                sb.append(b == 0 ? "| スタミナ比低 " : "| 高 ");
                double[] rt = new double[4]; double tt = 0;
                for (int s = 0; s < 4; s++) { rt[s] = r[s][b][0] / Math.max(1, r[s][b][1]); tt += rt[s]; }
                for (int s = 0; s < 4; s++) sb.append(String.format("%s%.0f ", nm[s], 100 * rt[s] / tt));
            }
            System.out.println(sb);
        }
        System.out.printf("RMS偏差 %.2f%%pt  最大偏差 %.1f%%pt%n", Math.sqrt(sq / n), worst);
    }
}
