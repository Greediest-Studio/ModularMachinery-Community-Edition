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
import net.minecraft.block.properties.PropertyBool;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.NonNullList;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.translation.I18n;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

public final class BlockController extends BlockControllerBase {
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
                definition.meta.factoryOnly || definition.meta.maxExecutionSlots > 1,
                definition.meta.id,
                definition.meta.id,
                null,
                definition.visual.displayColor,
                "mmceu.blockcontroller");
    }

    public static ResourceLocation registryId(ResourceLocation machineId, boolean factory) {
        return new ResourceLocation("mmceu", machineId.getPath() + (factory ? "_factory_controller" : "_controller"));
    }

    public static BlockController dedicated(
            ResourceLocation machineId, String displayName, int color, boolean factory) {
        ResourceLocation normalized = NamespaceAliases.normalize(machineId);
        ResourceLocation registryName = registryId(normalized, factory);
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
        super(registryName, translationKey);
        this.definition = definition;
        this.types = types;
        this.drivers = drivers;
        this.factory = factory;
        this.boundMachineId = boundMachineId;
        this.displayName = displayName;
        this.defaultColor = defaultColor & 0xffffff;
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
        return boundMachineId;
    }

    public String displayName() {
        return definition == null ? displayName : definition.meta.localizedName();
    }

    public int defaultColor() {
        return defaultColor;
    }

    public boolean supports(MachineDefinition machine) {
        return boundMachineId.equals(machine.meta.id) && machine.meta.supportsController(factory);
    }

    @SuppressWarnings("deprecation")
    @Override
    public String getLocalizedName() {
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
        RegistrySnapshot snapshot = RegistryHolder.GLOBAL.current();
        MachineDefinition target = snapshot == null ? null : snapshot.machines.get(NamespaceAliases.normalize(id));
        if (target != null) tile.controllerKind(target.meta.factoryOnly);
        if (!bind(tile, snapshot, id, facing)) {
            throw new IllegalArgumentException("Unknown controller " + id);
        }
        return tile;
    }

    static boolean bind(TileController tile, ResourceLocation id, EnumFacing facing) {
        return bind(tile, RegistryHolder.GLOBAL.current(), id, facing);
    }

    static boolean bind(TileController tile, RegistrySnapshot snapshot, ResourceLocation id, EnumFacing facing) {
        ResourceLocation normalized = NamespaceAliases.normalize(id);
        MachineDefinition machine = snapshot == null ? null : snapshot.machines.get(normalized);
        if (machine != null) {
            if (!machine.meta.supportsController(tile.isFactoryMachine())) return false;
            tile.bind(
                    machine,
                    facing,
                    snapshot.books.get(normalized).resources(),
                    createDriver(snapshot.books.get(normalized)));
            return true;
        }
        Block block = Block.REGISTRY.getObject(normalized);
        if (block instanceof BlockController controller
                && controller.definition != null
                && controller.isFactory() == tile.isFactoryMachine()
                && controller.boundMachineId.equals(normalized)) {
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
        RegistrySnapshot snapshot = RegistryHolder.GLOBAL.current();
        MachineDefinition machine = snapshot == null ? null : snapshot.machines.get(boundMachineId);
        return machine == null ? null : machine.visual.controllerBounds;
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
    protected BlockStateContainer createBlockState() {
        return new BlockStateContainer(this, FACING, FORMED);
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
        }
        super.breakBlock(world, pos, state);
    }

    @Override
    public boolean hasTileEntity(IBlockState state) {
        return true;
    }

    @Override
    public TileController createTileEntity(World world, IBlockState state) {
        EnumFacing facing = state.getValue(FACING);
        if (definition != null) {
            return new TileController(definition, facing, types, drivers.get(), factory);
        }
        TileController tile = new TileController();
        tile.controllerKind(factory);
        if (!bind(tile, boundMachineId, facing)) {
            tile.deferDedicatedBinding(boundMachineId, facing, defaultColor);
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
