package com.keiba.web;

import com.keiba.core.*;

import java.util.*;

/** ファンレター・請求書・左下ログのAPI。マイページとゲーム内タブレット(UiService)が同じものを使う。 */
public final class PostalApi {
    private PostalApi() {}

    // ---- ファンレター
    public static Map<String, Object> letters(GameData data, String uuid, String name, long now) { return data.letters.mine(uuid, name, now); }

    public static Map<String, Object> letterAction(GameData data, String uuid, String name, String action, Map<String, Object> in, long now) {
        String id = Json.str(in, "id", "");
        switch (action) {
            case "read": { data.letters.markRead(uuid, id); return Json.map("ok", true, "unread", data.letters.unread(uuid)); }
            case "readall": { data.letters.markRead(uuid, "*"); return Json.map("ok", true, "unread", 0); }
            case "claim": {
                Ranch.Res r = data.letters.claim(uuid, id, now);
                Map<String, Object> o = Json.map("ok", r.ok, "message", r.message, "unread", data.letters.unread(uuid));
                if (!r.ok) o.put("error", r.message);
                return o;
            }
            default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
        }
    }

    // ---- 請求書
    public static Map<String, Object> invoices(GameData data, Economy eco, String uuid, long now) {
        Map<String, Object> in = data.invoices.inbox(eco, uuid, now), out = data.invoices.sent(eco, uuid, now);
        return Json.map("enabled", Invoices.enabled(), "inbox", in, "sent", out, "nearby", data.invoices.nearby(uuid), "mc", data.mc != null,
                "balance", eco.balance(uuid), "hasPassport", data.passportHolder(uuid), "pending", data.invoices.pendingFor(uuid, now));
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> invoiceAction(GameData data, Economy eco, String uuid, String name, String action, Map<String, Object> in, long now) {
        Ranch.Res r;
        switch (action) {
            case "create": {
                String to = Json.str(in, "to", "");
                if (to.isEmpty() && !Json.str(in, "toName", "").isEmpty()) {   // 名前で指定
                    String q = Json.str(in, "toName", "").trim();
                    for (Map<String, Object> m : data.invoices.findPlayers(q, uuid, 50)) if (Json.str(m, "name", "").equalsIgnoreCase(q)) to = Json.str(m, "uuid", "");
                    if (to.isEmpty()) return fail("その名前のプレイヤーが見つかりません: " + q);
                }
                List<Map<String, Object>> lines = new ArrayList<>();
                for (Object o : Json.list(in, "lines")) if (o instanceof Map) lines.add((Map<String, Object>) o);
                r = data.invoices.create(uuid, name, to, Json.l(in, "money", 0), lines, Json.str(in, "note", ""), now);
                break;
            }
            case "pay": r = data.invoices.pay(eco, uuid, Json.str(in, "id", ""), now); break;
            case "decline": r = data.invoices.decline(uuid, Json.str(in, "id", ""), now); break;
            case "cancel": r = data.invoices.cancel(uuid, Json.str(in, "id", ""), now); break;
            default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
        }
        Map<String, Object> o = invoices(data, eco, uuid, now);
        o.put("ok", r.ok); o.put("message", r.message);
        if (!r.ok) o.put("error", r.message);
        return o;
    }

    private static Map<String, Object> fail(String m) { return Json.map("ok", false, "message", m, "error", m); }

    /** 検索: kind=player(名前)・item(アイテム。マイクラ全アイテム+闇市)。 */
    public static Map<String, Object> search(GameData data, String uuid, String kind, String q, long now) {
        List<Object> out = new ArrayList<>();
        if ("player".equals(kind)) {
            for (Map<String, Object> m : data.invoices.findPlayers(q, uuid, 20)) out.add(m);
        } else {
            String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
            if (data.mc != null && !needle.isEmpty())
                for (String[] s : data.mc.search(needle, 30)) out.add(Json.map("k", "mc", "id", s[0], "name", ItemNames.JA_OR(s[0], s[1])));
            // 日本語名でも探せるように、よく出るアイテムの辞書からも
            if (data.mc != null && !needle.isEmpty())
                for (String id : ItemNames.ids()) if (ItemNames.ja(id).contains(needle) && data.mc.nameOf(id) != null && out.stream().noneMatch(o -> Json.str(Json.obj0(o), "id", "").equals(id)))
                    out.add(0, Json.map("k", "mc", "id", id, "name", ItemNames.ja(id)));
            if (data.passportHolder(uuid))
                for (SpecialItems.Item it : SpecialItems.onSale())
                    if (it.kind != SpecialItems.Kind.PASSPORT && (needle.isEmpty() || it.name.toLowerCase(Locale.ROOT).contains(needle) || it.id.contains(needle)))
                        out.add(Json.map("k", "sp", "id", it.id, "name", it.name + "(闇市)"));
        }
        return Json.map("items", out.size() > 40 ? new ArrayList<>(out.subList(0, 40)) : out);
    }
}
