package com.keiba.core;

import com.keiba.core.Enums.*;
import com.keiba.core.Horse.Factor;

import java.util.ArrayList;
import java.util.List;

/** 配合(種付け→仔の誕生)・血統・インブリードの計算。 */
public final class Genetics {
    private Genetics() {}

    /** 設定値。config から埋める。 */
    public static final class Config {
        /** 毛色が完全ランダムになる確率 */
        public double colorRandomChance = 0.10;
        public double colorMutation = 0.02;
        /** 仔の能力の初期値(素質に対する割合) */
        public double initialStatRatio = 0.06;
    }

    public static final Config CFG = new Config();

    // ---------------------------------------------------------------- 血統表
    /** Sosa 番号 k のノードを、根 r の部分木に写した番号。 */
    static int mapIndex(int k, int root) {
        int d = 31 - Integer.numberOfLeadingZeros(k); // floor(log2 k)
        return root * (1 << d) + (k - (1 << d));
    }

    /** 両親の血統表から仔の血統表(5世代まで)を作る。 */
    public static String[] buildPedigree(Horse foal, Horse sire, Horse dam) {
        String[] p = new String[32];
        java.util.Arrays.fill(p, "");
        p[1] = foal.id + "|" + foal.name;
        for (int k = 1; k <= 15; k++) {
            int a = mapIndex(k, 2), b = mapIndex(k, 3);
            if (a < 32) p[a] = k == 1 ? pedEntry(sire) : (sire.ped[k] == null ? "" : sire.ped[k]);
            if (b < 32) p[b] = k == 1 ? pedEntry(dam) : (dam.ped[k] == null ? "" : dam.ped[k]);
        }
        return p;
    }

    /** 名馬(G1勝ち・勝ち鞍が多い・産駒がG1を勝った馬)かどうか。血統表に印(|G)を付ける。 */
    public static boolean notable(Horse h) {
        return h.g1Wins > 0 || h.offspringG1 > 0 || h.wins >= 5 || countG1(h) > 0;
    }

    static String pedEntry(Horse h) { return h.id + "|" + h.name + (notable(h) ? "|G" : ""); }

    /** 血統表の項目の表示名(印は除く)。 */
    public static String pedName(String entry) {
        if (entry == null || entry.isEmpty()) return "";
        String[] p = entry.split("\\|");
        return p.length >= 2 ? p[1] : p[0];
    }

    static boolean pedNotable(String entry) { return entry != null && entry.endsWith("|G"); }

    private static String idOf(String entry) {
        if (entry == null || entry.isEmpty()) return "";
        int i = entry.indexOf('|');
        return i < 0 ? entry : entry.substring(0, i);
    }

    /** 世代(1=親)を Sosa 番号から求める。 */
    private static int genOf(int sosa) { return 31 - Integer.numberOfLeadingZeros(sosa); }

    /**
     * 近交係数 F(Wright)。父側と母側の血統表に同じ祖先がいるとき Σ (1/2)^(n1+n2+1)。
     * ped は仔の血統表(Sosa)。父側=偶数番の部分木(根2)、母側=根3 の部分木。
     */
    public static double inbreedingCoefficient(String[] ped) {
        double f = 0;
        for (int i = 4; i < 32; i++) {
            String a = idOf(ped[i]);
            if (a.isEmpty() || !onSide(i, 2)) continue;
            for (int j = 4; j < 32; j++) {
                if (!onSide(j, 3)) continue;
                if (a.equals(idOf(ped[j]))) f += Math.pow(0.5, genOf(i) + genOf(j) - 1);
            }
        }
        // 両親自身が同一個体の祖先(親が兄弟など)も反映: 父(2)が母側にいる等
        String sire = idOf(ped[2]), dam = idOf(ped[3]);
        for (int j = 4; j < 32; j++) {
            if (onSide(j, 3) && !sire.isEmpty() && sire.equals(idOf(ped[j]))) f += Math.pow(0.5, 1 + genOf(j) - 1);
            if (onSide(j, 2) && !dam.isEmpty() && dam.equals(idOf(ped[j]))) f += Math.pow(0.5, 1 + genOf(j) - 1);
        }
        return f;
    }

    private static boolean onSide(int sosa, int root) {
        int d = genOf(sosa);
        return (sosa >> (d - 1)) == root;
    }

    /** F に応じた素質補正(ニックス)と虚弱度。 */
    public static final class InbreedEffect {
        public double potentialMul = 1.0;
        public double frailty = 0.0; // 0〜1 怪我しやすさ
        public String label = "";
    }

    /**
     * 近親は素質が上がるが、体質が弱くなる(故障しやすい)。F≥0.25(親子・全きょうだい)は交配自体を禁止(inbreedBan())。
     * 素質 +0.5%(F≈1.6%)〜+7.5%(F=0.25直前)、体質は F>6.25% から悪化し F=0.25 で最大。
     */
    public static InbreedEffect inbreedEffect(double f) {
        InbreedEffect e = new InbreedEffect();
        if (f < 0.0156) return e;
        double ff = Math.min(f, inbreedBan());
        e.potentialMul = 1.0 + 0.30 * ff;
        e.frailty = f <= 0.0625 ? 0.0 : Math.min(1.0, (ff - 0.0625) / (inbreedBan() - 0.0625));
        e.label = f <= 0.0625 ? "クロス" : f <= 0.125 ? "濃いクロス" : "近親交配(虚弱)";
        return e;
    }

    // ---------------------------------------------------------------- 配合の相性
    /** 近親すぎて交配できない近交係数(親子・全きょうだい=0.25)。管理画面で変更可。 */
    public static double inbreedBan() { return TradeSettings.get("breed.inbreedBan"); }

    /** 配合の評価。種付けの前に画面へ出し、出産時の素質にも反映する。 */
    public static final class PairReport {
        public double inbreedF;
        public String inbreedLabel = "";
        /** ニックス(系統の相性) -0.6〜+1.0 */
        public double nick;
        public String nickLabel = "";
        public boolean miracle;
        public String miracleAncestor = "";
        public boolean outbreed;
        public boolean banned;
        public double potentialMul = 1.0;
        public double frailty = 0.0;
        public double conceptionBonus = 0.0;

        public String summary() {
            StringBuilder sb = new StringBuilder();
            if (!inbreedLabel.isEmpty()) sb.append(inbreedLabel).append("(F=").append(String.format("%.3f", inbreedF)).append(") ");
            if (miracle) sb.append("奇跡の血量(").append(miracleAncestor).append(") ");
            if (outbreed) sb.append("アウトブリード ");
            if (!nickLabel.isEmpty()) sb.append("ニックス").append(nickLabel);
            return sb.toString().trim();
        }
    }

    /** 系統名のキー(父の系統。無ければ名前)。 */
    private static String lineKey(String lineage, String name) { return lineage == null || lineage.isEmpty() ? (name == null ? "" : name) : lineage; }

    /**
     * ニックス値。(父の系統 × 母の父の系統)の組み合わせで決まる固定の相性(同じ組み合わせはいつも同じ)。
     * およそ 12% が「黄金配合」(+1.0)、18% が「良い」(+0.5)、8% が「合わない」(-0.6)。
     */
    public static double nick(String sireLine, String damSireLine) {
        long h = 1125899906842597L;
        String key = "nick|" + sireLine + "|" + damSireLine;
        for (int i = 0; i < key.length(); i++) h = 31 * h + key.charAt(i);
        h ^= (h >>> 29); h *= 0xBF58476D1CE4E5B9L; h ^= (h >>> 32);
        double u = ((h >>> 11) & ((1L << 53) - 1)) / (double) (1L << 53);
        if (u < 0.12) return 1.0;
        if (u < 0.30) return 0.5;
        if (u > 0.92) return -0.6;
        return 0.0;
    }

    static String nickLabel(double n) { return n >= 1.0 ? "◎(黄金配合)" : n >= 0.5 ? "○(好相性)" : n < 0 ? "×(合わない)" : ""; }

    public static PairReport pairReport(Horse sire, Horse dam) {
        PairReport r = new PairReport();
        Horse tmp = new Horse();
        tmp.id = "tmp"; tmp.name = "tmp";
        tmp.ped = buildPedigree(tmp, sire, dam);
        r.inbreedF = inbreedingCoefficient(tmp.ped);
        InbreedEffect ie = inbreedEffect(r.inbreedF);
        r.inbreedLabel = ie.label;
        r.potentialMul = ie.potentialMul;
        r.frailty = ie.frailty;
        r.banned = r.inbreedF >= inbreedBan() - 1e-9;
        // 奇跡の血量: 名馬が父方・母方の両方に 3代×4代(または4×3)で現れる
        for (int i = 4; i < 32 && !r.miracle; i++) {
            if (!pedNotable(tmp.ped[i]) || !onSide(i, 2)) continue;
            for (int j = 4; j < 32; j++) {
                if (!onSide(j, 3) || !idOf(tmp.ped[i]).equals(idOf(tmp.ped[j]))) continue;
                int gi = genOf(i), gj = genOf(j);
                if ((gi == 3 && gj == 4) || (gi == 4 && gj == 3)) { r.miracle = true; r.miracleAncestor = pedName(tmp.ped[i]); break; }
            }
        }
        if (r.miracle) r.potentialMul *= 1.06;
        // アウトブリード: 血統がよく分かっていて、共通の祖先が一頭もいない
        int knownS = 0, knownD = 0;
        for (int k = 2; k < 16; k++) { if (sire.ped[k] != null && !sire.ped[k].isEmpty()) knownS++; if (dam.ped[k] != null && !dam.ped[k].isEmpty()) knownD++; }
        if (r.inbreedF == 0 && knownS >= 6 && knownD >= 6 && !sharesAncestor(tmp.ped)) {
            r.outbreed = true; r.potentialMul *= 1.012; r.frailty = -0.10;
        }
        // ニックス
        String damSire = dam.ped[2] == null || dam.ped[2].isEmpty() ? dam.sireName : pedName(dam.ped[2]);
        r.nick = nick(lineKey(sire.lineage, sire.name), damSire == null ? "" : damSire);
        r.nickLabel = nickLabel(r.nick);
        r.potentialMul *= 1.0 + 0.035 * r.nick;
        r.conceptionBonus = 0.05 * r.nick;
        return r;
    }

    private static boolean sharesAncestor(String[] ped) {
        for (int i = 2; i < 32; i++) {
            if (!onSide(i, 2) && !onSide(i, 3)) continue;
            String a = idOf(ped[i]);
            if (a.isEmpty() || i == 2 || i == 3) continue;
            for (int j = i + 1; j < 32; j++) if (onSide(i, 2) != onSide(j, 2) && a.equals(idOf(ped[j]))) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- 配合

    /**
     * 配合の「運」(0〜1)。牧場の施設(平均レベル1〜5)と、牧場主・馬主の配合の能力(0〜100)で決まる。
     * 運が高いと、ランダム型・大当たりで上振れしやすくなる(確率は管理画面の「血統・素質の遺伝」)。
     */
    public static double luck(double facilityLevel, double ability) {
        double fw = TradeSettings.get("gen.luckFacilityPct") / 100.0;
        double f = Math.max(0, Math.min(1, (facilityLevel - 1) / 4.0)), a = Math.max(0, Math.min(1, ability / 100.0));
        double base = TradeSettings.get("gen.luckBase");
        return Math.max(0, Math.min(1, base + (1 - base) * (fw * f + (1 - fw) * a)));
    }

    /** 受胎率。健康・年齢・近交で変動。 */
    public static double conceptionRate(Horse sire, Horse dam, double inbreed, double bonus) {
        return Math.max(0.15, Math.min(0.92, conceptionRate(sire, dam, inbreed) + bonus));
    }

    public static double conceptionRate(Horse sire, Horse dam, double inbreed) {
        double r = 0.65 + 0.003 * (dam.health - 50) + 0.0015 * (sire.health - 50);
        r -= Math.min(0.3, Math.max(0, inbreed - 0.0625) * 1.5);
        return Math.max(0.15, Math.min(0.92, r));
    }

    /**
     * 仔を作る。birthMs は出産時刻。乱数は seed 固定で再現可能。
     * sire/dam は引退済みの馬(または種牡馬テンプレートから生成した仮想の馬)。
     */
    public static Horse breed(Horse sire, Horse dam, long seed, long birthMs, String foalId, SkillLibrary lib) {
        return breed(sire, dam, seed, birthMs, foalId, lib, TradeSettings.get("gen.luckBase"));
    }

    /** luck=配合の運(0〜1)。 */
    public static Horse breed(Horse sire, Horse dam, long seed, long birthMs, String foalId, SkillLibrary lib, double luck) {
        luck = Math.max(0, Math.min(1, luck));
        Rng rng = new Rng(seed);
        Horse f = new Horse();
        f.id = foalId;
        f.birthMs = birthMs;
        f.sex = rng.chance(0.5) ? Sex.COLT : Sex.FILLY;
        f.sireId = sire.id; f.damId = dam.id; f.sireName = sire.name; f.damName = dam.name;
        f.lineage = sire.lineage == null || sire.lineage.isEmpty() ? sire.name : sire.lineage;
        f.name = "無名の仔馬";
        f.ped = buildPedigree(f, sire, dam);

        // 毛色
        f.coat = Coat.inherit(sire.coat, dam.coat, rng, CFG.colorRandomChance, CFG.colorMutation);
        f.look = inheritLook(sire, dam, seed);

        // 近交・相性
        PairReport pr = pairReport(sire, dam);
        f.frailty = pr.frailty;
        f.bloodNote = pr.summary();
        f.temper = inheritTemper(sire, dam, rng);
        f.growth = inheritGrowth(sire, dam, rng);

        // 因子
        f.factors = inheritFactors(sire, dam, rng);

        // 素質: 通常=両親の平均寄り / ランダム型=最低馬〜最高馬のどこか / 大当たり=両親を超える。
        // 運(施設・牧場主や馬主の能力)が高いほど、ランダム型は上側へ・大当たりは増える。頭打ちにならない。
        double her = TradeSettings.get("gen.heritability") / 100.0, pop = TradeSettings.get("gen.popPotential");
        double noise = TradeSettings.get("gen.noise"), floor = TradeSettings.get("gen.floor"), ceil = Math.max(floor + 1, TradeSettings.get("gen.ceiling"));
        double skew = TradeSettings.get("gen.wildSkew") * luck;
        boolean wild = rng.chance(TradeSettings.get("gen.wildPct") / 100.0);
        boolean top = !wild && rng.chance((TradeSettings.get("gen.topPct") + TradeSettings.get("gen.topPctLuck") * luck) / 100.0);
        double q = Math.pow(rng.nextDouble(), 1.0 / (1.0 + skew));
        double shift = TradeSettings.get("gen.luckShift") * luck;
        double bmin = TradeSettings.get("gen.topBoostMin"), bmax = Math.max(bmin, TradeSettings.get("gen.topBoostMax"));
        for (int i = 0; i < 5; i++) {
            double ps = sire.potential.get(i), pd = dam.potential.get(i);
            double v;
            if (wild) v = floor + (ceil - floor) * Math.max(0, Math.min(1, q + rng.gaussian() * 0.10));
            else {
                v = her * 0.5 * (ps + pd) + (1 - her) * pop + shift + rng.gaussian() * noise;
                if (top && rng.chance(0.6)) v = Math.max(v, Math.max(ps, pd)) + rng.range(bmin, bmax);
            }
            for (Factor fc : f.factors) if (fc.kind == 0 && fc.index == i) v += 28 * fc.stars;
            v *= pr.potentialMul;
            f.potential.set(i, (int) Math.round(Math.max(150, Math.min(Stats.MAX, v))));
        }
        if (wild) f.bloodNote += (f.bloodNote.isEmpty() ? "" : " / ") + "突然変異型(素質が両親と無関係)";
        else if (top) f.bloodNote += (f.bloodNote.isEmpty() ? "" : " / ") + "大当たり(両親を超える素質)";
        for (int i = 0; i < 5; i++) {
            int init = (int) Math.round(f.potential.get(i) * CFG.initialStatRatio + rng.range(0, 8));
            f.stats.set(i, init);
        }
        f.health = (int) Math.round(100 - 30 * Math.max(0, pr.frailty));

        // 適性
        f.apt = inheritAptitudes(sire, dam, f.factors, rng);
        f.style = f.apt.bestStyle();

        // スキル(親の習得スキルがヒントとして継承)
        List<String> pool = new ArrayList<>();
        for (String s : sire.skills) pool.add(s);
        for (String s : dam.skills) pool.add(s);
        for (String s : pool) {
            Skill sk = lib.get(s);
            if (sk == null || sk.isUnique()) continue;
            if (rng.chance(0.15) && !f.hints.contains(s)) f.hints.add(s);
        }
        for (Factor fc : f.factors) if (fc.kind == 4 && !fc.skillId.isEmpty() && lib.get(fc.skillId) != null && !f.hints.contains(fc.skillId)) f.hints.add(fc.skillId);
        f.jockeySkillPref = 0.5;
        return f;
    }

    private static Temper inheritTemper(Horse s, Horse d, Rng rng) {
        double x = rng.nextDouble();
        if (x < 0.35) return s.temper;
        if (x < 0.70) return d.temper;
        double y = rng.nextDouble();
        return y < 0.25 ? Temper.FIERCE : y < 0.75 ? Temper.NORMAL : Temper.CALM;
    }

    /**
     * 特殊な姿(DummyLook)の遺伝: 仔は両親のどちらかの姿になる(ふつうの親の姿になれば、ふつうの馬)。
     * 特殊な姿になったときは、breed.look.keepPct の確率で親の色違いを引き継ぎ、外れると別の色になる。
     * 別の乱数を使うので、ほかの遺伝(毛色・素質など)の結果は変わらない。
     */
    static String inheritLook(Horse s, Horse d, long seed) {
        if (!DummyLook.special(s.look) && !DummyLook.special(d.look)) return "";
        Rng r = new Rng(seed ^ 0x100C5A11L);
        String pl = r.chance(0.5) ? s.look : d.look;
        if (!DummyLook.special(pl)) return "";
        DummyLook kind = DummyLook.of(pl);
        int pv = DummyLook.variant(pl);
        int nv = (int) Math.round(Math.max(1, Math.min(8, TradeSettings.get("wild.look.variants"))));
        if (r.chance(TradeSettings.get("breed.look.keepPct") / 100.0) || nv < 2) return DummyLook.make(kind, pv);
        return DummyLook.make(kind, (pv + 1 + r.nextInt(nv - 1)) % nv);
    }

    /** 成長型の遺伝: 父30%・母30%・両親の中間15%・ランダム25%(早熟15/早め25/普通30/遅め20/晩成10)。 */
    static Growth inheritGrowth(Horse s, Horse d, Rng rng) {
        double x = rng.nextDouble();
        if (x < 0.30) return s.growth;
        if (x < 0.60) return d.growth;
        Growth[] v = Growth.values();
        if (x < 0.75) {
            double mid = (s.growth.ordinal() + d.growth.ordinal()) / 2.0;
            int i = (int) Math.floor(mid);
            if (mid > i && rng.chance(0.5)) i++;
            return v[Math.max(0, Math.min(v.length - 1, i))];
        }
        double y = rng.nextDouble();
        return y < 0.15 ? Growth.EARLY : y < 0.40 ? Growth.SEMI_EARLY : y < 0.70 ? Growth.NORMAL : y < 0.90 ? Growth.SEMI_LATE : Growth.LATE;
    }

    /** そのレースに白因子(勝利実績)を持つ馬の力の補正(★1つにつき +1.2%)。 */
    public static double whiteBonus(Horse h, String raceId) {
        int stars = 0;
        for (Factor f : h.factors) if (f.kind == 5 && f.skillId.equals(raceId)) stars += f.stars;
        return 0.012 * stars;
    }

    private static List<Factor> inheritFactors(Horse sire, Horse dam, Rng rng) {
        List<Factor> out = new ArrayList<>();
        // 親が持つ因子の継承
        for (Horse p : new Horse[]{sire, dam}) {
            for (Factor f : p.factors) {
                if (rng.chance(0.28 + 0.09 * f.stars)) addFactor(out, f.copy());
            }
            // 親自身の高い能力から新しい因子が生まれる
            for (int i = 0; i < 5; i++) {
                double ratio = p.stats.get(i) / (double) Math.max(1, p.potential.get(i));
                if (p.stats.get(i) >= 700 && ratio > 0.85 && rng.chance(0.25)) addFactor(out, new Factor(0, i, 1 + (rng.chance(0.2) ? 1 : 0)));
            }
            // 親が勝利したレースの距離・馬場の適性因子
            Aptitudes a = p.apt;
            if (a.turf.ordinal() <= 1 && rng.chance(0.07)) addFactor(out, new Factor(1, 0, 1));
            if (a.dirt.ordinal() <= 1 && rng.chance(0.07)) addFactor(out, new Factor(1, 1, 1));
            for (DistanceType d : DistanceType.values()) if (a.distance(d).ordinal() <= 1 && rng.chance(0.05)) addFactor(out, new Factor(2, d.ordinal(), 1));
            for (Style s : Style.values()) if (a.style(s).ordinal() <= 1 && rng.chance(0.05)) addFactor(out, new Factor(3, s.ordinal(), 1));
            // 親が勝ったレースの勝利実績(白因子)。G1を勝った親ほど出やすい
            for (String rid : p.wonRaces) if (rng.chance(0.06 + (p.g1Wins > 0 ? 0.08 : 0.0))) { Factor wf = new Factor(5, 0, 1); wf.skillId = rid; addFactor(out, wf); }
            for (String sid : p.skills) if (rng.chance(0.03)) { Factor f = new Factor(4, 0, 1); f.skillId = sid; addFactor(out, f); }
        }
        if (out.size() > 8) out = new ArrayList<>(out.subList(0, 8));
        return out;
    }

    private static void addFactor(List<Factor> list, Factor f) {
        for (Factor e : list) if (e.same(f)) { e.stars = Math.min(3, e.stars + f.stars); return; }
        f.stars = Math.min(3, f.stars);
        list.add(f);
    }

    private static Aptitudes inheritAptitudes(Horse sire, Horse dam, List<Factor> factors, Rng rng) {
        Aptitudes a = new Aptitudes();
        a.turf = mix(sire.apt.turf, dam.apt.turf, rng);
        a.dirt = mix(sire.apt.dirt, dam.apt.dirt, rng);
        a.sprint = mix(sire.apt.sprint, dam.apt.sprint, rng);
        a.mile = mix(sire.apt.mile, dam.apt.mile, rng);
        a.middle = mix(sire.apt.middle, dam.apt.middle, rng);
        a.longD = mix(sire.apt.longD, dam.apt.longD, rng);
        a.nige = mix(sire.apt.nige, dam.apt.nige, rng);
        a.senko = mix(sire.apt.senko, dam.apt.senko, rng);
        a.sashi = mix(sire.apt.sashi, dam.apt.sashi, rng);
        a.oikomi = mix(sire.apt.oikomi, dam.apt.oikomi, rng);
        for (Factor f : factors) {
            if (f.kind == 1 && rng.chance(0.3 * f.stars)) { if (f.index == 0) a.turf = up(a.turf); else a.dirt = up(a.dirt); }
            if (f.kind == 2 && rng.chance(0.3 * f.stars)) {
                DistanceType d = DistanceType.values()[f.index];
                switch (d) { case SPRINT: a.sprint = up(a.sprint); break; case MILE: a.mile = up(a.mile); break; case MIDDLE: a.middle = up(a.middle); break; default: a.longD = up(a.longD); }
            }
            if (f.kind == 3 && rng.chance(0.3 * f.stars)) {
                switch (Style.values()[f.index]) { case NIGE: a.nige = up(a.nige); break; case SENKO: a.senko = up(a.senko); break; case SASHI: a.sashi = up(a.sashi); break; default: a.oikomi = up(a.oikomi); }
            }
        }
        // 最低でも1つは A の脚質・距離・馬場を持つ(誰でも走れる馬にする)
        ensureBest(a, rng);
        return a;
    }

    private static Apt mix(Apt x, Apt y, Rng rng) {
        double avg = (x.ordinal() + y.ordinal()) / 2.0;
        int v = (int) Math.round(avg + rng.gaussian() * 0.6);
        return Apt.fromIndex(v);
    }

    private static Apt up(Apt a) { return Apt.fromIndex(a.ordinal() - 1); }

    private static void ensureBest(Aptitudes a, Rng rng) {
        if (a.turf.ordinal() > 2 && a.dirt.ordinal() > 2) { if (rng.chance(0.5)) a.turf = Apt.B; else a.dirt = Apt.B; }
        int bestD = Math.min(Math.min(a.sprint.ordinal(), a.mile.ordinal()), Math.min(a.middle.ordinal(), a.longD.ordinal()));
        if (bestD > 2) { a.mile = Apt.B; }
        int bestS = Math.min(Math.min(a.nige.ordinal(), a.senko.ordinal()), Math.min(a.sashi.ordinal(), a.oikomi.ordinal()));
        if (bestS > 2) { a.senko = Apt.B; }
    }

    // ---------------------------------------------------------------- 種牡馬の評価
    /** 種牡馬ランク値(産駒実績から)。種付け料の目安に使う。 */
    public static double studRating(Horse stud) {
        double base = stud.stats.total() / 5.0;
        return base + 4.0 * stud.offspringWins + 25.0 * stud.offspringG1 + 0.6 * stud.wins + 18.0 * countG1(stud);
    }

    private static int countG1(Horse h) {
        int c = 0;
        for (String t : h.titles) if (t.contains("G1")) c++;
        return c;
    }

    /** 種付け料の目安(G)。 */
    public static long suggestedStudFee(Horse stud) {
        double r = studRating(stud);
        return Money.roundPrice(r * 3.5 * Money.K);
    }
}
