package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.*;

/**
 * 牧場のお世話(訓練・放牧・エサ・獣医・施設強化・改名・スキル習得)。Minecraft に依存しないので、Webマイページから直接呼べる。
 * エサは「エサ倉庫」(プレイヤーごとの在庫)方式: Webで G を払って買い、馬に与えると在庫が減る。
 */
public final class Ranch {
    public static final class Res {
        public final boolean ok; public final String message;
        private Res(boolean ok, String m) { this.ok = ok; this.message = m == null ? "" : m; }
        public static Res ok(String m) { return new Res(true, m); }
        public static Res fail(String m) { return new Res(false, m); }
    }

    /** エサの価格(G/個)。ここに無いエサは売らない。 */
    public static final Map<String, Long> FEED_PRICE = new LinkedHashMap<>();
    static {
        FEED_PRICE.put("minecraft:carrot", 20L);
        FEED_PRICE.put("minecraft:apple", 30L);
        FEED_PRICE.put("minecraft:sugar", 50L);
        FEED_PRICE.put("minecraft:wheat", 40L);
        FEED_PRICE.put("minecraft:hay_block", 120L);
        FEED_PRICE.put("minecraft:beetroot", 40L);
        FEED_PRICE.put("minecraft:melon_slice", 40L);
        FEED_PRICE.put("minecraft:honey_bottle", 80L);
        FEED_PRICE.put("minecraft:golden_carrot", 300L);
        FEED_PRICE.put("minecraft:golden_apple", 900L);
        FeedPack.registerPrices(FEED_PRICE);   // 追加の42種
        FEED_PRICE.replaceAll((k, v) -> v * Money.K);   // お金の目盛り(旧バージョンの価格 × K)
    }
    public static final int MAX_STOCK_PER_FEED = 999;
    /** プレイヤーの配合の運(0〜1)。牧場の施設の平均レベルが高いほど上がる(最高で運が最大)。 */
    public static double breedLuck(Store st, String uuid) {
        Farm f = Farm.load(st, uuid);
        double sum = 0; for (int v : f.level) sum += v;
        double avg = sum / f.level.length;
        return Genetics.luck(avg, (avg - 1) * 25.0);
    }

    /** えさの値段(標準価格 × 管理画面の倍率)。売っていなければ null。 */
    /**
     * 強いエサ(訓練効果の倍率が設定値以上)は非売品。ふつうのショップ(マイページ・餌屋)には並ばず、裏のお店(闇市)だけで売る。
     * 倍率のしきい値は管理画面の設定「feed.premiumMul」。0 以下にすると非売品をなくす。
     */
    public static boolean isPremiumFeed(String id) {
        Training.Feed f = Training.FEEDS.get(id);
        if (f == null) return false;
        int ov = BlackConfig.premiumOverride(id);   // 管理画面の指定(1=非売品・0=ふつうに売る)があれば、それを優先
        if (ov == 1) return true;
        if (ov == 0) return false;
        double th = TradeSettings.get("feed.premiumMul");
        return th > 0 && f.buffKind >= 0 && f.buffMul >= th - 1e-9;
    }

    /** 世界イベント(餌・アイテム大特価)の値引き(%)。GameData が入れる。 */
    public static volatile java.util.function.DoubleSupplier discountHook;

    public static Long feedPrice(String id) {
        Long b = FEED_PRICE.get(id);
        if (b == null) return null;
        double off = 0;
        java.util.function.DoubleSupplier dh = discountHook;
        if (dh != null) off = Math.max(0, Math.min(90, dh.getAsDouble()));
        return Math.max(0L, Math.round(b * TradeSettings.get("ranch.feedPriceScale") * (1 - off / 100.0)));
    }
    public static long renameFee() { return TradeSettings.l("ranch.renameFee"); }
    /** 行動ログの発信元(web / mc)。Web用の Ranch は既定で web。 */
    public String src = "web";

    private String nameOf(Horse h) { return h.ownerName == null ? "" : h.ownerName; }
    public static int maxHorses = 30;

    private final GameData data;
    private final Economy eco;
    private final Rng rng = new Rng(System.nanoTime());
    public long yearMs = Training.CFG.yearMs;

    /** 牧場の土地(1人1つ・建設・引っ越し)。Webとゲームで同じものを使う。 */
    public final RanchSites sites;

    public Ranch(GameData data, Economy eco) { this.data = data; this.eco = eco; this.sites = new RanchSites(data, eco); }

    // ------------------------------------------------------------------ 補助

    private Horse owned(String uuid, String horseId) {
        if (horseId == null) return null;
        Horse h = data.horse(horseId);
        return h != null && uuid != null && uuid.equals(h.ownerUuid) ? h : null;
    }

    private static String busy(Horse h) {
        if (h.deceased) return "この馬は亡くなっています";
        if (!h.saleRef.isEmpty()) return "売りに出し中のため操作できません";
        if (h.location != Location.FARM) return "レース会場に移動中のため操作できません";
        return null;
    }

    private void refresh(Horse h, long now) { Training.tick(h, now, Math.max(h.lastTrainMs, h.lastFeedMs)); }

    // ------------------------------------------------------------------ 訓練・放牧

    public synchronized Res train(String uuid, String horseId, Training.Kind k, long now) { return train(uuid, horseId, k, now, null); }

    /** 調教師(ジョブ)が、預かっている馬を調教する。牧場の施設は馬主のもの、腕は調教師のランクと能力から。 */
    public synchronized Res trainBy(String pro, String horseId, Training.Kind k, long now) {
        Jobs.Contract c = data.jobs.trainerOf(pro, horseId);
        if (c == null) return Res.fail("その馬は、あなたが預かっている馬ではありません");
        Res r = train(c.owner, horseId, k, now, data.jobs.trainerFor(pro, now));
        if (r.ok) {
            data.jobs.trainerActed(pro, now);
            Horse h = data.horse(horseId);
            data.log.add(c.owner, "job", "🏋 調教師の " + Players.nameOf(data, pro) + " さんが " + (h == null ? "馬" : h.name) + " を調教しました(" + (k == Training.Kind.REST ? "放牧" : k.label) + ")", now);
        }
        return r;
    }

    /** 調教師(ジョブ)が、預かっている馬にエサをやる。エサは馬主の倉庫のものを使う。 */
    public synchronized Res feedBy(String pro, String horseId, String feedId, long now) {
        Jobs.Contract c = data.jobs.trainerOf(pro, horseId);
        if (c == null) return Res.fail("その馬は、あなたが預かっている馬ではありません");
        Res r = feed(c.owner, horseId, feedId, now);
        if (r.ok) {
            data.jobs.trainerActed(pro, now);
            Horse h = data.horse(horseId);
            data.log.add(c.owner, "job", "🍎 調教師の " + Players.nameOf(data, pro) + " さんが " + (h == null ? "馬" : h.name) + " にエサをやりました", now);
        }
        return r;
    }

    public synchronized Res train(String uuid, String horseId, Training.Kind k, long now, Training.Trainer tr) {
        Horse h = owned(uuid, horseId);
        if (h == null) return Res.fail("あなたの馬ではありません");
        String b = busy(h); if (b != null) return Res.fail(b);
        refresh(h, now);
        Farm farm = Farm.load(data.store, uuid);
        double lv = k == Training.Kind.REST ? farm.level(Farm.Facility.PADDOCK) : farm.effectiveLevel(k.stat);
        Training.Result r = Training.train(h, k, lv, tr, now, new Rng(rng.nextLong()));
        data.saveHorse(h);
        if (!r.ok) return Res.fail(r.message);
        data.kpi.log(k == Training.Kind.REST ? "rest" : "train", uuid, nameOf(h), h.id, 0, k.name() + (r.injured ? " 怪我" : ""), src, now);
        StringBuilder sb = new StringBuilder(k == Training.Kind.REST ? "放牧" : k.label).append("完了。");
        for (int i = 0; i < 5; i++) if (r.gains[i] > 0) sb.append(Stats.NAMES[i]).append("+").append(r.gains[i]).append(" ");
        if (r.skillPointsGained > 0) sb.append("SP+").append(r.skillPointsGained).append(" ");
        if (r.injured) sb.append("…怪我をしてしまった!");
        if (!r.message.isEmpty()) sb.append(r.message);
        return Res.ok(sb.toString().trim());
    }

    public synchronized Res vet(String uuid, String horseId, long now) {
        Horse h = owned(uuid, horseId);
        if (h == null) return Res.fail("あなたの馬ではありません");
        String b = busy(h); if (b != null) return Res.fail(b);
        refresh(h, now);
        String why = Training.canVet(h, now);
        if (why != null) return Res.fail(why);
        long fee = Training.vetFee(h, now);
        if (!eco.withdraw(uuid, fee)) return Res.fail("診察料(" + Money.fmt(fee) + ")が足りません");
        String msg = Training.vet(h, now, new Rng(rng.nextLong()));
        data.saveHorse(h);
        data.kpi.log("vet", uuid, nameOf(h), h.id, fee, "", src, now);
        return Res.ok(msg + "(診察料 " + Money.fmt(fee) + ")");
    }

    // ------------------------------------------------------------------ エサ

    public Map<String, Long> stockOf(String uuid) {
        Map<String, Object> m = data.store.getMap(Store.NS_STOCK, uuid);
        Map<String, Long> out = new LinkedHashMap<>();
        if (m == null) return out;
        for (Map.Entry<String, Object> e : m.entrySet()) if (e.getValue() instanceof Number n && n.longValue() > 0) out.put(e.getKey(), n.longValue());
        return out;
    }

    private void putStock(String uuid, Map<String, Long> st) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (Map.Entry<String, Long> e : st.entrySet()) if (e.getValue() > 0) m.put(e.getKey(), e.getValue());
        data.store.putMap(Store.NS_STOCK, uuid, m);
    }

    public synchronized Res buyFeed(String uuid, String feedId, int count) {
        Training.Feed f = Training.FEEDS.get(feedId);
        Long price = feedPrice(feedId);
        if (f == null || price == null) return Res.fail("そのエサは売っていません");
        if (isPremiumFeed(feedId)) return Res.fail(f.label + "は非売品です。どこかで手に入るかもしれません");
        if (count < 1 || count > 200) return Res.fail("数量は1〜200個で指定してください");
        Map<String, Long> st = stockOf(uuid);
        long have = st.getOrDefault(feedId, 0L);
        if (have + count > MAX_STOCK_PER_FEED) return Res.fail("倉庫に入りきりません(1種類あたり" + MAX_STOCK_PER_FEED + "個まで)");
        long cost = price * count;
        if (!eco.withdraw(uuid, cost)) return Res.fail("所持金が足りません(" + Money.fmt(cost) + ")");
        st.put(feedId, have + count);
        putStock(uuid, st);
        data.kpi.log("buy_feed", uuid, "", null, cost, feedId + " x" + count, src, System.currentTimeMillis());
        return Res.ok(f.label + "を" + count + "個買いました(" + Money.fmt(cost) + ")");
    }

    public synchronized Res feed(String uuid, String horseId, String feedId, long now) {
        Horse h = owned(uuid, horseId);
        if (h == null) return Res.fail("あなたの馬ではありません");
        String b = busy(h); if (b != null) return Res.fail(b);
        Training.Feed f = Training.FEEDS.get(feedId);
        refresh(h, now);
        String why = Training.canFeed(h, f, now);
        if (why != null) return Res.fail(why);
        Map<String, Long> st = stockOf(uuid);
        if (st.getOrDefault(feedId, 0L) < 1) return Res.fail(f.label + "の在庫がありません。ショップで買ってください");
        st.put(feedId, st.get(feedId) - 1);
        putStock(uuid, st);
        String msg = Training.feed(h, f, now);
        data.saveHorse(h);
        data.kpi.log("feed", uuid, nameOf(h), h.id, 0, feedId, src, now);
        return Res.ok(msg);
    }

    // ------------------------------------------------------------------ 施設・馬の管理

    public synchronized Res upgradeFacility(String uuid, String name, String facility) {
        Farm.Facility f;
        try { f = Farm.Facility.valueOf(facility); } catch (RuntimeException e) { return Res.fail("そんな施設はありません"); }
        Farm farm = Farm.load(data.store, uuid);
        if (name != null && !name.isEmpty()) farm.ownerName = name;
        long upCost = farm.upgradeCost(f);
        String err = farm.upgrade(f, eco);
        if (err != null) return Res.fail(err);
        farm.save(data.store);
        data.kpi.log("upgrade", uuid, name == null ? "" : name, null, Math.max(0, upCost), f.name() + " Lv" + farm.level(f), src, System.currentTimeMillis());
        int nl = TradeSettings.i("news.ranchLevel");
        if (nl > 0 && farm.level(f) >= nl) data.news.add("ranch", (farm.ownerName.isEmpty() ? "ある牧場" : farm.ownerName + "の牧場") + "の" + f.label + "がレベル" + farm.level(f) + "になりました", "", System.currentTimeMillis());
        return Res.ok(f.label + "をレベル" + farm.level(f) + "に強化しました");
    }

    // ---------------------------------------------------------------- 勝負服・メンコ
    /** 勝負服(馬主ごと)を保存する。入力は信用せず、色と柄を丸めた値だけ保存する。 */
    public synchronized Res setSilks(String uuid, Map<String, Object> in) {
        if (uuid == null || uuid.isEmpty()) return Res.fail("プレイヤーが分かりません");
        if (in == null) return Res.fail("勝負服の内容がありません");
        Livery.Silks s = Livery.Silks.fromMap(in);
        data.saveSilks(uuid, s);
        data.kpi.log("silks", uuid, uuid, null, 0, s.code(), src, System.currentTimeMillis());
        return Res.ok("勝負服を保存しました。次のレースから着ます");
    }

    /** 勝負服を初期状態(名前から決まる自動の柄)に戻す。 */
    public synchronized Res resetSilks(String uuid) {
        data.deleteSilks(uuid);
        return Res.ok("勝負服を初期の柄に戻しました");
    }

    /** 馬のメンコを保存する(馬ごと)。 */
    public synchronized Res setMenko(String uuid, String horseId, Map<String, Object> in) {
        Horse h = owned(uuid, horseId);
        if (h == null) return Res.fail("あなたの馬ではありません");
        if (h.deceased) return Res.fail("この馬は亡くなっています");
        if (in == null) return Res.fail("メンコの内容がありません");
        h.menko = Livery.Menko.fromMap(in);
        data.saveHorse(h);
        return Res.ok(h.menko.present() ? "メンコを変えました" : "メンコを外しました");
    }

    /** 編集画面に渡す、現在の勝負服(登録が無ければ自動の柄)と、持ち馬のメンコ。 */
    public Map<String, Object> liveryScreen(String uuid, String ownerName) { return Livery.screen(data, uuid, ownerName); }

    public synchronized Res rename(String uuid, String horseId, String name) {
        Horse h = owned(uuid, horseId);
        if (h == null) return Res.fail("あなたの馬ではありません");
        if (h.deceased) return Res.fail("この馬は亡くなっています");
        if (name == null) return Res.fail("名前が空です");
        name = name.trim();
        if (name.length() < 1 || name.length() > 12) return Res.fail("名前は1〜12文字にしてください");
        if (name.chars().anyMatch(c -> c < 32 || c == '§' || c == '\\' || c == '"' || c == '<' || c == '>' || c == '&')) return Res.fail("使えない文字が含まれています");
        boolean free = h.name == null || h.name.isEmpty() || h.name.equals("名無し") || h.name.equals("無名の仔馬") || h.runs == 0 && !h.renamed;
        if (!free && !eco.withdraw(uuid, renameFee())) return Res.fail("改名には" + Money.fmt(renameFee()) + "かかります");
        h.name = name; h.renamed = true;
        data.saveHorse(h);
        data.kpi.log("rename", uuid, nameOf(h), h.id, free ? 0 : renameFee(), name, src, System.currentTimeMillis());
        return Res.ok("「" + name + "」に決まりました" + (free ? "" : "(" + Money.fmt(renameFee()) + ")"));
    }

    public synchronized Res learnSkill(String uuid, String horseId, String skillId) {
        Horse h = owned(uuid, horseId);
        if (h == null) return Res.fail("あなたの馬ではありません");
        if (h.deceased) return Res.fail("この馬は亡くなっています");
        Skill s = data.skills.get(skillId);
        if (s == null) return Res.fail("そのスキルはありません");
        if (s.isUnique()) return Res.fail("固有スキルは習得できません");
        if (h.skills.contains(skillId)) return Res.fail("すでに習得しています");
        int cost = h.hints.contains(skillId) ? (int) Math.ceil(s.cost * 0.8) : s.cost;
        if (h.skillPoints < cost) return Res.fail("スキルポイントが足りません(必要 " + cost + " / 所持 " + h.skillPoints + ")");
        h.skillPoints -= cost; h.skills.add(skillId);
        data.saveHorse(h);
        data.kpi.log("learn_skill", uuid, nameOf(h), h.id, cost, s.name, src, System.currentTimeMillis());
        return Res.ok(s.name + "を習得しました!(SP -" + cost + ")");
    }

    /** 幼駒をすぐ競走馬(2歳)にする。 */
    public synchronized Res debut(String uuid, String horseId, long now) {
        Horse h = owned(uuid, horseId);
        if (h == null) return Res.fail("あなたの馬ではありません");
        String why = Lifecycle.debut(h, now, Training.CFG.yearMs);
        if (why != null) return Res.fail(why);
        data.saveHorse(h);
        data.kpi.log("debut", uuid, nameOf(h), h.id, 0, "強制デビュー", src, now);
        return Res.ok(h.name + "は競走馬(2歳)になりました。レースに登録できます。");
    }

    public synchronized Res retire(String uuid, String horseId) {
        Horse h = owned(uuid, horseId);
        if (h == null) return Res.fail("あなたの馬ではありません");
        if (h.deceased) return Res.fail("この馬は亡くなっています");
        if (h.retired) return Res.fail("すでに引退しています");
        if (!h.registeredRaceId.isEmpty()) return Res.fail("レースに登録中は引退できません");
        // 売りに出している馬も引退できる(売買サイト・セール受付中の出品は、設定に応じて自動で取り下げる)。募集中の一口・セール会場にいる馬は別
        boolean listed = h.saleRef.startsWith("market:") || (h.saleRef.startsWith("sale:") && h.location == Enums.Location.FARM);
        if (!h.saleRef.isEmpty() && !listed) return Res.fail(h.saleRef.startsWith("sale:") ? "セール会場にいる間は引退できません" : "一口の募集中は引退できません");
        Lifecycle.retire(h);
        data.saveHorse(h);
        data.kpi.log("retire", uuid, nameOf(h), h.id, 0, "", src, System.currentTimeMillis());
        return Res.ok(h.name + "は現役を引退しました。" + (listed ? (Trade.cancelOnLifeChange() ? "出していた売買の出品は、取り下げられます。" : "出品はそのまま続きます(区分は種牡馬・繁殖牝馬に変わります)。") : ""));
    }

    // ------------------------------------------------------------------ 種付け(繁殖)

    /** 種牡馬として公開/非公開にする。 */
    public synchronized Res registerStud(String uuid, String horseId, long fee, boolean available) {
        Horse h = owned(uuid, horseId);
        if (h == null) return Res.fail("あなたの馬ではありません");
        if (h.deceased) return Res.fail("この馬は亡くなっています");
        if (!h.saleRef.isEmpty()) return Res.fail("売りに出し中は変更できません");
        if (fee < 0 || fee > Money.MAX_PRICE) return Res.fail("種付け料は0〜" + Money.fmt(Money.MAX_PRICE) + "で指定してください");
        String why = Lifecycle.registerStud(h, fee, available);
        if (why != null) return Res.fail(why);
        data.saveHorse(h);
        data.kpi.log("stud_set", uuid, nameOf(h), h.id, fee, available ? "公開" : "非公開", src, System.currentTimeMillis());
        return Res.ok(available ? h.name + "を種牡馬として公開しました(種付け料 " + Money.fmt(fee) + ")" : h.name + "の種牡馬公開を止めました");
    }

    /**
     * 種付け。sireRef は馬ID、template=true のときは種牡馬ブックの ID。
     * 自分の馬は公開していなくても使える。他人の馬は公開中のものだけ。種付け料は牝馬の持ち主から種牡馬の持ち主へ支払う。
     */
    public synchronized Res breed(String uuid, String mareId, String sireRef, boolean template, long now) {
        Horse mare = owned(uuid, mareId);
        if (mare == null) return Res.fail("繁殖牝馬はあなたの馬である必要があります");
        if (mare.location != Location.FARM) return Res.fail("レース会場に移動中の馬は種付けできません");
        Horse stud; long fee; String studOwner = "";
        boolean restoreAvail = false;
        if (template) {
            StallionDef sd = data.stallions.get(sireRef);
            if (sd == null) return Res.fail("その種牡馬はいません");
            stud = sd.toHorse(); fee = sd.fee;
        } else {
            stud = data.horse(sireRef);
            if (stud == null) return Res.fail("その種牡馬はいません");
            boolean mine = uuid.equals(stud.ownerUuid);
            if (!mine && !stud.studAvailable) return Res.fail("その馬は種牡馬として公開されていません");
            if (!mine) { String deny = FarmRules.studDeny(uuid, stud, now); if (deny != null) return Res.fail(deny); }
            fee = mine ? 0 : data.syndicates.memberFee(uuid, stud, FarmRules.studFee(uuid, stud)); studOwner = stud.ownerUuid;
            if (mine && !stud.studAvailable) { stud.studAvailable = true; restoreAvail = true; } // 自分の馬は非公開でも使える
        }
        try {
            String why = Breeding.validate(mare, stud, now, template);
            if (why != null) return Res.fail(why);
            if (fee > 0 && !eco.withdraw(uuid, fee)) return Res.fail("種付け料(" + Money.fmt(fee) + ")が足りません");
            Breeding.Result r = Breeding.breed(mare, stud, template, fee, now, rng.nextLong(), breedLuck(data.store, uuid));
            if (!r.ok) { if (fee > 0) eco.deposit(uuid, fee); return Res.fail(r.message); }
            if (fee > 0 && !studOwner.isEmpty()) data.syndicates.payFee(eco, stud, studOwner, fee, now);
            data.saveHorse(mare);
            if (!template) { if (restoreAvail) stud.studAvailable = false; data.saveHorse(stud); if (!mine0(uuid, stud)) FarmRules.onStud(uuid, stud, fee, now); }
            lastBreedConceived = r.conceived; lastBreedFee = fee;
            data.kpi.log("breed", uuid, mare.ownerName, mare.id, fee, mare.name + " x " + stud.name + (r.conceived ? " 受胎" : " 不受胎"), src, now);
            return Res.ok(r.message + (fee > 0 ? "(種付け料 " + Money.fmt(fee) + ")" : ""));
        } finally {
            if (restoreAvail && !template) stud.studAvailable = false;
        }
    }
    private static boolean mine0(String uuid, Horse stud) { return uuid.equals(stud.ownerUuid); }

    /** 直前の breed() の結果(ログ用)。synchronized 内で書くので呼び出し直後に読む。 */
    public volatile boolean lastBreedConceived; public volatile long lastBreedFee;

    /** 出産予定を過ぎた牝馬の仔馬を生む。生まれた仔馬のリストを返す(MCでは使わず、MC側が出産演出つきで行う)。 */
    public synchronized List<Horse> deliverDue(long now) {
        List<Horse> out = new ArrayList<>();
        for (String mid : data.store.ids(Store.NS_HORSES)) {
            Map<String, Object> raw = data.raw(mid);
            if (raw == null || Json.l(raw, "pregnantUntil", 0) <= 0) continue;   // 妊娠していない馬は Horse を作らない
            Horse m = data.horse(mid);
            if (m == null) continue;
            if (m.pregnantUntilMs <= 0 || now < m.pregnantUntilMs || m.deceased || CpuOwner.isCpu(m.ownerUuid)) continue;   // コンピューター馬主の出産は CpuOwners が行う
            String foalId = "h-" + Long.toHexString(rng.nextLong() & 0xFFFFFFFFFFFFL);
            Horse foal = Breeding.deliverIfDue(m, now, data.skills, foalId);
            if (foal == null) continue;
            foal.name = "無名の仔馬";
            data.saveHorse(foal);
            data.saveHorse(m);
            data.records.announceBirth(m, foal, now);
            data.kpi.log("foal", m.ownerUuid, m.ownerName, foal.id, 0, m.name + "の仔 " + foal.sex.label, "sys", now);
            Notices.add(data.store, m.ownerUuid, "info", m.name + "が仔馬を産みました!(" + (foal.sex == Sex.COLT ? "牡" : "牝") + ") 名前をつけてあげましょう", now);
            out.add(foal);
        }
        return out;
    }
}
