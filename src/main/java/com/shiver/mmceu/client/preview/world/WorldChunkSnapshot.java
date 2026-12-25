package com.shiver.mmceu.client.preview.world;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.client.preview.data.PreviewSubChunk;
import com.shiver.mmceu.client.preview.data.PreviewVoxelGrid;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import it.unimi.dsi.fastutil.ints.Int2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.Arrays;
import java.util.List;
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

    private static final IBlockState AIR = Blocks.AIR.getDefaultState();

    private final int worldOriginX;
    private final int worldOriginY;
    private final int worldOriginZ;
    private final int minLocalY;
    private final int yCount;

    private final IBlockState[] paddedStates;
    private final boolean hasUnloadedInnerBlocks;

    @Nullable
    private final Int2ObjectOpenHashMap<NBTTagCompound> tileNbtByLocalIdx;

    @Nullable
    private final Int2BooleanOpenHashMap advancedCheckResults;

    @Nullable
    private final Boolean controllerBlueprintMatches;

    @Nullable
    private final Int2ObjectOpenHashMap<NBTTagCompound> neighborTileNbtBy2D;

    @Nullable
    private final Int2BooleanOpenHashMap neighborAdvCheckBy2D;

    @Nullable
    private final Boolean neighborControllerBlueprintMatches;

    private WorldChunkSnapshot(
            int worldOriginX,
            int worldOriginY,
            int worldOriginZ,
            int minLocalY,
            int yCount,
            @Nonnull IBlockState[] paddedStates,
            boolean hasUnloadedInnerBlocks,
            @Nullable Int2ObjectOpenHashMap<NBTTagCompound> tileNbtByLocalIdx,
            @Nullable Int2BooleanOpenHashMap advancedCheckResults,
            @Nullable Boolean controllerBlueprintMatches,
            @Nullable Int2ObjectOpenHashMap<NBTTagCompound> neighborTileNbtBy2D,
            @Nullable Int2BooleanOpenHashMap neighborAdvCheckBy2D,
            @Nullable Boolean neighborControllerBlueprintMatches) {
        this.worldOriginX = worldOriginX;
        this.worldOriginY = worldOriginY;
        this.worldOriginZ = worldOriginZ;
        this.minLocalY = minLocalY;
        this.yCount = yCount;
        this.paddedStates = paddedStates;
        this.hasUnloadedInnerBlocks = hasUnloadedInnerBlocks;
        this.tileNbtByLocalIdx = tileNbtByLocalIdx;
        this.advancedCheckResults = advancedCheckResults;
        this.controllerBlueprintMatches = controllerBlueprintMatches;
        this.neighborTileNbtBy2D = neighborTileNbtBy2D;
        this.neighborAdvCheckBy2D = neighborAdvCheckBy2D;
        this.neighborControllerBlueprintMatches = neighborControllerBlueprintMatches;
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
        return capture(world, grid, section, null, renderOriginX, renderOriginY, renderOriginZ);
    }

    @Nonnull
    public static WorldChunkSnapshot capture(
            @Nonnull World world,
            @Nonnull PreviewVoxelGrid grid,
            @Nonnull PreviewSubChunk section,
            @Nullable MachineDefinition machine,
            int renderOriginX,
            int renderOriginY,
            int renderOriginZ) {
        final int worldOriginX = renderOriginX + section.originX;
        final int worldOriginY = renderOriginY + section.originY;
        final int worldOriginZ = renderOriginZ + section.originZ;

        IBlockState[] states = new IBlockState[PADDED_VOLUME];
        boolean anyUnloadedInner =
                captureBlockStatesYRange(world, states, worldOriginX, worldOriginY, worldOriginZ, -1, 16);

        if (!section.hasNbtOrAdvancedCheck()) {
            return new WorldChunkSnapshot(
                    worldOriginX,
                    worldOriginY,
                    worldOriginZ,
                    -1,
                    PADDED_DIM,
                    states,
                    anyUnloadedInner,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        Int2ObjectOpenHashMap<NBTTagCompound> nbtMap = null;
        Int2BooleanOpenHashMap advMap = null;
        Boolean ctrlBlueprintOk = null;
        BlockPos.MutableBlockPos worldPos = null;
        BlockPos.MutableBlockPos lookupPos = new BlockPos.MutableBlockPos();
        BlockPos ctrlGridPos = grid.getControllerWorldPos();

        for (int wordIdx = 0; wordIdx < 64; wordIdx++) {
            long mask = section.getNonEmptyMaskWord(wordIdx);
            if (mask == 0L) {
                continue;
            }
            int baseIdx = wordIdx << 6;
            while (mask != 0L) {
                int bit = Long.numberOfTrailingZeros(mask);
                mask &= (mask - 1L);

                int localIdx = baseIdx + bit;
                int lx = PreviewSubChunk.localX(localIdx);
                int ly = PreviewSubChunk.localY(localIdx);
                int lz = PreviewSubChunk.localZ(localIdx);

                IBlockState worldState = states[paddedIndex(lx, ly, lz)];
                if (worldState == null || worldState.getBlock() == Blocks.AIR) {
                    continue;
                }

                int gx = section.originX + lx;
                int gy = section.originY + ly;
                int gz = section.originZ + lz;
                boolean isCtrl = (gx == ctrlGridPos.getX() && gy == ctrlGridPos.getY() && gz == ctrlGridPos.getZ());

                if (isCtrl
                        && machine != null
                        && worldState.getBlock() instanceof BlockController ctrlBlock
                        && ctrlBlock.definition() == null) {
                    int rx = worldOriginX + lx;
                    int ry = worldOriginY + ly;
                    int rz = worldOriginZ + lz;
                    if (ry >= 0 && ry < 256) {
                        if (worldPos == null) {
                            worldPos = new BlockPos.MutableBlockPos();
                        }
                        worldPos.setPos(rx, ry, rz);
                        ctrlBlueprintOk = evaluateGenericControllerBlueprint(world, worldPos, machine);
                    }
                }

                BlockMatcher primary = grid.getPrimaryBlockInformationAtGridPos(gx, gy, gz, lookupPos);
                List<BlockMatcher> modifiers = grid.getModifierReplacementsAtGridPos(gx, gy, gz, lookupPos);
                if (!requiresNbtOrAdvancedCheck(primary, modifiers)) {
                    continue;
                }

                int rx = worldOriginX + lx;
                int ry = worldOriginY + ly;
                int rz = worldOriginZ + lz;
                if (ry < 0 || ry >= 256) {
                    continue;
                }
                Chunk chunk = world.getChunkProvider().getLoadedChunk(rx >> 4, rz >> 4);
                if (chunk == null) {
                    continue;
                }
                if (worldPos == null) {
                    worldPos = new BlockPos.MutableBlockPos();
                }
                worldPos.setPos(rx, ry, rz);
                NBTTagCompound teTag = readTileEntityNbtSafe(chunk, worldPos);
                if (teTag != null) {
                    if (nbtMap == null) {
                        nbtMap = new Int2ObjectOpenHashMap<>(8);
                    }
                    nbtMap.put(localIdx, teTag);
                }

                Boolean advOk =
                        evaluateAdvancedCheckersMainThread(world, worldPos, worldState, teTag, primary, modifiers);
                if (advOk != null) {
                    if (advMap == null) {
                        advMap = new Int2BooleanOpenHashMap(4);
                    }
                    advMap.put(localIdx, advOk.booleanValue());
                }
            }
        }

        return new WorldChunkSnapshot(
                worldOriginX,
                worldOriginY,
                worldOriginZ,
                -1,
                PADDED_DIM,
                states,
                anyUnloadedInner,
                nbtMap,
                advMap,
                ctrlBlueprintOk,
                null,
                null,
                null);
    }

    @Nonnull
    public static WorldChunkSnapshot captureSingleLayer(
            @Nonnull World world,
            @Nonnull PreviewVoxelGrid grid,
            @Nonnull PreviewSubChunk section,
            int ly,
            boolean includeBelowY,
            boolean includeAboveY,
            @Nullable MachineDefinition machine,
            int renderOriginX,
            int renderOriginY,
            int renderOriginZ) {
        final int worldOriginX = renderOriginX + section.originX;
        final int worldOriginY = renderOriginY + section.originY;
        final int worldOriginZ = renderOriginZ + section.originZ;

        final int minLy = includeBelowY ? (ly - 1) : ly;
        final int maxLy = includeAboveY ? (ly + 1) : ly;
        final int yCount = maxLy - minLy + 1;

        IBlockState[] states = new IBlockState[yCount * PADDED_SLICE];
        boolean anyUnloadedInner =
                captureBlockStatesYRange(world, states, worldOriginX, worldOriginY, worldOriginZ, minLy, maxLy);

        Int2ObjectOpenHashMap<NBTTagCompound> nbtMap = null;
        Int2BooleanOpenHashMap advMap = null;
        Boolean ctrlBlueprintOk = null;
        BlockPos.MutableBlockPos worldPos = null;
        BlockPos.MutableBlockPos lookupPos = null;
        BlockPos ctrlGridPos = grid.getControllerWorldPos();

        if (section.hasNbtOrAdvancedCheck()) {
            lookupPos = new BlockPos.MutableBlockPos();
            int startWord = ly << 2;
            int endWord = startWord + 4;
            int ySliceOffset = (ly - minLy) * PADDED_SLICE;

            for (int wordIdx = startWord; wordIdx < endWord; wordIdx++) {
                long mask = section.getNonEmptyMaskWord(wordIdx);
                if (mask == 0L) {
                    continue;
                }
                int baseIdx = wordIdx << 6;
                while (mask != 0L) {
                    int bit = Long.numberOfTrailingZeros(mask);
                    mask &= (mask - 1L);

                    int localIdx = baseIdx + bit;
                    int lx = PreviewSubChunk.localX(localIdx);
                    int lz = PreviewSubChunk.localZ(localIdx);
                    IBlockState worldState = states[ySliceOffset + (lz + 1) * PADDED_DIM + (lx + 1)];
                    if (worldState == null || worldState.getBlock() == Blocks.AIR) {
                        continue;
                    }

                    int gx = section.originX + lx;
                    int gy = section.originY + ly;
                    int gz = section.originZ + lz;
                    boolean isCtrl = (gx == ctrlGridPos.getX() && gy == ctrlGridPos.getY() && gz == ctrlGridPos.getZ());

                    if (isCtrl
                            && machine != null
                            && worldState.getBlock() instanceof BlockController ctrlBlock
                            && ctrlBlock.definition() == null) {
                        int rx = worldOriginX + lx;
                        int ry = worldOriginY + ly;
                        int rz = worldOriginZ + lz;
                        if (ry >= 0 && ry < 256) {
                            if (worldPos == null) {
                                worldPos = new BlockPos.MutableBlockPos();
                            }
                            worldPos.setPos(rx, ry, rz);
                            ctrlBlueprintOk = evaluateGenericControllerBlueprint(world, worldPos, machine);
                        }
                    }

                    BlockMatcher primary = grid.getPrimaryBlockInformationAtGridPos(gx, gy, gz, lookupPos);
                    List<BlockMatcher> modifiers = grid.getModifierReplacementsAtGridPos(gx, gy, gz, lookupPos);
                    if (!requiresNbtOrAdvancedCheck(primary, modifiers)) {
                        continue;
                    }

                    int rx = worldOriginX + lx;
                    int ry = worldOriginY + ly;
                    int rz = worldOriginZ + lz;
                    if (ry < 0 || ry >= 256) {
                        continue;
                    }
                    Chunk chunk = world.getChunkProvider().getLoadedChunk(rx >> 4, rz >> 4);
                    if (chunk == null) {
                        continue;
                    }
                    if (worldPos == null) {
                        worldPos = new BlockPos.MutableBlockPos();
                    }
                    worldPos.setPos(rx, ry, rz);
                    NBTTagCompound teTag = readTileEntityNbtSafe(chunk, worldPos);
                    if (teTag != null) {
                        if (nbtMap == null) {
                            nbtMap = new Int2ObjectOpenHashMap<>(4);
                        }
                        nbtMap.put(localIdx, teTag);
                    }
                    Boolean advOk =
                            evaluateAdvancedCheckersMainThread(world, worldPos, worldState, teTag, primary, modifiers);
                    if (advOk != null) {
                        if (advMap == null) {
                            advMap = new Int2BooleanOpenHashMap(4);
                        }
                        advMap.put(localIdx, advOk.booleanValue());
                    }
                }
            }
        }

        Int2ObjectOpenHashMap<NBTTagCompound> neighborNbtMap = null;
        Int2BooleanOpenHashMap neighborAdvMap = null;
        Boolean neighborCtrlBlueprintOk = null;
        if (includeBelowY != includeAboveY) {
            int adjLyInCurrent = includeBelowY ? (ly - 1) : (ly + 1);
            PreviewSubChunk adjSec;
            int adjSecLy;
            if (adjLyInCurrent < 0) {
                adjSec = grid.getSection(section.secX, section.secY - 1, section.secZ);
                adjSecLy = 15;
            } else if (adjLyInCurrent > 15) {
                adjSec = grid.getSection(section.secX, section.secY + 1, section.secZ);
                adjSecLy = 0;
            } else {
                adjSec = section;
                adjSecLy = adjLyInCurrent;
            }

            if (adjSec != null && adjSec.hasNbtOrAdvancedCheck()) {
                if (lookupPos == null) {
                    lookupPos = new BlockPos.MutableBlockPos();
                }
                int startWord = adjSecLy << 2;
                int endWord = startWord + 4;
                int ySliceOffset = (adjLyInCurrent - minLy) * PADDED_SLICE;

                for (int wordIdx = startWord; wordIdx < endWord; wordIdx++) {
                    long mask = adjSec.getNonEmptyMaskWord(wordIdx);
                    if (mask == 0L) {
                        continue;
                    }
                    int baseIdx = wordIdx << 6;
                    while (mask != 0L) {
                        int bit = Long.numberOfTrailingZeros(mask);
                        mask &= (mask - 1L);

                        int localIdx = baseIdx + bit;
                        int lx = PreviewSubChunk.localX(localIdx);
                        int lz = PreviewSubChunk.localZ(localIdx);
                        IBlockState worldState = states[ySliceOffset + (lz + 1) * PADDED_DIM + (lx + 1)];
                        if (worldState == null || worldState.getBlock() == Blocks.AIR) {
                            continue;
                        }

                        int gx = adjSec.originX + lx;
                        int gy = adjSec.originY + adjSecLy;
                        int gz = adjSec.originZ + lz;
                        int key2D = (lz << 4) | lx;
                        boolean isCtrl =
                                (gx == ctrlGridPos.getX() && gy == ctrlGridPos.getY() && gz == ctrlGridPos.getZ());

                        if (isCtrl
                                && machine != null
                                && worldState.getBlock() instanceof BlockController ctrlBlock
                                && ctrlBlock.definition() == null) {
                            int rx = worldOriginX + lx;
                            int ry = worldOriginY + adjLyInCurrent;
                            int rz = worldOriginZ + lz;
                            if (ry >= 0 && ry < 256) {
                                if (worldPos == null) {
                                    worldPos = new BlockPos.MutableBlockPos();
                                }
                                worldPos.setPos(rx, ry, rz);
                                neighborCtrlBlueprintOk = evaluateGenericControllerBlueprint(world, worldPos, machine);
                            }
                        }

                        BlockMatcher primary = grid.getPrimaryBlockInformationAtGridPos(gx, gy, gz, lookupPos);
                        List<BlockMatcher> modifiers = grid.getModifierReplacementsAtGridPos(gx, gy, gz, lookupPos);
                        if (!requiresNbtOrAdvancedCheck(primary, modifiers)) {
                            continue;
                        }

                        int rx = worldOriginX + lx;
                        int ry = worldOriginY + adjLyInCurrent;
                        int rz = worldOriginZ + lz;
                        if (ry < 0 || ry >= 256) {
                            continue;
                        }
                        Chunk chunk = world.getChunkProvider().getLoadedChunk(rx >> 4, rz >> 4);
                        if (chunk == null) {
                            continue;
                        }
                        if (worldPos == null) {
                            worldPos = new BlockPos.MutableBlockPos();
                        }
                        worldPos.setPos(rx, ry, rz);
                        NBTTagCompound teTag = readTileEntityNbtSafe(chunk, worldPos);
                        if (teTag != null) {
                            if (neighborNbtMap == null) {
                                neighborNbtMap = new Int2ObjectOpenHashMap<>(4);
                            }
                            neighborNbtMap.put(key2D, teTag);
                        }
                        Boolean advOk = evaluateAdvancedCheckersMainThread(
                                world, worldPos, worldState, teTag, primary, modifiers);
                        if (advOk != null) {
                            if (neighborAdvMap == null) {
                                neighborAdvMap = new Int2BooleanOpenHashMap(4);
                            }
                            neighborAdvMap.put(key2D, advOk.booleanValue());
                        }
                    }
                }
            }
        }

        return new WorldChunkSnapshot(
                worldOriginX,
                worldOriginY,
                worldOriginZ,
                minLy,
                yCount,
                states,
                anyUnloadedInner,
                nbtMap,
                advMap,
                ctrlBlueprintOk,
                neighborNbtMap,
                neighborAdvMap,
                neighborCtrlBlueprintOk);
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
                    if (curWy < 0 || curWy >= 256) {
                        int yBase = (curWy - worldOriginY - minLocalY) * PADDED_SLICE;
                        for (int wz = chunkMinZ; wz <= chunkMaxZ; wz++) {
                            int zBase = yBase + (wz - worldOriginZ + 1) * PADDED_DIM;
                            for (int wx = chunkMinX; wx <= chunkMaxX; wx++) {
                                states[zBase + (wx - worldOriginX + 1)] = AIR;
                            }
                        }
                        curWy++;
                        continue;
                    }

                    int storageIdx = curWy >> 4;
                    int segMaxWy = Math.min(maxWy, (storageIdx << 4) + 15);
                    ExtendedBlockStorage ebs =
                            (storageIdx >= 0 && storageIdx < storages.length) ? storages[storageIdx] : null;
                    boolean emptyStorage = (ebs == null || ebs == Chunk.NULL_BLOCK_STORAGE || ebs.isEmpty());

                    if (emptyStorage) {
                        for (int wy = curWy; wy <= segMaxWy; wy++) {
                            int yBase = (wy - worldOriginY - minLocalY) * PADDED_SLICE;
                            for (int wz = chunkMinZ; wz <= chunkMaxZ; wz++) {
                                int zBase = yBase + (wz - worldOriginZ + 1) * PADDED_DIM;
                                for (int wx = chunkMinX; wx <= chunkMaxX; wx++) {
                                    states[zBase + (wx - worldOriginX + 1)] = AIR;
                                }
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

    @Nullable
    private static Boolean evaluateGenericControllerBlueprint(
            @Nonnull World world, @Nonnull BlockPos pos, @Nonnull MachineDefinition machine) {
        Chunk chunk = world.getChunkProvider().getLoadedChunk(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) {
            return null;
        }
        TileEntity te = chunk.getTileEntity(pos, Chunk.EnumCreateEntityType.CHECK);
        if (!(te instanceof TileController ctrlTe)) {
            return false;
        }
        return ctrlTe.structure() != null && machine.meta.id.equals(ctrlTe.machineId());
    }

    @Nonnull
    public static WorldChunkSnapshot createSynthetic(
            int worldOriginX,
            int worldOriginY,
            int worldOriginZ,
            @Nonnull IBlockState[] paddedStates,
            boolean hasUnloadedInnerBlocks,
            @Nullable Int2ObjectOpenHashMap<NBTTagCompound> tileNbtByLocalIdx,
            @Nullable Int2BooleanOpenHashMap advancedCheckResults) {
        if (paddedStates.length != PADDED_VOLUME) {
            throw new IllegalArgumentException(
                    "Expected paddedStates length " + PADDED_VOLUME + ", got " + paddedStates.length);
        }
        return new WorldChunkSnapshot(
                worldOriginX,
                worldOriginY,
                worldOriginZ,
                -1,
                PADDED_DIM,
                Arrays.copyOf(paddedStates, PADDED_VOLUME),
                hasUnloadedInnerBlocks,
                tileNbtByLocalIdx,
                advancedCheckResults,
                null,
                null,
                null,
                null);
    }

    @Nonnull
    public static WorldChunkSnapshot createAllAir(int worldOriginX, int worldOriginY, int worldOriginZ) {
        IBlockState[] states = new IBlockState[PADDED_VOLUME];
        Arrays.fill(states, AIR);
        return new WorldChunkSnapshot(
                worldOriginX,
                worldOriginY,
                worldOriginZ,
                -1,
                PADDED_DIM,
                states,
                false,
                null,
                null,
                null,
                null,
                null,
                null);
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
        IBlockState[] states = new IBlockState[yCount * PADDED_SLICE];
        Arrays.fill(states, AIR);
        return new WorldChunkSnapshot(
                worldOriginX,
                worldOriginY,
                worldOriginZ,
                minLy,
                yCount,
                states,
                false,
                null,
                null,
                null,
                null,
                null,
                null);
    }

    private static boolean requiresNbtOrAdvancedCheck(
            @Nullable BlockMatcher primary, @Nullable List<BlockMatcher> modifiers) {
        if (infoNeedsNbt(primary)) {
            return true;
        }
        if (modifiers != null) {
            for (int i = 0, n = modifiers.size(); i < n; i++) {
                if (infoNeedsNbt(modifiers.get(i))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean infoNeedsNbt(@Nullable BlockMatcher info) {
        return info != null && (info.requiresTileNbt() || info.hasPredicate());
    }

    @Nullable
    private static Boolean evaluateAdvancedCheckersMainThread(
            World world,
            BlockPos.MutableBlockPos pos,
            IBlockState state,
            NBTTagCompound tag,
            BlockMatcher primary,
            List<BlockMatcher> modifiers) {
        if (primary == null || !primary.hasPredicate()) {
            return null;
        }
        return primary.match(
                        new com.shiver.mmceu.structure.validation.WorldStructureAccess(world),
                        pos.getX(),
                        pos.getY(),
                        pos.getZ(),
                        state,
                        tag)
                == null;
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
        return tileNbtByLocalIdx == null ? null : tileNbtByLocalIdx.get(localIdx);
    }

    @Nullable
    public Boolean getAdvancedCheckResult(int localIdx) {
        if (advancedCheckResults == null || !advancedCheckResults.containsKey(localIdx)) {
            return null;
        }
        return advancedCheckResults.get(localIdx);
    }

    @Nullable
    public Boolean getControllerBlueprintMatches() {
        return controllerBlueprintMatches;
    }

    @Nullable
    public NBTTagCompound getNeighborTileNbt(int lx, int lz) {
        return neighborTileNbtBy2D == null ? null : neighborTileNbtBy2D.get((lz << 4) | lx);
    }

    @Nullable
    public Boolean getNeighborAdvancedCheckResult(int lx, int lz) {
        if (neighborAdvCheckBy2D == null) {
            return null;
        }
        int key = (lz << 4) | lx;
        return neighborAdvCheckBy2D.containsKey(key) ? neighborAdvCheckBy2D.get(key) : null;
    }

    @Nullable
    public Boolean getNeighborControllerBlueprintMatches() {
        return neighborControllerBlueprintMatches;
    }
}
