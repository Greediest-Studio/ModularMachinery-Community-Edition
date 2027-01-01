package com.shiver.mmceu.machine.component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

public final class ModifierLedger {
    private static final int OVERCLOCK_ORDINAL = -1;

    public enum Layer {
        STRUCTURE,
        UPGRADE,
        SCRIPT,
        OVERCLOCK
    }

    public static final class Factor {
        public final int ordinal;
        public final double input, output, duration, durationAdd, tickEnergy;
        public final double inputAdd, outputAdd, inputChanceAdd, outputChanceAdd, inputChanceScale, outputChanceScale;

        public Factor(int ordinal, double input, double output, double duration) {
            this(ordinal, input, output, duration, 0, 0, 0, 0, 0, 1, 1);
        }

        public Factor(
                int ordinal,
                double input,
                double output,
                double duration,
                double durationAdd,
                double inputAdd,
                double outputAdd,
                double inputChanceAdd,
                double outputChanceAdd,
                double inputChanceScale,
                double outputChanceScale) {
            if (!Double.isFinite(durationAdd
                    + inputAdd
                    + outputAdd
                    + inputChanceAdd
                    + outputChanceAdd
                    + inputChanceScale
                    + outputChanceScale)) {
                throw new IllegalArgumentException("Invalid adjustment");
            }
            this.durationAdd = durationAdd;
            this.inputAdd = inputAdd;
            this.outputAdd = outputAdd;
            this.inputChanceAdd = inputChanceAdd;
            this.outputChanceAdd = outputChanceAdd;
            this.inputChanceScale = inputChanceScale;
            this.outputChanceScale = outputChanceScale;
            if (ordinal < 0
                    || input < 0
                    || output < 0
                    || duration <= 0
                    || !Double.isFinite(input + output + duration)) {
                throw new IllegalArgumentException("Invalid modifier");
            }
            this.ordinal = ordinal;
            this.input = input;
            this.output = output;
            this.duration = duration;
            tickEnergy = 1;
        }

        private Factor(double duration, double energy) {
            if (duration < 0 || energy < 0 || !Double.isFinite(duration) || !Double.isFinite(energy)) {
                throw new IllegalArgumentException("Invalid overclock");
            }
            ordinal = OVERCLOCK_ORDINAL;
            input = output = inputChanceScale = outputChanceScale = 1;
            inputAdd = outputAdd = inputChanceAdd = outputChanceAdd = durationAdd = 0;
            this.duration = duration;
            this.tickEnergy = energy;
        }

        public static Factor overclock(double duration, double energy) {
            return new Factor(duration, energy);
        }

        public boolean adjustsLines() {
            return inputAdd != 0
                    || outputAdd != 0
                    || inputChanceAdd != 0
                    || outputChanceAdd != 0
                    || inputChanceScale != 1
                    || outputChanceScale != 1;
        }

        public NBTTagCompound write() {
            NBTTagCompound data = new NBTTagCompound();
            data.setInteger("Type", ordinal);
            data.setDouble("Input", input);
            data.setDouble("Output", output);
            data.setDouble("Duration", duration);
            if (ordinal == OVERCLOCK_ORDINAL) {
                data.setDouble("TickEnergy", tickEnergy);
            }
            data.setDouble("DurationAdd", durationAdd);
            data.setDouble("InputAdd", inputAdd);
            data.setDouble("OutputAdd", outputAdd);
            data.setDouble("InputChanceAdd", inputChanceAdd);
            data.setDouble("OutputChanceAdd", outputChanceAdd);
            data.setDouble("InputChanceScale", inputChanceScale);
            data.setDouble("OutputChanceScale", outputChanceScale);
            return data;
        }

        public static Factor read(NBTTagCompound data) {
            if (data.getInteger("Type") == OVERCLOCK_ORDINAL && data.hasKey("TickEnergy")) {
                return overclock(data.getDouble("Duration"), data.getDouble("TickEnergy"));
            }
            return new Factor(
                    data.getInteger("Type"),
                    data.getDouble("Input"),
                    data.getDouble("Output"),
                    data.getDouble("Duration"),
                    data.getDouble("DurationAdd"),
                    data.getDouble("InputAdd"),
                    data.getDouble("OutputAdd"),
                    data.getDouble("InputChanceAdd"),
                    data.getDouble("OutputChanceAdd"),
                    data.hasKey("InputChanceScale") ? data.getDouble("InputChanceScale") : 1,
                    data.hasKey("OutputChanceScale") ? data.getDouble("OutputChanceScale") : 1);
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Factor)) {
                return false;
            }
            Factor f = (Factor) o;
            return ordinal == f.ordinal
                    && input == f.input
                    && output == f.output
                    && tickEnergy == f.tickEnergy
                    && duration == f.duration
                    && durationAdd == f.durationAdd
                    && inputAdd == f.inputAdd
                    && outputAdd == f.outputAdd
                    && inputChanceAdd == f.inputChanceAdd
                    && outputChanceAdd == f.outputChanceAdd
                    && inputChanceScale == f.inputChanceScale
                    && outputChanceScale == f.outputChanceScale;
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    ordinal,
                    tickEnergy,
                    input,
                    output,
                    duration,
                    durationAdd,
                    inputAdd,
                    outputAdd,
                    inputChanceAdd,
                    outputChanceAdd,
                    inputChanceScale,
                    outputChanceScale);
        }
    }

    public static final class ResolvedModifiers {
        private final double[] inputs, outputs;
        public final double duration, durationAdd, tickEnergy;
        public final List<Factor> adjustments;
        public final int zeroCostInputResourceMask;
        public final int potentiallyFreeInputMask;
        public final long modifierVersion;

        private ResolvedModifiers(int size, Iterable<Map<Long, Factor>> layers, long version) {
            inputs = new double[size];
            outputs = new double[size];
            Arrays.fill(inputs, 1);
            Arrays.fill(outputs, 1);
            double time = 1;
            double added = 0;
            double clockTime = 1;
            double power = 1;
            List<Factor> costs = new ArrayList<>();
            int mask = 0;
            for (Map<Long, Factor> layer : layers) {
                for (Factor f : layer.values()) {
                    if (f.ordinal == OVERCLOCK_ORDINAL) {
                        clockTime = Math.min(Float.MAX_VALUE, clockTime * f.duration);
                        power = Math.min(Float.MAX_VALUE, power * f.tickEnergy);
                        continue;
                    }
                    inputs[f.ordinal] *= f.input;
                    outputs[f.ordinal] *= f.output;
                    time *= f.duration;
                    added += f.durationAdd;
                    if (f.adjustsLines()) {
                        costs.add(f);
                    }
                }
            }
            int rounded = 0;
            for (int i = 0; i < size; i++) {
                if (inputs[i] == 0) {
                    mask |= 1 << i;
                }
                if (inputs[i] < 0.5) {
                    rounded |= 1 << i;
                }
            }
            for (Factor f : costs) {
                if (f.inputAdd < 0) {
                    rounded |= 1 << f.ordinal;
                }
            }
            adjustments = Collections.unmodifiableList(costs);
            durationAdd = added;
            potentiallyFreeInputMask = rounded;
            duration = clockTime == 0 ? 0 : time * clockTime;
            tickEnergy = power;
            zeroCostInputResourceMask = mask;
            modifierVersion = version;
        }

        public double input(int ordinal) {
            return inputs[ordinal];
        }

        public double output(int ordinal) {
            return outputs[ordinal];
        }
    }

    private final Map<Layer, Map<Long, Factor>> layers = new EnumMap<>(Layer.class);
    private final int size;
    private final Runnable changed;
    private ResolvedModifiers frozen;

    public ModifierLedger(int size, Runnable changed) {
        if (size < 0 || size > Integer.SIZE) {
            throw new IllegalArgumentException("Resource mask capacity exceeded");
        }
        this.size = size;
        this.changed = changed;
        for (Layer layer : Layer.values()) {
            layers.put(layer, new LinkedHashMap<>());
        }
        frozen = new ResolvedModifiers(size, layers.values(), 0);
    }

    public Map<Long, Factor> sources(Layer layer) {
        return Collections.unmodifiableMap(layers.get(layer));
    }

    public ResolvedModifiers resolved() {
        return frozen;
    }

    public void set(Layer layer, long key, Factor factor) {
        if (factor != null
                && (factor.ordinal >= size || (factor.ordinal == OVERCLOCK_ORDINAL) != (layer == Layer.OVERCLOCK))) {
            throw new IllegalArgumentException("Unknown resource");
        }
        Map<Long, Factor> entries = layers.get(layer);
        Factor old = factor == null ? entries.remove(key) : entries.put(key, factor);
        if (!Objects.equals(old, factor)) {
            rebuild();
        }
    }

    void replaceOverclocks(Map<Long, Factor> factors) {
        if (layers.get(Layer.OVERCLOCK).equals(factors)) {
            return;
        }
        layers.put(Layer.OVERCLOCK, new LinkedHashMap<>(factors));
        rebuild();
    }

    public void replaceStructure(Map<Long, Factor> entries) {
        if (entries.equals(layers.get(Layer.STRUCTURE))) {
            return;
        }
        for (Factor f : entries.values()) {
            if (f.ordinal < 0 || f.ordinal >= size) {
                throw new IllegalArgumentException("Unknown resource");
            }
        }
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
                NBTTagCompound data = f.write();
                data.setLong("Key", key);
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
                if (layer == Layer.OVERCLOCK
                        ? type == OVERCLOCK_ORDINAL && data.hasKey("TickEnergy")
                        : type >= 0 && type < size) {
                    entries.put(data.getLong("Key"), Factor.read(data));
                }
            }
        }
        frozen = new ResolvedModifiers(
                size, layers.values(), Math.max(frozen.modifierVersion, tag.getLong("ModifierVersion")));
    }
}
