package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.client.preview.ui.*;
import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.core.item.ItemBlueprint;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.util.ArrayList;
import java.util.List;
import mezz.jei.api.ingredients.IIngredients;
import mezz.jei.api.ingredients.VanillaTypes;
import mezz.jei.api.recipe.IRecipeWrapper;
import net.minecraft.client.Minecraft;
import net.minecraft.item.Item;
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
        return outputStacks(machine.meta.id, ModContent.blueprint(), ModContent.DEDICATED_CONTROLLERS);
    }

    static List<ItemStack> outputStacks(
            net.minecraft.util.ResourceLocation machineId,
            Item blueprint,
            Iterable<BlockController> dedicatedControllers) {
        return outputStacks(machineId, blueprint, dedicatedControllers, ItemStack::new);
    }

    static List<ItemStack> outputStacks(
            net.minecraft.util.ResourceLocation machineId,
            Item blueprint,
            Iterable<BlockController> dedicatedControllers,
            java.util.function.Function<BlockController, ItemStack> controllerStackFactory) {
        List<ItemStack> outputs = new ArrayList<>();
        if (blueprint != null) {
            ItemStack stack = new ItemStack(blueprint);
            ItemBlueprint.setAssociatedMachine(stack, machineId);
            outputs.add(stack);
        }
        if (dedicatedControllers != null) {
            for (BlockController block : dedicatedControllers) {
                if (block != null && machineId.equals(block.boundMachineId())) {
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
            mc.displayGuiScreen(new GuiBlueprintInspector(machine, mc.currentScreen));
            return true;
        }
        return panel.onKeyTyped(ch, code);
    }
}
