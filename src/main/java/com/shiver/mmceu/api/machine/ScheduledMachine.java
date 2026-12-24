package com.shiver.mmceu.api.machine;

import javax.annotation.Nullable;
import java.util.concurrent.Callable;

/** All methods run on the owning main thread. Only the callable returned by buildAsyncSearch runs off-thread. */
public interface ScheduledMachine {
    long schedulerId();
    /** Stable physical identities until an explicit topology change, including shared ME providers. */
    long[] sharedHatchIds();
    /** Includes installed upgrades. Changes to this flag require a wakeup. */
    boolean hasMachineTickEvent();
    boolean canRun();
    boolean needsRecipeSearch();

    SearchVersionSnapshot.HatchVersions hatchVersions();
    long controllerModeVersion();
    long structureVersion();
    long modifierVersion();
    long registrySnapshotVersion();

    default SearchVersionSnapshot captureVersions() {
        return new SearchVersionSnapshot(hatchVersions(), controllerModeVersion(), structureVersion(),
                modifierVersion(), registrySnapshotVersion());
    }

    default boolean matches(SearchVersionSnapshot snapshot) {
        return snapshot.matches(hatchVersions(), controllerModeVersion(), structureVersion(),
                modifierVersion(), registrySnapshotVersion());
    }

    @Nullable SearchProposal prepareSearch(long currentTick);
    /** Capture only immutable input. Return null from the callable for a search miss. */
    Callable<CommitProposal> buildAsyncSearch(SearchProposal input);
    /** Resolve any world-dependent checks after the worker result passes CAS, before scheduling its duration. */
    @Nullable default CommitProposal resolveProposal(CommitProposal proposal) { return proposal; }
    /** Atomically validate slot availability and apply the recipe transaction. */
    boolean commitProposal(CommitProposal proposal, long currentTick);
    /** Dispatch the machine event even when disabled. Advance runnable active slots only.
     * Return true while any slot still needs active ticks. */
    boolean tickActive(long currentTick);
    void onTimedSlotComplete(int slotIndex, long currentTick);
}
