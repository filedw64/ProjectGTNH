package moze_intel.projecte.integration.ae2;

import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.container.ContainerOpenContext;
import appeng.helpers.IInterfaceHost;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

public final class AEGuiHandler {
    /** Block form of the terminal. */
    public static final int BLOCK = 170;
    /** Item form of the terminal. */
    public static final int PORTABLE = 171;
    /** Block form of the three assembler tiers; AE2 gives its own molecular assembler a GUI too (695 GuiBridge:200). */
    public static final int BLOCK_ASSEMBLER = 192;
    /** Part form: one id per attached face, {@code PART_TERMINAL_BASE + side.ordinal()}. */
    public static final int PART_TERMINAL_BASE = 180;
    /** Part form: one id per attached face, {@code PART_INTERFACE_BASE + side.ordinal()}. */
    public static final int PART_INTERFACE_BASE = 186;
    /**
     * Block form of the AE2FC fluid half of a dual interface. Its own id because the fluid half is a different
     * container (ae2fc ContainerFluidInterface) and a different screen (ae2fc GuiFluidInterface); only answered while
     * AE2FC is loaded.
     */
    public static final int BLOCK_INTERFACE_FLUID = 193;
    private static final int FACES = 6;

    private AEGuiHandler() {}

    /** True for every id this handler answers, so the mod wide handler can defer to it. */
    public static boolean handles(int id) {
        return id == BLOCK || id == PORTABLE || id == BLOCK_ASSEMBLER || id == BLOCK_INTERFACE_FLUID
                || (id >= PART_TERMINAL_BASE && id < PART_TERMINAL_BASE + FACES)
                || (id >= PART_INTERFACE_BASE && id < PART_INTERFACE_BASE + FACES);
    }

    public static Object server(int id, EntityPlayer player, World world, int x, int y, int z) {
        if (id == PORTABLE) {
            if (x < 0 || x >= 9) return null;
            ItemStack stack = player.inventory.getStackInSlot(x);
            if (stack == null || !(stack.getItem() instanceof ItemPortableTerminal)) return null;
            TerminalHost host = TerminalHost.portable(player, (ItemPortableTerminal) stack.getItem(), stack, x);
            // One session per terminal identity: the same rule the block form has always had, and the bound that keeps
            // a duplicated terminal item from opening the shared store record twice at once.
            if (!player.worldObj.isRemote && !host.sessionFree()) return null;
            return new TerminalContainer(player, host);
        }
        if (id >= PART_TERMINAL_BASE && id < PART_TERMINAL_BASE + FACES)
            return part(player, world, x, y, z, ForgeDirection.getOrientation(id - PART_TERMINAL_BASE), true);
        if (id >= PART_INTERFACE_BASE && id < PART_INTERFACE_BASE + FACES)
            return part(player, world, x, y, z, ForgeDirection.getOrientation(id - PART_INTERFACE_BASE), false);
        if (id == BLOCK_ASSEMBLER) {
            if (world == null || !world.blockExists(x, y, z)) return null;
            TileEntity assembler = world.getTileEntity(x, y, z);
            return assembler instanceof TileParallelAssembler
                    ? new AssemblerContainer(player, (TileParallelAssembler) assembler)
                    : null;
        }
        if (id == BLOCK_INTERFACE_FLUID) {
            // Fluid half of the dual interface: ae2fc's own container on top of the same tile, so the two halves
            // address one DualityInterface plus one DualityFluidInterface. Without AE2FC there is no such half at all.
            if (!AEIntegration.fluids() || world == null || !world.blockExists(x, y, z)) return null;
            appeng.container.AEBaseContainer container = FluidBridge.fluidContainer(player, world.getTileEntity(x, y, z));
            if (container == null) return null;
            container.setOpenContext(openContext(world, x, y, z, ForgeDirection.UNKNOWN));
            return container;
        }
        if (id != BLOCK || !world.blockExists(x, y, z)) return null;
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile instanceof TileSuperTerminal) {
            TileSuperTerminal terminal = (TileSuperTerminal) tile;
            if (!world.isRemote && !TerminalHost.of(terminal).sessionFree()) return null;
            return new TerminalContainer(player, terminal);
        }
        if (tile instanceof TilePagedDrive) {
            // The drive is one flat page now: 10 columns, one row per ten slots, so 30 / 50 / 100 slots all fit on
            // screen and the page controls are gone. Capacity stays TilePagedDrive's own answer (TilePagedDrive:44);
            // the container only clamps to what the fixed 100 slot array backs (TilePagedDrive:32).
            IInventory cells = ((TilePagedDrive) tile).getInternalInventory();
            return PagedContainer.flat(player, tile, cells, ((TilePagedDrive) tile).slots());
        }
        if (tile instanceof appeng.tile.misc.TileInterface) {
            appeng.tile.misc.TileInterface host = (appeng.tile.misc.TileInterface) tile;
            appeng.helpers.DualityInterface duality = host.getInterfaceDuality();
            // 695 DualityInterface.initialize() (:1473-1475) only rebuilds the crafting list; the pattern inventory is
            // grown by the InterfaceMixin side effect, so the size has to be re-read afterwards instead of trusted.
            if (duality.getPatterns().getSizeInventory() < AEBlock.tier(tile).pages * 36) duality.initialize();
            IInventory patterns = duality.getPatterns();
            return interfaceContainer(player, host, patterns, AEBlock.tier(tile).pages, world, x, y, z, ForgeDirection.UNKNOWN);
        }
        return null;
    }

    /** Resolves the part clicked on {@code side} of the part host at (x, y, z). */
    private static Object part(EntityPlayer player, World world, int x, int y, int z, ForgeDirection side,
            boolean terminal) {
        if (world == null || !world.blockExists(x, y, z)) return null;
        TileEntity tile = world.getTileEntity(x, y, z);
        if (!(tile instanceof IPartHost)) return null;
        IPart part = ((IPartHost) tile).getPart(side);
        if (part == null) return null;
        if (terminal) {
            if (!(part instanceof TerminalHost)) return null;
            TerminalHost host = (TerminalHost) part;
            // A part shares its nine crafting cells between players exactly like a block does, so it has to refuse a
            // second session the same way (docs/AE2-更新日志.md:81 - a correctness constraint, not a performance one).
            if (!world.isRemote && !host.sessionFree()) return null;
            return new TerminalContainer(player, host);
        }
        if (!(part instanceof PEPartPagedInterface)) return null;
        PEPartPagedInterface iface = (PEPartPagedInterface) part;
        // The part never went through the block branch above, so its pattern inventory is the only authority here.
        IInventory patterns = iface.pe$patterns();
        return interfaceContainer(player, iface, patterns, iface.pe$pages(), world, x, y, z, side);
    }

    /**
     * Both interface hosts (block and part) open the AE2 native list of controls on top of the tier sized pattern
     * book, so they must not drift apart.
     */
    private static InterfaceContainer interfaceContainer(EntityPlayer player, IInterfaceHost host, IInventory patterns,
            int requested, World world, int x, int y, int z, ForgeDirection side) {
        InterfaceContainer container = new InterfaceContainer(
                player, host, pageCount(patterns, InterfaceContainer.PAGE_SIZE, requested));
        container.setOpenContext(openContext(world, x, y, z, side));
        return container;
    }

    /**
     * 695 GuiBridge:336-348 is the only place that fills a container's open context, and the priority button reads it
     * back on the server (695 PacketSwitchGuis:54-61 -> Platform.openGUI:354-356 dereferences the side), so a container
     * built here has to fill it the same way.
     */
    private static ContainerOpenContext openContext(World world, int x, int y, int z, ForgeDirection side) {
        ContainerOpenContext context = new ContainerOpenContext(world.getTileEntity(x, y, z));
        context.setWorld(world);
        context.setX(x);
        context.setY(y);
        context.setZ(z);
        context.setSide(side);
        return context;
    }

    /**
     * The one capacity convention of this integration: a container is built from real slots only. Anything the tier
     * advertises beyond {@code inventory.getSizeInventory() / pageSize} is dropped instead of producing an out of range
     * slot index, which AE2 does not check (695 AppEngInternalInventory:71-73, :109-111). One page minimum keeps the
     * GUI openable; when even one page does not fit, every slot stays out of range and reads back as empty.
     */
    private static int pageCount(IInventory inventory, int pageSize, int requested) {
        return Math.max(1, PagedContainer.clampPages(inventory, pageSize, requested));
    }

    @cpw.mods.fml.relauncher.SideOnly(cpw.mods.fml.relauncher.Side.CLIENT)
    public static Object client(int id, EntityPlayer player, World world, int x, int y, int z) {
        // ae2fc's screen takes the tile and builds its container itself (ae2fc GuiFluidInterface:43-48), so the server
        // side container of this id is never its input.
        if (id == BLOCK_INTERFACE_FLUID)
            return AEIntegration.fluids() ? FluidBridge.fluidGui(world, x, y, z, player) : null;
        Object container = server(id, player, world, x, y, z);
        if (container instanceof TerminalContainer) return new TerminalGui((TerminalContainer) container);
        if (container instanceof InterfaceContainer) return new InterfaceGui((InterfaceContainer) container);
        if (container instanceof PagedContainer) return new PagedGui((PagedContainer) container);
        if (container instanceof AssemblerContainer) return new AssemblerGui((AssemblerContainer) container);
        return null;
    }
}
