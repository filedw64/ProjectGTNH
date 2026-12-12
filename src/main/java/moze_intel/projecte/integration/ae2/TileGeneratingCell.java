package moze_intel.projecte.integration.ae2;

import appeng.api.config.AccessRestriction;
import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.energy.IAEPowerStorage;
import appeng.api.networking.events.MENetworkPowerStorage;
import appeng.api.networking.events.MENetworkPowerStorage.PowerEventType;
import appeng.api.util.AECableType;
import appeng.me.GridAccessException;
import appeng.tile.TileEvent;
import appeng.tile.events.TileEventType;
import appeng.tile.grid.AENetworkTile;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

public final class TileGeneratingCell extends AENetworkTile implements IAEPowerStorage {
    private double stored;
    public TileGeneratingCell() { getProxy().setIdlePowerUsage(0); }
    @Override protected ItemStack getItemFromTile(Object obj) { return AEBlock.stack(this, "energy"); }
    /** The proxy resolves its item in the constructor, before this tile has a world (AEBlock.tier falls back to DARK);
     *  onReady is the first point where the placed block's tier is readable, mirroring TileCraftingTile.java:126-130. */
    @Override public void onReady() { super.onReady(); getProxy().setVisualRepresentation(AEBlock.stack(this, "energy")); }
    @Override public AECableType getCableConnectionType(ForgeDirection side) { return AECableType.COVERED; }
    @Override public double getAEMaxPower() { return AEBlock.tier(this).energy; }
    @Override public double getAECurrentPower() { return stored; }
    @Override public boolean isAEPublicPowerStorage() { return true; }
    @Override public AccessRestriction getPowerFlow() { return AccessRestriction.READ_WRITE; }
    @TileEvent(TileEventType.TICK) public void generate() {
        if (!worldObj.isRemote) injectAEPower(AEBlock.tier(this).generation, Actionable.MODULATE);
    }
    @Override public double injectAEPower(double amount, Actionable mode) {
        if (!(amount > 0)) return amount;
        double accepted = Math.min(amount, Math.max(0, getAEMaxPower() - stored));
        if (mode == Actionable.MODULATE && accepted > 0) {
            boolean empty = stored < .001;
            stored += accepted;
            markDirty();
            if (empty) post(PowerEventType.PROVIDE_POWER);
        }
        return amount - accepted;
    }
    @Override public double extractAEPower(double amount, Actionable mode, PowerMultiplier multiplier) {
        double taken = Math.min(Math.max(0, multiplier.multiply(amount)), stored);
        if (mode == Actionable.MODULATE && taken > 0) {
            boolean full = stored >= getAEMaxPower() - .001;
            stored -= taken;
            markDirty();
            if (full) post(PowerEventType.REQUEST_POWER);
        }
        return multiplier.divide(taken);
    }
    private void post(PowerEventType type) {
        try { getProxy().getGrid().postEvent(new MENetworkPowerStorage(this, type)); }
        catch (GridAccessException ignored) {}
    }
    @TileEvent(TileEventType.WORLD_NBT_WRITE) public void saveEnergy(NBTTagCompound tag) {
        tag.setDouble("peEnergy", stored);
    }
    @TileEvent(TileEventType.WORLD_NBT_READ) public void loadEnergy(NBTTagCompound tag) {
        stored = Math.max(0, Math.min(2147483647D, tag.getDouble("peEnergy")));
    }
}
