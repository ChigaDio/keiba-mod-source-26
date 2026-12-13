package com.keiba.core;

import com.keiba.core.Enums.Growth;

/**
 * 成長型(早熟・早め・普通・遅め・晩成)ごとの成長モデル。数値はすべて管理画面(設定「成長型」)で変えられる。
 *
 * 馬の一生を3つの時期に分ける:
 *   成長期(〜充実期の始まり) … 才能が育っている途中。レースでは力を出し切れない(特に長距離のスタミナ)。
 *   充実期(ピーク)           … 力を最大に出せる。
 *   下降期(ピークを過ぎる)   … ①レースでの力が年々落ちる ②訓練が効きにくくなる ③伸びしろ(潜在能力)が減る ④訓練で怪我しやすくなる。
 * 「衰えの速さ」は型ごとに違い、早熟ほど早く・急に衰え、晩成ほど長く保つ。
 */
public final class GrowthModel {
    private GrowthModel() {}

    /** 設定キーの末尾(Growth の並び順と同じ) */
    static final String[] SUFFIX = {"Early", "SemiEarly", "Normal", "SemiLate", "Late"};
    static final String[] NAME_JA = {"早熟", "早め", "普通", "遅め", "晩成"};
    /** 既定値: {才能完成の年齢, 充実期の始まり, 充実期の終わり, 2歳時の力の出方, 衰えの速さ(倍), 潜在能力の上限(倍)} */
    static final double[][] DEF = {
            /* 早熟 */ {3.0, 2.4, 3.4, 0.98, 1.15, 1.000},
            /* 早め */ {3.5, 3.0, 4.2, 0.97, 1.05, 1.000},
            /* 普通 */ {4.0, 3.6, 5.0, 0.95, 1.00, 1.000},
            /* 遅め */ {4.4, 4.1, 5.6, 0.93, 1.00, 1.005},
            /* 晩成 */ {4.8, 4.6, 6.2, 0.92, 0.95, 1.010}};
    static final String[] FIELD = {"mature", "peakFrom", "peakTo", "immature", "aging", "ceil"};

    static String key(String field, Growth g) { return "growth." + field + SUFFIX[g.ordinal()]; }
    static double v(String field, Growth g) { return TradeSettings.get(key(field, g)); }

    /** 設定の既定値(TradeSettings が登録に使う) */
    public static double def(String field, int type) {
        for (int i = 0; i < FIELD.length; i++) if (FIELD[i].equals(field)) return DEF[type][i];
        throw new IllegalArgumentException(field);
    }

    /** 才能が完成する年齢 */
    public static double matureAge(Growth g) { return v("mature", g); }
    /** 充実期の始まり・終わり(歳) */
    public static double peakFrom(Growth g) { return v("peakFrom", g); }
    public static double peakTo(Growth g) { return Math.max(v("peakTo", g), v("peakFrom", g)); }
    /** 衰えの速さ(1=普通) */
    public static double aging(Growth g) { return v("aging", g); }

    private static double over(Growth g, double age) { return Math.max(0.0, age - peakTo(g)); }

    // ------------------------------------------------------------ レースでの力の出方

    /**
     * 年齢による力の出方(レースでの能力にかける倍率)。
     * 2歳の力の出方 → 充実期の始まりでピーク(1+ピーク上乗せ) → 充実期の終わりから年々低下。
     */
    public static double raceMul(Growth g, double age) {
        double top = 1.0 + TradeSettings.get("growth.peakBonus") / 100.0;
        double from = peakFrom(g);
        if (age < from) {
            double im = v("immature", g);
            if (from <= 2.0) return top;
            double t = Math.max(0.0, Math.min(1.0, (age - 2.0) / (from - 2.0)));
            double s = t * t * (3 - 2 * t);
            return im + (top - im) * s;
        }
        double y = over(g, age);
        if (y <= 0) return top;
        double dec = TradeSettings.get("growth.declinePerYear") / 100.0 * aging(g);
        return Math.max(0.55, top - dec * y * (1.0 + 0.15 * y));
    }

    /** 成長途上の度合い(0=充実期 〜 1=まだ全然)。 */
    public static double immaturity(Growth g, double age) {
        double from = peakFrom(g);
        if (age >= from) return 0.0;
        return Math.max(0.0, Math.min(1.0, (from - age) / Math.max(0.5, from - 1.5)));
    }

    /** 距離(m)に応じたスタミナの出方。成長途上の馬は長い距離で粘れない(1600m以下は影響なし、3200mで最大)。 */
    public static double staminaMul(Growth g, double age, int distance) {
        double pen = TradeSettings.get("growth.longPenalty") / 100.0;
        double df = Math.max(0.0, Math.min(1.0, (distance - 1600) / 1600.0));
        return 1.0 - pen * immaturity(g, age) * df;
    }

    // ------------------------------------------------------------ 訓練

    /** 充実期を過ぎた馬の訓練の効きやすさ(1→小さく)。 */
    public static double trainMul(Growth g, double age) {
        double y = over(g, age);
        if (y <= 0) return 1.0;
        double k = TradeSettings.get("growth.trainFade") * aging(g);
        return Math.max(0.05, Math.exp(-k * y));
    }

    /** 才能ぶんの上限の倍率(型ごと。晩成ほど大きい)。 */
    public static double ceiling(Growth g) { return v("ceil", g); }

    /** 現在の潜在能力にかける倍率。充実期を過ぎると、年々、伸びしろが減る。 */
    public static double potentialMul(Growth g, double age) {
        double y = over(g, age);
        if (y <= 0) return 1.0;
        double floor = TradeSettings.get("growth.potentialFloor") / 100.0;
        double dec = TradeSettings.get("growth.potentialDecay") / 100.0 * aging(g);
        return Math.max(floor, 1.0 - dec * y);
    }

    /** 充実期を過ぎた馬の、訓練中の怪我のしやすさ(倍率)。 */
    public static double injuryMul(Growth g, double age) {
        double y = over(g, age);
        return 1.0 + TradeSettings.get("growth.injuryAging") / 100.0 * aging(g) * y;
    }

    // ------------------------------------------------------------ 表示

    /** 時期の名前 */
    public static String phase(Growth g, double age) {
        if (age < peakFrom(g)) return "成長期";
        if (age <= peakTo(g)) return "充実期";
        return over(g, age) > 2.0 ? "晩年" : "下降期";
    }

    /** 説明文(図鑑・管理画面用) */
    public static String describe(Growth g) {
        return g.label + ": 才能は" + trim(matureAge(g)) + "歳で完成・充実期は" + trim(peakFrom(g)) + "〜" + trim(peakTo(g)) + "歳";
    }

    /** 馬の詳細に出す一行。「充実期 4.6〜6.2歳 ・ 今は成長期 ・ 力の出方 95% ・ 伸びしろ 88%」 */
    public static String note(Growth g, double age) {
        StringBuilder sb = new StringBuilder("充実期 " + trim(peakFrom(g)) + "〜" + trim(peakTo(g)) + "歳 ・ 今は" + phase(g, age));
        sb.append(" ・ 力の出方 ").append(Math.round(raceMul(g, Math.max(2.0, age)) * 100)).append('%');
        double pm = potentialMul(g, age);
        if (pm < 0.995) sb.append(" ・ 伸びしろ ").append(Math.round(pm * 100)).append('%');
        double tm = trainMul(g, age);
        if (tm < 0.995) sb.append(" ・ 訓練の効き ").append(Math.round(tm * 100)).append('%');
        return sb.toString();
    }

    private static String trim(double d) { return d == Math.rint(d) ? String.valueOf((int) d) : String.format("%.1f", d); }
}
