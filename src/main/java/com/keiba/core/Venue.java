package com.keiba.core;

import com.keiba.core.Enums.Surface;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** 競馬場。コース(芝/ダート)・開催ローテーション・生成した施設の位置を持つ。 */
public final class Venue {
    public String id, name;
    public RaceDef.VenueType type = RaceDef.VenueType.LOCAL;
    public Map<Surface, CourseLayout> courses = new EnumMap<>(Surface.class);
    /** 開催するレースIDの順番(末尾まで行ったら先頭へ戻るループ) */
    public List<String> rotation = new ArrayList<>();
    /** 管理画面の「テンプレート名」(施設生成用) */
    public String templateId = "";
    /** ワールド上の位置(生成後)。{dim, x, y, z, rotation(0〜3)} */
    public String dimension = "minecraft:overworld";
    public int[] origin = null;
    public int rotationQuarter = 0;
    /** 施設の座標(生成時に記録)。キー: stand, paddock, stable, ticket, gate, goal, farmGate, camera など */
    public Map<String, int[]> spots = new java.util.LinkedHashMap<>();
    public boolean enabled = true;
    /** 1日(ループ)の中で、このコースを使うとき天候の傾向(雨寄り 0〜1) */
    public double rainBias = 0.2;

    /** 施設が建っていて、観客・手下が行ける状態か(位置が記録されている)。建築の途中かどうかは、ゲーム側で別に見る。 */
    public boolean isBuilt() { return origin != null && spots.containsKey("ticket") && spots.containsKey("goal"); }

    public CourseLayout course(Surface s) {
        CourseLayout c = courses.get(s);
        if (c != null) return c;
        return courses.values().iterator().next();
    }

    public boolean has(Surface s) { return courses.containsKey(s); }

    public Map<String, Object> toMap() {
        List<Object> cs = new ArrayList<>();
        for (CourseLayout c : courses.values()) cs.add(c.toMap());
        Map<String, Object> sp = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, int[]> e : spots.entrySet()) {
            List<Object> l = new ArrayList<>();
            for (int v : e.getValue()) l.add(v);
            sp.put(e.getKey(), l);
        }
        List<Object> org = new ArrayList<>();
        if (origin != null) for (int v : origin) org.add(v);
        return Json.map("id", id, "name", name, "type", type.name(), "courses", cs, "rotation", new ArrayList<Object>(rotation),
                "templateId", templateId, "dimension", dimension, "origin", org, "rotationQuarter", rotationQuarter,
                "spots", sp, "enabled", enabled, "rainBias", rainBias);
    }

    @SuppressWarnings("unchecked")
    public static Venue fromMap(Map<String, Object> m) {
        Venue v = new Venue();
        v.id = Json.str(m, "id", null); v.name = Json.str(m, "name", v.id);
        v.type = Json.en(m, "type", RaceDef.VenueType.class, RaceDef.VenueType.LOCAL);
        for (Object o : Json.list(m, "courses")) {
            CourseLayout c = CourseLayout.fromMap((Map<String, Object>) o);
            v.courses.put(c.surface, c);
        }
        for (Object o : Json.list(m, "rotation")) v.rotation.add(o.toString());
        v.templateId = Json.str(m, "templateId", ""); v.dimension = Json.str(m, "dimension", "minecraft:overworld");
        List<Object> org = Json.list(m, "origin");
        if (!org.isEmpty()) { v.origin = new int[org.size()]; for (int i = 0; i < v.origin.length; i++) v.origin[i] = ((Number) org.get(i)).intValue(); }
        v.rotationQuarter = Json.i(m, "rotationQuarter", 0);
        Map<String, Object> sp = Json.obj(m, "spots");
        for (Map.Entry<String, Object> e : sp.entrySet()) {
            List<Object> l = (List<Object>) e.getValue();
            int[] a = new int[l.size()];
            for (int i = 0; i < a.length; i++) a[i] = ((Number) l.get(i)).intValue();
            v.spots.put(e.getKey(), a);
        }
        v.enabled = Json.b(m, "enabled", true);
        v.rainBias = Json.d(m, "rainBias", 0.2);
        return v;
    }
}
