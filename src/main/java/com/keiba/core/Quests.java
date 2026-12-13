package com.keiba.core;

import java.time.*;
import java.time.temporal.IsoFields;
import java.util.*;

/**
 * 日替わり・週替わりクエスト。日替わり500種・週替わり500種(25種類の行動 × 5段階の難しさ × 4つの言い回し)を自動で作り、
 * 人ごとに、毎日・毎週、自動で数個ずつ選んで出す。達成すると報酬(G)が自動で入り、全部達成するとボーナス。
 * 進み具合は、行動ログ(Kpi)・バッジのフック・ジャックポットなどから数える。視聴者もマイページのオーナーも対象。
 */
public final class Quests {
    public static final String NS = "quests";

    // ------------------------------------------------------------------ 行動の種類(25)
    public static final class Metric {
        public final String id, noun, unit; public final boolean player, viewer, money; public final long[] daily, weekly;
        public final String need;   // "" / "horse"(馬がいる) / "mare"(牝馬がいる)
        Metric(String id, String noun, String unit, boolean player, boolean viewer, boolean money, String need, long[] daily, long[] weekly) {
            this.id = id; this.noun = noun; this.unit = unit; this.player = player; this.viewer = viewer; this.money = money; this.need = need; this.daily = daily; this.weekly = weekly;
        }
    }

    private static final long M = 10_000L;   // 1万
    public static final List<Metric> METRICS = List.of(
            new Metric("bet", "馬券を買う", "枚", true, true, false, "", new long[]{1, 3, 5, 10, 20}, new long[]{5, 15, 30, 60, 120}),
            new Metric("bet_amount", "馬券を合計で買う", "", true, true, true, "", new long[]{30 * M, 100 * M, 300 * M, 1000 * M, 3000 * M}, new long[]{200 * M, 700 * M, 2000 * M, 6000 * M, 20000 * M}),
            new Metric("win", "馬券を的中させる", "回", true, true, false, "", new long[]{1, 2, 3, 5, 8}, new long[]{2, 5, 10, 18, 30}),
            new Metric("payout_sum", "馬券の払戻を合計で受け取る", "", true, true, true, "", new long[]{30 * M, 100 * M, 500 * M, 2000 * M, 10000 * M}, new long[]{200 * M, 1000 * M, 4000 * M, 20000 * M, 100000 * M}),
            new Metric("watch", "レースを観戦する", "レース", true, true, false, "", new long[]{1, 2, 3, 5, 8}, new long[]{3, 8, 15, 25, 40}),
            new Metric("cheer", "馬を応援する", "回", true, true, false, "", new long[]{1, 3, 5, 10, 20}, new long[]{5, 15, 30, 60, 100}),
            new Metric("cast", "実況に書き込む", "回", true, true, false, "", new long[]{1, 2, 3, 5, 8}, new long[]{3, 8, 15, 25, 40}),
            new Metric("vote", "一口馬の名前を提案・投票する", "回", true, true, false, "", new long[]{1, 2, 3, 4, 5}, new long[]{2, 4, 6, 9, 13}),
            new Metric("club_buy", "一口馬主の口を買う", "口", true, true, false, "", new long[]{1, 2, 3, 5, 8}, new long[]{2, 4, 8, 15, 25}),
            new Metric("stock", "株を売買する", "回", true, true, false, "", new long[]{1, 2, 3, 5, 8}, new long[]{3, 6, 12, 20, 35}),
            new Metric("syn_buy", "シンジケートの口を買う", "口", true, true, false, "", new long[]{1, 2, 3, 4, 6}, new long[]{2, 4, 8, 12, 20}),
            new Metric("train", "馬を調教する", "回", true, false, false, "horse", new long[]{1, 2, 4, 6, 10}, new long[]{5, 12, 25, 40, 70}),
            new Metric("feed", "馬にえさを与える", "回", true, false, false, "horse", new long[]{1, 2, 3, 5, 8}, new long[]{4, 10, 20, 35, 60}),
            new Metric("rest", "馬を放牧する", "回", true, false, false, "horse", new long[]{1, 2, 3, 4, 6}, new long[]{3, 8, 15, 25, 40}),
            new Metric("vet", "馬を獣医に診てもらう", "回", true, false, false, "horse", new long[]{1, 2, 3, 4, 5}, new long[]{2, 4, 7, 10, 15}),
            new Metric("race_enter", "馬をレースに出走させる", "回", true, false, false, "horse", new long[]{1, 2, 3, 4, 6}, new long[]{3, 6, 10, 16, 25}),
            new Metric("breed", "種付けをする", "回", true, false, false, "mare", new long[]{1, 2, 3, 4, 5}, new long[]{2, 4, 6, 9, 13}),
            new Metric("foal", "仔馬を誕生させる", "頭", true, false, false, "mare", new long[]{1, 2, 3, 4, 5}, new long[]{2, 3, 5, 7, 9}),
            new Metric("market_list", "馬を売買の掲示板に出す", "頭", true, false, false, "horse", new long[]{1, 2, 3, 4, 5}, new long[]{2, 5, 8, 12, 18}),
            new Metric("market_sold", "馬を売る", "頭", true, false, false, "horse", new long[]{1, 2, 3, 4, 5}, new long[]{2, 4, 6, 9, 13}),
            new Metric("sale_bid", "セールで入札する", "回", true, false, false, "", new long[]{1, 2, 3, 5, 8}, new long[]{2, 5, 10, 18, 30}),
            new Metric("learn_skill", "馬にスキルを覚えさせる", "回", true, false, false, "horse", new long[]{1, 2, 3, 4, 5}, new long[]{2, 4, 7, 11, 17}),
            new Metric("upgrade", "牧場の施設を強化する", "回", true, false, false, "", new long[]{1, 2, 3, 4, 5}, new long[]{2, 4, 6, 9, 13}),
            new Metric("exchange", "換金所を使う", "回", true, false, false, "", new long[]{1, 2, 3, 4, 5}, new long[]{2, 5, 9, 15, 23}),
            new Metric("tip", "勝負師に予想を聞く", "回", true, false, false, "", new long[]{1, 2, 3, 4, 5}, new long[]{2, 4, 7, 11, 17}));
    private static final Map<String, Metric> BY_METRIC = new LinkedHashMap<>();
    static { for (Metric m : METRICS) BY_METRIC.put(m.id, m); }

    public static final String[] TIERS = {"入門", "ふつう", "がんばり", "達人", "伝説"};
    private static final long[] TIER_MULT = {1, 2, 4, 8, 16};
    private static final String[] DAILY_FLAVOR = {"朝のうちに", "お昼までに", "夕方までに", "夜のうちに"};
    private static final String[] WEEKLY_FLAVOR = {"週のはじめに", "週なかばに", "週末までに", "今週のうちに"};
    private static final double[] FLAVOR_MULT = {1.0, 1.0, 1.1, 1.2};

    /** クエストの定義(日替わりの d-0001〜d-0500、週替わりの w-0001〜w-0500)。 */
    public static final class Def {
        public final String id, metric, title, desc; public final boolean weekly; public final int tier, flavor; public final long target;
        Def(String id, String metric, boolean weekly, int tier, int flavor, long target, String title, String desc) {
            this.id = id; this.metric = metric; this.weekly = weekly; this.tier = tier; this.flavor = flavor; this.target = target; this.title = title; this.desc = desc;
        }
    }

    public static final List<Def> DAILY, WEEKLY;
    private static final Map<String, Def> BY_ID = new HashMap<>();

    private static String amountText(Metric m, long n) { return m.money ? Money.fmt(n) : n + m.unit; }

    private static List<Def> gen(boolean weekly) {
        List<Def> l = new ArrayList<>();
        int k = 0;
        for (Metric m : METRICS)
            for (int t = 0; t < 5; t++)
                for (int f = 0; f < 4; f++) {
                    long target = weekly ? m.weekly[t] : m.daily[t];
                    String flavor = weekly ? WEEKLY_FLAVOR[f] : DAILY_FLAVOR[f];
                    String title = "【" + TIERS[t] + "】" + flavor + (m.money ? m.noun + " " + amountText(m, target) : amountText(m, target) + " " + m.noun);
                    String desc = (weekly ? "今週の" : "きょうの") + "目標: " + m.noun + (m.money ? "(" + amountText(m, target) + ")" : "(" + amountText(m, target) + ")") + "。";
                    String id = (weekly ? "w-" : "d-") + String.format("%04d", ++k);
                    l.add(new Def(id, m.id, weekly, t, f, target, title, desc));
                }
        return Collections.unmodifiableList(l);
    }

    static {
        DAILY = gen(false); WEEKLY = gen(true);
        for (Def d : DAILY) BY_ID.put(d.id, d);
        for (Def d : WEEKLY) BY_ID.put(d.id, d);
    }

    public static Def def(String id) { return BY_ID.get(id); }
    public static Metric metric(String id) { return BY_METRIC.get(id); }

    // ------------------------------------------------------------------ 保存・状態

    private final GameData data;
    /** 報酬を払う口座。サーバー起動時に本物の口座を渡す(無ければ、保存先から自分で作る)。 */
    public volatile Economy eco;
    private final Map<String, Map<String, Object>> cache = new HashMap<>();

    public Quests(GameData data) { this.data = data; }

    public static boolean enabled() { return TradeSettings.i("quest.enabled") != 0; }

    private Economy eco() { Economy e = eco; if (e == null) { e = new Economy(data.store); eco = e; } return e; }

    private static ZoneId zone() { return ZoneId.systemDefault(); }
    /** 日替わりの「日」。営業時間を使っているときは、開店から次の開店まで(0時をまたいでも切り替わらない)。 */
    public static String dayKey(long now) { return Ops.active() ? Ops.dayKey(now) : LocalDate.ofInstant(Instant.ofEpochMilli(now), zone()).toString(); }
    public static String weekKey(long now) {
        LocalDate d = Ops.active() ? Ops.dayDate(now) : LocalDate.ofInstant(Instant.ofEpochMilli(now), zone());
        return d.get(IsoFields.WEEK_BASED_YEAR) + "-W" + String.format("%02d", d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    }
    /** 次の日替わり(0時)・週替わり(月曜0時)までの時間。 */
    public static long dayResetIn(long now) { if (Ops.active()) return Math.max(0, Ops.nextDayStart(now) - now); ZonedDateTime z = Instant.ofEpochMilli(now).atZone(zone()); return Math.max(0, z.toLocalDate().plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli() - now); }
    public static long weekResetIn(long now) {
        if (Ops.active()) { LocalDate d = Ops.dayDate(now); long mon = Ops.dayIndex(now) + (8 - d.getDayOfWeek().getValue()); return Math.max(0, Ops.dayStart(mon) - now); }
        ZonedDateTime z = Instant.ofEpochMilli(now).atZone(zone());
        LocalDate mon = z.toLocalDate().plusDays(8 - z.getDayOfWeek().getValue());
        return Math.max(0, mon.atStartOfDay(zone()).toInstant().toEpochMilli() - now);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> doc(String uuid) {
        Map<String, Object> d = cache.get(uuid);
        if (d != null) return d;
        d = data.store.getMap(NS, uuid);
        if (d == null) d = new LinkedHashMap<>();
        if (cache.size() > 2000) cache.clear();
        cache.put(uuid, d);
        return d;
    }

    private void save(String uuid, Map<String, Object> d) { data.store.putMap(NS, uuid, d); }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> qlist(Map<String, Object> d, String k) {
        Object o = d.get(k);
        if (o instanceof List) return (List<Map<String, Object>>) o;
        List<Map<String, Object>> l = new ArrayList<>();
        d.put(k, l);
        return l;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> st(Map<String, Object> d) {
        Object o = d.get("st");
        if (o instanceof Map) return (Map<String, Object>) o;
        Map<String, Object> m = new LinkedHashMap<>();
        d.put("st", m);
        return m;
    }

    // ------------------------------------------------------------------ 選ぶ(自動)

    private static final int[][] TIER_WINDOW = {{0, 1}, {1, 2}, {2, 4}, {0, 2}, {1, 3}, {2, 4}};

    private boolean canDo(String uuid, Metric m, boolean viewer, Map<String, Boolean> has) {
        if (viewer ? !m.viewer : !m.player) return false;
        if (m.need.isEmpty()) return true;
        if (has.isEmpty()) {   // 馬を持っているか(1日1回だけ調べる)
            boolean any = false, mare = false;
            for (Horse h : data.horsesOf(uuid)) { if (h.deceased) continue; any = true; if (h.sex == Enums.Sex.FILLY) mare = true; }
            has.put("horse", any); has.put("mare", mare);
        }
        return has.getOrDefault(m.need, false);
    }

    private static long scaled(Metric m, long target, boolean viewer) {
        if (!m.money || !viewer) return target;
        return Math.max(M, Math.round(target * TradeSettings.get("quest.viewerPct") / 100.0 / M) * M);
    }

    private static long rewardOf(Def d, boolean viewer) {
        double base = TradeSettings.get(d.weekly ? "quest.weeklyBase" : "quest.dailyBase");
        double r = base * TIER_MULT[d.tier] * FLAVOR_MULT[d.flavor];
        if (viewer) r *= TradeSettings.get("quest.viewerPct") / 100.0;
        return Math.max(0, Math.round(r / M) * M);
    }

    private List<Map<String, Object>> pick(String uuid, boolean weekly, String key, int count, boolean viewer) {
        List<Def> pool = new ArrayList<>();
        Map<String, Boolean> has = new HashMap<>();
        for (Def d : weekly ? WEEKLY : DAILY) if (canDo(uuid, BY_METRIC.get(d.metric), viewer, has)) pool.add(d);
        Random rng = new Random(Objects.hash(uuid, key, weekly) * 0x9E3779B97F4A7C15L + (weekly ? 7 : 3));
        List<Map<String, Object>> out = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (int i = 0; i < count; i++) {
            int[] w = TIER_WINDOW[i % TIER_WINDOW.length];
            List<Def> c = new ArrayList<>();
            for (Def d : pool) if (d.tier >= w[0] && d.tier <= w[1] && !used.contains(d.metric)) c.add(d);
            if (c.isEmpty()) for (Def d : pool) if (!used.contains(d.metric)) c.add(d);
            if (c.isEmpty()) break;
            Def d = c.get(rng.nextInt(c.size()));
            used.add(d.metric);
            Metric m = BY_METRIC.get(d.metric);
            out.add(Json.map("i", d.id, "t", scaled(m, d.target, viewer), "r", rewardOf(d, viewer), "p", 0L, "done", false));
        }
        return out;
    }

    /** 日付が変わっていたら、新しい日替わり・週替わりを選ぶ。 */
    private boolean roll(String uuid, Map<String, Object> d, long now) {
        boolean ch = false;
        boolean viewer = Viewers.isViewer(uuid);
        String dk = dayKey(now), wk = weekKey(now);
        if (!dk.equals(Json.str(d, "dk", ""))) {
            d.put("dk", dk);
            d.put("d", pick(uuid, false, dk, TradeSettings.i("quest.dailyCount"), viewer));
            ch = true;
        }
        if (!wk.equals(Json.str(d, "wk", ""))) {
            d.put("wk", wk);
            d.put("w", pick(uuid, true, wk, TradeSettings.i("quest.weeklyCount"), viewer));
            ch = true;
        }
        return ch;
    }

    // ------------------------------------------------------------------ 数える

    private static final class Gain { final String text; final long amount; Gain(String t, long a) { text = t; amount = a; } }

    /** 行動ログ(Kpi)から。type は Kpi の種類。 */
    public void onKpi(String type, String uuid, long amount, String detail, long now) {
        if (!enabled() || !Badges.ok(uuid) || type == null) return;
        switch (type) {
            case "bet": add(uuid, "bet", 1, now); add(uuid, "bet_amount", amount, now); break;
            case "payout":
                if (detail != null && (detail.startsWith("的中払戻") || detail.startsWith("ジャックポット"))) { add(uuid, "win", 1, now); add(uuid, "payout_sum", amount, now); }
                break;
            case "train": case "feed": case "rest": case "vet": case "breed": case "foal": case "market_list": case "market_sold": case "sale_bid": case "learn_skill": case "exchange": case "tip":
                add(uuid, type, 1, now); break;
            case "race_enter": add(uuid, "race_enter", 1, now); break;
            case "upgrade": case "ranch_upgrade": add(uuid, "upgrade", 1, now); break;
            case "sale_sold": add(uuid, "market_sold", 1, now); break;
            default: break;
        }
    }

    /** 1つの行動を数える。達成したら報酬を払って知らせる。 */
    public void add(String uuid, String metric, long amount, long now) {
        if (!enabled() || amount <= 0 || !Badges.ok(uuid)) return;
        List<Gain> gains = new ArrayList<>();
        boolean allDaily = false, allWeekly = false; int streak = 0, completed = 0;
        synchronized (this) {
            Map<String, Object> d = doc(uuid);
            boolean ch = roll(uuid, d, now);
            for (int pass = 0; pass < 2; pass++) {
                boolean weekly = pass == 1;
                List<Map<String, Object>> ql = qlist(d, weekly ? "w" : "d");
                boolean touched = false;
                for (Map<String, Object> q : ql) {
                    if (Json.b(q, "done", false)) continue;
                    Def def = BY_ID.get(Json.str(q, "i", ""));
                    if (def == null || !def.metric.equals(metric)) continue;
                    long p = Json.l(q, "p", 0) + amount, t = Json.l(q, "t", 1);
                    q.put("p", Math.min(p, t));
                    touched = true; ch = true;
                    if (p >= t) {
                        q.put("done", true);
                        long r = Json.l(q, "r", 0);
                        gains.add(new Gain("【クエスト達成】" + def.title + " +" + Money.fmt(r), r));
                        completed++;
                    }
                }
                if (touched && !ql.isEmpty() && ql.stream().allMatch(q -> Json.b(q, "done", false)) && completed > 0) {
                    Map<String, Object> s = st(d);
                    String key = weekly ? "wkAll" : "dkAll";
                    String cur = weekly ? Json.str(d, "wk", "") : Json.str(d, "dk", "");
                    if (!cur.equals(Json.str(s, key, ""))) {
                        s.put(key, cur);
                        boolean viewer = Viewers.isViewer(uuid);
                        double mult = viewer ? TradeSettings.get("quest.viewerPct") / 100.0 : 1.0;
                        long bonus = Math.round(TradeSettings.get(weekly ? "quest.weeklyAllBonus" : "quest.dailyAllBonus") * mult);
                        if (weekly) { allWeekly = true; s.put("allWeeks", Json.i(s, "allWeeks", 0) + 1); }
                        else {
                            allDaily = true;
                            String y = LocalDate.parse(cur).minusDays(1).toString();
                            int sk = y.equals(Json.str(s, "lastAll", "")) ? Json.i(s, "streak", 0) + 1 : 1;
                            s.put("streak", sk); s.put("lastAll", cur); s.put("allDays", Json.i(s, "allDays", 0) + 1);
                            streak = sk;
                            bonus += Math.round(TradeSettings.get("quest.streakBonus") * mult * Math.min(7, sk - 1));
                        }
                        if (bonus > 0) gains.add(new Gain("【クエスト全達成】" + (weekly ? "今週" : "きょう") + "の" + (weekly ? "週替わり" : "日替わり") + "を全部達成! ボーナス +" + Money.fmt(bonus), bonus));
                    }
                }
            }
            if (completed > 0) { Map<String, Object> s = st(d); s.put("done", Json.i(s, "done", 0) + completed); }
            if (ch) save(uuid, d);
        }
        if (gains.isEmpty()) return;
        long sum = 0;
        for (Gain g : gains) { sum += g.amount; Notices.add(data.store, uuid, "info", g.text, now); }
        if (sum > 0) eco().deposit(uuid, sum);
        data.kpi.log("quest", uuid, "", null, sum, completed + "件達成", "sys", now);
        try { for (int i = 0; i < Math.max(1, completed); i++) data.badges.onQuest(uuid, i == 0 && allDaily, i == 0 && allWeekly, streak, now); } catch (RuntimeException ex) { /* バッジの失敗で報酬を止めない */ }
    }

    // ------------------------------------------------------------------ 表示

    private Map<String, Object> view(Map<String, Object> q, boolean weekly) {
        Def def = BY_ID.get(Json.str(q, "i", ""));
        if (def == null) return null;
        Metric m = BY_METRIC.get(def.metric);
        long t = Json.l(q, "t", 1), p = Math.min(Json.l(q, "p", 0), t), r = Json.l(q, "r", 0);
        return Json.map("id", def.id, "title", def.title, "desc", def.desc, "metric", def.metric, "tier", def.tier, "tierLabel", TIERS[def.tier], "weekly", weekly,
                "progress", p, "target", t, "done", Json.b(q, "done", false), "reward", r, "rewardText", Money.fmt(r),
                "progressText", m.money ? Money.fmt(p) + " / " + Money.fmt(t) : p + " / " + t + m.unit);
    }

    /** その人の、いまのクエスト(必要なら今日・今週の分を選ぶ)。 */
    public synchronized Map<String, Object> mine(String uuid, long now) {
        boolean viewer = Viewers.isViewer(uuid);
        if (!enabled() || !Badges.ok(uuid)) return Json.map("ok", true, "enabled", false, "daily", new ArrayList<>(), "weekly", new ArrayList<>());
        Map<String, Object> d = doc(uuid);
        if (roll(uuid, d, now)) save(uuid, d);
        List<Object> dl = new ArrayList<>(), wl = new ArrayList<>();
        int dd = 0, wd = 0;
        for (Map<String, Object> q : qlist(d, "d")) { Map<String, Object> v = view(q, false); if (v != null) { dl.add(v); if (Json.b(v, "done", false)) dd++; } }
        for (Map<String, Object> q : qlist(d, "w")) { Map<String, Object> v = view(q, true); if (v != null) { wl.add(v); if (Json.b(v, "done", false)) wd++; } }
        Map<String, Object> s = st(d);
        String today = dayKey(now), yest = LocalDate.parse(today).minusDays(1).toString();
        String last = Json.str(s, "lastAll", "");
        int streak = last.equals(today) || last.equals(yest) ? Json.i(s, "streak", 0) : 0;
        double mult = viewer ? TradeSettings.get("quest.viewerPct") / 100.0 : 1.0;
        return Json.map("ok", true, "enabled", true, "daily", dl, "weekly", wl, "dailyDone", dd, "weeklyDone", wd,
                "dayResetMs", dayResetIn(now), "weekResetMs", weekResetIn(now), "streak", streak, "stats", Json.map("done", Json.i(s, "done", 0), "allDays", Json.i(s, "allDays", 0), "allWeeks", Json.i(s, "allWeeks", 0)),
                "dailyBonus", Math.round(TradeSettings.get("quest.dailyAllBonus") * mult), "weeklyBonus", Math.round(TradeSettings.get("quest.weeklyAllBonus") * mult),
                "dailyBonusText", Money.fmt(Math.round(TradeSettings.get("quest.dailyAllBonus") * mult)), "weeklyBonusText", Money.fmt(Math.round(TradeSettings.get("quest.weeklyAllBonus") * mult)),
                "poolDaily", DAILY.size(), "poolWeekly", WEEKLY.size());
    }
}
