package moze_intel.projecte.mixins.ae2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import moze_intel.projecte.integration.gt.PeSecondSelfMergeMath;
import org.junit.Test;

/**
 * The arithmetic behind role 29's virtual recipe: the EU/t a batch draws and the duration it lasts.
 *
 * <p>Every case is a plain number, because the two formulas are the whole contract between the mixin that builds the merged
 * recipe and the machine that runs it - a mistake here shows up as a batch that costs the wrong amount of power rather than
 * as an exception. The degeneracy case is written out separately: with equal EU/t the power weighting must be the plain
 * mean, which is how a reader can tell that the weighting is a share of power and not a share of amounts.</p>
 */
public class SecondSelfMergeMathTest {

    /**
     * A high-draw member decides the duration. 100 EU/t for 10 ticks next to 1 EU/t for 1000 ticks is
     * {@code (100·10 + 1·1000) / 101 = 19.81}, rounded up to 20 - an amount-weighted mean would answer 505 and an
     * unweighted mean 505 as well, so this case is what separates the two formulas.
     */
    @Test public void powerWeightingFollowsTheHighestDraw() {
        assertEquals(20, PeSecondSelfMergeMath.pe$weightedDuration(new int[] { 100, 1 }, new int[] { 10, 1000 }));
        // The mirror image: the long member is now also the one that draws the power, so it decides again.
        assertEquals(991, PeSecondSelfMergeMath.pe$weightedDuration(new int[] { 100, 1 }, new int[] { 1000, 10 }));
    }

    /** With every member at the same EU/t the weighting is the plain mean, and it rounds up rather than down. */
    @Test public void equalEuDegeneratesToThePlainMean() {
        // (7 + 8 + 10) / 3 = 8.33 -> 9.
        assertEquals(9, PeSecondSelfMergeMath.pe$weightedDuration(new int[] { 8, 8, 8 }, new int[] { 7, 8, 10 }));
        // (100 + 201) / 2 = 150.5 -> 151, so a batch never finishes before its own average.
        assertEquals(151, PeSecondSelfMergeMath.pe$weightedDuration(new int[] { 5, 5 }, new int[] { 100, 201 }));
        // One member keeps its own duration, and an exact division is not rounded up by a tick.
        assertEquals(7, PeSecondSelfMergeMath.pe$weightedDuration(new int[] { 1 }, new int[] { 7 }));
        assertEquals(2, PeSecondSelfMergeMath.pe$weightedDuration(new int[] { 3, 3 }, new int[] { 1, 2 }));
    }

    /** The EU/t sum stays exact past {@code Integer.MAX_VALUE} and clamps to what the int field can hold. */
    @Test public void euSumPastTheIntRangeIsVisibleAndClamps() {
        assertEquals(101L, PeSecondSelfMergeMath.pe$euSum(new int[] { 100, 1 }));
        assertEquals(101, PeSecondSelfMergeMath.pe$clampedEu(101L));
        // 2147483647 + 1 wraps to a negative number if the sum is taken in int, which is why it is taken in long.
        assertEquals(2147483648L, PeSecondSelfMergeMath.pe$euSum(new int[] { Integer.MAX_VALUE, 1 }));
        assertEquals(Integer.MAX_VALUE, PeSecondSelfMergeMath.pe$clampedEu(2147483648L));
        assertEquals(Integer.MAX_VALUE, PeSecondSelfMergeMath.pe$clampedEu(Integer.MAX_VALUE));
        assertEquals(0, PeSecondSelfMergeMath.pe$clampedEu(0L));
        assertEquals(0, PeSecondSelfMergeMath.pe$clampedEu(-5L));
    }

    /** A member without a usable duration or EU/t answers "no duration", which is the merge's signal to fall back. */
    @Test public void unusableWeightsAnswerNoDuration() {
        assertEquals(-1, PeSecondSelfMergeMath.pe$weightedDuration(new int[] { 0, 5 }, new int[] { 10, 10 }));
        assertEquals(-1, PeSecondSelfMergeMath.pe$weightedDuration(new int[] { 5, 5 }, new int[] { 10, 0 }));
        assertEquals(-1, PeSecondSelfMergeMath.pe$weightedDuration(new int[] { -5, 5 }, new int[] { 10, 10 }));
        assertEquals(-1, PeSecondSelfMergeMath.pe$weightedDuration(new int[] { 5, 5 }, new int[] { 10 }));
        assertEquals(-1, PeSecondSelfMergeMath.pe$weightedDuration(new int[0], new int[0]));
        assertEquals(-1, PeSecondSelfMergeMath.pe$weightedDuration(null, new int[] { 1 }));
    }

    /** One batch, without repeating the owner class on every line of a case. */
    private static PeSecondSelfMergeMath.Batch batch(int[] eus, int[] ticks) {
        return PeSecondSelfMergeMath.pe$batch(eus, ticks);
    }

    /**
     * <b>The regression anchor.</b> A batch in which every member pays must be the pair this file has always produced: the
     * duration {@link PeSecondSelfMergeMath#pe$weightedDuration} answers and the EU/t
     * {@link PeSecondSelfMergeMath#pe$euSum} answers, checked against those two methods call for call on the cases above.
     */
    @Test public void payingMembersKeepTheOldNumbers() {
        final int[][] euses = { { 100, 1 }, { 100, 1 }, { 8, 8, 8 }, { 5, 5 }, { 1 }, { 3, 3 } };
        final int[][] ticks = { { 10, 1000 }, { 1000, 10 }, { 7, 8, 10 }, { 100, 201 }, { 7 }, { 1, 2 } };
        final int[] durations = { 20, 991, 9, 151, 7, 2 };
        final int[] eus = { 101, 101, 24, 10, 1, 6 };
        for (int i = 0; i < euses.length; i++) {
            final PeSecondSelfMergeMath.Batch batch = PeSecondSelfMergeMath.pe$batch(euses[i], ticks[i]);
            assertNotNull(batch);
            // The two unchanged formulas, called on the same members, are literally what this branch answers.
            assertEquals(PeSecondSelfMergeMath.pe$weightedDuration(euses[i], ticks[i]), batch.duration);
            assertEquals(PeSecondSelfMergeMath.pe$euSum(euses[i]), (long) batch.eu);
            // ...and those answers are the numbers the merge produced before the free-member rule existed.
            assertEquals(durations[i], batch.duration);
            assertEquals(eus[i], batch.eu);
        }
    }

    /**
     * A member that draws nothing switches the batch to the flat rule: it lasts exactly as long as its longest member, so no
     * member ever finishes earlier than it would have alone, and it draws the EU/t that pays that span back.
     */
    @Test public void aFreeMemberMakesTheBatchAsLongAsItsLongestMember() {
        // 100 EU/t for 10 ticks beside a free 1000-tick member: the free member's duration decides the batch.
        final PeSecondSelfMergeMath.Batch longFree = batch(new int[] { 100, 0 }, new int[] { 10, 1000 });
        assertNotNull(longFree);
        assertEquals(1000, longFree.duration);
        // 1000 EUt·ticks spent apart, paid back over those 1000 ticks: one EU/t.
        assertEquals(1, longFree.eu);

        // 7 EU/t for 3 ticks beside a free 4-tick member: ceil(21 / 4) = 6 EU/t, i.e. 24 EU for the 21 spent apart.
        final PeSecondSelfMergeMath.Batch rounding = batch(new int[] { 7, 0 }, new int[] { 3, 4 });
        assertNotNull(rounding);
        assertEquals(4, rounding.duration);
        assertEquals(6, rounding.eu);

        // The paying member is shorter here, and the batch still takes the free member's 9 ticks rather than its own 5.
        final PeSecondSelfMergeMath.Batch shortPayer = batch(new int[] { 10, 0 }, new int[] { 5, 9 });
        assertNotNull(shortPayer);
        assertEquals(9, shortPayer.duration);
        assertEquals(6, shortPayer.eu);
    }

    /**
     * What "conservation" means for such a batch: {@code D·EU} is never below {@code Σ EUᵢ·dᵢ}, i.e. the merged batch never
     * bills less than its members would have spent apart, and the ceiling never overshoots by a whole extra tick (so the
     * slack is at most the batch's own EU/t whenever {@code EU ≥ D}, which every case here satisfies).
     */
    @Test public void aFreeMemberBatchConservesTheEnergyOfItsPayingMembers() {
        final int[][] euses = { { 100, 0 }, { 7, 0 }, { 10, 0 }, { 100, 0, 0 }, { 0, 0, 50 } };
        final int[][] ticks = { { 10, 1000 }, { 3, 4 }, { 5, 9 }, { 10, 1000, 7 }, { 2, 3, 40 } };
        for (int i = 0; i < euses.length; i++) {
            final PeSecondSelfMergeMath.Batch batch = PeSecondSelfMergeMath.pe$batch(euses[i], ticks[i]);
            assertNotNull(batch);
            long spentApart = 0L;
            long longest = 0L;
            for (int j = 0; j < euses[i].length; j++) {
                spentApart += (long) euses[i][j] * ticks[i][j];
                longest = Math.max(longest, ticks[i][j]);
            }
            assertEquals(longest, batch.duration);
            final long billed = (long) batch.duration * batch.eu;
            assertTrue("billed " + billed + " < apart " + spentApart, billed >= spentApart);
            assertTrue("rounding overshoots a tick", billed - spentApart < batch.duration);
            assertTrue(
                "rounding is more than the batch draws",
                billed - spentApart <= Math.max(batch.duration, batch.eu));
        }
    }

    /** A batch nobody pays for would be free, and a free recipe is a second meaning for {@code mEUt}: the answer is 1. */
    @Test public void aBatchNobodyPaysForStillDrawsOneEuPerTick() {
        final PeSecondSelfMergeMath.Batch free = batch(new int[] { 0, 0 }, new int[] { 10, 3 });
        assertNotNull(free);
        assertEquals(10, free.duration);
        assertEquals(1, free.eu);

        final PeSecondSelfMergeMath.Batch alone = PeSecondSelfMergeMath.pe$batch(new int[] { 0 }, new int[] { 5 });
        assertNotNull(alone);
        assertEquals(5, alone.duration);
        assertEquals(1, alone.eu);

        // Three free members that all take the same 128 ticks: the duration does not depend on how many of them there are.
        final PeSecondSelfMergeMath.Batch many = batch(new int[] { 0, 0, 0 }, new int[] { 128, 128, 128 });
        assertNotNull(many);
        assertEquals(128, many.duration);
        assertEquals(1, many.eu);
    }

    /** A member that produces power, or one without a duration, has no answer: the merge falls back instead of guessing. */
    @Test public void pathologicalFreeMembersAnswerNoBatch() {
        assertNull(PeSecondSelfMergeMath.pe$batch(new int[] { -5, 5 }, new int[] { 10, 10 }));
        assertNull(PeSecondSelfMergeMath.pe$batch(new int[] { 5, 0 }, new int[] { 10, 0 }));
        assertNull(PeSecondSelfMergeMath.pe$batch(new int[] { 0, 5 }, new int[] { 10 }));
        assertNull(PeSecondSelfMergeMath.pe$batch(new int[0], new int[0]));
        assertNull(PeSecondSelfMergeMath.pe$batch(null, new int[] { 1 }));
    }
}
