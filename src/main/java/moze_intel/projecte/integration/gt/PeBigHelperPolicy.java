package moze_intel.projecte.integration.gt;

import gregtech.api.util.GTRecipe;
import gregtech.api.util.ParallelHelper;

/** Declares exactly which native callback semantics have a matching arbitrary-precision implementation. */
public interface PeBigHelperPolicy {
    Object pe$bigConsumer();
    Object pe$bigMaxCalculator();
    boolean pe$bigSupported();
    GTRecipe pe$bigRecipe();
    double pe$bigEuModifier();
    PeBigProducts pe$bigProducts(int itemLimit, int fluidLimit);
    void pe$bigProducts(PeBigProducts products);
}
