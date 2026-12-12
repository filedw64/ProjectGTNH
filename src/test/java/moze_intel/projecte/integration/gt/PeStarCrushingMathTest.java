package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The star crushing arithmetic: the lattice count {@code N} and one ore component's expected count.
 *
 * <p><b>Why none of these assertions can rot.</b> Each one re-derives the same number a different way instead of
 * recording what today's code prints:</p>
 * <ul>
 * <li>{@link PeStarCrushing#pe$latticeCount(int)} decides membership with a {@code double} bound
 * {@code i*i + j*j + k*k < (r + 0.5)^2}; the loop here decides it with the integer inequality
 * {@code 4*(i*i + j*j + k*k) < (2r + 1)^2}. The two are the same predicate over the integers, so a rewrite of the
 * boundary form cannot make this comparison pass by accident - and a genuine off-by-one cannot make it pass at all.</li>
 * <li>{@code N(r + 1) > N(r)} has a constructive proof: the point {@code (r + 1, 0, 0)} satisfies
 * {@code (r + 1)^2 < (r + 1.5)^2} but not {@code (r + 1)^2 < (r + 0.5)^2}, so every shell adds at least one point.</li>
 * <li>{@code sum(expected) <= N} follows from the weights summing to {@code totalWeight} and every component being
 * floored; it holds for every weight table, not for the shipped ones.</li>
 * </ul>
 *
 * <p><b>Only the arithmetic is here.</b> The products of a meteor, its reagent filtering and the NEI page all need
 * BloodMagic and GregTech, so this class touches nothing but the two static number functions - which is also why it runs
 * in a JVM with no Minecraft runtime beyond what the class path already carries.</p>
 */
public class PeStarCrushingMathTest {

    /**
     * One independent triple loop, integer predicate: {@code 4*d^2 < (2r+1)^2} is exactly {@code d^2 < (r+0.5)^2} with
     * both sides multiplied by four, so no rounding is involved anywhere.
     */
    private static int latticeByIntegerLoop(int radius) {
        final long limit = (2L * radius + 1L) * (2L * radius + 1L);
        int count = 0;
        for (int i = -radius; i <= radius; i++) {
            for (int j = -radius; j <= radius; j++) {
                for (int k = -radius; k <= radius; k++) {
                    if (4L * (i * i + j * j + k * k) < limit) count++;
                }
            }
        }
        return count;
    }

    /**
     * {@code Meteor#createMeteorImpact}'s own loop, written with the {@code float} bound that method uses. Kept separate
     * from {@link #latticeByIntegerLoop} because it pins a different claim: that the {@code double} bound in
     * {@link PeStarCrushing#pe$latticeCount(int)} never moves a point across the boundary relative to the {@code float}
     * one the impact runs.
     */
    private static int latticeByFloatLoop(int radius) {
        final float limit = (radius + 0.5f) * (radius + 0.5f);
        int count = 0;
        for (int i = -radius; i <= radius; i++) {
            for (int j = -radius; j <= radius; j++) {
                for (int k = -radius; k <= radius; k++) {
                    if (i * i + j * j + k * k < limit) count++;
                }
            }
        }
        return count;
    }

    /**
     * The table arithmetic of {@code PeStarCrushingBlood#pe$expected}: {@code totalWeight} is the sum of the table and
     * every component is floored on its own. The entry point under test is
     * {@link PeStarCrushing#pe$expectedCount(int, int, int, float)}; this helper only walks a table with it.
     */
    private static int sumOverTable(int lattice, int[] weights, float fillerChance) {
        int totalWeight = 0;
        for (int weight : weights) totalWeight += weight;
        int sum = 0;
        for (int weight : weights) sum += PeStarCrushing.pe$expectedCount(lattice, weight, totalWeight, fillerChance);
        return sum;
    }

    private static final int[] SHIPPED_SHAPE_A = { 250, 1080, 575, 710 };
    private static final int[] SHIPPED_SHAPE_B = { 1, 2, 3, 4, 5, 6, 7, 8, 9 };
    private static final int[] SINGLE = { 1000 };
    private static final int[] SEVEN_EQUAL = { 1, 1, 1, 1, 1, 1, 1 };
    private static final int[][] TABLES = { SHIPPED_SHAPE_A, SHIPPED_SHAPE_B, SINGLE, SEVEN_EQUAL };
    private static final int[] LATTICES = { 1, 7, 100, 179, 739, 1791, 18853 };
    private static final float[] FILLERS = { 0.0f, 25.0f, 42.5f, 75.0f, 100.0f };

    /**
     * {@code N} against an independent integer loop over the same set of points, for every radius the module can see.
     * The clamp at the low end is part of the contract ({@code Meteor#getNewRadius} never returns less than 1), so it is
     * applied here explicitly rather than hidden inside the reimplementation.
     */
    @Test
    public void theLatticeCountAgreesWithAnIndependentIntegerLoop() {
        for (int radius = 0; radius <= 24; radius++) {
            final int effective = Math.max(radius, 1);
            assertEquals("radius " + radius + " (effective " + effective + ")",
                latticeByIntegerLoop(effective), PeStarCrushing.pe$latticeCount(radius));
        }
    }

    /**
     * The same count under the {@code float} bound {@code Meteor#createMeteorImpact} uses. {@code (r + 0.5)^2} is exact
     * in both formats for these radii and every lattice distance is an integer, so the two bounds agree point by point.
     */
    @Test
    public void theDoubleBoundaryKeepsEveryPointTheFloatLoopKeeps() {
        for (int radius = 1; radius <= 64; radius++) {
            assertEquals("radius " + radius, latticeByFloatLoop(radius), PeStarCrushing.pe$latticeCount(radius));
        }
    }

    /**
     * Monotonicity, and the answer to "what is {@code N(0)}": neither 0 nor 1, because the radius is clamped to at least
     * 1, so {@code N(0) == N(1)} and that value covers the origin plus its six axis neighbours at the very least.
     */
    @Test
    public void theLatticeCountGrowsStrictlyFromOneAndClampsZeroToOne() {
        // N(0) 既不是 0 也不是 1:半径在 Meteor#getNewRadius 里被夹到至少 1,两句合起来就是 N(0) == N(1)。
        assertEquals(PeStarCrushing.pe$latticeCount(1), PeStarCrushing.pe$latticeCount(0));
        // 原点和六个轴邻居的平方距离都不超过 1,而边界是 2.25:所以半径 1 的球不可能少于 7 个点。
        assertTrue("the clamped sphere must contain at least the origin and its axis neighbours",
            PeStarCrushing.pe$latticeCount(0) >= 7);
        int previous = PeStarCrushing.pe$latticeCount(1);
        for (int radius = 2; radius <= 40; radius++) {
            final int current = PeStarCrushing.pe$latticeCount(radius);
            assertTrue("N(" + radius + ") must exceed N(" + (radius - 1) + ")", current > previous);
            previous = current;
        }
    }

    /**
     * The emitted product set can never be larger than the blocks the impact would have placed: the weights sum to
     * {@code totalWeight}, so the shares sum to {@code oreShare <= 1} and the floors drop fractions instead of adding
     * them. The sharper bound {@code floor(N * oreShare)} is the same statement before the floors.
     */
    @Test
    public void theExpectedProductsNeverSumPastTheLattice() {
        for (int[] table : TABLES) {
            for (int lattice : LATTICES) {
                for (float filler : FILLERS) {
                    final int sum = sumOverTable(lattice, table, filler);
                    final String where = "table " + table.length + "x, N=" + lattice + ", filler=" + filler;
                    assertTrue(where + ": sum " + sum + " must stay within N", sum <= lattice);
                    final double oreShare = (100.0d - Math.min(Math.max(filler, 0.0f), 100.0f)) / 100.0d;
                    assertTrue(where + ": sum " + sum + " must stay within floor(N * oreShare)",
                        sum <= (int) Math.floor(lattice * oreShare));
                    assertTrue(where + ": flooring must not discard more than one block per component",
                        sum > lattice * oreShare - table.length);
                }
            }
        }
    }

    /**
     * Every single count is the exact share truncated, so it can neither exceed the share rounded up nor be more than
     * one block away from it. Both bounds are properties of the floor, not of any particular weight.
     */
    @Test
    public void everyCountIsItsOwnShareTruncated() {
        for (int[] table : TABLES) {
            int totalWeight = 0;
            for (int weight : table) totalWeight += weight;
            for (int lattice : LATTICES) {
                for (float filler : FILLERS) {
                    final double oreShare = (100.0d - Math.min(Math.max(filler, 0.0f), 100.0f)) / 100.0d;
                    for (int weight : table) {
                        final double share = lattice * oreShare * ((double) weight / (double) totalWeight);
                        final int count = PeStarCrushing.pe$expectedCount(lattice, weight, totalWeight, filler);
                        assertTrue("count " + count + " must not pass the share " + share + " rounded up",
                            count <= Math.ceil(share));
                        assertTrue("count " + count + " must stay within one block of " + share,
                            Math.abs(count - share) < 1.0d);
                    }
                }
            }
        }
    }

    /**
     * The two degenerate tables: no components at all, and a table whose total weight is zero. Neither may divide by
     * zero, and neither may emit anything.
     */
    @Test
    public void anEmptyTableAndAZeroTotalWeightYieldNothing() {
        // 空表:一个分量都没有,循环一次都不转,和就是 0。
        assertEquals(0, sumOverTable(18853, new int[0], 0.0f));
        // totalWeight == 0:守卫先返回,除法根本不会被执行;权重为 0 的那一条也走同一个守卫。
        assertEquals(0, PeStarCrushing.pe$expectedCount(18853, 5, 0, 0.0f));
        assertEquals(0, PeStarCrushing.pe$expectedCount(18853, 5, 0, 100.0f));
        assertEquals(0, PeStarCrushing.pe$expectedCount(18853, 0, 5, 0.0f));
        // 格子数非正同样什么都不产出:调用方算错半径不该换来一个负数产量。
        assertEquals(0, PeStarCrushing.pe$expectedCount(0, 5, 5, 0.0f));
        assertEquals(0, PeStarCrushing.pe$expectedCount(-1, 5, 5, 0.0f));
    }

    /**
     * {@code fillerChance} is clamped to 0..100 the way {@code Meteor#clampNumericalValues} does it, so a pack that
     * writes a nonsense field cannot make the ore share negative - which would otherwise emit a negative count - or
     * above one.
     */
    @Test
    public void theOreShareIsClampedOnBothEnds() {
        for (int weight : SHIPPED_SHAPE_A) {
            assertEquals(PeStarCrushing.pe$expectedCount(18853, weight, 2615, 0.0f),
                PeStarCrushing.pe$expectedCount(18853, weight, 2615, -50.0f));
            assertEquals(PeStarCrushing.pe$expectedCount(18853, weight, 2615, 100.0f),
                PeStarCrushing.pe$expectedCount(18853, weight, 2615, 250.0f));
            // 矿石分支的概率归零,产量就必须归零,而不是负数。
            assertEquals(0, PeStarCrushing.pe$expectedCount(18853, weight, 2615, 100.0f));
        }
    }
}
