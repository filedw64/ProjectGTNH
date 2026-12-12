package moze_intel.projecte.integration.gt;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;

/**
 * {@link HatchRole#BEE_PARADISE_PAN}: the pan-galactic block's <b>Paradise - Humming Echo</b> nest (失乐园·嗡嗡回响) - the
 * same tabs and the same three-row population on nine slots. Carried by {@code MTEHatchPanGalactic} alone and private
 * ({@code HatchRole.Target#PRIVATE_BEE_WORLD} has no host), so nothing here enters a GT list and the panel switch is the only
 * way on.
 *
 * <p><b>What this subclass answers, and the other one does not.</b> Nine slots and <b>no D slot</b>: {@code 0} operation 1's
 * carrier, {@code 1} operation 2's carrier, {@code 2}/{@code 3}/{@code 4} A, B and the conjured result C, {@code 5}/{@code 6}
 * operation 4's column, {@code 7}/{@code 8} operation 6's column (A13). Operation 6 needs <b>one</b> bee here and pays
 * {@code 2^20} combs of each product entry of its species (D3); mercy pays {@code PeBeeSwarm.pe$extinctionPayout(true, rate)}
 * and drops the row (A4). There is no gate at all - pressing the same button twice is the pan nest's own reward.</p>
 *
 * <p><b>One rate in two columns.</b> The storage row is the same three-row shape the red nest uses (D5), so the single rate
 * travels in both columns: a deposit writes the same amount to both, and the growth write-back does too, which is why
 * {@link PeBeeSwarm} reads it back as {@code max(male, female)} - a row written {@code (r, r)}, {@code (r, 0)} or
 * {@code (0, r)} all mean rate {@code r}. A press that deposits a bee adds one to the rate whether it was a drone, a princess
 * or a queen.</p>
 *
 * <p><b>The arithmetic is the single rate's.</b> Growth is {@code PeBeeSwarm.pe$growthChance(true, ...)} -
 * {@code sqrt(rate) / 100} per second (A1) - and the comb payout is {@code PeBeeSwarm.pe$combAmount(true, ...)}:
 * {@code floor(sqrt(rate))} per product entry, and while the row is frozen the payout is the rate itself, which is what "平方"
 * means on this side of the panel (A5, A6).</p>
 */
public class MTEHatchParadisePort extends MTEHatchBeePort {

    /** The pan-galactic nest's nine slots: the same shape as the red one minus the mutation block slot. */
    public static final int PE_SLOT_COUNT = 9;

    private static final int PE_SLOT_DUPE_A = 5;
    private static final int PE_SLOT_DUPE_B = 6;
    private static final int PE_SLOT_SIX_A = 7;
    private static final int PE_SLOT_SIX_B = 8;

    public MTEHatchParadisePort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        super(host, PE_SLOT_COUNT, "paradise_pan", aTier, aDescription);
    }

    @Override
    public HatchRole role() {
        return HatchRole.BEE_PARADISE_PAN;
    }

    @Override
    protected boolean pe$celestial() {
        return true;
    }

    @Override
    protected int pe$dupeSlotA() {
        return PE_SLOT_DUPE_A;
    }

    @Override
    protected int pe$dupeSlotB() {
        return PE_SLOT_DUPE_B;
    }

    @Override
    protected int pe$sixSlotA() {
        return PE_SLOT_SIX_A;
    }

    @Override
    protected int pe$sixSlotB() {
        return PE_SLOT_SIX_B;
    }

    /** No mutation block slot: {@link MTEHatchBeePort}'s default of "none" stands, and A13 says the vanilla mutations need none. */
    @Override
    protected int pe$dSlot() {
        return -1;
    }

    /** Nothing on this nest is gated (D4): the ten-second counter is the red matter block's. */
    @Override
    protected boolean pe$gated(byte action) {
        return false;
    }

    /** Every type adds one to the single rate, and it is written to both columns. */
    @Override
    protected long[] pe$depositAmounts(int beeType) {
        if (beeType == PeBeeLink.PE_TYPE_DRONE || beeType == PeBeeLink.PE_TYPE_PRINCESS
            || beeType == PeBeeLink.PE_TYPE_QUEEN) {
            return new long[] { 1L, 1L };
        }
        return null;
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchParadisePort(pe$host(), mTier, mDescriptionArray);
    }
}
