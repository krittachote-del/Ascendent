package com.example.ascendant;

import com.example.ascendant.entity.AscendantEntity;
import com.example.ascendant.item.VoidBladeItem;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

@Mod(AscendantMod.MODID)
public class AscendantMod {
    public static final String MODID = "ascendant";

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MODID);

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, MODID);

    public static final RegistryObject<EntityType<AscendantEntity>> ASCENDANT =
            ENTITY_TYPES.register("ascendant", () -> EntityType.Builder
                    .of(AscendantEntity::new, MobCategory.MONSTER)
                    .sized(2.5F, 6.5F)
                    .fireImmune()
                    .build(MODID + ":ascendant"));

    public static final RegistryObject<Item> ASCENDANT_SPAWN_EGG =
            ITEMS.register("ascendant_spawn_egg", () -> new ForgeSpawnEggItem(
                    ASCENDANT, 0xFFFFFF, 0x000000, new Item.Properties()));

    public static final RegistryObject<Item> VOID_BLADE =
            ITEMS.register("void_blade", () -> new VoidBladeItem(new Item.Properties().stacksTo(1)));

    public AscendantMod() {
        IEventBus bus = FMLJavaModLoadingContext.get().getModEventBus();
        ENTITY_TYPES.register(bus);
        ITEMS.register(bus);
        bus.addListener(this::onEntityAttributes);
    }

    private void onEntityAttributes(EntityAttributeCreationEvent event) {
        event.put(ASCENDANT.get(), AscendantEntity.createAttributes().build());
    }
}
