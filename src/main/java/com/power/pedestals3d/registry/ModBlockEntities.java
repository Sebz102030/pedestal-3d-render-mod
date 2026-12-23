package com.power.pedestals3d.registry;

import com.power.pedestals3d.PedestalMod;
import com.power.pedestals3d.block.PedestalBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, PedestalMod.MOD_ID);

    public static final RegistryObject<BlockEntityType<PedestalBlockEntity>> PEDESTAL_BE =
            BLOCK_ENTITIES.register("pedestal",
                    () -> BlockEntityType.Builder
                            .of(PedestalBlockEntity::new, ModBlocks.PEDESTAL.get())
                            .build(null));
}
