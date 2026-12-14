package moze_intel.projecte.mixins.ae2;

import appeng.api.storage.data.IAEFluidStack;
import appeng.util.item.AEFluidStack;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.NBTTagCompound;
import moze_intel.projecte.integration.ae2.ExactAmounts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AEFluidStack.class, remap = false)
public abstract class ExactAEFluidStackMixin {
    @Inject(method = "copy()Lappeng/api/storage/data/IAEFluidStack;", at = @At("RETURN"))
    private void pe$copy(CallbackInfoReturnable<IAEFluidStack> cir) {
        ExactAmounts.copy((IAEFluidStack) (Object) this, cir.getReturnValue());
    }
    @Inject(method = "add(Lappeng/api/storage/data/IAEFluidStack;)V", at = @At("HEAD"), cancellable = true)
    private void pe$add(IAEFluidStack other, CallbackInfo ci) {
        if (other == null) return;
        IAEFluidStack self = (IAEFluidStack) (Object) this;
        ExactAmounts.add(self, other);
        self.setCountRequestable(self.getCountRequestable() + other.getCountRequestable());
        self.setCountRequestableCrafts(self.getCountRequestableCrafts() + other.getCountRequestableCrafts());
        self.setCraftable(self.isCraftable() || other.isCraftable());
        ci.cancel();
    }
    @Inject(method = "writeToNBT", at = @At("TAIL"))
    private void pe$write(NBTTagCompound tag, CallbackInfo ci) { ExactAmounts.writeNBT((IAEFluidStack) (Object) this, tag); }
    @Inject(method = "loadFluidStackFromNBT", at = @At("RETURN"))
    private static void pe$read(NBTTagCompound tag, CallbackInfoReturnable<IAEFluidStack> cir) {
        if (tag != null) ExactAmounts.readNBT(cir.getReturnValue(), tag);
    }
    @Inject(method = "loadFluidStackFromPacket", at = @At("RETURN"))
    private static void pe$packet(ByteBuf in, CallbackInfoReturnable<IAEFluidStack> cir) {
        ExactAmounts.readPacket(cir.getReturnValue(), in);
    }
}
