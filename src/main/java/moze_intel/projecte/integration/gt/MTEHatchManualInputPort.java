package moze_intel.projecte.integration.gt;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.objects.GTDualInputPattern;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTUtility;
import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;

/**
 * Role 2 of {@link HatchRole}: the block's <b>manual input</b> - N plain item slots the player fills by hand, on the same
 * block that plays every other role of the line.
 *
 * <p><b>Why this is a plain {@code MTEHatchInputBus} in {@code mInputBusses}.</b> The host block implements
 * {@link gregtech.common.tileentities.machines.IDualInputHatch}, so {@code MTEMultiBlockBase.addInputBusToMachineList}
 * (:2076-2081) puts <em>the block</em> into {@code mDualInputHatches} - that registration is role 1's and stays there.
 * This port carries no patterns at all, and as a member of the block's {@code inventories()} it was an
 * <b>independent</b> {@code IDualInputInventory}: {@code doCheckRecipe} tries a recipe against each member
 * <em>alone</em> (:1040-1068), so material split over two of these blocks and one ordinary input bus never met in one
 * recipe. It is therefore registered where GT's merged branch can see it - a real bus in {@code mInputBusses}
 * ({@code HatchRoles.pe$registerPortUnchecked}, case {@code INPUT_BUS}) - and {@code getStoredInputsForColor}
 * (:1112-1122) merges it with every other bus. Input separation is not this mod's decision: with it on, GT walks
 * {@code mInputBusses} one hatch at a time itself (:1083-1108).</p>
 *
 * <p><b>{@link #getStackInSlot} answers the role switch.</b> Both of GT's bus readers take the stacks straight off the
 * bus (through the base tile in the merged branch, directly on the port in the separation branch) and neither asks
 * {@link #functional()}, so a row the player has switched off would keep feeding the machine out of slots it also
 * cannot open: {@code PEGTHatchGuiHandler.pe$mayOpen} refuses role 2's page while the role is off. The live
 * {@code ItemStack} objects are what GregTech consumes in place, so "no stack" is the only answer that stops both
 * readers and loses nothing - the array itself is untouched and comes back the moment the row is switched on.</p>
 *
 * <p><b>The region.</b> The inventory is one array of exactly {@link #pe$slotCount()} entries and the manual region is
 * <b>the whole of it</b>: {@link #pe$regionStart()} is 0 and {@link #pe$regionSize()} is the slot count, addressed as an
 * absolute index like the pattern port's regions ({@code MTEHatchPatternInputPort.pe$regionStart(int)} :327-337). The
 * formula is written down rather than assumed, so a later wave can put another region in front of it without touching a
 * single reader.</p>
 *
 * <p><b>Live references, and why that is the whole point.</b> {@link #getItemInputs()} hands out the very
 * {@code ItemStack} objects of {@code mInventory}, never copies. GregTech keeps that array
 * ({@code ProcessingLogic.setInputItems} :108-111) and lowers {@code stackSize} <b>in place</b> while it consumes
 * ({@code GTRecipe.consumeInput} :520-541, {@code providedItem.stackSize -= remainingCost}, reached from
 * {@code ParallelHelper.determineParallel} :492) - which is exactly what makes the player's stack disappear. A copy
 * would match the recipe and then consume nothing, i.e. a machine that runs for ever on one stack; that is the failure
 * mode this class must not have.</p>
 *
 * <p><b>No tick of its own.</b> The slots change when the player loads them, when GregTech consumes them, and when the
 * block pulls the neighbouring containers into them - and that last one is a <em>host</em> rhythm, not this port's
 * ({@code MTEHatchProjectEBase#pe$tickManualSuction}): a port is never a world tile, so GregTech never ticks it (#GT-11)
 * and a {@code onPostTick} here would simply never run.</p>
 *
 * <p><b>What it does not do.</b> No fluid ({@link #pe$supportsFluids()} answers {@code false}: this role is the manual
 * solid input, the fluids belong to {@link MTEHatchStockingInputPort}). No caching flag: {@link #shouldBeCached()} is
 * {@code false} because this inventory is player mutable, and a recipe set cached against it would survive the stack being
 * taken out (see
 * {@link MTEHatchStockingInputPort}'s class doc for the same argument spelled out).</p>
 *
 * <p><b>Persistence is the host's.</b> A port is not a world tile, so no vanilla or GT NBT path ever saves its
 * {@code mInventory} (the same fact {@code MTEHatchMaintenancePort}'s class doc records). The host therefore writes the
 * region into its own compound ({@link MTEHatchProjectEBase#NBT_MANUAL_INPUT}) through {@link #pe$writeToNBT} - the
 * player's material must survive a chunk unload, and nothing else would do it.</p>
 */
public class MTEHatchManualInputPort extends MTEHatchInputBus implements HatchPort, IDualInputInventoryWithPattern {

    /** Non-empty slots of the region, one compound each: {@code slot} plus {@code item}. Empty slots are not written. */
    public static final String NBT_SLOTS = "slots";
    public static final String NBT_SLOT = "slot";
    public static final String NBT_ITEM = "item";
    /** Width at save time. On load, each real slot is restored by its absolute index. */
    public static final String NBT_SLOT_COUNT = "slotCount";

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;
    private final int pe$slotCount;
    /** Set by a hand insert, polled and cleared by {@link #pe$justUpdated()} (GT polls it at MTEMultiBlockBase:700-703). */
    private boolean pe$justHadNewItems;

    public MTEHatchManualInputPort(MTEHatchProjectEBase host, int slotCount, int aTier, String[] aDescription) {
        // The most complete constructor of the parent, MTEHatchInputBus.java:85-87: the inventory is exactly the manual
        // region, which is why the slot count is passed instead of the tier formula getSlots(tier).
        super("pe.manual_input." + slotCount, aTier, slotCount, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$slotCount = slotCount;
        // Sorting an input bus compacts its stacks into the first slots (MTEHatchInputBus.java:179-210), which would move
        // the player's material out of the absolute region every reader below addresses.
        this.disableSort = true;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.MANUAL_INPUT_4X4;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.MANUAL_INPUT_4X4);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchManualInputPort(pe$host, pe$slotCount, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the region

    /** First absolute slot of the manual region; always 0, spelled out so the formula reads as one piece. */
    public int pe$regionStart() {
        return 0;
    }

    /** Size of the manual region, i.e. how many stacks the player can load. */
    public int pe$regionSize() {
        return pe$slotCount;
    }

    public final int pe$slotCount() {
        return pe$slotCount;
    }

    /**
     * No circuit slot inside the region: the parent points this at {@code getSlots(mTier)} (MTEHatchInputBus.java:286-288,
     * 16 for every tier of this line), which would silently turn one real manual slot into a ghost circuit slot. One past
     * the last slot is out of range for every parent method that compares against it
     * ({@code isValidSlot} :115-117, {@code allowPullStack} :260-264, {@code allowPutStack} :266-272).
     */
    @Override
    public int getCircuitSlot() {
        return pe$slotCount;
    }

    @Override
    public boolean allowSelectCircuit() {
        return false;
    }

    @Override
    public boolean isValidSlot(int aIndex) {
        return aIndex >= 0 && aIndex < pe$slotCount;
    }

    /** GT's regular recipe loops scan indexed reads. The two dark-tier circuits have no backing inventory slots. */
    @Override
    public int getSizeInventory() {
        return pe$host instanceof MTEHatchDarkMatterSuper ? pe$slotCount + 2 : pe$slotCount;
    }

    @Override
    public void setInventorySlotContents(int index, ItemStack stack) {
        if (isValidSlot(index)) super.setInventorySlotContents(index, stack);
    }

    @Override
    public ItemStack decrStackSize(int aIndex, int aAmount) {
        return isValidSlot(aIndex) && aAmount > 0 ? super.decrStackSize(aIndex, aAmount) : null;
    }

    @Override
    public boolean allowPutStack(IGregTechTileEntity base, int index, ForgeDirection side, ItemStack stack) {
        return functional() && isValidSlot(index) && super.allowPutStack(base, index, side, stack);
    }

    @Override
    public boolean allowPullStack(IGregTechTileEntity base, int index, ForgeDirection side, ItemStack stack) {
        return functional() && isValidSlot(index) && super.allowPullStack(base, index, side, stack);
    }

    @Override
    protected boolean limitedAllowPutStack(int index, ItemStack stack) {
        if (!isValidSlot(index)) return false;
        // GT's default loop uses the indexed recipe view's size to scan the backing array.
        final ItemStack unified = GTOreDictUnificator.get_nocopy(stack);
        for (int i = 0; i < pe$slotCount; i++) {
            if (GTUtility.areStacksEqual(unified, mInventory[i])) return i == index;
        }
        return mInventory[index] == null;
    }

    /** The manual assembly's fluids live in its separately attached tank port. */
    public boolean pe$supportsFluids() {
        return false;
    }

    // ---------------------------------------------------------------- IDualInputInventoryWithPattern

    /**
     * {@code false}: GT only caches a recipe set for an inventory whose contents the pattern fixes
     * ({@code ProcessingLogic.tryCachePossibleRecipesFromPattern} :145-174 returns at once for {@code false}), and the
     * contents here are the player's - a cache keyed to this object would keep answering with recipes the live slots no
     * longer satisfy ({@code process()} then walks it at :387-396).
     */
    @Override
    public boolean shouldBeCached() {
        return false;
    }

    /**
     * Never read while {@link #shouldBeCached()} is {@code false} - {@code tryCachePossibleRecipesFromPattern} returns
     * before it asks (:145-148) - but the interface requires it, so it answers with what this inventory currently offers.
     */
    @Override
    public GTDualInputPattern getPatternInputs() {
        return new GTDualInputPattern(getItemInputs(), new FluidStack[0]);
    }

    /** GT's gate of the recipe check for this inventory ({@code doCheckRecipe} :1045); a dead stack counts as empty. */
    @Override
    public boolean isEmpty() {
        pe$prune();
        for (int i = 0; i < pe$slotCount; i++) {
            final ItemStack stack = mInventory[i];
            if (stack != null && stack.stackSize > 0) return false;
        }
        return true;
    }

    /**
     * The live slot objects of the region, empty slots skipped - see the class doc for why they are never copies. GregTech
     * writes {@code stackSize} back into these very objects, so a stack it emptied stays in {@code mInventory} with a size
     * of 0 until the next {@link #pe$prune()} turns it into a free slot.
     */
    @Override
    public ItemStack[] getItemInputs() {
        if (!functional()) return new ItemStack[0];
        pe$prune();
        final ItemStack circuit = pe$manualCircuit(role());
        int filled = circuit == null ? 0 : 1;
        for (int i = 0; i < pe$slotCount; i++) {
            if (mInventory[i] != null) filled++;
        }
        final ItemStack[] all = new ItemStack[filled];
        int at = 0;
        for (int i = 0; i < pe$slotCount; i++) {
            final ItemStack stack = mInventory[i];
            if (stack != null) all[at++] = stack;
        }
        if (circuit != null) all[at] = circuit;
        return all;
    }

    /** Controllers with a plain bus reader must observe the same role switch as dual-input readers. */
    @Override
    public ItemStack[] getRealInventory() {
        return functional() ? mInventory : new ItemStack[0];
    }

    /**
     * The same role switch on the one surface GregTech's <b>recipe check</b> reads: {@code getStoredInputsForColor} walks
     * the bus through its base tile (:1787-1797) and the input-separation branch walks it directly (:1096-1100), and
     * neither of them asks {@link #functional()}. Without this override a row the player has switched off keeps feeding
     * the machine - and role 2's own window is refused while the row is off
     * ({@code PEGTHatchGuiHandler.pe$mayOpen}), so those items would be neither visible nor in the player's control.
     * Nothing is lost or moved: {@code mInventory} is untouched, and the next structure of the same block answers it
     * again the moment the row is switched back on.
     */
    @Override
    public ItemStack getStackInSlot(int aIndex) {
        if (isValidSlot(aIndex)) return functional() ? super.getStackInSlot(aIndex) : null;
        if (!(pe$host instanceof MTEHatchDarkMatterSuper) || pe$host.pe$inputIsolated()) return null;
        if (aIndex == pe$slotCount) return pe$manualCircuit(role());
        if (aIndex == pe$slotCount + 1) return pe$manualCircuit(HatchRole.MANUAL_FLUID_INPUT);
        return null;
    }

    private ItemStack pe$manualCircuit(HatchRole role) {
        return pe$host instanceof MTEHatchDarkMatterSuper && pe$host.pe$roleEnabled(role)
            ? pe$host.pe$inputCircuitStack(role) : null;
    }

    /** The manual fluid port supplies the recipe's fluid inputs. */
    @Override
    public FluidStack[] getFluidInputs() {
        return new FluidStack[0];
    }

    // ---------------------------------------------------------------- hand loading

    /**
     * Moves up to one stack of {@code stack} into the region: first into a partial stack of the same type, then into the
     * free slots, one type per slot like every GT hatch ({@code MTEHatchOutputBus.storePartial} :187-215 is the same
     * arithmetic - merge into a matching slot, then use the free ones).
     *
     * <p>The argument is <b>not</b> mutated: the caller takes the returned amount out of the player's hand itself, so a
     * half-loaded stack and the hand slot it lives in stay consistent.</p>
     *
     * @return how many items moved, so the caller can take exactly that many out of the player's hand
     */
    public int pe$insert(ItemStack stack) {
        if (!functional() || stack == null || stack.stackSize <= 0) return 0;
        final int limit = Math.min(getInventoryStackLimit(), stack.getMaxStackSize());
        int left = stack.stackSize;
        for (int i = 0; i < pe$slotCount && left > 0; i++) {
            final ItemStack there = mInventory[i];
            if (there == null || there.stackSize <= 0) continue;
            if (!GTUtility.areStacksEqual(there, stack)) continue;
            final int room = limit - there.stackSize;
            if (room <= 0) continue;
            final int moved = Math.min(room, left);
            there.stackSize += moved;
            left -= moved;
        }
        for (int i = 0; i < pe$slotCount && left > 0; i++) {
            final ItemStack there = mInventory[i];
            if (there != null && there.stackSize > 0) continue;
            final ItemStack copy = stack.copy();
            copy.stackSize = Math.min(limit, left);
            mInventory[i] = copy;
            left -= copy.stackSize;
        }
        final int moved = stack.stackSize - left;
        if (moved > 0) {
            pe$justHadNewItems = true;
            markDirty();
        }
        return moved;
    }

    /**
     * Pulls <b>one source slot</b> into the region, taking no more than this region can actually hold - the write half of
     * the block's active suction ({@code MTEHatchProjectEBase#pe$tickManualSuction} owns the clock, the neighbour scan and
     * the per-face cap; this method owns the arithmetic).
     *
     * <p><b>Fill first, then take - and undo the fill if the take falls short.</b> The amount is computed from the room
     * this region has <em>now</em> ({@link #pe$roomFor}) and moved in first, because that step is entirely ours; only then
     * is the source asked for exactly that many through the vanilla {@code decrStackSize} contract, because that is the
     * one step whose answer a foreign inventory controls. If it hands back fewer than it was asked for, the difference is
     * removed from this region again ({@link #pe$uninsert}). That ordering has one property worth the extra ten lines:
     * <b>no sequence of answers can duplicate or destroy an item</b> - the region is only ever written by us, and every
     * write it did is either matched by what the source gave up or taken back. The reverse order (take, then fill) needs a
     * container that hands back what it reported, and a container that does not would be an item source.</p>
     *
     * <p>{@link #pe$insert} works on a copy (it has to: the hand-loading caller keeps its own stack), so the portion
     * handed to it is a copy as well and the source slot is untouched until the {@code decrStackSize} below.</p>
     *
     * @param source the container to take from; the caller has already excluded this region
     * @param slot   the source slot to take from
     * @param cap    the most items this single call may move
     * @return how many items moved into the region
     */
    public int pe$suck(IInventory source, int slot, int cap) {
        if (!functional() || source == null || cap <= 0) return 0;
        if (slot < 0 || slot >= source.getSizeInventory()) return 0;
        final ItemStack there = source.getStackInSlot(slot);
        if (there == null || there.stackSize <= 0) return 0;
        final int room = Math.min(cap, pe$roomFor(there));
        if (room <= 0) return 0;
        final ItemStack portion = there.copy();
        portion.stackSize = room;
        final int moved = pe$insert(portion);
        if (moved <= 0) return 0;
        final ItemStack taken = source.decrStackSize(slot, moved);
        final int got = taken == null ? 0 : taken.stackSize;
        if (got < moved) {
            // A source that gave back less than it reported (or nothing at all): put the difference back into this region
            // so the block stops holding items the neighbour never lost. Unreachable for an inventory that honours the
            // vanilla contract, which is exactly why it must not be a silent duplication if one does not.
            pe$uninsert(there, moved - got);
            return got;
        }
        return moved;
    }

    /**
     * Takes {@code amount} items of {@code like}'s type back out of the region, last slot first - the undo of an insert
     * whose source did not give up as much as it claimed ({@link #pe$suck}). Only ever called with an amount this region
     * itself just received, so it can only fail to find items if the region was written by someone else in between.
     */
    private void pe$uninsert(ItemStack like, int amount) {
        int left = amount;
        for (int i = pe$slotCount - 1; i >= 0 && left > 0; i--) {
            final ItemStack stack = mInventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            if (!GTUtility.areStacksEqual(stack, like)) continue;
            final int taken = Math.min(left, stack.stackSize);
            stack.stackSize -= taken;
            left -= taken;
            if (stack.stackSize <= 0) mInventory[i] = null;
        }
        markDirty();
    }

    /**
     * How many of {@code stack} the region could still take: the free space of every slot already holding that type, plus
     * one slotful per empty slot, under the <b>same</b> per-slot limit {@link #pe$insert} applies
     * ({@code min(getInventoryStackLimit(), getMaxStackSize())}) - the two must not disagree about the arithmetic, or a
     * suck would ask for room {@link #pe$insert} then refuses.
     */
    private int pe$roomFor(ItemStack stack) {
        final int limit = Math.min(getInventoryStackLimit(), stack.getMaxStackSize());
        int room = 0;
        for (int i = 0; i < pe$slotCount; i++) {
            final ItemStack there = mInventory[i];
            if (there == null || there.stackSize <= 0) room += limit;
            else if (GTUtility.areStacksEqual(there, stack)) room += Math.max(0, limit - there.stackSize);
        }
        return room;
    }

    /** Turns stacks GregTech emptied in place into free slots; every reader above calls it before it counts. */
    public void pe$prune() {
        for (int i = 0; i < pe$slotCount; i++) {
            final ItemStack stack = mInventory[i];
            if (stack != null && stack.stackSize <= 0) mInventory[i] = null;
        }
    }

    /** Polled once per tick by the host and cleared here: a hand insert has to trigger a recipe check (GT :700-703). */
    public boolean pe$justUpdated() {
        final boolean had = pe$justHadNewItems;
        pe$justHadNewItems = false;
        return had;
    }

    // ---------------------------------------------------------------- persistence (the host writes the tag)

    /** Writes the non-empty slots of the region into the compound the host hands this method. */
    public void pe$writeToNBT(NBTTagCompound aNBT) {
        aNBT.setInteger(NBT_SLOT_COUNT, pe$slotCount);
        pe$prune();
        final NBTTagList slots = new NBTTagList();
        for (int i = 0; i < pe$slotCount; i++) {
            final ItemStack stack = mInventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            final NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger(NBT_SLOT, i);
            // Vanilla's own writer, like every other tag this mod's ports save (MTEHatchPatternInputPort.pe$writeToNBT
            // :1771): GTUtility.saveItem would be the same bytes, GTUtility.loadItem would additionally unify the stack
            // through the ore dictionary, and a manual slot must give back exactly what the player put in.
            entry.setTag(NBT_ITEM, stack.writeToNBT(new NBTTagCompound()));
            slots.appendTag(entry);
        }
        aNBT.setTag(NBT_SLOTS, slots);
    }

    /** Reads it back; a slot index outside the region this block now has is dropped rather than clamped into another. */
    public void pe$readFromNBT(NBTTagCompound aNBT) {
        for (int i = 0; i < pe$slotCount; i++) mInventory[i] = null;
        final NBTTagList slots = aNBT.getTagList(NBT_SLOTS, 10);
        for (int k = 0; k < slots.tagCount(); k++) {
            final NBTTagCompound entry = slots.getCompoundTagAt(k);
            final int slot = entry.getInteger(NBT_SLOT);
            if (slot < 0 || slot >= pe$slotCount) continue;
            final ItemStack stack = ItemStack.loadItemStackFromNBT(entry.getCompoundTag(NBT_ITEM));
            if (stack == null || stack.stackSize <= 0) continue;
            mInventory[slot] = stack;
        }
    }
}
