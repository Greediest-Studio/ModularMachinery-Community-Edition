package com.shiver.mmceu.compat.magic.bloodmagic;

import WayofTime.bloodmagic.meteor.MeteorRegistry;
import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.compat.multichunk.AdaptiveRefreshScheduler;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class MeteorBehavior implements HatchBehavior, MeteorResourceType.Handler {
    public static final int MAX_HEIGHT = 256;
    public static final int MAX_ALLOWED_OBSTRUCTIONS = 1;

    private final AdaptiveRefreshScheduler scheduler = new AdaptiveRefreshScheduler();
    private HatchContext context;
    private boolean canSeeSky = true;
    private BlockPos spawnPosition;

    @Nullable
    private EntityImprovedMeteor currentMeteor;

    private long revision;
    private Runnable listener;

    @Override
    public HatchBehavior newInstance() {
        return new MeteorBehavior();
    }

    @Override
    public boolean requiresTick() {
        return true;
    }

    @Override
    public void onAttach(HatchContext ctx) {
        this.context = ctx;
    }

    @Override
    public void onLoad(HatchContext ctx) {
        refreshSnapshot();
    }

    @Override
    public void onTick(HatchContext ctx) {
        if (ctx.world() == null || ctx.world().isRemote) {
            return;
        }
        if (scheduler.isRefreshDue()) {
            refreshSnapshot();
        }
    }

    @Override
    public void onUnload(HatchContext ctx) {
        currentMeteor = null;
    }

    public void refreshSnapshot() {
        scheduler.markRefreshed();
        if (context == null || context.world() == null || context.pos() == null) {
            return;
        }
        World world = context.world();
        BlockPos pos = context.pos();
        BlockPos target = pos;
        boolean skyVisible = true;
        if (!world.canSeeSky(pos)) {
            int obstructions = 0;
            for (int y = pos.getY() + 1; y <= MAX_HEIGHT; y++) {
                BlockPos check = new BlockPos(pos.getX(), y, pos.getZ());
                if (!world.isAirBlock(check)) {
                    obstructions++;
                    target = check.down();
                    if (obstructions > MAX_ALLOWED_OBSTRUCTIONS) {
                        skyVisible = false;
                        break;
                    }
                }
            }
        }
        boolean alive = currentMeteor != null && !currentMeteor.isDead;
        if (!alive) {
            currentMeteor = null;
        }
        boolean changed = skyVisible != canSeeSky || !target.equals(spawnPosition);
        canSeeSky = skyVisible;
        spawnPosition = target;
        if (changed) {
            notifyChanged();
        }
    }

    private void notifyChanged() {
        revision++;
        if (listener != null) {
            listener.run();
        }
        if (context != null) {
            context.notifyContentChanged(ResourceMask.CUSTOM);
        }
    }

    @Override
    public boolean hasAliveMeteor() {
        if (currentMeteor != null && currentMeteor.isDead) {
            currentMeteor = null;
        }
        return currentMeteor != null;
    }

    @Override
    public boolean canSeeSky() {
        return canSeeSky;
    }

    @Override
    public boolean canSpawnMeteor() {
        return !hasAliveMeteor() && canSeeSky;
    }

    @Override
    public boolean spawnMeteor(String catalystItemName) {
        if (context == null || context.world() == null || context.world().isRemote || context.pos() == null) {
            return false;
        }
        refreshSnapshot();
        if (!canSpawnMeteor()) {
            return false;
        }
        Item item = Item.getByNameOrId(catalystItemName);
        if (item == null) {
            return false;
        }
        ItemStack catalyst = new ItemStack(item);
        if (MeteorRegistry.getMeteorForItem(catalyst) == null) {
            return false;
        }
        World world = context.world();
        BlockPos pos = context.pos();
        BlockPos target = spawnPosition != null ? spawnPosition : pos;
        EntityImprovedMeteor meteor = new EntityImprovedMeteor(world, pos.getX(), pos.getZ(), target, () -> {
            currentMeteor = null;
            scheduler.recordSuccess();
            refreshSnapshot();
            notifyChanged();
        });
        meteor.setMeteorStack(catalyst);
        if (!world.spawnEntity(meteor)) {
            return false;
        }
        currentMeteor = meteor;
        scheduler.recordSuccess();
        notifyChanged();
        return true;
    }

    @Override
    public void cancelSpawnedMeteor() {
        if (currentMeteor != null) {
            currentMeteor.setDead();
            currentMeteor = null;
            notifyChanged();
        }
    }

    @Override
    public long secondsUntilNextRefresh() {
        return scheduler.secondsUntilNextRefresh();
    }

    @Override
    public long getRevision() {
        return revision;
    }

    @Override
    public void setChangeListener(Runnable callback) {
        this.listener = callback;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <H> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, H> type, List<H> out) {
        if (type == MeteorResourceType.INSTANCE) {
            out.add((H) this);
        }
    }
}
