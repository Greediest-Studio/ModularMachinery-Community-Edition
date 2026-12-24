package com.shiver.mmceu.api.resource;

import java.util.ArrayList;
import java.util.Objects;

/**
 * Reusable, single-threaded transaction. All reservations validate before the first write.
 * Rollback must also release actions whose commit has not run or has only partly completed.
 */
public final class TransactionLog {
    public interface Action {
        default void validate() {}

        void commit();

        void rollback();

        /** Identity used to share a pending reservation for the same physical handler. */
        default Object owner() { return this; }
    }

    private enum State { OPEN, FINISHING, CLOSED }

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
            if (action.owner() == owner && type.isInstance(action)) return type.cast(action);
        }
        return null;
    }

    public boolean isEmpty() { return actions.isEmpty(); }

    public void requireOpen() {
        if (state != State.OPEN) throw new IllegalStateException("Transaction is " + state);
    }

    public void commit() {
        requireOpen();
        state = State.FINISHING;
        try {
            for (Action action : actions) action.validate();
            for (Action action : actions) action.commit();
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
                if (failure == null) failure = ex;
                else if (failure != ex) failure.addSuppressed(ex);
            }
        }
        if (original == null && failure != null) {
            if (failure instanceof Error) throw (Error) failure;
            throw (RuntimeException) failure;
        }
    }

    private void close() {
        actions.clear();
        state = State.CLOSED;
    }

    /** Never discard an outstanding reservation silently. */
    public void clear() {
        if (state == State.FINISHING) throw new IllegalStateException("Transaction is finishing");
        if (state == State.OPEN && !actions.isEmpty()) rollback();
        state = State.OPEN;
    }
}
