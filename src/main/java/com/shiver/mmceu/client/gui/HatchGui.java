package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

public final class HatchGui extends PixelGuiHost implements UiSlotWidget.Input {
    private final HatchContainer container;
    private final GhostFilterModel<ItemStack> filters;
    private final List<UiSlotWidget> slots = new ArrayList<>();
    private final List<UiProgressBar> bars = new ArrayList<>();
    private HatchGuiLayout layout;
    private UiSearchField search;

    public HatchGui(HatchContainer container) {
        super(container, new HatchGuiLayout(container.schema, 0).panel);
        this.container = container;
        filters = container.filters;
        page(0);
    }

    private void page(int page) {
        layout = new HatchGuiLayout(container.schema, page);
        container.position(layout);
        panel = new UiPanel(layout.panel);
        slots.clear();
        bars.clear();
        if (search == null) search = new UiSearchField(layout.search, () -> I18n.format("gui.hatch.search_placeholder"), this::find);
        panel.add(search);
        panel.add(new UiButton(layout.previous, () -> "<", () -> page(page - 1))).enabled = page > 0;
        panel.add(new UiButton(layout.next, () -> ">", () -> page(page + 1))).enabled = page + 1 < layout.pages;
        panel.add(new UiButton(layout.io, () -> I18n.format(filters.mode() == GhostFilterModel.Mode.INPUT ? "craftcheck.item.input" : "craftcheck.item.output"), () -> {
            filters.toggle();
            send(HatchAction.Kind.MODE, 0, filters.mode().ordinal(), ItemStack.EMPTY);
        }));
        if (layout.bar || layout.kind == HatchGuiSchema.Kind.FLUID_TANKS) {
            for (int i = 0; i < layout.slots.size(); i++) {
                bars.add(panel.add(new UiProgressBar(layout.slots.get(i), layout.first + i,
                        layout.groupItems.isEmpty() ? this : null)));
            }
        }
        if (!layout.bar && layout.kind != HatchGuiSchema.Kind.FLUID_TANKS || !layout.groupItems.isEmpty()) {
            for (int i = 0; i < layout.filterSlots().size(); i++) {
                slots.add(panel.add(new UiSlotWidget(layout.filterSlots().get(i), layout.first + i, this)));
            }
        }
        for (UiRect r : layout.groupTanks) bars.add(panel.add(new UiProgressBar(r)));
    }

    public HatchGuiLayout layout() { return layout; }
    public UiRect screen(UiRect r) { return r.offset(guiLeft, guiTop); }
    public void drop(int index, ItemStack stack) {
        ItemStack copy = stack.copy();
        int count = copy.getCount();
        if (!copy.isEmpty()) copy.setCount(1);
        filters.drop(index, copy.isEmpty() ? null : copy, copy.isEmpty() ? "" : copy.getDisplayName(), count);
        send(HatchAction.Kind.TEMPLATE, index, filters.count(index), copy);
    }
    private void send(HatchAction.Kind kind, int i, int value, ItemStack stack) {
        MMCEUNetwork.CHANNEL.sendToServer(new HatchAction(container.windowId, kind, i, value, stack));
    }
    @Override public boolean adjust(int index, int direction, boolean shift) {
        if (!filters.adjust(index, direction, shift)) return false;
        send(HatchAction.Kind.TEMPLATE, index, filters.count(index), filters.template(index));
        return true;
    }
    @Override public boolean click(int index, int button) {
        if (button != 1 || filters.template(index) == null) return false;
        drop(index, ItemStack.EMPTY);
        return true;
    }
    @Override protected void mouseClicked(int x, int y, int button) throws java.io.IOException {
        for (int i = 0; i < bars.size(); i++) {
            if (!bars.get(i).bounds.contains(x - guiLeft, y - guiTop)) continue;
            if (layout.groupItems.isEmpty() && click(layout.first + i, button)) return;
            if (i == 0 && layout.bar) send(HatchAction.Kind.CONTROL, i, button == 0 ? 1 : -1, ItemStack.EMPTY);
            return;
        }
        super.mouseClicked(x, y, button);
    }
    private void find(String text) {
        if (text.isEmpty()) return;
        for (int i = 0; i < container.filterCount; i++) {
            if (filters.matches(i, text) || search.matches(label(i))) {
                int target = layout.groupItems.isEmpty() ? i / layout.capacity : 0;
                if (target != layout.page) page(target);
                return;
            }
        }
    }

    private String label(int i) {
        ItemStack ghost = filters.template(i);
        String name = ghost == null ? "" : ghost.getDisplayName();
        if (i >= container.itemSlots) return name;
        ItemStack item = container.getSlot(i).getStack();
        return item.isEmpty() ? name : name + " " + item.getDisplayName() + " " + item.getItem().getRegistryName();
    }

    @Override protected void renderHoveredToolTip(int x, int y) {
        for (int i = 0; i < layout.filterSlots().size(); i++) {
            if (layout.filterSlots().get(i).contains(x - guiLeft, y - guiTop) && filters.template(layout.first + i) != null) return;
        }
        super.renderHoveredToolTip(x, y);
    }

    @Override public void drawScreen(int x, int y, float ticks) {
        super.drawScreen(x, y, ticks);
        for (int i = 0; i < layout.filterSlots().size(); i++) {
            if (!layout.filterSlots().get(i).contains(x - guiLeft, y - guiTop)) continue;
            int index = layout.first + i;
            if (filters.template(index) != null) {
                drawHoveringText(I18n.format("gui.hatch.filter_tooltip",
                        filters.template(index).getDisplayName(), filters.count(index)), x, y);
                return;
            }
            break;
        }
        for (UiProgressBar bar : bars) {
            if (bar.bounds.contains(x - guiLeft, y - guiTop)) drawHoveringText(bar.label(), x, y);
        }
    }

    @Override protected void drawGuiContainerBackgroundLayer(float ticks, int x, int y) {
        NBTTagCompound data = container.data;
        for (int i = 0; i < bars.size(); i++) {
            String suffix = layout.kind == HatchGuiSchema.Kind.FLUID_TANKS ? Integer.toString(layout.first + i) : "";
            if (!layout.groupTanks.isEmpty() && i > 0) suffix = Integer.toString(i - 1);
            long value = data.getLong("Amount" + suffix), limit = data.getLong("Capacity" + suffix);
            String unit = suffix.isEmpty()
                    ? (data.hasKey("UnitKey") ? I18n.format(data.getString("UnitKey")) : data.getString("Unit"))
                    : data.getString("Fluid" + suffix) + " mB";
            String label;
            if (suffix.isEmpty() && data.hasKey("ValueKey")) {
                label = I18n.format(data.getString("ValueKey"), data.getInteger("GroupId"));
            } else if (suffix.isEmpty() && data.hasKey("Value")) {
                label = data.getString("Value");
            } else {
                label = value + "/" + limit + " " + unit;
            }
            bars.get(i).update(value, limit, label);
        }
        for (UiSlotWidget slot : slots) {
            slot.highlighted = !search.text().isEmpty() && (search.matches(label(slot.index)) || filters.matches(slot.index, search.text()));
        }
        super.drawGuiContainerBackgroundLayer(ticks, x, y);
        PixelCanvas canvas = new PixelCanvas(fontRenderer, guiLeft, guiTop);
        ResourceLocation hatchId = NamespaceAliases.normalize(container.hatch.spec().id());
        String titleKey = "tile." + hatchId.getNamespace() + "." + hatchId.getPath() + ".name";
        canvas.text(layout.title, I18n.hasKey(titleKey) ? I18n.format(titleKey) : hatchId.getPath(), PixelTheme.INK);
        canvas.text(layout.pageLabel, (layout.page + 1) + "/" + layout.pages, PixelTheme.INK);
        for (UiRect r : layout.inventory) canvas.bevel(r, true, PixelTheme.WELL);
        for (int i = 0; i < layout.filterSlots().size(); i++) {
            int index = layout.first + i;
            ItemStack ghost = filters.template(index);
            if (ghost == null || index < container.itemSlots && container.getSlot(index).getHasStack()) continue;
            UiRect r = screen(layout.filterSlots().get(i));
            itemRender.renderItemAndEffectIntoGUI(ghost, r.x + 1, r.y + 1);
            GlStateManager.pushMatrix();
            GlStateManager.translate(r.x + 1, r.y + 12, 0);
            GlStateManager.scale(.5f, .5f, 1);
            fontRenderer.drawStringWithShadow(String.valueOf(filters.count(index)), 0, 0, 0xffffffff);
            GlStateManager.popMatrix();
            GlStateManager.disableLighting();
            drawRect(r.x + 1, r.y + 1, r.x + 17, r.y + 17, 0x558b8b8b);
        }
    }
}
