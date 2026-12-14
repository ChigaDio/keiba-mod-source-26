package com.keiba.web;

import com.keiba.core.*;
import com.keiba.core.Enums.Style;
import com.keiba.core.Jobs.*;

import java.util.*;

/** ジョブ(獣医・調教師・騎手・馬鉄屋・馬探屋)のマイページ用API。計算と判定は core の {@link Jobs} が行う。 */
final class JobsApi {
    private JobsApi() {}

    /** 出走登録のしかた(牧場の鍵をかけて、馬主の名前で登録する)。MyPage から渡される。 */
    interface Registrar { String register(String instId, String ownerUuid, String ownerName, Horse h, Style style, long now); }

    private static Map<String, Object> res(Res r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", r.ok);
        if (r.ok) m.put("message", r.msg); else m.put("error", r.msg);
        if (r.id != null && !r.id.isEmpty()) m.put("id", r.id);
        return m;
    }
    private static Map<String, Object> err(String s) { return Json.map("ok", false, "error", s); }

    static Object view(GameData data, Scheduler sch, AutoRaces auto, Economy eco, Ranch ranch, Registrar reg, String method, String[] seg, Map<String, Object> in, String uuid, long now) {
        Jobs j = data.jobs;
        String sub = seg.length > 1 ? seg[1] : "";
        if (!method.equals("POST")) return list(data, sch, auto, eco, uuid, now);
        Map<String, Object> out;
        switch (sub) {
            case "join": { Job jb = Job.of(Json.str(in, "job", "")); out = res(j.join(uuid, jb, now)); break; }
            case "leave": out = res(j.leave(uuid, now)); break;
            case "special": out = res(j.specialTrain(uuid, Json.str(in, "stat", ""), new Rng(now ^ uuid.hashCode()), now)); break;
            case "skill": out = res(j.learnSkill(uuid, Json.str(in, "id", ""))); break;
            case "skillreset": out = res(j.resetSkills(uuid)); break;
            case "release": out = res(data.scout.release(uuid, Json.str(in, "horse", ""), now)); break;
            case "accepting": out = res(j.setAccepting(uuid, Json.b(in, "on", true))); break;
            case "ridefee": out = res(j.setRideFee(uuid, Json.l(in, "fee", 0))); break;
            case "sharewish": out = res(j.setShareWish(uuid, Json.i(in, "pct", 12))); break;
            case "propose": {
                CType t = Json.en(in, "type", CType.class, CType.TRAINER);
                long v = t == CType.TRAINER ? Math.round(Json.d(in, "pct", 0) * 100) : Json.l(in, "fee", 0);
                Set<String> gs = new LinkedHashSet<>(); for (Object o : Json.list(in, "grades")) gs.add(String.valueOf(o));
                String pro = Json.str(in, "pro", ""), horse = Json.str(in, "horse", "");
                // 申し込んだのが馬主なら owner=自分、調教師・騎手なら pro=自分(馬主を指定)
                if (j.is(uuid, t == CType.TRAINER ? Job.TRAINER : Job.JOCKEY) && !pro.equals(uuid) && !Json.str(in, "owner", "").isEmpty()) {
                    out = res(j.propose(t, Json.str(in, "owner", ""), uuid, horse, v, uuid, gs, now));
                } else out = res(j.propose(t, uuid, pro, horse, v, uuid, gs, now));
                break;
            }
            case "accept": out = res(j.accept(Json.str(in, "id", ""), uuid, now)); break;
            case "decline": out = res(j.decline(Json.str(in, "id", ""), uuid, now)); break;
            case "end": out = res(j.end(Json.str(in, "id", ""), uuid, now)); break;
            case "change": {
                Contract c = j.contract(Json.str(in, "id", ""));
                long v = c != null && c.type == CType.TRAINER ? Math.round(Json.d(in, "pct", 0) * 100) : Json.l(in, "fee", 0);
                out = res(j.proposeChange(Json.str(in, "id", ""), uuid, v, now)); break;
            }
            case "grades": { Set<String> gs = new LinkedHashSet<>(); for (Object o : Json.list(in, "grades")) gs.add(String.valueOf(o)); out = res(j.setAutoGrades(Json.str(in, "id", ""), uuid, gs)); break; }
            case "enter": out = enter(data, sch, auto, reg, uuid, in, now); break;
            // ---- 調教師: 預かっている馬の調教・給餌(牧場の施設とエサは馬主のもの)
            case "train": {
                Training.Kind k; try { k = Training.Kind.valueOf(Json.str(in, "kind", "SPEED")); } catch (IllegalArgumentException e) { throw new WebAdmin.HttpError(400, "訓練の種類が不正です"); }
                Ranch.Res r; synchronized (ranch) { r = ranch.trainBy(uuid, Json.str(in, "horse", ""), k, now); }
                out = Json.map("ok", r.ok, r.ok ? "message" : "error", r.message); break;
            }
            case "feed": {
                Ranch.Res r; synchronized (ranch) { r = ranch.feedBy(uuid, Json.str(in, "horse", ""), Json.str(in, "feed", ""), now); }
                out = Json.map("ok", r.ok, r.ok ? "message" : "error", r.message); break;
            }
            // ---- 馬鉄屋の装備(作る=材料が要るのでマイクラの中。並べる・買う・着ける・直す)
            case "gearlist": out = res(data.craft.list(uuid, Json.str(in, "id", ""), Json.l(in, "price", 0))); break;
            case "gearbuy": out = res(data.craft.buy(uuid, Json.str(in, "id", ""), now)); break;
            case "gearequip": out = res(data.craft.equip(uuid, Json.str(in, "id", ""), Json.str(in, "horse", ""))); break;
            case "gearoff": out = res(data.craft.unequip(uuid, Json.str(in, "id", ""))); break;
            // ---- 依頼ボード
            case "boardpost": {
                JobBoard.Type bt; try { bt = JobBoard.Type.valueOf(Json.str(in, "type", "")); } catch (IllegalArgumentException e) { throw new WebAdmin.HttpError(400, "依頼の種類が不正です"); }
                JobBoard.Spec sp = new JobBoard.Spec();
                sp.type = bt; sp.kind = Json.str(in, "kind", ""); sp.minRank = Json.i(in, "minRank", 1); sp.horseId = Json.str(in, "horse", ""); sp.reward = Json.l(in, "reward", 0);
                sp.target = Json.str(in, "target", ""); sp.times = Math.max(1, Json.i(in, "times", 1));
                sp.sex = Json.str(in, "sex", ""); sp.style = Json.str(in, "style", ""); sp.growth = Json.str(in, "growth", ""); sp.minQ = Math.max(1, Json.i(in, "minQ", 1));
                out = res(data.board.post(uuid, sp, now)); break;
            }
            case "boardstandcancel": out = res(data.board.cancelStanding(uuid, Json.str(in, "id", ""), now)); break;
            case "boardhunt": out = res(data.board.fulfillHunt(uuid, Json.str(in, "id", ""), Json.str(in, "horse", ""), now)); break;
            case "facup": out = res(data.fac.upgrade(uuid, Job.of(Json.str(in, "job", "")), now)); break;
            case "boardcancel": out = res(data.board.cancel(uuid, Json.str(in, "id", ""), now)); break;
            case "boardgear": out = res(data.board.fulfillGear(uuid, Json.str(in, "id", ""), Json.str(in, "gear", ""), now)); break;
            case "boardappraise": out = res(data.board.fulfillAppraise(uuid, Json.str(in, "id", ""), now)); break;
            case "gearrepair": out = res(data.craft.repair(uuid, Json.str(in, "id", ""), Json.str(in, "smith", uuid), now)); break;
            case "reqok": out = reqOk(data, sch, auto, reg, uuid, Json.str(in, "id", ""), now); break;
            case "reqno": {
                EntryReq r = j.req(Json.str(in, "id", ""));
                Contract c = r == null ? null : j.contract(r.contractId);
                if (r == null || c == null || !c.owner.equals(uuid) || !r.state.equals("PENDING")) out = err("その申し込みはありません");
                else { j.resolveReq(r.id, "NO"); data.log.add(c.pro, "job", "出走の申し込み「" + r.raceName + "」は、馬主に断られました", now); out = Json.map("ok", true, "message", "断りました"); }
                break;
            }
            default: throw new WebAdmin.HttpError(404, "そのAPIはありません");
        }
        Map<String, Object> m = new LinkedHashMap<>(out);
        m.put("balance", eco.balance(uuid));
        return m;
    }

    private static RaceInstance inst(Scheduler sch, AutoRaces auto, String id) {
        if (id.startsWith("auto-")) return auto == null ? null : auto.instance(id);
        return sch.instance(id);
    }

    private static Map<String, Object> enter(GameData data, Scheduler sch, AutoRaces auto, Registrar reg, String uuid, Map<String, Object> in, long now) {
        Jobs j = data.jobs;
        Contract c = j.contract(Json.str(in, "contract", ""));
        if (c == null || !c.pro.equals(uuid) || c.type != CType.TRAINER || c.state != CState.ACTIVE) return err("預かっている馬の契約が見つかりません");
        RaceInstance ri = inst(sch, auto, Json.str(in, "inst", ""));
        RaceDef def = ri == null ? null : data.races.get(ri.raceId);
        if (ri == null || def == null || ri.state != RaceInstance.State.REGISTRATION) return err("そのレースは、いま登録を受け付けていません");
        Horse h = data.horse(c.horseId);
        if (h == null || !c.owner.equals(h.ownerUuid)) return err("その馬は、もう馬主の馬ではありません");
        Style style;
        try { style = Style.valueOf(Json.str(in, "style", h.style.name())); } catch (IllegalArgumentException e) { return err("脚質が不正です"); }
        EntryDecision d = j.decideEntry(c, def);
        if (d.decision == Decision.DENIED) return err(d.reason);
        if (d.decision == Decision.AUTO) {
            String e = reg.register(ri.id, c.owner, Players.nameOf(data, c.owner), h, style, now);
            if (e != null) return err(e);
            data.log.add(c.owner, "job", "🐎 調教師の " + Players.nameOf(data, uuid) + " さんが、" + h.name + " を「" + def.name + "」に登録しました", now);
            return Json.map("ok", true, "message", h.name + " を「" + def.name + "」に登録しました(馬主が決めた格なので、そのまま登録)");
        }
        for (EntryReq r : j.pendingReqsFor(c.owner)) if (r.contractId.equals(c.id) && r.instId.equals(ri.id)) return err("すでに馬主の承認を待っています");
        j.askEntry(c, ri.id, def.name, style.name(), now);
        return Json.map("ok", true, "message", "馬主に承認をお願いしました。承認されると登録されます");
    }

    private static Map<String, Object> reqOk(GameData data, Scheduler sch, AutoRaces auto, Registrar reg, String uuid, String id, long now) {
        Jobs j = data.jobs;
        EntryReq r = j.req(id);
        Contract c = r == null ? null : j.contract(r.contractId);
        if (r == null || c == null || !c.owner.equals(uuid) || !r.state.equals("PENDING")) return err("その申し込みはありません");
        if (c.state != CState.ACTIVE) { j.resolveReq(id, "VOID"); return err("契約はもう終わっています"); }
        RaceInstance ri = inst(sch, auto, r.instId);
        RaceDef def = ri == null ? null : data.races.get(ri.raceId);
        if (ri == null || def == null || ri.state != RaceInstance.State.REGISTRATION) { j.resolveReq(id, "EXPIRED"); return err("そのレースは、もう登録を受け付けていません"); }
        EntryDecision d = j.decideEntry(c, def);
        if (d.decision == Decision.DENIED) return err(d.reason);
        Horse h = data.horse(c.horseId);
        if (h == null || !uuid.equals(h.ownerUuid)) return err("その馬は、あなたの馬ではありません");
        Style style; try { style = Style.valueOf(r.style); } catch (IllegalArgumentException e) { style = h.style; }
        String e = reg.register(ri.id, uuid, Players.nameOf(data, uuid), h, style, now);
        if (e != null) return err(e);
        j.resolveReq(id, "OK");
        data.log.add(c.pro, "job", "✅ " + h.name + " の「" + def.name + "」への登録が承認されました", now);
        return Json.map("ok", true, "message", h.name + " を「" + def.name + "」に登録しました");
    }

    private static Map<String, Object> raceItem(GameData data, RaceInstance i, long remaining) {
        RaceDef d = data.races.get(i.raceId);
        return Json.map("id", i.id, "name", d.name, "grade", d.officialGrade().name(), "gradeLabel", d.officialGrade().label, "ug", Underground.isRace(d), "remainingMs", remaining, "fee", d.entryFee);
    }

    static Map<String, Object> list(GameData data, Scheduler sch, AutoRaces auto, Economy eco, String uuid, long now) {
        Jobs j = data.jobs;
        Map<String, Object> m = new LinkedHashMap<>(j.myView(uuid, now));
        List<Object> cs = new ArrayList<>();
        for (Contract c : j.contractsOf(uuid)) { if (c.state != CState.ENDED || now - c.endedMs < 3 * 86_400_000L) cs.add(j.contractView(c, uuid)); }
        m.put("contracts", cs);
        List<Object> rq = new ArrayList<>();
        for (EntryReq r : j.pendingReqsFor(uuid)) { Contract c = j.contract(r.contractId); Horse h = data.horse(c.horseId); rq.add(Json.map("id", r.id, "horse", h == null ? c.horseId : h.name, "race", r.raceName, "trainer", Players.nameOf(data, c.pro), "style", r.style)); }
        m.put("reqs", rq);
        List<Object> hs = new ArrayList<>();
        for (Horse h : data.horsesOf(uuid)) {
            if (h.deceased) continue;
            Contract t = j.liveContract(h.id, CType.TRAINER), k = j.liveContract(h.id, CType.JOCKEY);
            hs.add(Json.map("id", h.id, "name", h.name, "trainer", t == null ? "" : Players.nameOf(data, t.pro) + (t.state == CState.PENDING ? "(承認待ち)" : ""),
                    "jockey", k == null ? "" : Players.nameOf(data, k.pro) + (k.state == CState.PENDING ? "(承認待ち)" : "")));
        }
        m.put("horses", hs);
        // 調教師: 預かっている馬と、出せるレース
        List<Object> held = new ArrayList<>(), races = new ArrayList<>();
        if (j.is(uuid, Job.TRAINER)) {
            for (Contract c : j.contractsOf(uuid)) if (c.state == CState.ACTIVE && c.type == CType.TRAINER && c.pro.equals(uuid)) {
                Horse h = data.horse(c.horseId);
                if (h != null) held.add(Json.map("contract", c.id, "horse", h.id, "name", h.name, "owner", Players.nameOf(data, c.owner), "share", c.value / 100.0, "style", h.style.name(), "registered", !h.registeredRaceId.isEmpty()));
            }
            if (!held.isEmpty()) {
                for (RaceInstance i : sch.all()) if (i.state == RaceInstance.State.REGISTRATION && data.races.get(i.raceId) != null) races.add(raceItem(data, i, sch.remaining(i, now)));
                if (auto != null) for (RaceInstance i : auto.openInstances()) if (data.races.get(i.raceId) != null) races.add(raceItem(data, i, i.closeMs - now));
            }
        }
        m.put("held", held); m.put("races", races);
        m.put("trainers", dir(j, Job.TRAINER, uuid)); m.put("jockeys", dir(j, Job.JOCKEY, uuid)); m.put("smiths", dir(j, Job.FARRIER, uuid));
        // 馬鉄屋の装備: 持っているもの・店・馬ごとの着けている装備
        m.put("board", data.board.viewOf(uuid, now));
        m.put("fair", data.fair.viewOf(uuid, now));
        m.put("facilities", data.fac.viewOf(uuid));
        { Jobs.Profile pf = data.jobs.profile(uuid);
          Job tj = pf != null && pf.job == Job.FARRIER ? Job.FARRIER : null;
          m.put("candidates", Json.map("FARRIER", data.board.candidates(Job.FARRIER, uuid), "SCOUT", data.board.candidates(Job.SCOUT, uuid)));
          List<Object> hh = new ArrayList<>();
          for (Horse h : data.horsesOf(uuid)) if (!h.deceased && h.caught && h.saleRef.isEmpty() && h.clubId.isEmpty())
              hh.add(Json.map("id", h.id, "name", h.name, "sex", h.sex.name(), "sexLabel", h.sex.label, "style", h.style.name(), "styleLabel", h.style.label, "growth", h.growth.name(), "growthLabel", h.growth.label, "q", (long) h.wildQ));
          m.put("caughtHorses", hh); }
        m.put("leaders", Json.map("JOCKEY", data.jobs.leaders(Job.JOCKEY, 10), "TRAINER", data.jobs.leaders(Job.TRAINER, 10)));
        m.put("gears", data.craft.viewOf(uuid)); m.put("shelf", data.craft.shelfView(uuid));
        List<Object> kinds = new ArrayList<>();
        for (Jobs.GearKind gk : Jobs.GearKind.values()) kinds.add(Json.map("id", gk.name(), "label", gk.label, "desc", gk.desc, "slot", JobCraft.slotOf(gk), "minRank", (long) gk.minRank, "art", gk.art()));
        m.put("gearKinds", kinds);
        // 馬探屋: 見つけた野生の馬(探す・捕まえるのはマイクラの中)
        if (j.is(uuid, Job.SCOUT)) { m.put("caught", data.scout.caughtView(uuid, now)); m.put("herdCap", (long) data.scout.capacity(uuid)); m.put("scopeLevel", (long) data.scout.scopeLevel(uuid)); }
        m.put("train", data.train.viewOf(uuid, now));
        List<Object> tk = new ArrayList<>();
        for (Training.Kind k : Training.Kind.values()) tk.add(Json.map("id", k.name(), "label", k.label));
        m.put("trainKinds", tk);
        List<Object> fd = new ArrayList<>();
        for (Training.Feed f : Training.FEEDS.values()) fd.add(Json.map("id", f.id, "label", f.label, "icon", f.iconKind()));
        m.put("feedList", fd);
        List<Object> gr = new ArrayList<>();
        for (Enums.Grade g : Enums.Grade.values()) gr.add(Json.map("id", g.name(), "label", g.label));
        m.put("grades", gr);
        m.put("balance", eco.balance(uuid));
        m.put("now", now);
        return m;
    }

    private static List<Object> dir(Jobs j, Job job, String me) {
        List<Object> l = new ArrayList<>();
        for (Map<String, Object> p : j.directory(job)) if (!me.equals(Json.str(p, "uuid", "")) && Json.b(p, "accepting", true)) l.add(p);
        return l;
    }

    /** 管理人: ジョブフェスの状態・強制開催・中止。 */
    static Object adminFair(GameData data, String method, String[] seg, Map<String, Object> in, long now) {
        if (method.equals("POST") && seg.length >= 2) {
            JobFair.Kind k = JobFair.Kind.parse(Json.str(in, "kind", ""));
            if (k == null) throw new WebAdmin.HttpError(400, "ジョブフェスの種類が不正です");
            Jobs.Res r;
            switch (seg[1]) {
                case "start": r = data.fair.startNow(k, now); break;
                case "stop": r = data.fair.stopNow(k, now); break;
                default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
            }
            return Json.map("ok", r.ok, "message", r.msg);
        }
        return data.fair.viewOf("", now);
    }

    // ------------------------------------------------------------------ 管理: 野生馬の地点・ジョブ訓練場

    private static List<Object> settingsOf(String prefix, boolean wild) {
        List<Object> l = new ArrayList<>();
        for (TradeSettings.Def d : TradeSettings.defs()) {
            if (!d.key.startsWith(prefix)) continue;
            l.add(Json.map("key", d.key, "label", d.label, "note", d.note, "min", d.min, "max", d.max, "def", d.def, "value", TradeSettings.get(d.key),
                    "perPoint", wild && WildSpawn.overridable(d.key)));
        }
        return l;
    }

    /** 管理人: 野生馬の出現地点(一覧・いま出す・入れ替え・名前・地点ごとの上書き・外す)。 */
    static Object adminWild(GameData data, String method, String[] seg, Map<String, Object> in, long now) {
        if (method.equals("POST") && seg.length >= 2) {
            String id = Json.str(in, "id", "");
            Jobs.Res r;
            switch (seg[1]) {
                case "fill": { int n = data.wild.fillNow(id, now); r = new Jobs.Res(true, n + "頭を出しました", "", 0); break; }
                case "reroll": { int n = data.wild.rerollAll(id, now); r = new Jobs.Res(true, n + "頭を入れ替えました", "", 0); break; }
                case "rename": r = data.wild.rename(id, Json.str(in, "name", "")) ? new Jobs.Res(true, "名前を変えました", "", 0) : new Jobs.Res(false, "名前を変えられませんでした", "", 0); break;
                case "remove": r = data.wild.removePoint(id) ? new Jobs.Res(true, "地点を外しました(ブロックは残ります。壊すか、ゲーム内で整理してください)", "", 0) : new Jobs.Res(false, "その地点はありません", "", 0); break;
                case "override": {
                    Object v = in.get("value");
                    Double dv = v == null || String.valueOf(v).isEmpty() ? null : Double.valueOf(((Number) v).doubleValue());
                    r = data.wild.setOverride(id, Json.str(in, "key", ""), dv);
                    break;
                }
                default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
            }
            Map<String, Object> o = data.wild.adminView(now);
            o.put("ok", r.ok); o.put("message", r.msg); o.put("settings", wildSettings()); o.put("paddocks", paddocksView(data));
            if (!r.ok) o.put("error", r.msg);
            return o;
        }
        Map<String, Object> o = data.wild.adminView(now);
        o.put("settings", wildSettings());
        o.put("paddocks", paddocksView(data));
        return o;
    }

    private static List<Object> wildSettings() {
        List<Object> l = settingsOf("wild.", true);
        l.addAll(settingsOf("job.paddock.", false));
        return l;
    }

    /** 馬探放牧ブロックを置いている人の一覧(管理人が見る)。 */
    private static List<Object> paddocksView(GameData data) {
        List<Object> l = new ArrayList<>();
        for (ScoutPaddock.Rec r : data.paddock.all())
            l.add(Json.map("uuid", r.uuid, "name", Players.nameOf(data, r.uuid), "dim", r.dim, "x", (long) r.x, "y", (long) r.y, "z", (long) r.z, "radius", (long) r.radius, "active", r.active, "held", (long) r.held.size()));
        return l;
    }

    /** 管理人: ジョブ訓練場(一覧・建築の依頼・外す・座標を指定して足す)。 */
    static Object adminTrain(GameData data, String method, String[] seg, Map<String, Object> in, long now) {
        String msg = "";
        boolean ok = true;
        if (method.equals("POST") && seg.length >= 2) {
            String id = Json.str(in, "id", "");
            switch (seg[1]) {
                case "build": ok = data.train.requestBuild(id); msg = ok ? "建てるよう頼みました(サーバー内で順に建ちます)" : "その訓練場はありません"; break;
                case "remove": ok = data.train.removeSite(id); msg = ok ? "登録から外しました(建物は残ります)" : "その訓練場はありません"; break;
                case "add": {
                    String dim = Json.str(in, "dim", "minecraft:overworld");
                    TrainCenter.Site s = data.train.addSite(Json.str(in, "name", ""), dim, Json.i(in, "x", 0), Json.i(in, "y", 64), Json.i(in, "z", 0), Json.i(in, "rot", 0));
                    msg = "「" + s.name + "」(" + s.id + ")を登録しました。建築を始めます"; break;
                }
                default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
            }
        }
        List<Object> sites = new ArrayList<>();
        for (TrainCenter.Site s : data.train.sites())
            sites.add(Json.map("id", s.id, "name", s.name, "dim", s.dim, "x", (long) s.x, "y", (long) s.y, "z", (long) s.z, "rot", (long) s.rot, "built", s.built, "wantBuild", s.wantBuild));
        Map<String, Object> o = Json.map("sites", sites, "settings", settingsOf("job.train.", false));
        if (method.equals("POST")) { o.put("ok", ok); o.put("message", msg); if (!ok) o.put("error", msg); }
        return o;
    }
}
