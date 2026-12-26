package com.shiver.mmceu.structure.spec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.util.EnumFacing;

public final class DynamicPatternSpec {
    public final String name;
    public final int startX, startY, startZ, dx, dy, dz, minRepeats, maxRepeats;
    public final StructureBlueprint.Cells slice, end;
    public final List<EnumFacing> faces;
    final boolean explicitStep;

    public int directions() {
        return explicitStep ? 1 : faces.size();
    }

    public int stepX(int d) {
        return explicitStep ? dx : faces.get(d).getXOffset();
    }

    public int stepY(int d) {
        return explicitStep ? dy : faces.get(d).getYOffset();
    }

    public int stepZ(int d) {
        return explicitStep ? dz : faces.get(d).getZOffset();
    }

    private DynamicPatternSpec(Builder b) {
        explicitStep = b.explicitStep;
        faces = Collections.unmodifiableList(new ArrayList<>(b.faces));
        if (b.name.trim().isEmpty()
                || (explicitStep ? b.dx == 0 && b.dy == 0 && b.dz == 0 : faces.isEmpty())
                || b.min < 0
                || b.max < Math.max(1, b.min)
                || b.max > StructureOffset.MAX_WIDTH) {
            throw new IllegalArgumentException("Invalid repeat specification " + b.name + " (" + b.min + ".." + b.max
                    + ", maximum " + StructureOffset.MAX_WIDTH + ")");
        }
        name = b.name;
        StructureOffset.check(b.x, b.y, b.z);
        if (explicitStep) {
            StructureOffset.check(b.dx, b.dy, b.dz);
        }
        startX = b.x;
        startY = b.y;
        startZ = b.z;
        dx = explicitStep ? b.dx : faces.get(0).getXOffset();
        dy = explicitStep ? b.dy : faces.get(0).getYOffset();
        dz = explicitStep ? b.dz : faces.get(0).getZOffset();
        minRepeats = b.min;
        maxRepeats = b.max;
        slice = new StructureBlueprint.Cells(b);
        end = b.end == null ? null : new StructureBlueprint.Cells(b.end);
        if (end != null && end.size() == 0) {
            throw new IllegalArgumentException("Empty end slice " + name);
        }
        if (slice.size() == 0) {
            throw new IllegalArgumentException("Empty slice " + name);
        }
    }

    public static Builder builder(String name) {
        return new Builder(name);
    }

    public static final class EndBuilder extends StructureBlueprint.Placements<EndBuilder> {
        private EndBuilder() {}

        @Override
        EndBuilder self() {
            return this;
        }
    }

    public static final class Builder extends StructureBlueprint.Placements<Builder> {
        private final String name;
        private final List<EnumFacing> faces = new ArrayList<>();
        private boolean explicitStep;
        private EndBuilder end;
        private int x, y, z, dx, dy, dz, min, max;

        private Builder(String name) {
            this.name = name;
        }

        @Override
        Builder self() {
            return this;
        }

        public Builder start(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
            return this;
        }

        public Builder step(int dx, int dy, int dz) {
            explicitStep = true;
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
            return this;
        }

        public Builder face(EnumFacing face) {
            if (!faces.contains(face)) {
                faces.add(face);
            }
            return this;
        }

        public EndBuilder end() {
            if (end == null) {
                end = new EndBuilder();
            }
            return end;
        }

        public Builder repeats(int min, int max) {
            this.min = min;
            this.max = max;
            return this;
        }

        public DynamicPatternSpec build() {
            return new DynamicPatternSpec(this);
        }
    }
}
