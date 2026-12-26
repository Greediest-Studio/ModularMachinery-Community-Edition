package com.shiver.mmceu.assembly;

import com.shiver.mmceu.structure.validation.WorldStructureAccess;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidBlock;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;

public final class WorldAssemblyAccess implements AssemblyWorldAccess {
    private final World world;
    private final WorldStructureAccess loaded;

    public WorldAssemblyAccess(World world) {
        if (world.isRemote) {
            throw new IllegalArgumentException("Server world required");
        }
        this.world = world;
        loaded = new WorldStructureAccess(world);
    }

    @Override
    public boolean isChunkLoaded(int cx, int cz) {
        return loaded.isChunkLoaded(cx, cz);
    }

    @Override
    public IBlockState getBlockState(int x, int y, int z) {
        return loaded.getBlockState(x, y, z);
    }

    @Override
    public NBTTagCompound getTileNbt(int x, int y, int z) {
        return loaded.getTileNbt(x, y, z);
    }

    private boolean writable(BlockPos pos) {
        return pos.getY() >= 0
                && pos.getY() < world.getHeight()
                && world.getWorldBorder().contains(pos)
                && isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)
                && world.isAreaLoaded(pos, 1);
    }

    @Override
    public boolean isReplaceable(int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        return writable(pos)
                && loaded.getTileEntity(x, y, z) == null
                && getBlockState(x, y, z).getBlock().isReplaceable(world, pos);
    }

    @Override
    public boolean canPlayerEdit(UUID id, int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        EntityPlayer player = world.getPlayerEntityByUUID(id);
        return player != null
                && !player.isSpectator()
                && writable(pos)
                && world.isBlockModifiable(player, pos)
                && player.canPlayerEdit(pos, EnumFacing.UP, player.getHeldItemMainhand());
    }

    @Override
    public boolean placeFor(UUID id, int x, int y, int z, IBlockState state, @Nullable NBTTagCompound nbt) {
        EntityPlayer player = world.getPlayerEntityByUUID(id);
        BlockPos pos = new BlockPos(x, y, z);
        if (player == null || !writable(pos)) {
            return false;
        }
        BlockSnapshot previous = BlockSnapshot.getBlockSnapshot(world, pos, 2);
        if (!placeBlock(x, y, z, state, nbt)) {
            return false;
        }
        boolean accepted = false;
        try {
            accepted = !ForgeEventFactory.onPlayerBlockPlace(player, previous, EnumFacing.UP, EnumHand.MAIN_HAND)
                    .isCanceled();
            return accepted;
        } finally {
            if (!accepted) {
                replaceSilently(pos, previous.getReplacedBlock());
            }
        }
    }

    @Override
    public boolean placeBlock(int x, int y, int z, IBlockState state, @Nullable NBTTagCompound nbt) {
        BlockPos pos = new BlockPos(x, y, z);
        if (!isReplaceable(x, y, z) || (nbt != null && !state.getBlock().hasTileEntity(state))) {
            return false;
        }
        IBlockState previous = getBlockState(x, y, z);
        if (!world.setBlockState(pos, state, 2)) {
            return false;
        }
        if (nbt == null) {
            return true;
        }
        TileEntity tile = loaded.getTileEntity(x, y, z);
        if (tile == null || tile.onlyOpsCanSetNbt()) {
            replaceSilently(pos, previous);
            return false;
        }
        NBTTagCompound data = tile.writeToNBT(new NBTTagCompound());
        String id = data.getString("id");
        data.merge(nbt);
        data.setString("id", id);
        data.setInteger("x", x);
        data.setInteger("y", y);
        data.setInteger("z", z);
        try {
            tile.readFromNBT(data);
            tile.markDirty();
            world.notifyBlockUpdate(pos, state, state, 2);
        } catch (RuntimeException failure) {
            replaceSilently(pos, previous);
            throw failure;
        }
        return true;
    }

    @Override
    public boolean removeFor(UUID id, int x, int y, int z) {
        EntityPlayer player = world.getPlayerEntityByUUID(id);
        BlockPos pos = new BlockPos(x, y, z);
        if (player == null || !writable(pos)) {
            return false;
        }
        IBlockState state = getBlockState(x, y, z);
        if (MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(world, pos, state, player))) {
            return false;
        }
        return isChunkLoaded(x >> 4, z >> 4) && getBlockState(x, y, z) == state && removeBlock(x, y, z);
    }

    @Override
    public boolean removeBlock(int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        if (!writable(pos)) {
            return false;
        }
        IBlockState state = getBlockState(x, y, z);
        if (state.getBlockHardness(world, pos) < 0 || hasContents(loaded.getTileEntity(x, y, z))) {
            return false;
        }
        if (state.getBlock() instanceof IFluidBlock) {
            FluidStack sample = ((IFluidBlock) state.getBlock()).drain(world, pos, false);
            if (sample == null
                    || sample.amount != Fluid.BUCKET_VOLUME
                    || sample.tag != null
                    || sample.getFluid() != ((IFluidBlock) state.getBlock()).getFluid()) {
                return false;
            }
        }
        return replaceSilently(pos, Blocks.AIR.getDefaultState());
    }

    private boolean replaceSilently(BlockPos pos, IBlockState state) {
        if (!writable(pos)) {
            return false;
        }
        boolean previous = world.restoringBlockSnapshots;
        try {
            world.restoringBlockSnapshots = true;
            return world.setBlockState(pos, state, 2 | 16);
        } finally {
            world.restoringBlockSnapshots = previous;
        }
    }

    private static boolean hasContents(@Nullable TileEntity tile) {
        if (tile == null) {
            return false;
        }
        if (tile instanceof IInventory && !((IInventory) tile).isEmpty()) {
            return true;
        }
        if (tile.onlyOpsCanSetNbt() || hasContents(tile, null)) {
            return true;
        }
        for (EnumFacing face : EnumFacing.VALUES) {
            if (hasContents(tile, face)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasContents(TileEntity tile, @Nullable EnumFacing face) {
        IItemHandler items = tile.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, face);
        if (items != null) {
            for (int i = 0; i < items.getSlots(); i++) {
                if (!items.getStackInSlot(i).isEmpty()) {
                    return true;
                }
            }
        }
        IFluidHandler fluids = tile.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, face);
        if (fluids != null) {
            for (IFluidTankProperties tank : fluids.getTankProperties()) {
                if (tank.getContents() != null && tank.getContents().amount > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void skipped(UUID player, int x, int y, int z, boolean missing) {
        EntityPlayer who = world.getPlayerEntityByUUID(player);
        if (who != null)
            who.sendMessage(new net.minecraft.util.text.TextComponentTranslation(
                    missing ? "message.mmceu.assembly.skip_missing" : "message.mmceu.assembly.skip_blocked", x, y, z));
    }
}
