package moze_intel.projecte.integration.gt;

import gregtech.api.interfaces.tileentity.IVoidable;
import moze_intel.projecte.integration.gt.PeCelestialModules;

/**
 * <b>The big parallel duration floor: {@code duration = max(duration, target)}.</b> One transform, applied to the single
 * value GregTech is about to use, and only for machines this feature owns.
 *
 * <p><b>What it is for.</b> A batch at the {@code int} ceiling is normally limited by its own length - a hundred million
 * parallels already take a hundred million recipe durations - but a recipe that overclocks to well under a tick is the
 * opposite case: the overclock folds the leftover time into more parallels, so the batch can finish almost instantly and a
 * player never sees it. The floor puts such a batch back on the clock.</p>
 *
 * <p><b>What it costs, said plainly.</b> Raising a duration floor makes those recipes consume <b>more</b> EU in total: the
 * power per tick is unchanged (GregTech's overclock already decided it) and the batch simply runs longer, so
 * {@code eu/t x ticks} grows. This is not a compensated or refunded amount - nothing here adjusts the power to "make it
 * fair". {@code target = 0} means no floor at all, which is the default for a server that only wants throughput.</p>
 *
 * <p><b>Order against the maintenance hatch.</b> {@code PEMaintenanceDuration} also rewrites this same value (its
 * percentage / lock, role 8), and the caller runs it <b>first</b>: maintenance, then this floor as a {@code max}. The
 * reason is that the two express different things - the maintenance multiplier is a penalty for a badly kept machine, the
 * floor is the throughput the player asked the block for - and a penalty must not be able to push the batch back below the
 * floor the player configured, while the floor must never undo a penalty in a way that makes maintenance pointless. Taking
 * the maximum after both leaves the machine's efficiency visible (a downgraded machine still runs slower than a healthy one
 * up to the floor) and keeps the configured floor a promise.</p>
 */
public final class PeBigParallelDuration {

    private PeBigParallelDuration() {}

    /** The machine's class name, read only when a diagnostic needs it and guarded like every other line of that kind. */
    private static String pe$machineName(IVoidable machine) {
        try {
            return machine == null ? "none"
                : machine.getClass()
                    .getName();
        } catch (Throwable ignored) {
            return "<unavailable>";
        }
    }

    /**
     * Applies the floor to {@code duration}, or returns it unchanged.
     *
     * <p>Three early returns, in increasing order of cost: the value is already at or above the floor, the floor is off
     * ({@code 0}), or this machine is not one the feature owns ({@link PeBigParallel#hostFor} - the same guard the helper
     * uses). A machine without a block of this mod, without the role, or a server with {@code bigParallel=false} therefore
     * gets its duration back untouched, and the caller's arithmetic is GregTech's.</p>
     */
    public static double pe$floor(IVoidable machine, double duration) {
        try {
            if (duration <= 0d) return duration;
            final int configured = GTHatchConfig.bigParallelTargetDuration();
            if (configured <= 0) return duration;
            if (PeCelestialModules.boost(machine)) return duration;
            if (!(PeBigParallel.hostFor(machine) instanceof MTEHatchPanGalactic)) return duration;
            // The config already clamps to 72000; the second clamp is defence in depth, because an int that reached this
            // method by another route must still not be able to widen the batch past an int duration.
            final int target = Math.min(configured, Integer.MAX_VALUE);
            if (duration >= target) return duration;
            final long raw = (long) Math.ceil(duration);
            PeBigParallel.note("durationFloor", "duration floor: raw=" + raw + " target=" + target + " final=" + target);
            // The one state a player cannot diagnose from the numbers: the batch got longer and the parallel count did not
            // move, because this machine builds its own ParallelHelper (the ten hosts listed in PeGtBigParallelMixin) and
            // the redirect therefore kept that object. Said out loud, per distinct machine, so "why is my machine slower
            // but not wider" has an answer in the log instead of in a diff.
            if (!PeBigParallel.pe$helperReplaced()) {
                PeBigParallel.note(
                    "durationFloorNoHelper",
                    "duration floor applied without our helper: machine=" + pe$machineName(machine) + " raw=" + raw
                        + " target=" + target + " final=" + target + " (parallel ceiling NOT raised)");
            }
            return target;
        } catch (Throwable t) {
            // A duration transform must never be the reason a recipe check dies; the value GT computed is the fallback.
            PEDiagnostics.note("PeBigParallelDuration.pe$floor", t);
            return duration;
        }
    }
}
