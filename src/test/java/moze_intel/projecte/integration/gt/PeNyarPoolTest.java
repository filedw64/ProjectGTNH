package moze_intel.projecte.integration.gt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

import appeng.api.config.Actionable;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEItemStack;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import moze_intel.projecte.integration.ae2.ExactAmounts;

public class PeNyarPoolTest {
    private static final BigInteger BULK = ExactAmounts.MAX.add(BigInteger.valueOf(100));

    @Test
    public void exactAndOrdinaryCountsMergeAndTakeWithoutWrapping() {
        Map<String, BigInteger> counts = new LinkedHashMap<>();
        assertTrue(PeNyarPool.pe$merge(counts, "item", ExactAmounts.MAX));
        assertTrue(PeNyarPool.pe$merge(counts, "item", BigInteger.valueOf(100)));
        assertFalse(PeNyarPool.pe$merge(counts, null, BigInteger.ONE));
        assertEquals(Long.MAX_VALUE, PeNyarPool.pe$take(counts, "item", Long.MAX_VALUE, true));
        assertEquals(BULK, counts.get("item"));
        assertEquals(Long.MAX_VALUE, PeNyarPool.pe$take(counts, "item", Long.MAX_VALUE, false));
        assertEquals(100, PeNyarPool.pe$take(counts, "item", Long.MAX_VALUE, false));
        assertTrue(counts.isEmpty());
    }

    @Test
    public void exactReflowHonorsRetentionAndOnlyDebitsAcceptedStock() {
        final IAEItemStack listed = stack(1), unlisted = stack(1);
        final Map<IAEItemStack, BigInteger> counts = new LinkedHashMap<>();
        counts.put(listed, BULK);
        counts.put(unlisted, BigInteger.TEN);
        final AtomicInteger calls = new AtomicInteger();
        final IMEInventory<IAEItemStack> partial = inventory(offer -> {
            calls.incrementAndGet();
            assertEquals(100, offer.getStackSize());
            return offer.setStackSize(37);
        });
        assertEquals(BigInteger.valueOf(63), PeNyarPool.pe$reflow(counts,
            key -> key == listed ? Long.MAX_VALUE : -1L, partial, null));
        assertEquals(1, calls.get());
        assertEquals(ExactAmounts.MAX.add(BigInteger.valueOf(37)), counts.get(listed));
        assertEquals(BigInteger.TEN, counts.get(unlisted));
    }

    @Test
    public void reflowExtendsAcrossPassesAndRecoversFromRejectedBatch() {
        final IAEItemStack key = stack(1);
        final Map<IAEItemStack, BigInteger> counts = new LinkedHashMap<>();
        counts.put(key, BULK);
        assertEquals(BigInteger.ZERO, PeNyarPool.pe$reflow(counts, ignored -> 0, inventory(offer -> offer), null));
        assertEquals(BULK, counts.get(key));
        assertEquals(ExactAmounts.MAX, PeNyarPool.pe$reflow(counts, ignored -> 0, inventory(offer -> {
            assertEquals(Long.MAX_VALUE, offer.getStackSize());
            return null;
        }), null));
        assertEquals(BigInteger.valueOf(100), counts.get(key));
        assertEquals(BigInteger.valueOf(100), PeNyarPool.pe$reflow(counts, ignored -> 0, inventory(offer -> null), null));
        assertTrue(counts.isEmpty());
    }

    @Test
    public void quantityNbtReadsLegacyAndPreservesTheExactExtension() {
        final NBTTagCompound legacy = new NBTTagCompound();
        legacy.setLong("stackSize", Long.MAX_VALUE);
        assertEquals(ExactAmounts.MAX, PeNyarPool.pe$readCount(legacy));

        final BigInteger huge = BigInteger.ONE.shiftLeft(300).add(BigInteger.TEN);
        final NBTTagList cells = new NBTTagList();
        PeNyarPool.pe$writeEntry(cells, "item", tag -> tag.setByte("Count", (byte) 1), huge);
        final NBTTagCompound cell = cells.getCompoundTagAt(0);
        assertEquals(Long.MAX_VALUE, cell.getLong("stackSize"));
        assertEquals(huge, PeNyarPool.pe$readCount(cell));
        assertEquals(1, cell.getCompoundTag("item").getByte("Count"));
    }

    @Test
    public void stockReplyRoundTripsRowsAndTotalsBeyondTheLegacyWidths() {
        final BigInteger huge = BigInteger.ONE.shiftLeft(300).add(BigInteger.TEN);
        PeNyarStockMessage.Reply sent = new PeNyarStockMessage.Reply();
        sent.pages = 1;
        sent.items = huge;
        sent.mb = BigInteger.ZERO;
        sent.rows = new PeNyarStock.Row[] { new PeNyarStock.Row(1, 0, "", "Material", "", huge) };
        final ByteBuf wire = Unpooled.buffer();
        try {
            sent.toBytes(wire);
            PeNyarStockMessage.Reply received = new PeNyarStockMessage.Reply();
            received.fromBytes(wire.duplicate());
            assertTrue(received.valid);
            assertEquals(huge, received.items);
            assertEquals(huge, received.rows[0].exactAmount);
            assertEquals(Long.MAX_VALUE, received.rows[0].amount);
            assertNull(PeNyarStockMessage.readTotal(Unpooled.wrappedBuffer(new byte[] { 0, 0, 0, 0, 17 })));
        } finally {
            wire.release();
        }
    }

    private static IAEItemStack stack(long initial) {
        final long[] size = { initial };
        return (IAEItemStack) Proxy.newProxyInstance(IAEItemStack.class.getClassLoader(),
            new Class<?>[] { IAEItemStack.class }, (self, method, args) -> {
                switch (method.getName()) {
                    case "copy": return stack(size[0]);
                    case "getStackSize": return size[0];
                    case "setStackSize": size[0] = (Long) args[0]; return self;
                    case "hashCode": return System.identityHashCode(self);
                    case "equals": return self == args[0];
                    default: throw new AssertionError(method);
                }
            });
    }

    @SuppressWarnings("unchecked")
    private static IMEInventory<IAEItemStack> inventory(UnaryOperator<IAEItemStack> inject) {
        return (IMEInventory<IAEItemStack>) Proxy.newProxyInstance(IMEInventory.class.getClassLoader(),
            new Class<?>[] { IMEInventory.class }, (self, method, args) -> {
                assertEquals("injectItems", method.getName());
                assertSame(Actionable.MODULATE, args[1]);
                return inject.apply((IAEItemStack) args[0]);
            });
    }
}
