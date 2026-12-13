package com.keiba.core;

import java.util.*;

/**
 * 闇市のカタログとエサの「管理画面での変更」を持つ。保存先は Store の meta("blackcatalog")。
 * <ul>
 * <li>items: 標準アイテムの上書き(名前・ランク・基準価格・効果の数値・販売停止)。書いていない項目は標準のまま</li>
 * <li>custom: 管理画面で新しく作ったアイテム(全部の項目を持つ)</li>
 * <li>feeds: エサの効果・価格・非売品の上書きと、新しく足したエサ。反映先は Training.FEEDS と Ranch.FEED_PRICE</li>
 * </ul>
 * 変更したときは {@link #applyFeeds()} でエサの表に反映する。標準の値は最初に控えておくので、「標準に戻す」ができる。
 */
public final class BlackConfig {
    private BlackConfig() {}

    static final String META_ID = "blackcatalog";
    static final Map<String, Map<String, Object>> ITEMS = new LinkedHashMap<>();
    static final Map<String, Map<String, Object>> CUSTOM = new LinkedHashMap<>();
    static final Map<String, Map<String, Object>> FEEDS = new LinkedHashMap<>();

    private static Map<String, Training.Feed> defFeeds;
    private static Map<String, Long> defPrices;

    private static synchronized void snapshot() {
        if (defFeeds != null) return;
        defFeeds = new LinkedHashMap<>(Training.FEEDS);
        defPrices = new LinkedHashMap<>(Ranch.FEED_PRICE);
    }

    // ------------------------------------------------------------------ 読み書き

    @SuppressWarnings("unchecked")
    private static void readInto(Map<String, Map<String, Object>> to, Object src) {
        to.clear();
        if (!(src instanceof Map<?, ?> m)) return;
        for (Map.Entry<?, ?> e : m.entrySet()) if (e.getValue() instanceof Map) to.put(String.valueOf(e.getKey()), new LinkedHashMap<>((Map<String, Object>) e.getValue()));
    }

    public static synchronized void load(Store s) {
        snapshot();
        Map<String, Object> m = s.getMap(Store.NS_META, META_ID);
        if (m == null) { ITEMS.clear(); CUSTOM.clear(); FEEDS.clear(); applyFeeds(); return; }
        readInto(ITEMS, m.get("items")); readInto(CUSTOM, m.get("custom")); readInto(FEEDS, m.get("feeds"));
        applyFeeds();
    }

    public static synchronized void save(Store s) {
        s.putMap(Store.NS_META, META_ID, Json.map("items", new LinkedHashMap<>(ITEMS), "custom", new LinkedHashMap<>(CUSTOM), "feeds", new LinkedHashMap<>(FEEDS)));
    }

    /** すべて標準に戻す(テスト・全体リセット用。保存はしない)。 */
    public static synchronized void clear() { ITEMS.clear(); CUSTOM.clear(); FEEDS.clear(); applyFeeds(); }

    // ------------------------------------------------------------------ アイテム

    public static synchronized Map<String, Object> itemMod(String id) { Map<String, Object> m = ITEMS.get(id); return m == null ? null : new LinkedHashMap<>(m); }
    public static synchronized List<Map<String, Object>> customItems() {
        List<Map<String, Object>> l = new ArrayList<>(); for (Map<String, Object> m : CUSTOM.values()) l.add(new LinkedHashMap<>(m)); return l;
    }
    public static synchronized boolean isCustom(String id) { return CUSTOM.containsKey(id); }
    public static synchronized boolean hasMod(String id) { return ITEMS.containsKey(id); }

    /** 標準アイテムの上書きを保存する(中身が空なら上書きを消す)。 */
    public static synchronized void putItemMod(String id, Map<String, Object> mod) {
        if (mod == null || mod.isEmpty()) ITEMS.remove(id); else ITEMS.put(id, new LinkedHashMap<>(mod));
    }
    public static synchronized void resetItem(String id) { ITEMS.remove(id); }
    public static synchronized void putCustom(String id, Map<String, Object> spec) { CUSTOM.put(id, new LinkedHashMap<>(spec)); }
    public static synchronized boolean removeCustom(String id) { return CUSTOM.remove(id) != null; }

    // ------------------------------------------------------------------ エサ

    public static final int PREMIUM_AUTO = -1;

    public static synchronized Map<String, Object> feedMod(String id) { Map<String, Object> m = FEEDS.get(id); return m == null ? null : new LinkedHashMap<>(m); }
    public static synchronized boolean isCustomFeed(String id) { snapshot(); return !defFeeds.containsKey(id) && FEEDS.containsKey(id); }
    public static synchronized boolean isDefaultFeed(String id) { snapshot(); return defFeeds.containsKey(id); }

    /** 標準の(上書き前の)エサ。無ければ null。 */
    public static synchronized Training.Feed defaultFeed(String id) { snapshot(); return defFeeds.get(id); }
    public static synchronized Long defaultFeedPrice(String id) { snapshot(); return defPrices.get(id); }

    /** 非売品の指定。1=かならず非売品(闇市のみ)、0=ふつうに売る、-1(自動)=効果の倍率で決める。 */
    public static synchronized int premiumOverride(String id) {
        Map<String, Object> m = FEEDS.get(id);
        return m == null ? PREMIUM_AUTO : Json.i(m, "premium", PREMIUM_AUTO);
    }

    public static synchronized void putFeed(String id, Map<String, Object> mod) {
        if (mod == null || mod.isEmpty()) FEEDS.remove(id); else FEEDS.put(id, new LinkedHashMap<>(mod));
        applyFeeds();
    }
    public static synchronized void resetFeed(String id) { FEEDS.remove(id); applyFeeds(); }

    private static int clampI(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    /** 上書きの内容を、エサの表(Training.FEEDS / Ranch.FEED_PRICE)に反映する。 */
    public static synchronized void applyFeeds() {
        snapshot();
        // 追加のエサのうち、もう上書きに無いものを消す
        for (String id : new ArrayList<>(Training.FEEDS.keySet())) if (!defFeeds.containsKey(id) && !FEEDS.containsKey(id)) { Training.FEEDS.remove(id); Ranch.FEED_PRICE.remove(id); }
        // 標準のエサを元に戻す
        for (Map.Entry<String, Training.Feed> e : defFeeds.entrySet()) {
            Training.FEEDS.put(e.getKey(), e.getValue());
            Long p = defPrices.get(e.getKey());
            if (p != null) Ranch.FEED_PRICE.put(e.getKey(), p); else Ranch.FEED_PRICE.remove(e.getKey());
        }
        for (Map.Entry<String, Map<String, Object>> e : FEEDS.entrySet()) {
            String id = e.getKey(); Map<String, Object> m = e.getValue();
            Training.Feed d = defFeeds.get(id);
            String label = Json.str(m, "label", d == null ? id : d.label);
            int fat = clampI(Json.i(m, "fatigue", d == null ? 0 : d.fatigue), 0, 100);
            int hp = clampI(Json.i(m, "health", d == null ? 0 : d.health), 0, 100);
            int mood = clampI(Json.i(m, "mood", d == null ? 0 : d.mood), 0, 2);
            int full = clampI(Json.i(m, "fullness", d == null ? 10 : d.fullness), 0, 100);
            int kind = clampI(Json.i(m, "buffKind", d == null ? -1 : d.buffKind), -1, 5);
            double mul = Math.max(1.0, Math.min(3.0, Json.d(m, "buffMul", d == null ? 1 : d.buffMul)));
            long ms = Math.max(0, Math.min(240, Json.l(m, "buffMin", d == null ? 0 : d.buffMs / 60_000L))) * 60_000L;
            if (kind < 0) { mul = 1; ms = 0; }
            Training.FEEDS.put(id, new Training.Feed(id, label.isEmpty() ? id : label, fat, hp, mood, full, kind, mul, ms));
            if (m.containsKey("price")) Ranch.FEED_PRICE.put(id, Math.max(0L, Json.l(m, "price", 0)));
            else if (d == null && !Ranch.FEED_PRICE.containsKey(id)) Ranch.FEED_PRICE.put(id, 30L * Money.K);
        }
    }

    /** 管理画面向け: エサの一覧(標準の値つき)。 */
    public static synchronized List<Object> describeFeeds() {
        snapshot();
        List<Object> l = new ArrayList<>();
        for (Training.Feed f : Training.FEEDS.values()) {
            Map<String, Object> mod = FEEDS.get(f.id);
            Training.Feed d = defFeeds.get(f.id);
            l.add(Json.map("id", f.id, "label", f.label, "fatigue", f.fatigue, "health", f.health, "mood", f.mood, "fullness", f.fullness,
                    "buffKind", f.buffKind, "buffKindLabel", f.buffKind < 0 ? "なし" : f.buffKind == 5 ? "全般" : Stats.NAMES[f.buffKind], "buffMul", f.buffMul, "buffMin", f.buffMs / 60_000L,
                    "price", Ranch.FEED_PRICE.getOrDefault(f.id, 0L), "premiumSetting", premiumOverride(f.id), "premium", Ranch.isPremiumFeed(f.id),
                    "builtin", d != null, "changed", mod != null, "text", feedText(f)));
        }
        return l;
    }

    /** エサの効果の説明(1行)。 */
    public static String feedText(Training.Feed f) {
        List<String> e = new ArrayList<>();
        if (f.fatigue > 0) e.add("疲れ-" + f.fatigue);
        if (f.health > 0) e.add("健康+" + f.health);
        if (f.mood > 0) e.add("調子+" + f.mood);
        if (f.fullness > 0) e.add("満腹+" + f.fullness);
        String s = e.isEmpty() ? "" : String.join("・", e);
        if (f.buffKind >= 0) s += (s.isEmpty() ? "" : " / ") + (f.buffKind == 5 ? "全般" : Stats.NAMES[f.buffKind]) + "の訓練 ×" + SpecialItems.pct(Math.round(f.buffMul * 100) / 100.0) + "(" + f.buffMs / 60_000L + "分)";
        return s;
    }
}
