package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;

/**
 * The aspect arithmetic of {@link PeAspectPool}, as arithmetic: every case here is two maps and one answer, so it runs in a
 * JVM with neither Minecraft nor Thaumcraft on the path. {@link PeAuraCoreCrucible} decides <em>which</em> pool a craft can
 * boil; this class decides only what "merge", "covers", "take" and "scaled" mean, which is why nothing here builds a stack.
 *
 * <p><b>The four rules worth pinning.</b> A merge adds and never overwrites; an aspect the pool does not list reads as
 * {@code 0}, so a small pool is short rather than absent; a take that cannot pay <em>nothing</em> leaves the pool exactly as
 * it was; and {@code scaled(pool, 1)} is a copy, which is how the bridge computes what it throws away without copying a map
 * by hand.</p>
 */
public class PeAspectPoolTest {

    /** A map from alternating {@code "tag", Integer} pairs, in the order given. */
    private static Map<String, Integer> pool(Object... pairs) {
        final Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            out.put((String) pairs[i], (Integer) pairs[i + 1]);
        }
        return out;
    }

    /**
     * A merge accumulates into the map it was handed and answers that same map - not a copy - so a caller that keeps adding
     * pools costs one map. Two aspects, one of them present on both sides, is the whole rule.
     */
    @Test
    public void mergeAccumulatesAndAnswersTheMapItWasGiven() {
        final Map<String, Integer> into = pool("aer", Integer.valueOf(3));
        final Map<String, Integer> merged = PeAspectPool.merge(into, pool("aer", Integer.valueOf(4), "terra",
            Integer.valueOf(5)));
        assertSame("the merge must write into the map it was given", into, merged);
        assertEquals("an aspect on both sides must be added, not overwritten", 7, merged.get("aer").intValue());
        assertEquals("an aspect only the second side carries must arrive whole", 5, merged.get("terra").intValue());
        assertEquals("a merge must not invent a third aspect", 2, merged.size());
    }

    /**
     * The empty cases: merging nothing changes nothing, a {@code null} argument is "nothing" rather than a failure, and an
     * entry that is not a positive amount is not stored - a stored zero would read as absence everywhere else while making
     * two maps that mean the same thing compare differently.
     */
    @Test
    public void mergeOfNothingStoresNothing() {
        final Map<String, Integer> pool = pool("aer", Integer.valueOf(2));
        assertSame("a null addition must leave the map alone", pool, PeAspectPool.merge(pool, null));
        assertEquals("a null addition must not change the amount", 2, pool.get("aer").intValue());
        assertEquals("a null target must become an empty map", 0, PeAspectPool.merge(null, null).size());
        assertEquals("a null target must still take the addition", 4, PeAspectPool.merge(null,
            pool("aer", Integer.valueOf(4))).get("aer").intValue());
        final Map<String, Integer> nothing = pool("aer", Integer.valueOf(0), "terra", Integer.valueOf(-1));
        assertEquals("a non-positive amount must not be stored", 0, PeAspectPool.merge(
            new LinkedHashMap<String, Integer>(), nothing).size());
        assertTrue("an empty need is covered by an empty pool", PeAspectPool.covers(
            new LinkedHashMap<String, Integer>(), new LinkedHashMap<String, Integer>()));
    }

    /**
     * {@code covers} is the affordability question, so its boundary is exact: equal amounts are enough, one short is not,
     * and a key the pool never mentions is the same failure as a key with too little. The empty requirement is covered by
     * anything, including a pool that does not exist.
     */
    @Test
    public void coversIsExactAtTheBoundary() {
        assertTrue("exactly enough must be covered", PeAspectPool.covers(pool("aer", Integer.valueOf(4), "terra",
            Integer.valueOf(1)), pool("aer", Integer.valueOf(4), "terra", Integer.valueOf(1))));
        assertFalse("one short must not be covered", PeAspectPool.covers(pool("aer", Integer.valueOf(3)), pool("aer",
            Integer.valueOf(4))));
        assertFalse("an aspect the pool does not list must count as zero", PeAspectPool.covers(pool("aer",
            Integer.valueOf(9)), pool("aer", Integer.valueOf(9), "ignis", Integer.valueOf(1))));
        assertTrue("an empty requirement must be covered by any pool", PeAspectPool.covers(pool("aer", Integer.valueOf(1)),
            pool()));
        assertTrue("an empty requirement must be covered by no pool at all", PeAspectPool.covers(null, pool()));
        assertFalse("a requirement without a pool must not be covered", PeAspectPool.covers(null, pool("aer",
            Integer.valueOf(1))));
    }

    /**
     * A take is atomic: the pool is asked whether it can pay the <em>whole</em> need first, and a refused take writes
     * nothing. That is what lets the bridge decide "this craft is affordable" without taking a copy of the pool.
     */
    @Test
    public void takeWritesNothingWhenItCannotPay() {
        final Map<String, Integer> poor = pool("aer", Integer.valueOf(3), "terra", Integer.valueOf(8));
        assertFalse("a pool short of one aspect must refuse the whole take", PeAspectPool.take(poor, pool("aer",
            Integer.valueOf(3), "terra", Integer.valueOf(9))));
        assertEquals("a refused take must leave the first aspect alone", 3, poor.get("aer").intValue());
        assertEquals("a refused take must leave the second aspect alone too", 8, poor.get("terra").intValue());
        final Map<String, Integer> rich = pool("aer", Integer.valueOf(5), "terra", Integer.valueOf(2));
        assertTrue("a pool that can pay must take the need", PeAspectPool.take(rich, pool("aer", Integer.valueOf(5))));
        assertEquals("a taken aspect must be spent to zero", 0, rich.get("aer").intValue());
        assertEquals("an aspect outside the need must not move", 2, rich.get("terra").intValue());
    }

    /**
     * {@code scaled} is "n whole copies of this pool": zero copies is the empty table, three copies is three times every
     * aspect, and <b>one copy is the copy</b> - a different map object with the same contents, which is exactly how the
     * crucible computes what it throws away.
     */
    @Test
    public void scaledIsZeroForNoCopiesAndTheCopyForOne() {
        final Map<String, Integer> pool = pool("aer", Integer.valueOf(3), "terra", Integer.valueOf(1));
        assertEquals("zero copies must be an empty map", 0, PeAspectPool.scaled(pool, 0).size());
        final Map<String, Integer> thrice = PeAspectPool.scaled(pool, 3);
        assertEquals("three copies must triple the first aspect", 9, thrice.get("aer").intValue());
        assertEquals("three copies must triple the second aspect", 3, thrice.get("terra").intValue());
        final Map<String, Integer> copy = PeAspectPool.scaled(pool, 1);
        assertNotSame("one copy must be a map of its own", pool, copy);
        assertEquals("one copy must carry the same amounts", Integer.valueOf(3), copy.get("aer"));
        assertEquals("a null pool has no copies", 0, PeAspectPool.scaled(null, 2).size());
        assertEquals("the source pool must be untouched by scaling", 3, pool.get("aer").intValue());
    }
}
