package com.keiba.web;

import com.keiba.core.*;
import java.nio.file.Files;

/** 目で確かめる用: 見本の株+上場企業が1社ある市場を、ポート8779で起動する(テストではない)。 */
public class StocksDemo {
    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-sdemo"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.runWithoutPlayers = true;
        WebAdmin web = new WebAdmin(data, sch, eco, "demo-token", 8779);
        long now = System.currentTimeMillis();
        AutoRaces ar = new AutoRaces(data, eco); ar.load(now); ar.tick(now); web.setAutoRaces(ar);
        TradeHub hub = new TradeHub(data, eco, sch, ar);
        hub.load(now); hub.seedDefaults(now);
        web.setTradeHub(hub);
        web.start();
        Horse h = new Horse(); h.id = "dh1"; h.name = "サクラハルカゼ"; h.ownerUuid = "owner-1"; h.ownerName = "サクラ牧場主"; h.earnings = 900_000_000L; h.wins = 6; h.g1Wins = 1;
        data.saveHorse(h);
        eco.deposit("owner-1", 9_000_000_000L);
        hub.stocks.listCompany("owner-1", "サクラ牧場主", com.keiba.core.Json.map("name", "桜ホース株式会社", "code", "SAKR", "desc", "春のG1に強い、小さな家族経営の牧場です。", "dividendPct", 10.0), now);
        Viewers vw = new Viewers(data, eco, new Accounts(store, "players"));
        vw.register("Hana_Chan", "pass-word-1", now);
        System.out.println("READY " + web.port());
        Thread.sleep(900_000);
    }
}
