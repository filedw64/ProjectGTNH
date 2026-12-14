package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraftforge.fluids.FluidStack;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.ParallelHelper;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.MTEHatchPanGalactic;
import moze_intel.projecte.integration.gt.PeBigHelperPolicy;
import moze_intel.projecte.integration.gt.PeBigParallel;
import moze_intel.projecte.integration.gt.PeBigProducts;
import moze_intel.projecte.integration.gt.PeQftExactOutputs;
import moze_intel.projecte.integration.gt.PeWirelessPrepayment;

/** GTNH 2.8.4 QFT's third anonymous class is its recipe processor. */
@Mixin(targets = "gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.MTEQuantumForceTransformer$3", remap = false)
public abstract class PeGtQftExactMixin {
    @Shadow private int[] chances;
    @Shadow private FluidStack[] fluidModeItems;
    @Inject(method = "createParallelHelper", at = @At("RETURN"), require = 1)
    private void pe$exact(GTRecipe recipe, CallbackInfoReturnable<ParallelHelper> callback) {
        final IVoidable machine = ((PeProcessingMachineAccess) this).pe$processingMachine();
        if (PeBigParallel.hostFor(machine) instanceof MTEHatchPanGalactic
            && PeWirelessPrepayment.host(machine) != null) {
            ((PeBigHelperPolicy) callback.getReturnValue()).pe$bigProducts(PeBigProducts.qft(recipe, chances, fluidModeItems));
            return;
        }
        if (PeBigParallel.moduleHost(machine, HatchRole.PROBABILITY_COLLAPSE) == null
            || PeBigParallel.moduleHost(machine, HatchRole.MULTIVERSE_COLLAPSE) != null) return;
        PeQftExactOutputs.configure(callback.getReturnValue(), recipe, chances, fluidModeItems);
    }
}
