package moze_intel.projecte.integration.gt;

/**
 * <b>The arithmetic of integer-exact chance collapse, and nothing else.</b> No state, no GT type, no I/O - every method
 * here is a pure function of its arguments, which is what makes the four assertions at the bottom meaningful: they are
 * checkable without a machine, a world or a grid.
 *
 * <p><b>Why an integer multiple works.</b> For a recipe whose chanced item outputs carry {@code c_i} per ten thousand,
 * a batch of {@code P} parallels produces in expectation {@code stackSize_i * P * c_i / 10000}. Collapsing means choosing
 * a {@code P} for which every one of those is an integer, and then emitting exactly it - no rounding anywhere in the
 * output step, so the batch is exact rather than merely unbiased. Per output, {@code 10000 | stackSize_i * P * c_i}
 * holds for all inputs as soon as {@code P} is a multiple of {@code d_i = 10000 / gcd(c_i, 10000)}; the smallest such
 * {@code P} for the whole recipe is {@code L = lcm(d_i)}.</p>
 *
 * <p><b>Why {@code L} needs no cap.</b> Every {@code d_i} divides 10000, and the divisors of 10000 are closed under
 * {@code lcm}, so {@code L} always divides 10000 and {@code L <= 10000}. A value that did not divide 10000 would mean this
 * class is wrong - not that a recipe is unusual - which is why {@link #selfCheck()} asserts the division rather than
 * checking a ceiling.</p>
 */
public final class PeChanceCollapseMath {

    /** The denominator of a GregTech chance: {@code 10000} is "always". */
    public static final int PE_CHANCE_SCALE = 10000;

    private PeChanceCollapseMath() {}

    /**
     * The parallel multiple that makes every chanced output of this recipe an integer, or {@code 1} when nothing is
     * chanced. Never {@code 0}: a caller can always divide by the answer.
     *
     * <p>A chance of {@code 0} means "never produced" and a chance of {@code 10000} means "always", and both have
     * {@code d = 1}: they contribute nothing to the multiple because they are exact at every {@code P} already.</p>
     */
    public static int lcm(int[] chances) {
        int l = 1;
        if (chances == null) return l;
        for (int i = 0; i < chances.length; i++) {
            final int c = chances[i];
            if (c <= 0 || c >= PE_CHANCE_SCALE) continue;
            final int d = PE_CHANCE_SCALE / gcd(c, PE_CHANCE_SCALE);
            l = lcmOf(l, d);
        }
        return l;
    }

    /** Smallest exact batch, including quantities already present in each output stack. */
    public static int batchMultiple(int[] chances, int[] quantities) {
        if (chances.length != quantities.length) throw new IllegalArgumentException("Mismatched output vectors");
        int multiple = 1;
        for (int i = 0; i < chances.length; i++) {
            if (quantities[i] <= 0 || chances[i] <= 0 || chances[i] >= PE_CHANCE_SCALE) continue;
            final int residue = (int) (((long) quantities[i] * chances[i]) % PE_CHANCE_SCALE);
            multiple = lcmOf(multiple, PE_CHANCE_SCALE / gcd(residue, PE_CHANCE_SCALE));
        }
        return multiple;
    }

    /** Exact expectation without an overflowing multiply by the probability denominator. */
    public static long expectedAmount(int quantity, int parallel, int chance) {
        if (quantity <= 0 || parallel <= 0 || chance <= 0) return 0;
        final long total = (long) quantity * parallel;
        final int bounded = Math.min(PE_CHANCE_SCALE, chance);
        if ((total % PE_CHANCE_SCALE) * bounded % PE_CHANCE_SCALE != 0)
            throw new IllegalArgumentException("Non-integral expected output");
        return total / PE_CHANCE_SCALE * bounded + (total % PE_CHANCE_SCALE) * bounded / PE_CHANCE_SCALE;
    }

    /** The largest multiple of {@code l} that is not above {@code parallels}; {@code 0} when there is none. */
    public static int alignParallels(int parallels, int l) {
        if (parallels <= 0) return 0;
        if (l <= 1) return parallels;
        return parallels - parallels % l;
    }

    /**
     * The exact amount one output slot of this recipe produces in a batch of {@code k * l} parallels:
     * {@code stackSize * k * j} with {@code j = c * l / 10000}, computed in the wide type.
     *
     * <p>{@code j} is an integer by construction of {@code l} (see the class doc), and the product is a {@code long}
     * because a single stack can already be {@code Integer.MAX_VALUE} and {@code k} can be tens of thousands.</p>
     */
    public static long exactAmount(long stackSize, long k, int chance, int l) {
        if (stackSize <= 0 || k <= 0 || chance <= 0) return 0L;
        final long j = (long) chance * l / PE_CHANCE_SCALE;
        if (j <= 0L) return 0L;
        // k * j first, and it is bounded: k = P/L and j = c*L/10000, so k*j = P*c/10000 <= P <= Integer.MAX_VALUE.
        // Multiplying stackSize * k first and then by j would reach 2^31 * 2^31 * 10^4 and overflow a long.
        final long perStack = k * j;
        if (perStack <= 0L) return 0L;
        return stackSize * perStack;
    }

    static int gcd(int a, int b) {
        while (b != 0) {
            final int t = a % b;
            a = b;
            b = t;
        }
        return Math.abs(a);
    }

    static int lcmOf(int a, int b) {
        if (a <= 0) return b;
        if (b <= 0) return a;
        return a / gcd(a, b) * b;
    }

    /**
     * The four assertions this arithmetic is defined by. Returns {@code null} when they all hold, or one line naming the
     * first that did not - so a caller can print a failure instead of throwing, and a passing call costs nothing.
     *
     * <p>Not run on any hot path: the one caller is gated behind {@code gt_hatch.cfg: outputDebug}, so a normal start
     * never executes this method at all.</p>
     */
    public static String selfCheck() {
        String failure = check("c=10000 -> L=1", lcm(new int[] { 10000 }) == 1);
        if (failure == null) failure = check("c=1 -> L=10000", lcm(new int[] { 1 }) == 10000);
        if (failure == null) failure = check("c={2500,5000} -> L=4", lcm(new int[] { 2500, 5000 }) == 4);
        if (failure == null) failure = check("P=1003,L=4 -> 1000", alignParallels(1003, 4) == 1000);
        if (failure == null) {
            // The invariant the whole class rests on, checked on the same value: L must divide 10000.
            final int l = lcm(new int[] { 1, 2500, 5000 });
            failure = check("10000 % L == 0 for L=" + l, PE_CHANCE_SCALE % l == 0);
        }
        return failure;
    }

    private static String check(String what, boolean holds) {
        return holds ? null : "chance collapse self-check failed: " + what;
    }
}
