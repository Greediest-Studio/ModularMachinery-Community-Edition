package com.shiver.mmceu.compat.embers;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import io.netty.buffer.ByteBuf;
import java.math.BigDecimal;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import teamroots.embers.api.power.IEmberCapability;
import teamroots.embers.power.DefaultEmberCapability;

public final class EmberResourceType
        implements ResourceType<String, EmberResourceType.Cost, EmberResourceType.Storage> {
    public static final String KEY = "ember";
    public static final EmberResourceType INSTANCE = new EmberResourceType();
    private static final ResourceLocation ID = new ResourceLocation(MMCEUConstants.MODID, "ember");

    private EmberResourceType() {}

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public Class<Storage> handlerClass() {
        return Storage.class;
    }

    public Cost cost(double ember) {
        return new Cost(ember, EmbersTier.minimumFor(ember));
    }

    public static final class Cost implements RecipeStack<Cost> {
        public final double ember;
        public final EmbersTier minTier;

        public Cost(double ember, EmbersTier minTier) {
            if (!Double.isFinite(ember) || ember < 0.0D) {
                throw new IllegalArgumentException("Ember amount must be finite and >= 0");
            }
            this.ember = ember;
            this.minTier = minTier == null ? EmbersTier.minimumFor(ember) : minTier;
        }

        @Override
        public String diagnosticName() {
            return "craftcheck.failure.mmceu.ember.input";
        }

        @Override
        public String displayKey() {
            return KEY;
        }

        @Override
        public String displayAmount() {
            return BigDecimal.valueOf(ember).stripTrailingZeros().toPlainString();
        }

        @Override
        public long amount() {
            return (long) Math.ceil(ember);
        }

        @Override
        public Cost withAmount(long next) {
            double val = (double) Math.max(0L, next);
            return new Cost(val, EmbersTier.minimumFor(val));
        }

        @Override
        public boolean sameKey(Cost other) {
            return minTier == other.minTier;
        }
    }

    public static final class Storage implements ResourceHandler, ResourceHandler.Gauge, ChangeSource {
        private final EmbersTier tier;
        private final DefaultEmberCapability capability;
        private long revision;
        private Runnable listener;

        public Storage(EmbersTier tier) {
            this.tier = tier;
            this.capability = new DefaultEmberCapability() {
                @Override
                public boolean acceptsVolatile() {
                    return tier.acceptsVolatile();
                }

                @Override
                public double addAmount(double value, boolean doAdd) {
                    double added = super.addAmount(value, doAdd);
                    if (doAdd && added != 0.0D) {
                        notifyChanged();
                    }
                    return added;
                }

                @Override
                public double removeAmount(double value, boolean doRemove) {
                    double removed = super.removeAmount(value, doRemove);
                    if (doRemove && removed != 0.0D) {
                        notifyChanged();
                    }
                    return removed;
                }

                @Override
                public void onContentsChanged() {
                    // DefaultEmberCapability invokes onContentsChanged() before mutating ember;
                    // notifyChanged() is called after mutation in addAmount/removeAmount instead.
                }
            };
            this.capability.setEmberCapacity((double) tier.maxStorage);
        }

        public EmbersTier tier() {
            return tier;
        }

        public IEmberCapability capability() {
            return capability;
        }

        public double storedEmber() {
            return capability.getEmber();
        }

        public double maxEmber() {
            return capability.getEmberCapacity();
        }

        public void setStoredEmber(double value) {
            double clamped = Math.max(0.0D, Math.min(maxEmber(), Double.isFinite(value) ? value : 0.0D));
            if (Double.compare(clamped, capability.getEmber()) != 0) {
                capability.setEmber(clamped);
                notifyChanged();
            }
        }

        private void notifyChanged() {
            revision++;
            if (listener != null) {
                listener.run();
            }
        }

        @Override
        public long amount() {
            return Math.round(storedEmber());
        }

        @Override
        public long capacity() {
            return tier.maxStorage;
        }

        @Override
        public String unit() {
            return "ember";
        }

        @Override
        public long getRevision() {
            return revision;
        }

        @Override
        public void setChangeListener(Runnable callback) {
            this.listener = callback;
        }

        public void writeToNbt(NBTTagCompound tag) {
            capability.writeToNBT(tag);
        }

        public void readFromNbt(NBTTagCompound tag) {
            capability.readFromNBT(tag);
            capability.setEmberCapacity((double) tier.maxStorage);
            double raw = capability.getEmber();
            double clamped = Double.isFinite(raw) ? Math.max(0.0D, Math.min((double) tier.maxStorage, raw)) : 0.0D;
            capability.setEmber(clamped);
            revision++;
        }
    }

    private static final class Ledger extends BaseLedger<String, Cost> {
        private double totalEmber;
        private int maxTierOrdinal = -1;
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
            copy.totalEmber += totalEmber;
            copy.maxTierOrdinal = Math.max(copy.maxTierOrdinal, maxTierOrdinal);
        }

        void add(Storage storage) {
            if (include(storage)) {
                totalEmber += storage.storedEmber();
                maxTierOrdinal = Math.max(maxTierOrdinal, storage.tier().ordinal());
            }
        }

        double totalAvailable() {
            return shared == null ? totalEmber : totalEmber + shared.totalAvailable();
        }

        int highestTier() {
            return shared == null ? maxTierOrdinal : Math.max(maxTierOrdinal, shared.highestTier());
        }

        @Override
        public int localKeyCount() {
            return totalEmber > 0.0D ? 1 : 0;
        }

        @Override
        public String localKey(int index) {
            return KEY;
        }

        @Override
        public void clear() {
            super.clear();
            totalEmber = 0.0D;
            maxTierOrdinal = -1;
            shared = null;
        }

        @Override
        public boolean isEmpty() {
            return totalEmber <= 0.0D && (shared == null || shared.isEmpty());
        }

        @Override
        public long available(String key) {
            return (long) totalAvailable();
        }

        @Override
        public void copyResidualsTo(ResourceLedgerView<String, Cost> target) {
            if (target == this) return;
            Ledger copy = (Ledger) target;
            copySourcesTo(copy);
            copy.totalEmber += totalEmber;
            copy.maxTierOrdinal = Math.max(copy.maxTierOrdinal, maxTierOrdinal);
            if (shared != null) {
                copy.totalEmber += shared.totalEmber;
                copy.maxTierOrdinal = Math.max(copy.maxTierOrdinal, shared.maxTierOrdinal);
            }
        }

        @Override
        public boolean tryDeduct(Cost cost, int parallel) {
            if (shared != null) {
                totalEmber += shared.totalEmber;
                maxTierOrdinal = Math.max(maxTierOrdinal, shared.maxTierOrdinal);
                shared = null;
            }
            if (maxTierOrdinal < cost.minTier.ordinal()) {
                return false;
            }
            double need = cost.ember * parallel;
            if (!Double.isFinite(need) || need > totalEmber + 1.0E-6D) {
                return false;
            }
            totalEmber = Math.max(0.0D, totalEmber - need);
            return true;
        }
    }

    @Override
    public boolean reusableInputSnapshots() {
        return true;
    }

    @Override
    public boolean tracksInputRevision(Storage handler) {
        return true;
    }

    @Override
    public void collectIndexKeys(Cost cost, Consumer<String> sink) {
        sink.accept(KEY);
    }

    @Override
    public ResourceLedgerView<String, Cost> createLedgerView() {
        return new Ledger();
    }

    @Override
    public void accumulateIntoLedger(Storage handler, ResourceLedgerView<String, Cost> view) {
        ((Ledger) view).add(handler);
    }

    @Override
    public int computeMaxInputParallel(Cost cost, int cap, ResourceLedgerView<String, Cost> view) {
        if (cap <= 0 || cost.ember == 0.0D) {
            return Math.max(cap, 0);
        }
        Ledger ledger = (Ledger) view;
        if (ledger.highestTier() < cost.minTier.ordinal()) {
            return 0;
        }
        double possible = Math.floor((ledger.totalAvailable() + 1.0E-6D) / cost.ember);
        if (!Double.isFinite(possible) || possible <= 0.0D) {
            return 0;
        }
        return possible >= cap ? cap : (int) possible;
    }

    @Override
    public int computeMaxOutputParallel(Cost cost, int cap, List<Storage> handlers) {
        if (cap <= 0 || cost.ember == 0.0D) {
            return Math.max(cap, 0);
        }
        double room = 0.0D;
        for (Storage s : handlers) {
            room += Math.max(0.0D, s.maxEmber() - s.storedEmber());
        }
        double possible = Math.floor((room + 1.0E-6D) / cost.ember);
        if (!Double.isFinite(possible) || possible <= 0.0D) {
            return 0;
        }
        return possible >= cap ? cap : (int) possible;
    }

    @Override
    public boolean reserveInput(Cost cost, int parallel, List<Storage> handlers, TransactionLog tx) {
        tx.requireOpen();
        if (parallel <= 0 || cost.ember == 0.0D) {
            return true;
        }
        boolean meetsTier = false;
        for (Storage s : handlers) {
            if (s.tier().ordinal() >= cost.minTier.ordinal()) {
                meetsTier = true;
                break;
            }
        }
        if (!meetsTier) {
            tx.rollback();
            return false;
        }
        double remaining = cost.ember * parallel;
        for (Storage storage : handlers) {
            if (remaining <= 1.0E-6D) {
                break;
            }
            Pending p = tx.find(storage, Pending.class);
            if (p == null) {
                tx.record(p = new Pending(storage));
            }
            double take = Math.min(remaining, p.projected);
            if (take > 0.0D) {
                p.projected -= take;
                remaining -= take;
            }
        }
        if (remaining <= 1.0E-6D) {
            return true;
        }
        tx.rollback();
        return false;
    }

    @Override
    public boolean reserveOutput(Cost cost, int parallel, List<Storage> handlers, TransactionLog tx) {
        tx.requireOpen();
        if (parallel <= 0 || cost.ember == 0.0D) {
            return true;
        }
        double remaining = cost.ember * parallel;
        for (Storage storage : handlers) {
            if (remaining <= 1.0E-6D) {
                break;
            }
            Pending p = tx.find(storage, Pending.class);
            if (p == null) {
                tx.record(p = new Pending(storage));
            }
            double space = Math.max(0.0D, storage.maxEmber() - p.projected);
            double add = Math.min(remaining, space);
            if (add > 0.0D) {
                p.projected += add;
                remaining -= add;
            }
        }
        if (remaining <= 1.0E-6D) {
            return true;
        }
        tx.rollback();
        return false;
    }

    private static final class Pending implements TransactionLog.Action {
        private final Storage storage;
        private final long expectedRevision;
        private final double before;
        private double projected;
        private boolean applied;

        Pending(Storage storage) {
            this.storage = storage;
            this.expectedRevision = storage.getRevision();
            this.before = storage.storedEmber();
            this.projected = before;
        }

        @Override
        public Object owner() {
            return storage;
        }

        @Override
        public void validate() {
            if (storage.getRevision() != expectedRevision) {
                throw new TransactionLog.TransferRejected("Ember buffer changed during reservation");
            }
        }

        @Override
        public void commit() {
            validate();
            if (Double.compare(before, projected) != 0) {
                storage.setStoredEmber(projected);
                applied = true;
            }
        }

        @Override
        public void rollback() {
            if (applied) {
                storage.setStoredEmber(before);
            }
        }
    }

    @Override
    public void writeStack(ByteBuf buf, Cost cost) {
        buf.writeDouble(cost.ember);
        buf.writeByte(cost.minTier.ordinal());
    }

    @Override
    public Cost readStack(ByteBuf buf) {
        double ember = buf.readDouble();
        int ord = buf.readByte();
        EmbersTier[] tiers = EmbersTier.values();
        if (ord < 0 || ord >= tiers.length) {
            throw new IllegalArgumentException("Invalid EmbersTier ordinal: " + ord);
        }
        return new Cost(ember, tiers[ord]);
    }

    @Override
    public ResourceTopFormatter<Storage> topFormatter() {
        return (storage, out) -> out.accept(
                loc("jei.mmceu.ember") + " " + Math.round(storage.storedEmber()) + "/" + storage.tier().maxStorage);
    }
}
