package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public class PeNyarStockTest {
    @Test public void sortedPagesIncludeEveryVariantAndFinalPartialPage() {
        List<PeNyarStock.Row> rows = new ArrayList<>();
        for (int i = 15; i >= 0; i--) rows.add(new PeNyarStock.Row(i / 2, 0, "v" + i, "same", "", 10L + i));
        PeNyarStock stock = new PeNyarStock(false, rows);
        assertEquals(3, stock.pages());
        for (int index = 0; index < 16; index++) {
            PeNyarStock.Row row = stock.page(index / 7)[index % 7];
            assertEquals(index / 2, row.id);
            assertEquals(10L + index, row.amount);
        }
        assertEquals(2, stock.page(2).length);
        assertEquals(1, new PeNyarStock(true, new ArrayList<>()).pages());
    }

    @Test public void fullPageRoundTripBoundsLabelsAndPreservesTotalsAboveLong() {
        PeNyarStockMessage.Reply source = new PeNyarStockMessage.Reply();
        source.session = 99L; source.window = 4; source.frequency = 7000; source.sequence = 2;
        source.page = 2; source.pages = 3; source.fluids = true;
        source.members = 5; source.hasAnchor = true; source.dim = -1; source.x = -9999; source.y = 25; source.z = 71;
        source.reflow = true;
        source.items = BigInteger.valueOf(Long.MAX_VALUE).multiply(BigInteger.valueOf(Integer.MAX_VALUE));
        source.mb = BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE);
        source.rows = new PeNyarStock.Row[PeNyarStock.ROWS];
        StringBuilder giant = new StringBuilder();
        for (int i = 0; i < 1000; i++) giant.append('水');
        for (int i = 0; i < source.rows.length; i++) source.rows[i] = new PeNyarStock.Row(i, 2,
            "0123456789abcdef", giant.toString(), "fluid.water", Long.MAX_VALUE);
        ByteBuf wire = Unpooled.buffer(); source.toBytes(wire);
        assertTrue(wire.readableBytes() < 3200);
        PeNyarStockMessage.Reply seen = new PeNyarStockMessage.Reply(); seen.fromBytes(wire);
        assertTrue(seen.valid); assertTrue(seen.reflow); assertTrue(seen.hasAnchor); assertTrue(seen.fluids);
        assertEquals(99L, seen.session); assertEquals(4, seen.window); assertEquals(7000, seen.frequency);
        assertEquals(2, seen.sequence); assertEquals(2, seen.page); assertEquals(3, seen.pages); assertEquals(5, seen.members);
        assertEquals(-1, seen.dim); assertEquals(-9999, seen.x); assertEquals(25, seen.y); assertEquals(71, seen.z);
        assertEquals("fluid.water", seen.rows[6].translationKey);
        assertEquals(source.items, seen.items); assertEquals(source.mb, seen.mb);
        assertEquals(7, seen.rows.length); assertEquals(96, seen.rows[6].name.length());
        assertEquals(6, seen.rows[6].id); assertEquals(2, seen.rows[6].damage);
        assertEquals("01234567", seen.rows[6].variant); assertEquals(Long.MAX_VALUE, seen.rows[6].amount);
    }

    @Test public void stockRequestRequiresExactLengthAndLegalOperationKindFrequencyAndSequence() {
        ByteBuf wire = Unpooled.buffer();
        wire.writeInt(1).writeLong(3L).writeInt(5000).writeInt(11).writeInt(64).writeInt(-13)
            .writeInt(1).writeByte(PeNyarStockMessage.REFLOW).writeBoolean(true).writeInt(0);
        assertRequestValid(wire, true);
        assertRequestValid(wire.slice(0, wire.readableBytes() - 1), false);
        wire.setByte(33, 2); assertRequestValid(wire, false); wire.setByte(33, 1);
        wire.setByte(32, 3); assertRequestValid(wire, false); wire.setByte(32, 2);
        wire.setInt(34, -1); assertRequestValid(wire, false); wire.setInt(34, 0);
        wire.setInt(28, 0); assertRequestValid(wire, false); wire.setInt(28, 1);
        wire.setInt(12, 0); assertRequestValid(wire, false); wire.setInt(12, 32768); assertRequestValid(wire, false);
        wire.setInt(12, 1); wire.setLong(4, 0L); assertRequestValid(wire, false);
    }

    private static void assertRequestValid(ByteBuf wire, boolean expected) {
        PeNyarStockMessage msg = new PeNyarStockMessage(); msg.fromBytes(wire.duplicate()); assertEquals(expected, msg.valid);
    }

    @Test public void emptyPoolAndNoAnchorRoundTripAndMalformedRepliesAreDropped() {
        PeNyarStockMessage.Reply empty = new PeNyarStockMessage.Reply();
        empty.pages = 1; empty.rows = new PeNyarStock.Row[0]; empty.reflow = true;
        empty.items = empty.mb = BigInteger.ZERO;
        ByteBuf wire = Unpooled.buffer(); empty.toBytes(wire);
        PeNyarStockMessage.Reply seen = new PeNyarStockMessage.Reply(); seen.fromBytes(wire.duplicate());
        assertTrue(seen.valid); assertFalse(seen.hasAnchor); assertEquals(0, seen.rows.length);
        assertTrue(seen.reflow); assertEquals(BigInteger.ZERO, seen.mb);
        for (int n = 0; n < wire.readableBytes(); n++) {
            seen = new PeNyarStockMessage.Reply(); seen.fromBytes(wire.slice(0, n)); assertFalse(seen.valid);
        }
        wire.setByte(wire.writerIndex() - 1, 255);
        seen = new PeNyarStockMessage.Reply(); seen.fromBytes(wire); assertFalse(seen.valid);
    }
}
