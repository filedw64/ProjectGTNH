package moze_intel.projecte.integration.gt;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import tectech.thing.metaTileEntity.hatch.MTEHatchWirelessComputationOutput;

/**
 * Role 17 of {@link HatchRole}: the <b>cloud computing data server hatch</b>, TecTech's wireless computation output
 * ({@code MTEHatchWirelessComputationOutput.java:11}).
 *
 * <p><b>Why a subclass of TecTech's own hatch.</b> The quantum computer keeps two lists and dispatches on the concrete
 * family: {@code private final ArrayList<MTEHatchWirelessComputationOutput> eWirelessComputationOutputs}
 * ({@code MTEQuantumComputer.java:78}) and the family list {@code eOutputData} it inherits
 * ({@code TTMultiblockBase.java:135}). Both are written by the one public adder,
 * {@code addWirelessDataOutputToMachineList} ({@code MTEQuantumComputer.java:500-516}), whose
 * {@code instanceof MTEHatchWirelessComputationOutput} (:508) is the slot's whole test - it is the adder of the machine's
 * own hatch element (:604-614, {@code mteClasses} = that class, {@code count()} = the private list's size) and it adds to
 * both lists in one expression (:512-513). A subclass passes it, so TecTech writes its own fields.</p>
 *
 * <p><b>Which constructor.</b> The per-block one ({@code MTEHatchWirelessComputationOutput.java:18-21}), never the
 * registering one (:13-16). The port is not an inventory hatch (the connector's slot count is 0,
 * {@code MTEHatchDataConnector.java:47-49}) and has no face of its own: {@code isOutputFacing} and {@code canConnectData}
 * are false (:29-31, :39-41), exactly as on the stock block.</p>
 *
 * <p><b>Both tick halves belong to the host, and they are two halves of one cycle.</b> The packet is uploaded in
 * {@code onPreTick} while {@code q} is still set ({@code MTEHatchWirelessComputationOutput.java:43-53}: server side and
 * {@code q != null} -> {@code WirelessComputationPacket.uploadData} for the machine's owner), and the family clears
 * {@code q} again in {@code onPostTick} ({@code MTEHatchDataConnector.java:96-110}; the machine hands the packet over in
 * {@code outputAfterRecipe_EM}, {@code MTEQuantumComputer.java:349-351}). Neither half runs by itself for a port - a port
 * is not a world tile - so the block runs both from its own pre-tick, upload first (see {@link #pe$tick} for why that hook
 * and that order, and {@code MTEHatchProjectEBase#onPreTick} for the call).</p>
 *
 * <p><b>Why {@link #moveAround} only clears.</b> The family's post-tick calls {@code moveAround} to hand the packet down a
 * data pipe ({@code MTEHatchDataOutput.java:104-120}), and that walk starts from {@code getBaseMetaTileEntity()}: for a
 * port that is the <em>host controller's</em> tile, so it would look at whatever sits in front of the machine and could
 * deliver the computer's packet to a second, unintended consumer. A wireless output has no wire route at all
 * ({@code canConnectData} false, :39-41), and the packet is consumed by the upload above, so the only thing the port has to
 * do here is what the rest of that method does anyway: forget the packet.</p>
 *
 * <p><b>The role switch stops the cycle at once.</b> Switched off, no upload happens ({@link #pe$tick} asks
 * {@link #functional()} before either half runs) and the pending packet is dropped instead of being kept for the day the
 * switch goes back on - a computation that was produced while the role was off must not be uploaded later under a
 * different tick. The port keeps its place in both lists, so the machine's structure holds ({@link HatchPort}).</p>
 *
 * <p><b>No configuration surface.</b> The stock hatch has no filter and no switch of its own: it uploads whatever the
 * machine computes, and the "wireless" half of the name only says which route it takes. There is nothing for a player to
 * configure, which is why this port adds no field and no window - the same argument as {@code MTEHatchUncertaintyPort}.</p>
 *
 * <p><b>Persistence.</b> The block writes this port into its own compound
 * ({@link MTEHatchProjectEBase#NBT_CLOUD_SERVER}) through the parent's chain: the packet ({@code "eDATA"}) and the routing
 * id ({@code "eID"}, {@code MTEHatchDataConnector.java:76-91}) plus the requested computation ({@code "comp"},
 * {@code MTEHatchDataOutput.java:67-78}).</p>
 */
public class MTEHatchWirelessOutputPort extends MTEHatchWirelessComputationOutput implements HatchPort {

    /** The block this port belongs to; the role switch is read through it. */
    private final MTEHatchProjectEBase pe$host;

    public MTEHatchWirelessOutputPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // The per-block constructor of the parent, MTEHatchWirelessComputationOutput.java:18-21: no meta tile id is burned.
        super("pe.cloud_server", aTier, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.CLOUD_SERVER;
    }

    /** A port whose role is switched off keeps its place in the machine lists and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.CLOUD_SERVER);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchWirelessOutputPort(pe$host, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the cycle the host drives

    /**
     * The whole cycle of the family, run by the block from its own <b>pre-tick</b> because GregTech never ticks a port
     * (see {@code MTEHatchProjectEBase#onPreTick}): the upload of {@code MTEHatchWirelessComputationOutput.onPreTick}
     * (:43-53) first, then the clearing of {@code MTEHatchDataConnector.onPostTick} (:96-110) - one {@code MOVE_AT = 4}
     * cadence, {@code CommonValues.java:24} - in that order.
     *
     * <p><b>Why both halves in one place, and why in this order.</b> The family splits one cycle across two hooks of the
     * same tick, and a port cannot rely on that split: the machine hands a packet over from its <em>own</em> post-tick
     * ({@code MTEQuantumComputer.outputAfterRecipe_EM} :349-351), which for this block runs <em>before</em> any port drive
     * inside that same post-tick. Driving the upload in the pre-tick and the clearing in the post-tick would therefore let
     * the clearing drop a packet that was produced moments earlier and had never been uploaded - and since the machine
     * produces exactly one packet per 20-tick cycle (:307), a machine whose cycle happens to line up with the clearing tick
     * would upload nothing at all, forever. Upload-then-clear in the pre-tick guarantees that every packet the machine
     * hands over is uploaded at least once before the family forgets it, and keeps the "stop within 20 ticks once the
     * machine stops" behaviour of the parent unchanged.</p>
     *
     * <p>The parent's {@code setActive} writes are undone for the same reason as on every port of this line: the tile
     * handed in is the host controller's, and its active flag belongs to the machine's own tick.</p>
     */
    public void pe$tick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        if (!functional()) {
            // Switched off: drop what is pending instead of keeping it for a later switch. A computation produced while
            // the role was off must never be uploaded afterwards (see the class doc).
            q = null;
            return;
        }
        final boolean wasActive = aBaseMetaTileEntity.isActive();
        super.onPreTick(aBaseMetaTileEntity, aTick);
        super.onPostTick(aBaseMetaTileEntity, aTick);
        aBaseMetaTileEntity.setActive(wasActive);
    }

    /**
     * Only forgets the packet - never walks a data pipe. See the class doc: the walk of
     * {@code MTEHatchDataOutput.moveAround} (:104-120) would start at the host controller's front face, which is not this
     * hatch's route, and a wireless output is not a wire at all ({@code canConnectData} false, :39-41).
     */
    @Override
    public void moveAround(IGregTechTileEntity aBaseMetaTileEntity) {
        q = null;
    }
}
