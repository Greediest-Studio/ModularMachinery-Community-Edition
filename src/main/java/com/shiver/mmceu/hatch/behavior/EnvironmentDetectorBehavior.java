package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.hatch.resource.BiomeResourceType;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.DimensionResourceType;
import com.shiver.mmceu.hatch.resource.EnvironmentResourceType;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;

public final class EnvironmentDetectorBehavior {
    private EnvironmentDetectorBehavior() {}

    public static final class BiomeBehavior implements HatchBehavior, BiomeResourceType.Detector {
        private static final String TAG_BOUND_BIOME = "BoundBiome";
        private final boolean configurable;
        private HatchContext context;
        private String boundBiome;
        private String activeBiome;
        private long revision;
        private Runnable changeListener;

        public BiomeBehavior(boolean configurable) {
            this.configurable = configurable;
        }

        @Override
        public HatchBehavior newInstance() {
            return new BiomeBehavior(configurable);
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
            refresh();
        }

        @Override
        public void onTick(HatchContext ctx) {
            if (ctx.world() == null || ctx.world().isRemote) {
                return;
            }
            if (activeBiome == null || (ctx.currentTick() + ctx.pos().toLong()) % 20 == 0) {
                refresh();
            }
        }

        public void refresh() {
            String next = boundBiome;
            if (next == null && context != null && context.world() != null && context.pos() != null) {
                Biome biome = context.world().getBiome(context.pos());
                ResourceLocation reg = biome == null ? null : biome.getRegistryName();
                next = reg == null ? null : BiomeResourceType.normalize(reg.toString());
            }
            if (!Objects.equals(activeBiome, next)) {
                activeBiome = next;
                notifyChanged();
            }
        }

        private void notifyChanged() {
            revision++;
            if (changeListener != null) {
                changeListener.run();
            }
            if (context != null) {
                context.notifyContentChanged(ResourceMask.CUSTOM);
            }
        }

        @Override
        @Nullable
        public String activeBiomeRegistryName() {
            return activeBiome;
        }

        @Override
        public boolean isConfigurable() {
            return configurable;
        }

        @Override
        @Nullable
        public String boundBiomeRegistryName() {
            return boundBiome;
        }

        @Override
        public void bindBiome(@Nullable String registryName) {
            if (!configurable) {
                return;
            }
            boundBiome = registryName == null || registryName.trim().isEmpty()
                    ? null
                    : BiomeResourceType.normalize(registryName);
            refresh();
            syncBlock();
        }

        private void syncBlock() {
            if (context != null && context.world() != null && !context.world().isRemote && context.pos() != null) {
                IBlockState state = context.world().getBlockState(context.pos());
                context.world().notifyBlockUpdate(context.pos(), state, state, 3);
            }
        }

        @Override
        public long getRevision() {
            return revision;
        }

        @Override
        public void setChangeListener(Runnable callback) {
            this.changeListener = callback;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <H> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, H> type, List<H> out) {
            if (type == BuiltinResources.BIOME) {
                out.add((H) this);
            }
        }

        @Override
        public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
            if (configurable && boundBiome != null) {
                tag.setString(TAG_BOUND_BIOME, boundBiome);
            }
        }

        @Override
        public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
            if (configurable && tag.hasKey(TAG_BOUND_BIOME)) {
                String raw = tag.getString(TAG_BOUND_BIOME);
                boundBiome = raw.trim().isEmpty() ? null : BiomeResourceType.normalize(raw);
            } else {
                boundBiome = null;
            }
            refresh();
        }
    }

    public static final class DimensionBehavior implements HatchBehavior, DimensionResourceType.Detector {
        private static final String TAG_BOUND_DIMENSION = "BoundDimension";
        private final boolean configurable;
        private HatchContext context;
        private Integer boundDimension;
        private Integer activeDimension;
        private long revision;
        private Runnable changeListener;

        public DimensionBehavior(boolean configurable) {
            this.configurable = configurable;
        }

        @Override
        public HatchBehavior newInstance() {
            return new DimensionBehavior(configurable);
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
            refresh();
        }

        @Override
        public void onTick(HatchContext ctx) {
            if (ctx.world() == null || ctx.world().isRemote) {
                return;
            }
            if (activeDimension == null || (ctx.currentTick() + ctx.pos().toLong()) % 20 == 0) {
                refresh();
            }
        }

        public void refresh() {
            Integer next = boundDimension;
            if (next == null && context != null && context.world() != null && context.world().provider != null) {
                next = context.world().provider.getDimension();
            }
            if (!Objects.equals(activeDimension, next)) {
                activeDimension = next;
                notifyChanged();
            }
        }

        private void notifyChanged() {
            revision++;
            if (changeListener != null) {
                changeListener.run();
            }
            if (context != null) {
                context.notifyContentChanged(ResourceMask.CUSTOM);
            }
        }

        @Override
        public boolean hasActiveDimension() {
            return activeDimension != null;
        }

        @Override
        public int activeDimensionId() {
            return activeDimension == null ? 0 : activeDimension;
        }

        @Override
        public boolean isConfigurable() {
            return configurable;
        }

        @Override
        @Nullable
        public Integer boundDimensionId() {
            return boundDimension;
        }

        @Override
        public void bindDimension(@Nullable Integer dimensionId) {
            if (!configurable) {
                return;
            }
            boundDimension = dimensionId;
            refresh();
            syncBlock();
        }

        private void syncBlock() {
            if (context != null && context.world() != null && !context.world().isRemote && context.pos() != null) {
                IBlockState state = context.world().getBlockState(context.pos());
                context.world().notifyBlockUpdate(context.pos(), state, state, 3);
            }
        }

        @Override
        public long getRevision() {
            return revision;
        }

        @Override
        public void setChangeListener(Runnable callback) {
            this.changeListener = callback;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <H> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, H> type, List<H> out) {
            if (type == BuiltinResources.DIMENSION) {
                out.add((H) this);
            }
        }

        @Override
        public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
            if (configurable && boundDimension != null) {
                tag.setInteger(TAG_BOUND_DIMENSION, boundDimension);
            }
        }

        @Override
        public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
            if (configurable && tag.hasKey(TAG_BOUND_DIMENSION)) {
                boundDimension = tag.getInteger(TAG_BOUND_DIMENSION);
            } else {
                boundDimension = null;
            }
            refresh();
        }
    }

    public static final class SensorBehavior implements HatchBehavior, EnvironmentResourceType.Handler {
        private HatchContext context;
        private int dimension;
        private String biome;
        private int altitude;
        private long worldTime;
        private boolean daytime;
        private int moonPhase;
        private boolean raining;
        private boolean thundering;
        private boolean canSnow;
        private long revision;
        private Runnable changeListener;

        @Override
        public HatchBehavior newInstance() {
            return new SensorBehavior();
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
            refresh();
        }

        @Override
        public void onTick(HatchContext ctx) {
            if (ctx.world() == null || ctx.world().isRemote) {
                return;
            }
            if ((ctx.currentTick() + ctx.pos().toLong()) % 10 == 0) {
                refresh();
            }
        }

        public void refresh() {
            if (context == null || context.world() == null || context.pos() == null) {
                return;
            }
            World world = context.world();
            int nextDim = world.provider == null ? 0 : world.provider.getDimension();
            Biome b = world.getBiome(context.pos());
            ResourceLocation reg = b == null ? null : b.getRegistryName();
            String nextBiome = reg == null ? null : BiomeResourceType.normalize(reg.toString());
            int nextAlt = context.pos().getY();
            long nextTime = world.getWorldTime();
            boolean nextDay = world.isDaytime();
            int nextMoon = world.provider == null ? 0 : world.provider.getMoonPhase(nextTime);
            boolean nextRain =
                    world.getWorldInfo() != null && world.getWorldInfo().isRaining();
            boolean nextThunder =
                    world.getWorldInfo() != null && world.getWorldInfo().isThundering();
            boolean nextSnow = world.canSnowAt(context.pos(), false);
            boolean persistentChanged = nextDim != dimension
                    || !Objects.equals(nextBiome, biome)
                    || nextAlt != altitude
                    || nextDay != daytime
                    || nextMoon != moonPhase
                    || nextRain != raining
                    || nextThunder != thundering
                    || nextSnow != canSnow;
            // Time windows can start or end between two samples in the same second.
            boolean timeChanged = nextTime != worldTime;
            dimension = nextDim;
            biome = nextBiome;
            altitude = nextAlt;
            worldTime = nextTime;
            daytime = nextDay;
            moonPhase = nextMoon;
            raining = nextRain;
            thundering = nextThunder;
            canSnow = nextSnow;
            if (persistentChanged || timeChanged) {
                revision++;
                if (changeListener != null) {
                    changeListener.run();
                }
                context.notifyContentChanged(ResourceMask.CUSTOM);
            }
        }

        @Override
        public int dimension() {
            return dimension;
        }

        @Override
        @Nullable
        public String biomeRegistryName() {
            return biome;
        }

        @Override
        public int altitude() {
            return altitude;
        }

        @Override
        public long worldTime() {
            return worldTime;
        }

        @Override
        public boolean isDaytime() {
            return daytime;
        }

        @Override
        public int moonPhase() {
            return moonPhase;
        }

        @Override
        public boolean isRaining() {
            return raining;
        }

        @Override
        public boolean isThundering() {
            return thundering;
        }

        @Override
        public boolean canSnowAt() {
            return canSnow;
        }

        @Override
        public long getRevision() {
            return revision;
        }

        @Override
        public void setChangeListener(Runnable callback) {
            this.changeListener = callback;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <H> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, H> type, List<H> out) {
            if (type == BuiltinResources.ENVIRONMENT) {
                out.add((H) this);
            }
        }
    }
}
