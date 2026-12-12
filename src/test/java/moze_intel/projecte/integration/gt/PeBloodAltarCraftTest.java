package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;

import net.minecraft.inventory.InventoryCrafting;

import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;

import org.junit.Test;

/**
 * The emulated altar craft, pinned on the three answers the acceptance rests on: what one whole stack costs, whether the
 * tank covers it, and what the player is told when it does not.
 *
 * <p><b>Why these and not the craft itself.</b> A real craft needs a live altar, a bound block and an ME output, so the
 * mechanical half is asserted through the pure arithmetic it is built from: {@code PeBloodMagicLink#pe$costOf} is
 * {@code liquidRequired * stackSize} done in a {@code long} (the product of two ints overflows for a 64-item stack of an
 * expensive recipe, and a wrapped cost would either under-charge or refuse a tank that is actually full), and
 * {@code pe$affordable} is the all-or-nothing decision that keeps a pass from consuming half a slot. The surfaces below
 * are the removal itself: the passive grid withdrawal and the altar-slot driver must not come back.</p>
 */
public class PeBloodAltarCraftTest {

    private static final String LINK_NAME = "moze_intel.projecte.integration.gt.PeBloodMagicLink";
    private static final String PORT_NAME = "moze_intel.projecte.integration.gt.MTEHatchBloodPatternPort";

    /** The two bridge classes, loaded without running their static initialisers (see PeBloodMagicBindingTest). */
    private static Class<?> type(String name) {
        try {
            return Class.forName(name, false, PeBloodAltarCraftTest.class.getClassLoader());
        } catch (Throwable t) {
            throw new AssertionError("cannot load " + name + ": " + t, t);
        }
    }

    /**
     * The cost of a whole stack is computed in {@code long}: 64 items of a {@code liquidRequired} of
     * {@code Integer.MAX_VALUE} is 2^6 * (2^31 - 1), which an {@code int} cannot hold.
     */
    @Test
    public void theCostOfAWholeStackIsComputedInLongs() {
        assertEquals(1000L, PeBloodMagicLink.pe$costOf(1000, 1));
        assertEquals(64000L, PeBloodMagicLink.pe$costOf(1000, 64));
        assertEquals(137438953408L, PeBloodMagicLink.pe$costOf(Integer.MAX_VALUE, 64));
        // 没有代价/没有件数都是 0:不花任何 LP 也不会因为负数把罐子涨上去。
        assertEquals(0L, PeBloodMagicLink.pe$costOf(0, 64));
        assertEquals(0L, PeBloodMagicLink.pe$costOf(1000, 0));
        assertEquals(0L, PeBloodMagicLink.pe$costOf(-5, 1));
    }

    /** All or nothing: an exact fit is affordable, one mB short is not, and an empty tank can still pay nothing. */
    @Test
    public void theAffordabilityDecisionIsAllOrNothing() {
        assertTrue(PeBloodMagicLink.pe$affordable(1000L, 1000));
        assertFalse(PeBloodMagicLink.pe$affordable(1001L, 1000));
        assertTrue(PeBloodMagicLink.pe$affordable(0L, 0));
        // 代价超过 int 上界时比较仍在 long 上做,不会因为罐里是 int 而被"折回"成够用。
        assertFalse(PeBloodMagicLink.pe$affordable(137438953408L, Integer.MAX_VALUE));
    }

    /** The one line a player reads when the altar cannot pay: the exact cost and the exact amount in the tank. */
    @Test
    public void theShortfallLineNamesTheCostAndWhatTheAltarHas() {
        assertEquals("blocked: needs 6400 lp, have 1200", PeBloodMagicLink.pe$shortfall(6400L, 1200));
        assertEquals("blocked: needs 0 lp, have 0", PeBloodMagicLink.pe$shortfall(0L, 0));
        // long 代价原样打印,不溢出也不截断。
        assertEquals("blocked: needs 137438953408 lp, have 2147483647",
            PeBloodMagicLink.pe$shortfall(137438953408L, Integer.MAX_VALUE));
    }

    /**
     * <b>The removal, pinned.</b> The celestial row used to withdraw its input from the grid and drive the altar slot; the
     * red matter row drove the same slot from its 64 real slots. Both are one emulated craft now, so neither the
     * withdrawal nor the slot driver may come back - a returning method here means a second input source came with it.
     */
    @Test
    public void thePassiveWithdrawalAndTheAltarDriverAreGone() {
        final Class<?> link = type(LINK_NAME);
        final String[] removed = { "pe$withdrawOne", "pe$returnToGrid", "pe$nextPatternInput", "pe$nextPortInput",
            "pe$nextInput", "pe$startCycle", "pe$harvest", "pe$release", "pe$resultOf", "pe$oneOf" };
        for (final String name : removed) {
            for (final Method method : link.getDeclaredMethods()) {
                assertFalse(name + " must stay removed from PeBloodMagicLink", name.equals(method.getName()));
            }
        }
        // 留下的那一份:整栈结算的入口,由样板仓室在 pushPattern 里调。
        try {
            link.getDeclaredMethod("pe$craft", MTEHatchProjectEBase.class, ICraftingPatternDetails.class,
                InventoryCrafting.class);
        } catch (NoSuchMethodException missing) {
            throw new AssertionError("PeBloodMagicLink.pe$craft(MTEHatchProjectEBase, ICraftingPatternDetails, "
                + "InventoryCrafting) must exist", missing);
        }
        // 样板仓室就是 AE2 的提供者,产物按 pushPattern 交出去。
        assertTrue("role 42's port must stay an ICraftingProvider", ICraftingProvider.class.isAssignableFrom(
            type(PORT_NAME)));
    }
}
