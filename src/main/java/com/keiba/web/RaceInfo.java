package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.BetType;

import java.util.*;

/**
 * 視聴者アプリとマイページが共通で使う「レースの情報」。出走馬の過去成績・タイム・コメント、Web観戦用の再生データなど。
 * 他人の馬の能力値は一切返さない(自分の馬だけ能力も返す)。結果が決まる前に着順がもれないよう、再生データはレース開始後にだけ返す。
 */
public final class RaceInfo {
    private final GameData data;
    private final Scheduler sch;
    private final Economy eco;
    private final Viewers viewers;

    public RaceInfo(GameData data, Scheduler sch, Economy eco, Viewers viewers) { this.data = data; this.sch = sch; this.eco = eco; this.viewers = viewers; }

    private static String stateKey(RaceInstance i) { return i.state.name(); }

    /** 開催中・受付中のレース一覧(出走登録中のレースも出走予定馬つきで)。 */
    /** 時刻の見積もり(実時間)。受付の順番待ちや先のレースは「だいたい」。 */
    public Map<String, Object> times(RaceInstance i, long now) {
        long[] t = sch.estimate(i, now);
        int qp = sch.queuePos(i);
        boolean exact = i.state.ordinal() >= RaceInstance.State.PREP.ordinal() || (!i.slotId.isEmpty() && i.closeMs > 0);
        return Json.map("tEntryClose", t[0], "tBetOpen", t[5], "tBetClose", t[1], "tStart", t[2], "tEnd", t[3], "tResultEnd", t[4], "queuePos", qp, "approx", !exact);
    }

    /**
     * 受付中のレースに、いま登録されている馬の一覧(馬名・馬主・脚質。騎手の名前は出さない。能力も出さない)。
     * マイページ・管理タブレット・視聴者ページが同じ並びで使う。viewer が登録した本人の馬は mine=true。
     */
    public static List<Object> entrantsOf(GameData data, RaceInstance i, String uuid) {
        List<Object> out = new ArrayList<>();
        for (RaceInstance.Entry e : i.entries) {
            Map<String, Object> raw = data.raw(e.horseId);
            String nm = raw == null ? (e.com ? "COM馬" : e.horseId) : Json.str(raw, "name", e.horseId);
            out.add(Json.map("horseId", e.horseId, "name", nm, "owner", e.ownerName, "style", e.style.label, "com", e.com,
                    "mine", uuid != null && !e.com && uuid.equals(e.ownerUuid)));
        }
        return out;
    }

    /** この人が、地下競馬のレース・記事・ニュースを見られるか(裏パスポートがあるか)。 */
    public boolean ugOk(String uuid) { return Underground.canSee(data.store, uuid); }

    /** 地下のレースで、この人には見せてはいけない(裏パスポートが無い)なら true。 */
    public boolean ugHidden(RaceInstance i, String uuid) { return i != null && Underground.isInstance(data, i) && !ugOk(uuid); }

    public Map<String, Object> board(long now) { return board(now, true); }

    public Map<String, Object> board(long now, boolean ugOk) {
        List<Object> out = new ArrayList<>();
        for (RaceInstance i : sch.all()) {
            if (i.state == RaceInstance.State.DONE) continue;
            RaceDef d = data.races.get(i.raceId);
            if (!ugOk && Underground.isRace(d)) continue;
            Venue v = data.venues.get(i.venueId);
            if (d == null) continue;
            RaceFactory.Prepared p = sch.prepared(i.id);
            EventSlot slot = sch.slotOf(i);
            List<Object> entries = i.state == RaceInstance.State.REGISTRATION ? entrantsOf(data, i, null) : new ArrayList<>();
            out.add(Json.map("instance", i.id, "race", d.name, "jp", data.jackpot.infoOr(d), "prize", d.prize, "grade", d.grade.name(), "gradeLabel", d.grade.label, "venue", v == null ? "" : v.name,
                    "surface", d.surface.label, "distance", d.distance, "state", i.state.label, "stateKey", stateKey(i), "remainingMs", sch.remaining(i, now),
                    "betting", sch.bettingOpen(i, now) && p != null, "field", p != null ? p.field.size() : i.entries.size(), "maxField", d.maxField,
                    "slot", slot == null ? "" : slot.name, "sponsor", slot == null ? "" : slot.sponsor, "bonus", slot == null ? 0 : slot.bonusPrize,
                    "invite", slot != null && !slot.invite.isEmpty(), "headline", p == null || p.paper == null ? "" : p.paper.headline, "entries", entries,
                    "startMs", i.state == RaceInstance.State.REGISTRATION && i.closeMs > 0 ? i.closeMs : 0L, "times", times(i, now),
                    "entryCount", i.entries.size()));
        }
        out.sort((a, b) -> Long.compare(Json.l((Map<String, Object>) a, "remainingMs", 0), Json.l((Map<String, Object>) b, "remainingMs", 0)));
        return Json.map("items", out, "now", now);
    }

    /** これから開催される枠(競馬の日など)。 */
    public List<Object> slots(long now) { return slots(now, true); }

    public List<Object> slots(long now, boolean ugOk) {
        List<Object> out = new ArrayList<>();
        for (EventSlot s : data.slots.values()) {
            if (!s.enabled) continue;
            if (!ugOk && Underground.isRace(data.races.get(s.raceId))) continue;
            long t = s.nextStart(now);
            if (t < 0) continue;
            RaceDef d = data.races.get(s.raceId);
            Venue v = data.venues.get(s.venueId);
            String inst = "";
            for (RaceInstance i : sch.all()) if (s.id.equals(i.slotId) && i.state != RaceInstance.State.DONE) inst = i.id;
            out.add(Json.map("id", s.id, "name", s.name, "race", d == null ? s.raceId : d.name, "grade", d == null ? "" : d.grade.label, "venue", v == null ? s.venueId : v.name,
                    "startMs", t, "when", s.describe(), "sponsor", s.sponsor, "bonus", s.bonusPrize, "note", s.note, "invite", new ArrayList<Object>(s.invite),
                    "instance", inst, "opensMs", t - s.leadMin * 60_000L));
        }
        out.sort(Comparator.comparingLong(o -> Json.l((Map<String, Object>) o, "startMs", 0)));
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> horseCore(Horse h, String uuid, int level, long now, boolean withResults) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("horseId", h.id); m.put("name", h.name); m.put("owner", h.ownerName);
        m.put("record", Json.map("runs", h.runs, "wins", h.wins, "g1Wins", h.g1Wins, "earnings", h.earnings));
        m.put("coat", h.coat == null ? "" : h.coat.japaneseName());
        m.put("cheers", viewers == null ? 0 : viewers.cheerCount(h.id));
        if (withResults) m.put("results", data.records.horseResults(h.id, 5));
        m.put("rivals", data.rivals.ofHorse(h.id, 6));
        m.put("comments", new ArrayList<Object>(Appraisal.comments(h, level, uuid, now)));
        Club.Offer co = data.club.activeOf(h.id);
        if (co != null) m.put("club", Json.map("offer", co.id, "state", co.state.name(), "sold", co.sold(), "total", co.totalShares));
        boolean own = uuid != null && uuid.equals(h.ownerUuid);
        m.put("own", own);
        if (own) m.put("ownStats", h.stats.toMap());
        return m;
    }

    /**
     * 出馬表の「見立て」。過去のレース結果(公開情報)から、今日のレースに近い条件(同じ馬場・距離±200m)の成績と、近走の調子を出す。
     * 能力は出さない。適性は見えないので、成績から読み取る手がかりにする。
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> profile(List<Object> rs, RaceDef def) {
        int runs = rs.size(), wins = 0, top3 = 0, sRuns = 0, sTop3 = 0, sWins = 0, dRuns = 0, dTop3 = 0, dWins = 0;
        double best3f = 0;
        double[] pct = new double[runs];
        for (int i = 0; i < runs; i++) {
            Map<String, Object> r = (Map<String, Object>) rs.get(i);
            int rank = Json.i(r, "rank", 0), field = Math.max(1, Json.i(r, "field", 1));
            pct[i] = (rank - 0.5) / field;
            if (rank == 1) wins++;
            if (rank <= 3) top3++;
            double l3 = Json.d(r, "last3f", 0);
            if (l3 > 0 && (best3f == 0 || l3 < best3f)) best3f = l3;
            boolean surf = def.surface.label.equals(Json.str(r, "surface", ""));
            if (surf) { sRuns++; if (rank == 1) sWins++; if (rank <= 3) sTop3++; }
            if (surf && Math.abs(Json.i(r, "distance", 0) - def.distance) <= 200) { dRuns++; if (rank == 1) dWins++; if (rank <= 3) dTop3++; }
        }
        String trend = "";
        if (runs >= 4) {
            double recent = (pct[0] + pct[1]) / 2, before = 0; int n = 0;
            for (int i = 2; i < Math.min(runs, 6); i++) { before += pct[i]; n++; }
            before /= n;
            trend = recent < before - 0.12 ? "上昇" : recent > before + 0.12 ? "下降" : "横ばい";
        }
        List<String> note = new ArrayList<>();
        if (runs == 0) note.add("まだ走っていません(情報なし)");
        else {
            if (dRuns > 0) note.add("この条件(" + def.surface.label + def.distance + "m前後)は" + dRuns + "戦" + dWins + "勝・3着内" + dTop3 + "回");
            else if (sRuns > 0) note.add(def.surface.label + "は" + sRuns + "戦" + sWins + "勝・3着内" + sTop3 + "回(この距離は初めて)");
            else note.add("この馬場(" + def.surface.label + ")は初めて");
            if (!trend.isEmpty()) note.add("近走は" + trend);
            if (best3f > 0) note.add("上がり最速 " + String.format("%.1f", best3f));
        }
        return Json.map("runs", runs, "wins", wins, "top3", top3, "condRuns", dRuns, "condWins", dWins, "condTop3", dTop3, "surfaceRuns", sRuns, "surfaceTop3", sTop3,
                "best3f", best3f, "trend", trend, "note", String.join(" / ", note));
    }

    /** 馬券を買う画面の詳細。entrants に過去成績・コメントがつく。uuid は null(未ログイン)でもよい。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> raceDetail(String uuid, String instId, long now) {
        RaceInstance inst = sch.instance(instId);
        RaceFactory.Prepared pr = sch.prepared(instId);
        if (inst == null || pr == null || ugHidden(inst, uuid)) throw new WebAdmin.HttpError(404, "そのレースは発売していません");
        int level = Appraisal.levelOf(data, uuid);
        double[] win = pr.pool.winOdds(), plc = pr.pool.placeOddsLow();
        Map<Integer, Newspaper.Entry> paper = new HashMap<>();
        for (Newspaper.Entry e : pr.paper.entries) paper.put(e.number, e);
        List<Object> es = new ArrayList<>();
        for (Entrant e : pr.field) {
            Newspaper.Entry pe = paper.get(e.number);
            Horse h = data.raw(e.id) == null ? null : data.horse(e.id);
            String look = h == null ? (e.condition > 0 ? "気合十分" : e.condition < 0 ? "やや元気がない" : "落ち着いている")
                    : (h.mood >= 2 ? "絶好調!毛艶が輝いている" : h.mood == 1 ? "気合が乗っている" : h.mood == 0 ? "落ち着いている" : h.mood == -1 ? "少し元気がない" : "気配が悪い")
                    + (h.fatigue > 60 ? "・疲れが見える" : "");
            Map<String, Object> row = Json.map("number", e.number, "gate", e.gate, "horseId", e.id, "name", e.name, "jockey", e.jockeyName, "style", e.style.label, "silks", e.silks, "silkCode", e.silkCode(), "menko", e.menkoCode(), "cloth", Livery.SaddleCloth.color(e.gate),
                    "nick", e.nick, "invader", e.invader, "winOdds", win[e.number - 1], "placeOdds", plc[e.number - 1], "mark", pe == null ? "" : pe.mark, "comment", pe == null ? "" : pe.comment,
                    "pop", pe == null ? 0 : pe.popularity, "winProb", pe == null ? 0 : pe.winProb, "owner", e.ownerName, "player", e.player,
                    "sexAge", pe == null ? "" : pe.sexAge, "look", look, "condition", e.condition, "coat", h == null || h.coat == null ? "" : h.coat.japaneseName(),
                    "temper", e.temper.label);
            if (h != null) {
                Map<String, Object> c = horseCore(h, uuid, level, now, true);
                row.put("record", c.get("record")); row.put("results", c.get("results")); row.put("comments", c.get("comments"));
                row.put("cheers", c.get("cheers")); row.put("own", c.get("own"));
                if (c.containsKey("ownStats")) row.put("ownStats", c.get("ownStats"));
                if (c.containsKey("club")) row.put("club", c.get("club"));
            } else {
                List<Object> past = data.records.horseResults(e.id, 5);
                Map<String, Object> oh = past.isEmpty() ? null : outsider(e.id);
                row.put("record", oh == null ? Json.map("runs", 0, "wins", 0, "g1Wins", 0, "earnings", 0) : oh.get("record")); row.put("results", past);
                row.put("comments", new ArrayList<Object>()); row.put("cheers", viewers == null ? 0 : viewers.cheerCount(e.id)); row.put("own", false);
            }
            row.put("profile", profile(data.records.horseResults(e.id, 40), pr.def));
            es.add(row);
        }
        List<Object> types = new ArrayList<>();
        for (BetType t : BetType.values()) types.add(Json.map("type", t.name(), "label", t.label, "count", t.count, "ordered", t == BetType.EXACTA || t == BetType.TRIFECTA));
        List<Object> mineT = new ArrayList<>();
        if (uuid != null) for (Betting.Ticket t : sch.ticketsOf(inst.id))
            if (t.playerId.equals(uuid)) mineT.add(Json.map("label", t.label(), "amount", t.amount, "settled", t.settled, "payout", t.payout,
                    "face", TicketFace.build(t, inst, pr.def, pr.venue, mineT.size() < 20)));
        RaceDef d = pr.def;
        EventSlot slot = sch.slotOf(inst);
        long maxBet = sch.maxBetPerTicket;
        if (uuid != null && Viewers.isViewer(uuid)) maxBet = Math.min(maxBet, TradeSettings.l("viewer.maxBet"));
        long[] te = sch.estimate(inst, now);
        return Json.map("times", times(inst, now), "betRemainingMs", Math.max(0, te[1] - now), "betOpensInMs", Math.max(0, te[5] - now), "open", sch.bettingOpen(inst, now), "instance", inst.id, "race", d.name, "jp", data.jackpot.infoOr(d), "grade", d.grade.name(), "gradeLabel", d.grade.label, "venue", pr.venue.name,
                "conditions", pr.paper.conditions, "state", inst.state.label, "stateKey", inst.state.name(), "remainingMs", sch.remaining(inst, now),
                "headline", pr.paper.headline, "pace", pr.paper.paceForecast, "trackNote", pr.paper.trackNote, "entrants", es, "betTypes", types, "tickets", mineT,
                "unit", Betting.unit(), "takeout", Betting.TAKEOUT, "balance", uuid == null ? 0 : eco.balance(uuid), "maxBet", maxBet, "appraisalLevel", level,
                "nige", pr.paper.nigeCount, "senko", pr.paper.senkoCount, "sashi", pr.paper.sashiCount, "oikomi", pr.paper.oikomiCount,
                "surface", d.surface.label, "distance", d.distance, "slot", slot == null ? "" : slot.name, "sponsor", slot == null ? "" : slot.sponsor,
                "bonus", slot == null ? 0 : slot.bonusPrize);
    }

    /** 1頭の詳細(過去成績・血統・コメント)。能力値は自分の馬だけ。 */
    public Map<String, Object> horse(String uuid, String horseId, long now) {
        if (data.dummies.containsKey(horseId)) throw new WebAdmin.HttpError(404, "馬が見つかりません");
        Horse h = data.raw(horseId) == null ? null : data.horse(horseId);
        if (h == null) return outsider(horseId);
        int level = Appraisal.levelOf(data, uuid);
        Map<String, Object> m = Appraisal.publicInfo(data, h, now);
        m.put("viewerLevel", level);
        Map<String, Object> core = horseCore(h, uuid, level, now, false);
        m.put("comments", core.get("comments")); m.put("cheers", core.get("cheers")); m.put("own", core.get("own"));
        m.put("rivals", core.get("rivals"));
        if (core.containsKey("ownStats")) m.put("ownStats", core.get("ownStats"));
        if (core.containsKey("club")) m.put("club", core.get("club"));
        m.put("results", data.records.horseResults(h.id, 40));
        m.put("owner", h.ownerName); m.put("retired", h.retired); m.put("name", h.name);
        Lookup.addFamily(data, h, now, m);
        return m;
    }

    /**
     * 競馬ヒストリー: 馬ごとの紹介文・年表・1走ごとの記録・ライバル・血統。誰でも見られる(能力の数値は出さない)。
     * 馬の記録を持たない出走馬(COM馬)は、過去の結果だけで作る。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> history(String horseId, long now) {
        List<Object> rs = data.records.horseResults(horseId, Records.KEEP_PER_HORSE);
        Horse h = data.raw(horseId) == null ? null : data.horse(horseId);
        int sibs = 0, offs = 0;
        if (h == null) {
            if (rs.isEmpty()) throw new WebAdmin.HttpError(404, "馬が見つかりません");
            h = new Horse(); h.id = horseId; h.wild = true; h.name = Json.str((Map<String, Object>) rs.get(0), "name", horseId);
            long firstMs = Json.l((Map<String, Object>) rs.get(rs.size() - 1), "ms", now);
            h.birthMs = firstMs - 2 * Training.CFG.yearMs;
            for (Object o : rs) {
                Map<String, Object> r = (Map<String, Object>) o;
                int rank = Json.i(r, "rank", 0); h.runs++;
                if (rank == 1) { h.wins++; if ("G1".equals(Json.str(r, "grade", ""))) h.g1Wins++; } else if (rank == 2) h.seconds++; else if (rank == 3) h.thirds++;
                h.earnings += Json.l(r, "prize", 0);
            }
        } else {
            Valuation.Index ix = Valuation.index(data, now);
            sibs = ix.siblings(h).size(); offs = ix.offspring(h).size();
        }
        Map<String, Object> m = HorseProfile.history(h, rs, data.rivals.ofHorse(horseId, 5), sibs, offs, now);
        m.put("cheers", viewers == null ? 0 : viewers.cheerCount(horseId));
        return m;
    }

    /** ヒストリーの検索・一覧。q は名前の一部。sort=g1(G1の勝利)・wins・earn・new。 */
    public Map<String, Object> historyList(String q, String sort, long now) {
        String key = q == null ? "" : q.trim();
        List<Horse> all = new ArrayList<>();
        for (Horse h : data.allHorses()) if (h.runs > 0 && (key.isEmpty() || h.name.contains(key))) all.add(h);
        Comparator<Horse> c;
        switch (sort == null ? "" : sort) {
            case "wins": c = Comparator.comparingInt((Horse x) -> -x.wins).thenComparingLong(x -> -x.earnings); break;
            case "earn": c = Comparator.comparingLong((Horse x) -> -x.earnings); break;
            case "new": c = Comparator.comparingLong((Horse x) -> -x.birthMs); break;
            default: c = Comparator.comparingInt((Horse x) -> -x.g1Wins).thenComparingInt(x -> -x.wins).thenComparingLong(x -> -x.earnings);
        }
        all.sort(c.thenComparing(x -> x.id));
        List<Object> out = new ArrayList<>();
        for (Horse h : all) {
            if (out.size() >= 60) break;
            out.add(Json.map("id", h.id, "name", h.name, "sex", h.sex.label, "owner", h.ownerName, "runs", h.runs, "wins", h.wins, "g1Wins", h.g1Wins, "earnings", h.earnings,
                    "retired", h.retired, "deceased", h.deceased, "hof", h.hallOfFameMs > 0, "title", h.titles.isEmpty() ? "" : h.titles.get(0)));
        }
        return Json.map("items", out, "total", all.size(), "now", now);
    }

    /** 馬の記録を持たない出走馬(COM馬)。過去の結果だけで見せる。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> outsider(String horseId) {
        List<Object> rs = data.records.horseResults(horseId, 40);
        if (rs.isEmpty()) throw new WebAdmin.HttpError(404, "馬が見つかりません");
        int wins = 0, g1 = 0; long earn = 0; String name = horseId;
        for (int i = 0; i < rs.size(); i++) {
            Map<String, Object> r = (Map<String, Object>) rs.get(i);
            if (i == 0 && !Json.str(r, "name", "").isEmpty()) name = Json.str(r, "name", "");
            if (Json.i(r, "rank", 0) == 1) { wins++; if ("G1".equals(Json.str(r, "grade", ""))) g1++; }
            earn += Json.l(r, "prize", 0);
        }
        return Json.map("horseId", horseId, "name", name, "owner", "", "retired", false, "results", rs, "comments", new ArrayList<Object>(), "own", false,
                "cheers", viewers == null ? 0 : viewers.cheerCount(horseId), "record", Json.map("runs", rs.size(), "wins", wins, "g1Wins", g1, "earnings", earn), "viewerLevel", 0);
    }

    /**
     * Web観戦用の再生データ。レースが始まってから(GATE の発走以降 = RACING 以降)だけ返す。
     * pos/lane は 4 フレームに 1 回(約3.75fps)・10倍の整数で、クライアントが補間する。表示時間 = 実時間(ms)で、シミュレーション時間 × TIME_SCALE。
     */
    public Map<String, Object> replay(String instId, long now) {
        RaceInstance inst = sch.instance(instId);
        RaceFactory.Prepared pr = sch.prepared(instId);
        if (inst == null || pr == null) throw new WebAdmin.HttpError(404, "再生できるレースがありません");
        if (inst.state.ordinal() < RaceInstance.State.RACING.ordinal()) throw new WebAdmin.HttpError(409, "レースはまだ始まっていません");
        RaceResult r = pr.result;
        int step = 4, nf = (r.frames + step - 1) / step;
        List<Object> horses = new ArrayList<>();
        for (int k = 0; k < pr.field.size(); k++) {
            Entrant e = pr.field.get(k);
            int[] pos = new int[nf], lane = new int[nf];
            for (int f = 0; f < nf; f++) { int fi = Math.min(r.frames - 1, f * step); pos[f] = Math.round(r.pos[k][fi] * 10); lane[f] = Math.round(r.lane[k][fi] * 10); }
            horses.add(Json.map("number", e.number, "gate", e.gate, "name", e.name, "silks", e.silks, "silkCode", e.silkCode(), "menko", e.menkoCode(), "cloth", Livery.SaddleCloth.color(e.gate), "style", e.style.label, "pos", pos, "lane", lane,
                    "finish", Math.round(r.finishTime[k] * RaceResult.timeScale() * 100) / 100.0));
        }
        long elapsed = inst.state == RaceInstance.State.RACING ? Math.max(0, now - inst.stateStartMs) : Long.MAX_VALUE / 4;
        List<Object> lines = new ArrayList<>();
        if (pr.commentary != null) for (Announcer.Line ln : pr.commentary) lines.add(Json.map("t", Math.round(ln.time * RaceResult.timeScale() * 100) / 100.0, "text", ln.text, "emphasis", ln.emphasis, "kind", ln.kind));
        Venue ven = data.venues.get(inst.venueId);
        Object course = "";
        if (ven != null) {
            CourseLayout cl = ven.course(pr.def.surface);
            course = Json.map("name", cl.name, "loop", cl.loopLength(), "front", cl.frontStraightLength(), "back", cl.backStraightLength(), "radius", cl.radius(),
                    "width", cl.width, "clockwise", cl.clockwise, "finishU", cl.finishU(), "startU", cl.startU(pr.def.distance), "surface", pr.def.surface.name());
        }
        return Json.map("course", course, "instance", inst.id, "race", pr.def.name, "distance", pr.def.distance, "fps", RaceResult.FPS / (double) step, "timeScale", RaceResult.timeScale(),
                "elapsedMs", elapsed, "state", inst.state.name(), "horses", horses, "frames", nf, "commentary", lines);
    }

    /** OBS・大画面向けの「いま見せるレース」1件。優先: 走行中 > 発走前 > 発売中 > 受付中。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> live(String venueId, long now) { return live(venueId, now, true); }

    public Map<String, Object> live(String venueId, long now, boolean ugOk) {
        RaceInstance best = null; int bestScore = -1;
        for (RaceInstance i : sch.all()) {
            if (!venueId.isEmpty() && !i.venueId.equals(venueId)) continue;
            if (!ugOk && Underground.isInstance(data, i)) continue;
            int sc;
            switch (i.state) {
                case RACING: sc = 9; break; case GATE: sc = 8; break; case RESULT: sc = 7; break; case PADDOCK: sc = 6; break; case STABLE: sc = 5; break;
                case TRANSFER: sc = 4; break; case PREP: sc = 3; break; case RETURN: sc = 2; break; case REGISTRATION: sc = 1; break; default: sc = -1;
            }
            if (!i.slotId.isEmpty() && sc >= 1) sc += 1;   // 開催枠のレースは少し優先
            if (sc > bestScore) { best = i; bestScore = sc; }
        }
        Map<String, Object> out = Json.map("now", now, "news", data.news.list(6, ugOk), "casts", viewers == null ? new ArrayList<Object>() : viewers.castFeed("", 0, 5));
        if (best == null) { out.put("instance", ""); return out; }
        out.put("instance", best.id); out.put("state", best.state.name()); out.put("stateLabel", best.state.label);
        RaceFactory.Prepared pr = sch.prepared(best.id);
        RaceDef d = data.races.get(best.raceId);
        out.put("race", d == null ? best.raceId : d.name); out.put("remainingMs", sch.remaining(best, now));
        if (d != null) { out.put("grade", d.grade.label); out.put("surface", d.surface.label); out.put("distance", d.distance); }
        Venue v = data.venues.get(best.venueId); out.put("venue", v == null ? "" : v.name);
        EventSlot slot = sch.slotOf(best);
        if (slot != null) { out.put("slot", slot.name); out.put("sponsor", slot.sponsor); }
        if (pr != null) {
            double[] win = pr.pool.winOdds();
            Map<Integer, Newspaper.Entry> paper = new HashMap<>();
            for (Newspaper.Entry e : pr.paper.entries) paper.put(e.number, e);
            List<Object> es = new ArrayList<>();
            for (Entrant e : pr.field) { Newspaper.Entry pe = paper.get(e.number); es.add(Json.map("number", e.number, "gate", e.gate, "name", e.name, "jockey", e.jockeyName, "silks", e.silks, "silkCode", e.silkCode(), "menko", e.menkoCode(), "cloth", Livery.SaddleCloth.color(e.gate), "winOdds", win[e.number - 1], "pop", pe == null ? 0 : pe.popularity, "mark", pe == null ? "" : pe.mark)); }
            out.put("entrants", es); out.put("conditions", pr.paper.conditions);
            if (best.state.ordinal() >= RaceInstance.State.RESULT.ordinal()) {
                List<Object> ord = new ArrayList<>();
                for (int k = 0; k < pr.field.size(); k++) { Entrant e = pr.field.get(pr.result.order[k]); ord.add(Json.map("rank", k + 1, "number", e.number, "name", e.name, "time", best.finishTimes.length > k ? best.finishTimes[k] : 0)); }
                out.put("order", ord);
            }
        } else if (best.state == RaceInstance.State.REGISTRATION) {
            List<Object> es = new ArrayList<>();
            for (RaceInstance.Entry e : best.entries) { Map<String, Object> raw = data.raw(e.horseId); es.add(Json.map("name", raw == null ? e.horseId : Json.str(raw, "name", ""), "owner", e.ownerName)); }
            out.put("entries", es);
        }
        return out;
    }
}
