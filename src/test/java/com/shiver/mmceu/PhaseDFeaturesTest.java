package com.shiver.mmceu;

import WayofTime.bloodmagic.orb.BloodOrb;
import WayofTime.bloodmagic.orb.IBloodOrb;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.client.gui.HatchContainer;
import com.shiver.mmceu.compat.CompatPluginManager;
import com.shiver.mmceu.compat.ae2.*;
import com.shiver.mmceu.compat.magic.*;
import com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin;
import com.shiver.mmceu.compat.rf.RFCompatPlugin;
import com.shiver.mmceu.compat.rf.RFEnergyBridge;
import com.shiver.mmceu.compat.rf.TileRFEnergyHatch;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatchTickable;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import mekanism.api.gas.GasStack;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;
import net.minecraftforge.items.IItemHandler;
import org.junit.BeforeClass;
import org.junit.Test;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;
import vazkii.botania.api.mana.spark.ISparkAttachable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class PhaseDFeaturesTest {
    @BeforeClass public static void init() { Bootstrap.register(); }

    private static HatchRegistry ae2AndMekHatches() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        MekanismCompatPlugin mek = new MekanismCompatPlugin();
        mek.registerResources(types);
        mek.registerHatches(hatches);
        AE2CompatPlugin ae2 = new AE2CompatPlugin();
        ae2.registerResources(types);
        ae2.registerHatches(hatches);
        return hatches;
    }

    @Test
    public void d1MeOutputStackSizeAndPacketRoundTripWork() {
        HatchRegistry hatches = ae2AndMekHatches();
        HatchSpec outSpec = hatches.getById("mmceu:me_item_output");
        MEHatchTile outTile = new MEHatchTile(outSpec);
        MEHatchTransferBehavior transfer = outTile.behavior(MEHatchTransferBehavior.class);
        FlatItemStorage store = outTile.findStorageHandler(FlatItemStorage.class);

        assertEquals(Integer.MAX_VALUE, transfer.outputMaxStackSize());
        transfer.setOutputMaxStackSize(128);
        assertEquals(128, transfer.outputMaxStackSize());
        assertEquals(128, store.getSlotLimit(0));

        // Insert 200 items into slot 0 -> capped at 128, 72 returned
        ItemStack rem = store.insertItem(0, new ItemStack(Items.IRON_INGOT, 200), false);
        assertEquals(128, store.getSlotDirect(0).getCount());
        assertEquals(72, rem.getCount());

        // Syncs into HatchContainer status NBT and persists across Tile NBT save/load
        HatchContainer hc = new HatchContainer(outTile, new InventoryPlayer(null));
        assertEquals(128, hc.syncedData().getInteger("MEOutputStackSize"));

        NBTTagCompound saved = outTile.writeToNBT(new NBTTagCompound());
        MEHatchTile restored = new MEHatchTile(outSpec);
        restored.readFromNBT(saved);
        assertEquals(128, restored.behavior(MEHatchTransferBehavior.class).outputMaxStackSize());
        assertEquals(128, restored.findStorageHandler(FlatItemStorage.class).getSlotLimit(0));

        // Packet wire round-trip
        PktMEStackSize pkt = new PktMEStackSize(new BlockPos(10, 64, -5), 512);
        ByteBuf buf = Unpooled.buffer();
        pkt.toBytes(buf);
        PktMEStackSize decoded = new PktMEStackSize();
        decoded.fromBytes(buf);
        assertEquals(0, buf.readableBytes());

        // Lowering maxStackSize below an already-buffered stack must NOT crash partial ME export
        transfer.setOutputMaxStackSize(16);
        assertEquals(128, store.getSlotDirect(0).getCount());
        MEGridNodeBehavior node = outTile.behavior(MEGridNodeBehavior.class);
        node.connect(new MEGridBridge() {
            @Override public boolean powered() { return true; }
            @Override public boolean hasChannels() { return true; }
            @Override public void notifyPatternsChanged() {}
        }, new MENetworkTransferEndpoint() {
            @Override public ItemStack pullItem(ItemStack req) { return ItemStack.EMPTY; }
            @Override public int pushItem(ItemStack stack) { return Math.min(10, stack.getCount()); }
            @Override public FluidStack pullFluid(FluidStack req) { return null; }
            @Override public int pushFluid(FluidStack stack) { return 0; }
        });
        transfer.onTick(outTile);
        assertEquals("Partial push should cleanly leave 118 items without throwing Slot limit exceeded",
                118, store.getSlotDirect(0).getCount());
    }

    @Test
    public void d1PatternProviderPersistentTwoSlotSingleInvWorks() throws Exception {
        // Verify PatternProviderTile extends passive TileHatchStatic (matching me_pattern_provider tick policy)
        // and overrides extraGuiItemHandler() for the 2 persistent single-inv slots.
        assertTrue(com.shiver.mmceu.hatch.TileHatchStatic.class.isAssignableFrom(PatternProviderTile.class));
        assertEquals(PatternProviderTile.class, PatternProviderTile.class.getMethod("extraGuiItemHandler").getDeclaringClass());

        HatchRegistry hatches = ae2AndMekHatches();
        HatchSpec spec = hatches.getById("mmceu:me_pattern_provider");
        FlatItemStorage fakePatterns = new FlatItemStorage(36, 1);
        com.shiver.mmceu.hatch.TileHatchStatic tile = new com.shiver.mmceu.hatch.TileHatchStatic(spec) {
            @Override public net.minecraftforge.items.IItemHandlerModifiable guiItemHandler() { return fakePatterns; }
            @Override public net.minecraftforge.items.IItemHandlerModifiable extraGuiItemHandler() {
                return behavior(MEPatternProviderBehavior.class).table().singleItems();
            }
        };
        MEPatternProviderBehavior provider = tile.behavior(MEPatternProviderBehavior.class);
        MEGridNodeBehavior node = tile.behavior(MEGridNodeBehavior.class);

        // Place a catalyst in persistent single-inv slot 0 and a normal item in sharedItems
        FlatItemStorage single = provider.table().singleItems();
        assertEquals(2, single.getSlots());
        single.setStackInSlot(0, new ItemStack(Items.DIAMOND, 1));
        provider.table().sharedItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 4));

        // Machine collects unified shared+single ITEM handler exposing both sharedItems (0..35) and singleItems (36..37)
        List<IItemHandler> handlers = new ArrayList<>();
        tile.collectResourceHandlers(BuiltinResources.ITEM, handlers);
        assertEquals(1, handlers.size());
        assertEquals(38, handlers.get(0).getSlots());
        assertEquals(Items.IRON_INGOT, handlers.get(0).getStackInSlot(0).getItem());
        assertEquals(Items.DIAMOND, handlers.get(0).getStackInSlot(36).getItem());

        // Flushing residuals to ME network clears sharedItems but NEVER clears singleItems
        List<ItemStack> pushedToMe = new ArrayList<>();
        node.connect(new MEGridBridge() {
            @Override public boolean powered() { return true; }
            @Override public boolean hasChannels() { return true; }
            @Override public void notifyPatternsChanged() {}
        }, new MENetworkTransferEndpoint() {
            @Override public ItemStack pullItem(ItemStack req) { return ItemStack.EMPTY; }
            @Override public int pushItem(ItemStack stack) { pushedToMe.add(stack.copy()); return stack.getCount(); }
            @Override public FluidStack pullFluid(FluidStack req) { return null; }
            @Override public int pushFluid(FluidStack stack) { return stack.amount; }
        });
        assertTrue(provider.flushResidualsToNetwork());
        assertTrue("Shared buffer should be emptied on return", provider.table().sharedItems().getSlotDirect(0).isEmpty());
        assertEquals("Single inv slot 0 must survive Return Items", Items.DIAMOND, single.getSlotDirect(0).getItem());

        // HatchContainer exposes 36 pattern slots + 2 persistent single-inv slots = 38 total
        // Verify shift-click merges stackable items into single-inv slots without voiding!
        FlatItemStorage rejectingPatterns = new FlatItemStorage(36, 1, stack -> false);
        com.shiver.mmceu.hatch.TileHatchStatic mergeTile = new com.shiver.mmceu.hatch.TileHatchStatic(spec) {
            @Override public net.minecraftforge.items.IItemHandlerModifiable guiItemHandler() { return rejectingPatterns; }
            @Override public net.minecraftforge.items.IItemHandlerModifiable extraGuiItemHandler() {
                return behavior(MEPatternProviderBehavior.class).table().singleItems();
            }
        };
        FlatItemStorage mergeSingle = mergeTile.behavior(MEPatternProviderBehavior.class).table().singleItems();
        mergeSingle.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 16));
        InventoryPlayer inv = new InventoryPlayer(null);
        inv.mainInventory.set(9, new ItemStack(Items.IRON_INGOT, 16));
        HatchContainer hc = new HatchContainer(mergeTile, inv);
        assertEquals(38, hc.hatchItemSlots());
        hc.transferStackInSlot(null, 38); // player slot 9 -> merges into single-inv slot 36!
        assertEquals("Shift-click must write merged count back to FlatItemStorage (16 + 16 = 32)",
                32, mergeSingle.getSlotDirect(0).getCount());
        assertTrue("Player inventory slot should be emptied after full merge", inv.mainInventory.get(9).isEmpty());

        // Verify AE2MemoryCardHandler runs at HIGH priority so it intercepts before PanelContainer.open
        net.minecraftforge.fml.common.eventhandler.SubscribeEvent ann = AE2MemoryCardHandler.class
                .getMethod("onRightClick", net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickBlock.class)
                .getAnnotation(net.minecraftforge.fml.common.eventhandler.SubscribeEvent.class);
        assertNotNull(ann);
        assertEquals(net.minecraftforge.fml.common.eventhandler.EventPriority.HIGH, ann.priority());

        // NBT round-trip preserves singleItems
        NBTTagCompound tag = tile.writeToNBT(new NBTTagCompound());
        com.shiver.mmceu.hatch.TileHatchStatic loaded = new com.shiver.mmceu.hatch.TileHatchStatic(spec);
        loaded.readFromNBT(tag);
        assertEquals(Items.DIAMOND, loaded.behavior(MEPatternProviderBehavior.class).table().singleItems().getSlotDirect(0).getItem());
    }

    @Test
    public void d1MemoryCardSettingsTransferCopiesAndRejectsMismatches() {
        HatchRegistry hatches = ae2AndMekHatches();

        // Item input copy/paste
        MEHatchTile itemSrc = new MEHatchTile(hatches.getById("mmceu:me_item_input"));
        MEHatchTile itemDst = new MEHatchTile(hatches.getById("mmceu:me_item_input"));
        itemSrc.setFilter(0, new ItemStack(Items.IRON_INGOT), 64);
        itemSrc.setFilter(3, new ItemStack(Items.GOLD_INGOT), 16);

        SettingsTransfer.SavedSettings itemSaved = SettingsTransfer.copySettings(itemSrc);
        assertNotNull(itemSaved);
        assertTrue(SettingsTransfer.pasteSettings(itemDst, itemSaved.settingsName, itemSaved.data));
        assertEquals(64, itemDst.filterLimit(0, new ItemStack(Items.IRON_INGOT)));
        assertEquals(16, itemDst.filterLimit(3, new ItemStack(Items.GOLD_INGOT)));

        // Item output also copies OutputMaxStackSize
        MEHatchTile outSrc = new MEHatchTile(hatches.getById("mmceu:me_item_output"));
        MEHatchTile outDst = new MEHatchTile(hatches.getById("mmceu:me_item_output"));
        outSrc.behavior(MEHatchTransferBehavior.class).setOutputMaxStackSize(256);
        SettingsTransfer.SavedSettings outSaved = SettingsTransfer.copySettings(outSrc);
        assertTrue(SettingsTransfer.pasteSettings(outDst, outSaved.settingsName, outSaved.data));
        assertEquals(256, outDst.behavior(MEHatchTransferBehavior.class).outputMaxStackSize());

        // Fluid input copy/paste and cross-type mismatch rejection
        MEHatchTile fluidSrc = new MEHatchTile(hatches.getById("mmceu:me_fluid_input"));
        MEHatchTile fluidDst = new MEHatchTile(hatches.getById("mmceu:me_fluid_input"));
        assertFalse("Item settings must be rejected by fluid bus",
                SettingsTransfer.pasteSettings(fluidDst, itemSaved.settingsName, itemSaved.data));
        fluidSrc.behavior(MEHatchTransferBehavior.class).setFluidFilter(1, new FluidStack(FluidRegistry.WATER, 4000));
        SettingsTransfer.SavedSettings fluidSaved = SettingsTransfer.copySettings(fluidSrc);
        assertTrue(SettingsTransfer.pasteSettings(fluidDst, fluidSaved.settingsName, fluidSaved.data));
        assertNotNull(fluidDst.behavior(MEHatchTransferBehavior.class).fluidFilters().getTankDirect(1));
        assertEquals(4000, fluidDst.behavior(MEHatchTransferBehavior.class).fluidFilters().getTankDirect(1).amount);

        // Gas input copy/paste
        Gas testGas = GasRegistry.getGas("hydrogen");
        if (testGas == null) {
            testGas = new Gas("mmceu_test_gas", 0xAABBCC);
            GasRegistry.register(testGas);
        }
        TileHatchTickable gasSrc = new TileHatchTickable(hatches.getById("mmceu:me_gas_input"));
        TileHatchTickable gasDst = new TileHatchTickable(hatches.getById("mmceu:me_gas_input"));
        gasSrc.behavior(MEGasTransferBehavior.class).setGasFilter(2, new GasStack(testGas, 2500));
        SettingsTransfer.SavedSettings gasSaved = SettingsTransfer.copySettings(gasSrc);
        assertTrue(SettingsTransfer.pasteSettings(gasDst, gasSaved.settingsName, gasSaved.data));
        GasStack copiedGas = gasDst.behavior(MEGasTransferBehavior.class).getGasFilter(2);
        assertNotNull(copiedGas);
        assertEquals(testGas, copiedGas.getGas());
        assertEquals(2500, copiedGas.amount);
    }

    private static final class DummyBloodOrbItem extends Item implements IBloodOrb {
        @Override public BloodOrb getOrb(ItemStack stack) { return null; }
    }

    @Test
    public void d2MagicHatchesSupportBotaniaSparksBloodOrbFilterAndRendererAccessors() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        HatchRegistry hatches = new HatchRegistry();

        BotaniaPlugin botania = new BotaniaPlugin();
        botania.registerResources(types);
        botania.registerHatches(hatches);
        BloodMagicPlugin bm = new BloodMagicPlugin();
        bm.registerResources(types);
        bm.registerHatches(hatches);
        ThaumcraftPlugin tc = new ThaumcraftPlugin();
        tc.registerResources(types);
        tc.registerHatches(hatches);

        // Botania ISparkAttachable on Mana Input & Output
        TileManaHatch manaIn = new TileManaHatch(hatches.getById("mmceu:mana_input"));
        assertTrue(manaIn instanceof ISparkAttachable);
        assertTrue(manaIn.canAttachSpark(ItemStack.EMPTY));
        assertTrue(manaIn.canRecieveManaFromBursts());
        assertFalse(manaIn.areIncomingTranfersDone());
        assertEquals(1_000_000, manaIn.getAvailableSpaceForMana());
        manaIn.recieveMana(25000);
        assertEquals(25000, manaIn.getCurrentMana());
        assertEquals(975_000, manaIn.getAvailableSpaceForMana());

        TileManaHatch manaOut = new TileManaHatch(hatches.getById("mmceu:mana_output"));
        assertEquals(0, manaOut.getAvailableSpaceForMana());
        assertFalse(manaOut.canRecieveManaFromBursts());
        assertTrue(manaOut.areIncomingTranfersDone());

        // Blood Magic IBloodOrb filter on Life Essence Hatch + TileLifeEssenceHatch orbStack accessor
        TileLifeEssenceHatch life = new TileLifeEssenceHatch(hatches.getById("mmceu:life_essence_input"));
        IItemHandler orbInv = life.guiItemHandler();
        ItemStack iron = new ItemStack(Items.IRON_INGOT);
        assertFalse("Non-orb item must be rejected by isItemValid", orbInv.isItemValid(0, iron));
        assertEquals(1, orbInv.insertItem(0, iron, false).getCount());
        assertTrue(life.orbStack().isEmpty());

        ItemStack orb = new ItemStack(new DummyBloodOrbItem());
        assertTrue("IBloodOrb must be accepted by isItemValid", orbInv.isItemValid(0, orb));
        assertTrue(orbInv.insertItem(0, orb, false).isEmpty());
        assertEquals(orb.getItem(), life.orbStack().getItem());

        // Thaumcraft TileAspectHatch aspectList accessor
        TileAspectHatch aspectHatch = new TileAspectHatch(hatches.getById("mmceu:aspect_input"));
        AspectList list = aspectHatch.aspectList();
        assertNotNull(list);
        list.add(Aspect.FIRE, 12);
        assertEquals(12, aspectHatch.aspectList().getAmount(Aspect.FIRE));
    }

    @Test
    public void d3RedstoneFluxBridgeClamps64BitAndNotifiesRevisionBus() {
        // Lazy loading via CompatPluginManager
        CompatPluginManager manager = new CompatPluginManager("redstoneflux"::equals).registerDefaults();
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        manager.load(types, hatches);
        assertTrue(manager.failures().toString(), manager.failures().isEmpty());
        assertTrue(manager.active().get("redstoneflux") instanceof RFCompatPlugin);

        // 64-bit storage > Integer.MAX_VALUE clamps safely to Integer.MAX_VALUE on RF interface
        LongEnergyStorage huge = new LongEnergyStorage(5_000_000_000L, 1_000_000_000L, 1_000_000_000L);
        RFEnergyBridge hugeBridge = new RFEnergyBridge(huge, () -> HatchRole.HYBRID);
        assertEquals(Integer.MAX_VALUE, hugeBridge.getMaxEnergyStored(EnumFacing.UP));
        assertEquals(1_000_000_000, hugeBridge.receiveEnergy(EnumFacing.UP, Integer.MAX_VALUE, false));
        assertEquals(1_000_000_000L, huge.getEnergyLong());
        assertEquals(1_000_000_000, hugeBridge.getEnergyStored(EnumFacing.UP));

        // TileRFEnergyHatch direction gating + RevisionBus notifications only on real transfers
        TileRFEnergyHatch rfIn = new TileRFEnergyHatch(hatches.getById("mmceu:energy_input_ultimate"));
        AtomicInteger revisions = new AtomicInteger();
        rfIn.subscribe((rev, mask) -> revisions.incrementAndGet());
        assertTrue(rfIn.canConnectEnergy(EnumFacing.NORTH));
        assertEquals(0, rfIn.extractEnergy(EnumFacing.NORTH, 1000, false));
        assertEquals(0, revisions.get());

        // Simulate receive must NOT fire RevisionBus
        int sim = rfIn.receiveEnergy(EnumFacing.NORTH, 5000, true);
        assertEquals(5000, sim);
        assertEquals(0, rfIn.getEnergyStored(EnumFacing.NORTH));
        assertEquals(0, revisions.get());

        // Real receive fires RevisionBus
        int real = rfIn.receiveEnergy(EnumFacing.NORTH, 5000, false);
        assertEquals(5000, real);
        assertEquals(5000, rfIn.getEnergyStored(EnumFacing.NORTH));
        assertEquals(1, revisions.get());

        // Output hatch rejects RF receive and allows RF extract
        com.shiver.mmceu.compat.rf.TileRFEnergyHatchTickable rfOut =
                new com.shiver.mmceu.compat.rf.TileRFEnergyHatchTickable(hatches.getById("mmceu:energy_output_ultimate"));
        rfOut.findStorageHandler(LongEnergyStorage.class).setEnergyLong(10000);
        AtomicInteger outRevs = new AtomicInteger();
        rfOut.subscribe((rev, mask) -> outRevs.incrementAndGet());
        assertEquals(0, rfOut.receiveEnergy(EnumFacing.SOUTH, 1000, false));
        assertEquals(0, outRevs.get());
        assertEquals(3000, rfOut.extractEnergy(EnumFacing.SOUTH, 3000, false));
        assertEquals(7000, rfOut.getEnergyStored(EnumFacing.SOUTH));
        assertEquals(1, outRevs.get());
    }
}
