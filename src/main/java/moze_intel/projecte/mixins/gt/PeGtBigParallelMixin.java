package moze_intel.projecte.mixins.ae2;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.interfaces.tileentity.IRecipeLockable;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.ParallelHelper;
import moze_intel.projecte.integration.gt.GTHatchConfig;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PeBigParallel;
import moze_intel.projecte.integration.gt.PeChanceCollapseHelper;
import moze_intel.projecte.integration.gt.PeBigParallelHelper;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * <b>The one place this mod decides how many parallels a host machine may ask for.</b> A {@code @Redirect} on the single
 * call of {@code createParallelHelper} inside {@code ProcessingLogic.validateAndCalculateRecipe} - the call at our
 * {@code ProcessingLogic.java:442}, whose result is then handed to {@code setCalculator} and {@code build()} at :444-445.
 *
 * <p><b>Why the call site and not the method's {@code RETURN}.</b> {@code @Inject(method = "createParallelHelper",
 * at = RETURN)} only sees the body of {@code ProcessingLogic} itself. Ten machines in this tree override that method, and
 * an override whose body never calls {@code super} would be invisible to a RETURN injection - the helper would be built
 * by that machine and our hook would never run at all, silently, on exactly the hosts that are most worth speeding up. A
 * redirect on the <em>caller</em> runs for every machine, because every machine reaches this one call.</p>
 *
 * <p><b>How the ten overrides are kept.</b> The handler first asks the host what it would have produced
 * ({@link PeGtProcessingLogicAccess#pe$nativeParallelHelper}, a virtual call, so the override runs). Only when that
 * answer is a <em>stock</em> {@code ParallelHelper} - i.e. the machine customised nothing - is it replaced by
 * {@link PeBigParallelHelper}. A machine that returned a subclass or configured its own object keeps that object
 * untouched, which is the strongest possible coexistence guarantee: this mod never mutates a helper another mod built, and
 * never hides a host's own recipe adjustment. The branch taken is printed ({@code [PEBig] machineOverride ...}), so which
 * hosts get the feature is readable from a log rather than inferred from a diff.</p>
 *
 * <p><b>Why the replacement is a fresh helper built from the same fields.</b> {@code PeBigParallelHelper} is a
 * {@code ParallelHelper}, so it needs the same ten settings {@code ProcessingLogic.createParallelHelper} applies
 * (:537-547). Those are read through {@code @Shadow} from the very object being served, and the construction below is a
 * field-for-field transcription of that method - the only difference being the class that is instantiated. A stock helper
 * carries no state of its own at this point ({@code build()} has not run yet), so nothing is lost by building the
 * subclass instead of mutating the original.</p>
 *
 * <p><b>Never fatal, and never a behaviour change when off.</b> Two guards: {@link PeBigParallel#wanted} is one config
 * read and a registry lookup, and the whole body is wrapped so an escaping throwable hands back GregTech's own object.
 * With {@code gt_hatch.cfg: bigParallel=false} - the default - {@code wanted} returns on its first statement and the
 * original helper is returned unchanged, so the recipe check of every machine in the game is bit-for-bit what it was.</p>
 *
 * <p><b>Why this file sits in {@code mixins/ae2} and is registered from the config plugin.</b> The jar manifest names one
 * mixin config, its {@code package} is {@code moze_intel.projecte.mixins.ae2}, and that config's {@code mixins} array is
 * frozen for this wave - so a new class name is contributed by {@code AEMixinPlugin.getMixins()} instead, exactly like
 * {@code PeGtProcessingLogicMixin} next door.</p>
 */
@Mixin(value = ProcessingLogic.class, remap = false)
public abstract class PeGtBigParallelMixin {

    /** {@code ProcessingLogic.java:38}: the IVoidable {@code setMachine} stores, i.e. the multiblock for a multiblock. */
    @Shadow
    protected IVoidable machine;
    /** {@code ProcessingLogic.java:41}: the item inputs of this check, consumed by the helper's own body. */
    @Shadow
    protected ItemStack[] inputItems;
    /** {@code ProcessingLogic.java:42}: the fluid inputs of this check. */
    @Shadow
    protected FluidStack[] inputFluids;
    /** {@code ProcessingLogic.java:39}: {@code setRecipeLocked}'s first argument (:542). */
    @Shadow
    protected IRecipeLockable recipeLockableMachine;
    /** {@code ProcessingLogic.java:40}: {@code setRecipeLocked}'s second argument (:542). */
    @Shadow
    protected boolean isRecipeLocked;
    /** {@code ProcessingLogic.java:50-51}: {@code setAvailableEUt(availableVoltage * availableAmperage)} (:540). */
    @Shadow
    protected long availableVoltage;
    @Shadow
    protected long availableAmperage;
    /** {@code ProcessingLogic.java:53-54}: {@code setMachine(machine, protectItems, protectFluids)} (:541). */
    @Shadow
    protected boolean protectItems;
    @Shadow
    protected boolean protectFluids;
    /** {@code ProcessingLogic.java:44}: {@code setMaxParallel(maxParallel)} (:543) - the figure our settlement replaces. */
    @Shadow
    protected int maxParallel;
    /** {@code ProcessingLogic.java:48}: {@code setEUtModifier(euModifier)} (:544). */
    @Shadow
    protected double euModifier;
    /** {@code ProcessingLogic.java:46}: {@code enableBatchMode(batchSize)} (:545). */
    @Shadow protected gregtech.common.tileentities.machines.IDualInputInventoryWithPattern activeDualInv;
    @Shadow
    protected int batchSize;

    /**
     * Replaces the helper GregTech is about to build for this check, when and only when this mod owns the machine's
     * parallel ceiling.
     *
     * <p>The full descriptor is written out rather than the bare name: {@code validateAndCalculateRecipe} is
     * {@code private} and returns the {@code protected static} nested {@code CalculationResult}
     * ({@code ProcessingLogic.java:609}), whose binary name carries a {@code $}. A bare name would also resolve today, but
     * the descriptor is what fails loudly if a future GregTech changes the return type.</p>
     *
     * <p>{@code require = 1}: a call site that cannot be found must stop the start-up, because silently not raising the
     * ceiling is the bug this injection exists to prevent. The descriptor is spelled in full for exactly that reason.</p>
     */
    @Redirect(
        method = "validateAndCalculateRecipe(Lgregtech/api/util/GTRecipe;)Lgregtech/api/logic/ProcessingLogic$CalculationResult;",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/logic/ProcessingLogic;createParallelHelper(Lgregtech/api/util/GTRecipe;)Lgregtech/api/util/ParallelHelper;"),
        require = 1)
    private ParallelHelper pe$bigParallel(ProcessingLogic self, GTRecipe recipe) throws Throwable {
        // Not wrapped: a throw here is what GregTech itself would have thrown at this exact call, and swallowing it would
        // hide a broken host behind a helper of ours. See the class doc.
        // Cleared first, on every path: the duration floor reads this flag a few statements later to explain a machine
        // that got a longer batch without a raised ceiling, and a stale true would make it stay silent there.
        PeBigParallel.pe$markHelperReplaced(false);
        final ParallelHelper nativeHelper = ((PeGtProcessingLogicAccess) self).pe$nativeParallelHelper(recipe);
        try {
            if (!GTHatchConfig.enabled()) return nativeHelper;
            // One lookup, and nothing at all while the switch is off: see PeBigParallel.hostFor.
            final MTEHatchProjectEBase parallelHost = PeBigParallel.hostFor(machine);
            final MTEHatchProjectEBase collapseHost = PeBigParallel.moduleHost(machine,
                moze_intel.projecte.integration.gt.HatchRole.PROBABILITY_COLLAPSE);
            final MTEHatchProjectEBase certainHost = PeBigParallel.moduleHost(machine,
                moze_intel.projecte.integration.gt.HatchRole.MULTIVERSE_COLLAPSE);
            final MTEHatchProjectEBase host = parallelHost != null ? parallelHost
                : certainHost != null ? certainHost : collapseHost;
            if (host == null) return nativeHelper;
            if (parallelHost instanceof moze_intel.projecte.integration.gt.MTEHatchPanGalactic
                && moze_intel.projecte.integration.gt.PeWirelessPrepayment.host(machine) != null) {
                final moze_intel.projecte.integration.gt.PeBigHelperPolicy policy =
                    (moze_intel.projecte.integration.gt.PeBigHelperPolicy) nativeHelper;
                if (policy.pe$bigSupported()
                    && (activeDualInv == null || activeDualInv instanceof
                        moze_intel.projecte.integration.gt.MTEHatchPatternInputPort.PatternSlot
                        || parallelHost.pe$stockingInputPortIfAny() != null
                            && parallelHost.pe$stockingInputPortIfAny().pe$ownsExposure(inputItems, inputFluids))
                    // The godforge family is judged by class literal inside this one call, not by a package prefix
                    // here: MTEBaseModule and its subclasses are ordinary multiblocks and are served like any other,
                    // except the Exotic module, whose products and EU are computed outside the helper - a narrowing
                    // about products, not about capability, and the reason it is a switch of its own. See
                    // PeBigParallel.pe$bigParallelAllowed and PE_EXOTIC_BIG_PARALLEL.
                    && PeBigParallel.pe$bigParallelAllowed(machine))
                    return new moze_intel.projecte.integration.gt.PeBigRecipeHelper(
                        (gregtech.api.metatileentity.implementations.MTEMultiBlockBase) machine,
                        moze_intel.projecte.integration.gt.PeWirelessPrepayment.host(machine), parallelHost,
                        nativeHelper, inputItems, inputFluids,
                        activeDualInv instanceof moze_intel.projecte.integration.gt.MTEHatchPatternInputPort.PatternSlot
                            ? (moze_intel.projecte.integration.gt.MTEHatchPatternInputPort.PatternSlot) activeDualInv : null);
                return moze_intel.projecte.integration.gt.PeUnsupportedBigHelper.pe$degrade(
                    nativeHelper, machine, "policyGate");
            }
            if (nativeHelper.getClass() != ParallelHelper.class
                || ((moze_intel.projecte.integration.gt.PeNativeOutputPolicy) nativeHelper).pe$hasNativeOutputPolicy()
                || machine instanceof gregtech.common.tileentities.machines.multi.MTEPlasmaForge
                || machine.getClass().getName().equals(
                    "com.Nxer.TwistSpaceTechnology.common.modularizedMachine.MM_DimensionallyTranscendentMatterPlasmaForgePrototypeMK2")) {
                // The host built its own helper: its recipe adjustment and its own output calculation are inside that
                // object, and replacing it would discard them. Kept, and said out loud.
                if (parallelHost != null) nativeHelper.setMaxParallel(PeBigParallel.ceiling(parallelHost, maxParallel));
                PeBigParallel.note(
                    "machineOverride",
                    "preserved custom helper and applied tier ceiling: " + nativeHelper.getClass().getName());
                return nativeHelper;
            }
            // One call site, one helper: the collapse variant is a subclass of the same thing and is chosen here rather
            // than by a second @Redirect, so a machine can never end up with two helpers or with both policies at once.
            final int ceiling = parallelHost == null ? maxParallel : PeBigParallel.ceiling(parallelHost, maxParallel);
            final PeBigParallelHelper helper = certainHost != null
                ? new moze_intel.projecte.integration.gt.PeCertainOutputHelper(host, ceiling)
                : collapseHost != null
                    ? new PeChanceCollapseHelper(host, ceiling, protectItems || protectFluids)
                    : new PeBigParallelHelper(host, ceiling);
            // Field for field the body of ProcessingLogic.createParallelHelper (:537-547). Anything added there later is a
            // behaviour difference between this class and GregTech's, which is why the ten lines are transcribed rather
            // than remembered.
            helper.setRecipe(recipe);
            helper.setItemInputs(inputItems);
            helper.setFluidInputs(inputFluids);
            helper.setAvailableEUt(availableVoltage * availableAmperage);
            helper.setMachine(machine, protectItems, protectFluids);
            helper.setRecipeLocked(recipeLockableMachine, isRecipeLocked);
            // The recipe has already been selected by ProcessingLogic. Exact batches must use our input calculator
            // even when GT has a cached SingleRecipeCheck, otherwise it consumes a non-integral batch first.
            if (collapseHost != null && certainHost == null) helper.setRecipeLocked(null, false);
            helper.setMaxParallel(maxParallel);
            helper.setEUtModifier(euModifier);
            helper.enableBatchMode(collapseHost != null && certainHost == null ? 1 : batchSize);
            helper.setConsumption(true);
            helper.setOutputCalculation(true);
            PeBigParallel.pe$markHelperReplaced(true);
            PeBigParallel.note(
                "selected",
                "helper selected for " + machineName() + " (maxParallel was " + maxParallel + ", ceiling "
                    + ceiling + ", power " + PeBigParallel.power() + ")");
            return helper;
        } catch (Throwable t) {
            PEDiagnostics.note("bigParallel.redirect", t);
            if (PeBigParallel.hostFor(machine) instanceof moze_intel.projecte.integration.gt.MTEHatchPanGalactic
                && moze_intel.projecte.integration.gt.PeWirelessPrepayment.host(machine) != null)
                return moze_intel.projecte.integration.gt.PeUnsupportedBigHelper.pe$degrade(
                    nativeHelper, machine, "throwable");
            return nativeHelper;
        }
    }

    /** Read only, and guarded: a diagnostic must not be able to stop the recipe check it describes. */
    private String machineName() {
        try {
            return machine == null ? "none" : String.valueOf(machine.getClass().getName());
        } catch (Throwable ignored) {
            return "<unavailable>";
        }
    }
}
