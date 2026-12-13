package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 「本」から選べるデフォルト種牡馬(管理画面で追加)。配合時は仮想の引退馬(Horse)に変換される。 */
public final class StallionDef {
    public String id, name, lineage = "", description = "";
    public long fee = 1_500_000;
    public Stats potential = new Stats(850, 700, 750, 650, 650);
    public Aptitudes apt = new Aptitudes();
    public List<String> skills = new ArrayList<>();
    public Coat coat;
    public int wins = 10, g1Wins = 2;
    public Temper temper = Temper.NORMAL;
    public Growth growth = Growth.NORMAL;
    public List<Horse.Factor> factors = new ArrayList<>();
    /** 血統表の祖先名(最大14: 父,母,父父,父母,母父,母母,...)。表示用 */
    public List<String> ancestors = new ArrayList<>();

    public Horse toHorse() {
        Horse h = new Horse();
        h.id = "stallion:" + id;
        h.name = name;
        h.sex = Sex.COLT;
        h.retired = true;
        h.wild = true;
        h.lineage = lineage.isEmpty() ? name : lineage;
        h.potential = potential.copy();
        // 引退時の能力は素質の約85%
        h.stats = new Stats();
        for (int i = 0; i < 5; i++) h.stats.set(i, (int) Math.round(potential.get(i) * 0.85));
        h.apt = apt.copy();
        h.skills = new ArrayList<>(skills);
        h.coat = coat != null ? coat.copy() : Coat.random(new Rng(name.hashCode()));
        h.wins = wins;
        h.offspringG1 = g1Wins;
        h.g1Wins = g1Wins;
        h.temper = temper; h.growth = growth;
        for (Horse.Factor f : factors) h.factors.add(f.copy());
        h.style = apt.bestStyle();
        java.util.Arrays.fill(h.ped, "");
        h.ped[1] = h.id + "|" + h.name;
        for (int i = 0; i < ancestors.size() && i + 2 < 32; i++) {
            String a = ancestors.get(i);
            h.ped[i + 2] = a == null || a.isEmpty() ? "" : "anc:" + a + "|" + a;
        }
        return h;
    }

    public Map<String, Object> toMap() {
        List<Object> fl = new ArrayList<>();
        for (Horse.Factor f : factors) fl.add(f.toMap());
        return Json.map("id", id, "name", name, "lineage", lineage, "description", description, "fee", fee,
                "potential", potential.toMap(), "apt", apt.toMap(), "skills", new ArrayList<Object>(skills),
                "coat", coat == null ? null : coat.toMap(), "wins", wins, "g1Wins", g1Wins, "factors", fl,
                "ancestors", new ArrayList<Object>(ancestors), "temper", temper.name(), "growth", growth.name());
    }

    public static StallionDef fromMap(Map<String, Object> m) {
        StallionDef s = new StallionDef();
        s.id = Json.str(m, "id", null); s.name = Json.str(m, "name", s.id);
        s.lineage = Json.str(m, "lineage", ""); s.description = Json.str(m, "description", "");
        s.fee = Json.l(m, "fee", 1_500_000);
        s.potential = Stats.fromMap(Json.obj(m, "potential"));
        s.apt = Aptitudes.fromMap(Json.obj(m, "apt"));
        for (Object o : Json.list(m, "skills")) s.skills.add(o.toString());
        if (m.get("coat") instanceof Map) s.coat = Coat.fromMap(Json.obj(m, "coat"));
        s.wins = Json.i(m, "wins", 10); s.g1Wins = Json.i(m, "g1Wins", 2);
        for (Object o : Json.list(m, "factors")) {
            @SuppressWarnings("unchecked") Map<String, Object> fm = (Map<String, Object>) o;
            s.factors.add(Horse.Factor.fromMap(fm));
        }
        for (Object o : Json.list(m, "ancestors")) s.ancestors.add(o.toString());
        s.temper = Json.en(m, "temper", Temper.class, Temper.NORMAL); s.growth = Json.en(m, "growth", Growth.class, Growth.NORMAL);
        return s;
    }

    private static Aptitudes apt(Apt turf, Apt dirt, Apt sp, Apt mi, Apt mid, Apt lg, Apt ni, Apt se, Apt sa, Apt oi) {
        Aptitudes a = new Aptitudes();
        a.turf = turf; a.dirt = dirt; a.sprint = sp; a.mile = mi; a.middle = mid; a.longD = lg;
        a.nige = ni; a.senko = se; a.sashi = sa; a.oikomi = oi;
        return a;
    }

    /** 初期から入っている(架空の)種牡馬。 */
    public static List<StallionDef> defaults() {
        List<StallionDef> l = new ArrayList<>();
        l.add(make("brave_heart", "ブレイブハート", "ハート系", "芝の中距離で無類の強さを見せた名馬。バランスの良い産駒が多い。", 600,
                new Stats(880, 760, 760, 700, 680), apt(Apt.A, Apt.C, Apt.C, Apt.B, Apt.A, Apt.B, Apt.C, Apt.A, Apt.A, Apt.C), new String[]{"kick", "breather"}, 14, 4));
        l.add(make("thunder_road", "サンダーロード", "ロード系", "ダートで圧倒した怪物。パワーとスピードを伝える。", 500,
                new Stats(800, 680, 900, 600, 640), apt(Apt.C, Apt.A, Apt.A, Apt.A, Apt.B, Apt.D, Apt.A, Apt.A, Apt.C, Apt.D), new String[]{"corner_acc", "dash_start"}, 12, 3));
        l.add(make("silver_wind", "シルバーウィンド", "ウィンド系", "短距離で他を寄せ付けない逃げ馬。距離が延びると不安も。", 450,
                new Stats(920, 520, 780, 640, 760), apt(Apt.A, Apt.B, Apt.S, Apt.A, Apt.D, Apt.G, Apt.S, Apt.A, Apt.D, Apt.G), new String[]{"lead_will", "gate_sense"}, 11, 2));
        l.add(make("long_horizon", "ロングホライズン", "ホライズン系", "ステイヤーの名馬。長距離のスタミナを伝える。", 550,
                new Stats(740, 960, 700, 720, 600), apt(Apt.A, Apt.D, Apt.F, Apt.C, Apt.A, Apt.S, Apt.D, Apt.B, Apt.A, Apt.A), new String[]{"long_kick", "second_wind"}, 13, 3));
        l.add(make("star_dancer", "スターダンサー", "ダンサー系", "切れる末脚で差し切った天才肌。", 700,
                new Stats(900, 700, 740, 780, 720), apt(Apt.A, Apt.D, Apt.B, Apt.S, Apt.A, Apt.C, Apt.F, Apt.C, Apt.S, Apt.A), new String[]{"kick_plus", "calm_mind"}, 15, 5));
        l.add(make("iron_will", "アイアンウィル", "ウィル系", "どんな馬場でも走る不屈の名馬。入門向けの種牡馬。", 250,
                new Stats(700, 700, 720, 640, 640), apt(Apt.B, Apt.B, Apt.C, Apt.B, Apt.B, Apt.C, Apt.C, Apt.B, Apt.B, Apt.C), new String[]{"steady"}, 8, 1));
        // 気性・成長型(個性づけ)
        Temper[] tp = {Temper.NORMAL, Temper.FIERCE, Temper.FIERCE, Temper.CALM, Temper.NORMAL, Temper.CALM};
        Growth[] gr = {Growth.NORMAL, Growth.EARLY, Growth.SEMI_EARLY, Growth.LATE, Growth.SEMI_LATE, Growth.NORMAL};
        for (int i = 0; i < l.size(); i++) { l.get(i).temper = tp[i]; l.get(i).growth = gr[i]; }
        return l;
    }

    private static StallionDef make(String id, String name, String line, String desc, long fee, Stats pot, Aptitudes apt, String[] skills, int wins, int g1) {
        StallionDef s = new StallionDef();
        s.id = id; s.name = name; s.lineage = line; s.description = desc; s.fee = fee * Money.K; s.potential = pot; s.apt = apt;
        for (String k : skills) s.skills.add(k);
        s.wins = wins; s.g1Wins = g1;
        return s;
    }
}
