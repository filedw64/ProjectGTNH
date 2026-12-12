package moze_intel.projecte.integration.gt;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import tectech.mechanics.dataTransport.QuantumDataPacket;
import tectech.thing.metaTileEntity.hatch.MTEHatchDataInput;

/**
 * Role 18's port: the <b>creative computation source</b> of a formed machine, carried by the pan-galactic block only
 * ({@code MTEHatchPanGalactic.pe$supportedRoles()}).
 *
 * <p><b>Why this is a data input and not the class GT5U ships under that name.</b>
 * {@code tectech/thing/metaTileEntity/hatch/MTEHatchCreativeData.java:31} ("Debug数据仓") is an
 * {@code MTEHatchDataConnector<QuantumDataPacket>} - the <b>parent</b> of this family - and its packet never reaches a
 * machine: it is pushed down a painted data pipe ({@code MTEHatchCreativeData.moveAround} :88-100). TecTech's structure
 * element is the <b>sibling</b>: {@code TTMultiblockBase.java:2053-2058} declares {@code HatchElement.InputData} over
 * {@code MTEHatchDataInput.class} and its only writer {@code addDataInputToMachineList} (:1954-1968) dispatches on
 * {@code instanceof MTEHatchDataInput} (:1962). A hatch of <em>this</em> family is therefore collected by every machine
 * that offers the element - the quantum computer ({@code MTEQuantumComputer.java:109}), the research station
 * ({@code MTEResearchStation.java:134}), the network switch ({@code MTENetworkSwitch.java:102} / :104) and its advanced
 * variant ({@code MTENetworkSwitchAdv.java:124}) - which is exactly what a row of the role table needs.
 *
 * <p><b>The value is the block's, the port only carries it.</b> The stock hatch keeps {@code production} in a field of its
 * own and edits it in its own window ({@code MTEHatchCreativeData.java:33} and :161-169); a port is not a world tile and
 * never shows a window, and the player types the number in this mod's role panel. The number therefore lives on the block
 * ({@link MTEHatchProjectEBase#NBT_DEBUG_COMPUTATION}) and this class only copies it into a packet - so a restart, a role
 * switch and a GUI refresh all read one value, and the port has nothing of its own to persist.
 *
 * <p><b>Who ticks it, and in which order.</b> A port is never the base tile's MTE, so GregTech never ticks it: the block
 * runs {@link #pe$tick} from its own pre-tick ({@code MTEHatchProjectEBase#onPreTick}). The family's own bookkeeping runs
 * first ({@code MTEHatchDataConnector.onPostTick} :96-110: on the {@code MOVE_AT} pass - {@code CommonValues.java:24} - a
 * set packet is kept once by {@code MTEHatchDataInput.moveAround} :100-106 and dropped on the next), and the packet is
 * written back <b>after</b> it. That order is what keeps the two readers of a machine stable instead of flickering: the
 * quantum computer counts a hatch as active if {@code q != null} ({@code MTEQuantumComputer.java:297-301}) and adds
 * {@code q.getContent()} of every entry (:336-341), so an empty {@code q} on the tick the recipe is checked would drop the
 * computation for a cycle. The packet carries no trace position, so {@code contentIfNotInTrace} of the machine that owns it
 * counts it ({@code TTMultiblockBase.java:570-577} skips only packets traced through its own position).
 *
 * <p><b>Switched off means empty.</b> {@link #pe$tick} drops the pending packet and returns before either half runs, so a
 * value typed while the role was on cannot be paid out later - and the port keeps its place in {@code eInputData}, so the
 * host structure still holds ({@link HatchPort}).
 */
public class MTEHatchDebugDataPort extends MTEHatchDataInput implements HatchPort {

    /** The block this port belongs to; the role switch and the amount are read through it. */
    private final MTEHatchProjectEBase pe$host;

    public MTEHatchDebugDataPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // The per-block constructor of the parent, MTEHatchDataInput.java:45-47: no meta tile id is burned.
        super("pe.debug_data", aTier, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.DEBUG_DATA_HATCH;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.DEBUG_DATA_HATCH);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchDebugDataPort(pe$host, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the cycle the host drives

    /**
     * The family's bookkeeping and the refill of the packet, run by the block from its own <b>pre-tick</b> because
     * GregTech never ticks a port (see {@code MTEHatchProjectEBase#onPreTick} and the class doc for the order).
     *
     * <p>The write is gated on an empty {@code q} rather than on a tick counter of its own on purpose: the only thing that
     * ever empties it is {@code MTEHatchDataInput.moveAround} (:100-106), which the family calls on its {@code MOVE_AT}
     * pass only, so "refill while empty" <em>is</em> the family cadence - and it cannot drift out of phase with
     * {@code MTEHatchDataConnector.onPostTick} (:98-100 reads the server tick counter, not the tile's).</p>
     *
     * <p>The parent's {@code setActive} writes land on the host controller's tile - {@code getBaseMetaTileEntity()} is the
     * port's view, which forwards everything but the MTE slot ({@code MTEHatchProjectEBase#pe$portTileView}) - so the flag
     * belongs to the machine's own tick and is saved and restored around both halves.</p>
     */
    public void pe$tick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        if (!functional()) {
            // Switched off: drop what is pending instead of keeping it for a later switch (see the class doc).
            q = null;
            return;
        }
        final boolean wasActive = aBaseMetaTileEntity.isActive();
        super.onPostTick(aBaseMetaTileEntity, aTick);
        // setContents reads the block, never a client packet: the only writer of that value is the block's own setter.
        if (q == null) setContents(new QuantumDataPacket(pe$host.pe$debugComputation()));
        aBaseMetaTileEntity.setActive(wasActive);
    }
}
