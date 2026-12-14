package com.keiba.mc.block;

import com.keiba.mc.server.AdminService;
import com.keiba.mc.server.KeibaServer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 野生馬のスポーンブロック。置くと、その場所が野生馬の出る地点になる(置いたのが管理者のときだけ)。
 * 管理者が右クリックすると、その地点の設定画面(数・入れ替わり・ランク別の出やすさなど)が開く。
 * 壊すと、地点は WildStage が(チャンクが読み込まれたときに)自動で外す。
 */
public class WildSpawnBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 2, 16);

    public WildSpawnBlock(Properties props) {
        super(props);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide() || !(placer instanceof ServerPlayer sp))
            return;
        KeibaServer k = KeibaServer.get();
        if (k == null || k.wild() == null)
            return;
        if (!AdminService.isAdmin(sp)) {
            sp.sendSystemMessage(Component.literal("§7野生馬のスポーンブロックは、管理者が置いたときだけ働きます"));
            return;
        }
        k.wild().registerPoint(sp, (net.minecraft.server.level.ServerLevel) level, pos);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide() && player instanceof ServerPlayer sp) {
            KeibaServer k = KeibaServer.get();
            if (k != null && k.wild() != null && AdminService.isAdmin(sp))
                k.wild().openAdmin(sp, (net.minecraft.server.level.ServerLevel) level, pos);
        }
        return level.isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
    }
}
