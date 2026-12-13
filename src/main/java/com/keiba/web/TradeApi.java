package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.CpuOwner.Cat;
import com.keiba.core.Enums.*;
import com.keiba.core.Ranch.Res;

import java.util.*;

/** コンピューター馬主・セール・売買サイトの管理API(管理者)とマイページAPI(プレイヤー)。 */
public final class TradeApi {
    private final GameData data;
    private final Economy eco;
    private volatile TradeHub hub;

    public TradeApi(GameData data, Economy eco) { this.data = data; this.eco = eco; }

    public void setHub(TradeHub h) { this.hub = h; }
    public TradeHub hub() { return hub; }

    private TradeHub need() {
        TradeHub h = hub;
        if (h == null) throw new WebAdmin.HttpError(503, "取引機能が動いていません");
        return h;
    }

    private static Map<String, Object> res(Res r) { return r.ok ? Json.map("ok", true, "message", r.message) : Json.map("ok", false, "message", r.message, "error", r.message); }
    private static Map<String, Object> resWith(Res r, Map<String, Object> extra) {
        Map<String, Object> m = new LinkedHashMap<>(extra); m.put("ok", r.ok); m.put("message", r.message);
        if (!r.ok) m.put("error", r.message);
        return m;
    }

    // ================================================================== 管理者

    static List<Object> enumNames(Enum<?>[] v) { List<Object> l = new ArrayList<>(); for (Enum<?> e : v) l.add(e.name()); return l; }

    Object admin(String method, String[] seg, Map<String, Object> in, String query, long now) {
        TradeHub h = need();
        switch (seg[0]) {
            case "cpu-owners": return cpuOwners(h, method, seg, in, now);
            case "farms": return adminFarms(h, method, seg, in, now);
            case "sale-venues": return venues(h, method, seg, in, now);
            case "sales": return adminSales(h, method, seg, in, now);
            case "market": return adminMarket(h, method, seg, now);
            case "trade-settings": return settings(h, method, seg, in);
            case "exchange": return adminExchange(h, method, seg, in, now);
            case "babel": return BabelApi.admin(h, method, seg, in, now);
            case "stocks": return adminStocks(h, method, seg, in, now);
            case "seed-defaults": {   // 標準の馬主・牧場を(名前が無いものだけ)追加
                if (!method.equals("POST")) throw new WebAdmin.HttpError(405, "未対応の操作です");
                boolean ow = Json.b(in, "owners", true), fm = Json.b(in, "farms", true);
                int n = DefaultOwners.seed(h.cpus, ow, fm, now);
                return Json.map("ok", true, "added", n);
            }
            default: throw new WebAdmin.HttpError(404, "そのAPIはありません");
        }
    }

    /** 換金所の管理: GET=レート・設定の要点・場所の一覧、POST shop=場所の登録・変更、POST shop/<id>/build=建築依頼、DELETE shop/<id>。 */
    private Object adminExchange(TradeHub h, String method, String[] seg, Map<String, Object> in, long now) {
        Exchange ex = h.exchange;
        if (seg.length == 1) {
            if (!method.equals("GET")) throw new WebAdmin.HttpError(405, "未対応の操作です");
            List<Object> shops = new ArrayList<>();
            for (Exchange.Shop s : ex.shops()) shops.add(s.toMap());
            Map<String, Object> v = new LinkedHashMap<>(ex.view(null, now));
            v.put("shops", shops);
            return v;
        }
        if (!seg[1].equals("shop")) throw new WebAdmin.HttpError(404, "そのAPIはありません");
        if (seg.length == 2 && (method.equals("POST") || method.equals("PUT"))) {
            Exchange.Shop s = Json.str(in, "id", "").isEmpty() ? new Exchange.Shop() : ex.shop(Json.str(in, "id", ""));
            if (s == null) throw new WebAdmin.HttpError(404, "その換金所はありません");
            s.name = Json.str(in, "name", s.name);
            if (in.containsKey("x") || in.containsKey("y") || in.containsKey("z")) {
                s.dim = Json.str(in, "dim", s.dim); s.x = Json.i(in, "x", s.x); s.y = Json.i(in, "y", s.y); s.z = Json.i(in, "z", s.z); s.rot = Math.floorMod(Json.i(in, "rot", s.rot), 4);
                s.placed = true; s.built = false;
            }
            if (Json.b(in, "build", false)) { if (!s.placed) throw new WebAdmin.HttpError(400, "先に場所(x,y,z)を決めてください"); s.buildRequested = true; s.built = false; }
            return Json.map("ok", true, "shop", ex.saveShop(s).toMap());
        }
        if (seg.length == 3 && method.equals("DELETE")) { ex.deleteShop(seg[2]); return Json.map("ok", true); }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    private Map<String, Object> horseRow(Horse x, long now) {
        Cat c = CpuOwner.catOf(x, now, Training.CFG.yearMs);
        return Json.map("id", x.id, "name", x.name, "sex", x.sex.label, "cat", c == null ? "" : c.name(), "catLabel", c == null ? "引退(対象外)" : c.label,
                "age", Math.round(x.ageYears(now, Training.CFG.yearMs) * 10) / 10.0, "total", x.stats.total() / 5, "potential", x.potential.total() / 5,
                "runs", x.runs, "wins", x.wins, "g1Wins", x.g1Wins, "retired", x.retired, "pregnant", x.pregnantUntilMs > 0, "saleRef", x.saleRef, "registered", !x.registeredRaceId.isEmpty(),
                "studFee", x.studAvailable ? x.studFee : -1, "fair", c == null ? 0 : Valuation.horseFair(data, x, c, now), "growth", x.growth.label, "lineage", x.lineage);
    }

    private Object cpuOwners(TradeHub h, String method, String[] seg, Map<String, Object> in, long now) {
        CpuOwners co = h.cpus;
        if (seg.length == 1) {
            if (method.equals("GET")) {
                List<Object> l = new ArrayList<>();
                for (CpuOwner o : co.list()) l.add(co.view(o, now));
                return Json.map("items", l, "options", options(), "now", now);
            }
            if (method.equals("POST") || method.equals("PUT")) return saveOwner(h, in, now);
        }
        String id = seg[1];
        CpuOwner o = co.get(id);
        if (seg.length == 2) {
            if (method.equals("GET")) {
                if (o == null) throw new WebAdmin.HttpError(404, "その馬主はいません");
                Map<String, Object> v = new LinkedHashMap<>(co.view(o, now));
                List<Object> hs = new ArrayList<>();
                for (Horse x : co.loadAll(o)) hs.add(horseRow(x, now));
                v.put("horses", hs);
                return v;
            }
            if (method.equals("PUT") || method.equals("POST")) { in.put("id", id); return saveOwner(h, in, now); }
            if (method.equals("DELETE")) return res(co.delete(id, now));
        }
        if (seg.length == 3 && method.equals("POST") && o != null) {
            switch (seg[2]) {
                case "slot": co.runSlotNow(now); return Json.map("ok", true, "message", "成長・引退の判断を行いました");
                case "breed": return Json.map("ok", true, "message", "種付けを" + co.breedNow(id, now) + "頭行いました");
                case "fund": { long amt = Json.l(in, "amount", 0); if (amt <= 0 || amt > 1_000_000_000L) throw new IllegalArgumentException("金額が不正です"); h.trade.eco.deposit(o.uuid(), amt); return Json.map("ok", true, "balance", h.trade.eco.balance(o.uuid())); }
                default: break;
            }
        }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    private Object saveOwner(TradeHub h, Map<String, Object> in, long now) {
        CpuOwner o = CpuOwner.fromMap(in);
        boolean seed = Json.b(in, "seed", true);
        if (!o.id.isEmpty() && h.cpus.get(o.id) == null) o.id = "";    // 知らないIDなら新規
        CpuOwner saved = h.cpus.save(o, seed, now);
        return Json.map("ok", true, "item", h.cpus.view(saved, now));
    }

    private Map<String, Object> options() {
        List<Object> lines = new ArrayList<>();
        for (StallionDef s : data.stallions.values()) lines.add(s.lineage.isEmpty() ? s.name : s.lineage);
        return Json.map("styles", enumNames(Style.values()), "surfaces", enumNames(Surface.values()), "distances", enumNames(DistanceType.values()), "growths", enumNames(Growth.values()),
                "lines", lines, "styleLabels", labels(Style.values()), "distanceLabels", labels(DistanceType.values()), "growthLabels", labels(Growth.values()), "surfaceLabels", labels(Surface.values()));
    }

    private static Map<String, Object> labels(Enum<?>[] vs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Enum<?> e : vs) {
            try { m.put(e.name(), e.getClass().getField("label").get(e)); } catch (ReflectiveOperationException ex) { m.put(e.name(), e.name()); }
        }
        return m;
    }

    private Object venues(TradeHub h, String method, String[] seg, Map<String, Object> in, long now) {
        Sales s = h.sales;
        if (seg.length == 1) {
            if (method.equals("GET")) {
                List<Object> l = new ArrayList<>();
                for (SaleVenue v : s.venues()) {
                    Map<String, Object> m = new LinkedHashMap<>(v.view());
                    Sales.Event ev = s.activeAt(v.id);
                    m.put("active", ev == null ? null : s.eventSummary(ev, now));
                    long nx = v.nextStart(now); m.put("nextStartMs", nx);
                    l.add(m);
                }
                return Json.map("items", l, "cats", enumNames(Cat.values()), "catLabels", catLabels(), "now", now);
            }
            if (method.equals("POST") || method.equals("PUT")) return saveVenue(s, in);
        }
        if (seg.length == 2) {
            if (method.equals("PUT") || method.equals("POST")) { in.put("id", seg[1]); return saveVenue(s, in); }
            if (method.equals("DELETE")) { s.deleteVenue(seg[1], now); return Json.map("ok", true); }
        }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    static Map<String, Object> catLabels() { Map<String, Object> m = new LinkedHashMap<>(); for (Cat c : Cat.values()) m.put(c.name(), c.label); return m; }

    private Object saveVenue(Sales s, Map<String, Object> in) {
        SaleVenue v = SaleVenue.fromMap(in);
        SaleVenue old = v.id.isEmpty() ? null : s.venue(v.id);
        if (old != null && !in.containsKey("dim")) { v.dim = old.dim; v.x = old.x; v.y = old.y; v.z = old.z; v.facing = old.facing; v.built = old.built; }
        v = s.saveVenue(v);
        return Json.map("ok", true, "item", v.view());
    }

    private Object adminSales(TradeHub h, String method, String[] seg, Map<String, Object> in, long now) {
        Sales s = h.sales;
        if (seg.length == 1 && method.equals("GET")) {
            List<Object> l = new ArrayList<>();
            int n = 0; for (Sales.Event e : s.events()) { if (n++ >= 60) break; l.add(s.eventSummary(e, now)); }
            return Json.map("items", l, "now", now);
        }
        if (seg.length == 2 && seg[1].equals("open") && method.equals("POST")) return res(s.openNow(Json.str(in, "venueId", ""), Math.max(0, Json.i(in, "startInMin", 10)), now));
        if (seg.length == 2 && method.equals("GET")) {
            Sales.Event e = s.get(seg[1]);
            if (e == null) throw new WebAdmin.HttpError(404, "そのセールはありません");
            return s.eventView(e, "", true, now);
        }
        if (seg.length == 3 && seg[2].equals("cancel") && method.equals("POST")) return res(s.cancelEvent(seg[1], now));
        if (seg.length == 3 && seg[2].equals("skip") && method.equals("POST")) return res(s.skip(seg[1], Json.str(in, "step", ""), now));
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    private Object adminMarket(TradeHub h, String method, String[] seg, long now) {
        Market m = h.market;
        if (seg.length == 1 && method.equals("GET")) {
            List<Object> l = new ArrayList<>();
            int n = 0; for (Market.Listing x : m.all()) { if (n++ >= 200) break; l.add(m.view(x, "", true, now)); }
            return Json.map("items", l, "stats", m.stats(), "now", now);
        }
        if (seg.length == 3 && seg[2].equals("cancel") && method.equals("POST")) return res(m.cancel(seg[1], "", true, now));
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    private Object settings(TradeHub h, String method, String[] seg, Map<String, Object> in) { return settingsOn(h.data.store, method, seg, in); }

    /** 数値設定(TradeSettings)の取得・保存。取引機能が無効な環境でも、荒らし対策・バックアップの設定を変えられるよう単独で使える。 */
    static Object settingsOn(Store store, String method, String[] seg, Map<String, Object> in) {
        if (seg.length == 1) {
            if (method.equals("PUT") || method.equals("POST")) {
                Map<String, Object> vals = Json.obj(in, "values");
                int n = 0;
                for (Map.Entry<String, Object> e : vals.entrySet()) {
                    if (!(e.getValue() instanceof Number num) || TradeSettings.def(e.getKey()) == null) continue;
                    // 画面は全項目を送ってくる。変えていない項目は「変えた」扱いにしない(設定ファイルの値を残すため)
                    if (!TradeSettings.isSet(e.getKey()) && Math.abs(TradeSettings.get(e.getKey()) - num.doubleValue()) < 1e-9) continue;
                    if (TradeSettings.set(e.getKey(), num.doubleValue())) n++;
                }
                TradeSettings.save(store);
                return Json.map("ok", true, "changed", n, "items", TradeSettings.describe());
            }
            return Json.map("items", TradeSettings.describe());
        }
        if (seg.length == 2 && seg[1].equals("reset") && method.equals("POST")) { TradeSettings.reset(); TradeSettings.save(store); return Json.map("ok", true, "items", TradeSettings.describe()); }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    // ================================================================== 生産牧場(管理者)

    private String playerName(String uuid) {
        Map<String, Object> m = data.store.getMap(Store.NS_PLAYERS, uuid);
        if (m == null) m = data.store.getMap(Store.NS_ACCOUNTS, uuid);
        return m == null ? uuid : Json.str(m, "name", uuid);
    }

    private Map<String, Object> farmView(TradeHub h, CpuOwner o, long now) {
        Map<String, Object> m = new LinkedHashMap<>(h.cpus.view(o, now));
        m.put("friends", h.farms.friendCount(o.id));
        m.put("likes", h.farms.likes(o));
        return m;
    }

    private Object adminFarms(TradeHub h, String method, String[] seg, Map<String, Object> in, long now) {
        ProducerFarms pf = h.farms;
        if (seg.length == 1) {
            if (method.equals("GET")) {
                List<Object> l = new ArrayList<>();
                for (CpuOwner o : pf.list()) l.add(farmView(h, o, now));
                Map<String, Object> opt = options();
                List<Object> skills = new ArrayList<>();
                for (Skill sk : data.skills.all()) skills.add(Json.map("id", sk.id, "name", sk.name));
                opt.put("skills", skills);
                return Json.map("items", l, "options", opt, "now", now);
            }
            if (method.equals("POST") || method.equals("PUT")) return saveFarm(h, in, now);
        }
        String id = seg[1];
        CpuOwner o = pf.get(id);
        if (seg.length == 2) {
            if (method.equals("GET")) {
                if (o == null) throw new WebAdmin.HttpError(404, "その牧場はありません");
                Map<String, Object> v = farmView(h, o, now);
                List<Object> hs = new ArrayList<>();
                for (Horse x : h.cpus.loadAll(o)) hs.add(horseRow(x, now));
                v.put("horses", hs);
                List<Object> fr = new ArrayList<>();
                for (Map.Entry<String, Double> e : pf.friendPoints(id).entrySet())
                    fr.add(Json.map("uuid", e.getKey(), "name", playerName(e.getKey()), "points", Math.round(e.getValue() * 10) / 10.0, "level", ProducerFarms.levelOf(e.getValue()), "levelLabel", ProducerFarms.levelLabel(ProducerFarms.levelOf(e.getValue()))));
                v.put("friendList", fr);
                return v;
            }
            if (method.equals("PUT") || method.equals("POST")) { in.put("id", id); return saveFarm(h, in, now); }
            if (method.equals("DELETE")) return res(pf.delete(id, now));
        }
        if (seg.length == 3 && method.equals("POST") && o != null) {
            switch (seg[2]) {
                case "slot": pf.slotFor(o, now, Long.MIN_VALUE + 1); return Json.map("ok", true, "message", "育成・整理を行いました");
                case "breed": return Json.map("ok", true, "message", "種付けを" + pf.breedNow(id, now) + "頭行いました");
                case "generate": { int n = pf.generateNow(id, now); return Json.map("ok", true, "message", n > 0 ? "牡馬・繁殖牝馬を" + n + "頭 生成しました" : "最低頭数は足りています"); }
                case "fund": { long amt = Json.l(in, "amount", 0); if (amt <= 0 || amt > 1_000_000_000L) throw new IllegalArgumentException("金額が不正です"); h.trade.eco.deposit(o.uuid(), amt); return Json.map("ok", true, "balance", h.trade.eco.balance(o.uuid())); }
                case "place": return res(pf.placeSite(id, Json.str(in, "dim", "minecraft:overworld"), Json.i(in, "x", 0), Json.i(in, "y", 64), Json.i(in, "z", 0), Json.i(in, "rot", 0), Json.b(in, "build", false)));
                case "build": return res(pf.requestBuild(id));
                case "unplace": return res(pf.unplaceSite(id));
                case "friend": {
                    String u = Json.str(in, "uuid", "");
                    if (u.isEmpty()) u = h.uuidByName(Json.str(in, "name", ""));
                    if (u.isEmpty()) throw new IllegalArgumentException("そのプレイヤーが見つかりません(ゲームに一度入った名前を指定してください)");
                    double delta = Json.d(in, "delta", 0);
                    if (Json.b(in, "set", false)) delta = Json.d(in, "points", 0) - pf.points(u, id);
                    if (Math.abs(delta) > 100000) throw new IllegalArgumentException("値が大きすぎます");
                    pf.addPoints(u, id, delta, now);
                    return Json.map("ok", true, "points", pf.points(u, id), "level", pf.level(u, id), "message", playerName(u) + "の友好度: " + Math.round(pf.points(u, id)));
                }
                default: break;
            }
        }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    private Object saveFarm(TradeHub h, Map<String, Object> in, long now) {
        CpuOwner o = CpuOwner.fromMap(in);
        if (o.farm == null) o.farm = new FarmProfile();
        boolean seed = Json.b(in, "seed", true);
        if (!o.id.isEmpty() && h.farms.get(o.id) == null) o.id = "";
        CpuOwner old = o.id.isEmpty() ? null : h.farms.get(o.id);
        if (old != null) {     // 建物の状態は編集で消さない(場所を変えるときは /place を使う)
            if (!(in.get("farm") instanceof Map) || !Json.obj(in, "farm").containsKey("placed")) { o.farm.placed = old.farm.placed; o.farm.built = old.farm.built; o.farm.buildRequested = old.farm.buildRequested; o.farm.dim = old.farm.dim; o.farm.x = old.farm.x; o.farm.y = old.farm.y; o.farm.z = old.farm.z; o.farm.rot = old.farm.rot; }
        }
        CpuOwner saved = h.cpus.save(o, seed, now);
        return Json.map("ok", true, "item", farmView(h, saved, now));
    }

    // ================================================================== 生産牧場(マイページ)

    private Object myFarms(TradeHub h, boolean post, String[] seg, Map<String, Object> in, String uuid, String name, long now) {
        ProducerFarms pf = h.farms;
        if (seg.length == 1 && !post) {
            List<Object> l = new ArrayList<>();
            boolean first = true;
            for (CpuOwner o : pf.list()) if (o.enabled) { l.add(pf.publicView(o, uuid, now, first)); first = false; }
            return Json.map("items", l, "balance", eco.balance(uuid), "level", Appraisal.levelOf(data, uuid), "negoLeft", pf.negoLeft(uuid, now),
                    "negoPerDay", TradeSettings.i("farm.negoPerDay"), "negoResetMs", pf.negoResetMs(now), "now", now);
        }
        CpuOwner o = pf.get(seg.length > 1 ? seg[1] : "");
        if (o == null || !o.enabled) throw new WebAdmin.HttpError(404, "その牧場はありません");
        if (seg.length == 2 && !post) {
            Map<String, Object> v = new LinkedHashMap<>(pf.publicView(o, uuid, now));
            v.put("horses", pf.horsesFor(o, uuid, now));
            v.put("balance", eco.balance(uuid)); v.put("playerLevel", Appraisal.levelOf(data, uuid)); v.put("now", now);
            return v;
        }
        if (seg.length == 3 && post && seg[2].equals("negotiate")) {
            Map<String, Object> r = pf.negotiate(uuid, name, o.id, Json.str(in, "horseId", ""), Json.l(in, "offer", 0), now);
            r.put("balance", eco.balance(uuid)); r.put("error", Boolean.TRUE.equals(r.get("ok")) ? null : r.get("message"));
            if (r.get("error") == null) r.remove("error");
            return r;
        }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    // ================================================================== 株

    private static int qn(String query, String key, int def, int min, int max) {
        if (query == null) return def;
        for (String p : query.split("&")) if (p.startsWith(key + "=")) {
            try { return Math.max(min, Math.min(max, Integer.parseInt(p.substring(key.length() + 1)))); } catch (NumberFormatException e) { return def; }
        }
        return def;
    }

    /** 株の管理: GET=銘柄の一覧(設定つき)、POST=作成・変更(idがあれば変更)、DELETE <id>=消す(持っている人には返金)、POST <id>/step=いま動かす、POST <id>/price=値段を決める。 */
    private Object adminStocks(TradeHub h, String method, String[] seg, Map<String, Object> in, long now) {
        Stocks st = h.stocks;
        if (seg.length == 1 && method.equals("GET")) {
            List<Object> l = new ArrayList<>();
            for (Stocks.Def d : st.list()) { Map<String, Object> m = d.toMap(); m.putAll(st.row(d, null, now)); m.put("kind", d.kind.name()); l.add(m); }
            List<Object> kinds = new ArrayList<>();
            for (Stocks.Kind k : Stocks.Kind.values()) kinds.add(Json.map("id", k.name(), "label", k.label));
            return Json.map("items", l, "kinds", kinds, "now", now, "enabled", Stocks.enabled());
        }
        if (seg.length == 1 && method.equals("POST")) {
            try { Stocks.Def d = st.save(in, now); return Json.map("ok", true, "id", d.id, "message", "銘柄「" + d.name + "」を保存しました"); }
            catch (IllegalArgumentException e) { return Json.map("ok", false, "error", e.getMessage(), "message", e.getMessage()); }
        }
        if (seg.length == 2 && method.equals("DELETE")) {
            int n = st.delete(seg[1]);
            if (n < 0) throw new WebAdmin.HttpError(404, "その銘柄はありません");
            return Json.map("ok", true, "refunded", n, "message", n > 0 ? "銘柄を消し、持っていた" + n + "人に返金しました" : "銘柄を消しました");
        }
        if (seg.length == 3 && method.equals("POST")) {
            if (st.get(seg[1]) == null) throw new WebAdmin.HttpError(404, "その銘柄はありません");
            if (seg[2].equals("step")) {
                int n = Math.max(1, Math.min(50, Json.i(in, "n", 1)));
                long p = 0; for (int i = 0; i < n; i++) p = st.step(seg[1], now + i);
                return Json.map("ok", true, "price", p, "message", n + "回動かしました(いまの値段 " + Money.fmt(p) + ")");
            }
            if (seg[2].equals("price")) {
                long p = st.setPrice(seg[1], Json.l(in, "price", 0), now);
                return Json.map("ok", true, "price", p, "message", "値段を " + Money.fmt(p) + " にしました(最低値・最大値の範囲内)");
            }
        }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    /**
     * 株(プレイヤー・視聴者・ログインなしで共通)。uuid は null ならログインなし。
     * GET stocks=一覧、GET stocks/me=持ち株、GET stocks/<id>?n=&merge=、POST stocks/<id>/buy|sell {qty}。
     */
    public Object stocks(String method, String[] seg, Map<String, Object> in, String query, String uuid, String name, long now) {
        TradeHub h = need();
        Stocks st = h.stocks;
        boolean post = method.equals("POST");
        if (seg.length == 1) return st.list(uuid, now);
        if (seg.length == 2 && seg[1].equals("me")) {
            if (uuid == null) throw new WebAdmin.HttpError(401, "ログインしてください");
            return st.portfolio(uuid, now);
        }
        if (seg.length >= 2 && seg[1].equals("company")) return company(st, method, seg, in, uuid, name, now);
        if (seg.length == 2 && !post) {
            Map<String, Object> d = st.detail(seg[1], uuid, qn(query, "n", 120, 10, 600), qn(query, "merge", 1, 1, 48), now);
            if (d == null) throw new WebAdmin.HttpError(404, "その銘柄はありません");
            return d;
        }
        if (seg.length == 3 && post && (seg[2].equals("buy") || seg[2].equals("sell"))) {
            if (uuid == null) throw new WebAdmin.HttpError(401, "ログインしてください");
            long qty = Json.l(in, "qty", 0);
            Stocks.Res r = seg[2].equals("buy") ? st.buy(uuid, name, seg[1], qty, now) : st.sell(uuid, name, seg[1], qty, now);
            Map<String, Object> out = Json.map("ok", r.ok, "message", r.message, "balance", 0L);
            out.put("balance", st.portfolio(uuid, now).get("balance"));
            out.put("qty", r.qty); out.put("price", r.price); out.put("fee", r.fee); out.put("total", r.total); out.put("pl", r.pl);
            if (!r.ok) out.put("error", r.message);
            return out;
        }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    /** 会社の上場(オーナーだけ)。GET stocks/company=いまの状態、POST stocks/company/list|update|delist。 */
    private Object company(Stocks st, String method, String[] seg, Map<String, Object> in, String uuid, String name, long now) {
        if (uuid == null) throw new WebAdmin.HttpError(401, "ログインしてください");
        if (Viewers.isViewer(uuid)) return Json.map("ok", false, "viewer", true, "error", "会社を上場できるのは、オーナー(マイページ)だけです");
        boolean post = method.equals("POST");
        try {
            if (seg.length == 2 && !post) return withOk(st.companyView(uuid, now));
            if (seg.length == 3 && post) {
                String msg;
                switch (seg[2]) {
                    case "list": { Stocks.Def d = st.listCompany(uuid, name, in, now); msg = d.name + "(" + d.code + ") を上場しました"; break; }
                    case "update": { Stocks.Def d = st.updateCompany(uuid, in, now); msg = d.name + "(" + d.code + ") を更新しました"; break; }
                    case "delist": { int n = st.delistCompany(uuid); if (n < 0) return Json.map("ok", false, "error", "上場していません"); msg = "上場をやめました(株主" + n + "人に買い取り代金を返しました)"; break; }
                    default: throw new WebAdmin.HttpError(404, "そのAPIはありません");
                }
                Map<String, Object> out = withOk(st.companyView(uuid, now));
                out.put("message", msg);
                return out;
            }
        } catch (IllegalArgumentException e) { return Json.map("ok", false, "error", e.getMessage()); }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    private static Map<String, Object> withOk(Map<String, Object> m) { Map<String, Object> o = new LinkedHashMap<>(m); o.put("ok", true); return o; }

    // ================================================================== マイページ

    public Object my(String method, String[] seg, Map<String, Object> in, String query, String uuid, String name, long now) {
        TradeHub h = need();
        boolean post = method.equals("POST");
        switch (seg[0]) {
            case "sales": return mySales(h, post, seg, in, uuid, name, now);
            case "farms": return myFarms(h, post, seg, in, uuid, name, now);
            case "market": return myMarket(h, post, seg, in, uuid, name, now);
            case "advice": return advice(h, query, uuid, now);
            case "exchange": return h.exchange.view(uuid, now);
            case "stocks": return stocks(method, seg, in, query, uuid, name, now);
            case "black": return myBlack(h, post, seg, in, uuid, now);
            default: throw new WebAdmin.HttpError(404, "そのAPIはありません");
        }
    }

    /** 闇市のマイページ側。GET black=持ち物・ランク・馬の一覧、POST black/use {item,horse}・black/sabotage {item,target}・black/rank。買い物は地下のお店だけでできる。 */
    private Object myBlack(TradeHub h, boolean post, String[] seg, Map<String, Object> in, String uuid, long now) {
        BlackMarket bm = h.black;
        if (!bm.everHad(uuid)) throw new WebAdmin.HttpError(404, "そのAPIはありません");   // 裏パスポートを手に入れていない人には、闇市は存在しない
        if (seg.length == 1) return blackView(bm, uuid, now);
        if (!post) throw new WebAdmin.HttpError(405, "未対応の操作です");
        Ranch.Res r;
        switch (seg[1]) {
            case "use": if (!SpecialItems.useViaUi()) { r = Ranch.Res.fail(SpecialItems.UI_OFF); break; } r = bm.use(uuid, Json.str(in, "horse", ""), Json.str(in, "item", ""), now, true); break;
            case "sabotage": r = Ranch.Res.fail(SpecialItems.SAB_DIRECT); break;   // 妨害は、相手の馬を直接(実物で右クリック)

            case "rank": r = bm.rankUp(uuid, now); break;
            default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", r.ok);
        if (r.ok) m.put("message", r.message); else m.put("error", r.message);
        m.put("balance", eco.balance(uuid));
        m.put("screen", blackView(bm, uuid, now));
        return m;
    }

    private Map<String, Object> blackView(BlackMarket bm, String uuid, long now) {
        Map<String, Object> m = new LinkedHashMap<>(bm.info(uuid, now));
        m.put("horses", bm.horsesOf(uuid, now));
        m.put("targets", bm.targets(uuid, now));
        m.put("useViaUi", SpecialItems.useViaUi());
        return m;
    }

    private static String q(String query, String key) {
        if (query == null) return "";
        for (String p : query.split("&")) {
            int i = p.indexOf('=');
            if (i > 0 && p.substring(0, i).equals(key)) return java.net.URLDecoder.decode(p.substring(i + 1), java.nio.charset.StandardCharsets.UTF_8);
        }
        return "";
    }

    private Object advice(TradeHub h, String query, String uuid, long now) {
        Horse x = data.horse(q(query, "horseId"));
        if (x == null || !uuid.equals(x.ownerUuid)) throw new IllegalArgumentException("あなたの馬ではありません");
        long price; try { price = Long.parseLong(q(query, "price")); } catch (NumberFormatException e) { throw new IllegalArgumentException("金額が不正です"); }
        String kind = q(query, "kind");
        if (kind.equals("stud")) return Valuation.studAdvice(data, x, price, now);
        return Valuation.priceAdvice(data, x, kind.equals("market") ? "market" : "sale", price, now);
    }

    private Object mySales(TradeHub h, boolean post, String[] seg, Map<String, Object> in, String uuid, String name, long now) {
        Sales s = h.sales;
        if (seg.length == 1 && !post) {
            List<Object> l = new ArrayList<>();
            List<Horse> mine = new ArrayList<>();
            for (Horse x : data.horsesOf(uuid)) if (!x.deceased) mine.add(x);
            for (Sales.Event e : s.activeEvents()) {
                Map<String, Object> m = new LinkedHashMap<>(s.eventSummary(e, now));
                if (e.state == Sales.State.LISTING) {
                    SaleVenue v = s.venue(e.venueId);
                    List<Object> hs = new ArrayList<>();
                    if (v != null) for (Horse x : mine) if (v.accepts(x, now) == null) {
                        long fair = Valuation.horseFair(data, x, now);
                        hs.add(Json.map("horseId", x.id, "name", x.name, "fair", fair, "age", Math.round(x.ageYears(now, Training.CFG.yearMs) * 10) / 10.0, "sex", x.sex.label));
                    }
                    m.put("myHorses", hs); m.put("minReserve", v == null ? 10 : v.minReserve);
                }
                int mineLots = 0; for (Sales.Lot lt : e.lots) if (lt.sellerUuid.equals(uuid)) mineLots++;
                m.put("myLots", mineLots);
                l.add(m);
            }
            return Json.map("items", l, "venues", venueList(s, now), "balance", eco.balance(uuid), "level", Appraisal.levelOf(data, uuid), "commission", TradeSettings.get("sales.commissionPct"), "now", now);
        }
        if (seg.length == 2 && !post) {
            Sales.Event e = s.get(seg[1]);
            if (e == null) throw new WebAdmin.HttpError(404, "そのセールはありません");
            Map<String, Object> m = s.eventView(e, uuid, false, now);
            m.put("balance", eco.balance(uuid)); m.put("now", now); m.put("level", Appraisal.levelOf(data, uuid));
            return m;
        }
        if (seg.length == 3 && post) {
            String id = seg[1];
            switch (seg[2]) {
                case "list": return resWith(s.list(id, uuid, name, Json.str(in, "horseId", ""), Json.l(in, "reserve", 0), now), Json.map());
                case "withdraw": return res(s.withdraw(id, uuid, Json.str(in, "horseId", ""), now));
                case "reprice": return res(s.reprice(id, uuid, Json.str(in, "horseId", ""), Json.l(in, "reserve", 0), now));
                case "bid": {
                    Res r = s.bid(id, uuid, name, Json.l(in, "amount", 0), now);
                    return resWith(r, Json.map("balance", eco.balance(uuid)));
                }
                default: break;
            }
        }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    private List<Object> venueList(Sales s, long now) {
        List<Object> l = new ArrayList<>();
        for (SaleVenue v : s.venues()) if (v.enabled) l.add(Json.map("id", v.id, "name", v.name, "description", v.description, "condition", v.conditionText(), "schedule", v.scheduleText(), "nextStartMs", v.nextStart(now)));
        return l;
    }

    private Object myMarket(TradeHub h, boolean post, String[] seg, Map<String, Object> in, String uuid, String name, long now) {
        Market m = h.market;
        if (seg.length == 1 && !post) {
            List<Object> open = new ArrayList<>(), mine = new ArrayList<>();
            for (Market.Listing x : m.visibleTo(uuid, false)) {
                Map<String, Object> v = m.view(x, uuid, false, now);
                (x.sellerUuid.equals(uuid) ? mine : open).add(v);
            }
            List<Object> sold = new ArrayList<>();
            int n = 0;
            for (Market.Listing x : m.all()) if (x.status == Market.Status.SOLD && (x.sellerUuid.equals(uuid) || x.buyerUuid.equals(uuid))) { if (n++ >= 20) break; sold.add(m.view(x, uuid, false, now)); }
            List<Object> myHorses = new ArrayList<>();
            for (Horse x : data.horsesOf(uuid)) {
                if (x.deceased || !x.saleRef.isEmpty() || CpuOwner.catOf(x, now, Training.CFG.yearMs) == null) continue;
                Cat c = CpuOwner.catOf(x, now, Training.CFG.yearMs);
                myHorses.add(Json.map("horseId", x.id, "name", x.name, "catLabel", c.label, "fair", Valuation.horseFair(data, x, c, now), "busy", x.location != Location.FARM || m.trade.raceBusy(x, now) != null,
                        "entered", !x.registeredRaceId.isEmpty()));
            }
            return Json.map("open", open, "mine", mine, "history", sold, "stats", m.stats(), "myHorses", myHorses, "balance", eco.balance(uuid),
                    "level", Appraisal.levelOf(data, uuid), "commissionPct", TradeSettings.get("market.commissionPct"), "now", now);
        }
        if (post && seg.length == 2 && seg[1].equals("list")) {
            List<String> ids = new ArrayList<>(), names = new ArrayList<>();
            for (Object o : Json.list(in, "buyers")) {
                String nm = o.toString().trim(); if (nm.isEmpty()) continue;
                String id = h.uuidByName(nm);
                if (id.isEmpty()) throw new IllegalArgumentException("「" + nm + "」というプレイヤーが見つかりません");
                ids.add(id); names.add(nm);
            }
            Res r = m.list(uuid, name, Json.str(in, "horseId", ""), Json.l(in, "price", 0), ids, names, Json.i(in, "hours", 0), now);
            return res(r);
        }
        if (post && seg.length == 3) {
            switch (seg[2]) {
                case "buy": return resWith(m.buy(seg[1], uuid, name, now), Json.map("balance", eco.balance(uuid)));
                case "cancel": return res(m.cancel(seg[1], uuid, false, now));
                case "reprice": return res(m.reprice(seg[1], uuid, Json.l(in, "price", 0), now));
                default: break;
            }
        }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }
}
