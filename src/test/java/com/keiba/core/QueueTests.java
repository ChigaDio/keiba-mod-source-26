package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.RaceInstance.State;
import java.util.*;

/** 先のレースへの出走登録(受付キュー)・定員超過の抽選・取り消し・時刻の見積もりの検証。 */
public class QueueTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static long now;

    static Horse horse(GameData data, String id, String owner, String name, long seed) {
        Horse h = StarterHorses.foal(seed, seed % 2 == 0 ? Sex.COLT : Sex.FILLY, now - Math.round(3.0 * Training.CFG.yearMs), id, data.skills);
        h.ownerUuid = owner; h.ownerName = name; h.name = "馬" + id; h.fatigue = 0;
        data.saveHorse(h);
        return h;
    }

    static List<RaceInstance> queue(Scheduler sch, String venue) {
        List<RaceInstance> l = new ArrayList<>();
        for (RaceInstance i : sch.activeOf(venue)) if (i.state == State.REGISTRATION && i.slotId.isEmpty()) l.add(i);
        return l;
    }

    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(java.nio.file.Files.createTempDirectory("keiba-queue"));
        GameData data = new GameData(store); data.load();
        TradeSettings.set("quest.enabled", 0);   // クエストの報酬で残高が変わらないように
        Venue v = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
        v.rotation = DefaultRaces.defaultRotation(v.type, data.racesList()); data.saveVenue(v);
        // 条件を緩める(年齢・勝ち数・称号)
        for (String id : v.rotation) { RaceDef r = data.races.get(id); if (r == null) continue; r.ageRule = AgeRule.THREE_UP; r.sexRule = RaceDef.SexRule.ALL; r.minWins = 0; r.maxWins = -1; r.minEarnings = 0; r.requiredTitles.clear(); r.requiredWins.clear(); r.debutOnly = false; r.entryFee = 100; r.maxField = 4; r.minField = 4; data.saveRace(r); }
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.forecastSims = 40; sch.runWithoutPlayers = true; sch.lookAhead = 3;
        now = System.currentTimeMillis(); sch.load(now);
        sch.tick(now);
        List<RaceInstance> q = queue(sch, "tokyo");
        check(q.size() == 3, "受付中+予定が3レース並ぶ: " + q.size());
        check(q.get(0).raceId != null && !q.get(0).raceId.equals(q.get(1).raceId) || v.rotation.size() == 1, "ローテーションの順に並ぶ");

        // ---- 先のレースにも登録できる
        eco.setBalance("u1", 10000);
        Horse h1 = horse(data, "h1", "u1", "U1", 1);
        check(sch.register(q.get(0).id, "u1", "U1", h1, Style.SENKO, now) == null, "1レース目に登録");
        check(sch.register(q.get(1).id, "u1", "U1", h1, Style.SASHI, now) == null, "同じ馬を2レース目(次のループ)にも登録できる");
        check(sch.register(q.get(1).id, "u1", "U1", h1, Style.SENKO, now) != null, "同じレースに二重登録はできない");
        check(data.horse("h1").registeredRaceId.equals(q.get(0).id), "登録中の印は一番早いレース");
        check(eco.balance("u1") == 10000 - 200, "登録料はレースごと");
        // 取り消し
        check(sch.cancel(q.get(0).id, "u1", "h1") == null && data.horse("h1").registeredRaceId.equals(q.get(1).id) && eco.balance("u1") == 10000 - 100, "取り消すと返金され、印は次のレースへ");
        check(sch.cancel(q.get(2).id, "u1", "h1") != null, "登録していないレースは取り消せない");
        check(sch.register(q.get(0).id, "u1", "U1", h1, Style.SENKO, now) == null, "取り消した後でまた登録できる");

        // ---- 順番待ち: 先頭だけ時計が進む
        long headStart = q.get(0).stateStartMs;
        sch.tick(now + sch.timing.registration + 1000);
        sch.tick(now + sch.timing.registration + 2000);
        List<RaceInstance> q2 = queue(sch, "tokyo");
        check(q.get(0).state != State.REGISTRATION, "先頭は受付時間が過ぎて締切へ");
        check(q.get(1).state == State.REGISTRATION || q.get(1).state.ordinal() >= State.PREP.ordinal() && false, "2番目はまだ受付中(順番待ち)");
        check(q2.size() == 3 && q2.stream().noneMatch(i -> i.id.equals(q.get(0).id)), "締め切ると、新しい予定が補充されて3レースを保つ");
        check(q.get(1).stateStartMs >= headStart + sch.timing.registration, "2番目の受付の時計は先頭が締まってから始まる");

        // ---- 見積もり
        long[] e1 = sch.estimate(q2.get(0), now), e2 = sch.estimate(q2.get(1), now), e3 = sch.estimate(q2.get(2), now);
        check(e1[0] <= e1[1] && e1[1] <= e1[2] && e1[2] < e1[3] && e1[3] < e1[4], "時刻が 受付締切≦馬券締切≦発走<ゴール<結果");
        check(e2[0] > e1[0] && e3[0] > e2[0], "先のレースほど遅い時刻");
        check(e1[1] - e1[0] == sch.timing.prep + sch.timing.transfer + sch.timing.stable + sch.timing.paddock, "馬券は受付締切から発走前のパドックまで");

        // ---- 抽選(定員4、ユーザー8頭+CPUオーナー3頭): ユーザー優先
        Store st2 = new JsonFileStore(java.nio.file.Files.createTempDirectory("keiba-queue2"));
        GameData d2 = new GameData(st2); d2.load();
        Venue v2 = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場"); v2.rotation = new ArrayList<>(v.rotation.subList(0, 1)); d2.saveVenue(v2);
        for (String id : v2.rotation) { RaceDef r = d2.races.get(id); r.ageRule = AgeRule.THREE_UP; r.sexRule = RaceDef.SexRule.ALL; r.minWins = 0; r.maxWins = -1; r.minEarnings = 0; r.requiredTitles.clear(); r.requiredWins.clear(); r.debutOnly = false; r.entryFee = 50; r.maxField = 4; r.minField = 4; d2.saveRace(r); }
        Economy e2c = new Economy(st2);
        Scheduler s2 = new Scheduler(d2, e2c); s2.forecastSims = 30; s2.runWithoutPlayers = true;
        long t = System.currentTimeMillis(); now = t; s2.load(t); s2.tick(t);
        RaceInstance target = queue(s2, "tokyo").get(0);
        List<Horse> users = new ArrayList<>();
        for (int i = 0; i < 8; i++) { Horse h = horse(d2, "u" + i, "p" + i, "P" + i, 100 + i); e2c.setBalance("p" + i, 1000); users.add(h); check(s2.register(target.id, "p" + i, "P" + i, h, Style.SENKO, t) == null, "登録 " + i); }
        for (int i = 0; i < 3; i++) { Horse h = horse(d2, "c" + i, CpuOwner.PREFIX + "x" + i, "CPU" + i, 200 + i); e2c.setBalance(h.ownerUuid, 1000); check(s2.register(target.id, h.ownerUuid, "CPU" + i, h, Style.SENKO, t) == null, "CPU登録 " + i); }
        check(target.playerEntryCount() == 11, "定員を超えても登録は受け付ける(11件)");
        List<String> notes = new ArrayList<>();
        s2.hooks = new Scheduler.Hooks() {
            public void stateChanged(RaceInstance i, RaceFactory.Prepared p, State f) {}
            public void settled(RaceInstance i, RaceFactory.Prepared p, Settlement.Report r) {}
            public void notifyPlayer(String id, String m) { notes.add(id + ":" + m); }
        };
        for (int i = 0; i < 200 && target.state == State.REGISTRATION; i++) { t += 5000; s2.tick(t); }
        check(target.state.ordinal() >= State.PREP.ordinal(), "締切を過ぎて確定");
        int userIn = 0, cpuIn = 0; for (RaceInstance.Entry e : target.entries) if (!e.com) { if (CpuOwner.isCpu(e.ownerUuid)) cpuIn++; else userIn++; }
        check(userIn == 4 && cpuIn == 0, "定員4にユーザー馬が優先して入る(ユーザー " + userIn + " / CPU " + cpuIn + ")");
        int refunded = 0; for (int i = 0; i < 8; i++) if (e2c.balance("p" + i) == 1000) refunded++;
        check(refunded == 4, "漏れた4人は登録料が返金される");
        check(notes.stream().filter(n -> n.contains("抽選漏れ")).count() == 4, "漏れたユーザー4人に通知(CPUオーナーには通知しない): " + notes.stream().filter(n -> n.contains("抽選漏れ")).count());
        long lostWithMark = users.stream().filter(h -> d2.horse(h.id).registeredRaceId.equals(target.id)).count();
        check(lostWithMark == 4, "漏れた馬の登録の印は消える");
        // 決定的(同じシードなら同じ顔ぶれ): ユーザー8頭なら同じ選抜になる
        Set<String> first = new TreeSet<>(); for (RaceInstance.Entry e : target.entries) if (!e.com) first.add(e.horseId);
        check(first.size() == 4, "選ばれた馬が4頭");

        // ---- 取り消しは締切まで
        s2.tick(t + 1000); t += 1000;
        RaceInstance late = queue(s2, "tokyo").isEmpty() ? null : queue(s2, "tokyo").get(0);
        Horse any = d2.horse(users.stream().filter(h -> d2.horse(h.id).registeredRaceId.isEmpty()).findFirst().get().id);
        String lr = late == null ? "no queue" : s2.register(late.id, any.ownerUuid, "x", any, Style.SENKO, t);
        check(lr == null, "次のレースにはまた登録できる(抽選漏れの馬も): " + lr);
        check(s2.cancel(target.id, any.ownerUuid, any.id) != null, "確定したレースの登録は取り消せない");
        check(s2.cancel(late.id, any.ownerUuid, any.id) == null, "受付中の次のレースは取り消せる");

        // ---- 別のレースに出走中の馬は、締切時に取り消されて返金(先のレース分)
        Horse busy = d2.horse(users.stream().filter(h -> target.entryOf(h.id) != null).findFirst().get().id);
        long bal0 = e2c.balance(busy.ownerUuid);
        // busy は target に出走中。次のレースにも登録(= 次のループ)
        RaceInstance nxt = queue(s2, "tokyo").get(0);
        String r = s2.register(nxt.id, busy.ownerUuid, "x", busy, Style.SENKO, t);
        check(r == null, "出走中の馬でも次のレースには登録できる: " + r);
        check(busy.registeredRaceId.equals(target.id), "印は走るレースのまま");
        // 最後まで進める
        long end = t + 6 * 3600_000L; while (t < end && s2.instance(target.id) != null) { t += 2000; s2.tick(t); }
        check(s2.instance(target.id) == null, "最初のレースが終わる");
        check(busy.registeredRaceId.equals(nxt.id) || nxt.state.ordinal() > State.REGISTRATION.ordinal(), "終わると印は次のレースへ移る: " + busy.registeredRaceId);
        long end2 = t + 6 * 3600_000L; while (t < end2 && s2.instance(nxt.id) != null && nxt.state.ordinal() < State.TRANSFER.ordinal()) { t += 2000; s2.tick(t); }
        boolean inNext = nxt.entryOf(busy.id) != null;
        check(inNext || e2c.balance(busy.ownerUuid) >= bal0, "次のレースに出られた(または出られなければ返金)");
        System.out.println("QueueTests: pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
