package moze_intel.projecte.integration.gt;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * <b>The crucible bridge's aspect arithmetic, as pure functions over {@code Map<String, Integer>}.</b> One source of
 * units, one meaning of "covers", one atomicity rule - and nothing else imported, so this class is unit-testable in a JVM
 * with neither Minecraft nor Thaumcraft on the path ({@link PeAspectPoolTest}).
 *
 * <p><b>What a map is.</b> A key is {@code Aspect.getTag()} - the string {@link PeThaumcraftLink#pe$aspectsOf(ItemStack)}
 * and {@link PeThaumcraftRecipes.CrucibleRow#aspects} are keyed by - and a value is a positive amount of that aspect. The
 * seam multiplies an item's aspects by its stack size before answering, so a merged pool is already in <em>items</em>:
 * nothing here multiplies anything a second time.</p>
 *
 * <p><b>Absence is zero.</b> {@link #covers} and {@link #take} read a key the pool does not list as {@code 0}, which is
 * what lets a caller offer only what it actually has. {@link #merge} therefore skips a non-positive amount instead of
 * storing one: a stored zero would be indistinguishable from absence to every reader, while an entry a caller could see
 * would make two maps that mean the same thing compare differently.</p>
 *
 * <p><b>{@link #take} is atomic.</b> It asks {@link #covers} first and writes only when the whole need is satisfied, so a
 * refused take leaves the pool exactly as it was - the same rule {@code PeThaumcraftLink.pe$wandPay} applies to vis, and
 * the reason the crucible can decide "this craft is affordable" without a copy.</p>
 */
public final class PeAspectPool {

    private PeAspectPool() {}

    /**
     * Adds every aspect of {@code add} into {@code into} and answers the map it wrote, which is {@code into} itself -
     * a {@code null} {@code into} becomes a fresh {@link LinkedHashMap}. A {@code null} {@code add} adds nothing, and so
     * does an entry whose key or amount is missing or not positive. Amounts saturate at {@link Integer#MAX_VALUE} rather
     * than wrapping, so no merge can turn a large pool negative.
     */
    public static Map<String, Integer> merge(Map<String, Integer> into, Map<String, Integer> add) {
        final Map<String, Integer> pool = into == null ? new LinkedHashMap<String, Integer>() : into;
        if (add == null) return pool;
        for (Map.Entry<String, Integer> entry : add.entrySet()) {
            if (entry == null || entry.getKey() == null || entry.getValue() == null) continue;
            final int amount = entry.getValue().intValue();
            if (amount <= 0) continue;
            final Integer old = pool.get(entry.getKey());
            final long sum = (old == null ? 0L : (long) old.intValue()) + (long) amount;
            pool.put(entry.getKey(), Integer.valueOf(sum > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum));
        }
        return pool;
    }

    /**
     * Whether {@code pool} holds at least {@code need} of every aspect, {@code need} being the per-aspect cost table a
     * recipe carries. An empty (or {@code null}) need is covered by anything, including an empty pool; a {@code null}
     * pool covers nothing but an empty need. A key the pool does not list counts as {@code 0}.
     */
    public static boolean covers(Map<String, Integer> pool, Map<String, Integer> need) {
        if (need == null || need.isEmpty()) return true;
        if (pool == null) return false;
        for (Map.Entry<String, Integer> entry : need.entrySet()) {
            if (entry == null || entry.getKey() == null || entry.getValue() == null) continue;
            final int want = entry.getValue().intValue();
            if (want <= 0) continue;
            final Integer have = pool.get(entry.getKey());
            if (have == null || have.intValue() < want) return false;
        }
        return true;
    }

    /**
     * Takes {@code need} out of {@code pool} <b>atomically</b>: {@link #covers} decides first and writes nothing, so a
     * refused take leaves every aspect exactly as it was and answers {@code false}. Answers {@code true} when the whole
     * need was taken, or when there was nothing to take.
     *
     * <p>An entry that reaches {@code 0} stays in the map at {@code 0} rather than being removed: every reader here treats
     * absence as zero, and removing keys while a caller iterates a copy of the pool would be a trap for no gain.</p>
     */
    public static boolean take(Map<String, Integer> pool, Map<String, Integer> need) {
        if (!covers(pool, need)) return false;
        if (need == null || need.isEmpty() || pool == null) return true;
        for (Map.Entry<String, Integer> entry : need.entrySet()) {
            if (entry == null || entry.getKey() == null || entry.getValue() == null) continue;
            final int want = entry.getValue().intValue();
            if (want <= 0) continue;
            final Integer have = pool.get(entry.getKey());
            if (have == null) continue;
            pool.put(entry.getKey(), Integer.valueOf(Math.max(0, have.intValue() - want)));
        }
        return true;
    }

    /**
     * {@code n} whole copies of {@code pool}, as a new map: every amount multiplied by {@code n}, saturating at
     * {@link Integer#MAX_VALUE}. A {@code null} pool and a non-positive {@code n} answer an empty map.
     *
     * <p><b>{@code n == 1} is the copy.</b> A caller that needs a pool of its own - the crucible computes what it is about
     * to throw away out of a copy - writes {@code scaled(pool, 1)} instead of copying by hand, so the shape of every map
     * this bridge works with comes out of this class.</p>
     */
    public static Map<String, Integer> scaled(Map<String, Integer> pool, int n) {
        final Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        if (pool == null || n <= 0) return out;
        for (Map.Entry<String, Integer> entry : pool.entrySet()) {
            if (entry == null || entry.getKey() == null || entry.getValue() == null) continue;
            final int amount = entry.getValue().intValue();
            if (amount <= 0) continue;
            final long product = (long) amount * (long) n;
            out.put(entry.getKey(), Integer.valueOf(product > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) product));
        }
        return out;
    }
}
