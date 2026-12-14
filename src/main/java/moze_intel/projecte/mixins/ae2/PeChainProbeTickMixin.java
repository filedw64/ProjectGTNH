package moze_intel.projecte.mixins.ae2;

import net.minecraft.client.Minecraft;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import moze_intel.projecte.integration.NEI.PeChainProbe;

/** 取证：时间线采样，每 tick 一次（仅在链启动后的 200 tick 内）。只读。 */
@Mixin(value = Minecraft.class, remap = false)
public class PeChainProbeTickMixin {

    @Inject(method = "func_71407_l", at = @At("HEAD"), require = 0)
    private void pe$probeTick(CallbackInfo ci) {
        try {
            if (PeChainProbe.timelineActive()) PeChainProbe.tick();
        } catch (Throwable ignored) {}
    }
}
