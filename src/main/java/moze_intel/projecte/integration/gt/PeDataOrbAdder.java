package moze_intel.projecte.integration.gt;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * The one door GT++'s large elemental replicator keeps closed: its data orb adder is <b>private</b>.
 *
 * <p><b>Why a bridge and not a field write.</b> The whole hatch line works by handing a host <em>its own adder</em>
 * through a tile view whose {@code getMetaTileEntity()} answers with a port
 * ({@link MTEHatchProjectEBase#pe$portTileView}), so the list write always happens inside GregTech or GT++ code and this
 * mod touches no field of theirs (see {@code HatchRoles.pe$registerPort}'s private cases). Three of the four hosts of
 * wave 7 have a public adder and need nothing else. {@code MTEElementalDuplicator} does not:
 * {@code addDataOrbHatch} is {@code private} ({@code MTEElementalDuplicator.java:246-263}) and is named exactly once, as
 * the {@code adder(...)} of its structure element (:162-169), so there is no public writer of
 * {@code mReplicatorDataOrbHatches} (:57) at all.</p>
 *
 * <p><b>What this interface is.</b> Nothing but the type of a method: the mixin on that class
 * ({@code PeGtElementalDuplicatorMixin}) makes the host implement it, and
 * {@link MTEHatchDataOrbPort} is registered through it. The implementation is one line - the host's own private
 * method, reached by {@code @Invoker} - so the {@code addToMachineListInternal} call that fills the list (:256) still runs
 * inside GT++, with GT++'s own null check, its {@code instanceof MTEHatchElementalDataOrbHolder} test and its
 * duplicate/position dedupe ({@code GTPPMultiBlockBase.java:489-544}). This mod only gains the ability to <em>ask</em>.</p>
 *
 * <p><b>Only the replicator implements it</b>, so {@code HatchRoles} can use the {@code instanceof} of this interface as
 * the host check: no class literal of a GT++ type is needed on that path, and a host that does not implement it simply
 * never sees a port of this mod.</p>
 */
public interface PeDataOrbAdder {

    /**
     * The host's own {@code addDataOrbHatch}, reached through the mixin. Answers exactly what that private method
     * answers: {@code false} for a tile that is not (or does not carry) a {@code MTEHatchElementalDataOrbHolder}, and
     * {@code addToMachineListInternal}'s verdict otherwise.
     */
    boolean pe$addDataOrbHatch(IGregTechTileEntity tile, int casing);
}
