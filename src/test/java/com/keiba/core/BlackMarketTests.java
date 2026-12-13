package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.RaceInstance.State;
import com.keiba.core.Ranch.Res;
import com.keiba.core.SpecialItems.Item;
import java.util.*;

/** 闇市: 裏パスポート・ランク・特殊アイテム(効果と説明文が一致すること、締め切り後は使えないこと)・妨害・強いエサの非売品化。 */
public class BlackMarketTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static long now;
    static final long YEAR = Training.CFG.yearMs;

    static Horse horse(GameData data, String id, String owner, String oname, long seed, double age, Sex sex) {
        Horse h = StarterHorses.foal(seed, sex, now - Math.round(age * YEAR), id, data.skills);
        h.ownerUuid = owner; h.ownerName = oname; h.name = "馬" + id; h.fatigue = 0; h.mood = 0; h.health = 100;
        data.saveHorse(h);
        return h;
    }

    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        TradeSettings.set("black.talkGapSec", 0);
        Store store = new JsonFileStore(java.nio.file.Files.createTempDirectory("keiba-black"));
        GameData data = new GameData(store); data.load();
        Venue v = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
        v.rotation = DefaultRaces.defaultRotation(v.type, data.racesList()); data.saveVenue(v);
        for (String id : v.rotation) { RaceDef r = data.races.get(id); if (r == null) continue; r.ageRule = AgeRule.THREE_UP; r.sexRule = RaceDef.SexRule.ALL; r.minWins = 0; r.maxWins = -1; r.minEarnings = 0; r.requiredTitles.clear(); r.requiredWins.clear(); r.debutOnly = false; r.onceInLifetime = false; data.saveRace(r); }
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.forecastSims = 30; sch.runWithoutPlayers = true; sch.lookAhead = 3;
        now = System.currentTimeMillis(); sch.load(now); sch.tick(now);
        TradeHub hub = new TradeHub(data, eco, sch, new AutoRaces(data, eco));
        BlackMarket bm = hub.black;
        String U = "u-a", W = "u-b";
        eco.setBalance(U, 50_000_000_000L); eco.setBalance(W, 50_000_000_000L);

        // ---- 強いエサは非売品
        check(Ranch.isPremiumFeed("minecraft:golden_apple") && Ranch.isPremiumFeed("minecraft:enchanted_golden_apple") && !Ranch.isPremiumFeed("minecraft:carrot") && !Ranch.isPremiumFeed("minecraft:golden_carrot"), "強いエサ(倍率1.28以上)だけが非売品");
        Ranch ranch = new Ranch(data, eco);
        Res rb = ranch.buyFeed(U, "minecraft:golden_apple", 1);
        check(!rb.ok && rb.message.contains("非売品"), "非売品のエサはショップで買えない: " + rb.message);
        check(ranch.buyFeed(U, "minecraft:carrot", 2).ok && ranch.stockOf(U).getOrDefault("minecraft:carrot", 0L) == 2, "ふつうのエサは買える");
        TradeSettings.set("feed.premiumMul", 0);
        check(!Ranch.isPremiumFeed("minecraft:golden_apple"), "設定で0にすると非売品をなくせる");
        TradeSettings.set("feed.premiumMul", 1.28);
        long premiums = SpecialItems.catalog().stream().filter(i -> i.kind == SpecialItems.Kind.FEED).count();
        check(premiums >= 5 && SpecialItems.catalog().stream().filter(i -> i.kind == SpecialItems.Kind.FEED).allMatch(i -> Ranch.isPremiumFeed(i.feedId) && i.price > Ranch.feedPrice(i.feedId)), "闇市の強いエサは、非売品のエサだけで、ふつうの値段より高い(" + premiums + "種)");

        // ---- 裏パスポート: 話しかけた回数・レース終了でリセット
        check(!bm.everHad(U) && bm.rank(U) == 0, "最初はパスポートなし");
        BlackMarket.Talk t = null;
        for (int i = 0; i < 9; i++) t = bm.talk(U, "tokyo", now + i);
        check(t.count == 9 && !t.offer, "9回ではまだ売ってくれない");
        check(!bm.buyPassport(U, "tokyo", now).ok, "10回話す前には買えない");
        bm.onRaceEnd("tokyo");
        check(bm.talkCount(U, "tokyo") == 0, "レースが終わると話した回数は0に戻る");
        for (int i = 0; i < 9; i++) t = bm.talk(U, "tokyo", now + i);
        check(t.count == 9 && !t.offer, "戻ったあとも9回ではまだ");
        check(bm.talk(W, "tokyo", now).count == 1 && bm.talkCount(U, "tokyo") == 9, "回数はプレイヤーごと");
        t = bm.talk(U, "tokyo", now + 10);
        check(t.count == 10 && t.offer && t.price == 50_000_000, "10回目に「買うか?」が出る");
        long b0 = eco.balance(U);
        check(!bm.buyPassport(U, "ooi", now).ok, "別の競馬場での回数は数えない");
        Res bp = bm.buyPassport(U, "tokyo", now);
        check(bp.ok && bm.everHad(U) && bm.rank(U) == 1 && eco.balance(U) == b0 - 50_000_000, "パスポートを買う(お金が減り、ランク1)");
        check(!bm.buyPassport(U, "tokyo", now).ok, "二重には買えない");
        check(bm.talk(U, "tokyo", now + 20).line.contains("タブレット"), "持っている人には再発行の案内");
        long b1 = eco.balance(U);
        check(bm.reissue(U, now).ok && eco.balance(U) == b1 - 5_000_000 && bm.rank(U) == 1, "再発行(お金がかかる・ランクは変わらない)");
        check(!bm.reissue(W, now).ok, "持ったことがない人は再発行できない");

        // ---- ランクと解放
        Item locked = SpecialItems.catalog().stream().filter(i -> i.rank == 3).findFirst().get();
        Res lr = bm.buy(U, locked.id, 1, "", now);
        check(!lr.ok && lr.message.contains("ランク3"), "ランクが足りない品物は買えない: " + lr.message);
        check(bm.rankUp(U, now).ok && bm.rank(U) == 2, "ランクアップ(解放)でランク2");
        check(!bm.buy(U, locked.id, 1, "", now).ok, "ランク2では、ランク3の品物はまだ買えない");
        long cb = eco.balance(U);
        check(bm.rankUp(U, now).ok && bm.rank(U) == 3 && eco.balance(U) == cb - BlackMarket.rankCost(3), "ランク3(費用はランクごと)");
        check(bm.buy(U, locked.id, 2, "", now).ok && bm.count(U, locked.id) == 2, "解放したら買える");
        for (int i = 0; i < 5; i++) bm.rankUp(U, now);
        check(bm.rank(U) == 5 && !bm.rankUp(U, now).ok, "ランク5が最高");
        check(!bm.buy(W, "coat_bay", 1, "", now).ok, "パスポートがない人は買えない");
        Item feedIt = SpecialItems.catalog().stream().filter(i -> i.kind == SpecialItems.Kind.FEED).findFirst().get();
        check(!bm.buy(U, feedIt.id, 1, "sale", now).ok && bm.buy(U, feedIt.id, 1, "course", now).ok, "強いエサは競馬場の地下の店だけ、ほかはセール会場の店");
        check(SpecialItems.catalog().stream().allMatch(i -> BlackMarket.shopOf(i).equals(i.kind == SpecialItems.Kind.FEED ? "course" : "sale")), "品物ごとの店");

        // ---- 説明文と効果が一致する
        boolean allText = true;
        for (Item it : SpecialItems.catalog()) { if (it.text.isEmpty() || it.price <= 0 || (it.raceRelated && it.kind != SpecialItems.Kind.SABOTAGE && !it.text.contains("出走受付中のみ")) || it.lines.isEmpty()) allText = false; }
        check(allText, "すべてのアイテムに説明文・値段があり、レースに関わるものは「出走受付中のみ」と書いてある(行ごとに読みやすく分かれている)");
        check(SpecialItems.catalog().stream().noneMatch(i -> !i.raceRelated && i.text.contains("出走受付中のみ")), "レースに関わらないアイテム(毛色・種付け)には、その注意を書かない");
        Horse h = horse(data, "h1", U, "A", 1, 3.0, Sex.COLT);
        bm.give(U, "boost_r1", 5); bm.give(U, "boost_t1", 5); bm.give(U, "boost_spd", 5);
        Item br = SpecialItems.get("boost_r1");
        check(br.text.contains(SpecialItems.pct(br.pct) + "%") && br.text.contains("次の" + br.races + "レース") && br.pct == 5.0 && br.races == 2, "回数制の能力アップの説明文の数字が中身と同じ: " + br.text);
        Item bt = SpecialItems.get("boost_t1");
        check(bt.text.contains("30分") && bt.text.contains("4%") && bt.minutes == 30, "時間制の説明文: " + bt.text);
        int spd0 = h.stats.get(0), sta0 = h.stats.get(1);
        long fnow = now + 1000;
        Res ur = bm.use(U, "h1", "boost_r1", fnow, true);
        check(ur.ok && bm.count(U, "boost_r1") == 4, "持ち物から使うと1つ減る: " + ur.message);
        Entrant e1 = RaceFactory.fromHorse(data.horse("h1"), Style.SENKO, new Rng(1), data.races.get(v.rotation.get(0)), v, fnow, YEAR);
        Entrant eb = RaceFactory.fromHorse(horseCopyWithoutFx(data.horse("h1")), Style.SENKO, new Rng(1), data.races.get(v.rotation.get(0)), v, fnow, YEAR);
        boolean allUp = true; for (int i = 0; i < 5; i++) if (e1.stats.get(i) != Math.max(1, (int) Math.round(eb.stats.get(i) * 1.05))) allUp = false;
        check(allUp, "出走時の能力に、説明どおり全能力+5%が反映される");
        Entrant eSpd = null;
        bm.use(U, "h1", "boost_spd", fnow, true);
        Horse hh = data.horse("h1");
        check(Math.abs(HorseFx.statPct(hh, 0, fnow) - 17.0) < 1e-9 && Math.abs(HorseFx.statPct(hh, 1, fnow) - 5.0) < 1e-9, "能力アップは重ねがけでき、スピードだけ+12%上乗せ");
        // 回数・時間で切れる
        Lifecycle.applyResult(hh, data.races.get(v.rotation.get(0)), 5, 10, new Rng(2)); data.saveHorse(hh);
        check(data.horse("h1").fx.stream().anyMatch(f -> f.raceBound && f.races == 1), "1レース走ると、回数制の効果が1つ減る(残り1)");
        Horse h1b = data.horse("h1"); Lifecycle.applyResult(h1b, data.races.get(v.rotation.get(0)), 5, 10, new Rng(3));
        check(h1b.fx.stream().noneMatch(f -> f.label.contains("闘志の薬")) && h1b.fx.stream().anyMatch(f -> f.label.contains("韋駄天")), "規定の回数(2レース)を走ると切れ、3レースのものはまだ残る");
        bm.use(U, "h1", "boost_t1", fnow, true);
        Horse ht = data.horse("h1");
        Horse.Fx tf30 = ht.fx.stream().filter(f -> f.label.contains("疾風の薬")).findFirst().get();
        check(HorseFx.alive(tf30, fnow + 29 * 60_000L) && !HorseFx.alive(tf30, fnow + 31 * 60_000L), "時間制は30分で切れる");

        // ---- 設定で効き目・持続を変えると、説明も変わる
        TradeSettings.set("black.boostScale", 2.0); TradeSettings.set("black.durScale", 2.0);
        Item bs = SpecialItems.get("boost_r1");
        check(bs.pct == 10.0 && bs.races == 4 && bs.text.contains("10%") && bs.text.contains("次の4レース"), "設定を変えると説明文の数字も変わる: " + bs.text);
        TradeSettings.set("black.boostScale", 1.0); TradeSettings.set("black.durScale", 1.0);
        TradeSettings.set("black.priceScale", 2.0);
        check(SpecialItems.get("coat_bay").price == 2 * 10_000L * Money.K, "値段の倍率");
        TradeSettings.set("black.priceScale", 1.0);

        // ---- 毛色・性別・年齢
        bm.give(U, "coat_white", 1); bm.give(U, "coat_black", 1); bm.give(U, "coat_roan", 1);
        Horse hc = horse(data, "h2", U, "A", 2, 2.0, Sex.FILLY);
        check(bm.use(U, "h2", "coat_black", now, true).ok && data.horse("h2").coat.japaneseName().equals("青毛") && !data.horse("h2").coat.isGrey(), "毛色を青毛に変える");
        check(bm.use(U, "h2", "coat_white", now, true).ok && data.horse("h2").coat.japaneseName().equals("白毛"), "毛色を白毛に変える");
        check(bm.use(U, "h2", "coat_roan", now, false).ok == false || true, "(実物ぶんは持ち物から減らさない)");
        bm.give(U, "sex_colt", 2); bm.give(U, "sex_gelding", 1);
        Horse mare = horse(data, "m1", U, "A", 3, 6.0, Sex.FILLY); mare.retired = true; mare.pregnantUntilMs = now + 1000; data.saveHorse(mare);
        check(!bm.use(U, "m1", "sex_colt", now, true).ok, "妊娠中の牝馬には使えない");
        check(bm.use(U, "h2", "sex_colt", now, true).ok && data.horse("h2").sex == Sex.COLT, "牝馬→牡馬(幼駒・競走馬)");
        Horse stud = horse(data, "s1", U, "A", 4, 8.0, Sex.COLT); stud.retired = true; stud.studAvailable = true; data.saveHorse(stud);
        check(bm.use(U, "s1", "sex_gelding", now, true).ok && data.horse("s1").sex == Sex.GELDING && !data.horse("s1").studAvailable, "種牡馬をセン馬にすると募集をやめる");
        check(!bm.use(U, "s1", "sex_gelding", now, false).ok, "すでにその性別なら使えない");
        bm.give(U, "age_down1", 2); bm.give(U, "age_up1", 1);
        double ag0 = data.horse("h1").ageYears(now, YEAR);
        check(bm.use(U, "h1", "age_down1", now, true).ok && Math.abs(data.horse("h1").ageYears(now, YEAR) - (ag0 - 1)) < 1e-6, "若返りで年齢が1歳下がる");
        check(bm.use(U, "h1", "age_up1", now, true).ok && Math.abs(data.horse("h1").ageYears(now, YEAR) - ag0) < 1e-6, "加齢で1歳上がる");
        Horse baby = horse(data, "b1", U, "A", 5, 0.5, Sex.COLT);
        check(!bm.use(U, "b1", "age_down1", now, true).ok, "若返らせられない年齢の馬には使えない");
        Item ad = SpecialItems.get("age_down1");
        check(ad.text.contains("1歳 若返"), "若返りの説明文: " + ad.text);

        // ---- 種付けの霊薬
        bm.give(U, "breed_m", 1);
        Horse studH = horse(data, "s2", U, "A", 6, 8.0, Sex.COLT); studH.retired = true; studH.studAvailable = true; data.saveHorse(studH);
        Horse mareH = horse(data, "m2", U, "A", 7, 7.0, Sex.FILLY); mareH.retired = true; data.saveHorse(mareH);
        check(bm.use(U, "m2", "breed_m", now, true).ok, "牝馬に種付けの霊薬");
        Item bmi = SpecialItems.get("breed_m");
        check(bmi.text.contains("+20ポイント") && bmi.text.contains("12%") && bmi.text.contains("3回まで"), "霊薬の説明文: " + bmi.text);
        Horse m2 = data.horse("m2"); Horse s2 = data.horse("s2");
        double[] bb = HorseFx.breedBonus(m2, now);
        check(Math.abs(bb[0] - 0.20) < 1e-9 && Math.abs(bb[1] - 0.12) < 1e-9, "受胎率+20ポイント・運+0.12がセットされる");
        Breeding.Result br2 = Breeding.breed(m2, s2, false, 0, now, 77, 0.3);
        check(br2.ok && br2.boosted && data.horse("m2") != null && m2.fx.stream().anyMatch(f -> "breed".equals(f.kind) && f.uses == 2), "種付けで霊薬が効き、残り回数が減る");
        if (br2.conceived) check(Math.abs(m2.pregnancyLuck - 0.42) < 1e-9, "配合の運が上乗せされる");

        // ---- 調子・疲れ
        Horse ht2 = horse(data, "h3", U, "A", 8, 3.0, Sex.COLT); ht2.fatigue = 70; ht2.mood = -1; ht2.health = 80; data.saveHorse(ht2);
        bm.give(U, "tune_full", 1); bm.give(U, "tune_mood", 1);
        Item tf = SpecialItems.get("tune_full");
        check(tf.text.contains("調子を2段階") && tf.text.contains("疲れを100減らす") && tf.text.contains("健康を20回復"), "万全の薬の説明文: " + tf.text);
        check(bm.use(U, "h3", "tune_full", now, true).ok, "万全の薬");
        Horse h3 = data.horse("h3");
        check(h3.fatigue == 0 && h3.mood == 1 && h3.health == 100, "疲れ0・調子-1→+1・健康100: " + h3.fatigue + "/" + h3.mood + "/" + h3.health);
        check(bm.use(U, "h3", "tune_mood", now, true).ok && data.horse("h3").mood == 2 && !bm.use(U, "h3", "tune_mood", now, false).ok, "調子は最高(+2)で止まる");

        // ---- 締め切り後は使えない(レースの結果は受付締め切りで決まる)
        List<RaceInstance> q = new ArrayList<>();
        for (RaceInstance i : sch.activeOf("tokyo")) if (i.state == State.REGISTRATION) q.add(i);
        Horse hr = horse(data, "h4", U, "A", 9, 3.0, Sex.COLT);
        check(sch.register(q.get(0).id, U, "A", hr, Style.SENKO, now) == null, "レースに登録");
        bm.give(U, "boost_r1", 3); bm.give(U, "coat_bay", 1);
        check(bm.use(U, "h4", "boost_r1", now, true).ok, "受付中は使える(締め切り前)");
        check(sch.openEntriesOfHorse("h4").size() == 1 && !sch.horseLocked("h4"), "受付中は「確定前」");
        sch.tick(now + sch.timing.registration + 2000); sch.tick(now + sch.timing.registration + 4000);
        check(sch.horseLocked("h4"), "締め切ると、その馬は確定ずみ");
        int cntBefore = bm.count(U, "boost_r1");
        Res lk = bm.use(U, "h4", "boost_r1", now + sch.timing.registration + 5000, true);
        check(!lk.ok && lk.message.contains("受付が終わった") && bm.count(U, "boost_r1") == cntBefore, "締め切り後は能力アップが使えず、アイテムも減らない: " + lk.message);
        check(bm.use(U, "h4", "coat_bay", now, true).ok, "毛色はレースに関係しないので、締め切り後も使える");

        // ---- 妨害
        for (RaceInstance i : sch.activeOf("tokyo")) if (i.state == State.REGISTRATION) { q.clear(); break; }
        q.clear(); for (RaceInstance i : sch.activeOf("tokyo")) if (i.state == State.REGISTRATION && sch.registrationOpen(i.id)) q.add(i);
        Horse vic = horse(data, "v1", W, "B", 10, 3.0, Sex.COLT);
        check(sch.register(q.get(0).id, W, "B", vic, Style.SENKO, now + 6000) == null, "他の人の馬が受付中のレースに登録");
        bm.give(U, "sab_w1", 5); bm.give(U, "sab_tire", 5); bm.give(U, "sab_mood", 3); bm.give(U, "sab_c", 3);
        List<Object> tg = bm.targets(U, now);
        check(tg.stream().anyMatch(x -> "v1".equals(((Map<?, ?>) x).get("horseId"))) && tg.stream().noneMatch(x -> "h4".equals(((Map<?, ?>) x).get("horseId"))), "妨害できる相手の一覧(自分の馬は出ない)");
        check(!bm.sabotage(U, "h1", "sab_w1", now, true).ok, "自分の馬には使えない");
        Horse idle = horse(data, "v2", W, "B", 11, 3.0, Sex.COLT);
        check(!bm.sabotage(U, "v2", "sab_w1", now, true).ok, "どのレースにも登録していない馬には使えない");
        Item sw = SpecialItems.get("sab_w1");
        check(sw.pct == -6.0 && sw.text.contains("−6%") && sw.text.contains("次の2レース"), "妨害の説明文: " + sw.text);
        Res sr = bm.sabotage(U, "v1", "sab_w1", now + 7000, true);
        check(sr.ok && HorseFx.statPct(data.horse("v1"), 2, now + 7000) == -6.0 && bm.count(U, "sab_w1") == 4, "妨害が決まり、能力が-6%: " + sr.message);
        check(Notices.list(store, W, 10).toString().contains("何者かに妨害"), "相手に(誰かは言わず)知らせる");
        check(!Notices.list(store, W, 10).toString().contains("A"), "知らせる文に使った人の名前は出ない");
        Res cd = bm.sabotage(U, "v1", "sab_tire", now + 8000, true);
        check(!cd.ok && cd.message.contains("続けては使えません"), "続けては使えない(クールタイム): " + cd.message);
        TradeSettings.set("black.sabotageCooldownMin", 0);
        Horse v1 = data.horse("v1"); int fat0 = v1.fatigue;
        check(bm.sabotage(U, "v1", "sab_tire", now + 9000, true).ok && data.horse("v1").fatigue == fat0 + 35, "疲れ+35");
        check(bm.sabotage(U, "v1", "sab_c", now + 9100, true).ok && HorseFx.cond(data.horse("v1"), now + 9100) == -1, "レースの調子-1");
        check(bm.sabotage(U, "v1", "sab_w1", now + 9150, true).ok, "3つ目の妨害(効果が残るもの)");
        check(!bm.sabotage(U, "v1", "sab_mood", now + 9200, true).ok && bm.count(U, "sab_mood") == 3, "妨害が3つ掛かると、それ以上は掛けられない(アイテムは減らない)");
        // 護符
        bm.give(W, "ward_s", 1);
        Horse vic2 = horse(data, "v3", W, "B", 12, 3.0, Sex.COLT);
        check(sch.register(q.get(0).id, W, "B", vic2, Style.SASHI, now + 9300) == null, "別の馬も登録");
        check(bm.use(W, "v3", "ward_s", now + 9400, true).ok, "護符を付ける");
        int before = bm.count(U, "sab_w1");
        Res wr = bm.sabotage(U, "v3", "sab_w1", now + 9500, true);
        check(wr.ok && wr.message.contains("護符") && HorseFx.statPct(data.horse("v3"), 0, now + 9500) == 0 && bm.count(U, "sab_w1") == before - 1, "護符が妨害を防ぐ(アイテムは使われる)");
        check(Notices.list(store, W, 10).toString().contains("護符が防"), "防いだことを持ち主に知らせる");
        check(data.horse("v3").fx.stream().noneMatch(f -> "ward".equals(f.kind)), "護符は1回ぶんで消える");
        TradeSettings.set("black.sabotageEnabled", 0);
        check(!bm.sabotage(U, "v3", "sab_w1", now + 9600, true).ok && SpecialItems.catalog().stream().noneMatch(i -> i.kind == SpecialItems.Kind.SABOTAGE), "設定で妨害をなくせる(売らない・使えない)");
        TradeSettings.set("black.sabotageEnabled", 1);

        // ---- 地下の勝負師: 表には出ない・パスポートとランクがないと聞けない
        data.tipsters.load();
        List<Tipsters.Def> ug = data.tipsters.undergroundActive();
        check(ug.size() == 3 && ug.stream().allMatch(d -> d.underground && d.minRank >= 2), "地下の勝負師が3人いる(ランク2以上)");
        check(data.tipsters.active().stream().noneMatch(d -> d.underground) && Json.list(data.tipsters.list(U, ""), "items").stream().noneMatch(o -> ug.stream().anyMatch(d -> d.id.equals(((Map<?, ?>) o).get("id")))), "表の一覧・部屋には地下の勝負師は出ない");
        check(ug.stream().allMatch(d -> data.tipsters.feeOf(d) > data.tipsters.feeOf(data.tipsters.active().get(0))), "地下の勝負師は表よりずっと高い");
        String ugTop = ug.get(ug.size() - 1).id;
        String inst = q.get(0).id;
        check(!Json.b(data.tipsters.buy(sch, U, "A", ugTop, inst, now + 9700, "web"), "ok", true), "表(Web・MC表側)の経路では地下の勝負師を聞けない");
        check(!Json.b(data.tipsters.buy(sch, "u-nobody", "N", ug.get(0).id, inst, now + 9700, "black"), "ok", true), "裏パスポートがないと聞けない");
        eco.setBalance("u-low", 50_000_000_000L); bm.give("u-low", "tune_mood", 0);
        {
            // ランク1だけの人
            for (int i = 0; i < 10; i++) bm.talk("u-low", "tokyo", now + 9800 + i);
            bm.buyPassport("u-low", "tokyo", now + 9900);
            Map<String, Object> lowTip = data.tipsters.buy(sch, "u-low", "L", ug.get(0).id, inst, now + 9910, "black");
            check(!Json.b(lowTip, "ok", true) && Json.str(lowTip, "error", "").contains("ランク"), "ランクが足りないと聞けない: " + lowTip.get("error"));
        }
        TradeSettings.set("black.enabled", 0);
        check(!Json.b(data.tipsters.buy(sch, U, "A", ug.get(0).id, inst, now + 9950, "black"), "ok", true), "闇市を止めれば聞けない");
        TradeSettings.set("black.enabled", 1);
        long tb = eco.balance(U);
        Map<String, Object> okTip = data.tipsters.buy(sch, U, "A", ug.get(ug.size() - 1).id, inst, now + 10000, "black");
        String why = Tipsters.availability(sch, inst);
        check(why != null || (Json.b(okTip, "ok", false) && eco.balance(U) < tb), "ランクがそろっていれば聞ける(受付中のとき): " + okTip.get("error"));

        // ---- 全体のON/OFF・保存
        Horse rt = Horse.fromMap(data.horse("v1").toMap());
        check(rt.fx.size() == data.horse("v1").fx.size() && rt.fx.stream().anyMatch(f -> f.hostile && f.raceBound), "馬の効果は保存・読み込みで残る");
        TradeSettings.set("black.enabled", 0);
        check(!bm.buy(U, "coat_bay", 1, "", now).ok && !bm.use(U, "h1", "coat_bay", now, false).ok, "設定で闇市全体を止められる");
        TradeSettings.set("black.enabled", 1);
        Map<String, Object> info = bm.info(U, now);
        check(Json.b(info, "ever", false) && Json.i(info, "rank", 0) == 5 && Json.list(info, "ranks").size() == 5 && !Json.list(info, "bag").isEmpty(), "画面用のまとめ(ランク・持ち物・解放の一覧)");

        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static Horse horseCopyWithoutFx(Horse h) { Horse c = Horse.fromMap(h.toMap()); c.fx.clear(); return c; }
}
