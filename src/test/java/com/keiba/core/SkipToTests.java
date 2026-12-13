package com.keiba.core;

import com.keiba.core.RaceInstance.State;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** 管理用: 受付・パドックなどの段階を、指定した段階まで一気に飛ばす。 */
public class SkipToTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("keiba-skip");
        Store store = new JsonFileStore(dir);
        GameData data = new GameData(store);
        data.load();
        Venue v = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京");
        v.rotation = new ArrayList<>(List.of("shunko_sho", "mile_champ"));
        data.saveVenue(v);
        Scheduler sch = new Scheduler(data, new Economy(store));
        sch.lookAhead = 1; sch.forecastSims = 20;
        sch.hooks = new Scheduler.Hooks() {
            public void stateChanged(RaceInstance i, RaceFactory.Prepared p, State f) {}
            public void settled(RaceInstance i, RaceFactory.Prepared p, Settlement.Report r) {}
            public void notifyPlayer(String id, String m) {}
        };
        long now = 1_000_000_000L;
        sch.load(now);
        sch.tick(now);
        RaceInstance inst = sch.activeOf("tokyo").get(0);
        String id = inst.id;
        check(inst.state == State.REGISTRATION, "最初は受付中");
        check(sch.skipTo(inst, State.REGISTRATION, now) != null, "受付へは戻せない");
        check(sch.skipTo(inst, State.DONE, now) != null, "終了へは飛ばせない");
        check(sch.skipTo(null, State.PADDOCK, now) != null, "レースが無いと断る");
        // 受付 → パドックまで一気に
        check(sch.skipTo(inst, State.PADDOCK, now) == null, "受付からパドックへ飛ばせる");
        now += 1000; sch.tick(now);
        for (int k = 0; k < 600 && sch.instance(id).state.ordinal() < State.PADDOCK.ordinal(); k++) { Thread.sleep(50); now += 1000; sch.tick(now); }
        State st = sch.instance(id).state;
        check(st == State.PADDOCK, "パドックに着く: " + st);
        // 馬券はまだ買える(発走前)
        check(sch.skipTo(sch.instance(id), State.PADDOCK, now) != null, "同じ段階へは飛ばせない");
        check(sch.skipTo(sch.instance(id), State.GATE, now) == null, "パドックからゲート入りへ");
        now += 1000; sch.tick(now);
        check(sch.instance(id).state == State.GATE, "ゲート入りに着く: " + sch.instance(id).state);
        check(sch.skipTo(sch.instance(id), State.RACING, now) == null, "ゲート入りから発走へ");
        now += 1000; sch.tick(now);
        check(sch.instance(id).state == State.RACING, "発走に着く: " + sch.instance(id).state);
        check(sch.skipTo(sch.instance(id), State.RACING, now) != null, "レース中は飛ばせない(結果へは別の操作)");
        // ---- 追加: 続けて何段階も飛ばす / 次の段階へ / 開催枠の受付 / 今すぐ開催
        {
            // レース中(発走済み)からでも、結果→帰還→終了まで飛ばせる
            RaceInstance r0 = sch.instance(id);
            check(sch.skipTo(r0, State.RESULT, now) == null, "レース中から結果へ飛ばせる: " + r0.state);
            now += 1000; sch.tick(now);
            check(sch.instance(id) == null || sch.instance(id).state.ordinal() >= State.RESULT.ordinal(), "結果に着く");
        }
        Path dir2 = Files.createTempDirectory("keiba-skip2");
        Store store2 = new JsonFileStore(dir2);
        GameData data2 = new GameData(store2);
        data2.load();
        Venue v2 = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京");
        v2.rotation = new ArrayList<>(List.of("shunko_sho", "mile_champ"));
        data2.saveVenue(v2);
        Scheduler s2 = new Scheduler(data2, new Economy(store2));
        s2.lookAhead = 1; s2.forecastSims = 20;
        s2.hooks = sch.hooks;
        long n2 = 2_000_000_000L;
        s2.load(n2); s2.tick(n2);
        RaceInstance a1 = s2.activeOf("tokyo").get(0);
        // 受付から一気にゲート入りまで(途中の準備・輸送・厩舎入り・パドックの待ち時間を全部飛ばす)
        check(s2.skipTo(a1, State.GATE, n2) == null, "受付からゲート入りへ一気に");
        for (int k = 0; k < 800 && s2.instance(a1.id).state.ordinal() < State.GATE.ordinal(); k++) { Thread.sleep(25); n2 += 1000; s2.tick(n2); }
        check(s2.instance(a1.id).state.ordinal() >= State.GATE.ordinal(), "続けて飛ばしてもGATEまで着く(途中で止まらない): " + s2.instance(a1.id).state);
        // 次の段階へ
        RaceInstance cur = s2.instance(a1.id);
        State before = cur.state;
        if (before.ordinal() < State.RACING.ordinal()) {
            check(s2.skipNext(cur, n2) == null, "次の段階へ進められる");
            n2 += 1000; s2.tick(n2);
            check(s2.instance(a1.id).state.ordinal() > before.ordinal(), "次の段階に入った: " + s2.instance(a1.id).state);
        }
        // 今すぐ開催(通常レース): 先頭に入り、飛ばせる
        String[] o = s2.openRaceNow("tokyo", "", n2);
        check(o[0] == null && !o[1].isEmpty(), "今すぐ開催できる: " + o[0]);
        check(s2.openRaceNow("nowhere", "", n2)[0] != null, "競馬場が無ければ断る");
        RaceInstance nr = s2.instance(o[1]);
        check(nr != null && nr.state == State.REGISTRATION, "開催したレースは受付中");
        // 開催枠
        EventSlot slot = new EventSlot();
        slot.id = "slot1"; slot.name = "テスト開催"; slot.venueId = "tokyo"; slot.raceId = "mile_champ"; slot.enabled = true; slot.dayMask = 0; slot.onceMs = 0; slot.leadMin = 60;
        data2.slots.put(slot.id, slot);
        String[] so = s2.openSlotNow("slot1", 30, n2);
        check(so[0] == null, "開催枠を今すぐ開ける: " + so[0]);
        RaceInstance si = so[0] == null ? s2.instance(so[1]) : null;
        check(si != null && !si.slotId.isEmpty() && si.closeMs > n2, "開催枠は締切つき");
        check(s2.openSlotNow("slot1", 30, n2)[0] != null, "同じ枠は二重に開けない");
        if (si != null) {
            // 締切が30分先でも、飛ばせばパドックまで着く(以前は締切が動かず飛ばせなかった)
            String why = s2.skipTo(si, State.PADDOCK, n2);
            check(why == null || why.contains("走路"), "開催枠の受付も飛ばせる(または走路待ち): " + why);
            if (why == null) {
                for (int k = 0; k < 800 && s2.instance(si.id).state.ordinal() < State.PADDOCK.ordinal(); k++) { Thread.sleep(25); n2 += 1000; s2.tick(n2); }
                check(s2.instance(si.id).state.ordinal() >= State.PADDOCK.ordinal(), "開催枠もパドックまで着く: " + s2.instance(si.id).state);
            }
        }
        System.out.println("SkipToTests pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
