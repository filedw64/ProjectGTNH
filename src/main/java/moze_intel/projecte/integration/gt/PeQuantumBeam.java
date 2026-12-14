package moze_intel.projecte.integration.gt;

/**
 * <b>The arithmetic of the quantum beam pair</b> (roles 31 and 32 of {@link HatchRole}): which GT particle a selector
 * stands for, how much energy that particle lets through, and what one second of the resulting beam costs in EMC.
 *
 * <p><b>Why this class is a separate, dependency free one.</b> GT is {@code compileOnly} here
 * ({@code dependencies.gradle:31}) and JUnit is a test-only dependency the other way round ({@code dependencies.gradle:39}),
 * so a class that names a {@code gregtech} or {@code gtnhlanth} type can never be exercised by a test in this repository -
 * loading it would need the whole mod on the test classpath. Everything in this file is therefore plain {@code int}
 * arithmetic over numbers that come from two places only: GT's particle table (cited below) and this mod's own parameter
 * clamps ({@code MTEHatchProjectEBase#pe$clampBeamEnergy} and its two siblings). The block, the port and the GUI keep the
 * GT types; the numbers they mean are decided here, once, and {@code PeQuantumBeamTest} pins them.</p>
 *
 * <p><b>One computation, two consumers.</b> The effective energy of a beam ({@link #pe$effectiveEnergyKeV}) is computed in
 * exactly one place, and the EMC bill ({@link #pe$emcBill}) is a function of it: the beam the emitter publishes and the
 * bill the owner pays are therefore never two numbers that can drift apart, and neither of them re-derives the other's
 * input.</p>
 */
public final class PeQuantumBeam {

    /**
     * The rate every beam of role 31 carries, as {@code BeamInformation}'s second constructor argument
     * ({@code BeamInformation.java:13-19}). A constant and not a parameter: the row is <em>fixed frequency</em>, and a
     * rate no machine can change is what keeps the packet comparable between two blocks.
     */
    public static final int PE_BEAM_RATE = 20;

    /**
     * The particle ids of GT:NH's {@code Particle} enum as this build of GT declares them - the enum's ordinals, which is
     * what {@code BeamInformation} resolves the id with ({@code Particle.values()[particleId]},
     * {@code BeamInformation.java:17-18}).
     *
     * <p>Read off {@code Particle.java:7-11} of GT 5.09.51.482, the version {@code dependencies.gradle:31} compiles
     * against: {@code ELECTRON} 0, {@code PHOTON} 1, {@code NEUTRON} 2, {@code PROTON} 3, {@code ALPHA} 4. The ids are
     * ordinals, not a stable wire format: a later GT that inserts a row would move every id above it, which is why they
     * are spelled out here once instead of being counted at a call site.</p>
     */
    public static final int PE_PARTICLE_ELECTRON = 0;
    public static final int PE_PARTICLE_PHOTON = 1;
    public static final int PE_PARTICLE_NEUTRON = 2;
    public static final int PE_PARTICLE_PROTON = 3;
    public static final int PE_PARTICLE_ALPHA = 4;

    /**
     * How many states role 31's particle selector has: the four particles a source chamber can actually feed, in the order
     * the selector steps through them - electron, neutron, proton, alpha.
     *
     * <p>The photon is deliberately not one of them. It is the toggle beside the selector
     * ({@code MTEHatchProjectEBase#pe$beamPhotonMode()}), and while that toggle is on it overrides whatever the selector
     * says - see {@link #pe$particleId(int, boolean)}. A selector state that could be "photon" as well would leave two
     * fields that both claim the beam's particle, and the question of which one wins would be answered in three places.</p>
     */
    public static final int PE_PARTICLE_SELECTOR_COUNT = 4;

    /**
     * The source energy ceiling of role 31's four selectable particles, in keV: the fourth constructor argument of each
     * {@code Particle} row ({@code Particle.java:7-11}, exposed as {@code maxSourceEnergy()}, {@code Particle.java:60-62}),
     * which is the number the source chamber multiplies its recipe energy against
     * ({@code MTESourceChamber.java:224-229}).
     *
     * <p>{@code PHOTON} carries {@code 0} in that column ({@code Particle.java:8}) because a photon is never fed out of a
     * source chamber - it has no source energy to cap. {@link #PE_CEILING_PHOTON_KEV} is therefore this block's own answer
     * for it and not a second reading of GT's table: 7500 keV, the upper end of
     * {@code MTEHatchProjectEBase#pe$clampBeamEnergy}'s range, which is also the energy GT's LINAC stops scaling past
     * ({@code MTELINAC.java:279}, {@code inputEnergy = Math.min(inputEnergy, 7500)}).</p>
     */
    public static final int PE_CEILING_ELECTRON_KEV = 5000;
    public static final int PE_CEILING_NEUTRON_KEV = 15000;
    public static final int PE_CEILING_PROTON_KEV = 15000;
    public static final int PE_CEILING_ALPHA_KEV = 8000;
    /** {@code PHOTON}'s ceiling: this block's own clamp, not GT's source column; see the four constants above. */
    public static final int PE_CEILING_PHOTON_KEV = 7500;

    /**
     * <b>The constant of the EMC bill:</b> one second of a 1000 keV beam at 100% focus costs 4096 EMC, and both parameters
     * scale it linearly - see {@link #pe$emcBill(int, int)}.
     */
    public static final int PE_EMC_PER_SECOND_BASE = 4096;

    /** The denominator {@link #PE_EMC_PER_SECOND_BASE} is scaled by, in keV: the energy is a fraction of one MeV. */
    private static final int PE_EMC_ENERGY_DIVISOR = 1000;
    /** The denominator the focus is scaled by, in percent: 100% is the whole {@link #PE_EMC_PER_SECOND_BASE}. */
    private static final int PE_EMC_FOCUS_DIVISOR = 100;

    private PeQuantumBeam() {}

    /**
     * The GT particle id a beam really carries: the photon while role 31's toggle is on, otherwise the particle the
     * selector stands for ({@link #PE_PARTICLE_SELECTOR_COUNT}).
     *
     * <p>The toggle wins outright - it is an override and not a fifth selector state - so the selector's state is read only
     * while the toggle is off. A selector outside its range answers the electron, the same "never throw on stored state"
     * rule the clamps of the block follow: an id no {@code Particle} row has would throw inside
     * {@code BeamInformation}'s constructor ({@code BeamInformation.java:17-18}), and a beam packet is no place to find that
     * out.</p>
     */
    public static int pe$particleId(int selector, boolean photon) {
        if (photon) return PE_PARTICLE_PHOTON;
        switch (selector) {
            case 1:
                return PE_PARTICLE_NEUTRON;
            case 2:
                return PE_PARTICLE_PROTON;
            case 3:
                return PE_PARTICLE_ALPHA;
            default:
                return PE_PARTICLE_ELECTRON;
        }
    }

    /**
     * The energy ceiling of one particle id, in keV; see {@link #PE_CEILING_ELECTRON_KEV} and the four constants beside it.
     * An id this build does not know answers {@link #PE_CEILING_PHOTON_KEV}, i.e. the block's own range, rather than zero:
     * a stored id that is out of date must not silently zero every beam of the block.
     */
    public static int pe$ceilingKeV(int particleId) {
        switch (particleId) {
            case PE_PARTICLE_ELECTRON:
                return PE_CEILING_ELECTRON_KEV;
            case PE_PARTICLE_NEUTRON:
                return PE_CEILING_NEUTRON_KEV;
            case PE_PARTICLE_PROTON:
                return PE_CEILING_PROTON_KEV;
            case PE_PARTICLE_ALPHA:
                return PE_CEILING_ALPHA_KEV;
            default:
                return PE_CEILING_PHOTON_KEV;
        }
    }

    /**
     * <b>The one computation of a beam's energy:</b> the smaller of the block's own clamped setting and the ceiling of the
     * particle that setting is being emitted as.
     *
     * <p>The first argument is expected to be a value that already came out of
     * {@code MTEHatchProjectEBase#pe$clampBeamEnergy} - the block's single clamp, which every write goes through - so this
     * method never clamps again: it only takes the minimum with the ceiling, which is what stops a 7000 keV setting from
     * leaving an electron emitter at an energy its source could not produce
     * ({@code Particle.java:7}, 5000 keV for the electron).</p>
     */
    public static int pe$effectiveEnergyKeV(int clampedEnergyKeV, int particleId) {
        return Math.min(clampedEnergyKeV, pe$ceilingKeV(particleId));
    }

    /**
     * <b>The EMC one second of this beam costs its owner:</b>
     * {@code ceil(4096 * energyKeV / 1000 * focus / 100)}, in whole EMC.
     *
     * <p><b>Computed in integers, not in floating point.</b> The two divisions are exact here because the product is
     * carried as a whole numerator before the one rounding step: {@code 4096 * energy * focus / 100000} rounded up is what
     * the formula says, and doing it in {@code double} would round the same way only by luck - a focus of 5% at 625 keV is
     * exactly 128 EMC, while {@code 4096 * 0.625 * 0.05} evaluates to {@code 128.00000000000003} and would be billed as
     * 129. The numerator is at most {@code 4096 * 7500 * 100} (3.072e9), which fits a {@code long} with room, and the
     * answer at most {@code 7500 / 1000 * 4096} (30720), which fits an {@code int}.</p>
     *
     * <p><b>EMC and never EU.</b> The unit is the owner's transmutation EMC, the number this mod's own
     * {@code NetworkEmcHelper} reads and debits for an owner UUID ({@code NetworkEmcHelper.java:49-90}); the owner-keyed EU
     * pool this repository also has ({@code WirelessNetworkManager.getUserEU}, {@code PeBigRecipeHelper.java:111},
     * {@code PeWirelessPrepayment.java:26-32}) is a different currency and is not touched by this bill.</p>
     */
    public static int pe$emcBill(int energyKeV, int focus) {
        final long numerator = (long) PE_EMC_PER_SECOND_BASE * energyKeV * focus;
        final long divisor = (long) PE_EMC_ENERGY_DIVISOR * PE_EMC_FOCUS_DIVISOR;
        // Ceiling division: (a + b - 1) / b for non negative a and positive b.
        return (int) Math.min(Integer.MAX_VALUE, (numerator + divisor - 1) / divisor);
    }
}
