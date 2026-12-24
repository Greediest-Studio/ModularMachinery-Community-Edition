package com.shiver.mmceu.client.preview.state;

import com.shiver.mmceu.structure.MachineDefinition;

import com.shiver.mmceu.core.config.MMCEUConfig;

import com.shiver.mmceu.client.preview.render.SectionMeshCompiler;
import net.minecraft.client.Minecraft;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * VRAM-budget-aware LRU cache for {@link PreviewSceneController} instances.
 * <p>
 * Keeps at most {@value #MAX_ACTIVE_SCENES} scenes and stays within {@link Config#previewVramBudgetMB} MiB
 * (default 256 MiB), expiring idle scenes after 60 seconds and immediately freeing OpenGL VBO/FBO handles
 * on eviction, world unload, resource reload, or JEI reload.
 */
public final class PreviewSceneCache {
    public static final int  MAX_ACTIVE_SCENES = 4;
    public static final long IDLE_EXPIRE_MS    = 60_000L;

    private static final LinkedHashMap<MachineDefinition, PreviewSceneController> CACHE =
        new LinkedHashMap<>(8, 0.75f, true);

    private static long lastCleanupMs = 0L;

    private PreviewSceneCache() {
    }

    @Nonnull
    public static synchronized PreviewSceneController getOrCreate(@Nonnull MachineDefinition machine) {
        PreviewSceneController existing = CACHE.get(machine);
        if (existing != null && !existing.isDisposed()) {
            existing.touch();
            return existing;
        }
        PreviewSceneController created = new PreviewSceneController(machine);
        CACHE.put(machine, created);
        enforceBudget(machine);
        return created;
    }

    @Nullable
    public static synchronized PreviewSceneController getIfPresent(@Nonnull MachineDefinition machine) {
        PreviewSceneController existing = CACHE.get(machine);
        if (existing != null && !existing.isDisposed()) {
            return existing;
        }
        return null;
    }

    /**
     * Periodically called on client tick to expire idle scenes and enforce VRAM budget.
     */
    public static synchronized void tickCleanup() {
        long now = System.currentTimeMillis();
        if (now - lastCleanupMs < 5_000L || CACHE.isEmpty()) {
            return;
        }
        lastCleanupMs = now;

        Iterator<Map.Entry<MachineDefinition, PreviewSceneController>> it = CACHE.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<MachineDefinition, PreviewSceneController> entry = it.next();
            PreviewSceneController ctrl = entry.getValue();
            if (ctrl.isDisposed() || (now - ctrl.getLastAccessMs() >= IDLE_EXPIRE_MS)) {
                disposeOnRenderThread(ctrl);
                it.remove();
            }
        }
        enforceBudget(null);
    }

    public static synchronized void enforceBudget(@Nullable MachineDefinition protectedMachine) {
        if (CACHE.size() <= 1) {
            return;
        }
        long budgetBytes = Math.max(32L, (long) MMCEUConfig.current.preview.previewVramBudgetMB) * 1024L * 1024L;
        long totalBytes = computeTotalGpuBytes();

        Iterator<Map.Entry<MachineDefinition, PreviewSceneController>> it = CACHE.entrySet().iterator();
        while (it.hasNext() && (CACHE.size() > MAX_ACTIVE_SCENES || (totalBytes > budgetBytes && CACHE.size() > 1))) {
            Map.Entry<MachineDefinition, PreviewSceneController> oldest = it.next();
            if (oldest.getKey() == protectedMachine) {
                continue;
            }
            totalBytes -= oldest.getValue().getEstimatedGpuBytes();
            disposeOnRenderThread(oldest.getValue());
            it.remove();
        }
    }

    public static synchronized void clearAll() {
        for (PreviewSceneController ctrl : CACHE.values()) {
            disposeOnRenderThread(ctrl);
        }
        CACHE.clear();
        SectionMeshCompiler.clearStateCaches();
    }

    public static synchronized int getCachedSceneCount() {
        return CACHE.size();
    }

    public static synchronized long computeTotalGpuBytes() {
        long total = 0L;
        for (PreviewSceneController ctrl : CACHE.values()) {
            total += ctrl.getEstimatedGpuBytes();
        }
        return total;
    }

    private static void disposeOnRenderThread(PreviewSceneController ctrl) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.isCallingFromMinecraftThread()) {
            ctrl.dispose();
        } else {
            mc.addScheduledTask(ctrl::dispose);
        }
    }
}
