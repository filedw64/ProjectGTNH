package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.tileentities.machines.multi.MTEAssemblyLine;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * The per-host patch of role 13 ({@link HatchRole#DATA_ACCESS}) on the assembly line: lets the ProjectE block hold the
 * machine's data access hatch slot.
 *
 * <p><b>Target: {@code MTEAssemblyLine.addDataAccessToMachineList} ({@code MTEAssemblyLine.java:414-423}).</b> That
 * method <b>is</b> the slot's whole decision: the structure element of the {@code d} position (:94-100) is
 * {@code buildHatchAdder(...).atLeast(DataHatchElement.DataAccess).dot(2).casingIndex(42).allowOnly(NORTH).buildAndChain(grate
 * casing)}, the element's adder is that method ({@code DataHatchElement.adder()} :471-474), and
 * {@code HatchElementBuilder.build()} decides a position by {@code mAdder.apply(...)} alone (:434-438) - the
 * {@code mteClasses()} list of the element only feeds the placement preview ({@code couldBeValid} :440-451). Stock tests
 * {@code instanceof MTEHatchDataAccess} (:418) on the block's MTE, which this mod's block can never be: its data access
 * hatch is a <b>port</b> ({@code MTEHatchDataAccessPort}).</p>
 *
 * <p><b>What the injection adds, and why it is not a behaviour change.</b> For a block of this mod with the role
 * registered it answers what {@link HatchRoles#pe$attach} answers, and that pass in turn hands the machine its own adder
 * plus a tile view of the port ({@code HatchRoles.pe$registerPort}, case {@link HatchRole.Target#PRIVATE_DATA_ACCESS}), so
 * {@code mDataAccessHatches} is still written by the stock body at :420 - by this very method, one recursion deeper, with
 * the port as its MTE. The list, its type and its {@code size() <= 1} rule (:409) are therefore untouched by this mod.</p>
 *
 * <p><b>Zero effect on other machines and on stock hatches.</b> The first line is
 * {@code HatchRoles.pe$isProjectEHatch(tile)} - a null-safe {@code instanceof MTEHatchProjectEBase} - and a tile that is
 * not ours returns before any field is read; a real {@code MTEHatchDataAccess} and every other hatch family keep the
 * stock answer. A block of this mod whose data access role is <b>not registered</b> also returns, and then stock refuses
 * the slot, exactly as it does for any block the assembly line does not know.</p>
 *
 * <p><b>Package note.</b> The file sits in the {@code mixins/gt} tree (this mod's GregTech corner) but declares
 * {@code moze_intel.projecte.mixins.ae2}: GTNHGradle hard codes the one loaded config to {@code mixins.<modId>.json},
 * whose {@code package} is that one, so a mixin declared elsewhere would never be applied (the same note as
 * {@code PeGtChemicalPlantMixin}).</p>
 */
@Mixin(value = MTEAssemblyLine.class, remap = false)
public abstract class PeGtAssemblyLineMixin {

    @Inject(method = "addDataAccessToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectDataAccess(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.assemblyline");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            // The role gate: a block without the data access role answers stock (which refuses the slot).
            if (!hatch.pe$isRegistered(HatchRole.DATA_ACCESS)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            // Callback untouched: the stock body answers, i.e. this block is treated exactly like a block the machine does
            // not know on that slot - never a dead server tick (see PEDiagnostics).
            PEDiagnostics.note("collect.assemblyline", t);
        }
    }
}
