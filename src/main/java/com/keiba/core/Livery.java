package com.keiba.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 勝負服(馬主の服の柄)・メンコ(馬の覆面)・ゼッケン(鞍の布)の見た目のデータ。
 * 勝負服は馬主ごとに1つ、メンコは馬ごとに1つ。ゼッケンの色は枠番で決まる(JRAと同じ配色)。
 * 描画(マイクラのテクスチャ・マイページのプレビュー)は、どちらも {@link #accent} の判定を同じ式で使う。
 */
public final class Livery {
    private Livery() {}

    // ---------------------------------------------------------------- 柄
    public enum Pattern {
        SOLID("無地"), VSTRIPE("縦縞"), HSTRIPE("横縞"), SASH("襷(たすき)"), BELT("袈裟掛け"), DIAMOND("菱形"), CHECK("市松"),
        POLKA("水玉"), STAR("星散らし"), CROSS("十字"), HALVED("縦半分"), CHEVRON("山形");
        public final String label;
        Pattern(String l) { label = l; }
    }

    public enum SleevePattern {
        SOLID("無地"), STRIPE("縞"), HOOPS("段"), CHECK("市松");
        public final String label;
        SleevePattern(String l) { label = l; }
    }

    public enum CapPattern {
        SOLID("無地"), STRIPE("縞"), DOT("水玉"), HALVED("半分");
        public final String label;
        CapPattern(String l) { label = l; }
    }

    /** メンコ。NONE は着けない。 */
    public enum MenkoPattern {
        NONE("なし"), SOLID("無地"), STRIPE("縞"), DOT("水玉"), CHECK("市松");
        public final String label;
        MenkoPattern(String l) { label = l; }
    }

    /** 基本の色(選びやすい見本)。画面の色見本・自動生成に使う。 */
    public static final int[] PALETTE = {
        0xC62828, 0xE53935, 0xEF6C00, 0xF9A825, 0xFDD835, 0x9E9D24, 0x2E7D32, 0x43A047, 0x00838F, 0x1E88E5,
        0x1565C0, 0x283593, 0x6A1B9A, 0xAD1457, 0xF48FB1, 0x5D4037, 0x37474F, 0x111111, 0x9E9E9E, 0xFFFFFF};

    private static int rgb(int c) { return c & 0xFFFFFF; }

    private static <E extends Enum<E>> E en(Class<E> c, Object v, E def) {
        if (v == null) return def;
        try { return Enum.valueOf(c, v.toString()); } catch (IllegalArgumentException e) { return def; }
    }

    // ---------------------------------------------------------------- 勝負服
    public static final class Silks {
        public int body = 0xC62828, pattern2 = 0xFFFFFF;
        public Pattern pattern = Pattern.SOLID;
        public int sleeve = 0xC62828, sleeve2 = 0xFFFFFF;
        public SleevePattern sleevePattern = SleevePattern.SOLID;
        public int cap = 0xC62828, cap2 = 0xFFFFFF;
        public CapPattern capPattern = CapPattern.SOLID;

        /** 一覧の小さな色見本などに使う代表色(胴の色)。 */
        public int primary() { return body; }

        public Silks copy() {
            Silks s = new Silks();
            s.body = body; s.pattern2 = pattern2; s.pattern = pattern; s.sleeve = sleeve; s.sleeve2 = sleeve2; s.sleevePattern = sleevePattern;
            s.cap = cap; s.cap2 = cap2; s.capPattern = capPattern;
            return s;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("body", body); m.put("pattern", pattern.name()); m.put("pattern2", pattern2);
            m.put("sleeve", sleeve); m.put("sleevePattern", sleevePattern.name()); m.put("sleeve2", sleeve2);
            m.put("cap", cap); m.put("capPattern", capPattern.name()); m.put("cap2", cap2);
            return m;
        }

        /** 入力は信用しない: 色は24bitに丸め、柄は知らない名前なら無地にする。 */
        public static Silks fromMap(Map<String, Object> m) {
            Silks s = new Silks();
            if (m == null) return s;
            s.body = rgb(Json.i(m, "body", s.body)); s.pattern2 = rgb(Json.i(m, "pattern2", s.pattern2));
            s.pattern = en(Pattern.class, m.get("pattern"), Pattern.SOLID);
            s.sleeve = rgb(Json.i(m, "sleeve", s.body)); s.sleeve2 = rgb(Json.i(m, "sleeve2", s.sleeve2));
            s.sleevePattern = en(SleevePattern.class, m.get("sleevePattern"), SleevePattern.SOLID);
            s.cap = rgb(Json.i(m, "cap", s.body)); s.cap2 = rgb(Json.i(m, "cap2", s.cap2));
            s.capPattern = en(CapPattern.class, m.get("capPattern"), CapPattern.SOLID);
            return s;
        }

        /** 画面・通信用の短い文字列(ピクセル描画側が分解する)。 */
        public String code() {
            return String.format("%06X:%d:%06X:%06X:%d:%06X:%06X:%d:%06X", body, pattern.ordinal(), pattern2, sleeve, sleevePattern.ordinal(), sleeve2, cap, capPattern.ordinal(), cap2);
        }

        public static Silks fromCode(String code) {
            Silks s = new Silks();
            if (code == null) return s;
            String[] p = code.split(":");
            if (p.length < 9) return s;
            try {
                s.body = rgb(Integer.parseInt(p[0], 16)); s.pattern = byOrdinal(Pattern.values(), p[1], Pattern.SOLID); s.pattern2 = rgb(Integer.parseInt(p[2], 16));
                s.sleeve = rgb(Integer.parseInt(p[3], 16)); s.sleevePattern = byOrdinal(SleevePattern.values(), p[4], SleevePattern.SOLID); s.sleeve2 = rgb(Integer.parseInt(p[5], 16));
                s.cap = rgb(Integer.parseInt(p[6], 16)); s.capPattern = byOrdinal(CapPattern.values(), p[7], CapPattern.SOLID); s.cap2 = rgb(Integer.parseInt(p[8], 16));
            } catch (NumberFormatException e) { return new Silks(); }
            return s;
        }

        /** 胴(x,y は 0..w-1, 0..h-1)の色。 */
        public int bodyAt(int x, int y, int w, int h) { return accent(pattern, x, y, w, h) ? pattern2 : body; }
        /** 袖の色。x は袖の幅方向、y は肩(0)から手首(h-1)。 */
        public int sleeveAt(int x, int y, int w, int h) { return sleeveAccent(sleevePattern, x, y, w, h) ? sleeve2 : sleeve; }
        /** 帽子の色。 */
        public int capAt(int x, int y, int w, int h) { return capAccent(capPattern, x, y, w, h) ? cap2 : cap; }
    }

    // ---------------------------------------------------------------- メンコ
    public static final class Menko {
        public MenkoPattern pattern = MenkoPattern.NONE;
        public int color = 0xFFFFFF, accent = 0x1565C0;

        public boolean present() { return pattern != MenkoPattern.NONE; }
        public Menko copy() { Menko m = new Menko(); m.pattern = pattern; m.color = color; m.accent = accent; return m; }

        public Map<String, Object> toMap() { return Json.map("pattern", pattern.name(), "color", color, "accent", accent); }

        public static Menko fromMap(Map<String, Object> m) {
            Menko k = new Menko();
            if (m == null) return k;
            k.pattern = en(MenkoPattern.class, m.get("pattern"), MenkoPattern.NONE);
            k.color = rgb(Json.i(m, "color", k.color)); k.accent = rgb(Json.i(m, "accent", k.accent));
            return k;
        }

        public String code() { return pattern.ordinal() + ":" + String.format("%06X:%06X", color, accent); }

        public static Menko fromCode(String code) {
            Menko k = new Menko();
            if (code == null || code.isEmpty()) return k;
            String[] p = code.split(":");
            if (p.length < 3) return k;
            try { k.pattern = byOrdinal(MenkoPattern.values(), p[0], MenkoPattern.NONE); k.color = rgb(Integer.parseInt(p[1], 16)); k.accent = rgb(Integer.parseInt(p[2], 16)); }
            catch (NumberFormatException e) { return new Menko(); }
            return k;
        }

        public int colorAt(int x, int y, int w, int h) { return menkoAccent(pattern, x, y, w, h) ? accent : color; }
    }

    private static <E> E byOrdinal(E[] all, String s, E def) {
        try { int i = Integer.parseInt(s.trim()); return i >= 0 && i < all.length ? all[i] : def; } catch (NumberFormatException e) { return def; }
    }

    // ---------------------------------------------------------------- ゼッケン(鞍の布)
    /** 枠番の色。1白 2黒 3赤 4青 5黄 6緑 7橙 8桃(JRAの配色)。9枠以上は1枠から繰り返す。 */
    private static final int[] CLOTH = {0xFFFFFF, 0x111111, 0xE53935, 0x1E88E5, 0xFDD835, 0x43A047, 0xFB8C00, 0xF48FB1};

    public static final class SaddleCloth {
        private SaddleCloth() {}
        public static int color(int gate) { return CLOTH[Math.floorMod(Math.max(1, gate) - 1, CLOTH.length)]; }
        /** 数字の色(地が明るいときは黒、暗いときは白)。 */
        public static int numberColor(int gate) { return luminance(color(gate)) > 150 ? 0x111111 : 0xFFFFFF; }
        public static String colorName(int gate) { return new String[]{"白", "黒", "赤", "青", "黄", "緑", "橙", "桃"}[Math.floorMod(Math.max(1, gate) - 1, CLOTH.length)]; }
    }

    public static int luminance(int c) { return (int) (0.299 * ((c >> 16) & 255) + 0.587 * ((c >> 8) & 255) + 0.114 * (c & 255)); }

    // ---------------------------------------------------------------- 柄の判定(描画の共通部品)
    /** 胴の柄: (x,y) が差し色なら true。w,h は描く面の大きさ。 */
    public static boolean accent(Pattern p, int x, int y, int w, int h) {
        double fx = (x + 0.5) / w, fy = (y + 0.5) / h;
        switch (p) {
            case VSTRIPE: return ((int) Math.floor(fx * 6)) % 2 == 1;
            case HSTRIPE: return ((int) Math.floor(fy * 6)) % 2 == 1;
            case SASH: return Math.abs((fx + fy) - 1.0) < 0.16;
            case BELT: return Math.abs(fx - fy) < 0.16;
            case DIAMOND: return Math.abs(fx - 0.5) + Math.abs(fy - 0.5) < 0.32;
            case CHECK: return (((int) Math.floor(fx * 4)) + ((int) Math.floor(fy * 4))) % 2 == 0;
            case POLKA: {
                double cx = (Math.floor(fx * 3) + 0.5) / 3.0, cy = (Math.floor(fy * 3) + 0.5) / 3.0;
                return Math.hypot(fx - cx, fy - cy) < 0.12;
            }
            case STAR: {
                double cx = (Math.floor(fx * 3) + 0.5) / 3.0, cy = (Math.floor(fy * 3) + 0.5) / 3.0;
                double dx = Math.abs(fx - cx), dy = Math.abs(fy - cy);
                return (dx < 0.035 && dy < 0.13) || (dy < 0.035 && dx < 0.13) || (dx + dy < 0.10);
            }
            case CROSS: return Math.abs(fx - 0.5) < 0.12 || Math.abs(fy - 0.45) < 0.12;
            case HALVED: return fx >= 0.5;
            case CHEVRON: return ((int) Math.floor((fy + Math.abs(fx - 0.5) * 0.9) * 4)) % 2 == 1;
            default: return false;
        }
    }

    public static boolean sleeveAccent(SleevePattern p, int x, int y, int w, int h) {
        double fx = (x + 0.5) / w, fy = (y + 0.5) / h;
        switch (p) {
            case STRIPE: return ((int) Math.floor(fx * 4)) % 2 == 1;
            case HOOPS: return ((int) Math.floor(fy * 4)) % 2 == 1;
            case CHECK: return (((int) Math.floor(fx * 2)) + ((int) Math.floor(fy * 4))) % 2 == 0;
            default: return false;
        }
    }

    public static boolean capAccent(CapPattern p, int x, int y, int w, int h) {
        double fx = (x + 0.5) / w, fy = (y + 0.5) / h;
        switch (p) {
            case STRIPE: return ((int) Math.floor(fx * 4)) % 2 == 1;
            case DOT: return ((int) Math.floor(fx * 4) + (int) Math.floor(fy * 4)) % 2 == 0 && Math.hypot((fx * 4) % 1 - 0.5, (fy * 4) % 1 - 0.5) < 0.35;
            case HALVED: return fx >= 0.5;
            default: return false;
        }
    }

    public static boolean menkoAccent(MenkoPattern p, int x, int y, int w, int h) {
        double fx = (x + 0.5) / w, fy = (y + 0.5) / h;
        switch (p) {
            case STRIPE: return ((int) Math.floor(fy * 4)) % 2 == 1;
            case DOT: return Math.hypot((fx * 3) % 1 - 0.5, (fy * 3) % 1 - 0.5) < 0.28;
            case CHECK: return (((int) Math.floor(fx * 4)) + ((int) Math.floor(fy * 4))) % 2 == 0;
            default: return false;
        }
    }

    // ---------------------------------------------------------------- 自動生成
    /** 名前から決まる(毎回同じ)勝負服。登録していない馬主・COM馬・CPU馬主が使う。乱数列には触れない。 */
    public static Silks auto(String key, int base) {
        long h = 1125899906842597L;
        String k = key == null ? "" : key;
        for (int i = 0; i < k.length(); i++) h = 31 * h + k.charAt(i);
        Rng r = new Rng(h ^ 0x51C5L);
        Silks s = new Silks();
        s.body = base != 0 ? rgb(base) : PALETTE[r.nextInt(PALETTE.length)];
        do { s.pattern2 = PALETTE[r.nextInt(PALETTE.length)]; } while (contrast(s.body, s.pattern2) < 90);
        Pattern[] ps = Pattern.values();
        s.pattern = r.chance(0.18) ? Pattern.SOLID : ps[1 + r.nextInt(ps.length - 1)];
        s.sleeve = r.chance(0.5) ? s.body : s.pattern2;
        do { s.sleeve2 = PALETTE[r.nextInt(PALETTE.length)]; } while (contrast(s.sleeve, s.sleeve2) < 90);
        SleevePattern[] sp = SleevePattern.values();
        s.sleevePattern = sp[r.nextInt(sp.length)];
        s.cap = r.chance(0.6) ? s.body : s.pattern2;
        do { s.cap2 = PALETTE[r.nextInt(PALETTE.length)]; } while (contrast(s.cap, s.cap2) < 90);
        CapPattern[] cp = CapPattern.values();
        s.capPattern = cp[r.nextInt(cp.length)];
        return s;
    }

    private static int contrast(int a, int b) { return Math.abs(luminance(a) - luminance(b)); }

    /** 編集画面に渡す、現在の勝負服(登録が無ければ自動の柄)・持ち馬のメンコ・ゼッケン・選択肢。 */
    public static Map<String, Object> screen(GameData data, String uuid, String ownerName) {
        Silks reg = data.silksOf(uuid);
        Silks cur = reg != null ? reg : auto(ownerName == null || ownerName.isEmpty() ? uuid : ownerName, 0);
        List<Object> horses = new ArrayList<>();
        for (Horse h : data.horsesOf(uuid)) {
            if (h.deceased) continue;
            horses.add(Json.map("id", h.id, "name", h.name, "menko", h.menko.toMap(), "menkoCode", h.menko.code(), "coat", h.coat == null ? 0x7A4A2B : h.coat.bodyColor()));
        }
        List<Object> cloth = new ArrayList<>();
        for (int g = 1; g <= 8; g++) cloth.add(Json.map("gate", g, "color", SaddleCloth.color(g), "text", SaddleCloth.numberColor(g), "name", SaddleCloth.colorName(g)));
        return Json.map("registered", reg != null, "silks", cur.toMap(), "silkCode", cur.code(), "horses", horses, "cloth", cloth, "options", options());
    }

    /** 選択肢の一覧(画面に渡す)。 */
    public static Map<String, Object> options() {
        List<Object> pal = new ArrayList<>();
        for (int c : PALETTE) pal.add(c);
        return Json.map("palette", pal,
                "patterns", labels(Pattern.values()), "sleevePatterns", labels(SleevePattern.values()),
                "capPatterns", labels(CapPattern.values()), "menkoPatterns", labels(MenkoPattern.values()));
    }

    private static List<Object> labels(Enum<?>[] vs) {
        List<Object> out = new ArrayList<>();
        for (Enum<?> e : vs) {
            String label = e instanceof Pattern ? ((Pattern) e).label : e instanceof SleevePattern ? ((SleevePattern) e).label : e instanceof CapPattern ? ((CapPattern) e).label : ((MenkoPattern) e).label;
            out.add(Json.map("id", e.name(), "index", e.ordinal(), "label", label));
        }
        return out;
    }
}
