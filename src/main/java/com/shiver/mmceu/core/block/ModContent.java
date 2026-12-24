package com.shiver.mmceu.core.block;

import com.shiver.mmceu.core.MMCEUCreativeTab;
import com.shiver.mmceu.core.item.*;
import com.shiver.mmceu.hatch.*;
import com.shiver.mmceu.machine.BlockController;
import net.minecraft.block.Block;
import net.minecraft.item.*;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.registry.GameRegistry;
import java.util.ArrayList;
import java.util.List;

/** Forge block and item registration after the hatch catalog has been assembled. */
public final class ModContent {
    public static final MMCEUCreativeTab TAB = new MMCEUCreativeTab();
    public static final BlockCasing CASING = new BlockCasing();
    public static final BlockController CONTROLLER = new BlockController();
    public static final List<BlockHatch> HATCHES = new ArrayList<>();
    public static final Item[] TOOLS = {new ItemBlueprint(), new ItemConstructTool(), new ItemMachineProjector()};

    public static Item blueprint() { return Item.REGISTRY.getObject(new ResourceLocation("mmceu", "itemblueprint")); }

    @SubscribeEvent public void registerBlocks(RegistryEvent.Register<Block> event) {
        event.getRegistry().registerAll(CASING.setCreativeTab(TAB), CONTROLLER.setCreativeTab(TAB));
        if (net.minecraftforge.fml.common.Loader.isModLoaded("appliedenergistics2"))
            com.shiver.mmceu.compat.ae2.AE2CompatPlugin.registerTile();
        HatchRegistry.GLOBAL.all().forEach(spec -> {
            BlockHatch block = new BlockHatch(spec);
            HATCHES.add(block);
            event.getRegistry().register(block.setCreativeTab(TAB));
        });
        GameRegistry.registerTileEntity(TileHatchStatic.class, new ResourceLocation("mmceu", "hatch_static"));
        GameRegistry.registerTileEntity(TileHatchTickable.class, new ResourceLocation("mmceu", "hatch_tickable"));
    }

    @SubscribeEvent public void registerItems(RegistryEvent.Register<Item> event) {
        event.getRegistry().register(new ItemBlock(CASING) {
            @Override public int getMetadata(int damage) { return damage; }
            @Override public String getTranslationKey(ItemStack stack) {
                return super.getTranslationKey() + "." + CASING.getStateFromMeta(stack.getMetadata())
                        .getValue(BlockCasing.CASING).getName();
            }
        }.setHasSubtypes(true).setRegistryName(CASING.getRegistryName()));
        event.getRegistry().register(new ItemBlock(CONTROLLER).setRegistryName(CONTROLLER.getRegistryName()));
        for (BlockHatch block : HATCHES) event.getRegistry().register(new ItemBlock(block).setRegistryName(block.getRegistryName()));
        for (Item item : TOOLS) event.getRegistry().register(item.setCreativeTab(TAB));
    }
}
