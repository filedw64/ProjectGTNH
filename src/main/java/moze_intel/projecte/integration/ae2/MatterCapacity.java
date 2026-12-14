package moze_intel.projecte.integration.ae2;

import java.math.BigInteger;

/** Capacity arithmetic independent of Minecraft, also used by boundary regression tests. */
public final class MatterCapacity {
    public static final BigInteger LIMIT = BigInteger.valueOf(Long.MAX_VALUE);
    private MatterCapacity() {}
    public static BigInteger accepted(int tier, BigInteger total, BigInteger existing, BigInteger offered) {
        if (offered.signum() <= 0) return BigInteger.ZERO;
        if (tier == 2) return offered;
        BigInteger room = LIMIT.subtract(tier == 0 ? total : existing).max(BigInteger.ZERO);
        return offered.min(room);
    }
}
