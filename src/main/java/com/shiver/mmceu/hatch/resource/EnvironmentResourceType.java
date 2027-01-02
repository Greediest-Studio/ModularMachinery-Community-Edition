package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.network.PacketBufUtil;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class EnvironmentResourceType
        extends BaseResourceType<String, EnvironmentRequirementStack, EnvironmentResourceType.Handler> {
    public static final String KEY = "env";

    public interface Handler extends EnvironmentRequirementStack.Sensor, ResourceHandler, ChangeSource {}

    public EnvironmentResourceType() {
        super("environment", Handler.class);
    }

    private static final class Reading implements EnvironmentRequirementStack.Sensor {
        private final int dimension;
        private final String biomeRegistryName;
        private final int altitude;
        private final long worldTime;
        private final boolean isDaytime;
        private final int moonPhase;
        private final boolean isRaining;
        private final boolean isThundering;
        private final boolean canSnowAt;

        Reading(Handler sensor) {
            dimension = sensor.dimension();
            biomeRegistryName = sensor.biomeRegistryName();
            altitude = sensor.altitude();
            worldTime = sensor.worldTime();
            isDaytime = sensor.isDaytime();
            moonPhase = sensor.moonPhase();
            isRaining = sensor.isRaining();
            isThundering = sensor.isThundering();
            canSnowAt = sensor.canSnowAt();
        }

        @Override
        public int dimension() {
            return dimension;
        }

        @Override
        public String biomeRegistryName() {
            return biomeRegistryName;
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
            return isDaytime;
        }

        @Override
        public int moonPhase() {
            return moonPhase;
        }

        @Override
        public boolean isRaining() {
            return isRaining;
        }

        @Override
        public boolean isThundering() {
            return isThundering;
        }

        @Override
        public boolean canSnowAt() {
            return canSnowAt;
        }
    }

    private static final class Ledger extends BaseLedger<String, EnvironmentRequirementStack> {
        private final List<Reading> sensors = new ArrayList<>(1);
        private Ledger shared;

        @Override
        public boolean supportsSharedInputs() {
            return true;
        }

        @Override
        public Ledger sharedInputs() {
            return shared;
        }

        @Override
        public void shareInputs(BaseLedger<String, EnvironmentRequirementStack> suffix) {
            Ledger inputs = (Ledger) suffix;
            if (inputs == this || inputs.shared != null) {
                throw new IllegalArgumentException("Nested shared ledger");
            }
            shared = inputs;
        }

        @Override
        public void copyLocalTo(BaseLedger<String, EnvironmentRequirementStack> target) {
            Ledger copy = (Ledger) target;
            if (copy == this) return;
            copySourcesTo(copy);
            copy.sensors.addAll(sensors);
        }

        void add(Handler sensor) {
            if (include(sensor)) {
                sensors.add(new Reading(sensor));
            }
        }

        boolean matchesAny(EnvironmentRequirementStack req) {
            for (Reading sensor : sensors) {
                if (req.matches(sensor)) {
                    return true;
                }
            }
            return shared != null && shared.matchesAny(req);
        }

        @Override
        public int localKeyCount() {
            return sensors.isEmpty() ? 0 : 1;
        }

        @Override
        public String localKey(int index) {
            return KEY;
        }

        @Override
        public void clear() {
            super.clear();
            sensors.clear();
            shared = null;
        }

        @Override
        public boolean isEmpty() {
            return sensors.isEmpty() && (shared == null || shared.isEmpty());
        }

        @Override
        public long available(String key) {
            return isEmpty() ? 0L : 1L;
        }

        @Override
        public void copyResidualsTo(ResourceLedgerView<String, EnvironmentRequirementStack> target) {
            if (target == this) return;
            Ledger copy = (Ledger) target;
            copySourcesTo(copy);
            copy.sensors.addAll(sensors);
            if (shared != null) {
                copy.sensors.addAll(shared.sensors);
            }
        }

        @Override
        public boolean tryDeduct(EnvironmentRequirementStack cost, int parallel) {
            return matchesAny(cost);
        }
    }

    @Override
    public boolean reusableInputSnapshots() {
        return true;
    }

    @Override
    public boolean tracksInputRevision(Handler handler) {
        return true;
    }

    @Override
    public void collectIndexKeys(EnvironmentRequirementStack cost, Consumer<String> sink) {
        sink.accept(KEY);
    }

    @Override
    public ResourceLedgerView<String, EnvironmentRequirementStack> createLedgerView() {
        return new Ledger();
    }

    @Override
    public void accumulateIntoLedger(Handler handler, ResourceLedgerView<String, EnvironmentRequirementStack> view) {
        ((Ledger) view).add(handler);
    }

    @Override
    public int computeMaxInputParallel(
            EnvironmentRequirementStack cost, int cap, ResourceLedgerView<String, EnvironmentRequirementStack> view) {
        return cap > 0 && ((Ledger) view).matchesAny(cost) ? cap : 0;
    }

    @Override
    protected long amount(EnvironmentRequirementStack cost) {
        return 1L;
    }

    @Override
    protected long stage(
            Handler handler, EnvironmentRequirementStack cost, long requested, boolean output, TransactionLog tx) {
        if (output || !cost.matches(handler)) {
            return 0L;
        }
        tx.record(new TransactionLog.Action() {
            @Override
            public void validate() {
                if (!cost.matches(handler)) {
                    throw new TransactionLog.TransferRejected("Environment condition no longer satisfied");
                }
            }

            @Override
            public void commit() {
                validate();
            }

            @Override
            public void rollback() {}
        });
        return requested;
    }

    @Override
    public void writeStack(ByteBuf buf, EnvironmentRequirementStack cost) {
        buf.writeByte(cost.kind.ordinal());
        buf.writeInt(cost.begin);
        buf.writeInt(cost.end);
        buf.writeInt(cost.intValues.length);
        for (int v : cost.intValues) {
            buf.writeInt(v);
        }
        buf.writeInt(cost.biomes.size());
        for (String b : cost.biomes) {
            PacketBufUtil.writeUtf8(buf, b);
        }
        PacketBufUtil.writeUtf8(buf, cost.biomeType == null ? "" : cost.biomeType);
        buf.writeByte(cost.weather == null ? -1 : cost.weather.ordinal());
    }

    @Override
    public EnvironmentRequirementStack readStack(ByteBuf buf) {
        EnvironmentRequirementStack.Kind[] kinds = EnvironmentRequirementStack.Kind.values();
        int kindOrd = buf.readByte();
        if (kindOrd < 0 || kindOrd >= kinds.length) {
            throw new IllegalArgumentException("Invalid environment kind ordinal: " + kindOrd);
        }
        EnvironmentRequirementStack.Kind kind = kinds[kindOrd];
        int begin = buf.readInt();
        int end = buf.readInt();
        int intCount = buf.readInt();
        if (intCount < 0 || intCount > 1024) {
            throw new IllegalArgumentException("Invalid environment int array length: " + intCount);
        }
        int[] ints = new int[intCount];
        for (int i = 0; i < intCount; i++) {
            ints[i] = buf.readInt();
        }
        int biomeCount = buf.readInt();
        if (biomeCount < 0 || biomeCount > 4096) {
            throw new IllegalArgumentException("Invalid environment biome list length: " + biomeCount);
        }
        List<String> biomes = new ArrayList<>(biomeCount);
        for (int i = 0; i < biomeCount; i++) {
            biomes.add(PacketBufUtil.readUtf8(buf));
        }
        String biomeType = PacketBufUtil.readUtf8(buf);
        byte weatherOrd = buf.readByte();
        return switch (kind) {
            case ALTITUDE -> EnvironmentRequirementStack.altitude(begin, end);
            case TIME -> EnvironmentRequirementStack.time(begin, end);
            case DIMENSION -> EnvironmentRequirementStack.dimensions(ints);
            case MOON_PHASE -> EnvironmentRequirementStack.moonPhases(ints);
            case BIOME -> EnvironmentRequirementStack.biomes(biomes, biomeType.isEmpty() ? null : biomeType);
            case WEATHER -> {
                EnvironmentRequirementStack.Weather[] weathers = EnvironmentRequirementStack.Weather.values();
                if (weatherOrd < 0 || weatherOrd >= weathers.length) {
                    throw new IllegalArgumentException("Invalid environment weather ordinal: " + weatherOrd);
                }
                yield EnvironmentRequirementStack.weather(weathers[weatherOrd]);
            }
        };
    }

    @Override
    public ResourceTopFormatter<Handler> topFormatter() {
        return (sensor, out) -> {
            out.accept("{*jei.tooltip.mmceu.dimension*}: " + sensor.dimension());
            String biome = sensor.biomeRegistryName();
            if (biome != null && !biome.isEmpty()) {
                out.accept("{*jei.tooltip.mmceu.biome*}: " + biome);
            }
        };
    }
}
