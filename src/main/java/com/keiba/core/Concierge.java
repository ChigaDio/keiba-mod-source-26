package com.keiba.core;

import java.util.*;

/**
 * バベルの塔のコンシェルジュ(マンション階)と倉庫番(倉庫階)の暮らし。
 * ・清掃: 住人(オンライン)の部屋を、1日1回、コンシェルジュが訪ねて掃除する(住人が中にいても入る。演出だけ)。
 * ・朝の届け物: 清掃のあと、安い食べ物を1日1回届ける(部屋ごと・グレードで中身が変わる。上限は1日1回)。
 * ・ルームサービス: 新聞・飲み物を頼める(料金を先に払い、時間がたつと届く。届けられないときは取っておき、期限を過ぎたら返金)。
 * ・不審者の通報: 他人の部屋の中にいる人・ドアの前でうろつく人を、部屋の持ち主に知らせる(罰はない・間隔を空ける)。
 * ・倉庫番: 見回りの道順・壁の補修場所・迷子の馬の連れ戻し(間隔を空ける)。
 * 時間の基準は営業時間の時計(Ops)。Minecraft に依存しない。ゲーム側(係のNPCの動き・演出・品物)は mc.server.ConciergeService。
 */
public final class Concierge {
    public static final String[][] DRINKS = {{"coffee", "コーヒー"}, {"tea", "紅茶"}, {"juice", "ジュース"}, {"cocoa", "ココア"}};
    /** 朝の届け物(グレード別)。id:個数。安い食べ物だけ。 */
    public static final String[][] MORNING = {
            {"bread:4"},
            {"bread:6", "apple:2"},
            {"cooked_chicken:4", "apple:4"},
            {"cooked_beef:8", "honey_bottle:2"}};

    private final Store store; private final Economy eco; private final Babel babel; private final GameLog log; private final Kpi kpi;

    public Concierge(Store store, Economy eco, Babel babel, GameLog log, Kpi kpi) { this.store = store; this.eco = eco; this.babel = babel; this.log = log; this.kpi = kpi; }

    public static boolean enabled() { return TradeSettings.l("conc.on") != 0; }

    // ================================================================== 部屋の記録(清掃・朝の届け物)

    public static final class Rec {
        public int room; public String cleanDay = "", morningDay = ""; public long cleans, morning;
        Map<String, Object> toMap() { return Json.map("room", (long) room, "cleanDay", cleanDay, "morningDay", morningDay, "cleans", cleans, "morning", morning); }
        static Rec fromMap(int room, Map<String, Object> m) {
            Rec r = new Rec(); r.room = room;
            if (m != null) { r.cleanDay = Json.str(m, "cleanDay", ""); r.morningDay = Json.str(m, "morningDay", ""); r.cleans = Json.l(m, "cleans", 0); r.morning = Json.l(m, "morning", 0); }
            return r;
        }
    }

    public synchronized Rec rec(int room) { return Rec.fromMap(room, store.getMap(Store.NS_CONC, "r" + room)); }
    private void save(Rec r) { store.putMap(Store.NS_CONC, "r" + r.room, r.toMap()); }

    /** 清掃が必要な部屋か(今日まだ・営業日が変わった)。 */
    public synchronized boolean needsClean(int room, long now) {
        return enabled() && TradeSettings.l("conc.clean.on") != 0 && !rec(room).cleanDay.equals(Ops.dayKey(now));
    }

    /**
     * その階で、いま訪ねる部屋(住人がオンラインで、今日まだの部屋)を、部屋番号の順に返す。onlineOwner = その人がいま接続中か。
     * ※倉庫の階は住人の部屋を掃除しない(マンションだけ)。
     */
    public synchronized List<Integer> dueRooms(int floor, java.util.function.Predicate<String> onlineOwner, long now) {
        List<Integer> out = new ArrayList<>();
        if (!enabled() || TradeSettings.l("conc.clean.on") == 0 || !BabelPlan.zone(floor).equals("mansion")) return out;
        for (BabelPlan.Room r : BabelPlan.rooms(floor)) {
            Babel.RoomDoc d = babel.roomDoc(r.number);
            if (d.vacant() || !onlineOwner.test(d.owner)) continue;
            if (needsClean(r.number, now)) out.add(r.number);
        }
        return out;
    }

    /** 清掃が終わった。朝の届け物があれば、届け物を作って返す(なければ空)。 */
    public synchronized Parcel finishClean(int room, long now) {
        Rec r = rec(room); String day = Ops.dayKey(now);
        r.cleanDay = day; r.cleans++;
        Parcel p = null;
        Babel.RoomDoc d = babel.roomDoc(room);
        if (TradeSettings.l("conc.morning.on") != 0 && !d.vacant() && !r.morningDay.equals(day)) {
            long fee = TradeSettings.l("conc.morning.fee");
            if (fee <= 0 || eco.withdraw(d.owner, fee)) {
                r.morningDay = day; r.morning++;
                int tier = BabelPlan.tier(room / 100);
                p = new Parcel(); p.id = nextId(); p.kind = "morning"; p.owner = d.owner; p.ownerName = d.ownerName; p.room = room; p.price = fee; p.at = now; p.readyAt = now; p.state = "ready";
                for (String s : MORNING[Math.max(0, Math.min(3, tier))]) {
                    String[] q = s.split(":"); long n = Math.round(Integer.parseInt(q[1]) * TradeSettings.get("conc.morning.mult") / 100.0);
                    if (n > 0) p.items.add(q[0] + ":" + n);
                }
                saveParcel(p);
            }
        }
        save(r);
        if (kpi != null) kpi.log("conc_clean", d.owner, d.ownerName, String.valueOf(room), 0, p != null ? "morning" : "clean", "game", now);
        return p;
    }

    // ================================================================== 届け物・ルームサービスの注文

    public static final class Parcel {
        public String id = "", kind = "", owner = "", ownerName = "", state = "wait", item = ""; public int room; public long price, at, readyAt;
        public final List<String> items = new ArrayList<>();
        public boolean isMorning() { return kind.equals("morning"); }
        public String label() { return isMorning() ? "朝の届け物" : kind.equals("news") ? "新聞" : drinkName(item); }
        Map<String, Object> toMap() { return Json.map("id", id, "kind", kind, "owner", owner, "ownerName", ownerName, "room", (long) room, "price", price, "at", at, "readyAt", readyAt, "state", state, "item", item, "items", new ArrayList<Object>(items)); }
        static Parcel fromMap(Map<String, Object> m) {
            Parcel p = new Parcel(); if (m == null) return null;
            p.id = Json.str(m, "id", ""); p.kind = Json.str(m, "kind", ""); p.owner = Json.str(m, "owner", ""); p.ownerName = Json.str(m, "ownerName", ""); p.room = Json.i(m, "room", 0);
            p.price = Json.l(m, "price", 0); p.at = Json.l(m, "at", 0); p.readyAt = Json.l(m, "readyAt", 0); p.state = Json.str(m, "state", "wait"); p.item = Json.str(m, "item", "");
            for (Object o : Json.list(m, "items")) p.items.add(String.valueOf(o));
            return p.id.isEmpty() ? null : p;
        }
    }

    public static String drinkName(String key) { for (String[] d : DRINKS) if (d[0].equals(key)) return d[1]; return key; }

    private String nextId() {
        Map<String, Object> m = store.getMap(Store.NS_META, "conc");
        long seq = m == null ? 0 : Json.l(m, "seq", 0);
        store.putMap(Store.NS_META, "conc", Json.map("seq", seq + 1));
        return "p" + (seq + 1);
    }

    private void saveParcel(Parcel p) { store.putMap(Store.NS_CONC, p.id, p.toMap()); }

    public synchronized Parcel parcel(String id) { Map<String, Object> m = store.getMap(Store.NS_CONC, id); return m == null ? null : Parcel.fromMap(m); }

    public synchronized List<Parcel> parcels() {
        List<Parcel> l = new ArrayList<>();
        for (String id : store.ids(Store.NS_CONC)) { if (!id.startsWith("p")) continue; Parcel p = parcel(id); if (p != null) l.add(p); }
        l.sort(Comparator.comparingLong((Parcel p) -> p.at).thenComparing(p -> p.id));
        return l;
    }

    public synchronized List<Parcel> parcelsOf(String uuid) { List<Parcel> l = new ArrayList<>(); for (Parcel p : parcels()) if (p.owner.equals(uuid)) l.add(p); return l; }

    public static long priceOf(String kind) { return kind.equals("news") ? TradeSettings.l("conc.order.news") : TradeSettings.l("conc.order.drink"); }

    /** ルームサービスを頼む。kind = news / drink、item = 飲み物のキー(drinkのとき)。 */
    public synchronized Jobs.Res order(String uuid, String name, int room, String kind, String item, long now) {
        if (!enabled() || TradeSettings.l("conc.order.on") == 0) return new Jobs.Res(false, "ルームサービスは今お休みです", "", 0);
        if (!babel.owns(uuid, room)) return new Jobs.Res(false, "ご自分の部屋のサービスだけ、お頼みいただけます", "", 0);
        if (!kind.equals("news") && !kind.equals("drink")) return new Jobs.Res(false, "そのご注文は承れません", "", 0);
        if (kind.equals("drink")) { boolean ok = false; for (String[] d : DRINKS) if (d[0].equals(item)) ok = true; if (!ok) return new Jobs.Res(false, "その飲み物はありません", "", 0); } else item = "";
        int open = 0; for (Parcel p : parcelsOf(uuid)) if (!p.isMorning() && (p.state.equals("wait") || p.state.equals("ready"))) open++;
        if (open >= TradeSettings.l("conc.order.max")) return new Jobs.Res(false, "ご注文が多すぎます。届くまでお待ちください(" + open + "件)", "", 0);
        long price = priceOf(kind);
        if (price > 0 && !eco.withdraw(uuid, price)) return new Jobs.Res(false, "お金が足りません(" + Money.fmt(price) + ")", "", 0);
        Parcel p = new Parcel(); p.id = nextId(); p.kind = kind; p.item = item; p.owner = uuid; p.ownerName = name; p.room = room; p.price = price; p.at = now;
        p.readyAt = now + TradeSettings.l("conc.order.waitSec") * 1000L; p.state = "wait";
        saveParcel(p);
        if (kpi != null) kpi.log("conc_order", uuid, name, String.valueOf(room), price, kind + (item.isEmpty() ? "" : ":" + item), "game", now);
        return new Jobs.Res(true, p.label() + "を承りました。まもなくお持ちします(" + Money.fmt(price) + ")", p.id, price);
    }

    /** 届けられる荷(支度ができたもの)。floor が 0 なら全階。 */
    public synchronized List<Parcel> deliverable(int floor, long now) {
        List<Parcel> l = new ArrayList<>();
        if (!enabled()) return l;
        for (Parcel p : parcels()) {
            if (p.state.equals("wait") && now >= p.readyAt) { p.state = "ready"; saveParcel(p); }
            if (p.state.equals("ready") && (floor == 0 || p.room / 100 == floor)) l.add(p);
        }
        return l;
    }

    public synchronized void delivered(String id, long now) {
        Parcel p = parcel(id); if (p == null) return;
        if (kpi != null && !p.isMorning()) kpi.log("conc_deliver", p.owner, p.ownerName, String.valueOf(p.room), 0, p.kind, "game", now);
        store.delete(Store.NS_CONC, id);
    }

    /** 取り消す(注文した本人だけ・まだ届いていないもの)。料金は全額返る。 */
    public synchronized Jobs.Res cancel(String uuid, String id) {
        Parcel p = parcel(id);
        if (p == null || !p.owner.equals(uuid) || p.isMorning()) return new Jobs.Res(false, "その注文は取り消せません", "", 0);
        if (p.price > 0) eco.deposit(uuid, p.price);
        store.delete(Store.NS_CONC, id);
        return new Jobs.Res(true, "ご注文を取り消しました(" + Money.fmt(p.price) + "を返しました)", "", p.price);
    }

    /** 長く届けられなかった荷を片づける(注文は返金・朝の届け物は破棄)。返金した件数。 */
    public synchronized int expire(long now) {
        int n = 0; long keep = TradeSettings.l("conc.order.keepH") * 3_600_000L;
        for (Parcel p : parcels()) {
            if (Ops.elapsed(p.readyAt > 0 ? p.readyAt : p.at, now) <= keep) continue;
            if (!p.isMorning() && p.price > 0) { eco.deposit(p.owner, p.price); n++; }
            store.delete(Store.NS_CONC, p.id);
        }
        return n;
    }

    // ================================================================== 不審者の通報

    public static final class Report {
        public final String intruder, intruderName, owner, ownerName; public final int room; public final boolean inside;
        Report(String i, String in, String o, String on, int room, boolean inside) { intruder = i; intruderName = in; owner = o; ownerName = on; this.room = room; this.inside = inside; }
        public String text() { return inside ? intruderName + " さんが、" + room + "号室に入っています" : intruderName + " さんが、" + room + "号室の前で長くうろついています"; }
    }

    private final Map<String, long[]> loiter = new HashMap<>();   // 人+部屋 → {うろつき始め, 最後に見た}
    private final Map<String, Long> reportedAt = new HashMap<>();
    private final Map<String, Long> reportedByWho = new HashMap<>();

    /**
     * 見回りの目。room = そこにいる人が関わっている部屋(その部屋の中にいる/ドアの前にいる)、inside = 部屋の中にいるか、0なら関係なし。
     * 他人の部屋なら、中なら直ちに、ドアの前なら一定時間たつと通報(間隔を空ける)。住人・空き部屋・管理者は通報しない。通報があれば返す。
     */
    public synchronized Report watch(String uuid, String name, int room, boolean inside, boolean admin, long now) {
        if (!enabled() || TradeSettings.l("conc.report.on") == 0) return null;
        if (room == 0 || admin) { loiter.keySet().removeIf(k -> k.startsWith(uuid + "|")); return null; }
        Babel.RoomDoc d = babel.roomDoc(room);
        if (d.vacant() || d.owner.equals(uuid)) return null;
        String key = uuid + "|" + room;
        long cd = TradeSettings.l("conc.report.cdMin") * 60_000L;
        if (inside) {
            if (blocked(key, uuid, now, cd)) return null;
        } else {
            long[] t = loiter.get(key);
            if (t == null || now - t[1] > 15_000L) { loiter.put(key, new long[]{now, now}); return null; }   // とぎれたら数え直し
            t[1] = now;
            if (now - t[0] < TradeSettings.l("conc.report.loiterSec") * 1000L) return null;
            if (blocked(key, uuid, now, cd)) return null;
        }
        reportedAt.put(key, now); reportedByWho.put(uuid, now); loiter.remove(key);
        Report r = new Report(uuid, name, d.owner, d.ownerName, room, inside);
        if (log != null) log.add(d.owner, "concierge", r.text() + "(コンシェルジュが通報)", now);
        if (kpi != null) kpi.log("conc_report", uuid, name, String.valueOf(room), 0, inside ? "inside" : "loiter", "game", now);
        return r;
    }

    private final Map<String, long[]> warnT = new HashMap<>();
    private final Map<String, Long> warnedAt = new HashMap<>();

    /**
     * 注意の段階: 他人の部屋の中なら直ちに1(続けると2)、ドアの前なら sec1 秒で1・sec2 秒で2。上がった瞬間だけ 1 か 2 を返す(それ以外は0)。
     * 住人・空き部屋・管理者は対象外。同じ人・同じ部屋の最初の注意は cdSec 秒あける。通報(watch)とは別に数える。
     */
    public synchronized int warnLevel(String uuid, int room, boolean inside, boolean admin, long now) {
        if (!enabled() || TradeSettings.l("conc.warn.on") == 0 || TradeSettings.l("conc.report.on") == 0) return 0;
        if (room == 0 || admin) { warnT.keySet().removeIf(k -> k.startsWith(uuid + "|")); return 0; }
        Babel.RoomDoc d = babel.roomDoc(room);
        if (d.vacant() || d.owner.equals(uuid)) return 0;
        if (warnT.size() > 600) warnT.values().removeIf(t -> now - t[1] > 300_000L);
        if (warnedAt.size() > 600) warnedAt.values().removeIf(t -> now - t > 3_600_000L);
        String key = uuid + "|" + room;
        long[] t = warnT.get(key);
        if (t == null || now - t[1] > 15_000L) { t = new long[]{now, now, 0}; warnT.put(key, t); }   // とぎれたら数え直し
        t[1] = now;
        long el = now - t[0], s1 = TradeSettings.l("conc.warn.sec1") * 1000L, s2 = TradeSettings.l("conc.warn.sec2") * 1000L;
        int want = inside ? (el >= s1 ? 2 : 1) : (el >= s2 ? 2 : el >= s1 ? 1 : 0);
        if (want <= t[2]) return 0;
        Long a = warnedAt.get(key);
        if (t[2] == 0 && a != null && now - a < TradeSettings.l("conc.warn.cdSec") * 1000L) { t[2] = want; return 0; }
        t[2] = want; warnedAt.put(key, now);
        return want;
    }

    private boolean blocked(String key, String uuid, long now, long cd) {
        Long a = reportedAt.get(key);
        return a != null && now - a < cd;
    }

    // ================================================================== 倉庫番・見回り

    /** 見回りの道順(階ごと)。倉庫の階は、各部屋のドアの前を順に回る。{x, y, z, 向き(度)}。 */
    public static List<int[]> patrol(BabelPlan plan, int floor) {
        List<int[]> l = new ArrayList<>();
        if (plan == null || !(BabelPlan.zone(floor).equals("storage") || BabelPlan.zone(floor).equals("mansion"))) return l;
        int y = plan.slabY(floor) + 1;
        for (BabelPlan.Room r : BabelPlan.rooms(floor)) l.add(new int[]{plan.ox + r.frontX, y, plan.oz + r.frontZ, r.yawIn});
        return l;
    }

    /** 壁の傷をなおす場所(階ごと): ドアの両どなりの壁の、2マスの高さ。{x, y, z}。 */
    public static List<int[]> wallSpots(BabelPlan plan, int floor, int roomIndex) {
        List<int[]> l = new ArrayList<>();
        List<BabelPlan.Room> rs = BabelPlan.rooms(floor);
        if (plan == null || rs.isEmpty()) return l;
        BabelPlan.Room r = rs.get(Math.floorMod(roomIndex, rs.size()));
        int y = plan.slabY(floor) + 2;
        boolean ns = r.side == 'N' || r.side == 'S';
        l.add(new int[]{plan.ox + r.doorX + (ns ? 1 : 0), y, plan.oz + r.doorZ + (ns ? 0 : 1)});
        l.add(new int[]{plan.ox + r.doorX - (ns ? 1 : 0), y, plan.oz + r.doorZ - (ns ? 0 : 1)});
        return l;
    }

    /** 清掃の動き: ドアの内側 → 部屋の奥 → 横 → 戻る。{x, y, z}(絶対座標)。 */
    public static List<int[]> cleanPath(BabelPlan plan, BabelPlan.Room r) {
        List<int[]> l = new ArrayList<>();
        int y = plan.slabY(r.floor) + 1;
        int W = (r.side == 'N' || r.side == 'S') ? r.x1 - r.x0 + 1 : r.z1 - r.z0 + 1, D = (r.side == 'N' || r.side == 'S') ? r.z1 - r.z0 + 1 : r.x1 - r.x0 + 1;
        int[][] dl = {{1, W / 2}, {Math.max(2, D / 2), Math.max(1, W / 4)}, {Math.max(2, D / 2), Math.max(1, W * 3 / 4)}, {Math.max(2, D - 3), W / 2}, {1, W / 2}};
        for (int[] q : dl) { int[] p = BabelPlan.roomP(r, Math.min(q[0], D - 1), Math.min(q[1], W - 1)); l.add(new int[]{plan.ox + p[0], y, plan.oz + p[1]}); }
        return l;
    }

    private final Map<String, Long> keeperAt = new HashMap<>();

    /** 迷子の馬を連れ戻してもらえるか(間隔・料金)。連れ戻すときに呼ぶ(料金を取る)。 */
    public synchronized Jobs.Res lostHorse(String uuid, String name, long now) {
        if (!enabled() || TradeSettings.l("conc.keeper.on") == 0) return new Jobs.Res(false, "倉庫番は今お休みです", "", 0);
        long cd = TradeSettings.l("conc.keeper.cdMin") * 60_000L;
        Long a = keeperAt.get(uuid);
        if (a != null && now - a < cd) return new Jobs.Res(false, "倉庫番は、いま別の馬を連れて戻っています(あと " + Math.max(1, (cd - (now - a)) / 60_000L + 1) + "分)", "", 0);
        long fee = TradeSettings.l("conc.keeper.fee");
        if (fee > 0 && !eco.withdraw(uuid, fee)) return new Jobs.Res(false, "お金が足りません(" + Money.fmt(fee) + ")", "", 0);
        keeperAt.put(uuid, now);
        if (kpi != null) kpi.log("conc_horse", uuid, name, "", fee, "lost", "game", now);
        return new Jobs.Res(true, "迷子の馬を、倉庫番が連れ戻しました", "", fee);
    }

    /** いまの係の状態(管理画面・テスト用)。 */
    public synchronized Map<String, Object> summary(long now) {
        int w = 0, r = 0; for (Parcel p : parcels()) { if (p.state.equals("wait")) w++; else r++; }
        return Json.map("waiting", (long) w, "ready", (long) r, "enabled", enabled());
    }
}
