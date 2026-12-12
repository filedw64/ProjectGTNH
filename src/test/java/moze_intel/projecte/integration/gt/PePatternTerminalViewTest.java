package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class PePatternTerminalViewTest {
    private static final Item PATTERN = new Item();

    private static final class View extends PePatternTerminalRows {
        final ItemStack[] inventory;
        final int capacity;
        boolean enabled = true;
        int writes;

        View(int capacity) { this.capacity = capacity; inventory = new ItemStack[capacity + 1]; }
        @Override public int getSizeInventory() {
            int count = 0, last = -1;
            for (int i = 0; i < capacity; i++) if (inventory[i] != null) { count++; last = i; }
            return enabled ? COLUMNS * rows(last, count, capacity) : 0;
        }
        @Override ItemStack read(int index) { return inventory[index]; }
        @Override void write(int index, ItemStack stack) { inventory[index] = stack; writes++; }
        @Override boolean accepts(ItemStack stack) { return stack.getItem() == PATTERN && stack.stackSize > 0; }
        @Override public String getInventoryName() { return "test"; }
        @Override public void markDirty() {}
    }

    @Test public void bothTiersGrowExactlyWhenFullAndNeverReachCircuit() {
        for (int capacity : new int[] {576, 1152}) {
            View view = new View(capacity);
            ItemStack pattern = new ItemStack(PATTERN);
            view.inventory[capacity] = pattern;
            for (int i = 0; i < capacity; i++) {
                assertEquals(Math.min(capacity, (i / 9 + 1) * 9), view.getSizeInventory());
                assertTrue(view.replaceIfUnchanged(i, null, pattern));
            }
            assertEquals(capacity, view.getSizeInventory());
            assertNull(view.getStackInSlot(capacity));
            assertNull(view.decrStackSize(capacity, 1));
            assertSame(pattern, view.inventory[capacity]);
        }
    }

    @Test public void sparseSaveKeepsLateSlotAndClosesTrailingRowsAfterRemoval() {
        View view = new View(576);
        view.inventory[8] = new ItemStack(PATTERN);
        assertEquals(9, view.getSizeInventory());
        view.inventory[108] = new ItemStack(PATTERN);
        assertEquals(117, view.getSizeInventory());
        assertSame(view.inventory[108], view.getStackInSlotOnClosing(108));
        assertEquals(9, view.getSizeInventory());
        assertNotNull(view.inventory[8]);
    }

    @Test public void staleDisabledAndOversizedWritesPreserveStock() {
        View view = new View(576);
        ItemStack held = new ItemStack(PATTERN);
        assertTrue(view.replaceIfUnchanged(0, null, held));
        assertNotSame(held, view.inventory[0]);
        assertFalse(view.replaceIfUnchanged(0, null, held));
        ItemStack stale = held.copy(); stale.setTagCompound(new NBTTagCompound());
        assertFalse(view.replaceIfUnchanged(0, stale, null));
        assertFalse(view.replaceIfUnchanged(0, held, new ItemStack(PATTERN, 2)));
        assertFalse(view.replaceIfUnchanged(1, null, new ItemStack(new Item())));
        view.enabled = false;
        assertNull(view.getStackInSlot(0));
        assertFalse(view.replaceIfUnchanged(0, null, held));
        assertNull(view.decrStackSize(0, 1));
        assertEquals(1, view.writes);
        assertNotNull(view.inventory[0]);
    }

    @Test public void partialAndFullRemovalOfLegacyStackConservesCount() {
        View view = new View(576);
        view.inventory[0] = new ItemStack(PATTERN, 7);
        assertNull(view.decrStackSize(0, 0));
        assertEquals(3, view.decrStackSize(0, 3).stackSize);
        assertEquals(4, view.inventory[0].stackSize);
        assertEquals(4, view.decrStackSize(0, 99).stackSize);
        assertNull(view.inventory[0]);
        assertNull(view.decrStackSize(0, 1));
        assertEquals(2, view.writes);
    }
}
