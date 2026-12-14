package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.entity.KeibaNpcEntity.Role;
import com.keiba.mc.entity.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.AABB;

import java.util.*;

/**
 * ギャングのゲーム側。core の {@link Gang} を毎秒進め、お知らせを配り、手下の「姿」を出す。
 * 軽さのための決まり: 姿(NPCのエンティティ)は、組員が近くにいるときだけ出す(いなければ消す・保存しない)。サーバー全体で gang.entity.cap 体まで。
 * 手下の位置は保存しない(能力・信頼度・仕事だけを保存する)。襲撃は、着いたときに相手の近くに数体を出して演出する(ダメージ・ブロック破壊はなし。
 * 成功すると、短い間だけ動きが鈍くなる)。競馬場で観戦する手下は SpectatorService が観客として出す。
 * UNVERIFIED: Minecraft/NeoForge に対してコンパイルしていない。
 */
public final class GangService {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private final KeibaServer ks;
    private long lastTick;

    // ------------------------------------------------------------------ タブレットの「組織」アプリ(紋章・手下カード)
    private static Map<String, Object> pbtn(String label, String action, Object... args) { return Json.map("label", label, "action", action, "args", Json.map(args), "on", true); }
    private static Map<String, Object> pbtns(Map<String, Object>... items) { return Json.map("t", "btns", "items", new ArrayList<Object>(Arrays.asList((Object[]) items))); }

    @SuppressWarnings("unchecked")
    public Map<String, Object> screen(ServerPlayer pl, String arg) {
        Gang g = ks.data().gang;
        long now = ks.now();
        String sub = arg != null && arg.contains("|") ? arg.substring(arg.indexOf('|') + 1) : "org";
        Map<String, Object> v = g.view(pl.getStringUUID(), now);
        String label = Json.str(v, "label", "組織");
        List<Object> bl = new ArrayList<>();
        Object ov = v.get("org");
        if (!Json.b(v, "on", true)) {
            bl.add(Json.map("t", "p", "text", label + "は、いまお休み中です。"));
            return Json.map("title", label, "blocks", bl);
        }
        if (!(ov instanceof Map)) {
            bl.add(Json.map("t", "h", "text", label));
            bl.add(Json.map("t", "p", "text", "まだ組織に入っていません。"));
            bl.add(Json.map("t", "dim", "text", "マイページの「組織」から、作ったり、誘いを受けたりできます。"));
            return Json.map("title", label, "blocks", bl);
        }
        Map<String, Object> o = (Map<String, Object>) ov;
        bl.add(Json.map("t", "crest", "name", Json.str(o, "name", ""), "rankName", Json.str(o, "rankName", ""), "rank", Json.l(o, "rank", 1), "role", Json.str(o, "roleLabel", ""),
                "color", Json.l(o, "color", 0x7A1F1F), "rep", Json.l(o, "rep", 0), "nextRep", Json.l(o, "nextRep", 0), "treasury", Json.l(o, "treasury", 0), "defense", Json.l(o, "defense", 0)));
        bl.add(pbtns(pbtn("概要", "babel.view", "arg", "gang|org"), pbtn("手下", "babel.view", "arg", "gang|npc"), pbtn("ログ", "babel.view", "arg", "gang|log")));
        if (sub.equals("npc")) {
            List<Object> npcs = Json.list(o, "npcs");
            bl.add(Json.map("t", "h", "text", "手下 " + npcs.size() + "/" + Json.l(o, "slots", 0)));
            if (npcs.isEmpty()) bl.add(Json.map("t", "dim", "text", "手下はまだいません。マイページの「雇う」から候補を雇えます。"));
            List<Object> abil = new ArrayList<Object>(Arrays.asList((Object[]) Gang.ABIL));
            for (Object no : npcs) {
                Map<String, Object> n = (Map<String, Object>) no;
                List<Object> sk = new ArrayList<>();
                for (Object so : Json.list(n, "skills")) { Map<String, Object> s = (Map<String, Object>) so; sk.add(Json.str(s, "name", "") + " Lv" + Json.l(s, "lv", 1)); }
                bl.add(Json.map("t", "npc", "name", Json.str(n, "name", ""), "lv", Json.l(n, "lv", 1), "task", Json.str(n, "taskLabel", ""), "color", Json.l(o, "color", 0x7A1F1F), "look", Json.l(n, "look", 0),
                        "ab", Json.list(n, "ab"), "abil", abil, "skills", sk, "trust", Json.l(n, "trust", 0), "wage", Json.l(n, "wage", 0), "unpaid", Json.l(n, "unpaid", 0)));
                String id = Json.str(n, "id", "");
                long rk = Json.l(n, "rank", 1);
                bl.add(Json.map("t", "dim", "text", "役職: " + Json.str(n, "rankName", "") + "(ランク" + rk + ")  賭け額 " + Money.fmt(Json.l(n, "stake", 0)) + "  券種の上限 " + Json.l(n, "betTier", 1) + "段階  目利き " + Json.l(n, "sense", 0) + "%  今日 " + Json.l(n, "betsToday", 0) + "回"
                        + (Json.b(n, "watching", false) ? (Json.b(n, "arrived", false) ? "  【競馬場で観戦中】" : "  【競馬場へ移動中】") : "")));
                Map<String, Object> bs = Json.obj0(n.get("betStats"));
                if (!bs.isEmpty()) bl.add(Json.map("t", "dim", "text", "賭けの成績: " + Json.l(bs, "count", 0) + "件(当たり" + Json.l(bs, "hit", 0) + ")  賭け " + Money.fmt(Json.l(bs, "stake", 0)) + "  払戻 " + Money.fmt(Json.l(bs, "payout", 0)) + "  収支 " + signed(Json.l(bs, "net", 0))));
                bl.add(pbtns(pbtn("待機", "babel.gang.assign", "npc", id, "task", "IDLE"), pbtn("観戦", "babel.gang.assign", "npc", id, "task", "WATCH"),
                        pbtn("お使い", "babel.gang.assign", "npc", id, "task", "ERRAND"), pbtn("護衛", "babel.gang.assign", "npc", id, "task", "GUARD"), pbtn("お手伝い", "babel.gang.assign", "npc", id, "task", "AID"),
                        pbtn("役職▼", "babel.gang.rank", "npc", id, "rank", rk - 1), pbtn("役職▲", "babel.gang.rank", "npc", id, "rank", rk + 1)));
            }
        } else if (sub.equals("log")) {
            bl.add(Json.map("t", "h", "text", "賭けの履歴"));
            Map<String, Object> bt = Json.obj0(o.get("betTotals"));
            bl.add(Json.map("t", "dim", "text", "合計 " + Json.l(bt, "count", 0) + "件(当たり" + Json.l(bt, "hit", 0) + ")  賭け " + Money.fmt(Json.l(bt, "stake", 0)) + "  払戻 " + Money.fmt(Json.l(bt, "payout", 0)) + "  組織の取り分 " + Money.fmt(Json.l(bt, "share", 0)) + "  収支 " + signed(Json.l(bt, "net", 0))));
            List<Object> bets = Json.list(o, "bets");
            if (bets.isEmpty()) bl.add(Json.map("t", "dim", "text", "まだ賭けていません"));
            for (int i = 0; i < bets.size() && i < 10; i++) {
                Map<String, Object> b = (Map<String, Object>) bets.get(i);
                boolean done = Json.b(b, "done", false);
                long net = Json.l(b, "share", 0) - Json.l(b, "stake", 0);
                bl.add(Json.map("t", "kv", "k", Json.str(b, "npcName", "") + " 「" + Json.str(b, "race", "") + "」" + Json.str(b, "type", "") + " " + Json.str(b, "picks", ""),
                        "v", done ? Money.fmt(Json.l(b, "stake", 0)) + " → " + Money.fmt(Json.l(b, "payout", 0)) + "(" + signed(net) + ")" : Money.fmt(Json.l(b, "stake", 0)) + " 結果待ち"));
            }
            bl.add(Json.map("t", "gap"));
            bl.add(Json.map("t", "h", "text", "ログ"));
            List<Object> lg = Json.list(o, "log");
            if (lg.isEmpty()) bl.add(Json.map("t", "dim", "text", "まだありません"));
            for (int i = 0; i < lg.size() && i < 14; i++) bl.add(Json.map("t", "dim", "text", String.valueOf(lg.get(i))));
        } else {
            bl.add(Json.map("t", "h", "text", "仲間"));
            for (Object mo : Json.list(o, "members")) {
                Map<String, Object> m = (Map<String, Object>) mo;
                bl.add(Json.map("t", "kv", "k", (Json.b(m, "online", false) ? "● " : "○ ") + Json.str(m, "name", ""), "v", Json.str(m, "roleLabel", "")));
            }
            bl.add(Json.map("t", "gap"));
            bl.add(Json.map("t", "h", "text", "資金を入れる"));
            bl.add(pbtns(pbtn(Money.fmt(10_000_000L), "babel.gang.donate", "amount", 10_000_000L), pbtn(Money.fmt(100_000_000L), "babel.gang.donate", "amount", 100_000_000L), pbtn(Money.fmt(1_000_000_000L), "babel.gang.donate", "amount", 1_000_000_000L)));
            bl.add(Json.map("t", "dim", "text", "資金は、手下の給料・雇う費用・訓練・賭けの元手になります。襲撃や雇用は、マイページから。"));
            bl.add(Json.map("t", "gap"));
            boolean bc = Json.b(o, "betChat", false);
            bl.add(Json.map("t", "h", "text", "賭けの報告"));
            bl.add(pbtns(pbtn("チャットで受け取る: " + (bc ? "オン" : "オフ"), "babel.gang.betchat", "on", !bc)));
            bl.add(Json.map("t", "dim", "text", "手下が賭けたとき・結果が出たとき(払戻・収支)を、あなたのチャットに送ります。初期はオフ。履歴は「ログ」にいつでも残ります。"));
        }
        return Json.map("title", label, "blocks", bl);
    }

    private static String signed(long v) { return (v >= 0 ? "+" : "-") + Money.fmt(Math.abs(v)); }

    /** タブレットの操作(資金を入れる・手下の仕事を変える)。 */
    public Map<String, Object> action(ServerPlayer pl, String act, Map<String, Object> a) {
        Gang g = ks.data().gang;
        long now = ks.now();
        String me = pl.getStringUUID();
        Jobs.Res r;
        String sub = act.substring("babel.gang.".length());
        switch (sub) {
            case "donate": r = g.donate(me, Json.l(a, "amount", 0), now); break;
            case "assign": {
                Gang.Task t;
                try { t = Gang.Task.valueOf(Json.str(a, "task", "IDLE")); } catch (IllegalArgumentException e) { t = Gang.Task.IDLE; }
                r = g.assign(me, Json.str(a, "npc", ""), t, now);
                break;
            }
            case "betchat": r = g.setBetChat(me, Json.b(a, "on", false), now); break;
            case "rank": r = g.setRank(me, Json.str(a, "npc", ""), (int) Json.l(a, "rank", 1), now); break;
            default: r = new Jobs.Res(false, "そんな操作はありません", "", 0);
        }
        return Json.map("msg", r.msg, "ok", r.ok, "next", "babel", "nextArg", sub.equals("assign") || sub.equals("rank") ? "gang|npc" : "gang|org");
    }
    private final Map<String, KeibaNpcEntity> live = new HashMap<>();
    private final List<Visitor> visitors = new ArrayList<>();
    private final Random rnd = new Random();

    private static final class Visitor { final KeibaNpcEntity e; final long until; Visitor(KeibaNpcEntity e, long u) { this.e = e; until = u; } }

    public GangService(KeibaServer ks) {
        this.ks = ks;
        Gang g = ks.data().gang;
        g.online = u -> player(u) != null;
        g.venueOk = id -> { Venue v = ks.data().venues.get(id); return v != null && v.enabled && v.isBuilt() && !com.keiba.mc.world.TrackBuilder.isBuilding(v); };
        g.safe = u -> { ServerPlayer p = player(u); return p != null && ks.bank().isSafe(p); };
        g.onlineList = () -> { List<String> l = new ArrayList<>(); for (ServerPlayer p : ks.server().getPlayerList().getPlayers()) l.add(p.getStringUUID()); return l; };
    }

    private ServerPlayer player(String uuid) {
        try {
            for (ServerPlayer p : ks.server().getPlayerList().getPlayers()) if (p.getStringUUID().equals(uuid) && !p.isSpectator()) return p;
        } catch (RuntimeException e) { /* サーバーの停止中 */ }
        return null;
    }

    /** 毎tick から呼ぶ(中で間引く)。 */
    public void tick(long now) {
        if (!Gang.enabled()) { cleanup(true); return; }
        if (now - lastTick < 9_000) return;
        lastTick = now;
        Gang g = ks.data().gang;
        try {
            for (ServerPlayer sp : ks.server().getPlayerList().getPlayers()) g.touch(sp.getStringUUID(), now);
            for (Gang.Notice n : g.tick(now)) {
                ServerPlayer p = player(n.uuid);
                if (p != null) p.sendSystemMessage(KeibaServer.line(n.text));
            }
            for (Gang.Event ev : g.drainEvents()) raidScene(ev);
        } catch (RuntimeException e) { LOG.warn("[keiba] ギャングのtickに失敗: " + e); }
        try { escorts(); } catch (RuntimeException e) { LOG.warn("[keiba] 手下の姿の配置に失敗: " + e); }
        cleanup(false);
    }

    private ServerLevel lv(ServerPlayer p) { return (ServerLevel) p.level(); }

    private KeibaNpcEntity spawn(ServerLevel lv, Gang.Npc n, int rgb, String org, double x, double y, double z, boolean visitor) {
        KeibaNpcEntity e = ModEntities.NPC.get().create(lv, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (e == null) return null;
        e.setSpectator(true);
        e.setPos(x, y, z);
        e.setYRot(rnd.nextFloat() * 360f);
        e.setRole(Role.GANG_MEMBER);
        e.setSilks(rgb);
        e.setSilkCode("g" + n.look);
        e.setDisplayName("§7[" + org + "] §f" + n.name);
        e.setIdleWander(!visitor);
        lv.addFreshEntity(e);
        return e;
    }

    /** 組員のそばに、手下を(多くても gang.escort.max 体)連れ歩かせる。 */
    private void escorts() {
        int per = (int) TradeSettings.l("gang.escort.max"), cap = (int) TradeSettings.l("gang.entity.cap");
        Gang g = ks.data().gang;
        Set<String> want = new HashSet<>();
        if (per > 0) {
            for (ServerPlayer sp : ks.server().getPlayerList().getPlayers()) {
                Gang.Org o = g.orgOf(sp.getStringUUID());
                if (o == null || sp.isSpectator() || ks.jobs().isDown(sp)) continue;
                int n = 0;
                for (Gang.Npc npc : o.npcs) {
                    if (n >= per) break;
                    if (npc.task != Gang.Task.GUARD) continue;   // 護衛を命じられた手下だけが、そばについてくる(待機・訓練・お使い・観戦などは、姿を出さない)
                    String key = o.id + ":" + npc.id + ":" + sp.getStringUUID();
                    want.add(key); n++;
                    KeibaNpcEntity e = live.get(key);
                    if (e != null && !e.isRemoved()) {
                        double dx = e.getX() - sp.getX(), dz = e.getZ() - sp.getZ();
                        if (dx * dx + dz * dz > 20 * 20 || Math.abs(e.getY() - sp.getY()) > 8 || e.level() != sp.level()) e.teleportTo(sp.getX() + 2 + rnd.nextInt(3), sp.getY(), sp.getZ() + 2 + rnd.nextInt(3));
                        e.setHome(sp.blockPosition(), 6);
                        continue;
                    }
                    if (live.size() >= cap) continue;
                    ServerLevel lv = lv(sp);
                    BlockPos at = sp.blockPosition().offset(2 + rnd.nextInt(3), 0, 2 + rnd.nextInt(3));
                    if (!lv.isLoaded(at) || !lv.getBlockState(at.below()).isSolid()) at = sp.blockPosition();
                    KeibaNpcEntity ne = spawn(lv, npc, o.color, o.name, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, false);
                    if (ne != null) { ne.setHome(sp.blockPosition(), 6); live.put(key, ne); }
                }
            }
        }
        for (Iterator<Map.Entry<String, KeibaNpcEntity>> it = live.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, KeibaNpcEntity> e = it.next();
            if (!want.contains(e.getKey()) || e.getValue().isRemoved()) { if (!e.getValue().isRemoved()) e.getValue().discard(); it.remove(); }
        }
    }

    /** 襲撃が着いたとき: 相手の近くに数体を出して、セリフと音(成功すると、少しのあいだ動きが鈍くなる)。 */
    private void raidScene(Gang.Event ev) {
        ServerPlayer t = player(ev.target);
        if (t == null) return;
        ServerLevel lv = lv(t);
        int i = 0;
        for (Gang.Npc n : ev.npcs) {
            if (visitors.size() >= (int) TradeSettings.l("gang.entity.cap")) break;
            double ang = i++ * (Math.PI * 2 / Math.max(1, ev.npcs.size())) + rnd.nextDouble();
            double x = t.getX() + Math.cos(ang) * 3.5, z = t.getZ() + Math.sin(ang) * 3.5;
            BlockPos at = BlockPos.containing(x, t.getY(), z);
            if (!lv.isLoaded(at)) continue;
            KeibaNpcEntity e = spawn(lv, n, ev.rgb, ev.orgName, x, t.getY(), z, true);
            if (e == null) continue;
            e.say(ev.win ? "§c金を出してもらおうか!" : "§7くそ、覚えてろ…", 100);
            visitors.add(new Visitor(e, ks.now() + TradeSettings.l("gang.visit.sec") * 1000L));
        }
        Snd.play(lv, t.getX(), t.getY(), t.getZ(), ev.win ? "entity.villager.hurt" : "entity.iron_golem.attack", 1.0f, ev.win ? 0.6f : 1.0f);
        if (ev.win && TradeSettings.l("gang.slow.sec") > 0) t.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 20 * (int) TradeSettings.l("gang.slow.sec"), 1, true, false));
    }

    private void cleanup(boolean all) {
        long now = ks.now();
        for (Iterator<Visitor> it = visitors.iterator(); it.hasNext(); ) {
            Visitor v = it.next();
            if (all || now >= v.until || v.e.isRemoved()) { if (!v.e.isRemoved()) v.e.discard(); it.remove(); }
        }
        if (all) { for (KeibaNpcEntity e : live.values()) if (!e.isRemoved()) e.discard(); live.clear(); }
    }

    public int entityCount() { return live.size() + visitors.size(); }
}
