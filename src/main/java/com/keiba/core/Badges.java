package com.keiba.core;

import java.time.*;
import java.util.*;

/**
 * 視聴者の称号・バッジ(116種)と、共有できるプロフィールカード。
 * 視聴者ごとに「数え上げ(counters)」と「獲得時刻(got)」を NS "viewer-badges" に保存する。
 * お金のしきい値は viewer.startG(初期残金)の倍数なので、ゲームの金額の規模を変えてもそのまま使える。
 * プロフィールは本人が公開を選ぶまで非公開(既定)。自己紹介は40字まで・制御文字は取り除く。
 */
public final class Badges {
    public static final String NS = "viewer-badges";
    public static final int BIO_MAX = 40, PIN_MAX = 3;
    private static final ZoneId JST = ZoneId.of("Asia/Tokyo");

    public static final class Def {
        public final String id, group, name, desc, icon, key;
        public final long need;
        public final boolean money;
        public final int tier;
        Def(String id, String group, String name, String desc, String icon, String key, long need, boolean money, int tier) {
            this.id = id; this.group = group; this.name = name; this.desc = desc; this.icon = icon; this.key = key; this.need = need; this.money = money; this.tier = tier;
        }
    }

    public static final List<Def> DEFS;
    private static final Map<String, Def> BY_ID = new LinkedHashMap<>();
    /** 並びの見出し(画面のグループ順) */
    public static final List<String> GROUPS = List.of("馬券", "的中", "連続", "配当", "収支", "券種", "観戦", "ログイン", "応援・実況", "株・一口馬主", "資産", "コレクション");

    static {
        List<Def> l = new ArrayList<>();
        // ---- 馬券・的中
        seq(l, "馬券", "bets", "🎫", false, new long[]{1, 10, 50, 100, 500, 1000, 5000},
                new String[]{"はじめの一枚", "馬券デビュー", "週末の常連", "百枚の旅人", "馬券の職人", "千枚の鉄人", "馬券王"}, "馬券を%s枚買う");
        seq(l, "的中", "hits", "🎯", false, new long[]{1, 5, 25, 100, 300, 1000},
                new String[]{"初的中", "的中五回", "当たり屋", "百発百中", "的中の名手", "千の的中"}, "馬券を%s回的中させる");
        seq(l, "連続", "hsBest", "🔥", false, new long[]{2, 3, 5, 7, 10},
                new String[]{"二連続的中", "三連続的中", "波に乗る", "神がかり", "奇跡の十連続"}, "%sレース連続で的中する");
        seq(l, "連続", "lsBest", "🌧️", false, new long[]{5, 10, 30, 50, 100},
                new String[]{"五連敗(まだ序の口)", "十連敗", "三十連敗の旅", "五十連敗の求道者", "100連敗(!)"}, "%sレース連続で外す(買ったレースだけ数えます)");
        seq(l, "配当", "manba", "💎", false, new long[]{1, 3, 10, 30},
                new String[]{"万馬券!", "万馬券の常連", "万馬券ハンター", "万馬券の主"}, "100倍以上の配当(万馬券)を%s回当てる");
        seq(l, "配当", "ratioMax", "⚡", false, new long[]{50, 300, 1000},
                new String[]{"50倍の衝撃", "300倍の衝撃", "千倍の奇跡"}, "1枚で%s倍以上の配当を受け取る");
        seq(l, "配当", "payMax", "💰", true, new long[]{10, 100, 1000, 10000},
                new String[]{"はじめての大当たり", "ひと山当てた", "一攫千金", "伝説の払戻"}, "1回の払戻が初期残金の%s倍以上");
        seq(l, "収支", "net", "📈", true, new long[]{10, 100, 1000},
                new String[]{"黒字の旅人", "大黒字", "億り人"}, "通算の収支が初期残金の%s倍以上のプラス");
        seq(l, "収支", "netLoss", "📉", true, new long[]{10, 100},
                new String[]{"授業料", "名誉ある大赤字"}, "通算の収支が初期残金の%s倍以上のマイナス(これも勲章)");
        seq(l, "券種", "types", "🧩", false, new long[]{3, 5, 7},
                new String[]{"三種の券", "五種の券", "全券種デビュー"}, "%s種類の券種を買う");
        for (Enums.BetType t : Enums.BetType.values())
            l.add(new Def("th_" + t.name(), "券種", t.label + "的中", t.label + "を初めて的中させる", "🎟️", "th" + t.name(), 1, false, 2));
        seq(l, "的中", "g1Bets", "🏆", false, new long[]{10, 50},
                new String[]{"G1ファン", "G1の常連"}, "G1の馬券を%s枚買う");
        seq(l, "的中", "g1Hits", "👑", false, new long[]{1, 10, 30},
                new String[]{"G1初的中", "G1の目利き", "G1の名手"}, "G1の馬券を%s回的中させる");
        seq(l, "配当", "smallHits", "🐢", false, new long[]{10, 50},
                new String[]{"堅実派", "コツコツ積立"}, "2倍未満の配当を%s回受け取る");
        seq(l, "配当", "bigHits", "🦊", false, new long[]{5, 25},
                new String[]{"穴党", "大穴の使者"}, "10倍以上の配当を%s回受け取る");
        // ---- 観戦
        seq(l, "観戦", "watch", "📺", false, new long[]{1, 10, 50, 100, 500, 1000},
                new String[]{"観戦デビュー", "観客席の常連", "スタンドの住人", "百レース観戦", "観戦の鬼", "千レース観戦"}, "レース中継を%sレース見る");
        seq(l, "観戦", "wsBest", "🎬", false, new long[]{5, 10, 30, 100},
                new String[]{"続けて観戦", "通しで観戦", "皆勤観戦", "全レース観戦"}, "間を空けずに%sレース続けてライブ観戦する");
        // ---- ログイン
        seq(l, "ログイン", "loginDays", "📅", false, new long[]{3, 7, 30, 100, 365},
                new String[]{"顔なじみ", "一週間の常連", "一か月の住人", "百日の住人", "一年の古参"}, "合計%s日ログインする");
        seq(l, "ログイン", "loginBest", "🗓️", false, new long[]{3, 7, 14, 30, 100},
                new String[]{"三日連続", "七日連続", "二週連続", "皆勤の一か月", "百日皆勤"}, "%s日連続でログインする");
        // ---- 応援・実況
        seq(l, "応援・実況", "cheers", "📣", false, new long[]{1, 10, 50, 200, 1000},
                new String[]{"はじめての声援", "声援十回", "応援団", "応援団長", "伝説の応援団"}, "馬を%s回応援する");
        seq(l, "応援・実況", "cheerHorses", "🐴", false, new long[]{5, 20},
                new String[]{"推し馬いっぱい", "全国の馬を応援"}, "%s頭の別々の馬を応援する");
        seq(l, "応援・実況", "casts", "🎙️", false, new long[]{1, 10, 50},
                new String[]{"初実況", "実況席の常連", "名実況"}, "実況を%s回書き込む");
        seq(l, "応援・実況", "votes", "🏷️", false, new long[]{1, 5},
                new String[]{"名付けの手伝い", "名付けの名人"}, "一口馬の名前の提案・投票を%s回する");
        seq(l, "ログイン", "night", "🌙", false, new long[]{1, 10},
                new String[]{"夜更かし競馬", "夜型ファン"}, "深夜0〜5時にログインした日が%s日");
        seq(l, "ログイン", "early", "🌅", false, new long[]{1, 10},
                new String[]{"早起き競馬", "朝活ファン"}, "朝5〜8時にログインした日が%s日");
        // ---- 株・一口馬主
        seq(l, "株・一口馬主", "stockTrades", "🧾", false, new long[]{1, 10, 50, 200},
                new String[]{"株デビュー", "株の常連", "兜町の住人", "売買の達人"}, "株を%s回売買する");
        seq(l, "株・一口馬主", "stockDistinct", "🗂️", false, new long[]{3, 6},
                new String[]{"分散投資", "ポートフォリオ"}, "%s銘柄を売買する");
        seq(l, "株・一口馬主", "clubShares", "🤝", false, new long[]{1, 5, 20},
                new String[]{"一口馬主デビュー", "五口の仲間", "二十口の大口"}, "一口馬主の口を合計%s口買う");
        seq(l, "株・一口馬主", "clubEarn", "🌾", true, new long[]{1, 10, 100},
                new String[]{"はじめての配当", "配当生活", "不労所得の達人"}, "一口馬主の分配金が合計で初期残金の%s倍以上");
        seq(l, "資産", "balMax", "🏦", true, new long[]{10, 100, 1000, 10000},
                new String[]{"貯金上手", "お金持ち", "大富豪", "億万長者"}, "残金が初期残金の%s倍以上になる");
        // ---- コレクション・自己表現(最後に評価する)
        l.add(new Def("bio", "コレクション", "自己紹介を書いた", "プロフィールに自己紹介を書く", "✍️", "bio", 1, false, 1));
        l.add(new Def("shared", "コレクション", "プロフィールをシェア", "プロフィールカードを共有する(リンクをコピーか画像を保存)", "🔗", "shared", 1, false, 1));
        seq(l, "コレクション", "collect", "🎖️", false, new long[]{10, 25, 50, 80},
                new String[]{"コレクター", "収集家", "バッジ博士", "バッジ王"}, "ほかのバッジを%s個集める");
        DEFS = Collections.unmodifiableList(l);
        for (Def d : DEFS) if (BY_ID.put(d.id, d) != null) throw new IllegalStateException("バッジIDが重複: " + d.id);
    }

    private static void seq(List<Def> l, String group, String key, String icon, boolean money, long[] need, String[] names, String descFmt) {
        for (int i = 0; i < need.length; i++) {
            int tier = need.length == 1 ? 1 : 1 + Math.round(i * 4f / (need.length - 1));
            l.add(new Def(key + "_" + need[i], group, names[i], String.format(descFmt, Money.num(need[i])), icon, key, need[i], money, tier));
        }
    }

    public static Def def(String id) { return BY_ID.get(id); }

    private final GameData data;
    public Badges(GameData data) { this.data = data; }

    // ------------------------------------------------------------------ 保存

    @SuppressWarnings("unchecked")
    private Map<String, Object> load(String uuid) {
        Map<String, Object> m = data.store.getMap(NS, uuid);
        if (m == null) m = new LinkedHashMap<>();
        if (!(m.get("c") instanceof Map)) m.put("c", new LinkedHashMap<String, Object>());
        if (!(m.get("got") instanceof Map)) m.put("got", new LinkedHashMap<String, Object>());
        return m;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> sub(Map<String, Object> m, String k) { return (Map<String, Object>) m.get(k); }
    private static long cv(Map<String, Object> c, String k) { Object o = c.get(k); return o instanceof Number n ? n.longValue() : 0; }
    private static void add(Map<String, Object> c, String k, long v) { c.put(k, cv(c, k) + v); }
    private static void max(Map<String, Object> c, String k, long v) { if (v > cv(c, k)) c.put(k, v); }

    private long unit() { return Math.max(1, TradeSettings.l("viewer.startG")); }

    /** そのバッジの現在値(しきい値と比べる数)。 */
    private long value(Def d, Map<String, Object> c, Map<String, Object> got) {
        switch (d.key) {
            case "types": return Long.bitCount(cv(c, "mask"));
            case "netLoss": return Math.max(0, -cv(c, "net"));
            case "net": return Math.max(0, cv(c, "net"));
            case "collect": { long n = 0; for (String id : got.keySet()) if (!id.startsWith("collect_")) n++; return n; }
            default: return cv(c, d.key);
        }
    }
    private long needOf(Def d) { return d.money ? d.need * unit() : d.need; }

    /** カウンタを見て、新しく取れたバッジを記録・通知する。nowMs=獲得時刻。 */
    private List<Def> award(String uuid, Map<String, Object> m, long nowMs) {
        Map<String, Object> c = sub(m, "c"), got = sub(m, "got");
        List<Def> fresh = new ArrayList<>();
        for (int pass = 0; pass < 2; pass++)   // 2周目はコレクション(ほかのバッジの数)用
            for (Def d : DEFS) {
                if (got.containsKey(d.id)) continue;
                if ((pass == 0) == d.key.equals("collect")) continue;
                if (value(d, c, got) >= needOf(d)) { got.put(d.id, nowMs); fresh.add(d); }
            }
        for (Def d : fresh) Notices.add(data.store, uuid, "info", "🏅 バッジ「" + d.name + "」を獲得しました(" + d.desc + ")", nowMs);
        return fresh;
    }

    private interface Edit { void apply(Map<String, Object> c, Map<String, Object> m); }

    private synchronized List<Def> edit(String uuid, long nowMs, Edit e) {
        if (!Viewers.isViewer(uuid)) return List.of();
        Map<String, Object> m = load(uuid);
        e.apply(sub(m, "c"), m);
        List<Def> fresh = award(uuid, m, nowMs);
        data.store.putMap(NS, uuid, m);
        return fresh;
    }

    // ------------------------------------------------------------------ フック

    public void onBet(Betting.Ticket t, boolean g1, long nowMs) {
        if (t == null || !Viewers.isViewer(t.playerId)) return;
        edit(t.playerId, nowMs, (c, m) -> {
            add(c, "bets", 1);
            if (g1) add(c, "g1Bets", 1);
            c.put("mask", cv(c, "mask") | (1L << t.type.ordinal()));
        });
    }

    /** レースの確定。tickets=そのレースの馬券(全員分)。1人につき1回だけ更新する。 */
    public void onSettled(List<Betting.Ticket> tickets, boolean g1, long nowMs) {
        Map<String, List<Betting.Ticket>> by = new LinkedHashMap<>();
        for (Betting.Ticket t : tickets) if (Viewers.isViewer(t.playerId)) by.computeIfAbsent(t.playerId, k -> new ArrayList<>()).add(t);
        for (Map.Entry<String, List<Betting.Ticket>> e : by.entrySet()) {
            List<Betting.Ticket> ts = new ArrayList<>(e.getValue());
            ts.sort(Comparator.comparingLong(x -> x.createdMs));
            try { settleOne(e.getKey(), ts, g1, nowMs); } catch (RuntimeException ex) { /* 演出の失敗でゲームを止めない */ }
        }
    }

    private void settleOne(String uuid, List<Betting.Ticket> ts, boolean g1, long nowMs) {
        edit(uuid, nowMs, (c, m) -> {
            boolean any = false;
            for (Betting.Ticket t : ts) {
                if (t.amount <= 0) continue;
                add(c, "net", t.payout - t.amount);
                if (t.payout <= 0) continue;
                any = true;
                long ratio = t.payout / t.amount;
                add(c, "hits", 1);
                if (g1) add(c, "g1Hits", 1);
                if (ratio >= 100) add(c, "manba", 1);
                if (ratio >= 10) add(c, "bigHits", 1);
                if (t.payout < t.amount * 2) add(c, "smallHits", 1);
                max(c, "ratioMax", ratio);
                max(c, "payMax", t.payout);
                c.put("th" + t.type.name(), 1L);
            }
            if (any) { add(c, "hs", 1); c.put("ls", 0L); max(c, "hsBest", cv(c, "hs")); }
            else { add(c, "ls", 1); c.put("hs", 0L); max(c, "lsBest", cv(c, "ls")); }
        });
    }

    /** 中継を開いた(レースごとに1回)。live=いま走っている最中。 */
    public void onWatch(String uuid, String instId, boolean live, long nowMs) {
        if (!Viewers.isViewer(uuid) || instId == null) return;
        edit(uuid, nowMs, (c, m) -> {
            @SuppressWarnings("unchecked") List<Object> seen = m.get("seen") instanceof List ? (List<Object>) m.get("seen") : new ArrayList<>();
            if (seen.contains(instId)) return;
            seen.add(instId);
            while (seen.size() > 40) seen.remove(0);
            m.put("seen", seen);
            add(c, "watch", 1);
            if (live) {
                long gap = TradeSettings.l("viewer.watchGapMin") * 60_000L;
                long last = cv(c, "wLast");
                c.put("ws", last > 0 && nowMs - last <= gap ? cv(c, "ws") + 1 : 1L);
                c.put("wLast", nowMs);
                max(c, "wsBest", cv(c, "ws"));
            }
        });
    }

    private final Map<String, Long> dayDone = new java.util.concurrent.ConcurrentHashMap<>(), balSeen = new java.util.concurrent.ConcurrentHashMap<>(), clubSeen = new java.util.concurrent.ConcurrentHashMap<>();

    public void onLogin(String uuid, long nowMs, long balance) {
        if (!Viewers.isViewer(uuid)) return;
        long today = Instant.ofEpochMilli(nowMs).atZone(JST).toLocalDate().toEpochDay();
        Long done = dayDone.get(uuid);
        if (done != null && done == today) { onBalance(uuid, balance, nowMs); return; }
        dayDone.put(uuid, today);
        edit(uuid, nowMs, (c, m) -> {
            ZonedDateTime z = Instant.ofEpochMilli(nowMs).atZone(JST);
            long day = z.toLocalDate().toEpochDay();
            long last = cv(c, "lastDay");
            if (last == day) { max(c, "balMax", balance); return; }
            add(c, "loginDays", 1);
            c.put("loginRun", last == day - 1 ? cv(c, "loginRun") + 1 : 1L);
            max(c, "loginBest", cv(c, "loginRun"));
            c.put("lastDay", day);
            int h = z.getHour();
            if (h < 5) add(c, "night", 1); else if (h < 8) add(c, "early", 1);
            max(c, "balMax", balance);
        });
    }

    public void onBalance(String uuid, long balance, long nowMs) {
        if (!Viewers.isViewer(uuid)) return;
        Long seen = balSeen.get(uuid);
        if (seen == null) seen = cv(sub(load(uuid), "c"), "balMax");
        if (balance <= seen) { balSeen.put(uuid, seen); return; }   // 増えていないときは書かない
        balSeen.put(uuid, balance);
        edit(uuid, nowMs, (cc, m) -> max(cc, "balMax", balance));
    }

    public void onCheer(String uuid, String horseId, long nowMs) {
        edit(uuid, nowMs, (c, m) -> {
            add(c, "cheers", 1);
            @SuppressWarnings("unchecked") List<Object> hs = m.get("cheerList") instanceof List ? (List<Object>) m.get("cheerList") : new ArrayList<>();
            if (!hs.contains(horseId) && hs.size() < 20) { hs.add(horseId); m.put("cheerList", hs); }
            c.put("cheerHorses", (long) hs.size());
        });
    }

    public void onCast(String uuid, long nowMs) { edit(uuid, nowMs, (c, m) -> add(c, "casts", 1)); }
    public void onVote(String uuid, long nowMs) { edit(uuid, nowMs, (c, m) -> add(c, "votes", 1)); }
    public void onClubBuy(String uuid, int n, long nowMs) { edit(uuid, nowMs, (c, m) -> add(c, "clubShares", Math.max(1, n))); }
    public void onClubEarn(String uuid, long total, long nowMs) {
        if (!Viewers.isViewer(uuid)) return;
        Long seen = clubSeen.get(uuid);
        if (seen == null) seen = cv(sub(load(uuid), "c"), "clubEarn");
        if (total <= seen) { clubSeen.put(uuid, seen); return; }
        clubSeen.put(uuid, total);
        edit(uuid, nowMs, (c, m) -> max(c, "clubEarn", total));
    }

    public void onStock(String uuid, String stockId, long nowMs) {
        edit(uuid, nowMs, (c, m) -> {
            add(c, "stockTrades", 1);
            @SuppressWarnings("unchecked") List<Object> ids = m.get("stockList") instanceof List ? (List<Object>) m.get("stockList") : new ArrayList<>();
            if (!ids.contains(stockId) && ids.size() < 30) { ids.add(stockId); m.put("stockList", ids); }
            c.put("stockDistinct", (long) ids.size());
        });
    }

    public void onShare(String uuid, long nowMs) { edit(uuid, nowMs, (c, m) -> c.put("shared", 1L)); }

    // ------------------------------------------------------------------ プロフィール

    public static String cleanBio(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        s.codePoints().forEach(cp -> { if (!Character.isISOControl(cp) && cp != ' ' && cp != ' ') sb.appendCodePoint(cp); });
        String t = sb.toString().trim();
        int[] cps = t.codePoints().toArray();
        return cps.length <= BIO_MAX ? t : new String(cps, 0, BIO_MAX);
    }

    /** 自己紹介・公開・ピン留めを更新する。pin は獲得済みのバッジだけ(最大3)。 */
    public synchronized String setProfile(String uuid, String bio, Boolean pub, List<Object> pin, long nowMs) {
        if (!Viewers.isViewer(uuid)) return "視聴者アカウントでログインしてください";
        Map<String, Object> m = load(uuid);
        if (bio != null) m.put("bio", cleanBio(bio));
        if (pub != null) m.put("pub", pub);
        if (pin != null) {
            Map<String, Object> got = sub(m, "got");
            List<Object> keep = new ArrayList<>();
            for (Object o : pin) { String id = String.valueOf(o); if (got.containsKey(id) && !keep.contains(id) && keep.size() < PIN_MAX) keep.add(id); }
            m.put("pin", keep);
        }
        Map<String, Object> c = sub(m, "c");
        if (!Json.str(m, "bio", "").isEmpty()) c.put("bio", 1L);
        award(uuid, m, nowMs);
        data.store.putMap(NS, uuid, m);
        return null;
    }

    private Map<String, Object> defView(Def d, Map<String, Object> c, Map<String, Object> got, Map<String, Double> rarity) {
        long need = needOf(d), val = Math.min(value(d, c, got), need);
        Map<String, Object> o = Json.map("id", d.id, "name", d.name, "desc", d.desc, "icon", d.icon, "tier", d.tier, "group", d.group, "need", need, "value", val);
        Long at = got.get(d.id) instanceof Number n ? n.longValue() : null;
        if (at != null) o.put("at", at);
        o.put("rarity", rarity.getOrDefault(d.id, 0.0));
        return o;
    }

    /** 本人用: 全バッジ+進み具合+プロフィール設定。 */
    public synchronized Map<String, Object> mine(String uuid, long nowMs) {
        Map<String, Object> m = load(uuid), c = sub(m, "c"), got = sub(m, "got");
        Map<String, Double> rar = rarity(nowMs);
        List<Object> items = new ArrayList<>();
        for (Def d : DEFS) items.add(defView(d, c, got, rar));
        return Json.map("ok", true, "items", items, "groups", GROUPS, "earned", got.size(), "total", DEFS.size(), "bio", Json.str(m, "bio", ""), "pub", Json.b(m, "pub", false),
                "pin", m.getOrDefault("pin", new ArrayList<>()), "stats", stats(c));
    }

    private Map<String, Object> stats(Map<String, Object> c) {
        long bets = cv(c, "bets"), hits = cv(c, "hits");
        return Json.map("bets", bets, "hits", hits, "hitRate", bets == 0 ? 0 : Math.round(1000.0 * Math.min(hits, bets) / bets) / 10.0,
                "watch", cv(c, "watch"), "loginDays", cv(c, "loginDays"), "manba", cv(c, "manba"), "hsBest", cv(c, "hsBest"), "cheers", cv(c, "cheers"));
    }

    /** 公開プロフィール。非公開・存在しないときは null(区別しない)。お金・残高・馬券の中身は載せない。 */
    public synchronized Map<String, Object> publicProfile(String name, long nowMs) {
        if (name == null || Viewers.validateName(name) != null) return null;
        String uuid = Viewers.uuidFor(name);
        Map<String, Object> m = data.store.getMap(NS, uuid);
        if (m == null || !Json.b(m, "pub", false)) return null;
        m = load(uuid);
        Map<String, Object> c = sub(m, "c"), got = sub(m, "got");
        Map<String, Double> rar = rarity(nowMs);
        List<Object> pins = new ArrayList<>();
        for (Object o : Json.list(m, "pin")) { Def d = def(String.valueOf(o)); if (d != null && got.containsKey(d.id)) pins.add(defView(d, c, got, rar)); }
        if (pins.isEmpty()) {   // ピン留めが無ければ、獲得したうちの上位(ランク→希少度)を3つ
            List<Def> ds = new ArrayList<>();
            for (Def d : DEFS) if (got.containsKey(d.id)) ds.add(d);
            ds.sort(Comparator.comparingInt((Def d) -> -d.tier).thenComparingDouble(d -> rar.getOrDefault(d.id, 100.0)));
            for (int i = 0; i < Math.min(PIN_MAX, ds.size()); i++) pins.add(defView(ds.get(i), c, got, rar));
        }
        return Json.map("ok", true, "name", name, "bio", Json.str(m, "bio", ""), "pins", pins, "earned", got.size(), "total", DEFS.size(), "stats", stats(c));
    }

    // ------------------------------------------------------------------ 希少度(獲得者の割合)

    private Map<String, Double> rarityCache = Map.of();
    private long rarityAt = -1;

    /** 各バッジを持っている視聴者の割合(%)。60秒キャッシュ。 */
    public synchronized Map<String, Double> rarity(long nowMs) {
        if (rarityAt >= 0 && nowMs - rarityAt < 60_000L && nowMs >= rarityAt) return rarityCache;
        Map<String, Integer> cnt = new HashMap<>();
        int total = 0;
        for (String id : data.store.ids(NS)) {
            Map<String, Object> m = data.store.getMap(NS, id);
            if (m == null || !(m.get("got") instanceof Map)) continue;
            total++;
            for (String b : sub(m, "got").keySet()) cnt.merge(b, 1, Integer::sum);
        }
        Map<String, Double> out = new HashMap<>();
        for (Def d : DEFS) out.put(d.id, total == 0 ? 0.0 : Math.round(1000.0 * cnt.getOrDefault(d.id, 0) / total) / 10.0);
        rarityCache = out; rarityAt = nowMs;
        return out;
    }

    // ------------------------------------------------------------------ 共有用のカード(SVG)

    public static String esc(String s) {
        StringBuilder sb = new StringBuilder();
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: if (ch >= 0x20 || ch == '\n') sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static final String[] TIER_FILL = {"#e8efe6", "#dcebd9", "#cfe3e8", "#e9dcf2", "#f6e3b4"};
    private static final String[] TIER_LINE = {"#8aa58a", "#5f9a6b", "#4f95a8", "#9a6bb5", "#c99a2e"};

    /** 1200×630 のプロフィールカード。公開されていないときは null。 */
    @SuppressWarnings("unchecked")
    public String cardSvg(Map<String, Object> p) {
        if (p == null) return null;
        String name = esc(Json.str(p, "name", "")), bio = esc(Json.str(p, "bio", ""));
        Map<String, Object> st = (Map<String, Object>) p.get("stats");
        StringBuilder s = new StringBuilder(4096);
        s.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1200\" height=\"630\" viewBox=\"0 0 1200 630\" font-family=\"'Hiragino Sans','Yu Gothic','Noto Sans JP',sans-serif\">");
        s.append("<defs><linearGradient id=\"bg\" x1=\"0\" y1=\"0\" x2=\"1\" y2=\"1\"><stop offset=\"0\" stop-color=\"#f4f8f2\"/><stop offset=\"1\" stop-color=\"#e4eef0\"/></linearGradient></defs>");
        s.append("<rect width=\"1200\" height=\"630\" fill=\"url(#bg)\"/>");
        s.append("<rect x=\"28\" y=\"28\" width=\"1144\" height=\"574\" rx=\"28\" fill=\"#ffffff\" stroke=\"#cfdccf\" stroke-width=\"2\"/>");
        s.append("<circle cx=\"128\" cy=\"128\" r=\"54\" fill=\"#dcebd9\"/>");
        String ini = name.isEmpty() ? "?" : new String(Character.toChars(name.codePointAt(0)));
        s.append("<text x=\"128\" y=\"146\" font-size=\"52\" text-anchor=\"middle\" fill=\"#3f6a4a\" font-weight=\"700\">").append(ini).append("</text>");
        s.append("<text x=\"212\" y=\"122\" font-size=\"48\" font-weight=\"700\" fill=\"#22332a\">").append(name).append("</text>");
        s.append("<text x=\"212\" y=\"168\" font-size=\"26\" fill=\"#5b6b61\">").append(bio.isEmpty() ? "競馬を楽しんでいます" : bio).append("</text>");
        s.append("<text x=\"1132\" y=\"112\" font-size=\"22\" text-anchor=\"end\" fill=\"#5b6b61\">獲得バッジ</text>");
        s.append("<text x=\"1132\" y=\"168\" font-size=\"56\" text-anchor=\"end\" font-weight=\"700\" fill=\"#3f6a4a\">").append(Json.i(p, "earned", 0)).append("<tspan font-size=\"26\" fill=\"#5b6b61\"> / ").append(Json.i(p, "total", DEFS.size())).append("</tspan></text>");
        // ピン留め(最大3つ)
        List<Object> pins = Json.list(p, "pins");
        for (int i = 0; i < pins.size() && i < PIN_MAX; i++) {
            Map<String, Object> b = (Map<String, Object>) pins.get(i);
            int tier = Math.max(1, Math.min(5, Json.i(b, "tier", 1))) - 1;
            int x = 60 + i * 368;
            s.append("<rect x=\"").append(x).append("\" y=\"220\" width=\"340\" height=\"190\" rx=\"22\" fill=\"").append(TIER_FILL[tier]).append("\" stroke=\"").append(TIER_LINE[tier]).append("\" stroke-width=\"3\"/>");
            s.append("<text x=\"").append(x + 170).append("\" y=\"302\" font-size=\"64\" text-anchor=\"middle\">").append(esc(Json.str(b, "icon", "🏅"))).append("</text>");
            s.append("<text x=\"").append(x + 170).append("\" y=\"352\" font-size=\"30\" font-weight=\"700\" text-anchor=\"middle\" fill=\"#22332a\">").append(esc(Json.str(b, "name", ""))).append("</text>");
            s.append("<text x=\"").append(x + 170).append("\" y=\"388\" font-size=\"20\" text-anchor=\"middle\" fill=\"#5b6b61\">獲得者 ").append(Json.d(b, "rarity", 0)).append("%</text>");
        }
        if (pins.isEmpty()) s.append("<text x=\"600\" y=\"320\" font-size=\"28\" text-anchor=\"middle\" fill=\"#8a978f\">これからバッジを集めていきます</text>");
        // 数字
        String[][] stats = {{"馬券", String.valueOf(Json.l(st, "bets", 0)) + "枚"}, {"的中率", Json.d(st, "hitRate", 0) + "%"}, {"観戦", Json.l(st, "watch", 0) + "レース"}, {"ログイン", Json.l(st, "loginDays", 0) + "日"}};
        for (int i = 0; i < stats.length; i++) {
            int x = 60 + i * 276;
            s.append("<text x=\"").append(x).append("\" y=\"470\" font-size=\"22\" fill=\"#5b6b61\">").append(stats[i][0]).append("</text>");
            s.append("<text x=\"").append(x).append("\" y=\"520\" font-size=\"40\" font-weight=\"700\" fill=\"#22332a\">").append(esc(stats[i][1])).append("</text>");
        }
        s.append("<text x=\"1132\" y=\"570\" font-size=\"20\" text-anchor=\"end\" fill=\"#8a978f\">競馬 視聴者プロフィール</text>");
        s.append("</svg>");
        return s.toString();
    }
}
