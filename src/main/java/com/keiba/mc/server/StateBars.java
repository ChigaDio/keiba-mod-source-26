package com.keiba.mc.server;

import com.keiba.core.Json;
import com.keiba.core.RaceDef;
import com.keiba.core.RaceInstance;
import com.keiba.core.RaceInstance.State;
import com.keiba.core.TradeSettings;
import com.keiba.core.Venue;
import com.keiba.mc.world.VenueGeometry;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * 競馬場の近くにいるプレイヤーの画面右上に、いまの段階(受付中→パドック→ゲート入り→レース中→次のレース)の
 * 残り時間つきゲージを出す。サーバーは1秒おきに RaceHudS2C で {"bar":{...}} を送り、描画はクライアントの RaceHud が行う。
 * (以前はバニラの /bossbar を使っていたが、画面上部の中央にしか出せず、26.x の実機で出なかったので、自前の HUD にした。)
 * UNVERIFIED: 26.x の実機では未確認。
 */
public final class StateBars {
    private final KeibaServer ks;
    private final Set<UUID> shown = new HashSet<>();
    private final Map<UUID, String> last = new HashMap<>();
    // セール会場のゲージ(会場の近く) / 1頭ごとのゲージ / 席に座っている人のパネル
    private final Set<UUID> sShown = new HashSet<>(), lShown = new HashSet<>(), panelShown = new HashSet<>();
    private final Map<UUID, Object[]> toasts = new HashMap<>(); // {メッセージ, 期限ms}

    public StateBars(KeibaServer ks) {
        this.ks = ks;
    }

    private static String mmss(long ms) {
        long s = Math.max(0, (ms + 999) / 1000);
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }

    private static final class Bar {
        String label, time, sub;
        int color;
        double frac;
    }

    private static String json(Bar b) {
        return json("bar", b);
    }

    private static String json(String key, Bar b) {
        return Json.write(Map.of(key, Map.of("label", b.label, "time", b.time, "sub", b.sub == null ? "" : b.sub,
                "color", b.color, "frac", Math.max(0, Math.min(1, b.frac)))));
    }

    /** 1秒おき。 */
    public void tick(long now) {
        if (TradeSettings.i("bar.enabled") == 0) {
            clearAll();
            return;
        }
        try {
            saleTick(now);
        } catch (RuntimeException e) {
            // セール側の失敗でレースのゲージを止めない
        }
        double range = TradeSettings.get("bar.range"), rangeY = TradeSettings.get("bar.rangeY");
        Set<UUID> keep = new HashSet<>();
        Map<String, Bar> byVenue = new HashMap<>();
        for (ServerPlayer p : ks.server().getPlayerList().getPlayers()) {
            Venue near = null;
            double best = Double.MAX_VALUE;
            for (Venue v : ks.data().venues.values()) {
                ServerLevel lv = ks.levelOf(v);
                if (lv == null || lv != p.level())
                    continue;
                // 競馬場の主な施設(スタンド・パドック・厩舎・券売所・ゴール)のうち、いちばん近いものまでの距離で判定する
                // (スタンド1点だけだと、複数の競馬場があるとき/競馬場が大きいとき、離れた場所でも出てしまう)
                double dmin = Double.MAX_VALUE;
                boolean any = false;
                for (String key : new String[] { "stand", "paddock", "stable", "ticket", "goal" }) {
                    Vec3 c = VenueGeometry.spot(v, key);
                    if (c == null)
                        continue;
                    any = true;
                    if (Math.abs(p.getY() - c.y) > rangeY)
                        continue; // 地下競馬場の真上の地上などでは出さない(高さが違う)
                    double dx = p.getX() - c.x, dz = p.getZ() - c.z, d2 = dx * dx + dz * dz;
                    if (d2 < dmin)
                        dmin = d2;
                }
                if (!any)
                    continue;
                if (dmin <= range * range && dmin < best) {
                    near = v;
                    best = dmin;
                }
            }
            if (near == null)
                continue;
            final Venue nv = near;
            Bar b = byVenue.computeIfAbsent(nv.id, k -> barFor(nv, now));
            if (b == null)
                continue;
            UUID u = p.getUUID();
            keep.add(u);
            String js = json(b);
            shown.add(u);
            last.put(u, js);
            com.keiba.mc.net.Net.sendHud(p, js);
        }
        for (UUID u : new ArrayList<>(shown))
            if (!keep.contains(u))
                drop(u);
    }

    private void drop(UUID u) {
        shown.remove(u);
        last.remove(u);
        ServerPlayer p = ks.server().getPlayerList().getPlayer(u);
        if (p != null)
            com.keiba.mc.net.Net.sendHud(p, "{\"bar\":{}}");
    }

    public void clearAll() {
        for (UUID u : new ArrayList<>(shown))
            drop(u);
        for (UUID u : new ArrayList<>(sShown))
            dropSale(u);
    }

    private void dropSale(UUID u) {
        boolean s = sShown.remove(u), l = lShown.remove(u), pn = panelShown.remove(u);
        ServerPlayer p = ks.server().getPlayerList().getPlayer(u);
        if (p == null)
            return;
        if (s)
            com.keiba.mc.net.Net.sendHud(p, "{\"sbar\":{}}");
        if (l)
            com.keiba.mc.net.Net.sendHud(p, "{\"lbar\":{}}");
        if (pn)
            com.keiba.mc.net.Net.sendHud(p, "{\"sale\":{}}");
    }

    /** 入札の結果などを、席のパネルに数秒出す。 */
    public void toast(UUID u, String msg, long now) {
        toasts.put(u, new Object[] { msg, now + 5000L });
    }

    // ------------------------------------------------------------------ セール会場のゲージ

    private Bar saleBar(com.keiba.core.Sales.Event e, long now) {
        Bar b = new Bar();
        b.color = 0xB58BE8;
        switch (e.state) {
            case LISTING: {
                long total = Math.max(1, e.receivingMs - e.listingOpenMs);
                long left = Math.max(0, e.receivingMs - now);
                b.label = "セール 出品受付中";
                b.time = mmss(left);
                b.sub = e.venueName + "  " + e.lots.size() + "頭";
                b.frac = left / (double) total;
                return b;
            }
            case RECEIVING: {
                long total = Math.max(1, e.startMs - e.receivingMs);
                long left = Math.max(0, e.startMs - now);
                b.label = "セール 開始まで";
                b.time = mmss(left);
                b.sub = e.venueName + "  搬入中・" + e.lots.size() + "頭";
                b.frac = left / (double) total;
                return b;
            }
            case AUCTION: {
                int n = e.lots.size();
                b.label = "セール開催中";
                b.time = Math.min(n, e.cur + 1) + "/" + n + "頭目";
                b.sub = e.venueName;
                b.frac = n <= 0 ? 1 : (e.cur + 1) / (double) n;
                return b;
            }
            default:
                return null;
        }
    }

    /** 競り中の1頭分: 紹介・競り・結果のそれぞれの残り時間。 */
    private Bar lotBar(com.keiba.core.Sales.Event e, long now) {
        com.keiba.core.Sales.Lot l = e.lot();
        if (e.state != com.keiba.core.Sales.State.AUCTION || l == null)
            return null;
        Bar b = new Bar();
        long total = Math.max(1, e.phaseEndMs - e.phaseStartMs), left = Math.max(0, e.phaseEndMs - now);
        b.frac = left / (double) total;
        b.time = mmss(left);
        switch (e.phase) {
            case PRESENT:
                b.label = "No." + l.no + " 紹介";
                b.sub = l.horseName;
                b.color = 0x6FC3E8;
                break;
            case BID:
                b.label = "No." + l.no + " 競り";
                b.sub = l.horseName + "  " + (l.bid > 0 ? com.keiba.core.Money.fmt(l.bid) : "開始 " + com.keiba.core.Money.fmt(l.startPrice));
                b.color = 0xF0A04F;
                break;
            default:
                b.label = "No." + l.no + " 結果";
                b.sub = l.horseName + "  " + (l.status == com.keiba.core.Sales.LotStatus.SOLD ? com.keiba.core.Money.fmt(l.soldPrice) + "で落札" : "売れ残り");
                b.color = l.status == com.keiba.core.Sales.LotStatus.SOLD ? 0x4FBF7F : 0x93AA9A;
                break;
        }
        return b;
    }

    private void saleTick(long now) {
        if (ks.trade() == null)
            return;
        double range = TradeSettings.get("bar.saleRange");
        Set<UUID> keepS = new HashSet<>(), keepL = new HashSet<>(), keepP = new HashSet<>();
        for (ServerPlayer p : ks.server().getPlayerList().getPlayers()) {
            String seatV = ks.stage() == null ? null : ks.stage().seatVenue(p);
            com.keiba.core.Sales.Event ev = null;
            com.keiba.core.SaleVenue vv = null;
            double best = Double.MAX_VALUE;
            String dim = p.level().dimension().identifier().toString();
            for (com.keiba.core.SaleVenue v : ks.trade().sales.venues()) {
                if (!v.built || !v.placed() || !v.dim.equals(dim))
                    continue;
                com.keiba.core.Sales.Event e = ks.trade().sales.activeAt(v.id);
                if (e == null)
                    continue;
                double dx = p.getX() - v.x, dz = p.getZ() - v.z, d2 = dx * dx + dz * dz;
                boolean sitting = v.id.equals(seatV);
                if ((sitting || d2 <= range * range) && d2 < best) {
                    best = d2;
                    ev = e;
                    vv = v;
                }
            }
            UUID u = p.getUUID();
            if (ev == null)
                continue;
            Bar sb = saleBar(ev, now), lb = lotBar(ev, now);
            if (sb != null) {
                keepS.add(u);
                sShown.add(u);
                com.keiba.mc.net.Net.sendHud(p, json("sbar", sb));
            }
            if (lb != null) {
                keepL.add(u);
                lShown.add(u);
                com.keiba.mc.net.Net.sendHud(p, json("lbar", lb));
            }
            // 席に座っている人には、いまの馬と値段のパネル(入札ボタン用)も送る
            if (vv.id.equals(seatV) && ev.state == com.keiba.core.Sales.State.AUCTION && ev.lot() != null) {
                com.keiba.core.Sales.Lot l = ev.lot();
                com.keiba.core.Horse h = ks.data().horse(l.horseId);
                Object[] t = toasts.get(u);
                String toast = t != null && (Long) t[1] > now ? (String) t[0] : "";
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("event", ev.id);
                m.put("no", l.no);
                m.put("total", ev.lots.size());
                m.put("name", l.horseName);
                m.put("sub", (h == null ? "" : h.sex.label + " " + Math.max(0, (int) Math.floor(h.ageYears(now, com.keiba.core.Training.CFG.yearMs))) + "歳") + "  売主 " + l.sellerName);
                m.put("bid", l.bid);
                m.put("start", l.startPrice);
                m.put("bidder", l.bidderName);
                m.put("leading", l.bidderUuid.equals(p.getStringUUID()));
                m.put("mine", l.sellerUuid.equals(p.getStringUUID()));
                m.put("minNext", com.keiba.core.Sales.minNextBid(l));
                m.put("reserveMet", l.reserveMet());
                m.put("phase", ev.phase.name());
                m.put("left", Math.max(0, ev.phaseEndMs - now));
                m.put("status", l.status.name());
                m.put("sold", l.soldPrice);
                m.put("wallet", ks.economy().balance(p.getStringUUID()));
                m.put("toast", toast);
                keepP.add(u);
                panelShown.add(u);
                com.keiba.mc.net.Net.sendHud(p, Json.write(Map.of("sale", m)));
            }
        }
        for (UUID u : new ArrayList<>(sShown))
            if (!keepS.contains(u)) {
                sShown.remove(u);
                ServerPlayer p = ks.server().getPlayerList().getPlayer(u);
                if (p != null)
                    com.keiba.mc.net.Net.sendHud(p, "{\"sbar\":{}}");
            }
        for (UUID u : new ArrayList<>(lShown))
            if (!keepL.contains(u)) {
                lShown.remove(u);
                ServerPlayer p = ks.server().getPlayerList().getPlayer(u);
                if (p != null)
                    com.keiba.mc.net.Net.sendHud(p, "{\"lbar\":{}}");
            }
        for (UUID u : new ArrayList<>(panelShown))
            if (!keepP.contains(u)) {
                panelShown.remove(u);
                ServerPlayer p = ks.server().getPlayerList().getPlayer(u);
                if (p != null)
                    com.keiba.mc.net.Net.sendHud(p, "{\"sale\":{}}");
            }
    }

    // ------------------------------------------------------------------ 段階ごとの中身

    private long sec(String key) {
        return TradeSettings.l(key) * 1000L;
    }

    /** その段階の「発走(レース中になる)」までの残り(ms)。 */
    private long untilStart(RaceInstance i, long now) {
        long r = ks.scheduler().remaining(i, now);
        switch (i.state) {
            case REGISTRATION:
                return r + sec("race.prepSec") + sec("race.transferSec") + sec("race.stableSec") + sec("race.paddockSec")
                        + sec("race.gateSec");
            case PREP:
                return r + sec("race.transferSec") + sec("race.stableSec") + sec("race.paddockSec") + sec("race.gateSec");
            case TRANSFER:
                return r + sec("race.stableSec") + sec("race.paddockSec") + sec("race.gateSec");
            case STABLE:
                return r + sec("race.paddockSec") + sec("race.gateSec");
            case PADDOCK:
                return r + sec("race.gateSec");
            default:
                return r;
        }
    }

    private Bar barFor(Venue v, long now) {
        RaceInstance cur = null; // 発走にいちばん近い進行中のレース
        List<RaceInstance> waiting = new ArrayList<>();
        for (RaceInstance i : ks.scheduler().activeOf(v.id)) {
            State s = i.state;
            if (s.ordinal() >= State.PREP.ordinal() && s.ordinal() <= State.RACING.ordinal()) {
                if (cur == null || s.ordinal() > cur.state.ordinal())
                    cur = i;
            } else if (s == State.REGISTRATION)
                waiting.add(i);
        }
        Bar b = new Bar();
        if (cur != null) {
            RaceDef d = ks.data().races.get(cur.raceId);
            String nm = d == null ? "" : d.name;
            long r = ks.scheduler().remaining(cur, now);
            b.sub = nm;
            switch (cur.state) {
                case PREP:
                case TRANSFER:
                case STABLE: {
                    long total = sec("race.prepSec") + sec("race.transferSec") + sec("race.stableSec") + sec("race.paddockSec");
                    long close = untilStart(cur, now) - sec("race.gateSec"); // 馬券の締切(ゲート入り)まで
                    b.label = "馬券受付中";
                    b.time = mmss(close);
                    b.sub = nm + "  締切まで";
                    b.color = 0xE3B64F;
                    b.frac = total <= 0 ? 1 : close / (double) total;
                    return b;
                }
                case PADDOCK:
                    b.label = "パドック";
                    b.time = mmss(r);
                    b.sub = nm + "  残り";
                    b.color = 0xE58FC5;
                    b.frac = sec("race.paddockSec") <= 0 ? 1 : r / (double) sec("race.paddockSec");
                    return b;
                case GATE:
                    b.label = "ゲート入り";
                    b.time = mmss(r);
                    b.sub = nm + "  発走まで";
                    b.color = 0xE5574F;
                    b.frac = sec("race.gateSec") <= 0 ? 1 : r / (double) sec("race.gateSec");
                    return b;
                default:
                    b.label = "レース中";
                    b.time = "";
                    b.sub = nm;
                    b.color = 0x4FBF7F;
                    b.frac = 1;
                    return b;
            }
        }
        // 進行中のレースが無い(結果発表のあと・受付中だけ): 次のレースが始まるまで
        RaceInstance next = null;
        for (RaceInstance i : waiting)
            if (next == null || untilStart(i, now) < untilStart(next, now))
                next = i;
        if (next == null)
            return null;
        RaceDef d = ks.data().races.get(next.raceId);
        long left = untilStart(next, now);
        long window = sec("race.prepSec") + sec("race.transferSec") + sec("race.stableSec") + sec("race.paddockSec")
                + sec("race.gateSec");
        b.label = "次のレース";
        b.time = mmss(left);
        b.sub = (d == null ? "" : d.name) + "  発走まで";
        b.color = 0x5FA8E8;
        b.frac = window <= 0 ? 1 : Math.min(1.0, left / (double) window);
        return b;
    }
}
