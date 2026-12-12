package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.function.Predicate;
import java.util.function.Consumer;

/** An idempotent reservation; a rejected startup returns money before any input commit. */
public final class PePrepaidCharge {
    private final BigInteger amount;
    private final Consumer<BigInteger> refund;
    private boolean open = true;

    private PePrepaidCharge(BigInteger amount, Consumer<BigInteger> refund) {
        this.amount = amount;
        this.refund = refund;
    }

    public static PePrepaidCharge reserve(BigInteger amount, Predicate<BigInteger> withdraw,
        Consumer<BigInteger> refund) {
        if (amount.signum() < 0) throw new IllegalArgumentException("Negative reservation");
        return withdraw.test(amount) ? new PePrepaidCharge(amount, refund) : null;
    }

    public void finish(boolean success, Runnable commitInputs) {
        if (!open) return;
        open = false;
        if (success) commitInputs.run();
        else refund.accept(amount);
    }
}
