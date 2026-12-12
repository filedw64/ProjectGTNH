package moze_intel.projecte.integration.gt;

import java.util.List;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.metatileentity.implementations.MTEHatchMaintenance;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;

/**
 * Role 8's arithmetic, in one place: how the maintenance tier of the block in this machine scales the host machine's
 * recipe duration. Called from the one mixin that changes a duration ({@code PeGtProcessingLogicMixin}, on
 * {@code ProcessingLogic.applyRecipe}'s {@code finalDuration}), and from nowhere else.
 *
 * <p><b>One model, three ranges.</b> Every tier carries a <i>time multiplier</i> in percent and answers
 * {@code d' = max(1, d * pct / 100)}: dark matter
 * {@value MTEHatchDarkMatterSuper#PE_MIN_MAINTENANCE_PERCENT}..{@value MTEHatchDarkMatterSuper#PE_MAX_MAINTENANCE_PERCENT},
 * red matter {@value MTEHatchRedMatterUltimate#PE_MIN_MAINTENANCE_PERCENT}..
 * {@value MTEHatchRedMatterUltimate#PE_MAX_MAINTENANCE_PERCENT}, pan-galactic
 * {@value MTEHatchPanGalactic#PE_MIN_MAINTENANCE_PERCENT}..{@value MTEHatchPanGalactic#PE_MAX_MAINTENANCE_PERCENT}, each
 * defaulting to {@value #PE_NO_SCALING}. The celestial tier (pan-galactic) has a second parameter: a <i>lock</i>
 * ({@value #PE_MIN_LOCK_TICKS}..{@value #PE_MAX_LOCK_TICKS} ticks) that replaces the duration outright and makes the
 * multiplier stop applying.</p>
 *
 * <p><b>The lock is not a clamp.</b> A locked tier answers the lock tick count whether that is shorter or longer than the
 * recipe, which is exactly what the switch is for: the time is dictated, not bounded.</p>
 *
 * <p><b>What the lock costs.</b> A lock that only rewrote the duration would be free energy on any machine: shorten a
 * 200-tick recipe to 100 ticks and the machine pays 200 ticks of EU for 100 ticks of work. The fix is arithmetic, not a
 * second policy - the locked recipe is charged {@code ceil(euNat * durNat / duration)}, i.e. the same total EU over the
 * new duration ({@link #pe$conservedEut}), and that number is held under the machine's own EU/t ceiling by widening the
 * lock when it would not fit ({@link #pe$lockDurationForCap}). Both are pure: they read their arguments and return a
 * number. Nothing here reads or writes a live {@code eut} field, and the percentage mode never reaches either of them.</p>
 *
 * <p><b>Every machine, generators included, with no classification of the host.</b> The identity is applied to whatever
 * machine holds the port, because it reads the same in both directions: a lock dictates the time, so it dictates what
 * that time costs. A consumer's total spend stays the natural one, and a generator's total output stays the natural one
 * too - its output is {@code EU/t * duration}, so conserving the total only lowers the power it is paid at. No branch of
 * this file asks what kind of machine it was handed.</p>
 *
 * <p><b>{@value #PE_NO_SCALING} hands the value back untouched.</b> An unlocked tier at 100% returns the very
 * {@code double} it was given, so "no policy" is bit identical to not being there at all, tick after tick.</p>
 *
 * <p><b>Scope.</b> The scan is over {@code MTEMultiBlockBase.mMaintenanceHatches} (:206) and only an
 * {@link MTEHatchMaintenancePort} - a class only this mod can instantiate - can produce a changed number. A machine with
 * no maintenance hatch returns after one {@code isEmpty()}, a machine whose hatches are all GT's own after one
 * {@code instanceof} per entry, and in both cases the value handed in is the value handed back.</p>
 *
 * <p><b>One structure, one application.</b> {@code PeCelestialModules.sharePorts} hands a controller's <em>same port
 * objects</em> to every submodule of that controller ({@code HatchRoles.share} :293-306 re-adds the identical
 * {@link MTEHatchMaintenancePort} through {@code pe$registerPort} :431), so one port sits in the controller's list and in
 * every module's list at the same time. Only the machine whose own structure check collected the block may scale, and
 * that fact is read from {@code PeBigParallel}'s attach registry, written by the very {@code HatchRoles.pe$attach} call
 * (:232) that put the port into the machine's list - it is a relation between two live objects rather than a marker on
 * the port, so a reload cannot leave a stale "already scaled" behind and a second structure check only re-derives the
 * same answer. Free repair is untouched by this rule: it is a claim on the port's six flags per machine list
 * ({@code HatchRoles.pe$claimMaintenance} :820-831), which costs no duration at all and must stay reachable from every
 * module of the structure.</p>
 */
public final class PEMaintenanceDuration {

    /** "This tier does not scale": the default of every tier and the value that passes a duration straight through. */
    public static final int PE_NO_SCALING = 100;
    /** The largest multiplier any tier offers (the pan-galactic 10000%), i.e. the bound of a hand written value. */
    public static final int PE_MAX_SCALING = 10000;
    /** The largest tick count this class answers: GregTech keeps the recipe duration in an {@code int} (ProcessingLogic :482). */
    public static final int PE_MAX_TICKS = Integer.MAX_VALUE;
    /** Lower end of the celestial tier's lock: one second, the same as the parameter's default. */
    public static final int PE_MIN_LOCK_TICKS = 20;
    /**
     * Upper end of the lock. Nothing clamps against it: an {@code int} is already bounded by this value, so the only
     * bound the lock needs is the floor above. Kept as a named constant for the out-of-range message the player sees.
     */
    public static final int PE_MAX_LOCK_TICKS = PE_MAX_TICKS;

    private PEMaintenanceDuration() {}

    /**
     * The duration the host machine should use instead of {@code duration}, or {@code duration} itself when no
     * functional maintenance port of this mod was <em>collected by this machine</em> - a port it merely borrowed from the
     * controller it belongs to does not scale anything (the class doc's "One structure, one application").
     *
     * <p>Never throws by itself and never mutates anything: it reads the machine's list, the port's role switch and the
     * block's three parameters, all of them plain fields and getters.</p>
     */
    public static double pe$scale(IVoidable machine, double duration) {
        final MTEHatchProjectEBase block = pe$policy(machine);
        if (block == null) return duration;
        return pe$shorten(
            duration,
            block.pe$maintenancePercent(),
            block.pe$maintenanceLock(),
            block.pe$maintenanceLockTicks());
    }

    /**
     * The one block whose role 8 policy applies to {@code machine}, or {@code null} when none does: the single scan both
     * {@link #pe$scale} and {@link #pe$lockTicks} read, so the duration and the EU/t it is charged at are decided from
     * one answer.
     *
     * <p>Three filters, in order of how much they cost: not a multiblock of GT's (one {@code instanceof}), no maintenance
     * hatch at all (one {@code isEmpty}), and then per entry the {@link MTEHatchMaintenancePort} class test - a class only
     * this mod instantiates, so every other machine's list fails it and the whole thing stays a no-op.</p>
     */
    private static MTEHatchProjectEBase pe$policy(IVoidable machine) {
        if (!(machine instanceof MTEMultiBlockBase)) return null;
        final MTEMultiBlockBase host = (MTEMultiBlockBase) machine;
        final List<MTEHatchMaintenance> hatches = host.mMaintenanceHatches;
        if (hatches == null || hatches.isEmpty()) return null;
        for (int i = 0, size = hatches.size(); i < size; i++) {
            final MTEHatchMaintenance hatch = hatches.get(i);
            if (!(hatch instanceof MTEHatchMaintenancePort)) continue;
            final MTEHatchMaintenancePort port = (MTEHatchMaintenancePort) hatch;
            if (!port.functional()) continue;
            final MTEHatchProjectEBase block = port.pe$host();
            if (block == null) continue;
            // The single machine of the structure that may apply it: the one that collected the block itself. A submodule
            // holding the controller's port through HatchRoles.share is refused here, so no structure scales twice.
            if (!pe$collected(host, block)) continue;
            return block;
        }
        return null;
    }

    /**
     * Whether {@code machine}'s own structure check collected {@code block}: the one machine of the structure the
     * maintenance multiplier belongs to.
     *
     * <p>{@code PeBigParallel}'s registry is written by {@code HatchRoles.pe$attach} ({@code HatchRoles:232}) on the same
     * call that feeds the block's ports into the machine's GT lists, so a true answer means "the machine was formed
     * around this block". A submodule never collects the controller's block - it receives the controller's port objects
     * through {@code HatchRoles.share} (:293) - and therefore never answers true here, which is what keeps one structure
     * from applying the multiplier once for its controller and once again for each module.</p>
     *
     * <p><b>Why this shape cannot double-apply after a reload or a second structure check.</b> Nothing is remembered: the
     * answer is re-derived from the two live objects on every call, and both sides of it are (re)built by the same
     * structure check - the registry entry and the {@code mMaintenanceHatches} entry come from one {@code pe$attach}, so
     * a structure check that has not run yet has no port in the list to scale with either.</p>
     */
    private static boolean pe$collected(MTEMultiBlockBase machine, MTEHatchProjectEBase block) {
        final List<MTEHatchProjectEBase> collected = PeBigParallel.hatches(machine);
        for (int i = 0, size = collected.size(); i < size; i++) {
            if (collected.get(i) == block) return true;
        }
        return false;
    }

    /**
     * The formula itself: the lock first, then the multiplier, then the tick bounds. A multiplier of
     * {@value #PE_NO_SCALING} on an unlocked tier returns the input untouched.
     *
     * <p><b>The multiplier product is a {@code long}.</b> A recipe duration can be up to
     * {@value #PE_MAX_TICKS} ticks and the pan-galactic multiplier reaches {@value #PE_MAX_SCALING}, so
     * {@code d * pct} reaches 2.1e13 - an {@code int} product would wrap around at 2.1e9 and hand back a negative or
     * simply wrong tick count. The {@code double} product is exact for these magnitudes (below 2^53), so the cast to
     * {@code long} is exact too, and the answer is clamped to {@code 1..Integer.MAX_VALUE} - the negative direction
     * because a duration below one tick is not a recipe, the positive one because GregTech stores the value in an
     * {@code int}.</p>
     *
     * <p>The lock bypasses both bounds and the multiplier: locked means "exactly this many ticks", shorter or longer
     * than the recipe. That is the one branch of this class that can lengthen a recipe, and it is why the switch is a
     * separate parameter instead of a wider multiplier range.</p>
     */
    public static double pe$shorten(double duration, int percent, boolean lock, int lockTicks) {
        if (lock) return pe$clampLockTicks(lockTicks);
        // 100% unlocked: the block's "no policy", handed back as the very same double so a tier that does not scale keeps
        // GregTech's own arithmetic bit for bit.
        if (percent == PE_NO_SCALING) return duration;
        // A NaN or a non-positive duration is not this class's to invent.
        if (Double.isNaN(duration) || duration <= 0.0D) return duration;
        final int pct = Math.max(1, Math.min(PE_MAX_SCALING, percent));
        final long product = (long) (duration * pct);
        final long scaled = product / 100L;
        final long clamped = Math.max(1L, Math.min((long) PE_MAX_TICKS, scaled));
        return (double) clamped;
    }

    /**
     * The celestial tier's lock, in ticks, as the block stores it: {@value #PE_MIN_LOCK_TICKS}..{@value #PE_MAX_LOCK_TICKS}.
     *
     * <p><b>Floor only, no ceiling clamp.</b> An {@code int} cannot exceed {@link #PE_MAX_LOCK_TICKS} in the first place, so
     * a {@code Math.min} against it could only ever rewrite a value that is already out of range in the other direction -
     * and taking the smaller of two numbers here is exactly what a lock must not do to a duration it is meant to dictate.</p>
     */
    public static int pe$clampLockTicks(int ticks) {
        return Math.max(PE_MIN_LOCK_TICKS, ticks);
    }

    /**
     * The lock this machine's maintenance port dictates, in ticks, or {@code 0} when no lock is in force: the tick count
     * the duration will be replaced with, already bounded by {@link #pe$clampLockTicks}.
     *
     * <p>Same scan as {@link #pe$scale} - both go through {@link #pe$policy} - which is what makes the two answers
     * consistent for one recipe check: the caller asks this method whether the lock is on and then either clamps the
     * duration itself or lets {@code pe$scale} apply the percentage. A second, independently written scan could answer
     * "locked" for a duration that {@code pe$scale} left alone, and the lock's EU arithmetic must never run on a duration
     * that was not replaced.</p>
     */
    public static int pe$lockTicks(IVoidable machine) {
        final MTEHatchProjectEBase block = pe$policy(machine);
        if (block == null || !block.pe$maintenanceLock()) return 0;
        return pe$clampLockTicks(block.pe$maintenanceLockTicks());
    }

    /**
     * The EU/t ceiling above which the machine loses the inputs it has already consumed, as a {@code long}:
     * {@code Integer.MAX_VALUE} for an ordinary multiblock and {@code Long.MAX_VALUE} for the long-power lineage.
     *
     * <p>{@code MTEMultiBlockBase.postCheckRecipe} answers {@code POWER_OVERFLOW} to a successful recipe whose
     * {@code calculatedEut} exceeds an {@code int}, and that answer arrives after
     * {@code MTEMultiBlockBase.checkProcessing} has already consumed the inputs; {@code setEnergyUsage} then truncates
     * with a plain {@code (int)} cast. {@code MTEExtendedPowerMultiBlockBase} overrides both, so a long fits there. The
     * caller passes the class test because that is a fact about the machine, not about arithmetic.</p>
     */
    public static long pe$eutCap(boolean longPowerMachine) {
        return longPowerMachine ? Long.MAX_VALUE : (long) PE_MAX_TICKS;
    }

    /**
     * The EU/t that spends the same total over {@code duration} as the unchecked recipe spends over {@code durNat}:
     * {@code ceil(euNat * durNat / duration)}, and never below {@code 1}.
     *
     * <p>The ceiling and the floor are both load bearing: rounding down would make a shortened recipe fractionally
     * cheaper (the free energy this exists to remove), and {@code 0} EU/t would be a machine that runs for free.
     * {@code Long.MAX_VALUE} is the saturating answer when the product leaves the {@code long} range, which the caller
     * then rejects against its cap.</p>
     *
     * <p><b>Precision.</b> The product is computed in {@code double} and is exact while it stays under 2^53, i.e. for any
     * total up to 9.0e15 EU-ticks - a machine drawing 9e15 EU/t for a tick. Beyond that the ceiling can be off by one EU,
     * which is why the cap invariant is settled by an integer comparison and never by this method's arithmetic.</p>
     */
    public static long pe$conservedEut(long euNat, double durNat, double duration) {
        if (euNat <= 0L) return euNat;
        if (!(durNat > 0.0D) || Double.isInfinite(durNat) || Double.isNaN(durNat)) return euNat;
        if (!(duration > 0.0D) || Double.isInfinite(duration) || Double.isNaN(duration)) return euNat;
        final double scaled = (double) euNat * durNat / duration;
        if (Double.isInfinite(scaled) || scaled >= 9.2233720368547758E18D) return Long.MAX_VALUE;
        return Math.max(1L, (long) Math.ceil(scaled));
    }

    /**
     * The duration a locked recipe has to run for so that {@link #pe$conservedEut} stays within {@code cap}:
     * {@code lockTicks} itself when it already fits, the shortest duration that does fit when it does not, and
     * {@code 0.0} when nothing fits.
     *
     * <p>The shortest fitting duration is {@code ceil(euNat * durNat / cap)}: the EU/t ceiling converted back into the
     * time the machine must spend to keep its total at the natural one. A value above {@code durNat} means the natural
     * recipe does not fit the cap either, so no lock - short, natural or long - can be charged at all; {@code 0.0} says
     * so and the caller then leaves GregTech's own numbers alone, which is the same recipe failure GregTech produces on
     * its own.</p>
     *
     * <p><b>The contract is checked, not argued.</b> The answer is only returned after
     * {@link #pe$conservedEut} has been recomputed on it and compared to {@code cap}: the caller may treat any positive
     * answer as one that cannot lose the batch, rounding included. A duration is never shortened by this method - it is
     * the lock, or something longer.</p>
     */
    public static double pe$lockDurationForCap(long euNat, double durNat, double lockTicks, long cap) {
        if (euNat <= 0L || cap <= 0L || !(lockTicks > 0.0D)) return lockTicks;
        if (pe$conservedEut(euNat, durNat, lockTicks) <= cap) return lockTicks;
        final double need = Math.min((double) PE_MAX_TICKS, Math.ceil((double) euNat * durNat / (double) cap));
        // Not a duration (NaN, a negative, or one no lock may stretch to) or longer than the unchecked recipe: the cap is
        // not reachable by locking at all.
        if (!(need > 0.0D) || need > durNat) return 0.0D;
        final double target = Math.max(lockTicks, need);
        return pe$conservedEut(euNat, durNat, target) <= cap ? target : 0.0D;
    }
}
