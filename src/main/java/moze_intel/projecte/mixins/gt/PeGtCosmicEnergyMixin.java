package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.logic.ProcessingLogic;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.misc.WirelessNetworkManager;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PeBigParallel;

/** Uses the 2.8.4 team ledger directly; no second energy buffer and no speculative withdrawal. */
@Mixin(value = MTEMultiBlockBase.class, remap = false)
public abstract class PeGtCosmicEnergyMixin {
    @Inject(method = "addEnergyInputToMachineList", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collect(gregtech.api.interfaces.tileentity.IGregTechTileEntity tile, int casing,
        CallbackInfoReturnable<Boolean> result) {
        if (!moze_intel.projecte.integration.gt.HatchRoles.pe$isProjectEHatch(tile)) return;
        final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) tile.getMetaTileEntity();
        if (!hatch.pe$isRegistered(HatchRole.COSMIC_ENERGY)) {
            result.setReturnValue(false);
            return;
        }
        result.setReturnValue(moze_intel.projecte.integration.gt.HatchRoles.pe$attach(
            (MTEMultiBlockBase) (Object) this, tile, casing));
    }

    @Inject(method = "setupProcessingLogic", at = @At("RETURN"), require = 1)
    private void pe$powerBudget(ProcessingLogic logic, CallbackInfo callback) {
        // A godforge module sets its own budget and it is deliberately unbounded: MTESmeltingModule:141-146 hands the
        // logic Long.MAX_VALUE voltage and Integer.MAX_VALUE amperage, because the module does not draw from an energy
        // hatch at all - it pays the wireless network, and the two-argument drainEnergyInput at MTEBaseModule:123-133
        // charges exactly what the recipe costs. Overwriting that with min(balance, V[14]) - what the lines below do for
        // machines that do draw from the grid - would cap a figure the module never wanted capped. The big parallel
        // path does not read these fields (PeBigRecipeHelper:63-70 takes its count from the inputs and the wallet), but
        // every native and degraded path does, and that is the case this line protects.
        if ((Object) this instanceof tectech.thing.metaTileEntity.multi.godforge.MTEBaseModule) return;
        MTEHatchProjectEBase hatch = PeBigParallel.moduleHost((MTEMultiBlockBase) (Object) this,
            HatchRole.COSMIC_ENERGY);
        if (hatch == null) hatch = moze_intel.projecte.integration.gt.PeWirelessPrepayment.host(
            (MTEMultiBlockBase) (Object) this);
        if (hatch == null) return;
        final java.math.BigInteger balance = WirelessNetworkManager.getUserEU(
            hatch.getBaseMetaTileEntity().getOwnerUuid());
        final long power = balance.max(java.math.BigInteger.ZERO)
            .min(java.math.BigInteger.valueOf(Long.MAX_VALUE / 4)).longValue();
        final long voltage = Math.min(power, gregtech.api.enums.GTValues.V[14]);
        logic.setAvailableVoltage(voltage).setAvailableAmperage(voltage == 0 ? 0 : power / voltage)
            .setAmperageOC(false);
    }

    @Inject(method = "drainEnergyInput(J)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$withdraw(long amount, CallbackInfoReturnable<Boolean> result) {
        final MTEHatchProjectEBase hatch = PeBigParallel.moduleHost((MTEMultiBlockBase) (Object) this,
            HatchRole.COSMIC_ENERGY);
        if (hatch == null) return;
        result.setReturnValue(amount <= 0 || WirelessNetworkManager.addEUToGlobalEnergyMap(
            hatch.getBaseMetaTileEntity().getOwnerUuid(), -amount));
    }
}
