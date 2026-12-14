package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.entity.KeibaNpcEntity.Role;
import com.keiba.mc.entity.ModEntities;
import com.keiba.mc.world.Protection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.core.Holder;

import java.util.*;

/**
 * 銀行のゲーム側。窓口(預ける・引き出す・借りる・返す)と金庫の扉(金庫破りのミニゲーム)の画面、受付と警備員の配置、警報、
 * 死んだときの所持金の没収。計算と判定の本体は com.keiba.core の {@link Bank}(サーバーが答えを持つ)。
 * 画面は競馬協会と同じ「パネル」(screen id "babel")で、arg が "bank" で始まるものがこちら。操作は "babel.bank.*"。
 * UNVERIFIED: Minecraft/NeoForge に対してコンパイルしていない。
 */
public final class BankService {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private final KeibaServer ks;
    private final Set<String> alarmSeen = new HashSet<>();
    private final Map<String, Integer> lastGuardLevel = new HashMap<>();
    /** この人は、次の死でも没収しない(ダウンのときに済ませた・諦めて死んだ) */
    private final Set<UUID> noPenaltyOnce = new HashSet<>();
    private long lastTick;
    private final Map<String, Long> heistStart = new HashMap<>();
    /** 警備隊(敵モブ)の名前。この名前の Mob だけが、銀行の警備隊として扱われる(ドロップなし・経験値なし)。 */
    public static final String MOB_NAME = "警備隊";
    private final Map<String, Long> mobUntil = new HashMap<>();
    private int mobTotal;

    public static boolean isGuardMob(Entity e) {
        return e instanceof Mob && e.getCustomName() != null && MOB_NAME.equals(e.getCustomName().getString());
    }

    public BankService(KeibaServer ks) { this.ks = ks; }

    private GameData data() { return ks.data(); }
    private Bank bank() { return data().bank; }
    private static String uid(ServerPlayer p) { return p.getStringUUID(); }

    // ------------------------------------------------------------------ パネル部品
    private static Map<String, Object> h(String t) { return Json.map("t", "h", "text", t); }
    private static Map<String, Object> p(String t) { return Json.map("t", "p", "text", t); }
    private static Map<String, Object> dim(String t) { return Json.map("t", "dim", "text", t); }
    private static Map<String, Object> kv(String k, String v) { return Json.map("t", "kv", "k", k, "v", v); }
    private static Map<String, Object> gap() { return Json.map("t", "gap"); }
    @SafeVarargs
    private static Map<String, Object> btns(Map<String, Object>... items) { return Json.map("t", "btns", "items", new ArrayList<Object>(Arrays.asList((Object[]) items))); }
    private static Map<String, Object> btn(String label, String action, Object... args) { return Json.map("label", label, "action", action, "args", Json.map(args), "on", true); }
    private static Map<String, Object> off(Map<String, Object> b, String note) { b.put("on", false); b.put("note", note); return b; }
    private static Map<String, Object> color(Map<String, Object> b, String c) { b.put("color", c); return b; }
    private static Map<String, Object> view(String label, String arg) { return btn(label, "babel.view", "arg", arg); }
    private static Map<String, Object> panel(String title, List<Object> blocks) { return Json.map("title", title, "blocks", blocks); }
    private static Map<String, Object> res(String msg, boolean ok, String nextArg) { return Json.map("msg", msg, "ok", ok, "next", "babel", "nextArg", nextArg); }

    private static final long[] PRESET = {1_000_000L, 10_000_000L, 100_000_000L, 1_000_000_000L};

    // ------------------------------------------------------------------ 場所

    private ServerLevel levelOf(String dim) {
        try { return ks.server().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim))); } catch (RuntimeException e) { return null; }
    }

    /** この位置が、その銀行の建物の中(余白 pad)か。 */
    static boolean inside(Bank.Branch b, String dim, double px, double py, double pz, int pad) {
        if (!b.dim.equals(dim)) return false;
        BankPlan.Dim d = BankPlan.dim(b.size);
        int[] l = SaleHallPlan.local(b.x, b.z, b.rot, (int) Math.floor(px), (int) Math.floor(pz));
        int h = (int) Math.floor(py) - b.y;
        return Math.abs(l[0]) <= d.halfWidth() + pad && l[1] >= -2 - pad && l[1] <= d.depth() + pad && h >= -BankPlan.DEPTH_DOWN - pad && h <= BankPlan.HEIGHT + pad;
    }

    private static String dimOf(ServerPlayer sp) { return ((ServerLevel) sp.level()).dimension().identifier().toString(); }

    /** いま立っている銀行(いなければ null)。 */
    public Bank.Branch branchOf(ServerPlayer sp) {
        String dm = dimOf(sp);
        for (Bank.Branch b : bank().builtBranches()) if (inside(b, dm, sp.getX(), sp.getY(), sp.getZ(), 1)) return b;
        return null;
    }

    private boolean inAnyBank(String dm, double x, double y, double z) {
        for (Bank.Branch b : bank().builtBranches()) if (inside(b, dm, x, y, z, 2)) return true;
        return false;
    }

    /** 設定でも守られていても、銀行の敷地は「安全な場所」とみなす(死んでも所持金を失わない)。 */
    public boolean isSafe(ServerPlayer sp) { return safeSpot(sp); }

    private boolean safeSpot(ServerPlayer sp) {
        try {
            if (inAnyBank(dimOf(sp), sp.getX(), sp.getY(), sp.getZ())) return true;
            return Protection.isProtected(sp.level(), sp.blockPosition());
        } catch (RuntimeException e) { return false; }
    }

    /** ブロックを右クリックしたとき。true=この処理で受け付けた(通常の動作は止める)。 */
    public boolean onRightClick(ServerPlayer sp, BlockPos pos) {
        if (!Bank.enabled()) return false;
        String dm = dimOf(sp);
        for (Bank.Branch b : bank().builtBranches()) {
            if (!inside(b, dm, pos.getX(), pos.getY(), pos.getZ(), 0)) continue;
            int[] l = SaleHallPlan.local(b.x, b.z, b.rot, pos.getX(), pos.getZ());
            int h = pos.getY() - b.y;
            if (BankPlan.isTeller(b.size, l[0], l[1], h)) { ks.ui().open(sp, "bank", b.id); return true; }
            if (BankPlan.isVaultDoor(b.size, l[0], l[1], h)) { ks.ui().open(sp, "babel", "bank:vault:" + b.id); return true; }
        }
        return false;
    }

    // ------------------------------------------------------------------ 画面

    public Map<String, Object> screen(ServerPlayer pl, String arg) {
        String me = uid(pl);
        long now = ks.now();
        if (!Bank.enabled()) return panel("銀行", new ArrayList<>(List.of(p("銀行は、いまお休み中です。"), btns(btn("閉じる", "babel.bank.close")))));
        if (data().downs.isDown(me)) return panel("銀行", new ArrayList<>(List.of(p("倒れているあいだは使えません。"), btns(btn("閉じる", "babel.bank.close")))));
        if (bank().inHeist(me)) return heistScreen(pl);
        Bank.HeistResult hr = bank().takeResult(me);
        if (hr != null) return resultScreen(pl, hr);
        String[] a = arg == null ? new String[]{"bank"} : arg.split(":");
        if (a.length > 1 && a[1].equals("vault")) return vaultScreen(pl, a.length > 2 ? a[2] : "");
        String bid = a.length > 1 ? a[1] : "";
        Bank.Branch br = bid.isEmpty() ? null : bank().branch(bid);
        boolean at = br != null && br.built && inside(br, dimOf(pl), pl.getX(), pl.getY(), pl.getZ(), 6);
        return mainScreen(pl, at ? br : null, now);
    }

    private Map<String, Object> mainScreen(ServerPlayer pl, Bank.Branch br, long now) {
        String me = uid(pl);
        Map<String, Object> v = bank().view(me, now);
        List<Object> bl = new ArrayList<>();
        String lock = br == null ? bank().remoteBlock(me) : null;
        if (lock != null) {   // タブレットは、解禁ランクまでは預金額を見るだけ
            Map<String, Object> ri = Json.obj(v, "rank");
            bl.add(h("銀行(タブレット)"));
            bl.add(kv("預金", Money.fmt(Json.l(v, "balance", 0))));
            bl.add(kv("会員ランク", "ランク" + Json.l(ri, "rank", 1) + " " + Json.str(ri, "name", "")));
            bl.add(p("§e" + lock));
            if (Json.l(v, "loan", 0) > 0) bl.add(btns(color(btn("まとめて返す", "babel.bank.repay"), "green")));
            bl.add(gap());
            bl.add(btns(view("更新", "bank"), btn("閉じる", "babel.bank.close")));
            return panel("銀行", bl);
        }
        bl.add(h(br != null ? br.name : "銀行(タブレット)"));
        bl.add(kv("所持金", Money.fmt(Json.l(v, "wallet", 0))));
        bl.add(kv("預金", Money.fmt(Json.l(v, "balance", 0))));
        long loan = Json.l(v, "loan", 0);
        if (loan > 0) {
            bl.add(kv("借りているお金(利息こみ)", Money.fmt(Json.l(v, "owed", 0))));
            bl.add(kv("返す期限", Json.b(v, "overdue", false) ? "§c期限切れ(預金・所持金から回収されます)" : "あと" + Json.l(v, "dueMin", 0) + "分(営業時間のぶん)"));
        }
        bl.add(kv("借りられる上限", Money.fmt(Json.l(v, "loanLimit", 0)) + "(信用 " + Json.l(v, "score", 0) + ")"));
        bl.add(dim(br != null ? "窓口では、手数料がやすくなります。預金は、ほかの人に取られません(金庫とは別です)。"
                : "タブレットからは、引き出しの手数料が高くなります(窓口なら安い)。預金は、ほかの人に取られません。"));
        bl.add(gap());
        List<Map<String, Object>> dep = new ArrayList<>(), wd = new ArrayList<>();
        for (long x : PRESET) { dep.add(btn("+" + Money.fmt(x), "babel.bank.dep", "amt", x)); wd.add(btn("−" + Money.fmt(x), "babel.bank.wd", "amt", x)); }
        dep.add(color(btn("全額預ける", "babel.bank.dep", "amt", -1L), "green"));
        wd.add(btn("全額おろす", "babel.bank.wd", "amt", -1L));
        bl.add(h("預ける"));
        bl.add(btns(dep.toArray(new Map[0])));
        bl.add(h("引き出す"));
        bl.add(btns(wd.toArray(new Map[0])));
        bl.add(gap());
        bl.add(h("融資"));
        if (loan <= 0) {
            long lim = Json.l(v, "loanLimit", 0);
            bl.add(p(lim > 0 ? "利息は1日" + TradeSettings.get("bank.loan.pctPerDay") + "%。期限までに返さないと、預金・所持金から自動で回収され、信用が下がります。" : "信用が上がると借りられます(返済を守る・預金を増やす)。"));
            List<Map<String, Object>> bo = new ArrayList<>();
            if (lim > 0) { bo.add(btn("半分借りる", "babel.bank.borrow", "amt", lim / 2)); bo.add(btn("上限まで借りる", "babel.bank.borrow", "amt", lim)); }
            if (!bo.isEmpty()) bl.add(btns(bo.toArray(new Map[0])));
        } else bl.add(btns(color(btn("まとめて返す", "babel.bank.repay"), "green")));
        bl.add(gap());
        bl.add(btns(view("更新", br != null ? "bank:" + br.id : "bank"), btn("閉じる", "babel.bank.close")));
        return panel(br != null ? br.name : "銀行", bl);
    }

    private Map<String, Object> vaultScreen(ServerPlayer pl, String bid) {
        long now = ks.now();
        String me = uid(pl);
        Bank.Branch br = bank().branch(bid);
        List<Object> bl = new ArrayList<>();
        if (br == null || !br.built) { bl.add(p("この金庫は、いまありません。")); bl.add(btns(btn("閉じる", "babel.bank.close"))); return panel("金庫室", bl); }
        bl.add(h("金庫室の扉 — " + br.name));
        bl.add(p("厚い扉には、警報・錠・暗証の3つの仕掛けがあります。"));
        bl.add(kv("警備", BankPlan.rankName(br.level) + "(レベル" + br.level + ")"));
        bl.add(kv("金庫の中", br.vault <= 0 ? "ほとんど空" : br.vault < Bank.vaultCap(br) / 4 ? "すこし" : br.vault < Bank.vaultCap(br) / 2 ? "そこそこ" : "たっぷり"));
        bl.add(dim("失敗すると、警報が鳴って罰金(所持金の" + TradeSettings.get("bank.heist.finePct") + "%、上限あり)を取られます。罰金は金庫に入ります。やめても罰金は半分かかります。"));
        bl.add(dim("連続では挑めません(同じ人・同じ金庫ごとに時間をおきます)。預金は取れません。"));
        bl.add(gap());
        String block = TradeSettings.i("bank.heist.on") == 0 ? "金庫破りは、いま禁止されています" : bank().heistBlock(me, br.id, now);
        if (block != null) { bl.add(p("§c" + block)); bl.add(btns(btn("閉じる", "babel.bank.close"))); return panel("金庫室", bl); }
        bl.add(btns(color(btn("扉に挑む", "babel.bank.hstart", "id", br.id), "red"), btn("やめる", "babel.bank.close")));
        return panel("金庫室", bl);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> heistScreen(ServerPlayer pl) {
        String me = uid(pl);
        TrainGames.Frame f = bank().heistFrame(me);
        List<Object> bl = new ArrayList<>();
        if (f == null) { bl.add(p("挑戦はもう終わっています。")); bl.add(btns(btn("閉じる", "babel.bank.close"))); return panel("金庫破り", bl); }
        for (String l : f.lines) bl.add(p(l));
        bl.add(gap());
        List<Map<String, Object>> row = new ArrayList<>();
        for (TrainGames.Btn b : f.buttons) row.add(btn(b.label, "babel.bank.hg", "arg", b.arg));
        if (!row.isEmpty()) bl.add(btns(row.toArray(new Map[0])));
        bl.add(btns(color(btn("あきらめる(罰金は半分)", "babel.bank.habort"), "red")));
        return panel(f.title.isEmpty() ? "金庫破り" : f.title, bl);
    }

    private Map<String, Object> resultScreen(ServerPlayer pl, Bank.HeistResult r) {
        List<Object> bl = new ArrayList<>();
        bl.add(h(r.ok ? "金庫が開いた!" : "失敗…"));
        bl.add(p(r.msg));
        if (r.ok) bl.add(kv("手に入れたお金", Money.fmt(r.loot)));
        else bl.add(kv("罰金", Money.fmt(r.fine)));
        if (r.alarms > 0) bl.add(kv("鳴らした警報", r.alarms + "回"));
        bl.add(gap());
        bl.add(btns(btn("閉じる", "babel.bank.close")));
        return panel(r.ok ? "金庫破り(成功)" : "金庫破り(失敗)", bl);
    }

    // ------------------------------------------------------------------ 受付の専用画面(BankScreen)

    /** 受付に話しかけた。名前を呼んで、専用画面を開く。 */
    public void talk(ServerPlayer sp, KeibaNpcEntity npc, String key) {
        if (!Bank.enabled()) { sp.sendSystemMessage(KeibaServer.line("§7[銀行] 銀行は、いまお休み中です")); return; }
        String[] k = key.split(":");
        String id = k.length > 1 ? k[1] : "";
        npc.say("いらっしゃいませ、" + sp.getGameProfile().name() + "様。", 70);
        ks.ui().open(sp, "bank", id);
    }

    private Bank.Branch counterBranch(ServerPlayer pl, String arg) {
        Bank.Branch br = arg == null || arg.isEmpty() ? null : bank().branch(arg);
        if (br != null && br.built && inside(br, dimOf(pl), pl.getX(), pl.getY(), pl.getZ(), 8)) return br;
        for (Bank.Branch b : bank().builtBranches()) if (inside(b, dimOf(pl), pl.getX(), pl.getY(), pl.getZ(), 8)) return b;
        return null;
    }

    /** 専用画面のデータ(窓口にいるときだけ操作できる)。 */
    public Map<String, Object> counterVm(ServerPlayer pl, String arg) {
        String me = uid(pl);
        long now = ks.now();
        if (!Bank.enabled()) return Json.map("error", "銀行は、いまお休み中です");
        if (data().downs.isDown(me)) return Json.map("error", "倒れているあいだは使えません");
        Bank.Branch br = counterBranch(pl, arg);
        Map<String, Object> v = bank().view(me, now);
        Map<String, Object> ri = Json.obj(v, "rank");
        double fm = Json.d(ri, "feeMul", 100) / 100.0;
        v.put("branch", br == null ? Json.map("id", "", "name", "銀行", "size", "S") : Json.map("id", br.id, "name", br.name, "size", br.size));
        v.put("here", br != null);
        v.put("branchArg", br == null ? "" : br.id);
        v.put("feeDepositEff", TradeSettings.get("bank.fee.deposit") * fm);
        v.put("feeWithdrawEff", TradeSettings.get("bank.fee.withdraw") * fm);
        v.put("loanDays", TradeSettings.l("bank.loan.days"));
        v.put("loanOn", TradeSettings.i("bank.loan.on") != 0);
        v.put("loanMin", (long) TradeSettings.i("bank.rank.loanMin"));
        v.put("name", pl.getGameProfile().name());
        v.put("presets", new ArrayList<Object>(List.of(PRESET[0], PRESET[1], PRESET[2], PRESET[3])));
        return v;
    }

    /** 専用画面の操作(bank.dep / wd / borrow / repay / upgrade / refresh)。結果をつけた画面データを返す。 */
    public Map<String, Object> uiAction(ServerPlayer pl, String action, Map<String, Object> a) {
        String me = uid(pl);
        long now = ks.now();
        if (action.equals("bank.close")) return null;
        String arg = Json.str(a, "branch", "");
        Map<String, Object> vm;
        if (!Bank.enabled() || data().downs.isDown(me)) return counterVm(pl, arg);
        Bank.Branch here = counterBranch(pl, arg);
        Jobs.Res r;
        String kind = action.substring("bank.".length());
        long before = bank().balance(me);
        switch (kind) {
            case "dep": r = here == null ? new Jobs.Res(false, "窓口から離れました。受付に話しかけ直してください", "", 0) : bank().deposit(me, amt(a, bank().walletOf(me)), now); break;
            case "wd": r = here == null ? new Jobs.Res(false, "窓口から離れました。受付に話しかけ直してください", "", 0) : bank().withdraw(me, amt(a, bank().balance(me)), true, now); break;
            case "borrow": r = here == null ? new Jobs.Res(false, "窓口から離れました。受付に話しかけ直してください", "", 0) : bank().borrow(me, Json.l(a, "amt", 0), now); break;
            case "repay": r = bank().repay(me, now); break;
            case "upgrade": r = here == null ? new Jobs.Res(false, "窓口から離れました。受付に話しかけ直してください", "", 0) : bank().upgrade(me, now); break;
            default: r = null; break;
        }
        vm = counterVm(pl, arg);
        if (r != null) {
            vm.put("msg", r.msg); vm.put("ok", r.ok);
            if (r.ok) {
                vm.put("ev", kind); vm.put("evN", now * 1000 + (long) (Math.random() * 999)); vm.put("evAmt", r.n); vm.put("evFrom", before);
                Snd.play(pl.level(), pl.getX(), pl.getY(), pl.getZ(), kind.equals("upgrade") ? "entity.player.levelup" : "block.note_block.chime", 0.7f, kind.equals("wd") ? 0.9f : 1.2f);
            }
        }
        return vm;
    }

    // ------------------------------------------------------------------ 操作

    private long amt(Map<String, Object> a, long all) { long x = Json.l(a, "amt", 0); return x < 0 ? all : x; }

    public Map<String, Object> action(ServerPlayer pl, String act, Map<String, Object> a) {
        String me = uid(pl);
        long now = ks.now();
        if (!Bank.enabled()) return res("銀行は、いまお休み中です", false, "bank");
        Bank.Branch here = branchOf(pl);
        String home = here != null ? "bank:" + here.id : "bank";
        String name = pl.getGameProfile().name();
        String sub = act.substring("babel.bank.".length());
        if (here == null && (sub.equals("dep") || sub.equals("wd") || sub.equals("borrow"))) {
            String lock = bank().remoteBlock(me);
            if (lock != null) return res(lock, false, "bank");
        }
        switch (sub) {
            case "dep": {
                Jobs.Res r = bank().deposit(me, amt(a, bank().walletOf(me)), now);
                return res(r.msg, r.ok, home);
            }
            case "wd": {
                Jobs.Res r = bank().withdraw(me, amt(a, bank().balance(me)), here != null, now);
                return res(r.msg, r.ok, home);
            }
            case "borrow": {
                Jobs.Res r = bank().borrow(me, Json.l(a, "amt", 0), now);
                return res(r.msg, r.ok, home);
            }
            case "repay": {
                Jobs.Res r = bank().repay(me, now);
                return res(r.msg, r.ok, home);
            }
            case "hstart": {
                Bank.Branch b = bank().branch(Json.str(a, "id", ""));
                if (b == null || !b.built || !inside(b, dimOf(pl), pl.getX(), pl.getY(), pl.getZ(), 1)) return res("金庫室の扉の前で挑んでください", false, "bank");
                if (pl.isCreative() || pl.isSpectator()) return res("クリエイティブでは挑めません", false, "bank");
                String why = bank().heistBlock(me, b.id, now);
                if (why != null) return res(why, false, "bank");
                int aid = Gang.enabled() ? data().gang.useAid(me, now) : 0;   // 手下が「金庫破りの手伝い待ち」なら、力を貸す(使うと手下は休む)
                Jobs.Res r = bank().startHeist(me, b.id, ks.now() ^ (long) pl.getId() << 20 ^ System.nanoTime(), aid, now);
                if (r.ok && aid > 0) pl.sendSystemMessage(KeibaServer.line("§7手下が力を貸してくれる(助け " + aid + ")"));
                if (r.ok) { data().log.add(me, "bank", name + " が金庫(" + b.name + ")に挑んだ", now); Snd.play(pl.level(), pl.getX(), pl.getY(), pl.getZ(), "block.iron_door.open", 0.6f, 0.6f); }
                return res(r.msg, r.ok, "bank:heist");
            }
            case "hg": {
                if (!bank().inHeist(me)) return res("挑戦はもう終わっています", false, "bank");
                String bid = bank().heistBranch(me);
                Bank.Branch b = bank().branch(bid);
                if (b == null || !inside(b, dimOf(pl), pl.getX(), pl.getY(), pl.getZ(), 6)) { bank().heistAbort(me, now); return res("扉から離れたので、挑戦をやめました", false, "bank:heist"); }
                TrainGames.Frame f = bank().heistInput(me, Json.str(a, "arg", ""), now);
                if (f != null && f.done || !bank().inHeist(me)) afterHeist(pl, b, now);
                return res("", true, "bank:heist");
            }
            case "habort": {
                String bid = bank().heistBranch(me);
                bank().heistAbort(me, now);
                Bank.Branch b = bank().branch(bid);
                if (b != null) afterHeist(pl, b, now);
                return res("", true, "bank:heist");
            }
            default: return Json.map("msg", "", "ok", true, "next", "!close");
        }
    }

    /** 金庫破りが終わったとき: 警報・記録・お知らせ。 */
    private void afterHeist(ServerPlayer pl, Bank.Branch b, long now) {
        try {
            if (bank().alarmOn(b.id, now)) announceAlarm(b, now, true);
        } catch (RuntimeException e) { LOG.warn("[keiba] 警報の通知に失敗: " + e); }
        data().log.add(uid(pl), "bank", "金庫破りが終わった(" + b.name + ")", now);
        Snd.play(pl.level(), pl.getX(), pl.getY(), pl.getZ(), bank().alarmOn(b.id, now) ? "block.bell.use" : "block.iron_door.close", 1.0f, bank().alarmOn(b.id, now) ? 0.5f : 1.2f);
    }

    private void announceAlarm(Bank.Branch b, long now, boolean force) {
        String key = b.id + ":" + b.alarmUntilMs;
        if (!force && alarmSeen.contains(key)) return;
        if (!alarmSeen.add(key)) return;
        if (alarmSeen.size() > 200) alarmSeen.clear();
        ServerLevel lv = levelOf(b.dim);
        if (lv == null) return;
        for (ServerPlayer sp : new ArrayList<>(lv.players()))
            if (inside(b, b.dim, sp.getX(), sp.getY(), sp.getZ(), 30)) {
                sp.sendSystemMessage(KeibaServer.line("§c§l[警報] §f" + b.name + " で警報が鳴っています!"));
                Snd.play(lv, sp.getX(), sp.getY(), sp.getZ(), "block.bell.use", 1.0f, 0.5f);
            }
    }

    // ------------------------------------------------------------------ 死んだとき

    /** 死んだ(またはダウンした)人から、所持金の一部を取る。ダウンのあと諦めて死んだときは、二重には取らない。 */
    public void onFall(ServerPlayer pl) {
        try {
            if (!Bank.enabled() || pl.isCreative() || pl.isSpectator()) return;
            long now = ks.now();
            long lost = bank().deathPenalty(uid(pl), pl.getGameProfile().name(), safeSpot(pl), now);
            if (lost > 0) {
                pl.sendSystemMessage(KeibaServer.line("§c[銀行] §f倒れて、所持金の一部 " + Money.fmt(lost) + " を落としました。落としたお金は、銀行の金庫に流れ込みます。預金は減りません。"));
                data().log.add(uid(pl), "bank", "倒れて所持金 " + Money.fmt(lost) + " を失った", now);
            }
        } catch (RuntimeException e) { LOG.warn("[keiba] 死亡時の没収に失敗: " + e); }
    }

    /** ダウンで済ませた人が、あとで諦めて死ぬとき(二重に取らない)。 */
    public void markPenalized(ServerPlayer pl) { noPenaltyOnce.add(pl.getUUID()); }

    /** 死ぬとき: まだ取っていなければ取る。 */
    public void onDeathNormal(ServerPlayer pl) {
        if (noPenaltyOnce.remove(pl.getUUID())) return;
        onFall(pl);
    }

    public void forget(ServerPlayer pl) { noPenaltyOnce.remove(pl.getUUID()); }

    // ------------------------------------------------------------------ 毎秒(10秒に1回)

    public void tick(long now) {
        if (!Bank.enabled()) return;
        if (now - lastTick < 9_000) return;
        lastTick = now;
        try {
            for (Bank.Notice n : bank().tick(now)) {
                for (ServerPlayer sp : ks.server().getPlayerList().getPlayers())
                    if (sp.getStringUUID().equals(n.uuid)) sp.sendSystemMessage(KeibaServer.line("§6[銀行] §f" + n.text));
            }
        } catch (RuntimeException e) { LOG.warn("[keiba] 銀行のtickに失敗: " + e); }
        try {   // 挑戦中の人が、いなくなった・扉から離れた・長すぎる: 失敗として片づける
            for (String u : bank().heistUsers()) {
                ServerPlayer sp = null;
                for (ServerPlayer q : ks.server().getPlayerList().getPlayers()) if (q.getStringUUID().equals(u)) { sp = q; break; }
                Bank.Branch b = bank().branch(bank().heistBranch(u));
                long st = heistStart.computeIfAbsent(u, q -> now);
                if (sp == null || b == null || !inside(b, dimOf(sp), sp.getX(), sp.getY(), sp.getZ(), 8) || now - st > 30 * 60_000L || data().downs.isDown(u)) {
                    bank().heistAbort(u, now); heistStart.remove(u);
                    if (sp != null) sp.sendSystemMessage(KeibaServer.line("§c[銀行] §f金庫から離れたので、挑戦は失敗になりました。"));
                }
            }
            heistStart.keySet().removeIf(u -> !bank().inHeist(u));
        } catch (RuntimeException e) { LOG.warn("[keiba] 金庫破りの後片づけに失敗: " + e); }
        try { staff(now); } catch (RuntimeException e) { LOG.warn("[keiba] 銀行の行員・警備員の配置に失敗: " + e); }
    }

    private void staff(long now) {
        mobTotal = 0;
        for (Bank.Branch b : bank().builtBranches()) {
            ServerLevel lv = levelOf(b.dim);
            if (lv == null) continue;
            boolean near = false;
            for (ServerPlayer sp : lv.players()) if (inside(b, b.dim, sp.getX(), sp.getY(), sp.getZ(), (int) TradeSettings.l("bank.staff.range"))) { near = true; break; }
            if (!near) continue;
            BankPlan.Dim d = BankPlan.dim(b.size);
            int[] bd = BankPlan.bounds(b.size, b.x, b.z, b.rot, 2);
            AABB all = new AABB(bd[0], b.y - BankPlan.DEPTH_DOWN, bd[1], bd[2] + 1, b.y + BankPlan.HEIGHT, bd[3] + 1);
            String pre = "bank:" + b.id + ":";
            Map<String, List<KeibaNpcEntity>> have = new HashMap<>();
            Set<String> want = new HashSet<>();
            List<BankPlan.Spot> tl = BankPlan.tellerSpots(b.size), gl = BankPlan.guardSpots(b.size);
            for (BankPlan.Spot s : tl) want.add(pre + s.name);
            int gc = BankPlan.guardCount(b.size, b.level);
            for (int i = 0; i < gc; i++) want.add(pre + gl.get(i).name);
            for (KeibaNpcEntity e : lv.getEntitiesOfClass(KeibaNpcEntity.class, all, x -> x.getStaffKey() != null && x.getStaffKey().startsWith(pre))) {
                if (!want.contains(e.getStaffKey())) { e.discard(); continue; }
                have.computeIfAbsent(e.getStaffKey(), q -> new ArrayList<>()).add(e);
            }
            boolean alarm = bank().alarmOn(b.id, now);
            if (alarm) announceAlarm(b, now, false);
            boolean levelChanged = !Integer.valueOf(b.level).equals(lastGuardLevel.get(b.id));
            lastGuardLevel.put(b.id, b.level);
            for (int ti = 0; ti < tl.size(); ti++) {
                BankPlan.Spot s = tl.get(ti);
                ensure(lv, b, s, pre + s.name, Role.BANK_TELLER, "§6受付 §f" + TELLER_NAMES[Math.floorMod(b.id.hashCode() + ti * 7, TELLER_NAMES.length)], 0, have.getOrDefault(pre + s.name, List.of()), alarm, false);
            }
            for (int i = 0; i < gc; i++) {
                BankPlan.Spot s = gl.get(i);
                ensure(lv, b, s, pre + s.name, Role.BANK_GUARD, "§7" + BankPlan.rankName(b.level), BankPlan.rankColor(b.level), have.getOrDefault(pre + s.name, List.of()), alarm, levelChanged);
            }
            try { guardMobs(lv, b, bd, gl, alarm, now); } catch (RuntimeException e) { LOG.warn("[keiba] 銀行の警備隊の処理に失敗: " + e); }
        }
    }

    // ------------------------------------------------------------------ 警備隊(敵モブ)

    private static void attr(Mob m, Holder<net.minecraft.world.entity.ai.attributes.Attribute> a, double v) {
        AttributeInstance ai = m.getAttribute(a);
        if (ai != null) ai.setBaseValue(v);
    }

    /**
     * 警報が鳴ったとき(または金庫破りの最中)、銀行のレベルと大きさで決まる強さ・人数・種類の敵モブ(警備隊)を出す。
     * 終わると、少しして消える。ドロップなし。世界の上限(bank.mob.cap)までしか出ない。
     */
    private void guardMobs(ServerLevel lv, Bank.Branch b, int[] bd, List<BankPlan.Spot> gl, boolean alarm, long now) {
        double r = TradeSettings.get("bank.mob.range");
        double cx = (bd[0] + bd[2]) / 2.0 + 0.5, cz = (bd[1] + bd[3]) / 2.0 + 0.5;
        AABB zone = new AABB(cx - r, b.y - BankPlan.DEPTH_DOWN - 2, cz - r, cx + r, b.y + BankPlan.HEIGHT + 12, cz + r);
        List<Mob> have = lv.getEntitiesOfClass(Mob.class, zone, BankService::isGuardMob);
        long wall = System.currentTimeMillis();
        boolean trigger = TradeSettings.i("bank.mob.on") == 1 && (alarm || (TradeSettings.i("bank.mob.when") == 1 && bank().heistOn(b.id)));
        if (trigger) mobUntil.put(b.id, wall + TradeSettings.l("bank.mob.after") * 1000L);
        boolean active = trigger || (TradeSettings.i("bank.mob.on") == 1 && wall < mobUntil.getOrDefault(b.id, 0L));
        if (!active) { for (Mob m : have) m.discard(); mobUntil.remove(b.id); return; }
        BankPlan.MobSpec spec = BankPlan.mobSpec(b.size, b.level);
        mobTotal += have.size();
        // 多すぎる(設定を下げた)ぶんは消す
        for (int i = spec.count; i < have.size(); i++) { have.get(i).discard(); mobTotal--; }
        boolean spawned = false;
        for (int i = have.size(); i < spec.count && mobTotal < TradeSettings.l("bank.mob.cap") && !gl.isEmpty(); i++) {
            int[] w = BankPlan.spotWorld(gl.get(i % gl.size()), b.x, b.y, b.z, b.rot);
            BlockPos bp = new BlockPos(w[0], w[1], w[2]);
            if (!lv.isLoaded(bp) || !lv.getBlockState(bp.below()).isSolid()) continue;
            net.minecraft.world.entity.EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse("minecraft:" + spec.id()));
            Entity en = type == null ? null : type.create(lv, EntitySpawnReason.COMMAND);
            if (!(en instanceof Mob m)) { if (en != null) en.discard(); continue; }
            m.setPos(w[0] + 0.5, w[1], w[2] + 0.5);
            m.setCustomName(Component.literal(MOB_NAME).withStyle(ChatFormatting.RED));
            m.setCustomNameVisible(true);
            attr(m, Attributes.MAX_HEALTH, spec.hp);
            attr(m, Attributes.ATTACK_DAMAGE, spec.dmg);
            AttributeInstance sa = m.getAttribute(Attributes.MOVEMENT_SPEED);
            if (sa != null) sa.setBaseValue(sa.getBaseValue() * spec.speed);
            attr(m, Attributes.ARMOR, spec.armor);
            m.setHealth(m.getMaxHealth());
            m.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 20 * 60 * 30, 0, false, false));
            lv.addFreshEntity(m);
            have.add(m); mobTotal++; spawned = true;
        }
        if (spawned) for (ServerPlayer sp : lv.players()) {
            if (sp.distanceToSqr(cx, b.y, cz) < r * r) sp.sendSystemMessage(KeibaServer.line("§c[銀行] §f警備隊が出動した! (" + BankPlan.MOB_NAMES[spec.type] + " ×" + have.size() + ")"));
        }
        // 離れすぎたものは戻し、目標がなければ、近くのプレイヤー(クリエイティブ・観戦を除く)を狙う
        for (Mob m : have) {
            if (m.isRemoved()) continue;
            if (m.distanceToSqr(cx, m.getY(), cz) > r * r) { m.discard(); continue; }
            if (m.getTarget() == null || !m.getTarget().isAlive()) {
                net.minecraft.world.entity.player.Player t = lv.getNearestPlayer(m.getX(), m.getY(), m.getZ(), r, e -> e instanceof ServerPlayer p && !p.isCreative() && !p.isSpectator());
                if (t != null) m.setTarget(t);
            }
        }
    }

    private static final String[] TELLER_NAMES = {"ミサキ", "アヤカ", "ユイ", "サクラ", "ミオ", "ハルカ", "リョウコ", "ナナミ"};

    private void ensure(ServerLevel lv, Bank.Branch b, BankPlan.Spot s, String key, Role role, String label, int rgb, List<KeibaNpcEntity> l, boolean alarm, boolean refresh) {
        int[] w = BankPlan.spotWorld(s, b.x, b.y, b.z, b.rot);
        BlockPos bp = new BlockPos(w[0], w[1], w[2]);
        if (!lv.isLoaded(bp)) return;
        float yaw = s.name.startsWith("t") ? BankPlan.yawToGate(b.rot) : BankPlan.yawToGate(b.rot);
        if (!l.isEmpty()) {
            for (int i = 1; i < l.size(); i++) l.get(i).discard();
            KeibaNpcEntity e = l.get(0);
            if (e.getRole() != role) { e.setRole(role); e.setDisplayName(label); }   // 以前の「窓口係」を、新しい受付に入れ替える
            double dx = e.getX() - (w[0] + 0.5), dy = e.getY() - w[1], dz = e.getZ() - (w[2] + 0.5);
            if (dx * dx + dz * dz > 9 || Math.abs(dy) > 2) { e.teleportTo(w[0] + 0.5, w[1], w[2] + 0.5); e.setYRot(yaw); }
            if (refresh && role == Role.BANK_GUARD) { e.setSilks(rgb); e.setDisplayName(label); }
            if (alarm && role == Role.BANK_GUARD) e.say("§c警報だ! 持ち場を固めろ!", 80);
            return;
        }
        if (!lv.getBlockState(bp.below()).isSolid()) return;
        KeibaNpcEntity e = ModEntities.NPC.get().create(lv, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (e == null) return;
        e.setPos(w[0] + 0.5, w[1], w[2] + 0.5);
        e.setYRot(yaw); e.setYHeadRot(yaw);
        e.setRole(role);
        e.setDisplayName(label);
        if (role == Role.BANK_GUARD) e.setSilks(rgb);
        e.setStaffKey(key);
        e.setSpectator(true);
        e.setIdleWander(false);
        e.setHome(bp, 2);
        lv.addFreshEntity(e);
    }
}
