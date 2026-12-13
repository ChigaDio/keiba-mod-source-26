package com.keiba.core;

import com.keiba.core.Enums.Sex;

import java.util.*;

/**
 * 闇市の特殊アイテム。種類ごとの「効果の中身」と「説明文」を、同じ数値から作る(説明文と実際の効果がずれない)。
 * 標準のアイテムは {@link #defaults()} の一覧。管理画面からは、標準アイテムの数値の上書き・販売停止・新しいアイテムの追加ができる(BlackConfig)。
 * 値段・効き目・持続の全体の倍率は設定(black.*)。説明文は、そのときの数値で自動的に書き換わる。
 * 能力・調子・疲れに関わるアイテムは、出走受付中にだけ使える(説明にも書く)。
 */
public final class SpecialItems {
    private SpecialItems() {}

    public enum Kind {
        PASSPORT("裏パスポート"), FEED("強いエサ"), COAT("毛色"), SEX("性別"), AGE("年齢"), BREED("種付け"), BOOST("能力アップ"), TUNE("調子・疲れ"), SABOTAGE("妨害"), WARD("護符");
        public final String label;
        Kind(String l) { label = l; }
    }

    public static final String PASSPORT_ID = "passport";
    public static final int MAX_RANK = 5;

    /** 1つのアイテム。パラメータは種類ごとに使うものが違う。 */
    public static final class Item {
        public String id, name, text = "";
        /** 説明を、読みやすく短く区切ったもの(text はこれを改行でつないだもの) */
        public List<String> lines = new ArrayList<>();
        public Kind kind;
        public int rank = 1;
        /** 値段(G)。設定の倍率を反映済み */
        public long price;
        /** 販売停止(お店には並ばない。持っている人は使える) */
        public boolean hidden;
        /** 標準のアイテムか(管理画面で作ったものは false) */
        public boolean builtin = true;
        /** 他の人の馬に使う(妨害) */
        public boolean hostile;
        /** レースに関わる効果(出走受付中にだけ使える) */
        public boolean raceRelated;
        // ---- パラメータ ----
        public String coat = "", feedId = "";
        public Sex sex;
        public int ageDelta;
        public int stat = -1;
        public double pct;
        public long minutes;
        public int races;
        public int mood, fatigue, health, cond, uses;
        public double conc, luck;
        /** 見た目(アイコン)の色と飾り。アイテムごとに自動で作る */
        public int color = 0x9E9E9E;
        public String glyph = "?";

        public Map<String, Object> toMap() {
            return Json.map("id", id, "name", name, "kind", kind.name(), "kindLabel", kind.label, "rank", rank, "price", price, "hostile", hostile, "hidden", hidden, "builtin", builtin,
                    "raceRelated", raceRelated, "text", text, "lines", new ArrayList<Object>(lines), "color", color, "glyph", glyph);
        }
    }

    /** アイテムの「元の設計」。数値は倍率をかける前の基準値。管理画面はこれを編集する。 */
    public static final class Spec {
        public String id, name, sabType = "";
        public Kind kind;
        public int rank = 1;
        /** 基準価格(G)。black.priceScale をかける前 */
        public long price;
        public boolean hidden;
        public String coat = "";
        public Sex sex = Sex.COLT;
        public int ageDelta, stat = -1, races, mood, fatigue, health, cond, uses;
        public double pct, conc, luck;
        public long minutes;
        public int color = -1;
        public String glyph = "";

        public Map<String, Object> toMap() {
            return Json.map("id", id, "name", name, "kind", kind.name(), "rank", rank, "price", price, "hidden", hidden, "coat", coat, "sex", sex.name(), "ageDelta", ageDelta,
                    "stat", stat, "pct", pct, "minutes", minutes, "races", races, "mood", mood, "fatigue", fatigue, "health", health, "cond", cond, "conc", conc, "luck", luck,
                    "uses", uses, "sabType", sabType, "color", color, "glyph", glyph);
        }
    }

    // ------------------------------------------------------------------ 設定

    private static double on(String k) { return TradeSettings.get(k); }
    public static boolean enabled() { return on("black.enabled") >= 0.5; }
    /** マイページ・タブレットの「使う」ボタンを有効にするか(いまは既定で無効) */
    public static boolean useViaUi() { return on("black.useViaUi") >= 0.5; }
    public static final String SAB_DIRECT = "妨害(デバフ)アイテムは、実物を手に持って、相手の馬を直接右クリックして使います(マイページ・タブレットからは使えません)";
    public static final String UI_OFF = "いまは、マイページやタブレットからは使えません。馬を右クリックして出る画面か、実物を手に持って馬を右クリックして使ってください";
    public static boolean sabotageEnabled() { return on("black.sabotageEnabled") >= 0.5; }
    private static double boost() { return on("black.boostScale"); }
    private static double dur() { return on("black.durScale"); }
    private static int scaledRaces(int base) { return Math.max(1, (int) Math.round(base * dur())); }
    private static long scaledMin(long base) { return Math.max(1, Math.round(base * dur())); }
    private static double scaledPct(double base) { return Math.round(base * boost() * 10) / 10.0; }

    /** 基準価格 → 売り値(全体の倍率をかける)。 */
    public static long sellPrice(long base) { return Math.max(0, Math.round(base * on("black.priceScale"))); }

    // ------------------------------------------------------------------ 標準のアイテム(元の設計)

    private static long k(double legacy) { return Math.round(legacy * Money.K); }

    private static Spec sp(String id, String name, Kind kind, int rank, double legacyPrice) {
        Spec s = new Spec(); s.id = id; s.name = name; s.kind = kind; s.rank = rank; s.price = k(legacyPrice); return s;
    }
    private static Spec coat(String kind, String name, int rank, double p, int color) { Spec s = sp("coat_" + kind, name, Kind.COAT, rank, p); s.coat = kind; s.color = color; return s; }
    private static Spec sex(Sex x, String name, int rank, double p, int color) { Spec s = sp("sex_" + x.name().toLowerCase(Locale.ROOT), name, Kind.SEX, rank, p); s.sex = x; s.color = color; return s; }
    private static Spec age(int d, String name, int rank, double p) { Spec s = sp("age_" + (d > 0 ? "up" : "down") + Math.abs(d), name, Kind.AGE, rank, p); s.ageDelta = d; return s; }
    private static Spec breed(String id, String name, int rank, double p, double conc, double luck, int uses) { Spec s = sp(id, name, Kind.BREED, rank, p); s.conc = conc; s.luck = luck; s.uses = uses; return s; }
    private static Spec boostT(String id, String name, int rank, double p, int stat, double pct, int minutes) { Spec s = sp(id, name, Kind.BOOST, rank, p); s.stat = stat; s.pct = pct; s.minutes = minutes; return s; }
    private static Spec boostR(String id, String name, int rank, double p, int stat, double pct, int races) { Spec s = sp(id, name, Kind.BOOST, rank, p); s.stat = stat; s.pct = pct; s.races = races; return s; }
    private static Spec tune(String id, String name, int rank, double p, int mood, int fatigue, int health) { Spec s = sp(id, name, Kind.TUNE, rank, p); s.mood = mood; s.fatigue = fatigue; s.health = health; return s; }
    private static Spec weaken(String id, String name, int rank, double p, double pct, int races, int minutes) { Spec s = sp(id, name, Kind.SABOTAGE, rank, p); s.sabType = "stat"; s.pct = pct; s.races = races; s.minutes = minutes; return s; }
    private static Spec sabCond(String id, String name, int rank, double p, int cond, int races) { Spec s = sp(id, name, Kind.SABOTAGE, rank, p); s.sabType = "cond"; s.cond = cond; s.races = races; return s; }
    private static Spec sabTire(String id, String name, int rank, double p, int fatigue) { Spec s = sp(id, name, Kind.SABOTAGE, rank, p); s.sabType = "tired"; s.fatigue = fatigue; return s; }
    private static Spec sabMood(String id, String name, int rank, double p, int mood) { Spec s = sp(id, name, Kind.SABOTAGE, rank, p); s.sabType = "mood"; s.mood = mood; return s; }
    private static Spec ward(String id, String name, int rank, double p, int uses, int minutes) { Spec s = sp(id, name, Kind.WARD, rank, p); s.uses = uses; s.minutes = minutes; return s; }

    /** 標準のアイテムの設計(エサ・パスポート以外)。 */
    public static List<Spec> defaults() {
        List<Spec> l = new ArrayList<>();
        l.add(coat("chestnut", "栗毛の染め粉", 1, 10_000, 0xC87A3A));
        l.add(coat("bay", "鹿毛の染め粉", 1, 10_000, 0xA5622C));
        l.add(coat("darkbay", "黒鹿毛の染め粉", 1, 12_000, 0x5A3320));
        l.add(coat("black", "青毛の染め粉", 1, 14_000, 0x1E1E22));
        l.add(coat("palomino", "月毛の染め粉", 2, 18_000, 0xE8C27A));
        l.add(coat("buckskin", "河原毛の染め粉", 2, 18_000, 0xD1A964));
        l.add(coat("roan", "ローンの模様の染め粉", 2, 20_000, 0xB08F85));
        l.add(coat("pinto", "パイントの模様の染め粉", 2, 20_000, 0xE6D6C8));
        l.add(coat("dapple", "連銭の模様の染め粉", 2, 20_000, 0x8C8C8C));
        l.add(coat("random", "運だめしの染め粉", 2, 8_000, 0xB388FF));
        l.add(coat("grey", "芦毛の染め粉", 4, 30_000, 0xB9BDC1));
        l.add(coat("white", "白毛の染め粉", 5, 80_000, 0xF2F0EA));
        l.add(sex(Sex.COLT, "牡馬の秘薬", 2, 30_000, 0x42A5F5));
        l.add(sex(Sex.FILLY, "牝馬の秘薬", 2, 30_000, 0xF06292));
        l.add(sex(Sex.GELDING, "セン馬の秘薬", 2, 15_000, 0x90A4AE));
        l.add(age(1, "加齢の砂時計(+1歳)", 1, 20_000));
        l.add(age(-1, "若返りの砂時計(−1歳)", 2, 60_000));
        l.add(age(-2, "若返りの大砂時計(−2歳)", 4, 150_000));
        l.add(age(-3, "若返りの秘宝(−3歳)", 5, 320_000));
        l.add(breed("breed_s", "種付けの霊薬・小", 1, 25_000, 10, 0.05, 1));
        l.add(breed("breed_m", "種付けの霊薬・中", 3, 60_000, 20, 0.12, 3));
        l.add(breed("breed_l", "種付けの霊薬・大", 4, 150_000, 30, 0.2, 5));
        l.add(boostT("boost_t1", "疾風の薬(30分)", 1, 25_000, -1, 4, 30));
        l.add(boostT("boost_t2", "疾風の薬・強(60分)", 3, 55_000, -1, 7, 60));
        l.add(boostR("boost_r1", "闘志の薬(2レース)", 2, 40_000, -1, 5, 2));
        l.add(boostR("boost_r2", "闘志の薬・強(3レース)", 4, 90_000, -1, 8, 3));
        l.add(boostR("boost_r3", "覇王の薬(5レース)", 5, 180_000, -1, 10, 5));
        l.add(boostR("boost_spd", "韋駄天の薬(スピード・3レース)", 3, 50_000, 0, 12, 3));
        l.add(boostR("boost_sta", "不屈の薬(スタミナ・3レース)", 3, 50_000, 1, 12, 3));
        l.add(boostR("boost_pow", "剛力の薬(パワー・3レース)", 3, 50_000, 2, 12, 3));
        l.add(boostR("boost_int", "冴えの薬(賢さ・3レース)", 3, 50_000, 3, 12, 3));
        l.add(boostR("boost_flx", "しなやかの薬(柔軟・3レース)", 3, 50_000, 4, 12, 3));
        l.add(tune("tune_mood", "ごきげんの薬", 1, 15_000, 1, 0, 0));
        l.add(tune("tune_fatigue", "疲れとりの薬", 2, 12_000, 0, 35, 0));
        l.add(tune("tune_full", "万全の薬", 3, 45_000, 2, 100, 20));
        l.add(weaken("sab_w1", "しびれ薬(2レース)", 3, 60_000, 6, 2, 0));
        l.add(weaken("sab_w2", "しびれ薬・強(3レース)", 4, 120_000, 9, 3, 0));
        l.add(weaken("sab_wt", "しびれ薬・即効(40分)", 4, 70_000, 8, 0, 40));
        l.add(sabCond("sab_c", "気をそぐ薬(2レース)", 3, 50_000, 1, 2));
        l.add(sabTire("sab_tire", "疲れの粉", 2, 40_000, 35));
        l.add(sabMood("sab_mood", "ふさぎの粉", 3, 45_000, 2));
        l.add(ward("ward_s", "護符・小", 2, 50_000, 1, 24 * 60));
        l.add(ward("ward_l", "護符・大", 4, 130_000, 3, 72 * 60));
        return l;
    }

    private static final Set<String> BUILTIN_IDS = new HashSet<>();
    static { for (Spec s : defaults()) BUILTIN_IDS.add(s.id); }

    /** 絵が用意されている強いエサ(標準の非売品のエサ)。 */
    private static final Set<String> TEXTURED_FEEDS = new HashSet<>(Arrays.asList("feed:beetroot_soup", "feed:chorus_fruit", "feed:enchanted_golden_apple", "feed:glistering_melon_slice",
            "feed:golden_apple", "feed:honey_block", "feed:mushroom_stew"));

    /** 標準のアイテムのID(専用の絵が用意されているもの)か。 */
    public static boolean isBuiltinId(String id) { return PASSPORT_ID.equals(id) || BUILTIN_IDS.contains(id) || TEXTURED_FEEDS.contains(id); }

    /** ゲーム内アイテムの絵を選ぶ印。専用の絵があればそのID、なければ種類ごとの共通の絵(kind:種類)。 */
    public static String modelKey(Item it) { return isBuiltinId(it.id) ? it.id : "kind:" + it.kind.name(); }

    // ------------------------------------------------------------------ 設計の読み書き(管理画面の上書き)

    /** 上書きの内容(Map)を設計に反映する。入っていない項目は変えない。 */
    public static void patch(Spec s, Map<String, Object> m) {
        if (m == null) return;
        if (m.containsKey("name")) { String n = Json.str(m, "name", s.name).trim(); if (!n.isEmpty()) s.name = n.length() > 40 ? n.substring(0, 40) : n; }
        if (m.containsKey("rank")) s.rank = Math.max(1, Math.min(MAX_RANK, Json.i(m, "rank", s.rank)));
        if (m.containsKey("price")) s.price = Math.max(0, Math.min(9_000_000_000_000L, Json.l(m, "price", s.price)));
        if (m.containsKey("hidden")) s.hidden = Json.b(m, "hidden", s.hidden);
        if (m.containsKey("coat")) { String c = Json.str(m, "coat", s.coat); if (COATS.contains(c)) s.coat = c; }
        if (m.containsKey("sex")) s.sex = Json.en(m, "sex", Sex.class, s.sex);
        if (m.containsKey("ageDelta")) { int d = Json.i(m, "ageDelta", s.ageDelta); if (d != 0) s.ageDelta = Math.max(-10, Math.min(10, d)); }
        if (m.containsKey("stat")) s.stat = Math.max(-1, Math.min(4, Json.i(m, "stat", s.stat)));
        if (m.containsKey("pct")) s.pct = Math.max(0, Math.min(100, Json.d(m, "pct", s.pct)));
        if (m.containsKey("minutes")) s.minutes = Math.max(0, Math.min(60 * 24 * 30, Json.l(m, "minutes", s.minutes)));
        if (m.containsKey("races")) s.races = Math.max(0, Math.min(99, Json.i(m, "races", s.races)));
        if (m.containsKey("mood")) s.mood = Math.max(0, Math.min(4, Json.i(m, "mood", s.mood)));
        if (m.containsKey("fatigue")) s.fatigue = Math.max(0, Math.min(100, Json.i(m, "fatigue", s.fatigue)));
        if (m.containsKey("health")) s.health = Math.max(0, Math.min(100, Json.i(m, "health", s.health)));
        if (m.containsKey("cond")) s.cond = Math.max(0, Math.min(2, Json.i(m, "cond", s.cond)));
        if (m.containsKey("conc")) s.conc = Math.max(0, Math.min(100, Json.d(m, "conc", s.conc)));
        if (m.containsKey("luck")) s.luck = Math.max(0, Math.min(1, Json.d(m, "luck", s.luck)));
        if (m.containsKey("uses")) s.uses = Math.max(0, Math.min(99, Json.i(m, "uses", s.uses)));
        if (m.containsKey("sabType")) { String t = Json.str(m, "sabType", s.sabType); if (t.equals("stat") || t.equals("cond") || t.equals("tired") || t.equals("mood")) s.sabType = t; }
        if (m.containsKey("color")) s.color = Json.i(m, "color", s.color);
        if (m.containsKey("glyph")) { String g = Json.str(m, "glyph", s.glyph).trim(); s.glyph = g.length() > 2 ? g.substring(0, 2) : g; }
    }

    public static final Set<String> COATS = new LinkedHashSet<>(Arrays.asList("chestnut", "bay", "darkbay", "black", "palomino", "buckskin", "roan", "pinto", "dapple", "random", "grey", "white"));

    /** 管理画面から送られた内容で、新しいアイテムの設計を作る。足りない・おかしいところがあれば例外(メッセージは画面に出る)。 */
    public static Spec fromRequest(Map<String, Object> m) {
        String id = Json.str(m, "id", "").trim();
        String name = Json.str(m, "name", "").trim();
        Kind kind;
        try { kind = Kind.valueOf(Json.str(m, "kind", "")); } catch (IllegalArgumentException e) { throw new IllegalArgumentException("種類を選んでください"); }
        if (kind == Kind.PASSPORT || kind == Kind.FEED) throw new IllegalArgumentException("その種類のアイテムは、ここでは作れません(エサは「エサ」の欄で追加します)");
        if (name.isEmpty()) throw new IllegalArgumentException("名前を入れてください");
        if (!id.matches("[a-z0-9_]{2,24}")) throw new IllegalArgumentException("IDは、半角の英小文字・数字・_ の2〜24文字で入れてください");
        if (BUILTIN_IDS.contains(id) || id.equals(PASSPORT_ID)) throw new IllegalArgumentException("そのIDは標準のアイテムで使われています");
        Spec s = new Spec(); s.id = id; s.name = name; s.kind = kind; s.price = k(10_000);
        patch(s, m);
        validate(s);
        return s;
    }

    /** 種類ごとの必須項目。足りなければ例外。 */
    public static void validate(Spec s) {
        switch (s.kind) {
            case COAT: if (!COATS.contains(s.coat)) throw new IllegalArgumentException("毛色を選んでください"); break;
            case AGE: if (s.ageDelta == 0) throw new IllegalArgumentException("年齢をいくつ変えるか入れてください(−で若返り)"); break;
            case BREED: if (s.conc <= 0 && s.luck <= 0) throw new IllegalArgumentException("受胎率か運の、どちらかは上げてください"); if (s.uses < 1) throw new IllegalArgumentException("効く回数を1以上にしてください"); break;
            case BOOST: if (s.pct <= 0) throw new IllegalArgumentException("上げる割合(%)を入れてください"); if (s.minutes <= 0 && s.races <= 0) throw new IllegalArgumentException("続く時間(分)か、レース数を入れてください"); break;
            case TUNE: if (s.mood <= 0 && s.fatigue <= 0 && s.health <= 0) throw new IllegalArgumentException("調子・疲れ・健康のどれかを入れてください"); break;
            case SABOTAGE:
                if (s.sabType.isEmpty()) throw new IllegalArgumentException("妨害のしかたを選んでください");
                switch (s.sabType) {
                    case "stat": if (s.pct <= 0) throw new IllegalArgumentException("下げる割合(%)を入れてください"); if (s.minutes <= 0 && s.races <= 0) throw new IllegalArgumentException("続く時間(分)か、レース数を入れてください"); break;
                    case "cond": if (s.cond <= 0) throw new IllegalArgumentException("下げる調子の段階を入れてください"); if (s.minutes <= 0 && s.races <= 0) throw new IllegalArgumentException("続く時間(分)か、レース数を入れてください"); break;
                    case "tired": if (s.fatigue <= 0) throw new IllegalArgumentException("増やす疲れを入れてください"); break;
                    default: if (s.mood <= 0) throw new IllegalArgumentException("下げる調子の段階を入れてください"); break;
                }
                break;
            case WARD: if (s.uses < 1) throw new IllegalArgumentException("防ぐ回数を1以上にしてください"); if (s.minutes <= 0) throw new IllegalArgumentException("続く時間(分)を入れてください"); break;
            default: break;
        }
    }

    private static Spec fromMap(Map<String, Object> m) {
        Spec s = new Spec(); s.id = Json.str(m, "id", ""); s.name = Json.str(m, "name", s.id);
        try { s.kind = Kind.valueOf(Json.str(m, "kind", "TUNE")); } catch (IllegalArgumentException e) { s.kind = Kind.TUNE; }
        s.price = k(10_000);
        patch(s, m);
        return s;
    }

    /** いまの設定でのスペック一覧(標準+上書き+追加)。 */
    public static List<Spec> specs() { return specs(false); }

    /** all=true なら、設定で止めている妨害アイテムも含める(管理画面の一覧用)。 */
    public static List<Spec> specs(boolean all) {
        List<Spec> l = new ArrayList<>();
        for (Spec s : defaults()) { patch(s, BlackConfig.itemMod(s.id)); l.add(s); }
        for (Map<String, Object> m : BlackConfig.customItems()) { Spec s = fromMap(m); if (!s.id.isEmpty()) l.add(s); }
        if (!all && !sabotageEnabled()) l.removeIf(s -> s.kind == Kind.SABOTAGE);
        return l;
    }

    // ------------------------------------------------------------------ カタログ

    private static final int[] STAT_COLORS = {0xEF5350, 0x42A5F5, 0xAB47BC, 0x26C6DA, 0x9CCC65};
    private static final Map<String, Integer> COAT_COLOR = new HashMap<>();
    static { for (Spec s : defaults()) if (s.kind == Kind.COAT) COAT_COLOR.put(s.coat, s.color); }

    /** 設計 → アイテム(全体の倍率をかけ、説明文を作る)。 */
    public static Item build(Spec s) {
        Item it = new Item();
        it.id = s.id; it.name = s.name; it.kind = s.kind; it.rank = s.rank; it.price = sellPrice(s.price); it.hidden = s.hidden;
        it.builtin = BUILTIN_IDS.contains(s.id);
        switch (s.kind) {
            case COAT: it.coat = s.coat; it.color = s.color >= 0 ? s.color : COAT_COLOR.getOrDefault(s.coat, 0xB388FF); it.glyph = "色"; break;
            case SEX: it.sex = s.sex; it.raceRelated = true; it.color = s.color >= 0 ? s.color : s.sex == Sex.COLT ? 0x42A5F5 : s.sex == Sex.FILLY ? 0xF06292 : 0x90A4AE;
                it.glyph = s.sex == Sex.COLT ? "♂" : s.sex == Sex.FILLY ? "♀" : "去"; break;
            case AGE: it.ageDelta = s.ageDelta; it.raceRelated = true; it.color = s.color >= 0 ? s.color : s.ageDelta > 0 ? 0x8D6E63 : 0x80DEEA; it.glyph = s.ageDelta > 0 ? "老" : "若"; break;
            case BREED:
                it.conc = Math.round(s.conc * boost() * 10) / 10.0; it.luck = Math.min(1, Math.round(s.luck * boost() * 1000) / 1000.0); it.uses = Math.max(1, s.uses);
                it.color = s.color >= 0 ? s.color : 0xF48FB1; it.glyph = "♥"; break;
            case BOOST:
                it.stat = s.stat; it.pct = scaledPct(s.pct); it.raceRelated = true;
                if (s.minutes > 0) it.minutes = scaledMin(s.minutes);
                if (s.races > 0) it.races = scaledRaces(s.races);
                it.color = s.color >= 0 ? s.color : s.stat < 0 ? (s.minutes > 0 && s.races == 0 ? 0x66BB6A : 0xFFA726) : STAT_COLORS[Math.max(0, Math.min(4, s.stat))]; it.glyph = "↑"; break;
            case TUNE:
                it.mood = s.mood == 0 ? 0 : Math.max(1, Math.min(2, (int) Math.round(s.mood * boost())));
                it.fatigue = s.fatigue == 0 ? 0 : Math.max(1, Math.min(100, (int) Math.round(s.fatigue * boost())));
                it.health = s.health == 0 ? 0 : Math.max(1, (int) Math.round(s.health * boost()));
                it.raceRelated = true; it.color = s.color >= 0 ? s.color : 0x4DD0E1; it.glyph = "調"; break;
            case SABOTAGE:
                it.hostile = true; it.raceRelated = true;
                switch (s.sabType) {
                    case "stat": it.stat = s.stat; it.pct = -scaledPct(s.pct); if (s.minutes > 0) it.minutes = scaledMin(s.minutes); if (s.races > 0) it.races = scaledRaces(s.races);
                        it.color = s.color >= 0 ? s.color : s.races > 0 ? 0x7B1FA2 : 0x6A1B9A; it.glyph = "毒"; break;
                    case "cond": it.cond = -Math.max(1, Math.min(2, (int) Math.round(s.cond * boost()))); if (s.minutes > 0) it.minutes = scaledMin(s.minutes); if (s.races > 0) it.races = scaledRaces(s.races);
                        it.color = s.color >= 0 ? s.color : 0x4527A0; it.glyph = "沈"; break;
                    case "tired": it.fatigue = Math.max(1, Math.min(100, (int) Math.round(s.fatigue * boost()))); it.color = s.color >= 0 ? s.color : 0x8D6E63; it.glyph = "疲"; break;
                    default: it.mood = -Math.max(1, Math.min(4, (int) Math.round(s.mood * boost()))); it.color = s.color >= 0 ? s.color : 0x37474F; it.glyph = "沈"; break;
                }
                break;
            case WARD: it.uses = Math.max(1, s.uses); it.minutes = scaledMin(Math.max(1, s.minutes)); it.color = s.color >= 0 ? s.color : 0xFFD54F; it.glyph = "護"; break;
            default: break;
        }
        if (!s.glyph.isEmpty()) it.glyph = s.glyph;
        refreshText(it);
        return it;
    }

    /** いまの設定でのカタログ(裏パスポート以外。販売停止のものも含む)。ランク順。 */
    public static List<Item> catalog() {
        List<Item> l = new ArrayList<>();
        // ---- 強いエサ(非売品のエサ。倍率の高い順にランクが上がる) ----
        for (Training.Feed f : Training.FEEDS.values()) {
            if (!Ranch.isPremiumFeed(f.id)) continue;
            Long base = Ranch.FEED_PRICE.get(f.id);
            if (base == null) continue;
            Item it = new Item();
            it.id = "feed:" + f.id.replace("minecraft:", ""); it.name = f.label; it.kind = Kind.FEED; it.feedId = f.id; it.raceRelated = true;
            it.rank = f.buffMul <= 1.30 + 1e-9 ? 1 : f.buffMul < 1.40 ? 2 : f.buffMul < 1.50 ? 3 : 4;
            it.price = Math.max(0, Math.round(base * on("black.feedMarkup") * on("black.priceScale") * on("ranch.feedPriceScale")));
            it.color = 0xFFC107; it.glyph = "餌";
            Map<String, Object> mod = BlackConfig.itemMod(it.id);   // ランク・名前・販売停止の上書き(価格は「エサ」の欄で変える)
            if (mod != null) {
                if (mod.containsKey("rank")) it.rank = Math.max(1, Math.min(MAX_RANK, Json.i(mod, "rank", it.rank)));
                if (mod.containsKey("name") && !Json.str(mod, "name", "").trim().isEmpty()) it.name = Json.str(mod, "name", it.name).trim();
                it.hidden = Json.b(mod, "hidden", false);
            }
            refreshText(it);
            l.add(it);
        }
        for (Spec s : specs()) l.add(build(s));
        l.sort(Comparator.comparingInt((Item i) -> i.rank).thenComparingLong(i -> i.price));
        return l;
    }

    /** お店に並べるカタログ(販売停止を除く)。 */
    public static List<Item> onSale() {
        List<Item> l = new ArrayList<>();
        for (Item it : catalog()) if (!it.hidden) l.add(it);
        return l;
    }

    public static Item get(String id) {
        if (PASSPORT_ID.equals(id)) return passport();
        for (Item i : catalog()) if (i.id.equals(id)) return i;
        return null;
    }

    public static Item passport() {
        Item it = new Item();
        it.id = PASSPORT_ID; it.name = "裏パスポート"; it.kind = Kind.PASSPORT; it.rank = 1; it.price = Math.round(on("black.passportPrice"));
        it.color = 0x212121; it.glyph = "裏";
        refreshText(it);
        return it;
    }

    // ------------------------------------------------------------------ 説明文(効果の数値から作る)

    static String statName(int stat) { return stat < 0 ? "全能力" : Stats.NAMES[stat]; }

    /** 続く間(「30分間」「次の3レース」。両方あるときは早く切れる方)。 */
    static String durLine(Item it) {
        if (it.minutes > 0 && it.races > 0) return minutes(it.minutes) + "、または次の" + it.races + "レース(早く切れる方)";
        if (it.minutes > 0) return minutes(it.minutes) + "のあいだ";
        if (it.races > 0) return "次の" + it.races + "レース(走るたびに1つ減る)";
        return "";
    }
    static String minutes(long m) { return m >= 120 && m % 60 == 0 ? (m / 60) + "時間" : m + "分"; }
    public static String pct(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }

    /** 出走受付中にしか使えないアイテムに付ける1行。 */
    public static final String RACE_NOTE = "使える時: 出走受付中のみ";

    public static void refreshText(Item it) {
        it.lines = lines(it);
        it.text = String.join("\n", it.lines);
    }

    public static String text(Item it) { return String.join("\n", lines(it)); }

    /** 説明を、短い行に分けて作る。 */
    public static List<String> lines(Item it) {
        List<String> t = new ArrayList<>();
        switch (it.kind) {
            case PASSPORT:
                t.add("効果: 地下の「裏の世界」の入口を開く");
                t.add("持ち主: 名前入り。本人だけが使える");
                t.add("ランク: 上げるほど、闇市で買える物が増える(費用がかかる)");
                break;
            case FEED: {
                Training.Feed f = Training.FEEDS.get(it.feedId);
                t.add("効果: 非売品の強いエサを1つ、馬に与える");
                if (f != null) {
                    List<String> e = new ArrayList<>();
                    if (f.fatigue > 0) e.add("疲れ-" + f.fatigue);
                    if (f.health > 0) e.add("健康+" + f.health);
                    if (f.mood > 0) e.add("調子+" + f.mood);
                    if (f.fullness > 0) e.add("満腹+" + f.fullness);
                    if (!e.isEmpty()) t.add("すぐ効く: " + String.join("・", e));
                    if (f.buffKind >= 0) t.add("訓練: " + (f.buffKind == 5 ? "全般" : Stats.NAMES[f.buffKind]) + "の効果が ×" + pct(Math.round(f.buffMul * 100) / 100.0) + "(" + f.buffMs / 60_000 + "分間)");
                }
                t.add("注意: 満腹とエサの間隔は、ふつうのエサと同じ");
                break;
            }
            case COAT:
                switch (it.coat) {
                    case "roan": case "pinto": case "dapple":
                        t.add("効果: 「" + coatName(it.coat) + "」の模様を足す");
                        t.add("注意: 地の毛色は変わらない"); break;
                    case "random":
                        t.add("効果: 毛色を引き直す(何色になるかは使うまで不明)"); break;
                    case "grey": case "white":
                        t.add("効果: 毛色を「" + coatName(it.coat) + "」にする"); break;
                    default:
                        t.add("効果: 毛色を「" + coatName(it.coat) + "」にする");
                        t.add("注意: いまの芦毛・白毛・模様は消える"); break;
                }
                t.add("そのまま: 顔の模様・足の白斑・強さ");
                t.add("対象: 競走馬・種牡馬・繁殖牝馬・幼駒");
                break;
            case SEX:
                t.add("効果: 性別を「" + sexName(it.sex) + "」に変える");
                t.add("対象: 競走馬・種牡馬・繁殖牝馬・幼駒(妊娠中は不可)");
                if (it.sex == Sex.GELDING) t.add("注意: 種付けと種牡馬の募集はできなくなる");
                else t.add("注意: 牡馬でなくなると、種牡馬の募集をやめる");
                t.add("注意: 性別で出られるレースが変わる");
                break;
            case AGE:
                if (it.ageDelta < 0) {
                    t.add("効果: 年齢を" + (-it.ageDelta) + "歳 若返らせる(強さは下がらない)");
                    t.add("条件: もとの年齢が" + (-it.ageDelta + (int) Math.round(on("black.ageMin"))) + "歳以上");
                } else {
                    t.add("効果: 年齢を" + it.ageDelta + "歳 進める");
                    t.add("条件: 進めたあとが、寿命の1年前より若いこと");
                }
                t.add("注意: 年齢で、出られるレースや能力の出方が変わる");
                break;
            case BREED:
                t.add("効果: 受胎率 +" + pct(it.conc) + "ポイント、配合の運 +" + pct(Math.round(it.luck * 1000) / 10.0) + "%");
                t.add("場面: この馬が親(牡馬・牝馬どちらでも)になる種付け");
                t.add("回数: " + it.uses + "回まで(受胎しなくても1回に数える)");
                break;
            case BOOST:
                t.add("効果: " + statName(it.stat) + "が、レースで +" + pct(it.pct) + "%");
                t.add("続く間: " + durLine(it));
                break;
            case TUNE: {
                List<String> e = new ArrayList<>();
                if (it.mood > 0) e.add("調子を" + it.mood + "段階上げる(最高+2)");
                if (it.fatigue > 0) e.add("疲れを" + it.fatigue + "減らす");
                if (it.health > 0) e.add("健康を" + it.health + "回復する");
                t.add("効果: " + String.join("・", e));
                t.add("効き方: すぐに効く");
                break;
            }
            case SABOTAGE:
                if (it.pct != 0) { t.add("効果: 相手の" + statName(it.stat) + "が、レースで −" + pct(-it.pct) + "%"); t.add("続く間: " + durLine(it)); }
                else if (it.cond != 0) { t.add("効果: 相手のレースの調子を " + (-it.cond) + "段階 下げる"); t.add("続く間: " + durLine(it)); }
                else if (it.fatigue > 0) { t.add("効果: 相手の疲れを +" + it.fatigue + "(上限100)"); t.add("効き方: すぐに効く"); }
                else { t.add("効果: 相手の調子を " + (-it.mood) + "段階 下げる(最低-2)"); t.add("効き方: すぐに効く"); }
                t.add("対象: 出走受付中の、他の人の馬");
                t.add("注意: 誰が使ったかは相手に分からない");
                t.add("注意: 護符があると防がれる(アイテムは使われる)");
                t.add("注意: 1頭に同時に掛けられるのは" + TradeSettings.i("black.maxHostilePerHorse") + "つまで");
                break;
            case WARD:
                t.add("効果: 妨害アイテムを" + it.uses + "回ぶん防ぐ");
                t.add("続く間: " + minutes(it.minutes) + "(回数が尽きるか、時間が過ぎるまで)");
                break;
            default: break;
        }
        if (it.raceRelated && it.kind != Kind.PASSPORT && it.kind != Kind.SABOTAGE) t.add(RACE_NOTE);
        return t;
    }

    public static String coatName(String k) {
        switch (k) {
            case "chestnut": return "栗毛"; case "bay": return "鹿毛"; case "darkbay": return "黒鹿毛"; case "black": return "青毛";
            case "palomino": return "月毛"; case "buckskin": return "河原毛"; case "grey": return "芦毛"; case "white": return "白毛";
            case "roan": return "ローン"; case "pinto": return "パイント"; case "dapple": return "連銭"; default: return "ランダム";
        }
    }
    public static String sexName(Sex s) { return s == Sex.COLT ? "牡馬" : s == Sex.FILLY ? "牝馬" : "セン馬"; }

    // ------------------------------------------------------------------ 効果の適用(馬の状態だけ。お金・在庫・レースの締め切りの確認は BlackMarket)

    /** 馬の状態からみて、そのアイテムが使えるか。使えなければ理由、使えれば null。 */
    public static String check(Item it, Horse h, long now, long yearMs) {
        if (h.deceased) return "亡くなった馬には使えません";
        switch (it.kind) {
            case SEX:
                if (h.pregnantUntilMs > 0) return "妊娠中の馬には使えません";
                if (h.sex == it.sex) return "すでに" + sexName(it.sex) + "です";
                break;
            case AGE: {
                double age = h.ageYears(now, yearMs);
                if (it.ageDelta < 0 && age - (-it.ageDelta) < on("black.ageMin") - 1e-9) return "いまの年齢(" + String.format("%.1f", age) + "歳)からは、そこまで若返らせられません";
                if (it.ageDelta > 0 && age + it.ageDelta >= h.lifespanYears() - 1.0) return "寿命が近い馬には使えません";
                break;
            }
            case TUNE:
                if (it.mood > 0 && it.fatigue == 0 && it.health == 0 && h.mood >= 2) return "調子はもう最高です";
                if (it.mood == 0 && it.health == 0 && it.fatigue > 0 && h.fatigue <= 0) return "疲れはありません";
                if (it.mood > 0 && h.mood >= 2 && it.fatigue > 0 && h.fatigue <= 0 && (it.health == 0 || h.health >= 100)) return "調子も疲れも、もう万全です";
                break;
            case BREED:
                if (h.sex == Sex.GELDING) return "セン馬は種付けに使えません";
                break;
            case FEED: {
                Training.Feed f = Training.FEEDS.get(it.feedId);
                if (f == null) return "そのエサは今はありません";
                String why = Training.canFeed(h, f, now);
                if (why != null) return why;
                break;
            }
            case SABOTAGE:
                if (h.retired) return "引退した馬には使えません";
                if (it.fatigue > 0 && it.pct == 0 && it.cond == 0 && h.fatigue >= 100) return "もう疲れきっています";
                if (it.mood < 0 && it.pct == 0 && it.cond == 0 && h.mood <= -2) return "もう調子は最低です";
                break;
            default: break;
        }
        return null;
    }

    /** 効果を馬に掛ける(check は済んでいる前提)。結果のメッセージを返す。 */
    public static String apply(Item it, Horse h, long now, long yearMs, Rng rng, String src) {
        switch (it.kind) {
            case FEED: return Training.feed(h, Training.FEEDS.get(it.feedId), now);
            case COAT: {
                String before = h.coat.japaneseName();
                h.coat = h.coat.recolor(it.coat, rng);
                return h.name + "の毛色が「" + before + "」から「" + h.coat.describe() + "」になりました";
            }
            case SEX: {
                String before = sexName(h.sex);
                h.sex = it.sex;
                if (it.sex != Sex.COLT) h.studAvailable = false;
                return h.name + "の性別が「" + before + "」から「" + sexName(it.sex) + "」になりました";
            }
            case AGE: {
                double before = h.ageYears(now, yearMs);
                h.birthMs = Ops.unclock(Ops.clock(h.birthMs) - Math.round(it.ageDelta * (double) yearMs));   // 若返り(ageDelta<0)=生まれた日を新しく(後ろに)する
                h.birthMs = Math.min(h.birthMs, now);
                return h.name + "の年齢が " + String.format("%.1f", before) + "歳 → " + String.format("%.1f", h.ageYears(now, yearMs)) + "歳になりました";
            }
            case BREED: {
                Horse.Fx f = fx(it, "breed", now, src);
                f.v = it.conc; f.v2 = it.luck; f.uses = it.uses;
                f.label = it.name;
                addFx(h, f);
                return h.name + "に種付けの霊薬が効いています(あと" + it.uses + "回)";
            }
            case BOOST: {
                Horse.Fx f = fx(it, "stat", now, src);
                f.stat = it.stat; f.v = it.pct;
                addFx(h, f);
                return h.name + "の" + statName(it.stat) + "が+" + pct(it.pct) + "%になりました(" + durShort(it) + ")";
            }
            case TUNE: {
                StringBuilder m = new StringBuilder(h.name + ": ");
                if (it.mood > 0) { int b = h.mood; h.mood = Math.min(2, h.mood + it.mood); m.append("調子 ").append(b).append("→").append(h.mood).append(" "); }
                if (it.fatigue > 0) { int b = h.fatigue; h.fatigue = Math.max(0, h.fatigue - it.fatigue); m.append("疲れ ").append(b).append("→").append(h.fatigue).append(" "); }
                if (it.health > 0) { int b = h.health; h.health = Math.min(100, h.health + it.health); m.append("健康 ").append(b).append("→").append(h.health).append(" "); }
                return m.toString().trim();
            }
            case SABOTAGE: {
                if (it.pct != 0) {
                    Horse.Fx f = fx(it, "stat", now, src); f.stat = it.stat; f.v = it.pct; f.hostile = true; addFx(h, f);
                    return "妨害が決まりました(" + statName(it.stat) + " " + pct(it.pct) + "%、" + durShort(it) + ")";
                }
                if (it.cond != 0) {
                    Horse.Fx f = fx(it, "cond", now, src); f.v = it.cond; f.hostile = true; addFx(h, f);
                    return "妨害が決まりました(レースの調子 " + it.cond + "、" + durShort(it) + ")";
                }
                if (it.fatigue > 0) { int b = h.fatigue; h.fatigue = Math.min(100, h.fatigue + it.fatigue); return "妨害が決まりました(疲れ " + b + "→" + h.fatigue + ")"; }
                int b = h.mood; h.mood = Math.max(-2, h.mood + it.mood); return "妨害が決まりました(調子 " + b + "→" + h.mood + ")";
            }
            case WARD: {
                Horse.Fx f = new Horse.Fx(); f.kind = "ward"; f.label = it.name; f.uses = it.uses; f.untilMs = now + it.minutes * 60_000L; f.src = src; f.atMs = now;
                addFx(h, f);
                return h.name + "に護符を付けました(妨害を" + it.uses + "回防ぎます)";
            }
            default: return "";
        }
    }

    private static String durShort(Item it) {
        if (it.minutes > 0 && it.races > 0) return minutes(it.minutes) + "または" + it.races + "レース";
        if (it.minutes > 0) return minutes(it.minutes);
        return it.races + "レース";
    }

    private static Horse.Fx fx(Item it, String kind, long now, String src) {
        Horse.Fx f = new Horse.Fx();
        f.kind = kind; f.label = it.name; f.src = src; f.atMs = now;
        if (it.minutes > 0) f.untilMs = now + it.minutes * 60_000L;
        if (it.races > 0) { f.races = it.races; f.raceBound = true; }
        return f;
    }

    private static void addFx(Horse h, Horse.Fx f) {
        HorseFx.prune(h, f.atMs);
        h.fx.add(f);
    }
}
