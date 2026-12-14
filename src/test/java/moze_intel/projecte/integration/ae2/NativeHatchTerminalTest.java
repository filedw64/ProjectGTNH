package moze_intel.projecte.integration.ae2;

import static org.junit.Assert.*;

import java.lang.reflect.Proxy;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import org.junit.Test;

public class NativeHatchTerminalTest {
    private static final class Fixture {
        final Item item = new Item();
        final InventoryPlayer inventory = new InventoryPlayer(null);
        final InventoryBasic view = new InventoryBasic("patterns", false, 9);
        long revision = 4;
        final ChamberPatternHost host = (ChamberPatternHost) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{ChamberPatternHost.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("pe$replaceTerminalPattern")) throw new AssertionError(method);
                    int slot = (Integer) args[1];
                    if ((Long) args[0] != revision || !ItemStack.areItemStacksEqual(view.getStackInSlot(slot), (ItemStack) args[2])) return false;
                    view.setInventorySlotContents(slot, (ItemStack) args[3]);
                    revision++;
                    return true;
                });

        void click(long token, ItemStack expected) {
            NativeHatchTerminal.pickup(host, inventory, token, 0, expected, view);
        }
    }

    @Test public void stackInsertionCommitsOneAndStaleReplayPreservesCursor() {
        Fixture f = new Fixture();
        ItemStack held = new ItemStack(f.item, 5);
        f.inventory.setItemStack(held);
        f.click(3, null);
        assertSame(held, f.inventory.getItemStack());
        assertEquals(5, held.stackSize);
        assertNull(f.view.getStackInSlot(0));
        f.click(4, null);
        assertEquals(1, f.view.getStackInSlot(0).stackSize);
        assertEquals(4, held.stackSize);
        assertEquals(5, f.revision);
        f.click(4, null);
        assertEquals(4, held.stackSize);
        assertEquals(5, f.revision);
    }

    @Test public void staleExtractionAndFailedExchangeKeepBothInventories() {
        Fixture f = new Fixture();
        ItemStack stored = new ItemStack(f.item, 1, 0);
        ItemStack stale = new ItemStack(f.item, 1, 1);
        f.view.setInventorySlotContents(0, stored);
        f.click(4, stale);
        assertNull(f.inventory.getItemStack());
        assertSame(stored, f.view.getStackInSlot(0));
        ItemStack held = new ItemStack(new Item(), 2);
        f.inventory.setItemStack(held);
        f.click(4, stored.copy());
        assertSame(stored, f.view.getStackInSlot(0));
        assertSame(held, f.inventory.getItemStack());
        assertEquals(2, held.stackSize);
        held.stackSize = 1;
        f.click(4, stored.copy());
        assertTrue(ItemStack.areItemStacksEqual(stored, f.inventory.getItemStack()));
        assertTrue(ItemStack.areItemStacksEqual(held, f.view.getStackInSlot(0)));
        f.inventory.setItemStack(null);
        f.click(5, held.copy());
        assertNull(f.view.getStackInSlot(0));
        assertTrue(ItemStack.areItemStacksEqual(held, f.inventory.getItemStack()));
    }

    @Test public void newGenerationReplacesIdentityAndItsSnapshotPreservesSparseSlots() {
        Fixture f = new Fixture();
        appeng.api.networking.IGridNode node = (appeng.api.networking.IGridNode) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{appeng.api.networking.IGridNode.class},
                (proxy, method, args) -> { if (method.getName().equals("isActive")) return true; throw new AssertionError(method); });
        ItemStack pattern = new ItemStack(f.item, 3);
        pattern.setTagCompound(new net.minecraft.nbt.NBTTagCompound());
        pattern.getTagCompound().setInteger("version", 1);
        f.view.setInventorySlotContents(8, pattern);
        NativeHatchTerminal.Entry record = new NativeHatchTerminal.Entry(node, null, f.view, 4, 1, 9);
        assertEquals(9, record.items.tagCount());
        assertTrue(record.items.getCompoundTagAt(7).hasNoTags());
        pattern.stackSize = 1;
        pattern.getTagCompound().setInteger("version", 2);
        assertEquals(3, record.expected(8).stackSize);
        assertEquals(1, record.expected(8).getTagCompound().getInteger("version"));
        assertFalse(record.matches(node, null, f.view, 5, 1, 9));
        assertFalse(record.matches(node, null, f.view, 4, 2, 9));
        assertFalse(record.matches(node, null, null, 4, 1, 9));
        assertNotEquals(record.id, new NativeHatchTerminal.Entry(node, null, f.view, 5, 1, 9).id);
    }

    @Test public void recordIdsAreDisjointFromTheEntireNativeIntRange() {
        assertFalse(NativeHatchTerminal.isHatchId(Integer.MIN_VALUE));
        assertFalse(NativeHatchTerminal.isHatchId(Integer.MAX_VALUE));
        assertTrue(NativeHatchTerminal.isHatchId(Integer.MAX_VALUE + 1L));
    }
}
