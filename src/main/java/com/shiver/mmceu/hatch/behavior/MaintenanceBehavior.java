package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.BlockServiceHatch;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.oredict.OreDictionary;

/** 维护仓行为：累积配方磨损、触发随机故障并支持手动/自动修复。 */
public final class MaintenanceBehavior implements HatchBehavior {
    private static final int LEGACY_MAINTENANCE_SLOTS = 6;
    private static final String[] DEFAULT_TOOL_IDS = {
        "diamond_sword", "diamond_pickaxe", "diamond_axe", "diamond_shovel", "diamond_hoe", "shears"
    };

    private final boolean automatic;
    private HatchContext host;
    private String[] entries;
    private List<Tool> tools;
    private boolean[] needed = new boolean[0];
    private float damage;
    private int countdown;

    public MaintenanceBehavior(boolean automatic) {
        this.automatic = automatic;
    }

    @Override
    public MaintenanceBehavior newInstance() {
        return new MaintenanceBehavior(automatic);
    }

    @Override
    public boolean requiresTick() {
        return automatic;
    }

    @Override
    public void onAttach(HatchContext ctx) {
        host = ctx;
    }

    @Override
    public void onLoad(HatchContext ctx) {
        resize();
    }

    /** 根据当前配置同步维护工具清单，配置无效时回退至默认原版工具集。 */
    private void resize() {
        String[] config = MMCEUConfig.current.maintenance.maintenanceItems;
        if (entries == config) {
            return;
        }
        entries = config;
        tools = new ArrayList<>();
        for (String entry : config) {
            Tool tool = Tool.parse(entry);
            if (tool != null) {
                tools.add(tool);
            }
        }
        if (tools.isEmpty()) {
            for (String id : DEFAULT_TOOL_IDS) {
                Tool tool = Tool.parse("minecraft:" + id);
                if (tool != null) {
                    tools.add(tool);
                }
            }
        }
        needed = Arrays.copyOf(needed, tools.size());
    }

    public boolean needsMaintenance() {
        resize();
        for (boolean broken : needed) {
            if (broken) {
                return true;
            }
        }
        return false;
    }

    public float damage() {
        return damage;
    }

    public void completed(float multiplier) {
        completed(multiplier, ThreadLocalRandom.current());
    }

    void completed(float multiplier, Random random) {
        if (!(multiplier > 0.0f)) {
            return;
        }
        resize();
        float delta = (float) MMCEUConfig.current.maintenance.baseDamagePerRecipe * multiplier;
        damage = Math.min(1.0f, damage + delta);

        boolean changed = false;
        for (int i = 0; i < needed.length; i++) {
            if (!needed[i] && random.nextFloat() < damage) {
                needed[i] = true;
                changed = true;
            }
        }
        if (changed) {
            sync();
        } else {
            host.markDirty();
        }
    }

    private void sync() {
        host.notifyContentChanged(ResourceMask.CONTROL | ResourceMask.SERVICE);
        BlockServiceHatch.updateIndicator(host, BlockServiceHatch.NEEDS_MAINTENANCE, needsMaintenance());
    }

    @Override
    public EnumActionResult onActivated(HatchContext ctx, EntityPlayer player, EnumHand hand) {
        return repair(player) ? EnumActionResult.SUCCESS : EnumActionResult.FAIL;
    }

    @Override
    public void onBlockStateChanged(HatchContext ctx, IBlockState before, IBlockState after) {
        if (!automatic
                && before.getValue(BlockServiceHatch.NEEDS_MAINTENANCE)
                && !after.getValue(BlockServiceHatch.NEEDS_MAINTENANCE)
                && needsMaintenance()) {
            Arrays.fill(needed, false);
            ctx.notifyContentChanged(ResourceMask.CONTROL | ResourceMask.SERVICE);
        }
    }

    @Override
    public void onTick(HatchContext ctx) {
        if (!automatic || ctx.world() == null || ctx.world().isRemote) {
            return;
        }
        if (!needsMaintenance()) {
            countdown = 0;
        } else if (countdown <= 0) {
            countdown = MMCEUConfig.current.maintenance.autoRepairDelayTicks;
            ctx.markDirty();
        } else if (--countdown == 0) {
            repairAll();
        }
    }

    public void repairAll() {
        resize();
        Arrays.fill(needed, false);
        damage = 0.0f;
        countdown = 0;
        sync();
    }

    public List<String> requiredTools() {
        resize();
        List<String> names = new ArrayList<>();
        for (int i = 0; i < needed.length; i++) {
            if (needed[i]) {
                names.add(tools.get(i).displayName());
            }
        }
        return names;
    }

    public boolean repair(EntityPlayer player) {
        if (host.world() != null && host.world().isRemote) {
            return true;
        }
        if (!needsMaintenance()) {
            return false;
        }

        var inventory = player.inventory;
        boolean repaired = false;
        for (int i = 0; i < needed.length; i++) {
            if (!needed[i]) {
                continue;
            }
            Tool tool = tools.get(i);
            for (int slot = 0; slot < inventory.getSizeInventory(); slot++) {
                ItemStack stack = inventory.getStackInSlot(slot);
                if (!tool.matches(stack) || !tool.consume(stack, player)) {
                    continue;
                }
                if (stack.isEmpty()) {
                    inventory.setInventorySlotContents(slot, ItemStack.EMPTY);
                }
                needed[i] = false;
                repaired = true;
                break;
            }
        }

        if (repaired) {
            damage = 0.0f;
            if (!needsMaintenance()) {
                countdown = 0;
            }
            inventory.markDirty();
            sync();
            player.sendStatusMessage(new TextComponentTranslation("message.mmceu.maintenance.repaired"), true);
        }
        return repaired;
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        resize();
        tag.setInteger("maintenanceCount", needed.length);
        for (int i = 0; i < needed.length; i++) {
            tag.setBoolean("maintenanceNeeded" + i, needed[i]);
        }
        tag.setFloat("damageAccumulator", damage);
        if (automatic) {
            tag.setInteger("repairCountdown", countdown);
        }
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        resize();
        Arrays.fill(needed, false);

        // 兼容当前逐项布尔键及两种历史 NBT 存档格式
        if (tag.hasKey("maintenanceCount") || tag.hasKey("maintenanceNeeded0")) {
            int count = tag.hasKey("maintenanceCount") ? tag.getInteger("maintenanceCount") : LEGACY_MAINTENANCE_SLOTS;
            for (int i = 0; i < Math.min(needed.length, count); i++) {
                if (tag.hasKey("maintenanceNeeded" + i)) {
                    needed[i] = tag.getBoolean("maintenanceNeeded" + i);
                }
            }
        } else if (tag.hasKey("needsMaintenance")) {
            Arrays.fill(
                    needed, 0, Math.min(needed.length, LEGACY_MAINTENANCE_SLOTS), tag.getBoolean("needsMaintenance"));
        } else if (tag.hasKey("maintenanceNeeded")) {
            byte[] flags = tag.getByteArray("maintenanceNeeded");
            for (int i = 0; i < Math.min(needed.length, flags.length); i++) {
                needed[i] = flags[i] != 0;
            }
        }

        float value = tag.getFloat("damageAccumulator");
        damage = Float.isFinite(value) ? Math.min(1.0f, Math.max(0.0f, value)) : 0.0f;
        countdown = automatic ? Math.max(0, tag.getInteger("repairCountdown")) : 0;
    }

    private static final class Tool {
        final Item item;
        final String ore;
        final int meta;
        final int cost;

        Tool(Item item, String ore, int meta, int cost) {
            this.item = item;
            this.ore = ore;
            this.meta = Math.max(0, meta);
            this.cost = Math.max(0, cost);
        }

        static Tool parse(String entry) {
            if (entry == null) {
                return null;
            }
            String raw = entry.trim();
            if (raw.isEmpty() || raw.startsWith("#")) {
                return null;
            }
            try {
                String[] parts = raw.split(":", 3);
                if (parts.length < 2 || parts[1].trim().isEmpty()) {
                    return null;
                }
                int cost = parts.length == 3 ? Integer.parseInt(parts[2].trim()) : 1;
                if ("ore".equals(parts[0]) && raw.indexOf('@') < 0) {
                    return new Tool(null, parts[1].trim(), 0, cost);
                }
                String[] path = parts[1].split("@", 2);
                ResourceLocation id = new ResourceLocation(parts[0], path[0]);
                int meta = path.length == 2 ? Integer.parseInt(path[1].trim()) : 0;
                return Item.REGISTRY.containsKey(id) ? new Tool(Item.REGISTRY.getObject(id), null, meta, cost) : null;
            } catch (IllegalArgumentException invalid) {
                return null;
            }
        }

        String displayName() {
            return ore == null ? new ItemStack(item, 1, meta).getDisplayName() : ore;
        }

        boolean matches(ItemStack stack) {
            if (stack.isEmpty()) {
                return false;
            }
            if (ore == null) {
                return stack.getItem() == item && (item.isDamageable() || stack.getMetadata() == meta);
            }
            int target = OreDictionary.getOreID(ore);
            for (int id : OreDictionary.getOreIDs(stack)) {
                if (id == target) {
                    return true;
                }
            }
            return false;
        }

        boolean consume(ItemStack stack, EntityPlayer player) {
            if (cost == 0) {
                return true;
            }
            if (stack.isItemStackDamageable()) {
                if (stack.getMaxDamage() - stack.getItemDamage() < cost) {
                    return false;
                }
                stack.damageItem(cost, player);
            } else {
                if (stack.getCount() < cost) {
                    return false;
                }
                stack.shrink(cost);
            }
            return true;
        }
    }
}
