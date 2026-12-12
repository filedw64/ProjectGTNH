package moze_intel.projecte.integration.gt;

import net.minecraftforge.fluids.FluidStack;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchReservoir;

/**
 * Role 14 of {@link HatchRole}: the <b>water intake hatch</b>, GT++'s infinite water supply
 * ({@code MTEHatchReservoir.java:15}).
 *
 * <p><b>Why a subclass of GT++'s own hatch.</b> The family is a plain input hatch - {@code MTEHatchReservoir} extends
 * {@code MTEHatchFluidGenerator} ({@code MTEHatchReservoir.java:15}), which extends {@code MTEHatchInput}
 * ({@code MTEHatchFluidGenerator.java:23}) - and every host reads it out of GT's standard
 * {@code mInputHatches}: the structure element is {@code HatchElement.InputHatch} ({@code HatchElement.java:44-48}, class
 * argument {@code MTEHatchInput.class}, {@code count()} = {@code mInputHatches.size()}) and its adder is
 * {@code MTEMultiBlockBase.addInputHatchToMachineList} ({@code MTEMultiBlockBase.java:2108-2122}, the
 * {@code instanceof MTEHatchInput} at :2115). A subclass passes every one of those checks, so nothing in GT++ has to be
 * told this mod exists.</p>
 *
 * <p><b>Which constructor.</b> The per-block one ({@code MTEHatchReservoir.java:21-24}), never the registering
 * {@code (ID, name, nameRegional, tier)} (:17-19) which would burn a meta tile id on a block that is never placed. The
 * payload is the parent's own and stays the parent's: water (:39-42), 2,000,000,000 L per cycle (:44-47), a cycle every
 * 100 ticks (:49-52) and a capacity of 2,000,000,000 L (:54-57), i.e. one cycle fills the tank.</p>
 *
 * <p><b>The tick is the host's, not the port's.</b> A port is not a world tile: GregTech ticks the MTE of the block and
 * nothing else, so {@code MTEHatchFluidGenerator.onPostTick} (:86-102) would never run for this object and the tank would
 * stay empty for good - silently, without an error. The block therefore calls {@link #onPostTick} once per tick from its
 * own {@code onPostTick} while the role is on (see {@code MTEHatchProjectEBase#onPostTick}), which is exactly the moment
 * GregTech would have chosen for a stock reservoir.</p>
 *
 * <p><b>The role switch is the gate, and it keeps the water.</b> Switched off, the port stops where a stock reservoir that
 * has just been wrenched out stands: no progress, no fill, and the water already in the tank stays ({@link #functional()}).
 * Switching it back on continues at the next cycle - no rescan, no tick reset, and nothing is moved or voided on the way.
 * The port keeps its place in {@code mInputHatches} either way, which is what keeps the structure intact when a player
 * flips a switch.</p>
 *
 * <p><b>The active flag of the host is not the port's to write.</b> The parent sets {@code setActive} on the tile it is
 * handed (:88-93) - for a stock hatch that is the hatch's own block, for a port it is the <em>host controller's</em>
 * base tile, whose active flag drives the machine's own "working" overlay. Every write is undone after the parent's
 * pass, so a machine wearing this port shows exactly the state its own tick set.</p>
 *
 * <p><b>Persistence is the host's.</b> A port is not a world tile, so no vanilla or GT NBT path saves it. The block writes
 * this port into its own compound ({@link MTEHatchProjectEBase#NBT_RESERVOIR}) through the parent's own
 * {@code saveNBTData}/{@code loadNBTData} chain, which carries the water ({@code MTEBasicTank.java:71-78}, key
 * {@code "mFluid"}) and the progress counters ({@code MTEHatchFluidGenerator.java:203-214}, keys {@code "mProgresstime"} /
 * {@code "mMaxProgresstime"}) unchanged.</p>
 */
public class MTEHatchReservoirPort extends MTEHatchReservoir implements HatchPort {

    /** The block this port belongs to; the role switch is read through it. */
    private final MTEHatchProjectEBase pe$host;

    public MTEHatchReservoirPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // The per-block constructor of the parent, MTEHatchReservoir.java:21-24: no meta tile id is registered for a block
        // that is never placed.
        super("pe.water_intake", aTier, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.WATER_INTAKE;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.WATER_INTAKE);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchReservoirPort(pe$host, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the role switch, on the read side

    /**
     * The tank is what a host reads to feed a recipe ({@code GTRecipe.java:1141}: {@code inputHatch.getFillableStack()},
     * and the same call in the drain path), so this is where "switched off" has to be visible: off answers {@code null},
     * i.e. the machine sees a hatch with an empty tank and consumes nothing from it. Nothing is touched on the way - the
     * water stays in {@link #mFluid} ({@code MTEBasicTank.java:108-112}) and comes back the moment the role is switched on
     * again, with no tick and no rescan. Same shape as the read gate of {@code MTEHatchDataAccessPort
     * #getAssemblyLineRecipes}, and the port keeps its place in {@code mInputHatches} either way.
     */
    @Override
    public FluidStack getFillableStack() {
        return functional() ? super.getFillableStack() : null;
    }

    // ---------------------------------------------------------------- the tick the host drives

    /**
     * One tick of the parent's own cycle ({@code MTEHatchFluidGenerator.onPostTick} :86-102), called by the block because
     * GregTech never ticks a port.
     *
     * <p>The parent's {@code setActive} writes are undone: the tile handed in is the host controller's, not a hatch block,
     * and its active flag belongs to the machine's own tick ({@code MTEMultiBlockBase.java:617}). Nothing else of the
     * parent's pass is touched - the progress counter, the {@code isAllowedToWork} gate and the fill itself
     * ({@code addFluidToHatch} :127-142) run exactly as they do on a placed hatch.</p>
     */
    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        if (!functional()) {
            // "Switched off" means "does nothing": no cycle progress and no water, exactly like a stock reservoir whose
            // machine is not allowed to work (the parent's own reset, :88-91). The tank is left as it is.
            mProgresstime = 0;
            mMaxProgresstime = 0;
            return;
        }
        final boolean wasActive = aBaseMetaTileEntity.isActive();
        super.onPostTick(aBaseMetaTileEntity, aTick);
        aBaseMetaTileEntity.setActive(wasActive);
    }
}
