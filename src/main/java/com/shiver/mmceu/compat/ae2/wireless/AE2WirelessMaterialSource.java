package com.shiver.mmceu.compat.ae2.wireless;

import com.shiver.mmceu.assembly.source.MaterialSource;
import javax.annotation.Nullable;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

public final class AE2WirelessMaterialSource implements MaterialSource {
    private final AE2WirelessEndpoint endpoint;

    public AE2WirelessMaterialSource(AE2WirelessEndpoint endpoint) {
        this.endpoint = endpoint;
    }

    public AE2WirelessMaterialSource(EntityPlayer player) {
        this(new PlayerWirelessEndpoint(player));
    }

    @Override
    public int priority() {
        return 10;
    }

    @Override
    public int recoveryPriority() {
        return 200;
    }

    @Nullable
    private AE2WirelessEndpoint.Link link(boolean insert) {
        AE2WirelessEndpoint.Link link = endpoint.connect(insert);
        return link != null && link.bound() && link.powered() && (link.inRange() || link.crossDimensional())
                ? link
                : null;
    }

    @Override
    public int extractItem(ItemStack template, int count, boolean simulate) {
        AE2WirelessEndpoint.Link link = link(false);
        return link == null ? 0 : link.item(template, count, simulate);
    }

    @Override
    public int extractFluid(FluidStack template, int amount, boolean simulate) {
        AE2WirelessEndpoint.Link link = link(false);
        return link == null ? 0 : link.fluid(template, amount, simulate);
    }

    @Override
    public int insertItem(ItemStack stack, boolean simulate) {
        AE2WirelessEndpoint.Link link = link(true);
        return link == null ? stack.getCount() : stack.getCount() - link.item(stack, stack.getCount(), simulate);
    }

    @Override
    public int insertFluid(FluidStack stack, boolean simulate) {
        AE2WirelessEndpoint.Link link = link(true);
        return link == null ? 0 : link.fluid(stack, stack.amount, simulate);
    }
}
