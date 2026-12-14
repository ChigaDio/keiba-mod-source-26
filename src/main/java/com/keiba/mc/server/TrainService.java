package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.core.Jobs.Job;
import com.keiba.core.TrainCenter.Event;
import com.keiba.core.TrainCenter.Hit;
import com.keiba.core.TrainPlan.Game;
import com.keiba.core.TrainPlan.Kind;
import com.keiba.mc.block.ModBlocks;
import com.keiba.mc.block.TrainStationBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import com.keiba.mc.net.Net;

import java.util.*;

/**
 * ジョブ訓練場のゲーム側。台(ブロック)の右クリックを core の TrainCenter につなぎ、画面で遊ぶ種目の画面と、
 * 世界で行う種目(ゲートのランプ・時間切れの確定)の進行を受け持つ。成績・能力値の伸びは core が決める。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。
 */
public final class TrainService {
    private final KeibaServer ks;
    /** 画面で遊ぶ種目が終わったときの最後の画面(閉じるまで見せる)。 */
    private final Map<String, Map<String, Object>> done = new HashMap<>();
    /** 専用画面を開いた台(スタートを押したときに、どのレーン・コースか分かるように)。 */
    private final Map<String, Hit> pending = new HashMap<>();
    private final Map<String, Game> viewing = new HashMap<>();
    private final Set<String> hudOn = new HashSet<>();
    private final Map<String, BlockPos> litPost = new HashMap<>();
    private final Map<String, Integer> lastNext = new HashMap<>();
    /** 障害物: ブロックの場所(dim|x|y|z) → 使っている人たち / 人ごとの場所。 */
    private final Map<String, Set<String>> hurdleOwners = new HashMap<>();
    private final Map<String, List<String>> myHurdles = new HashMap<>();
    private boolean swept;

    public TrainService(KeibaServer ks) { this.ks = ks; }

    private GameData data() { return ks.data(); }
    private static String uid(ServerPlayer p) { return p.getStringUUID(); }
    private static String dimOf(ServerLevel lv) { return lv.dimension().identifier().toString(); }

    private static Map<String, Object> h(String t) { return Json.map("t", "h", "text", t); }
    private static Map<String, Object> p(String t) { return Json.map("t", "p", "text", t); }
    private static Map<String, Object> dim(String t) { return Json.map("t", "dim", "text", t); }
    private static Map<String, Object> kv(String k, String v) { return Json.map("t", "kv", "k", k, "v", v); }
    private static Map<String, Object> gap() { return Json.map("t", "gap"); }
    @SafeVarargs
    private static Map<String, Object> btns(Map<String, Object>... items) { return Json.map("t", "btns", "items", new ArrayList<Object>(Arrays.asList((Object[]) items))); }
    private static Map<String, Object> btn(String label, String action, Object... args) { return Json.map("label", label, "action", action, "args", Json.map(args), "on", true); }
    private static Map<String, Object> view(String label, String arg) { return btn(label, "babel.view", "arg", arg); }
    private static Map<String, Object> panel(String title, List<Object> bl) { return Json.map("title", title, "blocks", bl); }
    private static Map<String, Object> res(String msg, boolean ok, String nextArg) { return Json.map("msg", msg, "ok", ok, "next", "babel", "nextArg", nextArg); }

    // ------------------------------------------------------------------ 台の右クリック

    public void click(ServerPlayer sp, ServerLevel lv, BlockPos pos) {
        long now = ks.now();
        String me = uid(sp);
        Hit hit = data().train.stationAt(dimOf(lv), pos.getX(), pos.getY(), pos.getZ());
        if (hit == null) { ks.bars().toast(sp.getUUID(), "§7この台は、訓練場として登録されていません(管理者が /keiba traincenter place で建てた建物で使えます)", now); return; }
        Kind k = hit.station.kind;
        switch (k) {
            case DESK: ks.ui().openJob(sp, "job:train"); return;
            case SPRINT_GOAL: {
                if (!data().train.sprinting(me)) { ks.bars().toast(sp.getUUID(), "§c先に、手前のスタート台を右クリックして「スタート」を押してください", now); return; }
                Jobs.Res r = data().train.sprintGoal(me, hit, now);
                if (!r.ok) { ks.bars().toast(sp.getUUID(), "§c" + r.msg, now); return; }
                clearHurdles(me);
                Snd.play(lv, pos.getX(), pos.getY(), pos.getZ(), "entity.player.levelup", 0.7F, 1.4F);
                showResult(sp, Game.SPRINT);
                return;
            }
            case POST: {
                boolean running = false;
                for (TrainCenter.Run ru : data().train.runs()) if (ru.uuid.equals(me) && ru.game == Game.POSTS) running = true;
                if (!running) {
                    if (hit.station.idx != 1) { ks.bars().toast(sp.getUUID(), "§c1番のポストから回りましょう(1番を右クリックすると遊び方が出ます)", now); return; }
                    pending.put(me, hit);
                    openIntro(sp, Game.POSTS);
                    return;
                }
                Jobs.Res r = data().train.postClick(me, hit, now);
                if (!r.ok) { ks.bars().toast(sp.getUUID(), "§c" + r.msg, now); return; }
                Snd.play(lv, pos.getX(), pos.getY(), pos.getZ(), "block.note_block.chime", 0.8F, 1.2F);
                if (r.id != null && !r.id.isEmpty()) showResult(sp, Game.POSTS);
                else ks.bars().toast(sp.getUUID(), "§e" + r.msg, now);
                return;
            }
            default: break;
        }
        Game g = k.game;
        if (g == null) return;
        pending.put(me, hit);
        // 途中の画面ゲームが残っていれば、続きから(利用料はもう払い済み)
        TrainGames.Session cur = data().train.session(me);
        if (cur != null && cur.game == g) { ks.ui().push(sp, "train", playVm(me, cur.game)); return; }
        openIntro(sp, g);
    }

    private void toastOrSay(ServerPlayer sp, Jobs.Res r, boolean chat) {
        if (chat) say(sp, r, r.ok);
        else ks.bars().toast(sp.getUUID(), (r.ok ? "§e" : "§c") + r.msg, ks.now());
    }

    private void say(ServerPlayer sp, Jobs.Res r, boolean good) {
        sp.sendSystemMessage(KeibaServer.line((good ? "§6[訓練場] §f" : "§6[訓練場] §c") + r.msg));
    }

    private void setLit(ServerLevel lv, BlockPos pos, boolean lit) {
        BlockState s = lv.getBlockState(pos);
        if (s.is(ModBlocks.TRAIN_STATION.get()) && s.getValue(TrainStationBlock.LIT) != lit)
            lv.setBlock(pos, s.setValue(TrainStationBlock.LIT, lit), 3);
    }

    // ------------------------------------------------------------------ 進行(0.5秒ごと)

    /** 訓練をぜんぶ強制終了する(強制終了キー・ダウン)。成績は付けず、障害物・光るポスト・HUD・専用画面を片付ける。 */
    private void endAll(ServerPlayer sp, String msg) {
        if (sp == null) return;
        String me = uid(sp);
        boolean wasViewing = viewing.remove(me) != null;
        data().train.forget(me); data().train.abortTimed(me);
        done.remove(me); pending.remove(me); clearHurdles(me); lastNext.remove(me);
        try { Net.sendHud(sp, Json.write(Json.map("train", Json.map()))); } catch (RuntimeException ignored) { }
        BlockPos old = litPost.remove(me);
        if (old != null) { for (ServerLevel l : ks.server().getAllLevels()) if (l.hasChunkAt(old)) setLit(l, old, false); }
        hudOn.remove(me);
        if (wasViewing) ks.ui().push(sp, "train", Json.map("page", "closed", "game", "", "msg", msg));
        if (msg != null && !msg.isEmpty()) { ks.bars().toast(sp.getUUID(), msg, ks.now()); sp.sendSystemMessage(KeibaServer.line("§6[訓練場] §f" + msg)); }
    }

    /** ダウン(倒れている)あいだは、訓練を続けられない: 途中のものを強制終了する。 */
    private void downCheck() {
        for (ServerPlayer sp : new ArrayList<>(ks.server().getPlayerList().getPlayers())) {
            String me = uid(sp);
            boolean busy = viewing.containsKey(me) || hudOn.contains(me) || data().train.active(me);
            if (busy && data().downs.isDown(me)) endAll(sp, "§c倒れたので、訓練は強制終了になりました");
        }
    }

    public void tick(long now) {
        sweepOnce();
        try { downCheck(); } catch (RuntimeException ignored) { }
        try { hud(now); } catch (RuntimeException ignored) { /* 表示の失敗で進行を止めない */ }
        List<Event> evs = data().train.tick(now);
        for (Event e : evs) {
            ServerPlayer sp = null;
            try { sp = ks.server().getPlayerList().getPlayer(UUID.fromString(e.uuid)); } catch (RuntimeException ignored) { }
            ServerLevel lv = null;
            for (ServerLevel l : ks.server().getAllLevels()) if (dimOf(l).equals(e.site.dim)) lv = l;
            int[] w = TrainCenter.worldOf(e.site, e.station);
            BlockPos bp = new BlockPos(w[0], w[1], w[2]);
            if (lv != null && lv.hasChunkAt(bp)) {
                setLit(lv, bp, e.lamp);
                if (e.lamp) Snd.play(lv, w[0], w[1], w[2], "block.note_block.pling", 1.2F, 1.6F);
            }
            if (sp == null) continue;
            if (e.lamp) ks.bars().toast(sp.getUUID(), "§c§l今だ! 右クリック!", now);
            else sp.sendSystemMessage(KeibaServer.line("§6[訓練場] §f" + e.text));
        }
    }

    public void forget(ServerPlayer pl) {
        String me = uid(pl);
        data().train.forget(me); data().train.abortTimed(me); done.remove(me); pending.remove(me); viewing.remove(me);
        clearHurdles(me); hudOn.remove(me);
    }

    // ------------------------------------------------------------------ 専用画面(クライアントの TrainScreen)

    private static Block vb(String id) { return BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("minecraft", id)); }
    private static final Block HURDLE_A = vb("orange_concrete"), HURDLE_B = vb("white_concrete");

    private ServerPlayer player(String uuid) {
        try { return ks.server().getPlayerList().getPlayer(UUID.fromString(uuid)); } catch (RuntimeException e) { return null; }
    }

    private static TrainPlan.Station goalOf(TrainPlan.Station start) {
        for (TrainPlan.Station s : TrainPlan.stations()) if (s.kind == Kind.SPRINT_GOAL && s.lane == start.lane) return s;
        return null;
    }

    private void openIntro(ServerPlayer sp, Game g) { ks.ui().push(sp, "train", introVm(sp, g, "")); }

    @SuppressWarnings("unchecked")
    private Map<String, Object> introVm(ServerPlayer sp, Game g, String err) {
        String me = uid(sp);
        long now = ks.now();
        viewing.put(me, g);
        Map<String, Object> v = data().train.viewOf(me, now);
        Map<String, Object> gm = null;
        for (Object o : Json.list(v, "games")) { Map<String, Object> x = (Map<String, Object>) o; if (g.name().equals(Json.str(x, "id", ""))) gm = x; }
        String why = data().train.why(me, g, now);
        Map<String, Object> vm = Json.map("page", "intro", "game", g.name(), "label", g.label, "howto", g.howto, "world", g.world,
                "can", why == null, "why", why == null ? "" : why, "err", err == null ? "" : err,
                "fee", TradeSettings.l("job.train.fee"), "left", (long) data().train.dailyLeft(me, now), "max", (long) data().train.dailyMax(me),
                "stat", g.stat, "statLabel", Jobs.STAT_LABEL.getOrDefault(g.stat, g.stat),
                "value", gm == null ? 0L : Json.l(gm, "value", 0), "exp", gm == null ? 0.0 : Json.d(gm, "exp", 0), "need", gm == null ? 0.0 : Json.d(gm, "need", 0),
                "best", gm == null ? "" : Json.str(gm, "best", ""),
                "rounds", g.world ? 0L : (long) TradeSettings.i("job.train." + g.name().toLowerCase() + ".rounds"),
                "qsec", g.world || g == Game.RHYTHM ? 0L : (long) TradeSettings.i("job.train." + g.name().toLowerCase() + ".sec"),
                "postSec", TradeSettings.l("job.train.posts.limitSec"),
                "tries", (long) TradeSettings.i("job.train.gate.tries"), "sec", TradeSettings.l("job.train.mash.sec"),
                "hurdles", (long) TradeSettings.i("job.train.sprint.hurdles"), "job", g.job.label, "wallet", ks.economy().balance(me));
        Hit h = pending.get(me);
        if (g == Game.SPRINT && h != null && h.station.kind == Kind.SPRINT_START) {
            TrainPlan.Station goal = goalOf(h.station);
            if (goal != null) { double d = TrainPlan.dist(h.station, goal); vm.put("dist", Math.round(d)); vm.put("parSec", Math.round(d / Math.max(0.5, TradeSettings.get("job.train.sprint.par")) * 10) / 10.0); }
        }
        if (g == Game.POSTS && h != null) vm.put("posts", (long) TrainPlan.posts(h.station.lane).size());
        return vm;
    }

    private Map<String, Object> playVm(String me, Game g) {
        Map<String, Object> f = data().train.frameOf(me);
        if (f == null) return null;
        Map<String, Object> m = new LinkedHashMap<>(f);
        m.put("page", "play"); m.put("game", g.name());
        return m;
    }

    /** 終わった結果をまとめて、結果の画面を出す(世界で行う種目用)。 */
    private void showResult(ServerPlayer sp, Game g) {
        Map<String, Object> vm = resultVm(sp, g, null);
        if (vm != null) ks.ui().push(sp, "train", vm);
    }

    private Map<String, Object> resultVm(ServerPlayer sp, Game g, Map<String, Object> frame) {
        String me = uid(sp);
        long now = ks.now();
        Map<String, Object> r = data().train.takeResult(me);
        if (r == null) return null;
        Map<String, Object> vm = new LinkedHashMap<>(r);
        vm.put("page", "result"); vm.put("game", g.name());
        vm.put("left", (long) data().train.dailyLeft(me, now));
        String why = data().train.why(me, g, now);
        vm.put("can", why == null); vm.put("why", why == null ? "" : why);
        if (frame != null) vm.put("frame", frame);
        sp.sendSystemMessage(KeibaServer.line("§6[訓練場] §f" + Json.str(r, "msg", "")));
        return vm;
    }

    /** クライアントの TrainScreen からの操作。返した画面を本人に送る(null なら何も送らない)。 */
    public Map<String, Object> uiAction(ServerPlayer sp, String action, Map<String, Object> a) {
        String me = uid(sp);
        long now = ks.now();
        if (action.equals("train.quit")) {   // 強制終了キー: 途中のものがあるときだけ
            if (viewing.containsKey(me) || hudOn.contains(me) || data().train.active(me)) endAll(sp, "§e訓練を強制終了しました(成績なし)");
            return null;
        }
        Game g = Game.of(Json.str(a, "game", ""));
        if (g == null) return null;
        switch (action) {
            case "train.intro": data().train.abortTimed(me); return introVm(sp, g, "");
            case "train.close": case "train.abort": {
                data().train.abortTimed(me);
                if (action.equals("train.abort")) data().train.abort(me);
                viewing.remove(me);
                return null;
            }
            case "train.start": return start(sp, g, now);
            case "train.in": {
                Map<String, Object> m = data().train.input(me, Json.str(a, "arg", ""), now);
                if (m == null) return introVm(sp, g, "訓練はもう終わっています");
                try {   // 音: リズムはパッドごとの音階、そのほかは正解・不正解の音
                    Map<String, Object> dd = Json.obj(m, "data");
                    String ev = Json.str(dd, "ev", "");
                    int pad = (int) Json.l(dd, "pick", -1);
                    float[] notes = {0.7F, 0.9F, 1.2F, 1.6F};
                    if (g == Game.RHYTHM && pad >= 0 && pad < 4) Snd.play(sp.level(), sp.getX(), sp.getY(), sp.getZ(), "block.note_block.bell", 0.7F, notes[pad]);
                    else if (ev.equals("ok") || ev.equals("scene")) Snd.play(sp.level(), sp.getX(), sp.getY(), sp.getZ(), "entity.experience_orb.pickup", 0.6F, 1.2F);
                    else if (ev.equals("ng") || ev.equals("near")) Snd.play(sp.level(), sp.getX(), sp.getY(), sp.getZ(), "block.note_block.bass", 0.7F, 0.7F);
                } catch (RuntimeException ignored) { }
                if (Json.b(m, "done", false)) { Map<String, Object> vm = resultVm(sp, g, m); if (vm != null) return vm; }
                Map<String, Object> vm = new LinkedHashMap<>(m);
                vm.put("page", "play"); vm.put("game", g.name());
                return vm;
            }
            case "train.gate": {
                String[] parts = Json.str(a, "ms", "").split(",");
                long[] ms = new long[parts.length];
                try { for (int i = 0; i < parts.length; i++) ms[i] = Long.parseLong(parts[i].trim()); } catch (NumberFormatException e) { return introVm(sp, g, "報告が読み取れませんでした"); }
                Jobs.Res r = data().train.gateReport(me, ms, now);
                if (!r.ok) return introVm(sp, g, r.msg);
                return resultVm(sp, g, null);
            }
            case "train.mash": {
                Jobs.Res r = data().train.mashReport(me, Json.i(a, "count", 0), now);
                if (!r.ok) return introVm(sp, g, r.msg);
                return resultVm(sp, g, null);
            }
            default: return null;
        }
    }

    private Map<String, Object> start(ServerPlayer sp, Game g, long now) {
        String me = uid(sp);
        Jobs.Res r;
        Rng rng = new Rng(now ^ me.hashCode() ^ 0x7A11L);
        switch (g) {
            case GATE: {
                r = data().train.gateBegin(me, now, rng);
                if (!r.ok) return introVm(sp, g, r.msg);
                List<Object> ds = new ArrayList<>();
                for (String x : r.id.split(",")) ds.add(Long.parseLong(x));
                return Json.map("page", "play", "game", g.name(), "delays", ds, "tries", r.n, "gs", TradeSettings.get("job.train.gate.s"),
                        "ga", TradeSettings.get("job.train.gate.s") + TradeSettings.get("job.train.gate.stepA"),
                        "gb", TradeSettings.get("job.train.gate.s") + TradeSettings.get("job.train.gate.stepB"),
                        "gc", TradeSettings.get("job.train.gate.s") + TradeSettings.get("job.train.gate.stepC"));
            }
            case MASH: {
                r = data().train.mashBegin(me, now);
                if (!r.ok) return introVm(sp, g, r.msg);
                return Json.map("page", "play", "game", g.name(), "sec", r.n, "goal", TradeSettings.get("job.train.mash.s"),
                        "pA", TradeSettings.get("job.train.mash.pA"), "pB", TradeSettings.get("job.train.mash.pB"), "pC", TradeSettings.get("job.train.mash.pC"));
            }
            case SPRINT: {
                Hit h = pending.get(me);
                if (h == null || h.station.kind != Kind.SPRINT_START) return introVm(sp, g, "手前のスタート台を右クリックしてから始めてください");
                TrainPlan.Station goal = goalOf(h.station);
                r = data().train.sprintStart(me, h, now);
                if (!r.ok) return introVm(sp, g, r.msg);
                int n = goal == null ? 0 : placeHurdles(sp, h, goal, rng);
                return Json.map("page", "go", "game", g.name(), "hurdles", (long) n, "text", "レーンの先のゴール台まで走れ! 障害物はジャンプで越える");
            }
            case POSTS: {
                Hit h = pending.get(me);
                if (h == null || h.station.kind != Kind.POST || h.station.idx != 1) return introVm(sp, g, "1番のポストを右クリックしてから始めてください");
                r = data().train.postClick(me, h, now);
                if (!r.ok) return introVm(sp, g, r.msg);
                return Json.map("page", "go", "game", g.name(), "hurdles", 0L, "text", "光っている次のポストを、順に右クリック!");
            }
            default: {
                r = data().train.startUi(me, g, now, rng);
                if (!r.ok) return introVm(sp, g, r.msg);
                return playVm(me, g);
            }
        }
    }

    // ------------------------------------------------------------------ 障害物(坂路ダッシュのレーンに出る壁)

    private static String keyOf(String dim, int x, int y, int z) { return dim + "|" + x + "|" + y + "|" + z; }
    private final Map<String, List<Double>> hurdleFrac = new HashMap<>();

    private ServerLevel levelOf(String dim) {
        for (ServerLevel l : ks.server().getAllLevels()) if (dimOf(l).equals(dim)) return l;
        return null;
    }

    private int placeHurdles(ServerPlayer sp, Hit h, TrainPlan.Station goal, Rng rng) {
        String me = uid(sp);
        clearHurdles(me);
        ServerLevel lv = levelOf(h.site.dim);
        if (lv == null) return 0;
        List<int[]> spots = TrainCenter.hurdleSpots(h.station, goal, rng);
        List<String> mine = new ArrayList<>();
        List<Double> fr = new ArrayList<>();
        for (int[] sp0 : spots) {
            fr.add((sp0[1] - h.station.w) / (double) Math.max(1, goal.w - h.station.w));
            Block bl = rng.nextInt(2) == 0 ? HURDLE_A : HURDLE_B;
            for (int du = -2; du <= 2; du++) {
                int[] w = TrainPlan.world(h.site.x, h.site.y, h.site.z, h.site.rot, sp0[0] + du, sp0[1], 0);
                BlockPos bp = new BlockPos(w[0], w[1], w[2]);
                String key = keyOf(h.site.dim, w[0], w[1], w[2]);
                Set<String> own = hurdleOwners.get(key);
                if (own == null) {
                    if (!lv.getBlockState(bp).isAir()) continue;
                    lv.setBlock(bp, bl.defaultBlockState(), 3);
                    own = new HashSet<>();
                    hurdleOwners.put(key, own);
                }
                own.add(me); mine.add(key);
            }
        }
        myHurdles.put(me, mine);
        hurdleFrac.put(me, fr);
        data().train.hurdleKeys(hurdleOwners.keySet());
        return spots.size();
    }

    private void clearHurdles(String me) {
        hurdleFrac.remove(me);
        List<String> keys = myHurdles.remove(me);
        if (keys == null) return;
        for (String key : keys) {
            Set<String> own = hurdleOwners.get(key);
            if (own == null) continue;
            own.remove(me);
            if (own.isEmpty()) { hurdleOwners.remove(key); breakHurdle(key); }
        }
        data().train.hurdleKeys(hurdleOwners.keySet());
    }

    private void breakHurdle(String key) {
        try {
            String[] p = key.split("\\|");
            ServerLevel lv = levelOf(p[0]);
            if (lv == null) return;
            BlockPos bp = new BlockPos(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
            BlockState st = lv.getBlockState(bp);
            if (st.is(HURDLE_A) || st.is(HURDLE_B)) lv.setBlock(bp, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        } catch (RuntimeException ignored) { }
    }

    /** サーバーが落ちたとき残った障害物を、最初の1回だけ片付ける。 */
    private void sweepOnce() {
        if (swept) return;
        swept = true;
        try {
            for (String k : data().train.hurdleKeys()) breakHurdle(k);
            data().train.hurdleKeys(new ArrayList<String>());
        } catch (RuntimeException ignored) { }
    }

    // ------------------------------------------------------------------ 走っている間の表示(HUD)

    private void hud(long now) {
        Set<String> active = new HashSet<>();
        for (TrainCenter.Run ru : data().train.runs()) {
            ServerPlayer sp = player(ru.uuid);
            if (sp == null) continue;
            active.add(ru.uuid);
            long el = now - ru.startMs;
            Map<String, Object> m;
            if (ru.game == Game.SPRINT) {
                TrainPlan.Station goal = goalOf(ru.start);
                double frac = 0;
                if (goal != null) {
                    int[] s = TrainCenter.worldOf(ru.site, ru.start), e = TrainCenter.worldOf(ru.site, goal);
                    double dx = e[0] - s[0], dz = e[2] - s[2], l2 = Math.max(1.0, dx * dx + dz * dz);
                    frac = Math.max(0, Math.min(1, ((sp.getX() - (s[0] + 0.5)) * dx + (sp.getZ() - (s[2] + 0.5)) * dz) / l2));
                }
                List<Object> hf = new ArrayList<>(); List<Double> fr = hurdleFrac.get(ru.uuid); if (fr != null) hf.addAll(fr);
                double par = goal == null ? 0 : TrainPlan.dist(ru.start, goal) / Math.max(0.5, TradeSettings.get("job.train.sprint.par"));
                m = Json.map("game", "SPRINT", "el", el, "frac", frac, "hurdles", hf, "par", par);
            } else {
                m = Json.map("game", "POSTS", "el", el, "next", (long) ru.next, "total", (long) ru.total,
                        "limit", TradeSettings.l("job.train.posts.limitSec"));
                try {   // 次のポストだけ光らせる。どこにあるか(矢印・距離)を送り、柱状のパーティクルでも目立たせる
                    List<TrainPlan.Station> ps = TrainPlan.posts(ru.start.lane);
                    if (ru.next >= 1 && ru.next <= ps.size()) {
                        int[] w = TrainCenter.worldOf(ru.site, ps.get(ru.next - 1));
                        BlockPos bp = new BlockPos(w[0], w[1], w[2]);
                        BlockPos old = litPost.get(ru.uuid);
                        ServerLevel lv = levelOf(ru.site.dim);
                        if (lv != null && !bp.equals(old)) {
                            if (old != null) setLit(lv, old, false);
                            setLit(lv, bp, true);
                            litPost.put(ru.uuid, bp);
                        }
                        Integer ln = lastNext.put(ru.uuid, ru.next);
                        if (lv != null) {
                            if (ln != null && ln != ru.next) Snd.play(lv, w[0], w[1], w[2], "block.note_block.chime", 1.2F, 0.8F + 0.1F * ru.next);
                            lv.sendParticles(ParticleTypes.END_ROD, w[0] + 0.5, w[1] + 1.6, w[2] + 0.5, 5, 0.12, 1.1, 0.12, 0.01);
                            lv.sendParticles(ParticleTypes.GLOW, w[0] + 0.5, w[1] + 0.6, w[2] + 0.5, 3, 0.4, 0.3, 0.4, 0.0);
                        }
                        double dx = w[0] + 0.5 - sp.getX(), dz = w[2] + 0.5 - sp.getZ();
                        double want = Math.toDegrees(Math.atan2(-dx, dz)), rel = want - sp.getYRot();
                        rel = ((rel % 360) + 540) % 360 - 180;
                        m.put("dist", Math.round(Math.sqrt(dx * dx + dz * dz) * 10) / 10.0);
                        m.put("ang", Math.round(rel));
                    }
                } catch (RuntimeException ignored) { }
            }
            Net.sendHud(sp, Json.write(Json.map("train", m)));
        }
        for (String u : new ArrayList<>(hudOn)) {
            if (active.contains(u)) continue;
            lastNext.remove(u);
            ServerPlayer sp = player(u);
            if (sp != null) Net.sendHud(sp, Json.write(Json.map("train", Json.map())));
            BlockPos old = litPost.remove(u);
            if (old != null) { for (ServerLevel l : ks.server().getAllLevels()) if (l.hasChunkAt(old)) setLit(l, old, false); }
        }
        hudOn.clear(); hudOn.addAll(active);
        for (String u : new ArrayList<>(myHurdles.keySet())) if (!data().train.sprinting(u)) clearHurdles(u);
    }

    // ------------------------------------------------------------------ 画面

    public Map<String, Object> screen(ServerPlayer pl, String arg) {
        String[] a = arg.split(":");
        String sub = a.length > 1 ? a[1] : "train";
        if (sub.equals("trainplay")) return playScreen(pl);
        return homeScreen(pl);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> homeScreen(ServerPlayer pl) {
        String me = uid(pl);
        long now = ks.now();
        Map<String, Object> v = data().train.viewOf(me, now);
        List<Object> bl = new ArrayList<>();
        bl.add(p("騎手・調教師のための、豪華なトレーニング施設です。台を右クリックしてミニゲームを遊ぶと、成績に応じて訓練ポイントがたまり、たまると能力値が上がります(いまのランクの上限まで)。"));
        if (!Json.b(v, "on", true)) { bl.add(dim("ジョブ訓練場は、いまお休み中です。")); bl.add(btns(btn("閉じる", "babel.job.close"))); return panel("ジョブ訓練場", bl); }
        List<Object> sites = Json.list(v, "sites");
        if (sites.isEmpty()) bl.add(dim("まだ訓練場の建物がありません。管理者が /keiba traincenter place で建てられます。"));
        for (Object o : sites) {
            Map<String, Object> s = (Map<String, Object>) o;
            bl.add(kv(Json.str(s, "name", ""), Json.str(s, "dim", "") + " " + Json.l(s, "x", 0) + ", " + Json.l(s, "y", 0) + ", " + Json.l(s, "z", 0) + (Json.b(s, "built", false) ? "" : (Json.b(s, "building", false) ? "(工事中)" : "(未完成)"))));
        }
        if (v.get("games") == null) {
            bl.add(gap()); bl.add(dim("騎手か調教師のジョブに就くと、遊べる種目が出ます。"));
            bl.add(btns(btn("閉じる", "babel.job.close")));
            return panel("ジョブ訓練場", bl);
        }
        bl.add(gap());
        bl.add(kv("きょうの訓練", "あと " + Json.l(v, "left", 0) + " / " + Json.l(v, "max", 0) + "回"));
        bl.add(kv("利用料(1回)", Money.fmt(Json.l(v, "fee", 0))));
        bl.add(kv("これまでの訓練", Json.l(v, "total", 0) + "回"));
        for (Object o : Json.list(v, "games")) {
            Map<String, Object> g = (Map<String, Object>) o;
            bl.add(gap());
            bl.add(h(Json.str(g, "label", "") + (Json.b(g, "world", false) ? "(台で遊ぶ)" : "(台の画面で遊ぶ)")));
            bl.add(dim(Json.str(g, "howto", "")));
            bl.add(kv(Json.str(g, "statLabel", ""), Json.l(g, "value", 0) + "  次の+1まで " + g.get("exp") + " / " + g.get("need") + (Json.str(g, "best", "").isEmpty() ? "" : "  自己ベスト " + Json.str(g, "best", ""))));
        }
        bl.add(gap());
        bl.add(btns(view("更新", "job:train"), view("ジョブ手帳へ", "job"), btn("閉じる", "babel.job.close")));
        return panel("ジョブ訓練場", bl);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> playScreen(ServerPlayer pl) {
        String me = uid(pl);
        Map<String, Object> f = data().train.frameOf(me);
        boolean fin = false;
        if (f == null) { f = done.get(me); fin = f != null; }
        List<Object> bl = new ArrayList<>();
        if (f == null) {
            bl.add(p("遊んでいる種目はありません。訓練場の台を右クリックして始めましょう。"));
            bl.add(btns(view("訓練場のようす", "job:train"), btn("閉じる", "babel.job.close")));
            return panel("訓練", bl);
        }
        for (Object o : Json.list(f, "lines")) bl.add(p(String.valueOf(o)));
        if (fin) {
            bl.add(gap());
            bl.add(h("成績 " + Json.str(f, "gradeLabel", "")));
            bl.add(p(Json.str(f, "result", "")));
            bl.add(gap());
            bl.add(btns(view("訓練場のようす", "job:train"), btn("閉じる", "babel.job.tclose")));
        } else {
            bl.add(gap());
            List<Map<String, Object>> row = new ArrayList<>();
            for (Object o : Json.list(f, "buttons")) { Map<String, Object> b = (Map<String, Object>) o; row.add(btn(Json.str(b, "label", ""), "babel.job.tg", "arg", Json.str(b, "arg", ""))); }
            @SuppressWarnings("unchecked") Map<String, Object>[] arr = row.toArray(new Map[0]);
            bl.add(btns(arr));
            bl.add(dim("途中でやめても、台をもう一度右クリックすれば続きから遊べます(利用料はもう一度かかりません)。"));
            bl.add(btns(btn("やめる(成績なし)", "babel.job.tabort")));
        }
        return panel(Json.str(f, "title", "訓練"), bl);
    }

    public Map<String, Object> action(ServerPlayer pl, String act, Map<String, Object> a) {
        String me = uid(pl);
        long now = ks.now();
        switch (act) {
            case "tg": {
                Map<String, Object> m = data().train.input(me, Json.str(a, "arg", ""), now);
                if (m == null) return res("訓練はもう終わっています", false, "job:train");
                if (Json.b(m, "done", false)) {
                    done.put(me, m);
                    String r = Json.str(m, "result", "");
                    if (!r.isEmpty()) pl.sendSystemMessage(KeibaServer.line("§6[訓練場] §f" + r));
                }
                return res("", true, "job:trainplay");
            }
            case "tabort": data().train.abort(me); done.remove(me); return res("やめました", true, "job:train");
            case "tclose": done.remove(me); return Json.map("msg", "", "ok", true, "next", "!close", "nextArg", "");
            default: return res("そのボタンは使えません", false, "job");
        }
    }
}
