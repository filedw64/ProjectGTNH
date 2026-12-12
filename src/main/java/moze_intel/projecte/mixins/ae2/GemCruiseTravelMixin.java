package moze_intel.projecte.mixins.ae2;

import moze_intel.projecte.events.GemCruiseServer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityPlayer.class)
public abstract class GemCruiseTravelMixin {
    @Inject(method = "moveEntityWithHeading(FF)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$cruiseTravel(float strafe, float forward, CallbackInfo ci) {
        EntityPlayer p = (EntityPlayer)(Object)this;
        if (p.worldObj.isRemote) {
            if (p instanceof GemCruiseServer.LocalTravel local && local.pe$applyCruiseInput()) ci.cancel();
        } else if (p instanceof EntityPlayerMP mp && GemCruiseServer.controls(mp)) {
            p.motionX = p.motionY = p.motionZ = 0;
            ci.cancel();
        }
    }

}
