package com.shiver.mmceu.assembly;

import com.shiver.mmceu.assembly.AssemblyPlan.Target;
import com.shiver.mmceu.assembly.StructureMaterialAggregator.Ingredient;
import com.shiver.mmceu.assembly.source.CompositeMaterialSource;
import com.shiver.mmceu.assembly.source.MaterialSource;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;

public final class AssemblySession {
    public enum Mode {
        ASSEMBLE,
        DISASSEMBLE
    }

    public enum Status {
        RUNNING,
        COMPLETED,
        CANCELLED,
        STOPPED_CHUNK_UNLOADED,
        STOPPED_PERMISSION,
        STOPPED_OBSTRUCTED,
        STOPPED_UNSUPPORTED,
        STOPPED_EDIT_FAILED,
        STOPPED_MISSING_MATERIAL,
        STOPPED_STORAGE_FULL
    }

    public final UUID playerId;
    public final Mode mode;
    public final boolean creativeMode;
    private final AssemblyPlan plan;
    private final int ox, oy, oz;
    private final CompositeMaterialSource materials;
    private int processed, changed;

    private static final class MaterialNeed {
        final int firstCell;
        int units;

        MaterialNeed(int firstCell) {
            this.firstCell = firstCell;
        }
    }

    private final Map<Ingredient, MaterialNeed> required = new LinkedHashMap<>();
    private int checked;
    private boolean checking;
    private Iterator<Map.Entry<Ingredient, MaterialNeed>> stock;
    private Status status = Status.RUNNING;
    private Shortage shortage;

    public AssemblySession(
            UUID playerId,
            Mode mode,
            boolean creativeMode,
            AssemblyPlan plan,
            int x,
            int y,
            int z,
            MaterialSource materials) {
        this.playerId = Objects.requireNonNull(playerId);
        this.mode = Objects.requireNonNull(mode);
        this.creativeMode = creativeMode;
        this.plan = Objects.requireNonNull(plan);
        ox = x;
        oy = y;
        oz = z;
        this.materials = materials instanceof CompositeMaterialSource
                ? (CompositeMaterialSource) materials
                : new CompositeMaterialSource(Objects.requireNonNull(materials));
        checking = !creativeMode
                && mode == Mode.ASSEMBLE
                && com.shiver.mmceu.core.config.MMCEUConfig.current.server.needAllBlocks;
        if (plan.size() == 0) {
            status = Status.COMPLETED;
        }
    }

    public Status status() {
        return status;
    }

    public int processed() {
        return processed;
    }

    public int changed() {
        return changed;
    }

    public int remaining() {
        return plan.size() - processed;
    }

    @Nullable
    public Shortage shortage() {
        return shortage;
    }

    void cancel() {
        if (status == Status.RUNNING) {
            status = Status.CANCELLED;
        }
    }

    void step(AssemblyWorldAccess world) {
        boolean remove = mode == Mode.DISASSEMBLE;
        if (checking && checked == plan.size()) {
            if (stock == null) stock = required.entrySet().iterator();
            if (stock.hasNext()) {
                var entry = stock.next();
                Ingredient material = entry.getKey();
                int n = entry.getValue().units;
                int available = material.isFluid()
                        ? materials.extractFluid(material.fluidTemplate(), n, true)
                        : materials.extractItem(material.itemTemplate(), n, true);
                if (available < n) {
                    status = Status.STOPPED_MISSING_MATERIAL;
                    int i = entry.getValue().firstCell;
                    shortage = new Shortage(ox + plan.x(i), oy + plan.y(i), oz + plan.z(i), material, n - available);
                }
                return;
            }
            checking = false;
            required.clear();
            stock = null;
        }
        int index = checking ? checked : remove ? remaining() - 1 : processed;
        int x = ox + plan.x(index), y = oy + plan.y(index), z = oz + plan.z(index);
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            status = Status.STOPPED_CHUNK_UNLOADED;
            return;
        }
        Target target = plan.target(index);
        IBlockState actual = world.getBlockState(x, y, z);
        boolean needTile =
                target.matcher.requiresTileNbt() || (remove && actual.getBlock().hasTileEntity(actual));
        NBTTagCompound tile = needTile ? world.getTileNbt(x, y, z) : null;
        boolean matches = target.matcher.match(actual, tile) == null;
        boolean needsEdit = remove ? matches && actual.getMaterial() != Material.AIR : !matches;
        if (checking) {
            if (needsEdit && world.isReplaceable(x, y, z)) {
                if (target.material == null) {
                    status = Status.STOPPED_UNSUPPORTED;
                    return;
                }
                MaterialNeed need = required.get(target.material);
                if (need == null) {
                    need = new MaterialNeed(index);
                    required.put(target.material, need);
                }
                need.units = Math.addExact(need.units, target.material.units());
            }
            checked++;
            return;
        }
        if (needsEdit) {
            if (!world.canPlayerEdit(playerId, x, y, z)) {
                status = Status.STOPPED_PERMISSION;
                return;
            }
            if (!remove && !world.isReplaceable(x, y, z)) {
                world.skipped(playerId, x, y, z, false);
                advance();
                return;
            }
            if (!remove && target.matcher.match(target.state, target.nbt) != null) {
                status = Status.STOPPED_UNSUPPORTED;
                return;
            }
            Ingredient material = remove && actual != target.state
                    ? StructureMaterialAggregator.resolve(actual, target.nbt)
                    : target.material;
            if (!creativeMode && material == null) {
                status = Status.STOPPED_UNSUPPORTED;
                return;
            }
            int result;
            if (creativeMode) {
                boolean changedWorld = remove ? world.removeFor(playerId, x, y, z) : place(world, x, y, z, target);
                result = changedWorld ? 0 : -1;
            } else if (remove) {
                result = materials.recoverExact(
                        material.itemTemplate(),
                        material.fluidTemplate(),
                        material.units(),
                        () -> world.removeFor(playerId, x, y, z),
                        () -> world.placeBlock(x, y, z, actual, tile));
            } else {
                result = materials.supplyExact(
                        material.itemTemplate(),
                        material.fluidTemplate(),
                        material.units(),
                        () -> place(world, x, y, z, target));
            }
            if (result < 0) {
                status = Status.STOPPED_EDIT_FAILED;
                return;
            }
            if (result > 0) {
                if (remove) status = Status.STOPPED_STORAGE_FULL;
                else {
                    world.skipped(playerId, x, y, z, true);
                    advance();
                }
                return;
            }
            changed++;
        }
        advance();
    }

    private void advance() {
        if (++processed == plan.size()) {
            status = Status.COMPLETED;
        }
    }

    private boolean place(AssemblyWorldAccess world, int x, int y, int z, Target target) {
        return world.placeFor(playerId, x, y, z, target.state, target.nbt == null ? null : target.nbt.copy());
    }

    public static final class Shortage {
        public final int x, y, z, amount;
        public final Ingredient material;

        private Shortage(int x, int y, int z, Ingredient material, int amount) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.material = material;
            this.amount = amount;
        }
    }
}
