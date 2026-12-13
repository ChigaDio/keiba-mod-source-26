package com.keiba.core;

import java.util.*;

/**
 * 一口馬主。ユーザーやコンピューター馬主が、自分の幼駒/まだ1度も走っていない競走馬を「口」に分けて募集する。
 *  - 募集中(OPEN)は誰でも(視聴者もユーザーも)口を買える。代金はすぐ馬主に入る。馬は募集中、売買・出走できない。
 *  - 締切(または全口が売れたとき)で募集が閉じ、その馬は<b>すぐに競走馬(2歳)になる</b>。売れ残った口は馬主が持つ。
 *  - 以降、その馬の賞金は「馬主の取り分(%)」を引いた残りを口数に応じて出資者に分ける。馬主が持つ口の分は馬主へ。
 *  - 馬が引退・死亡したら募集は終了(ENDED)。
 * 募集中は、出資者が馬名の候補を出して投票でき、締切で最多の名前がつく(馬主が許可したとき)。
 */
public final class Club {
    public enum State { OPEN, ACTIVE, ENDED, CANCELLED }

    public static final String NS = "clubs";

    public static final class Offer {
        public String id, horseId, horseName, ownerUuid, ownerName;
        public State state = State.OPEN;
        public int totalShares, ownerKeep;
        public long pricePerShare;
        public long openedMs, deadlineMs, closedMs;
        public boolean namePoll;
        public String finalName = "";
        public long totalPrize, ownerPrize;
        public final Map<String, Integer> holders = new LinkedHashMap<>();
        public final Map<String, String> holderNames = new LinkedHashMap<>();
        public final Map<String, Long> earned = new LinkedHashMap<>();
        /** 馬名候補: 候補名 -> 提案者UUID */
        public final Map<String, String> candidates = new LinkedHashMap<>();
        /** 投票: 投票者UUID -> 候補名 */
        public final Map<String, String> votes = new LinkedHashMap<>();

        public int sold() { int s = 0; for (int v : holders.values()) s += v; return s; }
        public int available() { return Math.max(0, totalShares - ownerKeep - sold()); }

        Map<String, Object> toMap() {
            Map<String, Object> m = Json.map("id", id, "horseId", horseId, "horseName", horseName, "ownerUuid", ownerUuid, "ownerName", ownerName,
                    "state", state.name(), "total", totalShares, "ownerKeep", ownerKeep, "price", pricePerShare, "opened", openedMs, "deadline", deadlineMs,
                    "closed", closedMs, "namePoll", namePoll, "finalName", finalName, "totalPrize", totalPrize, "ownerPrize", ownerPrize);
            m.put("holders", new LinkedHashMap<String, Object>(holders));
            m.put("holderNames", new LinkedHashMap<String, Object>(holderNames));
            m.put("earned", new LinkedHashMap<String, Object>(earned));
            m.put("candidates", new LinkedHashMap<String, Object>(candidates));
            m.put("votes", new LinkedHashMap<String, Object>(votes));
            return m;
        }

        @SuppressWarnings("unchecked")
        static Offer fromMap(Map<String, Object> m) {
            Offer o = new Offer();
            o.id = Json.str(m, "id", ""); o.horseId = Json.str(m, "horseId", ""); o.horseName = Json.str(m, "horseName", "");
            o.ownerUuid = Json.str(m, "ownerUuid", ""); o.ownerName = Json.str(m, "ownerName", "");
            o.state = Json.en(m, "state", State.class, State.OPEN);
            o.totalShares = Json.i(m, "total", 0); o.ownerKeep = Json.i(m, "ownerKeep", 0); o.pricePerShare = Json.l(m, "price", 0);
            o.openedMs = Json.l(m, "opened", 0); o.deadlineMs = Json.l(m, "deadline", 0); o.closedMs = Json.l(m, "closed", 0);
            o.namePoll = Json.b(m, "namePoll", false); o.finalName = Json.str(m, "finalName", "");
            o.totalPrize = Json.l(m, "totalPrize", 0); o.ownerPrize = Json.l(m, "ownerPrize", 0);
            for (Map.Entry<String, Object> e : ((Map<String, Object>) m.getOrDefault("holders", Map.of())).entrySet()) o.holders.put(e.getKey(), ((Number) e.getValue()).intValue());
            for (Map.Entry<String, Object> e : ((Map<String, Object>) m.getOrDefault("holderNames", Map.of())).entrySet()) o.holderNames.put(e.getKey(), String.valueOf(e.getValue()));
            for (Map.Entry<String, Object> e : ((Map<String, Object>) m.getOrDefault("earned", Map.of())).entrySet()) o.earned.put(e.getKey(), ((Number) e.getValue()).longValue());
            for (Map.Entry<String, Object> e : ((Map<String, Object>) m.getOrDefault("candidates", Map.of())).entrySet()) o.candidates.put(e.getKey(), String.valueOf(e.getValue()));
            for (Map.Entry<String, Object> e : ((Map<String, Object>) m.getOrDefault("votes", Map.of())).entrySet()) o.votes.put(e.getKey(), String.valueOf(e.getValue()));
            return o;
        }
    }

    public static final class Res {
        public final boolean ok; public final String message; public final String id;
        Res(boolean ok, String m, String id) { this.ok = ok; this.message = m == null ? "" : m; this.id = id == null ? "" : id; }
        static Res ok(String m, String id) { return new Res(true, m, id); }
        static Res fail(String m) { return new Res(false, m, ""); }
    }

    private final GameData data;
    private final Map<String, Offer> offers = new LinkedHashMap<>();
    private final Map<String, String> byHorse = new HashMap<>();   // 馬ID -> 募集中/運用中の募集ID
    private boolean loaded;
    private long seq;
    private static int KEEP_ENDED() { return TradeSettings.i("keep.clubEnded"); }

    Club(GameData data) { this.data = data; }

    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        for (String id : data.store.ids(NS)) {
            Map<String, Object> m = data.store.getMap(NS, id);
            if (m == null) continue;
            Offer o = Offer.fromMap(m);
            offers.put(o.id, o);
            try { seq = Math.max(seq, Long.parseLong(o.id.substring(1))); } catch (RuntimeException ignored) { }
            if (o.state == State.OPEN || o.state == State.ACTIVE) byHorse.put(o.horseId, o.id);
        }
    }

    private void save(Offer o) { data.store.putMap(NS, o.id, o.toMap()); }

    // ------------------------------------------------------------------ 照会

    public synchronized Offer get(String id) { load(); return offers.get(id); }

    /** その馬の、募集中または運用中の一口。無ければ null。 */
    public synchronized Offer activeOf(String horseId) {
        load();
        String id = byHorse.get(horseId);
        return id == null ? null : offers.get(id);
    }

    public synchronized List<Offer> list(State state) {
        load();
        List<Offer> l = new ArrayList<>();
        for (Offer o : offers.values()) if (state == null || o.state == state) l.add(o);
        l.sort(Comparator.comparingLong((Offer o) -> state == State.OPEN ? o.deadlineMs : -o.openedMs).thenComparing(o -> o.id));
        return l;
    }

    /** その人が出資している(した)募集。 */
    public synchronized List<Offer> holdingsOf(String uuid) {
        load();
        List<Offer> l = new ArrayList<>();
        for (Offer o : offers.values()) if (o.holders.containsKey(uuid) || uuid.equals(o.ownerUuid)) l.add(o);
        l.sort(Comparator.comparingLong((Offer o) -> -o.openedMs));
        return l;
    }

    public synchronized int openCountOf(String ownerUuid) {
        load();
        int c = 0;
        for (Offer o : offers.values()) if (o.state == State.OPEN && o.ownerUuid.equals(ownerUuid)) c++;
        return c;
    }

    /** 一口の対象にできるか(理由を返す。できるなら null)。 */
    public String eligible(Horse h, String ownerUuid, long now) {
        if (h == null || h.deceased) return "馬が見つかりません";
        if (!ownerUuid.equals(h.ownerUuid)) return "あなたの馬ではありません";
        if (h.retired) return "引退した馬は募集できません";
        if (h.runs > 0) return "すでにレースを走った馬は募集できません(幼駒か、まだ1度も走っていない競走馬だけ)";
        if (!h.saleRef.isEmpty()) return "売りに出し中、または募集中の馬です";
        if (!h.registeredRaceId.isEmpty()) return "レースに登録中の馬です";
        if (!h.clubId.isEmpty()) return "すでに一口の馬です";
        if (h.pregnantUntilMs > 0) return "妊娠中の馬は募集できません";
        if (h.location != Enums.Location.FARM) return "牧場にいる馬だけ募集できます";
        return null;
    }

    // ------------------------------------------------------------------ 募集

    public synchronized Res offer(String ownerUuid, String ownerName, String horseId, int total, long price, int keep, long hours, boolean namePoll, long now) {
        load();
        Horse h = data.horse(horseId);
        String why = eligible(h, ownerUuid, now);
        if (why != null) return Res.fail(why);
        int maxShares = TradeSettings.i("club.maxShares");
        if (total < 2 || total > maxShares) return Res.fail("口数は2〜" + maxShares + "口にしてください");
        if (price < TradeSettings.l("club.minPrice")) return Res.fail("1口は" + Money.fmt(TradeSettings.l("club.minPrice")) + "以上にしてください");
        if (price > Money.MAX_PRICE) return Res.fail("1口の価格が大きすぎます");
        int minKeep = (int) Math.ceil(total * TradeSettings.get("club.ownerKeepPct") / 100.0);
        keep = Math.max(keep, minKeep);
        if (keep >= total) return Res.fail("募集できる口がありません(馬主が持つ口を減らしてください)");
        long maxH = TradeSettings.l("club.maxHours");
        if (hours < 1 || hours > maxH) return Res.fail("募集期間は1〜" + maxH + "時間にしてください");
        Offer o = new Offer();
        o.id = "c" + (++seq); o.horseId = h.id; o.horseName = h.name; o.ownerUuid = ownerUuid; o.ownerName = ownerName;
        o.totalShares = total; o.ownerKeep = keep; o.pricePerShare = price; o.openedMs = now; o.deadlineMs = now + hours * 3600_000L; o.namePoll = namePoll;
        offers.put(o.id, o); byHorse.put(h.id, o.id);
        h.saleRef = "club:" + o.id;
        data.saveHorse(h);
        save(o);
        data.news.add("club", "一口馬主募集: " + (ownerName.isEmpty() ? "馬主" : ownerName) + "の「" + h.name + "」(1口" + Money.fmt(price) + "・" + (total - keep) + "口)", "club:" + o.id, now);
        return Res.ok("一口の募集を始めました(締切: " + hours + "時間後。馬は募集中、売却・出走できません)", o.id);
    }

    public synchronized Res cancel(Economy eco, String offerId, String uuid, boolean admin, long now) {
        load();
        Offer o = offers.get(offerId);
        if (o == null || o.state != State.OPEN) return Res.fail("募集中の一口ではありません");
        if (!admin && !o.ownerUuid.equals(uuid)) return Res.fail("あなたの募集ではありません");
        for (Map.Entry<String, Integer> e : o.holders.entrySet()) {
            long refund = e.getValue() * o.pricePerShare;
            if (!eco.transfer(o.ownerUuid, e.getKey(), refund)) { eco.deposit(e.getKey(), refund); }  // 馬主の残高が足りなくても出資者へは必ず返す
            Notices.add(data.store, e.getKey(), "info", "一口馬主の募集が中止されました(" + o.horseName + ")。" + Money.fmt(refund) + " を返金しました", now);
        }
        o.holders.clear(); o.holderNames.clear();
        o.state = State.CANCELLED; o.closedMs = now;
        byHorse.remove(o.horseId);
        Horse h = data.horse(o.horseId);
        if (h != null && h.saleRef.equals("club:" + o.id)) { h.saleRef = ""; data.saveHorse(h); }
        save(o);
        return Res.ok("募集を取り消しました(出資者へ返金しました)", o.id);
    }

    /** 口を買う。 */
    public synchronized Res buy(Economy eco, String offerId, String uuid, String name, int n, long now) {
        load();
        Offer o = offers.get(offerId);
        if (o == null || o.state != State.OPEN) return Res.fail("募集中の一口ではありません");
        if (now >= o.deadlineMs) return Res.fail("募集は締め切られました");
        if (uuid.equals(o.ownerUuid)) return Res.fail("自分の募集には出資できません");
        if (n < 1) return Res.fail("口数を指定してください");
        if (n > o.available()) return Res.fail("残りは" + o.available() + "口です");
        int maxHold = Math.max(1, (int) Math.floor(o.totalShares * TradeSettings.get("club.maxHoldPct") / 100.0));
        int have = o.holders.getOrDefault(uuid, 0);
        if (have + n > maxHold) return Res.fail("1人が持てるのは" + maxHold + "口までです(いま" + have + "口)");
        long cost = n * o.pricePerShare;
        if (!eco.transfer(uuid, o.ownerUuid, cost)) return Res.fail("残高が足りません(必要 " + Money.fmt(cost) + ")");
        o.holders.put(uuid, have + n); o.holderNames.put(uuid, name);
        save(o);
        if (o.available() == 0) closeOffer(o, now);
        return Res.ok(o.horseName + " に" + n + "口(" + Money.fmt(cost) + ")出資しました", o.id);
    }

    /** 馬名の候補を出す(出資者だけ、1人1つ)。 */
    public synchronized Res suggestName(String offerId, String uuid, String name) {
        load();
        Offer o = offers.get(offerId);
        if (o == null || o.state != State.OPEN) return Res.fail("募集中の一口ではありません");
        if (!o.namePoll) return Res.fail("この馬は馬名募集をしていません");
        if (!o.holders.containsKey(uuid)) return Res.fail("出資した人だけ馬名を提案できます");
        String n = name == null ? "" : name.trim();
        if (n.length() < 2 || n.length() > 9) return Res.fail("馬名は2〜9文字にしてください");
        if (!n.matches("[\\p{L}\\p{N}ー・ 　]+")) return Res.fail("馬名に使えない文字があります");
        for (Map.Entry<String, String> e : new ArrayList<>(o.candidates.entrySet())) if (e.getValue().equals(uuid)) { o.candidates.remove(e.getKey()); o.votes.values().removeIf(v -> v.equals(e.getKey())); }
        if (o.candidates.containsKey(n)) return Res.fail("同じ名前の候補がすでにあります");
        o.candidates.put(n, uuid);
        o.votes.put(uuid, n);
        save(o);
        return Res.ok("馬名の候補「" + n + "」を出しました", o.id);
    }

    public synchronized Res voteName(String offerId, String uuid, String name) {
        load();
        Offer o = offers.get(offerId);
        if (o == null || o.state != State.OPEN) return Res.fail("募集中の一口ではありません");
        if (!o.holders.containsKey(uuid)) return Res.fail("出資した人だけ投票できます");
        if (!o.candidates.containsKey(name)) return Res.fail("その候補はありません");
        o.votes.put(uuid, name);
        save(o);
        return Res.ok("「" + name + "」に投票しました(票の重みは持ち口数)", o.id);
    }

    /** 画面用の表示データ。個々の投票先や他人の口数の内訳は出さない(自分の分だけ)。 */
    public synchronized Map<String, Object> view(Offer o, String uuid, long now) {
        Map<String, Object> raw = data.raw(o.horseId);
        String nm = raw == null ? o.horseName : Json.str(raw, "name", o.horseName);
        Map<String, Object> m = Json.map("id", o.id, "horseId", o.horseId, "horseName", nm, "ownerName", o.ownerName, "state", o.state.name(),
                "total", o.totalShares, "ownerKeep", o.ownerKeep, "price", o.pricePerShare, "sold", o.sold(), "available", o.available(),
                "deadline", o.deadlineMs, "remainingMs", o.state == State.OPEN ? Math.max(0, o.deadlineMs - now) : 0L, "opened", o.openedMs, "closed", o.closedMs,
                "namePoll", o.namePoll, "finalName", o.finalName, "totalPrize", o.totalPrize, "ownerPrize", o.ownerPrize, "holderCount", o.holders.size(),
                "maxHold", Math.max(1, (int) Math.floor(o.totalShares * TradeSettings.get("club.maxHoldPct") / 100.0)));
        m.put("mine", Json.map("shares", uuid == null ? 0 : o.holders.getOrDefault(uuid, 0), "earned", uuid == null ? 0L : o.earned.getOrDefault(uuid, 0L),
                "vote", uuid == null ? "" : o.votes.getOrDefault(uuid, ""), "owner", uuid != null && uuid.equals(o.ownerUuid)));
        List<Object> cands = new ArrayList<>();
        Map<String, Integer> t = tally(o);
        for (Map.Entry<String, Integer> e : t.entrySet()) cands.add(Json.map("name", e.getKey(), "votes", e.getValue()));
        m.put("candidates", cands);
        List<Object> hs = new ArrayList<>();
        List<Map.Entry<String, Integer>> es = new ArrayList<>(o.holders.entrySet());
        es.sort((a, b) -> b.getValue() - a.getValue());
        for (Map.Entry<String, Integer> e : es) { if (hs.size() >= 30) break; hs.add(Json.map("name", o.holderNames.getOrDefault(e.getKey(), "?"), "shares", e.getValue())); }
        m.put("holders", hs);
        return m;
    }

    /** 候補ごとの票(口数の合計)。 */
    public Map<String, Integer> tally(Offer o) {
        Map<String, Integer> t = new LinkedHashMap<>();
        for (String c : o.candidates.keySet()) t.put(c, 0);
        for (Map.Entry<String, String> v : o.votes.entrySet()) if (t.containsKey(v.getValue())) t.merge(v.getValue(), Math.max(1, o.holders.getOrDefault(v.getKey(), 0)), Integer::sum);
        return t;
    }

    /** コンピューター馬主が、まだ走っていない馬を一口に出す(確率つき。1回の判断で最大1頭)。 */
    public synchronized void cpuOffer(CpuOwner o, Rng rng, long now) {
        double chance = TradeSettings.get("club.cpuChance");
        if (chance <= 0 || openCountOf(o.uuid()) >= TradeSettings.i("club.cpuMaxOpen")) return;
        for (Horse h : data.horsesOf(o.uuid())) {
            if (eligible(h, o.uuid(), now) != null || rng.nextDouble() > chance) continue;
            int total = Math.min(TradeSettings.i("club.maxShares"), TradeSettings.i("club.cpuShares"));
            long fair = Math.max(1, Valuation.horseFair(data, h, now));
            long price = Math.max(TradeSettings.l("club.minPrice"), fair / total);
            Res r = offer(o.uuid(), o.name, h.id, total, price, 0, TradeSettings.l("club.cpuHours"), false, now);
            if (r.ok) { o.addLog(now, "一口馬主の募集を出しました: " + h.name); return; }
        }
    }

    // ------------------------------------------------------------------ 締切・運用

    /** 締切の処理と、引退・死亡した馬の終了。定期的に呼ぶ。 */
    public synchronized void tick(long now) {
        load();
        for (Offer o : new ArrayList<>(offers.values())) {
            if (o.state == State.OPEN && now >= o.deadlineMs) closeOffer(o, now);
            else if (o.state == State.ACTIVE && now - o.closedMs > 60_000L) {
                Map<String, Object> raw = data.raw(o.horseId);
                if (raw == null || Json.b(raw, "deceased", false) || Json.b(raw, "retired", false)) endOffer(o, now);
            }
        }
        long ended = offers.values().stream().filter(x -> x.state == State.ENDED || x.state == State.CANCELLED).count();
        if (ended > KEEP_ENDED()) {
            List<Offer> es = new ArrayList<>();
            for (Offer o : offers.values()) if (o.state == State.ENDED || o.state == State.CANCELLED) es.add(o);
            es.sort(Comparator.comparingLong(x -> x.closedMs));
            for (int i = 0; i < es.size() - KEEP_ENDED(); i++) { offers.remove(es.get(i).id); data.store.delete(NS, es.get(i).id); }
        }
    }

    private void closeOffer(Offer o, long now) {
        Horse h = data.horse(o.horseId);
        o.closedMs = now;
        if (h == null || h.deceased) { o.state = State.CANCELLED; byHorse.remove(o.horseId); save(o); return; }
        if (o.namePoll && !o.candidates.isEmpty()) {
            String best = null; int bestV = -1;
            for (Map.Entry<String, Integer> e : tally(o).entrySet()) if (e.getValue() > bestV) { best = e.getKey(); bestV = e.getValue(); }
            if (best != null) { h.name = best; o.finalName = best; }
        }
        long yearMs = Training.CFG.yearMs;
        // 幼駒もすぐ競走馬(2歳)になる
        if (h.ageYears(now, yearMs) < 2.0) h.birthMs = Ops.rewind(now, Math.round(2.0 * yearMs));
        h.saleRef = "";
        if (o.sold() > 0) { h.clubId = o.id; o.state = State.ACTIVE; byHorse.put(h.id, o.id); }
        else { o.state = State.ENDED; byHorse.remove(h.id); }
        data.saveHorse(h);
        o.horseName = h.name;
        save(o);
        String owner = o.ownerName.isEmpty() ? "馬主" : o.ownerName;
        String msg = o.sold() > 0 ? "一口馬主の募集が終了: 「" + h.name + "」は" + o.sold() + "口の出資を集めて競走馬になりました(" + owner + ")"
                : "「" + h.name + "」(" + owner + ")は出資が集まらず、馬主の馬として競走馬になりました";
        data.news.add("club", msg, "club:" + o.id, now);
        for (String u : o.holders.keySet()) Notices.add(data.store, u, "info", "【一口】" + h.name + "が競走馬になりました。賞金が出たら出資口数に応じて配当されます", now);
        if (!CpuOwner.isCpu(o.ownerUuid)) Notices.add(data.store, o.ownerUuid, "info", "【一口】" + h.name + "の募集が終わり、競走馬になりました(" + o.sold() + "口が売れました)", now);
    }

    private void endOffer(Offer o, long now) {
        o.state = State.ENDED; o.closedMs = now;
        byHorse.remove(o.horseId);
        Horse h = data.horse(o.horseId);
        if (h != null && !h.clubId.isEmpty()) { h.clubId = ""; data.saveHorse(h); }
        save(o);
        for (String u : o.holders.keySet()) Notices.add(data.store, u, "info", "【一口】" + o.horseName + "が引退(または死亡)したため、一口は終了しました。配当合計 " + Money.fmt(o.earned.getOrDefault(u, 0L)), now);
        data.news.add("club", "「" + o.horseName + "」の一口馬主が終了(賞金合計 " + Money.fmt(o.totalPrize) + ")", "club:" + o.id, now);
    }

    // ------------------------------------------------------------------ 賞金の分配

    /** 払い出し。一口の馬の賞金なら出資者に分け、それ以外は普通に入金する。 */
    public void pay(Economy eco, Settlement.Payment pay, long now) {
        Offer o;
        synchronized (this) {
            load();
            o = pay.horseId.isEmpty() ? null : activeOf(pay.horseId);
        }
        if (o == null || o.state != State.ACTIVE || !pay.playerId.equals(o.ownerUuid) || o.sold() <= 0) { eco.deposit(pay.playerId, pay.amount); return; }
        synchronized (this) {
            long amount = pay.amount;
            long cut = amount * TradeSettings.l("club.ownerCutPct") / 100;
            long rest = amount - cut, given = 0;
            for (Map.Entry<String, Integer> e : o.holders.entrySet()) {
                long share = rest * e.getValue() / o.totalShares;
                if (share <= 0) continue;
                eco.deposit(e.getKey(), share);
                given += share;
                o.earned.merge(e.getKey(), share, Long::sum);
                Notices.add(data.store, e.getKey(), "result", "【一口】" + o.horseName + " " + pay.reason + " → 配当 +" + Money.fmt(share) + "(" + e.getValue() + "口)", now);
            }
            long ownerGets = amount - given;
            eco.deposit(o.ownerUuid, ownerGets);
            o.totalPrize += amount; o.ownerPrize += ownerGets;
            save(o);
        }
    }
}
