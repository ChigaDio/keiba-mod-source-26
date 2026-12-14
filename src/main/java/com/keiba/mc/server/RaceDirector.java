package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.core.RaceInstance.State;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.entity.ModEntities;
import com.keiba.mc.entity.RaceHorseEntity;
import com.keiba.mc.net.Net;
import com.keiba.mc.world.VenueGeometry;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * レースの「演出」担当。Scheduler の状態遷移(Hooks)を受けて、エンティティ(馬・NPC)を動かす。
 * 結果はすでに Prepared.result に確定しているので、ここは再生するだけ(同じ seed なら必ず同じ見た目)。
 * 確実に次の段階へ進めるため、歩かせる演出には必ずテレポートの保険がある。
 */
public final class RaceDirector implements Scheduler.Hooks {
    private static final Logger LOG = LoggerFactory.getLogger("keiba");
    public static final String RIG_TAG = "keiba_rig";
    private static final int[] CAM_ORDER = { 8, 7, 1, 2, 3, 4, 5, -1 };

    private final KeibaServer ks;
    private final Map<String, Stage> stages = new HashMap<>();
    private final Map<UUID, Watch> watchers = new HashMap<>();
    private int tickCount;

    public RaceDirector(KeibaServer ks) {
        this.ks = ks;
    }

    // ------------------------------------------------------------------ 内部状態

    private static final class Stage {
        RaceInstance inst;
        RaceFactory.Prepared prep;
        Venue venue;
        ServerLevel lv;
        final Map<Integer, RaceHorseEntity> horses = new HashMap<>(); // 馬番 → 馬
        final Map<Integer, KeibaNpcEntity> grooms = new HashMap<>();
        final Map<Integer, KeibaNpcEntity> jockeys = new HashMap<>();
        final Set<Integer> comNumbers = new HashSet<>();
        int cmIdx;
        long lastHud;
        boolean placedStable, placedGate, finished, returnedHome, returnStarted;
        long returnAt;
        com.keiba.mc.world.StartGateBuilder.Gate gate; // このレース用の発馬機
        com.keiba.mc.world.StartGateBuilder.Gate goal; // このレース用のゴールの目印
        State shown;
        /** コース面の実際の高さと設計上の高さ(origin+1)の差。発馬機の位置で実測して、馬・騎手の高さに足す(地中に埋まらないように) */
        double yOff;
        boolean yOffSet;
        /** 発馬機を建てたか / 馬の配置を試した回数(失敗した馬がいれば、あとで何度かやり直す) */
        boolean gateBuilt;
        int gateTries;
        /** 競馬場が未建設・建築中でレースが進む(馬を出さず、連れて行く途中で消し、戻るときだけ牧場へ出す) */
        boolean noVenue, venueChecked, vanishDone;
        long vanishAt;
    }

    private static final class Watch {
        Stage stage;
        int mode;
        int number;
        ArmorStand rig;
        Vec3 origin;
        ServerLevel originLevel;
        boolean wasInvulnerable;
        net.minecraft.world.level.GameType prevMode; // 観戦前のゲームモード(観戦中はスペクテイター)
        // カメラのなめらか化: 追う馬(先頭の交代は少し様子を見てから)と、前のtickのカメラ位置・向き
        int focusIdx = -1, candIdx = -1;
        double candT;
        boolean camInit;
        double cx, cy, cz;
        float cyaw, cpitch;
        // 実況カメラ(mode 7): いまのカット・始まった時刻・先頭の向きの変化(コーナー検出)・ゴール通過の時刻
        int shot = -1;
        long shotAt;
        float prevLeadYaw;
        double turnRate;
        long finishAt;
        // ドラマカメラ(mode 8): いまのカット・始まった時刻・先頭の入れ替わり・追いつき具合(寄せ方)
        int dShot = -1, dPrevLead = -1;
        long dShotAt, dChangeAt, dPunchUntil;
        double dK = 0.2;
    }

    // ドラマカメラのカット
    private static final int D_GATE = 0, D_BREAK = 1, D_DOLLY = 2, D_LOWFRONT = 3, D_HELI = 4, D_CORNER = 5, D_PUSH = 6, D_PUNCH = 7,
            D_PHOTO = 8, D_GOAL = 9, D_WINNER = 10;

    // 実況カメラのカット
    private static final int S_GATE = 0, S_START = 1, S_PACK = 2, S_SIDE = 3, S_FRONT = 4, S_CORNER = 5, S_GOAL = 6,
            S_WINNER = 7;

    // ------------------------------------------------------------------
    // Hooks(Scheduler から呼ばれる)

    @Override
    public void stateChanged(RaceInstance inst, RaceFactory.Prepared prep, State from) {
        try {
            if (inst.state == State.DONE || inst.state == State.REGISTRATION || prep == null) {
                if (inst.state == State.DONE)
                    finishStage(inst.id);
                return;
            }
            Stage st = stages.computeIfAbsent(inst.id, k -> new Stage());
            st.inst = inst;
            st.prep = prep;
            st.venue = prep.venue;
            st.lv = ks.levelOf(prep.venue);
            enter(st, inst.state, from);
        } catch (Throwable t) {
            LOG.error("[keiba] director.stateChanged " + inst.state, t);
        }
    }

    @Override
    public void settled(RaceInstance inst, RaceFactory.Prepared prep, Settlement.Report rep) {
        try {
            RaceResult r = prep.result;
            StringBuilder sb = new StringBuilder("§6[結果] §f").append(prep.def.name).append("  ");
            for (int rk = 1; rk <= Math.min(3, r.n); rk++) {
                int h = r.horseAtRank(rk);
                Entrant e = prep.field.get(h);
                sb.append(rk).append("着 ").append(e.number).append(e.name).append("  ");
            }
            sb.append("§7タイム ").append(fmtTime(r.winnerTime() * RaceResult.timeScale()));
            String line = sb.toString();
            for (ServerPlayer p : audience(prep))
                p.sendSystemMessage(Component.literal(line));
            for (String m : rep.messages)
                for (ServerPlayer p : audience(prep))
                    p.sendSystemMessage(Component.literal("§e" + m));
        } catch (Throwable t) {
            LOG.error("[keiba] director.settled", t);
        }
    }

    @Override
    public void notifyPlayer(String playerId, String message) {
        try {
            ServerPlayer p = ks.server().getPlayerList().getPlayer(UUID.fromString(playerId));
            if (p != null)
                p.sendSystemMessage(Component.literal("§6[競馬] §f" + message));
        } catch (RuntimeException ignored) {
        }
    }

    private List<ServerPlayer> audience(RaceFactory.Prepared prep) {
        List<ServerPlayer> out = new ArrayList<>();
        Venue v = prep.venue;
        ServerLevel lv = ks.levelOf(v);
        Vec3 c = VenueGeometry.spot(v, "stand");
        Vec3 c2 = VenueGeometry.spot(v, "stand_dirt");
        for (ServerPlayer p : ks.server().getPlayerList().getPlayers()) {
            boolean owner = false;
            for (RaceInstance.Entry e : prep.inst.entries)
                if (p.getStringUUID().equals(e.ownerUuid))
                    owner = true;
            boolean near = p.level() == lv && ((c != null && p.position().distanceToSqr(c) < 200.0 * 200.0)
                    || (c2 != null && p.position().distanceToSqr(c2) < 200.0 * 200.0));
            if (owner || near || watchers.containsKey(p.getUUID()))
                out.add(p);
        }
        return out;
    }

    // ------------------------------------------------------------------ 起動・停止

    /** 起動時: 残っているカメラ台を掃除し、進行中のレースを今の状態から再構築する。 */
    public void resume() {
        releaseLeftoverChunks();
        try {
            for (ServerLevel lv : ks.server().getAllLevels())
                for (Entity e : lv.getAllEntities())
                    if (e instanceof ArmorStand a && a.getCustomName() != null
                            && RIG_TAG.equals(a.getCustomName().getString()))
                        a.discard();
        } catch (Throwable t) {
            LOG.warn("[keiba] rig sweep: {}", t.toString());
        }
        try {
            sweepStray(); // 前回の起動で残った COM馬・厩務員・騎手(進行の記録が無いので全て残骸)
        } catch (Throwable t) {
            LOG.warn("[keiba] sweepStray: {}", t.toString());
        }
        for (RaceInstance inst : ks.scheduler().all()) {
            if (inst.state == State.REGISTRATION || inst.state == State.DONE)
                continue;
            RaceFactory.Prepared prep = ks.scheduler().prepared(inst.id);
            if (prep == null)
                continue;
            stateChanged(inst, prep, inst.state);
        }
    }

    public void shutdown() {
        for (UUID u : new ArrayList<>(watchers.keySet()))
            stopWatch(u);
        for (String id : new ArrayList<>(stages.keySet()))
            cleanup(stages.get(id), false);
        stages.clear();
    }

    public void onLogout(ServerPlayer p) {
        stopWatch(p.getUUID());
    }

    // ------------------------------------------------------------------ 段階ごとの配置

    private void enter(Stage st, State s, State from) {
        boolean inRace = s.ordinal() >= State.TRANSFER.ordinal() && s.ordinal() <= State.RETURN.ordinal();
        if (inRace) {
            boolean ready = VenueGeometry.ready(st.venue);
            if (!st.venueChecked) {
                st.venueChecked = true;
                st.noVenue = !ready;
                if (st.noVenue)
                    LOG.info("[keiba] {} はまだ建ち終わっていないので、{} は馬を出さずに進めます", st.venue == null ? "?" : st.venue.name,
                            st.prep == null ? "" : st.prep.def.name);
            } else if (st.noVenue && ready && s.ordinal() <= State.GATE.ordinal()) {
                st.noVenue = false; // 進行の途中で競馬場が建ち終わった
                recoverVenue(st, s, true);
            }
        }
        try {
            if (inRace && !st.noVenue) {
                keepChunks(st, 1);
                for (Vec3 p : new Vec3[] { stableSpot(st, 0), paddockCenter(st) }) // 厩舎・パドックだけは、すぐ使うので今読み込む
                    for (int dx = -1; dx <= 1; dx++)
                        for (int dz = -1; dz <= 1; dz++)
                            st.lv.getChunk(((int) Math.floor(p.x) >> 4) + dx, ((int) Math.floor(p.z) >> 4) + dz);
            }
        } catch (RuntimeException e) {
            LOG.warn("[keiba] enter chunks: {}", e.toString());
        }
        LOG.info("[keiba] レース進行 {} {} → {} (馬 {} 頭)", st.venue == null ? "?" : st.venue.name, st.prep == null ? "" : st.prep.def.name, s, st.horses.size());
        if (st.noVenue && inRace) {
            if (s == State.TRANSFER)
                startTransferNoVenue(st);
            else if (s == State.RETURN)
                startReturn(st);
            else if (s != State.RESULT)
                vanishAll(st); // 連れて行く途中で消える(まだなら、いま消す)
            st.shown = s;
            return;
        }
        switch (s) {
            case PREP:
                ensurePlayerHorses(st);
                break;
            case TRANSFER:
                startTransfer(st);
                break;
            case STABLE:
                placeStable(st);
                break;
            case PADDOCK:
                ensureGoal(st);
                startPaddock(st);
                break;
            case GATE:
                ensureGoal(st);
                placeGate(st);
                break;
            case RACING:
                ensureGoal(st);
                placeGate(st);
                break;
            case RESULT:
                stopHorses(st);
                break;
            case RETURN:
                startReturn(st);
                break;
            default:
                break;
        }
        st.shown = s;
    }

    private Vec3 stableSpot(Stage st, int index) {
        Vec3 sp = VenueGeometry.spot(st.venue, "stable");
        if (sp == null)
            sp = VenueGeometry.spot(st.venue, "stand");
        if (sp == null) {
            int[] o = st.venue.origin == null ? new int[] { 0, 64, 0 } : st.venue.origin;
            sp = new Vec3(o[0] + 0.5, o[1] + 1, o[2] + 0.5);
        }
        // 横に並べる(2.5ブロック間隔、8頭で折り返し)
        return sp.add((index % 8) * 2.5, 0, (index / 8) * 3.0);
    }

    private Vec3 paddockCenter(Stage st) {
        Vec3 sp = VenueGeometry.spot(st.venue, "paddock");
        return sp != null ? sp : stableSpot(st, 0).add(0, 0, 12);
    }

    private static Vec3 farmPosOf(Horse h, ServerLevel fallbackLv) {
        // "dim,x,y,z"
        try {
            String[] a = h.farmPos.split(",");
            if (a.length >= 4)
                return new Vec3(Integer.parseInt(a[1].trim()) + 0.5, Integer.parseInt(a[2].trim()),
                        Integer.parseInt(a[3].trim()) + 0.5);
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    private RaceHorseEntity playerEntity(Stage st, RaceInstance.Entry en, Entrant e) {
        Horse h = ks.data().horse(en.horseId);
        if (h == null)
            return null;
        RaceHorseEntity ent = ks.ranch().entityOf(h.id);
        if (ent != null && ent.level() != st.lv) {
            ent.discard(); // 別の世界に残っていた前のレースの馬は、作り直す
            ent = null;
        }
        if (ent != null) {
            ent.setRaceScript(false); // 前のレースの台本モードが残っていたら戻す
            ent.setNoAi(false);
        }
        if (ent == null) {
            Vec3 fp = farmPosOf(h, st.lv);
            boolean noFarm = fp == null;
            if (fp == null && !VenueGeometry.ready(st.venue))
                return null; // 帰る牧場も建ち終えた競馬場も無い馬は、置き場所がない(原点付近の地下に出さない)
            if (fp == null)
                fp = stableSpot(st, e.number);
            ent = ks.ranch().spawnEntity(st.lv, h, fp);
            if (ent != null && noFarm)
                markSpawned(ent); // 帰る牧場が無い馬は、進行から外れたら掃除される
        }
        return ent;
    }

    private RaceHorseEntity comEntity(Stage st, Entrant e, Vec3 pos) {
        RaceHorseEntity ent = st.horses.get(e.number);
        if (ent != null && !ent.isRemoved())
            return ent;
        ent = ModEntities.RACE_HORSE.get().create(st.lv, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (ent == null)
            return null;
        Rng r = new Rng(e.id == null ? e.number : e.id.hashCode() * 31L + st.inst.seed);
        ent.setPos(pos.x, pos.y, pos.z);
        ent.applyCoat(Coat.random(r));
        ent.setLook(e.look);   // 地下のダミー馬: 見た目(馬の翼・角・色柄、またはマイクラの敵モデルの染め直し)
        ent.setBodyScale(com.keiba.core.VanillaLook.scale(e.look));
        ent.setAgeYears(4.0F);
        ent.setHorseName(e.name);
        st.lv.addFreshEntity(ent);
        markSpawned(ent);
        st.comNumbers.add(e.number);
        return ent;
    }

    /** PREP: プレイヤー馬のエンティティを確保(無ければ牧場位置にスポーン)。 */
    private void ensurePlayerHorses(Stage st) {
        for (Entrant e : st.prep.field) {
            RaceInstance.Entry en = entryOf(st, e.number);
            if (en == null || en.com)
                continue;
            RaceHorseEntity ent = playerEntity(st, en, e);
            if (ent != null) {
                st.horses.put(e.number, ent);
                decorate(ent, e);
            }
        }
    }

    private void decorate(RaceHorseEntity ent, Entrant e) {
        ent.setSilks(Livery.SaddleCloth.color(e.gate)); // 鞍の布の色は枠番で決まる(JRAと同じ配色)
        ent.setMenko(e.menkoCode());
        ent.setRaceNumber(e.number);
    }

    private RaceInstance.Entry entryOf(Stage st, int number) {
        for (RaceInstance.Entry en : st.inst.entries)
            if (en.number == number)
                return en;
        return null;
    }

    private KeibaNpcEntity spawnNpc(Stage st, KeibaNpcEntity.Role role, Vec3 pos, int silks, String name) {
        return spawnNpc(st, role, pos, silks, name, "");
    }

    private KeibaNpcEntity spawnNpc(Stage st, KeibaNpcEntity.Role role, Vec3 pos, int silks, String name,
            String silkCode) {
        KeibaNpcEntity n = ModEntities.NPC.get().create(st.lv, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (n == null)
            return null;
        n.setPos(pos.x, pos.y, pos.z);
        n.setRole(role);
        n.setSilks(silks);
        n.setSilkCode(silkCode);
        n.setIdleWander(false);
        if (name != null && !name.isEmpty())
            n.setDisplayName(name);
        st.lv.addFreshEntity(n);
        markSpawned(n);
        return n;
    }

    /** TRANSFER: 厩務員が牧場へ迎えに行き、馬を引いて競馬場の厩舎へ向かう。COM馬は競馬場側で直接用意する。 */
    private void startTransfer(Stage st) {
        ensurePlayerHorses(st);
        for (Entrant e : st.prep.field) {
            RaceInstance.Entry en = entryOf(st, e.number);
            boolean com = en == null || en.com;
            Vec3 target = stableSpot(st, e.number - 1);
            if (com) {
                RaceHorseEntity h = comEntity(st, e, target);
                if (h != null) {
                    st.horses.put(e.number, h);
                    decorate(h, e);
                    h.setNoAi(true); // 厩舎の出入口は開いているので、パドックに出るまで勝手に歩き回らせない
                }
                continue;
            }
            RaceHorseEntity h = st.horses.get(e.number);
            if (h == null)
                continue;
            h.setRaceScript(false);
            Vec3 start = h.position().add(2, 0, 2);
            KeibaNpcEntity g = spawnNpc(st, KeibaNpcEntity.Role.GROOM, start, 0, "厩務員");
            if (g == null)
                continue;
            st.grooms.put(e.number, g);
            g.leadHorse(h);
            g.walkTo(target, 1.0);
        }
    }

    /** STABLE: 厩舎に入れる(まだ着いていなければテレポートで補完)。 */
    private void placeStable(Stage st) {
        if (st.placedStable || st.noVenue)
            return;
        st.placedStable = true;
        for (Entrant e : st.prep.field) {
            RaceHorseEntity h = st.horses.get(e.number);
            if (h == null)
                continue;
            Vec3 p = stableSpot(st, e.number - 1);
            if (h.position().distanceToSqr(p) > 9.0)
                h.teleportTo(p.x, p.y, p.z);
            KeibaNpcEntity g = st.grooms.get(e.number);
            if (g != null) {
                g.leadHorse(null);
                g.teleportTo(p.x + 1.5, p.y, p.z);
                g.getNavigation().stop();
            }
            h.setNoAi(true);
        }
    }

    /** PADDOCK: 厩務員が馬を引いてパドックを周回。騎手も一緒に歩く。 */
    private void startPaddock(Stage st) {
        if (st.noVenue)
            return;
        placeStable(st);
        Vec3 c = paddockCenter(st);
        for (Entrant e : st.prep.field) {
            RaceHorseEntity h = st.horses.get(e.number);
            if (h == null)
                continue;
            h.setNoAi(false);
            Vec3 p = ringPoint(c, e.number, st.prep.field.size(), 0);
            if (h.position().distanceToSqr(p) > 400)
                h.teleportTo(p.x, p.y, p.z);
            KeibaNpcEntity g = st.grooms.get(e.number);
            if (g == null) {
                // COM馬・不在時の保険: 厩務員を競馬場側に用意
                g = spawnNpc(st, KeibaNpcEntity.Role.GROOM, p, 0, "厩務員");
                if (g != null)
                    st.grooms.put(e.number, g);
            }
            if (g != null)
                g.leadHorse(h);
            KeibaNpcEntity j = st.jockeys.get(e.number);
            if (j == null) {
                j = spawnNpc(st, KeibaNpcEntity.Role.JOCKEY, p.add(2, 0, 2), e.silks, e.jockeyName, e.silkCode());
                if (j != null)
                    st.jockeys.put(e.number, j);
            }
        }
    }

    private static Vec3 ringPoint(Vec3 c, int number, int n, double timeSec) {
        double r = 8.0 + 0.0 * n;
        double a = (number / (double) Math.max(1, n)) * Math.PI * 2 + timeSec * 0.12;
        return new Vec3(c.x + Math.cos(a) * r, c.y, c.z + Math.sin(a) * r);
    }

    /** GATE/RACING: 騎手が騎乗してゲートに入る。馬は台本モード(AI・重力・衝突なし)で、位置は再生側が与える。 */
    private void placeGate(Stage st) {
        if (st.noVenue)
            return;
        if (st.placedGate) {
            if (st.inst.state == State.RACING)
                for (RaceHorseEntity h : st.horses.values())
                    h.setRaceScript(true);
            return;
        }
        if (st.gateTries >= 20)
            return;
        st.gateTries++;
        RaceDef def = st.prep.def;
        int n = st.prep.field.size();
        if (!st.gateBuilt) {
            st.gateBuilt = true;
            try {
                // 発馬機: 距離・馬場でスタート位置が変わるので、レースごとにその場所へ建てる(発走で扉が開き、数秒後に消える)
                st.gate = com.keiba.mc.world.StartGateBuilder.build(st.lv, st.venue, def, st.prep.field);
            } catch (RuntimeException ex) {
                LOG.warn("[keiba] start gate: " + ex, ex);
            }
        }
        try {
            if (!st.yOffSet) {
                st.yOffSet = true;
                Vec3 g0 = VenueGeometry.gateStall(st.venue, def, Math.max(1, n / 2), n);
                // 発馬機そのもの(屋根や仕切り)の上を「地面」と誤って測らないよう、発馬機より少し先のコース面で測る
                com.keiba.core.CourseLayout cl = st.venue.course(def.surface);
                double len = cl.loopLength(), u1 = (((cl.startU(def.distance) + 60.0) % len) + len) % len;
                double[] ahead = VenueGeometry.trackPoint(st.venue, def.surface, u1, 3.0);
                double off = groundOffset(st, new Vec3(ahead[0], ahead[1], ahead[2]));
                if (Math.abs(off) > 2.5) {
                    LOG.warn("[keiba] gate {} {} 高さの補正 {} は大きすぎるので使いません(0にします)", st.venue.name, def.name, off);
                    off = 0.0;
                }
                st.yOff = off;
                LOG.info("[keiba] gate {} {} 発馬位置=({}, {}, {}) 実測の高さ補正={} 頭数={}", st.venue.name, def.name,
                        (int) g0.x, g0.y, (int) g0.z, st.yOff, n);
            }
        } catch (RuntimeException ex) {
            LOG.warn("[keiba] ground offset: " + ex, ex);
        }
        int failed = 0;
        for (Entrant e : st.prep.field) {
            try {
                if (!placeOneAtGate(st, def, n, e))
                    failed++;
            } catch (Throwable ex) {
                failed++;
                LOG.error("[keiba] gate 配置に失敗 {} 馬番{} (試行{}回目)", st.venue.name, e.number, st.gateTries, ex);
            }
        }
        if (failed == 0) {
            st.placedGate = true;
            try {
                RaceHorseEntity h1 = st.horses.get(st.prep.field.get(0).number);
                LOG.info("[keiba] gate 配置完了 {} {} 頭数={} 例: 馬{}=({}, {}, {}) 世界={} / 発馬位置({}, {}, {})", st.venue.name, def.name, n,
                        st.prep.field.get(0).number, h1 == null ? "-" : (int) h1.getX(), h1 == null ? "-" : (int) h1.getY(), h1 == null ? "-" : (int) h1.getZ(),
                        h1 == null ? "-" : h1.level().dimension().identifier(), (int) VenueGeometry.gateStall(st.venue, def, 1, n).x,
                        VenueGeometry.gateStall(st.venue, def, 1, n).y, (int) VenueGeometry.gateStall(st.venue, def, 1, n).z);
            } catch (RuntimeException ex) {
                LOG.warn("[keiba] gate 配置ログ: {}", ex.toString());
            }
        } else {
            LOG.warn("[keiba] gate {} {}: {}頭を配置できませんでした(試行{}回目。あとで自動でやり直します)", st.venue.name, def.name, failed,
                    st.gateTries);
        }
    }

    /** 1頭を発馬機の自分の枠へ入れ、騎手を乗せる。入れられたら true。 */
    private boolean placeOneAtGate(Stage st, RaceDef def, int n, Entrant e) {
        RaceHorseEntity h = st.horses.get(e.number);
        if (h == null || h.isRemoved()) {
            st.horses.remove(e.number);
            h = comEntity(st, e, stableSpot(st, e.number - 1));
            if (h != null) {
                st.horses.put(e.number, h);
                decorate(h, e);
            }
        }
        if (h == null)
            return false;
        KeibaNpcEntity g = st.grooms.remove(e.number);
        if (g != null) {
            g.leadHorse(null);
            g.discard();
        }
        h.setNoAi(true);
        Vec3 gs = VenueGeometry.gateStall(st.venue, def, e.number, n);
        gs = gs.add(0, st.yOff, 0);
        double[] tp = VenueGeometry.trackPoint(st.venue, def.surface, st.venue.course(def.surface).startU(def.distance),
                1.5);
        h.setRaceScript(true);
        h.setPos(gs.x, gs.y, gs.z);
        h.setYRot((float) tp[3]);
        h.yRotO = h.getYRot();
        h.setYHeadRot(h.getYRot());
        h.yBodyRot = h.getYRot();
        if (h.level() != st.lv)
            LOG.warn("[keiba] gate 馬{}は競馬場と別のディメンションにいます({} / {})", e.number, h.level().dimension(), st.lv.dimension());
        KeibaNpcEntity j = st.jockeys.get(e.number);
        if (j == null || j.isRemoved()) {
            j = spawnNpc(st, KeibaNpcEntity.Role.JOCKEY, gs, e.silks, e.jockeyName, e.silkCode());
            if (j != null)
                st.jockeys.put(e.number, j);
        }
        if (j != null)
            j.mountHorse(h);
        return true;
    }

    /**
     * 発馬機のあたりの、実際の足元の高さを調べる(設計上の高さとの差を返す)。
     * 地下競馬場など、設計上の高さ(origin+1)と実際のコース面がずれていると、馬や騎手が地中に埋まって見えるため。見つからなければ 0。
     */
    private double groundOffset(Stage st, Vec3 at) {
        net.minecraft.core.BlockPos.MutableBlockPos mp = new net.minecraft.core.BlockPos.MutableBlockPos();
        int x = (int) Math.floor(at.x), z = (int) Math.floor(at.z), y0 = (int) Math.floor(at.y);
        st.lv.getChunk(x >> 4, z >> 4);
        for (int d = 0; d <= 6; d++) {
            for (int sg = -1; sg <= 1; sg += 2) {
                if (d == 0 && sg > 0)
                    continue;
                int y = y0 + sg * d;
                mp.set(x, y - 1, z);
                net.minecraft.world.level.block.state.BlockState below = st.lv.getBlockState(mp);
                if (below.isAir() || !below.getFluidState().isEmpty() || below.canBeReplaced())
                    continue;
                mp.set(x, y, z);
                if (!st.lv.getBlockState(mp).getCollisionShape(st.lv, mp).isEmpty())
                    continue;
                mp.set(x, y + 1, z);
                if (!st.lv.getBlockState(mp).getCollisionShape(st.lv, mp).isEmpty())
                    continue;
                return y - at.y;
            }
        }
        return 0.0;
    }

    private void stopHorses(Stage st) {
        for (RaceHorseEntity h : st.horses.values())
            h.setRunSpeed(0F);
    }

    /** RETURN: 騎手が降り、厩務員が馬を引いて牧場へ戻す(最終的には DONE でテレポート補完)。 */
    private void startReturn(Stage st) {
        if (st.returnStarted)
            return;
        st.returnStarted = true;
        st.returnAt = ks.now();
        if (st.noVenue) {
            returnVanished(st); // 競馬場へ行かなかった馬を、牧場へちゃんと戻す
            return;
        }
        for (java.util.Iterator<Map.Entry<Integer, RaceHorseEntity>> it = st.horses.entrySet().iterator(); it
                .hasNext();) {
            Map.Entry<Integer, RaceHorseEntity> me = it.next();
            RaceHorseEntity h = me.getValue();
            KeibaNpcEntity j = st.jockeys.remove(me.getKey());
            if (j != null) {
                j.dismount();
                j.discard();
            }
            RaceInstance.Entry en = entryOf(st, me.getKey());
            if (en == null || en.com || st.comNumbers.contains(me.getKey())) {
                h.discard(); // COM馬は帰る牧場がないので、騎手を降ろしたらすぐ消す
                it.remove();
                continue;
            }
            h.setRaceScript(false);
            h.setNoAi(false);
            Horse hh = ks.data().horse(en.horseId);
            Vec3 home = hh == null ? null : farmPosOf(hh, st.lv);
            if (home == null) {
                // 帰る牧場がまだ無い馬(CPU馬主の馬など)は、競馬場に置き去りにせず、モデルを消す(馬のデータは残る)
                h.discard();
                it.remove();
                continue;
            }
            KeibaNpcEntity g = spawnNpc(st, KeibaNpcEntity.Role.GROOM, h.position().add(1.5, 0, 0), 0, "厩務員");
            if (g == null)
                continue;
            st.grooms.put(me.getKey(), g);
            g.leadHorse(h);
            g.walkTo(home, 1.0);
        }
    }


    // ------------------------------------------------------------------ 競馬場が未建設・建築中のとき

    /** 連れて行く馬を、厩務員が引いて出発させる。ダミー馬・COM馬は出さない。 */
    private void startTransferNoVenue(Stage st) {
        ensurePlayerHorses(st);
        st.vanishAt = ks.now() + TradeSettings.l("race.noVenueVanishSec") * 1000L;
        for (Entrant e : st.prep.field) {
            RaceInstance.Entry en = entryOf(st, e.number);
            if (en == null || en.com)
                continue;
            RaceHorseEntity h = st.horses.get(e.number);
            if (h == null)
                continue;
            h.setRaceScript(false);
            KeibaNpcEntity g = spawnNpc(st, KeibaNpcEntity.Role.GROOM, h.position().add(2, 0, 2), 0, "厩務員");
            if (g == null)
                continue;
            st.grooms.put(e.number, g);
            g.leadHorse(h);
            double ang = e.number * 0.9;
            g.walkTo(h.position().add(Math.cos(ang) * 40, 0, Math.sin(ang) * 40), 1.0);
        }
    }

    /** 連れて行く途中で、厩務員と馬のモデルを消す(馬のデータは残る)。 */
    private void vanishAll(Stage st) {
        if (st.vanishDone)
            return;
        st.vanishDone = true;
        for (KeibaNpcEntity g : st.grooms.values()) {
            g.leadHorse(null);
            g.discard();
        }
        st.grooms.clear();
        for (KeibaNpcEntity j : st.jockeys.values()) {
            j.dismount();
            j.discard();
        }
        st.jockeys.clear();
        for (java.util.Iterator<Map.Entry<Integer, RaceHorseEntity>> it = st.horses.entrySet().iterator(); it.hasNext();) {
            RaceHorseEntity h = it.next().getValue();
            h.discard();
            it.remove();
        }
    }

    /** 競馬場へ行かなかった馬は、牧場の近くに戻って、厩務員が引いて牧場へ帰る。 */
    private void returnVanished(Stage st) {
        vanishAll(st);
        for (Entrant e : st.prep.field) {
            RaceInstance.Entry en = entryOf(st, e.number);
            if (en == null || en.com)
                continue;
            Horse hh = ks.data().horse(en.horseId);
            Vec3 home = hh == null ? null : farmPosOf(hh, st.lv);
            if (home == null)
                continue; // 帰る牧場が無い馬はモデルを出さない(データは残る)
            RaceHorseEntity h = ks.ranch().entityOf(hh.id);
            if (h == null || h.isRemoved())
                h = ks.ranch().spawnEntity(st.lv, hh, home.add(10, 0, 0));
            if (h == null)
                continue;
            h.setRaceScript(false);
            h.setNoAi(false);
            st.horses.put(e.number, h);
            KeibaNpcEntity g = spawnNpc(st, KeibaNpcEntity.Role.GROOM, h.position().add(1.5, 0, 0), 0, "厩務員");
            if (g == null)
                continue;
            st.grooms.put(e.number, g);
            g.leadHorse(h);
            g.walkTo(home, 1.0);
        }
    }

    /** 進行の途中で競馬場が建ち終わった。いまの段階まで追いついて、馬・厩務員・ゲートを正しい場所へ置く。 */
    private void recoverVenue(Stage st, State s, boolean fromEnter) {
        LOG.info("[keiba] {} が建ち終わったので、{} を {} の段階から正しい場所へ置き直します", st.venue.name, st.prep.def.name, s);
        st.vanishDone = false;
        st.placedStable = false;
        keepChunks(st, 1);
        if (fromEnter) { // 段階が変わった直後: この段階の処理はこのあとの switch が行う。飛ばした「連れて行く」だけ補う
            if (s != State.TRANSFER)
                startTransfer(st);
            return;
        }
        startTransfer(st);
        if (s == State.STABLE) {
            placeStable(st);
        } else if (s == State.PADDOCK) {
            ensureGoal(st);
            startPaddock(st);
        } else if (s == State.GATE) {
            ensureGoal(st);
            placeGate(st);
        }
    }

    /** 毎秒: 未建設のあいだの消える時刻の確認と、途中で建ち終わったかの確認。 */
    private void tickNoVenue(Stage st) {
        State s = st.inst.state;
        if (s.ordinal() < State.TRANSFER.ordinal() || s.ordinal() > State.GATE.ordinal())
            return;
        if (VenueGeometry.ready(st.venue)) {
            st.noVenue = false;
            recoverVenue(st, s, false);
            return;
        }
        if (s != State.TRANSFER || ks.now() >= st.vanishAt)
            vanishAll(st);
    }

    // ------------------------------------------------------------------ 後片付け

    private void finishStage(String instId) {
        Stage st = stages.remove(instId);
        if (st != null)
            cleanup(st, true);
    }

    private void cleanup(Stage st, boolean sendHome) {
        if (st == null)
            return;
        if (st.inst != null) {
            try {
                releaseChunks(st.inst.id);
            } catch (RuntimeException e) {
                LOG.warn("[keiba] releaseChunks: {}", e.toString());
            }
        }
        for (Watch w : new ArrayList<>(watchers.values()))
            if (w.stage == st)
                stopWatchFor(w);
        if (st.gate != null) {
            com.keiba.mc.world.StartGateBuilder.removeAll(st.gate);
            st.gate = null;
        }
        if (st.goal != null) {
            com.keiba.mc.world.StartGateBuilder.removeAll(st.goal);
            st.goal = null;
        }
        for (KeibaNpcEntity g : st.grooms.values()) {
            g.leadHorse(null);
            g.discard();
        }
        for (KeibaNpcEntity j : st.jockeys.values()) {
            j.dismount();
            j.discard();
        }
        for (Map.Entry<Integer, RaceHorseEntity> me : st.horses.entrySet()) {
            RaceHorseEntity h = me.getValue();
            if (st.comNumbers.contains(me.getKey())) {
                h.discard();
                continue;
            }
            h.setRaceScript(false);
            h.setNoAi(false);
            h.setRunSpeed(0F);
            if (sendHome) {
                RaceInstance.Entry en = entryOf(st, me.getKey());
                Horse hh = en == null ? null : ks.data().horse(en.horseId);
                Vec3 home = hh == null ? null : farmPosOf(hh, st.lv);
                if (home == null)
                    h.discard(); // 帰る牧場が無い馬のモデルは残さない
                else if (h.position().distanceToSqr(home) > 9.0)
                    h.teleportTo(home.x, home.y, home.z);
            }
        }
        st.grooms.clear();
        st.jockeys.clear();
        st.horses.clear();
    }

    // ------------------------------------------------------------------ 毎tick

    public void tick() {
        tickCount++;
        for (Stage st : new ArrayList<>(stages.values())) {
            if (st.inst == null || st.prep == null)
                continue;
            if (st.noVenue && tickCount % 20 == 0) {
                try {
                    tickNoVenue(st);
                } catch (Throwable t) {
                    LOG.error("[keiba] director.tickNoVenue", t);
                }
            }
            try {
                switch (st.inst.state) {
                    case TRANSFER:
                        if (tickCount % 10 == 0)
                            tickTransfer(st);
                        break;
                    case PADDOCK:
                        if (tickCount % 10 == 0)
                            tickPaddock(st);
                        break;
                    case GATE:
                        if (!st.placedGate && st.gateTries < 20 && tickCount % 20 == 0)
                            placeGate(st); // 配置できなかった馬がいれば、やり直す
                        break;
                    case RACING:
                        if (!st.placedGate && st.gateTries < 20 && tickCount % 10 == 0)
                            placeGate(st);
                        tickRacing(st);
                        break;
                    case RESULT:
                        tickGate(st);
                        tickResult(st);
                        if (tickCount % 10 == 0)
                            tickReturn(st);
                        break;
                    case RETURN:
                        if (tickCount % 10 == 0) {
                            startReturn(st); // 結果発表のうちに始めていれば何もしない
                            tickReturn(st);
                        }
                        break;
                    default:
                        break;
                }
            } catch (Throwable t) {
                LOG.error("[keiba] director.tick " + st.inst.state, t);
            }
            try {
                int every = st.inst.state == State.RACING ? 5 : 20;
                if (tickCount % every == 0)
                    keepChunks(st, st.inst.state == State.RACING ? 2 : 1);
            } catch (Throwable t) {
                LOG.warn("[keiba] keepChunks: {}", t.toString());
            }
        }
        if (chunksDirty && tickCount % 100 == 0)
            saveForced();
        if (tickCount % 20 == 0) {
            for (Stage st : new ArrayList<>(stages.values())) {
                if (st.inst == null || st.prep == null)
                    continue;
                try {
                    purgeLeads(st);
                } catch (Throwable t) {
                    LOG.warn("[keiba] purgeLeads: {}", t.toString());
                }
            }
        }
        if (tickCount % 600 == 0) {
            try {
                sweepStray();
            } catch (Throwable t) {
                LOG.warn("[keiba] sweepStray: {}", t.toString());
            }
        }
        if (spawnedDirty && tickCount % 100 == 0)
            saveSpawned();
        for (Watch w : new ArrayList<>(watchers.values())) {
            try {
                tickWatch(w);
            } catch (Throwable t) {
                LOG.error("[keiba] watch", t);
            }
        }
    }

    /**
     * 厩務員が引く馬のリードは、距離が開くと切れて「リード」アイテムが落ちる。切れるたびに付け直すので、
     * パドックが長いと落ちたリードがどんどん増えていた。馬・厩務員のまわりに落ちたリードは消す。
     */
    private void purgeLeads(Stage st) {
        if (st.lv == null)
            return;
        State s = st.inst.state;
        if (s != State.TRANSFER && s != State.STABLE && s != State.PADDOCK && s != State.GATE && s != State.RETURN
                && s != State.RESULT)
            return;
        List<Entity> around = new ArrayList<>(st.horses.values());
        around.addAll(st.grooms.values());
        for (Entity e : around) {
            if (e == null || e.isRemoved() || e.level() != st.lv)
                continue;
            for (ItemEntity it : st.lv.getEntitiesOfClass(ItemEntity.class, e.getBoundingBox().inflate(12.0),
                    i -> i.getItem().is(Items.LEAD)))
                it.discard();
        }
    }

    // ---- 進行で出した馬・係員の記録(残骸の掃除用)。エンティティのタグAPIに頼らず、UUIDを保存しておく
    private static final String SPAWNED_KEY = "racespawned";
    private final Map<UUID, Long> spawned = new HashMap<>();
    private boolean spawnedLoaded, spawnedDirty;

    private void loadSpawned() {
        if (spawnedLoaded)
            return;
        spawnedLoaded = true;
        try {
            Map<String, Object> m = ks.store().getMap(Store.NS_META, SPAWNED_KEY);
            if (m == null)
                return;
            for (Object o : Json.list(m, "ids")) {
                String[] p = String.valueOf(o).split(":");
                if (p.length == 2)
                    spawned.put(UUID.fromString(p[0]), Long.parseLong(p[1]));
            }
        } catch (RuntimeException e) {
            LOG.warn("[keiba] racespawned load: {}", e.toString());
        }
    }

    private void markSpawned(Entity e) {
        loadSpawned();
        spawned.put(e.getUUID(), ks.now());
        spawnedDirty = true;
    }

    private void saveSpawned() {
        spawnedDirty = false;
        try {
            long cut = ks.now() - 2L * 86_400_000L;
            spawned.values().removeIf(ms -> ms < cut);
            List<Object> ids = new ArrayList<>();
            for (Map.Entry<UUID, Long> me : spawned.entrySet())
                ids.add(me.getKey() + ":" + me.getValue());
            ks.store().putMap(Store.NS_META, SPAWNED_KEY, Json.map("ids", ids));
        } catch (RuntimeException e) {
            LOG.warn("[keiba] racespawned save: {}", e.toString());
        }
    }

    // ------------------------------------------------------------------ チャンクの強制読み込み

    private static final String FORCED_KEY = "racechunks";
    /** 進行ごとに、強制読み込みにしているチャンク(cx<<32 | cz) */
    private final Map<String, Set<Long>> forced = new HashMap<>();
    /** 前回の起動で強制読み込みにしたまま残ったチャンク("ディメンション|cx|cz")。resume() で解除する */
    private boolean chunksDirty;

    private static long chunkKey(int cx, int cz) {
        return (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
    }

    /**
     * 馬・厩務員・騎手と、厩舎・パドックのまわりのチャンクを強制読み込みにする。
     * プレイヤーが遠くにいると、競馬場のチャンクは読み込まれず、馬が動かない(厩舎・パドックから出ない、走らない)ため。
     * 馬の動きに合わせて、離れたチャンクは解除する。
     */
    private void keepChunks(Stage st, int radius) {
        if (st.lv == null || st.noVenue)
            return;
        State s = st.inst.state;
        if (s.ordinal() < State.TRANSFER.ordinal() || s.ordinal() > State.RETURN.ordinal())
            return;
        List<Vec3> pts = new ArrayList<>();
        pts.add(stableSpot(st, 0));
        pts.add(paddockCenter(st));
        for (RaceHorseEntity h : st.horses.values())
            if (h != null && !h.isRemoved())
                pts.add(h.position());
        for (KeibaNpcEntity g : st.grooms.values())
            if (g != null && !g.isRemoved())
                pts.add(g.position());
        for (KeibaNpcEntity j : st.jockeys.values())
            if (j != null && !j.isRemoved())
                pts.add(j.position());
        Set<Long> need = new HashSet<>();
        for (Vec3 p : pts) {
            int cx = (int) Math.floor(p.x) >> 4, cz = (int) Math.floor(p.z) >> 4;
            for (int dx = -radius; dx <= radius; dx++)
                for (int dz = -radius; dz <= radius; dz++)
                    need.add(chunkKey(cx + dx, cz + dz));
        }
        Set<Long> have = forced.computeIfAbsent(st.inst.id, k -> new HashSet<>());
        for (Long k : need)
            if (have.add(k)) {
                st.lv.setChunkForced((int) (k >> 32), (int) k.longValue(), true);
                chunksDirty = true;
            }
        for (Iterator<Long> it = have.iterator(); it.hasNext();) {
            Long k = it.next();
            if (!need.contains(k)) {
                st.lv.setChunkForced((int) (k >> 32), (int) k.longValue(), false);
                it.remove();
                chunksDirty = true;
            }
        }
        forcedLevel.put(st.inst.id, st.lv);
    }

    private final Map<String, ServerLevel> forcedLevel = new HashMap<>();

    private void releaseChunks(String instId) {
        Set<Long> have = forced.remove(instId);
        ServerLevel lv = forcedLevel.remove(instId);
        if (have == null || lv == null)
            return;
        for (Long k : have)
            lv.setChunkForced((int) (k >> 32), (int) k.longValue(), false);
        chunksDirty = true;
    }

    private void saveForced() {
        chunksDirty = false;
        try {
            List<Object> ids = new ArrayList<>();
            for (Map.Entry<String, Set<Long>> e : forced.entrySet()) {
                ServerLevel lv = forcedLevel.get(e.getKey());
                if (lv == null)
                    continue;
                for (Long k : e.getValue())
                    ids.add(lv.dimension().identifier() + "|" + (int) (k >> 32) + "|" + (int) k.longValue());
            }
            ks.store().putMap(Store.NS_META, FORCED_KEY, Json.map("ids", ids));
        } catch (RuntimeException e) {
            LOG.warn("[keiba] racechunks save: {}", e.toString());
        }
    }

    /** 前回の起動(クラッシュなど)で強制読み込みのまま残ったチャンクを解除する。 */
    private void releaseLeftoverChunks() {
        try {
            Map<String, Object> m = ks.store().getMap(Store.NS_META, FORCED_KEY);
            if (m == null)
                return;
            for (Object o : Json.list(m, "ids")) {
                String[] p = String.valueOf(o).split("\\|");
                if (p.length != 3)
                    continue;
                for (ServerLevel lv : ks.server().getAllLevels())
                    if (lv.dimension().identifier().toString().equals(p[0]))
                        lv.setChunkForced(Integer.parseInt(p[1]), Integer.parseInt(p[2]), false);
            }
            ks.store().putMap(Store.NS_META, FORCED_KEY, Json.map("ids", new ArrayList<>()));
        } catch (RuntimeException e) {
            LOG.warn("[keiba] racechunks release: {}", e.toString());
        }
    }

    /** 進行の記録に無いのに残っている COM馬・厩務員・騎手を消す(再起動・チャンクの保存で残ったもの)。 */
    /** 管理者タブレット用: 進行に属さない COM馬・厩務員・騎手・リードを今すぐ掃除する。 */
    public void sweepNow() {
        sweepStray();
    }

    private void sweepStray() {
        loadSpawned();
        if (spawned.isEmpty())
            return;
        Set<UUID> live = new HashSet<>();
        for (Stage st : stages.values()) {
            for (Entity e : st.horses.values())
                live.add(e.getUUID());
            for (Entity e : st.grooms.values())
                live.add(e.getUUID());
            for (Entity e : st.jockeys.values())
                live.add(e.getUUID());
        }
        int n = 0;
        for (ServerLevel lv : ks.server().getAllLevels()) {
            for (Entity e : lv.getAllEntities()) {
                if (e.isRemoved() || !spawned.containsKey(e.getUUID()) || live.contains(e.getUUID()))
                    continue;
                if (e instanceof KeibaNpcEntity k)
                    k.leadHorse(null);
                if (e.isVehicle())
                    e.ejectPassengers();
                e.discard();
                spawned.remove(e.getUUID());
                spawnedDirty = true;
                n++;
            }
        }
        if (n > 0)
            LOG.info("[keiba] 進行から外れた馬・係員を {} 体片付けました", n);
    }

    private long elapsed(Stage st) {
        return ks.now() - st.inst.stateStartMs;
    }

    private void tickTransfer(Stage st) {
        if (st.noVenue)
            return; // 消えるのは tick() 側(時間で)
        long limit = (long) (ks.scheduler().timing.transfer * 0.7);
        boolean late = elapsed(st) > limit;
        for (Entrant e : st.prep.field) {
            RaceHorseEntity h = st.horses.get(e.number);
            if (h == null)
                continue;
            Vec3 target = stableSpot(st, e.number - 1);
            KeibaNpcEntity g = st.grooms.get(e.number);
            if (g != null && g.isAlive())
                g.walkTo(target, 1.0);
            // 保険: 遅い・別ディメンション・遠すぎるときは到着させる
            if (late || h.level() != st.lv
                    || h.position().distanceToSqr(target) > 400.0 * 400.0 && elapsed(st) > 5000) {
                if (g != null)
                    g.leadHorse(null);
                if (h.level() == st.lv) {
                    h.teleportTo(target.x, target.y, target.z);
                    if (g != null)
                        g.teleportTo(target.x + 1.5, target.y, target.z);
                } else
                    ks.ranch().spawnEntity(st.lv, ks.data().horse(h.getHorseId()), target);
            }
        }
    }

    /**
     * パドックの馬に、調子(-2 絶不調 〜 +2 絶好調)を見せるエフェクト。
     * +2: 金色の光(エンドロッド)と花火 / +1: 緑のきらめき / 0: なし / -1: 灰色の煙 / -2: 濃い煙と怒りマーク。
     * 調子の見方が画面の文字だけだと、パドックを見ていても分からないので、馬のまわりに出す。
     */
    private void conditionEffect(Stage st, RaceHorseEntity h, int cond) {
        if (cond == 0 || st.lv == null)
            return;
        double x = h.getX(), y = h.getY() + 1.4, z = h.getZ();
        switch (cond) {
            case 2:
                st.lv.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD, x, y, z, 4, 0.6, 0.7, 0.6, 0.02);
                st.lv.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER, x, y + 0.4, z, 2, 0.5, 0.5, 0.5, 0.0);
                if (tickCount % 20 == 0)
                    st.lv.sendParticles(net.minecraft.core.particles.ParticleTypes.FIREWORK, x, y + 1.0, z, 6, 0.4, 0.4, 0.4, 0.05);
                break;
            case 1:
                st.lv.sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER, x, y, z, 3, 0.6, 0.6, 0.6, 0.0);
                break;
            case -1:
                st.lv.sendParticles(net.minecraft.core.particles.ParticleTypes.SMOKE, x, y + 0.3, z, 3, 0.5, 0.4, 0.5, 0.01);
                break;
            default:
                st.lv.sendParticles(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE, x, y + 0.3, z, 3, 0.5, 0.4, 0.5, 0.01);
                if (tickCount % 20 == 0)
                    st.lv.sendParticles(net.minecraft.core.particles.ParticleTypes.ANGRY_VILLAGER, x, y + 1.0, z, 1, 0.3, 0.2, 0.3, 0.0);
        }
    }

    private void tickPaddock(Stage st) {
        if (st.noVenue)
            return;
        Vec3 c = paddockCenter(st);
        double t = elapsed(st) / 1000.0;
        int n = st.prep.field.size();
        for (Entrant e : st.prep.field) {
            RaceHorseEntity h = st.horses.get(e.number);
            if (h == null)
                continue;
            if (tickCount % 5 == 0)
                conditionEffect(st, h, e.condition);
            Vec3 p = ringPoint(c, e.number, n, t);
            Vec3 ahead = ringPoint(c, e.number, n, t + 6);
            KeibaNpcEntity g = st.grooms.get(e.number);
            if (g != null) {
                // リードは約10ブロック離れると切れて落ちる。離れたら厩務員を馬のそばへ戻してから付け直す
                if (g.distanceToSqr(h) > 36.0) {
                    g.getNavigation().stop();
                    g.teleportTo(h.getX() + 1.5, h.getY(), h.getZ());
                }
                if (g.getLedHorse() == null)
                    g.leadHorse(h);
                g.walkTo(ahead, 1.0);
            }
            KeibaNpcEntity j = st.jockeys.get(e.number);
            if (j != null)
                j.walkTo(ahead.add(2, 0, 0), 1.0);
            // 歩けずに厩舎から動かない馬(出口がふさがれている・道が無い)は、パドックの周回の位置へ直接つれていく
            if (elapsed(st) > 8000 && h.position().distanceToSqr(stableSpot(st, e.number - 1)) < 25.0
                    && h.position().distanceToSqr(p) > 100.0) {
                h.teleportTo(p.x, p.y, p.z);
                if (g != null) {
                    g.getNavigation().stop();
                    g.teleportTo(p.x + 1.5, p.y, p.z);
                }
            }
            if (h.position().distanceToSqr(p) > 20.0 * 20.0) {
                h.teleportTo(p.x, p.y, p.z);
                if (g != null)
                    g.teleportTo(p.x + 1.5, p.y, p.z);
            }
        }
    }

    private void tickReturn(Stage st) {
        if (!st.returnStarted) {
            if (st.inst.state != State.RESULT || elapsed(st) < TradeSettings.l("race.returnDelaySec") * 1000L)
                return;
            startReturn(st); // ゴールして少したったら、結果発表を待たずに馬を戻し始める
            return;
        }
        long limit = TradeSettings.l("race.returnTpSec") * 1000L;
        if (ks.now() - st.returnAt < limit)
            return;
        // 時間切れ: 残りはテレポートで牧場へ(COM馬は消す)
        for (java.util.Iterator<Map.Entry<Integer, RaceHorseEntity>> it = st.horses.entrySet().iterator(); it
                .hasNext();) {
            Map.Entry<Integer, RaceHorseEntity> me = it.next();
            if (st.comNumbers.contains(me.getKey())) {
                KeibaNpcEntity cg = st.grooms.remove(me.getKey());
                if (cg != null) {
                    cg.leadHorse(null);
                    cg.discard();
                }
                me.getValue().discard();
                it.remove();
                continue;
            }
            RaceInstance.Entry en = entryOf(st, me.getKey());
            Horse hh = en == null ? null : ks.data().horse(en.horseId);
            Vec3 home = hh == null ? null : farmPosOf(hh, st.lv);
            RaceHorseEntity h = me.getValue();
            if (home != null && h.position().distanceToSqr(home) > 9.0) {
                KeibaNpcEntity g = st.grooms.get(me.getKey());
                if (g != null) {
                    g.leadHorse(null);
                    g.discard();
                    st.grooms.remove(me.getKey());
                }
                h.teleportTo(home.x, home.y, home.z);
            }
        }
    }

    private void tickResult(Stage st) {
        if (!st.finished && elapsed(st) > 8000) {
            st.finished = true;
            for (Watch w : new ArrayList<>(watchers.values()))
                if (w.stage == st)
                    stopWatchFor(w);
        }
    }

    // ------------------------------------------------------------------ レース再生

    /** ゴールの目印を(まだなければ)建てる。パドックの段階から出して、レースが終わって後片付けするときに消す。 */
    private void ensureGoal(Stage st) {
        if (st.goal != null || st.lv == null || st.prep == null || st.noVenue)
            return;
        try {
            st.goal = com.keiba.mc.world.StartGateBuilder.buildGoal(st.lv, st.venue, st.prep.def);
        } catch (RuntimeException ex) {
            LOG.warn("[keiba] goal marker: {}", ex.toString());
        }
    }

    private void tickGate(Stage st) {
        com.keiba.mc.world.StartGateBuilder.Gate g = st.gate;
        if (g == null)
            return;
        long now = System.currentTimeMillis();
        if (!g.opened)
            com.keiba.mc.world.StartGateBuilder.open(g, now + TradeSettings.l("race.gateRemoveSec") * 1000L);
        else if (now >= g.removeAt) {
            com.keiba.mc.world.StartGateBuilder.removeAll(g);
            st.gate = null;
        }
    }

    private void tickRacing(Stage st) {
        tickGate(st); // 発走で扉を開け、数秒後にゲートを撤去
        RaceFactory.Prepared p = st.prep;
        RaceResult r = p.result;
        RaceDef def = p.def;
        CourseLayout course = st.noVenue ? null : st.venue.course(def.surface);
        double u0 = course == null ? 0 : course.startU(def.distance);
        double tReal = Math.max(0, elapsed(st) / 1000.0);
        double t = Math.min(tReal / RaceResult.timeScale(), r.duration());
        double mpb = VenueGeometry.metersPerBlock();
        double fpos = t * RaceResult.FPS;
        int f0 = Math.max(0, Math.min(r.frames - 1, (int) Math.floor(fpos)));
        int f1 = Math.min(r.frames - 1, f0 + 1);
        float a = (float) (fpos - Math.floor(fpos));
        if (fpos >= r.frames - 1) {
            f0 = f1 = r.frames - 1;
            a = 0;
        }

        double lead = 0;
        for (int h = 0; h < r.n; h++) {
            Entrant e = p.field.get(h);
            RaceHorseEntity ent = st.horses.get(e.number);
            double pos = r.pos[h][f0] * (1 - a) + r.pos[h][f1] * a;
            lead = Math.max(lead, pos);
            if (ent == null || ent.isRemoved()) {
                if (st.placedGate && st.gateTries < 20 && tickCount % 40 == 0) {
                    LOG.warn("[keiba] 走行中に馬{}が見つかりません({})。置き直します", e.number, st.venue.name);
                    st.placedGate = false; // 消えた馬は、発馬機の位置へ作り直す(次のtickで配置し直し)
                }
                continue;
            }
            if (!ent.isRaceScript())
                ent.setRaceScript(true);
            double lane = r.lane[h][f0] * (1 - a) + r.lane[h][f1] * a;
            double[] tp = VenueGeometry.trackPoint(st.venue, def.surface, u0 + pos, Math.max(0.5, lane));
            ent.setPos(tp[0], tp[1] + st.yOff, tp[2]);
            float yaw = (float) tp[3];
            ent.setYRot(yaw);
            ent.setYHeadRot(yaw);
            ent.yBodyRot = yaw;
            double spd = (r.speed[h][f0] * (1 - a) + r.speed[h][f1] * a) / RaceResult.timeScale() / mpb;
            ent.setRunSpeed((float) (t >= r.duration() ? 0 : spd));
        }
        // 実況: 再生時刻(sim)を過ぎた行を送る
        List<Announcer.Line> cm = p.commentary;
        while (cm != null && st.cmIdx < cm.size() && cm.get(st.cmIdx).time <= t) {
            Announcer.Line l = cm.get(st.cmIdx++);
            for (ServerPlayer pl : audience(p))
                Net.sendCommentary(pl, l.text, l.kind == 1 ? 3 : l.emphasis, l.time * RaceResult.timeScale());
        }
        // HUD(約5回/秒)
        long now = ks.now();
        if (now - st.lastHud >= 200) {
            st.lastHud = now;
            sendHud(st, r, t, tReal, lead, f0);
        }
    }

    private void sendHud(Stage st, RaceResult r, double t, double tReal, double lead, int frame) {
        RaceFactory.Prepared p = st.prep;
        Integer[] idx = new Integer[r.n];
        for (int i = 0; i < r.n; i++)
            idx[i] = i;
        final int fr = frame;
        Arrays.sort(idx, (x, y) -> Float.compare(r.pos[y][fr], r.pos[x][fr]));
        for (ServerPlayer pl : audience(p)) {
            List<Object> rows = new ArrayList<>();
            for (int k = 0; k < r.n; k++) {
                Entrant e = p.field.get(idx[k]);
                RaceInstance.Entry en = entryOf(st, e.number);
                boolean mine = en != null && pl.getStringUUID().equals(en.ownerUuid);
                rows.add(Json.map("no", e.number, "name", e.name, "silks", e.silks, "silkCode", e.silkCode(), "menko",
                        e.menkoCode(), "cloth", Livery.SaddleCloth.color(e.gate), "mine", mine));
            }
            Net.sendHud(pl, Json.write(
                    Json.map("race", p.def.name, "t", tReal, "dist", p.def.distance, "lead", lead, "rows", rows)));
        }
    }

    // ------------------------------------------------------------------ 観戦カメラ

    /** プレイヤーが観戦を始める/モードを変える。mode: 1先頭 2推し馬 3俯瞰 4ゴール前 5騎手視点 7実況 8ドラマ / -1 解除。 */
    public void watch(ServerPlayer p, String instanceId, int mode, int number) {
        if (mode < 0) {
            stopWatch(p.getUUID());
            return;
        }
        Stage st = stages.get(instanceId);
        if (st == null) {
            // レースを指定しない(双眼鏡など)ときは、いまいる競馬場で進んでいるレースを観る。
            // 遠くの別の競馬場のレースは選ばない(受付中の競馬場で双眼鏡を使うと、よその競馬場が映る不具合の原因だった)
            double bestD = Double.MAX_VALUE, reach = Math.max(120.0, TradeSettings.get("bar.range") * 2);
            String others = "";
            for (Stage s : stages.values())
                if (s.inst != null && s.venue != null && (s.inst.state == State.RACING || s.inst.state == State.GATE
                        || s.inst.state == State.PADDOCK)) {
                    double d = 1.0e18;
                    if (s.lv == p.level())
                        for (String key : new String[] { "stand", "paddock", "stable", "ticket", "goal" }) {
                            Vec3 c = VenueGeometry.spot(s.venue, key);
                            if (c != null && Math.abs(p.getY() - c.y) <= TradeSettings.get("bar.rangeY") + 20)
                                d = Math.min(d, p.position().distanceToSqr(c));
                        }
                    if (d <= reach * reach) {
                        if (st == null || d < bestD) {
                            st = s;
                            bestD = d;
                        }
                    } else
                        others += (others.isEmpty() ? "" : "、") + s.venue.name;
                }
            if (st == null) {
                p.sendSystemMessage(Component.literal("§cいまいる競馬場では、観戦できるレースが進んでいません"
                        + (others.isEmpty() ? "" : "(進行中: " + others + "。その競馬場の近くで使ってください)")));
                return;
            }
        }
        if (st == null || st.prep == null) {
            p.sendSystemMessage(Component.literal("§c観戦できるレースがありません"));
            return;
        }
        if (st.noVenue) {
            p.sendSystemMessage(Component.literal("§cこのレースの競馬場は、まだ建ち終わっていないので観戦できません(結果は新聞・マイページで見られます)"));
            return;
        }
        Watch w = watchers.get(p.getUUID());
        if (w == null) {
            w = new Watch();
            w.origin = p.position();
            w.originLevel = (ServerLevel) p.level();
            w.wasInvulnerable = p.isInvulnerable();
            try { // 観戦中はスペクテイター(自分の体や顔がカメラに映らない)。終わったら元のモードへ
                w.prevMode = p.gameMode.getGameModeForPlayer();
                if (w.prevMode != net.minecraft.world.level.GameType.SPECTATOR)
                    p.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            } catch (RuntimeException ex) {
                LOG.warn("[keiba] watch gamemode: {}", ex.toString());
            }
            watchers.put(p.getUUID(), w);
        }
        w.stage = st;
        w.mode = mode;
        w.number = number;
        if (number <= 0 && mode == 2)
            w.number = firstPlayerHorse(st, p);
        applyCamera(p, w);
        p.sendSystemMessage(Component.literal("§7[観戦] Vキーでカメラ切替(ドラマ→実況→…) / スニークで終了 / 黒帯は /keiba_bars off|drama|all"));
    }

    private int firstPlayerHorse(Stage st, ServerPlayer p) {
        for (RaceInstance.Entry en : st.inst.entries)
            if (p.getStringUUID().equals(en.ownerUuid))
                return en.number;
        return 1;
    }

    /** 観戦中か(観客席のヘルプを出すかの判定に使う)。 */
    public boolean isWatching(UUID id) {
        return watchers.containsKey(id);
    }

    /** Vキー: 次のカメラへ。 */
    public void cycleCamera(ServerPlayer p) {
        Watch w = watchers.get(p.getUUID());
        if (w == null)
            return;
        int i = 0;
        for (int k = 0; k < CAM_ORDER.length; k++)
            if (CAM_ORDER[k] == w.mode)
                i = k;
        int next = CAM_ORDER[(i + 1) % CAM_ORDER.length];
        if (next < 0) {
            stopWatch(p.getUUID());
            return;
        }
        w.mode = next;
        if (next == 2 && w.number <= 0)
            w.number = firstPlayerHorse(w.stage, p);
        applyCamera(p, w);
    }

    private void applyCamera(ServerPlayer p, Watch w) {
        Entity target;
        if (w.mode == 5) {
            target = w.stage.jockeys.get(w.number > 0 ? w.number : 1);
            if (target == null)
                target = w.stage.horses.get(w.number > 0 ? w.number : 1);
            discardRig(w);
        } else {
            if (w.rig == null || w.rig.isRemoved())
                w.rig = spawnRig(w.stage.lv, p.position());
            target = w.rig;
            w.camInit = false; // モード切替は意図したカット(即座に切り替える)
            w.focusIdx = -1;
            w.candIdx = -1;
            moveRig(w);
        }
        if (target == null)
            return;
        // ServerPlayer#setCamera は、プレイヤーをカメラ位置へ移すので、周囲のチャンク・エンティティも付いてくる
        p.setCamera(target);
        com.keiba.mc.net.Net.sendCamera(p, w.mode, target.getId(), w.number, "");
    }

    private ArmorStand spawnRig(ServerLevel lv, Vec3 at) {
        ArmorStand a = new ArmorStand(lv, at.x, at.y, at.z);
        a.setPos(at.x, at.y, at.z);
        a.setInvisible(true);
        a.setNoGravity(true);
        a.setSilent(true);
        a.addTag(RIG_TAG);
        a.setCustomName(net.minecraft.network.chat.Component.literal(RIG_TAG));
        lv.addFreshEntity(a);
        return a;
    }

    private void discardRig(Watch w) {
        if (w.rig != null) {
            w.rig.discard();
            w.rig = null;
        }
    }

    private void tickWatch(Watch w) {
        ServerPlayer p = null;
        for (Map.Entry<UUID, Watch> me : watchers.entrySet())
            if (me.getValue() == w)
                p = ks.server().getPlayerList().getPlayer(me.getKey());
        if (p == null) {
            UUID gone = null;
            for (Map.Entry<UUID, Watch> me : watchers.entrySet())
                if (me.getValue() == w)
                    gone = me.getKey();
            if (gone != null)
                stopWatch(gone);
            return;
        }
        if (w.stage == null || w.stage.inst == null || w.stage.inst.state == State.DONE
                || w.stage.inst.state == State.RETURN) {
            stopWatch(p.getUUID());
            return;
        }
        p.fallDistance = 0;
        if (w.mode != 5)
            moveRig(w);
        // カメラが遠くへ行くと、プレイヤー本人が居る場所のチャンクしか送られず、画面が真っ暗(世界が描かれない)になる。
        // バニラのスペクテイターと同じく、本人もカメラの近くへ付いていかせる(遠く離れたときだけ)。
        Entity cam = p.getCamera();
        if (cam != null && cam != p && cam.level() == p.level()) {
            double ddx = cam.getX() - p.getX(), ddz = cam.getZ() - p.getZ();
            if (ddx * ddx + ddz * ddz > 24 * 24 || Math.abs(cam.getY() - p.getY()) > 40)
                p.teleportTo((ServerLevel) p.level(), cam.getX(), cam.getY(), cam.getZ(), java.util.Set.of(), p.getYRot(),
                        p.getXRot(), false);
        }
        // スニークでカメラ解除(バニラの観戦と同じ操作)
        if (p.isShiftKeyDown() && p.getCamera() == p)
            stopWatch(p.getUUID());
    }

    private static float wrapDeg(float d) {
        d %= 360f;
        if (d > 180f)
            d -= 360f;
        if (d < -180f)
            d += 360f;
        return d;
    }

    /** カメラ台を、モードに応じた位置・向きへ動かす。 */
    private void moveRig(Watch w) {
        Stage st = w.stage;
        if (w.rig == null || st == null || st.prep == null)
            return;
        RaceFactory.Prepared pr = st.prep;
        RaceResult r = pr.result;
        double t = Math.max(0, Math.min(elapsed(st) / 1000.0 / RaceResult.timeScale(), r.duration()));
        if (st.inst.state != State.RACING)
            t = 0;
        // 先頭馬
        int lead = 0;
        double best = -1;
        for (int h = 0; h < r.n; h++) {
            double ps = r.posAt(h, t);
            if (ps > best) {
                best = ps;
                lead = h;
            }
        }
        int focus = lead;
        if (w.mode == 2 && w.number > 0 && w.number <= pr.numberToIndex.length - 1)
            focus = pr.indexOfNumber(w.number);
        else {
            // 先頭の入れ替わりのたびにカメラが別の馬へ飛ぶと「テレポート」に見えるので、
            // 新しい先頭が1.2秒以上・1.5m以上リードを保ったときだけ追う馬を替える
            if (w.focusIdx < 0 || w.focusIdx >= r.n || st.inst.state != State.RACING) {
                w.focusIdx = lead;
                w.candIdx = -1;
            } else if (lead == w.focusIdx)
                w.candIdx = -1;
            else {
                if (w.candIdx != lead) {
                    w.candIdx = lead;
                    w.candT = t;
                }
                if (t - w.candT >= 1.2 && best - r.posAt(w.focusIdx, t) >= 1.5) {
                    w.focusIdx = lead;
                    w.candIdx = -1;
                }
            }
            focus = w.focusIdx;
        }
        RaceHorseEntity fe = st.horses.get(pr.field.get(focus).number);
        Vec3 fp = fe != null ? fe.position() : null;
        if (fp == null)
            return;
        float yaw;
        double x, y, z;
        float pitch;
        switch (w.mode) {
            case 3: { // 俯瞰: コース内側の高所から先頭を見る
                Vec3 c = VenueGeometry.spot(st.venue, "camera");
                if (c == null) {
                    int[] o = st.venue.origin == null ? new int[] { 0, 64, 0 } : st.venue.origin;
                    c = new Vec3(o[0] + 0.5, o[1] + 45, o[2] - 30);
                }
                x = c.x;
                y = c.y;
                z = c.z;
                double dx = fp.x - x, dz = fp.z - z, dy = fp.y + 1 - y;
                yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
                break;
            }
            case 8: { // ドラマカメラ: 低い目線・並走・押し込み・逆転の寄り・接戦の低い正面・ゴール後のクレーン
                double[] cam = dramaCamera(w, st, pr, r, t, best, lead, fe, fp);
                x = cam[0];
                y = cam[1];
                z = cam[2];
                double dx = cam[3] - x, dz = cam[5] - z, dy = cam[4] - y;
                yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
                break;
            }
            case 7: { // 実況カメラ(ウイニングポスト風): 場面に合わせてカットを切り替える
                double[] cam = liveCamera(w, st, pr, r, t, best, lead, fe, fp);
                x = cam[0];
                y = cam[1];
                z = cam[2];
                double dx = cam[3] - x, dz = cam[5] - z, dy = cam[4] - y;
                yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
                break;
            }
            case 4: { // ゴール前: ゴールを少し過ぎた外ラチ側の高所から、迫る馬群とゴール板を見る
                Vec3 g = goalCamPos(st, fp);
                x = g.x;
                y = g.y;
                z = g.z;
                double dx = fp.x - x, dz = fp.z - z, dy = fp.y + 1 - y;
                yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
                break;
            }
            default: { // 追従: 馬の後方斜め上
                yaw = fe.getYRot();
                double fx = -Math.sin(Math.toRadians(yaw)), fz = Math.cos(Math.toRadians(yaw));
                x = fp.x - fx * 9 + fz * 3;
                y = fp.y + 4.0;
                z = fp.z - fz * 9 - fx * 3;
                double dx = fp.x - x, dz = fp.z - z, dy = fp.y + 1.5 - y;
                yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
            }
        }
        // 目標へなめらかに寄せる(切替直後の1回だけは即座に置く)。馬は毎tick動くので、そのまま置くとカクつく
        if (!w.camInit) {
            w.cx = x;
            w.cy = y;
            w.cz = z;
            w.cyaw = yaw;
            w.cpitch = pitch;
            w.camInit = true;
        } else {
            final double k = w.mode == 8 ? w.dK : 0.22;
            w.cx += (x - w.cx) * k;
            w.cy += (y - w.cy) * k;
            w.cz += (z - w.cz) * k;
            w.cyaw += wrapDeg(yaw - w.cyaw) * (float) k;
            w.cpitch += (pitch - w.cpitch) * (float) k;
        }
        w.rig.setPos(w.cx, w.cy, w.cz);
        w.rig.setYRot(w.cyaw);
        w.rig.setXRot(w.cpitch);
        w.rig.setYHeadRot(w.cyaw);
    }

    /**
     * ゴール前のカメラの位置。ゴール板(内ラチの内側)や支柱と重ならないよう、外ラチの外側(スタンド側)で、
     * ゴール線を少し過ぎたところの高所に置く(迫ってくる馬群を正面斜めから見て、背景にゴール板が入る)。
     */
    private Vec3 goalCamPos(Stage st, Vec3 fallback) {
        try {
            RaceDef def = st.prep.def;
            CourseLayout c = st.venue.course(def.surface);
            double mpb = VenueGeometry.metersPerBlock();
            double[] p = VenueGeometry.trackPoint(st.venue, def.surface, c.finishU() + TradeSettings.get("cam.goalAheadBlocks") * mpb,
                    c.width + TradeSettings.get("cam.goalOutBlocks") * mpb);
            return new Vec3(p[0] + 0.5, p[1] + TradeSettings.get("cam.goalHeight"), p[2] + 0.5);
        } catch (RuntimeException e) {
            Vec3 g = VenueGeometry.spot(st.venue, "goal");
            return g != null ? g.add(0, 5, 0) : fallback.add(0, 5, 0);
        }
    }

    /**
     * 実況カメラ。返り値は {カメラ x,y,z, 見る先 x,y,z}。場面ごとのカット:
     * ゲート(待機)→ スタート(横から低く)→ 道中(高い後方・横・正面を7秒ごとに)→ コーナー(内側の高所から広く)
     * → ゴール前(ゴール板の脇に据えて、迫る馬群を振って追う)→ 入線後(勝ち馬を回り込んで)。
     * カットが変わるときだけ camInit=false にして即座に切り替える(カット間は、なめらかに追う)。
     */
    private double[] liveCamera(Watch w, Stage st, RaceFactory.Prepared pr, RaceResult r, double t, double best, int lead,
            RaceHorseEntity fe, Vec3 fp) {
        long now = ks.now();
        // 馬群の中心
        double cx = 0, cy = 0, cz = 0;
        int cnt = 0;
        for (RaceHorseEntity h : st.horses.values()) {
            if (h == null || h.isRemoved())
                continue;
            cx += h.getX();
            cy += h.getY();
            cz += h.getZ();
            cnt++;
        }
        if (cnt == 0) {
            cx = fp.x;
            cy = fp.y;
            cz = fp.z;
        } else {
            cx /= cnt;
            cy /= cnt;
            cz /= cnt;
        }
        float ly = fe.getYRot();
        double fx = -Math.sin(Math.toRadians(ly)), fz = Math.cos(Math.toRadians(ly)); // 進行方向
        double sx = fz, sz = -fx; // 横(右手側)
        // 外側(スタンド側)・内側を決める。コースの内側の高所(camera スポット)があれば、そちらが内側
        Vec3 in = VenueGeometry.spot(st.venue, "camera");
        double os = 1;
        if (in != null && ((in.x - fp.x) * sx + (in.z - fp.z) * sz) > 0)
            os = -1;
        double ox = sx * os, oz = sz * os; // 外側
        // コーナー検出(先頭の向きの変化率。なめらかにならしてから見る)
        float dyw = (float) wrapDeg(ly - w.prevLeadYaw);
        w.prevLeadYaw = ly;
        w.turnRate = w.turnRate * 0.9 + dyw * 20.0 * 0.1; // 度/秒
        boolean racing = st.inst.state == State.RACING;
        double dist = Math.max(1, r.distance);
        double prog = best / dist;
        if (racing && best >= dist && w.finishAt == 0)
            w.finishAt = now;
        if (!racing)
            w.finishAt = 0;
        int want;
        if (!racing)
            want = S_GATE;
        else if (w.finishAt > 0 && now - w.finishAt > 1500)
            want = S_WINNER;
        else if (prog >= 0.86 && VenueGeometry.spot(st.venue, "goal") != null)
            want = S_GOAL;
        else if (prog >= 0.86)
            want = S_FRONT;
        else if (t < 5.0)
            want = S_START;
        else if (Math.abs(w.turnRate) > 14)
            want = S_CORNER;
        else {
            int[] cyc = { S_PACK, S_SIDE, S_FRONT, S_SIDE };
            want = cyc[(int) (Math.max(0, t - 5.0) / 7.0) % cyc.length];
        }
        boolean urgent = want == S_GATE || want == S_START || want == S_GOAL || want == S_WINNER || w.shot == S_GATE
                || w.shot == S_START;
        if (w.shot != want && (urgent || w.shot < 0 || now - w.shotAt >= 3500)) {
            w.shot = want;
            w.shotAt = now;
            w.camInit = false; // カットは即座に切り替える
        }
        double x, y, z, lx, ly2, lz;
        switch (w.shot) {
            case S_START: // 横から低く、馬群のすこし後ろ
                x = cx + ox * 11 - fx * 4;
                z = cz + oz * 11 - fz * 4;
                y = cy + 2.2;
                lx = cx + fx * 3;
                ly2 = cy + 1.4;
                lz = cz + fz * 3;
                break;
            case S_PACK: // 後方斜め上から、馬群全体を見下ろす
                x = cx - fx * 20 + ox * 10;
                z = cz - fz * 20 + oz * 10;
                y = cy + 11;
                lx = cx + fx * 8;
                ly2 = cy + 1;
                lz = cz + fz * 8;
                break;
            case S_SIDE: // 外側から並走(馬群の先頭寄りを見る)
                x = cx + ox * 13 + fx * 3;
                z = cz + oz * 13 + fz * 3;
                y = cy + 2.8;
                lx = fp.x - fx * 2;
                ly2 = cy + 1.4;
                lz = fp.z - fz * 2;
                break;
            case S_FRONT: // 前方から正面(迫ってくる馬群)。進行方向の少し外側へずらす
                x = fp.x + fx * 24 + ox * 5;
                z = fp.z + fz * 24 + oz * 5;
                y = fp.y + 2.8;
                lx = cx;
                ly2 = cy + 1.5;
                lz = cz;
                break;
            case S_CORNER: // コーナーはコース内側の高所から、曲がっていく馬群を広く
                x = cx - ox * 18 - fx * 6;
                z = cz - oz * 18 - fz * 6;
                y = cy + 9;
                lx = cx + fx * 6;
                ly2 = cy + 1;
                lz = cz + fz * 6;
                break;
            case S_GOAL: { // ゴール板の脇に据えて、迫る馬群を振って追う
                Vec3 g = goalCamPos(st, fp);
                x = g.x;
                z = g.z;
                y = g.y;
                lx = fp.x;
                ly2 = fp.y + 1.5;
                lz = fp.z;
                break;
            }
            case S_WINNER: { // 入線後: 勝ち馬のまわりを、ゆっくり回りながらアップ
                int wi = r.horseAtRank(1);
                RaceHorseEntity we = st.horses.get(pr.field.get(wi).number);
                Vec3 wp = we != null ? we.position() : fp;
                double ang = Math.toRadians((now - w.shotAt) / 1000.0 * 30.0 + 40);
                x = wp.x + Math.cos(ang) * 7;
                z = wp.z + Math.sin(ang) * 7;
                y = wp.y + 2.6;
                lx = wp.x;
                ly2 = wp.y + 1.6;
                lz = wp.z;
                break;
            }
            default: // ゲート(待機): 外側の少し離れた位置から、ゲート入りを見る
                x = cx + ox * 14;
                z = cz + oz * 14;
                y = cy + 3.5;
                lx = cx;
                ly2 = cy + 1.2;
                lz = cz;
        }
        return new double[] { x, y, z, lx, ly2, lz };
    }

    /**
     * ドラマカメラ。返り値は {カメラ x,y,z, 見る先 x,y,z}。実況カメラより低く・近く・動きをつけて、見せ場で寄る。
     * ゲート(ゆっくり回り込みながら上がる)→ 発走(正面から迫る低い絵)→ 道中(並走ドリー・高い後方の振り・低い正面)
     * → コーナー(外ラチ際の低い並走)→ 逆転(新しい先頭へ素早く寄る)→ 最後の直線(後ろから押し込む)
     * → 接戦(ゴール際の低い正面)→ ゴール(外ラチの低い位置)→ 入線後(勝ち馬を、上がりながら回り込む)。
     */
    private double[] dramaCamera(Watch w, Stage st, RaceFactory.Prepared pr, RaceResult r, double t, double best, int lead,
            RaceHorseEntity fe, Vec3 fp) {
        long now = ks.now();
        double cx = 0, cy = 0, cz = 0;
        int cnt = 0;
        for (RaceHorseEntity h : st.horses.values()) {
            if (h == null || h.isRemoved())
                continue;
            cx += h.getX();
            cy += h.getY();
            cz += h.getZ();
            cnt++;
        }
        if (cnt == 0) {
            cx = fp.x;
            cy = fp.y;
            cz = fp.z;
        } else {
            cx /= cnt;
            cy /= cnt;
            cz /= cnt;
        }
        float ly = fe.getYRot();
        double fx = -Math.sin(Math.toRadians(ly)), fz = Math.cos(Math.toRadians(ly));
        double sx = fz, sz = -fx;
        Vec3 in = VenueGeometry.spot(st.venue, "camera");
        double os = 1;
        if (in != null && ((in.x - fp.x) * sx + (in.z - fp.z) * sz) > 0)
            os = -1;
        double ox = sx * os, oz = sz * os;
        float dyw = (float) wrapDeg(ly - w.prevLeadYaw);
        w.prevLeadYaw = ly;
        w.turnRate = w.turnRate * 0.9 + dyw * 20.0 * 0.1;
        boolean racing = st.inst.state == State.RACING;
        double dist = Math.max(1, r.distance);
        double prog = best / dist;
        // 2番手との差(接戦の判定)
        double second = -1;
        for (int h = 0; h < r.n; h++) {
            if (h == lead)
                continue;
            second = Math.max(second, r.posAt(h, t));
        }
        double gap = second < 0 ? 99 : best - second;
        if (racing && best >= dist && w.finishAt == 0)
            w.finishAt = now;
        if (!racing)
            w.finishAt = 0;
        // 先頭の入れ替わり(6秒に1回まで)→ 新しい先頭へ素早く寄る
        if (racing && w.dPrevLead >= 0 && lead != w.dPrevLead && prog > 0.12 && prog < 0.88 && now - w.dChangeAt > 6000) {
            w.dChangeAt = now;
            w.dPunchUntil = now + 2600;
        }
        w.dPrevLead = lead;
        boolean goalSpot = VenueGeometry.spot(st.venue, "goal") != null;
        int want;
        if (!racing)
            want = D_GATE;
        else if (w.finishAt > 0 && now - w.finishAt > 1500)
            want = D_WINNER;
        else if (prog >= 0.94 && goalSpot)
            want = gap < 2.0 ? D_PHOTO : D_GOAL;
        else if (prog >= 0.80)
            want = D_PUSH;
        else if (t < 4.5)
            want = D_BREAK;
        else if (now < w.dPunchUntil)
            want = D_PUNCH;
        else if (Math.abs(w.turnRate) > 14)
            want = D_CORNER;
        else {
            int[] cyc = { D_DOLLY, D_HELI, D_LOWFRONT, D_DOLLY };
            want = cyc[(int) (Math.max(0, t - 4.5) / 6.0) % cyc.length];
        }
        boolean urgent = want == D_GATE || want == D_BREAK || want == D_PUNCH || want == D_GOAL || want == D_PHOTO || want == D_WINNER
                || w.dShot == D_GATE || w.dShot == D_BREAK || w.dShot == D_PUNCH;
        if (w.dShot != want && (urgent || w.dShot < 0 || now - w.dShotAt >= 3500)) {
            w.dShot = want;
            w.dShotAt = now;
            w.camInit = false;
        }
        double ts = Math.max(0, (now - w.dShotAt) / 1000.0);
        double x, y, z, lx, ly2, lz;
        switch (w.dShot) {
            case D_BREAK: // 正面の低い位置。群れがレンズへ向かって走ってくる
                x = cx + fx * 16 + ox * 4;
                z = cz + fz * 16 + oz * 4;
                y = cy + 1.1;
                lx = cx;
                ly2 = cy + 1.3;
                lz = cz;
                w.dK = 0.2;
                break;
            case D_DOLLY: { // 外側から並走。じわっと寄る
                double d = 10 - Math.min(ts, 5) * 0.6;
                x = fp.x + ox * d + fx * 2;
                z = fp.z + oz * d + fz * 2;
                y = fp.y + 1.6;
                lx = fp.x - fx;
                ly2 = fp.y + 1.3;
                lz = fp.z - fz;
                w.dK = 0.25;
                break;
            }
            case D_LOWFRONT: { // 低い正面斜め。迫ってくるのを、少し引きながら見る
                double d = 18 - Math.min(ts, 6) * 1.0;
                x = fp.x + fx * d + ox * 3.5;
                z = fp.z + fz * d + oz * 3.5;
                y = fp.y + 1.0;
                lx = cx;
                ly2 = cy + 1.4;
                lz = cz;
                w.dK = 0.2;
                break;
            }
            case D_HELI: { // 高い後方から、ゆっくり左右に振りながら見下ろす
                double th = Math.sin(ts * 0.5) * Math.toRadians(50);
                double bx = -fx, bz = -fz;
                double rx = bx * Math.cos(th) - bz * Math.sin(th), rz = bx * Math.sin(th) + bz * Math.cos(th);
                x = cx + rx * 18;
                z = cz + rz * 18;
                y = cy + 12;
                lx = cx + fx * 6;
                ly2 = cy + 1;
                lz = cz + fz * 6;
                w.dK = 0.12;
                break;
            }
            case D_CORNER: // 外ラチ際を、低く並走。曲がっていくのが大きく見える
                x = fp.x + ox * 9 - fx * 2;
                z = fp.z + oz * 9 - fz * 2;
                y = fp.y + 1.8;
                lx = fp.x + fx * 3;
                ly2 = fp.y + 1.3;
                lz = fp.z + fz * 3;
                w.dK = 0.22;
                break;
            case D_PUNCH: // 逆転: 新しい先頭の斜め前へ素早く寄る
                x = fp.x + fx * 9 + ox * 2.5;
                z = fp.z + fz * 9 + oz * 2.5;
                y = fp.y + 1.3;
                lx = fp.x;
                ly2 = fp.y + 1.6;
                lz = fp.z;
                w.dK = 0.35;
                break;
            case D_PUSH: { // 最後の直線: 後ろの低い位置から、じりじり押し込む
                double d = Math.max(6.5, 17 - ts * 1.8);
                x = fp.x - fx * d + ox * 3;
                z = fp.z - fz * d + oz * 3;
                y = fp.y + 1.9 + Math.max(0, 4 - ts);
                lx = fp.x + fx * 3;
                ly2 = fp.y + 1.4;
                lz = fp.z + fz * 3;
                w.dK = 0.2;
                break;
            }
            case D_PHOTO: { // 接戦: ゴール際の低い位置から、並んで飛び込んでくるのを見る
                Vec3 g = goalCamPos(st, fp);
                x = g.x;
                z = g.z;
                y = Math.min(g.y, fp.y + 2.0);
                lx = fp.x;
                ly2 = fp.y + 1.5;
                lz = fp.z;
                w.dK = 0.28;
                break;
            }
            case D_GOAL: {
                Vec3 g = goalCamPos(st, fp);
                x = g.x;
                z = g.z;
                y = Math.min(g.y, fp.y + 3.5);
                lx = fp.x;
                ly2 = fp.y + 1.5;
                lz = fp.z;
                w.dK = 0.25;
                break;
            }
            case D_WINNER: { // 勝ち馬のまわりを、上がりながら回り込む
                int wi = r.horseAtRank(1);
                RaceHorseEntity we = st.horses.get(pr.field.get(wi).number);
                Vec3 wp = we != null ? we.position() : fp;
                double ang = Math.toRadians(ts * 28.0 + 40);
                double rad = 6 + Math.min(ts, 6) * 0.5;
                x = wp.x + Math.cos(ang) * rad;
                z = wp.z + Math.sin(ang) * rad;
                y = wp.y + 1.4 + Math.min(ts, 8) * 0.45;
                lx = wp.x;
                ly2 = wp.y + 1.6;
                lz = wp.z;
                w.dK = 0.12;
                break;
            }
            default: { // ゲート: 馬群をゆっくり回り込みながら、少しずつ高く
                double a0 = Math.atan2(oz, ox), a = a0 + Math.toRadians(ts * 14.0);
                x = cx + Math.cos(a) * 13;
                z = cz + Math.sin(a) * 13;
                y = cy + 2.2 + Math.min(ts, 8) * 0.5;
                lx = cx;
                ly2 = cy + 1.2;
                lz = cz;
                w.dK = 0.1;
            }
        }
        return new double[] { x, y, z, lx, ly2, lz };
    }

    private void stopWatch(UUID id) {
        Watch w = watchers.remove(id);
        if (w == null)
            return;
        ServerPlayer p = ks.server().getPlayerList().getPlayer(id);
        discardRig(w);
        if (p != null) {
            p.setCamera(p);
            p.setInvulnerableTime(w.wasInvulnerable ? Integer.MAX_VALUE : 0);
            if (w.originLevel != null && w.origin != null)
                p.teleportTo(w.originLevel, w.origin.x, w.origin.y, w.origin.z, java.util.Set.of(), p.getYRot(),
                        p.getXRot(), false);
            try {
                if (w.prevMode != null && w.prevMode != net.minecraft.world.level.GameType.SPECTATOR)
                    p.setGameMode(w.prevMode);
            } catch (RuntimeException ex) {
                LOG.warn("[keiba] watch gamemode restore: {}", ex.toString());
            }
            Net.sendCamera(p, -1, -1, 0, "");
            Net.sendHud(p, "{\"end\":true}");
        }
    }

    private void stopWatchFor(Watch w) {
        for (Map.Entry<UUID, Watch> me : new ArrayList<>(watchers.entrySet()))
            if (me.getValue() == w)
                stopWatch(me.getKey());
    }

    private static String fmtTime(double s) {
        int m = (int) (s / 60);
        return m + ":" + String.format("%04.1f", s - m * 60);
    }
}
