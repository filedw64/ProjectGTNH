package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.tileentities.machines.multi.MTEDrillerBase;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * The per-host patch of role 13 ({@link HatchRole#DATA_ACCESS}) on the drilling plants: lets the ProjectE block hold a
 * drill's data access hatch slot.
 *
 * <p><b>Target: {@code MTEDrillerBase.addDataAccessToMachineList} ({@code MTEDrillerBase.java:732-741}).</b> All four
 * drilling machines of GT inherit the one structure element of this class (:115-126), which builds its hatch adder from
 * {@code getAllowedHatches()} (:849-859) - and that list ends with {@code DataHatchElement.DataAccess} (:858), whose adder
 * is this method (:870-873). {@code HatchElementBuilder.build()} decides the position by that adder alone (:434-438), so
 * the {@code instanceof MTEHatchDataAccess} at :736 is the slot's whole decision and this mod's block - whose data access
 * hatch is a <b>port</b> - can never pass it.</p>
 *
 * <p><b>Why one mixin covers the whole family.</b> The method is declared here, not in the drills, and none of the four
 * subclasses ({@code MTEOreDrillingPlantBase}, {@code MTEOilDrillBase}, {@code MTEConcreteBackfillerBase} and the
 * Bartworks {@code MTEDeepEarthHeatingPump}) overrides it, so patching the declaring class patches every drilling machine
 * that uses this structure - no per-machine patch, and no change for a drill that never sees a block of this mod.</p>
 *
 * <p><b>What the injection adds.</b> For a block of this mod with the role registered it answers what
 * {@link HatchRoles#pe$attach} answers, and that pass hands the machine its own adder plus a tile view of the port
 * ({@code HatchRoles.pe$registerPort}, case {@link HatchRole.Target#PRIVATE_DATA_ACCESS}), so
 * {@code mDataAccessHatches} (:691) is still written by the stock body at :738 - by this method, one recursion deeper,
 * with the port as its MTE. Note {@code addToMachineList} (:726-730) is an unrelated second entry point: it chains the
 * generic GT collector with this one, and the generic half already answers for a block of this mod through
 * {@code PeGtHatchRoleMixin}.</p>
 *
 * <p><b>Zero effect on other machines and on stock hatches.</b> The first line is
 * {@code HatchRoles.pe$isProjectEHatch(tile)}; a tile that is not ours returns before any field is read, a real
 * {@code MTEHatchDataAccess} keeps the stock answer, and a block of this mod without the role registered also returns, so
 * stock refuses the slot exactly as before.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config ({@code mixins.ProjectE.json}, {@code gradle.properties:mixinsPackage}) can reach - the
 * same note as {@code PeGtChemicalPlantMixin}.</p>
 */
@Mixin(value = MTEDrillerBase.class, remap = false)
public abstract class PeGtDrillerMixin {

    @Inject(method = "addDataAccessToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectDataAccess(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.driller");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            if (!hatch.pe$isRegistered(HatchRole.DATA_ACCESS)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            PEDiagnostics.note("collect.driller", t);
        }
    }
}
