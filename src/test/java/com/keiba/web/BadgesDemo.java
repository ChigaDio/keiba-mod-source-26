package com.keiba.web;

import com.keiba.core.*;
import java.nio.file.Files;
import java.util.*;

/** 目で確かめる用: バッジをいくつか持った視聴者「ハナチャン」を作って、ポート8778で起動する(テストではない)。 */
public class BadgesDemo {
    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-bdemo"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.runWithoutPlayers = true;
        WebAdmin web = new WebAdmin(data, sch, eco, "demo-token", 8778);
        web.start();
        Viewers vw = new Viewers(data, eco, new Accounts(store, "players"));
        long now = System.currentTimeMillis();
        vw.register("Hana_Chan", "pass-word-1", now);
        String u = Viewers.uuidFor("Hana_Chan");
        for (int i = 0; i < 60; i++) {
            Betting.Ticket t = new Betting.Ticket(); t.id = "d" + i; t.playerId = u; t.playerName = "Hana_Chan"; t.raceInstanceId = "r" + i; t.type = Enums.BetType.values()[i % 7]; t.picks = new int[]{1}; t.amount = 100; t.payout = i % 3 == 0 ? (i == 30 ? 12_000 : 250) : 0; t.settled = true; t.createdMs = now + i;
            data.badges.onBet(t, i % 5 == 0, now);
            data.badges.onSettled(List.of(t), i % 5 == 0, now + i);
        }
        for (int i = 0; i < 12; i++) { data.badges.onCheer(u, "h" + i, now); data.badges.onWatch(u, "w" + i, true, now + i * 1000L); }
        data.badges.onLogin(u, now, 5_000_000);
        data.badges.setProfile(u, "穴馬が好きです", true, List.of("manba_1", "hits_5", "cheers_10"), now);
        System.out.println("READY " + web.port());
        Thread.sleep(600_000);
    }
}
