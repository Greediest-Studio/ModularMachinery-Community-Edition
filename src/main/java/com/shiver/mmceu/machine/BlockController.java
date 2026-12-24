package com.shiver.mmceu.machine;

import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.recipe.CompiledRecipeDriver;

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
    public static final net.minecraft.block.properties.PropertyBool FORMED =
            net.minecraft.block.properties.PropertyBool.create("formed");
    final MachineDefinition definition;
    final ResourceTypeRegistry types;
    final Supplier<? extends RecipeDriver> drivers;

    public BlockController(MachineDefinition definition, ResourceTypeRegistry types, Supplier<? extends RecipeDriver> drivers) {
        super(Material.IRON);
        this.definition = definition;
        this.types = types;
        this.drivers = drivers;
        setRegistryName(definition == null ? new ResourceLocation("mmceu", "blockcontroller") : definition.meta.id);
        setTranslationKey("mmceu.blockcontroller");
        setHardness(3);
        setDefaultState(blockState.getBaseState().withProperty(FACING, EnumFacing.NORTH).withProperty(FORMED, false));
    }

    public MachineDefinition definition() { return definition; }

    /** The shared casing stays unbound until a blueprint selects a machine. */
    public BlockController() { this(null, ResourceTypeRegistry.GLOBAL, null); }

    public static TileController create(ResourceLocation id, EnumFacing facing) {
        TileController tile = new TileController();
        bind(tile, id, facing);
        return tile;
    }

    static void bind(TileController tile, ResourceLocation id, EnumFacing facing) {
        RegistrySnapshot snapshot = RegistryHolder.GLOBAL.current();
        if (snapshot != null && snapshot.machines.containsKey(id)) {
            tile.bind(snapshot.machines.get(id), facing, ResourceTypeRegistry.GLOBAL,
                    new CompiledRecipeDriver(snapshot.books.get(id)));
        } else {
            BlockController block = lookup(id);
            if (block.definition == null) throw new IllegalArgumentException("Missing definition " + id);
            tile.bind(block.definition, facing, block.types, block.drivers.get());
        }
    }

    static BlockController lookup(ResourceLocation id) {
        Block block = Block.REGISTRY.getObject(id);
        if (!(block instanceof BlockController)) throw new IllegalArgumentException("Unknown controller " + id);
        return (BlockController) block;
    }

    @Override protected BlockStateContainer createBlockState() { return new BlockStateContainer(this, FACING, FORMED); }
    @Override public int getMetaFromState(IBlockState state) { return state.getValue(FACING).getHorizontalIndex() | (state.getValue(FORMED) ? 4 : 0); }
    @Override public IBlockState getStateFromMeta(int meta) {
        return getDefaultState().withProperty(FACING, EnumFacing.byHorizontalIndex(meta & 3)).withProperty(FORMED, (meta & 4) != 0);
    }
    @Override public IBlockState getStateForPlacement(World world, BlockPos pos, EnumFacing side, float x, float y,
                                                     float z, int meta, EntityLivingBase placer) {
        return getDefaultState().withProperty(FACING, placer.getHorizontalFacing().getOpposite());
    }
    @Override public boolean hasTileEntity(IBlockState state) { return definition != null || state.getValue(FORMED); }
    @Override public TileController createTileEntity(World world, IBlockState state) {
        return definition == null ? new TileController() : new TileController(definition, state.getValue(FACING), types, drivers.get());
    }
    @Override public void neighborChanged(IBlockState state, World world, BlockPos pos, Block block, BlockPos from) {
        if (world.isRemote) return;
        TileEntity tile = world.getTileEntity(pos);
        if (tile instanceof TileController && ((TileController) tile).structure() != null) ((TileController) tile).setDisabled(world.isBlockPowered(pos));
    }
}
