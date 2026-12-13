package com.keiba.core;

import java.util.*;

/**
 * シンジケート(種牡馬の共同保有)。引退した種牡馬の「口」を、プレイヤーも視聴者も買える。
 * <ul>
 *   <li>馬主がシンジケートを組むと、その馬は売却・譲渡できなくなる(種牡馬が亡くなるか、出資者がいないまま解散すると解除)。</li>
 *   <li>口は買ったときに代金がそのまま馬主に入る。出資者どうしは掲示板で口を転売できる(手数料は消える)。</li>
 *   <li>種付けがあるたびに、種付け料のうち {@code syn.feeSharePct}% を口数に応じて出資者に配当する(残りと馬主の持ち分は馬主へ)。</li>
 *   <li>出資者は、そのシンジケートの種牡馬への種付け料が {@code syn.memberDiscountPct}% 安くなる。</li>
 * </ul>
 */
public final class Syndicates {
    public enum State { ACTIVE, ENDED }

    public static final String NS = "syndicates";

    public static final class Listing {
        public String id, sellerUuid, sellerName;
        public int shares; public long pricePerShare, ms;
        Map<String, Object> toMap() { return Json.map("id", id, "seller", sellerUuid, "sellerName", sellerName, "n", shares, "price", pricePerShare, "ms", ms); }
        static Listing fromMap(Map<String, Object> m) {
            Listing l = new Listing();
            l.id = Json.str(m, "id", ""); l.sellerUuid = Json.str(m, "seller", ""); l.sellerName = Json.str(m, "sellerName", "");
            l.shares = Json.i(m, "n", 0); l.pricePerShare = Json.l(m, "price", 0); l.ms = Json.l(m, "ms", 0);
            return l;
        }
    }

    public static final class Syn {
        public String id, horseId, horseName, ownerUuid, ownerName;
        public State state = State.ACTIVE;
        public int totalShares, ownerKeep;
        public long pricePerShare, openedMs, endedMs;
        public String endReason = "";
        public int matings; public long feeTotal, paidToHolders;
        public final Map<String, Integer> holders = new LinkedHashMap<>();
        public final Map<String, String> holderNames = new LinkedHashMap<>();
        public final Map<String, Long> earned = new LinkedHashMap<>();
        public final List<Listing> listings = new ArrayList<>();

        public int sold() { int s = 0; for (int v : holders.values()) s += v; return s; }
        public int available() { return Math.max(0, totalShares - ownerKeep - sold()); }
        int listed(String uuid) { int n = 0; for (Listing l : listings) if (l.sellerUuid.equals(uuid)) n += l.shares; return n; }

        Map<String, Object> toMap() {
            Map<String, Object> m = Json.map("id", id, "horseId", horseId, "horseName", horseName, "ownerUuid", ownerUuid, "ownerName", ownerName, "state", state.name(),
                    "total", totalShares, "ownerKeep", ownerKeep, "price", pricePerShare, "opened", openedMs, "ended", endedMs, "endReason", endReason,
                    "matings", matings, "feeTotal", feeTotal, "paid", paidToHolders);
            m.put("holders", new LinkedHashMap<String, Object>(holders));
            m.put("holderNames", new LinkedHashMap<String, Object>(holderNames));
            m.put("earned", new LinkedHashMap<String, Object>(earned));
            List<Object> ls = new ArrayList<>(); for (Listing l : listings) ls.add(l.toMap());
            m.put("listings", ls);
            return m;
        }

        @SuppressWarnings("unchecked")
        static Syn fromMap(Map<String, Object> m) {
            Syn o = new Syn();
            o.id = Json.str(m, "id", ""); o.horseId = Json.str(m, "horseId", ""); o.horseName = Json.str(m, "horseName", "");
            o.ownerUuid = Json.str(m, "ownerUuid", ""); o.ownerName = Json.str(m, "ownerName", "");
            o.state = Json.en(m, "state", State.class, State.ACTIVE);
            o.totalShares = Json.i(m, "total", 0); o.ownerKeep = Json.i(m, "ownerKeep", 0); o.pricePerShare = Json.l(m, "price", 0);
            o.openedMs = Json.l(m, "opened", 0); o.endedMs = Json.l(m, "ended", 0); o.endReason = Json.str(m, "endReason", "");
            o.matings = Json.i(m, "matings", 0); o.feeTotal = Json.l(m, "feeTotal", 0); o.paidToHolders = Json.l(m, "paid", 0);
            for (Map.Entry<String, Object> e : ((Map<String, Object>) m.getOrDefault("holders", Map.of())).entrySet()) o.holders.put(e.getKey(), ((Number) e.getValue()).intValue());
            for (Map.Entry<String, Object> e : ((Map<String, Object>) m.getOrDefault("holderNames", Map.of())).entrySet()) o.holderNames.put(e.getKey(), String.valueOf(e.getValue()));
            for (Map.Entry<String, Object> e : ((Map<String, Object>) m.getOrDefault("earned", Map.of())).entrySet()) o.earned.put(e.getKey(), ((Number) e.getValue()).longValue());
            Object ls = m.get("listings");
            if (ls instanceof List) for (Object x : (List<Object>) ls) if (x instanceof Map) o.listings.add(Listing.fromMap((Map<String, Object>) x));
            return o;
        }
    }

    public static final class Res {
        public final boolean ok; public final String message; public final String id;
        Res(boolean ok, String m, String id) { this.ok = ok; this.message = m == null ? "" : m; this.id = id == null ? "" : id; }
        static Res ok(String m, String id) { return new Res(true, m, id); }
        static Res fail(String m) { return new Res(false, m, ""); }
    }

    public static final String CLUB_PREFIX = "syn:";

    private final GameData data;
    private final Map<String, Syn> all = new LinkedHashMap<>();
    private final Map<String, String> byHorse = new HashMap<>();
    private boolean loaded;
    private long seq, lseq;

    Syndicates(GameData data) { this.data = data; }

    public static boolean enabled() { return TradeSettings.i("syn.enabled") != 0; }

    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        for (String id : data.store.ids(NS)) {
            Map<String, Object> m = data.store.getMap(NS, id);
            if (m == null) continue;
            Syn o = Syn.fromMap(m);
            all.put(o.id, o);
            try { seq = Math.max(seq, Long.parseLong(o.id.substring(1))); } catch (RuntimeException ignored) { }
            for (Listing l : o.listings) try { lseq = Math.max(lseq, Long.parseLong(l.id.substring(1))); } catch (RuntimeException ignored) { }
            if (o.state == State.ACTIVE) byHorse.put(o.horseId, o.id);
        }
    }

    private void save(Syn o) { data.store.putMap(NS, o.id, o.toMap()); }

    // ------------------------------------------------------------------ 照会

    public synchronized Syn get(String id) { load(); return all.get(id); }

    public synchronized Syn activeOf(String horseId) {
        load();
        String id = byHorse.get(horseId);
        return id == null ? null : all.get(id);
    }

    public synchronized List<Syn> list(State state) {
        load();
        List<Syn> l = new ArrayList<>();
        for (Syn o : all.values()) if (state == null || o.state == state) l.add(o);
        l.sort(Comparator.comparingLong((Syn o) -> -o.openedMs).thenComparing(o -> o.id));
        return l;
    }

    /** その人が出資している(馬主でもある)シンジケート。 */
    public synchronized List<Syn> holdingsOf(String uuid) {
        load();
        List<Syn> l = new ArrayList<>();
        for (Syn o : all.values()) if (o.holders.containsKey(uuid) || uuid.equals(o.ownerUuid)) l.add(o);
        l.sort(Comparator.comparingLong((Syn o) -> -o.openedMs));
        return l;
    }

    private int activeCountOf(String ownerUuid) {
        int c = 0;
        for (Syn o : all.values()) if (o.state == State.ACTIVE && o.ownerUuid.equals(ownerUuid)) c++;
        return c;
    }

    /** シンジケートを組めるか(理由を返す。組めるなら null)。 */
    public String eligible(Horse h, String ownerUuid) {
        if (!enabled()) return "シンジケートは、いまは使えません";
        if (h == null || h.deceased) return "馬が見つかりません";
        if (!ownerUuid.equals(h.ownerUuid)) return "あなたの馬ではありません";
        if (h.sex != Enums.Sex.COLT || !h.retired) return "引退した牡馬(種牡馬)だけ、シンジケートを組めます";
        if (!h.saleRef.isEmpty()) return "売りに出し中の馬です";
        if (!h.clubId.isEmpty()) return "すでに一口馬主・シンジケートの馬です";
        if (h.location != Enums.Location.FARM) return "牧場にいる馬だけ組めます";
        return null;
    }

    /** おすすめの口数・1口の価格。 */
    public Map<String, Object> suggest(Horse h, long now) {
        long fair = Valuation.studFair(data, h, now);
        int total = Math.max(2, Math.min(TradeSettings.i("syn.maxShares"), 40));
        long whole = fair * TradeSettings.l("syn.valueMatings");
        long price = Math.max(TradeSettings.l("syn.minPrice"), Money.roundPrice((double) whole / total));
        return Json.map("fair", fair, "total", total, "price", price, "keep", (int) Math.ceil(total * TradeSettings.get("syn.ownerKeepPct") / 100.0));
    }

    // ------------------------------------------------------------------ 組成・解散

    public synchronized Res open(String ownerUuid, String ownerName, String horseId, int total, long price, int keep, long now) {
        load();
        Horse h = data.horse(horseId);
        String why = eligible(h, ownerUuid);
        if (why != null) return Res.fail(why);
        if (activeCountOf(ownerUuid) >= TradeSettings.i("syn.maxPerOwner")) return Res.fail("同時に組めるシンジケートは" + TradeSettings.i("syn.maxPerOwner") + "つまでです");
        int maxShares = TradeSettings.i("syn.maxShares");
        if (total < 2 || total > maxShares) return Res.fail("口数は2〜" + maxShares + "口にしてください");
        if (price < TradeSettings.l("syn.minPrice")) return Res.fail("1口は" + Money.fmt(TradeSettings.l("syn.minPrice")) + "以上にしてください");
        if (price > Money.MAX_PRICE) return Res.fail("1口の価格が大きすぎます");
        int minKeep = (int) Math.ceil(total * TradeSettings.get("syn.ownerKeepPct") / 100.0);
        keep = Math.max(keep, minKeep);
        if (keep >= total) return Res.fail("売り出せる口がありません(馬主が持つ口を減らしてください)");
        Syn o = new Syn();
        o.id = "s" + (++seq); o.horseId = h.id; o.horseName = h.name; o.ownerUuid = ownerUuid; o.ownerName = ownerName;
        o.totalShares = total; o.ownerKeep = keep; o.pricePerShare = price; o.openedMs = now;
        all.put(o.id, o); byHorse.put(h.id, o.id);
        h.clubId = CLUB_PREFIX + o.id;
        if (!h.studAvailable) h.studAvailable = true;   // 出資者のために、種牡馬として公開する
        data.saveHorse(h);
        save(o);
        data.news.add("syndicate", "シンジケート結成: " + (ownerName.isEmpty() ? "馬主" : ownerName) + "の種牡馬「" + h.name + "」(1口" + Money.fmt(price) + "・" + (total - keep) + "口を募集)", "syn:" + o.id, now);
        data.kpi.log("syn_open", ownerUuid, ownerName, h.id, price * (total - keep), h.name, "sys", now);
        return Res.ok(h.name + "のシンジケートを組みました(売り出し " + (total - keep) + "口)。種付け料は出資者へ配当されます", o.id);
    }

    /** 解散。出資者がいなければ、馬主はいつでも解散できる。管理者は出資者がいても解散できる(返金はしない)。 */
    public synchronized Res dissolve(String id, String uuid, boolean admin, long now) {
        load();
        Syn o = all.get(id);
        if (o == null || o.state != State.ACTIVE) return Res.fail("進行中のシンジケートではありません");
        if (!admin && !o.ownerUuid.equals(uuid)) return Res.fail("あなたのシンジケートではありません");
        if (!admin && o.sold() > 0) return Res.fail("出資者がいる間は解散できません(種牡馬が亡くなるまで続きます)");
        end(o, admin ? "管理者が解散" : "馬主が解散", now);
        return Res.ok("シンジケートを解散しました", o.id);
    }

    private void end(Syn o, String reason, long now) {
        o.state = State.ENDED; o.endedMs = now; o.endReason = reason; o.listings.clear();
        byHorse.remove(o.horseId);
        Horse h = data.horse(o.horseId);
        if (h != null && h.clubId.equals(CLUB_PREFIX + o.id)) { h.clubId = ""; data.saveHorse(h); }
        save(o);
        for (String u : o.holders.keySet()) Notices.add(data.store, u, "info", "【シンジケート】" + o.horseName + " のシンジケートは終了しました(" + reason + ")。これまでの配当 " + Money.fmt(o.earned.getOrDefault(u, 0L)), now);
    }

    // ------------------------------------------------------------------ 口の売買

    private int maxHold(Syn o) { return Math.max(1, (int) Math.floor(o.totalShares * TradeSettings.get("syn.maxHoldPct") / 100.0)); }

    /** 口を買う(馬主の売り出し分から)。代金は馬主へ。視聴者も買える。 */
    public synchronized Res buy(Economy eco, String id, String uuid, String name, int n, long now) {
        load();
        Syn o = all.get(id);
        if (o == null || o.state != State.ACTIVE) return Res.fail("進行中のシンジケートではありません");
        if (!enabled()) return Res.fail("シンジケートは、いまは使えません");
        if (uuid.equals(o.ownerUuid)) return Res.fail("自分のシンジケートの口は買えません");
        if (n < 1) return Res.fail("口数を指定してください");
        if (n > o.available()) return Res.fail("売り出し中の残りは" + o.available() + "口です");
        int have = o.holders.getOrDefault(uuid, 0);
        if (have + n > maxHold(o)) return Res.fail("1人が持てるのは" + maxHold(o) + "口までです(いま" + have + "口)");
        long cost = n * o.pricePerShare;
        if (!eco.transfer(uuid, o.ownerUuid, cost)) return Res.fail("残高が足りません(必要 " + Money.fmt(cost) + ")");
        o.holders.put(uuid, have + n); o.holderNames.put(uuid, name);
        save(o);
        data.kpi.log("syn_buy", uuid, name, o.horseId, cost, o.horseName + " " + n + "口", "sys", now);
        Notices.add(data.store, o.ownerUuid, "info", "【シンジケート】" + name + "が" + o.horseName + "の" + n + "口を買いました(+" + Money.fmt(cost) + ")", now);
        if (o.available() == 0) data.news.add("syndicate", o.horseName + "のシンジケートは、全口が完売しました!", "syn:" + o.id, now);
        return Res.ok(o.horseName + " に" + n + "口(" + Money.fmt(cost) + ")出資しました", o.id);
    }

    /** 持っている口を、掲示板に出す(1口あたりの希望価格)。 */
    public synchronized Res listShares(String id, String uuid, String name, int n, long price, long now) {
        load();
        Syn o = all.get(id);
        if (o == null || o.state != State.ACTIVE) return Res.fail("進行中のシンジケートではありません");
        int have = o.holders.getOrDefault(uuid, 0);
        if (n < 1 || n > have - o.listed(uuid)) return Res.fail("出せる口は" + Math.max(0, have - o.listed(uuid)) + "口です");
        if (price < 10_000 || price > Money.MAX_PRICE) return Res.fail("1口の価格が正しくありません");
        if (o.listings.size() >= TradeSettings.i("syn.maxListings")) return Res.fail("掲示板がいっぱいです");
        Listing l = new Listing();
        l.id = "l" + (++lseq); l.sellerUuid = uuid; l.sellerName = name; l.shares = n; l.pricePerShare = price; l.ms = now;
        o.listings.add(l);
        save(o);
        return Res.ok(n + "口を1口" + Money.fmt(price) + "で掲示しました", l.id);
    }

    public synchronized Res unlist(String id, String listingId, String uuid, long now) {
        load();
        Syn o = all.get(id);
        if (o == null) return Res.fail("見つかりません");
        for (Iterator<Listing> it = o.listings.iterator(); it.hasNext(); ) {
            Listing l = it.next();
            if (l.id.equals(listingId)) {
                if (!l.sellerUuid.equals(uuid)) return Res.fail("あなたの掲示ではありません");
                it.remove(); save(o);
                return Res.ok("掲示を取り下げました", o.id);
            }
        }
        return Res.fail("その掲示はもうありません");
    }

    /** 掲示された口を買う。代金は売り手へ(手数料を引く。引いた分は消える)。 */
    public synchronized Res buyListing(Economy eco, String id, String listingId, String uuid, String name, int n, long now) {
        load();
        Syn o = all.get(id);
        if (o == null || o.state != State.ACTIVE) return Res.fail("進行中のシンジケートではありません");
        Listing l = null;
        for (Listing x : o.listings) if (x.id.equals(listingId)) { l = x; break; }
        if (l == null) return Res.fail("その掲示はもうありません");
        if (l.sellerUuid.equals(uuid)) return Res.fail("自分の掲示は買えません");
        if (n < 1 || n > l.shares) return Res.fail("買える口は" + l.shares + "口までです");
        int sellerHas = o.holders.getOrDefault(l.sellerUuid, 0);
        if (sellerHas < n) { o.listings.remove(l); save(o); return Res.fail("売り手がその口を持っていません"); }
        int have = o.holders.getOrDefault(uuid, 0);
        if (uuid.equals(o.ownerUuid)) return Res.fail("馬主は口を買えません");
        if (have + n > maxHold(o)) return Res.fail("1人が持てるのは" + maxHold(o) + "口までです(いま" + have + "口)");
        long cost = n * l.pricePerShare;
        long fee = Math.round(cost * TradeSettings.get("syn.tradeFeePct") / 100.0);
        if (!eco.withdraw(uuid, cost)) return Res.fail("残高が足りません(必要 " + Money.fmt(cost) + ")");
        eco.deposit(l.sellerUuid, cost - fee);
        if (sellerHas - n <= 0) { o.holders.remove(l.sellerUuid); } else o.holders.put(l.sellerUuid, sellerHas - n);
        o.holders.put(uuid, have + n); o.holderNames.put(uuid, name);
        l.shares -= n;
        if (l.shares <= 0) o.listings.remove(l);
        // 売り手が持つ口より掲示が多くなったら、あふれた分を下げる
        for (Iterator<Listing> it = o.listings.iterator(); it.hasNext(); ) {
            Listing x = it.next();
            int own = o.holders.getOrDefault(x.sellerUuid, 0);
            if (x.shares > own) { if (own <= 0) it.remove(); else x.shares = own; }
        }
        save(o);
        data.kpi.log("syn_trade", uuid, name, o.horseId, cost, o.horseName + " " + n + "口", "sys", now);
        Notices.add(data.store, l.sellerUuid, "info", "【シンジケート】" + name + "が" + o.horseName + "の" + n + "口を買いました(+" + Money.fmt(cost - fee) + "・手数料" + Money.fmt(fee) + ")", now);
        return Res.ok(o.horseName + " の" + n + "口を" + Money.fmt(cost) + "で買いました", o.id);
    }

    // ------------------------------------------------------------------ 種付け料の配当・割引

    /** その人の種付け料(出資者は割引)。 */
    public synchronized long memberFee(String uuid, Horse stud, long fee) {
        if (fee <= 0 || stud == null || uuid == null) return fee;
        load();
        Syn o = activeOf(stud.id);
        if (o == null || !o.holders.containsKey(uuid)) return fee;
        return Math.max(0, fee - Math.round(fee * TradeSettings.get("syn.memberDiscountPct") / 100.0));
    }

    /**
     * 種付け料の支払い(牝馬の持ち主はもう払っている)。シンジケートの種牡馬なら出資者に分け、残りを馬主へ。
     * 返り値は、馬主へ入った金額(通常は fee)。シンジケートでなければ fee 全額を馬主へ。
     */
    public synchronized long payFee(Economy eco, Horse stud, String studOwner, long fee, long now) {
        if (fee <= 0 || studOwner == null || studOwner.isEmpty()) return 0;
        load();
        Syn o = stud == null ? null : activeOf(stud.id);
        if (o == null || o.state != State.ACTIVE) { eco.deposit(studOwner, fee); return fee; }
        long pool = Math.round(fee * TradeSettings.get("syn.feeSharePct") / 100.0), given = 0;
        for (Map.Entry<String, Integer> e : o.holders.entrySet()) {
            long share = pool * e.getValue() / o.totalShares;
            if (share <= 0) continue;
            eco.deposit(e.getKey(), share);
            given += share;
            o.earned.merge(e.getKey(), share, Long::sum);
            try { data.badges.onSyndicateEarn(e.getKey(), o.earned.get(e.getKey()), now); } catch (RuntimeException ex) { /* バッジの失敗で配当を止めない */ }
            Notices.add(data.store, e.getKey(), "result", "【シンジケート】" + o.horseName + " の種付け → 配当 +" + Money.fmt(share) + "(" + e.getValue() + "口)", now);
        }
        long ownerGets = fee - given;
        eco.deposit(studOwner, ownerGets);
        o.matings++; o.feeTotal += fee; o.paidToHolders += given;
        save(o);
        return ownerGets;
    }

    // ------------------------------------------------------------------ 定期処理・表示

    /** 種牡馬が亡くなった/いなくなったシンジケートを終わらせる。 */
    public synchronized void tick(long now) {
        load();
        for (Syn o : new ArrayList<>(all.values())) {
            if (o.state != State.ACTIVE) continue;
            Map<String, Object> raw = data.raw(o.horseId);
            if (raw == null) { end(o, "種牡馬がいなくなりました", now); continue; }
            if (Json.b(raw, "deceased", false)) { end(o, "種牡馬が亡くなりました", now); data.news.add("syndicate", o.horseName + "のシンジケートは、種牡馬の死去で終了しました(配当の合計 " + Money.fmt(o.paidToHolders) + ")", "syn:" + o.id, now); }
        }
        // 終わったものの掃除(古いものから)
        int keep = TradeSettings.i("keep.clubEnded");
        List<Syn> ended = new ArrayList<>();
        for (Syn o : all.values()) if (o.state == State.ENDED) ended.add(o);
        if (ended.size() > keep) {
            ended.sort(Comparator.comparingLong((Syn o) -> o.endedMs));
            for (int i = 0; i < ended.size() - keep; i++) { all.remove(ended.get(i).id); data.store.delete(NS, ended.get(i).id); }
        }
    }

    public synchronized Map<String, Object> view(Syn o, String uuid, long now) {
        Map<String, Object> raw = data.raw(o.horseId);
        String nm = raw == null ? o.horseName : Json.str(raw, "name", o.horseName);
        Map<String, Object> m = Json.map("id", o.id, "horseId", o.horseId, "horseName", nm, "ownerName", o.ownerName, "state", o.state.name(),
                "total", o.totalShares, "ownerKeep", o.ownerKeep, "price", o.pricePerShare, "sold", o.sold(), "available", o.available(),
                "opened", o.openedMs, "ended", o.endedMs, "endReason", o.endReason, "matings", o.matings, "feeTotal", o.feeTotal, "paid", o.paidToHolders,
                "holderCount", o.holders.size(), "maxHold", maxHold(o), "valueText", Money.fmt(o.pricePerShare * o.totalShares),
                "priceText", Money.fmt(o.pricePerShare), "feeSharePct", TradeSettings.get("syn.feeSharePct"), "discountPct", TradeSettings.get("syn.memberDiscountPct"),
                "studFee", raw == null ? 0L : Json.l(raw, "studFee", 0), "wins", raw == null ? 0 : Json.i(raw, "offspringWins", 0), "g1", raw == null ? 0 : Json.i(raw, "offspringG1", 0));
        int mine = uuid == null ? 0 : o.holders.getOrDefault(uuid, 0);
        m.put("mine", Json.map("shares", mine, "earned", uuid == null ? 0L : o.earned.getOrDefault(uuid, 0L), "owner", uuid != null && uuid.equals(o.ownerUuid),
                "listed", uuid == null ? 0 : o.listed(uuid)));
        List<Object> hs = new ArrayList<>();
        List<Map.Entry<String, Integer>> es = new ArrayList<>(o.holders.entrySet());
        es.sort((a, b) -> b.getValue() - a.getValue());
        for (Map.Entry<String, Integer> e : es) { if (hs.size() >= 30) break; hs.add(Json.map("name", o.holderNames.getOrDefault(e.getKey(), "?"), "shares", e.getValue())); }
        m.put("holders", hs);
        List<Object> ls = new ArrayList<>();
        for (Listing l : o.listings) ls.add(Json.map("id", l.id, "seller", l.sellerName, "n", l.shares, "price", l.pricePerShare, "priceText", Money.fmt(l.pricePerShare), "mine", uuid != null && uuid.equals(l.sellerUuid)));
        m.put("listings", ls);
        return m;
    }
}
