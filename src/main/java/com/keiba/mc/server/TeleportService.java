package com.keiba.mc.server;

import com.keiba.core.Json;
import com.keiba.core.RanchSite;
import com.keiba.core.SaleVenue;
import com.keiba.core.TradeSettings;
import com.keiba.core.Venue;
import com.keiba.mc.world.VenueGeometry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * タブレットの「テレポート」。各競馬場(券売所・観客席・パドック・厩舎・ゴール)、セール会場、自分の牧場、他の人の牧場へ一瞬で移動する。
 * 行き先はサーバーが作る一覧の中だけ(クライアントは種類と id を送るだけ)。設定(管理画面): tp.enabled / tp.cooldownSec / tp.otherRanch。
 * UNVERIFIED: 26.x の実機では未確認。
 */
public final class TeleportService {
    private final KeibaServer ks;
    private final Map<UUID, Long> last = new HashMap<>();

    public TeleportService(KeibaServer ks) {
        this.ks = ks;
    }

    private static final String[][] VENUE_SPOTS = { { "ticket", "券売所" }, { "stand", "観客席" }, { "goal", "ゴール前" },
            { "paddock", "パドック" }, { "stable", "厩舎" } };

    private ServerLevel levelOf(String dim) {
        try {
            return ks.server().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ 画面

    public Map<String, Object> screen(ServerPlayer p) {
        boolean on = TradeSettings.i("tp.enabled") != 0;
        long wait = leftMs(p);
        List<Object> groups = new ArrayList<>();
        // 競馬場
        List<Object> vs = new ArrayList<>();
        for (Venue v : ks.data().venues.values()) {
            if (com.keiba.core.Underground.isVenue(v) && !com.keiba.core.Underground.canVisit(ks.store(), p.getStringUUID()))
                continue;   // 地下競馬場は、裏パスポートのランクが足りる人にだけ現れる
            List<Object> sp = new ArrayList<>();
            for (String[] s : VENUE_SPOTS)
                if (VenueGeometry.spot(v, s[0]) != null)
                    sp.add(Json.map("key", s[0], "label", s[1]));
            if (!sp.isEmpty() && ks.levelOf(v) != null)
                vs.add(Json.map("kind", "venue", "id", v.id, "label", v.name, "spots", sp));
        }
        groups.add(Json.map("title", "競馬場", "items", vs));
        // セール会場
        List<Object> ss = new ArrayList<>();
        if (ks.trade() != null && ks.stage() != null)
            for (SaleVenue sv : ks.trade().sales.venues())
                if (sv.built && ks.stage().doorSpot(sv) != null)
                    ss.add(Json.map("kind", "sale", "id", sv.id, "label", sv.name, "spots", new ArrayList<Object>()));
        groups.add(Json.map("title", "セール会場", "items", ss));
        // 銀行(建ててある支店)
        List<Object> bks = new ArrayList<>();
        if (com.keiba.core.Bank.enabled())
            for (com.keiba.core.Bank.Branch b : ks.data().bank.builtBranches())
                if (levelOf(b.dim) != null)
                    bks.add(Json.map("kind", "bank", "id", b.id, "label", b.name + (b.size.equals("L") ? "(大型)" : "(小型)"), "spots", new ArrayList<Object>()));
        groups.add(Json.map("title", "銀行", "items", bks));
        // 牧場
        List<Object> mine = new ArrayList<>(), others = new ArrayList<>();
        for (RanchSite s : ks.sites().all()) {
            if (!s.built() || !s.placed())
                continue;
            String nm = s.ownerName.isEmpty() ? "牧場" : s.ownerName + "の牧場";
            if (s.ownerUuid.equals(p.getStringUUID()))
                mine.add(Json.map("kind", "ranch", "id", s.ownerUuid, "label", "自分の牧場", "spots", new ArrayList<Object>()));
            else
                others.add(Json.map("kind", "ranch", "id", s.ownerUuid, "label", nm, "spots", new ArrayList<Object>()));
        }
        // 競馬協会(バベルの塔): 協会・カジノ、住人なら部屋・倉庫
        if (ks.babel() != null && ks.babel().active() && ks.trade() != null) {
            List<Object> bs = new ArrayList<>();
            com.keiba.core.Babel bb = ks.trade().babel;
            for (Object o : bb.destinations(p.getStringUUID())) {
                Map<?, ?> d = (Map<?, ?>) o;
                String kd = String.valueOf(d.get("kind"));
                String did = String.valueOf(((Number) d.get("id")).longValue());
                int fl = kd.equals("floor") ? Integer.parseInt(did) : 0;
                if (kd.equals("floor") && fl != 1 && fl != 2 && fl != 3) continue;   // 階は協会・カジノだけ(上の階はエレベーターで)
                if (!Boolean.TRUE.equals(d.get("ok"))) continue;
                bs.add(Json.map("kind", "babel", "id", kd + ":" + did, "label", kd.equals("floor") ? (fl == 1 ? "協会(受付)" : fl == 2 ? "カジノ" : "ハイランクカジノ") : String.valueOf(d.get("label")), "spots", new ArrayList<Object>()));
            }
            groups.add(Json.map("title", "競馬協会 バベルの塔", "items", bs));
        }
        groups.add(Json.map("title", "自分の牧場", "items", mine));
        if (TradeSettings.i("tp.otherRanch") != 0)
            groups.add(Json.map("title", "他のプレイヤーの牧場", "items", others));
        return Json.map("enabled", on, "waitMs", wait, "groups", groups);
    }

    private long leftMs(ServerPlayer p) {
        Long l = last.get(p.getUUID());
        if (l == null)
            return 0;
        return Math.max(0, TradeSettings.l("tp.cooldownSec") * 1000L - (System.currentTimeMillis() - l));
    }

    // ------------------------------------------------------------------ 実行

    /** @return {メッセージ, "1"成功/"0"失敗} */
    public String[] go(ServerPlayer p, String kind, String id, String spot) {
        if (TradeSettings.i("tp.enabled") == 0)
            return new String[] { "テレポートは管理者が停止しています", "0" };
        if (ks.director().isWatching(p.getUUID()))
            return new String[] { "観戦中は移動できません(スニークで観戦をやめてから)", "0" };
        long wait = leftMs(p);
        if (wait > 0)
            return new String[] { "あと " + (wait / 1000 + 1) + " 秒で移動できます", "0" };
        ServerLevel lv = null;
        Vec3 at = null;
        String label = "";
        switch (kind) {
            case "venue": {
                Venue v = ks.data().venues.get(id);
                if (v == null)
                    return new String[] { "その競馬場は見つかりません", "0" };
                if (com.keiba.core.Underground.isVenue(v) && !com.keiba.core.Underground.canVisit(ks.store(), p.getStringUUID()))
                    return new String[] { "その競馬場は見つかりません", "0" };
                lv = ks.levelOf(v);
                at = VenueGeometry.spot(v, spot.isEmpty() ? "ticket" : spot);
                label = v.name;
                break;
            }
            case "sale": {
                SaleVenue sv = ks.trade() == null ? null : ks.trade().sales.venue(id);
                if (sv == null || !sv.built || ks.stage() == null)
                    return new String[] { "そのセール会場は使えません", "0" };
                lv = levelOf(sv.dim);
                at = ks.stage().doorSpot(sv);
                label = sv.name;
                break;
            }
            case "bank": {
                com.keiba.core.Bank.Branch b = ks.data().bank.branch(id);
                if (b == null || !b.built || !com.keiba.core.Bank.enabled())
                    return new String[] { "その銀行は使えません", "0" };
                lv = levelOf(b.dim);
                int[] w = com.keiba.core.BankPlan.world(b.x, b.y, b.z, b.rot, 0, -2, 0);
                at = new Vec3(w[0] + 0.5, w[1] + 1, w[2] + 0.5);
                label = b.name;
                break;
            }
            case "babel": {
                if (ks.babel() == null) return new String[] { "バベルの塔は使えません", "0" };
                String[] br = ks.babel().teleport(p, id);
                if (br[1].equals("1")) last.put(p.getUUID(), System.currentTimeMillis());
                return br;
            }
            case "ranch": {
                RanchSite s = ks.sites().get(id);
                if (s == null || !s.built() || !s.placed())
                    return new String[] { "その牧場はまだできていません", "0" };
                if (!id.equals(p.getStringUUID()) && TradeSettings.i("tp.otherRanch") == 0)
                    return new String[] { "他のプレイヤーの牧場へは移動できない設定です", "0" };
                lv = levelOf(s.dim);
                at = ks.ranch().siteSpot(s, "yard");
                if (at == null)
                    at = ks.ranch().siteSpot(s, "home");
                label = id.equals(p.getStringUUID()) ? "自分の牧場" : s.ownerName + "の牧場";
                break;
            }
            default:
                return new String[] { "行き先が分かりません", "0" };
        }
        if (lv == null || at == null)
            return new String[] { "その場所はいま読み込めません", "0" };
        if (p.isPassenger())
            p.stopRiding();
        p.teleportTo(lv, at.x, at.y + 0.1, at.z, Set.of(), p.getYRot(), p.getXRot(), false);
        last.put(p.getUUID(), System.currentTimeMillis());
        return new String[] { label + "へ移動しました", "1" };
    }
}
