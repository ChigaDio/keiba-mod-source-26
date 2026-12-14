package com.keiba.web;

import com.keiba.core.*;

import java.util.*;

/** 銀行のWeb: マイページ(預け入れ・引き出し・融資・返済)と管理(支店・金庫・設定)。 */
final class BankApi {
    private BankApi() {}

    private static Map<String, Object> res(GameData data, String uuid, Jobs.Res r, long now) {
        Map<String, Object> o = data.bank.viewRemote(uuid, now);
        o.put("ok", r.ok); o.put("message", r.msg);
        if (!r.ok) o.put("error", r.msg);
        return o;
    }

    /** マイページ: GET=画面、POST bank/deposit|withdraw|borrow|repay (amount=G)。 */
    static Object player(GameData data, String method, String[] seg, Map<String, Object> in, String uuid, long now) {
        if (method.equals("POST") && seg.length >= 2) {
            long amt = Math.max(0, Json.l(in, "amount", 0));
            Jobs.Res r;
            String lock = data.bank.remoteBlock(uuid);
            switch (seg[1]) {
                case "deposit": r = lock != null ? new Jobs.Res(false, lock, "", 0) : data.bank.deposit(uuid, amt, now); break;
                case "withdraw": r = lock != null ? new Jobs.Res(false, lock, "", 0) : data.bank.withdraw(uuid, amt, false, now); break;
                case "borrow": r = lock != null ? new Jobs.Res(false, lock, "", 0) : data.bank.borrow(uuid, amt, now); break;
                case "repay": r = data.bank.repay(uuid, now); break;
                default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
            }
            return res(data, uuid, r, now);
        }
        return data.bank.viewRemote(uuid, now);
    }

    private static List<Object> settings() {
        List<Object> l = new ArrayList<>();
        for (TradeSettings.Def d : TradeSettings.defs()) {
            if (!d.key.startsWith("bank.")) continue;
            l.add(Json.map("key", d.key, "label", d.label, "note", d.note, "min", d.min, "max", d.max, "def", d.def, "value", TradeSettings.get(d.key)));
        }
        return l;
    }

    /** 管理: GET=支店と金庫と設定、POST add|build|remove|rename|level|vault。 */
    static Object admin(GameData data, String method, String[] seg, Map<String, Object> in, long now) {
        if (method.equals("POST") && seg.length >= 2) {
            String id = Json.str(in, "id", "");
            boolean ok; String msg;
            switch (seg[1]) {
                case "add": {
                    String size = Json.str(in, "size", "S");
                    Bank.Branch b = data.bank.addBranch(Json.str(in, "name", ""), size, Json.str(in, "dim", "minecraft:overworld"), Json.i(in, "x", 0), Json.i(in, "y", 64), Json.i(in, "z", 0), Json.i(in, "rot", 0));
                    ok = true; msg = "支店「" + b.name + "」を登録しました(建築待ち)。ゲーム内で建てます";
                    break;
                }
                case "build": data.bank.wantBuild(id); ok = data.bank.branch(id) != null; msg = ok ? "建て直しを予約しました" : "そんな支店はありません"; break;
                case "remove": ok = data.bank.removeBranch(id); msg = ok ? "登録から外しました(建物は残ります)" : "そんな支店はありません"; break;
                case "rename": ok = data.bank.rename(id, Json.str(in, "name", "")); msg = ok ? "名前を変えました" : "変えられませんでした"; break;
                case "level": ok = data.bank.setLevel(id, Json.i(in, "level", 1)); msg = ok ? "レベルを変えました(門番の色と金庫の上限が変わります)" : "そんな支店はありません"; break;
                case "vault": ok = data.bank.setVault(id, Json.l(in, "amount", 0)); msg = ok ? "金庫の額を変えました" : "そんな支店はありません"; break;
                default: throw new WebAdmin.HttpError(404, "そんな操作はありません");
            }
            Map<String, Object> o = data.bank.adminView();
            o.put("ok", ok); o.put("message", msg); o.put("settings", settings());
            if (!ok) o.put("error", msg);
            return o;
        }
        Map<String, Object> o = data.bank.adminView();
        o.put("settings", settings());
        return o;
    }
}
