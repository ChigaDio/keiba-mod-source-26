package com.keiba.web;

import com.keiba.core.*;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** スポーツ紙の記事とライバルの一覧(視聴者ページ向けの公開API と 管理API で共用)。能力値は含まない。 */
final class PaperApi {
    private PaperApi() {}

    private static String q(String query, String key) {
        if (query == null) return "";
        for (String p : query.split("&")) {
            int i = p.indexOf('=');
            if (i > 0 && p.substring(0, i).equals(key)) return URLDecoder.decode(p.substring(i + 1), StandardCharsets.UTF_8);
        }
        return "";
    }

    private static int qi(String query, String key, int def, int min, int max) {
        try { return Math.max(min, Math.min(max, Integer.parseInt(q(query, key)))); } catch (NumberFormatException e) { return def; }
    }

    /** GET /paper?limit=&kind=&horse=&before=  /  GET /paper/<id> */
    static Object paper(GameData data, String[] seg, String query) { return paper(data, seg, query, true); }

    /** ugOk=false なら、地下競馬の記事は一覧にも出さず、直接開こうとしても「ありません」にする。 */
    static Object paper(GameData data, String[] seg, String query, boolean ugOk) {
        if (seg.length >= 2) {
            long id;
            try { id = Long.parseLong(seg[1]); } catch (NumberFormatException e) { throw new WebAdmin.HttpError(404, "その記事はありません"); }
            Map<String, Object> m = data.articles.get(id);
            if (m == null || (!ugOk && Json.b(m, "ug", false))) throw new WebAdmin.HttpError(404, "その記事は古くなって残っていません");
            return m;
        }
        String kind = q(query, "kind");
        if (!Arrays.asList("preview", "result", "rival", "sale", "market", "news", "pickup").contains(kind)) kind = "";
        int limit = qi(query, "limit", 20, 1, 60);
        long before = qi(query, "before", 0, 0, Integer.MAX_VALUE);
        return Json.map("items", data.articles.list(limit, kind, q(query, "horse"), before, ugOk), "last", data.articles.lastId(), "count", data.articles.count());
    }

    /** GET /ranks?type=owner|farm|horse|sire|foal&period=daily|weekly&offset=&age=&sex=colt|filly */
    static Object board(GameData data, String query, long now) {
        return data.boards.view(q(query, "type"), q(query, "period"), qi(query, "offset", 0, 0, 60), qi(query, "age", 0, 0, 20), q(query, "sex"), now);
    }

    /** GET /rivals?horse=<馬ID> … その馬のライバル / 指定なし … 成立したライバルの新しい順 */
    static Object rivals(GameData data, String query) {
        String horse = q(query, "horse");
        if (!horse.isEmpty()) return Json.map("items", data.rivals.ofHorse(horse, 20));
        return Json.map("items", data.rivals.list(qi(query, "limit", 40, 1, 200), true), "count", data.rivals.count(true));
    }
}
