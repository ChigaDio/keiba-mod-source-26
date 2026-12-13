package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.RaceInstance.State;
import java.util.*;

/** 受付終了時の準備(予想シミュレーション)を別スレッドで行う Scheduler の検証。 */
public class AsyncPrepTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("keiba-async");
        Store store = new JsonFileStore(dir); GameData data = new GameData(store); data.load();
        VenueTemplates.Template t = VenueTemplates.get("tokyo"); Venue v = VenueTemplates.createVenue(t, "tokyo", "東京競馬場");
        v.rotation = DefaultRaces.defaultRotation(v.type, data.racesList()); data.saveVenue(v);
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.forecastSims = 150; sch.runWithoutPlayers = true; sch.asyncPrepare = true;
        long T0 = System.currentTimeMillis(); sch.load(T0);
        long now = T0; boolean sawPreparing = false; long worstTick = 0; RaceInstance target = null; RaceFactory.Prepared p = null;
        String regErr = null;
        for (int i = 0; i < 4000 && p == null; i++) {
            now += 1000;
            long s = System.nanoTime(); sch.tick(now); long d = System.nanoTime() - s;
            worstTick = Math.max(worstTick, d);
            for (RaceInstance inst : sch.all()) {
                if (sch.isPreparing(inst.id)) { sawPreparing = true; check(inst.state == State.REGISTRATION, "準備中は受付中のまま"); if (target == null) { target = inst; regErr = sch.register(inst.id, "u1", "X", new Horse(), Style.SENKO, now); } }
                if (inst.state.ordinal() >= State.PREP.ordinal()) { target = inst; p = sch.prepared(inst.id); }
            }
            if (sawPreparing && p == null) Thread.sleep(5);
        }
        check(p != null && target != null, "準備が完了して PREP に入る");
        check(sawPreparing, "準備中の状態を経由する");
        check(regErr != null && regErr.contains("終了"), "準備中は出走登録できない: " + regErr);
        check(worstTick < 150_000_000L, "tick が重くならない (最大 " + worstTick / 1_000_000 + " ms)");
        // 同期版(rebuild)と完全一致
        RaceFactory.Prepared q = sch.rebuild(target, now);
        check(Arrays.equals(p.result.order, q.result.order), "結果が同期版と一致");
        check(Arrays.equals(p.forecast.winProb, q.forecast.winProb), "予想が同期版と一致");
        check(Arrays.equals(target.finishNumbers, q.inst.finishNumbers), "着順の馬番が一致");
        check(p.field.size() >= 2 && p.paper != null && !p.commentary.isEmpty(), "新聞・実況もできている");
        // 最後まで進む
        long end = now + 3 * 3600_000L; boolean done = false;
        while (now < end && !done) { now += 1000; sch.tick(now); done = sch.instance(target.id) == null; }
        check(done, "レースが最後まで進む");
        System.out.println("AsyncPrepTests: pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
