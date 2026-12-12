package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.List;
import appeng.api.AEApi;
import appeng.api.networking.GridFlags;
import appeng.api.networking.events.MENetworkCellArrayUpdate;
import appeng.api.networking.events.MENetworkEventSubscribe;
import appeng.api.networking.events.MENetworkPowerStatusChange;
import appeng.api.networking.events.MENetworkChannelsChanged;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.MachineSource;
import appeng.api.storage.ICellContainer;
import appeng.api.storage.ICellHandler;
import appeng.api.storage.IMEInventoryHandler;
import appeng.api.storage.ISaveProvider;
import appeng.api.storage.StorageChannel;
import appeng.api.util.AECableType;
import appeng.me.GridAccessException;
import appeng.tile.TileEvent;
import appeng.tile.events.TileEventType;
import appeng.tile.grid.AENetworkInvTile;
import appeng.tile.inventory.AppEngInternalInventory;
import appeng.tile.inventory.InvOperation;
import appeng.util.Platform;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

public final class TilePagedDrive extends AENetworkInvTile implements ICellContainer, ISaveProvider {
    private final AppEngInternalInventory cells = new AppEngInternalInventory(this, 100);
    @SuppressWarnings("unchecked") // generic array creation: the array only ever holds <IMEInventoryHandler> lists
    private final List<IMEInventoryHandler>[] cache = new List[] { new ArrayList<>(), new ArrayList<>() };
    private boolean cached;
    private final BaseActionSource source = new MachineSource(this);
    public TilePagedDrive() { getProxy().setFlags(GridFlags.REQUIRE_CHANNEL); getProxy().setIdlePowerUsage(2); }
    @Override protected ItemStack getItemFromTile(Object obj) { return AEBlock.stack(this, "drive"); }
    /** The proxy resolves its item in the constructor, before this tile has a world (AEBlock.tier falls back to DARK);
     *  onReady is the first point where the placed block's tier is readable, mirroring TileCraftingTile.java:126-130. */
    @Override public void onReady() { super.onReady(); getProxy().setVisualRepresentation(AEBlock.stack(this, "drive")); }
    @Override public AECableType getCableConnectionType(ForgeDirection side) { return AECableType.SMART; }
    @Override public int getPriority() { return 0; }
    public int slots() { return AEBlock.tier(this).pages * 10; }
    @Override public appeng.api.util.DimensionalCoord getLocation() { return new appeng.api.util.DimensionalCoord(this); }
    @Override public IInventory getInternalInventory() { return cells; }
    @Override public int[] getAccessibleSlotsBySide(ForgeDirection side) {
        int[] slots = new int[slots()];
        for (int i = 0; i < slots.length; i++) slots[i] = i;
        return slots;
    }
    @Override public boolean isItemValidForSlot(int slot, ItemStack stack) {
        return slot < slots() && stack != null && AEApi.instance().registries().cell().isCellHandled(stack);
    }
    @Override public void onChangeInventory(IInventory inv, int slot, InvOperation operation, ItemStack removed, ItemStack added) {
        cached = false;
        markDirty();
        try {
            getProxy().getGrid().postEvent(new MENetworkCellArrayUpdate());
            Platform.postChanges(getProxy().getStorage(), removed, added, source);
        } catch (GridAccessException ignored) {}
    }
    private void rebuild() {
        if (cached) return;
        for (List<IMEInventoryHandler> list : cache) list.clear();
        for (int i = 0; i < slots(); i++) {
            ItemStack stack = cells.getStackInSlot(i);
            if (stack == null) continue;
            ICellHandler handler = AEApi.instance().registries().cell().getHandler(stack);
            if (handler == null) continue;
            for (StorageChannel channel : StorageChannel.values()) {
                IMEInventoryHandler inventory = handler.getCellInventory(stack, this, channel);
                if (inventory != null) cache[channel.ordinal()].add(inventory);
            }
        }
        cached = true;
    }
    @Override public List<IMEInventoryHandler> getCellArray(StorageChannel channel) {
        if (!getProxy().isActive()) return java.util.Collections.emptyList();
        rebuild();
        return cache[channel.ordinal()];
    }
    @Override public void saveChanges(appeng.api.storage.IMEInventory cellInventory) { markDirty(); }
    @MENetworkEventSubscribe public void power(MENetworkPowerStatusChange event) { changed(); }
    @MENetworkEventSubscribe public void channels(MENetworkChannelsChanged event) { changed(); }
    private void changed() {
        try { getProxy().getGrid().postEvent(new MENetworkCellArrayUpdate()); }
        catch (GridAccessException ignored) {}
    }
    @TileEvent(TileEventType.WORLD_NBT_WRITE) public void saveCells(NBTTagCompound tag) { cells.writeToNBT(tag, "peCells"); }
    @TileEvent(TileEventType.WORLD_NBT_READ) public void loadCells(NBTTagCompound tag) { cells.readFromNBT(tag, "peCells"); cached = false; }
}
