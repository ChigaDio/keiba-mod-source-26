package com.keiba.core;

import java.util.List;

/** 名前空間つきの JSON ドキュメント保存。実装は JSON ファイル(既定)と JDBC(MySQL等)。 */
public interface Store {
    String NS_HORSES = "horses";
    String NS_RACES = "races";
    String NS_VENUES = "venues";
    String NS_STALLIONS = "stallions";
    String NS_CPU = "cpuhorses";
    String NS_DUMMY = "dummies";
    /** 馬主ごとの勝負服(キー=プレイヤーUUID) */
    String NS_LIVERY = "liveries";
    String NS_TITLES = "titles";
    String NS_CROWNS = "crowns";
    String NS_SKILLS = "skills";
    String NS_INSTANCES = "instances";
    String NS_TICKETS = "tickets";
    String NS_WALLETS = "wallets";
    String NS_PLAYERS = "players";
    String NS_META = "meta";
    String NS_TRAINERS = "trainers";
    String NS_SCHEDULE = "schedule";
    String NS_FARMS = "farms";
    String NS_RANCH_SITES = "ranchsites";
    String NS_AUTO = "autoraces";
    String NS_AUTO_RESULTS = "autoresults";
    String NS_NOTICES = "notices";
    String NS_ACCOUNTS = "accounts";
    String NS_STOCK = "stock";
    /** バベルの塔のコンシェルジュ・倉庫番(部屋の記録・ルームサービスの注文) */
    String NS_CONC = "concierge";
    String NS_KPI_EVENTS = "kpi_events";
    String NS_KPI_DAYS = "kpi_days";
    String NS_KPI_USERS = "kpi_users";
    String NS_KPI_RACES = "kpi_races";
    String NS_CPUOWNERS = "cpuowners";
    String NS_SALEVENUES = "salevenues";
    String NS_SALES = "sales";
    String NS_LISTINGS = "listings";
    /** 裏パスポート・闇市(プレイヤーごとのランク・持ち物・話しかけた回数) */
    String NS_BLACK = "black";
    /** 銀行の預金口座(キー=プレイヤーUUID) */
    String NS_BANK = "bank";
    String NS_GANG = "gang";

    void put(String ns, String id, String json);

    /** 無ければ null。 */
    String get(String ns, String id);

    boolean delete(String ns, String id);

    List<String> ids(String ns);

    void close();

    default void putMap(String ns, String id, java.util.Map<String, Object> m) { put(ns, id, Json.write(m)); }

    default java.util.Map<String, Object> getMap(String ns, String id) {
        String s = get(ns, id);
        return s == null ? null : Json.parseObject(s);
    }
}
