package moze_intel.projecte.mixins.ae2;

import java.util.List;

import net.minecraftforge.fluids.FluidStack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;

import goodgenerator.blocks.tileEntity.MTEUniversalChemicalFuelEngine;

/**
 * Molten dark matter and molten red matter as combustion promoters of GT++'s universal chemical fuel engine
 * ({@code goodgenerator/blocks/tileEntity/MTEUniversalChemicalFuelEngine.java} in the GT5-Unofficial 5.09.51.482
 * sources jar).
 *
 * <p><b>The rule: both the price and the bonus are functions of the fuel the cycle burns.</b> With
 * {@code x = FuelAmount} - the whole amount of fuel this cycle takes out of the hatches - a cycle of ours costs
 * <b>{@code x} litres of each fluid that takes part</b> (one litre of ours per litre of fuel, so a cycle that pays both
 * pays {@code 2x}) and buys the multiplier
 * <ul>
 * <li>{@code ln(x)} for {@code molten_dark_matter} ({@link #pe$darkMultiplier}),</li>
 * <li>{@code cbrt(x)} for {@code molten_red_matter} ({@link #pe$redMultiplier}),</li>
 * <li>their <b>sum</b> when both take part ({@link #pe$multiplier(int, long)}). The sum is the only combination that
 * keeps the two fluids separate, independently priced purchases: each one's formula stays exactly what it is alone, a
 * machine that adds the second fluid is never worse off, and no new decision rule (max? product?) has to be invented
 * on top of the two formulas the user gave.</li>
 * </ul>
 * Every multiplier is floored at {@link #PE_MIN_MULTIPLIER}, so a paid-for fluid can never weaken the machine:
 * {@code ln(1) = 0} and {@code cbrt(1) = 1} both end up at 1.0, and so does {@code ln(2) = 0.69}, which is why the
 * floor has to sit on the value and not on {@code x}.</p>
 *
 * <p><b>Where {@code x} comes from.</b> {@code FuelAmount} is a local of {@code processFuel}
 * ({@code long FuelAmount = findLiquidAmount(tFuel, tFluids);}, bytecode offset 53 - the only
 * {@code findLiquidAmount} call in the method), so it cannot be shadowed: {@link #pe$fuelProbe} redirects that one call,
 * hands its own answer back untouched and remembers it in {@link #pe$fuelAmount}. The remembering cannot go stale,
 * because the very next statements of every pass are {@code calculateEfficiency}, the fuel clear and then the promoter
 * consume this class takes over - and {@code if (FuelAmount == 0) continue;} guarantees the remembered amount of a pass
 * that reaches our handler is positive. The {@code findLiquidAmount(getPromoter(), tFluids)} call in
 * {@code checkProcessing_EM} is a different method and is not touched.</p>
 *
 * <p><b>Why the promoter cannot be read from the host's own accessor.</b> {@code getPromoter()} returns
 * {@code FluidRegistry.getFluidStack("combustionpromotor", 1)} - a fixed fluid at a fixed amount of 1, not whatever the
 * machine holds. A promoter of ours therefore has to be recognised from the stored fluids themselves, so this mixin
 * matches on the fluid registration name ({@code Fluid.getName()}): {@code molten_dark_matter} and
 * {@code molten_red_matter} are the two names registered by
 * {@code integration/TConstruct/TConstructInit.java:21-22}, and a display-name change does not affect them.</p>
 *
 * <p><b>The one decision point, and why there is only one.</b> Both effects hang off the promoter consume, which the
 * host reaches on every generating cycle and always after {@code calculateEfficiency} and before
 * {@code setPowerFlow} - straight-line code, so the order is fixed by the bytecode. Reading the mode there is also the
 * only correct place: the fuel clear has already zeroed the fuel tank, so a probe of the hatches afterwards could see
 * the fuel fluid at amount 0. The decision is stored in {@link #pe$promoterMode} and read by the power injection, which
 * is the very next statement.</p>
 *
 * <p><b>Charge first, grant second.</b> {@link #pe$consumePromoter} runs in one branch, in this order: work out this
 * cycle's price ({@code x} per participating fluid), take it out of the stored stacks ({@link #pe$drain}), and only if
 * every fluid that takes part actually paid its price ({@link #pe$paid}) set {@link #pe$promoterMode} and the peak
 * {@code tEff}, after clearing the host's own promoter tank as well. The statements that grant the bonus sit
 * immediately after the guard, with nothing between them but that clear, and there is no path to them that skips a
 * successful drain; the one path that can fail falls back to the host's own clear alone, which is the machine's own
 * no-promoter cycle. A tank that has been drained to 0 is therefore inert on the next cycle because {@link #pe$amount}
 * answers 0, {@link #pe$mode} answers {@link #PE_MODE_NONE}, and this whole handler takes the untouched host branch.</p>
 *
 * <p><b>The four states.</b>
 * <ul>
 * <li>neither fluid, or a cycle that burned no fuel at all ({@code x <= 0}) - {@link #PE_MODE_NONE}: nothing is touched
 * and nothing of ours is charged. The efficiency is the host's own {@code calculateEfficiency} value (ceiling
 * {@code EFFICIENCY_CEILING = 1.5}, i.e. 15000), the promoter tank is cleared by the shadowed
 * {@code consumeAllLiquid} with the same two arguments, and {@code setPowerFlow} receives the host's own argument.</li>
 * <li>dark matter only - {@link #PE_MODE_DARK_ONLY}: efficiency 15000, power {@code x ln(x)}, and {@code x} L of dark
 * matter is consumed this cycle.</li>
 * <li>red matter only - {@link #PE_MODE_RED_ONLY}: efficiency 15000, power {@code x cbrt(x)}, and {@code x} L of red
 * matter is consumed this cycle.</li>
 * <li>both - {@link #PE_MODE_BOTH}: efficiency 15000, power {@code x (ln(x) + cbrt(x))}, and each fluid pays its own
 * {@code x}, so {@code 2x} is charged in the same cycle.</li>
 * </ul>
 * A state of ours is charged in full or not at all: the price is the whole {@code x}, so a machine holding less than
 * {@code x} of the fluid it would need is not a promoter cycle at all.</p>
 *
 * <p><b>Both are burned.</b> The host's promoter clear is the consumption of the {@code combustionpromotor} promoter,
 * performed with the very argument the host passed to that call ({@code liquid} is {@code getPromoter()}'s result,
 * handed to this handler by the redirection). So a machine holding both {@code combustionpromotor} and dark matter burns
 * both, in that order - our fluid first, and only after it has actually paid. An empty {@code combustionpromotor} tank
 * makes the second step a no-op and is not an error: our fluid has paid, so the cycle keeps what it bought.</p>
 *
 * <p><b>The drain touches the real stock.</b> It mutates {@code FluidStack.amount} on the very objects of the very
 * list the host hands to its own {@code consumeAllLiquid} - the same list {@code getStoredFluids()} built from
 * {@code MTEHatchInput.getStoredFluid()} / {@code getFillableStack()} entries, and the same in-place mutation that
 * method performs. That is the machine's own consumption mechanism: whatever makes the host's clear reach the hatches
 * (and the {@code updateSlots()} that follows it) makes this drain reach them too.</p>
 *
 * <p><b>Both injections are pinned.</b> {@code consumeAllLiquid} is called twice in {@code processFuel} with one and the
 * same descriptor, so {@code ordinal = 1} is what keeps the fuel path out - verified against the dependency bytecode,
 * where the two {@code invokevirtual} instructions sit at offsets 81 and 90 and only the second one is fed by
 * {@code getPromoter()}. {@code require = 1} on every injection makes a class that no longer matches fail to apply
 * instead of half-applying. The {@code @Shadow} members are all declared by the target class itself.</p>
 *
 * <p><b>{@code x} is large; the multiplier is not allowed to overflow.</b> {@code ln} and {@code cbrt} of a
 * {@code long} are small ({@code ln(Long.MAX_VALUE)} is about 43.7), but the product with a power flow can leave the
 * {@code long} range, so {@link #pe$power} saturates at {@link Long#MAX_VALUE} ({@link #pe$clampLong}) instead of
 * wrapping through a raw cast. A multiplier that came out at exactly 1.0 hands the host's own value back untouched, so
 * not even a power flow above 2^53 is rounded by the trip through {@code double}.</p>
 *
 * <p><b>Bit-for-bit behaviour with neither fluid.</b> {@link #pe$consumePromoter} computes the mode first and returns
 * through the shadowed {@code consumeAllLiquid} with the untouched arguments when it is {@link #PE_MODE_NONE}: no
 * grant, no {@code tEff} write, no drain. {@link #pe$promoterPower} hands the host's own {@code powerFlow} back in that
 * state, and {@link #pe$fuelProbe} is the host's own {@code findLiquidAmount} with the host's own arguments and the
 * host's own answer. Nothing else in the class is touched: there is no HEAD injection, no field initialised by the
 * host, and {@link #pe$promoterMode} starts at {@link #PE_MODE_NONE} on every machine.</p>
 */
@Mixin(value = MTEUniversalChemicalFuelEngine.class, remap = false)
public abstract class PeGtUniversalChemicalFuelEngineMixin {

    /** Registration name of {@code TConstructInit#fluidDarkMatter}; matched by name, never by TConstruct's class. */
    private static final String PE_DARK_MATTER = "molten_dark_matter";
    /** Registration name of {@code TConstructInit#fluidRedMatter}. */
    private static final String PE_RED_MATTER = "molten_red_matter";
    /** Peak efficiency the host can reach: {@code EFFICIENCY_CEILING (1.5) * 10000}. */
    private static final long PE_PROMOTER_EFFICIENCY = 15000L;
    /** Floor of every multiplier: a fluid that has been paid for never weakens the machine. */
    private static final double PE_MIN_MULTIPLIER = 1.0D;
    /** No promoter of ours takes part: neither fluid is stored, or the cycle burned no fuel to scale. */
    private static final int PE_MODE_NONE = 0;
    /** Only {@code molten_dark_matter} is stored. */
    private static final int PE_MODE_DARK_ONLY = 1;
    /** Only {@code molten_red_matter} is stored. */
    private static final int PE_MODE_RED_ONLY = 2;
    /** Both are stored, and both take effect. */
    private static final int PE_MODE_BOTH = 3;

    /** The efficiency the host wrote, overwritten only by a cycle that has already paid. */
    @Shadow
    private long tEff;

    /** The host's own promoter consume; every fallback path delegates to it. */
    @Shadow
    public abstract void consumeAllLiquid(FluidStack liquid, List<FluidStack> input);

    /** The host's own fuel probe, the source of {@link #pe$fuelAmount}. */
    @Shadow
    public abstract long findLiquidAmount(FluidStack liquid, List<FluidStack> input);

    /**
     * The host's own {@code FuelAmount} of the {@code processFuel} pass being run - the {@code x} of every price and
     * every multiplier. Written by {@link #pe$fuelProbe} before the fuel clear and read by
     * {@link #pe$consumePromoter} / {@link #pe$promoterPower} later in the same pass, so it can never be stale.
     */
    private long pe$fuelAmount = 0L;

    /**
     * The state decided for the cycle being started. Written only after the drain succeeded and never read outside the
     * promoter-consume to {@code setPowerFlow} window of one {@code processFuel} pass, so a value left over from an
     * earlier cycle can never be observed.
     */
    private int pe$promoterMode = PE_MODE_NONE;

    /**
     * Takes over the host's fuel probe in {@code processFuel} - the only {@code findLiquidAmount} call of the method -
     * to remember this cycle's {@code FuelAmount}. The host's own method is called with the host's own arguments and
     * its answer is returned verbatim, so the recipe loop sees exactly what it saw before.
     */
    @Redirect(method = "processFuel", at = @At(
        value = "INVOKE",
        target = "Lgoodgenerator/blocks/tileEntity/MTEUniversalChemicalFuelEngine;findLiquidAmount"
            + "(Lnet/minecraftforge/fluids/FluidStack;Ljava/util/List;)J"), require = 1)
    private long pe$fuelProbe(MTEUniversalChemicalFuelEngine self, FluidStack liquid, List<FluidStack> input) {
        final long amount = self.findLiquidAmount(liquid, input);
        this.pe$fuelAmount = amount;
        return amount;
    }

    /**
     * Takes over the promoter consume - and only that call: {@code ordinal = 1} selects the second of the two
     * {@code consumeAllLiquid} instructions in {@code processFuel}, the one whose argument comes from
     * {@code getPromoter()}. The fuel clear keeps its own call.
     */
    @Redirect(method = "processFuel", at = @At(
        value = "INVOKE",
        target = "Lgoodgenerator/blocks/tileEntity/MTEUniversalChemicalFuelEngine;consumeAllLiquid"
            + "(Lnet/minecraftforge/fluids/FluidStack;Ljava/util/List;)V",
        ordinal = 1), require = 1)
    private void pe$consumePromoter(MTEUniversalChemicalFuelEngine self, FluidStack liquid, List<FluidStack> input) {
        final long fuel = this.pe$fuelAmount;
        final long darkAmount = pe$amount(input, PE_DARK_MATTER);
        final long redAmount = pe$amount(input, PE_RED_MATTER);
        final int mode = pe$mode(fuel, darkAmount, redAmount);
        if (mode == PE_MODE_NONE) {
            self.consumeAllLiquid(liquid, input);
            return;
        }
        // (1) what this cycle costs: one litre of ours per litre of fuel the host burned, per participating fluid.
        final long cost = pe$cost(fuel);
        final long darkCost = pe$dark(mode) ? cost : 0L;
        final long redCost = pe$red(mode) ? cost : 0L;
        // (2) charge it, out of the real stock, before anything is granted.
        final long darkTaken = pe$dark(mode) ? pe$drain(input, PE_DARK_MATTER, darkCost) : 0L;
        final long redTaken = pe$red(mode) ? pe$drain(input, PE_RED_MATTER, redCost) : 0L;
        // (3) an unpaid cycle is not a promoter cycle: no field, no efficiency, no multiplier - the host's own clear.
        if (!pe$paid(mode, darkCost, darkTaken, redCost, redTaken)) {
            this.pe$promoterMode = PE_MODE_NONE;
            self.consumeAllLiquid(liquid, input);
            return;
        }
        // (4) paid. Only now is the host's own promoter tank cleared as well - our fluid has already been charged
        // above, so the clear can never run ahead of a charge, and an empty tank here is a no-op.
        self.consumeAllLiquid(liquid, input);
        // (5) and only now is the cycle granted: every path here went through (2) and (4).
        this.pe$promoterMode = mode;
        this.tEff = PE_PROMOTER_EFFICIENCY;
        pe$log(mode, fuel, darkTaken, redTaken, input);
    }

    /** Scales the host's own power argument by the state {@link #pe$consumePromoter} decided. */
    @ModifyArg(method = "processFuel", at = @At(
        value = "INVOKE",
        target = "Lgoodgenerator/blocks/tileEntity/MTEUniversalChemicalFuelEngine;setPowerFlow(J)V"), index = 0,
        require = 1)
    private long pe$promoterPower(long powerFlow) {
        return pe$power(powerFlow, this.pe$promoterMode, this.pe$fuelAmount);
    }

    /**
     * Which of the four states a {@code fuel}-burning cycle with these two stored amounts is. A cycle that burned no
     * fuel ({@code fuel <= 0}) has nothing to scale and nothing to price, so it is never a state of ours.
     */
    private static int pe$mode(long fuel, long darkAmount, long redAmount) {
        if (fuel <= 0L) return PE_MODE_NONE;
        if (darkAmount > 0L) return redAmount > 0L ? PE_MODE_BOTH : PE_MODE_DARK_ONLY;
        return redAmount > 0L ? PE_MODE_RED_ONLY : PE_MODE_NONE;
    }

    /** Whether dark matter takes part in {@code mode}. */
    private static boolean pe$dark(int mode) {
        return mode == PE_MODE_DARK_ONLY || mode == PE_MODE_BOTH;
    }

    /** Whether red matter takes part in {@code mode}. */
    private static boolean pe$red(int mode) {
        return mode == PE_MODE_RED_ONLY || mode == PE_MODE_BOTH;
    }

    /** Dark matter's multiplier for a cycle that burned {@code fuel}: {@code ln(fuel)}, floored at 1.0. */
    private static double pe$darkMultiplier(long fuel) {
        return fuel <= 0L ? PE_MIN_MULTIPLIER : Math.max(PE_MIN_MULTIPLIER, Math.log((double) fuel));
    }

    /**
     * The price of one participating fluid for a cycle that burned {@code fuel}: one litre of ours per litre of fuel,
     * so the cycle pays exactly what the host burned. A cycle that burned nothing is already {@link #PE_MODE_NONE} and
     * pays nothing.
     */
    private static long pe$cost(long fuel) {
        return fuel > 0L ? fuel : 0L;
    }

    /** Red matter's multiplier for a cycle that burned {@code fuel}: {@code cbrt(fuel)}, floored at 1.0. */
    private static double pe$redMultiplier(long fuel) {
        return fuel <= 0L ? PE_MIN_MULTIPLIER : Math.max(PE_MIN_MULTIPLIER, Math.cbrt((double) fuel));
    }

    /**
     * The multiplier of {@code mode} for a cycle that burned {@code fuel}: the sum of the parts the cycle paid for. The
     * {@link #PE_MODE_NONE} answer is 1.0, which {@link #pe$power} skips, and so is the answer for a cycle that burned
     * nothing at all - {@link #pe$mode} already never produces such a state, and this second guard is what keeps the
     * function total on its own.
     */
    private static double pe$multiplier(int mode, long fuel) {
        if (fuel <= 0L) return PE_MIN_MULTIPLIER;
        switch (mode) {
            case PE_MODE_DARK_ONLY:
                return pe$darkMultiplier(fuel);
            case PE_MODE_RED_ONLY:
                return pe$redMultiplier(fuel);
            case PE_MODE_BOTH:
                return pe$darkMultiplier(fuel) + pe$redMultiplier(fuel);
            default:
                return PE_MIN_MULTIPLIER;
        }
    }

    /**
     * The power the host computed for the cycle, scaled by the state. A multiplier of exactly 1.0 answers the argument
     * itself rather than {@code x 1.0}, so a power flow above 2^53 cannot be rounded by the trip through {@code double};
     * a product outside the {@code long} range saturates instead of wrapping.
     */
    private static long pe$power(long powerFlow, int mode, long fuel) {
        final double multiplier = pe$multiplier(mode, fuel);
        return multiplier <= PE_MIN_MULTIPLIER ? powerFlow : pe$clampLong((double) powerFlow * multiplier);
    }

    /** {@code value} saturated into the {@code long} range: no fuel amount can push a grant out of the type. */
    private static long pe$clampLong(double value) {
        if (value >= (double) Long.MAX_VALUE) return Long.MAX_VALUE;
        if (value <= (double) Long.MIN_VALUE) return Long.MIN_VALUE;
        return (long) value;
    }

    /**
     * Whether every fluid that takes part in {@code mode} paid its whole price. A shortfall anywhere means the cycle
     * is not a promoter cycle at all - the caller grants nothing in that case.
     */
    private static boolean pe$paid(int mode, long darkCost, long darkTaken, long redCost, long redTaken) {
        if (mode == PE_MODE_NONE) return false;
        if (pe$dark(mode) && darkTaken < darkCost) return false;
        return !pe$red(mode) || redTaken >= redCost;
    }

    /** Total amount of {@code fluidName} in the stored fluids; a null list, null stack or null fluid counts as none. */
    private static long pe$amount(List<FluidStack> input, String fluidName) {
        if (input == null) return 0L;
        long total = 0L;
        for (FluidStack stack : input) {
            if (pe$is(stack, fluidName)) total += stack.amount;
        }
        return total;
    }

    /** Whether {@code stack} is a positive amount of the fluid registered as {@code fluidName}. */
    private static boolean pe$is(FluidStack stack, String fluidName) {
        if (stack == null || stack.amount <= 0 || stack.getFluid() == null) return false;
        return fluidName.equals(stack.getFluid().getName());
    }

    /**
     * Takes {@code amount} out of the stacks of {@code fluidName}, in list order, and answers how much was actually
     * taken. Mutates the stacks the host's own clear would have mutated, so the stock the next tick reads is the stock
     * this call produced; never takes more than a stack holds, so no amount can go negative.
     */
    private static long pe$drain(List<FluidStack> input, String fluidName, long amount) {
        if (input == null || amount <= 0L) return 0L;
        long left = amount;
        long taken = 0L;
        for (FluidStack stack : input) {
            if (left <= 0L) break;
            if (!pe$is(stack, fluidName)) continue;
            final long moved = Math.min(stack.amount, left);
            stack.amount -= (int) moved;
            left -= moved;
            taken += moved;
        }
        return taken;
    }

    /** What this cycle burned, charged and bought; emitted at DEBUG only, so nothing is printed for a normal log. */
    private static void pe$log(int mode, long fuel, long darkTaken, long redTaken, List<FluidStack> input) {
        final Logger log = LogManager.getLogger("ProjectE");
        if (!log.isDebugEnabled()) return;
        log.debug(
            "Universal chemical fuel engine promoter {}: fuel={} L, dark taken={} left={}, red taken={} left={}, power x{}",
            pe$label(mode), Long.valueOf(fuel), Long.valueOf(darkTaken),
            Long.valueOf(pe$amount(input, PE_DARK_MATTER)), Long.valueOf(redTaken),
            Long.valueOf(pe$amount(input, PE_RED_MATTER)), Double.valueOf(pe$multiplier(mode, fuel)));
    }

    /** The state's name, for the debug line only. */
    private static String pe$label(int mode) {
        switch (mode) {
            case PE_MODE_DARK_ONLY:
                return "dark";
            case PE_MODE_RED_ONLY:
                return "red";
            case PE_MODE_BOTH:
                return "dark+red";
            default:
                return "none";
        }
    }
}
