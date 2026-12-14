package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

public class PeHoloStorageTest {

    @Test
    public void displayMergesIdenticalItemsWithoutChangingSourceStacks() {
        final Item item = new Item();
        final ItemStack first = new ItemStack(item, 6, 0);
        final ItemStack second = new ItemStack(item, 7, 0);
        final ItemStack variant = new ItemStack(item, 4, 1);
        final PeBatchOutputs contents = new PeBatchOutputs();
        contents.add(new ItemStack[] { first, second, variant }, null);
        final List<Integer> counts = new ArrayList<>();
        contents.pe$forEachItem((stack, amount) -> {
            counts.add(amount);
            stack.stackSize = 0;
        });
        assertEquals(Arrays.asList(13, 4), counts);
        assertEquals(6, first.stackSize);
        final List<Integer> sizes = new ArrayList<>();
        contents.pe$forEachItem((stack, amount) -> sizes.add(stack.stackSize));
        assertEquals(Arrays.asList(1, 1), sizes);
    }

    @Test
    public void largeLedgerCountsClampOnlyAtTheDisplayBoundary() {
        final BigInteger over = BigInteger.valueOf(Integer.MAX_VALUE).add(BigInteger.TEN);
        final ItemStack item = new ItemStack(new Item(), 1);
        final PeBatchOutputs contents = new PeBatchOutputs();
        contents.add(item, over);
        final PeBatchOutputs display = new PeBatchOutputs();
        contents.pe$copyChannelTo(display, true);
        final List<Integer> amounts = new ArrayList<>();
        display.pe$forEachItem((stack, amount) -> amounts.add(amount));
        assertEquals(Collections.singletonList(Integer.MAX_VALUE), amounts);
        assertEquals(over, display.itemAmount());
        assertEquals(over, contents.itemAmount());
    }
}
