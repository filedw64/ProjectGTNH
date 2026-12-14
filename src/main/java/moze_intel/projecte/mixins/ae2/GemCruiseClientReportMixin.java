package moze_intel.projecte.mixins.ae2;

import moze_intel.projecte.utils.GemCruise;
import net.minecraft.client.entity.EntityClientPlayerMP;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityClientPlayerMP.class)
public abstract class GemCruiseClientReportMixin implements moze_intel.projecte.events.GemCruiseServer.LocalTravel {
    public boolean pe$applyCruiseInput() {
        return moze_intel.projecte.events.GemCruiseClient.travel((EntityClientPlayerMP)(Object)this);
    }

    @Shadow private double oldPosX;
    @Shadow private double oldMinY;
    @Shadow private double oldPosZ;
    @Shadow private int ticksSinceMovePacket;

    // Project the current camera location as already reported. Vanilla still emits C03/C05,
    // C0B sprint/sneak transitions and freely updated look angles. S08 ACK uses another method.
    @Inject(method = "sendMotionUpdates()V", at = @At("HEAD"), require = 1)
    private void pe$reportLook(CallbackInfo ci) {
        EntityClientPlayerMP p = (EntityClientPlayerMP)(Object)this;
        if (!GemCruise.isActive(p)) return;
        oldPosX = p.posX;
        oldMinY = p.boundingBox.minY;
        oldPosZ = p.posZ;
        ticksSinceMovePacket = 0;
    }
}
