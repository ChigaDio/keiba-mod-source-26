package com.keiba.core;

import java.time.LocalDate;
import java.util.Map;

/**
 * 営業時間(サーバーが動いている時間帯)と、それに合わせた2つの時計。
 *
 * このMODのサーバーは、たとえば毎日19時〜2時だけ動かす(それ以外は止まっている)使い方を想定しています。
 * 実時間のまま数えると、止まっている17時間のあいだにも馬が年を取り、日課が0時で切り替わり、
 * 「16時に種付け」のような時刻指定が営業時間の外になってしまいます。そこで、
 *
 *  1) 世界時計(clock): 営業時間だけ進む時計。馬の年齢・CPU馬主や生産牧場の定期処理・世界イベントの発生率が使う。
 *     止まっているあいだは進まないので、閉店〜開店のあいだに馬は年を取らない。
 *  2) 営業日(dayIndex/dayKey): 開店から次の開店までを「1日」とする。日課・クエスト・ランキング・換金の上限・KPIの「日」が使う。
 *     0時をまたいで遊んでも、途中で日課がリセットされない。
 *
 * 馬の妊娠・クールタイム・出品期限・馬券の発売時刻などは、これまでどおり実時間のままです(止まっているあいだに終わってよいもの)。
 *
 * 設定(管理Web「営業時間」): ops.enabled / ops.openHour / ops.closeHour / ops.zoneOffsetMin。
 * 起動時に {@link #init} を呼ぶまでは無効(実時間のまま)で、テストや単体の計算に影響しません。
 */
public final class Ops {
    private Ops() {}

    static final long HOUR = 3_600_000L, DAY = 86_400_000L;
    /** 世界時計を使い始めた時刻。これより前は実時間のまま数える(既存のワールドで馬が急に若返らないため)。Long.MAX_VALUE=まだ使っていない */
    public static volatile long epoch = Long.MAX_VALUE;

    // ------------------------------------------------------------------ 設定

    public static boolean active() { return epoch != Long.MAX_VALUE && TradeSettings.i("ops.enabled") == 1 && windowMs() < DAY; }

    public static long zoneMs() { return TradeSettings.l("ops.zoneOffsetMin") * 60_000L; }
    private static long openMs() { return Math.floorMod(TradeSettings.l("ops.openHour"), 24L) * HOUR; }
    /** 営業時間の長さ(ms)。開店=閉店なら24時間(=営業時間の制限なし) */
    public static long windowMs() {
        long w = Math.floorMod(Math.floorMod(TradeSettings.l("ops.closeHour"), 24L) * HOUR - openMs(), DAY);
        return w == 0 ? DAY : w;
    }

    /** 起動時に呼ぶ。初めてなら「いま」を世界時計の開始にして保存する。 */
    public static void init(Store store, long now) {
        Map<String, Object> m = store.getMap(Store.NS_META, "ops");
        long e = m == null ? 0 : Json.l(m, "epoch", 0);
        if (e <= 0) { e = now; store.putMap(Store.NS_META, "ops", Json.map("epoch", e)); }
        epoch = e;
        loadAllow(store);
    }

    /** 営業時間をリセットして使わない状態に戻す(テスト用)。 */
    public static void reset() { epoch = Long.MAX_VALUE; }

    // ------------------------------------------------------------------ 営業中か

    /** その時刻にサーバーが開いている時間帯か。営業時間を使っていないときは常に true。 */
    public static boolean isOpen(long t) {
        if (!active()) return true;
        long L = t + zoneMs();
        return Math.floorMod(L - openMs(), DAY) < windowMs();
    }

    /** t 以降で最初に開く時刻(すでに開いていれば t)。 */
    public static long nextOpen(long t) {
        if (isOpen(t)) return t;
        long L = t + zoneMs(), k = Math.floorDiv(L - openMs(), DAY) + 1;
        return k * DAY + openMs() - zoneMs();
    }

    /** t が営業中なら、その営業が終わる時刻。営業中でなければ -1。 */
    public static long closeAt(long t) {
        if (!active() || !isOpen(t)) return -1;
        long L = t + zoneMs(), k = Math.floorDiv(L - openMs(), DAY);
        return k * DAY + openMs() + windowMs() - zoneMs();
    }

    // ------------------------------------------------------------------ 世界時計(営業時間だけ進む)

    /** 開店から数えた営業時間の積み上げ(ms)。 */
    private static long cum(long L) {
        long O = openMs(), W = windowMs(), k = Math.floorDiv(L - O, DAY);
        return k * W + Math.max(0, Math.min(W, L - k * DAY - O));
    }

    /**
     * 世界時計。営業時間だけ進む(止まっている間は進まない)。使い始め(epoch)より前は実時間そのまま。
     * 年齢・定期処理の「何時間たったか」は、この時計の差で数える。
     */
    public static long clock(long t) {
        if (!active() || t <= epoch) return t;
        long z = zoneMs();
        return epoch + cum(t + z) - cum(epoch + z);
    }

    /** 世界時計で x に当たる実時刻(clock の逆)。止まっている間は、その直前(開店のとき)の時刻になる。 */
    public static long unclock(long x) {
        if (!active() || x <= epoch) return x;
        long z = zoneMs(), W = windowMs(), O = openMs();
        long u = x - epoch + cum(epoch + z);
        long k = Math.floorDiv(u, W), r = u - k * W;
        return k * DAY + O + r - z;
    }

    /** a から b までに、世界時計で何ms たったか(営業時間ぶん)。 */
    public static long elapsed(long a, long b) { return clock(b) - clock(a); }

    /** t から、営業時間で dur たったあとの実時刻(止まっている間はたたない)。使っていなければ t + dur。 */
    public static long after(long t, long dur) { return unclock(clock(t) + dur); }

    /** now から、世界時計で ageMs さかのぼった実時刻(生まれた日を決めるとき)。 */
    public static long rewind(long now, long ageMs) { return unclock(clock(now) - ageMs); }

    /**
     * 世界時計の「ローカルな時刻」(CPU馬主・生産牧場の日課の時刻の数え方)。使っていなければ従来どおり now+時差。
     * 使っているときは、営業時間だけを積み上げた時計を24時間ごとに区切る(24営業時間で「1日」)。使い始めの時点では従来の時刻とつながっている。
     */
    public static long worldLocal(long now, long legacyZoneMs) { return clock(now) + legacyZoneMs; }

    // ------------------------------------------------------------------ 営業日

    /** 営業日の番号。開店から次の開店までが同じ日(使っていなければ、時差つきの0時区切りの日)。 */
    public static long dayIndex(long t) {
        long L = t + zoneMs();
        return active() ? Math.floorDiv(L - openMs(), DAY) : Math.floorDiv(L, DAY);
    }

    /** 営業日の日付(開店した日)。 */
    public static LocalDate dayDate(long t) { return LocalDate.ofEpochDay(dayIndex(t)); }

    /** 営業日のキー(yyyy-MM-dd)。 */
    public static String dayKey(long t) { return dayDate(t).toString(); }

    /** 営業日 idx が始まる時刻(開店の時刻)。使っていなければ、時差つきの0時。 */
    public static long dayStart(long idx) { return idx * DAY + (active() ? openMs() : 0) - zoneMs(); }

    /** 次の営業日が始まる時刻(日課のリセット)。 */
    public static long nextDayStart(long t) { return dayStart(dayIndex(t) + 1); }

    // ------------------------------------------------------------------ 「〇〇分ごと」の予定(指定時刻ではなく、間隔で数える)

    /** 「〇〇分ごと」の数え始め。営業時間を使っているときは、使い始めた日の開店。使っていなければ、時差つきの0時。 */
    private static long origin(long zone) { return active() ? dayStart(dayIndex(epoch)) : -zone; }

    /**
     * 営業時間(世界時計)で数えた「intervalMs ごと」の周期の番号。止まっているあいだは進まない。
     * 営業時間を使っていなければ、時差つきの実時間で数える(0時を起点に intervalMs ごと)。
     */
    public static long everyIndex(long now, long intervalMs, long offsetMs, long zone) {
        long I = Math.max(60_000L, intervalMs);
        return Math.floorDiv(clock(now) - origin(zone) - offsetMs, I);
    }

    /** now 以降で最初の「数え始めから offset のあと、営業時間で intervalMs ごと」の実時刻(ちょうど now でもよい)。 */
    public static long nextEvery(long now, long intervalMs, long offsetMs, long zone) {
        long I = Math.max(60_000L, intervalMs);
        long o = origin(zone);
        long x = clock(now) - o - offsetMs;
        long k = -Math.floorDiv(-x, I);                    // 切り上げ
        return Math.max(now, unclock(o + offsetMs + k * I));
    }

    /** その日の何分目か(0〜1439)が、営業時間の中か。使っていなければ常に true。 */
    public static boolean minuteInWindow(int minuteOfDay) {
        if (!active()) return true;
        return Math.floorMod(minuteOfDay * 60_000L - openMs(), DAY) < windowMs();
    }

    /** 新しいレースを始めない時間(ラストコール)の長さ(ms)。止めない設定のとき・営業時間を使っていないときは0。長すぎても営業時間の半分まで。 */
    private static long noStartMs() {
        if (!active() || TradeSettings.i("ops.freeze") != 1) return 0;
        return Math.min(Math.max(0, TradeSettings.l("ops.lastCallMin")) * 60_000L, windowMs() / 2);
    }

    /**
     * レースを t に始めてよいか(予約の時刻のチェック用)。営業時間の中で、閉店のラストコールより前で、
     * 受付などの準備(preMs)も同じ営業の中におさまる時刻だけ true。営業時間を使っていなければ常に true。
     */
    public static boolean startOk(long t, long preMs) {
        if (!active()) return true;
        long c = closeAt(t);
        if (c < 0 || c - t < noStartMs()) return false;
        return preMs <= 0 || closeAt(t - preMs) == c;
    }

    /** その日の何分目か(営業時間の基準の時差で数える)に始めてよいか。毎週の開催枠・セール用。 */
    public static boolean minuteStartOk(int minuteOfDay) {
        if (!active()) return true;
        long rel = Math.floorMod(minuteOfDay * 60_000L - openMs(), DAY);
        return rel < windowMs() && rel + noStartMs() <= windowMs();
    }

    /** 「営業時間の中のどこなら始められるか」を人に伝える言葉。 */
    public static String startRuleText() {
        long m = noStartMs() / 60_000L;
        return "営業時間(" + windowText() + ")の中" + (m > 0 ? "で、閉店の" + m + "分前まで" : "") + "の時刻";
    }

    /**
     * 営業時間の外にある時刻を、営業時間の中へ寄せる(セールや開催枠の時刻の見直し用)。中にあるものはそのまま。
     * n は「寄せるものの何番目か」で、かさならないように 75分ずつずらす。
     */
    public static int fitMinute(int minuteOfDay, int n) {
        if (minuteStartOk(minuteOfDay)) return minuteOfDay;
        long openMin = openMs() / 60_000L, winMin = windowMs() / 60_000L;
        long off = Math.min(Math.max(0, winMin - Math.max(30, noStartMs() / 60_000L)), 45 + 75L * n);
        return (int) Math.floorMod(openMin + off, 1440L);
    }

    /** その時刻の「時」(0〜23)。時差つき。 */
    public static int hourLocal(long t) { return (int) Math.floorMod(Math.floorDiv(t + zoneMs(), HOUR), 24L); }

    // ------------------------------------------------------------------ 営業時間の外は止める

    /** 営業時間の外で、サーバーの処理(レース・CPU・定期処理)を止める状態か。 */
    public static boolean frozen(long now) { return active() && TradeSettings.i("ops.freeze") == 1 && !isOpen(now); }

    /** 閉店の近く(ラストコール)か。新しいレースを始めず、いまのレースが終わるのを待つ。 */
    public static boolean lastCall(long now) {
        if (!active() || TradeSettings.i("ops.freeze") != 1) return false;
        long c = closeAt(now), m = TradeSettings.l("ops.lastCallMin") * 60_000L;
        return c > 0 && m > 0 && c - now <= m;
    }

    /** 営業時間の外で、管理人以外を入れないか。 */
    public static boolean kicking(long now) { return active() && TradeSettings.i("ops.kick") == 1 && !isOpen(now); }

    /** 直前の閉店の時刻(営業中なら、ひとつ前の営業が終わった時刻。使っていなければ 0)。 */
    public static long lastClose(long now) {
        if (!active()) return 0;
        long L = now + zoneMs(), k = Math.floorDiv(L - openMs(), DAY);
        long close = k * DAY + openMs() + windowMs() - zoneMs();
        return close <= now ? close : close - DAY;
    }

    private static String hhmm(long hour) { return String.format("%d:00", hour); }

    /** 「19:00〜2:00」のような営業時間の表示。 */
    public static String windowText() { return hhmm(TradeSettings.l("ops.openHour")) + "〜" + hhmm(TradeSettings.l("ops.closeHour")); }

    /** 営業時間外に出す案内(キックの理由・Webの案内)。 */
    public static String closedMessage(long now) {
        long n = nextOpen(now);
        java.time.ZonedDateTime z = java.time.Instant.ofEpochMilli(n).atZone(java.time.ZoneOffset.ofTotalSeconds((int) (zoneMs() / 1000)));
        return "いまは営業時間外です(営業 " + windowText() + ")。次は " + z.getMonthValue() + "/" + z.getDayOfMonth() + " " + z.getHour() + ":00 からです";
    }

    // ------------------------------------------------------------------ 営業時間外も入れる人(管理人の名前の一覧。OPは常に入れる)

    private static volatile java.util.Set<String> allow = java.util.Set.of();

    public static boolean isAllowed(String name) { return name != null && allow.contains(name.trim().toLowerCase()); }
    public static java.util.List<String> allowList() { return new java.util.ArrayList<>(new java.util.TreeSet<>(allow)); }

    public static void loadAllow(Store store) {
        Map<String, Object> m = store.getMap(Store.NS_META, "ops_allow");
        java.util.Set<String> set = new java.util.HashSet<>();
        if (m != null) for (Object o : Json.list(m, "names")) if (o != null && !String.valueOf(o).isBlank()) set.add(String.valueOf(o).trim().toLowerCase());
        allow = set;
    }

    public static void saveAllow(Store store, java.util.List<String> names) {
        java.util.Set<String> set = new java.util.TreeSet<>();
        for (String n : names) if (n != null && !n.isBlank() && set.size() < 200) set.add(n.trim().toLowerCase());
        allow = set;
        store.putMap(Store.NS_META, "ops_allow", Json.map("names", new java.util.ArrayList<Object>(set)));
    }

    // ------------------------------------------------------------------ 表示

    /** 管理画面向けの状態。 */
    public static Map<String, Object> status(long now) {
        boolean act = active();
        return Json.map("active", act, "open", isOpen(now), "openHour", TradeSettings.l("ops.openHour"), "closeHour", TradeSettings.l("ops.closeHour"),
                "windowMin", windowMs() / 60_000L, "epoch", epoch == Long.MAX_VALUE ? 0L : epoch,
                "closeAt", closeAt(now), "nextOpen", act ? nextOpen(now) : now, "dayKey", dayKey(now), "frozen", frozen(now), "lastCall", lastCall(now),
                "text", windowText(), "zoneOffsetMin", TradeSettings.l("ops.zoneOffsetMin"));
    }
}
