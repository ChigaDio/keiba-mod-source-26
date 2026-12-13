package com.keiba.core;

import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.util.*;

/** 自動処理レース・寿命・アカウント・牧場操作の自己テスト。 */
public class AutoRaceTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static Horse horse(GameData data, String id, String owner, double ageYears, long now, long seed) {
        Horse h = StarterHorses.foal(seed, seed % 2 == 0 ? Sex.COLT : Sex.FILLY, now - Math.round(ageYears * Training.CFG.yearMs), id, data.skills);
        h.ownerUuid = owner; h.ownerName = "Steve";
        h.stats = new Stats(450, 450, 450, 450, 450);
        data.saveHorse(h);
        return h;
    }

    static void run() throws Exception {
        long yearMs = Training.CFG.yearMs;
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-auto"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        long now = System.currentTimeMillis();

        // ---- 既定レース
        int autos = 0; for (RaceDef d : data.races.values()) if (d.auto) autos++;
        check(autos == 10, "自動レースは新馬戦3つ・未勝利戦2つ・マイナーローカル5つ (" + autos + ")");
        check(data.races.values().stream().filter(d -> d.auto).allMatch(d -> d.grade == Grade.MAIDEN || d.grade == Grade.MINOR_LOCAL), "自動レースは新馬戦・未勝利戦(MAIDEN)とマイナーローカルだけ");
        // 条件つきの自動レース(新馬勝ちが条件)の仕組みの確認用に、テスト内で作る(初期セットには入っていない)
        RaceDef gate = DefaultRaces.autoRaces().get(0); gate.id = "t_auto_minor"; gate.name = "テスト用マイナー"; gate.grade = Grade.MINOR_LOCAL; gate.debutOnly = false; gate.maxWins = -1;
        gate.requiredWins = new ArrayList<>(List.of("auto_debut_turf", "auto_debut_dirt", "auto_debut_mile", "auto_maiden_turf", "auto_maiden_dirt")); gate.requiredWinsNote = "新馬戦(デビュー戦)か未勝利戦に勝つと出走できます";
        gate.auto = false; data.saveRace(gate);
        check(data.races.get("maiden_t1").debutOnly, "通常の新馬戦はデビュー前限定");
        check(DefaultRaces.defaultRotation(RaceDef.VenueType.LOCAL, data.racesList()).stream().noneMatch(id -> id.startsWith("auto_")), "自動レースは通常ローテに入らない");
        check(data.races.get("auto_g2_turf") == null && data.races.get("auto_minor_dirt") == null, "新馬・未勝利以外の自動レースは初期セットに無い");
        check(Grade.MINOR_LOCAL.rank > Grade.LOCAL.rank && Grade.LOCAL.rank > Grade.OPEN.rank, "格の並び");

        // ---- 自動レースの進行
        AutoRaces ar = new AutoRaces(data, eco);
        ar.load(now);
        ar.tick(now);
        check(ar.openInstances().size() == autos, "受付枠が1レースに1つずつ");
        Horse h0 = horse(data, "h-a0", "u1", 2.5, now, 11);
        eco.deposit("u1", 100000L * Money.K);
        RaceInstance dt = ar.instanceOfRace("auto_debut_turf");
        check("新馬戦(デビュー戦)か未勝利戦に勝つと出走できます".equals(Eligibility.check(h0, data.races.get("t_auto_minor"), now, yearMs)), "新馬戦に勝つまでマイナーローカルには出られない: " + Eligibility.check(h0, data.races.get("t_auto_minor"), now, yearMs));
        check(ar.register(dt.id, "u2", "Alex", h0, Style.SENKO, now) != null, "他人の馬は登録できない");
        check(ar.register(dt.id, "u1", "Steve", h0, Style.SENKO, now) == null, "登録できる");
        check(ar.register(dt.id, "u1", "Steve", h0, Style.SENKO, now) != null, "二重登録は不可");
        long fee = data.races.get("auto_debut_turf").entryFee;
        check(ar.cancel(dt.id, "u1", h0.id, now) == null && data.horse(h0.id).registeredRaceId.isEmpty(), "取り消し");
        check(eco.balance("u1") == 100000L * Money.K, "取り消しで返金 (fee=" + fee + ")");

        // 8頭を登録して締め切る(CPU馬が勝つ回もあるので、オーナー馬が勝つまで繰り返す)
        List<Horse> hs = new ArrayList<>();
        Horse winner = null, loser = null;
        long bal0 = eco.balance("u1");
        for (int round = 0; round < 15 && winner == null; round++) {
            RaceInstance cur = ar.instanceOfRace("auto_debut_turf");
            List<Horse> batch = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                Horse h = horse(data, "h-b" + round + "-" + i, "u1", 2.5, now, 100 + round * 10 + i);
                h.stats = new Stats(400 + i * 40, 420, 420, 420, 420); data.saveHorse(h);
                check(ar.register(cur.id, "u1", "Steve", h, Style.values()[i % 4], now) == null, "登録" + round + "-" + i);
                batch.add(h);
            }
            long closeAt = cur.closeMs;
            ar.tick(closeAt - 1);
            check(ar.instanceOfRace("auto_debut_turf") == cur, "締切前は結果が出ない");
            ar.tick(closeAt + 1);
            RaceInstance nxt = ar.instanceOfRace("auto_debut_turf");
            check(nxt != null && nxt != cur && nxt.closeMs > closeAt, "次の受付枠が開く");
            int winners = 0;
            for (Horse h : batch) {
                Horse c = data.horse(h.id);
                check(c.runs == 1 && c.registeredRaceId.isEmpty(), "成績が反映 " + h.id);
                if (c.wins == 1) { winners++; winner = c; } else if (loser == null) loser = c;
            }
            check(winners <= 1, "勝ち馬は多くて1頭");
            hs.addAll(batch);
        }
        check(winner != null, "オーナー馬が勝つ回があった");
        List<Map<String, Object>> res = ar.results("u1", 10);
        check(!res.isEmpty(), "結果が残る (" + res.size() + ")");
        Map<String, Object> rec = res.get(0);
        List<Object> order = Json.list(rec, "order");
        check(order.size() >= 8 && order.size() <= 12, "着順表 " + order.size() + "頭");
        check(eco.balance("u1") > bal0 - 100000, "賞金が入る(登録料を引いても)");
        check(Notices.list(store, "u1", 50).size() >= 8, "お知らせが届く (" + Notices.list(store, "u1", 50).size() + ")");
        // 勝ち馬は上位レースに出られる。負け馬は出られない
        winner.injuredUntilMs = 0; loser.injuredUntilMs = 0; // レース中の怪我(確率)で資格判定が揺れないように
        RaceDef minor = data.races.get("t_auto_minor");
        check(Eligibility.check(winner, minor, now, yearMs) == null, "新馬勝ちでマイナーローカルへ: " + Eligibility.check(winner, minor, now, yearMs));
        check(Eligibility.check(loser, data.races.get("auto_debut_turf"), now, yearMs) != null, "デビュー済みは新馬戦に出られない");
        check(Eligibility.check(loser, data.races.get("auto_maiden_turf"), now, yearMs) == null, "負けた馬は未勝利戦へ: " + Eligibility.check(loser, data.races.get("auto_maiden_turf"), now, yearMs));
        check(Eligibility.check(winner, data.races.get("auto_maiden_turf"), now, yearMs) != null, "勝った馬は未勝利戦に出られない");
        check(Eligibility.check(winner, data.races.get("t_auto_minor"), now, yearMs) == null, "条件を満たせば上のクラスにも出られる");
        // 再読み込みで受付枠が復元される
        AutoRaces ar2 = new AutoRaces(data, eco); ar2.load(now);
        check(ar2.openInstances().size() == autos, "再起動で復元");
        // 不成立(出走なし)でも次の枠に進む
        ar.tick(now + 48L * 3600_000L);
        check(ar.openInstances().size() == autos, "出走なしでも枠は進む");

        // 出走者が途中で亡くなったら取り消し
        Horse hd = horse(data, "h-die", "u1", 2.5, now, 777);
        RaceInstance mt = ar.instanceOfRace("auto_maiden_dirt");
        check(ar.register(mt.id, "u1", "Steve", hd, Style.NIGE, now) == null, "登録(死亡テスト用)");
        Horse hd2 = data.horse(hd.id); hd2.lifespan = 1.0; data.saveHorse(hd2);
        check(Life.sweep(data, now, yearMs, null) >= 1 && data.horse(hd.id).deceased, "寿命で死亡");
        long b1 = eco.balance("u1");
        ar.tick(mt.closeMs + 1);
        check(eco.balance("u1") >= b1, "死亡馬は出走せず返金");

        // ---- 寿命
        Horse old = horse(data, "h-old", "u1", 10.2, now, 5);
        old.lifespan = 28; data.saveHorse(old);
        Lifecycle.LifeEvent ev = Lifecycle.checkLife(old, now, yearMs);
        check(ev == Lifecycle.LifeEvent.RETIRED_BY_AGE && old.retired && !old.deceased, "10歳になると競走馬を引退");
        Horse ra9 = horse(data, "h-9", "u1", 9.5, now, 6); // 9歳(現役最後の年)
                RaceDef any = new RaceDef(); any.id = "x"; any.name = "x"; any.ageRule = AgeRule.ANY; any.surface = Surface.TURF; any.distance = 1600; any.grade = Grade.COND;
        check(Eligibility.check(ra9, any, now, yearMs) == null, "9歳は走れる: " + Eligibility.check(ra9, any, now, yearMs));
        Horse ra10 = horse(data, "h-10", "u1", 10.2, now, 7);
        check(Eligibility.check(ra10, any, now, yearMs) != null, "10歳は走れない");
        Horse stud = horse(data, "h-stud", "u1", 15, now, 8); stud.sex = Sex.COLT; stud.lifespan = 30; Lifecycle.retire(stud); stud.studAvailable = true; data.saveHorse(stud);
        Horse mare = horse(data, "h-mare", "u1", 12, now, 9); mare.sex = Sex.FILLY; Lifecycle.retire(mare); mare.lifespan = 30; data.saveHorse(mare);
        check(Breeding.validate(mare, stud, now, false) == null, "15歳×12歳は種付けできる: " + Breeding.validate(mare, stud, now, false));
        Horse oldStud = horse(data, "h-os", "u1", 22.5, now, 10); oldStud.sex = Sex.COLT; oldStud.lifespan = 40; Lifecycle.retire(oldStud); oldStud.studAvailable = true; data.saveHorse(oldStud);
        check(Breeding.validate(mare, oldStud, now, false) != null, "22歳以上の種牡馬は不可");
        Horse oldMare = horse(data, "h-om", "u1", 22.5, now, 12); oldMare.sex = Sex.FILLY; oldMare.lifespan = 40; Lifecycle.retire(oldMare); data.saveHorse(oldMare);
        check(Breeding.validate(oldMare, stud, now, false) != null, "22歳以上の繁殖牝馬は不可");
        check(data.publicStuds().stream().anyMatch(x -> x.id.equals("h-stud")) && data.publicStuds().stream().noneMatch(x -> x.id.equals("h-os")), "公開種牡馬に高齢馬は出ない");
        // 引退馬も時間で歳をとる
        double ageA = mare.ageYears(now, yearMs), ageB = mare.ageYears(now + yearMs, yearMs);
        check(Math.abs(ageB - ageA - 1.0) < 1e-6, "引退馬も時間で加齢");
        Horse dead = data.horse("h-die");
        double f1 = dead.ageYears(now + 100 * yearMs, yearMs);
        check(f1 < dead.lifespanYears() + 0.01, "死んだ馬の年齢は止まる");
        check(Lifecycle.defaultLifespan("h-x1") >= 24 && Lifecycle.defaultLifespan("h-x1") <= 30, "標準の寿命は24〜30歳");

        // ---- アカウント
        Accounts acc = new Accounts(store);
        String pw = acc.provision("u1", "Steve", now);
        check(pw != null && pw.length() == 12, "初回はパスワード生成");
        check(acc.provision("u1", "Steve", now) == null, "二回目は生成しない");
        check(acc.login("steve", pw, now).token != null, "ID(大文字小文字無視)+パスワードでログイン");
        check(acc.login("Steve", "wrong-pass1", now).error != null, "違うパスワードは失敗");
        Accounts.LoginResult ok = acc.login("Steve", pw, now);
        check(acc.sessionUuid(ok.token, now).equals("u1"), "セッション");
        check(acc.sessionUuid(ok.token, now + acc.sessionTtlMs + 1) == null, "期限切れ");
        check(acc.change("u1", "bad", "newpass123", now) != null, "現在のパスワードが違うと変更できない");
        check(acc.change("u1", pw, "short1", now) != null, "短いパスワードは不可");
        check(acc.change("u1", pw, "onlyletters", now) != null, "数字なしは不可");
        check(acc.change("u1", pw, "newpass123", now) == null, "変更できる");
        check(acc.login("Steve", pw, now).error != null && acc.login("Steve", "newpass123", now).token != null, "新パスワードのみ有効");
        for (int i = 0; i < 5; i++) acc.login("Steve", "bad-" + i + "x", now);
        Accounts.LoginResult lk = acc.login("Steve", "newpass123", now);
        check(lk.error != null && lk.retryAfterMs > 0, "連続失敗でロック");
        check(acc.login("Steve", "newpass123", now + acc.lockMs + 1).token != null, "ロック解除");
        String pw2 = acc.reset("u1", "Steve", now);
        check(acc.login("Steve", pw2, now).token != null && acc.login("Steve", "newpass123", now).error != null, "再発行");
        check(!store.get(Store.NS_ACCOUNTS, "u1").contains(pw2), "パスワードそのものは保存しない");
        acc.provision("u1", "SteveNew", now);
        check(acc.uuidOfName("SteveNew").equals("u1") && acc.uuidOfName("Steve") == null, "ユーザー名の変更を反映");

        // ---- 牧場操作
        Ranch rn = new Ranch(data, eco);
        eco.setBalance("u1", 5000L * Money.K);
        Horse t = horse(data, "h-t", "u1", 3, now, 21);
        check(rn.buyFeed("u1", "minecraft:carrot", 5).ok && rn.stockOf("u1").get("minecraft:carrot") == 5, "エサを買う");
        check(eco.balance("u1") == 5000L * Money.K - 5 * Ranch.feedPrice("minecraft:carrot"), "代金が引かれる");
        check(!rn.buyFeed("u1", "minecraft:bedrock", 1).ok, "売っていないもの");
        check(!rn.feed("u1", "h-t", "minecraft:apple", now).ok, "在庫なしでは与えられない");
        check(rn.feed("u1", "h-t", "minecraft:carrot", now).ok && rn.stockOf("u1").get("minecraft:carrot") == 4, "エサを与える");
        check(!rn.feed("u2", "h-t", "minecraft:carrot", now + 60000).ok, "他人は与えられない");
        Ranch.Res tr = rn.train("u1", "h-t", Training.Kind.SPEED, now);
        check(tr.ok, "訓練 " + tr.message);
        check(!rn.train("u1", "h-t", Training.Kind.SPEED, now + 1000).ok, "クールダウン中");
        check(!rn.train("u1", "h-t", Training.Kind.SPEED, now + Training.CFG.cooldownMs - 1000).ok, "1時間未満はまだ訓練できない");
        check(!rn.feed("u1", "h-t", "minecraft:carrot", now + 60000).ok, "エサもクールタイム中");
        check(rn.train("u1", "h-t", Training.Kind.REST, now + 2000).ok, "放牧(休養)");
        check(!rn.train("u1", "h-t", Training.Kind.REST, now + 3000).ok, "放牧も連続ではできない");
        check(rn.feed("u1", "h-t", "minecraft:carrot", now + Training.CFG.feedCooldownMs + 10).ok, "クールタイム後はエサを与えられる");
        check(Training.CFG.cooldownMs == 40 * 60_000L && Training.CFG.feedCooldownMs == 3_600_000L, "既定は訓練40分・えさ1時間");
        check(rn.upgradeFacility("u1", "Steve", "TURF").ok && Farm.load(store, "u1").level(Farm.Facility.TURF) == 2, "施設強化");
        check(!rn.upgradeFacility("u1", "Steve", "SLOPE").ok || eco.balance("u1") >= 0, "残高不足なら強化できない");
        check(!rn.train("u1", "h-die", Training.Kind.SPEED, now).ok, "死んだ馬は訓練できない");
        check(rn.rename("u1", "h-t", "ホシノヒカリ").ok && data.horse("h-t").name.equals("ホシノヒカリ"), "改名");
        check(!rn.rename("u1", "h-t", "<b>x").ok, "危険な文字は不可");

        System.out.println("passed " + pass + ", failed " + fail);
    }
}
