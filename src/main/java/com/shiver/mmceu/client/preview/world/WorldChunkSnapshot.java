package com.shiver.mmceu.client.preview.world;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.client.preview.data.PreviewSubChunk;
import com.shiver.mmceu.client.preview.data.PreviewVoxelGrid;
import com.shiver.mmceu.structure.validation.WorldStructureAccess;
import it.unimi.dsi.fastutil.ints.Int2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.Arrays;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

public final class WorldChunkSnapshot {

    public static final int PADDED_DIM = 18;
    public static final int PADDED_SLICE = PADDED_DIM * PADDED_DIM;
    public static final int PADDED_VOLUME = PADDED_DIM * PADDED_DIM * PADDED_DIM;

    private static final int ALL_LAYERS = -1;
    private static final IBlockState AIR = Blocks.AIR.getDefaultState();

    private final int worldOriginX;
    private final int worldOriginY;
    private final int worldOriginZ;
    private final int minLocalY;
    private final int yCount;

    private final IBlockState[] paddedStates;
    private final boolean hasUnloadedInnerBlocks;

    @Nullable
    private final TileChecks primaryChecks;

    @Nullable
    private final TileChecks neighborChecks;

    private static final class TileChecks {
        Int2ObjectOpenHashMap<NBTTagCompound> nbt;
        Int2BooleanOpenHashMap advanced;

        @Nullable
        Boolean result(int key) {
            return advanced != null && advanced.containsKey(key) ? advanced.get(key) : null;
        }
    }

    private WorldChunkSnapshot(int x, int y, int z, int minLocalY, int yCount) {
        worldOriginX = x;
        worldOriginY = y;
        worldOriginZ = z;
        this.minLocalY = minLocalY;
        this.yCount = yCount;
        paddedStates = new IBlockState[yCount * PADDED_SLICE];
        Arrays.fill(paddedStates, AIR);
        hasUnloadedInnerBlocks = false;
        primaryChecks = neighborChecks = null;
    }

    private WorldChunkSnapshot(
            World world,
            PreviewVoxelGrid grid,
            PreviewSubChunk section,
            int renderOriginX,
            int renderOriginY,
            int renderOriginZ,
            int layer,
            int minLy,
            int maxLy) {
        worldOriginX = renderOriginX + section.originX;
        worldOriginY = renderOriginY + section.originY;
        worldOriginZ = renderOriginZ + section.originZ;
        minLocalY = minLy;
        yCount = maxLy - minLy + 1;
        paddedStates = new IBlockState[yCount * PADDED_SLICE];
        hasUnloadedInnerBlocks =
                captureBlockStatesYRange(world, paddedStates, worldOriginX, worldOriginY, worldOriginZ, minLy, maxLy);
        primaryChecks = captureTileChecks(world, grid, section, layer, 0, false);

        // Only a one-sided slice needs a second set of checks for vertical face culling.
        if (yCount == 2) {
            int adjacentY = section.originY + (layer == minLy ? maxLy : minLy);
            PreviewSubChunk adjacent =
                    grid.getSection(section.secX, adjacentY >> PreviewSubChunk.SECTION_SHIFT, section.secZ);
            neighborChecks = adjacent == null
                    ? null
                    : captureTileChecks(
                            world,
                            grid,
                            adjacent,
                            adjacentY & PreviewSubChunk.SECTION_MASK,
                            adjacent.originY - section.originY,
                            true);
        } else {
            neighborChecks = null;
        }
    }

    public static int paddedIndex(int lx, int ly, int lz) {
        return (ly + 1) * PADDED_SLICE + (lz + 1) * PADDED_DIM + (lx + 1);
    }

    private int indexFor(int lx, int ly, int lz) {
        return (ly - minLocalY) * PADDED_SLICE + (lz + 1) * PADDED_DIM + (lx + 1);
    }

    @Nonnull
    public static WorldChunkSnapshot capture(
            @Nonnull World world,
            @Nonnull PreviewVoxelGrid grid,
            @Nonnull PreviewSubChunk section,
            int renderOriginX,
            int renderOriginY,
            int renderOriginZ) {
        return new WorldChunkSnapshot(
                world, grid, section, renderOriginX, renderOriginY, renderOriginZ, ALL_LAYERS, -1, 16);
    }

    @Nonnull
    public static WorldChunkSnapshot captureSingleLayer(
            @Nonnull World world,
            @Nonnull PreviewVoxelGrid grid,
            @Nonnull PreviewSubChunk section,
            int ly,
            boolean includeBelowY,
            boolean includeAboveY,
            int renderOriginX,
            int renderOriginY,
            int renderOriginZ) {
        return new WorldChunkSnapshot(
                world,
                grid,
                section,
                renderOriginX,
                renderOriginY,
                renderOriginZ,
                ly,
                includeBelowY ? ly - 1 : ly,
                includeAboveY ? ly + 1 : ly);
    }

    @Nullable
    private TileChecks captureTileChecks(
            World world,
            PreviewVoxelGrid grid,
            PreviewSubChunk section,
            int layer,
            int sectionOffsetY,
            boolean neighbor) {
        if (!section.hasNbtOrAdvancedCheck()) return null;
        TileChecks checks = new TileChecks();
        WorldStructureAccess access = null;
        BlockPos.MutableBlockPos lookupPos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos worldPos = new BlockPos.MutableBlockPos();
        int firstWord = layer == ALL_LAYERS ? 0 : layer << 2;
        int endWord = layer == ALL_LAYERS ? 64 : firstWord + 4;
        for (int word = firstWord; word < endWord; word++) {
            long mask = section.getNonEmptyMaskWord(word);
            while (mask != 0L) {
                int idx = (word << 6) + Long.numberOfTrailingZeros(mask);
                mask &= mask - 1L;
                int lx = PreviewSubChunk.localX(idx);
                int ly = PreviewSubChunk.localY(idx);
                int lz = PreviewSubChunk.localZ(idx);
                // Grid lookups use the source section. Snapshot coordinates stay relative to the primary section.
                int snapshotY = ly + sectionOffsetY;
                IBlockState state = paddedStates[indexFor(lx, snapshotY, lz)];
                if (state == null || state.getBlock() == Blocks.AIR) continue;

                BlockMatcher matcher = grid.getPrimaryBlockInformationAtGridPos(
                        section.originX + lx, section.originY + ly, section.originZ + lz, lookupPos);
                if (matcher == null || !(matcher.requiresTileNbt() || matcher.hasPredicate())) continue;
                int x = worldOriginX + lx;
                int y = worldOriginY + snapshotY;
                int z = worldOriginZ + lz;
                if (y < 0 || y >= 256) continue;
                Chunk chunk = world.getChunkProvider().getLoadedChunk(x >> 4, z >> 4);
                if (chunk == null) continue;

                int key = neighbor ? (lz << 4) | lx : idx;
                worldPos.setPos(x, y, z);
                NBTTagCompound tag = readTileEntityNbtSafe(chunk, worldPos);
                if (tag != null) {
                    if (checks.nbt == null) checks.nbt = new Int2ObjectOpenHashMap<>(layer == ALL_LAYERS ? 8 : 4);
                    checks.nbt.put(key, tag);
                }
                if (matcher.hasPredicate()) {
                    if (checks.advanced == null) checks.advanced = new Int2BooleanOpenHashMap(4);
                    if (access == null) access = new WorldStructureAccess(world);
                    boolean ok = matcher.match(access, x, y, z, state, tag) == null;
                    checks.advanced.put(key, ok);
                }
            }
        }
        return checks;
    }

    private static boolean captureBlockStatesYRange(
            @Nonnull World world,
            @Nonnull IBlockState[] states,
            int worldOriginX,
            int worldOriginY,
            int worldOriginZ,
            int minLocalY,
            int maxLocalY) {
        boolean anyUnloadedInner = false;

        final int minWx = worldOriginX - 1;
        final int maxWx = worldOriginX + 16;
        final int minWy = worldOriginY + minLocalY;
        final int maxWy = worldOriginY + maxLocalY;
        final int minWz = worldOriginZ - 1;
        final int maxWz = worldOriginZ + 16;

        final int minCx = minWx >> 4;
        final int maxCx = maxWx >> 4;
        final int minCz = minWz >> 4;
        final int maxCz = maxWz >> 4;

        for (int cz = minCz; cz <= maxCz; cz++) {
            int chunkMinZ = Math.max(minWz, cz << 4);
            int chunkMaxZ = Math.min(maxWz, (cz << 4) + 15);
            for (int cx = minCx; cx <= maxCx; cx++) {
                int chunkMinX = Math.max(minWx, cx << 4);
                int chunkMaxX = Math.min(maxWx, (cx << 4) + 15);

                Chunk chunk = world.getChunkProvider().getLoadedChunk(cx, cz);
                if (chunk == null) {
                    if (chunkMaxX >= worldOriginX
                            && chunkMinX < worldOriginX + 16
                            && chunkMaxZ >= worldOriginZ
                            && chunkMinZ < worldOriginZ + 16) {
                        anyUnloadedInner = true;
                    }
                    continue;
                }

                ExtendedBlockStorage[] storages = chunk.getBlockStorageArray();
                int curWy = minWy;
                while (curWy <= maxWy) {
                    // Treat out-of-height segments as empty, but leave unloaded chunks null.
                    int storageIdx = curWy >> 4;
                    int segMaxWy = Math.min(maxWy, (storageIdx << 4) + 15);
                    ExtendedBlockStorage ebs = (storageIdx >= 0 && storageIdx < 16 && storageIdx < storages.length)
                            ? storages[storageIdx]
                            : null;
                    boolean emptyStorage = (ebs == null || ebs == Chunk.NULL_BLOCK_STORAGE || ebs.isEmpty());

                    if (emptyStorage) {
                        for (int wy = curWy; wy <= segMaxWy; wy++) {
                            int yBase = (wy - worldOriginY - minLocalY) * PADDED_SLICE;
                            for (int wz = chunkMinZ; wz <= chunkMaxZ; wz++) {
                                int zBase = yBase + (wz - worldOriginZ + 1) * PADDED_DIM;
                                Arrays.fill(
                                        states,
                                        zBase + chunkMinX - worldOriginX + 1,
                                        zBase + chunkMaxX - worldOriginX + 2,
                                        AIR);
                            }
                        }
                    } else {
                        for (int wy = curWy; wy <= segMaxWy; wy++) {
                            int subY = wy & 15;
                            int yBase = (wy - worldOriginY - minLocalY) * PADDED_SLICE;
                            for (int wz = chunkMinZ; wz <= chunkMaxZ; wz++) {
                                int subZ = wz & 15;
                                int zBase = yBase + (wz - worldOriginZ + 1) * PADDED_DIM;
                                for (int wx = chunkMinX; wx <= chunkMaxX; wx++) {
                                    states[zBase + (wx - worldOriginX + 1)] = ebs.get(wx & 15, subY, subZ);
                                }
                            }
                        }
                    }
                    curWy = segMaxWy + 1;
                }
            }
        }
        return anyUnloadedInner;
    }

    @Nullable
    private static NBTTagCompound readTileEntityNbtSafe(@Nonnull Chunk chunk, @Nonnull BlockPos pos) {
        TileEntity te = chunk.getTileEntity(pos, Chunk.EnumCreateEntityType.CHECK);
        if (te == null) {
            return null;
        }
        NBTTagCompound teTag = new NBTTagCompound();
        try {
            te.writeToNBT(teTag);
            return teTag;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Nonnull
    public static WorldChunkSnapshot createAllAir(int worldOriginX, int worldOriginY, int worldOriginZ) {
        return new WorldChunkSnapshot(worldOriginX, worldOriginY, worldOriginZ, -1, PADDED_DIM);
    }

    @Nonnull
    public static WorldChunkSnapshot createAllAirSingleLayer(
            int worldOriginX,
            int worldOriginY,
            int worldOriginZ,
            int ly,
            boolean includeBelowY,
            boolean includeAboveY) {
        int minLy = includeBelowY ? (ly - 1) : ly;
        int maxLy = includeAboveY ? (ly + 1) : ly;
        int yCount = maxLy - minLy + 1;
        return new WorldChunkSnapshot(worldOriginX, worldOriginY, worldOriginZ, minLy, yCount);
    }

    public int getWorldOriginX() {
        return worldOriginX;
    }

    public int getWorldOriginY() {
        return worldOriginY;
    }

    public int getWorldOriginZ() {
        return worldOriginZ;
    }

    public int getMinLocalY() {
        return minLocalY;
    }

    public int getYCount() {
        return yCount;
    }

    public boolean hasUnloadedInnerBlocks() {
        return hasUnloadedInnerBlocks;
    }

    @Nullable
    public IBlockState getState(int lx, int ly, int lz) {
        if (lx < -1 || lx > 16 || lz < -1 || lz > 16) {
            return null;
        }
        int relY = ly - minLocalY;
        if (relY < 0 || relY >= yCount) {
            return null;
        }
        return paddedStates[indexFor(lx, ly, lz)];
    }

    public boolean isUnloaded(int lx, int ly, int lz) {
        return getState(lx, ly, lz) == null;
    }

    public boolean isOpaque(int lx, int ly, int lz) {
        IBlockState state = getState(lx, ly, lz);
        if (state == null || state.getBlock() == Blocks.AIR) {
            return false;
        }
        return PreviewSubChunk.isStateOpaqueForCulling(state);
    }

    public boolean isAirOrReplaceable(int lx, int ly, int lz) {
        IBlockState state = getState(lx, ly, lz);
        if (state == null) {
            return false;
        }
        return isBlockStateConsideredEmpty(state);
    }

    public static boolean isBlockStateConsideredEmpty(@Nonnull IBlockState state) {
        Block block = state.getBlock();
        if (block == Blocks.AIR) {
            return true;
        }
        Material mat = state.getMaterial();
        return mat == Material.AIR || mat.isReplaceable();
    }

    @Nullable
    public NBTTagCompound getTileNbt(int localIdx) {
        return primaryChecks == null || primaryChecks.nbt == null ? null : primaryChecks.nbt.get(localIdx);
    }

    @Nullable
    public Boolean getAdvancedCheckResult(int localIdx) {
        return primaryChecks == null ? null : primaryChecks.result(localIdx);
    }

    @Nullable
    public NBTTagCompound getNeighborTileNbt(int lx, int lz) {
        return neighborChecks == null || neighborChecks.nbt == null ? null : neighborChecks.nbt.get((lz << 4) | lx);
    }

    @Nullable
    public Boolean getNeighborAdvancedCheckResult(int lx, int lz) {
        return neighborChecks == null ? null : neighborChecks.result((lz << 4) | lx);
    }
}
