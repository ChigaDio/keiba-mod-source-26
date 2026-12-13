package com.keiba.mc.client.render;

import com.keiba.core.VanillaLook;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.animal.golem.IronGolemModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.monster.creeper.CreeperModel;
import net.minecraft.client.model.monster.dragon.EnderDragonModel;
import net.minecraft.client.model.monster.hoglin.HoglinModel;
import net.minecraft.client.model.monster.phantom.PhantomModel;
import net.minecraft.client.model.monster.ravager.RavagerModel;
import net.minecraft.client.model.monster.spider.SpiderModel;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.CreeperRenderState;
import net.minecraft.client.renderer.entity.state.EnderDragonRenderState;
import net.minecraft.client.renderer.entity.state.HoglinRenderState;
import net.minecraft.client.renderer.entity.state.IronGolemRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.PhantomRenderState;
import net.minecraft.client.renderer.entity.state.RavagerRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.boss.enderdragon.DragonFlightHistory;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 競走馬のモデル(KeibaHorseModel)と、マイクラ本物の敵モデル(クリーパー・アイアンゴーレム・エンダードラゴン・クモ・
 * ラヴェジャー・ホグリン・ファントム)をひとつにまとめたモデル。地下のダミー馬の見た目("mob:..." )のときだけ、
 * 本物のモデルを表示し、馬のモデルは隠す。ふつうの馬は今までどおり。
 * 本物のモデルは、馬の走りの速さ・位相を、そのモデルの「歩く動き」の入力に変換して動かす。
 */
public class LookMorphModel extends EntityModel<KeibaHorseModel.RaceHorseRenderState> {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("keiba");

    private static final class Parts {
        KeibaHorseModel horse;
        final Map<VanillaLook.Base, EntityModel<?>> mobs = new EnumMap<>(VanillaLook.Base.class);
        final Map<VanillaLook.Base, ModelPart> roots = new EnumMap<>(VanillaLook.Base.class);
        ModelPart root;
    }

    private final Parts p;

    public LookMorphModel(EntityRendererProvider.Context ctx) {
        this(create(ctx));
    }

    private LookMorphModel(Parts p) {
        super(p.root);
        this.p = p;
    }

    private static Parts create(EntityRendererProvider.Context ctx) {
        Parts p = new Parts();
        p.horse = new KeibaHorseModel(ctx.bakeLayer(KeibaHorseModel.LAYER));
        Map<String, ModelPart> kids = new LinkedHashMap<>();
        kids.put("horse", p.horse.root());
        // 本物のモデルは1つずつ試す。読めなかったもの(バージョン違い等)は使わず、その見た目は馬の姿にもどる。
        add(p, kids, VanillaLook.Base.CREEPER, () -> new CreeperModel(ctx.bakeLayer(ModelLayers.CREEPER)));
        add(p, kids, VanillaLook.Base.IRON_GOLEM, () -> new IronGolemModel(ctx.bakeLayer(ModelLayers.IRON_GOLEM)));
        add(p, kids, VanillaLook.Base.ENDER_DRAGON, () -> new EnderDragonModel(ctx.bakeLayer(ModelLayers.ENDER_DRAGON)));
        add(p, kids, VanillaLook.Base.SPIDER, () -> new SpiderModel(ctx.bakeLayer(ModelLayers.SPIDER)));
        add(p, kids, VanillaLook.Base.RAVAGER, () -> new RavagerModel(ctx.bakeLayer(ModelLayers.RAVAGER)));
        add(p, kids, VanillaLook.Base.HOGLIN, () -> new HoglinModel(ctx.bakeLayer(ModelLayers.HOGLIN)));
        add(p, kids, VanillaLook.Base.PHANTOM, () -> new PhantomModel(ctx.bakeLayer(ModelLayers.PHANTOM)));
        p.root = new ModelPart(List.of(), kids);
        return p;
    }

    private static void add(Parts p, Map<String, ModelPart> kids, VanillaLook.Base b, java.util.function.Supplier<EntityModel<?>> make) {
        try {
            EntityModel<?> m = make.get();
            p.mobs.put(b, m);
            p.roots.put(b, m.root());
            kids.put(b.name().toLowerCase(java.util.Locale.ROOT), m.root());
        } catch (RuntimeException | LinkageError e) {
            LOG.warn("[keiba] 敵モデル {} を読み込めませんでした(馬の姿で表示します): {}", b, e.toString());
        }
    }

    /** この見た目の本物のモデルが使えるか(使えないときは、馬の姿に戻す)。 */
    public boolean supports(String look) {
        VanillaLook.Base b = VanillaLook.base(look);
        return b != null && p.mobs.containsKey(b);
    }

    @Override
    public void setupAnim(KeibaHorseModel.RaceHorseRenderState s) {
        VanillaLook.Base b = VanillaLook.base(s.look);
        if (b != null && !p.mobs.containsKey(b))
            b = null;
        p.horse.root().visible = b == null;
        for (Map.Entry<VanillaLook.Base, ModelPart> e : p.roots.entrySet())
            e.getValue().visible = e.getKey() == b;
        if (b == null) {
            p.horse.setupAnim(s);
            return;
        }
        float walkPos = s.gaitPhase * 9.43F;                       // 本物の歩きは cos(pos*0.6662): 1周期 = 9.43
        float walkSpeed = Math.min(1F, s.animSpeed / 5F);
        float time = s.ageInTicks;
        switch (b) {
            case CREEPER: {
                CreeperRenderState v = new CreeperRenderState();
                fill(v, s, walkPos, walkSpeed);
                ((CreeperModel) p.mobs.get(b)).setupAnim(v);
                break;
            }
            case IRON_GOLEM: {
                IronGolemRenderState v = new IronGolemRenderState();
                fill(v, s, walkPos, walkSpeed);
                ((IronGolemModel) p.mobs.get(b)).setupAnim(v);
                break;
            }
            case SPIDER: {
                LivingEntityRenderState v = new LivingEntityRenderState();
                fill(v, s, walkPos, walkSpeed);
                ((SpiderModel) p.mobs.get(b)).setupAnim(v);
                break;
            }
            case RAVAGER: {
                RavagerRenderState v = new RavagerRenderState();
                fill(v, s, walkPos, walkSpeed);
                ((RavagerModel) p.mobs.get(b)).setupAnim(v);
                break;
            }
            case HOGLIN: {
                HoglinRenderState v = new HoglinRenderState();
                fill(v, s, walkPos, walkSpeed);
                ((HoglinModel) p.mobs.get(b)).setupAnim(v);
                break;
            }
            case PHANTOM: {
                PhantomRenderState v = new PhantomRenderState();
                fill(v, s, walkPos, walkSpeed);
                v.flapTime = time * 0.9F + s.gaitPhase * 12F;            // 羽ばたき(走るほど速く)
                ((PhantomModel) p.mobs.get(b)).setupAnim(v);
                break;
            }
            case ENDER_DRAGON: {
                EnderDragonRenderState v = new EnderDragonRenderState();
                v.ageInTicks = s.ageInTicks;
                v.partialTicks = s.partialTick;
                v.flapTime = time * (0.02F + 0.03F * walkSpeed) + s.gaitPhase * 0.5F;   // 羽ばたき(周期で数える)
                // 首・尾の曲がり: 飛行の履歴(高さ・向き)を、まっすぐ+ゆるい波で埋める
                DragonFlightHistory h = v.flightHistory;
                for (int i = DragonFlightHistory.LENGTH - 1; i >= 0; i--)
                    h.record(0.0, Mth.sin((time - i * 0.6F) * 0.15F) * (3F + 9F * walkSpeed));
                ((EnderDragonModel) p.mobs.get(b)).setupAnim(v);
                break;
            }
            default:
                break;
        }
    }

    private static void fill(LivingEntityRenderState v, KeibaHorseModel.RaceHorseRenderState s, float walkPos, float walkSpeed) {
        v.ageInTicks = s.ageInTicks;
        v.walkAnimationPos = walkPos;
        v.walkAnimationSpeed = walkSpeed;
        v.yRot = s.netHeadYaw;
        v.xRot = s.headPitch;
        v.scale = 1F;
        v.ageScale = 1F;
        v.isBaby = false;
    }
}
