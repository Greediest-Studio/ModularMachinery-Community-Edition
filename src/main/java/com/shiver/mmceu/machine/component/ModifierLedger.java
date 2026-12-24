package com.shiver.mmceu.machine.component;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Only rebuild on changes. Structure keys are packed positions, other layers use stable source IDs. */
public final class ModifierLedger {
    public enum Layer { STRUCTURE, UPGRADE, SCRIPT }

    public static final class Factor {
        public final int ordinal;
        public final double input, output, duration;

        public Factor(int ordinal, double input, double output, double duration) {
            if (ordinal < 0 || input < 0 || output < 0 || duration <= 0
                    || !Double.isFinite(input + output + duration)) throw new IllegalArgumentException("Invalid modifier");
            this.ordinal = ordinal;
            this.input = input;
            this.output = output;
            this.duration = duration;
        }

        @Override public boolean equals(Object o) {
            if (!(o instanceof Factor)) return false;
            Factor f = (Factor) o;
            return ordinal == f.ordinal && input == f.input && output == f.output && duration == f.duration;
        }
        @Override public int hashCode() { return Objects.hash(ordinal, input, output, duration); }
    }

    public static final class ResolvedModifiers {
        private final double[] inputs, outputs;
        public final double duration;
        public final int zeroCostInputResourceMask;
        public final long modifierVersion;

        private ResolvedModifiers(int size, Iterable<Map<Long, Factor>> layers, long version) {
            inputs = new double[size];
            outputs = new double[size];
            Arrays.fill(inputs, 1);
            Arrays.fill(outputs, 1);
            double time = 1;
            int mask = 0;
            for (Map<Long, Factor> layer : layers) {
                for (Factor f : layer.values()) {
                    inputs[f.ordinal] *= f.input;
                    outputs[f.ordinal] *= f.output;
                    time *= f.duration;
                    if (inputs[f.ordinal] == 0) mask |= 1 << f.ordinal;
                }
            }
            duration = time;
            zeroCostInputResourceMask = mask;
            modifierVersion = version;
        }

        public double input(int ordinal) { return inputs[ordinal]; }
        public double output(int ordinal) { return outputs[ordinal]; }
    }

    private final Map<Layer, Map<Long, Factor>> layers = new java.util.EnumMap<>(Layer.class);
    private final int size;
    private final Runnable changed;
    private ResolvedModifiers frozen;

    public ModifierLedger(int size, Runnable changed) {
        if (size < 0 || size > Integer.SIZE) throw new IllegalArgumentException("Resource mask capacity exceeded");
        this.size = size;
        this.changed = changed;
        for (Layer layer : Layer.values()) layers.put(layer, new LinkedHashMap<>());
        frozen = new ResolvedModifiers(size, layers.values(), 0);
    }

    /** Read on the controller thread. Factors are immutable. */
    public Map<Long, Factor> sources(Layer layer) {
        return java.util.Collections.unmodifiableMap(layers.get(layer));
    }

    public ResolvedModifiers resolved() { return frozen; }

    public void set(Layer layer, long key, Factor factor) {
        if (factor != null && factor.ordinal >= size) throw new IllegalArgumentException("Unknown resource");
        Map<Long, Factor> entries = layers.get(layer);
        Factor old = factor == null ? entries.remove(key) : entries.put(key, factor);
        if (!Objects.equals(old, factor)) rebuild();
    }

    public void replaceStructure(Map<Long, Factor> entries) {
        if (entries.equals(layers.get(Layer.STRUCTURE))) return;
        for (Factor f : entries.values()) if (f.ordinal >= size) throw new IllegalArgumentException("Unknown resource");
        layers.put(Layer.STRUCTURE, new LinkedHashMap<>(entries));
        rebuild();
    }

    private void rebuild() {
        frozen = new ResolvedModifiers(size, layers.values(), frozen.modifierVersion + 1);
        changed.run();
    }

    public void write(NBTTagCompound tag) {
        tag.setLong("ModifierVersion", frozen.modifierVersion);
        for (Layer layer : Layer.values()) {
            NBTTagList list = new NBTTagList();
            layers.get(layer).forEach((key, f) -> {
                NBTTagCompound data = new NBTTagCompound();
                data.setLong("Key", key);
                data.setInteger("Type", f.ordinal);
                data.setDouble("Input", f.input);
                data.setDouble("Output", f.output);
                data.setDouble("Duration", f.duration);
                list.appendTag(data);
            });
            tag.setTag(layer.name(), list);
        }
    }

    public void read(NBTTagCompound tag) {
        for (Layer layer : Layer.values()) {
            Map<Long, Factor> entries = layers.get(layer);
            entries.clear();
            NBTTagList list = tag.getTagList(layer.name(), 10);
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound data = list.getCompoundTagAt(i);
                int type = data.getInteger("Type");
                if (type >= 0 && type < size) entries.put(data.getLong("Key"), new Factor(type, data.getDouble("Input"),
                        data.getDouble("Output"), data.getDouble("Duration")));
            }
        }
        frozen = new ResolvedModifiers(size, layers.values(), Math.max(frozen.modifierVersion, tag.getLong("ModifierVersion")));
    }
}
