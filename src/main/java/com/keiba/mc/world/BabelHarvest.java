package com.keiba.mc.world;

import com.keiba.core.BabelPlan;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;

import java.util.*;

/**
 * 退去・引っ越しのときの荷物集め。部屋の中の「初期配置と違うもの」(自分で置いたブロック・外した初期の家具は戻すので数えない)と、
 * 部屋の中のすべての入れ物(チェスト・樽など)の中身・落ちているアイテムを集めて、チェストに詰める。
 * 置いたブロックはアイテムの形(1個)で集まる。入れ物の中身は、初期配置と同じ入れ物でも、すべて集める。
 * UNVERIFIED: 26.4 の実機で未確認(構文のみ検査)。
 */
public final class BabelHarvest {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private BabelHarvest() { }

    /** 集めた荷物。 */
    static final class Haul {
        final List<ItemStack> stacks = new ArrayList<>();
        private final Map<Item, Integer> blocks = new LinkedHashMap<>();
        long items;

        void addBlock(Item it) { blocks.merge(it, 1, Integer::sum); items++; }
        void addStack(ItemStack s) { if (s == null || s.isEmpty()) return; items += s.getCount(); stacks.add(s.copy()); }

        /** ブロックのアイテムを、スタックの大きさごとに分けて、stacks にまとめて返す。 */
        List<ItemStack> all() {
            List<ItemStack> out = new ArrayList<>(stacks);
            for (Map.Entry<Item, Integer> e : blocks.entrySet()) {
                int left = e.getValue(), max = Math.max(1, new ItemStack(e.getKey()).getMaxStackSize());
                while (left > 0) { int n = Math.min(max, left); out.add(new ItemStack(e.getKey(), n)); left -= n; }
            }
            return out;
        }
        boolean isEmpty() { return stacks.isEmpty() && blocks.isEmpty(); }
    }

    private static boolean skipHalf(BlockState s) {
        for (Property<?> p : s.getProperties()) {
            String n = p.getName(), v = String.valueOf(s.getValue(p));
            if (n.equals("half") && v.equals("upper")) return true;     // 扉・背の高い花の上半分
            if (n.equals("part") && v.equals("head")) return true;      // ベッドの頭側
        }
        return false;
    }

    /** 部屋の中を調べて荷物を集める。expected は、初期の部屋の状態(位置→ブロック。無ければ空気)。集めた入れ物の中身・落ちているアイテムは、その場で取り除く(ブロックは、このあとの初期化で消える)。 */
    static Haul collect(ServerLevel lv, BabelPlan plan, BabelPlan.Room room, Map<Long, BlockState> expected) {
        Haul h = new Haul();
        int S = plan.slabY(room.floor);
        int x0 = plan.ox + room.x0, x1 = plan.ox + room.x1, z0 = plan.oz + room.z0, z1 = plan.oz + room.z1;
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) lv.getChunk(cx, cz);
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        for (int y = S + 1; y <= S + BabelPlan.FH - 1; y++) for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            mp.set(x, y, z);
            BlockState cur = lv.getBlockState(mp);
            BlockEntity be = cur.isAir() ? null : lv.getBlockEntity(mp);
            if (be instanceof Container c) {
                for (int i = 0; i < c.getContainerSize(); i++) { ItemStack st = c.getItem(i); if (!st.isEmpty()) h.addStack(st); }
                c.clearContent();
                be.setChanged();
            }
            if (cur.isAir()) continue;
            BlockState exp = expected.get(BlockPos.asLong(x, y, z));
            if (exp != null && exp.getBlock() == cur.getBlock()) continue;   // 初期の家具(向きや開閉が違っても、同じブロックなら初期のもの)
            if (skipHalf(cur)) continue;
            Item it = cur.getBlock().asItem();
            if (it != Items.AIR) h.addBlock(it);
        }
        AABB box = new AABB(x0, S + 1, z0, x1 + 1, S + BabelPlan.FH, z1 + 1);
        for (ItemEntity e : lv.getEntitiesOfClass(ItemEntity.class, box)) { h.addStack(e.getItem()); e.discard(); }
        return h;
    }

    /** 部屋の中で、チェストを置ける空きマス(足元が床で、2マスぶん空いている)を、真ん中に近い順に n 個。となりあわない(2連チェストにならない)ように選ぶ。 */
    static List<BlockPos> spotsNearCenter(ServerLevel lv, BabelPlan plan, BabelPlan.Room room, int n) {
        int S = plan.slabY(room.floor);
        int cx = plan.ox + (room.x0 + room.x1) / 2, cz = plan.oz + (room.z0 + room.z1) / 2;
        int x0 = plan.ox + room.x0, x1 = plan.ox + room.x1, z0 = plan.oz + room.z0, z1 = plan.oz + room.z1;
        List<BlockPos> cand = new ArrayList<>();
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) {
            mp.set(x, S + 1, z);
            if (!lv.getBlockState(mp).isAir()) continue;
            mp.set(x, S + 2, z);
            if (!lv.getBlockState(mp).isAir()) continue;
            mp.set(x, S, z);
            if (lv.getBlockState(mp).isAir()) continue;
            cand.add(new BlockPos(x, S + 1, z));
        }
        cand.sort(Comparator.comparingDouble(p -> (double) (p.getX() - cx) * (p.getX() - cx) + (double) (p.getZ() - cz) * (p.getZ() - cz)));
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : cand) {
            if (out.size() >= n) break;
            boolean adj = false;
            for (BlockPos o : out) if (Math.abs(o.getX() - p.getX()) + Math.abs(o.getZ() - p.getZ()) <= 1) { adj = true; break; }
            if (!adj) out.add(p);
        }
        return out;
    }

    /** 荷物を、チェスト(1マス1つ・27スロット)へ詰める。置けたぶんだけ詰めて、入りきらなかったものを返す。 */
    static List<ItemStack> fill(ServerLevel lv, List<BlockPos> spots, List<ItemStack> items) {
        int k = 0;
        for (BlockPos p : spots) {
            if (k >= items.size()) break;
            lv.getChunk(p.getX() >> 4, p.getZ() >> 4);
            lv.setBlock(p, Blocks.CHEST.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
            BlockEntity be = lv.getBlockEntity(p);
            if (!(be instanceof Container c)) continue;
            for (int i = 0; i < c.getContainerSize() && k < items.size(); i++) c.setItem(i, items.get(k++));
            be.setChanged();
        }
        return new ArrayList<>(items.subList(Math.min(k, items.size()), items.size()));
    }

    /** チェストを空にして消す(荷物を取り終えた・期限切れ)。 */
    public static void clearChest(ServerLevel lv, BlockPos p) {
        lv.getChunk(p.getX() >> 4, p.getZ() >> 4);
        BlockEntity be = lv.getBlockEntity(p);
        if (be instanceof Container c) c.clearContent();
        lv.setBlock(p, Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
    }

    static void dropAt(ServerLevel lv, double x, double y, double z, List<ItemStack> items) {
        for (ItemStack s : items) lv.addFreshEntity(new ItemEntity(lv, x, y, z, s));
        if (!items.isEmpty()) LOG.warn("[keiba] バベルの荷物 {} 組が入りきらず、床に落としました", items.size());
    }

    static int chestsNeeded(int stacks) { return (stacks + 26) / 27; }
}
