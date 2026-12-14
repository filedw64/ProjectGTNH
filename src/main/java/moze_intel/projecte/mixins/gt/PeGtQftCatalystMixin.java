package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.MTEQuantumForceTransformer;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * The per-host patch of role 11 ({@link HatchRole#BULK_CATALYST}): lets the ProjectE block hold the bulk catalyst slot of
 * the quantum force transformer.
 *
 * <p><b>Target: {@code MTEQuantumForceTransformer.addCatalystHousingToMachineList}
 * ({@code MTEQuantumForceTransformer.java:649-658}).</b> This machine does not use GT's {@code mteClasses} whitelist at all:
 * its catalyst family is a private enum ({@code SpecialHatchElement.CatalystHousing} :660-669) whose adder is this very
 * method, and the list it fills is {@code private final ArrayList<MTEHatchBulkCatalystHousing> catalystHounsings} (:95) -
 * typed to a plain GT class this mod's base tile can never be, since the block is an {@code MTEHatchOutputBus}.</p>
 *
 * <p><b>How a slot decision is actually made.</b> The element is one of the {@code atLeast(...)} set of the machine's
 * hatch element (:153-164), i.e. the built adder is the {@code orElse} chain of every element's adder
 * ({@code HatchElementBuilder.atLeast} :142-149, {@code IGTHatchAdder.orElse} :24-27) and it short-circuits on the first
 * {@code true}. {@code HatchElementBuilder.build()} calls that chain from {@code check} (:434-438) with no type filter in
 * front of it - the item filter of a builder only reaches {@code couldBeValid} (:440-451), i.e. the placement preview - so
 * this method is the whole test for the catalyst slot, and the injected answer is the slot's answer.</p>
 *
 * <p><b>Zero effect on other machines.</b> The first line is {@code HatchRoles.pe$isProjectEHatch(tile)} - a null-safe
 * {@code instanceof MTEHatchProjectEBase} - and every other tile, including a stock {@code MTEHatchBulkCatalystHousing},
 * returns before anything is read, so the stock body answers with its own {@code instanceof} (:652-656). A block of this
 * mod whose bulk catalyst role is <b>not registered</b> also returns, and then stock refuses the slot - the structure is
 * rejected, exactly as it is for any other block this machine does not know.</p>
 *
 * <p><b>Why this file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}.</b> GTNHGradle hard
 * codes the jar manifest attribute {@code MixinConfigs} to the single value {@code "mixins.<modId>.json"}
 * ({@code ToolchainModule.java}), and Mixin resolves an entry of that config's {@code mixins} array by plain string
 * concatenation {@code package + name} ({@code MixinConfig#prepareMixins}), so the only package the one loaded config can
 * reach is {@code moze_intel.projecte.mixins.ae2} (the {@code package} of {@code mixins.ProjectE.json}, which must stay in
 * sync with {@code gradle.properties:mixinsPackage}). The class is declared in that package so it is actually applied; the
 * file lives in the {@code mixins/gt} tree because that is this mod's GregTech corner, like the three mixins next to it.</p>
 */
@Mixin(value = MTEQuantumForceTransformer.class, remap = false)
public abstract class PeGtQftCatalystMixin {

    @Inject(method = "addCatalystHousingToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectBulkCatalyst(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.qft");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            if (!hatch.pe$isRegistered(HatchRole.BULK_CATALYST)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            // Callback untouched: stock rejects the slot, which is what this machine answers without this mod.
            PEDiagnostics.note("collect.qft", t);
        }
    }
}
