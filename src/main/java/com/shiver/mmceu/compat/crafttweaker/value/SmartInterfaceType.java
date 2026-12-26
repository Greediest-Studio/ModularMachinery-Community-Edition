package com.shiver.mmceu.compat.crafttweaker.value;

import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.SmartInterfaceType")
public class SmartInterfaceType implements Comparable<SmartInterfaceType> {
    private final String type;
    private final float defaultValue;
    private String headerInfo = "";
    private String valueInfo = "";
    private String footerInfo = "";
    private String notEqualMessage = "";
    private String jeiTooltip = "";
    private int jeiTooltipArgsCount = 2;
    private int priority = 0;

    public SmartInterfaceType(String type, float defaultValue) {
        this.type = type;
        this.defaultValue = defaultValue;
    }

    @ZenMethod
    public static SmartInterfaceType create(String type, float defaultValue) {
        return new SmartInterfaceType(type, defaultValue);
    }

    @ZenGetter("type")
    public String getType() {
        return type;
    }

    @ZenGetter("defaultValue")
    public float getDefaultValue() {
        return defaultValue;
    }

    @ZenGetter("headerInfo")
    public String getHeaderInfo() {
        return headerInfo;
    }

    @ZenMethod
    public SmartInterfaceType setHeaderInfo(String headerInfo) {
        this.headerInfo = headerInfo;
        return this;
    }

    @ZenGetter("valueInfo")
    public String getValueInfo() {
        return valueInfo;
    }

    @ZenMethod
    public SmartInterfaceType setValueInfo(String valueInfo) {
        this.valueInfo = valueInfo;
        return this;
    }

    @ZenGetter("footerInfo")
    public String getFooterInfo() {
        return footerInfo;
    }

    @ZenMethod
    public SmartInterfaceType setFooterInfo(String footerInfo) {
        this.footerInfo = footerInfo;
        return this;
    }

    @ZenGetter("notEqualMessage")
    public String getNotEqualMessage() {
        return notEqualMessage;
    }

    @ZenMethod
    public SmartInterfaceType setNotEqualMessage(String notEqualMessage) {
        this.notEqualMessage = notEqualMessage;
        return this;
    }

    @ZenGetter("jeiTooltip")
    public String getJeiTooltip() {
        return jeiTooltip;
    }

    @ZenGetter("jeiTooltipArgsCount")
    public int getJeiTooltipArgsCount() {
        return jeiTooltipArgsCount;
    }

    @ZenGetter("priority")
    public int getPriority() {
        return priority;
    }

    @ZenMethod
    public SmartInterfaceType setPriority(int priority) {
        this.priority = priority;
        return this;
    }

    @ZenMethod
    public SmartInterfaceType setJeiTooltip(String jeiTooltip, int argsCount) {
        this.jeiTooltip = jeiTooltip;
        this.jeiTooltipArgsCount = argsCount;
        return this;
    }

    @Override
    public int compareTo(SmartInterfaceType another) {
        return Integer.compare(another.priority, priority);
    }
}
