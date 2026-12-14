package com.keiba.core;

import com.keiba.core.Jobs.Job;

import java.util.*;

/**
 * ダウン状態(獣医のしくみ)。倒れた人は、死亡の代わりに「ダウン」になり、獣医を呼ぶか、諦める(ふつうの死亡)かを選ぶ。
 * 獣医が呼び出しを受けて近づき、蘇生すると、体力が少し戻って起き上がる。蘇生には医療費(患者→獣医)がかかる。
 * ここは状態と判定だけ(お金・経験値・時間切れ)。体力・動き・画面は mc 側が行う。サーバーを再起動すると、ダウンは消える。
 */
public final class JobDowns {
    public static final class Down {
        public String uuid = "", name = "", dim = "";
        public double x, y, z;
        public long startMs, calledMs;
        public String vet = "", vetName = "";
        /** 診察を始めて、止血してもらったか(1回だけ時間が延びる)。 */
        public boolean stabbed;
        public long extraSec;
        public Down copy() { Down d = new Down(); d.uuid = uuid; d.name = name; d.dim = dim; d.x = x; d.y = y; d.z = z; d.startMs = startMs; d.calledMs = calledMs; d.vet = vet; d.vetName = vetName; d.stabbed = stabbed; d.extraSec = extraSec; return d; }
    }

    private final GameData data;
    private Economy eco;
    private final Map<String, Down> downs = new LinkedHashMap<>();
    /** 獣医 → (患者 → 最後に経験値が入った時刻) */
    private final Map<String, Map<String, Long>> lastXp = new HashMap<>();

    public JobDowns(GameData data) { this.data = data; }
    private Economy eco() { Economy e = eco; if (e == null) { e = new Economy(data.store); eco = e; } return e; }

    public static boolean enabled() { return Jobs.enabled() && TradeSettings.i("job.vet.on") != 0; }

    public synchronized boolean isDown(String uuid) { return downs.containsKey(uuid); }
    public synchronized Down get(String uuid) { Down d = downs.get(uuid); return d == null ? null : d.copy(); }
    public synchronized List<Down> all() { List<Down> l = new ArrayList<>(); for (Down d : downs.values()) l.add(d.copy()); return l; }

    public synchronized Down start(String uuid, String name, String dim, double x, double y, double z, long now) {
        Down d = new Down(); d.uuid = uuid; d.name = name; d.dim = dim; d.x = x; d.y = y; d.z = z; d.startMs = now;
        downs.put(uuid, d);
        return d.copy();
    }

    public synchronized void update(String uuid, double x, double y, double z) { Down d = downs.get(uuid); if (d != null) { d.x = x; d.y = y; d.z = z; } }

    /** 残り秒数(0 になったら、ふつうの死亡)。 */
    public synchronized long remainingSec(String uuid, long now) {
        Down d = downs.get(uuid);
        if (d == null) return 0;
        return Math.max(0, TradeSettings.l("job.vet.bleedSec") + d.extraSec - (now - d.startMs) / 1000);
    }

    /** 残りのミリ秒(0 になったら、ふつうの死亡)。画面の秒数・インジケーター用。 */
    public synchronized long remainingMs(String uuid, long now) {
        Down d = downs.get(uuid);
        if (d == null) return 0;
        return Math.max(0, (TradeSettings.l("job.vet.bleedSec") + d.extraSec) * 1000L - (now - d.startMs));
    }

    /** 倒れてから出血が終わるまでの全体(ミリ秒)。インジケーターの全長。 */
    public synchronized long totalMs(String uuid) {
        Down d = downs.get(uuid);
        return d == null ? 0 : (TradeSettings.l("job.vet.bleedSec") + d.extraSec) * 1000L;
    }

    /** 時間切れになったダウンを取り出す(取り出したものは消える)。 */
    public synchronized List<Down> takeExpired(long now) {
        List<Down> out = new ArrayList<>();
        for (Iterator<Down> it = downs.values().iterator(); it.hasNext(); ) {
            Down d = it.next();
            if (now - d.startMs >= (TradeSettings.l("job.vet.bleedSec") + d.extraSec) * 1000L) { out.add(d.copy()); it.remove(); }
        }
        return out;
    }

    /** 諦める(ふつうの死亡へ)・ログアウト・環境で死んだ: ダウンを消す。 */
    public synchronized Down remove(String uuid) { Down d = downs.remove(uuid); return d == null ? null : d.copy(); }

    /** 獣医を呼ぶ。呼べるのは1回だけ(獣医が受けたあとは、そのまま)。onlineVets はいまオンラインの獣医。 */
    public synchronized Jobs.Res call(String uuid, Collection<String> onlineVets, long now) {
        Down d = downs.get(uuid);
        if (d == null) return fail("ダウンしていません");
        if (d.calledMs > 0 && now - d.calledMs < 20_000L) return fail("さっき呼んだばかりです。少し待ちましょう");
        int n = 0; for (String v : onlineVets) if (!v.equals(uuid) && data.jobs.is(v, Job.VET)) n++;
        if (n == 0) return fail("いま、オンラインの獣医がいません。待つか、諦めるか選んでください");
        d.calledMs = now;
        return ok("獣医 " + n + "人に知らせました。助けを待ちましょう");
    }

    /** 呼び出しの待ち一覧(獣医向け): 呼ばれていて、まだ誰も受けていないダウン。 */
    public synchronized List<Down> calls() {
        List<Down> l = new ArrayList<>();
        for (Down d : downs.values()) if (d.calledMs > 0 && d.vet.isEmpty()) l.add(d.copy());
        return l;
    }

    /** 獣医が呼び出しを受ける。 */
    public synchronized Jobs.Res accept(String vet, String patient, long now) {
        if (!data.jobs.is(vet, Job.VET)) return fail("獣医だけが受けられます");
        Down d = downs.get(patient);
        if (d == null) return fail("その人は、もう助けが要りません");
        if (d.calledMs == 0) return fail("その人は、まだ助けを呼んでいません");
        if (!d.vet.isEmpty() && !d.vet.equals(vet)) return fail("ほかの獣医が向かっています(" + d.vetName + ")");
        if (vet.equals(patient)) return fail("自分は助けられません");
        d.vet = vet; d.vetName = Players.nameOf(data, vet);
        return ok(d.name + " さんの呼び出しを受けました");
    }

    /** 獣医が向かうのをやめる(別の獣医が受けられるようになる)。 */
    public synchronized void release(String vet, String patient) { Down d = downs.get(patient); if (d != null && d.vet.equals(vet)) { d.vet = ""; d.vetName = ""; } }

    /** 診察を始める(止血): スキルがあれば、倒れた人の残り時間が延びる(1人の倒れた間に1回だけ)。戻りの id は延びた秒数。 */
    public synchronized Jobs.Res stabilize(String vet, String patient) {
        Jobs.Res c = canRevive(vet, patient);
        if (!c.ok) return c;
        Down d = downs.get(patient);
        if (d.stabbed) return new Jobs.Res(true, "", "0", 0);
        d.stabbed = true;
        long add = Math.round(data.jobs.sk(vet, "stab"));
        d.extraSec += add;
        return new Jobs.Res(true, add > 0 ? "止血しました(残り時間 +" + add + "秒)" : "", String.valueOf(add), add);
    }

    /** 蘇生できるか(場所・距離は mc 側で確かめる)。 */
    public synchronized Jobs.Res canRevive(String vet, String patient) {
        if (!data.jobs.is(vet, Job.VET)) return fail("獣医だけが蘇生できます");
        if (!downs.containsKey(patient)) return fail("その人は、もう助けが要りません");
        if (vet.equals(patient)) return fail("自分は助けられません");
        return ok("");
    }

    /** 蘇生する: 医療費(払える分だけ)を患者から獣医へ、経験値(同じ人を続けて助けても入らない)。戻りの id は戻す体力の割合(%)。 */
    public synchronized Jobs.Res revive(String vet, String patient, long now) {
        Jobs.Res c = canRevive(vet, patient);
        if (!c.ok) return c;
        Jobs.Profile vp = data.jobs.profile(vet);
        int rank = vp == null ? 1 : vp.rank;
        boolean charity = data.jobs.sk(vet, "charity") > 0;
        long fee = charity ? 0 : Math.min(Math.round(Jobs.vetFee(rank) * Math.max(0.2, 1.0 + data.jobs.sk(vet, "fee"))), eco().balance(patient));
        if (fee > 0 && eco().withdraw(patient, fee)) eco().deposit(vet, fee); else fee = 0;
        Down d = downs.remove(patient);
        Map<String, Long> m = lastXp.computeIfAbsent(vet, k -> new HashMap<>());
        Long last = m.get(patient);
        long xp = 0;
        if (last == null || now - last >= TradeSettings.l("job.vet.sameMin") * 60_000L) { xp = data.jobs.addXp(vet, Math.round(TradeSettings.l("job.xp.revive") * (charity ? 1.5 : 1.0)), now); m.put(patient, now); }
        if (m.size() > 200) m.clear();
        double hp = Math.min(1.0, Jobs.reviveHpFrac(rank, data.jobs.has(vet, "v_hp")) + data.jobs.sk(vet, "hp") + (data.fac == null ? 0 : JobFacility.vetHpAdd(data.fac.level(vet, Jobs.Job.VET))) + (data.fair == null ? 0 : data.fair.rescueHpAdd(now)));
        data.log.add(vet, "job", "🩺 " + (d == null ? "" : d.name + " さんを") + "助けました" + (fee > 0 ? "(医療費 " + Money.fmt(fee) + ")" : "") + (xp > 0 ? " 経験値+" + xp : ""), now);
        data.log.add(patient, "job", "🩺 獣医の " + Players.nameOf(data, vet) + " さんに助けてもらいました" + (fee > 0 ? "(医療費 " + Money.fmt(fee) + ")" : ""), now);
        return new Jobs.Res(true, "助けました", String.valueOf(Math.round(hp * 100)), fee);
    }

    private static Jobs.Res fail(String s) { return new Jobs.Res(false, s, "", 0); }
    private static Jobs.Res ok(String s) { return new Jobs.Res(true, s, "", 0); }
}
