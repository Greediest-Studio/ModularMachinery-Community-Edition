package com.shiver.mmceu.client.preview.world;

import com.shiver.mmceu.client.preview.data.PreviewVoxelGrid;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;

public final class WorldPreviewPlacement {

    public enum State {
        PLACING,
        PLACED
    }

    public enum LayerMode {
        ALL("all"),
        ALL_BELOW("all_below"),
        SINGLE_LAYER("single_layer"),
        ALL_ABOVE("all_above"),
        LAYER_RANGE("layer_range");

        private final String langSuffix;

        LayerMode(String langSuffix) {
            this.langSuffix = langSuffix;
        }

        public String getLangKey() {
            return "mmce.world_preview.layer_mode." + langSuffix;
        }
    }

    public static final double MIN_PLACING_DISTANCE = 4.0;
    public static final double MAX_PLACING_DISTANCE = 128.0;

    private final MachineDefinition machine;
    private State state;
    private BlockPos originPos;
    private EnumFacing facing;
    private int dynamicPatternSize;
    private long tickSnap;
    private int dimensionId;

    private LayerMode layerMode = LayerMode.ALL;
    private int layerPatternY = 0;
    private int layerRangeMinY = 0;
    private int layerRangeMaxY = 0;
    private boolean autoFollowLayer = false;
    private boolean locked = false;

    private double placingDistance = 20.0;
    private boolean snappedToController = false;
    private boolean factory;

    public WorldPreviewPlacement(
            @Nonnull MachineDefinition machine,
            @Nonnull State initialState,
            @Nonnull BlockPos originPos,
            @Nonnull EnumFacing facing,
            int dynamicPatternSize,
            long tickSnap,
            int dimensionId) {
        this.machine = machine;
        this.factory = machine.meta.factoryOnly;
        this.state = initialState;
        this.originPos = originPos;
        this.facing = facing.getAxis().isHorizontal() ? facing : EnumFacing.NORTH;
        this.dynamicPatternSize = Math.max(0, dynamicPatternSize);
        this.tickSnap = tickSnap;
        this.dimensionId = dimensionId;
    }

    @Nonnull
    public MachineDefinition getMachine() {
        return machine;
    }

    @Nonnull
    public State getState() {
        return state;
    }

    public void setState(@Nonnull State state) {
        this.state = state;
    }

    public boolean isPlacing() {
        return state == State.PLACING;
    }

    public boolean isPlaced() {
        return state == State.PLACED;
    }

    @Nonnull
    public BlockPos getOriginPos() {
        return originPos;
    }

    public void setOriginPos(@Nonnull BlockPos originPos) {
        this.originPos = originPos;
    }

    public void nudge(int dx, int dy, int dz) {
        this.originPos = this.originPos.add(dx, dy, dz);
    }

    @Nonnull
    public EnumFacing getFacing() {
        return facing;
    }

    public void setFacing(@Nonnull EnumFacing facing) {
        this.facing = facing.getAxis().isHorizontal() ? facing : EnumFacing.NORTH;
    }

    int projectedSize(net.minecraft.util.ResourceLocation target, int dimension) {
        return dimension == getDimensionId() && machine.meta.id.equals(target) ? getDynamicPatternSize() : -1;
    }

    public int getDynamicPatternSize() {
        return dynamicPatternSize;
    }

    public void setDynamicPatternSize(int dynamicPatternSize) {
        this.dynamicPatternSize = Math.max(0, dynamicPatternSize);
    }

    public long getTickSnap() {
        return tickSnap;
    }

    public void setTickSnap(long tickSnap) {
        this.tickSnap = tickSnap;
    }

    public int getDimensionId() {
        return dimensionId;
    }

    public void setDimensionId(int dimensionId) {
        this.dimensionId = dimensionId;
    }

    @Nonnull
    public LayerMode getLayerMode() {
        return layerMode;
    }

    public void setLayerMode(@Nonnull LayerMode layerMode) {
        this.layerMode = layerMode;
    }

    public int getLayerPatternY() {
        return layerPatternY;
    }

    public void setLayerPatternY(int layerPatternY) {
        this.layerPatternY = layerPatternY;
    }

    public int getLayerRangeMinY() {
        return layerRangeMinY;
    }

    public int getLayerRangeMaxY() {
        return layerRangeMaxY;
    }

    public void setLayerRange(int minPatternY, int maxPatternY) {
        if (minPatternY <= maxPatternY) {
            this.layerRangeMinY = minPatternY;
            this.layerRangeMaxY = maxPatternY;
        } else {
            this.layerRangeMinY = maxPatternY;
            this.layerRangeMaxY = minPatternY;
        }
    }

    public boolean isAutoFollowLayer() {
        return autoFollowLayer;
    }

    public void setAutoFollowLayer(boolean autoFollowLayer) {
        this.autoFollowLayer = autoFollowLayer;
        if (autoFollowLayer) {
            this.layerMode = LayerMode.ALL_BELOW;
        }
    }

    public boolean isLocked() {
        return locked;
    }

    public void setLocked(boolean locked) {
        this.locked = locked;
    }

    public double getPlacingDistance() {
        return placingDistance;
    }

    public void setPlacingDistance(double distance) {
        this.placingDistance = MathHelper.clamp(distance, MIN_PLACING_DISTANCE, MAX_PLACING_DISTANCE);
    }

    public void adaptPlacingDistance(@Nonnull PreviewVoxelGrid grid) {
        BlockPos size = grid.getSize();
        int maxDim = Math.max(size.getX(), Math.max(size.getY(), size.getZ()));
        double adaptive = Math.max(20.0, maxDim * 0.85);
        this.placingDistance = MathHelper.clamp(adaptive, 20.0, MAX_PLACING_DISTANCE);
    }

    public boolean isSnappedToController() {
        return snappedToController;
    }

    public void setSnappedToController(boolean snappedToController) {
        this.snappedToController = snappedToController;
    }

    boolean isFactory() {
        return factory;
    }

    boolean snapTo(com.shiver.mmceu.machine.BlockController controller, EnumFacing facing, BlockPos pos) {
        boolean changed = factory != controller.isFactory() || this.facing != facing;
        factory = controller.isFactory();
        this.facing = facing;
        originPos = pos;
        snappedToController = true;
        return changed;
    }

    public void clampLayerToGrid(@Nonnull PreviewVoxelGrid grid) {
        int minY = grid.getPatternMin().getY();
        int maxY = grid.getPatternMax().getY();
        this.layerPatternY = MathHelper.clamp(this.layerPatternY, minY, maxY);
        this.layerRangeMinY = MathHelper.clamp(this.layerRangeMinY, minY, maxY);
        this.layerRangeMaxY = MathHelper.clamp(this.layerRangeMaxY, this.layerRangeMinY, maxY);
    }

    public void cycleLayerMode(@Nullable PreviewVoxelGrid grid) {
        int minY = grid != null ? grid.getPatternMin().getY() : 0;
        int maxY = grid != null ? grid.getPatternMax().getY() : 0;

        if (autoFollowLayer) {
            autoFollowLayer = false;
            layerMode = LayerMode.ALL_ABOVE;
            layerPatternY = MathHelper.clamp(layerPatternY, minY, maxY);
            return;
        }
        switch (layerMode) {
            case ALL -> {
                layerMode = LayerMode.ALL_BELOW;
                layerPatternY = MathHelper.clamp(layerPatternY, minY, maxY);
            }
            case ALL_BELOW -> {
                layerMode = LayerMode.SINGLE_LAYER;
                layerPatternY = MathHelper.clamp(layerPatternY, minY, maxY);
            }
            case SINGLE_LAYER -> {
                autoFollowLayer = true;
                layerMode = LayerMode.ALL_BELOW;
                layerPatternY = MathHelper.clamp(layerPatternY, minY, maxY);
            }
            case ALL_ABOVE -> {
                layerMode = LayerMode.LAYER_RANGE;
                int span = Math.max(0, Math.min(3, maxY - minY));
                layerRangeMinY = MathHelper.clamp(layerPatternY, minY, maxY);
                layerRangeMaxY = MathHelper.clamp(layerRangeMinY + span, layerRangeMinY, maxY);
            }
            case LAYER_RANGE -> {
                layerMode = LayerMode.ALL;
                autoFollowLayer = false;
            }
        }
    }

    public void stepLayerY(int delta, @Nullable PreviewVoxelGrid grid) {
        int minY = grid != null ? grid.getPatternMin().getY() : Integer.MIN_VALUE;
        int maxY = grid != null ? grid.getPatternMax().getY() : Integer.MAX_VALUE;

        if (autoFollowLayer) {
            autoFollowLayer = false;
        }
        if (layerMode == LayerMode.ALL) {
            layerMode = LayerMode.ALL_BELOW;
            layerPatternY = delta < 0 ? maxY : minY;
            layerPatternY = MathHelper.clamp(layerPatternY + delta, minY, maxY);
            return;
        }
        if (layerMode == LayerMode.LAYER_RANGE) {
            int span = Math.max(0, layerRangeMaxY - layerRangeMinY);
            int nextMin = MathHelper.clamp(layerRangeMinY + delta, minY, Math.max(minY, maxY - span));
            layerRangeMinY = nextMin;
            layerRangeMaxY = MathHelper.clamp(nextMin + span, nextMin, maxY);
            layerPatternY = nextMin;
            return;
        }
        layerPatternY = MathHelper.clamp(layerPatternY + delta, minY, maxY);
    }

    public int getRenderOriginX() {
        return originPos.getX();
    }

    public int getRenderOriginY(int yOffset) {
        return originPos.getY() - yOffset;
    }

    public int getRenderOriginZ() {
        return originPos.getZ();
    }

    @Nonnull
    public BlockPos getRenderOrigin(int yOffset) {
        return new BlockPos(originPos.getX(), originPos.getY() - yOffset, originPos.getZ());
    }

    public int getWorldMinX(@Nonnull PreviewVoxelGrid grid) {
        return originPos.getX() + grid.getPatternMin().getX();
    }

    public int getWorldMinY(@Nonnull PreviewVoxelGrid grid) {
        return originPos.getY() + grid.getPatternMin().getY();
    }

    public int getWorldMinZ(@Nonnull PreviewVoxelGrid grid) {
        return originPos.getZ() + grid.getPatternMin().getZ();
    }

    public int getWorldMaxX(@Nonnull PreviewVoxelGrid grid) {
        return originPos.getX() + grid.getPatternMax().getX();
    }

    public int getWorldMaxY(@Nonnull PreviewVoxelGrid grid) {
        return originPos.getY() + grid.getPatternMax().getY();
    }

    public int getWorldMaxZ(@Nonnull PreviewVoxelGrid grid) {
        return originPos.getZ() + grid.getPatternMax().getZ();
    }

    public int getEffectiveMinGridY(@Nonnull PreviewVoxelGrid grid) {
        int yOff = grid.getYOffset();
        return switch (layerMode) {
            case ALL, ALL_BELOW -> grid.getWorldMin().getY();
            case SINGLE_LAYER, ALL_ABOVE -> layerPatternY + yOff;
            case LAYER_RANGE -> layerRangeMinY + yOff;
        };
    }

    public int getEffectiveMaxGridY(@Nonnull PreviewVoxelGrid grid) {
        int yOff = grid.getYOffset();
        return switch (layerMode) {
            case ALL, ALL_ABOVE -> grid.getWorldMax().getY();
            case SINGLE_LAYER, ALL_BELOW -> layerPatternY + yOff;
            case LAYER_RANGE -> layerRangeMaxY + yOff;
        };
    }

    public boolean isGridYVisible(int gridY, @Nonnull PreviewVoxelGrid grid) {
        return gridY >= getEffectiveMinGridY(grid) && gridY <= getEffectiveMaxGridY(grid);
    }

    @Nonnull
    public static BlockPos computeBottomCenterOrigin(@Nonnull BlockPos targetBasePos, @Nonnull PreviewVoxelGrid grid) {
        return computeBottomCenterOrigin(targetBasePos, grid, grid.getRotation());
    }

    @Nonnull
    public static BlockPos computeBottomCenterOrigin(
            @Nonnull BlockPos targetBasePos, @Nonnull PreviewVoxelGrid grid, @Nonnull EnumFacing targetFacing) {
        BlockPos pMin = grid.getPatternMin();
        BlockPos pMax = grid.getPatternMax();
        int minX = pMin.getX();
        int maxX = pMax.getX();
        int minZ = pMin.getZ();
        int maxZ = pMax.getZ();

        int cwTurns = clockwiseQuarterTurns(grid.getRotation(), targetFacing);
        int rotMinX, rotMaxX, rotMinZ, rotMaxZ;
        switch (cwTurns) {
            case 1 -> {
                rotMinX = -maxZ;
                rotMaxX = -minZ;
                rotMinZ = minX;
                rotMaxZ = maxX;
            }
            case 2 -> {
                rotMinX = -maxX;
                rotMaxX = -minX;
                rotMinZ = -maxZ;
                rotMaxZ = -minZ;
            }
            case 3 -> {
                rotMinX = minZ;
                rotMaxX = maxZ;
                rotMinZ = -maxX;
                rotMaxZ = -minX;
            }
            default -> {
                rotMinX = minX;
                rotMaxX = maxX;
                rotMinZ = minZ;
                rotMaxZ = maxZ;
            }
        }

        int centerX = rotMinX + (rotMaxX - rotMinX) / 2;
        int centerZ = rotMinZ + (rotMaxZ - rotMinZ) / 2;
        return new BlockPos(
                targetBasePos.getX() - centerX, targetBasePos.getY() - pMin.getY(), targetBasePos.getZ() - centerZ);
    }

    @Nonnull
    public static EnumFacing getLookDominantAxis(float yawDegrees, float pitchDegrees) {
        double yawRad = Math.toRadians(yawDegrees);
        double pitchRad = Math.toRadians(pitchDegrees);
        double cosPitch = Math.cos(pitchRad);
        double lx = -Math.sin(yawRad) * cosPitch;
        double ly = -Math.sin(pitchRad);
        double lz = Math.cos(yawRad) * cosPitch;

        double ax = Math.abs(lx);
        double ay = Math.abs(ly);
        double az = Math.abs(lz);

        if (ay >= ax && ay >= az) {
            return ly >= 0.0 ? EnumFacing.UP : EnumFacing.DOWN;
        }
        if (ax >= az) {
            return lx >= 0.0 ? EnumFacing.EAST : EnumFacing.WEST;
        }
        return lz >= 0.0 ? EnumFacing.SOUTH : EnumFacing.NORTH;
    }

    public static int clockwiseQuarterTurns(@Nonnull EnumFacing from, @Nonnull EnumFacing to) {
        if (!from.getAxis().isHorizontal() || !to.getAxis().isHorizontal()) {
            return 0;
        }
        EnumFacing cur = from;
        for (int i = 0; i < 4; i++) {
            if (cur == to) {
                return i;
            }
            cur = cur.rotateY();
        }
        return 0;
    }
}
