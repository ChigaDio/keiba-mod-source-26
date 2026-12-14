package com.keiba.mc.world;

import com.keiba.core.CourseLayout;
import com.keiba.core.Enums;
import com.keiba.core.RaceDef;
import com.keiba.core.Venue;
import com.keiba.mc.KeibaConfig;
import net.minecraft.world.phys.Vec3;

/**
 * コースのローカル座標(m)とワールド座標(ブロック)の変換。
 * ローカル: 原点=ホーム直線の内ラチ入口、+x=進行方向、+z=右手。縮尺は KeibaConfig.metersPerBlock。
 * 回転は venue.rotationQuarter(0〜3)×90度(時計回り、上から見て)。
 */
public final class VenueGeometry {
    private VenueGeometry() {
    }

    public static final double DEFAULT_METERS_PER_BLOCK = 2.0;

    public static double metersPerBlock() {
        try {
            return KeibaConfig.METERS_PER_BLOCK.get();
        } catch (Throwable t) {
            return DEFAULT_METERS_PER_BLOCK;
        }
    }

    private static int[] origin(Venue v) {
        return v.origin != null && v.origin.length == 3 ? v.origin : new int[] { 0, 64, 0 };
    }

    /** ローカル(x,z)[m] → ワールド(x,z)[ブロック]。 */
    public static double[] toWorld(Venue v, double lx, double lz) {
        double s = metersPerBlock();
        double bx = lx / s, bz = lz / s;
        double rx, rz;
        switch (((v.rotationQuarter % 4) + 4) % 4) {
            case 1:
                rx = -bz;
                rz = bx;
                break;
            case 2:
                rx = -bx;
                rz = -bz;
                break;
            case 3:
                rx = bz;
                rz = -bx;
                break;
            default:
                rx = bx;
                rz = bz;
        }
        int[] o = origin(v);
        return new double[] { o[0] + 0.5 + rx, o[2] + 0.5 + rz };
    }

    /** ローカルの進行方向(rad, 0=+x, +z側へ増加)→ MCのyaw(度。南(+z)=0、西(-x)=90)。 */
    public static float yawOf(Venue v, double headingRad) {
        double a = headingRad + Math.toRadians(90.0 * (((v.rotationQuarter % 4) + 4) % 4));
        double dx = Math.cos(a), dz = Math.sin(a);
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** 芝とダートの間に空ける幅[m](内ラチ同士のあき)。 */
    public static final double NEST_GAP = 4.0;

    /**
     * 面ごとのローカル座標のずらし {dx, dz}[m]。芝を基準(0,0)とする。
     * ダートは実在の競馬場と同じく芝の内側に同心で入れる(収まらないコースは、芝の向こう側へ並べて置く)。
     * ゴール板の位置は芝とそろえる(入れ子のときは収まる範囲で)。
     */
    public static double[] shift(Venue v, Enums.Surface s) {
        if (s == Enums.Surface.TURF || !v.has(Enums.Surface.TURF) || !v.has(s))
            return new double[] { 0, 0 };
        CourseLayout t = v.course(Enums.Surface.TURF), d = v.course(s);
        if (!d.nestChecked)
            d.nestInside(t, NEST_GAP);
        if (d.nested)
            return new double[] { d.nestDx, d.nestDz };
        double sgn = t.clockwise ? 1 : -1;
        double dz = sgn * (2 * t.geoRadius() + t.width + d.width + 100);
        double dx = t.finishX() - d.finishX();
        return new double[] { dx, dz };
    }

    /** このコースが芝の内側に入っているか(別ループなら false)。 */
    public static boolean isNested(Venue v, Enums.Surface s) {
        if (s == Enums.Surface.TURF || !v.has(Enums.Surface.TURF) || !v.has(s))
            return false;
        shift(v, s);
        return v.course(s).nested;
    }

    /** コース上の位置 → {x, y, z, yaw}。y は venue.origin[1] + 1。 */
    public static double[] trackPoint(Venue v, Enums.Surface s, double u, double lane) {
        CourseLayout c = v.course(s);
        double[] p = c.pointAt(u, lane);
        double[] sh = shift(v, s);
        double[] w = toWorld(v, p[0] + sh[0], p[1] + sh[1]);
        return new double[] { w[0], origin(v)[1] + 1.0, w[1], yawOf(v, p[2]) };
    }

    /**
     * 競馬場が使える状態か(場所が決まり、施設の記録があり、生成の最中ではない)。
     * 建てていない・建築の途中の競馬場に馬やNPCを置くと、何もない空中や地下(原点付近のバベルの下など)に出てしまう。
     */
    public static boolean ready(Venue v) {
        return v != null && v.origin != null && v.origin.length >= 3 && !v.spots.isEmpty() && !v.courses.isEmpty()
                && !TrackBuilder.isBuilding(v);
    }

    /** 施設の位置。建てていない・建築の途中なら null(置き場所が無いものとして扱う)。 */
    public static Vec3 spot(Venue v, String key) {
        if (TrackBuilder.isBuilding(v))
            return null;
        int[] p = v.spots.get(key);
        if (p == null || p.length < 3)
            return null;
        return new Vec3(p[0] + 0.5, p[1], p[2] + 0.5);
    }

    /** ゲートの位置(馬番 number / 頭数 n)。スタート線上で内ラチ側から順に並ぶ(ゲートは馬番どおり)。 */
    public static Vec3 gateStall(Venue v, RaceDef def, int number, int n) {
        CourseLayout c = v.course(def.surface);
        double u = c.startU(def.distance);
        double usable = Math.max(4.0, c.width - 3.0);
        double lane = 1.5 + usable * (number - 0.5) / Math.max(1, n);
        double[] p = trackPoint(v, def.surface, u - 1.0, lane);
        return new Vec3(p[0], p[1], p[2]);
    }
}
