package moze_intel.projecte.integration.gt;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;

/**
 * {@link HatchRole#BEE_EDEN_RED}: the red matter block's <b>Eden - Humming Swarm</b> nest (伊甸园·嗡嗡蜂群) - the ten real
 * slots, the six tabs and the three-row population behind them. Carried by {@code MTEHatchRedMatterUltimate} alone and
 * private ({@code HatchRole.Target#PRIVATE_BEE_WORLD} has no host), so nothing here enters a GT list and the panel switch is
 * the only way on.
 *
 * <p><b>What this subclass answers, and the other one does not.</b> Ten slots, so the breeding row has the mutation block
 * slot D: {@code 0} operation 1's carrier, {@code 1} operation 2's carrier, {@code 2}/{@code 3}/{@code 4} A, B and the
 * conjured result C, {@code 5} the mutation block (D7), {@code 6}/{@code 7} operation 4's column, {@code 8}/{@code 9}
 * operation 6's column. A <b>pair</b> is what operation 6 needs here - the drone in 8 and the princess in 9 - and it pays
 * {@code 2^10} combs of each product entry of the <b>princess slot's</b> species (D3). Extinction pays nothing at all (A4).</p>
 *
 * <p><b>The arithmetic is the pair's.</b> The growth chance is {@code PeBeeSwarm.pe$growthChance(false, male, female)} - the
 * {@code log10(1 + min(male, female)) / 100} branch (A1) - and a hit adds one to one column, chosen by a second draw. The
 * comb payout is {@code PeBeeSwarm.pe$combAmount(false, ...)}: {@code floor(sqrt(male + female))} per product entry, and
 * exactly double that while the row is frozen (A5, A6).</p>
 *
 * <p><b>The 10-second gate is this block's alone.</b> Operations 1, 2, 3's confirm, 4's evolve and 6 share one counter
 * (D4); the tabs and the selectors do not, and neither do the two actions that only move bees or rows around - sending into
 * the population, freezing a row, extinction - because none of them creates anything.</p>
 */
public class MTEHatchEdenPort extends MTEHatchBeePort {

    /** The red matter nest's ten slots: two gene carriers, the breeding row with D, and the two columns of two. */
    public static final int PE_SLOT_COUNT = 10;

    /** {@code 4A}, the bee "swarms evolve" copies and "send to the world" deposits. */
    private static final int PE_SLOT_DUPE_A = 6;
    private static final int PE_SLOT_DUPE_B = 7;
    /** {@code 6A}, the drone of operation 6's pair. */
    private static final int PE_SLOT_SIX_A = 8;
    /** {@code 6B}, the princess of operation 6's pair: its species is the one the kill pays out. */
    private static final int PE_SLOT_SIX_B = 9;
    /** {@code D}, the mutation block slot the breeding row has here and the pan nest does not (A13). */
    private static final int PE_SLOT_D = 5;

    public MTEHatchEdenPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        super(host, PE_SLOT_COUNT, "eden_red", aTier, aDescription);
    }

    @Override
    public HatchRole role() {
        return HatchRole.BEE_EDEN_RED;
    }

    @Override
    protected boolean pe$celestial() {
        return false;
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

    @Override
    protected int pe$dSlot() {
        return PE_SLOT_D;
    }

    /** One global gate over operations 1, 2, 5, 7 and 12 - and over nothing else (D4). */
    @Override
    protected boolean pe$gated(byte action) {
        return action == PE_BEE_ACT_PURIFY || action == PE_BEE_ACT_MODIFY_APPLY || action == PE_BEE_ACT_EQUIVALIZE
            || action == PE_BEE_ACT_DUPLICATE || action == PE_BEE_ACT_KILL_SIX;
    }

    /** A drone adds one male, a princess one female, a queen both - a queen is a mated female (A2). */
    @Override
    protected long[] pe$depositAmounts(int beeType) {
        if (beeType == PeBeeLink.PE_TYPE_DRONE) return new long[] { 1L, 0L };
        if (beeType == PeBeeLink.PE_TYPE_PRINCESS) return new long[] { 0L, 1L };
        if (beeType == PeBeeLink.PE_TYPE_QUEEN) return new long[] { 1L, 1L };
        return null;
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchEdenPort(pe$host(), mTier, mDescriptionArray);
    }
}
