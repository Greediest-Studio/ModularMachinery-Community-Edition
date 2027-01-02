package com.shiver.mmceu.client.renderer.magic;

import WayofTime.bloodmagic.client.render.entity.RenderEntityMeteor;
import com.shiver.mmceu.compat.magic.bloodmagic.EntityImprovedMeteor;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.util.ResourceLocation;

public final class RenderImprovedMeteor extends Render<EntityImprovedMeteor> {
    private final RenderEntityMeteor delegate;

    public RenderImprovedMeteor(RenderManager renderManager) {
        super(renderManager);
        this.delegate = new RenderEntityMeteor(renderManager);
    }

    @Override
    public void doRender(
            EntityImprovedMeteor entity, double x, double y, double z, float entityYaw, float partialTicks) {
        delegate.doRender(entity, x, y, z, entityYaw, partialTicks);
    }

    @Override
    protected ResourceLocation getEntityTexture(EntityImprovedMeteor entity) {
        return new ResourceLocation("bloodmagic", "textures/models/Meteor.png");
    }
}
