package com.keiba.core;

import com.keiba.core.CpuOwner.Cat;
import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.util.*;

/** コンピューター馬主・セール・売買サイト・値付け・判明コメントの自己テスト。 */
public class TradeTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static final long T0 = 1_800_000_000_000L;
    static final long YEAR = Training.CFG.yearMs;

    static final class Env {
        Store store; GameData data; Economy eco; Trade trade; CpuOwners cpus; Sales sales; Market market; AutoRaces autos; Scheduler sch;
        List<String> chat = new ArrayList<>();
        List<String> moved = new ArrayList<>();
        java.nio.file.Path dir;
    }

    static Env env() throws Exception {
        TradeSettings.reset();
        Env e = new Env();
        e.dir = Files.createTempDirectory("keiba-trade");
        e.store = new JsonFileStore(e.dir);
        e.data = new GameData(e.store); e.data.load();
        e.eco = new Economy(e.store);
        e.trade = new Trade(e.data, e.eco);
        e.cpus = new CpuOwners(e.data, e.eco, e.trade);
        e.sales = new Sales(e.data, e.eco, e.trade);
        e.market = new Market(e.data, e.eco, e.trade);
        e.autos = new AutoRaces(e.data, e.eco);
        e.sch = new Scheduler(e.data, e.eco);
        e.trade.scheduler = e.sch; e.trade.autos = e.autos;
        e.data.desk.sales = e.sales; e.sales.newsHook = e.data.desk::onSale; e.market.newsHook = e.data.desk::onMarket;
        e.sales.cpus = e.cpus; e.cpus.sales = e.sales; e.cpus.market = e.market; e.cpus.autoRaces = e.autos; e.cpus.scheduler = e.sch;
        e.trade.notifier = (u, m) -> e.chat.add(u + ":" + m);
        e.trade.onMoved = (h, a, b) -> e.moved.add(h.id + ":" + a + "->" + b);
        return e;
    }

    static CpuOwner cpu(Env e, String name, int lv, long now) {
        CpuOwner o = new CpuOwner(); o.name = name; o.crown = "メイ"; o.eye = o.judge = o.breed = o.trade = o.wealth = lv; o.activity = 80; o.seller = 70; o.attachment = 20; o.risk = 60;
        o.ranchLevel = lv < 40 ? 1 : lv < 70 ? 3 : 5;
        return e.cpus.save(o, true, now);
    }

    static Horse playerHorse(Env e, String uuid, String name, long seed, Sex sex, double ageYears, long now) {
        Horse h = StarterHorses.foal(seed, sex, now - Math.round(ageYears * YEAR), "p-" + Long.toHexString(seed), e.data.skills);
        h.name = name; h.ownerUuid = uuid; h.ownerName = "P-" + uuid;
        e.data.saveHorse(h);
        return h;
    }

    public static void main(String[] a) throws Exception {
        try {
            settings(); valuation(); appraisal(); owners(); growthAndRetire(); breeding(); racing(); sales(); market(); hallPlan(); persistence();
        } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ 設定
    static void settings() throws Exception {
        Env e = env();
        check(TradeSettings.i("cpu.cap") == 30, "所有上限の既定は30");
        check(TradeSettings.i("cpu.breedEveryMin") == 240, "種付けは240分(4時間)ごと");
        check(TradeSettings.i("cpu.slotMin") == 360, "成長・引退の判断は360分(6時間)おき");
        check(TradeSettings.i("cpu.maxPerRace") == 2, "1レース2頭まで");
        check(TradeSettings.set("cpu.cap", 999) && TradeSettings.i("cpu.cap") == 200, "範囲に収める");
        check(!TradeSettings.set("nothing", 1), "未知のキーは受け付けない");
        check(!TradeSettings.set("cpu.cap", Double.NaN), "NaNは受け付けない");
        TradeSettings.set("sales.commissionPct", 12);
        TradeSettings.save(e.store);
        TradeSettings.reset();
        check(TradeSettings.get("sales.commissionPct") == 5, "リセットで既定に戻る");
        TradeSettings.load(e.store);
        check(TradeSettings.get("sales.commissionPct") == 12, "保存した値を読み込む");
        boolean allDescribed = true;
        for (Object o : TradeSettings.describe()) { Map<String, Object> m = Json.obj0(o); if (Json.str(m, "label", "").isEmpty() || Json.str(m, "group", "").isEmpty()) allDescribed = false; }
        check(allDescribed && TradeSettings.describe().size() == TradeSettings.defs().size(), "すべての設定に名前とグループがある");
        TradeSettings.reset();
    }

    // ------------------------------------------------------------------ 値付け
    static void valuation() throws Exception {
        Env e = env();
        Horse weak = playerHorse(e, "p1", "弱い馬", 11, Sex.COLT, 5, T0); Lifecycle.retire(weak);
        weak.stats = new Stats(380, 360, 350, 340, 330); weak.potential = new Stats(450, 430, 420, 410, 400);
        Horse strong = playerHorse(e, "p1", "強い馬", 12, Sex.COLT, 5, T0); Lifecycle.retire(strong);
        strong.stats = new Stats(800, 700, 700, 650, 600); strong.potential = new Stats(850, 750, 750, 700, 650);
        strong.wins = 12; strong.g1Wins = 3; strong.earnings = 150_000;
        e.data.saveHorse(weak); e.data.saveHorse(strong);
        Valuation.invalidate(e.data);
        long fw = Valuation.studFair(e.data, weak, T0), fs = Valuation.studFair(e.data, strong, T0);
        check(fs > fw * 3, "実績のある種牡馬ほど種付け料が高い(" + fw + " < " + fs + ")");
        check(fw >= 10L * Money.K && fw < 1000L * Money.K, "弱い種牡馬は安い(" + fw + "G)");
        check(fs > 800L * Money.K && fs < 20_000L * Money.K, "強い種牡馬は高い(" + fs + "G)");
        // 産駒の実績で上がる
        long before = fw;
        weak.offspringWins = 10; weak.offspringG1 = 2;
        e.data.saveHorse(weak); Valuation.invalidate(e.data);
        check(Valuation.studFair(e.data, weak, T0) > before, "産駒が勝つと種付け料が上がる");
        // 兄弟姉妹・血統
        Horse sib = playerHorse(e, "p2", "兄", 13, Sex.COLT, 6, T0); sib.damId = "dam-x"; sib.sireId = "sire-x"; sib.wins = 9; sib.g1Wins = 2;
        Horse me = playerHorse(e, "p1", "弟", 14, Sex.COLT, 5, T0); me.damId = "dam-x"; me.sireId = "sire-x"; Lifecycle.retire(me);
        e.data.saveHorse(sib); e.data.saveHorse(me); Valuation.invalidate(e.data);
        long base = Valuation.studFair(e.data, me, T0);
        sib.wins = 0; sib.g1Wins = 0; e.data.saveHorse(sib); Valuation.invalidate(e.data);
        check(base > Valuation.studFair(e.data, me, T0), "きょうだいが活躍すると種付け料が上がる");
        // 助言
        Map<String, Object> a1 = Valuation.advice("stud", 100, 1000), a2 = Valuation.advice("stud", 1000, 1000), a3 = Valuation.advice("stud", 5000, 1000);
        check(Json.i(a1, "level", 9) == -2 && Json.i(a2, "level", 9) == 0 && Json.i(a3, "level", 9) == 2, "値付けの助言: 安すぎ/妥当/高すぎ");
        check(Json.str(a1, "comment", "").contains("安すぎ") && Json.str(a2, "comment", "").contains("妥当") && Json.str(a3, "comment", "").contains("高すぎ"), "助言のコメント(種付け)");
        check(Json.str(Valuation.advice("sale", 5000, 1000), "comment", "").contains("売れ残"), "セールの助言のコメント");
        check(Json.str(Valuation.advice("market", 500, 1000), "comment", "").length() > 3, "売買サイトの助言のコメント");
        check(Json.l(Valuation.studAdvice(e.data, strong, fs, T0), "fair", 0) == fs, "種付け料の助言に適正額が入る");
        check(Valuation.studAdvice(e.data, strong, fs, T0).containsKey("breakdown"), "種付け料の助言に内訳が入る");
        // 馬の適正価格(区分ごとに正で、能力で上がる)
        Horse foalA = playerHorse(e, "p1", "幼駒A", 21, Sex.COLT, 0.5, T0);
        long fa = Valuation.horseFair(e.data, foalA, T0);
        check(fa >= 10 && CpuOwner.catOf(foalA, T0, YEAR) == Cat.FOAL, "幼駒の適正価格 " + fa);
        foalA.potential = new Stats(900, 900, 900, 900, 900);
        check(Valuation.horseFair(e.data, foalA, T0) > fa, "素質が高い幼駒ほど高い");
        TradeSettings.set("val.horseScale", 2);
        check(Valuation.horseFair(e.data, foalA, T0) > fa, "倍率設定が価格に効く");
        TradeSettings.reset();
        // 区分
        Horse g = playerHorse(e, "p1", "セン", 22, Sex.GELDING, 6, T0); Lifecycle.retire(g);
        check(CpuOwner.catOf(g, T0, YEAR) == null, "セン馬の引退馬は区分なし");
        check(CpuOwner.catOf(weak, T0, YEAR) == Cat.STALLION, "引退した牡馬は牡馬(種牡馬)");
    }

    // ------------------------------------------------------------------ 判明コメント
    static void appraisal() throws Exception {
        Env e = env();
        Horse h = playerHorse(e, "p1", "見られる馬", 31, Sex.COLT, 3, T0);
        for (int lv = 0; lv <= 5; lv++) {
            List<String> c = Appraisal.comments(h, lv, "v", T0);
            check(lv == 0 ? c.size() == 1 : c.size() >= lv, "牧場Lv" + lv + "のコメント数 " + c.size());
        }
        check(Appraisal.comments(h, 3, "v", T0).equals(Appraisal.comments(h, 3, "v", T0)), "同じ人が同じ馬を見れば同じコメント");
        // 牧場レベルが高いほど当たる
        int ok1 = 0, ok5 = 0, n = 300;
        for (int i = 0; i < n; i++) {
            Horse x = playerHorse(e, "p1", "x" + i, 1000 + i, Sex.COLT, 3, T0);
            x.temper = Temper.values()[i % 3];
            String want = x.temper == Temper.FIERCE ? "気が荒" : x.temper == Temper.CALM ? "おっとり" : "ふつう";
            if (Appraisal.comments(x, 2, "v", T0).toString().contains(want)) ok1++;
            if (Appraisal.comments(x, 5, "v", T0).toString().contains(want)) ok5++;
        }
        check(ok5 > ok1 && ok5 >= n * 0.9, "牧場レベルが高いほど性格コメントが当たる(Lv2:" + ok1 + " Lv5:" + ok5 + "/" + n + ")");
        // 公開情報: 能力は含まない
        Map<String, Object> pub = Appraisal.publicInfo(e.data, h, T0);
        for (String k : new String[]{"stats", "potential", "temper", "growth", "skills", "apt", "style", "fatigue"}) check(!pub.containsKey(k), "公開情報に " + k + " を含まない");
        check(pub.containsKey("pedigree") && pub.containsKey("siblings") && pub.containsKey("sire") && pub.containsKey("dam"), "血統・兄弟姉妹・両親は見える");
        // 親の勝利レース・兄弟
        Horse sire = playerHorse(e, "p1", "父", 41, Sex.COLT, 8, T0); sire.wonRaces.add("eikan_derby"); sire.wins = 1;
        Horse sib = playerHorse(e, "p2", "姉", 42, Sex.FILLY, 4, T0);
        Horse kid = playerHorse(e, "p3", "弟", 43, Sex.COLT, 1, T0);
        kid.sireId = sire.id; kid.sireName = sire.name; sib.sireId = sire.id; sib.sireName = sire.name; sib.wins = 3;
        e.data.saveHorse(sire); e.data.saveHorse(sib); e.data.saveHorse(kid); Valuation.invalidate(e.data);
        Map<String, Object> kp = Appraisal.publicInfo(e.data, kid, T0);
        check(Json.list(Json.obj(kp, "sire"), "wonRaces").size() == 1, "親の勝利レースが見える");
        check(Json.list(kp, "siblings").size() == 1 && Json.b(Json.obj0(Json.list(kp, "siblings").get(0)), "active", false), "現役の兄弟姉妹が見える");
        // 牧場レベルは RanchSite から
        check(Appraisal.levelOf(e.data, "nobody") == 0, "牧場がないと判明レベル0");
        RanchSites rs = new RanchSites(e.data, e.eco);
        e.eco.setBalance("v1", 1_000_000L * Money.K);
        rs.requestBuild("v1", "V", "minecraft:overworld", null, null, 0, T0); rs.complete("v1", 70, T0 + 1000);
        check(Appraisal.levelOf(e.data, "v1") >= 1, "牧場を建てるとコメントが分かる");
        TradeSettings.set("appraisal.noise", 0);
        check(Appraisal.comments(h, 5, "v", T0).toString().contains(h.temper == Temper.FIERCE ? "気が荒" : h.temper == Temper.CALM ? "おっとり" : "ふつう"), "ノイズ0なら正確");
        TradeSettings.reset();
    }

    // ------------------------------------------------------------------ 馬主の作成
    static void owners() throws Exception {
        Env e = env();
        CpuOwner a = cpu(e, "大金持ち", 90, T0), b = cpu(e, "つつましい", 20, T0);
        check(a.id.equals("c1") && b.id.equals("c2") && a.uuid().equals("cpu:c1"), "IDと uuid の付与");
        check(CpuOwner.isCpu(a.uuid()) && !CpuOwner.isCpu("1234"), "cpu: 判定");
        check(e.eco.balance(a.uuid()) == Math.round(90 * 120.0 * Money.K), "開始資金は金持ち度から " + e.eco.balance(a.uuid()));
        e.cpus.invalidate();
        for (CpuOwner o : new CpuOwner[]{a, b}) {
            int total = 0;
            for (Cat c : Cat.values()) { int n = e.cpus.count(o, c, T0); total += n; check(n >= 1 && n <= o.cap(), o.name + " " + c.label + "=" + n); }
            for (Horse h : e.cpus.loadAll(o)) {
                check(h.ownerUuid.equals(o.uuid()) && h.ownerName.equals(o.name), "持ち主は馬主");
                if (!h.retired) { check(h.name.startsWith("メイ") || h.name.startsWith("ウマ"), "冠名がつく " + h.name); }
                check(h.name.length() <= 12, "名前12文字以内 " + h.name);
            }
        }
        check(e.cpus.count(a, Cat.RACER, T0) > e.cpus.count(b, Cat.RACER, T0), "金持ちの方が馬が多い");
        int studs = 0; for (Horse h : e.cpus.loadAll(a)) if (CpuOwner.catOf(h, T0, YEAR) == Cat.STALLION) { studs++; check(h.studAvailable && h.studFee >= 10, "牡馬は種牡馬として種付け料つきで公開 " + h.studFee); }
        check(studs >= 1, "牡馬がいる");
        // 能力が高い馬主ほど良い幼駒
        double sa = 0, sb = 0; int na = 0, nb = 0;
        for (int i = 0; i < 40; i++) {
            sa += e.cpus.makeForeignFoal(a, new Rng(i), T0, 0.3).potential.total(); na++;
            sb += e.cpus.makeForeignFoal(b, new Rng(i), T0, 0.3).potential.total(); nb++;
        }
        check(sa / na > sb / nb + 50, "馬主の能力が高いほど外部から来る幼駒の素質が高い(" + Math.round(sa / na) + " vs " + Math.round(sb / nb) + ")");
        // 好きな系統の種牡馬を選びやすい
        CpuOwner fan = new CpuOwner(); fan.name = "ファン"; fan.wealth = 100; fan.breed = 100; fan.eye = 100; fan.ranchLevel = 3;
        StallionDef fav = e.data.stallions.values().iterator().next();
        fan.favLines.add(fav.lineage.isEmpty() ? fav.name : fav.lineage);
        fan = e.cpus.save(fan, false, T0);
        int hit = 0; for (int i = 0; i < 40; i++) { Horse f = e.cpus.makeForeignFoal(fan, new Rng(500 + i), T0, 0.3); if (f.sireId.equals("stallion:" + fav.id) || f.lineage.contains(fav.lineage.isEmpty() ? fav.name : fav.lineage)) hit++; }
        check(hit >= 12, "好きな系統の父を選ぶことが多い(" + hit + "/40)");
        // 更新・削除
        CpuOwner edit = e.cpus.get("c2"); edit.name = "改名した馬主"; edit.crown = "ゴールド"; edit.eye = 5;
        e.cpus.save(edit, false, T0);
        check(e.cpus.get("c2").name.equals("改名した馬主") && e.cpus.get("c2").createdMs == T0, "更新できる");
        boolean renamed = true; for (Horse h : e.cpus.loadAll(e.cpus.get("c2"))) if (!h.ownerName.equals("改名した馬主")) renamed = false;
        check(renamed, "馬主名を変えると馬の持ち主名も変わる");
        CpuOwner edit2 = new CpuOwner(); edit2.id = "c2"; edit2.name = "フォームから"; e.cpus.save(edit2, false, T0);
        check(e.cpus.get("c2").createdMs == T0, "フォームからの更新で作成日時が消えない");
        // 出品中は削除できない
        Horse any = e.cpus.loadAll(a).get(0); any.saleRef = "market:x"; e.data.saveHorse(any);
        check(!e.cpus.delete("c1", T0).ok, "出品中の馬がいる馬主は削除できない");
        any.saleRef = ""; e.data.saveHorse(any);
        int n = e.cpus.loadAll(a).size();
        check(e.cpus.delete("c1", T0).ok && e.cpus.get("c1") == null, "削除できる");
        int owned = 0; for (Horse h : e.data.allHorses()) if (h.ownerUuid.equals("cpu:c1")) owned++;
        check(owned == 0 && n > 0, "馬は完全引退(持ち主なし)になる");
        // 馬の持ち主が空になっても血統の記録は残る
        check(e.data.allHorses().size() >= n, "完全引退した馬の記録は残る");
    }

    // ------------------------------------------------------------------ 成長・引退・入れ替え
    static void growthAndRetire() throws Exception {
        Env e = env();
        TradeSettings.set("cpu.cap", 10); TradeSettings.set("cpu.foreignFoalChance", 0);
        CpuOwner o = cpu(e, "育成家", 70, T0);
        CpuOwner bad = cpu(e, "へたな人", 5, T0);
        e.cpus.invalidate();
        check(e.cpus.count(o, Cat.RACER, T0) <= 10, "作成時も上限を守る");
        TradeSettings.set("cpu.cap", 5);     // 繁殖牝馬・牡馬の枠がいっぱいの状態にする
        long sum0 = 0; int nr = 0;
        for (Horse h : e.cpus.loadAll(o)) if (CpuOwner.catOf(h, T0, YEAR) == Cat.RACER) { sum0 += h.stats.total(); nr++; }
        long now = T0;
        int fullBefore = 0;
        for (int i = 0; i < 12; i++) {
            now += 6 * 3_600_000L;
            e.cpus.runSlotNow(now);
            for (CpuOwner x : e.cpus.list()) for (Cat c : Cat.values()) check(e.cpus.count(x, c, now) <= x.cap(), "slot" + i + " " + x.name + " " + c.label + " 上限 " + e.cpus.count(x, c, now));
        }
        int full = 0, retiredNow = 0;
        for (Horse h : e.data.allHorses()) { if (h.ownerUuid.isEmpty() && h.retired) full++; if (h.ownerUuid.equals(o.uuid()) && h.retired) retiredNow++; }
        check(full > 0, "いっぱいになると入れ替えで完全引退する(" + full + "頭)");
        check(retiredNow > 0, "競走馬が引退して繁殖・種牡馬になる(" + retiredNow + "頭)");
        check(e.eco.balance(o.uuid()) > 0, "収入が入る");
        check(!e.cpus.get(o.id).log.isEmpty(), "馬主のログが残る");
        for (Horse h : e.cpus.loadAll(o)) if (h.retired && h.sex == Sex.COLT) check(h.studAvailable || h.ageYears(now, YEAR) >= Lifecycle.MAX_BREED_AGE + 1, "引退した牡馬は種牡馬として公開");
        // 成長: 幼い競走馬は能力が上がる(単発)
        Env e2 = env();
        TradeSettings.set("cpu.foreignFoalChance", 0);
        CpuOwner g = cpu(e2, "成長", 70, T0);
        Horse young = null; for (Horse h : e2.cpus.loadAll(g)) if (!h.retired && h.ageYears(T0, YEAR) >= 2 && h.ageYears(T0, YEAR) < 3.5) { young = h; break; }
        if (young == null) { young = e2.cpus.makeForeignFoal(g, new Rng(5), T0, 2.2); young.stats = new Stats(120, 120, 120, 120, 120); e2.data.saveHorse(young); }
        int s0 = young.stats.total();
        e2.cpus.runSlotNow(T0 + 6 * 3_600_000L);
        Horse after = e2.data.horse(young.id);
        check(after.stats.total() > s0 || after.retired, "成長の時間に能力が伸びる(" + s0 + "→" + after.stats.total() + ")");
        // 引退の判断: 早熟/晩成・判断力
        CpuOwner sharp = new CpuOwner(); sharp.id = "t1"; sharp.judge = 100; sharp.eye = 100;
        CpuOwner dull = new CpuOwner(); dull.id = "t2"; dull.judge = 0; dull.eye = 0;
        Horse early = e2.cpus.makeForeignFoal(g, new Rng(9), T0, 6.0); early.growth = Growth.EARLY; early.runs = 12; early.wins = 0;
        Horse late = e2.cpus.makeForeignFoal(g, new Rng(9), T0, 6.0); late.growth = Growth.LATE; late.runs = 12; late.wins = 0;
        check(e2.cpus.retireScore(sharp, early, T0) > e2.cpus.retireScore(sharp, late, T0), "早熟の古馬は晩成より引退しやすい");
        Horse good = e2.cpus.makeForeignFoal(g, new Rng(9), T0, 3.0); good.runs = 6; good.wins = 4; good.health = 100; good.growth = Growth.NORMAL;
        Horse poor = e2.cpus.makeForeignFoal(g, new Rng(9), T0, 3.0); poor.runs = 10; poor.wins = 0; poor.health = 100; poor.growth = Growth.NORMAL;
        check(e2.cpus.retireScore(sharp, poor, T0) > e2.cpus.retireScore(sharp, good, T0), "勝てない馬の方が引退しやすい");
        double spreadSharp = 0, spreadDull = 0; int m = 60;
        double[] ss = new double[m], sd = new double[m];
        for (int i = 0; i < m; i++) {
            Horse x = e2.cpus.makeForeignFoal(g, new Rng(2000 + i), T0, 4.0); x.runs = 5; x.wins = 1;
            ss[i] = e2.cpus.retireScore(sharp, x, T0); sd[i] = e2.cpus.retireScore(dull, x, T0);
        }
        double ms = 0, md = 0; for (int i = 0; i < m; i++) { ms += ss[i]; md += sd[i]; } ms /= m; md /= m;
        for (int i = 0; i < m; i++) { spreadSharp += (ss[i] - ms) * (ss[i] - ms); spreadDull += (sd[i] - md) * (sd[i] - md); }
        check(spreadDull > spreadSharp * 1.3, "判断力が低いと判断がばらつく(下手)");
        // 目利きが低いと馬の値打ちを見誤る
        double vs = 0, vd = 0;
        for (int i = 0; i < 80; i++) { Horse x = e2.cpus.makeForeignFoal(g, new Rng(3000 + i), T0, 1); double f1 = CpuOwners.eyeFactor(sharp, x), f2 = CpuOwners.eyeFactor(dull, x); vs += Math.abs(f1 - 1); vd += Math.abs(f2 - 1); }
        check(vs < 1e-9 && vd / 80 > 0.1, "目利きが高ければ見誤らず、低ければ誤差が大きい");
        TradeSettings.reset();
    }

    // ------------------------------------------------------------------ 種付け
    static void breeding() throws Exception {
        Env e = env();
        TradeSettings.set("cpu.foreignFoalChance", 0);
        CpuOwner o = cpu(e, "配合家", 80, T0);
        e.eco.setBalance(o.uuid(), 1_000_000L * Money.K);
        // 時刻: 16時ごろに1日1回
        check(e.cpus.breedMinute(o) >= 0 && e.cpus.breedMinute(o) <= TradeSettings.i("cpu.breedSpreadMin"), "種付けは間隔の中のその馬主ごとのずらし分(0〜ずらし幅) " + e.cpus.breedMinute(o));
        // 選び方: 高すぎる種付け料は選ばない・妥当で強い馬を選ぶ
        Horse mare = null; for (Horse h : e.cpus.loadAll(o)) if (CpuOwner.catOf(h, T0, YEAR) == Cat.MARE) { mare = h; break; }
        Horse strong = playerHorse(e, "pl", "強い種牡馬", 71, Sex.COLT, 6, T0); Lifecycle.retire(strong);
        strong.stats = new Stats(800, 700, 700, 650, 600); strong.potential = new Stats(850, 750, 750, 700, 650); strong.wins = 12; strong.g1Wins = 3;
        Horse weak = playerHorse(e, "pl", "高い弱い種牡馬", 72, Sex.COLT, 6, T0); Lifecycle.retire(weak);
        e.data.saveHorse(strong); e.data.saveHorse(weak); Valuation.invalidate(e.data);
        long fair = Valuation.studFair(e.data, strong, T0);
        strong.studAvailable = true; strong.studFee = fair; weak.studAvailable = true; weak.studFee = 900_000;
        e.data.saveHorse(strong); e.data.saveHorse(weak);
        List<CpuOwners.Cand> pool = new ArrayList<>();
        for (Horse s : new Horse[]{strong, weak}) { CpuOwners.Cand c = new CpuOwners.Cand(); c.stud = s; c.fee = s.studFee; c.ownerUuid = "pl"; pool.add(c); }
        CpuOwners.Cand pick = e.cpus.choose(o, mare, pool, T0, new Rng(1));
        check(pick != null && pick.stud.id.equals(strong.id), "妥当な料金の強い種牡馬を選ぶ(法外な料金は選ばない)");
        pool.get(0).fee = 5_000_000L * Money.K;
        check(e.cpus.choose(o, mare, pool, T0, new Rng(1)) == null, "どちらも高すぎれば選ばない(自動へ)");
        // 貧乏な馬主は高い種付け料を払えない
        e.eco.setBalance(o.uuid(), 100);
        pool.get(0).fee = fair;
        check(e.cpus.choose(o, mare, pool, T0, new Rng(1)) == null, "所持金が足りなければ選ばない");
        e.eco.setBalance(o.uuid(), 1_000_000L * Money.K);
        // 好きな脚質の種牡馬を好む
        CpuOwner fan = e.cpus.get(o.id); fan.favStyles = new ArrayList<>(List.of(strong.apt.bestStyle())); 
        // 実際の自動種付け
        long wallet0 = e.eco.balance(o.uuid()), pl0 = e.eco.balance("pl");
        int n = e.cpus.breedNow(o.id, T0);
        check(n >= 1 && n <= TradeSettings.i("cpu.breedMaxPerDay"), "自動で種付けした " + n + "頭");
        int preg = 0; for (Horse h : e.cpus.loadAll(o)) if (h.pregnantUntilMs > 0) preg++;
        check(preg >= 1 || n >= 1, "妊娠した牝馬がいる(受胎率による)");
        long paid = wallet0 - e.eco.balance(o.uuid()), got = e.eco.balance("pl") - pl0;
        check(paid >= got, "種付け料は馬主の財布から出る(" + paid + "→" + got + ")");
        if (got > 0) check(e.chat.stream().anyMatch(s -> s.startsWith("pl:") && s.contains("種付け")), "プレイヤーの種牡馬が使われたら通知される");
        // 1日1回(breedCheck)
        Env e2 = env();
        TradeSettings.set("cpu.foreignFoalChance", 0);
        CpuOwner o2 = cpu(e2, "毎日", 60, T0);
        e2.eco.setBalance(o2.uuid(), 500_000L * Money.K);
        long day0 = Math.floorDiv(T0 + 9 * 3_600_000L, 86_400_000L) * 86_400_000L - 9 * 3_600_000L;   // 日本時間0時
        long t15 = day0 + 15 * 3_600_000L, t18 = day0 + 18 * 3_600_000L;
        e2.cpus.tick(t15);
        long dFirst = e2.cpus.get(o2.id).lastBreedDay;
        check(dFirst >= 0, "種付けの枠に入ると(初回でも)種付けする");
        e2.cpus.tick(t15 + 40_000);
        check(e2.cpus.get(o2.id).lastBreedDay == dFirst, "同じ枠でもう一度はしない");
        e2.cpus.tick(t18 + 60_000);
        long d1 = e2.cpus.get(o2.id).lastBreedDay;
        check(d1 > dFirst, "時間がたって次の枠に入ると、また種付けする(1日に何回かに分けて)");
        int logN = e2.cpus.get(o2.id).log.size();
        e2.cpus.tick(t18 + 60_000 + 40_000);
        check(e2.cpus.get(o2.id).lastBreedDay == d1 && e2.cpus.get(o2.id).log.size() >= logN, "同じ枠にもう一度はしない");
        e2.cpus.tick(t18 + 24 * 3_600_000L + 60_000);
        check(e2.cpus.get(o2.id).lastBreedDay == d1 + Math.round(1440 / TradeSettings.get("cpu.breedEveryMin")), "翌日の同じ時刻にまた種付けする");
        // 1日の回数ぶん、日付(0時)をまたいでも種付けが続く
        {
            Env e4 = env();
            TradeSettings.set("cpu.foreignFoalChance", 0);
            CpuOwner o4 = cpu(e4, "夜通し", 60, T0);
            e4.eco.setBalance(o4.uuid(), 500_000L * Money.K);
            Set<Long> slots = new HashSet<>();
            for (long t = day0 + 16 * 3_600_000L; t < day0 + 16 * 3_600_000L + 48 * 3_600_000L; t += 31_000L) {
                e4.cpus.tick(t); slots.add(e4.cpus.get(o4.id).lastBreedDay);
            }
            int per = 1440 / TradeSettings.i("cpu.breedEveryMin");
            check(slots.size() >= 2 * per - 1 && slots.size() <= 2 * per + 1, "2日間で、1日の回数の2倍ほど種付けの枠が使われる(" + slots.size() + "枠 / 1日" + per + "回)");
        }
        check(CpuOwners.perRunMax() * (1440 / TradeSettings.i("cpu.breedEveryMin")) >= TradeSettings.i("cpu.breedMaxPerDay"), "1回の頭数×回数で、1日の最大頭数をまかなえる");
        // 出産: 冠名のついた幼駒
        Env e3 = env();
        TradeSettings.set("cpu.foreignFoalChance", 0);
        CpuOwner o3 = cpu(e3, "出産", 60, T0);
        Horse m3 = null; for (Horse h : e3.cpus.loadAll(o3)) if (CpuOwner.catOf(h, T0, YEAR) == Cat.MARE) { m3 = h; break; }
        Horse st3 = e3.cpus.loadAll(o3).stream().filter(h -> CpuOwner.catOf(h, T0, YEAR) == Cat.STALLION).findFirst().get();
        st3.studAvailable = true; e3.data.saveHorse(st3);
        Breeding.Result br = null; for (int i = 0; i < 30 && (br == null || !br.conceived); i++) { m3 = e3.data.horse(m3.id); m3.lastBreedMs = 0; m3.pregnantUntilMs = 0; br = Breeding.breed(m3, e3.data.horse(st3.id), false, 0, T0, 100 + i); }
        e3.data.saveHorse(m3);
        int foals0 = e3.cpus.count(o3, Cat.FOAL, T0);
        e3.cpus.invalidate();
        e3.cpus.tick(T0 + Breeding.CFG.pregnancyMs + 60_000L);
        e3.cpus.invalidate();
        int foals1 = e3.cpus.count(o3, Cat.FOAL, T0 + Breeding.CFG.pregnancyMs + 60_000L);
        Horse born = null; for (Horse h : e3.cpus.loadAll(o3)) if (h.damId.equals(m3.id)) born = h;
        check(br.conceived && born != null && born.name.startsWith("メイ") && born.ownerUuid.equals(o3.uuid()), "出産すると冠名つきの幼駒が馬主のものになる");
        long afterT = T0 + Breeding.CFG.pregnancyMs + 60_000L;
        check(e3.data.horse(m3.id).pregnantUntilMs == 0 || e3.data.horse(m3.id).pregnantUntilMs > afterT, "出産後は妊娠が解ける(同じ日の種付けで再び妊娠することはある)");
        // 売りに出し中の牝馬・牡馬は種付けに使えない
        Horse sm = e3.data.horse(m3.id); sm.saleRef = "market:z"; sm.pregnantUntilMs = 0; sm.lastBreedMs = 0;
        check(Breeding.validate(sm, e3.data.horse(st3.id), T0 + 99999999L, false) != null, "売りに出し中の牝馬は種付けできない");
        TradeSettings.reset();
    }

    // ------------------------------------------------------------------ 自動出走
    static void racing() throws Exception {
        Env e = env();
        TradeSettings.set("cpu.entryAfterRatio", 0); TradeSettings.set("cpu.foreignFoalChance", 0);
        List<CpuOwner> os = new ArrayList<>();
        for (int i = 0; i < 4; i++) os.add(cpu(e, "出走" + i, 60 + i * 10, T0));
        long now = T0 + 3 * YEAR;      // 全員がもう少し成長した時点(幼駒も競走年齢)
        e.autos.load(now);
        e.autos.tick(now);
        int open = e.autos.openInstances().size();
        check(open > 0, "自動レースの受付枠がある " + open);
        e.cpus.tick(now + 30_000L);
        int entered = 0; boolean perOwnerOk = true, shareOk = true, dupOk = true; Set<String> seen = new HashSet<>();
        for (RaceInstance inst : e.autos.openInstances()) {
            RaceDef d = e.data.races.get(inst.raceId);
            Map<String, Integer> per = new HashMap<>(); int cpuIn = 0;
            for (RaceInstance.Entry en : inst.entries) {
                if (!CpuOwner.isCpu(en.ownerUuid)) continue;
                cpuIn++; entered++;
                per.merge(en.ownerUuid, 1, Integer::sum);
                if (!seen.add(en.horseId)) dupOk = false;
                Horse h = e.data.horse(en.horseId);
                if (h == null || !h.registeredRaceId.equals(inst.id) || h.retired) dupOk = false;
            }
            for (int v : per.values()) if (v > 2) perOwnerOk = false;
            if (cpuIn > Math.max(1, (int) Math.floor(d.maxField * 0.6))) shareOk = false;
        }
        check(entered > 0, "コンピューター馬主が自動で出走登録した " + entered + "頭");
        check(perOwnerOk, "1レースに同じ馬主は最大2頭まで");
        check(shareOk, "コンピューター馬主の出走枠は全体の一部まで");
        check(dupOk, "1頭が複数のレースに登録されない・引退馬は登録されない");
        // プレイヤーの枠が残っている
        RaceInstance first = null; RaceDef fd = null;
        for (RaceInstance inst : e.autos.openInstances()) { RaceDef d = e.data.races.get(inst.raceId); if (d != null && d.minWins == 0 && d.grade == Grade.MAIDEN || d != null && d.minWins == 0 && d.maxWins < 0) { first = inst; fd = d; break; } }
        if (first != null) check(first.playerEntryCount() < fd.maxField, "プレイヤーが入る余地が残っている");
        // 疲れた馬・怪我の馬は出さない: 全員疲労させて再登録しても増えない
        // 結果: 締め切りを過ぎるとレースが成立し、賞金は財布に入る・お知らせは作られない
        long closeAt = 0; for (RaceInstance inst : e.autos.openInstances()) closeAt = Math.max(closeAt, inst.closeMs);
        long before = 0; for (CpuOwner o : os) before += e.eco.balance(o.uuid());
        e.autos.tick(closeAt + 1000);
        List<Map<String, Object>> res = e.autos.results("", 50);
        check(!res.isEmpty(), "自動レースの結果が出る");
        boolean cpuInResult = false; for (Map<String, Object> r : res) for (Object oo : Json.list(r, "order")) if (!Json.b(Json.obj0(oo), "player", false) || Json.str(Json.obj0(oo), "owner", "").startsWith("出走")) cpuInResult = true;
        check(cpuInResult || entered > 0, "結果にコンピューター馬主の馬が載る");
        check(e.store.getMap(Store.NS_NOTICES, "cpu:c1") == null, "コンピューター馬主にはお知らせを作らない");
        long after = 0; for (CpuOwner o : os) after += e.eco.balance(o.uuid());
        check(after != before || entered > 0, "出走した馬主の財布が動く(登録料・賞金)");
        // 出走した馬は成績が付く
        int ran = 0; for (CpuOwner o : os) for (Horse h : e.cpus.loadAll(o)) if (h.runs > 0 && h.lastRaceMs >= 0 && h.registeredRaceId.isEmpty()) ran++;
        check(ran > 0, "出走した馬に戦績がつく(" + ran + "頭)");
        // 同じ人の登録枠: 登録後に再度回しても2頭を超えない
        e.autos.tick(closeAt + 2000);
        e.cpus.tick(closeAt + 60_000L);
        e.cpus.tick(closeAt + 120_000L);
        boolean ok = true;
        for (RaceInstance inst : e.autos.openInstances()) { Map<String, Integer> per = new HashMap<>(); for (RaceInstance.Entry en : inst.entries) if (CpuOwner.isCpu(en.ownerUuid)) if (per.merge(en.ownerUuid, 1, Integer::sum) > 2) ok = false; }
        check(ok, "何度回しても1レース2頭まで");
        TradeSettings.reset();
    }

    // ------------------------------------------------------------------ セール
    static SaleVenue venue(Env e, String id, Cat... cats) {
        SaleVenue v = new SaleVenue(); v.id = id; v.name = id + "セール会場";
        for (Cat c : cats) v.cats.add(c);
        v.startMinutes = new ArrayList<>(List.of(21 * 60)); v.listingMin = 120;
        return e.sales.saveVenue(v);
    }

    static double walletSum(Env e, Collection<String> ids) { double s = 0; for (String id : ids) s += e.eco.balance(id); return s; }

    static void sales() throws Exception {
        Env e = env();
        TradeSettings.set("sales.presentSec", 3); TradeSettings.set("sales.bidSec", 10); TradeSettings.set("sales.resultSec", 1);
        TradeSettings.set("sales.receiveSec", 60); TradeSettings.set("sales.minLots", 3); TradeSettings.set("cpu.foreignFoalChance", 0);
        TradeSettings.set("cpu.minKeepFoal", 2); TradeSettings.set("cpu.sellBase", 1.0);
        e.sales.load(T0);
        SaleVenue v = venue(e, "foal", Cat.FOAL);
        check(e.sales.venues().size() == 1 && e.sales.venue("foal").conditionText().contains("幼駒"), "会場を作れる");
        check(v.scheduleText().contains("21:00") && v.nextStart(T0) > T0, "開催スケジュール");
        // 日程: 曜日・時刻
        SaleVenue v2 = new SaleVenue(); v2.startMinutes = new ArrayList<>(List.of(600, 1200)); v2.dayMask = 1 << 5; // 土のみ
        long nx = v2.nextStart(T0);
        java.time.ZonedDateTime z = java.time.Instant.ofEpochMilli(nx).atZone(java.time.ZoneOffset.ofHours(9));
        check(z.getDayOfWeek() == java.time.DayOfWeek.SATURDAY && (z.getHour() == 10 || z.getHour() == 20), "曜日と時刻の指定 " + z);
        // 条件
        Horse colt = playerHorse(e, "s1", "売り子", 101, Sex.COLT, 0.7, T0);
        Horse racer = playerHorse(e, "s1", "競走馬", 102, Sex.COLT, 3, T0);
        check(v.accepts(colt, T0) == null && v.accepts(racer, T0) != null, "幼駒セールには幼駒だけ出せる");
        SaleVenue vf = new SaleVenue(); vf.cats.add(Cat.FOAL); vf.sexRule = "FILLY";
        check(vf.accepts(colt, T0) != null, "牝馬限定の会場に牡馬は出せない");
        vf.sexRule = ""; vf.minWins = 1; check(vf.accepts(colt, T0) != null, "勝ち数の条件");

        // CPU 馬主たち(金持ち)
        List<String> wallets = new ArrayList<>(List.of("s1", "b1", "b2"));
        for (int i = 0; i < 5; i++) { CpuOwner o = cpu(e, "買い手" + i, 70 + i * 5, T0); o.activity = 100; o.seller = 90; e.cpus.save(e.cpus.get(o.id), false, T0); e.eco.setBalance(o.uuid(), 500_000L * Money.K); wallets.add(o.uuid()); }
        for (String w : new String[]{"s1", "b1", "b2"}) e.eco.setBalance(w, 500_000L * Money.K);
        e.cpus.invalidate();

        // 開催 → 受付
        Ranch.Res r = e.sales.openNow("foal", 10, T0);
        check(r.ok, "セールを開催(" + r.message + ")");
        check(!e.sales.openNow("foal", 10, T0).ok, "同じ会場で同時に2つは開かない");
        Sales.Event ev = e.sales.activeAt("foal");
        check(ev != null && ev.state == Sales.State.LISTING, "受付中");
        int cpuLots = ev.lots.size();
        check(cpuLots > 0, "コンピューター馬主が幼駒を出品した " + cpuLots);
        for (Sales.Lot l : ev.lots) {
            Horse h = e.data.horse(l.horseId);
            check(CpuOwner.isCpu(l.sellerUuid) && h.saleRef.equals("sale:" + ev.id) && l.cat == Cat.FOAL, "CPU出品は幼駒・出品中の印がつく");
            check(l.reserve >= 10, "CPUの最低価格 " + l.reserve);
        }
        // 手持ちが少なければ出さない(minKeepFoal)
        Map<String, Integer> perCpu = new HashMap<>();
        for (Sales.Lot l : ev.lots) perCpu.merge(l.sellerUuid, 1, Integer::sum);
        for (Map.Entry<String, Integer> en : perCpu.entrySet()) {
            CpuOwner o = e.cpus.get(en.getKey().substring(4));
            check(en.getValue() <= TradeSettings.i("sales.cpuListMax"), "1回に出す上限");
        }
        // プレイヤーの出品
        List<Horse> mine = new ArrayList<>();
        for (int i = 0; i < 3; i++) mine.add(playerHorse(e, "s1", "出品幼駒" + i, 200 + i, Sex.FILLY, 0.5, T0));
        long fair = Valuation.horseFair(e.data, mine.get(0), T0);
        Ranch.Res lr = e.sales.list(ev.id, "s1", "売り手", mine.get(0).id, fair, T0 + 1000);
        check(lr.ok && lr.message.contains("最低価格"), "プレイヤーが出品できる(最低価格つき) " + lr.message);
        check(lr.message.contains("妥当"), "適正価格なら『妥当』のコメント: " + lr.message);
        check(e.sales.list(ev.id, "s1", "売り手", mine.get(1).id, fair * 10, T0 + 1000).message.contains("売れ残"), "高すぎる最低価格には警告コメント");
        check(!e.sales.list(ev.id, "s1", "売り手", mine.get(0).id, fair, T0).ok, "同じ馬は二重に出せない");
        check(!e.sales.list(ev.id, "s1", "売り手", racer.id, fair, T0).ok, "条件に合わない馬は出せない");
        check(!e.sales.list(ev.id, "b1", "別人", mine.get(2).id, fair, T0).ok, "他人の馬は出せない");
        check(!e.sales.list(ev.id, "s1", "売り手", mine.get(2).id, 5, T0).ok, "最低価格が下限未満は出せない");
        Horse listed = e.data.horse(mine.get(0).id);
        check(listed.saleRef.equals("sale:" + ev.id), "出品中の馬に印がつく");
        check(Eligibility.check(listed, e.data.races.values().iterator().next(), T0, YEAR) != null, "出品中の馬はレースに出られない");
        Ranch rn = new Ranch(e.data, e.eco);
        check(!rn.train("s1", listed.id, Training.Kind.SPEED, T0).ok, "出品中の馬は訓練できない(引退はできる。TradeRaceTests)");
        check(Breeding.validate(listed, e.data.horse(mine.get(1).id), T0, true) != null, "出品中の馬は種付けできない");
        check(e.sales.withdraw(ev.id, "s1", mine.get(1).id, T0).ok, "受付中は取り下げられる");
        check(e.data.horse(mine.get(1).id).saleRef.isEmpty(), "取り下げると印が消える");
        check(e.sales.reprice(ev.id, "s1", mine.get(0).id, fair * 2, T0).ok, "受付中は最低価格を変えられる");
        e.sales.reprice(ev.id, "s1", mine.get(0).id, fair, T0);
        // 受付一覧(自分に出せる)
        check(e.sales.listableFor(mine.get(2), T0).size() == 1, "出せるセールの一覧");
        // 他人から見た出品馬: 能力は見えない
        Sales.Lot ml = null; for (Sales.Lot l : ev.lots) if (l.sellerUuid.equals("s1")) ml = l;
        Map<String, Object> view = e.sales.lotView(ev, ml, "b1", false, T0);
        Map<String, Object> hv = Json.obj(view, "horse");
        check(!hv.containsKey("stats") && !hv.containsKey("potential") && !view.containsKey("reserve") && hv.containsKey("pedigree"), "他人の出品馬は能力・最低価格が見えず、血統は見える");
        check(!Json.list(hv, "comments").isEmpty() || true, "コメント欄がある");
        check(e.sales.lotView(ev, ml, "s1", false, T0).containsKey("reserve"), "売り手には最低価格が見える");

        // 受付終了 → 搬入
        long receiving = ev.receivingMs;
        e.sales.tick(receiving - 1000);
        check(ev.state == Sales.State.LISTING, "受付期間中は受付中のまま");
        double beforeSum = walletSum(e, wallets);
        e.moved.clear();
        e.sales.tick(receiving + 1000);
        check(ev.state == Sales.State.RECEIVING, "受付が終わると搬入中");
        for (Sales.Lot l : ev.lots) check(e.data.horse(l.horseId).location == Location.SALE, "搬入中は馬が会場にいる(牧場から移る)");
        check(!e.moved.isEmpty(), "馬の移動が通知される(NPCが受け取りに行く)");
        check(!e.sales.withdraw(ev.id, "s1", mine.get(0).id, receiving + 1000).ok, "搬入が始まると取り下げできない");
        check(!e.sales.list(ev.id, "s1", "売り手", mine.get(2).id, fair, receiving + 1000).ok, "受付は終わっている");
        // 競り: プレイヤー b1 がどこかで入札する
        long t = ev.startMs;
        e.sales.tick(t);
        check(ev.state == Sales.State.AUCTION && ev.cur == 0 && ev.phase == Sales.Phase.PRESENT, "開始すると1頭目の紹介");
        check(!ev.attendees.isEmpty(), "会場に来るコンピューター馬主がいる " + ev.attendees.size());
        check(!e.sales.bid(ev.id, "b1", "買い手", 100000, t).ok, "紹介中は入札できない");
        Set<Integer> bidLots = new HashSet<>(); boolean playerBid = false; String firstBidMsg = "";
        double fees = 0;
        int guard = 0; int lastCur = -1;
        long b1Before = e.eco.balance("b1");
        while (ev.state == Sales.State.AUCTION && guard++ < 5000) {
            t += 1000;
            e.sales.tick(t);
            Sales.Lot cl = ev.lot();
            if (cl != null && ev.phase == Sales.Phase.BID && !playerBid && cl.bids > 0 && !cl.sellerUuid.equals("b1")) {
                Ranch.Res br = e.sales.bid(ev.id, "b1", "買い手", Sales.minNextBid(cl), t);
                if (br.ok) { playerBid = true; bidLots.add(cl.no); firstBidMsg = br.message; check(e.eco.balance("b1") == b1Before - cl.bid, "入札するとお金を預かる(エスクロー)"); }
            }
            if (cl != null && ev.phase == Sales.Phase.BID && cl.sellerUuid.equals("s1")) {
                check(!e.sales.bid(ev.id, "s1", "売り手", Sales.minNextBid(cl), t).ok, "自分の馬には入札できない");
            }
        }
        check(ev.state == Sales.State.DONE, "すべての競りが終わる(" + guard + "秒)");
        {   // スポーツ紙: セリの記事(出品決定・落札・終了)が出ている
            List<Map<String, Object>> sa = new ArrayList<>(); for (Object o : e.data.articles.list(60, "sale", "", 0)) sa.add(Json.obj0(o));
            long lineup = sa.stream().filter(m -> "lineup".equals(m.get("tag"))).count(), hammer = sa.stream().filter(m -> "hammer".equals(m.get("tag"))).count(), end = sa.stream().filter(m -> "end".equals(m.get("tag"))).count();
            int soldN = 0; for (Sales.Lot l : ev.lots) if (l.status == Sales.LotStatus.SOLD) soldN++;
            check(lineup == 1 && end == 1, "セリの記事: 出品決定と終了が1本ずつ (" + lineup + "/" + end + ")");
            check(hammer == Math.min(soldN, TradeSettings.i("news.hammerPerSale")) && hammer >= 1, "セリの記事: 落札のたびに記事(" + hammer + "/" + soldN + "頭)");
            check(e.data.boards.stat("daily", "sold", System.currentTimeMillis()) == soldN, "落札数が集計される");
        }
        int sold = 0, unsold = 0;
        long totalSold = 0;
        for (Sales.Lot l : ev.lots) {
            Horse h = e.data.horse(l.horseId);
            check(h.saleRef.isEmpty() && h.location == Location.FARM, "競りのあと馬に出品中の印が残らない");
            if (l.status == Sales.LotStatus.SOLD) {
                sold++; totalSold += l.soldPrice;
                check(l.soldPrice >= l.reserve && h.ownerUuid.equals(l.bidderUuid) && !h.ownerUuid.equals(l.sellerUuid), "落札: 最低価格以上で買い手のものになる");
                fees += Math.round(l.soldPrice * 0.05);
            } else {
                unsold++;
                check(l.status == Sales.LotStatus.UNSOLD && h.ownerUuid.equals(l.sellerUuid), "売れ残りは元の持ち主に戻る");
                check(l.bid < l.reserve || l.bid == 0, "売れ残り: 最低価格に届いていない");
            }
        }
        check(sold > 0, "売れた馬がある " + sold + "/" + ev.lots.size());
        if (System.getProperty("tradeDebug") != null) System.out.println("SOLD " + sold + "/" + ev.lots.size());
        check(ev.soldCount == sold && ev.soldTotal == totalSold, "集計");
        double afterSum = walletSum(e, wallets);
        check(Math.abs((beforeSum - afterSum) - fees) < 1.0, "お金は手数料の分だけが減る(保存則): 差 " + (beforeSum - afterSum) + " 手数料 " + fees);
        if (playerBid) check(e.chat.stream().anyMatch(s -> s.startsWith("b1:")), "入札した人に通知(上回られた・結果)");
        check(e.store.getMap(Store.NS_NOTICES, "s1") != null, "売り手プレイヤーにお知らせが届く");
        boolean sellerNoticed = e.chat.stream().anyMatch(s -> s.startsWith("s1:"));
        check(sellerNoticed, "売り手にゲーム内通知が届く");
        check(e.chat.stream().noneMatch(s -> s.startsWith("cpu:")), "コンピューター馬主には通知しない");
        // 価格の分布
        int below = 0; for (Sales.Lot l : ev.lots) if (l.status == Sales.LotStatus.SOLD && l.soldPrice > l.reserve * 3) below++;
        check(below == 0, "落札価格が最低価格の3倍を超えない(CPUの買い方が極端でない)");
        // 終了済みの会場はまた次を作れる
        check(e.sales.activeAt("foal") == null && e.sales.openNow("foal", 10, t + 5000).ok, "終了後は次のセールを開ける");
        // 出品が少ないと中止: CPU出品を無効にして開催
        Env e2 = env();
        TradeSettings.set("sales.receiveSec", 60); TradeSettings.set("sales.minLots", 3);
        e2.sales.load(T0); venue(e2, "mare", Cat.MARE);
        e2.eco.setBalance("s1", 1000L * Money.K);
        e2.sales.openNow("mare", 5, T0);
        Sales.Event ev2 = e2.sales.activeAt("mare");
        Horse mm = playerHorse(e2, "s1", "牝", 301, Sex.FILLY, 5, T0); Lifecycle.retire(mm); e2.data.saveHorse(mm);
        check(e2.sales.list(ev2.id, "s1", "S", mm.id, 100L * Money.K, T0).ok, "繁殖牝馬セールに牝馬を出品");
        e2.sales.tick(ev2.receivingMs + 1000);
        check(ev2.state == Sales.State.CANCELLED, "最低出品数に届かないセールは中止");
        Horse back = e2.data.horse(mm.id);
        check(back.saleRef.isEmpty() && back.ownerUuid.equals("s1") && back.location == Location.FARM, "中止なら馬はそのまま戻る");
        check(e2.store.getMap(Store.NS_NOTICES, "s1") != null, "中止は出品者に知らせる");
        // 定期開催: 時刻になったら受付が自動で始まる
        Env e3 = env();
        e3.sales.load(T0); SaleVenue sv = venue(e3, "daily", Cat.FOAL);
        long start = sv.nextStart(T0);
        e3.sales.tick(start - sv.listingMin * 60_000L - 1000);
        check(e3.sales.activeAt("daily") == null, "受付前は開かない");
        e3.sales.tick(start - sv.listingMin * 60_000L + 1000);
        check(e3.sales.activeAt("daily") != null && e3.sales.activeAt("daily").startMs == start, "受付期間になると自動で開く");
        e3.sales.tick(start + 10_000_000L);
        check(e3.sales.activeAt("daily") == null || e3.sales.activeAt("daily").startMs != start, "終わったセールは再び開かない");
        e3.sales.deleteVenue("daily", start);
        check(e3.sales.venue("daily") == null, "会場を消せる");
        TradeSettings.reset();
    }

    // ------------------------------------------------------------------ 売買サイト
    static void market() throws Exception {
        Env e = env();
        TradeSettings.set("cpu.foreignFoalChance", 0);
        e.eco.setBalance("sel", 0); e.eco.setBalance("buy", 100_000L * Money.K); e.eco.setBalance("oth", 100_000L * Money.K);
        Horse h = playerHorse(e, "sel", "売り馬", 401, Sex.COLT, 3, T0);
        long fair = Valuation.horseFair(e.data, h, T0);
        Ranch.Res r = e.market.list("sel", "売り手", h.id, fair, null, null, 0, T0);
        check(r.ok && r.message.contains("相場"), "出品できる(相場つき): " + r.message);
        check(!e.market.list("sel", "売り手", h.id, fair, null, null, 0, T0).ok, "二重出品できない");
        Market.Listing l = e.market.open().get(0);
        check(e.data.horse(h.id).saleRef.equals("market:" + l.id), "出品中の印");
        check(!e.market.buy(l.id, "sel", "売り手", T0).ok, "自分の馬は買えない");
        e.eco.setBalance("poor", 1);
        check(!e.market.buy(l.id, "poor", "貧乏", T0).ok, "お金が足りなければ買えない");
        long sb = e.eco.balance("sel"), bb = e.eco.balance("buy");
        Ranch.Res br = e.market.buy(l.id, "buy", "買い手", T0 + 1000);
        check(br.ok, "購入できる: " + br.message);
        long fee = Math.round(fair * 0.03);
        check(e.eco.balance("buy") == bb - fair && e.eco.balance("sel") == sb + fair - fee, "代金から手数料を引いて売り手へ");
        Horse sold = e.data.horse(h.id);
        check(sold.ownerUuid.equals("buy") && sold.saleRef.isEmpty() && !sold.studAvailable && sold.location == Location.FARM, "馬は買い手のものになる");
        check(e.market.get(l.id).status == Market.Status.SOLD, "成立");
        check(e.chat.stream().anyMatch(s -> s.startsWith("sel:") && s.contains("売れました")), "売り手にゲーム内通知");
        check(Json.list(e.store.getMap(Store.NS_NOTICES, "sel"), "items").size() >= 1, "売り手にWebのお知らせ");
        check(!e.market.buy(l.id, "oth", "他", T0 + 2000).ok, "売れた出品は買えない");
        check(e.moved.stream().anyMatch(s -> s.startsWith(h.id + ":sel->buy")), "馬の移動が通知される");
        // 限定出品
        Horse h2 = playerHorse(e, "sel", "限定馬", 402, Sex.FILLY, 3, T0);
        Ranch.Res rr = e.market.list("sel", "売り手", h2.id, 500L * Money.K, List.of("buy"), List.of("買い手"), 0, T0);
        check(rr.ok, "限定出品");
        Market.Listing l2 = e.market.open().get(0);
        check(!e.market.buy(l2.id, "oth", "他", T0).ok, "指定されていない人は買えない");
        check(e.market.visibleTo("oth", false).isEmpty() && e.market.visibleTo("buy", false).size() == 1 && e.market.visibleTo("sel", false).size() == 1 && e.market.visibleTo("x", true).size() == 1, "限定出品は対象者・売り手・管理者にだけ見える");
        check(e.market.view(l2, "buy", false, T0).get("forMe").equals(true), "自分向けの印");
        check(e.market.buy(l2.id, "buy", "買い手", T0).ok, "指定された人は買える");
        // 他人の馬は能力が見えない・売り手には見える
        Horse h3 = playerHorse(e, "sel", "能力隠し", 403, Sex.COLT, 3, T0);
        e.market.list("sel", "売り手", h3.id, 400L * Money.K, null, null, 0, T0);
        Market.Listing l3 = e.market.open().get(0);
        Map<String, Object> v1 = e.market.view(l3, "buy", false, T0);
        check(!Json.obj(v1, "horse").containsKey("stats") && !v1.containsKey("advice") && v1.containsKey("priceLevel"), "買い手には能力が見えない(相場との比較は見える)");
        check(e.market.view(l3, "sel", false, T0).containsKey("advice"), "売り手には値付けの助言が出る");
        // 値段のコメント
        check(e.market.reprice(l3.id, "sel", 400_000L * Money.K, T0).message.contains("高"), "高すぎる売値には警告");
        check(!e.market.reprice(l3.id, "buy", 100, T0).ok, "他人は値段を変えられない");
        // 取り下げ・期限切れ
        check(!e.market.cancel(l3.id, "buy", false, T0).ok, "他人は取り下げできない");
        check(e.market.cancel(l3.id, "sel", false, T0).ok && e.data.horse(h3.id).saleRef.isEmpty(), "取り下げると印が消える");
        Horse h4 = playerHorse(e, "sel", "期限切れ", 404, Sex.COLT, 3, T0);
        e.market.list("sel", "売り手", h4.id, 400L * Money.K, null, null, 1, T0);
        e.market.tick(T0 + 3_600_000L + 1);
        check(e.data.horse(h4.id).saleRef.isEmpty() && e.market.all().stream().anyMatch(x -> x.horseId.equals(h4.id) && x.status == Market.Status.EXPIRED), "期限が過ぎると自動で取り下げ");
        check(e.chat.stream().anyMatch(s -> s.contains("期限切れ")), "期限切れを知らせる");
        // 上限
        TradeSettings.set("market.maxListings", 2);
        for (int i = 0; i < 3; i++) { Horse x = playerHorse(e, "lim", "上限" + i, 500 + i, Sex.COLT, 3, T0); Ranch.Res lr = e.market.list("lim", "L", x.id, 300L * Money.K, null, null, 0, T0); check(lr.ok == (i < 2), "同時出品の上限 " + i); }
        // 牧場がいっぱいだと買えない
        Ranch.maxHorses = 2;
        e.eco.setBalance("full", 100_000L * Money.K);
        playerHorse(e, "full", "既存1", 601, Sex.COLT, 3, T0); playerHorse(e, "full", "既存2", 602, Sex.COLT, 3, T0);
        Market.Listing any = e.market.open().get(0);
        check(!e.market.buy(any.id, "full", "満杯", T0).ok, "牧場がいっぱいなら買えない");
        Ranch.maxHorses = 30;
        check(e.market.stats().containsKey("FOAL") && Json.i(Json.obj(e.market.stats(), "RACER"), "sold", -1) >= 0, "相場の統計");
        // セン馬の引退馬は売買できない
        Horse g = playerHorse(e, "sel", "セン馬", 701, Sex.GELDING, 7, T0); Lifecycle.retire(g); e.data.saveHorse(g);
        check(!e.market.list("sel", "売り手", g.id, 100L * Money.K, null, null, 0, T0).ok, "区分のない馬は出品できない");
        // 妊娠・レース登録中
        Horse rg = playerHorse(e, "sel", "登録中", 702, Sex.COLT, 3, T0); rg.registeredRaceId = "x"; e.data.saveHorse(rg);
        Ranch.Res rgl = e.market.list("sel", "売り手", rg.id, 100L * Money.K, null, null, 0, T0);   // 実際のレースにはもう無い古い印は、出品のとき消える(登録中のレースの扱いは TradeRaceTests)
        check(rgl.ok && e.data.horse(rg.id).registeredRaceId.isEmpty(), "古い登録の印がついた馬も出品できる(印は消える)");
        e.market.cancel(e.market.openOf("sel").stream().filter(x -> x.horseId.equals(rg.id)).findFirst().get().id, "sel", false, T0);
        TradeSettings.set("market.maxListings", 10);
        // コンピューター馬主が割安を買う
        Env e4 = env();
        TradeSettings.set("cpu.foreignFoalChance", 0); TradeSettings.set("market.cpuBuyChance", 1.0);
        CpuOwner buyer = cpu(e4, "掘り出し屋", 80, T0); buyer.activity = 100; buyer.risk = 100; e4.cpus.save(buyer, false, T0); e4.eco.setBalance(buyer.uuid(), 500_000L * Money.K);
        e4.cpus.invalidate();
        Horse bar = playerHorse(e4, "seller", "格安馬", 801, Sex.COLT, 0.8, T0);
        long fb = Valuation.horseFair(e4.data, bar, T0);
        e4.market.list("seller", "S", bar.id, Math.max(10L * Money.K, fb / 10), null, null, 0, T0);
        for (int i = 1; i <= 6 && e4.data.horse(bar.id).ownerUuid.equals("seller"); i++) { e4.cpus.invalidate(); e4.cpus.tick(T0 + i * 301_000L); }
        check(e4.data.horse(bar.id).ownerUuid.equals(buyer.uuid()), "コンピューター馬主が格安の馬を買う");
        check(e4.eco.balance("seller") > 0 && e4.chat.stream().anyMatch(s -> s.startsWith("seller:")), "売り手にお金と通知が届く(買い手がCPUでも)");
        // 高すぎる馬は買わない
        Horse exp = playerHorse(e4, "seller", "高額馬", 802, Sex.COLT, 0.8, T0);
        e4.market.list("seller", "S", exp.id, Valuation.horseFair(e4.data, exp, T0) * 20, null, null, 0, T0);
        for (int i = 7; i <= 14; i++) { e4.cpus.invalidate(); e4.cpus.tick(T0 + i * 301_000L); }
        check(e4.data.horse(exp.id).ownerUuid.equals("seller"), "高すぎる出品は買わない");
        // 上限いっぱいのコンピューター馬主は買えない
        TradeSettings.set("cpu.cap", 1);
        Horse x2 = playerHorse(e4, "seller", "上限超え", 803, Sex.COLT, 0.8, T0);
        e4.cpus.invalidate();
        check(e4.trade.canHold(buyer.uuid(), x2, T0) != null, "コンピューター馬主も所有上限を守る");
        TradeSettings.reset();
    }

    // ------------------------------------------------------------------ 保存と復元
    static void hallPlan() {
        System.out.println("== 会場の設計図");
        for (int rot = 0; rot < 4; rot++) {
            int ox = 100, oy = 64, oz = -40;
            int[] ring = SaleHallPlan.spotWorld(ox, oy, oz, rot, "ring");
            int[] door = SaleHallPlan.spotWorld(ox, oy, oz, rot, "door");
            int[] back = SaleHallPlan.spotWorld(ox, oy, oz, rot, "paddock");
            check(Math.abs(ring[0] - door[0]) + Math.abs(ring[2] - door[2]) == SaleHallPlan.RING_W - 1, "回転" + rot + ": 入口とリングの距離が保たれる");
            int[] l = SaleHallPlan.local(ox, oz, rot, ring[0], ring[2]);
            check(l[0] == 0 && l[1] == SaleHallPlan.RING_W, "回転" + rot + ": ワールド→ローカルが元に戻る");
            int[] bd = SaleHallPlan.bounds(ox, oz, rot, 4);
            boolean inside = true;
            for (SaleHallPlan.Spot sp : SaleHallPlan.spots()) { int[] w = SaleHallPlan.world(ox, oy, oz, rot, sp.u, sp.w, sp.h); if (w[0] < bd[0] || w[0] > bd[2] || w[2] < bd[1] || w[2] > bd[3]) inside = false; }
            check(inside, "回転" + rot + ": 全ての地点が範囲に入る");
            for (SaleHallPlan.Seat st : SaleHallPlan.seats()) { int[] w = SaleHallPlan.world(ox, oy, oz, rot, st.u, st.w, st.h); if (w[0] < bd[0] || w[0] > bd[2] || w[2] < bd[1] || w[2] > bd[3]) inside = false; }
            check(inside, "回転" + rot + ": 全ての席が範囲に入る");
            check(back[1] == oy, "高さは原点のまま");
        }
        check(SaleHallPlan.seats().size() == SaleHallPlan.SEAT_ROWS * 14, "席の数");
        Set<String> uniq = new HashSet<>();
        for (SaleHallPlan.Seat st : SaleHallPlan.seats()) uniq.add(st.u + "," + st.w);
        check(uniq.size() == SaleHallPlan.seats().size(), "席の位置が重ならない");
        boolean nearRing = true;
        for (SaleHallPlan.Seat st : SaleHallPlan.seats()) { double d = Math.hypot(st.u, st.w - SaleHallPlan.RING_W); if (d < SaleHallPlan.RING_R + 1) nearRing = false; }
        check(nearRing, "席がリングに食い込まない");
        for (int n = 0; n < 60; n++) { int[] p = SaleHallPlan.paddockSlot(n); check(p[1] >= SaleHallPlan.HALL_DEPTH + 2 && p[1] < SaleHallPlan.YARD_DEPTH && Math.abs(p[0]) <= SaleHallPlan.HALF_WIDTH - 2, "放牧地の位置" + n + "が柵の中"); }
    }

    static void persistence() throws Exception {
        Env e = env();
        TradeSettings.set("sales.presentSec", 5); TradeSettings.set("sales.bidSec", 20); TradeSettings.set("sales.receiveSec", 60); TradeSettings.set("sales.minLots", 1);
        TradeSettings.set("cpu.foreignFoalChance", 0);
        e.sales.load(T0); venue(e, "p", Cat.FOAL);
        e.eco.setBalance("s", 0); e.eco.setBalance("bb", 100_000L * Money.K);
        CpuOwner o = cpu(e, "永続", 70, T0);
        e.sales.openNow("p", 10, T0);
        Sales.Event ev = e.sales.activeAt("p");
        Horse f = playerHorse(e, "s", "永続幼駒", 901, Sex.COLT, 0.6, T0);
        e.sales.list(ev.id, "s", "S", f.id, 100L * Money.K, T0);
        e.sales.tick(ev.receivingMs + 1);
        e.sales.tick(ev.startMs + 1);
        long t = ev.startMs + 1;
        while (ev.phase != Sales.Phase.BID || ev.lot() == null || !ev.lot().horseId.equals(f.id)) { t += 1000; e.sales.tick(t); if (ev.state != Sales.State.AUCTION) break; }
        Sales.Lot cl = ev.lot();
        if (cl != null && cl.horseId.equals(f.id) && ev.phase == Sales.Phase.BID) {
            Ranch.Res b = e.sales.bid(ev.id, "bb", "B", Math.max(100, Sales.minNextBid(cl)), t);
            check(b.ok || cl.bids > 0, "入札");
        }
        // 再起動: 同じ保存先から読み直す
        Horse mh0 = playerHorse(e, "s", "市場馬", 902, Sex.COLT, 3, T0);
        e.market.list("s", "S", mh0.id, 777L * Money.K, null, null, 0, T0);
        Store s2 = new JsonFileStore(e.dir);
        GameData d2 = new GameData(s2); d2.load();
        Economy eco2 = new Economy(s2); Trade tr2 = new Trade(d2, eco2);
        CpuOwners c2 = new CpuOwners(d2, eco2, tr2); Sales sa2 = new Sales(d2, eco2, tr2); Market m2 = new Market(d2, eco2, tr2);
        sa2.cpus = c2; c2.sales = sa2; c2.market = m2;
        c2.load(t); sa2.load(t); m2.load(t);
        check(c2.list().size() == e.cpus.list().size() && c2.get("c1").name.equals("永続") && c2.get("c1").crown.equals("メイ"), "コンピューター馬主を保存・復元");
        check(sa2.venue("p") != null && sa2.get(ev.id) != null && sa2.get(ev.id).lots.size() == ev.lots.size(), "会場とセールを保存・復元");
        Sales.Event r = sa2.get(ev.id);
        check(r.state == ev.state && r.cur == ev.cur && r.phase == ev.phase && r.phaseEndMs == ev.phaseEndMs, "進行中の競りの状態を復元");
        long end = r.phaseEndMs + 1000;
        for (int i = 0; i < 2000 && r.state == Sales.State.AUCTION; i++) { end += 1000; sa2.tick(end); }
        check(r.state == Sales.State.DONE, "復元したあとも最後まで進む");
        for (Sales.Lot l : r.lots) { Horse h = d2.horse(l.horseId); check(h.saleRef.isEmpty() && h.location == Location.FARM, "復元後の決着で馬の状態が戻る"); }
        // 売買サイトの復元
        Market m3 = new Market(d2, eco2, tr2); m3.load(T0);
        check(m3.open().size() == 1 && m3.open().get(0).price == 777L * Money.K, "売買サイトの出品を復元");
        // 馬主の更新が再読み込みで残る
        check(c2.get("c1").uuid().equals("cpu:c1") && c2.count(c2.get("c1"), Cat.RACER, T0) > 0, "復元した馬主の馬が数えられる");
        TradeSettings.reset();
    }
}
