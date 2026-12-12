package moze_intel.projecte.mixins.ae2;

import appeng.api.config.Actionable;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IItemList;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.tile.crafting.TileCraftingTile;
import moze_intel.projecte.integration.ae2.SplitCPU;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = TileCraftingTile.class, remap = false)
public abstract class CraftingTileMixin {
    @Inject(method = "breakCluster()V", at = @At("HEAD"))
    private void pe$returnChildInputs(CallbackInfo ci) {
        TileCraftingTile tile = (TileCraftingTile) (Object) this;
        CraftingCPUCluster root = (CraftingCPUCluster) tile.getCluster();
        if (root == null || tile.getWorldObj() == null || tile.getWorldObj().isRemote) return;
        for (CraftingCPUCluster lane : ((SplitCPU) (Object) root).pe$getLanes()) {
            lane.cancel();
            IItemList<IAEItemStack> items = appeng.api.AEApi.instance().storage().createItemList();
            lane.getInventory().getAvailableItems(items);
            for (IAEItemStack value : items) {
                IAEItemStack removed = lane.getInventory().extractItems(value, Actionable.MODULATE, lane.getActionSource());
                if (removed == null) continue;
                long remaining = removed.getStackSize();
                while (remaining > 0) {
                    ItemStack stack = removed.getItemStack();
                    stack.stackSize = (int) Math.min(remaining, stack.getMaxStackSize());
                    remaining -= stack.stackSize;
                    tile.getWorldObj().spawnEntityInWorld(new EntityItem(tile.getWorldObj(), tile.xCoord + .5,
                            tile.yCoord + .5, tile.zCoord + .5, stack));
                }
            }
        }
    }
}
