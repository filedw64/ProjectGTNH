package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import gregtech.common.tileentities.machines.MTEHatchOutputME;
import moze_intel.projecte.integration.gt.MTEHatchOutputMEPort;

/** Preserve the target version's tick bookkeeping while budgeting only our own ports. */
@Mixin(value = MTEHatchOutputME.class, remap = false)
public abstract class PeGtFluidDrainMixin {
    @Shadow long lastOutputTick;
    @Shadow long tickCounter;

    @Inject(method = "flushCachedStack", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$drain(CallbackInfo callback) {
        if (!((Object) this instanceof MTEHatchOutputMEPort)) return;
        ((MTEHatchOutputMEPort) (Object) this).pe$drainBudget();
        lastOutputTick = tickCounter;
        callback.cancel();
    }
}
