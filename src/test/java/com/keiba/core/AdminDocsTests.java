package com.keiba.core;

import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/** 管理ページのドキュメントが、実在するコマンド・管理タブと食い違っていないかの検証。 */
public class AdminDocsTests {
    static int pass, fail;
    static final String ROOT = System.getProperty("keiba.src", Files.exists(Path.of("src/main")) ? "." : "/home/claude/keiba-mod");
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    @SuppressWarnings("unchecked")
    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        GameData data = new GameData(new JsonFileStore(Files.createTempDirectory("keiba-docs")));
        data.load();
        Map<String, Object> doc = AdminDocs.build(data);
        List<Object> secs = (List<Object>) doc.get("sections");
        Set<String> ids = new HashSet<>();
        for (Object s : secs) ids.add(String.valueOf(((Map<String, Object>) s).get("id")));
        for (String need : new String[]{"overview", "start", "player-cmds", "admin-cmds", "tabs", "races", "dummies", "settings", "backup", "trouble", "abuse", "feeds"})
            check(ids.contains(need), "節がある: " + need);
        check(secs.size() >= 10, "節の数");
        for (Object s : secs) {
            Map<String, Object> sm = (Map<String, Object>) s;
            check(!String.valueOf(sm.get("title")).isBlank() && !((List<Object>) sm.get("blocks")).isEmpty(), "題名とブロックがある: " + sm.get("id"));
        }
        // data なしでも作れる
        check(AdminDocs.build(null).get("sections") != null, "data が null でも作れる");

        // 1) 書かれたコマンドは、実際のコマンド定義にある
        String src = Files.readString(Path.of(ROOT, "src/main/java/com/keiba/mc/cmd/KeibaCommands.java"))
                + Files.readString(Path.of(ROOT, "src/main/java/com/keiba/mc/cmd/SaleCommands.java"))
                + Files.readString(Path.of(ROOT, "src/main/java/com/keiba/mc/cmd/BabelCommands.java"));
        Set<String> literals = new HashSet<>();
        Matcher m = Pattern.compile("literal\\(\"([a-z_]+)\"\\)").matcher(src);
        while (m.find()) literals.add(m.group(1));
        List<String> cmds = AdminDocs.allCommands(secs);
        check(cmds.size() >= 50, "コマンドの数 " + cmds.size());
        Set<String> documented = new HashSet<>();
        for (String c : cmds) {
            String[] tk = c.trim().split("\\s+");
            check(tk[0].equals("/keiba") || tk[0].equals("/keiba_ui"), "コマンドの書き出し " + c);
            if (tk[0].equals("/keiba_ui")) {
                continue;
            }
            for (int i = 1; i < tk.length; i++) {
                if (tk[i].startsWith("<") || tk[i].startsWith("[")) break;
                for (String w : tk[i].split("\\|")) { documented.add(w); check(literals.contains(w), "実在するコマンド語: " + c + " の「" + w + "」"); }
            }
        }
        // 2) 実在するコマンド語は、どこかに書かれている(書き忘れ防止)
        Set<String> skip = new HashSet<>(List.of("keiba"));
        for (String l : literals) if (!skip.contains(l)) check(documented.contains(l) || AdminDocs.plainText(doc).contains(l), "ドキュメントにある語: " + l);

        // 3) 管理タブ(app.js の TABS)と説明が一対一
        String js = Files.readString(Path.of(ROOT, "src/main/resources/web/app.js"));
        Matcher tm = Pattern.compile("const TABS = \\[(.*?)\\];", Pattern.DOTALL).matcher(js);
        check(tm.find(), "TABS が読める");
        Set<String> tabs = new LinkedHashSet<>();
        Matcher km = Pattern.compile("\\['([a-z]+)',").matcher(tm.group(1));
        while (km.find()) tabs.add(km.group(1));
        Set<String> guided = new LinkedHashSet<>();
        for (String[] t : AdminDocs.TAB_GUIDE) guided.add(t[0]);
        check(tabs.equals(guided), "管理タブと説明が一致 tabs=" + tabs + " guide=" + guided);
        check(AdminDocs.TAB_GUIDE.length == guided.size(), "タブの説明に重複なし");

        // 4) 実データの三冠が載る
        String text = AdminDocs.plainText(doc);
        check(text.contains("牝馬三冠") && text.contains("地方三冠"), "標準の三冠が載っている");
        check(text.contains("dummy.enabled") && text.contains("dummy.seedPerClass"), "ダミー馬の設定キーが載っている");
        check(text.contains("勝負服") && text.contains("メンコ") && text.contains("/keiba ui livery"), "勝負服の説明が載っている");
        check(text.contains("年を取りません"), "ダミー馬が年を取らないことが載っている");
        for (String key : new String[]{"dummy.enabled", "dummy.seedPerClass", "dummy.levelRatio", "dummy.levelSpread"})
            check(TradeSettings.def(key) != null, "設定キーが実在: " + key);

        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
