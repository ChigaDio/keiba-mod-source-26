package com.keiba.mc.world;

import com.keiba.core.*;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.nbt.NbtOps;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.*;

/**
 * 牧場の建築。RanchSites の「待ちの注文」(建設・改築・引っ越し・取り壊し)を1件ずつ処理する。
 *
 * 流れ: 準備(チャンク読み込み・地面の高さ・水の上でないか) → 整地(芝・土・上の空間を空に) → 設計図を置く → チェストの中身を移す
 * → (引っ越しなら)旧い牧場を取り壊す → 完成を報告(馬の移動・通知)。
 * 改築・引っ越しで家のチェストの中身が消えないよう、先に取り出して新しいチェストへ入れる。取り出した中身は保存しておき、
 * 工事の途中でサーバーが止まっても、次の起動で新しいチェストに戻す。
 * ブロックはイベントを通さずに置くので Protection には止められない。1tickに使う時間は予算で区切る。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。ItemStack
 * の保存・読み込み(save/parse)の
 * シグネチャ、Heightmap の種類、BlockState のプロパティ名は実機のビルドで確認が必要。
 */
public final class RanchBuilder {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final long BUDGET_NS = 9_000_000L;

    private final KeibaServer ks;
    private Job job;
    private long lastPoll = 0;

    public RanchBuilder(KeibaServer ks) {
        this.ks = ks;
    }

    public boolean busy() {
        return job != null;
    }

    // ------------------------------------------------------------------ 進行

    /** 毎tick。注文を探して1件ずつ進める。 */
    public void tick(long now) {
        try {
            if (job == null) {
                if (now - lastPoll < 1000)
                    return;
                lastPoll = now;
                RanchSites rs = ks.sites();
                List<RanchSite> list = rs.pending();
                if (list.isEmpty())
                    return;
                job = new Job(list.get(0));
            }
            if (job.step(System.nanoTime() + BUDGET_NS, now))
                job = null;
        } catch (Throwable t) {
            LOG.error("[keiba] 牧場の工事でエラー", t);
            if (job != null) {
                try {
                    ks.sites().fail(job.uuid, "工事中にエラーが起きました: " + t.getClass().getSimpleName(), now);
                } catch (Throwable ignored) {
                }
                job.site = null;
            }
            job = null;
        }
    }

    /** 起動時: 工事の途中で止まったときに残った「取り出し済みのアイテム」を新しいチェストへ戻す。 */
    public void recover() {
        try {
            for (RanchSite s : ks.sites().all()) {
                if (!s.built() || !s.placed())
                    continue;
                Map<String, Object> m = ks.store().getMap(Store.NS_META, "ranchitems:" + s.ownerUuid);
                if (m == null)
                    continue;
                ServerLevel lv = levelOf(s.dim);
                if (lv == null)
                    continue;
                List<ItemStack> items = readItems(lv, Json.list(m, "items"));
                int left = restoreItems(lv, s, s.level, items);
                ks.store().delete(Store.NS_META, "ranchitems:" + s.ownerUuid);
                LOG.info("[keiba] 牧場(" + s.ownerName + ")のチェストの中身を戻しました。入りきらなかった " + left + " 個は家の前に落としました");
            }
        } catch (Throwable t) {
            LOG.error("[keiba] 牧場アイテムの復旧に失敗", t);
        }
    }

    // ------------------------------------------------------------------ 注文1件

    private final class Job {
        final String uuid;
        final String kind;
        RanchSite site; // 工事中の牧場(新しい場所・新しいレベル)
        ServerLevel level;
        int lv, ground;
        RanchBlueprint.Plan plan;
        int phase = 0;
        // 整地
        int[] box; // 新しい敷地(余白つき) x0,z0,x1,z1
        int cx, cz;
        // 置く
        List<Object[]> placing; // {BlockPos, BlockState}
        int placeIdx;
        List<ItemStack> carried = new ArrayList<>();
        // 旧い牧場(改築: 同じ場所の古いレベル / 引っ越し: 前の場所)
        ServerLevel oldLevel;
        int oldX, oldY, oldZ, oldRot, oldLevelNo;
        boolean hasOld;
        int[] oldBox;
        int ox, oz;

        Job(RanchSite s) {
            this.site = s;
            this.uuid = s.ownerUuid;
            this.kind = s.state;
        }

        /** true なら終了。 */
        boolean step(long deadline, long now) {
            if (site == null)
                return true;
            switch (phase) {
                case 0:
                    return prepare(now);
                case 1:
                    if (clearNew(deadline)) {
                        phase = 2;
                        buildList();
                    }
                    return false;
                case 2:
                    if (place(deadline)) {
                        phase = 25;
                        fenceIdx = 0;
                    }
                    return false;
                case 25:
                    if (connect(deadline))
                        phase = 26;
                    return false;
                case 26:
                    if (tidyWater(deadline))
                        phase = 3;
                    return false;
                case 3:
                    finishNew(now);
                    phase = 4;
                    return false;
                case 4:
                    if (RanchSite.P_MOVE.equals(kind) || RanchSite.P_DEMOLISH.equals(kind)) {
                        if (clearOld(deadline))
                            phase = 5;
                        return false;
                    }
                    phase = 5;
                    return false;
                default:
                    complete(now);
                    return true;
            }
        }

        private boolean prepare(long now) {
            RanchSites rs = ks.sites();
            if (RanchSite.P_DEMOLISH.equals(kind)) {
                level = levelOf(site.dim);
                if (level == null || !site.placed()) {
                    rs.complete(uuid, site.y, now);
                    site = null;
                    return true;
                }
                hasOld = true;
                oldLevel = level;
                oldX = site.x;
                oldY = site.y;
                oldZ = site.z;
                oldRot = site.rot;
                oldLevelNo = site.appearance();
                loadChunks(oldLevel, RanchSite.bounds(oldLevelNo, oldX, oldZ, oldRot, 1));
                carried.addAll(takeItems(oldLevel, oldPlanSpots(), oldX, oldY, oldZ, oldRot));
                saveCarried();
                oldBox = RanchSite.bounds(oldLevelNo, oldX, oldZ, oldRot, 1);
                phase = 4;
                return false;
            }
            level = levelOf(site.dim);
            if (level == null) {
                fail("そのディメンションがありません: " + site.dim, now);
                return true;
            }
            // 建物の設計図のレベル: 改築で「土地だけ広げる」なら、いまの見た目のまま。それ以外は目標のレベル
            lv = RanchSite.P_UPGRADE.equals(kind) ? (site.expandOnly ? site.appearance() : site.targetLevel) : site.appearance();
            int landLv = RanchSite.P_UPGRADE.equals(kind) ? site.targetLevel : Math.max(lv, site.level); // 整地・芝を張る土地の広さ
            plan = RanchBlueprint.build(lv);
            cx = site.x;
            cz = site.z;
            box = RanchSite.bounds(landLv, cx, cz, site.rot, 1);
            loadChunks(level, box);
            if (!site.placed() || RanchSite.P_MOVE.equals(kind) && site.y == Integer.MIN_VALUE) {
                int[] safe = findSafeGround(level, cx, cz, lv, site.rot, site.dim, uuid);
                if (safe == null) {
                    fail("安全に建てられる地形が見つかりませんでした。別の場所を試してください", now);
                    return true;
                }
                cx = safe[0];
                cz = safe[1];
                ks.sites().setLocation(uuid, cx, safe[2], cz);
                com.keiba.mc.world.Protection.invalidate();
                site.x = cx;
                site.z = cz;
                site.y = safe[2];
                box = RanchSite.bounds(landLv, cx, cz, site.rot, 1);
                loadChunks(level, box);
            }
            ground = site.y;
            // 前の工事の途中で止まったとき保存してあった中身を、先に取り込む(失わないように)
            Map<String, Object> saved = ks.store().getMap(Store.NS_META, "ranchitems:" + uuid);
            if (saved != null)
                carried.addAll(readItems(level, Json.list(saved, "items")));
            int minY = level.getMinY(), maxY = level.getMaxY();
            if (ground - 4 < minY || ground + plan.height + 6 > maxY) {
                fail("高さが足りない場所です", now);
                return true;
            }
            if (RanchSite.P_UPGRADE.equals(kind)) {
                // 同じ場所で建て直す: 古い家のチェストの中身を先に取り出す(保存してから)
                hasOld = true;
                oldLevel = level;
                oldX = site.x;
                oldY = site.y;
                oldZ = site.z;
                oldRot = site.rot;
                oldLevelNo = site.appearance();
                carried.addAll(takeItems(oldLevel, oldPlanSpots(), oldX, oldY, oldZ, oldRot));
                saveCarried();
            } else if (RanchSite.P_MOVE.equals(kind) && site.hasPrev) {
                hasOld = true;
                oldLevel = levelOf(site.prevDim);
                oldX = site.prevX;
                oldY = site.prevY;
                oldZ = site.prevZ;
                oldRot = site.prevRot;
                oldLevelNo = site.prevLevel;
                if (oldLevel != null)
                    loadChunks(oldLevel, RanchSite.bounds(oldLevelNo, oldX, oldZ, oldRot, 1));
                oldBox = RanchSite.bounds(oldLevelNo, oldX, oldZ, oldRot, 1);
            }
            colX = box[0];
            colZ = box[1];
            phase = 1;
            return false;
        }

        private List<int[]> oldPlanSpots() {
            return RanchBlueprint.build(oldLevelNo).spots("storage");
        }

        private void fail(String why, long now) {
            ks.sites().fail(uuid, why, now);
            tell(uuid, "§c[牧場] 工事ができませんでした: " + why + "(費用は返しました)", "牧場の工事ができませんでした: " + why);
            site = null;
        }

        // ---- 整地: 列ごとに「芝・土・上の空間」を作る
        int colX, colZ;
        boolean oldStarted;

        private boolean clearNew(long deadline) {
            int H = plan.height + 4;
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            while (colX <= box[2]) {
                while (colZ <= box[3]) {
                    clearColumn(mp, colX, colZ, H);
                    colZ++;
                    if (System.nanoTime() > deadline)
                        return false;
                }
                colZ = box[1];
                colX++;
            }
            return true;
        }

        private void clearColumn(BlockPos.MutableBlockPos mp, int x, int z, int H) {
            // 空白は土を積む。既存ブロックは土へ変換する。敷地外へは盛らない。
            BlockPos surface = mp.set(x, ground, z);

            // 基準地面より上にあるブロックは削って空にする。
            for (int y = ground + 1; y <= ground + H; y++) {
                mp.set(x, y, z);
                if (!level.getBlockState(mp).isAir())
                    set(level, mp, Blocks.AIR.defaultBlockState());
            }

            // 基準地面より下へ土を埋める。空白は土を置き、既存ブロックは土へ変換する。
            for (int y = ground - 1, n = 0; n < 24 && y > level.getMinY(); y--, n++) {
                mp.set(x, y, z);
                BlockState s = level.getBlockState(mp);
                if (!s.isAir() && s.getFluidState().isEmpty()
                        && s.getBlock() != Blocks.DIRT && s.getBlock() != Blocks.GRASS_BLOCK)
                    set(level, mp, Blocks.DIRT.defaultBlockState());
                else
                    set(level, mp, Blocks.DIRT.defaultBlockState());
            }

            // さらに下が空洞(崖・洞窟・水中・溶岩)なら、最初の固い地面にぶつかるまで土で埋める(下が空白のまま浮かないように)
            for (int y = ground - 25, n = 0; n < 250 && y > level.getMinY(); y--, n++) {
                mp.set(x, y, z);
                BlockState s = level.getBlockState(mp);
                boolean solid = !s.isAir() && s.getFluidState().isEmpty() && !s.canBeReplaced();
                if (solid)
                    break;
                set(level, mp, Blocks.DIRT.defaultBlockState());
            }

            set(level, surface, Blocks.GRASS_BLOCK.defaultBlockState());
            set(level, mp.set(x, ground - 1, z), Blocks.DIRT.defaultBlockState());
            set(level, mp.set(x, ground - 2, z), Blocks.DIRT.defaultBlockState());
        }

        // ---- 設計図を置く(同じ位置は後のセルが勝つ)
        private void buildList() {
            Map<Long, Object[]> byPos = new LinkedHashMap<>();
            for (RanchBlueprint.Cell c : plan.cells) {
                int[] w = site.world(c.x, c.y, c.z);
                long k = BlockPos.asLong(w[0], w[1], w[2]);
                byPos.remove(k);
                byPos.put(k, new Object[] { new BlockPos(w[0], w[1], w[2]), c });
            }
            placing = new ArrayList<>(byPos.size());
            for (Object[] o : byPos.values()) {
                BlockPos p = (BlockPos) o[0];
                RanchBlueprint.Cell c = (RanchBlueprint.Cell) o[1];
                BlockState s = stateOf(c, lv, site.rot);
                placing.add(new Object[] { p, s });
            }
            placeIdx = 0;
        }

        int fenceIdx;

        // ---- 仕上げの水の掃除: 設計図に無い水(元の池・まわりから流れ込んだ水・古い水)を、敷地の中から取り除く
        int tx, tz;
        boolean tidyStarted;
        Set<Long> waterPlan;

        private boolean tidyWater(long deadline) {
            if (!tidyStarted) {
                tidyStarted = true;
                waterPlan = new HashSet<>();
                for (Object[] o : placing)
                    if (!((BlockState) o[1]).getFluidState().isEmpty())
                        waterPlan.add(((BlockPos) o[0]).asLong());
                tx = box[0];
                tz = box[1];
            }
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            while (tx <= box[2]) {
                while (tz <= box[3]) {
                    for (int y = ground; y <= ground + 4; y++) {
                        mp.set(tx, y, tz);
                        if (waterPlan.contains(mp.asLong()))
                            continue;
                        if (!level.getBlockState(mp).getFluidState().isEmpty())
                            set(level, mp, y == ground ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.AIR.defaultBlockState());
                    }
                    tz++;
                    if (System.nanoTime() > deadline)
                        return false;
                }
                tz = box[1];
                tx++;
            }
            return true;
        }

        /** 置いたあと、柵・門・屋根の階段のつながりを近くのブロックから計算し直す(置くときは隣の更新を止めているので)。 */
        private boolean connect(long deadline) {
            while (fenceIdx < placing.size()) {
                Object[] o = placing.get(fenceIdx++);
                BlockState st = (BlockState) o[1];
                Block b = st.getBlock();
                if (b instanceof FenceBlock || b instanceof StairBlock) {
                    BlockPos p = (BlockPos) o[0];
                    BlockState now = Block.updateFromNeighbourShapes(level.getBlockState(p), level, p);
                    if (now != level.getBlockState(p))
                        set(level, p, now);
                }
                if ((fenceIdx & 127) == 0 && System.nanoTime() > deadline)
                    return false;
            }
            return true;
        }

        private boolean place(long deadline) {
            while (placeIdx < placing.size()) {
                Object[] o = placing.get(placeIdx++);
                set(level, (BlockPos) o[0], (BlockState) o[1]);
                if ((placeIdx & 63) == 0 && System.nanoTime() > deadline)
                    return false;
            }
            return true;
        }

        // ---- 新しい牧場の仕上げ: 中身の移動・保護範囲・馬・通知
        private void finishNew(long now) {
            if (RanchSite.P_MOVE.equals(kind) && hasOld && oldLevel != null) {
                carried.addAll(takeItems(oldLevel, oldPlanSpots(), oldX, oldY, oldZ, oldRot));
                saveCarried();
            }
            if (RanchSite.P_BUILD.equals(kind))
                carried.addAll(starterItems());
            int left = restoreItems(level, site, lv, carried);
            ks.store().delete(Store.NS_META, "ranchitems:" + uuid);
            if (left > 0)
                tell(uuid, "§e[牧場] チェストに入りきらなかったアイテム " + left + " 個は、家の前に置きました",
                        "チェストに入りきらなかったアイテム " + left + " 個を家の前に置きました");
            carried.clear();
        }

        /** 古い牧場の跡を片づける: 建物を消して、地面を芝に戻す。 */
        private boolean clearOld(long deadline) {
            if (oldBox == null || oldLevel == null)
                return true;
            int H = RanchBlueprint.build(oldLevelNo).height + 4;
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            if (!oldStarted) {
                oldStarted = true;
                ox = oldBox[0];
                oz = oldBox[1];
            }
            while (ox <= oldBox[2]) {
                while (oz <= oldBox[3]) {
                    for (int y = oldY + 1; y <= oldY + H; y++) {
                        mp.set(ox, y, oz);
                        if (!oldLevel.getBlockState(mp).isAir())
                            set(oldLevel, mp, Blocks.AIR.defaultBlockState());
                    }
                    for (int y = oldY - 3; y <= oldY; y++) {
                        mp.set(ox, y, oz);
                        BlockState cur = oldLevel.getBlockState(mp);
                        if (y == oldY) {
                            if (!cur.is(Blocks.GRASS_BLOCK))
                                set(oldLevel, mp, Blocks.GRASS_BLOCK.defaultBlockState());
                        } else if (cur.isAir() || !cur.getFluidState().isEmpty())
                            set(oldLevel, mp, Blocks.DIRT.defaultBlockState());
                    }
                    oz++;
                    if (System.nanoTime() > deadline)
                        return false;
                }
                oz = oldBox[1];
                ox++;
            }
            if (RanchSite.P_DEMOLISH.equals(kind)) {
                BlockPos at = new BlockPos(oldX, oldY + 1, oldZ);
                for (ItemStack s : carried)
                    drop(oldLevel, at, s);
                carried.clear();
                ks.store().delete(Store.NS_META, "ranchitems:" + uuid);
            }
            return true;
        }

        private void complete(long now) {
            RanchSites rs = ks.sites();
            boolean demolish = RanchSite.P_DEMOLISH.equals(kind);
            String k = kind;
            rs.complete(uuid, ground, now);
            com.keiba.mc.world.Protection.invalidate();
            if (demolish) {
                tell(uuid, "§e[牧場] 牧場を取り壊しました", "牧場を取り壊しました");
                return;
            }
            RanchSite s = rs.get(uuid);
            if (s != null) {
                ks.life().settle(s, true);
                String msg = RanchSite.P_UPGRADE.equals(k)
                        ? "牧場が Lv" + s.level + "「" + RanchBlueprint.NAMES[s.level] + "」になりました!"
                        : RanchSite.P_MOVE.equals(k) ? "引っ越しが終わりました。馬たちも新しい牧場に移りました" : "牧場が完成しました!";
                tell(uuid, "§6[競馬] §f" + msg + " §7/keiba ranch home で牧場へ行けます", msg);
            }
        }
    }

    // ------------------------------------------------------------------ 地面・チャンク

    private ServerLevel levelOf(String dim) {
        try {
            ServerLevel lv = ks.server()
                    .getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
            return lv;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void loadChunks(ServerLevel lv, int[] box) {
        for (int cx = box[0] >> 4; cx <= box[2] >> 4; cx++)
            for (int cz = box[1] >> 4; cz <= box[3] >> 4; cz++)
                lv.getChunk(cx, cz);
    }

    /** 元の候補から安全な牧場候補を探し直す。戻り値は {x, z, y}。平坦すぎる地形だけを要求しない。 */
    private int[] findSafeGround(ServerLevel lv, int cx, int cz, int level, int rot, String dim, String ownerUuid) {
        int[] first = pickGroundCandidate(lv, cx, cz, level, rot, dim, ownerUuid);
        if (first != null)
            return first;
        for (int radius = 12; radius <= 192; radius += 12) {
            for (int dx = -radius; dx <= radius; dx += 12) {
                int dz = (dx == -radius || dx == radius) ? -radius : radius;
                int[] candidate = pickGroundCandidate(lv, cx + dx, cz + dz, level, rot, dim, ownerUuid);
                if (candidate != null)
                    return candidate;
                candidate = pickGroundCandidate(lv, cx + dx, cz - dz, level, rot, dim, ownerUuid);
                if (candidate != null)
                    return candidate;
            }
            for (int dz = -radius + 12; dz < radius; dz += 12) {
                int[] candidate = pickGroundCandidate(lv, cx - radius, cz + dz, level, rot, dim, ownerUuid);
                if (candidate != null)
                    return candidate;
                candidate = pickGroundCandidate(lv, cx + radius, cz + dz, level, rot, dim, ownerUuid);
                if (candidate != null)
                    return candidate;
            }
        }
        return null;
    }

    private int[] pickGroundCandidate(ServerLevel lv, int cx, int cz, int level, int rot, String dim,
            String ownerUuid) {
        if (!ks.sites().canPlaceNearby(dim, cx, cz, ownerUuid))
            return null;
        try {
            net.minecraft.world.level.border.WorldBorder border = lv.getWorldBorder();
            if (!border.isWithinBounds(cx - 48, cz - 48) || !border.isWithinBounds(cx + 48, cz + 48))
                return null;
        } catch (RuntimeException ignored) {
        }
        Integer ground = pickGround(lv, cx, cz);
        if (ground == null)
            return null;

        // 明示座標では、候補中心の地面を基準にして敷地外へ盛らない。
        // 9点の中央値が候補中心より高すぎる場合は候補中心の地面へ寄せる。
        int centerTop = lv.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz) - 1;
        BlockState centerState = lv.getBlockState(new BlockPos(cx, centerTop, cz));
        if (centerState.getFluidState().isEmpty()
                && !centerState.is(net.minecraft.tags.BlockTags.REPLACEABLE)
                && !centerState.is(net.minecraft.tags.BlockTags.LEAVES))
            ground = centerTop;

        return new int[] { cx, cz, ground };
    }

    /** 中心と周りの9点の地面表面の高さの中央値。半分以上が水・溶岩なら陸地候補から除外する。 */
    private static Integer pickGround(ServerLevel lv, int cx, int cz) {
        int[][] d = { { 0, 0 }, { -20, -20 }, { 20, -20 }, { -20, 20 }, { 20, 20 }, { 0, -20 }, { 0, 20 }, { -20, 0 },
                { 20, 0 } };
        List<Integer> hs = new ArrayList<>();
        int wet = 0;
        for (int[] o : d) {
            int x = cx + o[0], z = cz + o[1];
            int top = lv.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
            BlockState s = lv.getBlockState(new BlockPos(x, top, z));

            // 草花・雪・液体・木の上ではなく、下向きに固体の地面を探す。
            // ここで得る top が clearColumn と RanchBlueprint の共通地面高さになる。
            for (int n = 0; n < 40 && top > lv.getMinY() + 5; n++) {
                boolean solidGround = !s.isAir() && s.getFluidState().isEmpty()
                        && !s.is(net.minecraft.tags.BlockTags.LEAVES)
                        && !s.is(net.minecraft.tags.BlockTags.LOGS)
                        && !s.is(net.minecraft.tags.BlockTags.FLOWERS)
                        && !s.is(net.minecraft.tags.BlockTags.REPLACEABLE);
                if (solidGround)
                    break;
                top--;
                s = lv.getBlockState(new BlockPos(x, top, z));
            }

            if (!s.getFluidState().isEmpty())
                wet++;
            hs.add(top);
        }
        if (wet * 2 >= d.length)
            return null;
        Collections.sort(hs);
        return hs.get(hs.size() / 2);
    }

    private static void set(ServerLevel lv, BlockPos p, BlockState s) {
        lv.setBlock(p, s, FLAGS);
    }

    // ------------------------------------------------------------------ チェストの中身

    private static List<ItemStack> takeItems(ServerLevel lv, List<int[]> spots, int ox, int oy, int oz, int rot) {
        List<ItemStack> out = new ArrayList<>();
        for (int[] s : spots) {
            int[] w = RanchSite.world(s[0], s[1], s[2], ox, oy, oz, rot);
            BlockEntity be = lv.getBlockEntity(new BlockPos(w[0], w[1], w[2]));
            if (be instanceof Container c) {
                for (int i = 0; i < c.getContainerSize(); i++) {
                    ItemStack st = c.getItem(i);
                    if (!st.isEmpty()) {
                        out.add(st.copy());
                        c.setItem(i, ItemStack.EMPTY);
                    }
                }
                c.setChanged();
            }
        }
        return out;
    }

    /** 新しい牧場のチェストへ入れる。入りきらないものは家の前に落とす。返り値=落とした個数。 */
    private int restoreItems(ServerLevel lv, RanchSite s, int planLevel, List<ItemStack> items) {
        List<Container> boxes = new ArrayList<>();
        for (int[] sp : RanchBlueprint.build(planLevel).spots("storage")) {
            int[] w = s.world(sp[0], sp[1], sp[2]);
            BlockEntity be = lv.getBlockEntity(new BlockPos(w[0], w[1], w[2]));
            if (be instanceof Container c)
                boxes.add(c);
        }
        int dropped = 0;
        int[] door = RanchBlueprint.build(planLevel).spot1("door");
        BlockPos at = door == null ? new BlockPos(s.x, s.y + 1, s.z)
                : new BlockPos(s.world(door[0], door[1], door[2])[0], s.y + 1, s.world(door[0], door[1], door[2])[2]);
        for (ItemStack st0 : items) {
            ItemStack st = st0.copy();
            for (Container c : boxes) {
                st = insert(c, st);
                if (st.isEmpty())
                    break;
            }
            if (!st.isEmpty()) {
                dropped += st.getCount();
                drop(lv, at, st);
            }
        }
        for (Container c : boxes)
            c.setChanged();
        return dropped;
    }

    private static ItemStack insert(Container c, ItemStack st) {
        for (int i = 0; i < c.getContainerSize() && !st.isEmpty(); i++) {
            ItemStack cur = c.getItem(i);
            if (cur.isEmpty()) {
                c.setItem(i, st.copy());
                return ItemStack.EMPTY;
            }
            if (ItemStack.isSameItemSameComponents(cur, st) && cur.getCount() < cur.getMaxStackSize()) {
                int add = Math.min(st.getCount(), cur.getMaxStackSize() - cur.getCount());
                cur.grow(add);
                st.shrink(add);
            }
        }
        return st;
    }

    private static void drop(ServerLevel lv, BlockPos at, ItemStack st) {
        ItemEntity e = new ItemEntity(lv, at.getX() + 0.5, at.getY() + 0.3, at.getZ() + 0.5, st.copy());
        lv.addFreshEntity(e);
    }

    /** 建てたばかりの家のチェストに入れる支度(エサ)。 */
    private static List<ItemStack> starterItems() {
        List<ItemStack> l = new ArrayList<>();
        l.add(new ItemStack(Items.CARROT, 32));
        l.add(new ItemStack(Items.APPLE, 16));
        l.add(new ItemStack(Items.SUGAR, 8));
        return l;
    }

    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.getValue(Identifier.parse("minecraft:" + name));
    }

    // ---- 取り出した中身の保存(工事の途中で止まっても失わないように)
    private void saveCarried() {
        try {
            Job j = job;
            if (j == null || j.carried.isEmpty())
                return;
            List<Object> arr = new ArrayList<>();
            var ops = RegistryOps.create(NbtOps.INSTANCE, j.level.registryAccess());
            for (ItemStack st : j.carried)
                ItemStack.CODEC.encodeStart(ops, st).result().ifPresent(t -> arr.add(t.toString()));
            ks.store().putMap(Store.NS_META, "ranchitems:" + j.uuid, Json.map("items", arr));
        } catch (Throwable t) {
            LOG.error("[keiba] チェストの中身を保存できませんでした", t);
        }
    }

    private static List<ItemStack> readItems(ServerLevel lv, List<Object> arr) {
        List<ItemStack> l = new ArrayList<>();
        for (Object o : arr) {
            try {
                CompoundTag t = TagParser.parseCompoundFully(String.valueOf(o));
                var ops = RegistryOps.create(NbtOps.INSTANCE, lv.registryAccess());
                ItemStack.CODEC.parse(ops, t).result().ifPresent(l::add);
            } catch (Exception ignored) {
            }
        }
        return l;
    }

    // ------------------------------------------------------------------ 通知

    private void tell(String uuid, String chat, String plain) {
        long now = ks.now();
        Notices.add(ks.store(), uuid, "ranch", plain, now);
        try {
            ServerPlayer p = ks.server().getPlayerList().getPlayer(UUID.fromString(uuid));
            if (p != null)
                p.sendSystemMessage(Component.literal(chat));
        } catch (RuntimeException ignored) {
        }
    }

    // ------------------------------------------------------------------ パレット: 素材キー
    // → ブロック

    private static Direction dir(String f) {
        switch (f) {
            case "N":
                return Direction.NORTH;
            case "E":
                return Direction.EAST;
            case "W":
                return Direction.WEST;
            default:
                return Direction.SOUTH;
        }
    }

    private static final Block[] FLOWERS = { Blocks.POPPY, Blocks.DANDELION, Blocks.RED_TULIP, Blocks.WHITE_TULIP,
            Blocks.CORNFLOWER, Blocks.OXEYE_DAISY, Blocks.ALLIUM, Blocks.AZURE_BLUET };

    static BlockState stateOf(RanchBlueprint.Cell c, int lv, int rot) {
        String f = RanchBlueprint.rotateFacing(c.p, rot);
        switch (c.m) {
            case "air":
                return Blocks.AIR.defaultBlockState();
            case "path":
                return pick(lv, Blocks.DIRT_PATH, Blocks.COBBLESTONE, Blocks.STONE_BRICKS, Blocks.POLISHED_ANDESITE,
                        Blocks.SMOOTH_STONE).defaultBlockState();
            case "path_soft":
                return Blocks.DIRT_PATH.defaultBlockState();
            case "dirt_track":
                return Blocks.COARSE_DIRT.defaultBlockState();
            case "floor":
                return pick(lv, Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_PLANKS,
                        Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_PLANKS).defaultBlockState();
            case "stable_floor":
                return (lv >= 3 ? Blocks.STONE_BRICKS : Blocks.COARSE_DIRT).defaultBlockState();
            case "wall":
                return pick(lv, Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_PLANKS,
                        Blocks.SPRUCE_PLANKS).defaultBlockState();
            case "stable_wall":
                return Blocks.SPRUCE_PLANKS.defaultBlockState();
            case "wall_hi":
                return pick(lv, Blocks.BRICKS, Blocks.BRICKS, Blocks.BRICKS, Blocks.STONE_BRICKS, Blocks.CALCITE)
                        .defaultBlockState();
            case "pillar":
                return pick(lv, Blocks.OAK_LOG, Blocks.SPRUCE_LOG, Blocks.DARK_OAK_LOG, Blocks.DARK_OAK_LOG,
                        Blocks.STRIPPED_DARK_OAK_LOG).defaultBlockState();
            case "beam":
                return Blocks.DARK_OAK_PLANKS.defaultBlockState();
            case "glass":
                return Blocks.GLASS.defaultBlockState();
            case "door_lower":
            case "door_upper": {
                Block d = pick(lv, Blocks.OAK_DOOR, Blocks.SPRUCE_DOOR, Blocks.DARK_OAK_DOOR, Blocks.DARK_OAK_DOOR,
                        Blocks.DARK_OAK_DOOR);
                return d.defaultBlockState().setValue(DoorBlock.FACING, dir(f)).setValue(DoorBlock.HALF,
                        c.m.equals("door_lower") ? DoubleBlockHalf.LOWER : DoubleBlockHalf.UPPER);
            }
            case "roof_stair":
                return stairOf(lv).defaultBlockState().setValue(StairBlock.FACING, dir(f));
            case "roof_slab":
                return slabOf(lv).defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
            case "roof_block":
                return roofBlock(lv).defaultBlockState();
            case "fence":
            case "fence_post":
            case "pole":
                return fenceOf(lv).defaultBlockState();
            case "fence_gate":
                return gateOf(lv).defaultBlockState().setValue(FenceGateBlock.FACING, dir(f));
            case "lantern":
                return Blocks.LANTERN.defaultBlockState();
            case "lantern_hang":
                return Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
            case "lamp":
                return Blocks.GLOWSTONE.defaultBlockState();
            case "gold":
                return Blocks.GOLD_BLOCK.defaultBlockState();
            case "carpet":
                return Blocks.CARPET.red().defaultBlockState();
            case "bed_foot":
            case "bed_head": {
                Block b = pick(lv, block("red_bed"), block("red_bed"), block("blue_bed"), block("white_bed"),
                        block("white_bed"));
                return b.defaultBlockState().setValue(BedBlock.FACING, dir(f)).setValue(BedBlock.PART,
                        c.m.equals("bed_foot") ? BedPart.FOOT : BedPart.HEAD);
            }
            case "chest":
                return Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, dir(f));
            case "barrel":
                return Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP);
            case "desk":
                return com.keiba.mc.block.ModBlocks.RANCH_DESK.get().defaultBlockState()
                        .setValue(com.keiba.mc.block.UiBlock.FACING, dir(f));
            case "crafting":
                return Blocks.CRAFTING_TABLE.defaultBlockState();
            case "furnace":
                return Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, dir(f));
            case "bookshelf":
                return Blocks.BOOKSHELF.defaultBlockState();
            case "ladder":
                return Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, dir(f));
            case "hay":
                return Blocks.HAY_BLOCK.defaultBlockState();
            case "water":
                return Blocks.WATER.defaultBlockState();
            case "trough_edge":
                return Blocks.STONE_BRICKS.defaultBlockState();
            case "sand":
                return Blocks.SAND.defaultBlockState();
            case "stone":
                return (lv >= 3 ? Blocks.STONE_BRICKS : Blocks.COBBLESTONE).defaultBlockState();
            case "chimney":
                return (lv >= 3 ? Blocks.STONE_BRICKS : Blocks.COBBLESTONE).defaultBlockState();
            case "leaves":
            case "hedge":
                return Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
            case "log":
                return Blocks.OAK_LOG.defaultBlockState();
            case "flower": {
                int i = 0;
                try {
                    i = Integer.parseInt(c.p);
                } catch (NumberFormatException ignored) {
                }
                return FLOWERS[Math.floorMod(i, FLOWERS.length)].defaultBlockState();
            }
            case "wool_red":
                return Blocks.WOOL.red().defaultBlockState();
            case "wool_white":
                return Blocks.WOOL.white().defaultBlockState();
            default:
                return Blocks.AIR.defaultBlockState();
        }
    }

    private static Block pick(int lv, Block a, Block b, Block c, Block d, Block e) {
        return new Block[] { a, a, b, c, d, e }[Math.max(1, Math.min(5, lv))];
    }

    private static Block stairOf(int lv) {
        return pick(lv, Blocks.SPRUCE_STAIRS, Blocks.DARK_OAK_STAIRS, Blocks.STONE_BRICK_STAIRS,
                Blocks.DEEPSLATE_TILE_STAIRS, block("waxed_oxidized_cut_copper_stairs"));
    }

    private static Block slabOf(int lv) {
        return pick(lv, Blocks.SPRUCE_SLAB, Blocks.DARK_OAK_SLAB, Blocks.STONE_BRICK_SLAB, Blocks.DEEPSLATE_TILE_SLAB,
                block("waxed_oxidized_cut_copper_slab"));
    }

    private static Block roofBlock(int lv) {
        return pick(lv, Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_PLANKS, Blocks.STONE_BRICKS, Blocks.DEEPSLATE_TILES,
                block("waxed_oxidized_cut_copper"));
    }

    private static Block fenceOf(int lv) {
        return pick(lv, Blocks.OAK_FENCE, Blocks.SPRUCE_FENCE, Blocks.DARK_OAK_FENCE, Blocks.DARK_OAK_FENCE,
                Blocks.DARK_OAK_FENCE);
    }

    private static Block gateOf(int lv) {
        return pick(lv, Blocks.OAK_FENCE_GATE, Blocks.SPRUCE_FENCE_GATE, Blocks.DARK_OAK_FENCE_GATE,
                Blocks.DARK_OAK_FENCE_GATE, Blocks.DARK_OAK_FENCE_GATE);
    }
}
