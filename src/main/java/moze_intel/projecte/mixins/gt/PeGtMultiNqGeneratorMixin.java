package moze_intel.projecte.mixins.ae2;

import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import goodgenerator.blocks.tileEntity.MTEMultiNqGenerator;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;

/**
 * 暗流质 / 红流质 as an <b>additive</b> power multiplier on GoodGenerator's large naquadah reactor
 * ({@code goodgenerator/blocks/tileEntity/MTEMultiNqGenerator.java} of the GT5-Unofficial 5.09.51.482 sources).
 *
 * <p><b>What the host does.</b> The recipe check picks the excitation fluid with {@code getExcited(tFluids, false)} and
 * turns it into {@code pall}, which then prices the whole recipe: the fuel is consumed {@code pall} times, the output
 * fluid is produced {@code pall} times, and {@code times = pall} plus {@code lockedFluid = excitedInfo.getKey()} are
 * stored for the runtime. Every 20 ticks ({@code mProgresstime % 20 == 0}) {@code onRunningTick} consumes that stored
 * excitation fluid ({@code if (consumeFuel(lockedFluid, input)) time = times;}) and computes
 * {@code mEUt = basicOutput * eff * time / 100} and {@code trueOutput = (long) basicOutput * (long) eff * (long) time / 100};
 * {@code addAutoEnergy(trueOutput)} is what actually generates. One cycle is 20 ticks.</p>
 *
 * <p><b>The rule: both the price and the bonus are functions of the excitation fluid the cycle burns.</b>
 * {@code lockedFluid} is one of five fixed stacks ({@code MaterialsUEVplus.Space.getMolten(20)},
 * {@code GGMaterial.atomicSeparationCatalyst.getMolten(20)}, {@code Materials.Naquadah.getMolten(20)},
 * {@code Materials.Uranium235.getMolten(180)}, {@code Materials.Caesium.getMolten(180)}), so with
 * {@code x = lockedFluid.amount} - the amount the host's own {@code consumeFuel} just took out of the hatch - a cycle of
 * ours costs <b>{@code x} litres of each fluid that takes part</b> (both: {@code 2x}) and buys the multiplier
 * <ul>
 * <li>{@code ln(x)} for {@code molten_dark_matter} ({@link #pe$darkMultiplier}),</li>
 * <li>{@code cbrt(x)} for {@code molten_red_matter} ({@link #pe$redMultiplier}),</li>
 * <li>their <b>sum</b> when both take part ({@link #pe$multiplier(int, long)}).</li>
 * </ul>
 * Every multiplier is floored at {@link #PE_MIN_MULTIPLIER}, so a paid-for fluid can never weaken the reactor. For this
 * machine {@code x} is 20 or 180, i.e. 1 L/tick or 9 L/tick of ours - and {@code ln(20) = 3.00},
 * {@code cbrt(20) = 2.71}, summed 5.71.</p>
 *
 * <p><b>Where {@code x} comes from.</b> The host has already answered {@code consumeFuel(lockedFluid, input)} by the time
 * our handler runs, and the {@code target} argument of that very call <i>is</i> {@code lockedFluid}, so the amount it
 * carries is the amount that was consumed - no separate probe and no second guess. A cycle whose excitation consume
 * failed ({@code excited == false}) burned nothing and has {@code x = 0}: our fluids are then neither charged nor
 * granted, and the host's own {@code time = 1} path runs untouched.</p>
 *
 * <p><b>What we add: a multiplier stacked on top of {@code pall}.</b> A state of ours never replaces the excitation
 * fluid. {@code getExcited} is not intercepted at all, so {@code pall}, {@code times}, {@code lockedFluid}, the
 * pall-folded fuel and the pall-folded output fluid all stay exactly the host's. Our fluid is consumed, per cycle,
 * inside the {@code lockedFluid} consume of {@code onRunningTick} - <i>after</i> the host has answered that very call, so
 * the boolean the host's {@code if} reads is the host's own answer, unchanged. The two results are deliberately
 * independent: the host's {@code time = times} fires iff the excitation fluid was there, and {@link #pe$paidMultiplier}
 * fires iff our own fluid was there <i>and</i> was paid. A machine holding both therefore keeps {@code time = pall} and
 * is scaled by our multiplier on top; a machine holding only ours keeps the host's unexcited {@code time = 1}.</p>
 *
 * <p><b>Why the multiplier goes on the products and not on {@code times}.</b> {@code times} is an {@code int} and
 * {@code time} is an {@code int}, so {@code ln(x)} and {@code cbrt(x)} would be truncated to whole numbers the moment
 * they entered it. Multiplying the two products instead keeps the multiplier in {@code double} until the very end and
 * leaves the host's own integer arithmetic untouched.</p>
 *
 * <p><b>Two points, in the order of one cycle.</b>
 * <ul>
 * <li>{@link #pe$consumeExcitation} takes over the {@code lockedFluid} consume ({@code ordinal = 1} of the two
 * {@code consumeFuel} instructions in {@code onRunningTick}: 0 is the liquid-air consume). It calls the host's own
 * {@code consumeFuel(target, input)} <b>first</b>, keeps its answer, then prices one cycle of ours at {@code x}, pays
 * it through that same host method (which subtracts from the {@code FluidStack} the hatch handed out) and sets
 * {@link #pe$paidMultiplier} only when the payment succeeded. The boolean returned to the host is the host's own, so
 * {@code time = times} happens exactly when it used to: our fluid cannot switch it off, nor its absence switch on
 * anything of ours.</li>
 * <li>{@link #pe$scaleOutput} scales {@code mEUt} and {@code trueOutput} after both have been written and before
 * {@code addAutoEnergy(trueOutput)} reads the long. It sits on the second {@code endRecipeProcessing()} of the method
 * (bytecode 161; the first, at 89, belongs to the liquid-air early return, which zeroes both fields and returns): after
 * the {@code mEUt} write at 132 and the {@code trueOutput} write at 158, before the energy is added at 170.</li>
 * </ul>
 *
 * <p><b>The drain is real storage, not a copy.</b> {@code getStoredFluids()} collects {@code tHatch.getFillableStack()}
 * itself, and {@code MTEBasicTank.getFillableStack()} returns its {@code mFluid} field, so the
 * {@code inFluid.amount -= target.amount} of {@code consumeFuel} subtracts from the hatch's own stack - the same object
 * the next tick reads. {@code startRecipeProcessing()} / {@code endRecipeProcessing()} around the block are the host's
 * own ME-hatch borrow/commit pair and are left exactly where they are.</p>
 *
 * <p><b>{@code x} is large; the multiplier is not allowed to overflow.</b> {@code ln} and {@code cbrt} of a {@code long}
 * are small, but the product with the cycle's output can leave both receiving fields, so
 * {@link #pe$scaleOutput} saturates at {@link Long#MAX_VALUE} / {@link Integer#MAX_VALUE}
 * ({@link #pe$clampLong}, {@link #pe$clampInt}) instead of wrapping through a raw cast. A multiplier of exactly 1.0 is
 * never applied at all.</p>
 *
 * <p><b>Bit-for-bit behaviour with neither fluid.</b> No injection of this class touches {@code getExcited}, the recipe
 * check, or the stored {@code pall} / {@code times} / {@code lockedFluid}. {@link #pe$consumeExcitation} answers the
 * host's own {@code consumeFuel(target, input)} with the same two arguments and returns it on its first
 * {@link #PE_MODE_NONE} branch, so {@code time = times} happens exactly as before; and {@link #pe$scaleOutput} returns on
 * its first statement because {@link #pe$paidMultiplier} is 1.0, so both fields keep the values the host wrote. No field
 * of the host is written in that state.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config ({@code mixins.ProjectE.json}) can reach - the same note as
 * {@code PeGtAirIntakeMixin}. It is registered in {@code AEMixinPlugin.getMixins()}.</p>
 */
@Mixin(value = MTEMultiNqGenerator.class, remap = false)
public abstract class PeGtMultiNqGeneratorMixin {

    /** Registration name of {@code TConstructInit#fluidDarkMatter}; matched by name, never by TConstruct's class. */
    private static final String PE_DARK_MATTER = "molten_dark_matter";
    /** Registration name of {@code TConstructInit#fluidRedMatter}. */
    private static final String PE_RED_MATTER = "molten_red_matter";
    /** Floor of every multiplier: a fluid that has been paid for never weakens the reactor. */
    private static final double PE_MIN_MULTIPLIER = 1.0D;
    /** No fluid of ours is stored, none is affordable, or the cycle burned no excitation fluid to scale. */
    private static final int PE_MODE_NONE = 0;
    /** Only {@code molten_dark_matter} is stored. */
    private static final int PE_MODE_DARK_ONLY = 1;
    /** Only {@code molten_red_matter} is stored. */
    private static final int PE_MODE_RED_ONLY = 2;
    /** Both are stored, and both take effect. */
    private static final int PE_MODE_BOTH = 3;

    /** The output of the cycle, the value {@code addAutoEnergy} is given. */
    @Shadow
    protected long trueOutput;

    /** The host's excitation consume, used for both the host's own call and our payments. */
    @Shadow
    public abstract boolean consumeFuel(FluidStack target, FluidStack[] input);

    /**
     * The power multiplier bought by the cycle being run, 1.0 (identity) unless {@link #pe$consumeExcitation} paid for a
     * state of ours in this same pass.
     */
    private double pe$paidMultiplier = 1.0D;

    /**
     * Runs the {@code lockedFluid} consume ({@code ordinal = 1} of the two {@code consumeFuel} instructions in
     * {@code onRunningTick}: 0 is the liquid-air consume) and then charges one cycle of ours on top.
     *
     * <p>The host's own call comes first and its answer is what the host gets back, so {@code time = times} is decided
     * by the excitation fluid alone. Our charge is a separate, later decision: both prices are computed and checked
     * before either is charged, the grant is the statement right after the payments that bought it, and a state of ours
     * that cannot pay leaves {@link #pe$paidMultiplier} at 1.0.</p>
     */
    @Redirect(method = "onRunningTick", at = @At(
        value = "INVOKE",
        target = "Lgoodgenerator/blocks/tileEntity/MTEMultiNqGenerator;consumeFuel"
            + "(Lnet/minecraftforge/fluids/FluidStack;[Lnet/minecraftforge/fluids/FluidStack;)Z",
        ordinal = 1), require = 1)
    private boolean pe$consumeExcitation(MTEMultiNqGenerator self, FluidStack target, FluidStack[] input) {
        // The host's own excitation consume, its own arguments, its own answer - handed back unchanged below.
        final boolean excited = self.consumeFuel(target, input);
        this.pe$paidMultiplier = 1.0D;
        // What the host just burned is the price and the scale of this cycle: nothing was burned, nothing is charged.
        final long fuel = excited ? pe$fuel(target) : 0L;
        final FluidStack dark = pe$stored(input, PE_DARK_MATTER);
        final FluidStack red = pe$stored(input, PE_RED_MATTER);
        final int mode = pe$mode(fuel, dark != null, red != null);
        if (mode == PE_MODE_NONE) return excited;
        // One litre of ours per litre of excitation fluid, for each participating fluid.
        final long cost = pe$cost(fuel);
        // Both prices are checked before either is charged, so a half-paid cycle cannot happen.
        if (pe$dark(mode) && dark.amount < cost) return excited;
        if (pe$red(mode) && red.amount < cost) return excited;
        if (pe$dark(mode) && !self.consumeFuel(pe$copy(dark, cost), input)) return excited;
        if (pe$red(mode) && !self.consumeFuel(pe$copy(red, cost), input)) return excited;
        // Paid: the buff is the next statement after the payments that bought it. The excitation fluid keeps its own
        // cycle - this redirect neither consumed nor suppressed it - so pall still prices it and the multiplier is
        // applied on top of the host's own time = times.
        this.pe$paidMultiplier = pe$multiplier(mode, fuel);
        return excited;
    }

    /**
     * Scales {@code mEUt} and {@code trueOutput} once both are the host's values, before {@code addAutoEnergy(trueOutput)}
     * reads the long.
     */
    @Inject(method = "onRunningTick", at = @At(
        value = "INVOKE",
        target = "Lgoodgenerator/blocks/tileEntity/MTEMultiNqGenerator;endRecipeProcessing()V",
        ordinal = 1, shift = At.Shift.BEFORE), require = 1)
    private void pe$scaleOutput(CallbackInfoReturnable<Boolean> cir) {
        if (this.pe$paidMultiplier <= PE_MIN_MULTIPLIER) return;
        final MTEMultiBlockBase machine = pe$base();
        machine.mEUt = pe$clampInt((double) machine.mEUt * this.pe$paidMultiplier);
        this.trueOutput = pe$clampLong((double) this.trueOutput * this.pe$paidMultiplier);
    }

    /** The multiblock view of the machine, for the public {@code mEUt} field the host writes at :233. */
    private MTEMultiBlockBase pe$base() {
        return (MTEMultiBlockBase) (Object) this;
    }

    /** The amount of {@code stack}, or 0 for a null stack: the {@code x} of a cycle that burned nothing. */
    private static long pe$fuel(FluidStack stack) {
        return stack == null ? 0L : stack.amount;
    }

    /** The first stack of {@code fluidName} in {@code input}, or null when the machine holds none. */
    private static FluidStack pe$stored(FluidStack[] input, String fluidName) {
        if (input == null) return null;
        for (FluidStack stack : input) {
            if (pe$is(stack, fluidName)) return stack;
        }
        return null;
    }

    /**
     * Which of the four states a cycle that burned {@code fuel} excitation fluid with these two stored fluids is. A cycle
     * that burned nothing has nothing to scale and nothing to price, so it is never a state of ours.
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

    /** Dark matter's multiplier for a cycle that burned {@code fuel}: {@code ln(fuel)}, floored at 1.0. */
    private static double pe$darkMultiplier(long fuel) {
        return fuel <= 0L ? PE_MIN_MULTIPLIER : Math.max(PE_MIN_MULTIPLIER, Math.log((double) fuel));
    }

    /**
     * The price of one participating fluid for a cycle that burned {@code fuel}: one litre of ours per litre of
     * excitation fluid, so the cycle pays exactly what the host burned. A cycle that burned nothing is already
     * {@link #PE_MODE_NONE} and pays nothing.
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
     * {@link #PE_MODE_NONE} answer is 1.0 (identity), and so is the answer for a cycle that burned nothing at all -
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

    /** {@code value} saturated into the {@code long} range: no fuel amount can push the output out of the type. */
    private static long pe$clampLong(double value) {
        if (value >= (double) Long.MAX_VALUE) return Long.MAX_VALUE;
        if (value <= (double) Long.MIN_VALUE) return Long.MIN_VALUE;
        return (long) value;
    }

    /** {@code value} saturated into the {@code int} range: the {@code mEUt} field is an {@code int}. */
    private static int pe$clampInt(double value) {
        if (value >= (double) Integer.MAX_VALUE) return Integer.MAX_VALUE;
        if (value <= (double) Integer.MIN_VALUE) return Integer.MIN_VALUE;
        return (int) value;
    }

    /** {@code source} with its amount replaced by {@code amount}; the same fluid and NBT, as {@code consumeFuel} needs. */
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
