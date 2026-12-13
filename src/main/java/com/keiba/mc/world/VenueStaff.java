package com.keiba.mc.world;

import com.keiba.core.Venue;
import com.keiba.mc.KeibaConfig;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.entity.KeibaNpcEntity.Role;
import com.keiba.mc.entity.ModEntities;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * 競馬場の常駐スタッフ(受付・馬券売り場の店員・厩舎員・調教師・場内係員)。
 * 各スタッフに識別子("<競馬場ID>:<場所>")を付けて保存し、いなくなっていたら(コマンドで消された・バグで消えた等)定期的に補充する。
 * 持ち場の周り数ブロックから離れないようにし(setHome)、無敵で、保存される。位置は建設時に Venue.spots の "npc_*"
 * へ記録される。
 * 以前のバージョンで建てた競馬場(npc_* が無い)は、terminal/stable/paddock の位置から最低限のスタッフを置く。
 * UNVERIFIED: コンパイル・実機確認はこの環境では未実施。
 */
public final class VenueStaff {
    private static final class Slot {
        final String spot;
        final Role role;
        final boolean wander;

        Slot(String spot, Role role, boolean wander) {
            this.spot = spot;
            this.role = role;
            this.wander = wander;
        }
    }

    private static final Slot[] SLOTS = {
            new Slot("npc_reception1", Role.RECEPTION, false), new Slot("npc_reception2", Role.RECEPTION, false),
            new Slot("npc_clerk1", Role.CLERK, false), new Slot("npc_clerk2", Role.CLERK, false),
            new Slot("npc_attendant", Role.ATTENDANT, true), new Slot("npc_trainer", Role.TRAINER, true),
            new Slot("npc_stable1", Role.STABLEHAND, true), new Slot("npc_stable2", Role.STABLEHAND, true),
            new Slot("npc_tipster1", Role.TIPSTER, false), new Slot("npc_tipster2", Role.TIPSTER, false),
            new Slot("npc_tipster3", Role.TIPSTER, false), new Slot("npc_tipster4", Role.TIPSTER, false),
            new Slot("npc_tipster5", Role.TIPSTER, false), new Slot("npc_tipster6", Role.TIPSTER, false),
            new Slot("npc_tipster7", Role.TIPSTER, false), new Slot("npc_tipster8", Role.TIPSTER, false),
            // 裏パスポートを売る、見た目の少し違う観客(券売機のそば)と、地下の怪しい部屋の住人(名札は出さない)
            new Slot("npc_odd", Role.SPECTATOR, false),
            // カスタム競馬場の、レース開催の受付(右クリックでカスタムレースの画面)
            new Slot("npc_host", Role.RECEPTION, false),
            new Slot("ug_shop", Role.EXCHANGER, false),
            new Slot("ug_tip1", Role.TIPSTER, false), new Slot("ug_tip2", Role.TIPSTER, false), new Slot("ug_tip3", Role.TIPSTER, false),
    };

    private static boolean underground(Slot s) {
        return s.spot.startsWith("ug_");
    }

    /** 常駐スタッフの識別子。地下の住人は "blk:<競馬場ID>:<shop|tipN>"、そのほかは "<競馬場ID>:<場所>"。 */
    private static String keyOf(Venue v, Slot s) {
        return underground(s) ? "blk:" + v.id + ":" + s.spot.substring(3) : v.id + ":" + s.spot;
    }

    private static int ugTipIndex(String spot) {
        return spot.startsWith("ug_tip") ? Integer.parseInt(spot.substring("ug_tip".length())) : 0;
    }

    /** 勝負師の部屋番号(1〜)。それ以外は 0。 */
    public static int tipsterIndex(String spot) {
        return spot.startsWith("npc_tipster") ? Integer.parseInt(spot.substring("npc_tipster".length())) : 0;
    }

    private final KeibaServer ks;

    public VenueStaff(KeibaServer ks) {
        this.ks = ks;
    }

    /** 定期処理(数秒おき)。 */
    public void tick() {
        if (!KeibaConfig.STAFF_ENABLED.get())
            return;
        for (Venue v : ks.data().venues.values()) {
            if (v.origin == null || v.spots.isEmpty())
                continue; // まだ建てていない
            try {
                ensure(v);
            } catch (RuntimeException e) {
                /* 次の周期で再試行 */ }
        }
    }

    /** この競馬場のスタッフが揃っているか確認して、足りなければ置く。読み込まれていないチャンクは触らない。 */
    public void ensure(Venue v) {
        if (!KeibaConfig.STAFF_ENABLED.get())
            return;
        ServerLevel lv = ks.levelOf(v);
        for (Slot s : SLOTS) {
            BlockPos pos = posOf(v, s);
            if (pos == null || !lv.isLoaded(pos))
                continue;
            String key = keyOf(v, s);
            AABB box = new AABB(pos).inflate(40);
            List<KeibaNpcEntity> found = lv.getEntitiesOfClass(KeibaNpcEntity.class, box,
                    n -> key.equals(n.getStaffKey()));
            com.keiba.core.Tipsters.Def tdef = null;
            int ti = tipsterIndex(s.spot), ui = ugTipIndex(s.spot);
            if (ui > 0) { // 地下の勝負師: 営業中の地下の人を順に部屋へ
                java.util.List<com.keiba.core.Tipsters.Def> ug = ks.data().tipsters.undergroundActive();
                tdef = ui <= ug.size() ? ug.get(ui - 1) : null;
                if (tdef == null || com.keiba.core.TradeSettings.i("tip.enabled") != 1 || !com.keiba.core.SpecialItems.enabled()) {
                    for (KeibaNpcEntity f : found)
                        f.discard();
                    continue;
                }
            }
            if (s.spot.equals("ug_shop") && !com.keiba.core.SpecialItems.enabled()) {
                for (KeibaNpcEntity f : found)
                    f.discard();
                continue;
            }
            if (ti > 0) { // 勝負師: 営業中の人を order の順に部屋へ割り当てる(人数より後ろの部屋は空き部屋)
                java.util.List<com.keiba.core.Tipsters.Def> act = ks.data().tipsters.active();
                tdef = ti <= act.size() ? act.get(ti - 1) : null;
                if (tdef == null || com.keiba.core.TradeSettings.i("tip.enabled") != 1) {
                    for (KeibaNpcEntity f : found)
                        f.discard();
                    continue;
                }
            }
            if (found.isEmpty()) {
                // 以前のバージョンで置いた(識別子の無い)同じ役のNPCが近くにいれば、それをスタッフとして引き継ぐ
                List<KeibaNpcEntity> legacy = lv.getEntitiesOfClass(KeibaNpcEntity.class, new AABB(pos).inflate(14),
                        n -> n.getStaffKey().isEmpty() && !n.isSpectator() && n.getRole() == s.role
                                && n.getVehicle() == null);
                KeibaNpcEntity n = legacy.isEmpty() ? spawn(lv, pos, s) : legacy.get(0);
                n.setStaffKey(key);
                n.setHome(pos, 4);
                n.setIdleWander(s.wander);
                if (tdef != null)
                    dress(n, tdef);
                styleSpecial(n, s);
                continue;
            }
            for (int i = 1; i < found.size(); i++)
                found.get(i).discard(); // 重複は片付ける
            KeibaNpcEntity n = found.get(0);
            n.setHome(pos, 4);
            if (tdef != null)
                dress(n, tdef);
            styleSpecial(n, s);
            if (n.distanceToSqr(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5) > 24 * 24)
                n.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5); // 迷子
            else if (!s.wander && Math.abs(n.getY() - pos.getY()) > 0.3
                    && (n.getX() - pos.getX() - 0.5) * (n.getX() - pos.getX() - 0.5)
                            + (n.getZ() - pos.getZ() - 0.5) * (n.getZ() - pos.getZ() - 0.5) < 9)
                n.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5); // 床の高さがずれている(古い建物で置いたNPCが埋まる等)
        }
    }

    /** 見た目の少し違う観客(暗い服)と、地下の住人(名札なし)。 */
    private static void styleSpecial(KeibaNpcEntity n, Slot s) {
        if (underground(s)) {
            n.setNameHidden(true);
            if (s.spot.equals("ug_shop")) {
                if (n.getSilks() != 0x2B1B1B)
                    n.setSilks(0x2B1B1B);
                if (n.getCustomName() == null || !"ご用の方".equals(n.getCustomName().getString()))
                    n.setDisplayName("ご用の方");
            }
        } else if (s.spot.equals("npc_odd") && n.getSilks() != 0x23232E) {
            n.setSilks(0x23232E);
        } else if (s.spot.equals("npc_host")) {
            if (n.getSilks() != 0x7A3B5E)
                n.setSilks(0x7A3B5E);   // 桜色の濃い服
            if (n.getCustomName() == null || !"レース開催受付".equals(n.getCustomName().getString()))
                n.setDisplayName("レース開催受付");
        }
    }

    /** 勝負師の名前と服の色を、いまの定義に合わせる(管理画面で変えるとここで反映される)。 */
    private static void dress(KeibaNpcEntity n, com.keiba.core.Tipsters.Def d) {
        int rgb = 0xC8A24A;
        try {
            rgb = Integer.parseInt(d.color.substring(1), 16);
        } catch (RuntimeException e) {
            /* 既定色 */
        }
        if (n.getSilks() != (rgb & 0xFFFFFF))
            n.setSilks(rgb);
        if (n.getCustomName() == null || !d.name.equals(n.getCustomName().getString()))
            n.setDisplayName(d.name);
    }

    private static BlockPos posOf(Venue v, Slot s) {
        int[] p = v.spots.get(s.spot);
        if (p != null && p.length >= 3)
            return new BlockPos(p[0], p[1], p[2]);
        // 旧バージョンの競馬場: 最低限の位置から
        int[] t = v.spots.get("terminal"), st = v.spots.get("stable"), pd = v.spots.get("paddock");
        switch (s.spot) {
            case "npc_reception1":
            case "npc_attendant":
                return t == null ? null : new BlockPos(t[0], t[1], t[2]);
            case "npc_stable1":
                return st == null ? null : new BlockPos(st[0] + 4, st[1], st[2] + 2);
            case "npc_trainer":
                return pd == null ? null : new BlockPos(pd[0], pd[1], pd[2]);
            default:
                return null;
        }
    }

    /** 足もとのブロックが(絨毯より高い)固いブロックで埋まっていたら、空いている高さまで上げる(最大2ブロック)。 */
    static double standY(ServerLevel lv, BlockPos p) {
        int y = p.getY();
        for (int i = 0; i < 2; i++) {
            BlockPos q = new BlockPos(p.getX(), y, p.getZ());
            net.minecraft.world.phys.shapes.VoxelShape sh = lv.getBlockState(q).getCollisionShape(lv, q);
            if (sh.isEmpty() || sh.max(net.minecraft.core.Direction.Axis.Y) <= 0.5)
                break;
            y++;
        }
        return y;
    }

    private static KeibaNpcEntity spawn(ServerLevel lv, BlockPos p, Slot s) {
        KeibaNpcEntity n = ModEntities.NPC.get().create(lv, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        n.setPos(p.getX() + 0.5, standY(lv, p), p.getZ() + 0.5);
        n.setYRot(0f);
        n.setXRot(0f);
        n.setRole(s.role);
        lv.addFreshEntity(n);
        return n;
    }
}
