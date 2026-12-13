package com.keiba.mc.entity;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.Mob;
import net.neoforged.neoforge.client.registries.DependentDeferredRegister;
import com.keiba.mc.client.render.RaceHorseRenderer;
import com.keiba.mc.client.render.KeibaNpcRenderer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** エンティティ登録(競走馬・NPC)。KeibaMod から register(modBus) と onAttributes の購読を行う。 */
public final class ModEntities {
    private ModEntities() {
    }

    public static final String MOD_ID = "keiba";

    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE,
            MOD_ID);
    public static final DependentDeferredRegister.EntityRenderers ENTITY_RENDERERS = DependentDeferredRegister
            .createEntityRenderers(MOD_ID);

    /**
     * 競走馬。幅は素の馬と同じ(1.396)、高さは首を上げた姿に合わせて1.9。体格スケールは RaceHorseEntity#getScale が掛ける。
     */
    public static final DeferredHolder<EntityType<?>, EntityType<RaceHorseEntity>> RACE_HORSE = ENTITIES.register(
            "race_horse",
            () -> EntityType.Builder.of(RaceHorseEntity::new, MobCategory.CREATURE)
                    .sized(1.3964844F, 1.9F)
                    .eyeHeight(1.75F)
                    .passengerAttachments(1.44375F)
                    .clientTrackingRange(10)
                    .updateInterval(1)
                    .build(net.minecraft.resources.ResourceKey.create(Registries.ENTITY_TYPE,
                            net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "race_horse"))));

    /** 調教師・騎手・厩務員・場内係員。 */
    public static final DeferredHolder<EntityType<?>, EntityType<KeibaNpcEntity>> NPC = ENTITIES.register("npc",
            () -> EntityType.Builder.of(KeibaNpcEntity::new, MobCategory.MISC)
                    .sized(0.6F, 1.8F)
                    .ridingOffset(-0.7F)
                    .clientTrackingRange(10)
                    .updateInterval(1)
                    .build(net.minecraft.resources.ResourceKey.create(Registries.ENTITY_TYPE,
                            net.minecraft.resources.Identifier.fromNamespaceAndPath(MOD_ID, "npc"))));

    static {
        ENTITY_RENDERERS.registerRenderer(RACE_HORSE, RaceHorseRenderer::new);
        ENTITY_RENDERERS.registerRenderer(NPC, KeibaNpcRenderer::new);
    }

    public static void register(IEventBus bus) {
        ENTITIES.register(bus);
        ENTITY_RENDERERS.register(bus);
    }

    /** modEventBus.addListener(ModEntities::onAttributes) */
    public static void onAttributes(EntityAttributeCreationEvent e) {
        e.put(RACE_HORSE.get(), horseAttributes());
        e.put(NPC.get(), npcAttributes());
    }

    private static AttributeSupplier horseAttributes() {
        return AbstractHorse.createBaseHorseAttributes()
                .add(Attributes.MAX_HEALTH, 30.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3375)
                .add(Attributes.JUMP_STRENGTH, 0.7)
                .add(Attributes.FOLLOW_RANGE, 32.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .build();
    }

    private static AttributeSupplier npcAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.28)
                .add(Attributes.FOLLOW_RANGE, 32.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .build();
    }
}
