package moze_intel.projecte.mixins.ae2;

import appeng.api.storage.data.IAEFluidStack;
import appeng.util.item.FluidList;
import moze_intel.projecte.integration.ae2.ExactAmounts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = FluidList.class, remap = false)
public abstract class ExactFluidListMixin {
    @Shadow public abstract IAEFluidStack findPrecise(IAEFluidStack stack);
    @Inject(method = "addStorage(Lappeng/api/storage/data/IAEFluidStack;)V", at = @At("HEAD"), cancellable = true)
    private void pe$storage(IAEFluidStack option, CallbackInfo ci) {
        if (option == null) return;
        IAEFluidStack found = findPrecise(option);
        if (found != null) { ExactAmounts.add(found, option); ci.cancel(); }
    }
}
