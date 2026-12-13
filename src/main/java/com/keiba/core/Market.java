package com.keiba.core;

import com.keiba.core.CpuOwner.Cat;
import com.keiba.core.Ranch.Res;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 売買サイト。タブレット・Webから、馬を直接売り買いする(相場の目安つき)。特定のユーザーだけが買える限定出品もできる。
 * 他人の馬の能力は見えず、牧場レベルに応じたコメントだけが出る(Appraisal)。売れたら売り手にお知らせ(Web・ゲーム内)。
 */
public final class Market {
    public enum Status { OPEN("販売中"), SOLD("成立"), CANCELLED("取り下げ"), EXPIRED("期限切れ");
        public final String label; Status(String l) { label = l; } }

    public static final class Listing {
        public String id = "", horseId = "", horseName = "", sellerUuid = "", sellerName = "";
        public Cat cat = Cat.RACER;
        public long price, createdMs, expiresMs, soldMs, soldPrice;
        /** 買える人(UUID)。空なら誰でも */
        public List<String> buyers = new ArrayList<>();
        public List<String> buyerNames = new ArrayList<>();
        public Status status = Status.OPEN;
        public String buyerUuid = "", buyerName = "";

        public boolean restricted() { return !buyers.isEmpty(); }

        public Map<String, Object> toMap() {
            return Json.map("id", id, "horseId", horseId, "horseName", horseName, "sellerUuid", sellerUuid, "sellerName", sellerName,
                    "cat", cat.name(), "price", price, "createdMs", createdMs, "expiresMs", expiresMs, "soldMs", soldMs, "soldPrice", soldPrice,
                    "buyers", new ArrayList<Object>(buyers), "buyerNames", new ArrayList<Object>(buyerNames),
                    "status", status.name(), "buyerUuid", buyerUuid, "buyerName", buyerName);
        }
        public static Listing fromMap(Map<String, Object> m) {
            Listing l = new Listing();
            l.id = Json.str(m, "id", ""); l.horseId = Json.str(m, "horseId", ""); l.horseName = Json.str(m, "horseName", "");
            l.sellerUuid = Json.str(m, "sellerUuid", ""); l.sellerName = Json.str(m, "sellerName", "");
            Cat c = Trade.catParse(Json.str(m, "cat", "")); l.cat = c == null ? Cat.RACER : c;
            l.price = Json.l(m, "price", 0); l.createdMs = Json.l(m, "createdMs", 0); l.expiresMs = Json.l(m, "expiresMs", 0);
            l.soldMs = Json.l(m, "soldMs", 0); l.soldPrice = Json.l(m, "soldPrice", 0);
            for (Object o : Json.list(m, "buyers")) l.buyers.add(o.toString());
            for (Object o : Json.list(m, "buyerNames")) l.buyerNames.add(o.toString());
            l.status = Json.en(m, "status", Status.class, Status.CANCELLED);
            l.buyerUuid = Json.str(m, "buyerUuid", ""); l.buyerName = Json.str(m, "buyerName", "");
            return l;
        }
    }

    public final GameData data;
    public final Economy eco;
    public final Trade trade;
    private final Map<String, Listing> listings = new ConcurrentHashMap<>();
    private final Random rnd = new Random();
    private static int KEEP_CLOSED() { return TradeSettings.i("keep.marketClosed"); }

    /** スポーツ紙(Desk)用の合図。種類: listed(出品) / bought(購入)。 */
    public volatile java.util.function.BiConsumer<Listing, String> newsHook = (l, k) -> {};

    public Market(GameData data, Economy eco, Trade trade) { this.data = data; this.eco = eco; this.trade = trade; }

    public synchronized void load(long now) {
        listings.clear();
        for (String id : data.store.ids(Store.NS_LISTINGS)) {
            Map<String, Object> m = data.store.getMap(Store.NS_LISTINGS, id);
            if (m != null) { Listing l = Listing.fromMap(m); if (!l.id.isEmpty()) listings.put(l.id, l); }
        }
    }

    private void save(Listing l) { data.store.putMap(Store.NS_LISTINGS, l.id, l.toMap()); }

    public synchronized Listing get(String id) { return listings.get(id); }

    public synchronized List<Listing> all() {
        List<Listing> l = new ArrayList<>(listings.values());
        l.sort(Comparator.comparingLong((Listing x) -> x.createdMs).reversed());
        return l;
    }

    public synchronized List<Listing> open() {
        List<Listing> l = new ArrayList<>();
        for (Listing x : all()) if (x.status == Status.OPEN) l.add(x);
        return l;
    }

    public synchronized List<Listing> openOf(String seller) {
        List<Listing> l = new ArrayList<>();
        for (Listing x : open()) if (x.sellerUuid.equals(seller)) l.add(x);
        return l;
    }

    /** viewer から見える販売中の出品(限定出品は対象者・売り手・管理者だけ)。 */
    public synchronized List<Listing> visibleTo(String viewer, boolean admin) {
        List<Listing> l = new ArrayList<>();
        for (Listing x : open()) {
            if (admin || !x.restricted() || x.sellerUuid.equals(viewer) || x.buyers.contains(viewer)) l.add(x);
        }
        return l;
    }

    // ------------------------------------------------------------------ 出品・取り下げ

    /** buyers: 限定出品の買い手UUID(空=誰でも)。hours: 有効時間(0=既定)。 */
    public synchronized Res list(String uuid, String name, String horseId, long price, List<String> buyers, List<String> buyerNames, int hours, long now) {
        Horse h = data.horse(horseId);
        if (h == null || !uuid.equals(h.ownerUuid)) return Res.fail("あなたの馬ではありません");
        if (h.deceased) return Res.fail("この馬は亡くなっています");
        if (!h.saleRef.isEmpty()) return Res.fail("すでに売りに出しています");
        if (!h.clubId.isEmpty()) return Res.fail("一口馬主・シンジケートの馬は売れません(引退・終了するまで)");
        String busy = trade.raceBusy(h, now);   // レースに出ている間は売買できない(受付中の登録だけなら、出品するとき自動で取り消す)
        if (busy != null) return Res.fail(busy);
        if (h.location != Enums.Location.FARM) return Res.fail("牧場にいない馬は出品できません");
        Cat c = CpuOwner.catOf(h, now, Training.CFG.yearMs);
        if (c == null) return Res.fail("この馬は売買できません(セン馬の引退馬など)");
        if (h.pregnantUntilMs > 0 && h.pregnantUntilMs - now < 3_600_000L) return Res.fail("出産が近いため出品できません");
        if (price < Money.MIN_PRICE || price > Money.MAX_PRICE) return Res.fail("売値は" + Money.fmt(Money.MIN_PRICE) + "〜" + Money.fmt(Money.MAX_PRICE) + "で指定してください");
        int mine = openOf(uuid).size();
        if (mine >= TradeSettings.i("market.maxListings")) return Res.fail("同時に出せるのは" + TradeSettings.i("market.maxListings") + "頭までです");
        String rel = trade.releaseFromRaces(h, now);   // 受付中の出走登録を取り消す(登録料は返金)
        if (rel != null) return Res.fail(rel);
        h = data.horse(horseId);   // 登録の取り消しで馬のデータが書き換わったので、読み直す
        Listing l = new Listing();
        do { l.id = "m" + Long.toHexString(rnd.nextLong() & 0xFFFFFFFFL); } while (listings.containsKey(l.id));
        l.horseId = h.id; l.horseName = h.name; l.sellerUuid = uuid; l.sellerName = name == null ? "" : name; l.cat = c; l.price = price;
        l.createdMs = now;
        int hrs = hours > 0 ? Math.min(hours, 8760) : TradeSettings.i("market.listingHours");
        l.expiresMs = now + hrs * 3_600_000L;
        if (buyers != null) for (int i = 0; i < buyers.size(); i++) if (!buyers.get(i).isEmpty() && !buyers.get(i).equals(uuid) && !l.buyers.contains(buyers.get(i))) {
            l.buyers.add(buyers.get(i)); l.buyerNames.add(buyerNames != null && i < buyerNames.size() ? buyerNames.get(i) : buyers.get(i));
        }
        listings.put(l.id, l);
        h.saleRef = "market:" + l.id;
        data.saveHorse(h);
        save(l);
        data.kpi.log("market_list", uuid, name, h.id, price, l.restricted() ? "限定" : "", "sys", now);
        Map<String, Object> adv = Valuation.priceAdvice(data, h, "market", price, now);
        try { newsHook.accept(l, "listed"); } catch (RuntimeException ignored) { }
        return Res.ok(h.name + "を" + Money.fmt(price) + "で売買サイトに出しました。" + adv.get("comment") + "(相場の目安 " + Money.fmt(adv.get("fair")) + ")");
    }

    public synchronized Res cancel(String id, String uuid, boolean admin, long now) {
        Listing l = listings.get(id);
        if (l == null || l.status != Status.OPEN) return Res.fail("その出品はありません");
        if (!admin && !l.sellerUuid.equals(uuid)) return Res.fail("あなたの出品ではありません");
        close(l, Status.CANCELLED, now);
        return Res.ok(l.horseName + "の出品を取り下げました");
    }

    public synchronized Res reprice(String id, String uuid, long price, long now) {
        Listing l = listings.get(id);
        if (l == null || l.status != Status.OPEN) return Res.fail("その出品はありません");
        if (!l.sellerUuid.equals(uuid)) return Res.fail("あなたの出品ではありません");
        if (price < Money.MIN_PRICE || price > Money.MAX_PRICE) return Res.fail("売値は" + Money.fmt(Money.MIN_PRICE) + "〜" + Money.fmt(Money.MAX_PRICE) + "で指定してください");
        l.price = price; save(l);
        Horse h = data.horse(l.horseId);
        return Res.ok("売値を" + Money.fmt(price) + "に変えました。" + (h == null ? "" : Valuation.priceAdvice(data, h, "market", price, now).get("comment")));
    }

    private void close(Listing l, Status st, long now) {
        l.status = st;
        Horse h = data.horse(l.horseId);
        if (h != null && h.saleRef.equals("market:" + l.id)) { h.saleRef = ""; data.saveHorse(h); }
        save(l);
    }

    // ------------------------------------------------------------------ 購入

    public synchronized Res buy(String id, String buyer, String buyerName, long now) {
        Listing l = listings.get(id);
        if (l == null || l.status != Status.OPEN) return Res.fail("その出品は終了しています");
        if (l.sellerUuid.equals(buyer)) return Res.fail("自分の馬は買えません");
        if (l.restricted() && !l.buyers.contains(buyer)) return Res.fail("この出品は、売り手が指定した人だけが買えます");
        Horse h = data.horse(l.horseId);
        if (h == null || h.deceased || !h.saleRef.equals("market:" + l.id) || !h.ownerUuid.equals(l.sellerUuid)) {
            close(l, Status.CANCELLED, now);
            return Res.fail("この馬はもう買えません");
        }
        if (!h.registeredRaceId.isEmpty() || trade.raceBusy(h, now) != null) return Res.fail("この馬はいまレースに出ているため、売買できません。レースが終わってからお試しください");
        if (h.location != Enums.Location.FARM) return Res.fail("この馬は移動中です。少し待ってからお試しください");
        String cap = trade.canHold(buyer, h, now);
        if (cap != null) return Res.fail(cap);
        if (!eco.withdraw(buyer, l.price)) return Res.fail("所持金が足りません(" + Money.fmt(l.price) + ")");
        long fee = Math.round(l.price * TradeSettings.get("market.commissionPct") / 100.0);
        long net = l.price - fee;
        eco.deposit(l.sellerUuid, net);
        String seller = l.sellerUuid;
        trade.transfer(h, buyer, buyerName == null || buyerName.isEmpty() ? trade.nameOf(buyer) : buyerName, now);
        l.status = Status.SOLD; l.buyerUuid = buyer; l.buyerName = h.ownerName; l.soldMs = now; l.soldPrice = l.price;
        save(l);
        data.kpi.log("market_sold", seller, l.sellerName, h.id, l.price, "→" + l.buyerName, "sys", now);
        trade.tell(seller, "result", "【売買サイト】" + l.horseName + "が" + Money.fmt(l.price) + "で売れました!手数料 " + Money.fmt(fee) + "を引いた" + Money.fmt(net) + "を受け取りました(買い手: " + l.buyerName + ")", now);
        trade.tell(buyer, "result", "【売買サイト】" + l.horseName + "を" + Money.fmt(l.price) + "で購入しました。あなたの牧場に迎えます", now);
        trade.deal(seller, buyer, h, l.price, "market", now);
        try { newsHook.accept(l, "bought"); } catch (RuntimeException ignored) { }
        return Res.ok(l.horseName + "を" + Money.fmt(l.price) + "で購入しました!");
    }

    // ------------------------------------------------------------------ 時計

    public synchronized void tick(long now) {
        for (Listing l : new ArrayList<>(listings.values())) {
            if (l.status != Status.OPEN) continue;
            Horse h = data.horse(l.horseId);
            if (h == null || h.deceased || !h.ownerUuid.equals(l.sellerUuid)) { close(l, Status.CANCELLED, now); continue; }
            Cat nowCat = CpuOwner.catOf(h, now, Training.CFG.yearMs);   // 引退・種付け/繁殖入りなどで区分が変わった
            if (nowCat != l.cat) {
                if (nowCat == null || Trade.cancelOnLifeChange()) {
                    close(l, Status.CANCELLED, now);
                    trade.tell(l.sellerUuid, "info", "【売買サイト】" + l.horseName + "は" + (nowCat == null ? "売買できない状態" : l.cat.label + "から" + nowCat.label + "に") + "なったため、出品を取り下げました(馬の変化はそのまま反映されています)", now);
                    continue;
                }
                l.cat = nowCat; save(l);
            }
            if (now >= l.expiresMs) {
                close(l, Status.EXPIRED, now);
                trade.tell(l.sellerUuid, "info", "【売買サイト】" + l.horseName + "の出品が期限切れになりました(売れませんでした)", now);
            }
        }
        List<Listing> closed = new ArrayList<>();
        for (Listing l : listings.values()) if (l.status != Status.OPEN) closed.add(l);
        if (closed.size() > KEEP_CLOSED()) {
            closed.sort(Comparator.comparingLong(x -> x.createdMs));
            for (int i = 0; i < closed.size() - KEEP_CLOSED(); i++) { listings.remove(closed.get(i).id); data.store.delete(Store.NS_LISTINGS, closed.get(i).id); }
        }
    }

    // ------------------------------------------------------------------ 相場・画面

    /** 区分ごとの相場: 直近の成立価格の平均と件数。 */
    public synchronized Map<String, Object> stats() {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Cat c : Cat.values()) {
            long sum = 0; int n = 0, open = 0; long lo = Long.MAX_VALUE;
            for (Listing l : listings.values()) {
                if (l.cat != c) continue;
                if (l.status == Status.SOLD) { sum += l.soldPrice; n++; }
                if (l.status == Status.OPEN) { open++; lo = Math.min(lo, l.price); }
            }
            out.put(c.name(), Json.map("label", c.label, "sold", n, "avgSold", n == 0 ? 0 : sum / n, "open", open, "lowest", open == 0 ? 0 : lo));
        }
        return out;
    }

    public synchronized Map<String, Object> view(Listing l, String viewer, boolean admin, long now) {
        boolean mine = viewer != null && viewer.equals(l.sellerUuid);
        Horse h = data.horse(l.horseId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", l.id); m.put("horseId", l.horseId); m.put("name", l.horseName); m.put("cat", l.cat.name()); m.put("catLabel", l.cat.label);
        m.put("seller", l.sellerName); m.put("mine", mine); m.put("price", l.price); m.put("status", l.status.name()); m.put("statusLabel", l.status.label);
        m.put("createdMs", l.createdMs); m.put("expiresMs", l.expiresMs); m.put("restricted", l.restricted());
        if (mine || admin) m.put("buyerNames", new ArrayList<Object>(l.buyerNames));
        m.put("forMe", viewer != null && l.buyers.contains(viewer));
        if (l.status == Status.SOLD) { m.put("buyer", l.buyerName); m.put("soldPrice", l.soldPrice); m.put("soldMs", l.soldMs); }
        if (h != null) {
            m.put("horse", mine || admin ? Appraisal.publicInfo(data, h, now) : Appraisal.view(data, h, viewer, now));
            Map<String, Object> adv = Valuation.priceAdvice(data, h, "market", l.price, now);
            m.put("fair", adv.get("fair"));
            if (mine) m.put("advice", adv);
            else { m.put("ratio", adv.get("ratio")); m.put("priceLevel", adv.get("level")); }
        }
        return m;
    }
}
