package hellfirepvp.modularmachinery.common.integration.crafttweaker.helper;

import stanhebben.zenscript.annotations.ZenClass;

@FunctionalInterface
@ZenClass("mods.modularmachinery.IFunction")
public interface IFunction<T, R> {
    R apply(T param);
}
