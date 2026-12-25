package com.shiver.mmceu.core.block;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import net.minecraft.block.Block;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyEnum;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.IStringSerializable;
import net.minecraft.util.ResourceLocation;

import java.util.Locale;

/**
 * Declarative stated machine component block (e.g. {@code mmceu:crushing_wheels} or blocks built via
 * {@code StatedMachineComponentBuilder}) with {@code working_state=idle|working} and optional casing tinting.
 */
public final class BlockStatedComponent extends Block implements BlockMatcher.StatedComponent {
    public enum WorkingState implements IStringSerializable {
        IDLE, WORKING;

        @Override
        public String getName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final PropertyEnum<WorkingState> WORKING_STATE =
            PropertyEnum.create("working_state", WorkingState.class);

    private final boolean colourable;

    public BlockStatedComponent(ResourceLocation id, boolean colourable) {
        super(Material.IRON);
        this.colourable = colourable;
        ResourceLocation normalized = NamespaceAliases.normalize(id);
        setRegistryName(normalized);
        setTranslationKey(normalized.getNamespace() + "." + normalized.getPath());
        setHardness(3.0F);
        setSoundType(SoundType.METAL);
        setResistance(10.0F * 5 / 3); // 1.12 stores three times the argument and reports one fifth.
        setHarvestLevel("pickaxe", 1);
        setDefaultState(blockState.getBaseState().withProperty(WORKING_STATE, WorkingState.IDLE));
    }

    @Override public IBlockState withWorkingState(IBlockState state, boolean working) {
        return state.withProperty(WORKING_STATE, working ? WorkingState.WORKING : WorkingState.IDLE);
    }

    public boolean isColourable() {
        return colourable;
    }

    @Override
    public boolean canRenderInLayer(IBlockState state, BlockRenderLayer layer) {
        return layer == BlockRenderLayer.CUTOUT;
    }

    @Override
    protected BlockStateContainer createBlockState() {
        return new BlockStateContainer(this, WORKING_STATE);
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return state.getValue(WORKING_STATE).ordinal();
    }

    @Override
    public IBlockState getStateFromMeta(int meta) {
        return getDefaultState().withProperty(WORKING_STATE,
                meta == 1 ? WorkingState.WORKING : WorkingState.IDLE);
    }
}
