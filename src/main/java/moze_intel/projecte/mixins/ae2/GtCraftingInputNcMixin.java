package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.World;

import appeng.api.config.Actionable;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEItemStack;
import appeng.me.GridAccessException;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.util.Platform;
import appeng.util.item.AEItemStack;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.common.tileentities.machines.MTEHatchCraftingInputME;
import moze_intel.projecte.integration.ae2.NcSlotLease;
import moze_intel.projecte.utils.PELogger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * W65/W66: gives GregTech's ME Crafting Input Bus the physical half of a not-consumed ("NC") input, under a three state
 * policy instead of the "every installed pattern must agree" veto W65 had.
 *
 * <p>Target: {@code gregtech/common/tileentities/machines/MTEHatchCraftingInputME.java}, 36 pattern slots
 * (:420-433) plus nine manual slots at {@code SLOT_MANUAL_START = SLOT_CIRCUIT + 1} (:421-424). GT documents those
 * nine as the place a not-consumed ingredient is meant to sit: "mInventory is used for storing patterns, circuit and
 * manual slot (typically NC items)" (:419), and they are exactly what {@code getSharedItems} (:974-978) hands to every
 * pattern's recipe search (:235) and to the machine's execution-time input check
 * (MTEMultiBlockBase.java:1055). GT already treats a zero cost recipe entry as "must be present, never consumed"
 * (GTRecipe.java:523, :586-589, :608-614), so the only missing piece is the item in the slot.</p>
 *
 * <p>The class is written as a {@code value} mixin because GT is a compile time dependency of this project
 * ({@code dependencies.gradle:43}, {@code compileOnly GT5-Unofficial:5.09.51.482}) and the pattern slot type is
 * public, so the target, the slots and every API used here are checked by javac. SNL, whose host is not a dependency,
 * is the one that needs the {@code targets} string form - see {@code SnlCraftingInputNcMixin}, which is untouched by
 * W66: the three states below are decided here, not in {@link NcSlotLease}.</p>
 *
 * <p><b>The three states, for the pattern {@code P} being pushed:</b></p>
 * <ol>
 * <li><b>Satisfied - degrade.</b> The nine manual slots already hold every NC item P needs (identity precise: item +
 * damage + NBT, {@code appeng/util/Platform.java:1059-1061} = {@code isSameItem} :1642-1644 + {@code sameStackStags}
 * :386-416). P then behaves exactly like an ordinary encoded pattern: nothing is placed, nothing is recorded, and P is
 * never looked at again ({@link #pe$ncDecided}). The decision is taken once, when the pattern enters the bus
 * ({@link #pe$ncPatternChanged}); if the player later takes the item out the conclusion stays stale on purpose - the
 * machine then simply does not match, which is the same answer the player gets by hand, and re-deciding every push is
 * exactly what the user ruled out. Nothing is persisted: after a restart {@link #pe$ncDecideInstalled} runs again from
 * {@code loadNBTData}, which is the next closest thing to "the pattern was put in".</li>
 * <li><b>Empty manual slots - we manage them.</b> All installed NC patterns are grouped by the identity multiset of
 * their {@code ncInputs()} (same set = same group, so they can never feed each other's recipe). The slots carry one
 * group at a time; a pattern of another group is <b>refused</b> ({@code pushPattern} returns false, AE2 just retries the
 * next tick, CraftingCPUCluster.java:943-951 puts the table items back and :959-963 drops the task for this tick)
 * until the current group is finished, and only then are its items swapped for the new group's.
 * {@code medium.isBusy()} is not a signal (GT returns false unconditionally, :1093-1095), so "finished" is
 * {@link #pe$ncGroupDone}: no push for that group for {@link #PE$NC_GROUP_IDLE_TICKS} <b>and</b> every pattern slot of
 * that group reports {@code PatternSlot.isItemEmpty()} (:200-203, i.e. GT took everything it was handed). If that
 * cannot be established the swap never happens - the conservative branch the user asked for.</li>
 * <li><b>Manual slots carry something we cannot account for - cancel.</b> The slots are not empty, do not satisfy P,
 * and are not our group (player items, or the swap is refused by the network), so this push can never be satisfied by
 * waiting. The push is refused and the crafting job is cancelled, together with one chat line naming the bus, the
 * missing items and the fix.</li>
 * </ol>
 *
 * <p><b>The cancel is deferred by one tick on purpose.</b> {@code pushPattern} runs inside
 * {@code CraftingCPUCluster.executeCrafting}'s own task loop (CraftingCPUCluster.java:745-750, the push at :868), and
 * {@code CraftingCPUCluster.cancel()} (:641-674) clears that job's {@code tasks} (:655) and refunds its accounting.
 * Doing that from inside the loop would leave the loop pushing further recipes of a job that no longer exists. The CPU
 * is published for the duration of the push by {@code CraftingClusterMixin#pe$pushPublishing} through
 * {@link NcSlotLease#pushingCpu()}, stashed in {@link #pe$ncCancelPending}, and cancelled from the host's own tick -
 * the same thing AE2's GUI does when a player cancels a job (ContainerCraftingCPU.java:56, :129-134). No CPU
 * publication (a push from anywhere else) degrades to "refuse and tell the player".</p>
 *
 * <p><b>W67 - the lease ends when the batch ends, not only when the pattern leaves.</b> Until W67 the only recall was
 * "no installed pattern wants this item any more", which never fires while the pattern stays in the bus - the catalyst
 * of a finished job kept occupying one of the nine manual slots, and a second job needing a different group could not
 * start until the player emptied the slots by hand. The recall now also runs when the item is still wanted but every
 * pattern that wants it has an empty recipe slot for {@code NcSlotLease.FINISH_IDLE_TICKS}
 * ({@link #pe$ncBusy} here supplies the signal; {@code NcSlotLease#finished} the debounce). The pattern stays
 * installed and is served again by the next push, which simply borrows the item back.</p>
 *
 * <p>Four hooks, each on a method of the target class itself:</p>
 * <ul>
 * <li>{@code pushPattern} (:1073-1090): the moment the CPU hands this hatch a pattern to run. Placing here means the
 * catalyst is in its slot before the machine checks the recipe for the first time.</li>
 * <li>{@code onPatternChange} (:941-971): a pattern came in or went out; the one place the "satisfied" conclusion is
 * taken.</li>
 * <li>{@code onPostTick} (:488-500): the recall pass and the deferred cancel, on the tick the host already gets,
 * server side only.</li>
 * <li>{@code saveNBTData} (:690) and {@code loadNBTData} (:712): the ledger, appended under its own key, so a restart
 * does not turn a placed catalyst into an untracked player item.</li>
 * </ul>
 */
@Mixin(value = MTEHatchCraftingInputME.class, remap = false)
public abstract class GtCraftingInputNcMixin implements NcSlotLease.Host {

    /**
     * Nine manual slots per hatch (MTEHatchCraftingInputME.java:421 {@code SLOT_MANUAL_SIZE = 9}).
     *
     * <p>Hard coded rather than shadowed: the constant is private and javac would inline it into this class anyway,
     * so a {@code @Shadow} would only copy today's value into our bytecode while looking like it reads GT's.
     * {@link #pe$ncSlots} derives the first index from the public {@code getCircuitSlot()} (:837-840) and the size
     * from here, and validates the result against the inventory size, so a GT that ever changes either number fails
     * visibly (no slots) instead of writing into a pattern slot.</p>
     */
    private static final int PE$GT_MANUAL_SLOTS = 9;

    private static final int[] PE$NO_SLOTS = new int[0];
    private static final IAEItemStack[] PE$NO_ITEMS = new IAEItemStack[0];

    /** Who the nine manual slots belong to right now; see {@link #pe$ncManualState}. */
    private static final int PE$NC_SLOTS_EMPTY = 0;
    private static final int PE$NC_SLOTS_OURS = 1;
    private static final int PE$NC_SLOTS_FOREIGN = 2;

    /**
     * "Said once per machine and cause" bits. Deliberately an instance field, not a static like the {@code PE_R_*}
     * mask in {@code CraftingClusterMixin}: those are global one-off messages about the whole install, while these name
     * one bus, so a static mask would silence the second machine's identical problem. An {@code EnumSet} is not an
     * option at all - an enum would be a top level type in a mixin package, which only allows {@code @Mixin} types.
     */
    private static final int PE$NC_SAID_DEGRADED = 1;
    private static final int PE$NC_SAID_PLACED = 1 << 1;
    private static final int PE$NC_SAID_NOSUPPLY = 1 << 2;
    private static final int PE$NC_SAID_HELD = 1 << 3;
    private static final int PE$NC_SAID_REFUNDED = 1 << 4;
    private static final int PE$NC_SAID_BLOCKED = 1 << 5;

    /**
     * How long a group of NC items has to be idle before its items may be swapped out, in ticks: 200 = 10 seconds, the
     * same window {@link NcSlotLease#PLACE_GUARD_TICKS} already uses for "a fresh placement must not be judged".
     *
     * <p>This is a timeout, not a proof: a recipe that already consumed its inputs and keeps running longer than this
     * still looks idle. That is why {@link #pe$ncGroupDone} also requires every pattern slot of the group to be empty -
     * GT reports through {@code PatternSlot.isItemEmpty()} (:200-203) whatever it was handed and has not used yet, and
     * the bus is a queue ({@code pushPattern} keeps filling it while {@code isBusy()} stays false, :1093-1095), so a
     * busy group has something in flight almost always. A wrong swap costs a stalled recipe, never an item, because GT
     * re-checks the NC entry's presence before every parallel batch ({@code maxParallelCalculatedByInputs(1, ...)},
     * ProcessingLogic.java:390) and a not-consumed entry is never consumed (GTRecipe.java:523).</p>
     */
    /** Debounce only: the group counts as finished as soon as every pattern slot of it is empty, but a slot can be
     *  empty for a tick or two between the machine taking a batch and the CPU pushing the next one, so a swap waits
     *  this many ticks after the group's last push. One second, not the ten that a placement guard uses. */
    private static final int PE$NC_GROUP_IDLE_TICKS = 20;

    private NcSlotLease pe$ncLease;
    private BaseActionSource pe$ncSource;

    /** Pattern -> the "satisfied, degraded" conclusion of state one; see {@link #pe$ncDecideInstalled}. */
    private Map<ICraftingPatternDetails, Boolean> pe$ncDecided;

    /** The one group of NC items this hatch has put into its manual slots, or null when it has placed nothing. */
    private IAEItemStack[] pe$ncGroup;

    /** Tick the current group was last pushed into (or confirmed in) its slots; 0 = never. */
    private long pe$ncGroupTick;

    private int pe$ncNotices;

    /**
     * Last {@link #pe$ncManualState} seen, so a change of ownership re-arms the notices. Left without an initializer on
     * purpose: 0 is a valid state (empty slots) and the first push either matches it, where re-arming is a no-op, or
     * does not, where it is the wanted reset.
     */
    private int pe$ncSlotsState;

    /** The CPU to cancel on the next tick, captured through {@link NcSlotLease#pushingCpu()}. */
    private CraftingCPUCluster pe$ncCancelPending;

    @Inject(method = "pushPattern(Lappeng/api/networking/crafting/ICraftingPatternDetails;Lnet/minecraft/inventory/InventoryCrafting;)Z", at = @At("HEAD"), cancellable = true)
    private void pe$placeNotConsumed(ICraftingPatternDetails patternDetails, InventoryCrafting table,
            CallbackInfoReturnable<Boolean> cir) {
        if (!pe$ncAllowsPush(patternDetails)) cir.setReturnValue(false);
    }

    /**
     * A pattern entered or left the bus: take the state one conclusion for everything currently installed.
     *
     * <p>Once per pattern, not once per push; and never again for a pattern that is already decided. Removing a
     * pattern drops its conclusion (the {@code retainAll}), so a slot filled with a different pattern is judged from
     * scratch.</p>
     */
    @Inject(method = "onPatternChange(ILnet/minecraft/item/ItemStack;)V", at = @At("RETURN"))
    private void pe$ncPatternChanged(int index, ItemStack newItem, CallbackInfo ci) {
        pe$ncDecideInstalled();
    }

    @Inject(method = "onPostTick(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;J)V", at = @At("RETURN"))
    private void pe$recallNotConsumed(IGregTechTileEntity baseMetaTileEntity, long timer, CallbackInfo ci) {
        final TileEntity self = pe$tile();
        if (self == null || self.getWorldObj() == null || self.getWorldObj().isRemote) return;
        pe$ncFlushCancel();
        pe$lease().tick(this);
    }

    @Inject(method = "saveNBTData(Lnet/minecraft/nbt/NBTTagCompound;)V", at = @At("RETURN"))
    private void pe$saveLeases(NBTTagCompound tag, CallbackInfo ci) {
        if (pe$ncLease != null) pe$ncLease.writeToNBT(tag);
    }

    @Inject(method = "loadNBTData(Lnet/minecraft/nbt/NBTTagCompound;)V", at = @At("RETURN"))
    private void pe$loadLeases(NBTTagCompound tag, CallbackInfo ci) {
        pe$lease().readFromNBT(tag);
        // The patterns are back (:722 rebuilds them before this returns) but their state one conclusion is not
        // persisted on purpose - take it again from the slots we just loaded.
        pe$ncDecided = null;
        pe$ncDecideInstalled();
    }

    // ---------------------------------------------------------------- the three states

    /**
     * The push gate. {@code false} makes {@code pushPattern} return false, which AE2 answers by putting the table items
     * back and retrying the task on a later tick (CraftingCPUCluster.java:943-951, :959-963) - no error for the
     * player, no item lost.
     */
    private boolean pe$ncAllowsPush(ICraftingPatternDetails pattern) {
        final IAEItemStack[] need = NcSlotLease.wantedOf(pattern);
        if (need.length == 0) {
            // Not an NC pattern (or one this build cannot read): none of our business.
            return true;
        }
        if (Boolean.TRUE.equals(pe$ncDecided().get(pattern))) {
            // State one, already decided when the pattern came in: no read, no placement, no ledger.
            return true;
        }
        final IInventory container = pe$ncContainer();
        final int[] slots = pe$ncSlots(pattern);
        if (container == null || slots.length == 0) return true;
        if (slots.length < need.length) {
            // Not enough manual slots for this pattern. NcSlotLease says so; the recipe can never match, exactly as if
            // the player had built a bus with too few slots.
            pe$lease().place(pattern, this);
            return true;
        }
        if (pe$ncPresent(container, slots, need)) {
            // State one, reached after a restart or by a pattern that was in the bus before this code ran: the items
            // are there and they are not ours, so the pattern is an ordinary encoded one from now on.
            if (pe$ncGroup == null) {
                pe$ncDecided().put(pattern, Boolean.TRUE);
                if (pe$ncNotice(PE$NC_SAID_DEGRADED)) {
                    PELogger.getLogger().info("Not-consumed inputs of a pattern are already in the manual slots of "
                            + pe$ncWhere() + ": running it as an ordinary encoded pattern, no placement, no ledger");
                }
            }
            return true;
        }

        final int state = pe$ncManualState(container, slots);
        if (state != pe$ncSlotsState) {
            pe$ncSlotsState = state;
            pe$ncNotices = 0;
        }
        if (state == PE$NC_SLOTS_FOREIGN) return pe$ncBlocked(need);
        if (state == PE$NC_SLOTS_EMPTY) {
            // Nobody has anything in there: we own the slots from this push on.
            pe$ncGroup = null;
            return pe$ncPlaceGroup(pattern, need, container, slots);
        }
        if (!NcSlotLease.sameItems(pe$ncGroup == null ? PE$NO_ITEMS : pe$ncGroup, Arrays.asList(need))) {
            // Our group is in the slots and P wants a different one: swap only when the current group is finished.
            if (!pe$ncGroupDone()) return pe$ncWaitForGroup(need);
            if (!pe$ncCanRefund()) return pe$ncRefusedSwap(need);
        }
        return pe$ncPlaceGroup(pattern, need, container, slots);
    }

    /**
     * Borrows that group from the network and records it, or reports why it could not.
     *
     * <p>The lease is always allowed to fail halfway - each placed copy is recorded as it lands, so the next pass
     * simply tops up what is missing. Nothing here refuses the push: a machine that cannot be fed its catalyst must
     * idle, not lose the job (that is the W66 change from W65, which refused the push instead).</p>
     */
    private boolean pe$ncPlaceGroup(ICraftingPatternDetails pattern, IAEItemStack[] need, IInventory container,
            int[] slots) {
        pe$lease().place(pattern, this);
        if (!pe$ncPresent(container, slots, need)) {
            if (pe$ncNotice(PE$NC_SAID_NOSUPPLY)) {
                PELogger.getLogger().warn("Could not borrow the not-consumed inputs " + pe$ncNames(need)
                        + " of a pattern for " + pe$ncWhere()
                        + ": the network handed out nothing, the recipe stays unmatched until they are in the slots");
            }
            return true;
        }
        pe$ncGroup = need;
        pe$ncGroupTick = pe$ncNow();
        pe$ncNotices = 0;
        if (pe$ncNotice(PE$NC_SAID_PLACED)) {
            PELogger.getLogger().info("Put the not-consumed group " + pe$ncNames(need) + " into the manual slots of "
                    + pe$ncWhere() + ": no other installed pattern needs a different one");
        }
        return true;
    }

    /** State two, waiting: the slots serve another group that is not finished yet. */
    private boolean pe$ncWaitForGroup(IAEItemStack[] need) {
        if (pe$ncNotice(PE$NC_SAID_HELD)) {
            PELogger.getLogger().warn("Holding back a pattern of " + pe$ncWhere() + ": its not-consumed inputs "
                    + pe$ncNames(need) + " are a different group than the one in the manual slots, and that group is"
                    + " still in use. The push is refused, AE2 retries; the slots are swapped once it finishes");
            pe$ncChat("\u00a7e[ProjectE] " + pe$ncWhere() + "\uff1aNC \u69fd\u91cc\u662f\u53e6\u4e00\u7ec4 NC "
                    + "\u7269\u54c1\uff0c\u90a3\u7ec4\u8fd8\u6ca1\u505a\u5b8c\uff0c\u4e00\u4f1a\u513f"
                    + "\u81ea\u52a8\u6362\u7ec4\u3002\u60f3\u7acb\u523b\u6362\u5c31\u6e05\u7a7a NC "
                    + "\u69fd\uff08\u9700\u8981 " + pe$ncNames(need) + "\uff09\u3002");
        }
        return false;
    }

    /** State two, swap refused by the network: keep everything where it is and say so once. */
    private boolean pe$ncRefusedSwap(IAEItemStack[] need) {
        if (pe$ncNotice(PE$NC_SAID_REFUNDED)) {
            PELogger.getLogger().warn("Not swapping the not-consumed group of " + pe$ncWhere()
                    + " to " + pe$ncNames(need) + ": the network would not take the current group back."
                    + " Nothing was moved, the recipe waits");
            pe$ncChat("\u00a7e[ProjectE] " + pe$ncWhere() + "\uff1a\u7f51\u7edc\u4e0d\u6536\u56de\u5f53\u524d"
                    + " NC \u7269\u54c1\uff0c\u6240\u4ee5\u672c\u6b21\u4e0d\u6362\u7ec4\u3002\u8bf7\u817e"
                    + "\u51fa\u7a7a\u95f4\u540e\u91cd\u8bd5\uff08\u9700\u8981 " + pe$ncNames(need) + "\uff09\u3002");
        }
        return false;
    }

    /**
     * State three: the manual slots hold something that is neither P's need nor a group we placed, so no amount of
     * waiting helps. Refuse the push, cancel the job one tick later, tell the player once.
     */
    private boolean pe$ncBlocked(IAEItemStack[] need) {
        final CraftingCPUCluster cpu = NcSlotLease.pushingCpu();
        if (cpu != null) pe$ncCancelPending = cpu;
        if (pe$ncNotice(PE$NC_SAID_BLOCKED)) {
            PELogger.getLogger().warn("Refusing a pattern push at " + pe$ncWhere() + ": the manual slots hold items"
                    + " this pattern does not need and this feature did not place (needs " + pe$ncNames(need) + ")."
                    + (cpu == null ? " No crafting CPU was visible, so only the push is refused"
                            : " The crafting job is cancelled on the next tick"));
            pe$ncChat("\u00a7c[ProjectE] " + pe$ncWhere() + "\uff1aNC \u69fd\u91cc\u653e\u7740\u672c\u6837"
                    + "\u677f\u7528\u4e0d\u5230\u7684\u4e1c\u897f\uff0c\u9700\u8981 " + pe$ncNames(need)
                    + "\u3002" + (cpu == null ? "\u672c\u6b21\u63a8\u9001\u5df2\u62d2\u7edd\u3002"
                            : "\u5df2\u53d6\u6d88\u8fd9\u6b21\u5408\u6210\u3002")
                    + "\u8bf7\u6e05\u7a7a\u8fd9 9 \u683c NC \u69fd\uff0c\u6216\u653e\u8fdb "
                    + pe$ncNames(need) + " \u540e\u518d\u8bd5\u3002");
        }
        return false;
    }

    /** Cancels the job captured by state three; called from the host's own tick, never from inside a push. */
    private void pe$ncFlushCancel() {
        final CraftingCPUCluster cpu = pe$ncCancelPending;
        if (cpu == null) return;
        pe$ncCancelPending = null;
        cpu.cancel();
    }

    // ---------------------------------------------------------------- grouping

    /**
     * A pattern's NC need, normalised to the identity multiset of {@code ncInputs()} - item, damage and NBT through
     * {@code Platform.isSameItemPrecise} (appeng/util/Platform.java:1059-1061, :1642-1644, :386-416), compared by
     * {@link NcSlotLease#sameItems}, i.e. by removing matched entries from a copy. Two patterns are in the same group
     * exactly when that comparison holds in both directions, which is what lets their pushes share one set of slots.
     *
     * <p>Multiset rather than a plain set because the comparison has to stay right if one item ever appears twice in a
     * pattern's NC cells; today it cannot (the entries come from AE2's condensed input list, which is keyed by item, so
     * every identity occurs at most once), so a set would give the same answer - but the multiset comparison is the one
     * that is already implemented and it costs the same nine-slot walk.</p>
     */
    private static boolean pe$ncSameGroup(IAEItemStack[] left, IAEItemStack[] right) {
        return NcSlotLease.sameItems(left, Arrays.asList(right));
    }

    /**
     * Whether the group currently in the slots is finished: nothing pushed into a pattern slot of that group is still
     * waiting to be taken ({@code PatternSlot.isItemEmpty()}, GT :200-203). That emptiness is the real signal -- it means
     * the machine has taken every batch the CPU pushed for this group -- and {@link #PE$NC_GROUP_IDLE_TICKS} only
     * debounces the gap between one batch being taken and the next push arriving.
     */
    private boolean pe$ncGroupDone() {
        final IAEItemStack[] group = pe$ncGroup;
        if (group == null || group.length == 0) return true;
        final long now = pe$ncNow();
        if (now == 0 || pe$ncGroupTick == 0 || now - pe$ncGroupTick < PE$NC_GROUP_IDLE_TICKS) return false;
        final Iterator<MTEHatchCraftingInputME.PatternSlot<MTEHatchCraftingInputME>> it = pe$self().inventories();
        while (it.hasNext()) {
            final MTEHatchCraftingInputME.PatternSlot<?> slot = it.next();
            if (slot == null) continue;
            final IAEItemStack[] theirs = NcSlotLease.wantedOf(slot.getPatternDetails());
            if (theirs.length == 0 || !pe$ncSameGroup(theirs, group)) continue;
            if (!slot.isItemEmpty()) return false;
        }
        return true;
    }

    /**
     * Whether the network would take the current group back, simulated before anything is moved.
     *
     * <p>All or nothing on purpose: {@code NcSlotLease.place} recalls what the new pattern does not want and then
     * places the new set, so a group that cannot be returned would end up sharing the slots with the next one - which
     * is the cross-contamination the whole feature exists to prevent.</p>
     */
    private boolean pe$ncCanRefund() {
        final IAEItemStack[] group = pe$ncGroup;
        if (group == null || group.length == 0) return true;
        final IMEInventory<IAEItemStack> net = pe$ncNetwork();
        if (net == null) return false;
        final BaseActionSource source = pe$ncSource();
        for (IAEItemStack entry : group) {
            final ItemStack stack = entry == null ? null : entry.getItemStack();
            if (stack == null) continue;
            final IAEItemStack back = AEItemStack.create(stack.copy());
            if (back == null) return false;
            back.setStackSize(1);
            if (net.injectItems(back, Actionable.SIMULATE, source) != null) return false;
        }
        return true;
    }

    /** Who owns the nine manual slots right now. */
    private int pe$ncManualState(IInventory container, int[] slots) {
        boolean any = false;
        for (int slot : slots) {
            if (container.getStackInSlot(slot) != null) {
                any = true;
                break;
            }
        }
        if (!any) return PE$NC_SLOTS_EMPTY;
        final IAEItemStack[] group = pe$ncGroup;
        if (group == null) return PE$NC_SLOTS_FOREIGN;
        for (int slot : slots) {
            final ItemStack there = container.getStackInSlot(slot);
            if (there == null) continue;
            if (!pe$ncInGroup(group, there)) return PE$NC_SLOTS_FOREIGN;
        }
        return PE$NC_SLOTS_OURS;
    }

    private static boolean pe$ncInGroup(IAEItemStack[] group, ItemStack stack) {
        for (IAEItemStack entry : group) {
            final ItemStack other = entry == null ? null : entry.getItemStack();
            if (other != null && Platform.isSameItemPrecise(stack, other)) return true;
        }
        return false;
    }

    /** State one's test: every NC entry of the pattern is in one of the manual slots, identity precise. */
    private static boolean pe$ncPresent(IInventory container, int[] slots, IAEItemStack[] wanted) {
        for (IAEItemStack entry : wanted) {
            final ItemStack target = entry == null ? null : entry.getItemStack();
            if (target == null) return false;
            boolean found = false;
            for (int slot : slots) {
                final ItemStack there = container.getStackInSlot(slot);
                if (there != null && Platform.isSameItemPrecise(there, target)) {
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        return true;
    }

    /**
     * Takes the state one conclusion for every installed NC pattern that has none, and forgets the ones that are gone.
     * Called when a pattern enters or leaves (:941-971) and once after the patterns are loaded (:745/:722).
     */
    private void pe$ncDecideInstalled() {
        final Map<ICraftingPatternDetails, Boolean> decided = pe$ncDecided();
        final List<ICraftingPatternDetails> installed = pe$ncPatterns();
        decided.keySet().retainAll(installed);
        final IInventory container = pe$ncContainer();
        if (container == null) return;
        for (ICraftingPatternDetails pattern : installed) {
            if (decided.containsKey(pattern)) continue;
            final IAEItemStack[] need = NcSlotLease.wantedOf(pattern);
            if (need.length == 0) continue;
            final int[] slots = pe$ncSlots(pattern);
            if (slots.length == 0) continue;
            // Only "the items were already there and are not ours" degrades a pattern. Items this feature placed in
            // state two are ours (pe$ncGroup names them), so they keep being re-placed and their patterns keep
            // following the group they belong to instead of freezing into a degraded state that a later swap breaks.
            decided.put(pattern, Boolean.valueOf(pe$ncGroup == null && pe$ncPresent(container, slots, need)));
        }
    }

    // ---------------------------------------------------------------- notices

    /** True the first time this bit is asked for, then never again until {@link #pe$ncNotices} is re-armed. */
    private boolean pe$ncNotice(int bit) {
        if ((pe$ncNotices & bit) != 0) return false;
        pe$ncNotices |= bit;
        return true;
    }

    private void pe$ncChat(String text) {
        final MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return;
        server.getConfigurationManager().sendChatMsg(new ChatComponentText(text));
    }

    private String pe$ncWhere() {
        final TileEntity self = pe$tile();
        if (self == null) return "an ME crafting input bus";
        final World world = self.getWorldObj();
        return "the ME crafting input bus at " + self.xCoord + ", " + self.yCoord + ", " + self.zCoord
                + (world == null ? "" : " (dim " + world.provider.dimensionId + ")");
    }

    private static String pe$ncNames(IAEItemStack[] items) {
        final StringBuilder out = new StringBuilder();
        for (IAEItemStack item : items) {
            final ItemStack stack = item == null ? null : item.getItemStack();
            if (stack == null) continue;
            if (out.length() > 0) out.append(" + ");
            out.append(stack.getDisplayName());
        }
        return out.length() == 0 ? "?" : out.toString();
    }

    private Map<ICraftingPatternDetails, Boolean> pe$ncDecided() {
        if (pe$ncDecided == null) pe$ncDecided = new HashMap<>();
        return pe$ncDecided;
    }

    // ---------------------------------------------------------------- host

    @Override
    public IInventory pe$ncContainer() {
        final TileEntity self = pe$tile();
        return self instanceof IInventory ? (IInventory) self : null;
    }

    /**
     * The nine manual slots of this hatch, absolute inventory indices.
     *
     * <p>Global on purpose: every one of the 36 patterns searches them, which is why the three state policy above
     * groups the installed patterns by the NC set they need instead of letting one push decide for all of them.</p>
     */
    @Override
    public int[] pe$ncSlots(ICraftingPatternDetails details) {
        final IInventory container = pe$ncContainer();
        if (container == null) return PE$NO_SLOTS;
        final int base = pe$self().getCircuitSlot() + 1;
        if (base < 0 || base + PE$GT_MANUAL_SLOTS > container.getSizeInventory()) return PE$NO_SLOTS;
        final int[] slots = new int[PE$GT_MANUAL_SLOTS];
        for (int i = 0; i < slots.length; i++) {
            slots[i] = base + i;
        }
        return slots;
    }

    @Override
    public List<ICraftingPatternDetails> pe$ncPatterns() {
        final List<ICraftingPatternDetails> patterns = new ArrayList<>();
        final Iterator<MTEHatchCraftingInputME.PatternSlot<MTEHatchCraftingInputME>> it = pe$self().inventories();
        while (it.hasNext()) {
            final MTEHatchCraftingInputME.PatternSlot<?> slot = it.next();
            if (slot == null) continue;
            final ICraftingPatternDetails details = slot.getPatternDetails();
            if (details != null) patterns.add(details);
        }
        return patterns;
    }

    @Override
    public IMEInventory<IAEItemStack> pe$ncNetwork() {
        try {
            final IStorageGrid storage = pe$self().getProxy() == null ? null : pe$self().getProxy().getStorage();
            return storage == null ? null : storage.getItemInventory();
        } catch (GridAccessException e) {
            return null;
        }
    }

    @Override
    public BaseActionSource pe$ncSource() {
        if (pe$ncSource == null) {
            final TileEntity self = pe$tile();
            if (self instanceof IActionHost) pe$ncSource = new MachineSource((IActionHost) self);
        }
        return pe$ncSource;
    }

    @Override
    public boolean pe$ncSharedSlots() {
        return true;
    }

    /**
     * Always true now: W65 answered "may these slots carry that set at all" here, from the leaving side only, and
     * refused whenever two installed patterns disagreed. W66 asks that question where the answer is knowable - in
     * {@link #pe$ncAllowsPush}, which also sees <b>which</b> pattern is being pushed and what the slots hold right now,
     * so it can degrade (state one), wait for the current group (state two) or cancel (state three) instead of just
     * saying no every time.
     */
    @Override
    public boolean pe$ncMayPlace(IAEItemStack[] wanted) {
        return true;
    }

    @Override
    public boolean pe$ncStillNeeded(int slot, IAEItemStack item) {
        if (item == null || item.getItemStack() == null) return false;
        for (ICraftingPatternDetails pattern : pe$ncPatterns()) {
            if (NcSlotLease.wants(NcSlotLease.wantedOf(pattern), item)) return true;
        }
        return false;
    }

    /**
     * W67: whether any installed pattern that needs that item still has a batch in flight.
     *
     * <p>GT's own answer to "did the machine take what I handed it" is {@code PatternSlot.isItemEmpty()}
     * (:200-203) - it prunes the slot's {@code itemInventory} first, so the answer is "the machine has taken every
     * batch pushed for this pattern", not "the recipe is over". That distinction is exactly what makes it usable here:
     * a pattern whose pushed items were taken and whose next batch has not arrived yet is either between two batches
     * or done, and {@code NcSlotLease.FINISH_IDLE_TICKS} decides which one to believe. The pattern object itself is
     * not what gets queried - {@code pushPattern} keeps refilling a slot while {@code isBusy()} stays false (:1093-1095)
     * - so the item's own group is the unit.</p>
     *
     * <p>Every installed pattern is asked, not only the one that triggered the placement: all 36 patterns of this
     * hatch search the same nine manual slots ({@code getSharedItems}, :974-978, handed to each pattern's
     * {@code getPatternInputs} at :235), so the item may not leave while any of them is being fed. A pattern wanting
     * a different NC set cannot hold a non-empty slot for this item's group anyway - the group swap of state two only
     * happens once the previous group is finished - so this is the same question as "is this item's group still being
     * run", asked without assuming which pattern owns the record.</p>
     */
    @Override
    public boolean pe$ncBusy(IAEItemStack item) {
        if (item == null || item.getItemStack() == null) return false;
        final Iterator<MTEHatchCraftingInputME.PatternSlot<MTEHatchCraftingInputME>> it = pe$self().inventories();
        while (it.hasNext()) {
            final MTEHatchCraftingInputME.PatternSlot<?> slot = it.next();
            if (slot == null) continue;
            if (!NcSlotLease.wants(NcSlotLease.wantedOf(slot.getPatternDetails()), item)) continue;
            if (!slot.isItemEmpty()) return true;
        }
        return false;
    }

    /**
     * Drops the recipe cache of every installed pattern, which is what GT itself does when a manual slot is edited in
     * the GUI (MTEHatchCraftingInputME.java:1214 -> :988-995). Without it the machine would keep the recipes it
     * matched before the catalyst arrived, i.e. none.
     */
    @Override
    public void pe$ncInvalidate() {
        final MTEHatchCraftingInputME self = pe$self();
        for (ProcessingLogic logic : self.processingLogics) {
            final Iterator<MTEHatchCraftingInputME.PatternSlot<MTEHatchCraftingInputME>> it = self.inventories();
            while (it.hasNext()) {
                final MTEHatchCraftingInputME.PatternSlot<?> slot = it.next();
                if (slot != null) logic.removeInventoryRecipeCache(slot);
            }
        }
    }

    @Override
    public long pe$ncNow() {
        final TileEntity self = pe$tile();
        final World world = self == null ? null : self.getWorldObj();
        return world == null ? 0L : world.getTotalWorldTime();
    }

    private MTEHatchCraftingInputME pe$self() {
        return (MTEHatchCraftingInputME) (Object) this;
    }

    /** The machine's own tile entity; null before placement, which every path above has to survive. */
    private TileEntity pe$tile() {
        final IGregTechTileEntity base = pe$self().getBaseMetaTileEntity();
        return base instanceof TileEntity ? (TileEntity) base : null;
    }

    private NcSlotLease pe$lease() {
        if (pe$ncLease == null) pe$ncLease = new NcSlotLease();
        return pe$ncLease;
    }
}
