package moze_intel.projecte.integration.ae2;

import moze_intel.projecte.gameObjs.ObjHandler;
import net.minecraft.item.Item;

/**
 * AE2 linkage intermediate material (W7). Two instances are registered: TianShu Core (pe_ae_core_gem, texture
 * projecte:ae/core_gem) and superrange alloy (pe_ae_alloy, texture projecte:ae/alloy). No metadata, so the gem
 * tier can use them as ordinary ingredients without touching the tier chain of AETier.
 */
public class ItemAEMaterial extends Item {
    public ItemAEMaterial(String unlocalizedName, String textureName) {
        setUnlocalizedName(unlocalizedName);
        setTextureName(textureName);
        setCreativeTab(ObjHandler.tab);
    }
}
