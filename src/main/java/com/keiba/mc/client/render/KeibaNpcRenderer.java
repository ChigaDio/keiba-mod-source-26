package com.keiba.mc.client.render;

import com.keiba.mc.entity.KeibaNpcEntity;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.Identifier;

/** NPC(厩務員/調教師/騎手/係員)。スキンはロール+勝負服色から動的生成する。 */
public class KeibaNpcRenderer extends
        HumanoidMobRenderer<KeibaNpcEntity, KeibaNpcRenderer.KeibaNpcRenderState, HumanoidModel<KeibaNpcRenderer.KeibaNpcRenderState>> {

    public static final class KeibaNpcRenderState extends HumanoidRenderState {
        public KeibaNpcEntity.Role role;
        public int silks;
        public String silkCode;
    }

    public KeibaNpcRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new HumanoidModel<>(ctx.bakeLayer(ModelLayers.PLAYER)), 0.5F);
    }

    @Override
    public Identifier getTextureLocation(KeibaNpcRenderState state) {
        return NpcSkinFactory.get(state.role, state.silks, state.silkCode);
    }

    @Override
    public KeibaNpcRenderState createRenderState() {
        return new KeibaNpcRenderState();
    }

    @Override
    public void extractRenderState(KeibaNpcEntity entity, KeibaNpcRenderState state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        state.role = entity.getRole();
        state.silks = entity.getSilks();
        state.silkCode = entity.getSilkCode();
    }
}
