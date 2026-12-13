package com.keiba.core;

import com.keiba.core.Enums.BetType;

import java.util.*;

/**
 * 馬券システム(パリミュチュエル方式)。
 * 売上プールから控除(既定20%)した金額を的中者に按分する。払戻倍率は最低 1.1 倍。
 * 参加者が少ないサーバー向けに、予想から作った「ファン投票(仮想売上)」を混ぜる。
 */
public final class Betting {
    private Betting() {}

    public static double TAKEOUT = 0.20;
    public static double minOdds() { return TradeSettings.get("bet.minOdds"); }
    public static long unit() { return TradeSettings.l("bet.unit"); }

    public static final class Ticket {
        public String id;
        public String playerId;
        public String playerName = "";
        public String raceInstanceId;
        public BetType type;
        /** 馬番(順序つき。順不同の券種は昇順に正規化される) */
        public int[] picks;
        public long amount;
        public boolean settled;
        public long payout;
        public long createdMs;

        public Map<String, Object> toMap() {
            List<Object> p = new ArrayList<>();
            for (int x : picks) p.add(x);
            return Json.map("id", id, "player", playerId, "playerName", playerName, "race", raceInstanceId, "type", type.name(),
                    "picks", p, "amount", amount, "settled", settled, "payout", payout, "created", createdMs);
        }

        public static Ticket fromMap(Map<String, Object> m) {
            Ticket t = new Ticket();
            t.id = Json.str(m, "id", null); t.playerId = Json.str(m, "player", ""); t.playerName = Json.str(m, "playerName", "");
            t.raceInstanceId = Json.str(m, "race", ""); t.type = Json.en(m, "type", BetType.class, BetType.WIN);
            List<Object> p = Json.list(m, "picks");
            t.picks = new int[p.size()];
            for (int i = 0; i < t.picks.length; i++) t.picks[i] = ((Number) p.get(i)).intValue();
            t.amount = Json.l(m, "amount", 0); t.settled = Json.b(m, "settled", false);
            t.payout = Json.l(m, "payout", 0); t.createdMs = Json.l(m, "created", 0);
            return t;
        }

        public String label() {
            StringBuilder sb = new StringBuilder(type.label).append(' ');
            boolean ordered = type == BetType.EXACTA || type == BetType.TRIFECTA;
            for (int i = 0; i < picks.length; i++) {
                if (i > 0) sb.append(ordered ? "→" : "-");
                sb.append(picks[i]);
            }
            return sb.toString();
        }
    }

    /** 券種ごとのキー。順不同の券種は昇順に整列。 */
    public static String key(BetType t, int[] picks) {
        int[] p = picks.clone();
        if (t != BetType.EXACTA && t != BetType.TRIFECTA) Arrays.sort(p);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < p.length; i++) { if (i > 0) sb.append('-'); sb.append(p[i]); }
        return sb.toString();
    }

    /** 買い目が有効か(頭数・重複・馬番範囲)。 */
    public static String validate(BetType t, int[] picks, int fieldSize) {
        if (picks.length != t.count) return t.label + "は" + t.count + "頭を選んでください";
        Set<Integer> s = new HashSet<>();
        for (int p : picks) {
            if (p < 1 || p > fieldSize) return "馬番が範囲外です: " + p;
            if (!s.add(p)) return "同じ馬番を重複して選べません";
        }
        if (t == BetType.PLACE && fieldSize < 5) return "4頭以下のレースでは複勝は発売されません";
        if (t == BetType.WIDE && fieldSize < 5) return "4頭以下のレースではワイドは発売されません";
        if (t == BetType.TRIO && fieldSize < 3) return "三連複は3頭以上のレースのみです";
        if (t == BetType.TRIFECTA && fieldSize < 3) return "三連単は3頭以上のレースのみです";
        return null;
    }

    /** 1レース分の売上プール。 */
    public static final class Pool {
        public final int fieldSize;
        /** 馬券の対象の頭数(地下の侵略馬は、いちばん後ろの馬番に入り、馬券の対象外)。通常は fieldSize と同じ。 */
        public int betSize;
        public final Map<BetType, Map<String, Long>> money = new EnumMap<>(BetType.class);
        public final Map<BetType, Long> total = new EnumMap<>(BetType.class);

        public Pool(int fieldSize) {
            this.fieldSize = fieldSize; this.betSize = fieldSize;
            for (BetType t : BetType.values()) { money.put(t, new HashMap<>()); total.put(t, 0L); }
        }

        public void add(BetType t, int[] picks, long amount) {
            money.get(t).merge(key(t, picks), amount, Long::sum);
            total.merge(t, amount, Long::sum);
        }

        public long on(BetType t, int[] picks) {
            return money.get(t).getOrDefault(key(t, picks), 0L);
        }

        /** 発売中のオッズ(その買い目に今 100G 賭けたと仮定した倍率)。当たらなければ 0。 */
        public double liveOdds(BetType t, int[] picks) {
            long amt = on(t, picks);
            long tot = total.get(t);
            if (amt <= 0 || tot <= 0) return 0;
            return Math.max(minOdds(), Math.floor(tot * (1 - TAKEOUT) / amt * 10) / 10.0);
        }

        /** 単勝・複勝の全馬オッズ表示用 */
        public double[] winOdds() {
            double[] o = new double[fieldSize];
            for (int i = 1; i <= fieldSize; i++) o[i - 1] = liveOdds(BetType.WIN, new int[]{i});
            return o;
        }

        public double[] placeOddsLow() {
            // 複勝は的中馬が複数になるため概算(自分の馬が来た時に他の的中馬もいる想定で)
            double[] o = new double[fieldSize];
            long tot = total.get(BetType.PLACE);
            int winners = fieldSize <= 7 ? 2 : 3;
            for (int i = 1; i <= fieldSize; i++) {
                long amt = on(BetType.PLACE, new int[]{i});
                if (amt <= 0 || tot <= 0) { o[i - 1] = 0; continue; }
                double share = tot * (1 - TAKEOUT) / winners;
                o[i - 1] = Math.max(minOdds(), Math.floor(share / amt * 10) / 10.0);
            }
            return o;
        }
    }

    /** ファン投票(仮想売上)を作る。totalPerType は各券種の総額の目安。 */
    public static void addPublicMoney(Pool pool, Forecast fc, long totalPerType, Rng rng) {
        int n = pool.betSize;
        double[] w = fc.crowdStrength(rng);
        // 単勝(侵略馬は馬券の対象外なので、人気の計算にも入れない)
        double sum = 0; for (int i = 0; i < n && i < w.length; i++) sum += w[i];
        for (int i = 0; i < n; i++) pool.add(BetType.WIN, new int[]{i + 1}, round100(totalPerType * w[i] / sum));
        // 複勝(強さの平方根で平らに)
        double[] wp = new double[n]; double sp = 0;
        for (int i = 0; i < n; i++) { wp[i] = Math.sqrt(w[i]) + 0.02; sp += wp[i]; }
        if (n >= 5) for (int i = 0; i < n; i++) pool.add(BetType.PLACE, new int[]{i + 1}, round100(totalPerType * wp[i] / sp));
        // 2頭
        double s2 = 0, s2o = 0;
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) if (i != j) {
            s2o += w[i] * w[j] / (sum - w[i]);
            if (i < j) s2 += (w[i] * w[j] / (sum - w[i]) + w[j] * w[i] / (sum - w[j]));
        }
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) if (i != j) {
            double p = w[i] * w[j] / (sum - w[i]);
            pool.add(BetType.EXACTA, new int[]{i + 1, j + 1}, round100(totalPerType * p / s2o));
            if (i < j) {
                double pu = p + w[j] * w[i] / (sum - w[j]);
                pool.add(BetType.QUINELLA, new int[]{i + 1, j + 1}, round100(totalPerType * pu / s2));
                if (n >= 5) pool.add(BetType.WIDE, new int[]{i + 1, j + 1}, round100(totalPerType * Math.sqrt(pu) / Math.sqrt(s2) / Math.max(1, n) * 0.6));
            }
        }
        // 3頭(組合せ数が多いので強い順の上位に重みを集中)
        if (n >= 3) {
            double tot3 = 0;
            double[][][] pr = new double[n][n][n];
            for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) if (i != j) for (int k = 0; k < n; k++) if (k != i && k != j) {
                double p = w[i] / sum * w[j] / (sum - w[i]) * w[k] / (sum - w[i] - w[j]);
                pr[i][j][k] = p; tot3 += p;
            }
            for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) if (i != j) for (int k = 0; k < n; k++) if (k != i && k != j) {
                long m = round100(totalPerType * pr[i][j][k] / tot3);
                if (m > 0) pool.add(BetType.TRIFECTA, new int[]{i + 1, j + 1, k + 1}, m);
                if (i < j && j < k) {
                    double pu = pr[i][j][k] + pr[i][k][j] + pr[j][i][k] + pr[j][k][i] + pr[k][i][j] + pr[k][j][i];
                    long mu = round100(totalPerType * pu / tot3 * 1.0);
                    if (mu > 0) pool.add(BetType.TRIO, new int[]{i + 1, j + 1, k + 1}, mu);
                }
            }
        }
    }

    private static long round100(double v) {
        long x = Math.round(v / 100.0) * 100;
        return Math.max(0, x);
    }

    // ---------------------------------------------------------------- 払戻
    /** 的中判定のための「的中キー」を返す。複勝・ワイドは複数。 */
    public static Set<String> winningKeys(BetType t, int[] orderNumbers, int fieldSize) {
        Set<String> s = new LinkedHashSet<>();
        int a = orderNumbers[0], b = orderNumbers.length > 1 ? orderNumbers[1] : -1, c = orderNumbers.length > 2 ? orderNumbers[2] : -1;
        switch (t) {
            case WIN: s.add(key(t, new int[]{a})); break;
            case PLACE:
                s.add(key(t, new int[]{a}));
                if (b > 0) s.add(key(t, new int[]{b}));
                if (fieldSize > 7 && c > 0) s.add(key(t, new int[]{c}));
                break;
            case QUINELLA: if (b > 0) s.add(key(t, new int[]{a, b})); break;
            case EXACTA: if (b > 0) s.add(key(t, new int[]{a, b})); break;
            case WIDE:
                if (b > 0) s.add(key(t, new int[]{a, b}));
                if (c > 0) { s.add(key(t, new int[]{a, c})); s.add(key(t, new int[]{b, c})); }
                break;
            case TRIO: if (c > 0) s.add(key(t, new int[]{a, b, c})); break;
            case TRIFECTA: if (c > 0) s.add(key(t, new int[]{a, b, c})); break;
            default: break;
        }
        return s;
    }

    /** 着順から、馬券の対象外の馬(馬番が betSize を超える侵略馬)を除く。複勝・ワイドなどは、除いた着順で数える。 */
    public static int[] onlyBettable(int[] order, int betSize) {
        if (order == null) return new int[0];
        int c = 0; for (int x : order) if (x >= 1 && x <= betSize) c++;
        if (c == order.length) return order;
        int[] o = new int[c]; int k = 0;
        for (int x : order) if (x >= 1 && x <= betSize) o[k++] = x;
        return o;
    }

    /** 確定オッズ(的中キー → 100G 当たりの払戻金額)。 */
    public static Map<String, Map<String, Long>> finalPayouts(Pool pool, int[] orderNumbers) {
        Map<String, Map<String, Long>> out = new LinkedHashMap<>();
        for (BetType t : BetType.values()) {
            Set<String> keys = winningKeys(t, onlyBettable(orderNumbers, pool.betSize), pool.betSize);
            long tot = pool.total.get(t);
            Map<String, Long> m = new LinkedHashMap<>();
            if (keys.isEmpty() || tot <= 0) { out.put(t.name(), m); continue; }
            // 的中組に売上がある数
            List<String> live = new ArrayList<>();
            for (String k : keys) if (pool.money.get(t).getOrDefault(k, 0L) > 0) live.add(k);
            double net = tot * (1 - TAKEOUT);
            boolean sharedPool = t == BetType.PLACE || t == BetType.WIDE;
            for (String k : live) {
                long amt = pool.money.get(t).get(k);
                double portion = sharedPool ? net / Math.max(1, keys.size()) : net;
                double odds = Math.max(minOdds(), Math.floor(portion / amt * 10) / 10.0);
                m.put(k, Math.round(odds * 100));
            }
            out.put(t.name(), m);
        }
        return out;
    }

    /** チケットの払戻額。外れは 0。 */
    public static long payoutFor(Ticket tk, Map<String, Map<String, Long>> payouts, int[] orderNumbers, int fieldSize) {
        Set<String> keys = winningKeys(tk.type, onlyBettable(orderNumbers, fieldSize), fieldSize);
        String k = key(tk.type, tk.picks);
        if (!keys.contains(k)) return 0;
        Long per100 = payouts.getOrDefault(tk.type.name(), Collections.emptyMap()).get(k);
        if (per100 == null) per100 = Math.round(minOdds() * 100);
        return tk.amount / 100 * per100 + (tk.amount % 100) * per100 / 100;   // 配当は100G(=基準額)あたり
    }
}
