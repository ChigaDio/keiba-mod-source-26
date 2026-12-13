package com.keiba.mc.server;

import com.keiba.core.*;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.net.Net;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * 勝負師の窓口(競馬場のモーテル)。勝負師に話しかけると、カメラが勝負師にアップになり、画面でお金を払うとそのレースのおすすめ馬券を教えてくれる。
 * 画面を閉じる(Esc・「閉じる」)・離席・時間切れ(設定 tip.cameraSec)でカメラは自分に戻り、元の場所に戻る。料金はレースごとに必要(同じレースの聞き直しは無料)。
 * UNVERIFIED: 26.x の実機では未確認(ServerPlayer#setCamera と ArmorStand のカメラ台は、レース観戦と同じ仕組み)。
 */
public final class TipsterService {
    private final KeibaServer ks;

    private static final class Session {
        UUID id;
        ArmorStand rig;
        ServerLevel originLevel;
        Vec3 origin;
        float yaw, pitch;
        long until;
        String venueId, tipsterId, inst = "";
        UUID npc;
    }

    private final Map<UUID, Session> sessions = new HashMap<>();

    public TipsterService(KeibaServer ks) {
        this.ks = ks;
    }

    private GameData data() {
        return ks.data();
    }

    // ------------------------------------------------------------------ 話しかけた

    /** 勝負師NPCを右クリックした。staffKey は "<競馬場ID>:npc_tipsterN"。 */
    public void interact(ServerPlayer p, KeibaNpcEntity npc, String staffKey) {
        if (TradeSettings.i("tip.enabled") != 1) {
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal("§7勝負師は、いまお休みです"));
            return;
        }
        String venueId;
        int idx;
        List<Tipsters.Def> act;
        if (staffKey.startsWith("blk:") && staffKey.contains(":tip")) { // 地下の勝負師("blk:<競馬場ID>:tipN")。裏パスポートがない人には話さない
            int k2 = staffKey.lastIndexOf(":tip");
            venueId = staffKey.substring(4, k2);
            try {
                idx = Integer.parseInt(staffKey.substring(k2 + 4));
            } catch (NumberFormatException e) {
                return;
            }
            if (ks.trade() == null || ks.trade().black.rank(p.getStringUUID()) < 1) {
                p.sendSystemMessage(net.minecraft.network.chat.Component.literal("§8……見ない顔だな。帰れ。"));
                return;
            }
            act = data().tipsters.undergroundActive();
        } else {
            int k = staffKey.indexOf(":npc_tipster");
            if (k < 0)
                return;
            venueId = staffKey.substring(0, k);
            try {
                idx = Integer.parseInt(staffKey.substring(k + ":npc_tipster".length()));
            } catch (NumberFormatException e) {
                return;
            }
            act = data().tipsters.active();
        }
        if (idx < 1 || idx > act.size())
            return;
        Tipsters.Def d = act.get(idx - 1);
        if (sessions.containsKey(p.getUUID()))
            end(p, false);
        Session s = new Session();
        s.id = p.getUUID();
        s.venueId = venueId;
        s.tipsterId = d.id;
        s.npc = npc.getUUID();
        s.originLevel = (ServerLevel) p.level();
        s.origin = p.position();
        s.yaw = p.getYRot();
        s.pitch = p.getXRot();
        s.until = System.currentTimeMillis() + Math.max(10, TradeSettings.i("tip.cameraSec")) * 1000L;
        // 勝負師の顔の正面(プレイヤー側)にカメラ台を置いて、勝負師へアップにする
        Vec3 n = npc.position();
        Vec3 toP = new Vec3(p.getX() - n.x, 0, p.getZ() - n.z);
        if (toP.lengthSqr() < 0.01)
            toP = new Vec3(0, 0, 1);
        toP = toP.normalize();
        Vec3 cam = new Vec3(n.x + toP.x * 1.7, n.y + 1.55, n.z + toP.z * 1.7);
        ArmorStand rig = new ArmorStand(s.originLevel, cam.x, cam.y, cam.z);
        rig.setPos(cam.x, cam.y, cam.z);
        rig.setInvisible(true);
        rig.setNoGravity(true);
        rig.setSilent(true);
        rig.addTag(RaceDirector.RIG_TAG);
        rig.setCustomName(net.minecraft.network.chat.Component.literal(RaceDirector.RIG_TAG));
        float yaw = (float) (Mth.atan2(n.z - cam.z, n.x - cam.x) * 180.0 / Math.PI) - 90f;
        rig.setYRot(yaw);
        rig.setXRot(4f);
        rig.setYHeadRot(yaw);
        s.originLevel.addFreshEntity(rig);
        s.rig = rig;
        // 勝負師もこちらを向く
        float nyaw = (float) (Mth.atan2(cam.z - n.z, cam.x - n.x) * 180.0 / Math.PI) - 90f;
        npc.setYRot(nyaw);
        npc.setYHeadRot(nyaw);
        sessions.put(s.id, s);
        p.setCamera(rig);
        Net.sendCamera(p, 6, rig.getId(), 0, "");
        ks.ui().open(p, "tipster", d.id + "|" + defaultInst(venueId, "") + "|" + venueId);
    }

    /** そのレースの会場で、いま聞けるレース(締切の近い順)。 */
    private List<RaceInstance> openRaces(String venueId) {
        List<RaceInstance> out = new ArrayList<>();
        for (RaceInstance i : ks.scheduler().activeOf(venueId))
            if (Tipsters.availability(ks.scheduler(), i.id) == null)
                out.add(i);
        out.sort(Comparator.comparingLong(i -> ks.scheduler().remaining(i, ks.now())));
        return out;
    }

    private String defaultInst(String venueId, String want) {
        List<RaceInstance> l = openRaces(venueId);
        for (RaceInstance i : l)
            if (i.id.equals(want))
                return want;
        return l.isEmpty() ? "" : l.get(0).id;
    }

    // ------------------------------------------------------------------ 画面

    private static int rgb(String c) {
        try {
            return Integer.parseInt(c.substring(1), 16);
        } catch (RuntimeException e) {
            return 0xC8A24A;
        }
    }

    /** arg = "<勝負師ID>|<レースID>|<競馬場ID>" */
    public Map<String, Object> screen(ServerPlayer p, String arg) {
        String[] a = arg.split("\\|", -1);
        String tid = a.length > 0 ? a[0] : "", venueId = a.length > 2 ? a[2] : "";
        if (tid.isEmpty())
            return Json.map("stage", "closed", "message", "また来てくれ。いい予想を用意しておく。",
                    "tipster", Json.map("id", "", "name", "勝負師", "title", "", "catchcopy", "", "styleLabel", "", "styleDesc", "", "stars", 1, "color", 0xC8A24A, "fee", 0L));
        Tipsters.Def d = data().tipsters.get(tid);
        if (d == null || !d.enabled)
            return Json.map("error", "その勝負師はいません", "stage", "closed");
        String inst = defaultInst(venueId, a.length > 1 ? a[1] : "");
        Session s = sessions.get(p.getUUID());
        if (s != null)
            s.inst = inst;
        long fee = Tipsters.feeOf(d);
        Map<String, Object> vm = Json.map("tipster", Json.map("id", d.id, "name", d.name, "title", d.title, "catchcopy", d.catchcopy, "styleLabel", d.style.label,
                "styleDesc", d.style.desc, "stars", Math.max(1, Math.min(5, (int) Math.round(d.skill / 20.0))), "color", rgb(d.color), "fee", fee), "venue", venueId);
        List<Object> races = new ArrayList<>();
        for (RaceInstance i : openRaces(venueId)) {
            RaceFactory.Prepared pr = ks.scheduler().prepared(i.id);
            if (pr != null && pr.def != null)
                races.add(Json.map("id", i.id, "name", pr.def.name, "grade", pr.def.grade.label, "state", i.state.label, "remainMs", ks.scheduler().remaining(i, ks.now()), "sel", i.id.equals(inst)));
        }
        vm.put("races", races);
        vm.put("inst", inst);
        Map<String, Object> st = data().tipsters.statView(d.id);
        vm.put("judged", Json.l(st, "judged", 0));
        vm.put("winRate", Json.d(st, "winRate", 0));
        vm.put("top3Rate", Json.d(st, "top3Rate", 0));
        if (inst.isEmpty()) {
            vm.put("stage", "none");
            vm.put("message", "今は聞けるレースがないな。出走表ができて、馬券が買えるあいだに来てくれ。");
            return vm;
        }
        // すでに聞いたレースなら、そのまま見せる(無料)
        Map<String, Object> mine = data().tipsters.mine(p.getStringUUID(), 200);
        for (Object o : Json.list(mine, "items")) {
            Map<String, Object> m = Json.obj0(o);
            if (inst.equals(Json.str(m, "instId", "")) && d.id.equals(Json.str(m, "tipsterId", ""))) {
                vm.put("stage", "tip");
                vm.put("bought", true);
                vm.put("tip", m);
                vm.put("message", "さっき教えた通りだ。");
                return vm;
            }
        }
        vm.put("stage", "pay");
        vm.put("message", d.catchcopy);
        return vm;
    }

    /** 払って聞く。戻りは {画面へ出す通知, 成功なら "1"}。 */
    public String[] buy(ServerPlayer p, String arg) {
        String[] a = arg.split("\\|", -1);
        String tid = a.length > 0 ? a[0] : "", venueId = a.length > 2 ? a[2] : "";
        Session s = sessions.get(p.getUUID());
        if (s == null)
            return new String[] { "窓口から離れたので、もう一度話しかけてください", "0" };
        String inst = defaultInst(venueId, a.length > 1 ? a[1] : "");
        if (inst.isEmpty())
            return new String[] { "いま聞けるレースがありません", "0" };
        Map<String, Object> r = data().tipsters.buy(ks.scheduler(), p.getStringUUID(), p.getGameProfile().name(), tid, inst, ks.now(), ugSource(tid));
        if (!Json.b(r, "ok", false))
            return new String[] { Json.str(r, "error", "聞けませんでした"), "0" };
        Tipsters.Def d = data().tipsters.get(tid);
        KeibaNpcEntity npc = npcOf(s);
        if (npc != null && d != null && Json.b(r, "paid", false))
            npc.getNavigation().stop();
        return new String[] { Json.b(r, "paid", false) ? "料金 " + Money.fmt(Json.l(r, "fee", 0)) + " を払いました" : "聞き直しは無料です", "1" };
    }

    /** 地下の勝負師は「闇市」経由でだけ聞ける(表の窓口やWebからは聞けない)。 */
    private String ugSource(String tid) {
        Tipsters.Def d = data().tipsters.get(tid);
        return d != null && d.underground ? "black" : "mc";
    }

    private KeibaNpcEntity npcOf(Session s) {
        if (s.originLevel == null || s.npc == null)
            return null;
        net.minecraft.world.entity.Entity e = s.originLevel.getEntity(s.npc);
        return e instanceof KeibaNpcEntity n ? n : null;
    }

    // ------------------------------------------------------------------ 終わり

    public boolean active(ServerPlayer p) {
        return sessions.containsKey(p.getUUID());
    }

    /** 画面が閉じられた・時間切れ・離席。カメラを自分に戻し、元の場所へ戻す。 */
    public void end(ServerPlayer p, boolean tellClient) {
        Session s = sessions.remove(p.getUUID());
        if (s == null)
            return;
        if (s.rig != null)
            s.rig.discard();
        p.setCamera(p);
        if (s.originLevel != null && s.origin != null)
            p.teleportTo(s.originLevel, s.origin.x, s.origin.y, s.origin.z, Set.of(), s.yaw, s.pitch, false);
        Net.sendCamera(p, -1, -1, 0, "");
        if (tellClient)
            ks.ui().open(p, "tipster", "|||"); // 「また来てくれ」の画面(閉じるだけ)
    }

    /** 毎秒: 時間切れ・カメラが外れた・ログアウトの掃除。 */
    public void tick(long nowMs) {
        if (sessions.isEmpty())
            return;
        for (Map.Entry<UUID, Session> e : new ArrayList<>(sessions.entrySet())) {
            ServerPlayer p = ks.server().getPlayerList().getPlayer(e.getKey());
            Session s = e.getValue();
            if (p == null) {
                if (s.rig != null)
                    s.rig.discard();
                sessions.remove(e.getKey());
                continue;
            }
            if (p.getCamera() != s.rig || s.rig == null || s.rig.isRemoved()) { // Shift などでカメラが外れた
                end(p, true);
                continue;
            }
            if (nowMs > s.until)
                end(p, true);
        }
    }

    public void shutdown() {
        for (Session s : sessions.values())
            if (s.rig != null)
                s.rig.discard();
        sessions.clear();
    }
}
