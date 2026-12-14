package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.base.GTPPMultiBlockBase;
import moze_intel.projecte.integration.gt.GTHatchConfig;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * The two hatch collectors of GT++'s machine base that let this mod's block occupy - and actually fill - the output hatch
 * slot (role 5, {@link HatchRole#ME_OUTPUT_HATCH}) and the muffler slot (role 7, {@link HatchRole#MUFFLER}).
 *
 * <p><b>Why the GT patch does not reach these machines.</b> {@code GTPPMultiBlockBase} overrides both collectors, and an
 * override replaces the inherited body, so the injections this mod already has on
 * {@code MTEMultiBlockBase.addOutputHatchToMachineList} / {@code .addMufflerToMachineList} never run on a GT++ machine.
 * What runs instead is:</p>
 * <ul>
 * <li>{@code addOutputToMachineList(IGregTechTileEntity,int)} ({@code GTPPMultiBlockBase.java:666-673}): its
 * {@code instanceof MTEHatchOutput || MTEHatchOutputBus} (:669) <b>accepts</b> this mod's block - it is an
 * {@code MTEHatchOutputBus} - and forwards to GT++'s own {@code addToMachineList(IMetaTileEntity,int)} (:569-637), whose
 * output-bus branch (:615-616) writes the <b>block</b> into {@code mOutputBusses} and nothing else. The fluid port of
 * role 5 is never registered, so the slot looks taken while the fluid output of the machine has no destination: the
 * silent half-failure this class removes.</li>
 * <li>{@code addMufflerToMachineList(IGregTechTileEntity,int)} (:648-655): its {@code instanceof MTEHatchMuffler} (:651)
 * can never be true for this block, so the slot is refused outright - no muffler, no reduction, and the structure of a
 * machine that requires one does not form.</li>
 * </ul>
 *
 * <p><b>Why an injection on exactly these two methods, and not on the funnel they share.</b> Both overloads of
 * {@code addToMachineList} exist ({@code (IGregTechTileEntity,int)} :564-567 and {@code (IMetaTileEntity,int)} :569-637),
 * which is why every method here is named by its <b>full JVM descriptor</b> - a bare name would be ambiguous between the
 * two, and the second one is also where every other GT++ collector (maintenance, input, air intake, the machine-specific
 * overrides such as {@code MTEMegaAlloyBlastSmelter.addOutputToMachineList} :199-203) converges. The funnel is
 * deliberately left alone: patching it would change the route of roles that already work, while the two methods here are
 * exactly the slots whose decision is "is this an output hatch / a muffler". Every GT++ structure element that offers
 * those slots goes through one of them - the sparge tower's top centre
 * ({@code MTESpargeTower.java:92-94}) and the advanced distillation tower's top centre
 * ({@code MTEAdvDistillationTower.java:128-130}) name {@code ::addOutputToMachineList} directly.</p>
 *
 * <p><b>What each injection does.</b> For a tile of this mod whose role is registered it answers what
 * {@link HatchRoles#pe$attach} answers - that pass fills {@code mOutputBusses} for the bus role, {@code mOutputHatches}
 * (or, on a tower host, that host's layer list - see {@link moze_intel.projecte.integration.gt.PeLayeredOutputHatchAdder})
 * for the fluid role and {@code mMufflerHatches} (:204) for the muffler role - and it cancels the stock body so a role-5
 * block is not additionally put into {@code mOutputBusses} where it would be asked for items it does not produce.</p>
 *
 * <p><b>Why the gate is the registered bit and not the whole attach answer.</b> {@code addOutputToMachineList} serves
 * <b>two</b> roles: role 4 (item output, whose stock body is already correct for this block - it <em>is</em> an
 * {@code MTEHatchOutputBus}) and role 5. Taking over for a block whose only registered role is the bus would move a
 * working registration off its stock path, so the injection steps aside unless
 * {@code ME_OUTPUT_HATCH} is registered; the bus role keeps GT++'s own handling. The muffler injection is gated the same
 * way, on {@code MUFFLER}.</p>
 *
 * <p><b>Zero effect on other machines and on stock hatches.</b> The first statement of both bodies is
 * {@code HatchRoles.pe$isProjectEHatch(tile)} - a null-safe {@code instanceof MTEHatchProjectEBase}. A stock
 * {@code MTEHatchOutputBus}, a muffler of any other mod, or a block of this mod without the role returns before a single
 * GT++ field is read, and GT++ then answers with its own {@code instanceof}. The bodies are wrapped and marked
 * ({@link PEDiagnostics}); an escaping throwable leaves the callback alone - GT++ refuses the slot - never a dead
 * structure check. One diagnostic line per decision is emitted under {@code gt_hatch.cfg: outputDebug}, throttled (see
 * {@link HatchRoles#pe$debugCollect}).</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config can reach ({@code mixins.ProjectE.json}), and it is registered by name in
 * {@code AEMixinPlugin.getMixins()}. Same note as {@code PeGtAirIntakeMixin}.</p>
 */
@Mixin(value = GTPPMultiBlockBase.class, remap = false)
public abstract class PeGtGtppHatchMixin {

    /**
     * {@code GTPPMultiBlockBase.java:666-673}, descriptor of the {@code IGregTechTileEntity} overload.
     */
    @Inject(method = "addOutputToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectOutput(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.gtppOutput");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            // Role 4 keeps GT++'s own body: the block is a real MTEHatchOutputBus and its stock route is already right.
            if (!hatch.pe$isRegistered(HatchRole.ME_OUTPUT_HATCH)) return;
            final MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
            final boolean attached = HatchRoles.pe$attach(machine, aTileEntity, aBaseCasingIndex);
            HatchRoles.pe$debugCollect("gtpp.output", machine, aTileEntity, HatchRole.ME_OUTPUT_HATCH, attached);
            cir.setReturnValue(attached);
        } catch (Throwable t) {
            // Callback untouched: GT++ answers the slot with its own body, which is what this machine does without us.
            PEDiagnostics.note("collect.gtppOutput", t);
        }
    }

    /**
     * {@code GTPPMultiBlockBase.java:648-655}. The {@code instanceof MTEHatchMuffler} at :651 is the whole slot decision
     * of GT++'s muffler element, and the hatch of role 7 is a port ({@code MTEHatchMufflerPort}), so the answer has to
     * come from the block's own attach.
     */
    @Inject(method = "addMufflerToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectMuffler(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.gtppMuffler");
        // Same temporary bisect switch the GregTech collector has: with it on, this slot is left to GT++ entirely.
        if (GTHatchConfig.diagSkipMufflerCollect()) return;
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            if (!hatch.pe$isRegistered(HatchRole.MUFFLER)) return;
            final MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
            final boolean attached = HatchRoles.pe$attach(machine, aTileEntity, aBaseCasingIndex);
            HatchRoles.pe$debugCollect("gtpp.muffler", machine, aTileEntity, HatchRole.MUFFLER, attached);
            cir.setReturnValue(attached);
        } catch (Throwable t) {
            PEDiagnostics.note("collect.gtppMuffler", t);
        }
    }
}
