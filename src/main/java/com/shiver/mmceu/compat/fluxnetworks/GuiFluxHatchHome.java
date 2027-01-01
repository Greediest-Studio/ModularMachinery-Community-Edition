package com.shiver.mmceu.compat.fluxnetworks;

import com.shiver.mmceu.client.gui.container.HatchAction;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import java.io.IOException;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.resources.I18n;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import sonar.fluxnetworks.api.gui.EnumNavigationTabs;
import sonar.fluxnetworks.api.network.IFluxNetwork;
import sonar.fluxnetworks.api.network.NetworkSettings;
import sonar.fluxnetworks.api.translate.FluxTranslate;
import sonar.fluxnetworks.client.gui.basic.GuiButtonCore;
import sonar.fluxnetworks.client.gui.basic.GuiTabCore;
import sonar.fluxnetworks.client.gui.button.NavigationButton;
import sonar.fluxnetworks.client.gui.button.SlidedSwitchButton;
import sonar.fluxnetworks.client.gui.button.TextboxButton;
import sonar.fluxnetworks.client.gui.tab.GuiTabConnections;
import sonar.fluxnetworks.client.gui.tab.GuiTabSelection;
import sonar.fluxnetworks.common.registry.RegistrySounds;

@SideOnly(Side.CLIENT)
public final class GuiFluxHatchHome extends GuiTabCore {
    private static final int COLOR_WHITE = 0xFFFFFF;
    private static final int ALPHA_OPAQUE = 0xFF000000;
    private static final int COLOR_WARNING = 0xFFFF5555;

    private final HatchContainer panel;
    private final FluxHatchTile hatch;
    private TextboxButton name;
    private TextboxButton priority;
    private TextboxButton limit;
    private TextboxButton capacity;
    private SlidedSwitchButton surge;
    private SlidedSwitchButton unlimited;
    private SlidedSwitchButton loading;
    private NBTTagCompound lastStatus;

    public GuiFluxHatchHome(HatchContainer panel) {
        super(Minecraft.getMinecraft().player, (FluxHatchTile) panel.hatch());
        this.panel = panel;
        hatch = (FluxHatchTile) panel.hatch();
        // Keep the server window id across the three Flux tabs.
        inventorySlots = panel;
        panel.positionOriginal(null, 0, -10000, -10000);
    }

    @Override
    public EnumNavigationTabs getNavigationTab() {
        return EnumNavigationTabs.TAB_HOME;
    }

    private int color() {
        IFluxNetwork current = hatch.getNetwork();
        return current == null || current.isInvalid() ? COLOR_WHITE : current.getSetting(NetworkSettings.NETWORK_COLOR);
    }

    private TextboxButton field(String label, int id, int length, String value) {
        TextboxButton box = TextboxButton.create(this, label + ":", id, fontRenderer, 16, 28 + id * 17, 144, 12)
                .setOutlineColor(color() | ALPHA_OPAQUE);
        if (id != 0) {
            box.setDigitsOnly();
        }
        box.setMaxStringLength(length);
        box.setText(value);
        textBoxes.add(box);
        return box;
    }

    @Override
    public void initGui() {
        super.initGui();
        configureNavigationButtons(getNavigationTab(), navigationTabs);
        trim(navigationButtons);
        name = field(FluxTranslate.NAME.t(), 0, 24, hatch.getRawCustomName());
        priority = field(FluxTranslate.PRIORITY.t(), 1, 5, String.valueOf(hatch.getRawPriority()));
        limit = field(FluxTranslate.TRANSFER_LIMIT.t(), 2, 19, String.valueOf(hatch.getRawLimit()));
        capacity = field(I18n.format("gui.mmceu.max_buffer"), 3, 19, String.valueOf(hatch.getBufferCapacityRaw()));
        switches.add(surge = new SlidedSwitchButton(140, 120, 1, guiLeft, guiTop, hatch.getSurgeMode()));
        switches.add(unlimited = new SlidedSwitchButton(140, 132, 2, guiLeft, guiTop, hatch.getDisableLimit()));
        switches.add(loading = new SlidedSwitchButton(140, 144, 3, guiLeft, guiTop, hatch.isForcedLoading()));
    }

    @Override
    protected void drawForegroundLayer(int x, int y) {
        super.drawForegroundLayer(x, y);
        int color = color();
        IFluxNetwork net = hatch.getNetwork();
        renderNetwork(
                net == null || net.isInvalid() ? "None" : net.getSetting(NetworkSettings.NETWORK_NAME), color, 20, 8);
        renderTransfer(hatch, COLOR_WHITE, 30, 100);
        fontRenderer.drawString(FluxTranslate.SURGE_MODE.t(), 20, 120, color);
        fontRenderer.drawString(FluxTranslate.DISABLE_LIMIT.t(), 20, 132, color);
        fontRenderer.drawString(FluxTranslate.CHUNK_LOADING.t(), 20, 144, color);
        if (!hatch.isChunkLoadingAllowed()) {
            String warning = I18n.format("gui.mmceu.flux.chunk_loading_disabled");
            fontRenderer.drawString(warning, 88 - fontRenderer.getStringWidth(warning) / 2, 157, COLOR_WARNING);
        }
    }

    private void refresh(TextboxButton box, Object value) {
        String text = String.valueOf(value);
        if (box != null && !box.isFocused() && !box.getText().equals(text)) {
            box.setText(text);
        }
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        if (lastStatus != panel.syncedData()) {
            lastStatus = panel.syncedData();
            hatch.flux().receiveGuiStatus(lastStatus);
        }
        surge.slideControl = hatch.getSurgeMode();
        unlimited.slideControl = hatch.getDisableLimit();
        loading.slideControl = hatch.isForcedLoading();
        refresh(name, hatch.getRawCustomName());
        refresh(priority, hatch.getRawPriority());
        refresh(limit, hatch.getRawLimit());
        refresh(capacity, hatch.getBufferCapacityRaw());
    }

    private static void send(HatchContainer panel, int id, Object value) {
        MMCEUNetwork.CHANNEL.sendToServer(HatchAction.setText(panel.windowId, id, String.valueOf(value)));
    }

    @Override
    public void onTextBoxChanged(TextboxButton box) {
        if (box == name) {
            send(panel, FluxBehavior.ACTION_SET_NAME, name.getText());
        } else if (box == priority) {
            send(panel, FluxBehavior.ACTION_SET_PRIORITY, priority.getIntegerFromText(false));
        } else if (box == limit) {
            send(panel, FluxBehavior.ACTION_SET_LIMIT, limit.getLongFromText(true));
        } else if (box == capacity) {
            long max = Math.min(capacity.getLongFromText(true), hatch.getBufferCapacityCeiling());
            capacity.setText(String.valueOf(max));
            send(panel, FluxBehavior.ACTION_SET_BUFFER_CAPACITY, max);
        }
    }

    @Override
    public void onButtonClicked(GuiButtonCore button, int x, int y, int mouse) {
        if (navigate(panel, button, getNavigationTab())) {
            return;
        }
        super.onButtonClicked(button, x, y, mouse);
        if (mouse != 0 || !(button instanceof SlidedSwitchButton toggle)) {
            return;
        }
        if (toggle == loading && !hatch.isChunkLoadingAllowed()) {
            return;
        }
        toggle.switchButton();
        int action;
        if (toggle == surge) {
            action = FluxBehavior.ACTION_SET_SURGE;
        } else if (toggle == unlimited) {
            action = FluxBehavior.ACTION_SET_UNLIMITED;
        } else {
            action = FluxBehavior.ACTION_SET_CHUNK_LOADING;
        }
        send(panel, action, toggle.slideControl);
    }

    private static void trim(List<NavigationButton> buttons) {
        buttons.removeIf(b -> b.tab != EnumNavigationTabs.TAB_HOME
                && b.tab != EnumNavigationTabs.TAB_SELECTION
                && b.tab != EnumNavigationTabs.TAB_CONNECTION);
        for (int i = 0; i < buttons.size(); i++) {
            buttons.get(i).x = 12 + 18 * i;
        }
    }

    private static boolean backToHome(HatchContainer panel, int key) {
        if (key != 1 && !Minecraft.getMinecraft().gameSettings.keyBindInventory.isActiveAndMatches(key)) {
            return false;
        }
        FMLCommonHandler.instance().showGuiScreen(new GuiFluxHatchHome(panel));
        return true;
    }

    private static boolean navigate(HatchContainer panel, GuiButtonCore button, EnumNavigationTabs current) {
        if (!(button instanceof NavigationButton nav)) {
            return false;
        }
        if (nav.tab == current) {
            return true;
        }
        Minecraft.getMinecraft()
                .getSoundHandler()
                .playSound(PositionedSoundRecord.getMasterRecord(RegistrySounds.BUTTON_CLICK, 1));
        Object screen = switch (nav.tab) {
            case TAB_SELECTION -> new Selection(panel);
            case TAB_CONNECTION -> new Connections(panel);
            default -> new GuiFluxHatchHome(panel);
        };
        FMLCommonHandler.instance().showGuiScreen(screen);
        return true;
    }

    private static final class Selection extends GuiTabSelection {
        private final HatchContainer panel;

        Selection(HatchContainer panel) {
            super(Minecraft.getMinecraft().player, (FluxHatchTile) panel.hatch());
            this.panel = panel;
            inventorySlots = panel;
        }

        @Override
        public void initGui() {
            super.initGui();
            trim(navigationButtons);
        }

        @Override
        protected void keyTypedMain(char c, int key) throws IOException {
            if (!backToHome(panel, key)) {
                super.keyTypedMain(c, key);
            }
        }

        @Override
        protected void onElementClicked(IFluxNetwork network, int mouse) {
            if (mouse == 0 && network != null) {
                selectedNetwork = network;
                send(panel, FluxBehavior.ACTION_SELECT_NETWORK, network.getNetworkID());
            }
        }

        @Override
        public void onButtonClicked(GuiButtonCore button, int x, int y, int mouse) {
            if (!navigate(panel, button, getNavigationTab())) {
                super.onButtonClicked(button, x, y, mouse);
            }
        }
    }

    private static final class Connections extends GuiTabConnections {
        private final HatchContainer panel;

        Connections(HatchContainer panel) {
            super(Minecraft.getMinecraft().player, (FluxHatchTile) panel.hatch());
            this.panel = panel;
            inventorySlots = panel;
        }

        @Override
        public void initGui() {
            super.initGui();
            trim(navigationButtons);
        }

        @Override
        protected void keyTypedMain(char c, int key) throws IOException {
            if (!backToHome(panel, key)) {
                super.keyTypedMain(c, key);
            }
        }

        @Override
        public void onButtonClicked(GuiButtonCore button, int x, int y, int mouse) {
            if (!navigate(panel, button, getNavigationTab())) {
                super.onButtonClicked(button, x, y, mouse);
            }
        }
    }
}
