package moze_intel.projecte.integration.gt;

import net.minecraft.world.World;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gtnhlanth.common.beamline.BeamInformation;
import gtnhlanth.common.beamline.BeamLinePacket;
import gtnhlanth.common.hatch.MTEHatchInputBeamline;

/**
 * Role 32 of {@link HatchRole}: the <b>sub-quark anti-quantized fixed-frequency observer</b> (亚夸克反量子化定频观测器).
 *
 * <p><b>Which GT family.</b> {@code MTEHatchInputBeamline}, the receiving half of GT:NH's beamline hatching
 * ({@code MTEHatchInputBeamline.java:16}). It is the class the four beamline hosts test with {@code instanceof} when they
 * collect a receiving hatch ({@code MTELINAC.java:221-222}, {@code MTESynchrotron.java:551-552},
 * {@code MTETargetChamber.java:121-122}), and it is the one an emitting hatch hands its packet to
 * ({@code MTEHatchOutputBeamline.java:92-93} -> {@code MTEHatchInputBeamline#setContents}, :87-99).</p>
 *
 * <p><b>Which constructor.</b> The per-block one ({@code MTEHatchInputBeamline.java:32-34}), never the registering one
 * (:28-30); the same shape {@code MTEHatchAirIntakePort} uses ({@code MTEHatchAirIntakePort.java:53-57}).</p>
 *
 * <p><b>What it does: it hands the machine the beam the registry holds, and nothing else.</b> Once per host-driven tick
 * {@link #pe$tick} copies {@link PeQuantumBeamRegistry#poll} into the inherited packet field
 * ({@code public BeamLinePacket dataPacket}, {@code MTEHatchBeamlineConnector.java:21}) or clears it. That field is read
 * straight back by the machine this port stands in: {@code MTETargetChamber#getInputInformation} (:378-385) answers the
 * packet's {@code getContent()} ({@code BeamLinePacket.java:9-15} hands the {@code BeamInformation} to
 * {@code DataPacket#getContent}, :93-95) and a zero {@code BeamInformation} when the field is null - so a machine without
 * a beam fails its recipe check instead of crashing. The port publishes nothing of its own: it has no beam to contribute,
 * and a second writer of one frequency would be a second truth about it.</p>
 *
 * <p><b>Why the host drives it.</b> GregTech ticks the MTE of the block it belongs to, never a port, so the parent's own
 * cycle - the one that would drop the packet again ({@code MTEHatchInputBeamline#moveAround}, :101-108, called only from
 * the parent's post-tick, {@code MTEHatchBeamlineConnector.java:48-59}) - never runs here. {@link #pe$tick} replaces that
 * cycle instead of supplementing it, and it writes on every tick, so no packet can survive one tick of the gate being
 * open. The field is written directly rather than through {@code MTEHatchInputBeamline#setContents} (:87-99), which is
 * the pipe transport's entry: it refuses a beam whose rate is zero and arms the one-cycle {@code delay} that only
 * {@code moveAround} ever consumes, while the chamber reads the field itself.</p>
 *
 * <p><b>The gate.</b> {@link #functional()} - the master switch and this row's own active bit
 * ({@code MTEHatchProjectEBase#pe$roleEnabled}, :804-806) - and the registry's own answer, which is {@code null} for a
 * decohered band and for a frequency without a live emitter claim ({@code PeQuantumBeamRegistry#pe$poll}). Two observers
 * tuned to one frequency therefore decohere the whole band and nothing is read back, while the claim that makes this
 * port the chamber's beamline hatch is untouched - the structure does not come and go with the beam.</p>
 */
public class MTEHatchQuantumObserverPort extends MTEHatchInputBeamline implements HatchPort {

    /** The block this port belongs to; the role switch and the frequency are read through it. */
    private final MTEHatchProjectEBase pe$host;

    public MTEHatchQuantumObserverPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // The per-block constructor of the parent, MTEHatchInputBeamline.java:32-34: no meta tile id is burned.
        super("pe.quantum_beam_observer", aTier, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.QUANTUM_BEAM_OBSERVER;
    }

    /**
     * The master switch and this row's own bit, which is the one question every port answers here
     * ({@link HatchPort#functional}): a switched-off role keeps its place in the port map and in every host list it ever
     * reached, and does nothing at all.
     */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.QUANTUM_BEAM_OBSERVER);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchQuantumObserverPort(pe$host, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the tick the host drives

    /**
     * <b>One host-driven tick of role 32:</b> the beam of this block's observer frequency, or {@code null}.
     *
     * <p><b>Called by the block.</b> {@code MTEHatchProjectEBase#onPostTick} asks the port for this every tick, next to
     * the emitter's own cycle ({@code MTEHatchQuantumEmitterPort#pe$tick}), for the reason above: GregTech ticks only the
     * block's MTE. The port installs no ticker of its own.</p>
     *
     * <p><b>No clock, no state.</b> An observer reads and pays nothing, so there is nothing to settle once per second:
     * the packet is rebuilt from the registry on every call and the field is written on every call, with no path that
     * leaves the previous packet standing. That is the whole of the "never leave a stale packet behind" rule.</p>
     */
    public void pe$tick(IGregTechTileEntity aTileEntity) {
        final MTEHatchProjectEBase host = pe$host;
        final World world = aTileEntity == null ? null : aTileEntity.getWorld();
        if (host == null || world == null || !functional()) {
            dataPacket = null;
            return;
        }
        final BeamInformation beam = PeQuantumBeamRegistry.poll(world, host.pe$beamObserverFrequency());
        dataPacket = beam == null ? null : new BeamLinePacket(beam);
    }
}
