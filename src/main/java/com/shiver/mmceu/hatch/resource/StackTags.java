package com.shiver.mmceu.hatch.resource;

import com.google.gson.JsonObject;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.JsonToNBT;
import net.minecraft.nbt.NBTException;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.PacketBuffer;

import java.io.IOException;

final class StackTags {
    private StackTags() {}

    static NBTTagCompound copy(NBTTagCompound tag) { return tag == null ? null : tag.copy(); }

    static NBTTagCompound read(JsonObject json) {
        if (!json.has("nbt") || json.get("nbt").isJsonNull()) return null;
        try {
            return JsonToNBT.getTagFromJson(json.get("nbt").isJsonObject()
                    ? json.get("nbt").toString() : json.get("nbt").getAsString());
        } catch (NBTException ex) {
            throw new IllegalArgumentException("Invalid resource NBT", ex);
        }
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
