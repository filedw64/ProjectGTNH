package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

public class PeHatchFluidClickTest {

    private final Item empty = new Item();
    private final Item full = new Item();

    private PeHatchFluidClick.Placement place(int held, int count, ItemStack[] inventory, ItemStack tail) {
        return PeHatchFluidClick.place(new ItemStack(empty, held), inventory, Integer.MAX_VALUE, count,
            new ItemStack(full), tail);
    }

    @Test
    public void completeBatchGoesToCursorIncludingWithFullInventory() {
        PeHatchFluidClick.Placement p = place(5, 5, new ItemStack[0], null);
        assertSame(full, p.cursor.getItem());
        assertEquals(5, p.cursor.stackSize);
        assertEquals(5, p.count);
    }

    @Test
    public void partialBatchKeepsThreeInputsAndMergesOnlyEqualTags() {
        ItemStack tagged = new ItemStack(full);
        tagged.stackTagCompound = new NBTTagCompound();
        tagged.stackTagCompound.setInteger("variant", 3);
        ItemStack[] inventory = { tagged, new ItemStack(full, 2), null };
        PeHatchFluidClick.Placement p = place(8, 5, inventory, null);
        assertSame(empty, p.cursor.getItem());
        assertEquals(3, p.cursor.stackSize);
        assertSame(tagged, p.slots[0]);
        assertEquals(7, p.slots[1].stackSize);
        assertEquals(2, inventory[1].stackSize);
        assertNull(p.slots[2]);
    }

    @Test
    public void partialBatchWithoutDestinationLeavesEverythingUntouched() {
        assertNull(place(8, 5, new ItemStack[0], null));
    }

    @Test
    public void nonStackableOutputBoundsWorkByInventorySpace() {
        full.setMaxStackSize(1);
        PeHatchFluidClick.Placement p = place(1_000_000_000, 1_000_000_000, new ItemStack[3], null);
        assertEquals(3, p.count);
        assertEquals(999_999_997, p.cursor.stackSize);
        for (ItemStack stack : p.slots) assertEquals(1, stack.stackSize);
    }

    @Test
    public void fractionalLastContainerKeepsItsOwnNbtOnCursor() {
        ItemStack tail = new ItemStack(full);
        tail.stackTagCompound = new NBTTagCompound();
        tail.stackTagCompound.setInteger("amount", 144);
        PeHatchFluidClick.Placement p = place(6, 5, new ItemStack[1], tail);
        assertSame(tail, p.cursor);
        assertTrue(p.usedTail);
        assertEquals(5, p.slots[0].stackSize);
    }

    @Test
    public void noRoomForFractionalProductCanStillPlaceFullProducts() {
        PeHatchFluidClick.Placement p = place(8, 5, new ItemStack[1], new ItemStack(new Item()));
        assertFalse(p.usedTail);
        assertEquals(3, p.cursor.stackSize);
        assertEquals(5, p.slots[0].stackSize);
    }

    @Test
    public void rightClickMovesJustOneOfSeveralInputs() {
        PeHatchFluidClick.Placement p = place(5, 1, new ItemStack[1], null);
        assertEquals(4, p.cursor.stackSize);
        assertEquals(1, p.slots[0].stackSize);
    }
}
