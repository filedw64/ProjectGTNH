package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.objects.ItemData;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.OverclockCalculator;
import gregtech.api.util.ParallelHelper;
import gregtech.common.tileentities.machines.IDualInputHatch;
import gregtech.common.tileentities.machines.multi.MTEPCBFactory;

/**
 * <b>The host side of the PCB yield parameters: which machine runs on them, and the five places a recipe check has to be
 * rewritten when it does.</b> {@link PePcbFormula} owns the arithmetic and {@link PePcbParams} owns the ten numbers; this
 * class is the only place that decides whether a given recipe check is a PCB check at all, reads the line width the
 * formula needs, and hands {@code ParallelHelper} the four calculators the settled numbers become.
 *
 * <p><b>The gate.</b> The module is on for a machine when a block of this mod that <em>carries</em> {@link
 * HatchRole#PCB_FACTORY} (paired with a functional port, which {@code pe$supportsRole} answers) has that row switched
 * <em>on</em> ({@code pe$roleEnabled}, which already folds the global {@code gt_hatch.cfg} switch), the machine is a
 * {@code MTEPCBFactory}, and the ten parameters pass the formula's own domain check. Anything else - no hatch, row off,
 * no machine of that type, parameters a hand edited save pushed out of range - answers {@code null} and every hook below
 * then leaves GregTech's own body untouched, byte for byte. A throw from {@code pe$formula} is caught on purpose: an
 * illegal parameter set is a normal state of a save file, and it must degrade to "GregTech again", never to a crash and
 * never to a half taken over check.</p>
 *
 * <p><b>Which block, when there are several.</b> {@link PeBigParallel#pe$allHatches} order, first one wins: the lookup
 * walks the machine's blocks and returns the first whose PCB row is on. No numeric arbitration between two parameter sets
 * - a machine that wants a different board is expected to switch the other rows off, and a settlement that averaged or
 * maximised two panes would be a number no player could point at.</p>
 *
 * <p><b>The line width is not one of the ten.</b> {@code W = 100 um / mRoughnessMultiplier}, read straight off the
 * machine's existing roughness control through {@link Machine}: that control is already the width in um for every value
 * it offers ({@code m = 1} is the 100 um default, {@code m = 2} is 50 um, {@code m = 0.5} is 200 um), so no field, no GUI
 * control and no packet is added for it. A machine whose multiplier is not a finite positive number answers "module off"
 * rather than a width of infinity.</p>
 *
 * <h2>The five rewrites, and why they land in one injected method</h2>
 *
 * <p>{@code MTEPCBFactory} builds its {@code ProcessingLogic} as an anonymous inner class
 * ({@code MTEPCBFactory.java:580-636}), so the three overrides that carry the roughness - {@code validateRecipe},
 * {@code createOverclockCalculator} and {@code createParallelHelper} - live on a class whose name only javac knows. They
 * are not touched. Instead this host hooks {@code ParallelHelper.determineParallel} at its head, which is the one place
 * where the helper is already fully configured <em>and</em> nothing has been settled yet
 * ({@code ProcessingLogic.validateAndCalculateRecipe:442-445} builds the helper, the calculator and
 * {@code helper.setCalculator}, then calls {@code build()}):</p>
 * <ul>
 * <li><b>duration</b> - {@code OverclockCalculator.setDurationModifier(Mt)}. The anonymous class set {@code m^2} a moment
 * earlier ({@code :625}); the setter is a plain assignment ({@code OverclockCalculator.java:166-168}) and the duration is
 * {@code recipe.mDuration * modifier} ({@code :334}), so this one call turns the duration into {@code base * Mt} and
 * touches neither {@code setDurationDecreasePerOC} nor {@code setNoOverclock} nor {@code setEUtDiscount} nor the x4 OC EU
 * ({@code :623-626} all keep the values GregTech's body wrote).</li>
 * <li><b>item products</b> - {@code setCustomItemOutputCalculation} ({@code ParallelHelper.java:267}, applied at
 * {@code :547-549} instead of the random path at {@code :553-563}), which is also how the chance multiplier
 * ({@code :634}) stops mattering: the substituted function never reads {@code chanceMultiplier}.</li>
 * <li><b>fluid products</b> - {@code setCustomFluidOutputCalculation} ({@code :277}, applied at {@code :568-570}). Only
 * so that a swallowed batch produces <em>nothing</em>; the amounts are GregTech's own {@code amount * parallels}.</li>
 * <li><b>parallels and inputs</b> - {@code setMaxParallelCalculator} ({@code :285}, read at {@code :481} and
 * {@code :515}) together with {@code setInputConsumer} ({@code :293}, read at {@code :492} and {@code :517}). The two are
 * replaced as a pair on purpose: a batch sized by scaled inputs but charged at the recipe's own amounts (or the other way
 * round) is a machine that pays for one thing and is given another.</li>
 * </ul>
 *
 * <p><b>Installed last, and that is the decision.</b> The head of {@code determineParallel} runs after everything the
 * machine and this mod's other settlements put into the helper - {@code PeBigParallelHelper.pe$installOutputPolicy},
 * a prepaid reservation, an output policy installed from outside - and after {@code helper.setCalculator(calculator)}. A
 * PCB factory whose row is on therefore runs the PCB settlement even if another row of this mod also wanted to settle its
 * batch; two settlements cannot both own the same {@code currentParallel}, and the one the player bought the pane for is
 * this one. A machine that never switched the row on is not reached at all.</p>
 *
 * <h2>The input ledger: the one state machine</h2>
 *
 * <p>{@code Mc < 1} makes {@code floor(base * Mc)} lose a fraction per execution, so the fractions are carried. One
 * {@link Ledger} per machine in a {@link WeakHashMap} keyed by the machine (the value holds no reference back to it, so a
 * machine that is unloaded and collected takes its ledger with it); it holds one {@code double} per <em>merged</em> input
 * slot - items first, then fluids, which are merged exactly the way {@code GTRecipe.getCachedCombinedItemInputs}
 * ({@code :443-456}) and its fluid map merge them - and one {@code java.util.Random} for the roll. A charge for
 * {@code n} recipes takes {@code max(1, floor(residue + base * Mc * n))} and leaves {@code residue + base * Mc * n} minus
 * its floor behind, so the residue stays in {@code [0,1)} and the rounding error does not grow with the parallel count.
 * Nothing is written to NBT: an unloaded machine's residue is gone, which is the price of a memory-only ledger and is
 * accepted. The residue is also zeroed whenever the structure is (re)formed, through {@link #pe$reset} called from the
 * structure check hook - a machine that lost its shape should not come back holding half an item of credit per slot.</p>
 *
 * <p><b>Slot indices are positional.</b> The ledger is indexed by the position in the merged input list, so two different
 * PCB recipes can hand each other a residue of less than one item per slot. That bound is the whole reason the array is a
 * {@code double} per slot and not a per recipe map: the drift is smaller than one item and cannot accumulate into a
 * discount a player could spend.</p>
 */
public final class PePcbHost {

    /**
     * What a PCB factory has to answer for its own line width. Implemented by {@code PeGtPcbFactoryMixin}, which is the
     * only place {@code mRoughnessMultiplier} is shadowed - the field is private, and neither a mixin on the rectangle's
     * neighbours nor a copy of the field would be the same number.
     */
    public interface Machine {

        /** The machine's roughness multiplier, the value the panel's width slider moves. */
        float pe$pcbRoughness();

        /**
         * Writes that same multiplier - the one field a width is made of here, since {@code W = 100 / m}. The machine's own
         * NBT already persists the field, so the host adds no save key of its own for the width.
         */
        void pe$setPcbRoughness(float multiplier);
    }

    /** The full efficiency a machine reports while the module is on ({@code MTEPCBFactory.java:683-685} carries {@code 10000 * m}). */
    public static final int PE_FULL_EFFICIENCY = 10000;

    /**
     * <b>The celestial override, which replaces the whole formula.</b> With the celestial switch on, the four numbers and the
     * six flags are not read at all: the answer is these three material factors and this yield, so the only thing the
     * machine still pays for is the fluid row below. Values a player cannot move, which is why they are constants.
     */
    public static final double PE_CELESTIAL_MY = 6.00;
    public static final double PE_CELESTIAL_MT = 0.002;
    public static final double PE_CELESTIAL_MC = 0.3;
    public static final double PE_CELESTIAL_ETA = 1.0;

    /** Celestial tin: {@code 144 L x 9} per recipe, i.e. the {@code S} row nine times over. */
    private static final long PE_CELESTIAL_TIN_X = 9L;
    /** Celestial polymer: the settled row's amount {@code x 16} per recipe. */
    private static final long PE_CELESTIAL_POLYMER_X = 16L;

    /** The width slider's own domain in um, the same {@code [0.5, 2.0]} the multiplier behind it can express. */
    private static final double PE_W_MIN_UM = 50.0;
    private static final double PE_W_MAX_UM = 200.0;

    /** The {@code matterFlag} of a surface charge: scaled by the batch, as opposed to a fixed per execution matter charge. */
    private static final int PE_NO_FLAG = -1;

    private static final ItemStack[] PE_NO_ITEMS = new ItemStack[0];
    private static final FluidStack[] PE_NO_FLUIDS = new FluidStack[0];
    private static final Demand[] PE_NO_DEMANDS = new Demand[0];

    /** Names already reported missing: one diagnostic line per absent fluid, never one per recipe check. */
    private static final Set<String> PE_MISSING = new HashSet<>();

    /** One ledger per machine, weakly keyed: an unloaded machine's residue and dice are collected with it. */
    private static final WeakHashMap<MTEMultiBlockBase, Ledger> PE_LEDGERS = new WeakHashMap<>();

    private PePcbHost() {}

    // --- the gate --------------------------------------------------------------------------------------------------------

    /**
     * The parameters of the first block of this mod in {@code machine} whose {@link HatchRole#PCB_FACTORY} row is on, or
     * {@code null} when the machine has no such block. Half of the gate: {@link #pe$result} adds the formula's own domain
     * check, and {@link #pe$install} adds the machine type and the recipe.
     *
     * <p>The block's own instance is handed back, never a copy: {@code PePcbParams} is the object the panel writes and the
     * save file reads ({@code MTEHatchProjectEBase.java:5091}), so a copy would be a snapshot of a different recipe check
     * than the one being settled. It is read only here - this class never writes a parameter.</p>
     */
    public static PePcbParams pe$params(MTEMultiBlockBase machine) {
        if (machine == null) return null;
        try {
            final List<MTEHatchProjectEBase> hatches = PeBigParallel.pe$allHatches(machine);
            for (int i = 0, size = hatches.size(); i < size; i++) {
                final MTEHatchProjectEBase hatch = hatches.get(i);
                if (hatch == null || !hatch.pe$supportsRole(HatchRole.PCB_FACTORY)) continue;
                if (!hatch.pe$roleEnabled(HatchRole.PCB_FACTORY)) continue;
                return hatch.pe$pcbParams();
            }
        } catch (Throwable t) {
            PEDiagnostics.note("PePcbHost.pe$params", t);
        }
        return null;
    }

    /** The line width in um the machine's roughness control stands for: {@code 100 / m}, i.e. the panel's own um value. */
    public static double pe$wUm(IVoidable machine) {
        if (!(machine instanceof Machine)) return Double.NaN;
        final float multiplier = ((Machine) machine).pe$pcbRoughness();
        if (!(multiplier > 0.0f) || Float.isInfinite(multiplier) || Float.isNaN(multiplier)) return Double.NaN;
        return PePcbFormula.PE_DEFAULT_W / multiplier;
    }

    /**
     * Sets the machine's line width, in um, by writing the multiplier the machine already owns: {@code m = 100 / W}, the
     * inverse of {@link #pe$wUm}, so a read back of the width returns what was written to within the {@code float} the
     * field can hold.
     *
     * <p>A width that is not a finite positive number is refused and nothing is written. A legal one outside the control's
     * own domain is clamped into it rather than refused: {@code W} can only leave as {@code [50, 200] um} (that is
     * {@code m} in {@code [0.5, 2.0]}), which is the range the panel's slider can reach back from, so a request of 1 um is
     * stored as 50 um instead of as a value no button could undo.</p>
     *
     * @return whether the machine was written to; {@code false} for a machine that does not carry this control at all
     */
    public static boolean pe$setLineWidthUm(IVoidable machine, double wUm) {
        if (!(machine instanceof Machine)) return false;
        if (!(wUm > 0.0) || Double.isInfinite(wUm) || Double.isNaN(wUm)) return false;
        final double clamped = Math.min(PE_W_MAX_UM, Math.max(PE_W_MIN_UM, wUm));
        ((Machine) machine).pe$setPcbRoughness((float) (PePcbFormula.PE_DEFAULT_W / clamped));
        return true;
    }

    /**
     * The settled yield numbers, or {@code null} when the module is off for this machine. This is the whole gate in one
     * call: {@code MTEPCBFactory}, a block of this mod carrying the PCB row switched on, a finite positive width, and
     * parameters the formula accepts. Cheap enough to be asked per call, and asked per call on purpose - a player who
     * edits a parameter expects the next recipe check to see the new number, so nothing here is cached across checks.
     *
     * <p><b>The celestial switch bypasses the formula instead of feeding it.</b> A block with it on answers the four fixed
     * numbers of {@link #PE_CELESTIAL_MY} and does not read {@code D/C/L/W} or any of the six flags, so neither the width
     * check nor the parameter domain can refuse such a machine: there is nothing to refuse.</p>
     */
    public static PePcbFormula.Result pe$result(IVoidable machine) {
        if (!(machine instanceof MTEPCBFactory) || !(machine instanceof MTEMultiBlockBase)) return null;
        final PePcbParams params = pe$params((MTEMultiBlockBase) machine);
        if (params == null) return null;
        if (params.pe$celestial()) {
            return PePcbFormula.pe$of(PE_CELESTIAL_MY, PE_CELESTIAL_MT, PE_CELESTIAL_MC, PE_CELESTIAL_ETA);
        }
        final double wUm = pe$wUm(machine);
        if (!(wUm > 0.0) || Double.isInfinite(wUm) || Double.isNaN(wUm)) return null;
        // c <= 2w: the fourth cross limit, and the only one the block cannot see because the line width is the host's.
        // A machine that breaks it does not take over - it runs GregTech's own numbers, the same answer this method gives
        // for every other reason it cannot settle.
        final double c = params.pe$c() / PePcbFormula.PE_DEFAULT_C;
        if (c > PePcbParams.PE_CROSS_FACTOR * (wUm / PePcbFormula.PE_DEFAULT_W)) return null;
        try {
            // Read under the block's own flag policy rather than under the red matter hatch's: which flags may stand together
            // is a property of the block ({@code PePcbParams.pe$multiFlags()}), enforced where the flags are written and
            // checked by its own {@code pe$valid}. The arithmetic sums whatever set it is handed, so a celestial hatch with
            // S+O+M+R on gets a price - and a red matter hatch keeps exactly the exclusive reading it had before.
            return PePcbFormula.pe$compute(params.pe$formula(wUm), params.pe$multiFlags());
        } catch (RuntimeException illegalParameters) {
            // Out of domain: the machine runs GregTech's own numbers. Silent by design - a hand edited save must not fill
            // the log once per recipe check - and the panel's own pe$valid() is where the player is told.
            return null;
        }
    }

    /** Whether the module is on for {@code machine}; the question {@code getMaxEfficiency} asks. */
    public static boolean pe$enabled(IVoidable machine) {
        return pe$result(machine) != null;
    }

    /** Drops the input ledger and the roll of {@code machine}; called when its structure is (re)formed. */
    public static void pe$reset(MTEMultiBlockBase machine) {
        if (machine == null) return;
        synchronized (PE_LEDGERS) {
            PE_LEDGERS.remove(machine);
        }
    }

    // --- the takeover ----------------------------------------------------------------------------------------------------

    /**
     * Rewrites one recipe check of a PCB factory, or does nothing at all.
     *
     * <p>Called from the head of {@code ParallelHelper.determineParallel}, i.e. before anything is settled: the helper's
     * recipe, machine, inputs and calculator are final by then, and every calculator installed here is read by the body
     * that follows. Everything fallible - the formula, the merged input lists, the ledger lookup - happens before the
     * first setter touches the helper, so a throw cannot leave a check half rewritten: the outer guard reports it and the
     * helper keeps whatever the machine and the other settlements gave it.</p>
     */
    public static void pe$install(ParallelHelper helper, IVoidable machine, GTRecipe recipe,
        OverclockCalculator calculator) {
        if (helper == null || machine == null || recipe == null) return;
        try {
            final Takeover takeover = pe$open(machine, recipe);
            if (takeover == null) return;
            if (calculator != null) calculator.setDurationModifier(takeover.result.mt);
            helper.setCustomItemOutputCalculation(parallels -> pe$itemOutputs(takeover, parallels));
            helper.setCustomFluidOutputCalculation(parallels -> pe$fluidOutputs(takeover, parallels));
            final MTEMultiBlockBase key = machine instanceof MTEMultiBlockBase ? (MTEMultiBlockBase) machine : null;
            helper.setMaxParallelCalculator(
                (settledRecipe, limit, fluids, items) -> pe$maxParallel(key, takeover, limit, fluids, items));
            helper.setInputConsumer(
                (settledRecipe, parallels, fluids, items) -> pe$consume(key, takeover, parallels, fluids, items));
        } catch (Throwable t) {
            PEDiagnostics.note("PePcbHost.pe$install", t);
        }
    }

    /**
     * The per check state: the settled numbers, one roll, the ledger rows this recipe's inputs are charged to, and the
     * one surface flag plus the one matter flag read off the same block {@link #pe$result} was settled from.
     *
     * <p>The block's parameters are asked for a second time on purpose: {@link #pe$result} folds them into the numbers and
     * drops them, and a check that has to know <em>which</em> flags are on cannot read them back out of a yield. A block
     * that answers {@code null} here cannot be the block {@code pe$result} accepted, so the check degrades to GregTech's
     * own numbers rather than to a takeover with no flags.</p>
     *
     * <p><b>All six flags and the celestial switch are read, not two of them.</b> The old shape took the first flag of each
     * group, which was right only while the groups were exclusive; on a block that leaves them independent every flag that
     * is on is a charge of its own, and the celestial switch replaces the whole row. Both readings travel in the
     * {@link Takeover} so the limit and the charge are one decision.</p>
     */
    private static Takeover pe$open(IVoidable machine, GTRecipe recipe) {
        final PePcbFormula.Result result = pe$result(machine);
        if (result == null) return null;
        final MTEMultiBlockBase key = (MTEMultiBlockBase) machine;
        final PePcbParams params = pe$params(key);
        if (params == null) return null;
        final Ledger ledger;
        synchronized (PE_LEDGERS) {
            ledger = PE_LEDGERS.computeIfAbsent(key, ignored -> new Ledger());
        }
        final GTRecipe.RecipeItemInput[] items = pe$mergeItems(recipe);
        final Map<Fluid, Long> fluidCosts = pe$mergeFluids(recipe);
        final Takeover takeover = new Takeover(
            recipe,
            result,
            ledger.dice.nextDouble(),
            ledger.pe$balance(items.length + fluidCosts.size()),
            items,
            fluidCosts,
            pe$flagMask(params),
            params.pe$celestial());
        return takeover;
    }

    /**
     * The six flags as one int, one bit per flag, so {@code S+O+M+R} is a value rather than four branches. Which
     * combinations are reachable is the block's own rule - {@code PePcbParams.pe$setFlag} clears a group on the red matter
     * hatch and leaves all six independent on the celestial one - so the host does not arbitrate: it reads the set and
     * prices every member of it.
     */
    private static int pe$flagMask(PePcbParams params) {
        int mask = 0;
        for (int flag = PePcbParams.PE_PARAM_G; flag < PePcbParams.PE_PARAM_COUNT; flag++) {
            if (params.pe$flag(flag)) mask |= PE_FLAG_BIT(flag);
        }
        return mask;
    }

    /** One flag's bit in {@link #pe$flagMask}: its position past {@code PE_PARAM_G}. */
    private static int PE_FLAG_BIT(int flag) {
        return 1 << (flag - PePcbParams.PE_PARAM_G);
    }

    /** Merged exactly the way {@code GTRecipe.getCachedCombinedItemInputs} merges, over the same public helpers. */
    private static GTRecipe.RecipeItemInput[] pe$mergeItems(GTRecipe recipe) {
        final ItemStack[] inputs = recipe.mInputs;
        if (inputs == null || inputs.length == 0) return new GTRecipe.RecipeItemInput[0];
        final ArrayList<GTRecipe.RecipeItemInput> merged = new ArrayList<>(inputs.length);
        for (int i = 0; i < inputs.length; i++) {
            final ItemStack stack = inputs[i];
            if (stack == null) continue;
            GTRecipe.RecipeItemInput existing = null;
            for (int j = 0, size = merged.size(); j < size; j++) {
                if (merged.get(j)
                    .matchesType(stack)) {
                    existing = merged.get(j);
                    break;
                }
            }
            if (existing == null) merged.add(new GTRecipe.RecipeItemInput(stack, recipe.isNBTSensitive));
            else existing.inputAmount += stack.stackSize;
        }
        return merged.toArray(new GTRecipe.RecipeItemInput[0]);
    }

    /** The fluid side of the same merge: one cost per fluid, in recipe order so a slot index stays put. */
    private static Map<Fluid, Long> pe$mergeFluids(GTRecipe recipe) {
        final Map<Fluid, Long> costs = new LinkedHashMap<>();
        final FluidStack[] inputs = recipe.mFluidInputs;
        if (inputs != null) {
            for (int i = 0; i < inputs.length; i++) {
                final FluidStack stack = inputs[i];
                if (stack == null || stack.getFluid() == null) continue;
                costs.merge(stack.getFluid(), (long) stack.amount, Long::sum);
            }
        }
        return costs;
    }

    // --- products -------------------------------------------------------------------------------------------------------

    /**
     * The item products of one batch: {@code P = ceil(base * My * parallels)} per main output, {@code floor(P * eta)} of
     * them when the yield is above the deterministic threshold, all or nothing below it, and every output whose chance is
     * below {@code 10000} dropped entirely - a by-product of this factory is cancelled, not rolled.
     *
     * <p>The count itself is {@link PePcbFormula#pe$outputCount} with the per-recipe base already multiplied by the
     * parallel count, which is the same number the brief's {@code ceil(base * My * parallel)} names: the function's own
     * {@code ceil(base * my)} sees {@code base * parallel}. Its swallow draw is the same {@code roll} for every output of
     * the batch, so a swallowed batch is swallowed as a whole rather than slot by slot.</p>
     */
    private static ItemStack[] pe$itemOutputs(Takeover takeover, int parallels) {
        if (parallels <= 0) return PE_NO_ITEMS;
        if (takeover.swallowed) return PE_NO_ITEMS;
        final ArrayList<ItemStack> products = new ArrayList<>();
        final ItemStack[] outputs = takeover.recipe.mOutputs;
        if (outputs != null) {
            for (int i = 0; i < outputs.length; i++) {
                if (takeover.recipe.getOutputChance(i) < 10000) continue;
                final ItemStack origin = takeover.recipe.getOutput(i);
                if (origin == null || origin.stackSize <= 0) continue;
                final long amount = PePcbFormula.pe$outputCount(
                    (long) origin.stackSize * parallels,
                    takeover.result.my,
                    takeover.result.eta,
                    takeover.roll);
                ParallelHelper.addItemsLong(products, origin, amount);
            }
        }
        return products.toArray(PE_NO_ITEMS);
    }

    /** GregTech's own {@code amount * parallels} per fluid output, minus the batch when it is swallowed. */
    private static FluidStack[] pe$fluidOutputs(Takeover takeover, int parallels) {
        if (parallels <= 0) return PE_NO_FLUIDS;
        if (takeover.swallowed) return PE_NO_FLUIDS;
        final ArrayList<FluidStack> products = new ArrayList<>();
        final FluidStack[] outputs = takeover.recipe.mFluidOutputs;
        if (outputs != null) {
            for (int i = 0; i < outputs.length; i++) {
                final FluidStack origin = takeover.recipe.getFluidOutput(i);
                if (origin == null || origin.amount <= 0) continue;
                ParallelHelper.addFluidsLong(products, origin, (long) origin.amount * parallels);
            }
        }
        return products.toArray(PE_NO_FLUIDS);
    }

    // --- inputs ---------------------------------------------------------------------------------------------------------

    private static double pe$maxParallel(MTEMultiBlockBase machine, Takeover takeover, int request, FluidStack[] fluids,
        ItemStack[] items) {
        long limit = request;
        limit = pe$fluidLimit(takeover, fluids, limit);
        limit = pe$itemLimit(takeover, items, limit);
        limit = pe$treatmentLimit(machine, takeover, limit);
        return limit;
    }

    /**
     * The largest batch every item slot can pay for. Same shape as {@code GTRecipe.maxParallelCalculatedByInputs}
     * ({@code :583-617}) - absent slot answers zero, otherwise the smallest slot wins - with the per parallel cost
     * replaced by {@link #pe$charge}. The residue is only moved by {@link #pe$consume}, so asking the question twice
     * (GregTech asks it again for the batch extension, {@code ParallelHelper.java:515}) cannot charge anything.
     */
    private static long pe$itemLimit(Takeover takeover, ItemStack[] provided, long limit) {
        if (takeover.items.length == 0) return limit;
        if (provided == null) return 0;
        final ItemData[] unified = pe$associations(provided);
        for (int slot = 0; slot < takeover.items.length; slot++) {
            final GTRecipe.RecipeItemInput cost = takeover.items[slot];
            long available = 0;
            for (int i = 0; i < provided.length; i++) {
                final ItemStack stack = provided[i];
                if (stack == null || stack.stackSize <= 0) continue;
                if (!cost.matchesRecipe(unified[i], stack)) continue;
                available += stack.stackSize;
            }
            if (available <= 0) return 0;
            limit = pe$fit(
                takeover.balance[slot],
                cost.inputAmount * takeover.result.mc,
                available,
                limit);
            if (limit <= 0) return 0;
        }
        return limit;
    }

    /** The fluid side of the same question, one cost per fluid, matching GregTech's own {@code :557-581}. */
    private static long pe$fluidLimit(Takeover takeover, FluidStack[] provided, long limit) {
        if (takeover.fluidCosts.isEmpty()) return limit;
        if (provided == null) return 0;
        int slot = takeover.items.length;
        for (Map.Entry<Fluid, Long> cost : takeover.fluidCosts.entrySet()) {
            long available = 0;
            for (int i = 0; i < provided.length; i++) {
                final FluidStack stack = provided[i];
                if (stack == null || stack.amount <= 0) continue;
                if (stack.getFluid() != cost.getKey()) continue;
                available += stack.amount;
            }
            if (available <= 0) return 0;
            limit = pe$fit(takeover.balance[slot], cost.getValue() * takeover.result.mc, available, limit);
            if (limit <= 0) return 0;
            slot++;
        }
        return limit;
    }

    /**
     * The largest whole batch {@code n <= limit} whose charge fits {@code available}. The continuous solution is the
     * starting point ({@code charge} is {@code floor(residue + base*Mc*n)} plus the floor of one), and the two loops walk
     * the last step in each direction: flooring is monotone in {@code n}, so a handful of probes is exact and no closed
     * form of an inverted floor has to be written down.
     */
    private static long pe$fit(double residue, double perParallel, long available, long limit) {
        if (limit <= 0) return 0;
        long candidate = limit;
        if (perParallel > 0.0) {
            final double bound = (available + 1.0 - residue) / perParallel;
            final long whole = (long) Math.ceil(Math.min(bound, (double) limit)) - 1L;
            if (whole < candidate) candidate = Math.max(whole, 0L);
        }
        while (candidate > 0L && pe$charge(residue, perParallel, candidate) > available) candidate--;
        while (candidate < limit && pe$charge(residue, perParallel, candidate + 1L) <= available) candidate++;
        return candidate;
    }

    /**
     * What one input slot is charged for a batch of {@code parallels}: {@code max(1, floor(residue + base*Mc*parallels))}.
     * The floor of one is the rule the formula already states for a single recipe ({@link PePcbFormula#pe$inputCount}) -
     * a slot configured at all costs at least one item - and the residue is the fraction that rule would drop.
     */
    private static double pe$charge(double residue, double perParallel, long parallels) {
        final double settled = Math.floor(residue + perParallel * parallels);
        return settled < 1.0 ? 1.0 : settled;
    }

    /**
     * Charges one batch: the same numbers {@link #pe$charge} quoted, taken out of the provided arrays in place, plus the
     * surcharge {@link #pe$consumeTreatments} takes. The recipe's own cost goes first, so a batch that was checked to fit
     * can never lose litres it needs to the optional surcharge on the same fluid.
     */
    private static void pe$consume(MTEMultiBlockBase machine, Takeover takeover, int parallels, FluidStack[] fluids,
        ItemStack[] items) {
        if (parallels <= 0) return;
        pe$consumeFluids(takeover, parallels, fluids);
        pe$consumeItems(takeover, parallels, items);
        pe$consumeTreatments(takeover, parallels, pe$globalFluids(machine));
    }

    private static void pe$consumeFluids(Takeover takeover, int parallels, FluidStack[] provided) {
        if (takeover.fluidCosts.isEmpty() || provided == null) return;
        int slot = takeover.items.length;
        for (Map.Entry<Fluid, Long> cost : takeover.fluidCosts.entrySet()) {
            final double perParallel = cost.getValue() * takeover.result.mc;
            long remaining = (long) pe$charge(takeover.balance[slot], perParallel, parallels);
            takeover.balance[slot] = pe$residue(takeover.balance[slot], perParallel, parallels);
            for (int i = 0; i < provided.length && remaining > 0L; i++) {
                final FluidStack stack = provided[i];
                if (stack == null || stack.amount <= 0) continue;
                if (stack.getFluid() != cost.getKey()) continue;
                final long taken = Math.min(stack.amount, remaining);
                stack.amount -= (int) taken;
                remaining -= taken;
            }
            slot++;
        }
    }

    private static void pe$consumeItems(Takeover takeover, int parallels, ItemStack[] provided) {
        if (takeover.items.length == 0 || provided == null || provided.length == 0) return;
        final ItemData[] unified = pe$associations(provided);
        for (int slot = 0; slot < takeover.items.length; slot++) {
            final GTRecipe.RecipeItemInput cost = takeover.items[slot];
            final double perParallel = cost.inputAmount * takeover.result.mc;
            long remaining = (long) pe$charge(takeover.balance[slot], perParallel, parallels);
            takeover.balance[slot] = pe$residue(takeover.balance[slot], perParallel, parallels);
            for (int i = 0; i < provided.length && remaining > 0L; i++) {
                final ItemStack stack = provided[i];
                if (stack == null || stack.stackSize <= 0) continue;
                if (!cost.matchesRecipe(unified[i], stack)) continue;
                final long taken = Math.min(stack.stackSize, remaining);
                stack.stackSize -= (int) taken;
                remaining -= taken;
            }
        }
    }

    /** The fraction a batch leaves behind, {@code [0,1)}: one parallel's worth, so it never scales with the batch. */
    private static double pe$residue(double residue, double perParallel, int parallels) {
        final double raw = residue + perParallel * parallels;
        return raw - Math.floor(raw);
    }

    private static ItemData[] pe$associations(ItemStack[] provided) {
        final ItemData[] unified = new ItemData[provided.length];
        for (int i = 0; i < provided.length; i++) unified[i] = GTOreDictUnificator.getAssociation(provided[i]);
        return unified;
    }

    // --- the treatment surcharge: finish and matter grades ---------------------------------------------------------------

    /**
     * The largest batch whose surcharge the machine can pay: {@code limit} when it can, zero when it can not, so a recipe
     * never runs and is charged afterwards. The demand tested here is {@link #pe$demands} - the very call {@link
     * #pe$consumeTreatments} charges from - so "can this run" and "what is taken" are one number and cannot drift apart.
     *
     * <p>Zero rather than a smaller batch on purpose: a machine holding 100 L of gold for a batch of 64 boards has nothing
     * to fall back on, and the alternative - running the two boards the litres pay for - would report a yield the player
     * did not configure. Nothing owed means this method asks the fluid array nothing at all.</p>
     */
    private static long pe$treatmentLimit(MTEMultiBlockBase machine, Takeover takeover, long limit) {
        if (limit <= 0L) return 0L;
        if (!takeover.pe$treatmentsOwed()) return limit;
        final FluidStack[] pool = pe$globalFluids(machine);
        final Demand[] demands = pe$demands(takeover, limit, pool);
        if (demands == null) {
            // The polymer family has registered members but none of them covers this batch: an OSP surcharge that cannot
            // be paid is a surface row, so it is reported as one.
            pe$noteFluidGap(machine, false);
            return 0L;
        }
        for (int i = 0; i < demands.length; i++) {
            if (pe$supplied(demands[i].fluid, pool) < demands[i].litres) {
                // 物质行与表面行的区别只影响报什么话：两者都在 demands 里，都是液体，只有一句提示不一样。
                pe$noteFluidGap(machine, demands[i].matterFlag != PE_NO_FLAG);
                return 0L;
            }
        }
        return limit;
    }

    // --- the fluid report: why a PCB batch could not be settled -----------------------------------------------------------

    /**
     * <b>The one reason a PCB batch was refused that GregTech cannot name, and the two reasons it can.</b> The surcharge is
     * not part of the recipe: GT's own input check ({@code ProcessingLogic:388-392}) never looks at it, so a batch blocked by
     * it reaches {@code ParallelHelper.build()} and comes back as {@code currentParallel <= 0}
     * ({@code ParallelHelper:497-499}), i.e. GregTech's <b>INTERNAL_ERROR</b>. A player then sees "internal error" for a
     * machine that is only missing a fluid, which is exactly the case that made the three supply routes impossible to tell
     * apart in game.
     *
     * <p><b>Why a record and not a second computation.</b> The demand scales with the batch: {@link #pe$treatmentLimit}
     * judges the demanded parallel count, and only it holds that number together with the pool it judged against. Reporting
     * from anywhere else would either re-derive a batch size nobody settled on, or report "missing" for litres that were in
     * fact enough for one recipe but not for the batch the machine asked for. So the refusal is recorded here, at the one
     * point that knows, and {@code PeGtProcessingLogicMixin} turns it into the returned {@link CheckRecipeResult}.</p>
     *
     * <p><b>One field, cleared by the caller that owns the lifetime.</b> A recipe check is one thread and one call stack, so
     * the record is two static fields and no map: {@code PeGtProcessingLogicMixin} clears them at the head of
     * {@code ProcessingLogic.process()} and consumes them at its return. A machine id is kept beside the key so a record
     * written by one machine can never be answered to another.</p>
     */
    private static MTEMultiBlockBase pe$fluidGapMachine;
    private static String pe$fluidGapKey;

    /** {@link #pe$takeFluidGap} answered: a surface row ({@code G}/{@code S}/{@code A}/{@code O}) could not be paid. */
    public static final String LANG_SURFACE_FLUID = "pe_pcb_surface_fluid";
    /** {@link #pe$takeFluidGap} answered: a matter grade ({@code M}/{@code R}) could not be paid. */
    public static final String LANG_MATTER_FLUID = "pe_pcb_matter_fluid";

    /** Starts one recipe check: forgets whatever the previous one recorded. Called at the head of {@code process()}. */
    public static void pe$beginFluidGap() {
        pe$fluidGapMachine = null;
        pe$fluidGapKey = null;
    }

    /**
     * The language key naming why {@code machine}'s PCB batch lost its parallel count, or {@code null} when this check
     * recorded nothing (a machine without the row, a recipe refused for another reason, or a batch that fit). The record is
     * cleared as it is read, and a record belonging to another machine answers {@code null}.
     */
    public static String pe$takeFluidGap(MTEMultiBlockBase machine) {
        final String key = pe$fluidGapKey;
        final MTEMultiBlockBase owner = pe$fluidGapMachine;
        pe$fluidGapMachine = null;
        pe$fluidGapKey = null;
        return key != null && owner == machine ? key : null;
    }

    /** Records the refusal; the last one of a check wins, and a machine this method cannot key records nothing. */
    private static void pe$noteFluidGap(MTEMultiBlockBase machine, boolean matter) {
        if (machine == null) return;
        pe$fluidGapMachine = machine;
        pe$fluidGapKey = matter ? LANG_MATTER_FLUID : LANG_SURFACE_FLUID;
    }

    /**
     * <b>整台机器能看见的流体：额外流体（沉金/热风锡/沉银/OSP、暗物质、红物质）唯一的取液来源。</b>
     *
     * <p><b>为什么不是 {@code provided}。</b>GT 的配方检查是<b>逐个双输入仓独立试</b>的
     * （{@code MTEMultiBlockBase.doCheckRecipe:1039-1063}）：轮到某一个仓时，{@code ProcessingLogic.inputFluids} 只是
     * <em>那一个</em> inventory 的流体（{@code :1056}），两个仓的输入从不合并。只用它判额外流体的话，"样板给物品 + 存储
     * 总成给流体"这种分工永远跑不起来——样板那一路看不见存储仓 ME 里的流体，而存储仓那一路自己找不到物品配方。所以额外
     * 流体改成从本方法取的整机池里算，样板里写不写它都无所谓。</p>
     *
     * <p><b>池里是什么。</b>两路，都是 GT 与各仓自己读的那些<b>活对象</b>，不是副本：</p>
     * <ul>
     * <li>{@code machine.getStoredFluids()}（{@code MTEMultiBlockBase:1696-1732}）——机器真正的流体输入仓，包括
     * {@code MTEHatchInputME}；</li>
     * <li>每个 {@code mDualInputHatches} 成员的 {@code getAllFluids()}——样板仓推入的流体、以及存储总成按当前组暴露的 ME
     * 流体（{@code MTEHatchStockingInputPort#getFluidInputs}）。这正是"流体在存储仓里、物品在样板里"能成立的原因。</li>
     * </ul>
     *
     * <p><b>为什么降额就是扣料。</b>两路给的都是各仓自己也在量的同一个 {@code FluidStack}：样板仓量的是
     * {@code fluidInventory} 里的元素，存储总成量的是 {@code pe$exposedFluids} 里的元素并在 {@code pe$endRecipe} 里按
     * {@code saved - left} 的差值向 AE 结算。所以 {@link #pe$take} 就地减掉多少，那里就收多少——既不会重复扣，也不会扣了
     * 网络却没记账。</p>
     *
     * <p><b>按对象身份去重。</b>同一个 {@code FluidStack} 若同时出现在两路里（一个仓既是 {@code MTEHatchInput} 又是
     * {@code IDualInputHatch}，或两个列表持有同一个对象），求和会把它算两遍而只扣一遍，那就是凭空多出一份额度。身份集合
     * 挡掉这一种情况，代价是一次 {@code IdentityHashMap} 查表。</p>
     *
     * <p><b>绝不致命。</b>两路各自包在 try/catch 里：一个抛异常的仓只丢它自己那份，整机的配方检查照常进行。</p>
     */
    private static FluidStack[] pe$globalFluids(MTEMultiBlockBase machine) {
        if (machine == null) return PE_NO_FLUIDS;
        final ArrayList<FluidStack> pool = new ArrayList<>();
        final Set<FluidStack> seen = Collections.newSetFromMap(new IdentityHashMap<FluidStack, Boolean>());
        try {
            final List<FluidStack> stored = machine.getStoredFluids();
            if (stored != null) {
                for (int i = 0; i < stored.size(); i++) pe$pool(pool, seen, stored.get(i));
            }
        } catch (Throwable unreadableHatches) {
            PEDiagnostics.note("PePcbHost.pe$globalFluids.stored", unreadableHatches);
        }
        try {
            final List<IDualInputHatch> dual = machine.mDualInputHatches;
            if (dual != null) {
                for (int i = 0; i < dual.size(); i++) {
                    final IDualInputHatch hatch = dual.get(i);
                    if (hatch == null || !hatch.supportsFluids()) continue;
                    final FluidStack[] fluids = hatch.getAllFluids();
                    if (fluids == null) continue;
                    for (int j = 0; j < fluids.length; j++) pe$pool(pool, seen, fluids[j]);
                }
            }
        } catch (Throwable unreadableInventories) {
            PEDiagnostics.note("PePcbHost.pe$globalFluids.dual", unreadableInventories);
        }
        return pool.isEmpty() ? PE_NO_FLUIDS : pool.toArray(new FluidStack[pool.size()]);
    }

    /** One live stack into the pool, once: an empty stack and an object already pooled are both skipped. */
    private static void pe$pool(ArrayList<FluidStack> pool, Set<FluidStack> seen, FluidStack fluid) {
        if (fluid == null || fluid.amount <= 0 || !seen.add(fluid)) return;
        pool.add(fluid);
    }

    // --- the matter rows: fixed litres per execution --------------------------------------------------------------------

    /** Whether this execution still owes that matter grade: the flag is on, or the celestial row owes both grades. */
    private static boolean pe$matterOwed(Takeover takeover, int flag) {
        return !takeover.pe$matterPaid(flag) && (takeover.celestial || takeover.pe$flagOn(flag));
    }

    /**
     * Charges the surcharge of one batch: the same {@link #pe$demands} the limit above was settled from, taken out of the
     * machine-wide pool {@link #pe$globalFluids} hands back - the very same live stacks the owning hatch measures, so a
     * lowered amount here is a litre that hatch really loses. A fluid can sit in several slots, so every matching slot is
     * drawn from until the litres are met, and a fixed per execution charge is marked as paid here so a second charge in
     * the same execution cannot take it twice.
     */
    private static void pe$consumeTreatments(Takeover takeover, int parallels, FluidStack[] provided) {
        if (parallels <= 0 || provided == null) return;
        if (!takeover.pe$treatmentsOwed()) return;
        final Demand[] demands = pe$demands(takeover, parallels, provided);
        if (demands == null) return;
        for (int i = 0; i < demands.length; i++) {
            pe$take(demands[i].fluid, demands[i].litres, provided);
            // 物质行是"每次执行一次"的价：取过就记账，同一执行里的第二次调用因此不会再要第二份。
            if (demands[i].matterFlag != PE_NO_FLAG) takeover.pe$payMatter(demands[i].matterFlag);
        }
    }

    /**
     * <b>The one place a batch's fluid demand is computed.</b> Both the parallel limit and the charge call it, with the
     * batch size they are about, so an amount that blocks a recipe and an amount that is taken cannot disagree.
     *
     * <p><b>Every flag that is on is a demand of its own</b> - {@code G}/{@code S}/{@code A} at 144 L per recipe, {@code O}
     * through the polymer family, and {@code M}/{@code R} at a fixed {@link PePcbTreatmentFluids#PE_MATTER_LITRES} per
     * execution each - because a block whose six flags are independent can switch several of them on, and each one is work
     * the machine has to pay for. The set is read from {@link Takeover#flagMask}, never as "the first flag of a group", and
     * no demand may be dropped: a batch is blocked when any single one of them cannot be paid. A row whose name this pack
     * does not register contributes nothing - the documented degradation - and a fixed charge an execution has already
     * paid is not asked for again, which is what keeps the per execution amounts per execution when one check charges
     * twice: the single recipe check builds itself from one paid recipe ({@code ParallelHelper.java:485}), charges the rest
     * ({@code :490}), and batch mode adds its extra parallels with a second call ({@code :517}).</p>
     *
     * <p><b>The celestial row.</b> With the celestial switch on, the six flags are not read at all and the charge is the
     * fixed set in {@link #pe$celestialDemands}: tin at {@code 144 x 9} per recipe, the settled polymer at {@code row x 16}
     * per recipe, and {@code 2304} L each for dark and red matter, once per execution.</p>
     *
     * @return the litres to take out of {@code provided}, in drawing order; or {@code null} when no supplied fluid can pay
     *         for this batch at all, i.e. the polymer family has registered members but none the machine can pay for
     */
    private static Demand[] pe$demands(Takeover takeover, long parallels, FluidStack[] provided) {
        if (parallels <= 0L) return PE_NO_DEMANDS;
        if (!takeover.pe$treatmentsOwed()) return PE_NO_DEMANDS;
        final ArrayList<Demand> demands = new ArrayList<>(PePcbParams.PE_FLAG_COUNT);
        if (takeover.celestial) {
            if (!pe$celestialDemands(takeover, parallels, provided, demands)) return null;
        } else {
            for (int flag = PePcbParams.PE_PARAM_G; flag < PePcbParams.PE_PARAM_M; flag++) {
                if (!takeover.pe$flagOn(flag)) continue;
                if (!pe$selectFinish(takeover, flag, 1L, parallels, provided)) return null;
                final PePcbTreatmentFluids.Row row = takeover.finishRows[flag];
                if (row == null) continue;
                final Fluid fluid = pe$fluidOf(row);
                if (fluid != null) demands.add(new Demand(fluid, (long) row.amount * parallels, PE_NO_FLAG));
            }
        }
        pe$matterDemands(takeover, demands);
        return demands.toArray(PE_NO_DEMANDS);
    }

    /**
     * <b>The matter half of the demand list: a fixed amount per grade per execution, never scaled by the batch.</b> A batch
     * of 32 boards pays exactly what a batch of one pays, which is the whole difference between {@code M}/{@code R} and the
     * surface rows - {@link #pe$demands} multiplies those by the parallel count, and this method deliberately does not.
     *
     * <p>Both the limit and the charge come through here, so "can it run" and "what is taken" stay one number.
     * {@code takeover.pe$matterOwed} is what makes an amount per execution: once {@link #pe$consumeTreatments} has taken a
     * grade it marks it paid, so the second call inside one execution asks for nothing. A name this pack does not register
     * contributes nothing (the documented degradation), and the celestial tier owes both grades through the same check.</p>
     */
    private static void pe$matterDemands(Takeover takeover, ArrayList<Demand> demands) {
        for (int flag = PePcbParams.PE_PARAM_M; flag < PePcbParams.PE_PARAM_COUNT; flag++) {
            if (!pe$matterOwed(takeover, flag)) continue;
            final PePcbTreatmentFluids.Row row = pe$matterRow(flag);
            if (row == null) continue;
            final Fluid fluid = pe$fluidOf(row);
            if (fluid == null) continue;
            demands.add(new Demand(fluid, row.amount, flag));
        }
    }

    /** That matter grade's row, or {@code null} when this pack has no table for it. */
    private static PePcbTreatmentFluids.Row pe$matterRow(int flag) {
        final PePcbTreatmentFluids.Row[] rows = PePcbTreatmentFluids.pe$rows(flag);
        return rows == null || rows.length == 0 ? null : rows[0];
    }

    /**
     * The celestial row, in drawing order: tin, the settled polymer, dark matter, red matter. The two material charges are
     * fixed per execution, so both are owed on the first charge of an execution whatever the batch size is.
     *
     * @return {@code false} when the polymer family has registered members but none can pay for this batch
     */
    private static boolean pe$celestialDemands(Takeover takeover, long parallels, FluidStack[] provided,
        ArrayList<Demand> demands) {
        final PePcbTreatmentFluids.Row tin = PePcbTreatmentFluids.pe$rows(PePcbParams.PE_PARAM_S)[0];
        final Fluid tinFluid = pe$fluidOf(tin);
        if (tinFluid != null) {
            demands.add(new Demand(tinFluid, (long) tin.amount * PE_CELESTIAL_TIN_X * parallels, PE_NO_FLAG));
        }
        if (!pe$selectFinish(takeover, PePcbParams.PE_PARAM_O, PE_CELESTIAL_POLYMER_X, parallels, provided)) return false;
        final PePcbTreatmentFluids.Row polymer = takeover.finishRows[PePcbParams.PE_PARAM_O];
        if (polymer != null) {
            final Fluid polymerFluid = pe$fluidOf(polymer);
            if (polymerFluid != null) {
                demands.add(
                    new Demand(polymerFluid, (long) polymer.amount * PE_CELESTIAL_POLYMER_X * parallels, PE_NO_FLAG));
            }
        }
        // 天界档的物质不在这里点名：两个等级都算 owed（见 pe$matterOwed），由 pe$matterDemands 统一加进需求表，
        // 每次执行各收一份 PE_MATTER_LITRES 升。
        return true;
    }

    /**
     * Settles which fluid one surface flag is paid in, once per flag per check ({@link Takeover#finishRows}): a family with
     * one row is taken as it stands, the polymer family is asked for the cheapest member the machine can pay for the whole
     * batch, and a family with no registered member at all is free.
     *
     * <p>The choice is by <em>amount</em>, not by what is supplied: the family is listed in ascending amount order, so the
     * first member the machine has the litres for is the cheapest one - a machine supplying several polymers therefore
     * pays the least of them, exactly as a player would expect. A member this pack does not register cannot be supplied
     * and is skipped; when that leaves nothing to pick, the whole family degrades to free, which is the class note on
     * {@link PePcbTreatmentFluids}. The settled row is kept for the rest of the check, so a batch extension asking with a
     * smaller count cannot switch the machine to a different polymer - one check pays in one fluid.</p>
     *
     * @param scale how many times the row's own amount one recipe costs - {@code 1} for a plain surface row, {@code 9} for
     *        the celestial tin and {@code 16} for the celestial polymer; it moves the affordability test only, never the
     *        settled row
     * @return {@code false} when the family has registered members but none of them can pay for {@code parallels} recipes
     */
    private static boolean pe$selectFinish(Takeover takeover, int flag, long scale, long parallels,
        FluidStack[] provided) {
        if (takeover.finishSettled[flag]) return true;
        final PePcbTreatmentFluids.Row[] rows = PePcbTreatmentFluids.pe$rows(flag);
        if (rows == null || rows.length == 0) {
            takeover.finishSettled[flag] = true;
            return true;
        }
        if (rows.length == 1) {
            takeover.finishRows[flag] = rows[0];
            takeover.finishSettled[flag] = true;
            return true;
        }
        boolean registered = false;
        for (int i = 0; i < rows.length; i++) {
            final Fluid fluid = pe$fluidOf(rows[i]);
            if (fluid == null) continue;
            registered = true;
            if (pe$supplied(fluid, provided) >= (long) rows[i].amount * scale * parallels) {
                takeover.finishRows[flag] = rows[i];
                takeover.finishSettled[flag] = true;
                return true;
            }
        }
        if (!registered) {
            takeover.finishSettled[flag] = true;
            return true;
        }
        return false;
    }

    /** How many litres of {@code fluid} {@code provided} holds, summed over every slot that carries it. */
    private static long pe$supplied(Fluid fluid, FluidStack[] provided) {
        if (provided == null) return 0L;
        long available = 0L;
        for (int i = 0; i < provided.length; i++) {
            final FluidStack stack = provided[i];
            if (stack == null || stack.amount <= 0) continue;
            if (stack.getFluid() != fluid) continue;
            available += stack.amount;
        }
        return available;
    }

    /** Takes {@code litres} of {@code fluid} out of {@code provided}, slot by slot, and answers how many it took. */
    private static long pe$take(Fluid fluid, long litres, FluidStack[] provided) {
        long remaining = litres;
        for (int i = 0; i < provided.length && remaining > 0L; i++) {
            final FluidStack stack = provided[i];
            if (stack == null || stack.amount <= 0) continue;
            if (stack.getFluid() != fluid) continue;
            final long taken = Math.min(stack.amount, remaining);
            stack.amount -= (int) taken;
            remaining -= taken;
        }
        return litres - remaining;
    }

    /**
     * The fluid {@code row} names, or {@code null} when this pack has none: that row is then free - it neither blocks a
     * recipe nor is anything taken for it - and the absence is reported once per name rather than once per recipe check.
     * This is the degradation {@link PePcbTreatmentFluids#pe$fluid} documents, applied where the counting happens.
     */
    private static Fluid pe$fluidOf(PePcbTreatmentFluids.Row row) {
        if (row == null) return null;
        final Fluid fluid = PePcbTreatmentFluids.pe$fluid(row.name);
        if (fluid != null) return fluid;
        synchronized (PE_MISSING) {
            if (!PE_MISSING.add(row.name)) return null;
        }
        PEDiagnostics.note("PePcbHost.pe$fluidOf", new IllegalStateException("no fluid registered as " + row.name));
        return null;
    }

    // --- the three objects this class keeps -----------------------------------------------------------------------------

    /**
     * The settled numbers of one check plus everything the two output functions and the two input functions need.
     *
     * <p><b>The six flags are a set here, not two choices.</b> Which combinations a block admits is its own rule -
     * {@code PePcbParams.pe$setFlag} clears a group on the red matter hatch and leaves every flag independent on the
     * celestial one - so this class carries the reading ({@link #flagMask}) and prices each member of it, rather than
     * asking a second time which flag "wins".</p>
     */
    private static final class Takeover {

        private final GTRecipe recipe;
        private final PePcbFormula.Result result;
        private final double roll;
        private final boolean swallowed;
        private final double[] balance;
        private final GTRecipe.RecipeItemInput[] items;
        private final Map<Fluid, Long> fluidCosts;
        /**
         * The six flags that are on, one bit each ({@link #PE_FLAG_BIT}): {@code G}/{@code S}/{@code A}/{@code O} are the
         * surface rows, {@code M}/{@code R} the fixed per execution charges, and zero means the surcharge does not exist.
         */
        private final int flagMask;
        /** The celestial switch: the six flags and the four numbers are then not read at all, and the fixed row is owed. */
        private final boolean celestial;
        /** The surface row each flag settled to, indexed by flag; {@code null} until settled, and when the family is free. */
        private final PePcbTreatmentFluids.Row[] finishRows = new PePcbTreatmentFluids.Row[PePcbParams.PE_PARAM_COUNT];
        /** One bit per flag whose surface row has been settled - or settled as free - for this check. */
        private final boolean[] finishSettled = new boolean[PePcbParams.PE_PARAM_COUNT];
        /**
         * One bit per matter flag whose charge has been taken. It is per execution and one execution can charge twice (a
         * single recipe check pays one recipe, then the rest; batch mode pays its extra parallels separately), so these bits
         * are what keep the fixed amounts fixed instead of doubling them - one bit per grade, so {@code M+R} still pays both.
         */
        private int matterPaid;

        private Takeover(GTRecipe recipe, PePcbFormula.Result result, double roll, double[] balance,
            GTRecipe.RecipeItemInput[] items, Map<Fluid, Long> fluidCosts, int flagMask, boolean celestial) {
            this.recipe = recipe;
            this.result = result;
            this.roll = roll;
            this.balance = balance;
            this.items = items;
            this.fluidCosts = fluidCosts;
            this.flagMask = flagMask;
            this.celestial = celestial;
            this.swallowed = result.eta < PePcbFormula.PE_ETA_DETERMINISTIC_THRESHOLD
                && PePcbFormula.pe$swallow(result.eta, roll);
        }

        /** Whether {@code flag} is one of the six that are on. */
        private boolean pe$flagOn(int flag) {
            return (flagMask & PE_FLAG_BIT(flag)) != 0;
        }

        /** Whether this check owes any surcharge at all: a surface or matter flag is on, or the celestial row is owed. */
        private boolean pe$treatmentsOwed() {
            return celestial || flagMask != 0;
        }

        /** Whether this execution has already paid that matter grade's fixed charge. */
        private boolean pe$matterPaid(int flag) {
            return (matterPaid & PE_FLAG_BIT(flag)) != 0;
        }

        /** Records that this execution has paid it, so nothing asks for it again. */
        private void pe$payMatter(int flag) {
            matterPaid |= PE_FLAG_BIT(flag);
        }
    }

    /** One fluid charge of one batch: the litres to take out of the supplied fluids, and which rule produced them. */
    private static final class Demand {

        private final Fluid fluid;
        private final long litres;
        /**
         * The matter grade this charge belongs to ({@code PE_PARAM_M}/{@code PE_PARAM_R}), or {@link #PE_NO_FLAG} for a
         * surface charge: a matter charge is fixed per execution and taken once per grade, a surface charge is per recipe
         * and therefore scaled by the batch.
         */
        private final int matterFlag;

        private Demand(Fluid fluid, long litres, int matterFlag) {
            this.fluid = fluid;
            this.litres = litres;
            this.matterFlag = matterFlag;
        }
    }

    /** One machine's carried fractions and its own dice. */
    private static final class Ledger {

        private final Random dice = new Random();
        private double[] balance = new double[0];

        private double[] pe$balance(int slots) {
            if (balance.length < slots + 1) {
                // One spare row: the merged lists arrive in either order, and growing on every check would drop the
                // carried fractions of the slots that survive a recipe change.
                final double[] grown = new double[Math.max(slots + 1, balance.length * 2)];
                System.arraycopy(balance, 0, grown, 0, balance.length);
                balance = grown;
            }
            return balance;
        }
    }
}
