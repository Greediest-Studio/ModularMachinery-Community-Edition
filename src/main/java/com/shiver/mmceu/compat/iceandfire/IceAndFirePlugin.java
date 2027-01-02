package com.shiver.mmceu.compat.iceandfire;

import com.github.alexthe666.iceandfire.entity.EntityDragonBase;
import com.github.alexthe666.iceandfire.item.IafItemRegistry;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.compat.magic.MagicBuffer;
import com.shiver.mmceu.compat.magic.MagicPlugin;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import com.shiver.mmceu.compat.multichunk.AdaptiveRefreshScheduler;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.registry.GameRegistry;

public final class IceAndFirePlugin extends MagicPlugin {
    public IceAndFirePlugin() {
        super("iceandfire");
    }

    @Override
    public void registerResources(com.shiver.mmceu.core.registry.ResourceTypeRegistry registry) {
        if (registry.ordinalOf(com.shiver.mmceu.compat.multichunk.CompatResourceTypes.DRAGON_BREATH) < 0) {
            registry.register(com.shiver.mmceu.compat.multichunk.CompatResourceTypes.DRAGON_BREATH);
        }
    }

    @Override
    public void registerTiles(HatchRegistry hatches) {
        registerTiles();
    }

    public static void registerTiles() {
        ResourceLocation id = new ResourceLocation("mmceu", "dragon_breath_input");
        BlockHatch.registerBlockFactory(id, BlockDragonBreathHatch::new);
        BlockHatch.registerFactory(id, TileDragonBreathHatch::new);
        GameRegistry.registerTileEntity(TileDragonBreathHatch.class, id);
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        MagicResourceType type = com.shiver.mmceu.compat.multichunk.CompatResourceTypes.DRAGON_BREATH;
        long capacity = Math.max(1L, MMCEUConfig.current.hatches.dragonBreathCapacity);
        HatchSpec.Builder spec = HatchSpec.builder("dragon_breath_input")
                .role(HatchRole.INPUT)
                .fixedRole()
                .strength(2.0F, 10.0F)
                .model("blockdragonbreathinput", "dragon_type=empty", "blockdragonbreathinput_empty")
                .resource(type)
                .guiSchema(HatchGuiSchema.none())
                .tooltip("tooltip.mmceu.dragonbreath")
                .behavior(StorageBehaviors.custom(type, () -> type.createBuffer(capacity), MagicBuffer.CODEC))
                .behavior(DragonBreathBehavior::new);
        GroupInputBehavior.addTo(spec);
        registry.register(spec.build());
    }

    public static final class DragonBreathBehavior extends Exchange {
        private static final int BREATHING_TICKS = 160;
        private static final double LURE_RADIUS = 50.0D;
        private static final double DRAGON_BURN_MAX_DIST_SQ = 300.0D;
        private final AdaptiveRefreshScheduler scheduler = new AdaptiveRefreshScheduler();
        private final Map<UUID, Long> luredUntilTick = new HashMap<>();
        private HatchContext context;
        private DragonBreathType type = DragonBreathType.EMPTY;
        private boolean typeLocked;

        @Override
        public void onAttach(HatchContext ctx) {
            super.onAttach(ctx);
            this.context = ctx;
        }

        public DragonBreathType type() {
            return type;
        }

        public boolean isTypeLocked() {
            return typeLocked;
        }

        public long charges() {
            return buffer == null ? 0L : buffer.amount();
        }

        public long capacity() {
            return buffer == null ? 0L : buffer.capacity();
        }

        public boolean isFull() {
            return buffer == null || buffer.space() <= 0L;
        }

        public long secondsUntilNextRefresh() {
            return scheduler.secondsUntilNextRefresh();
        }

        @Override
        public void onTick(HatchContext ctx) {
            if (ctx.world() == null || ctx.world().isRemote) {
                return;
            }
            // If recipe consumed all charges and hatch is unlocked, reset visual state to EMPTY
            if (!typeLocked && type != DragonBreathType.EMPTY && charges() <= 0L) {
                type = DragonBreathType.EMPTY;
                syncBlockState(ctx);
            }
            if (scheduler.isRefreshDue()) {
                scheduler.markRefreshed();
                lureDragons();
            }
        }

        @Override
        protected void exchange(HatchContext ctx, boolean input) {
            lureDragons();
        }

        @Override
        public void onUnload(HatchContext ctx) {
            luredUntilTick.clear();
        }

        @Override
        public void onBroken(HatchContext ctx) {
            luredUntilTick.clear();
        }

        public void lureDragons() {
            if (context == null || context.world() == null || context.world().isRemote || context.pos() == null) {
                return;
            }
            World world = context.world();
            BlockPos pos = context.pos();
            long now = world.getTotalWorldTime();
            AxisAlignedBB box = new AxisAlignedBB(
                    pos.getX() - LURE_RADIUS,
                    pos.getY() - LURE_RADIUS,
                    pos.getZ() - LURE_RADIUS,
                    pos.getX() + LURE_RADIUS,
                    pos.getY() + LURE_RADIUS,
                    pos.getZ() + LURE_RADIUS);
            List<EntityDragonBase> dragons = world.getEntitiesWithinAABB(EntityDragonBase.class, box);
            java.util.Set<UUID> seen = new java.util.HashSet<>(dragons.size());
            boolean full = isFull();
            for (EntityDragonBase dragon : dragons) {
                UUID id = dragon.getUniqueID();
                seen.add(id);
                if (dragon.burningTarget != null && !dragon.burningTarget.equals(pos)) {
                    continue;
                }
                if (full
                        || dragon.isDead
                        || dragon.isSleeping()
                        || dragon.getDistanceSq(pos) >= DRAGON_BURN_MAX_DIST_SQ) {
                    resetBurningTarget(dragon, pos);
                    luredUntilTick.remove(id);
                    continue;
                }
                if (type != DragonBreathType.EMPTY
                        && dragon.dragonType != null
                        && !dragon.dragonType.getName().equalsIgnoreCase(type.getName())) {
                    resetBurningTarget(dragon, pos);
                    luredUntilTick.remove(id);
                    continue;
                }
                Long deadline = luredUntilTick.get(id);
                if (deadline == null) {
                    luredUntilTick.put(id, now + BREATHING_TICKS);
                    dragon.burningTarget = pos;
                } else if (now < deadline) {
                    dragon.burningTarget = pos;
                } else {
                    resetBurningTarget(dragon, pos);
                    luredUntilTick.remove(id);
                }
            }
            luredUntilTick.keySet().retainAll(seen);
        }

        private void resetBurningTarget(EntityDragonBase dragon, BlockPos pos) {
            if (pos.equals(dragon.burningTarget)) {
                dragon.burningTarget = null;
                dragon.setBreathingFire(false);
            }
        }

        public void onHitWithFlame(DragonBreathType flameType) {
            if (flameType == null || flameType == DragonBreathType.EMPTY || buffer == null) {
                return;
            }
            if (context != null && context.world() != null && context.world().isRemote) {
                return;
            }
            if (isFull() || (type != DragonBreathType.EMPTY && type != flameType)) {
                return;
            }
            type = flameType;
            buffer.fill(flameType.getName(), 1L, false);
            scheduler.recordSuccess();
            if (context != null) {
                syncBlockState(context);
                context.notifyContentChanged(ResourceMask.CUSTOM);
            }
            if (isFull()) {
                lureDragons();
            }
        }

        @Nullable
        public DragonBreathType applyRightClick(ItemStack held) {
            if (held == null || held.isEmpty()) {
                if (type == DragonBreathType.EMPTY && !typeLocked) {
                    return null;
                }
                typeLocked = false;
                if (charges() <= 0L) {
                    type = DragonBreathType.EMPTY;
                }
                if (context != null) {
                    syncBlockState(context);
                    context.notifyContentChanged(ResourceMask.CONTROL);
                }
                lureDragons();
                return null;
            }
            DragonBreathType heart = heartToType(held.getItem());
            if (heart == null) {
                return type == DragonBreathType.EMPTY ? null : type;
            }
            if (type != DragonBreathType.EMPTY && charges() > 0L && type != heart) {
                // Reject locking to a different breath type while charges of another type remain
                return DragonBreathType.EMPTY;
            }
            type = heart;
            typeLocked = true;
            if (context != null) {
                syncBlockState(context);
                context.notifyContentChanged(ResourceMask.CONTROL);
            }
            lureDragons();
            return type;
        }

        @Nullable
        private static DragonBreathType heartToType(Item item) {
            if (item == IafItemRegistry.fire_dragon_heart) {
                return DragonBreathType.FIRE;
            }
            if (item == IafItemRegistry.ice_dragon_heart) {
                return DragonBreathType.ICE;
            }
            if (item == IafItemRegistry.lightning_dragon_heart) {
                return DragonBreathType.LIGHTNING;
            }
            return null;
        }

        @Override
        public EnumActionResult onActivated(HatchContext ctx, EntityPlayer player, EnumHand hand) {
            ItemStack held = player.getHeldItem(hand);
            boolean empty = held.isEmpty();
            DragonBreathType heart = empty ? null : heartToType(held.getItem());
            if (!empty && heart == null) {
                return EnumActionResult.PASS;
            }
            if (ctx.world() != null && !ctx.world().isRemote) {
                DragonBreathType result = applyRightClick(held);
                if (result == null) {
                    player.sendMessage(new TextComponentTranslation("message.mmceu.dragonbreathhatch.unlocked"));
                } else if (result != DragonBreathType.EMPTY) {
                    player.sendMessage(new TextComponentTranslation(
                            "message.mmceu.dragonbreathhatch.locked",
                            new TextComponentTranslation("dragon.type." + result.getName())));
                }
            }
            return EnumActionResult.SUCCESS;
        }

        private void syncBlockState(HatchContext ctx) {
            World world = ctx.world();
            BlockPos pos = ctx.pos();
            if (world == null || world.isRemote || pos == null) {
                return;
            }
            IBlockState state = world.getBlockState(pos);
            if (state.getBlock() instanceof BlockDragonBreathHatch
                    && state.getValue(BlockDragonBreathHatch.DRAGON_TYPE) != type) {
                world.setBlockState(pos, state.withProperty(BlockDragonBreathHatch.DRAGON_TYPE, type), 3);
            } else {
                world.notifyBlockUpdate(pos, state, state, 3);
            }
        }

        @Override
        public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
            tag.setBoolean("typeLocked", typeLocked);
            tag.setString("type", type.name());
        }

        @Override
        public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
            typeLocked = tag.getBoolean("typeLocked");
            type = DragonBreathType.parse(tag.getString("type"));
            if (type == DragonBreathType.EMPTY && buffer != null && buffer.amount() > 0L) {
                for (DragonBreathType candidate :
                        new DragonBreathType[] {DragonBreathType.FIRE, DragonBreathType.ICE, DragonBreathType.LIGHTNING
                        }) {
                    if (buffer.stored(candidate.getName()) > 0L) {
                        type = candidate;
                        break;
                    }
                }
            }
        }
    }
}
