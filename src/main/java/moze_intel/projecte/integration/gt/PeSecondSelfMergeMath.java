package moze_intel.projecte.integration.gt;

import java.math.BigInteger;

/**
 * The arithmetic behind role 29's virtual recipe: the EU/t a batch draws and the duration it lasts.
 *
 * <p>These are plain functions over numbers, with no mixin state behind them, so they live here rather than in the mixin
 * that calls them. A static method inside a mixin has to be {@code private} or the applicator refuses the whole class
 * ({@code MixinApplicatorStandard.checkMethodVisibility}), and a private member of another package is out of reach for the
 * unit test that pins these numbers - keeping the formulas here satisfies both without a copy of the arithmetic.</p>
 */
public final class PeSecondSelfMergeMath {

    private PeSecondSelfMergeMath() {
    }

    /**
     * {@code EU = Σ EUᵢ} with every {@code Pᵢ = 1}, summed in {@code long} so an overflow stays visible instead of wrapping.
     *
     * <p>Every member runs once per batch, so one copy of each is what a batch of the union costs; the weighting then only
     * decides how long that batch lasts and how much EU/t it draws.</p>
     */
    public static long pe$euSum(int[] eus) {
        long sum = 0L;
        for (int eu : eus) sum += eu;
        return sum;
    }

    /** The value an {@code int} field can hold for {@link #pe$euSum}'s answer: negative to zero, above the range to the ceiling. */
    public static int pe$clampedEu(long sum) {
        if (sum <= 0L) return 0;
        return sum > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum;
    }

    /**
     * {@code D = ceil(Σ Pᵢ·dᵢ·EUᵢ / Σ Pᵢ·EUᵢ)} with every {@code Pᵢ = 1}, or {@code -1} when no such duration exists.
     *
     * <p><b>Why power and not amount.</b> A duration is the time one batch of the union needs; the honest share of a member
     * in it is the power it draws out of the batch's total, so a member that draws a thousand EU/t decides most of the
     * duration and a member that draws one decides almost none. Weighting by amounts instead would let a cheap member with a
     * large stack dictate the time and pay for a fraction of the power, which is what makes the whole batch cost many times
     * what its members cost on their own.</p>
     *
     * <p><b>Equal EU/t degenerates into the plain mean</b>, which is the property that makes the formula the same statement
     * in both shapes: with every {@code EUᵢ} the same, {@code Σ dᵢ·EU / Σ EU = Σ dᵢ / n}. The ceiling keeps a batch from ever
     * finishing faster than any member's own share of the work, and the two sums are exact integers
     * ({@code BigInteger}) because a duration times an EU/t overflows a {@code long} long before it stops being a real
     * recipe.</p>
     */
    public static int pe$weightedDuration(int[] eus, int[] ticks) {
        if (eus == null || ticks == null || eus.length == 0 || eus.length != ticks.length) return -1;
        BigInteger weighted = BigInteger.ZERO;
        BigInteger weight = BigInteger.ZERO;
        for (int i = 0; i < eus.length; i++) {
            if (eus[i] <= 0 || ticks[i] <= 0) return -1;
            final BigInteger eu = BigInteger.valueOf(eus[i]);
            weighted = weighted.add(eu.multiply(BigInteger.valueOf(ticks[i])));
            weight = weight.add(eu);
        }
        if (weight.signum() == 0) return -1;
        // Ceiling division of two positive values: (a + b - 1) / b.
        final BigInteger duration = weighted.add(weight)
            .subtract(BigInteger.ONE)
            .divide(weight);
        return duration.bitLength() < Integer.SIZE ? duration.intValue() : Integer.MAX_VALUE;
    }

    /**
     * The two numbers one merged batch is built from: {@code duration} ticks drawing {@code eu} EU/t.
     *
     * <p>Both come out of {@link #pe$batch}, so the branch that picks the formula picks the pair: no caller can end up
     * with the duration of one rule and the EU/t of the other.</p>
     */
    public static final class Batch {

        public final int duration;
        public final int eu;

        private Batch(int duration, int eu) {
            this.duration = duration;
            this.eu = eu;
        }
    }

    /**
     * The duration and EU/t of one merged batch, or {@code null} when these members cannot be merged at all.
     *
     * <p><b>Every member pays ({@code EUᵢ > 0} for all {@code i}).</b> The formula this class already had, unchanged and
     * reached through the same two calls: {@code EU = Σ EUᵢ} ({@link #pe$euSum}) and
     * {@code D = ceil(Σ dᵢ·EUᵢ / Σ EUᵢ)} ({@link #pe$weightedDuration}). Both are called with the same arguments the
     * caller used to pass, so a batch of paying members produces the same two numbers it always did.</p>
     *
     * <p><b>At least one member is free ({@code EUᵢ = 0}).</b> The power weighting has nothing to weigh: a free member
     * contributes zero to {@code Σ EUᵢ} and its own duration would be divided by a sum it does not enter. The batch takes
     * the flat rule instead - {@code D = max(dᵢ)}, so it lasts as long as the slowest member and therefore runs
     * <i>nobody</i> faster than that member runs alone, and {@code EU = max(1, ceil(Σ EUᵢ·dᵢ / D))}, the EU/t that pays
     * back exactly what the members would have spent apart ({@code D·EU ≈ Σ EUᵢ·dᵢ}). A free member adds nothing to that
     * sum - it burns nothing - but its {@code dᵢ} still sets the batch's length.</p>
     *
     * <p><b>Why the answer is at least 1 EU/t.</b> GregTech reads {@code mEUt = 0} as "this recipe draws no power" and
     * answers that case itself ({@code ProcessingLogic}/{@code MTEMultiBlockBase}), and a merged recipe is not the kind of
     * recipe that path was written for. One EU/t keeps the batch an ordinary powered recipe and costs a trickle, which is
     * the conservative reading: a second meaning for the field is worth less than one unit of EU.</p>
     *
     * <p><b>Why {@code null}.</b> A negative {@code EUᵢ} is refused - a member that <i>produces</i> power has no share in
     * this arithmetic, and the merge has no rule for it - as is a non-positive {@code dᵢ}, a mismatched pair of arrays, and
     * an EU/t past {@code int}, which is what {@code MTEMultiBlockBase} rejects after the fact anyway.</p>
     */
    public static Batch pe$batch(int[] eus, int[] ticks) {
        if (eus == null || ticks == null || eus.length == 0 || eus.length != ticks.length) return null;
        boolean anyFree = false;
        for (int eu : eus) {
            if (eu < 0) return null;
            if (eu == 0) anyFree = true;
        }
        for (int tick : ticks) if (tick <= 0) return null;
        if (!anyFree) {
            final long eu = pe$euSum(eus);
            if (eu <= 0L || eu > Integer.MAX_VALUE) return null;
            final int duration = pe$weightedDuration(eus, ticks);
            if (duration < 1) return null;
            return new Batch(duration, (int) eu);
        }
        int longest = 0;
        BigInteger energy = BigInteger.ZERO;
        for (int i = 0; i < eus.length; i++) {
            longest = Math.max(longest, ticks[i]);
            energy = energy.add(BigInteger.valueOf((long) eus[i] * ticks[i]));
        }
        final BigInteger duration = BigInteger.valueOf(longest);
        // Ceiling division of two positives, the same shape as pe$weightedDuration's, then the 1 EU/t floor.
        BigInteger eu = energy.add(duration)
            .subtract(BigInteger.ONE)
            .divide(duration);
        if (eu.compareTo(BigInteger.ONE) < 0) eu = BigInteger.ONE;
        if (eu.bitLength() >= Integer.SIZE) return null;
        return new Batch(longest, eu.intValue());
    }
}
