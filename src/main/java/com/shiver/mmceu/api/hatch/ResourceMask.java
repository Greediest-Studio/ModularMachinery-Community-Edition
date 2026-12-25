package com.shiver.mmceu.api.hatch;

public final class ResourceMask {
    public static final int ITEM = 1;
    public static final int FLUID = 1 << 1;
    public static final int ENERGY = 1 << 2;
    public static final int CONTROL = 1 << 3;
    public static final int UPGRADE = 1 << 4;
    public static final int CUSTOM = 1 << 5;

    private ResourceMask() {}
}
