package moze_intel.projecte.integration.gt;

import static org.junit.Assert.*;
import java.math.BigInteger;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

public class PrepaidChargeTest {
    @Test public void insufficientFundsNeverCommit() {
        AtomicInteger commits = new AtomicInteger();
        PePrepaidCharge charge = PePrepaidCharge.reserve(BigInteger.TEN, amount -> false,
            amount -> fail("A rejected reservation cannot refund"));
        assertNull(charge);
        assertEquals(0, commits.get());
    }
    @Test public void successDebitsAndCommitsOnce() {
        AtomicReference<BigInteger> balance = new AtomicReference<>(BigInteger.valueOf(100));
        AtomicInteger commits = new AtomicInteger();
        PePrepaidCharge charge = PePrepaidCharge.reserve(BigInteger.TEN,
            amount -> { balance.set(balance.get().subtract(amount)); return true; },
            amount -> balance.set(balance.get().add(amount)));
        charge.finish(true, commits::incrementAndGet);
        charge.finish(true, commits::incrementAndGet);
        charge.finish(false, commits::incrementAndGet);
        assertEquals(BigInteger.valueOf(90), balance.get());
        assertEquals(1, commits.get());
    }
    @Test public void startupFailureRefundsOnceAndDoesNotConsume() {
        AtomicReference<BigInteger> balance = new AtomicReference<>(BigInteger.valueOf(100));
        AtomicInteger commits = new AtomicInteger();
        PePrepaidCharge charge = PePrepaidCharge.reserve(BigInteger.TEN,
            amount -> { balance.set(balance.get().subtract(amount)); return true; },
            amount -> balance.set(balance.get().add(amount)));
        charge.finish(false, commits::incrementAndGet);
        charge.finish(false, commits::incrementAndGet);
        assertEquals(BigInteger.valueOf(100), balance.get());
        assertEquals(0, commits.get());
    }
}
