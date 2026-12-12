package moze_intel.projecte.integration.ae2;

import java.util.List;
import appeng.me.cluster.implementations.CraftingCPUCluster;

public interface SplitCPU {
    List<CraftingCPUCluster> pe$getLanes();
    void pe$configure(CraftingCPUCluster root, int lane, appeng.api.networking.security.MachineSource source,
            java.util.Collection<appeng.tile.crafting.TileCraftingTile> tiles, int accelerator);
    long pe$free();
    long pe$recentOperations();
    int pe$operationLimit(CraftingCPUCluster caller);
}
