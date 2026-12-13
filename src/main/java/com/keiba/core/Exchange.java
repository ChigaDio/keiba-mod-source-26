package com.keiba.core;

import java.util.*;

/**
 * 換金所。マイクラの鉱物(エメラルド・金・ダイヤ)をお金(G)に替える。
 * このクラスは計算と記録だけ(インベントリからの回収はゲーム側)。流れ: plan(何を何個替えるか) → ゲーム側が持ち物から回収 → commit(Gを入金)。
 * レート・手数料・1日の上限・相場の日替わり・会員ランクは、管理画面の「換金所」の設定で変えられる。
 */
public final class Exchange {
    /** 換金できるアイテム: ID → {種類キー, 倍率(1個がインゴット何個ぶんか)} */
    private static final Map<String, Object[]> ITEMS = new LinkedHashMap<>();
    static {
        ITEMS.put("minecraft:emerald", new Object[]{"emerald", 1.0, "エメラルド"});
        ITEMS.put("minecraft:emerald_block", new Object[]{"emerald", 9.0, "エメラルドブロック"});
        ITEMS.put("minecraft:gold_ingot", new Object[]{"gold", 1.0, "金インゴット"});
        ITEMS.put("minecraft:gold_block", new Object[]{"gold", 9.0, "金ブロック"});
        ITEMS.put("minecraft:gold_nugget", new Object[]{"gold", 1.0 / 9.0, "金塊"});
        ITEMS.put("minecraft:diamond", new Object[]{"diamond", 1.0, "ダイヤモンド"});
        ITEMS.put("minecraft:diamond_block", new Object[]{"diamond", 9.0, "ダイヤモンドブロック"});
    }
    public static final String NS = "exchange";

    private final Store store; private final Economy eco; private final Kpi kpi;
    public Exchange(Store store, Economy eco, Kpi kpi) { this.store = store; this.eco = eco; this.kpi = kpi; }

    public static Set<String> itemIds() { return Collections.unmodifiableSet(ITEMS.keySet()); }
    public static boolean accepts(String itemId) { return ITEMS.containsKey(itemId); }
    public static String label(String itemId) { Object[] x = ITEMS.get(itemId); return x == null ? itemId : (String) x[2]; }

    public static boolean enabled() { return TradeSettings.l("exchange.enabled") != 0; }

    static long dayOf(long now) { if (Ops.active()) return Ops.dayIndex(now); return Math.floorDiv(now + TradeSettings.l("cpu.zoneOffsetMin") * 60_000L, 86_400_000L); }

    /** その日の相場(1.0=基準)。日付とアイテム種で決まる(誰が見ても同じ)。 */
    public static double swing(String kind, long now) {
        double sw = TradeSettings.get("exchange.swingPct") / 100.0;
        if (sw <= 0) return 1.0;
        long h = dayOf(now) * 0x9E3779B97F4A7C15L ^ kind.hashCode() * 0xC2B2AE3D27D4EB4FL;
        h ^= (h >>> 29); h *= 0xBF58476D1CE4E5B9L; h ^= (h >>> 32);
        double u = ((h >>> 11) / (double) (1L << 53)) * 2 - 1;      // -1..1
        return 1.0 + sw * u;
    }

    /** 1個あたりの基準レート(G・相場の反映前)。 */
    public static double baseRate(String itemId) {
        Object[] x = ITEMS.get(itemId);
        if (x == null) return 0;
        return TradeSettings.get("exchange." + x[0]) * (double) x[1];
    }

    /** 今日の1個あたりのレート(G・相場反映後・ランク上乗せ前)。 */
    public static double todayRate(String itemId, long now) {
        Object[] x = ITEMS.get(itemId);
        return x == null ? 0 : baseRate(itemId) * swing((String) x[0], now);
    }

    // ---- 会員(プレイヤーごとの記録)
    public static final class Member {
        public long day = -1, todayG, totalG; public int times;
        public int rank() { return (int) Math.min(1000, totalG / Math.max(1L, TradeSettings.l("exchange.rankStepG"))); }
        public double bonusPct() { return Math.min(TradeSettings.get("exchange.rankMaxBonusPct"), rank() * TradeSettings.get("exchange.rankBonusPct")); }
    }

    public synchronized Member member(String uuid, long now) {
        Member m = new Member();
        Map<String, Object> d = store.getMap(NS, uuid);
        if (d != null) { m.day = Json.l(d, "day", -1); m.todayG = Json.l(d, "todayG", 0); m.totalG = Json.l(d, "totalG", 0); m.times = Json.i(d, "times", 0); }
        if (m.day != dayOf(now)) { m.day = dayOf(now); m.todayG = 0; }
        return m;
    }

    private void save(String uuid, Member m) {
        store.putMap(NS, uuid, Json.map("day", m.day, "todayG", m.todayG, "totalG", m.totalG, "times", m.times));
    }

    /** 残りの今日の上限(手数料前のG)。無制限なら Long.MAX_VALUE。 */
    public long remainingCap(String uuid, long now) {
        long cap = TradeSettings.l("exchange.dailyCapG");
        if (cap <= 0) return Long.MAX_VALUE;
        return Math.max(0, cap - member(uuid, now).todayG);
    }

    public static final class Plan {
        public boolean ok; public String message = "";
        /** 実際に換金するアイテムと個数(上限で減らした後) */
        public final Map<String, Integer> accepted = new LinkedHashMap<>();
        public long gross, fee, net;
        public boolean limited;
    }

    /** 持っている個数 counts(itemId → 個数)のうち、換金できる分を決める。まだ入金も記録もしない。 */
    public synchronized Plan plan(String uuid, Map<String, Integer> counts, long now) {
        Plan p = new Plan();
        if (!enabled()) { p.message = "換金所は今お休みです"; return p; }
        Member m = member(uuid, now);
        double mult = 1.0 + m.bonusPct() / 100.0;
        long room = remainingCap(uuid, now);
        double grossD = 0;
        // 高いものから先に受け付ける(上限があっても価値の高い鉱物が優先される)
        List<Map.Entry<String, Integer>> es = new ArrayList<>(counts.entrySet());
        es.sort((a, b) -> Double.compare(todayRate(b.getKey(), now), todayRate(a.getKey(), now)));
        for (Map.Entry<String, Integer> e : es) {
            if (!accepts(e.getKey()) || e.getValue() == null || e.getValue() <= 0) continue;
            double unit = todayRate(e.getKey(), now) * mult;
            if (unit <= 0) continue;
            int n = e.getValue();
            if (room != Long.MAX_VALUE) {
                long left = room - Math.round(grossD);
                int can = (int) Math.min(n, Math.max(0, Math.floor(left / unit)));
                if (can < n) p.limited = true;
                n = can;
            }
            if (n <= 0) continue;
            p.accepted.put(e.getKey(), n);
            grossD += unit * n;
        }
        p.gross = Math.round(grossD);
        p.fee = Math.round(p.gross * TradeSettings.get("exchange.feePct") / 100.0);
        p.net = Math.max(0, p.gross - p.fee);
        p.ok = !p.accepted.isEmpty() && p.net > 0;
        if (!p.ok) p.message = p.limited ? "今日の換金の上限に達しています" : "換金できるものがありません(エメラルド・金・ダイヤモンド)";
        return p;
    }

    /** ゲーム側が持ち物から回収し終えたら呼ぶ。入金して記録する。 */
    public synchronized long commit(String uuid, String name, Plan p, long now) {
        if (p == null || !p.ok) return 0;
        Member m = member(uuid, now);
        m.todayG += p.gross; m.totalG += p.gross; m.times++;
        save(uuid, m);
        eco.deposit(uuid, p.net);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : p.accepted.entrySet()) sb.append(label(e.getKey())).append('×').append(e.getValue()).append(' ');
        if (kpi != null) kpi.log("exchange", uuid, name, null, p.net, sb.toString().trim() + " (手数料" + Money.fmt(p.fee) + ")", "sys", now);
        return p.net;
    }

    // ---- 換金所の建物(場所)。複数建てられる。建築はゲーム側(mc.world.ExchangeBuilder)
    public static final class Shop {
        public String id = "", name = "換金所";
        public String dim = "minecraft:overworld"; public int x, y, z, rot;
        public boolean placed, built, buildRequested;
        public Map<String, Object> toMap() { return Json.map("id", id, "name", name, "dim", dim, "x", x, "y", y, "z", z, "rot", rot, "placed", placed, "built", built, "buildRequested", buildRequested); }
        public static Shop fromMap(Map<String, Object> m) {
            Shop s = new Shop(); s.id = Json.str(m, "id", ""); s.name = Json.str(m, "name", "換金所"); s.dim = Json.str(m, "dim", "minecraft:overworld");
            s.x = Json.i(m, "x", 0); s.y = Json.i(m, "y", 0); s.z = Json.i(m, "z", 0); s.rot = Json.i(m, "rot", 0);
            s.placed = Json.b(m, "placed", false); s.built = Json.b(m, "built", false); s.buildRequested = Json.b(m, "buildRequested", false);
            return s;
        }
    }
    public static final String NS_SHOPS = "exchangeshops";

    public synchronized List<Shop> shops() {
        List<Shop> l = new ArrayList<>();
        for (String id : store.ids(NS_SHOPS)) { Map<String, Object> m = store.getMap(NS_SHOPS, id); if (m != null) l.add(Shop.fromMap(m)); }
        l.sort(Comparator.comparing(s -> s.id));
        return l;
    }
    public synchronized Shop shop(String id) { Map<String, Object> m = store.getMap(NS_SHOPS, id); return m == null ? null : Shop.fromMap(m); }
    public synchronized Shop saveShop(Shop s) {
        if (s.id == null || s.id.isEmpty()) { int n = shops().size() + 1; while (store.getMap(NS_SHOPS, "x" + n) != null) n++; s.id = "x" + n; }
        if (s.name == null || s.name.isBlank()) s.name = "換金所";
        store.putMap(NS_SHOPS, s.id, s.toMap());
        return s;
    }
    public synchronized void deleteShop(String id) { store.delete(NS_SHOPS, id); }
    public synchronized List<Shop> pendingBuilds() { List<Shop> l = new ArrayList<>(); for (Shop s : shops()) if (s.placed && s.buildRequested && !s.built) l.add(s); return l; }
    public synchronized void markBuilt(String id, boolean ok) { Shop s = shop(id); if (s == null) return; s.buildRequested = false; s.built = ok; saveShop(s); }

    /** 画面用: 今日のレート表と、自分の会員情報。 */
    public synchronized Map<String, Object> view(String uuid, long now) {
        List<Object> rates = new ArrayList<>();
        Member m = uuid == null ? new Member() : member(uuid, now);
        double mult = 1.0 + m.bonusPct() / 100.0;
        Set<String> seen = new HashSet<>();
        for (String id : ITEMS.keySet()) {
            Object[] x = ITEMS.get(id);
            if (!seen.add((String) x[0])) continue;       // 種類ごとに1行(インゴット・個の基準)
            String base = id.equals("minecraft:gold_nugget") ? "minecraft:gold_ingot" : id;
            double r = todayRate(base, now);
            rates.add(Json.map("item", base, "label", label(base), "base", Math.round(baseRate(base) * 10) / 10.0, "today", Math.round(r * 10) / 10.0,
                    "yours", Math.round(r * mult * 10) / 10.0, "swing", Math.round((swing((String) x[0], now) - 1) * 1000) / 10.0));
        }
        long cap = TradeSettings.l("exchange.dailyCapG");
        return Json.map("enabled", enabled(), "rates", rates, "feePct", TradeSettings.get("exchange.feePct"), "dailyCap", cap, "todayG", m.todayG,
                "remaining", cap <= 0 ? -1 : Math.max(0, cap - m.todayG), "rank", m.rank(), "bonusPct", m.bonusPct(), "totalG", m.totalG, "times", m.times);
    }
}
