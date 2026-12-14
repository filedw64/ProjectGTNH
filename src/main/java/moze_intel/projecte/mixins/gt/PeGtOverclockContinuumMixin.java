package moze_intel.projecte.mixins.ae2;

import java.util.function.Supplier;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.util.GTUtility;
import gregtech.api.util.OverclockCalculator;
import moze_intel.projecte.integration.gt.PeContinuum;
import moze_intel.projecte.integration.gt.PeContinuumCalculator;
import moze_intel.projecte.integration.gt.PeContinuumOverclockMath;

/**
 * Role 60's plumbing: the flag on GregTech's calculator, and the two host methods that carry the stair-step coefficients.
 *
 * <p><b>Why these two methods and not three call sites.</b> Every machine of the pack that overclocks - the blast furnace,
 * the Godforge smelting module ({@code MTESmeltingModule.java:130-137}), GT++, GoodGenerator, TecTech - builds one
 * {@link OverclockCalculator} and settles through it: {@code ProcessingLogic:443}, {@code ParallelHelper:397} (the heat
 * discount for the actual EU/t), {@code ParallelHelper:426} (the sub-tick multiplier). Patching the calculator is
 * therefore one patch that covers the whole ecosystem, including machines this project has never heard of, while patching
 * machines would be a list that goes stale with the next addon. Those two methods are also the only places the
 * coefficients are computed - the host has no third copy.</p>
 *
 * <p><b>Where the numbers come from.</b> Only the plumbing is here: which fields the host reads and which it writes. The
 * formulas - the curve, the two splits, the power ceiling - are pure functions in
 * {@link PeContinuumOverclockMath}, which is what lets a unit test prove them without a game
 * ({@code PeContinuumRoleTest}). The host's own terms are gathered exactly as the host gathers them, in its order, so a
 * machine's numbers only move where the row documents they do.</p>
 *
 * <p><b>The flag, and where it comes from.</b> The calculator cannot resolve the row itself: it knows the recipe and the
 * machine's voltage, not the machine. {@code PeGtCelestialOverclockMixin} resolves the grade once per recipe check on the
 * {@code ProcessingLogic} side - the one frame that holds both the machine and the calculator - and parks it here through
 * {@link PeContinuumCalculator}. A grade of {@link PeContinuumCalculator#GRADE_OFF}, which is every calculator that was
 * never marked, makes both injections return immediately: the host's arithmetic runs untouched.</p>
 *
 * <p><b>What is deliberately left alone.</b> {@code laserOC} machines keep the host's own slice-by-slice arithmetic: their
 * overclock is not a single ratio but a loop of per-slice multipliers ({@code OverclockCalculator:353-386}), so "the same
 * formula without the floor" is not a well-defined change for them and a wrong one would stay invisible until a laser
 * machine mis-charged a batch. {@code calculateMultiplierUnderOneTick} is left alone for the smaller version of the same
 * reason: it runs only for durations already below a tick, where the host's own correction ({@code :489-501}) is what
 * keeps the batch honest.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config ({@code mixins.ProjectE.json}) can reach - the same note as
 * {@code PeGtDieselEngineMixin}. Registered in {@code AEMixinPlugin.getMixins()}.</p>
 */
@Mixin(value = OverclockCalculator.class, remap = false)
public abstract class PeGtOverclockContinuumMixin implements PeContinuumCalculator {

    // ---------------------------------------------------------------- the flag
    /**
     * The grade this calculator was marked with ({@link PeContinuum#mark}), {@link PeContinuumCalculator#GRADE_OFF}
     * until then. {@code @Unique} keeps the name out of the host class as far as any other mixin is concerned; the
     * interface's two methods are the only way in or out of it.
     */
    @Unique
    private int pe$continuumGrade = PeContinuumCalculator.GRADE_OFF;

    @Override
    public int pe$continuumGrade() {
        return pe$continuumGrade;
    }

    @Override
    public void pe$setContinuumGrade(int grade) {
        pe$continuumGrade = grade;
    }

    // ---------------------------------------------------------------- the host's terms, read as they are
    // One @Shadow per field the host's own calculateOverclock reads before it floors anything; the types are the ones
    // declared in OverclockCalculator:11-72 and a mismatch here is a mixin apply error, not a silent zero.

    @Shadow
    protected long recipeEUt;
    @Shadow
    protected long machineVoltage;
    @Shadow
    protected long machineAmperage;
    @Shadow
    protected int duration;
    @Shadow
    protected Supplier<Double> durationUnderOneTickSupplier;
    @Shadow
    protected int parallel;
    @Shadow
    protected double eutModifier;
    @Shadow
    protected double durationModifier;
    @Shadow
    protected double eutIncreasePerOC;
    @Shadow
    protected double durationDecreasePerOC;
    @Shadow
    protected boolean laserOC;
    @Shadow
    protected boolean amperageOC;
    @Shadow
    protected int maxOverclocks;
    @Shadow
    protected int overclocks;
    @Shadow
    protected boolean noOverclock;
    @Shadow
    protected int currentParallel;
    @Shadow
    protected int recipeHeat;
    @Shadow
    protected int machineHeat;
    @Shadow
    protected boolean heatOC;
    @Shadow
    protected boolean heatDiscount;
    @Shadow
    protected double heatDiscountExponent;
    @Shadow
    protected int calculatedDuration;
    @Shadow
    protected long calculatedConsumption;

    /**
     * The host's own heat discount, now answered by the first conversion; the two injections meet on the same method so
     * {@code calculateOverclock}'s recipe power and {@code ParallelHelper}'s EU/t read one number.
     */
    @Shadow
    public abstract double calculateHeatDiscountMultiplier();

    // ---------------------------------------------------------------- conversion 1: the heat discount
    /**
     * {@code base^(deltaK/900)} instead of {@code base^floor(deltaK/900)} - the line the row was written for: the blast
     * furnace's "reduces EU usage by 5% every 900K above the recipe requirement" becomes "by 0.0057% every 1K", the same
     * curve stated per kelvin. A pure gain between the steps (a furnace 450K over now pays 2.53% less instead of
     * nothing) and an identical number on them.
     *
     * <p>The base is read from the calculator, not from the class constant, so TecTech's smelting module - which hands in
     * {@code getHeatEnergyDiscount()} as its own per-step multiplier - keeps its own curve; only the step loses its
     * floor. {@code heatDiscount == false} (the entropic processor, every machine that never set the flag) and a recipe
     * whose heat is above the machine's both keep the host's answer of exactly 1.</p>
     */
    @Inject(method = "calculateHeatDiscountMultiplier", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$continuumHeatDiscount(CallbackInfoReturnable<Double> cir) {
        if (pe$continuumGrade < PeContinuum.GRADE_HEAT_DISCOUNT || !heatDiscount) return;
        final int deltaK = machineHeat - recipeHeat;
        if (deltaK <= 0) return;
        cir.setReturnValue(PeContinuumOverclockMath.heatDiscount(heatDiscountExponent, deltaK));
    }

    // ---------------------------------------------------------------- conversions 2 and 3: the overclocks
    /**
     * The host's whole {@code calculateOverclock} (:332-410), handed to {@link PeContinuumOverclockMath} with the
     * calculator's own terms - the same terms, in the same order, that the host would have read.
     *
     * <p>Grade 2 makes the heat share fractional while the count and the EU/t stay the host's; grade 3 makes the count
     * fractional as well, so the remainder of the machine's power is spent. Laser machines are left on the host's
     * arithmetic entirely (see the class doc).</p>
     */
    @Inject(method = "calculateOverclock", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$continuumOverclock(CallbackInfo ci) {
        if (pe$continuumGrade < PeContinuum.GRADE_HEAT_OVERCLOCK) return;
        if (laserOC) return;
        final PeContinuumOverclockMath.PeResult result = PeContinuumOverclockMath.apply(pe$terms(), pe$continuumGrade);
        ci.cancel();
        pe$settle(result);
    }

    /**
     * The host's terms, gathered exactly as {@code calculateOverclock} gathers them ({@code :334-343}), into the plain
     * carrier the pure math reads.
     */
    private PeContinuumOverclockMath.PeTerms pe$terms() {
        final PeContinuumOverclockMath.PeTerms terms = new PeContinuumOverclockMath.PeTerms();
        terms.baseDuration = durationUnderOneTickSupplier != null ? durationUnderOneTickSupplier.get()
            : this.duration * durationModifier;
        // The host's first statement (:338): the parallel actually used by this check, so a later reader sees the batch
        // it settled rather than the ceiling it was given.
        currentParallel = Math.max(currentParallel, parallel);
        terms.recipePower = recipeEUt * parallel * eutModifier * calculateHeatDiscountMultiplier();
        terms.machinePower = machineVoltage * (amperageOC ? machineAmperage : Math.min(machineAmperage, parallel));
        terms.eutIncreasePerOC = eutIncreasePerOC;
        terms.durationDecreasePerOC = durationDecreasePerOC;
        terms.heatOC = heatOC;
        terms.noOverclock = noOverclock;
        terms.amperageOC = amperageOC;
        terms.maxOverclocks = maxOverclocks;
        terms.recipeHeat = recipeHeat;
        terms.machineHeat = machineHeat;
        // The host's voltage ceiling (:392-396), computed by the host's own helpers so the tiers are the ones it counts.
        terms.voltageTierMachine = (int) Math.max(GTUtility.log4ceil(machineVoltage / 8), 1);
        terms.voltageTierRecipe = (int) Math.max(GTUtility.log4ceil(recipeEUt / 8), 1);
        return terms;
    }

    /** Writes the pure math's answer into the host's three result fields. */
    private void pe$settle(PeContinuumOverclockMath.PeResult result) {
        overclocks = result.overclocks;
        calculatedConsumption = result.consumption;
        calculatedDuration = result.duration;
    }
}
