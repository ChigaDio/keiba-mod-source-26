package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.util.*;

/** カスタムレースのマイページAPI(/my/api/custom ...): 一覧・予約・出走登録・取り消し・選抜、同じ時間帯の重複登録の拒否。 */
public class CustomRaceWebTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }
    static TradeWebTests.Resp my(String m, String p, Object b, String ck) throws Exception { return TradeWebTests.my(m, p, b, ck); }
    @SuppressWarnings("unchecked") static Map<String, Object> mp(Object o) { return (Map<String, Object>) o; }
    @SuppressWarnings("unchecked") static List<Object> ls(Object o) { return (List<Object>) o; }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-crw"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco); sch.runWithoutPlayers = true;
        long now = System.currentTimeMillis();
        Venue tk = VenueTemplates.createVenue(VenueTemplates.get("tokyo"), "tokyo", "東京競馬場");
        tk.rotation = new ArrayList<>(List.of("shunko_sho")); data.saveVenue(tk);
        RaceDef sh = data.races.get("shunko_sho"); sh.ageRule = AgeRule.THREE_UP; sh.minWins = 0; sh.maxWins = -1; sh.minEarnings = 0; sh.requiredTitles.clear(); sh.requiredWins.clear(); sh.entryFee = 0; data.saveRace(sh);
        sch.load(now); sch.tick(now);
        WebAdmin web = new WebAdmin(data, sch, eco, TradeWebTests.TOKEN, 0);
        check(web.start(), "起動");
        TradeSettings.set("cr.requireBuilt", 0);
        TradeSettings.set("cr.minLeadMin", 20);
        TradeWebTests.base = "http://127.0.0.1:" + web.port();
        String pw = web.accounts().provision("u-a", "Alice", now), pw2 = web.accounts().provision("u-b", "Bob", now);
        String ck = TradeWebTests.raw("POST", "/my/api/login", Map.of("name", "Alice", "password", pw), null, null).cookie;
        String ck2 = TradeWebTests.raw("POST", "/my/api/login", Map.of("name", "Bob", "password", pw2), null, null).cookie;
        eco.setBalance("u-a", 900_000_000L); eco.setBalance("u-b", 900_000_000L);
        Horse ha = StarterHorses.foal(21, Sex.COLT, now - Math.round(3.0 * Training.CFG.yearMs), "wa", data.skills); ha.ownerUuid = "u-a"; ha.ownerName = "Alice"; ha.name = "アリスの馬"; ha.fatigue = 0; data.saveHorse(ha);
        Horse hb = StarterHorses.foal(22, Sex.FILLY, now - Math.round(3.0 * Training.CFG.yearMs), "wb", data.skills); hb.ownerUuid = "u-b"; hb.ownerName = "Bob"; hb.name = "ボブの馬"; hb.fatigue = 0; data.saveHorse(hb);

        check(TradeWebTests.raw("GET", "/my/api/custom", null, null, null).code == 401, "未ログインは401");
        Map<String, Object> s0 = mp(my("GET", "custom", null, ck).j);
        check(ls(s0.get("upcoming")).isEmpty() && mp(s0.get("options")).get("classes") != null, "最初は予定なし・選択肢あり");
        check(((List<?>) mp(s0.get("options")).get("classes")).size() == 8 && ((List<?>) mp(s0.get("options")).get("distances")).size() >= 10, "クラス8種・距離の選択肢");

        long start = now + 90 * 60_000L;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "湖畔ステークス"); body.put("surface", "DIRT"); body.put("distance", 1800); body.put("grade", "G3"); body.put("field", 8); body.put("entryFee", 200_000);
        body.put("ageRule", "THREE_UP"); body.put("sexRule", "ALL"); body.put("minWins", 0); body.put("maxWins", -1); body.put("minEarnings", 0); body.put("maxEarnings", 0); body.put("cpuOk", true); body.put("startMs", start);
        long bal = eco.balance("u-a");
        Map<String, Object> r1 = mp(my("POST", "custom/create", body, ck).j);
        check(Boolean.TRUE.equals(r1.get("ok")) && String.valueOf(r1.get("message")).contains("湖畔ステークス"), "予約できる: " + r1);
        check(bal - eco.balance("u-a") == CustomRaces.hostFee(Grade.G3), "主催料を払った");
        body.put("name", ""); check(Boolean.FALSE.equals(mp(my("POST", "custom/create", body, ck).j).get("ok")), "名前なしは断られる");
        Map<String, Object> s1 = mp(my("GET", "custom", null, ck2).j);
        List<Object> up = ls(s1.get("upcoming"));
        check(up.size() == 1 && mp(up.get(0)).get("name").equals("湖畔ステークス") && Boolean.FALSE.equals(mp(up.get(0)).get("mine")), "他の人にも予定が見える(主催ではない)");
        Map<String, Object> c0 = mp(up.get(0));
        check(((Number) c0.get("prize")).longValue() == CustomRaces.systemPrize(Grade.G3), "賞金の表示(まだ登録なし)");
        check(String.valueOf(c0.get("conditions")).contains("1人1頭"), "条件の表示");
        List<Object> hs = ls(c0.get("horses"));
        check(hs.size() == 1 && Boolean.TRUE.equals(mp(hs.get(0)).get("ok")), "自分の馬は出られる");

        String inst = String.valueOf(c0.get("instId"));
        Map<String, Object> e1 = mp(my("POST", "race/enter", Map.of("instance", inst, "horse", "wb", "style", "SENKO"), ck2).j);
        check(Boolean.TRUE.equals(e1.get("ok")), "既存の出走登録の窓口で、カスタムにも登録できる: " + e1);
        check(eco.balance("u-b") == 900_000_000L - 200_000, "登録料が引かれた");
        Map<String, Object> s2 = mp(my("GET", "custom", null, ck2).j);
        Map<String, Object> c2 = mp(ls(s2.get("upcoming")).get(0));
        check(c2.get("myHorseId").equals("wb") && ((Number) c2.get("entrants")).intValue() == 1 && ((Number) c2.get("prize")).longValue() == CustomRaces.systemPrize(Grade.G3) + 200_000, "登録後: 自分の馬・頭数・賞金が増える");
        check(Boolean.TRUE.equals(mp(ls(c2.get("horses")).get(0)).get("entered")), "登録済みと表示");
        // 主催者の画面には、登録馬の一覧(選抜用)が出る
        Map<String, Object> sa = mp(my("GET", "custom", null, ck).j);
        Map<String, Object> ca = mp(ls(sa.get("upcoming")).get(0));
        check(Boolean.TRUE.equals(ca.get("mine")) && ls(ca.get("entrantList")).size() == 1, "主催者には登録馬の一覧が出る");
        check(Boolean.FALSE.equals(mp(my("POST", "custom/picks", Map.of("id", "cu_1", "horses", List.of("wb")), ck2).j).get("ok")), "主催者以外は選べない");
        check(Boolean.TRUE.equals(mp(my("POST", "custom/picks", Map.of("id", "cu_1", "horses", List.of("wb")), ck).j).get("ok")), "主催者は選べる");
        // 同じ時間帯の東京のレースへは出せない(カスタムは締切が約74分後。東京は受付〜終了が短い → 重ならない)。カスタムを近づけて検証
        Map<String, Object> near = new LinkedHashMap<>(body); near.put("name", "近いレース"); near.put("startMs", now + 40 * 60_000L); near.put("grade", "OPEN");
        Map<String, Object> rn = mp(my("POST", "custom/create", near, ck).j);
        check(Boolean.TRUE.equals(rn.get("ok")), "近い時刻の予約: " + rn);
        String instNear = ls(mp(my("GET", "custom", null, ck).j).get("upcoming")).stream().map(CustomRaceWebTests::mp).filter(m -> "近いレース".equals(m.get("name"))).map(m -> String.valueOf(m.get("instId"))).findFirst().orElse("");
        RaceInstance tq = sch.activeOf("tokyo").get(0);
        check(Boolean.TRUE.equals(mp(my("POST", "race/enter", Map.of("instance", tq.id, "horse", "wa", "style", "SENKO"), ck).j).get("ok")), "東京に登録");
        Map<String, Object> clash = mp(my("POST", "race/enter", Map.of("instance", instNear, "horse", "wa", "style", "SENKO"), ck).j);
        check(Boolean.FALSE.equals(clash.get("ok")) && String.valueOf(clash.get("error")).contains("同じ時間帯"), "同じ時間帯は拒否され、取り消しを促す: " + clash);
        Map<String, Object> sc = mp(my("GET", "schedule", null, ck).j);
        boolean shown = false;
        for (Object o : ls(sc.get("registration"))) { Map<String, Object> m = mp(o); if (instNear.equals(m.get("instance"))) for (Object h : ls(m.get("horses"))) if (String.valueOf(mp(h).get("reason")).contains("同じ時間帯")) shown = true; }
        check(shown, "出走画面でも、出せない理由として表示される");
        check(Boolean.TRUE.equals(mp(my("POST", "race/cancel", Map.of("instance", tq.id, "horse", "wa"), ck).j).get("ok")), "取り消す");
        check(Boolean.TRUE.equals(mp(my("POST", "race/enter", Map.of("instance", instNear, "horse", "wa", "style", "SENKO"), ck).j).get("ok")), "取り消したらカスタムに登録できる");
        // 取り消し
        Map<String, Object> cb = mp(my("POST", "race/cancel", Map.of("instance", inst, "horse", "wb"), ck2).j);
        check(Boolean.TRUE.equals(cb.get("ok")) && eco.balance("u-b") == 900_000_000L, "受付中なら取り消せて、登録料が戻る");
        check(Boolean.FALSE.equals(mp(my("POST", "custom/cancel", Map.of("id", "cu_1"), ck2).j).get("ok")), "他人は予約を取り消せない");
        check(Boolean.TRUE.equals(mp(my("POST", "custom/cancel", Map.of("id", "cu_1"), ck).j).get("ok")), "主催者は予約を取り消せる");
        Map<String, Object> s3 = mp(my("GET", "custom", null, ck).j);
        check(ls(s3.get("past")).size() == 1 && ls(s3.get("upcoming")).size() == 1, "取り消した予約は「最近のレース」に移る");
        check(data.news.list(10).toString().contains("湖畔ステークス"), "ニュースに出ている");
        web.stop();
    }
}
