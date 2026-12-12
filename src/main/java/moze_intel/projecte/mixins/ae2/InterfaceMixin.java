package moze_intel.projecte.mixins.ae2;

import appeng.api.config.InsertionMode;
import appeng.me.GridAccessException;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.networking.ticking.TickingRequest;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.util.DimensionalCoord;
import appeng.helpers.DualityInterface;
import appeng.helpers.IInterfaceHost;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.storage.MEMonitorPassThrough;
import appeng.tile.inventory.AppEngInternalInventory;
import appeng.util.InventoryAdaptor;
import appeng.util.inv.WrapperInvSlot;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import moze_intel.projecte.integration.ae2.AEBlock;
import moze_intel.projecte.integration.ae2.AETier;
import moze_intel.projecte.integration.ae2.InfiniteReturnInventory;
import moze_intel.projecte.integration.ae2.ItemNCEncodedPattern;
import moze_intel.projecte.integration.ae2.NCPatternDetails;
import moze_intel.projecte.integration.ae2.NCProcessor;
import moze_intel.projecte.integration.ae2.PEPartPagedInterface;
import moze_intel.projecte.integration.ae2.PagedTier;
import moze_intel.projecte.integration.ae2.TilePagedInterface;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Grows the pattern inventory of our interface hosts to the tier sized page book.
 *
 * <p>695 DualityInterface:115 allocates NUMBER_OF_PATTERN_SLOTS = 9 and :129 builds the inventory as 9 * 4 = 36 slots,
 * i.e. exactly one 9x4 page, for every interface in the game. The tier owns the real size here, so the array is
 * replaced by a larger copy on each path that can hand it out or read it back:</p>
 * <ul>
 * <li>{@code getPatterns} (695:549) - runs on both sides, so the container the client builds and the container the
 * server builds agree on the page count. The block form only reaches {@code initialize} on the server
 * (695 TileInterface:133-137 is called from TickHandler:178-188, which queues ready tiles under {@code Type.SERVER}
 * alone: "for now there is no reason to care about this on the client"), and the client tile never reads this NBT
 * (695 AEBaseTile:152-191 syncs through writeToStream/readFromStream), so a client side inventory would stay at 36
 * slots and clamp the GUI to 1/1.</li>
 * <li>{@code initialize} (695:1473) - the server ready path for the block form, and the hook callers such as
 * AEGuiHandler use to force a resize.</li>
 * <li>{@code readFromNBT} (695:272) - 695 AppEngInternalInventory:214-227 only fills slots the array already has, so
 * the array has to be sized from the tag before AE reads it.</li>
 * </ul>
 *
 * <p>The return area is grown the same way. 695 DualityInterface:128 allocates the 9 slots of :113 and :130 wraps that
 * array in the slot adaptor the per-tick work loop pushes through (695:862-864). The array and that adaptor therefore
 * have to be replaced together: a stale adaptor would keep addressing the old array while every other reader already
 * sees the new one, so a machine pushing into page two and the interface draining slot zero would talk past each
 * other. 695:575-578 is the same assignment as a public setter. The unlimited tier installs
 * {@link InfiniteReturnInventory} instead of a bigger array, which hands every write to the grid item inventory (695
 * DualityInterface:131-136, refilled on every grid change at :580-590) and only keeps what the network refuses.</p>
 *
 * <p>W50 adds the NC lease to the same mixin. A pattern carrying "not consumed" inputs cannot lean on the CPU to hold
 * them (NCPatternDetails explains why at length: CraftingCPUCluster.java:808-836 leases from the CPU's own
 * MECraftingInventory, which only ever holds the condensed inputs of the plan), so the interface leases them itself out
 * of the network on every push, hands them to the machine next to it, and records the hand-over in a ledger on its own
 * tag. Three properties of that lease are deliberate:</p>
 * <ul>
 * <li><b>What was lent is taken back by {@link NCProcessor#pollRecall}, not here.</b> The item sits in the machine,
 * which is also what GregTech's not-consumed semantics want: the machine keeps the ingredient and reuses it for the next
 * recipe. Taking it out is therefore a decision about a machine that may be running, so it is not made at push time -
 * the ledger remembers item, container position, container face, bound controller, time and pattern
 * ({@link NCProcessor.Borrow}), and this mixin only hands the ledger the tick to work on. The three triggers (lease
 * expiry, a network that cannot hand the copy out, a pattern that is no longer installed) and the three safety gates
 * (readable controller, settled container or settled idle window, guard window since the push) all live in
 * {@code NCProcessor}, so the decision is testable without a grid.</li>
 * <li><b>A machine that already holds the item is skipped.</b> Pushing a second copy would make the machine hold two
 * stacks of one not-consumed ingredient, and a machine that already has it needs no further lease.</li>
 * <li><b>Only the Yuheng tier is touched.</b> The tier lookup this mixin already owns decides that
 * ({@link #pe$ncTier}), so dark matter and red matter hosts - and AE2's own block and part interfaces, whose lookup
 * answers null - run the untouched code path: no preflight, no extraction, no record, and no ledger read or write.</li>
 * </ul>
 */
@Mixin(value = DualityInterface.class, remap = false)
public abstract class InterfaceMixin implements InfiniteReturnInventory.Network, NCProcessor.Host,
        NCProcessor.PatternView {
    @Mutable @Shadow @Final private AppEngInternalInventory patterns;
    @Shadow @Final private IInterfaceHost iHost;
    @Mutable @Shadow @Final private int[] sides;
    @Shadow private AppEngInternalInventory storage;
    @Shadow private WrapperInvSlot slotInv;
    @Shadow public boolean sharedInventory;
    @Shadow @Final private MEMonitorPassThrough<IAEItemStack> items;
    /** 695 DualityInterface:122, the proxy the storage grid of the network is reached through (695:186-200). */
    @Shadow @Final protected AENetworkProxy gridProxy;
    /** 695 DualityInterface:124, assigned from the {@code MachineSource} at :172-173: the action source this host uses
     *  for its own network work (:877 passes it to the crafting tracker). */
    @Shadow @Final private BaseActionSource mySource;
    /** 695 DualityInterface:181-183, AE2's own "persist me" call. */
    @Shadow public abstract void saveChanges();

    /** Cached tier of the return area; the accessors below sit on the neighbour push path, so the block lookup is done
     *  once per host instead of once per write. Null until the first lookup, and whenever the host is not ours. */
    private AETier pe$returnTier;

    /**
     * What {@link InfiniteReturnInventory} injects into. 695 DualityInterface:131-136 keeps this pass-through for the
     * life of the interface and 695:580-590 re-points its internal monitor on every grid change, so the receiver reads it
     * through this accessor on each write instead of caching a monitor of its own.
     */
    @Override
    public IMEInventory<IAEItemStack> pe$networkInventory() {
        return items;
    }

    @Inject(method = "getPatterns()Lappeng/tile/inventory/AppEngInternalInventory;", at = @At("HEAD"))
    private void pe$ensurePages(CallbackInfoReturnable<AppEngInternalInventory> cir) {
        pe$grow(pe$pagesTarget());
        pe$ensureReturnArea();
    }

    @Inject(method = "initialize()V", at = @At("HEAD"))
    private void pe$resize(CallbackInfo ci) {
        pe$grow(pe$pagesTarget());
        pe$ensureReturnArea();
    }

    @Inject(method = "readFromNBT(Lnet/minecraft/nbt/NBTTagCompound;)V", at = @At("HEAD"))
    private void pe$resizeBeforeLoad(NBTTagCompound tag, CallbackInfo ci) {
        final int target = pe$pagesTarget();
        if (target != 0) pe$grow(Math.max(pe$savedSlots(tag, "patterns", pe$pageSlots(1)), target));
        // 695 DualityInterface:323 reads the return area straight after this HEAD, so it has to be sized before that.
        final AETier tier = pe$returnAreaTier();
        if (tier == null) return;
        if (tier.returnUnlimited()) {
            pe$ensureReturnArea();
            return;
        }
        pe$growReturnArea(
                Math.max(pe$savedSlots(tag, "storage", DualityInterface.NUMBER_OF_STORAGE_SLOTS), tier.returnSlots()));
    }

    /**
     * The three readers of the return array. Any of them can be the first call after a load or after placement, and
     * every caller keeps its own reference to what it gets back (695 DualityInterface:600-602, :913-931, :933-935), so
     * the array has to be the tier sized one before it is handed out rather than grown later.
     */
    @Inject(method = "getStorage()Lappeng/tile/inventory/AppEngInternalInventory;", at = @At("HEAD"))
    private void pe$returnAreaOnGetStorage(CallbackInfoReturnable<AppEngInternalInventory> cir) {
        pe$ensureReturnArea();
    }

    @Inject(method = "getInternalInventory()Lnet/minecraft/inventory/IInventory;", at = @At("HEAD"))
    private void pe$returnAreaOnGetInternalInventory(CallbackInfoReturnable<IInventory> cir) {
        pe$ensureReturnArea();
    }

    @Inject(method = "getInventoryByName(Ljava/lang/String;)Lnet/minecraft/inventory/IInventory;", at = @At("HEAD"))
    private void pe$returnAreaOnGetInventoryByName(String name, CallbackInfoReturnable<IInventory> cir) {
        pe$ensureReturnArea();
    }

    /**
     * The slot range an outside inventory enumerates. Hooked at HEAD, not at RETURN: the whole method body is
     * {@code return this.sides} (695:614-616), so growing the range in place makes that body return it - no
     * cancellation, no array per call and no second copy of the range to keep in step.
     */
    @Inject(method = "getAccessibleSlotsFromSide(I)[I", at = @At("HEAD"))
    private void pe$returnAreaOnAccessibleSlots(int side, CallbackInfoReturnable<int[]> cir) {
        pe$ensureReturnArea();
    }

    /** 695 AppEngInternalInventory:192-204 writes every slot as "#<index>", so the tag itself states the saved size. */
    private int pe$savedSlots(NBTTagCompound tag, String name, int floor) {
        int saved = floor;
        for (Object key : tag.getCompoundTag(name).func_150296_c()) {
            final String slot = (String) key;
            if (slot.startsWith("#")) try { saved = Math.max(saved, Integer.parseInt(slot.substring(1)) + 1); }
            catch (NumberFormatException ignored) {}
        }
        return saved;
    }

    /**
     * Pattern slots this host needs, or 0 when the host is not one of ours.
     *
     * <p>AE2's own block and part interfaces share this class and have to keep the 36 slots AE2 allocates, so they are
     * never resized. They must be excluded explicitly: their tile is not an AEBlock, so AEBlock.tier falls back to
     * AETier.DARK, which already asks for three pages (AETier:4) - not the "nothing to grow" value AE2's own 36 slot
     * default would suggest.</p>
     */
    private int pe$pagesTarget() {
        if (iHost == null) return 0;
        // Part form: a cable bus has no block metadata, the tier on the part decides.
        if (iHost instanceof PagedTier) return pe$pageSlots(((PagedTier) iHost).pe$pages());
        // 695 DualityInterface:896 returns the host itself for a tile host and null for a part.
        final TileEntity tile = iHost.getTileEntity();
        if (tile == null) return 0;
        if (!(tile instanceof TilePagedInterface)
                && !tile.getClass().getName().startsWith("moze_intel.projecte.integration.ae2.FluidBridge$")) return 0;
        return pe$pageSlots(AEBlock.tier(tile).pages);
    }

    /** One page is 695 DualityInterface:115 NUMBER_OF_PATTERN_SLOTS (9) rows of four, i.e. the 4 * 9 slots of :129. */
    private int pe$pageSlots(int pages) {
        return pages * DualityInterface.NUMBER_OF_PATTERN_SLOTS * 4;
    }

    private void pe$grow(int target) {
        if (target <= 0 || patterns == null || patterns.getSizeInventory() >= target) return;
        final AppEngInternalInventory replacement = new AppEngInternalInventory((DualityInterface) (Object) this, target);
        for (int i = 0; i < patterns.getSizeInventory(); i++) {
            replacement.setInventorySlotContents(i, patterns.getStackInSlot(i));
        }
        patterns = replacement;
    }

    /**
     * Tier of the return area, or null when this host is not one of ours.
     *
     * <p>Same two exclusions as {@link #pe$pagesTarget()}: AE2's own block and part interfaces share this class and keep
     * the 9 slots of 695 DualityInterface:113.</p>
     */
    private AETier pe$returnAreaTier() {
        if (pe$returnTier == null) pe$returnTier = pe$lookupReturnTier();
        return pe$returnTier;
    }

    private AETier pe$lookupReturnTier() {
        if (iHost == null) return null;
        if (iHost instanceof PEPartPagedInterface) return ((PEPartPagedInterface) iHost).pe$tier();
        // 695 DualityInterface:896 returns the host itself for a tile host and null for a part.
        final TileEntity tile = iHost.getTileEntity();
        if (tile == null) return null;
        if (!(tile instanceof TilePagedInterface)
                && !tile.getClass().getName().startsWith("moze_intel.projecte.integration.ae2.FluidBridge$")) return null;
        return AEBlock.tier(tile);
    }

    /** Grows or replaces the return area of this host to what its tier asks for; a no-op once that is done. */
    private void pe$ensureReturnArea() {
        // 695 DualityInterface:143, set by 695 PartP2PInterface:217-230: a P2P tunnel hands this duality the storage of
        // another one and rebuilds slotInv around it. Resizing that array would detach the tunnel, so the tier keeps out.
        if (sharedInventory) return;
        final AETier tier = pe$returnAreaTier();
        if (tier == null) return;
        if (tier.returnUnlimited()) {
            pe$wirelessReturnArea();
        } else {
            pe$growReturnArea(tier.returnSlots());
        }
        pe$growSides();
    }

    private void pe$wirelessReturnArea() {
        if (storage instanceof InfiniteReturnInventory) return;
        final DualityInterface self = (DualityInterface) (Object) this;
        final InfiniteReturnInventory receiver =
                new InfiniteReturnInventory(self, DualityInterface.NUMBER_OF_STORAGE_SLOTS);
        pe$carryOver(receiver, DualityInterface.NUMBER_OF_STORAGE_SLOTS);
        receiver.setTileEntity(self);
        pe$replaceReturnArea(receiver);
    }

    /**
     * The sided slot range every outside inventory reads. 695 DualityInterface:118 builds one fixed 0..8 array and
     * :614-616 hands it to every side alike; 695 WrapperMCISidedInventory:23 captures it, and 695
     * WrapperInventoryRange:58-60 turns its length into the slot count, so an interface with a grown array behind an
     * unchanged range is still a nine slot machine to the machine standing next to it. Replaced in place, and only when
     * the length differs, because this sits on every external slot enumeration.
     *
     * <p>The range is side independent on purpose: 695 ignores the side argument and returns the field, so every
     * direction - ForgeDirection.UNKNOWN (-1) included - gets the same array.</p>
     */
    private void pe$growSides() {
        final int size = storage == null ? DualityInterface.NUMBER_OF_STORAGE_SLOTS : storage.getSizeInventory();
        if (sides != null && sides.length == size) return;
        final int[] range = new int[size];
        for (int i = 0; i < size; i++) range[i] = i;
        sides = range;
    }

    /**
     * Finite tiers: a bigger array next to a rebuilt slot adaptor. Both writes are needed - 695 DualityInterface:862-864
     * pushes every planned item through {@code slotInv}, so replacing the array alone would leave the work loop writing
     * into the array that nothing reads any more, and every other reader (695:600, :913, :933) would see the new one.
     */
    private void pe$growReturnArea(int target) {
        if (storage == null || target <= 0) return;
        if (!(storage instanceof InfiniteReturnInventory) && storage.getSizeInventory() >= target) return;
        final AppEngInternalInventory grown = new AppEngInternalInventory(null, target);
        pe$carryOver(grown, Math.min(storage.getSizeInventory(), target));
        // 695 AppEngInternalInventory:246 attaches the change listener, and :113-135 reports every single write to it.
        // Attaching after the copy keeps 695 DualityInterface:204-222 (updatePlan per slot) out of the resize itself.
        grown.setTileEntity((DualityInterface) (Object) this);
        pe$replaceReturnArea(grown);
    }

    private void pe$carryOver(AppEngInternalInventory target, int slots) {
        if (storage == null) return;
        for (int i = 0; i < slots && i < storage.getSizeInventory(); i++) {
            target.setInventorySlotContents(i, storage.getStackInSlot(i));
        }
    }

    private void pe$replaceReturnArea(AppEngInternalInventory replacement) {
        storage = replacement;
        // 695 DualityInterface:575-578 is this assignment as a public setter; the two must never drift apart.
        slotInv = new WrapperInvSlot(storage);
    }

    /** The NC component of this host: ledger, lease and pattern binding all live there, so this class only delegates. */
    private NCProcessor pe$nc;
    /** The NC entries the armed push has to lease on its first {@code addItems} call; null when nothing is armed. */
    private IAEItemStack[] pe$ncWanted;
    /** Digest of the pattern that armed the lease (see {@link NCProcessor.Borrow#pattern()}). */
    private int pe$ncPattern;
    /** The controller that pattern names, or null; recorded with the lease so the reclaim stage can read the machine. */
    private DimensionalCoord pe$ncController;
    /**
     * The (tile, face) of the last adaptor {@code pushPattern} asked for. 695 DualityInterface:1106 asks for it and
     * :1120 pushes through it inside the same loop iteration, so the addItems hook below can name the container it is
     * pushing into; the RETURN hook clears it. Same thread by construction - pushPattern only runs from the server tick.
     */
    private static final ThreadLocal<Pe$LeaseTarget> PE$TARGET = ThreadLocal.withInitial(Pe$LeaseTarget::new);

    /**
     * The container an adaptor belongs to, plus the face of it the push goes into.
     *
     * <p>Needed because an adaptor does not know its own coordinates: 695 DualityInterface:1106 builds it as
     * {@code InventoryAdaptor.getAdaptor(te, s.getOpposite())}, and that is the call the redirect below reads the two
     * arguments from. The face is the container's, not the interface's - {@code s} is the interface to neighbour
     * direction, {@code s.getOpposite()} is the neighbour's face towards the interface - because that is the side a
     * later reclaim has to read the container's slots through ({@code ISidedInventory.getAccessibleSlotsFromSide}).</p>
     *
     * <p>One holder per thread, rewritten instead of allocated: this sits on every {@code pushPattern} of every
     * interface in the game, and an object per candidate direction would be a real tax on hosts that never lease
     * anything.</p>
     */
    private static final class Pe$LeaseTarget {

        private TileEntity tile;
        private ForgeDirection side = ForgeDirection.UNKNOWN;

        private void set(TileEntity tile, ForgeDirection side) {
            this.tile = tile;
            this.side = side;
        }

        private void clear() {
            this.tile = null;
            this.side = ForgeDirection.UNKNOWN;
        }
    }

    /**
     * True only on the Yuheng tier ({@link AETier#GEM}): the NC lease is that tier's feature alone.
     *
     * <p>A dark matter or red matter host carries patterns as well and keeps the grown pattern pages and return area,
     * but it must behave exactly as it would without any NC support: no ledger read, no {@link NCProcessor} call, no tag
     * write. Every entry point below is behind this one test, and the consequence is that {@code pe$nc} stays null
     * there - which is the state the tick ({@code pe$recallTick}), the ticking request ({@code pe$stayAwakeForRecall},
     * {@code pe$awakeAfterLoad}) and {@code pe$saveBorrows} already answer on, each one returning before it touches any
     * of it.</p>
     */
    private boolean pe$ncTier() {
        return pe$returnAreaTier() == AETier.GEM;
    }

    /** {@link NCProcessor.Host}: how the reclaim stage and the GUI reach the ledger without touching a mixin type. */
    @Override
    public NCProcessor pe$ncProcessor() {
        if (pe$nc == null) pe$nc = new NCProcessor();
        return pe$nc;
    }

    // ---------------------------------------------------------------- recall driver

    /**
     * How often this host re-reads its own pattern inventory for the reclaim, in ticks: 200 = 10 seconds.
     *
     * <p>Only patterns of our own item are ever hashed ({@code NCProcessor.patternDigest} writes the stack to NBT and
     * hashes the text), so a host whose pages carry no NC pattern does a handful of {@code instanceof} checks every ten
     * seconds and nothing else. The throttle exists because the answer only changes when a player edits the page.</p>
     */
    private static final int PE$PATTERN_SCAN_TICKS = 200;

    /** Controller each installed NC pattern names today, by pattern digest; rebuilt by {@link #pe$scanPatterns}. */
    private Map<Integer, DimensionalCoord> pe$ncControllers;
    /**
     * Digests of the NC patterns installed right now, or null before the first scan. Null answers "still installed" to
     * every question, so a lease is never called dead by a scan that has not happened yet.
     */
    private int[] pe$ncInstalled;
    /** World time of the last pattern scan; 0 until the first one, so the first tick always scans. */
    private long pe$ncScannedAt;

    /** {@link NCProcessor.PatternView}: what the pattern of that digest names today. */
    @Override
    public DimensionalCoord controllerOf(int digest) {
        return pe$ncControllers == null ? null : pe$ncControllers.get(digest);
    }

    /** {@link NCProcessor.PatternView}: whether a pattern of that digest is still on one of our pages. */
    @Override
    public boolean installed(int digest) {
        if (pe$ncInstalled == null) return true;
        for (int live : pe$ncInstalled) {
            if (live == digest) return true;
        }
        return false;
    }

    /**
     * The reclaim pass, hung on the tick this host already gets from the grid: 695 DualityInterface:666 is called when
     * the node's rate is due (695 TickManagerCache:72-77) and only on the server's thread, so no scheduler and no
     * thread check of our own is needed.
     *
     * <p>Three triggers are read here and acted on in {@code NCProcessor}: the lease of a record has expired, the
     * network could not hand out a copy the ledger says exists ({@code markContested}, called from the push preflight
     * below), and a pattern that is no longer on any page. The pass itself is throttled inside
     * {@link NCProcessor#pollRecall}, so this hook costs a null check on an interface that never leased anything.</p>
     */
    @Inject(method = "tickingRequest(Lappeng/api/networking/IGridNode;I)Lappeng/api/networking/ticking/TickRateModulation;", at = @At("HEAD"))
    private void pe$recallTick(CallbackInfoReturnable<TickRateModulation> cir) {
        // The return value is not replaced here (RETURN does that); the parameter is mandatory because the target
        // returns TickRateModulation and Mixin rejects a handler without the matching callback argument.
        final NCProcessor nc = pe$nc;
        if (nc == null || !nc.active()) return;
        final TileEntity host = iHost == null ? null : iHost.getTileEntity();
        if (host == null) return;
        final World world = host.getWorldObj();
        // A client side duality has no ledger of its own and no grid storage to return an item to.
        if (world == null || world.isRemote) return;
        final long now = world.getTotalWorldTime();
        pe$scanPatterns(now);
        try {
            if (nc.pollRecall(now, pe$networkItems(), mySource, this) > 0) saveChanges();
        } catch (Throwable failed) {
            // The recall must never reach the grid's tick: one bad machine would otherwise stop this node for good.
            PELogger.getLogger().warn("NC recall pass aborted: " + failed);
        }
    }

    /**
     * Keeps the host ticking while it still owes the network a copy.
     *
     * <p>SLEEP is not a hint: 695 TickManagerCache:97-99 answers it with {@code sleepDevice} (:195-206), which takes the
     * node out of the awake queue, and only {@code alertDevice} or a grid change puts it back - a sleeping interface
     * would never look at its ledger again and the lease would outlive its purpose. Asking for SLOWER instead keeps the
     * node awake at the slow end (695 TickRates:17 caps Interface at 120 ticks, i.e. one check every six seconds at
     * worst); the windows the decision uses are counted in world time, so the slower rate only delays a recall, it never
     * shortens a guard.</p>
     */
    @Inject(method = "tickingRequest(Lappeng/api/networking/IGridNode;I)Lappeng/api/networking/ticking/TickRateModulation;", at = @At("RETURN"), cancellable = true)
    private void pe$stayAwakeForRecall(CallbackInfoReturnable<TickRateModulation> cir) {
        if (cir.getReturnValue() != TickRateModulation.SLEEP) return;
        final NCProcessor nc = pe$nc;
        if (nc == null || !nc.active()) return;
        cir.setReturnValue(TickRateModulation.SLOWER);
    }

    /**
     * Same for the very first tick after a load: 695 TickManagerCache:143-156 asks {@code getTickingRequest} once, when
     * the node is added, and an interface whose ledger was just read from its tag would be registered asleep and never
     * get the tick above. The request is replaced rather than mutated - its fields are final
     * (695 TickingRequest:28-47).</p>
     */
    @Inject(method = "getTickingRequest(Lappeng/api/networking/IGridNode;)Lappeng/api/networking/ticking/TickingRequest;", at = @At("RETURN"), cancellable = true)
    private void pe$awakeAfterLoad(CallbackInfoReturnable<TickingRequest> cir) {
        final NCProcessor nc = pe$nc;
        if (nc == null || !nc.active()) return;
        final TickingRequest request = cir.getReturnValue();
        if (request == null || !request.isSleeping) return;
        cir.setReturnValue(new TickingRequest(request.minTickRate, request.maxTickRate, false, request.canBeAlerted));
    }

    /** Rebuilds the {@link NCProcessor.PatternView} answer of this host from its own pattern pages. */
    private void pe$scanPatterns(long now) {
        if (pe$ncScannedAt != 0 && now - pe$ncScannedAt < PE$PATTERN_SCAN_TICKS) return;
        pe$ncScannedAt = now;
        if (patterns == null) {
            pe$ncControllers = new HashMap<>();
            pe$ncInstalled = new int[0];
            return;
        }
        final int[] digests = new int[patterns.getSizeInventory()];
        int found = 0;
        final Map<Integer, DimensionalCoord> controllers = new HashMap<>();
        for (int i = 0; i < digests.length; i++) {
            final ItemStack stack = patterns.getStackInSlot(i);
            // Only our own item can carry a lease, and hashing a stack is the expensive half of this scan.
            if (stack == null || !(stack.getItem() instanceof ItemNCEncodedPattern)) continue;
            final int digest = NCProcessor.patternDigest(stack);
            digests[found++] = digest;
            final DimensionalCoord controller = NCProcessor.boundController(stack);
            if (controller != null) controllers.put(digest, controller);
        }
        pe$ncControllers = controllers;
        pe$ncInstalled = found == digests.length ? digests : Arrays.copyOf(digests, found);
    }

    /**
     * The NC lease, part one of three: decide whether this push may happen at all.
     *
     * <p>Runs before the untouched body and only ever reads. It answers false - which cancels pushPattern with false,
     * exactly the value AE2's own "no target" path returns (:1151-1153) - when no direction of this host can take the
     * pattern's NC entries, i.e. when not one of them either already holds an entry or can be fed one from the network.
     * That answer is the retry signal: the CPU puts the whole crafting inventory back
     * (CraftingCPUCluster.java:943-951) and comes back to the task on the next tick (:959-963 drops it from this tick's
     * workable list only, and workableTasks is rebuilt from tasks at :710-711), so a network that is temporarily short of
     * an NC item costs one tick instead of an exception.</p>
     */
    @Inject(method = "pushPattern(Lappeng/api/networking/crafting/ICraftingPatternDetails;Lnet/minecraft/inventory/InventoryCrafting;)Z", at = @At("HEAD"), cancellable = true)
    private void pe$armNcLease(ICraftingPatternDetails patternDetails, InventoryCrafting table,
            CallbackInfoReturnable<Boolean> cir) {
        pe$ncWanted = null;
        pe$ncController = null;
        // Not a Yuheng host (the other two tiers of ours, and AE2's own block and part interfaces, whose lookup answers
        // null): nothing below runs, so the push is byte for byte the one this mixin performs without NC support.
        if (!pe$ncTier()) return;
        if (!(patternDetails instanceof NCPatternDetails)) return;
        final NCPatternDetails details = (NCPatternDetails) patternDetails;
        if (!details.hasNC()) return;
        final IAEItemStack[] wanted = details.ncInputs();
        final IMEInventory<IAEItemStack> net = pe$networkItems();
        if (net == null) return;
        if (!pe$feasible(wanted, net)) {
            // Second recall trigger: the network cannot hand out a copy this ledger says a machine already holds, which
            // is the contention the reclaim exists for - the CPU is blocked on exactly this item. The records of the
            // missing entries are marked so the next pass looks at them first, without waiting for their lease to
            // expire; whether they may actually be taken is still decided by the safety gates in NCProcessor.
            pe$ncProcessor().markContested(wanted, net, mySource);
            cir.setReturnValue(false);
            return;
        }
        pe$ncWanted = wanted;
        pe$ncPattern = NCProcessor.patternDigest(details.getPattern());
        pe$ncController = NCProcessor.boundController(details.getPattern());
    }

    /**
     * The face this host pushes through when AE2 asks for {@code side}: the face the player chose for a Yuheng part,
     * and the face AE2 asked for on every other host.
     *
     * <p>The substitution sits at the adaptor, not in {@code getTargets()}: that set also decides blocking mode (695
     * DualityInterface:1101 {@code containsItems} under {@code isBlocking}), the crafter icon, {@code pushItemsOut} and
     * {@code notifyPushedPattern}, all of which stay on the mount side - and the neighbour itself is still the tile the
     * mount side points at. Only the face handed to that neighbour's own {@code ISidedInventory} moves.</p>
     *
     * <p>Both call sites below and {@link #pe$feasible} go through this one method, so the NC pre-check and the push
     * can never disagree about the face.</p>
     */
    private ForgeDirection pe$pushFace(ForgeDirection side) {
        if (this.iHost instanceof PEPartPagedInterface) {
            return ((PEPartPagedInterface) this.iHost).pe$pushFace();
        }
        return side;
    }

    /**
     * The NC lease, part two of three: name the container. 695 DualityInterface:1106 gets its adaptor from this static
     * call, so the redirect sees the tile and the face; the adaptor itself is built exactly as before.
     *
     * <p>An instance handler on a static target is what lets the redirect read {@code iHost}: the pushed side becomes
     * the part's chosen face, and the ledger records that same face, because the lease later lends through the adaptor
     * of the face that actually received the items (695 DualityInterface:1116-1122).</p>
     */
    @Redirect(method = "pushPattern(Lappeng/api/networking/crafting/ICraftingPatternDetails;Lnet/minecraft/inventory/InventoryCrafting;)Z",
        at = @At(value = "INVOKE",
            target = "Lappeng/util/InventoryAdaptor;getAdaptor(Ljava/lang/Object;Lnet/minecraftforge/common/util/ForgeDirection;)Lappeng/util/InventoryAdaptor;"), require = 0)
    private InventoryAdaptor pe$noteTarget(Object te, ForgeDirection side) {
        final ForgeDirection face = pe$pushFace(side);
        PE$TARGET.get().set(te instanceof TileEntity ? (TileEntity) te : null, face);
        return InventoryAdaptor.getAdaptor(te, face);
    }

    /** AE2FC transforms the factory call before Mixin applies; record the same target on that path. */
    @Redirect(method = "pushPattern(Lappeng/api/networking/crafting/ICraftingPatternDetails;Lnet/minecraft/inventory/InventoryCrafting;)Z",
        at = @At(value = "INVOKE",
            target = "Lcom/glodblock/github/coremod/hooker/CoreModHooks;wrapInventory(Lnet/minecraft/tileentity/TileEntity;Lnet/minecraftforge/common/util/ForgeDirection;)Lappeng/util/InventoryAdaptor;"), require = 0)
    private InventoryAdaptor pe$noteFluidTarget(TileEntity tile, ForgeDirection side) {
        final ForgeDirection face = pe$pushFace(side);
        PE$TARGET.get().set(tile, face);
        return moze_intel.projecte.integration.ae2.FluidBridge.adaptor(tile, face);
    }

    /**
     * The NC lease, part three of three: lease before the first item of the push goes in.
     *
     * <p>695 DualityInterface:1116-1122 first proves with {@code acceptsItems} that the table fits through this adaptor
     * and then pushes slot by slot through {@code ad.addItems}. Hooking the push itself is what makes the lease exact:
     * the adaptor is the one AE2 already accepted the pattern for, the face it belongs to is known, and the NC item
     * reaches the container before the ingredients it is paired with - the other order would let a machine run one
     * recipe without its catalyst. Non-NC pushes go straight through to the untouched call.</p>
     */
    @Redirect(method = "pushPattern(Lappeng/api/networking/crafting/ICraftingPatternDetails;Lnet/minecraft/inventory/InventoryCrafting;)Z",
        at = @At(value = "INVOKE",
            target = "Lappeng/util/InventoryAdaptor;addItems(Lnet/minecraft/item/ItemStack;Lappeng/api/config/InsertionMode;)Lnet/minecraft/item/ItemStack;"))
    private ItemStack pe$leaseThenAdd(InventoryAdaptor ad, ItemStack stack, InsertionMode mode) {
        final IAEItemStack[] wanted = pe$ncWanted;
        pe$ncWanted = null; // one lease attempt per push, whatever it answers
        if (wanted != null) {
            final Pe$LeaseTarget holder = PE$TARGET.get();
            final TileEntity container = holder.tile;
            final ForgeDirection side = holder.side;
            holder.clear();
            final int leased = pe$ncProcessor().lend(wanted, ad, pe$networkItems(), mySource, mode, container, side,
                    pe$ncController, pe$ncPattern);
            if (leased > 0) saveChanges();
        }
        return ad.addItems(stack, mode);
    }

    /** Disarms the lease and the container of this push; runs on every return path of the untouched body. */
    @Inject(method = "pushPattern(Lappeng/api/networking/crafting/ICraftingPatternDetails;Lnet/minecraft/inventory/InventoryCrafting;)Z", at = @At("RETURN"))
    private void pe$disarmNcLease(ICraftingPatternDetails patternDetails, InventoryCrafting table,
            CallbackInfoReturnable<Boolean> cir) {
        pe$ncWanted = null;
        pe$ncController = null;
        PE$TARGET.get().clear();
    }

    /** Is there a direction this host may push into that can take every NC entry? Read only. */
    private boolean pe$feasible(IAEItemStack[] wanted, IMEInventory<IAEItemStack> net) {
        final TileEntity host = iHost == null ? null : iHost.getTileEntity();
        if (host == null) return false;
        final World world = host.getWorldObj();
        if (world == null) return false;
        // The same neighbour walk 695 DualityInterface:1071-1106 does, not the same filtering: this only has to answer
        // "can any of them take it", and every extra candidate can only make the answer more permissive, never wrong.
        for (ForgeDirection side : iHost.getTargets()) {
            final TileEntity tile = world.getTileEntity(host.xCoord + side.offsetX, host.yCoord + side.offsetY,
                    host.zCoord + side.offsetZ);
            if (tile == null) continue;
            // The same face rule pushPattern uses (pe$pushFace), so a lease this pre-check clears is one the push can
            // really honour; on the block form the rule is the identity and nothing changes.
            final ForgeDirection face = pe$pushFace(side.getOpposite());
            final InventoryAdaptor ad = moze_intel.projecte.integration.ae2.AEIntegration.fluids()
                    ? moze_intel.projecte.integration.ae2.FluidBridge.adaptor(tile, face)
                    : InventoryAdaptor.getAdaptor(tile, face);
            if (ad == null) continue;
            boolean ready = true;
            for (IAEItemStack entry : wanted) {
                if (!pe$ncProcessor().canLend(entry, ad, net, mySource)) {
                    ready = false;
                    break;
                }
            }
            if (ready) return true;
        }
        return false;
    }

    /** The network's item storage: what every lease and every return goes through. */
    private IMEInventory<IAEItemStack> pe$networkItems() {
        try {
            final IStorageGrid storage = gridProxy.getStorage();
            // IStorageGrid is an IStorageMonitorable (695 IStorageGrid.java:28), so this is the same inventory AE2's own
            // interface hands to the grid at 695 DualityInterface:582 and pushes into at :777.
            return storage == null ? null : storage.getItemInventory();
        } catch (GridAccessException e) {
            return null;
        }
    }

    /** 695 DualityInterface:232-270 has written its own keys by now; the ledger is appended under its own name. */
    @Inject(method = "writeToNBT(Lnet/minecraft/nbt/NBTTagCompound;)V", at = @At("RETURN"))
    private void pe$saveBorrows(NBTTagCompound data, CallbackInfo ci) {
        if (pe$nc != null) pe$nc.writeToNBT(data);
    }

    /**
     * Parsed after 695 DualityInterface:272-326 has loaded the rest, so a bad record can only lose itself.
     *
     * <p>Gated on the tier for the other half of the same rule: a dark matter or red matter host never builds the
     * ledger from its tag, so nothing constructs {@link NCProcessor} there, and {@code pe$saveBorrows} - which writes
     * only when that object exists - keeps the tag of such a host untouched.</p>
     */
    @Inject(method = "readFromNBT(Lnet/minecraft/nbt/NBTTagCompound;)V", at = @At("RETURN"))
    private void pe$loadBorrows(NBTTagCompound data, CallbackInfo ci) {
        if (!pe$ncTier()) return;
        if (pe$nc != null || data.hasKey(NCProcessor.LEDGER_KEY)) pe$ncProcessor().readFromNBT(data);
    }
}
