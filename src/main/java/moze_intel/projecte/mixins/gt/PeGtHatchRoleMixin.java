package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.GTHatchConfig;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * The reusable registration template: lets a ProjectE hatch (and every port it owns) into GregTech's typed hatch lists.
 *
 * <p>Target: {@code gregtech/api/metatileentity/implementations/MTEMultiBlockBase.java}. The collectors there decide by
 * {@code instanceof} on a concrete hatch family - {@code addToMachineList} :1938-1981 and
 * {@code addOutputBusToMachineList} :2095-2106 - so a subclass of {@code MTEHatchOutputBus} would already pass for the
 * bus role. What this mixin adds is (1) the configuration gate: a hatch whose role is switched off is refused exactly as
 * if GT did not know the type, (2) the port registration of {@link HatchRoles#pe$attach}, (3) one more entry point,
 * {@code addToMachineList}, so machines that still use the generic collector behave the same, (4) the one gate the
 * stock dual input collector is missing - see the next paragraph, and (5) the item half of void protection,
 * {@code canDumpItemToME} (:2742-2756), which GregTech closes to every bus that is not its own
 * {@code MTEHatchOutputBusME} - see {@code pe$canDumpItemToME}, and (6) the fluid input slot of role 14,
 * {@code addInputHatchToMachineList} (:2108-2122), which stock refuses for a block that is not an
 * {@code MTEHatchInput} - see {@code pe$collectInputHatch}, and (7) the one registration the dual input branch never
 * makes, role 2's port in {@code mInputBusses} - see {@code pe$collectInputBusPort}.</p>
 *
 * <p><b>The input bus role needs a gate, not a collector, plus one port registration after it.</b>
 * {@code addInputBusToMachineList} :2072-2093 opens with
 * {@code if (aMetaTileEntity instanceof IDualInputHatch hatch)} (:2076) and moves such a block into
 * {@code mDualInputHatches} (:2080) before it ever asks about {@code MTEHatchInputBus}; the main tile implements that
 * interface and answers it through its pattern port (see {@link MTEHatchProjectEBase}), so the stock body collects role
 * 1 by itself. That branch tests {@code instanceof} and nothing else: it never looks at {@code registeredRoles}, so a
 * block whose pattern role was never switched on would still take the hatch slot - the opposite of "switched off
 * registers nothing". {@code pe$gateInputBus} closes exactly that hole by refusing the slot, and it collects nothing
 * itself: for a registered block it returns and lets the stock body do the work.</p>
 *
 * <p><b>But that branch registers only the block, and role 2 is a port.</b> {@code mDualInputHatches} is the right list
 * for the pattern half and the wrong one for role 2: its port is a plain item region that has to be <b>merged</b> with
 * the machine's other input busses, not tried on its own ({@code MTEHatchProjectEBase#pe$extraInventories} records why
 * it left {@code inventories()}), so it belongs in {@code mInputBusses}. Nothing on the stock path puts it there - the
 * collector returns at :2080 and never reaches the {@code MTEHatchInputBus} branch - which is why
 * {@code pe$collectInputBusPort} runs at {@code RETURN} of the same method, after GregTech has answered. That ordering
 * is the whole point: the stock body stays the authority on whether the slot is accepted at all
 * ({@code supportsCraftingMEBuffer()}, :2077), and the port is only registered when it said {@code true}.</p>
 *
 * <p><b>Zero effect on other mods' tiles.</b> Every collector injection starts with
 * {@code HatchRoles.pe$isProjectEHatch(tile)}, a null-safe {@code instanceof MTEHatchProjectEBase}; a tile that is not
 * ours returns before any GT field is read or written, so the stock body runs untouched. The one injection that is not
 * about a tile - {@code pe$canDumpItemToME} - scans the machine's own {@code mOutputBusses} and does nothing at all
 * unless a bus of this mod is in it. No other class is targeted and no field is added to {@code MTEMultiBlockBase}.</p>
 *
 * <p><b>Diagnostics.</b> Every injected body is wrapped and marked (see {@link PEDiagnostics}): the entry point leaves a
 * {@code [PEDiag] reached collect.<name>} line, an escaping {@code Throwable} leaves a {@code [PEDiag]} line with its
 * class name and message and is then swallowed - never rethrown, because FML would hand it to Log4j, whose
 * {@code ThrowableProxy} resolves the stack frame classes under RFB and replaces the real cause with its own
 * class-loading failure. Where the catch swallows, the callback is left untouched, so the stock body answers for that
 * slot and no other mod's block changes behaviour. {@code pe$canDumpItemToME} is the one body that is not marked on
 * entry: its question is asked once per recipe check of every machine, so it marks the hit path only and only while
 * {@code gt_hatch.cfg: outputDebug} is on - the same switch as the {@code [PEOut]} lines it is meant to be read
 * next to.</p>
 *
 * <p><b>Why this file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}.</b> GTNHGradle
 * hard codes the jar manifest attribute {@code MixinConfigs} to the single value {@code "mixins.<modId>.json"}
 * ({@code ToolchainModule.java}, the {@code props.usesMixins} branch), and Mixin resolves an entry of that config's
 * {@code mixins} array by plain string concatenation {@code package + name}
 * ({@code MixinConfig#prepareMixins}: {@code String fqMixinClass = this.mixinPackage + mixinClass}). A second config
 * file is therefore never loaded, and the only package the one loaded config can reach is
 * {@code moze_intel.projecte.mixins.ae2} (the {@code package} of {@code mixins.ProjectE.json}, which must stay in sync
 * with {@code gradle.properties:mixinsPackage}). The class is declared in that package so it is actually applied; the
 * file lives in the {@code mixins/gt} tree because that is this mod's GregTech corner. Moving the file into
 * {@code mixins/ae2/} would make directory and package agree without touching a single line - it is only left here
 * until the coordinator decides which side to move.
 */
@Mixin(value = MTEMultiBlockBase.class, remap = false)
public abstract class PeGtHatchRoleMixin {

    @Inject(method = "getStoredInputsForColor(Ljava/util/Optional;)Ljava/util/ArrayList;", at = @At("RETURN"), require = 1)
    private void pe$uniqueItems(java.util.Optional<Byte> color,
        CallbackInfoReturnable<java.util.ArrayList<net.minecraft.item.ItemStack>> cir) {
        moze_intel.projecte.integration.gt.PeNyarInputs.deduplicateItems((MTEMultiBlockBase) (Object) this, cir.getReturnValue());
    }

    @Inject(method = "getStoredFluidsForColor(Ljava/util/Optional;)Ljava/util/ArrayList;", at = @At("RETURN"), require = 1)
    private void pe$uniqueFluids(java.util.Optional<Byte> color,
        CallbackInfoReturnable<java.util.ArrayList<net.minecraftforge.fluids.FluidStack>> cir) {
        moze_intel.projecte.integration.gt.PeNyarInputs.deduplicateFluids((MTEMultiBlockBase) (Object) this, cir.getReturnValue());
    }

    /** {@code MTEMultiBlockBase.java:1938}: the collector older machines call for every hatch-like block. */
    @Inject(method = "addToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectGeneric(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.generic");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            // "Nothing registered" answers exactly like a block GT does not know: the slot counts as empty.
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            // No setReturnValue: the only safe answer is the stock one, and the guard above may itself be what failed.
            PEDiagnostics.note("collect.generic", t);
        }
    }

    /** {@code MTEMultiBlockBase.java:2095}: the collector the structure element of the output bus role uses. */
    @Inject(method = "addOutputBusToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectOutputBus(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.outputBus");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            PEDiagnostics.note("collect.outputBus", t);
        }
    }

    /**
     * {@code MTEMultiBlockBase.java:2072}: the collector every dual input role of the block calls. Stock asks
     * {@code instanceof IDualInputHatch} and nothing else (:2076-2081), then puts the block into
     * {@code mDualInputHatches} - the right list for it, but the question {@code registeredRoles} answers is never
     * asked, so a block with no role switched on would occupy the slot. This injection is a gate and only a gate: a
     * registered block returns and the stock body collects it, an unregistered one is refused before anything is added,
     * which is the same answer GT gives for a block it does not know.
     *
     * <p><b>The gate is the family, not one row.</b> {@link HatchRole#PATTERN_INPUT},
     * {@link HatchRole#MANUAL_INPUT_4X4} and {@link HatchRole#DUAL_INPUT_ME} all carry {@code Target.INPUT_BUS}, i.e.
     * they are one and the same {@code HatchElement.InputBus} slot of the host structure and reach this collector
     * through {@code addInputBusToMachineList}; the three switches are independent bits, so a block on which only the
     * manual or only the stocking role was ever registered must still be able to hold the slot - registering any one of
     * them occupies it. Which of the three then contributes content is decided by {@code HatchRoles.pe$attach} and, per
     * recipe check, by each port's own active bit, never here.</p>
     */
    @Inject(method = "addInputBusToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$gateInputBus(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.gateInputBus");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            // The master switch being off makes the block an ordinary one: stock must not collect it either.
            if (HatchRoles.pe$suppressed(aTileEntity)) {
                cir.setReturnValue(false);
                return;
            }
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            if (hatch.pe$nyarActive() || (Object) this instanceof tectech.thing.metaTileEntity.multi.MTEEyeOfHarmony) {
                cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
                return;
            }
            if (HatchRoles.pe$anyRoleInFamily(hatch::pe$isRegistered, gregtech.api.enums.HatchElement.InputBus)) return;
            cir.setReturnValue(false);
        } catch (Throwable t) {
            PEDiagnostics.note("collect.gateInputBus", t);
        }
    }

    /**
     * {@code MTEMultiBlockBase.java:2072}, at {@code RETURN}: the half of the input bus role the stock dual input branch
     * cannot do - role 2's port into {@code mInputBusses} (see {@link HatchRoles#pe$registerManualInputBus}).
     *
     * <p><b>Why RETURN and not the gate above.</b> The stock body decides whether the slot is accepted at all
     * ({@code supportsCraftingMEBuffer()}, :2077) and does the texture/icon work of the block itself (:2078-2079); that
     * method is {@code protected} (:1027) and the accepts-that-block answer is not reproducible from outside, so
     * reimplementing the branch to take over instead would be the only alternative - and it would silently promote this
     * block on {@code MTECircuitAssemblyLine} (:674-677) and {@code MTETreeFarm} (:182-184), where GregTech refuses it.
     * Running afterwards keeps one authority for the answer and adds one registration on top of it:
     * {@code cir.getReturnValueZ()} is GregTech's verdict, and {@code false} registers nothing.</p>
     *
     * <p><b>What it adds, and only that.</b> {@code mDualInputHatches} is still filled by the stock body alone (:2080),
     * so role 1's pattern slots keep their dual input registration; role 2's port goes into {@code mInputBusses} so GT
     * merges it with the machine's other buses ({@code getStoredInputsForColor}, :1112-1122) or walks it per hatch when
     * input separation is on (:1083-1093). Before this, no ordinary multiblock ever saw the port (only
     * {@code pe$gateInputBus}'s Eye of Harmony branch reaches {@code HatchRoles.pe$attach}), which is the "no usable
     * recipe found" regression.</p>
     *
     * <p><b>Idempotent, and inert for everyone else.</b> The registration is {@code contains}-guarded and GT clears the
     * hatch lists per structure check ({@code clearHatches}, :484-496); a tile that is not ours returns before any field
     * is touched, and a switched-off block answers {@code false} at the gate above, which also means the stock body never
     * ran and this handler does nothing.</p>
     */
    @Inject(method = "addInputBusToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("RETURN"), require = 1)
    private void pe$collectInputBusPort(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.inputBusPort");
        try {
            // GregTech's verdict, in either half: a refused slot gets no bus, and that is deliberate (see above).
            if (!cir.getReturnValueZ()) return;
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            HatchRoles.pe$registerManualInputBus((MTEMultiBlockBase) (Object) this,
                (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity(), aBaseCasingIndex);
        } catch (Throwable t) {
            // Never rethrown: the collector already answered, and an exception here would void a structure check that
            // GregTech has finished deciding (see PEDiagnostics).
            PEDiagnostics.note("collect.inputBusPort", t);
        }
    }

    /**
     * {@code MTEMultiBlockBase.java:2050}: the collector the structure element of the muffler role calls
     * ({@code HatchElement.java:29} names {@code MTEMultiBlockBase::addMufflerToMachineList}, and
     * {@code HatchElementBuilder.java:409-413} / :434-438 is literally {@code adder.apply(...)} - a slot of that element is
     * only accepted when this method answers {@code true}). Stock asks {@code instanceof MTEHatchMuffler} (:2054) and
     * nothing else, which the block can never be: this mod's muffler is a <b>port</b>, so the answer has to come from the
     * block's own attach. Same shape and same guard as the output hatch gate below - a no-op for every tile that is not
     * ours, and a no-op for everyone while no role of that family is implemented.
     */
    @Inject(method = "addMufflerToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectMuffler(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.muffler");
        // TEMP-DIAG (W3a bisect): the switch turns this injection back into a no-op, so the wave 3 muffler collector can
        // be excluded from a start-up crash without a recompile. Remove together with the switch.
        if (GTHatchConfig.diagSkipMufflerCollect()) {
            PEDiagnostics.mark("diagSkipMufflerCollect=true: addMufflerToMachineList left to GregTech");
            return;
        }
        try {
            if (HatchRoles.pe$whitelistFor(gregtech.api.enums.HatchElement.Muffler)
                .isEmpty()) return;
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            PEDiagnostics.note("collect.muffler", t);
        }
    }

    /**
     * {@code MTEMultiBlockBase.java:643-671}: role 8's free repair, at the HEAD of the inspection. Every maintenance port
     * of this mod claims the six tool flags GT reads at :646-659 (and releases them when its role is off), so a machine
     * wearing this block repairs itself with no supply and no tool - the semantics of the reference block of the line,
     * see {@code MTEHatchMaintenancePort}'s class doc and {@code HatchRoles.pe$claimMaintenance}.
     *
     * <p>HEAD, not RETURN: GT clears the flags at the end of the same pass (:661-666), so a claim made after that point
     * would be gone by the next inspection and would instead have to be repeated every tick from somewhere else. HEAD
     * guarantees claim and read are in the same pass, and it removes the need for any tick at all - which matters here
     * because a port is not a world tile and would never be ticked.</p>
     *
     * <p>No mark on entry: this runs once per tick per formed multiblock, which is the one place where
     * {@code PEDiagnostics.mark} would cost more than it explains (same rule as {@code pe$canDumpItemToME}). The body is
     * a scan of the machine's own list with an {@code instanceof} guard, so a machine without a port of this mod answers
     * exactly what it answered before.</p>
     */
    @Inject(method = "checkMaintenance()V", at = @At("HEAD"), require = 1)
    private void pe$claimMaintenance(CallbackInfo ci) {
        try {
            HatchRoles.pe$claimMaintenance((MTEMultiBlockBase) (Object) this);
        } catch (Throwable t) {
            // Callback untouched and nothing thrown: the stock inspection runs, a repair may be missed, no tick dies.
            PEDiagnostics.note("repair.claim", t);
        }
    }

    /**
     * {@code MTEMultiBlockBase.java:1983-1998}: the collector the structure element of the maintenance role calls
     * ({@code HatchElement.java:36-37} names {@code MTEMultiBlockBase::addMaintenanceToMachineList}, and
     * {@code HatchElementBuilder.build()} decides a hatch slot by {@code mAdder.apply(...)} alone - :409-413 / :434-438).
     * Stock asks {@code instanceof MTEHatchMaintenance} (:1987) and nothing else, which this mod's block can never be:
     * its maintenance hatch is a <b>port</b> ({@code MTEHatchMaintenancePort}). Same shape, same guard and same gate as
     * {@code pe$collectMuffler}: the role table decides, so while no role of that family is implemented the stock body
     * answers for everyone, us included.
     *
     * <p>Opening this slot is safe precisely because role 8 repairs without consumables: the port claims the six flags at
     * every inspection ({@code pe$claimMaintenance} above), so a machine whose only maintenance hatch is this block never
     * lands in {@code getRepairStatus() == 0} + {@code stopMachine(NO_REPAIR)} (:599-603). With the role switched off the
     * machine is exactly where a stock hatch without tools leaves it, and switching the role back on repairs it again.</p>
     */
    @Inject(method = "addMaintenanceToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectMaintenance(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.maintenance");
        try {
            if (HatchRoles.pe$whitelistFor(gregtech.api.enums.HatchElement.Maintenance)
                .isEmpty()) return;
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            PEDiagnostics.note("collect.maintenance", t);
        }
    }

    /**
     * {@code MTEMultiBlockBase.java:2124}: the collector the structure element of the output hatch role calls, so the
     * same block is also accepted on an output hatch slot. Gated by the role table
     * ({@code HatchRoles.pe$whitelistFor}): while no role of that family is implemented the stock body runs for everyone,
     * us included.
     */
    @Inject(method = "addOutputHatchToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectOutputHatch(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.outputHatch");
        try {
            if (HatchRoles.pe$whitelistFor(gregtech.api.enums.HatchElement.OutputHatch)
                .isEmpty()) return;
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            PEDiagnostics.note("collect.outputHatch", t);
        }
    }

    /**
     * {@code MTEMultiBlockBase.java:2108-2122}: the collector the structure element of the fluid input role calls
     * ({@code HatchElement.java:44-48} names {@code MTEMultiBlockBase::addInputHatchToMachineList} as its adder, and
     * {@code HatchElementBuilder.build()} decides a hatch slot by {@code mAdder.apply(...)} alone - :409-413 / :434-438).
     * Stock decides the slot by {@code instanceof MTEHatchInput} (:2115), which this mod's block - an
     * {@code MTEHatchOutputBus} - can never be: its water intake is a <b>port</b>
     * ({@code MTEHatchReservoirPort}, a real {@code MTEHatchReservoir} and therefore a real {@code MTEHatchInput};
     * {@code MTEHatchReservoir.java:15}, {@code MTEHatchFluidGenerator.java:23}).
     *
     * <p><b>The gate is two questions, because the family has two kinds of row.</b> The water row's
     * {@link HatchRole.Target} is a private one ({@code PRIVATE_WATER}, {@code element() == null}) on purpose - it must
     * never be whitelisted into a structure's {@code mteClasses} - so a role table query cannot answer for it and it is
     * asked by name. Every row whose target <em>is</em> this element is asked through the family
     * ({@code HatchRoles.pe$anyRoleInFamily}), which is what makes role 65 ({@code MANUAL_FLUID_INPUT},
     * {@code Target.INPUT_HATCH}) able to hold the slot it names. Naming rows one at a time here is what broke the fluid
     * row: the gate covered the water row only, so on a host that offers this element <b>first</b>
     * ({@code MTELargeChemicalReactor.java:72} / :80 - {@code atLeast(InputHatch, OutputHatch, InputBus, ...)}) the block
     * was refused here, GT's short-circuit OR fell through to {@code OutputHatch}, and {@code pe$attach} ran from
     * <em>that</em> collector or not at all. A block of this mod with neither kind of row returns and stock's
     * {@code instanceof} refuses it, exactly as for any block GT does not know.</p>
     *
     * <p><b>What a registered block gets.</b> {@link HatchRoles#pe$attach}, whose {@code PRIVATE_WATER} case hands the
     * machine this same adder plus a tile view of the port, so {@code mInputHatches} is written by the stock body at
     * :2119 - one recursion deeper, with the port as its MTE. The recursion terminates on the first line of this method:
     * the view answers {@code getMetaTileEntity()} with the port, which is not an {@code MTEHatchProjectEBase}. Nothing is
     * added twice: the register case asks {@code mInputHatches} whether the port is already in it before calling the adder,
     * which appends unconditionally ({@code return mInputHatches.add(hatch)}).</p>
     */
    @Inject(method = "addInputHatchToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectInputHatch(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.inputHatch");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            if (!HatchRoles.pe$acceptsFluidInput(hatch)) return;
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            // Callback untouched: GregTech refuses the slot, which is what it answers without this mod.
            PEDiagnostics.note("collect.inputHatch", t);
        }
    }

    /**
     * {@code MTEMultiBlockBase.java:2742-2756} - the item half of void protection, answered for this mod's own output
     * bus. {@code VoidProtectionHelper.determineParallel()} asks it before any arithmetic (:173:
     * {@code if (protectExcessItem && itemOutputs.length > 0 && !machine.canDumpItemToME())}) and never enters
     * {@code calculateMaxItemParallels()} (:282-375) when the answer is {@code true}. That arithmetic is the only step
     * of {@code ParallelHelper.determineParallel()} (:449-471, result
     * {@code CheckRecipeResultRegistry.ITEM_OUTPUT_FULL} at :463-465, lang key
     * {@code GT5U.gui.text.item_output_full}) that can fail an otherwise ready recipe for want of room - and its
     * verdict is "no <em>usable</em> slot", not "no space": it sums the free room of the bus inventories (:293-372) and
     * answers 0 when that sum is 0, so a bus that shows no usable slot at all reads exactly like a full one.
     *
     * <p><b>Why this block needs the answer and GregTech cannot give it.</b> Both the "infinite room" branch of
     * {@code getItemOutputSlots} (:2685-2693) and the body of this method (:2744-2755) test
     * {@code instanceof MTEHatchOutputBusME}. This mod's bus is an {@code MTEHatchOutputBus}, so GregTech always
     * walks its plain inventory slots (:2668-2684) and computes parallels from what <em>those</em> can hold - a number
     * with no meaning for a bus whose {@code storePartial} keeps items in an ME cache (up to
     * {@link MTEHatchProjectEBase#PE_MAX_CACHED_STACKS} entries) and leaves every slot empty
     * ({@code MTEHatchProjectEBase#pe$storePartial}). The block does not need that room, so the arithmetic must not
     * run.</p>
     *
     * <p><b>True is a fact here, not a guess.</b> While the output role is on, {@code storePartial} accepts every stack
     * even with the node offline: it buffers first and {@code flushCache} drains the buffer once the grid is back, so
     * "the output reaches ME" holds without the network being up. A machine holding such a bus therefore need not ask
     * the room question at all.</p>
     *
     * <p><b>The guard is narrower than "the type is present", on purpose.</b> Being in the list and being able to take
     * the product are two different facts, and only the second one makes {@code true} honest:</p>
     * <ul>
     * <li>{@link HatchRole#ME_OUTPUT_BUS} must be <em>active</em>. {@code HatchRoles.pe$attach} fills the list on the
     * <em>registration</em> bit (:133-136), and a role the player merely switched off keeps its entry
     * ({@code MTEHatchProjectEBase#pe$applyFromGui}, {@code PE_OP_DISABLE}: registered, not active) - in that state
     * {@code storePartial} refuses every stack, so {@code true} would void the recipe output.</li>
     * <li>The block must be {@code isValid()}: a dead or re-cased block is dropped by {@code filterValidMTEs} on the
     * real output path ({@code MTEMultiBlockBase.java:1641-1649}), so it could never be the sink.</li>
     * <li>The item cache must have room ({@link MTEHatchProjectEBase#pe$meCacheCount()} below
     * {@link MTEHatchProjectEBase#PE_MAX_CACHED_STACKS}). That is the same cut-off GregTech's own ME bus checks
     * ({@code MTEHatchOutputBusME.canAcceptItem}, :181-183); without it this method would claim "the product lands in
     * ME" while {@code storePartial} is refusing it, and the product would be voided instead of the machine asking for
     * room.</li>
     * </ul>
     * <p>Nothing else is read: no proxy, no grid, no item, and the block keeps its own "accept" logic where it
     * belongs - in {@code storePartial}.</p>
     *
     * <p><b>Zero effect on every other block.</b> The loop skips every object that is not
     * {@code MTEHatchProjectEBase}; when the list holds no bus of this mod the callback is left untouched and
     * GregTech's own body answers. No field is added to {@code MTEMultiBlockBase}, no other class is targeted.</p>
     */
    @Inject(method = "canDumpItemToME()Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$canDumpItemToME(CallbackInfoReturnable<Boolean> cir) {
        try {
            for (MTEHatchOutputBus bus : ((MTEMultiBlockBase) (Object) this).mOutputBusses) {
                if (!(bus instanceof MTEHatchProjectEBase)) continue;
                final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) bus;
                if (!hatch.pe$roleEnabled(HatchRole.ME_OUTPUT_BUS) || !hatch.isValid()) continue;
                // Same cut-off GregTech's own ME bus uses (canAcceptItem, MTEHatchOutputBusME.java:181-183): only claim
                // the dump while the cache has room, so a verified-true here is never paid for with a voided stack.
                if (!hatch.pe$nyarActive() && hatch.pe$meCacheCount() >= MTEHatchProjectEBase.PE_MAX_CACHED_STACKS) continue;
                // The question is asked every recipe check of every machine ({@code IVoidable.java:82-85} says so
                // itself), so the mark sits on the hit path only and rides outputDebug instead of being paid per call.
                if (GTHatchConfig.outputDebug()) PEDiagnostics.mark("output.canDumpItemToME.dumpToME");
                cir.setReturnValue(true);
                return;
            }
        } catch (Throwable t) {
            // Callback left alone: GregTech answers what it answers without this mod - a "no item output space" report,
            // never a lost stack.
            PEDiagnostics.note("output.canDumpItemToME", t);
        }
    }
}
