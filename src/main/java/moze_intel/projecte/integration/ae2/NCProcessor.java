package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import appeng.api.config.Actionable;
import appeng.api.config.InsertionMode;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.util.DimensionalCoord;
import appeng.util.InventoryAdaptor;
import appeng.util.Platform;
import appeng.util.inv.ItemSlot;
import appeng.util.item.AEItemStack;
import cpw.mods.fml.common.Loader;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.interfaces.tileentity.IMachineProgress;
import gregtech.api.metatileentity.BaseMetaPipeEntity;
import gregtech.api.metatileentity.implementations.MTEHatch;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * W50: the not-consumed (NC) side of an encoded pattern, as one component.
 *
 * <p>Three GregTech facts drive everything in this class:</p>
 * <ol>
 * <li>A machine never consumes a marked ingredient, so one copy in its input inventory serves every later recipe - and
 * pulling that copy out while a recipe is running is harmless, because the running recipe already took what it needed.
 * Only the <em>next</em> recipe needs the item back. So a reclaim does not have to wait for a fully idle machine, it
 * only must not interrupt a batch that has not been queued yet.</li>
 * <li>An NC pattern can name its controller, which makes the machine's own state readable instead of guessed
 * ({@link #state(World, int, int, int)} reads GT's {@code IMachineProgress}).</li>
 * <li>A GT controller only looks at its input bus every 5-10 seconds, so "it looks idle right now" is not the same as
 * "it will not pick my item up in a moment". Any idle judgement has to survive at least
 * {@link #CONTROLLER_POLL_GUARD_TICKS}.</li>
 * </ol>
 *
 * <p>What this class does for the lease: it keeps the ledger of what the interface handed out ({@link Borrow}),
 * decides whether a container needs a copy at all ({@link #heldBy}), leases one copy per NC entry out of the network and
 * into the container next to the interface ({@link #lend}), and persists the ledger on the interface's own tag. What it
 * does for the reclaim: {@link #pollRecall} walks that ledger from the host's own tick, decides per record whether the
 * item can be taken back without stalling a batch, pulls it out of the container and returns it to the network. The
 * ledger is what makes either half safe - the item is never out of sight, because every hand-over names container,
 * face, bound controller, time and pattern - and the three facts above are what {@link #reclaim} turns into a decision:
 * a running machine may lose the copy (fact 1), the controller answers for its own state (fact 2), and an "idle"
 * verdict is only acted on once it has held for {@link #CONTROLLER_POLL_GUARD_TICKS} (fact 3).</p>
 *
 * <p>Everything GT specific lives in the nested {@link GtBridge}, which is only touched after
 * {@link #GT_LOADED} says GT is present - the same idiom {@code NeiTerminalBridge.GtCatalyst} and
 * {@code GTNodeBridge} already use here, so a pack without GT never loads a gregtech class.</p>
 */
public final class NCProcessor {

    /**
     * How long a caller has to wait after a machine looked idle before acting on it, in ticks: 240 = 12 seconds.
     *
     * <p>A GT controller checks its input inventory once every 5-10 seconds, so a machine that reports
     * {@code !hasThingsToDo()} may still pick an item up on its next poll; waiting past the slow end of that window is
     * what turns "looks idle" into "was idle long enough that its next poll already happened and found nothing to do".
     * Lowering it trades safety for speed: below the real poll interval the reclaim stage can pull an item out of a
     * machine that had already accepted a job, which shows up as a recipe that silently never starts. Raising it only
     * delays the reclaim.</p>
     */
    public static final int CONTROLLER_POLL_GUARD_TICKS = 240;

    /**
     * Age a lease has to reach before the reclaim is allowed to look at it at all, in ticks: 6000 = 5 minutes.
     *
     * <p>The lease is what keeps a machine's not-consumed ingredient in place, so it is held for as long as the machine
     * may still be working through the batch the interface fed it. Only after this does {@link #pollRecall} start
     * asking whether the item can come back - and it may then still refuse for days, because the safety gates below are
     * about the machine, not about the clock. Consequences of the value: a shorter lease returns catalysts sooner but
     * costs a re-lease per pattern push (the interface leases again on the next push, so the worst case of a too short
     * lease is a network round trip, never a stalled recipe); a longer one keeps the copy in the machine for longer,
     * which is only a problem when the network is short of that item, e.g. two machines competing for one catalyst.</p>
     */
    public static final int LEASE_TICKS = 6000;

    /** How often a host looks at its ledger, in ticks: 20 = once a second. A host ticks this anyway (see the mixin). */
    public static final int RECALL_INTERVAL_TICKS = 20;

    /**
     * Spacing between two attempts on the same record, in ticks: 100 = 5 seconds. A record that cannot be recalled yet
     * is retried at this rate at most, which also bounds how often a stuck record can log.
     */
    public static final int RECALL_BACKOFF_TICKS = 100;

    /** Key of the lease ledger on the host's own tag; does not collide with AE2's "patterns"/"storage"/"upgrades". */
    public static final String LEDGER_KEY = "peNcBorrows";
    /**
     * Records kept. Bounds the tag; a dropped record loses tracking, never the item, which stays in its container.
     * A full ledger evicts a dead record first ({@link #evictOne}), so a live lease is only ever dropped by a ledger in
     * which every single record is still active.
     */
    public static final int LEDGER_MAX = 64;
    /** Key of the bound controller inside a pattern item's own tag (see {@link #bindController}). */
    public static final String CONTROLLER_KEY = "peController";

    /** Set once, at class load: matches how {@code RemoteNodeResolver} guards {@code GTNodeBridge}. */
    private static final boolean GT_LOADED = Loader.isModLoaded("gregtech");

    private List<Borrow> borrows;
    /** World time of the last {@link #pollRecall} pass, so a host that ticks faster than that does no work. */
    private long lastPoll;

    /** What a host (an interface) exposes so the reclaim stage can reach this component without touching a mixin. */
    public interface Host {

        /** The processor of that host; never null, created on first use. */
        NCProcessor pe$ncProcessor();
    }

    /**
     * What the host still carries of the patterns a record names, so {@link #pollRecall} can answer two questions
     * without parsing pattern NBT itself: which controller a pattern names today, and whether that pattern is still
     * installed (the third recall trigger).
     *
     * <p>The host owns the pattern inventory, so it is the only side that can enumerate it; it does so on its own
     * throttle and answers from that cache here. A digest with no answer means "not installed any more", which is a
     * trigger, not a failure: the lease it produced is then recalled under the same safety gates as every other one.</p>
     */
    public interface PatternView {

        /** The controller that the installed pattern with that digest names, or null when it names none (or is gone). */
        DimensionalCoord controllerOf(int digest);

        /** True while a pattern with that digest is still installed in the host. */
        boolean installed(int digest);
    }

    // ---------------------------------------------------------------- lease ledger

    /**
     * One hand-over of a not-consumed item: what went into which container face, which controller that container
     * belongs to, when, and for which pattern.
     *
     * <p>Immutable as far as the ledger is concerned: the seven fields below are final and are exactly what
     * {@link #toNBT()} writes. The reclaim keeps one observation per record in the runtime-only fields further down,
     * which never reach the tag - a reloaded record starts observing again rather than trusting a verdict made before
     * the restart. Serialised as a compound of the {@link #LEDGER_KEY} list (see {@link #toNBT()}):</p>
     * <pre>
     * item     NBTTagCompound  ItemStack.writeToNBT of the identity - id, damage and the whole NBT payload
     *                          (net/minecraft/item/ItemStack.java:175, read back at :92)
     * size     long            how many copies went in (always 1 today)
     * x/y/z/dim int            the container's position, in the four keys DimensionalCoord writes
     *                          (appeng/api/util/DimensionalCoord.java:76-81, read back at :97-103)
     * side     int             ForgeDirection ordinal of the container face the push went into
     *                          (ForgeDirection.java:53-60 maps an ordinal back, out of range to UNKNOWN)
     * ctl      NBTTagCompound  the bound controller as its own compound of the same four keys; absent when the pattern
 *                          named none
     * time     long            world.getTotalWorldTime() of the hand-over (net/minecraft/world/World.java:3949)
     * pattern  int             digest of the pattern item's own NBT: which pattern asked for this
     * </pre>
     */
    public static final class Borrow {

        private final IAEItemStack item;
        private final long size;
        private final DimensionalCoord container;
        private final ForgeDirection side;
        private final DimensionalCoord controller;
        private final long time;
        private final int pattern;
        /**
         * First tick of the current continuous "this container holds nothing but our not-consumed copies" observation,
         * or -1 when that observation is not holding. Runtime only: {@link #toNBT()} writes the keys above and nothing
         * else, so a save round trip cannot change what a record means - a reloaded record simply starts observing
         * again instead of trusting an observation made before the restart.
         */
        private long settledSince = -1L;
        /** Same, for "the bound controller reported neither activity nor a recipe in progress". */
        private long idleSince = -1L;
        /** Tick this record may be looked at again; see {@link #RECALL_BACKOFF_TICKS}. */
        private long nextAttempt;
        /** Set by a contention or pattern-removal trigger: try this record even before its lease expires. */
        private boolean urgent;
        /**
         * Nothing can be recalled for this record any more: the copy is no longer in the container, the container is
         * gone, or no controller can be asked and none can be resolved from a still installed pattern. Runtime only.
         * The record stays in the ledger until an eviction needs the slot, so the item is never silently forgotten -
         * it stops driving the host's tick and stops logging.
         */
        private boolean dead;
        /** Last problem logged for this record, so one stuck record logs once per distinct reason, not once per pass. */
        private String lastProblem;

        public Borrow(IAEItemStack item, long size, DimensionalCoord container, ForgeDirection side,
                DimensionalCoord controller, long time, int pattern) {
            this.item = item;
            this.size = size;
            this.container = container;
            this.side = side;
            this.controller = controller;
            this.time = time;
            this.pattern = pattern;
        }

        /** The leased item, with the amount that went in. */
        public IAEItemStack item() {
            return item;
        }

        /** How many copies went in. */
        public long size() {
            return size;
        }

        /** The container the item went into: dimension plus block coordinates. */
        public DimensionalCoord container() {
            return container;
        }

        /** The face of that container the interface pushed into. */
        public ForgeDirection side() {
            return side;
        }

        /** The controller the pattern named, or null when it named none: the machine's own state is only readable then. */
        public DimensionalCoord controller() {
            return controller;
        }

        /** {@code world.getTotalWorldTime()} at the hand-over; orders the ledger, oldest first. */
        public long time() {
            return time;
        }

        /** Digest of the pattern item's NBT, i.e. which pattern caused this hand-over. */
        public int pattern() {
            return pattern;
        }

        /** True when this record points at that container. */
        public boolean isAtContainer(int dim, int x, int y, int z) {
            return container.getDimension() == dim && container.x == x && container.y == y && container.z == z;
        }

        /** True when this record points at that controller; records without one never match. */
        public boolean isAtController(int dim, int x, int y, int z) {
            return controller != null && controller.getDimension() == dim && controller.x == x && controller.y == y
                    && controller.z == z;
        }

        /**
         * Same place and same item: a container gets one copy of an item at most once, so a second hand-over of the same
         * item into the same face of the same block is the same lease seen again (the container lost the item in
         * between) and replaces the record instead of piling up.
         */
        public boolean samePlacement(Borrow other) {
            return other != null && side == other.side && container.isEqual(other.container)
                    && Platform.isSameItemPrecise(item.getItemStack(), other.item.getItemStack());
        }

        public NBTTagCompound toNBT() {
            final NBTTagCompound tag = new NBTTagCompound();
            final NBTTagCompound identity = new NBTTagCompound();
            final ItemStack stack = item.getItemStack();
            if (stack != null) stack.writeToNBT(identity);
            tag.setTag("item", identity);
            tag.setLong("size", size);
            container.writeToNBT(tag);
            tag.setInteger("side", side.ordinal());
            if (controller != null) {
                final NBTTagCompound ctl = new NBTTagCompound();
                controller.writeToNBT(ctl);
                tag.setTag("ctl", ctl);
            }
            tag.setLong("time", time);
            tag.setInteger("pattern", pattern);
            return tag;
        }

        /** The record a compound describes, or null when it holds no readable item. */
        public static Borrow fromNBT(NBTTagCompound tag) {
            final ItemStack stack = ItemStack.loadItemStackFromNBT(tag.getCompoundTag("item"));
            if (stack == null) return null;
            final IAEItemStack item = AEItemStack.create(stack);
            if (item == null) return null;
            final long amount = Math.max(1L, tag.getLong("size"));
            item.setStackSize(amount);
            final DimensionalCoord controller = tag.hasKey("ctl")
                    ? DimensionalCoord.readFromNBT(tag.getCompoundTag("ctl"))
                    : null;
            return new Borrow(item, amount, DimensionalCoord.readFromNBT(tag),
                    ForgeDirection.getOrientation(tag.getInteger("side")), controller, tag.getLong("time"),
                    tag.getInteger("pattern"));
        }
    }

    private List<Borrow> ledger() {
        if (borrows == null) borrows = new ArrayList<>();
        return borrows;
    }

    /** Every hand-over this host recorded, oldest first. A copy: mutating it cannot corrupt the ledger. */
    public List<Borrow> borrowed() {
        return new ArrayList<>(ledger());
    }

    /**
     * True while the ledger still holds a record the reclaim may act on. A host uses this to decide whether it has to
     * keep ticking at all: a record that nothing can be recalled for must not pin the host awake for the rest of its
     * life, so the tick is tied to this answer rather than to the ledger being non-empty.
     */
    public boolean active() {
        if (borrows == null) return false;
        for (Borrow borrow : borrows) {
            if (!borrow.dead) return true;
        }
        return false;
    }

    /** The records that put an item into that container (dimension plus block coordinates). A copy, oldest first. */
    public List<Borrow> byContainer(int dim, int x, int y, int z) {
        final List<Borrow> found = new ArrayList<>();
        for (Borrow borrow : ledger()) {
            if (borrow.isAtContainer(dim, x, y, z)) found.add(borrow);
        }
        return found;
    }

    /** The records whose pattern named that controller. A copy, oldest first. */
    public List<Borrow> byController(int dim, int x, int y, int z) {
        final List<Borrow> found = new ArrayList<>();
        for (Borrow borrow : ledger()) {
            if (borrow.isAtController(dim, x, y, z)) found.add(borrow);
        }
        return found;
    }

    /** The records of that exact item (item, damage and NBT payload), wherever it went. A copy, oldest first. */
    public List<Borrow> byItem(IAEItemStack item) {
        final List<Borrow> found = new ArrayList<>();
        if (item == null) return found;
        final ItemStack wanted = item.getItemStack();
        for (Borrow borrow : ledger()) {
            if (Platform.isSameItemPrecise(borrow.item().getItemStack(), wanted)) found.add(borrow);
        }
        return found;
    }

    // ---------------------------------------------------------------- persistence

    /** Written onto the host's own tag; does nothing while the ledger is empty, so the tag stays byte identical. */
    public void writeToNBT(NBTTagCompound data) {
        if (data == null || borrows == null || borrows.isEmpty()) return;
        final NBTTagList list = new NBTTagList();
        for (Borrow borrow : borrows) list.appendTag(borrow.toNBT());
        data.setTag(LEDGER_KEY, list);
    }

    public void readFromNBT(NBTTagCompound data) {
        borrows = null;
        if (data == null || !data.hasKey(LEDGER_KEY)) return;
        final NBTTagList list = data.getTagList(LEDGER_KEY, Constants.NBT.TAG_COMPOUND);
        final List<Borrow> loaded = new ArrayList<>(list.tagCount());
        for (int i = 0; i < list.tagCount() && loaded.size() < LEDGER_MAX; i++) {
            final Borrow borrow = Borrow.fromNBT(list.getCompoundTagAt(i));
            if (borrow != null) loaded.add(borrow);
        }
        borrows = loaded;
    }

    // ---------------------------------------------------------------- lending

    /**
     * True when that container already shows the item. The enumeration is the adaptor's own ({@code InventoryAdaptor}
     * implements {@code Iterable<ItemSlot>}, 695 InventoryAdaptor.java:46, e.g. AdaptorIInventory:315-334 walks the slots
     * of the side the adaptor was built for), and the comparison is AE2's precise one - item, damage and the whole NBT
     * payload (appeng/util/Platform.java:1059-1060 = isSameItem :1642-1644 plus sameStackStags :386 onward), which is
     * the granularity GregTech tells its circuit and mode variants apart by.
     * {@code InventoryAdaptor.containsItems()} (695:142) cannot answer this: it takes no argument and only says whether
     * the adaptor holds anything at all.
     */
    public static boolean heldBy(InventoryAdaptor container, IAEItemStack wanted) {
        if (container == null || wanted == null) return false;
        final ItemStack stack = wanted.getItemStack();
        if (stack == null) return false;
        for (ItemSlot slot : container) {
            if (Platform.isSameItemPrecise(slot.getItemStack(), stack)) return true;
        }
        return false;
    }

    /**
     * Can this one NC entry be satisfied for that container right now? Either the container already has it (nothing to
     * lend) or the network can still give one copy. Read only - no item moves.
     */
    public boolean canLend(IAEItemStack wanted, InventoryAdaptor container, IMEInventory<IAEItemStack> net,
            BaseActionSource src) {
        if (wanted == null || container == null) return false;
        if (heldBy(container, wanted)) return true;
        return net != null && net.extractItems(wanted.copy(), Actionable.SIMULATE, src) != null;
    }

    /**
     * Lease every NC entry the container does not already hold, then let the caller push the ordinary ingredients.
     *
     * <p>Two passes, deliberately: the SIMULATE pass proves that the network can still give one copy of each entry and
     * that the container has room for it ({@code extractItems(..., SIMULATE)} and {@code simulateAdd}), and only then does
     * the MODULATE pass take and push. A refusal in the first pass leaves the world exactly as it was - no item taken, no
     * record written - and the push of the ordinary ingredients goes ahead (that container simply gets no catalyst this
     * time round). A real push that still comes back with a leftover puts that leftover straight back into the network, so
     * the network's count is restored and nothing is swallowed; only a network that refuses its own item back is logged,
     * because that is the one case where the item could be lost.</p>
     *
     * @return how many entries were leased and recorded
     */
    public int lend(IAEItemStack[] wanted, InventoryAdaptor container, IMEInventory<IAEItemStack> net,
            BaseActionSource src, InsertionMode mode, TileEntity containerTile, ForgeDirection side,
            DimensionalCoord controller, int pattern) {
        if (wanted == null || wanted.length == 0 || container == null || net == null || containerTile == null) return 0;
        final List<IAEItemStack> needed = new ArrayList<>(wanted.length);
        for (IAEItemStack entry : wanted) {
            // Already there: a second copy would leave the container with two stacks of one not-consumed ingredient.
            if (!heldBy(container, entry)) needed.add(entry);
        }
        if (needed.isEmpty()) return 0;
        for (IAEItemStack entry : needed) {
            if (net.extractItems(entry.copy(), Actionable.SIMULATE, src) == null) return 0;
            if (container.simulateAdd(entry.getItemStack(), mode) != null) return 0;
        }
        int leased = 0;
        for (IAEItemStack entry : needed) {
            final IAEItemStack taken = net.extractItems(entry.copy(), Actionable.MODULATE, src);
            if (taken == null) return leased;
            final ItemStack rest = container.addItems(taken.getItemStack(), mode);
            if (rest != null) {
                final IAEItemStack refused = net.injectItems(AEItemStack.create(rest), Actionable.MODULATE, src);
                if (refused != null) PELogger.getLogger().warn("NC lease could not be returned to the network: "
                        + refused.getStackSize() + " x " + refused.getItemStack().getDisplayName());
                return leased;
            }
            record(entry, containerTile, side, controller, pattern);
            leased++;
        }
        return leased;
    }

    // ---------------------------------------------------------------- reclaiming

    /**
     * The reclaim pass: walks the ledger and tries to take copies back, once per {@link #RECALL_INTERVAL_TICKS}.
     *
     * <p>Called from the host's own tick (695 DualityInterface.tickingRequest, the tick the grid already gives every
     * interface), so it runs on the server thread and needs no scheduler of its own. One pass attempts at most one
     * record that comes back with a copy, plus however many records it has to pass over - every record carries its own
     * {@link Borrow#nextAttempt}, so a record that cannot be recalled yet costs one check per
     * {@link #RECALL_BACKOFF_TICKS}, not one per pass.</p>
     *
     * <p>What makes a record due is {@link #due}: its lease expired ({@link #LEASE_TICKS}) or one of the two urgent
     * triggers fired - the network could not hand out a copy that this ledger says is in the world
     * ({@link #markContested}), or the pattern that asked for the copy is no longer installed
     * ({@link PatternView#installed}). Being due only means "go and look"; {@link #reclaim} still has to agree.</p>
     *
     * @param hostNow world time of the host, used to throttle the pass itself (records are timed in their own world)
     * @return how many copies came back to the network this pass (0 or 1 in practice)
     */
    public int pollRecall(long hostNow, IMEInventory<IAEItemStack> net, BaseActionSource src, PatternView view) {
        if (borrows == null || borrows.isEmpty() || net == null) return 0;
        if (lastPoll != 0 && hostNow - lastPoll < RECALL_INTERVAL_TICKS) return 0;
        lastPoll = hostNow;
        // Iterate a copy: a successful reclaim removes records, including records of other hosts' copies in the same
        // container (see forgetPlacement).
        for (Borrow borrow : new ArrayList<>(borrows)) {
            if (borrow.dead) continue;
            final World world = worldOf(borrow.container().getDimension());
            if (world == null) {
                problem(borrow, "the dimension this lease points into is not loaded; cannot decide, not recalled");
                borrow.nextAttempt = hostNow + RECALL_BACKOFF_TICKS;
                continue;
            }
            // Timed in the container's own world: two dimensions do not share a clock, and a record made in a world
            // that was created late would otherwise look ancient (or unborn) against another world's counter.
            final long now = world.getTotalWorldTime();
            if (now < borrow.nextAttempt) continue;
            borrow.nextAttempt = now + RECALL_BACKOFF_TICKS;
            try {
                if (patternGone(borrow, view)) borrow.urgent = true;
                if (!due(borrow, now)) continue;
                if (reclaim(borrow, now, net, src, view)) return 1;
            } catch (Throwable failed) {
                // A machine or a container that throws must never reach the grid's tick: the pass simply does nothing
                // this time and the record is retried under its backoff.
                problem(borrow, "recall pass failed: " + failed);
            }
        }
        return 0;
    }

    /**
     * Marks every record of an NC entry the network could not hand out as urgent: the CPU is blocked on exactly this
     * item (its pushPattern preflight came back empty), and the copy is not lost - the ledger says a machine has it.
     * Taking it back is what unblocks the job, so these records are tried before their lease expires.
     *
     * <p>Only entries the network is actually short of are marked; an entry the network still holds is a lease problem,
     * not a reclaim problem, and marking it would pull a copy out of a machine that is working.</p>
     */
    public void markContested(IAEItemStack[] wanted, IMEInventory<IAEItemStack> net, BaseActionSource src) {
        if (wanted == null || wanted.length == 0 || borrows == null || borrows.isEmpty()) return;
        for (IAEItemStack entry : wanted) {
            if (entry == null) continue;
            if (net != null && net.extractItems(entry.copy(), Actionable.SIMULATE, src) != null) continue;
            final ItemStack missing = entry.getItemStack();
            for (Borrow borrow : borrows) {
                if (borrow.dead) continue;
                if (Platform.isSameItemPrecise(borrow.item().getItemStack(), missing)) borrow.urgent = true;
            }
        }
    }

    /** Lease expired, or a trigger asked for this record. */
    private static boolean due(Borrow borrow, long now) {
        return borrow.urgent || now - borrow.time() >= LEASE_TICKS;
    }

    /** Third trigger: the pattern that asked for this copy is no longer in the host. */
    private static boolean patternGone(Borrow borrow, PatternView view) {
        return view != null && !view.installed(borrow.pattern());
    }

    /**
     * One record, every gate, and - only if all of them agree - the extraction itself.
     *
     * <p>The gates come straight from the three GregTech facts, and they are the whole reason this is not a one line
     * method:</p>
     * <ol>
     * <li><b>The state has to be readable.</b> No bound controller (and none resolvable from a still installed
     * pattern) means the machine cannot be asked, and an unknown state is never treated as idle: the copy stays put.
     * That record is marked dead only when the pattern is gone too, because then nothing can ever answer for it.</li>
     * <li><b>A running machine may lose the copy; a machine being fed may not.</b> A recipe that already started took
     * what it needed, so the copy is only a template for the recipes after it. While the controller reports activity or
     * a loaded recipe, the recall waits until the container holds nothing but not-consumed copies
     * ({@link #settled}) - that is the "this batch is already queued" test, and it has to hold for
     * {@link #CONTROLLER_POLL_GUARD_TICKS}. A controller that reports neither activity nor a recipe is idle, and an
     * idle verdict is equally only acted on after that window: the machine polls its input inventory once every 5-10
     * seconds, so a shorter window can pull a copy out from under a batch that had already been accepted.</li>
     * <li><b>The push itself has to be old enough.</b> Independent of both windows,
     * {@code now - borrow.time()} must exceed the same guard: the ingredients of that very push may still be travelling
     * through the container.</li>
     * </ol>
     *
     * <p>The extraction is two-step like every other item movement in this class: {@code simulateRemove} proves the
     * container will give the copy, {@code removeItems} takes exactly one, and only a copy the network accepted removes
     * the record. A refused copy goes back into the container - never dropped - and the record stays, so the next pass
     * can try again.</p>
     *
     * @return true when the copy reached the network and every record of it was removed from the ledger
     */
    private boolean reclaim(Borrow borrow, long now, IMEInventory<IAEItemStack> net, BaseActionSource src,
            PatternView view) {
        final DimensionalCoord ctl = controllerOf(borrow, view);
        if (ctl == null) {
            // Fact 2 is simply not available for this lease. An unknown state is never "idle", so the copy stays where
            // it is - and the record says so once, instead of being retried blind for the rest of the world's life.
            final boolean installed = patternInstalled(borrow, view);
            problem(borrow, installed
                    ? "the pattern is installed but names no controller: bind one (sneak + left click the machine) and "
                            + "this copy becomes recallable"
                    : "the pattern is gone and the lease recorded no controller, so the machine's state is unknowable: "
                            + "this copy is left in the machine");
            borrow.dead = !installed;
            return false;
        }
        final World controllerWorld = worldOf(ctl.getDimension());
        if (controllerWorld != null && controllerWorld.blockExists(ctl.x, ctl.y, ctl.z)) {
            final TileEntity controller = controllerWorld.getTileEntity(ctl.x, ctl.y, ctl.z);
            // A bound coordinate can stop being a machine: the block was replaced by a hatch or a pipe, or the ledger was
            // written before binding was restricted to controllers. Such a block answers "not active, no recipe"
            // for ever (its progress is the meta entity's, BaseMetaTileEntity.java:932), which would read as idle - so
            // it is refused here instead of trusted by the state below.
            if (controller != null && !isMachine(controller)) {
                problem(borrow, "the bound coordinate is not a machine controller (a hatch, a bus or a pipe): the state "
                        + "of the real machine is unknown, not recalled");
                return false;
            }
        }
        final MachineState machine = state(controllerWorld, ctl.x, ctl.y, ctl.z);
        if (!machine.known) {
            // Unloaded block, a machine torn down, or a pack without GregTech: all three are "cannot decide".
            problem(borrow, "the bound controller cannot be read (not loaded or not a GregTech machine): not recalled");
            return false;
        }
        final DimensionalCoord at = borrow.container();
        final World world = worldOf(at.getDimension());
        if (world == null || !world.blockExists(at.x, at.y, at.z)) {
            problem(borrow, "the container's chunk is not loaded: cannot decide, not recalled");
            return false;
        }
        final TileEntity tile = world.getTileEntity(at.x, at.y, at.z);
        if (tile == null) {
            problem(borrow, "the container is gone, so the copy went with it; the record is dropped");
            borrow.dead = true;
            return false;
        }
        final InventoryAdaptor container = AEIntegration.fluids()
                ? FluidBridge.adaptor(tile, borrow.side()) : InventoryAdaptor.getAdaptor(tile, borrow.side());
        if (container == null) {
            problem(borrow, "the container no longer accepts items on that face; the copy cannot be reached, "
                    + "the record is dropped");
            borrow.dead = true;
            return false;
        }
        if (!heldBy(container, borrow.item())) {
            problem(borrow, "the copy is no longer in the container; nothing left to recall, the record is dropped "
                    + "(a later push re-leases it if the machine needs it again)");
            borrow.dead = true;
            return false;
        }
        if (machine.busy()) {
            if (!settled(container, borrow)) {
                // Normal, silent: the batch is still being fed. Both windows restart, the observation has to be
                // continuous to mean anything.
                borrow.settledSince = -1L;
                borrow.idleSince = -1L;
                return false;
            }
            if (borrow.settledSince < 0) borrow.settledSince = now;
            borrow.idleSince = -1L;
            if (now - borrow.settledSince < CONTROLLER_POLL_GUARD_TICKS) return false;
        } else {
            borrow.settledSince = -1L;
            if (borrow.idleSince < 0) borrow.idleSince = now;
            if (now - borrow.idleSince < CONTROLLER_POLL_GUARD_TICKS) return false;
        }
        if (now - borrow.time() < CONTROLLER_POLL_GUARD_TICKS) return false;
        final ItemStack filter = borrow.item().getItemStack();
        if (filter == null) {
            borrow.dead = true;
            return false;
        }
        if (container.simulateRemove(1, filter, null) == null) {
            problem(borrow, "the container will not give the copy back right now; the record is kept");
            return false;
        }
        final ItemStack taken = container.removeItems(1, filter, null);
        if (taken == null) {
            problem(borrow, "the copy disappeared between the simulate pass and the extraction; the record is dropped");
            borrow.dead = true;
            return false;
        }
        final IAEItemStack refused = net.injectItems(AEItemStack.create(taken), Actionable.MODULATE, src);
        if (refused != null) {
            // Same discipline as lend: a copy the network will not take goes back where it came from, never nowhere.
            final ItemStack back = container.addItems(refused.getItemStack(), InsertionMode.DEFAULT);
            if (back != null) PELogger.getLogger().error("NC recall could not return the copy to the container: "
                    + back.stackSize + " x " + back.getDisplayName() + " at "
                    + at.x + ", " + at.y + ", " + at.z + " (dimension " + at.getDimension() + ")");
            problem(borrow, "the network refused the copy back; it stays in the container and the record is kept");
            return false;
        }
        // Two hosts can hold a record of the same copy into the same face; whoever gets there first retires them all,
        // so the other one cannot go and extract an item that is no longer there.
        forgetPlacement(borrow);
        return true;
    }

    /**
     * True when the container shows nothing but not-consumed copies: the ingredients this interface pushed are gone,
     * i.e. the machine took them into its queue. Copies another record of this host accounts for count as "ours", so a
     * machine holding two different catalysts of two patterns is not mistaken for a machine with ordinary inputs.
     *
     * <p>This is a proxy, not a proof - the container cannot tell "the machine took my ingredients" from "the player
     * emptied it" - which is why it is only used to widen the running case and why it has to hold for
     * {@link #CONTROLLER_POLL_GUARD_TICKS}: a machine that has not taken a new batch in that window is not about to.</p>
     */
    private boolean settled(InventoryAdaptor container, Borrow borrow) {
        final ItemStack mine = borrow.item().getItemStack();
        for (ItemSlot slot : container) {
            final ItemStack stack = slot.getItemStack();
            if (stack == null) continue;
            if (Platform.isSameItemPrecise(stack, mine)) continue;
            if (leasedInto(borrow.container(), borrow.side(), stack)) continue;
            return false;
        }
        return true;
    }

    /** True when some record of this host accounts for that stack sitting in that container face (another NC copy). */
    private boolean leasedInto(DimensionalCoord container, ForgeDirection side, ItemStack stack) {
        if (borrows == null) return false;
        for (Borrow other : borrows) {
            if (other.side() != side || !other.container().isEqual(container)) continue;
            if (Platform.isSameItemPrecise(other.item().getItemStack(), stack)) return true;
        }
        return false;
    }

    /** The controller this record was leased under, or - when it was leased unbound - the one its pattern names today. */
    private static DimensionalCoord controllerOf(Borrow borrow, PatternView view) {
        if (borrow.controller() != null) return borrow.controller();
        return view == null ? null : view.controllerOf(borrow.pattern());
    }

    private static boolean patternInstalled(Borrow borrow, PatternView view) {
        return view != null && view.installed(borrow.pattern());
    }

    /** Drops every record of the same copy into the same face of the same container (see the race note in reclaim). */
    private void forgetPlacement(Borrow borrow) {
        for (Iterator<Borrow> it = ledger().iterator(); it.hasNext();) {
            if (it.next().samePlacement(borrow)) it.remove();
        }
    }

    /**
     * Frees one ledger slot. A stale record goes first - oldest first among those - because the oldest record is exactly
     * the one most likely to be a live lease that is still in its machine, and dropping it would lose the only pointer to
     * an item that is out of the network. Only a ledger that is entirely live drops its oldest record, and a raised
     * {@link #LEDGER_MAX} would only postpone that: 64 records are ~13 kB of tag and 256 would be ~52 kB, which buys
     * nothing once the policy prefers dead records.
     */
    private static void evictOne(List<Borrow> ledger) {
        for (int i = 0; i < ledger.size(); i++) {
            if (ledger.get(i).dead) {
                ledger.remove(i);
                return;
            }
        }
        ledger.remove(0);
    }

    /** Logs one distinct problem per record: a record that stays stuck must not write a line every pass. */
    private void problem(Borrow borrow, String message) {
        if (message == null || message.equals(borrow.lastProblem)) return;
        borrow.lastProblem = message;
        final ItemStack stack = borrow.item() == null ? null : borrow.item().getItemStack();
        final DimensionalCoord at = borrow.container();
        PELogger.getLogger().warn("NC recall: " + message + " [" + (stack == null ? "?" : stack.getDisplayName())
                + " at " + at.x + ", " + at.y + ", " + at.z + " (dimension " + at.getDimension() + ")]");
    }

    /**
     * The world of that dimension, or null when it is not loaded. Read from the server's own world array instead of
     * {@code MinecraftServer.worldServerForDimension} (MinecraftServer.java:780) on purpose: that call creates a world
     * that does not exist yet, and a stale record must never be a reason to load a dimension.
     */
    private static World worldOf(int dim) {
        final MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return null;
        for (WorldServer world : server.worldServers) {
            if (world != null && world.provider.dimensionId == dim) return world;
        }
        return null;
    }

    /** Records one delivered lease, replacing an older record of the same item into the same face of the same block. */
    private void record(IAEItemStack entry, TileEntity container, ForgeDirection side, DimensionalCoord controller,
            int pattern) {
        if (container.getWorldObj() == null) return;
        final IAEItemStack leased = entry.copy();
        leased.setStackSize(1);
        final Borrow record = new Borrow(leased, 1L, new DimensionalCoord(container), side, controller,
                container.getWorldObj().getTotalWorldTime(), pattern);
        final List<Borrow> ledger = ledger();
        for (int i = 0; i < ledger.size(); i++) {
            if (ledger.get(i).samePlacement(record)) {
                ledger.set(i, record);
                return;
            }
        }
        if (ledger.size() >= LEDGER_MAX) evictOne(ledger);
        ledger.add(record);
    }

    /** Digest of a pattern item's own NBT: the ledger's stable name for "which pattern asked for this". */
    public static int patternDigest(ItemStack pattern) {
        if (pattern == null) return 0;
        final NBTTagCompound tag = new NBTTagCompound();
        pattern.writeToNBT(tag);
        return tag.toString().hashCode();
    }

    // ---------------------------------------------------------------- pattern binding

    /**
     * The controller a pattern names, or null.
     *
     * <p>The binding lives inside the pattern item's own tag under {@link #CONTROLLER_KEY}, as the four keys
     * {@code DimensionalCoord} writes - {@code {x:int, y:int, z:int, dim:int}}
     * (appeng/api/util/DimensionalCoord.java:76-81, read back by :97-103). It is read here and nowhere else, so a pattern
     * can carry it through a save, a workbench trip or a terminal round trip without the NC layout being touched.</p>
     */
    public static DimensionalCoord boundController(ItemStack pattern) {
        if (pattern == null || !pattern.hasTagCompound()) return null;
        final NBTTagCompound tag = pattern.getTagCompound();
        if (!tag.hasKey(CONTROLLER_KEY)) return null;
        final NBTTagCompound ctl = tag.getCompoundTag(CONTROLLER_KEY);
        if (!ctl.hasKey("x")) return null;
        return DimensionalCoord.readFromNBT(ctl);
    }

    /**
     * Binds that machine as the pattern's controller. Only call it for a tile {@link #isMachine} accepts - the check is
     * the caller's because it is also the caller that has a player to tell. Rewriting the tag changes the pattern item,
     * so bind while the pattern is in hand: AE2 hashes the pattern NBT for its pattern identity
     * (appeng/helpers/PatternHelper.java:292-312, everything but the "author" key), and a bind of an already installed
     * pattern would leave its crafting-list entry stale until the next rescan.
     */
    public static void bindController(ItemStack pattern, TileEntity controller) {
        if (pattern == null || controller == null || controller.getWorldObj() == null) return;
        final NBTTagCompound tag = pattern.getTagCompound() == null ? new NBTTagCompound() : pattern.getTagCompound();
        final NBTTagCompound ctl = new NBTTagCompound();
        ctl.setInteger("x", controller.xCoord);
        ctl.setInteger("y", controller.yCoord);
        ctl.setInteger("z", controller.zCoord);
        ctl.setInteger("dim", controller.getWorldObj().provider.dimensionId);
        tag.setTag(CONTROLLER_KEY, ctl);
        pattern.setTagCompound(tag);
    }

    /**
     * True for a block that answers for itself as a machine: the controller of a multiblock, or a single block machine.
     * False for everything else - in particular for GregTech's own hatches, buses, mufflers, dynamos, pipes and cables,
     * which are GregTech blocks like any other but can never own a recipe. {@link #isGregTechBlock} is what tells that
     * case apart from "not a GregTech block at all", so a binding attempt can say which mistake was made.
     */
    public static boolean isMachine(TileEntity tile) {
        return tile != null && GT_LOADED && GtBridge.isMachine(tile);
    }

    /**
     * True for any GregTech block, machine or not: GT's own tile entity interface is implemented by every one of them
     * (CommonBaseMetaTileEntity:35 implements IGregTechTileEntity), which is exactly why {@link #isMachine} has to
     * filter instead of asking the block.
     */
    public static boolean isGregTechBlock(TileEntity tile) {
        return tile != null && GT_LOADED && GtBridge.isGregTechBlock(tile);
    }

    /**
     * The state of the machine standing there, or {@link MachineState#UNKNOWN} when there is nothing to ask.
     *
     * <p>Unknown means: no tile, no GT on the pack, or a block whose controller does not expose progress (a cable, a
     * chest, a machine from another mod). Callers must treat unknown as "cannot decide", never as "idle".</p>
     */
    public static MachineState state(World world, int x, int y, int z) {
        if (world == null || !GT_LOADED) return MachineState.UNKNOWN;
        final TileEntity tile = world.getTileEntity(x, y, z);
        if (tile == null) return MachineState.UNKNOWN;
        return GtBridge.state(tile);
    }

    /** What one machine reports about itself; {@link #known} false when nothing could be asked. */
    public static final class MachineState {

        public static final MachineState UNKNOWN = new MachineState(false, false, false, 0, 0);

        public final boolean known;
        public final boolean active;
        public final boolean hasThingsToDo;
        public final int progress;
        public final int maxProgress;

        public MachineState(boolean known, boolean active, boolean hasThingsToDo, int progress, int maxProgress) {
            this.known = known;
            this.active = active;
            this.hasThingsToDo = hasThingsToDo;
            this.progress = progress;
            this.maxProgress = maxProgress;
        }

        /** Busy by either measure; false for {@link #UNKNOWN}, which callers have to check separately. */
        public boolean busy() {
            return known && (active || hasThingsToDo);
        }
    }

    /**
     * Every gregtech reference in this file. Loaded on first use and never before {@link #GT_LOADED} proved the mod is
     * there, which is why it is a nested class and not a method of the outer class.
     */
    private static final class GtBridge {

        private static MachineState state(TileEntity tile) {
            final IMachineProgress progress = progressOf(tile);
            if (progress == null) return MachineState.UNKNOWN;
            try {
                return new MachineState(true, progress.isActive(), progress.hasThingsToDo(), progress.getProgress(),
                        progress.getMaxProgress());
            } catch (RuntimeException e) {
                // A machine in the middle of a teardown can throw from these; an unreadable state is not a decision.
                return MachineState.UNKNOWN;
            }
        }

        /**
         * "A block that answers for a machine", narrower than "a GregTech block".
         *
         * <p>Every GT block entity implements the progress interface (CommonBaseMetaTileEntity:35 implements
         * IGregTechTileEntity, whose IUpgradableMachine extends IMachineProgress), and
         * {@code BaseMetaTileEntity.getMaxProgress} forwards to the meta entity the block carries
         * (BaseMetaTileEntity.java:932). For a hatch or a bus that meta entity is the hatch itself, whose progress is
         * always 0 - so the block would answer "no recipe, not active" for ever. Binding an NC pattern to one would make
         * {@link NCProcessor#state} report idle while the machine runs, and the reclaim would then take the
         * not-consumed copy out mid-batch without anything actually being idle. Both shapes are excluded here:</p>
         * <ul>
         * <li>a pipe or cable block is a {@code BaseMetaPipeEntity} (BaseMetaPipeEntity.java:60): never a controller;</li>
         * <li>a hatch, bus, muffler or dynamo carries an {@code MTEHatch} meta entity (MTEHatch.java:15). Single block
         * machines and multiblock controllers do not: {@code MTEHatch} and {@code MTEBasicMachine} are siblings, both
         * extending MTEBasicTank (MTEBasicMachine.java:105 / MTEBasicTank.java:38), and multiblocks extend
         * MetaTileEntity through MTEMultiBlockBase (MTEMultiBlockBase.java:160), so neither family is cut into.</li>
         * </ul>
         */
        private static boolean isMachine(TileEntity tile) {
            if (tile instanceof BaseMetaPipeEntity) return false;
            if (tile instanceof IGregTechTileEntity) {
                final IMetaTileEntity meta = ((IGregTechTileEntity) tile).getMetaTileEntity();
                if (meta instanceof MTEHatch) return false;
            }
            return progressOf(tile) != null || tile instanceof IGregTechTileEntity;
        }

        private static boolean isGregTechBlock(TileEntity tile) {
            return tile instanceof IGregTechTileEntity;
        }

        /** The GT TE answers for itself (gregtech/api/util/GTUtility.java:3618 tests the tile entity); otherwise the
         *  meta entity behind it does (gregtech/api/interfaces/tileentity/IGregTechTileEntity.java:49). */
        private static IMachineProgress progressOf(TileEntity tile) {
            if (tile instanceof IMachineProgress) return (IMachineProgress) tile;
            if (tile instanceof IGregTechTileEntity) {
                final IMetaTileEntity meta = ((IGregTechTileEntity) tile).getMetaTileEntity();
                if (meta instanceof IMachineProgress) return (IMachineProgress) meta;
            }
            return null;
        }
    }
}
