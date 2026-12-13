package com.keiba.sim;

import com.keiba.core.*;
import com.keiba.core.Enums.*;

import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;

/**
 * 仮想時間のプレイテスト。プレイヤー・CPU馬主・生産牧場・視聴者のボットを動かして、
 * 「どれくらい盛り上がるか」「お金が回るか」「待ち時間は妥当か」を数字にする。
 *
 * 使い方: java -cp ... com.keiba.sim.PlaySim [仮想時間(時間)] [視聴者数] [プレイヤー数] [出力dir] [seed]
 * Minecraft・Webは使わず、core のゲームそのものを秒刻みの仮想時計で進める。
 */
public final class PlaySim {
    static final long STEP = 3_000L;                      // 仮想時計の刻み
    static final long START = java.time.ZonedDateTime.of(2026, 12, 1, 18, 0, 0, 0, java.time.ZoneId.of("Asia/Tokyo")).toInstant().toEpochMilli();

    // ------------------------------------------------------------------ ボット
    static final class Player {
        String uuid, name, kind; double sessionsPerDay; long sessionEnd, nextAct; int cap;
        long spentBets, wonBets, prize; int bought, bred, offers;
    }

    static final class Viewer {
        String uuid, name, kind; double visitsPerDay; long nextVisit, sessionEnd, nextAct;
        long spent, won, clubSpent; int tickets, visits, brokeVisits; boolean everBroke; long minBalance = Long.MAX_VALUE;
    }

    static final class RaceRec {
        String venue, race, grade; int field, user, cpu, com; boolean favWon; double favOdds, winOdds; long pool; int nTickets, userWins; double winProbMax;
        long startMs, endMs;
    }

    final Random rnd;
    final Store store; final GameData data; final Economy eco; final Scheduler sch; final TradeHub hub; final AutoRaces autos; final Ranch ranch; final Viewers viewers;
    final List<Player> players = new ArrayList<>(); final List<Viewer> vws = new ArrayList<>();
    final List<RaceRec> races = new ArrayList<>();
    final Map<String, long[]> byStrategy = new TreeMap<>();            // 作戦 → {賭け金, 払戻, 枚数}
    final Map<String, List<Object[]>> pendingTickets = new HashMap<>(); // 実行中のレース → {作戦, 賭け金, uuid}
    final Map<String, Long> raceStart = new HashMap<>();
    final Map<String, List<Long>> startsByVenue = new TreeMap<>();
    final List<String> hourly = new ArrayList<>();
    final long hours; long now = START;
    int lotteryNotices, queueSamples, queueOver; long queueEntrySum; int queueMax;
    final Map<String, Integer> actionCount = new TreeMap<>();
    long clubOffers, clubFilled, clubShares;
    final Map<String, double[]> gradeStat = new TreeMap<>();   // グレード → {レース数, 1番人気勝ち, 平均1番人気オッズ合計, 荒れ(勝ち馬10倍以上)}
    final Map<String, double[]> userGrade = new TreeMap<>(), userOrigin = new TreeMap<>(); int foalsBorn; int userRuns, userTop3, userUpperHalf; double userRankPct;

    PlaySim(long hours, int nViewers, int nPlayers, Path dir, long seed) throws Exception {
        this.hours = hours; this.rnd = new Random(seed);
        TradeSettings.reset();
        Ops.reset();
        if (!OPS.isEmpty()) {
            TradeSettings.set("ops.openHour", OPEN_H); TradeSettings.set("ops.closeHour", CLOSE_H);
            if (Boolean.getBoolean("sim.opsClock")) Ops.epoch = 0;     // 営業時間の世界時計を使う(使わなければ、いまの実時間のまま)
        }
        store = new JsonFileStore(dir);
        data = new GameData(store); data.load();
        for (String[] d : new String[][]{{"tokyo", "東京競馬場"}, {"ooi", "大井競馬場"}}) {
            Venue v = VenueTemplates.createVenue(VenueTemplates.get(d[0]), d[0], d[1]);
            v.rotation = DefaultRaces.defaultRotation(v.type, data.racesList()); data.saveVenue(v);
        }
        eco = new Economy(store);
        sch = new Scheduler(data, eco); sch.forecastSims = 40; sch.runWithoutPlayers = true; sch.asyncPrepare = false; sch.lookAhead = 3;
        sch.hooks = new Scheduler.Hooks() {
            public void stateChanged(RaceInstance i, RaceFactory.Prepared p, RaceInstance.State from) {
                if (i.state == RaceInstance.State.RACING) { raceStart.put(i.id, now); startsByVenue.computeIfAbsent(i.venueId, k -> new ArrayList<>()).add(now); }
            }
            public void settled(RaceInstance i, RaceFactory.Prepared p, Settlement.Report r) { onSettled(i, p); }
            public void notifyPlayer(String id, String m) { if (m != null && m.contains("抽選漏れ")) lotteryNotices++; }
        };
        sch.load(now);
        autos = new AutoRaces(data, eco); autos.load(now);
        hub = new TradeHub(data, eco, sch, autos); hub.load(now); hub.seedDefaults(now);
        TradeSettings.set("viewer.registerPerHour", 100000);
        String ov = System.getProperty("sim.set", "");
        for (String kv : ov.split(",")) { int q = kv.indexOf('='); if (q > 0) TradeSettings.set(kv.substring(0, q).trim(), Double.parseDouble(kv.substring(q + 1).trim())); }   // 登録は最初にまとめて行うので、混雑制限は外す
        ranch = new Ranch(data, eco);
        Accounts pa = new Accounts(store);
        viewers = new Viewers(data, eco, pa);
        for (int i = 0; i < nPlayers; i++) addPlayer(i, pa);
        for (int i = 0; i < nViewers; i++) addViewer(i);
    }

    void addPlayer(int i, Accounts pa) {
        Player p = new Player();
        p.name = "Owner" + (i + 1); p.uuid = "sim-p" + (i + 1);
        p.kind = i < Math.max(1, players.size() + 1) && i % 5 == 0 ? "grinder" : i % 5 == 1 || i % 5 == 4 ? "casual" : i % 5 == 2 ? "breeder" : "grinder";
        if (i % 7 == 6) p.kind = "whale";
        p.sessionsPerDay = p.kind.equals("casual") ? 2 : p.kind.equals("whale") ? 3 : 5;
        p.cap = p.kind.equals("casual") ? 3 : p.kind.equals("whale") ? 12 : 6;
        pa.provision(p.uuid, p.name, now); Players.set(store, p.uuid, p.name);
        eco.deposit(p.uuid, p.kind.equals("whale") ? 20_000 : 1000);                // 初回ログインでもらうG(既定1000)
        int foals = p.kind.equals("whale") ? 3 : 1;                                  // まず幼駒を1頭買う(500G)
        for (int k = 0; k < foals; k++) buyFoal(p, true);
        p.nextAct = now + (long) (rnd.nextDouble() * 3600_000L);
        players.add(p);
    }

    void addViewer(int i) {
        Viewer v = new Viewer();
        v.name = "viewer" + (i + 1);
        double r = rnd.nextDouble();
        v.kind = r < 0.40 ? "fav" : r < 0.55 ? "long" : r < 0.70 ? "random" : r < 0.90 ? "form" : "whale";
        v.visitsPerDay = v.kind.equals("whale") ? 5 : 1 + rnd.nextDouble() * 4;
        v.nextVisit = now + (long) (rnd.nextDouble() * 6 * 3600_000L);
        Viewers.Result res = viewers.register(v.name, "password" + i, now);
        v.uuid = res.uuid;
        if (v.uuid == null) throw new IllegalStateException("視聴者登録に失敗: " + res.error);
        vws.add(v);
    }

    // ------------------------------------------------------------------ 時間帯(日本時間): 夜に増える
    static double hourWeight(long ms) {
        int h = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.of("Asia/Tokyo")).getHour();
        double[] w = {1.2, 0.8, 0.4, 0.2, 0.1, 0.1, 0.2, 0.4, 0.5, 0.6, 0.6, 0.8, 1.0, 0.8, 0.8, 0.8, 1.0, 1.4, 2.0, 2.6, 3.0, 3.0, 2.6, 1.8};
        return w[h];
    }

    void count(String k) { actionCount.merge(k, 1, Integer::sum); }

    // ------------------------------------------------------------------ プレイヤー
    Horse buyFoal(Player p, boolean free) {
        if (data.horsesOf(p.uuid).size() >= 30) return null;
        if (!free && !eco.withdraw(p.uuid, 500)) return null;
        if (free && !eco.withdraw(p.uuid, 500)) return null;
        String id = "h-s" + Long.toHexString(rnd.nextLong() & 0xFFFFFFFFFFL);
        // 買った直後は幼駒(1歳)。年齢は 12時間で1歳
        Horse h = StarterHorses.foal(rnd.nextLong(), rnd.nextBoolean() ? Sex.COLT : Sex.FILLY, Ops.rewind(now, Math.round(TradeSettings.get("starter.foalAgeYears") * Training.CFG.yearMs)), id, data.skills);
        h.ownerUuid = p.uuid; h.ownerName = p.name; data.saveHorse(h); p.bought++;
        count("buyFoal");
        return h;
    }

    static final long MC_INCOME = Long.getLong("sim.mcIncome", 0L);

    void playerSession(Player p) {
        if (MC_INCOME > 0) eco.deposit(p.uuid, MC_INCOME);   // マイクラ側の収入(エメラルドなど→G)の仮定。1セッションあたり
        long balance = eco.balance(p.uuid);
        List<Horse> hs = data.horsesOf(p.uuid);
        // 世話: エサ→訓練(クールタイム1時間)
        for (Horse h : hs) {
            if (h.deceased || h.location != Location.FARM || !h.saleRef.isEmpty()) continue;
            double age = h.ageYears(now, Training.CFG.yearMs);
            if (age < 0.3) continue;
            if (h.retired) continue;
            if (Training.canFeed(h, Training.FEEDS.get("minecraft:carrot"), now) == null) {
                if (ranch.stockOf(p.uuid).getOrDefault("minecraft:carrot", 0L) < 1) ranch.buyFeed(p.uuid, "minecraft:carrot", 10);
                if (ranch.feed(p.uuid, h.id, "minecraft:carrot", now).ok) count("feed");
            }
            Training.Kind k;
            if (h.fatigue >= 55) k = Training.Kind.REST;
            else {
                int low = 0; for (int s = 1; s < 3; s++) if (h.stats.get(s) < h.stats.get(low)) low = s;
                if (age < 1.0) low = 0;
                k = low == 0 ? Training.Kind.SPEED : low == 1 ? Training.Kind.STAMINA : Training.Kind.POWER;
            }
            Ranch.Res r = ranch.train(p.uuid, h.id, k, now);
            if (r.ok) count(k == Training.Kind.REST ? "rest" : "train");
            else if (r.message.contains("怪我") ) count("trainInjury");
        }
        // スキルポイントが貯まっていたらスキルを覚える(安い順)
        for (Horse h : data.horsesOf(p.uuid)) {
            if (h.deceased || h.skillPoints < 40) continue;
            Skill best = null;
            for (Skill sk : data.skills.all()) { if (sk.isUnique() || h.skills.contains(sk.id)) continue; int c = h.hints.contains(sk.id) ? (int) Math.ceil(sk.cost * 0.8) : sk.cost; if (c <= h.skillPoints && (best == null || sk.cost > best.cost)) best = sk; }
            if (best != null && ranch.learnSkill(p.uuid, h.id, best.id).ok) count("learnSkill");
        }
        // 出走登録(先のレースにも登録できる)
        List<RaceInstance> open = new ArrayList<>();
        for (RaceInstance i : sch.all()) if (i.state == RaceInstance.State.REGISTRATION) open.add(i);
        open.sort(Comparator.comparingLong(i -> sch.estimate(i, now)[0]));
        for (Horse h : data.horsesOf(p.uuid)) {
            if (h.retired || h.deceased || h.location != Location.FARM || !h.saleRef.isEmpty() || h.fatigue >= 60) continue;
            if (!h.registeredRaceId.isEmpty()) continue;
            List<RaceInstance> ok = new ArrayList<>();
            for (RaceInstance i : open) {
                RaceDef d = data.races.get(i.raceId);
                if (d == null || i.entryOf(h.id) != null) continue;
                if (Eligibility.check(h, d, now, Training.CFG.yearMs) != null) continue;
                if (eco.balance(p.uuid) < d.entryFee + 100) continue;
                ok.add(i);
            }
            if (ok.isEmpty()) {
                count(h.ageYears(now, Training.CFG.yearMs) < 2.0 ? "waitingForDebutAge" : "noRaceForHorse");
                if (h.ageYears(now, Training.CFG.yearMs) >= 2.0) {
                    String why = open.isEmpty() ? "受付中のレースが1つもない" : null;
                    if (why == null) {
                        Map<String, Integer> rs = new HashMap<>();
                        for (RaceInstance i : open) { RaceDef d = data.races.get(i.raceId); if (d == null) continue; String m = Eligibility.check(h, d, now, Training.CFG.yearMs); if (m == null) m = eco.balance(p.uuid) < d.entryFee + 100 ? "所持金が参加費に足りない" : i.entryOf(h.id) != null ? "登録済み" : "?"; rs.merge(m.length() > 14 ? m.substring(0, 14) : m, 1, Integer::sum); }
                        why = rs.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("?");
                    }
                    count("noRace:" + why);
                }
                continue;
            }
            // 賢いオーナーは、いちばん格下(賞金の低い)クラスから出す
            ok.sort(Comparator.comparingLong(i -> data.races.get(i.raceId).prize));
            RaceInstance pick = ok.get(rnd.nextInt(Math.min(2, ok.size())));
            String err = sch.register(pick.id, p.uuid, p.name, h, h.apt.bestStyle(), now);
            if (err == null) count("register"); else count("registerFail");
        }
        // 幼駒を早めに競走馬にする(コツコツ型・配合型は1歳を過ぎたら)
        for (Horse h : data.horsesOf(p.uuid)) {
            if (h.deceased || h.retired || !h.saleRef.isEmpty()) continue;
            double ag = h.ageYears(now, Training.CFG.yearMs);
            if (ag >= 0.8 && ag < 2.0 && (p.kind.equals("grinder") || p.kind.equals("breeder")) && Lifecycle.debutBlock(h, now, Training.CFG.yearMs) == null) { if (ranch.debut(p.uuid, h.id, now).ok) count("debut"); }
        }
        // 馬券(たまに)
        if (rnd.nextDouble() < 0.6) betAsPlayer(p);
        // 引退・種付け・一口
        for (Horse h : data.horsesOf(p.uuid)) {
            if (h.deceased || !h.saleRef.isEmpty() || h.location != Location.FARM) continue;
            int ra = h.raceAge(now, Training.CFG.yearMs);
            if (!h.retired && ra >= 6 && h.sex == Sex.FILLY && rnd.nextDouble() < 0.5 && h.registeredRaceId.isEmpty()) { if (ranch.retire(p.uuid, h.id).ok) count("retire"); }
            if (h.retired && h.sex == Sex.FILLY && h.pregnantUntilMs == 0 && (p.kind.equals("breeder") || p.kind.equals("whale") || rnd.nextDouble() < 0.35)) {
                if (!data.stallions.isEmpty() && eco.balance(p.uuid) > 800) {
                    // 払える範囲でいちばん素質の高い種牡馬を選ぶ(配合型・お金持ちは賢く、ほかは半分ランダム)
                    String sid = null; double bestPot = -1; long bal = eco.balance(p.uuid);
                    for (StallionDef sd : data.stallions.values()) { if (sd.fee > bal * 0.5) continue; double pt = sd.potential.total(); if (pt > bestPot) { bestPot = pt; sid = sd.id; } }
                    if (sid == null || (!p.kind.equals("breeder") && !p.kind.equals("whale") && rnd.nextBoolean())) sid = new ArrayList<>(data.stallions.keySet()).get(rnd.nextInt(data.stallions.size()));
                    Ranch.Res r = ranch.breed(p.uuid, h.id, sid, true, now);
                    if (r.ok) { count("breed"); p.bred++; }
                }
            }
        }
        // 幼駒を迎える(お金が貯まったら)
        if (data.horsesOf(p.uuid).size() < p.cap && eco.balance(p.uuid) >= 1500) if (buyFoal(p, false) != null) count("buyFoal");
        // 一口に出す(未出走の馬)
        if (p.kind.equals("breeder") || p.kind.equals("whale") || (p.kind.equals("grinder") && rnd.nextDouble() < 0.1)) {
            for (Horse h : data.horsesOf(p.uuid)) {
                if (data.club.eligible(h, p.uuid, now) != null) continue;
                if (h.ageYears(now, Training.CFG.yearMs) < 1.6) continue;
                if (rnd.nextDouble() < 0.3 && data.club.openCountOf(p.uuid) < 2) {
                    int total = 20; long price = Math.max(TradeSettings.l("club.minPrice"), 150);
                    Club.Res r = data.club.offer(p.uuid, p.name, h.id, total, price, 4, 12, rnd.nextBoolean(), now);
                    if (r.ok) { clubOffers++; count("clubOffer"); p.offers++; }
                }
            }
        }
    }

    void betAsPlayer(Player p) {
        for (RaceInstance i : sch.all()) {
            if (!sch.bettingOpen(i, now)) continue;
            RaceFactory.Prepared pr = sch.prepared(i.id); if (pr == null) continue;
            long stake = 100 * (1 + rnd.nextInt(3));
            if (eco.balance(p.uuid) < stake + 500) return;
            int fav = favIndex(pr);
            Entrant mine = null;
            for (Entrant e : pr.field) if (e.ownerName.equals(p.name)) mine = e;
            int number = mine != null ? mine.number : pr.field.get(fav).number;
            String err = sch.buy(i.id, p.uuid, p.name, BetType.WIN, new int[]{number}, stake, now);
            if (err == null) { p.spentBets += stake; track("player-" + (mine != null ? "own" : "fav"), stake); pending(i.id, "player-" + (mine != null ? "own" : "fav"), stake, p.uuid); count("playerBet"); }
            return;
        }
    }

    // ------------------------------------------------------------------ 視聴者
    static int favIndex(RaceFactory.Prepared pr) {
        double[] odds = pr.pool.winOdds(); int b = 0;
        for (int k = 1; k < odds.length; k++) if (odds[k] < odds[b]) b = k;
        return b;
    }

    void track(String strat, long stake) { long[] a = byStrategy.computeIfAbsent(strat, k -> new long[3]); a[0] += stake; a[2]++; }
    void pending(String inst, String strat, long stake, String uuid) { pendingTickets.computeIfAbsent(inst, k -> new ArrayList<>()).add(new Object[]{strat, stake, uuid}); }

    void viewerVisit(Viewer v) {
        v.visits++;
        viewers.accrue(v.uuid, now);
        long bal = eco.balance(v.uuid);
        if (bal < 300) { v.brokeVisits++; v.everBroke = true; }
        v.minBalance = Math.min(v.minBalance, bal);
        v.sessionEnd = now + (long) ((10 + rnd.nextDouble() * 35) * 60_000L);
        v.nextAct = now;
    }

    void viewerAct(Viewer v) {
        long bal = eco.balance(v.uuid);
        // 一口馬主(たまに)
        if (rnd.nextDouble() < 0.08) {
            for (Club.Offer o : data.club.list(Club.State.OPEN)) {
                if (o.available() <= 0 || o.pricePerShare * 2 > bal / 3) continue;
                int n = 1 + rnd.nextInt(Math.min(3, o.available()));
                Club.Res r = data.club.buy(eco, o.id, v.uuid, v.name, n, now);
                if (r.ok) { v.clubSpent += o.pricePerShare * n; clubShares += n; count("clubBuy"); }
                break;
            }
        }
        // 馬券
        List<RaceInstance> open = new ArrayList<>();
        for (RaceInstance i : sch.all()) if (sch.bettingOpen(i, now) && sch.prepared(i.id) != null) open.add(i);
        if (open.isEmpty()) return;
        RaceInstance i = open.get(rnd.nextInt(open.size()));
        RaceFactory.Prepared pr = sch.prepared(i.id);
        bal = eco.balance(v.uuid);
        if (bal < 200) return;
        long maxBet = TradeSettings.l("viewer.maxBet");
        double frac = v.kind.equals("whale") ? 0.15 : 0.03 + rnd.nextDouble() * 0.04;
        long stake = Math.max(100, Math.min(maxBet, (long) (bal * frac) / 100 * 100));
        if (stake > bal) return;
        double[] odds = pr.pool.winOdds();
        int n = pr.field.size(), pickIdx; BetType type = BetType.WIN;
        switch (v.kind) {
            case "long": { List<Integer> idx = new ArrayList<>(); for (int k = 0; k < n; k++) if (odds[k] >= 12) idx.add(k); pickIdx = idx.isEmpty() ? favIndex(pr) : idx.get(rnd.nextInt(idx.size())); break; }
            case "random": pickIdx = rnd.nextInt(n); if (rnd.nextDouble() < 0.4) type = BetType.PLACE; break;
            case "form": pickIdx = formPick(pr); break;
            default: pickIdx = favIndex(pr); if (v.kind.equals("fav") && rnd.nextDouble() < 0.5) type = BetType.PLACE;
        }
        int number = pr.field.get(pickIdx).number;
        String strat = "viewer-" + v.kind + (type == BetType.PLACE ? "-複勝" : "-単勝");
        String err = sch.buy(i.id, v.uuid, v.name, type, new int[]{number}, stake, now);
        if (err == null) { v.spent += stake; v.tickets++; track(strat, stake); pending(i.id, strat, stake, v.uuid); count("viewerBet"); }
        // 賭けたら少し待つ
        v.nextAct = now + (long) ((1 + rnd.nextDouble() * 4) * 60_000L);
    }

    /** 公開されている過去成績だけで選ぶ(能力は見えない): 直近着順の平均が良い馬。 */
    /** 出馬表の「見立て」(今日の条件での成績・近走の調子)だけを手がかりに選ぶ視聴者の作戦。 */
    @SuppressWarnings("unchecked")
    int formPick(RaceFactory.Prepared pr) {
        double best = -1; int bi = favIndex(pr);
        for (int k = 0; k < pr.field.size(); k++) {
            Map<String, Object> pf = com.keiba.web.RaceInfo.profile(data.records.horseResults(pr.field.get(k).id, 40), pr.def);
            int runs = Json.i(pf, "runs", 0); if (runs < 2) continue;
            int cr = Json.i(pf, "condRuns", 0), sr = Json.i(pf, "surfaceRuns", 0);
            double s = cr > 0 ? (Json.i(pf, "condTop3", 0) + 0.3 * Json.i(pf, "condWins", 0)) / cr : sr > 0 ? 0.6 * Json.i(pf, "surfaceTop3", 0) / sr : 0.25 * Json.i(pf, "top3", 0) / runs;
            String tr = Json.str(pf, "trend", ""); if (tr.equals("上昇")) s += 0.15; else if (tr.equals("下降")) s -= 0.15;
            if (s > best) { best = s; bi = k; }
        }
        return bi;
    }

    // ------------------------------------------------------------------ レース結果の集計
    void onSettled(RaceInstance inst, RaceFactory.Prepared p) {
        RaceRec r = new RaceRec();
        r.venue = inst.venueId; r.race = p.def.name; r.grade = p.def.grade.name(); r.field = p.field.size();
        for (Entrant e : p.field) {
            Horse h = data.raw(e.id) == null ? null : data.horse(e.id);
            if (h == null) r.com++; else if (CpuOwner.isCpu(h.ownerUuid)) r.cpu++; else r.user++;
        }
        int win = p.result.horseAtRank(1);
        double[] odds = p.pool.winOdds();
        int fav = favIndex(p);
        r.favWon = win == fav; r.favOdds = odds[fav]; r.winOdds = odds[win];
        Entrant we = p.field.get(win); Horse wh = data.raw(we.id) == null ? null : data.horse(we.id);
        for (int k = 0; k < p.result.order.length; k++) {
            Entrant ee = p.field.get(p.result.order[k]); Horse hh = data.raw(ee.id) == null ? null : data.horse(ee.id);
            if (hh != null && !CpuOwner.isCpu(hh.ownerUuid)) { double[] uo = userOrigin.computeIfAbsent(hh.sireId.isEmpty() ? "入門の幼駒" : "配合で生まれた馬", g -> new double[4]); uo[0]++; uo[1] += (k + 0.5) / p.field.size(); if (k == 0) uo[2]++; if (k < 3) uo[3]++;
                double[] ug = userGrade.computeIfAbsent(p.def.grade.name(), g -> new double[4]); ug[0]++; ug[1] += (k + 0.5) / p.field.size(); if (k == 0) ug[2]++; if (k < 3) ug[3]++; userRuns++; userRankPct += (k + 0.5) / p.field.size(); if (k < 3) userTop3++; if (k < p.field.size() / 2) userUpperHalf++; }
        }
        r.userWins = wh != null && !CpuOwner.isCpu(wh.ownerUuid) ? 1 : 0;
        r.startMs = raceStart.getOrDefault(inst.id, 0L); r.endMs = now;
        List<Betting.Ticket> ts = sch.ticketsOf(inst.id); r.nTickets = ts.size();
        long total = 0; for (Betting.Ticket t : ts) total += t.amount;
        r.pool = total;
        // 作戦別の払戻
        Map<String, Betting.Ticket> byId = new HashMap<>();
        List<Object[]> pend = pendingTickets.remove(inst.id);
        if (pend != null) {
            for (Object[] pt : pend) {
                String strat = (String) pt[0]; long stake = (Long) pt[1]; String uuid = (String) pt[2];
                long pay = 0;
                for (Betting.Ticket t : ts) if (t.playerId.equals(uuid) && t.amount == stake && t.settled) { pay = Math.max(pay, t.payout); }
                byStrategy.get(strat)[1] += pay;
                for (Viewer v : vws) if (v.uuid.equals(uuid)) v.won += pay;
                for (Player pl : players) if (pl.uuid.equals(uuid)) pl.wonBets += pay;
            }
        }
        double[] g = gradeStat.computeIfAbsent(r.grade, k -> new double[5]);
        g[0]++; if (r.favWon) g[1]++; g[2] += r.favOdds; if (r.winOdds >= 10) g[3]++; if (r.favOdds < 1.5) g[4]++;
        races.add(r);
    }

    // ------------------------------------------------------------------ 進行
    // ---- 営業時間モード: -Dsim.ops=19-2 ならその時間だけサーバーが動き、それ以外は止まっている(時計だけが進む)
    static final String OPS = System.getProperty("sim.ops", "");
    static final int OPEN_H = OPS.isEmpty() ? 0 : Integer.parseInt(OPS.split("-")[0]), CLOSE_H = OPS.isEmpty() ? 0 : Integer.parseInt(OPS.split("-")[1]);
    static boolean isOpen(long ms) {
        if (OPS.isEmpty()) return true;
        int h = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.of("Asia/Tokyo")).getHour();
        return OPEN_H <= CLOSE_H ? (h >= OPEN_H && h < CLOSE_H) : (h >= OPEN_H || h < CLOSE_H);
    }
    static long nextOpen(long ms) { long t = ms; while (!isOpen(t)) t += 60_000L; return t - t % 60_000L; }
    final List<String> daily = new ArrayList<>();
    int sessionNo = 0, racesAtOpen = 0; long openedAt = 0;
    void sessionClose() {
        long uh = 0, deceased = 0, retired = 0, foals = 0, runners = 0; double ageSum = 0; long balSum = 0, wins = 0, runs = 0;
        for (Player p : players) {
            balSum += eco.balance(p.uuid);
            for (Horse h : data.horsesOf(p.uuid)) { uh++; if (h.deceased) deceased++; else if (h.retired) retired++; double a = h.ageYears(now, Training.CFG.yearMs); ageSum += a; if (a < 2.0) foals++; else if (!h.retired) runners++; wins += h.wins; runs += h.runs; }
        }
        daily.add(String.format("営業%d回目(終了時): この営業のレース %d / 累計 %d レース / ユーザー馬 %d頭(平均年齢 %.1f歳・幼駒 %d・現役 %d・引退 %d・死亡 %d) / 出走 %d 勝 %d / プレイヤー合計G %d",
                sessionNo, races.size() - racesAtOpen, races.size(), uh, uh == 0 ? 0 : ageSum / uh, foals, runners, retired, deceased, runs, wins, balSum));
        System.out.println(daily.get(daily.size() - 1));
    }

    void run() throws Exception {
        long end = START + hours * 3600_000L, lastLife = 0, lastHour = START, lastQ = 0;
        long wall0 = System.currentTimeMillis();
        sch.tick(now);
        boolean inSession = false;
        while (now < end) {
            now += STEP;
            if (!OPS.isEmpty()) {
                if (!isOpen(now)) {
                    if (inSession) { sessionClose(); inSession = false; }
                    now = Math.min(end, nextOpen(now)); if (now >= end) break;   // サーバー停止中: 時計だけが進む
                }
                if (!inSession) { inSession = true; sessionNo++; racesAtOpen = races.size(); openedAt = now; lastLife = 0; }
            }
            sch.tick(now);
            hub.tick(now);
            try { synchronized (ranch) { autos.tick(now); } } catch (RuntimeException e) { e.printStackTrace(); }
            if (now - lastLife > 10_000) { lastLife = now; synchronized (ranch) { foalsBorn += ranch.deliverDue(now).size(); Life.sweep(data, now, Training.CFG.yearMs, null); } }
            // プレイヤー
            for (Player p : players) {
                if (now >= p.nextAct && now >= p.sessionEnd && p.sessionEnd != -1) {
                    // 次のセッション開始(夜ほど来やすい)
                    if (rnd.nextDouble() < hourWeight(now) / 1.2 * p.sessionsPerDay / 24.0 / 60.0) { p.sessionEnd = now + (long) ((15 + rnd.nextDouble() * 40) * 60_000L); p.nextAct = now; }
                    else p.nextAct = now + 60_000L;
                }
                if (now < p.sessionEnd && now >= p.nextAct) { playerSession(p); p.nextAct = now + (long) ((3 + rnd.nextDouble() * 5) * 60_000L); }
            }
            // 視聴者
            for (Viewer v : vws) {
                if (now >= v.nextVisit && now >= v.sessionEnd) {
                    if (rnd.nextDouble() < hourWeight(now) / 1.2 * v.visitsPerDay / 24.0 / 60.0) { viewerVisit(v); v.nextVisit = now + 20 * 60_000L; } else v.nextVisit = now + 60_000L;
                }
                if (now < v.sessionEnd && now >= v.nextAct) viewerAct(v);
            }
            // 受付キューの様子(1分ごと)
            if (now - lastQ >= 60_000L) {
                lastQ = now;
                for (RaceInstance i : sch.all()) if (i.state == RaceInstance.State.REGISTRATION) {
                    RaceDef d = data.races.get(i.raceId); if (d == null) continue;
                    queueSamples++; queueEntrySum += i.entries.size(); queueMax = Math.max(queueMax, i.entries.size());
                    if (i.entries.size() > d.maxField) queueOver++;
                }
            }
            if (now - lastHour >= 3600_000L) { lastHour = now; hourly.add(snapshot()); System.out.println(hourly.get(hourly.size() - 1)); }
        }
        System.out.println("実時間 " + (System.currentTimeMillis() - wall0) / 1000 + " 秒");
    }

    String snapshot() {
        long vsum = 0, psum = 0; int broke = 0;
        for (Viewer v : vws) { long b = eco.balance(v.uuid); vsum += b; if (b < 300) broke++; }
        for (Player p : players) psum += eco.balance(p.uuid);
        long h = (now - START) / 3600_000L;
        int active = 0; for (Viewer v : vws) if (now < v.sessionEnd) active++;
        return String.format("t=%3dh  レース済み=%d  視聴者の合計G=%d(破産%d人)  プレイヤー合計G=%d  オンライン視聴者=%d", h, races.size(), vsum, broke, psum, active);
    }

    // ------------------------------------------------------------------ レポート
    void report(Path out) throws Exception {
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(out))) {
            w.println("# プレイテスト結果(仮想 " + hours + " 時間 / 視聴者 " + vws.size() + " / プレイヤー " + players.size() + ")\n");
            w.println("## 1. レースの回り方");
            Map<String, List<RaceRec>> byV = new TreeMap<>();
            for (RaceRec r : races) byV.computeIfAbsent(r.venue, k -> new ArrayList<>()).add(r);
            for (Map.Entry<String, List<RaceRec>> e : byV.entrySet()) {
                List<RaceRec> l = e.getValue(); List<Long> st = startsByVenue.getOrDefault(e.getKey(), List.of());
                double gap = 0; int gn = 0; for (int k = 1; k < st.size(); k++) { gap += (st.get(k) - st.get(k - 1)) / 60000.0; gn++; }
                double fieldAvg = l.stream().mapToInt(r -> r.field).average().orElse(0);
                w.printf("- %s: %d レース / 発走間隔 平均 %.1f 分 / 平均頭数 %.1f / ユーザー馬 %.2f頭・CPU馬主馬 %.2f頭・COM馬 %.2f頭(1レースあたり)%n", e.getKey(), l.size(), gn == 0 ? 0 : gap / gn, fieldAvg,
                        l.stream().mapToInt(r -> r.user).average().orElse(0), l.stream().mapToInt(r -> r.cpu).average().orElse(0), l.stream().mapToInt(r -> r.com).average().orElse(0));
            }
            long withUser = races.stream().filter(r -> r.user > 0).count();
            w.printf("- ユーザー馬が1頭以上出たレース: %d / %d (%.0f%%)%n", withUser, races.size(), races.isEmpty() ? 0 : 100.0 * withUser / races.size());
            long uwin = races.stream().mapToInt(r -> r.userWins).sum();
            double uhorses = races.stream().mapToInt(r -> r.user).sum();
            w.printf("- ユーザー馬の勝率: %.1f%% (出走延べ %.0f 頭)%n", uhorses == 0 ? 0 : 100.0 * uwin / uhorses, uhorses);
            w.printf("- ユーザー馬: 平均着順位置 %.0f%% (0%%=1着・100%%=最下位) / 3着以内 %.1f%% / 上位半分 %.1f%%%n", userRuns == 0 ? 0 : 100.0 * userRankPct / userRuns, userRuns == 0 ? 0 : 100.0 * userTop3 / userRuns, userRuns == 0 ? 0 : 100.0 * userUpperHalf / userRuns);
            for (var ge : userOrigin.entrySet()) { double[] u = ge.getValue(); w.printf("  - ユーザー馬(%s): 出走 %.0f / 平均着順位置 %.0f%% / 勝率 %.1f%% / 3着以内 %.1f%%%n", ge.getKey(), u[0], 100 * u[1] / u[0], 100 * u[2] / u[0], 100 * u[3] / u[0]); }
            for (var ge : userGrade.entrySet()) { double[] u = ge.getValue(); w.printf("  - ユーザー馬 %s: 出走 %.0f / 平均着順位置 %.0f%% / 勝率 %.1f%% / 3着以内 %.1f%%%n", ge.getKey(), u[0], 100 * u[1] / u[0], 100 * u[2] / u[0], 100 * u[3] / u[0]); }
            w.printf("- 1番人気の勝率: %.1f%%  / 勝ち馬の単勝オッズ(中央値) %.1f 倍%n", races.isEmpty() ? 0 : 100.0 * races.stream().filter(r -> r.favWon).count() / races.size(), median(races.stream().mapToDouble(r -> r.winOdds).toArray()));
            w.printf("- 受付キュー: 平均登録 %.1f頭 / 最大 %d頭 / 定員超過で抽選になった受付 %.1f%% / 抽選漏れ通知 %d 件%n", queueSamples == 0 ? 0 : (double) queueEntrySum / queueSamples, queueMax, queueSamples == 0 ? 0 : 100.0 * queueOver / queueSamples, lotteryNotices);
            w.println("\n### グレード別の読みやすさ(1番人気の勝率・荒れ・鉄板)");
            for (Map.Entry<String, double[]> e : gradeStat.entrySet()) { double[] g = e.getValue(); w.printf("- %s: %d レース / 1番人気の勝率 %.0f%% / 1番人気の平均オッズ %.1f倍 / 勝ち馬が10倍以上(荒れ) %.0f%% / 1番人気1.5倍未満(鉄板) %.0f%%%n", e.getKey(), (int) g[0], 100 * g[1] / g[0], g[2] / g[0], 100 * g[3] / g[0], 100 * g[4] / g[0]); }
            w.println("\n## 2. 視聴者の盛り上がり");
            long bets = vws.stream().mapToLong(v -> v.tickets).sum(), spent = vws.stream().mapToLong(v -> v.spent).sum(), won = vws.stream().mapToLong(v -> v.won).sum();
            w.printf("- 総来訪 %d 回 / 馬券 %d 枚 / 賭け金 %d G / 払戻 %d G (回収率 %.1f%%)%n", vws.stream().mapToInt(v -> v.visits).sum(), bets, spent, won, spent == 0 ? 0 : 100.0 * won / spent);
            w.printf("- 破産(残高300G未満)を経験した視聴者: %d / %d 人%n", vws.stream().filter(v -> v.everBroke).count(), vws.size());
            long[] bal = vws.stream().mapToLong(v -> eco.balance(v.uuid)).sorted().toArray();
            if (bal.length > 0) w.printf("- 最終残高: 最小 %d / 中央値 %d / 最大 %d (初期 %d)%n", bal[0], bal[bal.length / 2], bal[bal.length - 1], TradeSettings.l("viewer.startG"));
            w.printf("- 1レースあたり 平均 %.1f 枚・賭け金プール 平均 %.0f G%n", races.stream().mapToInt(r -> r.nTickets).average().orElse(0), races.stream().mapToLong(r -> r.pool).average().orElse(0));
            w.println("\n### 作戦別の回収率(賭け金→払戻)");
            for (Map.Entry<String, long[]> e : byStrategy.entrySet()) { long[] a = e.getValue(); w.printf("- %s: %d 枚 / 賭け金 %d / 払戻 %d / 回収率 %.1f%%%n", e.getKey(), a[2], a[0], a[1], a[0] == 0 ? 0 : 100.0 * a[1] / a[0]); }
            w.println("\n### 一口馬主");
            w.printf("- 募集 %d 件 / 視聴者の購入 %d 口%n", clubOffers, clubShares);
            Map<Club.State, Integer> cs = new EnumMap<>(Club.State.class);
            for (Club.State s : Club.State.values()) cs.put(s, data.club.list(s).size());
            w.println("- 状態: " + cs);
            w.println("\n## 3. プレイヤー(オーナー)の成長");
            for (Player p : players) {
                List<Horse> hs = data.horsesOf(p.uuid);
                long runs = hs.stream().mapToLong(h -> h.runs).sum(), wins = hs.stream().mapToLong(h -> h.wins).sum(), earn = hs.stream().mapToLong(h -> h.earnings).sum();
                w.printf("- %s(%s): 残高 %d G / 馬 %d 頭 / 出走 %d 勝 %d / 獲得賞金 %d G / 迎えた幼駒 %d / 種付け %d / 一口募集 %d%n", p.name, p.kind, eco.balance(p.uuid), hs.size(), runs, wins, earn, p.bought, p.bred, p.offers);
            }
            w.println("\n## 4. 行動の回数");
            w.println(actionCount.toString());
            if (!daily.isEmpty()) { w.println("\n## 営業ごとの推移(サーバーは " + OPS + " 時だけ動く)"); for (String s : daily) w.println("- " + s); }
            w.println("\n## 5. 時間ごとの推移");
            for (String s : hourly) w.println("- " + s);
        }
    }

    static double median(double[] a) { if (a.length == 0) return 0; Arrays.sort(a); return a[a.length / 2]; }

    public static void main(String[] args) throws Exception {
        long hours = args.length > 0 ? Long.parseLong(args[0]) : 24;
        int nv = args.length > 1 ? Integer.parseInt(args[1]) : 80, np = args.length > 2 ? Integer.parseInt(args[2]) : 10;
        Path dir = Paths.get(args.length > 3 ? args[3] : "/tmp/claude-0/sim");
        long seed = args.length > 4 ? Long.parseLong(args[4]) : 7;
        Files.createDirectories(dir);
        try (var s = Files.walk(dir)) { s.sorted(Comparator.reverseOrder()).filter(p -> !p.equals(dir)).forEach(p -> p.toFile().delete()); }
        PlaySim sim = new PlaySim(hours, nv, np, dir.resolve("data"), seed);
        sim.run();
        sim.report(dir.resolve("report.md"));
        System.out.println(Files.readString(dir.resolve("report.md")));
    }
}
