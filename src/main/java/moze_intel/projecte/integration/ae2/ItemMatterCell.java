package moze_intel.projecte.integration.ae2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import moze_intel.projecte.gameObjs.ObjHandler;
import java.util.List;

public final class ItemMatterCell extends Item {
    public final AETier tier;
    public ItemMatterCell(AETier tier) {
        this.tier = tier;
        setUnlocalizedName("pe_ae_" + tier.id + "_cell");
        setTextureName("projecte:ae/cell_" + tier.id);
        setMaxStackSize(1);
        setCreativeTab(ObjHandler.tab);
    }
    @Override public void addInformation(ItemStack stack, EntityPlayer player, List<String> lines, boolean advanced) {
        lines.add(StatCollector.translateToLocal("pe.ae.cell_capacity." + tier.id));
        lines.add(StatCollector.translateToLocal("pe.ae.unlimited_types"));
        lines.add(StatCollector.translateToLocal(AEIntegration.fluids() ? "pe.ae.dual" : "pe.ae.items_only"));
    }
}
