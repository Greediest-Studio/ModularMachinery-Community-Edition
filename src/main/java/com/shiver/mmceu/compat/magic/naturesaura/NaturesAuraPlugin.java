package com.shiver.mmceu.compat.magic.naturesaura;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import de.ellpeck.naturesaura.api.NaturesAuraAPI;
import de.ellpeck.naturesaura.api.aura.chunk.IAuraChunk;
import de.ellpeck.naturesaura.api.aura.container.BasicAuraContainer;
import de.ellpeck.naturesaura.api.aura.container.IAuraContainer;
import de.ellpeck.naturesaura.api.aura.type.IAuraType;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.capabilities.Capability;

public final class NaturesAuraPlugin implements ICompatPlugin {
    public static final int MAX_AURA = 500_000;
    public static final int WORLD_RADIUS = 20;
    public static final int MAX_RELEASE_PER_TICK = 8_000;

    @Override
    public String modId() {
        return "naturesaura";
    }

    @Override
    public void registerResources(ResourceTypeRegistry resources) {
        if (resources.ordinalOf(AuraResourceType.INSTANCE) < 0) {
            resources.register(AuraResourceType.INSTANCE);
        }
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        HatchSpec.Builder input = HatchSpec.builder("aura_input")
                .role(HatchRole.INPUT)
                .fixedRole()
                .translucent(true)
                .strength(4.0F, 10.0F)
                .model("aurainputhatch")
                .resource(AuraResourceType.INSTANCE)
                .guiSchema(HatchGuiSchema.none())
                .behavior(() -> new AuraHatchBehavior(true));
        GroupInputBehavior.addTo(input);
        registry.register(input.build());

        registry.register(HatchSpec.builder("aura_output")
                .role(HatchRole.OUTPUT)
                .fixedRole()
                .translucent(true)
                .strength(4.0F, 10.0F)
                .model("auraoutputhatch")
                .resource(AuraResourceType.INSTANCE)
                .guiSchema(HatchGuiSchema.none())
                .behavior(() -> new AuraHatchBehavior(false))
                .build());
    }

    public static final class AuraHatchBehavior implements HatchBehavior, AuraResourceType.Handler {
        private final boolean input;
        private final BasicAuraContainer container = new BasicAuraContainer(null, MAX_AURA);
        private final IAuraContainer exposedContainer;
        private HatchContext context;
        private long revision;
        private Runnable listener;
        private boolean lastSyncedNonEmpty;
        private int idleScanCooldown;

        public AuraHatchBehavior(boolean input) {
            this.input = input;
            this.exposedContainer = new IAuraContainer() {
                @Override
                public int storeAura(int amountToStore, boolean simulate) {
                    if (!input) {
                        return 0;
                    }
                    int moved = container.storeAura(amountToStore, simulate);
                    if (!simulate && moved != 0) {
                        markUpdated();
                    }
                    return moved;
                }

                @Override
                public int drainAura(int amountToDrain, boolean simulate) {
                    if (input) {
                        return 0;
                    }
                    int moved = container.drainAura(amountToDrain, simulate);
                    if (!simulate && moved != 0) {
                        markUpdated();
                    }
                    return moved;
                }

                @Override
                public int getStoredAura() {
                    return container.getStoredAura();
                }

                @Override
                public int getMaxAura() {
                    return container.getMaxAura();
                }

                @Override
                public int getAuraColor() {
                    return container.getAuraColor();
                }

                @Override
                public boolean isAcceptableType(IAuraType type) {
                    return container.isAcceptableType(type);
                }
            };
        }

        public IAuraContainer capabilityContainer() {
            return exposedContainer;
        }

        @Override
        public HatchBehavior newInstance() {
            return new AuraHatchBehavior(input);
        }

        @Override
        public boolean requiresTick() {
            return true;
        }

        @Override
        public void onAttach(HatchContext ctx) {
            this.context = ctx;
        }

        private void markUpdated() {
            revision++;
            if (listener != null) {
                listener.run();
            }
            if (context != null) {
                context.notifyContentChanged(ResourceMask.CUSTOM);
            }
        }

        @Override
        public void onTick(HatchContext ctx) {
            World world = ctx.world();
            if (world == null || world.isRemote || ctx.pos() == null) {
                return;
            }
            if (input) {
                pullFromWorld(world, ctx.pos());
            } else {
                releaseToWorld(world, ctx.pos());
            }
            if (world.getTotalWorldTime() % 10L == 0L) {
                boolean nonEmpty = container.getStoredAura() > 0;
                if (nonEmpty != lastSyncedNonEmpty) {
                    lastSyncedNonEmpty = nonEmpty;
                    IBlockState state = world.getBlockState(ctx.pos());
                    world.notifyBlockUpdate(ctx.pos(), state, state, 3);
                }
            }
        }

        @Override
        public void onClientTick(HatchContext ctx) {
            World world = ctx.world();
            if (world == null || !world.isRemote || ctx.pos() == null) {
                return;
            }
            if (container.getStoredAura() > 0
                    && !world.getBlockState(ctx.pos().up()).isOpaqueCube()
                    && world.rand.nextFloat() >= 0.7F) {
                IAuraType type = IAuraType.forWorld(world);
                NaturesAuraAPI.instance()
                        .spawnMagicParticle(
                                ctx.pos().getX() + 0.5 + world.rand.nextGaussian() * 0.25,
                                ctx.pos().getY() + 1.0,
                                ctx.pos().getZ() + 0.5 + world.rand.nextGaussian() * 0.25,
                                0.0,
                                0.05 + world.rand.nextFloat() * 0.05,
                                0.0,
                                type.getColor(),
                                1.5F,
                                30,
                                0.0F,
                                false,
                                true);
            }
        }

        private void pullFromWorld(World world, BlockPos pos) {
            if (idleScanCooldown > 0) {
                idleScanCooldown--;
                return;
            }
            float ratio = (float) container.getStoredAura() / (float) MAX_AURA;
            double mult;
            if (ratio > 0.6F) {
                mult = 1.1 - ratio;
            } else if (ratio > 0.4F) {
                mult = 2.0 * (1.1 - ratio);
            } else if (ratio > 0.2F) {
                mult = 5.0 * (1.1 - ratio);
            } else {
                mult = 8.0;
            }
            int desired = (int) (800.0 * mult);
            int canStore = container.storeAura(desired, true);
            if (canStore <= 0 || !container.isAcceptableType(IAuraType.forWorld(world))) {
                idleScanCooldown = 10;
                return;
            }
            int available = IAuraChunk.getAuraInArea(world, pos, WORLD_RADIUS);
            int toDrain = Math.min(available, canStore);
            if (toDrain > 0) {
                forceDrainWorld(toDrain);
                container.storeAura(toDrain, false);
                markUpdated();
            } else {
                idleScanCooldown = 10;
            }
        }

        private void releaseToWorld(World world, BlockPos pos) {
            int stored = container.getStoredAura();
            if (stored <= 0 || !container.isAcceptableType(IAuraType.forWorld(world))) {
                return;
            }
            int toRelease = Math.min(stored, MAX_RELEASE_PER_TICK);
            BlockPos spot = IAuraChunk.getLowestSpot(world, pos, WORLD_RADIUS, pos);
            IAuraChunk.getAuraChunk(world, spot).storeAura(spot, toRelease);
            container.drainAura(toRelease, false);
            markUpdated();
        }

        @Override
        public int storedAura() {
            return container.getStoredAura();
        }

        @Override
        public int maxAura() {
            return container.getMaxAura();
        }

        @Override
        public long amount() {
            return storedAura();
        }

        @Override
        public long capacity() {
            return maxAura();
        }

        @Override
        public String unit() {
            return "aura";
        }

        @Override
        public int drainBuffered(int amount, boolean simulate) {
            int moved = container.drainAura(amount, simulate);
            if (!simulate && moved != 0) {
                markUpdated();
            }
            return moved;
        }

        @Override
        public int storeBuffered(int amount, boolean simulate) {
            int moved = container.storeAura(amount, simulate);
            if (!simulate && moved != 0) {
                markUpdated();
            }
            return moved;
        }

        @Override
        public boolean canForceDrain() {
            return input;
        }

        @Override
        @Nullable
        public Object forceDrainWorldAt(int amount) {
            if (amount <= 0 || context == null || context.world() == null || context.pos() == null) {
                return null;
            }
            World world = context.world();
            BlockPos pos = context.pos();
            BlockPos spot = IAuraChunk.getHighestSpot(world, pos, WORLD_RADIUS, pos);
            IAuraChunk.getAuraChunk(world, spot).drainAura(spot, amount);
            return spot;
        }

        @Override
        public void forceDrainWorld(int amount) {
            forceDrainWorldAt(amount);
        }

        @Override
        public Runnable storeWorldWithUndo(int amount) {
            if (context == null || context.world() == null || context.pos() == null) {
                throw new TransactionLog.TransferRejected("Aura output hatch detached");
            }
            World world = context.world();
            BlockPos pos = context.pos();
            BlockPos spot = IAuraChunk.getLowestSpot(world, pos, WORLD_RADIUS, pos);
            return storeAt(IAuraChunk.getAuraChunk(world, spot), spot, amount);
        }

        static Runnable storeAt(@Nullable IAuraChunk chunk, BlockPos destination, int amount) {
            if (chunk == null) throw new TransactionLog.TransferRejected("Missing world aura storage");
            BlockPos spot = destination.toImmutable();
            int stored = chunk.storeAura(spot, amount, false, false);
            if (stored != amount) {
                if (stored > 0) chunk.drainAura(spot, stored);
                throw new TransactionLog.TransferRejected("Incomplete world aura store");
            }
            return () -> chunk.drainAura(spot, stored);
        }

        @Override
        public void forceRestoreWorldAt(int amount, @Nullable Object spotObj) {
            if (amount <= 0 || context == null || context.world() == null || context.pos() == null) {
                return;
            }
            World world = context.world();
            BlockPos pos = context.pos();
            BlockPos spot =
                    spotObj instanceof BlockPos saved ? saved : IAuraChunk.getLowestSpot(world, pos, WORLD_RADIUS, pos);
            IAuraChunk.getAuraChunk(world, spot).storeAura(spot, amount, false, false);
        }

        @Override
        public void forceRestoreWorld(int amount) {
            forceRestoreWorldAt(amount, null);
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
            if (type == AuraResourceType.INSTANCE) {
                out.add((H) this);
            }
        }

        @Nullable
        @Override
        public <T> T getCapability(HatchContext ctx, Capability<T> cap, @Nullable EnumFacing facing) {
            if (cap != null && cap == NaturesAuraAPI.capAuraContainer) {
                return NaturesAuraAPI.capAuraContainer.cast(exposedContainer);
            }
            return null;
        }

        @Override
        public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
            container.writeNBT(tag);
        }

        @Override
        public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
            container.readNBT(tag);
            lastSyncedNonEmpty = container.getStoredAura() > 0;
            revision++;
        }
    }
}
