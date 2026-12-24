package github.kasuminova.mmce.client.preview.data;

import com.cleanroommc.client.util.world.DummyWorld;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Biomes;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.Biome;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Lock-free, zero-chunk {@link IBlockAccess} backed directly by {@link PreviewVoxelGrid}.
 * <p>
 * Supports lightweight Y-filtered views for single-layer slicing and build-up cap compilation
 * without copying any voxel data, plus a lazy {@link World} adapter for rare mod blocks/TESRs
 * that strictly require {@code world instanceof World}.
 */
public class PreviewBlockAccess implements IBlockAccess {
    public static final int FULL_BRIGHT_LIGHT = 0x00F000F0;

    private static final IBlockState AIR = Blocks.AIR.getDefaultState();

    protected final PreviewVoxelGrid grid;
    protected final int              minWorldY;
    protected final int              maxWorldY;

    @Nullable
    private volatile World lazyWorldAdapter;

    public PreviewBlockAccess(@Nonnull PreviewVoxelGrid grid) {
        this(grid, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    public PreviewBlockAccess(@Nonnull PreviewVoxelGrid grid, int minWorldY, int maxWorldY) {
        this.grid = grid;
        this.minWorldY = minWorldY;
        this.maxWorldY = maxWorldY;
    }

    @Nonnull
    public PreviewVoxelGrid getGrid() {
        return grid;
    }

    public int getMinWorldY() {
        return minWorldY;
    }

    public int getMaxWorldY() {
        return maxWorldY;
    }

    /**
     * Returns a zero-copy view exposing only the single layer {@code wy == targetWorldY}.
     */
    @Nonnull
    public PreviewBlockAccess sliceView(int targetWorldY) {
        return new PreviewBlockAccess(grid, targetWorldY, targetWorldY);
    }

    /**
     * Returns a zero-copy view exposing all layers {@code wy <= maxVisibleWorldY}
     * (blocks above are treated as air so top faces of the cut layer render cleanly).
     */
    @Nonnull
    public PreviewBlockAccess clampedView(int maxVisibleWorldY) {
        return new PreviewBlockAccess(grid, Integer.MIN_VALUE, maxVisibleWorldY);
    }

    /**
     * Returns a zero-copy view exposing all layers {@code wy >= minVisibleWorldY}
     * (blocks below are treated as air so bottom faces of the cut layer render cleanly).
     */
    @Nonnull
    public PreviewBlockAccess clampedBottomView(int minVisibleWorldY) {
        return new PreviewBlockAccess(grid, minVisibleWorldY, Integer.MAX_VALUE);
    }

    public boolean isYVisible(int wy) {
        return wy >= minWorldY && wy <= maxWorldY;
    }

    @Nullable
    @Override
    public TileEntity getTileEntity(@Nonnull BlockPos pos) {
        int y = pos.getY();
        if (y < minWorldY || y > maxWorldY) {
            return null;
        }
        return grid.getTileEntity(pos.getX(), y, pos.getZ());
    }

    @Override
    @SideOnly(Side.CLIENT)
    public int getCombinedLight(@Nonnull BlockPos pos, int lightValue) {
        return FULL_BRIGHT_LIGHT;
    }

    @Nonnull
    @Override
    public IBlockState getBlockState(@Nonnull BlockPos pos) {
        int y = pos.getY();
        if (y < minWorldY || y > maxWorldY) {
            return AIR;
        }
        return grid.getBlockState(pos.getX(), y, pos.getZ());
    }

    @Override
    public boolean isAirBlock(@Nonnull BlockPos pos) {
        IBlockState state = getBlockState(pos);
        return state == AIR || state.getBlock().isAir(state, this, pos);
    }

    @Nonnull
    @Override
    @SideOnly(Side.CLIENT)
    public Biome getBiome(@Nonnull BlockPos pos) {
        return Biomes.PLAINS;
    }

    @Override
    public int getStrongPower(@Nonnull BlockPos pos, @Nonnull EnumFacing direction) {
        return 0;
    }

    @Nonnull
    @Override
    @SideOnly(Side.CLIENT)
    public WorldType getWorldType() {
        return WorldType.FLAT;
    }

    @Override
    public boolean isSideSolid(@Nonnull BlockPos pos, @Nonnull EnumFacing side, boolean _default) {
        IBlockState state = getBlockState(pos);
        if (state == AIR) {
            return false;
        }
        try {
            return state.isSideSolid(this, pos, side);
        } catch (Throwable ignored) {
            return _default;
        }
    }

    /**
     * Lazily creates a lightweight {@link World} proxy backed directly by this {@link PreviewBlockAccess}.
     * No chunks are ever allocated or populated.
     */
    @Nonnull
    public World getOrCreateDummyWorld() {
        World existing = lazyWorldAdapter;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            existing = lazyWorldAdapter;
            if (existing == null) {
                existing = new PreviewDummyWorldAdapter(this);
                lazyWorldAdapter = existing;
            }
            return existing;
        }
    }

    /**
     * Lightweight {@link DummyWorld} proxy delegating all block and TE queries directly to {@link PreviewBlockAccess}
     * without allocating any chunks.
     */
    public static final class PreviewDummyWorldAdapter extends DummyWorld {
        private final PreviewBlockAccess access;

        public PreviewDummyWorldAdapter(@Nonnull PreviewBlockAccess access) {
            super();
            this.access = access;
        }

        @Nonnull
        @Override
        public IBlockState getBlockState(@Nonnull BlockPos pos) {
            return access.getBlockState(pos);
        }

        @Nullable
        @Override
        public TileEntity getTileEntity(@Nonnull BlockPos pos) {
            return access.getTileEntity(pos);
        }

        @Override
        public boolean isAirBlock(@Nonnull BlockPos pos) {
            return access.isAirBlock(pos);
        }

        @Override
        public int getCombinedLight(@Nonnull BlockPos pos, int lightValue) {
            return FULL_BRIGHT_LIGHT;
        }

        @Nonnull
        @Override
        public Biome getBiome(@Nonnull BlockPos pos) {
            return Biomes.PLAINS;
        }

        @Override
        public boolean isSideSolid(@Nonnull BlockPos pos, @Nonnull EnumFacing side, boolean _default) {
            return access.isSideSolid(pos, side, _default);
        }

        @Override
        public boolean setBlockState(@Nonnull BlockPos pos, @Nonnull IBlockState newState, int flags) {
            return false;
        }
    }
}
