package com.shiver.mmceu.core.item;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.shiver.mmceu.machine.BlockController;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks two-point construct tool selections per player (server-side) and for the local client,
 * and exports selected world regions to valid MMCEU machine structure JSON.
 */
public final class ConstructSelection {
    public static final int MAX_VOLUME = 65536;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Map<UUID, Selection> SERVER_SELECTIONS = new ConcurrentHashMap<>();
    private static volatile Selection clientSelection = Selection.EMPTY;

    private ConstructSelection() {}

    public static final class Selection {
        public static final Selection EMPTY = new Selection(null, null, 0);
        @Nullable public final BlockPos pos1;
        @Nullable public final BlockPos pos2;
        public final int dimension;

        public Selection(@Nullable BlockPos pos1, @Nullable BlockPos pos2, int dimension) {
            this.pos1 = pos1 == null ? null : pos1.toImmutable();
            this.pos2 = pos2 == null ? null : pos2.toImmutable();
            this.dimension = dimension;
        }

        public boolean isEmpty() { return pos1 == null && pos2 == null; }
        public boolean isComplete() { return pos1 != null && pos2 != null; }

        public long volume() {
            if (!isComplete()) return 0L;
            long dx = Math.abs((long) pos2.getX() - pos1.getX()) + 1L;
            long dy = Math.abs((long) pos2.getY() - pos1.getY()) + 1L;
            long dz = Math.abs((long) pos2.getZ() - pos1.getZ()) + 1L;
            return dx * dy * dz;
        }
    }

    public interface BlockSource {
        IBlockState getBlockState(int x, int y, int z);
    }

    public static Selection getServer(UUID playerId) {
        return SERVER_SELECTIONS.getOrDefault(playerId, Selection.EMPTY);
    }

    public static Selection setPos1(UUID playerId, BlockPos pos, int dimension) {
        Selection prev = getServer(playerId);
        BlockPos p2 = prev.dimension == dimension ? prev.pos2 : null;
        Selection next = new Selection(pos, p2, dimension);
        SERVER_SELECTIONS.put(playerId, next);
        return next;
    }

    public static Selection setPos2(UUID playerId, BlockPos pos, int dimension) {
        Selection prev = getServer(playerId);
        BlockPos p1 = prev.dimension == dimension ? prev.pos1 : null;
        Selection next = new Selection(p1, pos, dimension);
        SERVER_SELECTIONS.put(playerId, next);
        return next;
    }

    public static void clearServer(UUID playerId) {
        SERVER_SELECTIONS.remove(playerId);
    }

    public static Selection clientSelection() { return clientSelection; }

    public static void setClientSelection(@Nullable Selection selection) {
        clientSelection = selection == null ? Selection.EMPTY : selection;
    }

    public static final class ExportResult {
        public final String json;
        public final int blockCount;
        @Nullable public final EnumFacing controllerFacing;

        public ExportResult(String json, int blockCount, @Nullable EnumFacing controllerFacing) {
            this.json = json;
            this.blockCount = blockCount;
            this.controllerFacing = controllerFacing;
        }
    }

    public static ExportResult exportWorld(World world, Selection selection, String registryName, String localizedName) {
        return export((x, y, z) -> world.getBlockState(new BlockPos(x, y, z)),
                selection.pos1, selection.pos2, registryName, localizedName);
    }

    public static ExportResult export(BlockSource source, BlockPos pos1, BlockPos pos2,
                                      String registryName, String localizedName) {
        if (pos1 == null || pos2 == null) throw new IllegalArgumentException("Incomplete selection");
        int minX = Math.min(pos1.getX(), pos2.getX());
        int minY = Math.min(pos1.getY(), pos2.getY());
        int minZ = Math.min(pos1.getZ(), pos2.getZ());
        int maxX = Math.max(pos1.getX(), pos2.getX());
        int maxY = Math.max(pos1.getY(), pos2.getY());
        int maxZ = Math.max(pos1.getZ(), pos2.getZ());
        long vol = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        if (vol > MAX_VOLUME) throw new IllegalArgumentException("Selection exceeds max volume " + MAX_VOLUME);

        BlockPos origin = null;
        EnumFacing facing = null;
        for (int y = minY; y <= maxY && origin == null; y++) {
            for (int z = minZ; z <= maxZ && origin == null; z++) {
                for (int x = minX; x <= maxX; x++) {
                    IBlockState state = source.getBlockState(x, y, z);
                    if (state.getBlock() instanceof BlockController) {
                        origin = new BlockPos(x, y, z);
                        facing = state.getValue(BlockController.FACING);
                        break;
                    }
                }
            }
        }
        if (origin == null) {
            origin = new BlockPos(minX, minY, minZ);
        }

        // Group identical block descriptors by Y layer and preserve deterministic order.
        List<int[]> entries = new ArrayList<>();
        Map<String, List<int[]>> byElement = new LinkedHashMap<>();
        int count = 0;
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    IBlockState state = source.getBlockState(x, y, z);
                    Block block = state.getBlock();
                    if (block == Blocks.AIR) continue;
                    int rx = x - origin.getX();
                    int ry = y - origin.getY();
                    int rz = z - origin.getZ();
                    if (rx == 0 && ry == 0 && rz == 0 && block instanceof BlockController) continue;
                    int[] rotated = rotateToNorth(rx, rz, facing);
                    String descriptor = formatState(state);
                    byElement.computeIfAbsent(descriptor, k -> new ArrayList<>())
                            .add(new int[]{rotated[0], ry, rotated[1]});
                    entries.add(new int[]{rotated[0], ry, rotated[1]});
                    count++;
                }
            }
        }

        JsonObject root = new JsonObject();
        root.addProperty("registryname", registryName == null || registryName.isEmpty() ? "exported_machine" : registryName);
        root.addProperty("localizedname", localizedName == null || localizedName.isEmpty() ? "Exported Machine" : localizedName);
        root.addProperty("color", "FFFFFF");
        JsonArray parts = new JsonArray();
        for (Map.Entry<String, List<int[]>> entry : byElement.entrySet()) {
            List<int[]> coords = entry.getValue();
            coords.sort(Comparator.comparingInt((int[] c) -> c[1]).thenComparingInt(c -> c[2]).thenComparingInt(c -> c[0]));
            for (int[] c : coords) {
                JsonObject part = new JsonObject();
                part.addProperty("x", c[0]);
                part.addProperty("y", c[1]);
                part.addProperty("z", c[2]);
                part.addProperty("elements", entry.getKey());
                parts.add(part);
            }
        }
        root.add("parts", parts);
        return new ExportResult(GSON.toJson(root), count, facing);
    }

    /** Inverse of HorizontalRotation so an exported structure is canonicalized to facing NORTH. */
    static int[] rotateToNorth(int rx, int rz, @Nullable EnumFacing facing) {
        if (facing == null || facing == EnumFacing.NORTH) return new int[]{rx, rz};
        switch (facing) {
            case EAST:  return new int[]{rz, -rx};
            case SOUTH: return new int[]{-rx, -rz};
            case WEST:  return new int[]{-rz, rx};
            default:    return new int[]{rx, rz};
        }
    }

    static String formatState(IBlockState state) {
        Block block = state.getBlock();
        ResourceLocation id = Block.REGISTRY.getNameForObject(block);
        String name = id == null ? "minecraft:air" : id.toString();
        int meta = block.getMetaFromState(state);
        return meta == 0 ? name : name + "@" + meta;
    }
}
