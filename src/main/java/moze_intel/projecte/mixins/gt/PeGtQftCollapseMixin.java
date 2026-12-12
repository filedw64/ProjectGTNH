package moze_intel.projecte.mixins.ae2;

import java.util.Arrays;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.GTRecipe;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.MTEQuantumForceTransformer;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.PeBigParallel;

/** Changes the QFT's local probability vector, preserving focusing, fluid mode and catalyst handling. */
@Mixin(value = MTEQuantumForceTransformer.class, remap = false)
public abstract class PeGtQftCollapseMixin {
    @Inject(method = "getOutputChances", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$certain(GTRecipe recipe, int focused, CallbackInfoReturnable<int[]> result) {
        if (PeBigParallel.moduleHost((MTEMultiBlockBase) (Object) this, HatchRole.MULTIVERSE_COLLAPSE) == null) return;
        final int[] original = result.getReturnValue();
        final int[] chances = Arrays.copyOf(original, original.length);
        Arrays.fill(chances, 10000);
        result.setReturnValue(chances);
    }
}
