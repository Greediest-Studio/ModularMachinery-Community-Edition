package com.shiver.mmceu.compat.magic.bloodmagic;

import WayofTime.bloodmagic.meteor.MeteorRegistry;
import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.compat.multichunk.AdaptiveRefreshScheduler;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

public final class MeteorBehavior implements HatchBehavior, MeteorResourceType.Handler {
    public static final int MAX_HEIGHT = 256;
    public static final int MAX_ALLOWED_OBSTRUCTIONS = 1;
    private static final String TAG_METEOR_UUID = "ActiveMeteorUuid";

    private final AdaptiveRefreshScheduler scheduler = new AdaptiveRefreshScheduler();
    private HatchContext context;
    private boolean canSeeSky = true;
    private BlockPos spawnPosition;

    @Nullable
    private EntityImprovedMeteor currentMeteor;

    @Nullable
    private UUID currentMeteorUuid;

    private boolean pendingEntityResolve;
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
        if (currentMeteorUuid != null) {
            pendingEntityResolve = true;
        }
        refreshSnapshot();
    }

    @Override
    public void onTick(HatchContext ctx) {
        if (ctx.world() == null || ctx.world().isRemote) {
            return;
        }
        if (pendingEntityResolve) {
            pendingEntityResolve = false;
            refreshSnapshot();
            return;
        }
        if (scheduler.isRefreshDue()) {
            refreshSnapshot();
        }
    }

    @Override
    public void onUnload(HatchContext ctx) {
        // Retain currentMeteorUuid for persistence across chunk reloads, but drop direct entity ref
        currentMeteor = null;
    }

    void onMeteorFinished(UUID meteorId) {
        if (meteorId != null && meteorId.equals(currentMeteorUuid)) {
            currentMeteor = null;
            currentMeteorUuid = null;
            scheduler.recordSuccess();
            refreshSnapshot();
            notifyChanged();
        }
    }

    @Nullable
    private EntityImprovedMeteor resolveMeteor() {
        if (currentMeteor != null) {
            if (!currentMeteor.isDead) {
                return currentMeteor;
            }
            currentMeteor = null;
            currentMeteorUuid = null;
            pendingEntityResolve = false;
            return null;
        }
        if (currentMeteorUuid != null
                && !pendingEntityResolve
                && context != null
                && context.world() instanceof WorldServer server) {
            Entity entity = server.getEntityFromUuid(currentMeteorUuid);
            if (entity instanceof EntityImprovedMeteor meteor && !meteor.isDead) {
                currentMeteor = meteor;
                return meteor;
            }
            currentMeteorUuid = null;
        }
        return null;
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
        if (!world.canSeeSky(pos.up())) {
            int obstructions = 0;
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(pos.getX(), pos.getY() + 1, pos.getZ());
            for (int y = pos.getY() + 1; y <= MAX_HEIGHT; y++) {
                cursor.setY(y);
                if (!world.isAirBlock(cursor)) {
                    obstructions++;
                    target = new BlockPos(pos.getX(), y - 1, pos.getZ());
                    if (obstructions > MAX_ALLOWED_OBSTRUCTIONS) {
                        skyVisible = false;
                        break;
                    }
                }
            }
        }
        boolean wasAlive = currentMeteor != null || currentMeteorUuid != null;
        boolean alive = hasAliveMeteor();
        boolean changed = skyVisible != canSeeSky || !target.equals(spawnPosition) || wasAlive != alive;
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
        if (pendingEntityResolve && currentMeteorUuid != null) {
            return true;
        }
        return resolveMeteor() != null;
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
    public boolean isValidCatalyst(String catalystItemName) {
        ItemStack catalyst = MeteorResourceType.parseCatalystStack(catalystItemName);
        return !catalyst.isEmpty() && MeteorRegistry.getMeteorForItem(catalyst) != null;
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
        ItemStack catalyst = MeteorResourceType.parseCatalystStack(catalystItemName);
        if (catalyst.isEmpty() || MeteorRegistry.getMeteorForItem(catalyst) == null) {
            return false;
        }
        World world = context.world();
        BlockPos pos = context.pos();
        BlockPos target = spawnPosition != null ? spawnPosition : pos;
        EntityImprovedMeteor meteor =
                new EntityImprovedMeteor(world, pos.getX() + 0.5D, pos.getZ() + 0.5D, target, pos, () -> {
                    currentMeteor = null;
                    currentMeteorUuid = null;
                    scheduler.recordSuccess();
                    refreshSnapshot();
                    notifyChanged();
                });
        meteor.setMeteorStack(catalyst);
        if (!world.spawnEntity(meteor)) {
            return false;
        }
        currentMeteor = meteor;
        currentMeteorUuid = meteor.getUniqueID();
        scheduler.recordSuccess();
        notifyChanged();
        return true;
    }

    @Override
    public void cancelSpawnedMeteor() {
        EntityImprovedMeteor meteor = resolveMeteor();
        if (meteor != null) {
            currentMeteor = null;
            currentMeteorUuid = null;
            meteor.setDead();
            notifyChanged();
        } else if (currentMeteorUuid != null) {
            currentMeteorUuid = null;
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

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        if (currentMeteorUuid != null) {
            tag.setUniqueId(TAG_METEOR_UUID, currentMeteorUuid);
        }
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        currentMeteor = null;
        currentMeteorUuid = tag.hasUniqueId(TAG_METEOR_UUID) ? tag.getUniqueId(TAG_METEOR_UUID) : null;
        pendingEntityResolve = currentMeteorUuid != null;
    }
}
