package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.core.Jobs.Job;
import com.keiba.core.WildSpawn.Point;
import com.keiba.core.WildSpawn.Wild;
import com.keiba.mc.entity.ModEntities;
import com.keiba.mc.entity.RaceHorseEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * 野生馬(馬探屋のしごと)のゲーム側。スポーンブロックの地点にいる野生馬を、近くにプレイヤーがいるあいだだけエンティティとして出し、
 * 望遠鏡でのぞく・近づいて右クリック → 捕まえる画面、地点の管理画面(OP) を受け持つ。
 * 馬そのもの(ランク・系統・脚質・毛色の抽選、入れ替わり、捕まえる判定)は com.keiba.core の WildSpawn / JobScout。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。
 */
public final class WildService {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private final KeibaServer ks;
    private final Map<String, UUID> ents = new HashMap<>();
    private final Map<UUID, Long> peekCd = new HashMap<>();
    private int beat;

    public WildService(KeibaServer ks) { this.ks = ks; }

    private GameData data() { return ks.data(); }
    private static String uid(ServerPlayer p) { return p.getStringUUID(); }
    private static String dimOf(ServerLevel lv) { return lv.dimension().identifier().toString(); }

    private ServerLevel levelOf(String dim) {
        try {
            return ks.server().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static boolean isWildId(String id) { return id != null && id.startsWith("wd"); }

    // ------------------------------------------------------------------ 地点の登録(ブロック・コマンド)

    public Point registerPoint(ServerPlayer sp, ServerLevel lv, BlockPos pos) {
        long now = ks.now();
        Point p = data().wild.addPoint("", dimOf(lv), pos.getX(), pos.getY(), pos.getZ(), now);
        data().wild.fillNow(p.id, now);
        sp.sendSystemMessage(KeibaServer.line("§6[野生馬] §f地点「" + p.name + "」(" + p.id + ")を登録しました。馬が出ます(近くにプレイヤーがいるあいだだけ姿が見えます)。ブロックを右クリックで設定を開けます。"));
        return p;
    }

    public void openAdmin(ServerPlayer sp, ServerLevel lv, BlockPos pos) {
        Point p = data().wild.pointAt(dimOf(lv), pos.getX(), pos.getY(), pos.getZ());
        if (p == null) p = registerPoint(sp, lv, pos);
        ks.ui().openJob(sp, "job:wildadm:" + p.id);
    }

    // ------------------------------------------------------------------ 毎秒: 馬の出し入れ

    public void tick(long now) {
        if (TradeSettings.i("wild.enabled") == 0) { clearAll(); return; }
        beat++;
        List<Point> pts = data().wild.points();
        boolean check = beat % 10 == 0;
        Set<String> alive = new HashSet<>();
        double show = TradeSettings.get("wild.showRange");
        for (Point p : pts) {
            ServerLevel lv = levelOf(p.dim);
            if (lv == null) continue;
            BlockPos bp = new BlockPos(p.x, p.y, p.z);
            if (check && lv.hasChunkAt(bp) && !lv.getBlockState(bp).is(com.keiba.mc.block.ModBlocks.WILD_SPAWN.get())) {   // ブロックが壊された
                data().wild.removePoint(p.id);
                LOG.info("[keiba] 野生馬の地点 {} はブロックがなくなったので外しました", p.id);
                continue;
            }
            boolean near = false;
            for (ServerPlayer pl : lv.players()) {
                double dx = pl.getX() - (p.x + 0.5), dz = pl.getZ() - (p.z + 0.5);
                if (dx * dx + dz * dz <= show * show) { near = true; break; }
            }
            double rad = data().wild.val(p, "wild.radius");
            if (!near || !lv.hasChunkAt(bp)) {
                for (Wild w : p.wilds) despawn(w.id);
                continue;
            }
            for (Wild w : new ArrayList<>(p.wilds)) {
                alive.add(w.id);
                Entity cur = entity(lv, w.id);
                if (cur == null) spawn(lv, p, w, rad);
                else if (cur instanceof RaceHorseEntity rh) leash(rh, p, rad);
            }
            if (check) sweep(lv, p, rad);
        }
        for (Iterator<Map.Entry<String, UUID>> it = ents.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, UUID> e = it.next();
            if (!alive.contains(e.getKey())) { despawnEntity(e.getValue()); it.remove(); }
        }
        showIds();
        if (beat % 60 == 0) peekCd.keySet().removeIf(u -> ks.server().getPlayerList().getPlayer(u) == null);
    }

    /** 管理者だけに見える、地点の識別番号(近づくと画面の下に出る)。 */
    private void showIds() {
        for (ServerPlayer sp : ks.server().getPlayerList().getPlayers()) {
            if (!AdminService.isAdmin(sp)) continue;
            String dim = dimOf((ServerLevel) sp.level());
            Point best = null; double bd = 12.0 * 12.0;
            for (Point p : data().wild.points()) {
                if (!p.dim.equals(dim)) continue;
                double dx = p.x + 0.5 - sp.getX(), dy = p.y + 0.5 - sp.getY(), dz = p.z + 0.5 - sp.getZ();
                double d = dx * dx + dy * dy + dz * dz;
                if (d < bd) { bd = d; best = p; }
            }
            if (best != null)
                sp.sendSystemMessage(KeibaServer.line("§6[野生馬の地点] §f" + best.id + " 「" + best.name + "」 §7馬 " + best.wilds.size() + "頭 / 補充待ち " + best.refill.size() + " (管理者だけに見えます)"), true);
        }
    }

    private void clearAll() {
        for (UUID u : ents.values()) despawnEntity(u);
        ents.clear();
    }

    private Entity entity(ServerLevel lv, String wildId) {
        UUID u = ents.get(wildId);
        if (u == null) return null;
        Entity e = lv.getEntity(u);
        if (e == null || e.isRemoved()) { ents.remove(wildId); return null; }
        return e;
    }

    private void despawnEntity(UUID u) {
        for (ServerLevel lv : ks.server().getAllLevels()) {
            Entity e = lv.getEntity(u);
            if (e != null) { e.discard(); return; }
        }
    }

    public void despawn(String wildId) {
        UUID u = ents.remove(wildId);
        if (u != null) despawnEntity(u);
    }

    private void spawn(ServerLevel lv, Point p, Wild w, double rad) {
        Random r = new Random(w.id.hashCode() * 31L + p.id.hashCode());
        double ang = r.nextDouble() * Math.PI * 2, dist = Math.sqrt(r.nextDouble()) * Math.max(1, rad);
        int x = (int) Math.floor(p.x + 0.5 + Math.cos(ang) * dist), z = (int) Math.floor(p.z + 0.5 + Math.sin(ang) * dist);
        if (!lv.hasChunkAt(new BlockPos(x, p.y, z))) { x = p.x; z = p.z; }
        // 埋もれない高さ(足もとが地面で、頭の上が2ブロック空いている所)。見つからなければ、ブロックのすぐ上
        int y = Spots.groundY(lv, x, p.y + 1, z, 5, 10, Integer.MIN_VALUE);
        if (y == Integer.MIN_VALUE) { x = p.x; z = p.z; y = Spots.groundY(lv, x, p.y + 1, z, 3, 3, p.y + 1); }
        RaceHorseEntity e = ModEntities.RACE_HORSE.get().create(lv, EntitySpawnReason.COMMAND);
        if (e == null) return;
        e.setPos(x + 0.5, y, z + 0.5);
        e.bindWild(w.id, w.horse);
        // 野生馬はダメージを受けない(Protection.onDamage が、設定に関係なく無効にする)
        lv.addFreshEntity(e);
        ents.put(w.id, e.getUUID());
    }

    /** 地点から離れすぎた馬は、地点のほうへ戻る。 */
    private void leash(RaceHorseEntity e, Point p, double rad) {
        double dx = e.getX() - (p.x + 0.5), dz = e.getZ() - (p.z + 0.5);
        if (dx * dx + dz * dz > (rad + 3) * (rad + 3)) e.getNavigation().moveTo(p.x + 0.5, p.y + 1, p.z + 0.5, 1.0);
    }

    /** 再起動で残った・重複した野生馬のエンティティ(データにない馬)を片づける。 */
    private void sweep(ServerLevel lv, Point p, double rad) {
        AABB box = new AABB(p.x - rad - 24, p.y - 24, p.z - rad - 24, p.x + rad + 25, p.y + 24, p.z + rad + 25);
        Set<UUID> keep = new HashSet<>(ents.values());
        for (RaceHorseEntity e : lv.getEntitiesOfClass(RaceHorseEntity.class, box, x -> isWildId(x.getHorseId()))) {
            if (keep.contains(e.getUUID()) && data().wild.find(e.getHorseId()) != null) continue;
            e.discard();
        }
    }

    // ------------------------------------------------------------------ 望遠鏡

    private static String compass(double dx, double dz) {
        double a = Math.toDegrees(Math.atan2(dx, -dz));   // 北=0, 東=90
        String[] n = {"北", "北東", "東", "南東", "南", "南西", "西", "北西"};
        return n[(int) Math.floorMod(Math.round(a / 45.0), 8)];
    }

    /** 望遠鏡をのぞく: 向いている先の野生馬(いちばん真ん中にいるもの)を見立てる。 */
    public void peek(ServerPlayer sp) {
        long now = ks.now();
        String me = uid(sp);
        Jobs.Profile pr = data().jobs.profile(me);
        if (pr == null || pr.job != Job.SCOUT) { sp.sendSystemMessage(KeibaServer.line("§c[望遠鏡] これは馬探屋の道具です。馬探屋のジョブに就いている人だけが使えます(ジョブ手帳から就けます)")); return; }
        Long last = peekCd.get(sp.getUUID());
        long cd = TradeSettings.l("wild.scope.cdSec") * 1000L;
        if (last != null && now - last < cd) return;
        peekCd.put(sp.getUUID(), now);
        double range = data().scout.scopeRange(me);
        Vec3 eye = sp.getEyePosition(), look = sp.getLookAngle();
        ServerLevel lv = (ServerLevel) sp.level();
        AABB box = new AABB(eye, eye).inflate(range);
        RaceHorseEntity best = null; double bestDot = 0.985;
        for (RaceHorseEntity e : lv.getEntitiesOfClass(RaceHorseEntity.class, box, x -> isWildId(x.getHorseId()))) {
            Vec3 to = e.position().add(0, e.getBbHeight() * 0.6, 0).subtract(eye);
            double len = to.length();
            if (len > range || len < 1.0) continue;
            double dot = look.dot(to.scale(1.0 / len));
            if (dot > bestDot && sp.hasLineOfSight(e)) { best = e; bestDot = dot; }
        }
        if (best == null) { sp.sendSystemMessage(KeibaServer.line("§7[望遠鏡] のぞいてみたが、野生の馬は見えない(見える距離 " + Math.round(range) + "m。馬のほうへ向けて右クリック)")); return; }
        Map<String, Object> ins = data().scout.inspect(me, best.getHorseId(), false, now);
        if (ins == null) { sp.sendSystemMessage(KeibaServer.line("§7[望遠鏡] その馬は、もう去ってしまったようだ")); return; }
        ks.ui().openJob(sp, "job:wildscope:" + best.getHorseId());
        best.addEffect(new MobEffectInstance(MobEffects.GLOWING, 60, 0, true, false));
    }

    // ------------------------------------------------------------------ 捕まえる(馬を右クリック)

    /** 野生馬を右クリックしたとき(RaceHorseEntity から)。 */
    public void onWildClick(ServerPlayer sp, RaceHorseEntity e) {
        long now = ks.now();
        String me = uid(sp);
        Wild w = data().wild.find(e.getHorseId());
        if (w == null) { e.discard(); return; }
        Jobs.Profile pr = data().jobs.profile(me);
        if (pr == null || pr.job != Job.SCOUT || !Jobs.enabled()) {
            ks.bars().toast(sp.getUUID(), "§7野生の馬だ。捕まえられるのは、馬探屋のジョブに就いている人だけです", now);
            return;
        }
        double cr = data().scout.captureRange(me);
        if (sp.distanceToSqr(e) > cr * cr) { ks.bars().toast(sp.getUUID(), "§c遠すぎます。もう少し近づいてください(" + Math.round(cr) + "mまで)", now); return; }
        ks.ui().openJob(sp, "job:wild:" + w.id);
    }

    private static List<Object> blocks() { return new ArrayList<>(); }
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
    private static Map<String, Object> close(String msg, boolean ok) { return Json.map("msg", msg, "ok", ok, "next", "!close", "nextArg", ""); }

    /** 見立ての部品: 左に能力グラフ(ぼんやり)、右に項目、下にスキル。クライアントの "scope" ブロック。 */
    private static Map<String, Object> scopeBlock(Map<String, Object> ins) {
        List<Object> skills = new ArrayList<>(Json.list(ins, "skillsKnown"));
        return Json.map("t", "scope", "bars", Json.list(ins, "bars"), "rows", Json.list(ins, "rows"), "skills", skills, "hidden", Json.l(ins, "skillsHidden", -1));
    }

    /** 望遠鏡をのぞいた画面(見るだけ)。のぞいた段階の見立て。 */
    public Map<String, Object> scopeScreen(ServerPlayer pl, String wildId) {
        long now = ks.now();
        String me = uid(pl);
        Map<String, Object> ins = data().scout.inspect(me, wildId, false, now);
        List<Object> bl = blocks();
        if (ins == null) {
            bl.add(p("この馬は、もう去ってしまいました。"));
            bl.add(btns(btn("閉じる", "babel.job.close")));
            return panel("望遠鏡", bl);
        }
        bl.add(h(Json.str(ins, "sex", "") + "  " + Json.str(ins, "age", "") + "歳  (見立ての段階 " + Json.l(ins, "level", 1) + "/5)"));
        bl.add(scopeBlock(ins));
        for (Object c : Json.list(ins, "comments")) bl.add(dim("・" + c));
        bl.add(kv("捕まえやすさ", Json.l(ins, "chance", 0) + "%"));
        bl.add(dim("ジョブのランクとスキルが上がると、??? が減って、グラフや素質ランクの範囲がせまくなります。近づいて右クリックすると、もう少しくわしく見られます。"));
        bl.add(gap());
        bl.add(btns(btn("閉じる", "babel.job.close")));
        return panel("望遠鏡でのぞく", bl);
    }

    /** 捕まえる画面(近づいたので、くわしく見立てられる)。 */
    public Map<String, Object> captureScreen(ServerPlayer pl, String wildId) {
        long now = ks.now();
        String me = uid(pl);
        Map<String, Object> ins = data().scout.inspect(me, wildId, true, now);
        List<Object> bl = blocks();
        if (ins == null) {
            bl.add(p("この馬は、もう去ってしまいました。"));
            bl.add(btns(btn("閉じる", "babel.job.close")));
            return panel("野生の馬", bl);
        }
        bl.add(h(Json.str(ins, "sex", "") + "  " + Json.str(ins, "age", "") + "歳  (見立ての段階 " + Json.l(ins, "level", 1) + "/5)"));
        bl.add(scopeBlock(ins));
        for (Object c : Json.list(ins, "comments")) bl.add(dim("・" + c));
        bl.add(kv("捕まえやすさ", Json.l(ins, "chance", 0) + "%(挑戦 " + Json.l(ins, "tries", 0) + " / " + Json.l(ins, "triesMax", 0) + ")"));
        bl.add(kv("道具代", Money.fmt(Json.l(ins, "cost", 0))));
        bl.add(kv("この地点にいられる時間", "あと約" + Json.l(ins, "leftMin", 0) + "分"));
        bl.add(dim("捕まえた馬はあなたの馬になり、牧場に迎えられます。失敗しても、回数の範囲でやり直せます(使い切ると逃げられます)。"));
        bl.add(gap());
        bl.add(btns(Json.map("label", "捕まえる", "action", "babel.job.capture", "args", Json.map("id", wildId), "on", true, "color", "green"), btn("やめる", "babel.job.close")));
        return panel("野生の馬を捕まえる", bl);
    }

    public Map<String, Object> captureAction(ServerPlayer pl, String wildId) {
        long now = ks.now();
        String me = uid(pl);
        Wild w = data().wild.find(wildId);
        Entity ent = null;
        UUID eu = ents.get(wildId);
        if (eu != null) ent = ((ServerLevel) pl.level()).getEntity(eu);
        if (w == null) return close("その馬は、もう去ってしまいました", false);
        double cr = data().scout.captureRange(me) + 2.0;
        if (ent == null || ent.isRemoved() || pl.distanceToSqr(ent) > cr * cr) return res("馬から離れすぎています。近づいてください", false, "job:wild:" + wildId);
        JobScout.Catch c = data().scout.capture(me, wildId, pl.getGameProfile().name(), now, new Rng(now ^ me.hashCode() ^ 0x5CA7L));
        if (c.ok && c.horse != null) {
            despawn(wildId);
            if (!ks.paddock().receiveCaught(pl, c.horse)) ks.ranch().placeNewHorse(pl, c.horse);   // 放牧ブロックがあれば、そこへ
            return close(c.msg, true);
        }
        if (data().wild.find(wildId) == null) {   // 逃げられた
            despawn(wildId);
            ((ServerLevel) pl.level()).sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD, pl.getX(), pl.getY() + 1, pl.getZ(), 12, 0.6, 0.3, 0.6, 0.05);
            return close(c.msg, false);
        }
        return res(c.msg, false, "job:wild:" + wildId);
    }

    // ------------------------------------------------------------------ 管理画面(OP)

    private static final String[][] SECTIONS = {
            {"出現数と入れ替わり", "wild.perPoint", "wild.rotateMin", "wild.respawnMin", "wild.radius", "wild.fillyPct", "wild.ageMin", "wild.ageMax"},
            {"ランクの出やすさ(重み)", "wild.rank.1", "wild.rank.2", "wild.rank.3", "wild.rank.4", "wild.rank.5"},
            {"○○系の出やすさ", "wild.line.0", "wild.line.1", "wild.line.2", "wild.line.3", "wild.line.4", "wild.line.5", "wild.line.none", "wild.line.pot"},
            {"脚質の出やすさ", "wild.style.0", "wild.style.1", "wild.style.2", "wild.style.3"},
            {"毛色の出やすさ", "wild.coat.0", "wild.coat.1", "wild.coat.2", "wild.coat.3", "wild.coat.4", "wild.coat.5", "wild.coat.6", "wild.coat.7"},
            {"柄(ぶち・まだら)", "wild.pat.roan", "wild.pat.pinto", "wild.pat.dapple"},
            {"成長タイプの出やすさ", "wild.growth.0", "wild.growth.1", "wild.growth.2", "wild.growth.3", "wild.growth.4"},
            {"特殊な姿(馬いがい)の出やすさ", "wild.look.none", "wild.look.overlord", "wild.look.creeper", "wild.look.golem", "wild.look.dragon", "wild.look.pegasus", "wild.look.bicorn",
                    "wild.look.unicorn", "wild.look.skeleton", "wild.look.zombie", "wild.look.magma", "wild.look.frost", "wild.look.wraith"},
    };

    private static double stepOf(String key, TradeSettings.Def d) {
        if (key.equals("wild.perPoint") || key.equals("wild.respawnMin") || key.equals("wild.radius")) return 1;
        if (key.equals("wild.ageMin") || key.equals("wild.ageMax")) return 0.1;
        if (key.equals("wild.rotateMin")) return 5;
        if (key.startsWith("wild.growth.")) return 5;
        if (key.equals("wild.look.none")) return 100;
        if (key.startsWith("wild.look.")) return 1;
        return Math.max(1, Math.round((d.max - d.min) / 20.0));
    }

    private static String num(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(Math.round(v * 10) / 10.0); }

    public Map<String, Object> adminScreen(ServerPlayer pl, String arg) {
        if (!AdminService.isAdmin(pl)) return panel("野生馬", new ArrayList<>(List.of(p("管理者だけが開けます。"))));
        long now = ks.now();
        String[] a = arg.split(":");
        List<Object> bl = blocks();
        Point pt = a.length > 2 ? data().wild.point(a[2]) : null;
        if (pt == null) {
            bl.add(p("野生馬のスポーン地点です。ブロック「野生馬のスポーンブロック」を置くと地点が増えます(/keiba wild block でもらえます)。全体の設定は、管理Webの「設定」→「野生馬」でも変えられます。"));
            bl.add(kv("野生馬の機能", TradeSettings.i("wild.enabled") != 0 ? "有効" : "無効"));
            List<Point> pts = data().wild.points();
            if (pts.isEmpty()) bl.add(dim("まだ地点がありません。"));
            for (Point q : pts) {
                bl.add(gap());
                bl.add(h(q.name + "(" + q.id + ")"));
                bl.add(kv("場所", q.dim + " " + q.x + ", " + q.y + ", " + q.z));
                bl.add(kv("いる馬", q.wilds.size() + "頭(補充待ち " + q.refill.size() + ")"));
                bl.add(btns(view("設定する", "job:wildadm:" + q.id), btn("いま満たす", "babel.job.wfill", "id", q.id), btn("全部入れ替え", "babel.job.wreroll", "id", q.id)));
            }
            bl.add(gap());
            bl.add(btns(btn("いまの足もとを地点にする", "babel.job.wadd"), btn("閉じる", "babel.job.close")));
            return panel("野生馬の地点", bl);
        }
        bl.add(h(pt.name + "(" + pt.id + ")"));
        bl.add(kv("場所", pt.dim + " " + pt.x + ", " + pt.y + ", " + pt.z));
        bl.add(kv("いま出ている馬", pt.wilds.size() + "頭"));
        for (Wild w : pt.wilds) bl.add(dim("・" + WildSpawn.RANK_JA[w.quality] + " " + w.horse.sex.label + " " + (w.horse.lineage.isEmpty() ? "系統なし" : w.horse.lineage) + " " + w.horse.style.label + " " + w.horse.coat.japaneseName() + "(あと" + Math.max(0, Ops.elapsed(now, w.expiresMs) / 60_000L) + "分)"));
        bl.add(btns(btn("いま満たす", "babel.job.wfill", "id", pt.id), btn("全部入れ替え", "babel.job.wreroll", "id", pt.id), btn("この地点を消す", "babel.job.wdel", "id", pt.id)));
        double[] rr = data().wild.rankRates(pt);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rr.length; i++) sb.append(WildSpawn.RANK_JA[i + 1]).append(' ').append(Math.round(rr[i] * 1000) / 10.0).append("%  ");
        bl.add(kv("いまのランク別の出現率", sb.toString().trim()));
        bl.add(dim("下の ± で、この地点だけの設定を変えます(「戻す」で全体の設定に戻ります)。変えたあと、馬を入れ替えるまでは、いまいる馬はそのままです。"));
        for (String[] sec : SECTIONS) {
            bl.add(gap());
            bl.add(h(sec[0]));
            for (int i = 1; i < sec.length; i++) {
                String key = sec[i];
                TradeSettings.Def d = TradeSettings.def(key);
                if (d == null || !WildSpawn.overridable(key)) continue;
                double v = data().wild.val(pt, key);
                boolean ov = pt.ov.containsKey(key);
                double st = stepOf(key, d);
                List<Map<String, Object>> row = new ArrayList<>();
                // -50 -10 -1 / +1 +10 +50 (年齢は小数なので 0.1・1・5)。範囲の外には出ません
                double u = (key.equals("wild.ageMin") || key.equals("wild.ageMax")) ? 0.1 : 1;
                double[] mul = {50, 10, 1};
                for (double m : mul) row.add(btn("-" + num(u * m), "babel.job.wov", "id", pt.id, "key", key, "delta", -u * m));
                for (int mi = mul.length - 1; mi >= 0; mi--) row.add(btn("+" + num(u * mul[mi]), "babel.job.wov", "id", pt.id, "key", key, "delta", u * mul[mi]));
                if (ov) row.add(btn("戻す", "babel.job.wovclr", "id", pt.id, "key", key));
                bl.add(kv(d.label + (ov ? "(この地点だけ)" : ""), num(v)));
                @SuppressWarnings("unchecked") Map<String, Object>[] arr = row.toArray(new Map[0]);
                bl.add(btns(arr));
            }
        }
        bl.add(gap());
        bl.add(btns(view("地点の一覧へ", "job:wildadm"), btn("閉じる", "babel.job.close")));
        return panel("野生馬の地点「" + pt.name + "」", bl);
    }

    /** 管理画面のボタン。 */
    public Map<String, Object> adminAction(ServerPlayer pl, String act, Map<String, Object> a) {
        if (!AdminService.isAdmin(pl)) return res("管理者だけが使えます", false, "job");
        long now = ks.now();
        String id = Json.str(a, "id", "");
        String back = id.isEmpty() ? "job:wildadm" : "job:wildadm:" + id;
        switch (act) {
            case "wfill": { int n = data().wild.fillNow(id, now); return res("馬を " + n + "頭、出しました", true, back); }
            case "wreroll": { int n = data().wild.rerollAll(id, now); for (Wild w : new ArrayList<>(data().wild.point(id) == null ? List.<Wild>of() : data().wild.point(id).wilds)) despawn(w.id); return res(n + "頭を入れ替えました", true, back); }
            case "wdel": { Point q = data().wild.point(id); if (q != null) for (Wild w : q.wilds) despawn(w.id); boolean ok = data().wild.removePoint(id); return res(ok ? "地点を消しました(ブロックは残ります。壊すか、置き直してください)" : "その地点はありません", ok, "job:wildadm"); }
            case "wadd": {
                ServerLevel lv = (ServerLevel) pl.level();
                BlockPos at = pl.blockPosition();
                Point q = data().wild.addPoint("", dimOf(lv), at.getX(), at.getY(), at.getZ(), now);
                data().wild.fillNow(q.id, now);
                lv.setBlock(at, com.keiba.mc.block.ModBlocks.WILD_SPAWN.get().defaultBlockState(), 3);
                return res("足もとに地点「" + q.name + "」を作りました", true, "job:wildadm:" + q.id);
            }
            case "wov": {
                Point q = data().wild.point(id);
                if (q == null) return res("その地点はありません", false, "job:wildadm");
                String key = Json.str(a, "key", "");
                double nv = data().wild.val(q, key) + Json.d(a, "delta", 0);
                nv = Math.round(nv * 100) / 100.0;
                Jobs.Res r = data().wild.setOverride(id, key, nv);
                return res(r.ok ? "" : r.msg, r.ok, back);
            }
            case "wovclr": { Jobs.Res r = data().wild.setOverride(id, Json.str(a, "key", ""), null); return res(r.ok ? "" : r.msg, r.ok, back); }
            default: return res("そのボタンは使えません", false, "job");
        }
    }
}
