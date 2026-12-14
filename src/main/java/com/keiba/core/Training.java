package com.keiba.core;

import com.keiba.core.Enums.*;

/** 訓練・エサ・休養のルール。実時間クールダウン制。 */
public final class Training {
    private Training() {}

    public static final class Config {
        /** 訓練(スピード/スタミナ/パワー/賢さ/柔軟)のクールタイム。1頭ごと。コンフィグで変更 */
        public long cooldownMs = 40 * 60_000L;
        /** 放牧(休養)のクールタイム */
        public long restCooldownMs = 3_600_000L;
        public double baseGain = 11.0;
        /** エサを与えるクールタイム(1頭ごと) */
        public long feedCooldownMs = 3_600_000L;
        public long fatigueRecoverMsPerPoint = 12_000;
        public long fullnessDecayMsPerPoint = 8_000;
        public long yearMs = 8L * 3600_000L;
        /** 全体の成長ペース調整 */
        public double scale = 1.0;
    }

    public static final Config CFG = new Config();

    // ------------------------------------------------------------ 才能と訓練の割合
    /** 才能が占める割合(0〜1)。残りが訓練・エサで伸ばせる枠。 */
    public static double talentShare() { return TradeSettings.get("growth.talentShare") / 100.0; }

    /** 才能が完成する年齢(成長型ごと)。 */
    public static double matureAge(Growth g) {
        return GrowthModel.matureAge(g);
    }

    /** 才能による自然な成長の進み具合(0〜1)。生まれたては初期値ぶん、成熟年齢で1。 */
    public static double talentProgress(double ageYears, Growth g) {
        double start = Genetics.CFG.initialStatRatio;
        double x = Math.max(0, Math.min(1, ageYears / Math.max(0.5, matureAge(g))));
        return start + (1 - start) * Math.pow(x, TradeSettings.get("growth.progressCurve"));
    }

    /** その能力の「才能ぶん」(訓練しなくても年齢で届く値)。 */
    public static double natural(Horse h, int stat, double ageYears) {
        return h.potential.get(stat) * GrowthModel.ceiling(h.growth) * talentShare() * talentProgress(ageYears, h.growth);
    }

    /** 訓練・エサで伸ばせる枠の最大(その能力)。 */
    public static double band(Horse h, int stat) { return h.potential.get(stat) * GrowthModel.ceiling(h.growth) * (1.0 - talentShare()); }

    /** 年齢を考えた訓練枠。充実期を過ぎると、潜在能力が減っていくぶん小さくなる。 */
    public static double band(Horse h, int stat, double ageYears) { return band(h, stat) * GrowthModel.potentialMul(h.growth, ageYears); }

    /** 年齢に応じた才能ぶんの成長を能力に反映する(訓練したぶんは残す)。 */
    public static void mature(Horse h, long nowMs) {
        double age = h.ageYears(nowMs, CFG.yearMs);
        boolean legacy = h.nat == null;
        if (legacy) h.nat = new Stats();
        for (int i = 0; i < 5; i++) {
            int n = (int) Math.round(natural(h, i, age));
            int old = legacy ? 0 : h.nat.get(i);
            if (legacy) { if (h.stats.get(i) < n) h.stats.set(i, n); }
            else if (n > old) h.stats.set(i, Math.min(Stats.MAX, h.stats.get(i) + (n - old)));
            h.nat.set(i, Math.max(n, legacy ? n : old));
        }
    }

    /** 設定ファイルの「馬の1歳の長さ」(管理Webで決めていないときに使う値)。起動時に設定する。0=未設定 */
    public static volatile long baseYearMs = 0;

    /** 管理画面で明示的に決めた値だけ、設定(CFG)に反映する。 */
    public static void applySettings() {
        if (TradeSettings.isSet("train.gainScale")) CFG.scale = TradeSettings.get("train.gainScale");
        if (TradeSettings.isSet("train.cooldownMin")) CFG.cooldownMs = TradeSettings.l("train.cooldownMin") * 60_000L;
        if (TradeSettings.isSet("train.feedCooldownMin")) CFG.feedCooldownMs = TradeSettings.l("train.feedCooldownMin") * 60_000L;
        if (TradeSettings.isSet("train.restCooldownMin")) CFG.restCooldownMs = TradeSettings.l("train.restCooldownMin") * 60_000L;
        if (TradeSettings.isSet("horse.yearHours")) CFG.yearMs = Math.max(1000L, Math.round(TradeSettings.get("horse.yearHours") * 3_600_000.0));
    }

    public enum Kind {
        SPEED("スピード訓練", 0), STAMINA("スタミナ訓練", 1), POWER("パワー訓練", 2), WIT("賢さ訓練", 3), FLEX("柔軟訓練", 4), REST("休養", -1);
        public final String label;
        public final int stat;
        Kind(String l, int s) { label = l; stat = s; }
    }

    public static final class Trainer {
        public String name = "調教師";
        /** 腕前 1〜5 */
        public int skill = 3;
        /** 得意能力(-1=なし) */
        public int specialty = -1;
        public long wage = 0;
        /** 施設・イベントによる調教の効きの倍率(1=なし) */
        public double mul = 1.0;
        /** スキル: 疲労のたまり方・怪我のしやすさの倍率、会心の追加確率、スキルポイント・晩成型・早熟型の倍率、放牧の回復の追加 */
        public double fatigueMul = 1.0, injuryMul = 1.0, critAdd = 0, spMul = 1.0, lateMul = 1.0, earlyMul = 1.0;
        public int restAdd = 0;
    }

    public static final class Result {
        public boolean ok;
        public String message = "";
        public int[] gains = new int[5];
        public int fatigueDelta, moodDelta, skillPointsGained;
        public boolean injured;
        public long injuredMs;
    }

    /** 成長段階による能力の上限係数。若駒は素質の一部までしか伸びない。 */
    public static double growthCap(double ageYears) {
        return Math.min(1.0, 0.55 + 0.15 * ageYears);
    }

    /**
     * 成長型ごとの訓練の上限係数。若駒は訓練枠の一部しか使えず、才能が完成する年齢に近づくほど100%に近づく
     * (早熟は早く、晩成はゆっくり)。
     */
    public static double growthCap(double ageYears, Growth g) {
        double c0 = TradeSettings.get("growth.capStart") / 100.0;
        double x = Math.max(0.0, ageYears / Math.max(0.5, matureAge(g) * 0.85));
        return Math.min(1.0, c0 + (1.0 - c0) * Math.pow(x, 0.9));
    }

    /** 時間経過による回復(疲労・満腹・健康)。訓練や閲覧のたびに呼ぶ。 */
    public static void tick(Horse h, long nowMs, long lastTickMs) {
        mature(h, nowMs);
        long dt = Math.max(0, nowMs - lastTickMs);
        int rec = (int) (dt / CFG.fatigueRecoverMsPerPoint);
        if (rec > 0) h.fatigue = Math.max(0, h.fatigue - rec);
        int dec = (int) (dt / CFG.fullnessDecayMsPerPoint);
        if (dec > 0) h.fullness = Math.max(0, h.fullness - dec);
        if (h.buffUntilMs > 0 && nowMs > h.buffUntilMs) { h.buffKind = -1; h.buffMul = 1.0; h.buffUntilMs = 0; }
        if (h.injuredUntilMs > 0 && nowMs >= h.injuredUntilMs) { h.injuredUntilMs = 0; h.health = Math.min(100, h.health + 10); }
    }

    /** 残り時間の表示(「59分」「1時間5分」「40秒」)。 */
    public static String waitText(long ms) {
        long sec = Math.max(1, (ms + 999) / 1000);
        if (sec < 90) return sec + "秒";
        long min = (sec + 59) / 60;
        if (min < 60) return min + "分";
        return (min / 60) + "時間" + (min % 60 == 0 ? "" : (min % 60) + "分");
    }

    /** 訓練の余地(0〜1)。才能ぶんを除いた「訓練枠」のうち、まだ埋まっていない割合。 */
    static double roomOf(Horse h, int stat, double age, double cap) {
        double trained = Math.max(0.0, h.stats.get(stat) - natural(h, stat, age));
        double b = Math.max(1.0, band(h, stat, age) * Math.min(1.0, cap));
        return Math.max(0.0, 1.0 - trained / b);
    }

    /** 訓練を実行できるか。できなければ理由を返す。 */
    public static String canTrain(Horse h, Kind k, long nowMs) {
        double age = h.ageYears(nowMs, CFG.yearMs);
        if (h.retired) return "引退した馬は訓練できません";
        if (h.isInjured(nowMs)) return "怪我の療養中です";
        if (h.pregnantUntilMs > 0) return "妊娠中は訓練できません";
        if (age < 0.25) return "まだ幼すぎて訓練できません";
        if (age < 1.0 && (k == Kind.POWER || k == Kind.STAMINA)) return "幼駒には負荷が高すぎます(スピード・賢さ・柔軟のみ可)";
        if (k == Kind.REST && !h.registeredRaceId.isEmpty()) return "レースに登録中の馬は放牧できません(先に出走登録を取り消してください)";
        if (k == Kind.REST) {
            long rcd = CFG.restCooldownMs - (nowMs - h.lastRestMs);
            if (rcd > 0) return "放牧のクールタイム中です(あと" + waitText(rcd) + ")";
        } else {
            long cd = CFG.cooldownMs - (nowMs - h.lastTrainMs);
            if (cd > 0) return "訓練のクールタイム中です(あと" + waitText(cd) + ")";
        }
        if (k != Kind.REST && h.fatigue >= 95) return "疲労が限界です。休養させてください";
        return null;
    }

    /** facilityLevel は、その訓練に効く施設の実効レベル(Farm.effectiveLevel)。休養なら放牧地のレベル。 */
    public static Result train(Horse h, Kind k, double facilityLevel, Trainer tr, long nowMs, Rng rng) {
        Result r = new Result();
        String why = canTrain(h, k, nowMs);
        if (why != null) { r.message = why; return r; }
        r.ok = true;
        if (k != Kind.REST) h.lastTrainMs = nowMs;
        if (k == Kind.REST) {
            int rec = (int) Math.round(30 + 3 * facilityLevel) + (tr == null ? 0 : tr.restAdd);
            r.fatigueDelta = -Math.min(h.fatigue, rec);
            h.fatigue += r.fatigueDelta;
            if (rng.chance(0.30 + 0.03 * facilityLevel) && h.mood < 2) { h.mood++; r.moodDelta = 1; }
            h.lastRestMs = nowMs; // 放牧は訓練とは別にクールタイムを持つ
            r.message = "休養で疲労が回復した";
            return r;
        }
        double age = h.ageYears(nowMs, CFG.yearMs);
        boolean foal = age < 1.0;
        double fl = Math.max(1, Math.min(Farm.MAX_LEVEL, facilityLevel));
        double facility = 1.0 + 0.12 * (fl - 1);
        double facCap = Farm.capFor(fl);
        double trainer = tr == null ? 1.0 : (0.88 + 0.07 * tr.skill) * tr.mul;
        if (tr != null && tr.specialty == k.stat) trainer += 0.2;
        double moodMul = 1.0 + 0.07 * h.mood;
        double stageMul = foal ? 1.5 : 1.0;
        double fatigueMul = 1.0 - h.fatigue / 160.0;
        double buff = (h.buffKind == k.stat || h.buffKind == 5) && nowMs < h.buffUntilMs ? h.buffMul : 1.0;
        double cap = growthCap(age, h.growth) * facCap;
        // 成功度(疲労が高いと失敗しやすい)
        double success = 1.0;
        if (h.fatigue > 70 && rng.chance((h.fatigue - 70) / 40.0)) { success = 0.35; r.message = "調子が悪く、あまり身にならなかった"; }
        else if (rng.chance(0.12 + (tr == null ? 0 : tr.critAdd))) { success = 1.6; r.message = "会心の訓練!"; }
        else r.message = "順調に訓練を消化した";

        // 主能力
        int s = k.stat;
        double room = roomOf(h, s, age, cap);
        double growthMul = tr == null ? 1.0 : (h.growth == Enums.Growth.LATE || h.growth == Enums.Growth.SEMI_LATE ? tr.lateMul : h.growth == Enums.Growth.EARLY || h.growth == Enums.Growth.SEMI_EARLY ? tr.earlyMul : 1.0);
        double gain = CFG.baseGain * CFG.scale * facility * trainer * growthMul * moodMul * stageMul * fatigueMul * buff * success * h.temper.trainMul
                * GrowthModel.trainMul(h.growth, age) * Math.pow(room, 0.6) * rng.range(0.8, 1.2);
        int g = (int) Math.round(gain);
        if (gain > 0 && g == 0 && rng.chance(gain)) g = 1;
        r.gains[s] = g;
        // 副次効果
        int sec = secondary(s);
        if (sec >= 0) {
            double room2 = roomOf(h, sec, age, cap);
            int g2 = (int) Math.round(gain * 0.3 * Math.pow(room2, 0.6));
            r.gains[sec] += g2;
        }
        for (int i = 0; i < 5; i++) if (r.gains[i] > 0) {
            int cur = h.stats.get(i);
            int lim = (int) Math.round(natural(h, i, age) + band(h, i, age) * Math.min(1.0, cap));
            h.stats.set(i, Math.min(Math.max(cur, lim), cur + r.gains[i]));
        }
        // 疲労・やる気
        int fat = (int) Math.round(rng.range(11, 17) * (foal ? 1.1 : 1.0) * (tr == null ? 1.0 : (1.15 - 0.05 * tr.skill) * tr.fatigueMul) * h.temper.fatigueMul);
        r.fatigueDelta = fat;
        h.fatigue = Math.min(100, h.fatigue + fat);
        if (rng.chance(0.18) && h.mood < 2 && success >= 1.0) { h.mood++; r.moodDelta = 1; }
        else if (rng.chance(0.10 * h.temper.fatigueMul) && h.mood > -2 && h.fatigue > 60) { h.mood--; r.moodDelta = -1; }
        // スキルポイント
        int sp = (int) Math.round(rng.range(3, 6) * (tr == null ? 1.0 : (0.9 + 0.1 * tr.skill) * tr.spMul) * success * TradeSettings.get("sp.trainScale"));
        r.skillPointsGained = sp;
        h.skillPoints += sp;
        // 怪我
        double injury = 0.012 * (1.0 + h.fatigue / 40.0) * (foal ? 1.6 : 1.0) * (1.0 + (100 - h.health) / 50.0) * (tr == null ? 1.0 : (1.3 - 0.06 * tr.skill) * tr.injuryMul) * (1.0 - 0.06 * (fl - 1)) * Math.max(0.3, 1.0 + h.frailty) * GrowthModel.injuryMul(h.growth, age);
        if (rng.chance(Math.min(0.5, injury))) {
            r.injured = true;
            long mins = 10 + rng.nextInt(20);
            r.injuredMs = mins * 60_000L;
            h.noteInjury(nowMs, nowMs + r.injuredMs);
            h.health = Math.max(1, h.health - 8);
            r.message = "訓練中に脚元を痛めてしまった…(療養" + mins + "分)";
        }
        return r;
    }

    // ------------------------------------------------------------ 獣医
    public static long vetCooldownMs() { return TradeSettings.l("ranch.vetCooldownMin") * 60_000L; }

    /** 診察料(G)。怪我の治療は高い。 */
    public static long vetFee(Horse h, long nowMs) { return TradeSettings.l("ranch.vetFee") + (h.isInjured(nowMs) ? TradeSettings.l("ranch.vetFeeInjured") : 0); }

    public static String canVet(Horse h, long nowMs) {
        if (h.health >= 100 && !h.isInjured(nowMs) && h.fatigue < 40) return "どこも悪くないようです";
        if (nowMs - h.lastVetMs < vetCooldownMs()) return "診察の間隔が短すぎます(あと" + ((vetCooldownMs() - (nowMs - h.lastVetMs)) / 1000 + 1) + "秒)";
        return null;
    }

    /** 診察する。怪我なら残りの療養を大幅に短縮、そうでなければ健康と疲労を回復。料金の徴収は呼び出し側。 */
    public static String vet(Horse h, long nowMs, Rng rng) {
        h.lastVetMs = nowMs;
        if (h.isInjured(nowMs)) {
            long remain = h.injuredUntilMs - nowMs;
            h.shortenInjury(nowMs + Math.round(remain * 0.35));
            h.health = Math.min(100, h.health + 8);
            return "獣医の治療で回復が早まった(あと約" + (Math.round(remain * 0.35) / 60_000L + 1) + "分)";
        }
        h.health = Math.min(100, h.health + 15 + rng.nextInt(6));
        h.fatigue = Math.max(0, h.fatigue - 25);
        return "診察とケアで調子が戻った(健康 " + h.health + ")";
    }

    private static int secondary(int s) {
        switch (s) { case 0: return 2; case 1: return 3; case 2: return 0; case 3: return 4; default: return 3; }
    }

    // ------------------------------------------------------------ エサ
    public static final class Feed {
        public final String id, label;
        public final int fatigue, health, mood, fullness;
        public final int buffKind;
        public final double buffMul;
        public final long buffMs;
        /** エサの見た目(アイコン名。web/icons.css・タブレットの PixelIcons と同じ)。名前とIDから決める。 */
        public String iconKind() {
            String s = (id + " " + label).toLowerCase();
            if (s.contains("carrot") || s.contains("ニンジン") || s.contains("人参")) return "f_carrot";
            if (s.contains("apple") || s.contains("リンゴ") || s.contains("りんご") || s.contains("berry") || s.contains("ベリー") || s.contains("melon") || s.contains("スイカ")) return "f_apple";
            if (s.contains("sugar") || s.contains("砂糖") || s.contains("honey") || s.contains("はちみつ") || s.contains("cookie") || s.contains("cake") || s.contains("pie") || s.contains("chocolate") || s.contains("candy") || s.contains("飴") || s.contains("クッキー")) return "f_candy";
            if (s.contains("potion") || s.contains("milk") || s.contains("soup") || s.contains("stew") || s.contains("bottle") || s.contains("water") || s.contains("ミルク") || s.contains("スープ") || s.contains("ポーション")) return "f_cup";
            if (s.contains("wheat") || s.contains("hay") || s.contains("bread") || s.contains("seed") || s.contains("grain") || s.contains("小麦") || s.contains("干し草") || s.contains("パン") || s.contains("麦")) return "f_hay";
            if (health >= 10) return "f_pill";
            return fullness >= 20 ? "f_hay" : "f_apple";
        }

        Feed(String id, String label, int fatigue, int health, int mood, int fullness, int buffKind, double buffMul, long buffMs) {
            this.id = id; this.label = label; this.fatigue = fatigue; this.health = health; this.mood = mood; this.fullness = fullness;
            this.buffKind = buffKind; this.buffMul = buffMul; this.buffMs = buffMs;
        }
    }

    /** minecraft のアイテムIDにひも付くエサ。管理JSONで追加するときは同じ形式。 */
    public static final java.util.Map<String, Feed> FEEDS = new java.util.LinkedHashMap<>();
    static {
        f(new Feed("minecraft:carrot", "ニンジン", 6, 1, 0, 12, -1, 1, 0));
        f(new Feed("minecraft:apple", "リンゴ", 4, 1, 1, 10, -1, 1, 0));
        f(new Feed("minecraft:sugar", "角砂糖", 0, 0, 1, 4, 0, 1.25, 10 * 60_000L));
        f(new Feed("minecraft:wheat", "小麦", 5, 2, 0, 15, 1, 1.20, 10 * 60_000L));
        f(new Feed("minecraft:hay_block", "干し草", 14, 3, 0, 40, -1, 1, 0));
        f(new Feed("minecraft:golden_carrot", "金のニンジン", 25, 4, 1, 18, 5, 1.20, 15 * 60_000L));
        f(new Feed("minecraft:golden_apple", "金のリンゴ", 40, 15, 2, 25, 5, 1.35, 20 * 60_000L));
        f(new Feed("minecraft:beetroot", "ビートルート", 5, 1, 0, 10, 2, 1.20, 10 * 60_000L));
        f(new Feed("minecraft:melon_slice", "スイカ", 7, 1, 0, 8, 3, 1.20, 10 * 60_000L));
        f(new Feed("minecraft:honey_bottle", "はちみつ", 8, 3, 1, 5, 4, 1.25, 10 * 60_000L));
        FeedPack.registerFeeds(FEEDS);   // 追加の42種(合計52種)
    }

    private static void f(Feed f) { FEEDS.put(f.id, f); }

    public static String canFeed(Horse h, Feed f, long nowMs) {
        if (f == null) return "それは馬のエサではありません";
        if (h.fullness >= 90) return "もうお腹いっぱいのようだ";
        long fcd = CFG.feedCooldownMs - (nowMs - h.lastFeedMs);
        if (fcd > 0) return "エサのクールタイム中です(あと" + waitText(fcd) + ")";
        return null;
    }

    public static String feed(Horse h, Feed f, long nowMs) {
        h.lastFeedMs = nowMs;
        h.fatigue = Math.max(0, h.fatigue - f.fatigue);
        h.health = Math.min(100, h.health + f.health);
        h.fullness = Math.min(100, h.fullness + f.fullness);
        if (f.mood > 0) h.mood = Math.min(2, h.mood + f.mood);
        if (f.buffKind >= 0) { h.buffKind = f.buffKind; h.buffMul = f.buffMul; h.buffUntilMs = nowMs + f.buffMs; }
        return f.label + "を食べた。" + (f.buffKind >= 0 ? (f.buffKind == 5 ? "全般" : Stats.NAMES[f.buffKind]) + "の訓練効果アップ!" : "");
    }
}
