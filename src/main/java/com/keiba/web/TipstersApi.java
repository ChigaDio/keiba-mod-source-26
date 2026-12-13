package com.keiba.web;

import com.keiba.core.*;

import java.util.*;

/** 勝負師(予想屋)のAPI。管理(定義の編集・試し見)と、閲覧(一覧・購入・履歴)。能力値は管理側にしか出さない。 */
final class TipstersApi {
    private TipstersApi() {}

    /** いま聞けるレース(発売中で出走表ができているもの)。 */
    static List<Object> openRaces(GameData data, Scheduler sch, long now) {
        List<Object> out = new ArrayList<>();
        for (RaceInstance i : sch.all()) {
            if (Tipsters.availability(sch, i.id) != null) continue;
            RaceFactory.Prepared pr = sch.prepared(i.id);
            if (pr == null || pr.def == null) continue;
            out.add(Json.map("id", i.id, "race", pr.def.name, "grade", pr.def.grade.name(), "gradeLabel", pr.def.grade.label, "venue", pr.venue == null ? "" : pr.venue.name,
                    "state", i.state.label, "stateKey", i.state.name(), "remainingMs", sch.remaining(i, now), "conditions", pr.paper == null ? "" : pr.paper.conditions,
                    "heads", pr.field == null ? 0 : pr.field.size()));
        }
        return out;
    }

    private static String q(String query, String key) {
        if (query == null) return "";
        for (String p : query.split("&")) {
            int i = p.indexOf('=');
            if (i > 0 && p.substring(0, i).equals(key)) return java.net.URLDecoder.decode(p.substring(i + 1), java.nio.charset.StandardCharsets.UTF_8);
        }
        return "";
    }

    /** 視聴者・プレイヤー向け。seg[0] は "tipsters"。uuid は未ログインなら null。 */
    static Object view(GameData data, Scheduler sch, Economy eco, String method, String[] seg, Map<String, Object> in, String query, String uuid, String name, long now, String source) {
        boolean post = method.equals("POST");
        String sub = seg.length > 1 ? seg[1] : "";
        switch (sub) {
            case "": {
                if (post) throw new WebAdmin.HttpError(405, "未対応の操作です");
                String inst = q(query, "inst");
                Map<String, Object> m = new LinkedHashMap<>(data.tipsters.list(uuid, inst));
                m.put("races", openRaces(data, sch, now));
                m.put("balance", uuid == null ? 0L : eco.balance(uuid));
                m.put("now", now);
                m.put("login", uuid != null);
                return m;
            }
            case "mine": {
                if (uuid == null) throw new WebAdmin.HttpError(401, "ログインしてください");
                Map<String, Object> m = new LinkedHashMap<>(data.tipsters.mine(uuid, 60));
                m.put("balance", eco.balance(uuid));
                return m;
            }
            case "buy": {
                if (!post) throw new WebAdmin.HttpError(405, "未対応の操作です");
                if (uuid == null) throw new WebAdmin.HttpError(401, "ログインしてください");
                return data.tipsters.buy(sch, uuid, name, Json.str(in, "tipster", ""), Json.str(in, "inst", ""), now, source);
            }
            default: throw new WebAdmin.HttpError(404, "そのAPIはありません");
        }
    }

    /** 管理画面向け。GET=一覧、POST=保存、DELETE tipsters/<id>、POST tipsters/<id>/sample {inst}=試し見、POST tipsters/seed=標準の勝負師を足す。 */
    static Object admin(GameData data, Scheduler sch, String method, String[] seg, Map<String, Object> in, long now) {
        Tipsters t = data.tipsters;
        if (seg.length == 1) {
            if (method.equals("GET")) {
                List<Object> items = new ArrayList<>();
                for (Tipsters.Def d : t.all()) items.add(t.adminView(d));
                List<Object> styles = new ArrayList<>();
                for (Tipsters.Taste s : Tipsters.Taste.values()) styles.add(Json.map("name", s.name(), "label", s.label, "desc", s.desc));
                return Json.map("items", items, "styles", styles, "races", openRaces(data, sch, now), "feeMult", TradeSettings.get("tip.feeMult"), "enabled", TradeSettings.i("tip.enabled") == 1);
            }
            if (method.equals("POST") || method.equals("PUT")) {
                String id = Json.str(in, "id", "").trim();
                Tipsters.Def d = t.get(id);
                Tipsters.Def n = d == null ? new Tipsters.Def() : Tipsters.Def.fromMap(d.toMap());
                if (d == null) { n.id = id; n.order = t.all().size(); }
                n.name = Json.str(in, "name", n.name).trim(); n.title = Json.str(in, "title", n.title).trim(); n.catchcopy = Json.str(in, "catchcopy", n.catchcopy).trim();
                if (in.containsKey("style")) n.style = Json.en(in, "style", Tipsters.Taste.class, n.style);
                n.skill = Json.i(in, "skill", n.skill); n.bias = Json.i(in, "bias", n.bias); n.fee = Json.l(in, "fee", n.fee);
                n.enabled = Json.b(in, "enabled", n.enabled); n.color = Json.str(in, "color", n.color).trim(); n.order = Json.i(in, "order", n.order);
                n.underground = Json.b(in, "underground", n.underground); n.minRank = Math.max(1, Math.min(5, Json.i(in, "minRank", n.minRank)));
                String err = t.save(n);
                if (err != null) throw new WebAdmin.HttpError(400, err);
                return Json.map("ok", true, "item", t.adminView(n));
            }
            throw new WebAdmin.HttpError(405, "未対応の操作です");
        }
        if (seg[1].equals("seed") && method.equals("POST")) {
            int added = 0;
            for (Tipsters.Def d : Tipsters.defaults()) if (t.get(d.id) == null && t.save(d) == null) added++;
            return Json.map("ok", true, "added", added);
        }
        if (method.equals("DELETE") && seg.length == 2) {
            if (t.get(seg[1]) == null) throw new WebAdmin.HttpError(404, "その勝負師はいません");
            t.delete(seg[1]);
            return Json.map("ok", true);
        }
        if (seg.length == 3 && seg[2].equals("sample") && method.equals("POST")) {
            Tipsters.Def d = t.get(seg[1]);
            if (d == null) throw new WebAdmin.HttpError(404, "その勝負師はいません");
            String inst = Json.str(in, "inst", "");
            RaceFactory.Prepared pr = sch.prepared(inst);
            if (pr == null || pr.paper == null) throw new WebAdmin.HttpError(404, "そのレースは出走表ができていません");
            Tipsters.Tip tip = Tipsters.tip(d, pr);
            List<Object> picks = new ArrayList<>(), bets = new ArrayList<>();
            for (Tipsters.Pick p : tip.picks) picks.add(Json.map("number", p.number, "name", p.name, "mark", p.mark, "reason", p.reason, "pop", p.pop, "winOdds", p.winOdds));
            for (Tipsters.Bet b : tip.bets) { List<Object> ps = new ArrayList<>(); for (int x : b.picks) ps.add(x); bets.add(Json.map("label", b.type.label, "picks", ps, "note", b.note)); }
            return Json.map("ok", true, "race", pr.def.name, "comment", tip.comment, "picks", picks, "bets", bets);
        }
        throw new WebAdmin.HttpError(404, "そのAPIはありません");
    }
}
