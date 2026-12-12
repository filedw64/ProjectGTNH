package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import appeng.api.config.Actionable;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEItemStack;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.util.Platform;
import moze_intel.projecte.utils.PELogger;

/**
 * W65: the physical side of an NC ("not consumed") input, for the two pattern hosts that carry their own recipe
 * engine instead of standing next to one of our interfaces.
 *
 * <p>Why the item has to be <b>in the host</b>, and why it has to be a manual slot, is decided by GregTech's two
 * reading of a pattern, not by this class:</p>
 * <ul>
 * <li><b>The search</b> reads {@code IDualInputInventoryWithPattern.getPatternInputs()}
 * (gregtech/api/logic/ProcessingLogic.java:157-160 hands its item list to the recipe map). Both hosts build that list
 * from their manual slots: {@code MTEHatchCraftingInputME$PatternSlot.getPatternInputs} starts from
 * {@code parentMTE.getSharedItems()} (GT .../MTEHatchCraftingInputME.java:235) and
 * {@code SuperCraftingInputHatchME$PatternSlot.getPatternInputs} adds both {@code getSharedItems()} and the per
 * pattern manual inventory (SNL .../SuperCraftingInputHatchME.java:293-294, added at :300 and :315).</li>
 * <li><b>The execution</b> re-checks the recipe against the items the machine actually holds:
 * {@code MTEMultiBlockBase.doCheckRecipe} sets {@code sharedItems + slot.getItemInputs()}
 * (gregtech/api/metatileentity/implementations/MTEMultiBlockBase.java:1055) and {@code ProcessingLogic.process}
 * asks {@code maxParallelCalculatedByInputs(1, inputFluids, inputItems)} (:390). A zero cost ingredient is
 * <b>not</b> consumed (GTRecipe.consumeInput, :523 only runs while {@code remainingCost > 0}) but it <b>must be
 * present</b>: :586-589 rejects a provided list shorter than the recipe's, and :612-614 rejects the recipe when
 * {@code providedAmount == 0} for a cost zero entry. An NC entry that only exists in the pattern - which is what
 * {@link NCPatternDetails#getInputs()} does, it nulls them out (:73-91) - is therefore invisible here, and the
 * recipe never runs.</li>
 * </ul>
 * <p>Both hosts say the same thing about where such an item is expected to live: {@code IDualInputHatch.getSharedItems}
 * is documented as "commonly, in the extra or manual slots, providing like Molds" (IDualInputHatch.java:28-33) and
 * GT's own manual slots carry the comment "mInventory is used for storing patterns, circuit and manual slot (typically
 * NC items)" (MTEHatchCraftingInputME.java:419). So this class moves the item there and back - no pattern change, no
 * interface lease, and nothing written into the pattern itself.</p>
 *
 * <p>Four properties are deliberate:</p>
 * <ul>
 * <li><b>The write bypasses {@code allowPutStack}, on purpose.</b> Both hosts answer false for every slot
 * (MTEHatchCraftingInputME.java:831-835, SuperCraftingInputHatchME.java:939-943), which is why an AE interface can
 * never push a catalyst into them; the placement therefore writes the slot directly. {@code IInventory} is the path
 * that skips the put rule: {@code BaseMetaTileEntity.setInventorySlotContents} forwards to the machine
 * (BaseMetaTileEntity.java:831-835), and both hosts only treat a slot below {@code MAX_PATTERN_COUNT} as a pattern
 * (MTEHatchCraftingInputME.java:1220-1226, SuperCraftingInputHatchME.java:1433-1439), so a manual slot write fires
 * no {@code onPatternChange}, no refund and no pattern reparse.</li>
 * <li><b>Nothing is placed unless the network can hand out a copy.</b> The SIMULATE extraction runs before the first
 * real one and a null answer makes {@link #place} return false, which the host mixin turns into a refused
 * {@code pushPattern} - the CPU then retries instead of starting a recipe whose catalyst is missing. That SIMULATE is
 * skipped while {@link #AVAILABILITY_TICKS} still vouches for the item; the real extraction below it is what decides
 * either way, so the cache can only ever save a round trip, never make a placement succeed that would otherwise
 * fail.</li>
 * <li><b>An item is taken back on one of two conditions, and a failed return leaves it in the slot.</b> Either no
 * pattern that owns its slots wants it any more (the push of a different NC set, or the pattern left the host), or the
 * batch it was borrowed for is over (W67, {@link #tick}: every installed pattern that needs it has its recipe slot
 * empty, for {@link #FINISH_IDLE_TICKS}). Removal is what the caller asked for - one catalyst shared by several
 * machines - so the recall cannot be allowed to delete anything the network refuses.</li>
 * <li><b>A host may keep its copies, and the lease then costs nothing per push.</b> {@link Host#pe$ncSticky()} is a
 * default method that answers {@code false}, so the two shared-slot hosts above keep their one-second recall exactly;
 * a host whose slots belong to one pattern each answers {@code true} and keeps a copy while its own pattern stays
 * installed and fed, gives it back the moment that pattern is replaced or removed ({@link #tick} skips the placement
 * guard for that case), and hands several copies of the same item back in <b>one</b> inject ({@link #recallAll}). A
 * successful extraction is also remembered for {@link #AVAILABILITY_TICKS}, so a repeated placement of the same
 * catalyst skips the simulate round trip. All three are observable in the {@code [PEPattern] lease:} debug line.</li>
 * </ul>
 * <p>The ledger is the host's own tag ({@link #LEDGER_KEY}), written through the host's {@code saveNBTData} /
 * {@code loadNBTData}. It records what was placed, where and when; a record never owns an item, it only names one, so
 * a lost record degrades to "the item stays in the slot" rather than to a lost item.</p>
 */
public final class NcSlotLease {

    /** Key of the ledger in the host's own tag; does not collide with GregTech's "internalInventory"/"pattern". */
    public static final String LEDGER_KEY = "peNcSlotLease";

    /** How often the host looks at its ledger, in ticks: 20 = once a second. */
    public static final int RECALL_INTERVAL_TICKS = 20;

    /**
     * Age a placement needs before the recall may touch it, in ticks: 200 = 10 seconds. The hatch refreshes its
     * pattern list on the same tick it accepts a push, so a freshly placed item must not be judged against a list
     * that has not seen its pattern yet.
     */
    public static final int PLACE_GUARD_TICKS = 200;

    /**
     * How long a placement must look finished before its item is taken back, in ticks: 20 = one second - the same
     * value and the same reasoning as {@code PE$NC_GROUP_IDLE_TICKS} on the GT host
     * ({@code GtCraftingInputNcMixin}).
     *
     * <p>A recipe slot goes empty as soon as the machine has taken everything the CPU pushed, and the CPU only pushes
     * the next batch when the machine is ready for it, so one empty reading is not a finished recipe - it may be the
     * gap between two batches of the same job. One second outlasts that gap and is still short enough that the slot is
     * free by the time the player looks. A recipe that is re-fed after the recall simply borrows the item again, and
     * {@link #PLACE_GUARD_TICKS} bounds that from happening more than once per ten seconds per record.</p>
     *
     * <p>This is the default only: a host that answers {@link Host#pe$ncSticky()} sees its own
     * {@link Host#pe$ncIdleTicks()} here instead, because a copy that no other pattern can take is worth keeping across
     * a longer silence than one shared between every pattern on the machine.</p>
     */
    public static final int FINISH_IDLE_TICKS = 20;

    /** Records kept. A dropped record loses tracking, never the item, which stays in its slot. */
    public static final int LEDGER_MAX = 64;

    /** Spacing between two attempts on one record, in ticks: 100 = 5 seconds. */
    public static final int RETRY_TICKS = 100;

    /**
     * How long a successful extraction stays believable, in ticks: 100 = five seconds.
     *
     * <p>A push asks the network for every not-consumed entry of its pattern, and the same catalyst is what several
     * patterns of one machine usually want, so the SIMULATE answered "yes" a few seconds ago is still the answer now.
     * Trusting it for a while turns the per-push round trip into one {@link IMEInventory#extractItems} (MODULATE) per
     * copy actually placed. The trust is only used to skip the SIMULATE, never the extraction itself, so a stale entry
     * can only cost a refused push, which is the answer the extraction gives anyway.</p>
     */
    public static final int AVAILABILITY_TICKS = 100;

    /** Records kept in the availability cache; it is a hint, so dropping entries only costs one round trip. */
    public static final int AVAILABILITY_MAX = 256;

    /**
     * The crafting CPU whose {@code pushPattern} call is running on this thread, or null.
     *
     * <p>A pattern host has no pointer to the CPU that pushes into it - the push arrives through
     * {@code ICraftingMedium}, one call, no owner. The CPU side does know, so the one redirect that wraps that call
     * ({@code CraftingClusterMixin#pe$pushPublishing}, on
     * {@code CraftingCPUCluster.executeCrafting} :868 {@code medium.pushPattern(details, craftingInventory)}) publishes
     * itself here for the duration of the call and clears it in a {@code finally}. Thread local because the value is
     * only ever meaningful inside that call; leaving it set would let a later, unrelated push cancel the wrong CPU.</p>
     *
     * <p>Used for exactly one decision: a push this feature refuses <b>because the manual slots can never satisfy it</b>
     * takes the whole crafting job with it. Without the CPU the host can only refuse the push and say so.</p>
     */
    private static final ThreadLocal<CraftingCPUCluster> PUSHING = new ThreadLocal<>();

    /** Publishes the CPU that is about to call {@code pushPattern} on the current thread. */
    public static void beginPush(CraftingCPUCluster cpu) {
        PUSHING.set(cpu);
    }

    /** Clears the publication; always called from a {@code finally}, see {@link #PUSHING}. */
    public static void endPush() {
        PUSHING.remove();
    }

    /** The CPU of the push running on this thread, or null when this is not a crafting CPU push. */
    public static CraftingCPUCluster pushingCpu() {
        return PUSHING.get();
    }

    /**
     * What a host (a pattern hatch) exposes so this component can reach its slots without a mixin type.
     *
     * <p>Every method is answered by the host mixin, which is where the host's own slot arithmetic lives: this class
     * never assumes a layout.</p>
     */
    public interface Host {

        /** The machine's own inventory, as the tile entity sees it (read and written through {@code IInventory}). */
        IInventory pe$ncContainer();

        /** The manual slots that belong to that pattern, as absolute inventory indices; empty when there are none. */
        int[] pe$ncSlots(ICraftingPatternDetails details);

        /** The patterns installed right now, in no particular order. */
        List<ICraftingPatternDetails> pe$ncPatterns();

        /** The network's item storage, or null when the host is not connected. */
        IMEInventory<IAEItemStack> pe$ncNetwork();

        /** The action source of this host, for the network extraction and injection. */
        BaseActionSource pe$ncSource();

        /** Whether those manual slots are seen by every installed pattern (true) or only by one (false). */
        boolean pe$ncSharedSlots();

        /**
         * Whether the slots of that pattern are allowed to carry that set of not-consumed items at all.
         *
         * <p>On a host whose manual slots are shared by every pattern, this is the serialisation gate: the only safe
         * set is one every installed pattern agrees with, because anything else would let pattern A's catalyst take
         * part in pattern B's recipe search.</p>
         */
        boolean pe$ncMayPlace(IAEItemStack[] wanted);

        /** Whether the slots this record was placed in still belong to a pattern that wants that item. */
        boolean pe$ncStillNeeded(int slot, IAEItemStack item);

        /**
         * Whether an installed pattern that needs that item still has a batch in flight, i.e. its own recipe slot is
         * not empty.
         *
         * <p>The signal {@code NcSlotLease#tick} uses for "the batch behind this record is over", and the answer it gives
         * is the one its machine actually reports: GT's {@code PatternSlot.isItemEmpty()}
         * (MTEHatchCraftingInputME.java:200-203), SNL's {@code PatternSlot.itemInventory}
         * (SuperCraftingInputHatchME.java:143) - deliberately <b>not</b> SNL's {@code isItemEmpty()} (:253-256), which
         * also counts the per-pattern manual slots (:242-251), i.e. the very region this feature fills, so it is false
         * for as long as a lease is alive.</p>
         *
         * <p>Asked for every installed pattern that needs the item, not only for the one the record came from: GT
         * shares one set of nine manual slots between all installed patterns, so a record may only leave when none of
         * the patterns that want it is being fed; SNL has nine slots per pattern, and the wider question costs nothing
         * there while it keeps the recall from racing a sibling recipe that still needs the same item.</p>
         */
        boolean pe$ncBusy(IAEItemStack item);

        /** Drops the recipe cache of every installed pattern, so the next check sees the new slots. */
        void pe$ncInvalidate();

        /** World time of the host's dimension, or 0 when it has no world. */
        long pe$ncNow();

        /**
         * Whether a copy may stay in its slot for as long as the pattern that wants it is installed, instead of being
         * taken back every time the batch behind it goes quiet.
         *
         * <p>Default {@code false} on purpose: the two hosts this component was written for put the copy into slots the
         * player shares with everything else on the machine ({@code MTEHatchCraftingInputME}'s nine manual slots,
         * {@code SuperCraftingInputHatchME}'s nine per pattern), so for them one quiet second is the right answer and
         * nothing about their recall timing may change. A host whose slots belong to one pattern alone - the ProjectE
         * pattern input bus - answers {@code true} and keeps its copies across the gaps between batches; that is what
         * removes the per-job borrow/give-back churn, and it is safe there because no second pattern can ever occupy
         * those slots.</p>
         *
         * <p>Sticky changes three things and nothing else: the quiet threshold becomes
         * {@link NcSlotLease.Host#pe$ncIdleTicks()}, a record whose pattern stops wanting it is given back
         * <em>without</em> the placement guard (the duplicate occupancy window shrinks to one poll), and
         * {@code recallUnwanted} no longer takes another pattern's copy away when a different pattern is pushed.</p>
         */
        default boolean pe$ncSticky() {
            return false;
        }

        /**
         * The not-consumed entries {@link #place} has to put into slots for that pattern.
         *
         * <p>Answered by the host rather than read from the pattern directly, because a host may serve some entries
         * without a slot at all: the ProjectE pattern bus carries an integrated circuit as a per pattern configuration
         * and must not spend one of its nine slots on it (see {@code MTEHatchPatternInputPort.PatternSlot}). The
         * default is the pattern's own list, i.e. every host that does not override this places exactly what it placed
         * before.</p>
         */
        default IAEItemStack[] pe$ncWanted(ICraftingPatternDetails details) {
            return wantedOf(details);
        }

        /**
         * How long a placement must look finished before its copy is taken back, in ticks.
         *
         * <p>Default {@link NcSlotLease#FINISH_IDLE_TICKS}: the one second both shared-slot hosts have always used.</p>
         */
        default int pe$ncIdleTicks() {
            return FINISH_IDLE_TICKS;
        }

        /** How long a successful extraction is trusted without a second look at the network, in ticks. */
        default int pe$ncAvailabilityTicks() {
            return AVAILABILITY_TICKS;
        }
    }

    /** A host's pattern slot, in the two host independent terms this class needs (implemented by the slot mixin). */
    public interface SlotOwner {

        /** The pattern that slot holds. */
        ICraftingPatternDetails pe$ncPattern();

        /** Index of that pattern slot inside its host; the host turns it into manual slot indices. */
        int pe$ncSlotIndex();
    }

    /** One placement: which item, which slot, and what the recall has to know about it. */
    private static final class Entry {

        private final IAEItemStack item;
        private final int slot;
        private long time;
        private long nextAttempt;

        /**
         * World time this record was first seen with nothing in flight, or 0 when it has not been seen that way yet.
         * Not persisted: after a restart the debounce below simply starts over, which costs one more second and cannot
         * turn into a wrong answer.
         */
        private long quiet;

        private Entry(IAEItemStack item, int slot, long time) {
            this.item = item;
            this.slot = slot;
            this.time = time;
        }
    }

    /**
     * Identity of an item in the availability cache, with the same notion of "the same item" the ledger and the slots
     * use ({@link Platform#isSameItemPrecise}: item, damage and NBT).
     *
     * <p>The hash names the item instance and the damage only, so two stacks that differ in NBT share a bucket and are
     * separated by {@link #equals} - cheaper than hashing a whole pattern tag on every placement, and a collision only
     * costs one comparison.</p>
     */
    private static final class ItemKey {

        private final ItemStack stack;

        private ItemKey(ItemStack stack) {
            this.stack = stack;
        }

        /** The key of that stack, or null when the stack cannot name an item. */
        private static ItemKey of(ItemStack stack) {
            return stack == null || stack.getItem() == null ? null : new ItemKey(stack);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof ItemKey && Platform.isSameItemPrecise(stack, ((ItemKey) other).stack);
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(stack.getItem()) * 31 + stack.getItemDamage();
        }
    }

    private List<Entry> ledger;
    private long lastPoll;

    /**
     * Items the network is known to hold a copy of until the listed world time; see {@link #AVAILABILITY_TICKS}.
     *
     * <p>Written after every successful extraction and read before the SIMULATE of the next placement, so a second
     * pattern wanting the same catalyst costs one MODULATE round trip instead of two. Transient by design: it is a hint
     * about the network, not a record of anything this host owns, so it is not persisted and losing it costs exactly
     * one SIMULATE per item.</p>
     */
    private Map<ItemKey, Long> available;

    /** Copies actually taken out of the network; the debug line of the pattern bus reports them. */
    private long placedCount;
    /** Records given back, i.e. one per copy returned (a merged recall counts every record it settled). */
    private long recalledCount;
    /** Placements whose SIMULATE was skipped because the availability cache still vouched for the item. */
    private long skippedCount;

    /** Copies placed since this component was created; a monotonic count, not a rate. */
    public long pe$placedCount() {
        return placedCount;
    }

    /** Records given back since this component was created. */
    public long pe$recalledCount() {
        return recalledCount;
    }

    /** Network round trips the availability cache skipped since this component was created. */
    public long pe$skippedCount() {
        return skippedCount;
    }

    /**
     * Puts every not-consumed entry of that pattern into its manual slots.
     *
     * @return false only when the network cannot hand out a copy, i.e. when the caller should refuse the push
     */
    public boolean place(ICraftingPatternDetails details, Host host) {
        if (host == null) return true;
        // The host decides what really has to sit in a slot: the ProjectE pattern bus serves its integrated circuit
        // without one, so no copy of it is leased at all. The pattern item itself is only ever read, never rewritten.
        final IAEItemStack[] wanted = host.pe$ncWanted(details);
        if (wanted.length == 0) return true;
        final int[] slots = host.pe$ncSlots(details);
        if (slots == null || slots.length < wanted.length) {
            // Not an error of the push: the host simply has fewer manual slots than the pattern has catalysts. The
            // recipe will fail its own input check, which is the same answer the player would get by hand.
            PELogger.getLogger().warn("No room for " + wanted.length
                    + " not-consumed input(s): the pattern host offers " + (slots == null ? 0 : slots.length)
                    + " manual slot(s)");
            return true;
        }
        if (!host.pe$ncMayPlace(wanted)) return true;
        final IInventory container = host.pe$ncContainer();
        final IMEInventory<IAEItemStack> net = host.pe$ncNetwork();
        if (container == null || net == null) return true;
        final BaseActionSource source = host.pe$ncSource();
        final long now = host.pe$ncNow();
        recallUnwanted(wanted, host, container);
        boolean changed = false;
        for (IAEItemStack entry : wanted) {
            if (held(container, slots, entry) >= 0) continue;
            final int free = empty(container, slots);
            if (free < 0) {
                PELogger.getLogger().warn("Not-consumed input " + name(entry) + " has no free manual slot left");
                break;
            }
            // One round trip instead of two while the cache still vouches for the item; the extraction below is what
            // actually decides, so a stale entry can never place something the network does not have.
            if (!vouched(entry, now) && net.extractItems(entry.copy(), Actionable.SIMULATE, source) == null) {
                return false;
            }
            final IAEItemStack taken = net.extractItems(entry.copy(), Actionable.MODULATE, source);
            if (taken == null) {
                forget(entry);
                return false;
            }
            final ItemStack stack = taken.getItemStack();
            if (stack == null) {
                forget(entry);
                return false;
            }
            container.setInventorySlotContents(free, stack);
            record(entry, free, now);
            remember(entry, host, now);
            placedCount++;
            changed = true;
        }
        if (changed) host.pe$ncInvalidate();
        return true;
    }

    /** One recall pass; called from the host's own tick, so no scheduler and no thread check is needed here. */
    public void tick(Host host) {
        if (ledger == null || ledger.isEmpty() || host == null) return;
        final long now = host.pe$ncNow();
        if (now == 0) return;
        if (lastPoll != 0 && now - lastPoll < RECALL_INTERVAL_TICKS) return;
        lastPoll = now;
        final IInventory container = host.pe$ncContainer();
        if (container == null) return;
        final boolean sticky = host.pe$ncSticky();
        final int idle = Math.max(1, host.pe$ncIdleTicks());
        boolean changed = false;
        final List<Entry> due = new ArrayList<>();
        for (Entry entry : new ArrayList<>(ledger)) {
            // A placement on this same tick may have replaced this record (the slot is recorded again with a fresh
            // time) or dropped it. Acting on the copy would then judge the new copy by the old record's age.
            if (!ledger.contains(entry)) continue;
            if (now < entry.nextAttempt) continue;
            final boolean needed = host.pe$ncStillNeeded(entry.slot, entry.item);
            // A sticky host gives the copy back the moment its own pattern stops wanting it, without waiting for the
            // placement guard: that is the whole point of the sticky contract - the copy is kept only while the
            // pattern that wants it is installed, and a replaced pattern must not keep it for ten more seconds. Every
            // other host keeps the guard unchanged.
            if (now - entry.time < PLACE_GUARD_TICKS && !(sticky && !needed)) continue;
            if (needed && !finished(entry, host, now, idle)) continue;
            entry.nextAttempt = now + RETRY_TICKS;
            due.add(entry);
        }
        if (!due.isEmpty()) {
            final List<Entry> settled = recallAll(due, host, container);
            if (!settled.isEmpty()) {
                ledger.removeAll(settled);
                recalledCount += settled.size();
                changed = true;
            }
        }
        if (changed) host.pe$ncInvalidate();
    }

    /**
     * W67: whether the batch this record was borrowed for is over, i.e. whether every installed pattern that needs the
     * item has had nothing in flight for {@code idleTicks} - {@link #FINISH_IDLE_TICKS} (one second) on every host that
     * does not override {@link Host#pe$ncIdleTicks()}, twenty seconds on the sticky one.
     *
     * <p>Two readings are not enough, hence the third state between them: <b>busy</b> (something is in a recipe slot)
     * resets the clock, <b>quiet for less than the debounce</b> arms it and refuses, <b>quiet for the debounce</b>
     * allows the recall. Both non-final answers return false, so an unreadable or unknown state keeps the item where
     * it is - the same conservative branch the placement guard already takes.</p>
     *
     * <p>This is a judgement about the <b>batch</b>, not about the pattern: the pattern may stay installed and be
     * pushed again at any time, and {@link #place} then borrows the item back from the network. What the test refuses
     * to do is take the item away from a pattern that is still being fed, which is why it asks about every pattern
     * that needs the item rather than about the one that happened to place it.</p>
     */
    private boolean finished(Entry entry, Host host, long now, int idleTicks) {
        if (host.pe$ncBusy(entry.item)) {
            entry.quiet = 0;
            return false;
        }
        if (entry.quiet == 0) {
            entry.quiet = now;
            return false;
        }
        return now - entry.quiet >= idleTicks;
    }

    /**
     * Gives back every placement whose item is not part of what this push wants.
     *
     * <p>On a sticky host this is narrowed by one question before the copy is taken: does the pattern that owns the
     * slots still want it? A host with one slot region per pattern answers that per pattern, so pushing pattern B may
     * not confiscate the catalyst pattern A is still using - which is exactly the churn the sticky contract exists to
     * remove (give back on B's push, borrow again on A's next push). The two shared-slot hosts never ask it, so their
     * behaviour is untouched.</p>
     */
    private void recallUnwanted(IAEItemStack[] wanted, Host host, IInventory container) {
        if (ledger == null || ledger.isEmpty()) return;
        final boolean sticky = host.pe$ncSticky();
        boolean changed = false;
        for (Entry entry : new ArrayList<>(ledger)) {
            if (wants(wanted, entry.item)) continue;
            if (sticky && host.pe$ncStillNeeded(entry.slot, entry.item)) continue;
            if (recallAll(Collections.singletonList(entry), host, container)
                .size() == 1) {
                ledger.remove(entry);
                recalledCount++;
                changed = true;
            }
        }
        if (changed) host.pe$ncInvalidate();
    }

    /**
     * Hands back a set of records with <b>one inject per item type</b>.
     *
     * <p>Why merged: a machine whose slots belong to one pattern each holds a copy per pattern, so a recall pass over
     * several patterns wanting the same catalyst would put that item into the network once per pattern. One inject of
     * the summed size is the same transfer with a single modification of the network's storage, which is what keeps a
     * recall off the cheap path's cost.</p>
     *
     * <p>Order matters, exactly as it did per record: the item is injected first and the slots are only cleared once the
     * network accepted it, so a refused return leaves the copies where they were instead of swallowing them.</p>
     *
     * @return the records that are settled (given back, or with nothing left to give back); the others stay in the
     *         ledger and are retried after {@link #RETRY_TICKS}
     */
    private List<Entry> recallAll(List<Entry> due, Host host, IInventory container) {
        final List<Entry> settled = new ArrayList<>();
        final Map<ItemKey, List<Entry>> groups = new LinkedHashMap<>();
        for (Entry entry : due) {
            final ItemStack there = container.getStackInSlot(entry.slot);
            // Nothing of ours left, or a different item: both mean this record is done and nothing may be removed.
            if (there == null || !Platform.isSameItemPrecise(there, entry.item.getItemStack())) {
                settled.add(entry);
                continue;
            }
            final ItemKey key = ItemKey.of(entry.item.getItemStack());
            if (key == null) continue;
            List<Entry> group = groups.get(key);
            if (group == null) {
                group = new ArrayList<>();
                groups.put(key, group);
            }
            group.add(entry);
        }
        if (groups.isEmpty()) return settled;
        final IMEInventory<IAEItemStack> net = host.pe$ncNetwork();
        if (net == null) return settled;
        for (List<Entry> group : groups.values()) {
            if (recallGroup(group, net, host, container)) settled.addAll(group);
        }
        return settled;
    }

    /** One inject for one item type: the summed size of every copy that group holds in its slots. */
    private boolean recallGroup(List<Entry> group, IMEInventory<IAEItemStack> net, Host host, IInventory container) {
        long total = 0;
        for (Entry entry : group) {
            final ItemStack there = container.getStackInSlot(entry.slot);
            if (there != null && there.stackSize > 0) total += there.stackSize;
        }
        if (total <= 0) return true;
        final IAEItemStack back = appeng.util.item.AEItemStack.create(group.get(0).item.getItemStack());
        if (back == null) return true;
        back.setStackSize(total);
        final IAEItemStack refused = net.injectItems(back, Actionable.MODULATE, host.pe$ncSource());
        if (refused == null || refused.getStackSize() <= 0) {
            for (Entry entry : group) container.setInventorySlotContents(entry.slot, null);
            return true;
        }
        // The network took part of it: the remainder stays in the first slot of the group, and the other slots are
        // cleared because their contents were counted into that remainder.
        container.setInventorySlotContents(group.get(0).slot, refused.getItemStack());
        for (int i = 1; i < group.size(); i++) container.setInventorySlotContents(group.get(i).slot, null);
        PELogger.getLogger().warn("A not-consumed input could not be returned to the network and stays in its slot: "
                + name(refused));
        return false;
    }

    private void record(IAEItemStack item, int slot, long now) {
        final List<Entry> records = ledger();
        final IAEItemStack kept = item.copy();
        kept.setStackSize(1);
        for (int i = 0; i < records.size(); i++) {
            if (records.get(i).slot == slot) {
                records.set(i, new Entry(kept, slot, now));
                return;
            }
        }
        if (records.size() >= LEDGER_MAX) records.remove(0);
        records.add(new Entry(kept, slot, now));
    }

    private List<Entry> ledger() {
        if (ledger == null) ledger = new ArrayList<>();
        return ledger;
    }

    // ---------------------------------------------------------------- availability cache

    /**
     * Whether the network is known to still hold a copy of that item, i.e. whether the SIMULATE of this placement can
     * be skipped. A miss costs one round trip, so a lost or stale cache is never a correctness problem.
     */
    private boolean vouched(IAEItemStack item, long now) {
        if (available == null || available.isEmpty() || now == 0) return false;
        final ItemKey key = ItemKey.of(item.getItemStack());
        if (key == null) return false;
        final Long until = available.get(key);
        if (until == null) return false;
        if (until.longValue() < now) {
            available.remove(key);
            return false;
        }
        skippedCount++;
        return true;
    }

    /** Remembers that the network handed that item out, for as long as this host lets one extraction be trusted. */
    private void remember(IAEItemStack item, Host host, long now) {
        if (now == 0) return;
        final ItemKey key = ItemKey.of(item.getItemStack());
        if (key == null) return;
        if (available == null) available = new LinkedHashMap<>();
        if (available.size() >= AVAILABILITY_MAX) available.clear();
        available.put(key, Long.valueOf(now + Math.max(0, host.pe$ncAvailabilityTicks())));
    }

    /** Drops the trust in one item after an extraction refused to hand it out. */
    private void forget(IAEItemStack item) {
        if (available == null || available.isEmpty()) return;
        final ItemKey key = ItemKey.of(item == null ? null : item.getItemStack());
        if (key != null) available.remove(key);
    }

    // ---------------------------------------------------------------- tag

    public void writeToNBT(NBTTagCompound tag) {
        if (ledger == null || ledger.isEmpty() || tag == null) return;
        final NBTTagList list = new NBTTagList();
        for (Entry entry : ledger) {
            final ItemStack stack = entry.item.getItemStack();
            if (stack == null) continue;
            final NBTTagCompound record = new NBTTagCompound();
            record.setTag("item", stack.writeToNBT(new NBTTagCompound()));
            record.setInteger("slot", entry.slot);
            record.setLong("time", entry.time);
            list.appendTag(record);
        }
        if (list.tagCount() > 0) tag.setTag(LEDGER_KEY, list);
    }

    public void readFromNBT(NBTTagCompound tag) {
        if (tag == null || !tag.hasKey(LEDGER_KEY)) return;
        final NBTTagList list = tag.getTagList(LEDGER_KEY, 10);
        for (int i = 0; i < list.tagCount(); i++) {
            final NBTTagCompound record = list.getCompoundTagAt(i);
            final ItemStack stack = ItemStack.loadItemStackFromNBT(record.getCompoundTag("item"));
            final int slot = record.getInteger("slot");
            if (stack == null || slot < 0) continue;
            final IAEItemStack item = appeng.util.item.AEItemStack.create(stack);
            if (item == null) continue;
            item.setStackSize(1);
            ledger().add(new Entry(item, slot, record.getLong("time")));
        }
    }

    // ---------------------------------------------------------------- helpers

    /** The not-consumed entries of that pattern, each at one item; empty for any other pattern. */
    public static IAEItemStack[] wantedOf(ICraftingPatternDetails details) {
        if (!(details instanceof NCPatternDetails)) return new IAEItemStack[0];
        final IAEItemStack[] wanted = ((NCPatternDetails) details).ncInputs();
        return wanted == null ? new IAEItemStack[0] : wanted;
    }

    /** First slot of that range holding that item, or -1. */
    private static int held(IInventory container, int[] slots, IAEItemStack wanted) {
        final ItemStack target = wanted.getItemStack();
        if (target == null) return -1;
        for (int slot : slots) {
            final ItemStack there = container.getStackInSlot(slot);
            if (there != null && Platform.isSameItemPrecise(there, target)) return slot;
        }
        return -1;
    }

    /** First empty slot of that range, or -1. */
    private static int empty(IInventory container, int[] slots) {
        for (int slot : slots) {
            if (container.getStackInSlot(slot) == null) return slot;
        }
        return -1;
    }

    /** Whether that NC set contains that item, identity precise ({@code Platform.isSameItemPrecise}). */
    public static boolean wants(IAEItemStack[] wanted, IAEItemStack item) {
        final ItemStack target = item.getItemStack();
        if (target == null) return false;
        for (IAEItemStack entry : wanted) {
            final ItemStack other = entry == null ? null : entry.getItemStack();
            if (other != null && Platform.isSameItemPrecise(other, target)) return true;
        }
        return false;
    }

    /** True when both sides name the same items, whatever their order and size. */
    public static boolean sameItems(IAEItemStack[] wanted, List<IAEItemStack> other) {
        if (other.size() != wanted.length) return false;
        final List<IAEItemStack> left = new ArrayList<>(other);
        for (IAEItemStack entry : wanted) {
            final ItemStack target = entry.getItemStack();
            boolean found = false;
            for (int i = 0; i < left.size(); i++) {
                final ItemStack candidate = left.get(i).getItemStack();
                if (candidate != null && target != null && Platform.isSameItemPrecise(candidate, target)) {
                    left.remove(i);
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        return true;
    }

    private static String name(IAEItemStack item) {
        final ItemStack stack = item == null ? null : item.getItemStack();
        return stack == null ? "?" : stack.getDisplayName();
    }
}
