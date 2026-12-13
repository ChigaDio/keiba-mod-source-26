package com.keiba.mc.client.ui;

import com.keiba.core.Json;
import net.minecraft.client.Minecraft;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * view model から ApricityUI 用の HTML+CSS を生成して &lt;gameDir&gt;/apricity/keiba/ に書き出す。
 * ボタンは data-action 属性で表現する(Java⇔JS の橋渡しが確認できるまでは表示用。操作はフォールバック画面)。
 */
public final class HtmlScreens {
    private HtmlScreens() {}

    private static String esc(Object o) {
        return String.valueOf(o).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** 書き出しに成功したら openScreen に渡すパスを返す。失敗時 null。 */
    public static String write(String screen, Map<String, Object> vm) {
        try {
            Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("apricity").resolve("keiba");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("keiba.css"), CSS, StandardCharsets.UTF_8);
            Files.writeString(dir.resolve(screen + ".html"), render(screen, vm), StandardCharsets.UTF_8);
            return "keiba/" + screen + ".html";
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    static String render(String screen, Map<String, Object> vm) {
        StringBuilder b = new StringBuilder();
        b.append("<html><head><link rel=\"stylesheet\" href=\"keiba.css\"></head><body><div class=\"root\"><div class=\"panel\">");
        b.append("<div class=\"head\"><span class=\"title\">").append(esc(title(screen))).append("</span><span class=\"wallet\">")
                .append(esc(Json.l(vm, "wallet", 0))).append(" G</span></div>");
        switch (screen) {
            case "betting": {
                b.append("<div class=\"sub\">").append(esc(Json.str(vm, "race", ""))).append(" / ").append(esc(Json.str(vm, "conditions", ""))).append("</div><div class=\"table\">");
                for (Object o : Json.list(vm, "entrants")) {
                    Map<String, Object> e = (Map<String, Object>) o;
                    b.append("<div class=\"row\"><span class=\"no\">").append(Json.i(e, "number", 0)).append("</span><span class=\"name\">").append(esc(Json.str(e, "name", "")))
                            .append("</span><span class=\"mark\">").append(esc(Json.str(e, "mark", ""))).append("</span><span class=\"odds\">")
                            .append(String.format("%.1f", Json.d(e, "winOdds", 0))).append("</span></div>");
                }
                b.append("</div>");
                break;
            }
            case "horse": case "training": {
                b.append("<div class=\"sub\">").append(esc(Json.str(vm, "name", ""))).append(" ").append(esc(Json.str(vm, "sex", ""))).append(Json.d(vm, "age", 0)).append("歳</div>");
                for (Object o : Json.list(vm, "stats")) {
                    Map<String, Object> s = (Map<String, Object>) o;
                    int v = Json.i(s, "value", 0), pot = Math.max(1, Json.i(s, "potential", 1));
                    b.append("<div class=\"stat\"><span class=\"label\">").append(esc(Json.str(s, "name", ""))).append("</span><span class=\"gr g").append(esc(Json.str(s, "grade", "G")))
                            .append("\">").append(esc(Json.str(s, "grade", ""))).append("</span><div class=\"bar\"><div class=\"fill\" style=\"width:").append(Math.min(100, 100 * v / 1200)).append("%\"></div></div><span class=\"val\">")
                            .append(v).append("/").append(pot).append("</span></div>");
                }
                break;
            }
            default: {
                b.append("<div class=\"sub\">このUIはバニラ画面で操作してください(/keiba_ui fallback)</div>");
            }
        }
        b.append("</div></div></body></html>");
        return b.toString();
    }

    static String title(String s) {
        switch (s) {
            case "event": return "世界イベント"; case "help": return "ヘルプ(はじめての人へ)"; case "ranchbuild": return "牧場づくり";
            case "livery": return "勝負服・メンコ"; case "horse": return "馬の情報"; case "horsecard": return "馬カード"; case "stable": return "厩舎"; case "training": return "調教"; case "breeding": return "配合";
            case "studmarket": return "種付け依頼"; case "race_entry": return "出走登録"; case "betting": return "馬券"; case "ticket": return "馬券(券面)"; case "paddock": return "パドック";
            case "newspaper": case "paper": return "競馬新聞"; case "wallet": return "ウォレット"; case "terminal": return "ターミナル"; case "tablet": return "タブレット"; case "admin": return "管理者タブレット"; case "farm": return "牧場施設"; case "ranking": case "leaderboard": return "殿堂・ランキング"; case "tipster": return "勝負師"; case "teleport": return "テレポート"; case "babel": return "競馬協会"; case "casino": return "カジノ"; case "sales": return "セール"; case "sale": return "セール会場"; case "market": return "売買サイト"; case "pfarms": return "生産牧場"; case "pfarm": return "生産牧場の馬"; case "custom": return "カスタムレース"; case "black": return "闇市"; case "blackshop": return "闇の商店"; default: return "競馬";
        }
    }

    static final String CSS = ".root{display:flex;justify-content:center;align-items:center;width:100%;height:100%;}"
            + ".panel{width:560px;padding:16px;border-radius:12px;background:linear-gradient(#10261b,#0a1711);border:2px solid #e3b64f;color:#e8efe9;}"
            + ".head{display:flex;justify-content:space-between;border-bottom:1px solid #2b4a39;padding-bottom:8px;margin-bottom:8px;}"
            + ".title{font-size:18px;color:#e3b64f;}.wallet{color:#9be0b4;}.sub{color:#93aa9a;margin-bottom:8px;}"
            + ".row{display:flex;gap:10px;padding:4px 6px;border-radius:6px;}.row:hover{background:#1b3025;}.no{width:24px;color:#e3b64f;}.name{flex:1;}.odds{width:60px;text-align:right;color:#ffd66b;}"
            + ".stat{display:flex;gap:8px;align-items:center;margin:3px 0;}.label{width:80px;}.bar{flex:1;height:8px;border-radius:4px;background:#0c1712;}.fill{height:8px;border-radius:4px;background:#4fbf7f;}.val{width:80px;text-align:right;}"
            + ".gr{width:20px;text-align:center;border-radius:4px;font-weight:bold;}.gS{color:#c58cff;}.gA{color:#ffd66b;}.gB{color:#ff9aa2;}.gC{color:#8be6a9;}";
}
