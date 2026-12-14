package com.keiba.mc.block;

import com.keiba.mc.server.KeibaServer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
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
 * 馬探放牧ブロック。馬探屋だけが、ひとり1つ置ける(バベルの受付で受け取る)。
 * 置くと、その人が捕まえた馬が、このブロックの上へ瞬間移動で集まり、設定した半径の中だけで動く。
 * 右クリックで範囲の設定画面(置いた人だけ)。壊すと馬はその場所に残る。壊せるのは置いた人と管理者だけ(Protection)。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。
 */
public class ScoutPaddockBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 14, 15);

    public ScoutPaddockBlock(Properties props) {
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
        boolean ok = k != null && k.paddock() != null && k.paddock().onPlaced(sp, (ServerLevel) level, pos);
        if (!ok) {   // 置けなかった: ブロックを戻して、アイテムを返す
            level.removeBlock(pos, false);
            if (!sp.getAbilities().instabuild && !sp.getInventory().add(new ItemStack(ModBlocks.SCOUT_PADDOCK_ITEM.get())))
                sp.drop(new ItemStack(ModBlocks.SCOUT_PADDOCK_ITEM.get()), false, net.minecraft.util.Prediction.SERVER_ONLY);
            sp.containerMenu.broadcastChanges();
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide() && player instanceof ServerPlayer sp) {
            KeibaServer k = KeibaServer.get();
            if (k == null)
                sp.sendSystemMessage(Component.literal("§c競馬MODはまだ起動していません"));
            else
                k.paddock().open(sp, (ServerLevel) level, pos);
        }
        return level.isClientSide() ? InteractionResult.SUCCESS : InteractionResult.SUCCESS_SERVER;
    }
}
