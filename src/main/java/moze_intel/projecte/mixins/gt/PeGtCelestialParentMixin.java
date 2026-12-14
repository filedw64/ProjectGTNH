package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtnhintergalactic.tile.multi.elevator.TileEntitySpaceElevator;
import tectech.thing.metaTileEntity.multi.godforge.MTEForgeOfGods;
import moze_intel.projecte.integration.gt.PeCelestialModules;

@Mixin(value = { MTEForgeOfGods.class, TileEntitySpaceElevator.class }, remap = false)
public abstract class PeGtCelestialParentMixin {
    @Inject(method = "onPostTick", at = @At("RETURN"), require = 1)
    private void pe$refresh(IGregTechTileEntity tile, long tick, CallbackInfo callback) {
        if (tile.isServerSide() && tick % 20 == 0) PeCelestialModules.refresh((MTEMultiBlockBase) (Object) this);
    }

    @Inject(method = "checkMachine_EM", at = @At("RETURN"), require = 1)
    private void pe$structure(IGregTechTileEntity tile, net.minecraft.item.ItemStack stack,
        CallbackInfoReturnable<Boolean> result) {
        if (tile.isServerSide()) PeCelestialModules.refresh((MTEMultiBlockBase) (Object) this);
    }
}
