package moze_intel.projecte.integration.ae2;

import java.math.BigInteger;

/** Exact storage quantity; legacy AE consumers receive a saturated long. */
public interface ExactAEStack {
    BigInteger pe$getExactSize();
    void pe$setExactSize(BigInteger value);
}
