package com.shiver.mmceu.compat.ae2.pattern;

import static com.shiver.mmceu.compat.ae2.pattern.PatternBlockingStateMachine.Mode.*;
import static org.junit.Assert.*;

import net.minecraft.nbt.NBTTagCompound;
import org.junit.Test;

public class PatternBlockingStateMachineTest {
    @Test
    public void defaultMixesWhileBlockingRequiresEmptyAggregate() {
        PatternBlockingStateMachine state = new PatternBlockingStateMachine();
        assertEquals(DEFAULT, state.mode());
        assertFalse(state.canAcceptPush(0, " ", true, true));
        state.onPatternPushed(0, "a");
        assertTrue(state.canAcceptPush(1, "b", false, false));
        state.setMode(BLOCKING_MODE);
        assertTrue(state.canAcceptPush(0, "a", true, true));
        state.onPatternPushed(0, "a");
        assertFalse(state.canAcceptPush(1, "a", true, false));
        assertFalse(state.canAcceptPush(2, "b", true, false));
        assertTrue(state.canAcceptPush(1, "b", true, true));
        assertNull(state.currentPattern());
    }

    @Test
    public void smartBlockingRetainsKeyUntilDrainedOrReturned() {
        PatternBlockingStateMachine state = new PatternBlockingStateMachine(SMART_BLOCKING);
        state.onPatternPushed(0, "a");
        state.onRecipeStarted(0);
        state.onRecipeFinished(0);
        assertTrue(state.canAcceptPush(1, "a", true, false));
        assertFalse(state.canAcceptPush(1, "b", true, false));
        state.requestReturnResidual();
        assertFalse(state.canAcceptPush(1, "a", true, false));
        NBTTagCompound tag = new NBTTagCompound();
        state.writeToNbt(tag);
        PatternBlockingStateMachine loaded = new PatternBlockingStateMachine();
        loaded.readFromNbt(tag);
        assertEquals(SMART_BLOCKING, loaded.mode());
        assertTrue(loaded.returning());
        assertEquals("a", loaded.currentPattern());
        loaded.onResidualReturned();
        assertNull(loaded.currentPattern());
        assertFalse(loaded.returning());
        assertTrue(loaded.canAcceptPush(1, "b", true, true));
        state.onBuffersEmpty();
        assertNull(state.currentPattern());
        assertFalse(state.returning());
    }

    @Test
    public void isolatedSlotsHaveIndependentRecipeLocksAndAbortRecovery() {
        PatternBlockingStateMachine state = new PatternBlockingStateMachine(ISOLATED);
        state.onPatternPushed(0, "a");
        assertFalse(state.canAcceptPush(0, "a", false, false));
        assertTrue(state.canAcceptPush(1, "b", true, false));
        state.onRecipeStarted(0);
        state.onRecipeStarted(1);
        assertFalse(state.canAcceptPush(0, "a", true, false));
        state.onRecipeFinished(0);
        assertTrue(state.canAcceptPush(0, "a", true, false));
        assertTrue(state.running(1));
        state.onMachineCompleted();
        assertFalse(state.running(1));
        state.onRecipeStarted(0);
        state.onBuffersEmpty();
        assertTrue(state.canAcceptPush(0, "b", true, true));
        state.onRecipeStarted(1);
        state.requestReturnResidual();
        assertFalse(state.canAcceptPush(0, "a", true, false));
        state.onResidualReturned();
        assertFalse(state.running(1));
        assertTrue(state.canAcceptPush(1, "b", true, true));
    }
}
