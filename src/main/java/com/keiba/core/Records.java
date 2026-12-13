package com.keiba.core;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;

/**
 * 記録まわり: ①馬ごとの過去のレース結果(着順・タイム・上がり・人気) ②直近レースの結果ログ ③予想(馬券)成績とランキング
 * ④事務所(チーム)ごとの成績 ⑤引退式。レースの精算(Scheduler/AutoRaces)と馬の保存から呼ばれる。
 * 馬の能力値は一切ここに出てこない。
 */
public final class Records {
    public static final String NS_HORSE = "horserec", NS_PRED = "pred", NS_LOG = "racelog", NS_CEREMONY = "ceremony";
    public static final int KEEP_PER_HORSE = 100;
    static final int KEEP_LOG = 120, KEEP_RECENT_TICKETS = 60, KEEP_CEREMONY = 100;

    private final GameData data;
    private final List<Map<String, Object>> logCache = new ArrayList<>();
    private boolean logLoaded;

    Records(GameData data) { this.data = data; }

    static String monthKey(long ms) {
        int off = TradeSettings.i("cpu.zoneOffsetMin");
        java.time.LocalDate d = Instant.ofEpochMilli(ms).atOffset(ZoneOffset.ofTotalSeconds(off * 60)).toLocalDate();
        return d.getYear() + "-" + (d.getMonthValue() < 10 ? "0" : "") + d.getMonthValue();
    }

    // ------------------------------------------------------------------ 精算時

    /**
     * レース確定時に呼ぶ。horses=その馬(プレイヤー馬・CPU馬主の馬。COM馬は含まれないこともある)。
     * tickets は馬券(自動処理レースでは null)。
     */
    public synchronized void onSettled(RaceFactory.Prepared p, Map<String, Horse> horses, Settlement.Report rep, List<Betting.Ticket> tickets, long now, boolean auto) {
        Underground.ctx(Underground.isRace(p.def));   // 地下のレースなら、この間に書くニュース・記事に「地下」の印がつく
        try { settled(p, horses, rep, tickets, now, auto); }
        finally { Underground.ctx(false); }
    }

    private void settled(RaceFactory.Prepared p, Map<String, Horse> horses, Settlement.Report rep, List<Betting.Ticket> tickets, long now, boolean auto) {
        RaceDef def = p.def;
        RaceInstance inst = p.inst;
        int n = p.field.size();
        double[] odds = p.pool == null ? new double[n] : p.pool.winOdds();
        Map<Integer, Newspaper.Entry> paper = new HashMap<>();
        if (p.paper != null) for (Newspaper.Entry e : p.paper.entries) paper.put(e.number, e);
        List<Object> order = new ArrayList<>();
        Map<String, Long> prizeOf = new HashMap<>();
        for (Settlement.Payment pay : rep.payments) if (!pay.horseId.isEmpty()) prizeOf.merge(pay.horseId, pay.amount, Long::sum);
        String venueName = p.venue == null ? "" : p.venue.name;
        String winnerName = "", winnerOwner = ""; double winnerOdds = 0; int winnerPop = 0;
        Horse winnerHorse = null; double secondMargin = 9; String favName = ""; int favRank = 0;
        for (int k = 0; k < n; k++) {
            Entrant e = p.field.get(p.result.order[k]);
            Newspaper.Entry pe = paper.get(e.number);
            double time = k < inst.finishTimes.length ? inst.finishTimes[k] : 0;
            double last3 = p.result.last3f != null && p.result.last3f.length > p.result.order[k] ? p.result.last3f[p.result.order[k]] : Double.NaN;
            double margin = p.result.margin != null && p.result.margin.length > p.result.order[k] ? p.result.margin[p.result.order[k]] : 0;
            double o = e.number - 1 < odds.length ? odds[e.number - 1] : 0;
            Horse h = horses.get(e.id);
            long prize = prizeOf.getOrDefault(e.id, 0L);
            order.add(Json.map("rank", k + 1, "number", e.number, "gate", e.gate, "horseId", e.id, "name", e.name, "owner", e.ownerName, "jockey", e.jockeyName,
                    "style", e.style.label, "time", round2(time), "margin", round2(margin), "last3f", Double.isNaN(last3) ? 0 : round2(last3),
                    "odds", o, "pop", pe == null ? 0 : pe.popularity, "nick", e.nick, "player", e.player, "silks", e.silks, "silkCode", e.silkCode(), "menko", e.menkoCode(), "cloth", Livery.SaddleCloth.color(e.gate)));
            // 馬ごとの過去成績(能力は入れない)
            Map<String, Object> rec = Json.map("instance", inst.id, "raceId", def.id, "race", def.name, "jackpot", def.jackpot, "grade", def.grade.name(), "gradeLabel", def.grade.label,
                    "ms", now, "venue", venueName, "surface", def.surface.label, "distance", def.distance, "ground", inst.ground.name(), "weather", inst.weather.name(),
                    "name", e.name, "rank", k + 1, "field", n, "number", e.number, "time", round2(time), "margin", round2(margin), "last3f", Double.isNaN(last3) ? 0 : round2(last3),
                    "pop", pe == null ? 0 : pe.popularity, "odds", o, "jockey", e.jockeyName, "style", e.style.label, "prize", prize, "auto", auto);
            addHorseRecord(e.id, rec);
            if (k == 0) { winnerName = e.name; winnerOwner = e.ownerName; winnerOdds = o; winnerPop = pe == null ? 0 : pe.popularity; }
            if (k == 0) winnerHorse = h;
            if (k == 1) secondMargin = margin;
            if (pe != null && pe.popularity == 1) { favName = e.name; favRank = k + 1; }
            if (h != null) creditTeam(h.ownerUuid, k == 0, def.officialGrade() == Enums.Grade.G1 && k == 0, prizeOf.getOrDefault(h.id, 0L), now);
        }
        Map<String, Object> log = Json.map("instance", inst.id, "raceId", def.id, "name", def.name, "jackpot", def.jackpot, "grade", def.grade.name(), "gradeLabel", def.grade.label,
                "venue", venueName, "ms", now, "surface", def.surface.label, "distance", def.distance, "weather", inst.weather.name(), "ground", inst.ground.name(),
                "field", n, "order", order, "headline", p.paper == null ? "" : p.paper.headline, "pace", p.result.paceLabel(), "auto", auto, "slot", inst.slotId);
        if (Underground.isRace(def)) log.put("ug", true);
        addLog(log);
        // ニュース
        boolean big = def.officialGrade().rank <= Enums.Grade.G3.rank;
        boolean g1 = def.officialGrade() == Enums.Grade.G1;
        boolean upset = winnerOdds >= TradeSettings.get("news.upsetOdds") && !auto;
        String link = "race:" + inst.id;
        if (big || upset || !inst.slotId.isEmpty()) {
            data.news.add(upset ? "upset" : g1 ? "g1" : big ? "grade" : "race", "【" + def.name + "】" + winnerName + (winnerOwner.isEmpty() ? "" : "(" + winnerOwner + ")") + "が優勝"
                    + (upset ? "!単勝" + winnerOdds + "倍の波乱(" + winnerPop + "番人気)" : (winnerPop == 1 ? "(1番人気)" : "")), link, now);
        }
        announceExtras(def, winnerHorse, winnerName, secondMargin, big, favName, favRank, n, auto, link, now);
        for (Map.Entry<String, List<Titles.Award>> ae : rep.awardsByHorse.entrySet()) {
            Horse ah = horses.get(ae.getKey());
            if (ah == null) continue;
            for (Titles.Award a : ae.getValue()) data.news.add("title", ah.name + (ah.ownerName.isEmpty() ? "" : "(" + ah.ownerName + ")") + "が" + a.text, "horse:" + ah.id, now);
        }
        // ライバル(同じレースで実力も着順も近い2頭)とスポーツ紙の記事。失敗してもレースの精算は止めない
        try { rivalsAndPapers(p, horses, winnerHorse, venueName, auto, link, now); }
        catch (RuntimeException ex) { System.err.println("[keiba] ライバル・記事の作成に失敗: " + ex); }
        // 予想成績
        if (tickets != null) {
            long bigPay = TradeSettings.l("news.bigPayout");
            for (Betting.Ticket t : tickets) {
                if (!t.settled) continue;
                recordTicketResult(t, now);
                if (t.payout >= bigPay && bigPay > 0) data.news.add("payout", (t.playerName.isEmpty() ? "ある人" : t.playerName) + "さんが「" + def.name + "」で" + t.label() + "を的中! 払戻 " + Money.fmt(t.payout), link, now);
            }
        }
    }

    /** ライバルの判定→ニュース→記事。 */
    private void rivalsAndPapers(RaceFactory.Prepared p, Map<String, Horse> horses, Horse winnerHorse, String venueName, boolean auto, String link, long now) {
        try { data.boards.onRace(p, horses, now); } catch (RuntimeException ex) { System.err.println("[keiba] ランキングの集計に失敗: " + ex); }
        List<Rivals.Event> evs = data.rivals.onRace(p, horses, now);
        Articles.Article res = data.articles.result(p, horses, auto, winnerHorse == null ? 0 : winStreak(winnerHorse.id), evs, now);
        if (res != null) data.articles.add(res);
        boolean newsOn = TradeSettings.i("rival.news") > 0;
        for (Rivals.Event ev : evs) {
            Map<String, Object> m = ev.rival;
            int meets = Json.i(m, "meets", 0);
            String a = Json.str(m, "an", "") + owner(Json.str(m, "ao", "")), b = Json.str(m, "bn", "") + owner(Json.str(m, "bo", ""));
            boolean levelUp = !ev.isNew() && (meets == TradeSettings.i("rival.level2Meets") || meets == TradeSettings.i("rival.level3Meets"));
            if (ev.isNew()) data.boards.bump("rivals", 1);
            if (ev.isNew() && newsOn) data.news.add("rival", "【ライバル成立】" + a + "と" + b + "が「" + Json.str(m, "title", "") + "」の関係に(" + meets + "度の接戦)", "horse:" + Json.str(m, "a", ""), now);
            else if (levelUp && newsOn) data.news.add("rival", "【ライバル】" + a + "と" + b + "、通算" + meets + "度目の対決(" + Json.str(m, "title", "") + ")", "horse:" + Json.str(m, "a", ""), now);
            if (ev.isNew() || levelUp || (!ev.isNew() && p.def.officialGrade().rank <= Enums.Grade.G3.rank && !auto)) {
                Articles.Article ra = data.articles.rival(ev, p.def.name, venueName, p.inst.id, now);
                if (ra != null) data.articles.add(ra);
            }
        }
    }

    private static String owner(String o) { return o == null || o.isEmpty() ? "" : "(" + o + ")"; }

    /** 連勝・初勝利・デビュー勝ち・圧勝・接戦・1番人気の敗退のニュース。 */
    void announceExtras(RaceDef def, Horse wh, String winnerName, double secondMargin, boolean big, String favName, int favRank, int n, boolean auto, String link, long now) {
        if (wh != null) {
            String who = winnerName + (wh.ownerName == null || wh.ownerName.isEmpty() ? "" : "(" + wh.ownerName + ")");
            int streak = winStreak(wh.id);
            if (wh.runs == 1) data.news.add("debut", who + "がデビュー戦を勝利で飾りました(" + def.name + ")", "horse:" + wh.id, now);
            else if (wh.wins == 1) data.news.add("first", who + "が初勝利を挙げました(" + def.name + ")", "horse:" + wh.id, now);
            int min = TradeSettings.i("news.streakMin");
            if (min > 0 && streak >= min && wh.runs > 1) data.news.add("streak", who + "が" + streak + "連勝!(" + def.name + ")", "horse:" + wh.id, now);
            if (big && secondMargin >= 1.2) data.news.add("dominant", "【" + def.name + "】" + who + "が圧勝。後続に大きな差をつけました", link, now);
            else if (big && secondMargin < 0.03 && n > 1) data.news.add("photo", "【" + def.name + "】" + winnerName + "がハナ差の大接戦を制しました", link, now);
        }
        if (!auto && n >= 8 && favRank >= 5 && !favName.isEmpty()) data.news.add("flop", "【" + def.name + "】1番人気の" + favName + "は" + favRank + "着に敗れました", link, now);
    }

    @SuppressWarnings("unchecked")
    /** 直近の連勝数(その馬の結果の新しい順に、1着が続いている数)。 */
    int winStreak(String horseId) {
        int c = 0;
        for (Object o : horseResults(horseId, 30)) { if (Json.i((Map<String, Object>) o, "rank", 0) == 1) c++; else break; }
        return c;
    }

    /** 名牝(G1馬・3勝以上)の出産のニュース。生まれた仔馬の名前はまだ無いので、母と性別だけ載せる。 */
    public void announceBirth(Horse mare, Horse foal, long now) {
        if (mare == null || foal == null) return;
        if (mare.g1Wins <= 0 && mare.wins < TradeSettings.i("news.birthMinWins")) return;
        data.news.add("birth", (mare.g1Wins > 0 ? "G1馬" : "名牝") + mare.name + (mare.ownerName.isEmpty() ? "" : "(" + mare.ownerName + ")") + "が" + (foal.sex == Enums.Sex.COLT ? "牡" : "牝") + "の仔馬を産みました", "horse:" + mare.id, now);
    }

    private static double round2(double v) { return Math.round(v * 100.0) / 100.0; }

    @SuppressWarnings("unchecked")
    void addHorseRecord(String horseId, Map<String, Object> rec) {
        if (horseId == null || horseId.isEmpty()) return;
        Map<String, Object> m = data.store.getMap(NS_HORSE, horseId);
        List<Object> l = m == null ? new ArrayList<>() : new ArrayList<>(Json.list(m, "items"));
        l.add(0, rec);
        while (l.size() > KEEP_PER_HORSE) l.remove(l.size() - 1);
        data.store.putMap(NS_HORSE, horseId, Json.map("items", l));
    }

    /** 馬の過去の結果(新しい順)。 */
    public synchronized List<Object> horseResults(String horseId, int limit) {
        Map<String, Object> m = data.store.getMap(NS_HORSE, horseId);
        if (m == null) return new ArrayList<>();
        List<Object> l = Json.list(m, "items");
        return new ArrayList<>(l.subList(0, Math.min(limit, l.size())));
    }

    @SuppressWarnings("unchecked")
    private synchronized void loadLog() {
        if (logLoaded) return;
        logLoaded = true;
        Map<String, Object> m = data.store.getMap(NS_LOG, "recent");
        if (m != null) for (Object o : Json.list(m, "items")) logCache.add((Map<String, Object>) o);
    }

    private void addLog(Map<String, Object> e) {
        loadLog();
        logCache.add(0, e);
        while (logCache.size() > KEEP_LOG) logCache.remove(logCache.size() - 1);
        data.store.putMap(NS_LOG, "recent", Json.map("items", new ArrayList<Object>(logCache)));
    }

    /** 直近のレース結果(新しい順)。auto=false なら競馬場開催のみ。 */
    public synchronized List<Object> raceLog(int limit, boolean includeAuto) {
        loadLog();
        List<Object> out = new ArrayList<>();
        for (Map<String, Object> e : logCache) {
            if (!includeAuto && Json.b(e, "auto", false)) continue;
            out.add(e);
            if (out.size() >= limit) break;
        }
        return out;
    }

    /** ugOk=false なら、地下のレースを除く。 */
    public synchronized List<Object> raceLog(int limit, boolean includeAuto, boolean ugOk) {
        loadLog();
        List<Object> out = new ArrayList<>();
        for (Map<String, Object> e : logCache) {
            if (!includeAuto && Json.b(e, "auto", false)) continue;
            if (!ugOk && Json.b(e, "ug", false)) continue;
            out.add(e);
            if (out.size() >= limit) break;
        }
        return out;
    }

    public synchronized Map<String, Object> raceLogOf(String instanceId) {
        loadLog();
        for (Map<String, Object> e : logCache) if (instanceId.equals(Json.str(e, "instance", ""))) return e;
        return null;
    }

    // ------------------------------------------------------------------ 予想(馬券)成績

    private Map<String, Object> predDoc(String uuid, String name) {
        Map<String, Object> m = data.store.getMap(NS_PRED, uuid);
        if (m == null) m = Json.map("uuid", uuid, "name", name == null ? "" : name, "all", stat(), "months", new LinkedHashMap<String, Object>(), "recent", new ArrayList<Object>());
        if (name != null && !name.isEmpty()) m.put("name", name);
        return m;
    }

    private static Map<String, Object> stat() { return Json.map("n", 0, "staked", 0L, "returned", 0L, "hits", 0); }

    @SuppressWarnings("unchecked")
    private static void addStat(Map<String, Object> s, long staked, long returned, boolean hit) {
        s.put("n", Json.i(s, "n", 0) + 1); s.put("staked", Json.l(s, "staked", 0) + staked);
        s.put("returned", Json.l(s, "returned", 0) + returned); s.put("hits", Json.i(s, "hits", 0) + (hit ? 1 : 0));
    }

    private static Map<String, Object> ticketRow(Betting.Ticket t, String raceName) {
        return Json.map("id", t.id, "instance", t.raceInstanceId, "race", raceName, "type", t.type.name(), "label", t.label(), "amount", t.amount,
                "settled", t.settled, "payout", t.payout, "ms", t.createdMs);
    }

    /** 馬券を買ったとき(直近の一覧に載せる)。 */
    @SuppressWarnings("unchecked")
    public synchronized void onBuy(Betting.Ticket t, String raceName) {
        Map<String, Object> d = predDoc(t.playerId, t.playerName);
        List<Object> r = new ArrayList<>(Json.list(d, "recent"));
        r.add(0, ticketRow(t, raceName));
        while (r.size() > KEEP_RECENT_TICKETS) r.remove(r.size() - 1);
        d.put("recent", r);
        data.store.putMap(NS_PRED, t.playerId, d);
    }

    /** 払戻が決まったとき。 */
    @SuppressWarnings("unchecked")
    private void recordTicketResult(Betting.Ticket t, long now) {
        Map<String, Object> d = predDoc(t.playerId, t.playerName);
        addStat((Map<String, Object>) d.get("all"), t.amount, t.payout, t.payout > 0);
        Map<String, Object> months = (Map<String, Object>) d.get("months");
        String mk = monthKey(now);
        Map<String, Object> ms = (Map<String, Object>) months.computeIfAbsent(mk, k -> stat());
        addStat(ms, t.amount, t.payout, t.payout > 0);
        while (months.size() > 12) months.remove(months.keySet().iterator().next());
        List<Object> r = new ArrayList<>(Json.list(d, "recent"));
        for (int i = 0; i < r.size(); i++) {
            Map<String, Object> row = (Map<String, Object>) r.get(i);
            if (t.id.equals(Json.str(row, "id", ""))) { row.put("settled", true); row.put("payout", t.payout); break; }
        }
        d.put("recent", r);
        data.store.putMap(NS_PRED, t.playerId, d);
    }

    /** 中止などで返金されたとき。 */
    @SuppressWarnings("unchecked")
    public synchronized void onRefund(Betting.Ticket t) {
        Map<String, Object> d = data.store.getMap(NS_PRED, t.playerId);
        if (d == null) return;
        List<Object> r = new ArrayList<>(Json.list(d, "recent"));
        for (Object o : r) { Map<String, Object> row = (Map<String, Object>) o; if (t.id.equals(Json.str(row, "id", ""))) { row.put("settled", true); row.put("payout", t.amount); row.put("refund", true); } }
        d.put("recent", r);
        data.store.putMap(NS_PRED, t.playerId, d);
    }

    public synchronized List<Object> recentTickets(String uuid, int limit) {
        Map<String, Object> d = data.store.getMap(NS_PRED, uuid);
        if (d == null) return new ArrayList<>();
        List<Object> r = Json.list(d, "recent");
        return new ArrayList<>(r.subList(0, Math.min(limit, r.size())));
    }

    @SuppressWarnings("unchecked")
    public synchronized Map<String, Object> predStats(String uuid, long now) {
        Map<String, Object> d = data.store.getMap(NS_PRED, uuid);
        if (d == null) return Json.map("all", stat(), "month", stat());
        Map<String, Object> months = (Map<String, Object>) d.get("months");
        Map<String, Object> mm = months == null ? null : (Map<String, Object>) months.get(monthKey(now));
        return Json.map("all", d.get("all"), "month", mm == null ? stat() : mm);
    }

    private long rankAt; private final Map<String, List<Object>> rankCache = new HashMap<>();

    /** 予想ランキング。period = month | all、sort = profit | rate | hits。viewersOnly=視聴者だけ。 */
    @SuppressWarnings("unchecked")
    public synchronized List<Object> predRanking(String period, String sort, boolean viewersOnly, int limit, long now) {
        String key = period + "|" + sort + "|" + viewersOnly + "|" + limit;
        if (now - rankAt > 20_000L) { rankCache.clear(); rankAt = now; }
        List<Object> hit = rankCache.get(key);
        if (hit != null) return hit;
        String mk = monthKey(now);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String id : data.store.ids(NS_PRED)) {
            if (viewersOnly && !Viewers.isViewer(id)) continue;
            Map<String, Object> d = data.store.getMap(NS_PRED, id);
            if (d == null) continue;
            Map<String, Object> s = period.equals("all") ? (Map<String, Object>) d.get("all") : (Map<String, Object>) ((Map<String, Object>) d.getOrDefault("months", Map.of())).get(mk);
            if (s == null || Json.i(s, "n", 0) < (sort.equals("rate") ? 5 : 1)) continue;
            long st = Json.l(s, "staked", 0), rt = Json.l(s, "returned", 0);
            rows.add(Json.map("uuid", id, "name", Json.str(d, "name", ""), "viewer", Viewers.isViewer(id), "n", Json.i(s, "n", 0), "hits", Json.i(s, "hits", 0), "staked", st, "returned", rt,
                    "profit", rt - st, "rate", st <= 0 ? 0.0 : Math.round(rt * 1000.0 / st) / 10.0, "hitRate", Json.i(s, "n", 0) == 0 ? 0.0 : Math.round(Json.i(s, "hits", 0) * 1000.0 / Json.i(s, "n", 0)) / 10.0));
        }
        Comparator<Map<String, Object>> cmp = sort.equals("rate") ? Comparator.comparingDouble((Map<String, Object> m) -> -Json.d(m, "rate", 0))
                : sort.equals("hits") ? Comparator.comparingInt((Map<String, Object> m) -> -Json.i(m, "hits", 0))
                : Comparator.comparingLong((Map<String, Object> m) -> -Json.l(m, "profit", 0));
        rows.sort(cmp.thenComparing(m -> Json.str(m, "name", "")));
        List<Object> out = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, rows.size()); i++) { Map<String, Object> r = new LinkedHashMap<>(rows.get(i)); r.put("rank", i + 1); r.remove("uuid"); out.add(r); }
        rankCache.put(key, out);
        return out;
    }

    // ------------------------------------------------------------------ 事務所(チーム)

    private void creditTeam(String ownerUuid, boolean win, boolean g1, long prize, long now) {
        if (ownerUuid == null || ownerUuid.isEmpty()) return;
        data.teams.credit(ownerUuid, win, g1, prize, now);
    }

    // ------------------------------------------------------------------ 引退式

    /** 馬が引退したとき(GameData.saveHorse から)。条件を満たす馬だけ引退式を行う。 */
    public synchronized void onRetire(Horse h, long now) {
        int g1 = TradeSettings.i("ceremony.minG1"), w = TradeSettings.i("ceremony.minWins"); long ea = TradeSettings.l("ceremony.minEarnings");
        boolean ok = (g1 > 0 && h.g1Wins >= g1) || (w > 0 && h.wins >= w) || (ea > 0 && h.earnings >= ea);
        if (!ok) return;
        List<Object> titles = new ArrayList<>();
        for (String t : h.titles) { Titles.TitleDef d = data.titles.get(t); titles.add(d == null ? t : d.name); }
        Map<String, Object> m = data.store.getMap(NS_CEREMONY, "all");
        List<Object> l = m == null ? new ArrayList<>() : new ArrayList<>(Json.list(m, "items"));
        l.add(0, Json.map("horseId", h.id, "name", h.name, "owner", h.ownerName, "sex", h.sex.label, "ms", now, "runs", h.runs, "wins", h.wins, "g1Wins", h.g1Wins,
                "earnings", h.earnings, "titles", titles, "offspringG1", h.offspringG1, "club", h.clubId));
        while (l.size() > KEEP_CEREMONY) l.remove(l.size() - 1);
        data.store.putMap(NS_CEREMONY, "all", Json.map("items", l));
        data.news.add("ceremony", "引退式: " + h.name + (h.ownerName.isEmpty() ? "" : "(" + h.ownerName + ")") + " が引退しました。" + h.runs + "戦" + h.wins + "勝"
                + (h.g1Wins > 0 ? "(G1 " + h.g1Wins + "勝)" : "") + "、獲得賞金" + Money.fmt(h.earnings), "horse:" + h.id, now);
    }

    public synchronized List<Object> ceremonies(int limit) {
        Map<String, Object> m = data.store.getMap(NS_CEREMONY, "all");
        if (m == null) return new ArrayList<>();
        List<Object> l = Json.list(m, "items");
        return new ArrayList<>(l.subList(0, Math.min(limit, l.size())));
    }
}
