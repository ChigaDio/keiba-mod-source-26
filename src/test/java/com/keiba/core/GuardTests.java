package com.keiba.core;

import java.nio.file.Files;
import java.util.*;

/** 荒らし対策(Web関所・チャット・破壊)と全体通知。 */
public class GuardTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] args) throws Exception {
        Store store = new JsonFileStore(Files.createTempDirectory("guard"));
        TradeSettings.reset();
        long t = 1_000_000_000L;

        // ---------------- Web関所
        Guard g = new Guard(store);
        List<String> logs = new ArrayList<>(); g.setLogSink(logs::add);
        int ok = 0, tooMany = 0;
        for (int i = 0; i < 150; i++) if (g.check("203.0.113.5", false, t + i).ok) ok++;
        check(ok == 150, "ふつうの閲覧(上限ちょうど)は通る");
        check(!g.check("203.0.113.5", false, t + 200).ok && g.check("203.0.113.5", false, t + 201).status == 429, "上限を超えたら429");
        check(g.check("203.0.113.6", false, t + 202).ok, "別のIPには影響しない");
        check(g.check("203.0.113.5", false, t + 11_000).ok, "時間幅が過ぎたらまた通る");
        // 桁違いの大量アクセスは即BAN
        Guard.Verdict last = null; for (int i = 0; i < 900; i++) last = g.check("198.51.100.9", false, t + 20_000 + i);
        check(last.status == 403 && g.isBanned("198.51.100.9", t + 21_000), "桁違いの大量アクセスは即BAN");
        check(logs.stream().anyMatch(l -> l.contains("KEIBA-GUARD BAN ip=198.51.100.9") && l.contains("reason=flood")), "BANはguard.logに1行出る(fail2ban用)");
        check(logs.stream().filter(l -> l.contains("198.51.100.9")).count() == 1, "同じBANの行が何度も出ない");
        check(!g.check("198.51.100.9", false, t + 22_000).ok, "BAN中は通らない");
        check(g.check("198.51.100.9", false, t + 20_000 + 61 * 60_000L).ok, "自動BANは期限(60分)で解ける");
        // 上限超えの繰り返し
        long tt = t + 100_000_000L; String ip = "192.0.2.77"; boolean banned = false;
        for (int w = 0; w < 8 && !banned; w++) { for (int i = 0; i < 160; i++) g.check(ip, false, tt + w * 11_000L + i); banned = g.isBanned(ip, tt + w * 11_000L + 200); }
        check(banned, "上限超えを5回繰り返したら自動BAN");
        // POSTは別枠で厳しい
        int p = 0; for (int i = 0; i < 60; i++) if (g.check("203.0.113.50", true, t + 300_000_000L + i).ok) p++;
        check(p == 40, "操作(POST)は閲覧より厳しい上限: " + p);
        // 同時接続
        boolean[] acq = new boolean[20]; int okc = 0;
        for (int i = 0; i < 20; i++) { acq[i] = g.acquire("203.0.113.60"); if (acq[i]) okc++; }
        check(okc == 16, "同時に処理するのは16まで(Slowloris対策): " + okc);
        for (int i = 0; i < 20; i++) if (acq[i]) g.release("203.0.113.60");
        check(g.acquire("203.0.113.60"), "終わったら枠が戻る");
        g.release("203.0.113.60");
        // ログイン総当たり・管理トークン
        for (int i = 0; i < 12; i++) g.loginFailed("203.0.113.70", t + i);
        check(g.isBanned("203.0.113.70", t + 100), "ログインを12回失敗したIPはBAN");
        for (int i = 0; i < 4; i++) g.tokenFailed("203.0.113.71", t + i);
        check(!g.isBanned("203.0.113.71", t + 100), "管理トークンを4回間違えただけではBANしない");
        g.tokenFailed("203.0.113.71", t + 5);
        check(g.isBanned("203.0.113.71", t + 100), "管理トークンを5回間違えたらBAN");
        g.tokenFailed("203.0.113.72", t); g.tokenOk("203.0.113.72"); for (int i = 0; i < 4; i++) g.tokenFailed("203.0.113.72", t + i);
        check(!g.isBanned("203.0.113.72", t + 100), "成功したら失敗の数は消える");
        // 手動BAN・CIDR・許可
        check(Guard.validKey("203.0.113.0/24") && Guard.validKey("8.8.8.8") && !Guard.validKey("999.1.1.1") && !Guard.validKey("1.2.3.4/33") && !Guard.validKey("abc") && !Guard.validKey("1.2.3"), "IP/CIDRの入力チェック");
        g.ban("100.64.0.0/16", 0, "荒らし", false, t);
        check(g.isBanned("100.64.12.34", t + 1) && !g.isBanned("100.65.0.1", t + 1), "CIDRで範囲BAN");
        check(logs.stream().anyMatch(l -> l.contains("KEIBA-GUARD RANGE ip=100.64.0.0/16")) && logs.stream().noneMatch(l -> l.contains("BAN ip=100.64.0.0/16")), "範囲のBANはfail2banの対象になる BAN 行にしない");
        g.allow("100.64.12.0/24");
        check(g.check("100.64.12.34", false, t).ok, "許可リストはBANより優先");
        check(!g.check("100.64.99.1", false, t).ok, "許可リスト以外はBANのまま");
        check(g.check("127.0.0.1", false, t).ok && g.acquire("127.0.0.1"), "自分自身(127.0.0.1)は常に通る");
        Guard g2 = new Guard(store);
        check(g2.isBanned("100.64.1.1", t + 1) && g2.isAllowed("100.64.12.1"), "手動BANと許可リストは再起動後も残る");
        check(g.unban("100.64.0.0/16") && !g.isBanned("100.64.1.1", t + 1), "BAN解除");
        g.ban("203.0.113.80", 10, "テスト", false, t);
        check(g.isBanned("203.0.113.80", t + 9 * 60_000L) && !g.isBanned("203.0.113.80", t + 11 * 60_000L), "期限つきの手動BAN");
        // 停止・メモリ
        TradeSettings.set("guard.enabled", 0);
        boolean allOk = true; for (int i = 0; i < 1000; i++) allOk &= g.check("203.0.113.90", false, t + i).ok;
        check(allOk, "対策を止めると何も制限しない");
        TradeSettings.set("guard.enabled", 1);
        TradeSettings.set("guard.maxTracked", 1000);
        Guard g3 = new Guard(new JsonFileStore(Files.createTempDirectory("g3")));
        for (int i = 0; i < 5000; i++) g3.check("10." + (i / 250) + "." + (i % 250) + ".1", false, t + i);
        check(g3.tracked() <= 1000, "覚えるIPの数に上限がある(メモリ攻撃対策): " + g3.tracked());
        TradeSettings.reset();
        g3.prune(t + 10_000_000L, false);
        check(g3.tracked() == 0, "古い記録は捨てられる");
        check(Json.list(g.snapshot(t), "bans").size() > 0, "管理画面用の一覧が出る");

        // ---------------- チャット
        ChatGuard c = new ChatGuard(store);
        long n = t + 500_000_000L;
        check(c.check("u1", "Alice", "こんにちは!", n).allow, "ふつうの発言は通る");
        check(!c.check("u1", "Alice", "つぎの発言", n + 100).allow, "0.1秒の連投は止める");
        check(c.check("u1", "Alice", "よろしくね", n + 1000).allow, "間隔を空ければ通る");
        check(!c.check("u2", "Bob", "https://evil.example/x", n).allow && !c.check("u2", "Bob", "discord . gg/abc", n + 1000).allow, "リンク・Discord招待を止める(空白で隠しても)");
        check(!c.check("u3", "Cat", "ＤＩＳＣＯＲＤ．ＧＧ/xx", n).allow, "全角に変えても禁止ワードに引っかかる");
        check(c.check("u4", "Dan", "見て!うまいウマ", n).allow, "ふつうの日本語は誤検知しない");
        check(!c.check("u5", "Eve", "wwwwwwwwwwwwwwwwwwwww", n).allow, "同じ文字の連続を止める");
        check(!c.check("u5", "Eve", "AAAAAAAAAAAA BBBBBBBBBBB", n + 1000).allow, "大文字だらけを止める");
        check(c.check("u6", "Fay", "G1 NHK ok", n).allow, "短い英語の大文字は止めない");
        check(!c.check("u7", "Gus", "x".repeat(201), n).allow, "長すぎる発言を止める");
        // コピペ連投
        int allowed = 0; for (int i = 0; i < 6; i++) if (c.check("u8", "Hal", "買ってね買ってね", n + i * 1000L).allow) allowed++;
        check(allowed == 2, "同じ発言は2回まで: " + allowed);
        // 連続違反 → ミュート → 解除
        ChatGuard.Result r = null; for (int i = 0; i < 4; i++) r = c.check("u9", "Ivy", "出会い系サイトはこちら" + i, n + i * 2000L);
        check(c.isMuted("u9", n + 10_000L) && r.tell.contains("ミュート"), "違反が3回続いたらミュート");
        check(!c.check("u9", "Ivy", "ふつうの発言", n + 60_000L).allow, "ミュート中は何を言っても通らない");
        check(c.check("u9", "Ivy", "ふつうの発言", n + 6 * 60_000L).allow, "5分で解ける");
        TradeSettings.set("chat.kickStrikes", 0);
        for (int i = 0; i < 3; i++) c.check("u9", "Ivy", "出会い系はこちら" + i, n + 7 * 60_000L + i * 2000L);
        check(c.isMuted("u9", n + 7 * 60_000L + 10_000L) && !c.check("u9", "Ivy", "あ", n + 14 * 60_000L).allow, "2回目のミュートは2倍(10分)になる");
        TradeSettings.set("chat.kickStrikes", 8);
        // キック
        ChatGuard.Result kr = null; long kt = n + 100_000_000L;
        for (int i = 0; i < 12 && (kr == null || !kr.kick); i++) { kr = c.check("uk", "Kai", "死ね" + i, kt + i * 2000L); }
        check(kr != null && kr.kick, "違反が8回たまったらキック");
        // 管理者の手動ミュート・ワード
        c.mute("um", "Mia", 30, "宣伝", "admin", n);
        check(!c.check("um", "Mia", "こんにちは", n + 5000).allow && c.isMuted("um", n + 5000), "手動ミュート");
        check(new ChatGuard(store).isMuted("um", n + 5000), "ミュートは再起動後も残る");
        check(c.unmute("um") && c.check("um", "Mia", "こんにちは", n + 9000).allow, "ミュート解除");
        c.setWords(List.of("ばか", " ", "テスト語"));
        check(c.words().size() == 2 && !c.check("uw", "Wen", "ほんとテスト語だね", n + 20_000).allow && c.check("uw", "Wen", "出会い系", n + 30_000).allow, "禁止ワードの入れ替え");
        TradeSettings.set("chat.newbieSec", 60);
        c.noteJoin("un", n + 40_000);
        check(!c.check("un", "Nao", "はじめまして", n + 50_000).allow && c.check("un", "Nao", "はじめまして", n + 110_000).allow, "参加直後の発言制限");
        TradeSettings.set("chat.enabled", 0);
        check(c.check("ux", "X", "discord.gg/abc", n).allow, "チャット対策を止めたら何も止めない");
        TradeSettings.reset();
        check(Json.list(c.snapshot(n), "blocked").size() > 0, "止めた発言の記録が見られる");

        // ---------------- 破壊・設置
        GriefGuard gr = new GriefGuard(store);
        long b = t + 900_000_000L;
        int cancelled = 0, lockedAt = -1;
        for (int i = 0; i < 100; i++) { GriefGuard.Result x = gr.check(GriefGuard.Kind.BREAK, "p1", "Pat", b + i * 50L); if (x.cancel) cancelled++; }
        check(cancelled == 10, "1秒に90個を超える破壊は取り消す(90個まではOK): " + cancelled);
        check(gr.locked("p1", b + 5000), "上限超えで一時ロック(既定)");
        check(gr.check(GriefGuard.Kind.BREAK, "p1", "Pat", b + 6000).cancel && gr.check(GriefGuard.Kind.PLACE, "p1", "Pat", b + 6001).cancel, "ロック中は破壊も設置もできない");
        check(!gr.check(GriefGuard.Kind.BREAK, "p1", "Pat", b + 11 * 60_000L).cancel, "10分で解ける");
        check(!gr.check(GriefGuard.Kind.BREAK, "p2", "Quin", b).cancel, "ふつうの採掘は止めない");
        for (int i = 0; i < 3; i++) check(!gr.check(GriefGuard.Kind.TNT, "p3", "Ray", b + i * 1000L).cancel, "TNT " + (i + 1) + "個目");
        check(gr.check(GriefGuard.Kind.TNT, "p3", "Ray", b + 4000).cancel, "TNTは1分に3個まで");
        check(!gr.check(GriefGuard.Kind.TNT, "p4", "Sam", b + 61 * 60_000L).cancel, "他の人のTNTは別に数える");
        gr.noteJoin("p5", b);
        check(gr.check(GriefGuard.Kind.LAVA, "p5", "Tom", b + 60_000L).cancel && gr.check(GriefGuard.Kind.FIRE, "p5", "Tom", b + 60_000L).cancel, "初参加直後は溶岩・火が使えない");
        check(!gr.check(GriefGuard.Kind.LAVA, "p5", "Tom", b + 31 * 60_000L).cancel, "30分たてば使える");
        check(new GriefGuard(store).check(GriefGuard.Kind.LAVA, "p5", "Tom", b + 120_000L).cancel, "初参加の時刻は再起動後も残る");
        // 対応の切り替え
        TradeSettings.set("grief.action", 0);
        GriefGuard w = new GriefGuard(new JsonFileStore(Files.createTempDirectory("g4")));
        boolean anyCancel = false; for (int i = 0; i < 120; i++) anyCancel |= w.check(GriefGuard.Kind.BREAK, "pw", "Uma", b + i * 10L).cancel;
        check(!anyCancel, "「警告だけ」なら取り消さない");
        TradeSettings.set("grief.action", 3);
        GriefGuard kk = new GriefGuard(new JsonFileStore(Files.createTempDirectory("g5")));
        boolean kicked = false; for (int i = 0; i < 100; i++) kicked |= kk.check(GriefGuard.Kind.BREAK, "pk", "Val", b + i * 10L).kick;
        check(kicked, "「キック」設定なら上限超えでキック");
        TradeSettings.set("grief.action", 2);
        GriefGuard u = new GriefGuard(new JsonFileStore(Files.createTempDirectory("g6")));
        for (int i = 0; i < 100; i++) u.check(GriefGuard.Kind.BREAK, "pu", "Wil", b + i * 10L);
        u.unlock("pu");
        check(!u.locked("pu", b + 2000), "管理者がロックを解除できる");
        TradeSettings.set("grief.enabled", 0);
        boolean none = false; for (int i = 0; i < 300; i++) none |= u.check(GriefGuard.Kind.BREAK, "pz", "Xia", b + i).cancel;
        check(!none, "止めたら何も制限しない");
        TradeSettings.reset();
        check(Json.list(gr.snapshot(b), "events").size() > 0, "違反の記録が見られる");

        // ---------------- キック/BAN依頼
        Moderation mod = new Moderation();
        mod.push("kick", "Steve", "荒らし", t); mod.push("ban", "Alex_1", "", t);
        boolean bad = false; try { mod.push("ban", "Ste ve;op", "x", t); } catch (IllegalArgumentException e) { bad = true; }
        boolean bad2 = false; try { mod.push("op", "Steve", "x", t); } catch (IllegalArgumentException e) { bad2 = true; }
        check(bad && bad2, "プレイヤー名の形・操作の種類を検査する(コマンド注入を防ぐ)");
        List<Moderation.Action> acts = mod.drain(t);
        check(acts.size() == 2 && mod.drain(t).isEmpty() && Json.l(mod.snapshot(), "processed", 0) == 2, "依頼は1回だけ取り出せる");

        // ---------------- 全体通知
        Broadcasts bc = new Broadcasts(store);
        long id1 = bc.post("event", "ダービー", "今夜21時から日本ダービー!", 0, true, "admin", t);
        long id2 = bc.post("warn", "", "メンテナンスのお知らせ", 1, false, "admin", t + 1000);
        check(id2 == id1 + 1 && bc.active(t + 2000).size() == 2, "通知を出せる");
        check(bc.active(t + 2 * 3_600_000L).size() == 1, "期限(1時間)が過ぎたら表示から消える");
        check(bc.all().size() == 2, "履歴には残る");
        check(bc.gameSince(0, t + 2000).size() == 1 && ((Number) bc.gameSince(0, t + 2000).get(0).get("id")).longValue() == id1, "ゲーム中に配るのは game=true のものだけ");
        check(bc.gameSince(id1, t + 2000).isEmpty(), "配信済みのIDより新しいものだけ配る");
        boolean e1 = false, e2 = false;
        try { bc.post("info", "", "  ", 0, true, "a", t); } catch (IllegalArgumentException e) { e1 = true; }
        try { bc.post("info", "", "あ".repeat(301), 0, true, "a", t); } catch (IllegalArgumentException e) { e2 = true; }
        check(e1 && e2, "空・長すぎる本文は断る");
        check(new Broadcasts(store).active(t + 2000).size() == 2 && new Broadcasts(store).lastId() == id2, "再起動後も残る");
        check(bc.delete(id1) && !bc.delete(id1) && bc.active(t + 2000).size() == 1, "削除");

        System.out.println("passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
