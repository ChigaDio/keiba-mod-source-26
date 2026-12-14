package com.keiba.core;

import java.util.*;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * ギャング(組織)。プレイヤーが組織を作って仲間を集め、雇った手下(NPC)に仕事を命じる。手下は5つの能力と50種類以上のスキルを持ち、
 * 訓練で育ち、信頼度で組織への忠誠が変わる。仕事は「競馬場での観戦(賭け)」「お使い」「襲撃」「取り立て」「金庫破りの手伝い」「護衛」「訓練」。
 * お金は閉じた輪にする: 賭けの元手は組織の資金から・勝ちの一部だけが組織に戻る(残りは手下の取り分として消える)、給料と訓練は資金から出る、
 * 襲撃は相手の財布の現金の一部だけ(預金は奪えない・上限・クールダウン・安全な場所を除く)、取り立ては銀行の金庫から手数料。
 * 時間はすべて営業時間の時計(Ops)。手下は「情報」だけで動く(結果は決して見ない: 賭けはみんなが見られるオッズだけで選ぶ)。
 * Minecraft に依存しない。ゲーム側(NPCの姿・移動・襲撃の演出)は mc.server.GangService。
 */
public final class Gang {
    public static final String[] ABIL = {"腕力", "敏捷", "器用", "知恵", "度胸"};
    /** 手下の役職(役職ランク1〜5)。 */
    public static final String[] NPC_RANKS = {"見習い", "下っ端", "兄貴分", "若頭", "右腕"};
    public static final int MAX_RANK = 5;
    public static String npcRankName(int r) { return NPC_RANKS[Math.max(1, Math.min(MAX_RANK, r)) - 1]; }
    /** 役職ランクに上がるのに必要な手下のレベル。 */
    public static int rankNeedLv(int rank) { return 1 + (Math.max(1, rank) - 1) * (int) TradeSettings.l("gang.rank.lvStep"); }
    /** 役職ランクごとの、賭ける額の基本。 */
    public static long rankStake(int rank) { int r = Math.max(1, Math.min(MAX_RANK, rank)); return TradeSettings.l(r == 1 ? "gang.bet.stake" : "gang.bet.stake.r" + r); }
    /** 役職ランクごとの、賭けられる券種の上限(1〜4)。 */
    public static int rankTier(int rank) { return (int) Math.max(1, Math.min(4, TradeSettings.l("gang.bet.tier.r" + Math.max(1, Math.min(MAX_RANK, rank))))); }
    /** 券種の段階(1=単勝・複勝 / 2=馬連・ワイド / 3=馬単・三連複 / 4=三連単)。 */
    public static final Enums.BetType[][] TIERS = {
        {Enums.BetType.WIN, Enums.BetType.PLACE}, {Enums.BetType.QUINELLA, Enums.BetType.WIDE},
        {Enums.BetType.EXACTA, Enums.BetType.TRIO}, {Enums.BetType.TRIFECTA}};
    /** 券種の難しさ(組み合わせの段階。当たりやすさの減りに使う)。 */
    public static int hardness(Enums.BetType t) {
        switch (t) { case WIN: case PLACE: return 0; case QUINELLA: case WIDE: return 1; case EXACTA: case TRIO: return 2; default: return 3; }
    }

    public enum Role {
        BOSS("ボス"), CAPTAIN("幹部"), MEMBER("組員");
        public final String label;
        Role(String l) { label = l; }
    }

    public enum Task {
        IDLE("待機"), WATCH("競馬場で観戦(賭け)"), ERRAND("お使い"), RAID("襲撃"), COLLECT("取り立て"), TRAIN("訓練"), AID("金庫破りの手伝い待ち"), GUARD("護衛");
        public final String label;
        Task(String l) { label = l; }
    }

    public enum Perm { INVITE, KICK, PROMOTE, HIRE, ASSIGN, TRAIN, RAID, WITHDRAW, RENAME, DISSOLVE }

    public enum Dom { RAID_WIN, RAID_LOOT, GUARD, ERR_FAST, ERR_PAY, ERR_SAFE, BET_EYE, BET_SHARE, TRUST, WAGE, COLLECT, AID, INTEL, TRAIN_FAST, TRAIN_CHEAP, ESCAPE }

    // ================================================================== スキル(56種類)

    public static final class Sk {
        public final String id, name, cat, desc; public final int abil, tier, per; public final Dom dom;
        Sk(String id, String name, String cat, int abil, int tier, Dom dom, int per, String desc) { this.id = id; this.name = name; this.cat = cat; this.abil = abil; this.tier = tier; this.dom = dom; this.per = per; this.desc = desc; }
        /** このスキルを覚えるのに必要な能力の値。 */
        public int need() { return (int) TradeSettings.l("gang.skill.need") + (int) TradeSettings.l("gang.skill.tierStep") * (tier - 1); }
    }

    private static final Map<String, Sk> SKILLS = new LinkedHashMap<>();
    private static void sk(String id, String name, String cat, int abil, int tier, Dom dom, int per, String desc) { SKILLS.put(id, new Sk(id, name, cat, abil, tier, dom, per, desc)); }
    static {
        sk("punch", "殴り込み", "戦闘", 0, 1, Dom.RAID_WIN, 2, "正面からの襲撃が成功しやすくなる");
        sk("iron", "鉄拳", "戦闘", 0, 2, Dom.RAID_LOOT, 3, "襲撃で多く奪える");
        sk("vital", "急所狙い", "戦闘", 1, 2, Dom.RAID_WIN, 3, "襲撃が成功しやすくなる");
        sk("tackle", "体当たり", "戦闘", 0, 1, Dom.RAID_WIN, 2, "襲撃が成功しやすくなる");
        sk("menace", "威嚇", "戦闘", 4, 1, Dom.RAID_LOOT, 2, "脅して、少し多く奪える");
        sk("selfdef", "護身術", "戦闘", 1, 1, Dom.GUARD, 2, "組員が襲われにくくなる");
        sk("bodyguard", "用心棒", "戦闘", 0, 3, Dom.GUARD, 4, "組員が襲われにくくなる");
        sk("sneak", "忍び足", "潜入", 1, 1, Dom.RAID_WIN, 2, "気づかれず近づける");
        sk("lock", "鍵開け", "潜入", 2, 2, Dom.AID, 5, "金庫破りの手伝いで、鍵の手がかりが増える");
        sk("disguise", "変装", "潜入", 2, 2, Dom.ESCAPE, 4, "失敗しても捕まりにくい");
        sk("lookout", "見張り", "潜入", 3, 1, Dom.AID, 3, "金庫破りの手伝いで、警報に気づける");
        sk("wallpass", "壁抜け", "潜入", 1, 3, Dom.AID, 6, "金庫破りの手伝いが、とても頼りになる");
        sk("nighteye", "闇夜の目", "潜入", 1, 2, Dom.RAID_WIN, 3, "夜の襲撃が成功しやすくなる");
        sk("getaway", "逃げ足", "潜入", 1, 1, Dom.ESCAPE, 4, "失敗しても捕まりにくい");
        sk("ask", "聞き込み", "調査", 3, 1, Dom.INTEL, 3, "情報集めが上手い");
        sk("stake", "張り込み", "調査", 3, 2, Dom.ERR_SAFE, 3, "お使いに失敗しにくい");
        sk("tail", "尾行", "調査", 1, 2, Dom.RAID_WIN, 2, "相手の動きをつかめる");
        sk("ledger", "帳簿読み", "調査", 3, 3, Dom.COLLECT, 4, "取り立てで多く取れる");
        sk("rumor", "噂集め", "調査", 4, 1, Dom.INTEL, 3, "情報集めが上手い");
        sk("sketch", "人相書き", "調査", 2, 1, Dom.ERR_SAFE, 2, "お使いに失敗しにくい");
        sk("network", "情報屋ネットワーク", "調査", 3, 3, Dom.INTEL, 5, "情報集めがとても上手い");
        sk("haggle", "値切り", "交渉", 3, 1, Dom.ERR_PAY, 3, "お使いの報酬が増える");
        sk("smooth", "口八丁", "交渉", 4, 2, Dom.ERR_PAY, 4, "お使いの報酬が増える");
        sk("dun", "取り立て", "交渉", 4, 2, Dom.COLLECT, 5, "取り立てで多く取れる");
        sk("threat", "脅し文句", "交渉", 4, 1, Dom.COLLECT, 3, "取り立てで多く取れる");
        sk("charm", "愛想笑い", "交渉", 4, 1, Dom.TRUST, 2, "信頼度が上がりやすい");
        sk("charisma", "人たらし", "交渉", 4, 3, Dom.TRUST, 4, "信頼度が上がりやすい");
        sk("bill", "手形さばき", "交渉", 3, 3, Dom.ERR_PAY, 5, "お使いの報酬が大きく増える");
        sk("eyehorse", "馬体を見る目", "賭け", 3, 1, Dom.BET_EYE, 4, "賭ける馬を選ぶ目が良くなる");
        sk("oddsread", "オッズ読み", "賭け", 3, 2, Dom.BET_EYE, 5, "賭ける馬を選ぶ目が良くなる");
        sk("pace", "展開読み", "賭け", 3, 3, Dom.BET_EYE, 6, "賭ける馬を選ぶ目がとても良くなる");
        sk("bankroll", "資金管理", "賭け", 3, 2, Dom.BET_SHARE, 3, "勝ちを多く組織に渡す");
        sk("longshot", "穴狙い", "賭け", 4, 2, Dom.BET_EYE, 3, "ときどき大穴を拾う");
        sk("withdraw", "引き際", "賭け", 4, 1, Dom.BET_SHARE, 2, "勝ちを多く組織に渡す");
        sk("luck", "ツキ", "賭け", 4, 3, Dom.BET_SHARE, 5, "勝ちを多く組織に渡す");
        sk("carry", "荷運び", "運び", 0, 1, Dom.ERR_FAST, 3, "お使いが早く終わる");
        sk("fastfoot", "早足", "運び", 1, 1, Dom.ERR_FAST, 4, "お使いが早く終わる");
        sk("shortcut", "近道", "運び", 3, 2, Dom.ERR_FAST, 5, "お使いが早く終わる");
        sk("appraise", "積み荷の目利き", "運び", 2, 2, Dom.ERR_PAY, 3, "お使いの報酬が増える");
        sk("wagon", "馬車さばき", "運び", 2, 3, Dom.ERR_FAST, 6, "お使いがとても早く終わる");
        sk("small", "小口さばき", "運び", 2, 1, Dom.ERR_PAY, 2, "お使いの報酬が増える");
        sk("night", "夜道の達人", "運び", 1, 2, Dom.ERR_SAFE, 4, "お使いに失敗しにくい");
        sk("cook", "料理", "暮らし", 2, 1, Dom.TRUST, 2, "組員の信頼度が上がりやすい");
        sk("clean", "掃除", "暮らし", 2, 1, Dom.WAGE, 3, "給料が少し安くすむ");
        sk("sew", "縫い物", "暮らし", 2, 2, Dom.WAGE, 4, "給料が安くすむ");
        sk("thrift", "節約", "暮らし", 3, 1, Dom.WAGE, 3, "給料が少し安くすむ");
        sk("nurse", "看病", "暮らし", 2, 2, Dom.TRAIN_CHEAP, 4, "訓練の費用が安くすむ");
        sk("caretaker", "世話焼き", "暮らし", 4, 2, Dom.TRUST, 3, "信頼度が上がりやすい");
        sk("early", "早起き", "暮らし", 1, 1, Dom.TRAIN_FAST, 3, "訓練が早く終わる");
        sk("silence", "口止め", "掟", 4, 1, Dom.ESCAPE, 3, "失敗しても捕まりにくい");
        sk("secretbook", "裏帳簿", "掟", 3, 3, Dom.WAGE, 5, "給料が安くすむ");
        sk("bribe", "賄賂", "掟", 4, 2, Dom.ESCAPE, 5, "失敗しても保釈金が安くすむ");
        sk("hideout", "隠れ家", "掟", 2, 3, Dom.GUARD, 5, "組員が襲われにくくなる");
        sk("advisor", "影の相談役", "掟", 3, 3, Dom.TRAIN_FAST, 5, "訓練が早く終わる");
        sk("duty", "義理堅い", "掟", 4, 2, Dom.TRUST, 4, "信頼度が上がりやすい");
        sk("code", "鉄の掟", "掟", 4, 3, Dom.TRUST, 6, "信頼度がとても上がりやすい");
    }
    public static Collection<Sk> skills() { return SKILLS.values(); }
    public static Sk skill(String id) { return SKILLS.get(id); }
    private static int domCap() { return (int) TradeSettings.l("gang.skill.cap"); }
    public static int maxSkillLv() { return (int) TradeSettings.l("gang.skill.maxLv"); }
    public static int maxLv() { return (int) TradeSettings.l("gang.lv.max"); }

    // ================================================================== データ

    public static final class Mem {
        public Role role = Role.MEMBER; public String name = ""; public long joinMs, seenMs;
        /** 手下の賭けの報告を、自分のチャットに流すか(初期はオフ)。 */
        public boolean betChat;
        Map<String, Object> toMap() { return Json.map("role", role.name(), "name", name, "joinMs", joinMs, "seenMs", seenMs, "betChat", betChat); }
        static Mem fromMap(Map<String, Object> m) { Mem x = new Mem(); x.role = Json.en(m, "role", Role.class, Role.MEMBER); x.name = Json.str(m, "name", ""); x.joinMs = Json.l(m, "joinMs", 0); x.seenMs = Json.l(m, "seenMs", 0); x.betChat = Json.b(m, "betChat", false); return x; }
    }

    public static final class Npc {
        public String id = "", name = "", target = "", arg = "";
        public int look, lv = 1, trust, unpaid, errandsToday, betsToday;
        /** 役職ランク(1〜5)。賭ける額と、賭けられる券種が変わる。ボス・幹部が決める。 */
        public int rank = 1;
        /** 観戦(賭け)で向かっている競馬場へ着く時刻(ms)。0=向かっていない。 */
        public long arriveMs;
        public long xp, hiredMs, taskStart, taskEnd, bets, wins, raids, errands, earned;
        public int[] ab = new int[5];
        public final Map<String, Integer> skills = new LinkedHashMap<>();
        public Task task = Task.IDLE;
        public final List<String> betRaces = new ArrayList<>();
        /** 賭けた内容("レースID|馬番|額")。観客として競馬場に出るときの表示に使う。 */
        public final List<String> betPicks = new ArrayList<>();
        public String dayKey = "";
        public int power() { int s = 0; for (int a : ab) s += a; return s; }
        Map<String, Object> toMap() {
            List<Object> a = new ArrayList<>(); for (int x : ab) a.add((long) x);
            Map<String, Object> sm = new LinkedHashMap<>(); for (Map.Entry<String, Integer> e : skills.entrySet()) sm.put(e.getKey(), (long) e.getValue());
            return Json.map("id", id, "name", name, "look", (long) look, "lv", (long) lv, "xp", xp, "trust", (long) trust, "unpaid", (long) unpaid, "ab", a, "skills", sm, "task", task.name(), "target", target, "arg", arg,
                    "taskStart", taskStart, "taskEnd", taskEnd, "hiredMs", hiredMs, "bets", bets, "wins", wins, "raids", raids, "errands", errands, "earned", earned, "errandsToday", (long) errandsToday, "betsToday", (long) betsToday,
                    "betRaces", new ArrayList<Object>(betRaces), "betPicks", new ArrayList<Object>(betPicks), "dayKey", dayKey, "rank", (long) rank, "arriveMs", arriveMs);
        }
        @SuppressWarnings("unchecked")
        static Npc fromMap(Map<String, Object> m) {
            Npc n = new Npc(); n.id = Json.str(m, "id", ""); n.name = Json.str(m, "name", ""); n.look = Json.i(m, "look", 0); n.lv = Math.max(1, Json.i(m, "lv", 1)); n.xp = Json.l(m, "xp", 0);
            n.trust = Json.i(m, "trust", 0); n.unpaid = Json.i(m, "unpaid", 0);
            List<Object> a = Json.list(m, "ab"); for (int i = 0; i < 5 && i < a.size(); i++) n.ab[i] = ((Number) a.get(i)).intValue();
            Map<String, Object> sm = Json.obj(m, "skills"); for (Map.Entry<String, Object> e : sm.entrySet()) if (SKILLS.containsKey(e.getKey()) && e.getValue() instanceof Number) n.skills.put(e.getKey(), ((Number) e.getValue()).intValue());
            n.task = Json.en(m, "task", Task.class, Task.IDLE); n.target = Json.str(m, "target", ""); n.arg = Json.str(m, "arg", "");
            n.taskStart = Json.l(m, "taskStart", 0); n.taskEnd = Json.l(m, "taskEnd", 0); n.hiredMs = Json.l(m, "hiredMs", 0); n.bets = Json.l(m, "bets", 0); n.wins = Json.l(m, "wins", 0);
            n.raids = Json.l(m, "raids", 0); n.errands = Json.l(m, "errands", 0); n.earned = Json.l(m, "earned", 0); n.errandsToday = Json.i(m, "errandsToday", 0); n.betsToday = Json.i(m, "betsToday", 0);
            n.rank = Math.max(1, Math.min(MAX_RANK, Json.i(m, "rank", 1))); n.arriveMs = Json.l(m, "arriveMs", 0);
            for (Object o : Json.list(m, "betRaces")) n.betRaces.add(String.valueOf(o)); for (Object o : Json.list(m, "betPicks")) n.betPicks.add(String.valueOf(o)); n.dayKey = Json.str(m, "dayKey", "");
            return n;
        }
    }

    /** 組織が出している襲撃(手下が向かっている)。 */
    public static final class RaidOp {
        public String target = "", targetName = ""; public final List<String> npcs = new ArrayList<>(); public long startMs, endMs;
        Map<String, Object> toMap() { return Json.map("target", target, "targetName", targetName, "npcs", new ArrayList<Object>(npcs), "startMs", startMs, "endMs", endMs); }
        static RaidOp fromMap(Map<String, Object> m) { RaidOp r = new RaidOp(); r.target = Json.str(m, "target", ""); r.targetName = Json.str(m, "targetName", ""); for (Object o : Json.list(m, "npcs")) r.npcs.add(String.valueOf(o)); r.startMs = Json.l(m, "startMs", 0); r.endMs = Json.l(m, "endMs", 0); return r; }
    }

    /** 手下の賭けの記録(賭けた内容・レースが終わってからの払戻と収支)。 */
    public static final class BetRec {
        public long ms, stake, payout, share, doneMs; public boolean done;
        public String npcId = "", npcName = "", instId = "", race = "", venue = "", type = "", picks = "";
        public long net() { return share - stake; }
        Map<String, Object> toMap() { return Json.map("ms", ms, "npcId", npcId, "npcName", npcName, "instId", instId, "race", race, "venue", venue, "type", type, "picks", picks, "stake", stake, "done", done, "payout", payout, "share", share, "doneMs", doneMs); }
        static BetRec fromMap(Map<String, Object> m) {
            BetRec b = new BetRec(); b.ms = Json.l(m, "ms", 0); b.npcId = Json.str(m, "npcId", ""); b.npcName = Json.str(m, "npcName", ""); b.instId = Json.str(m, "instId", ""); b.race = Json.str(m, "race", ""); b.venue = Json.str(m, "venue", "");
            b.type = Json.str(m, "type", ""); b.picks = Json.str(m, "picks", ""); b.stake = Json.l(m, "stake", 0); b.done = Json.b(m, "done", false); b.payout = Json.l(m, "payout", 0); b.share = Json.l(m, "share", 0); b.doneMs = Json.l(m, "doneMs", 0);
            return b;
        }
    }

    public static final class Org {
        public String id = "", name = "", boss = ""; public int color = 0x7A1F1F;
        public final List<BetRec> bets = new ArrayList<>();   // 新しい順
        public long treasury, rep, createdMs, raidAtMs, collectAtMs, outToday; public String outDay = "", wageDay = "", hireDay = "";
        public final Map<String, Mem> members = new LinkedHashMap<>();
        public final List<Npc> npcs = new ArrayList<>();
        public final Map<String, Long> invites = new LinkedHashMap<>();
        public final List<String> log = new ArrayList<>();
        public final Set<Integer> hired = new HashSet<>();
        public final List<RaidOp> ops = new ArrayList<>();
        public Npc npc(String id) { for (Npc n : npcs) if (n.id.equals(id)) return n; return null; }
        public int rank() { return rankOf(rep); }
        Map<String, Object> toMap() {
            Map<String, Object> mm = new LinkedHashMap<>(); for (Map.Entry<String, Mem> e : members.entrySet()) mm.put(e.getKey(), e.getValue().toMap());
            List<Object> nl = new ArrayList<>(); for (Npc n : npcs) nl.add(n.toMap());
            Map<String, Object> inv = new LinkedHashMap<>(); for (Map.Entry<String, Long> e : invites.entrySet()) inv.put(e.getKey(), e.getValue());
            List<Object> hl = new ArrayList<>(); for (int h : hired) hl.add((long) h);
            List<Object> ol = new ArrayList<>(); for (RaidOp r : ops) ol.add(r.toMap());
            List<Object> bl = new ArrayList<>(); for (BetRec b : bets) bl.add(b.toMap());
            return Json.map("id", id, "name", name, "boss", boss, "color", (long) color, "treasury", treasury, "rep", rep, "createdMs", createdMs, "raidAtMs", raidAtMs, "collectAtMs", collectAtMs, "outToday", outToday, "outDay", outDay,
                    "wageDay", wageDay, "hireDay", hireDay, "members", mm, "npcs", nl, "invites", inv, "log", new ArrayList<Object>(log), "hired", hl, "ops", ol, "bets", bl);
        }
        @SuppressWarnings("unchecked")
        static Org fromMap(Map<String, Object> m) {
            Org o = new Org(); o.id = Json.str(m, "id", ""); o.name = Json.str(m, "name", ""); o.boss = Json.str(m, "boss", ""); o.color = Json.i(m, "color", 0x7A1F1F); o.treasury = Json.l(m, "treasury", 0); o.rep = Json.l(m, "rep", 0);
            o.createdMs = Json.l(m, "createdMs", 0); o.raidAtMs = Json.l(m, "raidAtMs", 0); o.collectAtMs = Json.l(m, "collectAtMs", 0); o.outToday = Json.l(m, "outToday", 0); o.outDay = Json.str(m, "outDay", "");
            o.wageDay = Json.str(m, "wageDay", ""); o.hireDay = Json.str(m, "hireDay", "");
            for (Map.Entry<String, Object> e : Json.obj(m, "members").entrySet()) o.members.put(e.getKey(), Mem.fromMap(Json.obj0(e.getValue())));
            for (Object x : Json.list(m, "npcs")) { Npc n = Npc.fromMap(Json.obj0(x)); if (!n.id.isEmpty()) o.npcs.add(n); }
            for (Map.Entry<String, Object> e : Json.obj(m, "invites").entrySet()) if (e.getValue() instanceof Number) o.invites.put(e.getKey(), ((Number) e.getValue()).longValue());
            for (Object x : Json.list(m, "log")) o.log.add(String.valueOf(x));
            for (Object x : Json.list(m, "hired")) if (x instanceof Number) o.hired.add(((Number) x).intValue());
            for (Object x : Json.list(m, "ops")) o.ops.add(RaidOp.fromMap(Json.obj0(x)));
            for (Object x : Json.list(m, "bets")) o.bets.add(BetRec.fromMap(Json.obj0(x)));
            return o;
        }
    }

    public static final class Notice {
        public final String uuid, text;
        Notice(String u, String t) { uuid = u; text = t; }
    }

    /** 雇える候補(1営業日ごとに入れ替わる)。 */
    public static final class Recruit {
        public int idx, look; public String name = ""; public int[] ab = new int[5]; public final Map<String, Integer> skills = new LinkedHashMap<>(); public long cost;
    }

    /** 賭けの窓口(Scheduler につなぐ)。 */
    public interface Bettor {
        List<Scheduler.OpenRace> open(long now);
        /** 馬券を買う。成功なら null、失敗なら理由。 */
        String buy(String instId, String id, String name, Enums.BetType type, int[] picks, long amount, long now);
        /** そのレースのいま: 0=もう終わった(またはない) / 1=馬券を売っている / 2=売り終わって進行中 */
        default int state(String instId, long now) { return 1; }
        /** そのレースの、その人(id)の馬券の {賭け合計, 払戻合計}。レースがまだ終わっていなければ null。 */
        default long[] result(String instId, String id) { return null; }
    }

    // ================================================================== 状態

    private final GameData data;
    public Economy eco;
    public Bettor bettor;
    /** ゲーム側が設定: いまオンラインか・安全な場所にいるか・オンラインの人の一覧。 */
    public Predicate<String> online = u -> true;
    public Predicate<String> safe = u -> false;
    /** ゲーム側が設定: その競馬場に手下が行けるか(建築の途中・建っていないなら false)。 */
    public Predicate<String> venueOk = v -> true;
    public Supplier<List<String>> onlineList = ArrayList::new;
    private boolean loaded;
    private long seq;
    private String lastDay = "";
    private final Map<String, Org> orgs = new LinkedHashMap<>();
    private final Map<String, String> memberOrg = new HashMap<>();
    private final Map<String, Long> raided = new HashMap<>(), leftAt = new HashMap<>();

    public Gang(GameData data) { this.data = data; }

    private Economy eco() { Economy e = eco; if (e == null) { e = new Economy(data.store); eco = e; } return e; }
    public static boolean enabled() { return TradeSettings.i("gang.on") != 0; }
    public static String label() { String[] l = {"組織", "一家", "商会"}; return l[Math.max(0, Math.min(2, TradeSettings.i("gang.label")))]; }
    private static long H(long h) { return h * 3_600_000L; }
    private static long M(long m) { return m * 60_000L; }

    // ================================================================== 保存

    private synchronized void load() {
        if (loaded) return;
        loaded = true;
        Map<String, Object> m = data.store.getMap(Store.NS_META, "gang");
        if (m != null) {
            seq = Json.l(m, "seq", 0); lastDay = Json.str(m, "lastDay", "");
            for (Map.Entry<String, Object> e : Json.obj(m, "raided").entrySet()) if (e.getValue() instanceof Number) raided.put(e.getKey(), ((Number) e.getValue()).longValue());
            for (Map.Entry<String, Object> e : Json.obj(m, "leftAt").entrySet()) if (e.getValue() instanceof Number) leftAt.put(e.getKey(), ((Number) e.getValue()).longValue());
        }
        for (String id : data.store.ids(Store.NS_GANG)) {
            Map<String, Object> om = data.store.getMap(Store.NS_GANG, id);
            if (om == null) continue;
            Org o = Org.fromMap(om);
            if (o.id.isEmpty()) continue;
            orgs.put(o.id, o);
            for (String u : o.members.keySet()) memberOrg.put(u, o.id);
        }
    }

    private void saveMeta() {
        Map<String, Object> r = new LinkedHashMap<>(), l = new LinkedHashMap<>();
        for (Map.Entry<String, Long> e : raided.entrySet()) r.put(e.getKey(), e.getValue());
        for (Map.Entry<String, Long> e : leftAt.entrySet()) l.put(e.getKey(), e.getValue());
        data.store.putMap(Store.NS_META, "gang", Json.map("seq", seq, "lastDay", lastDay, "raided", r, "leftAt", l));
    }

    private void save(Org o) { data.store.putMap(Store.NS_GANG, o.id, o.toMap()); }

    /** 手下の賭けの報告は、「賭けの報告をチャットで受け取る」にした組員にだけ送る(初期はオフ)。 */
    private void tellBet(Org o, String text) { for (Map.Entry<String, Mem> e : o.members.entrySet()) if (e.getValue().betChat) tell(e.getKey(), text); }

    private void say(Org o, String line, long now) { o.log.add(0, line); while (o.log.size() > 30) o.log.remove(o.log.size() - 1); }

    // ================================================================== 照会

    public synchronized Org org(String id) { load(); return orgs.get(id); }
    public synchronized Org orgOf(String uuid) { load(); String id = memberOrg.get(uuid); return id == null ? null : orgs.get(id); }
    public synchronized List<Org> orgs() { load(); return new ArrayList<>(orgs.values()); }
    public synchronized Role roleOf(String uuid) { Org o = orgOf(uuid); if (o == null) return null; Mem m = o.members.get(uuid); return m == null ? null : m.role; }

    public static boolean can(Role r, Perm p) {
        if (r == null) return false;
        if (r == Role.BOSS) return true;
        if (r == Role.CAPTAIN) return p == Perm.INVITE || p == Perm.KICK || p == Perm.HIRE || p == Perm.ASSIGN || p == Perm.TRAIN || p == Perm.RAID;
        return false;
    }

    public static int rankOf(long rep) {
        long step = Math.max(10, TradeSettings.l("gang.rank.step"));
        long[] need = {0, step, step * 4, step * 12, step * 30};
        int r = 1;
        for (int i = 1; i < need.length; i++) if (rep >= need[i]) r = i + 1;
        return r;
    }
    public static long repForRank(int rank) { long step = Math.max(10, TradeSettings.l("gang.rank.step")); long[] need = {0, step, step * 4, step * 12, step * 30}; return need[Math.max(1, Math.min(5, rank)) - 1]; }
    public static final String[] RANK_NAME = {"駆け出し", "新興", "一目置かれる", "大物", "伝説"};
    public static String rankName(int r) { return RANK_NAME[Math.max(1, Math.min(5, r)) - 1]; }
    public static int slots(Org o) { return Math.min((int) TradeSettings.l("gang.npc.max"), (int) TradeSettings.l("gang.npc.baseSlots") + o.rank() - 1); }
    public static int skillSlots(Npc n) { return Math.min(12, 3 + n.lv / 3); }

    /** 手下の、ある効果の合計(%)。上限あり。 */
    public static int mod(Npc n, Dom d) {
        int s = 0;
        for (Map.Entry<String, Integer> e : n.skills.entrySet()) { Sk k = SKILLS.get(e.getKey()); if (k != null && k.dom == d) s += k.per * e.getValue(); }
        return Math.min(domCap(), s);
    }
    public static int mod(Collection<Npc> ns, Dom d) { int s = 0; for (Npc n : ns) s += mod(n, d); return Math.min(domCap() * 2, s); }

    /** 組織の守り(襲われにくさ・%)。待機・観戦・護衛の手下が守る(護衛は2倍)。 */
    public static int defense(Org o) {
        int s = 0;
        for (Npc n : o.npcs) if (n.task == Task.IDLE || n.task == Task.WATCH || n.task == Task.GUARD) s += mod(n, Dom.GUARD) * (n.task == Task.GUARD ? 2 : 1);
        return Math.min(40, s);
    }

    public static long wageOf(Npc n) {
        double w = TradeSettings.get("gang.wage") * (1 + n.lv * TradeSettings.get("gang.wage.lvPct") / 100.0) * (1 + (Math.max(1, n.rank) - 1) * TradeSettings.get("gang.rank.wagePct") / 100.0)
                * (1 - Math.min(50, mod(n, Dom.WAGE)) / 100.0);
        return Math.round(w);
    }

    private static long roundUnit(long v) { long u = Math.max(1, Betting.unit()); return ((v + u - 1) / u) * u; }

    // ================================================================== 組織の運営

    private Jobs.Res no(String s) { return new Jobs.Res(false, s, "", 0); }
    private Jobs.Res ok(String s) { return new Jobs.Res(true, s, "", 0); }
    private Jobs.Res ok(String s, String id) { return new Jobs.Res(true, s, id, 0); }

    public synchronized Jobs.Res create(String uuid, String pname, String name, int color, long now) {
        load();
        if (!enabled()) return no("いまは作れません");
        name = name == null ? "" : name.trim();
        if (name.isEmpty() || name.length() > TradeSettings.l("gang.name.max")) return no("名前は1〜" + TradeSettings.l("gang.name.max") + "文字です");
        if (memberOrg.containsKey(uuid)) return no("もう" + label() + "に入っています");
        for (Org x : orgs.values()) if (x.name.equals(name)) return no("その名前は使われています");
        Long left = leftAt.get(uuid);
        if (left != null && Ops.elapsed(left, now) < H(TradeSettings.l("gang.join.cdH"))) return no("抜けたばかりです。しばらく待ってください");
        long cost = TradeSettings.l("gang.create.cost");
        if (cost > 0 && !eco().withdraw(uuid, cost)) return no("所持金が足りません(" + Money.fmt(cost) + ")");
        Org o = new Org();
        o.id = "g" + (++seq); o.name = name; o.boss = uuid; o.createdMs = now;
        o.color = color > 0 ? (color & 0xFFFFFF) : 0x400000 + (name.hashCode() & 0xBFBFBF);
        Mem m = new Mem(); m.role = Role.BOSS; m.name = pname; m.joinMs = now; m.seenMs = now; o.members.put(uuid, m);
        orgs.put(o.id, o); memberOrg.put(uuid, o.id);
        say(o, pname + " が「" + name + "」を立ち上げた", now);
        save(o); saveMeta();
        data.kpi.log("gang_create", uuid, pname, o.id, cost, name, "game", now);
        return ok(label() + "「" + name + "」を作りました", o.id);
    }

    public synchronized void touch(String uuid, long now) {
        Org o = orgOf(uuid);
        if (o == null) return;
        Mem m = o.members.get(uuid);
        if (m != null && now - m.seenMs > 30_000L) { m.seenMs = now; save(o); }
    }

    public synchronized Jobs.Res invite(String uuid, String target, long now) {
        Org o = orgOf(uuid);
        if (o == null || !can(roleOf(uuid), Perm.INVITE)) return no("誘う権限がありません");
        if (target == null || target.isEmpty() || memberOrg.containsKey(target)) return no("その人は、もう" + label() + "に入っています");
        if (o.members.size() >= TradeSettings.l("gang.member.max")) return no("人数がいっぱいです");
        o.invites.put(target, Ops.after(now, H(24)));
        save(o);
        return ok("誘いを送りました(24時間のあいだ有効)");
    }

    /** この人宛ての誘い。 */
    public synchronized List<Org> invitesFor(String uuid, long now) {
        load();
        List<Org> l = new ArrayList<>();
        for (Org o : orgs.values()) { Long e = o.invites.get(uuid); if (e != null && e > now) l.add(o); }
        return l;
    }

    public synchronized Jobs.Res accept(String uuid, String pname, String orgId, long now) {
        load();
        Org o = orgs.get(orgId);
        if (o == null) return no("その" + label() + "はありません");
        Long exp = o.invites.get(uuid);
        if (exp == null || exp <= now) return no("誘いが届いていないか、期限が切れています");
        if (memberOrg.containsKey(uuid)) return no("もう" + label() + "に入っています");
        if (o.members.size() >= TradeSettings.l("gang.member.max")) return no("人数がいっぱいです");
        Long left = leftAt.get(uuid);
        if (left != null && Ops.elapsed(left, now) < H(TradeSettings.l("gang.join.cdH"))) return no("抜けたばかりです。しばらく待ってください");
        o.invites.remove(uuid);
        Mem m = new Mem(); m.name = pname; m.joinMs = now; m.seenMs = now; o.members.put(uuid, m); memberOrg.put(uuid, o.id);
        say(o, pname + " が仲間に加わった", now);
        save(o);
        return ok("「" + o.name + "」に入りました");
    }

    public synchronized Jobs.Res decline(String uuid, String orgId) {
        Org o = org(orgId);
        if (o != null && o.invites.remove(uuid) != null) save(o);
        return ok("断りました");
    }

    private void removeMember(Org o, String uuid, long now) {
        o.members.remove(uuid); memberOrg.remove(uuid); leftAt.put(uuid, now);
        o.invites.remove(uuid);
    }

    public synchronized Jobs.Res leave(String uuid, long now) {
        Org o = orgOf(uuid);
        if (o == null) return no("入っていません");
        Mem m = o.members.get(uuid);
        if (m.role == Role.BOSS && o.members.size() > 1) return no("ボスは、先に別の人にボスを譲ってください");
        if (o.members.size() == 1) return dissolveInternal(o, uuid, now);
        removeMember(o, uuid, now);
        say(o, m.name + " が抜けた", now);
        save(o); saveMeta();
        return ok("抜けました");
    }

    public synchronized Jobs.Res kick(String uuid, String target, long now) {
        Org o = orgOf(uuid);
        if (o == null || !can(roleOf(uuid), Perm.KICK)) return no("追い出す権限がありません");
        Mem t = o.members.get(target);
        if (t == null || target.equals(uuid)) return no("その人は組員ではありません");
        if (t.role == Role.BOSS || (t.role == Role.CAPTAIN && roleOf(uuid) != Role.BOSS)) return no("その人は追い出せません");
        removeMember(o, target, now);
        say(o, t.name + " が追い出された", now);
        save(o); saveMeta();
        return ok(t.name + " を追い出しました");
    }

    public synchronized Jobs.Res promote(String uuid, String target, Role role, long now) {
        Org o = orgOf(uuid);
        if (o == null || !can(roleOf(uuid), Perm.PROMOTE)) return no("役職を変える権限がありません");
        Mem t = o.members.get(target);
        if (t == null || role == null || role == Role.BOSS || t.role == Role.BOSS) return no("その人の役職は変えられません");
        t.role = role;
        say(o, t.name + " が" + role.label + "になった", now);
        save(o);
        return ok(t.name + " を" + role.label + "にしました");
    }

    public synchronized Jobs.Res transfer(String uuid, String target, long now) {
        Org o = orgOf(uuid);
        if (o == null || roleOf(uuid) != Role.BOSS) return no("ボスだけができます");
        Mem t = o.members.get(target);
        if (t == null || target.equals(uuid)) return no("その人は組員ではありません");
        o.members.get(uuid).role = Role.CAPTAIN; t.role = Role.BOSS; o.boss = target;
        say(o, t.name + " が新しいボスになった", now);
        save(o);
        return ok(t.name + " にボスを譲りました");
    }

    public synchronized Jobs.Res rename(String uuid, String name, long now) {
        Org o = orgOf(uuid);
        if (o == null || !can(roleOf(uuid), Perm.RENAME)) return no("名前を変える権限がありません");
        name = name == null ? "" : name.trim();
        if (name.isEmpty() || name.length() > TradeSettings.l("gang.name.max")) return no("名前は1〜" + TradeSettings.l("gang.name.max") + "文字です");
        for (Org x : orgs.values()) if (x != o && x.name.equals(name)) return no("その名前は使われています");
        o.name = name; save(o);
        return ok("名前を変えました");
    }

    private Jobs.Res dissolveInternal(Org o, String uuid, long now) {
        // 資金は、組員で等分(端数はボス)
        int n = Math.max(1, o.members.size());
        long each = o.treasury / n, rest = o.treasury - each * n;
        for (String u : new ArrayList<>(o.members.keySet())) { long g = each + (u.equals(o.boss) ? rest : 0); if (g > 0) eco().deposit(u, g); memberOrg.remove(u); if (!u.equals(uuid)) leftAt.put(u, now); }
        orgs.remove(o.id);
        data.store.delete(Store.NS_GANG, o.id);
        leftAt.put(uuid, now);
        saveMeta();
        data.kpi.log("gang_dissolve", uuid, "", o.id, o.treasury, o.name, "game", now);
        return ok("「" + o.name + "」を解散しました(資金は組員で分けました。手下は去りました)");
    }

    public synchronized Jobs.Res dissolve(String uuid, long now) {
        Org o = orgOf(uuid);
        if (o == null || !can(roleOf(uuid), Perm.DISSOLVE)) return no("解散できるのはボスだけです");
        return dissolveInternal(o, uuid, now);
    }

    public synchronized Jobs.Res donate(String uuid, long amount, long now) {
        Org o = orgOf(uuid);
        if (o == null) return no("入っていません");
        if (amount <= 0) return no("金額が正しくありません");
        if (!eco().withdraw(uuid, amount)) return no("所持金が足りません");
        o.treasury += amount; o.rep += Math.max(0, amount / Math.max(1, TradeSettings.l("gang.hire.cost")));
        say(o, o.members.get(uuid).name + " が " + Money.fmt(amount) + " を入れた", now);
        save(o);
        return ok(Money.fmt(amount) + " を資金に入れました");
    }

    public synchronized Jobs.Res withdrawTreasury(String uuid, long amount, long now) {
        Org o = orgOf(uuid);
        if (o == null || !can(roleOf(uuid), Perm.WITHDRAW)) return no("資金を引き出せるのはボスだけです");
        if (amount <= 0 || amount > o.treasury) return no("資金が足りません");
        String day = Ops.dayKey(now);
        if (!day.equals(o.outDay)) { o.outDay = day; o.outToday = 0; }
        long lim = TradeSettings.l("gang.treasury.dailyOut");
        if (lim > 0 && o.outToday + amount > lim) return no("1日に引き出せる額は " + Money.fmt(lim) + " までです(あと " + Money.fmt(Math.max(0, lim - o.outToday)) + ")");
        o.outToday += amount; o.treasury -= amount; eco().deposit(uuid, amount);
        say(o, o.members.get(uuid).name + " が資金から " + Money.fmt(amount) + " を引き出した", now);
        save(o);
        return ok(Money.fmt(amount) + " を引き出しました");
    }

    // ================================================================== 手下の雇用

    private static final String[] SUR = {"黒木", "鬼塚", "神崎", "霧島", "剣持", "狭間", "八代", "東雲", "久世", "鷹宮", "烏丸", "牙城", "三嶋", "二階堂", "武藏", "灰原", "朱雀", "玄野", "刃渡", "石動", "荒神", "夜叉丸", "獅子倉", "鳴海", "雷門", "蛇目", "斑鳩", "藤堂", "鉄", "影山"};
    private static final String[] GIV = {"源", "龍", "剛", "凛", "仁", "蓮", "隼", "葵", "圭", "烈", "誠", "岳", "一", "彰", "櫂", "悠", "兵衛", "弦", "巌", "瞬", "颯", "達", "玄", "朔", "昴", "宗", "忍", "透", "彦", "鋼"};

    private static String nameOf(Rng r) { return SUR[r.nextInt(SUR.length)] + " " + GIV[r.nextInt(GIV.length)]; }

    /** 手下の見た目を決める数(姿は自動で作られる): 肌4・髪色6・髪型4・服8・帽子5・小物4。 */
    public static int[] lookParts(int look) { return new int[]{look & 3, (look >> 2) & 7, (look >> 5) & 3, (look >> 7) & 7, (look >> 10) & 7, (look >> 13) & 3}; }
    public static int makeLook(Rng r) { return r.nextInt(4) | (r.nextInt(6) << 2) | (r.nextInt(4) << 5) | (r.nextInt(8) << 7) | (r.nextInt(5) << 10) | (r.nextInt(4) << 13); }

    private static long seedOf(String a, String b, int i) { long h = 1125899906842597L; for (char c : (a + "|" + b + "|" + i).toCharArray()) h = 31 * h + c; return h; }

    public synchronized List<Recruit> recruits(String orgId, long now) {
        Org o = org(orgId);
        List<Recruit> l = new ArrayList<>();
        if (o == null) return l;
        String day = Ops.dayKey(now);
        int pool = (int) TradeSettings.l("gang.hire.pool");
        for (int i = 0; i < pool; i++) {
            Rng r = new Rng(seedOf(o.id, day, i));
            Recruit c = new Recruit(); c.idx = i; c.name = nameOf(r); c.look = makeLook(r);
            for (int k = 0; k < 5; k++) c.ab[k] = r.nextInt(10, 45);
            int spec = r.nextInt(5); c.ab[spec] = Math.min(100, c.ab[spec] + r.nextInt(20, 36));
            List<Sk> ok = new ArrayList<>();
            for (Sk s : SKILLS.values()) if (s.tier == 1 && c.ab[s.abil] >= s.need()) ok.add(s);
            int n = r.nextInt(0, 3);
            for (int k = 0; k < n && !ok.isEmpty(); k++) { Sk s = ok.remove(r.nextInt(ok.size())); c.skills.put(s.id, 1); }
            int pw = 0; for (int a : c.ab) pw += a;
            c.cost = Math.round(TradeSettings.get("gang.hire.cost") * (1 + pw / 250.0) / 10_000.0) * 10_000L;
            l.add(c);
        }
        return l;
    }

    public synchronized Jobs.Res hire(String uuid, int idx, long now) {
        Org o = orgOf(uuid);
        if (o == null || !can(roleOf(uuid), Perm.HIRE)) return no("雇う権限がありません");
        String day = Ops.dayKey(now);
        if (!day.equals(o.hireDay)) { o.hireDay = day; o.hired.clear(); }
        if (o.hired.contains(idx)) return no("その人は、もう雇いました");
        if (o.npcs.size() >= slots(o)) return no("手下は今 " + slots(o) + " 人までです(ランクが上がると増えます)");
        Recruit c = null;
        for (Recruit x : recruits(o.id, now)) if (x.idx == idx) c = x;
        if (c == null) return no("その候補はいません");
        if (o.treasury < c.cost) return no("資金が足りません(" + Money.fmt(c.cost) + ")");
        o.treasury -= c.cost; o.hired.add(idx);
        Npc n = new Npc(); n.id = "n" + (++seq); n.name = c.name; n.look = c.look; n.ab = c.ab.clone(); n.skills.putAll(c.skills);
        n.trust = (int) TradeSettings.l("gang.trust.start"); n.hiredMs = now; n.dayKey = day;
        o.npcs.add(n);
        say(o, "手下の " + n.name + " を雇った(" + Money.fmt(c.cost) + ")", now);
        save(o); saveMeta();
        data.kpi.log("gang_hire", uuid, "", o.id, c.cost, n.name, "game", now);
        return ok(n.name + " を雇いました", n.id);
    }

    public synchronized Jobs.Res fire(String uuid, String npcId, long now) {
        Org o = orgOf(uuid);
        if (o == null || !can(roleOf(uuid), Perm.HIRE)) return no("権限がありません");
        Npc n = o.npc(npcId);
        if (n == null) return no("その手下はいません");
        if (busyInRaid(o, n)) return no("襲撃に出ているあいだは辞めさせられません");
        o.npcs.remove(n); say(o, n.name + " を辞めさせた", now); save(o);
        return ok(n.name + " は去りました");
    }

    private boolean busyInRaid(Org o, Npc n) { for (RaidOp r : o.ops) if (r.npcs.contains(n.id)) return true; return false; }

    // ================================================================== 仕事の命令

    private boolean free(Npc n) { return n.task == Task.IDLE || n.task == Task.WATCH || n.task == Task.GUARD || n.task == Task.AID; }

    private void newDay(Npc n, String day) { if (!day.equals(n.dayKey)) { n.dayKey = day; n.errandsToday = 0; n.betsToday = 0; } }

    public synchronized Jobs.Res assign(String uuid, String npcId, Task task, long now) {
        Org o = orgOf(uuid);
        if (o == null || !can(roleOf(uuid), Perm.ASSIGN)) return no("命令する権限がありません");
        Npc n = o.npc(npcId);
        if (n == null) return no("その手下はいません");
        newDay(n, Ops.dayKey(now));
        if (!free(n)) return no(n.name + " は今、" + n.task.label + "の最中です");
        if (n.task == Task.WATCH && task != Task.WATCH) { n.target = ""; n.arg = ""; n.arriveMs = 0; }   // 観戦をやめる(向かっている途中ならやめる)
        switch (task) {
            case IDLE: case GUARD: n.task = task; n.taskEnd = 0; break;
            case WATCH:
                if (TradeSettings.i("gang.bet.on") == 0) return no("賭けは、いま止まっています");
                n.task = Task.WATCH; n.taskEnd = 0; break;
            case AID: n.task = Task.AID; n.taskStart = now; n.taskEnd = Ops.after(now, M(20)); break;
            case ERRAND: {
                if (n.errandsToday >= TradeSettings.l("gang.errand.perDay")) return no(n.name + " は、今日はもうお使いに行きました");
                n.task = Task.ERRAND; n.taskStart = now; n.taskEnd = Ops.after(now, errandMs(n)); break;
            }
            default: return no("その命令はここでは出せません");
        }
        save(o);
        return ok(n.name + " に「" + n.task.label + "」を命じました");
    }

    /** 手下の役職ランクを変える(ボス・幹部)。上げるには、手下のレベルが足りていること。 */
    public synchronized Jobs.Res setRank(String uuid, String npcId, int rank, long now) {
        Org o = orgOf(uuid);
        if (o == null || !can(roleOf(uuid), Perm.ASSIGN)) return no("役職を決める権限がありません");
        Npc n = o.npc(npcId);
        if (n == null) return no("その手下はいません");
        if (rank < 1 || rank > MAX_RANK) return no("役職ランクは 1〜" + MAX_RANK + " です");
        if (rank == n.rank) return no(n.name + " はもう「" + npcRankName(rank) + "」です");
        if (rank > n.rank && n.lv < rankNeedLv(rank)) return no("「" + npcRankName(rank) + "」になるには、レベル " + rankNeedLv(rank) + " が要ります(" + n.name + " は Lv" + n.lv + ")");
        boolean up = rank > n.rank;
        n.rank = rank;
        say(o, n.name + " は「" + npcRankName(rank) + "」になった" + (up ? "" : "(降格)"), now);
        save(o);
        return ok(n.name + " を「" + npcRankName(rank) + "」にしました(賭ける額 " + Money.fmt(rankStake(rank)) + "・給料 " + Money.fmt(wageOf(n)) + ")");
    }

    private long errandMs(Npc n) { return Math.max(M(1), Math.round(M(TradeSettings.l("gang.errand.min")) * (1 - Math.min(50, mod(n, Dom.ERR_FAST)) / 100.0))); }

    /** その手下がそのスキルを(次のレベルへ)訓練できない理由。できるなら null。段階の高いスキルは、同じ系統の1つ下の段階のスキルを覚えてからでないと選べない。 */
    public static String skillBlock(Npc n, Sk s) {
        int cur = n.skills.getOrDefault(s.id, 0);
        if (cur >= maxSkillLv()) return "もう最高レベルです";
        if (cur == 0 && n.skills.size() >= skillSlots(n)) return "覚えられるスキルは " + skillSlots(n) + " つまでです(レベルが上がると増えます)";
        if (n.ab[s.abil] < s.need()) return ABIL[s.abil] + " が " + s.need() + " 以上でないと、「" + s.name + "」は覚えられません";
        if (cur == 0 && s.tier >= 2) {
            boolean pre = false;
            for (String k : n.skills.keySet()) { Sk o = SKILLS.get(k); if (o != null && o.cat.equals(s.cat) && o.tier >= s.tier - 1) pre = true; }
            if (!pre) return "「" + s.name + "」(段階" + s.tier + ")は、先に「" + s.cat + "」の段階" + (s.tier - 1) + "以上のスキルを1つ覚えてからです";
        }
        return null;
    }

    public synchronized Jobs.Res train(String uuid, String npcId, String what, long now) {
        Org o = orgOf(uuid);
        if (o == null || !can(roleOf(uuid), Perm.TRAIN)) return no("訓練を命じる権限がありません");
        Npc n = o.npc(npcId);
        if (n == null) return no("その手下はいません");
        if (!free(n)) return no(n.name + " は今、" + n.task.label + "の最中です");
        long base = TradeSettings.l("gang.train.cost"), cost; long mins = TradeSettings.l("gang.train.min");
        int fast = Math.min(50, mod(n, Dom.TRAIN_FAST)), cheap = Math.min(50, mod(n, Dom.TRAIN_CHEAP));
        String msg;
        if (what.startsWith("s:")) {
            Sk s = SKILLS.get(what.substring(2));
            if (s == null) return no("そのスキルはありません");
            int cur = n.skills.getOrDefault(s.id, 0);
            String why = skillBlock(n, s);
            if (why != null) return no(why);
            cost = base * s.tier * (cur + 1); mins = mins * s.tier;
            msg = "「" + s.name + "」の訓練";
        } else if (what.startsWith("a:")) {
            int k;
            try { k = Integer.parseInt(what.substring(2)); } catch (NumberFormatException e) { return no("その能力はありません"); }
            if (k < 0 || k > 4) return no("その能力はありません");
            if (n.ab[k] >= 100) return no("もう最高です");
            cost = Math.round(base * (1 + n.ab[k] / 40.0));
            msg = ABIL[k] + "の訓練";
        } else return no("訓練の内容が正しくありません");
        cost = Math.round(cost * (1 - cheap / 100.0));
        if (o.treasury < cost) return no("資金が足りません(" + Money.fmt(cost) + ")");
        o.treasury -= cost;
        n.task = Task.TRAIN; n.arg = what; n.taskStart = now; n.taskEnd = Ops.after(now, Math.max(M(1), Math.round(M(mins) * (1 - fast / 100.0))));
        say(o, n.name + " が" + msg + "を始めた(" + Money.fmt(cost) + ")", now);
        save(o);
        return ok(n.name + " に" + msg + "を命じました(" + Money.fmt(cost) + ")");
    }

    // ---- 襲撃

    /** 襲撃を命じられない理由(なければ null)。 */
    public synchronized String raidBlock(String uuid, String target, long now) {
        Org o = orgOf(uuid);
        if (!enabled() || TradeSettings.i("gang.raid.on") == 0) return "襲撃は、いま止まっています";
        if (o == null || !can(roleOf(uuid), Perm.RAID)) return "襲撃を命じる権限がありません";
        if (target == null || target.isEmpty() || target.equals(uuid) || o.members.containsKey(target)) return "その人は襲えません";
        if (!online.test(target)) return "相手はいま、いません(オフラインの人は襲えません)";
        if (safe.test(target)) return "相手は安全な場所にいます";
        if (o.raidAtMs > 0 && Ops.elapsed(o.raidAtMs, now) < H(TradeSettings.l("gang.raid.orgCdH"))) return "この" + label() + "は、まだ警戒されています(あと " + Math.max(1, (H(TradeSettings.l("gang.raid.orgCdH")) - Ops.elapsed(o.raidAtMs, now)) / 60_000L) + "分)";
        Long r = raided.get(target);
        if (r != null && Ops.elapsed(r, now) < H(TradeSettings.l("gang.raid.targetCdH"))) return "その人は、最近襲われたばかりで守られています";
        if (eco().balance(target) < TradeSettings.l("gang.raid.minWallet")) return "相手の財布が軽すぎます";
        return null;
    }

    public synchronized Jobs.Res raid(String uuid, String target, String targetName, List<String> npcIds, long now) {
        String why = raidBlock(uuid, target, now);
        if (why != null) return no(why);
        Org o = orgOf(uuid);
        if (npcIds == null || npcIds.isEmpty() || npcIds.size() > 4) return no("手下を1〜4人えらんでください");
        List<Npc> ns = new ArrayList<>();
        for (String id : npcIds) { Npc n = o.npc(id); if (n == null || !free(n)) return no("向かえない手下がいます"); if (ns.contains(n)) return no("同じ手下が重なっています"); ns.add(n); }
        long cost = TradeSettings.l("gang.raid.cost");
        if (o.treasury < cost) return no("資金が足りません(" + Money.fmt(cost) + ")");
        o.treasury -= cost;
        RaidOp op = new RaidOp(); op.target = target; op.targetName = targetName; op.startMs = now; op.endMs = Ops.after(now, M(TradeSettings.l("gang.raid.min")));
        for (Npc n : ns) { n.task = Task.RAID; n.target = target; n.taskStart = now; n.taskEnd = op.endMs; op.npcs.add(n.id); }
        o.ops.add(op); o.raidAtMs = now; raided.put(target, now);
        say(o, "手下 " + ns.size() + " 人が " + targetName + " のもとへ向かった", now);
        tell(target, "§c[襲撃警報] §f「" + o.name + "」の手下が、あなたのもとへ向かっています!(あと" + TradeSettings.l("gang.raid.min") + "分ほど) 現金は銀行に預けると守れます");
        save(o); saveMeta();
        return ok(targetName + " のもとへ手下を向かわせました(" + TradeSettings.l("gang.raid.min") + "分ほどで着きます)");
    }

    /** ゲーム側が見た目に使う出来事(襲撃の結果など)。 */
    public static final class Event {
        public final String orgId, orgName, target, targetName; public final List<Npc> npcs; public final boolean win; public final long loot; public final int rgb;
        Event(Org o, String t, String tn, List<Npc> ns, boolean w, long l) { orgId = o.id; orgName = o.name; target = t; targetName = tn; npcs = new ArrayList<>(ns); win = w; loot = l; rgb = o.color; }
    }
    private final List<Event> events = new ArrayList<>();
    public synchronized List<Event> drainEvents() { List<Event> l = new ArrayList<>(events); events.clear(); return l; }

    /** 競馬場で観戦する手下(そのレースに賭けて、競馬場に着いた手下)。 */
    public static final class Watch {
        public final String orgName, npcName, npcId, label; public final int look, rgb, pick; public final long stake;
        Watch(String o, String n, String id, int look, int rgb, int pick, long stake, String label) { orgName = o; npcName = n; npcId = id; this.look = look; this.rgb = rgb; this.pick = pick; this.stake = stake; this.label = label; }
    }
    public synchronized List<Watch> watchers(String instId, long now) {
        load();
        List<Watch> l = new ArrayList<>();
        for (Org o : orgs.values()) for (Npc n : o.npcs) {
            if (n.task != Task.WATCH || !instId.equals(n.arg) || now < n.arriveMs) continue;   // 競馬場に着いてから姿が出る
            for (String b : n.betPicks) {
                String[] p = b.split("\\|");
                if (p.length < 3 || !p[0].equals(instId)) continue;
                try {
                    String[] hs = p[1].split(",");
                    String tl = p.length > 3 ? Enums.BetType.valueOf(p[3]).label : "単勝";
                    l.add(new Watch(o.name, n.name, n.id, n.look, o.color, Integer.parseInt(hs[0]), Long.parseLong(p[2]), tl + " " + p[1].replace(',', '-')));
                } catch (RuntimeException e) { /* 壊れた記録は無視 */ }
            }
        }
        return l;
    }

    private final List<Notice> pending = new ArrayList<>();
    private void tell(String uuid, String text) { pending.add(new Notice(uuid, text)); }
    private void tellOrg(Org o, String text) { for (String u : o.members.keySet()) tell(u, text); }

    private void resolveRaid(Org o, RaidOp op, long now) {
        List<Npc> ns = new ArrayList<>();
        for (String id : op.npcs) { Npc n = o.npc(id); if (n != null) ns.add(n); }
        for (Npc n : ns) { n.task = Task.IDLE; n.target = ""; n.taskEnd = 0; }
        String tn = op.targetName.isEmpty() ? "相手" : op.targetName;
        if (ns.isEmpty()) return;
        if (!online.test(op.target) || safe.test(op.target)) {
            say(o, tn + " は不在(または安全な場所)で、手下は空振りした", now);
            tellOrg(o, "§7[" + label() + "] §f" + tn + " には会えなかった(襲撃は空振り)");
            return;
        }
        long wallet = eco().balance(op.target);
        if (wallet < TradeSettings.l("gang.raid.minWallet")) {
            say(o, tn + " の財布は軽く、手下は引き返した", now);
            tellOrg(o, "§7[" + label() + "] §f" + tn + " の財布は軽く、何も奪えなかった");
            return;
        }
        Org def = orgOf(op.target);
        int pw = 0; for (Npc n : ns) pw += (n.ab[0] + n.ab[1]) / 2;
        double p = TradeSettings.get("gang.raid.base") + mod(ns, Dom.RAID_WIN) + (ns.isEmpty() ? 0 : pw / (double) ns.size() - 30) * TradeSettings.get("gang.raid.powerK") + (ns.size() - 1) * TradeSettings.get("gang.raid.sizeBonus") - (def == null ? 0 : defense(def));
        p = Math.max(5, Math.min(90, p));
        Rng r = new Rng(seedOf(o.id, op.target, (int) (now / 1000)));
        boolean win = r.chance(p / 100.0);
        if (win) {
            double loot = Math.min(TradeSettings.l("gang.raid.cap"), Math.floor(wallet * TradeSettings.get("gang.raid.pct") / 100.0));
            loot = loot * (1 + Math.min(60, mod(ns, Dom.RAID_LOOT)) / 100.0);
            long got = Math.min(wallet, Math.round(loot));
            if (got > 0 && eco().withdraw(op.target, got)) {
                o.treasury += got; o.rep += 10 + got / Math.max(1, TradeSettings.l("gang.hire.cost"));
                for (Npc n : ns) { n.raids++; n.earned += got / ns.size(); gain(n, 12, 2); }
                say(o, tn + " を襲撃して " + Money.fmt(got) + " を奪った", now);
                tellOrg(o, "§6[" + label() + "] §f" + tn + " の襲撃に成功! " + Money.fmt(got) + " を奪った");
                tell(op.target, "§c[襲撃] §f「" + o.name + "」の手下に襲われ、" + Money.fmt(got) + " を奪われた! (預金は無事です)");
                data.kpi.log("gang_raid", op.target, tn, o.id, got, "ok", "game", now);
                events.add(new Event(o, op.target, tn, ns, true, got));
            }
        } else {
            long bail = Math.round(TradeSettings.l("gang.raid.bail") * (1 - Math.min(60, mod(ns, Dom.ESCAPE)) / 100.0));
            bail = Math.min(bail, o.treasury); o.treasury -= bail;
            for (Npc n : ns) { n.trust = Math.max(0, n.trust - (int) TradeSettings.l("gang.trust.raidFail")); gain(n, 4, 0); }
            say(o, tn + " の襲撃に失敗。保釈金 " + Money.fmt(bail), now);
            tellOrg(o, "§c[" + label() + "] §f" + tn + " の襲撃に失敗した(保釈金 " + Money.fmt(bail) + ")");
            tell(op.target, "§a[襲撃] §f「" + o.name + "」の手下が襲ってきたが、追い返した!");
            data.kpi.log("gang_raid", op.target, tn, o.id, 0, "fail", "game", now);
            events.add(new Event(o, op.target, tn, ns, false, 0));
        }
    }

    // ---- 取り立て

    public synchronized List<String> debtors() { return data.bank.debtors(); }

    public synchronized Jobs.Res collect(String uuid, String npcId, long now) {
        Org o = orgOf(uuid);
        if (!enabled()) return no("いまは使えません");
        if (o == null || !can(roleOf(uuid), Perm.ASSIGN)) return no("命令する権限がありません");
        Npc n = o.npc(npcId);
        if (n == null) return no("その手下はいません");
        if (!free(n)) return no(n.name + " は今、" + n.task.label + "の最中です");
        if (!Bank.enabled()) return no("銀行は、いまお休み中です");
        String target = "";
        for (String d : data.bank.debtors()) if (!o.members.containsKey(d) && eco().balance(d) > 0) { target = d; break; }
        if (target.isEmpty()) return no("取り立てる相手がいません(期限が過ぎた借金がありません)");
        n.task = Task.COLLECT; n.target = target; n.taskStart = now; n.taskEnd = Ops.after(now, M(TradeSettings.l("gang.collect.min")));
        o.collectAtMs = now;
        say(o, n.name + " が取り立てに向かった", now);
        save(o);
        return ok(n.name + " を取り立てに向かわせました");
    }

    // ---- 金庫破りの手伝い

    /** 金庫破りの手伝い(0〜3)。待機している手下のうち「金庫破りの手伝い待ち」の人の力を合わせて、使うとその手下は休む。 */
    public synchronized int useAid(String uuid, long now) {
        Org o = orgOf(uuid);
        if (o == null) return 0;
        List<Npc> a = new ArrayList<>();
        for (Npc n : o.npcs) if (n.task == Task.AID && n.taskEnd > now) a.add(n);
        if (a.isEmpty()) return 0;
        int lvl = Math.min(3, mod(a, Dom.AID) / 15);
        for (Npc n : a) { n.task = Task.IDLE; n.taskEnd = 0; gain(n, 8, 1); }
        if (lvl > 0) { say(o, "手下が金庫破りを手伝った(助け " + lvl + ")", now); o.rep += 3; }
        save(o);
        return lvl;
    }

    // ================================================================== 育成

    private void gain(Npc n, int xp, int trust) {
        n.xp += xp;
        n.trust = Math.max(0, Math.min(100, n.trust + trust));
        while (n.lv < maxLv() && n.xp >= TradeSettings.l("gang.lv.xp") * n.lv) {
            n.xp -= TradeSettings.l("gang.lv.xp") * n.lv; n.lv++;
            Rng r = new Rng(seedOf(n.id, "lv", n.lv));
            int best = 0; for (int i = 1; i < 5; i++) if (n.ab[i] > n.ab[best]) best = i;
            n.ab[best] = Math.min(100, n.ab[best] + 2);
            n.ab[r.nextInt(5)] = Math.min(100, n.ab[r.nextInt(5)] + 1);
        }
    }

    // ================================================================== 毎秒(10秒に1回ほど)

    public synchronized List<Notice> tick(long now) {
        load();
        List<Notice> out;
        if (!enabled()) { pending.clear(); events.clear(); return new ArrayList<>(); }
        String day = Ops.dayKey(now);
        boolean newDay = !day.equals(lastDay);
        if (newDay) { lastDay = day; saveMeta(); }
        for (Org o : new ArrayList<>(orgs.values())) {
            boolean dirty = false;
            if (newDay || !day.equals(o.wageDay)) { o.wageDay = day; payWages(o, day, now); dirty = true; }
            // ボスの交代(長く来ていない)
            Mem boss = o.members.get(o.boss);
            if (boss != null && o.members.size() > 1 && Ops.elapsed(boss.seenMs, now) > TradeSettings.l("gang.boss.inactiveDays") * Ops.DAY && !online.test(o.boss)) { succeed(o, now); dirty = true; }
            // 終わった仕事
            for (Npc n : new ArrayList<>(o.npcs)) {
                newDay(n, day);
                if (n.taskEnd > 0 && now >= n.taskEnd) { finish(o, n, now); dirty = true; }
            }
            for (RaidOp op : new ArrayList<>(o.ops)) if (now >= op.endMs) { resolveRaid(o, op, now); o.ops.remove(op); dirty = true; }
            for (Iterator<Map.Entry<String, Long>> it = o.invites.entrySet().iterator(); it.hasNext(); ) if (it.next().getValue() <= now) { it.remove(); dirty = true; }
            if (doBets(o, now)) dirty = true;
            if (settleBets(o, now)) dirty = true;
            if (collectWinnings(o, now)) dirty = true;
            if (dirty) save(o);
        }
        out = new ArrayList<>(pending);
        pending.clear();
        return out;
    }

    private void payWages(Org o, String day, long now) {
        for (Npc n : new ArrayList<>(o.npcs)) {
            long w = wageOf(n);
            if (w <= o.treasury) {
                o.treasury -= w; n.unpaid = 0; n.trust = Math.min(100, n.trust + 1 + mod(n, Dom.TRUST) / 10);
            } else {
                n.unpaid++; n.trust = Math.max(0, n.trust - (int) TradeSettings.l("gang.trust.wageFail"));
                tellOrg(o, "§c[" + label() + "] §f資金が足りず、" + n.name + " に給料が払えなかった(" + n.unpaid + "日目)");
                if (n.unpaid >= TradeSettings.l("gang.wage.leaveDays") && !busyInRaid(o, n)) {
                    o.npcs.remove(n); say(o, n.name + " は給料が出ず、去っていった", now);
                    tellOrg(o, "§c[" + label() + "] §f" + n.name + " は、給料が出ないので去っていった");
                }
            }
        }
    }

    private void succeed(Org o, long now) {
        String next = null; long best = Long.MAX_VALUE;
        for (Role want : new Role[]{Role.CAPTAIN, Role.MEMBER}) {
            for (Map.Entry<String, Mem> e : o.members.entrySet()) if (e.getValue().role == want && e.getValue().joinMs < best) { best = e.getValue().joinMs; next = e.getKey(); }
            if (next != null) break;
        }
        if (next == null || next.equals(o.boss)) return;
        Mem old = o.members.get(o.boss), nm = o.members.get(next);
        old.role = Role.MEMBER; nm.role = Role.BOSS; o.boss = next; nm.seenMs = Math.max(nm.seenMs, now);
        say(o, nm.name + " が新しいボスになった(前のボスは長く来ていない)", now);
        tellOrg(o, "§6[" + label() + "] §f" + nm.name + " が新しいボスになりました(前のボスが長く来ていないため)");
    }

    private void finish(Org o, Npc n, long now) {
        Task t = n.task;
        n.task = Task.IDLE; n.taskEnd = 0;
        Rng r = new Rng(seedOf(n.id, String.valueOf(t), (int) (now / 1000)));
        switch (t) {
            case ERRAND: {
                n.errandsToday++;
                double p = TradeSettings.get("gang.errand.safe") / 100.0 + Math.min(40, mod(n, Dom.ERR_SAFE)) / 100.0 + n.ab[3] / 400.0;
                if (r.chance(Math.max(0.5, Math.min(0.98, p)))) {
                    long rew = Math.round(TradeSettings.get("gang.errand.reward") * (1 + n.lv * 0.1) * (1 + Math.min(60, mod(n, Dom.ERR_PAY)) / 100.0));
                    o.treasury += rew; n.errands++; n.earned += rew; o.rep += 2; gain(n, 10, 1 + mod(n, Dom.TRUST) / 20);
                    say(o, n.name + " がお使いから戻った(" + Money.fmt(rew) + ")", now);
                    tellOrg(o, "§6[" + label() + "] §f" + n.name + " がお使いから戻った(" + Money.fmt(rew) + " が資金に)");
                } else {
                    gain(n, 4, -3);
                    say(o, n.name + " はお使いに失敗した", now);
                    tellOrg(o, "§c[" + label() + "] §f" + n.name + " はお使いに失敗した");
                }
                break;
            }
            case TRAIN: {
                String w = n.arg; n.arg = "";
                if (w.startsWith("s:")) { Sk s = SKILLS.get(w.substring(2)); if (s != null) { n.skills.merge(s.id, 1, Integer::sum); say(o, n.name + " が「" + s.name + "」のレベル" + n.skills.get(s.id) + "になった", now); tellOrg(o, "§6[" + label() + "] §f" + n.name + " が「" + s.name + "」を身につけた(Lv" + n.skills.get(s.id) + ")"); } }
                else if (w.startsWith("a:")) { int k = Integer.parseInt(w.substring(2)); n.ab[k] = Math.min(100, n.ab[k] + r.nextInt(2, 5)); say(o, n.name + " の" + ABIL[k] + "が上がった", now); tellOrg(o, "§6[" + label() + "] §f" + n.name + " の" + ABIL[k] + "が上がった(" + n.ab[k] + ")"); }
                gain(n, 15, 1);
                break;
            }
            case COLLECT: {
                String target = n.target; n.target = "";
                long cap = Math.round(TradeSettings.l("gang.collect.cap") * (1 + Math.min(60, mod(n, Dom.COLLECT)) / 100.0));
                long got = data.bank.gangCollect(target, cap, now);
                if (got > 0) {
                    long comm = data.bank.payoutFromVaults(Math.round(got * TradeSettings.get("gang.collect.commission") / 100.0));
                    o.treasury += comm; o.rep += 5; n.earned += comm; gain(n, 12, 2);
                    say(o, n.name + " が借金を取り立てた(手数料 " + Money.fmt(comm) + ")", now);
                    tellOrg(o, "§6[" + label() + "] §f" + n.name + " が取り立てに成功(手数料 " + Money.fmt(comm) + ")");
                    tell(target, "§c[取り立て] §f銀行の借金の取り立てに遭い、" + Money.fmt(got) + " を取られた");
                } else { gain(n, 3, -1); say(o, n.name + " は取り立てに失敗した", now); tellOrg(o, "§c[" + label() + "] §f" + n.name + " は取り立てで何も取れなかった"); }
                break;
            }
            case AID: say(o, n.name + " の手伝い待ちは、出番なく終わった", now); break;
            default: break;
        }
    }

    // ---- 賭け
    //
    // 流れ: 観戦(賭け)を命じられた手下は、(1) 建っている競馬場の、間に合う「ねらい目」のレースのうち、いちばん近いものを選び、(2) その競馬場へ向かい
    // (gang.bet.travelMin 分)、(3) 着いたら馬券を買い、(4) そのレースが終わるまで競馬場に残り、(5) 終わったら次のレースを選ぶ。
    // 賭ける額と券種は役職ランクで決まり、当たりやすさは「知恵・賭けスキル」から「券種の難しさ」を引いたもの(買う馬券は本物なので、当たるかどうかは本当のレース結果)。

    private String pseudo(Org o, Npc n) { return "gang:" + o.id + ":" + n.id; }

    private static long travelMs() { return M(TradeSettings.l("gang.bet.travelMin")); }

    /** ねらい目のレースか(頭数が十分で、1番人気が鉄板すぎない)。 */
    static boolean aim(Scheduler.OpenRace rc) {
        if (rc.winOdds.length < TradeSettings.l("gang.bet.aim.minField")) return false;
        double fav = Double.MAX_VALUE;
        for (double d : rc.winOdds) if (d > 0 && d < fav) fav = d;
        return fav != Double.MAX_VALUE && fav >= TradeSettings.get("gang.bet.aim.minFav");
    }

    /** 向かうレースを選ぶ: 建っている競馬場の、間に合って、まだ賭けていないレースのうち、いちばん早く締め切るねらい目。 */
    Scheduler.OpenRace pickTarget(Npc n, List<Scheduler.OpenRace> open, long now) {
        long need = travelMs() + TradeSettings.l("gang.bet.leadSec") * 1000L;
        Scheduler.OpenRace best = null, any = null;
        for (Scheduler.OpenRace rc : open) {
            if (n.betRaces.contains(rc.instId) || rc.winOdds.length < 2 || rc.venueId.isEmpty() || !venueOk.test(rc.venueId)) continue;
            if (rc.closeMs - now < need) continue;
            if (any == null || rc.closeMs < any.closeMs) any = rc;
            if (aim(rc) && (best == null || rc.closeMs < best.closeMs)) best = rc;
        }
        if (best != null) return best;
        return TradeSettings.i("gang.bet.aim.strict") == 1 ? null : any;
    }

    /** 馬を選ぶ目(0〜1)。知恵と賭けスキルで上がる。 */
    public static double sense(Npc n) {
        double s = TradeSettings.get("gang.bet.sense.base") + n.ab[3] * TradeSettings.get("gang.bet.sense.wisdom") + Math.min(60, mod(n, Dom.BET_EYE)) * TradeSettings.get("gang.bet.sense.skill");
        return Math.max(0, Math.min(TradeSettings.get("gang.bet.sense.max"), s)) / 100.0;
    }

    /** その券種を買うときの、1頭ごとに「人気順に正しく選べる」確率。難しい券種(大きく賭ける券種)ほど下がる。 */
    public static double hitSense(Npc n, Enums.BetType t) {
        return Math.max(0.05, sense(n) - hardness(t) * TradeSettings.get("gang.bet.hard.pct") / 100.0);
    }

    /** 買う券種を決める: 役職ランクの上限の券種で勝負に出る確率(gang.bet.bigPct)、それ以外は下の券種から。 */
    Enums.BetType chooseType(Npc n, Rng r) {
        int top = rankTier(n.rank), tier = top;
        if (top > 1 && !r.chance(TradeSettings.get("gang.bet.bigPct") / 100.0)) tier = 1 + r.nextInt(0, top - 2);
        Enums.BetType[] ts = TIERS[tier - 1];
        return ts[r.nextInt(0, ts.length - 1)];
    }

    /** 券種の段階(1〜4)。 */
    static int tierOf(Enums.BetType t) { return hardness(t) + 1; }

    /** 賭ける額: 役職ランクの基本額 × 券種の段階ごとの倍率(馬券の単位に切り上げ)。 */
    static long stakeOf(Npc n, Enums.BetType t) {
        return roundUnit(Math.round(rankStake(n.rank) * Math.pow(Math.max(1.0, TradeSettings.get("gang.bet.tierMult")), tierOf(t) - 1)));
    }

    /** 買う馬(1始まりの馬番)を、公開のオッズだけで選ぶ。1頭ずつ、hitSense の確率で「残りの中でいちばん人気」、外れたらオッズの重みつきのくじ。 */
    int[] pickHorses(Npc n, double[] odds, Enums.BetType t, Rng r) {
        List<Integer> pool = new ArrayList<>();
        for (int i = 0; i < odds.length; i++) if (odds[i] > 0) pool.add(i);
        int k = t.count;
        if (pool.size() < k) return null;
        pool.sort((x, y) -> Double.compare(odds[x], odds[y]));
        double p = hitSense(n, t);
        int[] out = new int[k];
        for (int j = 0; j < k; j++) {
            int at = 0;
            if (!r.chance(p)) {
                double tot = 0; for (int idx : pool) tot += 1.0 / odds[idx];
                double x = r.nextDouble() * tot; at = pool.size() - 1;
                for (int q = 0; q < pool.size(); q++) { x -= 1.0 / odds[pool.get(q)]; if (x <= 0) { at = q; break; } }
            }
            out[j] = pool.remove(at) + 1;
        }
        if (t == Enums.BetType.QUINELLA || t == Enums.BetType.WIDE || t == Enums.BetType.TRIO) Arrays.sort(out);
        return out;
    }

    private static String picksText(int[] p) { StringBuilder sb = new StringBuilder(); for (int i = 0; i < p.length; i++) sb.append(i > 0 ? "-" : "").append(p[i]); return sb.toString(); }

    /** 着いた競馬場で馬券を買う。1=買えた / 0=買えなかった(このレースはあきらめる)。 */
    private int placeBet(Org o, Npc n, Scheduler.OpenRace rc, long now) {
        Rng r = new Rng(seedOf(n.id, rc.instId, (int) (n.bets & 0xFFFF)));
        Enums.BetType type = chooseType(n, r);
        long stake = stakeOf(n, type);
        while (o.treasury < stake && tierOf(type) > 1) { type = TIERS[tierOf(type) - 2][0]; stake = stakeOf(n, type); }   // 資金が足りなければ、安い券種へ
        if (stake <= 0 || o.treasury < stake) return 0;
        int[] picks = pickHorses(n, rc.winOdds, type, r);
        if (picks == null) return 0;
        o.treasury -= stake;
        String id = pseudo(o, n);
        eco().deposit(id, stake);
        String err = bettor.buy(rc.instId, id, o.name + "の" + n.name, type, picks, stake, now);
        if (err != null) { eco().withdraw(id, Math.min(stake, eco().balance(id))); o.treasury += stake; return 0; }
        n.betPicks.add(rc.instId + "|" + picksText(picks).replace('-', ',') + "|" + stake + "|" + type.name()); while (n.betPicks.size() > 12) n.betPicks.remove(0);
        n.betsToday++; n.bets++;
        BetRec br = new BetRec(); br.ms = now; br.npcId = n.id; br.npcName = n.name; br.instId = rc.instId; br.race = rc.name; br.venue = rc.venueName; br.type = type.label; br.picks = picksText(picks); br.stake = stake;
        o.bets.add(0, br); while (o.bets.size() > Math.max(20, (int) TradeSettings.l("gang.bet.logMax"))) o.bets.remove(o.bets.size() - 1);
        say(o, n.name + " が " + rc.venueName + " で「" + rc.name + "」の" + type.label + " " + picksText(picks) + " に賭けた(" + Money.fmt(stake) + ")", now);
        tellBet(o, "§7[" + label() + "] §f" + n.name + " が " + rc.venueName + " の「" + rc.name + "」で " + type.label + " " + picksText(picks) + " に " + Money.fmt(stake) + " 賭けた");
        return 1;
    }

    private void leaveRace(Npc n) { n.arg = ""; n.target = ""; n.arriveMs = 0; }

    private boolean doBets(Org o, long now) {
        if (bettor == null || TradeSettings.i("gang.bet.on") == 0) return false;
        boolean dirty = false;
        List<Scheduler.OpenRace> open = null;
        for (Npc n : o.npcs) {
            if (n.task != Task.WATCH) continue;
            if (!n.arg.isEmpty()) {
                int st = bettor.state(n.arg, now);
                if (n.betRaces.contains(n.arg)) {   // 賭けたあと: レースが終わるまで競馬場で観戦する
                    if (st == 0 || now - n.taskStart > M(180)) { leaveRace(n); dirty = true; } else continue;
                } else if (st != 1) {   // 間に合わなかった
                    say(o, n.name + " は間に合わなかった(馬券の発売が終わっていた)", now); n.betRaces.add(n.arg); while (n.betRaces.size() > 12) n.betRaces.remove(0); leaveRace(n); dirty = true;
                } else if (now < n.arriveMs) {
                    continue;   // 競馬場へ向かっている途中
                } else {   // 着いた: 馬券を買う
                    if (open == null) open = bettor.open(now);
                    Scheduler.OpenRace rc = null;
                    for (Scheduler.OpenRace x : open) if (x.instId.equals(n.arg)) rc = x;
                    n.betRaces.add(n.arg); while (n.betRaces.size() > 12) n.betRaces.remove(0);
                    if (rc == null || placeBet(o, n, rc, now) == 0) { leaveRace(n); say(o, n.name + " は馬券を買えなかった", now); }
                    dirty = true;
                    continue;
                }
            }
            if (n.betsToday >= TradeSettings.l("gang.bet.perDay") || o.treasury < rankStake(n.rank)) continue;
            if (open == null) open = bettor.open(now);
            Scheduler.OpenRace rc = pickTarget(n, open, now);
            if (rc == null) continue;
            n.arg = rc.instId; n.target = rc.venueId; n.taskStart = now; n.arriveMs = now + travelMs();
            say(o, n.name + " が「" + rc.name + "」をねらって " + rc.venueName + " へ向かった", now);
            dirty = true;
        }
        return dirty;
    }

    /** 当たった払戻のうち、組織の資金に入る割合(%)。信頼度が高いほど多い。 */
    private double sharePct(Npc n) {
        double pct = Math.min(TradeSettings.get("gang.bet.shareMax"), TradeSettings.get("gang.bet.shareBase") + (TradeSettings.get("gang.bet.shareMax") - TradeSettings.get("gang.bet.shareBase")) * n.trust / 100.0 + Math.min(30, mod(n, Dom.BET_SHARE)));
        return Math.min(TradeSettings.get("gang.bet.shareMax"), pct);
    }

    /** 終わったレースの賭けを記録に反映し、収支(賭け額・払戻・組織の取り分)を報告する。 */
    private boolean settleBets(Org o, long now) {
        if (bettor == null) return false;
        boolean dirty = false;
        Set<String> touched = new LinkedHashSet<>();
        for (BetRec b : o.bets) {
            if (b.done) continue;
            Npc n = o.npc(b.npcId);
            String id = "gang:" + o.id + ":" + b.npcId;
            long[] r = bettor.result(b.instId, id);
            if (r == null) continue;
            if (r[2] == 0 && now - b.ms < M(180)) continue;   // 記録がまだ見つからない(読み込み直後など): しばらく待つ
            b.done = true; b.doneMs = now; b.payout = r[2] == 0 ? 0 : r[1];
            b.share = b.payout > 0 && n != null ? Math.round(b.payout * sharePct(n) / 100.0) : 0;
            dirty = true; touched.add(b.instId);
            if (b.payout > 0) tellBet(o, "§6[" + label() + "] §f" + b.npcName + " の馬券が的中! 「" + b.race + "」" + b.type + " " + b.picks + "  賭け " + Money.fmt(b.stake) + " → 払戻 " + Money.fmt(b.payout) + "(組織の取り分 " + Money.fmt(b.share) + "・収支 " + signed(b.net()) + ")");
            else tellBet(o, "§c[" + label() + "] §f" + b.npcName + " の馬券ははずれ。「" + b.race + "」" + b.type + " " + b.picks + "  賭け " + Money.fmt(b.stake) + "(収支 " + signed(b.net()) + ")");
            data.kpi.log("gang_bet_result", o.id, o.name, b.npcId, b.payout, "stake=" + b.stake + ",share=" + b.share, "game", now);
        }
        for (String inst : touched) {   // そのレースに複数の手下が賭けていたら、合計の収支も伝える
            long st = 0, pay = 0, sh = 0; int c = 0; boolean pending = false; String race = "";
            for (BetRec b : o.bets) if (b.instId.equals(inst)) { c++; st += b.stake; pay += b.payout; sh += b.share; race = b.race; if (!b.done) pending = true; }
            if (c >= 2 && !pending) tellBet(o, "§e[" + label() + "] §f「" + race + "」の賭け合計(" + c + "人) 賭け " + Money.fmt(st) + " / 払戻 " + Money.fmt(pay) + " / 組織の取り分 " + Money.fmt(sh) + "  収支 " + signed(sh - st));
        }
        return dirty;
    }

    private static String signed(long v) { return (v >= 0 ? "+" : "-") + Money.fmt(Math.abs(v)); }

    /** 組員が、手下の賭けの報告を自分のチャットで受け取るかを切り替える。 */
    public synchronized Jobs.Res setBetChat(String uuid, boolean on, long now) {
        load();
        Org o = orgOf(uuid);
        if (o == null) return no("組織に入っていません");
        o.members.get(uuid).betChat = on;
        save(o);
        return new Jobs.Res(true, on ? "賭けの報告を、チャットで受け取ります" : "賭けの報告を、チャットで受け取らないようにしました", "", 0);
    }

    private boolean collectWinnings(Org o, long now) {
        boolean dirty = false;
        for (Npc n : o.npcs) {
            if (n.bets == 0) continue;
            String id = pseudo(o, n);
            long bal = eco().balance(id);
            if (bal <= 0) continue;
            if (!eco().withdraw(id, bal)) continue;
            double pct = sharePct(n);
            long share = Math.round(bal * pct / 100.0);
            o.treasury += share; n.wins++; n.earned += share; o.rep += 1 + share / Math.max(1, TradeSettings.l("gang.hire.cost"));
            gain(n, 8, 1);
            say(o, n.name + " の馬券が当たった(払戻 " + Money.fmt(bal) + "、組織へ " + Money.fmt(share) + "・" + Math.round(pct) + "%)", now);
            data.kpi.log("gang_bet_win", o.id, o.name, n.id, bal, "share=" + share, "game", now);
            dirty = true;
        }
        return dirty;
    }

    // ================================================================== 表示

    public synchronized Map<String, Object> npcView(Npc n, long now) {
        List<Object> sk = new ArrayList<>();
        for (Map.Entry<String, Integer> e : n.skills.entrySet()) { Sk s = SKILLS.get(e.getKey()); if (s != null) sk.add(Json.map("id", s.id, "name", s.name, "cat", s.cat, "lv", (long) e.getValue(), "desc", s.desc)); }
        List<Object> ab = new ArrayList<>(); for (int a : n.ab) ab.add((long) a);
        return Json.map("id", n.id, "name", n.name, "look", (long) n.look, "lv", (long) n.lv, "xp", n.xp, "need", 50L * n.lv, "trust", (long) n.trust, "ab", ab, "skills", sk, "slots", (long) skillSlots(n), "task", n.task.name(), "taskLabel", n.task.label,
                "rank", (long) n.rank, "rankName", npcRankName(n.rank), "rankNeedLv", rankNeedLv(Math.min(MAX_RANK, n.rank + 1)), "canRankUp", n.rank < MAX_RANK && n.lv >= rankNeedLv(n.rank + 1), "stake", rankStake(n.rank),
                "betTier", (long) rankTier(n.rank), "sense", Math.round(sense(n) * 100), "betsToday", (long) n.betsToday, "watching", n.task == Task.WATCH && !n.arg.isEmpty(), "arrived", n.task == Task.WATCH && !n.arg.isEmpty() && now >= n.arriveMs,
                "leftMin", n.taskEnd > now ? Math.max(0, Ops.elapsed(now, n.taskEnd)) / 60_000L : 0L, "wage", wageOf(n), "unpaid", (long) n.unpaid, "bets", n.bets, "wins", n.wins, "raids", n.raids, "errands", n.errands, "earned", n.earned, "learn", learnList(n));
    }

    /** 訓練できるスキルの一覧(次のレベル・できない理由つき)。画面はこれだけを見て選ばせる。 */
    private static List<Object> learnList(Npc n) {
        List<Object> l = new ArrayList<>();
        for (Sk s : SKILLS.values()) {
            int cur = n.skills.getOrDefault(s.id, 0);
            String why = skillBlock(n, s);
            l.add(Json.map("id", s.id, "name", s.name, "cat", s.cat, "tier", (long) s.tier, "cur", (long) cur, "next", (long) (cur + 1), "ok", why == null, "why", why == null ? "" : why, "need", (long) s.need(), "abil", (long) s.abil));
        }
        return l;
    }

    /** 手下1人の詳細: 能力・状態に加えて、賭けの成績(件数・当たり・賭け額・払戻・収支)と直近の履歴。 */
    public synchronized Map<String, Object> npcDetail(Org o, Npc n, long now) {
        Map<String, Object> m = npcView(n, now);
        long cnt = 0, hit = 0, st = 0, pay = 0, sh = 0, pend = 0;
        List<Object> hist = new ArrayList<>();
        for (BetRec b : o.bets) {
            if (!b.npcId.equals(n.id)) continue;
            cnt++; st += b.stake;
            if (b.done) { pay += b.payout; sh += b.share; if (b.payout > 0) hit++; } else pend++;
            if (hist.size() < 15) hist.add(b.toMap());
        }
        m.put("betStats", Json.map("count", cnt, "hit", hit, "pending", pend, "stake", st, "payout", pay, "share", sh, "net", sh - (st - betPendingStake(o, n))));
        m.put("betLog", hist);
        return m;
    }

    private static long betPendingStake(Org o, Npc n) { long s = 0; for (BetRec b : o.bets) if (b.npcId.equals(n.id) && !b.done) s += b.stake; return s; }

    /** 組織の賭けの合計(終わったもの)。 */
    public static Map<String, Object> betTotals(Org o) {
        long cnt = 0, hit = 0, st = 0, pay = 0, sh = 0, pend = 0;
        for (BetRec b : o.bets) { if (!b.done) { pend++; continue; } cnt++; st += b.stake; pay += b.payout; sh += b.share; if (b.payout > 0) hit++; }
        return Json.map("count", cnt, "hit", hit, "pending", pend, "stake", st, "payout", pay, "share", sh, "net", sh - st);
    }

    public synchronized Map<String, Object> view(String uuid, long now) {
        load();
        Org o = orgOf(uuid);
        List<Object> inv = new ArrayList<>();
        for (Org x : invitesFor(uuid, now)) inv.add(Json.map("id", x.id, "name", x.name, "members", (long) x.members.size()));
        Map<String, Object> m = Json.map("on", enabled(), "label", label(), "createCost", TradeSettings.l("gang.create.cost"), "invites", inv, "wallet", eco().balance(uuid), "nameMax", TradeSettings.l("gang.name.max"));
        if (o == null) return m;
        Role me = roleOf(uuid);
        List<Object> mem = new ArrayList<>();
        for (Map.Entry<String, Mem> e : o.members.entrySet()) mem.add(Json.map("uuid", e.getKey(), "name", e.getValue().name, "role", e.getValue().role.name(), "roleLabel", e.getValue().role.label, "online", online.test(e.getKey())));
        List<Object> nl = new ArrayList<>(); for (Npc n : o.npcs) nl.add(npcDetail(o, n, now));
        List<Object> bl = new ArrayList<>(); for (BetRec b : o.bets) { if (bl.size() >= 60) break; bl.add(b.toMap()); }
        List<Object> ops = new ArrayList<>(); for (RaidOp r : o.ops) ops.add(Json.map("target", r.targetName, "leftMin", Math.max(0, Ops.elapsed(now, r.endMs)) / 60_000L, "npcs", (long) r.npcs.size()));
        List<Object> rc = new ArrayList<>(); for (Recruit c : recruits(o.id, now)) {
            List<Object> ab = new ArrayList<>(); for (int a : c.ab) ab.add((long) a);
            List<Object> sk = new ArrayList<>(); for (String s : c.skills.keySet()) sk.add(SKILLS.get(s).name);
            rc.add(Json.map("idx", (long) c.idx, "name", c.name, "look", (long) c.look, "ab", ab, "skills", sk, "cost", c.cost, "hired", o.hired.contains(c.idx) && Ops.dayKey(now).equals(o.hireDay)));
        }
        long next = repForRank(Math.min(5, o.rank() + 1));
        Map<String, Object> om = Json.map("id", o.id, "name", o.name, "color", (long) o.color, "treasury", o.treasury, "rep", o.rep, "rank", (long) o.rank(), "rankName", rankName(o.rank()), "nextRep", o.rank() >= 5 ? 0L : next, "slots", (long) slots(o),
                "role", me == null ? "" : me.name(), "roleLabel", me == null ? "" : me.label, "betChat", o.members.get(uuid) != null && o.members.get(uuid).betChat, "bets", bl, "betTotals", betTotals(o), "members", mem, "npcs", nl, "ops", ops, "recruits", rc, "log", new ArrayList<Object>(o.log), "defense", (long) defense(o),
                "can", Json.map("invite", can(me, Perm.INVITE), "kick", can(me, Perm.KICK), "promote", can(me, Perm.PROMOTE), "hire", can(me, Perm.HIRE), "assign", can(me, Perm.ASSIGN), "train", can(me, Perm.TRAIN), "raid", can(me, Perm.RAID), "withdraw", can(me, Perm.WITHDRAW), "dissolve", can(me, Perm.DISSOLVE)));
        m.put("org", om);
        return m;
    }

    public synchronized Map<String, Object> adminView() {
        load();
        List<Object> l = new ArrayList<>();
        for (Org o : orgs.values()) l.add(Json.map("id", o.id, "name", o.name, "members", (long) o.members.size(), "npcs", (long) o.npcs.size(), "treasury", o.treasury, "rep", o.rep, "rank", (long) o.rank(), "boss", o.members.containsKey(o.boss) ? o.members.get(o.boss).name : ""));
        return Json.map("orgs", l, "skillCount", (long) SKILLS.size());
    }

    /** 管理: 1つの組織の中身(組員・手下ごとの能力/スキル/状態/賭けの成績・組織の賭け履歴)。 */
    public synchronized Map<String, Object> adminOrg(String orgId, long now) {
        load();
        Org o = org(orgId);
        if (o == null) return null;
        List<Object> mem = new ArrayList<>();
        for (Map.Entry<String, Mem> e : o.members.entrySet()) mem.add(Json.map("uuid", e.getKey(), "name", e.getValue().name, "role", e.getValue().role.name(), "joinMs", e.getValue().joinMs, "seenMs", e.getValue().seenMs, "betChat", e.getValue().betChat));
        List<Object> nl = new ArrayList<>(); for (Npc n : o.npcs) nl.add(npcDetail(o, n, now));
        List<Object> bl = new ArrayList<>(); for (BetRec b : o.bets) { if (bl.size() >= 100) break; bl.add(b.toMap()); }
        return Json.map("id", o.id, "name", o.name, "boss", o.boss, "treasury", o.treasury, "rep", o.rep, "members", mem, "npcs", nl, "bets", bl, "betTotals", betTotals(o), "abil", new ArrayList<Object>(Arrays.asList((Object[]) ABIL)));
    }

    public synchronized Jobs.Res adminDissolve(String orgId, long now) { Org o = org(orgId); if (o == null) return no("その組織はありません"); return dissolveInternal(o, o.boss, now); }

    /** 技能の一覧(画面用)。 */
    public static List<Object> skillList() {
        List<Object> l = new ArrayList<>();
        for (Sk s : SKILLS.values()) l.add(Json.map("id", s.id, "name", s.name, "cat", s.cat, "abil", (long) s.abil, "abilName", ABIL[s.abil], "tier", (long) s.tier, "need", (long) s.need(), "desc", s.desc));
        return l;
    }
}
