package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import org.junit.Test;

import net.minecraft.nbt.NBTTagCompound;

/**
 * The two bee nests' arithmetic, pinned against hand-computed literals.
 *
 * <p>Every number here is a number a player is owed: the per-second chance that a population grows, how many combs one
 * product entry pays, and what a destroyed nest leaves behind. {@link PeBeeSwarm} takes its randomness from the caller, so
 * a forced hit and a forced miss are both one line and neither test needs a world, a tile entity or a seeded
 * {@code Random}.</p>
 *
 * <p><b>The log10 branch cannot saturate from a {@code long}.</b> A1's red formula is
 * {@code min(1, log10(1 + pairs) / 100)}, and certainty needs {@code pairs = 10^100}: the largest pair count a
 * {@code long} can hold, {@code 9.22e18}, gives {@code 0.19}. The test below therefore pins the value that is actually
 * reachable and leaves the clamp to the pan branch, where {@code sqrt(10000) / 100} really is {@code 1.0}.</p>
 *
 * <p>The last two methods leave the arithmetic: this wave owns no other test file, and
 * {@code PeBeeWorldData}'s NBT round-trip plus A7's three-row limit are the two claims about the save that can be proven
 * without a running server.</p>
 */
public class PeBeeSwarmTest {

    /** A roll that answers a fixed sequence, so one draw, a hit plus its branch, or a miss are all expressible. */
    private static PeBeeSwarm.PeBeeRoll rolls(final double... values) {
        final int[] index = { 0 };
        return new PeBeeSwarm.PeBeeRoll() {
            @Override public double next() {
                double value = values[Math.min(index[0], values.length - 1)];
                index[0]++;
                return value;
            }
        };
    }

    /** No pair, no growth: {@code log10(1) = 0}. A nest with only drones in it never gains a princess. */
    @Test public void noPairMeansNoChance() {
        assertEquals(0.0, PeBeeSwarm.pe$growthChance(false, 0, 0), 0.0);
        assertEquals(0.0, PeBeeSwarm.pe$growthChance(false, 7, 0), 0.0);
        assertEquals(0L, PeBeeSwarm.pe$pairs(7, 0));
        assertEquals(5L, PeBeeSwarm.pe$pairs(5, 9));
    }

    /** One pair is {@code log10(2) / 100} a second: the A1 anchor, and the value the formula must not round. */
    @Test public void onePairIsTheLogOfTwo() {
        assertEquals(Math.log10(2.0) / 100.0, PeBeeSwarm.pe$growthChance(false, 1, 1), 0.0);
        assertEquals(Math.log10(2.0) / 100.0, PeBeeSwarm.pe$growthChance(false, 1, 40), 0.0);
        // 10 pairs is one order of magnitude more often, i.e. log10(11)/(100) against log10(2)/100.
        assertEquals(Math.log10(11.0) / 100.0, PeBeeSwarm.pe$growthChance(false, 10, 10), 0.0);
    }

    /**
     * The largest pair count a {@code long} holds is still far below certainty, and it does not wrap to a negative or a
     * NaN on the way there.
     */
    @Test public void hugePairCountsStayFarBelowCertainty() {
        double chance = PeBeeSwarm.pe$growthChance(false, Long.MAX_VALUE, Long.MAX_VALUE);
        assertEquals(Math.log10(1.0 + (double) Long.MAX_VALUE) / 100.0, chance, 0.0);
        assertTrue("log10 of a long cannot reach 1.0", chance < 1.0);
        assertTrue("a saturated pair still grows", chance > 0.18);
    }

    /** The pan branch does reach certainty, and only from a rate of 10000: {@code sqrt(10000) / 100 = 1}. */
    @Test public void theCelestialChanceSaturatesAtOne() {
        assertEquals(1.0, PeBeeSwarm.pe$growthChance(true, 10000, 0), 0.0);
        assertEquals(1.0, PeBeeSwarm.pe$growthChance(true, 10000, 10000), 0.0);
        assertEquals(1.0, PeBeeSwarm.pe$growthChance(true, Long.MAX_VALUE, 0), 0.0);
        assertTrue(PeBeeSwarm.pe$growthChance(true, 9999, 0) < 1.0);
        assertEquals(0.03, PeBeeSwarm.pe$growthChance(true, 9, 9), 0.0);
    }

    /** A pair sum of 4 pays two combs per product entry; the root is taken of the sum, not of either column. */
    @Test public void redCombAmountIsTheRootOfThePairSum() {
        assertEquals(2L, PeBeeSwarm.pe$combAmount(false, 1, 3, false));
        assertEquals(2L, PeBeeSwarm.pe$combAmount(false, 4, 0, false));
        assertEquals(0L, PeBeeSwarm.pe$combAmount(false, 0, 0, false));
        assertEquals(3L, PeBeeSwarm.pe$combAmount(false, 5, 5, false));
    }

    /** Frozen doubles the red payout (A6): 2 becomes 4 for the same pair sum. */
    @Test public void frozenDoublesTheRedComb() {
        assertEquals(4L, PeBeeSwarm.pe$combAmount(false, 1, 3, true));
        assertEquals(0L, PeBeeSwarm.pe$combAmount(false, 0, 0, true));
        assertEquals(2L * PeBeeSwarm.pe$combAmount(false, 40, 60, false), PeBeeSwarm.pe$combAmount(false, 40, 60, true));
    }

    /** A pan rate of 9 pays {@code sqrt(9) = 3} combs per product entry, and the rate may sit in either column. */
    @Test public void celestialCombAmountIsTheRootOfTheRate() {
        assertEquals(3L, PeBeeSwarm.pe$combAmount(true, 9, 9, false));
        assertEquals(3L, PeBeeSwarm.pe$combAmount(true, 9, 0, false));
        assertEquals(3L, PeBeeSwarm.pe$combAmount(true, 0, 9, false));
    }

    /** Frozen squares the pan payout (A6): the root is gone, so a rate of 9 pays 9. */
    @Test public void frozenSquaresTheCelestialComb() {
        assertEquals(9L, PeBeeSwarm.pe$combAmount(true, 9, 9, true));
        assertEquals(16L, PeBeeSwarm.pe$combAmount(true, 16, 0, true));
    }

    /** The red nest pays nothing for an extinction, however large its population was (A4). */
    @Test public void redExtinctionPaysNothing() {
        assertEquals(0L, PeBeeSwarm.pe$extinctionPayout(false, 0));
        assertEquals(0L, PeBeeSwarm.pe$extinctionPayout(false, 7));
        assertEquals(0L, PeBeeSwarm.pe$extinctionPayout(false, Long.MAX_VALUE));
    }

    /** The pan nest pays {@code 1048576 * rate}, and saturates rather than wrapping negative (A4/D3). */
    @Test public void celestialExtinctionPaysTheBaseTimesTheRate() {
        assertEquals(1048576L, PeBeeSwarm.pe$extinctionPayout(true, 1));
        assertEquals(2097152L, PeBeeSwarm.pe$extinctionPayout(true, 2));
        assertEquals(0L, PeBeeSwarm.pe$extinctionPayout(true, 0));
        assertEquals(Long.MAX_VALUE, PeBeeSwarm.pe$extinctionPayout(true, Long.MAX_VALUE));
    }

    /**
     * A forced hit advances exactly one rate by one: the second draw below 0.5 is the drone, at or above it the princess.
     */
    @Test public void aForcedHitAdvancesOneRateByOne() {
        assertArrayEquals(new long[] { 11L, 5L }, PeBeeSwarm.pe$rateAfterSecond(false, 10, 5, false, rolls(0.0, 0.1)));
        assertArrayEquals(new long[] { 10L, 6L }, PeBeeSwarm.pe$rateAfterSecond(false, 10, 5, false, rolls(0.0, 0.9)));
    }

    /** A miss leaves both columns exactly as they were, and consumes nothing else. */
    @Test public void aMissLeavesBothRates() {
        assertArrayEquals(new long[] { 10L, 5L }, PeBeeSwarm.pe$rateAfterSecond(false, 10, 5, false, rolls(0.5)));
        assertArrayEquals(new long[] { 10L, 5L }, PeBeeSwarm.pe$rateAfterSecond(false, 10, 5, false, rolls(0.9999)));
    }

    /** Frozen stops growth on both nests (A6), even when the draw would have hit. */
    @Test public void aFrozenNestDoesNotGrow() {
        assertArrayEquals(new long[] { 10L, 5L }, PeBeeSwarm.pe$rateAfterSecond(false, 10, 5, true, rolls(0.0, 0.1)));
        assertArrayEquals(new long[] { 9L, 9L }, PeBeeSwarm.pe$rateAfterSecond(true, 9, 9, true, rolls(0.0)));
    }

    /** A pan hit raises its one rate by one and leaves the row canonical, i.e. both columns equal. */
    @Test public void aCelestialHitRaisesTheSingleRate() {
        assertArrayEquals(new long[] { 6L, 6L }, PeBeeSwarm.pe$rateAfterSecond(true, 5, 5, false, rolls(0.0)));
        assertArrayEquals(new long[] { 6L, 6L }, PeBeeSwarm.pe$rateAfterSecond(true, 5, 0, false, rolls(0.0)));
    }

    /** A rate at the ceiling saturates instead of wrapping to a negative population. */
    @Test public void extremeRatesSaturateInsteadOfWrapping() {
        assertArrayEquals(new long[] { Long.MAX_VALUE, 0L },
            PeBeeSwarm.pe$rateAfterSecond(false, Long.MAX_VALUE, 0, false, rolls(0.0, 0.1)));
        // The pair sum saturates at Long.MAX_VALUE, whose exact root is 3037000499, so the frozen double is 6074000998
        // and never a wrapped negative.
        assertEquals(3037000499L, PeBeeSwarm.pe$combAmount(false, Long.MAX_VALUE, Long.MAX_VALUE, false));
        assertEquals(6074000998L, PeBeeSwarm.pe$combAmount(false, Long.MAX_VALUE, Long.MAX_VALUE, true));
        // The pan payout while frozen is the rate itself, so the ceiling passes through unchanged.
        assertEquals(Long.MAX_VALUE, PeBeeSwarm.pe$combAmount(true, Long.MAX_VALUE, 0, true));
    }

    /**
     * Three rows and the frozen flag come back from disk unchanged.
     *
     * <p>{@code writeToNBT}/{@code readFromNBT} are the whole of {@code PeBeeWorldData}'s persistence, and the record is
     * keyed by {@code dim:x,y,z} - a negative coordinate is the case a hand-rolled key format usually loses.</p>
     */
    @Test public void threeRowsAndTheFrozenFlagSurviveAnNbtRoundTrip() {
        PeBeeWorldData saved = new PeBeeWorldData("test");
        assertTrue(saved.pe$deposit(0, 10, 64, -3, "rootBees:speciesForest", 4, 7));
        assertTrue(saved.pe$deposit(0, 10, 64, -3, "rootBees:speciesMeadows", 9, 9));
        assertTrue(saved.pe$deposit(0, 10, 64, -3, "rootBees:speciesModest", 0, 0));
        long announced = saved.pe$mutations();
        assertTrue("each deposit announced itself to the save system", announced >= 3L);
        saved.pe$setFrozen(0, 10, 64, -3, "rootBees:speciesMeadows", true);
        assertEquals("the frozen switch is a write too", announced + 1L, saved.pe$mutations());
        int untouched = saved.pe$rows(0, 10, 64, -3).length;
        assertEquals("reading a row is not a write", announced + 1L, saved.pe$mutations());
        assertEquals(3, untouched);

        NBTTagCompound tag = new NBTTagCompound();
        saved.writeToNBT(tag);

        PeBeeWorldData loaded = new PeBeeWorldData("test");
        loaded.readFromNBT(tag);

        String[] rows = loaded.pe$rows(0, 10, 64, -3);
        assertArrayEquals(saved.pe$rows(0, 10, 64, -3), rows);
        assertEquals(3, rows.length);
        assertEquals("rootBees:speciesForest|4|7|false", rows[0]);
        assertEquals("rootBees:speciesMeadows|9|9|true", rows[1]);
        assertEquals("rootBees:speciesModest|0|0|false", rows[2]);
        assertNull("a block that was never recorded holds nothing", loaded.pe$rows(0, 10, 64, -2)[0]);
    }

    /** A7's budget: a fourth species is refused, while a species already listed keeps accumulating. */
    @Test public void aFourthSpeciesIsRefusedButAnExistingOneAccumulates() {
        PeBeeWorldData data = new PeBeeWorldData("test");
        assertTrue(data.pe$deposit(0, 1, 2, 3, "a", 1, 1));
        assertTrue(data.pe$deposit(0, 1, 2, 3, "b", 1, 1));
        assertTrue(data.pe$deposit(0, 1, 2, 3, "c", 1, 1));
        assertFalse("the panel has three rows and no fourth", data.pe$deposit(0, 1, 2, 3, "d", 1, 1));
        assertTrue(data.pe$deposit(0, 1, 2, 3, "a", 2, 3));
        assertEquals("a|3|4|false", data.pe$rows(0, 1, 2, 3)[0]);

        data.pe$delete(0, 1, 2, 3);
        assertNull(data.pe$rows(0, 1, 2, 3)[0]);
        assertTrue("a broken block leaves room for a new species", data.pe$deposit(0, 1, 2, 3, "d", 1, 1));
    }
}
