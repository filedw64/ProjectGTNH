package moze_intel.projecte.mixins.ae2;

import net.dries007.holoInventory.compat.InventoryDecoderRegistry;
import net.dries007.holoInventory.util.NBTKeys;
import net.minecraft.inventory.IInventory;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;

@Mixin(value = InventoryDecoderRegistry.class, remap = false)
public abstract class PeHoloInventoryDecoderMixin {

    // GregTech uses the same base tile class for many distinct MTEs. Inspect the instance before Holo caches a decoder.
    @Inject(method = "toNBT", at = @At("HEAD"), cancellable = true, require = 1)
    private static void pe$chamberItems(IInventory inventory, CallbackInfoReturnable<NBTTagList> cir) {
        if (!(inventory instanceof IGregTechTileEntity tile)
            || !(tile.getMetaTileEntity() instanceof MTEHatchProjectEBase hatch)) return;

        final NBTTagList list = new NBTTagList();
        hatch.pe$displayContents(true).pe$forEachItem((stack, amount) -> {
            final NBTTagCompound tag = stack.writeToNBT(new NBTTagCompound());
            tag.setInteger(NBTKeys.NBT_KEY_COUNT, amount);
            list.appendTag(tag);
        });
        cir.setReturnValue(list);
    }
}
