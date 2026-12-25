package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.ResourceMask;
import net.minecraft.nbt.NBTTagCompound;

public final class GroupInputBehavior implements HatchBehavior {
    public static HatchSpec.Builder addTo(HatchSpec.Builder builder) {
        return builder.behavior(GroupInputBehavior::new).tooltip("tooltip.groupinput.block");
    }

    private HatchContext host;
    private int groupId;
    private boolean isolated;

    @Override
    public GroupInputBehavior newInstance() {
        return new GroupInputBehavior();
    }

    @Override
    public void onAttach(HatchContext ctx) {
        host = ctx;
        groupId = ctx.spec().defaultGroupId();
    }

    public int groupId() {
        return groupId;
    }

    public boolean isolated() {
        return isolated;
    }

    public void setGroupId(int value) {
        if (value == groupId) {
            return;
        }
        groupId = value;
        host.notifyContentChanged(ResourceMask.CONTROL);
    }

    public void setIsolated(boolean value) {
        if (isolated == value) {
            return;
        }
        isolated = value;
        host.notifyContentChanged(ResourceMask.CONTROL);
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        tag.setInteger("Group", groupId);
        tag.setBoolean("Isolated", isolated);
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        groupId = tag.hasKey("Group") ? tag.getInteger("Group") : ctx.spec().defaultGroupId();
        isolated = tag.getBoolean("Isolated");
    }
}
