package com.shiver.mmceu.runtime;

import static org.junit.Assert.assertSame;

import com.shiver.mmceu.api.machine.CommitProposal;
import com.shiver.mmceu.api.machine.ScheduledMachine;
import com.shiver.mmceu.api.machine.SearchProposal;
import com.shiver.mmceu.api.machine.SearchVersionSnapshot.HatchVersions;
import java.util.concurrent.Callable;

class Host implements ScheduledMachine {
    final long id;
    final Thread owner = Thread.currentThread();
    long[] hatches;
    HatchVersions revisions = new HatchVersions(1, 2, 3);
    long mode, structure, modifier, registry, duration = 5, finish = -1;
    boolean enabled = true, machineEvent, perTick, recipeEvent, factoryEvent, demand;
    int topologyReads, searches, commits, events, ticks, recipeTicks, completions, remaining, slot;
    Runnable gate = () -> {};

    Host(long id, long... hatches) {
        this.id = id;
        this.hatches = hatches;
    }

    @Override
    public long schedulerId() {
        return id;
    }

    @Override
    public long[] sharedHatchIds() {
        topologyReads++;
        return hatches;
    }

    @Override
    public boolean hasMachineTickEvent() {
        return machineEvent;
    }

    @Override
    public boolean canRun() {
        return enabled;
    }

    @Override
    public boolean needsRecipeSearch() {
        return demand;
    }

    @Override
    public HatchVersions hatchVersions() {
        return revisions;
    }

    @Override
    public long controllerModeVersion() {
        return mode;
    }

    @Override
    public long structureVersion() {
        return structure;
    }

    @Override
    public long modifierVersion() {
        return modifier;
    }

    @Override
    public long registrySnapshotVersion() {
        return registry;
    }

    @Override
    public SearchProposal prepareSearch(long tick) {
        assertSame(owner, Thread.currentThread());
        searches++;
        return new SearchProposal(captureVersions());
    }

    @Override
    public Callable<CommitProposal> buildAsyncSearch(SearchProposal input) {
        assertSame(owner, Thread.currentThread());
        CommitProposal proposal =
                new CommitProposal(input.versions, slot, duration, perTick, recipeEvent, factoryEvent);
        Runnable detached = gate;
        return () -> {
            detached.run();
            return proposal;
        };
    }

    @Override
    public boolean commitProposal(CommitProposal proposal, long tick) {
        assertSame(owner, Thread.currentThread());
        commits++;
        demand = false;
        if (!proposal.timedWait()) {
            remaining = (int) proposal.durationTicks;
        }
        return true;
    }

    @Override
    public boolean tickActive(long tick) {
        ticks++;
        if (machineEvent) {
            events++;
        }
        if (enabled && remaining > 0) {
            recipeTicks++;
            remaining--;
        }
        return remaining > 0;
    }

    @Override
    public void onTimedSlotComplete(int index, long tick) {
        assertSame(owner, Thread.currentThread());
        completions++;
        finish = tick;
    }
}
