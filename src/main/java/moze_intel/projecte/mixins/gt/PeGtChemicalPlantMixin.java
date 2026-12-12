package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.chemplant.MTEChemicalPlant;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * The per-host patch of role 10 ({@link HatchRole#CATALYST}): lets the ProjectE block hold the catalyst slot of GT++'s
 * ExxonMobil chemical plant.
 *
 * <p><b>Target: {@code MTEChemicalPlant.addToMachineList} ({@code MTEChemicalPlant.java:541-551}).</b> That machine keeps
 * its hatches in lists of its own instead of GT's typed ones - the catalyst family is
 * {@code private final ArrayList<MTEHatchCatalysts> mCatalystBuses} (:109), typed to a GT++ class this mod's base tile can
 * never be - and the only writer of that list is the override this injection sits in: it tests
 * {@code instanceof MTEHatchCatalysts} (:546) on the tile's MTE and hands the object to
 * {@code addToMachineListInternal} ({@code GTPPMultiBlockBase.java:482/487/521}, an unchecked {@code (E)} cast).</p>
 *
 * <p><b>What the injection adds, and why it is not a behaviour change.</b> The structure element of the catalyst slot
 * ({@code MTEChemicalPlant.java:240-245}) and the generic hatch element (:231-239) share one adder,
 * {@code MTEChemicalPlant::addChemicalPlantList} (:418-445), and that adder dispatches on concrete families - this block is
 * an {@code MTEHatchOutputBus} subclass, so stock already reaches this very method through the branch at :433-435 and
 * {@code super.addToMachineList} is GregTech's generic collector, which for a tile of this mod is
 * {@code HatchRoles.pe$attach} ({@code PeGtHatchRoleMixin.pe$collectGeneric}). The injected body therefore answers exactly
 * what the super call it replaces answers, and only for a block that has the catalyst role <b>registered</b>; it exists so
 * the catalyst case is stated once, at the machine that owns the list, and so the list is filled by the same
 * {@code pe$attach} pass that fills everything else ({@code HatchRoles.pe$registerPort}, case
 * {@link HatchRole.Target#PRIVATE_CATALYST}). The tier bookkeeping of the stock body - {@code maxTierOfHatch}, read by
 * {@code checkHatch} (:402) - is untouched, because the branch above (:433-435) still runs before this method is
 * entered.</p>
 *
 * <p><b>Zero effect on other machines and on stock hatches.</b> The first line is
 * {@code HatchRoles.pe$isProjectEHatch(tile)} - a null-safe {@code instanceof MTEHatchProjectEBase} - and a tile that is not
 * ours returns before any field is read; the stock body then answers, which is why a real {@code MTEHatchCatalysts} and
 * every other hatch family keep their behaviour. The callback is only set for a block that also has the role registered,
 * so a block without it answers {@code false} from stock exactly as before.</p>
 *
 * <p><b>Why this file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}.</b> GTNHGradle hard
 * codes the jar manifest attribute {@code MixinConfigs} to the single value {@code "mixins.<modId>.json"}
 * ({@code ToolchainModule.java}), and Mixin resolves an entry of that config's {@code mixins} array by plain string
 * concatenation {@code package + name} ({@code MixinConfig#prepareMixins}), so the only package the one loaded config can
 * reach is {@code moze_intel.projecte.mixins.ae2} (the {@code package} of {@code mixins.ProjectE.json}, which must stay in
 * sync with {@code gradle.properties:mixinsPackage}). The class is declared in that package so it is actually applied; the
 * file lives in the {@code mixins/gt} tree because that is this mod's GregTech corner, like the three mixins next to it.</p>
 */
@Mixin(value = MTEChemicalPlant.class, remap = false)
public abstract class PeGtChemicalPlantMixin {

    // Full descriptor: MTEChemicalPlant:505 declares a one-argument addToMachineList(IGregTechTileEntity) too, and a
    // name-only match binds to that overload, whose handler shape is (IGregTechTileEntity, CallbackInfoReturnable) -
    // the int below then fails with InvalidInjectionException and GT++ cannot even load this class at startup.
    @Inject(
        method = "addToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z",
        at = @At("HEAD"),
        cancellable = true,
        require = 1)
    private void pe$collectCatalyst(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.chemplant");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            // The role gate: a block without the catalyst role answers stock (which is the super call this replaces).
            if (!hatch.pe$isRegistered(HatchRole.CATALYST)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            // Callback untouched: the stock body answers, i.e. this block is treated exactly like a block GT++ does not
            // know on that slot - never a dead server tick (see PEDiagnostics).
            PEDiagnostics.note("collect.chemplant", t);
        }
    }
}
