package moze_intel.projecte.integration.ae2;

import static org.junit.Assert.*;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

/**
 * The two arithmetic steps of a fluid row click: how many containers one batch converts
 * ({@link TerminalFluidTransfer#convertibleCount}) and how the converted stack is split between the cursor and the
 * player's bag ({@link TerminalFluidTransfer#splitConversion}).
 *
 * <p>Neither step can fail loudly. A count that is too high loses containers (the bag cannot take them), one that is
 * too low leaves the network's fluid behind, and a wrong split leaves the wrong number in the player's hand without any
 * error line to read afterwards. So the counts are pinned here as plain numbers, with the same three inputs the click
 * really has: the clicked stack, what the network will pay, and what the bag can still take.</p>
 *
 * <p>Not covered here: whether the network hands out exactly the amount it simulated, and whether the cursor is
 * released correctly, are properties of {@code injectItems}/{@code extractItems} and of the client-server handshake -
 * those need the game.</p>
 */
public class TerminalFluidCountTest {

    /** 1000 L per oxygen container: the numbers of the reported gesture are 8 empty cells and 5000 L in the network. */
    private static final int LITRES = 1000;

    private static ItemStack stack(int size) {
        return new ItemStack(new Item(), size);
    }

    /** 8 empties against 5000 L of oxygen: five convert, three empty cells stay in the player's hand. */
    @Test public void fiveThousandLitresConvertFiveOfEight() {
        int count = TerminalFluidTransfer.convertibleCount(8, 5000L, LITRES, 36L * 64, 64);
        assertEquals(5, count);
        ItemStack original = stack(8);
        ItemStack[] split = TerminalFluidTransfer.splitConversion(original, count, 64, stack(count));
        assertEquals("empty cells left in the hand", 3, split[0].stackSize);
        assertEquals("filled containers handed to the bag", 5, split[1].stackSize);
        // The empty container that stayed behind is still the clicked item, not the one that was filled.
        assertSame(original.getItem(), split[0].getItem());
    }

    /** The whole stack converts, so nothing is pushed into the bag: the result takes the stack's place. */
    @Test public void wholeStackConversionStaysWhereItWas() {
        int count = TerminalFluidTransfer.convertibleCount(8, 8L * LITRES, LITRES, 36L * 64, 64);
        assertEquals(8, count);
        ItemStack[] split = TerminalFluidTransfer.splitConversion(stack(8), count, 64, stack(count));
        assertEquals(8, split[0].stackSize);
        assertEquals("nothing left for the bag", 0, split[1].stackSize);
    }

    /** A result that stacks to less than the source did spills the rest into the bag instead of overwriting the slot. */
    @Test public void resultWithASmallerStackSizeSpillsIntoTheBag() {
        ItemStack[] split = TerminalFluidTransfer.splitConversion(stack(8), 8, 1, stack(8));
        assertEquals(1, split[0].stackSize);
        assertEquals(7, split[1].stackSize);
    }

    /** One billion containers against one billion litres each stays exact: the product does not fit an int. */
    @Test public void billionContainerStackIsCountedWithoutOverflow() {
        int billion = 1000000000;
        long litres = (long) billion * LITRES;
        long room = 36L * billion;
        assertEquals(billion, TerminalFluidTransfer.convertibleCount(billion, litres, LITRES, room, billion));
        // Two litres short of the last container: the last one is not converted, and nothing overflows on the way.
        assertEquals(billion - 1, TerminalFluidTransfer.convertibleCount(billion, litres - LITRES, LITRES, room, billion));
        assertEquals(0, TerminalFluidTransfer.convertibleCount(billion, 0L, LITRES, room, billion));
    }

    /** The source slot's own room counts only when the whole stack converts; otherwise the remainder keeps it. */
    @Test public void sourceLimitOnlyCountsForAWholeStackConversion() {
        // Bag full, but the stack still converts because the result can take its own place.
        assertEquals(8, TerminalFluidTransfer.convertibleCount(8, 8L * LITRES, LITRES, 0L, 64));
        // Bag full and the source cannot hold the whole result either: cut to the bag room, which is nothing.
        assertEquals(0, TerminalFluidTransfer.convertibleCount(8, 8L * LITRES, LITRES, 0L, 4));
    }

    /**
     * Room in the bag cuts the count only when the whole result does not fit either way. A whole stack conversion that
     * also fits on the cursor needs no bag room at all - that is the gesture where the converted stack stays in hand.
     */
    @Test public void bagRoomCutsTheCountOnlyWithoutRoomOnTheCursor() {
        assertEquals(3, TerminalFluidTransfer.convertibleCount(8, 8L * LITRES, LITRES, 3L, 1));
        assertEquals(8, TerminalFluidTransfer.convertibleCount(8, 8L * LITRES, LITRES, 0L, 8));
    }

    /** Nothing is converted from a network that cannot pay for a single container, and no count goes negative. */
    @Test public void fluidBelowOneContainerConvertsNothing() {
        assertEquals(0, TerminalFluidTransfer.convertibleCount(8, LITRES - 1, LITRES, 36L * 64, 64));
        assertEquals(0, TerminalFluidTransfer.convertibleCount(8, -5L, LITRES, 36L * 64, 64));
    }

    /** Whatever the count is, the fluid it asks for is never more than the network has, and never more than the stack. */
    @Test public void countNeverExceedsTheFluidOrTheStack() {
        int[] stacks = {1, 2, 8, 64, 1000, 1000000000};
        long[] fluids = {0L, 1L, 999L, 1000L, 5000L, 8000L, 123456789L, 1000000000000L};
        long[] rooms = {0L, 3L, 64L, 36L * 64, 36L * 1000000000L};
        for (int held : stacks) for (long available : fluids) for (long room : rooms) {
            int count = TerminalFluidTransfer.convertibleCount(held, available, LITRES, room, 64);
            String where = "held=" + held + " available=" + available + " room=" + room;
            assertTrue(where, count >= 0);
            assertTrue(where, count <= held);
            assertTrue(where, (long) count * LITRES <= Math.max(0L, available));
            assertTrue(where, count == held || count <= room);
        }
    }
}
