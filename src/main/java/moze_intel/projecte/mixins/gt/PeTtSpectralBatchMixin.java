package moze_intel.projecte.mixins.ae2;

import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import gregtech.api.recipe.check.CheckRecipeResult;
import moze_intel.projecte.integration.gt.PeSpectralBatch;
import tectech.thing.metaTileEntity.multi.base.TTMultiblockBase;

@Mixin(value = TTMultiblockBase.class, remap = false)
public abstract class PeTtSpectralBatchMixin {
    @Inject(method = "onPostTick", at = @At("RETURN"), require = 1)
    private void pe$wideRetry(gregtech.api.interfaces.tileentity.IGregTechTileEntity tile, long tick,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        if (tile.isServerSide() && tick % 20 == 0
            && ((moze_intel.projecte.integration.gt.PeWideController) this).pe$completedOutputs())
            ((moze_intel.projecte.integration.gt.PeWideController) this).pe$deliverOutputs();
    }

    @Inject(method = "outputAfterRecipe_EM", at = @At("HEAD"), require = 1)
    private void pe$wideCompletion(org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        ((moze_intel.projecte.integration.gt.PeWideController) this).pe$deliverOutputs();
    }

    @Inject(method = "loadNBTData", at = @At("RETURN"), require = 1)
    private void pe$loaded(net.minecraft.nbt.NBTTagCompound tag,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        ((PeSpectralBatch) this).pe$loadedSpectral();
    }

    @Inject(method = "addClassicOutputs_EM", at = @At("HEAD"), require = 1)
    private void pe$completion(org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        ((moze_intel.projecte.integration.gt.PeWideController) this).pe$deliverOutputs();
        ((PeSpectralBatch) this).pe$settleSpectral();
    }

    @Inject(method = "checkProcessing", at = @At("RETURN"), require = 1)
    private void pe$processing(CallbackInfoReturnable<CheckRecipeResult> result) {
        if (result.getReturnValue().wasSuccessful()) ((PeSpectralBatch) this).pe$settleSpectral();
    }
    @Inject(method = "checkRecipe(Lnet/minecraft/item/ItemStack;)Z", at = @At("RETURN"), require = 1)
    private void pe$legacy(ItemStack stack, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValue()) ((PeSpectralBatch) this).pe$settleSpectral();
    }
}
