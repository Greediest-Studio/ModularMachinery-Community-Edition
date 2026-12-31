package com.shiver.mmceu.recipe;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.compat.ae2.AE2CompatPlugin;
import com.shiver.mmceu.compat.ae2.pattern.MEPatternProviderBehavior;
import com.shiver.mmceu.compat.ae2.pattern.PatternBlockingStateMachine;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.junit.Test;

public class PatternInventoryTest {
    @Test
    public void addingAndRemovingSlotsPreservesUnchangedScopesAndDetectsNewHandlerTypes() {
        Bootstrap.register();
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            var hatches = new HatchRegistry();
            new AE2CompatPlugin(true).registerHatches(hatches);
            var hatch = new TileHatchStatic(hatches.getById("mmceu:me_pattern_provider"));
            var provider = hatch.behavior(MEPatternProviderBehavior.class);
            assertTrue(provider.setMode(PatternBlockingStateMachine.Mode.ISOLATED));
            var table = provider.table();
            var layout = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .build();
            var def = new MachineDefinition(f.definition.meta, layout, f.definition.behavior, f.definition.visual);
            var tile = new TileController(def, EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            StructureAccess world = new StructureAccess() {
                public boolean isChunkLoaded(int x, int z) {
                    return true;
                }

                public IBlockState getBlockState(int x, int y, int z) {
                    return Blocks.STONE.getDefaultState();
                }

                public NBTTagCompound getTileNbt(int x, int y, int z) {
                    return null;
                }

                public Object getTileEntity(int x, int y, int z) {
                    return hatch;
                }
            };
            tile.attach(f.scheduler, f.index, world);
            while (f.index.pendingCount() > 0) f.validator.tick(world);
            long route = tile.hatches().routingVersion();
            var inventory = RecipeInventory.from(f.types, tile.hatches());
            var shared = inventory.scopes[0];
            int items = f.types.ordinalOf(BuiltinResources.ITEM);
            int fluids = f.types.ordinalOf(BuiltinResources.FLUID);
            long v = inventory.revision();
            table.pushItem(0, new ItemStack(Items.APPLE));
            assertTrue(inventory.refresh() > v);
            assertEquals(1, inventory.scopes.length);
            var combined = inventory.scopes[0];
            var first = inventory.localScope(0);
            var frozen = inventory.snapshot();
            long layoutVersion = tile.hatches().isolatedVersion();
            long revision = inventory.revision();
            hatch.resetCoalescingWindow();
            hatch.notifyContentChanged(com.shiver.mmceu.api.hatch.ResourceMask.CONTROL);
            assertEquals(layoutVersion, tile.hatches().isolatedVersion());
            assertEquals(revision, inventory.refresh());
            table.pushItem(1, new ItemStack(Items.DIAMOND));
            inventory.refresh();
            assertEquals(2, inventory.scopes.length);
            assertSame(first, inventory.localScope(0));
            assertSame(combined, inventory.scopes[0]);
            assertSame(frozen[0][items], inventory.snapshot()[0][items]);
            assertTrue(inventory.scopes[1].balances[fluids].isEmpty());

            layoutVersion = tile.hatches().isolatedVersion();
            table.pushFluid(1, new FluidStack(FluidRegistry.WATER, 25));
            assertTrue(tile.hatches().isolatedVersion() > layoutVersion);
            inventory.refresh();
            assertFalse(inventory.scopes[1].balances[fluids].isEmpty());
            table.get(1).itemStorage().extractItem(0, 1, false);
            table.get(1).fluidStorage().drain(25, true);
            inventory.refresh();
            assertEquals(1, inventory.scopes.length);
            assertSame(frozen[0][items], inventory.snapshot()[0][items]);
            assertSame(combined, inventory.scopes[0]);
            assertSame(first, inventory.localScope(0));
            table.get(0).itemStorage().extractItem(0, 1, false);
            inventory.refresh();
            assertEquals(1, inventory.scopes.length);
            assertSame(shared, inventory.scopes[0]);
            assertEquals(route, tile.hatches().routingVersion());
            tile.detach();
        }
    }
}
