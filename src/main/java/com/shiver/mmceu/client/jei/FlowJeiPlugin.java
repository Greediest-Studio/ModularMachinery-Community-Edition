package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.client.gui.controller.GuiMachineController;
import com.shiver.mmceu.client.gui.hatch.GuiContainerItemBus;
import com.shiver.mmceu.client.gui.me.GuiMEFluidBus;
import com.shiver.mmceu.client.gui.me.GuiMEGasBus;
import com.shiver.mmceu.client.gui.me.GuiMEItemBus;
import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.core.item.ItemBlueprint;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.core.registry.ReloadListener;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import javax.annotation.Nullable;
import mezz.jei.api.IGuiHelper;
import mezz.jei.api.IJeiRuntime;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.IModRegistry;
import mezz.jei.api.JEIPlugin;
import mezz.jei.api.gui.IAdvancedGuiHandler;
import mezz.jei.api.gui.IDrawable;
import mezz.jei.api.gui.IGhostIngredientHandler;
import mezz.jei.api.recipe.IRecipeCategoryRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;
import net.minecraftforge.fml.common.Loader;

@JEIPlugin
public final class FlowJeiPlugin implements IModPlugin, ReloadListener {
    private static final ResourceLocation JEI_ICONS =
            new ResourceLocation("mmceu", "textures/gui/jeirecipeicons_ce.png");
    public static IJeiRuntime jeiRuntime;
    public static mezz.jei.api.IRecipeRegistry recipeRegistry;

    public static void addItemStackToBookmarkList(ItemStack stack) {
        if (jeiRuntime == null || stack.isEmpty()) {
            return;
        }
        try {
            java.lang.reflect.Field handler = mezz.jei.Internal.class.getDeclaredField("inputHandler");
            java.lang.reflect.Field list = mezz.jei.input.InputHandler.class.getDeclaredField("bookmarkList");
            handler.setAccessible(true);
            list.setAccessible(true);
            Object input = handler.get(null);
            if (input == null) {
                return;
            }
            if (!mezz.jei.config.Config.isBookmarkOverlayEnabled()) {
                mezz.jei.config.Config.toggleBookmarkEnabled();
            }
            ((mezz.jei.bookmarks.BookmarkList) list.get(input)).add(stack);
        } catch (ReflectiveOperationException | LinkageError e) {
            MMCEUMod.LOG.warn("JEI bookmark support unavailable", e);
        }
    }

    private final Map<String, FlowRecipeCategory> categoriesByUid = new LinkedHashMap<>();
    private final List<FlowRecipeCategory> machineCategories = new ArrayList<>();
    private final Map<String, StructurePreviewCategory> previewCategoriesByUid = new LinkedHashMap<>();
    private final Map<String, List<FlowRecipeWrapper>> wrappersByCategory = new LinkedHashMap<>();
    private final Map<String, List<StructurePreviewWrapper>> previewsByCategory = new LinkedHashMap<>();
    private static FlowJeiPlugin active;
    private IJeiRuntime runtime;
    private long generation;

    @Override
    public void registerItemSubtypes(mezz.jei.api.ISubtypeRegistry registry) {
        net.minecraft.item.Item item = ModContent.blueprint();
        if (item instanceof ItemBlueprint) {
            registry.registerSubtypeInterpreter(item, stack -> {
                ResourceLocation key = ItemBlueprint.getAssociatedMachineKey(stack);
                return key == null ? mezz.jei.api.ISubtypeRegistry.ISubtypeInterpreter.NONE : key.toString();
            });
        }
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registry) {
        if (RegistryHolder.GLOBAL.current() == null && MMCEUMod.instance != null) {
            MMCEUMod.instance.ensureInitialLoad();
        }
        IGuiHelper gui = registry.getJeiHelpers().getGuiHelper();
        IDrawable blank = gui.createBlankDrawable(FlowRecipeLayout.WIDTH, FlowRecipeLayout.HEIGHT);
        IDrawable previewBackground = gui.createBlankDrawable(184, 220);
        IDrawable tankOverlay = gui.createDrawable(JEI_ICONS, 1, 1, 16, 16);

        categoriesByUid.clear();
        machineCategories.clear();
        previewCategoriesByUid.clear();
        RegistrySnapshot current = RegistryHolder.GLOBAL.current();
        if (current != null) {
            for (MachineDefinition machine : current.machines.values()) {
                registerMachineCategories(gui, blank, tankOverlay, machine, current.books.get(machine.meta.id));
                registerMachinePreviewCategory(gui, previewBackground, machine);
            }
        }
        FlowRecipeCategory fallback = new FlowRecipeCategory(
                FlowRecipeCategory.FALLBACK_UID, "", blank, null, tankOverlay, null, "", ItemStack.EMPTY);
        categoriesByUid.putIfAbsent(fallback.getUid(), fallback);

        StructurePreviewCategory previewFallback = new StructurePreviewCategory(previewBackground);
        previewCategoriesByUid.putIfAbsent(previewFallback.getUid(), previewFallback);

        for (FlowRecipeCategory category : categoriesByUid.values()) {
            registry.addRecipeCategories(category);
        }
        for (StructurePreviewCategory category : previewCategoriesByUid.values()) {
            registry.addRecipeCategories(category);
        }
    }

    private void registerMachinePreviewCategory(
            IGuiHelper gui, IDrawable previewBackground, MachineDefinition machine) {
        String uid = StructurePreviewCategory.uidFor(machine.meta.id);
        ItemStack iconStack = previewIconStack(machine.meta.id);
        IDrawable icon = !iconStack.isEmpty() ? gui.createDrawableIngredient(iconStack) : null;
        previewCategoriesByUid.putIfAbsent(
                uid, new StructurePreviewCategory(uid, "", previewBackground, icon, machine.meta.id));
    }

    private static ItemStack previewIconStack(ResourceLocation machineId) {
        ItemStack fallbackDedicated = ItemStack.EMPTY;
        for (var block : ModContent.DEDICATED_CONTROLLERS) {
            if (block != null && machineId.equals(block.boundMachineId())) {
                ItemStack stack = new ItemStack(block);
                if (!stack.isEmpty()) {
                    if (!block.isFactory()) {
                        return stack;
                    }
                    if (fallbackDedicated.isEmpty()) {
                        fallbackDedicated = stack;
                    }
                }
            }
        }
        if (!fallbackDedicated.isEmpty()) {
            return fallbackDedicated;
        }
        net.minecraft.item.Item blueprint = ModContent.blueprint();
        if (blueprint != null) {
            ItemStack stack = new ItemStack(blueprint);
            ItemBlueprint.setAssociatedMachine(stack, machineId);
            return stack;
        }
        return ItemStack.EMPTY;
    }

    private void addMachineCategory(FlowRecipeCategory category) {
        machineCategories.add(category);
        FlowRecipeCategory first = categoriesByUid.putIfAbsent(category.getUid(), category);
        if (first != null) {
            MMCEUMod.LOG.warn(
                    "Machines {} and {} share JEI category {}. Using the first title and icon.",
                    first.machineId(),
                    category.machineId(),
                    category.getUid());
        }
    }

    private void registerMachineCategories(
            IGuiHelper gui,
            IDrawable blank,
            IDrawable tankOverlay,
            MachineDefinition machine,
            @Nullable CompiledRecipeBook book) {
        String machineTitle = localizeMachineTitle(machine);
        String defaultUid = FlowRecipeCategory.uidFor(machine.meta.id, "");
        addMachineCategory(new FlowRecipeCategory(
                defaultUid, machineTitle, blank, null, tankOverlay, machine.meta.id, "", ItemStack.EMPTY));

        Map<String, MachineMeta.JeiCategorySpec> subSpecs = new LinkedHashMap<>();
        for (MachineMeta.JeiCategorySpec spec : machine.meta.jeiCategories) {
            if (!spec.key.isEmpty()) {
                subSpecs.put(spec.key, spec);
            }
        }
        Set<String> allSubKeys = new LinkedHashSet<>(subSpecs.keySet());
        if (book != null) {
            for (int i = 0; i < book.size(); i++) {
                CompiledRecipe r = book.at(i);
                if (!shouldDisplayInJei(r)) {
                    continue;
                }
                String key = r.jeiCategory;
                if (key != null && !key.isEmpty()) {
                    allSubKeys.add(key);
                }
            }
        }
        List<String> ordered = new ArrayList<>(allSubKeys);
        ordered.sort(java.util.Comparator.comparingInt(k -> subSpecs.containsKey(k) ? subSpecs.get(k).priority : 0));
        for (String subKey : ordered) {
            MachineMeta.JeiCategorySpec spec = subSpecs.get(subKey);
            String subUid = FlowRecipeCategory.uidFor(machine.meta.id, subKey);
            String title = localizeSubCategoryTitle(machine, machineTitle, subKey, spec);
            ItemStack iconStack = spec != null ? spec.icon : ItemStack.EMPTY;
            IDrawable icon = !iconStack.isEmpty() ? gui.createDrawableIngredient(iconStack) : null;
            addMachineCategory(new FlowRecipeCategory(
                    subUid, title, blank, icon, tankOverlay, machine.meta.id, subKey, iconStack));
        }
    }

    private static String localizeMachineTitle(MachineDefinition machine) {
        return machine.meta.localizedName();
    }

    private static String localizeSubCategoryTitle(
            MachineDefinition machine, String machineTitle, String subKey, @Nullable MachineMeta.JeiCategorySpec spec) {
        if (spec != null && !spec.displayName.isEmpty()) {
            return I18n.hasKey(spec.displayName) ? I18n.format(spec.displayName) : spec.displayName;
        }
        String mmceuKey = "mmceu.jei.category." + machine.meta.id.getPath() + "." + subKey;
        if (I18n.hasKey(mmceuKey)) {
            return I18n.format(mmceuKey);
        }
        String legacyKey = "modularmachinery.jei.category." + machine.meta.id.getPath() + "." + subKey;
        if (I18n.hasKey(legacyKey)) {
            return I18n.format(legacyKey);
        }
        return machineTitle + " - " + subKey;
    }

    public static boolean shouldDisplayInJei(@Nullable CompiledRecipe recipe) {
        return recipe != null && recipe.visibleInJei;
    }

    @Nullable
    public static String resolveCategoryUid(CompiledRecipe recipe, Set<String> registeredUids) {
        if (!shouldDisplayInJei(recipe)) {
            return null;
        }
        if (recipe.jeiCategory != null && !recipe.jeiCategory.isEmpty()) {
            String subUid = FlowRecipeCategory.uidFor(recipe.machineId, recipe.jeiCategory);
            if (registeredUids.contains(subUid)) {
                return subUid;
            }
        }
        String defaultUid = FlowRecipeCategory.uidFor(recipe.machineId, "");
        if (registeredUids.contains(defaultUid)) {
            return defaultUid;
        }
        return FlowRecipeCategory.FALLBACK_UID;
    }

    static String resolvePreviewCategoryUid(@Nullable ResourceLocation machineId, Set<String> registeredPreviewUids) {
        if (machineId == null) {
            return StructurePreviewCategory.UID;
        }
        String specific = StructurePreviewCategory.uidFor(machineId);
        return registeredPreviewUids.contains(specific) ? specific : StructurePreviewCategory.UID;
    }

    static String[] catalystCategories(ResourceLocation machine, Iterable<FlowRecipeCategory> categories) {
        return catalystCategories(machine, categories, Collections.singleton(StructurePreviewCategory.uidFor(machine)));
    }

    static String[] catalystCategories(
            ResourceLocation machine, Iterable<FlowRecipeCategory> categories, Set<String> registeredPreviewUids) {
        Set<String> result = new LinkedHashSet<>();
        result.add(resolvePreviewCategoryUid(machine, registeredPreviewUids));
        for (FlowRecipeCategory category : categories) {
            if (machine.equals(category.machineId())) {
                result.add(category.getUid());
            }
        }
        return result.toArray(new String[0]);
    }

    private static <T extends GuiContainer> IAdvancedGuiHandler<T> extraArea(
            Class<T> type, Function<T, Rectangle> area) {
        return new IAdvancedGuiHandler<T>() {
            @Override
            public Class<T> getGuiContainerClass() {
                return type;
            }

            @Override
            public List<Rectangle> getGuiExtraAreas(T gui) {
                Rectangle bounds = area.apply(gui);
                return bounds == null ? Collections.emptyList() : Collections.singletonList(bounds);
            }
        };
    }

    static Rectangle pageArea(int left, int top, int width, int pages) {
        return pages > 1 ? new Rectangle(left + width, top + 6, 26, 62) : null;
    }

    static Rectangle outputArea(int left, int top, boolean output) {
        return output ? new Rectangle(left - 20, top + 6, 20, 40) : null;
    }

    @Override
    public void register(IModRegistry registry) {
        registry.addAdvancedGuiHandlers(
                extraArea(
                        GuiContainerItemBus.class,
                        g -> pageArea(g.getGuiLeft(), g.getGuiTop(), g.getXSize(), g.pages())),
                extraArea(GuiMEItemBus.class, g -> outputArea(g.getGuiLeft(), g.getGuiTop(), g.isOutput())),
                extraArea(GuiMEFluidBus.class, g -> outputArea(g.getGuiLeft(), g.getGuiTop(), g.isOutput())),
                extraArea(GuiMachineController.class, GuiMachineController::popupBounds));
        registry.addGhostIngredientHandler(GuiMEItemBus.class, new IGhostIngredientHandler<GuiMEItemBus>() {
            @Override
            public <I> List<Target<I>> getTargets(GuiMEItemBus gui, I ingredient, boolean doStart) {
                if (gui.isOutput() || !(ingredient instanceof ItemStack)) {
                    return Collections.emptyList();
                }
                List<Target<I>> targets = new ArrayList<>();
                for (int i = 0; i < 16; i++) {
                    final int slot = i;
                    int x = gui.getGuiLeft() + 8 + (i % 4) * 18;
                    int y = gui.getGuiTop() + 35 + (i / 4) * 18;
                    targets.add(new Target<I>() {
                        @Override
                        public Rectangle getArea() {
                            return new Rectangle(x, y, 16, 16);
                        }

                        @Override
                        public void accept(I ing) {
                            gui.dropGhost(slot, (ItemStack) ing);
                        }
                    });
                }
                return targets;
            }

            @Override
            public void onComplete() {}
        });
        registry.addGhostIngredientHandler(GuiMEFluidBus.class, new IGhostIngredientHandler<GuiMEFluidBus>() {
            @Override
            public <I> List<Target<I>> getTargets(GuiMEFluidBus gui, I ingredient, boolean doStart) {
                if (gui.isOutput()) {
                    return Collections.emptyList();
                }
                ItemStack bucket;
                if (ingredient instanceof FluidStack fs) {
                    bucket = FluidUtil.getFilledBucket(fs);
                } else if (ingredient instanceof ItemStack is && FluidUtil.getFluidContained(is) != null) {
                    bucket = is;
                } else {
                    return Collections.emptyList();
                }
                if (bucket.isEmpty()) {
                    return Collections.emptyList();
                }
                List<Target<I>> targets = new ArrayList<>();
                for (int i = 0; i < 9; i++) {
                    final int slot = i;
                    int x = gui.getGuiLeft() + 8 + i * 18;
                    int y = gui.getGuiTop() + 35;
                    targets.add(new Target<I>() {
                        @Override
                        public Rectangle getArea() {
                            return new Rectangle(x, y, 16, 16);
                        }

                        @Override
                        public void accept(I ing) {
                            gui.dropGhost(slot, bucket);
                        }
                    });
                }
                return targets;
            }

            @Override
            public void onComplete() {}
        });
        if (Loader.isModLoaded("mekanism")) {
            MekGasGhostSupport.register(registry);
        }

        ItemStack controllerStack = new ItemStack(ModContent.CONTROLLER);
        ItemStack factoryControllerStack = new ItemStack(ModContent.FACTORY_CONTROLLER);
        registry.addRecipeCatalyst(controllerStack, StructurePreviewCategory.UID);
        registry.addRecipeCatalyst(factoryControllerStack, StructurePreviewCategory.UID);

        Set<ResourceLocation> machinesWithDedicatedController = new LinkedHashSet<>();
        for (var block : ModContent.DEDICATED_CONTROLLERS) {
            ResourceLocation machineId = block.boundMachineId();
            if (machineId != null) {
                machinesWithDedicatedController.add(machineId);
            }
            registry.addRecipeCatalyst(
                    new ItemStack(block),
                    catalystCategories(machineId, machineCategories, previewCategoriesByUid.keySet()));
        }
        RegistrySnapshot current = RegistryHolder.GLOBAL.current();
        for (StructurePreviewCategory previewCategory : previewCategoriesByUid.values()) {
            ResourceLocation machineId = previewCategory.machineId();
            if (machineId == null || machinesWithDedicatedController.contains(machineId)) {
                continue;
            }
            MachineDefinition def = current == null ? null : current.machines.get(machineId);
            if (def == null || !def.meta.factoryOnly) {
                registry.addRecipeCatalyst(controllerStack, previewCategory.getUid());
            }
            if (def != null && (def.meta.hasFactory || def.meta.factoryOnly)) {
                registry.addRecipeCatalyst(factoryControllerStack, previewCategory.getUid());
            }
        }
        NativeJeiResources.register(registry.getIngredientRegistry());
        boolean ae2Loaded = Loader.isModLoaded("appliedenergistics2");
        MEInputRecipeTransferHandler transferHandler = ae2Loaded ? new MEInputRecipeTransferHandler() : null;

        for (FlowRecipeCategory category : machineCategories) {
            String uid = category.getUid();
            if (!category.iconStack().isEmpty()) {
                registry.addRecipeCatalyst(category.iconStack(), uid);
            }
            if (category.machineId() != null) {
                ItemStack blueprint = new ItemStack(ModContent.blueprint());
                ItemBlueprint.setAssociatedMachine(blueprint, category.machineId());
                registry.addRecipeCatalyst(blueprint, uid);
            }
        }
        if (transferHandler != null) {
            for (String uid : categoriesByUid.keySet()) {
                registry.getRecipeTransferRegistry().addRecipeTransferHandler(transferHandler, uid);
            }
        }

        wrappersByCategory.clear();
        previewsByCategory.clear();
        if (current != null) {
            populate(current);
        }

        for (Map.Entry<String, List<FlowRecipeWrapper>> entry : wrappersByCategory.entrySet()) {
            registry.addRecipes(entry.getValue(), entry.getKey());
        }
        for (Map.Entry<String, List<StructurePreviewWrapper>> entry : previewsByCategory.entrySet()) {
            registry.addRecipes(entry.getValue(), entry.getKey());
        }
    }

    private static final class MekGasGhostSupport {
        static void register(IModRegistry registry) {
            registry.addAdvancedGuiHandlers(
                    extraArea(GuiMEGasBus.class, g -> outputArea(g.getGuiLeft(), g.getGuiTop(), g.isOutput())));
            registry.addGhostIngredientHandler(GuiMEGasBus.class, new IGhostIngredientHandler<GuiMEGasBus>() {
                @Override
                public <I> List<Target<I>> getTargets(GuiMEGasBus gui, I ingredient, boolean doStart) {
                    if (gui.isOutput()) {
                        return Collections.emptyList();
                    }
                    mekanism.api.gas.Gas gas = null;
                    if (ingredient instanceof mekanism.api.gas.GasStack gs) {
                        gas = gs.getGas();
                    } else if (ingredient instanceof ItemStack is
                            && is.getItem() instanceof mekanism.api.gas.IGasItem gi) {
                        mekanism.api.gas.GasStack gs = gi.getGas(is);
                        if (gs != null) {
                            gas = gs.getGas();
                        }
                    }
                    if (gas == null) {
                        return Collections.emptyList();
                    }
                    final mekanism.api.gas.Gas resolved = gas;
                    List<Target<I>> targets = new ArrayList<>();
                    for (int i = 0; i < 9; i++) {
                        final int slot = i;
                        int x = gui.getGuiLeft() + 8 + i * 18;
                        int y = gui.getGuiTop() + 35;
                        targets.add(new Target<I>() {
                            @Override
                            public Rectangle getArea() {
                                return new Rectangle(x, y, 16, 16);
                            }

                            @Override
                            public void accept(I ing) {
                                gui.dropGhostGas(slot, resolved);
                            }
                        });
                    }
                    return targets;
                }

                @Override
                public void onComplete() {}
            });
        }
    }

    private void populate(RegistrySnapshot current) {
        generation = current.snapshotVersion;
        Set<String> registeredPreviews = previewCategoriesByUid.keySet();
        current.machines.values().forEach(machine -> previewsByCategory
                .computeIfAbsent(resolvePreviewCategoryUid(machine.meta.id, registeredPreviews), k -> new ArrayList<>())
                .add(new StructurePreviewWrapper(machine)));
        Set<String> registered = categoriesByUid.keySet();
        for (CompiledRecipeBook book : current.books.values()) {
            for (int i = 0; i < book.size(); i++) {
                CompiledRecipe recipe = book.at(i);
                if (!shouldDisplayInJei(recipe)) {
                    continue;
                }
                String uid = resolveCategoryUid(recipe, registered);
                if (uid == null) {
                    continue;
                }
                wrappersByCategory
                        .computeIfAbsent(uid, k -> new ArrayList<>())
                        .add(new FlowRecipeWrapper(recipe, current.machines.get(recipe.machineId)));
            }
        }
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        if (active != null) {
            RegistryHolder.GLOBAL.unregister(active);
        }
        active = this;
        this.runtime = jeiRuntime = runtime;
        recipeRegistry = runtime.getRecipeRegistry();
        RegistryHolder.GLOBAL.register(this);
        if (RegistryHolder.GLOBAL.current() != null) {
            onRegistryReloaded(RegistryHolder.GLOBAL.current());
        }
    }

    @Override
    public void onRegistryReloaded(RegistrySnapshot next) {
        Minecraft.getMinecraft().addScheduledTask(() -> {
            if (active != this || next.snapshotVersion <= generation || next != RegistryHolder.GLOBAL.current()) {
                return;
            }
            for (Map.Entry<String, List<FlowRecipeWrapper>> entry : wrappersByCategory.entrySet()) {
                for (FlowRecipeWrapper wrapper : entry.getValue()) {
                    runtime.getRecipeRegistry().removeRecipe(wrapper, entry.getKey());
                }
            }
            for (Map.Entry<String, List<StructurePreviewWrapper>> entry : previewsByCategory.entrySet()) {
                for (StructurePreviewWrapper preview : entry.getValue()) {
                    runtime.getRecipeRegistry().removeRecipe(preview, entry.getKey());
                }
            }
            wrappersByCategory.clear();
            previewsByCategory.clear();
            populate(next);
            for (Map.Entry<String, List<StructurePreviewWrapper>> entry : previewsByCategory.entrySet()) {
                for (StructurePreviewWrapper preview : entry.getValue()) {
                    runtime.getRecipeRegistry().addRecipe(preview, entry.getKey());
                }
            }
            for (Map.Entry<String, List<FlowRecipeWrapper>> entry : wrappersByCategory.entrySet()) {
                for (FlowRecipeWrapper wrapper : entry.getValue()) {
                    runtime.getRecipeRegistry().addRecipe(wrapper, entry.getKey());
                }
            }
        });
    }
}
