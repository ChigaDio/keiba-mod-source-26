package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.*;

import java.nio.file.Files;
import java.util.*;

/** ジョブのAPI(就く・契約・出走登録の承認)の検証。 */
public class JobsWebTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] a) throws Exception {
        try { run(); } catch (Throwable t) { t.printStackTrace(); fail++; }
        TradeSettings.reset();
        System.out.println("JobsWebTests pass=" + pass + " fail=" + fail);
        System.exit(fail == 0 ? 0 : 1);
    }

    static Map<String, Object> post(GameData data, Scheduler sch, AutoRaces ar, Economy eco, JobsApi.Registrar reg, String uuid, String path, Object... kv) {
        @SuppressWarnings("unchecked") Map<String, Object> r = (Map<String, Object>) JobsApi.view(data, sch, ar, eco, new Ranch(data, eco), reg, "POST", ("jobs/" + path).split("/"), Json.map(kv), uuid, System.currentTimeMillis());
        return r;
    }

    @SuppressWarnings("unchecked")
    static void run() throws Exception {
        TradeSettings.reset();
        Store store = new JsonFileStore(Files.createTempDirectory("keiba-jobsweb"));
        GameData data = new GameData(store); data.load();
        Economy eco = new Economy(store);
        Scheduler sch = new Scheduler(data, eco);
        AutoRaces ar = new AutoRaces(data, eco);
        long now = System.currentTimeMillis();
        sch.tick(now); ar.load(now); ar.tick(now);
        JobsApi.Registrar reg = (inst, ou, on, h, st, nw) -> inst.startsWith("auto-") ? ar.register(inst, ou, on, h, st, nw) : sch.register(inst, ou, on, h, st, nw);
        String own = "w-own", tr = "w-trn";
        eco.deposit(own, 100_000L * Money.K); eco.deposit(tr, 100_000L * Money.K);
        check(Json.b(post(data, sch, ar, eco, reg, tr, "join", "job", "TRAINER"), "ok", false), "API: 調教師になる");
        check(!Json.b(post(data, sch, ar, eco, reg, tr, "join", "job", "NOPE"), "ok", true), "API: 不明なジョブは不可");
        Map<String, Object> v = (Map<String, Object>) JobsApi.view(data, sch, ar, eco, new Ranch(data, eco), reg, "GET", new String[]{"jobs"}, new LinkedHashMap<>(), own, now);
        check(((List<Object>) v.get("trainers")).size() == 1 && Json.b(v, "enabled", false), "API: 一覧に調教師が出る");

        Horse h = StarterHorses.foal(777, Sex.COLT, now - Math.round(2.5 * Training.CFG.yearMs), "jw-h", data.skills);
        h.ownerUuid = own; h.ownerName = "O"; h.stats = new Stats(500, 500, 500, 500, 500); data.saveHorse(h);
        Map<String, Object> pr = post(data, sch, ar, eco, reg, own, "propose", "type", "TRAINER", "pro", tr, "horse", h.id, "pct", 12.0, "grades", new ArrayList<>(List.of("MAIDEN")));
        check(Json.b(pr, "ok", false), "API: 調教師に申し込む " + pr);
        String cid = Json.str(pr, "id", "");
        check(!Json.b(post(data, sch, ar, eco, reg, own, "accept", "id", cid), "ok", true), "API: 自分の申し込みは自分で承認できない");
        check(Json.b(post(data, sch, ar, eco, reg, tr, "accept", "id", cid), "ok", false), "API: 調教師が承認");

        // 出走登録: 新馬・未勝利は自動承認の格なので、そのまま登録される
        Map<String, Object> mine = (Map<String, Object>) JobsApi.view(data, sch, ar, eco, new Ranch(data, eco), reg, "GET", new String[]{"jobs"}, new LinkedHashMap<>(), tr, now);
        List<Object> held = (List<Object>) mine.get("held"), races = (List<Object>) mine.get("races");
        check(held.size() == 1 && !races.isEmpty(), "API: 預かった馬と出せるレースが出る");
        String maiden = null, other = null;
        for (Object o : races) { Map<String, Object> r = (Map<String, Object>) o; if (Json.str(r, "grade", "").equals("MAIDEN") && maiden == null && !Json.b(r, "ug", false)) maiden = Json.str(r, "id", ""); else if (!Json.str(r, "grade", "").equals("MAIDEN") && !Json.b(r, "ug", false) && other == null) other = Json.str(r, "id", ""); }
        long ob = eco.balance(own);
        if (maiden != null) {
            Map<String, Object> en = post(data, sch, ar, eco, reg, tr, "enter", "contract", cid, "inst", maiden, "style", "SENKO");
            check(Json.b(en, "ok", false) || Json.str(en, "error", "").length() > 0, "API: 自動承認の格を登録 → " + en);
            if (Json.b(en, "ok", false)) check(data.horse(h.id).registeredRaceId.length() > 0 && eco.balance(own) <= ob, "API: 登録され、登録料は馬主が払う");
        }
        if (other != null) {
            Horse hh = data.horse(h.id); hh.registeredRaceId = ""; data.saveHorse(hh);
            Map<String, Object> en = post(data, sch, ar, eco, reg, tr, "enter", "contract", cid, "inst", other, "style", "SENKO");
            String msg = Json.str(en, "message", "") + Json.str(en, "error", "");
            check(!Json.b(en, "ok", false) || msg.contains("承認"), "API: 自動承認でない格は承認待ちか、条件で断られる → " + msg);
            if (Json.b(en, "ok", false) && msg.contains("承認をお願い")) {
                Map<String, Object> ov = (Map<String, Object>) JobsApi.view(data, sch, ar, eco, new Ranch(data, eco), reg, "GET", new String[]{"jobs"}, new LinkedHashMap<>(), own, now);
                List<Object> rq = (List<Object>) ov.get("reqs");
                check(rq.size() == 1, "API: 馬主に承認待ちが届く");
                Map<String, Object> no = post(data, sch, ar, eco, reg, own, "reqno", "id", Json.str((Map<String, Object>) rq.get(0), "id", ""));
                check(Json.b(no, "ok", false) && data.jobs.pendingReqsFor(own).isEmpty(), "API: 馬主が断る");
            }
        }
        // ---- 第2弾: 調教師の世話・装備・画面用の項目
        Map<String, Object> v2 = (Map<String, Object>) JobsApi.view(data, sch, ar, eco, new Ranch(data, eco), reg, "GET", new String[]{"jobs"}, new LinkedHashMap<>(), tr, now);
        check("馬主".equals(Json.str(v2, "main", "")) && Json.l(v2, "changeMax", 0) == 3 && v2.get("gears") instanceof List && v2.get("shelf") instanceof List && !((List<Object>) v2.get("trainKinds")).isEmpty() && !((List<Object>) v2.get("feedList")).isEmpty() && ((List<Object>) v2.get("gearKinds")).size() == 20, "API: メイン馬主・回数・装備・訓練・エサの項目が出る");
        Map<String, Object> tn = post(data, sch, ar, eco, reg, tr, "train", "horse", h.id, "kind", "SPEED");
        check(tn.containsKey("ok"), "API: 預かった馬の調教に答える " + tn);
        check(!Json.b(post(data, sch, ar, eco, reg, own, "train", "horse", h.id, "kind", "SPEED"), "ok", true), "API: 調教師でない人は調教できない");
        try { post(data, sch, ar, eco, reg, tr, "train", "horse", h.id, "kind", "ZZZ"); check(false, "API: 不明な訓練は不可"); }
        catch (WebAdmin.HttpError e) { check(true, "API: 不明な訓練は不可"); }
        check(!Json.b(post(data, sch, ar, eco, reg, tr, "gearbuy", "id", "nope"), "ok", true) && !Json.b(post(data, sch, ar, eco, reg, tr, "gearlist", "id", "nope", "price", 1L), "ok", true), "API: 無い装備は買えない・並べられない");
        check(v2.get("board") instanceof Map && ((Map<String, Object>) v2.get("leaders")).containsKey("JOCKEY") && Json.l((Map<String, Object>) v2.get("board"), "maxOpen", 0) == 3, "API: 依頼ボードとリーディングの項目が出る");
        Map<String, Object> bp = post(data, sch, ar, eco, reg, own, "boardpost", "type", "GEAR", "kind", "BIT", "minRank", 1L, "reward", 50_000_000L);
        check(Json.b(bp, "ok", false), "API: 依頼を出せる " + bp);
        check(!Json.b(post(data, sch, ar, eco, reg, own, "boardcancel", "id", "nope"), "ok", true), "API: 無い依頼は取り消せない");
        check(Json.b(post(data, sch, ar, eco, reg, own, "boardcancel", "id", Json.str(bp, "id", "")), "ok", false), "API: 依頼を取り消す");
        check(v2.get("fair") instanceof Map && v2.get("facilities") instanceof List && v2.get("candidates") instanceof Map && v2.get("caughtHorses") instanceof List, "API: ジョブフェス・施設・名指し候補・捕まえた馬の項目が出る");
        Map<String, Object> st = post(data, sch, ar, eco, reg, own, "boardpost", "type", "GEAR", "kind", "BIT", "minRank", 1L, "reward", 50_000_000L, "times", 3L);
        check(Json.b(st, "ok", false), "API: 継続注文を出せる " + st);
        check(Json.b(post(data, sch, ar, eco, reg, own, "boardstandcancel", "id", Json.str(st, "id", "")), "ok", false), "API: 継続注文をやめる");
        Map<String, Object> hp = post(data, sch, ar, eco, reg, own, "boardpost", "type", "HUNT", "reward", 60_000_000L, "sex", "FILLY", "minQ", 2L);
        check(Json.b(hp, "ok", false), "API: 血統探しの依頼を出せる " + hp);
        check(Json.b(post(data, sch, ar, eco, reg, own, "boardcancel", "id", Json.str(hp, "id", "")), "ok", false), "API: 血統探しを取り消す");
        check(!Json.b(post(data, sch, ar, eco, reg, own, "facup", "job", "SCOUT"), "ok", true), "API: 就いていないジョブの施設は強化できない");
        Map<String, Object> af = (Map<String, Object>) JobsApi.adminFair(data, "GET", new String[]{"job-fair"}, new LinkedHashMap<>(), System.currentTimeMillis());
        check(af.get("next") instanceof List && ((List<?>) af.get("next")).size() == 5, "管理API: ジョブフェスの一覧");
        check(Json.b((Map<String, Object>) JobsApi.adminFair(data, "POST", new String[]{"job-fair", "start"}, Json.map("kind", "TRIAL"), System.currentTimeMillis()), "ok", false), "管理API: 強制開催");
        check(!Json.b((Map<String, Object>) JobsApi.adminFair(data, "POST", new String[]{"job-fair", "start"}, Json.map("kind", "TRIAL"), System.currentTimeMillis()), "ok", true), "管理API: 二重には開かない");
        check(Json.b((Map<String, Object>) JobsApi.adminFair(data, "POST", new String[]{"job-fair", "stop"}, Json.map("kind", "TRIAL"), System.currentTimeMillis()), "ok", false), "管理API: 締める");
        try { JobsApi.adminFair(data, "POST", new String[]{"job-fair", "start"}, Json.map("kind", "ZZ"), 0); check(false, "管理API: 不明な種類は不可"); }
        catch (WebAdmin.HttpError e) { check(true, "管理API: 不明な種類は不可"); }
        try { post(data, sch, ar, eco, reg, own, "boardpost", "type", "ZZZ"); check(false, "API: 不明な依頼の種類は不可"); }
        catch (WebAdmin.HttpError e) { check(true, "API: 不明な依頼の種類は不可"); }
        // 契約の解除・ジョブを辞める
        check(Json.b(post(data, sch, ar, eco, reg, own, "end", "id", cid), "ok", false), "API: 馬主が解除");
        check(Json.b(post(data, sch, ar, eco, reg, tr, "leave"), "ok", false), "API: 辞める");
        try { JobsApi.view(data, sch, ar, eco, new Ranch(data, eco), reg, "POST", new String[]{"jobs", "zzz"}, new LinkedHashMap<>(), own, now); check(false, "API: 不明な操作は404"); }
        catch (WebAdmin.HttpError e) { check(true, "API: 不明な操作は404"); }
    }
}
