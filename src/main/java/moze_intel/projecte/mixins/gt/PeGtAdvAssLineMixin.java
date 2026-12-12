package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import ggfab.mte.MTEAdvAssLine;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * The per-host patch of role 13 ({@link HatchRole#DATA_ACCESS}) on GGFab's advanced assembly line: lets the ProjectE block
 * hold its data access hatch slot.
 *
 * <p><b>Target: {@code MTEAdvAssLine.addDataAccessToMachineList} ({@code MTEAdvAssLine.java:216-225}).</b> The structure
 * element of the {@code d} position (:160-166) is built from {@code DataHatchElement.DataAccess} (:162), whose adder is
 * this method (:1073-1075), and {@code HatchElementBuilder.build()} decides a position by that adder alone (:434-438).
 * Stock tests {@code instanceof MTEHatchDataAccess} (:220) on the block's MTE, which this mod's block can never be - its
 * data access hatch is a <b>port</b> ({@code MTEHatchDataAccessPort}).</p>
 *
 * <p><b>What the injection adds.</b> For a block of this mod with the role registered it answers what
 * {@link HatchRoles#pe$attach} answers, and that pass hands the machine its own adder plus a tile view of the port
 * ({@code HatchRoles.pe$registerPort}, case {@link HatchRole.Target#PRIVATE_DATA_ACCESS}), so the private list at :196 is
 * still written by the stock body at :222 - by this method, one recursion deeper, with the port as its MTE. The machine's
 * {@code mDataAccessHatches.size() <= 1} rule (:238) is therefore untouched: this mod never writes the list, and
 * {@link HatchRoles#pe$registerPort} asks the assembly line and the drill - the two hosts that expose their list -
 * whether the port is already in it.</p>
 *
 * <p><b>Zero effect on other machines and on stock hatches.</b> The first line is
 * {@code HatchRoles.pe$isProjectEHatch(tile)}; a tile that is not ours returns before any field is read, a real
 * {@code MTEHatchDataAccess} keeps the stock answer, and a block of this mod without the role registered also returns, so
 * stock refuses the slot exactly as before.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config can reach - the same note as {@code PeGtChemicalPlantMixin}.</p>
 */
@Mixin(value = MTEAdvAssLine.class, remap = false)
public abstract class PeGtAdvAssLineMixin {

    @Inject(method = "addDataAccessToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectDataAccess(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.advassline");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            if (!hatch.pe$isRegistered(HatchRole.DATA_ACCESS)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            PEDiagnostics.note("collect.advassline", t);
        }
    }
}
