package moze_intel.projecte.mixins.ae2;

import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEFluidStack;
import appeng.util.Platform;
import moze_intel.projecte.integration.ae2.ExactAmounts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Preserve the entire count when drives are unmounted or inventories are diffed. */
@Mixin(value = Platform.class, remap = false)
public abstract class ExactPlatformMixin {
    // Both the simulation and modulation power calculations must accept a full Long.MAX_VALUE batch.
    @Redirect(method = "poweredInsert", at = @At(value = "INVOKE",
            target = "Lappeng/util/Platform;ceilDiv(JJ)J"), require = 2, allow = 2)
    private static long pe$insertPower(long count, long divisor) {
        return ExactAmounts.ceilDiv(count, divisor);
    }

    @Redirect(method = "postChanges", at = @At(value = "INVOKE",
            target = "Lappeng/api/storage/data/IAEItemStack;setStackSize(J)Lappeng/api/storage/data/IAEStack;"), require = 1)
    private static IAEStack pe$negateItem(IAEItemStack stack, long ignored) {
        return ExactAmounts.set(stack, ExactAmounts.get(stack).negate());
    }
    @Redirect(method = "postChanges", at = @At(value = "INVOKE",
            target = "Lappeng/api/storage/data/IAEFluidStack;setStackSize(J)Lappeng/api/storage/data/IAEStack;"), require = 1)
    private static IAEStack pe$negateFluid(IAEFluidStack stack, long ignored) {
        return ExactAmounts.set(stack, ExactAmounts.get(stack).negate());
    }
    @Redirect(method = "postListChanges", at = @At(value = "INVOKE",
            target = "Lappeng/api/storage/data/IAEStack;setStackSize(J)Lappeng/api/storage/data/IAEStack;"), require = 1)
    private static IAEStack pe$negate(IAEStack stack, long ignored) {
        return ExactAmounts.set(stack, ExactAmounts.get(stack).negate());
    }
}
