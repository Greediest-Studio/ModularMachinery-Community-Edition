package com.shiver.mmceu.core;

import java.lang.reflect.Field;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.BitArray;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.BlockStateContainer;
import net.minecraft.world.chunk.BlockStatePaletteHashMap;
import net.minecraft.world.chunk.BlockStatePaletteLinear;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IBlockStatePalette;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

/**
 * Short-lived read-only view of a vanilla 1.12 section. Use on the world thread only.
 * A single write can replace both the palette and its backing words.
 */
public final class PackedBlockSection {
    private static final Field STORAGE = field("storage", "field_186021_b", BitArray.class);
    private static final Field PALETTE = field("palette", "field_186022_c", IBlockStatePalette.class);
    private static final long ONES = 0x1111111111111111L;

    private final IBlockStatePalette palette;
    private final long[] words;
    private final int bits;

    private PackedBlockSection(IBlockStatePalette palette, long[] words, int bits) {
        this.palette = palette;
        this.words = words;
        this.bits = bits;
    }

    @Nullable
    private static Field field(String name, String srg, Class<?> type) {
        for (String candidate : new String[] {name, srg}) {
            try {
                Field field = BlockStateContainer.class.getDeclaredField(candidate);
                if (field.getType() == type) {
                    field.setAccessible(true);
                    return field;
                }
            } catch (NoSuchFieldException ignored) {
                // Development and production use different field names.
            } catch (RuntimeException inaccessible) {
                return null;
            }
        }
        return null;
    }

    /** Returns null when the caller must use the chunk's normal state lookup. */
    @Nullable
    public static PackedBlockSection open(Chunk chunk, int section) {
        if (STORAGE == null
                || PALETTE == null
                || section < 0
                || section >= 16
                || chunk.getClass() != Chunk.class
                || chunk.getWorld().getWorldType() == WorldType.DEBUG_ALL_BLOCK_STATES) {
            return null;
        }
        ExtendedBlockStorage storage = chunk.getBlockStorageArray()[section];
        if (storage == null || storage.getClass() != ExtendedBlockStorage.class) {
            return null;
        }
        BlockStateContainer data = storage.getData();
        if (data == null || data.getClass() != BlockStateContainer.class) {
            return null;
        }
        try {
            BitArray array = (BitArray) STORAGE.get(data);
            IBlockStatePalette palette = (IBlockStatePalette) PALETTE.get(data);
            if (array == null || array.getClass() != BitArray.class || array.size() != 4096 || palette == null) {
                return null;
            }
            // 4096 entries take exactly 64 longs per bit. Global registry IDs and
            // modded palettes need their own decoding, so leave those to Minecraft.
            long[] words = array.getBackingLongArray();
            int bits = words.length / 64;
            if (words.length != bits * 64
                    || bits < 4
                    || bits > 8
                    || palette.getClass()
                            != (bits == 4 ? BlockStatePaletteLinear.class : BlockStatePaletteHashMap.class)) {
                return null;
            }
            return new PackedBlockSection(palette, words, bits);
        } catch (IllegalAccessException inaccessible) {
            return null;
        }
    }

    public boolean hasPackedRows() {
        return bits == 4;
    }

    public int capacity() {
        return 1 << bits;
    }

    @Nullable
    public IBlockState entry(int id) {
        return palette.getBlockState(id);
    }

    public IBlockState state(int id) {
        IBlockState value = entry(id);
        return value != null ? value : Blocks.AIR.getDefaultState();
    }

    /** Local YZX index. Five to seven bit entries can cross a word boundary. */
    public int idAt(int index) {
        int bit = index * bits;
        int word = bit >>> 6;
        int shift = bit & 63;
        long value = words[word] >>> shift;
        if (shift + bits > 64) {
            value |= words[word + 1] << (64 - shift);
        }
        return (int) value & (capacity() - 1);
    }

    /** Four-bit sections store exactly one X row per word. */
    public long row(int y, int z) {
        return words[((y & 15) << 4) | (z & 15)];
    }

    /** One low bit per nibble in the requested X span, which must stay in one row. */
    public static long lanes(int x, int count) {
        return (ONES >>> ((16 - count) * 4)) << ((x & 15) * 4);
    }

    /** One low bit for each matching X, with no carry between adjacent nibbles. */
    public static long positions(long row, int id) {
        long diff = row ^ (ONES * id);
        diff |= diff >>> 2;
        return ~(diff | (diff >>> 1)) & ONES;
    }
}
