package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.math.BigInteger;

import org.junit.Test;

/** Boundary cases for the exact arithmetic used before GT consumes any input. */
public class HatchArithmeticTest {
    @Test
    public void fractionalTierCeilings() {
        assertEquals(2, PeHatchArithmetic.scaledCeiling(1, 150, 100));
        assertEquals(3, PeHatchArithmetic.scaledCeiling(2, 150, 100));
        assertEquals(3, PeHatchArithmetic.scaledCeiling(1, 235, 100));
        assertEquals(47, PeHatchArithmetic.scaledCeiling(20, 235, 100));
        assertEquals(Integer.MAX_VALUE, PeHatchArithmetic.scaledCeiling(Integer.MAX_VALUE, 235, 100));
    }

    @Test
    public void collapseIsExactAtLargeParallelCounts() {
        assertNull(PeChanceCollapseMath.selfCheck());
        final int multiple = PeChanceCollapseMath.lcm(new int[] { 1, 2350, 5000 });
        final int used = PeChanceCollapseMath.alignParallels(Integer.MAX_VALUE, multiple);
        assertEquals(0, used % multiple);
        final long expected = (long) Integer.MAX_VALUE * (used / 10000);
        assertEquals(expected, PeChanceCollapseMath.exactAmount(Integer.MAX_VALUE, used / multiple, 1, multiple));
    }

    @Test
    public void outputQuantityReducesRequiredBatch() {
        assertEquals(1, PeChanceCollapseMath.batchMultiple(new int[] { 5000 }, new int[] { 2 }));
        assertEquals(1, PeChanceCollapseMath.expectedAmount(2, 1, 5000));
        assertEquals(4, PeChanceCollapseMath.batchMultiple(new int[] { 2500 }, new int[] { 3 }));
        assertEquals(3, PeChanceCollapseMath.expectedAmount(3, 4, 2500));
        assertEquals((long) Integer.MAX_VALUE * Integer.MAX_VALUE,
            PeChanceCollapseMath.expectedAmount(Integer.MAX_VALUE, Integer.MAX_VALUE, 10000));
    }

    @Test
    public void atomSpectralDefaultAndClampedBounds() {
        final BigInteger five = BigInteger.valueOf(5);
        assertEquals(1500, PeHatchArithmetic.ATOM_MULTIPLIER_DEFAULT);
        assertEquals(BigInteger.ZERO, PeHatchArithmetic.atomSpectral(BigInteger.ZERO));
        assertEquals(BigInteger.valueOf(8), PeHatchArithmetic.atomSpectral(five));
        assertEquals(BigInteger.valueOf(3), PeHatchArithmetic.atomSpectral(BigInteger.valueOf(2)));
        assertEquals(five, PeHatchArithmetic.atomSpectral(five, 1000));
        assertEquals(five, PeHatchArithmetic.atomSpectral(five, Integer.MIN_VALUE));
        assertEquals(BigInteger.valueOf(8), PeHatchArithmetic.atomSpectral(five, Integer.MAX_VALUE));
    }

    @Test
    public void atomSpectralRoundsExactlyAtEveryMilliAcrossLongRange() {
        final BigInteger wide = BigInteger.valueOf(Long.MAX_VALUE).shiftLeft(100).add(BigInteger.ONE);
        final BigInteger scale = BigInteger.valueOf(1000);
        for (int milli = 1000; milli <= 1500; milli++) {
            assertEquals(milli, PeHatchArithmetic.atomSpectral(scale, milli).intValueExact());
            final BigInteger target = wide.multiply(BigInteger.valueOf(milli));
            final BigInteger actual = PeHatchArithmetic.atomSpectral(wide, milli);
            assertTrue(actual.multiply(scale).compareTo(target) >= 0);
            assertTrue(actual.subtract(BigInteger.ONE).multiply(scale).compareTo(target) < 0);
        }
    }

    /**
     * The pan-galactic row: ceil(n^(5/4)). Every expectation below is the integer k with k^4 >= n^5 and, for n >= 2,
     * (k-1)^4 < n^5 - that pair is the definition of the ceiling, so the two properties are asserted as well and no
     * double is ever used to produce an expected value.
     */
    @Test
    public void spectralPowRounding() {
        assertEquals(java.math.BigInteger.ZERO, PeHatchArithmetic.spectral(java.math.BigInteger.ZERO));
        assertEquals(java.math.BigInteger.ONE, PeHatchArithmetic.spectral(java.math.BigInteger.ONE));
        assertEquals(java.math.BigInteger.valueOf(3), PeHatchArithmetic.spectral(java.math.BigInteger.valueOf(2)));
        assertEquals(java.math.BigInteger.valueOf(6), PeHatchArithmetic.spectral(java.math.BigInteger.valueOf(4)));
        assertEquals(java.math.BigInteger.valueOf(32), PeHatchArithmetic.spectral(java.math.BigInteger.valueOf(16)));
        assertEquals(java.math.BigInteger.valueOf(182), PeHatchArithmetic.spectral(java.math.BigInteger.valueOf(64)));
        for (int n = 2; n <= 2000; n++) {
            assertPowCeiling(java.math.BigInteger.valueOf(n));
        }
        // 10^9 crosses int and long arithmetic; the literal is the ceiling, and the two properties pin it down.
        final java.math.BigInteger huge = java.math.BigInteger.valueOf(1000000000L);
        assertEquals(new java.math.BigInteger("177827941004"), PeHatchArithmetic.spectral(huge));
        assertPowCeiling(huge);
    }

    private static void assertPowCeiling(java.math.BigInteger amount) {
        final java.math.BigInteger fifth = amount.pow(5);
        final java.math.BigInteger rounded = PeHatchArithmetic.spectral(amount);
        assertTrue(rounded.pow(4).compareTo(fifth) >= 0);
        assertTrue(rounded.subtract(java.math.BigInteger.ONE).pow(4).compareTo(fifth) < 0);
    }

    /**
     * The exponent is a panel input in millis: 500 is the square root, 1000 the identity, 1250 the old ceil(n^(5/4))
     * row and 1500 cube-over-square. Every expectation below is an integer literal; {@link #powerCeilingProperties()}
     * is what pins those literals down, so nothing here is produced by a double.
     */
    @Test
    public void powerRounding() {
        assertPowerTable(1500, new long[][] { { 2, 3 }, { 3, 6 }, { 4, 8 }, { 9, 27 }, { 16, 64 }, { 1, 1 }, { 0, 0 } });
        assertPowerTable(500, new long[][] { { 2, 2 }, { 4, 2 }, { 5, 3 }, { 16, 4 }, { 1, 1 }, { 0, 0 } });
        assertPowerTable(1000, new long[][] { { 7, 7 }, { 1000, 1000 } });
        // 1250 has to reproduce the old fixed spectral() value for value.
        assertPowerTable(1250, new long[][] { { 1, 1 }, { 2, 3 }, { 4, 6 }, { 16, 32 }, { 64, 182 } });
        assertPowerTable(1350, new long[][] { { 10, 23 } });
        assertPowerTable(1050, new long[][] { { 100, 126 } });
        assertPowerTable(1450, new long[][] { { 100, 795 } });
    }

    /**
     * ceil(n^(p/q)) is defined by two inequalities, so the range is asserted directly against them instead of
     * restating a rounding rule: p/q is reduced here from milli / 50 and 20 with an integer gcd, and those two
     * inequalities alone decide k.
     */
    @Test
    public void powerCeilingProperties() {
        final int[] exponents = { 500, 1050, 1150, 1250, 1350, 1450, 1500 };
        for (int exponent : exponents) {
            for (int n = 1; n <= 400; n++) {
                assertPowerCeiling(java.math.BigInteger.valueOf(n), exponent);
            }
        }
    }

    @Test
    public void snapExponentGrid() {
        assertEquals(1350, PeHatchArithmetic.snapExponent(1330));
        assertEquals(1300, PeHatchArithmetic.snapExponent(1320));
        assertEquals(1350, PeHatchArithmetic.snapExponent(1325));
        assertEquals(500, PeHatchArithmetic.snapExponent(400));
        assertEquals(1500, PeHatchArithmetic.snapExponent(1600));
        assertEquals(500, PeHatchArithmetic.snapExponent(500));
        assertEquals(1500, PeHatchArithmetic.snapExponent(1500));
        // 1525 snaps up to 1550 first and is clamped afterwards, so the clamp is what decides the answer.
        assertEquals(1500, PeHatchArithmetic.snapExponent(1525));
    }

    private static void assertPowerTable(int milli, long[][] pairs) {
        for (long[] pair : pairs) {
            assertEquals("milli=" + milli + " n=" + pair[0], java.math.BigInteger.valueOf(pair[1]),
                PeHatchArithmetic.power(java.math.BigInteger.valueOf(pair[0]), milli));
        }
    }

    private static void assertPowerCeiling(java.math.BigInteger amount, int milli) {
        final int[] ratio = reducedExponent(milli);
        final java.math.BigInteger target = amount.pow(ratio[0]);
        final java.math.BigInteger rounded = PeHatchArithmetic.power(amount, milli);
        assertTrue(rounded.pow(ratio[1]).compareTo(target) >= 0);
        if (amount.compareTo(java.math.BigInteger.ONE) > 0) {
            assertTrue(rounded.subtract(java.math.BigInteger.ONE).pow(ratio[1]).compareTo(target) < 0);
        }
    }

    /** p/q of a milli exponent: milli / 50 over 20, reduced by the gcd - the test's own arithmetic, not the formula's. */
    private static int[] reducedExponent(int milli) {
        final int gcd = gcd(milli / 50, 20);
        return new int[] { milli / 50 / gcd, 20 / gcd };
    }

    private static int gcd(int a, int b) {
        return b == 0 ? a : gcd(b, a % b);
    }

    /** Every supported exponent must return the minimal integer whose q-th power reaches n^p.
     * Includes roots near exact powers and amounts well beyond a long, where floating estimates lose precision. */
    @Test
    public void newtonRootPreservesCeilingAcrossAllPanelExponents() {
        final java.math.BigInteger[] amounts = {
            java.math.BigInteger.ZERO, java.math.BigInteger.ONE, java.math.BigInteger.valueOf(2),
            java.math.BigInteger.valueOf(15), java.math.BigInteger.valueOf(16), java.math.BigInteger.valueOf(17),
            java.math.BigInteger.TEN.pow(21).subtract(java.math.BigInteger.ONE),
            java.math.BigInteger.TEN.pow(21), java.math.BigInteger.TEN.pow(21).add(java.math.BigInteger.ONE),
            java.math.BigInteger.ONE.shiftLeft(2048).subtract(java.math.BigInteger.ONE)
        };
        for (int milli = 500; milli <= 1500; milli += 50) {
            final int[] exponent = reducedExponent(milli);
            for (java.math.BigInteger amount : amounts) {
                final java.math.BigInteger result = PeHatchArithmetic.power(amount, milli);
                final java.math.BigInteger target = amount.pow(exponent[0]);
                assertTrue("ceiling at " + milli, result.pow(exponent[1]).compareTo(target) >= 0);
                if (result.signum() > 0)
                    assertTrue("minimal ceiling at " + milli,
                        result.subtract(java.math.BigInteger.ONE).pow(exponent[1]).compareTo(target) < 0);
            }
        }
    }

    @Test
    public void temporaryOutputBudgetDoesNotOverflow() {
        assertEquals(Integer.MAX_VALUE, PeHatchArithmetic.materializationCap(0));
        assertEquals(Integer.MAX_VALUE, PeHatchArithmetic.materializationCap(64));
        assertEquals(4096, PeHatchArithmetic.materializationCap(Integer.MAX_VALUE));
        assertEquals(1, PeHatchArithmetic.materializationCap(Long.MAX_VALUE));
    }

    @Test
    public void harmonySpectralDepositDoesNotLoopOverLongChunks() {
        final java.math.BigInteger input = java.math.BigInteger.valueOf(Long.MAX_VALUE);
        final PeSpectralRule rule = PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION, 1500);
        final java.math.BigInteger expected = PeHatchArithmetic.power(input, 1500);
        assertTrue(expected.compareTo(input) > 0);
        final int[] calls = { 0 };
        assertTrue(PeSpectralOutputs.depositExact(Long.MAX_VALUE, rule, amount -> {
            calls[0]++;
            assertEquals(expected, amount);
            return true;
        }));
        assertEquals(1, calls[0]);
        assertTrue(!PeSpectralOutputs.depositExact(Long.MAX_VALUE, rule, amount -> false));
        assertTrue(!PeSpectralOutputs.depositExact(0, rule, amount -> {
            throw new AssertionError("Empty output must not be deposited");
        }));
    }

    @Test
    public void longCacheNeverWraps() {
        assertEquals(7, PeHatchArithmetic.fits(Long.MAX_VALUE - 7, 100));
        assertEquals(0, PeHatchArithmetic.fits(Long.MAX_VALUE, 1));
    }
}
