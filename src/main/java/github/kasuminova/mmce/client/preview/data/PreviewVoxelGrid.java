package github.kasuminova.mmce.client.preview.data;

import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import hellfirepvp.modularmachinery.common.util.BlockArray;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;

/**
 * Sparse 3D grid of 16x16x16 {@link PreviewSubChunk} sections representing a multiblock structure.
 * <p>
 * A 160x160x160 structure occupies at most 10x10x10 = 1,000 section slots (4 KB pointer array),
 * with empty sections kept {@code null}.
 */
public final class PreviewVoxelGrid {
    private static final IBlockState AIR = Blocks.AIR.getDefaultState();

    private final BlockPos patternMin;
    private final BlockPos patternMax;
    private final BlockPos size;
    private final int      yOffset;

    private final BlockPos worldMin;
    private final BlockPos worldMax;
    private final BlockPos controllerWorldPos;

    private final int secMinX;
    private final int secMinY;
    private final int secMinZ;
    private final int secSizeX;
    private final int secSizeY;
    private final int secSizeZ;

    private final PreviewSubChunk[] sections;

    private int[] nonEmptySectionIndices = new int[0];
    private int[] dynamicSectionIndices  = new int[0];
    private int   totalNonEmptyBlocks    = 0;
    private int   totalTileEntities      = 0;

    @Nullable
    private final BlockArray.BlockInformation                    controllerInfo;
    @Nullable
    private final Map<BlockPos, BlockArray.BlockInformation>     overrideInfos;
    @Nullable
    private final Map<BlockPos, BlockArray.BlockInformation>     basePatternRef;
    @Nullable
    private final Map<BlockPos, BlockArray.BlockInformation>     dynamicPatternInfos;
    @Nullable
    private final Map<BlockPos, List<BlockArray.BlockInformation>> modifierReplacements;
    private final EnumFacing                                     rotation;

    public PreviewVoxelGrid(@Nonnull BlockPos patternMin,
                            @Nonnull BlockPos patternMax,
                            int yOffset,
                            @Nullable BlockArray.BlockInformation controllerInfo,
                            @Nullable Map<BlockPos, BlockArray.BlockInformation> overrideInfos,
                            @Nullable Map<BlockPos, BlockArray.BlockInformation> basePatternRef) {
        this(patternMin, patternMax, yOffset, controllerInfo, overrideInfos, basePatternRef, null, null, EnumFacing.NORTH);
    }

    public PreviewVoxelGrid(@Nonnull BlockPos patternMin,
                            @Nonnull BlockPos patternMax,
                            int yOffset,
                            @Nullable BlockArray.BlockInformation controllerInfo,
                            @Nullable Map<BlockPos, BlockArray.BlockInformation> overrideInfos,
                            @Nullable Map<BlockPos, BlockArray.BlockInformation> basePatternRef,
                            @Nullable Map<BlockPos, BlockArray.BlockInformation> dynamicPatternInfos,
                            @Nullable Map<BlockPos, List<BlockArray.BlockInformation>> modifierReplacements,
                            @Nonnull EnumFacing rotation) {
        this.patternMin = patternMin;
        this.patternMax = patternMax;
        this.size = new BlockPos(
            patternMax.getX() - patternMin.getX() + 1,
            patternMax.getY() - patternMin.getY() + 1,
            patternMax.getZ() - patternMin.getZ() + 1
        );
        this.yOffset = yOffset;
        this.worldMin = new BlockPos(patternMin.getX(), patternMin.getY() + yOffset, patternMin.getZ());
        this.worldMax = new BlockPos(patternMax.getX(), patternMax.getY() + yOffset, patternMax.getZ());
        this.controllerWorldPos = new BlockPos(0, yOffset, 0);

        this.secMinX = worldMin.getX() >> PreviewSubChunk.SECTION_SHIFT;
        this.secMinY = worldMin.getY() >> PreviewSubChunk.SECTION_SHIFT;
        this.secMinZ = worldMin.getZ() >> PreviewSubChunk.SECTION_SHIFT;
        int secMaxX = worldMax.getX() >> PreviewSubChunk.SECTION_SHIFT;
        int secMaxY = worldMax.getY() >> PreviewSubChunk.SECTION_SHIFT;
        int secMaxZ = worldMax.getZ() >> PreviewSubChunk.SECTION_SHIFT;

        this.secSizeX = Math.max(1, secMaxX - secMinX + 1);
        this.secSizeY = Math.max(1, secMaxY - secMinY + 1);
        this.secSizeZ = Math.max(1, secMaxZ - secMinZ + 1);
        this.sections = new PreviewSubChunk[secSizeX * secSizeY * secSizeZ];

        this.controllerInfo = controllerInfo;
        this.overrideInfos = overrideInfos;
        this.basePatternRef = basePatternRef;
        this.dynamicPatternInfos = dynamicPatternInfos;
        this.modifierReplacements = modifierReplacements;
        this.rotation = rotation.getAxis().isHorizontal() ? rotation : EnumFacing.NORTH;
    }

    public int sectionGridIndex(int sx, int sy, int sz) {
        int rx = sx - secMinX;
        int ry = sy - secMinY;
        int rz = sz - secMinZ;
        if (rx < 0 || rx >= secSizeX || ry < 0 || ry >= secSizeY || rz < 0 || rz >= secSizeZ) {
            return -1;
        }
        return (ry * secSizeZ + rz) * secSizeX + rx;
    }

    @Nonnull
    public PreviewSubChunk getOrCreateSection(int sx, int sy, int sz) {
        int idx = sectionGridIndex(sx, sy, sz);
        if (idx < 0) {
            throw new IndexOutOfBoundsException("Section out of grid bounds: (" + sx + ", " + sy + ", " + sz + ")");
        }
        PreviewSubChunk section = sections[idx];
        if (section == null) {
            section = new PreviewSubChunk(sx, sy, sz);
            sections[idx] = section;
        }
        return section;
    }

    @Nullable
    public PreviewSubChunk getSection(int sx, int sy, int sz) {
        int idx = sectionGridIndex(sx, sy, sz);
        return idx < 0 ? null : sections[idx];
    }

    @Nullable
    public PreviewSubChunk getSectionByGridIndex(int gridIndex) {
        if (gridIndex < 0 || gridIndex >= sections.length) {
            return null;
        }
        return sections[gridIndex];
    }

    public int getSectionSlotCount() {
        return sections.length;
    }

    public void setBlockWorld(int wx, int wy, int wz, @Nonnull IBlockState state) {
        int sx = wx >> PreviewSubChunk.SECTION_SHIFT;
        int sy = wy >> PreviewSubChunk.SECTION_SHIFT;
        int sz = wz >> PreviewSubChunk.SECTION_SHIFT;
        PreviewSubChunk section = getOrCreateSection(sx, sy, sz);
        section.setBlock(wx & PreviewSubChunk.SECTION_MASK, wy & PreviewSubChunk.SECTION_MASK, wz & PreviewSubChunk.SECTION_MASK, state);
    }

    public void markDynamicWorld(int wx, int wy, int wz, @Nonnull BlockArray.BlockInformation info) {
        int sx = wx >> PreviewSubChunk.SECTION_SHIFT;
        int sy = wy >> PreviewSubChunk.SECTION_SHIFT;
        int sz = wz >> PreviewSubChunk.SECTION_SHIFT;
        PreviewSubChunk section = getOrCreateSection(sx, sy, sz);
        section.addDynamicSlot(wx & PreviewSubChunk.SECTION_MASK, wy & PreviewSubChunk.SECTION_MASK, wz & PreviewSubChunk.SECTION_MASK, info);
    }

    public void putTileRecordWorld(int wx, int wy, int wz, @Nonnull PreviewSubChunk.TileRecord record) {
        int sx = wx >> PreviewSubChunk.SECTION_SHIFT;
        int sy = wy >> PreviewSubChunk.SECTION_SHIFT;
        int sz = wz >> PreviewSubChunk.SECTION_SHIFT;
        PreviewSubChunk section = getOrCreateSection(sx, sy, sz);
        section.putTileRecord(wx & PreviewSubChunk.SECTION_MASK, wy & PreviewSubChunk.SECTION_MASK, wz & PreviewSubChunk.SECTION_MASK, record);
    }

    public void markRequiresNbtOrAdvancedCheckWorld(int wx, int wy, int wz) {
        int sx = wx >> PreviewSubChunk.SECTION_SHIFT;
        int sy = wy >> PreviewSubChunk.SECTION_SHIFT;
        int sz = wz >> PreviewSubChunk.SECTION_SHIFT;
        PreviewSubChunk section = getSection(sx, sy, sz);
        if (section != null) {
            section.markRequiresNbtOrAdvancedCheck();
        }
    }

    /**
     * Finalizes section summary indices and drops any empty sections created transiently.
     */
    public void finalizeGrid() {
        IntArrayList nonEmpty = new IntArrayList();
        IntArrayList dynamic = new IntArrayList();
        int blocks = 0;
        int tiles = 0;

        for (int i = 0; i < sections.length; i++) {
            PreviewSubChunk section = sections[i];
            if (section == null) {
                continue;
            }
            if (section.isEmpty() && section.getTileRecordCount() == 0) {
                sections[i] = null;
                continue;
            }
            nonEmpty.add(i);
            blocks += section.getNonEmptyCount();
            tiles += section.getTileRecordCount();
            if (section.hasDynamicSlots()) {
                dynamic.add(i);
            }
        }

        this.nonEmptySectionIndices = nonEmpty.toIntArray();
        this.dynamicSectionIndices = dynamic.toIntArray();
        this.totalNonEmptyBlocks = blocks;
        this.totalTileEntities = tiles;
    }

    @Nonnull
    public IBlockState getBlockState(int wx, int wy, int wz) {
        PreviewSubChunk section = getSection(
            wx >> PreviewSubChunk.SECTION_SHIFT,
            wy >> PreviewSubChunk.SECTION_SHIFT,
            wz >> PreviewSubChunk.SECTION_SHIFT
        );
        if (section == null) {
            return AIR;
        }
        return section.getBlockState(wx & PreviewSubChunk.SECTION_MASK, wy & PreviewSubChunk.SECTION_MASK, wz & PreviewSubChunk.SECTION_MASK);
    }

    public boolean isOpaque(int wx, int wy, int wz) {
        PreviewSubChunk section = getSection(
            wx >> PreviewSubChunk.SECTION_SHIFT,
            wy >> PreviewSubChunk.SECTION_SHIFT,
            wz >> PreviewSubChunk.SECTION_SHIFT
        );
        if (section == null) {
            return false;
        }
        return section.isOpaque(wx & PreviewSubChunk.SECTION_MASK, wy & PreviewSubChunk.SECTION_MASK, wz & PreviewSubChunk.SECTION_MASK);
    }

    public boolean isSectionFullyOpaque(int sx, int sy, int sz) {
        PreviewSubChunk section = getSection(sx, sy, sz);
        return section != null && section.isFullyOpaque();
    }

    /**
     * Returns {@code true} if the section and all 6 of its axis-aligned neighbor sections are completely full of opaque cubes,
     * meaning no block face inside this section can ever be visible in full 3D view.
     */
    public boolean isSectionCompletelyOccluded(int sx, int sy, int sz) {
        PreviewSubChunk self = getSection(sx, sy, sz);
        if (self == null || !self.isFullyOpaque()) {
            return false;
        }
        return isSectionFullyOpaque(sx - 1, sy, sz)
            && isSectionFullyOpaque(sx + 1, sy, sz)
            && isSectionFullyOpaque(sx, sy - 1, sz)
            && isSectionFullyOpaque(sx, sy + 1, sz)
            && isSectionFullyOpaque(sx, sy, sz - 1)
            && isSectionFullyOpaque(sx, sy, sz + 1);
    }

    /**
     * Returns {@code true} if all 6 axis-aligned neighbors of the given world voxel are full opaque cubes.
     */
    public boolean areAllSixNeighborsOpaque(int wx, int wy, int wz) {
        return isOpaque(wx - 1, wy, wz)
            && isOpaque(wx + 1, wy, wz)
            && isOpaque(wx, wy - 1, wz)
            && isOpaque(wx, wy + 1, wz)
            && isOpaque(wx, wy, wz - 1)
            && isOpaque(wx, wy, wz + 1);
    }

    @Nullable
    public PreviewSubChunk.TileRecord getTileRecord(int wx, int wy, int wz) {
        PreviewSubChunk section = getSection(
            wx >> PreviewSubChunk.SECTION_SHIFT,
            wy >> PreviewSubChunk.SECTION_SHIFT,
            wz >> PreviewSubChunk.SECTION_SHIFT
        );
        if (section == null) {
            return null;
        }
        return section.getTileRecord(wx & PreviewSubChunk.SECTION_MASK, wy & PreviewSubChunk.SECTION_MASK, wz & PreviewSubChunk.SECTION_MASK);
    }

    @Nullable
    public TileEntity getTileEntity(int wx, int wy, int wz) {
        PreviewSubChunk.TileRecord record = getTileRecord(wx, wy, wz);
        return record == null ? null : record.getTileEntity();
    }

    @Nullable
    public BlockArray.BlockInformation getBlockInformationAtWorldPos(@Nonnull BlockPos worldPos) {
        int px = worldPos.getX();
        int py = worldPos.getY() - yOffset;
        int pz = worldPos.getZ();
        if (px == 0 && py == 0 && pz == 0 && controllerInfo != null) {
            return controllerInfo;
        }
        BlockPos patternPos = new BlockPos(px, py, pz);
        if (overrideInfos != null) {
            BlockArray.BlockInformation override = overrideInfos.get(patternPos);
            if (override != null) {
                return override;
            }
        }
        return basePatternRef == null ? null : basePatternRef.get(patternPos);
    }

    /**
     * Returns the exact primary {@link BlockArray.BlockInformation} (controller, dynamic pattern, or base pattern)
     * at the given grid-local voxel coordinates, without merging modifier replacements into it.
     */
    @Nullable
    public BlockArray.BlockInformation getPrimaryBlockInformationAtGridPos(int wx, int wy, int wz) {
        return getPrimaryBlockInformationAtGridPos(wx, wy, wz, new BlockPos.MutableBlockPos());
    }

    /**
     * Allocation-free overload using a caller-owned {@link BlockPos.MutableBlockPos} scratch key.
     */
    @Nullable
    public BlockArray.BlockInformation getPrimaryBlockInformationAtGridPos(int wx,
                                                                           int wy,
                                                                           int wz,
                                                                           @Nonnull BlockPos.MutableBlockPos reusablePos) {
        int py = wy - yOffset;
        if (wx == 0 && py == 0 && wz == 0 && controllerInfo != null) {
            return controllerInfo;
        }
        reusablePos.setPos(wx, py, wz);
        if (dynamicPatternInfos != null) {
            BlockArray.BlockInformation dyn = dynamicPatternInfos.get(reusablePos);
            if (dyn != null) {
                return dyn;
            }
        }
        if (basePatternRef != null) {
            BlockArray.BlockInformation base = basePatternRef.get(reusablePos);
            if (base != null) {
                return base;
            }
        }
        return overrideInfos == null ? null : overrideInfos.get(reusablePos);
    }

    /**
     * Returns optional modifier replacement {@link BlockArray.BlockInformation} alternatives at the given
     * grid-local voxel coordinates (already rotated to {@link #getRotation()}).
     */
    @Nullable
    public List<BlockArray.BlockInformation> getModifierReplacementsAtGridPos(int wx, int wy, int wz) {
        if (modifierReplacements == null || modifierReplacements.isEmpty()) {
            return null;
        }
        return getModifierReplacementsAtGridPos(wx, wy, wz, new BlockPos.MutableBlockPos());
    }

    /**
     * Allocation-free overload using a caller-owned {@link BlockPos.MutableBlockPos} scratch key.
     */
    @Nullable
    public List<BlockArray.BlockInformation> getModifierReplacementsAtGridPos(int wx,
                                                                              int wy,
                                                                              int wz,
                                                                              @Nonnull BlockPos.MutableBlockPos reusablePos) {
        if (modifierReplacements == null || modifierReplacements.isEmpty()) {
            return null;
        }
        reusablePos.setPos(wx, wy - yOffset, wz);
        return modifierReplacements.get(reusablePos);
    }

    @Nonnull
    public EnumFacing getRotation() {
        return rotation;
    }

    /**
     * Incrementally updates only sections that have dynamic replaceable slots.
     *
     * @return grid indices of sections whose voxel contents (or shared opaque boundary faces) actually changed.
     */
    @Nonnull
    public int[] updateCyclingTick(long tickSnap) {
        return updateCyclingTick(tickSnap, null, false, null);
    }

    @Nonnull
    public int[] updateCyclingTick(long tickSnap,
                                   @Nullable PreviewBlockAccess access,
                                   boolean structureFormed,
                                   @Nullable DynamicMachine machine) {
        if (dynamicSectionIndices.length == 0) {
            return new int[0];
        }
        IntOpenHashSet dirty = null;
        for (int gridIdx : dynamicSectionIndices) {
            PreviewSubChunk section = sections[gridIdx];
            if (section == null) {
                continue;
            }
            int mask = section.updateCyclingTickDetailed(tickSnap, access, structureFormed, machine);
            if ((mask & 1) == 0) {
                continue;
            }
            if (dirty == null) {
                dirty = new IntOpenHashSet(8);
            }
            dirty.add(gridIdx);
            if ((mask & ~1) != 0) {
                int sx = section.secX;
                int sy = section.secY;
                int sz = section.secZ;
                if ((mask & (1 << 1)) != 0) addNonEmptyNeighbor(dirty, sx - 1, sy, sz);
                if ((mask & (1 << 2)) != 0) addNonEmptyNeighbor(dirty, sx + 1, sy, sz);
                if ((mask & (1 << 3)) != 0) addNonEmptyNeighbor(dirty, sx, sy - 1, sz);
                if ((mask & (1 << 4)) != 0) addNonEmptyNeighbor(dirty, sx, sy + 1, sz);
                if ((mask & (1 << 5)) != 0) addNonEmptyNeighbor(dirty, sx, sy, sz - 1);
                if ((mask & (1 << 6)) != 0) addNonEmptyNeighbor(dirty, sx, sy, sz + 1);
            }
        }
        return dirty == null ? new int[0] : dirty.toIntArray();
    }

    private void addNonEmptyNeighbor(IntOpenHashSet dirty, int sx, int sy, int sz) {
        int nIdx = sectionGridIndex(sx, sy, sz);
        if (nIdx >= 0 && sections[nIdx] != null) {
            dirty.add(nIdx);
        }
    }

    public boolean hasDynamicSections() {
        return dynamicSectionIndices.length > 0;
    }

    @Nonnull
    public int[] getNonEmptySectionIndices() {
        return nonEmptySectionIndices;
    }

    @Nonnull
    public int[] getDynamicSectionIndices() {
        return dynamicSectionIndices;
    }

    public int getTotalNonEmptyBlocks() {
        return totalNonEmptyBlocks;
    }

    public int getTotalTileEntities() {
        return totalTileEntities;
    }

    public int getNonEmptySectionCount() {
        return nonEmptySectionIndices.length;
    }

    @Nonnull
    public BlockPos getPatternMin() {
        return patternMin;
    }

    @Nonnull
    public BlockPos getPatternMax() {
        return patternMax;
    }

    @Nonnull
    public BlockPos getSize() {
        return size;
    }

    public int getYOffset() {
        return yOffset;
    }

    @Nonnull
    public BlockPos getWorldMin() {
        return worldMin;
    }

    @Nonnull
    public BlockPos getWorldMax() {
        return worldMax;
    }

    @Nonnull
    public BlockPos getControllerWorldPos() {
        return controllerWorldPos;
    }

    public int getSecMinX() {
        return secMinX;
    }

    public int getSecMinY() {
        return secMinY;
    }

    public int getSecMinZ() {
        return secMinZ;
    }

    public int getSecSizeX() {
        return secSizeX;
    }

    public int getSecSizeY() {
        return secSizeY;
    }

    public int getSecSizeZ() {
        return secSizeZ;
    }

    public long estimateHeapBytes() {
        long bytes = 192L + (long) sections.length * 4L;
        bytes += (long) nonEmptySectionIndices.length * 4L;
        bytes += (long) dynamicSectionIndices.length * 4L;
        for (int idx : nonEmptySectionIndices) {
            PreviewSubChunk section = sections[idx];
            if (section != null) {
                bytes += section.estimateHeapBytes();
            }
        }
        return bytes;
    }
}
