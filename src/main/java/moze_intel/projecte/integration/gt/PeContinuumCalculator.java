package moze_intel.projecte.integration.gt;

/**
 * The switch the {@code OverclockCalculator} mixin keeps on GregTech's own calculator
 * ({@code PeGtOverclockContinuumMixin}, which adds this interface and a {@code @Unique} field behind it).
 *
 * <p><b>Why a flag on the calculator and not a lookup inside it.</b> {@code OverclockCalculator} carries the recipe's
 * terms - recipe EU/t, machine voltage, heat, parallel - but it has no reference to the machine those terms came from,
 * and the continuum grade depends on which block of the line sits in that machine. The one place that holds both the
 * machine ({@code ProcessingLogic#machine}) and the calculator being filled is
 * {@code ProcessingLogic#validateAndCalculateRecipe}, so the grade is resolved there
 * ({@link PeContinuum#mark}) and parked on the instance the same call is about to settle. Every later read - the heat
 * discount from {@code ParallelHelper} and from {@code calculateOverclock}, the duration and the EU/t - then asks the
 * calculator it already holds, and no formula has to repeat a structure walk.</p>
 *
 * <p><b>Per instance, never static.</b> GregTech builds one calculator per recipe check ({@code ProcessingLogic:443}),
 * and some machines keep the last one in a field ({@code MTEPlasmaForge}'s anonymous logic does), so a static flag would
 * leak one machine's grade into the next check of another. The mixin's field lives on the instance and dies with it.</p>
 *
 * <p><b>Zero means "the host's own arithmetic".</b> A calculator that was never marked - every single-block machine,
 * every multiblock without the row, every machine whose row is switched off - answers {@link #GRADE_OFF} and every
 * injected branch returns without touching anything, which is what keeps this feature from being a global rewrite of
 * GregTech's balance.</p>
 */
public interface PeContinuumCalculator {

    /** No continuum on this calculator: GregTech's own stair-step arithmetic runs untouched. */
    int GRADE_OFF = 0;

    /** The grade this calculator was marked with, or {@link #GRADE_OFF} when it was never marked. */
    int pe$continuumGrade();

    /** Sets the grade; {@link PeContinuum#mark} is the only writer. */
    void pe$setContinuumGrade(int grade);
}
