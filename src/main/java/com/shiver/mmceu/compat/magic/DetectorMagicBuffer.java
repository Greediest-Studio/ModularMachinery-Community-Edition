package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.resource.TransactionLog;
import java.util.HashMap;
import java.util.Map;

public final class DetectorMagicBuffer extends MagicBuffer {
    public DetectorMagicBuffer(MagicResourceType type, long capacity) {
        super(type, capacity);
        if (!type.detector) {
            throw new IllegalArgumentException("Expected detector magic resource: " + type.id());
        }
    }

    public void detect(Iterable<String> keys) {
        Map<String, Long> next = new HashMap<>();
        for (String key : keys) {
            next.put(type.normalize(key), 1L);
        }
        replaceValues(next);
    }

    @Override
    long reserve(MagicResourceType.Cost cost, long n, boolean output, TransactionLog tx) {
        if (output) {
            return 0;
        }
        VersionCheck check = tx.find(this, VersionCheck.class);
        if (check == null) {
            tx.record(new VersionCheck());
        }
        return values.getOrDefault(cost.variant, 0L) > 0 ? n : 0;
    }

    private final class VersionCheck implements TransactionLog.Action {
        final long expected = revision;

        @Override
        public Object owner() {
            return DetectorMagicBuffer.this;
        }

        @Override
        public void validate() {
            if (revision != expected) {
                throw new IllegalStateException("Magic buffer changed during reservation");
            }
        }

        @Override
        public void commit() {
            validate();
        }

        @Override
        public void rollback() {}
    }
}
