package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.util.GTUtility;
import moze_intel.projecte.utils.PELogger;

/**
 * Role 64 of {@link HatchRole}: the <b>wireless send bus</b> - the item output of the dark matter hatch, a cache of
 * {@code 121} slots ({@link MTEHatchDarkMatterSuper#PE_WIRELESS_SEND_SLOTS}) that the block hands out wirelessly to the
 * positions the player bound with the sage stone - <b>up to {@link MTEHatchProjectEBase#PE_WIRELESS_MAX_TARGETS} of them</b>,
 * each with its own filter area (wave 26 D1/D2).
 *
 * <p><b>Why a subclass of {@code MTEHatchOutputBus}.</b> The host is an output bus itself, and GregTech's item output
 * path is a flat list written through one instanceof: {@code MTEMultiBlockBase.dumpItem} walks
 * {@code mOutputBusses} and calls {@code storePartial} on each member
 * ({@code MTEMultiBlockBase.java:1456-1470}, {@code MTEHatchOutputBus.storePartial} :196-229). A subclass passes
 * {@code HatchRoles.pe$registerPortUnchecked}'s {@code case OUTPUT_BUS} ({@code HatchRoles.java:340-343}), so GT fills
 * this port's {@code mInventory} by itself - the block writes no list of its own.</p>
 *
 * <p><b>Why exactly one cache, and why it is not flushed when unbound.</b> Items that arrived while nothing was bound
 * are <em>kept</em>: the user asked for the cache to hold them, and the panel's slot grid (W5) is where the player takes
 * them out by hand. A port that drained itself into the void when the binding was missing would delete output that GT
 * had already counted as delivered.</p>
 *
 * <p><b>How one tick spends the cache.</b> The user's rule, verbatim: <i>«按『接受该物品的目标数』均分，余数轮询均分»</i>.
 * So the tick is per item type, not per target:</p>
 * <ol>
 * <li>collect the distinct item types the cache holds ({@link #pe$distinctTypes});</li>
 * <li>for one type, ask every bound target whether it <b>accepts</b> it ({@link #pe$verdict}) - loaded, a container this half
 * can fill (<b>not</b> merely "a container"), and letting it through its own filter area;</li>
 * <li>apply {@link PeWirelessSplit#pe$shareOf} over <b>the number of accepting targets</b>, with a cursor that advances once
 * per tick, so the remainder is handed out <b>round robin</b> and no target accumulates the extra one every time;</li>
 * <li>push each target's share, then subtract exactly what it took from the cache.</li>
 * </ol>
 * <p><b>Every target's answer is one of three, and only one of them changes the binding</b> ({@link #pe$verdict}): a target
 * whose chunk is not loaded, a target that is a container of the <em>other</em> kind (a tank for this item half), and a
 * target whose filter refuses this type are all <b>skipped for this tick and this type</b>, keeping the binding and the
 * cache; only "the bound position is loaded and is no container at all" removes <b>that one target</b>
 * ({@link MTEHatchProjectEBase#pe$wirelessRemove(int)}) - and it still keeps every item. With a single target that is the
 * documented wave-25 behaviour; with nine it is the reason one broken target cannot take the other eight down with it.</p>
 * <p>When <b>no</b> target accepts a type, nothing of it is moved at all: it stays in the cache, which is what "留在缓存里，
 * 不丢" asks for.</p>
 *
 * <p><b>Persistence is the host's.</b> A port is not a world tile, so nothing in the MTE NBT chain saves its
 * {@code mInventory} (the same fact {@code MTEHatchManualInputPort}'s class doc records). The host writes the slots into
 * its own compound ({@link MTEHatchProjectEBase#NBT_WIRELESS_SEND_BUS}) through {@link #pe$writeToNBT}, with the same
 * keys the manual region uses: {@code slotCount} proves which grid the offsets belong to, and empty slots are not
 * written at all.</p>
 */
public class MTEHatchWirelessSendPort extends MTEHatchOutputBus implements HatchPort {

    /** The slot count the tag was written with: a block whose cache size changed reads its slots at the right offsets. */
    public static final String NBT_SLOT_COUNT = "slotCount";
    /** Non-empty slots, one compound each: {@link #NBT_SLOT} plus {@link #NBT_ITEM}. */
    public static final String NBT_SLOTS = "slots";
    public static final String NBT_SLOT = "slot";
    public static final String NBT_ITEM = "item";

    /** This target's answer for this item type: do nothing this tick, keep the binding. */
    private static final int PE_VERDICT_SKIP = 0;
    /** This target's answer for this item type: it takes some of it. */
    private static final int PE_VERDICT_TAKE = 1;
    /** This target's answer: the position is loaded and is no container at all, so <b>this one</b> target goes. */
    private static final int PE_VERDICT_REMOVE = 2;

    /** The block this port belongs to: it holds the binding, and its active role set decides whether this port works. */
    private final MTEHatchProjectEBase pe$host;
    private final int pe$slotCount;
    /**
     * The rotating start of {@link PeWirelessSplit#pe$shareOf}'s remainder. Advanced once per tick, so successive ticks
     * hand the odd item to different targets - which is the whole point of the word «轮询» in the user's rule. A plain
     * counter rather than a per-target index because it has to survive a target being removed.
     */
    private int pe$splitCursor;

    public MTEHatchWirelessSendPort(MTEHatchProjectEBase host, int slotCount, int aTier, String[] aDescription) {
        // The per-block constructor of the parent (MTEHatchOutputBus.java:73-75): the inventory is exactly the cache the
        // block asked for, never the tier formula getSlots(tier), and no meta tile id is burned.
        super("pe.wireless_send." + slotCount, aTier, slotCount, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$slotCount = slotCount;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.WIRELESS_SEND_BUS;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.WIRELESS_SEND_BUS);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchWirelessSendPort(pe$host, pe$slotCount, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the cycle the host drives

    /**
     * One delivery round, run by the block from its own post-tick because GregTech never ticks a port (#GT-11): a port
     * is a real MTE but never a base tile, so {@code MTEMultiBlockBase} never reaches it.
     *
     * <p>The early returns are three answers and none of them changes state: switched off sends nothing, an empty cache
     * sends nothing, and no binding sends nothing - the cache is never touched by any of them. What happens per type and
     * per target afterwards is {@link #pe$verdict} and {@link #pe$deliverType}.</p>
     */
    public void pe$tick(long aTick) {
        if (!functional()) return;
        if (pe$nothingToPush()) return;
        final MTEHatchProjectEBase host = pe$host;
        if (host == null || !host.pe$wirelessBound()) return;
        // Advance the remainder cursor once per tick, not once per type: within one tick every type starts from the same
        // target, and the next tick starts one further on.
        pe$splitCursor++;
        // The list is a snapshot: pushing writes mInventory, so iterating it live would skip entries and - worse - deliver a
        // type twice.
        for (ItemStack proto : pe$distinctTypes()) {
            pe$deliverType(proto);
        }
    }

    /** The distinct item types the cache holds right now, one {@code stackSize == 1} prototype each. */
    private List<ItemStack> pe$distinctTypes() {
        final List<ItemStack> types = new ArrayList<>();
        for (int i = 0; i < pe$slotCount; i++) {
            final ItemStack stack = mInventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            boolean known = false;
            for (int k = 0; k < types.size(); k++) {
                if (GTUtility.areStacksEqual(types.get(k), stack)) {
                    known = true;
                    break;
                }
            }
            if (known) continue;
            final ItemStack proto = stack.copy();
            proto.stackSize = 1;
            types.add(proto);
        }
        return types;
    }

    /** How many items of that exact type the cache holds. */
    private int pe$countOf(ItemStack proto) {
        int total = 0;
        for (int i = 0; i < pe$slotCount; i++) {
            final ItemStack stack = mInventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            if (!GTUtility.areStacksEqual(stack, proto)) continue;
            total += stack.stackSize;
        }
        return total;
    }

    /**
     * Splits <b>one</b> item type over the targets that accept it: the user's rule, in the order the rule states it.
     *
     * <p>Removals are applied <b>after</b> the pushes: {@link MTEHatchProjectEBase#pe$wirelessRemove(int)} shifts the
     * entries down, so removing during the walk would make the collected indices point at the wrong targets.</p>
     */
    private void pe$deliverType(ItemStack proto) {
        final MTEHatchProjectEBase host = pe$host;
        final int bound = host.pe$wirelessTargetCount();
        final int total = pe$countOf(proto);
        if (bound <= 0 || total <= 0) return;
        final List<Integer> accepted = new ArrayList<>(bound);
        final List<Integer> removals = new ArrayList<>(0);
        for (int i = 0; i < bound; i++) {
            final int verdict = pe$verdict(i, proto);
            if (verdict == PE_VERDICT_REMOVE) {
                removals.add(i);
                continue;
            }
            if (verdict == PE_VERDICT_TAKE) accepted.add(i);
        }
        final int count = accepted.size();
        if (count > 0) {
            // The share is computed from the total this type had when the round started, so the number the user sees in
            // the panel ("this much goes to each of these three") is the number that is actually moved.
            for (int k = 0; k < count; k++) {
                final int share = PeWirelessSplit.pe$shareOf(total, count, k, pe$splitCursor);
                if (share <= 0) continue;
                pe$move(accepted.get(k), proto, share);
            }
        }
        // Ascending order is wrong here: each removal shifts everything above it down by one.
        for (int k = removals.size() - 1; k >= 0; k--) {
            final int index = removals.get(k);
            PELogger.logWarn(
                "ProjectE wireless send bus unbinding one target: the target at " + host.pe$wirelessWhereText(index)
                    + " is not a container; the cache keeps its items");
            host.pe$wirelessRemove(index);
        }
    }

    /**
     * <b>One target's answer for one item type</b> - the single place where "may this target receive this?" is decided, so
     * the split and the binding cannot disagree.
     *
     * <p>The order of the questions is the order of the consequences: not loaded is "try again next tick" (a chunk that
     * unloaded comes back, so it must never unbind); "no container at all" is the only answer that removes the target; a
     * container this half cannot fill is a legal binding for the <em>other</em> half and is only skipped; and the filter is
     * the player's own last word, also only a skip - a filter that refuses an item must never cost the binding, otherwise
     * marking nine cells could delete a target.</p>
     */
    private int pe$verdict(int index, ItemStack proto) {
        final MTEHatchProjectEBase host = pe$host;
        if (!host.pe$wirelessTargetLoaded(index)) return PE_VERDICT_SKIP;
        final TileEntity tile = host.pe$wirelessTargetTile(index);
        // "Is the target a container at all", never "is it one of mine": the binding belongs to the block and is shared
        // with role 66, so a target only the fluid half can fill must leave it alone (see the class doc).
        final int kinds = WirelessSendBinder.pe$containerKinds(tile);
        if (kinds == 0) return PE_VERDICT_REMOVE;
        if ((kinds & WirelessSendBinder.PE_TARGET_CONTAINER_ITEMS) == 0) {
            // Container, wrong kind: cancel this type for this target, keep the cache and keep the binding. Debug rather
            // than warn - a tank bound to a dark matter hatch is a legal binding, not a fault, and this runs every tick.
            if (GTHatchConfig.debug()) {
                PELogger.logDebug(
                    "ProjectE wireless send bus: the target at " + host.pe$wirelessWhereText(index)
                        + " takes no items; keeping the cache and the binding");
            }
            return PE_VERDICT_SKIP;
        }
        final PeWirelessFilter filter = host.pe$wirelessFilter(index);
        if (filter != null && !filter.pe$allowsItem(proto)) return PE_VERDICT_SKIP;
        // A block of this line whose role 2 port has not been built yet (#GT-06) is a "wait", not a removal.
        return pe$sinkOf(index, tile) != null ? PE_VERDICT_TAKE : PE_VERDICT_SKIP;
    }

    /**
     * Where items of one target actually go, or {@code null} when there is nothing to write into <b>yet</b>.
     *
     * <p>The MTE is not the TileEntity of the world: the tile is the base tile and the MTE hangs off it, so the class test
     * has to be made on {@code getMetaTileEntity()} (the project's own pattern, {@code HatchRoles.pe$isProjectEHatch}
     * :112-117).</p>
     */
    private Object pe$sinkOf(int index, TileEntity tile) {
        final IMetaTileEntity targetMte = tile instanceof IGregTechTileEntity
            ? ((IGregTechTileEntity) tile).getMetaTileEntity() : null;
        if (targetMte instanceof MTEHatchProjectEBase) {
            final MTEHatchManualInputPort manual = ((MTEHatchProjectEBase) targetMte).pe$manualInputPortIfAny();
            // The other block's role 2 is lazy (#GT-06): a hatch that was just placed has no port yet. Waiting is the
            // right answer - dropping the binding because a port had not been built would lose it on every reload.
            if (manual == null || manual.getSizeInventory() <= 0) return null;
            // Symmetric with the fluid half: a row the target's owner has switched off takes nothing, so it must not be
            // counted as an accepting target either - otherwise its share would be withheld from the targets that do
            // accept, and the split would quietly hold material back. pe$insert refuses the same row a second time.
            if (!manual.functional()) return null;
            return manual;
        }
        return tile instanceof IInventory ? tile : null;
    }

    /** Moves at most {@code share} items of that type into one target and subtracts exactly what it took from the cache. */
    private void pe$move(int index, ItemStack proto, int share) {
        final TileEntity tile = pe$host.pe$wirelessTargetTile(index);
        if (tile == null) return;
        final Object sink = pe$sinkOf(index, tile);
        if (sink == null) return;
        final int available = Math.min(share, pe$countOf(proto));
        if (available <= 0) return;
        final ItemStack payload = proto.copy();
        payload.stackSize = available;
        final int taken = sink instanceof MTEHatchManualInputPort
            ? ((MTEHatchManualInputPort) sink).pe$insert(payload)
            : payload.stackSize - pe$insertInto((IInventory) sink, payload);
        if (taken <= 0) return;
        pe$takeFromCache(proto, taken);
    }

    /** Removes {@code amount} items of that exact type from the cache, slot by slot. */
    private void pe$takeFromCache(ItemStack proto, int amount) {
        int left = amount;
        boolean moved = false;
        for (int i = 0; i < pe$slotCount && left > 0; i++) {
            final ItemStack stack = mInventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            if (!GTUtility.areStacksEqual(stack, proto)) continue;
            final int taken = Math.min(left, stack.stackSize);
            stack.stackSize -= taken;
            left -= taken;
            if (stack.stackSize <= 0) mInventory[i] = null;
            moved = true;
        }
        if (moved) markDirty();
    }

    private boolean pe$nothingToPush() {
        for (int i = 0; i < pe$slotCount; i++) {
            final ItemStack stack = mInventory[i];
            if (stack != null && stack.stackSize > 0) return false;
        }
        return true;
    }

    /**
     * Hands one payload to any other inventory: merge into a matching stack first, then fill free slots. The
     * {@link ItemStack} objects of {@code mInventory} are the cache itself, so the caller's stack is shrunk in place
     * rather than replaced - the same rule {@code MTEHatchManualInputPort.getItemInputs} follows for the other
     * direction.
     *
     * <p><b>Both passes go through the same gate.</b> The vanilla contract alone is not enough for a GregTech target:
     * {@code MTEBasicMachine} keeps its battery, circuit and special slots in {@code 0..4}
     * ({@code MTEBasicMachine.java:115} {@code OTHER_SLOT_COUNT = 5}, {@code :359} {@code getInputSlot()} returns it,
     * {@code :364} {@code getOutputSlot()} starts after the input rows) and does <b>not</b> override
     * {@code isItemValidForSlot} to exclude them - GT's {@code CommonMetaTileEntity.isItemValidForSlot} (:391-393) only
     * asks {@code isValidSlot}, so slot 0 answers yes and is handed the delivery. GT's own admission contract is
     * {@code IMetaTileEntity.allowPutStack} ({@code IMetaTileEntity.java:195}, implemented for single-block machines at
     * {@code MTEBasicMachine.java:957-971}), whose first clause rejects exactly those slots. The <b>merge pass needs it
     * just as much as the fill pass</b>: a battery slot that happens to hold what we are carrying is a "matching stack"
     * like any other, so gating only the fill pass would still write into it.</p>
     *
     * <p>{@code target} may be a GregTech <b>base</b> tile, so the MTE is reached through
     * {@link IGregTechTileEntity#getMetaTileEntity()} rather than by casting {@code target} (the project's own pattern,
     * {@code HatchRoles.pe$isProjectEHatch} :112-117). A target that is no base tile - a plain chest, another mod's
     * inventory - is gated by the vanilla contract alone, exactly as before this gate existed.</p>
     *
     * @return how many items the target refused, so the caller keeps exactly those in the cache
     */
    private int pe$insertInto(IInventory target, ItemStack stack) {
        final int size = target.getSizeInventory();
        if (size <= 0) return stack.stackSize;
        // The one thing that separates this insert from a vanilla one: a GT base tile has a second gate. A chest leaves
        // this null, and then both loops below ask exactly what they asked before.
        final IGregTechTileEntity gtBase = target instanceof IGregTechTileEntity ? (IGregTechTileEntity) target : null;
        // 一格的容量问的是这一叠自己：InfiniStack 把 getInventoryStackLimit() 抬到 1e9 之后，写死的 64 会让
        // 合并只并到 64 就停。它缺席时那张表答的正好是 64，slotCap 也等于 min(64, getMaxStackSize())，逐值不变。
        final int limit = Math.min(getInventoryStackLimit(), PeInfiniStackCompat.slotCap(stack));
        int left = stack.stackSize;
        for (int i = 0; i < size && left > 0; i++) {
            final ItemStack there = target.getStackInSlot(i);
            if (there == null || there.stackSize <= 0) continue;
            if (!GTUtility.areStacksEqual(there, stack)) continue;
            // Pass 1 (merge): the vanilla contract asks nothing here, hence the false.
            if (!pe$putAllowed(target, gtBase, i, stack, false)) continue;
            final int room = Math.min(limit, there.getMaxStackSize()) - there.stackSize;
            if (room <= 0) continue;
            final int moved = Math.min(room, left);
            final ItemStack grown = there.copy();
            grown.stackSize = PeInfiniStackCompat.saturatedAdd(there.stackSize, moved);
            target.setInventorySlotContents(i, grown);
            left -= moved;
        }
        for (int i = 0; i < size && left > 0; i++) {
            final ItemStack there = target.getStackInSlot(i);
            if (there != null && there.stackSize > 0) continue;
            // Pass 2 (fill): the vanilla contract does ask isItemValidForSlot on this one, hence the true.
            if (!pe$putAllowed(target, gtBase, i, stack, true)) continue;
            final ItemStack copy = stack.copy();
            copy.stackSize = Math.min(Math.min(limit, stack.getMaxStackSize()), left);
            target.setInventorySlotContents(i, copy);
            left -= copy.stackSize;
        }
        return left;
    }

    /**
     * The single gate both passes of {@link #pe$insertInto} ask, so the merge pass and the fill pass cannot drift apart.
     *
     * <p>A non-GregTech target gets the plain vanilla answer that pass would have asked on its own -
     * {@code vanillaAsksValidation} - which is what makes a chest behave exactly as it did before this gate existed. A
     * GregTech target gets {@code isItemValidForSlot} <b>and</b> its own {@code allowPutStack}, on <b>both</b> passes.</p>
     */
    private boolean pe$putAllowed(IInventory target, IGregTechTileEntity gtBase, int slot, ItemStack stack,
        boolean vanillaAsksValidation) {
        if (gtBase != null) return pe$gtAllowsPut(gtBase, target, slot, stack);
        return !vanillaAsksValidation || target.isItemValidForSlot(slot, stack);
    }

    /**
     * <b>The second gate, and the side it is asked with.</b>
     *
     * <p>{@code allowPutStack} is side dependent by design - it is the tail of the sided contract:
     * {@code CommonMetaTileEntity.canInsertItem} (:428-434) is {@code isValidSlot} plus a stack-compatibility test plus
     * {@code allowPutStack(getBaseMetaTileEntity(), index, ForgeDirection.getOrientation(ordinalSide), itemStack)}. This
     * port therefore owes GT an answer to "from which side?" although nothing is physically adjacent to it, and the
     * answer is GT's own: {@code ForgeDirection.UNKNOWN}, which GT defines as <em>"any of the six"</em>, <b>not</b> as
     * "no side at all" - {@code GTUtility.isAllowedToPutIntoSlot} (:842-855) short-circuits
     * {@code side == ForgeDirection.UNKNOWN} into an {@code anyMatch} over {@code ForgeDirection.VALID_DIRECTIONS}
     * (:847-850). This method applies that same policy one level down, on {@code allowPutStack} itself, and both halves
     * of it matter:</p>
     *
     * <ul>
     * <li><b>Handing {@code UNKNOWN} straight to {@code allowPutStack} would be wrong.</b> {@code MTEBasicMachine}'s
     * guards are {@code side == mMainFacing} and {@code side == getFrontFacing()}, and {@code UNKNOWN} is neither (its
     * {@code isValidMainFacing} :206-208 keeps {@code mMainFacing} horizontal whenever it is set at all) - but
     * {@code MTEHatchInputBus.allowPutStack} (:267-272) accepts <b>only</b> {@code side == getFrontFacing()}, so the raw
     * value would silently stop a wireless send bus from filling an input bus, which is the most common binding this
     * port has.</li>
     * <li><b>"Any of the six" is also what the guards mean.</b> A machine can refuse at most two faces - its
     * {@code mMainFacing}, and its front facing unless {@code mAllowInputFromOutputSide} - so a slot that really is an
     * input slot always keeps some face that admits it, while {@code 0..4} keeps none under any face. That asymmetry is
     * the fix: a battery or circuit slot is refused by <b>every</b> direction, so the {@code anyMatch} cannot rescue
     * it.</li>
     * </ul>
     *
     * <p>{@code VALID_DIRECTIONS} is {@code DOWN, UP, NORTH, SOUTH, WEST, EAST} ({@code ForgeDirection.java:32}), so the
     * vertical pair is tried first and the loop stops on the first face that admits the slot: because
     * {@code isValidMainFacing} guarantees a single-block machine's {@code mMainFacing} is horizontal, the ordinary case
     * is answered by the first call.</p>
     *
     * <p><b>{@code mDisableMultiStack} stays the machine's rule.</b> Nothing here works around it: the call goes
     * <em>through</em> the machine's own {@code allowPutStack}, whose middle loop
     * ({@code MTEBasicMachine.java:963-965}) returns {@code i == aIndex} for the one slot the type already occupies when
     * the flag is set, and that is what this method reports. So a second delivery of the same type tops up the slot the
     * machine has already assigned it, rather than spreading into a second one - deliberately, and it is GT's rule, not
     * a limit of this port.</p>
     *
     * <p>The call is GregTech-typed, so it is wrapped in {@code try} / {@code catch (Throwable)} the way this package
     * already treats a GregTech call it does not control (see {@code HatchRoles}): a target that throws takes nothing
     * this tick and the cache keeps its items, so one bad target can never throw out of the block's post-tick.</p>
     */
    private boolean pe$gtAllowsPut(IGregTechTileEntity gtBase, IInventory target, int slot, ItemStack stack) {
        try {
            if (!target.isItemValidForSlot(slot, stack)) return false;
            final IMetaTileEntity targetMte = gtBase.getMetaTileEntity();
            if (targetMte == null) return false;
            for (final ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
                if (targetMte.allowPutStack(gtBase, slot, side, stack)) return true;
            }
            return false;
        } catch (Throwable t) {
            // Debug rather than warn: this runs per slot per pass per tick, so a machine that always throws would fill
            // the log. Withholding the delivery is the answer the cache is already built to survive.
            if (GTHatchConfig.debug()) {
                PELogger.logWarn("ProjectE wireless send bus: a target slot refused to answer allowPutStack: " + t);
            }
            return false;
        }
    }

    // ---------------------------------------------------------------- persistence (the host writes the tag)

    /** Writes the non-empty slots of the cache into the compound the host hands this method. */
    public void pe$writeToNBT(NBTTagCompound aNBT) {
        aNBT.setInteger(NBT_SLOT_COUNT, pe$slotCount);
        final NBTTagList slots = new NBTTagList();
        for (int i = 0; i < pe$slotCount; i++) {
            final ItemStack stack = mInventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            final NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger(NBT_SLOT, i);
            // Vanilla's own writer, like every other tag this mod's ports save: GTUtility.saveItem would unify the stack
            // through the ore dictionary on the way back, and an output cache must give back exactly what GT put in.
            entry.setTag(NBT_ITEM, stack.writeToNBT(new NBTTagCompound()));
            slots.appendTag(entry);
        }
        aNBT.setTag(NBT_SLOTS, slots);
    }

    /** Reads it back; a slot index outside the cache this block now has is dropped rather than clamped into another. */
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
