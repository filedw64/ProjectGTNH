package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class PeStockingDropTest {

    @Test
    public void reachesFinalCellOfBothStockingTiers() {
        assertEquals(63, PeStockingDropTarget.absolute(3, 15, 64, 16));
        assertEquals(255, PeStockingDropTarget.absolute(15, 15, 256, 16));
        assertEquals(-1, PeStockingDropTarget.absolute(16, 0, 256, 16));
        assertEquals(-1, PeStockingDropTarget.absolute(15, 16, 256, 16));
        assertEquals(-1, PeStockingDropTarget.absolute(3, 15, 63, 16));
        assertEquals(-1, PeStockingDropTarget.absolute(Integer.MAX_VALUE, 0, 256, 16));
    }

    @Test
    public void everyAssemblyTankSitsBelowTheItems() {
        for (int tank = 0; tank < 18; tank++) {
            final int expected = tank < 9 ? 40 : 58;
            assertEquals(expected, PeStockingDropTarget.tankOffset(tank, 18, 18, 9, 4));
        }
    }

    @Test
    public void zeroCountGhostSampleKeepsIdentityAndDoesNotChangeOriginal() {
        final ItemStack dragged = new ItemStack(new Item(), 0, 19);
        dragged.stackTagCompound = new NBTTagCompound();
        dragged.stackTagCompound.setLong("mFluidDisplayAmount", 0);
        final ItemStack sample = PeStockingDropMessage.copySample(dragged);
        assertEquals(0, dragged.stackSize);
        assertEquals(1, sample.stackSize);
        assertSame(dragged.getItem(), sample.getItem());
        assertEquals(19, sample.getItemDamage());
        assertNotSame(dragged.stackTagCompound, sample.stackTagCompound);
        assertEquals(dragged.stackTagCompound, sample.stackTagCompound);
    }

    @Test
    public void pagePacketRetainsViewBindingAcrossWire() {
        final ByteBuf bytes = Unpooled.buffer();
        final ByteBuf echoed = Unpooled.buffer();
        try {
            final int view = 0x80012345;
            new PEGTHatchNetwork.PageMessage(72, view, PEGTHatchNetwork.PE_STOCK_FLUID_CLICK, 15, "set").toBytes(bytes);
            final PEGTHatchNetwork.PageMessage decoded = new PEGTHatchNetwork.PageMessage();
            decoded.fromBytes(bytes);
            assertFalse(bytes.isReadable());
            decoded.toBytes(echoed);
            assertEquals(72, echoed.readInt());
            assertEquals(view, echoed.readInt());
            assertEquals(PEGTHatchNetwork.PE_STOCK_FLUID_CLICK, echoed.readByte());
            assertEquals(15, echoed.readInt());
        } finally {
            bytes.release();
            echoed.release();
        }
    }

    @Test
    public void panelWireRetainsServerMultiplierAndIsolation() {
        final PEGTHatchNetwork.OpenMessage original = new PEGTHatchNetwork.OpenMessage(
            0, 0, 0, null, null, null, 0, 0, 0L, 0L, 0, 0, false, 0, null,
            0, 0, false, 0, 0, 0, 0, 0, 0, 0, 0);
        assertEquals(1500, original.atomMultiplier);
        original.atomMultiplier = 1125;
        original.inputIsolated = true;
        final ByteBuf bytes = Unpooled.buffer();
        try {
            original.toBytes(bytes);
            final PEGTHatchNetwork.OpenMessage decoded = new PEGTHatchNetwork.OpenMessage();
            decoded.fromBytes(bytes);
            assertEquals(1125, decoded.atomMultiplier);
            assertTrue(decoded.inputIsolated);
            assertFalse(bytes.isReadable());
        } finally {
            bytes.release();
        }
    }
}
