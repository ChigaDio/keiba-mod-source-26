package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.*;
import java.util.function.BiConsumer;

/**
 * 売買の共通部品。馬の所有権の移転・購入できる頭数の確認・売り手/買い手へのお知らせ(Web のお知らせ + ゲーム内チャット)。
 * セール(Sales)・売買サイト(Market)・コンピューター馬主(CpuOwners)が共有する。
 */
public final class Trade {
    public final GameData data;
    public final Economy eco;
    /** ゲーム内通知(uuid, 文)。Minecraft 側がチャットに出す。cpu: には呼ばれない */
    public volatile BiConsumer<String, String> notifier = (u, m) -> {};
    /** 馬の持ち主や居場所が変わったとき(馬, 前の持ち主, 新しい持ち主)。Minecraft 側が馬の実体を移す */
    public volatile TriConsumer<Horse, String, String> onMoved = (h, a, b) -> {};
    /** コンピューター馬主の管理(買う側の頭数上限の確認に使う)。 */
    public CpuOwners cpus;
    /** レースとの突き合わせに使う(売買に出す馬の出走登録を外す・レース中の馬の売買を止める)。 */
    public volatile Scheduler scheduler;
    public volatile AutoRaces autos;

    /** 取引が成立したとき(売り手, 買い手, 馬, 値段, 種類 sale/market/direct, 時刻)。生産牧場の友好度などが使う。 */
    public volatile DealListener dealHook = (a, b, h, p, k, n) -> {};
    @FunctionalInterface public interface DealListener { void deal(String seller, String buyer, Horse h, long price, String kind, long now); }

    public void deal(String seller, String buyer, Horse h, long price, String kind, long now) {
        long big = TradeSettings.l("news.bigSale");
        if (big > 0 && price >= big && h != null) {
            try {
                data.news.add(kind.equals("sale") ? "sale" : "market", (kind.equals("sale") ? "【セール】" : "【売買】") + h.name + "が" + Money.fmt(price) + "で取引されました("
                        + nameOf(seller) + " → " + nameOf(buyer) + ")", "horse:" + h.id, now);
            } catch (RuntimeException ignored) { }
        }
        try { dealHook.deal(seller, buyer, h, price, kind, now); } catch (RuntimeException ignored) { }
    }

    @FunctionalInterface public interface TriConsumer<A, B, C> { void accept(A a, B b, C c); }

    public Trade(GameData data, Economy eco) { this.data = data; this.eco = eco; }

    public static long yearMs() { return Training.CFG.yearMs; }

    // ------------------------------------------------------------------ お知らせ

    /** 通知(Web のお知らせ + ゲーム内)。コンピューター馬主には送らない。 */
    public void tell(String uuid, String kind, String text, long now) {
        if (uuid == null || uuid.isEmpty() || CpuOwner.isCpu(uuid)) return;
        Notices.add(data.store, uuid, kind, text, now);
        try { notifier.accept(uuid, text); } catch (RuntimeException ignored) { }
    }

    public String nameOf(String uuid) {
        if (CpuOwner.isCpu(uuid) && cpus != null) { CpuOwner o = cpus.get(uuid.substring(CpuOwner.PREFIX.length())); return o == null ? uuid : o.name; }
        return Players.nameOf(data, uuid);
    }

    // ------------------------------------------------------------------ レースとの排他

    /**
     * レースに出ているため売買できない馬なら、その理由。出走登録が「受付中(締め切り前)」だけなら null(出品するとき自動で取り消す)。
     * 出走が確定した・走っている・自動レースの締め切りが過ぎた、のどれかなら理由を返す。
     */
    public String raceBusy(Horse h, long now) {
        if (h == null) return null;
        Scheduler s = scheduler; AutoRaces a = autos;
        if (s != null) { String r = s.releaseEntries(h, now, false); if (r != null) return r; }
        if (a != null) { String r = a.releaseEntry(h, now, false); if (r != null) return r; }
        return null;
    }

    /** 売買に出す馬の出走登録を、受付中のものだけ取り消す(登録料は返金)。取り消せない登録があれば、何も取り消さずに理由を返す。 */
    public String releaseFromRaces(Horse h, long now) {
        String busy = raceBusy(h, now);
        if (busy != null) return busy;
        Scheduler s = scheduler; AutoRaces a = autos;
        if (s != null) { String r = s.releaseEntries(h, now, true); if (r != null) return r; }
        if (a != null) { String r = a.releaseEntry(h, now, true); if (r != null) return r; }
        return null;
    }

    /** 売買に出した馬の区分(引退・種付け/繁殖入りなど)が変わったときの扱い。true=出品を自動で取り下げる / false=そのまま売買を続ける。 */
    public static boolean cancelOnLifeChange() { return TradeSettings.i("trade.lifeCancel") == 1; }

    // ------------------------------------------------------------------ 頭数

    /** その持ち主がこの馬をもう1頭持てるか。持てなければ理由。 */
    public String canHold(String uuid, Horse h, long now) {
        if (CpuOwner.isCpu(uuid)) {
            if (cpus == null) return "買い手がいません";
            CpuOwner o = cpus.get(uuid.substring(CpuOwner.PREFIX.length()));
            if (o == null || !o.enabled) return "その馬主は参加していません";
            CpuOwner.Cat c = CpuOwner.catOf(h, now, yearMs());
            if (c == null) return "この馬は引き取れません";
            if (o.isFarm() ? cpus.total(o, now) >= o.cap() : cpus.count(o, c, now) >= o.cap()) return "所有上限です";
            return null;
        }
        int n = 0;
        for (Horse x : data.horsesOf(uuid)) if (!x.deceased) n++;
        if (n >= Ranch.maxHorses) return "牧場がいっぱいです(" + Ranch.maxHorses + "頭まで)";
        return null;
    }

    // ------------------------------------------------------------------ 移転

    /** 馬を新しい持ち主へ渡す。お金のやりとりは呼び出し側。 */
    public void transfer(Horse h, String toUuid, String toName, long now) {
        String from = h.ownerUuid;
        h.ownerUuid = toUuid; h.ownerName = toName == null ? "" : toName;
        h.saleRef = ""; h.location = Location.FARM; h.farmPos = ""; h.registeredRaceId = "";
        h.studAvailable = false;
        data.saveHorse(h);
        Valuation.invalidate(data);
        if (cpus != null && (CpuOwner.isCpu(from) || CpuOwner.isCpu(toUuid))) cpus.invalidate();
        try { onMoved.accept(h, from, toUuid); } catch (RuntimeException ignored) { }
    }

    /** 売れ残り・取り下げ・中止で、馬を持ち主のもとに戻す。 */
    public void giveBack(Horse h, long now) {
        h.saleRef = ""; h.location = Location.FARM;
        data.saveHorse(h);
        try { onMoved.accept(h, h.ownerUuid, h.ownerUuid); } catch (RuntimeException ignored) { }
    }

    /** 区分(幼駒・競走馬・牡馬・繁殖牝馬)。 */
    public static CpuOwner.Cat catOf(Horse h, long now) { return CpuOwner.catOf(h, now, yearMs()); }

    public static String catKey(CpuOwner.Cat c) { return c == null ? "" : c.name(); }

    public static CpuOwner.Cat catParse(String s) {
        if (s == null || s.isEmpty()) return null;
        try { return CpuOwner.Cat.valueOf(s); } catch (IllegalArgumentException e) { return null; }
    }

    /** 区分ごとの相場の倍率設定名。 */
    public static double marketMul(CpuOwner.Cat c) {
        switch (c) {
            case FOAL: return TradeSettings.get("val.marketFoal");
            case STALLION: return TradeSettings.get("val.marketStallion");
            case MARE: return TradeSettings.get("val.marketMare");
            default: return TradeSettings.get("val.marketRacer");
        }
    }

    public static long clampPrice(long p) { return Math.max(Money.MIN_PRICE, Math.min(Money.MAX_PRICE, p)); }
}
