package moze_intel.projecte.integration.gt;

import java.util.List;

import tectech.thing.metaTileEntity.hatch.MTEHatchUncertainty;

/**
 * Read-only bridge to the one field a TecTech machine keeps for role 9:
 * {@code protected ArrayList<MTEHatchUncertainty> eUncertainHatches} ({@code TTMultiblockBase.java:129}).
 *
 * <p><b>Why a bridge at all.</b> The list itself is filled by the host's own public adder
 * ({@code TTMultiblockBase.addUncertainToMachineList} :1895-1909, handed a tile view of the port by
 * {@link MTEHatchProjectEBase#pe$portTileView}), so this mod never writes a TecTech field. The one question that adder cannot
 * answer is "is this port already in there": its successful path is literally {@code eUncertainHatches.add(hatch)} (:1906) and
 * therefore appends unconditionally, and the quantum computer refuses to form unless the list holds <b>exactly one</b> entry
 * ({@code MTEQuantumComputer.java:219}: {@code eUncertainHatches.size() == 1}). {@link HatchRoles#pe$registerPort} asks this
 * bridge before it calls the adder, so a structure check that visits one position twice (the quantum computer's own
 * {@code checkMachine_EM} checks its {@code cap} shape at the same depth twice when the machine has no slices, :200-217) can
 * never turn one block into two entries.</p>
 *
 * <p><b>Degradation.</b> Implemented by {@code PeGtUncertaintyMixin} (a {@code @Shadow} of that field plus the accessor). A
 * machine that somehow lacks the interface - the mixin did not apply, or TecTech restructured the field - is read as "not in
 * the list yet", i.e. the adder is still called: the bridge can cost a duplicate, never a missing registration. The guard in
 * {@code HatchRoles} is an {@code instanceof} on this interface, exactly like {@code PeDataOrbAdder}.</p>
 */
public interface PeUncertaintyHatchList {

    /** The machine's own uncertainty list, live (not a copy): the caller only reads it. */
    List<MTEHatchUncertainty> pe$uncertainHatches();
}
