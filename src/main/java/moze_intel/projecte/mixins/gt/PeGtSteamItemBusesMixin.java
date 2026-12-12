package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.base.MTESteamMultiBase;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.MTEHatchManualInputPort;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.MTEHatchWirelessSendPort;

/**
 * <b>Makes a block of this mod visible to GT++'s steam multi-block base.</b> That base overrides the three item methods
 * GregTech asks a machine about its busses and walks <b>only the two steam lists it collects itself</b>, so a block that
 * arrived through GT's own collector is invisible to it and a machine carrying one reports having no item output space
 * at all.
 *
 * <p><b>The three overrides, and the bytecode that proves each one.</b> All three were read with
 * {@code javap -p -c} against {@code GT5-Unofficial-5.09.51.482-dev.jar} (the artifact the compile classpath resolves,
 * which ships the {@code gtPlusPlus} classes):</p>
 * <table>
 * <tr><th>method</th><th>descriptor</th><th>what its body reads</th></tr>
 * <tr><td>{@code getStoredInputsForColor}</td><td>{@code (Ljava/util/Optional;)Ljava/util/ArrayList;}</td>
 * <td>{@code getfield mSteamInputs} (constant pool #14), one {@code checkcast MTEHatchSteamBusInput}, then per hatch
 * {@code getBaseMetaTileEntity().getSizeInventory()} slots read through the base tile</td></tr>
 * <tr><td>{@code getStoredOutputs}</td><td>{@code ()Ljava/util/ArrayList;}</td>
 * <td>{@code getfield mSteamOutputs} (#20), one {@code checkcast MTEHatchSteamBusOutput}, same per-slot walk</td></tr>
 * <tr><td>{@code getItemOutputSlots}</td><td>{@code ([Lnet/minecraft/item/ItemStack;)Ljava/util/List;}</td>
 * <td>{@code getfield mSteamOutputs} (#20) through {@code GTUtility.validMTEList}, {@code checkcast MTEHatch}, then
 * {@code getSizeInventory()} slots of the hatch's base tile, each added <b>whether it is null or not</b></td></tr>
 * </table>
 *
 * <p><b>Why the two lists never hold a block of this mod.</b> {@code mSteamInputs} is declared
 * {@code ArrayList<MTEHatchSteamBusInput>} and {@code mSteamOutputs} {@code ArrayList<MTEHatchSteamBusOutput>}, and the
 * one collector that fills them - {@code MTESteamMultiBase#addToMachineList(IGregTechTileEntity,int)} - tests exactly
 * {@code instanceof MTEHatchCustomFluidBase}, {@code instanceof MTEHatchSteamBusInput},
 * {@code instanceof MTEHatchSteamBusOutput || instanceof MTEHatchVoidBus} and {@code instanceof MTEHatchInput} before
 * writing any of them. A block of this mod is an {@code MTEHatchOutputBus} that passes none of those tests, so that
 * collector answers {@code false} for it and writes nothing.</p>
 *
 * <p><b>Where such a block does land.</b> The steam machine's output slot is declared with {@code atLeast(...)} over
 * {@code SteamHatchElement.OutputBus_Steam} <b>and</b> {@code HatchElement.OutputBus} (a concrete machine:
 * {@code com.science.gtnl.common.machine.multiblock.steam.LargeSteamCrusher}'s structure builder). The first element
 * refuses the block as shown above; the second runs {@code MTEMultiBlockBase::addOutputBusToMachineList}
 * ({@code HatchElement.java:70}), which rejects only {@code MTEHatchSteamBusOutput} and writes every other
 * {@code MTEHatchOutputBus} into {@code mOutputBusses} ({@code MTEMultiBlockBase.java:2095-2106}). For a block of this
 * mod that call is intercepted by {@code PeGtHatchRoleMixin}'s gate, which answers with
 * {@code HatchRoles.pe$attach}; the list write then happens in {@code HatchRoles#share} as
 * {@code if (output && !machine.mOutputBusses.contains(hatch)) machine.mOutputBusses.add(hatch)} - <b>at most one copy,
 * guarded by {@code contains}</b>. So {@code mOutputBusses} is the list this class has to consult, and it is also the
 * only one.</p>
 *
 * <p><b>What was broken before this class.</b> {@code VoidProtectionHelper#determineParallel}
 * ({@code VoidProtectionHelper.java:171-181}) calls {@code calculateMaxItemParallels} (:282-291), which opens with
 * {@code machine.getItemOutputSlots(itemOutputs)} - a virtual call, so the steam override answers instead of GT's. That
 * override returns an empty list for every machine whose busses are all of this mod, and
 * {@code calculateMaxItemParallels} then reads every recipe output as having zero room: {@code maxParallel} becomes
 * {@code 0}, {@code isItemFull} is set, and with the player's "void excess items" on, the machine voids product instead
 * of storing it. The same empty answer reaches {@code canOutputAll} ({@code MTEMultiBlockBase.java:2564-2577}), which is
 * where the "not enough item output space" report comes from.</p>
 *
 * <p><b>What each injection appends, and what it appends for each state of the block.</b> Both the count semantics and
 * the shapes come from how the consumer reads the list: an element that is {@code null} is <b>one free slot</b>
 * ({@code VoidProtectionHelper.java:314-316}: {@code if (tBusStack == null) tSlotsFree++}), an element whose
 * {@code stackSize} is {@code 65} is unlimited room for its type (:317-327), and any other non-null element contributes
 * {@code getMaxStackSize() - stackSize} room for that one type (:328-343).</p>
 * <ul>
 * <li><b>Role 2 ({@code MANUAL_INPUT_4X4}) on, into {@code getStoredInputsForColor}.</b> The non-empty slots of the
 * block's manual input port ({@link MTEHatchManualInputPort}, {@code 121} slots on the dark matter hatch). This is the
 * region the player fills by hand, so without it a steam machine cannot find a recipe for material a player put in -
 * and with the role switched off nothing is appended, because a switched-off region must not be eaten (the player keeps
 * the option to stop the machine consuming it).</li>
 * <li><b>Role 64 ({@code WIRELESS_SEND_BUS}) on and its port built, into {@code getItemOutputSlots} /
 * {@code getStoredOutputs}.</b> The {@code 121} slots of {@link MTEHatchWirelessSendPort}
 * ({@code getSizeInventory()}), one element each, contents included. An empty slot arrives as {@code null} and is one
 * free slot to the consumer; a full one is that type's room exactly. No {@code 65} sentinel is planted: the port's
 * {@code mInventory} is a real 121-slot cache that GT fills through {@code storePartial}, so its own contents are the
 * honest answer.</li>
 * <li><b>Role 4 ({@code ME_OUTPUT_BUS}) on instead, same two methods.</b> The block's <b>own</b> {@code PE_SLOTS} ({@code 16})
 * slots, served by {@code getSizeInventory()} / {@code getStackInSlot(int)}. The role's real capacity is an unbounded
 * AE2 cache, which cannot be expressed in a slot list; what this achieves is the one fact the machine is missing -
 * "this block has room", sixteen slots of it. The 16 slots are a stable answer rather than a growing one because
 * <b>nothing in this mod writes them</b>: role 4's writes go to the AE cache ({@code pe$storePartial}), role 64's to
 * the send port, and the block's own inventory has no write path at all - the same fact recorded at
 * {@code MTEHatchProjectEBase.java:9156-9159}.</li>
 * <li><b>Neither role on.</b> Nothing is appended, from either list. Such a block really does have nowhere to put an
 * item, so "full" is the correct answer for it and GT must keep saying so.</li>
 * </ul>
 *
 * <p><b>No double counting, and why that is a property of the types rather than a promise.</b> The steam lists hold
 * {@code MTEHatchSteamBusInput} / {@code MTEHatchSteamBusOutput} elements only (declared element type <em>and</em>
 * {@code checkcast} in every read), while this mod's block is an {@code MTEHatchOutputBus} subclass - so the block cannot
 * be in either list, and the two answers this class adds can never overlap the ones the base method already gave. Within
 * one answer the block is counted once because {@code mOutputBusses} holds it at most once ({@code contains} guard in
 * {@code HatchRoles#share}, and the stock {@code mOutputBusses.add} of the same collector is cancelled by
 * {@code PeGtHatchRoleMixin}). And the port's slots are appended <b>only</b> through the block that owns them: the port
 * is not a world tile and is never a member of the machine's lists, so no second pass can reach it.</p>
 *
 * <p><b>Zero cost when there is nothing to add.</b> Every injection first scans its list with
 * {@link #pe$hasProjectEBus} and returns on the first pass when no member is a block of this mod. That scan is the whole
 * price paid by every other steam machine in the pack: a few {@code instanceof} tests over a list that is usually one or
 * two entries long. <b>No collection is built on either path</b> - the elements are appended in place to the list the
 * base method itself just allocated and is about to return, so even a machine that does carry one of these blocks
 * allocates nothing here.</p>
 *
 * <p><b>Fluid is deliberately untouched.</b> {@code MTESteamMultiBase#getStoredFluidsForColor} walks
 * {@code mInputHatches} (a plain GT list this mod's ports do join) and asks each hatch {@code getFillableStack()}; that
 * path was already repaired on the port side ({@code MTEHatchManualFluidInputPort#getFillableStack}), and the fluid
 * output count has its own mixin ({@code PeGtMultiTankFluidStoresMixin}). Wiring fluid in here would count the same
 * fluid twice.</p>
 *
 * <p><b>{@code require = 1} on all three.</b> Each descriptor is spelled out in full because the class carries two
 * similarly named methods: {@code getItemOutputSlots(ItemStack[])} - the one this class injects - and
 * {@code getVoidOutputSlots()}, which returns the same {@code List<ItemStack>} type and reads the same
 * {@code mSteamOutputs}, but only to collect {@code MTEHatchVoidBus} contents for the "void protected" item types
 * ({@code VoidProtectionHelper.java:298-305}). A block of this mod is not a void bus, so {@code getVoidOutputSlots}
 * needs nothing and gets nothing. If GregTech or GT++ ever changes one of these three shapes the mod fails at startup
 * instead of silently going back to "no output space".</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the
 * one package the single loaded config can reach ({@code mixins.ProjectE.json}); it is registered by name in
 * {@code AEMixinPlugin.getMixins()}. Same note as {@code PeGtGtppHatchMixin} (#MIXIN-01).</p>
 */
@Mixin(value = MTESteamMultiBase.class, remap = false)
public abstract class PeGtSteamItemBusesMixin {

    /**
     * <b>The one judgement all three injections share:</b> is this hatch a block of this mod, and which one. A block
     * that is not ours answers {@code null}, which is also the answer for the {@code null} element a
     * {@code validMTEList} iteration can hand out.
     */
    @Unique
    private static MTEHatchProjectEBase pe$projectEHatch(MTEHatch hatch) {
        return hatch instanceof MTEHatchProjectEBase ? (MTEHatchProjectEBase) hatch : null;
    }

    /**
     * <b>The early exit of all three injections.</b> One pass, no allocation, no virtual call into any hatch: the pack's
     * other steam machines pay for this class with these {@code instanceof} tests and nothing else.
     */
    @Unique
    private static boolean pe$hasProjectEBus(List<? extends MTEHatch> busses) {
        if (busses == null || busses.isEmpty()) return false;
        for (MTEHatch hatch : busses) {
            if (pe$projectEHatch(hatch) != null) return true;
        }
        return false;
    }

    /**
     * Appends one block's <b>output</b> slots, in the two shapes its roles produce (see the class doc): role 64's
     * 121-slot send port when that role is on and the port exists, otherwise role 4's own {@code PE_SLOTS} slots, and
     * nothing at all when neither role is on.
     */
    @Unique
    private static void pe$appendOutputSlots(List<ItemStack> sink, MTEHatchProjectEBase hatch) {
        if (hatch.pe$roleEnabled(HatchRole.WIRELESS_SEND_BUS)) {
            // Non-allocating accessor: it answers the field, it never builds the port. While the role is on the port is
            // built by pe$ensurePorts before any recipe can produce, so a null here means "not built yet", not "none".
            final MTEHatchWirelessSendPort port = hatch.pe$wirelessSendPortIfAny();
            if (port != null) {
                final int slots = port.getSizeInventory();
                for (int i = 0; i < slots; i++) {
                    sink.add(port.getStackInSlot(i));
                }
                return;
            }
        }
        // Role 4 keeps its own inventory as the answer. Nothing writes those slots (see the class doc), so they read as
        // PE_SLOTS free slots - which is exactly the room the machine has been told it does not have.
        if (!hatch.pe$roleEnabled(HatchRole.ME_OUTPUT_BUS)) return;
        final int slots = hatch.getSizeInventory();
        for (int i = 0; i < slots; i++) {
            sink.add(hatch.getStackInSlot(i));
        }
    }

    /**
     * Appends the contents of one block's <b>manual input</b> region (role 2). Empty slots are skipped - the recipe
     * matcher reads this list as material, and a zero-size or absent stack is not material - and a switched-off role
     * contributes nothing, so a player who turns the row off stops the machine eating that region.
     */
    @Unique
    private static void pe$appendManualInputs(List<ItemStack> sink, MTEHatchProjectEBase hatch) {
        if (!hatch.pe$roleEnabled(HatchRole.MANUAL_INPUT_4X4)) return;
        // Same non-allocating rule as the send port: the accessor answers the field, pe$manualInputPort() is the one that
        // would build a 121-slot inventory, and building one inside a recipe lookup is not an option.
        final MTEHatchManualInputPort manual = hatch.pe$manualInputPortIfAny();
        if (manual == null) return;
        final int slots = manual.getSizeInventory();
        for (int i = 0; i < slots; i++) {
            final ItemStack stack = manual.getStackInSlot(i);
            if (stack != null && stack.stackSize > 0) sink.add(stack);
        }
    }

    /**
     * {@code MTESteamMultiBase#getItemOutputSlots(ItemStack[])} - the method {@code VoidProtectionHelper} asks while it
     * decides how many parallels the machine may run ({@code VoidProtectionHelper.java:283}).
     */
    @Inject(
        method = "getItemOutputSlots([Lnet/minecraft/item/ItemStack;)Ljava/util/List;",
        at = @At("RETURN"),
        cancellable = true,
        require = 1)
    private void pe$steamItemOutputSlots(ItemStack[] toOutput, CallbackInfoReturnable<List<ItemStack>> cir) {
        final ArrayList<MTEHatchOutputBus> busses = ((MTEMultiBlockBase) (Object) this).mOutputBusses;
        // Every other steam machine in the pack stops here: one instanceof scan, no collection, base answer untouched.
        if (!pe$hasProjectEBus(busses)) return;
        final List<ItemStack> slots = cir.getReturnValue();
        if (slots == null) return;
        for (MTEHatchOutputBus bus : busses) {
            final MTEHatchProjectEBase hatch = pe$projectEHatch(bus);
            if (hatch != null) pe$appendOutputSlots(slots, hatch);
        }
        cir.setReturnValue(slots);
    }

    /**
     * {@code MTESteamMultiBase#getStoredInputsForColor(Optional)} - the list the steam machine matches its recipes
     * against ({@code getStoredInputs()} is this method with an empty colour).
     */
    @Inject(
        method = "getStoredInputsForColor(Ljava/util/Optional;)Ljava/util/ArrayList;",
        at = @At("RETURN"),
        cancellable = true,
        require = 1)
    private void pe$steamStoredInputs(Optional<Byte> color, CallbackInfoReturnable<ArrayList<ItemStack>> cir) {
        final ArrayList<MTEHatchInputBus> busses = ((MTEMultiBlockBase) (Object) this).mInputBusses;
        if (!pe$hasProjectEBus(busses)) return;
        final ArrayList<ItemStack> stacks = cir.getReturnValue();
        if (stacks == null) return;
        for (MTEHatchInputBus bus : busses) {
            final MTEHatchProjectEBase hatch = pe$projectEHatch(bus);
            if (hatch != null) pe$appendManualInputs(stacks, hatch);
        }
        cir.setReturnValue(stacks);
    }

    /**
     * {@code MTESteamMultiBase#getStoredOutputs()} - what this machine already has waiting in its output busses; the
     * steam base answers it from {@code mSteamOutputs} alone, so a block of this mod's cache is invisible to it.
     */
    @Inject(method = "getStoredOutputs()Ljava/util/ArrayList;", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$steamStoredOutputs(CallbackInfoReturnable<ArrayList<ItemStack>> cir) {
        final ArrayList<MTEHatchOutputBus> busses = ((MTEMultiBlockBase) (Object) this).mOutputBusses;
        if (!pe$hasProjectEBus(busses)) return;
        final ArrayList<ItemStack> stacks = cir.getReturnValue();
        if (stacks == null) return;
        for (MTEHatchOutputBus bus : busses) {
            final MTEHatchProjectEBase hatch = pe$projectEHatch(bus);
            if (hatch != null) pe$appendOutputSlots(stacks, hatch);
        }
        cir.setReturnValue(stacks);
    }
}
