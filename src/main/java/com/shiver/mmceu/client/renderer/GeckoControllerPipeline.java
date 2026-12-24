package com.shiver.mmceu.client.renderer;

import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.CompiledStructure;
import com.shiver.mmceu.core.config.MMCEUConfig;
import net.minecraftforge.fml.common.Loader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.client.MinecraftForgeClient;
import software.bernie.geckolib3.geo.render.built.GeoModel;

import org.lwjgl.opengl.GL11;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ForkJoinPool;

/** TESRs collect instances. RenderGlobal drains the batch exactly once in pass zero. */
public final class GeckoControllerPipeline {
    public static final GeckoControllerPipeline INSTANCE = new GeckoControllerPipeline();

    private static RenderLodPolicy configuredLod() {
        com.shiver.mmceu.core.config.MMCEUConfig.ClientConfig cfg = com.shiver.mmceu.core.config.MMCEUConfig.current.client;
        return new RenderLodPolicy(cfg.lod0Distance, cfg.lod1Distance, 1_000_000_000L / cfg.lod1Hz);
    }

    private final GeoStaticVboCache cache = new GeoStaticVboCache(new OpenGlVboBackend());
    private final BloomBridge bloom = new BloomBridge(
            () -> !com.shiver.mmceu.core.config.MMCEUConfig.current.client.bloom || ShaderCompat.isOptifineShaderPackLoaded(),
            () -> Loader.isModLoaded("lumenized") || Loader.isModLoaded("gregtech") ? GeckoBloomChannel::register : null);
    private final ControllerLodRenderer renderer = new ControllerLodRenderer(cache, configuredLod(), job -> {
        if (MMCEUConfig.current.client.asyncControllerModelRender) ForkJoinPool.commonPool().execute(job);
        else job.run();
    }, bloom);
    private final Map<TileController, Instance> active = new IdentityHashMap<>();
    private final List<ControllerLodRenderer.Controller> batch = new ArrayList<>();
    private long frame;
    private ControllerLodRenderer.Stats stats;

    private GeckoControllerPipeline() {}

    boolean hasBloom() { return bloom.size() != 0; }

    public ControllerLodRenderer.Stats stats() { return stats; }

    public void collect(TileController tile, GeoModelRegistry.Model model) {
        if (MinecraftForgeClient.getRenderPass() != 0) return;
        Instance instance = active.get(tile);
        if (instance == null || instance.provider != model || instance.facing != tile.facing()
                || instance.pattern != tile.structure().compiledStructure()) {
            if (instance != null) instance.controller.close();
            instance = new Instance(tile, model);
            active.put(tile, instance);
        }
        if (instance.seen != frame) {
            instance.seen = frame;
            batch.add(instance.controller);
        }
    }

    public void renderDummy(TileController tile, GeoModelRegistry.Model model) {
        Instance dummy = new Instance(tile, model);
        BlockPos pos = tile.getPos();
        begin();
        try {
            renderer.render(java.util.Collections.singletonList(dummy.controller), box -> true,
                    pos.getX(), pos.getY(), pos.getZ(), System.nanoTime());
        } finally {
            dummy.controller.close();
            end();
        }
    }
    public void draw(ICamera camera) {
        for (Iterator<Instance> it = active.values().iterator(); it.hasNext();) {
            Instance instance = it.next();
            if (instance.tile.isInvalid() || frame - instance.seen > 120) {
                instance.controller.close();
                it.remove();
            }
        }
        boolean drawing = !batch.isEmpty();
        if (drawing) begin();
        try {
            stats = renderer.render(batch, camera::isBoundingBoxInFrustum,
                    TileEntityRendererDispatcher.staticPlayerX, TileEntityRendererDispatcher.staticPlayerY,
                    TileEntityRendererDispatcher.staticPlayerZ, System.nanoTime());
        } finally {
            batch.clear();
            frame++;
            if (drawing) end();
        }
    }

    public void clear() {
        if (!Minecraft.getMinecraft().isCallingFromMinecraftThread()) {
            Minecraft.getMinecraft().addScheduledTask(this::clear);
            return;
        }
        bloom.beginFrame();
        batch.clear();
        for (Instance instance : active.values()) instance.controller.close();
        active.clear();
        cache.close();
        stats = null;
    }

    private static float lightX, lightY;
    private static boolean cull, blend;
    private static int srcRgb, dstRgb, srcAlpha, dstAlpha;

    static void begin() {
        lightX = OpenGlHelper.lastBrightnessX;
        lightY = OpenGlHelper.lastBrightnessY;
        blend = GL11.glIsEnabled(GL11.GL_BLEND);
        cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        srcRgb = GL11.glGetInteger(org.lwjgl.opengl.GL14.GL_BLEND_SRC_RGB);
        dstRgb = GL11.glGetInteger(org.lwjgl.opengl.GL14.GL_BLEND_DST_RGB);
        srcAlpha = GL11.glGetInteger(org.lwjgl.opengl.GL14.GL_BLEND_SRC_ALPHA);
        dstAlpha = GL11.glGetInteger(org.lwjgl.opengl.GL14.GL_BLEND_DST_ALPHA);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.disableCull();
        OpenGlVboBackend.begin();
    }

    static void end() {
        OpenGlVboBackend.end();
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lightX, lightY);
        if (cull) GlStateManager.enableCull();
        GlStateManager.tryBlendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
        if (!blend) GlStateManager.disableBlend();
        Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
    }

    private static final class Instance implements ControllerLodRenderer.Model {
        final TileController tile;
        final GeoModelRegistry.Model provider;
        final EnumFacing facing;
        final CompiledStructure pattern;
        final ControllerLodRenderer.Controller controller;
        GeckoGeometry geometry;
        GeoModelRegistry.Actor actor;
        GeckoGeometry.Pose pose;
        long seen = -1;

        Instance(TileController tile, GeoModelRegistry.Model provider) {
            this.tile = tile;
            this.provider = provider;
            facing = tile.facing();
            pattern = tile.structure().compiledStructure();
            BlockPos pos = tile.getPos();
            AxisAlignedBB bounds = new AxisAlignedBB(pos);
            AxisAlignedBB custom = tile.structure().definition.visual.controllerBounds;
            if (custom != null) bounds = bounds.union(custom.offset(pos));
            if (pattern != null) bounds = bounds.union(new AxisAlignedBB(
                    pattern.minX, pattern.minY, pattern.minZ, pattern.maxX + 1, pattern.maxY + 1, pattern.maxZ + 1).offset(pos));
            controller = new ControllerLodRenderer.Controller(provider.getModelLocation(), facing,
                    provider.getAnimationFileLocation(), this, pos.getX(), pos.getY(), pos.getZ(), bounds);
        }

        @Override public GeoStaticVboCache.Mesh get() { return GeckoGeometry.bake(provider, facing); }

        @Override public void attached(GeoStaticVboCache.Lease mesh) { geometry = (GeckoGeometry) mesh.layout(); }

        @Override public boolean hasBloom() {
            return geometry.fixedGlow() != 0 || geometry.movingGlow() != 0;
        }

        @Override public void capture() {
            if (pose == null) pose = geometry.new Pose();
            if (actor == null) actor = new GeoModelRegistry.Actor(tile, provider);
            GeoModel live = provider.getModel(provider.getModelLocation());
            if (provider.animations != null) provider.setLivingAnimations(actor, System.identityHashCode(tile));
            pose.capture(live, true);
        }

        @Override public void fill(ByteBuffer target) { pose.writeDynamic(target); }

        @Override public void bind() {
            Minecraft.getMinecraft().getTextureManager().bindTexture(provider.getTextureLocation());
            int light = tile.getWorld() == null ? 0xf000f0 : tile.getWorld().getCombinedLight(tile.getPos(), 0);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, light & 65535, light >>> 16);
        }

        @Override public void drawDynamic(ByteBuffer data, double x, double y, double z) {
            OpenGlVboBackend.draw(0, data, data.remaining() / GeoStaticVboCache.STRIDE, x, y, z);
        }

        @Override public void drawBloom(GeoStaticVboCache.Lease mesh, ByteBuffer data, double x, double y, double z) {
            Minecraft.getMinecraft().getTextureManager().bindTexture(provider.getTextureLocation());
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            mesh.drawGlow(x, y, z);
            if (data != null) OpenGlVboBackend.draw(0, data, geometry.movingGlow(), x, y, z);
        }
    }
}
