package moze_intel.projecte.integration.gt;

import java.util.List;

import tectech.thing.metaTileEntity.hatch.MTEHatchDataOutput;

/**
 * Read-only bridge to the one field a TecTech machine keeps for the data output family:
 * {@code protected ArrayList<MTEHatchDataOutput> eOutputData} ({@code TTMultiblockBase.java:135}).
 *
 * <p><b>Why a bridge at all.</b> The list is filled by the host's own public adder
 * ({@code MTEQuantumComputer.addWirelessDataOutputToMachineList} :500-516, handed a tile view of the port by
 * {@link MTEHatchProjectEBase#pe$portTileView}), so this mod never writes a TecTech field. The one question that adder
 * cannot answer is "is this port already in there": its successful path is
 * {@code eWirelessComputationOutputs.add(...) && eOutputData.add(...)} (:512-513) and therefore appends unconditionally,
 * while the machine reads the list's <b>size</b> twice - the per-hatch share of a computation is
 * {@code (eAvailableData + eHatchData) / eOutputData.size()} (:343) and every entry adds an amp of load (:305) - so a
 * second entry for one block halves that machine's computed rate. The quantum computer re-checks its {@code cap} shape at
 * the same depth when it has no slices ({@code MTEQuantumComputer.java:194} and :208 both land on {@code z = -1} that
 * way), so the same position can be visited twice in one structure check.</p>
 *
 * <p><b>Degradation.</b> Implemented by {@code PeGtDataOutputAccess} (a {@code @Shadow} of that field plus the accessor).
 * A machine that somehow lacks the interface - the mixin did not apply, or TecTech restructured the field - is read as
 * "not in the list yet", i.e. the adder is still called: the bridge can cost a duplicate, never a missing registration.
 * The guard in {@code HatchRoles.pe$registerPort} is an {@code instanceof} on this interface, exactly like
 * {@link PeUncertaintyHatchList}.</p>
 */
public interface PeDataOutputList {

    /** The machine's own output-data list, live (not a copy): the caller only reads it. */
    List<MTEHatchDataOutput> pe$outputData();
}
