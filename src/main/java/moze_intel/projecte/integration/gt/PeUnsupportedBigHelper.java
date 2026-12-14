package moze_intel.projecte.integration.gt;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.util.ParallelHelper;

/**
 * <b>What this mod does when it declines a machine: nothing.</b> The machine keeps GregTech's own helper - the exact
 * object {@code ProcessingLogic.createParallelHelper} produced - and runs on native semantics with no big parallel.
 *
 * <p><b>How the decline is delivered: a downgrade, never a failure.</b> {@code pe$degrade} hands {@code nativeHelper}
 * back untouched and writes one diagnostic line naming the gate; that line is the entire visible effect and nothing in
 * the GUI turns red. A hard refusal was tried here first and is strictly worse: it stopped a machine that had been
 * running fine the moment a block of this mod was installed in it, with no way back except removing the block or
 * turning the feature off for the whole server, so a doubt about an unverified input/output callback got settled by
 * punishing the player. Degrading cannot be wrong, and this is the argument:
 * the object returned here is byte for byte the one GregTech would have used had this mod never reached this call site
 * ({@code PeGtBigParallelMixin} calls {@code pe$nativeParallelHelper} first), so the machine's inputs, outputs and EU
 * drain are the native ones by construction - there is no number for this mod to get wrong. A machine that still cannot
 * run is then a native problem with a native reason.</p>
 *
 * <p><b>Said out loud, once per distinct gate.</b> A silent downgrade is the other half of the old bug: a player whose
 * pan-galactic hatch stopped widening batches deserves a line they can grep. The key is the gate's name, never the
 * machine, so the diagnostic table stays bounded (see {@link PeBigParallel#note}).</p>
 */
public final class PeUnsupportedBigHelper {

    private PeUnsupportedBigHelper() {}

    /**
     * Returns {@code nativeHelper} unchanged, having recorded why no helper of ours was built.
     *
     * <p>{@code gate} is a short, stable name for the reason ({@code policyGate}, {@code throwable}, ...). The machine is
     * named only inside the printed line and only through a guard: a diagnostic must not be able to fail the recipe
     * check it describes.</p>
     */
    public static ParallelHelper pe$degrade(ParallelHelper nativeHelper, IVoidable machine, String gate) {
        try {
            PeBigParallel.note(
                "degraded",
                "big parallel declined (" + gate + ") for " + pe$machineName(machine)
                    + "; GregTech's own helper kept, native semantics apply");
        } catch (Throwable t) {
            PEDiagnostics.note("PeUnsupportedBigHelper.pe$degrade", t);
        }
        return nativeHelper;
    }

    private static String pe$machineName(IVoidable machine) {
        try {
            return machine == null ? "none" : machine.getClass().getName();
        } catch (Throwable ignored) {
            return "<unavailable>";
        }
    }
}
