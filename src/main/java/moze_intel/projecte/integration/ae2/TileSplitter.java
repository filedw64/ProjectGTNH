package moze_intel.projecte.integration.ae2;

import appeng.tile.crafting.TileCraftingStorageTile;
import net.minecraft.item.ItemStack;

/** Valid CPU multiblock member, but supplies no base bytes of its own. */
public final class TileSplitter extends TileCraftingStorageTile {
    @Override public long getStorageBytes() { return 0; }
    @Override protected ItemStack getItemFromTile(Object tile) { return AEBlock.stack(this, "splitter"); }
}
