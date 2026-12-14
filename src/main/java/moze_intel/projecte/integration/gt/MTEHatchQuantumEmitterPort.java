package moze_intel.projecte.integration.gt;

import java.util.UUID;

import net.minecraft.world.World;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gtnhlanth.common.beamline.BeamInformation;
import gtnhlanth.common.hatch.MTEHatchOutputBeamline;
import moze_intel.projecte.utils.NetworkEmcHelper;

/**
 * Role 31 of {@link HatchRole}: the <b>sub-quark hyper-quantized fixed-frequency emitter</b> (亚夸克超量子化定频发射器).
 *
 * <p><b>Which GT family.</b> {@code MTEHatchOutputBeamline}, the emitting half of GT:NH's beamline hatching
 * ({@code MTEHatchOutputBeamline.java:16}). The two beamline hatches are what the four beamline hosts collect - they test
 * {@code instanceof} against these two classes only ({@code MTESourceChamber.java:182-183},
 * {@code MTELINAC.java:221-222} and :234-235, {@code MTESynchrotron.java:551-552} and :564-565,
 * {@code MTETargetChamber.java:121-122}) - so a role that ever has to be seen by one of those machines has to be of that
 * family and not of a family of its own. This row emits, which is the output side
 * ({@code MTEHatchOutputBeamline.java:92-93} hands its packet on to a {@code MTEHatchInputBeamline}).</p>
 *
 * <p><b>Which constructor.</b> The per-block one ({@code MTEHatchOutputBeamline.java:30-32}), never the registering one
 * (:26-28) - the same shape {@code MTEHatchAirIntakePort} uses ({@code MTEHatchAirIntakePort.java:53-57}), so a port
 * burns no meta tile id and can never be placed as a block.</p>
 *
 * <p><b>What this class does now.</b> Once per host-driven tick it publishes one {@link BeamInformation} into
 * {@link PeQuantumBeamRegistry} (see {@link #pe$tick}), or publishes {@code null} so nothing stale is read back, and once
 * per second it settles the EMC bill that buys the beam ({@link #pe$settle}). The parent's own packet
 * ({@code BeamLinePacket dataPacket}, {@code MTEHatchBeamlineConnector.java:21}) stays empty on purpose: in this stage the
 * beam travels through the registry, which is the only channel the observer of role 32 reads, and a second transport
 * would be a second truth about the same beam.</p>
 */
public class MTEHatchQuantumEmitterPort extends MTEHatchOutputBeamline implements HatchPort {

    /**
     * How many ticks one settled bill buys: 20, i.e. one second. The beam is published every tick, the price is paid once
     * per second, and this is the only clock in this class - see {@link #pe$tick} for why the two are different.
     */
    public static final int PE_BILL_INTERVAL_TICKS = 20;

    /** The block this port belongs to; the role switch and the parameters are read through it. */
    private final MTEHatchProjectEBase pe$host;

    /** The tick of the last settled bill, or {@link Long#MIN_VALUE} while this port has never settled one. */
    private long pe$billTick = Long.MIN_VALUE;

    /** Whether the last settled bill was paid, i.e. whether the beam of the current second may exist. */
    private boolean pe$billPaid;

    /** The frequency this port last published a beam on, or {@code -1} while it holds no slot; see {@link #pe$publish}. */
    private int pe$publishedFrequency = -1;

    public MTEHatchQuantumEmitterPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // The per-block constructor of the parent, MTEHatchOutputBeamline.java:30-32: no meta tile id is burned.
        super("pe.quantum_beam_emitter", aTier, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.QUANTUM_BEAM_EMITTER;
    }

    /**
     * The same gate every port answers with: the master switch and this row's own bit
     * ({@code MTEHatchProjectEBase#pe$roleEnabled}, :802-804). A switched-off role keeps its place in the port map and in
     * any host list it ever reaches, and does nothing (see {@link HatchPort}).
     */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.QUANTUM_BEAM_EMITTER);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchQuantumEmitterPort(pe$host, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the tick the host drives

    /**
     * <b>One host-driven tick of role 31:</b> publish the beam of this block's frequency, or publish {@code null} so the
     * registry holds nothing a reader could mistake for a live beam.
     *
     * <p><b>Why the host drives it.</b> GregTech ticks the MTE of the block and never a port, which is why
     * {@code MTEHatchProjectEBase#onPostTick} runs the cycles of every port that has one
     * ({@code MTEHatchAirIntakePort#onPostTick} is called the same way, :4310-4311). This method is that call's other
     * half; it installs no ticker of its own.</p>
     *
     * <p><b>The three gates, in this order.</b> {@link #functional()} - the role is switched on at all
     * ({@code MTEHatchProjectEBase#pe$roleEnabled}, :802-804); {@link PeQuantumBeamRegistry#usable} - no frequency of the
     * save carries a duplicated emitter or observer, which decoheres the whole band; and the bill of the current second
     * ({@link #pe$settle}). Any of the three failing publishes {@code null}: a beam that was stored before the gate closed
     * is dropped rather than left to be read back, which is the same rule
     * {@link PeQuantumBeamRegistry#publish} applies to a decohered band.</p>
     *
     * <p><b>Every tick, but one price per second.</b> The registry slot is what a receiving machine reads, so it is
     * refreshed on every tick - a slot written once per second would be empty for the other nineteen. The bill is not a
     * per-tick quantity and is not charged per tick: {@link #pe$settle} runs once per
     * {@link #PE_BILL_INTERVAL_TICKS} ticks and what it decided stays in force for the whole second, which is exactly the
     * "one second of beam, one bill" the formula in {@code PeQuantumBeam#pe$emcBill} describes.</p>
     */
    public void pe$tick(IGregTechTileEntity aTileEntity, long aTick) {
        final MTEHatchProjectEBase host = pe$host;
        final World world = aTileEntity == null ? null : aTileEntity.getWorld();
        if (host == null || world == null) {
            pe$billPaid = false;
            pe$publish(world, -1, null);
            return;
        }
        final int frequency = host.pe$beamFrequency();
        if (!functional() || !PeQuantumBeamRegistry.usable(world, frequency)) {
            // Switched off, or the band is decohered: nothing is emitted and nothing is charged. The claim itself is the
            // block's business and is not touched here (pe$syncQuantumBeam owns it) - the frequency keeps being claimed
            // while the role is on, and only the beam is withheld.
            pe$billPaid = false;
            pe$publish(world, frequency, null);
            return;
        }
        if (pe$billTick == Long.MIN_VALUE || aTick < pe$billTick
            || aTick - pe$billTick >= PE_BILL_INTERVAL_TICKS) {
            pe$settle(aTileEntity, aTick);
        }
        if (!pe$billPaid) {
            // A second the owner could not pay for: the claim stays, the beam does not exist. The next settle may well
            // succeed, so this is not a latch - it is re-decided every second.
            pe$publish(world, frequency, null);
            return;
        }
        pe$publish(
            world,
            frequency,
            new BeamInformation(
                host.pe$beamEffectiveEnergyKeV(),
                PeQuantumBeam.PE_BEAM_RATE,
                host.pe$beamParticleId(),
                host.pe$beamFocus()));
    }

    // ---------------------------------------------------------------- the bill

    /**
     * <b>Charges one second of beam to the block owner's EMC</b> and remembers whether it was paid.
     *
     * <p>The price is {@code MTEHatchProjectEBase#pe$beamEmcBill()} - the one method the beam and the bill are both built
     * from - and the account is the owner's transmutation EMC: {@link NetworkEmcHelper#deductNetworkEMC} reads and debits
     * that pool by owner UUID, through the online player's own {@code Transmutation} properties
     * ({@code NetworkEmcHelper.java:58-69}) or, for a player who is offline, straight through the save's
     * {@code playerdata/<uuid>.dat} ({@code NetworkEmcHelper.java:71-89}), whose cache it invalidates afterwards
     * (:82). A missing or zero balance answers {@code false} and nothing is written.</p>
     *
     * <p><b>The unit is EMC and never EU.</b> This mod also has an owner-keyed <em>EU</em> pool, and it is used elsewhere
     * on purpose ({@code WirelessNetworkManager.getUserEU}, {@code PeBigRecipeHelper.java:111};
     * {@code PeWirelessPrepayment.java:26-32} withdraws from it) - it is not this bill's account, and substituting it would
     * let a beam be bought with a currency the formula does not name.</p>
     *
     * <p><b>An owner that cannot be resolved pays nothing.</b> A block with no owner UUID (a creative placed one, or a
     * tile whose owner tag is gone) has no account to bill; the beam is withheld rather than given away, which is the same
     * answer an unpayable second gets.</p>
     */
    private void pe$settle(IGregTechTileEntity aTileEntity, long aTick) {
        pe$billTick = aTick;
        final UUID owner = aTileEntity == null ? null : aTileEntity.getOwnerUuid();
        if (owner == null) {
            pe$billPaid = false;
            return;
        }
        final int bill = pe$host.pe$beamEmcBill();
        // A beam that costs nothing (impossible with the ranges in force, since both factors are at least 1) must not be
        // refused by a debit of 0: deductNetworkEMC would answer true for it anyway, but the guard keeps the intent plain.
        pe$billPaid = bill <= 0 || NetworkEmcHelper.deductNetworkEMC(owner.toString(), bill);
    }

    // ---------------------------------------------------------------- the slot

    /**
     * Writes one frequency's slot in {@link PeQuantumBeamRegistry} and clears the frequency this port published before, so
     * a retune cannot leave a live beam behind on the old frequency. The registry itself drops a beam whose band
     * decoheres ({@link PeQuantumBeamRegistry#publish}), which is why the clearing here is about retuning only.
     *
     * <p>No world reference is remembered past this call: the band of a world is weak in that world
     * ({@link PeQuantumBeamRegistry}), and a port that kept one would be the reason a dimension could not unload. A world
     * that does unload takes its whole band with it, so the stale frequency of a previous world needs no clearing at
     * all.</p>
     */
    private void pe$publish(World world, int frequency, BeamInformation beam) {
        if (world == null) {
            pe$publishedFrequency = -1;
            return;
        }
        if (pe$publishedFrequency >= 0 && pe$publishedFrequency != frequency) {
            PeQuantumBeamRegistry.publish(world, pe$publishedFrequency, null);
        }
        PeQuantumBeamRegistry.publish(world, frequency, beam);
        pe$publishedFrequency = beam == null ? -1 : frequency;
    }
}
