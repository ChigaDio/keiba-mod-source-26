package com.keiba.mc.world;

import com.keiba.core.*;
import com.keiba.mc.KeibaConfig;
import com.keiba.mc.entity.KeibaNpcEntity;
import com.keiba.mc.entity.RaceHorseEntity;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.EntityStruckByLightningEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 競馬場・牧場・馬・NPC を壊されないようにする。
 * - 競馬場:
 * コース・スタンド・券売所・パドック・厩舎を含む範囲(+余白)の中では、ブロックの破壊/設置/爆発/ピストン/液体/Mobの破壊/耕地の踏み荒らしを止める。
 * - 牧場: 馬を迎えた場所(Horse.farmPos)の周り(半径はコンフィグ)も同じ。
 * - 馬とNPC: ダメージを全部無効にする(無敵はエンティティ側にも設定済み。/kill とワールド外だけは通す)。
 * - クリエイティブの管理者(権限レベルがコンフィグ以上)だけは編集できる。
 * 競馬場の建設(TrackBuilder)はイベントを通さずブロックを置くので影響されない。
 * 火事: 競馬場には木材・葉・花・羊毛もあるが、保護区域に火が現れたら次のtickで消す(延焼は火が育つ前に止まる)。落雷も保護区域では無効。
 * 最終手段としてコンフィグ disableFireSpread でワールドの火の延焼そのものを止められる。
 * - 敵Mobの自然スポーンも保護区域では止める(コンフィグ)。
 * UNVERIFIED: NeoForge 21.1 のイベント名・メソッド名はこの環境で未コンパイル。
 */
public final class Protection {
    private static final class Region {
        final String dim;
        final int x0, x1, z0, z1, y0, y1;
        final String owner; // 牧場の持ち主(競馬場・その他は空)。持ち主以外はチェストやドアを使えない

        Region(String dim, int x0, int x1, int z0, int z1, int y0, int y1) {
            this(dim, x0, x1, z0, z1, y0, y1, "");
        }

        Region(String dim, int x0, int x1, int z0, int z1, int y0, int y1, String owner) {
            this.dim = dim;
            this.x0 = x0;
            this.x1 = x1;
            this.z0 = z0;
            this.z1 = z1;
            this.y0 = y0;
            this.y1 = y1;
            this.owner = owner;
        }

        boolean has(String d, BlockPos p) {
            return dim.equals(d) && p.getX() >= x0 && p.getX() <= x1 && p.getZ() >= z0 && p.getZ() <= z1
                    && p.getY() >= y0 && p.getY() <= y1;
        }
    }

    private static volatile List<Region> regions = new ArrayList<>();
    private static volatile long builtAt = 0;
    private static volatile boolean dirty = true;
    private static final Map<UUID, Long> lastWarn = new HashMap<>();

    /** 競馬場の建設や、新しい牧場ができたときに呼ぶ(次の判定で範囲を作り直す)。 */
    public static void invalidate() {
        dirty = true;
    }

    // ------------------------------------------------------------------ 範囲

    private static List<Region> regions(KeibaServer k) {
        long now = System.currentTimeMillis();
        if (!dirty && now - builtAt < 15_000)
            return regions;
        List<Region> out = new ArrayList<>();
        try {
            int pad = KeibaConfig.PROTECT_VENUE_PADDING.get();
            for (Venue v : k.data().venues.values()) {
                if (v.origin == null || v.origin.length < 3 || v.courses.isEmpty() || v.spots.isEmpty())
                    continue; // 未建設
                Region r = venueRegion(v, pad);
                if (r != null)
                    out.add(r);
            }
            // セール会場(建物と放牧地)
            if (k.trade() != null) {
                for (SaleVenue sv : k.trade().sales.venues()) {
                    if (!sv.built || !sv.placed())
                        continue;
                    int[] b = SaleHallPlan.bounds(sv.x, sv.z, sv.facing, 3);
                    out.add(new Region(sv.dim, b[0], b[2], b[1], b[3], sv.y - 8, sv.y + SaleHallPlan.WALL_H + 12));
                }
                // 換金所
                for (Exchange.Shop xs : k.trade().exchange.shops()) {
                    if (!xs.built || !xs.placed)
                        continue;
                    int[] b = ExchangePlan.bounds(xs.x, xs.z, xs.rot, 3);
                    out.add(new Region(xs.dim, b[0], b[2], b[1], b[3], xs.y - 8, xs.y + ExchangePlan.HEIGHT + 12));
                }
                // ジョブ訓練場
                for (TrainCenter.Site ts : k.data().train.sites()) {
                    if (!ts.built)
                        continue;
                    int[] b = TrainPlan.bounds(ts.x, ts.z, ts.rot, 3);
                    out.add(new Region(ts.dim, b[0], b[2], b[1], b[3], ts.y - 8, ts.y + TrainPlan.HEIGHT + 12));
                }
                // 生産牧場(柵の中・母屋・厩舎・放牧地)
                for (CpuOwner fo : k.trade().farms.list()) {
                    FarmProfile fp = fo.farm;
                    if (!fp.built || !fp.placed)
                        continue;
                    int[] b = FarmPlan.bounds(fp.x, fp.z, fp.rot, 3);
                    out.add(new Region(fp.dim, b[0], b[2], b[1], b[3], fp.y - 8, fp.y + FarmPlan.HEIGHT + 12));
                }
            }
            // 競馬協会(バベルの塔): 工事中から守る。敷地は±46ブロック・高さ約190ブロック
            if (k.trade() != null) {
                Babel.Tower bt = k.trade().babel.tower();
                if (bt.placed && (bt.built || bt.buildRequested || bt.stage > 0)) {
                    int[] bb = bt.plan().box();
                    out.add(new Region(bt.dim, bb[0], bb[1], bb[4], bb[5], bb[2], bb[3]));
                }
            }
            // 牧場(建てた土地。工事中・引っ越し前の旧い場所も守る)
            for (RanchSite rs : k.sites().all()) {
                if (rs.dim == null || rs.dim.isEmpty())
                    continue;
                if (rs.placed()) {
                    int[] b = rs.bounds(6);
                    out.add(new Region(rs.dim, b[0], b[2], b[1], b[3], rs.y - 8, rs.y + 60, rs.ownerUuid));
                }
                if (rs.hasPrev) {
                    int[] b = RanchSite.bounds(rs.prevLevel, rs.prevX, rs.prevZ, rs.prevRot, 6);
                    out.add(new Region(rs.prevDim, b[0], b[2], b[1], b[3], rs.prevY - 8, rs.prevY + 60, rs.ownerUuid));
                }
            }
            if (KeibaConfig.PROTECT_FARMS.get()) {
                int rad = KeibaConfig.PROTECT_FARM_RADIUS.get();
                Map<String, Boolean> seen = new HashMap<>();
                for (Horse h : k.data().allHorses()) {
                    if (h.deceased || h.farmPos == null || h.farmPos.isEmpty())
                        continue;
                    String[] f = h.farmPos.split(",");
                    if (f.length < 4)
                        continue;
                    try {
                        int x = Integer.parseInt(f[1].trim()), y = Integer.parseInt(f[2].trim()),
                                z = Integer.parseInt(f[3].trim());
                        String key = f[0] + "|" + (x / 8) + "|" + (z / 8); // 近い牧場はまとめる
                        if (seen.put(key, true) != null)
                            continue;
                        out.add(new Region(f[0].trim(), x - rad, x + rad, z - rad, z + rad, y - 16, y + 48));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        } catch (RuntimeException e) {
            /* 作れなければ前回の範囲を使う */ return regions;
        }
        regions = out;
        builtAt = now;
        dirty = false;
        return out;
    }

    /** 競馬場全体を囲む範囲: コースのまわり(+余白) と、各施設(スタンド・券売所・パドック・厩舎)の周辺。 */
    private static Region venueRegion(Venue v, int pad) {
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (Map.Entry<Enums.Surface, CourseLayout> me : v.courses.entrySet()) {
            CourseLayout c = me.getValue();
            double step = Math.max(10.0, c.loopLength() / 400.0);
            for (double u = 0; u < c.loopLength(); u += step) {
                for (double lane : new double[] { 0, c.width }) {
                    double[] p = VenueGeometry.trackPoint(v, me.getKey(), u, lane);
                    minX = Math.min(minX, p[0] - pad);
                    maxX = Math.max(maxX, p[0] + pad);
                    minZ = Math.min(minZ, p[2] - pad);
                    maxZ = Math.max(maxZ, p[2] + pad);
                }
            }
        }
        int facil = 72; // スタンドの横幅・厩舎(+22,+6)・パドック(半径10)・券売所を覆う余裕
        for (int[] s : v.spots.values()) {
            if (s == null || s.length < 3)
                continue;
            minX = Math.min(minX, s[0] - facil);
            maxX = Math.max(maxX, s[0] + facil);
            minZ = Math.min(minZ, s[2] - facil);
            maxZ = Math.max(maxZ, s[2] + facil);
        }
        if (minX > maxX)
            return null;
        int by = v.origin[1];
        return new Region(v.dimension, (int) Math.floor(minX), (int) Math.ceil(maxX), (int) Math.floor(minZ),
                (int) Math.ceil(maxZ), by - 8, by + 90);
    }

    private static volatile List<Region> venueOnly = new ArrayList<>();
    private static volatile long venueOnlyAt = 0;

    /** 競馬場(まわりの余白+margin)に近いか。牧場を建てられない場所の判定に使う。 */
    public static boolean nearVenue(KeibaServer k, String dim, int x, int z, int margin) {
        long now = System.currentTimeMillis();
        if (now - venueOnlyAt > 10_000) {
            List<Region> out = new ArrayList<>();
            try {
                int pad = KeibaConfig.PROTECT_VENUE_PADDING.get();
                for (Venue v : k.data().venues.values()) {
                    if (v.origin == null || v.origin.length < 3 || v.courses.isEmpty() || v.spots.isEmpty())
                        continue;
                    Region r = venueRegion(v, pad);
                    if (r != null)
                        out.add(r);
                }
                venueOnly = out;
                venueOnlyAt = now;
            } catch (RuntimeException ignored) {
            }
        }
        for (Region r : venueOnly)
            if (r.dim.equals(dim) && x >= r.x0 - margin && x <= r.x1 + margin && z >= r.z0 - margin
                    && z <= r.z1 + margin)
                return true;
        return false;
    }

    private static String dimOf(LevelAccessor la) {
        if (la instanceof Level lv)
            return lv.dimension().identifier().toString();
        if (la instanceof ServerLevel sl)
            return sl.dimension().identifier().toString();
        return "";
    }

    /**
     * 設定(PROTECT_ENABLED)に関わらず、いつも守るもの: 訓練場の中、野生馬のスポーンブロック・訓練場の台・馬探放牧ブロック・スロット台そのもの。
     * (ほかの人やエネミーが壊せない。壊せるのはクリエイティブの管理者だけ。放牧ブロックは置いた人も壊せる)
     */
    private static boolean alwaysGuard(KeibaServer k, LevelAccessor level, BlockPos pos) {
        if (hardRegion(k, level, pos))
            return true;
        return guardedBlock(level, pos);
    }

    /** そのブロックが、いつも守るブロックか。 */
    public static boolean guardedBlock(LevelAccessor level, BlockPos pos) {
        if (level == null || level.isClientSide() || !level.hasChunkAt(pos))
            return false;
        net.minecraft.world.level.block.Block b = level.getBlockState(pos).getBlock();
        return b == com.keiba.mc.block.ModBlocks.WILD_SPAWN.get() || b == com.keiba.mc.block.ModBlocks.TRAIN_STATION.get()
                || b == com.keiba.mc.block.ModBlocks.SCOUT_PADDOCK.get() || b == com.keiba.mc.block.ModBlocks.SLOT_MACHINE.get();
    }

    /** ジョブ訓練場の敷地(設定に関わらず、いつも守る)。 */
    private static boolean hardRegion(KeibaServer k, LevelAccessor level, BlockPos pos) {
        if (k.data() == null)
            return false;
        String d = dimOf(level);
        if (k.data().bank != null) {   // 銀行(建物・地下の金庫室ごと)は、いつも守る
            for (Bank.Branch bb : k.data().bank.builtBranches()) {
                if (!bb.dim.equals(d))
                    continue;
                int[] bd = BankPlan.bounds(bb.size, bb.x, bb.z, bb.rot, 3);
                if (pos.getX() >= bd[0] && pos.getX() <= bd[2] && pos.getZ() >= bd[1] && pos.getZ() <= bd[3]
                        && pos.getY() >= bb.y - BankPlan.DEPTH_DOWN - 2 && pos.getY() <= bb.y + BankPlan.HEIGHT + 12)
                    return true;
            }
        }
        if (k.data().train == null)
            return false;
        for (TrainCenter.Site ts : k.data().train.sites()) {
            if (!ts.built || !ts.dim.equals(d))
                continue;
            int[] b = TrainPlan.bounds(ts.x, ts.z, ts.rot, 3);
            if (pos.getX() >= b[0] && pos.getX() <= b[2] && pos.getZ() >= b[1] && pos.getZ() <= b[3]
                    && pos.getY() >= ts.y - 8 && pos.getY() <= ts.y + TrainPlan.HEIGHT + 12)
                return true;
        }
        return false;
    }

    /** 置いた人の馬探放牧ブロックか(置いた人は自分のを壊せる)。 */
    private static boolean ownPaddock(Entity e, LevelAccessor level, BlockPos pos) {
        KeibaServer k = KeibaServer.get();
        if (k == null || !(e instanceof ServerPlayer sp) || level == null)
            return false;
        if (level.getBlockState(pos).getBlock() != com.keiba.mc.block.ModBlocks.SCOUT_PADDOCK.get())
            return false;
        ScoutPaddock.Rec r = k.data().paddock.at(dimOf(level), pos.getX(), pos.getY(), pos.getZ());
        return r != null && r.uuid.equals(sp.getStringUUID());
    }

    /** この位置は保護区域か。 */
    public static boolean isProtected(LevelAccessor level, BlockPos pos) {
        KeibaServer k = KeibaServer.get();
        if (k == null || level == null || level.isClientSide())
            return false;
        if (alwaysGuard(k, level, pos))
            return true;
        return softProtected(k, level, pos);
    }

    /** 設定でオン/オフできる保護区域(競馬場・牧場など)。 */
    private static boolean softProtected(KeibaServer k, LevelAccessor level, BlockPos pos) {
        if (!KeibaConfig.PROTECT_ENABLED.get())
            return false;
        String d = dimOf(level);
        for (Region r : regions(k))
            if (r.has(d, pos))
                return true;
        return false;
    }

    /** その位置を含む牧場の持ち主(いなければ空)。 */
    private static String ranchOwnerAt(LevelAccessor level, BlockPos pos) {
        KeibaServer k = KeibaServer.get();
        if (k == null || level == null || level.isClientSide())
            return "";
        String d = dimOf(level);
        for (Region r : regions(k))
            if (!r.owner.isEmpty() && r.has(d, pos))
                return r.owner;
        return "";
    }

    /** 保護区域でも編集できるプレイヤーか(クリエイティブ+権限レベル)。 */
    private static boolean canEdit(Entity e) {
        int lvl = KeibaConfig.PROTECT_BYPASS_OP_LEVEL.get();
        return lvl >= 0 && e instanceof ServerPlayer sp && sp.isCreative()
                && sp.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);
    }

    /** バベルの塔: 自分の部屋の中だけは、持ち主が編集できる(壁・ドア・床・天井は守られたまま)。 */
    private static boolean ownRoom(Entity e, BlockPos pos) {
        KeibaServer k = KeibaServer.get();
        return k != null && k.babel() != null && e instanceof ServerPlayer sp && k.babel().mayEditAt(sp, pos);
    }

    private static void warn(Entity e) {
        if (!(e instanceof ServerPlayer sp))
            return;
        long now = System.currentTimeMillis();
        Long last = lastWarn.get(sp.getUUID());
        if (last != null && now - last < 2000)
            return;
        lastWarn.put(sp.getUUID(), now);
        sp.sendSystemMessage(Component.literal("§c競馬場・牧場は壊したり、変えたりできません"));
    }

    // ------------------------------------------------------------------ ブロック

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onBreak(BreakBlockEvent e) {
        if (isProtected(e.getLevel(), e.getPos()) && !canEdit(e.getPlayer()) && !ownRoom(e.getPlayer(), e.getPos()) && !ownPaddock(e.getPlayer(), e.getLevel(), e.getPos())) {
            e.setCanceled(true);
            warn(e.getPlayer());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onPlace(BlockEvent.EntityPlaceEvent e) {
        KeibaServer k = KeibaServer.get();
        boolean prot = k != null && !e.getLevel().isClientSide() && (hardRegion(k, e.getLevel(), e.getPos()) || softProtected(k, e.getLevel(), e.getPos()));   // 置かれたブロック自身は数えない
        if (prot && !canEdit(e.getEntity()) && !ownRoom(e.getEntity(), e.getPos())) {
            e.setCanceled(true);
            warn(e.getEntity());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onFluid(BlockEvent.FluidPlaceBlockEvent e) {
        if (isProtected(e.getLevel(), e.getPos()))
            e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onTool(BlockEvent.BlockToolModificationEvent e) {
        if (isProtected(e.getLevel(), e.getPos()) && !canEdit(e.getPlayer()) && !ownRoom(e.getPlayer(), e.getPos()))
            e.setCanceled(true); // 丸太の皮むき・耕す・道にする
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onTrample(BlockEvent.FarmlandTrampleEvent e) {
        if (isProtected(e.getLevel(), e.getPos()))
            e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onPiston(PistonEvent.Pre e) {
        if (isProtected(e.getLevel(), e.getPos()) || isProtected(e.getLevel(), e.getFaceOffsetPos()))
            e.setCanceled(true);
    }

    /** 他人の牧場のチェスト・かまど・ドアなどは使えない(持ち主と管理者だけ)。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onUseOthersRanch(PlayerInteractEvent.RightClickBlock e) {
        if (!KeibaConfig.PROTECT_ENABLED.get() || canEdit(e.getEntity()))
            return;
        String owner = ranchOwnerAt(e.getLevel(), e.getPos());
        if (owner.isEmpty() || owner.equals(e.getEntity().getStringUUID()))
            return;
        net.minecraft.world.level.block.state.BlockState st = e.getLevel().getBlockState(e.getPos());
        boolean guarded = e.getLevel().getBlockEntity(e.getPos()) instanceof net.minecraft.world.Container
                || st.getBlock() instanceof net.minecraft.world.level.block.DoorBlock
                || st.getBlock() instanceof net.minecraft.world.level.block.TrapDoorBlock
                || st.getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock
                || st.getBlock() instanceof net.minecraft.world.level.block.BedBlock;
        if (guarded) {
            e.setCanceled(true);
            if (e.getEntity() instanceof ServerPlayer sp)
                sp.sendSystemMessage(Component.literal("§c他の人の牧場の家です"));
        }
    }

    /** バケツ(水・溶岩)・火打ち石・火の玉は保護区域の中では使えない。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onUse(PlayerInteractEvent.RightClickBlock e) {
        ItemStack st = e.getItemStack();
        if (st.isEmpty() || canEdit(e.getEntity()))
            return;
        boolean risky = st.getItem() instanceof BucketItem || st.is(Items.FLINT_AND_STEEL) || st.is(Items.FIRE_CHARGE);
        if (risky && (isProtected(e.getLevel(), e.getPos())
                || isProtected(e.getLevel(), e.getPos().relative(e.getFace())))) {
            e.setCanceled(true);
            warn(e.getEntity());
        }
    }

    // ------------------------------------------------------------------ 爆発・Mob

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onExplosion(ExplosionEvent.Detonate e) {
        Level lv = e.getLevel();
        e.getAffectedBlocks().removeIf(p -> isProtected(lv, p));
        if (KeibaConfig.PROTECT_HORSES.get())
            e.getAffectedEntities().removeIf(en -> en instanceof RaceHorseEntity || en instanceof KeibaNpcEntity);
    }

    /** 銀行の警備隊(敵モブ)は、アイテムも経験値も落とさない。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onGuardMobDrops(net.neoforged.neoforge.event.entity.living.LivingDropsEvent e) {
        if (com.keiba.mc.server.BankService.isGuardMob(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onGuardMobXp(net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent e) {
        if (com.keiba.mc.server.BankService.isGuardMob(e.getEntity())) e.setDroppedExperience(0);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onMobGriefing(EntityMobGriefingEvent e) {
        Entity en = e.getEntity();
        if (en != null && isProtected(en.level(), en.blockPosition()))
            e.setCanGrief(false);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingDestroy(LivingDestroyBlockEvent e) {
        if (isProtected(e.getEntity().level(), e.getPos()))
            e.setCanceled(true); // ウィザー・エンダードラゴンなど
    }

    // ------------------------------------------------------------------
    // 火・雷・Mobスポーン

    private static final class FirePos {
        final ServerLevel lv;
        final BlockPos pos;

        FirePos(ServerLevel l, BlockPos p) {
            lv = l;
            pos = p;
        }
    }

    private static final java.util.concurrent.ConcurrentLinkedQueue<FirePos> FIRES = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static int tickN = 0;

    /** 保護区域に火が現れたら記録する(UNVERIFIED: 火の延焼setBlockでもこのイベントが来るかは実機未確認)。 */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onNeighbor(BlockEvent.NeighborNotifyEvent e) {
        if (!(e.getLevel() instanceof ServerLevel sl))
            return;
        if (!(e.getState().getBlock() instanceof BaseFireBlock))
            return;
        if (isProtected(sl, e.getPos()))
            FIRES.add(new FirePos(sl, e.getPos().immutable()));
    }

    /** 毎tick: 記録した火を消す。数秒おきに延焼停止のコンフィグを反映する。 */
    public static void tick(MinecraftServer server) {
        FirePos f;
        int n = 0;
        while ((f = FIRES.poll()) != null && n++ < 200) {
            try {
                if (f.lv.getBlockState(f.pos).getBlock() instanceof BaseFireBlock)
                    f.lv.removeBlock(f.pos, false);
            } catch (RuntimeException ignored) {
            }
        }
        if (++tickN % 200 == 0 && KeibaConfig.PROTECT_FIRE_TICK_OFF.get()) {
            try {
                // 26.4: doFireTick は廃止。代わりに fire_spread_radius_around_player(既定128、0=プレイヤー周辺で延焼しない)を0にする。
                // 26.4: ゲームルールは MinecraftServer ではなく ServerLevel から取る(1.21.11 で移動)
                for (net.minecraft.server.level.ServerLevel lv : server.getAllLevels()) {
                    var rules = lv.getGameRules();
                    if (rules.get(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER) != 0)
                        rules.set(GameRules.FIRE_SPREAD_RADIUS_AROUND_PLAYER, 0, server);
                }
            } catch (RuntimeException ignored) {
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLightning(EntityStruckByLightningEvent e) {
        if (isProtected(e.getEntity().level(), e.getEntity().blockPosition()))
            e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onSpawn(FinalizeSpawnEvent e) {
        if (!KeibaConfig.PROTECT_NO_MONSTERS.get())
            return;
        if (e.getEntity().getType().getCategory() != MobCategory.MONSTER)
            return;
        EntitySpawnReason t = e.getSpawnType();
        boolean natural = t == EntitySpawnReason.NATURAL || t == EntitySpawnReason.CHUNK_GENERATION
                || t == EntitySpawnReason.PATROL || t == EntitySpawnReason.REINFORCEMENT
                || t == EntitySpawnReason.STRUCTURE;
        if (natural && isProtected(e.getLevel().getLevel(), BlockPos.containing(e.getX(), e.getY(), e.getZ())))
            e.setSpawnCancelled(true);
    }

    // ------------------------------------------------------------------ 馬・NPC

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onDamage(LivingIncomingDamageEvent e) {
        Entity victim = e.getEntity();
        // 野生馬(馬探屋が捕まえる前の馬)は、設定に関係なくダメージを受けない(管理者の /kill と奈落だけ通す)
        if (victim instanceof RaceHorseEntity wh && wh.isWild() && !e.getSource().is(DamageTypes.GENERIC_KILL) && !e.getSource().is(DamageTypes.FELL_OUT_OF_WORLD)) {
            e.setCanceled(true);
            return;
        }
        if (!KeibaConfig.PROTECT_HORSES.get())
            return;
        if (!(victim instanceof RaceHorseEntity) && !(victim instanceof KeibaNpcEntity))
            return;
        // 管理者の /kill とワールド外(奈落)だけは通す。それ以外(攻撃・落下・溶岩・窒息・爆発・雷・矢…)は全部無効
        if (e.getSource().is(DamageTypes.GENERIC_KILL) || e.getSource().is(DamageTypes.FELL_OUT_OF_WORLD))
            return;
        e.setCanceled(true);
        Entity attacker = e.getSource().getEntity();
        if (attacker instanceof Player)
            warn(attacker);
    }
}
