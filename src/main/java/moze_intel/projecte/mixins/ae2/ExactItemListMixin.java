package moze_intel.projecte.mixins.ae2;

import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.ItemList;
import appeng.util.item.HashBasedItemList;
import moze_intel.projecte.integration.ae2.ExactAmounts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = {ItemList.class, HashBasedItemList.class}, remap = false)
public abstract class ExactItemListMixin {
    @Shadow public abstract IAEItemStack findPrecise(IAEItemStack stack);
    @Inject(method = "addStorage(Lappeng/api/storage/data/IAEItemStack;)V", at = @At("HEAD"), cancellable = true)
    private void pe$storage(IAEItemStack option, CallbackInfo ci) {
        if (option == null) return;
        IAEItemStack found = findPrecise(option);
        if (found != null) { ExactAmounts.add(found, option); ci.cancel(); }
    }
}
