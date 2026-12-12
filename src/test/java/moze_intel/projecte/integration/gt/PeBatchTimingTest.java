package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.math.BigInteger;

import org.junit.Test;

/** The one batch-timing line: field order, millisecond conversion and the digit-count rendering. No machine is touched. */
public class PeBatchTimingTest {

    @Test public void lineNamesEveryFieldInTheDocumentedOrder() {
        // 1_500_000 ns is 1 ms; the exact string is the contract the log is read against.
        assertEquals("[PEOut] batch timing ms: inputs=1 products=2 amplify=3 accept=4 withdraw=5 total=6 rows=7"
                + " parallels=21",
            PeBatchTiming.line(1_500_000L, 2_000_000L, 3_000_000L, 4_000_000L, 5_000_000L, 6_000_000L, 7,
                BigInteger.TEN.pow(20)));
    }

    @Test public void subMillisecondStagesRoundDownToZero() {
        assertEquals(0L, PeBatchTiming.millis(999_999L));
        assertEquals(1L, PeBatchTiming.millis(1_000_000L));
        assertEquals(25_000L, PeBatchTiming.millis(25_000_000_000L));
    }

    @Test public void unmeasuredStageIsMinusOneAndNeverAFreeStage() {
        assertEquals(-1L, PeBatchTiming.millis(-1L));
        assertEquals(0L, PeBatchTiming.millis(0L));
    }

    @Test public void parallelsIsReportedAsItsDigitCount() {
        assertEquals(13, PeBatchTiming.digits(BigInteger.valueOf(5_000_000_000_000L)));
        assertEquals(21, PeBatchTiming.digits(BigInteger.TEN.pow(20)));
        assertEquals(1, PeBatchTiming.digits(BigInteger.ZERO));
        assertEquals(0, PeBatchTiming.digits(null));
    }

    @Test public void oneBatchOfTwentyDigitsStaysOneShortLine() {
        // The whole point of the digit count: a 1e20 allocation cannot widen the line past a fixed field.
        final String line = PeBatchTiming.line(0L, 0L, 0L, 0L, 0L, 0L, 0, BigInteger.TEN.pow(20));
        assertEquals("[PEOut] batch timing ms: inputs=0 products=0 amplify=0 accept=0 withdraw=0 total=0 rows=0"
                + " parallels=21",
            line);
        assertEquals("21", line.substring(line.lastIndexOf('=') + 1));
    }
}
