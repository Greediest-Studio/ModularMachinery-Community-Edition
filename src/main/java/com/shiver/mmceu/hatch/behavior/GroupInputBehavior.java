package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiAction;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.ResourceMask;
import javax.annotation.Nullable;
import net.minecraft.entity.player.EntityPlayerMP;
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
    public void appendGuiStatus(HatchContext ctx, NBTTagCompound tag) {
        tag.setInteger("GroupId", groupId);
        tag.setBoolean("GroupIsolated", isolated);
        tag.setString("ValueKey", "gui.hatch.group_id");
    }

    @Override
    public boolean handleGuiAction(HatchContext ctx, @Nullable EntityPlayerMP player, HatchGuiAction action) {
        switch (action.type()) {
            case SET_GROUP_ISOLATED -> {
                setIsolated(action.flag());
                return true;
            }
            case SET_GROUP_ID, CONTROL_EXACT -> {
                int next = Math.max(0, action.amount());
                if (next != groupId) {
                    ctx.resetCoalescingWindow();
                    setGroupId(next);
                }
                return true;
            }
            case CONTROL_STEP -> {
                int next = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, (long) groupId + action.amount()));
                if (next != groupId) {
                    ctx.resetCoalescingWindow();
                    setGroupId(next);
                }
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        tag.setInteger("Group", groupId);
        tag.setBoolean("Isolated", isolated);
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        groupId = tag.hasKey("Group")
                ? Math.max(0, tag.getInteger("Group"))
                : ctx.spec().defaultGroupId();
        isolated = tag.getBoolean("Isolated");
    }
}
