package com.power.pedestals3d.block;

import com.power.pedestals3d.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class PedestalBlockEntity extends BlockEntity {

    private String selectedObject  = "";
    private String labelText       = "";
    private boolean showLabel      = false;   // name above the model, off by default

    /**
     * Client only: set by the renderer so the game knows how far the model reaches.
     * Without it Minecraft hides the model as soon as the block itself leaves the screen.
     */
    public static java.util.function.Function<PedestalBlockEntity, net.minecraft.world.phys.AABB> renderBounds;

    // Client only: cached result of the "is something in the way" check
    public long    occlusionCheckedAt = Long.MIN_VALUE;
    public double  occlusionCamX, occlusionCamY, occlusionCamZ;
    public boolean occluded;

    /**
     * Horizontal facing stored when the pedestal is placed.
     * Used when model_data.json rotation.fixed_y = "facing".
     * Stored as the cardinal direction the PLAYER was looking (opposite = front of object).
     * Values: 0=SOUTH, 90=WEST, 180=NORTH, 270=EAST (matching vanilla yRot conventions)
     */
    private float placementFacingYaw = 0f;

    // Client-side spin accumulator (degrees, wraps at 360)
    private float rotationAngle = 0f;

    public PedestalBlockEntity(BlockPos pos, BlockState blockState) {
        super(ModBlockEntities.PEDESTAL_BE.get(), pos, blockState);
    }

    // -------------------------------------------------------------------------
    // Tick
    // -------------------------------------------------------------------------

    public static void tick(Level level, BlockPos pos, BlockState state, PedestalBlockEntity be) {
        if (level.isClientSide()) {
            be.rotationAngle = (be.rotationAngle + 1.0f) % 360f;
        }
    }

    // -------------------------------------------------------------------------
    // Getters / Setters
    // -------------------------------------------------------------------------

    public String getSelectedObject()    { return selectedObject; }
    public String getLabelText()         { return labelText; }
    public boolean isShowLabel()         { return showLabel; }
    public float  getRotationAngle()     { return rotationAngle; }
    public float  getPlacementFacingYaw(){ return placementFacingYaw; }

    public void setSelectedObject(String name) {
        this.selectedObject = name;
        markDirtyAndSync();
    }

    public void setLabelText(String text) {
        this.labelText = text;
        markDirtyAndSync();
    }

    public void setShowLabel(boolean show) {
        this.showLabel = show;
        markDirtyAndSync();
    }

    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox() {
        return renderBounds != null ? renderBounds.apply(this) : super.getRenderBoundingBox();
    }

    public void setPlacementFacingYaw(float yaw) {
        this.placementFacingYaw = yaw;
        markDirtyAndSync();
    }

    private void markDirtyAndSync() {
        setChanged();
        if (level != null && !level.isClientSide()) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    // -------------------------------------------------------------------------
    // NBT
    // -------------------------------------------------------------------------

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putString("selected_object", selectedObject);
        tag.putString("label_text", labelText);
        tag.putBoolean("show_label", showLabel);
        tag.putFloat("placement_yaw", placementFacingYaw);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        selectedObject       = tag.getString("selected_object");
        labelText            = tag.getString("label_text");
        showLabel            = tag.getBoolean("show_label");   // missing in old saves -> false
        placementFacingYaw   = tag.contains("placement_yaw") ? tag.getFloat("placement_yaw") : 0f;
    }

    // -------------------------------------------------------------------------
    // Sync
    // -------------------------------------------------------------------------

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt) {
        CompoundTag tag = pkt.getTag();
        if (tag != null) load(tag);
    }
}
