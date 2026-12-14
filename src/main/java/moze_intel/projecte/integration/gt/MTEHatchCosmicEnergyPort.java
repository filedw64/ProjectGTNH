package moze_intel.projecte.integration.gt;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchEnergy;

/** Structure-visible energy endpoint; payment is performed atomically by the controller integration. */
public final class MTEHatchCosmicEnergyPort extends MTEHatchEnergy implements HatchPort {
    private final MTEHatchProjectEBase owner;

    public MTEHatchCosmicEnergyPort(MTEHatchProjectEBase owner) {
        super("pe.cosmic_energy", 14, new String[] { "Wireless energy endpoint" }, new ITexture[0][0][0]);
        this.owner = owner;
    }

    @Override public HatchRole role() { return HatchRole.COSMIC_ENERGY; }
    @Override public boolean functional() { return owner != null && owner.pe$roleEnabled(role()); }
    @Override public boolean isEnetInput() { return false; }
    @Override public long maxEUInput() { return functional() ? gregtech.api.enums.GTValues.V[14] : 0; }
    @Override public long maxAmperesIn() { return functional() ? 1 : 0; }

    /**
     * This port stores no EU at all: role 22 is paid by {@code PeGtTTCosmicEnergyMixin} at
     * {@code TTMultiblockBase.drainEnergyInput(JJ)}, so 0 is the fact and not a compromise.
     *
     * <p><b>Why the override is load-bearing rather than tidy.</b> The inherited body is
     * {@code ((BaseMetaTileEntity) mBaseMetaTileEntity).mStoredEnergy} ({@code MetaTileEntity.java:406-408}), and this
     * port's base tile is the proxy view {@code MTEHatchProjectEBase#pe$portTileView} builds - never a
     * {@code BaseMetaTileEntity}, so that cast throws {@code ClassCastException}. The caller is
     * {@code TTMultiblockBase.powerInput} (:1299), which walks {@code mEnergyHatches}, the list
     * {@code HatchRoles.pe$registerPortUnchecked} puts this port in at :331-337. The cast lives in the superclass body, so
     * answering the call here is the only way not to execute it.</p>
     */
    @Override public long getEUVar() { return 0L; }

    /** The write half of the same cast ({@code MetaTileEntity.java:413-418}); a port that stores nothing has nothing to set. */
    @Override public void setEUVar(long aEnergy) {}
    @Override public MetaTileEntity newMetaEntity(IGregTechTileEntity tile) {
        return new MTEHatchCosmicEnergyPort(owner);
    }
}
