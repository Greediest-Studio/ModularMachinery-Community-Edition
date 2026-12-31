package com.shiver.mmceu.compat.magic.thaumcraft;

import com.shiver.mmceu.api.hatch.*;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.compat.magic.MagicPlugin;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.SoundEvents;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.registry.GameRegistry;
import thaumcraft.api.aspects.*;
import thaumcraft.api.aura.AuraHelper;
import thaumcraft.api.items.ItemsTC;
import thaumcraft.common.items.consumables.ItemPhial;
import thaumcraft.common.lib.SoundsTC;

public final class ThaumcraftPlugin extends MagicPlugin {
    public ThaumcraftPlugin() {
        super("thaumcraft");
    }

    public static int defaultCapacity() {
        return Math.max(1, MMCEUConfig.current.hatches.aspectCapacity);
    }

    @Override
    public void registerTiles(HatchRegistry hatches) {
        registerTiles();
    }

    @Override
    public void registerClient() {
        ClientHooks.register();
    }

    private static final class ClientHooks {
        static void register() {
            net.minecraftforge.fml.client.registry.ClientRegistry.bindTileEntitySpecialRenderer(
                    TileAspectHatch.class, new com.shiver.mmceu.client.renderer.magic.TileAspectProviderRenderer());
        }
    }

    public static void registerTiles() {
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "aspect_input"), TileAspectHatch::new);
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "aspect_output"), TileAspectHatch::new);
        GameRegistry.registerTileEntity(TileAspectHatch.class, new ResourceLocation("mmceu", "aspect_hatch"));
    }

    @Override
    public void registerResources(ResourceTypeRegistry types) {
        AspectResourceType type = AspectResourceType.INSTANCE;
        if (types.ordinalOf(type) < 0) {
            types.register(type);
        } else if (types.getById(type.id()) != type) {
            throw new IllegalStateException("Conflicting aspect resource");
        }
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        AspectResourceType type = AspectResourceType.INSTANCE;
        StorageBehavior.NbtCodec<AspectList> codec = new StorageBehavior.NbtCodec<AspectList>() {
            public void write(AspectList list, NBTTagCompound tag) {
                list.writeToNBT(tag);
            }

            public void read(AspectList list, NBTTagCompound tag) {
                list.readFromNBT(tag);
            }
        };
        int capacity = defaultCapacity();
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            HatchSpec.Builder builder = HatchSpec.builder(role == HatchRole.INPUT ? "aspect_input" : "aspect_output")
                    .role(role)
                    .model(role == HatchRole.INPUT ? "blockaspectproviderinput" : "blockaspectprovideroutput")
                    .translucent(true)
                    .resource(type)
                    .behavior(StorageBehaviors.custom(type, () -> new Tank(capacity), codec))
                    .behavior(Transport::new)
                    .guiSchema(HatchGuiSchema.singleBarWithHeader());
            if (role == HatchRole.INPUT) {
                com.shiver.mmceu.hatch.behavior.GroupInputBehavior.addTo(builder);
            }
            registry.register(builder.build());
        }
    }

    @Override
    public void init() {
        if (net.minecraft.launchwrapper.Launch.classLoader != null) {
            MinecraftForge.EVENT_BUS.register(ThaumcraftPlugin.class);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void interact(PlayerInteractEvent.RightClickBlock event) {
        EntityPlayer player = event.getEntityPlayer();
        World world = event.getWorld();
        BlockPos pos = event.getPos();
        EnumFacing face = event.getFace();
        ItemStack held = event.getItemStack();
        if (player.isSpectator() || !(world.getTileEntity(pos) instanceof TileAspectHatch hatch)) {
            return;
        }
        SoundEvent sound;
        if (held.getItem() instanceof com.shiver.mmceu.core.item.ItemConstructTool) return;
        if (!hatch.isBlocked() && held.getItem() == ItemsTC.jarBrace) {
            if (!world.isRemote) {
                hatch.attachBrace();
                held.shrink(1);
            }
            sound = SoundsTC.key;
        } else if (player.isSneaking() && hatch.isLabelFace(face)) {
            if (!world.isRemote) {
                hatch.setLabel(null, face);
                Block.spawnAsEntity(world, pos, new ItemStack(ItemsTC.label));
            }
            sound = SoundsTC.page;
        } else if (held.getItem() instanceof ItemPhial phial) {
            ItemStack result = exchangePhial(hatch, phial.getAspects(held), world.isRemote);
            if (result.isEmpty()) {
                return;
            }
            if (!world.isRemote) {
                held.shrink(1);
                if (!player.inventory.addItemStackToInventory(result)) {
                    player.dropItem(result, false);
                }
                player.inventoryContainer.detectAndSendChanges();
            }
            sound = SoundEvents.ITEM_BOTTLE_FILL;
        } else if (held.getItem() == ItemsTC.label
                && !hatch.hasLabel()
                && face != null
                && face.getAxis().isHorizontal()) {
            AspectList contents = ((IEssentiaContainerItem) held.getItem()).getAspects(held);
            Aspect aspect =
                    contents == null || contents.size() == 0 ? hatch.getEssentiaType(null) : contents.getAspects()[0];
            if (aspect == null) {
                return;
            }
            if (!world.isRemote) {
                hatch.setLabel(aspect, face);
                held.shrink(1);
            }
            sound = SoundsTC.jar;
        } else if (player.isSneaking() && held.isEmpty() && !hatch.hasLabel()) {
            int total = hatch.aspectList().visSize();
            if (total <= 0) {
                return;
            }
            if (!world.isRemote) {
                hatch.setAspects(null);
                AuraHelper.polluteAura(world, pos, total, true);
            }
            sound = SoundsTC.jar;
        } else {
            return;
        }
        if (!world.isRemote) {
            world.playSound(null, pos, sound, SoundCategory.BLOCKS, 0.5F, 1.0F);
        }
        event.setCancellationResult(EnumActionResult.SUCCESS);
        event.setCanceled(true);
    }

    public static ItemStack exchangePhial(TileAspectHatch hatch, AspectList contents, boolean simulate) {
        if (contents == null || contents.size() == 0) {
            Aspect aspect = hatch.getEssentiaType(null);
            if (!hatch.doesContainerContainAmount(aspect, 10)) {
                return ItemStack.EMPTY;
            }
            ItemStack filled = ItemPhial.makeFilledPhial(aspect);
            // Manual bottling is allowed on both roles, unlike automated extraction.
            if (!simulate) {
                hatch.aspectList().reduce(aspect, 10);
            }
            return filled;
        }
        if (contents.size() != 1 || hatch.room() < 10) {
            return ItemStack.EMPTY;
        }
        Aspect aspect = contents.getAspects()[0];
        if (!hatch.doesContainerAccept(aspect) || contents.getAmount(aspect) != 10) {
            return ItemStack.EMPTY;
        }
        if (!simulate) {
            hatch.addEssentia(aspect, 10, null);
        }
        return new ItemStack(ItemsTC.phial, 1, 0);
    }

    private static final class Tank extends AspectList implements ChangeSource, ResourceHandler, ResourceHandler.Gauge {
        // AspectList exposes its map directly. Bulk replacement, NBT loads and transaction
        // rollback can all bypass add/reduce. Compare the actual contents when polled.
        private final java.util.Map<Aspect, Integer> observed = new java.util.HashMap<>();
        private long revision;
        private final int capacity;
        private transient Runnable listener;

        Tank(int capacity) {
            this.capacity = Math.max(1, capacity);
        }

        @Override
        public long getRevision() {
            if (!observed.equals(aspects)) {
                observed.clear();
                observed.putAll(aspects);
                revision++;
            }
            return revision;
        }

        @Override
        public void setChangeListener(Runnable sink) {
            listener = sink;
        }

        public long amount() {
            return visSize();
        }

        public long capacity() {
            return capacity;
        }

        public String unit() {
            return "aspect";
        }

        @Override
        public AspectList add(Aspect a, int n) {
            super.add(a, n);
            if (listener != null && n != 0) {
                listener.run();
            }
            return this;
        }

        @Override
        public boolean reduce(Aspect a, int n) {
            boolean ok = super.reduce(a, n);
            if (ok && getAmount(a) == 0) {
                aspects.remove(a);
            }
            if (ok && n != 0 && listener != null) {
                listener.run();
            }
            return ok;
        }
    }

    private static final class Transport implements HatchBehavior {
        @Override
        public boolean requiresTick() {
            return true;
        }

        @Override
        public void onTick(HatchContext ctx) {
            if (ctx.world() == null || ctx.world().isRemote || !(ctx instanceof TileAspectHatch hatch)) {
                return;
            }
            boolean input = ctx.ioRole() == HatchRole.INPUT;
            AspectList tank = hatch.aspectList();
            if (input ? hatch.room() == 0 : tank.size() == 0) {
                return;
            }
            for (EnumFacing side : EnumFacing.VALUES) {
                EnumFacing face = side.getOpposite();
                if (!(ctx.neighbor(side) instanceof IEssentiaTransport pipe) || !pipe.isConnectable(face)) {
                    continue;
                }
                if (input) {
                    int suction = hatch.getSuctionAmount(side);
                    if (!pipe.canOutputTo(face)
                            || pipe.getSuctionAmount(face) >= suction
                            || suction < pipe.getMinimumSuction()
                            || pipe.getEssentiaAmount(face) <= 0) {
                        continue;
                    }
                    Aspect aspect = hatch.getSuctionType(side);
                    if (aspect == null) {
                        aspect = pipe.getEssentiaType(face);
                    }
                    if (hatch.doesContainerAccept(aspect) && pipe.takeEssentia(aspect, 1, face) == 1) {
                        tank.add(aspect, 1);
                        if (hatch.room() == 0) {
                            return;
                        }
                    }
                } else if (pipe.canInputFrom(face) && pipe.getSuctionAmount(face) > hatch.getSuctionAmount(side)) {
                    Aspect requested = pipe.getSuctionType(face);
                    Aspect aspect = requested == null ? hatch.getSuctionType(side) : requested;
                    if ((!hatch.hasLabel() || aspect == hatch.getSuctionType(side))
                            && hatch.containerContains(aspect) > 0
                            && pipe.addEssentia(aspect, 1, face) == 1) {
                        tank.reduce(aspect, 1);
                        if (tank.size() == 0) {
                            return;
                        }
                    }
                }
            }
        }
    }
}
