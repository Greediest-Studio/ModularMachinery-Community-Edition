package com.shiver.mmceu.machine.mode;

import java.util.*;
import net.minecraft.nbt.NBTTagCompound;

public final class ModeState {
    private final ControllerMode[] modes;
    private final Map<String, List<Integer>> groups = new LinkedHashMap<>();
    private final Map<String, Integer> selected = new LinkedHashMap<>();
    private final String[] names;
    private final Runnable changed;
    private Map<String, Integer> snapshot;
    private long version;

    public ModeState(List<String> ids, Runnable changed) {
        this.changed = changed;
        modes = new ControllerMode[Math.max(1, ids.size())];
        Set<String> unique = new HashSet<>();
        for (int i = 0; i < modes.length; i++) {
            String id = ids.isEmpty() ? "default" : ids.get(i);
            if (!unique.add(id)) {
                throw new IllegalArgumentException("Duplicate mode " + id);
            }
            String group = group(id);
            groups.computeIfAbsent(group, ignored -> new ArrayList<>()).add(i);
            selected.putIfAbsent(group, i);
            modes[i] = new ControllerMode(id, i, id);
        }
        names = groups.keySet().toArray(new String[0]);
        freeze();
    }

    private static String group(String id) {
        int split = id.lastIndexOf('=');
        if (split > 0) {
            try {
                Integer.parseInt(id.substring(split + 1));
                return id.substring(0, split);
            } catch (NumberFormatException ignored) {
            }
        }
        return "";
    }

    private void freeze() {
        Map<String, Integer> values = new LinkedHashMap<>();
        for (String name : names) {
            if (name.isEmpty()) {
                continue;
            }
            values.put(name, Integer.parseInt(modes[selected.get(name)].id.substring(name.length() + 1)));
        }
        snapshot = Collections.unmodifiableMap(values);
    }

    public Map<String, Integer> snapshot() {
        return snapshot;
    }

    public int size() {
        return modes.length;
    }

    public int groupCount() {
        return names.length;
    }

    public String groupName(int group) {
        return names[group];
    }

    public List<Integer> groupOptions(int group) {
        return Collections.unmodifiableList(groups.get(names[group]));
    }

    public ControllerMode current() {
        return current(0);
    }

    public ControllerMode current(int group) {
        return modes[selected.get(names[group % names.length])];
    }

    public long version() {
        return version;
    }

    public int get(String name) {
        Integer value = snapshot.get(name);
        if (value != null) {
            return value;
        }
        if (groups.containsKey("")) {
            for (ControllerMode mode : modes) {
                if (mode.id.equals(name)) {
                    return selected.get("");
                }
            }
        }
        return -1;
    }

    public boolean select(String name, int value) {
        if (snapshot.containsKey(name)) {
            for (int index : groups.get(name)) {
                if (modes[index].id.equals(name + "=" + value)) {
                    return select(index);
                }
            }
            return false;
        }
        return get(name) >= 0
                && value >= 0
                && value < modes.length
                && group(modes[value].id).isEmpty()
                && select(value);
    }

    public int next(int group) {
        String name = names[group % names.length];
        List<Integer> options = groups.get(name);
        return options.get((options.indexOf(selected.get(name)) + 1) % options.size());
    }

    public boolean select(int next) {
        if (next < 0 || next >= modes.length) {
            throw new IllegalArgumentException("Unknown mode");
        }
        String name = group(modes[next].id);
        if (selected.get(name) == next) {
            return false;
        }
        selected.put(name, next);
        freeze();
        version++;
        changed.run();
        return true;
    }

    public int[] indices() {
        int[] result = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            result[i] = selected.get(names[i]);
        }
        return result;
    }

    public void write(NBTTagCompound tag) {
        tag.setString("Mode", current().id);
        NBTTagCompound values = new NBTTagCompound();
        selected.forEach((name, index) -> values.setString(name, modes[index].id));
        tag.setTag("ModeGroups", values);
        tag.setLong("ModeVersion", version);
    }

    public void read(NBTTagCompound tag) {
        version = Math.max(version, tag.getLong("ModeVersion"));
        NBTTagCompound saved = tag.getCompoundTag("ModeGroups");
        for (String name : names) {
            List<Integer> options = groups.get(name);
            String id = saved.hasKey(name) ? saved.getString(name) : tag.getString("Mode");
            selected.put(name, options.get(0));
            for (int index : options) {
                if (modes[index].id.equals(id)) {
                    selected.put(name, index);
                }
            }
        }
        freeze();
    }
}
