package com.shiver.mmceu.compat.fluxnetworks;

import static org.junit.Assert.*;

import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import java.util.ArrayList;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.energy.IEnergyStorage;
import org.junit.Test;
import sonar.fluxnetworks.api.network.FluxLogicType;
import sonar.fluxnetworks.common.connection.FluxNetworkServer;
import sonar.fluxnetworks.common.tileentity.TileFluxCore;

public class FluxNetworkPortTest {
    @Test
    public void severalPlugsSharePointBudgetAndEachPlugRespectsItsOwnLimit() {
        Bootstrap.register();
        var specs = new HatchRegistry();
        new FluxNetworksCompatPlugin().registerHatches(specs);
        var point = new FluxHatchTile.Input(specs.getById("flux_input_hatch"));
        var network = new FluxNetworkServer();
        network.setSetting(sonar.fluxnetworks.api.network.NetworkSettings.NETWORK_ID, 8);
        point.connect(network);
        TileFluxCore input = point.flux().port();
        input.disableLimit = false;
        input.limit = 100;
        input.sendPackets();
        network.getConnections(FluxLogicType.ANY).add(input);
        network.getConnections(FluxLogicType.POINT).add(input);
        var plugs = new ArrayList<FluxHatchTile.Output>();
        for (int i = 0; i < 2; i++) {
            var plug = new FluxHatchTile.Output(specs.getById("flux_output_hatch"));
            plugs.add(plug);
            plug.connect(network);
            plug.flux().buffer.setEnergyLong(1000);
            TileFluxCore port = plug.flux().port();
            port.priority = i;
            port.limit = 60;
            port.disableLimit = false;
            port.sendPackets();
            network.getConnections(FluxLogicType.ANY).add(port);
            network.getConnections(FluxLogicType.PLUG).add(port);
        }
        network.onEndServerTick();
        assertEquals(100, point.getTransferBuffer());
        assertEquals(60, plugs.get(1).getTransferChange());
        assertEquals(40, plugs.get(0).getTransferChange());
        assertFalse(network.sortConnections);
        TileFluxCore low = plugs.get(0).flux().port();
        low.customName = null;
        low.surgeMode = true;
        low.sendPackets();
        assertTrue(network.sortConnections);
        assertEquals(Integer.MAX_VALUE, low.getLogicPriority());
        assertEquals(0, low.getRawPriority());
        network.onEndServerTick();
        assertEquals(200, point.getTransferBuffer());
        assertEquals(60, plugs.get(0).getTransferChange());
        assertEquals(40, plugs.get(1).getTransferChange());
        assertFalse(network.sortConnections);
        plugs.get(0).flux().setPriority(0, false);
        assertEquals(0, low.getLogicPriority());
        assertTrue(network.sortConnections);
        var status = new NBTTagCompound();
        point.appendGuiStatus(status);
        var viewer = new FluxHatchTile.Input(point.spec());
        viewer.flux().receiveGuiStatus(status);
        assertEquals(200, viewer.getTransferBuffer());
        assertEquals(-100, viewer.getTransferChange());
    }

    @Test
    public void repeatedRequestsUseRemainingBudgetEvenIfBufferIsDrainedOrRefilled() {
        Bootstrap.register();
        var specs = new HatchRegistry();
        new FluxNetworksCompatPlugin().registerHatches(specs);
        var point = new FluxHatchTile.Input(specs.getById("flux_input_hatch")).flux();
        var plug = new FluxHatchTile.Output(specs.getById("flux_output_hatch")).flux();
        point.unlimited = plug.unlimited = false;
        point.limit = plug.limit = 80;
        point.addToBuffer(50);
        point.buffer.setEnergyLong(0);
        assertEquals(30, point.getRequest());
        point.addToBuffer(70);
        assertEquals(0, point.getRequest());
        plug.buffer.setEnergyLong(500);
        assertEquals(35, plug.removeFromBuffer(35));
        assertEquals(45, plug.removeFromBuffer(Long.MAX_VALUE));
        assertEquals(0, plug.removeFromBuffer(1));
        plug.onCycleEnd();
        point.onCycleEnd();
        assertEquals(80, plug.getChange());
        assertEquals(-80, point.getChange());
        assertEquals(80, point.getRequest());
        assertEquals(80, plug.removeFromBuffer(1000));
        plug.unlimited = true;
        assertEquals(340, plug.removeFromBuffer(Long.MAX_VALUE));
    }

    @Test
    public void nativeNetworkCycleUsesTheBufferAndBatchEditedLimit() {
        Bootstrap.register();
        var specs = new HatchRegistry();
        new FluxNetworksCompatPlugin().registerHatches(specs);
        var point = new FluxHatchTile.Input(specs.getById("flux_input_hatch"));
        var plug = new FluxHatchTile.Output(specs.getById("flux_output_hatch"));
        var network = new FluxNetworkServer();
        network.setSetting(sonar.fluxnetworks.api.network.NetworkSettings.NETWORK_ID, 7);
        point.connect(network);
        plug.connect(network);
        TileFluxCore input = point.flux().port(), output = plug.flux().port();
        assertTrue(input.isActive());
        assertTrue(output.isActive());
        network.getConnections(FluxLogicType.ANY).add(input);
        network.getConnections(FluxLogicType.ANY).add(output);
        network.getConnections(FluxLogicType.POINT).add(input);
        network.getConnections(FluxLogicType.PLUG).add(output);
        input.customName = "Test";
        input.priority = 42;
        input.disableLimit = false;
        input.limit = 120;
        input.sendPackets();
        assertEquals("Test", point.getCustomName());
        assertEquals(42, point.getLogicPriority());
        assertEquals(120, input.getTransferHandler().getRequest());
        point.flux().buffer.resize(120);
        var buffers = new ArrayList<IEnergyStorage>();
        plug.collectResourceHandlers(BuiltinResources.ENERGY, buffers);
        buffers.get(0).receiveEnergy(250, false);
        network.onEndServerTick();
        assertEquals(120, point.getTransferBuffer());
        assertEquals(130, plug.getTransferBuffer());
        assertEquals(-120, point.getTransferChange());
        assertEquals(120, plug.getTransferChange());
        var restored = new FluxHatchTile.Input(point.spec());
        restored.readFromNBT(point.writeToNBT(new NBTTagCompound()));
        assertEquals(120, restored.getLogicLimit());
        assertEquals("Test", restored.getCustomName());
        assertEquals(7, restored.getNetworkID());
        input.disconnect(network);
        assertFalse(point.isActive());
        assertEquals(-1, point.getNetworkID());
    }
}
