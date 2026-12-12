package moze_intel.projecte.integration.ae2;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraftforge.common.DimensionManager;

/**
 * The 404 slot inventory of every portable terminal of one save, keyed by the identity the terminal item carries in its
 * own NBT (peTerminalInvUUID). It replaces the previous layout, where each terminal item carried the whole list, and it
 * follows the matter disk storage of this package (MatterDiskStorage:21-39): world owned data, no static save cache,
 * one map storage file next to {@code ProjectE_AE_Disks.dat}.
 *
 * <p>Two consequences are deliberate and documented in docs/portable-terminal-P1-notes.md: a duplicated terminal item
 * shares this record with its original (accepted, exactly like a duplicated matter disk), and one identity may only
 * have one open container ({@link #claimSession}), which is what bounds that sharing to a single player at a time.</p>
 */
public final class TerminalInventoryStore extends WorldSavedData {
    private static final String NAME = "ProjectE_AE_TerminalInventories";
    /**
     * The record layout. {@code TAG_SLOTS} keeps the value the store has always written: it names the slot list inside
     * one record and has nothing to do with the removed item-NBT migration, so renaming it would only make records
     * written by an earlier build unreadable.
     */
    private static final String TAG_TERMINALS = "terminals", TAG_ID = "uuid", TAG_SLOT = "slot",
            TAG_SLOTS = "peTerminalInventory", TAG_FORMAT = "format";

    /** Live inventories by identity; the objects the containers write into, serialized only when the save happens. */
    private final Map<String, IInventory> inventories = new LinkedHashMap<>();
    /** Open sessions by identity. Never serialized: a session dies with the process, not with the save file. */
    private final Map<String, TerminalContainer> sessions = new java.util.HashMap<>();

    public TerminalInventoryStore(String name) { super(name); }

    /**
     * The store of this save, taken from the overworld so that every dimension, and the terminal item which belongs to
     * no dimension at all, address the same instance. Null on a client, where the contents arrive in the snapshot.
     */
    public static TerminalInventoryStore get(World hint) {
        // The side is read from the world the caller hands in, never from DimensionManager first: in single player the
        // integrated server shares this JVM, so DimensionManager.getWorld(0) answers the SERVER's overworld even when a
        // client asks (its isRemote is false). Taking that path gave the client the server's inventory object; a click
        // prediction then wrote straight into server state, the slot was empty by the time the real packet arrived,
        // and the item the player had on the cursor was discarded on the next sync.
        if (hint != null && hint.isRemote) return null;
        World world = hint != null ? hint : DimensionManager.getWorld(0);
        if (world == null || world.isRemote) return null;
        TerminalInventoryStore data =
                (TerminalInventoryStore) world.mapStorage.loadData(TerminalInventoryStore.class, NAME);
        if (data == null) {
            data = new TerminalInventoryStore(NAME);
            world.mapStorage.setData(NAME, data);
            data.markDirty();
        }
        return data;
    }

    /** The inventory of {@code id}, created empty on first use. */
    public IInventory inventory(String id) {
        IInventory inventory = inventories.get(id);
        if (inventory == null) {
            inventory = new InventoryBasic("Tianquan", false, TerminalContainer.INVENTORY_SIZE);
            inventories.put(id, inventory);
            markDirty();
        }
        return inventory;
    }

    /** True while no live container holds this identity; a session whose player moved on is stale, not live. */
    public boolean sessionFree(String id) {
        TerminalContainer open = sessions.get(id);
        return open == null || open.player.openContainer != open;
    }

    public void claimSession(String id, TerminalContainer session) {
        if (sessionFree(id)) sessions.put(id, session);
    }

    public void releaseSession(String id, TerminalContainer session) {
        if (sessions.get(id) == session) sessions.remove(id);
    }

    /**
     * The portable session this player still holds open, or null. This is the locator the cross dimension guard needs:
     * the vanilla respawn path can close the container before the event arrives, so the guard cannot walk the player's
     * openContainer - and this map is already the one registry of live portable sessions, so nothing new is kept.
     * A session whose player has moved on to another container is stale and answers null, the same rule as
     * {@link #sessionFree}.
     */
    public TerminalContainer sessionOf(EntityPlayer player) {
        if (player == null) return null;
        java.util.UUID id = player.getUniqueID();
        for (TerminalContainer session : sessions.values())
            if (session.player != null && id.equals(session.player.getUniqueID())
                    && session.player.openContainer == session) return session;
        return null;
    }

    @Override public void readFromNBT(NBTTagCompound tag) {
        inventories.clear();
        NBTTagList terminals = tag.getTagList(TAG_TERMINALS, 10);
        for (int i = 0; i < terminals.tagCount(); i++) {
            NBTTagCompound entry = terminals.getCompoundTagAt(i);
            String id = entry.getString(TAG_ID);
            if (id.isEmpty() || inventories.containsKey(id)) continue;
            IInventory inventory = new InventoryBasic("Tianquan", false, TerminalContainer.INVENTORY_SIZE);
            NBTTagList slots = entry.getTagList(TAG_SLOTS, 10);
            for (int j = 0; j < slots.tagCount(); j++) {
                NBTTagCompound slot = slots.getCompoundTagAt(j);
                int index = slot.getInteger(TAG_SLOT);
                if (index >= 0 && index < TerminalContainer.INVENTORY_SIZE)
                    inventory.setInventorySlotContents(index, ItemStack.loadItemStackFromNBT(slot));
            }
            inventories.put(id, inventory);
        }
    }

    @Override public void writeToNBT(NBTTagCompound tag) {
        NBTTagList terminals = new NBTTagList();
        for (Map.Entry<String, IInventory> terminal : inventories.entrySet()) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setString(TAG_ID, terminal.getKey());
            NBTTagList slots = new NBTTagList();
            for (int i = 0; i < TerminalContainer.INVENTORY_SIZE; i++) {
                ItemStack value = terminal.getValue().getStackInSlot(i);
                if (value == null) continue;
                // The very format the item carried before the move, so an old list and a saved record read alike.
                NBTTagCompound slot = new NBTTagCompound();
                value.writeToNBT(slot);
                slot.setInteger(TAG_SLOT, i);
                slots.appendTag(slot);
            }
            entry.setTag(TAG_SLOTS, slots);
            terminals.appendTag(entry);
        }
        tag.setTag(TAG_TERMINALS, terminals);
        tag.setInteger(TAG_FORMAT, 1);
    }
}
