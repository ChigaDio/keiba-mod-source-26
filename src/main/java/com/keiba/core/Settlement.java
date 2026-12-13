package com.keiba.core;

import java.util.*;

/** レース終了後の精算: 馬券の払戻、賞金、馬の成績・称号の更新をまとめて計算する(呼び出し側が通貨を動かす)。 */
public final class Settlement {
    private Settlement() {}

    public static final class Payment {
        public final String playerId;
        public final long amount;
        public final String reason;
        /** 賞金・称号報酬のときの馬ID(一口馬主の分配に使う)。馬券の払戻などは空 */
        public final String horseId;
        public Payment(String playerId, long amount, String reason) { this(playerId, amount, reason, ""); }
        public Payment(String playerId, long amount, String reason, String horseId) { this.playerId = playerId; this.amount = amount; this.reason = reason; this.horseId = horseId == null ? "" : horseId; }
    }

    public static final class Report {
        public final List<Payment> payments = new ArrayList<>();
        public final List<String> messages = new ArrayList<>();
        public final List<Titles.Award> awards = new ArrayList<>();
        public final Map<String, List<Titles.Award>> awardsByHorse = new LinkedHashMap<>();
        public final Set<String> changedHorses = new LinkedHashSet<>();
        public Map<String, Map<String, Long>> payouts;
    }

    public static Report settle(RaceFactory.Prepared p, List<Betting.Ticket> tickets, Map<String, Horse> horses,
                                Iterable<Titles.TitleDef> titles, Iterable<Titles.CrownDef> crowns,
                                java.util.function.Function<String, RaceDef> raceLookup, Rng rng) {
        Report rep = new Report();
        RaceInstance inst = p.inst;
        RaceDef def = p.def;
        int n = p.field.size();
        // 馬券
        rep.payouts = Betting.finalPayouts(p.pool, inst.finishNumbers);
        inst.payouts = rep.payouts;
        for (Betting.Ticket t : tickets) {
            if (t.settled) continue;
            long pay = Betting.payoutFor(t, rep.payouts, inst.finishNumbers, p.pool.betSize);
            t.settled = true; t.payout = pay;
            if (pay > 0) rep.payments.add(new Payment(t.playerId, pay, "的中払戻 " + def.name + " " + t.label()));
        }
        // 賞金の倍率(世界イベント: 侵略・賞金大感謝祭)。倍率をかけた賞金のコピーで計算する
        RaceDef pd = def;
        if (inst.prizeMult > 1.0 + 1e-9) {
            try { pd = RaceDef.fromMap(def.toMap()); pd.prize = Math.round(def.prize * inst.prizeMult); }
            catch (RuntimeException ex) { pd = def; }
            rep.messages.add((inst.eventLabel.isEmpty() ? "" : inst.eventLabel + ": ") + "賞金が ×" + (inst.prizeMult == Math.rint(inst.prizeMult) ? String.valueOf((long) inst.prizeMult) : String.format(java.util.Locale.ROOT, "%.1f", inst.prizeMult)) + " になっています");
        }
        if (inst.invaders > 0) {
            for (int k = 0; k < n; k++) {
                Entrant ie = p.field.get(p.result.order[k]);
                if (ie.invader) { rep.messages.add("👹 地下の侵略馬「" + ie.name + "」(" + ie.nick + ")が" + (k + 1) + "着に入りました"); }
            }
        }
        // 各馬の結果
        for (int k = 0; k < n; k++) {
            int rank = k + 1;
            Entrant e = p.field.get(p.result.order[k]);
            Horse h = horses.get(e.id);
            if (h == null) continue;
            Lifecycle.RaceOutcome o = Lifecycle.applyResult(h, pd, rank, n, rng);
            if (o.prize > 0 && !h.ownerUuid.isEmpty()) rep.payments.add(new Payment(h.ownerUuid, o.prize, def.name + " " + rank + "着賞金", h.id));
            else if (o.prize <= 0 && !h.ownerUuid.isEmpty() && def.prize > 0) {   // 参加賞(賞金圏外でも完走すれば少しもらえる)
                long part = Math.round(pd.prize * TradeSettings.get("race.participationPct") / 100.0);
                if (part > 0) rep.payments.add(new Payment(h.ownerUuid, part, def.name + " 参加賞", h.id));
            }
            if (!o.message.isEmpty()) rep.messages.add(h.name + ": " + o.message);
            // 産駒実績を親へ
            Horse sire = horses.get(h.sireId), dam = horses.get(h.damId);
            boolean g1 = def.officialGrade() == Enums.Grade.G1;
            if (sire != null) { Lifecycle.creditOffspring(sire, rank, g1); rep.changedHorses.add(sire.id); }
            if (dam != null) { Lifecycle.creditOffspring(dam, rank, g1); rep.changedHorses.add(dam.id); }
            List<Titles.Award> aw = new ArrayList<>();
            Lifecycle.evaluateTitles(h, def, rank, titles, crowns, raceLookup, aw);
            for (Titles.Award a : aw) {
                if (a.rewardG > 0 && !h.ownerUuid.isEmpty()) rep.payments.add(new Payment(h.ownerUuid, a.rewardG, a.text, h.id));
            }
            if (!aw.isEmpty()) { rep.awards.addAll(aw); rep.awardsByHorse.put(h.id, aw); }
            h.registeredRaceId = "";
            rep.changedHorses.add(h.id);
        }
        inst.settled = true;
        return rep;
    }
}
