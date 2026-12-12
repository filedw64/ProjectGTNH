package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The arithmetic of roles 31 and 32: the particle table, the one effective energy both the beam and the bill are built
 * from, and the EMC formula.
 *
 * <p><b>Why this is the only testable half of the row.</b> {@code PeQuantumBeam} names no {@code gregtech} or
 * {@code gtnhlanth} type, which is the whole reason it exists as a separate class: GT is {@code compileOnly} here and
 * JUnit is a {@code testImplementation}, so the port, the block and the two panels cannot be loaded in this JVM at all
 * (constructing them needs a formed GregTech tile, per the note in {@code PeQuantumBeamRegistryTest}). What that class
 * <em>does</em> decide - every number a beam carries and every number its bill is made of - is pinned here, and the wiring
 * around it (publish, withhold, charge) is in {@code MTEHatchQuantumEmitterPort} and is verified in game.</p>
 */
public class PeQuantumBeamTest {

    // ---------------------------------------------------------------- the particle table

    /**
     * The five ids are GT's ordinals, spelled out: {@code Particle.java:7-11} of GT 5.09.51.482 - ELECTRON 0, PHOTON 1,
     * NEUTRON 2, PROTON 3, ALPHA 4. A build of GT that inserts a row would move every id above it, so this pins the values
     * the rest of the row is written against rather than trusting a name.
     */
    @Test
    public void particleIdsAreGtsOrdinals() {
        assertEquals(0, PeQuantumBeam.PE_PARTICLE_ELECTRON);
        assertEquals(1, PeQuantumBeam.PE_PARTICLE_PHOTON);
        assertEquals(2, PeQuantumBeam.PE_PARTICLE_NEUTRON);
        assertEquals(3, PeQuantumBeam.PE_PARTICLE_PROTON);
        assertEquals(4, PeQuantumBeam.PE_PARTICLE_ALPHA);
    }

    /**
     * The selector steps through the four source-chamber particles and never through the photon, and the toggle overrides
     * it whatever it says - the one rule that keeps two fields from both claiming the beam's particle.
     */
    @Test
    public void photonOverrideWinsOverTheSelector() {
        assertEquals(PeQuantumBeam.PE_PARTICLE_ELECTRON, PeQuantumBeam.pe$particleId(0, false));
        assertEquals(PeQuantumBeam.PE_PARTICLE_NEUTRON, PeQuantumBeam.pe$particleId(1, false));
        assertEquals(PeQuantumBeam.PE_PARTICLE_PROTON, PeQuantumBeam.pe$particleId(2, false));
        assertEquals(PeQuantumBeam.PE_PARTICLE_ALPHA, PeQuantumBeam.pe$particleId(3, false));
        for (int selector = 0; selector < PeQuantumBeam.PE_PARTICLE_SELECTOR_COUNT; selector++) {
            assertEquals(
                "the override replaces selector " + selector,
                PeQuantumBeam.PE_PARTICLE_PHOTON,
                PeQuantumBeam.pe$particleId(selector, true));
        }
        // An id out of the selector's range answers the electron: a stored value that is out of date must not throw inside
        // BeamInformation's constructor (BeamInformation.java:17-18).
        assertEquals(PeQuantumBeam.PE_PARTICLE_ELECTRON, PeQuantumBeam.pe$particleId(-1, false));
        assertEquals(PeQuantumBeam.PE_PARTICLE_ELECTRON, PeQuantumBeam.pe$particleId(4, false));
    }

    /**
     * The ceilings are the fourth constructor argument of GT's particle rows ({@code Particle.java:7-11}), and the photon
     * takes the block's own 7500 keV instead of the {@code 0} that row carries - a photon is never fed out of a source
     * chamber, and a {@code min} against GT's zero would zero every photon beam.
     */
    @Test
    public void ceilingsAreGtsSourceEnergies() {
        assertEquals(5000, PeQuantumBeam.pe$ceilingKeV(PeQuantumBeam.PE_PARTICLE_ELECTRON));
        assertEquals(15000, PeQuantumBeam.pe$ceilingKeV(PeQuantumBeam.PE_PARTICLE_NEUTRON));
        assertEquals(15000, PeQuantumBeam.pe$ceilingKeV(PeQuantumBeam.PE_PARTICLE_PROTON));
        assertEquals(8000, PeQuantumBeam.pe$ceilingKeV(PeQuantumBeam.PE_PARTICLE_ALPHA));
        assertEquals(7500, PeQuantumBeam.pe$ceilingKeV(PeQuantumBeam.PE_PARTICLE_PHOTON));
        // A particle this build does not know answers the block's own ceiling, never zero.
        assertEquals(7500, PeQuantumBeam.pe$ceilingKeV(99));
    }

    /** The rate is the constant 20, not a parameter: every beam of the row carries it. */
    @Test
    public void rateIsTheConstantTwenty() {
        assertEquals(20, PeQuantumBeam.PE_BEAM_RATE);
    }

    // ---------------------------------------------------------------- the one effective energy

    /**
     * The effective energy is {@code min(setting, ceiling)} for every particle, and the setting itself when it is below the
     * ceiling - one method, so the beam and the bill cannot disagree.
     */
    @Test
    public void effectiveEnergyIsTheSmallerOfSettingAndCeiling() {
        // An electron above its ceiling is cut down; one below it is untouched.
        assertEquals(5000, PeQuantumBeam.pe$effectiveEnergyKeV(7500, PeQuantumBeam.PE_PARTICLE_ELECTRON));
        assertEquals(1234, PeQuantumBeam.pe$effectiveEnergyKeV(1234, PeQuantumBeam.PE_PARTICLE_ELECTRON));
        // Neutron and proton take the whole block range.
        assertEquals(7500, PeQuantumBeam.pe$effectiveEnergyKeV(7500, PeQuantumBeam.PE_PARTICLE_NEUTRON));
        assertEquals(7500, PeQuantumBeam.pe$effectiveEnergyKeV(7500, PeQuantumBeam.PE_PARTICLE_PROTON));
        // Alpha sits between the two ends of the block's own range.
        assertEquals(8000, PeQuantumBeam.pe$effectiveEnergyKeV(8000, PeQuantumBeam.PE_PARTICLE_ALPHA));
        assertEquals(7500, PeQuantumBeam.pe$effectiveEnergyKeV(7500, PeQuantumBeam.PE_PARTICLE_ALPHA));
        // And the photon is never cut by GT's zero.
        assertEquals(7500, PeQuantumBeam.pe$effectiveEnergyKeV(7500, PeQuantumBeam.PE_PARTICLE_PHOTON));
    }

    // ---------------------------------------------------------------- the bill

    /**
     * {@code ceil(4096 * energyKeV / 1000 * focus / 100)}, in whole EMC, at both ends of the range and in the middle.
     */
    @Test
    public void billIsTheDocumentedFormula() {
        // 4096 * 1.0 * 0.5
        assertEquals(2048, PeQuantumBeam.pe$emcBill(1000, 50));
        // The maximum: 4096 * 7.5 * 1.0
        assertEquals(30720, PeQuantumBeam.pe$emcBill(7500, 100));
        // The minimum: 0.04096 EMC, rounded up to one whole unit - a beam never costs nothing.
        assertEquals(1, PeQuantumBeam.pe$emcBill(1, 1));
        // A third of the way round, to catch a divisor or a factor of ten that moved.
        assertEquals(947, PeQuantumBeam.pe$emcBill(700, 33));
        assertTrue(PeQuantumBeam.pe$emcBill(700, 33) > 946);
    }

    /**
     * <b>The rounding is exact, not a floating point accident.</b> {@code 4096 * 0.625 * 0.05} evaluates to
     * {@code 128.00000000000003} in {@code double}, which would be billed as 129; the integer numerator this class carries
     * gives the 128 the formula asks for. The same trap is present at every energy and focus whose product is a multiple of
     * 3125, which is why the check exists at two of them.
     */
    @Test
    public void billIsExactWhereFloatingPointWouldRoundWrong() {
        assertEquals(128, PeQuantumBeam.pe$emcBill(625, 5));
        assertEquals(256, PeQuantumBeam.pe$emcBill(1250, 5));
        // The double product of this one is exactly representable, so it agrees either way - kept as the control.
        assertEquals(128, PeQuantumBeam.pe$emcBill(125, 25));
    }

    /**
     * The bill charged for the beam that is actually published: an electron set to 7500 keV is a 5000 keV beam, and the
     * owner pays for 5000 - the property that makes "one computation, two consumers" checkable.
     */
    @Test
    public void billFollowsTheEffectiveEnergyNotTheSetting() {
        final int particle = PeQuantumBeam.pe$particleId(0, false);
        final int effective = PeQuantumBeam.pe$effectiveEnergyKeV(7500, particle);
        assertEquals(5000, effective);
        assertEquals(20480, PeQuantumBeam.pe$emcBill(effective, 100));
        assertEquals(PeQuantumBeam.pe$emcBill(5000, 100), PeQuantumBeam.pe$emcBill(effective, 100));
        // And the price of the setting rather than of the beam would have been half again as much, which is what this
        // test is here to keep from happening: 4096 * 7.5 * 1.0 = 30720.
        assertFalse(PeQuantumBeam.pe$emcBill(7500, 100) == PeQuantumBeam.pe$emcBill(effective, 100));
    }
}
