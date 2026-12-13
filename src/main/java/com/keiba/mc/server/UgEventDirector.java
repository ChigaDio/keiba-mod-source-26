package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.entity.KeibaNpcEntity.Role;
import com.keiba.mc.entity.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;

import java.util.*;

/**
 * 地下競馬のイベントのゲーム内の演出。コア側({@link UgEvents})でイベントが起きると、
 * ・地下競馬を見られる人に、タイトル・音・チャットの知らせ
 * ・地下競馬場の中に、イベントの人々(警官・査察官・ギャング・情報屋・大富豪・闇商人)が現れ、サイレンや火花の演出
 * ・手入れのときは、会場にいた人が捕まる(罰金。ランクが高い人・手を回した人は見逃される)
 * ・NPCを右クリックすると、手を回す・情報を買う・割引の闇市を開く
 * 終わると人々は去る(撤収のセリフ)。UNVERIFIED: 実機未確認(構文のみ検査)。
 */
public final class UgEventDirector {
    private final KeibaServer ks;
    private long lastSeq = -1;
    private final List<UUID> npcs = new ArrayList<>();
    private String levelKey = "";
    private boolean swept;
    private int fxTick;
    private long lastKind;

    public UgEventDirector(KeibaServer ks) { this.ks = ks; }

    private UgEvents ev() { return ks.data().ugEvents; }

    private Venue venue() { return ks.data().venues.get(Underground.VENUE_ID); }

    private static BlockPos base(Venue v) {
        for (String k : new String[] { "terminal", "paddock", "npc_reception1" }) {
            int[] s = v.spots.get(k);
            if (s != null && s.length >= 3) return new BlockPos(s[0], s[1], s[2]);
        }
        return v.origin != null && v.origin.length >= 3 ? new BlockPos(v.origin[0], v.origin[1], v.origin[2]) : null;
    }

    private static double standY(ServerLevel lv, BlockPos p) {
        int y = p.getY();
        for (int i = 0; i < 2; i++) {
            BlockPos q = new BlockPos(p.getX(), y, p.getZ());
            net.minecraft.world.phys.shapes.VoxelShape sh = lv.getBlockState(q).getCollisionShape(lv, q);
            if (sh.isEmpty() || sh.max(net.minecraft.core.Direction.Axis.Y) <= 0.5) break;
            y++;
        }
        return y;
    }

    private void cmd(String c) {
        try {
            ks.server().getCommands().performPrefixedCommand(ks.server().createCommandSourceStack(), c);
        } catch (RuntimeException e) { /* 音が出ないだけ */ }
    }

    private void sound(ServerPlayer p, String id, float vol, float pitch) {
        String n = p.getGameProfile().name();
        if (n.matches("[A-Za-z0-9_]{1,16}")) cmd("playsound " + id + " master " + n + " ~ ~ ~ " + vol + " " + pitch);
    }

    // ------------------------------------------------------------------ 毎秒

    /** KeibaServer から1秒ごとに呼ぶ。 */
    public void tick(long now) {
        UgEvents ue = ev();
        Venue v = venue();
        long seq = ue.currentSeq();
        Map<String, Object> cur = ue.currentRaw(now);
        if (!swept && v != null) { swept = true; sweep(v, null); }
        if (cur == null) {
            if (!npcs.isEmpty()) farewell(v);
            lastSeq = -1;
            return;
        }
        if (seq != lastSeq) {
            lastSeq = seq;
            UgEvents.Kind k = Json.en(cur, "kind", UgEvents.Kind.class, UgEvents.Kind.RAID);
            start(k, cur, v, now);
        }
        fxTick++;
        if (v != null && !npcs.isEmpty()) ambient(Json.en(cur, "kind", UgEvents.Kind.class, UgEvents.Kind.RAID), v);
    }

    /** 新しく起きた。見られる人全員に演出し、人々を置く。 */
    private void start(UgEvents.Kind k, Map<String, Object> cur, Venue v, long now) {
        String race = Json.str(cur, "race", "");
        for (ServerPlayer p : ks.server().getPlayerList().getPlayers()) {
            if (!Underground.canSee(ks.data().store, p.getStringUUID())) continue;
            String col = switch (k) { case RAID -> "§c"; case SEIZE -> "§e"; case GANG -> "§4"; case INFORMANT -> "§7"; case TYCOON -> "§6"; case BROKER -> "§d"; case ORGANIZER -> "§c"; };
            p.connection.send(new ClientboundSetTitlesAnimationPacket(8, 70, 20));
            p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(col + "§l" + k.icon + " " + k.label)));
            p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal("§f" + (race.isEmpty() ? "" : "「" + race + "」") + k.headline)));
            p.sendSystemMessage(Component.literal(col + "§l[地下] §r" + k.headline));
            switch (k) {
                case RAID -> { sound(p, "minecraft:event.raid.horn", 1.0f, 1.0f); sound(p, "minecraft:block.bell.use", 1.0f, 0.6f); }
                case SEIZE -> sound(p, "minecraft:entity.villager.no", 1.0f, 0.7f);
                case GANG -> sound(p, "minecraft:entity.generic.explode", 0.6f, 1.2f);
                case INFORMANT -> sound(p, "minecraft:entity.enderman.teleport", 0.8f, 1.3f);
                case TYCOON -> sound(p, "minecraft:entity.player.levelup", 1.0f, 0.8f);
                case BROKER -> sound(p, "minecraft:entity.wandering_trader.reappeared", 1.0f, 1.0f);
                case ORGANIZER -> { sound(p, "minecraft:block.bell.use", 1.0f, 0.5f); sound(p, "minecraft:entity.evoker.prepare_summon", 0.8f, 0.8f); }
            }
            if (k == UgEvents.Kind.ORGANIZER)
                p.sendSystemMessage(KeibaServer.line("§7お金を払って、地下の悪魔を地上に放つなら→", KeibaServer.runBtn("侵略を開催する(" + Money.fmt(WorldEvents.hostFee(p.getStringUUID())) + ")", "/keiba ugev host", "いますぐ「地下の悪魔の侵略」を開く(開催中は不可・1日1回)")));
            if (k == UgEvents.Kind.RAID || k == UgEvents.Kind.SEIZE || k == UgEvents.Kind.GANG)
                p.sendSystemMessage(KeibaServer.line("§7手を回すなら、イベントの人に話しかけるか→", KeibaServer.runBtn("手を回す(" + Money.fmt(ev().bribeCost(p.getStringUUID())) + ")", "/keiba ugev bribe", "賄賂・袖の下・筋を通す(会場のNPCのそばで)")));
        }
        if (v != null) {
            spawnFor(k, v);
            if (k == UgEvents.Kind.RAID) raid(v, now);
        }
    }

    /** 手入れ: 会場にいた人(ゲーム内)を捕まえる。 */
    private void raid(Venue v, long now) {
        ServerLevel lv = ks.levelOf(v);
        BlockPos b = base(v);
        if (b == null) return;
        for (ServerPlayer p : lv.players()) {
            if (p.distanceToSqr(b.getX() + 0.5, b.getY(), b.getZ() + 0.5) > 160 * 160) continue;
            String id = p.getStringUUID();
            if (!Underground.canSee(ks.data().store, id)) continue;
            long fine = ev().catchPresent(ks.economy(), id, now);
            if (fine > 0) {
                p.sendSystemMessage(Component.literal("§c§l[手入れ] §r§c警官に取り押さえられ、罰金 " + Money.fmt(fine) + " を取られた!"));
                sound(p, "minecraft:entity.iron_golem.hurt", 1.0f, 0.8f);
            } else if (Underground.rank(ks.data().store, id) >= TradeSettings.i("ug.raidSafeRank")) {
                p.sendSystemMessage(Component.literal("§7[手入れ] 警官は、あなたに敬礼をして道をあけた……"));
            } else {
                p.sendSystemMessage(Component.literal("§a[手入れ] 手を回してあったので、見逃された。"));
            }
        }
    }

    // ------------------------------------------------------------------ NPC

    private static final class Spec {
        final Role role; final String name; final int dx, dz; final String say;
        Spec(Role r, String n, int dx, int dz, String s) { role = r; name = n; this.dx = dx; this.dz = dz; say = s; }
    }

    private static List<Spec> crew(UgEvents.Kind k) {
        return switch (k) {
            case RAID -> List.of(new Spec(Role.POLICE, "警察官", 4, 0, "全員、動くな!"), new Spec(Role.POLICE, "警察官", -4, 1, "手入れだ!"),
                    new Spec(Role.POLICE, "警察官", 0, 5, "裏口をふさげ!"), new Spec(Role.POLICE, "警察署長", 0, -4, "賭博の現行犯だ。"));
            case SEIZE -> List.of(new Spec(Role.INSPECTOR, "特捜の捜査官", 4, 1, "帳簿を押さえます。"), new Spec(Role.INSPECTOR, "特捜の捜査員", -3, 2, "証拠、確保。"));
            case GANG -> List.of(new Spec(Role.GANGSTER, "ギャングの親分", 0, 4, "ここは俺らの縄張りだ。"), new Spec(Role.GANGSTER, "ギャング", 4, 2, "…………"),
                    new Spec(Role.GANGSTER, "ギャング", -4, 2, "…………"), new Spec(Role.GANGSTER, "ギャング", 0, -4, "…………"));
            case INFORMANT -> List.of(new Spec(Role.INFORMANT, "情報屋", 5, 3, "耳寄りな話があるぜ……"));
            case TYCOON -> List.of(new Spec(Role.TYCOON, "謎の大富豪", 0, 5, "勝った馬主に祝儀を出そう。"), new Spec(Role.GANGSTER, "大富豪の護衛", 2, 5, "…………"),
                    new Spec(Role.GANGSTER, "大富豪の護衛", -2, 5, "…………"));
            case BROKER -> List.of(new Spec(Role.BROKER, "闇商人", 5, 0, "いまだけ特別価格だ!"));
            case ORGANIZER -> List.of(new Spec(Role.ORGANIZER, "闇開催人", 5, 0, "地上に悪魔を放ってみないか?"), new Spec(Role.GANGSTER, "開催人の護衛", 3, 3, "…………"),
                    new Spec(Role.GANGSTER, "開催人の護衛", 7, 3, "…………"));
        };
    }

    private void spawnFor(UgEvents.Kind k, Venue v) {
        despawn();
        BlockPos b = base(v);
        if (b == null) return;
        ServerLevel lv = ks.levelOf(v);
        levelKey = v.dimension;
        for (Spec s : crew(k)) {
            try {
                BlockPos p = new BlockPos(b.getX() + s.dx, b.getY(), b.getZ() + s.dz);
                KeibaNpcEntity n = ModEntities.NPC.get().create(lv, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                if (n == null) continue;
                n.setPos(p.getX() + 0.5, standY(lv, p), p.getZ() + 0.5);
                n.setYRot((float) (Math.atan2(-s.dx, s.dz) * 180 / Math.PI + 180));
                n.setRole(s.role);
                n.setDisplayName(s.name);
                n.setStaffKey("ugev:" + k.name() + ":" + ev().currentSeq());
                lv.addFreshEntity(n);
                n.say(s.say, 100);
                npcs.add(n.getUUID());
                lv.sendParticles(ParticleTypes.POOF, p.getX() + 0.5, standY(lv, p) + 1.0, p.getZ() + 0.5, 12, 0.3, 0.6, 0.3, 0.02);
            } catch (RuntimeException e) {
                /* 置けなかったら、その人は出ない */
            }
        }
    }

    private List<KeibaNpcEntity> alive() {
        List<KeibaNpcEntity> l = new ArrayList<>();
        Venue v = venue();
        if (v == null) return l;
        ServerLevel lv = ks.levelOf(v);
        for (UUID id : npcs) {
            net.minecraft.world.entity.Entity e = lv.getEntity(id);
            if (e instanceof KeibaNpcEntity n && n.isAlive()) l.add(n);
        }
        return l;
    }

    /** 毎秒の演出: 手入れはサイレンの光、ギャングは火花、大富豪は金のきらめき、査察官は紙吹雪、闇商人は紫の光、情報屋は影。 */
    private void ambient(UgEvents.Kind k, Venue v) {
        ServerLevel lv = ks.levelOf(v);
        for (KeibaNpcEntity n : alive()) {
            double x = n.getX(), y = n.getY() + 2.3, z = n.getZ();
            switch (k) {
                case RAID -> {
                    boolean red = (fxTick & 1) == 0;
                    lv.sendParticles(red ? ParticleTypes.FLAME : ParticleTypes.SOUL_FIRE_FLAME, x, y, z, 6, 0.25, 0.1, 0.25, 0.01);
                }
                case SEIZE -> lv.sendParticles(ParticleTypes.ENCHANT, x, y - 0.5, z, 5, 0.5, 0.4, 0.5, 0.2);
                case GANG -> { if ((fxTick % 3) == 0) lv.sendParticles(ParticleTypes.LAVA, x, y - 1.0, z, 2, 0.4, 0.2, 0.4, 0.0); lv.sendParticles(ParticleTypes.SMOKE, x, y - 0.3, z, 3, 0.2, 0.2, 0.2, 0.01); }
                case INFORMANT -> lv.sendParticles(ParticleTypes.LARGE_SMOKE, x, y - 1.2, z, 2, 0.3, 0.3, 0.3, 0.005);
                case TYCOON -> lv.sendParticles(ParticleTypes.END_ROD, x, y, z, 4, 0.5, 0.6, 0.5, 0.02);
                case BROKER -> lv.sendParticles(ParticleTypes.WITCH, x, y - 0.5, z, 5, 0.5, 0.5, 0.5, 0.0);
                case ORGANIZER -> lv.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, x, y - 0.8, z, 4, 0.4, 0.5, 0.4, 0.02);
            }
        }
        // 手入れ: ときどきサイレン
        if (k == UgEvents.Kind.RAID && (fxTick % 8) == 0) {
            for (ServerPlayer p : lv.players()) {
                BlockPos b = base(v);
                if (b != null && p.distanceToSqr(b.getX() + 0.5, b.getY(), b.getZ() + 0.5) < 120 * 120 && Underground.canSee(ks.data().store, p.getStringUUID()))
                    sound(p, "minecraft:block.note_block.bell", 0.7f, (fxTick & 8) == 0 ? 1.4f : 0.9f);
            }
        }
        // ときどき独り言
        if ((fxTick % 12) == 0) {
            List<KeibaNpcEntity> l = alive();
            if (!l.isEmpty()) {
                KeibaNpcEntity n = l.get(new Random(fxTick).nextInt(l.size()));
                String[] lines = switch (k) {
                    case RAID -> new String[] { "動くな!", "全員、壁を向け!", "証拠を押さえろ!" };
                    case SEIZE -> new String[] { "ふむ……", "令状だ。", "この数字は怪しい。" };
                    case GANG -> new String[] { "挨拶がねえな。", "筋を通せ。", "……ちっ。" };
                    case INFORMANT -> new String[] { "いい情報があるぜ。", "声は小さくな。", "金次第だ。" };
                    case TYCOON -> new String[] { "いい勝負を期待している。", "金は惜しまないよ。", "ほう……。" };
                    case BROKER -> new String[] { "さあ、見てってくれ!", "今日は大特価!", "掘り出し物だよ!" };
                    case ORGANIZER -> new String[] { "悪魔を放ってみないか。", "地上が荒れるぞ。", "金さえ払えば、いますぐだ。" };
                };
                n.say(lines[new Random(fxTick * 7L).nextInt(lines.length)], 60);
            }
        }
    }

    /** 終わった。人々は去る。 */
    private void farewell(Venue v) {
        if (v != null) {
            ServerLevel lv = ks.levelOf(v);
            for (KeibaNpcEntity n : alive()) {
                n.say("……引きあげるぞ。", 30);
                lv.sendParticles(ParticleTypes.POOF, n.getX(), n.getY() + 1.0, n.getZ(), 14, 0.3, 0.6, 0.3, 0.02);
            }
            for (ServerPlayer p : ks.server().getPlayerList().getPlayers())
                if (Underground.canSee(ks.data().store, p.getStringUUID()) && p.level() == lv)
                    p.sendSystemMessage(Component.literal("§7[地下] 騒ぎは収まった。"));
        }
        despawn();
    }

    private void despawn() {
        Venue v = venue();
        if (v != null) {
            ServerLevel lv = ks.levelOf(v);
            for (UUID id : npcs) {
                net.minecraft.world.entity.Entity e = lv.getEntity(id);
                if (e != null) e.discard();
            }
            sweep(v, null);
        }
        npcs.clear();
    }

    /** 保存されたまま残った(クラッシュ・再起動など)イベントの人々を消す。 */
    private void sweep(Venue v, String keep) {
        BlockPos b = base(v);
        if (b == null) return;
        ServerLevel lv = ks.levelOf(v);
        if (!lv.isLoaded(b)) return;
        for (KeibaNpcEntity n : lv.getEntitiesOfClass(KeibaNpcEntity.class, new AABB(b).inflate(120), n -> n.getStaffKey().startsWith("ugev:")))
            if (keep == null || !n.getStaffKey().equals(keep) || !npcs.contains(n.getUUID())) n.discard();
    }

    // ------------------------------------------------------------------ 話しかける・コマンド

    /** イベントの人を右クリックした。 */
    public void interact(ServerPlayer p, KeibaNpcEntity npc) {
        long now = ks.now();
        String id = p.getStringUUID();
        if (!Underground.canSee(ks.data().store, id)) { p.sendSystemMessage(Component.literal("§7……")); return; }
        UgEvents.Kind k = ev().activeKind(now);
        String[] parts = npc.getStaffKey().split(":");
        if (k == null || parts.length < 2 || !parts[1].equals(k.name())) { npc.say("……", 30); return; }
        Map<String, Object> view = ev().view(ks.scheduler(), id, now);
        Map<String, Object> a = view == null ? null : Json.obj(view, "active");
        switch (k) {
            case RAID, SEIZE, GANG -> {
                String t = k == UgEvents.Kind.RAID ? "§9[警察] §f" : k == UgEvents.Kind.SEIZE ? "§e[特捜] §f" : "§4[ギャング] §f";
                if (a != null && Json.b(a, "bribed", false)) {
                    p.sendSystemMessage(Component.literal(t + "……話は通っている。今回は見逃してやる。"));
                } else {
                    p.sendSystemMessage(Component.literal(t + (k == UgEvents.Kind.RAID ? "地下の賭博は違法だ。……だが、融通は利かせてやってもいい。" : k == UgEvents.Kind.SEIZE ? "払戻金の一部は、押収させてもらう。……例外は、あるにはある。" : "このレースの賞金の一部は、うちが貰う。……筋を通すなら話は別だ。")));
                    p.sendSystemMessage(KeibaServer.line("", KeibaServer.runBtn("手を回す(" + Money.fmt(ev().bribeCost(id)) + ")", "/keiba ugev bribe", "賄賂・袖の下・筋を通す")));
                }
                npc.say(k == UgEvents.Kind.RAID ? "ほう……?" : "ふん……", 40);
            }
            case INFORMANT -> {
                if (a != null && Json.b(a, "tipBought", false)) {
                    String tip = Json.str(a, "tip", "");
                    p.sendSystemMessage(Component.literal("§7[情報屋] §f" + (tip.isEmpty() ? "出走表が決まるまで待ちな。決まったら、また来い。" : tip)));
                } else {
                    p.sendSystemMessage(Component.literal("§7[情報屋] §f「" + Json.str(a == null ? Json.map() : a, "race", "このレース") + "」の有力馬を教えてやる。金は先払いだ。"));
                    p.sendSystemMessage(KeibaServer.line("", KeibaServer.runBtn("情報を買う(" + Money.fmt(ev().tipCost(id)) + ")", "/keiba ugev tip", "対象のレースの有力馬を耳打ちしてもらう")));
                }
                npc.say("しっ……", 40);
            }
            case TYCOON -> {
                p.sendSystemMessage(Component.literal("§6[大富豪] §f私は、「" + Json.str(a == null ? Json.map() : a, "race", "このレース") + "」の優勝馬の馬主に、祝儀 " + Json.str(a == null ? Json.map() : a, "bonusText", "") + " を出すつもりだ。"));
                npc.say("期待しているよ。", 50);
            }
            case ORGANIZER -> {
                Map<String, Object> hs = ks.data().world.hostState(id, now);
                p.sendSystemMessage(Component.literal("§c[闇開催人] §f金を払えば、地下の悪魔たちを地上のレースに放ってやる。賞金は跳ね上がるが、馬券は買えんぞ。"));
                if (Json.b(hs, "can", false))
                    p.sendSystemMessage(KeibaServer.line("", KeibaServer.runBtn("侵略を開催する(" + Json.str(hs, "feeText", "") + ")", "/keiba ugev host", "いますぐ「地下の悪魔の侵略」を開く")));
                else
                    p.sendSystemMessage(Component.literal("§7[闇開催人] " + Json.str(hs, "why", "")));
                npc.say("悪魔を放つか?", 40);
            }
            case BROKER -> {
                p.sendSystemMessage(Component.literal("§d[闇商人] §fいまだけ闇市の品が " + Math.round(TradeSettings.get("ug.brokerPct")) + "% 引きだ。見ていきな。"));
                npc.say("さあ、どうぞ!", 40);
                ks.ui().open(p, "black", "");
            }
        }
    }

    /** /keiba ugev bribe|tip。イベントの人のそばでしか効かない。 */
    public String act(ServerPlayer p, String what) {
        long now = ks.now();
        boolean near = false;
        for (KeibaNpcEntity n : alive()) if (n.level() == p.level() && n.distanceToSqr(p) < 16 * 16) { near = true; break; }
        if (!near) return "§7……話は、あの人たちのそばでしろ。";
        if (what.equals("host")) {
            WorldEvents.Res wr = ks.data().world.host(ks.economy(), p.getStringUUID(), p.getGameProfile().name(), now);
            if (wr.ok) sound(p, "minecraft:entity.wither.spawn", 0.8f, 1.2f);
            return (wr.ok ? "§a" : "§c") + wr.message;
        }
        UgEvents.Res r = what.equals("bribe") ? ev().bribe(ks.economy(), p.getStringUUID(), now) : what.equals("tip") ? ev().buyTip(ks.economy(), p.getStringUUID(), now) : null;
        if (r == null) return "§7……";
        if (r.ok) sound(p, "minecraft:entity.experience_orb.pickup", 1.0f, 0.8f);
        return (r.ok ? "§a" : "§c") + r.message;
    }
}
