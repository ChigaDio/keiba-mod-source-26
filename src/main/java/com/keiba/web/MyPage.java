package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * プレイヤー向けマイページのAPI(/my/api/*)。ID=Minecraftユーザー名+パスワードでログインし、自分の馬・牧場・馬券だけを扱う。
 * 管理用トークンとは別のセッション(Cookie keiba_my)。変更系は X-Requested-With ヘッダ必須(CSRF対策)+ SameSite=Strict。
 */
final class MyPage {
    private final WebAdmin admin;
    private final GameData data;
    private final Economy eco;
    private final Ranch ranch;
    private final WebPlayers players;
    private final Map<String, int[]> ipFails = new ConcurrentHashMap<>(); // ip -> [count, windowStart]

    MyPage(WebAdmin admin, GameData data, Economy eco, Ranch ranch, WebPlayers players) {
        this.admin = admin; this.data = data; this.eco = eco; this.ranch = ranch; this.players = players;
    }

    private Accounts accounts() { return admin.accounts; }
    private Scheduler sch() { return admin.scheduler(); }
    private AutoRaces auto() { return admin.autoRaces; }

    // ------------------------------------------------------------------ HTTP

    void handle(HttpExchange ex, String sub) throws IOException {
        String method = ex.getRequestMethod();
        String body = "";
        if (method.equals("POST")) {
            if (!"keiba".equals(ex.getRequestHeaders().getFirst("X-Requested-With"))) throw new WebAdmin.HttpError(403, "不正なリクエストです");
            body = WebAdmin.readBody(ex);
        }
        Map<String, Object> in = body.isBlank() ? new LinkedHashMap<>() : Json.parseObject(body);
        long now = System.currentTimeMillis();
        String[] seg = sub.split("/");

        if (seg[0].equals("login") && method.equals("POST")) {
            String ip = admin.clientIp(ex);
            int[] f = ipFails.computeIfAbsent(ip, k -> new int[]{0, 0});
            synchronized (f) {
                int nowSec = (int) (now / 1000);
                if (nowSec - f[1] > 300) { f[0] = 0; f[1] = nowSec; }
            }
            LoginAttempt la = tryLogin(f, now, Json.str(in, "name", "").trim(), Json.str(in, "password", ""), ip);
            if (la.busy) { WebAdmin.sendJson(ex, 503, Json.map("ok", false, "error", la.error, "retryAfterMs", la.retry)); return; }
            if (la.error != null) admin.guard().loginFailed(ip, now); else admin.guard().loginOk(ip);
            if (la.error != null) data.kpi.log("login_fail", "", "", null, 0, Json.str(in, "name", "").trim().replaceAll("[\\p{Cntrl}]", ""), "web", now);
            else { data.kpi.log("login", la.uuid, accounts().nameOf(la.uuid), null, 0, "", "web", now); try { data.badges.onLogin(la.uuid, now, eco.balance(la.uuid)); } catch (RuntimeException ignored) { /* バッジの失敗でログインを止めない */ } }
            if (la.error != null) { WebAdmin.sendJson(ex, 401, Json.map("ok", false, "error", la.error, "retryAfterMs", la.retry)); return; }
            ex.getResponseHeaders().add("Set-Cookie", "keiba_my=" + la.token + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + (accounts().sessionTtlMs / 1000));
            WebAdmin.sendJson(ex, 200, Json.map("ok", true, "name", accounts().nameOf(la.uuid), "token", la.token));
            return;
        }
        String token = ViewerApi.sessionToken(ex);
        if (token == null) token = cookie(ex, "keiba_my");
        String uuid = accounts().sessionUuid(token, now);
        if (seg[0].equals("logout") && method.equals("POST")) {
            if (uuid != null) data.kpi.log("logout", uuid, accounts().nameOf(uuid), null, 0, "", "web", now);
            accounts().logout(token);
            ex.getResponseHeaders().add("Set-Cookie", "keiba_my=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");
            WebAdmin.sendJson(ex, 200, Json.map("ok", true));
            return;
        }
        if (uuid == null) { WebAdmin.sendJson(ex, 401, Json.map("ok", false, "error", "ログインしてください", "login", true)); return; }
        if (method.equals("GET") && !seg[0].equals("me")) data.kpi.logThrottled("v:" + uuid + ":" + seg[0], 300_000L, "web_view", uuid, accounts().nameOf(uuid), seg[0], "web", now);
        Object res = route(method, seg, in, ex.getRequestURI().getRawQuery(), uuid, token, now);
        if (res instanceof Map<?, ?> rm && rm.containsKey("_cookie")) {
            ex.getResponseHeaders().add("Set-Cookie", "keiba_my=" + rm.get("_cookie") + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=" + (accounts().sessionTtlMs / 1000));
            @SuppressWarnings("unchecked") Map<String, Object> mm = (Map<String, Object>) rm;
            mm.remove("_cookie");
        }
        WebAdmin.sendJson(ex, 200, res);
    }

    private static final class LoginAttempt { String token, uuid, error; long retry; boolean busy; }

    private LoginAttempt tryLogin(int[] f, long now, String name, String pw, String ip) {
        LoginAttempt la = new LoginAttempt();
        synchronized (f) {
            if (f[0] >= 30) { la.error = "このアドレスからの試行が多すぎます。しばらくしてからやり直してください"; la.retry = 5 * 60_000L; return la; }
        }
        if (name.isEmpty() || pw.isEmpty() || name.length() > 32 || pw.length() > Accounts.MAX_PASSWORD) { la.error = "IDまたはパスワードが違います"; synchronized (f) { f[0]++; } return la; }
        Accounts.LoginResult r = accounts().login(name, pw, now);
        if (r.error != null) { la.error = r.error; la.retry = r.retryAfterMs; la.busy = r.busy; if (!r.busy) synchronized (f) { f[0]++; } return la; }
        la.token = r.token; la.uuid = r.uuid;
        return la;
    }

    private static String cookie(HttpExchange ex, String name) {
        String c = ex.getRequestHeaders().getFirst("Cookie");
        if (c == null) return null;
        for (String p : c.split(";")) { p = p.trim(); if (p.startsWith(name + "=")) return p.substring(name.length() + 1); }
        return null;
    }

    // ------------------------------------------------------------------ routing

    private Object route(String method, String[] seg, Map<String, Object> in, String query, String uuid, String token, long now) {
        String head = seg[0];
        boolean post = method.equals("POST");
        switch (head) {
            case "me": { try { data.badges.onBalance(uuid, eco.balance(uuid), now); } catch (RuntimeException ignored) { } return me(uuid, now); }
            case "badges": return data.badges.mine(uuid, now);
            case "quests": return data.quests.mine(uuid, now);
            case "letters": {
                if (seg.length == 1 || !post) return PostalApi.letters(data, uuid, accounts().nameOf(uuid), now);
                return PostalApi.letterAction(data, uuid, accounts().nameOf(uuid), seg[1], in, now);
            }
            case "invoices": {
                if (seg.length == 1 || !post) return PostalApi.invoices(data, eco, uuid, now);
                return PostalApi.invoiceAction(data, eco, uuid, accounts().nameOf(uuid), seg[1], in, now);
            }
            case "psearch": return PostalApi.search(data, uuid, queryParam(query, "kind"), queryParam(query, "q"), now);
            case "logs": { long after = 0; try { after = Long.parseLong(queryParam(query, "since")); } catch (RuntimeException ignored) { } return Json.map("items", data.log.sinceMaps(uuid, after, now), "last", data.log.lastId()); }
            case "ugevent": return SyndicateApi.ugEvent(data, admin.scheduler(), eco, method, seg, uuid, now);
            case "world": return WorldApi.player(data, eco, accounts().nameOf(uuid), method, seg, uuid, now);
            case "profile": {
                if (!post) return data.badges.mine(uuid, now);
                String err = data.badges.setProfile(uuid, accounts().nameOf(uuid), in.containsKey("bio") ? Json.str(in, "bio", "") : null, in.containsKey("pub") ? Json.b(in, "pub", false) : null,
                        in.containsKey("pin") ? Json.list(in, "pin") : null, now);
                return err == null ? data.badges.mine(uuid, now) : Json.map("ok", false, "error", err);
            }
            case "share": { if (!post) break; data.badges.onShare(uuid, now); return Json.map("ok", true); }
            case "jobs": return JobsApi.view(data, sch(), auto(), eco, ranch, (instId, ou, on, h, st, nw) -> {
                synchronized (ranch) { return instId.startsWith("auto-") ? (auto() == null ? "自動レースは動いていません" : auto().register(instId, ou, on, h, st, nw)) : sch().register(instId, ou, on, h, st, nw); }
            }, method, seg, in, uuid, now);
            case "bank": return BankApi.player(data, method, seg, in, uuid, now);
            case "gang": return GangApi.player(data, method, seg, in, uuid, now);
            case "tipsters": return TipstersApi.view(data, sch(), eco, method, seg, in, query, uuid, accounts().nameOf(uuid), now, "my");
            case "sales": case "market": case "advice": case "farms": case "exchange": case "stocks": case "black": {
                Object tr = admin.tradeApi.my(method, seg, in, query, uuid, accounts().nameOf(uuid), now);
                if (post && seg[0].equals("stocks") && seg.length == 3 && tr instanceof Map<?, ?> tm && Boolean.TRUE.equals(tm.get("ok"))) { try { data.badges.onStock(uuid, seg[1], now); } catch (RuntimeException ignored) { } }
                return tr;
            }
            case "horses": {
                if (seg.length == 1) return Json.map("items", horseList(uuid, now), "now", now);
                String id = seg[1];
                if (seg.length == 2) return horseDetail(uuid, id, now);
                if (!post) throw new WebAdmin.HttpError(405, "未対応の操作です");
                return act(uuid, id, seg[2], in, now);
            }
            case "livery": {   // 勝負服・メンコの編集
                String nm = accounts().nameOf(uuid);
                if (seg.length == 1) return ranch.liveryScreen(uuid, nm);
                if (!post) throw new WebAdmin.HttpError(405, "未対応の操作です");
                if (seg[1].equals("silks")) return result(ranch.setSilks(uuid, in.get("silks") instanceof Map ? Json.obj(in, "silks") : null), ranch.liveryScreen(uuid, nm));
                if (seg[1].equals("reset")) return result(ranch.resetSilks(uuid), ranch.liveryScreen(uuid, nm));
                if (seg[1].equals("menko") && seg.length == 3) return result(ranch.setMenko(uuid, seg[2], in.get("menko") instanceof Map ? Json.obj(in, "menko") : null), ranch.liveryScreen(uuid, nm));
                throw new WebAdmin.HttpError(404, "そんな操作はありません");
            }
            case "farm": {
                if (seg.length == 1) return farm(uuid);
                if (post && seg[1].equals("upgrade")) return result(ranch.upgradeFacility(uuid, accounts().nameOf(uuid), Json.str(in, "facility", "")), farm(uuid));
                break;
            }
            case "shop": {
                if (seg.length == 1) return shop(uuid);
                if (post && seg[1].equals("buy")) return result(ranch.buyFeed(uuid, Json.str(in, "feed", ""), Json.i(in, "count", 1)), shop(uuid));
                break;
            }
            case "breeding": {
                if (seg.length == 1) return breedingScreen(uuid, query, now);
                if (post && seg[1].equals("breed")) {
                    Ranch.Res r = ranch.breed(uuid, Json.str(in, "mare", ""), Json.str(in, "sire", ""), Json.b(in, "template", false), now);
                    return result(r, Json.map("balance", eco.balance(uuid), "screen", breedingScreen(uuid, "mare=" + Json.str(in, "mare", ""), now)));
                }
                break;
            }
            case "ranchsite": {
                if (seg.length == 1) return ranchSite(uuid, now);
                if (!post) break;
                RanchSites rs = ranch.sites;
                String name = Players.nameOf(data, uuid);
                Ranch.Res r;
                switch (seg[1]) {
                    case "build": r = rs.requestBuild(uuid, name, Json.str(in, "dim", RANCH_DIM), null, null, Json.i(in, "rot", 0), now); break;
                    case "upgrade": r = rs.requestUpgrade(uuid, now, Json.b(in, "expand", false)); break;
                    case "move": r = rs.requestMove(uuid, Json.str(in, "dim", RANCH_DIM), null, null, Json.i(in, "rot", 0), now); break;
                    default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
                }
                return result(r, Json.map("balance", eco.balance(uuid), "screen", ranchSite(uuid, now)));
            }
            case "schedule": return schedule(uuid, now);
            case "custom": {   // カスタムレース: 開催予定・予約・取り消し・出走馬の選抜(出走登録/取り消しは race/enter・race/cancel と同じ)
                if (!post || seg.length < 2) return CustomApi.screen(data, sch(), eco, uuid, now);
                synchronized (ranch) { return CustomApi.act(data, sch(), eco, seg[1], in, uuid, accounts().nameOf(uuid), now); }
            }
            case "race": {
                if (!post || seg.length < 2) break;
                if (seg[1].equals("enter")) return raceEnter(uuid, in, now);
                if (seg[1].equals("cancel")) return raceCancel(uuid, in, now);
                break;
            }
            case "betting": {
                if (seg.length == 1) return bettingList(uuid, now);
                return bettingDetail(uuid, seg[1], now);
            }
            case "bet": {
                if (!post) break;
                return bet(uuid, in, now);
            }
            case "horseinfo": {
                if (seg.length < 2) break;
                return admin.raceInfo.horse(uuid, seg[1], now);
            }
            case "watch": {   // レース中のリアルタイム観戦(順位・実況)。視聴者ページと同じデータ
                if (seg.length < 2) break;
                if (admin.raceInfo.ugHidden(sch().instance(seg[1]), uuid)) throw new WebAdmin.HttpError(404, "そのレースはありません");
                Map<String, Object> rp = admin.raceInfo.replay(seg[1], now);
                try { data.badges.onWatch(uuid, seg[1], "RACING".equals(rp.get("state")), now); } catch (RuntimeException ignored) { }
                return rp;
            }
            case "club": return club(method, seg, in, uuid, now);
            case "syndicate": {
                if (seg.length == 1) return SyndicateApi.overview(data, eco, uuid, true, now);
                if (!method.equals("POST")) throw new WebAdmin.HttpError(405, "未対応の操作です");
                return SyndicateApi.action(data, eco, seg[1], in, uuid, accounts().nameOf(uuid), true, now);
            }
            case "team": return team(method, seg, in, uuid, now);
            case "tickets": return players.ticketSummary(uuid, 100, true);
            case "betlog": return BetHistory.ofPlayer(data, uuid, 80);
            case "lookup": return lookup(seg, query);
            case "results": return results(uuid, queryParam(query, "scope"), now);
            case "notices": return Json.map("items", Notices.list(data.store, uuid, Notices.max()));
            case "password": {
                if (!post) break;
                String err = accounts().change(uuid, Json.str(in, "old", ""), Json.str(in, "new", ""), now);
                if (err != null) return Json.map("ok", false, "error", err);
                // 他の端末のセッションを切り、今の端末だけ続行
                accounts().logoutAll(uuid);
                String tok = accounts().newSession(uuid, now);
                return Json.map("ok", true, "message", "パスワードを変更しました", "_cookie", tok);
            }
            default: break;
        }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }

    private static String queryParam(String q, String key) {
        if (q == null) return "";
        for (String p : q.split("&")) {
            int i = p.indexOf('=');
            if (i > 0 && p.substring(0, i).equals(key)) return java.net.URLDecoder.decode(p.substring(i + 1), StandardCharsets.UTF_8);
        }
        return "";
    }

    /** Webから建てるときの既定のディメンション(MC側で実際のワールドを選ぶ)。 */
    static final String RANCH_DIM = "minecraft:overworld";

    /** 牧場の状態と、馬たちの「いま」の過ごし方・1日の予定。 */
    private Map<String, Object> ranchSite(String uuid, long now) {
        Map<String, Object> m = ranch.sites.view(uuid, now);
        RanchSite site = ranch.sites.get(uuid);
        int lv = site == null ? 1 : site.level;
        double hour = RanchSites.hourNow(now);
        int day = (int) (Ops.active() ? Ops.dayIndex(now) : now / 86_400_000L);
        List<Object> hs = new ArrayList<>();
        List<Horse> resident = new ArrayList<>();
        for (Horse h : data.horsesOf(uuid)) if (!h.deceased && h.location == Location.FARM) resident.add(h);
        resident.sort(Comparator.comparing(h -> h.id));
        int stalls = RanchBlueprint.STALLS[RanchBlueprint.clamp(lv)];
        int idx = 0;
        for (Horse h : resident) {
            boolean injured = h.injuredUntilMs > now, tired = h.fatigue >= 70;
            RanchSchedule.Activity a = RanchSchedule.activityAt(hour, h.id, lv, day, injured, tired);
            List<Object> tl = new ArrayList<>();
            for (RanchSchedule.Block b : RanchSchedule.timeline(h.id, lv, day, injured, tired)) tl.add(Json.map("from", b.from, "to", b.to, "label", b.activity.label, "act", b.activity.name()));
            boolean housed = idx < stalls;
            hs.add(Json.map("id", h.id, "name", h.name, "now", a.label, "act", a.name(), "housed", housed, "away", !h.registeredRaceId.isEmpty(), "timeline", tl));
            idx++;
        }
        m.put("horses", hs);
        return m;
    }

    private Map<String, Object> result(Ranch.Res r, Map<String, Object> extra) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", r.ok);
        if (r.ok) m.put("message", r.message); else m.put("error", r.message);
        m.putAll(extra);
        return m;
    }

    // ------------------------------------------------------------------ me / horses

    private Map<String, Object> me(String uuid, long now) {
        List<Horse> hs = data.horsesOf(uuid);
        int alive = 0, racing = 0, studs = 0;
        for (Horse h : hs) { if (!h.deceased) alive++; if (!h.retired && !h.deceased) racing++; if (h.retired && !h.deceased) studs++; }
        Map<String, Object> pm = data.store.getMap(Store.NS_PLAYERS, uuid);
        Map<String, Object> ugv = null;
        try { ugv = data.ugEvents.view(admin.scheduler(), uuid, now); } catch (RuntimeException ignored) { }
        Map<String, Object> out = Json.map("uuid", uuid, "name", accounts().nameOf(uuid), "balance", eco.balance(uuid), "horseCount", alive, "racing", racing, "retired", studs,
                "maxHorses", Ranch.maxHorses, "lastSeen", pm == null ? 0 : Json.l(pm, "lastSeen", 0), "now", now,
                "yearMs", Training.CFG.yearMs, "blackEver", blackEver(uuid), "unreadNotices", Notices.list(data.store, uuid, Notices.max()).size(),
                "announce", admin.broadcasts().active(now).stream().limit(5).toList());
        if (ugv != null && ugv.get("active") != null) out.put("ugev", ugv.get("active"));
        try { out.put("world", WorldApi.view(data, uuid, now)); } catch (RuntimeException ignored) { }
        try { out.put("lettersUnread", data.letters.unread(uuid)); out.put("invoicesPending", data.invoices.pendingFor(uuid, now)); out.put("logLast", data.log.lastId()); } catch (RuntimeException ignored) { }
        return out;
    }

    /** 裏パスポートを一度でも手に入れたか(マイページに「闇市」を出す)。 */
    private boolean blackEver(String uuid) {
        try { var hub = admin.tradeApi.hub(); return hub != null && hub.black.everHad(uuid); } catch (RuntimeException e) { return false; }
    }

    private static final String[] MOOD = {"絶不調", "不調", "普通", "好調", "絶好調"};

    private Map<String, Object> summary(Horse h, long now) {
        long yearMs = Training.CFG.yearMs;
        Training.tick(h, now, Math.max(h.lastTrainMs, h.lastFeedMs)); // 表示用の複製(保存しない)
        double age = h.ageYears(now, yearMs);
        String where = h.registeredRaceId.isEmpty() ? "" : registeredName(h.registeredRaceId);
        List<Object> st = new ArrayList<>(), pot = new ArrayList<>(), lim = new ArrayList<>(), nat = new ArrayList<>();
        Farm farm = Farm.load(data.store, h.ownerUuid);
        for (int i = 0; i < 5; i++) {
            st.add(h.stats.get(i)); pot.add(h.potential.get(i));
            double cap = Training.growthCap(age, h.growth) * Farm.capFor(farm.effectiveLevel(i));
            lim.add((int) Math.round(Training.natural(h, i, age) + Training.band(h, i, age) * Math.min(1.0, cap)));
            nat.add((int) Math.round(Training.natural(h, i, age)));
        }
        long injured = h.isInjured(now) ? h.injuredUntilMs - now : 0;
        String stage = h.deceased ? "故馬" : h.pregnantUntilMs > 0 ? "妊娠中" : h.retired ? (h.sex == Sex.COLT ? "種牡馬候補" : "繁殖") : age < 1 ? "幼駒" : age < 2 ? "1歳(育成)" : "競走馬";
        return Json.map("id", h.id, "name", h.name, "nickname", h.nickname, "sex", h.sex.name(), "sexLabel", h.sex.label, "age", Math.round(age * 10) / 10.0,
                "raceAge", h.raceAge(now, yearMs), "stage", stage, "retired", h.retired, "deceased", h.deceased, "lifespan", Math.round(h.lifespanYears() * 10) / 10.0,
                "stats", st, "potential", pot, "limit", lim, "natural", nat, "talentShare", Math.round(Training.talentShare() * 100), "fatigue", h.fatigue, "mood", h.mood, "moodLabel", MOOD[Math.max(0, Math.min(4, h.mood + 2))],
                "health", h.health, "fullness", h.fullness, "injuredMs", injured, "runs", h.runs, "wins", h.wins, "seconds", h.seconds, "thirds", h.thirds,
                "g1Wins", h.g1Wins, "earnings", h.earnings, "temper", h.temper.label, "growth", h.growth.label, "growthPhase", GrowthModel.phase(h.growth, age), "growthNote", GrowthModel.note(h.growth, age), "style", h.style.name(), "styleLabel", h.style.label,
                "coat", h.coat == null ? "" : h.coat.japaneseName(), "location", h.location.name(), "registered", where, "registeredRaceId", h.registeredRaceId,
                "pregnant", h.pregnantUntilMs > 0, "studAvailable", h.studAvailable, "studFee", h.studFee, "hallOfFame", h.hallOfFameMs > 0,
                "bloodNote", h.bloodNote, "titles", new ArrayList<Object>(h.titles), "buff", h.buffKind >= 0 && now < h.buffUntilMs ? buffLabel(h) : "",
                "sire", h.sireName, "dam", h.damName, "saleRef", h.saleRef);
    }

    private static String buffLabel(Horse h) { return (h.buffKind == 5 ? "全般" : Stats.NAMES[h.buffKind]) + "訓練 ×" + String.format("%.2f", h.buffMul); }

    private String registeredName(String instId) {
        RaceInstance i = instId.startsWith("auto-") && auto() != null ? auto().instance(instId) : sch().instance(instId);
        if (i == null) return "登録済み";
        RaceDef d = data.races.get(i.raceId);
        return d == null ? i.raceId : d.name;
    }

    private List<Object> horseList(String uuid, long now) {
        List<Horse> hs = data.horsesOf(uuid);
        hs.sort(Comparator.comparing((Horse h) -> h.deceased).thenComparing(h -> h.retired).thenComparing((Horse h) -> -h.earnings).thenComparing(h -> h.id));
        List<Object> out = new ArrayList<>();
        for (Horse h : hs) { Map<String, Object> m = summary(h, now); m.put("canDebut", Lifecycle.debutBlock(h, now, Training.CFG.yearMs) == null); out.add(m); }
        return out;
    }

    private Map<String, Object> horseDetail(String uuid, String id, long now) {
        Horse h = data.horse(id);
        if (h == null || !uuid.equals(h.ownerUuid)) throw new WebAdmin.HttpError(404, "馬が見つかりません");
        Map<String, Object> m = summary(h, now);
        // できる操作(できない理由つき。null = できる)
        Map<String, Object> can = new LinkedHashMap<>();
        boolean away = h.location != Location.FARM;
        for (Training.Kind k : Training.Kind.values()) {
            String why = h.deceased ? "亡くなっています" : away ? "レース会場にいます" : Training.canTrain(h, k, now);
            can.put(k.name(), why);
        }
        can.put("VET", h.deceased ? "亡くなっています" : away ? "レース会場にいます" : Training.canVet(h, now));
        can.put("VET_FEE", Training.vetFee(h, now));
        can.put("FEED", h.deceased ? "亡くなっています" : away ? "レース会場にいます" : h.fullness >= 90 ? "お腹いっぱいです" : Training.canFeed(h, Training.FEEDS.values().iterator().next(), now));
        long cd = Training.CFG.cooldownMs - (now - h.lastTrainMs);
        can.put("trainCooldownMs", Math.max(0, cd));
        can.put("restCooldownMs", Math.max(0, Training.CFG.restCooldownMs - (now - h.lastRestMs)));
        can.put("cooldownSettings", Json.map("trainMin", Training.CFG.cooldownMs / 60000, "feedMin", Training.CFG.feedCooldownMs / 60000, "restMin", Training.CFG.restCooldownMs / 60000));
        can.put("feedCooldownMs", Math.max(0, Training.CFG.feedCooldownMs - (now - h.lastFeedMs)));
        m.put("can", can);
        List<Object> sk = new ArrayList<>();
        for (String sid : h.skills) { Skill s = data.skills.get(sid); sk.add(Json.map("id", sid, "name", s == null ? sid : s.name, "rarity", s == null ? "NORMAL" : s.rarity.name(), "icon", s == null ? "sk_stat" : s.iconKind(), "desc", s == null ? "" : s.description)); }
        m.put("skills", sk);
        List<Object> learn = new ArrayList<>();
        for (String sid : data.skills.ids()) {
            Skill s = data.skills.get(sid);
            if (s == null || s.isUnique() || h.skills.contains(sid)) continue;
            boolean hint = h.hints.contains(sid);
            learn.add(Json.map("id", sid, "name", s.name, "desc", s.description, "rarity", s.rarity.name(), "icon", s.iconKind(), "cost", hint ? (int) Math.ceil(s.cost * 0.8) : s.cost, "hint", hint));
        }
        learn.sort((a, b) -> Integer.compare(Json.i((Map<String, Object>) a, "cost", 0), Json.i((Map<String, Object>) b, "cost", 0)));
        m.put("learnable", learn);
        m.put("rivals", data.rivals.ofHorse(h.id, 8));
        m.put("skillPoints", h.skillPoints);
        List<Object> fl = new ArrayList<>();
        for (Horse.Factor f : h.factors) fl.add(Json.map("label", f.label(), "stars", f.stars));
        m.put("factors", fl);
        Map<String, Object> apt = new LinkedHashMap<>();
        apt.put("turf", h.apt.turf.name()); apt.put("dirt", h.apt.dirt.name());
        apt.put("sprint", h.apt.sprint.name()); apt.put("mile", h.apt.mile.name()); apt.put("middle", h.apt.middle.name()); apt.put("long", h.apt.longD.name());
        apt.put("nige", h.apt.nige.name()); apt.put("senko", h.apt.senko.name()); apt.put("sashi", h.apt.sashi.name()); apt.put("oikomi", h.apt.oikomi.name());
        m.put("apt", apt);
        m.put("inbreedF", Genetics.inbreedingCoefficient(h.ped));
        m.put("frailty", h.frailty);
        m.put("offspringWins", h.offspringWins); m.put("offspringG1", h.offspringG1); m.put("studCount", h.studCount);
        m.put("skillPointsNote", "");
        m.put("canDebut", Lifecycle.debutBlock(h, now, Training.CFG.yearMs) == null);
        m.put("debutBlock", Lifecycle.debutBlock(h, now, Training.CFG.yearMs) == null ? "" : Lifecycle.debutBlock(h, now, Training.CFG.yearMs));
        List<Object> rec = new ArrayList<>();   // この馬に合う、登録受付中のレース(適性の高い順)
        for (RaceRecommend.Rec r : RaceRecommend.pick(data, sch(), auto() == null ? null : auto().openInstances(), h, h.ownerUuid, now, 4)) rec.add(RaceRecommend.toMap(r, now));
        m.put("recommend", rec);
        m.put("bestStyle", h.style == null ? "SENKO" : h.style.name());
        m.put("canRetire", !h.retired && !h.deceased && h.registeredRaceId.isEmpty());
        m.put("renameFee", Ranch.renameFee());
        m.put("renameFree", h.runs == 0 && !h.renamed || "無名の仔馬".equals(h.name) || "名無し".equals(h.name));
        return m;
    }

    private Map<String, Object> act(String uuid, String id, String action, Map<String, Object> in, long now) {
        Ranch.Res r;
        switch (action) {
            case "train": {
                Training.Kind k;
                try { k = Training.Kind.valueOf(Json.str(in, "kind", "")); } catch (IllegalArgumentException e) { throw new IllegalArgumentException("訓練の種類が不正です"); }
                r = ranch.train(uuid, id, k, now); break;
            }
            case "rest": r = ranch.train(uuid, id, Training.Kind.REST, now); break;
            case "feed": r = ranch.feed(uuid, id, Json.str(in, "feed", ""), now); break;
            case "vet": r = ranch.vet(uuid, id, now); break;
            case "rename": r = ranch.rename(uuid, id, Json.str(in, "name", "")); break;
            case "skill": r = ranch.learnSkill(uuid, id, Json.str(in, "skill", "")); break;
            case "retire": r = ranch.retire(uuid, id); break;
            case "debut": r = ranch.debut(uuid, id, now); break;
            case "stud": r = ranch.registerStud(uuid, id, Json.l(in, "fee", 0), Json.b(in, "available", true)); break;
            default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
        }
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("balance", eco.balance(uuid));
        if (data.horse(id) != null) extra.put("horse", horseDetail(uuid, id, now));
        return result(r, extra);
    }

    // ------------------------------------------------------------------ 牧場・ショップ

    private Map<String, Object> farm(String uuid) {
        Farm farm = Farm.load(data.store, uuid);
        long bal = eco.balance(uuid);
        List<Object> fs = new ArrayList<>();
        for (Farm.Facility f : Farm.Facility.values()) {
            int lv = farm.level(f);
            long cost = farm.upgradeCost(f);
            fs.add(Json.map("id", f.name(), "label", f.label, "note", f.note, "level", lv, "max", Farm.MAX_LEVEL, "cap", Farm.capFor(lv),
                    "nextCap", lv >= Farm.MAX_LEVEL ? Farm.capFor(lv) : Farm.capFor(lv + 1), "cost", cost, "affordable", cost >= 0 && bal >= cost));
        }
        return Json.map("facilities", fs, "balance", bal);
    }

    /** ショップでの並べ方。訓練効果の種類ごと(バフなしは「ごきげん」と「ふつう」)。 */
    static String feedGroup(Training.Feed f) {
        if (f.buffKind == 5) return "全般(ご馳走)";
        if (f.buffKind >= 0) return Stats.NAMES[f.buffKind] + "系";
        return f.mood > 0 ? "ごきげん" : "ふつう(回復・満腹)";
    }

    private Map<String, Object> shop(String uuid) {
        Map<String, Long> stock = ranch.stockOf(uuid);
        List<Object> items = new ArrayList<>();
        for (Map.Entry<String, Long> e : Ranch.FEED_PRICE.entrySet()) {
            Training.Feed f = Training.FEEDS.get(e.getKey());
            if (f == null) continue;
            boolean premium = Ranch.isPremiumFeed(f.id);
            if (premium && stock.getOrDefault(f.id, 0L) <= 0) continue;   // 非売品の強いエサは、持っているときだけ(与えるために)出る。ショップには並べない
            String effect = f.buffKind >= 0 ? (f.buffKind == 5 ? "全般" : Stats.NAMES[f.buffKind]) + "訓練 ×" + f.buffMul + "(" + f.buffMs / 60_000 + "分)" : "";
            items.add(Json.map("id", f.id, "label", f.label, "icon", f.iconKind(), "price", Ranch.feedPrice(e.getKey()), "stock", stock.getOrDefault(f.id, 0L), "fatigue", f.fatigue, "health", f.health,
                    "mood", f.mood, "fullness", f.fullness, "buff", effect, "group", feedGroup(f), "notForSale", premium));
        }
        return Json.map("items", items, "balance", eco.balance(uuid));
    }

    // ------------------------------------------------------------------ スケジュール・出走

    private Map<String, Object> raceCard(RaceInstance inst, RaceDef d, String venueName, boolean isAuto, List<Horse> mine, long now, long remaining) {
        List<Object> hs = new ArrayList<>();
        for (Horse h : mine) {
            if (h.deceased) continue;
            boolean entered = isAuto ? h.registeredRaceId.equals(inst.id) : inst.entryOf(h.id) != null;
            RaceInstance.Entry my = isAuto ? null : inst.entryOf(h.id);
            String ugBlk = Underground.isRace(d) && !entered ? Underground.entryBlock(data.store, h.ownerUuid) : null;
            String why = entered ? "登録済み"
                    : ugBlk != null ? ugBlk
                    : isAuto ? (!h.registeredRaceId.isEmpty() ? "他のレースに登録済み" : h.location != Location.FARM ? "牧場にいません" : Eligibility.check(h, d, now, Training.CFG.yearMs))
                    : h.registeredRaceId.startsWith("auto-") ? "自動開催のレースに登録済み"
                    : h.location != Location.FARM && sch().livePhase(h.id) == null ? "牧場にいません" : Eligibility.check(h, d, now, Training.CFG.yearMs);
            if (why == null && !isAuto) {
                if (!d.customId.isEmpty() && mineIn(inst, h.ownerUuid)) why = "カスタムレースには、1人1頭までしか出せません";
                else if (!d.customId.isEmpty() && !d.cpuOk && CpuOwner.isCpu(h.ownerUuid)) why = "このレースはCPUの馬は出走できません";
                else why = sch().timeConflict(h.id, inst, now);
            }
            List<Object> styles = new ArrayList<>();
            for (Style s : Style.values()) styles.add(Json.map("style", s.name(), "label", s.label, "apt", h.apt.style(s).name()));
            hs.add(Json.map("id", h.id, "name", h.name, "ok", why == null, "reason", why == null ? "" : why, "entered", entered, "enteredStyle", my == null ? "" : my.style.name(),
                    "surfaceApt", h.apt.surface(d.surface).name(), "distApt", h.apt.distance(DistanceType.of(d.distance)).name(),
                    "best", h.style == null ? "SENKO" : h.style.name(), "styles", styles));
        }
        return Json.map("instance", inst.id, "auto", isAuto, "raceId", d.id, "race", d.name, "jp", data.jackpot.infoOr(d), "grade", d.grade.name(), "gradeLabel", d.grade.label, "venue", venueName,
                "surface", d.surface.label, "distance", d.distance, "age", d.ageRule.label, "prize", d.prize, "fee", d.entryFee, "remainingMs", Math.max(0, remaining),
                "entries", inst.playerEntryCount(), "max", d.maxField, "desc", d.description, "glory", d.gloryTitle, "state", inst.state.name(), "horses", hs,
                "intervalMin", d.auto ? d.autoIntervalMin : 0, "debutOnly", d.debutOnly, "times", isAuto ? Json.map() : admin.raceInfo.times(inst, now),
                "slot", slotName(inst), "overflow", inst.entries.size() > d.maxField, "ug", Underground.isRace(d), "entrantList", RaceInfo.entrantsOf(data, inst, mineUuid(mine)));
    }

    private static String mineUuid(List<Horse> mine) {
        return mine.isEmpty() ? null : mine.get(0).ownerUuid;
    }

    private String slotName(RaceInstance inst) {
        EventSlot sl = sch().slotOf(inst);
        return sl == null ? "" : sl.name;
    }

    private Map<String, Object> schedule(String uuid, long now) {
        List<Horse> mine = data.horsesOf(uuid);
        List<Object> reg = new ArrayList<>(), autoL = new ArrayList<>(), live = new ArrayList<>(), next = new ArrayList<>();
        Scheduler sc = sch();
        boolean ugOk = admin.raceInfo.ugOk(uuid);
        for (Venue v : data.venues.values()) {
            if (!ugOk && Underground.isVenue(v)) continue;   // 裏パスポートが無い人には、地下競馬場もレースも見せない
            for (RaceInstance i : sc.activeOf(v.id)) {
                RaceDef d = data.races.get(i.raceId);
                if (d == null) continue;
                if (!ugOk && Underground.isRace(d)) continue;
                if (i.state == RaceInstance.State.REGISTRATION) reg.add(raceCard(i, d, v.name, false, mine, now, sc.remaining(i, now)));
                else live.add(Json.map("instance", i.id, "race", d.name, "jp", data.jackpot.infoOr(d), "prize", d.prize, "grade", d.grade.name(), "gradeLabel", d.grade.label, "venue", v.name, "state", i.state.label, "stateKey", i.state.name(),
                        "remainingMs", sc.remaining(i, now), "bet", sc.bettingOpen(i, now), "mine", mineIn(i, uuid),
                        "watch", i.state.ordinal() >= RaceInstance.State.GATE.ordinal() && i.state.ordinal() <= RaceInstance.State.RESULT.ordinal()));
            }
            if (v.enabled && !v.rotation.isEmpty()) {
                List<Object> names = new ArrayList<>();
                int c = sc.cursorOf(v.id);
                for (int k = 0; k < Math.min(4, v.rotation.size()); k++) {
                    RaceDef d = data.races.get(v.rotation.get((c + k) % v.rotation.size()));
                    if (d != null) names.add(Json.map("race", d.name, "grade", d.grade.name(), "jp", data.jackpot.infoOr(d)));
                }
                next.add(Json.map("venue", v.name, "type", v.type.name(), "next", names));
            }
        }
        if (auto() != null) for (RaceInstance i : auto().openInstances()) {
            RaceDef d = data.races.get(i.raceId);
            if (d != null) autoL.add(raceCard(i, d, "自動開催", true, mine, now, i.closeMs - now));
        }
        reg.sort((a, b) -> Long.compare(Json.l((Map<String, Object>) a, "remainingMs", 0), Json.l((Map<String, Object>) b, "remainingMs", 0)));
        return Json.map("registration", reg, "auto", autoL, "live", live, "rotation", next, "now", now);
    }

    private boolean mineIn(RaceInstance i, String uuid) {
        for (RaceInstance.Entry e : i.entries) if (!e.com && uuid.equals(e.ownerUuid)) return true;
        return false;
    }

    private Map<String, Object> raceEnter(String uuid, Map<String, Object> in, long now) {
        String instId = Json.str(in, "instance", ""), hid = Json.str(in, "horse", "");
        Horse h = data.horse(hid);
        if (h == null || !uuid.equals(h.ownerUuid)) return Json.map("ok", false, "error", "あなたの馬ではありません");
        Style style;
        try { style = Style.valueOf(Json.str(in, "style", h.style.name())); } catch (IllegalArgumentException e) { return Json.map("ok", false, "error", "脚質が不正です"); }
        String name = accounts().nameOf(uuid);
        String err;
        synchronized (ranch) { // 牧場操作と同じ鍵で、馬データの同時更新を避ける
            err = instId.startsWith("auto-") ? (auto() == null ? "自動レースは動いていません" : auto().register(instId, uuid, name, h, style, now))
                    : sch().register(instId, uuid, name, h, style, now);
        }
        if (err != null) return Json.map("ok", false, "error", err);
        return Json.map("ok", true, "message", h.name + "を登録しました(" + style.label + ")", "balance", eco.balance(uuid));
    }

    private Map<String, Object> raceCancel(String uuid, Map<String, Object> in, long now) {
        String instId = Json.str(in, "instance", ""), hid = Json.str(in, "horse", "");
        String err;
        synchronized (ranch) {
            err = instId.startsWith("auto-") ? (auto() == null ? "自動レースは動いていません" : auto().cancel(instId, uuid, hid, now)) : sch().cancel(instId, uuid, hid);
        }
        if (err != null) return Json.map("ok", false, "error", err);
        return Json.map("ok", true, "message", "登録を取り消しました", "balance", eco.balance(uuid));
    }

    // ------------------------------------------------------------------ 馬券・パドック

    private Map<String, Object> bettingList(String uuid, long now) {
        List<Object> out = new ArrayList<>();
        Scheduler sc = sch();
        boolean ugOk = admin.raceInfo.ugOk(uuid);
        for (RaceInstance i : sc.all()) {
            if (!sc.bettingOpen(i, now) || sc.prepared(i.id) == null) continue;
            if (!ugOk && Underground.isRace(sc.prepared(i.id).def)) continue;
            RaceFactory.Prepared p = sc.prepared(i.id);
            out.add(Json.map("instance", i.id, "race", p.def.name, "jp", data.jackpot.infoOr(p.def), "prize", p.def.prize, "grade", p.def.grade.name(), "gradeLabel", p.def.grade.label, "venue", p.venue.name,
                    "conditions", p.paper.conditions, "state", i.state.label, "stateKey", i.state.name(), "remainingMs", sc.remaining(i, now), "field", p.field.size(),
                    "headline", p.paper.headline));
        }
        out.sort((a, b) -> Long.compare(Json.l((Map<String, Object>) a, "remainingMs", 0), Json.l((Map<String, Object>) b, "remainingMs", 0)));
        return Json.map("items", out, "now", now);
    }

    private Map<String, Object> bettingDetail(String uuid, String instId, long now) {
        return admin.raceInfo.raceDetail(uuid, instId, now);
    }

    private Map<String, Object> bet(String uuid, Map<String, Object> in, long now) {
        BetType t;
        try { t = BetType.valueOf(Json.str(in, "type", "")); } catch (IllegalArgumentException e) { return Json.map("ok", false, "error", "券種が不正です"); }
        List<Object> pl = Json.list(in, "picks");
        int[] picks = new int[pl.size()];
        for (int i = 0; i < picks.length; i++) picks[i] = ((Number) pl.get(i)).intValue();
        long amount = Json.l(in, "amount", 0);
        String err = sch().buy(Json.str(in, "instance", ""), uuid, accounts().nameOf(uuid), t, picks, amount, now);
        if (err != null) return Json.map("ok", false, "error", err);
        return Json.map("ok", true, "message", "馬券を購入しました(" + t.label + " " + Money.fmt(amount) + ")", "balance", eco.balance(uuid));
    }

    // ------------------------------------------------------------------ 一口馬主

    private Object club(String method, String[] seg, Map<String, Object> in, String uuid, long now) {
        Club cl = data.club;
        String name = accounts().nameOf(uuid);
        if (seg.length == 1) {
            List<Object> offerable = new ArrayList<>();
            for (Horse h : data.horsesOf(uuid)) {
                String why = cl.eligible(h, uuid, now);
                offerable.add(Json.map("id", h.id, "name", h.name, "age", Math.round(h.ageYears(now, Training.CFG.yearMs) * 10) / 10.0, "ok", why == null, "why", why == null ? "" : why,
                        "fair", why == null ? Valuation.horseFair(data, h, now) : 0L));
            }
            List<Object> mine = new ArrayList<>(), hold = new ArrayList<>();
            for (Club.Offer o : cl.holdingsOf(uuid)) (o.ownerUuid.equals(uuid) ? mine : hold).add(cl.view(o, uuid, now));
            List<Object> open = new ArrayList<>();
            for (Club.Offer o : cl.list(Club.State.OPEN)) { if (open.size() >= 60) break; if (!o.ownerUuid.equals(uuid)) open.add(cl.view(o, uuid, now)); }
            return Json.map("offerable", offerable, "mine", mine, "holdings", hold, "open", open, "balance", eco.balance(uuid), "now", now,
                    "limits", Json.map("maxShares", TradeSettings.i("club.maxShares"), "minPrice", TradeSettings.l("club.minPrice"), "keepPct", TradeSettings.get("club.ownerKeepPct"),
                            "maxHours", TradeSettings.l("club.maxHours"), "ownerCutPct", TradeSettings.get("club.ownerCutPct"), "maxHoldPct", TradeSettings.get("club.maxHoldPct")));
        }
        if (!method.equals("POST")) throw new WebAdmin.HttpError(405, "未対応の操作です");
        Club.Res r;
        switch (seg[1]) {
            case "offer": r = cl.offer(uuid, name, Json.str(in, "horse", ""), Json.i(in, "total", 0), Json.l(in, "price", 0), Json.i(in, "keep", 0), Json.l(in, "hours", 24), Json.b(in, "namePoll", false), now); break;
            case "cancel": r = cl.cancel(eco, Json.str(in, "offer", ""), uuid, false, now); break;
            case "buy": r = cl.buy(eco, Json.str(in, "offer", ""), uuid, name, Json.i(in, "n", 1), now); break;
            case "name": r = cl.suggestName(Json.str(in, "offer", ""), uuid, Json.str(in, "name", "")); break;
            case "vote": r = cl.voteName(Json.str(in, "offer", ""), uuid, Json.str(in, "name", "")); break;
            default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
        }
        return Json.map("ok", r.ok, r.ok ? "message" : "error", r.message, "balance", eco.balance(uuid), "id", r.id);
    }

    // ------------------------------------------------------------------ 事務所(厩舎)

    private Object team(String method, String[] seg, Map<String, Object> in, String uuid, long now) {
        Teams t = data.teams;
        String name = accounts().nameOf(uuid);
        if (seg.length == 1) {
            String id = t.teamIdOf(uuid);
            return Json.map("mine", id == null ? null : t.view(id), "leader", t.isLeader(uuid), "teams", t.all(), "ranking", t.ranking("month", now), "rankingAll", t.ranking("all", now));
        }
        if (!method.equals("POST")) throw new WebAdmin.HttpError(405, "未対応の操作です");
        Teams.Res r;
        switch (seg[1]) {
            case "create": r = t.create(uuid, name, Json.str(in, "name", ""), Json.str(in, "color", ""), now); break;
            case "join": r = t.join(Json.str(in, "team", ""), uuid, name); break;
            case "leave": r = t.leave(uuid); break;
            case "kick": r = t.kick(uuid, Json.str(in, "uuid", ""), false); break;
            default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
        }
        return Json.map("ok", r.ok, r.ok ? "message" : "error", r.message, "id", r.id);
    }

    // ------------------------------------------------------------------ 結果

    /** GET lookup?q=名前 → 馬主(ユーザー・CPU)と馬の検索 / GET lookup/owner/&lt;key&gt; → 馬主のページ。 */
    private Object lookup(String[] seg, String query) {
        var hub = admin.tradeApi.hub();
        if (seg.length >= 3 && seg[1].equals("owner")) return Lookup.owner(data, hub, seg[2]);
        return Lookup.search(data, hub, queryParam(query, "q"));
    }

    private Map<String, Object> results(String uuid, String scope, long now) {
        List<Map<String, Object>> auto = auto() == null ? List.of() : auto().results(scope.equals("all") ? null : uuid, 30);
        return Json.map("auto", new ArrayList<Object>(auto), "notices", Notices.list(data.store, uuid, 30));
    }

    // ------------------------------------------------------------------ 種付け

    private Map<String, Object> studRow(Horse stud, Horse mare, boolean template, StallionDef sd, long fee, String owner, boolean mine, long now) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", template ? sd.id : stud.id); r.put("template", template); r.put("name", stud.name); r.put("fee", fee); r.put("owner", owner); r.put("mine", mine);
        r.put("lineage", stud.lineage); r.put("temper", stud.temper.label); r.put("growth", stud.growth.label); r.put("g1Wins", stud.g1Wins);
        r.put("coat", stud.coat == null ? "" : stud.coat.japaneseName());
        r.put("potential", stud.potential.toMap()); r.put("wins", stud.wins); r.put("offspringWins", stud.offspringWins); r.put("offspringG1", stud.offspringG1);
        r.put("rating", Math.round(Genetics.studRating(stud)));
        r.put("skills", skillNames(stud.skills));
        r.put("note", template ? sd.description : "");
        if (mare != null) {
            Genetics.PairReport pr = Genetics.pairReport(stud, mare);
            r.put("inbreed", Math.round(pr.inbreedF * 1000) / 10.0);
            double rvs = Breeding.rivalStrength(stud, mare);
            r.put("rivalBlood", Math.round(rvs * 100) / 100.0);
            r.put("conception", Math.round(Math.min(0.95, Genetics.conceptionRate(stud, mare, pr.inbreedF, pr.conceptionBonus) + (rvs > 0 ? RivalBonus.conceptionBonus(rvs) : 0)) * 100));
            r.put("pairSummary", pr.summary());
            r.put("nick", pr.nick); r.put("miracle", pr.miracle); r.put("outbreed", pr.outbreed);
            r.put("potentialMul", Math.round(pr.potentialMul * 1000) / 1000.0);
            boolean restore = mine && !template && !stud.studAvailable;
            if (restore) stud.studAvailable = true;
            String why = Breeding.validate(mare, stud, now, template);
            if (restore) stud.studAvailable = false;
            r.put("blocked", why == null ? "" : why);
        }
        return r;
    }

    private List<Object> skillNames(List<String> ids) {
        List<Object> l = new ArrayList<>();
        for (String id : ids) { Skill k = data.skills.get(id); l.add(k == null ? id : k.name); }
        return l;
    }

    private Map<String, Object> breedingScreen(String uuid, String query, long now) {
        String want = queryParam(query, "mare");
        List<Object> mares = new ArrayList<>();
        Horse sel = null;
        for (Horse h : data.horsesOf(uuid)) {
            if (h.deceased || h.sex != Sex.FILLY || !h.retired) continue;
            if (sel == null || h.id.equals(want)) sel = h;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", h.id); m.put("name", h.name); m.put("age", Math.round(h.ageYears(now, Training.CFG.yearMs) * 10) / 10.0);
            m.put("pregnant", h.pregnantUntilMs > 0); m.put("dueMs", h.pregnantUntilMs > 0 ? Math.max(0, h.pregnantUntilMs - now) : 0);
            m.put("restMs", h.lastBreedMs > 0 ? Math.max(0, Breeding.CFG.mareRestMs - (now - h.lastBreedMs)) : 0);
            m.put("foals", h.studCount); m.put("sire", h.pregnantSireName);
            mares.add(m);
        }
        List<Object> sires = new ArrayList<>();
        for (StallionDef sd : data.stallions.values()) sires.add(studRow(sd.toHorse(), sel, true, sd, sd.fee, "種牡馬ブック", false, now));
        for (Horse h : data.allHorses()) {
            if (h.deceased || h.sex != Sex.COLT || !h.retired) continue;
            boolean own = uuid.equals(h.ownerUuid);
            if (!own && !h.studAvailable) continue;
            if (h.ageYears(now, Training.CFG.yearMs) >= Lifecycle.MAX_BREED_AGE + 1) continue;
            Map<String, Object> row = studRow(h, sel, false, null, own ? 0 : FarmRules.studFee(uuid, h), own ? "あなた" : h.ownerName, own, now);
            if (!own) {
                String note = FarmRules.studNote(uuid, h, now);
                row.put("baseFee", h.studFee);
                if (!note.isEmpty()) { row.put("locked", true); row.put("lockNote", note); if (Json.str(row, "blocked", "").isEmpty() && sel != null) row.put("blocked", note); }
            }
            sires.add(row);
        }
        // 自分の種牡馬候補(公開設定用)
        List<Object> mine = new ArrayList<>();
        for (Horse h : data.horsesOf(uuid)) {
            if (h.deceased || h.sex != Sex.COLT || !h.retired) continue;
            mine.add(Json.map("id", h.id, "name", h.name, "available", h.studAvailable, "fee", h.studFee, "suggested", Genetics.suggestedStudFee(h), "count", h.studCount,
                    "offspringWins", h.offspringWins, "rating", Math.round(Genetics.studRating(h)),
                    "fair", Valuation.studFair(data, h, now), "advice", Valuation.studAdvice(data, h, h.studFee, now)));
        }
        return Json.map("mares", mares, "selected", sel == null ? "" : sel.id, "sires", sires, "mine", mine, "balance", eco.balance(uuid),
                "pregnancyHours", Breeding.CFG.pregnancyMs / 3600_000.0, "now", now);
    }
}
