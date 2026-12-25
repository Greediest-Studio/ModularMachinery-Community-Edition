package com.shiver.mmceu.compat.crafttweaker.builder;

import com.shiver.mmceu.api.structure.*;
import com.shiver.mmceu.compat.crafttweaker.ScriptData;
import com.shiver.mmceu.compat.crafttweaker.callback.AdvancedBlockCheckerCT;
import com.shiver.mmceu.core.registry.LegacyBlockAliases;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import crafttweaker.annotations.ZenRegister;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.structure.WorldStructureAccess;
import crafttweaker.api.block.IBlockState;
import crafttweaker.api.data.IData;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.minecraft.CraftTweakerMC;
import java.util.Arrays;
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
    private BlockArray.Cell last;

    private BlockArrayBuilder(TaggedPositionBlockArray array) { this.array = array; }

    private BlockArray.Cell last() {
        if (last == null) throw new IllegalStateException("Add a block first");
        return last;
    }

    private static java.util.List<net.minecraft.block.state.IBlockState> states(Object value) {
        if (value instanceof IBlockState) return java.util.Collections.singletonList(CraftTweakerMC.getBlockState((IBlockState) value));
        if (value instanceof IItemStack) {
            ItemStack stack = (ItemStack) ((IItemStack) value).getInternal();
            Block block = Block.getBlockFromItem(stack.getItem());
            if (block instanceof com.shiver.mmceu.hatch.BlockHatch) {
                return block.getBlockState().getValidStates();
            }
            return java.util.Collections.singletonList(block.getStateFromMeta(stack.getMetadata()));
        }
        String text = (String) value;
        int split = text.lastIndexOf('@');
        if (split < 0 && text.indexOf(':') != text.lastIndexOf(':')) split = text.lastIndexOf(':');
        String id = split < 0 ? text : text.substring(0, split);
        ResourceLocation key = NamespaceAliases.parse(id);
        int meta = split < 0 ? -1 : Integer.parseInt(text.substring(split + 1));
        if (!Block.REGISTRY.containsKey(key)) {
            java.util.List<Block> resolved = LegacyBlockAliases.resolveBlocks(key, meta);
            if (resolved.isEmpty()) throw new IllegalArgumentException("Unknown block " + key);
            java.util.List<net.minecraft.block.state.IBlockState> out = new java.util.ArrayList<>();
            for (Block b : resolved) out.addAll(b.getBlockState().getValidStates());
            return out;
        }
        Block block = Block.REGISTRY.getObject(key);
        if (split < 0) return block.getBlockState().getValidStates();
        return java.util.Collections.singletonList(block.getStateFromMeta(meta));
    }

    private BlockArrayBuilder add(int x, int y, int z, Object[] choices) {
        BlockPos pos = new BlockPos(x, y, z);
        java.util.List<net.minecraft.block.state.IBlockState> collected = new java.util.ArrayList<>();
        for (Object choice : choices) collected.addAll(states(choice));
        net.minecraft.block.state.IBlockState[] states = collected.toArray(new net.minecraft.block.state.IBlockState[0]);
        last = new BlockArray.Cell(BlockMatcher.of(states));
        for (net.minecraft.block.state.IBlockState state : states) {
            if (state.getBlock() instanceof com.shiver.mmceu.hatch.BlockHatch) {
                last.kind = FunctionalSlotKind.HATCH;
                break;
            }
            ResourceLocation key = state.getBlock().getRegistryName();
            if (key != null && "mmceu".equals(key.getNamespace()) && state.getBlock().hasTileEntity(state)) {
                last.kind = FunctionalSlotKind.HATCH;
                break;
            }
        }
        array.cells.put(pos, last);
        return this;
    }

    public BlockArrayBuilder slot(FunctionalSlotKind kind) { last().kind = kind; return this; }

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
    public BlockArrayBuilder addBlock(int[] xList, int[] yList, int[] zList, @Nullable IData nbt, @Nullable IData previewNBT, @Nullable AdvancedBlockCheckerCT checker, IBlockState... ctBlockStates) {
        for (int x : xList) for (int y : yList) for (int z : zList) {
            add(x, y, z, ctBlockStates);
            if (nbt != null) setNBT(nbt);
            if (previewNBT != null) setPreviewNBT(previewNBT);
            if (checker != null) setBlockChecker(checker);
        }
        return this;
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(int[] xList, int[] yList, int[] zList, IData nbt, IData previewNBT, IBlockState... ctBlockStates) {
        return addBlock(xList, yList, zList, nbt, previewNBT, null, ctBlockStates);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(int[] xList, int[] yList, int[] zList, AdvancedBlockCheckerCT checker, IBlockState... ctBlockStates) {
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
    public BlockArrayBuilder addBlock(int[] xList, int[] yList, int[] zList, @Nullable IData nbt, @Nullable IData previewNBT, @Nullable AdvancedBlockCheckerCT checker, IItemStack... ctItemStacks) {
        for (int x : xList) for (int y : yList) for (int z : zList) {
            add(x, y, z, ctItemStacks);
            if (nbt != null) setNBT(nbt);
            if (previewNBT != null) setPreviewNBT(previewNBT);
            if (checker != null) setBlockChecker(checker);
        }
        return this;
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(int[] xList, int[] yList, int[] zList, IData nbt, IData previewNBT, IItemStack... ctItemStacks) {
        return addBlock(xList, yList, zList, nbt, previewNBT, null, ctItemStacks);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(int[] xList, int[] yList, int[] zList, AdvancedBlockCheckerCT checker, IItemStack... ctItemStacks) {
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
    public BlockArrayBuilder addBlock(int[] xList, int[] yList, int[] zList, @Nullable IData nbt, @Nullable IData previewNBT, @Nullable AdvancedBlockCheckerCT checker, String... blockNames) {
        for (int x : xList) for (int y : yList) for (int z : zList) {
            add(x, y, z, blockNames);
            if (nbt != null) setNBT(nbt);
            if (previewNBT != null) setPreviewNBT(previewNBT);
            if (checker != null) setBlockChecker(checker);
        }
        return this;
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(int[] xList, int[] yList, int[] zList, IData nbt, IData previewNBT, String... blockNames) {
        return addBlock(xList, yList, zList, nbt, previewNBT, null, blockNames);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(int[] xList, int[] yList, int[] zList, AdvancedBlockCheckerCT checker, String... blockNames) {
        return addBlock(xList, yList, zList, null, null, checker, blockNames);
    }

    @ZenMethod
    public BlockArrayBuilder addBlock(int[] xList, int[] yList, int[] zList, String... blockNames) {
        return addBlock(xList, yList, zList, null, null, null, blockNames);
    }

    @ZenMethod
    public BlockArrayBuilder setNBT(IData data) {
        last().matcher = last().matcher.withNbt(ScriptData.write(data));
        return this;
    }

    @ZenMethod
    public BlockArrayBuilder setPreviewNBT(IData data) {
        last().preview = ScriptData.write(data);
        last().matcher = last().matcher.withPreviewNbt(last().preview);
        return this;
    }

    @ZenMethod
    public BlockArrayBuilder setBlockChecker(AdvancedBlockCheckerCT checker) {
        last().matcher = last().matcher.withPredicate("script", new BlockPredicate() {
            @Override public boolean requiresTileNbt() { return true; }
            @Override public boolean test(net.minecraft.block.state.IBlockState state, NBTTagCompound nbt) {
                return test(null, 0, 0, 0, state, nbt);
            }
            @Override public boolean test(StructureAccess access, int x, int y, int z,
                                          net.minecraft.block.state.IBlockState state, NBTTagCompound nbt) {
                return checker.isMatch(access instanceof WorldStructureAccess
                                ? CraftTweakerMC.getIWorld(((WorldStructureAccess) access).world()) : null,
                        CraftTweakerMC.getIBlockPos(new BlockPos(x, y, z)), CraftTweakerMC.getBlockState(state),
                        nbt == null ? ScriptData.empty() : ScriptData.read(nbt));
            }
        });
        return this;
    }

    @ZenMethod
    public BlockArrayBuilder setTag(String tag) {
        last().tag = tag;
        return this;
    }

    @ZenMethod
    public TaggedPositionBlockArray getBlockArray() {
        return array;
    }
}
