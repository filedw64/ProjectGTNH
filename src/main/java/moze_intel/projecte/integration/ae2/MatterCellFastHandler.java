package moze_intel.projecte.integration.ae2;

import appeng.api.storage.IMEInventory;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEItemStack;
import appeng.me.storage.MEInventoryHandler;
import appeng.api.config.Actionable;
import appeng.api.networking.security.BaseActionSource;

/** AE2 handler with an explicit, safe access point for the underlying ProjectE matter-cell inventory. */
public final class MatterCellFastHandler extends MEInventoryHandler<IAEItemStack> {
    private final MatterCellInventory inventory;

    @SuppressWarnings("unchecked")
    public MatterCellFastHandler(MatterCellInventory inventory) {
        super((IMEInventory<IAEItemStack>) (IMEInventory) inventory, StorageChannel.ITEMS);
        this.inventory = inventory;
    }

    public IAEItemStack injectDirect(IAEItemStack input, Actionable mode, BaseActionSource source) {
        return (IAEItemStack) inventory.injectItems(input, mode, source);
    }
}
