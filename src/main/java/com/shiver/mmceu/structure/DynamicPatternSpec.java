package com.shiver.mmceu.structure;

import static com.shiver.mmceu.structure.StructureBlueprint.coordinate;

public final class DynamicPatternSpec {
    public final String name;
    public final int startX, startY, startZ, dx, dy, dz, minRepeats, maxRepeats;
    public final StructureBlueprint.Cells slice;

    private DynamicPatternSpec(Builder b) {
        if (b.name.trim().isEmpty() || (b.dx == 0 && b.dy == 0 && b.dz == 0)
                || b.min < 0 || b.max < Math.max(1, b.min) || b.max > StructureBlueprint.MAX_EDGE) {
            throw new IllegalArgumentException("Invalid repeat specification " + b.name);
        }
        name = b.name;
        startX = coordinate(b.x);
        startY = coordinate(b.y);
        startZ = coordinate(b.z);
        dx = coordinate(b.dx);
        dy = coordinate(b.dy);
        dz = coordinate(b.dz);
        minRepeats = b.min;
        maxRepeats = b.max;
        slice = new StructureBlueprint.Cells(b);
        if (slice.size() == 0) throw new IllegalArgumentException("Empty slice " + name);
    }

    public static Builder builder(String name) { return new Builder(name); }

    public static final class Builder extends StructureBlueprint.Placements<Builder> {
        private final String name;
        private int x, y, z, dx, dy, dz, min, max;
        private Builder(String name) { this.name = name; }
        @Override Builder self() { return this; }

        public Builder start(int x, int y, int z) { this.x = x; this.y = y; this.z = z; return this; }
        public Builder step(int dx, int dy, int dz) { this.dx = dx; this.dy = dy; this.dz = dz; return this; }
        public Builder repeats(int min, int max) { this.min = min; this.max = max; return this; }
        public DynamicPatternSpec build() { return new DynamicPatternSpec(this); }
    }
}
