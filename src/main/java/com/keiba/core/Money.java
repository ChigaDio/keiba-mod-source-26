package com.keiba.core;

import java.util.*;

/**
 * お金(G)の目盛りと表示。
 * <p>
 * 実際の競馬(G1の1着が1億〜3億円・セレクトセールの1歳馬が数千万円・種付け料が数十万〜数千万円)に合わせて、
 * 旧バージョンの金額を「馬の経済」で {@link #K} 倍(賞金はクラスごとに別の倍率)に引き上げた。
 * 新しいワールドは最初からこの目盛りで始まり、旧バージョンのワールドは最初の起動で1度だけ自動換算する({@link #migrate})。
 * 馬券の単位(100G)は実際の馬券と同じに据え置く。視聴者のお金は {@link #KV} 倍。
 */
public final class Money {
    private Money() {}

    /** 旧→新の倍率(馬の売買・種付け料・施設費用・換金レートなど)。 */
    public static final long K = 3000L;
    /** 旧→新の倍率(視聴者の残高・定期収入・一口馬主の最低価格など)。馬券は100G単位のままなので、小さめ。 */
    public static final long KV = 300L;
    /** お金の目盛りの版。2以上が「億単位」。 */
    public static final int VERSION = 2;
    /** 馬の値段の刻み(G)。ウイニングポストのように「万」単位で付ける。 */
    public static final long PRICE_UNIT = 10_000L;
    /** 値段の下限(G)。 */
    public static final long MIN_PRICE = 10_000L;
    /** 売値・最低価格・種付け料などの上限(G)。 */
    public static final long MAX_PRICE = 1_000_000_000_000L;

    public static long mul(long v, long k) {
        if (k != 0 && Math.abs(v) > Long.MAX_VALUE / Math.abs(k)) return v < 0 ? Long.MIN_VALUE : Long.MAX_VALUE;
        return v * k;
    }

    /** 値段を「万」の刻みに丸める(下限あり)。 */
    public static long roundPrice(double v) {
        if (Double.isNaN(v) || v <= 0) return MIN_PRICE;
        return Math.max(MIN_PRICE, Math.round(v / PRICE_UNIT) * PRICE_UNIT);
    }

    /**
     * 旧バージョンの賞金を、クラスに応じた新しい賞金にする。
     * 実際のJRAの1着賞金(未勝利500万・1勝700万・2勝1,100万・3勝1,500万・オープン2,000万台・G3 4,000万・G2 6,000万前後・G1 1億〜3億)に近づくよう、
     * 重賞(G1〜G3)は5,000倍・オープンは4,500倍・それ以下は3,000倍にしてある。10万G単位に丸める。
     */
    public static long racePrize(Enums.Grade g, long legacy) {
        long k;
        switch (g == null ? Enums.Grade.COND : g) {
            case G1: case G2: case G3: k = 5000; break;
            case OPEN: k = 4500; break;
            default: k = K; break;
        }
        long v = mul(legacy, k);
        return Math.max(0, Math.round(v / 100_000.0) * 100_000L);
    }

    // ------------------------------------------------------------------ 表示

    /** 数字だけ(単位なし): 1,234 / 5,600万 / 1億2,345万。 */
    public static String num(long v) {
        if (v < 0) return "-" + num(-v);
        if (v < 10_000L) return String.format(Locale.ROOT, "%,d", v);
        long oku = v / 100_000_000L, man = (v % 100_000_000L) / 10_000L, rest = v % 10_000L;
        StringBuilder sb = new StringBuilder();
        if (oku > 0) sb.append(String.format(Locale.ROOT, "%,d億", oku));
        if (man > 0) sb.append(String.format(Locale.ROOT, "%,d万", man));
        if (rest > 0 && oku == 0) sb.append(String.format(Locale.ROOT, "%,d", rest));
        return sb.toString();
    }

    /** 金額の表示: 1億2,345万G。 */
    public static String fmt(long v) { return num(v) + "G"; }

    /** 数でなければそのまま文字にする(Map から取り出した値用)。 */
    public static String fmt(Object v) { return v instanceof Number n ? fmt(n.longValue()) : String.valueOf(v); }

    // ------------------------------------------------------------------ 旧ワールドの換算

    private static final String META = "econVersion";

    public static int versionOf(Store s) {
        Map<String, Object> m = s.getMap(Store.NS_META, META);
        return m == null ? 1 : Json.i(m, "version", 1);
    }

    private static void mark(Store s, boolean migrated) {
        s.putMap(Store.NS_META, META, Json.map("version", (long) VERSION, "migrated", migrated, "at", System.currentTimeMillis()));
    }

    /** 保存データに手を付ける前の状態が「まっさらなワールド」か。 */
    private static boolean pristine(Store s) {
        return s.ids(Store.NS_RACES).isEmpty() && s.ids(Store.NS_HORSES).isEmpty() && s.ids(Store.NS_WALLETS).isEmpty() && s.ids(Store.NS_STALLIONS).isEmpty();
    }

    /**
     * 旧バージョン(お金の目盛りが小さいワールド)の保存データの金額を、新しい目盛りに直す。1度だけ行う。
     * まっさらなワールドは何もせず、印だけ付ける。直すもの: 残高・馬の獲得賞金と種付け料・出走レースの賞金と出走料・
     * 称号と三冠の報酬・種牡馬名鑑の種付け料・売買の出品とセールの競り・セール会場の最低価格・コンピューター馬主と牧場の定期収入・
     * 牧場の建築の払い済み・管理画面で変えた金額の設定。
     * @return 直した件数(直さなかったときは0)
     */
    public static synchronized int migrate(Store s) {
        if (versionOf(s) >= VERSION) return 0;
        if (pristine(s)) { mark(s, false); return 0; }
        int n = 0;
        // 残高(視聴者は小さめの倍率)
        for (String id : s.ids(Store.NS_WALLETS)) {
            Map<String, Object> m = s.getMap(Store.NS_WALLETS, id);
            if (m == null) continue;
            boolean viewer = Viewers.isViewer(id);
            m.put("balance", mul(Json.l(m, "balance", 0), viewer ? KV : K));
            s.putMap(Store.NS_WALLETS, id, m); n++;
        }
        n += scale(s, Store.NS_HORSES, K, "earnings", "studFee");
        n += scale(s, Store.NS_STALLIONS, K, "fee");
        n += scale(s, Store.NS_LISTINGS, K, "price", "soldPrice");
        n += scale(s, Store.NS_SALEVENUES, K, "minReserve");
        n += scale(s, Store.NS_RANCH_SITES, K, "paid");
        n += scale(s, "slots", K, "bonusPrize");
        n += scaleDeep(s, Store.NS_CPUOWNERS, K, "incomePerDay");
        n += scaleDeep(s, Store.NS_SALES, K, "reserve", "startPrice", "bid", "soldPrice", "soldTotal");
        // レースの賞金(クラスごとの倍率)・出走料・出走できる獲得賞金
        for (String id : s.ids(Store.NS_RACES)) {
            Map<String, Object> m = s.getMap(Store.NS_RACES, id);
            if (m == null) continue;
            Enums.Grade g = Json.en(m, "grade", Enums.Grade.class, Enums.Grade.COND);
            m.put("prize", racePrize(g, Json.l(m, "prize", 1000)));
            for (String key : new String[]{"entryFee", "minEarnings"}) if (Json.l(m, key, 0) != 0) m.put(key, mul(Json.l(m, key, 0), K));
            if (m.get("bonusPrize") instanceof Number b && b.longValue() != 0) m.put("bonusPrize", mul(b.longValue(), K));
            s.putMap(Store.NS_RACES, id, m); n++;
        }
        // 称号(獲得賞金の条件と報酬)・三冠の報酬
        for (String id : s.ids(Store.NS_TITLES)) {
            Map<String, Object> m = s.getMap(Store.NS_TITLES, id);
            if (m == null) continue;
            m.put("rewardG", mul(Json.l(m, "rewardG", 0), K));
            if ("EARNINGS".equals(Json.str(m, "kind", ""))) m.put("threshold", mul(Json.l(m, "threshold", 0), K));
            s.putMap(Store.NS_TITLES, id, m); n++;
        }
        n += scale(s, Store.NS_CROWNS, K, "rewardG");
        // 管理画面で変えた金額の設定
        Map<String, Object> ts = s.getMap(Store.NS_META, TradeSettings.META_ID);
        if (ts != null) {
            boolean ch = false;
            for (Map.Entry<String, Long> e : TradeSettings.moneyFactors().entrySet()) {
                Object v = ts.get(e.getKey());
                if (v instanceof Number num) { ts.put(e.getKey(), num.doubleValue() * e.getValue()); ch = true; n++; }
            }
            if (ch) s.putMap(Store.NS_META, TradeSettings.META_ID, ts);
        }
        mark(s, true);
        return Math.max(1, n);
    }

    private static int scale(Store s, String ns, long k, String... keys) {
        int n = 0;
        for (String id : s.ids(ns)) {
            Map<String, Object> m = s.getMap(ns, id);
            if (m == null) continue;
            boolean ch = false;
            for (String key : keys) {
                Object v = m.get(key);
                if (v instanceof Number num && num.longValue() > 0) { m.put(key, mul(num.longValue(), k)); ch = true; }
            }
            if (ch) { s.putMap(ns, id, m); n++; }
        }
        return n;
    }

    @SuppressWarnings("unchecked")
    private static boolean deep(Object node, long k, Set<String> keys) {
        boolean ch = false;
        if (node instanceof Map<?, ?> mm) {
            Map<String, Object> m = (Map<String, Object>) mm;
            for (Map.Entry<String, Object> e : m.entrySet()) {
                Object v = e.getValue();
                if (keys.contains(e.getKey()) && v instanceof Number num && num.longValue() > 0) { e.setValue(mul(num.longValue(), k)); ch = true; }
                else if (v instanceof Map || v instanceof List) ch |= deep(v, k, keys);
            }
        } else if (node instanceof List<?> l) {
            for (Object o : l) ch |= deep(o, k, keys);
        }
        return ch;
    }

    private static int scaleDeep(Store s, String ns, long k, String... keys) {
        Set<String> ks = new HashSet<>(Arrays.asList(keys));
        int n = 0;
        for (String id : s.ids(ns)) {
            Map<String, Object> m = s.getMap(ns, id);
            if (m != null && deep(m, k, ks)) { s.putMap(ns, id, m); n++; }
        }
        return n;
    }
}
