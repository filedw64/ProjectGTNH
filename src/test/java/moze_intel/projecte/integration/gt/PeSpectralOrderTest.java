package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.math.BigInteger;

import org.junit.Test;

/**
 * The two orders role 27 can pay, and the numbers each one owes for the same batch.
 *
 * <p>GT multiplies the parallel count into every output amount before a settlement sees it
 * ({@code MTEEyeOfHarmony.java:1383}, {@code stackSize *= yield * successfulParallelAmount}), so the amount that
 * arrives is {@code perCopy * P} and the exponent can be paid on either side of that factor. The historical order
 * pays the total and compounds the factor ({@code (perCopy*P)^E}); the new order pays one copy and multiplies
 * ({@code perCopy^E * P}). Both are legitimate, they differ by a lot, and this file pins the difference down with
 * hand-computed literals rather than by recomputing one side with the helper the other side uses.
 *
 * <p>Arithmetic only: no {@code ItemStack}, no {@code FluidStack}. Reaching a {@code FluidStack} through its
 * constructor initialises Forge's {@code FluidRegistry}, which a unit-test JVM has no registry for, and every claim
 * here is a claim about numbers, not about containers.
 */
public class PeSpectralOrderTest {

    /** The panel's default exponent, 1.25 = 5/4: {@code power(n, 1250)} is the smallest k with k^4 >= n^5. */
    private static final int E_1_25 = 1250;
    /** The panel's ceiling, 1.50 = 3/2: {@code power(n, 1500)} is the smallest k with k^2 >= n^3. */
    private static final int E_1_50 = 1500;

    private static PeSpectralRule rule(int exponentMilli, int order) {
        return PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION, exponentMilli, order);
    }

    private static PeSpectralRule amplifyFirst(int exponentMilli) {
        return rule(exponentMilli, MTEHatchProjectEBase.PE_SPECTRAL_AMPLIFY_FIRST);
    }

    private static PeSpectralRule parallelFirst(int exponentMilli) {
        return rule(exponentMilli, MTEHatchProjectEBase.PE_SPECTRAL_PARALLEL_FIRST);
    }

    /**
     * 4 copies of 4 units at the default exponent: the two orders are 24 and 32 for the very same 16 units.
     *
     * <p>{@code ceil(4^1.25) = 6} (6^4 = 1296 >= 1024 > 625 = 5^4), so the new order owes {@code 6 * 4 = 24} while
     * the historical one owes {@code ceil(16^1.25) = 32} (32^4 = 16^5 exactly). A settlement that ignored the order
     * would pay 32 for both, which is the bug this whole field exists to make impossible.
     */
    @Test public void amplifyFirstPaysOneCopyThenTheParallelFactor() {
        final BigInteger perCopy = BigInteger.valueOf(4);
        final long parallel = 4;
        final BigInteger total = perCopy.multiply(BigInteger.valueOf(parallel)); // what GT hands over: 16
        assertEquals(BigInteger.valueOf(6), PeHatchArithmetic.power(perCopy, E_1_25));
        assertEquals(BigInteger.valueOf(24), PeSpectralOutputs.amplifiedExact(total, amplifyFirst(E_1_25), parallel));
    }

    /** The historical order compounds the factor through the exponent instead: 16 at 1.25 is 32, not 24. */
    @Test public void parallelFirstKeepsTheCompoundedTotal() {
        final BigInteger total = BigInteger.valueOf(16);
        final BigInteger compounded = PeSpectralOutputs.amplifiedExact(total, parallelFirst(E_1_25), 4);
        assertEquals(BigInteger.valueOf(32), compounded);
        assertNotEquals(PeSpectralOutputs.amplifiedExact(total, amplifyFirst(E_1_25), 4), compounded);
        // The parallel count is not consulted on this order at all: same answer with and without it.
        assertEquals(compounded, PeSpectralOutputs.amplifiedExact(total, parallelFirst(E_1_25)));
        assertEquals(compounded, PeHatchArithmetic.power(total, E_1_25));
    }

    /** The same two orders at the panel's 1.50 ceiling, where the gap is wider: 135 against 302 for 45 units. */
    @Test public void theTwoOrdersDifferAtEveryExponent() {
        final BigInteger perCopy = BigInteger.valueOf(9);
        final long parallel = 5;
        final BigInteger total = perCopy.multiply(BigInteger.valueOf(parallel)); // 45
        assertEquals(BigInteger.valueOf(27), PeHatchArithmetic.power(perCopy, E_1_50));
        assertEquals(BigInteger.valueOf(135), PeSpectralOutputs.amplifiedExact(total, amplifyFirst(E_1_50), parallel));
        assertEquals(BigInteger.valueOf(302), PeSpectralOutputs.amplifiedExact(total, parallelFirst(E_1_50), parallel));
    }

    /**
     * No count means no division: the order degrades to the historical total instead of inventing a factor.
     *
     * <p>This is the contract's {@code parallel <= 0} case. It is the answer every boundary that holds no batch
     * gets, and the boundaries that <em>can</em> count a batch report when they cannot - the arithmetic layer must
     * not guess a count, because a guessed count is a silent change of the amount a player is owed.
     */
    @Test public void nonPositiveParallelFallsBackToTheHistoricalTotal() {
        final BigInteger total = BigInteger.valueOf(16);
        final BigInteger compounded = BigInteger.valueOf(32);
        assertEquals(compounded, PeSpectralOutputs.amplifiedExact(total, amplifyFirst(E_1_25), 0L));
        assertEquals(compounded, PeSpectralOutputs.amplifiedExact(total, amplifyFirst(E_1_25), -7L));
    }

    /**
     * A total that is not a multiple of the count cannot be split, so it is paid the historical way - and reported.
     *
     * <p>17 units were never multiplied by 4, so dividing gives 4 with a remainder of 1 and the "per copy" amount is
     * not a per copy amount at all. Rounding down would pay {@code 6 * 4 = 24} for 17 units, i.e. it would raise the
     * total; rounding up would invent units. Neither is acceptable, so the historical total (35) is paid and
     * {@link PeSpectralOutputs} logs one line per process saying why - a settlement repeats every tick, so that
     * warning is deliberately not per call.
     */
    @Test public void anIndivisibleTotalFallsBackToTheHistoricalTotal() {
        final BigInteger total = BigInteger.valueOf(17);
        final BigInteger historical = PeSpectralOutputs.amplifiedExact(total, parallelFirst(E_1_25), 4);
        assertEquals(BigInteger.valueOf(35), historical);
        assertEquals(historical, PeSpectralOutputs.amplifiedExact(total, amplifyFirst(E_1_25), 4));
        // The rounded-down answer this fallback exists to refuse.
        assertNotEquals(BigInteger.valueOf(24), PeSpectralOutputs.amplifiedExact(total, amplifyFirst(E_1_25), 4));
    }

    /**
     * The order is part of the rule's identity, which is what makes a switch invalidate a memo.
     *
     * <p>Two boundaries key a memo on this object and rebuild only when it changes; a rule that compared role and
     * exponent only would keep serving the previous order's amount after the player flips the switch, and the switch
     * would look dead until a reload.
     */
    @Test public void theOrderIsPartOfTheRuleIdentity() {
        assertEquals(parallelFirst(E_1_25), parallelFirst(E_1_25));
        assertEquals(parallelFirst(E_1_25).hashCode(), parallelFirst(E_1_25).hashCode());
        assertNotEquals(parallelFirst(E_1_25), amplifyFirst(E_1_25));
        assertNotEquals(parallelFirst(E_1_25).hashCode(), amplifyFirst(E_1_25).hashCode());
        assertEquals(MTEHatchProjectEBase.PE_SPECTRAL_AMPLIFY_FIRST, amplifyFirst(E_1_25).order());
        assertEquals(MTEHatchProjectEBase.PE_SPECTRAL_PARALLEL_FIRST, parallelFirst(E_1_25).order());
    }

    /** A value outside the two orders degrades to the historical one instead of reaching the formula as a third case. */
    @Test public void anUnknownOrderIsNormalisedToTheHistoricalOne() {
        final BigInteger total = BigInteger.valueOf(16);
        final PeSpectralRule corrupted = rule(E_1_25, 7);
        assertEquals(MTEHatchProjectEBase.PE_SPECTRAL_PARALLEL_FIRST, corrupted.order());
        assertEquals(BigInteger.valueOf(32), PeSpectralOutputs.amplifiedExact(total, corrupted, 4));
        assertEquals(MTEHatchProjectEBase.PE_SPECTRAL_PARALLEL_FIRST, PeSpectralRule.clampOrder(-1));
    }

    /**
     * The red-matter row is linear and cannot express an order, so a panel setting must not be able to move it.
     *
     * <p>{@code ceil(5n/4)} of 4 is 5 whether the batch says 4 copies or none, which is the property that keeps the
     * order switch attached to role 27 alone.
     */
    @Test public void theLinearRowIgnoresTheOrder() {
        final BigInteger perCopy = BigInteger.valueOf(4);
        final PeSpectralRule atom = PeSpectralRule.of(HatchRole.ATOM_SPECTRAL, E_1_25,
            MTEHatchProjectEBase.PE_SPECTRAL_AMPLIFY_FIRST);
        assertFalse(atom.amplifyFirst());
        assertEquals(BigInteger.valueOf(5), PeSpectralOutputs.amplifiedExact(perCopy, atom, 4));
        assertEquals(PeSpectralOutputs.amplifiedExact(perCopy, atom, 0L),
            PeSpectralOutputs.amplifiedExact(perCopy, atom, 4L));
    }
}
