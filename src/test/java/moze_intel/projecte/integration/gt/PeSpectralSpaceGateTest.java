package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

/** The trimming arithmetic, driven with plain numbers and plain stacks: no machine, no registry. */
public class PeSpectralSpaceGateTest {

    @Test public void clampsToTheRoomThatIsLeft() {
        final List<PeSpectralSpaceGate.Row> rows = rows(800, 400);
        assertEquals(500, PeSpectralSpaceGate.shrink(rows, 500));
        assertEquals(500, rows.get(0).keep);
    }

    @Test public void leavesABatchThatFitsAlone() {
        final List<PeSpectralSpaceGate.Row> rows = rows(800, 400);
        assertEquals(800, PeSpectralSpaceGate.shrink(rows, 800));
        assertEquals(800, rows.get(0).keep);
    }

    @Test public void unreadableRoomClampsNothing() {
        final List<PeSpectralSpaceGate.Row> rows = rows(800, 400);
        assertEquals(800, PeSpectralSpaceGate.shrink(rows, PeSpectralSpaceGate.UNKNOWN));
        assertEquals(800, rows.get(0).keep);
    }

    @Test public void neverBelowTheUnamplifiedAmount() {
        // The floors need 400 of a 100 room: the un-amplified batch does not fit either, which is GregTech's own
        // overflow and not something this gate may improve on by deleting product.
        final List<PeSpectralSpaceGate.Row> rows = rows(500, 400);
        assertEquals(400, PeSpectralSpaceGate.shrink(rows, 100));
        assertEquals(400, rows.get(0).keep);
    }

    @Test public void theLastRowGivesUpItsExcessFirst() {
        final List<PeSpectralSpaceGate.Row> rows = rows(10, 10, 30, 10);
        assertEquals(25, PeSpectralSpaceGate.shrink(rows, 25));
        assertEquals(10, rows.get(0).keep);
        assertEquals(15, rows.get(1).keep);
    }

    @Test public void oneUnitSurvivesEvenWithAZeroFloor() {
        final List<PeSpectralSpaceGate.Row> rows = rows(5, 0);
        assertEquals(1, PeSpectralSpaceGate.shrink(rows, 0));
        assertEquals(1, rows.get(0).keep);
    }

    @Test public void itemRowsAreTrimmedAgainstTheirOwnOriginalAmount() {
        final Item item = new Item();
        final ItemStack[] original = new ItemStack[] { new ItemStack(item, 4), new ItemStack(item, 4, 4) };
        final ItemStack[] amplified = new ItemStack[] { new ItemStack(item, 8), new ItemStack(item, 4, 4) };
        // Two identities, 12 units amplified, 10 units of room: the second row is already at its floor, so the first
        // row gives up the two units of bonus instead of the recipe's own product.
        assertEquals(10, PeSpectralSpaceGate.clampItems(10, amplified, original));
        assertEquals(6, amplified[0].stackSize);
        assertEquals(4, amplified[1].stackSize);
        assertEquals(4, original[0].stackSize);
        assertEquals(4, original[1].stackSize);
    }

    @Test public void itemRowsKeepTheOriginalWhenNothingFits() {
        final Item item = new Item();
        final ItemStack[] original = new ItemStack[] { new ItemStack(item, 4), new ItemStack(item, 12, 4) };
        final ItemStack[] amplified = new ItemStack[] { new ItemStack(item, 8), new ItemStack(item, 12, 4) };
        assertEquals(16, PeSpectralSpaceGate.clampItems(0, amplified, original));
        assertEquals(4, amplified[0].stackSize);
        assertEquals(12, amplified[1].stackSize);
    }

    private static List<PeSpectralSpaceGate.Row> rows(long... pairs) {
        final List<PeSpectralSpaceGate.Row> rows = new ArrayList<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            rows.add(new PeSpectralSpaceGate.Row(pairs[i], pairs[i + 1]));
        }
        return rows;
    }
}
