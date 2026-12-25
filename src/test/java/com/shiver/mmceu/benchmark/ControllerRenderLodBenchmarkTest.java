package com.shiver.mmceu.benchmark;

import static org.junit.Assert.*;

import com.shiver.mmceu.client.preview.render.PreviewFrustum;
import com.shiver.mmceu.client.renderer.geo.ControllerLodRenderer;
import com.shiver.mmceu.client.renderer.geo.GeoStaticVboCache;
import com.shiver.mmceu.client.renderer.geo.GpuVboBackend;
import com.shiver.mmceu.client.renderer.geo.RenderLodPolicy;
import com.shiver.mmceu.core.diagnostics.RollingMicrosWindow;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import org.junit.Test;

public class ControllerRenderLodBenchmarkTest {
    private static final int WARMUP = 150, SAMPLES = 1000, STATIC = 24_000, BONES = 96;
    private static final int BYTES = BONES * 24 * GeoStaticVboCache.STRIDE;

    private static final class Gpu implements GpuVboBackend {
        int uploads, deletes, draws, rest;

        @Override
        public int upload(ByteBuffer data) {
            return ++uploads;
        }

        @Override
        public void draw(int id, int count, double x, double y, double z) {
            draws++;
            if (count > STATIC) {
                rest++;
            }
        }

        @Override
        public void delete(int id) {
            deletes++;
        }
    }

    private static final class Animated implements ControllerLodRenderer.Model {
        private final float[] pose = new float[BONES];
        int builds, draws, captures;

        @Override
        public GeoStaticVboCache.Mesh get() {
            return new GeoStaticVboCache.Mesh(
                    ByteBuffer.allocateDirect(STATIC * GeoStaticVboCache.STRIDE + BYTES), STATIC);
        }

        @Override
        public void capture() {
            captures++;
            for (int i = 0; i < BONES; i++) {
                pose[i] = (float) Math.sin((i + captures) * 0.03);
            }
        }

        @Override
        public void fill(ByteBuffer target) {
            int sequence = ++builds;
            for (int i = 0; i < BONES; i++) {
                float rotation = pose[i];
                for (int v = 0; v < 24; v++) {
                    target.putFloat(v * rotation)
                            .putFloat(i)
                            .putFloat(1 - rotation)
                            .putFloat(v & 1)
                            .putFloat(v & 2)
                            .putInt(-1)
                            .putInt(sequence);
                }
            }
        }

        @Override
        public void drawDynamic(ByteBuffer vertices, double x, double y, double z) {
            int first = vertices.getInt(24);
            if (first == 0 || vertices.remaining() != BYTES || vertices.getInt(BYTES - 4) != first) {
                throw new AssertionError("Incomplete geometry");
            }
            draws++;
        }
    }

    @Test
    public void oneHundredVisibleAnimatedControllersAtSixtyFps() throws Exception {
        Gpu gpu = new Gpu();
        GeoStaticVboCache cache = new GeoStaticVboCache(gpu);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        ControllerLodRenderer renderer = new ControllerLodRenderer(cache, new RenderLodPolicy(), worker);
        List<ControllerLodRenderer.Controller> controllers = new ArrayList<>();
        List<Animated> models = new ArrayList<>();
        ResourceLocation id = new ResourceLocation("mmceu", "large_press.geo.json");
        for (int i = 0; i < 150; i++) {
            int x = (i % 10 - 5) * 5;
            int z = i < 40 ? 16 + i / 10 * 6 : i < 75 ? 64 + (i - 40) / 10 * 10 : i < 100 ? 136 + i % 3 * 12 : 250;
            Animated model = new Animated();
            models.add(model);
            controllers.add(new ControllerLodRenderer.Controller(
                    id, EnumFacing.NORTH, null, model, x, 0, z, new AxisAlignedBB(x - 8, -8, z - 8, x + 8, 8, z + 8)));
        }
        float[] identity = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        float[] projection = identity.clone();
        projection[0] = projection[5] = projection[10] = 1f / 192;
        PreviewFrustum planes = new PreviewFrustum();
        planes.extract(projection, identity);
        Predicate<AxisAlignedBB> frustum = b -> planes.intersectsAABB(
                (float) b.minX, (float) b.minY, (float) b.minZ, (float) b.maxX, (float) b.maxY, (float) b.maxZ);
        RollingMicrosWindow times = new RollingMicrosWindow(SAMPLES);
        int submissions = 0;
        try {
            for (int frame = 0; frame < WARMUP + SAMPLES; frame++) {
                long now = frame * 1_000_000_000L / 60;
                long start = System.nanoTime();
                ControllerLodRenderer.Stats stats = renderer.render(controllers, frustum, 0, 0, 0, now);
                long elapsed = System.nanoTime() - start;
                if (frame >= WARMUP) {
                    times.recordNanos(elapsed);
                    submissions += stats.dynamicBuildsTriggered;
                }
                worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
                assertEquals(150, stats.totalControllers);
                assertEquals(50, stats.frustumCulled);
                assertEquals(40, stats.lod0Count);
                assertEquals(35, stats.lod1Count);
                assertEquals(25, stats.lod2Count);
                assertEquals(frame % 3 == 0 ? 75 : 40, stats.dynamicBuildsTriggered);
                assertEquals(100, stats.staticVboDraws);
                assertEquals(1, stats.sharedVboCount);
            }
            int total = WARMUP + SAMPLES;
            for (int i = 0; i < models.size(); i++) {
                Animated model = models.get(i);
                assertEquals(i < 40 ? total : i < 75 ? (total + 2) / 3 : 0, model.builds);
                assertEquals(model.builds, model.captures);
                assertEquals(i < 75 ? total - 1 : 0, model.draws);
            }
            assertEquals(100 * total, gpu.draws);
            assertEquals(25 * total + 75, gpu.rest);
            assertEquals(1, gpu.uploads);
            RollingMicrosWindow.Snapshot s = times.snapshot();
            System.out.printf(
                    Locale.ROOT,
                    "CPU ms/frame n=%d P50=%.6f P95=%.6f P99=%.6f Avg=%.6f Max=%.6f "
                            + "LOD=40/35/25 culled=50/150 (33.33%%) VBO=%d reuse=99%% builds=%d%n",
                    s.count,
                    s.p50Micros / 1000,
                    s.p95Micros / 1000,
                    s.p99Micros / 1000,
                    s.avgMicros / 1000,
                    s.maxMicros / 1000,
                    gpu.uploads,
                    submissions);
            assertEquals(SAMPLES, s.count);
            assertTrue("Avg CPU budget", s.avgMicros < 1500);
            assertTrue("P99 CPU budget", s.p99Micros < 1500);
        } finally {
            worker.shutdownNow();
            cache.close();
        }
        assertEquals(gpu.uploads, gpu.deletes);
    }
}
