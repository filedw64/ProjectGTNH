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
import tectech.thing.metaTileEntity.multi.MTEQuantumComputer;

/**
 * The per-host patch of role 17 ({@link HatchRole#CLOUD_SERVER}): lets the ProjectE block hold the wireless computation
 * output slot of TecTech's quantum computer.
 *
 * <p><b>Target: {@code MTEQuantumComputer.addWirelessDataOutputToMachineList} ({@code MTEQuantumComputer.java:500-516}).</b>
 * That method is the machine's own hatch element, not one of GregTech's: the element is a private enum
 * ({@code WirelessComputationHatchElement} :598-616, {@code mteClasses} = {@code MTEHatchWirelessComputationOutput.class},
 * {@code count()} = the size of the machine's private list) and the element's whole slot decision is this adder - the
 * structure names it in the {@code atLeast(...)} chain of the {@code 'A'} element (:102-114) and
 * {@code HatchElementBuilder.build()} answers a hatch position by {@code mAdder.apply(...)} alone
 * ({@code HatchElementBuilder.java:412} / :437). Its {@code instanceof MTEHatchWirelessComputationOutput} (:508) can never
 * be true for this mod's block, which is an {@code MTEHatchOutputBus}; the hatch of this role is a <b>port</b>
 * ({@link moze_intel.projecte.integration.gt.MTEHatchWirelessOutputPort}), so the answer has to come from the block's own
 * attach.</p>
 *
 * <p><b>What the injection adds.</b> For a block of this mod with the role registered it answers what
 * {@link HatchRoles#pe$attach} answers, and that pass hands the machine this same adder plus a tile view of the port
 * ({@code HatchRoles.pe$registerPort}, case {@code PRIVATE_CLOUD}) - so both of TecTech's lists are still written by the
 * stock body at :512-513, one recursion deeper and with the port as its MTE. The recursion terminates on its first line:
 * the view's {@code getMetaTileEntity()} answers with the port, which is not an {@code MTEHatchProjectEBase}, so the
 * injected body returns and the stock body runs.</p>
 *
 * <p><b>Zero effect on other tiles.</b> The first line is {@code HatchRoles.pe$isProjectEHatch(tile)} - a null-safe
 * {@code instanceof MTEHatchProjectEBase}, a class only this mod instantiates. A stock
 * {@code MTEHatchWirelessComputationOutput}, a tile of another mod, or a block of this mod whose role is <b>not
 * registered</b> returns before any field is read, and then the stock body answers with its own {@code instanceof}: the
 * slot is refused exactly as it is for any block this machine does not know. The class is never touched for an exception
 * escaping: the catch leaves the callback alone and TecTech rejects the slot (see {@link PEDiagnostics}).</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config can reach - the same note as {@code PeGtQftCatalystMixin}, whose shape this class
 * follows. It is registered in {@code AEMixinPlugin.getMixins()}.</p>
 */
@Mixin(value = MTEQuantumComputer.class, remap = false)
public abstract class PeGtWirelessOutputMixin {

    @Inject(method = "addWirelessDataOutputToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectWirelessOutput(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.wirelessOutput");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            if (!hatch.pe$isRegistered(HatchRole.CLOUD_SERVER)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            // Callback untouched: TecTech rejects the slot, which is what this machine answers without this mod.
            PEDiagnostics.note("collect.wirelessOutput", t);
        }
    }
}
