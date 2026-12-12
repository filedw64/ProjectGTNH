package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtnhintergalactic.tile.multi.elevatormodules.TileEntityModuleBase;
import tectech.thing.metaTileEntity.multi.godforge.MTEBaseModule;
import moze_intel.projecte.integration.gt.PeCelestialConnection;
import moze_intel.projecte.integration.gt.PeCelestialModules;

@Mixin(value = { MTEBaseModule.class, TileEntityModuleBase.class }, remap = false)
public abstract class PeGtCelestialConnectionMixin implements PeCelestialConnection {
    @Inject(method = "onPostTick(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;J)V", at = @At("HEAD"), require = 1)
    private void pe$share(IGregTechTileEntity tile, long tick, CallbackInfo callback) {
        if (!tile.isServerSide()) return;
        final MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
        if (!isConnected) PeCelestialModules.clearShared(machine);
        else PeCelestialModules.sharePorts(machine);
    }

    @Shadow(remap = false) protected boolean isConnected;
    @Override public boolean pe$celestialConnected() { return isConnected; }
}
