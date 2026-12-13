package com.keiba.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** 馬の寿命・年齢による引退を定期的に確認する(全馬を走査)。死亡・引退はオーナーへお知らせする。 */
public final class Life {
    private Life() {}

    /** 全馬を確認し、変化があった馬を保存する。変化した頭数を返す。notifier(ownerUuid, message) は任意。 */
    public static int sweep(GameData data, long nowMs, long yearMs, BiConsumer<String, String> notifier) {
        int changed = 0;
        List<String> due = new ArrayList<>(), purge = new ArrayList<>();
        long purgeMs = Math.round(TradeSettings.get("life.purgeDeadHours") * 3_600_000.0);
        double keepScore = TradeSettings.get("life.purgeKeepScore");
        // まず、項目だけ読んで「変化がありうる馬」だけを選ぶ(何千頭もいても、毎回ぜんぶ Horse に作り直さない)
        data.eachRaw((id, m) -> {
            if (Json.b(m, "deceased", false)) {
                if (purgeMs > 0 && purgeable(m, nowMs, purgeMs, keepScore)) purge.add(id);
                return;
            }
            double age = Ops.elapsed(Json.l(m, "birthMs", 0), nowMs) / (double) yearMs;
            double span = Json.d(m, "lifespan", 0);                 // 寿命を個別に決めた馬(管理画面など)は、若くても確認する
            if (span <= 0 && age < MIN_CHECK_AGE) return;
            if (span <= 0) span = Lifecycle.defaultLifespan(id);
            if (age >= span || (!Json.b(m, "retired", false) && age >= Lifecycle.MAX_RACE_AGE + 1)) due.add(id);
        });
        for (String id : due) {
            Horse h = data.horse(id);
            if (h == null || h.deceased) continue;
            Lifecycle.LifeEvent ev = Lifecycle.checkLife(h, nowMs, yearMs);
            if (ev == Lifecycle.LifeEvent.NONE) continue;
            data.saveHorse(h);
            changed++;
            String msg;
            String kind;
            if (ev == Lifecycle.LifeEvent.DIED) {
                msg = h.name + "が天寿をまっとうしました(" + String.format("%.1f", h.lifespanYears()) + "歳)。" + (h.hallOfFameMs > 0 ? "殿堂入りの名馬として記録されます。" : "");
                kind = "death";
            } else {
                msg = h.name + "は" + (Lifecycle.MAX_RACE_AGE + 1) + "歳になり、競走馬を引退しました。繁殖・種牡馬としての第二の馬生が始まります。";
                kind = "info";
            }
            if (!h.ownerUuid.isEmpty() && !CpuOwner.isCpu(h.ownerUuid)) {
                Notices.add(data.store, h.ownerUuid, kind, msg, nowMs);
                if (notifier != null) { try { notifier.accept(h.ownerUuid, msg); } catch (RuntimeException ignored) { } }
            }
        }
        for (String id : purge) data.deleteHorse(id);
        if (!purge.isEmpty()) Valuation.invalidate(data);
        return changed;
    }

    /** 寿命が個別に決まっていない馬は、これより若ければ引退・寿命の確認が要らない(競走馬の最高年齢と、寿命の最短=24歳のうち小さいほう)。 */
    private static final double MIN_CHECK_AGE = Math.min(Lifecycle.MAX_RACE_AGE + 1, 24.0);

    /**
     * 亡くなって時間がたった、コンピューター馬主(または持ち主なし)の目立たない馬は、記録を消して軽くする。
     * プレイヤーの馬・殿堂入り・戦績の目立つ馬・野生の馬(血統表の祖先)は残す。
     */
    static boolean purgeable(Map<String, Object> m, long nowMs, long purgeMs, double keepScore) {
        String owner = Json.str(m, "ownerUuid", ""), breeder = Json.str(m, "breederUuid", "");
        if (!(owner.isEmpty() || CpuOwner.isCpu(owner))) return false;
        if (!(breeder.isEmpty() || CpuOwner.isCpu(breeder))) return false;          // プレイヤーが生産した馬の記録は残す
        if (Json.l(m, "hofMs", 0) > 0) return false;
        String id = Json.str(m, "id", "");
        if (id.startsWith("wild:") || id.startsWith("anc:") || id.startsWith("stallion:")) return false;
        long died = Json.l(m, "diedMs", 0);
        if (died <= 0 || nowMs - died < purgeMs) return false;
        double score = Json.d(m, "wins", 0) + 6.0 * Json.d(m, "g1Wins", 0) + Math.min(10.0, Json.d(m, "earnings", 0) / (15000.0 * Money.K)) + 0.5 * Json.list(m, "titles").size();
        return score < keepScore;
    }
}
