package com.keiba.web;

import com.keiba.core.*;

import java.util.*;

/** 世界イベントの API。画面用(だれでも)・闇開催人に払って開催(プレイヤー)・管理(予約・即時開催・中止)。 */
public final class WorldApi {
    private WorldApi() {}

    /** バナー用。だれにでも見える。uuid があれば、闇開催の状態も付ける。 */
    public static Map<String, Object> view(GameData data, String uuid, long now) {
        Map<String, Object> v = data.world.view(now);
        v.put("now", now);
        if (uuid != null && com.keiba.core.Underground.canSee(data.store, uuid)) v.put("host", data.world.hostState(uuid, now));   // 裏パスポートが無い人には、闇開催人への依頼を見せない
        return v;
    }

    /** 画面用(GET)と、闇開催人に払って侵略を開く(POST host)。 */
    public static Map<String, Object> player(GameData data, Economy eco, String name, String method, String[] seg, String uuid, long now) {
        if (method.equals("POST") && seg.length >= 2) {
            if (uuid == null) throw new WebAdmin.HttpError(401, "ログインしてください");
            if (!seg[1].equals("host")) throw new WebAdmin.HttpError(404, "そんな操作はありません");
            WorldEvents.Res r = data.world.host(eco, uuid, name, now);
            Map<String, Object> o = view(data, uuid, now);
            o.put("ok", r.ok); o.put("message", r.message); o.put("balance", eco.balance(uuid));
            if (!r.ok) o.put("error", r.message);
            return o;
        }
        return view(data, uuid, now);
    }

    /** 管理用。GET=いまの状態・予約・履歴 / POST start|stop|reserve|cancel。 */
    public static Object admin(GameData data, String method, String[] seg, Map<String, Object> in, long now) {
        if (method.equals("POST") && seg.length >= 2) {
            WorldEvents.Res r;
            switch (seg[1]) {
                case "start": r = data.world.start(WorldEvents.Kind.parse(Json.str(in, "kind", ""), WorldEvents.Kind.INVASION), "", "管理者", "admin", (int) Json.l(in, "durMin", 0), now); break;
                case "stop": r = data.world.stop(now) ? ok("開催中のイベントを終わらせました") : fail("開催中のイベントはありません"); break;
                case "reserve": {
                    long at = Json.l(in, "at", 0);
                    if (at <= 0) at = now + Math.max(1, Json.l(in, "inMin", 0)) * 60_000L;
                    r = data.world.reserve(WorldEvents.Kind.parse(Json.str(in, "kind", ""), WorldEvents.Kind.INVASION), at, (int) Json.l(in, "durMin", 0), "管理者", now);
                    break;
                }
                case "cancel": r = data.world.cancel(Json.str(in, "id", "")) ? ok("予約を取り消しました") : fail("その予約はありません"); break;
                default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
            }
            Map<String, Object> o = data.world.adminView(now);
            o.put("ok", r.ok); o.put("message", r.message);
            if (!r.ok) o.put("error", r.message);
            return o;
        }
        Map<String, Object> o = data.world.adminView(now);
        int n = (int) Json.l(in == null ? Json.map() : in, "sample", -1);
        o.put("sample", WorldNews.startAt(WorldEvents.Kind.INVASION, Math.floorMod(n < 0 ? (int) (now / 1000) : n, WorldNews.startVariants(WorldEvents.Kind.INVASION))));
        return o;
    }

    private static WorldEvents.Res ok(String m) { return mk(true, m); }
    private static WorldEvents.Res fail(String m) { return mk(false, m); }
    private static WorldEvents.Res mk(boolean ok, String m) {
        // WorldEvents.Res のコンストラクタは非公開なので、リフレクションを避けて start/cancel の結果型を作り直す
        return WorldEvents.res(ok, m);
    }
}
