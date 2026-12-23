package com.power.pedestals3d.network;

import com.power.pedestals3d.block.PedestalBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class UpdatePedestalPacket {

    private final BlockPos pos;
    private final String selectedObject;
    private final String labelText;
    private final boolean showLabel;

    public UpdatePedestalPacket(BlockPos pos, String selectedObject, String labelText, boolean showLabel) {
        this.showLabel      = showLabel;
        this.pos            = pos;
        this.selectedObject = selectedObject;
        this.labelText      = labelText;
    }

    public static void encode(UpdatePedestalPacket msg, FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeUtf(msg.selectedObject, 256);
        buf.writeUtf(msg.labelText, 512);
        buf.writeBoolean(msg.showLabel);
    }

    public static UpdatePedestalPacket decode(FriendlyByteBuf buf) {
        BlockPos pos  = buf.readBlockPos();
        String obj    = buf.readUtf(256);
        String label  = buf.readUtf(512);
        boolean show  = buf.readBoolean();
        return new UpdatePedestalPacket(pos, obj, label, show);
    }

    public static void handle(UpdatePedestalPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player == null) return;
            BlockEntity be = player.level().getBlockEntity(msg.pos);
            // Ignore edits from players who are not standing at this pedestal
            if (player.distanceToSqr(msg.pos.getX() + 0.5, msg.pos.getY() + 0.5, msg.pos.getZ() + 0.5) > 64.0) return;
            if (be instanceof PedestalBlockEntity pedestal) {
                pedestal.setSelectedObject(msg.selectedObject);
                pedestal.setLabelText(msg.labelText);
                pedestal.setShowLabel(msg.showLabel);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
