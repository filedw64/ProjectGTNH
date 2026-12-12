package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.common.tileentities.machines.IDualInputHatch;
import moze_intel.projecte.integration.gt.MTEHatchStockingInputPort;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * The one line this mod adds to GregTech's recipe loop: role 3's exposure window, around every recipe check of every
 * multiblock.
 *
 * <p><b>Why the hook is needed at all, with the line numbers.</b> {@code MTEMultiBlockBase.startRecipeProcessing}
 * (:1904-1917) and {@code endRecipeProcessing} (:1925-1936) walk {@code mInputBusses} and {@code mInputHatches} and call
 * {@code IRecipeProcessingAwareHatch} on those; {@code mDualInputHatches} is only <em>pruned</em> there (:1905) and never
 * asked anything. That is the pair GT's own ME stocking bus is paid through ({@code MTEHatchInputBusME}
 * {@code startRecipeProcessing} :563-567, {@code endRecipeProcessing} :605-643), so a dual input hatch - the only family
 * this mod's block can be collected as, {@code addToMachineList} :1946-1952 - has no settlement point of its own. The one
 * hook it does get, {@code justUpdated()} (:700-703), is polled <em>before</em> the check and cannot report what the check
 * consumed.</p>
 *
 * <p><b>What is injected.</b> One {@code HEAD} call in each of the two methods, full descriptors
 * ({@code startRecipeProcessing()V} / {@code endRecipeProcessing()V}): neither method has an overload in this GT version, and
 * spelling the descriptor out is a rule of this tree after a name-only match bound to {@code MTEChemicalPlant}'s
 * {@code addToMachineList(IGregTechTileEntity)} overload and took the game down at start-up. {@code require = 1}: if GT
 * ever renames or reshapes either method, start-up fails loudly instead of silently not charging.</p>
 *
 * <p><b>Why {@code HEAD} and not {@code TAIL}, for the end hook in particular.</b> The shipped precedent this shape copies -
 * SNL's {@code MixinMTEMultiBlockBaseRecipeProcessing} - hangs both handlers on {@code HEAD} too. The technical reason is
 * the ordering at the end of a check: GT's own body finishes with
 * {@code setResultIfFailure(aware.endRecipeProcessing(this))} over hatches this mod does not own and cannot assume are
 * exception free (:1928 and :1933). A {@code TAIL} handler would simply never run if one of them threw, and the settlement
 * - whose whole point is to charge what GregTech consumed, and to stop the machine when the network cannot pay - would be
 * left to the fallback tick in {@code MTEHatchStockingInputPort.pe$tick}, which has no machine at hand to stop. At
 * {@code HEAD} the charge is settled, and the machine stopped, before GT's loop is entered. The result set here is not lost
 * either: the property is already {@code this.checkRecipeResult} when {@code checkRecipe()} reaches
 * {@code endRecipeProcessing()} (:690-691), and {@code setResultIfFailure} only ever overwrites a failure with a failure,
 * so the recipe cannot start on an unpaid window.</p>

 * <p><b>The guard, and why every other machine is untouched.</b> The body walks {@code mDualInputHatches} - the list GT
 * itself settled before this injection runs, i.e. already pruned of invalid entries (:1905) - and only reacts to a member
 * that is an {@link MTEHatchStockingInputPort.PEStockingRecipeHook}. That interface is declared by this mod and implemented
 * by exactly one class ({@code MTEHatchProjectEBase}), so another mod's {@code IDualInputHatch}, a machine without a
 * stocking role, and a machine with no dual input hatch at all all fall straight through: no field is written, no network is
 * queried, and the only cost is iterating a list GT has just iterated itself.</p>
 *
 * <p><b>Never fatal.</b> Both bodies are wrapped: an escaping {@code Throwable} leaves one {@code [PEDiag]} line
 * ({@link PEDiagnostics}) and the recipe check runs as if this mod were not installed. That direction is the safe one: a
 * window that never opened exposes nothing, and a role that exposes nothing makes the machine see no input rather than free
 * input.</p>
 *
 * <p><b>Why this file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}.</b> GTNHGradle hard
 * codes the jar manifest to the single config {@code mixins.<modId>.json}, whose {@code package} is
 * {@code moze_intel.projecte.mixins.ae2}; Mixin resolves an entry of that config's {@code mixins} array by plain
 * concatenation {@code package + name}. The class declares that package so it is actually applied, and is registered through
 * {@code AEMixinPlugin.getMixins()} - the additive list that does not need the frozen {@code mixins} array edited.</p>
 */
@Mixin(value = MTEMultiBlockBase.class, remap = false)
public abstract class PeGtMultiBlockStockingMixin {

    /** {@code MTEMultiBlockBase.java:201}, {@code public ArrayList<IDualInputHatch> mDualInputHatches}. */
    @Shadow
    public ArrayList<IDualInputHatch> mDualInputHatches;

    /**
     * {@code MTEMultiBlockBase.java:185}, {@code protected CheckRecipeResult checkRecipeResult}.
     *
     * <p><b>Why this field is read and not asked for.</b> The settlement has to know whether the check it is closing found a
     * recipe: that is the "this group did its job" half of role 3's rotation rule, and the port has no way to learn it - a
     * dual input hatch is never told the machine's result, and reflecting it back out of the controller would be a guess at
     * a name instead of the field the ordering guarantees. {@code checkRecipe()} (:681-694) writes exactly this field with
     * the result of {@code checkProcessing()} at :690, <em>then</em> calls {@code endRecipeProcessing()} at :691 - so at the
     * head of the method this mod hooks, the field holds the result of the check that is being closed.</p>
     *
     * <p>The field is only ever read here; the write GT does afterwards ({@code setResultIfFailure}, :1919-1923) is the
     * machine's own and can still turn a success into a failure after this handler ran. That direction is harmless for the
     * rotation: a group that consumed and then failed to be paid is rotated on the success rule, and the machine is stopped
     * by the failure result either way.</p>
     */
    @Shadow
    protected CheckRecipeResult checkRecipeResult;

    /** Opens the exposure window of every stocking role member before GT's own hatches are asked anything. */
    @Inject(method = "startRecipeProcessing()V", at = @At("HEAD"), require = 1)
    private void pe$stockingBegin(CallbackInfo ci) {
        try {
            final ArrayList<IDualInputHatch> hatches = mDualInputHatches;
            if (hatches == null || hatches.isEmpty()) return;
            for (IDualInputHatch hatch : hatches) {
                if (hatch instanceof MTEHatchStockingInputPort.PEStockingRecipeHook hook) {
                    hook.pe$beginRecipe();
                }
            }
        } catch (Throwable t) {
            // Nothing was exposed for the member that failed, which makes the machine see no input - never free input.
            PEDiagnostics.note("stocking.begin", t);
        }
    }

    /**
     * Charges the network for what the check consumed, hands the member the result of that check so it can rotate its group
     * cursor, and applies a failure result when the charge cannot be paid - the machine is stopped inside that result's
     * handler, because {@code checkProcessing()} has already written {@code mMaxProgresstime} (:986) and the machine would
     * otherwise run a recipe nobody paid for.
     *
     * <p>The success flag is read once, before the loop, from {@link #checkRecipeResult} - the field
     * {@code checkRecipe()} has just written for this very check (see that field's doc). The member's own answer
     * ({@link MTEHatchStockingInputPort.PEStockingRecipeHook#pe$endRecipe}) is unaffected by it; the flag only decides
     * whether the group cursor moves afterwards.</p>
     */
    @Inject(method = "endRecipeProcessing()V", at = @At("HEAD"), require = 1)
    private void pe$stockingEnd(CallbackInfo ci) {
        try {
            final ArrayList<IDualInputHatch> hatches = mDualInputHatches;
            if (hatches == null || hatches.isEmpty()) return;
            final MTEMultiBlockBase controller = (MTEMultiBlockBase) (Object) this;
            // Read once, before the loop: every member settles against the same check, and the field cannot move inside
            // the loop - only a member that comes after this one could write it, and that write is GT's failure handling.
            final boolean succeeded = checkRecipeResult != null && checkRecipeResult.wasSuccessful();
            for (IDualInputHatch hatch : hatches) {
                if (hatch instanceof MTEHatchStockingInputPort.PEStockingRecipeHook hook) {
                    final CheckRecipeResult result = hook.pe$endRecipe(controller, succeeded);
                    if (result != null) controller.setResultIfFailure(result);
                }
            }
        } catch (Throwable t) {
            PEDiagnostics.note("stocking.end", t);
        }
    }
}
