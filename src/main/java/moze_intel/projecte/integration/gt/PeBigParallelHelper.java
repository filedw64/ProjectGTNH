package moze_intel.projecte.integration.gt;

import java.math.BigInteger;

import net.minecraft.item.ItemStack;

import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.util.ParallelHelper;

/**
 * <b>This mod's parallel helper.</b> One object per recipe check, returned by the injected call site of
 * {@code ProcessingLogic.validateAndCalculateRecipe} only when {@link PeBigParallel#hostFor} found a block of this mod
 * whose {@link HatchRole#INFINITE_PARALLEL} row is on; every other check keeps the object GregTech's own
 * {@code createParallelHelper} produced.
 *
 * <p><b>What is ours and what stays the parent's.</b> Exactly one thing is replaced - the settlement of the <em>upper
 * bound</em> on parallels, which is the single {@code protected int maxParallel} field. Everything else runs
 * {@code ParallelHelper.determineParallel()} unchanged: the overclock calculator setup, the heat discount, the
 * insufficient-power and insufficient-voltage answers, the sub-tick overclock multiplier, batch mode, void protection, the
 * single-recipe checker, the one and only {@code inputConsumer.consume} call, the output materialisation and the
 * {@code MAX_BATCH_MODE_TICK_TIME} fold. That is the whole reason this class is a subclass rather than a copy: the
 * arithmetic that decides what a batch costs is GregTech's, and there is no second implementation of it in this tree to
 * drift away from it.</p>
 *
 * <p><b>Zero copy, by construction.</b> {@code determineParallel} is called exactly once per helper ({@code build()},
 * {@code ParallelHelper.java:302-312}), and it is the parent's body that runs the consumption
 * ({@code :479-495}, one call of {@code inputConsumer.consume(recipe, currentParallel, ...)}). Raising {@code maxParallel}
 * before that body runs changes only which candidate numbers the parent evaluates; it cannot add a second consumption,
 * because no part of this class ever calls {@code consume} itself. The identity the brief asks for is therefore
 * <em>debit = P x per-input, once</em>, with P decided by the parent from the raised ceiling - and the failure modes
 * (input short, EU short, void protection full, duration overflow) are the parent's own early returns, each of which
 * happens before or instead of the consumption call, exactly as they do without this class.</p>
 *
 * <h2>Where the size of the products is decided</h2>
 *
 * <p>Not here, and not in {@link #determineParallel()}. The output step has exactly one entry point,
 * {@link #pe$installOutputPolicy()}, called as the first statement of the settlement; what it installs is GregTech's own
 * two setters - {@code setMaxParallelCalculator} ({@code ParallelHelper.java:285-288}, read by the parallel settlement at
 * :481 and by the batch extension at :515-517) and {@code setCustomItemOutputCalculation} (:267-270, whose function
 * replaces the whole random path at :547-550 and returns before :553-563 is ever reached). Using the setters rather than an
 * override of {@code calculateItemOutputs} is what makes the future policy free of any "clear the materialised output"
 * step: a batch whose products are computed exactly never produces a second copy that could be counted twice.</p>
 *
 * <p>{@link #pe$installOutputPolicy()} installs nothing today, so the output behaviour of this phase is GregTech's own,
 * byte for byte: {@code GTRecipe.mChances} is read exactly as it is read without this class in the way, and no field of
 * this class is consulted by the parent's output step.</p>
 *
 * <h2>TODO(probability-collapse) - the planned second role, in the same file, after phase 2</h2>
 *
 * <p>An integer-exact scaling of chanced outputs: round the settled parallel count <b>down</b> to a multiple of
 * {@code L = lcm(10000 / gcd(c_i, 10000))} and emit {@code stackSize_i * k * j_i} with {@code k = P/L} and
 * {@code j_i = c_i * L / 10000}. The facts that shape the body, so they are not re-derived from scratch:</p>
 * <ul>
 * <li><b>No cap is needed.</b> Every {@code d_i = 10000 / gcd(c_i, 10000)} divides 10000, and the divisor grid of 10000 is
 * closed under {@code lcm}, so {@code L <= 10000} always. There is therefore no ceiling constant here to tune, and the
 * invariant to assert is {@code 10000 % L == 0} - a value that did not divide 10000 would mean the solver is wrong, not
 * that the recipe is too odd.</li>
 * <li><b>One rounding point.</b> {@code P_used = P - P % L} is computed in the parallel calculator and the output function
 * must use that same number; rounding again in the output step would let the two disagree.</li>
 * <li><b>The recipe-locked path bypasses the calculator</b> ({@code ParallelHelper.java:478-479} reads
 * {@code SingleRecipeCheck.checkRecipeInputs} instead), so {@code P % L != 0} is reachable: that case must fall back to
 * GregTech's random path and say so in one line. It must never be silent.</li>
 * <li><b>Void protection and this policy exclude each other.</b> {@code VoidProtectionHelper.java:299} reserves
 * {@code stackSize * ceil(chance/10000)} per parallel, i.e. any chance above zero counts as at least one item per
 * parallel, while a collapsed batch of 10000 parallels emits one. A host with void protection on will therefore almost
 * never start. This is documented and left alone: changing {@code VoidProtectionHelper} would change what void protection
 * means for every machine in the game.</li>
 * <li><b>{@code P_used == 0} needs its own answer.</b> GregTech reports {@code INTERNAL_ERROR} at :497-500 for a batch of
 * zero parallels, which says nothing useful about a recipe whose {@code L} exceeds the affordable P. That one site is the
 * only place the plan permits a second mixin, with its own result text naming {@code L} and the current {@code P_max}.</li>
 * <li><b>Only items carry a chance.</b> In this version {@code mChances} covers item outputs alone, so
 * {@code setCustomItemOutputCalculation} is the whole mechanism and the fluid side needs no policy at all.</li>
 * <li><b>Nothing is persisted.</b> {@code P_used} is a pure function of (recipe, {@code P_max}, {@code L}), so every batch
 * is integer-exact and the sum is exactly the expectation; no ledger crosses a save.</li>
 * </ul>
 *
 * <p><b>The numbers a test reads.</b> {@link #pe$report()} prints one line per settled check with the exact parallels, the
 * EU per tick, the duration and the <em>total</em> EU as a {@code BigInteger} - {@code eu x duration} overflows a
 * {@code long} long before the {@code int} ceiling does, so the product is computed in the wide type and printed as text.
 * That line, and not an assertion inside a hot path, is how acceptance (b) is proved: an operator runs a batch and reads
 * the parallels off the log.</p>
 */
public class PeBigParallelHelper extends ParallelHelper {

    /** The block whose {@link HatchRole#INFINITE_PARALLEL} row asked for this helper; never {@code null} when built. */
    private final MTEHatchProjectEBase pe$host;
    /** The ceiling in parallels, as {@link PeBigParallel#ceiling()} answered it at construction time. */
    private final int pe$ceiling;
    /** The settled parallel count in the wide type; mirrors {@link #getCurrentParallel()} today and carries phase 2. */
    private BigInteger pe$parallels = BigInteger.ZERO;

    public PeBigParallelHelper(MTEHatchProjectEBase host, int ceiling) {
        this.pe$host = host;
        this.pe$ceiling = ceiling;
    }

    /** The block that owns this check, for a caller that wants to report who decided. */
    public MTEHatchProjectEBase pe$host() {
        return pe$host;
    }

    /** The settled parallel count in the wide type; {@link BigInteger#ZERO} until the parent has run. */
    public BigInteger pe$parallels() {
        return pe$parallels;
    }

    /**
     * The single output-policy entry point, run before the settlement because the setters it will use are read <em>by</em>
     * the settlement.
     *
     * <p>Empty today. TODO(probability-collapse): install {@code setMaxParallelCalculator} (the rounded parallel count
     * {@code P - P % L}) and {@code setCustomItemOutputCalculation} (the exact amounts) here, read {@code L} off the
     * recipe's {@code mChances}, fall back to the parent's own behaviour with one line when {@code 10000 % L != 0} or when
     * the check turns out to be recipe-locked. Nothing outside this method and the two setters has to change, which is the
     * property this seam exists to guarantee.</p>
     */
    protected void pe$installOutputPolicy() {
        // Intentionally empty: this phase's products are GregTech's own.
    }

    /**
     * Ours: the upper bound and the output policy hook. Then the parent's: everything else.
     *
     * <p>{@code maxParallel} arrives from {@code ProcessingLogic.createParallelHelper}'s {@code setMaxParallel(maxParallel)}
     * - the machine's own {@code getTrueParallel()}, or the figure its {@code maxParallelSupplier} just produced. Raising
     * it here is the entire feature, and it can only ever widen the parent's search: the parent still takes the
     * <em>minimum</em> of this bound and what the EU budget, the inputs, void protection and batch mode allow, so a batch
     * never becomes bigger than the machine can pay for.</p>
     *
     * <p>Guarded as a whole, and the guard is not decoration: an escaping throwable here would leave the helper half
     * built, and {@code ProcessingLogic} would then read {@code getResult()} off a helper that never settled and report
     * something that has nothing to do with the recipe. A failure therefore settles nothing, leaves {@code currentParallel}
     * at its default {@code 0}, and the parent's own {@code currentParallel <= 0} branch reports {@code INTERNAL_ERROR} -
     * a stopped machine, never a wrong one.</p>
     */
    @Override
    protected void determineParallel() {
        try {
            pe$installOutputPolicy();
            if (pe$ceiling > maxParallel) {
                PeBigParallel.note("ceiling", "ceiling raised from " + maxParallel + " to " + pe$ceiling);
                maxParallel = pe$ceiling;
            }
            final ParallelHelper.MaxParallelCalculator originalCalculator = maxParallelCalculator;
            long outputUnits = 0L;
            if (recipe.mOutputs != null) for (net.minecraft.item.ItemStack output : recipe.mOutputs)
                if (output != null && output.stackSize > 0) outputUnits += output.stackSize;
            if (recipe.mFluidOutputs != null) for (net.minecraftforge.fluids.FluidStack output : recipe.mFluidOutputs)
                if (output != null && output.amount > 0) outputUnits += output.amount;
            final int materializationCap = PeHatchArithmetic.materializationCap(outputUnits);
            setMaxParallelCalculator((selected, limit, fluids, items) -> originalCalculator.calculate(
                selected, Math.min(limit, materializationCap), fluids, items));
            super.determineParallel();
        } catch (Throwable t) {
            PEDiagnostics.note("PeBigParallelHelper.determineParallel", t);
            return;
        }
        pe$report();
    }

    /**
     * The proof line: the settled parallels, the EU per tick, the duration the machine will really run, and the total EU
     * in the wide type.
     *
     * <p>Wrapped twice on purpose. The outer guard keeps a diagnostic from ever reaching the caller; the inner one keeps a
     * {@link CheckRecipeResult} that is not {@code SUCCESSFUL} - the ordinary case of a check that found no recipe - from
     * being formatted as if it had settled something. Nothing here writes a field the parent reads.</p>
     */
    private void pe$report() {
        try {
            final BigInteger parallels = BigInteger.valueOf(getCurrentParallel());
            pe$parallels = parallels;
            final CheckRecipeResult settled = getResult();
            if (!settled.wasSuccessful()) {
                PeBigParallel.note(
                    "failed",
                    "settled nothing: " + describe(settled) + " ceiling=" + pe$ceiling + " host=" + pe$hostName());
                return;
            }
            BigInteger euPerTick = BigInteger.ZERO;
            BigInteger duration = BigInteger.ZERO;
            try {
                if (calculator != null) {
                    euPerTick = BigInteger.valueOf(calculator.getConsumption());
                    duration = BigInteger.valueOf(calculator.getDuration());
                }
            } catch (Throwable ignored) {
                // An uncalculated calculator is not a defect of this line: the two figures simply stay unknown.
            }
            PeBigParallel.note(
                "selected",
                "parallels=" + parallels.toString() + " euPerTick=" + euPerTick.toString() + " duration="
                    + duration.toString() + " totalEU=" + euPerTick.multiply(duration)
                        .toString()
                    + " power=" + PeBigParallel.power() + " ceiling=" + pe$ceiling + " targetDuration="
                    + GTHatchConfig.bigParallelTargetDuration() + " host=" + pe$hostName());
            pe$reportOutputs(parallels);
        } catch (Throwable t) {
            PEDiagnostics.note("PeBigParallelHelper.pe$report", t);
        }
    }

    /**
     * <b>The one line that proves GregTech's own materialisation is exact at a 2^31 parallel count.</b>
     *
     * <p>This phase deposits nothing itself: the products are the parent's, cut into
     * {@code Integer.MAX_VALUE}-sized stacks by {@code ParallelHelper.addItemsLong} (:621-629) from a {@code long}
     * product, and the machine hands them to this mod's ME output bus at batch end. The claim that needs evidence is
     * therefore narrow and checkable: <em>the number of stacks the parent produced and the sum of their sizes are exactly
     * what the recipe says they must be</em>. {@code expected} is that figure, computed in the wide type from
     * {@code stackSize_i x P}; {@code exact} says whether every output of this recipe carries chance 10000 (or 0), i.e.
     * whether equality is even meaningful - a chanced output is random by design and is reported, never asserted
     * against.</p>
     *
     * <p>{@code stacks} is expected to be at least two per output type as soon as {@code stackSize x P} passes
     * {@code Integer.MAX_VALUE}, which is exactly the situation an {@code int}-width output path could not express; a
     * count of one for such an output would mean the split never happened. The line is rate limited by
     * {@link PeBigParallel#note}, so a machine running a batch per tick costs a bounded number of lines.</p>
     */
    private void pe$reportOutputs(BigInteger parallels) {
        try {
            final ItemStack[] outputs = getItemOutputs();
            BigInteger total = BigInteger.ZERO;
            for (int i = 0; i < outputs.length; i++) {
                if (outputs[i] != null) total = total.add(BigInteger.valueOf(outputs[i].stackSize));
            }
            BigInteger expected = BigInteger.ZERO;
            boolean exact = true;
            if (recipe != null && recipe.mOutputs != null) {
                for (int i = 0; i < recipe.mOutputs.length; i++) {
                    final ItemStack single = recipe.mOutputs[i];
                    if (single == null || single.stackSize <= 0) continue;
                    final int chance = recipe.getOutputChance(i);
                    if (chance != 10000) {
                        // 0 is "never produced", anything else is a genuine roll: neither can be asserted against.
                        exact = false;
                        if (chance == 0) continue;
                    }
                    expected = expected.add(BigInteger.valueOf(single.stackSize).multiply(parallels));
                }
            }
            PeBigParallel.note(
                "outputs",
                "outputs stacks=" + outputs.length + " total=" + total.toString() + " expected="
                    + expected.toString() + " exact=" + exact + " match=" + (exact && total.equals(expected))
                    + " parallels=" + parallels.toString());
        } catch (Throwable t) {
            // getItemOutputs() throws when output calculation is off, and a diagnostic must not stop the check for it.
            PEDiagnostics.note("PeBigParallelHelper.pe$reportOutputs", t);
        }
    }

    /** The result's own text, never a stack trace: see {@link PEDiagnostics} for why nothing here formats one. */
    private static String describe(CheckRecipeResult result) {
        try {
            return result == null ? "null result" : result.getClass().getName();
        } catch (Throwable ignored) {
            return "<unavailable>";
        }
    }

    private String pe$hostName() {
        try {
            return pe$host == null ? "none" : String.valueOf(pe$host.getMetaName());
        } catch (Throwable ignored) {
            return "<unavailable>";
        }
    }
}
