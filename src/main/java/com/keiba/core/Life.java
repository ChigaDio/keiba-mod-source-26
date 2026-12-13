package com.keiba.core;

import java.util.function.BiConsumer;

/** 馬の寿命・年齢による引退を定期的に確認する(全馬を走査)。死亡・引退はオーナーへお知らせする。 */
public final class Life {
    private Life() {}

    /** 全馬を確認し、変化があった馬を保存する。変化した頭数を返す。notifier(ownerUuid, message) は任意。 */
    public static int sweep(GameData data, long nowMs, long yearMs, BiConsumer<String, String> notifier) {
        int changed = 0;
        for (Horse h : data.allHorses()) {
            if (h.deceased) continue;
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
        return changed;
    }
}
