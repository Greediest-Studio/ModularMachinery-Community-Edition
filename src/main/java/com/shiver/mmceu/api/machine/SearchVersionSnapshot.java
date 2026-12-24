package com.shiver.mmceu.api.machine;

/** Captured on the controller thread. The revision vector is immutable once published. */
public final class SearchVersionSnapshot {
    private final long[] hatchRevisions;
    public final long controllerModeVersion, structureVersion, modifierVersion, registrySnapshotVersion;

    public SearchVersionSnapshot(HatchVersions hatches, long mode, long structure, long modifiers, long registry) {
        hatchRevisions = hatches.freeze();
        controllerModeVersion = mode;
        structureVersion = structure;
        modifierVersion = modifiers;
        registrySnapshotVersion = registry;
    }

    public int hatchCount() { return hatchRevisions.length; }
    public long hatchRevision(int index) { return hatchRevisions[index]; }
    public long[] hatchRevisions() { return hatchRevisions.clone(); }

    /** Constant time, including a dirty vector. Never freeze or compare arrays on the commit path. */
    public boolean matches(HatchVersions hatches, long mode, long structure, long modifiers, long registry) {
        return hatchRevisions == hatches.frozen && controllerModeVersion == mode
                && structureVersion == structure && modifierVersion == modifiers && registrySnapshotVersion == registry;
    }

    /**
     * One main-thread tracker per controller. Record EVERY physical revision, even when wakeups are coalesced.
     * Replace the tracker if hatch identity/order changes. A write invalidates the shared immutable array,
     * including on an A -> B -> A transition. Only the next search pays for copying the array.
     */
    public static final class HatchVersions {
        private final long[] live;
        private long[] frozen;

        public HatchVersions(long... revisions) { live = revisions.clone(); }

        public void set(int index, long revision) {
            if (live[index] == revision) return;
            live[index] = revision;
            frozen = null;
        }

        private long[] freeze() {
            if (frozen == null) frozen = live.clone();
            return frozen;
        }
    }
}
