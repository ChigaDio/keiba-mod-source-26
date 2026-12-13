package com.keiba.web;

import com.keiba.core.*;

import java.util.*;

/** 管理者向け: 視聴者・事務所・一口馬主・ニュース・引退式の管理(/api/viewers など)。 */
final class StreamerAdmin {
    private final GameData data;
    private final Economy eco;
    private final Viewers viewers;

    StreamerAdmin(GameData data, Economy eco, Viewers viewers) { this.data = data; this.eco = eco; this.viewers = viewers; }

    static boolean handles(String head) {
        return head.equals("viewers") || head.equals("teams") || head.equals("clubs") || head.equals("news") || head.equals("ceremonies");
    }

    Object handle(String method, String[] seg, Map<String, Object> in, String query, long now) {
        boolean post = method.equals("POST") || method.equals("PUT");
        switch (seg[0]) {
            case "viewers": {
                if (seg.length == 1) return Json.map("items", viewers.list(300), "count", viewers.count());
                String id = seg[1].startsWith(Viewers.PREFIX) ? seg[1] : Viewers.uuidFor(seg[1]);
                if (method.equals("DELETE")) {
                    if (!viewers.delete(id)) throw new WebAdmin.HttpError(404, "視聴者が見つかりません");
                    return Json.map("ok", true);
                }
                if (!post || seg.length < 3) throw new WebAdmin.HttpError(405, "未対応の操作です");
                switch (seg[2]) {
                    case "reset": {
                        String pw = viewers.resetPassword(id, now);
                        if (pw == null) throw new WebAdmin.HttpError(404, "視聴者が見つかりません");
                        return Json.map("ok", true, "password", pw);
                    }
                    case "caster": {
                        if (!viewers.setCaster(id, Json.b(in, "on", true))) throw new WebAdmin.HttpError(404, "視聴者が見つかりません");
                        return Json.map("ok", true);
                    }
                    case "balance": {
                        long b = Json.l(in, "set", -1);
                        if (b < 0 || b > 1_000_000_000L) throw new IllegalArgumentException("金額が不正です");
                        eco.setBalance(id, b);
                        return Json.map("ok", true, "balance", eco.balance(id));
                    }
                    default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
                }
            }
            case "teams": {
                if (seg.length == 1) return Json.map("items", data.teams.all());
                if (method.equals("DELETE")) { Teams.Res r = data.teams.delete(seg[1]); return Json.map("ok", r.ok, "message", r.message); }
                if (post && seg.length == 3 && seg[2].equals("kick")) { Teams.Res r = data.teams.kick("", Json.str(in, "uuid", ""), true); return Json.map("ok", r.ok, "message", r.message); }
                throw new WebAdmin.HttpError(405, "未対応の操作です");
            }
            case "clubs": {
                if (seg.length == 1) {
                    List<Object> l = new ArrayList<>();
                    for (Club.Offer o : data.club.list(null)) { if (l.size() >= 200) break; l.add(data.club.view(o, null, now)); }
                    return Json.map("items", l, "now", now);
                }
                if (post && seg.length == 3 && seg[2].equals("cancel")) { Club.Res r = data.club.cancel(eco, seg[1], "", true, now); return Json.map("ok", r.ok, "message", r.message); }
                throw new WebAdmin.HttpError(405, "未対応の操作です");
            }
            case "news": {
                if (post) {
                    String text = Json.str(in, "text", "").trim();
                    if (text.isEmpty() || text.length() > 200) throw new IllegalArgumentException("お知らせは1〜200文字にしてください");
                    data.news.add("admin", text, Json.str(in, "link", ""), now);
                    return Json.map("ok", true);
                }
                return Json.map("items", data.news.list(100));
            }
            case "ceremonies": return Json.map("items", data.records.ceremonies(100));
            default: throw new WebAdmin.HttpError(404, "そのAPIはありません");
        }
    }
}
