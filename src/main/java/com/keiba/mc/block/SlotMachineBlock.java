package com.keiba.mc.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * カジノのスロット台(幅1・高さ2のブロック)。バベルの塔のカジノ階に、建築プランが並べる。
 * 下段(half=lower)にボタン・コイントレイ・レバー、上段(half=upper)にリール窓と、上部の台番号の看板(num)。vip=true は紫の台。
 * 右クリックの反応は、ほかのカジノ設備と同じ「点」(BabelPlan の slot:階:番号)が受け持つので、ここでは何もしない。
 * 壊せない(管理者のクリエイティブだけ)。見た目は assets/keiba/models/block/slot_*.json(tools/gen_assets11.py が作る)。
 * UNVERIFIED: この環境では Minecraft/NeoForge に対してコンパイルしていない。
 */
public class SlotMachineBlock extends Block {
    public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    public static final IntegerProperty NUM = IntegerProperty.create("num", 0, 24);
    public static final BooleanProperty VIP = BooleanProperty.create("vip");
    private static final VoxelShape SHAPE = Block.box(1, 0, 1, 15, 16, 15);

    public SlotMachineBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(HALF, DoubleBlockHalf.LOWER).setValue(NUM, 0).setValue(VIP, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING, HALF, NUM, VIP);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation r) {
        return state.setValue(FACING, r.rotate(state.getValue(FACING)));
    }
}
