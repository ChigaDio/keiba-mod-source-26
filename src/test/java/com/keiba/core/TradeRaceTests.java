package com.keiba.core;

import com.keiba.core.CpuOwner.Cat;
import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.util.*;

/** 売買(売買サイト・セリ)とレースの排他・出走取り消し・引退/区分の変化の自己テスト。 */
public class TradeRaceTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static long now;
    static final long YEAR = Training.CFG.yearMs;

    static Horse horse(GameData data, String id, String owner, long seed, Sex sex, double age) {
        Horse h = StarterHorses.foal(seed, sex, now - Math.round(age * YEAR), id, data.skills);
        h.ownerUuid = owner; h.ownerName = "O-" + owner; h.name = "馬" + id; h.fatigue = 0;
        data.saveHorse(h);
        return h;
    }

    static Scheduler.Hooks hooks(List<String> notes) {
        return new Scheduler.Hooks() {
            public void stateChanged(RaceInstance i, RaceFactory.Prepared p, RaceInstance.State f) {}
            public void settled(RaceInstance i, RaceFactory.Prepared p, Settlement.Report r) {}
            public void notifyPlayer(String id, String m) { notes.add(id + ":" + m); }
        };
    }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("TradeRaceTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        now = System.currentTimeMillis();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-traderace"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.forecastSims = 30; sch.lookAhead = 1;
        List<String> notes = new ArrayList<>();
        sch.hooks = hooks(notes);
        AutoRaces autos = new AutoRaces(data, eco);
        Trade trade = new Trade(data, eco);
        trade.scheduler = sch; trade.autos = autos;
        List<String> chat = new ArrayList<>();
        trade.notifier = (u, m) -> chat.add(u + ":" + m);
        Market market = new Market(data, eco, trade);
        Sales sales = new Sales(data, eco, trade);
        Venue tk = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
        tk.rotation = new ArrayList<>(List.of("shunko_sho", "mile_champ")); data.saveVenue(tk);
        for (String id : tk.rotation) { RaceDef r = data.races.get(id); r.ageRule = AgeRule.THREE_UP; r.minWins = 0; r.maxWins = -1; r.minEarnings = 0; r.requiredTitles.clear(); r.requiredWins.clear(); r.entryFee = 500_000; data.saveRace(r); }
        sch.load(now); sch.tick(now); autos.load(now); autos.tick(now);
        for (String u : new String[]{"s1", "s2", "s3", "s4", "b1"}) eco.setBalance(u, 100_000_000L);
        RaceInstance reg = null;
        for (RaceInstance i : sch.activeOf("tokyo")) if (i.state == RaceInstance.State.REGISTRATION) reg = i;
        check(reg != null, "受付中のレースがある");
        RaceDef regDef = data.races.get(reg.raceId);

        // ---- 売買サイトに出すと、受付中の出走登録は自動で取り消され、登録料が戻る
        Horse h1 = horse(data, "h1", "s1", 301, Sex.COLT, 3.5);
        check(sch.register(reg.id, "s1", "S1", h1, Style.SENKO, now) == null, "レースに登録できる");
        check(eco.balance("s1") == 100_000_000L - 500_000 && !data.horse("h1").registeredRaceId.isEmpty(), "登録料が引かれ、登録の印がつく");
        Ranch.Res lr = market.list("s1", "S1", "h1", 20_000_000L, null, null, 0, now);
        check(lr.ok, "受付中の出走登録がある馬も、売買サイトに出せる: " + lr.message);
        check(reg.entryOf("h1") == null && data.horse("h1").registeredRaceId.isEmpty(), "出走登録は取り消された");
        check(eco.balance("s1") == 100_000_000L, "登録料は返金された");
        check(notes.stream().anyMatch(n -> n.startsWith("s1:") && n.contains("取り消しました")), "持ち主に取り消しを知らせた: " + notes);
        check(data.horse("h1").saleRef.startsWith("market:"), "出品の印がつく");

        // ---- 売買中の馬はレースに出せない(スケジューラ・自動レースとも)
        String why = sch.register(reg.id, "s1", "S1", data.horse("h1"), Style.SENKO, now);
        check(why != null && why.contains("売買") && why.contains("取り下げ"), "売買中の馬は登録できない: " + why);
        RaceInstance au = null; for (RaceInstance i : autos.openInstances()) { au = i; break; }
        check(au != null, "自動レースの受付がある");
        String why2 = autos.register(au.id, "s1", "S1", data.horse("h1"), Style.SENKO, now);
        check(why2 != null && why2.contains("売買"), "売買中の馬は自動レースにも出せない: " + why2);
        check(Eligibility.check(data.horse("h1"), regDef, now, YEAR) != null, "出走資格の判定でも断る(一覧に理由が出る)");

        // ---- 取り下げれば、また出せる
        check(market.cancel(market.openOf("s1").get(0).id, "s1", false, now).ok, "出品を取り下げる");
        check(sch.register(reg.id, "s1", "S1", data.horse("h1"), Style.SENKO, now) == null, "取り下げたあとは登録できる");
        check(sch.cancel(reg.id, "s1", "h1") == null && eco.balance("s1") == 100_000_000L, "受付中なら出走を取り消せる(登録料は戻る)");

        // ---- 出走が確定している(受付が終わった)馬は、売買に出せない。登録はそのまま
        Horse h2 = horse(data, "h2", "s2", 302, Sex.COLT, 3.5);
        check(sch.register(reg.id, "s2", "S2", h2, Style.SENKO, now) == null, "h2を登録");
        RaceInstance.State keep = reg.state;
        reg.state = RaceInstance.State.PREP;
        Ranch.Res l2 = market.list("s2", "S2", "h2", 20_000_000L, null, null, 0, now);
        check(!l2.ok && l2.message.contains("レースが終わるまで"), "出走が確定した馬は出品できない: " + l2.message);
        check(reg.entryOf("h2") != null && data.horse("h2").saleRef.isEmpty(), "断ったときは、登録も馬もそのまま");
        reg.state = keep;

        // ---- 売買が決まる(購入)ときも、レースに出ている馬は買えない
        Horse h3 = horse(data, "h3", "s3", 303, Sex.COLT, 3.5);
        check(market.list("s3", "S3", "h3", 20_000_000L, null, null, 0, now).ok, "h3を出品");
        String mid = market.openOf("s3").get(0).id;
        { Horse t3 = data.horse("h3"); t3.registeredRaceId = "tokyo-x"; data.saveHorse(t3); }   // 何かの手違いでレースの印がついた状態
        Ranch.Res bad = market.buy(mid, "b1", "B1", now);
        check(!bad.ok && bad.message.contains("レースに出ている"), "レースに出ている馬は購入できない: " + bad.message);
        check(eco.balance("b1") == 100_000_000L, "断られたらお金は動かない");
        { Horse t3 = data.horse("h3"); t3.registeredRaceId = ""; data.saveHorse(t3); }
        check(market.buy(mid, "b1", "B1", now).ok && data.horse("h3").ownerUuid.equals("b1"), "レースに出ていなければ購入できる");

        // ---- 自動レースの登録も、受付中なら自動で外れる。締め切り後は出品できない
        Horse h4 = horse(data, "h4", "s4", 304, Sex.FILLY, 3.5);
        RaceDef ad = data.races.get(au.raceId);
        h4.stats = new Stats(450, 450, 450, 450, 450); data.saveHorse(h4);
        String ar = autos.register(au.id, "s4", "S4", h4, Style.SENKO, now);
        if (ar != null) { // 資格が合わない自動レースなら、別のものを探す
            for (RaceInstance i : autos.openInstances()) { ar = autos.register(i.id, "s4", "S4", h4, Style.SENKO, now); if (ar == null) { au = i; break; } }
        }
        check(ar == null && !data.horse("h4").registeredRaceId.isEmpty(), "自動レースに登録できた: " + ar);
        long bal4 = eco.balance("s4");
        Ranch.Res l4 = market.list("s4", "S4", "h4", 20_000_000L, null, null, 0, now);
        check(l4.ok && data.horse("h4").registeredRaceId.isEmpty() && au.entryOf("h4") == null, "自動レースの登録も、受付中なら自動で取り消される: " + l4.message);
        check(eco.balance("s4") >= bal4, "登録料は戻る");
        market.cancel(market.openOf("s4").get(0).id, "s4", false, now);
        check(autos.register(au.id, "s4", "S4", data.horse("h4"), Style.SENKO, now) == null, "もう一度自動レースに登録");
        Ranch.Res l4b = market.list("s4", "S4", "h4", 20_000_000L, null, null, 0, au.closeMs + 1);
        check(!l4b.ok && l4b.message.contains("自動レース"), "締め切りを過ぎた自動レースの馬は出品できない: " + l4b.message);
        check(autos.cancel(au.id, "s4", "h4", now) == null, "(後始末)取り消し");

        // ---- セリ(セール): 出品するとき、受付中の登録は自動で外れる。出走が決まっていれば断る
        SaleVenue sv = racerVenue(); sales.saveVenue(sv);
        check(sales.openNow("racer", 30, now).ok, "競走馬のセールを開く");
        Sales.Event ev = sales.activeAt("racer");
        Horse h5 = horse(data, "h5", "s1", 305, Sex.COLT, 3.5);
        check(sch.register(reg.id, "s1", "S1", h5, Style.SENKO, now) == null, "h5をレースに登録");
        Ranch.Res sl = sales.list(ev.id, "s1", "S1", "h5", 5_000_000L, now);
        check(sl.ok && reg.entryOf("h5") == null && data.horse("h5").saleRef.equals("sale:" + ev.id), "セリに出すと、受付中の出走登録は自動で外れる: " + sl.message);
        check(sch.register(reg.id, "s1", "S1", data.horse("h5"), Style.SENKO, now) != null, "セリに出している馬はレースに出せない");
        Horse h6 = horse(data, "h6", "s2", 306, Sex.COLT, 3.5);
        check(sch.register(reg.id, "s2", "S2", h6, Style.SENKO, now) == null, "h6を登録");
        reg.state = RaceInstance.State.GATE;
        Ranch.Res sl6 = sales.list(ev.id, "s2", "S2", "h6", 5_000_000L, now);
        check(!sl6.ok && sl6.message.contains("レースが終わるまで"), "出走が決まっている馬はセリに出せない: " + sl6.message);
        reg.state = keep;
        // セリの出品も、受付が終わる前なら取り消せる
        check(sales.withdraw(ev.id, "s1", "h5", now).ok && data.horse("h5").saleRef.isEmpty(), "セリの出品は、受付中なら取り下げられる");
        check(sales.list(ev.id, "s1", "S1", "h5", 5_000_000L, now).ok, "もう一度セリに出す");

        // ---- 売買に出した馬が引退した(種牡馬・繁殖牝馬になる)とき
        // 既定: 売買サイトの出品を自動で取り下げる。馬の変化はそのまま処理される
        TradeSettings.set("trade.lifeCancel", 1);
        Horse h7 = horse(data, "h7", "s3", 307, Sex.COLT, 3.5);
        check(market.list("s3", "S3", "h7", 20_000_000L, null, null, 0, now).ok, "h7を出品");
        { Horse rt = data.horse("h7"); Lifecycle.retire(rt); data.saveHorse(rt); }
        market.tick(now + 1000);
        check(data.horse("h7").retired && CpuOwner.catOf(data.horse("h7"), now, YEAR) == Cat.STALLION, "馬の引退(種牡馬入り)はそのまま処理される");
        check(market.openOf("s3").stream().noneMatch(l -> l.horseId.equals("h7")) && data.horse("h7").saleRef.isEmpty(), "出品は自動で取り下げられ、印も外れる");
        check(chat.stream().anyMatch(c -> c.startsWith("s3:") && c.contains("取り下げました")), "持ち主に知らせた");
        // 設定を0にすると、そのまま売買を続ける(区分だけ更新)
        TradeSettings.set("trade.lifeCancel", 0);
        Horse h8 = horse(data, "h8", "s3", 308, Sex.FILLY, 3.5);
        check(market.list("s3", "S3", "h8", 20_000_000L, null, null, 0, now).ok, "h8を出品");
        { Horse rt = data.horse("h8"); Lifecycle.retire(rt); data.saveHorse(rt); }
        market.tick(now + 2000);
        Market.Listing l8 = market.openOf("s3").stream().filter(l -> l.horseId.equals("h8")).findFirst().orElse(null);
        check(l8 != null && l8.cat == Cat.MARE, "設定0なら出品は続き、区分は繁殖牝馬になる");
        check(market.buy(l8.id, "b1", "B1", now + 3000).ok && data.horse("h8").ownerUuid.equals("b1"), "引退した馬がそのまま売れる");
        // セリ(受付中)
        TradeSettings.set("trade.lifeCancel", 1);
        Horse h9 = horse(data, "h9", "s4", 309, Sex.COLT, 3.5);
        check(sales.list(ev.id, "s4", "S4", "h9", 5_000_000L, now).ok, "h9をセリに出す");
        int lotsBefore = sales.get(ev.id).lots.size();
        { Horse rt = data.horse("h9"); Lifecycle.retire(rt); data.saveHorse(rt); }
        sales.tick(now + 1000);
        check(sales.get(ev.id).lots.size() == lotsBefore - 1 && data.horse("h9").saleRef.isEmpty() && data.horse("h9").retired, "セリの出品(受付中)も自動で外れ、引退はそのまま");
        for (Sales.Lot l : sales.get(ev.id).lots) check(l.no >= 1 && l.no <= sales.get(ev.id).lots.size(), "出品番号は詰め直される");
        TradeSettings.set("trade.lifeCancel", 0);
        Horse h10 = horse(data, "h10", "s4", 310, Sex.COLT, 3.5);
        check(sales.list(ev.id, "s4", "S4", "h10", 5_000_000L, now).ok, "h10をセリに出す");
        { Horse rt = data.horse("h10"); Lifecycle.retire(rt); data.saveHorse(rt); }
        sales.tick(now + 2000);
        Sales.Lot l10 = sales.get(ev.id).lots.stream().filter(l -> l.horseId.equals("h10")).findFirst().orElse(null);
        check(l10 != null && l10.cat == Cat.STALLION && data.horse("h10").saleRef.equals("sale:" + ev.id), "設定0ならセリの出品は続き、区分は種牡馬になる");
        TradeSettings.set("trade.lifeCancel", 1);

        // ---- 手動の引退も、売買に出している馬でできる(出品は取り下げられる)
        Ranch ranch = new Ranch(data, eco);
        Horse h11 = horse(data, "h11", "s2", 311, Sex.COLT, 3.5);
        check(market.list("s2", "S2", "h11", 20_000_000L, null, null, 0, now).ok, "h11を出品");
        Ranch.Res rr = ranch.retire("s2", "h11");
        check(rr.ok && rr.message.contains("取り下げ"), "売りに出していても引退できる: " + rr.message);
        market.tick(now + 4000);
        check(market.openOf("s2").stream().noneMatch(l -> l.horseId.equals("h11")), "引退のあと、出品は取り下げられる");
        Horse h12 = horse(data, "h12", "s2", 312, Sex.COLT, 3.5);
        h12.saleRef = "club:x"; data.saveHorse(h12);
        check(!ranch.retire("s2", "h12").ok, "一口の募集中は引退できない(従来どおり)");
    }

    static SaleVenue racerVenue() {
        SaleVenue sv = new SaleVenue(); sv.id = "racer"; sv.name = "競走馬セール"; sv.cats.add(Cat.RACER);
        sv.startMinutes = new ArrayList<>(List.of(21 * 60));
        return sv;
    }
}
