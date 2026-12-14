package moze_intel.projecte.integration.gt;

import java.util.List;

import tectech.thing.metaTileEntity.hatch.MTEHatchDataInput;

/**
 * Read-only bridge to the one field a TecTech machine keeps for the data input family:
 * {@code protected ArrayList<MTEHatchDataInput> eInputData} ({@code TTMultiblockBase.java:134}).
 *
 * <p><b>Why a bridge at all.</b> The list is filled by the host's own public adder
 * ({@code TTMultiblockBase.addDataInputToMachineList} :1954-1968, handed a tile view of the port by
 * {@link MTEHatchProjectEBase#pe$portTileView}), so this mod never writes a TecTech field. The one question that adder
 * cannot answer is "is this port already in there": its successful path is {@code eInputData.add(hatch)} (:1965) and
 * therefore appends unconditionally, while the machine reads every entry of the list - the quantum computer sums the
 * content of each hatch into its own output packet ({@code MTEQuantumComputer.java:336-341}), the network switch folds
 * each one into the routed packet ({@code MTENetworkSwitch.java:264-272}) - so a second entry for one block would make
 * the machine count the same computation twice. The quantum computer re-checks its {@code cap} shape at the same depth
 * when it has no slices ({@code MTEQuantumComputer.java:194} and :208 both land on {@code z = -1} that way), so the same
 * position can be visited twice in one structure check.</p>
 *
 * <p><b>Degradation.</b> Implemented by {@code PeGtTTHatchRoleMixin} (a {@code @Shadow} of that field plus the accessor,
 * the same shape as {@code PeGtUncertaintyMixin} and {@code PeGtDataOutputAccess}). A machine that somehow lacks the
 * interface - the mixin did not apply, or TecTech restructured the field - is read as "not in the list yet", i.e. the
 * adder is still called: the bridge can cost a duplicate, never a missing registration. The guard in
 * {@code HatchRoles.pe$registerPort} is an {@code instanceof} on this interface, exactly like {@link PeDataOutputList}.</p>
 */
public interface PeDataInputList {

    /** The machine's own input-data list, live (not a copy): the caller only reads it. */
    List<MTEHatchDataInput> pe$inputData();
}
