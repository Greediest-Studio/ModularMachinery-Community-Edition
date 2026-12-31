package com.shiver.mmceu.core;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.BitArray;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.BlockStateContainer;
import net.minecraft.world.chunk.BlockStatePaletteHashMap;
import net.minecraft.world.chunk.BlockStatePaletteLinear;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.EmptyChunk;
import net.minecraft.world.chunk.IBlockStatePalette;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

/**
 * Short-lived read-only view of a vanilla 1.12 section. Use on the world thread only.
 * A single write can replace both the palette and its backing words.
 */
public final class PackedBlockSection {
    private static final MethodHandle STORAGE = getter("storage", "field_186021_b", BitArray.class);
    private static final MethodHandle PALETTE = getter("palette", "field_186022_c", IBlockStatePalette.class);
    private static final Method CHUNK_GET_BLOCK_STATE =
            chunkMethod("getBlockState", "func_186032_a", int.class, int.class, int.class);
    private static final Method CHUNK_GET_STORAGE_ARRAY = chunkMethod("getBlockStorageArray", "func_76587_i");
    private static final ClassValue<Boolean> STANDARD_CHUNK = new ClassValue<Boolean>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (!Chunk.class.isAssignableFrom(type)
                    || EmptyChunk.class.isAssignableFrom(type)
                    || CHUNK_GET_BLOCK_STATE == null
                    || CHUNK_GET_STORAGE_ARRAY == null) {
                return Boolean.FALSE;
            }
            try {
                return type.getMethod(CHUNK_GET_BLOCK_STATE.getName(), int.class, int.class, int.class)
                                        .getDeclaringClass()
                                == Chunk.class
                        && type.getMethod(CHUNK_GET_STORAGE_ARRAY.getName()).getDeclaringClass() == Chunk.class;
            } catch (NoSuchMethodException | RuntimeException ignored) {
                return Boolean.FALSE;
            }
        }
    };
    private static final long ONES = 0x1111111111111111L;

    private IBlockStatePalette palette;
    private long[] words;
    private int bits;

    public PackedBlockSection() {}

    @Nullable
    private static MethodHandle getter(String name, String srg, Class<?> type) {
        for (String candidate : new String[] {name, srg}) {
            try {
                Field field = BlockStateContainer.class.getDeclaredField(candidate);
                if (field.getType() == type) {
                    field.setAccessible(true);
                    return MethodHandles.lookup().unreflectGetter(field);
                }
            } catch (NoSuchFieldException ignored) {
                // Development and production use different field names.
            } catch (IllegalAccessException | RuntimeException inaccessible) {
                return null;
            }
        }
        return null;
    }

    @Nullable
    private static Method chunkMethod(String name, String srg, Class<?>... params) {
        for (String candidate : new String[] {name, srg}) {
            try {
                return Chunk.class.getDeclaredMethod(candidate, params);
            } catch (NoSuchMethodException ignored) {
                // Development and production use different method names.
            } catch (RuntimeException inaccessible) {
                return null;
            }
        }
        return null;
    }

    private static boolean isStandardChunk(Chunk chunk) {
        Class<?> type = chunk.getClass();
        return type == Chunk.class || STANDARD_CHUNK.get(type);
    }

    /** Rebinds this view in place to a vanilla section without allocating, or clears and returns false. */
    public boolean bind(Chunk chunk, int section) {
        if (STORAGE == null
                || PALETTE == null
                || section < 0
                || section >= 16
                || !isStandardChunk(chunk)
                || chunk.getWorld().getWorldType() == WorldType.DEBUG_ALL_BLOCK_STATES) {
            clear();
            return false;
        }
        ExtendedBlockStorage storage = chunk.getBlockStorageArray()[section];
        if (storage == null || storage.getClass() != ExtendedBlockStorage.class) {
            clear();
            return false;
        }
        BlockStateContainer data = storage.getData();
        if (data == null || data.getClass() != BlockStateContainer.class) {
            clear();
            return false;
        }
        try {
            BitArray array = (BitArray) STORAGE.invokeExact(data);
            IBlockStatePalette pal = (IBlockStatePalette) PALETTE.invokeExact(data);
            if (array == null || array.getClass() != BitArray.class || array.size() != 4096 || pal == null) {
                clear();
                return false;
            }
            // 4096 entries take exactly 64 longs per bit. Global registry IDs and
            // modded palettes need their own decoding, so leave those to Minecraft.
            long[] backing = array.getBackingLongArray();
            int width = backing.length / 64;
            if (backing.length != width * 64
                    || width < 4
                    || width > 8
                    || pal.getClass()
                            != (width == 4 ? BlockStatePaletteLinear.class : BlockStatePaletteHashMap.class)) {
                clear();
                return false;
            }
            palette = pal;
            words = backing;
            bits = width;
            return true;
        } catch (Throwable inaccessible) {
            clear();
            return false;
        }
    }

    /** Drops chunk storage references so a reusable view never retains a section across yields. */
    public void clear() {
        palette = null;
        words = null;
        bits = 0;
    }

    /** Returns null when the caller must use the chunk's normal state lookup. */
    @Nullable
    public static PackedBlockSection open(Chunk chunk, int section) {
        PackedBlockSection view = new PackedBlockSection();
        return view.bind(chunk, section) ? view : null;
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
