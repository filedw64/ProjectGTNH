package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import gregtech.api.util.ParallelHelper;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.misc.WirelessNetworkManager;
import net.minecraft.item.ItemStack;
import moze_intel.projecte.utils.PELogger;
import net.minecraftforge.fluids.FluidStack;

/** One native single-recipe OC, one exact allocation and one persistent output ledger. */
public final class PeBigRecipeHelper extends ParallelHelper {
    private final MTEMultiBlockBase controller;
    private final MTEHatchProjectEBase payer, destination;
    private final PeBigProducts products;
    private PeBigInputs inputs;
    private BigInteger parallels = BigInteger.ZERO, unitPower = BigInteger.ZERO, charge = BigInteger.ZERO;
    private BigInteger subTick = BigInteger.ONE;
    private PePrepaidCharge reservation;
    private boolean reserved;
    private boolean exact;
    private final MTEHatchPatternInputPort.PatternSlot pattern;
    // Debug-only stage accounting. One helper instance serves exactly one batch (the redirect builds it per call), so
    // nothing here is carried between batches, and every field stays 0 while {@code gt_hatch.cfg: debug} is off.
    private boolean timed;
    private long stageInputs, stageProducts, stageAmplify, stageAccept, stageWithdraw, batchStarted;
    // The inputs= stage split by what it actually spends its time on: the source snapshot (one simulated extraction per
    // declaration), the two allocation passes and the reservation. Reported on a line of its own so that the documented
    // batch line keeps its fixed shape; -1 means that slice was never measured.
    private long splitSnapshot = -1L, splitMaxflowStock = -1L, splitMaxflowCap = -1L, splitReserve = -1L;
    private int splitSources;

    /** Starts one stage: {@code nanoTime} only while timing is on, so a server that did not ask pays one boolean test. */
    private long pe$start() {
        return timed ? System.nanoTime() : -1L;
    }
    /** The span since {@link #pe$start()}, or {@code 0} when that marker was not taken. */
    private long pe$spent(long from) {
        return timed && from >= 0L ? System.nanoTime() - from : 0L;
    }

    public PeBigRecipeHelper(MTEMultiBlockBase controller, MTEHatchProjectEBase payer,
        MTEHatchProjectEBase destination, ParallelHelper original, ItemStack[] items, FluidStack[] fluids,
        MTEHatchPatternInputPort.PatternSlot pattern) {
        this.pattern = pattern;
        this.controller = controller; this.payer = payer; this.destination = destination;
        PeBigHelperPolicy policy = (PeBigHelperPolicy) original;
        recipe = policy.pe$bigRecipe(); eutModifier = policy.pe$bigEuModifier();
        itemInputs = items; fluidInputs = fluids;
        // The channels this ledger may pay are the recipe's own outputs, never the machine's output-slot count.
        // getItemOutputLimit()/getFluidOutputLimit() are IVoidable's *voiding* rules (IVoidable.java:69-82: outputs
        // beyond the limit are dropped by GregTech's own settlement), and this path has no voiding step that they
        // would be replacing - the delivery target is the hatch's BigInteger cache, not mOutputBusses. Passing them
        // here made silence out of a policy: a machine answering 0 leaves `products` empty, hasItems()/hasFluids()
        // then also answer false to the role gate below, and the batch runs at full parallel to settle an empty
        // ledger with no exception and no log line. A module without an output bus keeps its products now.
        products = policy.pe$bigProducts(recipe.mOutputs.length, recipe.mFluidOutputs.length);
        if (PeBigParallel.moduleHost(controller, HatchRole.MULTIVERSE_COLLAPSE) != null) products.certain();
        else exact = PeBigParallel.moduleHost(controller, HatchRole.PROBABILITY_COLLAPSE) != null;
    }
    @Override protected void determineParallel() {
        // The batch clock starts here: build() -> determineParallel(), then reserve(), then finish() are the three calls
        // one batch makes, and the 25 s worth reporting is the sum of them, not any single one.
        timed = GTHatchConfig.debug();
        batchStarted = pe$start();
        if (products.hasItems() && !destination.pe$roleEnabled(HatchRole.ME_OUTPUT_BUS)
            || products.hasFluids() && (!destination.pe$roleEnabled(HatchRole.ME_OUTPUT_HATCH)
                || destination.pe$meOutputHatchPortIfAny() == null)) {
            result = SimpleCheckRecipeResult.ofFailure("pe_big_output_required"); return;
        }
        if (!calculator.getAllowedTierSkip()) {
            result = CheckRecipeResultRegistry.insufficientVoltage(recipe.mEUt); return;
        }
        calculator.setParallel(1).setCurrentParallel(1).setAmperage(1).setAmperageOC(false);
        final double multiplier = calculator.calculateMultiplierUnderOneTick();
        if (!Double.isFinite(multiplier) || multiplier < 1) {
            result = CheckRecipeResultRegistry.DURATION_OVERFLOW; return;
        }
        subTick = java.math.BigDecimal.valueOf(multiplier).toBigInteger().max(BigInteger.ONE);
        calculator.calculate();
        if (calculator.getConsumption() < 0 || calculator.getConsumption() == Long.MAX_VALUE) {
            result = CheckRecipeResultRegistry.POWER_OVERFLOW; return;
        }
        if (calculator.getDuration() < 1 || calculator.getDuration() == Integer.MAX_VALUE) {
            result = CheckRecipeResultRegistry.DURATION_OVERFLOW; return;
        }
        unitPower = BigInteger.valueOf(calculator.getConsumption());
        // inputs=, first half: the source snapshot (one ME stock simulation per input), the ingredient matrix and the
        // exact max-flow allocation. Second half is reserve(), which re-runs the allocation against the wallet cap.
        final long tInputs = pe$start();
        inputs = new PeBigInputs(recipe, itemInputs, fluidInputs, destination.pe$stockingInputPortIfAny(), pattern);
        splitSnapshot = pe$spent(tInputs);
        splitSources = inputs.allocation().sources();
        // The final host duration is quoted later; no resource is touched during build.
        final long tMaxflow = pe$start();
        parallels = inputs.allocation().maximum(null);
        splitMaxflowStock = pe$spent(tMaxflow);
        // The stage span still covers the snapshot and this pass together, exactly as before the split existed.
        stageInputs += pe$spent(tInputs);
        if (parallels.signum() <= 0) { result = CheckRecipeResultRegistry.NO_RECIPE; return; }
        currentParallel = 1; itemOutputs = new ItemStack[0]; fluidOutputs = new FluidStack[0];
        result = CheckRecipeResultRegistry.SUCCESSFUL;
    }
    public CheckRecipeResult reserve(int ticks) {
        if (reserved || ticks < 1) return CheckRecipeResultRegistry.NO_RECIPE;
        // inputs=, second half: the wallet cap, the second max-flow pass and the exact multiple trim.
        final long tCap = pe$start();
        BigInteger balance = WirelessNetworkManager.getUserEU(payer.getBaseMetaTileEntity().getOwnerUuid()).max(BigInteger.ZERO);
        BigInteger unit = unitPower.multiply(BigInteger.valueOf(ticks));
        BigInteger cap = PeBigOutputMath.energyCap(balance.multiply(subTick), unit);
        parallels = inputs.allocation().maximum(cap);
        if (exact) { BigInteger multiple = BigInteger.valueOf(products.exactMultiple());
            parallels = parallels.divide(multiple).multiply(multiple); }
        splitMaxflowCap = pe$spent(tCap);
        stageInputs += splitMaxflowCap;
        if (parallels.signum() <= 0) return SimpleCheckRecipeResult.ofFailure("pe_wireless_prepaid_insufficient");
        charge = PeBigOutputMath.ceilDivide(unit.multiply(parallels), subTick);
        // withdraw=: the span around the reservation itself, because the withdrawal is the predicate PePrepaidCharge
        // invokes inside this call (PeWirelessPrepayment.withdraw -> WirelessNetworkManager.addEUToGlobalEnergyMap).
        // Measuring inside that method is not possible from here, and the wrapper adds one field write.
        final long tWithdraw = pe$start();
        reservation = PePrepaidCharge.reserve(charge, amount -> PeWirelessPrepayment.withdraw(payer, amount),
            amount -> PeWirelessPrepayment.refund(payer, amount));
        stageWithdraw = pe$spent(tWithdraw);
        if (reservation == null) return SimpleCheckRecipeResult.ofFailure("pe_wireless_prepaid_insufficient");
        try {
            // inputs=, third half: the commit preparation - the ME debit of every reserved source.
            final long tReserve = pe$start();
            final boolean reservedNow = inputs.reserve(parallels);
            splitReserve = pe$spent(tReserve);
            stageInputs += splitReserve;
            if (!reservedNow) { reservation.finish(false, () -> {});
                return SimpleCheckRecipeResult.ofFailure("pe_big_input_changed"); }
            reserved = true;
            return CheckRecipeResultRegistry.SUCCESSFUL;
        } catch (RuntimeException failure) {
            reservation.finish(false, () -> {}); throw failure;
        }
    }
    public void finish(boolean success) {
        if (!reserved) return;
        reserved = false;
        if (!success) {
            try { inputs.rollback(); } finally { reservation.finish(false, () -> {}); }
            return;
        }
        PeBatchOutputs outputs;
        try {
            // products=: the per-channel arithmetic of PeBigProducts.calculate - one pass over the recipe's channels.
            final long tProducts = pe$start();
            outputs = products.calculate(parallels, exact);
            stageProducts = pe$spent(tProducts);
            // Same arbitration as every other settlement point (the cached read boundary, the batch settle, the AE
            // deposit and the wide-lane ledger): spectralRule decides once - role, spectral exponent and order - and a
            // null rule is already a no-op when the ledger is amplified, so the rule stays the only gate. An outer
            // boolean test here would silently drop the atom formula from this path while the pan-galactic one kept
            // working, and resolving the exponent anywhere else would let this ledger disagree with the others.
            final PeSpectralRule rule = PeCelestialModules.spectralRule(controller);
            // The count is this reservation's own allocation - the products above were calculated from exactly
            // `parallels` copies and the settlement hands the same number to pe$acceptOutputs two statements down -
            // so PE_SPECTRAL_AMPLIFY_FIRST divides the factor back out of every channel whose quantity is exact. A
            // probabilistic channel need not be a multiple of it and is then paid the historical total, which
            // PeSpectralOutputs reports once; the count itself is never guessed here.
            // amplify=: one pass over the ledger's rows (never over parallels), each row through
            // PeSpectralOutputs.amplified -> PeHatchArithmetic.power, whose integer bisection is ~2*bitLength steps.
            // The rule lookup above and pe$settleParallel inside this expression are part of the same boundary line.
            final long tAmplify = pe$start();
            outputs.amplify(rule, PeBatchOutputs.pe$settleParallel(rule, parallels, controller));
            stageAmplify = pe$spent(tAmplify);
        } catch (RuntimeException failure) {
            try { inputs.rollback(); } finally { reservation.finish(false, () -> {}); }
            throw failure;
        }
        final PeBatchOutputs settled = outputs;
        reservation.finish(true, () -> {
            // accept=: the ledger merge into the controller's goods map plus its two bookkeeping calls.
            final long tAccept = pe$start();
            ((PeWideController) controller).pe$acceptOutputs(settled, destination, parallels);
            stageAccept = pe$spent(tAccept);
            // inputs=, last part: closing the sources out after a successful debit.
            final long tCommit = pe$start();
            inputs.commit();
            stageInputs += pe$spent(tCommit);
            // The host's own two tallies cannot book this batch: PeGtPrepaidProcessingMixin:117-122 zeroes
            // calculatedEut before the godforge module's onRecipeStart reads it (the EU was withdrawn above), and this
            // helper reports currentParallel = 1 on purpose. Left alone the panel would read 0 EU and 1 recipe for a
            // batch of any size. Booked once, after the settlement really happened, through the one seam that knows
            // what a godforge module is - so no module needs its own copy of this.
            PeBigParallel.pe$recordGodforgeTally(controller, charge, parallels);
        });
        pe$reportTiming(settled);
    }
    /**
     * The one line a timed batch prints, after the settlement really happened.
     *
     * <p><b>Why here and nowhere else.</b> This is the last statement of the successful path, so the line carries every
     * stage of the batch in one piece - the pre-start half ({@code inputs} from build, {@code withdraw} from reserve) and
     * the settlement half ({@code products}, {@code amplify}, {@code accept}). The failure path returns before any of
     * the last three run, which is why it prints nothing: six of the eight fields would be a zero that reads like a fast
     * stage rather than an unmeasured one.</p>
     *
     * <p><b>Why {@code total} spans more than the sum.</b> It starts at {@code determineParallel}, so it covers the
     * overclock calculator, the rule lookup and the godforge tally as well - exactly the slices no field above claims, and
     * the comparison that says whether a slow batch is one stage or many small ones.</p>
     */
    private void pe$reportTiming(PeBatchOutputs settled) {
        if (!timed) return;
        final long total = System.nanoTime() - batchStarted;
        timed = false;
        PELogger.logInfo(PeBatchTiming.line(stageInputs, stageProducts, stageAmplify, stageAccept, stageWithdraw,
            total, settled.rows(), parallels));
        // A second line rather than more fields: the batch line is diffed as a whole, and the split is what says which
        // half of a slow inputs= stage to look at. sources is the width of the allocation (the debit vector's length),
        // which is the size the two max-flow passes pay for.
        if (GTHatchConfig.debug()) PELogger.logInfo("[PEOut] inputs split ms: snapshot=" + PeBatchTiming.millis(splitSnapshot)
            + " maxflowStock=" + PeBatchTiming.millis(splitMaxflowStock)
            + " maxflowCap=" + PeBatchTiming.millis(splitMaxflowCap)
            + " reserve=" + PeBatchTiming.millis(splitReserve)
            + " sources=" + splitSources);
    }
    /**
     * Empty, and that is the whole contract: this batch's products are delivered by the persistent ledger above, never
     * by GregTech's output arrays.
     *
     * <p>{@code ProcessingLogic.applyRecipe} copies both getters into its own fields
     * ({@code ProcessingLogic.java:489-490}), and {@code MTEMultiBlockBase.checkProcessing} then hands those to the
     * controller as {@code mOutputItems}/{@code mOutputFluids} ({@code MTEMultiBlockBase.java:989-990}), which
     * {@code runMachine} delivers through {@code addOutput}/{@code addFluidOutputs} ({@code :735-748}). Every product of
     * this helper already travels the other way: {@link #finish(boolean)} pays it into the ledger
     * ({@code pe$acceptOutputs} -> {@code PeBatchOutputs}), which is the one delivery that can carry a count of any
     * width. A non-empty array here would therefore put the same batch on GregTech's path as well and deliver it twice -
     * the batch would be doubled, silently, with the ledger looking correct.</p>
     *
     * <p>The base class cannot answer this at all: both getters throw unless {@code calculateOutputs} is on
     * ({@code ParallelHelper.java:341-358}), and on this object it is off. GregTech does set it
     * ({@code ProcessingLogic.java:547}) - but on the helper it builds, which the redirect then replaces with this one
     * ({@code PeGtBigParallelMixin:149-154}), copying the recipe and the EU modifier and nothing else. So {@code built}
     * is true here while {@code calculateOutputs} stays false, and that pair is exactly the crash this override removes.
     * The empty array is the only answer that is correct before that flag as well as after it, so the flag never needs
     * to be touched.</p>
     *
     * <p>The remaining getters need no override: {@code getResult} ({@code :365-370}),
     * {@code getCurrentParallel} ({@code :317-322}) and {@code getDurationMultiplierDouble} ({@code :327-333}) guard on
     * {@code built} alone, and {@code build()} sets that before it calls {@link #determineParallel()}, while the void
     * protection block ({@code ParallelHelper.java:450-470}) is unreachable because that same override replaces the only
     * method that reaches it - and that block is the one place that would demand a machine ({@code :451-453}).</p>
     */
    @Override public ItemStack[] getItemOutputs() { return new ItemStack[0]; }
    /** The fluid half of {@link #getItemOutputs()} - see there for why an empty array is the required answer. */
    @Override public FluidStack[] getFluidOutputs() { return new FluidStack[0]; }
    public BigInteger parallels() { return parallels; }
    public BigInteger energy() { return charge; }
}
