package com.keiba.core;

import java.util.ArrayList;
import java.util.List;

/**
 * 馬にかかっている「特殊アイテムの効果」({@link Horse#fx})の集計と、時間・出走回数での期限切れ。
 * レース用の能力(Entrant)は「出走受付の締め切り」の時点で作られるので、ここでの効果もその時点の値が使われる。
 */
public final class HorseFx {
    private HorseFx() {}

    public static boolean alive(Horse.Fx f, long now) {
        if (f.untilMs > 0 && now > 0 && now >= f.untilMs) return false;
        if (f.raceBound && f.races <= 0) return false;
        if (f.uses < 0) return false;
        return true;
    }

    /** 切れた効果を取り除く。変わったら true。 */
    public static boolean prune(Horse h, long now) {
        return h.fx.removeIf(f -> !alive(f, now));
    }

    public static List<Horse.Fx> active(Horse h, long now) {
        List<Horse.Fx> l = new ArrayList<>();
        for (Horse.Fx f : h.fx) if (alive(f, now)) l.add(f);
        return l;
    }

    /** stat 番目の能力にかかる、効果の合計(%)。全能力にかかる効果(stat=-1)も含む。 */
    public static double statPct(Horse h, int stat, long now) {
        double s = 0;
        for (Horse.Fx f : h.fx) if ("stat".equals(f.kind) && alive(f, now) && (f.stat < 0 || f.stat == stat)) s += f.v;
        return s;
    }

    /** 調子(−2〜2)に足す値。 */
    public static int cond(Horse h, long now) {
        double s = 0;
        for (Horse.Fx f : h.fx) if ("cond".equals(f.kind) && alive(f, now)) s += f.v;
        return (int) Math.round(s);
    }

    /** 疲れに上乗せする点数(レースの能力の計算だけに使う。馬の疲れそのものは変えない)。 */
    public static int tired(Horse h, long now) {
        double s = 0;
        for (Horse.Fx f : h.fx) if ("tired".equals(f.kind) && alive(f, now)) s += f.v;
        return (int) Math.round(s);
    }

    /** 種付けの受胎率・配合の運の上乗せ(残り回数のあるものすべて)。{受胎率の上乗せ(0〜1), 運の上乗せ(0〜1)}。 */
    public static double[] breedBonus(Horse h, long now) {
        double a = 0, b = 0;
        for (Horse.Fx f : h.fx) if ("breed".equals(f.kind) && alive(f, now) && f.uses > 0) { a += f.v / 100.0; b += f.v2; }
        return new double[]{a, b};
    }

    /** 種付けを1回行ったことにして、breed の効果の残り回数を1つ減らす。 */
    public static void useBreed(Horse h, long now) {
        for (Horse.Fx f : h.fx) if ("breed".equals(f.kind) && alive(f, now) && f.uses > 0) f.uses--;
        h.fx.removeIf(f -> "breed".equals(f.kind) && f.uses <= 0);
    }

    /** 妨害を防ぐ効果があれば1回ぶん使って true。 */
    public static boolean consumeWard(Horse h, long now) {
        for (Horse.Fx f : h.fx) if ("ward".equals(f.kind) && alive(f, now) && f.uses > 0) {
            f.uses--;
            h.fx.removeIf(x -> "ward".equals(x.kind) && x.uses <= 0);
            return true;
        }
        return false;
    }

    /** 妨害として掛かっている効果の数。 */
    public static int hostileCount(Horse h, long now) {
        int n = 0;
        for (Horse.Fx f : h.fx) if (f.hostile && alive(f, now)) n++;
        return n;
    }

    /** レースを1つ走り終えたとき。出走回数で切れる効果を1つ減らし、切れたものを取り除く。 */
    public static void afterRace(Horse h, long now) {
        if (h.fx.isEmpty()) return;
        for (Horse.Fx f : h.fx) if (f.raceBound && f.races > 0) f.races--;
        h.fx.removeIf(f -> (f.raceBound && f.races <= 0) || !alive(f, now));
    }
}
