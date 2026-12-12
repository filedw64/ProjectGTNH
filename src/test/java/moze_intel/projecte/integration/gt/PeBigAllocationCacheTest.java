package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.math.BigInteger;
import java.util.Random;

import org.junit.Test;

/**
 * The allocation's memoisation, checked against the algorithm it replaced.
 *
 * <p>Nothing here is a new rule: every assertion compares an instance that has been allowed to remember things with a
 * fresh instance that has not, so a cache that changed any answer - the maximum, the debit vector, the artificial one of
 * the empty matrix - fails against the original behaviour. The matrices are small on purpose: the point is the answer,
 * and the solver's own arithmetic is covered by the machines that use it.</p>
 */
public class PeBigAllocationCacheTest {

    private static PeBigAllocation build(BigInteger[] stock, BigInteger[] cost, boolean[][] matches) {
        return new PeBigAllocation(stock, cost, matches);
    }

    /** {@code maximum(cap) == min(cap, maximum(null))} - the prefix-closed feasibility the cache relies on. */
    @Test public void cappedMaximumIsTheUncappedOneMinusTheCeiling() {
        Random random = new Random(20240607L);
        for (int n = 0; n < 300; n++) {
            BigInteger[] stock = new BigInteger[1 + random.nextInt(4)];
            for (int j = 0; j < stock.length; j++) stock[j] = BigInteger.valueOf(random.nextInt(31));
            BigInteger[] cost = new BigInteger[1 + random.nextInt(3)];
            boolean[][] matches = new boolean[cost.length][stock.length];
            for (int i = 0; i < cost.length; i++) {
                cost[i] = BigInteger.valueOf(1 + random.nextInt(5));
                for (int j = 0; j < stock.length; j++) matches[i][j] = random.nextBoolean();
            }
            BigInteger uncapped = build(stock, cost, matches).maximum(null);
            for (int c = 0; c < 4; c++) {
                BigInteger ceiling = BigInteger.valueOf(random.nextInt(12));
                // Solved by the same order a batch uses: uncapped first, capped second.
                PeBigAllocation cached = build(stock, cost, matches);
                assertEquals(uncapped, cached.maximum(null));
                assertEquals(ceiling.min(uncapped), cached.maximum(ceiling));
                // And the capped answer alone, with no uncapped solve to remember - the pre-cache path.
                assertEquals(ceiling.min(uncapped), build(stock, cost, matches).maximum(ceiling));
            }
        }
    }

    /** The order must not matter: a capped call first must not poison the remembered uncapped answer. */
    @Test public void cappedCallFirstDoesNotChangeTheUncappedAnswer() {
        Random random = new Random(99L);
        for (int n = 0; n < 200; n++) {
            BigInteger[] stock = new BigInteger[1 + random.nextInt(3)];
            for (int j = 0; j < stock.length; j++) stock[j] = BigInteger.valueOf(random.nextInt(21));
            BigInteger[] cost = new BigInteger[1 + random.nextInt(2)];
            boolean[][] matches = new boolean[cost.length][stock.length];
            for (int i = 0; i < cost.length; i++) {
                cost[i] = BigInteger.valueOf(1 + random.nextInt(4));
                for (int j = 0; j < stock.length; j++) matches[i][j] = random.nextBoolean();
            }
            BigInteger expected = build(stock, cost, matches).maximum(null);
            PeBigAllocation other = build(stock, cost, matches);
            other.maximum(BigInteger.valueOf(random.nextInt(6)));
            assertEquals(expected, other.maximum(null));
            assertEquals(expected, other.maximum(null));
        }
    }

    /** The remembered vector is the solved one, and neither side can reach the cache through its array. */
    @Test public void repeatedAllocationReturnsTheSameVectorAndCopiesIt() {
        BigInteger[] stock = {BigInteger.valueOf(10), BigInteger.ZERO, BigInteger.valueOf(4)};
        BigInteger[] cost = {BigInteger.ONE, BigInteger.valueOf(2)};
        boolean[][] matches = {{true, true, false}, {false, true, true}};
        PeBigAllocation fresh = build(stock, cost, matches);
        // Two is the most this matrix can pay: ingredient 1 costs 2 and the only stock it matches is 4.
        BigInteger[] first = fresh.allocate(BigInteger.valueOf(2));
        assertNotNull(first);
        BigInteger[] expected = first.clone();
        // A caller that scribbles on the vector it was given must not corrupt the next answer.
        for (int j = 0; j < first.length; j++) first[j] = BigInteger.valueOf(-1);
        assertArrayEquals(expected, fresh.allocate(BigInteger.valueOf(2)));
        assertArrayEquals(expected, build(stock, cost, matches).allocate(BigInteger.valueOf(2)));
        // A different count is still solved, never served from the vector of another count.
        BigInteger[] other = fresh.allocate(BigInteger.ONE);
        assertArrayEquals(build(stock, cost, matches).allocate(BigInteger.ONE), other);
    }

    /** No consumed input: the uncapped call keeps its artificial one, and a capped call keeps answering the ceiling. */
    @Test public void emptyIngredientMatrixKeepsTheArtificialOne() {
        PeBigAllocation allocation = build(new BigInteger[] {BigInteger.TEN},
            new BigInteger[0], new boolean[0][]);
        assertEquals(BigInteger.ONE, allocation.maximum(null));
        assertEquals(BigInteger.valueOf(7), allocation.maximum(BigInteger.valueOf(7)));
        assertEquals(BigInteger.ONE, allocation.maximum(null));
    }

    /** A stock that cannot pay anything still answers zero, and the width of the debit vector is the stock's. */
    @Test public void emptyStockAnswersZeroAndReportsItsWidth() {
        BigInteger[] stock = {BigInteger.ZERO, BigInteger.ZERO};
        BigInteger[] cost = {BigInteger.ONE};
        boolean[][] matches = {{true, true}};
        PeBigAllocation allocation = build(stock, cost, matches);
        assertEquals(BigInteger.ZERO, allocation.maximum(null));
        assertEquals(BigInteger.ZERO, allocation.maximum(BigInteger.TEN));
        assertEquals(2, allocation.sources());
        BigInteger[] debit = allocation.allocate(BigInteger.ZERO);
        assertNotNull(debit);
        assertEquals(2, debit.length);
    }
}
