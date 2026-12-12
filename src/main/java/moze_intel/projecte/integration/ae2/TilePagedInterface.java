package moze_intel.projecte.integration.ae2;

import appeng.tile.misc.TileInterface;
import net.minecraft.item.ItemStack;

public class TilePagedInterface extends TileInterface {
    @Override protected ItemStack getItemFromTile(Object obj) { return AEBlock.stack(this, "interface"); }
}
