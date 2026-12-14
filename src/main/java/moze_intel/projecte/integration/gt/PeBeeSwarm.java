package moze_intel.projecte.integration.gt;

/**
 * The arithmetic of the two bee nests: how fast a population grows, how many combs one product entry pays, and what an
 * extinction is worth. Pure numbers - no world, no {@code ItemStack}, no {@code Random} instance - so every claim about
 * a nest can be pinned by a unit test instead of by a running server.
 *
 * <p><b>The two formulas (A1).</b> The red-matter nest counts a pair as {@code min(male, female)} and grows by
 * {@code p = min(1, log10(1 + pairs) / 100)} per second; a hit adds one drone or one princess, decided by a second
 * draw. The pan-galactic nest counts a single rate and grows by {@code p = min(1, sqrt(rate) / 100)} per second; a hit
 * adds one to the rate. Nothing here rolls: the draws are handed in by the caller, which is why a forced hit and a forced
 * miss are one line each in the test.</p>
 *
 * <p><b>How the pan rate travels in a two-column row.</b> {@code PeBeeWorldData} stores {@code male} and {@code female}
 * for both nests, because both nests are the same block with the same panel (D5). A pan row therefore carries its single
 * rate in both columns, and every reader here takes the larger of the two instead of assuming which column the writer
 * used: a row written as {@code (r, r)}, {@code (r, 0)} or {@code (0, r)} all read as rate {@code r}, and a row that
 * somehow disagrees can never silently halve a rate. Once a pan rate moves, {@link #pe$rateAfterSecond} writes the new
 * value to both columns, so the canonical row is the pair being equal.</p>
 *
 * <p><b>Every count saturates at {@link Long#MAX_VALUE}.</b> A nest holds the population as a {@code long} and a pack can
 * hand it a rate of that size; an overflowing multiply or add would turn the largest nest in the save into a negative
 * one, i.e. into a nest that pays nothing, and the sign flip would look like a bug in the comb code rather than in the
 * count. Saturating arithmetic keeps "astronomically large" as the answer instead of "-4611686018427387904".</p>
 *
 * <p><b>Frozen (A6).</b> The switch stops growth on both nests; the comb amount is the variant's own special case - the
 * red nest pays double its root, the pan nest pays the product itself instead of its root.</p>
 */
public final class PeBeeSwarm {

    /** 2^20, the pan-galactic nest's extinction base per point of rate (A4, D3). */
    public static final long PE_PARADISE_BASE = 1L << 20;

    private PeBeeSwarm() {}

    /**
     * The next draw of the caller's random source, in {@code [0, 1)}.
     *
     * <p>The seam that keeps this class pure: a nest passes {@code random::nextDouble}, a test passes a fixed queue, and
     * neither the growth chance nor the male/female branch has to know where the numbers come from.</p>
     */
    @FunctionalInterface
    public interface PeBeeRoll {
        double next();
    }

    /** The red-matter pair count: the smaller of the two rates, and never negative. */
    public static long pe$pairs(long male, long female) {
        return Math.min(pe$clamp(male), pe$clamp(female));
    }

    /**
     * The per-second growth chance of one nest (A1).
     *
     * <p>The red nest's {@code log10} branch cannot actually reach certainty from a {@code long}: the largest pair count
     * {@code 9.2e18} gives {@code log10(1 + 9.2e18) / 100 = 0.19}, and reaching {@code 1.0} would take a pair count of
     * {@code 10^100}. The clamp is kept anyway, because it is what makes the formula total, and the pan branch does reach
     * it - {@code sqrt(10000) / 100 = 1.0}.</p>
     */
    public static double pe$growthChance(boolean celestial, long male, long female) {
        if (celestial) {
            return Math.min(1.0, Math.sqrt((double) pe$rate(male, female)) / 100.0);
        }
        return Math.min(1.0, Math.log10(1.0 + (double) pe$pairs(male, female)) / 100.0);
    }

    /**
     * How many combs <b>each</b> product entry of the species pays per second (A5/A6).
     *
     * <p>Red: {@code floor(sqrt(male + female))}, doubled while frozen. Pan: {@code floor(sqrt(rate))}, and while frozen
     * the root is gone entirely - the amount is the rate itself, which is what "平方" means on this side of the panel.</p>
     */
    public static long pe$combAmount(boolean celestial, long male, long female, boolean frozen) {
        if (celestial) {
            long rate = pe$rate(male, female);
            return frozen ? rate : pe$flooredRoot(rate);
        }
        long perEntry = pe$flooredRoot(pe$addSat(pe$clamp(male), pe$clamp(female)));
        return frozen ? pe$mulSat(perEntry, 2L) : perEntry;
    }

    /**
     * What the nest pays when it is destroyed: nothing for red matter, {@code 1048576 * rate} for the pan-galactic nest
     * (A4). Saturated, so the largest possible rate pays {@link Long#MAX_VALUE} rather than a negative comb count.
     */
    public static long pe$extinctionPayout(boolean celestial, long rate) {
        if (!celestial) return 0L;
        return pe$mulSat(PE_PARADISE_BASE, pe$clamp(rate));
    }

    /**
     * One second of growth: the nest's two columns after the second, whether or not anything happened.
     *
     * <p>Red advances exactly one column by one on a hit - the second draw picks the drone ({@code < 0.5}) or the
     * princess - and neither on a miss. Pan advances its single rate by one and writes it to both columns. A frozen nest
     * consumes no draw at all and answers its own rates unchanged (A6). A {@code null} roll is treated as a miss, which is
     * the only answer that cannot invent growth.</p>
     */
    public static long[] pe$rateAfterSecond(boolean celestial, long male, long female, boolean frozen, PeBeeRoll roll) {
        long[] rates = { pe$clamp(male), pe$clamp(female) };
        if (frozen || roll == null) return rates;
        if (!(roll.next() < pe$growthChance(celestial, rates[0], rates[1]))) return rates;

        if (celestial) {
            long rate = pe$addSat(pe$rate(rates[0], rates[1]), 1L);
            rates[0] = rate;
            rates[1] = rate;
            return rates;
        }
        if (roll.next() < 0.5) {
            rates[0] = pe$addSat(rates[0], 1L);
        } else {
            rates[1] = pe$addSat(rates[1], 1L);
        }
        return rates;
    }

    /** The pan rate: whichever column carries it, and never negative. */
    private static long pe$rate(long male, long female) {
        return Math.max(pe$clamp(male), pe$clamp(female));
    }

    /** {@code floor(sqrt(value))} exactly, without trusting {@code double} for a value whose square is a {@code long}. */
    private static long pe$flooredRoot(long value) {
        long x = pe$clamp(value);
        if (x == 0L) return 0L;
        long root = (long) Math.sqrt((double) x);
        while (root > 0L && root > x / root) root--;
        while (root < x / (root + 1L)) root++;
        return root;
    }

    private static long pe$addSat(long left, long right) {
        long sum = left + right;
        return sum < 0L ? Long.MAX_VALUE : sum;
    }

    private static long pe$mulSat(long left, long right) {
        if (left <= 0L || right <= 0L) return 0L;
        return left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }

    private static long pe$clamp(long value) {
        return value < 0L ? 0L : value;
    }
}
