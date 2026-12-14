package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.PeCelestialModules;

/** Optional TST bridge; the first Math.max argument is TST's configured consumption floor. */
@Pseudo
@Mixin(targets = "com.Nxer.TwistSpaceTechnology.common.modularizedMachine.MM_DimensionallyTranscendentMatterPlasmaForgePrototypeMK2", remap = false)
public abstract class PeTstStasisMixin {
    @Redirect(method = "recipeAfterDiscount", at = @At(value = "INVOKE",
        target = "Ljava/lang/Math;max(DD)D"), require = 1)
    private double pe$minimum(double configuredFloor, double ramp) {
        return PeCelestialModules.enabled((MTEMultiBlockBase) (Object) this, HatchRole.SPACETIME_STASIS)
            ? configuredFloor : Math.max(configuredFloor, ramp);
    }
}
