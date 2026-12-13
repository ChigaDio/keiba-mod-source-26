package com.keiba.core;

import java.util.*;

/**
 * 株。管理画面で銘柄を作ると、決まった間隔(1時間ごとなど)で値段が少しずつ動く。
 * 動き方は「±100Gずつ」「±10%ずつ」などを銘柄ごとに決められ、値段は銘柄ごとの最低値・最大値を必ず守る。
 * プレイヤーも視聴者も、自分のお金(G)で売り買いできる(売買のたびに手数料)。ゲーム内の仮想の株で、現実のお金とは一切つながらない。
 * <p>
 * 保存: 銘柄=NS_DEFS、ローソク足=NS_CANDLES(銘柄ごと)、持ち株=NS_HOLD(売買する人ごと)、売買の記録=NS_TAPE(銘柄ごと)。
 */
public final class Stocks {
    public static final String NS_DEFS = "stocks", NS_CANDLES = "stockc", NS_HOLD = "stockh", NS_TAPE = "stockt", NS_HOLDERS = "stockhd";
    public static final String SEEDED = "stockseeded";

    /** 動き方。 */
    public enum Kind {
        ABS("定額(±G)"), PCT("定率(±%)"), BOTH("定額か定率(毎回どちらか)");
        public final String label;
        Kind(String l) { label = l; }
    }

    public static final class Def {
        public String id = "", code = "", name = "", desc = "", sector = "";
        public long price = 1000, min = 100, max = 10000;
        /** 値段が動く間隔(分) */
        public int intervalMin = 60;
        public Kind kind = Kind.BOTH;
        /** 1回の動きの上限: 定額(G)・定率(%) */
        public long moveAbs = 100;
        public double movePct = 5;
        /** 上がる確率の基本(%)。50で上下とも同じ */
        public double upBias = 50;
        /** 最低値と最大値の真ん中へ引き戻す強さ(0〜1)。0だと端に張り付くことがあります */
        public double pull = 0.15;
        /** 急騰・急落の起きやすさ(%)。起きると動きが3倍 */
        public double spikePct = 2;
        public boolean enabled = true;
        public long nextMs, createdMs;
        /** 上場企業(牧場・馬主の株式会社)のとき: 持ち主・発行株数・配当率(%)・直近の評価額・名前/コードを最後に変えた時刻・これまでに払った配当 */
        public String ownerUuid = "", ownerName = "";
        public long issued, valueG, renameMs, divTotal;
        public double dividendPct;
        public boolean isCompany() { return !ownerUuid.isEmpty(); }

        public Map<String, Object> toMap() {
            return Json.map("id", id, "code", code, "name", name, "desc", desc, "sector", sector, "price", price, "min", min, "max", max, "intervalMin", (long) intervalMin,
                    "kind", kind.name(), "moveAbs", moveAbs, "movePct", movePct, "upBias", upBias, "pull", pull, "spikePct", spikePct, "enabled", enabled, "nextMs", nextMs, "createdMs", createdMs,
                    "ownerUuid", ownerUuid, "ownerName", ownerName, "issued", issued, "valueG", valueG, "renameMs", renameMs, "divTotal", divTotal, "dividendPct", dividendPct);
        }

        static Def from(Map<String, Object> m) {
            Def d = new Def();
            d.id = Json.str(m, "id", ""); d.code = Json.str(m, "code", ""); d.name = Json.str(m, "name", ""); d.desc = Json.str(m, "desc", ""); d.sector = Json.str(m, "sector", "");
            d.price = Json.l(m, "price", 1000); d.min = Json.l(m, "min", 100); d.max = Json.l(m, "max", 10000);
            d.intervalMin = Json.i(m, "intervalMin", 60);
            d.kind = Json.en(m, "kind", Kind.class, Kind.BOTH);
            d.moveAbs = Json.l(m, "moveAbs", 100); d.movePct = Json.d(m, "movePct", 5);
            d.upBias = Json.d(m, "upBias", 50); d.pull = Json.d(m, "pull", 0.15); d.spikePct = Json.d(m, "spikePct", 2);
            d.enabled = Json.b(m, "enabled", true);
            d.nextMs = Json.l(m, "nextMs", 0); d.createdMs = Json.l(m, "createdMs", 0);
            d.ownerUuid = Json.str(m, "ownerUuid", ""); d.ownerName = Json.str(m, "ownerName", ""); d.issued = Json.l(m, "issued", 0); d.valueG = Json.l(m, "valueG", 0);
            d.renameMs = Json.l(m, "renameMs", 0); d.divTotal = Json.l(m, "divTotal", 0); d.dividendPct = Json.d(m, "dividendPct", 0);
            return d;
        }
    }

    /** ローソク足: 始値・高値・安値・終値・出来高。 */
    public static final class Candle {
        public long t, o, h, l, c, v;
        List<Object> toList() { return new ArrayList<>(Arrays.asList(t, o, h, l, c, v)); }
        static Candle from(List<?> a) {
            Candle k = new Candle();
            k.t = ((Number) a.get(0)).longValue(); k.o = ((Number) a.get(1)).longValue(); k.h = ((Number) a.get(2)).longValue();
            k.l = ((Number) a.get(3)).longValue(); k.c = ((Number) a.get(4)).longValue(); k.v = ((Number) a.get(5)).longValue();
            return k;
        }
    }

    /** 売買の結果。 */
    public static final class Res {
        public final boolean ok; public final String message; public final long qty, price, fee, total, pl;
        Res(boolean ok, String message, long qty, long price, long fee, long total, long pl) { this.ok = ok; this.message = message; this.qty = qty; this.price = price; this.fee = fee; this.total = total; this.pl = pl; }
        static Res fail(String m) { return new Res(false, m, 0, 0, 0, 0, 0); }
    }

    private final Store store;
    private final Economy eco;
    private final Random rnd;
    private final Map<String, Def> defs = new LinkedHashMap<>();
    private boolean loaded;

    public Stocks(Store store, Economy eco) { this(store, eco, new Random()); }
    public Stocks(Store store, Economy eco, Random rnd) { this.store = store; this.eco = eco; this.rnd = rnd; }

    public static boolean enabled() { return TradeSettings.l("stock.enabled") != 0; }

    // ------------------------------------------------------------------ 読み込み・一覧

    public synchronized void load(long now) {
        defs.clear(); candleCache.clear();
        for (String id : store.ids(NS_DEFS)) {
            Map<String, Object> m = store.getMap(NS_DEFS, id);
            if (m != null) { Def d = Def.from(m); if (!d.id.isEmpty()) defs.put(d.id, d); }
        }
        loaded = true;
        for (Def d : defs.values()) if (d.nextMs <= 0) { d.nextMs = now + d.intervalMin * 60_000L; save(d); }
    }

    private void ensure() { if (!loaded) load(System.currentTimeMillis()); }

    public synchronized List<Def> list() { ensure(); return new ArrayList<>(defs.values()); }
    public synchronized Def get(String id) { ensure(); return id == null ? null : defs.get(id); }

    private void save(Def d) { store.putMap(NS_DEFS, d.id, d.toMap()); }

    // ------------------------------------------------------------------ 銘柄の作成・変更

    private static String clean(String s, int max) {
        if (s == null) return "";
        String t = s.replaceAll("[\\p{Cntrl}<>\"]", "").trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private String newCode(String want) {
        String c = want == null ? "" : want.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (c.length() > 6) c = c.substring(0, 6);
        if (c.length() < 2) c = "";
        Set<String> used = new HashSet<>();
        for (Def d : defs.values()) used.add(d.code);
        if (!c.isEmpty() && !used.contains(c)) return c;
        for (int i = 0; i < 1000; i++) {
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < 4; k++) sb.append((char) ('A' + rnd.nextInt(26)));
            if (!used.contains(sb.toString())) return sb.toString();
        }
        return "S" + System.nanoTime() % 100000;
    }

    /**
     * 銘柄を作る、または直す(id が空なら新規)。入力の確認も行い、問題があれば例外(IllegalArgumentException)で理由を返す。
     * 新規のときは過去のローソク足を {@code backfill} 本つくって、グラフが空にならないようにする。
     */
    public synchronized Def save(Map<String, Object> in, long now) {
        ensure();
        String id = Json.str(in, "id", "");
        Def old = id.isEmpty() ? null : defs.get(id);
        if (!id.isEmpty() && old == null) throw new IllegalArgumentException("その銘柄はありません");
        Def d = old != null ? old : new Def();
        String name = clean(Json.str(in, "name", old == null ? "" : old.name), 24);
        if (name.isEmpty()) throw new IllegalArgumentException("銘柄の名前を入れてください");
        for (Def o : defs.values()) if (o != old && o.name.equals(name)) throw new IllegalArgumentException("同じ名前の銘柄があります");
        long min = Json.l(in, "min", old == null ? 100 : old.min), max = Json.l(in, "max", old == null ? 10000 : old.max);
        if (min < 1) throw new IllegalArgumentException("最低値は1G以上にしてください");
        if (max <= min) throw new IllegalArgumentException("最大値は最低値より大きくしてください");
        if (max > 1_000_000_000_000L) throw new IllegalArgumentException("最大値が大きすぎます");
        long price = Json.l(in, "price", old == null ? (min + max) / 2 : old.price);
        price = Math.max(min, Math.min(max, price));
        int iv = Json.i(in, "intervalMin", old == null ? 60 : old.intervalMin);
        if (iv < 1 || iv > 10080) throw new IllegalArgumentException("値段が動く間隔は1〜10080分にしてください");
        long ma = Json.l(in, "moveAbs", old == null ? Math.max(1, (max - min) / 50) : old.moveAbs);
        double mp = Json.d(in, "movePct", old == null ? 5 : old.movePct);
        if (ma < 0 || mp < 0 || mp > 90) throw new IllegalArgumentException("動きの大きさが正しくありません(定率は0〜90%)");
        Kind kind = Json.en(in, "kind", Kind.class, old == null ? Kind.BOTH : old.kind);
        if (kind == Kind.ABS && ma <= 0) throw new IllegalArgumentException("定額の動きは1G以上にしてください");
        if (kind == Kind.PCT && mp <= 0) throw new IllegalArgumentException("定率の動きは0より大きくしてください");
        if (kind == Kind.BOTH && ma <= 0 && mp <= 0) throw new IllegalArgumentException("動きの大きさを決めてください");
        d.name = name;
        d.desc = clean(Json.str(in, "desc", old == null ? "" : old.desc), 200);
        d.sector = clean(Json.str(in, "sector", old == null ? "" : old.sector), 16);
        d.min = min; d.max = max; d.price = price; d.intervalMin = iv; d.kind = kind; d.moveAbs = ma; d.movePct = mp;
        d.upBias = Math.max(0, Math.min(100, Json.d(in, "upBias", old == null ? 50 : old.upBias)));
        d.pull = Math.max(0, Math.min(1, Json.d(in, "pull", old == null ? 0.15 : old.pull)));
        d.spikePct = Math.max(0, Math.min(50, Json.d(in, "spikePct", old == null ? 2 : old.spikePct)));
        d.enabled = Json.b(in, "enabled", old == null || old.enabled);
        if (old == null) {
            if (defs.size() >= 60) throw new IllegalArgumentException("銘柄は60個までです");
            d.id = "s" + Long.toString(now, 36) + Integer.toString(rnd.nextInt(1296), 36);
            d.code = newCode(Json.str(in, "code", ""));
            d.createdMs = now; d.nextMs = now + iv * 60_000L;
            defs.put(d.id, d);
            save(d);
            backfill(d, Math.max(0, Math.min(500, Json.i(in, "backfill", TradeSettings.i("stock.backfill")))), now);
        } else {
            String want = Json.str(in, "code", old.code).toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
            if (!want.isEmpty() && !want.equals(old.code) && want.length() >= 2 && want.length() <= 6) {
                boolean dup = false; for (Def o : defs.values()) if (o != old && o.code.equals(want)) dup = true;
                if (dup) throw new IllegalArgumentException("同じコードの銘柄があります");
                d.code = want;
            }
            if (old.nextMs > now + iv * 60_000L) d.nextMs = now + iv * 60_000L;   // 間隔を短くしたときは、すぐ反映
            save(d);
        }
        return d;
    }

    /** 銘柄を消す。持っている人には、そのときの値段で買い取って返金する(手数料なし)。返金した件数を返す。 */
    public synchronized int delete(String id) {
        ensure();
        Def d = defs.remove(id);
        if (d == null) return -1;
        int n = 0;
        for (String uuid : store.ids(NS_HOLD)) {
            Map<String, Object> m = store.getMap(NS_HOLD, uuid);
            if (m == null || !(m.get(id) instanceof Map)) continue;
            Map<String, Object> h = Json.obj(m, id);
            long q = Json.l(h, "qty", 0);
            if (q > 0) { eco.deposit(uuid, Money.mul(q, d.price)); n++; }
            m.remove(id);
            if (m.isEmpty()) store.delete(NS_HOLD, uuid); else store.putMap(NS_HOLD, uuid, m);
        }
        store.delete(NS_DEFS, id); store.delete(NS_CANDLES, id); store.delete(NS_TAPE, id); store.delete(NS_HOLDERS, id); candleCache.remove(id);
        return n;
    }

    // ------------------------------------------------------------------ 値段の動き

    /** 次の値段(最低値・最大値の範囲に必ず収める)。 */
    long nextPrice(Def d, long from) {
        if (d.isCompany()) return companyPrice(d, from);
        double mid = (d.min + d.max) / 2.0, half = Math.max(1.0, (d.max - d.min) / 2.0);
        double up = d.upBias / 100.0 + d.pull * (mid - from) / half * 0.5;      // 端に近いほど真ん中へ戻りやすい
        up = Math.max(0.05, Math.min(0.95, up));
        boolean goUp = rnd.nextDouble() < up;
        boolean pct = d.kind == Kind.PCT || (d.kind == Kind.BOTH && (d.moveAbs <= 0 || (d.movePct > 0 && rnd.nextBoolean())));
        double mag = pct ? from * d.movePct / 100.0 : d.moveAbs;
        double f = 0.15 + 0.85 * rnd.nextDouble();                               // 毎回ちょうど上限の動きにならないように
        if (d.spikePct > 0 && rnd.nextDouble() * 100 < d.spikePct) f = 1.0 + 2.0 * rnd.nextDouble();   // たまに急騰・急落(最大3倍)
        long step = Math.max(1, Math.round(mag * f));
        long p = goUp ? from + step : from - step;
        return Math.max(d.min, Math.min(d.max, p));
    }

    private Candle makeCandle(Def d, long t, long open, long close, long vol) {
        Candle k = new Candle();
        k.t = t; k.o = open; k.c = close; k.v = vol;
        long body = Math.abs(close - open);
        long wick = Math.max(1, Math.round((body + Math.max(1, open / 200)) * 0.6 * rnd.nextDouble()));
        long wick2 = Math.max(1, Math.round((body + Math.max(1, open / 200)) * 0.6 * rnd.nextDouble()));
        k.h = Math.min(d.max, Math.max(open, close) + (rnd.nextInt(4) == 0 ? 0 : wick));
        k.l = Math.max(d.min, Math.min(open, close) - (rnd.nextInt(4) == 0 ? 0 : wick2));
        return k;
    }

    private long marketVolume(Def d) {
        return Math.max(1, Math.round((50 + rnd.nextInt(950)) * (1 + 3 * rnd.nextDouble() * rnd.nextDouble())));
    }

    /** ローソク足の控え(銘柄id → 足の並び)。毎回JSONを読み直さないため。書くときは saveCandles が保存と控えの更新を同時に行う。 */
    private final Map<String, List<Candle>> candleCache = new HashMap<>();

    /** 返す並びは控えそのもの。呼び出し側が足す(add)と控えにも入る(保存は saveCandles)。読むだけなら触らないこと。 */
    private List<Candle> candles(String id) {
        List<Candle> c = candleCache.get(id);
        if (c != null) return c;
        Map<String, Object> m = store.getMap(NS_CANDLES, id);
        List<Candle> out = new ArrayList<>();
        if (m != null) for (Object o : Json.list(m, "items")) if (o instanceof List<?> a && a.size() >= 6) out.add(Candle.from(a));
        candleCache.put(id, out);
        return out;
    }

    private void saveCandles(String id, List<Candle> l) {
        int keep = Math.max(50, TradeSettings.i("stock.keepCandles"));
        while (l.size() > keep) l.remove(0);
        List<Object> items = new ArrayList<>();
        for (Candle k : l) items.add(k.toList());
        store.putMap(NS_CANDLES, id, Json.map("items", items));
        candleCache.put(id, l);
    }

    /** 作った時点から過去へ向かって、ローソク足を n 本つくる(最新の終値=いまの値段)。 */
    private void backfill(Def d, int n, long now) {
        if (n <= 0) return;
        long[] p = new long[n + 1];
        p[0] = d.price;
        for (int k = 1; k <= n; k++) p[k] = nextPrice(d, p[k - 1]);
        long iv = d.intervalMin * 60_000L;
        List<Candle> l = new ArrayList<>();
        for (int k = n; k >= 1; k--) l.add(makeCandle(d, now - (long) (k - 1) * iv - iv, p[k], p[k - 1], marketVolume(d)));
        saveCandles(d.id, l);
    }

    /** 1回ぶん動かす(時計を待たずに)。管理画面の「今すぐ動かす」とテストから。 */
    public synchronized long step(String id, long now) {
        ensure();
        Def d = defs.get(id);
        if (d == null) return -1;
        stepOne(d, now);
        d.nextMs = now + d.intervalMin * 60_000L;
        save(d);
        return d.price;
    }

    private void stepOne(Def d, long now) {
        if (d.isCompany()) refreshValue(d);
        List<Candle> l = candles(d.id);
        long open = d.price;
        long close = nextPrice(d, open);
        long vol = marketVolume(d);
        Map<String, Object> pend = store.getMap(NS_TAPE, d.id + ".v");
        if (pend != null) { vol += Json.l(pend, "v", 0); store.delete(NS_TAPE, d.id + ".v"); }
        Candle k = makeCandle(d, now, open, close, vol);
        l.add(k);
        saveCandles(d.id, l);
        d.price = close;
    }

    /** 毎秒呼ぶ。時間が来た銘柄を動かす(長く止まっていたときも、追いつくのは最大 stock.catchup 回まで)。 */
    public synchronized void tick(long now) {
        ensure();
        if (!enabled()) return;
        int cap = Math.max(1, TradeSettings.i("stock.catchup"));
        for (Def d : defs.values()) {
            if (!d.enabled || d.nextMs > now) continue;
            long iv = d.intervalMin * 60_000L;
            int n = 0;
            long t = d.nextMs;
            long behind = (now - t) / iv + 1;
            if (behind > cap) t = now - (long) (cap - 1) * iv;     // 長い停止のあとは、直近の分だけ作る
            while (t <= now && n < cap) { stepOne(d, t); t += iv; n++; }
            d.nextMs = Math.max(t, now + 1000);
            if (d.nextMs - now > iv) d.nextMs = now + iv;
            save(d);
        }
    }

    /** 管理画面から値段を直接決める(最低値・最大値の範囲に収める)。ローソク足も1本足す。 */
    public synchronized long setPrice(String id, long price, long now) {
        ensure();
        Def d = defs.get(id);
        if (d == null) return -1;
        long p = Math.max(d.min, Math.min(d.max, price));
        List<Candle> l = candles(id);
        l.add(makeCandle(d, now, d.price, p, marketVolume(d)));
        saveCandles(id, l);
        d.price = p;
        save(d);
        return p;
    }

    // ------------------------------------------------------------------ 見せるデータ

    public synchronized List<Candle> history(String id, int n, int merge) {
        ensure();
        List<Candle> all = candles(id);
        merge = Math.max(1, merge);
        if (merge > 1) {
            List<Candle> out = new ArrayList<>();
            int start = all.size() % merge;       // 古い側を切り、最新の足がちょうど終わるようにそろえる
            for (int i = start; i + merge <= all.size(); i += merge) {
                Candle a = all.get(i), z = all.get(i + merge - 1), k = new Candle();
                k.t = z.t; k.o = a.o; k.c = z.c; k.h = a.h; k.l = a.l; k.v = 0;
                for (int j = i; j < i + merge; j++) { k.h = Math.max(k.h, all.get(j).h); k.l = Math.min(k.l, all.get(j).l); k.v += all.get(j).v; }
                out.add(k);
            }
            all = out;
        }
        return new ArrayList<>(all.subList(Math.max(0, all.size() - Math.max(1, n)), all.size()));
    }

    /** 1行ぶんの表示(一覧用)。uuid があれば持ち株も付ける。 */
    public synchronized Map<String, Object> row(Def d, String uuid, long now) {
        return row(d, uuid, now, uuid == null ? null : store.getMap(NS_HOLD, uuid));
    }

    /** hold: その人の持ち株(NS_HOLD の1件)。一覧では1回だけ読んで全銘柄に使う。 */
    private Map<String, Object> row(Def d, String uuid, long now, Map<String, Object> hold) {
        List<Candle> l = candles(d.id);
        long prev = l.isEmpty() ? d.price : l.get(l.size() - 1).o;
        long day = now - 86_400_000L, ref = prev;
        for (Candle k : l) if (k.t <= day) ref = k.c;
        List<Object> spark = new ArrayList<>();
        for (int i = Math.max(0, l.size() - 40); i < l.size(); i++) spark.add(l.get(i).c);
        if (spark.isEmpty()) spark.add(d.price);
        long hi = d.price, lo = d.price;
        for (Candle k : l) if (k.t > day) { hi = Math.max(hi, k.h); lo = Math.min(lo, k.l); }
        Map<String, Object> m = Json.map("id", d.id, "code", d.code, "name", d.name, "sector", d.sector, "desc", d.desc, "price", d.price, "prev", prev, "chg", d.price - prev,
                "chgPct", prev > 0 ? Math.round((d.price - prev) * 10000.0 / prev) / 100.0 : 0.0, "ref24", ref, "chg24", d.price - ref,
                "chg24Pct", ref > 0 ? Math.round((d.price - ref) * 10000.0 / ref) / 100.0 : 0.0, "hi24", hi, "lo24", lo, "min", d.min, "max", d.max,
                "intervalMin", (long) d.intervalMin, "enabled", d.enabled, "nextMs", d.nextMs, "spark", spark);
        if (d.isCompany()) m.put("company", Json.map("owner", d.ownerName, "issued", d.issued, "cap", Money.mul(d.issued, d.price), "value", d.valueG, "dividendPct", d.dividendPct, "divTotal", d.divTotal));
        if (uuid != null) m.put("holding", holdingView(hold == null || !(hold.get(d.id) instanceof Map) ? new LinkedHashMap<>() : Json.obj(hold, d.id), d));
        return m;
    }

    private Map<String, Object> holdingView(String uuid, Def d) { return holdingView(holdOf(uuid, d.id), d); }

    private Map<String, Object> holdingView(Map<String, Object> h, Def d) {
        long q = Json.l(h, "qty", 0), cost = Json.l(h, "cost", 0);
        return Json.map("qty", q, "cost", cost, "avg", q > 0 ? Math.round(cost / (double) q) : 0L, "value", Money.mul(q, d.price), "pl", Money.mul(q, d.price) - cost,
                "realized", Json.l(h, "realized", 0), "div", Json.l(h, "div", 0));
    }

    public synchronized Map<String, Object> list(String uuid, long now) {
        ensure();
        List<Object> items = new ArrayList<>();
        Map<String, Object> hold = uuid == null ? null : store.getMap(NS_HOLD, uuid);
        for (Def d : defs.values()) if (d.enabled || uuid == null) items.add(row(d, uuid, now, hold));
        return Json.map("items", items, "now", now, "enabled", enabled(), "feePct", TradeSettings.get("stock.feePct"), "maxOrder", TradeSettings.l("stock.maxOrder"),
                "maxHold", TradeSettings.l("stock.maxHold"), "balance", uuid == null ? 0L : eco.balance(uuid));
    }

    public synchronized Map<String, Object> detail(String id, String uuid, int n, int merge, long now) {
        Def d = get(id);
        if (d == null) return null;
        List<Object> cs = new ArrayList<>();
        for (Candle k : history(id, n, merge)) cs.add(k.toList());
        Map<String, Object> m = row(d, uuid, now);
        m.put("candles", cs);
        m.put("tape", tape(id, 20));
        m.put("now", now);
        m.put("feePct", TradeSettings.get("stock.feePct"));
        m.put("maxOrder", TradeSettings.l("stock.maxOrder"));
        m.put("maxHold", TradeSettings.l("stock.maxHold"));
        if (uuid != null) m.put("balance", eco.balance(uuid));
        return m;
    }

    // ------------------------------------------------------------------ 売買

    private Map<String, Object> holdOf(String uuid, String stockId) {
        Map<String, Object> m = store.getMap(NS_HOLD, uuid);
        if (m == null || !(m.get(stockId) instanceof Map)) return new LinkedHashMap<>();
        return Json.obj(m, stockId);
    }

    private void putHold(String uuid, String stockId, Map<String, Object> h) {
        Map<String, Object> m = store.getMap(NS_HOLD, uuid);
        if (m == null) m = new LinkedHashMap<>();
        if (Json.l(h, "qty", 0) <= 0 && Json.l(h, "realized", 0) == 0 && Json.l(h, "div", 0) == 0) m.remove(stockId); else m.put(stockId, h);
        if (m.isEmpty()) store.delete(NS_HOLD, uuid); else store.putMap(NS_HOLD, uuid, m);
        Def d = defs.get(stockId);
        if (d != null && d.isCompany()) {   // 配当を配るための「この株を持っている人」の控え
            Map<String, Object> hd = store.getMap(NS_HOLDERS, stockId);
            if (hd == null) hd = new LinkedHashMap<>();
            long q = Json.l(h, "qty", 0);
            if (q > 0) hd.put(uuid, q); else hd.remove(uuid);
            store.putMap(NS_HOLDERS, stockId, hd);
        }
    }

    private static long fee(long gross) {
        double pct = TradeSettings.get("stock.feePct");
        return pct <= 0 ? 0 : Math.max(1, (long) Math.ceil(gross * pct / 100.0));
    }

    /** 見積り: 買う/売るといくらか。 */
    public synchronized Map<String, Object> quote(String id, boolean buy, long qty) {
        Def d = get(id);
        if (d == null || qty <= 0) return Json.map("ok", false);
        long gross = Money.mul(qty, d.price), f = fee(gross);
        return Json.map("ok", true, "price", d.price, "gross", gross, "fee", f, "total", buy ? gross + f : gross - f);
    }

    public synchronized Res buy(String uuid, String name, String id, long qty, long now) {
        ensure();
        if (!enabled()) return Res.fail("いま株の売買は止まっています");
        Def d = defs.get(id);
        if (d == null || !d.enabled) return Res.fail("その銘柄は売買できません");
        if (qty <= 0) return Res.fail("株数は1以上にしてください");
        if (d.isCompany() && d.ownerUuid.equals(uuid) && TradeSettings.i("list.ownerTrade") == 0) return Res.fail("自分の会社の株は売り買いできません");
        long maxOrder = TradeSettings.l("stock.maxOrder"), maxHold = TradeSettings.l("stock.maxHold");
        if (qty > maxOrder) return Res.fail("1回に買えるのは" + maxOrder + "株までです");
        Map<String, Object> h = holdOf(uuid, id);
        long have = Json.l(h, "qty", 0);
        if (have + qty > maxHold) return Res.fail("1銘柄で持てるのは" + maxHold + "株までです(いま" + have + "株)");
        long gross = Money.mul(qty, d.price), f = fee(gross), total = gross + f;
        if (!eco.withdraw(uuid, total)) return Res.fail("お金が足りません(必要 " + Money.fmt(total) + ")");
        h.put("qty", have + qty);
        h.put("cost", Json.l(h, "cost", 0) + total);
        h.put("firstMs", Json.l(h, "firstMs", now));
        putHold(uuid, id, h);
        noteTrade(d, name, true, qty, now);
        return new Res(true, d.name + " を" + qty + "株 買いました(" + Money.fmt(d.price) + "×" + qty + "+手数料" + Money.fmt(f) + ")", qty, d.price, f, total, 0);
    }

    public synchronized Res sell(String uuid, String name, String id, long qty, long now) {
        ensure();
        if (!enabled()) return Res.fail("いま株の売買は止まっています");
        Def d = defs.get(id);
        if (d == null) return Res.fail("その銘柄は売買できません");
        if (qty <= 0) return Res.fail("株数は1以上にしてください");
        if (d.isCompany() && d.ownerUuid.equals(uuid) && TradeSettings.i("list.ownerTrade") == 0) return Res.fail("自分の会社の株は売り買いできません");
        Map<String, Object> h = holdOf(uuid, id);
        long have = Json.l(h, "qty", 0);
        if (have <= 0) return Res.fail("その株は持っていません");
        if (qty > have) return Res.fail("持っているのは" + have + "株です");
        long gross = Money.mul(qty, d.price), f = fee(gross), get = Math.max(0, gross - f);
        long cost = Json.l(h, "cost", 0);
        long costPart = qty == have ? cost : Math.round(cost * (qty / (double) have));
        long pl = get - costPart;
        eco.deposit(uuid, get);
        h.put("qty", have - qty);
        h.put("cost", Math.max(0, cost - costPart));
        h.put("realized", Json.l(h, "realized", 0) + pl);
        putHold(uuid, id, h);
        noteTrade(d, name, false, qty, now);
        return new Res(true, d.name + " を" + qty + "株 売りました(" + Money.fmt(d.price) + "×" + qty + "-手数料" + Money.fmt(f) + ")", qty, d.price, f, get, pl);
    }

    /** 持ち株の一覧と損益。 */
    public synchronized Map<String, Object> portfolio(String uuid, long now) {
        ensure();
        List<Object> items = new ArrayList<>();
        long value = 0, cost = 0, realized = 0;
        Map<String, Object> m = store.getMap(NS_HOLD, uuid);
        if (m != null) for (String id : m.keySet()) {
            Def d = defs.get(id);
            Map<String, Object> h = Json.obj(m, id);
            realized += Json.l(h, "realized", 0);
            if (d == null || Json.l(h, "qty", 0) <= 0) continue;
            Map<String, Object> hv = holdingView(uuid, d);
            hv.put("id", d.id); hv.put("code", d.code); hv.put("name", d.name); hv.put("price", d.price);
            items.add(hv);
            value += Json.l(hv, "value", 0); cost += Json.l(hv, "cost", 0);
        }
        return Json.map("items", items, "value", value, "cost", cost, "pl", value - cost, "realized", realized, "balance", eco.balance(uuid), "now", now);
    }

    // ------------------------------------------------------------------ 売買の記録(ティッカー)

    private void noteTrade(Def d, String name, boolean buy, long qty, long now) {
        Map<String, Object> t = store.getMap(NS_TAPE, d.id);
        List<Object> l = t == null ? new ArrayList<>() : new ArrayList<>(Json.list(t, "items"));
        l.add(0, Json.map("t", now, "who", clean(name, 16), "side", buy ? "B" : "S", "qty", qty, "price", d.price));
        while (l.size() > 40) l.remove(l.size() - 1);
        store.putMap(NS_TAPE, d.id, Json.map("items", l));
        Map<String, Object> pend = store.getMap(NS_TAPE, d.id + ".v");
        store.putMap(NS_TAPE, d.id + ".v", Json.map("v", (pend == null ? 0 : Json.l(pend, "v", 0)) + qty));
    }

    public synchronized List<Object> tape(String id, int limit) {
        Map<String, Object> t = store.getMap(NS_TAPE, id);
        if (t == null) return new ArrayList<>();
        List<Object> l = Json.list(t, "items");
        return new ArrayList<>(l.subList(0, Math.min(limit, l.size())));
    }

    // ------------------------------------------------------------------ 上場(牧場・馬主の株式会社)

    public static final String SECTOR_CO = "上場企業";

    /** オーナーUUID → {評価額, 所有馬の数, 賞金の合計, 勝ち数, G1勝ち数}。TradeHub が入れる(入っていなければ基礎価値だけ)。 */
    public volatile java.util.function.Function<String, long[]> valuer;

    private long[] valueOf(String ownerUuid) {
        java.util.function.Function<String, long[]> f = valuer;
        long[] v = f == null ? null : f.apply(ownerUuid);
        if (v == null || v.length < 5) v = new long[]{TradeSettings.l("list.baseValue"), 0, 0, 0, 0};
        return v;
    }

    private void refreshValue(Def d) { d.valueG = Math.max(0, valueOf(d.ownerUuid)[0]); }

    /** 会社の株価: 評価額÷発行株数へ少しずつ近づき、ゆらぎも少し。1回の動きは list.maxMovePct% まで。 */
    private long companyPrice(Def d, long from) {
        long issued = Math.max(1, d.issued);
        double target = Math.max(d.min, Math.min(d.max, d.valueG / (double) issued));
        double follow = Math.max(0, Math.min(1, TradeSettings.get("list.follow")));
        double noise = TradeSettings.get("list.noisePct") / 100.0, cap = Math.max(0.001, TradeSettings.get("list.maxMovePct") / 100.0);
        double p = from + (target - from) * follow + from * noise * (rnd.nextDouble() * 2 - 1);
        p = Math.max(from * (1 - cap), Math.min(from * (1 + cap), p));
        return Math.max(d.min, Math.min(d.max, Math.round(p)));
    }

    public synchronized Def companyOf(String ownerUuid) {
        ensure();
        if (ownerUuid == null || ownerUuid.isEmpty()) return null;
        for (Def d : defs.values()) if (d.isCompany() && d.ownerUuid.equals(ownerUuid)) return d;
        return null;
    }

    private static String cleanCode(String s) {
        String c = s == null ? "" : s.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        return c;
    }

    private void checkNameCode(Def self, String name, String code) {
        if (name.isEmpty()) throw new IllegalArgumentException("会社の名前を入れてください");
        if (code.length() < 2 || code.length() > 6) throw new IllegalArgumentException("コードは英大文字と数字で2〜6文字にしてください(例: SAKR)");
        for (Def o : defs.values()) {
            if (o == self) continue;
            if (o.name.equals(name)) throw new IllegalArgumentException("同じ名前の銘柄があります");
            if (o.code.equals(code)) throw new IllegalArgumentException("そのコードはもう使われています");
        }
    }

    /** 会社を上場する。入力: name, code, desc, dividendPct。問題があれば IllegalArgumentException で理由を返す。 */
    public synchronized Def listCompany(String uuid, String ownerName, Map<String, Object> in, long now) {
        ensure();
        if (TradeSettings.i("list.enabled") == 0) throw new IllegalArgumentException("いま新しい上場は受け付けていません");
        if (companyOf(uuid) != null) throw new IllegalArgumentException("もう上場しています(1人1社まで)");
        int companies = 0;
        for (Def o : defs.values()) if (o.isCompany()) companies++;
        if (companies >= TradeSettings.i("list.maxCompanies")) throw new IllegalArgumentException("上場できる会社の数がいっぱいです");
        String name = clean(Json.str(in, "name", ""), 24), code = cleanCode(Json.str(in, "code", ""));
        checkNameCode(null, name, code);
        long[] v = valueOf(uuid);
        long needHorses = TradeSettings.l("list.minHorses"), needWins = TradeSettings.l("list.minWins");
        if (v[1] < needHorses) throw new IllegalArgumentException("上場には、馬を" + needHorses + "頭以上持っている必要があります(いま" + v[1] + "頭)");
        if (v[3] < needWins) throw new IllegalArgumentException("上場には、通算" + needWins + "勝以上が必要です(いま" + v[3] + "勝)");
        double div = Math.max(0, Math.min(TradeSettings.get("list.dividendMax"), Json.d(in, "dividendPct", 0)));
        long fee = TradeSettings.l("list.fee");
        if (fee > 0 && !eco.withdraw(uuid, fee)) throw new IllegalArgumentException("上場手数料が足りません(必要 " + Money.fmt(fee) + ")");
        Def d = new Def();
        d.id = "c" + Long.toString(now, 36) + Integer.toString(rnd.nextInt(1296), 36);
        d.code = code; d.name = name; d.desc = clean(Json.str(in, "desc", ""), 200); d.sector = SECTOR_CO;
        d.ownerUuid = uuid; d.ownerName = clean(ownerName, 16); d.issued = Math.max(1, TradeSettings.l("list.shares")); d.dividendPct = div;
        d.min = 1; d.max = Money.MAX_PRICE; d.kind = Kind.PCT; d.movePct = TradeSettings.get("list.maxMovePct");
        d.intervalMin = Math.max(1, TradeSettings.i("list.intervalMin"));
        refreshValue(d);
        d.price = Math.max(d.min, Math.min(d.max, Math.round(d.valueG / (double) d.issued)));
        d.createdMs = now; d.renameMs = now; d.nextMs = now + d.intervalMin * 60_000L;
        defs.put(d.id, d);
        save(d);
        backfill(d, Math.max(0, Math.min(500, TradeSettings.i("stock.backfill"))), now);
        return d;
    }

    /** 会社の名前・コード・説明・配当率を変える。名前とコードは list.renameHours 時間に1回まで。 */
    public synchronized Def updateCompany(String uuid, Map<String, Object> in, long now) {
        ensure();
        Def d = companyOf(uuid);
        if (d == null) throw new IllegalArgumentException("上場していません");
        String name = in.containsKey("name") ? clean(Json.str(in, "name", ""), 24) : d.name;
        String code = in.containsKey("code") ? cleanCode(Json.str(in, "code", "")) : d.code;
        boolean idChange = !name.equals(d.name) || !code.equals(d.code);
        if (idChange) {
            checkNameCode(d, name, code);
            long wait = TradeSettings.l("list.renameHours") * 3600_000L - (now - d.renameMs);
            if (wait > 0) throw new IllegalArgumentException("名前とコードを変えられるのは、あと" + (wait / 3600_000L) + "時間" + ((wait / 60_000L) % 60) + "分後からです");
            d.name = name; d.code = code; d.renameMs = now;
        }
        if (in.containsKey("desc")) d.desc = clean(Json.str(in, "desc", ""), 200);
        if (in.containsKey("dividendPct")) d.dividendPct = Math.max(0, Math.min(TradeSettings.get("list.dividendMax"), Json.d(in, "dividendPct", d.dividendPct)));
        if (in.containsKey("ownerName")) d.ownerName = clean(Json.str(in, "ownerName", d.ownerName), 16);
        save(d);
        return d;
    }

    /** 上場をやめる。株を持っている人には、そのときの値段で買い取って返金する。返金した人数(上場していなければ-1)。 */
    public synchronized int delistCompany(String uuid) {
        Def d = companyOf(uuid);
        return d == null ? -1 : delete(d.id);
    }

    /** 評価額の中身(画面の説明用)。 */
    public synchronized Map<String, Object> companyView(String uuid, long now) {
        ensure();
        long[] v = valueOf(uuid);
        Def d = companyOf(uuid);
        Map<String, Object> m = Json.map("listed", d != null, "enabled", TradeSettings.i("list.enabled") != 0, "fee", TradeSettings.l("list.fee"), "shares", TradeSettings.l("list.shares"),
                "minHorses", TradeSettings.l("list.minHorses"), "minWins", TradeSettings.l("list.minWins"), "dividendMax", TradeSettings.get("list.dividendMax"),
                "renameHours", TradeSettings.l("list.renameHours"), "balance", eco.balance(uuid),
                "value", Json.map("total", v[0], "horses", v[1], "earnings", v[2], "wins", v[3], "g1", v[4], "base", TradeSettings.l("list.baseValue"),
                        "horseValue", TradeSettings.l("list.horseValue"), "earnMult", TradeSettings.get("list.earnMult"), "winValue", TradeSettings.l("list.winValue"), "g1Value", TradeSettings.l("list.g1Value")),
                "estPrice", Math.max(1, Math.round(v[0] / (double) Math.max(1, TradeSettings.l("list.shares")))));
        if (d != null) {
            m.put("stock", row(d, uuid, now));
            m.put("renameWaitMs", Math.max(0, TradeSettings.l("list.renameHours") * 3600_000L - (now - d.renameMs)));
            long holders = 0, shares = 0;
            Map<String, Object> hd = store.getMap(NS_HOLDERS, d.id);
            if (hd != null) for (Object o : hd.values()) { holders++; shares += ((Number) o).longValue(); }
            m.put("holders", holders); m.put("heldShares", shares);
        }
        return m;
    }

    /** オーナーが賞金を受け取ったとき、会社の配当率ぶんを、株主へ株数に応じて配る(オーナーの財布から出る)。配った合計。 */
    public synchronized long dividend(String ownerUuid, long prize, long now) {
        if (prize <= 0 || !enabled()) return 0;
        Def d = companyOf(ownerUuid);
        if (d == null || d.dividendPct <= 0 || !d.enabled) return 0;
        long pool = (long) Math.floor(prize * d.dividendPct / 100.0);
        Map<String, Object> hd = store.getMap(NS_HOLDERS, d.id);
        if (pool <= 0 || hd == null || hd.isEmpty()) return 0;
        long total = 0;
        for (Object o : hd.values()) total += ((Number) o).longValue();
        if (total <= 0 || !eco.withdraw(ownerUuid, pool)) return 0;
        long paid = 0;
        for (Map.Entry<String, Object> e : hd.entrySet()) {
            long q = ((Number) e.getValue()).longValue();
            long s = (long) Math.floor((double) pool * q / total);
            if (s <= 0) continue;
            eco.deposit(e.getKey(), s); paid += s;
            Map<String, Object> h = holdOf(e.getKey(), d.id);
            h.put("div", Json.l(h, "div", 0) + s);
            putHold(e.getKey(), d.id, h);
            Notices.add(store, e.getKey(), "info", "💴 " + d.name + "(" + d.code + ") から配当 +" + Money.fmt(s) + "(" + q + "株)", now);
        }
        if (pool > paid) eco.deposit(ownerUuid, pool - paid);   // 端数は持ち主に戻す
        d.divTotal += paid;
        save(d);
        return paid;
    }

    // ------------------------------------------------------------------ 見本の銘柄

    /** 最初の1回だけ、見本の銘柄を作る(管理画面で自由に直せる・消せる)。 */
    public synchronized int seedDefaults(long now) {
        ensure();
        if (store.getMap(Store.NS_META, SEEDED) != null) return 0;
        store.putMap(Store.NS_META, SEEDED, Json.map("done", true));
        if (!defs.isEmpty()) return 0;
        Object[][] v = {
                // 名前, コード, 業種, 説明, 現在値, 最低, 最大, 間隔(分), 動き, 定額G, 定率%, 上昇確率
                {"ターフホールディングス", "TURF", "競馬", "競馬場の運営と放映権を束ねる、市場の看板銘柄。", 12000, 6000, 30000, 60, "BOTH", 100, 3.0, 50},
                {"ブルームーン牧場", "BMFM", "牧場", "生産牧場グループ。セールの結果で値が動きやすい。", 4800, 2000, 12000, 60, "ABS", 100, 0, 52},
                {"サイバー厩舎テック", "CYBR", "技術", "データ解析で厩舎を支える新興企業。値動きは激しめ。", 25000, 8000, 80000, 30, "PCT", 0, 6.0, 50},
                {"ゴールドラッシュ飼料", "FEED", "飼料", "エサ代の相場とともに動く、堅実な銘柄。", 900, 300, 3000, 60, "ABS", 30, 0, 50},
                {"ダービーエンタメ", "DERB", "娯楽", "大レースの週にだけ盛り上がる、お祭り銘柄。", 8000, 3000, 40000, 120, "PCT", 0, 10.0, 48},
                {"ネオ蹄鉄工業", "SHOE", "工業", "蹄鉄と馬具のメーカー。動きはゆっくり。", 3300, 1500, 9000, 60, "BOTH", 100, 2.0, 51}};
        int n = 0;
        for (Object[] x : v) {
            Map<String, Object> in = Json.map("name", x[0], "code", x[1], "sector", x[2], "desc", x[3], "price", ((Number) x[4]).longValue(), "min", ((Number) x[5]).longValue(),
                    "max", ((Number) x[6]).longValue(), "intervalMin", ((Number) x[7]).longValue(), "kind", x[8], "moveAbs", ((Number) x[9]).longValue(),
                    "movePct", ((Number) x[10]).doubleValue(), "upBias", ((Number) x[11]).doubleValue());
            try { save(in, now); n++; } catch (IllegalArgumentException e) { /* 同名があれば飛ばす */ }
        }
        return n;
    }
}
