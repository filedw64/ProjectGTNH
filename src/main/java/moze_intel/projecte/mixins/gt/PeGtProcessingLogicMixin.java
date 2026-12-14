package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.metatileentity.implementations.MTEExtendedPowerMultiBlockBase;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.OverclockCalculator;
import gregtech.api.util.ParallelHelper;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeBigParallelDuration;
import moze_intel.projecte.integration.gt.PePcbHost;
import moze_intel.projecte.integration.gt.PEMaintenanceDuration;

/**
 * The one place this mod changes a recipe duration: role 8 of the hatch line shortens the host machine's recipe, and this
 * injection is where the number GregTech computed is replaced. The celestial tier's <em>lock</em> is different from the
 * percentage: it dictates the time, so it also dictates what that time costs, and the second injection in this class is
 * where the EU/t is set to match.
 *
 * <p><b>Target.</b> {@code gregtech/api/logic/ProcessingLogic.java}:{@code applyRecipe} :459-493. The value to change is
 * the local {@code finalDuration} which :478 stores ({@code double finalDuration = calculateDuration(recipe, helper,
 * calculator)}), because everything downstream reads it and nothing else: the {@code Integer.MAX_VALUE} guard at :479-481
 * runs on it, and :482 truncates it into the {@code duration} field that {@code getDuration()} (:590-592) hands to
 * {@code MTEMultiBlockBase.java:986}. Changing the local therefore changes the recipe the machine actually runs, and
 * changes it <em>before</em> the overflow guard rather than after it.</p>
 *
 * <p><b>Why {@code @ModifyVariable} at {@code STORE} and not an injection at the end of the method.</b> At {@code RETURN}
 * the {@code int} truncation of :482 has already happened and the field is the only handle left, which is how a
 * percentage-only mod does it (SNL's {@code MixinProcessingLogic}, {@code @Inject(applyRecipe, TAIL)} with a
 * {@code @Shadow duration}); that shape cannot express "cap, never stretch" as exactly as the value GT is about to use,
 * and it would sit <em>after</em> the overflow guard. The local store has exactly one candidate in this method: it is the
 * only {@code double} local of {@code applyRecipe} (the method's other locals are {@code GTRecipe},
 * {@code ParallelHelper}, {@code OverclockCalculator}, {@code CheckRecipeResult} and one {@code long}), so the
 * injection point is unambiguous without a name-based discriminator - which matters, because a name-based one
 * ({@code name = "finalDuration"}) depends on a LocalVariableTable that a reobfuscated GregTech build does not owe us.</p>
 *
 * <p><b>Layering with other mods.</b> {@code ModifyVariable} handlers chain instead of replacing each other, so another
 * mod that also rewrites this value cooperates rather than conflicts; the order is the mixin priority order, and every
 * handler sees the value produced by the previous one. Two consequences worth stating: a factor-based mod applied before
 * this one is capped afterwards (our cap wins on the number we receive), and a cap-based mod applied before this one is
 * scaled afterwards (our percentage wins on the number we receive). There is no double-application by this class: the
 * arithmetic is derived from the incoming value in both directions, never from a stored "last duration".</p>
 *
 * <p><b>Why a second injection, and why at {@code RETURN}.</b> A lock that only replaced the duration would be free
 * energy on every machine: half the ticks, the same EU/t, half the EU. The charge has to travel with the time, so
 * {@code calculatedEut} - written by GT at :476, i.e. <em>before</em> the store this class edits - is rewritten to
 * {@code ceil(euNat * durNat / duration)} ({@link PEMaintenanceDuration#pe$conservedEut}) by
 * {@link ProcessingLogic#overwriteCalculatedEut(long)} (:314-315). That happens at {@code RETURN} for two reasons: the
 * duration is only final once the whole chain (lock, then {@code PeBigParallelDuration}'s floor) has run, and
 * {@code overwriteCalculatedEut} is the documented way in - no {@code @Shadow} field is added for it, so this class cannot
 * drift from that setter's semantics. The two injections are one decision: the store handler decides whether the lock is
 * on, what duration it dictates and what EU/t that duration costs, keeps the answer in the {@link #pe$lockEut} pair below,
 * and the return handler only applies it. Neither injection re-derives the other's answer.</p>
 *
 * <p><b>What the return handler refuses.</b> Three conditions, each of them a way to stay bit identical to GregTech:
 * a failed recipe (every early {@code return} of {@code applyRecipe}: {@code POWER_OVERFLOW} :469-471,
 * {@code DURATION_OVERFLOW} :472-474 and :479-481, and a failing {@code onRecipeStart} :484-487) changes nothing, because
 * a recipe that did not run has no duration to pay for; a recipe of a machine whose role 8 policy is not a lock never
 * reaches here at all ({@link #pe$lockEut} is left at {@code 0}); and a {@code calculatedEut} that no longer equals the
 * one the store handler read - {@code onRecipeStart} runs in between and may overwrite it - is not ours to scale. No
 * fourth condition exists: every machine is charged alike, so a generator is scaled exactly like a consumer - its total
 * output is {@code lEUt * mMaxProgresstime} either way, and only the power it is paid at moves.</p>
 *
 * <p><b>Never lose the batch.</b> {@code MTEMultiBlockBase.postCheckRecipe} (:1178-1182) answers {@code POWER_OVERFLOW} to
 * a successful recipe whose EU/t exceeds an {@code int}, and that answer arrives after the inputs are consumed: an EU/t
 * this class produced could cost the player the whole batch. So the ceiling is read from the machine's own base class
 * ({@link PEMaintenanceDuration#pe$eutCap}) and a lock that would exceed it is widened until it fits
 * ({@link PEMaintenanceDuration#pe$lockDurationForCap}); when even the unchecked duration does not fit, nothing is scaled
 * and GregTech's own numbers stand. A shortened duration is therefore never combined with an unscaled EU/t, and an EU/t
 * above the ceiling is never set: those two are the failure modes this file exists to make impossible, not to report.</p>
 *
 * <p><b>Every machine, every recipe, and the guard that keeps it that way.</b> This handler runs for every recipe check of
 * every multiblock (and single block) that uses {@code ProcessingLogic}, so it must be answerable in one line for a machine
 * of another mod: {@link PEMaintenanceDuration#pe$scale} returns the value it was given unless the machine's
 * {@code mMaintenanceHatches} holds a functional {@code MTEHatchMaintenancePort} - a class only this mod can instantiate.
 * No port, no role switch, another mod's hatch, or a machine that is not an {@code MTEMultiBlockBase}: the very same
 * {@code double} comes back and GT's arithmetic is untouched. Nothing is cached, no field is added to
 * {@code ProcessingLogic}, and the {@code machine} field read here is the one GT set through
 * {@code ProcessingLogic.setMachine(IVoidable)} (:93).</p>
 *
 * <p><b>Never fatal.</b> Each step is wrapped: an escaping {@code Throwable} leaves the value GT computed in place and
 * leaves one {@code [PEDiag]} line (see {@link PEDiagnostics}); a duration or a power draw must never be able to stop a
 * server.</p>
 *
 * <p><b>Why this file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, and why it is
 * registered from the config plugin.</b> Same GTNHGradle constraint as every other file of this tree: the jar manifest
 * names exactly one config ({@code mixins.<modId>.json}) and that config's {@code package} is
 * {@code moze_intel.projecte.mixins.ae2}, so only that package is reachable. That config's {@code mixins} array is frozen
 * for this wave, so this class is contributed by {@code AEMixinPlugin.getMixins()} instead - the plugin is already
 * declared by the same config ({@code "plugin"}), and its list is exactly the mechanism for adding a mixin without
 * editing the array.</p>
 */
@Mixin(value = ProcessingLogic.class, remap = false)
public abstract class PeGtProcessingLogicMixin {

    /** {@code ProcessingLogic.java:38}, {@code protected IVoidable machine}; set once per machine through {@code setMachine} (:93). */
    @Shadow
    protected IVoidable machine;

    @Shadow
    public abstract long getCalculatedEut();

    @Shadow
    public abstract ProcessingLogic overwriteCalculatedEut(long calculatedEut);

    /**
     * The EU/t the lock decided on for the recipe being applied, or {@code 0} when this recipe keeps GregTech's number.
     * Written by the duration handler, read once and cleared by the return handler - one decision, carried across two
     * injection points of the same call.
     */
    @Unique
    private long pe$lockEut;

    /**
     * The {@code calculatedEut} {@link #pe$lockEut} was derived from: the return handler only overwrites that same value,
     * so a number another handler replaced in between is never scaled with this class's arithmetic.
     */
    @Unique
    private long pe$lockEutSource;

    /**
     * Replaces the duration GT is about to use, for machines that carry a maintenance port of this mod whose role is on.
     * No {@code require} member is passed on purpose: the config sets no {@code injectionErrorLevel}, so a store that
     * cannot be found is a hard failure at start-up by default - which is the honest answer, because silently not
     * shortening is the bug this line exists to prevent.
     */
    @ModifyVariable(method = "applyRecipe(Lgregtech/api/util/GTRecipe;Lgregtech/api/util/ParallelHelper;Lgregtech/api/util/OverclockCalculator;Lgregtech/api/recipe/check/CheckRecipeResult;)Lgregtech/api/recipe/check/CheckRecipeResult;", at = @At("STORE"))
    private double pe$maintenanceDuration(double finalDuration) {
        // No recipe may inherit the previous one's answer, and a lock that decides not to scale must leave nothing behind.
        pe$lockEut = 0L;
        pe$lockEutSource = 0L;
        // Which of the two policies applies is asked once, before the duration is written: "locked" and "what ticks" must
        // not be two independent answers (pe$lockTicks and pe$scale share one scan for that reason).
        int lockTicks = 0;
        try {
            lockTicks = PEMaintenanceDuration.pe$lockTicks(machine);
        } catch (Throwable t) {
            PEDiagnostics.note("duration.lockPolicy", t);
        }
        // Two transforms chain here, in this order and not the other: the maintenance hatch's percentage / lock first,
        // then the big parallel duration floor as a max(). The reasoning is in PeBigParallelDuration's class doc - the
        // multiplier is a penalty for a badly kept machine, the floor is the throughput the player configured, and a
        // penalty must not push the batch below it while the floor must not erase the penalty on a healthy one.
        // Each is guarded separately: a failure in one must not silently drop the other.
        double duration = finalDuration;
        if (lockTicks > 0) {
            // Exactly what PEMaintenanceDuration.pe$shorten answers for a locked tier, without a second scan of the list.
            duration = lockTicks;
        } else {
            try {
                duration = PEMaintenanceDuration.pe$scale(machine, duration);
            } catch (Throwable t) {
                PEDiagnostics.note("duration.scale", t);
            }
        }
        try {
            duration = PeBigParallelDuration.pe$floor(machine, duration);
        } catch (Throwable t) {
            PEDiagnostics.note("duration.floor", t);
        }
        // The lock's second half: the EU/t this duration has to be paid at, and the duration itself when the charge would
        // not fit the machine's ceiling and the lock has to be widened instead. Every machine goes through it, a generator
        // included: its payout is EU/t times duration too, so charging the natural total over the lock lowers the power it
        // is paid at and leaves its total energy where the recipe put it - no lock is worth more energy than the recipe.
        if (lockTicks > 0) duration = pe$lockedDuration(finalDuration, duration);
        return duration;
    }

    /**
     * The lock's second half: the EU/t that spends the natural recipe's total over the duration the duration handler just
     * chose, and that duration itself - widened when the charge would not fit the machine's ceiling. Kept as a separate
     * method so the whole EU decision reads in one place.
     *
     * <p>{@code durNat} is {@code finalDuration} - the number {@code calculateDuration} answered, GT's own natural
     * duration for this call - and not {@code calculator.getDuration()}. Those differ exactly when
     * {@code ParallelHelper.getDurationMultiplierDouble()} (:327-334) is not {@code 1}, i.e. in batch mode, and there the
     * multiplier is part of the duration the machine really runs, so charging against the calculator's value would
     * overcharge the batch by that factor. Going through the incoming local instead of calling {@code calculateDuration}
     * again also means an overridden {@code calculateDuration} is honoured once, not twice.</p>
     */
    @Unique
    private double pe$lockedDuration(double durNat, double duration) {
        try {
            final long euNat = getCalculatedEut();
            // A machine whose recipe costs nothing (a prepaid one) has nothing to conserve; Long.MAX_VALUE is the value GT
            // already refused at :469-471, so it cannot arrive here and is not this class's to reinterpret.
            if (euNat <= 0L || euNat == Long.MAX_VALUE) return duration;
            final long cap = PEMaintenanceDuration.pe$eutCap(machine instanceof MTEExtendedPowerMultiBlockBase);
            final double target = PEMaintenanceDuration.pe$lockDurationForCap(euNat, durNat, duration, cap);
            if (!(target > 0.0D)) {
                // Nothing fits: the unchecked recipe is over the ceiling too, so no lock can be charged at all. GregTech's
                // own numbers stand and its own POWER_OVERFLOW answers the recipe.
                PEDiagnostics.note(
                    "eut.lock.impossible",
                    new IllegalStateException(
                        "no duration fits cap=" + cap
                            + ": euNat="
                            + euNat
                            + " durNat="
                            + durNat
                            + " lock="
                            + duration));
                return duration;
            }
            if (target > duration) {
                PEDiagnostics.note(
                    "eut.lock.relaxed",
                    new IllegalStateException(
                        "lock widened from "
                            + duration
                            + " to "
                            + target
                            + " ticks to stay within cap="
                            + cap
                            + ": euNat="
                            + euNat
                            + " durNat="
                            + durNat));
            }
            pe$lockEut = PEMaintenanceDuration.pe$conservedEut(euNat, durNat, target);
            pe$lockEutSource = euNat;
            return target;
        } catch (Throwable t) {
            pe$lockEut = 0L;
            PEDiagnostics.note("eut.lock", t);
            return duration;
        }
    }

    /**
     * Charges the locked recipe at the EU/t the duration handler computed. Runs at every {@code RETURN} of
     * {@code applyRecipe}, including the four failure ones, which is why the first two statements exist.
     */
    @Inject(method = "applyRecipe(Lgregtech/api/util/GTRecipe;Lgregtech/api/util/ParallelHelper;Lgregtech/api/util/OverclockCalculator;Lgregtech/api/recipe/check/CheckRecipeResult;)Lgregtech/api/recipe/check/CheckRecipeResult;", at = @At("RETURN"))
    private void pe$applyLockedEut(GTRecipe recipe, ParallelHelper helper, OverclockCalculator calculator,
        CheckRecipeResult result, CallbackInfoReturnable<CheckRecipeResult> cir) {
        final long eut = pe$lockEut;
        final long source = pe$lockEutSource;
        // One shot: whatever this call decides is spent here, so a later exception inside GT cannot leave it to be applied
        // to the next recipe of the same machine.
        pe$lockEut = 0L;
        pe$lockEutSource = 0L;
        if (eut <= 0L) return;
        try {
            final CheckRecipeResult returned = cir.getReturnValue();
            // A recipe that did not run pays nothing: every failure path of applyRecipe must stay bit identical.
            if (returned == null || !returned.wasSuccessful()) return;
            // onRecipeStart (:484) runs between the store handler and this point: a value it replaced is not the one this
            // class scaled, and scaling it would charge a number nobody computed.
            if (getCalculatedEut() != source) return;
            overwriteCalculatedEut(eut);
        } catch (Throwable t) {
            PEDiagnostics.note("eut.lock.apply", t);
        }
    }

    // --- the PCB fluid report: the one refusal GregTech cannot name -----------------------------------------------------

    /**
     * <b>Clears the record of the previous recipe check.</b> The text a player reads after a failed check is a
     * {@link CheckRecipeResult}, and the PCB surcharge lives outside the recipe, so the only place that knows the batch was
     * refused for a missing fluid is {@link PePcbHost#pe$treatmentLimit}. It records there and this pair of injections is
     * what carries the record in and out of {@code process()}: head clears, return consumes. Without the head clear a check
     * that failed earlier than the parallel calculation - a machine with no recipe at all - would answer with the previous
     * check's reason.
     *
     * <p>Nothing else in this class is touched: a machine that is not an {@code MTEMultiBlockBase} returns before the record
     * is even asked for, and a check that recorded nothing (the normal case, every machine in the game) is bit identical to
     * GregTech.</p>
     */
    @Inject(method = "process", at = @At("HEAD"), require = 1)
    private void pe$clearPcbFluidGap(CallbackInfoReturnable<CheckRecipeResult> cir) {
        try {
            PePcbHost.pe$beginFluidGap();
        } catch (Throwable t) {
            PEDiagnostics.note("pcb.fluidgap.begin", t);
        }
    }

    /**
     * <b>Replaces the parallel-zero answer of a PCB factory with the fluid that caused it.</b>
     * {@code ParallelHelper:497-499} answers {@code INTERNAL_ERROR} whenever the parallel calculator returns zero, and
     * {@code MTEPCBFactory} reaches that path when its surcharge cannot be paid - a machine missing only a fluid then reports
     * "internal error" and nothing else. GregTech's own input gate ({@code ProcessingLogic:388-392}) never checks the
     * surcharge, so this is the only place the reason can surface.
     *
     * <p>Three conditions, each a way to leave GregTech's answer alone: the record names another machine (or none), the
     * check succeeded (a failed batch extension still leaves the primary batch running), or the result is a success object.
     * The record is consumed either way, so it can never answer for a later check.</p>
     */
    @Inject(method = "process", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$reportPcbFluidGap(CallbackInfoReturnable<CheckRecipeResult> cir) {
        try {
            if (!(machine instanceof MTEMultiBlockBase)) return;
            final String key = PePcbHost.pe$takeFluidGap((MTEMultiBlockBase) machine);
            if (key == null) return;
            final CheckRecipeResult returned = cir.getReturnValue();
            if (returned != null && returned.wasSuccessful()) return;
            cir.setReturnValue(SimpleCheckRecipeResult.ofFailure(key));
        } catch (Throwable t) {
            PEDiagnostics.note("pcb.fluidgap.report", t);
        }
    }
}
