package com.keiba.core;

import com.keiba.core.CpuOwner.Cat;
import com.keiba.core.Enums.*;
import com.keiba.core.Ranch.Res;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * セール(競り)。会場ごとのスケジュールで「受付 → 搬入 → セール → 終了」と進む。
 *  受付: 馬主が馬と最低価格を出す(ゲーム内タブレット・Web)。コンピューター馬主も出す。
 *  搬入: 受け取り係が各牧場から馬を引き取って会場の放牧地へ放す(馬の居場所が SALE になる)。
 *  セール: 1頭ずつ 紹介 → 競り → 結果。入札はお金を預かる(上回られたら返す)。最低価格に届けば落札、届かなければ売れ残りで元の持ち主へ戻る。
 * 状態はすべてここ(時計駆動)。NPC・座席UI・Web は状態を見て動く。
 */
public final class Sales {
    public enum State { LISTING("出品受付中"), RECEIVING("搬入中"), AUCTION("セール中"), DONE("終了"), CANCELLED("中止");
        public final String label; State(String l) { label = l; } }
    public enum Phase { PRESENT("紹介"), BID("競り"), RESULT("結果");
        public final String label; Phase(String l) { label = l; } }
    public enum LotStatus { LISTED("出品中"), SOLD("落札"), UNSOLD("売れ残り"), WITHDRAWN("取り下げ");
        public final String label; LotStatus(String l) { label = l; } }

    public static final class Lot {
        public int no;
        public String horseId = "", horseName = "", sellerUuid = "", sellerName = "";
        public Cat cat = Cat.RACER;
        public long reserve, startPrice, bid;
        public String bidderUuid = "", bidderName = "";
        public int bids;
        public LotStatus status = LotStatus.LISTED;
        public long soldPrice;
        public String resultNote = "";
        /** CPU入札者の次の反応時刻(保存しない) */
        public final transient Map<String, Long> react = new HashMap<>();
        /** CPU入札者ごとの上限額(保存しない) */
        public final transient Map<String, Long> cpuMax = new HashMap<>();

        public boolean reserveMet() { return bid > 0 && bid >= reserve; }

        public Map<String, Object> toMap() {
            return Json.map("no", no, "horseId", horseId, "horseName", horseName, "sellerUuid", sellerUuid, "sellerName", sellerName,
                    "cat", cat.name(), "reserve", reserve, "startPrice", startPrice, "bid", bid, "bidderUuid", bidderUuid, "bidderName", bidderName,
                    "bids", bids, "status", status.name(), "soldPrice", soldPrice, "resultNote", resultNote);
        }
        public static Lot fromMap(Map<String, Object> m) {
            Lot l = new Lot();
            l.no = Json.i(m, "no", 0); l.horseId = Json.str(m, "horseId", ""); l.horseName = Json.str(m, "horseName", "");
            l.sellerUuid = Json.str(m, "sellerUuid", ""); l.sellerName = Json.str(m, "sellerName", "");
            Cat c = Trade.catParse(Json.str(m, "cat", "")); l.cat = c == null ? Cat.RACER : c;
            l.reserve = Json.l(m, "reserve", 0); l.startPrice = Json.l(m, "startPrice", 0); l.bid = Json.l(m, "bid", 0);
            l.bidderUuid = Json.str(m, "bidderUuid", ""); l.bidderName = Json.str(m, "bidderName", ""); l.bids = Json.i(m, "bids", 0);
            l.status = Json.en(m, "status", LotStatus.class, LotStatus.LISTED);
            l.soldPrice = Json.l(m, "soldPrice", 0); l.resultNote = Json.str(m, "resultNote", "");
            return l;
        }
    }

    public static final class Event {
        public String id = "", venueId = "", venueName = "";
        public State state = State.LISTING;
        public long createdMs, listingOpenMs, receivingMs, startMs, finishedMs;
        public List<Lot> lots = new ArrayList<>();
        public int cur = -1;
        public Phase phase = Phase.PRESENT;
        public long phaseStartMs, phaseEndMs;
        public int extendCount;
        public List<String> attendees = new ArrayList<>();   // 会場に来るコンピューター馬主のID
        public long seed;
        public String cancelReason = "";
        public int soldCount; public long soldTotal;

        public Lot lot() { return cur >= 0 && cur < lots.size() ? lots.get(cur) : null; }
        public boolean active() { return state == State.LISTING || state == State.RECEIVING || state == State.AUCTION; }

        public Map<String, Object> toMap() {
            List<Object> ls = new ArrayList<>(); for (Lot l : lots) ls.add(l.toMap());
            return Json.map("id", id, "venueId", venueId, "venueName", venueName, "state", state.name(), "createdMs", createdMs, "listingOpenMs", listingOpenMs,
                    "receivingMs", receivingMs, "startMs", startMs, "finishedMs", finishedMs, "lots", ls, "cur", cur, "phase", phase.name(),
                    "phaseStartMs", phaseStartMs, "phaseEndMs", phaseEndMs, "extendCount", extendCount, "attendees", new ArrayList<Object>(attendees),
                    "seed", seed, "cancelReason", cancelReason, "soldCount", soldCount, "soldTotal", soldTotal);
        }
        public static Event fromMap(Map<String, Object> m) {
            Event e = new Event();
            e.id = Json.str(m, "id", ""); e.venueId = Json.str(m, "venueId", ""); e.venueName = Json.str(m, "venueName", "");
            e.state = Json.en(m, "state", State.class, State.DONE);
            e.createdMs = Json.l(m, "createdMs", 0); e.listingOpenMs = Json.l(m, "listingOpenMs", 0); e.receivingMs = Json.l(m, "receivingMs", 0);
            e.startMs = Json.l(m, "startMs", 0); e.finishedMs = Json.l(m, "finishedMs", 0);
            for (Object o : Json.list(m, "lots")) e.lots.add(Lot.fromMap(Json.obj0(o)));
            e.cur = Json.i(m, "cur", -1); e.phase = Json.en(m, "phase", Phase.class, Phase.PRESENT);
            e.phaseStartMs = Json.l(m, "phaseStartMs", 0); e.phaseEndMs = Json.l(m, "phaseEndMs", 0); e.extendCount = Json.i(m, "extendCount", 0);
            for (Object o : Json.list(m, "attendees")) e.attendees.add(o.toString());
            e.seed = Json.l(m, "seed", 0); e.cancelReason = Json.str(m, "cancelReason", "");
            e.soldCount = Json.i(m, "soldCount", 0); e.soldTotal = Json.l(m, "soldTotal", 0);
            return e;
        }
    }

    public final GameData data;
    public final Economy eco;
    public final Trade trade;
    public CpuOwners cpus;
    /** 進行の節目(Minecraft の NPC・看板用)。種類: open / receiving / auction / lot_start / lot_bid / lot_end / done / cancel */
    public volatile BiConsumer<Event, String> hook = (e, k) -> {};

    private final Map<String, SaleVenue> venues = new ConcurrentHashMap<>();
    private final Map<String, Event> events = new ConcurrentHashMap<>();
    private final Random idRng = new Random();
    private static int KEEP_DONE() { return TradeSettings.i("keep.salesDone"); }

    public Sales(GameData data, Economy eco, Trade trade) { this.data = data; this.eco = eco; this.trade = trade; }

    // ------------------------------------------------------------------ 読み込み・会場

    public synchronized void load(long now) {
        venues.clear(); events.clear();
        for (String id : data.store.ids(Store.NS_SALEVENUES)) {
            Map<String, Object> m = data.store.getMap(Store.NS_SALEVENUES, id);
            if (m != null) { SaleVenue v = SaleVenue.fromMap(m); if (!v.id.isEmpty()) venues.put(v.id, v); }
        }
        for (String id : data.store.ids(Store.NS_SALES)) {
            Map<String, Object> m = data.store.getMap(Store.NS_SALES, id);
            if (m != null) { Event e = Event.fromMap(m); if (!e.id.isEmpty()) events.put(e.id, e); }
        }
    }

    public List<SaleVenue> venues() {
        List<SaleVenue> l = new ArrayList<>(venues.values()); l.sort(Comparator.comparing(v -> v.id)); return l;
    }
    public SaleVenue venue(String id) { return venues.get(id); }

    public synchronized SaleVenue saveVenue(SaleVenue v) {
        if (v.id == null || v.id.isEmpty()) {
            int n = venues.size() + 1;
            while (venues.containsKey("hall" + n)) n++;
            v.id = "hall" + n;
        }
        if (!v.id.matches("[A-Za-z0-9_\\-]{1,32}")) throw new IllegalArgumentException("会場IDは英数字・_・-の32文字までです");
        if (v.name == null || v.name.trim().isEmpty()) v.name = "セール会場";
        v.name = v.name.trim(); if (v.name.length() > 24) v.name = v.name.substring(0, 24);
        v.maxLots = Math.max(1, Math.min(200, v.maxLots)); v.listingMin = Math.max(1, Math.min(7 * 1440, v.listingMin));
        v.minReserve = Math.max(Money.MIN_PRICE, v.minReserve);
        venues.put(v.id, v);
        data.store.putMap(Store.NS_SALEVENUES, v.id, v.toMap());
        return v;
    }

    /** 会場を消す。開催中・受付中のセールは中止する。 */
    public synchronized void deleteVenue(String id, long now) {
        for (Event e : new ArrayList<>(events.values())) if (e.venueId.equals(id) && e.active()) cancel(e, "会場が閉鎖されました", now);
        venues.remove(id);
        data.store.delete(Store.NS_SALEVENUES, id);
    }

    // ------------------------------------------------------------------ 照会

    public synchronized Event get(String id) { return events.get(id); }

    public synchronized List<Event> events() {
        List<Event> l = new ArrayList<>(events.values());
        l.sort(Comparator.comparingLong((Event e) -> e.startMs).reversed());
        return l;
    }

    public synchronized List<Event> activeEvents() {
        List<Event> l = new ArrayList<>();
        for (Event e : events.values()) if (e.active()) l.add(e);
        l.sort(Comparator.comparingLong(e -> e.startMs));
        return l;
    }

    /** いま出品を受け付けているセールのうち、この馬を出せるもの。 */
    public synchronized List<Event> listableFor(Horse h, long now) {
        List<Event> out = new ArrayList<>();
        for (Event e : activeEvents()) {
            if (e.state != State.LISTING) continue;
            SaleVenue v = venues.get(e.venueId);
            if (v == null || !v.enabled) continue;
            if (v.accepts(h, now) == null && e.lots.size() < v.maxLots) out.add(e);
        }
        return out;
    }

    public synchronized Event activeAt(String venueId) {
        for (Event e : activeEvents()) if (e.venueId.equals(venueId)) return e;
        return null;
    }

    private void save(Event e) { data.store.putMap(Store.NS_SALES, e.id, e.toMap()); }

    /** スポーツ紙(Desk)用の2つ目の合図。種類は hook と同じ。 */
    public volatile BiConsumer<Event, String> newsHook = (e, k) -> {};

    private void fire(Event e, String kind) {
        try { hook.accept(e, kind); } catch (RuntimeException ignored) { }
        try { newsHook.accept(e, kind); } catch (RuntimeException ignored) { }
    }

    // ------------------------------------------------------------------ 開催の作成

    private Event create(SaleVenue v, long startMs, long now) {
        Event e = new Event();
        e.venueId = v.id; e.venueName = v.name; e.startMs = startMs; e.createdMs = now;
        e.id = v.id + "-" + startMs;
        e.listingOpenMs = Math.max(now, startMs - v.listingMin * 60_000L);
        e.receivingMs = Math.max(e.listingOpenMs, startMs - TradeSettings.l("sales.receiveSec") * 1000L);
        e.seed = new Random(startMs ^ v.id.hashCode() ^ idRng.nextLong()).nextLong();
        events.put(e.id, e);
        save(e);
        if (cpus != null) { try { cpus.onSaleOpen(e, v, now); } catch (RuntimeException ex) { /* CPUの出品に失敗しても開催は続ける */ } }
        fire(e, "open");
        return e;
    }

    /** 管理者・コマンドからの開催。開始は startInMin 分後(搬入時間より短ければ延ばす)。 */
    public synchronized Res openNow(String venueId, int startInMin, long now) {
        SaleVenue v = venues.get(venueId);
        if (v == null) return Res.fail("その会場はありません");
        if (activeAt(venueId) != null) return Res.fail("この会場ではすでにセールが進行中です");
        long minAhead = TradeSettings.l("sales.receiveSec") * 1000L + 30_000L;
        long start = now + Math.max(minAhead, startInMin * 60_000L);
        while (events.containsKey(venueId + "-" + start)) start += 1000;
        Event e = create(v, start, now);
        return Res.ok(v.name + "のセールを開催します(受付中・開始 " + new java.text.SimpleDateFormat("HH:mm").format(new Date(start)) + ")。ID=" + e.id);
    }

    // ------------------------------------------------------------------ 出品

    /** 出品する。最低価格(reserve)つき。 */
    public synchronized Res list(String eventId, String uuid, String name, String horseId, long reserve, long now) {
        Event e = events.get(eventId);
        if (e == null) return Res.fail("そのセールはありません");
        if (e.state != State.LISTING || now >= e.receivingMs) return Res.fail("出品の受付は終了しました");
        SaleVenue v = venues.get(e.venueId);
        if (v == null || !v.enabled) return Res.fail("この会場は休止中です");
        Horse h = data.horse(horseId);
        if (h == null || !uuid.equals(h.ownerUuid)) return Res.fail("あなたの馬ではありません");
        if (!h.clubId.isEmpty()) return Res.fail("一口馬主・シンジケートの馬は売れません(引退・終了するまで)");
        String busy = trade.raceBusy(h, now);   // レースに出ている間は売買できない(受付中の登録だけなら、出品するとき自動で取り消す)
        if (busy != null) return Res.fail(busy);
        String why = v.accepts(h, now);
        if (why != null) return Res.fail(why);
        if (e.lots.size() >= v.maxLots) return Res.fail("出品枠がいっぱいです(" + v.maxLots + "頭)");
        int mine = 0; for (Lot l : e.lots) if (l.sellerUuid.equals(uuid) && l.status == LotStatus.LISTED) mine++;
        int per = TradeSettings.i("sales.maxPerSeller");
        if (cpus != null && CpuOwner.isCpu(uuid)) { CpuOwner so = cpus.get(uuid.substring(CpuOwner.PREFIX.length())); if (so != null && so.isFarm()) per = TradeSettings.i("farm.salePerSeller"); }
        if (mine >= per) return Res.fail("1回のセールに出せるのは" + per + "頭までです");
        if (reserve < Math.max(Money.MIN_PRICE, v.minReserve)) return Res.fail("最低価格は" + Money.fmt(Math.max(Money.MIN_PRICE, v.minReserve)) + "以上にしてください");
        if (reserve > Money.MAX_PRICE) return Res.fail("最低価格が高すぎます");
        if (h.pregnantUntilMs > 0 && h.pregnantUntilMs - now < 3_600_000L) return Res.fail("出産が近いため、セールには出せません");
        String rel = trade.releaseFromRaces(h, now);   // 受付中の出走登録を取り消す(登録料は返金)
        if (rel != null) return Res.fail(rel);
        h = data.horse(horseId);   // 登録の取り消しで馬のデータが書き換わったので、読み直す
        Lot l = new Lot();
        l.horseId = h.id; l.horseName = h.name; l.sellerUuid = uuid; l.sellerName = name == null ? "" : name;
        Cat c = CpuOwner.catOf(h, now, Training.CFG.yearMs); l.cat = c == null ? Cat.RACER : c;
        l.reserve = reserve; l.startPrice = Math.max(Money.MIN_PRICE, Math.round(reserve * TradeSettings.get("sales.startPriceRatio")));
        e.lots.add(l);
        l.no = e.lots.size();
        h.saleRef = "sale:" + e.id;
        data.saveHorse(h);
        save(e);
        data.kpi.log("sale_list", uuid, name, h.id, reserve, e.venueName, "sys", now);
        Map<String, Object> adv = Valuation.priceAdvice(data, h, "sale", reserve, now);
        return Res.ok(h.name + "を" + e.venueName + "のセールに出品しました(最低価格 " + Money.fmt(reserve) + ")。" + adv.get("comment"));
    }

    /** 受付中の取り下げ。 */
    public synchronized Res withdraw(String eventId, String uuid, String horseId, long now) {
        Event e = events.get(eventId);
        if (e == null) return Res.fail("そのセールはありません");
        if (e.state != State.LISTING || now >= e.receivingMs) return Res.fail("搬入が始まったため取り下げできません");
        Lot l = null; for (Lot x : e.lots) if (x.horseId.equals(horseId) && x.status == LotStatus.LISTED) l = x;
        if (l == null || !l.sellerUuid.equals(uuid)) return Res.fail("出品がありません");
        e.lots.remove(l);
        for (int i = 0; i < e.lots.size(); i++) e.lots.get(i).no = i + 1;
        Horse h = data.horse(horseId);
        if (h != null) { h.saleRef = ""; data.saveHorse(h); }
        save(e);
        return Res.ok(l.horseName + "の出品を取り下げました");
    }

    /** 出品済みの最低価格を変える(受付中のみ)。 */
    public synchronized Res reprice(String eventId, String uuid, String horseId, long reserve, long now) {
        Event e = events.get(eventId);
        if (e == null || e.state != State.LISTING || now >= e.receivingMs) return Res.fail("価格を変えられる期間は終わりました");
        SaleVenue v = venues.get(e.venueId);
        for (Lot l : e.lots) if (l.horseId.equals(horseId) && l.status == LotStatus.LISTED) {
            if (!l.sellerUuid.equals(uuid)) return Res.fail("あなたの出品ではありません");
            if (v != null && reserve < Math.max(Money.MIN_PRICE, v.minReserve)) return Res.fail("最低価格は" + Money.fmt(Math.max(Money.MIN_PRICE, v.minReserve)) + "以上にしてください");
            l.reserve = reserve; l.startPrice = Math.max(Money.MIN_PRICE, Math.round(reserve * TradeSettings.get("sales.startPriceRatio")));
            save(e);
            Horse h = data.horse(horseId);
            return Res.ok("最低価格を" + Money.fmt(reserve) + "に変えました。" + (h == null ? "" : Valuation.priceAdvice(data, h, "sale", reserve, now).get("comment")));
        }
        return Res.fail("出品がありません");
    }

    // ------------------------------------------------------------------ 入札

    public static long minNextBid(Lot l) {
        if (l.bid <= 0) return l.startPrice;
        long inc = Math.max(TradeSettings.l("sales.minIncrement"), Math.round(l.bid * TradeSettings.get("sales.minIncrementPct") / 100.0));
        return l.bid + inc;
    }

    public synchronized Res bid(String eventId, String uuid, String name, long amount, long now) {
        Event e = events.get(eventId);
        if (e == null) return Res.fail("そのセールはありません");
        if (e.state != State.AUCTION) return Res.fail("セールは進行中ではありません");
        Lot l = e.lot();
        if (l == null || e.phase != Phase.BID || now >= e.phaseEndMs) return Res.fail("いまは入札できません(競りの時間ではありません)");
        if (l.sellerUuid.equals(uuid)) return Res.fail("自分の馬には入札できません");
        long min = minNextBid(l);
        if (amount < min) return Res.fail("入札額が足りません(" + Money.fmt(min) + "以上)");
        if (amount > Money.MAX_PRICE) return Res.fail("入札額が大きすぎます");
        if (l.bidderUuid.equals(uuid)) return Res.fail("すでにあなたが最高額です");
        Horse h = data.horse(l.horseId);
        if (h == null) return Res.fail("馬が見つかりません");
        String cap = trade.canHold(uuid, h, now);
        if (cap != null) return Res.fail(cap);
        if (!eco.withdraw(uuid, amount)) return Res.fail("所持金が足りません(" + Money.fmt(amount) + ")");
        if (!l.bidderUuid.isEmpty() && l.bid > 0) {
            eco.deposit(l.bidderUuid, l.bid);
            trade.tell(l.bidderUuid, "warn", "【" + e.venueName + "】" + l.horseName + "は上回られました(" + Money.fmt(amount) + ")。預けた" + Money.fmt(l.bid) + "は返しました", now);
        }
        l.bid = amount; l.bidderUuid = uuid; l.bidderName = name == null ? "" : name; l.bids++;
        // 終了間際の入札は延長
        long window = TradeSettings.l("sales.extendWindowSec") * 1000L;
        if (window > 0 && e.phaseEndMs - now <= window && e.extendCount < TradeSettings.i("sales.maxExtend")) {
            e.phaseEndMs += TradeSettings.l("sales.extendSec") * 1000L; e.extendCount++;
        }
        save(e);
        data.kpi.log("sale_bid", uuid, name, l.horseId, amount, l.horseName, "sys", now);
        fire(e, "lot_bid");
        return Res.ok(l.horseName + "に" + Money.fmt(amount) + "で入札しました" + (l.reserveMet() ? "" : "(最低価格にはまだ届いていません)"));
    }

    // ------------------------------------------------------------------ 進行

    public synchronized void tick(long now) {
        // 1) 定期開催の作成
        for (SaleVenue v : venues.values()) {
            if (!v.enabled) continue;
            if (activeAt(v.id) != null) continue;
            long next = v.nextStart(now);
            if (next < 0 || now < next - v.listingMin * 60_000L) continue;
            if (events.containsKey(v.id + "-" + next)) continue;   // 作成済み(中止したものも含む)
            create(v, next, now);
        }
        // 2) 進行
        for (Event e : new ArrayList<>(events.values())) {
            if (!e.active()) continue;
            if (e.state == State.LISTING) { try { reconcileLots(e, now); } catch (RuntimeException ex) { /* 整理の失敗は進行を止めない */ } }
            try { advance(e, now); } catch (RuntimeException ex) { cancel(e, "内部エラーのため中止しました", now); }
        }
        prune();
    }

    /** 出品受付中のあいだに、出品馬の区分(引退・種付け/繁殖入りなど)が変わったときの整理。受付が終わったあと(搬入以降)は、そのまま進める。 */
    private void reconcileLots(Event e, long now) {
        boolean changed = false;
        for (Iterator<Lot> it = e.lots.iterator(); it.hasNext(); ) {
            Lot l = it.next();
            if (l.status != LotStatus.LISTED) continue;
            Horse h = data.horse(l.horseId);
            if (h == null || h.deceased || !h.ownerUuid.equals(l.sellerUuid) || !h.saleRef.equals("sale:" + e.id)) continue;   // 従来どおり搬入のときに外す
            Cat nowCat = CpuOwner.catOf(h, now, Training.CFG.yearMs);
            if (nowCat == l.cat) continue;
            if (nowCat == null || Trade.cancelOnLifeChange()) {
                it.remove(); changed = true;
                h.saleRef = ""; data.saveHorse(h);
                trade.tell(l.sellerUuid, "info", "【" + e.venueName + "】" + l.horseName + "は" + (nowCat == null ? "売買できない状態" : l.cat.label + "から" + nowCat.label + "に") + "なったため、セールへの出品を取り下げました(馬の変化はそのまま反映されています)", now);
            } else { l.cat = nowCat; changed = true; }
        }
        if (changed) { for (int i = 0; i < e.lots.size(); i++) e.lots.get(i).no = i + 1; save(e); }
    }

    private void advance(Event e, long now) {
        if (e.state == State.LISTING && now >= e.receivingMs) beginReceiving(e, now);
        if (e.state == State.RECEIVING && now >= e.startMs) beginAuction(e, now);
        if (e.state != State.AUCTION) return;
        Lot l = e.lot();
        if (l == null) { startLot(e, 0, now); return; }
        if (e.phase == Phase.PRESENT && now >= e.phaseEndMs) {
            e.phase = Phase.BID; e.phaseStartMs = now; e.phaseEndMs = now + TradeSettings.l("sales.bidSec") * 1000L; e.extendCount = 0;
            save(e); fire(e, "lot_bid");
        } else if (e.phase == Phase.BID) {
            if (cpus != null) { try { cpus.bidTick(e, l, now); } catch (RuntimeException ex) { /* CPU入札の失敗は競りを止めない */ } }
            if (now >= e.phaseEndMs) closeLot(e, l, now);
        } else if (e.phase == Phase.RESULT && now >= e.phaseEndMs) {
            if (e.cur + 1 < e.lots.size()) startLot(e, e.cur + 1, now); else finish(e, now);
        }
    }

    private void beginReceiving(Event e, long now) {
        SaleVenue v = venues.get(e.venueId);
        int min = TradeSettings.i("sales.minLots");
        if (e.lots.size() < min) { cancel(e, "出品が少なく(" + e.lots.size() + "頭)、中止になりました", now); return; }
        // 出品馬を牧場から会場へ(馬の居場所を SALE に)
        for (Lot l : e.lots) {
            Horse h = data.horse(l.horseId);
            if (h == null || h.deceased || !h.saleRef.equals("sale:" + e.id)) { l.status = LotStatus.WITHDRAWN; l.resultNote = "出品できなくなりました"; continue; }
            h.location = Location.SALE;
            data.saveHorse(h);
            try { trade.onMoved.accept(h, h.ownerUuid, h.ownerUuid); } catch (RuntimeException ignored) { }
        }
        e.lots.removeIf(x -> x.status == LotStatus.WITHDRAWN);
        if (e.lots.size() < min) { cancel(e, "出品が少なく中止になりました", now); return; }
        // 目玉は最後に: 最低価格の安い順
        e.lots.sort(Comparator.comparingLong((Lot x) -> x.reserve).thenComparing(x -> x.horseId));
        for (int i = 0; i < e.lots.size(); i++) e.lots.get(i).no = i + 1;
        e.state = State.RECEIVING;
        save(e); fire(e, "receiving");
    }

    private void beginAuction(Event e, long now) {
        e.state = State.AUCTION; e.cur = -1;
        if (cpus != null) { try { e.attendees = cpus.pickAttendees(e, now); cpus.planSale(e, now); } catch (RuntimeException ex) { e.attendees = new ArrayList<>(); } }
        save(e); fire(e, "auction");
        startLot(e, 0, now);
    }

    private void startLot(Event e, int idx, long now) {
        e.cur = idx; e.phase = Phase.PRESENT; e.phaseStartMs = now; e.phaseEndMs = now + TradeSettings.l("sales.presentSec") * 1000L; e.extendCount = 0;
        save(e); fire(e, "lot_start");
    }

    private void closeLot(Event e, Lot l, long now) {
        Horse h = data.horse(l.horseId);
        boolean sold = h != null && l.bid > 0 && l.bid >= l.reserve && !l.bidderUuid.isEmpty() && h.registeredRaceId.isEmpty();   // レースに出ている馬は成立させない
        if (sold) {
            long fee = Math.round(l.bid * TradeSettings.get("sales.commissionPct") / 100.0);
            long net = l.bid - fee;
            eco.deposit(l.sellerUuid, net);
            trade.transfer(h, l.bidderUuid, l.bidderName.isEmpty() ? trade.nameOf(l.bidderUuid) : l.bidderName, now);
            l.status = LotStatus.SOLD; l.soldPrice = l.bid;
            l.resultNote = "落札 " + Money.fmt(l.bid) + "(手数料 " + Money.fmt(fee) + ")";
            e.soldCount++; e.soldTotal += l.bid;
            trade.tell(l.sellerUuid, "result", "【" + e.venueName + "】" + l.horseName + "が" + Money.fmt(l.bid) + "で落札されました!手数料 " + Money.fmt(fee) + "を引いた" + Money.fmt(net) + "を受け取りました(買い手: " + l.bidderName + ")", now);
            trade.tell(l.bidderUuid, "result", "【" + e.venueName + "】" + l.horseName + "を" + Money.fmt(l.bid) + "で落札しました!あなたの牧場に迎えます", now);
            data.kpi.log("sale_sold", l.sellerUuid, l.sellerName, l.horseId, l.bid, "→" + l.bidderName, "sys", now);
            trade.deal(l.sellerUuid, l.bidderUuid, h, l.bid, "sale", now);
        } else {
            if (l.bid > 0 && !l.bidderUuid.isEmpty()) {
                eco.deposit(l.bidderUuid, l.bid);
                trade.tell(l.bidderUuid, "info", "【" + e.venueName + "】" + l.horseName + "は最低価格に届かず売れ残りました。預けた" + Money.fmt(l.bid) + "は返しました", now);
            }
            l.status = LotStatus.UNSOLD;
            l.resultNote = l.bid > 0 ? "最高額 " + Money.fmt(l.bid) + "(最低価格 " + Money.fmt(l.reserve) + "に届かず)" : "入札なし";
            if (h != null) trade.giveBack(h, now);
            trade.tell(l.sellerUuid, "info", "【" + e.venueName + "】" + l.horseName + "は売れ残りました(" + l.resultNote + ")。馬は牧場に戻ります", now);
        }
        e.phase = Phase.RESULT; e.phaseStartMs = now; e.phaseEndMs = now + TradeSettings.l("sales.resultSec") * 1000L;
        save(e); fire(e, "lot_end");
    }

    private void finish(Event e, long now) {
        e.state = State.DONE; e.finishedMs = now;
        save(e); fire(e, "done");
    }

    /** 中止: 預かったお金を返し、馬を元の持ち主へ戻す。 */
    public synchronized void cancel(Event e, String reason, long now) {
        if (!e.active()) return;
        for (Lot l : e.lots) {
            if (l.status != LotStatus.LISTED) continue;
            if (l.bid > 0 && !l.bidderUuid.isEmpty()) { eco.deposit(l.bidderUuid, l.bid); trade.tell(l.bidderUuid, "info", "【" + e.venueName + "】セールが中止になり、預けた" + Money.fmt(l.bid) + "を返しました", now); l.bid = 0; l.bidderUuid = ""; l.bidderName = ""; }
            Horse h = data.horse(l.horseId);
            if (h != null && h.saleRef.equals("sale:" + e.id)) trade.giveBack(h, now);
            l.status = LotStatus.WITHDRAWN; l.resultNote = "セール中止";
            trade.tell(l.sellerUuid, "warn", "【" + e.venueName + "】" + reason + "。" + l.horseName + "は牧場に戻ります", now);
        }
        e.state = State.CANCELLED; e.cancelReason = reason; e.finishedMs = now;
        save(e); fire(e, "cancel");
    }

    public synchronized Res cancelEvent(String id, long now) {
        Event e = events.get(id);
        if (e == null) return Res.fail("そのセールはありません");
        if (!e.active()) return Res.fail("すでに終わっています");
        cancel(e, "管理者がセールを中止しました", now);
        return Res.ok("中止しました");
    }

    /**
     * 管理者の進行スキップ。step:
     * "receiving" = 出品の受付を締め切る / "auction" = 競りをいま始める(受付も締め切る) /
     * "lot" = いまの馬の段階を進める(紹介→競り、競り→この馬を即決着、結果→次の馬へ) / "finish" = 残りの馬を飛ばして終わらせる。
     * 成功なら Res.ok、できないときは理由。
     */
    public synchronized Res skip(String eventId, String step, long now) {
        Event e = events.get(eventId);
        if (e == null) return Res.fail("そのセールはありません");
        if (!e.active()) return Res.fail("このセールはもう終わっています");
        int min = TradeSettings.i("sales.minLots");
        switch (step == null ? "" : step) {
            case "receiving":
                if (e.state != State.LISTING) return Res.fail("出品の受付はもう終わっています");
                if (e.lots.size() < min) return Res.fail("出品が少なすぎます(" + e.lots.size() + "頭/最低" + min + "頭)。このまま締め切ると中止になります");
                e.receivingMs = now;
                break;
            case "auction":
                if (e.state != State.LISTING && e.state != State.RECEIVING) return Res.fail("競りはもう始まっています");
                if (e.state == State.LISTING && e.lots.size() < min) return Res.fail("出品が少なすぎます(" + e.lots.size() + "頭/最低" + min + "頭)。このまま始めると中止になります");
                e.receivingMs = Math.min(e.receivingMs, now);
                e.startMs = now;
                break;
            case "lot":
                if (e.state != State.AUCTION) return Res.fail("競りが始まっていません");
                if (e.lot() == null) return Res.fail("いまは馬が出ていません");
                e.phaseEndMs = now; // 紹介→競り(次のtick)、競り→決着、結果→次の馬
                break;
            case "finish":
                if (e.state != State.AUCTION) return Res.fail("競りが始まっていません");
                // いまの馬は決着させ、残りの馬は出品者へ返して終わる
                Lot cur = e.lot();
                if (cur != null && e.phase != Phase.RESULT && cur.status == LotStatus.LISTED) closeLot(e, cur, now);
                for (int i = e.cur + 1; i < e.lots.size(); i++) {
                    Lot l = e.lots.get(i);
                    if (l.status != LotStatus.LISTED) continue;
                    Horse h = data.horse(l.horseId);
                    if (l.bid > 0 && !l.bidderUuid.isEmpty()) { eco.deposit(l.bidderUuid, l.bid); l.bid = 0; l.bidderUuid = ""; l.bidderName = ""; }
                    if (h != null && h.saleRef.equals("sale:" + e.id)) trade.giveBack(h, now);
                    l.status = LotStatus.WITHDRAWN; l.resultNote = "管理者が競りを終了(出品取り下げ)";
                    trade.tell(l.sellerUuid, "info", "【" + e.venueName + "】セールが途中で終了し、" + l.horseName + "は牧場に戻ります", now);
                }
                finish(e, now);
                save(e);
                return Res.ok("残りの馬を飛ばして、セールを終わらせました");
            default:
                return Res.fail("スキップの種類が正しくありません");
        }
        save(e);
        try { advance(e, now); } catch (RuntimeException ex) { cancel(e, "内部エラーのため中止しました", now); }
        return Res.ok("進めました");
    }

    private void prune() {
        List<Event> done = new ArrayList<>();
        for (Event e : events.values()) if (!e.active()) done.add(e);
        if (done.size() <= KEEP_DONE()) return;
        done.sort(Comparator.comparingLong(e -> e.startMs));
        for (int i = 0; i < done.size() - KEEP_DONE(); i++) { events.remove(done.get(i).id); data.store.delete(Store.NS_SALES, done.get(i).id); }
    }

    // ------------------------------------------------------------------ 画面用

    public synchronized Map<String, Object> eventSummary(Event e, long now) {
        SaleVenue v = venues.get(e.venueId);
        Lot cl = e.lot();
        return Json.map("id", e.id, "venueId", e.venueId, "venueName", e.venueName, "state", e.state.name(), "stateLabel", e.state.label,
                "startMs", e.startMs, "receivingMs", e.receivingMs, "listingOpenMs", e.listingOpenMs, "finishedMs", e.finishedMs,
                "lotCount", e.lots.size(), "cur", e.cur, "phase", e.phase.name(), "phaseLabel", e.phase.label, "phaseEndMs", e.phaseEndMs,
                "condition", v == null ? "" : v.conditionText(), "schedule", v == null ? "" : v.scheduleText(),
                "soldCount", e.soldCount, "soldTotal", e.soldTotal, "cancelReason", e.cancelReason,
                "currentHorse", cl == null ? "" : cl.horseName, "attendees", e.attendees.size());
    }

    /** 1頭分の画面表示。viewer が売り手なら最低価格も見える。他人の馬は能力を出さず、牧場レベルに応じたコメントだけ。 */
    public synchronized Map<String, Object> lotView(Event e, Lot l, String viewer, boolean admin, long now) {
        boolean mine = viewer != null && viewer.equals(l.sellerUuid);
        Horse h = data.horse(l.horseId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("no", l.no); m.put("horseId", l.horseId); m.put("name", l.horseName); m.put("cat", l.cat.name()); m.put("catLabel", l.cat.label);
        m.put("seller", l.sellerName); m.put("mine", mine); m.put("status", l.status.name()); m.put("statusLabel", l.status.label);
        m.put("startPrice", l.startPrice); m.put("bid", l.bid); m.put("bids", l.bids); m.put("bidder", l.bidderName);
        m.put("minNext", minNextBid(l)); m.put("reserveMet", l.reserveMet());
        if (mine || admin) m.put("reserve", l.reserve);
        m.put("soldPrice", l.soldPrice); m.put("note", l.resultNote);
        boolean leading = viewer != null && !viewer.isEmpty() && viewer.equals(l.bidderUuid);
        m.put("leading", leading);
        if (h != null) {
            Map<String, Object> pub = mine || admin ? Appraisal.publicInfo(data, h, now) : Appraisal.view(data, h, viewer, now);
            m.put("horse", pub);
            if (mine) m.put("advice", Valuation.priceAdvice(data, h, "sale", l.reserve, now));
        }
        return m;
    }

    public synchronized Map<String, Object> eventView(Event e, String viewer, boolean admin, long now) {
        Map<String, Object> m = new LinkedHashMap<>(eventSummary(e, now));
        List<Object> ls = new ArrayList<>();
        for (Lot l : e.lots) ls.add(lotView(e, l, viewer, admin, now));
        m.put("lots", ls);
        return m;
    }
}
