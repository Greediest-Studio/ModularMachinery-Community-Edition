package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.machine.component.ModifierLedger.Factor;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import com.shiver.mmceu.structure.spec.StructureModifierSpec;
import crafttweaker.annotations.ZenRegister;
import java.util.*;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.BlockPos;
import stanhebben.zenscript.annotations.ZenClass;

@ZenRegister
@ZenClass("mods.modularmachinery.BlockArray")
public class BlockArray {
    static final class Cell {
        BlockMatcher matcher;
        String tag;
        FunctionalSlotKind kind;
        NBTTagCompound preview;

        Cell(BlockMatcher matcher) {
            this.matcher = matcher;
        }
    }

    final Map<BlockPos, Cell> cells = new LinkedHashMap<>();

    public StructureBlueprint blueprint() {
        return blueprint(Collections.emptyList());
    }

    StructureBlueprint blueprint(List<MultiBlockModifierReplacement> modifiers) {
        StructureBlueprint.Builder out = StructureBlueprint.builder();
        for (MultiBlockModifierReplacement replacement : modifiers) {
            Map<BlockPos, BlockMatcher> pattern = new LinkedHashMap<>();
            replacement.getBlockArray().cells.forEach((pos, cell) -> pattern.put(pos, cell.matcher));
            List<Factor> factors = new ArrayList<>();
            List<ResourceLocation> targets = new ArrayList<>();
            for (RecipeModifier modifier : replacement.modifiers) {
                factors.add(modifier.factor(0));
                targets.add(modifier.target.equals(NamespaceAliases.parse("duration")) ? null : modifier.target);
            }
            out.modifier(new StructureModifierSpec(replacement.name, pattern, factors, targets));
        }
        cells.forEach((pos, cell) -> {
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            if ((x | y | z) == 0) {
                return;
            }
            BlockMatcher matcher = cell.matcher;
            FunctionalSlotKind kind = cell.kind;
            String tag = cell.tag;
            NBTTagCompound data = new NBTTagCompound();
            if (cell.preview != null) {
                data.setTag("Preview", cell.preview.copy());
            }
            if (kind == null
                    && (tag != null || com.shiver.mmceu.core.registry.LegacyBlockAliases.containsHatch(matcher))) {
                kind = FunctionalSlotKind.HATCH;
            }
            if (kind == null) {
                out.place(x, y, z, matcher);
            } else {
                out.slot(x, y, z, matcher, kind, tag, null, data.isEmpty() ? null : data);
            }
        });
        return out.build();
    }

    boolean matches(StructureAccess world, BlockPos origin, EnumFacing facing) {
        if (world == null || cells.isEmpty()) {
            return false;
        }
        Rotation rotation = Rotation.values()[(facing.getHorizontalIndex() + 2) & 3];
        for (Map.Entry<BlockPos, Cell> entry : cells.entrySet()) {
            BlockPos pos = origin.add(entry.getKey().rotate(rotation));
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                return false;
            }
            BlockMatcher matcher = entry.getValue().matcher.rotated(rotation);
            if (matcher.match(
                            world,
                            x,
                            y,
                            z,
                            world.getBlockState(x, y, z),
                            matcher.requiresTileNbt() ? world.getTileNbt(x, y, z) : null)
                    != null) {
                return false;
            }
        }
        return true;
    }
}
