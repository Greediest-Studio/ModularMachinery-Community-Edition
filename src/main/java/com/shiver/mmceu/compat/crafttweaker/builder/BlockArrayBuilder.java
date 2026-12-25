package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.api.structure.*;
import com.shiver.mmceu.compat.crafttweaker.ScriptData;
import com.shiver.mmceu.compat.crafttweaker.callback.AdvancedBlockCheckerCT;
import com.shiver.mmceu.core.registry.BlockDescriptions;
import com.shiver.mmceu.structure.validation.WorldStructureAccess;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.block.IBlockState;
import crafttweaker.api.data.IData;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.minecraft.CraftTweakerMC;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.BlockArrayBuilder")
public class BlockArrayBuilder {
    private final TaggedPositionBlockArray array;
    private final List<BlockArray.Cell> lastBatch = new ArrayList<>();
    private boolean added;

    private BlockArrayBuilder(TaggedPositionBlockArray array) {
        this.array = array;
    }

    private List<BlockArray.Cell> batch() {
        if (!added) {
            throw new IllegalStateException("Add a block first");
        }
        return lastBatch;
    }

    private static List<net.minecraft.block.state.IBlockState> states(Object value) {
        if (value instanceof IBlockState) {
            return java.util.Collections.singletonList(CraftTweakerMC.getBlockState((IBlockState) value));
        }
        if (value instanceof IItemStack) {
            ItemStack stack = (ItemStack) ((IItemStack) value).getInternal();
            Block block = Block.getBlockFromItem(stack.getItem());
            if (block instanceof com.shiver.mmceu.hatch.BlockHatch) {
                return block.getBlockState().getValidStates();
            }
            return java.util.Collections.singletonList(block.getStateFromMeta(stack.getMetadata()));
        }
        throw new IllegalArgumentException("Expected a block state or item");
    }

    private static BlockMatcher matcher(Object[] choices) {
        if (choices instanceof String[]) {
            return BlockDescriptions.parse(Arrays.asList((String[]) choices));
        }
        List<net.minecraft.block.state.IBlockState> collected = new ArrayList<>();
        for (Object choice : choices) {
            collected.addAll(states(choice));
        }
        return BlockMatcher.of(collected.toArray(new net.minecraft.block.state.IBlockState[0]));
    }

    private BlockArrayBuilder add(int x, int y, int z, Object[] choices) {
        return addBatch(new int[] {x}, new int[] {y}, new int[] {z}, null, null, null, choices);
    }

    private BlockArrayBuilder addBatch(
            int[] xs, int[] ys, int[] zs, IData nbt, IData preview, AdvancedBlockCheckerCT checker, Object[] choices) {
        lastBatch.clear();
        added = true;
        BlockMatcher matcher = matcher(choices);
        FunctionalSlotKind kind = null;
        for (net.minecraft.block.state.IBlockState state : matcher.variants()) {
            ResourceLocation key = state.getBlock().getRegistryName();
            if (state.getBlock() instanceof com.shiver.mmceu.hatch.BlockHatch
                    || key != null
                            && "mmceu".equals(key.getNamespace())
                            && state.getBlock().hasTileEntity(state)) {
                kind = FunctionalSlotKind.HATCH;
                break;
            }
        }
        for (int x : xs) {
            for (int y : ys) {
                for (int z : zs) {
                    if ((x | y | z) == 0) {
                        continue;
                    }
                    BlockArray.Cell cell = new BlockArray.Cell(matcher);
                    cell.kind = kind;
                    array.cells.put(new BlockPos(x, y, z), cell);
                    lastBatch.add(cell);
                }
            }
        }
        if (nbt != null) {
            setNBT(nbt);
        }
        if (preview != null) {
            setPreviewNBT(preview);
        }
        if (checker != null) {
            setBlockChecker(checker);
        }
        return this;
    }

    public BlockArrayBuilder slot(FunctionalSlotKind kind) {
        for (BlockArray.Cell cell : batch()) {
            cell.kind = kind;
        }
        return this;
    }

    @ZenMethod
    public static BlockArrayBuilder newBuilder() {
        return new BlockArrayBuilder(new TaggedPositionBlockArray());
    }

    @ZenMethod
    public static BlockArrayBuilder newBuilder(TaggedPositionBlockArray blockArray) {
        return new BlockArrayBuilder(blockArray);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(int x, int y, int z, IBlockState... ctBlockStates) {
        return add(x, y, z, ctBlockStates);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(
            int[] xList,
            int[] yList,
            int[] zList,
            @Nullable IData nbt,
            @Nullable IData previewNBT,
            @Nullable AdvancedBlockCheckerCT checker,
            IBlockState... ctBlockStates) {
        return addBatch(xList, yList, zList, nbt, previewNBT, checker, ctBlockStates);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(
            int[] xList, int[] yList, int[] zList, IData nbt, IData previewNBT, IBlockState... ctBlockStates) {
        return addBlock(xList, yList, zList, nbt, previewNBT, null, ctBlockStates);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(
            int[] xList, int[] yList, int[] zList, AdvancedBlockCheckerCT checker, IBlockState... ctBlockStates) {
        return addBlock(xList, yList, zList, null, null, checker, ctBlockStates);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(int[] xList, int[] yList, int[] zList, IBlockState... ctBlockStates) {
        return addBlock(xList, yList, zList, null, null, null, ctBlockStates);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(int x, int y, int z, IItemStack... ctItemStacks) {
        return add(x, y, z, ctItemStacks);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(
            int[] xList,
            int[] yList,
            int[] zList,
            @Nullable IData nbt,
            @Nullable IData previewNBT,
            @Nullable AdvancedBlockCheckerCT checker,
            IItemStack... ctItemStacks) {
        return addBatch(xList, yList, zList, nbt, previewNBT, checker, ctItemStacks);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(
            int[] xList, int[] yList, int[] zList, IData nbt, IData previewNBT, IItemStack... ctItemStacks) {
        return addBlock(xList, yList, zList, nbt, previewNBT, null, ctItemStacks);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(
            int[] xList, int[] yList, int[] zList, AdvancedBlockCheckerCT checker, IItemStack... ctItemStacks) {
        return addBlock(xList, yList, zList, null, null, checker, ctItemStacks);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(int[] xList, int[] yList, int[] zList, IItemStack... ctItemStacks) {
        return addBlock(xList, yList, zList, null, null, null, ctItemStacks);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(int x, int y, int z, String... blockNames) {
        return add(x, y, z, blockNames);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(
            int[] xList,
            int[] yList,
            int[] zList,
            @Nullable IData nbt,
            @Nullable IData previewNBT,
            @Nullable AdvancedBlockCheckerCT checker,
            String... blockNames) {
        return addBatch(xList, yList, zList, nbt, previewNBT, checker, blockNames);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(
            int[] xList, int[] yList, int[] zList, IData nbt, IData previewNBT, String... blockNames) {
        return addBlock(xList, yList, zList, nbt, previewNBT, null, blockNames);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(
            int[] xList, int[] yList, int[] zList, AdvancedBlockCheckerCT checker, String... blockNames) {
        return addBlock(xList, yList, zList, null, null, checker, blockNames);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(int[] xList, int[] yList, int[] zList, String... blockNames) {
        return addBlock(xList, yList, zList, null, null, null, blockNames);
    }

    @ZenMethod
    public BlockArrayBuilder setNBT(IData data) {
        NBTTagCompound nbt = ScriptData.write(data);
        for (BlockArray.Cell cell : batch()) {
            cell.matcher = cell.matcher.withNbt(nbt);
        }
        return this;
    }

    @ZenMethod
    public BlockArrayBuilder setPreviewNBT(IData data) {
        NBTTagCompound preview = ScriptData.write(data);
        for (BlockArray.Cell cell : batch()) {
            cell.preview = preview;
            cell.matcher = cell.matcher.withPreviewNbt(preview);
        }
        return this;
    }

    @ZenMethod
    public BlockArrayBuilder setBlockChecker(AdvancedBlockCheckerCT checker) {
        BlockPredicate predicate = new BlockPredicate() {
            @Override
            public boolean requiresTileNbt() {
                return true;
            }

            @Override
            public boolean test(net.minecraft.block.state.IBlockState state, NBTTagCompound nbt) {
                return test(null, 0, 0, 0, state, nbt);
            }

            @Override
            public boolean test(
                    StructureAccess access,
                    int x,
                    int y,
                    int z,
                    net.minecraft.block.state.IBlockState state,
                    NBTTagCompound nbt) {
                return checker.isMatch(
                        access instanceof WorldStructureAccess
                                ? CraftTweakerMC.getIWorld(((WorldStructureAccess) access).world())
                                : null,
                        CraftTweakerMC.getIBlockPos(new BlockPos(x, y, z)),
                        CraftTweakerMC.getBlockState(state),
                        nbt == null ? ScriptData.empty() : ScriptData.read(nbt));
            }
        };
        for (BlockArray.Cell cell : batch()) {
            cell.matcher = cell.matcher.withPredicate("script", predicate);
        }
        return this;
    }

    @ZenMethod
    public BlockArrayBuilder setTag(String tag) {
        for (BlockArray.Cell cell : batch()) {
            cell.tag = tag;
        }
        return this;
    }

    @ZenMethod
    public TaggedPositionBlockArray getBlockArray() {
        return array;
    }
}
