package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.Set;
import appeng.me.cache.CraftingGridCache;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import moze_intel.projecte.integration.ae2.SplitCPU;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CraftingGridCache.class, remap = false)
public abstract class CraftingCacheMixin {
    @Shadow @org.spongepowered.asm.mixin.Final private Set<CraftingCPUCluster> craftingCPUClusters;
    @Inject(method = "updateCPUClusters()V", at = @At("RETURN"))
    private void pe$publishLanes(CallbackInfo ci) {
        for (CraftingCPUCluster cpu : new ArrayList<>(craftingCPUClusters)) {
            for (CraftingCPUCluster lane : ((SplitCPU) (Object) cpu).pe$getLanes()) {
                craftingCPUClusters.add(lane);
                if (lane.getLastCraftingLink() != null)
                    ((CraftingGridCache) (Object) this).addLink((appeng.crafting.CraftingLink) lane.getLastCraftingLink());
            }
        }
    }
}
