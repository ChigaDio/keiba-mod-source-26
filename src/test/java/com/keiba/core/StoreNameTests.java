package com.keiba.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** 日本語のIDをファイル名に使っても、LANG が C のサーバーで保存できる(ファイル名は ASCII だけ)。 */
public class StoreNameTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("keiba-name");
        JsonFileStore st = new JsonFileStore(dir);
        st.put("viewers", "viewer:デモ視聴者", "{\"a\":1}");
        st.put("viewers", "viewer:abc", "{\"a\":2}");
        boolean ascii = true;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir.resolve("viewers"))) {
            for (Path p : ds) for (char c : p.getFileName().toString().toCharArray()) if (c > 127) ascii = false;
        }
        check(ascii, "ファイル名はASCIIだけ");
        JsonFileStore st2 = new JsonFileStore(dir);
        check("{\"a\":1}".equals(st2.get("viewers", "viewer:デモ視聴者")) && "{\"a\":2}".equals(st2.get("viewers", "viewer:abc")), "再読み込みで日本語のIDが戻る");
        check(st2.ids("viewers").contains("viewer:デモ視聴者"), "idsに日本語のIDが出る");

        // 以前の版のファイル(日本語のままの名前)があれば読め、保存し直すと新しい名前だけになる
        Path legacy = null;
        boolean canLegacy = true;
        try { legacy = dir.resolve("viewers").resolve("viewer%003aテスト.json"); Files.write(legacy, "{\"a\":9}".getBytes(StandardCharsets.UTF_8)); } catch (Exception e) { canLegacy = false; }
        if (canLegacy) {
            JsonFileStore st3 = new JsonFileStore(dir);
            check("{\"a\":9}".equals(st3.get("viewers", "viewer:テスト")), "古い名前のファイルも読める");
            st3.put("viewers", "viewer:テスト", "{\"a\":10}");
            check(!Files.exists(legacy), "保存し直すと古い名前のファイルは消える");
            check("{\"a\":10}".equals(new JsonFileStore(dir).get("viewers", "viewer:テスト")), "保存し直した値が読める");
            st3.delete("viewers", "viewer:テスト");
            check(new JsonFileStore(dir).get("viewers", "viewer:テスト") == null, "削除で消える");
        }
        System.out.println("passed " + pass + ", failed " + fail + (canLegacy ? "" : " (旧名の確認は、この環境のファイル名が日本語に対応していないため省略)"));
        if (fail > 0) System.exit(1);
    }
}
