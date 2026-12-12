package moze_intel.projecte.integration.gt;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ggfab.mte.MTEAdvAssLine;
import gregtech.api.enums.HatchElement;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchBulkCatalystHousing;
import gregtech.api.metatileentity.implementations.MTEHatchDataAccess;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchMaintenance;
import gregtech.api.metatileentity.implementations.MTEHatchMuffler;
import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.tileentities.machines.multi.MTEAssemblyLine;
import gregtech.common.tileentities.machines.multi.MTEDrillerBase;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchAirIntake;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchElementalDataOrbHolder;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.base.GTPPMultiBlockBase;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.nbthandlers.MTEHatchCatalysts;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.MTEQuantumForceTransformer;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.production.chemplant.MTEChemicalPlant;
import moze_intel.projecte.utils.PELogger;
import tectech.thing.metaTileEntity.hatch.MTEHatchDataInput;
import tectech.thing.metaTileEntity.hatch.MTEHatchDataOutput;
import tectech.thing.metaTileEntity.hatch.MTEHatchUncertainty;
import tectech.thing.metaTileEntity.hatch.MTEHatchWirelessComputationOutput;
import tectech.thing.metaTileEntity.multi.MTEDataBank;
import tectech.thing.metaTileEntity.multi.MTEQuantumComputer;
import tectech.thing.metaTileEntity.multi.base.TTMultiblockBase;

/**
 * Everything the GregTech mixins are allowed to do, kept here so the injected code stays a handful of lines.
 *
 * <p><b>Scope.</b> Every entry point answers {@code false} / does nothing unless the tile in question really carries a
 * {@link MTEHatchProjectEBase}, which is the whole argument for "no side effect on other mods' tiles": the injected
 * methods of {@code MTEMultiBlockBase} keep their stock behaviour for every {@code IMetaTileEntity} that is not ours,
 * because no branch below is taken for it ({@code instanceof} on a class only this mod can instantiate).</p>
 *
 * <p><b>Two sets, one table.</b> Which roles occupy a slot is
 * {@link MTEHatchProjectEBase#pe$isRegistered(HatchRole)} (the persistent {@code registeredRoles} set), never the config
 * and never the momentary state. A block whose set is empty is not a hatch at all: {@link #pe$attach} registers nothing
 * and reports {@code false}, so the injected collector answers "not a hatch" and the host treats that position as empty.
 * A role that is registered but switched off (not in {@code activeRoles}) stays in the lists - the structure must not
 * fall apart when a player flips a switch - and only loses its function, which the port and the main tile decide for
 * themselves ({@link HatchPort#functional()}).</p>
 *
 * <p><b>The one exception is the dual input family.</b> GT collects those itself, by {@code instanceof IDualInputHatch}
 * on the base tile's MTE ({@code MTEMultiBlockBase.java:2076-2081}), so there is no injected collector between the
 * structure check and {@code mDualInputHatches} and a block with that role still unregistered is accepted on the slot -
 * it simply answers every dual input call with "nothing" ({@code MTEHatchProjectEBase}'s forwarding methods, and
 * {@link HatchPort#functional()} inside the port). A registered role is put into the same list by
 * {@link #pe$registerPort} when the generic collector reaches this class.</p>
 *
 * <p><b>Ports.</b> A hatch is one block but may need to sit in several of GT's typed hatch lists at once, and those lists
 * are typed to concrete hatch families ({@code List<MTEHatchOutputBus>}, {@code List<MTEHatchOutput>}, ...), so one
 * object cannot be in two of them unless it extends both - impossible in Java. The ports of
 * {@link MTEHatchProjectEBase#pe$ports()} are real {@code MTEHatch*} instances owned by the main tile: the host reads
 * them through the very same {@code instanceof} checks, so no cast in GT can ever see a foreign type. Which list a port
 * goes into is decided by its {@link HatchRole.Target} - the role table, not this class.</p>
 */
public final class HatchRoles {

    private HatchRoles() {}

    /**
     * Whether one role belongs to {@code element}'s GT family, i.e. whether occupying a slot of that element is what the
     * row's {@link HatchRole.Target} asks for. A private target ({@code element() == null}) never does: those hosts collect
     * their hatches with adders of their own and no {@link HatchElement} exists for the family at all.
     */
    public static boolean pe$roleInFamily(HatchRole role, HatchElement element) {
        return role != null && element != null
            && role.implemented()
            && role.target()
                .standard()
            && role.target()
                .element() == element;
    }

    /**
     * Whether <b>any</b> role of {@code element}'s family is in the set {@code isRegistered} answers {@code true} for.
     *
     * <p>This is the question a collector of that family has to ask, and the reason a collector cannot ask it by role name:
     * the families are the role table's own rows, and a name written into an injected method silently stops covering the
     * rows added after it. Role 65 ({@code MANUAL_FLUID_INPUT}) is exactly such a row - its target is
     * {@code Target.INPUT_HATCH}, so GT's {@code InputHatch} element is the slot it is supposed to occupy, and while the
     * collector named only the water row the fluid row could never hold it: {@code addInputHatchToMachineList}'s stock body
     * refuses this block ({@code instanceof MTEHatchInput} is false for an {@code MTEHatchOutputBus}), and the port only
     * reached {@code mInputHatches} when some <em>other</em> element happened to claim the position first and
     * {@link #pe$attach} ran. On a host that offers {@code InputHatch} before those elements - the large chemical reactor
     * does, {@code atLeast(InputHatch, OutputHatch, InputBus, ...)} - that left the fluid row unregistered and the recipe
     * check saw the items with an empty fluid list.</p>
     *
     * <p>Takes the membership test as a parameter so the family question is answerable (and unit-testable) without a block,
     * a world or GregTech's runtime: the injected collectors pass {@code hatch::pe$isRegistered}.</p>
     */
    public static boolean pe$anyRoleInFamily(java.util.function.Predicate<HatchRole> isRegistered, HatchElement element) {
        if (isRegistered == null || element == null) return false;
        for (HatchRole role : HatchRole.values()) {
            if (pe$roleInFamily(role, element) && isRegistered.test(role)) return true;
        }
        return false;
    }

    /**
     * The classes GT's structure check has to accept for this {@link HatchElement}, derived from the role table: a role
     * contributes its block class only once it is actually implemented and only to the element of its own
     * {@link HatchRole.Target}. Empty for every element this build does not fill, which is what keeps the injected
     * {@code mteClasses} a no-op for all other hatch families (and therefore for every other mod's blocks).
     */
    public static List<Class<? extends IMetaTileEntity>> pe$whitelistFor(HatchElement element) {
        try {
            return pe$whitelistForUnchecked(element);
        } catch (Throwable t) {
            // Empty is the safe answer: the structure check then knows no family of this mod, exactly as if the role table
            // had no implemented row, so no slot of ours is accepted and no stock answer changes. Nothing is rethrown -
            // see PEDiagnostics for why an escaping throwable must not reach the host.
            PEDiagnostics.note("HatchRoles.pe$whitelistFor", t);
            return Collections.emptyList();
        }
    }

    private static List<Class<? extends IMetaTileEntity>> pe$whitelistForUnchecked(HatchElement element) {
        // The global master switch off means the whole hatch system is off, the structure check included: accepting
        // the slot while pe$attach refuses to fill it would form a machine with an empty, non-functional hatch.
        if (!GTHatchConfig.enabled()) return Collections.emptyList();
        if (element == null) return Collections.emptyList();
        for (HatchRole role : HatchRole.values()) {
            // A private table (target without a HatchElement) is never whitelisted here: its host does not use GT's
            // structure element at all, it collects its own hatches through pe$registerPortUnchecked below.
            if (!role.implemented() || !role.target()
                .standard()) continue;
            if (role.target()
                .element() == element) {
                // The shared base: GT's check is clazz.isInstance(mte), so one entry covers every block of this mod.
                // Resolving this literal is the only place this mod asks the JVM for that class; it is the load point the
                // guard above is wrapped around, and a begin without an end in the log names it without a stack frame.
                return Collections.<Class<? extends IMetaTileEntity>>singletonList(MTEHatchProjectEBase.class);
            }
        }
        return Collections.emptyList();
    }

    /** True only for a tile of this mod; the mixins use it as their whole guard. */
    public static boolean pe$isProjectEHatch(IGregTechTileEntity tile) {
        if (tile == null) return false;
        final IMetaTileEntity mte = tile.getMetaTileEntity();
        return mte instanceof MTEHatchProjectEBase;
    }

    /** The global master switch being off makes the block an ordinary machine block, hatch slot or not. */
    public static boolean pe$suppressed(IGregTechTileEntity tile) {
        return pe$isProjectEHatch(tile) && !GTHatchConfig.enabled();
    }

    /**
     * Whether the block's TecTech <b>data input</b> row may claim the {@code InputData} slot of a machine: role 16 (the
     * cloud client) <b>or</b> role 18 (the debug data hatch) registered, <b>and</b> the server role not registered on the
     * same block. This is the one gate of that slot: {@code PeGtTTHatchRoleMixin.pe$collectDataInput} asks it before it
     * answers a structure check, and {@link #pe$registerPortUnchecked}'s {@code PRIVATE_CLOUD} case asks it again before
     * the list write, so the slot decision and the write cannot disagree.
     *
     * <p><b>Why the pair is exclusive.</b> The quantum computer offers {@code HatchElement.InputData}
     * ({@code MTEQuantumComputer.java:109}) <b>before</b> its wireless output element (:111), and a structure element
     * answers a hatch position with the first adder that accepts it ({@code HatchElementBuilder.build}, the same order
     * rule the bulk catalyst row states). A block that had both cloud roles switched on would therefore be collected as
     * a client hatch and would never reach {@code addWirelessDataOutputToMachineList}, i.e. the upload of the server
     * role - shipped in wave 8 and working since - would silently stop. The server role keeps the slot when both are
     * registered, which is also what an "enable every implemented role" pass leaves behind: the upload keeps working and
     * the download needs its own block. The question is asked here, once, because the slot decision
     * ({@code PeGtTTHatchRoleMixin}) and the list write ({@link #pe$registerPortUnchecked}, case {@code PRIVATE_CLOUD})
     * have to answer the same thing.
     */
    public static boolean pe$cloudClientSlot(MTEHatchProjectEBase hatch) {
        if (hatch == null) return false;
        if (!hatch.pe$isRegistered(HatchRole.CLOUD_CLIENT) && !hatch.pe$isRegistered(HatchRole.DEBUG_DATA_HATCH)) {
            return false;
        }
        return !hatch.pe$isRegistered(HatchRole.CLOUD_SERVER);
    }

    /**
     * Whether the block carries at least one role of a family GregTech's <b>generic</b> hatch collector serves, i.e. one
     * whose {@link HatchRole.Target} is {@link HatchRole.Target#standard()}.
     *
     * <p>The IN and the OUT families are asked in one question on purpose: {@code MTEMultiBlockBase.addToMachineList}
     * (:1938-1981) dispatches on {@code InputBus} / {@code InputHatch} / {@code OutputHatch} / {@code OutputBus} /
     * {@code Maintenance} / {@code Muffler} - the six standard targets and nothing else - so "one of those six is
     * registered" is the exact question a take-over of that collector has to ask before it may answer for the slot.
     * {@code PeGtTTHatchRoleMixin} asks it of TecTech's overrides of the same collector; a {@code false} there leaves the
     * stock body untouched, which is what keeps an unregistered block refused and every other tile unchanged.</p>
     */
    public static boolean pe$hasGenericRole(IGregTechTileEntity tile) {
        try {
            if (!pe$isProjectEHatch(tile)) return false;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) tile.getMetaTileEntity();
            for (HatchRole role : HatchRole.values()) {
                if (role.target()
                    .standard() && hatch.pe$isRegistered(role)) return true;
            }
            return false;
        } catch (Throwable t) {
            // False is the safe answer: the injected collector then leaves the slot to the stock body, exactly as if this
            // mod were not installed (see PEDiagnostics).
            PEDiagnostics.note("HatchRoles.pe$hasGenericRole", t);
            return false;
        }
    }

    /**
     * Puts the hatch - and every registered port it owns - into the matching GT collections, once each.
     *
     * <p>The block itself is textured whenever anything was registered, whatever those roles are: its casing comes from
     * the position it occupies in the structure, not from the role set. Every port carries its own casing.</p>
     *
     * @return whether the tile counts as a hatch at all: {@code false} means nothing was registered, i.e. the host has
     *         to treat this position as an empty hatch slot. The injected collector forwards exactly that answer.
     */
    public static boolean pe$attach(MTEMultiBlockBase machine, IGregTechTileEntity tile, int casing) {
        try {
            return pe$attachUnchecked(machine, tile, casing);
        } catch (Throwable t) {
            // False is the safe answer: the injected collector reports "not a hatch", so the host treats the position as
            // an empty slot and the structure check keeps its stock meaning for every other block. Nothing is rethrown.
            PEDiagnostics.note("HatchRoles.pe$attach", t);
            return false;
        }
    }

    private static boolean pe$attachUnchecked(MTEMultiBlockBase machine, IGregTechTileEntity tile, int casing) {
        if (machine == null || !pe$isProjectEHatch(tile) || pe$suppressed(tile)) return false;
        final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) tile.getMetaTileEntity();
        // A structure check is the first moment both mods are certainly up, so the interface terminal registration gets a
        // second chance here (it is idempotent, see MTEHatchProjectEBase#pe$registerInterfaceTerminal).
        MTEHatchProjectEBase.pe$registerInterfaceTerminal();

        boolean registered = false;
        // Role 19 owns no GT list of its own, and it can only ever be attached through a slot: the one its row names is
        // the host's output bus, so a block that carries the row takes that slot as the real output bus it already is.
        // Taking it keeps two things honest at once - the host's own output-bus count (a slot filled by a hatch no list
        // ever sees would make the machine report a missing bus) and the structure check, which accepts the position
        // because this method answered true. Whether the bus then accepts an item is still role 4's answer alone
        // (MTEHatchProjectEBase#storePartial), so a block with only role 19 on is a bus that stores nothing.
        boolean outputModule = false;
        for (HatchRole role : HatchRole.values()) {
            if (role.target() == HatchRole.Target.OUTPUT_BUS && hatch.pe$isRegistered(role)) {
                outputModule = true;
                break;
            }
        }
        if (outputModule) {
            if (machine instanceof tectech.thing.metaTileEntity.multi.MTEEyeOfHarmony
                || machine instanceof tectech.thing.metaTileEntity.multi.godforge.MTEForgeOfGods) {
                final MTEHatchCelestialOutputPort output = hatch.pe$celestialOutputPort();
                if (!machine.mOutputBusses.contains(output)) machine.mOutputBusses.add(output);
            } else if (!machine.mOutputBusses.contains(hatch)) machine.mOutputBusses.add(hatch);
            registered = true;
        }
        // Role 19 itself: "this block is part of this machine", read back by the ProcessingLogic injection
        // (PeBigParallel.hostOf). The attach is the only event that runs on every structure check, so it is also the
        // only place a table rebuilt with the machine can live. A block that keeps the row registered but switched off
        // is still recorded here and simply answers nothing, which is why the role test sits in hostOf and not here.
        // All modules share the structure registry, including those without a dedicated GT hatch family.
        PeBigParallel.remember(machine, hatch);
        // A controller's structure check is the earliest moment its module list can be read, and it does not depend on
        // the parent tick hook having run: registering here means a module that asks for its parent on its very next
        // recipe check already finds it (see PeCelestialModules.pe$registerController).
        PeCelestialModules.pe$registerController(machine);
        // The one place this mod learns which machine a block belongs to, recorded weakly on the block itself: it is what
        // the role panel reads to find the controller whose submodules it lists (MTEHatchProjectEBase#pe$host). The
        // inheritance gate never reads it - that one resolves the controller of the module being served, not the machine
        // this block sits in.
        hatch.pe$setHost(machine);

        for (Map.Entry<HatchRole, MetaTileEntity> entry : hatch.pe$ports()
            .entrySet()) {
            if (!hatch.pe$isRegistered(entry.getKey())) continue;
            final MetaTileEntity port = entry.getValue();
            if (!(port instanceof MTEHatch)) {
                if (GTHatchConfig.debug()) {
                    PELogger.logWarn("ProjectE hatch port " + port + " is not a MTEHatch, ignored");
                }
                continue;
            }
            try {
                ((MTEHatch) port).updateTexture(casing);
                ((MTEHatch) port).updateCraftingIcon(machine.getMachineCraftingIcon());
            } catch (Throwable t) {
                // Cosmetic pair only: a casing page or an icon that this port cannot wear must not cost the machine every
                // port of this block. The two calls sit outside pe$registerPort's guard, so without this catch one
                // failing port aborts the whole attach - and an aborted attach answers "not a hatch", which makes the
                // host fall through to the next element of its short-circuit OR and take the block on the wrong slot
                // with the remaining rows unregistered. Registering an untextured port is the failure mode this mod wants.
                PEDiagnostics.note("HatchRoles.pe$attach.portTexture", t);
            }
            pe$registerPort(machine, hatch, entry.getKey(), port, casing);
            registered = true;
        }

        // The block's own casing belongs to the position, not to the role set: every position the structure accepts
        // wears the casing of that structure, and each port above wears its own. A block with no role registered is
        // not a hatch slot at all, so it gets no casing either. The repetition costs nothing - MTEHatch.updateTexture
        // returns at once when the page/index pair is unchanged (GT MTEHatch.java:103-108).
        if (registered) {
            hatch.updateTexture(casing);
            hatch.updateCraftingIcon(machine.getMachineCraftingIcon());
            // 登记"这台宿主身上挂着超级仓室"，供各宿主的结构检查去问 PeStructureWaiver.pe$waived；首次登记还会让
            // 控制器在下一 tick 重查一次结构（checkMachine 的"遍历方块"与"比对要求"是交错的，首次成形可能第一轮
            // 不满足、第二轮才满足，见 PeStructureWaiver 类注释）。
            // 放在 registered 之后是有意的：本方法在上面还在算角色，一个角色都没注册的方块根本不是舱位（既没占宿主
            // 自己的仓室列表，也没拿到 casing），那种方块不该触发豁免——否则一座只是"摆了个方块"的结构就能把宿主的
            // 仓室数量要求摘掉。也不必在这里再判类型：MTEHatchProjectEBase 的全部子类恰好就是三个超级仓室
            // （MTEHatchDarkMatterSuper / MTEHatchRedMatterUltimate / MTEHatchPanGalactic），没有二次继承。
            PeStructureWaiver.pe$noteAttach(machine);
        }

        if (GTHatchConfig.debug() && registered) {
            PELogger.logInfo(
                "Attached " + hatch.getMetaName() + " and " + hatch.pe$ports()
                    .size() + " port(s) to a multiblock");
        }
        if (GTHatchConfig.outputDebug()) pe$debugOutput(hatch, machine, tile, registered);
        return registered;
    }

    /**
     * One line per attach, answering the three questions an "item output space" report mixes up: is the ME output bit
     * registered at all ({@code registeredMask}/{@code outputBusRole}), did this block really land in the machine's
     * {@code mOutputBusses} ({@code addedToOutputBusses}, i.e. is GregTech ever going to ask it for output), and is its
     * node on a grid right now ({@code usesNetwork}/{@code active} - the wireless accessor path).
     *
     * <p>Guarded as a whole: an attach that a diagnostic broke would report "not a hatch" and void the structure check,
     * so a failing format simply prints nothing.</p>
     */
    private static void pe$debugOutput(MTEHatchProjectEBase hatch, MTEMultiBlockBase machine, IGregTechTileEntity tile,
        boolean registered) {
        if (!GTHatchConfig.diagForensic()) return;
        try {
            PELogger.logInfo(
                "[PEOut] attach: block=(" + tile.getXCoord() + "," + tile.getYCoord() + "," + tile.getZCoord()
                    + ") registeredMask=" + HatchRole.pe$hex(hatch.pe$registeredRoles()) + " activeMask="
                    + HatchRole.pe$hex(hatch.pe$activeRoles()) + " outputBusRole="
                    + hatch.pe$isRegistered(HatchRole.ME_OUTPUT_BUS) + " addedToOutputBusses="
                    + machine.mOutputBusses.contains(hatch) + " usesNetwork=" + hatch.pe$usesNetwork() + " active="
                    + hatch.isActive() + " registered=" + registered
                    + " itemPortInBus=" + pe$portIn(machine.mInputBusses, hatch, HatchRole.MANUAL_INPUT_4X4)
                    + " fluidPortInHatches=" + pe$portIn(machine.mInputHatches, hatch, HatchRole.MANUAL_FLUID_INPUT)
                    + " itemFunctional=" + pe$portFunctional(hatch, HatchRole.MANUAL_INPUT_4X4)
                    + " fluidFunctional=" + pe$portFunctional(hatch, HatchRole.MANUAL_FLUID_INPUT));
        } catch (Throwable ignored) {
            // A diagnostic must not be able to change what the structure check is told.
        }
    }

    /** Diagnostic half of {@link #pe$debugOutput}: is this role's port already in the list GregTech's recipe check walks. */
    private static boolean pe$portIn(List<? extends MetaTileEntity> list, MTEHatchProjectEBase hatch, HatchRole role) {
        final MetaTileEntity port = hatch.pe$ports()
            .get(role);
        return port != null && list.contains(port);
    }

    /** Diagnostic half of {@link #pe$debugOutput}: does the port answer content at all (a switched-off row answers none). */
    private static boolean pe$portFunctional(MTEHatchProjectEBase hatch, HatchRole role) {
        final MetaTileEntity port = hatch.pe$ports()
            .get(role);
        return port instanceof HatchPort && ((HatchPort) port).functional();
    }

    /**
     * Re-adds the <b>input</b> ports of a registered role to the host's lists, on the block's own slow clock.
     *
     * <p><b>Why a second registration path exists at all.</b> {@link #pe$attach} is the only writer of
     * {@code mInputBusses} / {@code mInputHatches} this mod has, and it runs on a <b>structure check</b> and nowhere else.
     * A role switched on after the host formed does ask for one ({@code MTEHatchProjectEBase#pe$causeHostUpdate} ->
     * {@code GregTechAPI.causeMachineUpdate}), but that request travels by coordinate through GregTech's own queue
     * ({@code RunnableMachineUpdate.run()} -> {@code onMachineBlockUpdate}), so it is a <em>request</em>: a host that is
     * mid-recipe, a queue that was drained for another reason, or a second switch inside the same second can each leave the
     * port outside the list while the panel says "on". The failure is silent and it is exactly the reported symptom - the
     * items sit in the block's grid, {@code ProcessingLogic.inputItems} does not contain them, and the machine says
     * 「未找到可用合成表」.</p>
     *
     * <p><b>Only the two input families, and only on a formed host.</b> The recipe check reads {@code mInputBusses}
     * ({@code getStoredInputsForColor}) and {@code mInputHatches} ({@code getStoredFluidsForColor}) and nothing else, so
     * those are the two lists worth healing; every other family's list is read by the role's own host path, which has the
     * structure check as its natural trigger anyway. {@code mMachine} is the guard that keeps this off a controller that is
     * not a machine: writing hatch lists into a half-built controller would feed the next structure check a position it did
     * not accept.</p>
     *
     * <p><b>Why it is safe to call repeatedly.</b> Both branches of {@link #pe$registerPortUnchecked} it reaches are
     * {@code contains}-guarded, so a port already in the list is left alone; a genuine structure check clears the lists
     * first ({@code clearHatches}) and refills them itself, so this can never build a list a check would not.</p>
     */
    public static void pe$healInputPortLists(MTEMultiBlockBase machine, MTEHatchProjectEBase hatch) {
        if (machine == null || hatch == null || !machine.mMachine) return;
        for (Map.Entry<HatchRole, MetaTileEntity> entry : hatch.pe$ports()
            .entrySet()) {
            final HatchRole role = entry.getKey();
            if (!hatch.pe$isRegistered(role)) continue;
            final HatchRole.Target target = role.target();
            if (target != HatchRole.Target.INPUT_BUS && target != HatchRole.Target.INPUT_HATCH) continue;
            if (!(entry.getValue() instanceof MTEHatch)) continue;
            pe$registerPort(machine, hatch, role, entry.getValue(), 0);
        }
    }

    /** Adds the parent's registered ports through the same collectors used by a physical hatch. */
    static void share(MTEMultiBlockBase machine, MTEHatchProjectEBase hatch) {        boolean output = false;
        for (HatchRole role : HatchRole.values()) {
            if (role.target() == HatchRole.Target.OUTPUT_BUS && hatch.pe$isRegistered(role)) output = true;
        }
        if (output && !machine.mOutputBusses.contains(hatch)) machine.mOutputBusses.add(hatch);
        for (Map.Entry<HatchRole, MetaTileEntity> entry : hatch.pe$ports().entrySet()) {
            final HatchRole role = entry.getKey();
            // These controllers use GT's common inventories; private catalyst/data lists belong to other machines.
            if (!role.target().standard() && role.target() != HatchRole.Target.ENERGY
                && role.target() != HatchRole.Target.PRIVATE_WATER) continue;
            if (hatch.pe$isRegistered(role)) pe$registerPort(machine, hatch, role, entry.getValue(), 0);
        }
    }

    /**
     * The half of the {@code INPUT_BUS} case that a stock host never does: puts <b>role 2's port</b> into
     * {@code mInputBusses} for a block that occupies a real input bus slot.
     *
     * <p><b>Why the collector cannot do it by itself.</b> {@code addInputBusToMachineList} opens with
     * {@code instanceof IDualInputHatch} ({@code MTEMultiBlockBase.java:2076-2081}) and files <b>the block</b> under
     * {@code mDualInputHatches}, so it never reaches the {@code MTEHatchInputBus} branch below it (:2085-2091); role 2's
     * port is a real bus but is not the collected object. The {@code INPUT_BUS} case of
     * {@link #pe$registerPortUnchecked} is the only other place that adds it, and it runs from {@link #pe$attach} - which
     * {@code PeGtHatchRoleMixin.pe$gateInputBus} calls on an Eye of Harmony only, every other host letting the stock body
     * through. On any ordinary multiblock the port would therefore exist, hold the goods, and stay invisible to the
     * recipe check that walks {@code mInputBusses} (:1083-1093, :1112-1122) - the "no usable recipe found" symptom.</p>
     *
     * <p><b>Called after the stock answer, never instead of it.</b> {@code PeGtHatchRoleMixin.pe$collectInputBusPort}
     * runs this at {@code RETURN} and only when the collector answered {@code true}, so GregTech keeps deciding two
     * things this method must not decide: {@code supportsCraftingMEBuffer()} (:2077 - {@code false} on
     * {@code MTECircuitAssemblyLine.java:674-677} and {@code MTETreeFarm.java:182-184}, and a block refused there has to
     * get no bus either, or the slot would count as filled for a machine GT just said no to) and the texture/crafting
     * icon pair of the dual input branch (:2078-2079). Reimplementing that branch here would flip those machines from
     * "slot refused" to "slot taken".</p>
     *
     * <p><b>Idempotent.</b> A structure check clears every hatch list before re-reading the pattern ({@code clearHatches},
     * :484-496, called from {@code checkStructure} :506-510), so the repeats are free; within one pass the {@code contains}
     * test is what keeps the port from being listed twice, which matters because the same port can also arrive through
     * {@link #pe$attach}'s {@code INPUT_BUS} case (a block of this line reached through {@code addToMachineList}, or an
     * Eye of Harmony).</p>
     *
     * <p>A block whose role 2 is switched off is <b>not</b> skipped here: the port keeps its place in
     * {@code mInputBusses} so the structure stays whole, and {@code MTEHatchManualInputPort.getStackInSlot}
     * ({@code MTEHatchManualInputPort.java:221-224}) answers {@code null} through {@code functional()} until the row is
     * switched back on.</p>
     */
    public static void pe$registerManualInputBus(MTEMultiBlockBase machine, MTEHatchProjectEBase hatch, int casing) {
        try {
            // Role 1 (pattern) and role 3 (dual input ME) keep the dual-input half alone; only role 2 is an item region
            // that has to be seen as a bus (see MTEHatchProjectEBase#pe$extraInventories for why it left inventories()).
            final boolean role2 = hatch.pe$isRegistered(HatchRole.MANUAL_INPUT_4X4);
            if (!role2) return;
            // Created lazily and owned by the block afterwards (MTEHatchProjectEBase#pe$manualInputPort), i.e. the slot
            // array is allocated on the first structure check of a block that carries the row, never for the prototype.
            final MTEHatchManualInputPort port = hatch.pe$manualInputPort();
            final boolean alreadyIn = machine.mInputBusses.contains(port);
            if (alreadyIn) return;
            // Same two calls every other port of this line gets in pe$attachUnchecked; both are no-ops when unchanged
            // (GT MTEHatch.java:103-108).
            ((MTEHatch) port).updateTexture(casing);
            ((MTEHatch) port).updateCraftingIcon(machine.getMachineCraftingIcon());
            machine.mInputBusses.add(port);
        } catch (Throwable t) {
            // Same rule as pe$registerPort: the port stays out of the list, the structure check stands, nothing rethrown.
            PEDiagnostics.note("HatchRoles.pe$registerManualInputBus", t);
        }
    }

    private static void pe$registerPort(MTEMultiBlockBase machine, MTEHatchProjectEBase hatch, HatchRole role,
        MetaTileEntity port, int casing) {
        try {
            pe$registerPortUnchecked(machine, hatch, role, port, casing);
        } catch (Throwable t) {
            // That one port simply stays out of GT's typed list while the rest of the attach stands: a machine with fewer
            // ports is a working machine, an exception on the structure check is a dead server tick (see PEDiagnostics).
            PEDiagnostics.note("HatchRoles.pe$registerPort", t);
        }
    }

    private static void pe$registerPortUnchecked(MTEMultiBlockBase machine, MTEHatchProjectEBase hatch, HatchRole role,
        MetaTileEntity port, int casing) {
        switch (role.target()) {
            case ENERGY:
                if (machine instanceof tectech.thing.metaTileEntity.multi.MTEEyeOfHarmony) break;
                if (port instanceof gregtech.api.metatileentity.implementations.MTEHatchEnergy
                    && !machine.mEnergyHatches.contains(port)) {
                    machine.mEnergyHatches.add((gregtech.api.metatileentity.implementations.MTEHatchEnergy) port);
                }
                break;
            case OUTPUT_BUS:
                if (port instanceof MTEHatchOutputBus && !machine.mOutputBusses.contains(port)) {
                    machine.mOutputBusses.add((MTEHatchOutputBus) port);
                }
                break;
            case OUTPUT_HATCH:
                // GT's own collector for this family is addOutputHatchToMachineList (:2124-2134), which the GT mixin
                // answers for a tile of this mod; the type check below is the same instanceof GT itself uses there.
                //
                // A distillation tower is the one family where that flat list is the wrong destination: it keeps its
                // fluid output per layer and reads nothing else (see PeLayeredOutputHatchAdder for the line numbers of
                // all four hosts), so a port put here would sit in a list nobody asks - the structure forms, the machine
                // runs and the output is dropped. A host of that family announces itself through that interface, and the
                // write then goes through its own addLayerOutputHatch with a tile view of the port: the host's own
                // instanceof, its own casing call and its own mHeight counter decide the layer, and this class still
                // writes no field of any host.
                {
                    final boolean layered = machine instanceof PeLayeredOutputHatchAdder;
                    boolean written = false;
                    if (port instanceof MTEHatchOutput) {
                        if (layered) {
                            final IGregTechTileEntity view = hatch.pe$portTileView(role);
                            if (view != null) {
                                written = ((PeLayeredOutputHatchAdder) machine).pe$addLayeredOutputHatch(view, casing);
                            }
                        } else if (!machine.mOutputHatches.contains(port)) {
                            written = machine.mOutputHatches.add((MTEHatchOutput) port);
                        }
                    }
                    // The list write is the whole of chain 1 for this role: dumpFluid (:1532-1555) walks mOutputHatches,
                    // and every tower host walks its layer lists instead, so "in the list the host actually reads" is
                    // exactly what this line has to show.
                    if (GTHatchConfig.outputDebug()) {
                        pe$debugPort(
                            "fluidHatch",
                            machine,
                            hatch,
                            (layered ? "layered=true layerWrite=" + written
                                : "inOutputHatches=" + machine.mOutputHatches.contains(port) + " outputHatches="
                                    + machine.mOutputHatches.size()),
                            "[PEOut] fluidHatch list: ");
                    }
                }
                break;
            case INPUT_BUS:
                // A dual input family is collected by the block itself, never by a port: GT tests the base tile's MTE for
                // IDualInputHatch and puts that object into mDualInputHatches (MTEMultiBlockBase.java:2076-2081), and
                // this tile is what implements it. Registering the port as well would let the machine walk the same
                // patterns twice.
                //
                // Role 2 is the one exception, and it is the whole point of the row: its port carries no patterns at
                // all, so it is registered as what it already is - an MTEHatchInputBus in mInputBusses (:466 below) -
                // while this block keeps its own dual-input registration next to it for role 1's pattern slots
                // (:473 below). Both are needed, and GT consults the two lists in two separate passes one after the
                // other rather than in one: the dual walk over mDualInputHatches runs first and returns on the first
                // recipe it finds (MTEMultiBlockBase.java:1040-1068, the return at :1060), and the walk over
                // mInputBusses runs only after that pass came up empty (:1083-1120). A block that both passes can see
                // is therefore never counted twice - the pass holding the matching recipe ends the search.
                //
                // What that buys, without this mod testing any switch: with input separation off GT merges every bus
                // through getStoredInputsForColor (:1110, which walks mInputBusses at :1778-1798), so material spread
                // over two of these blocks and an ordinary bus meets in one recipe; with it on GT walks mInputBusses
                // one by one itself (:1090-1107), which is exactly the "per hatch unless separation is enabled"
                // behaviour the requirement asks for.
                if (role == HatchRole.MANUAL_INPUT_4X4 && port instanceof MTEHatchManualInputPort) {
                    if (!machine.mInputBusses.contains(port)) machine.mInputBusses.add((MTEHatchManualInputPort) port);
                    // An Eye of Harmony is the one host that must not receive this block as a dual input hatch at all:
                    // its structure check refuses to form while mDualInputHatches is non-empty
                    // (MTEEyeOfHarmony.java:874-877), which is why the branch here has always given it the bus and
                    // nothing else. This change keeps that exactly as it was.
                    if (machine instanceof tectech.thing.metaTileEntity.multi.MTEEyeOfHarmony) break;
                }
                if (!machine.mDualInputHatches.contains(hatch)) machine.mDualInputHatches.add(hatch);
                break;
            case INPUT_HATCH:
                if (port instanceof MTEHatchInput && !machine.mInputHatches.contains(port)) {
                    machine.mInputHatches.add((MTEHatchInput) port);
                }
                break;
            case MUFFLER:
                // Same shape as the output hatch above, and the one place where the collector matters: the muffler
                // element's adder is addMufflerToMachineList (HatchElement.java:29) and the structure element of that
                // family calls exactly that (HatchElementBuilder.java:409-413, the element's check is the adder call).
                // The block is not a MTEHatchMuffler, the port is - so the mixin answers the collector for this block and
                // the port lands here.
                if (port instanceof MTEHatchMuffler && machine.mMufflerHatches.isEmpty()) {
                    machine.mMufflerHatches.add((MTEHatchMuffler) port);
                }
                // The same evidence for the muffler: polluteEnvironment (:782-829) and getAveragePollutionPercentage
                // (:837-850) read mMufflerHatches and nothing else, so the port being in it is what makes the reduction
                // reachable at all.
                if (GTHatchConfig.outputDebug()) {
                    pe$debugPort(
                        "muffler",
                        machine,
                        hatch,
                        "inMufflerHatches=" + machine.mMufflerHatches.contains(port) + " mufflerHatches="
                            + machine.mMufflerHatches.size(),
                        "[PEMuffler] list: ");
                }
                break;
            case MAINTENANCE:
                // <b>Singleton families: take the slot only when the host has none.</b> A maintenance hatch is required
                // by count in a lot of hosts and several demand <em>exactly one</em> - the large chemical reactor is
                // {@code mMaintenanceHatches.size() == 1} (MTELargeChemicalReactor.java:186), so a machine that already
                // carries its own hatch and then receives this block's port stops being a valid structure altogether:
                // {@code checkMachine} answers false, the controller sits with
                // {@code shutDownReason = structure_incomplete}, and no recipe check ever runs - the machine reports
                // "no usable recipe found" while every material sits in the hatches. Evidence: 2026-11-27, a dark
                // matter block with roles 2 and 8 both active at (-147,66,1335), controller at (-149,65,1335) whose
                // NBT held {@code shutDownReason}{@code {key: structure_incomplete}} with the circuit correctly in
                // {@code IntSlot: 1}. "List is empty" is also strictly stronger than a {@code contains} test: a host
                // with its own hatch never needs this row, and a host without one still gets it (the row's whole
                // point). A role that loses the slot keeps its registration and simply does nothing, exactly like a
                // switched-off row. Same rule for the muffler above.
                if (!(port instanceof MTEHatchMaintenance) || !machine.mMaintenanceHatches.isEmpty()) break;
                // Host side of TecTech: its machines read GT's **inherited** maintenance list, so there is no private
                // table to fill and none is invented here. Evidence: TTMultiblockBase clears mMaintenanceHatches in
                // clearHatches_EM (:1129) and its three maintenance adders append to it (:1669, :1926, :1948); its own
                // private tables are eUncertainHatches / eEnergyMulti / eDynamoMulti / eInputData / eOutputData
                // (:129-135), none of them a maintenance one. The write still goes through TecTech's own adder rather
                // than through this field, so everything that adder does besides appending (the drone down-link
                // registration at :1923-1925) applies to a TecTech machine exactly as it applies to a stock hatch.
                {
                    final IGregTechTileEntity view = machine instanceof TTMultiblockBase ? hatch.pe$portTileView(role)
                        : null;
                    if (view != null) {
                        // The adder appends unconditionally, hence the contains() test above: a second visit of the same
                        // position must not make HatchElement.Maintenance.count() (mMaintenanceHatches.size(),
                        // HatchElement.java:41) count one block twice. The call re-enters
                        // PeGtTTHatchRoleMixin.pe$collectMaintenance once - the view names the port, not this block, so
                        // that injection returns and the stock body writes the list.
                        ((TTMultiblockBase) machine).addMaintenanceToMachineList(view, casing);
                    } else {
                        machine.mMaintenanceHatches.add((MTEHatchMaintenance) port);
                    }
                }
                break;
            case PRIVATE_CATALYST:
                // The ExxonMobil chemical plant (MTEChemicalPlant.java:109) keeps its own ArrayList<MTEHatchCatalysts>
                // and the only writer of it is its own addToMachineList override (:541-551), which dispatches on
                // getMetaTileEntity(). That method is handed a tile whose MTE is the port (MTEHatchProjectEBase
                // #pe$portTileView), so GregTech++ writes its own private list and this mod never touches a field: the
                // port is a subclass of the family the machine already accepts (MTEHatchCatalystPort), and the unchecked
                // (E) cast inside addToMachineListInternal (GTPPMultiBlockBase.java:482/487/521) can therefore never fail.
                // The structure slot itself is opened by PeGtChemicalPlantMixin on the same class.
                {
                    final IGregTechTileEntity view = hatch.pe$portTileView(role);
                    if (view != null && machine instanceof MTEChemicalPlant && port instanceof MTEHatchCatalysts) {
                        ((MTEChemicalPlant) machine).addToMachineList(view, casing);
                    }
                }
                break;
            case PRIVATE_BULK_CATALYST:
                // The quantum force transformer (MTEQuantumForceTransformer.java:95) is the same shape with a different
                // adder: its bulk catalyst family is a private enum (:660-669) and addCatalystHousingToMachineList
                // (:649-658) is its only writer, testing instanceof MTEHatchBulkCatalystHousing on the tile's MTE. Same
                // route as above - the port is that family (MTEHatchBulkCatalystPort) and the view names it. The slot
                // itself is opened by PeGtQftCatalystMixin.
                {
                    final IGregTechTileEntity view = hatch.pe$portTileView(role);
                    if (view != null && machine instanceof MTEQuantumForceTransformer
                        && port instanceof MTEHatchBulkCatalystHousing) {
                        ((MTEQuantumForceTransformer) machine).addCatalystHousingToMachineList(view, casing);
                    }
                }
                break;
            case PRIVATE_DATA_ORB:
                // The large elemental replicator (MTEElementalDuplicator.java:57) is the one host whose adder is
                // **private** (addDataOrbHatch :246-263), so it cannot be handed a tile view from here: the host instead
                // implements PeDataOrbAdder through PeGtElementalDuplicatorMixin, which re-opens exactly that method with
                // an @Invoker. What that bridge calls is still GT++'s own body - its null check, its
                // instanceof MTEHatchElementalDataOrbHolder (:254) and addToMachineListInternal
                // (GTPPMultiBlockBase.java:482-555, which dedupes by identity and position at :525/:538) - so the list
                // write happens in GT++ code and this mod touches no field of it. The port is a subclass of the family
                // the host already accepts (MTEHatchDataOrbPort), so the unchecked (E) cast at :521 cannot fail.
                // The structure slot itself is opened by the same mixin's HEAD injection.
                {
                    final IGregTechTileEntity view = hatch.pe$portTileView(role);
                    if (view != null && port instanceof MTEHatchElementalDataOrbHolder
                        && machine instanceof PeDataOrbAdder) {
                        ((PeDataOrbAdder) machine).pe$addDataOrbHatch(view, casing);
                    }
                }
                break;
            case PRIVATE_DATA_ACCESS:
                // Four hosts of one family, and every one of them collects with a **public** adder that dispatches on
                // getMetaTileEntity(): the assembly line (MTEAssemblyLine.java:414-423, list :70), the drill
                // (MTEDrillerBase.java:732-741, list :691), the data bank (MTEDataBank.java:229-262, list :62) and the
                // advanced assembly line (MTEAdvAssLine.java:216-225, list :196). The port (MTEHatchDataAccessPort) is a
                // real MTEHatchDataAccess, so each stock body writes its own list and this mod never does. The slot
                // itself is opened per host by one small mixin each (PeGtAssemblyLineMixin, PeGtDrillerMixin,
                // PeGtDataBankMixin, PeGtAdvAssLineMixin).
                {
                    final IGregTechTileEntity view = hatch.pe$portTileView(role);
                    if (view != null && port instanceof MTEHatchDataAccess) {
                        // The two hosts with a public list can also be asked whether the port is already in it, and they
                        // have to be: an assembly line runs checkMachine(true) || checkMachine(false) (:399-412) over the
                        // same positions, and a second entry would cost it the "at most one data access hatch" rule
                        // (:409 / MTEAdvAssLine.java:238). The other two keep the list private, so there the adder is the
                        // only route and a duplicate is GT's own behaviour to begin with (the same adder, the same pass).
                        if (machine instanceof MTEAssemblyLine) {
                            if (!((MTEAssemblyLine) machine).mDataAccessHatches.contains(port)) {
                                ((MTEAssemblyLine) machine).addDataAccessToMachineList(view, casing);
                            }
                        } else if (machine instanceof MTEDrillerBase) {
                            if (!((MTEDrillerBase) machine).mDataAccessHatches.contains(port)) {
                                ((MTEDrillerBase) machine).addDataAccessToMachineList(view, casing);
                            }
                        } else if (machine instanceof MTEDataBank) {
                            ((MTEDataBank) machine).addDataBankHatchToMachineList(view, casing);
                        } else if (machine instanceof MTEAdvAssLine) {
                            ((MTEAdvAssLine) machine).addDataAccessToMachineList(view, casing);
                        }
                    }
                }
                break;
            case TT_UNCERTAINTY:
                // Host: TecTech's quantum computer (MTEQuantumComputer.java:73), implemented in wave 7. Its family is private to
                // TecTech - the list is TTMultiblockBase.eUncertainHatches (TTMultiblockBase.java:129), its only writer is the
                // **public** adder addUncertainToMachineList (:1895-1909, the instanceof at :1903) and the structure element of
                // the family is TecTech's own enum (HatchElement.Uncertainty :2030-2036). That adder is public and reads nothing
                // but getMetaTileEntity(), so this mod needs no accessor to fill the list: the view names the port
                // (MTEHatchUncertaintyPort, a real MTEHatchUncertainty) and TecTech writes its own field. The slot is opened by
                // PeGtUncertaintyMixin, a HEAD injection into that same adder - the element's whole decision is the adder call
                // (HatchElementBuilder.java:412 / :437), and the block is an MTEHatchOutputBus, never this family.
                //
                // The "already there?" test is not optional: the adder appends unconditionally (:1906) and the quantum computer
                // forms only while the list holds exactly one parser (MTEQuantumComputer.java:219), so a second visit of the same
                // position (its own checkMachine_EM re-checks the "cap" shape at the same depth when the machine has no slices,
                // :200-217) would cost the machine its structure. PeUncertaintyHatchList reads that protected list through the
                // mixin's @Shadow; a machine without the interface is read as "not there yet", i.e. the adder still runs.
                {
                    final IGregTechTileEntity view = hatch.pe$portTileView(role);
                    if (view != null && machine instanceof TTMultiblockBase && port instanceof MTEHatchUncertainty) {
                        final List<MTEHatchUncertainty> hatches = machine instanceof PeUncertaintyHatchList
                            ? ((PeUncertaintyHatchList) machine).pe$uncertainHatches()
                            : null;
                        if (hatches == null || !hatches.contains(port)) {
                            ((TTMultiblockBase) machine).addUncertainToMachineList(view, casing);
                            if (GTHatchConfig.debug()) {
                                PELogger.logInfo(
                                    "[PEHatch] uncertainty parser port added to " + machine.getMetaName()
                                        + " at "
                                        + view.getXCoord()
                                        + "/"
                                        + view.getYCoord()
                                        + "/"
                                        + view.getZCoord());
                            }
                        }
                    }
                }
                break;
            case PRIVATE_WATER:
                if (machine instanceof tectech.thing.metaTileEntity.multi.MTEEyeOfHarmony) break;
                // Role 14 has no private list anywhere: MTEHatchReservoir is an MTEHatchInput
                // (MTEHatchFluidGenerator.java:23), so the port belongs in GT's own mInputHatches and GT's own adder is
                // its only writer - addInputHatchToMachineList (MTEMultiBlockBase.java:2108-2122, the instanceof at
                // :2115). It is handed a tile view of the port, so the stock body writes the list, the texture and the
                // recipe map of the machine itself. That body appends unconditionally (:2119: return
                // mInputHatches.add(hatch)), which is why the list is asked first: a structure check that visits the same
                // position twice must not put one block in twice. HatchElement.InputHatch.count() is exactly that size
                // (HatchElement.java:48).
                {
                    final IGregTechTileEntity view = hatch.pe$portTileView(role);
                    if (view != null && port instanceof MTEHatchInput && !machine.mInputHatches.contains(port)) {
                        machine.addInputHatchToMachineList(view, casing);
                    }
                }
                break;
            case PRIVATE_AIR:
                // Role 15 is GT++'s own table: public ArrayList<MTEHatchAirIntake> mAirIntakes
                // (GTPPMultiBlockBase.java:105), element GTPPMultiBlockBase.HatchElement.AirIntake (:1564-1570) and the one
                // adder addAirIntakeToMachineList (:675-681) - handed a tile view of the port, so GT++ writes its own
                // field. That adder forwards to GT++'s stock addToMachineList body (:569-637), whose air intake branch
                // (:584-588) registers an air intake in mAirIntakes AND in mInputHatches: that double registration is
                // GT++'s own deliberate behaviour for a stock hatch and is kept as it is. What must never happen is a
                // second route on top of it, so this case calls that one adder and nothing else, and the machines'
                // mInputHatches is left to the same call - a block whose air role was handled here is never also passed
                // to the generic input path. GT++ de-duplicates each list by identity and by position (:512-555), so a
                // repeated visit of one position cannot add anything twice either.
                {
                    final IGregTechTileEntity view = hatch.pe$portTileView(role);
                    if (view != null && machine instanceof GTPPMultiBlockBase<?>
                        && port instanceof MTEHatchAirIntake
                        && !((GTPPMultiBlockBase<?>) machine).mAirIntakes.contains(port)) {
                        ((GTPPMultiBlockBase<?>) machine).addAirIntakeToMachineList(view, casing);
                    }
                }
                break;
            case PRIVATE_CLOUD:
                // Three rows of one family, two TecTech lists: role 17 uploads through the quantum computer's own wireless
                // adder, while roles 16 and 18 both land in TecTech's data input table - 16 as a client of its owner's
                // cloud, 18 as a source of its own. A registered role without a port never reaches this case at all
                // (MTEHatchProjectEBase#pe$ensurePorts only creates the ports of registered roles).
                if (role == HatchRole.CLOUD_CLIENT) {
                    // Role 16: TecTech's data input table. The list is protected ArrayList<MTEHatchDataInput> eInputData
                    // (TTMultiblockBase.java:134), its element is TecTech's own HatchElement.InputData (:2053-2058) and
                    // the one public writer is addDataInputToMachineList (:1954-1968, the instanceof at :1962) - the
                    // same shaped route as the wireless output below: the machine is handed a tile view of the port and
                    // writes its own list. That adder appends unconditionally (:1965) while the machines sum every entry
                    // of the list into their output (MTEQuantumComputer.java:336-341, MTENetworkSwitch.java:264-272), so
                    // the list is asked first through the @Shadow bridge (PeDataInputList) - a machine without the
                    // bridge is read as "not there yet" and the adder still runs.
                    final IGregTechTileEntity view = hatch.pe$portTileView(role);
                    if (view != null && machine instanceof TTMultiblockBase && port instanceof MTEHatchDataInput) {
                        // One cloud slot per block: the server role keeps it when both are switched on, because the
                        // quantum computer offers this element before its wireless output one (see pe$cloudClientSlot).
                        if (!pe$cloudClientSlot(hatch)) break;
                        final List<MTEHatchDataInput> inputs = machine instanceof PeDataInputList
                            ? ((PeDataInputList) machine).pe$inputData()
                            : null;
                        if (inputs == null || !inputs.contains(port)) {
                            ((TTMultiblockBase) machine).addDataInputToMachineList(view, casing);
                        }
                    }
                    break;
                }
                if (role == HatchRole.DEBUG_DATA_HATCH) {
                    // Role 18: the same table, the same adder, the same de-duplication - the difference is only what the
                    // packet means. MTEHatchDebugDataPort is a real MTEHatchDataInput, so the stock adder at
                    // TTMultiblockBase.java:1962 accepts the port tile view and writes eInputData (:134) itself; the sum
                    // the machines take from that list (MTEQuantumComputer.java:336-341) is the block's own
                    // pe$debugComputation(), written into the packet by the port (MTEHatchDebugDataPort#pe$tick).
                    final IGregTechTileEntity view = hatch.pe$portTileView(role);
                    if (view != null && machine instanceof TTMultiblockBase && port instanceof MTEHatchDataInput) {
                        // One data input slot per block, the same rule as role 16: the server role keeps it when both are
                        // switched on (see pe$cloudClientSlot).
                        if (!pe$cloudClientSlot(hatch)) break;
                        final List<MTEHatchDataInput> inputs = machine instanceof PeDataInputList
                            ? ((PeDataInputList) machine).pe$inputData()
                            : null;
                        if (inputs == null || !inputs.contains(port)) {
                            ((TTMultiblockBase) machine).addDataInputToMachineList(view, casing);
                        }
                    }
                    break;
                }
                // Role 17: TecTech's quantum computer keeps private final ArrayList<MTEHatchWirelessComputationOutput>
                // eWirelessComputationOutputs (MTEQuantumComputer.java:78) and its only writer is the public
                // addWirelessDataOutputToMachineList (:500-516), which adds to that list and to the inherited eOutputData
                // (TTMultiblockBase.java:135) in one expression (:512-513). Handed a tile view of the port, TecTech writes
                // both lists itself.
                if (role == HatchRole.CLOUD_SERVER) {
                    final IGregTechTileEntity view = hatch.pe$portTileView(role);
                    if (view != null && machine instanceof MTEQuantumComputer
                        && port instanceof MTEHatchWirelessComputationOutput) {
                        // The adder appends unconditionally, and the machine reads the size of eOutputData twice - the
                        // per-hatch share of a computation (:343) and one amp per entry (:305) - so a second entry for one
                        // block would change what the machine computes. The list is protected, so it is read through the
                        // @Shadow bridge (PeDataOutputList, same shape as PeUncertaintyHatchList); a machine without the
                        // bridge is read as "not there yet" and the adder still runs.
                        final List<MTEHatchDataOutput> outputs = machine instanceof PeDataOutputList
                            ? ((PeDataOutputList) machine).pe$outputData()
                            : null;
                        if (outputs == null || !outputs.contains(port)) {
                            ((MTEQuantumComputer) machine).addWirelessDataOutputToMachineList(view, casing);
                        }
                    }
                }
                break;
            case PRIVATE_QUANTUM_BEAM:
                // Roles 31 and 32, the quantum beam pair. Both ports are already theirs: pe$attach walks pe$ports() and
                // calls this switch once per registered role, so the port handed in here is never null
                // (MTEHatchProjectEBase#pe$attachPort put it in the map under its own role).
                //
                // There is no list to write, and that is the whole of this family's registration. The four machines that
                // collect a beamline hatch keep private fields with private adders - MTETargetChamber keeps
                // private ArrayList<MTEHatchInputBeamline> mInputBeamline (:67) behind addBeamLineInputHatch (:115-126),
                // MTELINAC both of its lists (:73-74) behind :215-236, MTESynchrotron both (:83-84) behind :551-565 and
                // MTESourceChamber its output list (:60) behind :176-184 - so a port reaches one of those lists only
                // through a per-host mixin, exactly like the TecTech and goodgenerator families above. That mixin belongs
                // to a later stage; until it exists these two rows own nothing but their ports, their parameters
                // (MTEHatchProjectEBase#pe$beamEnergy and its neighbours) and their claims in PeQuantumBeamRegistry.
                //
                // The pairing this case owns is the family of the two ports, which is the instanceof those five adders
                // test: role 31 is the output half (MTEHatchQuantumEmitterPort -> MTEHatchOutputBeamline,
                // MTEHatchOutputBeamline.java:16) and role 32 the input half (MTEHatchQuantumObserverPort ->
                // MTEHatchInputBeamline, MTEHatchInputBeamline.java:16). A port filed under the other role of the pair
                // would hand a host the wrong half of the family, so the two guards below refuse it instead of trusting
                // it - and each of them names the role it belongs to.
                if (role == HatchRole.QUANTUM_BEAM_EMITTER && !(port instanceof MTEHatchQuantumEmitterPort)) break;
                if (role == HatchRole.QUANTUM_BEAM_OBSERVER && !(port instanceof MTEHatchQuantumObserverPort)) break;
                break;
            default:
                // Nothing reaches this branch: THAUMIC_ESSENTIA is retired and unreachable by construction - no block
                // lists that row any more (see HatchRole#ESSENTIA_OUTPUT_ME) - and it is the only target left here.
                // DEBUG_DATA_HATCH used to fall through to this case; since wave 13 it carries Target#PRIVATE_CLOUD and
                // writes TecTech's data input list like role 16 (see the PRIVATE_CLOUD case and HatchRole#DEBUG_DATA_HATCH).
                // There is nothing to fill and no adder to call, so the branch stays as the do-nothing default.
                break;
        }
    }

    // ------------------------------------------------ diagnostics (GTHatchConfig#outputDebug)

    /** How often one distinct answer of this path is printed before it goes quiet; the item path uses the same rule. */
    private static final int PE_OUT_REPEATS = 3;
    /** After that, every this many-th occurrence of the same answer is printed again. */
    private static final int PE_OUT_INTERVAL = 200;
    /** Upper bound of the answer table, so a diagnostic cannot grow a map without limit on a long running server. */
    private static final int PE_OUT_MAX_KEYS = 16;
    /** One counter per distinct answer, keyed by machine, role and the list answer - never by a position. */
    private static final Map<String, int[]> PE_OUT_SEEN = new HashMap<>();

    /**
     * Prints what one port registration put into the machine's typed list: {@code [PEOut] fluidHatch list: ...} for role 5
     * and {@code [PEMuffler] list: ...} for role 7.
     *
     * <p>This is the first half of the evidence the two roles need - the second half is the port's own {@code fill} /
     * {@code reduction} line, which can only appear once the machine has read the list this call wrote. A pair of lines
     * therefore says "registered and read"; a list line without a fill line says "registered, and GregTech never asked
     * this list" (which is what a host with a per-layer fluid output list answers).</p>
     *
     * <p>Guarded as a whole: a structure check that a diagnostic broke would report the slot as empty.</p>
     */
    private static void pe$debugPort(String role, MTEMultiBlockBase machine, MTEHatchProjectEBase hatch, String state,
        String prefix) {
        try {
            final IGregTechTileEntity base = hatch.getBaseMetaTileEntity();
            final String at = base == null ? "?"
                : base.getXCoord() + "/" + base.getYCoord() + "/" + base.getZCoord();
            pe$debugRole(
                role + "|" + machine.getMetaName() + "|" + state,
                prefix + "machine=" + machine.getMetaName() + " " + state + " at=" + at);
        } catch (Throwable ignored) {
            // A diagnostic must not be able to change what the structure check is told.
        }
    }

    /** How often one answer of the collector lock is printed before it goes quiet: the first three, then every 200th. */
    private static final int PE_COLLECT_REPEATS = 3;
    private static final int PE_COLLECT_INTERVAL = 200;
    /** Upper bound of the collector answer table. The three hosts of this line have at most a handful of answers each. */
    private static final int PE_COLLECT_MAX_KEYS = 32;
    /** One counter per distinct collector answer, keyed by site, machine class, target list and the answer itself. */
    private static final Map<String, int[]> PE_COLLECT_SEEN = new HashMap<>();

    /**
     * One line per <b>new</b> collector site of this line, in the shape the three host families are judged by:
     * {@code [PEOut] collect <machineClass> role=<role> list=<list> ok=<answer> site=<site> at=<x/y/z>}.
     *
     * <p><b>What the fields answer.</b> {@code machineClass} is the host that asked (so a log can be read without
     * knowing which structure was formed), {@code role} the row of {@link HatchRole} the block was registered under,
     * {@code list} the list the port had to reach to be read at all - and {@code mOutputHatchesByLayer} versus
     * {@code mOutputHatches} is precisely the distinction that used to be invisible - {@code ok} what the injection
     * answered the host's structure check ({@code true} means the slot was taken over by this mod, {@code false} that the
     * stock body answers for it), {@code site} which injection spoke (one site may serve several hosts), and {@code at}
     * the position that produced this answer.</p>
     *
     * <p><b>Bounded.</b> A structure check visits every position of a machine again on every block change, so the line is
     * throttled per distinct answer: the first {@value #PE_COLLECT_REPEATS} times, then every
     * {@value #PE_COLLECT_INTERVAL}th. The table is capped at {@value #PE_COLLECT_MAX_KEYS} answers and has its own map -
     * sharing {@link #PE_OUT_SEEN} with the attach lines would let a busy server spend the cap on attach answers and go
     * quiet exactly where this evidence is needed.</p>
     *
     * <p>Guarded as a whole and never rethrown: a structure check that a diagnostic broke would report the slot as empty,
     * i.e. it would assert the very failure this line exists to disprove.</p>
     */
    public static void pe$debugCollect(String site, MTEMultiBlockBase machine, IGregTechTileEntity tile, HatchRole role,
        boolean ok) {
        if (!GTHatchConfig.outputDebug()) return;
        try {
            final String machineClass = machine == null ? "?" : machine.getClass()
                .getSimpleName();
            final String list;
            if (role == HatchRole.ME_OUTPUT_HATCH) {
                // The switch of the whole redesign: a tower host reads only its per-layer list.
                list = machine instanceof PeLayeredOutputHatchAdder ? "mOutputHatchesByLayer" : "mOutputHatches";
            } else if (role == HatchRole.ME_OUTPUT_BUS) {
                list = "mOutputBusses";
            } else if (role == HatchRole.MUFFLER) {
                list = "mMufflerHatches";
            } else {
                list = "?";
            }
            final String answer = site + "|" + machineClass + "|" + list + "|" + ok;
            final int seen;
            synchronized (PE_COLLECT_SEEN) {
                int[] counter = PE_COLLECT_SEEN.get(answer);
                if (counter == null) {
                    if (PE_COLLECT_SEEN.size() >= PE_COLLECT_MAX_KEYS) return;
                    counter = new int[1];
                    PE_COLLECT_SEEN.put(answer, counter);
                }
                seen = counter[0]++;
            }
            if (seen < PE_COLLECT_REPEATS || seen % PE_COLLECT_INTERVAL == 0) {
                // The position is the one that produced this answer, like the two [PEOut] lines it is read next to; the
                // throttle key deliberately does not contain it, so a long tower prints its answer, not its geometry.
                final String at = tile == null ? "?"
                    : tile.getXCoord() + "/" + tile.getYCoord() + "/" + tile.getZCoord();
                PELogger.logInfo(
                    "[PEOut] collect " + machineClass + " role=" + role.name() + " list=" + list + " ok=" + ok + " site="
                        + site + " at=" + at);
            }
        } catch (Throwable ignored) {
            // A diagnostic must not be able to change what the structure check is told.
        }
    }

    /** Prints one answer the first {@value #PE_OUT_REPEATS} times, then every {@value #PE_OUT_INTERVAL}th of them. */
    private static void pe$debugRole(String answer, String line) {
        final int seen;
        synchronized (PE_OUT_SEEN) {
            int[] counter = PE_OUT_SEEN.get(answer);
            if (counter == null) {
                if (PE_OUT_SEEN.size() >= PE_OUT_MAX_KEYS) return;
                counter = new int[1];
                PE_OUT_SEEN.put(answer, counter);
            }
            seen = counter[0]++;
        }
        if (seen < PE_OUT_REPEATS || seen % PE_OUT_INTERVAL == 0) PELogger.logInfo(line);
    }

    /**
     * Role 8's free repair, run from the HEAD of {@code MTEMultiBlockBase.checkMaintenance} (:643) by
     * {@code PeGtHatchRoleMixin}: every maintenance port of this mod in {@code mMaintenanceHatches} claims the six tool
     * flags GT is about to read (:646-659), or releases them if its role is switched off.
     *
     * <p><b>Why here and not in the port's own tick.</b> A port is not a world tile - {@link MTEHatchProjectEBase#pe$attachPort}
     * gives it a stand-in base tile and GregTech ticks the MTE of the real tile only - so {@code onPostTick} would never
     * run on it. The machine's inspection is the equivalent moment, and the only one that matters: GT clears the six
     * flags after every pass (:661-666), so claiming them here means the claim and the read are always in the same pass,
     * never one tick apart. That is what makes a machine with this role installed repair itself for free - no supply, no
     * tool, no efficiency loss - exactly like the reference block of the line (SNL's {@code CustomMaintenanceHatch}, whose
     * {@code onPostTick} :138-141 sets the same six flags).</p>
     *
     * <p><b>Why it cannot touch another mod's machine.</b> The scan only reads the machine's own
     * {@code mMaintenanceHatches} and only an {@link MTEHatchMaintenancePort} - a class only this mod instantiates - can
     * have a flag written. A machine with no hatch, or with GregTech's own hatches only, leaves after one
     * {@code isEmpty()} or a few {@code instanceof} checks, and then {@code checkMaintenance} runs exactly as it does
     * without this mod.</p>
     */
    public static void pe$claimMaintenance(MTEMultiBlockBase machine) {
        try {
            pe$claimMaintenanceUnchecked(machine);
        } catch (Throwable t) {
            // The stock inspection then runs with whatever flags are already set: a machine that needs a repair it does
            // not get is the worst case here, never a server that dies inside a tick (see PEDiagnostics).
            PEDiagnostics.note("HatchRoles.pe$claimMaintenance", t);
        }
    }

    private static void pe$claimMaintenanceUnchecked(MTEMultiBlockBase machine) {
        if (machine == null) return;
        final List<MTEHatchMaintenance> hatches = machine.mMaintenanceHatches;
        if (hatches == null || hatches.isEmpty()) return;
        for (int i = 0, size = hatches.size(); i < size; i++) {
            final MTEHatchMaintenance hatch = hatches.get(i);
            if (!(hatch instanceof MTEHatchMaintenancePort)) continue;
            final MTEHatchMaintenancePort port = (MTEHatchMaintenancePort) hatch;
            // Both directions: a role switched off must not leave the claim of an earlier pass behind.
            port.pe$claimRepair(port.functional());
        }
    }
}
