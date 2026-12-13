package com.keiba.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** 闇市カタログをJSONに書き出す(アイテムの絵の自動生成 tools/gen_black_items.py が読む)。 */
public final class CatalogExport {
    private CatalogExport() { }

    public static String json() {
        List<Object> l = new ArrayList<>();
        for (SpecialItems.Item it : SpecialItems.catalog()) l.add(it.toMap());
        l.add(0, SpecialItems.passport().toMap());
        return Json.write(Json.map("items", l));
    }

    public static void main(String[] a) throws Exception {
        TradeSettings.reset();
        Path p = Path.of(a.length > 0 ? a[0] : "catalog.json");
        Files.writeString(p, json(), StandardCharsets.UTF_8);
        System.out.println("wrote " + p + " items=" + (SpecialItems.catalog().size() + 1));
    }
}
