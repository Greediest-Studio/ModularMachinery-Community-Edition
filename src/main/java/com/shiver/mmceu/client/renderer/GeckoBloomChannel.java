package com.shiver.mmceu.client.renderer;

import gregtech.client.renderer.IRenderSetup;
import gregtech.client.shader.postprocessing.BloomType;
import gregtech.client.utils.BloomEffectUtil;
import gregtech.client.utils.EffectRenderContext;
import gregtech.client.utils.IBloomEffect;
import net.minecraft.client.renderer.BufferBuilder;

/** Loaded only after the optional Lumenized / GTCEu channel is detected. */
final class GeckoBloomChannel implements IRenderSetup, IBloomEffect {
    private final Runnable render;

    private GeckoBloomChannel(Runnable render) { this.render = render; }

    static void register(Runnable render) {
        GeckoBloomChannel channel = new GeckoBloomChannel(render);
        BloomEffectUtil.registerBloomRender(channel, BloomType.UNREAL, channel, ticket -> true);
    }

    @Override public void preDraw(BufferBuilder builder) {}
    @Override public void postDraw(BufferBuilder builder) {}
    @Override public boolean shouldRenderBloomEffect(EffectRenderContext context) {
        return GeckoControllerPipeline.INSTANCE.hasBloom();
    }

    @Override public void renderBloomEffect(BufferBuilder builder, EffectRenderContext context) {
        GeckoControllerPipeline.begin();
        try {
            render.run();
        } finally {
            GeckoControllerPipeline.end();
        }
    }
}
