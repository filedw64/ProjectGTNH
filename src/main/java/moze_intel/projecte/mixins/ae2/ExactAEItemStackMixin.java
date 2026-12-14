package moze_intel.projecte.mixins.ae2;

import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.AEItemStack;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.NBTTagCompound;
import moze_intel.projecte.integration.ae2.ExactAmounts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AEItemStack.class, remap = false)
public abstract class ExactAEItemStackMixin {
    @Inject(method = "copy()Lappeng/api/storage/data/IAEItemStack;", at = @At("RETURN"))
    private void pe$copy(CallbackInfoReturnable<IAEItemStack> cir) {
        ExactAmounts.copy((IAEItemStack) (Object) this, cir.getReturnValue());
    }
    @Inject(method = "add(Lappeng/api/storage/data/IAEItemStack;)V", at = @At("HEAD"), cancellable = true)
    private void pe$add(IAEItemStack other, CallbackInfo ci) {
        if (other == null) return;
        IAEItemStack self = (IAEItemStack) (Object) this;
        ExactAmounts.add(self, other);
        self.setCountRequestable(self.getCountRequestable() + other.getCountRequestable());
        self.setCountRequestableCrafts(self.getCountRequestableCrafts() + other.getCountRequestableCrafts());
        self.setCraftable(self.isCraftable() || other.isCraftable());
        self.setUsedPercent(self.getUsedPercent() + other.getUsedPercent());
        ci.cancel();
    }
    @Inject(method = "writeToNBT", at = @At("TAIL"))
    private void pe$write(NBTTagCompound tag, CallbackInfo ci) { ExactAmounts.writeNBT((IAEItemStack) (Object) this, tag); }
    @Inject(method = "loadItemStackFromNBT", at = @At("RETURN"))
    private static void pe$read(NBTTagCompound tag, CallbackInfoReturnable<IAEItemStack> cir) {
        if (tag != null) ExactAmounts.readNBT(cir.getReturnValue(), tag);
    }
    @Inject(method = "loadItemStackFromPacket", at = @At("RETURN"))
    private static void pe$packet(ByteBuf in, CallbackInfoReturnable<IAEItemStack> cir) {
        ExactAmounts.readPacket(cir.getReturnValue(), in);
    }
}
