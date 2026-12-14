package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

/**
 * <b>The star crushing offering bus, tested where it does not need a world.</b> The sweep itself
 * ({@code PeStarCrushingBlood#pe$busPass}) needs a BloodMagic master stone, a GregTech base tile and an ME network, so what
 * is pinned here is the arithmetic it is built from - the helpers that decide how much one activation may pay (the
 * packing bound {@code pe$maxParallel}, the minimum {@code pe$parallel}, the long sum {@code pe$countFocus}), what it
 * pays, and what happens to a stack the bus could not hand over.
 *
 * <p>Every number is exact and derived, not recorded: {@code ceil(n^(5/4))} is the smallest {@code k} with
 * {@code k^4 >= n^5}, and {@code ceil(n^(3/2))} the smallest {@code k} with {@code k^2 >= n^3}, so the expectations below
 * can each be checked by hand - {@code 32^1.25 ~ 76.11} therefore 77, {@code 4^1.25 ~ 5.66} therefore 6, and
 * {@code 6 * 8 = 48} for the {@code AMPLIFY_FIRST} order at a parallel count of 8.</p>
 */
public class PeStarCrushingBusTest {

    /** The widest expected product of the four shipped foci, from {@code PeStarCrushingBlood}'s class comment. */
    private static final int WIDEST_SHIPPED_PRODUCT = 4711;

    /**
     * {@code Integer.MAX_VALUE / 4711}: the largest parallel count whose batch of the widest shipped product still packs
     * into an {@code int}. Written as the division {@link PeStarCrushing#pe$maxParallel} performs, so this test cannot
     * record a number the rule has drifted away from.
     */
    private static final int WIDEST_PACKING_LIMIT = Integer.MAX_VALUE / WIDEST_SHIPPED_PRODUCT;

    private static PeSpectralRule rule(int exponentMilli, int order) {
        return PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION, exponentMilli, order);
    }

    /** One offering's products: a single identity, which is all any of these assertions needs. */
    private static List<ItemStack> perCopy(int count) {
        final List<ItemStack> products = new ArrayList<ItemStack>();
        products.add(new ItemStack(new Item(), count));
        return products;
    }

    // ------------------------------------------------------------------ the parallel bound

    /**
     * <b>The parallel bound is derived from the meteor's own products, never from a fixed item count.</b> One activation's
     * pre-amplification batch is {@code perCopy * P} ({@link PeStarCrushing#pe$batch}), so the only thing that can make
     * {@code P} illegal is a product count that wraps an {@code int}. The assertion is deliberately two-sided: the new rule
     * must allow {@code Integer.MAX_VALUE / widest} - the old 4096 refused a bus the pack can really hold, because
     * InfiniStack raises the per-slot limit to {@code 1e9} - and it must allow nothing above it, which a cap of "at least"
     * would not catch.
     */
    @Test
    public void theParallelBoundIsDerivedFromTheMeteorsOwnProducts() {
        // 455844 * 4711 = 2147481084 <= 2147483647 < 2147485795 = 455845 * 4711: the division is the boundary itself.
        assertEquals("Integer.MAX_VALUE / 4711", 455844, WIDEST_PACKING_LIMIT);
        assertEquals("the widest shipped product sets the bound", WIDEST_PACKING_LIMIT,
            PeStarCrushing.pe$maxParallel(perCopy(WIDEST_SHIPPED_PRODUCT)));
        // 只看最宽的那一件：更窄的行不能把界拉低，null 与 0 件不算产量。
        final List<ItemStack> mixed = new ArrayList<ItemStack>();
        mixed.add(new ItemStack(new Item(), 1));
        mixed.add(new ItemStack(new Item(), WIDEST_SHIPPED_PRODUCT));
        mixed.add(null);
        mixed.add(new ItemStack(new Item(), 0));
        mixed.add(new ItemStack(new Item(), 7, 3));
        assertEquals("the widest row decides", WIDEST_PACKING_LIMIT, PeStarCrushing.pe$maxParallel(mixed));
        // 界必须紧：再多一份就会溢出，所以"允许更多"同样是错的。
        assertTrue("one offering more would wrap the batch",
            (long) (WIDEST_PACKING_LIMIT + 1) * (long) WIDEST_SHIPPED_PRODUCT > (long) Integer.MAX_VALUE);
        // 没有正产量就没有可打包的东西：界是 int 的上限本身，而不是 0。
        assertEquals(Integer.MAX_VALUE, PeStarCrushing.pe$maxParallel(perCopy(1)));
        assertEquals(Integer.MAX_VALUE, PeStarCrushing.pe$maxParallel(null));
        assertEquals(Integer.MAX_VALUE, PeStarCrushing.pe$maxParallel(new ArrayList<ItemStack>()));
    }

    /**
     * <b>A bus total above {@code Integer.MAX_VALUE} is summed in {@code long} and then clamped by the packing bound.</b>
     * Two slots of {@code 1e9} offerings are {@code 2_000_000_000} offerings: an {@code int} sum of that bus is a negative
     * number, and the old fixed constant answered 4096 to it. Both halves are asserted because both failures are silent -
     * a wrapped total pays nothing for a full bus, a fixed count under-pays a bus the pack can hold.
     */
    @Test
    public void aLongBusTotalIsClampedByThePackingBoundInsteadOfAFixedCount() {
        final int cap = PeStarCrushing.pe$maxParallel(perCopy(WIDEST_SHIPPED_PRODUCT));
        assertEquals("two billion offerings, clamped by packing and not by a constant", WIDEST_PACKING_LIMIT,
            PeStarCrushing.pe$parallel(2_000_000_000L, Long.MAX_VALUE, cap));
        assertTrue("no fixed item count may decide this", cap > 4096);
        // 这个并行数下的一批产物仍然装得下 int，而且装得满：这正是界的定义，也是它比 4096 更强的地方。
        final long widestBatch = (long) WIDEST_SHIPPED_PRODUCT * (long) WIDEST_PACKING_LIMIT;
        assertEquals(2147481084L, widestBatch);
        assertEquals(widestBatch,
            (long) PeStarCrushing.pe$batch(perCopy(WIDEST_SHIPPED_PRODUCT), WIDEST_PACKING_LIMIT)[0].stackSize);
        assertTrue("the pre-amplification batch must stay inside an int", widestBatch <= (long) Integer.MAX_VALUE);
        // 一份一件的陨星：界就是 int 的上限，此时由可用量决定，仍然不是常数。
        assertEquals("the long total still bounds a huge cap", 2_000_000_000,
            PeStarCrushing.pe$parallel(2_000_000_000L, Long.MAX_VALUE, Integer.MAX_VALUE));
        // 溢出与负数：可用量超过 int 时夹在 int 的上限，永不为负。
        assertEquals(Integer.MAX_VALUE, PeStarCrushing.pe$parallel(Long.MAX_VALUE, Long.MAX_VALUE, Integer.MAX_VALUE));
        assertEquals(0, PeStarCrushing.pe$parallel(0L, Long.MAX_VALUE, Integer.MAX_VALUE));
        assertEquals(0, PeStarCrushing.pe$parallel(-1L, Long.MAX_VALUE, Integer.MAX_VALUE));
        assertEquals(0, PeStarCrushing.pe$parallel(2_000_000_000L, Long.MAX_VALUE, 0));
        assertEquals(0, PeStarCrushing.pe$parallel(2_000_000_000L, 0L, cap));
    }

    /**
     * <b>The three bounds still meet at a minimum now that one of them is derived</b>, and the clock is unchanged: the
     * packing bound replaced the constant, it did not remove the other two.
     */
    @Test
    public void theParallelCountNeverPassesTheDynamicBound() {
        final int cap = PeStarCrushing.pe$maxParallel(perCopy(WIDEST_SHIPPED_PRODUCT));
        for (long available = 0L; available <= 5L; available++) {
            for (long affordable = 0L; affordable <= 5L; affordable++) {
                final int parallel = PeStarCrushing.pe$parallel(available, affordable, cap);
                assertTrue("available " + available, parallel >= 0);
                assertTrue("available " + available, (long) parallel <= available);
                assertTrue("affordable " + affordable, (long) parallel <= affordable);
                assertTrue("available " + available, parallel <= cap);
                if (available == 0L || affordable == 0L) assertEquals(0, parallel);
            }
        }
        assertEquals(3, PeStarCrushing.pe$parallel(3L, 1000L, cap));
        assertEquals(3, PeStarCrushing.pe$parallel(64L, 3L, cap));
        assertEquals("the clock is untouched by any of this", 20, PeStarCrushing.PE_BUS_PERIOD);
        assertEquals("a bus pass is one second of world time", 20 / PeStarCrushing.PE_BUS_PERIOD, 1);
    }

    // ------------------------------------------------------------------ one activation's batch

    /**
     * <b>One offering's products, computed once, multiplied by the parallel count.</b> The templates must come out untouched:
     * the same list is what the next activation multiplies again, so a mutated template would pay twice on every pass.
     */
    @Test
    public void theBatchIsOneOfferingTimesTheParallel() {
        final Item item = new Item();
        final List<ItemStack> products = new ArrayList<ItemStack>();
        products.add(new ItemStack(item, 5));
        products.add(null);
        products.add(new ItemStack(item, 0));
        products.add(new ItemStack(item, 3, 7));
        final ItemStack[] batch = PeStarCrushing.pe$batch(products, 8);
        assertEquals(2, batch.length);
        assertEquals(40, batch[0].stackSize);
        assertEquals(24, batch[1].stackSize);
        assertEquals("the second identity keeps its damage value", 7, batch[1].getItemDamage());
        // 模板一个数都不许动，否则下一轮会把放大过的产量再乘一遍。
        assertEquals(5, products.get(0).stackSize);
        assertEquals(3, products.get(3).stackSize);
        assertEquals(40, PeStarCrushing.pe$batch(products, 8)[0].stackSize);
        // 一份祭品的产量就是 NEI 那一行读到的数：并行数为 1 时批次与单位值相同。
        final ItemStack[] one = PeStarCrushing.pe$batch(products, 1);
        assertEquals(5, one[0].stackSize);
        assertEquals(3, one[1].stackSize);
        // 没有祭品、没有并行数：空批次，绝不产出。
        assertEquals(0, PeStarCrushing.pe$batch(null, 8).length);
        assertEquals(0, PeStarCrushing.pe$batch(products, 0).length);
        assertEquals(0, PeStarCrushing.pe$batch(new ArrayList<ItemStack>(), 8).length);
    }

    /**
     * <b>Where the parallel factor goes, in both orders, through the one implementation that exists.</b> The batch total of
     * one identity is {@code perCopy * P}; {@code PE_SPECTRAL_PARALLEL_FIRST} applies the exponent to that total while
     * {@code PE_SPECTRAL_AMPLIFY_FIRST} divides exactly one copy back out and multiplies the bonus by {@code P} - so the
     * second order is the smaller one for every {@code P > 1}, and both are at least the unamplified batch.
     */
    @Test
    public void theBatchIsAmplifiedWithTheOrderTheBlockCarries() {
        final ItemStack[] batch = PeStarCrushing.pe$batch(perCopy(4), 8);
        assertEquals(32, batch[0].stackSize);
        final ItemStack[] parallelFirst = PeSpectralOutputs
            .items(batch, rule(1250, MTEHatchProjectEBase.PE_SPECTRAL_PARALLEL_FIRST), 8, null);
        // ceil(32^1.25): 76^4 = 33362176 < 33554432 = 32^5 <= 77^4, so the ceiling is 77.
        assertEquals(1, parallelFirst.length);
        assertEquals(77, parallelFirst[0].stackSize);
        final ItemStack[] amplifyFirst = PeSpectralOutputs
            .items(batch, rule(1250, MTEHatchProjectEBase.PE_SPECTRAL_AMPLIFY_FIRST), 8, null);
        // ceil(4^1.25) * 8 = 6 * 8: 6^4 = 1296 >= 1024 = 4^5 and 5^4 = 625 < 1024.
        assertEquals(1, amplifyFirst.length);
        assertEquals(48, amplifyFirst[0].stackSize);
        assertTrue("the historical order pays the exponent on the whole batch, so it pays at least as much",
            parallelFirst[0].stackSize >= amplifyFirst[0].stackSize);
        assertTrue("and neither order pays less than the batch itself",
            amplifyFirst[0].stackSize >= 32 && parallelFirst[0].stackSize >= 32);
        // The panel's other end: ceil(32^1.5) = 182 (181^2 = 32761 < 32768 = 32^3 <= 182^2) and 4^1.5 = 8 exact.
        assertEquals(182, PeSpectralOutputs
            .items(PeStarCrushing.pe$batch(perCopy(4), 8), rule(1500, MTEHatchProjectEBase.PE_SPECTRAL_PARALLEL_FIRST), 8,
                null)[0].stackSize);
        assertEquals(64, PeSpectralOutputs
            .items(PeStarCrushing.pe$batch(perCopy(4), 8), rule(1500, MTEHatchProjectEBase.PE_SPECTRAL_AMPLIFY_FIRST), 8,
                null)[0].stackSize);
    }

    /**
     * <b>An amplified row is split by {@code PeSpectralOutputs#items} when it exceeds a stack, and that is allowed.</b> At a
     * parallel count of 8 the widest shipped product stays inside one row - {@code (4711 * 8)^1.5 = 7316522 < 2^31} - which
     * is the arithmetic this test pins. It is not a cap on the parallel count: a larger count simply produces several rows
     * of one identity, which is why the packing bound in {@link PeStarCrushing#pe$maxParallel} is the only limit.
     */
    @Test
    public void theWidestShippedProductStaysInOneRowAtTheCap() {
        final ItemStack[] batch = PeStarCrushing.pe$batch(perCopy(WIDEST_SHIPPED_PRODUCT), 8);
        assertEquals(37688, batch[0].stackSize);
        final ItemStack[] rows = PeSpectralOutputs
            .items(batch, rule(1500, MTEHatchProjectEBase.PE_SPECTRAL_PARALLEL_FIRST), 8, null);
        assertEquals("one row per identity, whatever the amount", 1, rows.length);
        assertEquals(7316522, rows[0].stackSize);
        assertTrue("the widest setting must stay inside one stack", rows[0].stackSize < Integer.MAX_VALUE);
    }

    // ------------------------------------------------------------------ the pass-through

    /**
     * <b>Count conservation for a stack that is not an offering</b>: what the pass kept plus what the network took is
     * always what the slot held, and a refusal ({@code moved == 0}) always keeps everything. Both are the rule the parent's
     * fourth requirement states, and both failure modes are silent - clearing a slot on a refusal voids a player's item,
     * and a remainder above the original count would let a later edit hand the same stack out twice.
     */
    @Test
    public void thePassThroughKeepsEveryItemItCannotHandOver() {
        for (int before = 0; before <= 64; before++) {
            for (int moved = -2; moved <= before + 2; moved++) {
                final int kept = PeStarCrushing.pe$passThroughLeft(before, moved);
                final int handedOver = Math.max(0, Math.min(moved, before));
                assertEquals("before " + before + ", moved " + moved, before, kept + handedOver);
                assertTrue("kept is never negative", kept >= 0);
                assertTrue("kept never exceeds what the slot held", kept <= before);
                if (moved <= 0) assertEquals("a refused pass-through never voids the stack", before, kept);
                if (moved >= before) assertEquals("a whole acceptance clears the slot", 0, kept);
            }
        }
    }
}
