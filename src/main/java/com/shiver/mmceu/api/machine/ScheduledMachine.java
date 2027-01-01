package com.shiver.mmceu.api.machine;

import java.util.concurrent.Callable;
import javax.annotation.Nullable;

public interface ScheduledMachine {
    long schedulerId();

    long[] sharedHatchIds();

    boolean hasMachineTickEvent();

    boolean canRun();

    /** Temporarily suspend recipe progress without disabling searches or output retries. */
    default boolean progressPaused() {
        return false;
    }

    boolean needsRecipeSearch();

    SearchVersionSnapshot.HatchVersions hatchVersions();

    long controllerModeVersion();

    long structureVersion();

    long modifierVersion();

    long registrySnapshotVersion();

    default SearchVersionSnapshot captureVersions() {
        return new SearchVersionSnapshot(
                hatchVersions(),
                controllerModeVersion(),
                structureVersion(),
                modifierVersion(),
                registrySnapshotVersion());
    }

    default boolean matches(SearchVersionSnapshot snapshot) {
        return snapshot.matches(
                hatchVersions(),
                controllerModeVersion(),
                structureVersion(),
                modifierVersion(),
                registrySnapshotVersion());
    }

    @Nullable
    SearchProposal prepareSearch(long currentTick);

    Callable<CommitProposal> buildAsyncSearch(SearchProposal input);

    @Nullable
    default CommitProposal resolveProposal(CommitProposal proposal) {
        return proposal;
    }

    boolean commitProposal(CommitProposal proposal, long currentTick);

    boolean tickActive(long currentTick);

    void onTimedSlotComplete(int slotIndex, long currentTick);
}
