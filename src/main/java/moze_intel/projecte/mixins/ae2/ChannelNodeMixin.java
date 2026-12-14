package moze_intel.projecte.mixins.ae2;

import appeng.me.GridNode;
import moze_intel.projecte.integration.ae2.ChannelCapacity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = GridNode.class, remap = false)
public abstract class ChannelNodeMixin {
    @org.spongepowered.asm.mixin.Unique private int pe$faceLimit = Integer.MAX_VALUE;

    @Inject(method = "getMachineClass()Ljava/lang/Class;", at = @At("RETURN"), cancellable = true)
    private void pe$controllerClass(CallbackInfoReturnable<Class<? extends appeng.api.networking.IGridHost>> cir) {
        if (((GridNode) (Object) this).getMachine() instanceof moze_intel.projecte.integration.ae2.TileOverlimitController)
            cir.setReturnValue(appeng.tile.networking.TileController.class);
    }

    @Inject(method = "setControllerRoute(Lappeng/me/pathfinding/IPathItem;)V", at = @At("HEAD"))
    private void pe$route(appeng.me.pathfinding.IPathItem route,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        pe$faceLimit = Integer.MAX_VALUE;
        if (route != null && route.getControllerRoute() instanceof GridNode) {
            appeng.api.networking.IGridHost parent = ((GridNode) route.getControllerRoute()).getMachine();
            if (parent instanceof appeng.tile.networking.TileController)
                pe$faceLimit = ChannelCapacity.controllerFace(parent);
        }
    }
    @Inject(method = "getMaxChannels()I", at = @At("RETURN"), cancellable = true)
    private void pe$capacity(CallbackInfoReturnable<Integer> cir) {
        int capacity = ChannelCapacity.capacity((GridNode) (Object) this, cir.getReturnValue());
        cir.setReturnValue(ChannelCapacity.enabled() ? Math.min(capacity, pe$faceLimit) : capacity);
    }
}
