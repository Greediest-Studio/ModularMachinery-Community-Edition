package com.shiver.mmceu.compat.mekanism;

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
import mekanism.api.lasers.ILaserReceptor;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;

public final class LaserResourceType
        implements ResourceType<String, LaserResourceType.Cost, LaserResourceType.Storage> {
    public static final String KEY = "laser";
    public static final LaserResourceType INSTANCE = new LaserResourceType();
    private static final ResourceLocation ID = new ResourceLocation(MMCEUConstants.MODID, "laser");

    private LaserResourceType() {}

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public Class<Storage> handlerClass() {
        return Storage.class;
    }

    public Cost cost(double power) {
        return new Cost(power);
    }

    public static final class Cost implements RecipeStack<Cost> {
        public final double power;

        public Cost(double power) {
            if (!Double.isFinite(power) || power < 0.0D) {
                throw new IllegalArgumentException("Laser power must be finite and >= 0");
            }
            this.power = power;
        }

        @Override
        public String diagnosticName() {
            return "error.mmceu.requirement.missing.laser.input";
        }

        @Override
        public String displayKey() {
            return KEY;
        }

        @Override
        public String displayAmount() {
            return BigDecimal.valueOf(power).stripTrailingZeros().toPlainString();
        }

        @Override
        public long amount() {
            return power >= (double) Long.MAX_VALUE ? Long.MAX_VALUE : Math.max(0L, (long) Math.ceil(power));
        }

        @Override
        public Cost withAmount(long next) {
            return new Cost((double) Math.max(0L, next));
        }

        @Override
        public boolean sameKey(Cost other) {
            return true;
        }
    }

    public static final class Storage implements ResourceHandler, ResourceHandler.Gauge, ChangeSource, ILaserReceptor {
        private final double capacity;
        private double storedEnergy;
        private long revision;
        private Runnable listener;

        public Storage(double capacity) {
            if (!Double.isFinite(capacity) || capacity <= 0.0D) {
                throw new IllegalArgumentException("Invalid laser capacity");
            }
            this.capacity = capacity;
        }

        public double storedEnergy() {
            return storedEnergy;
        }

        public double maxEnergy() {
            return capacity;
        }

        public void setStoredEnergy(double value) {
            double clamped = Double.isFinite(value) ? Math.max(0.0D, Math.min(capacity, value)) : 0.0D;
            if (Double.compare(clamped, storedEnergy) != 0) {
                storedEnergy = clamped;
                notifyChanged();
            }
        }

        @Override
        public void receiveLaserEnergy(double energy, EnumFacing side) {
            if (!Double.isFinite(energy) || energy <= 0.0D) {
                return;
            }
            double next = Math.min(capacity, storedEnergy + energy);
            if (Double.compare(next, storedEnergy) != 0) {
                storedEnergy = next;
                notifyChanged();
            }
        }

        @Override
        public boolean canLasersDig() {
            return false;
        }

        @Override
        public long amount() {
            return storedEnergy >= (double) Long.MAX_VALUE ? Long.MAX_VALUE : (long) storedEnergy;
        }

        @Override
        public long capacity() {
            return capacity >= (double) Long.MAX_VALUE ? Long.MAX_VALUE : (long) capacity;
        }

        @Override
        public String unit() {
            return "J";
        }

        @Override
        public long getRevision() {
            return revision;
        }

        @Override
        public void setChangeListener(Runnable callback) {
            this.listener = callback;
        }

        private void notifyChanged() {
            revision++;
            if (listener != null) {
                listener.run();
            }
        }

        public void writeToNbt(NBTTagCompound tag) {
            tag.setDouble("storedEnergy", storedEnergy);
        }

        public void readFromNbt(NBTTagCompound tag) {
            setStoredEnergy(tag.getDouble("storedEnergy"));
        }
    }

    private static final class Ledger extends BaseLedger<String, Cost> {
        private double total;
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
            copy.total += total;
        }

        void add(Storage storage) {
            if (include(storage)) {
                total += storage.storedEnergy();
            }
        }

        double totalAvailable() {
            return shared == null ? total : total + shared.totalAvailable();
        }

        @Override
        public int localKeyCount() {
            return total > 0.0D ? 1 : 0;
        }

        @Override
        public String localKey(int index) {
            return KEY;
        }

        @Override
        public void clear() {
            super.clear();
            total = 0.0D;
            shared = null;
        }

        @Override
        public boolean isEmpty() {
            return total <= 0.0D && (shared == null || shared.isEmpty());
        }

        @Override
        public long available(String key) {
            double avail = totalAvailable();
            return avail >= (double) Long.MAX_VALUE ? Long.MAX_VALUE : (long) avail;
        }

        @Override
        public void copyResidualsTo(ResourceLedgerView<String, Cost> target) {
            if (target == this) return;
            Ledger copy = (Ledger) target;
            copySourcesTo(copy);
            copy.total += total;
            if (shared != null) {
                copy.total += shared.total;
            }
        }

        @Override
        public boolean tryDeduct(Cost cost, int parallel) {
            if (shared != null) {
                total += shared.total;
                shared = null;
            }
            double need = cost.power * parallel;
            if (!Double.isFinite(need) || need > total) {
                return false;
            }
            total = Math.max(0.0D, total - need);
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
        if (cap <= 0 || cost.power == 0.0D) {
            return Math.max(cap, 0);
        }
        double avail = ((Ledger) view).totalAvailable();
        double possible = Math.floor(avail / cost.power);
        if (!Double.isFinite(possible) || possible <= 0.0D) {
            return 0;
        }
        return possible >= cap ? cap : (int) possible;
    }

    @Override
    public int computeMaxOutputParallel(Cost cost, int cap, List<Storage> handlers) {
        return 0;
    }

    @Override
    public boolean reserveInput(Cost cost, int parallel, List<Storage> handlers, TransactionLog tx) {
        tx.requireOpen();
        if (parallel < 0) {
            tx.rollback();
            return false;
        }
        if (parallel == 0 || cost.power == 0.0D) {
            return true;
        }
        double needed = cost.power * parallel;
        if (!Double.isFinite(needed)) {
            tx.rollback();
            return false;
        }
        double remaining = needed;
        for (Storage storage : handlers) {
            if (remaining <= 0.0D) {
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
        if (remaining <= needed * 1.0E-9D) {
            return true;
        }
        tx.rollback();
        return false;
    }

    @Override
    public boolean reserveOutput(Cost cost, int parallel, List<Storage> handlers, TransactionLog tx) {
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
            this.before = storage.storedEnergy();
            this.projected = before;
        }

        @Override
        public Object owner() {
            return storage;
        }

        @Override
        public void validate() {
            if (storage.getRevision() != expectedRevision) {
                throw new TransactionLog.TransferRejected("Laser energy changed during reservation");
            }
        }

        @Override
        public void commit() {
            validate();
            if (Double.compare(before, projected) != 0) {
                storage.setStoredEnergy(projected);
                applied = true;
            }
        }

        @Override
        public void rollback() {
            if (applied) {
                storage.setStoredEnergy(before);
            }
        }
    }

    @Override
    public void writeStack(ByteBuf buf, Cost cost) {
        buf.writeDouble(cost.power);
    }

    @Override
    public Cost readStack(ByteBuf buf) {
        return new Cost(buf.readDouble());
    }

    @Override
    public ResourceTopFormatter<Storage> topFormatter() {
        return (storage, out) -> out.accept(loc("top.mmceu.laser") + " " + storage.storedEnergy());
    }
}
