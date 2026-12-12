package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeUncertaintyHatchList;
import tectech.thing.metaTileEntity.hatch.MTEHatchUncertainty;
import tectech.thing.metaTileEntity.multi.base.TTMultiblockBase;

/**
 * The per-host patch of role 9 ({@link HatchRole#UNCERTAINTY_PARSER}) on TecTech's machine base: lets the ProjectE block hold
 * the uncertainty slot of the quantum computer ({@code MTEQuantumComputer.java:73}), and carries the read-only bridge to the
 * list that slot fills.
 *
 * <p><b>Target: {@code TTMultiblockBase.addUncertainToMachineList} ({@code TTMultiblockBase.java:1895-1909}).</b> The machine's
 * hatch element is a private enum of TecTech ({@code TTMultiblockBase.HatchElement.Uncertainty} :2030-2036, with
 * {@code MTEHatchUncertainty.class} as its class argument and {@code count()} = {@code eUncertainHatches.size()}), and the
 * element's whole slot decision is that adder: {@code HatchElementBuilder.build()} answers a hatch position by
 * {@code mAdder.apply(...)} alone ({@code HatchElementBuilder.java:412} / :437, the same argument as every other collector of
 * this line), so the {@code instanceof MTEHatchUncertainty} at :1903 is the slot's only test - and this mod's block is an
 * {@code MTEHatchOutputBus}, never that family. The hatch of this role is a <b>port</b>
 * ({@link moze_intel.projecte.integration.gt.MTEHatchUncertaintyPort}), which is why the answer has to come from the block's own
 * attach.</p>
 *
 * <p><b>What the injection adds.</b> For a block of this mod with the role registered it answers what
 * {@link HatchRoles#pe$attach} answers, and that pass hands the machine its own adder plus a tile view of the port
 * ({@code HatchRoles.pe$registerPort}, case {@link HatchRole.Target#TT_UNCERTAINTY}), so {@code eUncertainHatches} (:129) is
 * still written by the stock body at :1906 - by this method, one recursion deeper, with the port as its MTE. The recursion
 * terminates on its first line: the view's {@code getMetaTileEntity()} answers with the port, which is not a
 * {@code MTEHatchProjectEBase}, so the injected body returns and the stock body runs.</p>
 *
 * <p><b>Zero effect on other machines and on stock hatches.</b> The first line is
 * {@code HatchRoles.pe$isProjectEHatch(tile)} - a null-safe {@code instanceof MTEHatchProjectEBase}. A stock
 * {@code MTEHatchUncertainty}, a tile of another mod, or a block of this mod whose role is <b>not registered</b> returns before
 * any field is read, and then the stock body answers with its own {@code instanceof}: the structure is rejected exactly as it is
 * for any block this machine does not know. The method is declared once on this base class and is {@code final}, so it covers
 * every TecTech machine that offers the element (the shared {@code buildHatchAdder} at :2015-2028) without a patch per machine.
 * The class is never touched for an exception escaping: the catch leaves the callback alone (see {@link PEDiagnostics}).</p>
 *
 * <p><b>Why this class also implements {@link PeUncertaintyHatchList}.</b> The list is {@code protected} (:129) and this mod
 * lives in another package, so the "already attached?" question cannot be asked from {@code HatchRoles}. The field is shadowed
 * here and read through the one-method interface; nothing is written through it. {@code require = 1} on the injection and the
 * {@code @Shadow} field belong to the same class and the same TecTech version, so both fail or both apply - no state in which
 * the slot opens while the port is silently never added.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one package
 * the single loaded config ({@code mixins.ProjectE.json}, {@code gradle.properties:mixinsPackage}) can reach - the class is
 * registered by name in {@code AEMixinPlugin.getMixins()}, the same note as {@code PeGtQftCatalystMixin}.</p>
 */
@Mixin(value = TTMultiblockBase.class, remap = false)
public abstract class PeGtUncertaintyMixin implements PeUncertaintyHatchList {

    /** The machine's uncertainty list ({@code TTMultiblockBase.java:129}); read only, never written by this mod. */
    @Shadow
    protected ArrayList<MTEHatchUncertainty> eUncertainHatches;

    @Override
    public List<MTEHatchUncertainty> pe$uncertainHatches() {
        return eUncertainHatches;
    }

    @Inject(method = "addUncertainToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectUncertainty(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.uncertainty");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            if (!hatch.pe$isRegistered(HatchRole.UNCERTAINTY_PARSER)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            // Callback untouched: TecTech rejects the slot, which is what this machine answers without this mod.
            PEDiagnostics.note("collect.uncertainty", t);
        }
    }
}
