package com.keiba.core;

/** コース別の脚質勝ちシェア(1頭あたり勝率を正規化)。args: 距離 頭数 レース数 */
public class PerCourse {
    public static void main(String[] a) {
        int D = Integer.parseInt(a[0]), F = Integer.parseInt(a[1]), n = Integer.parseInt(a[2]);
        String[] nm = {"逃", "先", "差", "追"};
        String only = a.length > 3 ? a[3] : "";
        for (int i = 4; i < a.length; i++) {
            if (a[i].equals("lane0")) CourseLayout.LANE_LOSS = 0;
            if (a[i].equals("corner0")) RaceSimulator.TUNING.cornerLoss = 0;
        }
        double sq = 0; int c = 0;
        for (int ci = 0; ci < Calib4.COURSES.size(); ci++) {
            CourseLayout cl = Calib4.COURSES.get(ci);
            if (!only.isEmpty() && !java.util.Arrays.asList(only.split(",")).contains("" + ci)) continue;
            Calib4.ONLY = cl.name;
            double[][][] r = Calib4.cell(D, F, n, 77);
            double[] w = new double[4]; double tot = 0;
            for (int s = 0; s < 4; s++) { w[s] = (r[s][0][0] + r[s][1][0]) / Math.max(1, r[s][0][1] + r[s][1][1]); tot += w[s]; }
            StringBuilder sb = new StringBuilder(String.format("%-14s startU=%5.0f seg=%d ", cl.name, cl.startU(D), cl.segment(cl.startU(D))));
            for (int s = 0; s < 4; s++) { double sh = 100 * w[s] / tot; sb.append(String.format("%s%.1f ", nm[s], sh)); sq += (sh - 25) * (sh - 25); c++; }
            System.out.println(sb);
        }
        System.out.printf("コース別RMS偏差 %.2f%%pt%n", Math.sqrt(sq / c));
    }
}
