package com.power.pedestals3d.screen;

import com.power.pedestals3d.block.PedestalBlockEntity;
import com.power.pedestals3d.registry.ModMenuTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

public class PedestalMenu extends AbstractContainerMenu {

    private final PedestalBlockEntity blockEntity;
    private final BlockPos pos;

    public PedestalMenu(int windowId, Inventory inv, BlockPos pos, Level level) {
        super(ModMenuTypes.PEDESTAL_MENU.get(), windowId);
        this.pos = pos;
        BlockEntity be = level.getBlockEntity(pos);
        this.blockEntity = (be instanceof PedestalBlockEntity p) ? p : null;
    }

    public PedestalBlockEntity getBlockEntity() {
        return blockEntity;
    }

    public BlockPos getPos() {
        return pos;
    }

    @Override
    public boolean stillValid(Player player) {
        return blockEntity != null &&
               player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) < 64.0;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
