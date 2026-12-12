package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.MTEElementalDuplicator;
import moze_intel.projecte.integration.gt.PeDataOrbAdder;

/**
 * The bridge that makes {@code MTEElementalDuplicator.addDataOrbHatch} (private,
 * {@code MTEElementalDuplicator.java:246-263}) callable from {@code HatchRoles}.
 *
 * <p><b>Why an interface mixin with {@code @Invoker} and not {@code @Shadow}.</b> Accessor mixins are interfaces by
 * definition, and {@code @Invoker} is the supported way to reach a <b>private</b> method of a target: the generated member
 * lives in the target class, so the call is an ordinary invocation of GT++'s own code rather than a re-implementation.
 * That is what keeps the whole scheme honest - {@link PeDataOrbAdder} has no logic, this file has none, and the list
 * ({@code mReplicatorDataOrbHatches}, :57) is still written by {@code addToMachineListInternal} (:256) inside GT++.</p>
 *
 * <p><b>What the target gains.</b> Two interfaces and one method: {@link PeDataOrbAdder} (so
 * {@code HatchRoles.pe$registerPort} can recognise the host by capability, without a class literal and without an
 * unconditional cast) and this interface, plus the generated body of {@code pe$addDataOrbHatch}, which Mixin maps onto the
 * private {@code addDataOrbHatch}. Nothing else is added, no field and no other method.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config can reach - the same note as {@code PeGtChemicalPlantMixin}. The interface the rest of
 * this mod talks to ({@link PeDataOrbAdder}) deliberately lives in {@code integration.gt}, because the mixin package may
 * only hold {@code @Mixin} types.</p>
 */
@Mixin(value = MTEElementalDuplicator.class, remap = false)
public interface PeGtElementalDuplicatorAccess extends PeDataOrbAdder {

    /**
     * {@code addDataOrbHatch(IGregTechTileEntity, int)} of the target, by its private name. Declared without a body on
     * purpose: Mixin generates it in the target class, and an implementation here would be a re-implementation of GT++'s
     * adder rather than a call to it.
     */
    @Override
    @Invoker("addDataOrbHatch")
    boolean pe$addDataOrbHatch(IGregTechTileEntity tile, int casing);
}
