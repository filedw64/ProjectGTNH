package moze_intel.projecte.integration.gt;

import java.math.BigInteger;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Locks the rounding contract of the BloodMagic output boost: one merged per-type total is rounded exactly once by the
 * block own spectral row, and a block with no row hands the amount back untouched.
 *
 * <p>Only pure statics are exercised, so this runs in a JVM without Forge: {@code PeSpectralRule.of} and
 * {@code PeSpectralOutputs.amplifiedExact} touch no tile entity and no GregTech class, and
 * {@code PeBloodSpectralBoost.pe$settled} is the single place the formula is reached from. An implementation that
 * stopped rounding here - or that started rounding twice - fails these numbers rather than a shape assertion.</p>
 */
public class PeBloodSpectralBoostTest {

    private static PeSpectralRule celestial() {
        return PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION, PeSpectralRule.DEFAULT_EXPONENT_MILLI);
    }

    private static PeSpectralRule atom() {
        return PeSpectralRule.of(HatchRole.ATOM_SPECTRAL, PeSpectralRule.DEFAULT_EXPONENT_MILLI);
    }

    /** ceil(300^1.25) = 1249 (300 * quartic-root(300) = 1248.54) and ceil(3*300/2) = 450: the two rows, one total. */
    @Test
    public void oneMergedTotalIsRoundedExactlyOnce() {
        assertEquals(BigInteger.valueOf(1249L), PeBloodSpectralBoost.pe$settled(BigInteger.valueOf(300L), celestial()));
        assertEquals(BigInteger.valueOf(450L), PeBloodSpectralBoost.pe$settled(BigInteger.valueOf(300L), atom()));
    }

    /** The dark matter block carries neither row, so every amount must arrive unchanged. */
    @Test
    public void noRowHandsTheAmountBackUnchanged() {
        assertEquals(BigInteger.valueOf(300L), PeBloodSpectralBoost.pe$settled(BigInteger.valueOf(300L), null));
        assertEquals(BigInteger.ZERO, PeBloodSpectralBoost.pe$settled(BigInteger.ZERO, celestial()));
    }

    /** Both formulas are ceilings of a positive total: a settlement can never return less than it was given. */
    @Test
    public void everySettlementIsMonotoneAndNeverShrinks() {
        final long[] samples = new long[] { 1L, 2L, 3L, 10L, 300L, 100000L };
        for (long n : samples) {
            final BigInteger raw = BigInteger.valueOf(n);
            assertTrue("celestial shrank " + n, PeBloodSpectralBoost.pe$settled(raw, celestial()).compareTo(raw) >= 0);
            assertTrue("atom shrank " + n, PeBloodSpectralBoost.pe$settled(raw, atom()).compareTo(raw) >= 0);
        }
    }

    /** Role 28 uses the selected multiplier for the entire merged total. */
    @Test
    public void theAtomRowUsesTheConfiguredMultiplier() {
        assertEquals(BigInteger.valueOf(2L), PeBloodSpectralBoost.pe$settled(BigInteger.ONE, atom()));
        assertEquals(BigInteger.ONE, PeBloodSpectralBoost.pe$settled(BigInteger.ONE, celestial()));
        assertEquals(BigInteger.valueOf(370L),
            PeBloodSpectralBoost.pe$settled(BigInteger.valueOf(300L), PeSpectralRule.atom(1231)));
    }
}