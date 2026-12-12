package moze_intel.projecte.integration.ae2;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.util.IInterfaceViewable;
import appeng.core.sync.packets.PacketInterfaceTerminalUpdate;
import appeng.helpers.InventoryAction;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import moze_intel.projecte.integration.gt.MTEHatchPanGalactic;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.MTEHatchRedMatterUltimate;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

/** Server-side records for the two variable-height GT hosts in AE2's native interface terminal. */
public final class NativeHatchTerminal {
    // AE allocates its IDs from an int. PacketInventoryAction carries a long and has no window ID.
    private static final AtomicLong NEXT_ID = new AtomicLong((long) Integer.MAX_VALUE + 1);
    private final Map<MTEHatchProjectEBase, Entry> entries = new IdentityHashMap<>();
    private boolean disconnected;
    private long scan;

    public static boolean handles(IInterfaceViewable machine) {
        return machine.getClass() == MTEHatchRedMatterUltimate.class || machine.getClass() == MTEHatchPanGalactic.class;
    }

    public static boolean isHatchId(long id) {
        return id > Integer.MAX_VALUE;
    }

    public void disconnected() {
        disconnected = true;
    }

    public PacketInterfaceTerminalUpdate refresh(IGrid grid) {
        scan++;
        PacketInterfaceTerminalUpdate packet = collect(grid, MTEHatchRedMatterUltimate.class, null);
        packet = collect(grid, MTEHatchPanGalactic.class, packet);
        for (Iterator<Entry> it = entries.values().iterator(); it.hasNext();) {
            Entry entry = it.next();
            if (entry.seen == scan) continue;
            if (packet == null) packet = new PacketInterfaceTerminalUpdate();
            packet.addRemovalEntry(entry.id);
            it.remove();
        }
        disconnected = false;
        return packet;
    }

    private PacketInterfaceTerminalUpdate collect(IGrid grid, Class<? extends MTEHatchProjectEBase> type,
            PacketInterfaceTerminalUpdate packet) {
        if (!grid.getMachinesClasses().contains(type)) return packet;
        for (IGridNode node : grid.getMachines(type)) {
            if (node.getMachine().getClass() != type) continue;
            MTEHatchProjectEBase host = (MTEHatchProjectEBase) node.getMachine();
            TileEntity tile = host.getTileEntity();
            if (!attached(grid, host, node, tile) || !host.shouldDisplay()) continue;
            IInventory view = host.getPatterns();
            int rows = host.rows();
            int width = host.rowSize();
            if (view == null || rows <= 0 || width != 9 || view.getSizeInventory() != rows * width) continue;
            long revision = host.pe$terminalPatternRevision();
            Entry entry = entries.get(host);
            if (entry == null || disconnected || !entry.matches(node, tile, view, revision, rows, width)
                    || entry.online != node.isActive()) {
                if (packet == null) packet = new PacketInterfaceTerminalUpdate();
                if (entry != null) packet.addRemovalEntry(entry.id);
                entry = new Entry(node, tile, view, revision, rows, width);
                entries.put(host, entry);
                packet.addNewEntry(entry.id, host.getName(), entry.online)
                        .setLoc(tile.xCoord, tile.yCoord, tile.zCoord, tile.getWorldObj().provider.dimensionId,
                                ForgeDirection.UNKNOWN.ordinal())
                        .setItems(rows, width, entry.items).setReps(host.getStackForm(1), host.getDisplayRep());
            }
            entry.seen = scan;
        }
        return packet;
    }

    private static boolean attached(IGrid grid, MTEHatchProjectEBase host, IGridNode node, TileEntity tile) {
        if (node.getGrid() != grid || node.getMachine() != host || tile == null || tile.isInvalid()
                || !(tile instanceof IGregTechTileEntity base) || base.getMetaTileEntity() != host) return false;
        World world = node.getWorld();
        return world != null && tile.getWorldObj() == world && world.blockExists(tile.xCoord, tile.yCoord, tile.zCoord)
                && world.getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) == tile;
    }

    public void act(IGrid grid, EntityPlayerMP player, InventoryAction action, int slot, long id) {
        if (disconnected) return;
        for (Map.Entry<MTEHatchProjectEBase, Entry> record : entries.entrySet()) {
            Entry entry = record.getValue();
            if (entry.id != id) continue;
            MTEHatchProjectEBase host = record.getKey();
            if (!entry.online || !entry.node.isActive() || !attached(grid, host, entry.node, host.getTileEntity())
                    || !grid.getMachines(host.getClass()).contains(entry.node) || !host.shouldDisplay()
                    || !entry.matches(host.getGridNode(ForgeDirection.UNKNOWN), host.getTileEntity(), host.getPatterns(),
                            host.pe$terminalPatternRevision(), host.rows(), host.rowSize())
                    || slot < 0 || slot >= entry.stacks.length) return;
            if (action == InventoryAction.PICKUP_OR_SET_DOWN) {
                pickup(host, player.inventory, entry.revision, slot, entry.expected(slot), entry.view);
            } else if (action == InventoryAction.SHIFT_CLICK || action == InventoryAction.MOVE_REGION) {
                int first = action == InventoryAction.SHIFT_CLICK ? slot : 0;
                int end = action == InventoryAction.SHIFT_CLICK ? slot + 1 : entry.stacks.length;
                long revision = entry.revision;
                for (int i = first; i < end; i++) {
                    ItemStack expected = entry.expected(i);
                    if (expected == null) continue;
                    int destination = destination(player.inventory, expected);
                    if (destination < 0 || !host.pe$replaceTerminalPattern(revision, i, expected, null)) break;
                    ItemStack there = player.inventory.mainInventory[destination];
                    if (there == null) player.inventory.setInventorySlotContents(destination, expected);
                    else there.stackSize += expected.stackSize;
                    player.inventory.markDirty();
                    revision = host.pe$terminalPatternRevision();
                }
            }
            return;
        }
    }

    static void pickup(ChamberPatternHost host, InventoryPlayer inventory, long revision, int slot,
            ItemStack expected, IInventory view) {
        ItemStack cursor = inventory.getItemStack();
        if (cursor == null && expected == null) return;
        if (cursor != null && (cursor.stackSize <= 0 || (expected != null && cursor.stackSize != 1))) return;
        ItemStack single = cursor == null ? null : cursor.copy();
        if (single != null) {
            single.stackSize = 1;
            if (!view.isItemValidForSlot(slot, single)) return;
            for (int i = 0; i < view.getSizeInventory(); i++) {
                ItemStack other = view.getStackInSlot(i);
                if (other != null && other.isItemEqual(single) && ItemStack.areItemStackTagsEqual(other, single)) return;
            }
        }
        if (!host.pe$replaceTerminalPattern(revision, slot, expected, single)) return;
        if (expected != null || cursor.stackSize == 1) inventory.setItemStack(expected);
        else cursor.stackSize--;
    }

    private static int destination(InventoryPlayer inventory, ItemStack stack) {
        int empty = -1;
        for (int i = 0; i < inventory.mainInventory.length; i++) {
            ItemStack there = inventory.mainInventory[i];
            if (there == null) {
                if (empty < 0) empty = i;
            } else if (there.isItemEqual(stack) && ItemStack.areItemStackTagsEqual(there, stack)
                    && stack.stackSize <= Math.min(there.getMaxStackSize(), inventory.getInventoryStackLimit()) - there.stackSize) {
                return i;
            }
        }
        return stack.stackSize <= Math.min(stack.getMaxStackSize(), inventory.getInventoryStackLimit()) ? empty : -1;
    }

    static final class Entry {
        final long id = NEXT_ID.getAndIncrement();
        final IGridNode node;
        final TileEntity tile;
        final IInventory view;
        final long revision;
        final int rows;
        final int width;
        final boolean online;
        final ItemStack[] stacks;
        final NBTTagList items = new NBTTagList();
        long seen;

        Entry(IGridNode node, TileEntity tile, IInventory view, long revision, int rows, int width) {
            this.node = node;
            this.tile = tile;
            this.view = view;
            this.revision = revision;
            this.rows = rows;
            this.width = width;
            this.online = node.isActive();
            this.stacks = new ItemStack[rows * width];
            // AE 695 InvTracker.updateNBT emits exactly one compound per cell, including each empty cell.
            for (int i = 0; i < rows * width; i++) {
                ItemStack stack = view.getStackInSlot(i);
                NBTTagCompound tag = new NBTTagCompound();
                if (stack != null) {
                    stacks[i] = stack.copy();
                    stacks[i].writeToNBT(tag);
                }
                items.appendTag(tag);
            }
        }

        boolean matches(IGridNode node, TileEntity tile, IInventory view, long revision, int rows, int width) {
            return this.node == node && this.tile == tile && this.view == view && this.revision == revision
                    && this.rows == rows && this.width == width;
        }

        ItemStack expected(int index) {
            return stacks[index] == null ? null : stacks[index].copy();
        }
    }
}
