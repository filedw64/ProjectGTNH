package moze_intel.projecte.mixins.ae2;

import java.math.BigInteger;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.check.CheckRecipeResult;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PeBatchOutputs;
import moze_intel.projecte.integration.gt.PeCelestialModules;
import moze_intel.projecte.integration.gt.PeHotIngotConversion;
import moze_intel.projecte.integration.gt.PeSpectralBatch;
import moze_intel.projecte.integration.gt.PeSpectralLedger;
import moze_intel.projecte.integration.gt.PeSpectralOutputs;
import moze_intel.projecte.integration.gt.PeSpectralRule;
import moze_intel.projecte.integration.gt.PeSpectralSpaceGate;
import moze_intel.projecte.integration.gt.PeWideController;
import moze_intel.projecte.utils.PELogger;

/**
 * Settle once per output array, before the controller takes ownership; a settled array is never paid again.
 *
 * <p><b>Why the guard is a record and not a field of this instance.</b> This hook used to remember the one array it had
 * just amplified ({@code pe$settledItems}, {@code pe$settledFluids}), which answers "was the last settlement mine" and
 * not "is this array paid". A batch that GregTech re-installs later - a kept unfinished batch, a controller that restores
 * its outputs, or the very same array offered again after another batch was settled in between - was forgotten and
 * amplified a second time, which squares the bonus (1.5625n for the linear row, n^(E*E) for the pan-galactic one) and is
 * invisible in the numbers. {@link PeSpectralLedger#SHARED} remembers every array whose amounts are final, so a second
 * read of any of them is refused whatever order the hooks run in and whichever machine field they arrive through.</p>
 *
 * <p><b>Which array is claimed, and when.</b> The raw array is claimed before the formula runs and the amplified array
 * after it, because the controller installs the second one: without the second claim the very next settle would find an
 * unclaimed array holding paid amounts and pay it again. A machine with no spectral hatch claims nothing at all - with no
 * rule there is nothing to pay, so recording the array would withhold a bonus that a hatch installed later still owes
 * this batch.</p>
 *
 * <p><b>What the space gate does here.</b> The trimmed batch is the amplified one, so the reduction happens after the
 * formula and before delivery: an amplified amount that no output hatch or bus can take is clamped to the room that is
 * left, never below what the recipe itself produced. A machine whose room cannot be measured - an ME bus, or no bus of
 * that channel at all - is left untouched, see {@link PeSpectralSpaceGate}.</p>
 *
 * <p><b>What the hot-ingot rewrite does here, and why it runs second.</b> A blast furnace whose output bus carries
 * {@link HatchRole#HOT_INGOT_ZERO_COOLING} or {@link HatchRole#HOT_INGOT_HEAT_TRANSFER} hands its hot ingots to the
 * player as the cooled ingot of the same material, or as 144 mB of that material's molten metal per ingot
 * ({@link PeHotIngotConversion}). The recipe table itself is untouched, so NEI keeps showing the hot ingot; only the
 * arrays this settlement installs are rewritten. It runs after the formula and before the gate for two different reasons:
 * the bonus multiplies the amount the recipe produced, so a rewrite in front of it would have to invent that
 * multiplication for a form the rule never saw (144 mB of metal per ingot is not an amount the rule's exponent can be
 * applied to afterwards); the gate, on the other hand, asks how much room the machine's own containers have left, which
 * does not depend on the form the product takes.</p>
 *
 * <p><b>Why the gate is handed a converted floor.</b> A floor is looked up by row identity - item, damage and tag for a
 * stack, fluid and tag for a fluid - and a rewrite changes exactly that identity: the {@code ingotHot} a recipe declared
 * becomes an {@code ingot} row or a molten fluid row, and neither exists in the raw recipe array. Handing the raw array to
 * the gate would therefore find no floor for any rewritten row, every such row would fall back to the one-unit minimum,
 * and a batch that has to be trimmed would be trimmed to one item per row - the silent loss the gate exists to prevent.
 * The array handed over is instead <em>the raw recipe array put through the same rewrite</em>: same identities, same
 * materials, and per-row amounts equal to what the recipe itself produced, i.e. the figure GregTech would have delivered
 * without the bonus. Two cases it cannot answer, both accepted rather than guessed at: a molten total wider than an
 * {@code int} is emitted as several rows, and the gate's per-identity floor budget leaves the rows after the first one a
 * floor of one unit (a property of the gate, and of splitting, not of this rewrite); and a recipe whose hot row is absent
 * from the amplified array while present in the raw one leaves a floor on an identity nothing carries, which can only
 * make the gate trim less than it could. Neither can happen on this path - the amplifier merges rows but never drops a
 * positive one, and the rewrite reads availability off the material rather than off the amount - and if one ever did, it
 * would show up as a converted row trimmed to a single unit, not as a lost batch.</p>
 *
 * <p><b>What the exact ledger does here, and why it is drained here.</b> A settlement puts at most one stack per output
 * identity into the array and hands the amount above a stack to the machine's own {@link PeBatchOutputs}, because no
 * container can take 1e16 units and splitting them into {@code Integer.MAX_VALUE} rows is a per-tick explosion, not a
 * delivery (see {@link PeSpectralOutputs#ONE_ROW}). The queued amounts are offered to the machine's own ProjectE output
 * bus through its {@code BigInteger} channel, which stores an amount of any width, and whatever that bus refuses stays
 * queued for the next tick - which is the only place in this class a bonus survives past the settlement that paid it.
 * Draining after the settlement instead of before keeps one drain point: a fresh remainder is offered in the tick that
 * produced it, and a machine whose arrays are already claimed still retries on every later tick.</p>
 *
 * <p><b>Cost on the common path.</b> A settle that finds both arrays already claimed and nothing queued returns on two
 * identity lookups, one weak-map read and two emptiness checks; only a batch that is still unclaimed pays the rule
 * arbitration in {@link PeCelestialModules#spectralRule}, which is two weak-map lookups and no allocation - smaller than
 * the recipe check it arrives with. The amplified array itself now holds one row per identity instead of one row per
 * {@code Integer.MAX_VALUE} of output, which is what makes a 50e9 settlement fit in a tick at all.</p>
 */
@Mixin(value = MTEMultiBlockBase.class, remap = false)
public abstract class PeGtSpectralBatchMixin implements PeSpectralBatch {

    @Shadow public ItemStack[] mOutputItems;
    @Shadow public FluidStack[] mOutputFluids;
    /**
     * The recipe calculator that produced {@link #mOutputItems}, {@code MTEMultiBlockBase.java:216}.
     *
     * <p>It is the only object that knows how many copies this batch actually made: {@code checkProcessing} copies
     * its arrays into {@code mOutputItems}/{@code mOutputFluids} after a successful run ({@code :989-990}), and the
     * count lives beside them as {@code ProcessingLogic.calculatedParallels}. Shadowing the field is enough - the
     * class already implements this mixin, so no accessor interface is needed. It can be {@code null}: the deprecated
     * no-argument constructor leaves it so ({@code :238}), and {@link #pe$batchParallel} treats that as "unknown".
     */
    @Shadow protected ProcessingLogic processingLogic;

    @Override public void pe$settleSpectral() {
        final MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
        final PeSpectralLedger ledger = PeSpectralLedger.SHARED;
        final ItemStack[] items = mOutputItems;
        final FluidStack[] fluids = mOutputFluids;
        if (!ledger.isClaimedItems(items) || !ledger.isClaimedFluids(fluids)) {
            final PeSpectralRule rule = PeCelestialModules.spectralRule(machine);
            // The hot-ingot rewrite is a second and independent reason to settle this batch: a machine with no spectral
            // hatch still converts, so only "neither role" keeps the early exit this block has always had.
            final PeHotIngotConversion.Mode mode = PeCelestialModules.hotIngotMode(machine);
            if (rule != null || mode != null) {
                final long parallel = rule == null ? 0L : pe$batchParallel(machine, rule);
                // This settlement's own overflow rows, held aside until the batch is booked: the panel has to show a
                // batch's total, and the machine's queue cannot answer that - it keeps whatever earlier batches still
                // owe, so reading it back would count those amounts into this batch as well.
                final PeBatchOutputs queued = new PeBatchOutputs();
                // With a rule the raw array is claimed before the formula runs, exactly as before. Without one the
                // array still holds the recipe's own amounts, and a claim would buy it for the rest of its life and
                // withhold a bonus a hatch installed later still owes this batch: that path claims the array it
                // installs, and only once the rewrite has really changed it.
                final boolean claimItems = rule != null && ledger.claimItems(items);
                final boolean claimFluids = rule != null && ledger.claimFluids(fluids);
                // A channel an earlier settlement already claimed is not this settlement's to rewrite: it is neither
                // amplified again nor trimmed a second time.
                final boolean itemsSettled = rule != null && items != null && !claimItems;
                final boolean fluidsSettled = rule != null && fluids != null && !claimFluids;
                ItemStack[] worksItems = claimItems ? PeSpectralOutputs.items(items, rule, parallel, queued) : items;
                FluidStack[] worksFluids = claimFluids ? PeSpectralOutputs.fluids(fluids, rule, parallel, queued)
                    : fluids;
                ItemStack[] itemFloor = items;
                FluidStack[] fluidFloor = fluids;
                // The rewrite runs only where it can install every channel it writes: heat transfer nulls the hot rows
                // and appends fluid rows in the same pass, so doing half of it would report the same metal twice - once
                // as the row left in place and once as the melt. A batch that produced no fluid array at all keeps its
                // hot ingots for the same reason: there is no row to append to.
                final boolean convertible = mode != null
                    && items != null
                    && !itemsSettled
                    && !fluidsSettled
                    && (mode == PeHotIngotConversion.Mode.ZERO_COOLING || fluids != null);
                boolean rewrittenItems = false;
                boolean rewrittenFluids = false;
                if (convertible) {
                    // The floors are looked up by row identity, which is the one thing a rewrite changes; the class
                    // comment says why the raw array goes through the same rewrite to become the floor array.
                    final PeHotIngotConversion.Result floor = PeHotIngotConversion.convert(items, fluids, mode);
                    itemFloor = floor.items();
                    fluidFloor = floor.fluids();
                    final PeHotIngotConversion.Result paid = PeHotIngotConversion.convert(worksItems, worksFluids, mode);
                    if (paid.changed()) {
                        // The volume is read off the rows the rewrite appended, not derived from the consumed count: an
                        // ingot row is 144 mB and a nugget row 16, so a batch holding both has no single factor.
                        final long melt = mode == PeHotIngotConversion.Mode.HEAT_TRANSFER
                            ? pe$appendedMelt(worksFluids, paid.fluids())
                            : 0L;
                        pe$reportConversion(machine, mode, worksItems, paid.items(), melt);
                        worksItems = paid.items();
                        worksFluids = paid.fluids();
                        rewrittenItems = true;
                        // Zero cooling writes no fluid, so the fluid array is not this settlement's to install.
                        rewrittenFluids = mode == PeHotIngotConversion.Mode.HEAT_TRANSFER;
                    }
                    // The queued half of this batch is rewritten here too, and under the very same condition: the panel
                    // books it below out of this ledger and the delivery point only offers it on a later tick, so a row
                    // converted anywhere else would show one batch in two forms at once. It happens before the merge for
                    // that reason, and a configuration the condition refuses - heat transfer into a machine with no
                    // fluid array to append the melt to - therefore keeps its hot ingots here as well, instead of leaving
                    // the machine holding an amount that none of its outputs can take.
                    if (!queued.isEmpty()) {
                        final BigInteger moved = queued.convertHotIngots(mode);
                        if (moved != null) pe$reportQueuedConversion(machine, mode, moved, queued.convertedMelt());
                    }
                }
                ItemStack[] settledItems = null;
                FluidStack[] settledFluids = null;
                if (claimItems || rewrittenItems) {
                    settledItems = PeSpectralSpaceGate.items(machine, worksItems, itemFloor);
                    ledger.claimItems(settledItems);
                    mOutputItems = settledItems;
                }
                if (claimFluids || rewrittenFluids) {
                    settledFluids = PeSpectralSpaceGate.fluids(machine, worksFluids, fluidFloor);
                    ledger.claimFluids(settledFluids);
                    mOutputFluids = settledFluids;
                }
                if (rule != null && (settledItems != null || settledFluids != null)) {
                    ledger.overflowFor(machine).merge(queued);
                    pe$recordSettled(settledItems, settledFluids, queued);
                }
            }
        }
        pe$deliverQueued(machine);
    }

    /**
     * How many copies the batch that produced these arrays made, or {@code 0} when this machine cannot say.
     *
     * <p><b>Why the number is needed at all.</b> GT multiplies the parallel count into every output amount before
     * this settle runs, so the array alone cannot tell {@code n^E} from {@code (n/P)^E * P}: the two orders differ
     * only by where that factor sits relative to the exponent, and without the factor there is nothing to divide out.
     * {@link PeSpectralRule#amplifyFirst()} is false for the historical order, which is why nothing is read on that
     * path - the common case pays no lookup for a number it would not use.
     *
     * <p><b>Where the number comes from.</b> {@code ProcessingLogic.applyRecipe} stores the helper's parallel count
     * ({@code ProcessingLogic.java:65}, written at {@code :467}) and only {@code clear()} resets it ({@code :340}),
     * which the next {@code process()} call does - after the arrays this settle is holding have been copied out
     * ({@code MTEMultiBlockBase.java:989-990}). The public getter {@code getCurrentParallels()} ({@code :599}) reads
     * it, so no accessor mixin is required.
     *
     * <p><b>Only the lookup lives here.</b> Whether the order needs a count at all, whether the number is usable and what a
     * missing one reports are {@link PeSpectralOutputs#pe$needParallel}'s three decisions, shared with the Eye of Harmony
     * completion; this method only supplies the number, because this machine keeps it nowhere else.
     */
    private long pe$batchParallel(MTEMultiBlockBase machine, PeSpectralRule rule) {
        final ProcessingLogic logic = processingLogic;
        return PeSpectralOutputs.pe$needParallel(rule, logic == null ? 0L : logic.getCurrentParallels(), machine);
    }

    /**
     * One line per rewritten batch: where, which form, how many rows, and how much metal left the machine as that form.
     *
     * <p><b>Why the amounts are read off the two arrays instead of off the recipe.</b> The rewrite is the only thing that
     * knows which rows it touched, and it answers by handing back different arrays; the rows whose reference changed are
     * exactly the rewritten ones, so comparing the pair costs one pass and no second reading of GT's material data. The
     * solid form is the count of rows consumed, the molten one the millibuckets of the fluid rows the same rewrite appended
     * ({@link #pe$appendedMelt}) - the volume each of them was written with, summed, not a factor applied to the count.</p>
     *
     * <p><b>Why the molten total is not the consumed count times 144.</b> The form mapping is per prefix - 144 mB for an
     * ingot, 16 for a nugget, and one batch can hold both - so no single factor turns a count into a volume: that product
     * made a nugget row nine times too large and a mixed batch meaningless, while this line is what a player reads to check
     * the volume a hatch really delivered.</p>
     *
     * <p><b>Why this cannot spam.</b> It is reached only from a settlement that really rewrote something, and that
     * settlement claims the arrays it installs, so one batch converts - and reports - once. The line carries the
     * {@code [PE} prefix, so {@code gt_hatch.cfg: diagnostics=false} turns it off together with every other diagnostic of
     * this integration, the same way it silences {@link PeSpectralSpaceGate}.</p>
     */
    private void pe$reportConversion(MTEMultiBlockBase machine, PeHotIngotConversion.Mode mode, ItemStack[] before,
        ItemStack[] after, long melt) {
        int rows = 0;
        long hotIngots = 0L;
        for (int i = 0; i < before.length; i++) {
            final ItemStack stack = before[i];
            // An unchanged row is the very stack object that came in; a rewritten one is a new stack or a null.
            if (stack == null || stack == after[i]) continue;
            rows++;
            hotIngots += stack.stackSize;
        }
        final boolean molten = mode == PeHotIngotConversion.Mode.HEAT_TRANSFER;
        final IGregTechTileEntity base = machine.getBaseMetaTileEntity();
        PELogger.logInfo("[PEHot] " + (base == null ? "unplaced"
            : base.getXCoord() + "/" + base.getYCoord() + "/" + base.getZCoord()) + " " + mode + " rows=" + rows + " "
            + (molten ? "mB=" + melt : "ingots=" + hotIngots));
    }

    /**
     * The millibuckets {@link PeHotIngotConversion#convert} wrote into a fluid array: its own new rows, added up.
     *
     * <p><b>Why the rows are summed instead of the count being multiplied.</b> What one consumed stack becomes differs by
     * prefix - an ingot 144 mB, a nugget 16 ({@link PeHotIngotConversion}) - and a batch holds whatever the recipe
     * produced, so the count carries no factor at all. The appended rows carry the volumes the rewrite computed as it
     * wrote them, which also makes a total split into several rows at {@link Integer#MAX_VALUE} exact rather than short.</p>
     *
     * <p><b>Why the diff is a reference comparison.</b> The rewrite copies the array and replaces only what it converts,
     * so a row it kept is the same object at the same index and a row it wrote is a fresh {@code FluidStack} placed after
     * the last occupied row. Nothing else is paid: this runs only inside a settlement that really rewrote rows, and it
     * touches the fluid array alone.</p>
     */
    private static long pe$appendedMelt(FluidStack[] before, FluidStack[] after) {
        long melt = 0L;
        for (int i = 0; i < after.length; i++) {
            final FluidStack stack = after[i];
            if (stack == null || (before != null && i < before.length && before[i] == stack)) continue;
            melt += stack.amount;
        }
        return melt;
    }
    /**
     * Offers what a settlement could not put in a stack to the machine's own exact-output bus.
     *
     * <p>{@code PeBatchOutputs#deliver} removes a row only when the bus reports it stored that row, so a refusal or a
     * full AE network costs one lookup and leaves the amount queued rather than dropping it. The role test is the same
     * one the bus itself enforces: offering to a bus whose output role is off would be a retry that can never succeed.
     * An amount no bus of this machine takes stays queued - it is the product of a recipe the player already paid for,
     * and the alternative is deleting it on the tick it was made.</p>
     *
     * <p><b>Which part of the hot-ingot rewrite is left here.</b> A settlement splits one output identity: the array
     * half is rewritten before it is installed and the half above {@code PeSpectralOutputs.ONE_ROW} is rewritten before
     * it is merged into this queue (both in {@code pe$settleSpectral}), so a batch booked today arrives here already in
     * its target form and the call below is a no-op - {@link PeBatchOutputs#convertHotIngots} answers {@code null}
     * because the rewritten identity is no longer a hot ingot. What this side still covers is the history that rewrite
     * cannot have seen: rows an earlier build of this code queued as hot ingots, rows queued while no module was
     * installed, and a settlement whose half-settled channels refused the rewrite. It keeps the settlement's own
     * condition rather than applying unconditionally, because a heat transfer into a machine with no fluid array has
     * nowhere to put the melt and an offer cannot be taken back - the ME output bus cannot be counted on to refuse, its
     * room being unreadable ({@link PeSpectralSpaceGate} passes such a machine through untouched). A remainder left in
     * the queue is offered, and judged, again on the next tick, so refusing here costs nothing.</p>
     *
     * <p><b>Cost with no hot-ingot role.</b> After the two early returns the queue already has something in it, and the
     * only added work is the {@link PeCelestialModules#hotIngotMode} arbitration this tick's settlement has already paid
     * - a virtual call and one reference compare for a machine that is not a blast furnace. A {@code null} mode takes no
     * branch, allocates nothing and reads no ledger row, so the delivery below is the one this method has always made.</p>
     */
    private void pe$deliverQueued(MTEMultiBlockBase machine) {
        final PeBatchOutputs queued = PeSpectralLedger.SHARED.overflowOf(machine);
        if (queued == null || queued.isEmpty()) return;
        if (machine.mOutputBusses == null) return;
        // Before the first offer, because an offer cannot be taken back: a remainder delivered as a hot ingot is gone for
        // good, while a remainder still queued is rewritten again on the next tick.
        // The settlement's own condition, for the settlement's own reason: a melt this machine has no fluid array to
        // append to would be a row no output of it can take, and it would sit in the queue and pause the next recipe.
        final PeHotIngotConversion.Mode mode = PeCelestialModules.hotIngotMode(machine);
        if (mode != null && (mode == PeHotIngotConversion.Mode.ZERO_COOLING || mOutputFluids != null)) {
            final BigInteger hotIngots = queued.convertHotIngots(mode);
            if (hotIngots != null) pe$reportQueuedConversion(machine, mode, hotIngots, queued.convertedMelt());
        }
        for (MTEHatchOutputBus bus : machine.mOutputBusses) {
            if (!(bus instanceof MTEHatchProjectEBase)) continue;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) bus;
            if (!hatch.pe$roleEnabled(HatchRole.ME_OUTPUT_BUS)) continue;
            queued.deliver(hatch);
            if (queued.isEmpty()) return;
        }
    }

    /**
     * One line per drained rewrite: where, which form, and how much metal left the queue as that form.
     *
     * <p><b>Where the molten total comes from.</b> Not from the consumed count: {@link PeBatchOutputs#convertedMelt()} is
     * the sum of the very rows {@link PeBatchOutputs#convertHotIngots} wrote, sized by
     * {@link PeHotIngotConversion#convertEntry} with the form mapping as it wrote each one - 144 mB for an ingot row, 16
     * for a nugget row, and both at once in a mixed batch, which no single factor over the count can express. The solid
     * form still reports the count it consumed, one cooled ingot per hot ingot.</p>
     *
     * <p><b>Why this cannot spam.</b> It is reached only from a call that really rewrote rows, and the rewrite leaves no
     * hot ingot row behind, so a queue is reported once per batch that added hot rows to it. The line carries the
     * {@code [PE} prefix, so {@code gt_hatch.cfg: diagnostics=false} turns it off with every other diagnostic line.</p>
     */
    private void pe$reportQueuedConversion(MTEMultiBlockBase machine, PeHotIngotConversion.Mode mode,
        BigInteger hotIngots, BigInteger melt) {
        final boolean molten = mode == PeHotIngotConversion.Mode.HEAT_TRANSFER;
        final IGregTechTileEntity base = machine.getBaseMetaTileEntity();
        PELogger.logInfo("[PEHot] " + (base == null ? "unplaced"
            : base.getXCoord() + "/" + base.getYCoord() + "/" + base.getZCoord()) + " " + mode + " queued "
            + (molten ? "mB=" + melt : "ingots=" + hotIngots));
    }

    /**
     * The panel's copy of one settlement: every row's <em>total</em>, which no single carrier holds.
     *
     * <p>A settled row is split at {@code PeSpectralOutputs.ONE_ROW}: the stack carries what an {@code int} can, and
     * {@link PeBatchOutputs} keeps the rest as a {@code BigInteger} (see {@code PeSpectralOutputs.items:237-242}).
     * Booking either half alone would understate the batch by orders of magnitude - a 3.2e15 batch shows as 2.15e9 -
     * so the two are added at the same identity and handed over as one ledger. The arrays read are the settled ones,
     * i.e. after the formula and after the space gate; the raw recipe arrays are never touched here.</p>
     *
     * <p>Booked only where the batch is booked, and only for the channels this call settled. An amount the exact
     * output bus has not stored yet stays in the queue and stays in this total: it is the product of a recipe the
     * player already paid for, so it is shown as produced rather than hidden until the bus accepts it.</p>
     */
    private void pe$recordSettled(ItemStack[] items, FluidStack[] fluids, PeBatchOutputs queued) {
        final PeBatchOutputs total = new PeBatchOutputs();
        total.add(items, fluids);
        total.merge(queued);
        ((PeWideController) (Object) this).pe$recordSettledOutputs(total);
    }

    // SNL overrides both checkProcessing and runMachine, but accepts each batch through this final GT method.
    @Inject(method = "checkRecipe()Z", at = @At("RETURN"), require = 1)
    private void pe$afterRecipeAccepted(CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ()) pe$settleSpectral();
    }

    @Inject(method = "checkProcessing", at = @At("RETURN"), require = 1)
    private void pe$processing(CallbackInfoReturnable<CheckRecipeResult> result) {
        if (result.getReturnValue().wasSuccessful()) pe$settleSpectral();
    }

    @Inject(method = "checkRecipe(Lnet/minecraft/item/ItemStack;)Z", at = @At("RETURN"), require = 1)
    private void pe$legacy(ItemStack stack, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValue()) pe$settleSpectral();
    }

    @Inject(method = "runMachine", at = @At(value = "INVOKE",
        target = "Lgregtech/api/metatileentity/implementations/MTEMultiBlockBase;onRunningTick(Lnet/minecraft/item/ItemStack;)Z"), require = 1)
    private void pe$beforeCompletion(gregtech.api.interfaces.tileentity.IGregTechTileEntity tile, long tick,
        CallbackInfo callback) {
        pe$settleSpectral();
    }

    /**
     * Saved arrays are final: they hold the amounts the save was taken with, and a reload gives them new identities
     * that no earlier claim could cover.
     *
     * <p>The claim is what keeps a settle in the same tick as the load from paying them again. It is also why this hook
     * cannot simply be dropped: the array from NBT was never seen by {@link PeSpectralLedger#SHARED}, so nothing else
     * would know it is paid.</p>
     */
    @Override public void pe$loadedSpectral() {
        PeSpectralLedger.SHARED.claimItems(mOutputItems);
        PeSpectralLedger.SHARED.claimFluids(mOutputFluids);
    }

    /**
     * The queued amounts travel with the machine, because a reload builds a new instance and a new identity.
     *
     * <p>Without this the overflow ledger dies with the old object and the bonus that no stack could carry is lost at
     * every world load - the one loss this design exists to avoid. {@link PeBatchOutputs#save()} already encodes each
     * amount as a {@code byte[]}, so a queued amount wider than a long survives the round trip.</p>
     */
    @Inject(method = "saveNBTData", at = @At("RETURN"), require = 1)
    private void pe$save(net.minecraft.nbt.NBTTagCompound tag, CallbackInfo callback) {
        final PeBatchOutputs queued = PeSpectralLedger.SHARED.overflowOf(this);
        if (queued != null && !queued.isEmpty()) tag.setTag("peSpectralOverflow", queued.save());
    }

    @Inject(method = "loadNBTData", at = @At("RETURN"), require = 1)
    private void pe$loaded(net.minecraft.nbt.NBTTagCompound tag, CallbackInfo callback) {
        pe$loadedSpectral();
        final PeBatchOutputs restored = PeBatchOutputs.load(tag.getCompoundTag("peSpectralOverflow"));
        if (restored.isEmpty()) return;
        PeSpectralLedger.SHARED.overflowFor(this).merge(restored);
    }
}
