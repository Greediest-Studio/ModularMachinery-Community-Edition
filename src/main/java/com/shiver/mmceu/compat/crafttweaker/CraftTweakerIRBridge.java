package com.shiver.mmceu.compat.crafttweaker;

import com.shiver.mmceu.api.event.InternalMachineEvent;
import com.shiver.mmceu.api.event.MachineEventType;
import com.shiver.mmceu.compat.crafttweaker.builder.ScriptBuilders;
import com.shiver.mmceu.compat.crafttweaker.callback.Action;
import com.shiver.mmceu.compat.crafttweaker.controller.*;
import com.shiver.mmceu.compat.crafttweaker.event.*;
import com.shiver.mmceu.compat.crafttweaker.upgrade.*;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.loader.*;
import com.shiver.mmceu.runtime.MainThreadCommitBudget;
import crafttweaker.util.IEventHandler;
import java.util.*;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

public final class CraftTweakerIRBridge {
    public static final CraftTweakerIRBridge GLOBAL = new CraftTweakerIRBridge();

    private static final class Handlers {
        final Map<ResourceLocation, Map<Class<?>, List<Consumer<MachineEvent>>>> byId = new HashMap<>();

        <E extends MachineEvent> void add(String id, Class<E> type, IEventHandler<E> handler) {
            byId.computeIfAbsent(NamespaceAliases.parse(id), k -> new HashMap<>())
                    .computeIfAbsent(type, k -> new ArrayList<>())
                    .add(event -> handler.handle(type.cast(event)));
        }

        boolean has(ResourceLocation id, Class<?> type) {
            return byId.getOrDefault(NamespaceAliases.normalize(id), Collections.emptyMap())
                    .containsKey(type);
        }

        void post(ResourceLocation id, MachineEvent event) {
            Map<Class<?>, List<Consumer<MachineEvent>>> map = byId.get(NamespaceAliases.normalize(id));
            if (map == null) {
                return;
            }
            for (Consumer<MachineEvent> handler : map.getOrDefault(event.getClass(), Collections.emptyList())) {
                if (event.isCanceled()) {
                    return;
                }
                handler.accept(event);
            }
        }
    }

    private static final class Generation {
        final ScriptBuilders builders = new ScriptBuilders();
        final Handlers machines = new Handlers(), recipes = new Handlers();
        final Map<String, MachineUpgrade> upgrades = new LinkedHashMap<>();
        final List<ItemStack> supported = new ArrayList<>();
        final Map<ItemStack, List<MachineUpgrade>> fixed = new IdentityHashMap<>();
        final DefinitionIRBundle.Builder definitions = new DefinitionIRBundle.Builder();
        final MainThreadCommitBudget tasks = new MainThreadCommitBudget();
    }

    private volatile Generation active = new Generation();
    private volatile Generation candidate;

    private Generation staging() {
        return candidate == null ? active : candidate;
    }

    ScriptBuilders liveBuilders() {
        return active.builders;
    }

    public ScriptBuilders builders() {
        return staging().builders;
    }

    private final Set<CraftTweakerDriver> drivers = Collections.newSetFromMap(new WeakHashMap<>());

    public void stage(MachineDefinitionIR ir) {
        staging().definitions.add(ir);
    }

    public void stage(MachinePatchIR patch) {
        staging().definitions.add(patch);
    }

    public void stage(RecipeDefinitionIR ir) {
        staging().definitions.add(ir);
    }

    public void stage(AdapterBindingIR ir) {
        staging().definitions.add(ir);
    }

    public DefinitionIRBundle snapshot() {
        Generation generation = staging();
        DefinitionIRBundle.Builder out = new DefinitionIRBundle.Builder().add(generation.definitions.build());
        generation.builders.export(out);
        return out.build();
    }

    public void beginReload() {
        if (candidate != null) {
            throw new IllegalStateException("Script reload already in progress");
        }
        candidate = new Generation();
    }

    public boolean reloading() {
        return candidate != null;
    }

    public void abortReload() {
        candidate = null;
    }

    public void publishReload() {
        active = Objects.requireNonNull(candidate, "No pending script reload");
        candidate = null;
    }

    public void clearForReload() {
        if (candidate != null) {
            candidate = new Generation();
        } else {
            active = new Generation();
            for (CraftTweakerDriver driver : drivers) {
                driver.reset();
            }
        }
    }

    public CraftTweakerDriver driver(CompiledRecipeBook book) {
        CraftTweakerDriver driver = new CraftTweakerDriver(this, book);
        drivers.add(driver);
        return driver;
    }

    public <E extends MachineEvent> void onMachine(String id, Class<E> type, IEventHandler<E> handler) {
        staging().machines.add(id, type, handler);
        if (candidate != null) {
            return;
        }
        ResourceLocation key = NamespaceAliases.parse(id);
        for (CraftTweakerDriver driver : drivers) {
            if (key.equals(driver.machineId())) {
                driver.refresh();
            }
        }
    }

    public <E extends RecipeEvent> void onRecipe(String id, Class<E> type, IEventHandler<E> handler) {
        staging().recipes.add(id, type, handler);
        if (candidate != null) {
            return;
        }
        ResourceLocation key = NamespaceAliases.parse(id);
        for (CraftTweakerDriver driver : drivers) {
            if (driver.book() != null && driver.book().get(key) != null) {
                driver.refresh();
            }
        }
    }

    public void registerUpgrade(String name, MachineUpgrade upgrade) {
        if (staging().upgrades.putIfAbsent(name, Objects.requireNonNull(upgrade)) != null) {
            throw new IllegalArgumentException("Duplicate upgrade " + name);
        }
    }

    public MachineUpgrade upgrade(String name) {
        return staging().upgrades.get(name);
    }

    public void support(ItemStack stack, MachineUpgrade upgrade) {
        ItemStack key = stack.copy();
        staging().supported.add(key);
        if (upgrade != null) {
            staging().fixed.computeIfAbsent(key, k -> new ArrayList<>()).add(upgrade);
        }
    }

    private static boolean matches(ItemStack key, ItemStack stack) {
        return key.isItemEqual(stack)
                || (key.getItem() == stack.getItem() && key.getItem().isDamageable());
    }

    public boolean supported(ItemStack stack) {
        for (ItemStack key : staging().supported) {
            if (matches(key, stack)) {
                return true;
            }
        }
        return false;
    }

    public List<MachineUpgrade> itemUpgrades(ItemStack stack) {
        Map<String, MachineUpgrade> result = new LinkedHashMap<>();
        for (ItemStack key : staging().supported) {
            if (matches(key, stack)) {
                for (MachineUpgrade upgrade : staging().fixed.getOrDefault(key, Collections.emptyList())) {
                    result.putIfAbsent(upgrade.getType().getName(), upgrade);
                }
            }
        }
        NBTTagCompound tag = stack.getSubCompound("MMCEUUpgrades");
        if (tag != null && supported(stack)) {
            for (String name : tag.getKeySet()) {
                if (tag.getBoolean(name) && staging().upgrades.containsKey(name)) {
                    result.putIfAbsent(name, staging().upgrades.get(name));
                }
            }
        }
        List<MachineUpgrade> copies = new ArrayList<>(result.size());
        for (MachineUpgrade upgrade : result.values()) {
            copies.add(upgrade.copy(stack));
        }
        return copies;
    }

    public boolean hasMachineTickEvent(ResourceLocation machine, Iterable<? extends MachineUpgrade> installed) {
        return handles(machine, null, MachineTickEvent.class, installed);
    }

    public boolean hasRecipeOrFactoryTickEvent(ResourceLocation recipe, Iterable<? extends MachineUpgrade> installed) {
        return handles(null, recipe, RecipeTickEvent.class, installed)
                || handles(null, recipe, FactoryRecipeTickEvent.class, installed);
    }

    boolean handles(
            ResourceLocation machine,
            ResourceLocation recipe,
            Class<?> type,
            Iterable<? extends MachineUpgrade> installed) {
        if (machine != null && active.machines.has(machine, type)
                || recipe != null && active.recipes.has(recipe, type)) {
            return true;
        }
        for (MachineUpgrade upgrade : installed) {
            if (!upgrade.getEventHandlers(type).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    void postModelEvent(ResourceLocation machineId, IMachineController controller, MachineEvent event) {
        if (controller instanceof MachineController mc) {
            for (MachineUpgrade upgrade : mc.installed()) {
                for (UpgradeEventHandlerCT handler : upgrade.getEventHandlers(event.getClass())) {
                    if (!event.isCanceled()) {
                        handler.handle(event, upgrade);
                    }
                }
            }
        }
        active.machines.post(machineId, event);
    }

    public InternalMachineEvent post(MachineEventType type, MachineEvent event) {
        MachineController controller = (MachineController) event.getIMachineController();
        List<SimpleDynamicMachineUpgrade> bindings = null;
        for (MachineUpgrade upgrade : controller.installed()) {
            if (upgrade instanceof SimpleDynamicMachineUpgrade dynamic) {
                if (bindings == null) {
                    bindings = new ArrayList<>();
                }
                bindings.add(dynamic);
            }
        }
        try {
            return dispatch(type, event, controller);
        } finally {
            if (bindings != null) {
                for (SimpleDynamicMachineUpgrade binding : bindings) {
                    binding.prepareItemChange();
                }
                for (SimpleDynamicMachineUpgrade binding : bindings) {
                    binding.flushItemChange();
                }
            }
        }
    }

    private InternalMachineEvent dispatch(MachineEventType type, MachineEvent event, MachineController controller) {
        TileController tile = controller.getController();
        RecipeEvent recipe = event instanceof RecipeEvent ? (RecipeEvent) event : null;
        InternalMachineEvent result = new InternalMachineEvent(
                type, tile, recipe == null ? null : recipe.getRecipeThread().slot(), tile.currentTick());
        for (MachineUpgrade upgrade : controller.installed()) {
            for (UpgradeEventHandlerCT handler : upgrade.getEventHandlers(event.getClass())) {
                if (!event.isCanceled()) {
                    handler.handle(event, upgrade);
                }
            }
        }
        active.machines.post(tile.machineId(), event);
        if (recipe != null) {
            ResourceLocation id = recipe.getActiveRecipe().id();
            active.recipes.post(id, event);
            if (tile.driver() instanceof CraftTweakerDriver) {
                CompiledRecipeBook book = ((CraftTweakerDriver) tile.driver()).book();
                if (book != null && book.get(id) != null) {
                    book.get(id).callbacks.post(event, event::isCanceled);
                }
            }
        }
        if (event instanceof RecipeCheckEvent && ((RecipeCheckEvent) event).isFailure()) {
            result.fail(((RecipeCheckEvent) event).getFailureReason());
        } else if (event.isCanceled()) {
            result.cancel();
        }
        return result;
    }

    public void enqueue(Action action) {
        if (!staging().tasks.submit(action::doAction)) {
            throw new RejectedExecutionException("Script commit queue full");
        }
    }

    public int drainSyncTasks() {
        return active.tasks.drainWithinBudget();
    }
}
