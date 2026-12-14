package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.util.*;

/** ユーザー・CPU馬主・馬の検索(マイページ /my/api/lookup と視聴者 /v/api/lookup): 検索・馬主ページ・ダミー馬の除外・馬ページの親と子ども。 */
public class LookupWebTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    @SuppressWarnings("unchecked") static Map<String, Object> mp(Object o) { return (Map<String, Object>) o; }
    @SuppressWarnings("unchecked") static List<Object> ls(Object o) { return (List<Object>) o; }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-lkw"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.runWithoutPlayers = true;
        long now = System.currentTimeMillis();
        sch.load(now);
        WebAdmin web = new WebAdmin(data, sch, eco, TradeWebTests.TOKEN, 0);
        check(web.start(), "起動");
        TradeWebTests.base = "http://127.0.0.1:" + web.port();
        String pw = web.accounts().provision("u-a", "Alice", now), pw2 = web.accounts().provision("u-b", "Bob", now);
        String ck = TradeWebTests.raw("POST", "/my/api/login", Map.of("name", "Alice", "password", pw), null, null).cookie;
        String ck2 = TradeWebTests.raw("POST", "/my/api/login", Map.of("name", "Bob", "password", pw2), null, null).cookie;
        long age = Math.round(3.0 * Training.CFG.yearMs);
        Horse sire = StarterHorses.foal(31, Sex.COLT, now - age, "s", data.skills); sire.ownerUuid = "u-b"; sire.ownerName = "Bob"; sire.name = "ボブの父馬"; sire.wins = 3; sire.runs = 5; sire.g1Wins = 1; data.saveHorse(sire);
        Horse kid = StarterHorses.foal(32, Sex.FILLY, now - age / 2, "k", data.skills); kid.ownerUuid = "u-a"; kid.ownerName = "Alice"; kid.name = "アリスの子"; kid.sireId = sire.id; kid.sireName = sire.name; kid.wins = 1; kid.runs = 2; data.saveHorse(kid);
        DummyHorse dm = new DummyHorse(); dm.id = "dummy-x"; dm.name = "ダミーのアリス馬"; data.saveDummy(dm);
        Horse dh = StarterHorses.foal(33, Sex.COLT, now - age, "d", data.skills); dh.id = "dummy-x"; dh.ownerUuid = "u-a"; dh.ownerName = "Alice"; dh.name = "ダミーのアリス馬"; data.saveHorse(dh);
        // 成績(着順・タイム)
        store.putMap(Records.NS_HORSE, kid.id, Json.map("items", new ArrayList<Object>(List.of(Json.map("instance", "i1", "race", "春の特別", "gradeLabel", "1勝", "ms", now - 1000, "rank", 1, "field", 8, "time", 95.2, "number", 3, "surface", "芝", "distance", 1600, "pop", 2)))));

        check(TradeWebTests.raw("GET", "/my/api/lookup", null, null, null).code == 401, "マイページの検索は未ログインなら401");
        Map<String, Object> s = TradeWebTests.my("GET", "lookup?q=" + java.net.URLEncoder.encode("アリス", "UTF-8"), null, ck).j;
        Map<String, Object> s2 = TradeWebTests.my("GET", "lookup?q=ali", null, ck).j;
        check(ls(s2.get("owners")).stream().anyMatch(o -> "Alice".equals(mp(o).get("name"))) && ls(s.get("horses")).stream().anyMatch(h -> kid.id.equals(mp(h).get("id"))), "名前の一部(大文字小文字は問わない)で馬主と馬が見つかる");
        check(ls(s.get("horses")).stream().noneMatch(h -> "dummy-x".equals(mp(h).get("id"))), "ダミー馬は検索に出ない");
        Map<String, Object> all = TradeWebTests.my("GET", "lookup", null, ck).j;
        check(ls(all.get("owners")).size() >= 2, "空の検索は馬主を並べる");
        Map<String, Object> o = TradeWebTests.my("GET", "lookup/owner/u-b", null, ck).j;
        check("Bob".equals(o.get("name")) && ((Number) o.get("wins")).intValue() == 3 && ((Number) o.get("g1Wins")).intValue() == 1 && "user".equals(o.get("kind")), "他のユーザーの馬主ページ(勝利数)");
        Map<String, Object> oa = TradeWebTests.my("GET", "lookup/owner/u-a", null, ck2).j;
        check(ls(oa.get("horses")).stream().noneMatch(h -> "dummy-x".equals(mp(h).get("id"))) && ((Number) oa.get("horseCount")).intValue() == 1, "馬主ページにもダミー馬は出ない");
        check(ls(oa.get("recentWins")).size() == 1 && ls(oa.get("entries")).size() == 1 && ls(oa.get("byClass")).size() == 1 && Math.abs(((Number) mp(ls(oa.get("entries")).get(0)).get("time")).doubleValue() - 95.2) < 1e-6, "直近の勝ち・出走ごとの着順とタイム・クラスごとの勝利");
        check(TradeWebTests.my("GET", "lookup/owner/nobody", null, ck).code == 404, "いない馬主は404");
        check(TradeWebTests.my("GET", "lookup/owner/cpu:nope", null, ck).code == 404, "いないCPU馬主は404");
        // 馬ページ: 他人の馬は能力が見えない。親と子ども
        Map<String, Object> hs = TradeWebTests.my("GET", "horseinfo/" + sire.id, null, ck).j;
        check(!hs.containsKey("ownStats") && Boolean.FALSE.equals(hs.get("own")) && hs.get("results") != null, "他人の馬は能力が見えない(コメントと戦歴だけ)");
        check(ls(hs.get("children")).size() == 1 && kid.id.equals(mp(ls(hs.get("children")).get(0)).get("id")) && ((Number) hs.get("childCount")).intValue() == 1, "種牡馬ページに子どもが出る");
        Map<String, Object> hk = TradeWebTests.my("GET", "horseinfo/" + kid.id, null, ck).j;
        check(sire.id.equals(hk.get("sireId")) && "u-a".equals(hk.get("ownerKey")) && hk.containsKey("ownStats"), "子の馬ページは親へのリンクと馬主キー・自分の馬なら能力も");
        check(TradeWebTests.my("GET", "horseinfo/dummy-x", null, ck).code == 404, "ダミー馬のページは見られない");
        check(((Number) mp(hk.get("record")).get("wins")).intValue() == 1 && !ls(hk.get("results")).isEmpty() && mp(ls(hk.get("results")).get(0)).get("time") != null, "戦歴に着順とタイム");
        // 視聴者ページ(ログインなし)
        Map<String, Object> vs = TradeWebTests.raw("GET", "/v/api/lookup?q=bob", null, null, null).j;
        check(ls(vs.get("owners")).stream().anyMatch(x -> "Bob".equals(mp(x).get("name"))), "視聴者ページでも検索できる(ログイン不要)");
        check(TradeWebTests.raw("GET", "/v/api/lookup/owner/u-b", null, null, null).j.get("name").equals("Bob") && TradeWebTests.raw("GET", "/v/api/horse/" + sire.id, null, null, null).j.get("children") != null, "視聴者ページの馬主ページ・馬ページ");
        check(TradeWebTests.raw("GET", "/v/api/horse/dummy-x", null, null, null).code == 404, "視聴者ページもダミー馬は見られない");
        web.stop();
    }
}
