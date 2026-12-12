package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.math.BigInteger;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

/**
 * The two wide-lane ledgers pay the order the panel names, and a ledger without a count pays what it always paid.
 *
 * <p>Four settlement paths pay the spectral formula: the batch settle, the Eye of Harmony deposit, and the two
 * wide-lane ledgers that reach it through {@link PeBatchOutputs#amplify(PeSpectralRule, long)}. The first two always
 * reported their copy count; the last two reported nothing, which meant {@code PE_SPECTRAL_AMPLIFY_FIRST} could never
 * be paid on a big recipe or a divergence settlement. This file pins the two claims that make the fix safe: the same
 * batch is now worth the same number on all four paths, and a ledger that is handed no count pays exactly the number
 * it paid before the count existed.
 *
 * <p>Arithmetic over items only: no {@code FluidStack}. Reaching one through its constructor initialises Forge's
 * {@code FluidRegistry}, which a unit-test JVM has no registry for. The fluid and item loops are the same single call
 * on each map, so one channel proves the formula; the count plumbing is channel-independent by construction.
 */
public class PeLedgerParallelTest {

    /** The panel's default exponent, 1.25 = 5/4. */
    private static final int E_1_25 = 1250;

    private static PeSpectralRule amplifyFirst(int exponentMilli) {
        return PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION, exponentMilli,
            MTEHatchProjectEBase.PE_SPECTRAL_AMPLIFY_FIRST);
    }

    private static PeSpectralRule parallelFirst(int exponentMilli) {
        return PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION, exponentMilli,
            MTEHatchProjectEBase.PE_SPECTRAL_PARALLEL_FIRST);
    }

    /** Four copies of four units, i.e. the batch total GT hands over: 16. */
    private static PeBatchOutputs fourCopies(Item item) {
        final PeBatchOutputs ledger = new PeBatchOutputs();
        for (int copy = 0; copy < 4; copy++) ledger.add(new ItemStack[] { new ItemStack(item, 4) }, null);
        return ledger;
    }

    /**
     * The default order is untouched, bit for bit, whichever entry point a caller uses.
     *
     * <p>{@code ceil(16^1.25) = 32} (32^4 = 16^5 exactly) and the count is not consulted on this order at all, so the
     * delegating overload, the count-zero call and the historical {@link PeHatchArithmetic#power} must all answer the
     * same literal. The {@code 0L} case is the delegation's own argument, not a second formula.
     */
    @Test public void theHistoricalOrderIsUnchangedByTheCount() {
        final Item item = new Item();
        final BigInteger historical = PeHatchArithmetic.power(BigInteger.valueOf(16), E_1_25);
        assertEquals(BigInteger.valueOf(32), historical);

        final PeBatchOutputs delegated = fourCopies(item);
        delegated.amplify(parallelFirst(E_1_25));
        assertEquals(historical, delegated.itemAmount());

        final PeBatchOutputs counted = fourCopies(item);
        counted.amplify(parallelFirst(E_1_25), 4L);
        assertEquals(historical, counted.itemAmount());

        final PeBatchOutputs zero = fourCopies(item);
        zero.amplify(parallelFirst(E_1_25), 0L);
        assertEquals(historical, zero.itemAmount());
    }

    /**
     * The delegating overload is the count-zero call even for an amplify rule.
     *
     * <p>This is the property that keeps {@code amplify(rule)} a compatibility overload rather than a second formula:
     * the arithmetic layer reads {@code parallel <= 0} as {@code PE_SPECTRAL_PARALLEL_FIRST}, so a caller that cannot
     * count its batch can never be paid a different number from the one it was paid before the count existed.
     */
    @Test public void theDelegatingOverloadIsTheCountZeroCall() {
        final Item item = new Item();
        final PeBatchOutputs delegated = fourCopies(item);
        delegated.amplify(amplifyFirst(E_1_25));
        final PeBatchOutputs explicit = fourCopies(item);
        explicit.amplify(amplifyFirst(E_1_25), 0L);
        assertEquals(BigInteger.valueOf(32), delegated.itemAmount());
        assertEquals(explicit.itemAmount(), delegated.itemAmount());
    }

    /**
     * Every settlement path answers the same number for the same batch, under either order.
     *
     * <p>The four copies are 4 units each, so one copy at 1.25 rounds to 6 and the orders are 24 against 32. The
     * ledger path is this change; the other two are the paths that were already aligned, so a disagreement here means
     * one of the four has drifted - which is exactly the bug this file exists to catch.
     */
    @Test public void everySettlementPathAgreesUnderBothOrders() {
        final Item item = new Item();
        final PeSpectralRule[] rules = { parallelFirst(E_1_25), amplifyFirst(E_1_25) };
        for (PeSpectralRule rule : rules) {
            final PeBatchOutputs wide = fourCopies(item);
            wide.amplify(rule, PeBatchOutputs.pe$settleParallel(rule, BigInteger.valueOf(4), null));

            final BigInteger batchSettle = PeSpectralOutputs.amplifiedExact(BigInteger.valueOf(16), rule, 4L);

            final ItemStack[] deposited = PeSpectralOutputs.items(
                new ItemStack[] { new ItemStack(item, 16) }, rule, 4L, null);
            BigInteger harmony = BigInteger.ZERO;
            for (ItemStack stack : deposited) harmony = harmony.add(BigInteger.valueOf(stack.stackSize));

            assertEquals(batchSettle, wide.itemAmount());
            assertEquals(batchSettle, harmony);
            assertEquals(rule.amplifyFirst() ? BigInteger.valueOf(24) : BigInteger.valueOf(32),
                wide.itemAmount());
        }
    }

    /**
     * A count the {@code long} cannot hold saturates instead of wrapping, and a count below one is no count.
     *
     * <p>{@code longValue()} of {@code Long.MAX_VALUE + 1} is {@code Long.MIN_VALUE}, which the formula reads as "no
     * batch" - a wrong answer delivered silently. Saturation is a lower bound instead, so the split is refused and the
     * historical total is paid with one log line rather than a truncated total.
     */
    @Test public void aCountAboveLongSaturatesAndARecipeWiderOneIsNoCount() {
        final BigInteger tooWide = BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE);
        assertEquals(Long.MIN_VALUE, tooWide.longValue());
        assertEquals(Long.MAX_VALUE, PeBatchOutputs.pe$settleParallel(amplifyFirst(E_1_25), tooWide, null));

        assertEquals(0L, PeBatchOutputs.pe$settleParallel(amplifyFirst(E_1_25), BigInteger.ZERO, null));
        assertEquals(0L, PeBatchOutputs.pe$settleParallel(amplifyFirst(E_1_25), null, null));
        assertEquals(0L, PeBatchOutputs.pe$settleParallel(amplifyFirst(E_1_25), BigInteger.valueOf(-3), null));
    }

    /**
     * No count is reported through {@code PeSpectralOutputs.pe$warnNoParallel}, so the fallback is never silent.
     *
     * <p>The call below is the one that logs. It is asserted by its answer rather than by its output, because the line
     * is deliberately once per machine rather than once per call: a settle repeats every tick.
     */
    @Test public void theOrderThatNeedsACountAndHasNoneFallsBackAndReports() {
        final Object machine = new Object();
        assertEquals(0L, PeBatchOutputs.pe$settleParallel(amplifyFirst(E_1_25), BigInteger.ZERO, machine));
        // A count that arrives later is used, so the fallback is per settlement and not a latched state.
        assertEquals(4L, PeBatchOutputs.pe$settleParallel(amplifyFirst(E_1_25), BigInteger.valueOf(4), machine));
    }

    /** The order that needs no count reads none, including the linear red-matter row and an absent hatch. */
    @Test public void ordersThatNeedNoCountAskForNone() {
        assertEquals(0L, PeBatchOutputs.pe$settleParallel(parallelFirst(E_1_25), BigInteger.valueOf(4), null));
        assertEquals(0L, PeBatchOutputs.pe$settleParallel(null, BigInteger.valueOf(4), null));
        final PeSpectralRule atom = PeSpectralRule.of(HatchRole.ATOM_SPECTRAL, E_1_25,
            MTEHatchProjectEBase.PE_SPECTRAL_AMPLIFY_FIRST);
        assertFalse(atom.amplifyFirst());
        assertEquals(0L, PeBatchOutputs.pe$settleParallel(atom, BigInteger.valueOf(4), null));
    }

    /**
     * A channel whose amount is not a multiple of the count is paid the historical total, not a rounded one.
     *
     * <p>{@code PeBigOutputMath.count} multiplies the count into every exact channel, so those divide cleanly; a
     * probabilistic channel may round by one and then has no per-copy amount at all. Paying the historical total is
     * the only answer that neither invents nor destroys units, and {@link PeSpectralOutputs} names the division once.
     */
    @Test public void anIndivisibleChannelKeepsTheHistoricalTotal() {
        final Item item = new Item();
        final PeBatchOutputs ledger = new PeBatchOutputs();
        ledger.add(new ItemStack[] { new ItemStack(item, 17) }, null);
        ledger.amplify(amplifyFirst(E_1_25), 4L);
        final BigInteger historical = PeHatchArithmetic.power(BigInteger.valueOf(17), E_1_25);
        assertEquals(BigInteger.valueOf(35), historical);
        assertEquals(historical, ledger.itemAmount());
        assertNotEquals(BigInteger.valueOf(24), ledger.itemAmount());
    }

    /** Equal quantities can share a cached value, but identities must remain separate and a later settlement
     * must use its own rule and parallel factor. */
    @Test public void repeatedAmountsStaySeparateAndCacheDoesNotEscapeSettlement() {
        final PeBatchOutputs ledger = new PeBatchOutputs();
        final BigInteger amount = BigInteger.TEN.pow(21);
        ledger.add(new ItemStack(new Item(), 1), amount);
        ledger.add(new ItemStack(new Item(), 1), amount);
        ledger.add(new ItemStack(new Item(), 1), amount.add(BigInteger.ONE));
        ledger.amplify(amplifyFirst(E_1_25), 4L);
        final BigInteger equalResult = PeSpectralOutputs.amplifiedExact(amount, amplifyFirst(E_1_25), 4L);
        final BigInteger otherResult = PeSpectralOutputs.amplifiedExact(amount.add(BigInteger.ONE), amplifyFirst(E_1_25), 4L);
        assertEquals(3, ledger.rows());
        assertEquals(equalResult.multiply(BigInteger.valueOf(2)).add(otherResult), ledger.itemAmount());
        ledger.amplify(amplifyFirst(1500), 1L);
        assertEquals(PeSpectralOutputs.amplifiedExact(equalResult, amplifyFirst(1500), 1L)
            .multiply(BigInteger.valueOf(2))
            .add(PeSpectralOutputs.amplifiedExact(otherResult, amplifyFirst(1500), 1L)), ledger.itemAmount());
        assertEquals(3, ledger.rows());
    }

    /** A null rule is not a count-zero settlement: it is no bonus at all, and the ledger keeps its amounts untouched. */
    @Test public void aNullRuleLeavesTheLedgerUntouched() {
        final Item item = new Item();
        final PeBatchOutputs ledger = fourCopies(item);
        ledger.amplify(null, 4L);
        assertEquals(BigInteger.valueOf(16), ledger.itemAmount());
        ledger.amplify(null);
        assertEquals(BigInteger.valueOf(16), ledger.itemAmount());
    }
}
