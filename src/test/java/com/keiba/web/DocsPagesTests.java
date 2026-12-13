package com.keiba.web;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/** 画像つきドキュメント(web/docs)の整合: 3つのページがあり、参照する画像が全部ある。各ページからの入口がある。 */
public class DocsPagesTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    static byte[] res(String p) throws Exception {
        try (InputStream in = DocsPagesTests.class.getResourceAsStream("/web" + p)) { return in == null ? null : in.readAllBytes(); }
    }
    static String text(String p) throws Exception { byte[] b = res(p); return b == null ? null : new String(b, StandardCharsets.UTF_8); }

    public static void main(String[] args) throws Exception {
        String[][] docs = {{"admin", "管理ドキュメント", "26"}, {"my", "マイページドキュメント", "10"}, {"viewer", "視聴者ページドキュメント", "5"}};
        for (String[] d : docs) {
            String h = text("/docs/" + d[0] + ".html");
            check(h != null, d[0] + ".html がある");
            if (h == null) continue;
            check(h.contains("<title>" + d[1] + "</title>"), d[0] + " のタイトルは " + d[1]);
            Matcher m = Pattern.compile("src=\"(img/[A-Za-z0-9_]+\\.jpg)\"").matcher(h);
            int n = 0; boolean all = true; boolean jpeg = true;
            while (m.find()) {
                n++;
                byte[] b = res("/docs/" + m.group(1));
                if (b == null || b.length < 5000) all = false;
                else if ((b[0] & 0xff) != 0xFF || (b[1] & 0xff) != 0xD8) jpeg = false;
            }
            check(n >= Integer.parseInt(d[2]) && all && jpeg, d[0] + ": 画像 " + n + " 枚(" + d[2] + "枚以上)が全部ある・JPEG");
            int callouts = 0; Matcher c = Pattern.compile("<span class=\"n\">").matcher(h); while (c.find()) callouts++;
            check(callouts >= n * 2, d[0] + ": 番号つきの説明が十分ある(" + callouts + ")");
            check(h.contains("class=\"others\"") && h.contains("管理ドキュメント") && h.contains("マイページドキュメント") && h.contains("視聴者ページドキュメント"), d[0] + ": 3つのドキュメントへのリンク");
        }
        check(text("/docs/index.html") != null && text("/docs/docs.css") != null && text("/docs/docs.js") != null, "目次ページ・CSS・JS");

        // 各ページからの入口
        check(text("/trade-admin.js").contains("/docs/admin.html") && text("/trade-admin.js").contains("'管理ドキュメント'"), "管理ページ: 管理ドキュメント");
        check(text("/app.js").contains("'管理ドキュメント'"), "管理ページ: タブの名前");
        check(text("/my/my.js").contains("/docs/my.html") && text("/my/my.js").contains("マイページドキュメント"), "マイページ: マイページドキュメント");
        check(text("/app/docs-link.js").contains("/docs/viewer.html") && text("/app/index.html").contains("docs-link.js"), "視聴者ページ: 視聴者ページドキュメント");

        // サーバーが画像を image/jpeg で配信できる(WebAdmin の静的配信)
        String src = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(System.getProperty("keiba.src", ".") + "/src/main/java/com/keiba/web/WebAdmin.java")), StandardCharsets.UTF_8);
        check(src.contains("image/jpeg") && src.contains("image/png"), "WebAdminが jpg/png を配信できる");

        System.out.println("passed " + pass + ", failed " + fail);
        if (fail > 0) System.exit(1);
    }
}
