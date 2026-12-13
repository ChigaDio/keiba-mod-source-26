package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * ダミー馬。レースで規定の頭数が埋まらないとき、プレイヤー馬・CPU馬主の馬・管理画面で作ったCPU馬のあとに、
 * そのレースのクラスのダミー馬から足す。クラスごとに事前に約100体ずつ作ってあり、クラスが上がるほど能力が高く、
 * 同じクラスの中では弱い方に作ってある(管理画面で追加・削除・編集できる)。
 */
public final class DummyHorse {
    /** ダミー馬のクラス。レースのグレード・新馬戦かどうかから決まる。 */
    public enum Cls {
        DEBUT("新馬", 320), MAIDEN("未勝利", 330), MINOR("マイナー", 450), LOCAL("ローカル", 580), G3("G3", 720), G2("G2", 800), G1("G1", 900), UNDERGROUND("地下", 1050);
        public final String label;
        /** そのクラスのCOM馬の標準の強さ(能力平均の目安)。レースのcomLevelの標準値に合わせてある。 */
        public final int baseLevel;
        Cls(String label, int baseLevel) { this.label = label; this.baseLevel = baseLevel; }

        public static Cls of(RaceDef d) {
            if (d.venueType == RaceDef.VenueType.UNDERGROUND) return UNDERGROUND;
            switch (d.grade) {
                case G1: return G1;
                case G2: return G2;
                case G3: return G3;
                case OPEN: case LOCAL: return LOCAL;
                case MINOR_LOCAL: case COND: return MINOR;
                default: return d.debutOnly ? DEBUT : MAIDEN;
            }
        }
        public static Cls parse(String s, Cls def) { try { return valueOf(s); } catch (Exception e) { return def; } }
    }

    public String id, name, note = "";
    /** 異名(地下競馬のダミー馬は、それぞれ専用の異名を持つ)。 */
    public String nickname = "";
    /** 見た目(地下のダミー馬。"dragon#2" など。空ならふつうの馬)。 {@link DummyLook} */
    public String look = "";
    public Cls cls = Cls.MAIDEN;
    public Stats stats = new Stats(400, 400, 400, 400, 400);
    public Aptitudes apt = new Aptitudes();
    public Style style = Style.SENKO;
    public List<String> skills = new ArrayList<>();
    public int silks = 0xCC3333;
    public String jockeyName = "";
    public Temper temper = Temper.NORMAL;

    public Map<String, Object> toMap() {
        return Json.map("id", id, "name", name, "cls", cls.name(), "stats", stats.toMap(), "apt", apt.toMap(), "style", style.name(),
                "skills", new ArrayList<Object>(skills), "silks", silks, "jockeyName", jockeyName, "temper", temper.name(), "note", note, "nickname", nickname, "look", look == null ? "" : look);
    }

    public static DummyHorse fromMap(Map<String, Object> m) {
        DummyHorse d = new DummyHorse();
        d.id = Json.str(m, "id", null); d.name = Json.str(m, "name", d.id); d.cls = Cls.parse(Json.str(m, "cls", "MAIDEN"), Cls.MAIDEN);
        d.stats = Stats.fromMap(Json.obj(m, "stats")); d.apt = Aptitudes.fromMap(Json.obj(m, "apt"));
        d.style = Json.en(m, "style", Style.class, Style.SENKO);
        for (Object o : Json.list(m, "skills")) d.skills.add(o.toString());
        d.silks = Json.i(m, "silks", 0xCC3333); d.jockeyName = Json.str(m, "jockeyName", "");
        d.temper = Json.en(m, "temper", Temper.class, Temper.NORMAL); d.note = Json.str(m, "note", ""); d.nickname = Json.str(m, "nickname", ""); d.look = Json.str(m, "look", "");
        return d;
    }

    /** 一覧用の短い形。 */
    public Map<String, Object> summary() {
        return Json.map("id", id, "name", name, "cls", cls.name(), "total", stats.total(), "nickname", nickname, "stats", stats.toMap(), "style", style.name(), "skills", skills.size(), "temper", temper.name());
    }

    /** レースに出すときの姿。strength はレースごとの強さ設定(race.comScale など)の倍率で、能力にだけ掛ける。 */
    public Entrant toEntrant(double strength, Rng rng, double jockeyLevel) {
        Entrant e = new Entrant();
        e.id = "dmy:" + id; e.look = look == null ? "" : look; e.name = name; e.nick = nickname == null ? "" : nickname; e.stats = stats.copy(); e.apt = apt.copy(); e.style = style; e.temper = temper;
        if (Math.abs(strength - 1.0) > 1e-9) for (int i = 0; i < 5; i++) e.stats.set(i, (int) Math.round(e.stats.get(i) * strength));
        e.skills = new ArrayList<>(skills); e.player = false; e.silks = silks;
        e.jockeyName = jockeyName.isEmpty() ? ComHorses.noJockeyName(rng) : jockeyName;
        e.jockey = ComHorses.jockeySkill(rng, (int) Math.round(jockeyLevel));
        e.condition = (int) Math.max(-2, Math.min(2, Math.round(rng.gaussian() * 0.9)));
        return e;
    }
}
