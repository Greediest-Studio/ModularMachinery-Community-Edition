package com.shiver.mmceu.api.resource;

import static org.junit.Assert.*;

import org.junit.Test;

public class TransactionLogTest {
    private final TransactionLog tx = new TransactionLog();
    private final StringBuilder events = new StringBuilder();

    private void record(String name) {
        tx.record(new TransactionLog.Action() {
            public void commit() {
                events.append('+').append(name);
            }

            public void rollback() {
                events.append('-').append(name);
            }
        });
    }

    @Test
    public void rollbackIsLifoAndTerminalUntilCleared() {
        assertTrue(tx.isEmpty());
        record("a");
        record("b");
        assertFalse(tx.isEmpty());
        tx.rollback();
        assertEquals("-b-a", events.toString());
        assertThrows(IllegalStateException.class, tx::rollback);
        assertThrows(IllegalStateException.class, tx::commit);
        assertThrows(IllegalStateException.class, () -> record("c"));
        tx.clear();
        record("d");
        tx.commit();
        assertEquals("-b-a+d", events.toString());
    }

    @Test
    public void commitRunsOnceInOrderAndClearReleasesOpenReservations() {
        record("a");
        record("b");
        tx.commit();
        assertThrows(IllegalStateException.class, tx::commit);
        assertThrows(IllegalStateException.class, tx::rollback);
        tx.clear();
        record("c");
        tx.clear();
        assertTrue(tx.isEmpty());
        assertEquals("+a+b-c", events.toString());
    }

    @Test
    public void failureUnwindsEverythingEvenWhenAnUndoThrows() {
        record("first");
        tx.record(new TransactionLog.Action() {
            public void commit() {
                throw new IllegalArgumentException("commit");
            }

            public void rollback() {
                throw new IllegalStateException("undo");
            }
        });
        record("last");
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, tx::commit);
        assertEquals("undo", ex.getSuppressed()[0].getMessage());
        assertEquals("+first-last-first", events.toString());
        assertTrue(tx.isEmpty());
    }
}
