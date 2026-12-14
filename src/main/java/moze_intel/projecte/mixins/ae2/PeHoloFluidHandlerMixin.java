package moze_intel.projecte.mixins.ae2;

import net.dries007.holoInventory.util.FluidHandlerData;
import net.dries007.holoInventory.util.NBTKeys;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.IFluidHandler;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;

@Mixin(value = FluidHandlerData.class, remap = false)
public abstract class PeHoloFluidHandlerMixin {

    @Inject(method = "encodeFluidTankInfo", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$chamberFluids(IFluidHandler handler, CallbackInfoReturnable<NBTTagList> cir) {
        if (!(handler instanceof IGregTechTileEntity tile)
            || !(tile.getMetaTileEntity() instanceof MTEHatchProjectEBase hatch)) return;

        final NBTTagList list = new NBTTagList();
        hatch.pe$displayContents(false).pe$forEachFluid((stack, amount) -> {
            stack.amount = amount;
            final NBTTagCompound tag = stack.writeToNBT(new NBTTagCompound());
            tag.setInteger(NBTKeys.NBT_KEY_CAPACITY, amount);
            list.appendTag(tag);
        });
        cir.setReturnValue(list);
    }
}
