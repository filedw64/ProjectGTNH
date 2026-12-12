package moze_intel.projecte.integration.gt;

import java.math.BigInteger;

/**
 * One batch's stage accounting, formatted exactly once.
 *
 * <p><b>Nanos in, one line out.</b> Nothing here reads an amount, so a batch of 5T inputs costs one short string and no
 * arithmetic on the values it produced - the numbers in the line are durations, a row count and a digit count.</p>
 *
 * <p><b>Why {@code parallels} is a digit count.</b> The count is what the batch was allocated, and at these inputs it is
 * a 13-to-21 digit number. Printing it would grow a per-batch log line by its own width for no diagnosis the width does
 * not already give, so the line reports {@code toString().length()} instead: still one {@code BigInteger.toString()} of a
 * 67-bit value per batch (not per row, not per copy), which is a handful of nanoseconds next to the settlement it
 * describes.</p>
 */
public final class PeBatchTiming {

    private static final long NANOS_PER_MILLI = 1_000_000L;

    private PeBatchTiming() {}

    /**
     * One stage's span in whole milliseconds, rounded down.
     *
     * <p>A negative span means the stage was never measured (the timing switch was off, or that call site was not
     * reached); it prints as {@code -1} so a missing slice reads as missing instead of as a suspiciously free stage.</p>
     */
    public static long millis(long nanos) {
        return nanos < 0L ? -1L : nanos / NANOS_PER_MILLI;
    }

    /** Decimal digits of a count, never the count itself: {@code 5e12} prints 13 and {@code 1e20} prints 21. */
    public static int digits(BigInteger parallels) {
        return parallels == null ? 0 : parallels.abs()
            .toString()
            .length();
    }

    /**
     * The whole summary line, in the documented field order.
     *
     * <p>Fields are the six spans, the ledger's row count and the parallel count's width. Nothing else is appended: the
     * line is meant to be diffed against the previous batch as a whole, and a variable tail would make two batches
     * incomparable.</p>
     */
    public static String line(long inputsNanos, long productsNanos, long amplifyNanos, long acceptNanos,
        long withdrawNanos, long totalNanos, int rows, BigInteger parallels) {
        return "[PEOut] batch timing ms: inputs=" + millis(inputsNanos)
            + " products=" + millis(productsNanos)
            + " amplify=" + millis(amplifyNanos)
            + " accept=" + millis(acceptNanos)
            + " withdraw=" + millis(withdrawNanos)
            + " total=" + millis(totalNanos)
            + " rows=" + rows
            + " parallels=" + digits(parallels);
    }
}
