package com.shiver.mmceu.client.renderer;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** All mutable scheduling state belongs to the render thread. */
public final class ControllerLodRenderer {
    public interface Model extends Supplier<GeoStaticVboCache.Mesh>, GeoDynamicDoubleBuffer.Writer {
        default void attached(GeoStaticVboCache.Lease mesh) {}
        /** Copy pose inputs on the client thread before handing off the reserved slot. */
        default void capture() {}
        default void bind() {}
        default boolean hasBloom() { return true; }
        void drawDynamic(ByteBuffer vertices, double x, double y, double z);
        default void drawBloom(GeoStaticVboCache.Lease mesh, ByteBuffer frame, double x, double y, double z) {}
    }

    public static final class Controller implements AutoCloseable {
        private final ResourceLocation id;
        private final EnumFacing facing;
        private final Object variant;
        private final Model model;
        private final double x, y, z;
        public AxisAlignedBB bounds;
        private GeoStaticVboCache.Lease mesh;
        private GeoDynamicDoubleBuffer frames;
        private Runnable build;
        private final Runnable glow = this::drawBloom;
        private long last = Long.MIN_VALUE;
        private double dx, dy, dz;
        private ByteBuffer pose;

        public Controller(ResourceLocation id, EnumFacing facing, Object variant, Model model,
                          double x, double y, double z, AxisAlignedBB bounds) {
            this.id = id;
            this.facing = facing;
            this.variant = variant;
            this.model = model;
            this.x = x;
            this.y = y;
            this.z = z;
            this.bounds = bounds;
        }

        private void drawBloom() {
            if (mesh != null && mesh.valid()) model.drawBloom(mesh, pose, dx, dy, dz);
        }

        private void allocateFrames() {
            GeoDynamicDoubleBuffer buffer = new GeoDynamicDoubleBuffer(mesh.dynamicVertices() * GeoStaticVboCache.STRIDE);
            frames = buffer;
            build = () -> buffer.publish(model);
        }

        @Override public void close() {
            if (mesh != null) mesh.close();
            mesh = null;
            pose = null;
        }
    }

    public static final class Stats {
        public final int totalControllers, frustumCulled, lod0Count, lod1Count, lod2Count;
        public final int dynamicBuildsTriggered, staticVboDraws, sharedVboCount;
        public final long frameCpuNanos;

        private Stats(int total, int culled, int near, int mid, int far, int builds, int draws, int shared, long elapsed) {
            totalControllers = total;
            frustumCulled = culled;
            lod0Count = near;
            lod1Count = mid;
            lod2Count = far;
            dynamicBuildsTriggered = builds;
            staticVboDraws = draws;
            sharedVboCount = shared;
            frameCpuNanos = elapsed;
        }
    }

    private final GeoStaticVboCache cache;
    private final RenderLodPolicy policy;
    private final Executor workers;
    private final BloomBridge bloom;

    public ControllerLodRenderer(GeoStaticVboCache cache, RenderLodPolicy policy, Executor workers, BloomBridge bloom) {
        this.cache = cache;
        this.policy = policy;
        this.workers = workers;
        this.bloom = bloom;
    }

    public Stats render(List<Controller> controllers, Predicate<AxisAlignedBB> frustum,
                        double cameraX, double cameraY, double cameraZ, long now) {
        long start = System.nanoTime();
        int culled = 0, near = 0, mid = 0, far = 0, builds = 0, draws = 0;
        bloom.beginFrame();
        for (int i = 0; i < controllers.size(); i++) {
            Controller c = controllers.get(i);
            if (!frustum.test(c.bounds)) {
                culled++;
                continue;
            }
            double x = c.dx = c.x - cameraX;
            double y = c.dy = c.y - cameraY;
            double z = c.dz = c.z - cameraZ;
            int lod = policy.level(x * x + y * y + z * z);
            if (lod == 0) near++;
            else if (lod == 1) mid++;
            else far++;

            if (c.mesh == null || !c.mesh.valid()) {
                c.mesh = cache.acquire(c.id, c.facing, c.variant, c.model);
                c.model.attached(c.mesh);
            }
            c.pose = null;
            if (lod < 2 && c.mesh.dynamicVertices() > 0) {
                if (c.frames == null) c.allocateFrames();
                c.frames.consume();
                if (c.frames.sequence() != 0) c.pose = c.frames.front();
                if (policy.due(lod, now, c.last) && c.frames.reserve()) {
                    try {
                        c.model.capture();
                        workers.execute(c.build);
                    } catch (RuntimeException | Error failure) {
                        c.frames.cancelReservation();
                        throw failure;
                    }
                    c.last = now;
                    builds++;
                }
            }
            c.model.bind();
            if (c.mesh.draw(c.pose == null, x, y, z)) draws++;
            if (c.pose != null) c.model.drawDynamic(c.pose, x, y, z);
            if (lod == 0 && c.model.hasBloom()) bloom.collect(c.glow);
        }
        return new Stats(controllers.size(), culled, near, mid, far, builds, draws, cache.size(), System.nanoTime() - start);
    }
}
