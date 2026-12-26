package com.shiver.mmceu.api.resource;

import java.util.ArrayList;
import java.util.Objects;

public final class TransactionLog {
    public interface Action {
        default void validate() {}

        void commit();

        void rollback();

        default Object owner() {
            return this;
        }
    }

    private enum State {
        OPEN,
        FINISHING,
        CLOSED
    }

    private final ArrayList<Action> actions = new ArrayList<>();
    private State state = State.OPEN;

    public void record(Action action) {
        requireOpen();
        actions.add(Objects.requireNonNull(action));
    }

    public <A extends Action> A find(Object owner, Class<A> type) {
        requireOpen();
        for (int i = 0; i < actions.size(); i++) {
            Action action = actions.get(i);
            if (action.owner() == owner && type.isInstance(action)) {
                return type.cast(action);
            }
        }
        return null;
    }

    /** Multiple handlers may expose the same external balance. */
    public <A extends Action> A findShared(Object key, Class<A> type) {
        requireOpen();
        for (Action a : actions) if (type.isInstance(a) && key.equals(a.owner())) return type.cast(a);
        return null;
    }

    public static final class TransferRejected extends IllegalStateException {
        public TransferRejected(String message) {
            super(message);
        }
    }

    public boolean isExclusiveAvailable(Object lock, Object claimant) {
        requireOpen();
        if (lock == null) {
            return true;
        }
        for (int i = 0; i < actions.size(); i++) {
            Action action = actions.get(i);
            if (action instanceof ExclusiveClaim claim && claim.lock == lock) {
                return claim.claimant == claimant;
            }
        }
        return true;
    }

    public boolean claimExclusive(Object lock, Object claimant) {
        requireOpen();
        if (lock == null) {
            return true;
        }
        for (int i = 0; i < actions.size(); i++) {
            Action action = actions.get(i);
            if (action instanceof ExclusiveClaim claim && claim.lock == lock) {
                return claim.claimant == claimant;
            }
        }
        actions.add(new ExclusiveClaim(lock, claimant));
        return true;
    }

    private static final class ExclusiveClaim implements Action {
        final Object lock;
        final Object claimant;

        ExclusiveClaim(Object lock, Object claimant) {
            this.lock = lock;
            this.claimant = claimant;
        }

        @Override
        public void commit() {}

        @Override
        public void rollback() {}
    }

    public boolean isEmpty() {
        return actions.isEmpty();
    }

    public void requireOpen() {
        if (state != State.OPEN) {
            throw new IllegalStateException("Transaction is " + state);
        }
    }

    public void commit() {
        requireOpen();
        state = State.FINISHING;
        try {
            for (Action action : actions) {
                action.validate();
            }
            for (Action action : actions) {
                action.commit();
            }
        } catch (RuntimeException | Error failure) {
            undo(failure);
            throw failure;
        } finally {
            close();
        }
    }

    public void rollback() {
        requireOpen();
        state = State.FINISHING;
        try {
            undo(null);
        } finally {
            close();
        }
    }

    private void undo(Throwable original) {
        Throwable failure = original;
        for (int i = actions.size() - 1; i >= 0; i--) {
            try {
                actions.get(i).rollback();
            } catch (RuntimeException | Error ex) {
                if (failure == null) {
                    failure = ex;
                } else if (failure != ex) {
                    failure.addSuppressed(ex);
                }
            }
        }
        if (original == null && failure != null) {
            if (failure instanceof Error) {
                throw (Error) failure;
            }
            throw (RuntimeException) failure;
        }
    }

    private void close() {
        actions.clear();
        state = State.CLOSED;
    }

    public void clear() {
        if (state == State.FINISHING) {
            throw new IllegalStateException("Transaction is finishing");
        }
        if (state == State.OPEN && !actions.isEmpty()) {
            rollback();
        }
        state = State.OPEN;
    }
}
