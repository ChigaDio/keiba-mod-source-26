package com.keiba.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1つの馬場(芝 or ダート)の周回コース。直線2本 + 半円コーナー2つのスタジアム形状。
 *
 * 周回座標 u は「ホームストレッチの入口 = 0」から進行方向に増える。
 * u: [0,homeStraight) ホーム直線 → ゴール板(u=homeStraight) → [〜homeStraight+overrun) ゴール後の直線
 *    → 1・2コーナー(半円) → 向こう正面(back) → 3・4コーナー(半円) → 再びホーム直線
 * 内ラチ沿いを基準に距離を測り、外を回ると (R+lane)/R 倍の距離を走る。
 */
public final class CourseLayout {

    public static final class Slope {
        public final double u0, u1, grade;
        public Slope(double u0, double u1, double grade) { this.u0 = u0; this.u1 = u1; this.grade = grade; }
    }

    public String name = "";
    public Enums.Surface surface = Enums.Surface.TURF;
    /** 内ラチ沿い一周の長さ[m] */
    public double circumference;
    /** ゴール板までのホームストレッチ長[m] */
    public double homeStraight;
    /** ゴール板から1コーナー入口までの直線[m] */
    public double overrun = 100;
    /** 向こう正面の長さ[m]。0 なら ホーム直線総長と同じ */
    public double backStraight = 0;
    /** 走路幅[m](内ラチ〜外ラチ) */
    public double width = 25;
    /** true=右回り(時計回り) */
    public boolean clockwise = true;
    public List<Slope> slopes = new ArrayList<>();

    // ---- 派生値 ----
    private double front, back, corner, radius, loop;
    /** 描画・座標用の形(ワールドに置くときの幾何)。走行距離の計算(front/back/corner/radius)とは別。 */
    private double geoS, geoR;
    /** 芝の内側に入れ子で置けたか(置けなければ別ループとして並べる)。 */
    public boolean nested = false;
    public boolean nestChecked = false;
    /** 入れ子のときの、外側コースの座標系での原点のずれ[m](ローカル座標)。 */
    public double nestDx, nestDz;

    public CourseLayout build() {
        front = homeStraight + overrun;
        back = backStraight > 0 ? backStraight : front;
        loop = circumference;
        corner = (loop - front - back) / 2.0;
        if (corner < 60) throw new IllegalStateException("コーナーが短すぎます(周長に対して直線が長い): " + name);
        radius = corner / Math.PI;
        geoR = radius;
        // 直線は上下で同じ長さにしないと周回がつながらない(ホーム側と向こう正面の長さが違うコースで、
        // 3コーナーの入口で座標が飛び、コースが途切れて馬がテレポートしていた)。2本の平均を幾何の直線長にする。
        geoS = (front + back) / 2.0;
        nested = false; nestChecked = false; nestDx = nestDz = 0;
        return this;
    }

    public double loopLength() { return loop; }
    public double radius() { return radius; }
    public double cornerLength() { return corner; }
    public double frontStraightLength() { return front; }
    public double backStraightLength() { return back; }

    public CourseLayout slope(double u0, double u1, double gradePercent) {
        slopes.add(new Slope(u0, u1, gradePercent));
        return this;
    }

    /** ゴール板の周回座標。 */
    public double finishU() { return homeStraight; }

    /** 距離 D のレースのスタート地点(周回座標)。ゴール板から D 手前。 */
    public double startU(double raceDistance) {
        double u = (homeStraight - raceDistance) % loop;
        if (u < 0) u += loop;
        return u;
    }

    private double wrap(double u) {
        u %= loop;
        if (u < 0) u += loop;
        return u;
    }

    // ---- セグメント判定 ----
    /** 0=ホーム側直線 1=1/2角 2=向こう正面 3=3/4角 */
    public int segment(double u) {
        u = wrap(u);
        if (u < front) return 0;
        if (u < front + corner) return 1;
        if (u < front + corner + back) return 2;
        return 3;
    }

    public boolean isStraight(double u) {
        int s = segment(u);
        return s == 0 || s == 2;
    }

    /** コーナー番号: 0=直線, 1,2=1・2コーナー(前半/後半), 3,4=3・4コーナー */
    public int cornerNo(double u) {
        u = wrap(u);
        int s = segment(u);
        if (s == 1) return (u - front) < corner / 2 ? 1 : 2;
        if (s == 3) return (u - front - corner - back) < corner / 2 ? 3 : 4;
        return 0;
    }

    /** 最終直線(最後のコーナーを出てからゴール板まで)か。進行距離 progress と合わせて呼ぶ。 */
    public boolean isHomeStretch(double u) {
        u = wrap(u);
        return u < homeStraight;
    }

    /** 勾配(%)。+は上り、-は下り。 */
    public double gradeAt(double u) {
        u = wrap(u);
        for (Slope s : slopes) if (u >= s.u0 && u < s.u1) return s.grade;
        return 0.0;
    }

    /** 走行距離の補正: 外ラチ側 lane メートルを走るときの 実距離/内ラチ距離 の逆数。 */
    public double progressFactor(double u, double lane) {
        int s = segment(u);
        if (s == 1 || s == 3) return 1.0 / (1.0 + LANE_LOSS * lane / radius);
        return 1.0;
    }

    /** 外を回るロスの強さ(1.0=幾何学どおり)。ゲームバランス上、少し緩める。 */
    public static double LANE_LOSS = 0.2;

    // ---- ワールド座標(競馬場生成・NPC導線・カメラ用) ----
    /**
     * ローカル座標を返す: {x, z, 進行方向(rad)}。進行方向ベクトルは (cos, sin) の (x,z) 表記。
     * 原点はホーム直線の内ラチ側入口、初期の進行方向は +x、その右手側が +z(MCでは東向きの右=南)。
     * 右回り(時計回り)なら内ラチは右手(+z)側、左回りは z を反転した鏡像になる。
     * lane は内ラチからの距離(外側へ)。
     */
    public double[] pointAt(double u, double lane) {
        u = wrap(u);
        double x, z, th;
        final double S = geoS, R = geoR;
        if (u < front) {
            x = u * (S / front); z = -lane; th = 0;
        } else if (u < front + corner) {
            double a = (u - front) / corner * Math.PI;
            double r = R + lane;
            x = S + r * Math.sin(a);
            z = R - r * Math.cos(a);
            th = a;
        } else if (u < front + corner + back) {
            double t = u - front - corner;
            x = S - t * (S / back); z = 2 * R + lane; th = Math.PI;
        } else {
            double a = (u - front - corner - back) / corner * Math.PI;
            double r = R + lane;
            x = -r * Math.sin(a);
            z = R + r * Math.cos(a);
            th = Math.PI + a;
        }
        if (!clockwise) { z = -z; th = -th; }
        return new double[]{x, z, th};
    }

    /** 幾何上の直線の長さ[m]。 */
    public double geoStraight() { return geoS; }
    /** 幾何上のコーナー半径[m]。 */
    public double geoRadius() { return geoR; }
    /** 内ラチの内側(内馬場)の中心。{x, z}[m](ローカル座標・回り向き反映済み)。 */
    public double[] center() { return new double[]{geoS / 2.0, (clockwise ? 1 : -1) * geoR}; }

    /** ゴール板の x[m](ローカル座標。ホーム直線の入口が 0)。 */
    public double finishX() { return homeStraight * (geoS / front); }

    /**
     * outer(芝)の内ラチの内側に、この馬場(ダート)を同心で収める。収まれば true。
     * 実在のコースは、ダートが芝の内側にある。テンプレートの数値のままでは半径が足りないことがあるので、
     * コーナー半径を縮めて(その分、直線を長くして周長は保つ)入れる。それでも収まらなければ false(別ループとして並べる)。
     */
    public boolean nestInside(CourseLayout outer, double gap) {
        nestChecked = true; nested = false; nestDx = nestDz = 0;
        geoR = radius; geoS = (front + back) / 2.0;
        if (outer == null || outer.clockwise != clockwise) return false;
        double rg = Math.min(radius, outer.geoR - width - gap);
        if (rg < 20) return false;
        double sg = loop / 2.0 - Math.PI * rg;
        if (sg < 20) return false;
        // 外側の内ラチが作る楕円の左右の幅に収まるか
        double room = (outer.geoS + 2 * outer.geoR - 2 * gap) - (sg + 2 * rg + 2 * width);
        if (room < 0) {
            // 少し足りないときは、直線を最大8%まで縮めて入れる(見た目の縮尺がわずかに変わるだけ)
            if (-room > 0.08 * sg) return false;
            sg += room; room = 0;
        }
        geoR = rg; geoS = sg;
        // ゴール板をそろえたい(スタンドは1か所)。収まる範囲に丸める。
        double lo = -outer.geoR + gap + rg + width, hi = outer.geoS + outer.geoR - gap - sg - rg - width;
        double dx = Math.max(lo, Math.min(hi, outer.finishX() - finishX()));
        double sgn = clockwise ? 1 : -1;
        nestDx = dx; nestDz = sgn * (outer.geoR - rg);
        nested = true;
        return true;
    }

    /** 区間の長さの合計が周長と一致するかの検算用。 */
    public double checkSum() { return front + corner + back + corner; }

    // ---- JSON ----
    public Map<String, Object> toMap() {
        List<Object> sl = new ArrayList<>();
        for (Slope s : slopes) sl.add(Json.map("u0", s.u0, "u1", s.u1, "grade", s.grade));
        return Json.map("name", name, "surface", surface.name(), "circumference", circumference,
                "homeStraight", homeStraight, "overrun", overrun, "backStraight", backStraight,
                "width", width, "clockwise", clockwise, "slopes", sl);
    }

    public static CourseLayout fromMap(Map<String, Object> m) {
        CourseLayout c = new CourseLayout();
        c.name = Json.str(m, "name", "");
        c.surface = Json.en(m, "surface", Enums.Surface.class, Enums.Surface.TURF);
        c.circumference = Json.d(m, "circumference", 1800);
        c.homeStraight = Json.d(m, "homeStraight", 300);
        c.overrun = Json.d(m, "overrun", 100);
        c.backStraight = Json.d(m, "backStraight", 0);
        c.width = Json.d(m, "width", 25);
        c.clockwise = Json.b(m, "clockwise", true);
        for (Object o : Json.list(m, "slopes")) {
            @SuppressWarnings("unchecked") Map<String, Object> sm = (Map<String, Object>) o;
            c.slopes.add(new Slope(Json.d(sm, "u0", 0), Json.d(sm, "u1", 0), Json.d(sm, "grade", 0)));
        }
        return c.build();
    }
}
