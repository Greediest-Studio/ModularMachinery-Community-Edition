package com.shiver.mmceu.machine;

import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.CompiledRecipeDriver;
import com.shiver.mmceu.structure.MachineDefinition;
import net.minecraft.block.Block;
import net.minecraft.block.BlockHorizontal;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyBool;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.InventoryHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.translation.I18n;
import net.minecraft.world.World;

import java.util.function.Function;
import java.util.function.Supplier;

public final class BlockController extends BlockHorizontal {
    public static final PropertyBool FORMED = PropertyBool.create("formed");
    private static volatile Function<CompiledRecipeBook, RecipeDriver> driverFactory = CompiledRecipeDriver::new;

    final MachineDefinition definition;
    final ResourceTypeRegistry types;
    final Supplier<? extends RecipeDriver> drivers;
    private final boolean factory;
    private final ResourceLocation boundMachineId;
    private final String displayName;
    private final int defaultColor;

    public static void setDriverFactory(Function<CompiledRecipeBook, RecipeDriver> factory) {
        driverFactory = factory == null ? CompiledRecipeDriver::new : factory;
    }

    public static RecipeDriver createDriver(CompiledRecipeBook book) {
        return driverFactory.apply(book);
    }

    public BlockController(MachineDefinition definition, ResourceTypeRegistry types, Supplier<? extends RecipeDriver> drivers) {
        this(definition, types, drivers,
                definition != null && definition.meta.maxExecutionSlots > 1,
                definition == null ? new ResourceLocation("mmceu", "blockcontroller") : definition.meta.id,
                definition == null ? null : definition.meta.id,
                definition == null ? null : definition.meta.displayName,
                definition == null ? 0xffffff : definition.visual.displayColor,
                "mmceu.blockcontroller");
    }

    /** Generic controller ({@code factory == false}) or generic factory controller ({@code factory == true}). */
    public BlockController(boolean factory) {
        this(null, ResourceTypeRegistry.GLOBAL, null, factory,
                new ResourceLocation("mmceu", factory ? "blockfactorycontroller" : "blockcontroller"),
                null, null, 0xffffff,
                factory ? "mmceu.blockfactorycontroller" : "mmceu.blockcontroller");
    }

    /** Per-machine dedicated controller ({@code mmceu:<machine>_controller} or {@code mmceu:<machine>_factory_controller}). */
    public static BlockController dedicated(ResourceLocation machineId, String displayName, int color, boolean factory) {
        ResourceLocation normalized = NamespaceAliases.normalize(machineId);
        String suffix = factory ? "_factory_controller" : "_controller";
        ResourceLocation registryName = new ResourceLocation("mmceu", normalized.getPath() + suffix);
        String label = displayName == null || displayName.isEmpty() ? normalized.getPath() : displayName;
        String translationKey = factory ? "mmceu.machinefactorycontroller" : "mmceu.machinecontroller";
        return new BlockController(null, ResourceTypeRegistry.GLOBAL, null, factory,
                registryName, normalized, label, color & 0xffffff, translationKey);
    }

    private BlockController(MachineDefinition definition, ResourceTypeRegistry types, Supplier<? extends RecipeDriver> drivers,
                            boolean factory, ResourceLocation registryName, ResourceLocation boundMachineId,
                            String displayName, int defaultColor, String translationKey) {
        super(Material.IRON);
        this.definition = definition;
        this.types = types;
        this.drivers = drivers;
        this.factory = factory;
        this.boundMachineId = boundMachineId;
        this.displayName = displayName;
        this.defaultColor = defaultColor & 0xffffff;
        setRegistryName(registryName);
        setTranslationKey(translationKey);
        setHardness(3);
        setDefaultState(blockState.getBaseState().withProperty(FACING, EnumFacing.NORTH).withProperty(FORMED, false));
    }

    public MachineDefinition definition() { return definition; }
    public boolean isFactory() { return factory; }
    public ResourceLocation boundMachineId() { return definition != null ? definition.meta.id : boundMachineId; }
    public String displayName() { return displayName; }
    public int defaultColor() { return defaultColor; }

    /** The shared casing stays unbound until a blueprint selects a machine. */
    public BlockController() { this(false); }

    @SuppressWarnings("deprecation")
    @Override public String getLocalizedName() {
        if (boundMachineId != null && displayName != null) {
            return I18n.translateToLocalFormatted(getTranslationKey() + ".name", displayName);
        }
        return super.getLocalizedName();
    }

    public static TileController create(ResourceLocation id, EnumFacing facing) {
        TileController tile = new TileController();
        if (!bind(tile, id, facing)) {
            throw new IllegalArgumentException("Unknown controller " + id);
        }
        return tile;
    }

    static boolean bind(TileController tile, ResourceLocation id, EnumFacing facing) {
        return bind(tile, RegistryHolder.GLOBAL.current(), id, facing);
    }

    static boolean bind(TileController tile, RegistrySnapshot snapshot, ResourceLocation id, EnumFacing facing) {
        ResourceLocation normalized = NamespaceAliases.normalize(id);
        if (snapshot != null && snapshot.machines.containsKey(normalized)) {
            tile.bind(snapshot.machines.get(normalized), facing, ResourceTypeRegistry.GLOBAL,
                    createDriver(snapshot.books.get(normalized)));
            return true;
        }
        Block block = Block.REGISTRY.getObject(normalized);
        if (block instanceof BlockController controller && controller.definition != null) {
            tile.bind(controller.definition, facing, controller.types, controller.drivers.get());
            return true;
        }
        return false;
    }

    @Override public IBlockState getActualState(IBlockState state, net.minecraft.world.IBlockAccess worldIn, BlockPos pos) {
        TileEntity tile = worldIn.getTileEntity(pos);
        if (tile instanceof TileController controller) {
            boolean formed = controller.structure() != null
                    && controller.structure().structureState() == com.shiver.mmceu.api.structure.StructureState.FORMED;
            return state.withProperty(FORMED, formed);
        }
        return state.withProperty(FORMED, false);
    }

    @Override public boolean canRenderInLayer(IBlockState state, BlockRenderLayer layer) {
        return layer == BlockRenderLayer.CUTOUT;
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

    @Override public void onBlockPlacedBy(World world, BlockPos pos, IBlockState state, EntityLivingBase placer, ItemStack stack) {
        super.onBlockPlacedBy(world, pos, state, placer, stack);
        if (!world.isRemote && world.getTileEntity(pos) instanceof TileController tile) {
            if (placer instanceof EntityPlayer player) {
                tile.setOwner(player.getUniqueID(), player.getName());
            }
            if (boundMachineId != null && tile.structure() == null) {
                tile.rebindBlueprint(boundMachineId, state.getValue(FACING));
            }
        }
    }

    @Override public void breakBlock(World world, BlockPos pos, IBlockState state) {
        if (!world.isRemote && world.getTileEntity(pos) instanceof TileController tile) {
            if (tile.structure() != null) {
                tile.structure().resetCasingColorsIfFormed();
            }
            ItemStack blueprint = tile.getBlueprintStack();
            if (!blueprint.isEmpty()) {
                InventoryHelper.spawnItemStack(world, pos.getX(), pos.getY(), pos.getZ(), blueprint.copy());
            }
        }
        super.breakBlock(world, pos, state);
    }

    @Override public boolean hasTileEntity(IBlockState state) { return true; }

    @Override public TileController createTileEntity(World world, IBlockState state) {
        if (definition != null) {
            return new TileController(definition, state.getValue(FACING), types, drivers.get());
        }
        TileController tile = new TileController();
        if (boundMachineId != null) {
            EnumFacing facing = state.getValue(FACING);
            if (!bind(tile, boundMachineId, facing)) {
                tile.deferDedicatedBinding(boundMachineId, facing, defaultColor);
            }
        }
        return tile;
    }

    @Override public void neighborChanged(IBlockState state, World world, BlockPos pos, Block block, BlockPos from) {
        if (world.isRemote) return;
        TileEntity tile = world.getTileEntity(pos);
        if (tile instanceof TileController && ((TileController) tile).structure() != null) {
            ((TileController) tile).setDisabled(world.isBlockPowered(pos));
        }
    }
}
