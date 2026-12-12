package moze_intel.projecte.integration.gt;

import java.util.ArrayList;

import net.minecraft.item.ItemStack;

import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.ParallelHelper;
import net.minecraftforge.fluids.FluidStack;

/**
 * <b>The probability-collapse helper: a chanced item output becomes its exact expectation.</b> Same settlement as
 * {@link PeBigParallelHelper} (the ceiling is raised, everything else is GregTech's), plus two of GregTech's own setters
 * that make the batch integer-exact:
 * <ul>
 * <li>{@code setMaxParallelCalculator} - the parallel count is rounded <em>down</em> to a multiple of {@code L};</li>
 * <li>{@code setCustomItemOutputCalculation} - the products are computed from that same {@code P}, never rolled.</li>
 * </ul>
 *
 * <p><b>One rounding point, and the output side never rounds again.</b> The rounded count is decided in the calculator,
 * which GregTech reads at {@code ParallelHelper.java:481} and again for the batch extension at :515-517; the output
 * function is handed the count GregTech settled on, verifies it is divisible by {@code L}, and multiplies. Two independent
 * roundings would let the two disagree by up to {@code L-1} parallels, which is exactly the class of error this feature is
 * supposed to remove.</p>
 *
 * <p><b>Nothing is written into GregTech's data.</b> {@code GTRecipe.mChances} is only read. It belongs to the recipe,
 * and the same recipe object is read by every other machine in the game.</p>
 *
 * <p><b>The two ways this falls back, both loud.</b> A recipe-locked host bypasses the calculator entirely
 * ({@code ParallelHelper.java:478-479} asks {@code SingleRecipeCheck} instead), so the settled count can be any integer -
 * the output function detects {@code P % L != 0} and recomputes with GregTech's own random path
 * ({@code calculateIntegralChancedOutputMultiplier}), printing {@code cause=recipeLocked}. A host with void protection on
 * cannot use this feature at all: {@code VoidProtectionHelper.java:299} reserves {@code stackSize * ceil(c/10000)} per
 * parallel, i.e. any chance above zero counts as at least one item per parallel, while a collapsed batch of 10000 parallels
 * emits one - so the protection would refuse the batch. That case is detected before anything is installed and answers
 * {@code cause=voidProtection}; the protection itself is never bypassed or redefined.</p>
 */
public final class PeChanceCollapseHelper extends PeBigParallelHelper {

    /** Whether the host runs with void protection on; either channel makes collapse unusable (see the class doc). */
    private final boolean pe$voidProtection;
    /** {@code L} for the current recipe, {@code 1} when nothing is chanced. */
    private int pe$collapseL = 1;
    /** The channels the multiple was derived from, for the log line. */
    private int[] pe$collapseChannels;
    /** The count the parent's own calculator answered, before rounding; the {@code P_max} of the log line. */
    private int pe$collapseMax;
    /** The count after rounding; the {@code P_used} of the log line, and the one the output function trusts. */
    private int pe$collapseUsed;
    /** Whether both setters were installed for this check. */
    private boolean pe$collapseArmed;

    public PeChanceCollapseHelper(MTEHatchProjectEBase host, int ceiling, boolean voidProtection) {
        super(host, ceiling);
        this.pe$voidProtection = voidProtection;
    }

    /**
     * Installs the two setters, or answers nothing and lets GregTech's own path run.
     *
     * <p>Runs first in the settlement because the setters are read <em>by</em> it. Every early return here is a documented
     * fallback, and each one says so once: no chanced output at all ({@code L == 1}, nothing to collapse), void protection
     * on, or a self-check failure in {@link PeChanceCollapseMath}.</p>
     */
    @Override
    protected void pe$installOutputPolicy() {
        try {
            if (GTHatchConfig.outputDebug()) {
                final String failure = PeChanceCollapseMath.selfCheck();
                if (failure != null) {
                    PeBigParallel.note("collapseSelfCheck", failure);
                    return;
                }
            }
            final int[] channels = pe$itemChances();
            if (channels == null) return;
            final int[] quantities = new int[channels.length];
            int outputIndex = 0;
            for (int i = 0; i < Math.min(pe$itemOutputLimit(), recipe.mOutputs.length); i++) {
                final ItemStack output = recipe.mOutputs[i];
                if (output != null && output.stackSize > 0) quantities[outputIndex++] = output.stackSize;
            }
            final int l = PeChanceCollapseMath.batchMultiple(channels, quantities);
            if (l <= 1) {
                setCustomItemOutputCalculation(this::pe$settleIntegralItems);
                return;
            }
            pe$collapseChannels = channels;
            pe$collapseL = l;
            pe$collapseArmed = true;
            setMaxParallelCalculator(this::pe$settleParallels);
            setCustomItemOutputCalculation(this::pe$settleItems);
            PeBigParallel.note("collapseArmed", "collapse L=" + l + " channels=" + pe$channelsText(channels));
        } catch (Throwable t) {
            PEDiagnostics.note("PeChanceCollapseHelper.pe$installOutputPolicy", t);
        }
    }

    /**
     * The one rounding point: the parent's own input calculation, then down to a multiple of {@code L}.
     *
     * <p>Delegating to {@code GTRecipe::maxParallelCalculatedByInputs} - the very function {@code ParallelHelper} installs
     * by default - is what keeps a single authority over "how many parallels do the inputs support"; this class only
     * applies the multiple on top. {@code P_used} is what the output function will use, and it is stored rather than
     * recomputed so the two cannot drift.</p>
     */
    private double pe$settleParallels(GTRecipe recipe, int maxParallel, FluidStack[] fluids, ItemStack[] items) {
        // An instance call, not a static one: GTRecipe::maxParallelCalculatedByInputs is exactly the unbound method
        // reference ParallelHelper installs by default (:114), so this IS the parent's own authority over the count.
        final double base = recipe.maxParallelCalculatedByInputs(maxParallel, fluids, items);
        final int candidate = (int) Math.max(0d, Math.min(base, (double) maxParallel));
        final int used = PeChanceCollapseMath.alignParallels(candidate, pe$collapseL);
        pe$collapseMax = candidate;
        pe$collapseUsed = used;
        PeBigParallel.note(
            "collapse",
            "collapse L=" + pe$collapseL + " P_max=" + candidate + " P_used=" + used + " channels="
                + pe$channelsText(pe$collapseChannels));
        return used;
    }

    /**
     * The exact products of a batch of {@code parallel} parallels - recomputed with GregTech's random path when the count
     * is not a multiple of {@code L}, which is the recipe-locked case ({@code ParallelHelper.java:478-479}).
     */
    private ItemStack[] pe$settleIntegralItems(int parallel) {
        final ArrayList<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < Math.min(pe$itemOutputLimit(), recipe.mOutputs.length); i++) {
            final ItemStack output = recipe.getOutput(i);
            if (output == null || output.stackSize <= 0) continue;
            final long amount = PeChanceCollapseMath.expectedAmount(output.stackSize, parallel, recipe.getOutputChance(i));
            if (amount > 0) ParallelHelper.addItemsLong(out, output.copy(), amount);
        }
        return out.toArray(new ItemStack[0]);
    }

    private ItemStack[] pe$settleItems(int parallel) {
        try {
            if (!pe$collapseArmed || pe$collapseL <= 1) return pe$nativeItems(parallel);
            if (parallel <= 0) return new ItemStack[0];
            if (parallel % pe$collapseL != 0) {
                PeBigParallel.note(
                    "collapseFallback",
                    "collapse fallback cause=recipeLocked L=" + pe$collapseL + " P=" + parallel);
                return pe$nativeItems(parallel);
            }
            final ArrayList<ItemStack> out = new ArrayList<>();
            final int limit = pe$itemOutputLimit();
            final int length = Math.min(limit, recipe.mOutputs == null ? 0 : recipe.mOutputs.length);
            for (int i = 0; i < length; i++) {
                final ItemStack origin = recipe.getOutput(i);
                if (origin == null || origin.stackSize <= 0) continue;
                final int chance = recipe.getOutputChance(i);
                final long amount = PeChanceCollapseMath.expectedAmount(origin.stackSize, parallel, chance);
                if (amount <= 0L) continue;
                ParallelHelper.addItemsLong(out, origin.copy(), amount);
            }
            return out.toArray(new ItemStack[0]);
        } catch (Throwable t) {
            // A policy that throws must produce what the machine would have produced without it, never nothing.
            PEDiagnostics.note("PeChanceCollapseHelper.pe$settleItems", t);
            return pe$nativeItems(parallel);
        }
    }

    /**
     * GregTech's own item output body, for every fallback. A field-for-field transcription of
     * {@code ParallelHelper.calculateItemOutputs} :551-564 - it has to be reproduced rather than called, because the only
     * way to reach this class is that GregTech is <em>not</em> running its own body (a custom calculation is installed).
     */
    private ItemStack[] pe$nativeItems(int parallel) {
        final ArrayList<ItemStack> out = new ArrayList<>();
        final int length = Math.min(pe$itemOutputLimit(), recipe.mOutputs == null ? 0 : recipe.mOutputs.length);
        for (int i = 0; i < length; i++) {
            final ItemStack origin = recipe.getOutput(i);
            if (origin == null) continue;
            final long chanced = calculateIntegralChancedOutputMultiplier(
                (int) (recipe.getOutputChance(i) * chanceMultiplier),
                parallel);
            final long amount = (long) origin.stackSize * chanced;
            ParallelHelper.addItemsLong(out, origin.copy(), amount);
        }
        return out.toArray(new ItemStack[0]);
    }

    private int pe$itemOutputLimit() {
        try {
            return machine == null ? Integer.MAX_VALUE : machine.getItemOutputLimit();
        } catch (Throwable ignored) {
            return Integer.MAX_VALUE;
        }
    }

    /** The chances of the item outputs this recipe really has, or {@code null} when it has none. */
    private int[] pe$itemChances() {
        if (recipe == null || recipe.mOutputs == null || recipe.mOutputs.length == 0) return null;
        final int length = Math.min(pe$itemOutputLimit(), recipe.mOutputs.length);
        int chanced = 0;
        for (int i = 0; i < length; i++) {
            final ItemStack stack = recipe.mOutputs[i];
            if (stack == null || stack.stackSize <= 0) continue;
            chanced++;
        }
        if (chanced == 0) return null;
        final int[] chances = new int[chanced];
        int at = 0;
        for (int i = 0; i < length; i++) {
            final ItemStack stack = recipe.mOutputs[i];
            if (stack == null || stack.stackSize <= 0) continue;
            chances[at++] = recipe.getOutputChance(i);
        }
        return chances;
    }

    /**
     * The result the {@code currentParallel <= 0} branch should answer instead of {@code INTERNAL_ERROR}, or {@code null}
     * when this helper is not the reason.
     *
     * <p>Reached only when the rounded count is zero: the recipe is collapsible but the affordable {@code P_max} is below
     * one {@code L}. {@code INTERNAL_ERROR} would be a lie there - nothing is broken, the batch simply cannot be made
     * exact at this size - so the machine reports a named failure instead. The numbers are printed by the caller
     * ({@code [PEBig] collapse needParallel L=.. P_max=..}), because a {@code CheckRecipeResult} carries only the lang
     * key.</p>
     */
    /**
     * {@code candidate} as a collapse helper, or {@code null} when it is any other helper.
     *
     * <p>Static on purpose: the {@code ParallelHelper} mixin that reads {@link #pe$needParallelResult()} is a class mixin,
     * and a {@code instanceof} against a final class it does not extend is a compile error in Java - the test has to be
     * made on this side, where the type relationship is legal.</p>
     */
    public static PeChanceCollapseHelper pe$asCollapse(Object candidate) {
        return candidate instanceof PeChanceCollapseHelper ? (PeChanceCollapseHelper) candidate : null;
    }

    public CheckRecipeResult pe$needParallelResult() {
        try {
            if (!pe$collapseArmed || pe$collapseL <= 1) return null;
            if (pe$collapseMax <= 0) return null;
            if (pe$collapseUsed > 0) return null;
            PeBigParallel.note(
                "collapseNeedParallel",
                "collapse needParallel L=" + pe$collapseL + " P_max=" + pe$collapseMax + " channels="
                    + pe$channelsText(pe$collapseChannels));
            return SimpleCheckRecipeResult.ofFailure("pe_collapse_need_parallel");
        } catch (Throwable t) {
            PEDiagnostics.note("PeChanceCollapseHelper.pe$needParallelResult", t);
            return null;
        }
    }

    private static String pe$channelsText(int[] channels) {
        if (channels == null || channels.length == 0) return "[]";
        final StringBuilder sb = new StringBuilder(channels.length * 6 + 2).append('[');
        for (int i = 0; i < channels.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(channels[i]);
        }
        return sb.append(']')
            .toString();
    }
}
