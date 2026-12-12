package moze_intel.projecte.integration.ae2;

import appeng.api.implementations.tiles.IChestOrDrive;
import appeng.api.storage.ICellHandler;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.IMEInventoryHandler;
import appeng.api.storage.ISaveProvider;
import appeng.api.storage.StorageChannel;
import appeng.me.storage.MEInventoryHandler;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;

public final class MatterCellHandler implements ICellHandler {
    @Override public boolean isCell(ItemStack stack) { return stack != null && stack.getItem() instanceof ItemMatterCell; }
    @SuppressWarnings("unchecked") // one handler serves both channels, so MEInventoryHandler's T cannot be named here
    @Override public IMEInventoryHandler getCellInventory(ItemStack stack, ISaveProvider host, StorageChannel channel) {
        if (appeng.util.Platform.isClient() || !isCell(stack) || channel == StorageChannel.FLUIDS && !AEIntegration.fluids()) return null;
        // The overworld may not be loaded yet (see MatterDiskStorage.current()). Answer null for that window: AE2 treats
        // null as "no cell here" (Platform.java:1324-1348, TileDrive.java:316-341, CellRegistry.java:66-77), so no
        // inventory is mounted and nothing can be injected or extracted; the disk contents stay untouched in the save.
        // This guard is also what keeps MatterCellInventory from NPE: current() is a pure lookup, and there is no
        // interleaving point between it and the constructor's own identical call, so both see the same world state.
        if (MatterDiskStorage.current() == null) return null;
        return new MEInventoryHandler(new MatterCellInventory(stack, host, channel), channel);
    }
    @Override public IIcon getTopTexture_Light() { return null; }
    @Override public IIcon getTopTexture_Medium() { return null; }
    @Override public IIcon getTopTexture_Dark() { return null; }
    @Override public void openChestGui(EntityPlayer player, IChestOrDrive chest, ICellHandler handler,
            IMEInventoryHandler inventory, ItemStack stack, StorageChannel channel) {
        appeng.util.Platform.openGUI(player, chest instanceof net.minecraft.tileentity.TileEntity ? (net.minecraft.tileentity.TileEntity) chest : null, net.minecraftforge.common.util.ForgeDirection.UNKNOWN,
                appeng.core.sync.GuiBridge.GUI_ME);
    }
    @Override public int getStatusForCell(ItemStack stack, IMEInventory inventory) {
        return inventory instanceof MatterCellInventory ? ((MatterCellInventory) inventory).status() : 0;
    }
    @Override public double cellIdleDrain(ItemStack stack, IMEInventory inventory) { return .5; }
}
