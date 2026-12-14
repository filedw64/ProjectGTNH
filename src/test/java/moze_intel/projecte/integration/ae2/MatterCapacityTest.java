package moze_intel.projecte.integration.ae2;

import static org.junit.Assert.*;
import java.math.BigInteger;
import java.util.Random;
import org.junit.Test;

public class MatterCapacityTest {
    private static final BigInteger MAX = MatterCapacity.LIMIT;
    @Test public void darkSharesBudgetAcrossDifferentTypes() {
        BigInteger total = MAX.subtract(BigInteger.valueOf(3));
        assertEquals(BigInteger.valueOf(3), MatterCapacity.accepted(0, total, BigInteger.ZERO, BigInteger.TEN));
        assertEquals(BigInteger.ZERO, MatterCapacity.accepted(0, MAX, BigInteger.ZERO, BigInteger.ONE));
    }
    @Test public void redCapsEachTypeButNotTheAggregate() {
        assertEquals(BigInteger.TEN, MatterCapacity.accepted(1, MAX.pow(2), BigInteger.ZERO, BigInteger.TEN));
        assertEquals(BigInteger.ONE, MatterCapacity.accepted(1, MAX.pow(2), MAX.subtract(BigInteger.ONE), BigInteger.TEN));
        assertEquals(BigInteger.ZERO, MatterCapacity.accepted(1, MAX, MAX, BigInteger.ONE));
    }
    @Test public void gemAcceptsBeyondLongAndBeyondDouble() {
        BigInteger enormous = BigInteger.TEN.pow(1000);
        assertEquals(enormous, MatterCapacity.accepted(2, enormous, enormous, enormous));
    }
    @Test public void oversizedLegacyContentsRemainExtractableWithoutAcceptingMore() {
        assertEquals(BigInteger.ZERO, MatterCapacity.accepted(0, MAX.add(BigInteger.ONE), BigInteger.ONE, BigInteger.TEN));
        assertEquals(BigInteger.ZERO, MatterCapacity.accepted(1, MAX.pow(2), MAX.add(BigInteger.ONE), BigInteger.TEN));
    }
    @Test public void randomizedDepositsConserveAcceptedAndRefusedCounts() {
        Random random = new Random(7410);
        for (int tier = 0; tier < 3; tier++) {
            BigInteger total = BigInteger.ZERO;
            BigInteger[] stored = {BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO};
            for (int i = 0; i < 3000; i++) {
                int type = random.nextInt(stored.length);
                BigInteger input = new BigInteger(90, random);
                BigInteger accepted = MatterCapacity.accepted(tier, total, stored[type], input);
                BigInteger refused = input.subtract(accepted);
                assertEquals(input, accepted.add(refused));
                assertTrue(accepted.signum() >= 0);
                assertTrue(refused.signum() >= 0);
                stored[type] = stored[type].add(accepted);
                total = total.add(accepted);
                if (tier == 0) assertTrue(total.compareTo(MAX) <= 0);
                if (tier == 1) assertTrue(stored[type].compareTo(MAX) <= 0);
                BigInteger taken = stored[type].min(new BigInteger(75, random));
                BigInteger before = stored[type];
                stored[type] = stored[type].subtract(taken);
                total = total.subtract(taken);
                assertEquals(before, stored[type].add(taken));
            }
        }
    }
}
