package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.BetType;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Supplier;

/**
 * 視聴者向けAPI(/v/api/*)。ログインはトークン(X-Session ヘッダ)。クッキーは使わない(別ホスト配信でも動く)。
 * 公開GETは短時間キャッシュして、見る人が増えても計算が増えないようにする。
 */
final class ViewerApi {
    private final WebAdmin admin;
    private final GameData data;
    private final Economy eco;
    private final Viewers viewers;
    private final RaceInfo info;
    private final Map<String, int[]> ipFails = new HashMap<>();

    ViewerApi(WebAdmin admin, GameData data, Economy eco, Viewers viewers, RaceInfo info) {
        this.admin = admin; this.data = data; this.eco = eco; this.viewers = viewers; this.info = info;
    }

    private Scheduler sch() { return admin.scheduler(); }

    private static String q(String query, String key) {
        if (query == null) return "";
        for (String p : query.split("&")) {
            int i = p.indexOf('=');
            if (i > 0 && p.substring(0, i).equals(key)) return URLDecoder.decode(p.substring(i + 1), StandardCharsets.UTF_8);
        }
        return "";
    }

    private static int qi(String query, String key, int def, int min, int max) {
        try { return Math.max(min, Math.min(max, Integer.parseInt(q(query, key)))); } catch (NumberFormatException e) { return def; }
    }

    private static final class Entry { final java.util.concurrent.locks.ReentrantLock lock = new java.util.concurrent.locks.ReentrantLock(); volatile long at; volatile WebAdmin.Pre pre; }
    private final java.util.concurrent.ConcurrentHashMap<String, Entry> cache2 = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 誰が見ても同じ応答の使い回し。期限内ならそのまま、期限が過ぎたら1人だけが作り直し、そのあいだほかの人には前のものを返す(待たせない)。
     * 返すのは書き出し済みのJSON(Pre)。
     */
    private Object cached(String key, long ttl, long now, Supplier<Object> s) {
        if (cache2.size() > 400) cache2.clear();
        Entry e = cache2.computeIfAbsent(key, k -> new Entry());
        WebAdmin.Pre p = e.pre;
        if (p != null && now - e.at < ttl) return p;
        if (p != null) {                         // 古いものはあるが、期限切れ: 作り直し中の人がいれば、前のものを返す
            if (!e.lock.tryLock()) return p;
        } else e.lock.lock();
        try {
            p = e.pre;
            if (p != null && now - e.at < ttl) return p;
            p = new WebAdmin.Pre(Json.write(s.get()));
            e.pre = p; e.at = now;
            return p;
        } finally { e.lock.unlock(); }
    }

    static String sessionToken(HttpExchange ex) {
        String t = ex.getRequestHeaders().getFirst("X-Session");
        if (t == null) {
            String a = ex.getRequestHeaders().getFirst("Authorization");
            if (a != null && a.startsWith("Bearer ")) t = a.substring(7).trim();
        }
        return t;
    }

    void handle(HttpExchange ex, String sub) throws IOException {
        String method = ex.getRequestMethod();
        long now = System.currentTimeMillis();
        Map<String, Object> in = new LinkedHashMap<>();
        if (method.equals("POST")) {
            if (!"keiba".equals(ex.getRequestHeaders().getFirst("X-Requested-With"))) throw new WebAdmin.HttpError(403, "不正なリクエストです");
            String body = WebAdmin.readBody(ex);
            if (!body.isBlank()) in = Json.parseObject(body);
        } else if (!method.equals("GET") && !method.equals("HEAD")) throw new WebAdmin.HttpError(405, "未対応の操作です");
        String[] seg = sub.split("/");
        String query = ex.getRequestURI().getRawQuery();
        String ip = admin.clientIp(ex);
        String token = sessionToken(ex);
        String uuid = token == null ? null : viewers.session(token, now);
        boolean post = method.equals("POST");

        if (post && (seg[0].equals("register") || seg[0].equals("login"))) {
            int[] f;
            synchronized (ipFails) { f = ipFails.computeIfAbsent(ip, k -> new int[]{0, 0}); }
            Viewers.Result r;
            synchronized (f) {
                int sec = (int) (now / 1000);
                if (sec - f[1] > 300) { f[0] = 0; f[1] = sec; }
                if (f[0] >= 30) { WebAdmin.sendJson(ex, 429, Json.map("ok", false, "error", "このアドレスからの試行が多すぎます。しばらくしてからやり直してください", "retryAfterMs", 300_000L)); return; }
                if (seg[0].equals("register")) { f[0] += 3; r = viewers.register(Json.str(in, "name", ""), Json.str(in, "password", ""), now); }
                else { r = viewers.login(Json.str(in, "name", ""), Json.str(in, "password", ""), now); if (r.error != null && !r.busy) f[0]++; }
            }
            if (r.busy) { WebAdmin.sendJson(ex, 503, Json.map("ok", false, "error", r.error, "retryAfterMs", r.retryAfterMs)); return; }
            if (r.error != null) admin.guard().loginFailed(ip, now); else if (seg[0].equals("login")) admin.guard().loginOk(ip);
            if (r.error != null) { WebAdmin.sendJson(ex, 401, Json.map("ok", false, "error", r.error, "retryAfterMs", r.retryAfterMs)); return; }
            viewers.accrue(r.uuid, now);
            data.badges.onLogin(r.uuid, now, eco.balance(r.uuid));
            WebAdmin.sendJson(ex, 200, Json.map("ok", true, "token", r.token, "name", r.name, "balance", eco.balance(r.uuid), "created", seg[0].equals("register")));
            return;
        }
        if (post && seg[0].equals("logout")) { if (token != null) viewers.logout(token); WebAdmin.sendJson(ex, 200, Json.map("ok", true)); return; }

        Object res = route(method, seg, in, query, uuid, now);
        if (res instanceof Svg sv) { ex.getResponseHeaders().add("Cache-Control", "no-cache"); WebAdmin.send(ex, 200, "image/svg+xml", sv.body); return; }
        WebAdmin.sendJson(ex, 200, res);
    }

    /** 画像(SVG)で返す応答 */
    record Svg(String body) {}

    private String need(String uuid) {
        if (uuid == null) throw new WebAdmin.HttpError(401, "ログインしてください");
        return uuid;
    }

    private Object route(String method, String[] seg, Map<String, Object> in, String query, String uuid, long now) {
        boolean post = method.equals("POST");
        switch (seg[0]) {
            case "info": return cached("info", 5000, now, () -> Json.map("now", now, "startG", TradeSettings.l("viewer.startG"), "incomeG", TradeSettings.l("viewer.incomeG"),
                    "incomeMin", TradeSettings.l("viewer.incomeMin"), "incomeCap", TradeSettings.l("viewer.incomeCap"), "maxBet", TradeSettings.l("viewer.maxBet"),
                    "cheerPerDay", TradeSettings.i("viewer.cheerPerDay"), "appraisalLevel", TradeSettings.i("viewer.appraisalLevel"), "viewers", viewers.count(), "unit", Betting.unit()));
            case "stocks": {   // 株(ログインなしで見られる。売買はログインが必要)
                if (seg.length == 1 || (seg.length == 2 && !seg[1].equals("me") && !post)) {
                    if (uuid == null) {
                        String key = "stocks:" + String.join("/", seg) + ":" + query;
                        return cached(key, 1500, now, () -> admin.tradeApi.stocks(method, seg, in, query, null, "", now));
                    }
                }
                Object sr = admin.tradeApi.stocks(method, seg, in, query, uuid, uuid == null ? "" : viewers.nameOf(uuid), now);
                if (post && uuid != null && seg.length == 3 && sr instanceof Map<?, ?> sm && Boolean.TRUE.equals(sm.get("ok"))) data.badges.onStock(uuid, seg[1], now);
                return sr;
            }
            case "tipsters": return TipstersApi.view(data, sch(), eco, method, seg, in, query, uuid, uuid == null ? "" : viewers.nameOf(uuid), now, "viewer");
            case "announce": return Json.map("items", admin.broadcasts().active(now).stream().limit(5).toList());   // 全体通知(ログイン不要)
            case "me": {
                need(uuid);
                List<Object> hold = new ArrayList<>();
                long clubEarn = 0;
                for (Club.Offer o : data.club.holdingsOf(uuid)) {
                    if (o.state == Club.State.OPEN || o.state == Club.State.ACTIVE || o.holders.containsKey(uuid)) hold.add(data.club.view(o, uuid, now));
                    clubEarn += o.earned.getOrDefault(uuid, 0L);
                }
                data.badges.onLogin(uuid, now, eco.balance(uuid));
                data.badges.onClubEarn(uuid, clubEarn, now);
                return Json.map("ok", true, "name", viewers.nameOf(uuid), "balance", eco.balance(uuid), "nextIncomeMs", viewers.nextIncomeMs(uuid, now), "incomeG", TradeSettings.l("viewer.incomeG"),
                        "cheersLeft", viewers.cheersLeft(uuid, now), "caster", viewers.isCaster(uuid), "pred", data.records.predStats(uuid, now), "holdings", hold, "ug", Underground.viewerPublic(Underground.viewerOffer(data, uuid, now)), "now", now);
            }
            case "ug": {   // 裏パスポート(視聴者が買える)。条件: 観戦したレース数と買った馬券の枚数(ug.viewerWatch / ug.viewerBets)
                need(uuid);
                if (seg.length < 2 || !post) return Json.map("ok", true, "ug", Underground.viewerPublic(Underground.viewerOffer(data, uuid, now)));
                if (seg[1].equals("decline")) { Underground.viewerDecline(data, uuid, now); return Json.map("ok", true, "ug", Underground.viewerPublic(Underground.viewerOffer(data, uuid, now))); }
                if (seg[1].equals("buy")) {
                    String err = Underground.viewerBuy(data, eco, uuid, now);
                    if (err != null) return Json.map("ok", false, "error", err);
                    return Json.map("ok", true, "message", "裏パスポートを手に入れました。レース一覧とニュースに、地下競馬が出るようになります", "balance", eco.balance(uuid), "ug", Underground.viewerPublic(Underground.viewerOffer(data, uuid, now)));
                }
                break;
            }
            case "password": {
                if (!post) break;
                need(uuid);
                String err = viewers.changePassword(uuid, Json.str(in, "old", ""), Json.str(in, "new", ""), now);
                if (err != null) return Json.map("ok", false, "error", err);
                viewers.accounts().logoutAll(uuid);
                return Json.map("ok", true, "message", "パスワードを変更しました。もう一度ログインしてください");
            }
            case "board": { boolean uo = info.ugOk(uuid); return cached(uo ? "boardU" : "board", 1000, now, () -> info.board(now, uo)); }
            case "slots": { boolean uo = info.ugOk(uuid); return cached(uo ? "slotsU" : "slots", 3000, now, () -> Json.map("items", info.slots(now, uo), "now", now)); }
            case "race": {
                if (seg.length < 2) break;
                return info.raceDetail(uuid, seg[1], now);
            }
            case "history": {   // 競馬ヒストリー(誰でも見られる)
                if (seg.length >= 2) return cached("hist:" + seg[1], 2000, now, () -> info.history(seg[1], now));
                return cached("histlist:" + query, 2000, now, () -> info.historyList(q(query, "q"), q(query, "sort"), now));
            }
            case "lookup": {   // ユーザー・CPU馬主・馬の検索(誰でも見られる)
                var hub = admin.tradeApi.hub();
                if (seg.length >= 3 && seg[1].equals("owner")) return Lookup.owner(data, hub, seg[2]);
                return Lookup.search(data, hub, q(query, "q"));
            }
            case "horse": {
                if (seg.length < 2) break;
                return info.horse(uuid, seg[1], now);
            }
            case "bet": {
                if (!post) break;
                need(uuid);
                BetType t;
                try { t = BetType.valueOf(Json.str(in, "type", "")); } catch (IllegalArgumentException e) { return Json.map("ok", false, "error", "券種が不正です"); }
                List<Object> pl = Json.list(in, "picks");
                if (pl.size() > 6) return Json.map("ok", false, "error", "選び方が不正です");
                int[] picks = new int[pl.size()];
                for (int i = 0; i < picks.length; i++) picks[i] = ((Number) pl.get(i)).intValue();
                String err = sch().buy(Json.str(in, "instance", ""), uuid, viewers.nameOf(uuid), t, picks, Json.l(in, "amount", 0), now);
                if (err != null) return Json.map("ok", false, "error", err);
                return Json.map("ok", true, "message", "馬券を買いました", "balance", eco.balance(uuid));
            }
            case "tickets": {
                need(uuid);
                return Json.map("items", data.records.recentTickets(uuid, 60), "pred", data.records.predStats(uuid, now), "balance", eco.balance(uuid));
            }
            case "notices": { need(uuid); return Json.map("items", Notices.list(data.store, uuid, Notices.max())); }
            case "results": { boolean uo = info.ugOk(uuid); return cached(uo ? "resultsU" : "results", 3000, now, () -> Json.map("items", data.records.raceLog(qi(query, "limit", 30, 1, 100), true, uo))); }
            case "result": {
                if (seg.length < 2) break;
                Map<String, Object> m = data.records.raceLogOf(seg[1]);
                if (m == null || (Json.b(m, "ug", false) && !info.ugOk(uuid))) throw new WebAdmin.HttpError(404, "そのレースの記録はありません");
                return m;
            }
            case "news": {
                int lim = qi(query, "limit", 30, 1, 100);
                boolean uo = info.ugOk(uuid);
                return cached((uo ? "newsU" : "news") + lim, 2000, now, () -> Json.map("items", data.news.list(lim, uo), "last", data.news.lastId()));
            }
            case "paper": {
                boolean uo = info.ugOk(uuid);
                String key = (uo ? "paperU" : "paper") + String.join("/", seg) + "?" + query;
                if (seg.length > 1) return PaperApi.paper(data, seg, query, uo);
                return cached(key, 2000, now, () -> PaperApi.paper(data, seg, query, uo));
            }
            case "ranks": return cached("ranks?" + query, 5000, now, () -> PaperApi.board(data, query, now));
            case "rivals": return cached("rivals?" + query, 3000, now, () -> PaperApi.rivals(data, query));
            case "ranking": {
                String kind = seg.length > 1 ? seg[1] : "pred";
                if (kind.equals("teams")) { String period = q(query, "period").equals("all") ? "all" : "month"; return cached("rt" + period, 5000, now, () -> Json.map("items", data.teams.ranking(period, now))); }
                String period = q(query, "period").equals("all") ? "all" : "month";
                String sort = q(query, "sort"); if (!sort.equals("rate") && !sort.equals("hits")) sort = "profit";
                boolean vo = q(query, "who").equals("viewers");
                final String fs = sort;
                return cached("rp" + period + fs + vo, 5000, now, () -> Json.map("items", data.records.predRanking(period, fs, vo, 50, now)));
            }
            case "teams": return cached("teams", 5000, now, () -> Json.map("items", data.teams.all()));
            case "clubs": {
                boolean open = !q(query, "state").equals("active");
                return cached("clubs" + open + (uuid == null ? "" : uuid), 1500, now, () -> {
                    List<Object> l = new ArrayList<>();
                    for (Club.Offer o : data.club.list(open ? Club.State.OPEN : Club.State.ACTIVE)) { if (l.size() >= 60) break; l.add(data.club.view(o, uuid, now)); }
                    return Json.map("items", l, "now", now);
                });
            }
            case "syndicates": return SyndicateApi.overview(data, eco, uuid, false, now);
            case "syndicate": {
                if (seg.length < 2) break;
                if (post) { need(uuid); cache2.clear(); return SyndicateApi.action(data, eco, seg[1], in, uuid, viewers.nameOf(uuid), false, now); }
                Syndicates.Syn o = data.syndicates.get(seg[1]);
                if (o == null) throw new WebAdmin.HttpError(404, "そのシンジケートはありません");
                Map<String, Object> m = data.syndicates.view(o, uuid, now);
                m.put("horse", info.horse(uuid, o.horseId, now));
                return m;
            }
            case "club": {
                if (seg.length < 2) break;
                if (post) {
                    need(uuid);
                    return clubAction(seg[1], in, uuid, now);
                }
                Club.Offer o = data.club.get(seg[1]);
                if (o == null) throw new WebAdmin.HttpError(404, "その募集はありません");
                Map<String, Object> m = data.club.view(o, uuid, now);
                m.put("horse", info.horse(uuid, o.horseId, now));
                return m;
            }
            case "cheer": {
                if (!post) break;
                need(uuid);
                String hid = Json.str(in, "horse", "");
                if (data.raw(hid) == null && data.records.horseResults(hid, 1).isEmpty()) return Json.map("ok", false, "error", "馬が見つかりません");
                String err = viewers.cheer(uuid, hid, now);
                if (err != null) return Json.map("ok", false, "error", err);
                data.badges.onCheer(uuid, hid, now);
                return Json.map("ok", true, "cheers", viewers.cheerCount(hid), "left", viewers.cheersLeft(uuid, now));
            }
            case "cast": {
                if (post) {
                    need(uuid);
                    String err = viewers.cast(uuid, Json.str(in, "instance", ""), Json.str(in, "text", ""), now);
                    if (err == null) data.badges.onCast(uuid, now);
                    return err == null ? Json.map("ok", true) : Json.map("ok", false, "error", err);
                }
                return Json.map("items", viewers.castFeed(q(query, "instance"), qi(query, "after", 0, 0, Integer.MAX_VALUE), 30));
            }
            case "replay": {
                if (seg.length < 2) break;
                if (info.ugHidden(sch().instance(seg[1]), uuid)) throw new WebAdmin.HttpError(404, "そのレースはありません");
                Map<String, Object> rp = info.replay(seg[1], now);
                if (uuid != null) data.badges.onWatch(uuid, seg[1], "RACING".equals(rp.get("state")), now);
                return rp;
            }
            case "badges": { need(uuid); return data.badges.mine(uuid, now); }
            case "quests": { need(uuid); return data.quests.mine(uuid, now); }
            case "ugevent": { need(uuid); return SyndicateApi.ugEvent(data, sch(), eco, method, seg, uuid, now); }
            case "world": return WorldApi.player(data, eco, uuid == null ? "" : viewers.nameOf(uuid), method, seg, uuid, now);
            case "profile": {
                if (post) {
                    need(uuid);
                    String err = data.badges.setProfile(uuid, viewers.nameOf(uuid), in.containsKey("bio") ? Json.str(in, "bio", "") : null, in.containsKey("pub") ? Json.b(in, "pub", false) : null,
                            in.containsKey("pin") ? Json.list(in, "pin") : null, now);
                    return err == null ? data.badges.mine(uuid, now) : Json.map("ok", false, "error", err);
                }
                if (seg.length < 2) break;
                boolean svg = seg[1].endsWith(".svg");
                String nm = svg ? seg[1].substring(0, seg[1].length() - 4) : seg[1];
                Map<String, Object> pr = data.badges.publicProfile(nm, now);
                if (pr == null) throw new WebAdmin.HttpError(404, "公開されているプロフィールがありません");
                if (!"owner".equals(pr.get("kind"))) pr.put("name", viewers.nameOf(Viewers.uuidFor(nm)) == null ? nm : viewers.nameOf(Viewers.uuidFor(nm)));
                return svg ? new Svg(data.badges.cardSvg(pr)) : pr;
            }
            case "share": { if (!post) break; need(uuid); data.badges.onShare(uuid, now); return Json.map("ok", true); }
            case "live": return info.live(seg.length > 1 ? seg[1] : q(query, "venue"), now, info.ugOk(uuid));
            case "hof": return cached("hof", 10000, now, () -> Json.map("items", data.records.ceremonies(50)));
            default: break;
        }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    private Object clubAction(String action, Map<String, Object> in, String uuid, long now) {
        String offer = Json.str(in, "offer", "");
        Club.Res r;
        switch (action) {
            case "buy": r = data.club.buy(eco, offer, uuid, viewers.nameOf(uuid), Json.i(in, "n", 1), now); if (r.ok) data.badges.onClubBuy(uuid, Json.i(in, "n", 1), now); break;
            case "name": r = data.club.suggestName(offer, uuid, Json.str(in, "name", "")); if (r.ok) data.badges.onVote(uuid, now); break;
            case "vote": r = data.club.voteName(offer, uuid, Json.str(in, "name", "")); if (r.ok) data.badges.onVote(uuid, now); break;
            default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
        }
        cache2.clear();
        Club.Offer o = data.club.get(offer);
        return Json.map("ok", r.ok, r.ok ? "message" : "error", r.message, "balance", eco.balance(uuid), "offer", o == null ? null : data.club.view(o, uuid, now));
    }
}
