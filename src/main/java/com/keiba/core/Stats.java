package com.keiba.core;

import java.util.Map;

/** 5能力。 */
public final class Stats {
    public static final int MAX = 1200;
    public int speed, stamina, power, wit, flex;

    public Stats() {}

    public Stats(int speed, int stamina, int power, int wit, int flex) {
        this.speed = speed; this.stamina = stamina; this.power = power; this.wit = wit; this.flex = flex;
    }

    public Stats copy() { return new Stats(speed, stamina, power, wit, flex); }

    public int get(int i) {
        switch (i) { case 0: return speed; case 1: return stamina; case 2: return power; case 3: return wit; default: return flex; }
    }

    public void set(int i, int v) {
        v = Math.max(1, Math.min(MAX, v));
        switch (i) { case 0: speed = v; break; case 1: stamina = v; break; case 2: power = v; break; case 3: wit = v; break; default: flex = v; }
    }

    public void add(int i, int d) { set(i, get(i) + d); }

    public int total() { return speed + stamina + power + wit + flex; }

    public static final String[] NAMES = {"スピード", "スタミナ", "パワー", "賢さ", "柔軟"};

    public Map<String, Object> toMap() {
        return Json.map("speed", speed, "stamina", stamina, "power", power, "wit", wit, "flex", flex);
    }

    public static Stats fromMap(Map<String, Object> m) {
        return new Stats(Json.i(m, "speed", 100), Json.i(m, "stamina", 100), Json.i(m, "power", 100),
                Json.i(m, "wit", 100), Json.i(m, "flex", 100));
    }
}
