package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.tileentities.machines.multi.MTEPlasmaForge;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.PeCelestialModules;

@Mixin(value = MTEPlasmaForge.class, remap = false)
public abstract class PeGtStasisMixin {
    @Shadow private double discount;
    @Inject(method = "recalculateDiscount", at = @At("RETURN"), require = 1)
    private void pe$minimum(CallbackInfo callback) {
        if (PeCelestialModules.enabled((MTEMultiBlockBase) (Object) this, HatchRole.SPACETIME_STASIS)) discount = 0.5d;
    }
}
