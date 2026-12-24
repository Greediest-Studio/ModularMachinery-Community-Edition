package github.kasuminova.mmce.common.util.concurrent;

import stanhebben.zenscript.annotations.ZenClass;

@ZenClass("mods.modularmachinery.Action")
@FunctionalInterface
public interface Action {
    void doAction();
}
