package com.keiba.mc.server;

import com.keiba.core.Exchange;
import com.keiba.core.Money;
import com.keiba.core.ExchangePlan;
import com.keiba.mc.KeibaConfig;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.entity.KeibaNpcEntity.Role;
import com.keiba.mc.entity.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * 換金所の「舞台」と窓口。建った換金所に両替商NPCを出し、NPC に触るとその人の持ち物のエメラルド・金・ダイヤモンドをまとめて換金する。
 * しゃがんで触ると、今日のレートと自分の上限だけを表示する。
 * 計算・上限・入金はコア(Exchange)。ここは持ち物の読み取りと回収だけ。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。
 */
public final class ExchangeService {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private final KeibaServer ks;
    private long nextAt = 0;

    public ExchangeService(KeibaServer ks) {
        this.ks = ks;
    }

    private ServerLevel levelOf(String dim) {
        try {
            return ks.server().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static String key(String shopId) {
        return "exch:" + shopId + ":teller";
    }

    /** 毎tick(KeibaServer から)。2秒ごとに、近くにプレイヤーがいる換金所へ両替商を出す。 */
    public void tick(long now) {
        if (ks.trade() == null || now < nextAt)
            return;
        nextAt = now + 2_000L;
        for (Exchange.Shop s : ks.trade().exchange.shops()) {
            try {
                if (!s.placed || !s.built)
                    continue;
                ServerLevel lv = levelOf(s.dim);
                int[] t = ExchangePlan.spotWorld(s.x, s.y, s.z, s.rot, "teller");
                if (lv == null || t == null)
                    continue;
                Vec3 at = new Vec3(t[0] + 0.5, t[1], t[2] + 0.5);
                if (!playerNear(lv, at))
                    continue;
                ensureNpc(lv, at, key(s.id), s.name, ExchangePlan.yawToGate(s.rot));
            } catch (Throwable e) {
                LOG.error("[keiba] 換金所の舞台でエラー: " + s.id, e);
            }
        }
    }

    private boolean playerNear(ServerLevel lv, Vec3 p) {
        double r = KeibaConfig.SALE_NPC_RANGE.get();
        for (ServerPlayer sp : lv.players()) {
            double dx = sp.getX() - p.x, dz = sp.getZ() - p.z;
            if (dx * dx + dz * dz <= r * r)
                return true;
        }
        return false;
    }

    private void ensureNpc(ServerLevel lv, Vec3 at, String key, String name, float yaw) {
        if (!lv.isLoaded(BlockPos.containing(at.x, at.y, at.z)))
            return;
        List<KeibaNpcEntity> l = lv.getEntitiesOfClass(KeibaNpcEntity.class, new AABB(at, at).inflate(100),
                n -> key.equals(n.getStaffKey()));
        if (!l.isEmpty()) {
            for (int i = 1; i < l.size(); i++)
                l.get(i).discard();
            return;
        }
        KeibaNpcEntity n = ModEntities.NPC.get().create(lv,
                net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (n == null)
            return;
        n.setPos(at.x, at.y, at.z);
        n.setYRot(yaw);
        n.setYHeadRot(yaw);
        n.setRole(Role.EXCHANGER);
        n.setDisplayName(name + "の両替商");
        n.setStaffKey(key);
        n.setSpectator(true); // 保存しない・遠くなら消える
        n.setIdleWander(false);
        n.setHome(BlockPos.containing(at.x, at.y, at.z), 2);
        lv.addFreshEntity(n);
    }

    /** NPC に触ったとき。sneaking=true ならレートの表示だけ。 */
    public void interact(ServerPlayer sp, boolean sneaking) {
        if (ks.trade() == null)
            return;
        long now = ks.now();
        String uuid = sp.getStringUUID(), name = sp.getGameProfile().name();
        synchronized (ks.ranchLock()) {
            Exchange ex = ks.trade().exchange;
            if (!Exchange.enabled()) {
                say(sp, "§e換金所は今お休みです");
                return;
            }
            Map<String, Integer> have = count(sp.getInventory());
            if (sneaking || have.isEmpty()) {
                showRates(sp, ex, uuid, now, have.isEmpty() && !sneaking);
                return;
            }
            Exchange.Plan p = ex.plan(uuid, have, now);
            if (!p.ok) {
                say(sp, "§e" + p.message);
                return;
            }
            if (!take(sp.getInventory(), p.accepted)) {
                say(sp, "§c持ち物の回収に失敗しました。もう一度話しかけてください");
                return;
            }
            long paid = ex.commit(uuid, name, p, now);
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, Integer> e : p.accepted.entrySet())
                sb.append(Exchange.label(e.getKey())).append('×').append(e.getValue()).append(' ');
            say(sp, "§6[換金所] §f" + sb.toString().trim() + " を換金して §e" + Money.fmt(paid) + " §fを受け取りました(手数料 "
                    + Money.fmt(p.fee) + ")");
            if (p.limited)
                say(sp, "§7今日の換金の上限に達したため、残りは手元に残っています");
            sp.containerMenu.broadcastChanges();
        }
    }

    private void showRates(ServerPlayer sp, Exchange ex, String uuid, long now, boolean nothing) {
        Map<String, Object> v = ex.view(uuid, now);
        StringBuilder sb = new StringBuilder("§6[換金所] §f今日のレート(あなた): ");
        for (Object o : (List<?>) v.get("rates")) {
            Map<?, ?> r = (Map<?, ?>) o;
            sb.append(r.get("label")).append(' ').append(r.get("yours")).append("G  ");
        }
        say(sp, sb.toString().trim());
        long rem = ((Number) v.get("remaining")).longValue();
        say(sp, "§7手数料 " + v.get("feePct") + "% ・ 今日あと " + (rem < 0 ? "無制限" : rem + "G") + " ・ 会員ランク " + v.get("rank")
                + "(+" + v.get("bonusPct") + "%)");
        if (nothing)
            say(sp, "§7換金できるもの(エメラルド・金・ダイヤモンド)を持っていません");
    }

    private static void say(ServerPlayer sp, String s) {
        sp.sendSystemMessage(Component.literal(s));
    }

    private static String idOf(ItemStack st) {
        return BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
    }

    static Map<String, Integer> count(Inventory inv) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty())
                continue;
            String id = idOf(st);
            if (Exchange.accepts(id))
                m.merge(id, st.getCount(), Integer::sum);
        }
        return m;
    }

    /** accepted の個数ぶん持ち物から取り除く。足りなければ何も取らずに false。 */
    static boolean take(Inventory inv, Map<String, Integer> accepted) {
        Map<String, Integer> have = count(inv);
        for (Map.Entry<String, Integer> e : accepted.entrySet())
            if (have.getOrDefault(e.getKey(), 0) < e.getValue())
                return false;
        for (Map.Entry<String, Integer> e : accepted.entrySet()) {
            int left = e.getValue();
            for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
                ItemStack st = inv.getItem(i);
                if (st.isEmpty() || !idOf(st).equals(e.getKey()))
                    continue;
                int n = Math.min(left, st.getCount());
                st.shrink(n);
                left -= n;
            }
        }
        return true;
    }
}
