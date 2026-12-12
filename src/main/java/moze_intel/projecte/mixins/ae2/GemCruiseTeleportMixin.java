package moze_intel.projecte.mixins.ae2;

import moze_intel.projecte.events.GemCruiseServer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetHandlerPlayServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NetHandlerPlayServer.class)
public abstract class GemCruiseTeleportMixin implements GemCruiseServer.TeleportState {
    @Shadow private boolean hasMoved;
    @Shadow public EntityPlayerMP playerEntity;

    public boolean pe$cruisePositionConfirmed() { return hasMoved; }

    @Inject(method = "setPlayerLocation(DDDFF)V", at = @At("HEAD"), require = 1)
    private void pe$resetCruise(double x, double y, double z, float yaw, float pitch, CallbackInfo ci) {
        GemCruiseServer.forget(playerEntity);
    }
}
