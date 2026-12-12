package moze_intel.projecte.mixins.ae2;

import moze_intel.projecte.events.GemCruiseEffects;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderer.class)
public abstract class GemCruiseWorldFovMixin
{
	// The debug view returns at the top of the method. The hand calls this with worldProjection=false.
	@Inject(method = "getFOVModifier(FZ)F", at = @At("TAIL"), cancellable = true, require = 1)
	private void pe$cruiseWorldFov(float partialTicks, boolean worldProjection, CallbackInfoReturnable<Float> cir)
	{
		if (worldProjection)
		{
			final float original = cir.getReturnValueF();
			final float cruise = GemCruiseEffects.worldFov(original, partialTicks);
			if (cruise != original)
				cir.setReturnValue(cruise);
		}
	}
}
