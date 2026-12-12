package moze_intel.projecte.integration.ae2;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.ICellContainer;
import appeng.api.storage.IMEInventoryHandler;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEItemStack;

/** Fast path for a network with exactly one ProjectE matter-cell handler. */
public final class MatterCellFastPath {
    private MatterCellFastPath() {}

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static boolean injectIfSole(IGrid grid, IAEItemStack input, BaseActionSource source) {
        if (grid == null || input == null || ExactAmounts.get(input).signum() <= 0) return false;
        MatterCellFastHandler found = null;
        int count = 0;
        for (IGridNode node : grid.getNodes()) {
            final IGridHost host = node.getMachine();
            if (!(host instanceof ICellContainer)) continue;
            for (IMEInventoryHandler handler : ((ICellContainer) host).getCellArray(StorageChannel.ITEMS)) {
                if (++count > 1) return false;
                if (!(handler instanceof MatterCellFastHandler)) return false;
                found = (MatterCellFastHandler) handler;
            }
        }
        if (found == null || !found.canAccept(input)) return false;
        final IAEItemStack simulated = input.copy();
        if (ExactAmounts.get(found.injectDirect(simulated, Actionable.SIMULATE, source)).signum() > 0) return false;
        final IAEItemStack refused = found.injectDirect(input, Actionable.MODULATE, source);
        if (ExactAmounts.get(refused).signum() > 0) return false;
        final IStorageGrid storage = grid.getCache(IStorageGrid.class);
        if (storage != null) {
            storage.postAlterationOfStoredItems(StorageChannel.ITEMS,
                java.util.Collections.singletonList(ExactAmounts.set(input.copy(), ExactAmounts.get(input))), source);
        }
        return true;
    }
}
