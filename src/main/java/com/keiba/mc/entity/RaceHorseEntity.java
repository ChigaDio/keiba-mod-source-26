package com.keiba.mc.entity;

import com.keiba.core.Coat;
import com.keiba.core.Enums;
import com.keiba.core.Horse;
import com.keiba.core.Json;
import com.keiba.core.Lifecycle;
import com.keiba.core.Rng;
import com.keiba.core.Training;
import com.keiba.mc.server.KeibaServer;
import com.keiba.mc.server.RanchService;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import java.util.EnumSet;

/**
 * 競走馬エンティティ。見た目は独自モデル(KeibaHorseModel)+手続き生成の毛色テクスチャ。
 * <ul>
 * <li>同期データ: 馬ID / 毛色JSON / 体格 / 勝負服色 / 走速 / レース演出フラグ / 馬番 / 馬齢</li>
 * <li>右クリック: 素手=馬の画面、スニーク+素手=訓練画面、サドル=騎乗(条件付き)、それ以外=エサ</li>
 * <li>raceScript=true の間は AI・重力・物理衝突を切り、位置は外部(RaceDirector)が setPos で与える</li>
 * </ul>
 */
public class RaceHorseEntity extends AbstractHorse {

    public static final EntityDataAccessor<String> DATA_HORSE_ID = SynchedEntityData.defineId(RaceHorseEntity.class,
            EntityDataSerializers.STRING);
    public static final EntityDataAccessor<String> DATA_COAT = SynchedEntityData.defineId(RaceHorseEntity.class,
            EntityDataSerializers.STRING);
    public static final EntityDataAccessor<Float> DATA_SCALE = SynchedEntityData.defineId(RaceHorseEntity.class,
            EntityDataSerializers.FLOAT);
    public static final EntityDataAccessor<Integer> DATA_SILKS = SynchedEntityData.defineId(RaceHorseEntity.class,
            EntityDataSerializers.INT);
    public static final EntityDataAccessor<Float> DATA_RUN_SPEED = SynchedEntityData.defineId(RaceHorseEntity.class,
            EntityDataSerializers.FLOAT);
    public static final EntityDataAccessor<Boolean> DATA_RACE_SCRIPT = SynchedEntityData.defineId(RaceHorseEntity.class,
            EntityDataSerializers.BOOLEAN);
    public static final EntityDataAccessor<Integer> DATA_RACE_NUMBER = SynchedEntityData.defineId(RaceHorseEntity.class,
            EntityDataSerializers.INT);
    /** メンコのコード("柄:地色:柄色")。空 = 着けない。 */
    public static final EntityDataAccessor<String> DATA_MENKO = SynchedEntityData.defineId(RaceHorseEntity.class,
            EntityDataSerializers.STRING);
    /** 地下のダミー馬の見た目("dragon#2" など。空 = ふつうの馬)。 */
    public static final EntityDataAccessor<String> DATA_LOOK = SynchedEntityData.defineId(RaceHorseEntity.class,
            EntityDataSerializers.STRING);
    public static final EntityDataAccessor<Float> DATA_AGE_YEARS = SynchedEntityData.defineId(RaceHorseEntity.class,
            EntityDataSerializers.FLOAT);

    // ---- サーバー側の補助状態 ----
    private String baseName = "";
    private boolean defaultsChecked = false;

    // ---- キャッシュ(両側) ----
    /** getScale() 用。スーパークラスのコンストラクタ中は 0(未初期化)なので getScale 側で 1 に補う。 */
    private float scaleCache;
    private String cachedCoatJson = null;
    private Coat cachedCoat = null;
    private Coat defaultCoat = null;

    // ---- クライアント側の歩様アニメ状態 ----
    private float gaitPhase, gaitPhaseO; // 単位: サイクル(1.0 = 脚が1周)
    private float smoothSpeed; // blocks/sec

    public RaceHorseEntity(EntityType<? extends RaceHorseEntity> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
    }

    // ================================================================ 同期データ
    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_HORSE_ID, "");
        builder.define(DATA_COAT, "");
        builder.define(DATA_SCALE, 1.0F);
        builder.define(DATA_SILKS, 0);
        builder.define(DATA_RUN_SPEED, 0.0F);
        builder.define(DATA_RACE_SCRIPT, Boolean.FALSE);
        builder.define(DATA_RACE_NUMBER, 0);
        builder.define(DATA_AGE_YEARS, 2.0F);
        builder.define(DATA_MENKO, "");
        builder.define(DATA_LOOK, "");
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (DATA_SCALE.equals(key)) {
            this.scaleCache = this.entityData.get(DATA_SCALE);
            this.refreshDimensions();
        }
    }

    // ================================================================ 公開API(契約)
    public String getHorseId() {
        return this.entityData.get(DATA_HORSE_ID);
    }

    /** 未登録(クリエイティブで出した等)の馬か。 */
    public boolean isUnbound() {
        return getHorseId().isEmpty();
    }

    /** id・毛色・体格・馬齢・名前を馬データから設定する(サーバー側)。 */
    public void bindHorse(Horse h) {
        this.entityData.set(DATA_HORSE_ID, h.id == null ? "" : h.id);
        applyCoat(h.coat == null ? new Coat() : h.coat);
        double age = h.ageYears(System.currentTimeMillis(), Training.CFG.yearMs);
        this.entityData.set(DATA_AGE_YEARS, (float) age);
        setBodyScale((float) Lifecycle.bodyScale(age));
        this.entityData.set(DATA_MENKO, h.menko != null && h.menko.present() ? h.menko.code() : "");
        this.entityData.set(DATA_LOOK, h.look == null ? "" : h.look);   // 特殊な姿(野生で出会った・親から受け継いだ)
        this.baseName = h.name == null ? "" : h.name;
        this.defaultsChecked = true;
        updateNameTag();
    }

    /** 野生馬として設定する(id は野生馬のID "wd…")。名札は出さない。 */
    public void bindWild(String wildId, Horse h) {
        bindHorse(h);
        this.entityData.set(DATA_HORSE_ID, wildId);
        this.baseName = "";
        updateNameTag();
    }

    /** 野生馬(馬探屋が捕まえる前の馬)か。 */
    public boolean isWild() {
        String id = getHorseId();
        return id.startsWith("wd");
    }

    public void applyCoat(Coat c) {
        this.entityData.set(DATA_COAT, Json.write(c.toMap()));
        this.cachedCoat = c.copy();
        this.cachedCoatJson = this.entityData.get(DATA_COAT);
    }

    /** 現在の毛色(クライアントでは同期されたJSONから復元してキャッシュ)。 */
    public Coat getCoat() {
        String s = this.entityData.get(DATA_COAT);
        if (s.isEmpty()) {
            if (defaultCoat == null)
                defaultCoat = new Coat();
            return defaultCoat;
        }
        if (cachedCoat == null || !s.equals(cachedCoatJson)) {
            try {
                cachedCoat = Coat.fromMap(Json.parseObject(s));
            } catch (RuntimeException ex) {
                cachedCoat = new Coat();
            }
            cachedCoatJson = s;
        }
        return cachedCoat;
    }

    public void setBodyScale(float s) {
        float v = Math.clamp(s, 0.3F, 2.0F);
        this.scaleCache = v;
        this.entityData.set(DATA_SCALE, v);
        this.refreshDimensions();
    }

    public float getBodyScale() {
        return this.entityData.get(DATA_SCALE);
    }

    public float getAgeYears() {
        return this.entityData.get(DATA_AGE_YEARS);
    }

    public void setAgeYears(float a) {
        this.entityData.set(DATA_AGE_YEARS, a);
    }

    /** true の間は AI・重力・衝突を切る。位置は外部が setPos で与える。 */
    public void setRaceScript(boolean on) {
        boolean was = isRaceScript();
        this.entityData.set(DATA_RACE_SCRIPT, on);
        if (this.level().isClientSide())
            return;
        this.setNoAi(on);
        this.setNoGravity(on);
        this.noPhysics = on;
        if (on) {
            this.setDeltaMovement(0, 0, 0);
            detachLeash();
            for (Entity passenger : this.getPassengers()) {
                if (passenger instanceof Player)
                    passenger.stopRiding();
            }
        } else if (was) {
            setRunSpeed(0.0F);
        }
    }

    public boolean isRaceScript() {
        return this.entityData.get(DATA_RACE_SCRIPT);
    }

    /** 脚アニメの速さ(blocks/sec)。raceScript 中にクライアントで使われる。 */
    public void setRunSpeed(float blocksPerSec) {
        this.entityData.set(DATA_RUN_SPEED, Math.max(0.0F, blocksPerSec));
    }

    public float getRunSpeed() {
        return this.entityData.get(DATA_RUN_SPEED);
    }

    /** 勝負服色(RGB)。0 = 無し(鞍掛け布を表示しない)。RGBが真っ黒の場合は 0x010101 に丸める。 */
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

    public String getLook() {
        return this.entityData.get(DATA_LOOK);
    }

    public void setLook(String look) {
        this.entityData.set(DATA_LOOK, look == null ? "" : look);
    }

    /** メンコ(空 = なし)。 */
    public void setMenko(String code) {
        this.entityData.set(DATA_MENKO, code == null ? "" : code);
    }

    public String getMenko() {
        return this.entityData.get(DATA_MENKO);
    }

    /** 馬番(0 = 非表示)。名札の先頭に [n] を付け、鞍掛け布にも番号を描く。 */
    public void setRaceNumber(int n) {
        this.entityData.set(DATA_RACE_NUMBER, Math.max(0, Math.min(99, n)));
        updateNameTag();
    }

    public int getRaceNumber() {
        return this.entityData.get(DATA_RACE_NUMBER);
    }

    /** 馬名(名札の基本部分)を変更する。 */
    public void setHorseName(String name) {
        this.baseName = name == null ? "" : name;
        updateNameTag();
    }

    private void updateNameTag() {
        if (this.level().isClientSide())
            return;
        if (baseName.isEmpty()) {
            this.setCustomName(null);
            this.setCustomNameVisible(false);
            return;
        }
        int n = getRaceNumber();
        String text = n > 0 ? "[" + n + "] " + baseName : baseName;
        this.setCustomName(Component.literal(text));
        this.setCustomNameVisible(true);
    }

    // ================================================================ クライアント側アニメ
    @Override
    public void tick() {
        super.tick();
        if (this.level().isClientSide()) {
            updateGait();
        } else if (!defaultsChecked) {
            defaultsChecked = true;
            initUnboundDefaults();
        }
    }

    /** クリエイティブ等で湧いた未登録の馬にランダムな毛色を与える。 */
    private void initUnboundDefaults() {
        if (this.entityData.get(DATA_COAT).isEmpty() && isUnbound()) {
            applyCoat(Coat.random(
                    new Rng(this.getUUID().getLeastSignificantBits() ^ this.getUUID().getMostSignificantBits())));
        }
    }

    private void updateGait() {
        gaitPhaseO = gaitPhase;
        float target;
        if (isRaceScript()) {
            target = getRunSpeed();
        } else {
            double dx = this.getX() - this.xo;
            double dz = this.getZ() - this.zo;
            target = (float) (Math.sqrt(dx * dx + dz * dz) * 20.0);
        }
        smoothSpeed += (target - smoothSpeed) * 0.4F;
        if (smoothSpeed < 0.12F && target < 0.12F)
            smoothSpeed = 0.0F;
        if (smoothSpeed > 0.0F) {
            float cps = Math.min(3.2F, smoothSpeed / strideLength(smoothSpeed)); // サイクル/秒
            gaitPhase += cps / 20.0F;
            if (gaitPhase > 1000.0F) {
                gaitPhase -= 1000.0F;
                gaitPhaseO -= 1000.0F;
            }
        }
    }

    /** 1サイクル(4脚が一巡)で進む距離[block]。歩き<トロット<ギャロップで大きくなる(脚の振り幅に合わせた区間線形)。 */
    public static float strideLength(float speed) {
        if (speed <= 2.0F)
            return 1.2F;
        if (speed <= 5.0F)
            return 1.2F + (speed - 2.0F) * (0.8F / 3.0F);
        if (speed <= 9.0F)
            return 2.0F + (speed - 5.0F) * (1.4F / 4.0F);
        return 3.4F + (speed - 9.0F) * 0.12F;
    }

    /** クライアント: 補間済みの歩様位相(サイクル単位)。 */
    public float getGaitPhase(float partialTick) {
        return Mth.lerp(partialTick, gaitPhaseO, gaitPhase);
    }

    /** クライアント: 平滑化した速さ[blocks/sec]。 */
    public float getAnimSpeed() {
        return smoothSpeed;
    }

    // ================================================================ AI
    @Override
    protected void registerGoals() {
        // バニラの AbstractHorse の目標(パニック・暴れ・繁殖など)は使わない
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new FollowLeadHolderGoal(this));
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.6D) {
            @Override
            public boolean canUse() {
                return !RaceHorseEntity.this.isLeashed() && !RaceHorseEntity.this.isVehicle() && super.canUse();
            }
        });
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 6.0F));
        this.goalSelector.addGoal(7, new RandomLookAroundGoal(this));
    }

    /** 厩務員NPC(リードの持ち手)が歩いたら付いていく。 */
    private static final class FollowLeadHolderGoal extends Goal {
        private final RaceHorseEntity horse;

        FollowLeadHolderGoal(RaceHorseEntity horse) {
            this.horse = horse;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            Entity holder = horse.getLeashHolder();
            return holder instanceof KeibaNpcEntity && horse.distanceToSqr(holder) > 6.25D;
        }

        @Override
        public boolean canContinueToUse() {
            Entity holder = horse.getLeashHolder();
            return holder instanceof KeibaNpcEntity && horse.distanceToSqr(holder) > 2.25D;
        }

        @Override
        public void tick() {
            Entity holder = horse.getLeashHolder();
            if (holder != null)
                horse.getNavigation().moveTo(holder, 1.0D);
        }

        @Override
        public void stop() {
            horse.getNavigation().stop();
        }
    }

    // ================================================================ 騎乗・操作の無効化
    @Override
    public boolean isTamed() {
        return true;
    }

    /** 騎乗は「サドルで右クリック」(tryMount)でのみ。raceScript 中は乗れない。 */
    @Override
    public boolean isSaddled() {
        return !isRaceScript();
    }

    /** 操縦できるのはプレイヤーだけ(騎手NPCは操縦しない)。 */
    @Override
    public LivingEntity getControllingPassenger() {
        if (isRaceScript())
            return null;
        Entity first = this.getFirstPassenger();
        if (first instanceof Player p)
            return p;
        return null;
    }

    // UNVERIFIED: @Override を付けない(シグネチャが違っても無害にするため)。インベントリ画面は開かせない。
    public void openCustomInventoryScreen(Player player) {
    }

    @Override
    public boolean isFood(ItemStack stack) {
        return false;
    }

    @Override
    public boolean canMate(Animal other) {
        return false;
    }

    @Override
    public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob otherParent) {
        return null;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean isPushable() {
        return !isRaceScript() && super.isPushable();
    }

    // ================================================================ リード
    /** リードを外す(演出モード開始時)。 */
    private void detachLeash() {
        // UNVERIFIED: Leashable#dropLeash(boolean broadcastPacket, boolean dropItem)
        // (1.21.1)
        if (this.isLeashed())
            this.dropLeash();
    }

    // ================================================================ 右クリック
    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (isRaceScript())
            return InteractionResult.PASS;
        boolean client = this.level().isClientSide();
        ItemStack held = player.getItemInHand(hand);

        if (isWild()) {   // 野生馬: 馬探屋が近づいて右クリック → 捕まえる画面
            if (hand != InteractionHand.MAIN_HAND)
                return InteractionResult.PASS;
            if (!client && player instanceof ServerPlayer sp) {
                KeibaServer wk = KeibaServer.get();
                if (wk != null && wk.wild() != null)
                    wk.wild().onWildClick(sp, this);
            }
            return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
        }

        if (held.isEmpty()) {
            // 両手が空のときだけ画面を開く(オフハンドにエサがあればそちらを先に処理させる)
            if (hand != InteractionHand.MAIN_HAND || !player.getOffhandItem().isEmpty())
                return InteractionResult.PASS;
            if (!client && player instanceof ServerPlayer sp) {
                openUi(sp, "horsecard");   // 馬カード(自分の馬=能力と評価・エサ・アイテム / 他の馬=見立てコメント)。調教などはカードのボタンから
            }
            return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
        }

        if (held.is(Items.SADDLE)) {
            if (!client && player instanceof ServerPlayer sp)
                tryMount(sp);
            return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
        }

        if (!com.keiba.mc.item.ModItems.blackId(held).isEmpty()) { // 闇市の特殊アイテム: 馬を右クリックで、その馬に使う
            KeibaServer bk = KeibaServer.get();
            if (!client && player instanceof ServerPlayer sp && bk != null && bk.black() != null) {
                if (isUnbound())
                    sp.sendSystemMessage(Component.translatable("message.keiba.horse.unbound"));
                else
                    bk.black().useOnHorse(sp, getHorseId(), held);
            }
            return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
        }
        if (!client && player instanceof ServerPlayer sp)
            feedFrom(sp, held);
        return client ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
    }

    private void openUi(ServerPlayer sp, String screen) {
        if (isUnbound()) {
            sp.sendSystemMessage(Component.translatable("message.keiba.horse.unbound"));
            return;
        }
        KeibaServer ks = KeibaServer.get();
        if (ks == null)
            return;
        ks.ui().open(sp, screen, getHorseId());
    }

    private void feedFrom(ServerPlayer sp, ItemStack stack) {
        KeibaServer ks = KeibaServer.get();
        if (ks == null)
            return;
        if (isUnbound()) {
            sp.sendSystemMessage(Component.translatable("message.keiba.horse.unbound"));
            return;
        }
        Horse h = ks.data().horse(getHorseId());
        if (h == null) {
            sp.sendSystemMessage(Component.translatable("message.keiba.horse.unbound"));
            return;
        }
        RanchService.Result r = ks.ranch().feed(sp, h, stack);
        if (r != null && r.message != null && !r.message.isEmpty()) {
            sp.sendSystemMessage(Component.literal(r.message));
        }
    }

    /**
     * プレイヤーを乗せる(サーバー側)。条件: raceScript でない・幼駒でない・未登録馬 か (所有者本人 && レース未登録 && 牧場にいる)。
     * UI の「騎乗」ボタンからも呼べる。成功したら true。
     */
    public boolean tryMount(ServerPlayer player) {
        if (this.level().isClientSide())
            return false;
        if (isRaceScript()) {
            player.sendSystemMessage(Component.translatable("message.keiba.horse.ride_race"));
            return false;
        }
        if (getBodyScale() < 0.8F) {
            player.sendSystemMessage(Component.translatable("message.keiba.horse.ride_foal"));
            return false;
        }
        if (this.isVehicle()) {
            player.sendSystemMessage(Component.translatable("message.keiba.horse.ride_busy"));
            return false;
        }
        KeibaServer ks = KeibaServer.get();
        if (!isUnbound() && ks != null) {
            Horse h = ks.data().horse(getHorseId());
            if (h != null) {
                if (!player.getStringUUID().equals(h.ownerUuid)) {
                    player.sendSystemMessage(Component.translatable("message.keiba.horse.ride_owner"));
                    return false;
                }
                if (!h.registeredRaceId.isEmpty() || h.location != Enums.Location.FARM) {
                    player.sendSystemMessage(Component.translatable("message.keiba.horse.ride_race"));
                    return false;
                }
            }
        }
        player.setYRot(this.getYRot());
        player.setXRot(this.getXRot());
        return player.startRiding(this);
    }

    // ================================================================ 保存
    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        output.putString("KeibaHorseId", getHorseId());
        output.putString("KeibaCoat", this.entityData.get(DATA_COAT));
        output.putFloat("KeibaScale", getBodyScale());
        output.putFloat("KeibaAge", getAgeYears());
        output.putInt("KeibaSilks", getSilks());
        output.putInt("KeibaNumber", getRaceNumber());
        output.putString("KeibaMenko", getMenko());
        output.putString("KeibaLook", getLook());
        output.putString("KeibaName", baseName);
        output.putBoolean("KeibaRaceScript", isRaceScript());
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        this.entityData.set(DATA_HORSE_ID, input.getStringOr("KeibaHorseId", ""));
        this.entityData.set(DATA_COAT, input.getStringOr("KeibaCoat", ""));
        this.cachedCoat = null;
        this.cachedCoatJson = null;
        setBodyScale(input.getFloatOr("KeibaScale", getBodyScale()));
        this.entityData.set(DATA_AGE_YEARS, input.getFloatOr("KeibaAge", getAgeYears()));
        this.entityData.set(DATA_SILKS, input.getIntOr("KeibaSilks", getSilks()));
        this.entityData.set(DATA_RACE_NUMBER, input.getIntOr("KeibaNumber", getRaceNumber()));
        this.entityData.set(DATA_MENKO, input.getStringOr("KeibaMenko", getMenko()));
        this.entityData.set(DATA_LOOK, input.getStringOr("KeibaLook", getLook()));
        this.baseName = input.getStringOr("KeibaName", "");
        this.defaultsChecked = !this.entityData.get(DATA_COAT).isEmpty() || !isUnbound();
        updateNameTag();
        // 演出モードは再起動をまたいで持ち越さない(RaceDirector が必要なら再設定する)
        if (input.getBooleanOr("KeibaRaceScript", false)) {
            this.setNoAi(false);
            this.setNoGravity(false);
        }
        this.entityData.set(DATA_RACE_SCRIPT, Boolean.FALSE);
    }

    /** 溶岩・炎で燃えない(地下競馬場の対策)。UNVERIFIED: @Override を付けない(シグネチャが違っても無害にするため)。 */
    public boolean fireImmune() {
        return true;
    }
}
