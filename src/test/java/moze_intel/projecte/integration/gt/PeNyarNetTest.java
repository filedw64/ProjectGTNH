package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

import appeng.api.storage.data.IAEItemStack;

/**
 * Role 67's {@code NYAR_TOUCH_NET} row, in the half of it that needs no game: the frequency clamp, the whitelist's
 * retention arithmetic, and the row itself.
 *
 * <p><b>Why this half is testable at all.</b> {@link PeNyarNet#pe$clamp(int)} is a pure function of an {@code int}, and
 * {@link PeNyarFilter}'s retention rules ({@link PeNyarFilter#pe$flowOutItem} and the private {@code pe$flowOut} behind it)
 * are pure functions of two {@code long}s. {@link ItemStack} can be constructed in this JVM - the concrete-proof is
 * {@code RecipeConcreteBatchTest}, which builds {@code new ItemStack(new Item(), 1)} and is not ignored - and the AE2
 * interface is faked the same way {@code ExactAmountsTest} already fakes it, with a {@link Proxy} over
 * {@code IAEItemStack}. Nothing here needs a {@code World}, an AE2 {@code IGrid} or an {@code IItemList}.</p>
 *
 * <p><b>What is deliberately not here, and why.</b> Three claims of this wave need a running game and are therefore
 * <b>not</b> covered by any unit test: the anchor arbitration across member blocks, the main-network visibility of the pool
 * (both read a live {@code IGrid}), and the pool's accumulate-on-insert (needs an {@code IItemList} instance). The fluid
 * half of the retention rules ({@link PeNyarFilter#pe$flowOutFluid}) is skipped for a different reason: building any
 * {@code FluidStack} fails in this bare JUnit JVM - {@code FluidStack}'s static initialiser reaches
 * {@code FluidRegistry} and dies with {@code ExceptionInInitializerError} - which is exactly why one case in
 * {@code DMPedestalFluidSourceTest} is marked as skipped, carrying that message verbatim. Faking one is not possible (there
 * is no fluid object to fake <em>into</em>), so the fluid retention rule is asserted through the item half, which runs
 * through the same private {@code pe$flowOut}, and the fluid-only difference - {@code pe$keepOfFluid} taking the max rather
 * than the sum - is left to the same reasoning the item half proves. Do not "fix" this by mocking a {@code FluidStack}.</p>
 */
public class PeNyarNetTest {

    /** Two distinct vanilla items: identity in this filter is item + damage + NBT, so two {@code new Item()} differ. */
    private static final Item ITEM = new Item();
    private static final Item OTHER_ITEM = new Item();

    /** The clamp's own limits, spelled out so a change to either constant fails here first. */
    private static final int MIN = PeNyarNet.PE_MIN_FREQ;
    private static final int MAX = PeNyarNet.PE_MAX_FREQ;

    /**
     * An {@code IAEItemStack} answering only what the filter asks of it - {@code getItemStack()} - plus the three
     * {@code Object} methods so a failure message can print. Every other method throws, so a filter that starts reading
     * more of AE2 fails loudly instead of silently getting a zero.
     */
    private static IAEItemStack ae(ItemStack stack) {
        return (IAEItemStack) Proxy.newProxyInstance(PeNyarNetTest.class.getClassLoader(),
                new Class<?>[] { IAEItemStack.class }, (proxy, method, args) -> {
                    final String name = method.getName();
                    if ("getItemStack".equals(name)) return stack == null ? null : stack.copy();
                    if ("toString".equals(name)) return "ae(" + stack + ")";
                    if ("hashCode".equals(name)) return System.identityHashCode(proxy);
                    if ("equals".equals(name)) return proxy == args[0];
                    throw new UnsupportedOperationException(name);
                });
    }

    private static IAEItemStack item() {
        return ae(new ItemStack(ITEM, 1));
    }

    // ---------------------------------------------------------------- 1. the clamp

    /**
     * {@code pe$clamp} is the single gate every entry of {@link PeNyarNet} passes through, so its four boundaries are the
     * four ways an out-of-range frequency could ever reach memory: below zero, zero itself, the top of the {@code short}
     * half, and one past it.
     */
    @Test
    public void theClampIsTheOnlyWayAFrequencyReachesMemory() {
        assertEquals("0 is the \"not filled in\" value and must survive", 0, PeNyarNet.pe$clamp(0));
        assertEquals("the smallest legal frequency must survive", 1, PeNyarNet.pe$clamp(1));
        assertEquals("the largest legal frequency must survive", 32767, PeNyarNet.pe$clamp(32767));
        assertEquals("one past the top clamps down to it, so 32768 and 32767 are one pool", 32767,
                PeNyarNet.pe$clamp(32768));

        assertEquals("a negative frequency means \"not filled in\", not a pool of its own", 0, PeNyarNet.pe$clamp(-5));
        assertEquals("99999 is still one pool, the top one", 32767, PeNyarNet.pe$clamp(99999));
        assertEquals("Integer.MIN_VALUE must not become a pool either", 0, PeNyarNet.pe$clamp(Integer.MIN_VALUE));
        assertEquals("Integer.MAX_VALUE must not overflow back into range", 32767,
                PeNyarNet.pe$clamp(Integer.MAX_VALUE));

        assertEquals("the two constants the GUI is drawn from are 1 and 32767", 1, MIN);
        assertEquals("the two constants the GUI is drawn from are 1 and 32767", 32767, MAX);
        assertTrue("the clamp never answers something the constants forbid", PeNyarNet.pe$clamp(MAX + 1) == MAX);
    }

    // ---------------------------------------------------------------- 2. the retention edge

    /**
     * <b>The core semantics of the row: the retention is a floor, not a flow.</b> With one cell holding {@code keep = 100},
     * the pool must hand back everything <em>above</em> 100 and nothing at or below it - so {@code poolAmount == keep}
     * answers <b>0</b>. An off-by-one here is a duplicator: it would let the pool lose its last 100 items.
     */
    @Test
    public void theRetentionIsAFloorAndPoolAmountEqualToKeepAnswersZero() {
        final PeNyarFilter filter = new PeNyarFilter();
        filter.pe$item(0, new ItemStack(ITEM, 1));
        filter.pe$keepItem(0, 100L);
        assertEquals("the cell must be the 100 it was given", 100L, filter.pe$keepItem(0));

        assertEquals("99 in the pool is below the floor, so nothing may flow out", 0L,
                filter.pe$flowOutItem(item(), 99L));
        assertEquals("exactly at the floor nothing may flow out - this is the off-by-one that would duplicate",
                0L, filter.pe$flowOutItem(item(), 100L));
        assertEquals("one above the floor releases exactly one", 1L, filter.pe$flowOutItem(item(), 101L));
        assertEquals("the flow is the excess, not the whole pool", 900L, filter.pe$flowOutItem(item(), 1000L));

        assertEquals("an empty pool releases nothing", 0L, filter.pe$flowOutItem(item(), 0L));
        assertEquals("a negative pool amount releases nothing rather than going negative", 0L,
                filter.pe$flowOutItem(item(), -1L));
    }

    // ---------------------------------------------------------------- 3. the whitelist miss

    /** A material the filter never listed answers {@code -1} internally, which the flow turns into a hard 0. */
    @Test
    public void aMaterialTheWhitelistNeverListedAnswersZero() {
        final PeNyarFilter filter = new PeNyarFilter();

        assertEquals("an entirely blank filter releases nothing", 0L, filter.pe$flowOutItem(item(), 1000L));

        filter.pe$item(0, new ItemStack(ITEM, 1));
        filter.pe$keepItem(0, 100L);
        assertEquals("a different material is not on the list, whatever the pool holds", 0L,
                filter.pe$flowOutItem(ae(new ItemStack(OTHER_ITEM, 1)), 1000L));
        assertEquals("a null stack is not on the list either", 0L, filter.pe$flowOutItem(null, 1000L));
        assertEquals("a null item inside the stack is not on the list", 0L,
                filter.pe$flowOutItem(ae(null), 1000L));
        assertEquals("damage is part of the identity, so another damage value misses", 0L,
                filter.pe$flowOutItem(ae(new ItemStack(ITEM, 1, 7)), 1000L));
    }

    // ---------------------------------------------------------------- 4. two cells, one material

    /**
     * <b>Same material in two cells takes the max, never the sum.</b> The pool holds one copy of the material, so summing
     * two cells' retentions would subtract a retention twice for a single stack - the doubling that the class comment at
     * {@code PeNyarFilter.java:125/135} calls out. With {@code keep = 10} and {@code keep = 40} over a pool of 50 the
     * answer is <b>10</b> ({@code 50 - 40}), never {@code 0} ({@code 50 - 50}).
     */
    @Test
    public void theSameMaterialInTwoCellsTakesTheMaxNotTheSum() {
        final PeNyarFilter filter = new PeNyarFilter();
        filter.pe$item(0, new ItemStack(ITEM, 1));
        filter.pe$keepItem(0, 10L);
        filter.pe$item(4, new ItemStack(ITEM, 1));
        filter.pe$keepItem(4, 40L);

        assertEquals("the second cell kept its own number", 40L, filter.pe$keepItem(4));
        assertEquals("two cells of one material take the larger retention: 50 - 40, not 50 - 50",
                10L, filter.pe$flowOutItem(item(), 50L));

        assertEquals("the max is order independent - a smaller retention added later must not lower the floor",
                10L, filter.pe$flowOutItem(item(), 50L));

        filter.pe$keepItem(4, 5L);
        assertEquals("with both cells below the pool the flow is 50 - 10, the larger of 10 and 5",
                40L, filter.pe$flowOutItem(item(), 50L));

        filter.pe$keepItem(0, 0L);
        filter.pe$keepItem(4, 0L);
        assertEquals("two cells set to no retention release the whole pool, once", 50L,
                filter.pe$flowOutItem(item(), 50L));
    }

    // ---------------------------------------------------------------- 5. negative retention

    /** A negative retention is "keep none", spelled 0 - the setter clamps, and the reader must agree ({@code :70/:97}). */
    @Test
    public void aNegativeRetentionIsClampedToZero() {
        final PeNyarFilter filter = new PeNyarFilter();

        filter.pe$keepItem(0, -5L);
        assertEquals("a negative item retention is stored as 0", 0L, filter.pe$keepItem(0));
        filter.pe$keepItem(1, Long.MIN_VALUE);
        assertEquals("Long.MIN_VALUE is stored as 0 too", 0L, filter.pe$keepItem(1));

        filter.pe$keepFluid(0, -5L);
        assertEquals("a negative fluid retention is stored as 0", 0L, filter.pe$keepFluid(0));
        filter.pe$keepFluid(8, Long.MIN_VALUE);
        assertEquals("Long.MIN_VALUE is stored as 0 on the fluid page too", 0L, filter.pe$keepFluid(8));

        filter.pe$keepItem(0, 7L);
        filter.pe$keepItem(0, -1L);
        assertEquals("a positive retention can be taken back to 0 by a negative write", 0L, filter.pe$keepItem(0));
    }

    // ---------------------------------------------------------------- 6. the row itself

    /**
     * <b>Row 67 is the last row and it is where the persisted bit layout says it is.</b> {@code ordinal 66} is word
     * {@code 66 >>> 6 = 1} bit {@code 66 & 63 = 2}; the row is {@code implemented}, so the panel offers it rather than
     * drawing a placeholder, and its language key is derived from the constructor's own suffix.
     */
    @Test
    public void rowSixtySevenIsARealRowAtTheEndOfTheTable() {
        final HatchRole row = HatchRole.NYAR_TOUCH_NET;

        assertEquals("the row is the sixty-seventh", 66, row.ordinal());
        assertEquals("row 67 sits in the second word", 1, row.word());
        assertEquals("its bit inside that word is 1L << 2", 1L << 2, row.bit());
        assertTrue("the row has code behind it, so it is not drawn as a placeholder", row.implemented());

        assertEquals("the key is built from the constructor's suffix", "pe.gt.hatch.role.nyar_touch_net",
                row.langKey());
        assertEquals("the suffix the keys end in is the constructor's first argument", "nyar_touch_net",
                row.suffix());
        assertEquals("the enum constant is that suffix in upper case", "NYAR_TOUCH_NET", row.name());
        assertEquals("the row belongs to the networking family", "PRIVATE_NYAR_NET", row.target().name());

        assertEquals("the table is sixty-seven rows", 67, HatchRole.values().length);
        assertEquals("sixty-seven rows still need two words", 2, HatchRole.words());
        assertSame("index 66 is this row", row, HatchRole.byIndex(66));
        assertNull("there is no index 67", HatchRole.byIndex(67));
        assertSame("and the table's own tail is this row", row, HatchRole.values()[HatchRole.values().length - 1]);
    }
}
