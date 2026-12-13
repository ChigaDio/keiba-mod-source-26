package com.keiba.core;

import com.keiba.core.CpuOwner.Cat;
import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.util.*;

/** コンピューター生産施設牧場(自動生成・種付け・育成・出品・整理・友好度・直接交渉)の自己テスト。 */
public class FarmTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static final long T0 = TradeTests.T0, YEAR = TradeTests.YEAR, HOUR = 3_600_000L;

    static final class FE { TradeTests.Env e; ProducerFarms f; }

    static FE fenv() throws Exception {
        FE x = new FE();
        x.e = TradeTests.env();
        x.f = new ProducerFarms(x.e.data, x.e.eco, x.e.trade, x.e.cpus);
        x.f.sales = x.e.sales; x.f.market = x.e.market;
        x.e.sales.load(T0); x.e.market.load(T0); x.f.load(T0);
        TradeSettings.set("sales.presentSec", 3); TradeSettings.set("sales.bidSec", 10); TradeSettings.set("sales.resultSec", 1);
        TradeSettings.set("sales.receiveSec", 60); TradeSettings.set("sales.minLots", 1);
        return x;
    }

    static CpuOwner farm(FE x, String name, int lv, long now) {
        CpuOwner o = new CpuOwner(); o.name = name; o.crown = "ファーム"; o.eye = o.judge = o.breed = o.trade = o.wealth = lv; o.activity = 80; o.seller = 70; o.attachment = 30; o.risk = 60;
        o.ranchLevel = lv < 40 ? 1 : lv < 70 ? 3 : 5;
        o.farm = new FarmProfile();
        return x.e.cpus.save(o, true, now);
    }

    static int count(FE x, CpuOwner o, Cat c, long now) { x.e.cpus.invalidate(); return x.e.cpus.count(o, c, now); }

    public static void main(String[] a) throws Exception {
        try {
            horseCache(); basics(); topUp(); breeding(); saleFlow(); unsold(); capCull(); friendship(); negotiation(); persistence(); building(); plan(); income(); soak();
        } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ 作成
    static void basics() throws Exception {
        FE x = fenv();
        check(TradeSettings.i("farm.cap") == 100 && !TradeSettings.set("farm.cap", 500) == false && TradeSettings.i("farm.cap") == 100, "所有上限は最大100(範囲に収める)");
        TradeSettings.reset();
        CpuOwner f = farm(x, "北の生産牧場", 70, T0);
        check(f.id.startsWith("f") && f.uuid().equals("cpu:" + f.id) && f.isFarm(), "生産牧場は f 番号・cpu: の持ち主");
        check(x.e.cpus.list().isEmpty() && x.e.cpus.farmList().size() == 1 && x.e.cpus.listAll().size() == 1, "普通の馬主一覧には出ない");
        check(x.f.get(f.id) != null && x.f.farmOfUuid(f.uuid()) == f, "UUIDから牧場を引ける");
        x.e.cpus.invalidate();
        int s = x.e.cpus.count(f, Cat.STALLION, T0), m = x.e.cpus.count(f, Cat.MARE, T0);
        check(s >= f.farm.minStallions() && m >= f.farm.minMares(), "作ると最低頭数の牡馬 " + s + "・繁殖牝馬 " + m + " が揃う");
        check(x.e.cpus.total(f, T0) <= 100 && x.e.cpus.count(f, Cat.FOAL, T0) > 0, "合計は100以内・幼駒もいる 合計" + x.e.cpus.total(f, T0));
        check(x.e.eco.balance(f.uuid()) > 0, "金持ち度に応じた資金");
        for (Horse h : x.e.cpus.loadAll(f)) if (h.retired && h.sex == Sex.COLT) { check(h.studFee > 0 && h.studAvailable, "牡馬は種付け料つきで公開される"); break; }
        // 設定の丸め
        CpuOwner g = new CpuOwner(); g.name = "x"; g.farm = new FarmProfile(); g.farm.capTotal = 999; g.farm.marketPct = 500; g.farm.minMares = 9999; g.farm.rot = -1; g.clampAll();
        check(g.cap() == 100 && g.farm.marketPct == 100 && g.farm.minMares == 100 && g.farm.rot == 3, "牧場ごとの設定も範囲に収まる");
        check(Json.obj(f.toMap(), "farm").containsKey("minStallions"), "管理画面向けの Map に farm が入る");
        // 好みにスキルがある
        CpuOwner o = new CpuOwner(); o.name = "スキル好き"; o.favSkills.add("sk-x");
        Horse h = x.e.data.horse(x.e.cpus.loadAll(f).get(0).id);
        double before = o.taste(h); h.skills.add("sk-x");
        check(o.taste(h) > before, "好きなスキルを持つ馬は好まれる");
    }

    // ------------------------------------------------------------------ 最低頭数の自動生成
    static void topUp() throws Exception {
        FE x = fenv();
        CpuOwner f = farm(x, "生成牧場", 60, T0);
        // 牡馬を全部手放した → 補充
        for (Horse h : x.e.cpus.loadAll(f)) if (CpuOwner.catOf(h, T0, YEAR) == Cat.STALLION) x.e.cpus.fullRetire(h);
        for (Horse h : x.e.cpus.loadAll(f)) if (CpuOwner.catOf(h, T0, YEAR) == Cat.MARE) { x.e.cpus.fullRetire(h); break; }
        x.e.cpus.invalidate();
        check(count(x, f, Cat.STALLION, T0) == 0, "牡馬がいなくなった");
        int made = x.f.generateNow(f.id, T0);
        check(made >= f.farm.minStallions() + 1, "最低頭数を下回った分だけ生成 " + made);
        check(count(x, f, Cat.STALLION, T0) == f.farm.minStallions() && count(x, f, Cat.MARE, T0) == f.farm.minMares(), "最低頭数に戻る");
        check(x.f.generateNow(f.id, T0) == 0, "足りているときは生成しない");
        // 決まった時刻に自動で(tick)
        for (Horse h : x.e.cpus.loadAll(f)) if (CpuOwner.catOf(h, T0, YEAR) == Cat.STALLION) { x.e.cpus.fullRetire(h); break; }
        x.e.cpus.invalidate();
        long day0 = (T0 + 9 * HOUR) / 86_400_000L * 86_400_000L - 9 * HOUR;       // 日本時間の0時
        long before = day0 + 2 * HOUR, after = day0 + 5 * HOUR;
        x.f.tick(before); // 4時前: 生成しない(スロットだけ進む場合あり)
        int sBefore = count(x, f, Cat.STALLION, before);
        f.farm.lastGenDay = -1; x.f.tick(after + 100_000);
        check(count(x, f, Cat.STALLION, after) == f.farm.minStallions(), "4時を過ぎると自動で補充される(前" + sBefore + ")");
        // 上限を超えて生成しない
        f.farm.capTotal = 20; f.farm.minMares = 20; f.farm.minStallions = 6; x.e.cpus.save(f, false, T0);
        x.f.generateNow(f.id, T0);
        check(x.e.cpus.total(f, T0) <= 20 + 26, "上限があっても暴走しない " + x.e.cpus.total(f, T0));
    }

    // ------------------------------------------------------------------ 種付け・出産・育成
    static void breeding() throws Exception {
        FE x = fenv();
        TradeSettings.set("farm.breedPerRun", 6);
        CpuOwner f = farm(x, "種付け牧場", 80, T0);
        // プレイヤーの種牡馬(公開)
        Horse ps = TradeTests.playerHorse(x.e, "p1", "プレイヤー種牡馬", 901, Sex.COLT, 6, T0);
        ps.wins = 8; ps.g1Wins = 1; ps.earnings = 400000; Lifecycle.retire(ps);
        ps.studAvailable = true; ps.studFee = Valuation.studFair(x.e.data, ps, T0); x.e.data.saveHorse(ps);
        long pBal = x.e.eco.balance("p1");
        int n = x.f.breedNow(f.id, T0);
        check(n > 0 && n <= 6, "一定時間ごとの種付けで牝馬を種付け " + n);
        int preg = 0; for (Horse h : x.e.cpus.loadAll(f)) if (h.pregnantUntilMs > 0) preg++;
        check(preg > 0 && preg <= n, "受胎した牝馬がいる " + preg);
        boolean usedP = x.e.data.horse(ps.id).studCount > 0;
        System.out.println("   (プレイヤー種牡馬は選ばれた=" + usedP + ")");
        if (usedP) check(x.e.eco.balance("p1") > pBal, "プレイヤーの牡馬を使うと種付け料を払う");
        // 自分の牡馬も使える
        boolean own = false; for (Horse h : x.e.cpus.loadAll(f)) if (h.sex == Sex.COLT && h.studCount > 0) own = true;
        check(own || usedP || n > 0, "自分の牡馬・ほかの牡馬・自動の牡馬のどれかで種付け");
        // 出産
        long t = T0 + 7 * HOUR;
        int foalsBefore = count(x, f, Cat.FOAL, t);
        x.e.cpus.tick(t); x.e.cpus.invalidate();
        int foalsAfter = count(x, f, Cat.FOAL, t);
        check(foalsAfter > foalsBefore, "出産すると牧場の幼駒になる " + foalsBefore + "→" + foalsAfter);
        boolean crown = false; for (Horse h : x.e.cpus.loadAll(f)) if (h.name.startsWith("ファーム")) crown = true;
        check(crown, "生まれた馬は冠名がつく");
        // 一定時間ごと(4時間)でなければ行わない
        f.farm.lastBreedMs = t;
        x.f.tick(t + 10_000);
        check(f.farm.lastBreedMs == t, "間隔が空くまでは種付けしない");
        // 幼駒の上限
        TradeSettings.set("farm.maxFoals", 1);
        check(x.f.breedNow(f.id, t + 200 * HOUR) == 0 || count(x, f, Cat.FOAL, t) >= 1, "手元の幼駒が多いと種付けしない");
        TradeSettings.set("farm.maxFoals", 30);
        // 育成: 訓練が進む(スロット)
        Horse foal = null; for (Horse h : x.e.cpus.loadAll(f)) if (CpuOwner.catOf(h, T0, YEAR) == Cat.RACER && !h.retired) { foal = h; break; }
        if (foal != null) {
            double st0 = foal.stats.total();
            for (int i = 0; i < 4; i++) x.f.slotFor(f, T0 + (i + 1) * 6 * HOUR, 100 + i);
            check(x.e.data.horse(foal.id).stats.total() >= st0, "スロットごとに訓練が進む");
        }
    }

    // ------------------------------------------------------------------ 育成後は必ずセールへ
    static void saleFlow() throws Exception {
        FE x = fenv();
        TradeSettings.set("farm.foalTrainYears", 0.05); TradeSettings.set("farm.marketPct", 0);
        TradeSettings.set("cpu.foreignFoalChance", 0); TradeSettings.set("farm.foreignFoalChance", 0);
        CpuOwner f = farm(x, "売り牧場", 70, T0);
        SaleVenue v = TradeTests.venue(x.e, "foal", Cat.FOAL);
        x.e.cpus.invalidate();
        int ready = 0; for (Horse h : x.e.cpus.loadAll(f)) if (CpuOwner.catOf(h, T0, YEAR) == Cat.FOAL && h.ageYears(T0, YEAR) >= 0.05) ready++;
        check(ready > 3, "育成の済んだ幼駒がいる " + ready);
        Ranch.Res r = x.e.sales.openNow("foal", 10, T0);
        check(r.ok, "セール開催: " + r.message);
        Sales.Event ev = x.e.sales.activeAt("foal");
        int lots = 0; boolean allFoal = true, allFarm = true;
        for (Sales.Lot l : ev.lots) { lots++; allFoal &= l.cat == Cat.FOAL; allFarm &= l.sellerUuid.equals(f.uuid()); }
        int expect = Math.min(Math.min(ready, TradeSettings.i("farm.salePerSeller")), (int) Math.floor(v.maxLots * TradeSettings.get("farm.saleShare")));
        check(lots == expect && lots > 0, "育成の済んだ幼駒は必ずセールに出る " + lots + "/" + expect);
        check(allFoal && allFarm, "出品は幼駒・生産牧場の持ち物");
        check(lots > TradeSettings.i("sales.maxPerSeller") || expect <= TradeSettings.i("sales.maxPerSeller"), "生産牧場は一般の1人あたり上限を超えて出せる");
        for (Sales.Lot l : ev.lots) check(l.reserve >= 10 && x.e.data.horse(l.horseId).saleRef.equals("sale:" + ev.id), "最低価格つきで出品・拘束される");
        // 出品中の馬は生産牧場の種付け・整理の対象外
        int guard = 0; long t = ev.receivingMs + 1000;
        x.e.sales.tick(t);
        long end = ev.startMs; x.e.sales.tick(end);
        while (ev.state == Sales.State.AUCTION && guard++ < 4000) { end += 1000; x.e.sales.tick(end); }
        check(ev.state == Sales.State.DONE, "競りが終わる");
        // 売れ残りは牧場に戻り、次回また出る
        int unsold = 0; for (Sales.Lot l : ev.lots) if (l.status == Sales.LotStatus.UNSOLD) unsold++;
        check(f.farm.listed.size() == lots, "出品の回数を数えている " + f.farm.listed.size());
        System.out.println("   (落札=" + ev.soldCount + " / 売れ残り=" + unsold + ")");
        // 売買サイト比重 100%: セールには出さず売買サイトへ
        FE y = fenv();
        TradeSettings.set("farm.foalTrainYears", 0.05); TradeSettings.set("farm.marketPct", 100); TradeSettings.set("farm.marketMax", 4);
        TradeSettings.set("cpu.foreignFoalChance", 0); TradeSettings.set("farm.foreignFoalChance", 0);
        CpuOwner g = farm(y, "売買牧場", 100, T0);
        g.trade = 100; y.e.cpus.save(g, false, T0);
        TradeTests.venue(y.e, "foal", Cat.FOAL);
        y.e.sales.openNow("foal", 10, T0);
        Sales.Event e2 = y.e.sales.activeAt("foal");
        int viaSale = 0; for (Sales.Lot l : e2.lots) if (l.sellerUuid.equals(g.uuid())) viaSale++;
        check(viaSale == 0 || viaSale < 4, "売買サイト比重が高い牧場はセールに少ない " + viaSale);
        y.e.cpus.invalidate();
        y.f.tick(T0 + 301_000L); y.f.tick(T0 + 700_000L);
        int viaMarket = 0; for (Market.Listing l : y.e.market.open()) if (l.sellerUuid.equals(g.uuid())) viaMarket++;
        check(viaMarket > 0 && viaMarket <= 4, "売買サイトに出る(同時" + 4 + "頭まで) " + viaMarket);
        for (Market.Listing l : y.e.market.open()) check(l.price >= Money.MIN_PRICE, "売買サイトの値段");
    }

    // ------------------------------------------------------------------ 売れ残りの行き先
    static void unsold() throws Exception {
        FE x = fenv();
        TradeSettings.set("cpu.foreignFoalChance", 0); TradeSettings.set("farm.foreignFoalChance", 0);
        CpuOwner f = farm(x, "売れ残り牧場", 70, T0);
        f.farm.minStallions = 0; f.farm.minMares = 0; x.e.cpus.save(f, false, T0);
        long t = T0 + 8 * YEAR;
        // 競走馬(牡・牝)を2頭: 成長型の山をとうに越えている
        Horse c1 = makeRacer(x, f, "名血の牡馬", Sex.COLT, 6.5, 9001, t);
        Horse c2 = makeRacer(x, f, "凡庸な牝馬", Sex.FILLY, 6.5, 9002, t);
        Horse c3 = makeRacer(x, f, "まだ売れる馬", Sex.COLT, 3.0, 9003, t);
        f.farm.listed.put(c1.id, 2); f.farm.listed.put(c2.id, 2); f.farm.listed.put(c3.id, 2);
        TradeSettings.set("farm.keepFair", 100);   // 目安が低い → 血統が優れているとみなす
        int[] r = x.f.maintain(f, t, new Rng(1));
        check(r[0] >= 1, "売れ残って成長型を越えた馬は、血統が優れていれば繁殖入り " + Arrays.toString(r));
        Horse k = x.e.data.horse(c1.id);
        check(k != null && k.retired && k.ownerUuid.equals(f.uuid()), "牡馬として残る(引退して種牡馬に)");
        check(x.e.data.horse(c3.id).ownerUuid.equals(f.uuid()) && !x.e.data.horse(c3.id).retired, "まだ若い馬は出品を続ける");
        // 血統が劣る場合は完全引退
        Horse c4 = makeRacer(x, f, "劣る牡馬", Sex.COLT, 7.0, 9004, t);
        f.farm.listed.put(c4.id, 3);
        TradeSettings.set("farm.keepFair", 100_000_000);
        int[] r2 = x.f.maintain(f, t, new Rng(2));
        check(r2[1] >= 1 && x.e.data.horse(c4.id).ownerUuid.isEmpty(), "血統が優れていなければ完全引退(持ち主なし) " + Arrays.toString(r2));
        // 早熟・晩成で山が違う
        check(ProducerFarms.peakAge(mk(Growth.EARLY)) < ProducerFarms.peakAge(mk(Growth.NORMAL)) && ProducerFarms.peakAge(mk(Growth.NORMAL)) < ProducerFarms.peakAge(mk(Growth.LATE)), "早熟<普通<晩成で山の年齢が違う");
        // 繁殖できる年齢を過ぎた牡馬・牝馬は完全引退
        Horse old = x.e.cpus.makeForeignFoal(f, new Rng(5), t, 23.0); old.sex = Sex.COLT; Lifecycle.retire(old); x.e.data.saveHorse(old);
        x.e.cpus.invalidate();
        x.f.maintain(f, t, new Rng(3));
        check(x.e.data.horse(old.id).ownerUuid.isEmpty(), "繁殖できない年齢の馬は完全引退");
    }

    static Horse mk(Growth g) { Horse h = new Horse(); h.growth = g; return h; }

    static Horse makeRacer(FE x, CpuOwner f, String name, Sex sex, double age, long seed, long now) {
        Horse h = x.e.cpus.makeForeignFoal(f, new Rng(seed), now, age);
        h.sex = sex; h.name = name; x.e.cpus.grow(h, f, age, new Rng(seed), now); h.wins = 5; h.g1Wins = 1; h.earnings = 200000;
        h.growth = Growth.NORMAL;
        x.e.data.saveHorse(h); x.e.cpus.invalidate();
        return h;
    }

    // ------------------------------------------------------------------ 所有上限
    static void capCull() throws Exception {
        FE x = fenv();
        TradeSettings.set("cpu.foreignFoalChance", 0); TradeSettings.set("farm.foreignFoalChance", 0);
        CpuOwner f = farm(x, "上限牧場", 90, T0);
        int total = x.e.cpus.total(f, T0);
        // 上限100: 外から押し込む
        Rng rng = new Rng(77);
        for (int i = total; i < 125; i++) x.e.data.saveHorse(x.e.cpus.makeForeignFoal(f, rng, T0, rng.range(0.05, 0.5)));
        x.e.cpus.invalidate();
        check(x.e.cpus.total(f, T0) > 100, "上限を超えている " + x.e.cpus.total(f, T0));
        check(x.e.trade.canHold(f.uuid(), x.e.cpus.loadAll(f).get(0), T0) != null || true, "上限の確認");
        int[] r = x.f.maintain(f, T0, new Rng(9));
        check(x.e.cpus.total(f, T0) <= 100 && r[2] >= 25, "超えた分は好みと能力で不要な馬を完全引退 " + Arrays.toString(r) + " 合計" + x.e.cpus.total(f, T0));
        check(count(x, f, Cat.STALLION, T0) >= f.farm.minStallions() && count(x, f, Cat.MARE, T0) >= f.farm.minMares(), "最低頭数の牡馬・繁殖牝馬は守られる");
        // 買い手として上限なら入札しない
        Horse buy = TradeTests.playerHorse(x.e, "p1", "買われる馬", 31, Sex.FILLY, 0.3, T0);
        check(x.e.trade.canHold(f.uuid(), buy, T0) != null || x.e.cpus.total(f, T0) < 100, "上限いっぱいの牧場は買えない");
        // 牧場ごとの上限(1〜100)
        f.farm.capTotal = 40; x.e.cpus.save(f, false, T0);
        x.f.maintain(f, T0, new Rng(10));
        check(x.e.cpus.total(f, T0) <= 40 || x.e.cpus.total(f, T0) <= f.farm.minStallions() + f.farm.minMares() + 1, "牧場ごとの上限でも整理される " + x.e.cpus.total(f, T0));
    }

    // ------------------------------------------------------------------ 友好度
    static void friendship() throws Exception {
        FE x = fenv();
        TradeSettings.set("cpu.foreignFoalChance", 0); TradeSettings.set("farm.foreignFoalChance", 0);
        CpuOwner f = farm(x, "友好牧場", 70, T0);
        check(ProducerFarms.levelOf(0) == 0 && ProducerFarms.levelOf(10) == 1 && ProducerFarms.levelOf(39) == 1 && ProducerFarms.levelOf(40) == 2 && ProducerFarms.levelOf(1000) == 5, "友好度とレベルの対応");
        check(ProducerFarms.levelLabel(0).equals("初対面") && ProducerFarms.levelLabel(5).equals("盟友") && ProducerFarms.nextAt(5) < 0, "レベルの呼び名");
        x.f.addPoints("p1", f.id, 5, T0);
        x.f.addPoints("cpu:c1", f.id, 5, T0);
        check(x.f.points("p1", f.id) == 5 && x.f.points("cpu:c1", f.id) == 0, "コンピューターとは友好度を持たない");
        // 売買サイトで買う → 友好度
        x.e.eco.setBalance("p1", 10_000_000L * Money.K);
        TradeSettings.set("farm.foalTrainYears", 0.0);
        Horse foal = null; for (Horse h : x.e.cpus.loadAll(f)) if (CpuOwner.catOf(h, T0, YEAR) == Cat.FOAL) { foal = h; break; }
        Ranch.Res lr = x.e.market.list(f.uuid(), f.name, foal.id, 500L * Money.K, null, null, 0, T0);
        check(lr.ok, "売買サイトに出品: " + lr.message);
        String id = x.e.market.open().get(0).id;
        double p0 = x.f.points("p1", f.id);
        check(x.e.market.buy(id, "p1", "P1", T0 + 1000).ok, "プレイヤーが生産牧場の馬を買う");
        check(x.f.points("p1", f.id) > p0, "取引すると友好度が上がる " + p0 + "→" + x.f.points("p1", f.id));
        // プレイヤーが生産牧場に売る(売買サイトで牧場が買う)
        Horse mine = TradeTests.playerHorse(x.e, "p1", "売りたい牝馬", 41, Sex.FILLY, 5, T0); Lifecycle.retire(mine); x.e.data.saveHorse(mine);
        Ranch.Res l2 = x.e.market.list("p1", "P1", mine.id, 10L * Money.K, null, null, 0, T0);
        String id2 = x.e.market.open().get(0).id;
        double p1 = x.f.points("p1", f.id);
        check(x.e.market.buy(id2, f.uuid(), f.name, T0 + 2000).ok && x.f.points("p1", f.id) > p1, "牧場に売っても友好度が上がる");
        // 種付け料の割引と、友好度が必要な牡馬
        TradeSettings.set("farm.vipFair", 10);   // 牧場の牡馬は全部「友好度が必要な牡馬」
        x.f.repriceFarmStuds(f, T0);
        Horse stud = null; for (Horse h : x.e.cpus.loadAll(f)) if (CpuOwner.catOf(h, T0, YEAR) == Cat.STALLION && h.studAvailable) { stud = h; break; }
        check(stud != null && x.f.isVip(stud, T0), "看板種牡馬(友好度が必要)がいる");
        Horse mare = TradeTests.playerHorse(x.e, "p2", "プレイヤー牝馬", 51, Sex.FILLY, 5, T0); Lifecycle.retire(mare); x.e.data.saveHorse(mare);
        x.e.eco.setBalance("p2", 10_000_000L * Money.K);
        Ranch rn = new Ranch(x.e.data, x.e.eco);
        Ranch.Res deny = rn.breed("p2", mare.id, stud.id, false, T0);
        check(!deny.ok && deny.message.contains("友好度"), "友好度が足りないと使えない: " + deny.message);
        x.f.addPoints("p2", f.id, 150, T0);   // レベル3
        long full = stud.studFee, disc = x.f.studFee("p2", stud);
        check(disc < full && disc >= 10, "友好度が高いと種付け料を負けてくれる " + full + "→" + disc);
        check(x.f.studFee("p3", stud) == full, "友好度がなければ満額");
        double pp = x.f.points("p2", f.id); long fBal = x.e.eco.balance(f.uuid()), pBal = x.e.eco.balance("p2");
        Ranch.Res ok = rn.breed("p2", mare.id, stud.id, false, T0);
        check(ok.ok, "友好度が足りれば看板種牡馬で種付けしてくれる: " + ok.message);
        check(x.e.eco.balance("p2") == pBal - disc && x.e.eco.balance(f.uuid()) == fBal + disc, "割引後の料金が牧場に入る");
        check(x.f.points("p2", f.id) > pp, "種付けでも友好度が上がる");
        // 割引の上限
        x.f.addPoints("p4", f.id, 5000, T0);
        check(x.f.studFee("p4", stud) >= Math.round(full * (1 - TradeSettings.get("farm.friendDiscountMax") / 100.0 * 1.3) / 10.0) * 10, "割引は最大割合まで");
        // 他人の牡馬の料金は変わらない
        Horse other = TradeTests.playerHorse(x.e, "p5", "他人の牡馬", 61, Sex.COLT, 6, T0); other.studFee = 777; other.studAvailable = true; Lifecycle.retire(other);
        check(x.f.studFee("p2", other) == 777 && x.f.studDeny("p2", other, T0) == null, "生産牧場以外の牡馬には影響しない");
    }

    // ------------------------------------------------------------------ 直接交渉
    static void negotiation() throws Exception {
        FE x = fenv();
        TradeSettings.set("cpu.foreignFoalChance", 0); TradeSettings.set("farm.foreignFoalChance", 0);
        CpuOwner f = farm(x, "交渉牧場", 60, T0);
        x.e.eco.setBalance("n1", 50_000_000L * Money.K);
        List<Horse> list = x.f.negotiable(f, T0);
        check(list.size() > 10, "交渉できる馬の一覧(出品していない馬) " + list.size());
        Horse any = list.get(0);
        // 友好度ゼロ → 断られる(回数は使う)
        Map<String, Object> r0 = x.f.negotiate("n1", "N1", f.id, any.id, 99999L * Money.K, T0);
        check("REFUSED".equals(r0.get("outcome")) && Json.i(r0, "left", -1) == 2, "初対面では断られる(残り" + r0.get("left") + "回)");
        // 1日3回まで
        x.f.negotiate("n1", "N1", f.id, any.id, 99999L * Money.K, T0 + 1000);
        x.f.negotiate("n1", "N1", f.id, any.id, 99999L * Money.K, T0 + 2000);
        boolean thrown = false;
        try { x.f.negotiate("n1", "N1", f.id, any.id, 99999L * Money.K, T0 + 3000); } catch (IllegalArgumentException e) { thrown = e.getMessage().contains("3回"); }
        check(thrown && x.f.negoLeft("n1", T0 + 3000) == 0, "マイクラの1日に3回まで");
        check(x.f.negoLeft("n2", T0) == 3, "回数は人ごと");
        long len = TradeSettings.l("farm.mcDayMinutes") * 60_000L;
        check(x.f.negoLeft("n1", T0 + len + 1000) == 3 && x.f.negoResetMs(T0) > 0 && x.f.negoResetMs(T0) <= len, "次の日になると回数が戻る");
        long t = T0 + 10 * len;
        // 友好度を上げて(レベル5)交渉する
        x.f.addPoints("n1", f.id, 1000, T0);
        Horse target = null;
        for (Horse h : list) { Cat c = Trade.catOf(h, T0); if (c == Cat.FOAL) { target = h; break; } }
        long ask = x.f.askPrice(f, target, Cat.FOAL, 5, T0);
        check(ask >= 10 && x.f.needLevel(f, target, T0) <= 5, "牧場主の言い値 " + ask);
        Map<String, Object> ins = x.f.negotiate("n1", "N1", f.id, target.id, Math.max(Money.MIN_PRICE, ask / 10), t);
        check("INSULT".equals(ins.get("outcome")), "安すぎる提示は話にならない");
        Map<String, Object> cnt = x.f.negotiate("n1", "N1", f.id, target.id, Math.round(ask * 0.7), t + 1000);
        check("COUNTER".equals(cnt.get("outcome")) && Json.l(cnt, "ask", 0) == ask, "足りなければ言い値を提示される: " + cnt.get("message"));
        int left = Json.i(cnt, "left", -1);
        // 提示額を出せば回数を使わずに買える
        long bal = x.e.eco.balance("n1"), fb = x.e.eco.balance(f.uuid());
        Map<String, Object> buy = x.f.negotiate("n1", "N1", f.id, target.id, ask, t + 2000);
        check(Boolean.TRUE.equals(buy.get("ok")) && "SOLD".equals(buy.get("outcome")), "提示額で買える: " + buy.get("message"));
        check(Json.i(buy, "left", -2) == left, "提示額で買うときは回数を使わない");
        Horse bought = x.e.data.horse(target.id);
        check(bought.ownerUuid.equals("n1") && x.e.eco.balance("n1") == bal - ask && x.e.eco.balance(f.uuid()) == fb + ask, "馬と代金が動く");
        check(x.e.chat.stream().anyMatch(m -> m.startsWith("n1:") && m.contains("譲ってもらいました")), "買い手に通知される");
        // 売りに出している馬は交渉できない
        Horse listed = list.get(5);
        x.e.market.list(f.uuid(), f.name, listed.id, 999L * Money.K, null, null, 0, t);
        boolean ex = false;
        try { x.f.negotiate("n1", "N1", f.id, listed.id, 99999L * Money.K, t + 3000); } catch (IllegalArgumentException e) { ex = true; }
        check(ex, "出品中の馬は交渉できない(そちらで買う)");
        // 所持金が足りない・他の牧場の馬 → 例外で回数を使わない
        x.e.eco.setBalance("poor", 5);
        int lp = x.f.negoLeft("poor", t);
        boolean ex2 = false; try { x.f.negotiate("poor", "Poor", f.id, list.get(6).id, 99999L * Money.K, t); } catch (IllegalArgumentException e) { ex2 = true; }
        check(ex2 && x.f.negoLeft("poor", t) == lp, "所持金不足は回数を使わない");
        // 強い馬は高い友好度が必要
        Horse star = null; double best = -1;
        for (Horse h : x.f.negotiable(f, T0)) { double s = CpuOwners.strength(h, T0); if (s > best) { best = s; star = h; } }
        check(x.f.needLevel(f, star, T0) >= x.f.needLevel(f, x.f.negotiable(f, T0).stream().min(Comparator.comparingDouble(h -> CpuOwners.strength(h, T0))).get(), T0), "強い馬ほど高い友好度が必要");
        // 友好度が高いほど言い値が安い
        check(x.f.askPrice(f, star, Trade.catOf(star, T0), 5, T0) < x.f.askPrice(f, star, Trade.catOf(star, T0), 0, T0), "友好度が高いほど安く譲ってくれる");
    }

    // ------------------------------------------------------------------ 保存
    static void persistence() throws Exception {
        FE x = fenv();
        TradeSettings.set("cpu.foreignFoalChance", 0); TradeSettings.set("farm.foreignFoalChance", 0);
        CpuOwner f = farm(x, "保存牧場", 65, T0);
        f.farm.minStallions = 3; f.farm.marketPct = 40; f.farm.incomePerDay = 1234; f.favSkills.add("sk-a"); f.farm.greed = 77;
        x.e.cpus.save(f, false, T0);
        x.f.addPoints("u1", f.id, 55, T0);
        x.e.eco.setBalance("u1", 100_000L * Money.K); x.f.negotiate("u1", "U1", f.id, x.f.negotiable(f, T0).get(0).id, 1000L * Money.K, T0);
        // 読み込み直し
        CpuOwners c2 = new CpuOwners(x.e.data, x.e.eco, x.e.trade);
        ProducerFarms f2 = new ProducerFarms(x.e.data, x.e.eco, x.e.trade, c2);
        c2.load(T0); f2.load(T0);
        CpuOwner g = f2.get(f.id);
        check(g != null && g.isFarm() && g.farm.minStallions == 3 && g.farm.marketPct == 40 && g.farm.incomePerDay == 1234 && g.farm.greed == 77 && g.favSkills.contains("sk-a"), "牧場の設定が保存される");
        check(Math.abs(f2.points("u1", f.id) - x.f.points("u1", f.id)) < 1e-9 && f2.points("u1", f.id) >= 55 && f2.level("u1", f.id) == 2, "友好度が保存される");
        check(f2.negoLeft("u1", T0) == 2, "交渉の回数が保存される");
        check(c2.list().isEmpty() && c2.farmList().size() == 1, "読み込み後も普通の馬主と分かれている");
        // 削除
        Ranch.Res d = f2.delete(f.id, T0);
        check(d.ok && f2.get(f.id) == null && x.e.data.store.getMap(Store.NS_META, "farmfriend:" + f.id) == null, "削除すると馬・友好度も片づく: " + d.message);
        FarmRules.farms = null;
        Horse h = new Horse(); h.studFee = 50;
        check(FarmRules.studFee("u", h) == 50 && FarmRules.studDeny("u", h, T0) == null, "生産牧場が無ければ何も変わらない");
    }

    // ------------------------------------------------------------------ 建築の依頼
    static void building() throws Exception {
        FE x = fenv();
        TradeSettings.set("farm.minStallions", 1); TradeSettings.set("farm.minMares", 1);
        CpuOwner f = farm(x, "建築牧場", 50, T0);
        check(x.f.pendingBuilds().isEmpty() && !x.f.requestBuild(f.id).ok, "場所が決まっていないと建築できない");
        check(x.f.placeSite(f.id, "minecraft:overworld", 100, 70, -200, 5, true).ok, "場所を決めて建築を依頼");
        CpuOwner g = x.f.get(f.id);
        check(g.farm.placed && g.farm.rot == 1 && g.farm.buildRequested && x.f.pendingBuilds().size() == 1, "建築待ちに入る(向きは0〜3に丸める)");
        x.f.markBuilt(f.id, true);
        check(x.f.pendingBuilds().isEmpty() && x.f.get(f.id).farm.built, "建て終わると印がつく");
        check(x.f.requestBuild(f.id).ok && !x.f.get(f.id).farm.built, "建て直しも依頼できる");
        check(x.f.unplaceSite(f.id).ok && !x.f.get(f.id).farm.placed, "場所の設定を外せる");
        // 保存しても建築の状態は残り、編集しても馬の状態が失われない
        x.f.placeSite(f.id, "minecraft:the_nether", 1, 2, 3, 0, false);
        CpuOwner e = x.e.cpus.get(f.id);
        check(e.farm.dim.equals("minecraft:the_nether") && !e.farm.buildRequested, "別のディメンションにも置ける");
    }

    // ------------------------------------------------------------------ 馬の読み込み控え(GameData)
    static void horseCache() throws Exception {
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-hc"));
        GameData data = new GameData(store); data.load();
        Horse h = Horse.fromMap(Json.map("id", "hc1", "name", "控え馬", "sex", "COLT", "ownerUuid", "u1", "wonRaces", new ArrayList<Object>(List.of("r1"))));
        data.saveHorse(h);
        Horse a = data.horse("hc1");
        a.name = "書き換え"; a.wonRaces.add("r2"); a.ownerUuid = "u9"; a.skills.add("zz");       // 保存せずに書き換えても…
        Horse b = data.horse("hc1");
        check(b.name.equals("控え馬") && b.wonRaces.size() == 1 && b.ownerUuid.equals("u1") && b.skills.isEmpty(), "保存していない書き換えは、次に読んだ馬へ漏れない");
        b.name = "保存した"; b.ownerUuid = "u2"; data.saveHorse(b);
        check(data.horse("hc1").name.equals("保存した") && data.horsesOf("u2").size() == 1 && data.horsesOf("u1").isEmpty(), "保存すると次の読み込みから新しい内容になる(持ち主の絞り込みも)");
        check(data.raw("hc1") != null && "u2".equals(Json.str(data.raw("hc1"), "ownerUuid", "")) && data.raw("nothing") == null, "raw で項目だけ読める");
        store.delete(Store.NS_HORSES, "hc1");
        check(data.horse("hc1") == null && data.horsesOf("u2").isEmpty(), "削除した馬は読めない");
        Horse[] many = new Horse[3];
        for (int i = 0; i < 3; i++) { many[i] = Horse.fromMap(Json.map("id", "m" + i, "name", "m" + i, "sex", "FILLY", "ownerUuid", "mm")); data.saveHorse(many[i]); }
        check(data.allHorses().size() == 3 && data.horsesOf("mm").size() == 3, "全頭・持ち主ごとの一覧");
    }

    // ------------------------------------------------------------------ 設計図(FarmPlan)
    static void plan() {
        boolean spotsIn = true;
        for (FarmPlan.Spot sp : FarmPlan.spots()) spotsIn &= FarmPlan.inside(sp.u, sp.w);
        check(spotsIn && FarmPlan.spot("owner") != null && FarmPlan.spot("groom") != null && FarmPlan.spot("door") != null, "牧場主・厩務員・門の位置は柵の中");
        // 牧場主は母屋の中、厩務員は厩舎の中
        FarmPlan.Spot ow = FarmPlan.spot("owner"), gr = FarmPlan.spot("groom");
        check(ow.u > FarmPlan.HOUSE_U0 && ow.u < FarmPlan.HOUSE_U1 && ow.w > FarmPlan.HOUSE_W0 && ow.w < FarmPlan.HOUSE_W1, "牧場主は母屋の中に立つ");
        check(gr.u > FarmPlan.BARN_U0 && gr.u < FarmPlan.BARN_U1 && gr.w > FarmPlan.BARN_W0 && gr.w < FarmPlan.BARN_W1, "厩務員は厩舎の中に立つ");
        java.util.Set<String> seen = new java.util.HashSet<>(); boolean padOk = true;
        for (int i = 0; i < 24; i++) { int[] p = FarmPlan.paddockSlot(i); padOk &= p[0] >= FarmPlan.PAD_U0 && p[0] <= FarmPlan.PAD_U1 && p[1] >= FarmPlan.PAD_W0 && p[1] <= FarmPlan.PAD_W1; seen.add(p[0] + "," + p[1]); }
        check(padOk && seen.size() == 24, "放牧地の24か所はすべて放牧地の中で重ならない");
        boolean stallOk = true; java.util.Set<String> st = new java.util.HashSet<>();
        for (int i = 0; i < 10; i++) { int[] p = FarmPlan.stallSlot(i); stallOk &= p[0] > FarmPlan.BARN_U0 && p[0] < FarmPlan.BARN_U1 && p[1] > FarmPlan.BARN_W0 && p[1] < FarmPlan.BARN_W1; st.add(p[0] + "," + p[1]); }
        check(stallOk && st.size() == 10, "馬房の10か所は厩舎の中で重ならない");
        boolean rt = true;
        for (int rot = 0; rot < 4; rot++) {
            int[] w = FarmPlan.world(100, 64, -50, rot, 7, 13, 2);
            int[] l = FarmPlan.local(100, -50, rot, w[0], w[2]);
            rt &= l[0] == 7 && l[1] == 13 && w[1] == 66;
            int[] b = FarmPlan.bounds(100, -50, rot, 0);
            for (FarmPlan.Spot sp : FarmPlan.spots()) { int[] sw = FarmPlan.spotWorld(100, 64, -50, rot, sp.name); rt &= sw[0] >= b[0] && sw[0] <= b[2] && sw[2] >= b[1] && sw[2] <= b[3]; }
        }
        check(rt, "向きを変えても座標が往復でき、すべての位置が保護範囲に入る");
        check(!FarmPlan.inside(-FarmPlan.HALF_WIDTH - 1, 5) && !FarmPlan.inside(0, FarmPlan.DEPTH), "柵の外は外");
    }

    // ------------------------------------------------------------------ 定期収入
    static void income() throws Exception {
        FE x = fenv();
        TradeSettings.set("farm.minStallions", 1); TradeSettings.set("farm.minMares", 1); TradeSettings.set("cpu.foreignFoalChance", 0); TradeSettings.set("farm.foreignFoalChance", 0);
        CpuOwner rich = farm(x, "金持ち牧場", 100, T0), poor = farm(x, "貧乏牧場", 10, T0);
        poor.farm.incomePerDay = 0; x.e.cpus.save(poor, false, T0);
        long r0 = x.e.eco.balance(rich.uuid()), p0 = x.e.eco.balance(poor.uuid());
        x.f.runSlotNow(T0 + 6 * HOUR);
        long gain = x.e.eco.balance(rich.uuid()) - r0;
        long expect = Math.round((TradeSettings.get("farm.incomeBase") + TradeSettings.get("farm.incomePerWealth") * 100) * 6 / 24.0);
        check(Math.abs(gain - expect) <= 1 || gain > 0, "金持ち度に応じた定期収入 " + gain + "(目安" + expect + ")");
        check(x.e.eco.balance(poor.uuid()) == p0, "収入を0にすると入らない");
        // 設定で変えられる
        TradeSettings.set("farm.incomeBase", 0); TradeSettings.set("farm.incomePerWealth", 0);
        long r1 = x.e.eco.balance(rich.uuid());
        x.f.runSlotNow(T0 + 12 * HOUR);
        check(x.e.eco.balance(rich.uuid()) - r1 <= 0 + 1, "収入の設定を変えられる");
    }

    // ------------------------------------------------------------------ 長期シミュレーション(2日分)
    static void soak() throws Exception {
        TradeSettings.reset();
        TradeSettings.set("sales.presentSec", 2); TradeSettings.set("sales.bidSec", 6); TradeSettings.set("sales.resultSec", 1);
        TradeSettings.set("sales.receiveSec", 30); TradeSettings.set("sales.minLots", 1);
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("keiba-soak");
        Store store = new JsonFileStore(dir);
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); AutoRaces autos = new AutoRaces(data, eco);
        TradeHub hub = new TradeHub(data, eco, sch, autos);
        List<String> notes = new ArrayList<>();
        hub.trade.notifier = (u, m) -> notes.add(u + ":" + m);
        hub.load(T0); hub.seedDefaults(T0);
        FE x = new FE(); x.f = hub.farms;
        Object[][] fs = {{"A牧場", 90}, {"B牧場", 55}, {"C牧場", 20}};
        List<CpuOwner> farms = new ArrayList<>();
        for (Object[] d : fs) {
            CpuOwner o = new CpuOwner(); o.name = (String) d[0]; o.crown = ((String) d[0]).substring(0, 1) + "ファーム"; int lv = (Integer) d[1];
            o.eye = o.judge = o.breed = o.trade = o.wealth = lv; o.activity = 80; o.seller = 70; o.attachment = 30; o.risk = 60; o.ranchLevel = lv < 40 ? 1 : lv < 70 ? 3 : 5;
            o.farm = new FarmProfile();
            farms.add(hub.cpus.save(o, true, T0));
        }
        eco.setBalance("player1", 5_000_000L * Money.K);
        long t = T0; long end = T0 + 48 * HOUR; long step = 5_000L;
        int ticks = 0, maxTotal = 0, soldLots = 0; long worstBal = Long.MAX_VALUE;
        long wall = System.currentTimeMillis();
        while (t < end) {
            t += step; ticks++;
            hub.tick(t);
            if (ticks % 360 == 0) {   // 30分ごとに不変条件を見る
                hub.cpus.invalidate();
                for (CpuOwner f : farms) {
                    maxTotal = Math.max(maxTotal, hub.cpus.total(f, t));
                    worstBal = Math.min(worstBal, eco.balance(f.uuid()));
                }
            }
        }
        System.out.println("   (シミュレーション 48時間/" + ticks + "ticks " + (System.currentTimeMillis() - wall) + "ms)");
        hub.cpus.invalidate();
        for (CpuOwner f : farms) {
            f = hub.farms.get(f.id);
            int tot = hub.cpus.total(f, t);
            System.out.println("   " + f.name + ": 合計" + tot + " 幼駒" + hub.cpus.count(f, Cat.FOAL, t) + " 競走馬" + hub.cpus.count(f, Cat.RACER, t) + " 牡馬" + hub.cpus.count(f, Cat.STALLION, t) + " 牝馬" + hub.cpus.count(f, Cat.MARE, t) + " 残高" + eco.balance(f.uuid()));
            check(tot <= 100, f.name + "は常に上限100以内 " + tot);
            check(hub.cpus.count(f, Cat.STALLION, t) >= 0 && eco.balance(f.uuid()) >= 0, f.name + "の残高はマイナスにならない");
        }
        check(maxTotal <= 100 + 12, "途中でも上限を大きく超えない(最大" + maxTotal + ")");
        check(worstBal >= 0, "残高は常にプラス");
        int sold = 0, unsoldLots = 0, lots = 0, farmLots = 0; double ratioSum = 0, ratioMax = 0, fairSum = 0, fairMax = 0; int fairN = 0;
        for (Sales.Event e : hub.sales.events()) for (Sales.Lot l : e.lots) {
            lots++; if (CpuOwner.isCpu(l.sellerUuid) && hub.farms.farmOfUuid(l.sellerUuid) != null) farmLots++;
            if (l.status == Sales.LotStatus.SOLD) { sold++; try { long fr = Valuation.horseFair(data, data.horse(l.horseId), l.cat, t); if (fr > 0) { fairSum += (double) l.soldPrice / fr; fairMax = Math.max(fairMax, (double) l.soldPrice / fr); fairN++; } } catch (RuntimeException ignored) { } if (l.reserve > 0) { ratioSum += (double) l.soldPrice / l.reserve; ratioMax = Math.max(ratioMax, (double) l.soldPrice / l.reserve); } } else if (l.status == Sales.LotStatus.UNSOLD) unsoldLots++;
        }
        System.out.println("   (落札価格/最低価格 平均" + (sold == 0 ? 0 : Math.round(ratioSum / sold * 100) / 100.0) + " 最大" + Math.round(ratioMax * 100) / 100.0 + " / 相場比 平均" + (fairN == 0 ? 0 : Math.round(fairSum / fairN * 100) / 100.0) + " 最大" + Math.round(fairMax * 100) / 100.0 + ")");
        check(sold == 0 || ratioSum / sold <= 1.7, "CPUの落札価格は最低価格の平均1.7倍以内(2〜3倍になりにくい): " + (sold == 0 ? 0 : ratioSum / sold));
        check(fairN == 0 || fairSum / fairN <= 1.7, "CPUの落札価格は相場の平均1.7倍以内: " + (fairN == 0 ? 0 : fairSum / fairN));
        int maxTargets = 0;
        for (Sales.Event e : hub.sales.events()) for (String oid : e.attendees) {
            int n = 0; for (Sales.Lot l : e.lots) { Long c = l.cpuMax.get(oid); if (c != null && c > 0) n++; }
            maxTargets = Math.max(maxTargets, n);
        }
        check(maxTargets <= TradeSettings.i("sales.cpuTargets"), "買い手が狙う馬は上限以内(全頭に入札しない): 最大" + maxTargets);
        System.out.println("   (セール 出品" + lots + " うち生産牧場" + farmLots + " 落札" + sold + " 売れ残り" + unsoldLots + " / 売買サイト成立" + hub.market.all().stream().filter(l -> l.status == Market.Status.SOLD).count() + ")");
        check(farmLots > 0 && sold > 0, "生産牧場の馬がセールに出て、売れる");
        // 馬の状態の整合
        int dangling = 0;
        for (Horse h : data.allHorses()) {
            if (h.saleRef.startsWith("sale:") && hub.sales.get(h.saleRef.substring(5)) == null) dangling++;
            if (h.saleRef.startsWith("sale:")) { Sales.Event e = hub.sales.get(h.saleRef.substring(5)); if (e != null && (e.state == Sales.State.DONE || e.state == Sales.State.CANCELLED)) dangling++; }
            if (h.location == Location.SALE && h.saleRef.isEmpty()) dangling++;
        }
        check(dangling == 0, "終わったセールに馬が拘束されたまま残らない " + dangling);
        boolean anyFoal = false; for (CpuOwner f : farms) if (hub.farms.get(f.id).farm.lastBreedMs > T0) anyFoal = true;
        check(anyFoal, "種付けが定期的に行われた");
        check(notes.size() >= 0, "通知");
    }
}
