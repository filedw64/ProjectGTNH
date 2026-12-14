package moze_intel.projecte.integration.gt;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import tectech.thing.metaTileEntity.hatch.MTEHatchWirelessComputationInput;

/**
 * Role 16 of {@link HatchRole}: the <b>cloud computing client hatch</b>, TecTech's wireless computation input
 * ({@code MTEHatchWirelessComputationInput.java:40-42}).
 *
 * <p><b>Why a subclass of TecTech's own hatch.</b> The hosts collect this family through TecTech's own adder,
 * {@code addDataInputToMachineList} ({@code TTMultiblockBase.java:1954-1968}), whose whole slot test is
 * {@code instanceof MTEHatchDataInput} (:1962); the element is TecTech's own
 * {@code HatchElement.InputData} (:2053-2058, {@code mteClasses} = that class, {@code count()} = {@code eInputData.size()})
 * and the machines that offer it are the quantum computer ({@code MTEQuantumComputer.java:109}), the research station
 * ({@code MTEResearchStation.java:134}), the network switch ({@code MTENetworkSwitch.java:102} / :104) and its advanced
 * variant ({@code MTENetworkSwitchAdv.java:124}). A subclass of that family passes the test, so TecTech writes its own
 * field and this mod never touches a list.</p>
 *
 * <p><b>Which constructor.</b> The per-block one ({@code MTEHatchWirelessComputationInput.java:50-52}), never the
 * registering one (:46-48), exactly like {@link MTEHatchWirelessOutputPort}. The hatch has no inventory
 * ({@code MTEHatchDataConnector.java:47-49} passes a slot count of {@code 0}) and no face of its own:
 * {@code isDataInputFacing} and {@code canConnectData} are false (:68-75), which is what makes it wireless rather than a
 * data pipe.</p>
 *
 * <p><b>The amount is the block's, not the port's.</b> The stock hatch keeps {@code requiredComputation} as a field of
 * its own ({@code :43}, default {@code 10000}) and edits it through its own GUI text field ({@code :183-198}) or a data
 * stick ({@code :143-161}). A port is not a world tile and never shows a window, so the value lives on the block
 * ({@link MTEHatchProjectEBase#NBT_REQUIRED_COMPUTATION}, range
 * {@link MTEHatchProjectEBase#PE_COMPUTATION_MIN}..{@link MTEHatchProjectEBase#PE_COMPUTATION_MAX}) and the port copies it
 * into the inherited field immediately before every download - the parent's {@code onPreTick} reads that field and
 * nothing else ({@code :78-88}). Editing therefore reaches the tick it is meant for, and a restart cannot disagree: the
 * block is the only writer of the value that matters.</p>
 *
 * <p><b>Both tick halves belong to the host, and the order between them is the whole point.</b> The family downloads in
 * {@code onPreTick} while {@code q == null} ({@code MTEHatchWirelessComputationInput.java:78-88}) and forgets the packet
 * again in {@code onPostTick} ({@code MTEHatchDataConnector.java:96-110}: on the {@code MOVE_AT} cadence,
 * {@code CommonValues.java:24}, a set packet is handed to {@code moveAround}, and {@code MTEHatchDataInput.moveAround}
 * :100-106 keeps it for one pass and drops it on the next). A port is never ticked by GregTech, so the block runs both
 * halves from its own pre-tick ({@link #pe$tick}, called by {@code MTEHatchProjectEBase#onPreTick}).</p>
 *
 * <p><b>Why the bookkeeping runs first and the download last.</b> Driving the family's post-tick here means the
 * keep-or-forget decision of a tick uses the packet as it is <em>before</em> this tick's download, which is exactly what
 * a stock hatch sees across its own pre/post-tick boundary in one pass: a freshly downloaded packet is therefore never
 * the one that pass counts down, and it always gets its full window instead of losing one of the two passes to a clear
 * that would run moments later in the same call. The download is last for the second reason: the value has to come from
 * the block's getter (<code>requiredComputation = pe$host.pe$requiredComputation()</code>) and by then it is the value of
 * this tick.</p>
 *
 * <p><b>The role switch stops the download at once.</b> Switched off, {@link #pe$tick} drops the pending packet and
 * returns before either half runs - a computation that was requested while the role was on must not be collected later
 * under a different tick - and the port keeps its place in {@code eInputData}, so the host structure still holds
 * ({@link HatchPort}).</p>
 *
 * <p><b>One cloud slot per block.</b> On a TecTech machine the {@code InputData} element is offered <b>before</b> every
 * other cloud element ({@code MTEQuantumComputer.java:105-111}: {@code InputData} at :109, the wireless output at :111),
 * so a block that has both cloud roles switched on would fill the input slot with this port and lose its upload port.
 * The server role therefore keeps the slot when both are registered
 * ({@link HatchRoles#pe$cloudClientSlot(MTEHatchProjectEBase)}): the pair belongs on two blocks.</p>
 */
public class MTEHatchWirelessInputPort extends MTEHatchWirelessComputationInput implements HatchPort {

    /** The block this port belongs to; the role switch and the requested computation are read through it. */
    private final MTEHatchProjectEBase pe$host;

    public MTEHatchWirelessInputPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // The per-block constructor of the parent, MTEHatchWirelessComputationInput.java:50-52: no meta tile id is burned.
        super("pe.cloud_client", aTier, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.CLOUD_CLIENT;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.CLOUD_CLIENT);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchWirelessInputPort(pe$host, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the cycle the host drives

    /**
     * The whole cycle of the family, run by the block from its own <b>pre-tick</b> because GregTech never ticks a port
     * (see {@code MTEHatchProjectEBase#onPreTick}): the family's bookkeeping and forgetting of an old packet
     * ({@code MTEHatchDataConnector.onPostTick} :96-110) first, then the amount this block asks for, then the download of
     * {@code MTEHatchWirelessComputationInput.onPreTick} (:78-88) - one {@code MOVE_AT = 4} cadence,
     * {@code CommonValues.java:24}. The class doc has the reasoning for both the split and the order.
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
        // The block is the owner of the value; the inherited field is only the value the parent's download reads.
        requiredComputation = pe$host.pe$requiredComputation();
        super.onPreTick(aBaseMetaTileEntity, aTick);
        aBaseMetaTileEntity.setActive(wasActive);
    }
}
