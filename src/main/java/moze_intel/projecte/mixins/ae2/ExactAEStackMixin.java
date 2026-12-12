package moze_intel.projecte.mixins.ae2;

import java.math.BigInteger;
import appeng.api.storage.data.IAEStack;
import appeng.util.item.AEStack;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.integration.ae2.ExactAEStack;
import moze_intel.projecte.integration.ae2.ExactAmounts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AEStack.class, remap = false)
public abstract class ExactAEStackMixin implements ExactAEStack {
    @Shadow private long stackSize;
    @Unique private BigInteger pe$exact;
    @Override public BigInteger pe$getExactSize() { return pe$exact == null ? BigInteger.valueOf(stackSize) : pe$exact; }
    @Override public void pe$setExactSize(BigInteger value) {
        pe$exact = ExactAmounts.fits(value) ? null : value;
        stackSize = ExactAmounts.saturated(value);
    }
    @Inject(method = "setStackSize", at = @At("HEAD"))
    private void pe$set(long value, CallbackInfoReturnable<IAEStack> cir) { pe$exact = null; }
    @Inject(method = "reset", at = @At("HEAD"))
    private void pe$reset(CallbackInfoReturnable<IAEStack> cir) { pe$exact = null; }
    @Inject(method = "incStackSize", at = @At("HEAD"), cancellable = true)
    private void pe$increase(long amount, CallbackInfo ci) {
        long after = stackSize + amount;
        if (pe$exact != null || ((stackSize ^ after) & (amount ^ after)) < 0) {
            pe$setExactSize(pe$getExactSize().add(BigInteger.valueOf(amount)));
            ci.cancel();
        }
    }
    @Inject(method = "decStackSize", at = @At("HEAD"), cancellable = true)
    private void pe$decrease(long amount, CallbackInfo ci) {
        long after = stackSize - amount;
        if (pe$exact != null || ((stackSize ^ amount) & (stackSize ^ after)) < 0) {
            pe$setExactSize(pe$getExactSize().subtract(BigInteger.valueOf(amount)));
            ci.cancel();
        }
    }
    @Inject(method = "writeToPacket", at = @At("TAIL"))
    private void pe$packet(ByteBuf out, CallbackInfo ci) { ExactAmounts.writePacket((IAEStack) (Object) this, out); }
}
