package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Random;

import org.junit.Test;

/**
 * The source fold: a run of interchangeable stacks is solved as one node and its debit is split back over the real stacks.
 *
 * <p>Every case is measured against {@link Dense}, the solver as it stood before the fold (a {@code V x V} capacity matrix
 * and one node per source), so a fold that changed any answer fails here rather than in a machine. What the two are
 * allowed to disagree about is only <em>which member of a run</em> pays - the two are the same item with the same tag by
 * construction, and {@link #theSplitFillsMembersInOrder} fixes that order explicitly.</p>
 */
public class PeBigAllocationMergeTest {

    /** The pre-fold solver, kept verbatim: the answer of record for every comparison here. */
    private static final class Dense {
        private final BigInteger[] stock, cost;
        private final boolean[][] matches;

        private Dense(BigInteger[] stock, BigInteger[] cost, boolean[][] matches) {
            this.stock = stock.clone(); this.cost = cost.clone();
            this.matches = new boolean[matches.length][];
            for (int i = 0; i < matches.length; i++) this.matches[i] = matches[i].clone();
        }

        private BigInteger maximum(BigInteger ceiling) {
            BigInteger upper = ceiling;
            for (int i = 0; i < cost.length; i++) {
                BigInteger total = BigInteger.ZERO;
                for (int j = 0; j < stock.length; j++) if (matches[i][j]) total = total.add(stock[j]);
                BigInteger bound = total.divide(cost[i]);
                upper = upper == null ? bound : upper.min(bound);
            }
            if (upper == null) upper = BigInteger.ONE;
            if (allocate(upper) != null) return upper;
            BigInteger low = BigInteger.ZERO;
            while (low.compareTo(upper) < 0) {
                BigInteger mid = low.add(upper).add(BigInteger.ONE).shiftRight(1);
                if (allocate(mid) == null) upper = mid.subtract(BigInteger.ONE); else low = mid;
            }
            return low;
        }

        private BigInteger[] allocate(BigInteger parallels) {
            int need = stock.length + 1, sink = need + cost.length;
            BigInteger[][] capacity = new BigInteger[sink + 1][sink + 1];
            for (BigInteger[] row : capacity) Arrays.fill(row, BigInteger.ZERO);
            BigInteger required = BigInteger.ZERO;
            for (int j = 0; j < stock.length; j++) capacity[0][j + 1] = stock[j];
            for (int i = 0; i < cost.length; i++) {
                BigInteger amount = cost[i].multiply(parallels);
                required = required.add(amount); capacity[need + i][sink] = amount;
                for (int j = 0; j < stock.length; j++) if (matches[i][j]) capacity[j + 1][need + i] = amount;
            }
            BigInteger flow = BigInteger.ZERO;
            while (flow.compareTo(required) < 0) {
                int[] prev = new int[sink + 1]; Arrays.fill(prev, -1); prev[0] = 0;
                ArrayDeque<Integer> queue = new ArrayDeque<>(); queue.add(0);
                while (!queue.isEmpty() && prev[sink] < 0) {
                    int from = queue.remove();
                    for (int to = 1; to <= sink; to++) if (prev[to] < 0 && capacity[from][to].signum() > 0) {
                        prev[to] = from; queue.add(to);
                    }
                }
                if (prev[sink] < 0) return null;
                BigInteger moved = required.subtract(flow);
                for (int node = sink; node != 0; node = prev[node]) moved = moved.min(capacity[prev[node]][node]);
                for (int node = sink; node != 0; node = prev[node]) {
                    int from = prev[node]; capacity[from][node] = capacity[from][node].subtract(moved);
                    capacity[node][from] = capacity[node][from].add(moved);
                }
                flow = flow.add(moved);
            }
            BigInteger[] debit = new BigInteger[stock.length];
            for (int j = 0; j < stock.length; j++) debit[j] = stock[j].subtract(capacity[0][j + 1]);
            return debit;
        }
    }

    /** Per-ingredient totals of one debit vector - the quantity the fold must leave untouched. */
    private static BigInteger[] byIngredient(BigInteger[] debit, boolean[][] matches, int sources) {
        BigInteger[] out = new BigInteger[matches.length];
        for (int i = 0; i < matches.length; i++) {
            BigInteger total = BigInteger.ZERO;
            for (int j = 0; j < sources; j++) if (matches[i][j]) total = total.add(debit[j]);
            out[i] = total;
        }
        return out;
    }

    /** Per-run totals of one debit vector - the type-level quantity the fold must leave untouched. */
    private static BigInteger[] byRun(BigInteger[] debit, int[] group) {
        int codes = 0;
        for (int code : group) codes = Math.max(codes, code + 1);
        BigInteger[] out = new BigInteger[codes];
        Arrays.fill(out, BigInteger.ZERO);
        for (int j = 0; j < debit.length; j++) out[group[j]] = out[group[j]].add(debit[j]);
        return out;
    }

    /** Contiguous runs of equal codes: the only shape a caller may declare, see the constructor's {@code group}. */
    private static int[] runs(int sources) {
        int[] group = new int[sources];
        int at = 0, code = 0;
        while (at < sources) {
            int length = Math.min(sources - at, 1 + (at % 3));
            for (int k = 0; k < length; k++) group[at + k] = code;
            at += length; code++;
        }
        return group;
    }

    /**
     * Random small problems, folded against uncompressed: the same maximum, the same feasibility for every count, the same
     * per-ingredient totals and the same per-run totals. The fold folds nothing into a different problem here.
     */
    @Test public void foldedAnswersMatchTheUncompressedSolver() {
        Random random = new Random(20240611L);
        for (int round = 0; round < 400; round++) {
            int sources = 1 + random.nextInt(6), ingredients = 1 + random.nextInt(4);
            BigInteger[] stock = new BigInteger[sources];
            for (int j = 0; j < sources; j++) stock[j] = BigInteger.valueOf(random.nextInt(5) == 0 ? 0 : random.nextInt(25));
            BigInteger[] cost = new BigInteger[ingredients];
            boolean[][] matches = new boolean[ingredients][sources];
            int[] group = runs(sources);
            for (int i = 0; i < ingredients; i++) {
                cost[i] = BigInteger.valueOf(1 + random.nextInt(6));
                for (int j = 0; j < sources; j++) matches[i][j] = random.nextInt(4) != 0;
                // A declared run reaches the same ingredients from every member - the caller's promise, made true here.
                for (int j = 1; j < sources; j++) if (group[j] == group[j - 1]) matches[i][j] = matches[i][j - 1];
            }
            Dense dense = new Dense(stock, cost, matches);
            PeBigAllocation folded = new PeBigAllocation(stock, cost, matches, group);
            PeBigAllocation flat = new PeBigAllocation(stock, cost, matches);
            BigInteger maximum = dense.maximum(null);
            assertEquals(maximum, flat.maximum(null));
            assertEquals(maximum, folded.maximum(null));
            BigInteger ceiling = BigInteger.valueOf(random.nextInt(15));
            assertEquals(dense.maximum(ceiling), flat.maximum(ceiling));
            assertEquals(dense.maximum(ceiling), folded.maximum(ceiling));
            for (int c = 0; c < 8; c++) {
                BigInteger parallels = BigInteger.valueOf(random.nextInt(12));
                BigInteger[] expected = dense.allocate(parallels);
                BigInteger[] uncompressed = flat.allocate(parallels);
                BigInteger[] compressed = folded.allocate(parallels);
                if (expected == null) { assertNull(uncompressed); assertNull(compressed); continue; }
                assertNotNull(uncompressed); assertNotNull(compressed);
                // Without a fold the solver must reproduce the old value for value, source by source.
                assertArrayEquals(expected, uncompressed);
                for (int j = 0; j < sources; j++) assertTrue(compressed[j].compareTo(stock[j]) <= 0);
                assertArrayEquals(byIngredient(expected, matches, sources), byIngredient(compressed, matches, sources));
                assertArrayEquals(byRun(expected, group), byRun(compressed, group));
            }
        }
    }

    /**
     * The shape of a 5 TB batch: one item, 2329 stacks (the most a {@code BigInteger} count of 2.1e9 each can carry), four
     * ingredients every stack matches. One node, and the answer is the hand-computed aggregate bound - the same number
     * the uncompressed solver returns, which cannot be run here at this size (it is minutes of matrix work).
     */
    @Test public void aRunOfOneItemBecomesOneNode() {
        int sources = 2329;
        BigInteger[] stock = new BigInteger[sources];
        Arrays.fill(stock, BigInteger.valueOf(Integer.MAX_VALUE));
        BigInteger[] cost = {BigInteger.valueOf(16), BigInteger.valueOf(17), BigInteger.valueOf(18), BigInteger.valueOf(19)};
        boolean[][] matches = new boolean[cost.length][sources];
        for (boolean[] row : matches) Arrays.fill(row, true);
        int[] group = new int[sources];
        PeBigAllocation folded = new PeBigAllocation(stock, cost, matches, group);
        assertEquals(sources, folded.sources());
        assertEquals(1, folded.nodes());
        BigInteger total = BigInteger.valueOf(sources).multiply(BigInteger.valueOf(Integer.MAX_VALUE));
        assertEquals(total.divide(BigInteger.valueOf(70)), folded.maximum(null));
        // One node, four ingredients: at most one augmentation per ingredient, whatever the stack count was.
        BigInteger[] debit = folded.allocate(folded.maximum(null));
        assertNotNull(debit);
        BigInteger paid = BigInteger.ZERO;
        for (BigInteger value : debit) paid = paid.add(value);
        assertEquals(total.divide(BigInteger.valueOf(70)).multiply(BigInteger.valueOf(70)), paid);
    }

    /**
     * Only a run that is contiguous in source order may be folded, and a source with no stock joins nothing: an
     * interleaved group is a different greedy order, so it stays split, and an empty stack is inert in both solvers.
     */
    @Test public void interleavedRunsAreNotFolded() {
        BigInteger[] cost = {BigInteger.ONE};
        boolean[][] matches = {{true, true, true}};
        BigInteger[] interleaved = {BigInteger.ONE, BigInteger.ONE, BigInteger.ONE};
        assertEquals(3, new PeBigAllocation(interleaved, cost, matches, new int[] {1, 2, 1}).nodes());
        assertEquals(2, new PeBigAllocation(interleaved, cost, matches, new int[] {1, 1, 2}).nodes());
        assertEquals(3, new PeBigAllocation(interleaved, cost, matches).nodes());
        BigInteger[] empty = {BigInteger.ZERO, BigInteger.valueOf(5), BigInteger.valueOf(7)};
        PeBigAllocation folded = new PeBigAllocation(empty, cost, matches, new int[] {4, 4, 4});
        assertEquals(1, folded.nodes());
        assertEquals(3, folded.sources());
        assertArrayEquals(new BigInteger[] {BigInteger.ZERO, BigInteger.valueOf(5), BigInteger.valueOf(5)},
            folded.allocate(BigInteger.valueOf(10)));
    }

    /** The split pays the run in source order, never past a member's own stock, and never loses a unit. */
    @Test public void theSplitFillsMembersInOrder() {
        BigInteger[] stock = {BigInteger.valueOf(5), BigInteger.valueOf(7), BigInteger.valueOf(3)};
        BigInteger[] cost = {BigInteger.ONE};
        boolean[][] matches = {{true, true, true}};
        int[] group = {0, 0, 0};
        PeBigAllocation folded = new PeBigAllocation(stock, cost, matches, group);
        // Ten units out of one node of fifteen: the first member is emptied, then the second, and the third is untouched.
        assertArrayEquals(new BigInteger[] {BigInteger.valueOf(5), BigInteger.valueOf(5), BigInteger.ZERO},
            folded.allocate(BigInteger.TEN));
        // Fifteen empties the run exactly, in order.
        assertArrayEquals(new BigInteger[] {BigInteger.valueOf(5), BigInteger.valueOf(7), BigInteger.valueOf(3)},
            folded.allocate(BigInteger.valueOf(15)));
        // Sixteen is more than the run can pay, before and after the fold.
        assertNull(folded.allocate(BigInteger.valueOf(16)));
        assertNull(new PeBigAllocation(stock, cost, matches).allocate(BigInteger.valueOf(16)));
    }
}
