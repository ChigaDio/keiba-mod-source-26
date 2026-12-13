package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.RaceInstance.State;
import java.nio.file.Files;
import java.util.*;

/** 世界イベント(地下の悪魔の侵略・賞金大感謝祭・種付け強化週間・餌とアイテムの大特価)の自己テスト。 */
public class WorldEventsTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static long now;

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("WorldEventsTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void passport(Store s, String uuid, int rank) { s.putMap(Store.NS_BLACK, uuid, Json.map("ever", true, "rank", rank)); }

    static Horse horse(GameData data, String id, String owner, String name, long seed) {
        Horse h = StarterHorses.foal(seed, seed % 2 == 0 ? Sex.COLT : Sex.FILLY, now - Math.round(3.0 * Training.CFG.yearMs), id, data.skills);
        h.ownerUuid = owner; h.ownerName = name; h.name = "馬" + id; h.fatigue = 0;
        data.saveHorse(h);
        return h;
    }

    @SuppressWarnings("unchecked")
    static void run() throws Exception {
        TradeSettings.reset();
        TradeSettings.set("quest.enabled", 0);
        // ---- ニュース文
        for (WorldEvents.Kind k : WorldEvents.Kind.values()) {
            check(WorldNews.startVariants(k) >= 500, k + " の開始ニュースは500通り以上(" + WorldNews.startVariants(k) + ")");
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < WorldNews.startVariants(k); i++) seen.add(WorldNews.startAt(k, i));
            check(seen.size() == WorldNews.startVariants(k), k + " の開始ニュースは全部ちがう文(" + seen.size() + ")");
            check(WorldNews.start(k, 5).contains(k.label) && WorldNews.end(k, 5).contains(k.label), k + " のニュースに名前が入る");
        }
        check(WorldNews.startVariantsTotal() >= 2000, "全種類で2000通り以上");

        Store store = new JsonFileStore(Files.createTempDirectory("keiba-world"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        WorldEvents w = data.world;
        TradeSettings.set("world.auto.perDay", 0);
        now = 10_000_000_000L;
        check(w.activeKind(now) == null && w.currentSeq(now) == 0, "最初はイベントなし");
        check(w.invaderSlots(null, null, now, new Rng(1)) == 0 && w.prizeMult(null, null, now) == 1.0 && w.discountPct(now) == 0 && w.breedBonus(now)[0] == 0, "開催中でなければ、何も効かない");

        // ---- 開催・長さ(1時間〜1時間半)・重ならない
        Set<Integer> durs = new TreeSet<>();
        for (int i = 0; i < 60; i++) durs.add(WorldEvents.randomDurMin(new Random(i)));
        check(durs.stream().allMatch(d -> d >= 60 && d <= 90) && durs.size() > 10, "長さは60〜90分でばらける(" + durs.size() + "種)");
        WorldEvents.Res r = w.start(WorldEvents.Kind.PRIZE_FEST, "", "管理者", "admin", 0, now);
        check(r.ok && w.activeKind(now) == WorldEvents.Kind.PRIZE_FEST && w.currentSeq(now) == 1, "即時開催できる: " + r.message);
        Map<String, Object> v = w.view(now);
        long rem = Json.l(Json.obj(v, "active"), "remainingMs", 0);
        check(rem >= 60 * 60_000L && rem <= 90 * 60_000L, "残り時間は60〜90分(" + rem / 60000 + "分)");
        check(!w.start(WorldEvents.Kind.INVASION, "", "管理者", "admin", 0, now).ok, "開催中はもう1つ開けない");
        check(w.prizeMult(raceInst("x1", "r1"), raceDef(false), now) >= 2.0, "賞金大感謝祭は賞金に倍率");
        check(data.news.list(5).stream().anyMatch(o -> String.valueOf(((Map<?, ?>) o).get("text")).contains("賞金大感謝祭")), "開始のニュースが出る");
        check(w.stop(now + 1000) && w.activeKind(now + 1000) == null, "管理者が中止できる");
        check(data.news.list(5).stream().anyMatch(o -> String.valueOf(((Map<?, ?>) o).get("text")).contains("終了") || String.valueOf(((Map<?, ?>) o).get("text")).contains("閉幕") || String.valueOf(((Map<?, ?>) o).get("text")).contains("ご報告") || String.valueOf(((Map<?, ?>) o).get("text")).contains("ひと段落")), "終了のニュースが出る");

        // ---- 時間が来ると終わる
        now += 10_000;
        w.start(WorldEvents.Kind.FEED_SALE, "", "管理者", "admin", 75, now);
        check(w.discountPct(now + 60_000) == TradeSettings.get("world.feed.discount"), "大特価の値引きが効く");
        w.tick(now + 75 * 60_000L + 1);
        check(w.activeKind(now + 75 * 60_000L + 1) == null && w.discountPct(now + 75 * 60_000L + 1) == 0, "75分で終わる");
        now += 80 * 60_000L;
        long full = Ranch.feedPrice("minecraft:carrot");
        long real = System.currentTimeMillis();
        w.start(WorldEvents.Kind.FEED_SALE, "", "管理者", "admin", 60, real);
        long cut = Ranch.feedPrice("minecraft:carrot");
        check(cut < full || full == 0, "大特価の間は、餌屋の値段が下がる(" + full + "→" + cut + ")");
        w.stop(real + 1000);
        check(Ranch.feedPrice("minecraft:carrot") == full, "終わると元の値段");

        // ---- 種付け強化週間
        w.start(WorldEvents.Kind.BREEDING_BOOM, "", "管理者", "admin", 60, now);
        double[] bb = w.breedBonus(now + 1000);
        check(bb[0] > 0 && bb[1] > 0, "受胎率と配合の運が上がる");
        w.stop(now + 2000);

        // ---- 予約(予告ニュース→時刻が来ると自動で始まる)
        now += 5_000_000L;
        check(!w.reserve(WorldEvents.Kind.INVASION, now - 1, 0, "管理者", now).ok, "過去の時刻は予約できない");
        check(w.reserve(WorldEvents.Kind.INVASION, now + 3_600_000L, 70, "管理者", now).ok, "予約できる");
        check(w.view(now).get("next") != null, "次の予約がバナーに出る");
        w.tick(now + 3_000_000L);
        check(data.news.list(8).stream().anyMatch(o -> String.valueOf(((Map<?, ?>) o).get("text")).contains("開催します")), "約10分前に予告のニュース");
        check(w.activeKind(now + 3_000_000L) == null, "時刻の前には始まらない");
        w.tick(now + 3_600_000L + 1000);
        check(w.activeKind(now + 3_600_000L + 2000) == WorldEvents.Kind.INVASION, "時刻が来ると予約のイベントが始まる");
        check(w.view(now + 3_600_000L + 2000).get("next") == null, "予約は消える");
        w.stop(now + 3_600_000L + 3000);
        List<Object> rs = new ArrayList<>(); w.reserve(WorldEvents.Kind.PRIZE_FEST, now + 9_000_000L, 0, "管理者", now);
        String rid = Json.str((Map<String, Object>) ((List<?>) w.adminView(now).get("reserved")).get(0), "id", "");
        check(w.cancel(rid) && ((List<?>) w.adminView(now).get("reserved")).isEmpty(), "予約を取り消せる");

        // ---- 闇開催人(お金を払って侵略を開く)
        now += 10_000_000L; w.tick(now);
        passport(store, "p1", 1); passport(store, "p2", 1);
        eco.deposit("p1", 1_000_000_000L);
        check(!w.host(eco, "p1", "P1", now).ok, "闇開催人が来ていないと頼めない");
        RaceDef ugd = Underground.races().get(0);
        RaceInstance ugi = new RaceInstance(); ugi.id = "ugi1"; ugi.raceId = ugd.id; ugi.venueId = Underground.VENUE_ID;
        data.ugEvents.start(UgEvents.Kind.ORGANIZER, ugi, now);
        Map<String, Object> hv = data.ugEvents.view(null, "p1", now);
        check(hv != null && Json.str(Json.obj(hv, "active"), "kind", "").equals("ORGANIZER") && Json.b(Json.obj(Json.obj(hv, "active"), "host"), "can", false), "画面に「頼める」と出る");
        check(!w.host(eco, "nobody", "N", now).ok, "裏パスポートが無い人は頼めない");
        long b0 = eco.balance("p1");
        WorldEvents.Res hr = w.host(eco, "p1", "P1", now);
        check(hr.ok && eco.balance("p1") == b0 - WorldEvents.hostFee("p1") && w.activeKind(now) == WorldEvents.Kind.INVASION, "払うと侵略がいますぐ始まる: " + hr.message);
        check("player".equals(Json.str(Json.obj(w.view(now), "active"), "mode", "")), "プレイヤーが開催したと分かる");
        check(!w.host(eco, "p1", "P1", now).ok, "開催中は頼めない");
        w.stop(now + 1000);
        data.ugEvents.endNow(now + 1500);
        TradeSettings.set("world.host.dailyLimit", 1);   // 標準は営業1回につき3回まで。ここでは1回に絞って確かめる
        data.ugEvents.start(UgEvents.Kind.ORGANIZER, ugi, now + 2000);
        check(!w.host(eco, "p1", "P1", now + 2000).ok, "同じ人は1日1回");
        eco.deposit("p2", 1L);
        WorldEvents.Res poor = w.host(eco, "p2", "P2", now + 2000);
        check(!poor.ok && w.activeKind(now + 2000) == null, "お金が足りない人は頼めない");
        eco.deposit("p2", 1_000_000_000L);
        check(w.host(eco, "p2", "P2", now + 2000).ok, "別の人は頼める");
        w.stop(now + 3000);
        data.ugEvents.endNow(now + 3500);
        data.ugEvents.start(UgEvents.Kind.ORGANIZER, ugi, now + 4000);
        check(!w.host(eco, "p1", "P1", now + 4000).ok, "同じ日は何度でも頼めない");
        long nextDay = now + 26L * 3_600_000L;
        data.ugEvents.endNow(nextDay - 10); data.ugEvents.start(UgEvents.Kind.ORGANIZER, ugi, nextDay);
        check(w.host(eco, "p1", "P1", nextDay).ok, "日付が変われば、また頼める");
        w.stop(nextDay + 1000);

        // ---- 侵略: 馬券の対象外・賞金倍率・抽選の優先(定員4: ユーザー3頭+CPU3頭)
        TradeSettings.set("world.inv.chance", 100); TradeSettings.set("world.inv.min", 2); TradeSettings.set("world.inv.max", 3);
        Store st2 = new JsonFileStore(Files.createTempDirectory("keiba-world2"));
        GameData d2 = new GameData(st2); d2.load();
        Venue v2 = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
        v2.rotation = new ArrayList<>(DefaultRaces.defaultRotation(v2.type, d2.racesList()).subList(0, 1)); d2.saveVenue(v2);
        for (String id : v2.rotation) { RaceDef rd = d2.races.get(id); rd.ageRule = AgeRule.THREE_UP; rd.sexRule = RaceDef.SexRule.ALL; rd.minWins = 0; rd.maxWins = -1; rd.minEarnings = 0; rd.requiredTitles.clear(); rd.requiredWins.clear(); rd.debutOnly = false; rd.entryFee = 50; rd.maxField = 8; rd.minField = 5; d2.saveRace(rd); }
        Economy e2 = new Economy(st2);
        Scheduler s2 = new Scheduler(d2, e2); s2.forecastSims = 30; s2.runWithoutPlayers = true;
        long t = System.currentTimeMillis(); now = t; s2.load(t); s2.tick(t);
        d2.world.start(WorldEvents.Kind.INVASION, "", "管理者", "admin", 90, t);
        RaceInstance target = null;
        for (RaceInstance i : s2.activeOf("tokyo")) if (i.state == State.REGISTRATION && i.slotId.isEmpty() && (target == null || i.seq < target.seq)) target = i;
        for (int i = 0; i < 6; i++) { Horse h = horse(d2, "u" + i, "p" + i, "P" + i, 100 + i); e2.setBalance("p" + i, 1000); check(s2.register(target.id, "p" + i, "P" + i, h, Style.SENKO, t) == null, "ユーザー馬を登録"); }
        for (int i = 0; i < 3; i++) { Horse h = horse(d2, "c" + i, CpuOwner.PREFIX + "x" + i, "CPU" + i, 200 + i); e2.setBalance(h.ownerUuid, 1000); s2.register(target.id, h.ownerUuid, "CPU" + i, h, Style.SENKO, t); }
        for (int i = 0; i < 200 && target.state == State.REGISTRATION; i++) { t += 5000; s2.tick(t); }
        check(target.state.ordinal() >= State.PREP.ordinal(), "締切を過ぎて確定");
        int userIn = 0, cpuIn = 0; for (RaceInstance.Entry e : target.entries) if (!e.com) { if (CpuOwner.isCpu(e.ownerUuid)) cpuIn++; else userIn++; }
        int inv = 0; for (Entrant e : target.entrants) if (e.invader) inv++;
        check(inv >= 1 && inv <= 3 && inv == target.invaders, "侵略馬は1〜3頭(" + inv + ")");
        check(userIn == 6 && cpuIn == 0 && target.entrants.size() <= 8 && inv == 2, "ユーザー6頭が先、CPU馬は抽選漏れ、侵略馬は定員の残り2頭に入る(U" + userIn + " C" + cpuIn + " 侵略" + inv + " 計" + target.entrants.size() + ")");
        int m = target.entrants.size() - inv;
        boolean tail = true; for (Entrant e : target.entrants) if (e.invader != (e.number > m)) tail = false;
        check(tail, "侵略馬は、いちばん後ろの馬番");
        { boolean pure = true; int cnt = 0; // 侵略馬の能力は、そのレースのクラスに合わせず、地下のダミー馬の能力そのまま(標準の倍率1.0)
          for (Entrant e : target.entrants) if (e.invader) { cnt++; DummyHorse dh = d2.dummies.get(e.id.startsWith("dmy:") ? e.id.substring(4) : e.id);
              if (dh == null) { pure = false; continue; } for (int i = 0; i < 5; i++) if (e.stats.get(i) != dh.stats.get(i)) pure = false; }
          check(cnt > 0 && pure, "侵略馬の能力は、地下のダミー馬の純粋な能力のまま"); }
        RaceFactory.Prepared pp = s2.prepared(target.id);
        check(pp != null && pp.pool.betSize == m && target.betFieldSize() == m, "馬券の対象は侵略馬を除いた頭数(" + (pp == null ? -1 : pp.pool.betSize) + ")");
        check(target.prizeMult == TradeSettings.get("world.inv.prizeMult") && !target.eventLabel.isEmpty(), "賞金の倍率が記録される(×" + target.prizeMult + ")");
        e2.setBalance("b1", 100_000_000L);
        check(s2.buy(target.id, "b1", "B1", Enums.BetType.WIN, new int[]{m + 1}, Betting.unit(), t) != null, "侵略馬の単勝は買えない");
        check(s2.buy(target.id, "b1", "B1", Enums.BetType.WIDE, new int[]{1, m + 1}, Betting.unit(), t) != null, "侵略馬を含むワイドも買えない");
        check(s2.buy(target.id, "b1", "B1", Enums.BetType.WIN, new int[]{1}, Betting.unit(), t) == null, "ふつうの馬は買える");
        check(Arrays.stream(pp.pool.winOdds()).limit(m).anyMatch(x -> x > 0), "オッズが出る");

        // 的中判定は、侵略馬を除いた着順(複勝・ワイドも)
        int[] order = {m + 1, 2, m + 2, 1, 3, 4};   // 1着・3着が侵略馬
        int[] bet = Betting.onlyBettable(order, m);
        check(Arrays.equals(bet, new int[]{2, 1, 3, 4}), "侵略馬を除いた着順になる");
        Set<String> wide = Betting.winningKeys(Enums.BetType.WIDE, bet, m);
        check(wide.size() == (m > 7 ? 3 : 3) && wide.contains(Betting.key(Enums.BetType.WIDE, new int[]{1, 2})), "ワイドは侵略馬を除いた上位3頭の組合せ");
        Set<String> place = Betting.winningKeys(Enums.BetType.PLACE, bet, m);
        check(place.contains(Betting.key(Enums.BetType.PLACE, new int[]{2})) && place.contains(Betting.key(Enums.BetType.PLACE, new int[]{1})), "複勝も侵略馬を除いた着順");

        // 最後まで進めて精算(侵略馬が着順に入っても、馬券・賞金の処理が止まらない)
        for (int i = 0; i < 400 && target.state != State.DONE; i++) { t += 5000; s2.tick(t); }
        check(target.state == State.DONE || target.settled, "レースが最後まで進む(" + target.state + ")");
        long prizeSum = 0; for (Horse h : d2.allHorses()) prizeSum += h.earnings;
        RaceDef rd0 = d2.races.get(target.raceId);
        check(prizeSum == 0 || prizeSum >= Math.round(rd0.prize * target.prizeMult * rd0.prizeShare[0]) / 5, "賞金は倍率のぶん増えている(合計 " + prizeSum + ")");
        check(target.finishNumbers.length == target.entrants.size(), "着順に侵略馬も入る");

        // 自動レースには出ない・地下のレースには出ない
        RaceDef autoDef = raceDef(true);
        check(d2.world.invaderSlots(raceInst("auto-x-1", "auto-x"), autoDef, t, new Rng(1)) == 0, "自動レースには侵略馬は出ない");
        check(d2.world.prizeMult(raceInst("auto-x-1", "auto-x"), autoDef, t) == 1.0, "自動レースの賞金は変わらない(侵略中)");
        check(d2.world.invaderSlots(ugi, ugd, t, new Rng(1)) == 0, "地下のレースには出ない");
        check(Integer.valueOf(TradeSettings.i("world.inv.max")) <= 3, "上限は3頭");
        TradeSettings.set("world.inv.max", 3); TradeSettings.set("world.inv.min", 1);
        int mx = 0; for (int i = 0; i < 50; i++) mx = Math.max(mx, d2.world.invaderSlots(raceInst("n" + i, "r"), raceDef(false), t, new Rng(i)));
        check(mx == 3, "最多3頭(" + mx + ")");

        // ---- ヘルプ・API・設定
        List<Object> hs = HelpGuide.sections();
        check(hs.size() >= 10 && hs.stream().allMatch(o -> !Json.list((Map<String, Object>) o, "lines").isEmpty()), "ヘルプは10項目以上で、すべて中身がある");
        check(hs.stream().anyMatch(o -> String.valueOf(((Map<?, ?>) o).get("title")).contains("牧場を建てる")) && hs.stream().anyMatch(o -> String.valueOf(((Map<?, ?>) o).get("title")).contains("世界イベント")), "牧場の建て方・世界イベントの項目がある");
        long tn = System.currentTimeMillis();
        Map<String, Object> av = (Map<String, Object>) com.keiba.web.WorldApi.admin(d2, "GET", new String[]{"world-events"}, null, tn);
        check(Json.list(av, "kinds").size() == 4 && av.get("sample") != null && Json.l(av, "newsVariants", 0) >= 2000, "管理APIの一覧");
        Map<String, Object> wst = (Map<String, Object>) com.keiba.web.WorldApi.admin(d2, "POST", new String[]{"world-events", "stop"}, Json.map(), tn);
        Map<String, Object> wst2 = (Map<String, Object>) com.keiba.web.WorldApi.admin(d2, "POST", new String[]{"world-events", "start"}, Json.map("kind", "BREEDING_BOOM", "durMin", 65), tn);
        check(Json.b(wst2, "ok", false) && Json.str(Json.obj(wst2, "active"), "kind", "").equals("BREEDING_BOOM") && Json.l(Json.obj(wst2, "active"), "durMin", 0) == 65, "管理APIで即時開催(長さ指定)");
        Map<String, Object> wst3 = (Map<String, Object>) com.keiba.web.WorldApi.admin(d2, "POST", new String[]{"world-events", "reserve"}, Json.map("kind", "FEED_SALE", "inMin", 120), tn);
        check(Json.b(wst3, "ok", false) && ((List<?>) wst3.get("reserved")).size() == 1, "管理APIで予約");
        check(com.keiba.web.WorldApi.view(d2, "p1", tn).get("host") == null, "裏パスポートが無い人には闇開催人を見せない");
        { Map<String, Object> bk = new java.util.HashMap<>(); bk.put("ever", true); bk.put("rank", 1); d2.store.putMap(Store.NS_BLACK, "p1", bk); }
        check(com.keiba.web.WorldApi.view(d2, "p1", tn).get("host") != null, "画面用にも闇開催の状態が付く(裏パスポートあり)");
        for (String key : new String[]{"world.enabled", "world.durMin.min", "world.durMin.max", "world.auto.perDay", "world.inv.min", "world.inv.max", "world.inv.chance", "world.inv.power", "world.inv.prizeMult", "world.fest.prizeMult", "world.breed.conc", "world.breed.luck", "world.feed.discount", "world.host.fee", "world.host.dailyLimit", "ug.event.w.organizer"})
            check(TradeSettings.defs().stream().anyMatch(df -> df.key.equals(key)), "管理画面で変えられる設定: " + key);
        TradeSettings.set("world.inv.max", 3);
        TradeSettings.set("world.inv.max", 99);
        check(TradeSettings.i("world.inv.max") <= 3, "侵略馬の上限は3頭までに丸められる");

        System.out.println("(WorldEvents ok)");
    }

    static RaceInstance raceInst(String id, String raceId) { RaceInstance i = new RaceInstance(); i.id = id; i.raceId = raceId; i.venueId = "tokyo"; return i; }

    static RaceDef raceDef(boolean auto) {
        RaceDef d = new RaceDef(); d.id = auto ? "auto-x" : "r1"; d.name = "テスト"; d.maxField = 18; d.minField = 8; d.auto = auto; return d;
    }
}
