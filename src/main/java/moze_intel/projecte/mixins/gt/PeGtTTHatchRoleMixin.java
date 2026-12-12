package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PeDataInputList;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import tectech.thing.metaTileEntity.hatch.MTEHatchDataInput;
import tectech.thing.metaTileEntity.multi.base.TTMultiblockBase;

/**
 * The TecTech half of the registration template: opens TecTech's own collectors to a ProjectE hatch and to every port it
 * owns, so a TecTech machine registers this block exactly like a GregTech machine does.
 *
 * <p><b>Why a second file is needed.</b> {@code TTMultiblockBase} overrides three of GregTech's collectors with
 * {@code public final} methods - {@code addToMachineList} ({@code TTMultiblockBase.java:1615-1630}),
 * {@code addClassicToMachineList} (:1632-1689) and {@code addMaintenanceToMachineList} (:1912-1934) - and the injected
 * bodies of {@link PeGtHatchRoleMixin} sit in {@code MTEMultiBlockBase}. A virtual call on a TecTech machine therefore
 * dispatches into TecTech's {@code final} override and never reaches the injected base body; an injection into the base
 * class cannot open a slot that the subclass decides by hand. {@code @Mixin(value = TTMultiblockBase.class)} is the only
 * place those three methods can be answered from, and this class is that place - one HEAD injection each, side by side,
 * same guard, same one-line body.</p>
 *
 * <p><b>What is actually closed today, and what is not.</b> The three overrides differ, and the difference decides how
 * much each injection adds:</p>
 * <ul>
 * <li>{@code addToMachineList} (:1615) <b>falls through</b> to {@code super.addToMachineList} (:1629) on its last line,
 * so the generic collector of this mod already answers for a TecTech machine through that fall-through. The injection is
 * there so the answer no longer depends on that one line: it takes over for exactly the same tiles the fall-through
 * reaches (a role of a family GregTech's generic collector serves) and answers the same thing, one frame earlier.</li>
 * <li>{@code addClassicToMachineList} (:1632) returns {@code false} at :1689 without ever calling super, so the generic
 * collector is unreachable on a TecTech machine that collects its hatches this way
 * ({@code MTEBaseModule.java:598}, {@code MTEMicrowave.java:96}). Stock would still accept this block, by
 * {@code instanceof IDualInputHatch} (:1644) or {@code instanceof MTEHatchOutputBus} (:1656) - without asking
 * {@code registeredRoles} and without registering a single port, i.e. a block with no role switched on would occupy the
 * slot as a non-functional hatch.</li>
 * <li>{@code addDataInputToMachineList} (:1954) is the adder of TecTech's own {@code HatchElement.InputData}
 * (:2053-2058) and tests {@code instanceof MTEHatchDataInput} (:1962) - the family of role 16, whose hatch is a <b>port</b>
 * ({@code MTEHatchWirelessInputPort}) and whose target is a private table, so the generic collector above never answers
 * for it ({@link HatchRoles#pe$hasGenericRole}). This is the fourth injection of the file and the only one that also
 * shadows a field ({@code eInputData}, see {@link PeDataInputList}): the adder appends unconditionally (:1965) and the
 * machines sum every entry of that list into their output ({@code MTEQuantumComputer.java:336-341}), so the port asks the
 * list before it calls it.</li>
 * <li>{@code addMaintenanceToMachineList} (:1912) tests {@code instanceof MTEHatchMaintenance} (:1920) and nothing else,
 * and this mod's block is an {@code MTEHatchOutputBus} - role 8 is refused on <b>every</b> TecTech machine that offers a
 * maintenance slot, the quantum computer included ({@code MTEQuantumComputer.java:102-114} names
 * {@code HatchElement.Maintenance} in its {@code atLeast} chain, whose adder is
 * {@code MTEMultiBlockBase::addMaintenanceToMachineList} - {@code HatchElement.java:36}). Its maintenance hatch is a
 * <b>port</b> ({@code MTEHatchMaintenancePort}), which is why the answer has to come from the block's own attach.</li>
 * </ul>
 *
 * <p><b>The uncertainty branch at :1928-1932 is stock and stays stock.</b> TecTech's maintenance collector also accepts
 * an {@code MTEHatchUncertainty} on a maintenance slot; that is its own family, it can never be a tile of this mod, and
 * the injection here only takes over for a block that is ours <b>and</b> has role 8 registered. Every other call -
 * {@code null}, a TileEntity of another mod, a stock {@code MTEHatchMaintenance}, a stock
 * {@code MTEHatchUncertainty}, or a block of this mod with no maintenance role - returns before any field is read or
 * written, and the whole stock body (both branches) answers.</p>
 *
 * <p><b>Zero effect on other tiles.</b> The first statement of every injected body is
 * {@code HatchRoles.pe$isProjectEHatch(tile)}: a null-safe {@code instanceof MTEHatchProjectEBase}, a class only this mod
 * instantiates. A tile that fails it is left to the original body byte for byte - nothing is written, no return value is
 * set, no list is touched. The machine is read through the {@code MTEMultiBlockBase} supertype only, and the role table
 * ({@link HatchRoles#pe$hasGenericRole}, {@link HatchRoles#pe$cloudClientSlot},
 * {@link MTEHatchProjectEBase#pe$isRegistered}) decides, never this class.</p>
 *
 * <p><b>The one field this file shadows.</b> {@code eInputData} ({@code TTMultiblockBase.java:134}) is {@code protected},
 * so the "is the port already in there?" question of role 16 cannot be asked from {@code HatchRoles}; it is shadowed here
 * and read through {@link PeDataInputList}, the same all-or-nothing trade {@code PeGtUncertaintyMixin} makes for
 * {@code eUncertainHatches} (that injection and that {@code @Shadow} belong to the same class and the same TecTech
 * version, so they fail or apply together; {@code require = 1} on each injection makes a second half-mismatch loud).</p>
 *
 * <p><b>Diagnostics.</b> Every body is marked on entry ({@code [PEDiag] reached collect.tt.*}) and wrapped in
 * {@code catch (Throwable)} + {@link PEDiagnostics#note}, never rethrown: an escaping throwable would reach FML's Log4j
 * and be reported through {@code ThrowableProxy}, which resolves stack frame classes under RFB and replaces the real
 * cause. Where the catch swallows, the callback is untouched, so TecTech's own body answers that slot and no machine of
 * any mod loses a form it had.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} (this mod's GregTech corner) but declares
 * {@code moze_intel.projecte.mixins.ae2}, the one package the single loaded config ({@code mixins.ProjectE.json},
 * {@code gradle.properties:mixinsPackage}) can reach: GTNHGradle hard codes the manifest attribute {@code MixinConfigs}
 * to {@code "mixins.<modId>.json"} and Mixin resolves an entry of its {@code mixins} array by plain string concatenation
 * {@code package + name}. This class is registered in that array (not in {@code AEMixinPlugin}), the same route as the
 * other {@code PeGt*} mixins of the config.</p>
 */
@Mixin(value = TTMultiblockBase.class, remap = false)
public abstract class PeGtTTHatchRoleMixin implements PeDataInputList {

    @Inject(method = "clearHatches_EM()V", at = @At("HEAD"), require = 1)
    private void pe$clearShared(CallbackInfo callback) {
        final MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
        moze_intel.projecte.integration.gt.PeCelestialModules.clearShared(machine);
        moze_intel.projecte.integration.gt.PeBigParallel.forget(machine);
    }

    @Inject(method = "structureCheck_EM(Ljava/lang/String;III)Z", at = @At("RETURN"), require = 1)
    private void pe$sharePorts(String piece, int x, int y, int z, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValue())
            moze_intel.projecte.integration.gt.PeCelestialModules.sharePorts((MTEMultiBlockBase) (Object) this);
    }

    /** The machine's data input list ({@code TTMultiblockBase.java:134}); read only, never written by this mod. */
    @Shadow
    protected ArrayList<MTEHatchDataInput> eInputData;

    @Override
    public List<MTEHatchDataInput> pe$inputData() {
        return eInputData;
    }

    /**
     * {@code TTMultiblockBase.java:1615}: TecTech's generic collector, which falls through to
     * {@code super.addToMachineList} (:1629). Answered here for the same tiles the fall-through reaches - a role of a
     * family GregTech's generic collector serves, asked as one IN/OUT question
     * ({@link HatchRoles#pe$hasGenericRole}) - so a TecTech machine registers this block whether or not that one line is
     * ever executed again. Anything else is left to the stock body, which then answers exactly what it answered before.
     */
    @Inject(method = "addToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectGeneric(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.tt.addToMachineList");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            if (!HatchRoles.pe$hasGenericRole(aTileEntity)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            // No setReturnValue: the stock body answers, and the guard above may itself be what failed.
            PEDiagnostics.note("collect.tt.addToMachineList", t);
        }
    }

    /**
     * {@code TTMultiblockBase.java:1632}: the classic collector of TecTech's godforge and microwave. Stock decides by
     * {@code instanceof} alone (:1644-1688) and <b>never calls super</b> (:1689 returns {@code false}), so there is no
     * fall-through that could answer for this block: it would be collected into {@code mDualInputHatches} (:1644) or
     * {@code mOutputBusses} (:1656) with no role switched on and no port registered - an output bus that refuses every
     * stack ({@code MTEHatchProjectEBase#pe$storePartial} with the role off) sitting in a formed machine. The take-over is
     * therefore total for a tile of this mod, which is what makes this collector answer what GregTech's generic collector
     * answers for it: {@code false}, i.e. the position counts as an empty hatch slot.
     */
    @Inject(method = "addClassicToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectClassic(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.tt.addClassicToMachineList");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            // No role of a generic family registered: refused, never handed to the stock instanceof chain.
            if (!HatchRoles.pe$hasGenericRole(aTileEntity)) {
                cir.setReturnValue(false);
                return;
            }
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            PEDiagnostics.note("collect.tt.addClassicToMachineList", t);
        }
    }

    /**
     * {@code TTMultiblockBase.java:1954}: TecTech's data input collector, the adder of its own
     * {@code HatchElement.InputData} (:2053-2058) - the element of the quantum computer
     * ({@code MTEQuantumComputer.java:109}), the research station ({@code MTEResearchStation.java:134}), the network switch
     * ({@code MTENetworkSwitch.java:102} / :104) and its advanced variant ({@code MTENetworkSwitchAdv.java:124}).
     *
     * <p><b>Why an injection here and not the generic collector above.</b> {@link HatchRole#CLOUD_CLIENT} is a private
     * table ({@link HatchRole.Target#PRIVATE_CLOUD}), so {@link HatchRoles#pe$hasGenericRole} is false for a block that
     * only carries that role and the collectors above leave the slot to the stock body - which tests
     * {@code instanceof MTEHatchDataInput} (:1962) and nothing else. This mod's block is an {@code MTEHatchOutputBus}, never
     * that family; the hatch of the role is a <b>port</b>
     * ({@link moze_intel.projecte.integration.gt.MTEHatchWirelessInputPort}), which is why the answer has to come from the
     * block's own attach. The gate names role 16 and
     * {@link HatchRoles#pe$cloudClientSlot} (the server role keeps the slot when both cloud roles are on).</p>
     *
     * <p><b>What the injection adds.</b> For a block of this mod it answers what {@link HatchRoles#pe$attach} answers, and
     * that pass hands the machine this same adder plus a tile view of the port ({@code HatchRoles.pe$registerPort}, case
     * {@code PRIVATE_CLOUD}), so {@code eInputData} (:134) is still written by the stock body at :1965 - by this method,
     * one recursion deeper, with the port as its MTE. The recursion terminates on its first line: the view's
     * {@code getMetaTileEntity()} answers with the port, which is not an {@code MTEHatchProjectEBase}.</p>
     *
     * <p><b>Zero effect on other tiles.</b> The first line is {@code HatchRoles.pe$isProjectEHatch(tile)}; a stock
     * {@code MTEHatchWirelessComputationInput}, a data pipe end, a tile of another mod, or a block of this mod without
     * that role returns before any field is read, and then the stock body answers with its own {@code instanceof}. The
     * method is declared once on this base class and is {@code final}, so it covers every TecTech machine that offers the
     * element without a patch per machine.</p>
     */
    @Inject(method = "addDataInputToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectDataInput(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.tt.addDataInputToMachineList");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            if (!HatchRoles.pe$cloudClientSlot((MTEHatchProjectEBase) aTileEntity.getMetaTileEntity())) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            // Callback untouched: TecTech rejects the slot, which is what this machine answers without this mod.
            PEDiagnostics.note("collect.tt.addDataInputToMachineList", t);
        }
    }

    /**
     * {@code TTMultiblockBase.java:1912}: the maintenance collector of every TecTech machine that offers the element
     * ({@code HatchElement.Maintenance}, adder {@code MTEMultiBlockBase::addMaintenanceToMachineList} -
     * {@code HatchElement.java:36} - resolved virtually, so a TecTech machine arrives here). The gate names role 8 and
     * nothing else: a block of this mod without that role returns and both stock branches, the
     * {@code MTEHatchMaintenance} one (:1920) and the {@code MTEHatchUncertainty} fallback (:1928), answer as before.
     */
    @Inject(method = "addMaintenanceToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectMaintenance(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.tt.addMaintenanceToMachineList");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            if (!((MTEHatchProjectEBase) aTileEntity.getMetaTileEntity()).pe$isRegistered(HatchRole.MAINTENANCE)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            // Callback untouched: TecTech rejects the slot, which is what this machine answers without this mod, and its
            // uncertainty fallback stays reachable.
            PEDiagnostics.note("collect.tt.addMaintenanceToMachineList", t);
        }
    }
}
