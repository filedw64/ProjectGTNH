package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.util.OverclockCalculator;
import gregtech.api.util.ParallelHelper;
import moze_intel.projecte.integration.gt.PeCelestialModules;
import moze_intel.projecte.integration.gt.PeContinuum;
import moze_intel.projecte.integration.gt.PeContinuumCalculator;

/**
 * Runs after custom calculator construction, before GT computes its native sub-tick multiplier.
 *
 * <p>Two rows edit the calculator here, and both have to, for the same reason: this is the one frame of
 * {@code ProcessingLogic} that holds the machine ({@code machine}, :38) and the calculator the check is about to settle,
 * and a calculator cannot look its own machine up. {@code HYPERSPACETIME_BOOST} rewrites the overclock ratio
 * ({@code setEUtIncreasePerOC/setDurationDecreasePerOC}); 连续统化 marks the instance with the grade of the block that
 * carries it, and every formula the calculator runs afterwards - the heat discount, both overclock splits, the EU/t read
 * back by {@code ParallelHelper:397} - asks that flag instead of walking the structure again
 * ({@link PeContinuumCalculator} documents the hand-off and {@code PeGtOverclockContinuumMixin} does the arithmetic).
 * Marking is unconditional and costs nothing on a machine with no block of ours: the lookup is the same one the boost row
 * already makes, and an absent row writes nothing.</p>
 */
@Mixin(value = ProcessingLogic.class, remap = false)
public abstract class PeGtCelestialOverclockMixin {
    @Shadow protected IVoidable machine;

    @Redirect(method = "validateAndCalculateRecipe", at = @At(value = "INVOKE",
        target = "Lgregtech/api/util/ParallelHelper;setCalculator(Lgregtech/api/util/OverclockCalculator;)Lgregtech/api/util/ParallelHelper;"), require = 1)
    private ParallelHelper pe$configure(ParallelHelper helper, OverclockCalculator calculator) {
        if (PeCelestialModules.boost(machine)) calculator.setEUtIncreasePerOC(2).setDurationDecreasePerOC(4);
        PeContinuum.mark(machine, calculator);
        return helper.setCalculator(calculator);
    }
}
