package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** COM(CPU)馬と騎手・馬名の自動生成。 */
public final class ComHorses {
    private ComHorses() {}

    private static final String[] SYL_A = {"ア", "イ", "ウ", "エ", "オ", "カ", "キ", "ク", "サ", "シ", "ス", "セ", "タ", "ト", "ナ", "ニ", "ハ", "ヒ", "フ", "マ", "ミ", "メ", "モ", "ヤ", "ユ", "ラ", "リ", "ル", "レ", "ロ", "ワ", "ジ", "ダ", "ド", "バ", "ビ", "ブ", "グ", "ゴ", "ザ"};
    private static final String[] SYL_B = {"ラ", "リ", "ル", "レ", "ロ", "ン", "ス", "ト", "ナ", "ニ", "マ", "ミ", "ム", "メ", "ガ", "ギ", "ゴ", "ダ", "ド", "バ", "ベ", "ポ", "ピ", "ル", "ア", "イ", "オ", "シ"};
    private static final String[] TAIL = {"ブレイブ", "ウィング", "ストーム", "スター", "ロード", "キング", "ハート", "ドリーム", "ファイア", "ソング", "ブルーム", "ダンサー", "シャドウ", "ライズ", "ミラージュ", "ジャスティス", "フォース", "ノヴァ", "ランナー", "ブリザード", "ヴェール", "クラウン", "ライトニング", "サクラ", "ミライ", "ホープ", "ゼファー", "オーラ", "グロリア", "ミスティ"};
    private static final String[] HEAD = {"サンライズ", "ミッドナイト", "シルバー", "ゴールデン", "ブラック", "ホワイト", "クリムゾン", "スカイ", "オーシャン", "グランド", "ロイヤル", "ミラクル", "ファントム", "エターナル", "ブルー", "レッド", "スーパー", "ダイヤモンド", "エメラルド", "サファイア", "ローズ", "ムーン", "スノー", "ウインド", "サンダー", "ファイナル"};

    public static String name(Rng rng, Set<String> used) {
        for (int tries = 0; tries < 40; tries++) {
            String n;
            // 6割は、あらかじめ考えた馬名(HorseNames)から。残りは組み合わせ・音の並びで作る
            if (rng.chance(0.60)) {
                String p = HorseNames.pick(rng, used);
                if (p != null) return p;
            }
            int k = rng.nextInt(3);
            if (k == 0) n = HEAD[rng.nextInt(HEAD.length)] + TAIL[rng.nextInt(TAIL.length)];
            else if (k == 1) {
                StringBuilder sb = new StringBuilder(SYL_A[rng.nextInt(SYL_A.length)]);
                int len = 2 + rng.nextInt(3);
                for (int i = 0; i < len; i++) sb.append(SYL_B[rng.nextInt(SYL_B.length)]);
                n = sb.toString();
            } else {
                StringBuilder sb = new StringBuilder(SYL_A[rng.nextInt(SYL_A.length)]);
                sb.append(SYL_B[rng.nextInt(SYL_B.length)]).append(SYL_B[rng.nextInt(SYL_B.length)]);
                n = sb + TAIL[rng.nextInt(TAIL.length)];
            }
            if (used == null || used.add(n)) return n;
        }
        return "ウマ" + rng.nextInt(1000);
    }

    private static final String[] J_FAMILY = {"佐藤", "鈴木", "高橋", "田中", "伊藤", "渡辺", "山本", "中村", "小林", "加藤", "吉田", "山田", "松本", "井上", "木村", "林", "斎藤", "清水", "山口", "池田", "橋本", "阿部", "石川", "前田", "藤田"};
    private static final String[] J_GIVEN = {"翔", "大輝", "拓海", "蓮", "悠斗", "陸", "颯太", "航", "健", "誠", "優", "智也", "直樹", "和也", "豊", "剛", "修", "亮", "涼", "隼人"};

    /**
     * 騎手の名前は付けない(騎手は設定されていないので、架空の名前をニュースや画面に出さない)。
     * 昔の乱数の並びを変えないために、名前をくじ引きだけして、空の名前を返す。管理画面でダミー馬・COM馬に決めた名前だけが画面に出る。
     */
    public static String noJockeyName(Rng rng) { jockeyName(rng); return ""; }

    public static String jockeyName(Rng rng) { return J_FAMILY[rng.nextInt(J_FAMILY.length)] + J_GIVEN[rng.nextInt(J_GIVEN.length)]; }

    /** 実力に応じた騎手の腕前(0〜1)。 */
    public static double jockeySkill(Rng rng, int level) {
        double base = Math.min(0.9, Math.max(0.1, level / 1200.0));
        return Math.max(0.05, Math.min(1.0, base + rng.gaussian() * 0.15));
    }

    public static int randomSilks(Rng rng) {
        int[] palette = {0xC62828, 0x1565C0, 0x2E7D32, 0xF9A825, 0x6A1B9A, 0xEF6C00, 0x00838F, 0xAD1457, 0x37474F, 0xFFFFFF, 0x283593, 0x558B2F};
        return palette[rng.nextInt(palette.length)];
    }

    /** 脚質の出現比率(バランスを考えて均等寄り)。 */
    private static Style randomStyle(Rng rng) {
        double r = rng.nextDouble();
        if (r < 0.20) return Style.NIGE;
        if (r < 0.55) return Style.SENKO;
        if (r < 0.85) return Style.SASHI;
        return Style.OIKOMI;
    }

    /** 条件に合ったCOM馬を1頭作る。 */
    public static Entrant generate(RaceDef def, Surface surface, int distance, Rng rng, SkillLibrary lib, Set<String> usedNames) {
        return build(comLevel(def), def.grade.rank <= 2, 0.35, surface, distance, rng, lib, usedNames);
    }

    /** そのレースのCOM馬の強さ(設定の倍率を反映)。 */
    public static double comLevel(RaceDef def) {
        double level = def.comLevelEffective() * TradeSettings.get("race.comScale");
        if (def.grade == Grade.MAIDEN || def.grade == Grade.COND) level *= TradeSettings.get("race.comScaleLow");
        return level;
    }

    /** 強さ(能力平均の目安)を指定して1頭作る。topGrade=重賞級(適性S・固有スキルが付くことがある)。 */
    public static Entrant build(double level, boolean topGrade, double uniqueChance, Surface surface, int distance, Rng rng, SkillLibrary lib, Set<String> usedNames) {
        Entrant e = new Entrant();
        e.id = "com:" + Long.toHexString(rng.nextLong());
        e.name = name(rng, usedNames);
        e.style = randomStyle(rng);
        DistanceType dt = DistanceType.of(distance);
        double lv = level * (1.0 + rng.gaussian() * 0.10);
        double[] mul = {1, 1, 1, 1, 1};
        switch (dt) {
            case SPRINT: mul[0] = 1.12; mul[1] = 0.85; mul[2] = 1.05; break;
            case MILE: mul[0] = 1.05; mul[1] = 0.95; break;
            case MIDDLE: break;
            default: mul[0] = 0.95; mul[1] = 1.15; mul[3] = 1.03; break;
        }
        if (e.style == Style.NIGE || e.style == Style.SENKO) mul[2] *= 1.03;
        for (int i = 0; i < 5; i++) e.stats.set(i, (int) Math.round(lv * mul[i] * (1.0 + rng.gaussian() * 0.10)));
        // 適性: 条件に合う馬が多いが、ばらつきを残す
        Aptitudes a = new Aptitudes();
        a.turf = Apt.fromIndex(rng.nextInt(1, 4)); a.dirt = Apt.fromIndex(rng.nextInt(1, 5));
        a.sprint = Apt.fromIndex(rng.nextInt(2, 6)); a.mile = Apt.fromIndex(rng.nextInt(1, 5));
        a.middle = Apt.fromIndex(rng.nextInt(1, 5)); a.longD = Apt.fromIndex(rng.nextInt(2, 6));
        a.nige = Apt.fromIndex(rng.nextInt(2, 6)); a.senko = Apt.fromIndex(rng.nextInt(2, 6));
        a.sashi = Apt.fromIndex(rng.nextInt(2, 6)); a.oikomi = Apt.fromIndex(rng.nextInt(2, 6));
        // このレースの条件に A を与える
        if (surface == Surface.TURF) a.turf = rng.chance(0.85) ? Apt.A : Apt.B; else a.dirt = rng.chance(0.85) ? Apt.A : Apt.B;
        switch (dt) {
            case SPRINT: a.sprint = rng.chance(0.8) ? Apt.A : Apt.B; break;
            case MILE: a.mile = rng.chance(0.8) ? Apt.A : Apt.B; break;
            case MIDDLE: a.middle = rng.chance(0.8) ? Apt.A : Apt.B; break;
            default: a.longD = rng.chance(0.8) ? Apt.A : Apt.B; break;
        }
        switch (e.style) {
            case NIGE: a.nige = Apt.A; break;
            case SENKO: a.senko = Apt.A; break;
            case SASHI: a.sashi = Apt.A; break;
            default: a.oikomi = Apt.A; break;
        }
        // 重賞馬は少しだけ適性が高い
        if (topGrade && rng.chance(0.3)) { if (surface == Surface.TURF) a.turf = Apt.S; else a.dirt = Apt.S; }
        e.apt = a;
        // スキル: レベルが高いほど多い
        int count = (int) Math.round((level - 300) / 160.0 + rng.range(-0.8, 0.8));
        count = Math.max(0, Math.min(7, count));
        List<Skill> pool = new ArrayList<>();
        for (Skill s : lib.all()) if (s.rarity != Skill.Rarity.UNIQUE) pool.add(s);
        Set<String> chosen = new HashSet<>();
        for (int i = 0; i < count && !pool.isEmpty(); i++) chosen.add(pool.get(rng.nextInt(pool.size())).id);
        e.skills = new ArrayList<>(chosen);
        // 重賞の強豪には固有スキル
        if (topGrade && rng.chance(uniqueChance)) {
            List<Skill> uniques = new ArrayList<>();
            for (Skill s : lib.all()) if (s.rarity == Skill.Rarity.UNIQUE) uniques.add(s);
            if (!uniques.isEmpty()) e.skills.add(uniques.get(rng.nextInt(uniques.size())).id);
        }
        e.jockeyName = noJockeyName(rng);
        e.jockey = jockeySkill(rng, (int) Math.round(level));
        e.condition = (int) Math.max(-2, Math.min(2, Math.round(rng.gaussian() * 0.9)));
        e.silks = randomSilks(rng);
        e.player = false;
        double tr = rng.nextDouble();
        e.temper = tr < 0.25 ? Temper.FIERCE : tr < 0.75 ? Temper.NORMAL : Temper.CALM;
        return e;
    }
}
