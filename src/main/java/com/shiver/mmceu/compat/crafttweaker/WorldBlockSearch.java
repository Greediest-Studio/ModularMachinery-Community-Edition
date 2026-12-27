package com.shiver.mmceu.compat.crafttweaker;

import com.shiver.mmceu.compat.crafttweaker.callback.IBlockStatePredicate;
import com.shiver.mmceu.core.PackedBlockSection;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.world.IBlockPos;
import crafttweaker.api.world.IWorld;
import crafttweaker.mc1120.block.MCBlockState;
import crafttweaker.mc1120.world.MCBlockPos;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldType;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import stanhebben.zenscript.annotations.ZenExpansion;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenExpansion("crafttweaker.world.IWorld")
public final class WorldBlockSearch {
    private static final int MAX_VOLUME = 1 << 20;

    private static final IBlockPos[] NO_MATCHES = new IBlockPos[0];

    private WorldBlockSearch() {}

    @Nullable
    @ZenMethod
    public static IBlockPos findLoadedBlock(IWorld world, IBlockPos from, IBlockPos to, String blockId) {
        return scan(world, from, to, byId(blockId), null);
    }

    /** The predicate must be a pure function of the stored state for this query. */
    @Nullable
    @ZenMethod
    public static IBlockPos findLoadedBlock(
            IWorld world, IBlockPos from, IBlockPos to, IBlockStatePredicate predicate) {
        return scan(world, from, to, byState(predicate), null);
    }

    @ZenMethod
    public static IBlockPos[] findAllLoadedBlocks(IWorld world, IBlockPos from, IBlockPos to, String blockId) {
        return findAll(world, from, to, byId(blockId));
    }

    /** Each stored state is tested at most once, but every matching position is returned. */
    @ZenMethod
    public static IBlockPos[] findAllLoadedBlocks(
            IWorld world, IBlockPos from, IBlockPos to, IBlockStatePredicate predicate) {
        return findAll(world, from, to, byState(predicate));
    }

    @Nullable
    private static Predicate<IBlockState> byId(String blockId) {
        if (blockId == null || blockId.isEmpty()) {
            return null;
        }
        ResourceLocation id = new ResourceLocation(blockId);
        // The defaulted vanilla registry resolves missing keys to air.
        if (!Block.REGISTRY.containsKey(id)) {
            return null;
        }
        return new BlockMatch(Block.REGISTRY.getObject(id));
    }

    private static final class BlockMatch implements Predicate<IBlockState> {
        private final Block target;

        BlockMatch(Block target) {
            this.target = target;
        }

        @Override
        public boolean test(IBlockState state) {
            return state.getBlock() == target;
        }
    }

    @Nullable
    private static Predicate<IBlockState> byState(IBlockStatePredicate predicate) {
        if (predicate == null) {
            return null;
        }
        // Stored states are canonical. Never share script results across queries.
        IdentityHashMap<IBlockState, Boolean> decisions = new IdentityHashMap<>();
        return state -> {
            Boolean result = decisions.get(state);
            if (result == null) {
                result = predicate.test(new MCBlockState(state));
                decisions.put(state, result);
            }
            return result;
        };
    }

    private static IBlockPos[] findAll(
            IWorld world, IBlockPos from, IBlockPos to, @Nullable Predicate<IBlockState> match) {
        List<IBlockPos> results = new ArrayList<>();
        scan(world, from, to, match, results);
        return results.toArray(NO_MATCHES);
    }

    /** A null output requests an early return on the first match, without allocating a list. */
    @Nullable
    private static IBlockPos scan(
            IWorld source,
            IBlockPos from,
            IBlockPos to,
            @Nullable Predicate<IBlockState> match,
            @Nullable List<IBlockPos> results) {
        if (match == null
                || source == null
                || !(source.getInternal() instanceof World world)
                || world.isRemote
                || from == null
                || to == null) {
            return null;
        }
        String method = results == null ? "findLoadedBlock" : "findAllLoadedBlocks";
        if (world instanceof WorldServer server && !server.isCallingFromMinecraftThread()) {
            throw new IllegalStateException(method + " requires the server thread");
        }
        int minX = Math.max(-30000000, Math.min(from.getX(), to.getX()));
        int minY = Math.max(0, Math.min(from.getY(), to.getY()));
        int minZ = Math.max(-30000000, Math.min(from.getZ(), to.getZ()));
        int maxX = Math.min(29999999, Math.max(from.getX(), to.getX()));
        int maxY = Math.min(255, Math.max(from.getY(), to.getY()));
        int maxZ = Math.min(29999999, Math.max(from.getZ(), to.getZ()));
        if (minX > maxX || minY > maxY || minZ > maxZ) {
            return null;
        }
        long volume = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        if (volume > MAX_VOLUME) {
            throw new IllegalArgumentException(method + " exceeds " + MAX_VOLUME + " blocks");
        }

        IChunkProvider provider = world.getChunkProvider();
        boolean debug = world.getWorldType() == WorldType.DEBUG_ALL_BLOCK_STATES;
        IBlockState previous = null;
        boolean matches = false;
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                Chunk chunk = provider.getLoadedChunk(cx, cz);
                if (chunk == null) {
                    continue;
                }
                int x0 = Math.max(minX, cx << 4), x1 = Math.min(maxX, (cx << 4) + 15);
                int z0 = Math.max(minZ, cz << 4), z1 = Math.min(maxZ, (cz << 4) + 15);
                // Debug worlds and custom chunks may synthesize states outside the storage array.
                boolean stored = !debug && chunk.getClass() == Chunk.class;
                for (int section = minY >> 4; section <= maxY >> 4; section++) {
                    int y0 = Math.max(minY, section << 4), y1 = Math.min(maxY, (section << 4) + 15);
                    boolean empty = stored && chunk.getBlockStorageArray()[section] == Chunk.NULL_BLOCK_STORAGE;
                    if (empty) {
                        IBlockState air = Blocks.AIR.getDefaultState();
                        if (previous != air) {
                            previous = air;
                            matches = match.test(air);
                        }
                        if (!matches) {
                            continue;
                        }
                    } else if (stored) {
                        PackedBlockSection packed = PackedBlockSection.open(chunk, section);
                        if (packed != null) {
                            IBlockPos hit = packed.hasPackedRows()
                                    ? scanRows(packed, match, results, x0, x1, y0, y1, z0, z1)
                                    : scanWide(packed, match, results, x0, x1, y0, y1, z0, z1);
                            if (hit != null) return hit;
                            continue;
                        }
                    }
                    for (int y = y0; y <= y1; y++) {
                        for (int z = z0; z <= z1; z++) {
                            for (int x = x0; x <= x1; x++) {
                                if (!empty) {
                                    IBlockState state = chunk.getBlockState(x, y, z);
                                    if (state != previous) {
                                        previous = state;
                                        matches = match.test(state);
                                    }
                                }
                                if (matches) {
                                    IBlockPos pos = new MCBlockPos(x, y, z);
                                    if (results == null) {
                                        return pos;
                                    }
                                    results.add(pos);
                                }
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    /** Local palettes keep obsolete entries. Only an ID lookup can test those eagerly. */
    @Nullable
    private static IBlockPos scanRows(
            PackedBlockSection section,
            Predicate<IBlockState> match,
            @Nullable List<IBlockPos> results,
            int x0,
            int x1,
            int y0,
            int y1,
            int z0,
            int z1) {
        int unseen = 0, accepted = 0;
        for (int id = 0; id < 16; id++) {
            IBlockState state = section.entry(id);
            if (state == null) break;
            if (match instanceof BlockMatch) {
                if (match.test(state)) accepted |= 1 << id;
            } else {
                unseen |= 1 << id;
            }
        }
        long span = PackedBlockSection.lanes(x0, x1 - x0 + 1);
        int base = x0 & ~15;
        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                if ((unseen | accepted) == 0) return null;
                long row = section.row(y, z);
                long hits = 0;
                if (unseen == 0) {
                    for (int ids = accepted; ids != 0; ids &= ids - 1) {
                        hits |= PackedBlockSection.positions(row, Integer.numberOfTrailingZeros(ids));
                    }
                    hits &= span;
                } else {
                    // Visit distinct states in order of their first actual X, never
                    // running a script on a stale entry or beyond an early hit.
                    long remaining = span;
                    while (remaining != 0) {
                        int shift = Long.numberOfTrailingZeros(remaining);
                        int id = (int) (row >>> shift) & 15;
                        int bit = 1 << id;
                        if ((unseen & bit) != 0) {
                            unseen &= ~bit;
                            if (match.test(section.state(id))) accepted |= bit;
                        }
                        long group = PackedBlockSection.positions(row, id) & remaining;
                        if ((accepted & bit) != 0) {
                            hits |= group;
                            if (results == null) break;
                        }
                        remaining &= ~group;
                    }
                }
                while (hits != 0) {
                    int x = base + (Long.numberOfTrailingZeros(hits) >>> 2);
                    IBlockPos pos = new MCBlockPos(x, y, z);
                    if (results == null) return pos;
                    results.add(pos);
                    hits &= hits - 1;
                }
            }
        }
        return null;
    }

    @Nullable
    private static IBlockPos scanWide(
            PackedBlockSection section,
            Predicate<IBlockState> match,
            @Nullable List<IBlockPos> results,
            int x0,
            int x1,
            int y0,
            int y1,
            int z0,
            int z1) {
        byte[] decisions = new byte[section.capacity()];
        if (match instanceof BlockMatch) {
            boolean any = false;
            for (int id = 0; id < decisions.length; id++) {
                IBlockState state = section.entry(id);
                if (state == null) break;
                decisions[id] = (byte) (match.test(state) ? 1 : -1);
                any |= decisions[id] > 0;
            }
            if (!any) return null;
        }
        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                int index = ((y & 15) << 8) | ((z & 15) << 4) | (x0 & 15);
                for (int x = x0; x <= x1; x++) {
                    int id = section.idAt(index++);
                    if (decisions[id] == 0) {
                        decisions[id] = (byte) (match.test(section.state(id)) ? 1 : -1);
                    }
                    if (decisions[id] > 0) {
                        IBlockPos pos = new MCBlockPos(x, y, z);
                        if (results == null) return pos;
                        results.add(pos);
                    }
                }
            }
        }
        return null;
    }
}
