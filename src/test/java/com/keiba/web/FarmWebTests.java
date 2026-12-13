package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.util.*;

/** 生産牧場の Web API(管理 /api/farms と マイページ /my/api/farms)のテスト。 */
public class FarmWebTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static TradeWebTests.Resp adm(String m, String p, Object b) throws Exception { return TradeWebTests.adm(m, p, b); }
    static TradeWebTests.Resp my(String m, String p, Object b, String ck) throws Exception { return TradeWebTests.my(m, p, b, ck); }
    @SuppressWarnings("unchecked") static Map<String, Object> mp(Object o) { return (Map<String, Object>) o; }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-fw"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.runWithoutPlayers = true;
        WebAdmin web = new WebAdmin(data, sch, eco, TradeWebTests.TOKEN, 0);
        AutoRaces ar = new AutoRaces(data, eco);
        long now = System.currentTimeMillis();
        ar.load(now); ar.tick(now);
        web.setAutoRaces(ar);
        TradeHub hub = new TradeHub(data, eco, sch, ar);
        hub.load(now); hub.seedDefaults(now);
        web.setTradeHub(hub);
        check(web.start(), "起動");
        TradeWebTests.base = "http://127.0.0.1:" + web.port();
        TradeSettings.set("cpu.foreignFoalChance", 0); TradeSettings.set("farm.foreignFoalChance", 0);

        // ---------------- 認証・一覧
        check(TradeWebTests.raw("GET", "/api/farms", null, null, null).code == 401, "管理APIはトークンなしで401");
        TradeWebTests.Resp fl = adm("GET", "farms", null);
        check(fl.code == 200 && Json.list(fl.j, "items").size() == DefaultOwners.farms().size(), "見本の生産牧場が標準の数");
        check(hub.cpus.list().size() == DefaultOwners.owners().size() && Json.list(adm("GET", "cpu-owners", null).j, "items").size() == DefaultOwners.owners().size(), "CPU馬主の一覧に生産牧場は混ざらない");
        check(!Json.list(mp(fl.j.get("options")), "skills").isEmpty() && Json.list(mp(fl.j.get("options")), "styles").size() == 4, "選択肢(スキル・脚質)が返る");
        Map<String, Object> first = mp(Json.list(fl.j, "items").get(0));
        check(Json.i(first, "total", 0) > 20 && Json.i(mp(first.get("farm")), "minMares", -9) == 30 || Json.i(mp(first.get("farm")), "minMares", -9) == -1, "牧場には馬が用意されている total=" + first.get("total"));
        check(!Json.list(first, "likes").isEmpty(), "好みが文章で返る");

        // ---------------- 追加
        Map<String, Object> farm = new LinkedHashMap<>(Json.map("name", "テスト生産牧場", "crown", "テスト", "ranchName", "テスト牧場", "eye", 70, "judge", 60, "breed", 65, "trade", 55, "wealth", 80,
                "ranchLevel", 4, "favLines", List.of("サンデー"), "favStyles", List.of("SASHI"), "favSurface", "TURF", "favDistance", "MIDDLE", "favGrowth", "EARLY", "favSkills", List.of("x"), "seed", true));
        farm.put("farm", Json.map("minStallions", 4, "minMares", 12, "capTotal", 999, "marketPct", 30, "incomePerDay", 5000L * Money.K, "greed", 70, "friendliness", 55));
        TradeWebTests.Resp cr = adm("POST", "farms", farm);
        check(cr.code == 200 && Json.b(cr.j, "ok", false), "生産牧場を追加: " + cr.raw);
        Map<String, Object> item = mp(cr.j.get("item"));
        String fid = Json.str(item, "id", "");
        check(fid.startsWith("f") && Json.i(mp(item.get("farm")), "capTotal", 0) == 100, "f番号のID・上限は100に丸められる");
        TradeWebTests.Resp fd = adm("GET", "farms/" + fid, null);
        check(Json.list(fd.j, "horses").size() >= 16 && Json.i(mp(fd.j.get("farm")), "minMares", 0) == 12, "詳細に馬と設定が残る");
        check(Json.l(fd.j, "balance", 0) > 0, "資金が用意される");
        int stal = 0, mares = 0;
        for (Object o : Json.list(fd.j, "horses")) { String c = Json.str(mp(o), "cat", ""); if (c.equals("STALLION")) stal++; if (c.equals("MARE")) mares++; }
        check(stal == 4 && mares == 12, "最低頭数の牡馬4・繁殖牝馬12 → " + stal + "/" + mares);
        check(adm("GET", "farms/nope", null).code == 404, "存在しない牧場は404");
        // 編集: 馬は増えず、建物の状態も消えない
        check(Json.b(adm("POST", "farms/" + fid + "/place", Map.of("dim", "minecraft:overworld", "x", 10, "y", 70, "z", 20, "rot", 2, "build", true)).j, "ok", false), "場所を決めて建築を依頼");
        Map<String, Object> ed = new LinkedHashMap<>(fd.j); ed.put("name", "改名生産牧場"); ed.put("eye", 20); ed.put("seed", false); ed.remove("horses"); ed.remove("friendList");
        Map<String, Object> fp = new LinkedHashMap<>(mp(ed.get("farm"))); fp.remove("placed"); fp.remove("built"); fp.remove("buildRequested"); ed.put("farm", fp);
        TradeWebTests.Resp up = adm("PUT", "farms/" + fid, ed);
        check(Json.b(up.j, "ok", false) && Json.str(mp(up.j.get("item")), "name", "").equals("改名生産牧場"), "編集できる");
        TradeWebTests.Resp fd2 = adm("GET", "farms/" + fid, null);
        check(Json.list(fd2.j, "horses").size() == Json.list(fd.j, "horses").size(), "編集しても馬は増えない");
        Map<String, Object> sf = mp(fd2.j.get("farm"));
        check(Json.b(sf, "placed", false) && Json.i(sf, "x", 0) == 10 && Json.i(sf, "rot", 0) == 2 && Json.b(sf, "buildRequested", false), "編集しても建築の状態が残る");
        check(hub.farms.pendingBuilds().size() == 1, "建築待ちに入る(MCが拾う)");
        check(Json.b(adm("POST", "farms/" + fid + "/unplace", Map.of()).j, "ok", false) && hub.farms.pendingBuilds().isEmpty(), "場所の設定を外せる");
        check(!Json.b(adm("POST", "farms/" + fid + "/build", Map.of()).j, "ok", true), "場所がないと建築できない");

        // ---------------- 操作
        long b0 = Json.l(fd2.j, "balance", 0);
        check(Json.b(adm("POST", "farms/" + fid + "/fund", Map.of("amount", 7000L * Money.K)).j, "ok", false) && Json.l(adm("GET", "farms/" + fid, null).j, "balance", 0) == b0 + 7000L * Money.K, "入金");
        check(adm("POST", "farms/" + fid + "/fund", Map.of("amount", -1)).code >= 400, "負の入金は不可");
        check(Json.b(adm("POST", "farms/" + fid + "/slot", Map.of()).j, "ok", false), "育成・整理を実行");
        check(Json.b(adm("POST", "farms/" + fid + "/breed", Map.of()).j, "ok", false), "種付けを実行");
        for (Object o : Json.list(adm("GET", "farms/" + fid, null).j, "horses")) { Horse hh = data.horse(Json.str(mp(o), "id", "")); if (hh != null && hh.retired && hh.sex == Sex.COLT) { hub.cpus.fullRetire(hh); break; } }
        TradeWebTests.Resp gen = adm("POST", "farms/" + fid + "/generate", Map.of());
        check(Json.b(gen.j, "ok", false) && Json.str(gen.j, "message", "").contains("生成"), "最低頭数を割ったら生成: " + gen.j.get("message"));
        check(Json.b(adm("POST", "farms/" + fid + "/generate", Map.of()).j, "ok", false) && Json.str(adm("POST", "farms/" + fid + "/generate", Map.of()).j, "message", "").contains("足りています"), "足りているときは生成しない");

        // ---------------- アカウント
        String pwSteve = web.accounts().provision("u-steve", "Steve", now);
        String ck = TradeWebTests.raw("POST", "/my/api/login", Map.of("name", "Steve", "password", pwSteve), null, null).cookie;
        check(ck != null, "ログイン");
        eco.setBalance("u-steve", 50_000_000L * Money.K);
        check(TradeWebTests.raw("GET", "/my/api/farms", null, null, null).code == 401, "マイページは未ログインで401");

        // ---------------- マイページ: 牧場一覧と詳細
        TradeWebTests.Resp exr = my("GET", "exchange", null, ck);
        check(exr.code == 200 && Json.list(exr.j, "rates").size() == 3 && exr.j.containsKey("remaining") && exr.j.containsKey("rank"), "マイページ: 換金所のレート・上限・ランクが見える");
        TradeWebTests.Resp ml = my("GET", "farms", null, ck);
        check(ml.code == 200 && Json.list(ml.j, "items").size() == DefaultOwners.farms().size() + 1, "牧場の一覧(自分の目から) 標準+作った1つ");
        Map<String, Object> mine = null; for (Object o : Json.list(ml.j, "items")) if (Json.str(mp(o), "id", "").equals(fid)) mine = mp(o);
        check(mine != null && Json.i(mine, "level", -1) == 0 && Json.str(mine, "levelLabel", "").equals("初対面") && Json.i(mine, "negoLeft", 0) == 3, "初対面・交渉は残り3回");
        check(!mine.containsKey("eye") && !mine.containsKey("wealth") && mine.containsKey("eyeLabel") && !mine.toString().contains("incomePerDay"), "能力の数値や収入は見えない(人柄の言葉だけ)");
        TradeWebTests.Resp md = my("GET", "farms/" + fid, null, ck);
        List<Object> horses = Json.list(md.j, "horses");
        check(md.code == 200 && horses.size() > 10, "牧場の馬の一覧 " + horses.size());
        Map<String, Object> h0 = mp(horses.get(0));
        check(!h0.containsKey("stats") && !h0.containsKey("potential") && !h0.containsKey("temper") && !h0.containsKey("growth") && !h0.containsKey("style"), "能力・性格・成長型・脚質は見えない: " + h0.keySet());
        check(h0.containsKey("pedigree") && h0.containsKey("comments") && h0.containsKey("status") && h0.containsKey("needLevel"), "血統・コメント・状態・必要な友好度は見える");
        check(Json.list(h0, "comments").get(0).toString().contains("牧場がない"), "牧場がない人には『分からない』と言われる");
        // 牧場レベルが上がるとコメントが出る
        RanchSite site = new RanchSite("u-steve"); site.level = 4; site.dim = "minecraft:overworld"; site.x = 1; site.z = 1; site.state = RanchSite.BUILT;
        hubSiteFor(store, "u-steve", site);
        List<Object> h1 = Json.list(my("GET", "farms/" + fid, null, ck).j, "horses");
        check(Json.list(mp(h1.get(0)), "comments").size() >= 3, "牧場レベルが高いほどコメントが増える");
        // 牡馬の種付け料と割引の表示
        Map<String, Object> studRow = null; for (Object o : h1) if (Json.str(mp(o), "cat", "").equals("STALLION")) { studRow = mp(o); break; }
        check(studRow != null && Json.l(studRow, "studFee", 0) > 0, "牡馬には種付け料が出る");

        // ---------------- 直接交渉
        Map<String, Object> tgt = null;
        for (Object o : h1) { Map<String, Object> m = mp(o); if (Json.str(m, "cat", "").equals("FOAL") && Json.str(m, "status", "").equals("交渉できる")) { tgt = m; break; } }
        String hid = Json.str(tgt, "id", "");
        TradeWebTests.Resp n0 = my("POST", "farms/" + fid + "/negotiate", Map.of("horseId", hid, "offer", 100000L * Money.K), ck);
        check(n0.code == 200 && "REFUSED".equals(n0.j.get("outcome")) && Json.i(n0.j, "left", -1) == 2, "初対面は断られる: " + n0.j.get("message"));
        check(Json.i(my("GET", "farms", null, ck).j, "negoLeft", 0) == 2, "残り回数が一覧にも反映される");
        // 友好度を管理者が付与(プレイヤー名で指定)
        TradeWebTests.Resp fr = adm("POST", "farms/" + fid + "/friend", Map.of("name", "Steve", "delta", 150));
        check(fr.code == 200 && Json.i(fr.j, "level", 0) == 3, "管理者が友好度を付けられる: " + fr.raw);
        check(adm("POST", "farms/" + fid + "/friend", Map.of("name", "いない人", "delta", 5)).code >= 400, "知らない人には付けられない");
        TradeWebTests.Resp fd3 = adm("GET", "farms/" + fid, null);
        check(Json.list(fd3.j, "friendList").size() == 1 && Json.str(mp(Json.list(fd3.j, "friendList").get(0)), "name", "").equals("Steve"), "友好度の一覧が見える");
        long ask = hub.farms.askPrice(hub.farms.get(fid), data.horse(hid), CpuOwner.Cat.FOAL, 3, now);
        TradeWebTests.Resp n1 = my("POST", "farms/" + fid + "/negotiate", Map.of("horseId", hid, "offer", Math.round(ask * 0.7)), ck);
        check("COUNTER".equals(n1.j.get("outcome")) && Json.l(n1.j, "ask", 0) == ask, "足りなければ言い値が返る: " + n1.j.get("message"));
        long sb = eco.balance("u-steve");
        TradeWebTests.Resp n2 = my("POST", "farms/" + fid + "/negotiate", Map.of("horseId", hid, "offer", ask), ck);
        check(Json.b(n2.j, "ok", false) && "SOLD".equals(n2.j.get("outcome")) && Json.l(n2.j, "balance", 0) == sb - ask, "提示額で買える: " + n2.raw);
        check(data.horse(hid).ownerUuid.equals("u-steve"), "馬があなたのものになる");
        check(Json.i(n2.j, "left", -1) == 1, "提示額で買うときは回数を使わない(残り1)");
        // 出品中の馬は不可・不正は400
        check(my("POST", "farms/" + fid + "/negotiate", Map.of("horseId", hid, "offer", 1000L * Money.K), ck).code >= 400, "もうその牧場の馬ではない");
        check(my("POST", "farms/zzz/negotiate", Map.of("horseId", hid, "offer", 1000L * Money.K), ck).code == 404, "存在しない牧場は404");
        check(my("POST", "farms/" + fid + "/negotiate", Map.of("horseId", "", "offer", 1000L * Money.K), ck).code >= 400, "馬の指定がない");
        // 回数を使い切る
        String other = ""; for (Object o : h1) { Map<String, Object> m = mp(o); if (!Json.str(m, "id", "").equals(hid) && Json.str(m, "status", "").equals("交渉できる")) { other = Json.str(m, "id", ""); break; } }
        for (int i = 0; i < 3; i++) my("POST", "farms/" + fid + "/negotiate", Map.of("horseId", other, "offer", 10L * Money.K), ck);
        TradeWebTests.Resp lim = my("POST", "farms/" + fid + "/negotiate", Map.of("horseId", other, "offer", 10L * Money.K), ck);
        check(lim.code >= 400 && Json.str(lim.j, "error", lim.raw).contains("3回"), "マイクラの1日に3回まで: " + lim.raw);

        // ---------------- 種付け(友好度の割引・看板種牡馬)
        TradeSettings.set("farm.vipFair", 10);
        hub.farms.repriceFarmStuds(hub.farms.get(fid), now);
        Horse studH = null; for (Horse h : hub.cpus.loadAll(hub.farms.get(fid))) if (h.sex == Sex.COLT && h.retired && h.studAvailable) { studH = h; break; }
        Horse mare = foalToMare(data, "u-steve", now);
        TradeWebTests.Resp br = my("GET", "breeding?mare=" + mare.id, null, ck);
        Map<String, Object> row = null; for (Object o : Json.list(br.j, "sires")) if (Json.str(mp(o), "id", "").equals(studH.id)) row = mp(o);
        check(row != null && Json.l(row, "fee", 0) < studH.studFee && Json.l(row, "baseFee", 0) == studH.studFee, "友好度が高いと種付け料が割り引かれて表示される " + (row == null ? "" : row.get("fee") + "/" + row.get("baseFee")));
        check(row != null && !Json.b(row, "locked", false), "友好度が足りていれば使える");
        hub.farms.addPoints("u-steve", fid, -100000, now);
        row = null; for (Object o : Json.list(my("GET", "breeding?mare=" + mare.id, null, ck).j, "sires")) if (Json.str(mp(o), "id", "").equals(studH.id)) row = mp(o);
        check(row != null && Json.b(row, "locked", false) && Json.str(row, "lockNote", "").contains("友好度"), "友好度が足りないと『友好度が必要』と出る");
        TradeWebTests.Resp bb = my("POST", "breeding/breed", Map.of("mare", mare.id, "sire", studH.id, "template", false), ck);
        check(!Json.b(bb.j, "ok", true), "友好度が足りないと種付けできない: " + Json.str(bb.j, "message", bb.raw));

        // ---------------- 削除
        check(Json.b(adm("DELETE", "farms/" + fid, null).j, "ok", false) && adm("GET", "farms/" + fid, null).code == 404, "削除");
        check(Json.list(adm("GET", "farms", null).j, "items").size() == DefaultOwners.farms().size(), "削除で減る");
        web.stop();
    }

    static Horse foalToMare(GameData data, String owner, long now) {
        Horse h = StarterHorses.foal(777, Sex.FILLY, now - Math.round(5 * Training.CFG.yearMs), "mare-fw", data.skills);
        h.ownerUuid = owner; h.ownerName = "Steve"; h.name = "テスト牝馬"; Lifecycle.retire(h);
        data.saveHorse(h);
        return h;
    }

    static void hubSiteFor(Store store, String uuid, RanchSite site) {
        store.putMap(Store.NS_RANCH_SITES, uuid, site.toMap());
    }
}
