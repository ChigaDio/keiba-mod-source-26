package com.keiba.core;

import java.util.*;

/**
 * スポーツ紙の編集部(特集記事の担当)。出来事(セール・売買)と時刻(毎日・毎週・ピックアップ)で、DeskTemplates の型から記事を作る。
 *   セリ(sale) …… 出品馬が決まったとき(lineup)/ 1頭が落札されたとき(hammer・リアルタイム)/ セールが終わったとき(end)
 *   売買(market) …… 売りに出されたとき(listed)/ 買われたとき(bought)
 *   定期ニュース(news) …… 毎日(daily)・毎週(weekly)の「競馬界まとめ」
 *   ピックアップ(pickup) …… 競走馬(horse)・馬主(owner)・生産牧場(farm)を順番に取り上げる
 * 同じ出来事・同じ時刻なら同じ記事になる(乱数は出来事から決める)。馬の能力値は書かない。
 */
public final class Desk {
    private final GameData data;
    /** セール会場の情報(TradeHub が結ぶ)。 */
    public volatile Sales sales;
    private boolean loaded;
    private long lastPickupMs, dailyDone = -1, weeklyDone = -1, digestSlot = Long.MIN_VALUE;
    private int rot;
    private final Map<String, Integer> hammerCount = new HashMap<>();
    private final Map<String, List<String>> recent = new HashMap<>();

    public Desk(GameData data) { this.data = data; }

    // ------------------------------------------------------------------ 状態の保存

    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(Store.NS_META, "deskState");
        if (m == null) return;
        lastPickupMs = Json.l(m, "lastPickupMs", 0); dailyDone = Json.l(m, "dailyDone", -1); weeklyDone = Json.l(m, "weeklyDone", -1); digestSlot = Json.l(m, "digestSlot", Long.MIN_VALUE); rot = Json.i(m, "rot", 0);
        for (String k : new String[]{"h", "o", "f"}) { List<String> l = new ArrayList<>(); for (Object o : Json.list(m, "recent" + k)) l.add(String.valueOf(o)); recent.put(k, l); }
        Map<String, Object> hc = Json.obj(m, "hammer");
        for (Map.Entry<String, Object> e : hc.entrySet()) hammerCount.put(e.getKey(), ((Number) e.getValue()).intValue());
    }

    private void save() {
        Map<String, Object> hc = new LinkedHashMap<>();
        List<Map.Entry<String, Integer>> es = new ArrayList<>(hammerCount.entrySet());
        for (int i = Math.max(0, es.size() - 40); i < es.size(); i++) hc.put(es.get(i).getKey(), es.get(i).getValue());
        Map<String, Object> m = Json.map("lastPickupMs", lastPickupMs, "dailyDone", dailyDone, "weeklyDone", weeklyDone, "digestSlot", digestSlot, "rot", rot, "hammer", hc);
        for (String k : new String[]{"h", "o", "f"}) m.put("recent" + k, new ArrayList<Object>(recent.getOrDefault(k, List.of())));
        data.store.putMap(Store.NS_META, "deskState", m);
    }

    // ------------------------------------------------------------------ 共通の部品

    /** 会場名を「◯◯セール」の形に整える(テンプレートは {venue} のあとに「セール」を足さない)。 */
    static String saleName(String name) {
        String n = name == null ? "" : name.trim();
        if (n.endsWith("セリ会場") || n.endsWith("セール会場")) n = n.substring(0, n.length() - 2);
        else if (n.endsWith("会場")) n = n.substring(0, n.length() - 2) + "セール";
        if (n.isEmpty() || n.equals("セール") || n.equals("セリ")) return "セール会場";
        return n.endsWith("セール") || n.endsWith("セリ") ? n : n + "セール";
    }

    private static String yen(long v) { return Money.num(v); }

    private static String clock(long ms) {
        long m = Math.floorMod(Math.floorDiv(ms + (long) (TradeSettings.get("board.tzHours") * 3_600_000.0), 60_000L), 1440L);
        return (m / 60) + ":" + String.format("%02d", m % 60);
    }

    private String sexAge(Horse h, long now) { return h.sex.label + Math.max(1, h.raceAge(now, Training.CFG.yearMs)) + "歳"; }

    private static String record(Horse h) { return h.runs <= 0 ? "未出走" : h.runs + "戦" + h.wins + "勝"; }

    private static void put(Map<String, String> s, String k, String v) { if (v != null && !v.isEmpty()) s.put(k, v); }

    /** 型から記事を組み立てる。slots の値がそろわない型は使わない。 */
    Articles.Article build(String setId, Map<String, String> slots, long seed, long now, List<String> ids, List<String> names, List<String> extraBody) {
        DeskTemplates.Set ts = DeskTemplates.of(setId);
        Rng rng = new Rng(seed);
        Set<String> used = new HashSet<>();
        Articles.Article a = new Articles.Article();
        a.kind = ts.kind; a.tag = ts.tag; a.ms = now;
        a.headline = Tpl.pick(ts.head, rng, slots, used);
        if (a.headline == null) return null;
        a.lead = Tpl.pick(ts.lead, rng, slots, used);
        if (a.lead == null) a.lead = "";
        String b1 = Tpl.pick(ts.bodyA, rng, slots, used), b2 = Tpl.pick(ts.bodyB, rng, slots, used), cl = Tpl.pick(ts.close, rng, slots, used);
        if (b1 != null) a.body.add(b1);
        if (extraBody != null) a.body.addAll(extraBody);
        if (b2 != null) a.body.add(b2);
        if (cl != null) a.body.add(cl);
        if (ids != null) for (int i = 0; i < ids.size(); i++) if (!ids.get(i).isEmpty() && !a.horses.contains(ids.get(i))) { a.horses.add(ids.get(i)); a.horseNames.add(names != null && i < names.size() ? names.get(i) : ""); }
        return a;
    }

    private void publish(Articles.Article a) { if (a != null) data.articles.add(a); }

    private long seedOf(String s, long salt) { return Rng.derive(s.hashCode() * 2654435761L, salt).nextLong(); }

    // ------------------------------------------------------------------ セリ

    public void onSale(Sales.Event e, String kind) {
        try {
            long now = System.currentTimeMillis();
            switch (kind) {
                case "receiving": publish(saleLineup(e, e.createdMs > 0 ? Math.max(e.createdMs, now) : now)); break;
                case "lot_end": saleHammer(e, now); break;
                case "done": publish(saleEnd(e, now)); break;
                default: break;
            }
        } catch (RuntimeException ex) { System.err.println("[keiba] セリの記事の作成に失敗: " + ex); }
    }

    /** テスト用: 時刻を指定して作る。 */
    public Articles.Article saleLineup(Sales.Event e, long now) {
        if (e.lots.isEmpty()) return null;
        Map<String, String> s = new HashMap<>();
        s.put("venue", saleName(e.venueName)); s.put("n", String.valueOf(e.lots.size()));
        SaleVenue v = sales == null ? null : sales.venue(e.venueId);
        StringBuilder kinds = new StringBuilder();
        if (v != null) for (CpuOwner.Cat c : v.cats) { if (kinds.length() > 0) kinds.append("・"); kinds.append(c.label); }
        if (kinds.length() > 0) s.put("kind", kinds.toString());
        Sales.Lot top = e.lots.get(0), cheap = e.lots.get(0);
        Set<String> sellers = new HashSet<>();
        for (Sales.Lot l : e.lots) { if (l.reserve > top.reserve) top = l; if (l.reserve < cheap.reserve) cheap = l; sellers.add(l.sellerUuid); }
        Sales.Lot first = e.lots.get(0), last = e.lots.get(e.lots.size() - 1);
        s.put("top", top.horseName); s.put("topP", yen(top.reserve)); s.put("cheap", cheap.horseName); s.put("cheapP", yen(cheap.reserve));
        s.put("first", first.horseName); s.put("last", last.horseName); s.put("lastP", yen(last.reserve));
        s.put("sellers", String.valueOf(sellers.size())); s.put("time", clock(e.startMs));
        List<String> extra = new ArrayList<>();
        StringBuilder sb = new StringBuilder("【出品馬】");
        for (int i = 0; i < Math.min(8, e.lots.size()); i++) {
            Sales.Lot l = e.lots.get(i);
            Horse h = data.horse(l.horseId);
            sb.append(i == 0 ? "" : "\n").append("No.").append(l.no).append(" ").append(l.horseName).append(h == null ? "" : "(" + sexAge(h, now) + ")").append(" 最低価格").append(yen(l.reserve)).append("G");
        }
        if (e.lots.size() > 8) sb.append("\nほか").append(e.lots.size() - 8).append("頭");
        extra.add(sb.toString());
        Articles.Article a = build("sale.lineup", s, seedOf(e.id, 0x5A1E1), now, Arrays.asList(top.horseId, last.horseId, first.horseId), Arrays.asList(top.horseName, last.horseName, first.horseName), extra);
        if (a != null) { a.venue = e.venueName; a.race = e.venueName + "セール"; }
        return a;
    }

    private synchronized void saleHammer(Sales.Event e, long now) {
        load();
        Sales.Lot l = e.lot();
        if (l == null || l.status != Sales.LotStatus.SOLD) return;
        data.boards.bump("sold", 1); data.boards.bump("soldG", l.soldPrice); data.boards.bump("trades", 1); data.boards.bump("tradeG", l.soldPrice);
        int per = TradeSettings.i("news.hammerPerSale");
        int c = hammerCount.getOrDefault(e.id, 0);
        if (c >= per || l.soldPrice < TradeSettings.l("news.hammerMinG")) return;
        hammerCount.put(e.id, c + 1); save();
        publish(saleHammer(e, l, now));
    }

    public Articles.Article saleHammer(Sales.Event e, Sales.Lot l, long now) {
        Horse h = data.horse(l.horseId);
        Map<String, String> s = new HashMap<>();
        s.put("venue", saleName(e.venueName)); s.put("no", String.valueOf(l.no)); s.put("n", String.valueOf(e.lots.size())); s.put("horse", l.horseName);
        s.put("price", yen(l.soldPrice)); put(s, "buyer", l.bidderName); put(s, "seller", l.sellerName); s.put("reserve", yen(l.reserve));
        if (l.bids > 0) s.put("bids", String.valueOf(l.bids));
        if (l.reserve > 0) s.put("pct", String.valueOf(Math.round(l.soldPrice * 100.0 / l.reserve)));
        s.put("rest", String.valueOf(Math.max(0, e.lots.size() - l.no)));
        if (h != null) { put(s, "sireN", h.sireName); put(s, "damN", h.damName); s.put("sexAge", sexAge(h, now)); }
        Articles.Article a = build("sale.hammer", s, seedOf(e.id + "#" + l.no, 0x5A1E2), now, Arrays.asList(l.horseId), Arrays.asList(l.horseName), null);
        if (a != null) { a.venue = e.venueName; a.race = e.venueName + "セール"; }
        return a;
    }

    public Articles.Article saleEnd(Sales.Event e, long now) {
        Map<String, String> s = new HashMap<>();
        int n = e.lots.size(), sold = 0; long total = 0; Sales.Lot top = null;
        for (Sales.Lot l : e.lots) if (l.status == Sales.LotStatus.SOLD) { sold++; total += l.soldPrice; if (top == null || l.soldPrice > top.soldPrice) top = l; }
        s.put("venue", saleName(e.venueName)); s.put("n", String.valueOf(n)); s.put("sold", String.valueOf(sold)); if (n - sold > 0) s.put("unsold", String.valueOf(n - sold));
        s.put("total", yen(total)); s.put("rate", String.valueOf(n == 0 ? 0 : Math.round(sold * 100.0 / n)));
        if (sold > 0) s.put("avg", yen(Math.round(total / (double) sold)));
        if (top != null) { s.put("top", top.horseName); s.put("topP", yen(top.soldPrice)); put(s, "topBuyer", top.bidderName); }
        SaleVenue v = sales == null ? null : sales.venue(e.venueId);
        StringBuilder kinds = new StringBuilder();
        if (v != null) for (CpuOwner.Cat c : v.cats) { if (kinds.length() > 0) kinds.append("・"); kinds.append(c.label); }
        if (kinds.length() > 0) s.put("kind", kinds.toString());
        List<String> extra = new ArrayList<>();
        if (sold > 0) {
            List<Sales.Lot> sl = new ArrayList<>();
            for (Sales.Lot l : e.lots) if (l.status == Sales.LotStatus.SOLD) sl.add(l);
            sl.sort((x, y) -> Long.compare(y.soldPrice, x.soldPrice));
            StringBuilder sb = new StringBuilder("【高額落札】");
            for (int i = 0; i < Math.min(5, sl.size()); i++) sb.append(i == 0 ? "" : "\n").append(i + 1).append(". ").append(sl.get(i).horseName).append(" ").append(yen(sl.get(i).soldPrice)).append("G(").append(sl.get(i).bidderName).append(")");
            extra.add(sb.toString());
        }
        Articles.Article a = build("sale.end", s, seedOf(e.id, 0x5A1E3), now, top == null ? List.of() : Arrays.asList(top.horseId), top == null ? List.of() : Arrays.asList(top.horseName), extra);
        if (a != null) { a.venue = e.venueName; a.race = e.venueName + "セール"; }
        return a;
    }

    // ------------------------------------------------------------------ 売買

    public void onMarket(Market.Listing l, String kind) {
        try {
            long now = System.currentTimeMillis();
            boolean bought = kind.equals("bought");
            if (bought) { data.boards.bump("trades", 1); data.boards.bump("tradeG", l.soldPrice); }
            long price = bought ? l.soldPrice : l.price;
            if (price < TradeSettings.l("news.marketMinG")) return;
            Rng g = Rng.derive(l.id.hashCode() * 31L + (bought ? 1 : 0), 0xDE5C);
            if (!g.chance(TradeSettings.get("news.marketPct") / 100.0)) return;
            publish(market(l, bought, now));
        } catch (RuntimeException ex) { System.err.println("[keiba] 売買の記事の作成に失敗: " + ex); }
    }

    public Articles.Article market(Market.Listing l, boolean bought, long now) {
        Horse h = data.horse(l.horseId);
        if (h == null) return null;
        long price = bought ? l.soldPrice : l.price;
        long fair = 0;
        try { fair = Valuation.horseFair(data, h, l.cat, now); } catch (RuntimeException ignored) { }
        Map<String, String> s = new HashMap<>();
        s.put("horse", l.horseName); put(s, "seller", l.sellerName); if (bought) put(s, "buyer", l.buyerName);
        s.put("price", yen(price)); if (fair > 0) s.put("fair", yen(fair));
        s.put("cat", l.cat.label); s.put("sexAge", sexAge(h, now)); put(s, "sireN", h.sireName); put(s, "damN", h.damName); s.put("record", record(h));
        if (fair > 0) { double r = price / (double) fair; s.put("judge", r < 0.8 ? "割安" : r <= 1.2 ? "相場どおり" : r <= 1.6 ? "やや強気" : "強気の値付け"); }
        if (!bought && l.expiresMs > l.createdMs) s.put("hours", String.valueOf(Math.max(1, Math.round((l.expiresMs - l.createdMs) / 3_600_000.0))));
        return build(bought ? "market.bought" : "market.listed", s, seedOf(l.id, bought ? 0xDE51 : 0xDE50), now, Arrays.asList(l.horseId), Arrays.asList(l.horseName), null);
    }

    // ------------------------------------------------------------------ 時刻で出る記事

    public synchronized void tick(long now) {
        load();
        boolean changed = false;
        long di = Boards.dayIndex(now);
        // 日替わりの特集は「〇〇分ごと」(営業時間の中だけ数える)。次の周期に入ったら1回出す
        long slot = Ops.everyIndex(now, Math.max(1L, TradeSettings.l("news.dailyEveryMin")) * 60_000L,
                Math.max(0L, TradeSettings.l("news.dailyOffsetMin")) * 60_000L, Math.round(TradeSettings.get("board.tzHours") * 3_600_000.0));
        if (slot != digestSlot) {
            digestSlot = slot; dailyDone = di; changed = true;
            publish(digest(false, now));
            if (Boards.weekdayOf(now) == TradeSettings.i("news.weeklyDay") && weeklyDone != di) { weeklyDone = di; publish(digest(true, now)); }
        }
        long pm = TradeSettings.l("news.pickupMin");
        if (pm > 0) {
            if (lastPickupMs == 0) { lastPickupMs = now; changed = true; }
            else if (Ops.elapsed(lastPickupMs, now) >= pm * 60_000L) {
                lastPickupMs = now; changed = true;
                Articles.Article a = null;
                for (int t = 0; t < 3 && a == null; t++) { int k = rot++ % 3; a = k == 0 ? pickupHorse(now) : k == 1 ? pickupOwner(now) : pickupFarm(now); }
                publish(a);
            }
        }
        if (changed) save();
    }

    /** 毎日・毎週のまとめ。レースも売買もまったく無かった日は書かない。 */
    public Articles.Article digest(boolean weekly, long now) {
        String per = weekly ? "weekly" : "daily";
        Boards b = data.boards;
        long races = b.stat(per, "races", now), trades = b.stat(per, "trades", now);
        if (races <= 0 && trades <= 0) return null;
        Map<String, String> s = new HashMap<>();
        long di = Boards.dayIndex(now);
        s.put("date", weekly ? Boards.weekLabel(Math.floorDiv(di + 3, 7L)) : Boards.dayLabel(di));
        if (races > 0) s.put("races", String.valueOf(races));
        long g1 = b.stat(per, "g1", now);
        if (g1 > 0) {
            s.put("g1", String.valueOf(g1));
            StringBuilder sb = new StringBuilder();
            for (String n : b.notes(per, "g1w", now)) { int i = n.indexOf(':'); sb.append(sb.length() > 0 ? "、" : "").append(n.substring(0, i)).append("は").append(n.substring(i + 1)); }
            if (sb.length() > 0) s.put("g1w", sb + "が制しました。");
        }
        List<String> ids = new ArrayList<>(), names = new ArrayList<>();
        List<Map<String, Object>> ow = b.top("owner", per, 1, now), ho = b.top("horse", per, 1, now), fm = b.top("farm", per, 1, now), fl = b.top("foal", per, 1, now);
        if (!ow.isEmpty()) { s.put("topOwner", Json.str(ow.get(0), "name", "")); s.put("topOwnerE", yen(Json.l(ow.get(0), "value", 0))); }
        if (!ho.isEmpty()) { s.put("topHorse", Json.str(ho.get(0), "name", "")); s.put("topHorseE", yen(Json.l(ho.get(0), "value", 0))); ids.add(Json.str(ho.get(0), "horseId", "")); names.add(Json.str(ho.get(0), "name", "")); }
        if (!fm.isEmpty()) s.put("topFarm", Json.str(fm.get(0), "name", ""));
        if (!fl.isEmpty()) { s.put("foal", Json.str(fl.get(0), "name", "")); s.put("foalP", yen(Json.l(fl.get(0), "value", 0))); ids.add(Json.str(fl.get(0), "horseId", "")); names.add(Json.str(fl.get(0), "name", "")); }
        String sire = ""; long sv = -1;
        for (String sx : new String[]{"colt", "filly"}) {
            List<Map<String, Object>> r = b.view("sire", per, 0, 0, sx, now).get("rows") instanceof List ? castRows(b.view("sire", per, 0, 0, sx, now)) : List.of();
            if (!r.isEmpty() && Json.l(r.get(0), "value", 0) > sv) { sv = Json.l(r.get(0), "value", 0); sire = Json.str(r.get(0), "name", ""); }
        }
        put(s, "topSire", sire);
        long sold = b.stat(per, "sold", now), soldG = b.stat(per, "soldG", now), rivals = b.stat(per, "rivals", now), tradeG = b.stat(per, "tradeG", now);
        if (sold > 0) { s.put("sold", String.valueOf(sold)); s.put("soldG", yen(soldG)); }
        if (trades > 0) { s.put("trades", String.valueOf(trades)); s.put("tradeG", yen(tradeG)); }
        if (rivals > 0) s.put("rivals", String.valueOf(rivals));
        // 表(馬主・競走馬の上位3つ)を本文の1ブロックとして添える
        List<String> extra = new ArrayList<>();
        StringBuilder sb = new StringBuilder("【" + (weekly ? "今週" : "きょう") + "の馬主ランキング】");
        List<Map<String, Object>> top3 = b.top("owner", per, 3, now);
        for (int i = 0; i < top3.size(); i++) sb.append("\n").append(i + 1).append("位 ").append(Json.str(top3.get(i), "name", "")).append(" ").append(Json.str(top3.get(i), "valueLabel", ""));
        if (!top3.isEmpty()) extra.add(sb.toString());
        Articles.Article a = build(weekly ? "news.weekly" : "news.daily", s, seedOf((weekly ? "w" : "d") + di, 0x2E55), now, ids, names, extra);
        return a;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castRows(Map<String, Object> view) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : Json.list(view, "rows")) out.add((Map<String, Object>) o);
        return out;
    }

    // ------------------------------------------------------------------ ピックアップ

    private List<String> rec(String k) { return recent.computeIfAbsent(k, x -> new ArrayList<>()); }

    private void remember(String k, String id) { List<String> l = rec(k); l.remove(id); l.add(id); while (l.size() > 40) l.remove(0); }

    private static <T> T weighted(List<T> sorted, Rng rng, int topN) { return sorted.get(rng.nextInt(Math.min(topN, sorted.size()))); }

    public Articles.Article pickupHorse(long now) {
        List<Horse> cand = new ArrayList<>();
        List<String> rc = rec("h");
        for (Horse h : data.allHorses()) if (!h.deceased && h.runs >= 1 && !h.ownerUuid.isEmpty() && !rc.contains(h.id)) cand.add(h);
        if (cand.isEmpty()) return null;
        cand.sort((a, b) -> Double.compare(score(b), score(a)));
        Rng rng = new Rng(now / 1000L * 31 + cand.size());
        Horse h = weighted(cand, rng, 12);
        remember("h", h.id);
        return pickupHorse(h, now);
    }

    private static double score(Horse h) { return h.wins * 3.0 + h.g1Wins * 10 + h.winStreak * 4 + Math.min(20, h.earnings / (1000.0 * Money.K)) + (h.hallOfFameMs > 0 ? 5 : 0); }

    public Articles.Article pickupHorse(Horse h, long now) {
        Map<String, String> s = new HashMap<>();
        s.put("horse", h.name); put(s, "owner", h.ownerName); s.put("sexAge", sexAge(h, now)); put(s, "coat", h.coat == null ? "" : h.coat.japaneseName());
        put(s, "sireN", h.sireName); put(s, "damN", h.damName);
        s.put("runs", String.valueOf(h.runs)); s.put("wins", String.valueOf(h.wins)); s.put("seconds", String.valueOf(h.seconds)); s.put("thirds", String.valueOf(h.thirds));
        s.put("earn", yen(h.earnings)); s.put("record", record(h)); s.put("style", h.style.label);
        if (h.g1Wins > 0) s.put("g1", String.valueOf(h.g1Wins));
        if (h.winStreak >= 2) { s.put("streak", String.valueOf(h.winStreak)); if (!h.wonRaces.isEmpty()) s.put("last", h.wonRaces.get(h.wonRaces.size() - 1)); }
        put(s, "nick", h.nickname);
        if (!h.titles.isEmpty()) s.put("title", "「" + h.titles.get(h.titles.size() - 1) + "」を獲得しています。");
        put(s, "farm", h.breederName);
        List<Object> rl = data.rivals.ofHorse(h.id, 1);
        if (!rl.isEmpty()) { @SuppressWarnings("unchecked") Map<String, Object> r = (Map<String, Object>) rl.get(0); put(s, "rival", Json.str(r, "otherName", "")); put(s, "rivalTitle", Json.str(r, "title", "")); }
        return build("pickup.horse", s, seedOf(h.id + "@" + now / 3_600_000L, 0x91C1), now, Arrays.asList(h.id), Arrays.asList(h.name), null);
    }

    private static final class Agg { String id = "", name = ""; int n, wins, g1, runs; long earn; Horse top; }

    private Articles.Article pickupGroup(boolean farm, long now) {
        Map<String, Agg> m = new HashMap<>();
        for (Horse h : data.allHorses()) {
            String id = farm ? h.breederUuid : h.ownerUuid, nm = farm ? h.breederName : h.ownerName;
            if (id.isEmpty() || nm.isEmpty() || (!farm && h.deceased)) continue;
            Agg a = m.computeIfAbsent(id, k -> new Agg());
            a.id = id; a.name = nm; a.n++; a.wins += h.wins; a.g1 += h.g1Wins; a.runs += h.runs; a.earn += h.earnings;
            if (a.top == null || h.earnings > a.top.earnings) a.top = h;
        }
        List<String> rc = rec(farm ? "f" : "o");
        List<Agg> cand = new ArrayList<>();
        for (Agg a : m.values()) if (a.runs > 0 && !rc.contains(a.id)) cand.add(a);
        if (cand.isEmpty()) return null;
        cand.sort((x, y) -> Double.compare(y.earn + y.wins * 500.0, x.earn + x.wins * 500.0));
        Agg a = weighted(cand, new Rng(now / 1000L * 17 + cand.size()), 8);
        remember(farm ? "f" : "o", a.id);
        return pickupGroup(farm, a, now);
    }

    private Articles.Article pickupGroup(boolean farm, Agg a, long now) {
        Map<String, String> s = new HashMap<>();
        s.put(farm ? "farm" : "owner", a.name); s.put("n", String.valueOf(a.n)); s.put("wins", String.valueOf(a.wins)); s.put("earn", yen(a.earn)); s.put("runs", String.valueOf(a.runs));
        if (a.g1 > 0) s.put("g1", String.valueOf(a.g1));
        if (a.top != null) { s.put("top", a.top.name); s.put("topE", yen(a.top.earnings)); }
        return build(farm ? "pickup.farm" : "pickup.owner", s, seedOf(a.id + "@" + now / 3_600_000L, farm ? 0x91C3 : 0x91C2), now,
                a.top == null ? List.of() : Arrays.asList(a.top.id), a.top == null ? List.of() : Arrays.asList(a.top.name), null);
    }

    public Articles.Article pickupOwner(long now) { return pickupGroup(false, now); }
    public Articles.Article pickupFarm(long now) { return pickupGroup(true, now); }
}
