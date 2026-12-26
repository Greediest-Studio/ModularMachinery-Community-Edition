package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.client.preview.ui.*;
import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.util.ArrayList;
import java.util.List;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.ingredients.VanillaTypes;
import mezz.jei.api.recipe.IRecipeWrapper;
import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;

public final class StructurePreviewWrapper implements IRecipeWrapper {
    private final MachineDefinition machine;
    private JeiPreviewPanel panel;
    private int left, top;

    public StructurePreviewWrapper(MachineDefinition machine) {
        this.machine = machine;
    }

    public void position(int x, int y) {
        left = x;
        top = y;
    }

    List<ItemStack> outputStacks() {
        return outputStacks(machine.meta, ModContent.DEDICATED_CONTROLLERS, ItemStack::new);
    }

    static List<ItemStack> outputStacks(
            com.shiver.mmceu.structure.spec.MachineMeta meta,
            Iterable<BlockController> dedicatedControllers,
            java.util.function.Function<BlockController, ItemStack> controllerStackFactory) {
        List<ItemStack> outputs = new ArrayList<>();
        if (dedicatedControllers != null) {
            for (BlockController block : dedicatedControllers) {
                if (block != null
                        && meta.id.equals(block.boundMachineId())
                        && meta.supportsController(block.isFactory())) {
                    ItemStack controllerStack = controllerStackFactory.apply(block);
                    if (controllerStack != null && !controllerStack.isEmpty()) {
                        outputs.add(controllerStack);
                    }
                }
            }
        }
        return outputs;
    }

    @Override
    public void getIngredients(IIngredients ingredients) {
        ingredients.setOutputs(VanillaTypes.ITEM, outputStacks());
    }

    @Override
    public void drawInfo(Minecraft mc, int width, int height, int mx, int my) {
        if (panel == null || panel.getController().isDisposed()) {
            panel = new JeiPreviewPanel(machine);
        }
        panel.update();
        panel.render(left, top, mx, my);
    }

    @Override
    public boolean handleClick(Minecraft mc, int x, int y, int button) {
        return panel != null && panel.onMouseClick(x, y, button);
    }

    @Override
    public List<String> getTooltipStrings(int x, int y) {
        return panel == null ? java.util.Collections.emptyList() : panel.getHoverTooltips(x, y);
    }

    public boolean input(int x, int y, int wheel, boolean release) {
        if (panel == null) {
            return false;
        }
        x -= left;
        y -= top;
        if (release) {
            panel.onMouseReleased(x, y);
        }
        return wheel != 0
                && x >= 0
                && x < JeiPreviewPanel.PANEL_WIDTH
                && y >= 0
                && y < JeiPreviewPanel.PANEL_HEIGHT
                && panel.onMouseDWheel(x, y, wheel);
    }

    public boolean key(char ch, int code) {
        if (panel == null) {
            return false;
        }
        if (code == org.lwjgl.input.Keyboard.KEY_RETURN) {
            Minecraft mc = Minecraft.getMinecraft();
            mc.displayGuiScreen(new GuiStructureInspector(machine, mc.currentScreen));
            return true;
        }
        return panel.onKeyTyped(ch, code);
    }
}
