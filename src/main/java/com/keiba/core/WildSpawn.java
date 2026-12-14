package com.keiba.core;

import com.keiba.core.Enums.Apt;
import com.keiba.core.Enums.Growth;
import com.keiba.core.Enums.Sex;
import com.keiba.core.Enums.Style;

import java.util.*;

/**
 * 野生馬のスポーン。管理者が置いた「スポーンブロック」(地点)ごとに、野生の馬が何頭か出て、時間がたつと入れ替わる。
 * 馬探屋は望遠鏡で様子を見て、近づいて捕まえる(捕まえる処理は {@link JobScout})。
 * 出る馬は、ランク(1〜5)・系統(○○系)・脚質・毛色を、重みで決める。重みは全体の設定(TradeSettings の「野生馬」)で、
 * 地点ごとに上書きもできる(Point.ov)。ここは数・時間・馬のデータを管理するだけで、馬の姿を世界に出すのは mc 側(WildStage)。
 */
public final class WildSpawn {
    public static final String[] LINES = {"ハート系", "ロード系", "ウィンド系", "ホライズン系", "ダンサー系", "ウィル系"};
    public static final String[] COATS = {"chestnut", "bay", "darkbay", "black", "palomino", "buckskin", "grey", "white"};
    public static final String[] COAT_JA = {"栗毛", "鹿毛", "黒鹿毛", "青毛", "月毛", "河原毛", "芦毛", "白毛"};
    public static final String[] STYLE_JA = {"逃げ", "先行", "差し", "追込"};
    public static final String[] RANK_JA = {"", "並", "良", "優", "秀", "極"};

    /** 地点ごとに上書きできる設定(それ以外は全体だけ)。 */
    public static boolean overridable(String key) {
        if (key == null || !key.startsWith("wild.") || TradeSettings.def(key) == null) return false;
        switch (key) {
            case "wild.enabled": case "wild.maxTotal": case "wild.look.variants": case "wild.showRange": case "wild.scope.range": case "wild.scope.maxLevel": case "wild.scope.cdSec": case "wild.capture.range": return false;
            default: return true;
        }
    }

    public static final class Wild {
        public String id = "", point = "";
        public int quality = 1;
        public long bornMs, expiresMs;
        /** 捕まえようとした回数(馬探屋ごと) */
        public final Map<String, Integer> tries = new LinkedHashMap<>();
        public Horse horse;

        public Map<String, Object> toMap() {
            Map<String, Object> t = new LinkedHashMap<>(); for (Map.Entry<String, Integer> e : tries.entrySet()) t.put(e.getKey(), (long) e.getValue());
            return Json.map("id", id, "point", point, "quality", (long) quality, "bornMs", bornMs, "expiresMs", expiresMs, "tries", t, "horse", horse == null ? null : horse.toMap());
        }
        @SuppressWarnings("unchecked")
        static Wild fromMap(Map<String, Object> m) {
            Wild w = new Wild();
            w.id = Json.str(m, "id", ""); w.point = Json.str(m, "point", ""); w.quality = Math.max(1, Math.min(5, Json.i(m, "quality", 1)));
            w.bornMs = Json.l(m, "bornMs", 0); w.expiresMs = Json.l(m, "expiresMs", 0);
            Object t = m.get("tries"); if (t instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) t).entrySet()) if (e.getValue() instanceof Number n) w.tries.put(e.getKey(), n.intValue());
            if (m.get("horse") instanceof Map) w.horse = Horse.fromMap((Map<String, Object>) m.get("horse"));
            return w;
        }
    }

    public static final class Point {
        public String id = "", name = "", dim = "";
        public int x, y, z;
        /** 地点ごとの設定の上書き(キー → 値) */
        public final Map<String, Double> ov = new LinkedHashMap<>();
        public final List<Wild> wilds = new ArrayList<>();
        /** 新しい馬が現れてよくなる時刻(1頭ぶんずつ) */
        public final List<Long> refill = new ArrayList<>();
        public long createdMs;

        public Map<String, Object> toMap() {
            Map<String, Object> o = new LinkedHashMap<>(); for (Map.Entry<String, Double> e : ov.entrySet()) o.put(e.getKey(), e.getValue());
            List<Object> w = new ArrayList<>(); for (Wild x : wilds) w.add(x.toMap());
            return Json.map("id", id, "name", name, "dim", dim, "x", (long) x, "y", (long) y, "z", (long) z, "ov", o, "wilds", w, "refill", new ArrayList<Object>(refill), "createdMs", createdMs);
        }
        @SuppressWarnings("unchecked")
        static Point fromMap(Map<String, Object> m) {
            Point p = new Point();
            p.id = Json.str(m, "id", ""); p.name = Json.str(m, "name", ""); p.dim = Json.str(m, "dim", ""); p.x = Json.i(m, "x", 0); p.y = Json.i(m, "y", 0); p.z = Json.i(m, "z", 0); p.createdMs = Json.l(m, "createdMs", 0);
            Object o = m.get("ov"); if (o instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) o).entrySet()) if (e.getValue() instanceof Number n) p.ov.put(e.getKey(), n.doubleValue());
            for (Object x : Json.list(m, "wilds")) if (x instanceof Map) { Wild w = Wild.fromMap((Map<String, Object>) x); if (!w.id.isEmpty() && w.horse != null) p.wilds.add(w); }
            for (Object x : Json.list(m, "refill")) if (x instanceof Number n) p.refill.add(n.longValue());
            return p;
        }
    }

    private final GameData data;
    private boolean loaded;
    private long seq, pseq;
    private final Map<String, Point> points = new LinkedHashMap<>();
    private static Map<String, StallionDef> lineDefs;

    public WildSpawn(GameData data) { this.data = data; }

    @SuppressWarnings("unchecked")
    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(Store.NS_META, "wildspawn");
        if (m == null) return;
        seq = Json.l(m, "seq", 0); pseq = Json.l(m, "pseq", 0);
        for (Object o : Json.list(m, "points")) if (o instanceof Map) { Point p = Point.fromMap((Map<String, Object>) o); if (!p.id.isEmpty()) points.put(p.id, p); }
    }

    private void save() {
        List<Object> l = new ArrayList<>();
        for (Point p : points.values()) l.add(p.toMap());
        data.store.putMap(Store.NS_META, "wildspawn", Json.map("seq", seq, "pseq", pseq, "points", l));
    }

    // ------------------------------------------------------------------ 設定(全体 + 地点の上書き)

    public double val(Point p, String key) {
        if (p != null) { Double v = p.ov.get(key); if (v != null) return v; }
        return TradeSettings.get(key);
    }
    private int count(Point p) { return (int) Math.round(Math.max(1, Math.min(32, val(p, "wild.perPoint")))); }
    /** 世界じゅうの野生馬の数(全地点の合計)。 */
    public synchronized int totalWilds() { int n = 0; for (Point q : points.values()) n += q.wilds.size(); return n; }
    public int maxTotal() { return (int) Math.round(Math.max(1, TradeSettings.get("wild.maxTotal"))); }
    private long rotateMs(Point p) { return Math.round(val(p, "wild.rotateMin") * 60_000L); }
    private long respawnMs(Point p) { return Math.round(val(p, "wild.respawnMin") * 60_000L); }

    // ------------------------------------------------------------------ 地点

    public synchronized Point addPoint(String name, String dim, int x, int y, int z, long now) {
        load();
        for (Point p : points.values()) if (p.dim.equals(dim) && p.x == x && p.y == y && p.z == z) return p;
        Point p = new Point();
        p.id = "p" + (++pseq); p.name = name == null || name.isEmpty() ? "野生馬の地点" + pseq : name; p.dim = dim; p.x = x; p.y = y; p.z = z; p.createdMs = now;
        for (int i = 0; i < count(p); i++) p.refill.add(now);
        points.put(p.id, p);
        save();
        return p;
    }

    public synchronized boolean removePoint(String id) {
        load();
        boolean r = points.remove(id) != null;
        if (r) save();
        return r;
    }

    public synchronized Point point(String id) { load(); return points.get(id); }
    public synchronized Point pointAt(String dim, int x, int y, int z) {
        load();
        for (Point p : points.values()) if (p.dim.equals(dim) && p.x == x && p.y == y && p.z == z) return p;
        return null;
    }
    public synchronized List<Point> points() { load(); return new ArrayList<>(points.values()); }

    public synchronized boolean rename(String id, String name) {
        load();
        Point p = points.get(id);
        if (p == null || name == null || name.trim().isEmpty()) return false;
        p.name = name.trim().length() > 20 ? name.trim().substring(0, 20) : name.trim();
        save();
        return true;
    }

    /** 地点ごとの上書き。value が null なら全体の設定にもどす。範囲外は丸める。 */
    public synchronized Jobs.Res setOverride(String id, String key, Double value) {
        load();
        Point p = points.get(id);
        if (p == null) return Jobs.Res.no("その地点はありません");
        if (!overridable(key)) return Jobs.Res.no("その設定は地点ごとには変えられません");
        if (value == null) p.ov.remove(key);
        else {
            TradeSettings.Def d = TradeSettings.def(key);
            p.ov.put(key, Math.max(d.min, Math.min(d.max, value)));
        }
        save();
        return Jobs.Res.ok(value == null ? "全体の設定にもどしました" : "変えました");
    }

    // ------------------------------------------------------------------ 時間の進み

    /** 定期処理: 時間がたった馬を去らせ、足りない馬を補う。変わった地点の数を返す。 */
    public synchronized int tick(long now) {
        load();
        if (TradeSettings.i("wild.enabled") == 0) return 0;
        int changed = 0;
        for (Point p : points.values()) {
            boolean ch = false;
            for (Iterator<Wild> it = p.wilds.iterator(); it.hasNext(); ) {
                Wild w = it.next();
                if (now >= w.expiresMs) { it.remove(); p.refill.add(Ops.after(now, respawnMs(p))); ch = true; }
            }
            int cnt = count(p);
            while (p.wilds.size() > cnt) { p.wilds.remove(0); ch = true; }   // 数を減らしたとき、古い馬から去る
            while (p.wilds.size() + p.refill.size() > cnt && !p.refill.isEmpty()) { p.refill.remove(p.refill.size() - 1); ch = true; }
            while (p.wilds.size() + p.refill.size() < cnt) { p.refill.add(now); ch = true; }   // 数を増やしたとき
            Collections.sort(p.refill);
            while (!p.refill.isEmpty() && p.refill.get(0) <= now && p.wilds.size() < cnt && totalWilds() < maxTotal()) {
                p.refill.remove(0);
                p.wilds.add(roll(p, now));
                ch = true;
            }
            if (ch) changed++;
        }
        if (changed > 0) save();
        return changed;
    }

    /** 足りない馬をいますぐ出す。 */
    public synchronized int fillNow(String id, long now) {
        load();
        Point p = points.get(id);
        if (p == null) return 0;
        int n = 0, cnt = count(p);
        p.refill.clear();
        while (p.wilds.size() < cnt && totalWilds() < maxTotal()) { p.wilds.add(roll(p, now)); n++; }
        if (n > 0) save();
        return n;
    }

    /** 馬を全部入れ替える(設定を変えたあと、すぐ反映したいとき)。 */
    public synchronized int rerollAll(String id, long now) {
        load();
        Point p = points.get(id);
        if (p == null) return 0;
        p.wilds.clear(); p.refill.clear();
        int cnt = count(p), made = 0;
        for (int i = 0; i < cnt && totalWilds() < maxTotal(); i++) { p.wilds.add(roll(p, now)); made++; }
        save();
        return made;
    }

    public synchronized Wild find(String wildId) {
        load();
        for (Point p : points.values()) for (Wild w : p.wilds) if (w.id.equals(wildId)) return w;
        return null;
    }

    /** 捕まった・逃げられた: 地点から外して、あとで新しい馬が出るようにする。 */
    public synchronized boolean take(String wildId, long now) {
        load();
        for (Point p : points.values()) {
            for (Iterator<Wild> it = p.wilds.iterator(); it.hasNext(); ) {
                if (it.next().id.equals(wildId)) { it.remove(); p.refill.add(Ops.after(now, respawnMs(p))); save(); return true; }
            }
        }
        return false;
    }

    synchronized void touch() { save(); }

    // ------------------------------------------------------------------ 馬を作る

    private static double[] weights(Point p, WildSpawn ws, String prefix, int n) {
        double[] w = new double[n];
        for (int i = 0; i < n; i++) w[i] = Math.max(0, ws.val(p, prefix + (prefix.equals("wild.rank.") ? i + 1 : i)));
        return w;
    }

    static int pick(Rng rng, double[] w) {
        double sum = 0; for (double x : w) sum += x;
        if (sum <= 0) return rng.nextInt(w.length);
        double t = rng.nextDouble() * sum;
        for (int i = 0; i < w.length; i++) { t -= w[i]; if (t <= 0) return i; }
        return w.length - 1;
    }

    /** ランクの出やすさ(0〜1、合計1)。 */
    public double[] rankRates(Point p) { return norm(weights(p, this, "wild.rank.", 5)); }
    /** 系統の出やすさ: LINES の6つと、最後が「系統なし」。 */
    public double[] lineRates(Point p) {
        double[] w = new double[LINES.length + 1];
        for (int i = 0; i < LINES.length; i++) w[i] = Math.max(0, val(p, "wild.line." + i));
        w[LINES.length] = Math.max(0, val(p, "wild.line.none"));
        return norm(w);
    }
    public double[] styleRates(Point p) { return norm(weights(p, this, "wild.style.", 4)); }
    public double[] coatRates(Point p) { return norm(weights(p, this, "wild.coat.", COATS.length)); }
    public double[] growthRates(Point p) { return norm(weights(p, this, "wild.growth.", 5)); }
    /** 姿の出やすさ: DummyLook.values() と同じ並び(先頭が「ふつう」)。 */
    public double[] lookRates(Point p) {
        DummyLook[] ls = DummyLook.values();
        double[] w = new double[ls.length];
        for (int i = 0; i < ls.length; i++) w[i] = Math.max(0, val(p, "wild.look." + ls[i].name().toLowerCase()));
        return norm(w);
    }
    public static String lookName(int i) { DummyLook[] ls = DummyLook.values(); return i == 0 ? "ふつう" : ls[i].label; }
    private static double[] norm(double[] w) {
        double s = 0; for (double x : w) s += x;
        double[] r = new double[w.length];
        for (int i = 0; i < w.length; i++) r[i] = s <= 0 ? 1.0 / w.length : w[i] / s;
        return r;
    }

    private static synchronized StallionDef lineDef(String line) {
        if (lineDefs == null) {
            lineDefs = new LinkedHashMap<>();
            for (StallionDef d : StallionDef.defaults()) lineDefs.put(d.lineage, d);
        }
        return lineDefs.get(line);
    }

    /** 野生の馬を1頭作る(この地点の設定で)。 */
    Wild roll(Point p, long now) {
        long id = ++seq;
        Rng rng = new Rng(now * 0x9E3779B97F4A7C15L ^ (id * 31 + p.id.hashCode()));
        Wild w = new Wild();
        w.id = "wd" + id; w.point = p.id;
        w.quality = pick(rng, weights(p, this, "wild.rank.", 5)) + 1;
        double lvl = TradeSettings.get("job.scout.qualityBase") + TradeSettings.get("job.scout.qualityStep") * (w.quality - 1);
        double age = val(p, "wild.ageMin") + Math.max(0, val(p, "wild.ageMax") - val(p, "wild.ageMin")) * rng.nextDouble();
        Sex sex = rng.chance(Math.max(0, Math.min(100, val(p, "wild.fillyPct"))) / 100.0) ? Sex.FILLY : Sex.COLT;
        Horse h = StarterHorses.foal(rng.nextLong(), sex, now - Math.round(age * Training.CFG.yearMs), w.id, data.skills, (int) Math.round(lvl));
        // 系統
        int li = pick(rng, lineRates(p));
        if (li < LINES.length) applyLine(h, LINES[li], val(p, "wild.line.pot") / 100.0);
        // 脚質
        int si = pick(rng, weights(p, this, "wild.style.", 4));
        applyStyle(h, si);
        // 毛色と模様
        h.coat = h.coat.recolor(COATS[pick(rng, weights(p, this, "wild.coat.", COATS.length))], rng);
        if (rng.chance(val(p, "wild.pat.roan") / 100.0)) h.coat = h.coat.recolor("roan", rng);
        if (rng.chance(val(p, "wild.pat.pinto") / 100.0)) h.coat = h.coat.recolor("pinto", rng);
        if (rng.chance(val(p, "wild.pat.dapple") / 100.0)) h.coat = h.coat.recolor("dapple", rng);
        // 成長タイプと姿(別の乱数: 既存の抽選の並びを変えない)
        Rng r2 = new Rng((now ^ (id * 0x2545F4914F6CDD1DL)) + 77);
        h.growth = Growth.values()[pick(r2, weights(p, this, "wild.growth.", 5))];
        int lk = pick(r2, lookRates(p));
        int nv = (int) Math.round(Math.max(1, Math.min(8, val(p, "wild.look.variants"))));
        h.look = lk == 0 ? "" : DummyLook.make(DummyLook.values()[lk], r2.nextInt(nv));
        w.horse = h; w.bornMs = now;
        double jitter = 0.75 + 0.5 * rng.nextDouble();   // 馬ごとに去る時刻をずらす
        w.expiresMs = Ops.after(now, Math.round(rotateMs(p) * jitter));
        return w;
    }

    /** 系統らしさ: 素質の形と距離の得意不得意を、その系統の標準的な種牡馬に近づける。 */
    static void applyLine(Horse h, String line, double power) {
        h.lineage = line;
        StallionDef d = lineDef(line);
        if (d == null || power <= 0) return;
        double mean = 0; for (int i = 0; i < 5; i++) mean += d.potential.get(i); mean /= 5.0;
        if (mean <= 0) return;
        for (int i = 0; i < 5; i++) {
            double ratio = d.potential.get(i) / mean;
            h.potential.set(i, (int) Math.round(h.potential.get(i) * (1.0 + power * (ratio - 1.0))));
        }
        if (power >= 0.2) { h.apt.sprint = d.apt.sprint; h.apt.mile = d.apt.mile; h.apt.middle = d.apt.middle; h.apt.longD = d.apt.longD; }
    }

    static void applyStyle(Horse h, int si) {
        Apt[] a = {Apt.C, Apt.C, Apt.C, Apt.C};
        a[si] = Apt.A;
        if (si > 0) a[si - 1] = Apt.B;
        if (si < 3) a[si + 1] = Apt.B;
        h.apt.nige = a[0]; h.apt.senko = a[1]; h.apt.sashi = a[2]; h.apt.oikomi = a[3];
        h.style = Style.values()[si];
    }

    // ------------------------------------------------------------------ 画面用

    public synchronized Map<String, Object> pointView(Point p, long now) {
        List<Object> ws = new ArrayList<>();
        for (Wild w : p.wilds) ws.add(Json.map("id", w.id, "quality", (long) w.quality, "rank", RANK_JA[w.quality], "sex", w.horse.sex.label, "lineage", w.horse.lineage.isEmpty() ? "系統なし" : w.horse.lineage,
                "style", w.horse.style.label, "growth", w.horse.growth.label, "look", DummyLook.special(w.horse.look) ? DummyLook.of(w.horse.look).label + "(色" + DummyLook.variant(w.horse.look) + ")" : "ふつう", "coat", w.horse.coat.japaneseName(), "leftMin", Math.max(0, Ops.elapsed(now, w.expiresMs) / 60_000L)));
        Map<String, Object> ov = new LinkedHashMap<>(); for (Map.Entry<String, Double> e : p.ov.entrySet()) ov.put(e.getKey(), e.getValue());
        return Json.map("id", p.id, "name", p.name, "dim", p.dim, "x", (long) p.x, "y", (long) p.y, "z", (long) p.z, "count", (long) count(p), "now", (long) p.wilds.size(), "waiting", (long) p.refill.size(),
                "rotateMin", val(p, "wild.rotateMin"), "respawnMin", val(p, "wild.respawnMin"), "radius", val(p, "wild.radius"), "ov", ov, "wilds", ws,
                "rankRates", pct(rankRates(p)), "lineRates", pct(lineRates(p)), "styleRates", pct(styleRates(p)), "coatRates", pct(coatRates(p)),
                "growthRates", pct(growthRates(p)), "lookRates", pct(lookRates(p)));
    }

    private static List<Object> pct(double[] r) { List<Object> l = new ArrayList<>(); for (double x : r) l.add(Math.round(x * 1000) / 10.0); return l; }

    /** 管理画面用: すべての地点と、設定の名前の並び。 */
    public synchronized Map<String, Object> adminView(long now) {
        load();
        List<Object> ps = new ArrayList<>();
        for (Point p : points.values()) ps.add(pointView(p, now));
        List<Object> lines = new ArrayList<>(); for (String s : LINES) lines.add(s); lines.add("系統なし");
        List<Object> coats = new ArrayList<>(); for (String s : COAT_JA) coats.add(s);
        List<Object> styles = new ArrayList<>(); for (String s : STYLE_JA) styles.add(s);
        List<Object> ranks = new ArrayList<>(); for (int i = 1; i <= 5; i++) ranks.add(RANK_JA[i]);
        List<Object> growths = new ArrayList<>(); for (Growth g : Growth.values()) growths.add(g.label);
        List<Object> looks = new ArrayList<>(); for (int i = 0; i < DummyLook.values().length; i++) looks.add(lookName(i));
        return Json.map("enabled", TradeSettings.i("wild.enabled") != 0, "points", ps, "lineNames", lines, "coatNames", coats, "styleNames", styles, "rankNames", ranks,
                "growthNames", growths, "lookNames", looks, "total", (long) totalWilds(), "maxTotal", (long) maxTotal());
    }
}
