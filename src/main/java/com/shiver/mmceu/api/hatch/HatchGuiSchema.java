package com.shiver.mmceu.api.hatch;

public final class HatchGuiSchema {
    public enum Kind {
        ITEM_GRID,
        FLUID_TANKS,
        ENERGY_BAR,
        HEADER_BAR,
        PARALLEL,
        UPGRADES,
        SMART,
        GROUP,
        NONE
    }

    private final Kind kind;
    private final int columns, rows, count;

    private HatchGuiSchema(Kind kind, int columns, int rows, int count) {
        if (columns < 0 || rows < 0 || count < 0 || (count == 0 && kind != Kind.NONE)) {
            throw new IllegalArgumentException("Invalid GUI dimensions");
        }
        this.kind = kind;
        this.columns = columns;
        this.rows = rows;
        this.count = count;
    }

    public Kind kind() {
        return kind;
    }

    public int columns() {
        return columns;
    }

    public int rows() {
        return rows;
    }

    public int count() {
        return count;
    }

    public int filterCount() {
        return kind == Kind.GROUP ? 9 : count;
    }

    public int groupTankCount() {
        return kind == Kind.GROUP ? 2 : 0;
    }

    public static HatchGuiSchema itemGrid(int cols, int rows) {
        return new HatchGuiSchema(Kind.ITEM_GRID, cols, rows, Math.multiplyExact(cols, rows));
    }

    public static HatchGuiSchema itemSlots(int slots) {
        int cols = Math.min(9, slots);
        if (cols <= 0) {
            throw new IllegalArgumentException("Invalid slots");
        }
        return new HatchGuiSchema(Kind.ITEM_GRID, cols, 1 + (slots - 1) / cols, slots);
    }

    public static HatchGuiSchema singleFluidTank() {
        return multiFluidTanks(1);
    }

    public static HatchGuiSchema multiFluidTanks(int n) {
        return new HatchGuiSchema(Kind.FLUID_TANKS, n, 1, n);
    }

    public static HatchGuiSchema energyBar() {
        return new HatchGuiSchema(Kind.ENERGY_BAR, 1, 1, 1);
    }

    public static HatchGuiSchema singleBarWithHeader() {
        return new HatchGuiSchema(Kind.HEADER_BAR, 1, 1, 1);
    }

    public static HatchGuiSchema parallelControl() {
        return new HatchGuiSchema(Kind.PARALLEL, 1, 1, 1);
    }

    public static HatchGuiSchema upgradeBus(int n) {
        return new HatchGuiSchema(Kind.UPGRADES, n, 1, n);
    }

    public static HatchGuiSchema smartInterface() {
        return new HatchGuiSchema(Kind.SMART, 1, 1, 1);
    }

    public static HatchGuiSchema groupInput() {
        return new HatchGuiSchema(Kind.GROUP, 1, 1, 1);
    }

    public static HatchGuiSchema none() {
        return new HatchGuiSchema(Kind.NONE, 0, 0, 0);
    }
}
