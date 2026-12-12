package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import tectech.thing.metaTileEntity.multi.MTEDataBank;

/**
 * The per-host patch of role 13 ({@link HatchRole#DATA_ACCESS}) on TecTech's data bank: lets the ProjectE block hold one
 * of its data stick slots.
 *
 * <p><b>Target: {@code MTEDataBank.addDataBankHatchToMachineList} ({@code MTEDataBank.java:229-262}).</b> Unlike the three
 * other hosts of this role, the element of the data bank is not built by {@code buildHatchAdder(...).atLeast(...)}: the
 * {@code D} position is {@code buildHatchAdder(...).atLeast(Outbound, Inbound, WirelessOutbound).buildAndChain(
 * DataBankHatches.DataStick.newAnyOrCasing(...))} (:94-105), and {@code newAnyOrCasing}
 * ({@code IHatchElement.java:81-90}) builds its own adder from {@code DataBankHatches.adder()} (:361-363) - this method.
 * Its {@code check} is that adder alone ({@code HatchElementBuilder.java:434-438}), and the only type test in the adder
 * is {@code instanceof MTEHatchDataAccess} (:249), which this mod's block can never pass: its data access hatch is a
 * <b>port</b> ({@code MTEHatchDataAccessPort}).</p>
 *
 * <p><b>What the injection adds.</b> For a block of this mod with the role registered it answers what
 * {@link HatchRoles#pe$attach} answers, and that pass hands the machine its own adder plus a tile view of the port
 * ({@code HatchRoles.pe$registerPort}, case {@link HatchRole.Target#PRIVATE_DATA_ACCESS}), so the private list
 * {@code eDataAccessHatches} (:62) is still written by the stock body at :252 - by this method, one recursion deeper, with
 * the port as its MTE. The adder's own bookkeeping stays in the stock body as well: the {@code updateTexture} call (:251)
 * and the {@code slave} flag it sets for a data items input (:255-259) are untouched, and this mod never writes a field of
 * the machine.</p>
 *
 * <p><b>Zero effect on other machines and on stock hatches.</b> The first line is
 * {@code HatchRoles.pe$isProjectEHatch(tile)}; a tile that is not ours returns before any field is read, a real
 * {@code MTEHatchDataAccess} keeps the stock answer, and a block of this mod without the role registered also returns, so
 * stock refuses the slot exactly as before. The other hatch families of the same method
 * ({@code MTEHatchWirelessDataItemsOutput}, {@code MTEHatchDataItemsOutput}, {@code MTEHatchDataItemsInput}) never reach
 * this injection differently: they are not tiles of this mod, so the guard returns and stock answers for them.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config can reach - the same note as {@code PeGtChemicalPlantMixin}.</p>
 */
@Mixin(value = MTEDataBank.class, remap = false)
public abstract class PeGtDataBankMixin {

    @Inject(method = "addDataBankHatchToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectDataAccess(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.databank");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            if (!hatch.pe$isRegistered(HatchRole.DATA_ACCESS)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            PEDiagnostics.note("collect.databank", t);
        }
    }
}
