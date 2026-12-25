package com.shiver.mmceu.hatch.resource;

import io.netty.buffer.ByteBuf;
import java.io.IOException;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.PacketBuffer;

final class StackTags {
    private StackTags() {}

    static NBTTagCompound copy(NBTTagCompound tag) {
        return tag == null ? null : tag.copy();
    }

    static void write(ByteBuf buf, NBTTagCompound tag) {
        new PacketBuffer(buf).writeCompoundTag(tag);
    }

    static NBTTagCompound read(ByteBuf buf) {
        try {
            return new PacketBuffer(buf).readCompoundTag();
        } catch (IOException ex) {
            throw new IllegalArgumentException("Invalid resource NBT", ex);
        }
    }
}
