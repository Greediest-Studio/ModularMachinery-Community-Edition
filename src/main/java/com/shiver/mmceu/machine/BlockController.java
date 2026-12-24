package com.shiver.mmceu.machine;

import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.structure.MachineDefinition;
import net.minecraft.block.Block;
import net.minecraft.block.BlockHorizontal;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.function.Supplier;

public final class BlockController extends BlockHorizontal {
    final MachineDefinition definition;
    final ResourceTypeRegistry types;
    final Supplier<? extends RecipeDriver> drivers;

    public BlockController(MachineDefinition definition, ResourceTypeRegistry types, Supplier<? extends RecipeDriver> drivers) {
        super(Material.IRON);
        this.definition = definition;
        this.types = types;
        this.drivers = drivers;
        setRegistryName(definition.meta.id);
        setHardness(3);
        setDefaultState(blockState.getBaseState().withProperty(FACING, EnumFacing.NORTH));
    }

    static BlockController lookup(ResourceLocation id) {
        Block block = Block.REGISTRY.getObject(id);
        if (!(block instanceof BlockController)) throw new IllegalArgumentException("Unknown controller " + id);
        return (BlockController) block;
    }

    @Override protected BlockStateContainer createBlockState() { return new BlockStateContainer(this, FACING); }
    @Override public int getMetaFromState(IBlockState state) { return state.getValue(FACING).getHorizontalIndex(); }
    @Override public IBlockState getStateFromMeta(int meta) {
        return getDefaultState().withProperty(FACING, EnumFacing.byHorizontalIndex(meta & 3));
    }
    @Override public IBlockState getStateForPlacement(World world, BlockPos pos, EnumFacing side, float x, float y,
                                                     float z, int meta, EntityLivingBase placer) {
        return getDefaultState().withProperty(FACING, placer.getHorizontalFacing().getOpposite());
    }
    @Override public boolean hasTileEntity(IBlockState state) { return true; }
    @Override public TileController createTileEntity(World world, IBlockState state) {
        return new TileController(definition, state.getValue(FACING), types, drivers.get());
    }
    @Override public void neighborChanged(IBlockState state, World world, BlockPos pos, Block block, BlockPos from) {
        if (world.isRemote) return;
        TileEntity tile = world.getTileEntity(pos);
        if (tile instanceof TileController) ((TileController) tile).setDisabled(world.isBlockPowered(pos));
    }
}
