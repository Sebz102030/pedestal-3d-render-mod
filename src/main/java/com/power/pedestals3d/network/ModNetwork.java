package com.power.pedestals3d.network;

import com.power.pedestals3d.PedestalMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

public class ModNetwork {

    private static final String PROTOCOL_VERSION = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(PedestalMod.MOD_ID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals);

    private static int id = 0;

    public static void register() {
        CHANNEL.registerMessage(id++, UpdatePedestalPacket.class,
                UpdatePedestalPacket::encode,
                UpdatePedestalPacket::decode,
                UpdatePedestalPacket::handle);
    }
}
