package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;

import appeng.me.helpers.AENetworkProxy;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.common.tileentities.machines.MTEHatchOutputBusME;

/** ME-family view for controllers requiring the concrete GT bus type; all quantities remain in the owner. */
public final class MTEHatchCelestialOutputPort extends MTEHatchOutputBusME implements HatchPort {
    private final MTEHatchProjectEBase owner;

    public MTEHatchCelestialOutputPort(MTEHatchProjectEBase owner) {
        super("pe.celestial_output", 8, new String[] { "Celestial output view" }, new ITexture[0][0][0]);
        this.owner = owner;
    }

    @Override public HatchRole role() { return HatchRole.BOUNDLESS_HARMONY; }
    @Override public boolean functional() { return owner != null && owner.pe$roleEnabled(HatchRole.ME_OUTPUT_BUS); }
    @Override public AENetworkProxy getProxy() { return owner == null ? null : owner.getProxy(); }
    @Override public boolean storePartial(ItemStack stack, boolean simulate) {
        return functional() && owner.storePartial(stack, simulate);
    }
    public boolean pe$storeBulk(ItemStack item, long amount) { return owner.pe$storeBulk(item, amount); }
    public boolean pe$storeBulk(ItemStack item, java.math.BigInteger amount) {
        return owner.pe$storeBulk(item, amount);
    }
    @Override public MetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTEHatchCelestialOutputPort(owner);
    }
}
