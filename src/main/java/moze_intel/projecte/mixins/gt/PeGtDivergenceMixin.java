package moze_intel.projecte.mixins.ae2;

import java.math.BigInteger;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.ParallelHelper;
import gregtech.api.util.OverclockCalculator;
import moze_intel.projecte.integration.gt.GTHatchConfig;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.MTEHatchPanGalactic;
import moze_intel.projecte.integration.gt.MTEHatchPatternInputPort;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.MTEHatchStockingInputPort;
import moze_intel.projecte.integration.gt.PeBatchOutputs;
import moze_intel.projecte.integration.gt.PeBigParallel;
import moze_intel.projecte.integration.gt.PeBigProcessingState;
import moze_intel.projecte.integration.gt.PeBigSchedule;
import moze_intel.projecte.integration.gt.PeCelestialModules;
import moze_intel.projecte.integration.gt.PePrepaidLogic;
import moze_intel.projecte.integration.gt.PeSpectralRule;
import moze_intel.projecte.integration.gt.PeWideController;
import moze_intel.projecte.utils.PELogger;

/** Cooperative int-sized lanes settle into one arbitrary-precision completion ledger. */
@Mixin(value = ProcessingLogic.class, remap = false)
public abstract class PeGtDivergenceMixin {
    @Shadow protected IVoidable machine;
    @Shadow protected long availableVoltage, availableAmperage, calculatedEut;
    @Shadow protected int duration, calculatedParallels;
    @Shadow protected ItemStack[] inputItems, outputItems;
    @Shadow protected FluidStack[] inputFluids, outputFluids;
    @Shadow protected boolean isRecipeLocked;
    @Shadow protected gregtech.common.tileentities.machines.IDualInputInventoryWithPattern activeDualInv;
    @Shadow protected abstract RecipeMap<?> getCurrentRecipeMap();
    @Shadow protected abstract java.util.stream.Stream<GTRecipe> findRecipeMatches(RecipeMap<?> recipeMap);
    /**
     * The one recipe the current lane may match, or null outside a lane. It is what makes the candidate set explicit:
     * {@link #pe$distinct} narrows findRecipeMatches to this recipe, so a lane runs the recipe it was named for instead
     * of whichever one the remaining input view happens to favour.
     */
    @Unique private GTRecipe pe$forced;
    /** Live sources, captured before the first lane consumes inputs; stack quantities are never copied or restored. */
    @Unique private java.util.List<Object[]> pe$candidates = Collections.emptyList();
    @Unique private gregtech.common.tileentities.machines.IDualInputInventoryWithPattern pe$forcedInventory;
    @Unique private boolean pe$scheduling;
    @Unique private Set<GTRecipe> pe$scheduled;
    @Unique private BigInteger pe$wideParallels = BigInteger.ZERO;
    /** One clock for the whole class: at most one divergence line per second, whichever machine asks for it. */
    @Unique private static long pe$divergenceLogAt;

    @Inject(method = "process", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$begin(CallbackInfoReturnable<CheckRecipeResult> result) {
        if (pe$scheduling || machine instanceof PeBigSchedule && ((PeBigSchedule) machine).pe$selectingBigRecipe()) return;
        if (pe$scheduled != null) pe$scheduled.clear();
        pe$wideParallels = BigInteger.ZERO;
        if (machine instanceof PeWideController && ((PeWideController) machine).pe$hasPendingOutputs()) {
            result.setReturnValue(gregtech.api.recipe.check.SimpleCheckRecipeResult.ofFailure("pe_pending_outputs"));
            return;
        }
        pe$candidates = Collections.emptyList();
        final MTEHatchProjectEBase divergence = PeBigParallel.moduleHost(machine, HatchRole.CELESTIAL_DIVERGENCE);
        if (!isRecipeLocked && divergence != null && divergence.pe$threads() > 1
            && PeBigParallel.hostFor(machine) instanceof MTEHatchPanGalactic)
            pe$candidates = pe$captureCandidates();
    }
    @Inject(method = "applyRecipe", at = @At("RETURN"), require = 1)
    private void pe$record(GTRecipe recipe, ParallelHelper helper, OverclockCalculator calculator,
        CheckRecipeResult checked, CallbackInfoReturnable<CheckRecipeResult> result) {
        if (!result.getReturnValue().wasSuccessful()
            || PeBigParallel.moduleHost(machine, HatchRole.CELESTIAL_DIVERGENCE) == null)
            return;
        if (pe$scheduled == null) pe$scheduled = Collections.newSetFromMap(new IdentityHashMap<GTRecipe, Boolean>());
        pe$scheduled.add(recipe);
    }
    @Inject(method = "findRecipeMatches", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$distinct(RecipeMap<?> map, CallbackInfoReturnable<java.util.stream.Stream<GTRecipe>> result) {
        if (pe$forced != null) {
            // process() must enter the search with activeDualInv == null: its cached-pattern branch bypasses this hook.
            // Restore only our transactional pattern source here, before the selected recipe constructs its helper.
            activeDualInv = pe$forcedInventory instanceof MTEHatchPatternInputPort.PatternSlot
                ? pe$forcedInventory : null;
            result.setReturnValue(result.getReturnValue().filter(recipe -> recipe == pe$forced));
            return;
        }
        if (pe$scheduling && pe$scheduled != null
            && PeBigParallel.moduleHost(machine, HatchRole.CELESTIAL_DIVERGENCE) != null)
            result.setReturnValue(result.getReturnValue().filter(recipe -> !pe$scheduled.contains(recipe)));
    }
    /**
     * The one line that says why the divergence schedule did or did not run, at most once per second:
     * {@code [PEDiv] divergence: <detail> | stage=<step> | at=x/y/z}, where {@code detail} is the {@code blocked=} reason
     * of the precondition that refused, or {@code scheduled} when every precondition passed.
     *
     * <p>Silent - one field read - while {@code GTHatchConfig.debug()} is off, and throttled on
     * {@link #pe$divergenceLogAt}, because a machine checks a recipe every tick and a per-call tracer would bury the log.
     * {@code at} is the machine's own base tile, the three reads the {@code [PEHatch] merge:} line prints, and {@code ?}
     * when the logic holds no multiblock or its tile is gone: two machines refusing in the same second are otherwise
     * indistinguishable in the log. Guarded as a whole so a diagnostic cannot change what the scheduler does.</p>
     */
    @Unique private void pe$logDivergence(String stage, String detail) {
        if (!GTHatchConfig.debug()) return;
        final long now = System.currentTimeMillis();
        if (now - pe$divergenceLogAt < 1000L) return;
        pe$divergenceLogAt = now;
        String at = "?";
        try {
            if (machine instanceof MTEMultiBlockBase host) {
                final IGregTechTileEntity base = host.getBaseMetaTileEntity();
                if (base != null) at = base.getXCoord() + "/" + base.getYCoord() + "/" + base.getZCoord();
            }
        } catch (Throwable ignored) {
            // A diagnostic must never be able to change what the scheduler does.
        }
        PELogger.logInfo("[PEDiv] divergence: " + detail + " | stage=" + stage + " | at=" + at);
    }

    /** Enumerate before consumption, preserving the actual backing stacks and GT's shared-item semantics. */
    @Unique private java.util.List<Object[]> pe$captureCandidates() {
        final ItemStack[] savedItems = inputItems;
        final FluidStack[] savedFluids = inputFluids;
        final gregtech.common.tileentities.machines.IDualInputInventoryWithPattern savedInventory = activeDualInv;
        final java.util.List<Object[]> candidates = new java.util.ArrayList<>();
        // Enumeration also has a bounded budget; a slow map call itself cannot be preempted on the server thread.
        final long deadline = System.nanoTime() + 5_000_000L;
        try {
            final MTEHatchProjectEBase owner = PeBigParallel.hostFor(machine);
            final MTEHatchStockingInputPort stocking = PeBigParallel.pe$stockingPortFor(machine, owner, inputItems, inputFluids);
            if (stocking != null && stocking.pe$ownsExposure(inputItems, inputFluids))
                return candidates; // Only the active stocking source replaces pattern inventories.
            final RecipeMap<?> map = getCurrentRecipeMap();
            pe$collectCandidates(candidates, map, savedInventory, deadline);
            if (GTHatchConfig.divergencePatternLanes() && machine instanceof MTEMultiBlockBase host) {
                boolean alternateVisited = false;
                for (gregtech.common.tileentities.machines.IDualInputHatch hatch : host.mDualInputHatches) {
                    final ItemStack[] shared = hatch.getSharedItems();
                    final java.util.Iterator<? extends gregtech.common.tileentities.machines.IDualInputInventory> inventories
                        = hatch.inventories();
                    while (inventories.hasNext() && (!alternateVisited || System.nanoTime() < deadline)) {
                        final gregtech.common.tileentities.machines.IDualInputInventory inventory = inventories.next();
                        if (inventory == savedInventory || inventory.isEmpty()) continue;
                        alternateVisited = true;
                        inputItems = org.apache.commons.lang3.ArrayUtils.addAll(shared, inventory.getItemInputs());
                        inputFluids = inventory.getFluidInputs();
                        pe$collectCandidates(candidates, map,
                            inventory instanceof gregtech.common.tileentities.machines.IDualInputInventoryWithPattern
                                ? (gregtech.common.tileentities.machines.IDualInputInventoryWithPattern) inventory : null,
                            deadline);
                    }
                    if (alternateVisited && System.nanoTime() >= deadline) break;
                }
            }
        } catch (RuntimeException ignored) {
            // An unsupported source must not fail the machine's ordinary recipe check.
        } finally {
            inputItems = savedItems;
            inputFluids = savedFluids;
            activeDualInv = savedInventory;
        }
        return candidates;
    }

    @Unique private void pe$collectCandidates(java.util.List<Object[]> candidates, RecipeMap<?> map,
        gregtech.common.tileentities.machines.IDualInputInventoryWithPattern inventory, long deadline) {
        activeDualInv = null;
        if (map == null) return;
        try (java.util.stream.Stream<GTRecipe> found = findRecipeMatches(map)) {
            final java.util.Iterator<GTRecipe> recipes = found.iterator();
            // Always retain the first match for a source we already paid to query. The lazy search may itself
            // exceed the deadline; checking the clock first discarded that result and starved all later sources.
            boolean first = true;
            final Set<GTRecipe> seen = Collections.newSetFromMap(new IdentityHashMap<GTRecipe, Boolean>());
            while ((first || System.nanoTime() < deadline) && recipes.hasNext()) {
                first = false;
                final GTRecipe recipe = recipes.next();
                if (recipe != null && seen.add(recipe))
                    candidates.add(new Object[] { recipe, inputItems, inputFluids, inventory });
            }
        }
    }

    @Unique private void pe$scheduleBig(CallbackInfoReturnable<CheckRecipeResult> result) {
        // Role 24's own hatch, read once here: the chain below names it when it is absent, and the lane quota this
        // block's astral array slot buys is taken off the same object. Evaluated only after the two conjuncts that can
        // refuse before it, so a nested lane pass still pays nothing for it.
        final MTEHatchProjectEBase divergence = pe$scheduling || !result.getReturnValue().wasSuccessful() ? null
            : PeBigParallel.moduleHost(machine, HatchRole.CELESTIAL_DIVERGENCE);
        // One return, and the conjuncts in the order they always had: the chain only names the one that refused.
        final String blocked = pe$scheduling ? null
            : !result.getReturnValue().wasSuccessful() ? "blocked=recipe-failed"
            : divergence == null ? "blocked=no-divergence-hatch"
            : isRecipeLocked ? "blocked=locked"
            : null;
        if (pe$scheduling || blocked != null) {
            if (blocked != null) pe$logDivergence("loop", blocked);
            return;
        }
        final MTEHatchProjectEBase owner = PeBigParallel.hostFor(machine);
        if (!(owner instanceof MTEHatchPanGalactic)) {
            pe$logDivergence("loop", "blocked=not-pan-galactic");
            return;
        }
        // Select by the input view, not by the mere presence of a sibling stocking port.
        final MTEHatchStockingInputPort availableStocking = PeBigParallel.pe$stockingPortFor(machine, owner, inputItems,
            inputFluids);
        final MTEHatchStockingInputPort stocking = availableStocking != null
            && availableStocking.pe$ownsExposure(inputItems, inputFluids) ? availableStocking : null;
        // The second source: an alternative and never an addition, and it mirrors GregTech's own walk instead of
        // naming one block. MTEMultiBlockBase.doCheckRecipe walks every IDualInputHatch of the structure and then every
        // inventory of each (MTEMultiBlockBase:1036-1068). A lane source picked by block type is wrong on a pack where
        // the feeding hatch is not one of this mod's: the port it finds holds four unused patterns and reports
        // "nothing to run" while the machine is in fact drawing a 4657-wide view from another hatch. One lane per
        // inventory of that same walk is the divergence equivalent of the stocking window being re-opened.
        final java.util.List<gregtech.common.tileentities.machines.IDualInputHatch> duals = stocking != null
            || !GTHatchConfig.divergencePatternLanes() || !(machine instanceof MTEMultiBlockBase) ? null
            : ((MTEMultiBlockBase) machine).mDualInputHatches;
        // The null case names what was missing, not only that something was: see PeBigParallel.pe$stockingScan for the
        // three counts and the two player answers they separate.
        final String exposure = stocking == null && (duals == null || duals.isEmpty())
            ? availableStocking == null
                ? "blocked=no-stocking".concat(" ").concat(PeBigParallel.pe$stockingScan(machine, owner))
                : "blocked=not-owning-exposure"
            : null;
        if (exposure != null) {
            pe$logDivergence("loop", exposure);
            return;
        }
        final PeBigSchedule scheduling = (PeBigSchedule) machine;
        int longest = duration;
        // How many cross-parallel lanes this machine may run at once: the astral arrays in role 24's slot, i.e. 1 for an
        // empty slot and up to Integer.MAX_VALUE for a full one (MTEHatchProjectEBase#pe$threads, and
        // pe$threadsFor for the four bands). "This machine" is the hatch this loop's lanes belong to, not the wide
        // controller's owner: the two are the same block whenever role 24 sits on the controller's own hatch.
        final int threads = divergence.pe$threads();
        // The 5 ms wall clock budget, unchanged and load bearing. The lane count above is a QUOTA, not a bound that is
        // ever counted to: a full slot answers Integer.MAX_VALUE, so under the paradox value this deadline is the only
        // thing that ends the loop. Remove it and a full slot is an endless loop on the tick thread.
        long deadline = System.nanoTime() + 5_000_000L;
        final ItemStack[] savedItems = inputItems;
        final FluidStack[] savedFluids = inputFluids;
        final gregtech.common.tileentities.machines.IDualInputInventoryWithPattern savedInventory = activeDualInv;
        pe$scheduling = true; scheduling.pe$selectingBigRecipe(true);
        try {
            activeDualInv = null;
            final boolean forcedLaneSeen = stocking == null;
            final java.util.List<Object[]> candidates = pe$candidates;
            int visited = 0, failed = 0, applied = 0, attempted = 0;
            for (int candidate = 0; applied + 1 < threads && (attempted == 0 || System.nanoTime() < deadline); candidate++) {
                if (forcedLaneSeen) {
                    if (candidate >= candidates.size()) break;
                    final Object[] lane = candidates.get(candidate);
                    final GTRecipe recipe = (GTRecipe) lane[0];
                    if (pe$scheduled != null && pe$scheduled.contains(recipe)) continue;
                    visited++;
                    pe$forced = recipe;
                    inputItems = (ItemStack[]) lane[1];
                    inputFluids = (FluidStack[]) lane[2];
                    pe$forcedInventory = (gregtech.common.tileentities.machines.IDualInputInventoryWithPattern) lane[3];
                    activeDualInv = null;
                } else {
                    // The stocking source re-opens its window per lane: that window is the thing whose contents this
                    // module has to re-read from the network, and pe$beginRecipe settles the previous lane first.
                    stocking.pe$beginRecipe();
                    inputItems = stocking.getItemInputs(); inputFluids = stocking.getFluidInputs();
                }
                final boolean appliedThisLane;
                attempted++;
                try {
                    appliedThisLane = ((ProcessingLogic) (Object) this).process().wasSuccessful();
                } finally {
                    pe$forced = null;
                    pe$forcedInventory = null;
                }
                if (!appliedThisLane) {
                    if (forcedLaneSeen) {
                        failed++;
                        continue;
                    }
                    break;
                }
                applied++;
                longest = Math.max(longest, duration);
            }
            // One line and not two: this class owns a single one-second budget (see pe$divergenceLogAt), so a line
            // printed before the loop would silence the one after it - which is exactly what happened when the counters
            // first shipped, and why they read as "never logged" while the pass had in fact scheduled.
            final String lanes = forcedLaneSeen
                ? " candidates=" + candidates.size() + " visited=" + visited + " failed=" + failed
                    + " applied=" + applied + " distinct=" + (pe$scheduled == null ? 0 : pe$scheduled.size())
                    + " quota=" + threads
                : "";
            pe$logDivergence("loop", "scheduled".concat(lanes));
        } finally {
            pe$forced = null;
            pe$forcedInventory = null;
            pe$candidates = Collections.emptyList();
            inputItems = savedItems;
            inputFluids = savedFluids;
            activeDualInv = savedInventory;
            scheduling.pe$selectingBigRecipe(false); pe$scheduling = false;
            duration = longest; calculatedEut = 0;
            calculatedParallels = scheduling.pe$plannedParallels().min(BigInteger.valueOf(Integer.MAX_VALUE)).intValue();
            outputItems = new ItemStack[0]; outputFluids = new FluidStack[0];
        }
    }

    @Inject(method = "process", at = @At("RETURN"), require = 1)
    private void pe$schedule(CallbackInfoReturnable<CheckRecipeResult> result) {
        if (((PeBigProcessingState) this).pe$bigBatchCommitted()) {
            pe$scheduleBig(result);
            return;
        }
        // One return, and the conjuncts in the order they always had: the chain only names the one that refused.
        final String blocked = pe$scheduling ? null
            : !result.getReturnValue().wasSuccessful() ? "blocked=recipe-failed"
            : !((PePrepaidLogic) this).pe$lastPrepaid() ? "blocked=not-committed-and-not-prepaid"
            : isRecipeLocked ? "blocked=locked"
            : null;
        if (pe$scheduling || blocked != null) {
            if (blocked != null) pe$logDivergence("prepaid", blocked);
            return;
        }
        final MTEHatchProjectEBase owner = PeBigParallel.hostFor(machine);
        final boolean wide = owner instanceof MTEHatchPanGalactic;
        final MTEHatchProjectEBase cross = PeBigParallel.moduleHost(machine, HatchRole.CELESTIAL_DIVERGENCE);
        if (!wide && cross == null) {
            // One return, as before, and the ternary only names the conjunct that refused: the guard tests the owner
            // first, so a machine that has neither still hears why its owner was refused.
            pe$logDivergence("prepaid", !wide ? "blocked=not-pan-galactic" : "blocked=no-divergence-hatch");
            return;
        }
        final MTEHatchProjectEBase destination = wide ? owner : cross;
        if (!(machine instanceof MTEMultiBlockBase) || !(machine instanceof PeWideController)) {
            // The wide lane is the controller's; the two tests are one fact because PeGtWideControllerMixin is mixed
            // into MTEMultiBlockBase, so nothing can be a wide controller without being a multiblock.
            pe$logDivergence("wide-controller", "blocked=not-a-wide-controller");
            return;
        }
        // Every large lane needs an output endpoint for both channels before any additional input is consumed.
        final String missingRole = !destination.pe$roleEnabled(HatchRole.ME_OUTPUT_BUS)
            ? "blocked=missing-output-role item"
            : !destination.pe$roleEnabled(HatchRole.ME_OUTPUT_HATCH) ? "blocked=missing-output-role fluid"
            : null;
        if (missingRole != null) {
            // Which side is absent is in the reason, because the pair of endpoints is what a wide lane needs; the chain
            // reads each role exactly as often as the guard did - once when the item side refuses, twice otherwise.
            pe$logDivergence("output-role", missingRole);
            return;
        }
        final MTEMultiBlockBase controller = (MTEMultiBlockBase) machine;
        PeBatchOutputs goods = new PeBatchOutputs();
        goods.add(outputItems, outputFluids);
        pe$wideParallels = BigInteger.valueOf(calculatedParallels);
        int longest = duration;
        final long voltage = availableVoltage, amps = availableAmperage;
        final long deadline = System.nanoTime() + 5_000_000L;
        final MTEHatchStockingInputPort stocking = destination.pe$stockingInputPortIfAny();
        pe$scheduling = true;
        try {
            if (destination.pe$roleEnabled(HatchRole.DUAL_INPUT_ME) && stocking != null
                && stocking.pe$ownsExposure(inputItems, inputFluids)) {
                if (stocking.pe$nextWideWindow(controller) != null) {
                    goods = null;
                    return;
                }
                inputItems = stocking.getItemInputs(); inputFluids = stocking.getFluidInputs();
                if (cross != null) activeDualInv = null;
            }
            for (int lane = 1; lane < 64 && System.nanoTime() < deadline; lane++) {
                if (activeDualInv != null && (stocking == null || !stocking.pe$ownsExposure(inputItems, inputFluids))) break;
                availableVoltage = voltage; availableAmperage = amps;
                if (!((ProcessingLogic) (Object) this).process().wasSuccessful()) break;
                if (stocking != null && stocking.pe$ownsExposure(inputItems, inputFluids)) {
                    if (stocking.pe$nextWideWindow(controller) != null) break;
                    inputItems = stocking.getItemInputs(); inputFluids = stocking.getFluidInputs();
                    if (cross != null) activeDualInv = null;
                }
                goods.add(outputItems, outputFluids);
                pe$wideParallels = pe$wideParallels.add(BigInteger.valueOf(calculatedParallels));
                longest = Math.max(longest, duration);
            }
        } finally {
            pe$scheduling = false;
            availableVoltage = voltage; availableAmperage = amps;
            calculatedEut = 0; duration = longest;
            calculatedParallels = pe$wideParallels.min(BigInteger.valueOf(Integer.MAX_VALUE)).intValue();
            outputItems = new ItemStack[0]; outputFluids = new FluidStack[0];
            if (goods != null) {
                // One rule per settlement: priority, formula, spectral exponent and order all come from spectralRule,
                // so the ledger is never paid twice when both hatches are present and every row of this settlement is
                // paid with the same formula. pe$wideParallels is this settlement's own copy count - seeded with the
                // first lane's calculatedParallels and incremented once per lane that contributed to `goods` - so
                // PE_SPECTRAL_AMPLIFY_FIRST divides it back out exactly; it is not truncated to an int, because this
                // ledger is the one place a batch wider than an int is still settled whole.
                final PeSpectralRule rule = PeCelestialModules.spectralRule(machine);
                goods.amplify(rule, PeBatchOutputs.pe$settleParallel(rule, pe$wideParallels, machine));
                ((PeWideController) controller).pe$acceptOutputs(goods, destination, pe$wideParallels);
            }
        }
    }
}
