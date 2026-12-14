package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.tileentities.machines.MTEHatchOutputBusME;
import gregtech.common.tileentities.machines.MTEHatchOutputME;

/**
 * Trims an amplified batch back to the room a machine's own output containers still have, so the bonus cannot become a
 * silent loss.
 *
 * <p><b>The failure this closes.</b> An output hatch holds {@code getCapacity()} milli-buckets and no more, and an output
 * bus holds whole slots. The spectral rule multiplies a merged amount, so a batch that fits un-amplified can miss the
 * same hatch once it is amplified - the pump case of a space elevator module, where {@code n^1.25} buckets do not fit a
 * hatch that held {@code n}. What does not fit is not queued: GregTech keeps the remainder for the next machine in the
 * chain or drops it, and either way the product the player paid EU for is gone while the bonus looks like the cause. The
 * gate therefore clamps the amplified excess to the measured room and never touches the amount the recipe itself
 * defined.</p>
 *
 * <p><b>Three rules, and the reason for each.</b> The room is the sum over the machine's own {@code mOutputHatches} and
 * {@code mOutputBusses}; it is measured once per settlement, before the controller delivers, and only by this class. A
 * batch is trimmed only when the room is readable and smaller than the amplified total, and a row is never trimmed below
 * its own un-amplified amount ({@link Row#floor}) nor below one unit - a batch that does not fit even un-amplified is
 * GregTech's own overflow, which existed before this class and is not this class's to improve on by deleting product. When
 * the room cannot be determined the batch is left exactly as it is: an unknown room is not zero room, and clamping
 * against a guess would destroy a batch that a machine with an ME output would have delivered in full.</p>
 *
 * <p><b>Where the arithmetic lives.</b> {@link #shrink} and {@link Row} take {@code long}s and nothing else, so the
 * trimming is unit-testable without a machine, an item registry or a fluid registry; {@link HatchRoom} is the small
 * adapter that turns a machine into the one number {@code shrink} needs. Nothing here reads a recipe, and no state is
 * kept between settlements.</p>
 */
public final class PeSpectralSpaceGate {

    /** The answer of a room reader that cannot count: the gate then leaves the batch exactly as it was. */
    public static final long UNKNOWN = -1L;

    private PeSpectralSpaceGate() {}

    /**
     * Clamps {@code amplified} to the machine's item room and returns it; both arrays are only read.
     *
     * <p>The amplified array is trimmed in place and returned, which is the array the caller installs - its rows are
     * {@link PeSpectralOutputs} copies, never the recipe's own stacks, so trimming them cannot reach a recipe template.
     * {@code original} supplies each row's floor and is never modified.</p>
     */
    public static ItemStack[] items(MTEMultiBlockBase machine, ItemStack[] amplified, ItemStack[] original) {
        if (amplified == null || amplified == original) return amplified;
        final long room = new HatchRoom(machine).items();
        final long before = itemAmount(amplified);
        final long after = clampItems(room, amplified, original);
        if (after != before) pe$report(machine, "items", before, after, room);
        return amplified;
    }

    /** The fluid counterpart of {@link #items}, in milli-buckets. */
    public static FluidStack[] fluids(MTEMultiBlockBase machine, FluidStack[] amplified, FluidStack[] original) {
        if (amplified == null || amplified == original) return amplified;
        final long room = new HatchRoom(machine).fluids();
        final long before = fluidAmount(amplified);
        final long after = clampFluids(room, amplified, original);
        if (after != before) pe$report(machine, "fluids", before, after, room);
        return amplified;
    }

    /**
     * The item arithmetic with the room supplied: trims {@code amplified} in place and answers the total it holds now.
     *
     * <p>Split out from {@link #items} so a test can hand in any room instead of a machine.</p>
     */
    static long clampItems(long room, ItemStack[] amplified, ItemStack[] original) {
        final Map<List<Object>, Long> floors = itemFloors(original);
        final List<Row> rows = new ArrayList<>(amplified.length);
        for (ItemStack stack : amplified) {
            if (stack == null || stack.stackSize <= 0) {
                rows.add(new Row(0, 0));
                continue;
            }
            rows.add(rowOf(itemKey(stack), stack.stackSize, floors));
        }
        final long after = shrink(rows, room);
        for (int i = 0; i < amplified.length; i++) {
            final ItemStack stack = amplified[i];
            if (stack == null || stack.stackSize <= 0) continue;
            // A row only ever shrinks, so its amount still fits the int field it came out of.
            stack.stackSize = (int) rows.get(i).keep;
        }
        return after;
    }

    /** The fluid counterpart of {@link #clampItems}, in milli-buckets. */
    static long clampFluids(long room, FluidStack[] amplified, FluidStack[] original) {
        final Map<List<Object>, Long> floors = fluidFloors(original);
        final List<Row> rows = new ArrayList<>(amplified.length);
        for (FluidStack stack : amplified) {
            if (stack == null || stack.amount <= 0) {
                rows.add(new Row(0, 0));
                continue;
            }
            rows.add(rowOf(fluidKey(stack), stack.amount, floors));
        }
        final long after = shrink(rows, room);
        for (int i = 0; i < amplified.length; i++) {
            final FluidStack stack = amplified[i];
            if (stack == null || stack.amount <= 0) continue;
            stack.amount = (int) rows.get(i).keep;
        }
        return after;
    }

    /**
     * Trims the rows, last first, until their total fits {@code room}; never below a row's floor and never below one.
     *
     * <p>Last first, because that is the one thing an amplified array still knows about its own history:
     * {@link PeSpectralOutputs} emits rows in the order their identities first appear and splits a row wider than an
     * {@code int} into several, so the tail of the array is where the split leftovers are - the rows a trim can give up
     * without touching the products the recipe itself defines.</p>
     *
     * <p>The floor is what is left of the un-amplified batch. A {@code 0} floor is read as {@code 1}, so a trimmed row
     * keeps one unit instead of disappearing: a vanished row is the silent loss this class exists to prevent, and one
     * unit of a product is still a product.</p>
     *
     * @return the total the rows hold after trimming
     */
    static long shrink(List<Row> rows, long room) {
        long total = 0;
        for (Row row : rows) total += row.keep;
        if (room == UNKNOWN || total <= room) return total;
        long excess = total - room;
        for (int i = rows.size() - 1; i >= 0 && excess > 0; i--) {
            final Row row = rows.get(i);
            final long trim = Math.min(excess, row.keep - Math.max(1L, row.floor));
            if (trim <= 0) continue;
            row.keep -= trim;
            excess -= trim;
            total -= trim;
        }
        return total;
    }

    /**
     * One row of a batch: the amount it holds now, and the floor it must not fall below.
     *
     * <p>The floor is that row's un-amplified amount, i.e. the figure GregTech itself would have produced.</p>
     */
    static final class Row {
        long keep;
        final long floor;
        Row(long keep, long floor) {
            this.keep = keep;
            this.floor = floor;
        }
    }

    /**
     * The adapter that reads a machine's own room - the only code here that touches GregTech's structures.
     *
     * <p><b>Unmeasurable is not empty.</b> A machine that hands its items to a bus of this mod
     * ({@link MTEHatchProjectEBase}) or to GregTech's ME bus ({@link MTEHatchOutputBusME}) stores into the AE network,
     * which has no ceiling this class could read, and an output hatch that is an {@link MTEHatchOutputME} does the same on
     * the fluid side. An empty list means the batch is not delivered into these containers at all, because the controller
     * has its own handler. All three answer {@link #UNKNOWN}, and the batch is then left alone rather than trimmed
     * against a ceiling that does not exist.</p>
     */
    static final class HatchRoom {

        private final MTEMultiBlockBase machine;

        HatchRoom(MTEMultiBlockBase machine) {
            this.machine = machine;
        }

        /**
         * Item units the bus list can still take: per slot, the room up to the smaller of the bus's stack limit and the
         * stack's own maximum size.
         *
         * <p>This is an upper bound, because a slot holding one item cannot take another item's stack while this counts
         * that slot's room as if it could. Erring upwards is the safe direction: the gate then trims too little rather
         * than too much, and too little is exactly the behaviour every batch had before this class existed.</p>
         */
        long items() {
            if (machine == null || machine.mOutputBusses == null || machine.mOutputBusses.isEmpty()) return UNKNOWN;
            long room = 0;
            for (MTEHatchOutputBus bus : machine.mOutputBusses) {
                if (bus == null) continue;
                if (bus instanceof MTEHatchProjectEBase || bus instanceof MTEHatchOutputBusME) return UNKNOWN;
                final int limit = bus.getInventoryStackLimit();
                for (int slot = 0; slot < bus.getSizeInventory(); slot++) {
                    final ItemStack held = bus.getStackInSlot(slot);
                    if (held == null) {
                        room += limit;
                        continue;
                    }
                    final long top = Math.min(limit, held.getMaxStackSize());
                    if (top > held.stackSize) room += top - held.stackSize;
                }
            }
            return room;
        }

        /** Fluid room in milli-buckets: {@code getCapacity() - getFluidAmount()} of every output hatch. */
        long fluids() {
            if (machine == null || machine.mOutputHatches == null || machine.mOutputHatches.isEmpty()) return UNKNOWN;
            long room = 0;
            for (MTEHatchOutput hatch : machine.mOutputHatches) {
                if (hatch == null) continue;
                if (hatch instanceof MTEHatchOutputME) return UNKNOWN;
                final int capacity = hatch.getCapacity();
                if (capacity <= 0) return UNKNOWN;
                final int held = hatch.getFluidAmount();
                if (held < capacity) room += capacity - held;
            }
            return room;
        }
    }

    /**
     * The un-amplified amount of every identity in {@code original}, keyed exactly as the amplified rows are keyed.
     *
     * <p>A {@link List} of the item's identity, its damage and its tag is the same merge
     * {@link PeSpectralOutputs} performs, so a row of the amplified array finds its own floor; two stacks of the same
     * item with an equal tag are one key, which is what makes the floor "the amount the recipe produced for this
     * identity" rather than "the amount of one stack of it".</p>
     */
    private static Map<List<Object>, Long> itemFloors(ItemStack[] original) {
        final Map<List<Object>, Long> floors = new HashMap<>();
        if (original == null) return floors;
        for (ItemStack stack : original) {
            if (stack == null || stack.stackSize <= 0) continue;
            final List<Object> key = itemKey(stack);
            final Long old = floors.get(key);
            floors.put(key,
                old == null ? Long.valueOf(stack.stackSize) : Long.valueOf(old.longValue() + stack.stackSize));
        }
        return floors;
    }

    /** The fluid counterpart of {@link #itemFloors}: fluid identity and tag. */
    private static Map<List<Object>, Long> fluidFloors(FluidStack[] original) {
        final Map<List<Object>, Long> floors = new HashMap<>();
        if (original == null) return floors;
        for (FluidStack stack : original) {
            if (stack == null || stack.amount <= 0) continue;
            final List<Object> key = fluidKey(stack);
            final Long old = floors.get(key);
            floors.put(key, old == null ? Long.valueOf(stack.amount) : Long.valueOf(old.longValue() + stack.amount));
        }
        return floors;
    }

    private static List<Object> itemKey(ItemStack stack) {
        return Arrays.<Object>asList(stack.getItem(), Integer.valueOf(stack.getItemDamage()), stack.getTagCompound());
    }

    private static List<Object> fluidKey(FluidStack stack) {
        return Arrays.<Object>asList(stack.getFluid(), stack.tag);
    }

    /**
     * Consumes a row's floor out of the budget of its identity and builds the row.
     *
     * <p>A row wider than what is left of the budget takes the rest and later rows of the same identity get one unit
     * each, which is how a split row of more than an {@code int} is trimmed from its tail instead of its head.</p>
     */
    private static Row rowOf(List<Object> key, long amount, Map<List<Object>, Long> floors) {
        final Long left = floors.get(key);
        if (left == null || left.longValue() <= 0) return new Row(amount, 1);
        final long floor = Math.min(amount, left.longValue());
        floors.put(key, Long.valueOf(left.longValue() - floor));
        return new Row(amount, floor);
    }

    private static long itemAmount(ItemStack[] stacks) {
        long total = 0;
        for (ItemStack stack : stacks) {
            if (stack != null && stack.stackSize > 0) total += stack.stackSize;
        }
        return total;
    }

    private static long fluidAmount(FluidStack[] stacks) {
        long total = 0;
        for (FluidStack stack : stacks) {
            if (stack != null && stack.amount > 0) total += stack.amount;
        }
        return total;
    }

    /**
     * One line naming the machine, the channel and the amounts, and only while {@code gt_hatch.cfg: debug} is on.
     *
     * <p>Guarded twice on purpose: {@link GTHatchConfig#debug()} keeps the whole path at one {@code boolean} read for a
     * server that did not ask for it, and {@link PEDiagnostics#mark} is the only channel this integration may print
     * through during a start.</p>
     */
    private static void pe$report(MTEMultiBlockBase machine, String channel, long before, long after, long room) {
        if (!GTHatchConfig.debug()) return;
        PEDiagnostics.mark("spectral space gate: " + machine.getClass()
            .getSimpleName() + " " + channel + " " + before + " -> " + after + " (room " + room + ")");
    }
}
