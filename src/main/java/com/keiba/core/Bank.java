package com.keiba.core;

import java.util.*;

/**
 * 銀行。預金の帳簿・各支店の金庫・融資・死亡ペナルティ・金庫破り(強盗)をまとめて受け持つ。
 * <p>
 * お金の流れ(閉じた輪にしてある):
 * <ul>
 * <li>馬券の売上の一部(bank.vault.betPct)・手数料・死亡で失ったお金は、各支店の金庫に積まれる(もともと「胴元の取り分」として消えていたお金)。</li>
 * <li>金庫から出るのは、利息・融資・強盗(1回に盗める量は金庫の一部だけ。支店ごと・本人ごとにクールダウンあり)。</li>
 * <li>預金は、数字だけの別の帳簿。金庫が空になっても、強盗に遭っても、預金は減らない(ほかの人の預金を盗めない)。</li>
 * </ul>
 * 時間の長さは営業時間(Ops)で数える。建物を建てるのは mc 側(BankBuilder)で、ここは場所と状態だけ。
 */
public final class Bank {
    public static final int LEVEL_MAX = 5;

    public static final class Branch {
        public String id = "", name = "", dim = "", size = "S";
        public int x, y, z, rot, level = 1;
        public boolean built, wantBuild;
        public long vault;
        public long lastHeistMs, heists, alarmUntilMs;

        Map<String, Object> toMap() {
            return Json.map("id", id, "name", name, "dim", dim, "size", size, "x", (long) x, "y", (long) y, "z", (long) z, "rot", (long) rot, "level", (long) level, "built", built, "wantBuild", wantBuild,
                    "vault", vault, "lastHeistMs", lastHeistMs, "heists", heists, "alarmUntilMs", alarmUntilMs);
        }
        static Branch fromMap(Map<String, Object> m) {
            Branch b = new Branch();
            b.id = Json.str(m, "id", ""); b.name = Json.str(m, "name", ""); b.dim = Json.str(m, "dim", ""); b.size = Json.str(m, "size", "S");
            b.x = Json.i(m, "x", 0); b.y = Json.i(m, "y", 0); b.z = Json.i(m, "z", 0); b.rot = Json.i(m, "rot", 0); b.level = Math.max(1, Math.min(LEVEL_MAX, Json.i(m, "level", 1)));
            b.built = Json.b(m, "built", false); b.wantBuild = Json.b(m, "wantBuild", false); b.vault = Json.l(m, "vault", 0);
            b.lastHeistMs = Json.l(m, "lastHeistMs", 0); b.heists = Json.l(m, "heists", 0); b.alarmUntilMs = Json.l(m, "alarmUntilMs", 0);
            return b;
        }
        public boolean large() { return "L".equals(size); }
    }

    static final class Acct {
        long bal, principal, loanStartMs, loanDueMs, lastHeistMs, totalIn;
        int score;
        int rank = 1;                      // 会員ランク(1〜5)
        long perIdx = -1, perIn, perOut;   // 利子を数えている間隔の番号・その間の入金額・引き出し額
        long interestTotal;                // 会員の利子の累計
        boolean overdue;
        final List<String> hist = new ArrayList<>();
        Map<String, Object> toMap() {
            return Json.map("bal", bal, "principal", principal, "loanStartMs", loanStartMs, "loanDueMs", loanDueMs, "lastHeistMs", lastHeistMs, "totalIn", totalIn, "rank", (long) rank, "perIdx", perIdx, "perIn", perIn, "perOut", perOut, "interestTotal", interestTotal, "score", (long) score, "overdue", overdue, "hist", new ArrayList<Object>(hist));
        }
        static Acct fromMap(Map<String, Object> m) {
            Acct a = new Acct();
            a.bal = Json.l(m, "bal", 0); a.principal = Json.l(m, "principal", 0); a.loanStartMs = Json.l(m, "loanStartMs", 0); a.loanDueMs = Json.l(m, "loanDueMs", 0);
            a.lastHeistMs = Json.l(m, "lastHeistMs", 0); a.totalIn = Json.l(m, "totalIn", 0); a.score = Json.i(m, "score", 0);
            a.rank = Math.max(1, Math.min(LEVEL_MAX, Json.i(m, "rank", 1))); a.perIdx = Json.l(m, "perIdx", -1); a.perIn = Json.l(m, "perIn", 0); a.perOut = Json.l(m, "perOut", 0); a.interestTotal = Json.l(m, "interestTotal", 0); a.overdue = Json.b(m, "overdue", false);
            for (Object o : Json.list(m, "hist")) a.hist.add(String.valueOf(o));
            return a;
        }
    }

    /** 時間が来て起きたこと(mc 側が本人に知らせる)。 */
    public static final class Notice {
        public final String uuid, text;
        Notice(String u, String t) { uuid = u; text = t; }
    }

    private final GameData data;
    public Economy eco;
    private boolean loaded;
    private long seq;
    private String lastInterestDay = "";
    private final Map<String, Branch> branches = new LinkedHashMap<>();
    private final Map<String, Acct> accts = new HashMap<>();
    private final Map<String, Heist> heists = new HashMap<>();
    private final Map<String, HeistResult> results = new HashMap<>();

    public Bank(GameData data) { this.data = data; }

    private Economy eco() { Economy e = eco; if (e == null) { e = new Economy(data.store); eco = e; } return e; }
    public static boolean enabled() { return TradeSettings.i("bank.on") != 0; }

    // ------------------------------------------------------------------ 保存

    @SuppressWarnings("unchecked")
    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(Store.NS_META, "bank");
        if (m == null) return;
        seq = Json.l(m, "seq", 0); lastInterestDay = Json.str(m, "lastInterestDay", "");
        for (Object o : Json.list(m, "branches")) if (o instanceof Map) { Branch b = Branch.fromMap((Map<String, Object>) o); if (!b.id.isEmpty()) branches.put(b.id, b); }
    }

    private void saveBranches() {
        List<Object> l = new ArrayList<>();
        for (Branch b : branches.values()) l.add(b.toMap());
        data.store.putMap(Store.NS_META, "bank", Json.map("seq", seq, "lastInterestDay", lastInterestDay, "branches", l));
    }

    private Acct acct(String uuid) {
        load();
        Acct a = accts.get(uuid);
        if (a == null) {
            Map<String, Object> m = data.store.getMap(Store.NS_BANK, uuid);
            a = m == null ? new Acct() : Acct.fromMap(m);
            accts.put(uuid, a);
        }
        return a;
    }

    private void saveAcct(String uuid, Acct a) { data.store.putMap(Store.NS_BANK, uuid, a.toMap()); }

    private void note(Acct a, String line) { a.hist.add(0, line); while (a.hist.size() > 12) a.hist.remove(a.hist.size() - 1); }

    // ------------------------------------------------------------------ 支店

    public synchronized List<Branch> branches() { load(); return new ArrayList<>(branches.values()); }
    public synchronized Branch branch(String id) { load(); return branches.get(id); }
    public synchronized List<Branch> builtBranches() { load(); List<Branch> l = new ArrayList<>(); for (Branch b : branches.values()) if (b.built) l.add(b); return l; }

    public static int defaultLevel(String size) { return "L".equals(size) ? (int) TradeSettings.l("bank.level.large") : (int) TradeSettings.l("bank.level.small"); }

    public synchronized Branch addBranch(String name, String size, String dim, int x, int y, int z, int rot) {
        load();
        Branch b = new Branch();
        b.id = "bk" + (++seq);
        b.size = "L".equals(size) ? "L" : "S";
        b.name = name == null || name.trim().isEmpty() ? (b.large() ? "大銀行 " : "小銀行 ") + b.id : name.trim();
        b.dim = dim; b.x = x; b.y = y; b.z = z; b.rot = ((rot % 4) + 4) % 4; b.level = Math.max(1, Math.min(LEVEL_MAX, defaultLevel(b.size))); b.wantBuild = true;
        branches.put(b.id, b);
        saveBranches();
        return b;
    }

    public synchronized boolean removeBranch(String id) { load(); Branch b = branches.remove(id); if (b != null) { saveBranches(); return true; } return false; }
    public synchronized void markBuilt(String id, boolean built) { load(); Branch b = branches.get(id); if (b != null) { b.built = built; b.wantBuild = !built && b.wantBuild; if (built) b.wantBuild = false; saveBranches(); } }
    public synchronized void giveUpBuild(String id) { load(); Branch b = branches.get(id); if (b != null) { b.wantBuild = false; saveBranches(); } }
    public synchronized void wantBuild(String id) { load(); Branch b = branches.get(id); if (b != null) { b.wantBuild = true; saveBranches(); } }
    public synchronized boolean rename(String id, String name) { load(); Branch b = branches.get(id); if (b == null || name == null || name.trim().isEmpty()) return false; b.name = name.trim(); saveBranches(); return true; }
    public synchronized boolean setLevel(String id, int level) { load(); Branch b = branches.get(id); if (b == null) return false; b.level = Math.max(1, Math.min(LEVEL_MAX, level)); saveBranches(); return true; }
    public synchronized boolean setVault(String id, long v) { load(); Branch b = branches.get(id); if (b == null) return false; b.vault = Math.max(0, Math.min(vaultCap(b), v)); saveBranches(); return true; }

    public static long vaultCap(Branch b) { return TradeSettings.l("bank.vault.capBase") * Math.max(1, b.level); }

    public synchronized long vaultTotal() { load(); long s = 0; for (Branch b : branches.values()) if (b.built) s += b.vault; return s; }

    /** 場所から支店を引く(建物の中にいるか)。 */
    public synchronized Branch near(String dim, double px, double py, double pz, double r) {
        load();
        for (Branch b : branches.values()) if (b.built && b.dim.equals(dim) && Math.abs(b.x - px) <= r && Math.abs(b.z - pz) <= r && Math.abs(b.y - py) <= r + 12) return b;
        return null;
    }

    // ------------------------------------------------------------------ 金庫に積む(胴元の取り分・手数料・死亡で失ったお金)

    /** 建っている支店に均等に分けて積む(上限を超えた分は消える)。積んだ額を返す。支店がなければ 0。 */
    public synchronized long spread(long amount) {
        load();
        if (amount <= 0) return 0;
        List<Branch> bs = builtBranches();
        if (bs.isEmpty()) return 0;
        long each = amount / bs.size(), rest = amount - each * bs.size(), put = 0;
        for (int i = 0; i < bs.size(); i++) {
            Branch b = bs.get(i);
            long add = each + (i == 0 ? rest : 0), room = Math.max(0, vaultCap(b) - b.vault), ok = Math.min(add, room);
            b.vault += ok; put += ok;
        }
        saveBranches();
        return put;
    }

    /** レースの馬券の売上(合計)から、金庫に積む分を分ける。 */
    public void onTurnover(long totalBet) {
        if (!enabled() || totalBet <= 0) return;
        spread(Math.round(totalBet * TradeSettings.get("bank.vault.betPct") / 100.0));
    }

    /** 金庫から出す(多い支店から順に)。出せた額を返す。 */
    private long drain(long amount) {
        long left = amount;
        List<Branch> bs = builtBranches();
        bs.sort((p, q) -> Long.compare(q.vault, p.vault));
        for (Branch b : bs) { if (left <= 0) break; long t = Math.min(left, b.vault); b.vault -= t; left -= t; }
        saveBranches();
        return amount - left;
    }

    /** 組織への手数料などを金庫から払う(出せた額を返す)。 */
    public synchronized long payoutFromVaults(long amount) { load(); return amount <= 0 ? 0 : drain(amount); }

    // ------------------------------------------------------------------ ギャングの取り立て

    /** 期限が過ぎても返せていない人(元金が残り、一度は回収されたもの)。 */
    public synchronized List<String> debtors() {
        load();
        List<String> l = new ArrayList<>();
        for (String id : data.store.ids(Store.NS_BANK)) { Acct a = acct(id); if (a.principal > 0 && a.overdue) l.add(id); }
        return l;
    }

    /** 期限切れの借金を、財布から取り立てる(最大 maxTake)。取れた額を返す(銀行の金庫に戻る)。 */
    public synchronized long gangCollect(String uuid, long maxTake, long now) {
        load();
        Acct a = acct(uuid);
        if (!enabled() || a.principal <= 0 || !a.overdue || maxTake <= 0) return 0;
        long owe = owed(uuid, now), take = Math.min(Math.min(maxTake, owe), eco().balance(uuid));
        if (take <= 0 || !eco().withdraw(uuid, take)) return 0;
        a.principal = take >= owe ? 0 : Math.max(0, Math.round(a.principal * (double) (owe - take) / owe));
        if (a.principal == 0) a.overdue = false;
        a.score = Math.max(0, a.score - 1);
        note(a, "取り立て -" + Money.fmt(take));
        saveAcct(uuid, a);
        spread(take);
        data.kpi.log("bank_collect", uuid, "", "", take, "", "game", now);
        return take;
    }

    // ------------------------------------------------------------------ 会員ランク(1〜5)

    public static final String[] RANK_NAME = {"レギュラー", "シルバー", "ゴールド", "プラチナ", "ダイヤモンド"};
    public static final int[] RANK_RGB = {0x9AA3AE, 0xC8D0DA, 0xFFC928, 0x7FE3F0, 0xB57CFF};
    public static String rankName(int rank) { return RANK_NAME[Math.max(1, Math.min(LEVEL_MAX, rank)) - 1]; }

    private static int rankOf(Acct a) { return TradeSettings.i("bank.rank.on") == 0 ? 1 : Math.max(1, Math.min(LEVEL_MAX, a.rank)); }
    /** 設定「bank.rank.<kind><ランク>」。 */
    public static double rankSet(String kind, int rank) { return TradeSettings.get("bank.rank." + kind + Math.max(1, Math.min(LEVEL_MAX, rank))); }
    private static double feeMul(Acct a) { return rankSet("feeMul", rankOf(a)); }
    public static long rankCost(int rank) { return rank <= 1 ? 0 : TradeSettings.l("bank.rank.cost" + Math.min(LEVEL_MAX, rank)); }

    public synchronized int rank(String uuid) { return rankOf(acct(uuid)); }
    /** タブレット・マイページから預け入れ・引き出し・融資ができるランクか。 */
    public synchronized boolean remoteOk(String uuid) { return rank(uuid) >= TradeSettings.i("bank.rank.remote"); }
    /** タブレット・マイページで操作できないときの理由(できるなら null)。 */
    public synchronized String remoteBlock(String uuid) {
        int need = TradeSettings.i("bank.rank.remote");
        int r = rank(uuid);
        if (r >= need) return null;
        return "タブレット・マイページでの操作は、会員ランク" + need + "(" + rankName(need) + ")から。いまはランク" + r + "なので、預金額を見るだけです(銀行の窓口の人に話しかけると、いつでもできます)";
    }

    /** 管理者がランクを直接決める。 */
    public synchronized void setRank(String uuid, int rank) { Acct a = acct(uuid); a.rank = Math.max(1, Math.min(LEVEL_MAX, rank)); saveAcct(uuid, a); }

    /** 次のランクに上がる(財布から払う。払ったお金は金庫へ)。 */
    public synchronized Jobs.Res upgrade(String uuid, long now) {
        if (!enabled() || TradeSettings.i("bank.rank.on") == 0) return new Jobs.Res(false, "会員ランクは、いまお休み中です", "", 0);
        Acct a = acct(uuid);
        int r = rankOf(a);
        if (r >= LEVEL_MAX) return new Jobs.Res(false, "いちばん上のランクです", "", 0);
        long cost = rankCost(r + 1);
        if (cost > 0 && !eco().withdraw(uuid, cost)) return new Jobs.Res(false, "所持金が足りません(必要 " + Money.fmt(cost) + ")", "", 0);
        a.rank = r + 1;
        note(a, "会員ランク " + rankName(a.rank) + " に昇格" + (cost > 0 ? " -" + Money.fmt(cost) : ""));
        saveAcct(uuid, a);
        if (cost > 0) spread(cost);
        data.kpi.log("bank_rank", uuid, "", "", cost, String.valueOf(a.rank), "game", now);
        return new Jobs.Res(true, "会員ランク「" + rankName(a.rank) + "」になりました!(利率 " + rankSet("pct", a.rank) + "% ・手数料 " + Math.round(rankSet("feeMul", a.rank)) + "%)", "", cost);
    }

    // ---- 時間ごとの利子: 間隔の「入金−出金」(マイナスは0)に、ランクの利率をかけて払う

    private static long periodMs() { return Math.max(1, TradeSettings.l("bank.rank.periodMin")) * 60_000L; }
    private static long periodIdx(long now) { return Math.floorDiv(Ops.clock(now), periodMs()); }

    /** 間隔が変わっていたら、前の間隔ぶんの利子を払って数え直す。払った額を返す(out があれば通知を足す)。 */
    private long settle(String uuid, Acct a, long now, List<Notice> out) {
        long idx = periodIdx(now);
        if (a.perIdx == idx) return 0;
        long paid = 0;
        if (a.perIdx >= 0 && enabled() && TradeSettings.i("bank.rank.on") != 0) {
            long net = Math.max(0, a.perIn - a.perOut);
            double pct = rankSet("pct", rankOf(a));
            if (net > 0 && pct > 0) {
                long want = Math.min(TradeSettings.l("bank.rank.interestCap"), Math.round(net * pct / 100.0));
                paid = want <= 0 ? 0 : (TradeSettings.i("bank.rank.fromVault") != 0 ? drain(want) : want);
                if (paid > 0) {
                    a.bal += paid; a.interestTotal += paid;
                    note(a, "会員の利子 +" + Money.fmt(paid));
                    data.kpi.log("bank_rank_interest", uuid, "", "", paid, "", "game", now);
                    if (out != null) out.add(new Notice(uuid, "§6[銀行] §f会員の利子 " + Money.fmt(paid) + " が付きました(この時間の入金−出金 " + Money.fmt(net) + " × " + pct + "%)"));
                }
            }
        }
        a.perIdx = idx; a.perIn = 0; a.perOut = 0;
        saveAcct(uuid, a);
        return paid;
    }

    /** 今の間隔の途中経過(表示用): [入金, 出金, 見込みの利子, 間隔の残り分]。 */
    private long[] periodNow(Acct a, long now) {
        boolean same = a.perIdx == periodIdx(now);
        long in = same ? a.perIn : 0, outv = same ? a.perOut : 0, net = Math.max(0, in - outv);
        long est = Math.min(TradeSettings.l("bank.rank.interestCap"), Math.round(net * rankSet("pct", rankOf(a)) / 100.0));
        long left = periodMs() - Math.floorMod(Ops.clock(now), periodMs());
        return new long[]{in, outv, est, left / 60_000L};
    }

    // ------------------------------------------------------------------ 預金

    public synchronized long balance(String uuid) { return acct(uuid).bal; }
    public synchronized long walletOf(String uuid) { return eco().balance(uuid); }

    /** 預け入れ。atCounter=false(タブレット・マイページ)でも預けられる。手数料は金庫へ。 */
    public synchronized Jobs.Res deposit(String uuid, long amount, long now) {
        if (!enabled()) return new Jobs.Res(false, "銀行は、いまお休み中です", "", 0);
        if (amount <= 0) return new Jobs.Res(false, "金額を指定してください", "", 0);
        Acct a = acct(uuid);
        long nowPre = now;
        settle(uuid, a, nowPre, null);
        if (!eco().withdraw(uuid, amount)) return new Jobs.Res(false, "所持金が足りません", "", 0);
        long fee = Math.round(amount * TradeSettings.get("bank.fee.deposit") * feeMul(a) / 10000.0), net = amount - fee;
        a.bal += net; a.totalIn += net; a.perIn += net; note(a, "預け入れ +" + Money.fmt(net));
        saveAcct(uuid, a);
        if (fee > 0) spread(fee);
        data.kpi.log("bank_deposit", uuid, "", "", net, "", "game", now);
        return new Jobs.Res(true, Money.fmt(net) + " を預けました" + (fee > 0 ? "(手数料 " + Money.fmt(fee) + ")" : ""), "", net);
    }

    /** 引き出し。窓口(atCounter)なら手数料 bank.fee.withdraw %、タブレット・マイページ(遠隔)なら bank.fee.remote %。 */
    public synchronized Jobs.Res withdraw(String uuid, long amount, boolean atCounter, long now) {
        if (!enabled()) return new Jobs.Res(false, "銀行は、いまお休み中です", "", 0);
        if (amount <= 0) return new Jobs.Res(false, "金額を指定してください", "", 0);
        Acct a = acct(uuid);
        if (a.bal < amount) return new Jobs.Res(false, "預金が足りません(いま " + Money.fmt(a.bal) + ")", "", 0);
        settle(uuid, a, now, null);
        long fee = Math.round(amount * TradeSettings.get(atCounter ? "bank.fee.withdraw" : "bank.fee.remote") * feeMul(a) / 10000.0), net = amount - fee;
        a.bal -= amount; a.perOut += amount; note(a, "引き出し -" + Money.fmt(amount));
        saveAcct(uuid, a);
        eco().deposit(uuid, net);
        if (fee > 0) spread(fee);
        data.kpi.log("bank_withdraw", uuid, "", "", amount, atCounter ? "counter" : "remote", "game", now);
        return new Jobs.Res(true, Money.fmt(net) + " を引き出しました" + (fee > 0 ? "(手数料 " + Money.fmt(fee) + ")" : ""), "", net);
    }

    // ------------------------------------------------------------------ 融資

    public static int maxScore() { return (int) TradeSettings.l("bank.loan.maxScore"); }

    public synchronized long loanLimit(String uuid) {
        Acct a = acct(uuid);
        long base = TradeSettings.l("bank.loan.base") + (long) Math.max(0, Math.min(maxScore(), a.score)) * TradeSettings.l("bank.loan.perScore");
        return Math.round(base * rankSet("loanMul", rankOf(a)) / 100.0);
    }

    /** いま返す額(元金+日割りの利息)。 */
    public synchronized long owed(String uuid, long now) {
        Acct a = acct(uuid);
        if (a.principal <= 0) return 0;
        double days = Math.max(0, Ops.elapsed(a.loanStartMs, now)) / (double) Ops.DAY;
        return Math.round(a.principal * (1 + TradeSettings.get("bank.loan.pctPerDay") * rankSet("loanPctMul", rankOf(a)) / 10000.0 * Math.floor(days)));
    }

    public synchronized Jobs.Res borrow(String uuid, long amount, long now) {
        if (!enabled() || TradeSettings.i("bank.loan.on") == 0) return new Jobs.Res(false, "融資は、いまお休み中です", "", 0);
        Acct a = acct(uuid);
        if (rankOf(a) < TradeSettings.i("bank.rank.loanMin")) return new Jobs.Res(false, "融資は、会員ランク" + TradeSettings.i("bank.rank.loanMin") + "(" + rankName(TradeSettings.i("bank.rank.loanMin")) + ")から受けられます", "", 0);
        if (a.principal > 0) return new Jobs.Res(false, "いま借りているお金があります。先に返してください", "", 0);
        if (amount <= 0) return new Jobs.Res(false, "金額を指定してください", "", 0);
        long lim = loanLimit(uuid);
        if (amount > lim) return new Jobs.Res(false, "借りられるのは " + Money.fmt(lim) + " までです(返し続けると増えます)", "", 0);
        if (vaultTotal() < amount) return new Jobs.Res(false, "いま銀行に貸せるお金がありません", "", 0);
        long got = drain(amount);
        a.principal = got; a.loanStartMs = now; a.loanDueMs = Ops.after(now, TradeSettings.l("bank.loan.days") * Ops.DAY); a.overdue = false;
        note(a, "融資 +" + Money.fmt(got));
        saveAcct(uuid, a);
        eco().deposit(uuid, got);
        data.kpi.log("bank_loan", uuid, "", "", got, "", "game", now);
        return new Jobs.Res(true, Money.fmt(got) + " を借りました。" + TradeSettings.l("bank.loan.days") + "日(営業日)以内に返してください(利息は1日 " + loanPctNow(a) + "%)", "", got);
    }

    /** 返す(預金からではなく、財布から)。返しきると信用が上がり、借りられる額が増える。 */
    public synchronized Jobs.Res repay(String uuid, long now) {
        Acct a = acct(uuid);
        if (a.principal <= 0) return new Jobs.Res(false, "借りているお金はありません", "", 0);
        long owe = owed(uuid, now);
        if (!eco().withdraw(uuid, owe)) return new Jobs.Res(false, "所持金が足りません(返す額 " + Money.fmt(owe) + ")", "", 0);
        boolean late = a.overdue || now > a.loanDueMs;
        spread(owe);
        a.principal = 0; a.overdue = false;
        if (!late) a.score = Math.min(maxScore(), a.score + 1);
        note(a, "返済 -" + Money.fmt(owe));
        saveAcct(uuid, a);
        data.kpi.log("bank_repay", uuid, "", "", owe, late ? "late" : "ontime", "game", now);
        return new Jobs.Res(true, Money.fmt(owe) + " を返しました" + (late ? "" : "(信用が上がりました)"), "", owe);
    }

    private static double loanPctNow(Acct a) { return Math.round(TradeSettings.get("bank.loan.pctPerDay") * rankSet("loanPctMul", rankOf(a))) / 100.0; }

    public synchronized boolean hasLoan(String uuid) { return acct(uuid).principal > 0; }
    public synchronized boolean isOverdue(String uuid, long now) { Acct a = acct(uuid); return a.principal > 0 && now > a.loanDueMs; }

    /** 返済が滞っている人の一覧(取り立て役が使う)。 */
    public synchronized List<String> overdueList(long now) {
        List<String> l = new ArrayList<>();
        for (String id : data.store.ids(Store.NS_BANK)) { Acct a = acct(id); if (a.principal > 0 && now > a.loanDueMs) l.add(id); }
        return l;
    }

    // ------------------------------------------------------------------ 時間で起きること(利息・取り立て)。mc から10秒ごとなどに呼ぶ

    public synchronized List<Notice> tick(long now) {
        load();
        List<Notice> out = new ArrayList<>();
        if (!enabled()) return out;
        String day = Ops.dayKey(now);
        boolean newDay = !day.equals(lastInterestDay);
        if (newDay) { lastInterestDay = day; saveBranches(); }
        double pct = TradeSettings.get("bank.interest.pct") / 100.0;
        long cap = TradeSettings.l("bank.interest.cap");
        for (String id : data.store.ids(Store.NS_BANK)) {
            Acct a = acct(id);
            settle(id, a, now, out);
            if (newDay && pct > 0 && a.bal > 0) {
                long want = Math.min(cap, Math.round(a.bal * pct)), got = want > 0 ? drain(want) : 0;
                if (got > 0) { a.bal += got; note(a, "利息 +" + Money.fmt(got)); saveAcct(id, a); out.add(new Notice(id, "§6[銀行] §f利息 " + Money.fmt(got) + " が付きました")); }
            }
            if (a.principal > 0 && now > a.loanDueMs && !a.overdue) {   // 期限切れ: 財布→預金の順に自動で回収する
                a.overdue = true;
                long owe = owed(id, now), taken = 0;
                long w = Math.min(owe, eco().balance(id));
                if (w > 0 && eco().withdraw(id, w)) taken += w;
                long fromBank = Math.min(owe - taken, a.bal);
                if (fromBank > 0) { a.bal -= fromBank; taken += fromBank; }
                spread(taken);
                a.principal = Math.max(0, owe - taken);
                if (a.principal == 0) { a.overdue = false; }
                else { a.loanStartMs = now; a.loanDueMs = Ops.after(now, TradeSettings.l("bank.loan.days") * Ops.DAY); }
                a.score = Math.max(0, a.score - 2);
                note(a, "返済期限: 回収 -" + Money.fmt(taken));
                saveAcct(id, a);
                out.add(new Notice(id, "§c[銀行] §f返済の期限が過ぎたため、" + Money.fmt(taken) + " を回収しました" + (a.principal > 0 ? "(まだ " + Money.fmt(a.principal) + " 残っています)" : "")));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ 死亡ペナルティ

    /** 財布の現金の bank.death.pct % を失う(上限あり・少額は免除)。失ったお金は金庫へ。safe=安全地帯で死んだ場合は免除。失った額を返す。 */
    public synchronized long deathPenalty(String uuid, String name, boolean safe, long now) {
        if (!enabled() || safe || TradeSettings.get("bank.death.pct") <= 0) return 0;
        long w = eco().balance(uuid);
        if (w < TradeSettings.l("bank.death.free")) return 0;
        long cap = TradeSettings.l("bank.death.cap");
        long loss = Math.round(w * TradeSettings.get("bank.death.pct") / 100.0);
        if (cap > 0) loss = Math.min(loss, cap);
        loss = Math.min(loss, w);
        if (loss <= 0 || !eco().withdraw(uuid, loss)) return 0;
        spread(loss);
        data.kpi.log("bank_death", uuid, name, "", loss, "", "game", now);
        return loss;
    }

    // ------------------------------------------------------------------ 金庫破り

    /** 金庫破りの結果。 */
    public static final class HeistResult {
        public final boolean ok;
        public final long loot, fine;
        public final int alarms;
        public final String msg, branchId;
        HeistResult(boolean ok, long loot, long fine, int alarms, String msg, String branchId) { this.ok = ok; this.loot = loot; this.fine = fine; this.alarms = alarms; this.msg = msg; this.branchId = branchId; }
    }

    /** 挑めない理由(なければ null)。 */
    public synchronized String heistBlock(String uuid, String branchId, long now) {
        load();
        if (!enabled() || TradeSettings.i("bank.heist.on") == 0) return "いまは、金庫には近づけません";
        Branch b = branches.get(branchId);
        if (b == null || !b.built) return "その銀行はありません";
        if (heists.containsKey(uuid)) return "もう挑戦中です";
        for (Heist h : heists.values()) if (h.branchId.equals(branchId)) return "この金庫は、いま別の人が挑戦中です";
        Acct a = acct(uuid);
        long pcd = TradeSettings.l("bank.heist.playerCdH") * 3_600_000L, bcd = TradeSettings.l("bank.heist.branchCdH") * 3_600_000L;
        if (a.lastHeistMs > 0 && Ops.elapsed(a.lastHeistMs, now) < pcd) return "警戒されています。あと " + Math.max(1, (pcd - Ops.elapsed(a.lastHeistMs, now)) / 60_000L) + "分(営業時間)は、金庫に挑めません";
        if (b.lastHeistMs > 0 && Ops.elapsed(b.lastHeistMs, now) < bcd) return "この金庫は、まだ警備が厳しいです(あと " + Math.max(1, (bcd - Ops.elapsed(b.lastHeistMs, now)) / 60_000L) + "分)";
        if (b.vault < TradeSettings.l("bank.heist.minVault")) return "この金庫には、盗むほどのお金がまだありません";
        return null;
    }

    /** aid = 仲間(ギャングNPCのスキル)による助け(0〜3。道具の手がかり・やり直し回数が増える)。 */
    public synchronized Jobs.Res startHeist(String uuid, String branchId, long seed, int aid, long now) {
        String why = heistBlock(uuid, branchId, now);
        if (why != null) return new Jobs.Res(false, why, "", 0);
        heists.put(uuid, new Heist(branchId, new Rng(seed), Math.max(0, Math.min(3, aid))));
        results.remove(uuid);
        return new Jobs.Res(true, "金庫破りを始めます", "", 0);
    }

    public synchronized List<String> heistUsers() { return new ArrayList<>(heists.keySet()); }
    public synchronized boolean inHeist(String uuid) { return heists.containsKey(uuid); }
    public synchronized String heistBranch(String uuid) { Heist h = heists.get(uuid); return h == null ? "" : h.branchId; }
    public synchronized TrainGames.Frame heistFrame(String uuid) { Heist h = heists.get(uuid); return h == null ? null : h.frame(); }

    public synchronized TrainGames.Frame heistInput(String uuid, String arg, long now) {
        Heist h = heists.get(uuid);
        if (h == null) return null;
        h.input(arg);
        if (h.done) finish(uuid, h, now);
        return h.frame();
    }

    /** 途中でやめた・離れた: 失敗として扱う(罰金は軽め)。 */
    public synchronized void heistAbort(String uuid, long now) {
        Heist h = heists.get(uuid);
        if (h == null) return;
        h.done = true; h.ok = false; h.aborted = true;
        finish(uuid, h, now);
    }

    public synchronized HeistResult takeResult(String uuid) { return results.remove(uuid); }

    private void finish(String uuid, Heist h, long now) {
        heists.remove(uuid);
        Branch b = branches.get(h.branchId);
        Acct a = acct(uuid);
        a.lastHeistMs = now; saveAcct(uuid, a);
        if (b == null) { results.put(uuid, new HeistResult(false, 0, 0, h.alarms, "銀行が見つかりません", h.branchId)); return; }
        b.lastHeistMs = now; b.heists++;
        long window = TradeSettings.l("bank.heist.alarmMin") * 60_000L;
        if (h.ok) {
            double mult = Math.max(TradeSettings.get("bank.heist.minMult") / 100.0, 1.0 - TradeSettings.get("bank.heist.alarmLoss") / 100.0 * h.alarms);
            long loot = Math.round(b.vault * heistPct(b) / 100.0 * mult);
            loot = Math.min(loot, heistCap(b));
            loot = Math.min(loot, b.vault);
            b.vault -= loot;
            if (h.alarms > 0) b.alarmUntilMs = Ops.after(now, window);
            saveBranches();
            eco().deposit(uuid, loot);
            data.kpi.log("bank_heist", uuid, "", b.id, loot, "ok alarms=" + h.alarms, "game", now);
            results.put(uuid, new HeistResult(true, loot, 0, h.alarms, "金庫を開けた! " + Money.fmt(loot) + " を手に入れた" + (h.alarms > 0 ? "(警報 " + h.alarms + "回。気づかれた)" : "(誰にも気づかれなかった)"), b.id));
        } else {
            b.alarmUntilMs = Ops.after(now, window);
            long w = eco().balance(uuid), fine = Math.min(Math.min(w, TradeSettings.l("bank.heist.fineCap")), Math.round(w * TradeSettings.get("bank.heist.finePct") / 100.0 * (h.aborted ? 0.5 : 1.0)));
            if (fine > 0 && eco().withdraw(uuid, fine)) { b.vault = Math.min(vaultCap(b), b.vault + fine); } else fine = 0;
            saveBranches();
            data.kpi.log("bank_heist", uuid, "", b.id, fine, "fail", "game", now);
            results.put(uuid, new HeistResult(false, 0, fine, h.alarms, h.aborted ? "金庫破りをやめた" : "警報が鳴った! 門番に取り押さえられた" + (fine > 0 ? "(罰金 " + Money.fmt(fine) + ")" : ""), b.id));
        }
    }

    /** 金庫破りで盗める割合(%)。小さな銀行と大きな銀行で倍率が違う。 */
    public static double heistPct(Branch b) {
        return TradeSettings.get("bank.heist.pct") * TradeSettings.get("bank.heist.pctMul" + ("L".equals(b.size) ? "L" : "S")) / 100.0;
    }

    /** 金庫破り1回で盗める額の上限。小さな銀行と大きな銀行で倍率が違う。 */
    public static long heistCap(Branch b) {
        return Math.round(TradeSettings.get("bank.heist.cap") * TradeSettings.get("bank.heist.capMul" + ("L".equals(b.size) ? "L" : "S")) / 100.0);
    }

    /** この銀行の金庫に、いま挑んでいる人がいるか。 */
    public synchronized boolean heistOn(String branchId) {
        for (Heist h : heists.values()) if (h.branchId.equals(branchId)) return true;
        return false;
    }

    /** 警報が鳴っている(門番が本気で動く)か。 */
    public synchronized boolean alarmOn(String branchId, long now) { Branch b = branch(branchId); return b != null && b.alarmUntilMs > now; }

    // ------------------------------------------------------------------ 表示

    public synchronized Map<String, Object> view(String uuid, long now) {
        load();
        Acct a = acct(uuid);
        List<Object> bl = new ArrayList<>();
        for (Branch b : branches.values()) bl.add(Json.map("id", b.id, "name", b.name, "size", b.size, "built", b.built, "dim", b.dim, "x", (long) b.x, "y", (long) b.y, "z", (long) b.z));
        List<Object> hist = new ArrayList<>(a.hist);
        int rk = rankOf(a);
        long[] pn = periodNow(a, now);
        List<Object> ladder = new ArrayList<>();
        for (int r = 1; r <= LEVEL_MAX; r++)
            ladder.add(Json.map("rank", (long) r, "name", rankName(r), "rgb", (long) RANK_RGB[r - 1], "cost", rankCost(r), "pct", rankSet("pct", r), "feeMul", rankSet("feeMul", r), "loanMul", rankSet("loanMul", r), "loanPctMul", rankSet("loanPctMul", r),
                    "remote", r >= TradeSettings.i("bank.rank.remote"), "loan", r >= TradeSettings.i("bank.rank.loanMin")));
        Map<String, Object> rankInfo = Json.map("rank", (long) rk, "name", rankName(rk), "rgb", (long) RANK_RGB[rk - 1], "max", (long) LEVEL_MAX, "on", TradeSettings.i("bank.rank.on") != 0,
                "nextCost", rk >= LEVEL_MAX ? 0L : rankCost(rk + 1), "nextName", rk >= LEVEL_MAX ? "" : rankName(rk + 1), "pct", rankSet("pct", rk), "feeMul", rankSet("feeMul", rk),
                "remoteRank", (long) TradeSettings.i("bank.rank.remote"), "remoteOk", rk >= TradeSettings.i("bank.rank.remote"), "periodMin", TradeSettings.l("bank.rank.periodMin"),
                "perIn", pn[0], "perOut", pn[1], "perEst", pn[2], "perLeftMin", pn[3], "interestTotal", a.interestTotal, "cap", TradeSettings.l("bank.rank.interestCap"), "ladder", ladder);
        return Json.map("on", enabled(), "rank", rankInfo, "balance", a.bal, "wallet", eco().balance(uuid), "score", (long) a.score, "loanLimit", loanLimit(uuid), "loan", a.principal, "owed", owed(uuid, now), "overdue", a.principal > 0 && now > a.loanDueMs,
                "dueMin", a.principal > 0 ? Math.max(0, Ops.elapsed(now, a.loanDueMs)) / 60_000L : 0L, "feeDeposit", TradeSettings.get("bank.fee.deposit"), "feeWithdraw", TradeSettings.get("bank.fee.withdraw"), "feeRemote", TradeSettings.get("bank.fee.remote"),
                "interestPct", TradeSettings.get("bank.interest.pct"), "loanPct", loanPctNow(a), "branches", bl, "history", hist);
    }

    /** マイページ・タブレット用: 解禁ランク未満なら、預金額とランクの案内だけ。 */
    public synchronized Map<String, Object> viewRemote(String uuid, long now) {
        Map<String, Object> v = view(uuid, now);
        if (remoteOk(uuid)) { v.put("remoteLocked", false); return v; }
        Map<String, Object> o = Json.map("on", v.get("on"), "remoteLocked", true, "balance", v.get("balance"), "rank", v.get("rank"), "branches", v.get("branches"),
                "lockMsg", remoteBlock(uuid));
        return o;
    }

    public synchronized Map<String, Object> adminView() {
        load();
        List<Object> bl = new ArrayList<>();
        long total = 0;
        for (Branch b : branches.values()) { total += b.built ? b.vault : 0; bl.add(Json.map("id", b.id, "name", b.name, "size", b.size, "level", (long) b.level, "built", b.built, "wantBuild", b.wantBuild, "dim", b.dim, "x", (long) b.x, "y", (long) b.y, "z", (long) b.z, "rot", (long) b.rot, "vault", b.vault, "cap", vaultCap(b), "heists", b.heists)); }
        long deposits = 0, loans = 0, interest = 0, borrowers = 0; int n = 0;
        long[] rc = new long[LEVEL_MAX + 1], rd = new long[LEVEL_MAX + 1];
        for (String id : data.store.ids(Store.NS_BANK)) {
            Acct a = acct(id); deposits += a.bal; loans += a.principal; n++; interest += a.interestTotal; if (a.principal > 0) borrowers++;
            int r = Math.max(1, Math.min(LEVEL_MAX, a.rank)); rc[r]++; rd[r] += a.bal;
        }
        List<Object> ranks = new ArrayList<>();
        for (int r = 1; r <= LEVEL_MAX; r++) ranks.add(Json.map("rank", (long) r, "name", rankName(r), "accounts", rc[r], "deposits", rd[r]));
        return Json.map("branches", bl, "vaultTotal", total, "deposits", deposits, "loans", loans, "accounts", (long) n,
                "borrowers", borrowers, "interestTotal", interest, "ranks", ranks);
    }

    // ================================================================== 金庫破りのミニゲーム(3段階)

    /** 警報を切る(配線の推理)→鍵開け(ピンの順番)→暗証(数当て)。サーバーが答えを持つ。警報の回数で取り分が減り、上限を超えると失敗。 */
    static final class Heist {
        static final String[] COLORS = {"赤", "青", "緑", "黄", "白"};
        final String branchId; final Rng rng; final int aid;
        int stage, alarms, aliveCount;
        boolean done, ok, aborted;
        // 1: 配線
        List<String> perm = new ArrayList<>(); int target; final List<String> clues = new ArrayList<>(); final Set<Integer> cut = new HashSet<>();
        // 2: 鍵
        List<Integer> lock = new ArrayList<>(); final List<Integer> guess = new ArrayList<>(); int tries; String lastFeedback = "";
        // 3: 暗証
        int code, cur = 50, lo, hi; int codeTries; String codeHint = "";

        Heist(String branchId, Rng rng, int aid) { this.branchId = branchId; this.rng = rng; this.aid = aid; setupWires(); }

        int maxAlarm() { return (int) TradeSettings.l("bank.heist.maxAlarm"); }

        void alarm() { alarms++; if (alarms >= maxAlarm()) { done = true; ok = false; } }

        // ---- 配線
        interface Pred { boolean test(List<String> p, int i); }

        void setupWires() {
            perm = new ArrayList<>(Arrays.asList(COLORS)); Collections.shuffle(perm, new java.util.Random(rng.nextLong()));
            target = rng.nextInt(5);
            clues.clear(); cut.clear();
            List<String[]> labels = new ArrayList<>(); List<Pred> preds = new ArrayList<>();
            for (int c = 0; c < 5; c++) {
                final String col = COLORS[c];
                preds.add((p, i) -> i > p.indexOf(col)); labels.add(new String[]{"切る線は、" + col + "より右にある", col});
                preds.add((p, i) -> i < p.indexOf(col)); labels.add(new String[]{"切る線は、" + col + "より左にある", col});
                preds.add((p, i) -> !p.get(i).equals(col)); labels.add(new String[]{"切る線は、" + col + "ではない", col});
                preds.add((p, i) -> Math.abs(i - p.indexOf(col)) == 1); labels.add(new String[]{"切る線は、" + col + "のとなりにある", col});
            }
            preds.add((p, i) -> i == 0 || i == 4); labels.add(new String[]{"切る線は、端にある", ""});
            preds.add((p, i) -> i != 0 && i != 4); labels.add(new String[]{"切る線は、端ではない", ""});
            preds.add((p, i) -> i % 2 == 0); labels.add(new String[]{"切る線は、左から奇数番目(1・3・5)", ""});
            preds.add((p, i) -> i % 2 == 1); labels.add(new String[]{"切る線は、左から偶数番目(2・4)", ""});
            List<Integer> order = new ArrayList<>(); for (int i = 0; i < preds.size(); i++) order.add(i);
            Collections.shuffle(order, new java.util.Random(rng.nextLong()));
            List<Integer> alive = new ArrayList<>(Arrays.asList(0, 1, 2, 3, 4));
            for (int k : order) {
                if (alive.size() <= 1) break;
                if (!preds.get(k).test(perm, target)) continue;
                List<Integer> next = new ArrayList<>();
                for (int i : alive) if (preds.get(k).test(perm, i)) next.add(i);
                if (next.size() < alive.size()) { alive = next; clues.add(labels.get(k)[0]); }
            }
            if (alive.size() > 1) { clues.add("切る線は、左から " + (target + 1) + "番目"); alive = new ArrayList<>(Arrays.asList(target)); }
            aliveCount = alive.size();
        }

        // ---- 鍵
        void setupLock() {
            lock = new ArrayList<>(Arrays.asList(1, 2, 3, 4)); Collections.shuffle(lock, new java.util.Random(rng.nextLong()));
            guess.clear(); tries = (int) TradeSettings.l("bank.heist.lockTries") + aid; lastFeedback = "";
        }

        void setupCode() {
            code = 1 + rng.nextInt(100); lo = 1; hi = 100; cur = 50; codeTries = (int) TradeSettings.l("bank.heist.codeTries") + aid; codeHint = "";
        }

        void input(String arg) {
            if (done || arg == null) return;
            if (stage == 0) {
                if (!arg.startsWith("w")) return;
                int i; try { i = Integer.parseInt(arg.substring(1)); } catch (NumberFormatException e) { return; }
                if (i < 0 || i > 4 || cut.contains(i)) return;
                if (i == target) { stage = 1; setupLock(); }
                else { cut.add(i); alarm(); }
            } else if (stage == 1) {
                if (!arg.startsWith("p")) { if (arg.equals("clear")) guess.clear(); return; }
                int p; try { p = Integer.parseInt(arg.substring(1)); } catch (NumberFormatException e) { return; }
                if (p < 1 || p > 4 || guess.contains(p)) return;
                guess.add(p);
                if (guess.size() == 4) {
                    int exact = 0; for (int i = 0; i < 4; i++) if (guess.get(i).equals(lock.get(i))) exact++;
                    if (exact == 4) { stage = 2; setupCode(); }
                    else { tries--; lastFeedback = "ピンの位置が合っているのは " + exact + "本"; guess.clear(); if (tries <= 0) { alarm(); if (!done) setupLock(); } }
                }
            } else if (stage == 2) {
                switch (arg) {
                    case "-10": cur = Math.max(1, cur - 10); break;
                    case "-1": cur = Math.max(1, cur - 1); break;
                    case "+1": cur = Math.min(100, cur + 1); break;
                    case "+10": cur = Math.min(100, cur + 10); break;
                    case "ok":
                        if (cur == code) { done = true; ok = true; }
                        else { codeTries--; codeHint = cur < code ? "もっと大きい数字" : "もっと小さい数字"; if (cur < code) lo = Math.max(lo, cur + 1); else hi = Math.min(hi, cur - 1); if (codeTries <= 0) { alarm(); if (!done) setupCode(); } }
                        break;
                    default: break;
                }
            }
        }

        TrainGames.Frame frame() {
            TrainGames.Frame f = new TrainGames.Frame();
            f.title = "金庫破り(" + (stage + 1) + "/3)";
            f.done = done; f.grade = ok ? 4 - Math.min(4, alarms) : 0;
            f.lines.add("警報 " + alarms + " / " + maxAlarm() + (alarms >= maxAlarm() ? "(失敗)" : ""));
            if (done) { f.lines.add(ok ? "金庫が開いた!" : aborted ? "やめました" : "警報が鳴り響いた…"); return f; }
            if (stage == 0) {
                f.lines.add("【警報を切る】 手がかりから、切る線を1本えらぶ(まちがえると警報)");
                StringBuilder sb = new StringBuilder("左から: ");
                for (int i = 0; i < 5; i++) sb.append(i + 1).append(':').append(cut.contains(i) ? "切れた" : perm.get(i)).append("  ");
                f.lines.add(sb.toString());
                for (String c : clues) f.lines.add("・" + c);
                for (int i = 0; i < 5; i++) if (!cut.contains(i)) f.buttons.add(new TrainGames.Btn((i + 1) + "番 " + perm.get(i), "w" + i));
            } else if (stage == 1) {
                f.lines.add("【鍵を開ける】 4本のピンを、正しい順にならべる(のこり " + tries + "回)");
                f.lines.add("えらんだ順: " + (guess.isEmpty() ? "-" : guess.toString()));
                if (!lastFeedback.isEmpty()) f.lines.add(lastFeedback);
                for (int p = 1; p <= 4; p++) if (!guess.contains(p)) f.buttons.add(new TrainGames.Btn("ピン" + p, "p" + p));
                f.buttons.add(new TrainGames.Btn("えらびなおす", "clear"));
            } else {
                f.lines.add("【暗証】 1〜100のどれか(のこり " + codeTries + "回)");
                f.lines.add("いまの数字: " + cur + (codeHint.isEmpty() ? "" : "   (前の答え: " + codeHint + ")"));
                if (aid > 0) f.lines.add("仲間のヒント: " + lo + "〜" + hi + " のどれか");
                for (String s : new String[]{"-10", "-1", "+1", "+10"}) f.buttons.add(new TrainGames.Btn(s, s));
                f.buttons.add(new TrainGames.Btn("これで決める", "ok"));
            }
            return f;
        }
    }
}
