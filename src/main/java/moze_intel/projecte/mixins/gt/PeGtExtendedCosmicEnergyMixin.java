package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.metatileentity.implementations.MTEExtendedPowerMultiBlockBase;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.misc.WirelessNetworkManager;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PeBigParallel;

/** The target pack's long-EU controller overrides the base withdrawal method. */
@Mixin(value = MTEExtendedPowerMultiBlockBase.class, remap = false)
public abstract class PeGtExtendedCosmicEnergyMixin {
    @Inject(method = "drainEnergyInput(J)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$withdraw(long amount, CallbackInfoReturnable<Boolean> result) {
        final MTEHatchProjectEBase hatch = PeBigParallel.moduleHost((MTEMultiBlockBase) (Object) this,
            HatchRole.COSMIC_ENERGY);
        if (hatch != null) result.setReturnValue(amount <= 0 || WirelessNetworkManager.addEUToGlobalEnergyMap(
            hatch.getBaseMetaTileEntity().getOwnerUuid(), -amount));
    }
}
