package com.keiba.core;

import com.keiba.core.CpuOwner.Cat;
import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.util.*;

/** 処理を軽くする改善(亡くなった馬の整理・全馬を作り直さない走査・遅延インデックス)と、幼駒が一度に減らない種付けの自己テスト。 */
public class LifeLightTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static final long H = 3_600_000L;

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("LifeLightTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static Horse horse(GameData data, String id, String owner, String breeder, double ageYears, long now, Sex sex) {
        Horse h = StarterHorses.foal(Math.abs(id.hashCode()) + 5L, sex, now - Math.round(ageYears * Training.CFG.yearMs), id, data.skills);
        h.ownerUuid = owner; h.ownerName = "O"; h.breederUuid = breeder; h.name = "馬" + id;
        data.saveHorse(h);
        return h;
    }

    static void run() throws Exception {
        TradeSettings.reset();
        long T0 = TradeTests.T0;
        Training.CFG.yearMs = 8 * H;
        long Y = Training.CFG.yearMs;
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-lifelight"));
        GameData data = new GameData(store); data.load();
        String cpu = CpuOwner.PREFIX + "x";

        // ---- 亡くなった馬の整理
        long now = T0 + 100 * H;
        String[] ids = {"c-old", "c-pl-bred", "c-hof", "c-star", "pl-dead", "c-recent", "c-live", "c-unowned"};
        Horse c1 = horse(data, ids[0], cpu, cpu, 5, now, Sex.COLT);               // 整理される
        Horse c2 = horse(data, ids[1], cpu, "player1", 5, now, Sex.FILLY);        // プレイヤーが生産した馬
        Horse c3 = horse(data, ids[2], cpu, cpu, 5, now, Sex.COLT);               // 殿堂入り
        Horse c4 = horse(data, ids[3], cpu, cpu, 5, now, Sex.COLT);               // 戦績が目立つ
        Horse p1 = horse(data, ids[4], "player1", "player1", 5, now, Sex.COLT);   // プレイヤーの馬
        Horse c5 = horse(data, ids[5], cpu, cpu, 5, now, Sex.COLT);               // 亡くなって間もない
        Horse c6 = horse(data, ids[6], cpu, cpu, 5, now, Sex.COLT);               // 生きている
        Horse c7 = horse(data, ids[7], "", cpu, 5, now, Sex.FILLY);               // 持ち主なしで亡くなった
        for (Horse h : new Horse[]{c1, c2, c3, c4, p1, c7}) { h.deceased = true; h.diedMs = now - 30 * H; }
        c5.deceased = true; c5.diedMs = now - 2 * H;
        c3.hallOfFameMs = now - 40 * H;
        c4.g1Wins = 3; c4.wins = 5;
        for (Horse h : new Horse[]{c1, c2, c3, c4, p1, c5, c7}) data.saveHorse(h);
        int before = data.store.ids(Store.NS_HORSES).size();
        Life.sweep(data, now, Y, null);
        check(data.horse("c-old") == null, "亡くなって24時間たったコンピューター馬の記録は消える");
        check(data.horse("c-unowned") == null, "持ち主なし(コンピューター生産)の馬も消える");
        check(data.horse("c-pl-bred") != null, "プレイヤーが生産した馬は残る");
        check(data.horse("c-hof") != null, "殿堂入りの馬は残る");
        check(data.horse("c-star") != null, "戦績が目立つ馬は残る");
        check(data.horse("pl-dead") != null, "プレイヤーの亡くなった馬は残る");
        check(data.horse("c-recent") != null, "亡くなって間もない馬はまだ残る");
        check(data.horse("c-live") != null, "生きている馬は消えない");
        check(data.store.ids(Store.NS_HORSES).size() == before - 2, "消えたのは2頭だけ: " + (before - data.store.ids(Store.NS_HORSES).size()));
        Life.sweep(data, now + 30 * H, Y, null);
        check(data.horse("c-recent") == null, "時間がたてば、亡くなって間もなかった馬も消える");
        check(data.raw("c-old") == null, "控えからも消える");
        TradeSettings.set("life.purgeDeadHours", 0);
        Horse c8 = horse(data, "c-off", cpu, cpu, 5, now, Sex.COLT); c8.deceased = true; c8.diedMs = now - 900 * H; data.saveHorse(c8);
        Life.sweep(data, now + 30 * H, Y, null);
        check(data.horse("c-off") != null, "設定が0なら消さない");
        TradeSettings.set("life.purgeDeadHours", 24);
        TradeSettings.set("life.purgeKeepScore", 0);
        Life.sweep(data, now + 30 * H, Y, null);
        check(data.horse("c-off") != null, "記録を残す点が0なら、全員が「目立つ」ので消えない");
        TradeSettings.set("life.purgeKeepScore", 8);
        Life.sweep(data, now + 30 * H, Y, null);
        check(data.horse("c-off") == null, "目安に届かなければ消える");

        // ---- 走査を絞っても、引退・死亡は従来どおり
        long t = T0 + 200 * H;
        Horse young = horse(data, "y1", cpu, cpu, 3, t, Sex.COLT);
        Horse oldRacer = horse(data, "o1", cpu, cpu, 10.5, t, Sex.COLT);
        Horse oldRet = horse(data, "o2", cpu, cpu, 12, t, Sex.COLT); oldRet.retired = true; data.saveHorse(oldRet);
        Horse ancient = horse(data, "a1", cpu, cpu, 31, t, Sex.COLT);
        int changed = Life.sweep(data, t, Y, null);
        check(changed >= 2 && changed <= 5, "年齢で引退・寿命の馬が見つかる(前の確認で残した馬も年を取る): " + changed);
        check(data.horse("y1") != null && !data.horse("y1").retired && !data.horse("y1").deceased, "若い馬は変わらない");
        check(data.horse("o1").retired && !data.horse("o1").deceased, "10歳を超えた競走馬は引退する");
        check(!data.horse("o2").deceased, "引退済みで寿命前の馬は何も起きない");
        check(data.horse("a1").deceased, "寿命を超えた馬は亡くなる");

        Horse short1 = horse(data, "sh1", "player1", "player1", 2.5, t, Sex.COLT); short1.lifespan = 1.0; data.saveHorse(short1);
        Life.sweep(data, t, Y, null);
        check(data.horse("sh1").deceased, "寿命を個別に決めた馬は、若くても寿命で亡くなる");

        // ---- Horse を作らない区分の判定は、Horse の判定と同じ
        List<Horse> mix = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            Horse h = horse(data, "m" + i, cpu, cpu, (i % 12) * 0.9 + 0.1, t, i % 3 == 0 ? Sex.FILLY : i % 3 == 1 ? Sex.COLT : Sex.GELDING);
            h.retired = i % 4 == 0; h.deceased = i % 11 == 0; data.saveHorse(h); mix.add(h);
        }
        int same = 0;
        for (Horse h : mix) { Horse x = data.horse(h.id); if (CpuOwner.catOf(x, t, Y) == CpuOwner.catOfRaw(data.raw(h.id), t, Y)) same++; }
        check(same == mix.size(), "区分の判定(項目から)が従来と同じ: " + same + "/" + mix.size());

        // ---- 遅延インデックス
        Horse sire = horse(data, "s1", cpu, cpu, 8, t, Sex.COLT); sire.retired = true; data.saveHorse(sire);
        Horse dam = horse(data, "d1", cpu, cpu, 8, t, Sex.FILLY); dam.retired = true; data.saveHorse(dam);
        for (int i = 0; i < 3; i++) { Horse k = horse(data, "k" + i, cpu, cpu, 1, t, Sex.COLT); k.sireId = "s1"; k.damId = "d1"; data.saveHorse(k); }
        Horse alone = horse(data, "k9", cpu, cpu, 1, t, Sex.FILLY); alone.sireId = "s1"; alone.damId = "d9"; data.saveHorse(alone);
        Valuation.Index ix = Valuation.index(data, t);
        check(ix.offspring(data.horse("s1")).size() == 4, "種牡馬の産駒は4頭: " + ix.offspring(data.horse("s1")).size());
        check(ix.offspring(data.horse("d1")).size() == 3, "繁殖牝馬の産駒は3頭");
        check(ix.siblings(data.horse("k0")).size() == 3, "きょうだいは3頭(全きょうだい2・半きょうだい1): " + ix.siblings(data.horse("k0")).size());
        check(ix.byId.get("k1") != null && ix.byId.get("k1").id.equals("k1") && ix.byId.get("nothing") == null && ix.byId.get(null) == null, "ID から馬を引ける(無ければ null)");
        check(ix.byId.get("k1") == ix.byId.get("k1"), "同じ索引では同じ馬を返す");

        // ---- 幼駒が一度に生まれて一度に減らない
        TradeSettings.reset();
        TradeSettings.set("cpu.foreignFoalChance", 0);
        Store st2 = new JsonFileStore(Files.createTempDirectory("keiba-lifelight2"));
        GameData d2 = new GameData(st2); d2.load();
        Economy eco = new Economy(st2);
        Scheduler sch = new Scheduler(d2, eco); AutoRaces autos = new AutoRaces(d2, eco);
        TradeHub hub = new TradeHub(d2, eco, sch, autos);
        hub.trade.notifier = (u, m) -> {};
        hub.load(T0); hub.seedDefaults(T0);
        CpuOwner o = new CpuOwner(); o.name = "安定"; o.crown = "メイ"; o.eye = o.judge = o.breed = o.trade = o.wealth = 70; o.activity = 80; o.seller = 0; o.attachment = 20; o.risk = 60; o.ranchLevel = 3;
        o = hub.cpus.save(o, true, T0);
        eco.setBalance(o.uuid(), 900_000L * Money.K);
        int minFoals = 1000, maxFoals = 0; long tt = T0; Set<Long> slots = new HashSet<>();
        for (int hr = 1; hr <= 60; hr++) {
            long end = T0 + hr * H;
            while (tt < end) { tt += 20_000L; hub.cpus.tick(tt); }
            slots.add(hub.cpus.get(o.id).lastBreedDay);
            if (hr >= 24) { hub.cpus.invalidate(); int f = hub.cpus.count(o, Cat.FOAL, tt); minFoals = Math.min(minFoals, f); maxFoals = Math.max(maxFoals, f); }
        }
        check(minFoals >= 2, "初期の幼駒がいなくなったあとも、幼駒がいなくならない(最少 " + minFoals + ", 最多 " + maxFoals + ")");
        check(maxFoals <= 3 * Math.max(1, minFoals) + 6, "一度に増えて一度に減る、という波が小さい(最少 " + minFoals + " / 最多 " + maxFoals + ")");
        check(slots.size() >= 14, "60時間で種付けの枠を何度も使う(" + slots.size() + "枠)");
    }
}
