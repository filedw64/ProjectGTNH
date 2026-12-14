package moze_intel.projecte.mixins.ae2;

import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.tileentities.machines.multi.MTEDieselEngine;

/**
 * 暗流质 / 红流质 as the booster fluid of GregTech's diesel engine
 * ({@code gregtech/common/tileentities/machines/multi/MTEDieselEngine.java} of the GT5-Unofficial 5.09.51.482 sources).
 *
 * <p><b>What the host does today.</b> {@code checkProcessing} walks the stored fluids for a fuel recipe and, for the
 * first one it finds, sets {@code fuelConsumption = tLiquid.amount = getBoostFactor() * getNominalOutput() / fuelValue}
 * when boosted (bytecode 141) or {@code ... = getNominalOutput() / fuelValue} when not (bytecode 213), depletes the fuel
 * ({@code depleteInput(tLiquid)}, bytecode 219), then the booster -
 * {@code boostEu = depleteInput(getBooster().getGas(2L * getAdditiveFactor()))} (bytecode 247) - where
 * {@code getBooster()} is {@code Materials.Oxygen} and {@code getAdditiveFactor()} is 1. One cycle is one tick
 * ({@code mProgresstime = mMaxProgresstime = 1}), so "per cycle" and "per tick" are the same interval here.</p>
 *
 * <p><b>The rule: both the price and the bonus are functions of the fuel the tick burns.</b> With {@code x} = the amount
 * of fuel this tick actually takes out of the hatch - the {@code tLiquid.amount} the host just depleted, including the
 * {@code +1} the HOG correction may add at bytecode 190 - a cycle of ours costs <b>{@code x} litres of each fluid that
 * takes part</b> (so a tick that pays both pays {@code 2x}, which is the host's own "x times fuel will be consumed when
 * boosted" budget applied to our fluids) and buys the multiplier
 * <ul>
 * <li>{@code ln(x)} for {@code molten_dark_matter} ({@link #pe$darkMultiplier}),</li>
 * <li>{@code cbrt(x)} for {@code molten_red_matter} ({@link #pe$redMultiplier}),</li>
 * <li>their <b>sum</b> when both take part ({@link #pe$multiplier(int, long)}).</li>
 * </ul>
 * Every multiplier is floored at {@link #PE_MIN_MULTIPLIER}: {@code x} of this machine is
 * {@code getNominalOutput() / fuelValue} (doubled when boosted), i.e. a handful of litres, so the floor is what keeps a
 * paid-for fluid from ever weakening the engine - and what makes {@code ln} a small bonus here, in contrast to
 * {@code cbrt} which already reaches 2 for {@code x = 8}.</p>
 *
 * <p><b>Where {@code x} comes from.</b> {@code tLiquid} is a local (slot 11) of {@code checkProcessing}, so it cannot be
 * shadowed: {@link #pe$fuel} redirects the fuel {@code depleteInput} - {@code ordinal = 0} of the three
 * {@code depleteInput(FluidStack)} instructions in the method: 0 is the fuel at 219, 1 is the booster at 247, 2 is the
 * lubricant at 322 - and remembers {@code tLiquid.amount} in {@link #pe$fuelAmount} while handing the argument to the
 * host's own method unchanged. The remembering cannot go stale: a failed fuel deplete returns
 * {@code NO_FUEL_FOUND} straight away, so the booster call of a pass is always preceded by that same pass's fuel call.
 * Reading it at the deplete (and not the {@code fuelConsumption} field) is what makes the amount exact for the HOG
 * correction, which raises {@code tLiquid.amount} <i>after</i> {@code fuelConsumption} was assigned.</p>
 *
 * <p><b>Recognition is by registration name, never by class.</b> {@code molten_dark_matter} / {@code molten_red_matter}
 * are the two names registered by {@code integration/TConstruct/TConstructInit.java}, and the display names (暗流质 /
 * 红流质) do not change them, so {@link #pe$is} compares {@code Fluid.getName()}. The stacks are taken from
 * {@code getStoredFluids()}, i.e. the very list the host itself reads.</p>
 *
 * <p><b>The two decision points, and the order between them.</b>
 * <ul>
 * <li>{@link #pe$booster} takes over the one {@code depleteInput} the booster consume makes (ordinal 1). It decides the
 * state of the cycle, <b>pays for it first</b>, and only if every payment actually went through does it grant
 * {@link #pe$paidMultiplier}. The drain goes through the host's own {@code depleteInput(FluidStack)}, which drains a
 * real input hatch ({@code MTEMultiBlockBase} probes with {@code drain(..., false)} and then drains with
 * {@code drain(..., true)}), so the fluid is gone from the hatch and not merely from a copy.</li>
 * <li>{@link #pe$nominalOutput} scales the operand of the non-zero branch of the {@code mEUt} write - the fifth and last
 * {@code getNominalOutput()} call in the method (offsets 112, 128, 200, 265, 360), the one the {@code mEUt} write at 363
 * consumes. Multiplying the operand and not the field keeps the {@code mEfficiency < 2000} guard exactly as the host
 * wrote it: the zero branch never evaluates it, so 0 can never be scaled into a value.</li>
 * </ul>
 *
 * <p><b>No payment, no buff - and the host's own path instead.</b> {@link #pe$booster} answers {@code false} when a
 * state of ours is stored but cannot be paid: {@code boostEu} then becomes false, which is exactly the value the host's
 * own failed {@code depleteInput} would have produced, and the cycle continues down the host's unboosted path (including
 * the {@code fuel_quality_too_high} refusal). Fluid that reaches 0 therefore stops working on the very next cycle,
 * because the next cycle's availability test is the same test that prices it - there is no state carried between cycles
 * except {@link #pe$paidMultiplier}, which is reset to 1.0 as the first statement of the handler (and is only ever read
 * after the handler ran in the same pass: the booster call is straight-line before the {@code mEUt} write).</p>
 *
 * <p><b>{@code x} is large; the multiplier is not allowed to overflow.</b> {@code ln} and {@code cbrt} of a {@code long}
 * are small, but the product with the nominal output can leave the {@code int} field that receives it, so
 * {@link #pe$nominalOutput} saturates at {@link Integer#MAX_VALUE} ({@link #pe$clampInt}) instead of wrapping. A
 * multiplier of exactly 1.0 hands the host's own value back untouched.</p>
 *
 * <p><b>Bit-for-bit behaviour with neither fluid.</b> {@link #pe$booster} finds no matching stack and, on its second
 * statement, calls {@code depleteInput(requested)} - the host's method with the host's argument, returned verbatim, so
 * {@code boostEu} receives the identical boolean and no fluid of the host's is touched in any other way.
 * {@link #pe$nominalOutput} answers the host's own {@code getNominalOutput()} unchanged when {@link #pe$paidMultiplier}
 * is 1.0 (identity, not {@code x 1.0}), and 1.0 is what the field holds in that state. {@link #pe$fuel} hands
 * {@code tLiquid} straight to the host's own method. No field of the host is written on either path.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config ({@code mixins.ProjectE.json}) can reach - the same note as
 * {@code PeGtAirIntakeMixin}. It is registered in {@code AEMixinPlugin.getMixins()}.</p>
 */
@Mixin(value = MTEDieselEngine.class, remap = false)
public abstract class PeGtDieselEngineMixin {

    /** Registration name of {@code TConstructInit#fluidDarkMatter}; matched by name, never by TConstruct's class. */
    private static final String PE_DARK_MATTER = "molten_dark_matter";
    /** Registration name of {@code TConstructInit#fluidRedMatter}. */
    private static final String PE_RED_MATTER = "molten_red_matter";
    /** Floor of every multiplier: a fluid that has been paid for never weakens the engine. */
    private static final double PE_MIN_MULTIPLIER = 1.0D;
    /** No fluid of ours is stored, or the tick burned no fuel to scale. */
    private static final int PE_MODE_NONE = 0;
    /** Only {@code molten_dark_matter} is stored. */
    private static final int PE_MODE_DARK_ONLY = 1;
    /** Only {@code molten_red_matter} is stored. */
    private static final int PE_MODE_RED_ONLY = 2;
    /** Both are stored, and both take effect. */
    private static final int PE_MODE_BOTH = 3;

    /** The power of the cycle ({@code 2048} in this class); the {@link #pe$nominalOutput} operand. */
    @Shadow
    protected abstract int getNominalOutput();

    /**
     * The fuel amount this tick actually took out of the hatch - the {@code x} of every price and every multiplier.
     * Written by {@link #pe$fuel} before the fuel is gone and read by {@link #pe$booster} immediately afterwards.
     */
    private long pe$fuelAmount = 0L;

    /**
     * The power multiplier bought by the current cycle, 1.0 (identity) unless {@link #pe$booster} paid for a state of
     * ours in this same pass.
     */
    private double pe$paidMultiplier = 1.0D;

    /**
     * Takes over the fuel consume ({@code ordinal = 0}, bytecode 219) to remember {@code tLiquid.amount} - the amount
     * the host is about to burn, HOG correction included - and hands the stack to the host's own method unchanged.
     */
    @Redirect(method = "checkProcessing", at = @At(
        value = "INVOKE",
        target = "Lgregtech/common/tileentities/machines/multi/MTEDieselEngine;depleteInput"
            + "(Lnet/minecraftforge/fluids/FluidStack;)Z",
        ordinal = 0), require = 1)
    private boolean pe$fuel(MTEDieselEngine self, FluidStack fuel) {
        this.pe$fuelAmount = fuel == null ? 0L : fuel.amount;
        return pe$base().depleteInput(fuel);
    }

    /**
     * Replaces the booster consume ({@code ordinal = 1} of the three {@code depleteInput} instructions: 0 is the fuel,
     * 2 is the lubricant).
     *
     * <p>The price is computed, paid, and only then turned into {@link #pe$paidMultiplier} - the grant and the payment
     * are adjacent statements of one branch, so no path reaches the multiplier without having produced a successful
     * drain first.</p>
     */
    @Redirect(method = "checkProcessing", at = @At(
        value = "INVOKE",
        target = "Lgregtech/common/tileentities/machines/multi/MTEDieselEngine;depleteInput"
            + "(Lnet/minecraftforge/fluids/FluidStack;)Z",
        ordinal = 1), require = 1)
    private boolean pe$booster(MTEDieselEngine self, FluidStack requested) {
        this.pe$paidMultiplier = 1.0D;
        final long fuel = this.pe$fuelAmount;
        final FluidStack dark = pe$stored(PE_DARK_MATTER);
        final FluidStack red = pe$stored(PE_RED_MATTER);
        final int mode = pe$mode(fuel, dark != null, red != null);
        if (mode == PE_MODE_NONE) {
            // Neither fluid, or a tick that burned no fuel: the host's own call, its own argument, its own answer.
            return pe$base().depleteInput(requested);
        }
        // One litre of ours per litre of fuel, for each participating fluid.
        final long cost = pe$cost(fuel);
        // Both prices are checked before either is charged, so a half-paid cycle cannot happen.
        if (pe$dark(mode) && dark.amount < cost) return false;
        if (pe$red(mode) && red.amount < cost) return false;
        if (pe$dark(mode) && !pe$base().depleteInput(pe$copy(dark, cost))) return false;
        if (pe$red(mode) && !pe$base().depleteInput(pe$copy(red, cost))) return false;
        // Paid: the buff is the next statement after the payments that bought it.
        this.pe$paidMultiplier = pe$multiplier(mode, fuel);
        return true;
    }

    /**
     * The {@code mEUt} operand of the cycle, scaled by {@link #pe$paidMultiplier}. The {@code mEfficiency < 2000} guard
     * is not touched: its zero branch never asks for this value, so a stopped engine still writes 0.
     */
    @Redirect(method = "checkProcessing", at = @At(
        value = "INVOKE",
        target = "Lgregtech/common/tileentities/machines/multi/MTEDieselEngine;getNominalOutput()I",
        ordinal = 4), require = 1)
    private int pe$nominalOutput(MTEDieselEngine self) {
        final int nominal = getNominalOutput();
        if (this.pe$paidMultiplier <= PE_MIN_MULTIPLIER) return nominal;
        return pe$clampInt((double) nominal * this.pe$paidMultiplier);
    }

    /** The multiblock view of the machine: {@code getStoredFluids()} and {@code depleteInput} are its public members. */
    private MTEMultiBlockBase pe$base() {
        return (MTEMultiBlockBase) (Object) this;
    }

    /** The first stored stack of {@code fluidName}, or null when the machine holds none. */
    private FluidStack pe$stored(String fluidName) {
        for (FluidStack stack : pe$base().getStoredFluids()) {
            if (pe$is(stack, fluidName)) return stack;
        }
        return null;
    }

    /**
     * Which of the four states a {@code fuel}-burning tick with these two stored fluids is. A tick that burned no fuel
     * has nothing to scale and nothing to price, so it is never a state of ours.
     */
    private static int pe$mode(long fuel, boolean dark, boolean red) {
        if (fuel <= 0L) return PE_MODE_NONE;
        if (dark) return red ? PE_MODE_BOTH : PE_MODE_DARK_ONLY;
        return red ? PE_MODE_RED_ONLY : PE_MODE_NONE;
    }

    /** Whether dark matter takes part in {@code mode}. */
    private static boolean pe$dark(int mode) {
        return mode == PE_MODE_DARK_ONLY || mode == PE_MODE_BOTH;
    }

    /** Whether red matter takes part in {@code mode}. */
    private static boolean pe$red(int mode) {
        return mode == PE_MODE_RED_ONLY || mode == PE_MODE_BOTH;
    }

    /** Dark matter's multiplier for a tick that burned {@code fuel}: {@code ln(fuel)}, floored at 1.0. */
    private static double pe$darkMultiplier(long fuel) {
        return fuel <= 0L ? PE_MIN_MULTIPLIER : Math.max(PE_MIN_MULTIPLIER, Math.log((double) fuel));
    }

    /**
     * The price of one participating fluid for a tick that burned {@code fuel}: one litre of ours per litre of fuel, so
     * the cycle pays exactly what the host burned. A tick that burned nothing is already {@link #PE_MODE_NONE} and pays
     * nothing.
     */
    private static long pe$cost(long fuel) {
        return fuel > 0L ? fuel : 0L;
    }

    /** Red matter's multiplier for a tick that burned {@code fuel}: {@code cbrt(fuel)}, floored at 1.0. */
    private static double pe$redMultiplier(long fuel) {
        return fuel <= 0L ? PE_MIN_MULTIPLIER : Math.max(PE_MIN_MULTIPLIER, Math.cbrt((double) fuel));
    }

    /**
     * The multiplier of {@code mode} for a tick that burned {@code fuel}: the sum of the parts the cycle paid for. The
     * {@link #PE_MODE_NONE} answer is 1.0 (identity), and so is the answer for a tick that burned nothing at all -
     * {@link #pe$mode} already never produces such a state, and this second guard is what keeps the function total.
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

    /** {@code value} saturated into the {@code int} range: no fuel amount can push the {@code mEUt} operand out of it. */
    private static int pe$clampInt(double value) {
        if (value >= (double) Integer.MAX_VALUE) return Integer.MAX_VALUE;
        if (value <= (double) Integer.MIN_VALUE) return Integer.MIN_VALUE;
        return (int) value;
    }

    /** {@code source} with its amount replaced by {@code amount}; the same fluid and NBT, as {@code depleteInput} needs. */
    private static FluidStack pe$copy(FluidStack source, long amount) {
        final FluidStack stack = source.copy();
        stack.amount = (int) Math.min(amount, (long) Integer.MAX_VALUE);
        return stack;
    }

    /** Whether {@code stack} is a positive amount of the fluid registered as {@code fluidName}. */
    private static boolean pe$is(FluidStack stack, String fluidName) {
        if (stack == null || stack.amount <= 0 || stack.getFluid() == null) return false;
        return fluidName.equals(stack.getFluid().getName());
    }
}
