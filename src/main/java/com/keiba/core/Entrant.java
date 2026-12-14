package com.keiba.core;

import java.util.ArrayList;
import java.util.List;

/** レースに出走する1頭のスナップショット(レース開始時点の能力)。シミュレーションの入力。 */
public final class Entrant {
    public String id;
    public String name;
    public Stats stats = new Stats(500, 500, 500, 500, 500);
    public Aptitudes apt = new Aptitudes();
    /** このレースで選んだ脚質 */
    public Enums.Style style = Enums.Style.SENKO;
    /** 習得スキルID(固有スキル含む) */
    public List<String> skills = new ArrayList<>();
    /** プレイヤー馬なら true(COM馬より少し有利) */
    public boolean player;
    /** 馬番(1〜) */
    public int number;
    /** 枠(1〜) */
    public int gate;
    /** 騎手の腕前 0〜1 */
    public double jockey = 0.5;
    /** 調子 -2(絶不調)〜+2(絶好調) */
    public int condition = 0;
    /** 気性(かかり率に効く) */
    public Enums.Temper temper = Enums.Temper.NORMAL;
    public String jockeyName = "";
    public String ownerName = "";
    /** 異名(地下競馬のダミー馬などに付く呼び名。なければ空)。 */
    public String nick = "";
    /** 見た目(地下のダミー馬。{@link DummyLook} の文字列。なければ空)。 */
    public String look = "";
    /** 地下から地上のレースに侵略してきた馬(馬券の対象外。いちばん後ろの馬番)。 */
    public boolean invader;
    /** 勝負服などの表示色(RGB) */
    public int silks = 0xFFFFFF;
    /** 勝負服の柄(null なら silks の無地)。 */
    public Livery.Silks silkDesign;
    /** メンコ(null/NONE なら着けない)。 */
    public Livery.Menko menko;
    /** 勝負服の持ち主(プレイヤーのUUID)。勝負服の登録を引くのに使う。 */
    public String silkOwner = "";
    /** 主戦騎手(プレイヤーのジョブ)の腕: {仕掛け, 折り合い, 位置取り, ゲート, 終いの伸び} 各0〜1。騎手がいなければ null(走りは従来のまま) */
    public double[] jfx;

    /** 画面や描画が使う勝負服。柄の指定が無ければ、色だけの無地。 */
    public Livery.Silks silksOrPlain() {
        if (silkDesign != null) return silkDesign;
        Livery.Silks s = new Livery.Silks(); s.body = silks; s.sleeve = silks; s.cap = silks; return s;
    }

    /** 画面・通信用の勝負服コード(柄つき)。 */
    public String silkCode() { return silksOrPlain().code(); }
    /** メンコのコード。着けていなければ空。 */
    public String menkoCode() { return menko != null && menko.present() ? menko.code() : ""; }

    public Entrant copy() {
        Entrant e = new Entrant();
        e.id = id; e.name = name; e.stats = stats.copy(); e.apt = apt.copy(); e.style = style;
        e.skills = new ArrayList<>(skills); e.player = player; e.number = number; e.gate = gate;
        e.jockey = jockey; e.condition = condition; e.temper = temper; e.jockeyName = jockeyName; e.ownerName = ownerName; e.nick = nick; e.look = look; e.invader = invader; e.silks = silks;
        e.silkDesign = silkDesign == null ? null : silkDesign.copy(); e.menko = menko == null ? null : menko.copy(); e.silkOwner = silkOwner;
        e.jfx = jfx == null ? null : jfx.clone();
        return e;
    }

    public java.util.Map<String, Object> toMap() {
        return Json.map("id", id, "name", name, "stats", stats.toMap(), "apt", apt.toMap(), "style", style.name(),
                "skills", new ArrayList<Object>(skills), "player", player, "number", number, "gate", gate,
                "jockey", jockey, "condition", condition, "temper", temper.name(), "jockeyName", jockeyName, "ownerName", ownerName, "nick", nick, "look", look == null ? "" : look, "invader", invader, "silks", silks,
                "silkDesign", silkDesign == null ? null : silkDesign.toMap(), "menko", menko == null ? null : menko.toMap(), "silkOwner", silkOwner,
                "jfx", jfx == null ? null : jfxList());
    }

    private java.util.List<Object> jfxList() { java.util.List<Object> l = new ArrayList<>(); for (double v : jfx) l.add(v); return l; }

    public static Entrant fromMap(java.util.Map<String, Object> m) {
        Entrant e = new Entrant();
        e.id = Json.str(m, "id", null); e.name = Json.str(m, "name", "?");
        e.stats = Stats.fromMap(Json.obj(m, "stats")); e.apt = Aptitudes.fromMap(Json.obj(m, "apt"));
        e.style = Json.en(m, "style", Enums.Style.class, Enums.Style.SENKO);
        for (Object o : Json.list(m, "skills")) e.skills.add(o.toString());
        e.player = Json.b(m, "player", false); e.number = Json.i(m, "number", 0); e.gate = Json.i(m, "gate", 0);
        e.jockey = Json.d(m, "jockey", 0.5); e.condition = Json.i(m, "condition", 0);
        e.temper = Json.en(m, "temper", Enums.Temper.class, Enums.Temper.NORMAL);
        e.jockeyName = Json.str(m, "jockeyName", ""); e.ownerName = Json.str(m, "ownerName", ""); e.nick = Json.str(m, "nick", ""); e.look = Json.str(m, "look", ""); e.invader = Json.b(m, "invader", false); e.silks = Json.i(m, "silks", 0xFFFFFF);
        if (m.get("silkDesign") instanceof java.util.Map) e.silkDesign = Livery.Silks.fromMap(Json.obj(m, "silkDesign"));
        if (m.get("menko") instanceof java.util.Map) e.menko = Livery.Menko.fromMap(Json.obj(m, "menko"));
        e.silkOwner = Json.str(m, "silkOwner", "");
        java.util.List<Object> jf = Json.list(m, "jfx");
        if (jf.size() == 5) { e.jfx = new double[5]; for (int i = 0; i < 5; i++) e.jfx[i] = ((Number) jf.get(i)).doubleValue(); }
        return e;
    }
}
