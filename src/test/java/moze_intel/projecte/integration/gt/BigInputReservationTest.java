package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;
import java.math.BigInteger;
import java.util.Arrays;
import org.junit.Test;

public class BigInputReservationTest {
    private static final class Stock implements PeInputReservation.Resource {
        long available = 10, held;
        boolean fail, throwRollback;
        int rollbacks, commits;
        public boolean reserve(BigInteger count) {
            held = Math.min(count.longValueExact(), available); available -= held;
            return !fail && held == count.longValueExact();
        }
        public void rollback() {
            available += held; held = 0; rollbacks++;
            if (throwRollback) throw new IllegalStateException("rollback");
        }
        public void commit() { held = 0; commits++; }
    }
    @Test public void laterExtractionFailureReturnsEarlierAndPartialMaterials() {
        Stock first = new Stock(), second = new Stock(); second.fail = true;
        PeInputReservation tx = new PeInputReservation(Arrays.asList(first, second));
        assertFalse(tx.reserve(new BigInteger[] {BigInteger.TEN, BigInteger.valueOf(7)}));
        assertEquals(10, first.available); assertEquals(10, second.available);
        assertEquals(0, first.commits); assertEquals(0, second.commits);
    }
    @Test public void rollbackContinuesAfterOneParticipantThrows() {
        Stock first = new Stock(), second = new Stock(); second.throwRollback = true;
        PeInputReservation tx = new PeInputReservation(Arrays.asList(first, second));
        assertTrue(tx.reserve(new BigInteger[] {BigInteger.TEN, BigInteger.TEN}));
        try { tx.rollback(); fail("Expected failure"); } catch (IllegalStateException expected) {}
        assertEquals(10, first.available); assertEquals(10, second.available);
        assertEquals(1, first.rollbacks);
    }
    @Test public void successfulReservationCommitsWithoutReturningMaterial() {
        Stock stock = new Stock(); PeInputReservation tx = new PeInputReservation(Arrays.asList(stock));
        assertTrue(tx.reserve(new BigInteger[] {BigInteger.valueOf(6)})); tx.commit();
        assertEquals(4, stock.available); assertEquals(1, stock.commits); assertEquals(0, stock.rollbacks);
    }
}
