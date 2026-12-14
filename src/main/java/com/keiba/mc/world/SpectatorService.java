package com.keiba.mc.world;

import com.keiba.core.Money;
import com.keiba.core.Newspaper;
import com.keiba.core.RaceFactory;
import com.keiba.core.RaceInstance;
import com.keiba.core.RaceInstance.State;
import com.keiba.core.Scheduler;
import com.keiba.core.TradeSettings;
import com.keiba.core.Venue;
import com.keiba.mc.KeibaConfig;
import com.keiba.mc.block.ModBlocks;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.entity.ModEntities;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * 観客NPC。馬券が発売されているレースがあると、券売所に現れて馬券を買い(頭上にセリフ)、ゴール前の柵ぎわで観戦し、
 * レースが終わると当たり外れで一喜一憂して帰っていく。レースごとに1グループ。プレイヤーが近くにいるときだけ出す。
 * 観客は見た目の演出で、馬券そのものは COM客の売上(Scheduler.publicMoneyPerType)が担当する。
 * 観客は保存されない・無敵・近くのプレイヤーがいなければ出ない。残骸(保存されてしまった観客)は定期的に片付ける。
 * UNVERIFIED: コンパイル・実機確認はこの環境では未実施。
 */
public final class SpectatorService {
    private enum Phase {
        WALK_TO_TICKET, BUYING, WAIT, TO_PADDOCK, AT_PADDOCK, TO_VIEW, WATCH, LEAVE
    }

    private static final class Spec {
        KeibaNpcEntity npc;
        Phase phase = Phase.WALK_TO_TICKET;
        long spawnAt, phaseAt, nextCheer;
        int pick;
        String pickName = "";
        long bet;
        com.keiba.core.Gang.Watch gang; // ギャングの手下(見た目はスーツ姿で、組織の名前を出す)
        Vec3 target;
        boolean reacted;
        Vec3 seat; // スタンドの席(一度決めたら動かさない)
        Vec3 padSpot; // パドックの周りの立ち位置(一度決めたら動かさない)
        boolean errLogged;
        long trackCheckAt;
        double lastD = -1; long progAt; Phase wp; // 歩いているのに近づけない(木・階段・柵)のを見張る
    }

    private static final class Crowd {
        final List<Spec> specs = new ArrayList<>();
        final long createdAt;
        boolean fastForwarded;
        final Set<Long> usedSeats = new HashSet<>(); // 座席の重複防止
        final Set<Long> usedPad = new HashSet<>(); // パドックの立ち位置の重複防止

        Crowd(long t) {
            createdAt = t;
        }
    }

    private static final String[] CHEERS = { "いけー!", "差せー!", "そのまま!", "頑張れー!", "来た来た!", "粘れー!", "お願い!", "まくれー!",
            "ワァァァ!", "逃げ切れー!", "外から来てる!", "内を突けー!", "耐えろー!", "行ったー!" };
    /** 発走を待つ間のおしゃべり({n}=自分の買った馬番、{h}=その馬の名前) */
    private static final String[] TALKS = { "{n}番が本命だな", "{h}、調子よさそうだった", "パドック見た?{h}、落ち着いてたよ", "今日は荒れそうだね",
            "オッズ見た?{n}番、人気だなあ", "いい天気で良かった!", "そろそろ発走かな", "ここ、見やすいね", "予想新聞どおりにいくかな?",
            "{h}に全部のせた!", "ドキドキしてきた…" };
    private static final long[] BETS = { 100, 100, 200, 300, 500, 500, 1000, 2000 };

    private final KeibaServer ks;
    private final Map<String, Crowd> crowds = new HashMap<>();
    private final Random rnd = new Random();
    private long lastSweep = 0;

    public SpectatorService(KeibaServer ks) {
        this.ks = ks;
    }

    // ------------------------------------------------------------------ 観客席のヘルプ(画面の右上)

    /** 観客席とみなす範囲: スタンド基準点から水平にこの距離(ブロック)以内で、高さは基準点の -10〜+4。 */
    private static final double HELP_RANGE = 26;
    private final Set<UUID> helpShown = new HashSet<>();
    private long lastHelp = 0;

    /**
     * 観客席にいて、まだ観戦していないプレイヤーに、観戦のやり方をヘルプとして送る(クライアントが右上に出す)。
     * 観戦中は出さない。出ている間は1秒おきに送り続け(クライアントは数秒で自動的に消す)、離れたら即座に消す。
     * キー名は {camera} {hud} {terminal} と書いて送り、クライアントが実際の割り当てに置き換える。
     */
    private void tickHelp(long now) {
        if (now - lastHelp < 1000)
            return;
        lastHelp = now;
        Set<UUID> inZone = new HashSet<>();
        for (Venue v : ks.data().venues.values()) {
            Vec3 st = VenueGeometry.spot(v, "stand");
            ServerLevel lv = ks.levelOf(v);
            if (st == null || lv == null)
                continue;
            List<String> lines = null;
            int[] dim = v.spots.get("stand_dim"); // 新しい大型スタンドは広いので、範囲もそれに合わせる
            double range = dim != null && dim.length >= 3 ? Math.max(HELP_RANGE, dim[0] / 2.0 + 14) : HELP_RANGE;
            double dyMin = dim != null && dim.length >= 3 ? -(dim[2] + 8) : -10;
            for (ServerPlayer p : lv.players()) {
                if (ks.director().isWatching(p.getUUID()))
                    continue;
                double dx = p.getX() - st.x, dz = p.getZ() - st.z, dy = p.getY() - st.y;
                if (dx * dx + dz * dz > range * range || dy < dyMin || dy > 4)
                    continue;
                if (lines == null)
                    lines = helpLines(v, now);
                inZone.add(p.getUUID());
                com.keiba.mc.net.Net.sendHud(p, com.keiba.core.Json.write(Map.of("help", lines)));
            }
        }
        for (UUID u : helpShown)
            if (!inZone.contains(u)) {
                ServerPlayer p = ks.server().getPlayerList().getPlayer(u);
                if (p != null)
                    com.keiba.mc.net.Net.sendHud(p, "{\"help\":[]}");
            }
        helpShown.clear();
        helpShown.addAll(inZone);
    }

    private List<String> helpLines(Venue v, long now) {
        boolean live = false;
        for (RaceInstance i : ks.scheduler().activeOf(v.id))
            if (i.state == State.PADDOCK || i.state == State.GATE || i.state == State.RACING)
                live = true;
        List<String> l = new ArrayList<>();
        l.add("§6観戦のしかた");
        l.add(live ? "§aいま観戦できます: §f/keiba watch" : "§7レースが始まると /keiba watch で観戦できます");
        l.add("§f{camera}§7: カメラ切替(先頭・推し馬・俯瞰・ゴール前・騎手)");
        l.add("§fスニーク§7: 観戦をやめる");
        l.add("§f{hud}§7: 順位表の表示/非表示");
        l.add("§f{terminal}§7: 馬券の端末(券売所の券売機でも買えます)");
        return l;
    }

    /** 0.5秒おき。 */
    public void tick(long now) {
        tickHelp(now);
        int count = KeibaConfig.SPECTATORS.get();
        if (count <= 0) {
            shutdown();
            return;
        }
        Set<String> live = new HashSet<>();
        for (RaceInstance inst : ks.scheduler().all()) {
            State s = inst.state;
            boolean open = Scheduler.bettingOpen(s),
                    show = open || s == State.GATE || s == State.RACING || s == State.RESULT;
            if (!show)
                continue;
            RaceFactory.Prepared pr = ks.scheduler().prepared(inst.id);
            if (pr == null || pr.venue == null || VenueGeometry.spot(pr.venue, "ticket") == null
                    || VenueGeometry.spot(pr.venue, "goal") == null)
                continue;
            live.add(inst.id);
            Crowd c = crowds.get(inst.id);
            if (c == null) {
                if (!playerNear(pr.venue))
                    continue;
                if (open) {
                    c = spawnCrowd(pr, inst.id, count, now);
                } else {
                    // 発売が終わってから近づいた場合は、ふつうの観客は出さないが、賭けた手下だけは観客席に出す
                    c = gangOnlyCrowd(pr, inst.id, now);
                }
                if (c == null)
                    continue;
                crowds.put(inst.id, c);
            }
            addLateGang(c, inst, pr, now);
            step(c, inst, pr, now);
        }
        for (Iterator<Map.Entry<String, Crowd>> it = crowds.entrySet().iterator(); it.hasNext();) {
            Map.Entry<String, Crowd> e = it.next();
            if (!live.contains(e.getKey()) || now - e.getValue().createdAt > 40 * 60_000L) {
                discardAll(e.getValue());
                it.remove();
            }
        }
        if (now - lastSweep > 60_000L) {
            lastSweep = now;
            sweepOrphans();
        }
    }

    public void shutdown() {
        for (Crowd c : crowds.values())
            discardAll(c);
        crowds.clear();
    }

    // ------------------------------------------------------------------ 出現

    private boolean playerNear(Venue v) {
        ServerLevel lv = ks.levelOf(v);
        Vec3 g = VenueGeometry.spot(v, "goal");
        double r = KeibaConfig.SPECTATOR_RANGE.get();
        for (ServerPlayer p : lv.players())
            if (Math.abs(p.getY() - g.y) < 60 && p.position().distanceToSqr(g) < r * r)
                return true; // 高さも見る(地下競馬場の真上の地上では観客を出さない)
        return false;
    }

    private Crowd spawnCrowd(RaceFactory.Prepared pr, String instId, int count, long now) {
        ServerLevel lv = ks.levelOf(pr.venue);
        Vec3 t = VenueGeometry.spot(pr.venue, "ticket");
        if (!lv.isLoaded(BlockPos.containing(t)))
            return null;
        Crowd c = new Crowd(now);
        int n = Math.min(count, 12 + pr.field.size() * 3); // 小さなレースは少なめ(でも賑やかに)
        for (int i = 0; i < n; i++) {
            Spec s = new Spec();
            s.spawnAt = now + i * 450L; // 少しずつ入ってくる(人数が多いので間隔は短め)
            s.pick = pickNumber(pr);
            s.pickName = nameOf(pr, s.pick);
            s.bet = BETS[rnd.nextInt(BETS.length)];
            c.specs.add(s);
        }
        // ギャングの手下(このレースに賭けた者)も観客に混ざる(本物の賭けと同じ馬・額を応援する)
        try {
            for (com.keiba.core.Gang.Watch w : ks.data().gang.watchers(instId, now))
                c.specs.add(gangSpec(pr, w, now + c.specs.size() * 450L));
        } catch (RuntimeException e) { /* 手下の観戦は演出なので、失敗してもレースの観客は出す */ }
        return c;
    }

    private Crowd gangOnlyCrowd(RaceFactory.Prepared pr, String instId, long now) {
        List<com.keiba.core.Gang.Watch> ws;
        try { ws = ks.data().gang.watchers(instId, now); } catch (RuntimeException e) { return null; }
        if (ws.isEmpty() || !ks.levelOf(pr.venue).isLoaded(BlockPos.containing(VenueGeometry.spot(pr.venue, "ticket"))))
            return null;
        Crowd c = new Crowd(now);
        for (com.keiba.core.Gang.Watch w : ws)
            c.specs.add(gangSpec(pr, w, now + c.specs.size() * 450L));
        return c;
    }

    /** 立てる場所か: 足元が固くて、体の分が空気で、木(葉・丸太)の上やコース面ではない。 */
    private static boolean standable(ServerLevel lv, BlockPos feet) {
        BlockState below = lv.getBlockState(feet.below());
        return lv.getBlockState(feet).isAir() && lv.getBlockState(feet.above()).isAir() && !below.isAir()
                && !isTrackBlock(below)
                && !below.is(net.minecraft.tags.BlockTags.LEAVES) && !below.is(net.minecraft.tags.BlockTags.LOGS);
    }

    private boolean stalled(Spec s, KeibaNpcEntity n, long now) {
        if (s.target == null)
            return false;
        if (s.wp != s.phase) { s.wp = s.phase; s.lastD = -1; }
        double d = n.distanceToSqr(s.target);
        if (s.lastD < 0 || d < s.lastD - 0.8) { s.lastD = d; s.progAt = now; return false; }
        return now - s.progAt > 3500L;
    }

    private Spec gangSpec(RaceFactory.Prepared pr, com.keiba.core.Gang.Watch w, long spawnAt) {
        Spec s = new Spec();
        s.spawnAt = spawnAt;
        s.pick = w.pick;
        s.pickName = nameOf(pr, w.pick);
        s.bet = w.stake;
        s.gang = w;
        return s;
    }

    /** あとから競馬場に着いた手下(移動に時間がかかる)も、観客に混ざる。 */
    private void addLateGang(Crowd c, RaceInstance inst, RaceFactory.Prepared pr, long now) {
        try {
            for (com.keiba.core.Gang.Watch w : ks.data().gang.watchers(inst.id, now)) {
                boolean have = false;
                for (Spec s : c.specs)
                    if (s.gang != null && s.gang.npcId.equals(w.npcId))
                        have = true;
                if (!have)
                    c.specs.add(gangSpec(pr, w, now));
            }
        } catch (RuntimeException e) { /* 演出なので、失敗してもレースの観客は出す */ }
    }

    /** 予想の勝率で重みをつけて、買う馬番を選ぶ。 */
    private int pickNumber(RaceFactory.Prepared pr) {
        List<Newspaper.Entry> es = pr.paper.entries;
        double sum = 0;
        for (Newspaper.Entry e : es)
            sum += Math.max(0.01, e.winProb) + 0.02;
        double x = rnd.nextDouble() * sum;
        for (Newspaper.Entry e : es) {
            x -= Math.max(0.01, e.winProb) + 0.02;
            if (x <= 0)
                return e.number;
        }
        return es.isEmpty() ? 1 : es.get(0).number;
    }

    private static String nameOf(RaceFactory.Prepared pr, int number) {
        for (Newspaper.Entry e : pr.paper.entries)
            if (e.number == number)
                return e.name;
        return "";
    }

    private KeibaNpcEntity spawnNpc(ServerLevel lv, Vec3 at, com.keiba.core.Gang.Watch gw) {
        KeibaNpcEntity n = ModEntities.NPC.get().create(lv, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (n == null)
            return null;
        n.setSpectator(true);
        n.setPos(at.x, at.y, at.z);
        n.setYRot(rnd.nextFloat() * 360f);
        n.setXRot(0f);
        if (gw != null) {
            n.setRole(KeibaNpcEntity.Role.GANG_MEMBER);
            n.setSilks(gw.rgb);
            n.setSilkCode("g" + gw.look);
            n.setDisplayName("§7[" + gw.orgName + "] §f" + gw.npcName + " §8(" + gw.label + ")");
        } else {
            n.setRole(KeibaNpcEntity.Role.SPECTATOR);
            n.setSilks(randomColor());
        }
        n.setIdleWander(false);
        lv.addFreshEntity(n);
        return n;
    }

    private int randomColor() {
        int[] palette = { 0xC0392B, 0x2E86C1, 0x27AE60, 0xF1C40F, 0x8E44AD, 0xE67E22, 0x16A085, 0xEC7063, 0x34495E,
                0xBDC3C7 };
        return palette[rnd.nextInt(palette.length)];
    }

    // ------------------------------------------------------------------ 進行

    private void step(Crowd c, RaceInstance inst, RaceFactory.Prepared pr, long now) {
        Venue v = pr.venue;
        ServerLevel lv = ks.levelOf(v);
        Vec3 ticket = VenueGeometry.spot(v, "ticket");
        boolean racing = inst.state == State.GATE || inst.state == State.RACING;
        boolean done = inst.state == State.RESULT;
        for (Spec s : c.specs) {
            try {
                if (s.npc == null) {
                    if (now < s.spawnAt || done)
                        continue;
                    s.npc = spawnNpc(lv, ticket.add(rnd.nextDouble() * 2 - 1, 0, rnd.nextDouble() * 2 - 1), s.gang);
                    if (s.npc == null) {
                        s.phase = Phase.LEAVE;
                        org.slf4j.LoggerFactory.getLogger("keiba").warn("[keiba] 観客NPCを出せませんでした(手下={})", s.gang == null ? "-" : s.gang.npcName);
                        continue;
                    }
                    if (s.gang != null)
                        org.slf4j.LoggerFactory.getLogger("keiba").info("[keiba] 手下が観戦に現れました: {} / {} ({})", s.gang.orgName, s.gang.npcName, s.gang.label);
                    s.phaseAt = now;
                    s.target = ticket.add(rnd.nextDouble() * 4 - 2, 0, rnd.nextDouble() * 4 - 2);
                    continue;
                }
                KeibaNpcEntity n = s.npc;
                if (n.isRemoved()) {
                    s.npc = null;
                    s.phase = Phase.LEAVE;
                    s.spawnAt = Long.MAX_VALUE;
                    continue;
                }
                // パドックが始まったら、買い物がまだでも全員がパドックの周りへ集まる
                if (inst.state == State.PADDOCK
                        && (s.phase == Phase.WALK_TO_TICKET || s.phase == Phase.BUYING || s.phase == Phase.WAIT)) {
                    s.phase = Phase.TO_PADDOCK;
                    s.phaseAt = now;
                    s.target = padSpotFor(c, s, v, lv);
                }
                // ゲート入りになったら、どこにいても全員が観覧席へ移る(歩けないときは TO_VIEW のタイムアウトで席へつく)
                if (inst.state == State.GATE && (s.phase == Phase.WALK_TO_TICKET || s.phase == Phase.BUYING
                        || s.phase == Phase.WAIT || s.phase == Phase.TO_PADDOCK || s.phase == Phase.AT_PADDOCK)) {
                    s.phase = Phase.TO_VIEW;
                    s.phaseAt = now;
                    s.target = seatFor(c, s, v, lv);
                }
                // 発走(レース中・結果)になっても着いていない観客は、席へ直接つく(スタンドを埋める)
                if ((inst.state == State.RACING || done) && (s.phase == Phase.WALK_TO_TICKET || s.phase == Phase.BUYING
                        || s.phase == Phase.WAIT || s.phase == Phase.TO_PADDOCK || s.phase == Phase.AT_PADDOCK
                        || s.phase == Phase.TO_VIEW)) {
                    s.target = seatFor(c, s, v, lv);
                    n.getNavigation().stop();
                    n.teleportTo(s.target.x, s.target.y, s.target.z);
                    s.phase = Phase.WATCH;
                    s.phaseAt = now;
                    s.nextCheer = now + 2000 + rnd.nextInt(6000);
                }
                // コースの上に立っている観客は、席(なければチケット売り場)へ戻す。1秒に1回だけ調べる
                if (now - s.trackCheckAt > 1000L) {
                    s.trackCheckAt = now;
                    if (onTrack(lv, n)) {
                        Vec3 back = s.seat != null && !isTrackBlock(lv.getBlockState(BlockPos.containing(s.seat).below())) ? s.seat : ticket;
                        n.getNavigation().stop();
                        n.teleportTo(back.x, back.y, back.z);
                    }
                }
                switch (s.phase) {
                    case WALK_TO_TICKET:
                        n.walkTo(s.target, 0.6);
                        if (n.distanceToSqr(s.target) < 6.0 || now - s.phaseAt > 25_000L) {
                            s.phase = Phase.BUYING;
                            s.phaseAt = now;
                            String t = s.pickName.isEmpty() ? "馬券を買おう"
                                    : s.pick + "番 " + s.pickName + " に" + Money.fmt(s.bet) + "!";
                            n.say(t, 80);
                        }
                        break;
                    case BUYING:
                        if (now - s.phaseAt > 3500L) { // 買ったら、パドックが始まるまで券売所の近くで待つ
                            s.phase = Phase.WAIT;
                            s.phaseAt = now;
                            s.nextCheer = now + 2000 + rnd.nextInt(6000);
                        }
                        break;
                    case WAIT:
                        lookAtTrack(n, v);
                        if (now >= s.nextCheer) {
                            String h = s.pickName.isEmpty() ? "本命" : s.pickName;
                            n.say(TALKS[rnd.nextInt(TALKS.length)].replace("{n}", String.valueOf(s.pick))
                                    .replace("{h}", h), 60);
                            s.nextCheer = now + 6000 + rnd.nextInt(9000);
                        }
                        break;
                    case TO_PADDOCK:
                        n.walkTo(s.target, 0.6);
                        if (n.distanceToSqr(s.target) >= 4.0 && stalled(s, n, now)) {
                            n.getNavigation().stop();
                            n.teleportTo(s.target.x, s.target.y, s.target.z);
                        }
                        if (n.distanceToSqr(s.target) < 4.0) {
                            s.phase = Phase.AT_PADDOCK;
                            s.phaseAt = now;
                            s.nextCheer = now + 1500 + rnd.nextInt(4000);
                        } else if (now - s.phaseAt > TradeSettings.l("crowd.toPaddockTpSec") * 1000L) {
                            n.getNavigation().stop();
                            n.teleportTo(s.target.x, s.target.y, s.target.z);
                            s.phase = Phase.AT_PADDOCK;
                            s.phaseAt = now;
                            s.nextCheer = now + 1500 + rnd.nextInt(4000);
                        }
                        break;
                    case AT_PADDOCK:
                        // パドックの柵のそとで、馬を見ている(ふらふら歩いたら立ち位置へ戻す)
                        if (s.target != null && n.distanceToSqr(s.target) > 6.25) {
                            n.getNavigation().stop();
                            n.teleportTo(s.target.x, s.target.y, s.target.z);
                        }
                        lookAtPaddock(n, v);
                        if (now >= s.nextCheer) {
                            String h = s.pickName.isEmpty() ? "本命" : s.pickName;
                            String[] talk = { "{h}、いい感じだね", "{n}番、落ち着いてる", "気合い入ってるなあ", "毛づやがいい!", "{h}で決まりかな" };
                            n.say(talk[rnd.nextInt(talk.length)].replace("{n}", String.valueOf(s.pick)).replace("{h}", h), 60);
                            s.nextCheer = now + 6000 + rnd.nextInt(9000);
                        }
                        break;
                    case TO_VIEW:
                        n.walkTo(s.target, 0.6);
                        if (n.distanceToSqr(s.target) >= 2.5 && stalled(s, n, now)) {
                            // 木の上・階段・柵で道が通らない: すぐ席へ移す(席までの道を探し続けて止まらない)
                            n.getNavigation().stop();
                            n.teleportTo(s.target.x, s.target.y, s.target.z);
                            s.phase = Phase.WATCH;
                            s.phaseAt = now;
                            s.nextCheer = now + 2000 + rnd.nextInt(6000);
                            break;
                        }
                        if (n.distanceToSqr(s.target) < 2.5) {
                            s.phase = Phase.WATCH;
                            s.phaseAt = now;
                            s.nextCheer = now + 2000 + rnd.nextInt(6000);
                        } else if (now - s.phaseAt > TradeSettings.l("crowd.toSeatTpSec") * 1000L) {
                            // 席まで歩けなかった(階段・柵で道が通らない等)ときは席へ直接つく
                            n.getNavigation().stop();
                            n.teleportTo(s.target.x, s.target.y, s.target.z);
                            s.phase = Phase.WATCH;
                            s.phaseAt = now;
                            s.nextCheer = now + 2000 + rnd.nextInt(6000);
                        }
                        break;
                    case WATCH:
                        // 席から動かない(押し出されたり、ふらふら歩いたら席へ戻す)
                        if (s.target != null && n.distanceToSqr(s.target) > 6.25) {
                            n.getNavigation().stop();
                            n.teleportTo(s.target.x, s.target.y, s.target.z);
                        }
                        lookAtTrack(n, v);
                        if (!racing && !done && now >= s.nextCheer) {
                            // 発走を待つ間のおしゃべり
                            String h = s.pickName.isEmpty() ? "本命" : s.pickName;
                            n.say(TALKS[rnd.nextInt(TALKS.length)].replace("{n}", String.valueOf(s.pick))
                                    .replace("{h}", h), 60);
                            s.nextCheer = now + 5000 + rnd.nextInt(9000);
                        }
                        if (inst.state == State.RACING && now >= s.nextCheer) {
                            // レース中の歓声: 頻繁に叫び、腕を振り、ときどき跳ねる。自分の馬の名前もよく叫ぶ
                            n.say(rnd.nextInt(3) == 0 && !s.pickName.isEmpty() ? s.pickName + "!"
                                    : CHEERS[rnd.nextInt(CHEERS.length)], 40);
                            if (rnd.nextInt(3) == 0 && n.onGround())
                                n.getJumpControl().jump();
                            s.nextCheer = now + 1200 + rnd.nextInt(3500);
                        }
                        if (done && !s.reacted) {
                            s.reacted = true;
                            react(s, pr);
                            s.phase = Phase.LEAVE;
                            s.phaseAt = now + 6000L;
                        }
                        break;
                    case LEAVE:
                        if (now < s.phaseAt)
                            break;
                        n.walkTo(ticket, 0.6);
                        if (n.distanceToSqr(ticket) < 9.0 || now - s.phaseAt > 20_000L) {
                            n.discard();
                            s.npc = null;
                            s.spawnAt = Long.MAX_VALUE;
                        }
                        break;
                }
            } catch (RuntimeException ex) {
                // 1人の失敗で観客全員が止まる(=その場でうろうろする)のを防ぐ
                if (!s.errLogged) {
                    s.errLogged = true;
                    org.slf4j.LoggerFactory.getLogger("keiba").warn("[keiba] spectator step: {}", ex.toString());
                }
            }
        }
    }

    private void react(Spec s, RaceFactory.Prepared pr) {
        int winner = pr.field.get(pr.result.horseAtRank(1)).number;
        int rank = 99;
        for (int r = 1; r <= pr.result.n; r++)
            if (pr.field.get(pr.result.horseAtRank(r)).number == s.pick) {
                rank = r;
                break;
            }
        KeibaNpcEntity n = s.npc;
        if (s.pick == winner) {
            n.say(rnd.nextBoolean() ? "やった!当たり!" : "よっしゃー!!", 100);
            n.getJumpControl().jump();
        } else if (rank <= 3)
            n.say("惜しい!3着以内…", 80);
        else {
            String[] sad = { "あー…外れた", "次は当てる!", "くそー!", "来週こそ…", "いいレースだった!" };
            n.say(sad[rnd.nextInt(sad.length)], 80);
        }
    }

    /** パドックの周り(柵のすぐそと)の立ち位置を1つ選ぶ。 */
    private Vec3 padSpotFor(Crowd c, Spec s, Venue v, ServerLevel lv) {
        if (s.padSpot != null)
            return s.padSpot;
        Vec3 pad = VenueGeometry.spot(v, "paddock");
        if (pad == null) {
            s.padSpot = VenueGeometry.spot(v, "ticket");
            return s.padSpot;
        }
        double ring = TradeSettings.get("crowd.paddockRing");
        for (int attempt = 0; attempt < 24; attempt++) {
            double ang = rnd.nextDouble() * Math.PI * 2, r = ring + (rnd.nextDouble() * 2 - 1) * (1 + attempt / 8.0);
            int bx = (int) Math.floor(pad.x + Math.cos(ang) * r), bz = (int) Math.floor(pad.z + Math.sin(ang) * r);
            long key = BlockPos.asLong(bx, 0, bz);
            if (c.usedPad.contains(key))
                continue;
            for (int y = (int) Math.floor(pad.y) + 2; y >= (int) Math.floor(pad.y) - 3; y--) {
                BlockPos feet = new BlockPos(bx, y, bz);
                if (standable(lv, feet)) {
                    c.usedPad.add(key);
                    s.padSpot = new Vec3(bx + 0.5, y, bz + 0.5);
                    return s.padSpot;
                }
            }
        }
        s.padSpot = VenueGeometry.spot(v, "ticket");
        return s.padSpot;
    }

    private void lookAtPaddock(KeibaNpcEntity n, Venue v) {
        Vec3 pad = VenueGeometry.spot(v, "paddock");
        if (pad != null)
            n.getLookControl().setLookAt(pad.x, n.getEyeY(), pad.z);
    }

    /** 観客席(スタンド)の席を1つ選ぶ(同じ席には2人座らせない)。見つからなければゴール前の柵ぎわ。 */
    private Vec3 seatFor(Crowd c, Spec s, Venue v, ServerLevel lv) {
        if (s.seat != null)
            return s.seat;
        Vec3 stand = VenueGeometry.spot(v, "stand"), goal = VenueGeometry.spot(v, "goal");
        if (stand != null && goal != null) {
            // スタンドは最上段の「stand」から、コース側(ゴール方向)へ段が下がる。段は軸に平行(競馬場の向きは90度単位)。
            double dx = goal.x - stand.x, dz = goal.z - stand.z;
            boolean alongX = Math.abs(dx) >= Math.abs(dz);
            int tx = alongX ? (dx >= 0 ? 1 : -1) : 0, tz = alongX ? 0 : (dz >= 0 ? 1 : -1); // コース側
            int lx = alongX ? 0 : 1, lz = alongX ? 1 : 0; // 横(スタンドの幅方向)
            VenueTemplatesScale ts = new VenueTemplatesScale(v);
            int rows = 5 + ts.scale, half = (30 + 20 * ts.scale) / 2 - 2;
            int[] dim = v.spots.get("stand_dim"); // 新しい大型スタンド: {横幅, 席の奥行き, 段数}
            int tall = rows;
            if (dim != null && dim.length >= 3) {
                half = dim[0] / 2 - 2;
                rows = dim[1] - 1;
                tall = dim[2] + 2;
            }
            for (int attempt = 0; attempt < 90; attempt++) {
                int back = 1 + rnd.nextInt(Math.max(1, rows - 1)); // 最上段からコース側へ何段下りるか
                int side = rnd.nextInt(half * 2 + 1) - half;
                int bx = (int) Math.floor(stand.x) + tx * back + lx * side,
                        bz = (int) Math.floor(stand.z) + tz * back + lz * side;
                long key = BlockPos.asLong(bx, 0, bz);
                if (c.usedSeats.contains(key))
                    continue;
                // 段の高さは場所ごとに違うので、上から探して「足元が固体・体の分が空気」の位置に立たせる
                int top = (int) Math.floor(stand.y) + 3;
                for (int y = top; y >= top - tall - 6; y--) {
                    BlockPos feet = new BlockPos(bx, y, bz);
                    if (standable(lv, feet)) {
                        c.usedSeats.add(key);
                        s.seat = new Vec3(bx + 0.5, y, bz + 0.5);
                        return s.seat;
                    }
                }
            }
        }
        s.seat = viewPoint(v, lv);
        return s.seat;
    }

    private static final class VenueTemplatesScale {
        final int scale;

        VenueTemplatesScale(Venue v) {
            com.keiba.core.VenueTemplates.Template t = com.keiba.core.VenueTemplates.get(v.templateId);
            scale = t == null ? 2 : t.scale;
        }
    }

    /** ゴール前の柵ぎわで、コース面ではない場所を選ぶ。見つからなければスタンドの最上段(コースの上には絶対に置かない)。 */
    private Vec3 viewPoint(Venue v, ServerLevel lv) {
        Vec3 g = VenueGeometry.spot(v, "goal"), st = VenueGeometry.spot(v, "stand");
        for (int i = 0; i < 40; i++) {
            double rad = 4 + (i / 8) * 4, ang = rnd.nextDouble() * Math.PI * 2;
            double dx = Math.cos(ang) * rad, dz = Math.sin(ang) * rad;
            for (int dy = 2; dy >= -3; dy--) {
                BlockPos p = BlockPos.containing(g.x + dx, g.y + dy, g.z + dz);
                BlockState below = lv.getBlockState(p.below());
                if (lv.getBlockState(p).isAir() && lv.getBlockState(p.above()).isAir() && !below.isAir() && !below.is(net.minecraft.world.level.block.Blocks.LAVA)
                        && !below.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK) && !isTrackBlock(below) && below.isSolid()
                        && !below.is(net.minecraft.tags.BlockTags.LEAVES) && !below.is(net.minecraft.tags.BlockTags.LOGS))
                    return new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            }
        }
        return st != null ? st : VenueGeometry.spot(v, "ticket");
    }

    /** いまの足元がコース面(や溶岩)か。 */
    private boolean onTrack(ServerLevel lv, Entity e) {
        BlockState below = lv.getBlockState(e.blockPosition().below());
        return isTrackBlock(below) || lv.getBlockState(e.blockPosition()).is(net.minecraft.world.level.block.Blocks.LAVA);
    }

    /** コース面のブロックか(地下競馬場のコースは、黒曜石と滑らかな玄武岩)。観客はここには立たせない。 */
    private static boolean isTrackBlock(BlockState b) {
        return b.is(ModBlocks.TRACK_TURF.get()) || b.is(ModBlocks.TRACK_DIRT.get())
                || b.is(net.minecraft.world.level.block.Blocks.OBSIDIAN)
                || b.is(net.minecraft.world.level.block.Blocks.SMOOTH_BASALT)
                || b.is(net.minecraft.world.level.block.Blocks.LAVA);
    }

    private void lookAtTrack(KeibaNpcEntity n, Venue v) {
        Vec3 cam = VenueGeometry.spot(v, "camera");
        if (cam != null)
            n.getLookControl().setLookAt(cam.x, n.getEyeY(), cam.z);
    }

    // ------------------------------------------------------------------ 片付け

    private void discardAll(Crowd c) {
        for (Spec s : c.specs)
            if (s.npc != null && !s.npc.isRemoved())
                s.npc.discard();
    }

    /** 管理外の観客(保存されてしまった残骸)を消す。 */
    private void sweepOrphans() {
        Set<UUID> mine = new HashSet<>();
        for (Crowd c : crowds.values())
            for (Spec s : c.specs)
                if (s.npc != null)
                    mine.add(s.npc.getUUID());
        try {
            for (ServerLevel lv : ks.server().getAllLevels())
                for (Entity e : lv.getAllEntities())
                    if (e instanceof KeibaNpcEntity n && n.getRole() == KeibaNpcEntity.Role.SPECTATOR
                            && !mine.contains(n.getUUID()))
                        n.discard();
        } catch (RuntimeException ignored) {
        }
    }
}
