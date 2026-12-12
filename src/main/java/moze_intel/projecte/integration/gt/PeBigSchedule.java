package moze_intel.projecte.integration.gt;

import java.math.BigInteger;

/** Scoped bypass for this controller only while selecting another already-prepaid recipe. */
public interface PeBigSchedule {
    boolean pe$selectingBigRecipe();
    void pe$selectingBigRecipe(boolean selecting);
    BigInteger pe$plannedParallels();
}
