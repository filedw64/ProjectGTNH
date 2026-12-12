package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.Random;

/** Constant work per channel; fractional expected output is rounded stochastically without double conversion. */
public final class PeBigOutputMath {
    private static final BigInteger SCALE = BigInteger.valueOf(10000);
    private PeBigOutputMath() {}
    public static BigInteger count(BigInteger parallel, BigInteger quantity, int chance, boolean exact, Random random) {
        if (parallel.signum() < 0 || quantity.signum() < 0) throw new IllegalArgumentException("Negative product");
        if (chance <= 0) return BigInteger.ZERO;
        BigInteger total = parallel.multiply(quantity);
        if (chance >= 10000) return total;
        BigInteger[] parts = total.multiply(BigInteger.valueOf(chance)).divideAndRemainder(SCALE);
        if (exact && parts[1].signum() != 0) throw new IllegalArgumentException("Non-integral collapse batch");
        return !exact && random.nextInt(10000) < parts[1].intValue() ? parts[0].add(BigInteger.ONE) : parts[0];
    }
    public static BigInteger ceilDivide(BigInteger numerator, BigInteger denominator) {
        if (numerator.signum() < 0 || denominator.signum() <= 0) throw new IllegalArgumentException("Invalid ratio");
        return numerator.add(denominator.subtract(BigInteger.ONE)).divide(denominator);
    }
    public static BigInteger energyCap(BigInteger balance, BigInteger perRecipe) {
        if (balance.signum() < 0 || perRecipe.signum() < 0) throw new IllegalArgumentException("Negative energy");
        return perRecipe.signum() == 0 ? null : balance.divide(perRecipe);
    }
}
