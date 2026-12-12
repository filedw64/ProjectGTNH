package moze_intel.projecte.integration.ae2;

import java.util.List;

import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.tile.inventory.AppEngInternalInventory;
import appeng.tile.inventory.IAEAppEngInventory;
import appeng.tile.inventory.InvOperation;
import moze_intel.projecte.PECore;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.Vec3;

/**
 * Tianquan terminal as an AE2 part: owns the same 395-slot layout as the block form, persisted in the part's NBT,
 * and hands TerminalContainer its grid node through the TerminalHost contract.
 */
public class PEPartSuperTerminal extends PEPartBase implements TerminalHost, IAEAppEngInventory {

    private static final String INVENTORY_KEY = "peTerminal";
    private static final double REACH = 64;

    private final AppEngInternalInventory inventory = new AppEngInternalInventory(this, TerminalContainer.INVENTORY_SIZE);
    /** The one live session of this part; see {@link TerminalHost#sessionFree}. */
    private TerminalContainer openSession;
    /** W59: the five management switches, saved in the part NBT under {@link TerminalHost#SETTINGS_KEY}. */
    private NBTTagCompound settings = new NBTTagCompound();
    /** A2: search key to interface identity, saved under {@link TerminalHost#UPLOAD_MAP_KEY}; never null in memory. */
    private NBTTagCompound uploadMap = new NBTTagCompound();

    public PEPartSuperTerminal(ItemStack is) {
        super(is);
    }

    @Override
    public IInventory inventory() {
        return inventory;
    }

    @Override
    public IGridNode node() {
        return getGridNode();
    }

    @Override
    public IActionHost actionHost() {
        return this;
    }

    @Override
    public boolean markDirty() {
        if (getHost() != null) getHost().markForSave();
        return true;
    }

    @Override
    public int caps() {
        return CAP_NONE;
    }

    @Override
    public int hostSlot() {
        return -1;
    }

    @Override
    public boolean owns(ItemStack stack) {
        return false;
    }

    @Override
    public int failure(EntityPlayer player) {
        return FAIL_NONE;
    }

    @Override
    public int setting(String key, int fallback) {
        return settings.hasKey(key, 3) ? settings.getInteger(key) : fallback;
    }

    @Override
    public void setSetting(String key, int value) {
        settings.setInteger(key, value);
    }

    @Override
    public NBTTagCompound uploadMap(boolean create) {
        return uploadMap;
    }

    @Override
    public boolean sessionFree() {
        return openSession == null || openSession.player.openContainer != openSession;
    }

    @Override
    public void claimSession(TerminalContainer session) {
        if (sessionFree()) openSession = session;
    }

    @Override
    public void releaseSession(TerminalContainer session) {
        if (openSession == session) openSession = null;
    }

    @Override
    public boolean stillValid(EntityPlayer player) {
        if (player == null) return false;
        TileEntity tile = getTile();
        if (tile == null || tile.isInvalid() || tile.getWorldObj() == null) return false;
        if (tile.getWorldObj() != player.worldObj) return false;
        if (tile.getWorldObj().getTileEntity(tile.xCoord, tile.yCoord, tile.zCoord) != tile) return false;
        return player.getDistanceSq(tile.xCoord + .5D, tile.yCoord + .5D, tile.zCoord + .5D) <= REACH;
    }

    @Override
    public boolean onPartActivate(EntityPlayer player, Vec3 pos) {
        if (player.isSneaking()) return false;
        if (player.worldObj.isRemote) return true;
        TileEntity tile = getTile();
        if (tile != null) {
            player.openGui(PECore.instance, AEGuiHandler.PART_TERMINAL_BASE + getSide().ordinal(), player.worldObj,
                    tile.xCoord, tile.yCoord, tile.zCoord);
        }
        return true;
    }

    @Override
    public void readFromNBT(NBTTagCompound data) {
        super.readFromNBT(data);
        inventory.readFromNBT(data, INVENTORY_KEY);
        // A key of another type would throw on read, so the type is checked first; a damaged map reads as empty.
        settings = data.hasKey(SETTINGS_KEY, 10) ? data.getCompoundTag(SETTINGS_KEY) : new NBTTagCompound();
        uploadMap = data.hasKey(UPLOAD_MAP_KEY, 10) ? data.getCompoundTag(UPLOAD_MAP_KEY) : new NBTTagCompound();
    }

    @Override
    public void writeToNBT(NBTTagCompound data) {
        super.writeToNBT(data);
        inventory.writeToNBT(data, INVENTORY_KEY);
        data.setTag(SETTINGS_KEY, settings);
        data.setTag(UPLOAD_MAP_KEY, uploadMap);
    }

    @Override
    public void onChangeInventory(IInventory inv, int slot, InvOperation mc, ItemStack removedStack,
            ItemStack newStack) {
        markDirty();
    }

    @Override
    public void getDrops(List<ItemStack> drops, boolean wrenched) {
        for (int i = 0; i < inventory.getSizeInventory(); i++) {
            ItemStack stored = inventory.getStackInSlot(i);
            if (stored != null) drops.add(stored);
        }
    }
}
