package com.keiba.core;

import java.util.*;
import java.util.Locale;

/**
 * 大型ビジョンの配置と、表示エンティティ(バニラのテキスト表示)を作る/書き換えるコマンドの文字列。
 * Minecraftに依存しない部分をここにまとめ、テストできるようにしている。
 * 座標の「右」は、観客席からビジョンを見たときの右。高さ(dy)はビジョンの壁の中心からの相対(ブロック)。
 */
public final class VisionLayout {
    private VisionLayout() {}

    /** 壁の内側の幅(ブロック)。1つの半分(左右2つに分ける)の幅は約8.6。 */
    public static final double WALL_W = 17, WALL_H = 8;

    public static final class Slot {
        public String name;                 // t=題名 s=副題 f=足元の1行 l0..l3=左の表の列 r0..r3=右の表の列
        public double off, dy, scale;       // 中心から右へ(ブロック) / 中心から上へ(ブロック) / 文字の拡大率
        public String align;                // center / left / right
        public List<String> lines = new ArrayList<>(), colors = new ArrayList<>();
    }

    private static final String HEAD = "#9FB3C8";
    private static final double[] COL = {-3.3, -0.8, 1.9, 3.3};
    private static final String[] ALIGN = {"center", "left", "right", "right"};

    /** 1行の高さ(ブロック)。拡大率1で約0.25。 */
    public static double lineH(double scale) { return 0.25 * scale; }

    public static List<Slot> layout(VisionBoard.Board b) {
        List<Slot> out = new ArrayList<>();
        out.add(one("t", 0, 3.4, 2.4, "center", b.title, "#FFFFFF"));
        out.add(one("s", 0, 2.65, 1.2, "center", b.subtitle, HEAD));
        out.add(one("f", 0, -3.4, 1.4, "center", b.footer, b.phase == VisionBoard.Phase.RESULT ? VisionBoard.GOLD : "#BFD7EA"));
        int n = b.rows.size();
        boolean two = n > 1;
        int per = n <= 1 ? 1 : (n + 1) / 2;
        double sc = per >= 8 ? 1.5 : 1.8;
        for (int half = 0; half < 2; half++) {
            double hx = half == 0 ? -4.4 : 4.4;
            for (int c = 0; c < 4; c++) {
                Slot s = new Slot();
                s.name = (half == 0 ? "l" : "r") + c; s.off = hx + COL[c]; s.dy = 0.0; s.scale = sc; s.align = ALIGN[c];
                s.lines.add(half == 1 && !two ? " " : b.headers[c].isEmpty() ? " " : b.headers[c]); s.colors.add(HEAD);
                for (int k = 0; k < per; k++) {
                    int idx = half * per + k;
                    boolean has = idx < n && (half == 0 || two);
                    s.lines.add(has ? b.rows.get(idx)[c] : " ");
                    s.colors.add(has ? b.colors.get(idx) : "#FFFFFF");
                }
                out.add(s);
            }
        }
        return out;
    }

    private static Slot one(String name, double off, double dy, double scale, String align, String text, String color) {
        Slot s = new Slot();
        s.name = name; s.off = off; s.dy = dy; s.scale = scale; s.align = align;
        s.lines.add(text == null || text.isEmpty() ? " " : text); s.colors.add(color);
        return s;
    }

    // ------------------------------------------------------------------ 向き

    /** 壁から客席へ向く向き(dx,dz)を向く、Minecraftの向き(度)。南=0・西=90・北=180・東=270。 */
    public static float yaw(int dx, int dz) {
        double y = Math.toDegrees(Math.atan2(-dx, dz));
        return (float) (y < 0 ? y + 360 : y);
    }

    /** 客席から壁を見たときの右へ向く水平ベクトル(単位)。 */
    public static int[] right(int dx, int dz) { return new int[]{dz, -dx}; }

    // ------------------------------------------------------------------ 文字列

    /** 行ごとに色を付けた文字(JSONの配列)。 */
    public static String comp(List<String> lines, List<String> colors) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"text\":").append(jstr(lines.get(i) + (i < lines.size() - 1 ? "\n" : ""))).append(",\"color\":").append(jstr(colors.get(i))).append('}');
        }
        return sb.append(']').toString();
    }

    /**
     * 行ごとに色を付けた文字(SNBTのリスト)。Minecraft 1.21.5 以降の text_display の text は、
     * JSON文字列ではなく NBT のテキストコンポーネントなので、{text:"..",color:".."} のリストをそのまま渡す
     * (JSONの文字列として渡すと、{"text":...,"color":...} が生の文字で映り、\n も改行にならない)。
     */
    public static String compSnbt(List<String> lines, List<String> colors) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append("{text:").append(sstr(lines.get(i) + (i < lines.size() - 1 ? "\n" : ""))).append(",color:").append(sstr(colors.get(i))).append('}');
        }
        return sb.append(']').toString();
    }

    /** SNBTの二重引用符の文字列。改行は \n に。 */
    public static String sstr(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                default: sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    public static String jstr(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                default: sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    /** SNBTの文字列(シングルクォート)にする。 */
    public static String snbt(String s) { return "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'"; }

    public static String safe(String id) { return id.replaceAll("[^A-Za-z0-9_]", "_"); }
    public static String tag(String venueId, String slot) { return "kv_" + safe(venueId) + "_" + slot; }
    public static String allTag(String venueId) { return "kvall_" + safe(venueId); }

    /** 表示が無ければ作る(あれば何もしない)コマンド。 */
    public static String summon(String dim, String venueId, String slot, double x, double y, double z, double scale, String align, float yaw) {
        String tg = tag(venueId, slot);
        return String.format(Locale.ROOT,
                "execute in %s unless entity %s run summon minecraft:text_display %.3f %.3f %.3f {Tags:[\"keiba_vision\",\"%s\",\"%s\"],billboard:\"fixed\",text:\"\",line_width:600,alignment:\"%s\",background:0,shadow:1b,view_range:6.0f,Rotation:[%.1ff,0.0f],"
                        + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[%.2ff,%.2ff,%.2ff]}}",
                dim, selector(venueId, slot), x, y, z, allTag(venueId), tg, align, yaw, scale, scale, scale);
    }

    public static String selector(String venueId, String slot) { return "@e[type=minecraft:text_display,tag=" + tag(venueId, slot) + ",limit=1]"; }

    /** 表示の文字を書き換えるコマンド。componentSnbt は compSnbt() の結果(NBTのまま渡す。引用符で包まない)。 */
    public static String setText(String dim, String venueId, String slot, String componentSnbt) {
        return "execute in " + dim + " run data modify entity " + selector(venueId, slot) + " text set value " + componentSnbt;
    }

    public static String killAll(String dim, String venueId) {
        return "execute in " + dim + " run kill @e[type=minecraft:text_display,tag=" + allTag(venueId) + "]";
    }
}
