package com.shiver.mmceu.compat.crafttweaker;

import crafttweaker.api.data.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.*;

public final class ScriptData implements IDataConverter<NBTBase> {
    private static final ScriptData INSTANCE = new ScriptData();

    private ScriptData() {}

    public static IData empty() {
        return new DataMap(new LinkedHashMap<>(), false);
    }

    public static NBTTagCompound write(IData value) {
        NBTBase converted = value.convert(INSTANCE);
        if (!(converted instanceof NBTTagCompound)) {
            throw new IllegalArgumentException("Expected compound data");
        }
        return (NBTTagCompound) converted;
    }

    public static IData read(NBTBase tag) {
        switch (tag.getId()) {
            case 1:
                return new DataByte(((NBTTagByte) tag).getByte());
            case 2:
                return new DataShort(((NBTTagShort) tag).getShort());
            case 3:
                return new DataInt(((NBTTagInt) tag).getInt());
            case 4:
                return new DataLong(((NBTTagLong) tag).getLong());
            case 5:
                return new DataFloat(((NBTTagFloat) tag).getFloat());
            case 6:
                return new DataDouble(((NBTTagDouble) tag).getDouble());
            case 7:
                return new DataByteArray(((NBTTagByteArray) tag).getByteArray().clone(), false);
            case 8:
                return new DataString(((NBTTagString) tag).getString());
            case 9:
                List<IData> list = new ArrayList<>();
                for (NBTBase element : (NBTTagList) tag) {
                    list.add(read(element));
                }
                return new DataList(list, false);
            case 10:
                NBTTagCompound compound = (NBTTagCompound) tag;
                Map<String, IData> values = new LinkedHashMap<>();
                for (String key : compound.getKeySet()) {
                    values.put(key, read(compound.getTag(key)));
                }
                return new DataMap(values, false);
            case 11:
                return new DataIntArray(((NBTTagIntArray) tag).getIntArray().clone(), false);
            default:
                throw new IllegalArgumentException("Unsupported tag type " + tag.getId());
        }
    }

    @Override
    public NBTBase fromBool(boolean value) {
        return fromByte((byte) (value ? 1 : 0));
    }

    @Override
    public NBTBase fromByte(byte value) {
        return new NBTTagByte(value);
    }

    @Override
    public NBTBase fromShort(short value) {
        return new NBTTagShort(value);
    }

    @Override
    public NBTBase fromInt(int value) {
        return new NBTTagInt(value);
    }

    @Override
    public NBTBase fromLong(long value) {
        return new NBTTagLong(value);
    }

    @Override
    public NBTBase fromFloat(float value) {
        return new NBTTagFloat(value);
    }

    @Override
    public NBTBase fromDouble(double value) {
        return new NBTTagDouble(value);
    }

    @Override
    public NBTBase fromString(String value) {
        return new NBTTagString(value);
    }

    @Override
    public NBTBase fromByteArray(byte[] value) {
        return new NBTTagByteArray(value.clone());
    }

    @Override
    public NBTBase fromIntArray(int[] value) {
        return new NBTTagIntArray(value.clone());
    }

    @Override
    public NBTBase fromList(List<IData> values) {
        NBTTagList list = new NBTTagList();
        for (IData value : values) {
            NBTBase item = value.convert(this);
            if (list.tagCount() > 0 && list.getTagType() != item.getId()) {
                throw new IllegalArgumentException("Mixed NBT list element types");
            }
            list.appendTag(item);
        }
        return list;
    }

    @Override
    public NBTBase fromMap(Map<String, IData> values) {
        NBTTagCompound result = new NBTTagCompound();
        values.forEach((key, value) -> result.setTag(key, value.convert(this)));
        return result;
    }
}
