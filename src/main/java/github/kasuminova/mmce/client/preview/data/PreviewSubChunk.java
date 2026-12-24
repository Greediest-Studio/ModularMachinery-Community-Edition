package github.kasuminova.mmce.client.preview.data;

import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.util.BlockArray;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Arrays;

/**
 * Compact 16x16x16 palette-compressed voxel section for multiblock preview rendering.
 * <p>
 * Memory footprint for a fully populated 16x16x16 section:
 * - {@code byte[4096]} (4 KB) when local unique states {@code <= 256}
 * - {@code short[4096]} (8 KB) when local unique states {@code > 256}
 * - {@code long[64]} opaqueMask (512 B) + {@code long[64]} nonEmptyMask (512 B)
 * <p>
 * Local index layout is {@code (ly << 8) | (lz << 4) | lx}, so each Y-layer occupies a contiguous
 * 256-voxel slice (4 words in the bitmasks) for ultra-fast slice and cap iteration.
 */
public final class PreviewSubChunk {
    public static final int SECTION_SHIFT = 4;
    public static final int SECTION_SIZE  = 16;
    public static final int SECTION_MASK  = 15;
    public static final int VOLUME        = 4096;
    public static final int LAYER_VOLUME  = 256;

    private static final IBlockState AIR = Blocks.AIR.getDefaultState();

    public final int secX;
    public final int secY;
    public final int secZ;
    public final int originX;
    public final int originY;
    public final int originZ;

    private IBlockState[] palette = new IBlockState[16];
    private int           paletteSize;
    private final Object2IntOpenHashMap<IBlockState> stateToId = new Object2IntOpenHashMap<>(16);

    @Nullable
    private byte[]  byteData;
    @Nullable
    private short[] shortData;

    private final long[] nonEmptyMask = new long[64];
    private final long[] opaqueMask   = new long[64];

    private int nonEmptyCount = 0;
    private int opaqueCount   = 0;
    private boolean hasNbtOrAdvancedCheck = false;

    @Nullable
    private IntArrayList                                dynamicLocalIndices;
    @Nullable
    private ObjectArrayList<BlockArray.BlockInformation> dynamicInfos;

    @Nullable
    private Int2ObjectOpenHashMap<TileRecord> tileRecords;

    public PreviewSubChunk(int secX, int secY, int secZ) {
        this.secX = secX;
        this.secY = secY;
        this.secZ = secZ;
        this.originX = secX << SECTION_SHIFT;
        this.originY = secY << SECTION_SHIFT;
        this.originZ = secZ << SECTION_SHIFT;

        this.palette[0] = AIR;
        this.paletteSize = 1;
        this.stateToId.defaultReturnValue(-1);
        this.stateToId.put(AIR, 0);
        this.byteData = new byte[VOLUME];
    }

    public static int localIndex(int lx, int ly, int lz) {
        return (ly << 8) | (lz << 4) | lx;
    }

    public static int localX(int idx) {
        return idx & 15;
    }

    public static int localY(int idx) {
        return (idx >>> 8) & 15;
    }

    public static int localZ(int idx) {
        return (idx >>> 4) & 15;
    }

    public static boolean isStateOpaqueForCulling(@Nonnull IBlockState state) {
        Block block = state.getBlock();
        if (block == Blocks.AIR) {
            return false;
        }
        try {
            return state.isOpaqueCube() && state.isFullCube();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public void setBlock(int lx, int ly, int lz, @Nonnull IBlockState state) {
        setBlockByIndex(localIndex(lx, ly, lz), state);
    }

    public void setBlockByIndex(int idx, @Nonnull IBlockState state) {
        int newId = getOrCreatePaletteId(state);
        int oldId = getPaletteId(idx);
        if (oldId == newId) {
            return;
        }

        if (shortData != null) {
            shortData[idx] = (short) newId;
        } else {
            byteData[idx] = (byte) newId;
        }

        int word = idx >>> 6;
        long bit = 1L << (idx & 63);

        boolean wasNonEmpty = oldId != 0;
        boolean nowNonEmpty = newId != 0;
        if (wasNonEmpty != nowNonEmpty) {
            if (nowNonEmpty) {
                nonEmptyMask[word] |= bit;
                nonEmptyCount++;
            } else {
                nonEmptyMask[word] &= ~bit;
                nonEmptyCount--;
            }
        }

        boolean wasOpaque = (opaqueMask[word] & bit) != 0L;
        boolean nowOpaque = nowNonEmpty && isStateOpaqueForCulling(state);
        if (wasOpaque != nowOpaque) {
            if (nowOpaque) {
                opaqueMask[word] |= bit;
                opaqueCount++;
            } else {
                opaqueMask[word] &= ~bit;
                opaqueCount--;
            }
        }
    }

    private int getOrCreatePaletteId(@Nonnull IBlockState state) {
        if (state == AIR || state.getBlock() == Blocks.AIR) {
            return 0;
        }
        int id = stateToId.getInt(state);
        if (id >= 0) {
            return id;
        }
        id = paletteSize;
        if (id >= palette.length) {
            palette = Arrays.copyOf(palette, Math.min(VOLUME + 1, Math.max(id + 1, palette.length << 1)));
        }
        palette[id] = state;
        stateToId.put(state, id);
        paletteSize++;

        if (paletteSize > 256 && shortData == null) {
            upgradeToShortStorage();
        }
        return id;
    }

    private void upgradeToShortStorage() {
        short[] upgraded = new short[VOLUME];
        byte[] old = this.byteData;
        if (old != null) {
            for (int i = 0; i < VOLUME; i++) {
                upgraded[i] = (short) (old[i] & 0xFF);
            }
        }
        this.shortData = upgraded;
        this.byteData = null;
    }

    public int getPaletteId(int idx) {
        if (shortData != null) {
            return shortData[idx] & 0xFFFF;
        }
        return byteData[idx] & 0xFF;
    }

    @Nonnull
    public IBlockState getPaletteState(int paletteId) {
        return palette[paletteId];
    }

    public int getPaletteSize() {
        return paletteSize;
    }

    public boolean isUsingShortStorage() {
        return shortData != null;
    }

    @Nonnull
    public IBlockState getBlockState(int lx, int ly, int lz) {
        return palette[getPaletteId(localIndex(lx, ly, lz))];
    }

    @Nonnull
    public IBlockState getBlockStateByIndex(int idx) {
        return palette[getPaletteId(idx)];
    }

    public boolean isOpaque(int lx, int ly, int lz) {
        int idx = localIndex(lx, ly, lz);
        return (opaqueMask[idx >>> 6] & (1L << (idx & 63))) != 0L;
    }

    public boolean isOpaqueByIndex(int idx) {
        return (opaqueMask[idx >>> 6] & (1L << (idx & 63))) != 0L;
    }

    public boolean isNonEmptyByIndex(int idx) {
        return (nonEmptyMask[idx >>> 6] & (1L << (idx & 63))) != 0L;
    }

    public long getNonEmptyMaskWord(int wordIdx) {
        return nonEmptyMask[wordIdx];
    }

    public long getOpaqueMaskWord(int wordIdx) {
        return opaqueMask[wordIdx];
    }

    public int getNonEmptyCount() {
        return nonEmptyCount;
    }

    public int getOpaqueCount() {
        return opaqueCount;
    }

    public boolean isEmpty() {
        return nonEmptyCount == 0;
    }

    public boolean isFullyOpaque() {
        return opaqueCount == VOLUME;
    }

    public void markRequiresNbtOrAdvancedCheck() {
        this.hasNbtOrAdvancedCheck = true;
    }

    public boolean hasNbtOrAdvancedCheck() {
        return hasNbtOrAdvancedCheck;
    }

    public void addDynamicSlot(int lx, int ly, int lz, @Nonnull BlockArray.BlockInformation info) {
        if (dynamicLocalIndices == null) {
            dynamicLocalIndices = new IntArrayList(16);
            dynamicInfos = new ObjectArrayList<>(16);
        }
        int idx = localIndex(lx, ly, lz);
        // Replace existing dynamic entry at same local index if overwritten (e.g., modifier/dynamic pattern)
        for (int i = 0; i < dynamicLocalIndices.size(); i++) {
            if (dynamicLocalIndices.getInt(i) == idx) {
                dynamicInfos.set(i, info);
                return;
            }
        }
        dynamicLocalIndices.add(idx);
        dynamicInfos.add(info);
    }

    public boolean hasDynamicSlots() {
        return dynamicLocalIndices != null && !dynamicLocalIndices.isEmpty();
    }

    public int getDynamicSlotCount() {
        return dynamicLocalIndices == null ? 0 : dynamicLocalIndices.size();
    }

    /**
     * Updates dynamic slots for the given cycle tick.
     *
     * @return {@code true} if at least one voxel changed its block state.
     */
    public boolean updateCyclingTick(long tickSnap) {
        return (updateCyclingTickDetailed(tickSnap, null, false, null) & 1) != 0;
    }

    /**
     * Updates dynamic slots for the given cycle tick, synchronizing {@link TileRecord}s when blocks
     * change TE state and reporting boundary opacity transitions so adjacent sections can recompile.
     *
     * @return bitmask: bit 0 = any block changed; bits 1..6 = boundary opacity changed on
     *         (-X, +X, -Y, +Y, -Z, +Z).
     */
    public int updateCyclingTickDetailed(long tickSnap,
                                         @Nullable PreviewBlockAccess access,
                                         boolean structureFormed,
                                         @Nullable DynamicMachine machine) {
        if (dynamicLocalIndices == null || dynamicInfos == null) {
            return 0;
        }
        int mask = 0;
        int size = dynamicLocalIndices.size();
        for (int i = 0; i < size; i++) {
            int idx = dynamicLocalIndices.getInt(i);
            BlockArray.BlockInformation info = dynamicInfos.get(i);
            IBlockState nextState = info.getSampleState(tickSnap);
            if (nextState == null) {
                nextState = AIR;
            }
            IBlockState prevState = getBlockStateByIndex(idx);
            if (prevState == nextState) {
                continue;
            }

            boolean prevOpaque = isOpaqueByIndex(idx);
            setBlockByIndex(idx, nextState);
            boolean nowOpaque = isOpaqueByIndex(idx);
            mask |= 1;

            int lx = localX(idx);
            int ly = localY(idx);
            int lz = localZ(idx);

            if (prevOpaque != nowOpaque) {
                if (lx == 0)  mask |= (1 << 1);
                if (lx == 15) mask |= (1 << 2);
                if (ly == 0)  mask |= (1 << 3);
                if (ly == 15) mask |= (1 << 4);
                if (lz == 0)  mask |= (1 << 5);
                if (lz == 15) mask |= (1 << 6);
            }

            if (access != null) {
                syncTileRecordOnCycle(idx, lx, ly, lz, nextState, info, access, structureFormed, machine);
            }
        }
        return mask;
    }

    private void syncTileRecordOnCycle(int idx, int lx, int ly, int lz,
                                       IBlockState nextState,
                                       BlockArray.BlockInformation info,
                                       PreviewBlockAccess access,
                                       boolean structureFormed,
                                       @Nullable DynamicMachine machine) {
        TileRecord prevRec = getTileRecordByIndex(idx);
        boolean isController = prevRec != null && prevRec.isController();
        boolean nextHasTe = false;
        try {
            nextHasTe = nextState.getBlock() != Blocks.AIR && nextState.getBlock().hasTileEntity(nextState);
        } catch (Throwable ignored) {
        }

        if (nextHasTe) {
            TileEntity te = PreviewStructureBuilder.createTileEntityOnMainThread(
                access, originX + lx, originY + ly, originZ + lz,
                nextState, info.getPreviewTag(), structureFormed, machine, isController
            );
            if (te != null || info.getPreviewTag() != null || isController) {
                putTileRecordByIndex(idx, new TileRecord(te, info.getPreviewTag(), isController));
            } else {
                removeTileRecordByIndex(idx);
            }
        } else if (prevRec != null) {
            if (isController || info.getPreviewTag() != null) {
                putTileRecordByIndex(idx, new TileRecord(null, info.getPreviewTag(), isController));
            } else {
                removeTileRecordByIndex(idx);
            }
        }
    }

    public void putTileRecord(int lx, int ly, int lz, @Nonnull TileRecord record) {
        putTileRecordByIndex(localIndex(lx, ly, lz), record);
    }

    public void putTileRecordByIndex(int idx, @Nonnull TileRecord record) {
        if (tileRecords == null) {
            tileRecords = new Int2ObjectOpenHashMap<>(8);
        }
        tileRecords.put(idx, record);
    }

    public void removeTileRecord(int lx, int ly, int lz) {
        removeTileRecordByIndex(localIndex(lx, ly, lz));
    }

    public void removeTileRecordByIndex(int idx) {
        if (tileRecords != null) {
            tileRecords.remove(idx);
        }
    }

    @Nullable
    public TileRecord getTileRecord(int lx, int ly, int lz) {
        return tileRecords == null ? null : tileRecords.get(localIndex(lx, ly, lz));
    }

    @Nullable
    public TileRecord getTileRecordByIndex(int idx) {
        return tileRecords == null ? null : tileRecords.get(idx);
    }

    @Nullable
    public Int2ObjectOpenHashMap<TileRecord> getTileRecords() {
        return tileRecords;
    }

    public int getTileRecordCount() {
        return tileRecords == null ? 0 : tileRecords.size();
    }

    public boolean hasAnyBlockInLocalY(int ly) {
        int baseWord = ly << 2;
        return (nonEmptyMask[baseWord]
            | nonEmptyMask[baseWord + 1]
            | nonEmptyMask[baseWord + 2]
            | nonEmptyMask[baseWord + 3]) != 0L;
    }

    /**
     * Estimates heap bytes consumed by this section (excluding shared IBlockState singletons).
     */
    public long estimateHeapBytes() {
        long bytes = 128L; // object header + primitive fields
        bytes += (shortData != null ? (long) shortData.length * 2L : (long) byteData.length);
        bytes += (long) palette.length * 4L;
        bytes += 64L * 8L * 2L; // two long[64] masks
        bytes += (long) stateToId.size() * 24L;
        if (dynamicLocalIndices != null) {
            bytes += (long) dynamicLocalIndices.size() * 8L;
        }
        if (tileRecords != null) {
            bytes += (long) tileRecords.size() * 64L;
        }
        return bytes;
    }

    public static final class TileRecord {
        @Nullable
        private TileEntity     tileEntity;
        @Nullable
        private final NBTTagCompound previewTag;
        private final boolean        controller;

        public TileRecord(@Nullable TileEntity tileEntity, @Nullable NBTTagCompound previewTag, boolean controller) {
            this.tileEntity = tileEntity;
            this.previewTag = previewTag;
            this.controller = controller;
        }

        @Nullable
        public TileEntity getTileEntity() {
            return tileEntity;
        }

        public void setTileEntity(@Nullable TileEntity tileEntity) {
            this.tileEntity = tileEntity;
        }

        @Nullable
        public NBTTagCompound getPreviewTag() {
            return previewTag;
        }

        public boolean isController() {
            return controller;
        }
    }
}
