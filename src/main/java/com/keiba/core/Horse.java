package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 馬1頭の永続データ(JSON保存)。ゲームロジックは別クラス(Genetics/Training/Lifecycle)が扱う。 */
public final class Horse {

    /** 因子(ファクター)。kind: 0=能力(青) 1=馬場適性 2=距離適性 3=脚質適性(1〜3は赤) 4=スキル(緑) 5=勝利実績(白。skillId にレースID) */
    public static final class Factor {
        public int kind, index, stars;
        public String skillId = "";
        public Factor() {}
        public Factor(int kind, int index, int stars) { this.kind = kind; this.index = index; this.stars = stars; }
        public Factor copy() { Factor f = new Factor(kind, index, stars); f.skillId = skillId; return f; }
        public boolean same(Factor o) { return kind == o.kind && index == o.index && skillId.equals(o.skillId); }
        public Map<String, Object> toMap() { return Json.map("kind", kind, "index", index, "stars", stars, "skill", skillId); }
        public static Factor fromMap(Map<String, Object> m) {
            Factor f = new Factor(Json.i(m, "kind", 0), Json.i(m, "index", 0), Json.i(m, "stars", 1));
            f.skillId = Json.str(m, "skill", "");
            return f;
        }
        public String label() {
            switch (kind) {
                case 0: return Stats.NAMES[index] + "因子";
                case 1: return (index == 0 ? "芝" : "ダート") + "適性因子";
                case 2: return DistanceType.values()[index].label + "適性因子";
                case 3: return Style.values()[index].label + "因子";
                case 5: return "勝利実績因子(" + skillId + ")";
                default: return "スキル因子(" + skillId + ")";
            }
        }
    }

    // ---- 基本 ----
    public String id;
    public String name = "名無し";
    public Sex sex = Sex.COLT;
    /** 誕生時刻(サーバー実時間 ms) */
    public long birthMs;
    public String ownerUuid = "", ownerName = "";
    /** 生産牧場(生まれたときの母の持ち主)。生産牧場ランキング・記事に使う。古い馬は空。 */
    public String breederUuid = "", breederName = "";
    /** メンコ(馬ごとの覆面)。なしなら NONE。 */
    public Livery.Menko menko = new Livery.Menko();
    public String sireId = "", damId = "";
    public String sireName = "", damName = "";
    /** 父系の系統名 */
    public String lineage = "";
    /** 血統表(Sosa番号 1..31。0番は未使用)。要素は "id|名前" 形式、空文字=不明 */
    public String[] ped = new String[32];
    public boolean wild;   // 野生/デフォルト由来(牧場主が不在の馬)
    public boolean caught; // 馬探屋が野生から捕まえた馬(野生専用のセリに出せる)
    public String look = "";   // 特殊な姿("dragon#2" など。DummyLook)。空=ふつうの馬
    public int wildQ;      // 捕まえたときの素質ランク(1〜5)。血統探しの依頼の条件に使う。0=不明

    // ---- 能力 ----
    public Stats stats = new Stats(30, 30, 30, 30, 30);
    /** 各能力の上限(素質) */
    public Stats potential = new Stats(500, 500, 500, 500, 500);
    /** 才能による自然な成長ぶん(最後に反映した値)。null なら未反映(古いデータ) */
    public Stats nat = null;
    public Aptitudes apt = new Aptitudes();
    /** 現在の既定脚質(レース登録時に変更可) */
    public Style style = Style.SENKO;
    /** 気性・成長型(遺伝する) */
    public Temper temper = Temper.NORMAL;
    public Growth growth = Growth.NORMAL;
    public List<String> skills = new ArrayList<>();
    public List<String> hints = new ArrayList<>();
    public int skillPoints = 0;
    public Coat coat = new Coat();
    public List<Factor> factors = new ArrayList<>();
    public double jockeySkillPref = 0.5;

    // ---- コンディション ----
    /** 疲労 0〜100 */
    public int fatigue = 0;
    /** やる気 -2〜2 */
    public int mood = 0;
    /** 健康 0〜100 */
    public int health = 100;
    /** 怪我で休養中の終了時刻(ms) */
    public long injuredUntilMs = 0;
    /** 怪我の記録(はじまりms,終わりms)。物語ページの「怪我からの復活」に使う。古いものから最大12件。 */
    public final List<long[]> injuryLog = new ArrayList<>();
    public void noteInjury(long fromMs, long untilMs) {
        injuredUntilMs = untilMs;
        injuryLog.add(new long[]{fromMs, untilMs});
        while (injuryLog.size() > 12) injuryLog.remove(0);
    }
    /** 療養の終わりを早めたとき(獣医など)、記録の終わりも合わせる */
    public void shortenInjury(long untilMs) {
        injuredUntilMs = untilMs;
        if (!injuryLog.isEmpty()) injuryLog.get(injuryLog.size() - 1)[1] = untilMs;
    }
    public long lastTrainMs = 0;
    public long lastFeedMs = 0;
    /** 最後に放牧(休養)した時刻 */
    public long lastRestMs = 0;
    /** 満腹度 0〜100(エサ連打防止) */
    public int fullness = 0;
    /** エサによる訓練バフ(-1=なし, 0..4=その能力の訓練効果アップ, 5=全般) */
    public int buffKind = -1;
    public double buffMul = 1.0;
    public long buffUntilMs = 0;

    // ---- 経歴 ----
    public boolean retired;
    public boolean senior;   // 古馬フラグ
    /** 寿命(年)。0なら id から決まる標準の寿命(24〜30年)。天寿を全うしたら deceased になる */
    public double lifespan = 0;
    public boolean deceased;
    public long diedMs;
    /** 虚弱度。+なら怪我しやすく(近親)、-なら丈夫(アウトブリード) */
    public double frailty;
    /** 配合の特徴(クロス・奇跡の血量・アウトブリード・ニックス)の説明 */
    public String bloodNote = "";
    public int runs, wins, seconds, thirds;
    /** G1の勝利数 */
    public int g1Wins;
    /** 殿堂入りした時刻(ms)。0=未 */
    public long hallOfFameMs;
    /** 最後にレースを走った時刻(連闘の判定) */
    public long lastRaceMs;
    /** 獣医にかかった時刻 */
    public long lastVetMs;
    public long earnings;
    public int winStreak;
    public List<String> titles = new ArrayList<>();
    public List<String> raceHistory = new ArrayList<>();
    public List<String> wonRaces = new ArrayList<>();
    public String nickname = "";
    /** 命名済み(2回目以降の改名は有料) */
    public boolean renamed;

    // ---- 特殊アイテムの効果(闇市のアイテム。時間か出走回数で切れる) ----
    public List<Fx> fx = new ArrayList<>();

    /**
     * 馬にかかっている効果。kind: "stat"=能力を%で増減(stat=-1で全能力) / "cond"=調子の増減 / "tired"=疲れの上乗せ / "breed"=種付けの受胎率・配合の運 / "ward"=妨害を防ぐ。
     * untilMs(0=時間制限なし)か races(0=回数制限なし)のどちらか早い方で切れる。
     */
    public static final class Fx {
        public String kind = "", label = "", src = "";
        public int stat = -1;
        /** 効果の大きさ(stat=%, cond=調子の段階, tired=疲れの点数, breed=受胎率の上乗せ(ポイント)) */
        public double v;
        /** breed の配合の運の上乗せ(0〜1) */
        public double v2;
        public long untilMs;
        public int races;
        /** breed / ward の残り回数 */
        public int uses;
        /** 妨害(他の人が掛けた効果)なら true */
        public boolean hostile;
        public long atMs;
        /** 出走回数で切れる効果なら true(races が0になったら終わり) */
        public boolean raceBound;
        public boolean wasRaceBound() { return raceBound; }
        public Map<String, Object> toMap() {
            return Json.map("kind", kind, "label", label, "src", src, "stat", stat, "v", v, "v2", v2, "until", untilMs, "races", races, "uses", uses, "hostile", hostile, "at", atMs, "rb", raceBound);
        }
        public static Fx fromMap(Map<String, Object> m) {
            Fx f = new Fx();
            f.kind = Json.str(m, "kind", ""); f.label = Json.str(m, "label", ""); f.src = Json.str(m, "src", "");
            f.stat = Json.i(m, "stat", -1); f.v = Json.d(m, "v", 0); f.v2 = Json.d(m, "v2", 0);
            f.untilMs = Json.l(m, "until", 0); f.races = Json.i(m, "races", 0); f.uses = Json.i(m, "uses", 0);
            f.hostile = Json.b(m, "hostile", false); f.atMs = Json.l(m, "at", 0); f.raceBound = Json.b(m, "rb", false);
            return f;
        }
    }

    // ---- 繁殖 ----
    public boolean studAvailable;
    public long studFee;
    public int studCount;
    public long lastBreedMs;
    public int offspringWins;
    public int offspringG1;
    public long pregnantUntilMs;
    /** 妊娠中の仔の父(馬ID/デフォルト種牡馬ID) */
    public String pregnantSireId = "";
    public String pregnantSireName = "";
    /** 妊娠中の仔を事前に決めた seed(出産時に再現可能) */
    public long pregnancySeed;
    /** 種付けしたときの「運」(0〜1)。施設・馬主の能力で決まり、出産時の素質に効く */
    public double pregnancyLuck;
    public String pregnantSireData = ""; // 種牡馬のスナップショット(JSON)

    // ---- 所在 ----
    public Location location = Location.FARM;
    public String farmPos = "";  // "dim,x,y,z"
    public String registeredRaceId = "";
    /** 売りに出している間の出品ID(セール/売買サイト)。空なら出品なし。出品中は出走・種付けできない */
    public String saleRef = "";
    /** 一口馬主として運用中の募集ID(空なら普通の馬)。運用中は売却できない */
    public String clubId = "";

    // ---- 年齢 ----
    /** ゲーム内年齢(年、小数)。yearMs=馬の1年に当たる実時間ms */
    public double ageYears(long nowMs, long yearMs) {
        long t = deceased && diedMs > 0 ? Math.min(nowMs, diedMs) : nowMs;
        return Math.max(0, Ops.elapsed(birthMs, t) / (double) yearMs);   // 営業時間を使っているときは、サーバーが止まっている間は年を取らない
    }

    /** この馬の寿命(年)。 */
    public double lifespanYears() { return lifespan > 0 ? lifespan : Lifecycle.defaultLifespan(id); }

    public LifeStage stage(long nowMs, long yearMs) {
        if (retired) return LifeStage.RETIRED;
        double a = ageYears(nowMs, yearMs);
        if (a < 1.0) return LifeStage.FOAL;
        if (a < 2.0) return LifeStage.YEARLING;
        return LifeStage.RACING;
    }

    /** 競馬の馬齢(満年齢+1ではなく、2歳戦から数える簡易版: floor(年齢)) */
    public int raceAge(long nowMs, long yearMs) {
        return (int) Math.floor(ageYears(nowMs, yearMs));
    }

    public boolean isInjured(long nowMs) { return injuredUntilMs > nowMs; }

    public boolean isPregnant(long nowMs) { return pregnantUntilMs > 0; }

    // ---- JSON ----
    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id); m.put("name", name); m.put("sex", sex.name()); m.put("birthMs", birthMs);
        m.put("ownerUuid", ownerUuid); m.put("ownerName", ownerName);
        if (!breederUuid.isEmpty()) { m.put("breederUuid", breederUuid); m.put("breederName", breederName); }
        if (menko.present()) m.put("menko", menko.toMap());
        m.put("sireId", sireId); m.put("damId", damId); m.put("sireName", sireName); m.put("damName", damName);
        m.put("lineage", lineage); m.put("wild", wild); m.put("renamed", renamed); if (caught) m.put("caught", true); if (look != null && !look.isEmpty()) m.put("look", look); if (wildQ > 0) m.put("wildQ", (long) wildQ);
        List<Object> pl = new ArrayList<>();
        for (String x : ped) pl.add(x == null ? "" : x);
        m.put("ped", pl);
        m.put("stats", stats.toMap()); m.put("potential", potential.toMap()); if (nat != null) m.put("nat", nat.toMap()); m.put("apt", apt.toMap());
        m.put("style", style.name()); m.put("temper", temper.name()); m.put("growth", growth.name());
        m.put("skills", new ArrayList<Object>(skills)); m.put("hints", new ArrayList<Object>(hints));
        m.put("skillPoints", skillPoints);
        m.put("coat", coat.toMap());
        List<Object> fl = new ArrayList<>();
        for (Factor f : factors) fl.add(f.toMap());
        m.put("factors", fl);
        m.put("jockeyPref", jockeySkillPref);
        m.put("fatigue", fatigue); m.put("mood", mood); m.put("health", health);
        List<Object> il = new ArrayList<>(); for (long[] x : injuryLog) il.add(Arrays.asList(x[0], x[1]));
        m.put("injuryLog", il);
        m.put("injuredUntil", injuredUntilMs); m.put("lastTrain", lastTrainMs); m.put("lastFeed", lastFeedMs); m.put("lastRest", lastRestMs); m.put("fullness", fullness); m.put("buffKind", buffKind); m.put("buffMul", buffMul); m.put("buffUntil", buffUntilMs);
        m.put("retired", retired); m.put("senior", senior); m.put("lifespan", lifespan); m.put("deceased", deceased); m.put("diedMs", diedMs);
        m.put("frailty", frailty); m.put("bloodNote", bloodNote); m.put("g1Wins", g1Wins); m.put("hofMs", hallOfFameMs); m.put("lastRace", lastRaceMs); m.put("lastVet", lastVetMs);
        m.put("runs", runs); m.put("wins", wins); m.put("seconds", seconds); m.put("thirds", thirds); m.put("earnings", earnings); m.put("winStreak", winStreak);
        m.put("titles", new ArrayList<Object>(titles)); m.put("raceHistory", new ArrayList<Object>(raceHistory));
        m.put("wonRaces", new ArrayList<Object>(wonRaces)); m.put("nickname", nickname);
        m.put("studAvailable", studAvailable); m.put("studFee", studFee); m.put("studCount", studCount); m.put("lastBreed", lastBreedMs);
        m.put("offspringWins", offspringWins); m.put("offspringG1", offspringG1);
        m.put("pregnantUntil", pregnantUntilMs); m.put("pregnantSireId", pregnantSireId); m.put("pregnantSireName", pregnantSireName);
        m.put("pregnancySeed", pregnancySeed); m.put("pregnancyLuck", pregnancyLuck); m.put("pregnantSireData", pregnantSireData);
        m.put("location", location.name()); m.put("farmPos", farmPos); m.put("registeredRace", registeredRaceId); m.put("saleRef", saleRef); m.put("clubId", clubId);
        if (!fx.isEmpty()) { List<Object> fxl = new ArrayList<>(); for (Fx f : fx) fxl.add(f.toMap()); m.put("fx", fxl); }
        return m;
    }

    public static Horse fromMap(Map<String, Object> m) {
        Horse h = new Horse();
        h.id = Json.str(m, "id", null);
        h.name = Json.str(m, "name", "名無し");
        h.sex = Json.en(m, "sex", Sex.class, Sex.COLT);
        h.birthMs = Json.l(m, "birthMs", 0);
        h.ownerUuid = Json.str(m, "ownerUuid", ""); h.ownerName = Json.str(m, "ownerName", "");
        h.breederUuid = Json.str(m, "breederUuid", ""); h.breederName = Json.str(m, "breederName", "");
        if (m.get("menko") instanceof java.util.Map) h.menko = Livery.Menko.fromMap(Json.obj(m, "menko"));
        h.sireId = Json.str(m, "sireId", ""); h.damId = Json.str(m, "damId", "");
        h.sireName = Json.str(m, "sireName", ""); h.damName = Json.str(m, "damName", "");
        h.lineage = Json.str(m, "lineage", ""); h.wild = Json.b(m, "wild", false); h.renamed = Json.b(m, "renamed", false); h.caught = Json.b(m, "caught", false); h.look = Json.str(m, "look", ""); h.wildQ = Json.i(m, "wildQ", 0);
        List<Object> pl = Json.list(m, "ped");
        for (int i = 0; i < Math.min(32, pl.size()); i++) h.ped[i] = pl.get(i) == null ? "" : pl.get(i).toString();
        h.stats = Stats.fromMap(Json.obj(m, "stats")); h.potential = Stats.fromMap(Json.obj(m, "potential")); h.nat = m.get("nat") == null ? null : Stats.fromMap(Json.obj(m, "nat"));
        h.apt = Aptitudes.fromMap(Json.obj(m, "apt"));
        h.style = Json.en(m, "style", Style.class, Style.SENKO);
        h.temper = Json.en(m, "temper", Temper.class, Temper.NORMAL); h.growth = Json.en(m, "growth", Growth.class, Growth.NORMAL);
        for (Object o : Json.list(m, "skills")) h.skills.add(o.toString());
        for (Object o : Json.list(m, "hints")) h.hints.add(o.toString());
        h.skillPoints = Json.i(m, "skillPoints", 0);
        h.coat = Coat.fromMap(Json.obj(m, "coat"));
        for (Object o : Json.list(m, "factors")) {
            @SuppressWarnings("unchecked") Map<String, Object> fm = (Map<String, Object>) o;
            h.factors.add(Factor.fromMap(fm));
        }
        h.jockeySkillPref = Json.d(m, "jockeyPref", 0.5);
        h.fatigue = Json.i(m, "fatigue", 0); h.mood = Json.i(m, "mood", 0); h.health = Json.i(m, "health", 100);
        for (Object o : Json.list(m, "injuryLog")) if (o instanceof List && ((List<?>) o).size() == 2) { List<?> p = (List<?>) o; h.injuryLog.add(new long[]{((Number) p.get(0)).longValue(), ((Number) p.get(1)).longValue()}); }
        h.injuredUntilMs = Json.l(m, "injuredUntil", 0); h.lastTrainMs = Json.l(m, "lastTrain", 0);
        h.lastFeedMs = Json.l(m, "lastFeed", 0); h.lastRestMs = Json.l(m, "lastRest", 0); h.fullness = Json.i(m, "fullness", 0);
        h.buffKind = Json.i(m, "buffKind", -1); h.buffMul = Json.d(m, "buffMul", 1.0); h.buffUntilMs = Json.l(m, "buffUntil", 0);
        h.retired = Json.b(m, "retired", false); h.senior = Json.b(m, "senior", false);
        h.lifespan = Json.d(m, "lifespan", 0); h.deceased = Json.b(m, "deceased", false); h.diedMs = Json.l(m, "diedMs", 0);
        h.frailty = Json.d(m, "frailty", 0); h.bloodNote = Json.str(m, "bloodNote", ""); h.g1Wins = Json.i(m, "g1Wins", 0); h.hallOfFameMs = Json.l(m, "hofMs", 0); h.lastRaceMs = Json.l(m, "lastRace", 0); h.lastVetMs = Json.l(m, "lastVet", 0);
        h.runs = Json.i(m, "runs", 0); h.wins = Json.i(m, "wins", 0); h.seconds = Json.i(m, "seconds", 0);
        h.thirds = Json.i(m, "thirds", 0); h.earnings = Json.l(m, "earnings", 0); h.winStreak = Json.i(m, "winStreak", 0);
        for (Object o : Json.list(m, "titles")) h.titles.add(o.toString());
        for (Object o : Json.list(m, "raceHistory")) h.raceHistory.add(o.toString());
        for (Object o : Json.list(m, "wonRaces")) h.wonRaces.add(o.toString());
        h.nickname = Json.str(m, "nickname", "");
        h.studAvailable = Json.b(m, "studAvailable", false); h.studFee = Json.l(m, "studFee", 0);
        h.studCount = Json.i(m, "studCount", 0); h.lastBreedMs = Json.l(m, "lastBreed", 0);
        h.offspringWins = Json.i(m, "offspringWins", 0); h.offspringG1 = Json.i(m, "offspringG1", 0);
        h.pregnantUntilMs = Json.l(m, "pregnantUntil", 0);
        h.pregnantSireId = Json.str(m, "pregnantSireId", ""); h.pregnantSireName = Json.str(m, "pregnantSireName", "");
        h.pregnancySeed = Json.l(m, "pregnancySeed", 0); h.pregnancyLuck = Json.d(m, "pregnancyLuck", 0); h.pregnantSireData = Json.str(m, "pregnantSireData", "");
        h.location = Json.en(m, "location", Location.class, Location.FARM);
        h.farmPos = Json.str(m, "farmPos", ""); h.registeredRaceId = Json.str(m, "registeredRace", ""); h.saleRef = Json.str(m, "saleRef", ""); h.clubId = Json.str(m, "clubId", "");
        for (Object o : Json.list(m, "fx")) if (o instanceof Map) { @SuppressWarnings("unchecked") Map<String, Object> fm = (Map<String, Object>) o; h.fx.add(Fx.fromMap(fm)); }
        return h;
    }

    public String toJson() { return Json.write(toMap()); }
    public static Horse fromJson(String s) { return fromMap(Json.parseObject(s)); }
}
