package com.power.pedestals3d.client;

import com.power.pedestals3d.PedestalMod;
import com.power.pedestals3d.registry.ModMenuTypes;
import com.power.pedestals3d.screen.PedestalScreen;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = PedestalMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class ClientSetup {

    /** Loads the lit shader from assets/pedestals3d/shaders/core/pedestal_lit.* */
    @SubscribeEvent
    public static void onRegisterShaders(net.minecraftforge.client.event.RegisterShadersEvent event) {
        try {
            event.registerShader(new net.minecraft.client.renderer.ShaderInstance(event.getResourceProvider(),
                            new net.minecraft.resources.ResourceLocation(PedestalMod.MOD_ID, "pedestal_lit"),
                            com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL),
                    shader -> PedestalBERenderer.litShader = shader);
        } catch (java.io.IOException e) {
            System.out.println("[PedestalMod] Could not load the lit shader, models will use flat lighting: " + e);
        }
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() ->
                MenuScreens.register(ModMenuTypes.PEDESTAL_MENU.get(), PedestalScreen::new));
        com.power.pedestals3d.block.PedestalBlockEntity.renderBounds = PedestalBERenderer::renderBounds;
    }
}
