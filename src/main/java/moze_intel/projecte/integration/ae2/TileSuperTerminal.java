package moze_intel.projecte.integration.ae2;

import appeng.tile.grid.AENetworkInvTile;
import appeng.tile.inventory.AppEngInternalInventory;
import appeng.tile.inventory.InvOperation;
import appeng.tile.TileEvent;
import appeng.tile.events.TileEventType;
import appeng.api.networking.GridFlags;
import appeng.api.util.AECableType;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

public final class TileSuperTerminal extends AENetworkInvTile {
    TerminalContainer openSession;
    private final AppEngInternalInventory inventory = new AppEngInternalInventory(this, TerminalContainer.INVENTORY_SIZE);
    /** W59: the five management switches of this terminal, saved with the rest of the tile under {@link TerminalHost#SETTINGS_KEY}. */
    private NBTTagCompound settings = new NBTTagCompound();
    /** A2: search key to interface identity, saved under {@link TerminalHost#UPLOAD_MAP_KEY}; never null in memory. */
    private NBTTagCompound uploadMap = new NBTTagCompound();
    public TileSuperTerminal() { getProxy().setFlags(GridFlags.REQUIRE_CHANNEL); getProxy().setIdlePowerUsage(1); }
    @Override protected ItemStack getItemFromTile(Object obj) { return AEBlock.stack(this, "terminal"); }
    @Override public AECableType getCableConnectionType(ForgeDirection side) { return AECableType.SMART; }
    @Override public appeng.api.util.DimensionalCoord getLocation() { return new appeng.api.util.DimensionalCoord(this); }
    @Override public IInventory getInternalInventory() { return inventory; }
    @Override public int[] getAccessibleSlotsBySide(ForgeDirection side) { return new int[0]; }
    @Override public void onChangeInventory(IInventory inv, int slot, InvOperation op, ItemStack removed, ItemStack added) { markDirty(); }
    @Override public void getDrops(net.minecraft.world.World world, int x, int y, int z, java.util.List<ItemStack> drops) {
        // Encoder templates are ghost stacks, never physical drops.
        for (int i = 0; i <= 10; i++) {
            ItemStack stack = inventory.getStackInSlot(i);
            if (stack != null) drops.add(stack.copy());
        }
        // W59: the cache area holds real patterns, so a wrench must not eat them. Only the encoder slots above are
        // ghosts; this tail range is the one region after it that a player put something real into.
        for (int i = TerminalContainer.CACHE_START; i < TerminalContainer.INVENTORY_SIZE; i++) {
            ItemStack stack = inventory.getStackInSlot(i);
            if (stack != null) drops.add(stack.copy());
        }
    }
    @TileEvent(TileEventType.WORLD_NBT_READ) public void loadTerminal(NBTTagCompound tag) {
        inventory.readFromNBT(tag, "peTerminal");
        // A read of a key of another type would throw, so the type is checked before the compound is taken; a damaged
        // map degrades to an empty one instead of failing the terminal's whole save.
        settings = tag.hasKey(TerminalHost.SETTINGS_KEY, 10) ? tag.getCompoundTag(TerminalHost.SETTINGS_KEY)
                : new NBTTagCompound();
        uploadMap = tag.hasKey(TerminalHost.UPLOAD_MAP_KEY, 10) ? tag.getCompoundTag(TerminalHost.UPLOAD_MAP_KEY)
                : new NBTTagCompound();
    }
    @TileEvent(TileEventType.WORLD_NBT_WRITE) public void saveTerminal(NBTTagCompound tag) {
        inventory.writeToNBT(tag, "peTerminal");
        tag.setTag(TerminalHost.SETTINGS_KEY, settings);
        tag.setTag(TerminalHost.UPLOAD_MAP_KEY, uploadMap);
    }
    /** The five management switches; the one storage of them for the block form. */
    NBTTagCompound settings() { return settings; }
    /** The upload map (A2); the one storage of it for the block form. */
    NBTTagCompound uploadMap() { return uploadMap; }
}
