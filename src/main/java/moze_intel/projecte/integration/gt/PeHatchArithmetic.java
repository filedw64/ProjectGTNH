package moze_intel.projecte.integration.gt;

/** Allocation-free arithmetic shared by recipe and cache boundaries. */
public final class PeHatchArithmetic {
    private PeHatchArithmetic() {}

    public static int scaledCeiling(int nativeParallel, int numerator, int denominator) {
        if (denominator <= 0 || numerator <= 0) throw new IllegalArgumentException("Invalid parallel ratio");
        final long scaled = ((long) Math.max(1, nativeParallel) * numerator + denominator - 1L) / denominator;
        return (int) Math.min(Integer.MAX_VALUE, scaled);
    }

    public static final int ATOM_MULTIPLIER_MIN = 1000;
    public static final int ATOM_MULTIPLIER_MAX = 1500;
    public static final int ATOM_MULTIPLIER_DEFAULT = 1500;

    public static int clampAtomMultiplier(int milli) {
        return Math.max(ATOM_MULTIPLIER_MIN, Math.min(ATOM_MULTIPLIER_MAX, milli));
    }

    public static java.math.BigInteger atomSpectral(java.math.BigInteger amount) {
        return atomSpectral(amount, ATOM_MULTIPLIER_DEFAULT);
    }

    /** Exact ceil(amount * milli / 1000), including amounts greater than Long.MAX_VALUE. */
    public static java.math.BigInteger atomSpectral(java.math.BigInteger amount, int milli) {
        if (amount == null) throw new IllegalArgumentException("Missing output");
        if (amount.signum() < 0) throw new IllegalArgumentException("Negative output");
        final int multiplier = clampAtomMultiplier(milli);
        if (multiplier == ATOM_MULTIPLIER_MIN) return amount;
        return amount.multiply(java.math.BigInteger.valueOf(multiplier)).add(java.math.BigInteger.valueOf(999))
            .divide(java.math.BigInteger.valueOf(1000));
    }

    /**
     * Snap a panel exponent to the settable grid: nearest multiple of 50 milli, then clamped to [500, 1500].
     *
     * <p>Integers only, like the rest of this class. The panel edits the exponent as this integer, and a
     * {@code double} would re-enter the formula through a rounding helper - here it would also break the promise
     * that the stored exponent is exactly one of the 21 legal grid values. Rounding half up (the {@code +25})
     * makes a tie land on the larger neighbour, which keeps the grid's two halves symmetric. Snapping before the
     * clamp and clamping before the snap give the same value because both bounds are themselves multiples of 50;
     * the order is written as specified so the code and the panel rule read the same way.
     */
    public static int snapExponent(int exponentMilli) {
        final long snapped = ((long) exponentMilli + 25L) / 50L * 50L;
        if (snapped < 500L) return 500;
        if (snapped > 1500L) return 1500;
        return (int) snapped;
    }

    /**
     * ceil(n^E) for a panel exponent E, i.e. the smallest k with k^q >= n^p where p/q is E in lowest terms.
     *
     * <p><b>Why milli, and why q is never larger than 20.</b> The panel offers 0.50..1.50 in steps of 0.05 and
     * 0.05 = 1/20, so every legal exponent is an integer multiple of 1/20: {@code milli} counts fiftieths,
     * {@code m = milli/50} is the exponent counted in twentieths (10..30) and E = m/20. Reducing m/20 by
     * {@code g = gcd(m, 20)} yields p/q with q a divisor of 20, therefore {@code q <= 20} for every exponent the
     * panel can produce. That is what keeps the cost of one comparison constant: {@code k.pow(q)} is at most a
     * 20th power whatever the slider says, so the search behaves the same at 0.50 as at 1.50 instead of growing
     * with the exponent's denominator.
     *
     * <p><b>Why an integer root instead of a floating-point one.</b> The call chain multiplies this value into
     * ledgers that already hold more than a long (see the BigInteger amounts in the batch ledger), so
     * {@code Math.pow} would lose precision above 2^53 and any cast back would floor a value that has to be a
     * ceiling. Comparing {@code k.pow(q)} against {@code n.pow(p)} answers "smallest k such that ..." directly,
     * which makes the ceiling a property of the definition instead of a rounding rule that can be got wrong, and
     * nothing on this path ever becomes a {@code double}. Java 8 has no general BigInteger root operation,
     * so this method uses integer Newton iteration.
     *
     * <p>For target t = n^p, start at 2^ceil(bitLength(t)/q), strictly above the real q-th root.
     * Repeatedly take floor(((q-1)*x + t/x^(q-1))/q). Above the floor root this descends without crossing
     * below it. When the next value no longer decreases, x is the floor root; return x if x^q = t and x+1
     * otherwise. This preserves the exact ceiling without the old bisection's comparison per result bit.
     *
     * <p><b>Why 0 and 1 are special cases.</b> "k^q >= n^p" alone yields k = 0 for n = 0 and k = 1 for n = 1, but
     * root iteration is only needed from n = 2. Returning the input for n <= 1 keeps
     * {@code power(0, E) = 0} - identical to {@code atomSpectral(0) = 0}, so an empty ledger row can never become a
     * phantom stack - and {@code power(1, E) = 1}, because 1^E = 1, so a single unit pays exactly one unit instead
     * of being rounded up to 2. {@code p == q} (E = 1) returns n for the same reason and short-circuits the
     * search entirely: x^1 = x needs no rounding.
     *
     * <p><b>Why 1250 is the old behaviour, bit for bit.</b> milli = 1250 reduces to 25/20 = 5/4, the exponent the
     * pan-galactic row shipped with, so for that input this method answers exactly the k the old dedicated
     * bisection answered: the minimal k with k^4 >= n^5 does not depend on which upper bound the search started
     * from, and both implementations short-circuit n <= 1 to the input. {@link #spectral} exists as a delegate for
     * that reason - the default is the old formula and not a re-derivation of it.
     */
    public static java.math.BigInteger power(java.math.BigInteger amount, int exponentMilli) {
        if (amount == null) throw new IllegalArgumentException("Missing output");
        if (amount.signum() < 0) throw new IllegalArgumentException("Negative output");
        if (amount.compareTo(java.math.BigInteger.ONE) <= 0) return amount;
        final int m = snapExponent(exponentMilli) / 50;
        final int g = gcd(m, 20);
        final int p = m / g;
        final int q = 20 / g;
        if (p == q) return amount;
        final java.math.BigInteger target = amount.pow(p);
        // Start above the exact root and descend with integer Newton iteration. This avoids one expensive
        // q-th power comparison per result bit in the old bisection, while preserving the exact ceil result.
        java.math.BigInteger root = java.math.BigInteger.ONE.shiftLeft((target.bitLength() - 1) / q + 1);
        final java.math.BigInteger degree = java.math.BigInteger.valueOf(q);
        final java.math.BigInteger weight = java.math.BigInteger.valueOf(q - 1L);
        while (true) {
            final java.math.BigInteger next = root.multiply(weight)
                .add(target.divide(root.pow(q - 1))).divide(degree);
            if (next.compareTo(root) >= 0)
                return root.pow(q).equals(target) ? root : root.add(java.math.BigInteger.ONE);
            root = next;
        }
    }

    private static int gcd(int left, int right) {
        while (right != 0) {
            final int remainder = left % right;
            left = right;
            right = remainder;
        }
        return left;
    }

    /**
     * ceil(n^(5/4)) - the pan-galactic spectral bonus at the default panel exponent 1.25, the historical entry point.
     *
     * <p><b>A thin delegate, not a second implementation.</b> This is {@code power(amount, 1250)} and nothing else:
     * milli 1250 reduces to p/q = 5/4, so the general search returns bit for bit what this method used to compute
     * on its own, including the n <= 1 short-circuit. Keeping the name and the signature is what lets the existing
     * tests and the wiki text about "the spectral hatch" keep referring to one formula; a copy of the old body here
     * would be a second place to drift. The argument for integer arithmetic, for the bracketing and for that
     * equivalence lives on {@link #power}.
     */
    public static java.math.BigInteger spectral(java.math.BigInteger amount) {
        return power(amount, 1250);
    }

    /** Bound temporary int-stack materialization to roughly 4096 output stacks per native lane. */
    public static int materializationCap(long unitsPerRecipe) {
        if (unitsPerRecipe <= 0) return Integer.MAX_VALUE;
        return (int) Math.max(1L, Math.min(Integer.MAX_VALUE,
            4096L * Integer.MAX_VALUE / unitsPerRecipe));
    }

    public static long fits(long current, long amount) {
        if (amount <= 0) return 0;
        return Math.min(amount, Long.MAX_VALUE - Math.max(0L, current));
    }
}
