package com.keiba.mc.entity;

import com.keiba.mc.server.KeibaServer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** 調教師・騎手・厩務員・場内係員のNPC。無敵・永続・逃げない・攻撃しない。見た目は手続き生成のスキン。 */
public class KeibaNpcEntity extends PathfinderMob {

    /** 並び順は保存・スキンに使うので、新しい役は必ず末尾に足す。 */
    public enum Role {
        GROOM, TRAINER, JOCKEY, ATTENDANT, RECEPTION, CLERK, STABLEHAND, SPECTATOR, EXCHANGER, TIPSTER,
        /** 地下競馬のイベントの人々(UgEventDirector が一時的に置く) */
        POLICE, INSPECTOR, GANGSTER, INFORMANT, TYCOON, BROKER, ORGANIZER,
        /** 銀行の警備員(ランクで色が変わる。silks=ランク色) */
        BANK_GUARD,
        /** ギャングの手下(見た目は look の数字から自動で作る。silks=組織の色、silkCode="g<look>") */
        GANG_MEMBER,
        /** 銀行の受付(女性の行員)。話しかけると銀行の専用画面が開く */
        BANK_TELLER
    }

    public static final EntityDataAccessor<Integer> DATA_ROLE = SynchedEntityData.defineId(KeibaNpcEntity.class,
            EntityDataSerializers.INT);
    /** 騎手の勝負服(柄つき)のコード。空なら DATA_SILKS の無地。 */
    public static final EntityDataAccessor<String> DATA_SILK_CODE = SynchedEntityData.defineId(KeibaNpcEntity.class,
            EntityDataSerializers.STRING);
    public static final EntityDataAccessor<Integer> DATA_SILKS = SynchedEntityData.defineId(KeibaNpcEntity.class,
            EntityDataSerializers.INT);

    /** セリフの数(lang の message.keiba.npc.<role>.<n>、n=1..GREETING_COUNT) */
    public static final int GREETING_COUNT = 4;

    /** 常駐スタッフの識別子("<競馬場ID>:<役>:<番号>")。空なら常駐スタッフではない。 */
    private String staffKey = "";
    private boolean spectator = false;
    private int speechUntilTick = 0;
    private boolean idleWander = false;
    private boolean customNamed = false;
    /** 名札を出さない(地下の怪しい部屋の住人。壁ごしに名前が見えて場所がばれないように)。 */
    private boolean nameHidden = false;
    private RaceHorseEntity ledHorse = null;

    public KeibaNpcEntity(EntityType<? extends KeibaNpcEntity> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
        this.setCanPickUpLoot(false);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_ROLE, Role.GROOM.ordinal());
        builder.define(DATA_SILKS, 0);
        builder.define(DATA_SILK_CODE, "");
    }

    // ================================================================ 契約API
    public Role getRole() {
        int i = this.entityData.get(DATA_ROLE);
        Role[] v = Role.values();
        return v[Math.max(0, Math.min(v.length - 1, i))];
    }

    public void setRole(Role r) {
        this.entityData.set(DATA_ROLE, r.ordinal());
        if (!customNamed && !this.level().isClientSide()) {
            this.setCustomName(
                    Component.translatable("entity.keiba.npc." + r.name().toLowerCase(java.util.Locale.ROOT)));
            this.setCustomNameVisible(!nameHidden);
        }
    }

    public String getStaffKey() {
        return staffKey;
    }

    public void setStaffKey(String k) {
        this.staffKey = k == null ? "" : k;
    }

    /** 観客: 保存しない(再起動で消える)・遠くなら消える。 */
    public void setSpectator(boolean on) {
        this.spectator = on;
    }

    public boolean isSpectator() {
        return spectator;
    }

    /** 頭の上の名前にセリフを数秒だけ出す(終わると役名に戻る)。 */
    public void say(String text, int ticks) {
        if (this.level().isClientSide())
            return;
        this.setCustomName(Component.literal(text));
        this.setCustomNameVisible(!nameHidden);
        this.speechUntilTick = this.tickCount + Math.max(20, ticks);
    }

    @Override
    public void tick() {
        super.tick();
        if (speechUntilTick > 0 && this.tickCount >= speechUntilTick && !this.level().isClientSide()) {
            speechUntilTick = 0;
            if (customNamed)
                this.setCustomName(this.getCustomName());
            else
                setRole(getRole());
        }
    }

    /** 保存しない観客(再起動後に残骸が出ないように)。UNVERIFIED: Entity#shouldBeSaved */
    public boolean shouldBeSaved() {
        return !spectator && super.shouldBeSaved();
    }

    /** 勝負服の色(RGB)。0=なし。 */
    public void setSilks(int rgb) {
        int v = rgb & 0xFFFFFF;
        if (rgb == 0)
            v = 0;
        else if (v == 0)
            v = 0x010101;
        this.entityData.set(DATA_SILKS, v);
    }

    public int getSilks() {
        return this.entityData.get(DATA_SILKS);
    }

    public void setSilkCode(String code) {
        this.entityData.set(DATA_SILK_CODE, code == null ? "" : code);
    }

    public String getSilkCode() {
        return this.entityData.get(DATA_SILK_CODE);
    }

    public void setDisplayName(String n) {
        if (n == null || n.isEmpty()) {
            customNamed = false;
            setRole(getRole());
            return;
        }
        customNamed = true;
        this.setCustomName(Component.literal(n));
        this.setCustomNameVisible(!nameHidden);
    }

    /**
     * 名札を出さない。(カスタム名は付いたままで、頭の上には描かれない。照準を合わせたときだけ名前が出るので、壁の向こうからは見えない。)
     */
    public void setNameHidden(boolean on) {
        this.nameHidden = on;
        if (on)
            this.setCustomNameVisible(false);
    }

    public boolean isNameHidden() {
        return nameHidden;
    }

    /** true なら立っているだけでなく近くをぶらぶらする(待機中の係員向け)。 */
    public void setIdleWander(boolean on) {
        this.idleWander = on;
    }

    public boolean isIdleWander() {
        return idleWander;
    }

    /** 指定地点へ歩く。到達判定は呼び出し側。 */
    public void walkTo(Vec3 pos, double speed) {
        if (this.isPassenger())
            return;
        this.getNavigation().moveTo(pos.x, pos.y, pos.z, speed);
    }

    /** 馬を引く(バニラのリードを馬に付ける)。null で解除。 */
    public void leadHorse(RaceHorseEntity horse) {
        if (ledHorse != null && ledHorse != horse) {
            releaseLeash(ledHorse);
            ledHorse = null;
        }
        if (horse == null)
            return;
        ledHorse = horse;
        if (horse.getLeashHolder() != this) {
            horse.setLeashedTo(this, true);
        }
    }

    public RaceHorseEntity getLedHorse() {
        if (ledHorse != null && (ledHorse.isRemoved() || ledHorse.getLeashHolder() != this))
            ledHorse = null;
        return ledHorse;
    }

    private void releaseLeash(RaceHorseEntity horse) {
        if (!horse.isRemoved() && horse.getLeashHolder() == this) {
            horse.dropLeash();
            purgeLeads(horse.level(), horse.position(), 4.0); // dropLeash は「リード」アイテムを落とすので、その場で消す
        }
    }

    /** 中心から半径 r ブロックに落ちている「リード」アイテムを消す(引き手が手を離すたびに落ちて溜まるのを防ぐ)。 */
    public static void purgeLeads(Level lv, Vec3 c, double r) {
        if (lv == null || lv.isClientSide())
            return;
        for (net.minecraft.world.entity.item.ItemEntity it : lv.getEntitiesOfClass(
                net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(c, c).inflate(r),
                i -> i.getItem().is(net.minecraft.world.item.Items.LEAD)))
            it.discard();
    }

    /** 馬に騎乗する(強制)。騎手は操縦しない(RaceHorseEntity#getControllingPassenger はプレイヤーのみ)。 */
    public boolean mountHorse(RaceHorseEntity horse) {
        if (horse == null || horse.isRemoved())
            return false;
        if (this.getVehicle() == horse)
            return true;
        if (this.isPassenger())
            this.stopRiding();
        if (ledHorse != null) {
            releaseLeash(ledHorse);
            ledHorse = null;
        }
        this.getNavigation().stop();
        return this.startRiding(horse, true, true);
    }

    public void dismount() {
        if (this.isPassenger())
            this.stopRiding();
    }

    // ================================================================ AI
    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(4, new MoveTowardsRestrictionGoal(this, 0.6D));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.5D) {
            @Override
            public boolean canUse() {
                return KeibaNpcEntity.this.idleWander && !KeibaNpcEntity.this.isPassenger() && super.canUse();
            }
        });
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return spectator;
    }

    /** 常駐スタッフは持ち場から離れすぎたら戻る。 */
    public void setHome(BlockPos pos, int radius) {
        // 26.4 removed Mob.restrictTo; permanent NPC placement is managed by NPC AI and
        // tick logic.
    }

    // UNVERIFIED: 1.21.1 の Mob#canBeLeashed(Player)。@Override
    // を付けず、シグネチャ違いでもコンパイルが通るようにする。
    // プレイヤーがリードでNPCを繋げないようにする。
    public boolean canBeLeashed(Player player) {
        return false;
    }

    // ================================================================ 右クリック
    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND)
            return InteractionResult.PASS;
        boolean client = this.level().isClientSide();
        if (!client && player instanceof ServerPlayer sp) {
            Role r = getRole();
            KeibaServer ks = KeibaServer.get();
            if (ks != null && ks.black() != null && staffKey.startsWith("blk:")) { // 地下の商人。勝負師は下の分岐へ
                if (staffKey.contains(":tip"))
                    ks.tipsters().interact(sp, this, staffKey);
                else
                    ks.black().interactShop(sp, this, staffKey);
                return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
            }
            if (ks != null && staffKey.endsWith(":npc_host")) { // カスタム競馬場のレース開催受付: 開催予定と、開催するカスタムレースの画面
                ks.ui().open(sp, "custom", "");
                return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
            }
            if (ks != null && ks.black() != null && staffKey.endsWith(":npc_odd")) { // 見た目の少し違う観客
                ks.black().talkOdd(sp, staffKey.substring(0, staffKey.length() - ":npc_odd".length()));
                return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
            }
            if (ks != null && ks.farmStage() != null && staffKey.startsWith("farm:")) { // 生産牧場の牧場主・厩務員
                ks.farmStage().interact(sp, staffKey);
                return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
            }
            if (ks != null && ks.tipsters() != null && staffKey.contains(":npc_tipster")) { // 勝負師: カメラがアップになり、窓口の画面が開く
                ks.tipsters().interact(sp, this, staffKey);
                return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
            }
            if (ks != null && staffKey.startsWith("ugev:")) { // 地下競馬のイベントの人(警官・査察官・ギャング・情報屋・大富豪・闇商人)
                ks.ugEvents().interact(sp, this);
                return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
            }
            if (ks != null && ks.babel() != null && staffKey.startsWith("babel:")) { // 競馬協会(バベルの塔)の受付・窓口・ディーラー・係
                ks.babel().interactNpc(sp, staffKey);
                return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
            }
            if (ks != null && ks.bank() != null && staffKey.startsWith("bank:") && r == Role.BANK_TELLER) { // 銀行の受付: 専用画面(預け入れ・引き出し・融資・会員ランク)
                ks.bank().talk(sp, this, staffKey);
                return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
            }
            if (ks != null && ks.exchange() != null && staffKey.startsWith("exch:")) { // 換金所の両替商
                ks.exchange().interact(sp, sp.isShiftKeyDown());
                return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
            }
            if (ks != null && ks.stage() != null && staffKey.startsWith("sale:")) { // セール会場のスタッフ・馬主NPC
                if (staffKey.contains(":buyer:"))
                    greet(sp, Role.SPECTATOR);
                else
                    ks.stage().interact(sp, staffKey);
                return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
            }
            if (ks != null)
                ks.data().kpi.log("npc", sp.getStringUUID(), sp.getGameProfile().name(), null, 0, r.name(), "mc",
                        ks.now());
            switch (r) {
                case TRAINER: // 調教師: 厩舎(自分の馬の一覧・訓練)
                case STABLEHAND: // 厩舎員: 同じく厩舎
                    if (ks != null)
                        ks.ui().open(sp, "stable", "");
                    break;
                case ATTENDANT: // 係員・受付: ターミナル(出走登録・馬券・新聞・結果)
                case RECEPTION:
                    if (ks != null)
                        ks.ui().open(sp, "terminal", "");
                    break;
                case CLERK: // 店員: 馬券の窓口(発売中のレースの馬券を買う)
                    if (ks != null)
                        ks.ui().open(sp, "betting", "");
                    break;
                case SPECTATOR:
                case GROOM:
                case JOCKEY:
                default:
                    greet(sp, r);
                    break;
            }
        }
        return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
    }

    private void greet(ServerPlayer sp, Role r) {
        int n = 1 + this.getRandom().nextInt(GREETING_COUNT);
        String key = "message.keiba.npc." + r.name().toLowerCase(java.util.Locale.ROOT) + "." + n;
        sp.sendSystemMessage(Component.translatable(key));
    }

    // ================================================================ 保存
    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        output.putString("KeibaRole", getRole().name());
        output.putInt("KeibaSilks", getSilks());
        output.putString("KeibaSilkCode", getSilkCode());
        output.putBoolean("KeibaIdleWander", idleWander);
        output.putBoolean("KeibaNamed", customNamed);
        output.putString("KeibaStaff", staffKey);
        output.putBoolean("KeibaNameHidden", nameHidden);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        String roleName = input.getStringOr("KeibaRole", getRole().name());
        try {
            this.entityData.set(DATA_ROLE, Role.valueOf(roleName).ordinal());
        } catch (IllegalArgumentException ignored) {
            // 不明なロールは既定(GROOM)のまま
        }
        this.entityData.set(DATA_SILKS, input.getIntOr("KeibaSilks", getSilks()));
        this.entityData.set(DATA_SILK_CODE, input.getStringOr("KeibaSilkCode", getSilkCode()));
        this.idleWander = input.getBooleanOr("KeibaIdleWander", false);
        this.customNamed = input.getBooleanOr("KeibaNamed", false);
        this.staffKey = input.getStringOr("KeibaStaff", "");
        this.nameHidden = input.getBooleanOr("KeibaNameHidden", false);
        if (nameHidden)
            this.setCustomNameVisible(false);
    }

    /** 溶岩・炎で燃えない(地下競馬場の対策)。UNVERIFIED: @Override を付けない(シグネチャが違っても無害にするため)。 */
    public boolean fireImmune() {
        return true;
    }
}
