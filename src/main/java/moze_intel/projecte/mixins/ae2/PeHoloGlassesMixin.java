package moze_intel.projecte.mixins.ae2;

import net.dries007.holoInventory.api.IHoloGlasses;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;

import moze_intel.projecte.gameObjs.items.armor.GemHelmet;

@Mixin(value = GemHelmet.class, remap = false)
public abstract class PeHoloGlassesMixin implements IHoloGlasses {

    @Override
    public boolean shouldRender(ItemStack stack) {
        return true;
    }
}
