package com.keiba.mc.item;

import com.keiba.mc.block.ModBlocks;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModCreativeTabs {
    private ModCreativeTabs() {}
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, "keiba");

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN = TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.keiba"))
            .icon(() -> new ItemStack(ModItems.HORSE_BOOK.get()))
            .displayItems((params, out) -> {
                out.accept(ModItems.TABLET.get());
                out.accept(ModItems.ADMIN_TABLET.get());
                out.accept(ModItems.BINOCULARS.get());
                out.accept(ModItems.TELESCOPE.get());
                out.accept(ModItems.HORSE_BOOK.get());
                out.accept(ModItems.STUD_BOOK.get());
                out.accept(ModBlocks.TERMINAL_ITEM.get());
                out.accept(ModBlocks.TICKET_MACHINE_ITEM.get());
                out.accept(ModBlocks.NEWSPAPER_STAND_ITEM.get());
                out.accept(ModBlocks.RANCH_DESK_ITEM.get());
                out.accept(ModBlocks.FARRIER_BENCH_ITEM.get());
                out.accept(ModBlocks.WILD_SPAWN_ITEM.get());
                out.accept(ModBlocks.SCOUT_PADDOCK_ITEM.get());
                out.accept(ModBlocks.SLOT_MACHINE_ITEM.get());
                out.accept(ModBlocks.TRAIN_STATION_ITEM.get());
                out.accept(ModBlocks.START_GATE_ITEM.get());
                out.accept(ModBlocks.TRACK_TURF_ITEM.get());
                out.accept(ModBlocks.TRACK_DIRT_ITEM.get());
                out.accept(ModEntityItems.RACE_HORSE_EGG.get());
                out.accept(ModEntityItems.NPC_EGG.get());
            }).build());

    public static void register(IEventBus bus) { TABS.register(bus); }
}
