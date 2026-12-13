package com.keiba.core;

import java.util.*;

/**
 * コースの座標(CourseLayout#pointAt)の検証。
 * 以前は、ホーム側の直線と向こう正面の長さが違うコースで、3コーナーの入口で座標が飛んでいた
 * (コースが一周せず途切れ、馬も途切れた所でテレポートしていた)。全テンプレートで「切れ目なく一周する」ことを確かめる。
 */
public class CourseGeometryTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static double dist(double[] a, double[] b) { return Math.hypot(a[0] - b[0], a[1] - b[1]); }

    public static void main(String[] a) {
        int courses = 0, nestedN = 0, sideN = 0;
        double worstStep = 0;
        for (VenueTemplates.Template t : VenueTemplates.all().values()) {
            for (CourseLayout c : new CourseLayout[]{t.turf, t.dirt}) {
                if (c == null) continue;
                courses++;
                // 1) 切れ目がない: 1mずつ進めて、隣の点との距離が1m前後(最大でも直線の伸縮ぶん)であること。外ラチ側でも
                for (double lane : new double[]{0, c.width / 2, c.width}) {
                    double[] prev = c.pointAt(0, lane); double maxStep = 0, th0 = prev[2];
                    for (double u = 1; u <= c.loopLength() + 1; u += 1) {
                        double[] p = c.pointAt(u, lane);
                        maxStep = Math.max(maxStep, dist(prev, p));
                        double dd0 = p[2] - prev[2]; double dth = Math.abs(Math.atan2(Math.sin(dd0), Math.cos(dd0)));
                        if (dth > 0.3) { check(false, c.name + " lane" + lane + " u=" + u + " 向きが飛ぶ " + dth); }
                        prev = p;
                    }
                    worstStep = Math.max(worstStep, maxStep);
                    check(maxStep < 1.6 + 0.3 * (c.width + c.radius()) / c.radius(), c.name + " lane" + lane + " 1mあたりの移動が大きすぎる(座標が飛んでいる): " + maxStep);
                }
                // 2) 一周して元に戻る
                double[] p0 = c.pointAt(0, 3), pe = c.pointAt(c.loopLength() - 1e-6, 3);
                check(dist(p0, pe) < 0.05, c.name + " 一周して元に戻る: 差 " + dist(p0, pe));
                // 3) 幾何の周長(内ラチ)は設定の周長とほぼ一致
                double len = 0; double[] pr = c.pointAt(0, 0);
                for (double u = 0.5; u <= c.loopLength(); u += 0.5) { double[] q = c.pointAt(u, 0); len += dist(pr, q); pr = q; }
                // 直線を平均長にそろえているので、内ラチ沿いの周長は設定と同じ(誤差は円弧の折れ線近似ぶん)
                check(Math.abs(len - c.loopLength()) / c.loopLength() < 0.01, c.name + " 周長 " + len + " vs " + c.loopLength());
                // 4) 走行距離の進み方は一定(ゴール板からのスタート地点が1周前後でも座標が連続)
                for (double dd : new double[]{1000, 1600, 2400, 3600}) {
                    double u0 = c.startU(dd);
                    double[] s1 = c.pointAt(u0, 2), s2 = c.pointAt(u0 + 1, 2);
                    check(dist(s1, s2) < 2.5, c.name + " 距離" + dd + "のスタート付近で連続");
                }
            }
            // 5) ダートは芝の内側へ入れ子にできる(できないコースは別ループ)。入れたなら、はみ出しがないこと
            if (t.turf != null && t.dirt != null) {
                CourseLayout turf = CourseLayout.fromMap(t.turf.toMap()), dirt = CourseLayout.fromMap(t.dirt.toMap());
                boolean ok = dirt.nestInside(turf, 4.0);
                if (!ok) { sideN++; System.out.println("  (入れ子にできない→別ループ) " + t.id + " 芝半径" + String.format("%.0f", turf.geoRadius()) + " ダート幅" + dirt.width); continue; }
                nestedN++;
                double sg = turf.clockwise ? 1 : -1;
                double[] cen = turf.center();
                double minGap = 1e9;
                for (double u = 0; u < dirt.loopLength(); u += 2) for (double lane : new double[]{-2, 0, dirt.width, dirt.width + 2}) {
                    double[] p = dirt.pointAt(u, lane);
                    double x = p[0] + dirt.nestDx, z = p[1] + dirt.nestDz;
                    // 芝の内ラチ(スタジアム形)の内側にあるか: 中心線分(x 0〜S)までの距離 < 芝の内ラチ半径
                    double cx = Math.max(0, Math.min(turf.geoStraight(), x)), cz = cen[1];
                    double d = Math.hypot(x - cx, z - cz);
                    minGap = Math.min(minGap, turf.geoRadius() - d);
                }
                check(minGap > 1.0, t.id + " ダートが芝の内ラチの内側に収まる(余裕 " + String.format("%.1f", minGap) + "m)");
                // ダートの内ラチの中心が芝の中心と一致
                double[] dc = dirt.center();
                check(Math.abs(dc[1] + dirt.nestDz - cen[1]) < 1e-6, t.id + " 同心(z)");
            }
        }
        System.out.println("コース数 " + courses + " / 入れ子 " + nestedN + " / 別ループ " + sideN + " / 最大の1mあたり移動 " + String.format("%.2f", worstStep));
        System.out.println(pass + " passed, failed " + fail);
        if (fail > 0) System.exit(1);
    }
}
