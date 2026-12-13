package com.keiba.mc.client.render;

import com.keiba.mc.entity.RaceHorseEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.Identifier;

/** 競走馬レンダラ。テクスチャは毛色+勝負服+馬番+芦毛の白さから動的生成する。 */
public class RaceHorseRenderer
        extends MobRenderer<RaceHorseEntity, KeibaHorseModel.RaceHorseRenderState, KeibaHorseModel> {
    public RaceHorseRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new KeibaHorseModel(ctx.bakeLayer(KeibaHorseModel.LAYER)), 0.9F);
    }

    @Override
    public Identifier getTextureLocation(KeibaHorseModel.RaceHorseRenderState state) {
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
    }

    @Override
    protected void scale(KeibaHorseModel.RaceHorseRenderState state, PoseStack ps) {
        float s = state.bodyScale;
        ps.scale(s, s, s);
        this.shadowRadius = 0.9F * s;
    }
}
