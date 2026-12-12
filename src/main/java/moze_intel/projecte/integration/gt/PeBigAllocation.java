package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.Arrays;

/** Exact allocation across overlapping ore/wildcard ingredient sets. No iteration over recipe count. */
public final class PeBigAllocation {
    private final BigInteger[] stock, cost;
    private final boolean[][] matches;
    /**
     * The compressed problem: one node per run of interchangeable sources, with its summed capacity, its match row and
     * the real stacks behind it. A run is only interchangeable when the caller says the stacks are the same item (or
     * fluid) with the same tag <em>and</em> the columns agree <em>and</em> the run is contiguous in source order - the
     * last condition is what makes the compression a relabelling rather than a different problem (see {@link #nodes()}).
     */
    private final BigInteger[] nodeStock;
    private final boolean[][] nodeMatches;
    private final int[][] nodeMembers;
    /** Per-ingredient stock totals: a pure function of the frozen {@code stock}/{@code matches}, so computed once. */
    private BigInteger[] totals;
    /** {@link #maximum(BigInteger)} with no ceiling, solved once and answered from here afterwards. */
    private BigInteger maxByStock;
    private boolean maxByStockKnown;
    /** The last count that was allocated, and the vector that paid it - see {@link #allocate(BigInteger)}. */
    private BigInteger cachedParallels;
    private BigInteger[] cachedDebit;

    /** No compression: every source is its own node. The one-argument-short form of {@link #PeBigAllocation(BigInteger[], BigInteger[], boolean[][], int[])}. */
    public PeBigAllocation(BigInteger[] stock, BigInteger[] cost, boolean[][] matches) {
        this(stock, cost, matches, null);
    }

    /**
     * @param group one entry per source: sources sharing a value hold the same item (or fluid) with the same tag and are
     *              therefore interchangeable, so the solver may pay an ingredient from any of them. {@code null} keeps
     *              every source separate.
     */
    public PeBigAllocation(BigInteger[] stock, BigInteger[] cost, boolean[][] matches, int[] group) {
        this.stock = stock.clone(); this.cost = cost.clone();
        if (cost.length != matches.length) throw new IllegalArgumentException("Ingredient matrix");
        this.matches = new boolean[matches.length][];
        for (BigInteger value : stock) if (value.signum() < 0) throw new IllegalArgumentException("Negative stock");
        for (int i = 0; i < cost.length; i++) {
            if (cost[i].signum() <= 0 || matches[i].length != stock.length) throw new IllegalArgumentException("Ingredient cost");
            this.matches[i] = matches[i].clone();
        }
        if (group != null && group.length != stock.length) throw new IllegalArgumentException("Source groups");
        // A source with no stock is inert - its super-source edge is zero and flow is conserved, so nothing can pass
        // through it - and its debit is zero in every solve. It therefore joins no node and costs the solver nothing.
        int[] nodeOf = new int[stock.length], nodeSize = new int[stock.length], nodeHead = new int[stock.length];
        Arrays.fill(nodeOf, -1);
        int nodes = 0;
        for (int j = 0; j < stock.length; j++) {
            if (stock[j].signum() == 0) continue;
            if (nodes > 0 && sameGroup(group, nodeHead[nodes - 1], j)
                && sameColumn(this.matches, nodeHead[nodes - 1], j)) {
                nodeSize[nodes - 1]++; nodeOf[j] = nodes - 1;
            } else {
                nodeHead[nodes] = j; nodeSize[nodes] = 1; nodeOf[j] = nodes; nodes++;
            }
        }
        nodeStock = new BigInteger[nodes];
        nodeMembers = new int[nodes][];
        nodeMatches = new boolean[cost.length][nodes];
        int[] filled = new int[nodes];
        for (int t = 0; t < nodes; t++) {
            nodeStock[t] = BigInteger.ZERO; nodeMembers[t] = new int[nodeSize[t]];
            for (int i = 0; i < cost.length; i++) nodeMatches[i][t] = this.matches[i][nodeHead[t]];
        }
        for (int j = 0; j < stock.length; j++) if (nodeOf[j] >= 0) {
            int t = nodeOf[j];
            nodeStock[t] = nodeStock[t].add(stock[j]);
            nodeMembers[t][filled[t]++] = j;
        }
    }

    /** The number of sources (the width of the debit vector) - for diagnostics only, it reads no state. */
    public int sources() {
        return stock.length;
    }

    /** The number of nodes the solver actually runs on, after {@link #PeBigAllocation(BigInteger[], BigInteger[], boolean[][], int[])}. */
    public int nodes() {
        return nodeStock.length;
    }

    /**
     * The largest count the stock can pay, capped by {@code ceiling} when it is not {@code null}.
     *
     * <p><b>A ceiling is a min, not a second search.</b> Feasibility is prefix-closed: when {@code p} can be allocated then
     * every smaller count can be too - scale that flow down, since every capacity is linear in {@code p} and the stock
     * edges only shrink - so {@code maximum(c)} is exactly {@code min(c, maximum(null))}. The uncapped answer is therefore
     * solved once and remembered, and a capped call costs one comparison instead of another full solve. That is worth the
     * field because every batch asks in that order: {@code maximum(null)} in build, {@code maximum(cap)} in reserve.</p>
     *
     * <p><b>Nothing about an answer changes.</b> The no-input case is answered before the cache is consulted, because an
     * uncapped call must keep refusing to report an infinite batch (that artificial 1 is not a property of the stock and
     * must never be reused as one). The bisection below is exact for the same prefix-closed reason.</p>
     */
    public BigInteger maximum(BigInteger ceiling) {
        if (ceiling != null && ceiling.signum() < 0) throw new IllegalArgumentException("Negative cap");
        // No consumed input: nothing scales with the count, so the only bound is the ceiling itself - and an uncapped call
        // still answers the artificial ONE of the original implementation, which is why this case cannot use the cache.
        if (cost.length == 0) return ceiling == null ? BigInteger.ONE : ceiling;
        if (ceiling == null) {
            if (!maxByStockKnown) {
                maxByStock = maximumUncached(null);
                maxByStockKnown = true;
            }
            return maxByStock;
        }
        return maxByStockKnown ? ceiling.min(maxByStock) : maximumUncached(ceiling);
    }

    /** One bound per ingredient, then a bisection only when those bounds are jointly unreachable. */
    private BigInteger maximumUncached(BigInteger ceiling) {
        BigInteger upper = ceiling;
        if (totals == null) {
            totals = new BigInteger[cost.length];
            for (int i = 0; i < cost.length; i++) {
                BigInteger total = BigInteger.ZERO;
                for (int t = 0; t < nodeStock.length; t++) if (nodeMatches[i][t]) total = total.add(nodeStock[t]);
                totals[i] = total;
            }
        }
        for (int i = 0; i < cost.length; i++) {
            BigInteger bound = totals[i].divide(cost[i]);
            upper = upper == null ? bound : upper.min(bound);
        }
        // No consumed input and no numerical cap cannot produce an actually infinite finite batch.
        if (upper == null) upper = BigInteger.ONE;
        if (allocate(upper) != null) return upper;
        BigInteger low = BigInteger.ZERO;
        while (low.compareTo(upper) < 0) {
            BigInteger mid = low.add(upper).add(BigInteger.ONE).shiftRight(1);
            if (allocate(mid) == null) upper = mid.subtract(BigInteger.ONE); else low = mid;
        }
        return low;
    }

    /**
     * The exact debit vector of {@code parallels}, or {@code null} when the stock cannot pay it.
     *
     * <p><b>One solve per count.</b> The result is a pure function of this instance (frozen by the constructor) and the
     * count, and every batch asks for the same count twice: the search above proves {@code p} feasible, then the
     * reservation spends exactly that {@code p}. The vector is remembered for that one count and handed back, copied in
     * and out so no caller can reach the cache through the array it received.</p>
     *
     * <p><b>The solve runs on the compressed graph.</b> Two sources that the constructor folded into one node were
     * interchangeable by construction, so paying {@code d} out of the node and paying {@code d} out of its members (filling
     * them in source order) are two descriptions of one debit: every member is the same ingredient set, the capacity that
     * binds an augmented path is the ingredient's own, and summing the members' capacities is therefore exactly the
     * node's. What the merged run may choose differently is <em>which member</em> pays - and because the fold only ever
     * joins a contiguous run of one caller-declared group, the members are spent in the order the uncompressed solver
     * would have spent them anyway ("first stack that still has room", ascending index).</p>
     *
     * <p>The graph is sparse: only the edges a transportation problem has (super source to node, node to each ingredient
     * it matches, ingredient to sink) exist, in ascending target order, so one augmenting search costs the edges it walks
     * instead of the whole {@code V x V} matrix - which at 2329 sources is the difference between a few million reads and
     * a few thousand per iteration.</p>
     */
    public BigInteger[] allocate(BigInteger parallels) {
        if (parallels.signum() < 0) throw new IllegalArgumentException("Negative parallels");
        if (cachedParallels != null && cachedParallels.equals(parallels)) return cachedDebit.clone();
        final int nodeCount = nodeStock.length, ingredients = cost.length;
        final int sink = nodeCount + ingredients + 1, graphNodes = sink + 1;
        int pairs = 0;
        for (int i = 0; i < ingredients; i++) for (int t = 0; t < nodeCount; t++) if (nodeMatches[i][t]) pairs++;
        final int edges = nodeCount + pairs + ingredients;
        final int[] from = new int[2 * edges], to = new int[2 * edges];
        final BigInteger[] residual = new BigInteger[2 * edges];
        final int[] degree = new int[graphNodes];
        // Insertion order is the search order: the super-source edges first, then node-to-ingredient in ingredient-major
        // order, then ingredient-to-sink - which makes every node's incident edge list ascending by target, the exact
        // order the dense matrix used to be scanned in, so the augmenting paths are the ones the old solver found.
        int at = 0;
        for (int t = 0; t < nodeCount; t++) at = link(from, to, residual, degree, at, 0, 1 + t, nodeStock[t]);
        final BigInteger[] amount = new BigInteger[ingredients];
        BigInteger required = BigInteger.ZERO;
        for (int i = 0; i < ingredients; i++) {
            amount[i] = cost[i].multiply(parallels);
            required = required.add(amount[i]);
            for (int t = 0; t < nodeCount; t++) if (nodeMatches[i][t]) {
                at = link(from, to, residual, degree, at, 1 + t, 1 + nodeCount + i, amount[i]);
            }
        }
        for (int i = 0; i < ingredients; i++) {
            at = link(from, to, residual, degree, at, 1 + nodeCount + i, sink, amount[i]);
        }
        final int[] start = new int[graphNodes + 1], adjacency = new int[2 * edges], cursor = new int[graphNodes];
        for (int node = 0; node < graphNodes; node++) start[node + 1] = start[node] + degree[node];
        System.arraycopy(start, 0, cursor, 0, graphNodes);
        for (int edge = 0; edge < 2 * edges; edge++) adjacency[cursor[from[edge]]++] = edge;
        final int[] prev = new int[graphNodes];
        final ArrayDeque<Integer> queue = new ArrayDeque<>();
        BigInteger flow = BigInteger.ZERO;
        while (flow.compareTo(required) < 0) {
            Arrays.fill(prev, -1); prev[0] = 0; queue.clear(); queue.add(0);
            while (!queue.isEmpty() && prev[sink] < 0) {
                final int node = queue.remove();
                for (int a = start[node]; a < start[node + 1]; a++) {
                    final int edge = adjacency[a], target = to[edge];
                    if (prev[target] < 0 && residual[edge].signum() > 0) { prev[target] = edge; queue.add(target); }
                }
            }
            if (prev[sink] < 0) return null;
            BigInteger moved = required.subtract(flow);
            for (int node = sink; node != 0; node = from[prev[node]]) moved = moved.min(residual[prev[node]]);
            for (int node = sink; node != 0; node = from[prev[node]]) {
                final int edge = prev[node];
                residual[edge] = residual[edge].subtract(moved);
                residual[edge ^ 1] = residual[edge ^ 1].add(moved);
            }
            flow = flow.add(moved);
        }
        final BigInteger[] debit = new BigInteger[stock.length];
        Arrays.fill(debit, BigInteger.ZERO);
        for (int t = 0; t < nodeCount; t++) {
            // Edge 2 * t is the super source's edge to this node, so what is left of it is the node's unpaid capacity.
            BigInteger left = nodeStock[t].subtract(residual[2 * t]);
            for (int member : nodeMembers[t]) {
                if (left.signum() == 0) break;
                final BigInteger take = left.min(stock[member]);
                debit[member] = take; left = left.subtract(take);
            }
            if (left.signum() != 0) throw new IllegalStateException("Node debit exceeds its members");
        }
        cachedParallels = parallels;
        cachedDebit = debit.clone();
        return debit;
    }

    /** Adds one edge and its reverse, and returns the next free slot of the pair arrays. */
    private static int link(int[] from, int[] to, BigInteger[] residual, int[] degree, int at, int tail, int head,
        BigInteger capacity) {
        from[at] = tail; to[at] = head; residual[at] = capacity; degree[tail]++;
        from[at + 1] = head; to[at + 1] = tail; residual[at + 1] = BigInteger.ZERO; degree[head]++;
        return at + 2;
    }

    /** Whether the caller declared both sources interchangeable ({@code null} declares nothing). */
    private static boolean sameGroup(int[] group, int a, int b) {
        return group != null && group[a] == group[b];
    }

    /** Whether two sources reach exactly the same ingredients - the second half of interchangeability. */
    private static boolean sameColumn(boolean[][] rows, int a, int b) {
        for (boolean[] row : rows) if (row[a] != row[b]) return false;
        return true;
    }
}
