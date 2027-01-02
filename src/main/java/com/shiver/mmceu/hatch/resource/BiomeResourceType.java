package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.network.PacketBufUtil;
import io.netty.buffer.ByteBuf;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import javax.annotation.Nullable;

public final class BiomeResourceType
        extends BaseResourceType<String, BiomeResourceType.Cost, BiomeResourceType.Detector> {

    public interface Detector extends ResourceHandler, com.shiver.mmceu.api.hatch.ChangeSource {
        @Nullable
        String activeBiomeRegistryName();

        boolean isConfigurable();

        @Nullable
        String boundBiomeRegistryName();

        void bindBiome(@Nullable String registryName);
    }

    public static String normalize(String registryName) {
        Objects.requireNonNull(registryName, "biomeRegistryName");
        String trimmed = registryName.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Biome registry name must not be empty");
        }
        return trimmed;
    }

    public BiomeResourceType() {
        super("biome", Detector.class);
    }

    public Cost cost(String biomeRegistryName) {
        return new Cost(normalize(biomeRegistryName));
    }

    public static final class Cost implements RecipeStack<Cost> {
        public final String biomeRegistryName;

        public Cost(String biomeRegistryName) {
            this.biomeRegistryName = normalize(biomeRegistryName);
        }

        @Override
        public String diagnosticName() {
            return "error.mmceu.requirement.missing.biome";
        }

        @Override
        public String displayKey() {
            return biomeRegistryName;
        }

        @Override
        public long amount() {
            return 1L;
        }

        @Override
        public Cost withAmount(long amount) {
            return this;
        }

        @Override
        public boolean sameKey(Cost other) {
            return biomeRegistryName.equals(other.biomeRegistryName);
        }
    }

    private static final class Ledger extends BaseLedger<String, Cost> {
        private final Set<String> activeBiomes = new HashSet<>();
        private String[] keys = new String[4];
        private int keyCount;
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
        public void shareInputs(BaseLedger<String, Cost> suffix) {
            Ledger inputs = (Ledger) suffix;
            if (inputs == this || inputs.shared != null) {
                throw new IllegalArgumentException("Nested shared ledger");
            }
            shared = inputs;
        }

        @Override
        public void copyLocalTo(BaseLedger<String, Cost> target) {
            Ledger copy = (Ledger) target;
            if (copy == this) return;
            copySourcesTo(copy);
            for (int i = 0; i < keyCount; i++) {
                copy.addKey(keys[i]);
            }
        }

        private void addKey(String biome) {
            if (activeBiomes.add(biome)) {
                if (keyCount == keys.length) {
                    keys = java.util.Arrays.copyOf(keys, keys.length * 2);
                }
                keys[keyCount++] = biome;
            }
        }

        void add(Detector detector) {
            if (!include(detector)) {
                return;
            }
            String active = detector.activeBiomeRegistryName();
            if (active != null && !active.isEmpty()) {
                addKey(normalize(active));
            }
        }

        @Override
        public int localKeyCount() {
            return keyCount;
        }

        @Override
        public String localKey(int index) {
            return keys[index];
        }

        @Override
        public void clear() {
            super.clear();
            activeBiomes.clear();
            java.util.Arrays.fill(keys, 0, keyCount, null);
            keyCount = 0;
            shared = null;
        }

        @Override
        public boolean isEmpty() {
            return activeBiomes.isEmpty() && (shared == null || shared.isEmpty());
        }

        @Override
        public long available(String key) {
            String normalized = normalize(key);
            if (activeBiomes.contains(normalized)) {
                return 1L;
            }
            return shared != null && shared.activeBiomes.contains(normalized) ? 1L : 0L;
        }

        @Override
        public void copyResidualsTo(ResourceLedgerView<String, Cost> target) {
            if (target == this) return;
            Ledger copy = (Ledger) target;
            copySourcesTo(copy);
            for (int i = 0; i < keyCount; i++) {
                copy.addKey(keys[i]);
            }
            if (shared != null) {
                for (int i = 0; i < shared.keyCount; i++) {
                    copy.addKey(shared.keys[i]);
                }
            }
        }

        @Override
        public boolean tryDeduct(Cost cost, int parallel) {
            return available(cost.biomeRegistryName) > 0L;
        }
    }

    @Override
    public boolean reusableInputSnapshots() {
        return true;
    }

    @Override
    public boolean tracksInputRevision(Detector handler) {
        return true;
    }

    @Override
    public void collectIndexKeys(Cost cost, Consumer<String> sink) {
        sink.accept(cost.biomeRegistryName);
    }

    @Override
    public ResourceLedgerView<String, Cost> createLedgerView() {
        return new Ledger();
    }

    @Override
    public void accumulateIntoLedger(Detector handler, ResourceLedgerView<String, Cost> view) {
        ((Ledger) view).add(handler);
    }

    @Override
    public int computeMaxInputParallel(Cost cost, int cap, ResourceLedgerView<String, Cost> view) {
        return cap > 0 && view.available(cost.biomeRegistryName) > 0L ? cap : 0;
    }

    @Override
    protected long amount(Cost cost) {
        return 1L;
    }

    @Override
    protected long stage(Detector handler, Cost cost, long requested, boolean output, TransactionLog tx) {
        if (output) {
            return 0L;
        }
        String active = handler.activeBiomeRegistryName();
        if (active == null || !normalize(active).equals(cost.biomeRegistryName)) {
            return 0L;
        }
        if (tx.find(handler, RevisionCheck.class) == null) {
            tx.record(new RevisionCheck(handler, cost.biomeRegistryName));
        }
        return requested;
    }

    private static final class RevisionCheck implements TransactionLog.Action {
        private final Detector detector;
        private final String expectedBiome;

        RevisionCheck(Detector detector, String expectedBiome) {
            this.detector = detector;
            this.expectedBiome = expectedBiome;
        }

        @Override
        public Object owner() {
            return detector;
        }

        @Override
        public void validate() {
            String active = detector.activeBiomeRegistryName();
            if (active == null || !normalize(active).equals(expectedBiome)) {
                throw new TransactionLog.TransferRejected("Biome changed during reservation");
            }
        }

        @Override
        public void commit() {
            validate();
        }

        @Override
        public void rollback() {}
    }

    @Override
    public void writeStack(ByteBuf buf, Cost cost) {
        PacketBufUtil.writeUtf8(buf, cost.biomeRegistryName);
    }

    @Override
    public Cost readStack(ByteBuf buf) {
        return new Cost(PacketBufUtil.readUtf8(buf));
    }

    @Override
    public ResourceTopFormatter<Detector> topFormatter() {
        return (detector, out) -> {
            if (detector.isConfigurable()) {
                String bound = detector.boundBiomeRegistryName();
                if (bound == null) {
                    out.accept("{*top.mmceu.detector.unbound*}");
                } else {
                    out.accept("{*top.mmceu.detector.biome*} " + bound);
                }
            }
            String active = detector.activeBiomeRegistryName();
            if (active != null && !active.isEmpty()) {
                out.accept("{*jei.tooltip.mmceu.biome*}: " + active);
            }
        };
    }
}
