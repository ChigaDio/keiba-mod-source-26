package com.keiba.core;

import java.time.LocalDate;
import java.util.*;

/**
 * ターフスポーツのランキング。デイリー(日ごと・最大7日)とウィークリー(週ごと)の2通り。
 *   馬主 / 生産牧場 / 競走馬(年齢ごと) / サイアー(産駒が牡馬・牝馬ごと) … その期間に稼いだ賞金の順(勝ち数は副題)
 *   幼駒 … いま幼駒の馬を、推奨価格(相場の目安)の高い順に
 * レースが確定するたびに「いまの日」「いまの週」の集計へ足し、日(週)が替わると確定して保存する(NS "boards")。
 * 画面は offset=0(集計中)、1(前の日・週)… を選ぶ。順位の増減は1つ前の確定分との比べ。日の区切りは board.tzHours(既定9=日本時間)。
 * 数値はすべて TradeSettings(board.*)=管理画面。
 */
public final class Boards {
    public static final String NS = "boards";
    public static final String[] TYPES = {"owner", "farm", "horse", "sire", "foal"};
    public static final int[] AGES = {2, 3, 4, 5};

    private static final class Ctr {
        String name = "", sub = "", id = "", horseId = "", owner = "";
        long earn; int wins, runs, g1, age;
        Map<String, Object> toMap() { return Json.map("name", name, "sub", sub, "id", id, "horseId", horseId, "owner", owner, "earn", earn, "wins", wins, "runs", runs, "g1", g1, "age", age); }
        static Ctr fromMap(Map<String, Object> m) {
            Ctr c = new Ctr(); c.name = Json.str(m, "name", ""); c.sub = Json.str(m, "sub", ""); c.id = Json.str(m, "id", ""); c.horseId = Json.str(m, "horseId", ""); c.owner = Json.str(m, "owner", "");
            c.earn = Json.l(m, "earn", 0); c.wins = Json.i(m, "wins", 0); c.runs = Json.i(m, "runs", 0); c.g1 = Json.i(m, "g1", 0); c.age = Json.i(m, "age", 0);
            return c;
        }
    }

    /** 1つの期間(日または週)の集計。 */
    private static final class Period {
        long idx = -1;
        final Map<String, Ctr> ctr = new HashMap<>();
        final Map<String, Long> stat = new HashMap<>();
        final Map<String, List<String>> notes = new HashMap<>();
        Map<String, Object> toMap() {
            Map<String, Object> c = new LinkedHashMap<>();
            for (Map.Entry<String, Ctr> e : ctr.entrySet()) c.put(e.getKey(), e.getValue().toMap());
            Map<String, Object> s = new LinkedHashMap<>(); for (Map.Entry<String, Long> e : stat.entrySet()) s.put(e.getKey(), e.getValue());
            Map<String, Object> n = new LinkedHashMap<>(); for (Map.Entry<String, List<String>> e : notes.entrySet()) n.put(e.getKey(), new ArrayList<Object>(e.getValue()));
            return Json.map("idx", idx, "ctr", c, "stat", s, "notes", n);
        }
        @SuppressWarnings("unchecked")
        static Period fromMap(Map<String, Object> m) {
            Period p = new Period();
            if (m == null) return p;
            p.idx = Json.l(m, "idx", -1);
            Map<String, Object> c = Json.obj(m, "ctr"); for (Map.Entry<String, Object> e : c.entrySet()) if (e.getValue() instanceof Map) p.ctr.put(e.getKey(), Ctr.fromMap((Map<String, Object>) e.getValue()));
            Map<String, Object> s = Json.obj(m, "stat"); for (Map.Entry<String, Object> e : s.entrySet()) p.stat.put(e.getKey(), ((Number) e.getValue()).longValue());
            Map<String, Object> n = Json.obj(m, "notes"); for (Map.Entry<String, Object> e : n.entrySet()) { List<String> l = new ArrayList<>(); for (Object o : (List<Object>) e.getValue()) l.add(String.valueOf(o)); p.notes.put(e.getKey(), l); }
            return p;
        }
    }

    private final GameData data;
    private final Period day = new Period(), week = new Period();
    private boolean loaded, dirty;
    private long lastFlushMs;
    private List<Map<String, Object>> foalCache = new ArrayList<>();
    private long foalCacheMs;

    public Boards(GameData data) { this.data = data; }

    // ------------------------------------------------------------------ 日・週の番号

    static long dayOf(long now) { if (Ops.active()) return Ops.dayIndex(now); return Math.floorDiv(now + (long) (TradeSettings.get("board.tzHours") * 3_600_000.0), 86_400_000L); }
    static long weekOf(long dayIdx) { return Math.floorDiv(dayIdx + 3, 7L); }     // 月曜はじまり(1970-01-01 は木曜)
    static String dayLabel(long idx) { LocalDate d = LocalDate.ofEpochDay(idx); return d.getMonthValue() + "/" + d.getDayOfMonth() + "(" + "月火水木金土日".charAt(d.getDayOfWeek().getValue() - 1) + ")"; }
    static String weekLabel(long idx) { LocalDate d = LocalDate.ofEpochDay(idx * 7 - 3); return d.getMonthValue() + "/" + d.getDayOfMonth() + "の週"; }

    /** いまの時刻の日(曜日 1=月〜7=日, 時 0〜23)。定期ニュースの時刻の判定に使う。 */
    public static int hourOf(long now) { return (int) Math.floorMod(Math.floorDiv(now + (long) (TradeSettings.get("board.tzHours") * 3_600_000.0), 3_600_000L), 24L); }
    public static int weekdayOf(long now) { return LocalDate.ofEpochDay(dayOf(now)).getDayOfWeek().getValue(); }
    public static long dayIndex(long now) { return dayOf(now); }

    // ------------------------------------------------------------------ 読み込み・保存

    private synchronized void load(long now) {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(NS, "live");
        if (m != null) {
            Period d = Period.fromMap(Json.obj(m, "day")), w = Period.fromMap(Json.obj(m, "week"));
            copy(d, day); copy(w, week);
        }
        if (day.idx < 0) { day.idx = dayOf(now); }
        if (week.idx < 0) { week.idx = weekOf(dayOf(now)); }
    }

    private static void copy(Period from, Period to) { to.idx = from.idx; to.ctr.clear(); to.ctr.putAll(from.ctr); to.stat.clear(); to.stat.putAll(from.stat); to.notes.clear(); to.notes.putAll(from.notes); }

    private void flush(long now) {
        if (!dirty) return;
        dirty = false; lastFlushMs = now;
        data.store.putMap(NS, "live", Json.map("day", day.toMap(), "week", week.toMap()));
    }

    /** 毎秒でも呼んでよい。日(週)が替わったら確定して保存し、新しい集計を始める。 */
    public synchronized void tick(long now) {
        load(now);
        long di = dayOf(now), wi = weekOf(di);
        if (di > day.idx) { finalizePeriod(day, true, now); day.ctr.clear(); day.stat.clear(); day.notes.clear(); day.idx = di; dirty = true; }
        if (wi > week.idx) { finalizePeriod(week, false, now); week.ctr.clear(); week.stat.clear(); week.notes.clear(); week.idx = wi; dirty = true; }
        if (dirty && now - lastFlushMs >= 10_000) flush(now);
    }

    public synchronized void flushNow(long now) { load(now); dirty = true; flush(now); }

    // ------------------------------------------------------------------ 集計

    /** レース確定時に呼ぶ。horses=記録のある馬。 */
    public synchronized void onRace(RaceFactory.Prepared p, Map<String, Horse> horses, long now) {
        load(now); tick(now);
        if (p == null || p.result == null || p.result.order == null || horses == null) return;
        int n = p.field.size();
        boolean g1 = p.def.officialGrade() == Enums.Grade.G1;
        bump("races", 1);
        if (g1) bump("g1", 1);
        for (int k = 0; k < n; k++) {
            Entrant e = p.field.get(p.result.order[k]);
            Horse h = horses.get(e.id);
            if (h == null) continue;
            int rank = k + 1;
            long prize = RaceFactory.prizeFor(p.def, rank);
            boolean win = rank == 1;
            int age = h.raceAge(now, Training.CFG.yearMs);
            for (Period per : new Period[]{day, week}) {
                if (!h.ownerUuid.isEmpty()) add(per, "owner|" + h.ownerUuid, h.ownerName, "", h.id, prize, win, g1 && win, 0);
                if (!h.breederUuid.isEmpty()) add(per, "farm|" + h.breederUuid, h.breederName, "", h.id, prize, win, g1 && win, 0);
                add(per, "horse|" + h.id, h.name, h.ownerName, h.id, prize, win, g1 && win, age);
                if (!h.sireId.isEmpty() && !h.sireName.isEmpty())
                    add(per, "sire|" + (h.sex == Enums.Sex.FILLY ? "filly" : "colt") + "|" + h.sireId, h.sireName, "", h.id, prize, win, g1 && win, 0);
            }
            if (win && g1) note("g1w", p.def.name + ":" + e.name);
            else if (win && p.def.officialGrade().rank <= Enums.Grade.G3.rank) note("grw", p.def.name + ":" + e.name);
        }
        dirty = true;
    }

    private void add(Period per, String key, String name, String sub, String horseId, long prize, boolean win, boolean g1, int age) {
        Ctr c = per.ctr.computeIfAbsent(key, k -> new Ctr());
        c.id = key.substring(key.lastIndexOf('|') + 1); c.name = name; c.owner = sub; if (!horseId.isEmpty() && key.startsWith("horse|")) c.horseId = horseId;
        c.earn += prize; c.runs++; if (win) c.wins++; if (g1) c.g1++; if (age > 0) c.age = age;
    }

    public synchronized void bump(String key, long delta) { day.stat.merge(key, delta, Long::sum); week.stat.merge(key, delta, Long::sum); dirty = true; }

    public synchronized void note(String key, String text) {
        for (Period per : new Period[]{day, week}) { List<String> l = per.notes.computeIfAbsent(key, k -> new ArrayList<>()); l.add(text); while (l.size() > 12) l.remove(0); }
        dirty = true;
    }

    /** 集計中の日・週の合計値。period=daily|weekly。 */
    public synchronized long stat(String period, String key, long now) { load(now); Period p = period.equals("weekly") ? week : day; return p.stat.getOrDefault(key, 0L); }

    public synchronized List<String> notes(String period, String key, long now) { load(now); Period p = period.equals("weekly") ? week : day; return new ArrayList<>(p.notes.getOrDefault(key, List.of())); }

    // ------------------------------------------------------------------ 表を作る

    static String boardKey(String type, int age, String sex) {
        switch (type) {
            case "horse": return "horse:" + (age >= 5 ? 5 : age >= 2 ? age : 0);
            case "sire": return "sire:" + ("filly".equals(sex) ? "filly" : "colt");
            default: return type;
        }
    }

    private List<String> allKeys() {
        List<String> k = new ArrayList<>(Arrays.asList("owner", "farm", "horse:0"));
        for (int a : AGES) k.add("horse:" + a);
        k.addAll(Arrays.asList("sire:colt", "sire:filly", "foal"));
        return k;
    }

    private List<Map<String, Object>> rowsFor(Period per, String key, long now) {
        if (key.equals("foal")) return foalRows(now);
        String type = key.contains(":") ? key.substring(0, key.indexOf(':')) : key, arg = key.contains(":") ? key.substring(key.indexOf(':') + 1) : "";
        List<Ctr> l = new ArrayList<>();
        for (Map.Entry<String, Ctr> e : per.ctr.entrySet()) {
            String ck = e.getKey();
            if (!ck.startsWith(type + "|")) continue;
            Ctr c = e.getValue();
            if (type.equals("sire") && !ck.startsWith("sire|" + arg + "|")) continue;
            if (type.equals("horse") && !arg.equals("0")) { int a = Integer.parseInt(arg); if (a >= 5 ? c.age < 5 : c.age != a) continue; }
            l.add(c);
        }
        l.sort((a, b) -> a.earn != b.earn ? Long.compare(b.earn, a.earn) : a.wins != b.wins ? Integer.compare(b.wins, a.wins) : a.name.compareTo(b.name));
        int rows = TradeSettings.i("board.rows");
        List<Map<String, Object>> out = new ArrayList<>();
        for (Ctr c : l) {
            if (out.size() >= rows) break;
            if (c.earn <= 0 && c.wins <= 0) continue;
            String sub = type.equals("horse") ? (c.owner.isEmpty() ? "" : c.owner + " ・ ") + c.wins + "勝/" + c.runs + "戦" : c.wins + "勝/" + c.runs + "戦" + (c.g1 > 0 ? " ・ G1 " + c.g1 + "勝" : "");
            out.add(row(out.size() + 1, c.name, sub, c.earn, Money.fmt(c.earn), c.id, type.equals("horse") ? c.horseId : "", type.equals("horse") ? c.owner : ""));
        }
        return out;
    }

    private static Map<String, Object> row(int rank, String name, String sub, long value, String label, String id, String horseId, String owner) {
        return Json.map("rank", rank, "prev", 0, "move", 0, "name", name, "sub", sub, "value", value, "valueLabel", label, "id", id, "horseId", horseId, "ownerName", owner);
    }

    /** 幼駒を推奨価格(相場の目安)の高い順に。計算が重いので少しの間キャッシュする。 */
    private List<Map<String, Object>> foalRows(long now) {
        if (now - foalCacheMs < 60_000 && !foalCache.isEmpty()) return copyRows(foalCache);
        double maxAge = TradeSettings.get("board.foalAgeYears");
        List<Object[]> l = new ArrayList<>();
        for (Horse h : data.allHorses()) {
            if (h.deceased || h.retired || h.ageYears(now, Training.CFG.yearMs) >= maxAge) continue;
            long fair;
            try { fair = Valuation.horseFair(data, h, CpuOwner.Cat.FOAL, now); } catch (RuntimeException ex) { continue; }
            l.add(new Object[]{h, fair});
        }
        l.sort((a, b) -> Long.compare((Long) b[1], (Long) a[1]));
        List<Map<String, Object>> out = new ArrayList<>();
        int rows = TradeSettings.i("board.rows");
        for (Object[] x : l) {
            if (out.size() >= rows) break;
            Horse h = (Horse) x[0]; long fair = (Long) x[1];
            String sub = (h.sireName.isEmpty() ? "" : "父" + h.sireName) + (h.damName.isEmpty() ? "" : " 母" + h.damName) + (h.ownerName.isEmpty() ? "" : " ・ " + h.ownerName);
            out.add(row(out.size() + 1, h.name, sub.trim(), fair, Money.fmt(fair), h.id, h.id, h.ownerName));
        }
        foalCache = out; foalCacheMs = now;
        return copyRows(out);
    }

    private static List<Map<String, Object>> copyRows(List<Map<String, Object>> l) { List<Map<String, Object>> o = new ArrayList<>(); for (Map<String, Object> m : l) o.add(new LinkedHashMap<>(m)); return o; }

    /** rows に、prev(1つ前の確定分の順位)と move(上昇が正)を入れる。 */
    private static void applyMoves(List<Map<String, Object>> rows, List<Map<String, Object>> prevRows) {
        Map<String, Integer> prev = new HashMap<>();
        if (prevRows != null) for (Map<String, Object> m : prevRows) prev.put(Json.str(m, "id", ""), Json.i(m, "rank", 0));
        for (Map<String, Object> m : rows) {
            Integer pr = prev.get(Json.str(m, "id", ""));
            int rank = Json.i(m, "rank", 0);
            m.put("prev", pr == null ? 0 : pr);
            m.put("move", pr == null ? 0 : pr - rank);
            m.put("isNew", pr == null && prevRows != null && !prevRows.isEmpty());
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> storedRows(String periodKey, long idx, String key) {
        Map<String, Object> d = data.store.getMap(NS, periodKey + idx);
        if (d == null) return null;
        Object o = Json.obj(d, "b").get(key);
        if (!(o instanceof List)) return null;
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object x : (List<Object>) o) if (x instanceof Map) out.add((Map<String, Object>) x);
        return out;
    }

    /** 保存してある確定済みの番号(新しい順)。 */
    private List<Long> storedIdx(String prefix) {
        List<Long> l = new ArrayList<>();
        for (String id : data.store.ids(NS)) if (id.startsWith(prefix) && id.length() > 1) { try { l.add(Long.parseLong(id.substring(1))); } catch (NumberFormatException ignored) { } }
        l.sort(Collections.reverseOrder());
        return l;
    }

    private void finalizePeriod(Period per, boolean daily, long now) {
        if (per.idx < 0) return;
        String pk = daily ? "d" : "w";
        Map<String, Object> b = new LinkedHashMap<>();
        List<Long> prior = storedIdx(pk);
        long prevIdx = prior.isEmpty() ? -1 : prior.get(0);
        for (String key : allKeys()) {
            List<Map<String, Object>> rows = rowsFor(per, key, now);
            applyMoves(rows, prevIdx < 0 ? null : storedRows(pk, prevIdx, key));
            b.put(key, new ArrayList<Object>(rows));
        }
        Map<String, Object> doc = Json.map("idx", per.idx, "b", b, "stat", per.toMap().get("stat"), "notes", per.toMap().get("notes"));
        data.store.putMap(NS, pk + per.idx, doc);
        int keep = Math.max(1, (daily ? Math.min(7, TradeSettings.i("board.keepDays")) : TradeSettings.i("board.keepWeeks")) - 1);
        List<Long> all = storedIdx(pk);
        for (int i = keep; i < all.size(); i++) data.store.delete(NS, pk + all.get(i));
    }

    // ------------------------------------------------------------------ 画面用

    /** type=owner|farm|horse|sire|foal, period=daily|weekly, offset=0(集計中)〜, age=競走馬の年齢(2〜5。5は5歳以上。0=全体), sex=colt|filly(サイアー)。 */
    public synchronized Map<String, Object> view(String type, String period, int offset, int age, String sex, long now) {
        load(now); tick(now);
        boolean daily = !"weekly".equals(period);
        if (!Arrays.asList(TYPES).contains(type)) type = "owner";
        Period cur = daily ? day : week;
        String pk = daily ? "d" : "w";
        int keep = daily ? Math.min(7, TradeSettings.i("board.keepDays")) : TradeSettings.i("board.keepWeeks");
        List<Long> done = storedIdx(pk);
        while (done.size() > keep - 1) done.remove(done.size() - 1);
        int maxOffset = done.size();
        offset = Math.max(0, Math.min(maxOffset, offset));
        String key = boardKey(type, age, sex);
        List<String> labels = new ArrayList<>();
        labels.add(daily ? "きょう" : "今週");
        for (Long i : done) labels.add(daily ? dayLabel(i) : weekLabel(i));
        List<Map<String, Object>> rows;
        if (offset == 0) {
            rows = rowsFor(cur, key, now);
            applyMoves(rows, done.isEmpty() ? null : storedRows(pk, done.get(0), key));
        } else {
            List<Map<String, Object>> st = storedRows(pk, done.get(offset - 1), key);
            rows = st == null ? new ArrayList<>() : copyRows(st);
        }
        String title; String ageLabel = age >= 5 ? "5歳以上" : age >= 2 ? age + "歳" : "全年齢";
        switch (type) {
            case "owner": title = "馬主ランキング"; break;
            case "farm": title = "生産牧場ランキング"; break;
            case "horse": title = "競走馬ランキング(" + ageLabel + ")"; break;
            case "sire": title = "サイアーランキング(産駒が" + ("filly".equals(sex) ? "牝馬" : "牡馬") + ")"; break;
            default: title = "幼駒ランキング(推奨価格)"; break;
        }
        String label = labels.get(offset) + (type.equals("foal") ? "" : "の賞金");
        Map<String, Object> out = Json.map("type", type, "period", daily ? "daily" : "weekly", "offset", offset, "label", labels.get(offset), "days", new ArrayList<Object>(labels),
                "maxOffset", maxOffset, "rows", new ArrayList<Object>(rows), "title", title, "unit", "G", "age", age, "sex", "filly".equals(sex) ? "filly" : "colt", "updatedMs", now);
        out.put("caption", offset == 0 ? (type.equals("foal") ? "いまの幼駒を、推奨価格(相場の目安)の高い順に並べています" : (daily ? "きょうの0時からの賞金です" : "今週の月曜0時からの賞金です")) : label + "(確定)");
        return out;
    }

    /** 確定済みの日・週の記録(定期ニュース用)。offset=1 が前の日。無ければ null。 */
    @SuppressWarnings("unchecked")
    public synchronized Map<String, Object> finished(String period, int offset, long now) {
        load(now); tick(now);
        boolean daily = !"weekly".equals(period);
        List<Long> done = storedIdx(daily ? "d" : "w");
        if (offset < 1 || offset > done.size()) return null;
        return data.store.getMap(NS, (daily ? "d" : "w") + done.get(offset - 1));
    }

    /** 集計中の期間の先頭 n 件(記事の本文で使う)。type は board.view と同じ。 */
    public synchronized List<Map<String, Object>> top(String type, String period, int n, long now) {
        Map<String, Object> v = view(type, period, 0, 0, "colt", now);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : Json.list(v, "rows")) { if (out.size() >= n) break; out.add((Map<String, Object>) o); }
        return out;
    }
}
