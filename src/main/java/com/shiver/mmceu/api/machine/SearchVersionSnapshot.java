package com.shiver.mmceu.api.machine;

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

    public int hatchCount() {
        return hatchRevisions.length;
    }

    public long hatchRevision(int index) {
        return hatchRevisions[index];
    }

    public long[] hatchRevisions() {
        return hatchRevisions.clone();
    }

    public boolean matches(HatchVersions hatches, long mode, long structure, long modifiers, long registry) {
        return hatchRevisions == hatches.frozen
                && controllerModeVersion == mode
                && structureVersion == structure
                && modifierVersion == modifiers
                && registrySnapshotVersion == registry;
    }

    public static final class HatchVersions {
        private final long[] live;
        private long[] frozen;

        public HatchVersions(long... revisions) {
            live = revisions.clone();
        }

        public void set(int index, long revision) {
            if (live[index] == revision) {
                return;
            }
            live[index] = revision;
            frozen = null;
        }

        private long[] freeze() {
            if (frozen == null) {
                frozen = live.clone();
            }
            return frozen;
        }
    }
}
