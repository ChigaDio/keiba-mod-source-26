package com.keiba.mc.client.render;

import com.keiba.mc.entity.RaceHorseEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.Identifier;

/** 競走馬レンダラ。テクスチャは毛色+勝負服+馬番+芦毛の白さから動的生成する。 */
public class RaceHorseRenderer
        extends MobRenderer<RaceHorseEntity, KeibaHorseModel.RaceHorseRenderState, LookMorphModel> {
    public RaceHorseRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new LookMorphModel(ctx), 0.9F);
    }

    @Override
    public Identifier getTextureLocation(KeibaHorseModel.RaceHorseRenderState state) {
        if (state.look != null && !state.look.isEmpty()) {
            if (com.keiba.core.VanillaLook.is(state.look)) {
                // マイクラ本物のモデル+染め直したテクスチャ。作れなければ(extractRenderState で)馬の見た目に戻してある
                Identifier t = VanillaTextureFactory.get(state.look);
                if (t != null)
                    return t;
            }
            return LookTextureFactory.get(state.look, state.silks, state.raceNumber);
        }
        return CoatTextureFactory.get(state.coat, state.silks, state.raceNumber, 0, null);
    }

    @Override
    public KeibaHorseModel.RaceHorseRenderState createRenderState() {
        return new KeibaHorseModel.RaceHorseRenderState();
    }

    @Override
    public void extractRenderState(RaceHorseEntity entity, KeibaHorseModel.RaceHorseRenderState state,
            float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        state.partialTick = partialTick;
        state.eatAnim = entity.getEatAnim(partialTick);
        state.standAnim = entity.getStandAnim(partialTick);
        state.animSpeed = entity.getAnimSpeed();
        state.gaitPhase = entity.getGaitPhase(partialTick);
        state.netHeadYaw = entity.getYHeadRot() - entity.getYRot();
        state.headPitch = entity.getXRot();
        state.bodyScale = entity.getBodyScale();
        state.coat = entity.getCoat();
        state.silks = entity.getSilks();
        state.raceNumber = entity.getRaceNumber();
        state.look = entity.getLook();
        // 本物のモデルやテクスチャが使えない見た目は、似た馬の見た目に置き換える(表示が壊れないように)
        com.keiba.core.VanillaLook.Base vb = com.keiba.core.VanillaLook.base(state.look);
        if (vb != null && (!this.model.supports(state.look) || VanillaTextureFactory.get(state.look) == null))
            state.look = vb.fallbackHorse + "#" + com.keiba.core.VanillaLook.variant(state.look);
    }

    @Override
    protected void scale(KeibaHorseModel.RaceHorseRenderState state, PoseStack ps) {
        float s = state.bodyScale;
        ps.scale(s, s, s);
        this.shadowRadius = 0.9F * s;
    }
}
