package moze_intel.projecte.integration.gt;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.world.World;

import gtnhlanth.common.beamline.BeamInformation;

/**
 * <b>The frequency table of the quantum beam pair</b> (roles 31 and 32 of {@link HatchRole}): who is emitting on which
 * frequency, who is observing on it, and whether the band is coherent enough to carry a beam at all.
 *
 * <p><b>In memory, current save only.</b> Nothing here is written to a file, to NBT or to a config: the table describes
 * what stands in the world right now, and a claim only ever exists while the block that filed it is registered, switched
 * on and ticked. A block that is loaded again files its claim again on its own tick
 * ({@code MTEHatchProjectEBase#pe$syncQuantumBeam}), so a restarted server rebuilds exactly what it can see.</p>
 *
 * <p><b>The decoherence rule, in one sentence.</b> Two emitters on one frequency, or two observers on one frequency,
 * decohere the whole band: <em>every</em> frequency answers {@link #usable} false, and a decohered frequency carries no
 * beam - the duplication is not confined to the frequency it happened on, to one dimension or to one owner. One emitter
 * next to one observer on the same frequency is the working case, and a frequency with only one of the two sides is
 * fine: the pair is what makes a beam meaningful, the count of either side is what breaks it.</p>
 *
 * <p><b>Why the rule is not dimension-scoped.</b> A frequency is a property of the beam, not of a coordinate:
 * {@code BeamInformation} carries no dimension and no block ({@code BeamInformation.java:13-19}), a beamline hatch only
 * knows the packet it holds ({@code MTEHatchBeamlineConnector.java:21}), and the beam travels between machines of one
 * network. Two emitters tuned to one frequency are therefore one decoherence however far apart they are, which is what
 * {@link #usable(World, int)}'s contract says and what the acceptance test asserts with a duplicate in a second
 * dimension.</p>
 *
 * <p><b>The claim gate is the caller's, and it is {@code pe$roleEnabled}.</b> A claim is filed only under
 * {@code MTEHatchProjectEBase#pe$roleEnabled(HatchRole)} ({@code MTEHatchProjectEBase.java:761-763}), which folds the
 * block's active bit ({@link MTEHatchProjectEBase#pe$isOn}, :756-758) with {@link GTHatchConfig#enabled()}. Registration
 * is deliberately <em>not</em> the gate: the GUI's off is {@code PE_OP_DISABLE}, which keeps the bit in the registered set
 * and clears only the active one ({@code MTEHatchProjectEBase.java:1316-1319}, "Keep it registered: the slot stays ours"),
 * so a rule keyed on {@code pe$isRegistered} would keep counting a block the player switched off. Release is the other
 * half of the same gate: {@code PE_OP_DISABLE} and {@code PE_OP_RELEASE} both drop the claim and {@code PE_OP_ENABLE}
 * files it again, which is why the block reconciles the table from {@code pe$mutate} (:1114-1132) and once per second
 * from its own post-tick ({@code onPostTick}, :4038-4083).</p>
 *
 * <p><b>Nothing here holds a tile strongly.</b> The bands are a {@link WeakHashMap} keyed by {@link World}, each band
 * holds its claimants in a weak-backed set, and a claimant is the block object itself ({@code MetaTileEntity} overrides
 * neither {@code equals} nor {@code hashCode}, so a weak map of them is an identity map - the same idiom
 * {@code PeCelestialModules} uses at :44-55). Three consequences, and they are the reason for the design:</p>
 * <ul>
 * <li>A block whose chunk unloads becomes unreachable, its entry disappears with the next sweep, and the frequency it
 * claimed is coherent again by itself. A stale claim can therefore delay the repair until the next garbage collection,
 * but it can never poison the table for good.</li>
 * <li>A world that unloads takes its whole band with it: neither the claims nor the stored beams of that world survive in
 * the ledger, and the global decoherence answer cannot be held false by a world nobody has loaded.</li>
 * <li>An object held in the table does not keep a block alive - this class is never the reason a chunk cannot be
 * collected.</li>
 * </ul>
 *
 * <p><b>What a beam is here.</b> One {@link BeamInformation} per (world, frequency): {@link #publish} stores it and
 * {@link #poll} hands it back ({@code BeamInformation.java:13-19} is the payload {@code BeamLinePacket} wraps,
 * {@code BeamLinePacket.java:9-15}). The ledger never reads the beam - it stores the object - so this stage needs no
 * packet, no transport and no NBT: a decohered frequency simply carries nothing, and the two roles' ports read and write
 * it in the stages that follow.</p>
 *
 * <p><b>And a beam is readable only while its emitter is.</b> {@link #poll} answers the stored payload only while the same
 * frequency still carries at least one live emitter claim ({@code pe$poll}): the payload is held strongly and the claims
 * weakly, so without that rule a beam would outlive a machine that was broken, unloaded or switched off without ticking
 * again. That is a rule about a stale payload and not about coherence - the band's own answer ({@link #usable}) is
 * untouched by it.</p>
 */
public final class PeQuantumBeamRegistry {

    /** Lowest frequency a role may be tuned to; the block's own clamp ({@code MTEHatchProjectEBase#pe$clampBeamFrequency}) uses it. */
    public static final int PE_FREQUENCY_MIN = 1;
    /** Highest frequency a role may be tuned to; see {@link #PE_FREQUENCY_MIN}. */
    public static final int PE_FREQUENCY_MAX = 64;

    /**
     * The world bands, keyed by the world object and weak in it: an unloaded world takes its claims and its beams with it.
     *
     * <p>The key is typed {@code Object} because the ledger only ever needs the identity of the band's owner - the public
     * methods above pass the {@link World} they were given, and the package-private half passes whatever a test hands it
     * (see the note above those methods). Nothing here dereferences a key.</p>
     */
    private static final Map<Object, Band> PE_BANDS = new WeakHashMap<>();

    private PeQuantumBeamRegistry() {}

    // ---------------------------------------------------------------- claims

    /**
     * Files (or refreshes) this block's claim on {@code frequency} on one side of the pair. Idempotent: calling it twice
     * for one block, one frequency and one side changes nothing, so a block may call it on every reconciliation.
     *
     * <p>The caller applies the gate: file a claim only while
     * {@code MTEHatchProjectEBase#pe$roleEnabled(HatchRole)} answers true for the role the claim stands for (see the
     * class doc). A block that is merely registered, or that exists without its role being switched on, has no claim
     * here and is never counted as anybody's duplicate.</p>
     */
    public static void claim(World world, int frequency, boolean emitter, MTEHatchProjectEBase block) {
        pe$claim(world, frequency, emitter, block);
    }

    /**
     * Drops this block's claim on {@code frequency} on one side of the pair; the exact call a role needs when it is
     * switched off, released or retuned. Releasing a claim that was never filed, or has already lapsed with its block,
     * is a no-op.
     */
    public static void release(World world, int frequency, boolean emitter, MTEHatchProjectEBase block) {
        pe$release(world, frequency, emitter, block);
    }

    /**
     * Whether a beam on this frequency may exist right now: {@code false} while any frequency of the ledger carries a
     * duplicated emitter or a duplicated observer (see the class doc), {@code false} for a frequency outside
     * {@link #PE_FREQUENCY_MIN}..{@link #PE_FREQUENCY_MAX}, and {@code false} without a world to ask about.
     */
    public static boolean usable(World world, int frequency) {
        return pe$usable(world, frequency);
    }

    // ---------------------------------------------------------------- the beam slot

    /**
     * Stores the beam of this frequency, replacing the previous one; {@code null} clears the slot. Refused while the band
     * is decohered - a decohered frequency carries nothing, and a beam stored before the decoherence appeared is dropped
     * rather than left to be read back.
     */
    public static void publish(World world, int frequency, BeamInformation beam) {
        pe$publish(world, frequency, beam);
    }

    /**
     * The last beam published on this frequency of this world, or {@code null} for an empty slot, a decohered band, or a
     * frequency whose emitter claim has lapsed - see {@code pe$poll} for the liveness half of that answer.
     */
    public static BeamInformation poll(World world, int frequency) {
        return (BeamInformation) pe$poll(world, frequency);
    }

    // ---------------------------------------------------------------- the ledger, against an opaque identity
    //
    // The four methods below are the ledger itself: a claim is an identity, a beam is a payload, and a band is a world.
    // Both halves of that are opaque on purpose - the table never asks a claimant what class it is and never reads what
    // it published - which is also what lets the decoherence matrix be driven without a Forge world or a formed block (a
    // unit test has neither: see PeQuantumBeamRegistryTest). The public methods above narrow the same calls to their real
    // types; nothing else in the mod may call these.

    static void pe$claim(Object world, int frequency, boolean emitter, Object claimant) {
        if (world == null || claimant == null) return;
        if (frequency < PE_FREQUENCY_MIN || frequency > PE_FREQUENCY_MAX) return;
        pe$band(world).slot(frequency)
            .side(emitter)
            .add(claimant);
    }

    static void pe$release(Object world, int frequency, boolean emitter, Object claimant) {
        if (world == null || claimant == null) return;
        final Band band = PE_BANDS.get(world);
        if (band == null) return;
        final Frequency slot = band.frequencies.get(frequency);
        if (slot != null) {
            slot.side(emitter)
                .remove(claimant);
            if (slot.empty()) band.frequencies.remove(frequency);
        }
        if (band.empty()) PE_BANDS.remove(world);
    }

    static boolean pe$usable(Object world, int frequency) {
        if (world == null) return false;
        if (frequency < PE_FREQUENCY_MIN || frequency > PE_FREQUENCY_MAX) return false;
        return !pe$decohered();
    }

    static void pe$publish(Object world, int frequency, Object beam) {
        if (world == null) return;
        if (frequency < PE_FREQUENCY_MIN || frequency > PE_FREQUENCY_MAX) return;
        // One rule, two consequences: while the band is decohered it carries nothing, so publishing drops whatever was
        // stored and storing is refused.
        if (beam == null || pe$decohered()) {
            final Band band = PE_BANDS.get(world);
            if (band != null) {
                band.beams.remove(frequency);
                if (band.empty()) PE_BANDS.remove(world);
            }
            return;
        }
        pe$band(world).beams.put(frequency, beam);
    }

    /**
     * The stored beam of one frequency, answerable only while the same frequency still carries a live emitter claim.
     *
     * <p><b>Why a live claim is part of the answer.</b> The payload in {@code Band#beams} is a strong reference and the
     * claims beside it are weak, so the slot would otherwise outlive the machine that filled it: an emitter that is broken,
     * unloaded or switched off and never ticks again publishes no clearing value, and a reader would keep being fed by a
     * machine that no longer exists. A frequency no live emitter claims cannot carry a beam, so this method answers
     * {@code null} and drops the payload - a claim filed later publishes its own beam instead of inheriting the old one.</p>
     *
     * <p><b>Reading the weak set is the sweep.</b> {@code WeakHashMap#size} purges the entries whose key has been collected
     * before it answers, and the empty check below goes through it, so a claim that lapsed with its block counts as gone
     * rather than as an emitter that is merely quiet - which is the whole reason the claims are weak in the first place
     * (see the class doc).</p>
     */
    static Object pe$poll(Object world, int frequency) {
        if (world == null || pe$decohered()) return null;
        final Band band = PE_BANDS.get(world);
        if (band == null) return null;
        final Frequency slot = band.frequencies.get(frequency);
        if (slot == null || slot.emitters.isEmpty()) {
            // No live emitter on this frequency: the stored beam is dropped with the answer, so a block that claims the
            // frequency again has to publish before anything can be read back.
            if (band.beams.remove(frequency) != null && band.empty()) PE_BANDS.remove(world);
            return null;
        }
        return band.beams.get(frequency);
    }

    /** The band of one world, created on first use. */
    private static Band pe$band(Object world) {
        Band band = PE_BANDS.get(world);
        if (band == null) {
            band = new Band();
            PE_BANDS.put(world, band);
        }
        return band;
    }

    /**
     * Whether any frequency of any band currently carries two emitters or two observers. Iterating the bands is what
     * sweeps the weak maps, so a claimant that has been collected since it filed its claim does not count here - that
     * sweep is the reason a stale claim cannot poison the table (see the class doc).
     */
    private static boolean pe$decohered() {
        for (Band band : PE_BANDS.values()) {
            if (band.duplicated()) return true;
        }
        return false;
    }

    /** The claims and beams of one world; weak in the world through {@link #PE_BANDS}. */
    private static final class Band {

        private final Map<Integer, Frequency> frequencies = new HashMap<>();
        private final Map<Integer, Object> beams = new HashMap<>();

        private Frequency slot(int frequency) {
            Frequency slot = frequencies.get(frequency);
            if (slot == null) {
                slot = new Frequency();
                frequencies.put(frequency, slot);
            }
            return slot;
        }

        /** Whether one frequency of this band carries a duplicate; the sweep happens in the two sizes below. */
        private boolean duplicated() {
            for (Frequency slot : frequencies.values()) {
                if (slot.duplicated()) return true;
            }
            return false;
        }

        private boolean empty() {
            return frequencies.isEmpty() && beams.isEmpty();
        }
    }

    /** The two sides of one frequency: who emits on it and who observes it. Both are weak in their claimants. */
    private static final class Frequency {

        private final Set<Object> emitters = Collections.newSetFromMap(new WeakHashMap<Object, Boolean>());
        private final Set<Object> observers = Collections.newSetFromMap(new WeakHashMap<Object, Boolean>());

        private Set<Object> side(boolean emitter) {
            return emitter ? emitters : observers;
        }

        /** A duplicate is a second <em>distinct</em> claimant on one side; the weak set sweeps collected ones here. */
        private boolean duplicated() {
            return emitters.size() > 1 || observers.size() > 1;
        }

        private boolean empty() {
            return emitters.isEmpty() && observers.isEmpty();
        }
    }
}
