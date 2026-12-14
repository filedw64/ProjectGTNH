package moze_intel.projecte.mixins.ae2;

import moze_intel.projecte.network.packets.GemCruisePositionPKT;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NetHandlerPlayClient.class)
public abstract class GemCruiseClientTeleportMixin {
    @Inject(method = "handlePlayerPosLook(Lnet/minecraft/network/play/server/S08PacketPlayerPosLook;)V", at = @At("HEAD"), require = 1)
    private void pe$clearCruiseSnapshot(S08PacketPlayerPosLook packet, CallbackInfo ci) {
        GemCruisePositionPKT.clear();
    }
}
