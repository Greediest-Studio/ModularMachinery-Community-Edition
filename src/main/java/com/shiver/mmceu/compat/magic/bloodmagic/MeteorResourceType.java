package com.shiver.mmceu.compat.magic.bloodmagic;

import static com.shiver.mmceu.compat.top.TopLang.loc;

import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.core.network.PacketBufUtil;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import com.shiver.mmceu.hatch.resource.BaseResourceType;
import io.netty.buffer.ByteBuf;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

public final class MeteorResourceType
        extends BaseResourceType<String, MeteorResourceType.Cost, MeteorResourceType.Handler> {
    public static final MeteorResourceType INSTANCE = new MeteorResourceType();

    public interface Handler extends ResourceHandler, ChangeSource {
        boolean canSpawnMeteor();

        boolean hasAliveMeteor();

        boolean canSeeSky();

        default boolean isValidCatalyst(String catalystItemName) {
            return true;
        }

        boolean spawnMeteor(String catalystItemName);

        void cancelSpawnedMeteor();

        long secondsUntilNextRefresh();
    }

    private MeteorResourceType() {
        super("meteor", Handler.class);
    }

    public Cost cost(String catalystItemName) {
        return new Cost(catalystItemName);
    }

    /**
     * Parses a catalyst spec in either {@code modid:item} or {@code modid:item@meta} form.
     */
    public static ItemStack parseCatalystStack(String catalystItemName) {
        if (catalystItemName == null) {
            return ItemStack.EMPTY;
        }
        String spec = catalystItemName.trim();
        if (spec.isEmpty()) {
            return ItemStack.EMPTY;
        }
        int meta = 0;
        int at = spec.lastIndexOf('@');
        if (at > 0) {
            try {
                meta = Integer.parseInt(spec.substring(at + 1));
                spec = spec.substring(0, at);
            } catch (NumberFormatException ignored) {
                return ItemStack.EMPTY;
            }
        }
        Item item = Item.getByNameOrId(spec);
        return item == null ? ItemStack.EMPTY : new ItemStack(item, 1, Math.max(0, meta));
    }

    public static final class Cost implements RecipeStack<Cost> {
        public final String catalystItemName;

        public Cost(String catalystItemName) {
            Objects.requireNonNull(catalystItemName, "catalystItemName");
            String trimmed = catalystItemName.trim();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("Meteor catalyst item name must not be empty");
            }
            this.catalystItemName = trimmed;
        }

        @Override
        public String diagnosticName() {
            return "error.mmceu.requirement.missing.meteor";
        }

        @Override
        public String displayKey() {
            return catalystItemName;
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
            return catalystItemName.equals(other.catalystItemName);
        }
    }

    private static final class EmptyLedger extends BaseLedger<String, Cost> {
        @Override
        public int localKeyCount() {
            return 0;
        }

        @Override
        public String localKey(int index) {
            throw new IndexOutOfBoundsException();
        }

        @Override
        public boolean isEmpty() {
            return true;
        }

        @Override
        public long available(String key) {
            return 0L;
        }

        @Override
        public void copyResidualsTo(ResourceLedgerView<String, Cost> target) {}

        @Override
        public boolean tryDeduct(Cost cost, int parallel) {
            return false;
        }
    }

    @Override
    public void collectIndexKeys(Cost cost, Consumer<String> sink) {
        sink.accept(cost.catalystItemName);
    }

    @Override
    public ResourceLedgerView<String, Cost> createLedgerView() {
        return new EmptyLedger();
    }

    @Override
    public void accumulateIntoLedger(Handler handler, ResourceLedgerView<String, Cost> view) {}

    @Override
    public int computeMaxInputParallel(Cost cost, int cap, ResourceLedgerView<String, Cost> view) {
        return 0;
    }

    @Override
    protected long amount(Cost cost) {
        return 1L;
    }

    @Override
    protected long stage(Handler handler, Cost cost, long requested, boolean output, TransactionLog tx) {
        if (!output
                || requested <= 0L
                || !handler.canSpawnMeteor()
                || !handler.isValidCatalyst(cost.catalystItemName)) {
            return 0L;
        }
        if (tx.find(handler, SpawnAction.class) != null) {
            return 0L;
        }
        tx.record(new SpawnAction(handler, cost.catalystItemName));
        return 1L;
    }

    private static final class SpawnAction implements TransactionLog.Action {
        private final Handler handler;
        private final String catalystItemName;
        private boolean spawned;

        SpawnAction(Handler handler, String catalystItemName) {
            this.handler = handler;
            this.catalystItemName = catalystItemName;
        }

        @Override
        public Object owner() {
            return handler;
        }

        @Override
        public void validate() {
            if (!handler.canSpawnMeteor() || !handler.isValidCatalyst(catalystItemName)) {
                throw new TransactionLog.TransferRejected("Meteor hatch cannot spawn meteor");
            }
        }

        @Override
        public void commit() {
            validate();
            if (!handler.spawnMeteor(catalystItemName)) {
                throw new TransactionLog.TransferRejected("Failed to spawn meteor for " + catalystItemName);
            }
            spawned = true;
        }

        @Override
        public void rollback() {
            if (spawned) {
                handler.cancelSpawnedMeteor();
            }
        }
    }

    @Override
    public void writeStack(ByteBuf buf, Cost cost) {
        PacketBufUtil.writeUtf8(buf, cost.catalystItemName);
    }

    @Override
    public Cost readStack(ByteBuf buf) {
        return new Cost(PacketBufUtil.readUtf8(buf));
    }

    @Override
    public ResourceTopFormatter<Handler> topFormatter() {
        return (handler, out) -> out.accept(loc("top.mmceu.next_refresh") + " " + handler.secondsUntilNextRefresh());
    }
}
