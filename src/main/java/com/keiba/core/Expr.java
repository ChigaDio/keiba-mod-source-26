package com.keiba.core;

import java.util.ArrayList;
import java.util.List;

/**
 * スキル発動条件の式。例: "phase==2 && order_rate<=50 && remain_distance<=400 && !is_blocked"
 * 値はすべて double。真偽は 0/1。演算子: == != &lt; &lt;= &gt; &gt;= && || ! ( ) と四則演算 + - * /。
 * 一度コンパイルすれば何度でも評価できる(レース中は毎フレーム評価される)。
 */
public final class Expr {

    /** 変数の値を供給するもの。 */
    public interface Env {
        double get(int varIndex);
    }

    /** 利用できる変数名。インデックスは Env#get に渡される。 */
    public static final String[] VARS = {
        "phase", "distance", "remain_distance", "distance_rate", "order", "order_rate",
        "corner", "is_last_straight", "slope", "hp_rate", "running_style", "surface",
        "weather", "ground", "is_blocked", "is_kakari", "field_size", "distance_type",
        "lane", "front_gap", "behind_gap", "is_spurt", "course_distance", "speed_rank",
        "time", "random_in_phase", "is_straight", "up_slope", "down_slope", "is_overtaking"
    };

    public static int varIndex(String name) {
        for (int i = 0; i < VARS.length; i++) if (VARS[i].equals(name)) return i;
        return -1;
    }

    private interface Node { double eval(Env e); }

    private final Node root;
    public final String source;

    private Expr(Node root, String source) {
        this.root = root;
        this.source = source;
    }

    public boolean test(Env e) {
        return root.eval(e) != 0.0;
    }

    public double eval(Env e) {
        return root.eval(e);
    }

    /** 空文字は常に真の式になる。構文エラーは IllegalArgumentException。 */
    public static Expr compile(String src) {
        if (src == null || src.trim().isEmpty()) return new Expr(e -> 1.0, "");
        Parser p = new Parser(src);
        Node n = p.parseOr();
        if (p.pos < p.toks.size()) throw new IllegalArgumentException("式の末尾が不正: " + src);
        return new Expr(n, src);
    }

    // ---------- 字句解析 ----------
    private static final class Parser {
        final List<String> toks = new ArrayList<>();
        int pos = 0;
        final String src;

        Parser(String src) {
            this.src = src;
            int i = 0;
            while (i < src.length()) {
                char c = src.charAt(i);
                if (Character.isWhitespace(c)) { i++; continue; }
                if (Character.isLetter(c) || c == '_') {
                    int st = i;
                    while (i < src.length() && (Character.isLetterOrDigit(src.charAt(i)) || src.charAt(i) == '_')) i++;
                    toks.add(src.substring(st, i));
                } else if (Character.isDigit(c) || (c == '.' && i + 1 < src.length() && Character.isDigit(src.charAt(i + 1)))) {
                    int st = i;
                    while (i < src.length() && (Character.isDigit(src.charAt(i)) || src.charAt(i) == '.')) i++;
                    toks.add(src.substring(st, i));
                } else {
                    String two = i + 1 < src.length() ? src.substring(i, i + 2) : "";
                    if (two.equals("==") || two.equals("!=") || two.equals("<=") || two.equals(">=") || two.equals("&&") || two.equals("||")) {
                        toks.add(two); i += 2;
                    } else if ("<>!()+-*/".indexOf(c) >= 0) {
                        toks.add(String.valueOf(c)); i++;
                    } else {
                        throw new IllegalArgumentException("使えない文字 '" + c + "' : " + src);
                    }
                }
            }
        }

        String peek() { return pos < toks.size() ? toks.get(pos) : null; }
        String next() { return toks.get(pos++); }

        Node parseOr() {
            Node l = parseAnd();
            while ("||".equals(peek())) {
                next();
                Node a = l, b = parseAnd();
                l = e -> (a.eval(e) != 0 || b.eval(e) != 0) ? 1 : 0;
            }
            return l;
        }

        Node parseAnd() {
            Node l = parseCmp();
            while ("&&".equals(peek())) {
                next();
                Node a = l, b = parseCmp();
                l = e -> (a.eval(e) != 0 && b.eval(e) != 0) ? 1 : 0;
            }
            return l;
        }

        Node parseCmp() {
            Node l = parseAdd();
            String t = peek();
            if (t != null && (t.equals("==") || t.equals("!=") || t.equals("<") || t.equals("<=") || t.equals(">") || t.equals(">="))) {
                next();
                Node a = l, b = parseAdd();
                switch (t) {
                    case "==": return e -> Math.abs(a.eval(e) - b.eval(e)) < 1e-9 ? 1 : 0;
                    case "!=": return e -> Math.abs(a.eval(e) - b.eval(e)) >= 1e-9 ? 1 : 0;
                    case "<": return e -> a.eval(e) < b.eval(e) ? 1 : 0;
                    case "<=": return e -> a.eval(e) <= b.eval(e) + 1e-9 ? 1 : 0;
                    case ">": return e -> a.eval(e) > b.eval(e) ? 1 : 0;
                    default: return e -> a.eval(e) >= b.eval(e) - 1e-9 ? 1 : 0;
                }
            }
            return l;
        }

        Node parseAdd() {
            Node l = parseMul();
            while ("+".equals(peek()) || "-".equals(peek())) {
                String op = next();
                Node a = l, b = parseMul();
                l = op.equals("+") ? e -> a.eval(e) + b.eval(e) : e -> a.eval(e) - b.eval(e);
            }
            return l;
        }

        Node parseMul() {
            Node l = parseUnary();
            while ("*".equals(peek()) || "/".equals(peek())) {
                String op = next();
                Node a = l, b = parseUnary();
                l = op.equals("*") ? e -> a.eval(e) * b.eval(e) : e -> { double d = b.eval(e); return d == 0 ? 0 : a.eval(e) / d; };
            }
            return l;
        }

        Node parseUnary() {
            String t = peek();
            if ("!".equals(t)) { next(); Node a = parseUnary(); return e -> a.eval(e) == 0 ? 1 : 0; }
            if ("-".equals(t)) { next(); Node a = parseUnary(); return e -> -a.eval(e); }
            return parsePrimary();
        }

        Node parsePrimary() {
            String t = peek();
            if (t == null) throw new IllegalArgumentException("式が途中で終わっています: " + src);
            next();
            if (t.equals("(")) {
                Node n = parseOr();
                if (!")".equals(peek())) throw new IllegalArgumentException("')' が必要: " + src);
                next();
                return n;
            }
            char c = t.charAt(0);
            if (Character.isDigit(c) || c == '.') {
                double v = Double.parseDouble(t);
                return e -> v;
            }
            if (Character.isLetter(c) || c == '_') {
                int idx = varIndex(t);
                if (idx < 0) {
                    // 定数名(脚質・馬場など)
                    Double k = constant(t);
                    if (k == null) throw new IllegalArgumentException("未知の変数 '" + t + "' : " + src);
                    double v = k;
                    return e -> v;
                }
                return e -> e.get(idx);
            }
            throw new IllegalArgumentException("不正なトークン '" + t + "' : " + src);
        }
    }

    /** 式の中で使える定数。例: running_style==NIGE, surface==TURF */
    private static Double constant(String n) {
        switch (n) {
            case "NIGE": return 0.0;
            case "SENKO": return 1.0;
            case "SASHI": return 2.0;
            case "OIKOMI": return 3.0;
            case "TURF": return 0.0;
            case "DIRT": return 1.0;
            case "SUNNY": return 0.0;
            case "CLOUDY": return 1.0;
            case "RAIN": return 2.0;
            case "SNOW": return 3.0;
            case "GOOD": return 0.0;
            case "YIELDING": return 1.0;
            case "SOFT": return 2.0;
            case "HEAVY": return 3.0;
            case "SPRINT": return 0.0;
            case "MILE": return 1.0;
            case "MIDDLE": return 2.0;
            case "LONG": return 3.0;
            case "true": return 1.0;
            case "false": return 0.0;
            default: return null;
        }
    }
}
