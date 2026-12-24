package com.shiver.mmceu.compat.crafttweaker.value;

import crafttweaker.annotations.ZenRegister;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.SmartInterfaceType")
public class SmartInterfaceType implements Comparable<SmartInterfaceType> {
    //智能数据接口的类型，在一个机械内应当是独一无二的
    private final String type;
    //智能数据接口的默认数值
    private final float  defaultValue;
    //智能数据接口的 GUI 显示信息（在数值信息上方）（若为空则使用默认信息）
    private       String headerInfo          = "";
    //智能数据接口的 GUI 数值显示信息（若为空则使用默认信息）
    private       String valueInfo           = "";
    //智能数据接口的 GUI 显示信息（在数值信息下方）（若为空则使用默认信息）
    private       String footerInfo          = "";
    //当控制器检查配方不匹配数值时显示的信息（若为空则使用默认信息）
    private       String notEqualMessage     = "";
    //JEI 配方中提示的信息（若为空则使用默认信息）
    private       String jeiTooltip          = "";
    private       int    jeiTooltipArgsCount = 2;
    private       int    priority            = 0;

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
        return another.priority - priority;
    }
}
