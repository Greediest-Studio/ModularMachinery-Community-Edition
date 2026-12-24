package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.structure.StructureBlueprint;
import crafttweaker.annotations.ZenRegister;
import java.util.*;
import net.minecraft.nbt.NBTTagCompound;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.structure.WorldStructureAccess;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import stanhebben.zenscript.annotations.ZenClass;

@ZenRegister
@ZenClass("mods.modularmachinery.BlockArray")
public class BlockArray {
    static final class Cell {
        BlockMatcher matcher;
        String tag;
        FunctionalSlotKind kind;
        NBTTagCompound preview;
        Cell(BlockMatcher matcher) { this.matcher = matcher; }
    }

    final Map<BlockPos, Cell> cells = new LinkedHashMap<>();

    public StructureBlueprint blueprint() { return blueprint(Collections.emptyList()); }

    StructureBlueprint blueprint(List<MultiBlockModifierReplacement> modifiers) {
        StructureBlueprint.Builder out = StructureBlueprint.builder();
        Map<BlockPos, Cell> all = new LinkedHashMap<>(cells);
        for (MultiBlockModifierReplacement modifier : modifiers)
            modifier.getBlockArray().cells.forEach(all::putIfAbsent);
        all.forEach((pos, cell) -> {
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            BlockMatcher matcher = cell.matcher;
            FunctionalSlotKind kind = cell.kind;
            String tag = cell.tag;
            NBTTagCompound data = new NBTTagCompound();
            if (cell.preview != null) data.setTag("Preview", cell.preview.copy());
            for (MultiBlockModifierReplacement replacement : modifiers) {
                Cell alternative = replacement.getBlockArray().cells.get(pos);
                if (alternative == null) continue;
                if (alternative != cell) matcher = matcher.or(alternative.matcher);
                kind = FunctionalSlotKind.MODIFIER;
                tag = replacement.name;
                data.setString("Modifier", tag);
            }
            if (kind == null && tag != null) kind = FunctionalSlotKind.HATCH;
            if (kind == null) out.place(x, y, z, matcher);
            else out.slot(x, y, z, matcher, kind, tag, null, data.isEmpty() ? null : data);
        });
        return out.build();
    }

    boolean matches(World world, BlockPos origin, EnumFacing facing) {
        return world != null && matches(new WorldStructureAccess(world), origin, facing);
    }

    boolean matches(StructureAccess world, BlockPos origin, EnumFacing facing) {
        if (world == null || cells.isEmpty()) return false;
        Rotation rotation = Rotation.values()[(facing.getHorizontalIndex() + 2) & 3];
        for (Map.Entry<BlockPos, Cell> entry : cells.entrySet()) {
            BlockPos pos = origin.add(entry.getKey().rotate(rotation));
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            if (!world.isChunkLoaded(x >> 4, z >> 4)) return false;
            BlockMatcher matcher = entry.getValue().matcher.rotated(rotation);
            if (matcher.match(world, x, y, z, world.getBlockState(x, y, z),
                    matcher.requiresTileNbt() ? world.getTileNbt(x, y, z) : null) != null)
                return false;
        }
        return true;
    }
}
