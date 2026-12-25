package com.shiver.mmceu.hatch.storage;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.storage.MapStorage;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.items.ItemHandlerHelper;

@Mod.EventBusSubscriber(modid = "mmceu")
public final class PendingItemDrops extends WorldSavedData {
    private static final String KEY = "mmceu_pending_drops";
    private static final int IMMEDIATE_STACKS = 64;
    private static final Map<World, PendingItemDrops> ACTIVE = new WeakHashMap<>();
    private final ArrayDeque<Drop> pending = new ArrayDeque<>();

    private static final class Drop {
        final BlockPos pos;
        final ItemStack stack;

        Drop(BlockPos pos, ItemStack stack) {
            this.pos = pos;
            this.stack = stack;
        }

        boolean spawn(World world) {
            int count = Math.min(stack.getCount(), Math.max(1, stack.getMaxStackSize()));
            EntityItem entity = new EntityItem(
                    world,
                    pos.getX() + 0.5,
                    pos.getY() + 0.5,
                    pos.getZ() + 0.5,
                    ItemHandlerHelper.copyStackWithSize(stack, count));
            entity.setDefaultPickupDelay();
            if (!world.spawnEntity(entity)) {
                return false;
            }
            stack.shrink(count);
            return true;
        }
    }

    public PendingItemDrops(String name) {
        super(name);
    }

    public static void drop(World world, BlockPos pos, FlatItemStorage items) {
        int budget = IMMEDIATE_STACKS;
        for (int i = 0; i < items.getSlots(); i++) {
            ItemStack stack = items.getStackInSlot(i);
            if (stack.isEmpty()) {
                continue;
            }
            items.setStackInSlot(i, ItemStack.EMPTY);
            Drop drop = new Drop(pos.toImmutable(), stack);
            while (budget > 0 && !stack.isEmpty() && drop.spawn(world)) {
                budget--;
            }
            if (stack.isEmpty()) {
                continue;
            }
            MapStorage storage = world.getPerWorldStorage();
            PendingItemDrops queue = (PendingItemDrops) storage.getOrLoadData(PendingItemDrops.class, KEY);
            if (queue == null) {
                queue = new PendingItemDrops(KEY);
                storage.setData(KEY, queue);
            }
            queue.pending.addLast(drop);
            queue.markDirty();
            ACTIVE.put(world, queue);
        }
    }

    @SubscribeEvent
    public static void load(WorldEvent.Load event) {
        World world = event.getWorld();
        if (world.isRemote) {
            return;
        }
        PendingItemDrops queue =
                (PendingItemDrops) world.getPerWorldStorage().getOrLoadData(PendingItemDrops.class, KEY);
        if (queue != null && !queue.pending.isEmpty()) {
            ACTIVE.put(world, queue);
        }
    }

    @SubscribeEvent
    public static void unload(WorldEvent.Unload event) {
        if (!event.getWorld().isRemote) {
            ACTIVE.remove(event.getWorld());
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.WorldTickEvent event) {
        World world = event.world;
        if (event.phase != TickEvent.Phase.END || world.isRemote || ACTIVE.isEmpty()) {
            return;
        }
        PendingItemDrops queue = ACTIVE.get(world);
        if (queue == null || world.getTotalWorldTime() % 10 != 0) {
            return;
        }
        Drop next = queue.pending.removeFirst();
        if (world.isBlockLoaded(next.pos) && next.spawn(world)) {
            queue.markDirty();
        }
        if (!next.stack.isEmpty()) {
            queue.pending.addLast(next);
        }
        if (queue.pending.isEmpty()) {
            ACTIVE.remove(world);
        }
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        pending.clear();
        NBTTagList list = tag.getTagList("Drops", 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            ItemStack stack = new ItemStack(entry);
            if (stack.isEmpty() || entry.getInteger("Size") <= 0) {
                continue;
            }
            stack.setCount(entry.getInteger("Size"));
            pending.addLast(new Drop(BlockPos.fromLong(entry.getLong("Pos")), stack));
        }
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        for (Drop drop : pending) {
            NBTTagCompound entry = drop.stack.writeToNBT(new NBTTagCompound());
            entry.setByte("Count", (byte) 1);
            entry.setInteger("Size", drop.stack.getCount());
            entry.setLong("Pos", drop.pos.toLong());
            list.appendTag(entry);
        }
        tag.setTag("Drops", list);
        return tag;
    }
}
