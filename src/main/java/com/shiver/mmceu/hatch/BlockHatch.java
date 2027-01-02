package com.shiver.mmceu.hatch;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import javax.annotation.Nullable;
import net.minecraft.block.Block;
import net.minecraft.block.BlockHorizontal;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyDirection;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.EnumDyeColor;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.stats.StatList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.NonNullList;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.fluids.FluidUtil;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.items.ItemHandlerHelper;

public class BlockHatch extends BlockHorizontal implements com.shiver.mmceu.api.structure.BlockMatcher.Colorable {
    public static final String DROP_NBT_KEY = "MMCEUHatchData";

    @Override
    public boolean acceptsMachineColor() {
        return spec.colorable();
    }

    private final HatchSpec spec;
    private final boolean comparatorEnabled;
    private static final java.util.Map<ResourceLocation, java.util.function.Function<HatchSpec, TileHatch>> FACTORIES =
            new java.util.HashMap<>();
    private static final java.util.Map<ResourceLocation, java.util.function.Function<HatchSpec, BlockHatch>>
            BLOCK_FACTORIES = new java.util.HashMap<>();

    public static void registerFactory(ResourceLocation id, java.util.function.Function<HatchSpec, TileHatch> factory) {
        if (FACTORIES.putIfAbsent(id, factory) != null) {
            throw new IllegalStateException("Duplicate hatch factory " + id);
        }
    }

    public static void registerBlockFactory(
            ResourceLocation id, java.util.function.Function<HatchSpec, BlockHatch> factory) {
        if (BLOCK_FACTORIES.putIfAbsent(id, factory) != null) {
            throw new IllegalStateException("Duplicate hatch block factory " + id);
        }
    }

    public static BlockHatch createBlock(HatchSpec spec) {
        java.util.function.Function<HatchSpec, BlockHatch> factory = BLOCK_FACTORIES.get(spec.id());
        return factory != null ? factory.apply(spec) : BlockServiceHatch.create(spec);
    }

    public boolean usesDefaultStateMapper() {
        return false;
    }

    public BlockHatch(HatchSpec spec) {
        super(Material.IRON);
        this.spec = spec;
        if (spec.cutoutHollow()) fullBlock = false;
        if (spec.translucent()) {
            fullBlock = false;
            translucent = true;
            setLightOpacity(0);
        }
        ResourceLocation id = NamespaceAliases.normalize(spec.id());
        comparatorEnabled = spec.comparator()
                && !id.getPath().startsWith("me_")
                && spec.role() != HatchRole.CONTROL
                && (spec.resource() == BuiltinResources.ITEM
                        || spec.resource() == BuiltinResources.FLUID
                        || spec.resource() == BuiltinResources.ENERGY);
        setRegistryName(id);
        setTranslationKey(id.getNamespace() + "." + id.getPath());
        setHardness(spec.hardness());
        setSoundType(SoundType.METAL);
        setResistance(spec.resistance());
        setHarvestLevel("pickaxe", 1);
        PropertyDirection facing = facingProperty();
        if (facing != null && blockState.getProperties().contains(facing)) {
            setDefaultState(blockState.getBaseState().withProperty(facing, EnumFacing.NORTH));
        } else {
            setDefaultState(blockState.getBaseState());
        }
    }

    public HatchSpec spec() {
        return spec;
    }

    @Override
    public boolean hasComparatorInputOverride(IBlockState state) {
        return comparatorEnabled;
    }

    @Override
    public int getComparatorInputOverride(IBlockState state, World world, BlockPos pos) {
        return comparatorEnabled && world.getTileEntity(pos) instanceof TileHatch hatch ? comparatorLevel(hatch) : 0;
    }

    int comparatorLevel(TileHatch hatch) {
        if (spec.resource() == BuiltinResources.ITEM) {
            FlatItemStorage items = hatch.findStorageHandler(FlatItemStorage.class);
            return Math.min(15, ItemHandlerHelper.calcRedstoneFromInventory(items));
        }
        if (spec.resource() == BuiltinResources.ENERGY) {
            LongEnergyStorage energy = hatch.findStorageHandler(LongEnergyStorage.class);
            return energy == null ? 0 : fullness(energy.getEnergyLong(), energy.getCapacityLong());
        }
        FlatFluidStorage fluids = hatch.findStorageHandler(FlatFluidStorage.class);
        long amount = 0;
        long capacity = 0;
        if (fluids != null) {
            for (int i = 0; i < fluids.getTankCount(); i++) {
                capacity += fluids.getTankCapacity(i);
                var stack = fluids.getTankDirect(i);
                if (stack != null) {
                    amount += stack.amount;
                }
            }
        }
        if (amount > 0) {
            return fullness(amount, capacity);
        }
        ResourceHandler.Gauge gauge = hatch.findStorageHandler(ResourceHandler.Gauge.class);
        return gauge == null ? 0 : fullness(gauge.amount(), gauge.capacity());
    }

    private static int fullness(long amount, long capacity) {
        if (amount <= 0 || capacity <= 0) {
            return 0;
        }
        return amount >= capacity ? 15 : Math.min(15, (int) Math.floor((double) amount / capacity * 14.0D) + 1);
    }

    @Override
    public boolean canRenderInLayer(IBlockState state, BlockRenderLayer layer) {
        return layer == getRenderLayer();
    }

    @Override
    public BlockRenderLayer getRenderLayer() {
        return spec.translucent() ? BlockRenderLayer.TRANSLUCENT : BlockRenderLayer.CUTOUT;
    }

    @Override
    public boolean isOpaqueCube(IBlockState state) {
        // The Block constructor queries opacity before the spec is assigned.
        return spec == null || !(spec.translucent() || spec.cutoutHollow());
    }

    @Override
    public boolean isFullCube(IBlockState state) {
        return spec == null || !(spec.translucent() || spec.cutoutHollow());
    }

    @Override
    public int getLightValue(IBlockState state) {
        return spec == null ? 0 : spec.lightLevel();
    }

    protected PropertyDirection facingProperty() {
        return FACING;
    }

    @Override
    protected BlockStateContainer createBlockState() {
        return new BlockStateContainer(this, FACING);
    }

    @Override
    public IBlockState withRotation(IBlockState state, net.minecraft.util.Rotation rotation) {
        var facing = facingProperty();
        return state.withProperty(facing, rotation.rotate(state.getValue(facing)));
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return state.getValue(FACING).getHorizontalIndex();
    }

    @Override
    public IBlockState getStateFromMeta(int meta) {
        return getDefaultState().withProperty(FACING, EnumFacing.byHorizontalIndex(meta & 3));
    }

    @Override
    public IBlockState getStateForPlacement(
            World world, BlockPos pos, EnumFacing side, float x, float y, float z, int meta, EntityLivingBase placer) {
        return getDefaultState()
                .withProperty(FACING, placer.getHorizontalFacing().getOpposite());
    }

    public ItemStack createDropStack(@Nullable TileHatch hatch) {
        Item item = Item.getItemFromBlock(this);
        ItemStack stack = item == Items.AIR ? new ItemStack(new ItemBlock(this)) : new ItemStack(item);
        if (hatch != null && hatch.preservesNbtOnDrop() && hatch.hasDropNbtData()) {
            NBTTagCompound tag = new NBTTagCompound();
            hatch.writeDropNbt(tag);
            if (!tag.isEmpty()) {
                stack.setTagCompound(tag);
            }
        }
        return stack;
    }

    @Override
    public void onBlockPlacedBy(
            World world, BlockPos pos, IBlockState state, EntityLivingBase placer, ItemStack stack) {
        super.onBlockPlacedBy(world, pos, state, placer, stack);
        if (!world.isRemote && world.getTileEntity(pos) instanceof TileHatch hatch) {
            if (hatch.preservesNbtOnDrop() && stack.hasTagCompound()) {
                hatch.readDropNbt(stack.getTagCompound());
            }
            hatch.placedBy(placer);
        }
    }

    @Override
    public boolean removedByPlayer(
            IBlockState state, World world, BlockPos pos, EntityPlayer player, boolean willHarvest) {
        if (willHarvest && world.getTileEntity(pos) instanceof TileHatch hatch && hatch.preservesNbtOnDrop()) {
            return true;
        }
        return super.removedByPlayer(state, world, pos, player, willHarvest);
    }

    @Override
    public void harvestBlock(
            World world,
            EntityPlayer player,
            BlockPos pos,
            IBlockState state,
            @Nullable TileEntity te,
            ItemStack stack) {
        if (te instanceof TileHatch hatch && hatch.preservesNbtOnDrop()) {
            player.addStat(StatList.getBlockStats(this));
            player.addExhaustion(0.005F);
            if (!world.isRemote) {
                spawnAsEntity(world, pos, createDropStack(hatch));
            }
            world.setBlockToAir(pos);
            return;
        }
        super.harvestBlock(world, player, pos, state, te, stack);
    }

    @Override
    public void getDrops(
            NonNullList<ItemStack> drops, IBlockAccess world, BlockPos pos, IBlockState state, int fortune) {
        if (world.getTileEntity(pos) instanceof TileHatch hatch && hatch.preservesNbtOnDrop()) {
            drops.add(createDropStack(hatch));
            return;
        }
        super.getDrops(drops, world, pos, state, fortune);
    }

    @Override
    public boolean onBlockActivated(
            World world,
            BlockPos pos,
            IBlockState state,
            EntityPlayer player,
            EnumHand hand,
            EnumFacing facing,
            float hitX,
            float hitY,
            float hitZ) {
        var held = player.getHeldItem(hand);
        if (world.getTileEntity(pos) instanceof TileHatch tile) {
            var result = tile.activate(player, hand);
            if (result != EnumActionResult.PASS) {
                return result == EnumActionResult.SUCCESS;
            }
        }
        if (!player.isSneaking()
                && !held.isEmpty()
                && FluidUtil.getFluidHandler(held) != null
                && world.getTileEntity(pos) instanceof TileHatch hatch) {
            var tank = hatch.manualTank();
            if (tank != null) {
                if (!world.isRemote) {
                    FluidUtil.interactWithFluidHandler(player, hand, tank);
                }
                return true;
            }
            if (hatch.hasCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, facing)) {
                return world.isRemote || FluidUtil.interactWithFluidHandler(player, hand, world, pos, facing);
            }
        }
        return super.onBlockActivated(world, pos, state, player, hand, facing, hitX, hitY, hitZ);
    }

    @Override
    public void breakBlock(World world, BlockPos pos, IBlockState state) {
        if (world.getTileEntity(pos) instanceof TileHatch hatch) {
            hatch.onBroken();
            if (!world.isRemote && !hatch.preservesNbtOnDrop()) {
                hatch.dropContents(world, pos);
            }
        }
        super.breakBlock(world, pos, state);
    }

    @Override
    public boolean hasTileEntity(IBlockState state) {
        return true;
    }

    @Override
    public TileHatch createTileEntity(World world, IBlockState state) {
        java.util.function.Function<HatchSpec, TileHatch> factory = FACTORIES.get(spec.id());
        if (factory != null) {
            return factory.apply(spec);
        }
        return spec.requiresTick() ? new TileHatchTickable(spec) : new TileHatchStatic(spec);
    }

    @Override
    public void neighborChanged(IBlockState state, World world, BlockPos pos, Block block, BlockPos from) {
        if (world.isRemote) {
            return;
        }
        TileEntity tile = world.getTileEntity(pos);
        if (tile instanceof TileHatch hatch) {
            hatch.neighborChanged(from);
        }
    }

    @Override
    public boolean recolorBlock(World world, BlockPos pos, EnumFacing side, EnumDyeColor color) {
        if (!spec.colorable()) {
            return false;
        }
        TileEntity tile = world.getTileEntity(pos);
        if (!(tile instanceof TileHatch)) {
            return false;
        }
        if (world.isRemote) {
            return true;
        }
        if (!((TileHatch) tile).setColor(color.getColorValue())) {
            return false;
        }
        IBlockState state = world.getBlockState(pos);
        world.notifyBlockUpdate(pos, state, state, 3);
        return true;
    }
}
