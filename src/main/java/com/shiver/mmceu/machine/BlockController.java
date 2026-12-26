package com.shiver.mmceu.machine;

import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.CompiledRecipeDriver;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.block.Block;
import net.minecraft.block.BlockHorizontal;
import net.minecraft.block.SoundType;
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
import net.minecraft.util.NonNullList;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.translation.I18n;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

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

    public BlockController(
            MachineDefinition definition, ResourceTypeRegistry types, Supplier<? extends RecipeDriver> drivers) {
        this(
                definition,
                types,
                drivers,
                definition != null && definition.meta.maxExecutionSlots > 1,
                definition == null ? new ResourceLocation("mmceu", "blockcontroller") : definition.meta.id,
                definition == null ? null : definition.meta.id,
                null,
                definition == null ? 0xffffff : definition.visual.displayColor,
                "mmceu.blockcontroller");
    }

    public BlockController(boolean factory) {
        this(
                null,
                ResourceTypeRegistry.GLOBAL,
                null,
                factory,
                new ResourceLocation("mmceu", factory ? "blockfactorycontroller" : "blockcontroller"),
                null,
                null,
                0xffffff,
                factory ? "mmceu.blockfactorycontroller" : "mmceu.blockcontroller");
    }

    public static BlockController dedicated(
            ResourceLocation machineId, String displayName, int color, boolean factory) {
        ResourceLocation normalized = NamespaceAliases.normalize(machineId);
        String suffix = factory ? "_factory_controller" : "_controller";
        ResourceLocation registryName = new ResourceLocation("mmceu", normalized.getPath() + suffix);
        String label = displayName == null || displayName.isEmpty() ? normalized.getPath() : displayName;
        String translationKey = factory ? "mmceu.machinefactorycontroller" : "mmceu.machinecontroller";
        return new BlockController(
                null,
                ResourceTypeRegistry.GLOBAL,
                null,
                factory,
                registryName,
                normalized,
                label,
                color & 0xffffff,
                translationKey);
    }

    private BlockController(
            MachineDefinition definition,
            ResourceTypeRegistry types,
            Supplier<? extends RecipeDriver> drivers,
            boolean factory,
            ResourceLocation registryName,
            ResourceLocation boundMachineId,
            String displayName,
            int defaultColor,
            String translationKey) {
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
        setSoundType(SoundType.METAL);
        setResistance(10.0F * 5 / 3);
        setHarvestLevel("pickaxe", 1);
        setDefaultState(
                blockState.getBaseState().withProperty(FACING, EnumFacing.NORTH).withProperty(FORMED, false));
    }

    public MachineDefinition definition() {
        return definition;
    }

    public boolean isFactory() {
        return factory;
    }

    public ResourceLocation boundMachineId() {
        return definition != null ? definition.meta.id : boundMachineId;
    }

    public String displayName() {
        return definition == null ? displayName : definition.meta.localizedName();
    }

    public int defaultColor() {
        return defaultColor;
    }

    public BlockController() {
        this(false);
    }

    @SuppressWarnings("deprecation")
    @Override
    public String getLocalizedName() {
        if (boundMachineId == null) {
            return super.getLocalizedName();
        }
        RegistrySnapshot snapshot = RegistryHolder.GLOBAL.current();
        MachineDefinition machine = snapshot == null ? null : snapshot.machines.get(boundMachineId);
        if (machine == null) {
            machine = definition;
        }
        String name = machine != null
                ? machine.meta.localizedName()
                : MachineMeta.localizedName(boundMachineId, "machine.mmceu." + boundMachineId.getPath(), displayName);
        return I18n.translateToLocalFormatted(getTranslationKey() + ".name", name);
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
            tile.bind(
                    snapshot.machines.get(normalized),
                    facing,
                    snapshot.books.get(normalized).resources(),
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

    @Override
    public IBlockState getActualState(IBlockState state, IBlockAccess worldIn, BlockPos pos) {
        TileEntity tile = worldIn.getTileEntity(pos);
        if (tile instanceof TileController controller) {
            boolean formed = controller.structure() != null
                    && controller.structure().structureState() == com.shiver.mmceu.api.structure.StructureState.FORMED;
            return state.withProperty(FORMED, formed);
        }
        return state.withProperty(FORMED, false);
    }

    @Nullable
    private AxisAlignedBB defaultBounds() {
        if (definition != null && definition.visual.controllerBounds != null) {
            return definition.visual.controllerBounds;
        }
        if (boundMachineId != null) {
            RegistrySnapshot snap = RegistryHolder.GLOBAL.current();
            if (snap != null) {
                MachineDefinition def = snap.machines.get(boundMachineId);
                if (def != null && def.visual.controllerBounds != null) {
                    return def.visual.controllerBounds;
                }
            }
        }
        return null;
    }

    public static AxisAlignedBB resolveBoundingBox(@Nullable TileController tile, @Nullable AxisAlignedBB fallback) {
        if (tile != null
                && tile.structure() != null
                && tile.structure().definition != null
                && tile.structure().definition.visual.controllerBounds != null) {
            return tile.structure().definition.visual.controllerBounds;
        }
        return fallback != null ? fallback : FULL_BLOCK_AABB;
    }

    @SuppressWarnings("deprecation")
    @Override
    public AxisAlignedBB getBoundingBox(IBlockState state, IBlockAccess source, BlockPos pos) {
        TileEntity tile = source == null || pos == null ? null : source.getTileEntity(pos);
        return resolveBoundingBox(tile instanceof TileController ? (TileController) tile : null, defaultBounds());
    }

    @SuppressWarnings("deprecation")
    @Override
    public boolean isOpaqueCube(IBlockState state) {
        return isFullCube(state);
    }

    @SuppressWarnings("deprecation")
    @Override
    public boolean isFullCube(IBlockState state) {
        AxisAlignedBB custom = defaultBounds();
        return custom == null || FULL_BLOCK_AABB.equals(custom);
    }

    @Override
    public boolean canConnectRedstone(IBlockState state, IBlockAccess world, BlockPos pos, @Nullable EnumFacing side) {
        return true;
    }

    @SuppressWarnings("deprecation")
    @Override
    public boolean hasComparatorInputOverride(IBlockState state) {
        return com.shiver.mmceu.core.config.MMCEUConfig.current.server.controllerComparatorOutput;
    }

    @SuppressWarnings("deprecation")
    @Override
    public int getComparatorInputOverride(IBlockState blockState, World worldIn, BlockPos pos) {
        if (worldIn == null || pos == null) {
            return 0;
        }
        TileEntity tile = worldIn.getTileEntity(pos);
        return tile instanceof TileController ctrl ? computeComparatorSignal(ctrl) : 0;
    }

    public static int computeComparatorSignal(@Nullable TileController ctrl) {
        if (!com.shiver.mmceu.core.config.MMCEUConfig.current.server.controllerComparatorOutput) {
            return 0;
        }
        if (ctrl == null
                || ctrl.structure() == null
                || ctrl.structure().structureState() != com.shiver.mmceu.api.structure.StructureState.FORMED) {
            return 0;
        }
        boolean anyActive = false;
        double maxProgress = 0.0;
        for (com.shiver.mmceu.machine.component.ExecutionSlotPool.Slot slot : ctrl.slots()) {
            if (!slot.active()) {
                continue;
            }
            anyActive = true;
            long dur = Math.max(1L, slot.durationTicks());
            double ratio = Math.max(0.0, Math.min(1.0, (double) slot.elapsedTicks() / (double) dur));
            if (ratio > maxProgress) {
                maxProgress = ratio;
            }
        }
        if (!anyActive) {
            return 1;
        }
        return Math.max(1, Math.min(15, 1 + (int) Math.floor(maxProgress * 14.0)));
    }

    @Override
    public boolean canRenderInLayer(IBlockState state, BlockRenderLayer layer) {
        return layer == BlockRenderLayer.CUTOUT;
    }

    @Override
    protected BlockStateContainer createBlockState() {
        return new BlockStateContainer(this, FACING, FORMED);
    }

    @Override
    public IBlockState withRotation(IBlockState state, net.minecraft.util.Rotation rotation) {
        return state.withProperty(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return state.getValue(FACING).getHorizontalIndex() | (state.getValue(FORMED) ? 4 : 0);
    }

    @Override
    public IBlockState getStateFromMeta(int meta) {
        return getDefaultState()
                .withProperty(FACING, EnumFacing.byHorizontalIndex(meta & 3))
                .withProperty(FORMED, (meta & 4) != 0);
    }

    @net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = "mmceu")
    public static final class Ownership {
        @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
        public static void place(net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
            ItemStack stack = event.getItemStack();
            if (stack.getItem() instanceof net.minecraft.item.ItemBlock item
                    && item.getBlock() instanceof BlockController
                    && denied(event.getEntityPlayer(), stackOwner(stack))) {
                event.setUseItem(net.minecraftforge.fml.common.eventhandler.Event.Result.DENY);
            }
        }

        @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
        public static void destroy(net.minecraftforge.event.world.BlockEvent.BreakEvent event) {
            if (event.getWorld().getTileEntity(event.getPos()) instanceof TileController tile
                    && event.getPlayer() != null
                    && denied(event.getPlayer(), tile.ownerUuid())) {
                event.setCanceled(true);
            }
        }
    }

    @Override
    public IBlockState getStateForPlacement(
            World world, BlockPos pos, EnumFacing side, float x, float y, float z, int meta, EntityLivingBase placer) {
        return getDefaultState()
                .withProperty(FACING, placer.getHorizontalFacing().getOpposite());
    }

    @Override
    public void onBlockPlacedBy(
            World world, BlockPos pos, IBlockState state, EntityLivingBase placer, ItemStack stack) {
        super.onBlockPlacedBy(world, pos, state, placer, stack);
        if (!world.isRemote && world.getTileEntity(pos) instanceof TileController tile) {
            UUID owner = stackOwner(stack);
            if (owner != null) {
                EntityPlayer online = world.getPlayerEntityByUUID(owner);
                tile.setOwner(owner, online == null ? null : online.getName());
            } else if (placer instanceof EntityPlayer player) {
                tile.setOwner(player.getUniqueID(), player.getName());
            }
            if (boundMachineId != null && tile.structure() == null) {
                tile.rebindBlueprint(boundMachineId, state.getValue(FACING));
            } else if (boundMachineId == null) {
                tile.requestAutoForm();
            }
        }
    }

    @Nullable
    public static UUID stackOwner(ItemStack stack) {
        if (!stack.hasTagCompound()) {
            return null;
        }
        String owner = stack.getTagCompound().getString("owner");
        if (owner.length() != 36) {
            return null;
        }
        try {
            return UUID.fromString(owner);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static boolean denied(EntityPlayer player, UUID owner) {
        return MMCEUConfig.current.server.enableSecuritySystem
                && owner != null
                && !player.isCreative()
                && !owner.equals(player.getUniqueID());
    }

    @Override
    public ItemStack getPickBlock(
            IBlockState state,
            net.minecraft.util.math.RayTraceResult hit,
            World world,
            BlockPos pos,
            EntityPlayer player) {
        ItemStack stack = super.getPickBlock(state, hit, world, pos, player);
        if (world.getTileEntity(pos) instanceof TileController tile && tile.ownerUuid() != null) {
            stack.setTagInfo(
                    "owner", new net.minecraft.nbt.NBTTagString(tile.ownerUuid().toString()));
        }
        return stack;
    }

    @Override
    public void getDrops(
            NonNullList<ItemStack> drops, IBlockAccess world, BlockPos pos, IBlockState state, int fortune) {
        int start = drops.size();
        super.getDrops(drops, world, pos, state, fortune);
        if (world.getTileEntity(pos) instanceof TileController tile && tile.ownerUuid() != null) {
            for (int i = start; i < drops.size(); i++) {
                drops.get(i)
                        .setTagInfo(
                                "owner",
                                new net.minecraft.nbt.NBTTagString(
                                        tile.ownerUuid().toString()));
            }
        }
    }

    @Override
    public boolean removedByPlayer(
            IBlockState state, World world, BlockPos pos, EntityPlayer player, boolean willHarvest) {
        if (world.getTileEntity(pos) instanceof TileController tile && denied(player, tile.ownerUuid())) return false;
        return willHarvest || super.removedByPlayer(state, world, pos, player, false);
    }

    @Override
    public void harvestBlock(
            World world,
            EntityPlayer player,
            BlockPos pos,
            IBlockState state,
            @Nullable TileEntity tile,
            ItemStack tool) {
        super.harvestBlock(world, player, pos, state, tile, tool);
        world.setBlockToAir(pos);
    }

    @Override
    public void breakBlock(World world, BlockPos pos, IBlockState state) {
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

    @Override
    public boolean hasTileEntity(IBlockState state) {
        return true;
    }

    @Override
    public TileController createTileEntity(World world, IBlockState state) {
        if (definition != null) {
            TileController tile = new TileController(definition, state.getValue(FACING), types, drivers.get());
            tile.markDedicated();
            return tile;
        }
        TileController tile = new TileController();
        tile.controllerKind(factory);
        if (boundMachineId == null) {
            tile.configureGeneric(state.getValue(FACING), factory);
        } else {
            tile.markDedicated();
            EnumFacing facing = state.getValue(FACING);
            if (!bind(tile, boundMachineId, facing)) {
                tile.deferDedicatedBinding(boundMachineId, facing, defaultColor);
            }
        }
        return tile;
    }

    @Override
    public void neighborChanged(IBlockState state, World world, BlockPos pos, Block block, BlockPos from) {
        if (world.isRemote) {
            return;
        }
        TileEntity tile = world.getTileEntity(pos);
        if (tile instanceof TileController && ((TileController) tile).structure() != null) {
            ((TileController) tile).setDisabled(world.getStrongPower(pos) > 0);
        }
    }
}
