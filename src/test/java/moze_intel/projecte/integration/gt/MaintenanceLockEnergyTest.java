package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The celestial lock is charged, not granted: a locked recipe spends the total the unlocked one would spend, and no lock is
 * allowed to charge more per tick than the machine accepts.
 */
public class MaintenanceLockEnergyTest {

    /** {@code MTEMultiBlockBase.postCheckRecipe}: over this, the recipe fails after the inputs are gone. */
    private static final long INT_CAP = Integer.MAX_VALUE;
    /** {@code MTEExtendedPowerMultiBlockBase.postCheckRecipe}: no {@code int} gate on the long-power lineage. */
    private static final long LONG_CAP = Long.MAX_VALUE;

    /** Short, natural and long locks: the total is the natural one in all three directions. */
    @Test
    public void lockConservesTheNaturalTotal() {
        // 8 EU/t for 200 ticks = 1600 EU; half the time is twice the power.
        assertEquals(16L, PEMaintenanceDuration.pe$conservedEut(8L, 200.0D, 100.0D));
        // 100 EU/t for 40 ticks = 4000 EU; twice the time is half the power.
        assertEquals(100L * 40L / 80L, PEMaintenanceDuration.pe$conservedEut(100L, 40.0D, 80.0D));
        // ceil(7 * 100 / 30) = 24: rounded up, so the shortened recipe is never even one EU cheaper than the natural one.
        assertEquals(24L, PEMaintenanceDuration.pe$conservedEut(7L, 100.0D, 30.0D));
        // A lock longer than the recipe pays less per tick (100 * 100 / 400 = 25).
        assertEquals(25L, PEMaintenanceDuration.pe$conservedEut(100L, 100.0D, 400.0D));
        // The lock may equal the natural duration, which then costs exactly what GregTech computed.
        assertEquals(8L, PEMaintenanceDuration.pe$conservedEut(8L, 200.0D, 200.0D));
    }

    /** The ceiling is a ceiling: the answer is the smallest EU/t whose total covers the natural one, never less. */
    @Test
    public void conservedTotalIsTheSmallestCoveringValue() {
        final long[] eus = { 1L, 7L, 8L, 100L, 4096L, 2000000000L };
        final double[] durs = { 20.0D, 100.0D, 200.0D, 1000.0D };
        final double[] locks = { 20.0D, 30.0D, 80.0D, 100.0D, 400.0D, 1000.0D, 72000.0D };
        for (final long eu : eus) {
            for (final double dur : durs) {
                for (final double lock : locks) {
                    final long eut = PEMaintenanceDuration.pe$conservedEut(eu, dur, lock);
                    assertTrue(eut >= 1L);
                    // Every tick of the locked recipe times the charge covers the whole natural recipe ...
                    assertTrue(eut * lock >= eu * dur);
                    // ... and one EU/t less does not, i.e. nothing is given away and nothing is wasted.
                    if (eut > 1L) assertTrue((eut - 1L) * lock < eu * dur);
                }
            }
        }
    }

    /** A lock that would not fit the ceiling is widened to the shortest duration that does fit. */
    @Test
    public void lockIsWidenedWhenTheChargeWouldNotFit() {
        // 2e9 EU/t for 1000 ticks = 2e12 EU. At 100 ticks that is 2e10 EU/t, ten times the int ceiling.
        final double widened = PEMaintenanceDuration.pe$lockDurationForCap(2000000000L, 1000.0D, 100.0D, INT_CAP);
        assertEquals(932.0D, widened, 0.0D);
        assertTrue(widened > 100.0D);
        assertTrue(widened <= 1000.0D);
        assertTrue(PEMaintenanceDuration.pe$conservedEut(2000000000L, 1000.0D, widened) <= INT_CAP);
        // A lock that already fits is handed back untouched, which is the ordinary case.
        assertEquals(100.0D, PEMaintenanceDuration.pe$lockDurationForCap(8L, 200.0D, 100.0D, INT_CAP), 0.0D);
    }

    /** When even the unchecked recipe is over the ceiling, nothing is scaled at all: GregTech's own numbers stand. */
    @Test
    public void impossibleCapScalesNothing() {
        // 3e9 EU/t is already above the int ceiling before any lock, so no duration can pay for it.
        assertEquals(0.0D, PEMaintenanceDuration.pe$lockDurationForCap(3000000000L, 100.0D, 20.0D, INT_CAP), 0.0D);
        // The cap that would fit the very same recipe proves it is the cap and not the arithmetic.
        assertTrue(PEMaintenanceDuration.pe$lockDurationForCap(3000000000L, 100.0D, 20.0D, LONG_CAP) > 0.0D);
    }

    /** The two ceilings, and what a long-power machine may be charged that an ordinary one may not. */
    @Test
    public void longPowerMachinesAcceptChargeAboveInt() {
        assertEquals(INT_CAP, PEMaintenanceDuration.pe$eutCap(false));
        assertEquals(LONG_CAP, PEMaintenanceDuration.pe$eutCap(true));
        // 1e9 EU/t for 1000 ticks = 1e12 EU: at 20 ticks that is 5e10 EU/t.
        assertEquals(20.0D, PEMaintenanceDuration.pe$lockDurationForCap(1000000000L, 1000.0D, 20.0D, LONG_CAP), 0.0D);
        assertTrue(PEMaintenanceDuration.pe$conservedEut(1000000000L, 1000.0D, 20.0D) > INT_CAP);
        // The same recipe on an ordinary machine has to be stretched to 466 ticks to fit an int.
        assertEquals(466.0D, PEMaintenanceDuration.pe$lockDurationForCap(1000000000L, 1000.0D, 20.0D, INT_CAP), 0.0D);
    }

    /** No answer below one EU/t, and no arithmetic invented for inputs that carry no total. */
    @Test
    public void floorOfOneAndDegenerateInputs() {
        assertEquals(1L, PEMaintenanceDuration.pe$conservedEut(1L, 100.0D, 72000.0D));
        assertEquals(1L, PEMaintenanceDuration.pe$conservedEut(1L, 20.0D, 72000.0D));
        // Free and unpaid recipes are not this arithmetic's business: they are handed back unchanged.
        assertEquals(0L, PEMaintenanceDuration.pe$conservedEut(0L, 10.0D, 5.0D));
        assertEquals(5L, PEMaintenanceDuration.pe$conservedEut(5L, 0.0D, 10.0D));
        assertEquals(5L, PEMaintenanceDuration.pe$conservedEut(5L, 10.0D, 0.0D));
        assertEquals(Long.MAX_VALUE, PEMaintenanceDuration.pe$conservedEut(Long.MAX_VALUE, 1.0E300D, 1.0D));
    }

    /**
     * Whatever the numbers, a positive answer fits the cap, is never shorter than the lock, and never stretches past the
     * unchecked recipe on the way to a fitting charge. A lock longer than the natural duration is the lock's own doing -
     * that is what "dictates the time" means - so the untouched answer is allowed to exceed it.
     */
    @Test
    public void everyPositiveAnswerFitsTheCap() {
        final long[] eus = { 1L, 1000L, 2000000000L, 2147483647L, 2147483648L, 3000000000L, 9000000000L };
        final double[] durs = { 20.0D, 100.0D, 1000.0D };
        final double[] locks = { 20.0D, 100.0D, 1000.0D };
        for (final long eu : eus) {
            for (final double dur : durs) {
                for (final double lock : locks) {
                    final double target = PEMaintenanceDuration.pe$lockDurationForCap(eu, dur, lock, INT_CAP);
                    if (!(target > 0.0D)) continue;
                    assertTrue(target >= lock);
                    assertTrue(target <= Math.max(lock, dur));
                    if (target > lock) assertTrue(target <= dur);
                    assertTrue(PEMaintenanceDuration.pe$conservedEut(eu, dur, target) <= INT_CAP);
                }
            }
        }
    }

    /**
     * The percentage mode and the "no port here" case are this class's untouched paths: no lock means the very same double
     * comes back, which is what the duration injection relies on when it calls {@code pe$scale} instead of the lock.
     */
    @Test
    public void unlockedPathsAreIdentical() {
        for (final double d : new double[] { 1.0D, 20.0D, 12345.0D, 2147483647.0D }) {
            assertEquals(d, PEMaintenanceDuration.pe$scale(null, d), 0.0D);
            assertEquals(d, PEMaintenanceDuration.pe$shorten(d, PEMaintenanceDuration.PE_NO_SCALING, false, 20), 0.0D);
            // The 1% tier keeps its own floor of one tick, exactly as before this change.
            assertEquals(Math.max(1.0D, (double) ((long) d / 100L)), PEMaintenanceDuration.pe$shorten(d, 1, false, 20),
                0.0D);
        }
        // No machine, no port, no lock: the EU/t injection is never reached because this answer is zero.
        assertEquals(0, PEMaintenanceDuration.pe$lockTicks(null));
    }
}
