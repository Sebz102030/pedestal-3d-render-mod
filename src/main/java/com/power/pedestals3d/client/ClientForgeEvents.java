package com.power.pedestals3d.client;

import com.power.pedestals3d.PedestalMod;
import com.power.pedestals3d.block.PedestalBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = PedestalMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public class ClientForgeEvents {

    private static long lastSoundAt = 0;

    /**
     * Right-clicking the model floating above a pedestal plays its sound.
     * Right-clicking the pedestal block itself still opens the settings screen.
     */
    @SubscribeEvent
    public static void onUseKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem() || event.getHand() != InteractionHand.MAIN_HAND) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;

        float pt    = mc.getFrameTime();
        Vec3 eye    = mc.player.getEyePosition(pt);
        Vec3 look   = mc.player.getViewVector(pt);
        double reach = mc.gameMode.getPickRange();

        // Whatever Minecraft itself is aiming at; the model must be closer than that
        HitResult vanilla = mc.hitResult;
        if (vanilla != null && vanilla.getType() != HitResult.Type.MISS) {
            reach = Math.min(reach, vanilla.getLocation().distanceTo(eye));
        }

        PedestalBlockEntity hit = null;
        double best = reach;
        for (PedestalBlockEntity be : PedestalBERenderer.RECENTLY_RENDERED.toArray(new PedestalBlockEntity[0])) {
            if (be.isRemoved() || be.getLevel() != mc.level) continue;
            double d = PedestalBERenderer.rayHitModel(be, eye, look, best, pt);
            if (d >= 0 && d <= best) { best = d; hit = be; }
        }
        if (hit == null) return;

        // Don't also place a block or use the held item on whatever is behind the model
        event.setCanceled(true);
        event.setSwingHand(true);

        // Holding the button repeats the click every few ticks; don't spam the sound
        long now = System.currentTimeMillis();
        if (now - lastSoundAt < 300) return;
        lastSoundAt = now;
        SoundPlayer.playClickSound(hit.getSelectedObject(), hit.getBlockPos());
    }
}
