package com.shiver.mmceu.api.structure;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class StructureDiagnostic {
    public static final int LIMIT = 16;

    public enum FaultKind {
        MISSING,
        WRONG_BLOCK,
        WRONG_STATE,
        WRONG_NBT,
        CHUNK_UNLOADED
    }

    public static final class Fault {
        public final int x, y, z;
        public final FaultKind kind;
        public final String expectedSummary;

        public Fault(int x, int y, int z, FaultKind kind, String expectedSummary) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.kind = Objects.requireNonNull(kind);
            this.expectedSummary = Objects.requireNonNull(expectedSummary);
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Fault)) {
                return false;
            }
            Fault that = (Fault) other;
            return x == that.x
                    && y == that.y
                    && z == that.z
                    && kind == that.kind
                    && expectedSummary.equals(that.expectedSummary);
        }

        @Override
        public int hashCode() {
            return Objects.hash(x, y, z, kind, expectedSummary);
        }
    }

    public final int totalFaults;
    public final List<Fault> faults;

    private StructureDiagnostic(Fault fault) {
        totalFaults = 1;
        faults = Collections.singletonList(fault);
    }

    public static StructureDiagnostic single(int x, int y, int z, MatchFailure failure, BlockMatcher expected) {
        return new StructureDiagnostic(
                new Fault(x, y, z, FaultKind.valueOf(failure.name()), expected.describeExpected()));
    }

    public StructureDiagnostic(int totalFaults, List<Fault> firstFaults) {
        if (totalFaults < 0 || firstFaults.size() != Math.min(totalFaults, LIMIT)) {
            throw new IllegalArgumentException("Inconsistent fault counts");
        }
        this.totalFaults = totalFaults;
        this.faults = Collections.unmodifiableList(new ArrayList<>(firstFaults));
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof StructureDiagnostic)) {
            return false;
        }
        StructureDiagnostic that = (StructureDiagnostic) other;
        return totalFaults == that.totalFaults && faults.equals(that.faults);
    }

    @Override
    public int hashCode() {
        return 31 * totalFaults + faults.hashCode();
    }

    public static final class Builder {
        private final List<Fault> first = new ArrayList<>();
        private int count;

        public void add(int x, int y, int z, FaultKind kind, String summary) {
            if (count < LIMIT) {
                first.add(new Fault(x, y, z, kind, summary));
            }
            count++;
        }

        public void add(int x, int y, int z, FaultKind kind, BlockMatcher expected) {
            if (count < LIMIT) {
                first.add(new Fault(x, y, z, kind, expected.describeExpected()));
            }
            count++;
        }

        public StructureDiagnostic build() {
            return new StructureDiagnostic(count, first);
        }
    }
}
