package moze_intel.projecte.integration.ae2;

/** Only resolved inside the AE2FC-loaded branch. */
public final class FluidBridge {
    private FluidBridge() {}
    public static net.minecraft.tileentity.TileEntity createInterface() { return new DualInterface(); }
    public static net.minecraft.item.ItemStack pattern() {
        return com.glodblock.github.loader.ItemAndBlockHolder.PATTERN.stack();
    }
    public static net.minecraft.item.ItemStack ghost(net.minecraft.item.ItemStack container) {
        if (container == null) return null;
        net.minecraft.item.ItemStack one = container.copy();
        one.stackSize = 1;
        net.minecraftforge.fluids.FluidStack fluid = com.glodblock.github.util.Util.getFluidFromItem(one);
        if (fluid == null || fluid.amount <= 0) return null;
        fluid.amount = (int) Math.min(Integer.MAX_VALUE,
                (long) fluid.amount * Math.max(0, TerminalContainer.ghostCount(container)));
        if (fluid.amount <= 0) return null;
        net.minecraft.item.ItemStack drop = com.glodblock.github.common.item.ItemFluidDrop.newStack(fluid);
        if (fluid.tag != null) drop.getTagCompound().setTag("FluidTag", fluid.tag.copy());
        return drop;
    }
    public static boolean isFluid(net.minecraft.item.ItemStack stack) {
        return com.glodblock.github.common.item.ItemFluidDrop.isFluidStack(stack);
    }
    public static net.minecraft.nbt.NBTTagCompound patternTag(net.minecraft.item.ItemStack stack) {
        net.minecraft.nbt.NBTTagCompound tag = new net.minecraft.nbt.NBTTagCompound();
        if (stack != null && TerminalContainer.ghostCount(stack) > 0) {
            net.minecraft.item.ItemStack value = stack.copy();
            value.stackSize = TerminalContainer.ghostCount(stack);
            if (value.hasTagCompound()) {
                net.minecraft.nbt.NBTTagCompound own = (net.minecraft.nbt.NBTTagCompound) value.getTagCompound().copy();
                own.removeTag(TerminalContainer.GHOST_COUNT);
                if (isFluid(value)) own.removeTag("DisplayOnly");
                value.setTagCompound(own.hasNoTags() ? null : own);
            }
            com.glodblock.github.util.Util.writeItemStackToNBT(value, tag);
        }
        return tag;
    }
    /**
     * Uses AE2FC's own codec, including the long Cnt amount consumed by its planner and dual interface.
     *
     * <p>{@code writeToStack()} replaces the whole tag compound (FluidPatternDetails.java:160-172), so everything an AE2
     * pattern carries besides the two lists - {@code crafting}, {@code substitute}, {@code author} - would be thrown
     * away. AE2FC 1.4.120 loses them exactly the same way, which is why this call writes them back once the codec has
     * run: one encoded pattern then means the same thing whether it holds fluid or not, and re-encoding a decoded fluid
     * pattern keeps the two attribute switches the player set (ContainerPatternTerm.java:268-271 is the AE2 shape).
     * None of these three keys is read by AE2FC - its {@code isCraftable()} and {@code canSubstitute()} are constants -
     * so the values only ever matter to this mod's own decoder and to a future AE2FC that starts honouring them.</p>
     *
     * <p>{@code combine} is AE2FC's own pattern flag (ContainerFluidEncodeTerminal:274, one switch that both compresses
     * a NEI transfer and stamps the pattern). It is the same boolean this terminal keeps as
     * {@link TerminalHost#MERGE_TRANSFER}, so one switch drives both halves exactly as it does in the reference mod.</p>
     */
    public static net.minecraft.item.ItemStack encodePattern(net.minecraft.item.ItemStack pattern,
            net.minecraft.nbt.NBTTagList inputs, net.minecraft.nbt.NBTTagList outputs, boolean beSubstitute,
            boolean combine, boolean substitute, boolean crafting, String author) {
        com.glodblock.github.util.FluidPatternDetails details =
                new com.glodblock.github.util.FluidPatternDetails(pattern);
        if (!details.setInputs(patternStacks(inputs)) || !details.setOutputs(patternStacks(outputs))) return null;
        details.setCanBeSubstitute(beSubstitute ? 1 : 0);
        details.setCombine(combine ? 1 : 0);
        net.minecraft.item.ItemStack written = details.writeToStack();
        net.minecraft.nbt.NBTTagCompound tag = written.getTagCompound();
        if (tag != null) {
            tag.setBoolean("crafting", crafting);
            tag.setBoolean("substitute", substitute);
            if (author != null && !author.isEmpty()) tag.setString("author", author);
        }
        return written;
    }

    private static appeng.api.storage.data.IAEItemStack[] patternStacks(net.minecraft.nbt.NBTTagList tags) {
        appeng.api.storage.data.IAEItemStack[] stacks = new appeng.api.storage.data.IAEItemStack[tags.tagCount()];
        for (int i = 0; i < stacks.length; i++) {
            net.minecraft.item.ItemStack stack = appeng.util.Platform.loadItemStackFromNBT(tags.getCompoundTagAt(i));
            if (stack != null && stack.stackSize > 0) stacks[i] = appeng.util.item.AEItemStack.create(stack);
        }
        return stacks;
    }

    public static net.minecraftforge.fluids.FluidStack fluid(net.minecraft.item.ItemStack stack) {
        return com.glodblock.github.common.item.ItemFluidDrop.getFluidStack(stack);
    }

    public static net.minecraft.item.ItemStack readPatternEntry(net.minecraft.nbt.NBTTagCompound tag) {
        appeng.api.storage.data.IAEItemStack stack = appeng.util.item.AEItemStack.loadItemStackFromNBT(tag);
        if (stack == null) return null;
        return TerminalContainer.ghostStack(stack.getItemStack(),
                (int) Math.min(Integer.MAX_VALUE, Math.max(0, stack.getStackSize())));
    }

    public static appeng.util.InventoryAdaptor adaptor(net.minecraft.tileentity.TileEntity tile,
            net.minecraftforge.common.util.ForgeDirection side) {
        return com.glodblock.github.coremod.hooker.CoreModHooks.wrapInventory(tile, side);
    }

    /** True when the tile carries the AE2FC fluid half, i.e. it is an ae2fc dual host (IDualHost). */
    public static boolean isFluidHost(net.minecraft.tileentity.TileEntity tile) {
        return tile instanceof com.glodblock.github.inventory.IDualHost;
    }
    /** Server side half of the dual interface screen pair, or null when the tile is not a dual host. */
    public static appeng.container.AEBaseContainer fluidContainer(net.minecraft.entity.player.EntityPlayer player,
            net.minecraft.tileentity.TileEntity tile) {
        if (!(tile instanceof com.glodblock.github.inventory.IDualHost)) return null;
        return new InterfaceFluidContainer(player.inventory, (com.glodblock.github.inventory.IDualHost) tile);
    }
    /** Client side half of the same pair; ae2fc's screen builds its own container (GuiFluidInterface:43-48). */
    public static Object fluidGui(net.minecraft.world.World world, int x, int y, int z,
            net.minecraft.entity.player.EntityPlayer player) {
        if (world == null || !world.blockExists(x, y, z)) return null;
        net.minecraft.tileentity.TileEntity tile = world.getTileEntity(x, y, z);
        if (!(tile instanceof com.glodblock.github.inventory.IDualHost)) return null;
        return new InterfaceFluidGui(player.inventory, (com.glodblock.github.inventory.IDualHost) tile);
    }
    public static void register() {
        cpw.mods.fml.common.registry.GameRegistry.registerTileEntity(DualInterface.class, "ProjectE.AEDualInterface");
    }

    /**
     * True when this grid has AE2FC's fluid discretizer on it. The discretizer is an item-channel inventory handler that
     * mirrors every stored fluid as its drop item ({@code TileFluidDiscretizer:56-63, 183-208}), so it is the only thing
     * that makes "take this fluid out as a drop" a real extraction - without it the item channel has nothing to hand out.
     * The machine set is asked by class, which is AE2's own index for exactly this question.
     */
    public static boolean hasDiscretizer(appeng.api.networking.IGridNode node) {
        if (node == null || node.getGrid() == null) return false;
        try {
            return !node.getGrid().getMachines(com.glodblock.github.common.tile.TileFluidDiscretizer.class).isEmpty();
        } catch (Throwable ignored) {
            // A grid that cannot answer is treated as "no discretizer": the click then falls back to the container path.
            return false;
        }
    }

    /** The drop form of {@code amount} milli-buckets of a fluid, as the item channel would hand it out. */
    public static appeng.api.storage.data.IAEItemStack drop(appeng.api.storage.data.IAEFluidStack fluid, long amount) {
        if (fluid == null || fluid.getFluidStack() == null || amount <= 0) return null;
        net.minecraftforge.fluids.FluidStack one = fluid.getFluidStack().copy();
        one.amount = (int) Math.min(Integer.MAX_VALUE, amount);
        net.minecraft.item.ItemStack stack =
                com.glodblock.github.common.item.ItemFluidDrop.newStack(one);
        return stack == null ? null : appeng.util.item.AEItemStack.create(stack);
    }
    public static final class DualInterface extends com.glodblock.github.common.tile.TileFluidInterface {
        @Override protected net.minecraft.item.ItemStack getItemFromTile(Object obj) {
            return AEBlock.stack(this, "interface");
        }
    }
}
