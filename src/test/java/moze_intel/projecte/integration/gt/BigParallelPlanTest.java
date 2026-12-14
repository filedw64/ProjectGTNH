package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;
import java.math.BigInteger;
import java.util.Random;
import org.junit.Test;

public class BigParallelPlanTest {
    private static BigInteger n(long value) { return BigInteger.valueOf(value); }
    @Test public void onePlanExceedsLongWithoutBatchLoops() {
        BigInteger stock = BigInteger.ONE.shiftLeft(120);
        PeBigAllocation plan = new PeBigAllocation(new BigInteger[] {stock}, new BigInteger[] {n(3)},
            new boolean[][] {{true}});
        BigInteger parallel = plan.maximum(null);
        assertEquals(stock.divide(n(3)), parallel);
        assertEquals(parallel.multiply(n(3)), plan.allocate(parallel)[0]);
    }
    @Test public void overlappingIngredientsCannotDoubleSpend() {
        PeBigAllocation plan = new PeBigAllocation(new BigInteger[] {n(10), n(10)},
            new BigInteger[] {n(1), n(1)}, new boolean[][] {{true, true}, {true, false}});
        assertEquals(n(10), plan.maximum(null));
        assertNull(plan.allocate(n(11)));
        assertArrayEquals(new BigInteger[] {n(10), n(10)}, plan.allocate(n(10)));
    }
    @Test public void flowFindsAnAlternativeToGreedyChoice() {
        PeBigAllocation plan = new PeBigAllocation(new BigInteger[] {n(5), n(5)},
            new BigInteger[] {n(1), n(1)}, new boolean[][] {{true, true}, {true, false}});
        assertArrayEquals(new BigInteger[] {n(5), n(5)}, plan.allocate(n(5)));
    }
    @Test public void energyCapUsesWholeDurationAndNoSentinel() {
        BigInteger unit = n(Long.MAX_VALUE).multiply(n(500));
        BigInteger count = BigInteger.ONE.shiftLeft(100);
        assertEquals(count, PeBigOutputMath.energyCap(unit.multiply(count).add(unit.subtract(n(1))), unit));
        assertNull(PeBigOutputMath.energyCap(n(0), n(0)));
    }
    @Test public void nativeSubTickEnergyRatioDoesNotRoundEachRecipe() {
        assertEquals(n(128), PeBigOutputMath.ceilDivide(n(128).multiply(n(8)), n(8)));
        assertEquals(n(16), PeBigOutputMath.ceilDivide(n(128), n(8)));
        assertEquals(n(1), PeBigOutputMath.ceilDivide(n(1), n(8)));
        assertEquals(n(2), PeBigOutputMath.ceilDivide(n(9), n(8)));
    }
    @Test public void emptyConsumptionRemainsFinite() {
        PeBigAllocation plan = new PeBigAllocation(new BigInteger[0], new BigInteger[0], new boolean[0][]);
        assertEquals(n(1), plan.maximum(null));
        assertEquals(n(100), plan.maximum(n(100)));
    }
    @Test public void exactOutputsKeepAllBitsBeyondDoubleAndLong() {
        BigInteger count = BigInteger.ONE.shiftLeft(100).multiply(n(10000));
        BigInteger expected = count.multiply(n(37)).multiply(n(1234)).divide(n(10000));
        assertEquals(expected, PeBigOutputMath.count(count, n(37), 1234, true, new Random(1)));
    }
    @Test(expected = IllegalArgumentException.class) public void rejectFractionalExactOutput() {
        PeBigOutputMath.count(n(1), n(1), 5000, true, new Random(1));
    }
    @Test public void randomSmallNetworksRespectEveryStock() {
        Random random = new Random(19);
        for (int round = 0; round < 200; round++) {
            BigInteger[] stock = {n(random.nextInt(15)), n(random.nextInt(15)), n(random.nextInt(15))};
            boolean[][] matches = {{random.nextBoolean(), random.nextBoolean(), random.nextBoolean()},
                {random.nextBoolean(), random.nextBoolean(), random.nextBoolean()}};
            PeBigAllocation plan = new PeBigAllocation(stock, new BigInteger[] {n(2), n(3)}, matches);
            BigInteger maximum = plan.maximum(null);
            BigInteger[] debit = plan.allocate(maximum);
            assertNotNull(debit); assertNull(plan.allocate(maximum.add(n(1))));
            BigInteger total = n(0);
            for (int i = 0; i < stock.length; i++) {
                assertTrue(debit[i].signum() >= 0); assertTrue(debit[i].compareTo(stock[i]) <= 0);
                total = total.add(debit[i]);
            }
            assertEquals(maximum.multiply(n(5)), total);
        }
    }
}
