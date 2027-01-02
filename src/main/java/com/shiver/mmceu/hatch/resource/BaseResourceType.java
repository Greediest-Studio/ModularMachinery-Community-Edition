package com.shiver.mmceu.hatch.resource;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import java.util.List;
import java.util.Objects;
import net.minecraft.util.ResourceLocation;

public abstract class BaseResourceType<K, S, H> implements ResourceType<K, S, H> {
    private final ResourceLocation id;
    private final Class<H> handlerClass;

    protected BaseResourceType(String path, Class<H> handlerClass) {
        this(new ResourceLocation(MMCEUConstants.MODID, path), handlerClass);
    }

    protected BaseResourceType(ResourceLocation id, Class<H> handlerClass) {
        this.id = Objects.requireNonNull(id);
        this.handlerClass = handlerClass;
    }

    @Override
    public final ResourceLocation id() {
        return id;
    }

    @Override
    public final Class<H> handlerClass() {
        return handlerClass;
    }

    protected abstract long amount(S stack);

    protected abstract long stage(H handler, S stack, long requested, boolean output, TransactionLog tx);

    @Override
    public final int computeMaxOutputParallel(S stack, int cap, List<H> handlers) {
        long cost = amount(stack);
        if (cap <= 0 || cost == 0) {
            return Math.max(0, cap);
        }
        long target = cost > Long.MAX_VALUE / cap ? Long.MAX_VALUE : cost * cap;
        TransactionLog probe = new TransactionLog();
        try {
            return ResourceAmounts.parallel(plan(stack, target, handlers, true, probe), cost, cap);
        } finally {
            probe.clear();
        }
    }

    @Override
    public final boolean reserveAvailableOutput(S stack, int cap, List<H> handlers, TransactionLog tx) {
        tx.requireOpen();
        if (cap <= 0) return true;
        long target = ResourceAmounts.required(amount(stack), cap);
        plan(stack, target < 0 ? Long.MAX_VALUE : target, handlers, true, tx);
        return true;
    }

    public final long insertPartial(S stack, List<H> handlers, TransactionLog tx) {
        return plan(stack, amount(stack), handlers, true, tx);
    }

    /** Subclasses may prioritize local inputs or handle overflow after the normal capacity pass. */
    protected long plan(S stack, long target, List<H> handlers, boolean output, TransactionLog tx) {
        long left = target;
        for (int i = 0; i < handlers.size() && left > 0; i++) {
            H handler = handlers.get(i);
            long staged = stage(handler, stack, left, output, tx);
            if (staged < 0 || staged > left) {
                throw new IllegalStateException("Invalid simulated transfer");
            }
            left -= staged;
        }
        return target - left;
    }

    @Override
    public final boolean reserveInput(S stack, int parallel, List<H> handlers, TransactionLog tx) {
        return reserve(stack, parallel, handlers, false, tx);
    }

    @Override
    public final boolean reserveOutput(S stack, int parallel, List<H> handlers, TransactionLog tx) {
        return reserve(stack, parallel, handlers, true, tx);
    }

    private boolean reserve(S stack, int parallel, List<H> handlers, boolean output, TransactionLog tx) {
        return reserveAmount(stack, ResourceAmounts.required(amount(stack), parallel), handlers, output, tx);
    }

    protected final boolean reserveAmount(S stack, long target, List<H> handlers, boolean output, TransactionLog tx) {
        tx.requireOpen();
        try {
            if (target >= 0 && plan(stack, target, handlers, output, tx) == target) {
                return true;
            }
        } catch (RuntimeException | Error ex) {
            try {
                tx.rollback();
            } catch (RuntimeException | Error rollback) {
                ex.addSuppressed(rollback);
            }
            throw ex;
        }
        tx.rollback();
        return false;
    }

    static void check(boolean valid) {
        if (!valid) {
            throw new IllegalStateException("Handler changed or rejected a reserved transfer");
        }
    }
}
