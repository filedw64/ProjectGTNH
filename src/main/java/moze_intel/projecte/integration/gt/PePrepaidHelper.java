package moze_intel.projecte.integration.gt;

import gregtech.api.util.ParallelHelper;
import gregtech.api.util.OverclockCalculator;

public interface PePrepaidHelper {
    boolean pe$matchesDuration(int duration);
    void pe$finishPrepaid(boolean success);
    ParallelHelper pe$buildPrepaid(MTEHatchProjectEBase payer, PeDurationQuote duration);

    @FunctionalInterface
    interface PeDurationQuote {
        double ticks(ParallelHelper helper, OverclockCalculator calculator);
    }
}
