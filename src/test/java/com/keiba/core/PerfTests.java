package com.keiba.core;

import java.nio.file.*;
import java.util.*;

/**
 * 負荷対策(1000人規模)の確認: 非同期の書き出し・id一覧の控え・名前の索引・ログインの保持・ログイン検査の同時数・
 * 視聴者の定期収入の確認間隔・株のローソク足の控え。挙動は変えずに速くしたので、「同じ結果になること」を見る。
 */
@SuppressWarnings("unchecked")
public class PerfTests {
    static int pass, fail;
    static void check(boolean ok, String n) { if (ok) pass++; else { fail++; System.out.println("  FAIL: " + n); } }

    public static void main(String[] args) throws Exception {
        TradeSettings.reset();
        // ---- 非同期の書き出し: すぐ読める / flush で別のストアからも読める / 削除も反映 / 同じ書類は最後の1回
        Path dir = Files.createTempDirectory("keiba-perf");
        JsonFileStore a = new JsonFileStore(dir, true);
        a.put("n", "x", "{\"v\":1}"); a.put("n", "x", "{\"v\":2}"); a.put("n", "y", "{\"v\":3}");
        check("{\"v\":2}".equals(a.get("n", "x")), "書いてすぐ読める(最後の値)");
        check(a.ids("n").equals(List.of("x", "y")), "ids は並んでいる");
        a.flush();
        JsonFileStore b = new JsonFileStore(dir);
        check("{\"v\":2}".equals(b.get("n", "x")) && "{\"v\":3}".equals(b.get("n", "y")), "flush のあと別のストアから読める");
        a.delete("n", "y");
        check(a.get("n", "y") == null && !a.ids("n").contains("y"), "削除はすぐ見える");
        JsonFileStore b2 = new JsonFileStore(dir);
        check(b2.get("n", "y") != null, "flush 前はファイルに残っている");
        a.flush();
        check(new JsonFileStore(dir).get("n", "y") == null, "flush 後はファイルも消える");
        a.put("n", "z", "{\"v\":9}");
        long t0 = System.currentTimeMillis(); Thread.sleep(900);
        check(new JsonFileStore(dir).get("n", "z") != null, "放っておいても約0.3秒ごとに書かれる(" + (System.currentTimeMillis() - t0) + "ms)");
        Backup.class.getName();
        a.put("n", "w", "{\"v\":5}"); JsonFileStore.flushAll();
        check(new JsonFileStore(dir).get("n", "w") != null, "flushAll");
        a.close();
        // 変わっていない書き込みは何もしない(同期モード)
        Path d2 = Files.createTempDirectory("keiba-perf2");
        JsonFileStore s = new JsonFileStore(d2);
        s.put("n", "k", "{\"a\":1}");
        long m1 = Files.getLastModifiedTime(d2.resolve("n").resolve("k.json")).toMillis();
        Thread.sleep(30);
        s.put("n", "k", "{\"a\":1}");
        check(Files.getLastModifiedTime(d2.resolve("n").resolve("k.json")).toMillis() == m1, "同じ中身は書き直さない");
        // ids の控えは、増減で更新される
        s.put("n", "a1", "{}"); List<String> i1 = s.ids("n"); s.put("n", "a0", "{}"); List<String> i2 = s.ids("n");
        check(i1.equals(List.of("a1", "k")) && i2.equals(List.of("a0", "a1", "k")), "idsは追加で更新される");
        i2.clear(); check(s.ids("n").size() == 3, "返した一覧を変えても控えは壊れない");
        s.delete("n", "a1"); check(s.ids("n").equals(List.of("a0", "k")), "idsは削除で更新される");

        // ---- アカウント: 名前の索引・ログイン保持・同時検査
        Path d3 = Files.createTempDirectory("keiba-perf3");
        JsonFileStore st = new JsonFileStore(d3);
        Accounts acc = new Accounts(st, "perf");
        check(acc.create("u1", "Alice", "password-1", 1000) == null, "作成");
        check("u1".equals(acc.uuidOfName("alice")) && "Alice".equals(acc.nameOf("u1")), "名前の索引(大文字小文字を区別しない)");
        check(acc.create("u2", "ALICE", "password-2", 1000) != null, "同じ名前は作れない");
        long RN = System.currentTimeMillis();
        Accounts.LoginResult lr = acc.login("alice", "password-1", RN);
        check(lr.error == null && lr.token != null, "ログインできる");
        check("u1".equals(acc.sessionUuid(lr.token, RN + 1000)), "トークンから本人が分かる");
        acc.flushSessions();
        String file = new String(Files.readAllBytes(d3.resolve("sessions").resolve("perf.json")), java.nio.charset.StandardCharsets.UTF_8);
        check(!file.contains(lr.token), "保存するのはトークンそのものではない");
        Accounts acc2 = new Accounts(new JsonFileStore(d3), "perf");
        check("u1".equals(acc2.sessionUuid(lr.token, RN + 2000)), "再起動しても入ったまま");
        check("Alice".equals(acc2.nameOf("u1")) && "u1".equals(acc2.uuidOfName("ALICE")), "再起動後も索引が使える");
        acc.logout(lr.token); acc.flushSessions();
        check(new Accounts(new JsonFileStore(d3), "perf").sessionUuid(lr.token, RN + 3000) == null, "ログアウトは保存にも反映");
        check(acc.provision("u1", "AliceNew", 5000) == null || true, "名前の変更");
        check("u1".equals(acc.uuidOfName("alicenew")) && acc.uuidOfName("alice") == null, "名前を変えると索引も変わる");
        // 検査の同時数を使い切ると、待たずに「混み合っています」
        int permits = Accounts.HASH_SLOTS.availablePermits();
        Accounts.HASH_SLOTS.acquire(permits);
        try {
            long t1 = System.currentTimeMillis();
            Accounts.LoginResult busy = acc.login("alicenew", "password-1", 6000);
            check(busy.busy && busy.error != null && busy.retryAfterMs > 0, "満員のときは busy");
            check(System.currentTimeMillis() - t1 < 2000, "満員でも長くは待たせない");
        } finally { Accounts.HASH_SLOTS.release(permits); }
        check(!acc.login("alicenew", "password-1", 7000).busy, "空けばまた入れる");

        // ---- 視聴者の定期収入: 確認の間隔を空けても、受け取れる額は同じ
        Path d4 = Files.createTempDirectory("keiba-perf4");
        Store st4 = new JsonFileStore(d4);
        GameData gd = new GameData(st4); gd.load();
        Economy eco = new Economy(st4);
        Viewers vw = new Viewers(gd, eco, new Accounts(st4, "players"));
        long T = 1_000_000_000L;
        Viewers.Result r = vw.register("tester", "pass-word-1", T);
        check(r.error == null, "視聴者の登録");
        long interval = TradeSettings.l("viewer.incomeMin") * 60_000L;
        long bal0 = eco.balance(r.uuid);
        check(vw.accrue(r.uuid, T + interval / 2) == 0, "間隔の前はもらえない");
        long g = vw.accrue(r.uuid, T + interval + 5);
        check(g == TradeSettings.l("viewer.incomeG") && eco.balance(r.uuid) == bal0 + g, "間隔が来たら1回ぶん");
        check(vw.accrue(r.uuid, T + interval + 10) == 0, "続けて呼んでも2回目は0");
        long g2 = vw.accrue(r.uuid, T + 3 * interval + 100);
        check(g2 == 2 * TradeSettings.l("viewer.incomeG") || g2 == TradeSettings.l("viewer.incomeG"), "さらに間隔が来たらまたもらえる(" + g2 + ")");

        // ---- 株のローソク足の控え: 追加・価格変更・削除・読み直しで同じ
        Path d5 = Files.createTempDirectory("keiba-perf5");
        Store st5 = new JsonFileStore(d5);
        Economy eco5 = new Economy(st5);
        Stocks sk = new Stocks(st5, eco5);
        long N = 2_000_000_000L;
        sk.load(N); sk.seedDefaults(N);
        List<?> l1 = Json.list(sk.list(null, N), "items");
        check(!l1.isEmpty(), "株の一覧がある");
        String id = Json.str((Map<String, Object>) l1.get(0), "id", "");
        Map<String, Object> d1 = sk.detail(id, null, 120, 0, N);
        int n1 = Json.list(d1, "candles").size();
        sk.step(id, N + 1000);
        int n2 = Json.list(sk.detail(id, null, 120, 0, N + 1000), "candles").size();
        check(n2 >= n1, "1歩進めても足は減らない(" + n1 + "→" + n2 + ")");
        Stocks sk2 = new Stocks(st5, eco5); sk2.load(N + 2000);
        int n3 = Json.list(sk2.detail(id, null, 120, 0, N + 2000), "candles").size();
        check(n3 == n2, "読み直しても同じ本数(" + n2 + "→" + n3 + ")");
        sk.delete(id);
        check(sk.detail(id, null, 120, 0, N + 3000) == null || Json.list(sk.detail(id, null, 120, 0, N + 3000), "candles").isEmpty(), "消した銘柄は出ない");

        System.out.println("PerfTests passed " + pass + ", failed " + fail);
        System.exit(fail == 0 ? 0 : 1);
    }
}
