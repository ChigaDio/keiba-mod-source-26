package com.keiba.core;

import com.keiba.core.Enums.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 管理画面で作れるCPU馬(特定のレースに出てくるライバルなど)。 */
public final class CpuHorseDef {
    public String id, name, description = "";
    public Stats stats = new Stats(600, 600, 600, 600, 600);
    public Aptitudes apt = new Aptitudes();
    public Style style = Style.SENKO;
    public List<String> skills = new ArrayList<>();
    public int silks = 0xCC3333;
    public String jockeyName = "";
    /** このレースにだけ出る(空なら全レース対象)。 */
    public List<String> raceIds = new ArrayList<>();
    /** 出現確率(0〜1) */
    public double chance = 1.0;
    public String nickname = "";
    public Temper temper = Temper.NORMAL;

    public Map<String, Object> toMap() {
        return Json.map("id", id, "name", name, "description", description, "stats", stats.toMap(), "apt", apt.toMap(),
                "style", style.name(), "skills", new ArrayList<Object>(skills), "silks", silks, "jockeyName", jockeyName,
                "raceIds", new ArrayList<Object>(raceIds), "chance", chance, "nickname", nickname, "temper", temper.name());
    }

    public static CpuHorseDef fromMap(Map<String, Object> m) {
        CpuHorseDef c = new CpuHorseDef();
        c.id = Json.str(m, "id", null); c.name = Json.str(m, "name", c.id); c.description = Json.str(m, "description", "");
        c.stats = Stats.fromMap(Json.obj(m, "stats")); c.apt = Aptitudes.fromMap(Json.obj(m, "apt"));
        c.style = Json.en(m, "style", Style.class, Style.SENKO);
        for (Object o : Json.list(m, "skills")) c.skills.add(o.toString());
        c.silks = Json.i(m, "silks", 0xCC3333); c.jockeyName = Json.str(m, "jockeyName", "");
        for (Object o : Json.list(m, "raceIds")) c.raceIds.add(o.toString());
        c.chance = Json.d(m, "chance", 1.0); c.nickname = Json.str(m, "nickname", ""); c.temper = Json.en(m, "temper", Temper.class, Temper.NORMAL);
        return c;
    }

    public Entrant toEntrant() {
        Entrant e = new Entrant();
        e.id = "cpu:" + id; e.name = name; e.stats = stats.copy(); e.apt = apt.copy(); e.style = style;
        e.skills = new ArrayList<>(skills); e.player = false; e.silks = silks; e.jockeyName = jockeyName; e.temper = temper;
        return e;
    }
}
