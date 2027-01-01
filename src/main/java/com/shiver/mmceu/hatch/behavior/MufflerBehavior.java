package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.BlockServiceHatch;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.ToDoubleFunction;
import net.minecraft.block.BlockDirectional;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.MobEffects;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;

/** 消声仓行为：检测排气口阻挡、收集副产物并输出运行烟雾与负面效果。 */
public class MufflerBehavior extends StorageBehavior<FlatItemStorage> {
    private static final int RECHECK_TICKS = 10;
    private static final int RUNNING_COOLDOWN_TICKS = 4;
    private static final int PARTICLE_INTERVAL_TICKS = 2;
    private static final int EFFECT_INTERVAL_TICKS = 20;
    private static final int EFFECT_DURATION_TICKS = 100;

    public enum Size {
        SMALL(4, c -> c.smallByproductChance),
        MEDIUM(8, c -> c.mediumByproductChance),
        LARGE(12, c -> c.largeByproductChance),
        HUGE(16, c -> c.hugeByproductChance),
        ME(16, c -> c.meByproductChance);

        public final int slots;
        private final ToDoubleFunction<MMCEUConfig.MufflerConfig> chance;

        Size(int slots, ToDoubleFunction<MMCEUConfig.MufflerConfig> chance) {
            this.slots = slots;
            this.chance = chance;
        }

        public String id() {
            return "muffler_hatch_" + name().toLowerCase(Locale.ROOT);
        }

        public double chance() {
            return chance.applyAsDouble(MMCEUConfig.current.muffler);
        }

        public String percentage() {
            return String.format(Locale.ROOT, "%.1f%%", (float) chance() * 100.0f);
        }
    }

    public final Size size;
    protected HatchContext host;

    private int runningMachines;
    private boolean obstructionKnown, blocked, indicatorKnown, lastIndicator, blockWhenFull;
    private BlockPos front;
    private long checkedAt;
    private String[] passableBlocks;
    private int runningCooldown;
    private int effectTicks;
    private boolean clientRunning;
    private int particleTicks;
    private String cachedId;
    private int cachedMeta;
    private ItemStack product = ItemStack.EMPTY;

    public MufflerBehavior(Size size) {
        // 副产物缓存仅面向 GUI 面板与 ME 排气，不作为机器配方物品处理器暴露
        super(
                null,
                () -> new FlatItemStorage(size.slots, 64),
                StorageBehaviors.ITEMS,
                ResourceMask.ITEM | ResourceMask.SERVICE,
                false,
                null);
        this.size = size;
    }

    @Override
    public MufflerBehavior newInstance() {
        return new MufflerBehavior(size);
    }

    @Override
    public boolean requiresTick() {
        return true;
    }

    @Override
    public void onAttach(HatchContext ctx) {
        super.onAttach(ctx);
        host = ctx;
    }

    @Override
    public void onBlockStateChanged(HatchContext ctx, IBlockState before, IBlockState after) {
        if (before.getValue(BlockDirectional.FACING) != after.getValue(BlockDirectional.FACING)) {
            obstructionKnown = false;
        }
    }

    @Override
    public void onNeighborChanged(HatchContext ctx, BlockPos from) {
        if (size != Size.ME && (!obstructionKnown || from.equals(front))) {
            obstructionKnown = false;
            if (runningMachines > 0) {
                refreshIndicator();
            }
        }
    }

    public boolean obstructed() {
        var world = host.world();
        if (size == Size.ME || world == null) {
            return false;
        }
        long now = host.currentTick();
        var config = MMCEUConfig.current.muffler;
        if (!obstructionKnown
                || now < checkedAt
                || now - checkedAt >= RECHECK_TICKS
                || passableBlocks != config.passableBlocks) {
            var state = world.getBlockState(host.pos());
            EnumFacing facing = state.getPropertyKeys().contains(BlockDirectional.FACING)
                    ? state.getValue(BlockDirectional.FACING)
                    : EnumFacing.NORTH;
            front = host.pos().offset(facing);
            blocked = !world.isBlockLoaded(front);
            if (!blocked) {
                var target = world.getBlockState(front);
                var block = target.getBlock();
                blocked = !block.isAir(target, world, front)
                        && !block.isReplaceable(world, front)
                        && !config.isPassable(block.getRegistryName());
            }
            checkedAt = now;
            passableBlocks = config.passableBlocks;
            obstructionKnown = true;
        }
        return blocked;
    }

    private void refreshIndicator() {
        boolean current = obstructed();
        boolean stopWhenFull = MMCEUConfig.current.muffler.blockWhenFull;
        boolean changed = indicatorKnown && (lastIndicator != current || blockWhenFull != stopWhenFull);
        blockWhenFull = stopWhenFull;
        if (!indicatorKnown || lastIndicator != current) {
            indicatorKnown = true;
            lastIndicator = current;
            BlockServiceHatch.updateIndicator(host, BlockServiceHatch.OBSTRUCTED, current);
        }
        if (changed) {
            host.notifyContentChanged(ResourceMask.SERVICE);
        }
    }

    /** One reference per running controller, regardless of how many factory slots it uses. */
    public void setMachineRunning(boolean running) {
        if (running) {
            if (++runningMachines == 1) {
                running();
            }
        } else {
            runningMachines--;
        }
    }

    private ItemStack product() {
        var cfg = MMCEUConfig.current.muffler;
        if (!cfg.byproductItem.equals(cachedId) || cachedMeta != cfg.byproductMeta) {
            cachedId = cfg.byproductItem;
            cachedMeta = cfg.byproductMeta;
            product = ItemStack.EMPTY;
            if (!cachedId.isEmpty()) {
                ResourceLocation id = new ResourceLocation(cachedId);
                if (Item.REGISTRY.containsKey(id)) {
                    product = new ItemStack(Item.REGISTRY.getObject(id), 1, cachedMeta);
                }
            }
        }
        return product;
    }

    public boolean full() {
        for (int i = 0; i < size.slots; i++) {
            ItemStack stack = handler().getSlotDirect(i);
            if (stack.isEmpty() || stack.getCount() < stack.getMaxStackSize()) {
                return false;
            }
        }
        return true;
    }

    public String failure() {
        if (obstructed()) {
            return "error.mmceu.muffler.obstructed";
        }
        return MMCEUConfig.current.muffler.blockWhenFull && full() ? "error.mmceu.muffler.buffer_full" : null;
    }

    public void completed() {
        if (ThreadLocalRandom.current().nextFloat() >= (float) size.chance()) {
            return;
        }
        ItemStack stack = product().copy();
        if (stack.isEmpty() || pushToNetwork(stack) > 0) {
            return;
        }
        for (int i = 0; i < size.slots; i++) {
            ItemStack current = handler().getSlotDirect(i);
            if (!current.isEmpty() && current.getCount() >= current.getMaxStackSize()) {
                continue;
            }
            if (handler().insertItem(i, stack, false).isEmpty()) {
                return;
            }
        }
    }

    public boolean online() {
        return false;
    }

    protected int pushToNetwork(ItemStack offer) {
        return 0;
    }

    public void running() {
        boolean starting = runningCooldown == 0;
        runningCooldown = RUNNING_COOLDOWN_TICKS;
        refreshIndicator();
        if (starting) {
            syncRunning();
        }
    }

    private void syncRunning() {
        var world = host.world();
        if (world == null || world.isRemote) {
            return;
        }
        var state = world.getBlockState(host.pos());
        world.notifyBlockUpdate(host.pos(), state, state, 2);
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        super.writeToNbt(ctx, tag);
        tag.setBoolean("isRunning", runningCooldown > 0);
        tag.setInteger("runningCooldown", runningCooldown);
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        super.readFromNbt(ctx, tag);
        clientRunning = tag.getBoolean("isRunning");
        runningCooldown = clientRunning ? Math.max(0, tag.getInteger("runningCooldown")) : 0;
    }

    @Override
    public void onClientTick(HatchContext ctx) {
        if (!clientRunning) {
            particleTicks = 0;
            return;
        }
        if (++particleTicks < PARTICLE_INTERVAL_TICKS) {
            return;
        }
        particleTicks = 0;

        var world = host.world();
        BlockPos pos = host.pos();
        var state = world.getBlockState(pos);
        if (!(state.getBlock() instanceof BlockServiceHatch) || state.getValue(BlockServiceHatch.OBSTRUCTED)) {
            return;
        }

        EnumFacing face = state.getValue(BlockDirectional.FACING);
        double x = pos.getX() + 0.5 + 0.7 * face.getXOffset() + (world.rand.nextDouble() - 0.5) * 0.14;
        double y = pos.getY() + 0.5 + 0.7 * face.getYOffset() + (world.rand.nextDouble() - 0.5) * 0.1;
        double z = pos.getZ() + 0.5 + 0.7 * face.getZOffset() + (world.rand.nextDouble() - 0.5) * 0.14;
        world.spawnParticle(EnumParticleTypes.SMOKE_LARGE, x, y, z, 0.0, 0.05, 0.0);
        world.spawnParticle(
                EnumParticleTypes.SMOKE_NORMAL,
                x + (world.rand.nextDouble() - 0.5) * 0.2,
                y,
                z + (world.rand.nextDouble() - 0.5) * 0.2,
                0.0,
                0.03,
                0.0);
    }

    @Override
    public void onTick(HatchContext ctx) {
        if (runningMachines > 0) {
            running();
        } else if (runningCooldown <= 0) {
            return;
        } else if (--runningCooldown == 0) {
            effectTicks = 0;
            syncRunning();
            return;
        }
        if (++effectTicks < EFFECT_INTERVAL_TICKS) {
            return;
        }
        effectTicks = 0;
        applyExhaustEffects(ctx);
    }

    private void applyExhaustEffects(HatchContext ctx) {
        if (ctx.world() == null) {
            return;
        }
        var state = ctx.world().getBlockState(ctx.pos());
        if (!(state.getBlock() instanceof BlockServiceHatch) || state.getValue(BlockServiceHatch.OBSTRUCTED)) {
            return;
        }
        var front = new AxisAlignedBB(ctx.pos().offset(state.getValue(BlockDirectional.FACING)));
        for (EntityPlayer player : ctx.world().getEntitiesWithinAABB(EntityPlayer.class, front)) {
            player.addPotionEffect(new PotionEffect(MobEffects.SLOWNESS, EFFECT_DURATION_TICKS));
            player.addPotionEffect(new PotionEffect(MobEffects.POISON, EFFECT_DURATION_TICKS));
            player.addPotionEffect(new PotionEffect(MobEffects.WEAKNESS, EFFECT_DURATION_TICKS));
        }
    }
}
