package com.keiba.core;

import java.util.*;

/**
 * 競馬協会「バベルの塔」の記録と決まり(ゲームに依存しない)。塔の場所と建築の進み、住人の権利書・ハイランクパスポート・チップ、
 * 倉庫とマンションの部屋(持ち主・値段・手放し)、カジノの精算、景品。塔の形は {@link BabelPlan}、カジノの計算は {@link Casino}。
 * お金(G)の動き: 権利書と部屋は購入でGが出ていき(OUT)、手放すと一部が戻る。チップはGで買い、お金に戻せる。
 * 住人の権利書・パスポート・チップはアイテムではなく記録(なくならない・盗まれない)。
 */
public final class Babel {
    public static final String NS_TOWER = "babel", NS_ROOMS = "babelrooms", NS_PLAYERS = "babelplayers";
    public static final String TOWER_ID = "tower", PRIZES_ID = "babel_prizes";

    private final Store store; private final Economy eco; private final Kpi kpi;
    public Babel(Store store, Economy eco, Kpi kpi) { this.store = store; this.eco = eco; this.kpi = kpi; }

    public static boolean enabled() { return TradeSettings.l("babel.enabled") != 0; }

    /** 操作の結果。 */
    public static final class Res {
        public final boolean ok; public final String msg; public final Map<String, Object> data;
        Res(boolean ok, String msg, Map<String, Object> data) { this.ok = ok; this.msg = msg; this.data = data; }
        static Res ok(String m) { return new Res(true, m, new LinkedHashMap<>()); }
        static Res ok(String m, Map<String, Object> d) { return new Res(true, m, d); }
        static Res no(String m) { return new Res(false, m, new LinkedHashMap<>()); }
        public Map<String, Object> toMap() { Map<String, Object> m = new LinkedHashMap<>(data); m.put("ok", ok); m.put("msg", msg); return m; }
    }

    private void log(String type, String uuid, String name, long amount, String detail, long now) {
        if (kpi != null) kpi.log(type, uuid, name, null, amount, detail, "sys", now);
    }

    // ================================================================== 塔の場所
    public static final class Tower {
        public boolean placed, built, buildRequested; public String dim = "minecraft:overworld"; public int x, y, z, stage; public String name = "競馬協会 バベルの塔";
        public Map<String, Object> toMap() { return Json.map("placed", placed, "built", built, "buildRequested", buildRequested, "dim", dim, "x", (long) x, "y", (long) y, "z", (long) z, "stage", (long) stage, "name", name); }
        public static Tower fromMap(Map<String, Object> m) {
            Tower t = new Tower();
            if (m == null) return t;
            t.placed = Json.b(m, "placed", false); t.built = Json.b(m, "built", false); t.buildRequested = Json.b(m, "buildRequested", false);
            t.dim = Json.str(m, "dim", "minecraft:overworld"); t.x = Json.i(m, "x", 0); t.y = Json.i(m, "y", 0); t.z = Json.i(m, "z", 0); t.stage = Json.i(m, "stage", 0);
            t.name = Json.str(m, "name", "競馬協会 バベルの塔");
            return t;
        }
        public BabelPlan plan() { return placed ? new BabelPlan(x, y, z) : null; }
    }

    public synchronized Tower tower() { return Tower.fromMap(store.getMap(NS_TOWER, TOWER_ID)); }
    private void saveTower(Tower t) { store.putMap(NS_TOWER, TOWER_ID, t.toMap()); }
    public synchronized BabelPlan plan() { return tower().plan(); }

    /** 塔の中心(x,z)と地面の高さ y(広場の面)を決める。建築は別(requestBuild)。 */
    public synchronized Res place(String dim, int x, int y, int z) {
        Tower t = tower();
        if (t.placed && (t.built || t.buildRequested)) return Res.no("すでに塔があります。作り直すなら、先に「塔の登録を消す」を実行してください");
        int bottom = y - 8, top = y + BabelPlan.FLOORS * BabelPlan.FH + 24;
        if (bottom < -64 || top > 319) return Res.no("この高さには建てられません(地面の高さは Y=-56〜127 の間。いまは Y=" + y + ")");
        t.placed = true; t.built = false; t.buildRequested = false; t.stage = 0; t.dim = dim; t.x = x; t.y = y; t.z = z;
        saveTower(t);
        return Res.ok("塔の場所を決めました(中心 " + x + ", " + y + ", " + z + ")");
    }

    public synchronized Res requestBuild() {
        Tower t = tower();
        if (!t.placed) return Res.no("先に場所を決めてください(/keiba babel place)");
        if (t.buildRequested && !t.built) return Res.no("すでに建築中です");
        t.buildRequested = true; t.built = false; t.stage = 0; saveTower(t);
        return Res.ok("塔の建築を始めます。数分かかります");
    }

    public synchronized void setStage(int stage) { Tower t = tower(); t.stage = stage; saveTower(t); }
    public synchronized void markBuilt(boolean ok) { Tower t = tower(); t.buildRequested = false; t.built = ok; if (ok) t.stage = BabelPlan.stageCount(); saveTower(t); }
    public synchronized boolean pendingBuild() { Tower t = tower(); return t.placed && t.buildRequested && !t.built; }

    public synchronized Res remove() {
        Tower t = tower();
        if (!t.placed) return Res.no("塔は登録されていません");
        store.delete(NS_TOWER, TOWER_ID);
        return Res.ok("塔の登録を消しました(建物のブロックはワールドに残ります。部屋の持ち主の記録はそのまま残ります)");
    }

    // ================================================================== プレイヤー
    public static final class P {
        public String uuid = "", name = ""; public long chips, totalBet, totalWon, plays, bigWins, boughtChips, soldChips, rightSince, passportSince;
        public boolean right, passport;
        public Map<String, Object> bj;                       // 進行中のブラックジャック
        public Map<String, Object> toMap() {
            Map<String, Object> m = Json.map("uuid", uuid, "name", name, "chips", chips, "totalBet", totalBet, "totalWon", totalWon, "plays", plays, "bigWins", bigWins,
                    "boughtChips", boughtChips, "soldChips", soldChips, "right", right, "passport", passport, "rightSince", rightSince, "passportSince", passportSince);
            if (bj != null) m.put("bj", bj);
            return m;
        }
        public static P fromMap(String uuid, Map<String, Object> m) {
            P p = new P(); p.uuid = uuid;
            if (m == null) return p;
            p.name = Json.str(m, "name", ""); p.chips = Json.l(m, "chips", 0); p.totalBet = Json.l(m, "totalBet", 0); p.totalWon = Json.l(m, "totalWon", 0);
            p.plays = Json.l(m, "plays", 0); p.bigWins = Json.l(m, "bigWins", 0); p.boughtChips = Json.l(m, "boughtChips", 0); p.soldChips = Json.l(m, "soldChips", 0);
            p.right = Json.b(m, "right", false); p.passport = Json.b(m, "passport", false); p.rightSince = Json.l(m, "rightSince", 0); p.passportSince = Json.l(m, "passportSince", 0);
            Object b = m.get("bj"); if (b instanceof Map) { @SuppressWarnings("unchecked") Map<String, Object> bm = (Map<String, Object>) b; p.bj = bm; }
            return p;
        }
    }

    public synchronized P player(String uuid) { return P.fromMap(uuid, store.getMap(NS_PLAYERS, uuid)); }
    private void save(P p) { store.putMap(NS_PLAYERS, p.uuid, p.toMap()); }
    public synchronized List<P> players() {
        List<P> l = new ArrayList<>();
        for (String id : store.ids(NS_PLAYERS)) l.add(player(id));
        return l;
    }
    public synchronized long chips(String uuid) { return player(uuid).chips; }
    public synchronized boolean hasRight(String uuid) { return player(uuid).right; }
    public synchronized boolean hasPassport(String uuid) { return player(uuid).passport; }

    // ================================================================== 権利書・パスポート
    public synchronized Res buyRight(String uuid, String name, long now) {
        if (!enabled()) return Res.no("バベルの塔は今お休みです");
        P p = player(uuid);
        if (p.right) return Res.no("もう住人の権利書を持っています");
        long price = TradeSettings.l("babel.rightPrice");
        if (!eco.withdraw(uuid, price)) return Res.no("お金が足りません(" + Money.fmt(price) + " 必要)");
        p.right = true; p.rightSince = now; p.name = name;
        save(p);
        log("babel_right", uuid, name, price, "住人の権利書", now);
        return Res.ok("バベル住人の権利書を手に入れました。4階より上に入れます");
    }

    public synchronized Res buyPassport(String uuid, String name, long now) {
        if (!enabled()) return Res.no("バベルの塔は今お休みです");
        P p = player(uuid);
        if (p.passport) return Res.no("もうハイランクパスポートを持っています");
        long cost = TradeSettings.l("casino.passportChips");
        if (p.chips < cost) return Res.no("チップが足りません(" + cost + "枚 必要。いま" + p.chips + "枚)");
        p.chips -= cost; p.passport = true; p.passportSince = now; p.name = name;
        save(p);
        log("casino_passport", uuid, name, 0, "ハイランクパスポート(" + cost + "枚)", now);
        return Res.ok("ハイランクパスポートを手に入れました。3階のハイランクカジノに入れます");
    }

    // ================================================================== 部屋
    public static final class RoomDoc {
        public int number; public String owner = "", ownerName = "", harvest = ""; public long since, paid; public boolean needsReset;   // harvest: 初期化の前に、中身を集める先。""=集めない  move:<部屋> trash:<荷物ID>
        public boolean vacant() { return owner == null || owner.isEmpty(); }
        public Map<String, Object> toMap() { return Json.map("number", (long) number, "owner", owner, "ownerName", ownerName, "since", since, "paid", paid, "needsReset", needsReset, "harvest", harvest); }
        public static RoomDoc fromMap(int number, Map<String, Object> m) {
            RoomDoc d = new RoomDoc(); d.number = number;
            if (m == null) return d;
            d.owner = Json.str(m, "owner", ""); d.ownerName = Json.str(m, "ownerName", ""); d.since = Json.l(m, "since", 0); d.paid = Json.l(m, "paid", 0); d.needsReset = Json.b(m, "needsReset", false); d.harvest = Json.str(m, "harvest", "");
            return d;
        }
    }

    public synchronized RoomDoc roomDoc(int number) { return RoomDoc.fromMap(number, store.getMap(NS_ROOMS, String.valueOf(number))); }
    /** 誰かが借りている部屋の番号(管理者の入力の予測変換用)。 */
    public synchronized List<Integer> occupiedRooms() {
        List<Integer> l = new ArrayList<>();
        for (String id : store.ids(NS_ROOMS)) { try { int n = Integer.parseInt(id); if (!roomDoc(n).vacant()) l.add(n); } catch (NumberFormatException ignored) { } }
        Collections.sort(l);
        return l;
    }
    private void saveRoom(RoomDoc d) { store.putMap(NS_ROOMS, String.valueOf(d.number), d.toMap()); }

    public synchronized List<RoomDoc> roomsOf(String uuid) {
        List<RoomDoc> l = new ArrayList<>();
        for (BabelPlan.Room r : BabelPlan.allRooms()) { RoomDoc d = roomDoc(r.number); if (uuid != null && uuid.equals(d.owner)) l.add(d); }
        return l;
    }

    /** 持ち主のいる部屋だけ(いない部屋の記録は作らない)。 */
    public synchronized List<RoomDoc> allRoomDocs() {
        List<RoomDoc> l = new ArrayList<>();
        for (String id : store.ids(NS_ROOMS)) { RoomDoc d = roomDoc(Integer.parseInt(id)); if (!d.vacant() || d.needsReset) l.add(d); }
        l.sort(Comparator.comparingInt(d -> d.number));
        return l;
    }

    public synchronized boolean owns(String uuid, int number) { return uuid != null && uuid.equals(roomDoc(number).owner); }

    public static long roomPrice(BabelPlan.Room r) {
        return r.type.equals("storage") ? TradeSettings.l("babel.storagePrice") : TradeSettings.l("babel.mansionPrice" + r.tier);
    }

    private int countOf(String uuid, String type) {
        int c = 0;
        for (RoomDoc d : roomsOf(uuid)) { BabelPlan.Room r = BabelPlan.room(d.number); if (r != null && r.type.equals(type)) c++; }
        return c;
    }

    public synchronized Res buyRoom(String uuid, String name, int number, long now) {
        if (!enabled()) return Res.no("バベルの塔は今お休みです");
        P p = player(uuid);
        if (!p.right) return Res.no("先に「バベル住人の権利書」が必要です");
        BabelPlan.Room r = BabelPlan.room(number);
        if (r == null) return Res.no("そんな部屋はありません");
        RoomDoc d = roomDoc(number);
        if (!d.vacant()) return Res.no(number + "号室は、すでに借りられています");
        if (d.needsReset) return Res.no(number + "号室は、いま掃除中です。少し待ってください");
        int max = Math.min(1, r.type.equals("storage") ? TradeSettings.i("babel.maxStorage") : TradeSettings.i("babel.maxMansion"));   // どちらも1人1つまで(設定に古い値が残っていても1つ)
        if (countOf(uuid, r.type) >= max) return Res.no((r.type.equals("storage") ? "貸し倉庫" : "マンション") + "は、1人 " + max + "室までです");
        long price = roomPrice(r);
        if (!eco.withdraw(uuid, price)) return Res.no("お金が足りません(" + Money.fmt(price) + " 必要)");
        d.owner = uuid; d.ownerName = name; d.since = now; d.paid = price; d.needsReset = false;
        saveRoom(d);
        log("babel_room", uuid, name, price, number + "号室", now);
        return Res.ok(number + "号室を手に入れました。エレベーターやタブレットのテレポートから行けます");
    }

    /** 手放す(退去)。支払った額の一部(babel.refundPct)が戻る。部屋の中のものは、すべて地下のゴミ置き場のチェストに入り、あとで取りに行ける。 */
    public synchronized Res release(String uuid, String name, int number, long now) {
        RoomDoc d = roomDoc(number);
        if (d.vacant() || !uuid.equals(d.owner)) return Res.no("あなたの部屋ではありません");
        if (d.needsReset) return Res.no(number + "号室は、いま片づけ中です。少し待ってください");
        long back = Math.round(d.paid * TradeSettings.get("babel.refundPct") / 100.0);
        if (back > 0) eco.deposit(uuid, back);
        String bin = newBin(uuid, name, number, now);
        d.owner = ""; d.ownerName = ""; d.paid = 0; d.since = 0; d.needsReset = true; d.harvest = "trash:" + bin;
        saveRoom(d);
        log("babel_release", uuid, name, back, number + "号室を手放した", now);
        return Res.ok(number + "号室を手放しました(" + Money.fmt(back) + " が戻りました)。置いてあったものは、地下のゴミ置き場のチェストに入ります(エレベーターの「ゴミ置き場」から取りに行けます)");
    }

    /** 引っ越し。同じ種類の空き部屋へ移る。新しい部屋の値段と、いまの部屋の返金(babel.refundPct)の差額を払う。いまの部屋の中身は、すべて新しい部屋の真ん中のチェストに入り、いまの部屋は初期に戻る。 */
    public synchronized Res move(String uuid, String name, int from, int to, long now) {
        if (!enabled()) return Res.no("バベルの塔は今お休みです");
        BabelPlan.Room rf = BabelPlan.room(from), rt = BabelPlan.room(to);
        if (rf == null || rt == null) return Res.no("そんな部屋はありません");
        if (from == to) return Res.no("同じ部屋です");
        RoomDoc df = roomDoc(from), dt = roomDoc(to);
        if (df.vacant() || !uuid.equals(df.owner)) return Res.no("あなたの部屋ではありません");
        if (df.needsReset) return Res.no(from + "号室は、いま片づけ中です。少し待ってください");
        if (!rf.type.equals(rt.type)) return Res.no("引っ越しは、同じ種類の部屋へだけです(貸し倉庫は倉庫へ、マンションはマンションへ)");
        if (!dt.vacant()) return Res.no(to + "号室は、すでに借りられています");
        if (dt.needsReset) return Res.no(to + "号室は、いま掃除中です。少し待ってください");
        long price = roomPrice(rt), back = Math.round(df.paid * TradeSettings.get("babel.refundPct") / 100.0), net = price - back;
        if (net > 0 && !eco.withdraw(uuid, net)) return Res.no("お金が足りません(差額 " + Money.fmt(net) + " 必要)");
        if (net < 0) eco.deposit(uuid, -net);
        dt.owner = uuid; dt.ownerName = name; dt.since = now; dt.paid = price; dt.needsReset = false; dt.harvest = "";
        saveRoom(dt);
        df.owner = ""; df.ownerName = ""; df.paid = 0; df.since = 0; df.needsReset = true; df.harvest = "move:" + to;
        saveRoom(df);
        log("babel_move", uuid, name, Math.abs(net), from + "号室→" + to + "号室", now);
        return Res.ok(from + "号室から " + to + "号室へ引っ越しました(" + (net >= 0 ? "差額 " + Money.fmt(net) + " を支払い" : Money.fmt(-net) + " が戻り") + ")。置いてあったものは、新しい部屋の真ん中のチェストに入ります");
    }

    /** 管理者が空ける(返金なし)。中身は、元の持ち主のゴミ置き場へ。 */
    public synchronized Res adminRelease(int number, long now) {
        RoomDoc d = roomDoc(number);
        if (BabelPlan.room(number) == null) return Res.no("そんな部屋はありません");
        if (d.vacant()) return Res.no(number + "号室は、もう空いています");
        String was = d.ownerName, bin = newBin(d.owner, d.ownerName, number, now);
        d.owner = ""; d.ownerName = ""; d.paid = 0; d.since = 0; d.needsReset = true; d.harvest = "trash:" + bin;
        saveRoom(d);
        log("admin", "", "", 0, "バベル: " + number + "号室を空けた(元の持ち主 " + was + ")", now);
        return Res.ok(number + "号室を空けました(返金なし。中身は元の持ち主のゴミ置き場へ)");
    }

    public synchronized Res adminAssign(int number, String uuid, String name, long now) {
        if (BabelPlan.room(number) == null) return Res.no("そんな部屋はありません");
        RoomDoc d = roomDoc(number);
        if (!d.vacant()) return Res.no(number + "号室は、すでに借りられています");
        d.owner = uuid; d.ownerName = name; d.since = now; d.paid = 0; d.needsReset = false;
        saveRoom(d);
        P p = player(uuid); if (!p.right) { p.right = true; p.rightSince = now; p.name = name; save(p); }
        log("admin", uuid, name, 0, "バベル: " + number + "号室を割り当て", now);
        return Res.ok(number + "号室を " + name + " さんに割り当てました(権利書も付きます)");
    }

    public synchronized Res adminResetRoom(int number) {
        if (BabelPlan.room(number) == null) return Res.no("そんな部屋はありません");
        RoomDoc d = roomDoc(number); d.needsReset = true; saveRoom(d);
        return Res.ok(number + "号室の中を初期化します(置いたものは消えます)");
    }

    public synchronized Res adminGrant(String uuid, String name, Boolean right, Boolean passport, long now) {
        P p = player(uuid); p.name = name;
        if (right != null) { p.right = right; if (right && p.rightSince == 0) p.rightSince = now; }
        if (passport != null) { p.passport = passport; if (passport && p.passportSince == 0) p.passportSince = now; }
        save(p);
        log("admin", uuid, name, 0, "バベル: 権利書=" + p.right + " パスポート=" + p.passport, now);
        return Res.ok(name + " さん: 権利書=" + (p.right ? "あり" : "なし") + " / パスポート=" + (p.passport ? "あり" : "なし"));
    }

    public synchronized List<Integer> needReset() {
        List<Integer> l = new ArrayList<>();
        for (String id : store.ids(NS_ROOMS)) { RoomDoc d = roomDoc(Integer.parseInt(id)); if (d.needsReset) l.add(d.number); }
        Collections.sort(l);
        return l;
    }
    public synchronized void markReset(int number) { RoomDoc d = roomDoc(number); d.needsReset = false; d.harvest = ""; if (d.vacant()) store.delete(NS_ROOMS, String.valueOf(number)); else saveRoom(d); }
    /** 初期化の前に中身を集める先(""=集めない)。 */
    public synchronized String harvestOf(int number) { return roomDoc(number).harvest; }

    // ================================================================== ゴミ置き場(退去・引っ越しで出た荷物)
    public static final String NS_TRASH = "babeltrash";

    /** 退去した部屋の荷物のまとまり。cells=ゴミ置き場のチェストの番号(BabelPlan.trashCell)。 */
    public static final class Bin {
        public String id = "", owner = "", ownerName = "", state = "pending"; public int room; public long at, items; public List<Integer> cells = new ArrayList<>();
        public Map<String, Object> toMap() { return Json.map("id", id, "owner", owner, "ownerName", ownerName, "room", (long) room, "at", at, "items", items, "state", state, "cells", new ArrayList<Object>(cells)); }
        public static Bin fromMap(Map<String, Object> m) {
            Bin b = new Bin(); if (m == null) return b;
            b.id = Json.str(m, "id", ""); b.owner = Json.str(m, "owner", ""); b.ownerName = Json.str(m, "ownerName", ""); b.state = Json.str(m, "state", "pending");
            b.room = Json.i(m, "room", 0); b.at = Json.l(m, "at", 0); b.items = Json.l(m, "items", 0);
            for (Object o : Json.list(m, "cells")) b.cells.add(((Number) o).intValue());
            return b;
        }
    }

    private synchronized String newBin(String owner, String name, int room, long now) {
        Map<String, Object> sq = store.getMap(Store.NS_META, "babeltrashseq");
        long seq = (sq == null ? 0 : Json.l(sq, "n", 0)) + 1;
        store.putMap(Store.NS_META, "babeltrashseq", Json.map("n", seq));
        Bin b = new Bin(); b.id = "B" + seq; b.owner = owner == null ? "" : owner; b.ownerName = name == null ? "" : name; b.room = room; b.at = now;
        store.putMap(NS_TRASH, b.id, b.toMap());
        return b.id;
    }

    public synchronized Bin bin(String id) { Map<String, Object> m = store.getMap(NS_TRASH, id); return m == null ? null : Bin.fromMap(m); }
    private void saveBin(Bin b) { store.putMap(NS_TRASH, b.id, b.toMap()); }

    public synchronized List<Bin> bins() {
        List<Bin> l = new ArrayList<>();
        for (String id : store.ids(NS_TRASH)) { Bin b = bin(id); if (b != null) l.add(b); }
        l.sort(Comparator.comparingLong((Bin b) -> b.at).thenComparing(b -> b.id));
        return l;
    }
    public synchronized List<Bin> binsOf(String uuid) { List<Bin> l = new ArrayList<>(); for (Bin b : bins()) if (b.owner.equals(uuid)) l.add(b); return l; }

    /** チェストのマス idx を持っている荷物(いなければ null)。 */
    public synchronized Bin binAtCell(int idx) { for (Bin b : bins()) if (b.cells.contains(idx)) return b; return null; }

    /**
     * 荷物にゴミ置き場のチェストのマスを count 個わりあてる(空いている若い番号から)。同時に何人が退去しても、同じマスは2人に渡さない(全部の荷物を数えて空きを探す)。
     * 空きが足りなければ、あるだけ(count より少ない)返す。
     */
    public synchronized List<Integer> allocCells(String binId, int count) {
        Bin b = bin(binId);
        if (b == null) return new ArrayList<>();
        boolean[] used = new boolean[BabelPlan.TRASH_CELLS];
        for (Bin o : bins()) for (int c : o.cells) if (c >= 0 && c < used.length) used[c] = true;
        List<Integer> got = new ArrayList<>();
        for (int i = 0; i < used.length && got.size() < count; i++) if (!used[i]) got.add(i);
        b.cells.addAll(got);
        saveBin(b);
        return got;
    }

    /** 荷物のチェストを置き終えた。 */
    public synchronized void binReady(String binId, long items) { Bin b = bin(binId); if (b == null) return; b.state = "ready"; b.items = items; saveBin(b); }

    /** 荷物を片づける(取り終えた・期限切れ)。使っていたマスを返す(世界のチェストを空にするのは呼んだ側)。 */
    public synchronized List<Integer> dropBin(String binId) {
        Bin b = bin(binId);
        if (b == null) return new ArrayList<>();
        store.delete(NS_TRASH, binId);
        return b.cells;
    }

    /** 期限(babel.trashDays)をすぎた荷物。 */
    public synchronized List<Bin> expiredBins(long now) {
        long ttl = TradeSettings.l("babel.trashDays") * 86_400_000L;
        List<Bin> l = new ArrayList<>();
        for (Bin b : bins()) if (b.state.equals("ready") && now - b.at > ttl) l.add(b);
        return l;
    }

    /** 空き部屋(貸し出せるもの)。type = storage / mansion。 */
    public synchronized List<Map<String, Object>> vacancies(String type) {
        List<Map<String, Object>> l = new ArrayList<>();
        for (BabelPlan.Room r : BabelPlan.allRooms()) {
            if (!r.type.equals(type)) continue;
            RoomDoc d = roomDoc(r.number);
            if (d.vacant() && !d.needsReset) l.add(Json.map("number", (long) r.number, "floor", (long) r.floor, "tier", (long) r.tier, "price", roomPrice(r), "side", String.valueOf(r.side)));
        }
        return l;
    }
    public synchronized int vacantCount(String type) { return vacancies(type).size(); }

    // ================================================================== 入れる場所
    public synchronized boolean canEnterFloor(String uuid, int floor) {
        if (floor < 1 || floor > BabelPlan.FLOORS) return false;
        P p = player(uuid);
        switch (BabelPlan.zone(floor)) {
            case "lobby": case "casino": return true;
            case "vip": return p.passport;
            case "support": case "fishing": case "crown": return p.right;
            default:
                for (RoomDoc d : roomsOf(uuid)) if (d.number / 100 == floor) return true;
                return false;
        }
    }

    public synchronized boolean mayEnterRoom(String uuid, int number) { return owns(uuid, number); }

    /** 行き先の一覧(エレベーターの画面用)。公共の階と、自分の部屋。 */
    public synchronized List<Object> destinations(String uuid) {
        List<Object> l = new ArrayList<>();
        P p = player(uuid);
        for (int n = 1; n <= 5; n++) {
            boolean ok = canEnterFloor(uuid, n);
            String why = ok ? "" : n == 3 ? "ハイランクパスポートが必要です" : "住人の権利書が必要です";
            l.add(Json.map("kind", "floor", "id", (long) n, "label", BabelPlan.floorName(n), "ok", ok, "why", why));
        }
        l.add(Json.map("kind", "floor", "id", 21L, "label", BabelPlan.floorName(21), "ok", p.right, "why", p.right ? "" : "住人の権利書が必要です"));
        if (!binsOf(uuid).isEmpty()) l.add(Json.map("kind", "trash", "id", 0L, "label", "ゴミ置き場(退去・引っ越しの荷物 " + binsOf(uuid).size() + "件)", "ok", true, "why", ""));
        for (RoomDoc d : roomsOf(uuid)) {
            BabelPlan.Room r = BabelPlan.room(d.number);
            if (r == null) continue;
            String lab = d.number + "号室(" + (r.type.equals("storage") ? "貸し倉庫" : "マンション " + BabelPlan.TIER_NAME[r.tier]) + ")";
            l.add(Json.map("kind", "room", "id", (long) d.number, "label", lab, "ok", true, "why", ""));
        }
        return l;
    }

    // ================================================================== チップ
    public synchronized Res buyChips(String uuid, String name, long n, long now) {
        if (!enabled()) return Res.no("バベルの塔は今お休みです");
        if (n < 1 || n > 1_000_000) return Res.no("枚数は 1〜1,000,000 です");
        long price = Money.mul(n, TradeSettings.l("casino.chipPrice"));
        if (!eco.withdraw(uuid, price)) return Res.no("お金が足りません(" + Money.fmt(price) + " 必要)");
        P p = player(uuid); p.chips += n; p.boughtChips += n; p.name = name; save(p);
        log("casino_chip_buy", uuid, name, price, n + "枚", now);
        return Res.ok(n + "枚 買いました(" + Money.fmt(price) + ")", Json.map("chips", p.chips));
    }

    public synchronized Res sellChips(String uuid, String name, long n, long now) {
        P p = player(uuid);
        if (n < 1) return Res.no("枚数を選んでください");
        if (p.chips < n) return Res.no("チップが足りません(いま" + p.chips + "枚)");
        long back = Math.round(Money.mul(n, TradeSettings.l("casino.chipPrice")) * TradeSettings.get("casino.sellPct") / 100.0);
        p.chips -= n; p.soldChips += n; p.name = name; save(p);
        eco.deposit(uuid, back);
        log("casino_chip_sell", uuid, name, back, n + "枚", now);
        return Res.ok(n + "枚を " + Money.fmt(back) + " に替えました", Json.map("chips", p.chips));
    }

    public synchronized long adminChips(String uuid, long delta) {
        P p = player(uuid); p.chips = Math.max(0, p.chips + delta); save(p);
        return p.chips;
    }

    // ================================================================== カジノ
    public static long limitMin(String game, boolean vip) { return Money.mul(TradeSettings.l("casino." + game + "Min"), vip ? TradeSettings.l("casino.vipMult") : 1); }
    public static long limitMax(String game, boolean vip) { return Money.mul(TradeSettings.l("casino." + game + "Max"), vip ? TradeSettings.l("casino.vipMult") : 1); }
    public static double payoutPct() { return TradeSettings.get("casino.payoutPct"); }

    private String checkBet(P p, String game, long bet, boolean vip) {
        if (!enabled()) return "バベルの塔は今お休みです";
        if (vip && !p.passport) return "ハイランクパスポートが必要です";
        if (bet < limitMin(game, vip)) return "賭け金は最低 " + limitMin(game, vip) + "枚からです";
        if (bet > limitMax(game, vip)) return "賭け金は最高 " + limitMax(game, vip) + "枚までです";
        if (p.chips < bet) return "チップが足りません(いま" + p.chips + "枚)";
        return null;
    }

    private String checkSlotBet(P p, Slot.Machine m, long bet, boolean vip) {
        if (!enabled()) return "バベルの塔は今お休みです";
        if (vip && !p.passport) return "ハイランクパスポートが必要です";
        if (bet < slotMin(m, vip)) return "この台の賭け金は最低 " + slotMin(m, vip) + "枚からです";
        if (bet > slotMax(m, vip)) return "この台の賭け金は最高 " + slotMax(m, vip) + "枚までです";
        if (p.chips < bet) return "チップが足りません(いま" + p.chips + "枚)";
        return null;
    }

    private void settle(P p, String gameName, long stake, long payout, long now) {
        p.chips += payout; p.plays++; p.totalBet += stake; p.totalWon += payout;
        if (payout >= TradeSettings.l("casino.bigWinChips") && payout > stake) {
            p.bigWins++;
            log("casino_big", p.uuid, p.name, payout, gameName + " " + payout + "枚(賭け" + stake + ")", now);
        }
    }

    // ================================================================== スロットの台
    public static final String NS_SLOTS = "babelslots";
    private final Map<String, String[]> slotOcc = new HashMap<>();   // 台 → {uuid, 名前}(いま打っている人。保存しない)
    private final Map<String, Long> slotOccAt = new HashMap<>();

    /** 台の番号(階:番号)。2階=通常カジノ24台、3階=ハイランク12台。 */
    public static String slotKey(int floor, int id) { return floor + ":" + id; }
    public static int slotDefaultSetting() { return Slot.clampSetting(TradeSettings.l("casino.slotDefaultSetting")); }

    /** 3階(ハイランク)の台は、ふつうの台とは別の、スマスロ「NEON ZERO」。 */
    public static boolean isSmartKey(String key) { return key != null && key.startsWith("3:"); }

    public synchronized Slot.Machine slotMachine(String key) {
        Map<String, Object> mm = store.getMap(NS_SLOTS, key);
        return isSmartKey(key) ? SmartSlot.Machine.fromMap(mm, slotDefaultSetting()) : Slot.Machine.fromMap(mm, slotDefaultSetting());
    }

    /** 台ごとの賭け金の範囲(台の個別設定があればそちら)。 */
    public static long slotMin(Slot.Machine m, boolean vip) { long v = Math.round(m.ov("minBet", 0)); return v > 0 ? v : limitMin("slot", vip); }
    public static long slotMax(Slot.Machine m, boolean vip) { long v = Math.round(m.ov("maxBet", 0)); return v > 0 ? v : limitMax("slot", vip); }
    private void saveMachine(String key, Slot.Machine m) { store.putMap(NS_SLOTS, key, m.toMap()); }

    /** 台に座れるか。座れるなら席を取って null、ほかの人が打っているなら理由を返す。 */
    public synchronized String slotClaim(String key, String uuid, String name, long now, Random rng) {
        String[] o = slotOcc.get(key);
        long idle = Math.max(10, TradeSettings.l("casino.slotIdleSec")) * 1000L;
        if (o != null && !o[0].equals(uuid)) {
            if (now - slotOccAt.getOrDefault(key, 0L) < idle) return "この台は、" + (o[1].isEmpty() ? "ほかのお客さん" : o[1] + " さん") + "が打っています";
            slotRelease(key, o[0], now, rng);   // 放置された席は、打ち切って空ける
        }
        Slot.Machine m = slotMachine(key);
        if (m.inBonus() && !m.owner.isEmpty() && !m.owner.equals(uuid)) { slotFinish(key, m, now, rng); }   // 前の人のボーナスが残っていたら精算
        slotOcc.put(key, new String[]{uuid, name == null ? "" : name}); slotOccAt.put(key, now);
        return null;
    }

    /** その台を打っている人の名前(いなければ null)。 */
    public synchronized String slotOccupant(String key) { String[] o = slotOcc.get(key); return o == null ? null : o[1].isEmpty() ? "?" : o[1]; }

    /** 台 → いま座っている人のUUID。 */
    public synchronized Map<String, String> slotOccupants() {
        Map<String, String> m = new LinkedHashMap<>();
        for (Map.Entry<String, String[]> e : slotOcc.entrySet()) m.put(e.getKey(), e.getValue()[0]);
        return m;
    }

    /** 進行中のボーナスを最後まで消化して、持ち主に払い出す。 */
    private long slotFinish(String key, Slot.Machine m, long now, Random rng) {
        if (!m.inBonus()) return 0;
        String owner = m.owner;
        long total0 = m.bonusTotal;
        long pay = Slot.autoFinish(m, rng, payoutPct());
        long all = total0 + pay;
        if (pay > 0) { kpiAdd("slot", 0, pay, now); m.maxOut = Math.max(m.maxOut, all); }
        if (!owner.isEmpty()) {
            P p = player(owner);
            p.chips += pay; p.totalWon += pay;
            if (all >= TradeSettings.l("casino.bigWinChips")) { p.bigWins++; log("casino_big", owner, p.name, all, "スロット ボーナス合計 " + all + "枚", now); }
            save(p);
        }
        m.owner = "";
        saveMachine(key, m);
        return pay;
    }

    /** 席を立つ・ログアウト・放置: 進行中のボーナスは自動で消化して精算し、席を空ける(使用中のしるしを外す)。 */
    public synchronized long slotRelease(String key, String uuid, long now, Random rng) {
        String[] o = slotOcc.get(key);
        if (o == null || !o[0].equals(uuid)) return 0;
        long pay = slotFinish(key, slotMachine(key), now, rng);
        slotOcc.remove(key); slotOccAt.remove(key);
        return pay;
    }

    /** その人が座っている台をすべて空ける(強制ログアウト・切断のとき)。空けた台の数。 */
    public synchronized int slotReleaseAll(String uuid, long now, Random rng) {
        int n = 0;
        for (String k : new ArrayList<>(slotOcc.keySet())) {
            String[] o = slotOcc.get(k);
            if (o != null && o[0].equals(uuid)) { slotRelease(k, uuid, now, rng); n++; }
        }
        return n;
    }

    /** 放置された席を空ける(毎分ぐらい呼ぶ)。 */
    public synchronized int slotSweep(long now, Random rng) {
        int n = 0;
        long idle = Math.max(10, TradeSettings.l("casino.slotIdleSec")) * 1000L;
        for (String k : new ArrayList<>(slotOcc.keySet())) {
            String[] o = slotOcc.get(k);
            if (o != null && now - slotOccAt.getOrDefault(k, 0L) >= idle) { slotRelease(k, o[0], now, rng); n++; }
        }
        return n;
    }

    public synchronized Res slot(String uuid, String name, boolean vip, long bet, long now, Random rng) {
        return slot(uuid, name, vip, slotKey(vip ? 3 : 2, 0), bet, now, rng);
    }

    public synchronized Res slot(String uuid, String name, boolean vip, String key, long bet, long now, Random rng) {
        P p = player(uuid);
        Slot.Machine m = slotMachine(key);
        boolean free = m.inBonus() && (m.owner.isEmpty() || m.owner.equals(uuid));
        String err;
        if (free) err = !enabled() ? "バベルの塔は今お休みです" : vip && !p.passport ? "ハイランクパスポートが必要です" : null;
        else err = checkSlotBet(p, m, bet, vip);
        if (err != null) return Res.no(err);
        if (p.bj != null) return Res.no("ブラックジャックの途中です。先に終えてください");
        String busy = slotClaim(key, uuid, name, now, rng);
        if (busy != null) return Res.no(busy);
        m = slotMachine(key);   // 席を取るときにほかの人のボーナスが精算されているかもしれない
        free = m.inBonus();
        if (!free) { err = checkSlotBet(p, m, bet, vip); if (err != null) return Res.no(err); }
        p.name = name;
        m.roll(Jobs.dayKey(now));
        Slot.Result r = Slot.spin(m, rng, bet, payoutPct());
        p.chips -= r.charged;
        if (m.inBonus() && m.owner.isEmpty()) m.owner = uuid;
        long stake = r.charged;
        p.chips += r.payout; p.plays++; p.totalBet += stake; p.totalWon += r.payout;
        long endTotal = 0;
        for (Object ev : r.events) {
            Map<String, Object> e = Json.obj0(ev);
            if ("bonusEnd".equals(Json.str(e, "t", ""))) endTotal = Json.l(e, "total", 0);
        }
        m.maxOut = Math.max(m.maxOut, Math.max(endTotal, r.payout));
        kpiAdd("slot", stake, r.payout, now);
        long bigAt = TradeSettings.l("casino.bigWinChips");
        if (endTotal >= bigAt || (!r.free && r.payout >= bigAt && r.payout > stake)) {
            p.bigWins++;
            log("casino_big", uuid, name, Math.max(endTotal, r.payout), "スロット " + Math.max(endTotal, r.payout) + "枚(賭け" + (r.free ? m.bonusBet : stake) + ")", now);
        }
        save(p);
        saveMachine(key, m);
        r.big = r.role == Slot.Role.BIG || r.role == Slot.Role.REG || r.role == Slot.Role.RUSH || endTotal >= bigAt;
        Map<String, Object> d = r.toMap(); d.put("chips", p.chips); d.put("info", m.publicInfo()); d.put("endTotal", endTotal); d.put("key", key);
        d.put("minBet", slotMin(m, vip)); d.put("maxBet", slotMax(m, vip));
        return Res.ok(r.payout > 0 || r.big ? r.label : "はずれ", d);
    }

    /** 当たり(ボーナス・AT)の回数。通常の台は BIG+REG+ラッシュ、スマスロは AT+ZERO(チャンスゾーンは入れない)。 */
    static long bonusCount(Slot.Machine m) {
        if (m instanceof SmartSlot.Machine) { SmartSlot.Machine s = (SmartSlot.Machine) m; return s.at + s.zero; }
        return m.big + m.reg + m.rush;
    }

    /** 管理: 台の一覧(設定・内部状態もわかる)。 */
    public synchronized List<Object> slotsView() {
        List<Object> out = new ArrayList<>();
        long day = Jobs.dayKey(System.currentTimeMillis());
        for (int fl = 2; fl <= 3; fl++) for (int id = 1; id <= BabelPlan.slotCount(fl); id++) {
            String key = slotKey(fl, id);
            Slot.Machine m = slotMachine(key);
            m.roll(day);   // 表示のためだけ(保存はしない)
            String occ = slotOccupant(key);
            Map<String, Object> ov = new LinkedHashMap<>();
            for (Map.Entry<String, Double> e : m.ovr.entrySet()) ov.put(e.getKey(), e.getValue());
            Map<String, Object> row = Json.map("key", key, "floor", (long) fl, "id", (long) id, "smart", m.smart(), "ovr", ov, "setting", (long) m.setting, "games", m.games, "sumBet", m.sumBet, "sumOut", m.sumOut,
                    "rtp", m.sumBet > 0 ? m.sumOut / (double) m.sumBet : 0.0, "big", m.big, "reg", m.reg, "rush", m.rush, "mode", m.mode, "left", (long) m.left, "sets", (long) m.sets,
                    "since", (long) m.since, "flag", m.flag, "flagLeft", (long) m.flagLeft, "zone", (long) m.zone, "occupant", occ == null ? "" : occ, "maxChain", m.maxChain,
                    "diff", m.diff(), "today", m.todayGames(), "todayDiff", m.todayDiff(), "prev", m.prevG, "prevDiff", m.prevD, "maxOut", m.maxOut, "bonuses", bonusCount(m));
            if (m instanceof SmartSlot.Machine) { SmartSlot.Machine sm = (SmartSlot.Machine) m; row.put("cz", sm.cz); row.put("at", sm.at); row.put("zero", sm.zero); row.put("jackpots", sm.jackpots); row.put("loop", (long) sm.loop); }
            out.add(row);
        }
        return out;
    }

    /** 管理: 台ごとの個別設定を1つ変える(value が標準と同じ・0 なら、標準に戻す)。 */
    public synchronized Res setSlotOvr(String key, String ovrKey, double value) {
        String[] a = key.split(":");
        int fl, id;
        try { fl = Integer.parseInt(a[0]); id = Integer.parseInt(a[1]); } catch (RuntimeException e) { return Res.no("台は「階:番号」で指定します(例 2:5)"); }
        if ((fl != 2 && fl != 3) || id < 1 || id > BabelPlan.slotCount(fl)) return Res.no("その台はありません: " + key);
        Slot.OvrDef d = Slot.ovrDef(ovrKey);
        if (d == null) return Res.no("そんな項目はありません: " + ovrKey);
        if ((fl == 3 && d.normalOnly) || (fl == 2 && d.smartOnly)) return Res.no("この項目は、その台にはありません(" + d.label + ")");
        if (Double.isNaN(value) || value < d.min || value > d.max) return Res.no(d.label + " は " + (long) d.min + "〜" + (long) d.max + " の範囲です");
        Slot.Machine m = slotMachine(key);
        if (value == d.def) m.ovr.remove(ovrKey); else m.ovr.put(ovrKey, value);
        saveMachine(key, m);
        return Res.ok(key + " 番の台: " + d.label + " を " + (value == d.def ? "標準" : String.valueOf(value)) + " にしました", Json.map("key", key, "ovrKey", ovrKey, "value", value));
    }

    /** 階ぜんぶ(floor=0 なら両方)の台に、同じ個別設定を入れる。 */
    public synchronized Res setSlotOvrAll(int floor, String ovrKey, double value) {
        Slot.OvrDef d = Slot.ovrDef(ovrKey);
        if (d == null) return Res.no("そんな項目はありません: " + ovrKey);
        int n = 0; String why = null;
        for (int fl = 2; fl <= 3; fl++) {
            if (floor != 0 && floor != fl) continue;
            if ((fl == 3 && d.normalOnly) || (fl == 2 && d.smartOnly)) continue;
            for (int id = 1; id <= BabelPlan.slotCount(fl); id++) { Res r = setSlotOvr(slotKey(fl, id), ovrKey, value); if (r.ok) n++; else why = r.msg; }
        }
        return n > 0 ? Res.ok(n + "台の " + d.label + " を変えました", Json.map("count", (long) n)) : Res.no(why == null ? "変えられる台がありません" : why);
    }

    public synchronized Res setSlotSetting(String key, int setting) {
        String[] a = key.split(":");
        int fl, id;
        try { fl = Integer.parseInt(a[0]); id = Integer.parseInt(a[1]); } catch (RuntimeException e) { return Res.no("台は「階:番号」で指定します(例 2:5)"); }
        if ((fl != 2 && fl != 3) || id < 1 || id > BabelPlan.slotCount(fl)) return Res.no("その台はありません: " + key);
        if (setting < 1 || setting > 6) return Res.no("設定は1〜6です");
        Slot.Machine m = slotMachine(key);
        m.setting = setting;
        saveMachine(key, m);
        return Res.ok(key + " 番の台を、設定" + setting + " にしました", Json.map("key", key, "setting", (long) setting));
    }

    /** 階ぜんぶ(floor=0 なら両方)の台を、同じ設定にする。 */
    public synchronized Res setSlotSettingAll(int floor, int setting) {
        if (setting < 1 || setting > 6) return Res.no("設定は1〜6です");
        int n = 0;
        for (int fl = 2; fl <= 3; fl++) {
            if (floor != 0 && floor != fl) continue;
            for (int id = 1; id <= BabelPlan.slotCount(fl); id++) { String key = slotKey(fl, id); Slot.Machine m = slotMachine(key); m.setting = setting; saveMachine(key, m); n++; }
        }
        return Res.ok(n + "台を、設定" + setting + " にしました", Json.map("count", (long) n));
    }

    public synchronized Res roulette(String uuid, String name, boolean vip, List<Casino.RlBet> bets, long now, Random rng) {
        P p = player(uuid);
        if (bets == null || bets.isEmpty()) return Res.no("賭けるところを選んでください");
        if (bets.size() > 60) return Res.no("賭けが多すぎます");
        long total = 0;
        for (Casino.RlBet b : bets) {
            String e = Casino.rlValidate(b);
            if (e != null) return Res.no(e);
            if (b.amount < limitMin("rl", vip)) return Res.no("1つの賭けは、最低 " + limitMin("rl", vip) + "枚からです");
            total += b.amount;
        }
        if (total > limitMax("rl", vip)) return Res.no("1回転の賭けは、合計 " + limitMax("rl", vip) + "枚までです");
        if (!enabled()) return Res.no("バベルの塔は今お休みです");
        if (vip && !p.passport) return Res.no("ハイランクパスポートが必要です");
        if (p.chips < total) return Res.no("チップが足りません(いま" + p.chips + "枚)");
        if (p.bj != null) return Res.no("ブラックジャックの途中です。先に終えてください");
        p.name = name; p.chips -= total;
        Casino.RlResult r = Casino.rlSpin(rng, bets, payoutPct());
        settle(p, "ルーレット", total, r.payout, now);
        if (r.payout > 0 && r.number == 0) kpiAdd("rl", total, r.payout, now, "win", "zero"); else if (r.payout > 0) kpiAdd("rl", total, r.payout, now, "win"); else kpiAdd("rl", total, r.payout, now);
        save(p);
        Map<String, Object> d = r.toMap(); d.put("chips", p.chips);
        return Res.ok(r.payout > 0 ? r.number + " で当たり +" + r.payout + "枚" : r.number + "(はずれ)", d);
    }

    public synchronized Casino.Blackjack bjOf(String uuid) {
        P p = player(uuid);
        return p.bj == null ? null : Casino.Blackjack.load(p.bj);
    }

    /** 画面用(進行中でなければ空のMap)。 */
    public synchronized Map<String, Object> bjView(String uuid) {
        P p = player(uuid);
        if (p.bj == null) return Json.map("active", false, "chips", p.chips);
        Map<String, Object> m = Casino.Blackjack.load(p.bj).toMap(); m.put("active", true); m.put("chips", p.chips);
        return m;
    }

    public synchronized Res bjDeal(String uuid, String name, boolean vip, long bet, long now, Random rng) {
        P p = player(uuid);
        if (p.bj != null) return Res.no("ブラックジャックの途中です");
        String err = checkBet(p, "bj", bet, vip);
        if (err != null) return Res.no(err);
        p.name = name; p.chips -= bet;
        Casino.Blackjack g = new Casino.Blackjack();
        g.deal(rng, bet, payoutPct(), now);
        return bjAfter(p, g, now, "配りました");
    }

    public synchronized Res bjAct(String uuid, String name, String action, long now, Random rng) {
        P p = player(uuid);
        if (p.bj == null) return Res.no("ゲームが始まっていません");
        Casino.Blackjack g = Casino.Blackjack.load(p.bj);
        if (g.over()) { p.bj = null; save(p); return Res.no("そのゲームは終わっています"); }
        double pct = payoutPct();
        String msg;
        switch (action) {
            case "hit": g.hit(rng, pct); msg = "ヒット"; break;
            case "stand": g.stand(rng, pct); msg = "ステイ"; break;
            case "double":
                if (!g.canDouble()) return Res.no("ダブルダウンは、最初の2枚のときだけです");
                if (p.chips < g.bet) return Res.no("チップが足りません(あと" + (g.bet - p.chips) + "枚)");
                p.chips -= g.bet; g.doubleDown(rng, pct); msg = "ダブルダウン"; break;
            default: return Res.no("その操作はできません");
        }
        p.name = name;
        return bjAfter(p, g, now, msg);
    }

    private Res bjAfter(P p, Casino.Blackjack g, long now, String msg) {
        if (g.over()) {
            settle(p, "ブラックジャック", g.bet + g.extra, g.payout, now);
            kpiBj(g, now);
            p.bj = null;
            save(p);
            Map<String, Object> d = g.toMap(); d.put("active", false); d.put("chips", p.chips);
            return Res.ok(bjText(g), d);
        }
        p.bj = g.save();
        save(p);
        Map<String, Object> d = g.toMap(); d.put("active", true); d.put("chips", p.chips);
        return Res.ok(msg, d);
    }

    static String bjText(Casino.Blackjack g) {
        long net = g.payout - (g.bet + g.extra);
        switch (g.outcome) {
            case BLACKJACK: return "ブラックジャック! +" + net + "枚";
            case WIN: return "勝ち +" + net + "枚";
            case DEALER_BUST: return "ディーラーがバースト! +" + net + "枚";
            case PUSH: return "引き分け(賭け金が戻ります)";
            case BUST: return "バースト… " + net + "枚";
            default: return "負け " + net + "枚";
        }
    }

    /** 席を離れたとき・時間切れ: 途中のブラックジャックは、ステイして終わらせる。 */
    public synchronized boolean bjFinish(String uuid, long now, Random rng) {
        P p = player(uuid);
        if (p.bj == null) return false;
        Casino.Blackjack g = Casino.Blackjack.load(p.bj);
        if (!g.over()) g.stand(rng, payoutPct());
        settle(p, "ブラックジャック", g.bet + g.extra, g.payout, now);
        kpiBj(g, now);
        p.bj = null; save(p);
        return true;
    }

    /** 放置されたブラックジャックを終わらせる(毎分ぐらい呼ぶ)。 */
    public synchronized int bjSweep(long now, Random rng) {
        int n = 0;
        long limit = TradeSettings.l("casino.bjTimeoutMin") * 60_000L;
        for (String id : store.ids(NS_PLAYERS)) {
            P p = player(id);
            if (p.bj == null) continue;
            long started = Json.l(p.bj, "startedMs", 0);
            if (now - started >= limit && bjFinish(id, now, rng)) n++;
        }
        return n;
    }

    // ================================================================== カジノKPI(スロット・ブラックジャック・ルーレット)
    // 台ごとの数字(総ゲーム・賭け・払い戻し・差枚・BIG/REG/ラッシュ・最大)は台そのものが持っている。ここは、ゲーム種ごとの合計と、日ごとの推移。
    public static final String KEY_KPI = "casinokpi";

    private Map<String, Object> kpiDoc() {
        Map<String, Object> m = store.getMap(Store.NS_META, KEY_KPI);
        return m == null ? new LinkedHashMap<>() : new LinkedHashMap<>(m);
    }

    /** 集計に1回ぶん足す。kind = slot / bj / rl。flags は数えたいもの(win・push・lose・bj・bust・dbl・zero・bonus など)。 */
    private void kpiAdd(String kind, long bet, long out, long now, String... flags) {
        try {
            Map<String, Object> doc = kpiDoc();
            long day = Jobs.dayKey(now);
            if (!doc.containsKey("since")) doc.put("since", now);
            Map<String, Object> k = new LinkedHashMap<>(Json.obj(doc, kind));
            k.put("n", Json.l(k, "n", 0) + (bet > 0 ? 1 : 0)); k.put("bet", Json.l(k, "bet", 0) + bet); k.put("out", Json.l(k, "out", 0) + out);
            k.put("max", Math.max(Json.l(k, "max", 0), out)); k.put("maxBet", Math.max(Json.l(k, "maxBet", 0), bet));
            for (String f : flags) if (f != null) k.put(f, Json.l(k, f, 0) + 1);
            doc.put(kind, k);
            Map<String, Object> days = new LinkedHashMap<>(Json.obj(doc, "days"));
            String dk = String.valueOf(day);
            Map<String, Object> dm = new LinkedHashMap<>(Json.obj(days, dk));
            Map<String, Object> dd = new LinkedHashMap<>(Json.obj(dm, kind));
            dd.put("n", Json.l(dd, "n", 0) + (bet > 0 ? 1 : 0)); dd.put("bet", Json.l(dd, "bet", 0) + bet); dd.put("out", Json.l(dd, "out", 0) + out);
            dm.put(kind, dd); days.put(dk, dm);
            for (Iterator<String> it = days.keySet().iterator(); it.hasNext(); ) {
                try { if (Long.parseLong(it.next()) < day - 20) it.remove(); } catch (NumberFormatException e) { it.remove(); }
            }
            doc.put("days", days);
            store.putMap(Store.NS_META, KEY_KPI, doc);
        } catch (RuntimeException ignored) { /* 集計の失敗で、ゲームを止めない */ }
    }

    private void kpiBj(Casino.Blackjack g, long now) {
        List<String> fl = new ArrayList<>();
        switch (g.outcome) {
            case BLACKJACK: fl.add("bj"); fl.add("win"); break;
            case WIN: case DEALER_BUST: fl.add("win"); break;
            case PUSH: fl.add("push"); break;
            case BUST: fl.add("bust"); fl.add("lose"); break;
            default: fl.add("lose"); break;
        }
        if (g.doubled) fl.add("dbl");
        kpiAdd("bj", g.bet + g.extra, g.payout, now, fl.toArray(new String[0]));
    }

    private static Map<String, Object> kpiGame(Map<String, Object> k) {
        long n = Json.l(k, "n", 0), bet = Json.l(k, "bet", 0), out = Json.l(k, "out", 0);
        Map<String, Object> m = new LinkedHashMap<>(k);
        m.put("n", n); m.put("bet", bet); m.put("out", out); m.put("diff", out - bet);   // diff = お客さん側の差枚(プラス=お客さんが勝っている)
        m.put("rtp", bet > 0 ? out / (double) bet : 0.0); m.put("house", bet - out);
        return m;
    }

    /** 管理: カジノの数字(ゲーム種ごとの合計・台ごと・日ごとの推移)。 */
    public synchronized Map<String, Object> casinoKpi(long now) {
        Map<String, Object> doc = kpiDoc();
        long day = Jobs.dayKey(now);
        long[] nm = new long[8], sm = new long[8];   // games, bet, out, bonuses, todayG, todayDiff, maxOut, machines
        for (int fl = 2; fl <= 3; fl++) for (int id = 1; id <= BabelPlan.slotCount(fl); id++) {
            Slot.Machine m = slotMachine(slotKey(fl, id));
            m.roll(day);
            long[] a = m.smart() ? sm : nm;
            a[0] += m.games; a[1] += m.sumBet; a[2] += m.sumOut; a[3] += bonusCount(m); a[4] += m.todayGames(); a[5] += m.todayDiff(); a[6] = Math.max(a[6], m.maxOut); a[7]++;
        }
        Map<String, Object> slot = Json.map("normal", slotTotals(nm), "smart", slotTotals(sm));
        List<Object> days = new ArrayList<>();
        Map<String, Object> dm = Json.obj(doc, "days");
        for (long d = day - 13; d <= day; d++) {
            Map<String, Object> x = Json.obj(dm, String.valueOf(d));
            Map<String, Object> row = Json.map("day", d, "slot", kpiGame(Json.obj(x, "slot")), "bj", kpiGame(Json.obj(x, "bj")), "rl", kpiGame(Json.obj(x, "rl")));
            days.add(row);
        }
        return Json.map("day", day, "since", Json.l(doc, "since", 0), "slot", slot, "bj", kpiGame(Json.obj(doc, "bj")), "rl", kpiGame(Json.obj(doc, "rl")), "days", days);
    }

    private static Map<String, Object> slotTotals(long[] a) {
        return Json.map("machines", a[7], "games", a[0], "bet", a[1], "out", a[2], "diff", a[2] - a[1], "rtp", a[1] > 0 ? a[2] / (double) a[1] : 0.0, "bonuses", a[3],
                "bonusRate", a[3] > 0 ? a[0] / (double) a[3] : 0.0, "today", a[4], "todayDiff", a[5], "maxOut", a[6]);
    }

    // ---- 台の上に出す「データカウンタ」(ホールの台データ表示のように、台番号・総回転・ボーナス回数・確率・差枚)
    private static String n0(long v) { return String.format(Locale.ROOT, "%,d", v); }
    private static String sgn(long v) { return (v > 0 ? "+" : "") + n0(v); }

    /** key の台のデータカウンタ。{lines, colors}(1行ずつ)。お客さんに見せていい数字だけ(設定・内部当選は出さない)。 */
    public synchronized Map<String, Object> slotCounter(String key, long now) {
        Slot.Machine m = slotMachine(key);
        m.roll(Jobs.dayKey(now));
        String[] a = key.split(":");
        boolean vip = isSmartKey(key);
        String occ = slotOccupant(key);
        List<Object> lines = new ArrayList<>(), colors = new ArrayList<>();
        String head = (vip ? "VIP " : "") + a[1] + "番台" + (occ != null ? "  遊技中" : "") + (m.inBonus() ? "  " + m.mode : "");
        lines.add(head); colors.add(vip ? "light_purple" : "gold");
        lines.add("総回転 " + n0(m.games) + "G   ハマり " + n0(m.since) + "G"); colors.add("white");
        lines.add("当日 " + n0(m.todayGames()) + "G   前日 " + n0(m.prevG) + "G"); colors.add("gray");
        if (m instanceof SmartSlot.Machine) { SmartSlot.Machine s = (SmartSlot.Machine) m; lines.add("CZ " + s.cz + "   AT " + s.at + "   ZERO " + s.zero); }
        else lines.add("BIG " + m.big + "   REG " + m.reg + "   RUSH " + m.rush);
        colors.add(vip ? "aqua" : "red");
        long bc = bonusCount(m);
        lines.add("当り確率 " + (bc > 0 ? "1/" + n0(Math.round(m.games / (double) bc)) : "-") + "   最大 " + n0(m.maxOut) + "枚"); colors.add("yellow");
        long diff = m.diff();
        lines.add("差枚 " + sgn(diff) + "   当日 " + sgn(m.todayDiff())); colors.add(diff >= 0 ? "green" : "red");
        return Json.map("lines", lines, "colors", colors);
    }

    // ================================================================== 景品
    public static final class Prize {
        public String id = "", name = "", item = ""; public int count = 1; public long chips;
        public Map<String, Object> toMap() { return Json.map("id", id, "name", name, "item", item, "count", (long) count, "chips", chips); }
        public static Prize fromMap(Map<String, Object> m) {
            Prize p = new Prize(); p.id = Json.str(m, "id", ""); p.name = Json.str(m, "name", ""); p.item = Json.str(m, "item", ""); p.count = Json.i(m, "count", 1); p.chips = Json.l(m, "chips", 1);
            return p;
        }
    }

    private static Prize pz(String id, String name, String item, int count, long chips) { Prize p = new Prize(); p.id = id; p.name = name; p.item = item; p.count = count; p.chips = chips; return p; }

    public static List<Prize> defaultPrizes() {
        List<Prize> l = new ArrayList<>();
        l.add(pz("hay", "干し草(馬のエサ)", "minecraft:hay_block", 16, 10));
        l.add(pz("beef", "焼き肉", "minecraft:cooked_beef", 32, 6));
        l.add(pz("gcarrot", "金のニンジン", "minecraft:golden_carrot", 16, 15));
        l.add(pz("gapple", "金のリンゴ", "minecraft:golden_apple", 1, 40));
        l.add(pz("xp", "経験値のビン", "minecraft:experience_bottle", 16, 60));
        l.add(pz("iron", "鉄インゴット", "minecraft:iron_ingot", 32, 20));
        l.add(pz("lapis", "ラピスラズリ", "minecraft:lapis_lazuli", 32, 15));
        l.add(pz("redstone", "レッドストーン", "minecraft:redstone", 64, 15));
        l.add(pz("pearl", "エンダーパール", "minecraft:ender_pearl", 8, 60));
        l.add(pz("nametag", "名札", "minecraft:name_tag", 1, 30));
        l.add(pz("saddle", "鞍", "minecraft:saddle", 1, 100));
        l.add(pz("ihorse", "鉄の馬鎧", "minecraft:iron_horse_armor", 1, 150));
        l.add(pz("ghorse", "金の馬鎧", "minecraft:golden_horse_armor", 1, 300));
        l.add(pz("egapple", "エンチャントされた金のリンゴ", "minecraft:enchanted_golden_apple", 1, 400));
        l.add(pz("totem", "不死のトーテム", "minecraft:totem_of_undying", 1, 600));
        return l;
    }

    public synchronized List<Prize> prizes() {
        Map<String, Object> m = store.getMap(Store.NS_META, PRIZES_ID);
        if (m == null) return defaultPrizes();
        List<Prize> l = new ArrayList<>();
        for (Object o : Json.list(m, "prizes")) l.add(Prize.fromMap(Json.obj0(o)));
        return l;
    }

    public synchronized Res savePrizes(List<Prize> l) {
        if (l == null || l.size() > 60) return Res.no("景品は60個までです");
        Set<String> ids = new HashSet<>();
        List<Object> out = new ArrayList<>();
        for (Prize p : l) {
            if (p.id == null || !p.id.matches("[a-z0-9_]{1,24}")) return Res.no("景品のIDは英数字と_だけ(24文字まで): " + p.id);
            if (!ids.add(p.id)) return Res.no("景品のIDが重複しています: " + p.id);
            if (p.item == null || !p.item.matches("[a-z0-9_.-]+:[a-z0-9_/.-]+")) return Res.no("アイテムIDの形が違います(例 minecraft:saddle): " + p.item);
            if (Exchange.accepts(p.item)) return Res.no("換金所で換金できるアイテムは、景品にできません(お金が増え続けてしまうため): " + p.item);
            if (p.count < 1 || p.count > 2304) return Res.no("個数は 1〜2304 です: " + p.id);
            if (p.chips < 1 || p.chips > 100_000_000L) return Res.no("チップの枚数が範囲外です: " + p.id);
            if (p.name == null || p.name.isBlank()) p.name = p.item;
            out.add(p.toMap());
        }
        store.putMap(Store.NS_META, PRIZES_ID, Json.map("prizes", out));
        return Res.ok("景品を保存しました(" + l.size() + "個)");
    }

    public synchronized Res resetPrizes() { store.delete(Store.NS_META, PRIZES_ID); return Res.ok("景品を標準に戻しました"); }

    /** qty 個ぶん交換する。成功したら data に item と個数(合計)が入る。渡すのはゲーム側。 */
    public synchronized Res buyPrize(String uuid, String name, String prizeId, int qty, long now) {
        if (!enabled()) return Res.no("バベルの塔は今お休みです");
        if (qty < 1 || qty > 64) return Res.no("個数は 1〜64 です");
        Prize pr = null;
        for (Prize x : prizes()) if (x.id.equals(prizeId)) pr = x;
        if (pr == null) return Res.no("その景品はありません");
        P p = player(uuid);
        long cost = Money.mul(pr.chips, qty);
        if (p.chips < cost) return Res.no("チップが足りません(" + cost + "枚 必要。いま" + p.chips + "枚)");
        p.chips -= cost; p.name = name; save(p);
        log("casino_prize", uuid, name, 0, pr.name + "×" + (pr.count * qty) + " (" + cost + "枚)", now);
        return Res.ok(pr.name + " ×" + (pr.count * qty) + " と交換しました", Json.map("item", pr.item, "count", (long) pr.count * qty, "chips", p.chips));
    }

    // ================================================================== 画面・管理用
    public synchronized Map<String, Object> status(String uuid) {
        P p = player(uuid);
        List<Object> rooms = new ArrayList<>();
        for (RoomDoc d : roomsOf(uuid)) {
            BabelPlan.Room r = BabelPlan.room(d.number);
            rooms.add(Json.map("number", (long) d.number, "floor", (long) (d.number / 100), "type", r == null ? "" : r.type, "since", d.since, "paid", d.paid));
        }
        Tower t = tower();
        return Json.map("enabled", enabled(), "built", t.placed && t.built, "right", p.right, "passport", p.passport, "chips", p.chips, "plays", p.plays, "totalBet", p.totalBet,
                "totalWon", p.totalWon, "bigWins", p.bigWins, "rooms", rooms, "rightPrice", TradeSettings.l("babel.rightPrice"),
                "storageVacant", (long) vacantCount("storage"), "mansionVacant", (long) vacantCount("mansion"));
    }

    public synchronized Map<String, Object> adminView() {
        Tower t = tower();
        List<Object> floors = new ArrayList<>();
        for (int n = 1; n <= BabelPlan.FLOORS; n++) {
            int total = BabelPlan.roomCount(n), used = 0;
            for (BabelPlan.Room r : BabelPlan.rooms(n)) if (!roomDoc(r.number).vacant()) used++;
            floors.add(Json.map("floor", (long) n, "name", BabelPlan.floorName(n), "zone", BabelPlan.zone(n), "rooms", (long) total, "used", (long) used));
        }
        List<Object> rooms = new ArrayList<>();
        for (RoomDoc d : allRoomDocs()) rooms.add(d.toMap());
        List<P> ps = players();
        ps.sort((a, b) -> Long.compare(b.chips, a.chips));
        List<Object> pl = new ArrayList<>();
        long chipsAll = 0, rights = 0, passports = 0, bet = 0, won = 0;
        for (P p : ps) {
            chipsAll += p.chips; bet += p.totalBet; won += p.totalWon;
            if (p.right) rights++;
            if (p.passport) passports++;
        }
        for (int i = 0; i < Math.min(50, ps.size()); i++) { P p = ps.get(i); pl.add(Json.map("uuid", p.uuid, "name", p.name, "chips", p.chips, "right", p.right, "passport", p.passport, "plays", p.plays, "totalBet", p.totalBet, "totalWon", p.totalWon, "bigWins", p.bigWins)); }
        List<Object> prizes = new ArrayList<>();
        for (Prize pr : prizes()) prizes.add(pr.toMap());
        return Json.map("enabled", enabled(), "tower", t.toMap(), "stages", (long) BabelPlan.stageCount(), "floors", floors, "rooms", rooms, "players", pl, "prizes", prizes, "slots", slotsView(), "kpi", casinoKpi(System.currentTimeMillis()), "slotOvrNormal", Slot.ovrDefs(false), "slotOvrSmart", Slot.ovrDefs(true), "slotDefault", (long) slotDefaultSetting(),
                "totals", Json.map("chips", chipsAll, "rights", rights, "passports", passports, "totalBet", bet, "totalWon", won, "players", (long) ps.size(),
                        "storageVacant", (long) vacantCount("storage"), "mansionVacant", (long) vacantCount("mansion")));
    }
}
