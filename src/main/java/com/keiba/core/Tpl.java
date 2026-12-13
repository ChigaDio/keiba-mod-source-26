package com.keiba.core;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文章の型(テンプレート)の小さな展開器。
 *   [あ|い|う]  … どれか1つ(空の選択肢も書ける: [今日は|])
 *   &lt;名前&gt;     … 共通の言い回しの一覧(VOCAB)からどれか1つ
 *   {slot}      … 差し込み(Articles.fill が埋める)
 * count() は、その型から作れる文章の通り数(選択肢の掛け算)。同じ文になる重なりは数えない近似だが、
 * テストでは見出しを大量に作って重複を数え、実際の種類も確かめる。
 */
public final class Tpl {
    private Tpl() {}

    private static final Pattern ALT = Pattern.compile("\\[([^\\[\\]]*)\\]|<(\\w+)>");
    static final Map<String, String[]> VOCAB = new HashMap<>();

    static void vocab(String name, String... items) { VOCAB.put(name, items); }

    private static final Pattern NESTED = Pattern.compile("\\[([^\\[\\]]*<\\w+>[^\\[\\]]*)\\]");

    /** [ ] の中に書いた &lt;言い回し&gt; を、選択肢として展開する([<x>|y] → [x1|x2|…|y])。 */
    static String flat(String t) {
        if (t.indexOf('<') < 0 || t.indexOf('[') < 0) return t;
        Matcher m = NESTED.matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            List<String> body = new ArrayList<>();
            for (String part : m.group(1).split("\\|", -1)) body.addAll(expandVocab(part));
            m.appendReplacement(sb, Matcher.quoteReplacement("[" + String.join("|", body) + "]"));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static List<String> expandVocab(String part) {
        Matcher v = Pattern.compile("<(\\w+)>").matcher(part);
        if (!v.find()) return List.of(part);
        String[] o = VOCAB.get(v.group(1));
        if (o == null) throw new IllegalStateException("言い回しの一覧がありません: " + v.group(1));
        List<String> out = new ArrayList<>();
        for (String x : o) out.addAll(expandVocab(part.substring(0, v.start()) + x + part.substring(v.end())));
        return out;
    }

    /** この型から作れる通り数。 */
    public static long count(String t) {
        t = flat(t);
        Matcher m = ALT.matcher(t);
        long c = 1;
        while (m.find()) {
            long n = m.group(1) != null ? m.group(1).split("\\|", -1).length : sizeOf(m.group(2));
            c = Math.min(Long.MAX_VALUE / 4, c * Math.max(1, n));
        }
        return c;
    }

    public static long count(String[] pool) { long c = 0; for (String t : pool) c += count(t); return c; }

    private static long sizeOf(String name) {
        String[] v = VOCAB.get(name);
        if (v == null) throw new IllegalStateException("言い回しの一覧がありません: " + name);
        return v.length;
    }

    /** 選択肢を乱数で決めて展開する(差し込み {…} はそのまま残す)。 */
    public static String render(String t, Rng rng) {
        t = flat(t);
        Matcher m = ALT.matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String pick;
            if (m.group(1) != null) { String[] o = m.group(1).split("\\|", -1); pick = o[rng.nextInt(o.length)]; }
            else { String[] o = VOCAB.get(m.group(2)); pick = o[rng.nextInt(o.length)]; }
            m.appendReplacement(sb, Matcher.quoteReplacement(pick));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** 全通りを展開する(数え上げ用。通り数が limit を超えるなら途中まで)。 */
    public static List<String> expandAll(String t, int limit) {
        t = flat(t);
        List<String> cur = new ArrayList<>(); cur.add("");
        Matcher m = ALT.matcher(t);
        int last = 0;
        while (m.find()) {
            String lit = t.substring(last, m.start());
            String[] opts = m.group(1) != null ? m.group(1).split("\\|", -1) : VOCAB.get(m.group(2));
            List<String> next = new ArrayList<>();
            outer:
            for (String c : cur) for (String o : opts) { next.add(c + lit + o); if (next.size() >= limit) break outer; }
            cur = next; last = m.end();
        }
        List<String> out = new ArrayList<>();
        for (String c : cur) out.add(c + t.substring(last));
        return out;
    }

    /** pool から、まだ使っておらず差し込みの値がそろう型を1つ選び、展開して埋める。無ければ null。 */
    public static String pick(String[] pool, Rng rng, Map<String, String> slots, Set<String> used) {
        for (int tries = 0; tries < 40; tries++) {
            String t = pool[rng.nextInt(pool.length)];
            if (used.contains(t) || !Articles.usable(t, slots)) continue;
            used.add(t);
            return Articles.fill(render(t, rng), slots);
        }
        for (String t : pool) if (!used.contains(t) && Articles.usable(t, slots)) { used.add(t); return Articles.fill(render(t, rng), slots); }
        return null;
    }

    /** 差し込みの名前一覧(型の中の {…})。 */
    public static Set<String> slotsOf(String t) {
        Set<String> s = new LinkedHashSet<>();
        Matcher m = Pattern.compile("\\{(\\w+)\\}").matcher(t);
        while (m.find()) s.add(m.group(1));
        return s;
    }
}
