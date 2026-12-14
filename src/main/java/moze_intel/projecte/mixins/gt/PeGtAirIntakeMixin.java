package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.base.GTPPMultiBlockBase;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * The per-host patch of role 15 ({@link HatchRole#AIR_INTAKE}): lets the ProjectE block hold the air intake slot of a
 * GT++ multiblock.
 *
 * <p><b>Target: {@code GTPPMultiBlockBase.addAirIntakeToMachineList}
 * ({@code GTPPMultiBlockBase.java:675-681}).</b> The machine's element is GT++'s own
 * ({@code GTPPMultiBlockBase.HatchElement.AirIntake} :1564-1570, {@code mteClasses} = {@code MTEHatchAirIntake.class},
 * {@code count()} = {@code mAirIntakes.size()}) and this adder is its whole slot decision: the element's
 * {@code adder()} names it (:1564) and {@code HatchElementBuilder.build()} answers a hatch position by
 * {@code mAdder.apply(...)} alone ({@code HatchElementBuilder.java:412} / :437). Its
 * {@code instanceof MTEHatchAirIntake} (:677) can never be true for this mod's block, which is an
 * {@code MTEHatchOutputBus}; the hatch of this role is a <b>port</b>
 * ({@link moze_intel.projecte.integration.gt.MTEHatchAirIntakePort}), so the answer has to come from the block's own
 * attach.</p>
 *
 * <p><b>What the injection adds.</b> For a block of this mod with the role registered it answers what
 * {@link HatchRoles#pe$attach} answers; that pass hands the machine this same adder plus a tile view of the port
 * ({@code HatchRoles.pe$registerPort}, case {@code PRIVATE_AIR}), so GT++ still writes its own two lists - the port goes
 * through the stock {@code addToMachineList} body (:569-637) and lands in {@code mAirIntakes} and {@code mInputHatches}
 * (:584-588), exactly like a stock air intake, once per list (:512-555 de-duplicates by identity and by position). The
 * recursion terminates on its first line: the view's {@code getMetaTileEntity()} answers with the port, which is not an
 * {@code MTEHatchProjectEBase}.</p>
 *
 * <p><b>Zero effect on other machines.</b> The first line is {@code HatchRoles.pe$isProjectEHatch(tile)} - a null-safe
 * {@code instanceof MTEHatchProjectEBase}. A stock {@code MTEHatchAirIntake}, a tile of another mod, or a block of this mod
 * without the role returns before any field is read, and then GT++ answers with its own {@code instanceof}: the slot is
 * refused exactly as it is for any block that machine does not know. The injected body is wrapped and marked
 * ({@link PEDiagnostics}); an escaping throwable leaves the callback alone and GT++ rejects the slot, never a dead tick.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config can reach - the same note as {@code PeGtQftCatalystMixin}, whose shape this class
 * follows. It is registered in {@code AEMixinPlugin.getMixins()}.</p>
 */
@Mixin(value = GTPPMultiBlockBase.class, remap = false)
public abstract class PeGtAirIntakeMixin {

    @Inject(method = "addAirIntakeToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectAirIntake(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.airIntake");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            if (!hatch.pe$isRegistered(HatchRole.AIR_INTAKE)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            // Callback untouched: GT++ rejects the slot, which is what this machine answers without this mod.
            PEDiagnostics.note("collect.airIntake", t);
        }
    }
}
