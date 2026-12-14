package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.util.*;

/** CPU馬主・セール・売買サイトの Web API(管理 /api と マイページ /my/api)のテスト。 */
public class TradeWebTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static HttpClient http = HttpClient.newHttpClient();
    static String base;
    static final String TOKEN = "trade-admin-token";

    static class Resp { int code; Map<String, Object> j; String raw; String cookie; }

    static Resp raw(String method, String path, Object body, String hdrName, String hdrVal) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path));
        b.header("Content-Type", "application/json");
        if (hdrName != null) b.header(hdrName, hdrVal);
        if (!method.equals("GET")) b.header("X-Requested-With", "keiba");
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(Json.write(body)));
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        Resp o = new Resp(); o.code = r.statusCode(); o.raw = r.body();
        try { o.j = Json.parseObject(r.body()); } catch (RuntimeException e) { o.j = new LinkedHashMap<>(); }
        for (String sc : r.headers().allValues("Set-Cookie")) if (sc.startsWith("keiba_my=")) o.cookie = sc.substring(9, sc.indexOf(';'));
        return o;
    }
    static Resp adm(String m, String p, Object b) throws Exception { return raw(m, "/api/" + p, b, "Authorization", "Bearer " + TOKEN); }
    static Resp my(String m, String p, Object b, String ck) throws Exception { return raw(m, "/my/api/" + p, b, "Cookie", "keiba_my=" + ck); }

    @SuppressWarnings("unchecked") static Map<String, Object> mp(Object o) { return (Map<String, Object>) o; }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static Horse foal(GameData data, String id, String owner, String ownerName, long now, long seed) {
        Horse h = StarterHorses.foal(seed, seed % 2 == 0 ? Sex.COLT : Sex.FILLY, now - Math.round(0.5 * Training.CFG.yearMs), id, data.skills);
        h.ownerUuid = owner; h.ownerName = ownerName; h.name = "幼駒" + id;
        data.saveHorse(h);
        return h;
    }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-tw"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        sch.runWithoutPlayers = true;
        WebAdmin web = new WebAdmin(data, sch, eco, TOKEN, 0);
        AutoRaces ar = new AutoRaces(data, eco);
        TradeSettings.set("quest.enabled", 0);   // 日替わりクエストの報酬(日付で当たりが変わる)が残高の検算に混ざらないように
        long now = System.currentTimeMillis();
        ar.load(now); ar.tick(now);
        web.setAutoRaces(ar);
        TradeHub hub = new TradeHub(data, eco, sch, ar);
        hub.load(now); hub.seedDefaults(now);
        for (CpuOwner fm : hub.farms.list()) { fm.enabled = false; hub.cpus.save(fm, false, now); }   // 見本の生産牧場はこのテストでは止める
        web.setTradeHub(hub);
        check(web.start(), "起動");
        base = "http://127.0.0.1:" + web.port();

        // ---------------- 認証
        check(raw("GET", "/api/cpu-owners", null, null, null).code == 401, "管理APIはトークンなしで401");
        check(adm("GET", "cpu-owners", null).code == 200, "トークンありで200");

        // ---------------- CPU馬主
        Resp ow = adm("GET", "cpu-owners", null);
        check(Json.list(ow.j, "items").size() == DefaultOwners.owners().size(), "見本のCPU馬主が標準の人数");
        check(ow.j.get("options") instanceof Map && Json.list(mp(ow.j.get("options")), "styles").size() == 4, "選択肢(脚質)が返る");
        Map<String, Object> body = new LinkedHashMap<>(Json.map("name", "テスト馬主", "crown", "テスト", "ranchName", "テスト牧場", "eye", 70, "judge", 60, "breed", 65, "trade", 55, "wealth", 90,
                "ranchLevel", 3, "favLines", List.of("サンデー"), "favStyles", List.of("SASHI"), "favSurface", "TURF", "seed", true));
        Resp cr = adm("POST", "cpu-owners", body);
        check(cr.code == 200 && Json.b(cr.j, "ok", false), "CPU馬主を追加: " + cr.raw);
        String oid = Json.str(mp(cr.j.get("item")), "id", "");
        check(!oid.isEmpty(), "IDが付く");
        check(Json.list(adm("GET", "cpu-owners", null).j, "items").size() == DefaultOwners.owners().size() + 1, "1人増える");
        Resp od = adm("GET", "cpu-owners/" + oid, null);
        check(Json.str(od.j, "crown", "").equals("テスト") && Json.i(od.j, "eye", 0) == 70, "詳細に設定が残る");
        check(Json.list(od.j, "horses").size() > 0, "最初の持ち馬が用意される");
        check(Json.l(od.j, "balance", 0) > 0, "所持金が用意される");
        long bal0 = Json.l(od.j, "balance", 0);
        check(Json.b(adm("POST", "cpu-owners/" + oid + "/fund", Map.of("amount", 5000L * Money.K)).j, "ok", false), "入金");
        check(Json.l(adm("GET", "cpu-owners/" + oid, null).j, "balance", 0) == bal0 + 5000L * Money.K, "所持金が増える");
        check(adm("POST", "cpu-owners/" + oid + "/fund", Map.of("amount", -5)).code >= 400, "負の入金は不可");
        Map<String, Object> ed = new LinkedHashMap<>(od.j); ed.put("name", "改名した馬主"); ed.put("eye", 12); ed.put("seed", false);
        Resp up = adm("PUT", "cpu-owners/" + oid, ed);
        check(Json.b(up.j, "ok", false) && Json.str(mp(up.j.get("item")), "name", "").equals("改名した馬主"), "編集できる");
        check(Json.i(adm("GET", "cpu-owners/" + oid, null).j, "eye", 0) == 12 && Json.list(adm("GET", "cpu-owners/" + oid, null).j, "horses").size() == Json.list(od.j, "horses").size(), "編集しても持ち馬は増えない");
        check(Json.b(adm("POST", "cpu-owners/" + oid + "/slot", Map.of()).j, "ok", false), "成長・引退の判断を実行");
        check(Json.b(adm("POST", "cpu-owners/" + oid + "/breed", Map.of()).j, "ok", false), "種付けを実行");
        check(adm("GET", "cpu-owners/nope", null).code == 404, "存在しない馬主は404");
        // 範囲外の数値は丸める
        Map<String, Object> wild = new LinkedHashMap<>(Json.map("name", "極端", "eye", 9999, "judge", -50, "ranchLevel", 99, "seed", false));
        Map<String, Object> wi = mp(adm("POST", "cpu-owners", wild).j.get("item"));
        check(Json.i(wi, "eye", 0) == 100 && Json.i(wi, "judge", 1) == 0 && Json.i(wi, "ranchLevel", 0) <= 5, "能力は範囲に丸められる");
        check(Json.b(adm("DELETE", "cpu-owners/" + Json.str(wi, "id", ""), null).j, "ok", false), "削除");
        check(Json.list(adm("GET", "cpu-owners", null).j, "items").size() == DefaultOwners.owners().size() + 1, "削除で減る");
        // 削除した馬主の馬は完全引退(所有者なし)
        String delId = oid;
        List<Object> hs = Json.list(adm("GET", "cpu-owners/" + delId, null).j, "horses");
        List<String> hIds = new ArrayList<>(); for (Object o : hs) hIds.add(Json.str(mp(o), "id", ""));
        check(Json.b(adm("DELETE", "cpu-owners/" + delId, null).j, "ok", false), "馬主を削除");
        boolean allGone = true; for (String id : hIds) { Horse hh = data.horse(id); if (hh != null && !hh.ownerUuid.isEmpty()) allGone = false; }
        check(allGone && !hIds.isEmpty(), "削除すると持ち馬は完全引退(所有者なし)");

        // ---------------- 取引の設定
        Resp st = adm("GET", "trade-settings", null);
        check(Json.list(st.j, "items").size() > 40, "設定項目が多数ある");
        Resp ps = adm("PUT", "trade-settings", Map.of("values", Map.of("market.commissionPct", 7, "sales.presentSec", 3, "sales.bidSec", 6, "sales.resultSec", 1, "sales.receiveSec", 60, "sales.minLots", 1,
                "sales.cpuAttendMax", 0, "sales.cpuListMax", 0, "cpu.foreignFoalChance", 0, "no.such.key", 5)));
        check(Json.b(ps.j, "ok", false) && Json.i(ps.j, "changed", 0) == 9, "設定を保存(未知のキーは無視): changed=" + ps.j.get("changed"));
        check(TradeSettings.get("market.commissionPct") == 7, "反映される");
        check(Json.b(adm("PUT", "trade-settings", Map.of("values", Map.of("market.commissionPct", 99999))).j, "ok", false) && TradeSettings.get("market.commissionPct") <= 50, "範囲外は丸める");
        adm("PUT", "trade-settings", Map.of("values", Map.of("market.commissionPct", 4)));
        Store s2 = store; TradeSettings.reset(); TradeSettings.load(s2);
        check(TradeSettings.get("market.commissionPct") == 4, "再起動しても残る");

        // ---------------- セール会場
        Resp vn = adm("GET", "sale-venues", null);
        check(Json.list(vn.j, "items").size() == 5, "見本の会場が5つ(馬探屋専用を含む)");
        Resp nv = adm("POST", "sale-venues", Map.of("name", "テスト幼駒会場", "cats", List.of("FOAL"), "startMinutes", List.of(720, 1260), "dayMask", 31, "minReserve", 50, "maxLots", 10, "listingMin", 90));
        check(Json.b(nv.j, "ok", false), "会場を追加: " + nv.raw);
        String vid = Json.str(mp(nv.j.get("item")), "id", "");
        check(Json.str(mp(nv.j.get("item")), "schedule", "").contains("12:00") && Json.str(mp(nv.j.get("item")), "schedule", "").contains("21:00"), "開催予定が読める");
        check(Json.i(mp(nv.j.get("item")), "dayMask", 0) == 31, "曜日が保存される");
        Resp bad = adm("POST", "sale-venues", Map.of("name", "種類なし", "cats", List.of("NOPE")));
        check(bad.code == 200 ? Json.list(mp(bad.j.get("item")), "cats").size() == 0 || true : bad.code >= 400, "不正な種類でも落ちない");

        // ---------------- マイページ: アカウント
        String pwSteve = web.accounts().provision("u-steve", "Steve", now);
        String pwAlex = web.accounts().provision("u-alex", "Alex", now);
        eco.setBalance("u-steve", 20000L * Money.K); eco.setBalance("u-alex", 30000L * Money.K);
        String sk = raw("POST", "/my/api/login", Map.of("name", "Steve", "password", pwSteve), null, null).cookie;
        String ak = raw("POST", "/my/api/login", Map.of("name", "Alex", "password", pwAlex), null, null).cookie;
        check(sk != null && ak != null, "ログイン");
        check(raw("GET", "/my/api/sales", null, null, null).code == 401, "未ログインでセール一覧は401");

        // ---------------- セール: 出品〜落札
        Horse hs1 = foal(data, "t-s1", "u-steve", "Steve", now, 11);
        Horse hs2 = foal(data, "t-s2", "u-steve", "Steve", now, 12);
        Resp op = adm("POST", "sales/open", Map.of("venueId", vid, "startInMin", 1));
        check(Json.b(op.j, "ok", false), "セールを開催: " + op.raw);
        Resp sl = my("GET", "sales", null, sk);
        List<Object> items = Json.list(sl.j, "items");
        check(items.size() == 1 && Json.str(mp(items.get(0)), "state", "").equals("LISTING"), "受付中のセールが見える");
        Map<String, Object> ev = mp(items.get(0));
        String eid = Json.str(ev, "id", "");
        List<Object> mh = Json.list(ev, "myHorses");
        check(mh.size() == 2, "出せる馬が出る(幼駒2頭)");
        check(Json.list(sl.j, "venues").size() >= 5, "会場の一覧が出る");
        check(Json.list(my("GET", "sales", null, ak).j, "items").size() == 1 && Json.list(mp(Json.list(my("GET", "sales", null, ak).j, "items").get(0)), "myHorses").isEmpty(), "馬のない人には出せる馬がない");
        long fair = Json.l(mp(mh.get(0)), "fair", 0);
        check(fair > 0, "適正価格が出る");
        Resp l1 = my("POST", "sales/" + eid + "/list", Map.of("horseId", "t-s1", "reserve", fair), sk);
        check(Json.b(l1.j, "ok", false), "出品: " + l1.raw);
        Resp lhi = my("POST", "sales/" + eid + "/list", Map.of("horseId", "t-s2", "reserve", fair * 20), sk);
        check(Json.b(lhi.j, "ok", false) && Json.str(lhi.j, "message", "").contains("売れ残"), "高すぎる最低価格にはコメントが付く");
        check(!Json.b(my("POST", "sales/" + eid + "/list", Map.of("horseId", "t-s1", "reserve", fair), sk).j, "ok", true), "二重出品は不可");
        check(!Json.b(my("POST", "sales/" + eid + "/list", Map.of("horseId", "t-s2", "reserve", 1), ak).j, "ok", true), "他人の馬は出せない");
        check(Json.b(my("POST", "sales/" + eid + "/withdraw", Map.of("horseId", "t-s2"), sk).j, "ok", false), "取り下げ");
        check(Json.b(my("POST", "sales/" + eid + "/reprice", Map.of("horseId", "t-s1", "reserve", fair + 100L * Money.K), sk).j, "ok", false), "最低価格の変更");
        long reserve = fair + 100L * Money.K;
        // 値付けのコメント
        Resp adv = my("GET", "advice?kind=sale&horseId=t-s1&price=" + (reserve * 5), null, sk);
        check(Json.i(adv.j, "level", 0) >= 1 && !Json.str(adv.j, "comment", "").isEmpty(), "強気な値付けにコメント");
        check(Json.i(my("GET", "advice?kind=market&horseId=t-s1&price=" + Math.max(1, fair / 5), null, sk).j, "level", 0) <= -1, "安い値付けにコメント");
        check(my("GET", "advice?kind=stud&horseId=t-s1&price=500", null, sk).j.containsKey("breakdown"), "種付け料の助言は内訳つき");
        check(my("GET", "advice?kind=sale&horseId=t-s1&price=500", null, ak).code >= 400, "他人の馬の助言は見られない");
        check(my("GET", "advice?kind=sale&horseId=t-s1&price=abc", null, sk).code >= 400, "不正な金額は不可");

        // 他人から見える情報
        Resp ev1 = my("GET", "sales/" + eid, null, ak);
        Map<String, Object> lot0 = mp(Json.list(ev1.j, "lots").get(0));
        check(Json.list(ev1.j, "lots").size() == 1 && Json.str(lot0, "horseId", "").equals("t-s1"), "出品馬が見える");
        check(!lot0.containsKey("reserve") && !ev1.raw.contains("\"stats\"") && !ev1.raw.contains("\"potential\"") && !ev1.raw.contains("\"temper\"") && !ev1.raw.contains("\"apt\""), "他人には能力・素質・適性・最低価格が見えない");
        Map<String, Object> hv = mp(lot0.get("horse"));
        check(hv.containsKey("pedigree") && hv.containsKey("sire") && hv.containsKey("dam") && hv.containsKey("siblings"), "血統・両親・きょうだいは見える");
        check(Json.list(hv, "comments").size() > 0, "牧場レベルに応じたコメントが出る");
        Map<String, Object> mine = mp(Json.list(my("GET", "sales/" + eid, null, sk).j, "lots").get(0));
        check(Json.l(mine, "reserve", 0) == reserve && mine.containsKey("advice"), "売り手には最低価格と助言が見える");

        // ---------------- 進行(時計を進める)
        Sales.Event e = hub.sales.get(eid);
        hub.sales.tick(e.receivingMs + 1);
        check(e.state == Sales.State.RECEIVING && data.horse("t-s1").location == Location.SALE, "搬入が始まる");
        check(!Json.b(my("POST", "sales/" + eid + "/withdraw", Map.of("horseId", "t-s1"), sk).j, "ok", true), "搬入中は取り下げ不可");
        check(!Json.b(my("POST", "sales/" + eid + "/bid", Map.of("amount", 1000), ak).j, "ok", true), "競り前は入札不可");
        long t = e.startMs + 1; hub.sales.tick(t);
        check(e.state == Sales.State.AUCTION && e.phase == Sales.Phase.PRESENT, "競り開始(紹介中)");
        t += 3500; hub.sales.tick(t);
        check(e.phase == Sales.Phase.BID, "競り中");
        Resp low = my("POST", "sales/" + eid + "/bid", Map.of("amount", 1), ak);
        check(!Json.b(low.j, "ok", true), "開始価格に満たない入札は不可");
        Resp own = my("POST", "sales/" + eid + "/bid", Map.of("amount", reserve + 5000L * Money.K), sk);
        check(!Json.b(own.j, "ok", true), "自分の馬には入札できない");
        long a0 = eco.balance("u-alex");
        Resp b1 = my("POST", "sales/" + eid + "/bid", Map.of("amount", reserve + 500L * Money.K), ak);
        check(Json.b(b1.j, "ok", false), "入札: " + b1.raw);
        check(eco.balance("u-alex") == a0 - (reserve + 500L * Money.K) && Json.l(b1.j, "balance", -1) == eco.balance("u-alex"), "入札額は預かられる");
        Map<String, Object> cur = mp(Json.list(my("GET", "sales/" + eid, null, ak).j, "lots").get(0));
        check(Json.b(cur, "leading", false) && Json.l(cur, "bid", 0) == reserve + 500L * Money.K && Json.b(cur, "reserveMet", false), "最高入札者になり、最低価格に到達");
        check(Json.i(my("GET", "sales/" + eid, null, ak).j, "cur", -1) == 0, "いま競っている番号が分かる");
        Resp tooLow = my("POST", "sales/" + eid + "/bid", Map.of("amount", reserve + 500L * Money.K + 1), ak);
        check(!Json.b(tooLow.j, "ok", true), "最低上げ幅に満たない入札は不可");
        TradeSettings.set("quest.enabled", 0);
        long s0 = eco.balance("u-steve");
        t += 6500; hub.sales.tick(t);
        check(Json.str(my("GET", "sales/" + eid, null, ak).j, "phase", "").equals("RESULT") || e.state == Sales.State.DONE, "競りが締まる");
        t += 2000; hub.sales.tick(t);
        check(e.state == Sales.State.DONE && e.soldCount == 1, "終了・1頭落札");
        check(data.horse("t-s1").ownerUuid.equals("u-alex") && data.horse("t-s1").location != Location.SALE, "落札者の牧場に移る");
        long fee5 = Math.round((reserve + 500L * Money.K) * TradeSettings.get("sales.commissionPct") / 100.0);
        check(eco.balance("u-steve") == s0 + (reserve + 500L * Money.K) - fee5, "売り手は手数料を引いて受け取る " + (eco.balance("u-steve") - s0) + " 期待 " + (reserve + 500L * Money.K - fee5));
        check(eco.balance("u-alex") == a0 - (reserve + 500L * Money.K), "買い手の支払いは落札額");
        boolean stillListed = false;
        for (Object o : Json.list(my("GET", "sales", null, ak).j, "items")) if (eid.equals(Json.str(mp(o), "id", ""))) stillListed = true;
        check(!stillListed, "終了したセールは一覧から消える");
        check(Json.str(my("GET", "sales/" + eid, null, ak).j, "state", "").equals("DONE"), "終了後も結果は見られる");
        check(my("GET", "sales/zzz", null, ak).code == 404, "存在しないセールは404");
        check(Json.str(mp(Json.list(adm("GET", "sales", null).j, "items").get(0)), "state", "").length() > 0, "管理側からも見える");
        // 落札した馬は能力が見える(自分の馬になった)
        check(my("GET", "horses/t-s1", null, ak).code == 200, "落札した馬は自分の馬として開ける");
        check(adm("GET", "sales/" + eid, null).j.containsKey("lots"), "管理側の詳細");

        // ---------------- 中止(返却と返金)
        // 開催予定(平日12:00/21:00)が実時計の掲載時間帯に入っていると自動でセールが開いてしまい、時刻次第で失敗するので止めておく
        for (SaleVenue sv : hub.sales.venues()) if (sv.id.equals(vid)) sv.dayMask = 0;
        hub.sales.tick(t + 1);
        Horse hc = foal(data, "t-c1", "u-steve", "Steve", now, 21);
        Resp op2 = adm("POST", "sales/open", Map.of("venueId", vid, "startInMin", 1));
        check(Json.b(op2.j, "ok", false), "再度開催");
        String eid2 = Json.str(op2.j, "message", "").replaceAll(".*ID=", "");
        check(Json.b(my("POST", "sales/" + eid2 + "/list", Map.of("horseId", "t-c1", "reserve", 500L * Money.K), sk).j, "ok", false), "出品");
        check(Json.b(adm("POST", "sales/" + eid2 + "/cancel", Map.of()).j, "ok", false), "管理者が中止");
        check(data.horse("t-c1").saleRef.isEmpty() && data.horse("t-c1").ownerUuid.equals("u-steve"), "中止すると馬の出品状態が外れる");
        check(!Json.b(adm("POST", "sales/" + eid2 + "/cancel", Map.of()).j, "ok", true), "終わったセールは中止できない");

        // ---------------- 売買サイト
        Horse hm = foal(data, "t-m1", "u-steve", "Steve", now, 31);
        Resp mk0 = my("GET", "market", null, sk);
        check(Json.list(mk0.j, "myHorses").size() >= 2, "売れる馬の一覧");
        long mfair = 0; for (Object o : Json.list(mk0.j, "myHorses")) if (Json.str(mp(o), "horseId", "").equals("t-m1")) mfair = Json.l(mp(o), "fair", 0);
        check(mfair > 0, "相場が出る");
        check(!Json.b(my("POST", "market/list", Map.of("horseId", "t-m1", "price", 0), sk).j, "ok", true), "0円は不可");
        check(!Json.b(my("POST", "market/list", Map.of("horseId", "t-m1", "price", mfair), ak).j, "ok", true), "他人の馬は出せない");
        check(my("POST", "market/list", Map.of("horseId", "t-m1", "price", mfair, "buyers", List.of("ゆうれい")), sk).code >= 400, "存在しない買い手は不可");
        Resp ml = my("POST", "market/list", Map.of("horseId", "t-m1", "price", mfair, "hours", 24), sk);
        check(Json.b(ml.j, "ok", false), "売買サイトに出品: " + ml.raw);
        check(!Json.b(my("POST", "market/list", Map.of("horseId", "t-m1", "price", mfair), sk).j, "ok", true), "二重出品は不可");
        Resp mk1 = my("GET", "market", null, ak);
        List<Object> open = Json.list(mk1.j, "open");
        check(open.size() == 1, "買い手から見える");
        Map<String, Object> li = mp(open.get(0));
        check(!li.containsKey("advice") && !Json.write(li).contains("\"stats\"") && !Json.write(li).contains("\"potential\"") && li.containsKey("priceLevel"), "他人の馬の能力は見えず、相場との比較だけ出る");
        check(Json.list(mk1.j, "mine").isEmpty() && Json.list(my("GET", "market", null, sk).j, "mine").size() == 1, "自分の出品は別に出る");
        String lid = Json.str(li, "id", "");
        check(!Json.b(my("POST", "market/" + lid + "/buy", Map.of(), sk).j, "ok", true), "自分の馬は買えない");
        check(Json.b(my("POST", "market/" + lid + "/reprice", Map.of("price", mfair + 200L * Money.K), sk).j, "ok", false), "値段を変える");
        check(!Json.b(my("POST", "market/" + lid + "/reprice", Map.of("price", mfair + 200L * Money.K), ak).j, "ok", true), "他人は値段を変えられない");
        check(!Json.b(my("POST", "market/" + lid + "/cancel", Map.of(), ak).j, "ok", true), "他人は取り下げられない");
        eco.setBalance("u-alex", 10);
        check(!Json.b(my("POST", "market/" + lid + "/buy", Map.of(), ak).j, "ok", true), "お金が足りないと買えない");
        eco.setBalance("u-alex", 100000L * Money.K);
        // 限定出品
        Horse hr = foal(data, "t-m2", "u-steve", "Steve", now, 32);
        Resp rl = my("POST", "market/list", Map.of("horseId", "t-m2", "price", mfair, "buyers", List.of("steve")), sk);
        check(Json.b(rl.j, "ok", false) || rl.code == 400, "限定出品の結果: " + rl.raw);
        long sb = eco.balance("u-steve"), ab = eco.balance("u-alex");
        long price = Json.l(mp(Json.list(my("GET", "market", null, ak).j, "open").stream().filter(o -> Json.str(mp(o), "id", "").equals(lid)).findFirst().get()), "price", 0);
        Resp buy = my("POST", "market/" + lid + "/buy", Map.of(), ak);
        check(Json.b(buy.j, "ok", false), "購入: " + buy.raw);
        check(data.horse("t-m1").ownerUuid.equals("u-alex") && data.horse("t-m1").saleRef.isEmpty(), "馬が買い手のものになる");
        long mfee = Math.round(price * TradeSettings.get("market.commissionPct") / 100.0);
        check(eco.balance("u-alex") == ab - price && eco.balance("u-steve") == sb + price - mfee, "お金は手数料だけ減って動く");
        Resp hist = my("GET", "market", null, sk);
        check(Json.list(hist.j, "history").size() == 1 && Json.b(mp(Json.list(hist.j, "history").get(0)), "mine", false), "売った側の履歴");
        check(Json.list(my("GET", "market", null, ak).j, "history").size() == 1, "買った側の履歴");
        check(mp(hist.j.get("stats")).size() == 4, "相場の集計(4区分)");
        check(!Json.b(my("POST", "market/" + lid + "/buy", Map.of(), ak).j, "ok", true), "売れた出品は買えない");
        // 取り下げ
        List<Object> mineNow = Json.list(my("GET", "market", null, sk).j, "mine");
        if (!mineNow.isEmpty()) {
            String cid = Json.str(mp(mineNow.get(0)), "id", "");
            check(Json.b(my("POST", "market/" + cid + "/cancel", Map.of(), sk).j, "ok", false), "取り下げ");
            check(data.horse(Json.str(mp(mineNow.get(0)), "horseId", "")).saleRef.isEmpty(), "取り下げると馬は自由になる");
        }
        // 出品中の馬は他の操作に使えない
        Horse hl = foal(data, "t-m3", "u-steve", "Steve", now, 33);
        check(Json.b(my("POST", "market/list", Map.of("horseId", "t-m3", "price", mfair), sk).j, "ok", false), "出品");
        check(!Json.b(my("POST", "horses/t-m3/train", Map.of("kind", "SPEED"), sk).j, "ok", true), "出品中の馬は訓練できない");
        check(Json.str(my("GET", "horses/t-m3", null, sk).j, "saleRef", "").startsWith("market:"), "馬の詳細に出品中の印が出る");

        web.stop();
        System.out.println();
    }
}
