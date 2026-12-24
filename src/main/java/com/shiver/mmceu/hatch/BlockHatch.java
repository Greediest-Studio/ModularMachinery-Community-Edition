package com.shiver.mmceu.hatch;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.hatch.behavior.RedstoneBehavior;
import net.minecraft.block.Block;
import net.minecraft.block.BlockHorizontal;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.EnumDyeColor;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class BlockHatch extends BlockHorizontal {
    private final HatchSpec spec;

    public BlockHatch(HatchSpec spec) {
        super(Material.IRON);
        this.spec = spec;
        setRegistryName(NamespaceAliases.normalize(spec.id()));
        setHardness(3.0F);
        setDefaultState(blockState.getBaseState().withProperty(FACING, EnumFacing.NORTH));
    }

    public HatchSpec spec() { return spec; }
    @Override protected BlockStateContainer createBlockState() { return new BlockStateContainer(this, FACING); }
    @Override public int getMetaFromState(IBlockState state) { return state.getValue(FACING).getHorizontalIndex(); }
    @Override public IBlockState getStateFromMeta(int meta) {
        return getDefaultState().withProperty(FACING, EnumFacing.byHorizontalIndex(meta & 3));
    }

    @Override
    public IBlockState getStateForPlacement(World world, BlockPos pos, EnumFacing side, float x, float y, float z,
                                            int meta, EntityLivingBase placer) {
        return getDefaultState().withProperty(FACING, placer.getHorizontalFacing().getOpposite());
    }

    @Override public boolean hasTileEntity(IBlockState state) { return true; }

    @Override
    public TileHatch createTileEntity(World world, IBlockState state) {
        return spec.requiresTick() ? new TileHatchTickable(spec) : new TileHatchStatic(spec);
    }

    @Override
    public void neighborChanged(IBlockState state, World world, BlockPos pos, Block block, BlockPos from) {
        if (world.isRemote) return;
        TileEntity tile = world.getTileEntity(pos);
        if (tile instanceof TileHatch) {
            RedstoneBehavior gate = ((TileHatch) tile).behavior(RedstoneBehavior.class);
            if (gate != null) gate.setPowered(world.isBlockPowered(pos));
        }
    }

    @Override
    public boolean recolorBlock(World world, BlockPos pos, EnumFacing side, EnumDyeColor color) {
        if (!spec.colorable()) return false;
        TileEntity tile = world.getTileEntity(pos);
        if (!(tile instanceof TileHatch)) return false;
        if (world.isRemote) return true;
        if (!((TileHatch) tile).setColor(color.getColorValue())) return false;
        IBlockState state = world.getBlockState(pos);
        world.notifyBlockUpdate(pos, state, state, 3);
        return true;
    }
}
