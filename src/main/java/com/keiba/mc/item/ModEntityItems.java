package com.keiba.mc.item;

import com.keiba.mc.entity.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * エンティティ関連のユーティリティアイテム(スポーンエッグ)。
 * クリエイティブで競走馬・NPCを出すためのもの。KeibaMod から register(modBus) を呼び、
 * ModCreativeTabs(W 担当)の表示項目に RACE_HORSE_EGG / NPC_EGG を加えること。
 * アイテムモデル assets/keiba/models/item/*_spawn_egg.json が必要(docs/MC_ENTITY_NOTES.md
 * 参照)。
 */
public final class ModEntityItems {
    private ModEntityItems() {
    }

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ModEntities.MOD_ID);

    private static Item.Properties itemProperties(String name) {
        return new Item.Properties()
                .setId(ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(ModEntities.MOD_ID, name)));
    }

    public static final DeferredItem<Item> RACE_HORSE_EGG = ITEMS.register("race_horse_spawn_egg",
            () -> new EggItem(ModEntities.RACE_HORSE.get(), itemProperties("race_horse_spawn_egg")));

    /** 既定ロール(厩務員)で湧く。ロールの変更は /keiba コマンドか RaceDirector/TrackBuilder 経由。 */
    public static final DeferredItem<Item> NPC_EGG = ITEMS.register("npc_spawn_egg",
            () -> new EggItem(ModEntities.NPC.get(), itemProperties("npc_spawn_egg")));

    private static final class EggItem extends Item {
        private final EntityType<?> entityType;

        EggItem(EntityType<?> entityType, Properties properties) {
            super(properties);
            this.entityType = entityType;
        }

        @Override
        public InteractionResult useOn(UseOnContext context) {
            if (context.getLevel().isClientSide())
                return InteractionResult.SUCCESS;
            if (!(context.getLevel() instanceof ServerLevel serverLevel))
                return InteractionResult.PASS;
            if (context.getPlayer() == null)
                return InteractionResult.PASS;

            BlockPos pos = context.getClickedPos().relative(context.getClickedFace());
            ItemStack stack = context.getItemInHand();
            entityType.spawn(serverLevel, stack, context.getPlayer(), pos,
                    EntitySpawnReason.SPAWN_ITEM_USE, true, false);
            if (!context.getPlayer().getAbilities().instabuild)
                stack.shrink(1);
            return InteractionResult.SUCCESS;
        }
    }

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
    }
}
