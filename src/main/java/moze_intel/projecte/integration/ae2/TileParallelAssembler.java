package moze_intel.projecte.integration.ae2;

import java.util.ArrayList;
import java.util.List;
import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.FuzzyMode;
import appeng.api.config.PowerMultiplier;
import appeng.api.config.RedstoneMode;
import appeng.api.config.Settings;
import appeng.api.config.Upgrades;
import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.implementations.IUpgradeableHost;
import appeng.api.implementations.items.IUpgradeModule;
import appeng.api.implementations.tiles.ICraftingMachine;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.events.MENetworkCraftingPatternChange;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.util.AECableType;
import appeng.api.util.IConfigManager;
import appeng.container.ContainerNull;
import appeng.me.GridAccessException;
import appeng.tile.TileEvent;
import appeng.tile.events.TileEventType;
import appeng.tile.grid.AENetworkInvTile;
import appeng.tile.inventory.AppEngInternalInventory;
import appeng.tile.inventory.InvOperation;
import appeng.util.ConfigManager;
import appeng.util.IConfigManagerHost;
import appeng.util.InventoryAdaptor;
import appeng.util.Platform;
import appeng.util.item.AEItemStack;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.ForgeDirection;
import moze_intel.projecte.utils.PELogger;

/** Independent input tables and output queues; recipes may run concurrently, but a fixed per-tick budget keeps the
 *  cost of a tick independent of how many jobs are waiting. */
public final class TileParallelAssembler extends AENetworkInvTile
        implements ICraftingMachine, ICraftingProvider, IUpgradeableHost, IConfigManagerHost {
    /** Jobs advanced per tick on the metered tiers. One visit costs one power draw plus at most ten pushes, so tick
     *  time stays constant while a saturated queue holds thousands of jobs; a 10 visit recipe (the cardless row)
     *  drained by 64 visits per tick yields ~128 jobs/s, far more than the crafting CPUs feeding this block can push
     *  into it. */
    private static final int TICK_BUDGET = 64;
    /** Same purpose for the assembly line, whose jobs are delivered on push and therefore never queue: this only
     *  rations the retry pass over jobs whose outputs are blocked. It is a safety valve, not a feature limit, so it
     *  is set far above any realistic task chain: 1024 visits/tick is ~20k visits/s, whereas a crafting CPU offers at
     *  most accelerator + 1 patterns per tick (CraftingCPUCluster.java:706,928), i.e. a few dozen per second. */
    private static final int ASSEMBLY_LINE_BUDGET = 1024;
    /** Push attempts per tick the queue's own retry pass may spend, i.e. the share of ASSEMBLY_LINE_BUDGET that can
     *  cost more than an integer compare. Every blocked job sits at progress 100 waiting for its output face, and one
     *  attempt is one InventoryAdaptor.getAdaptor -- a world.getTileEntity -- plus up to ten addItems (695
     *  util/InventoryAdaptor.java:49-52, :121). Uncapped, one tick over a full 1024 job queue paid 1024 of those and
     *  none of them could succeed. Delivery that works is not counted here at all: it happens in pushPattern, on the
     *  CPU's own call (at most accelerator + 1 offers per tick, CraftingCPUCluster.java:706,928), so this bound only
     *  ever limits jobs that are already failing. */
    private static final int ASSEMBLY_LINE_RETRY_BUDGET = 64;
    /** Ceiling for a job's retry backoff, in visits. The assembly line's visit budget equals its jobCap, so every
     *  queued job is visited every tick there and a visit is a tick: a blocked face costs one getAdaptor per job per
     *  20 ticks instead of one per job per tick, and a recovered face is noticed within 20 ticks. A metered tier
     *  visits a job only every jobs.size()/TICK_BUDGET ticks, so the same number means longer there; that only delays
     *  a retry that was failing anyway, never a progress visit, which never takes a cooldown. */
    private static final int RETRY_BACKOFF_MAX = 20;
    /** Jobs serialized, and the ceiling loadJobs accepts: the largest per-tier job ceiling, pinned as a constant so a
     *  tier read before this tile has a world (AEBlock.tier falls back to DARK) can never truncate a GEM queue. Jobs
     *  beyond it are dropped by saveJobs instead of writing an unbounded tag. */
    private static final int NBT_JOB_LIMIT = AETier.GEM.jobCap;
    /** Ceiling on the item quantity the queue may hold, in long units: the answer to "a job of 10^9 items is not the
     *  same admission as a job of one". The job count (tier.jobCap) says nothing about how much sits stuck behind a
     *  blocked face, so the queue is metered by what it still owes as well as by how many entries owe it.
     *
     *  <p>2^32 items is ~8,192 full 64k item cells (a 64k cell holds 524,288 items of one type), i.e. far beyond what
     *  a jammed output face can still be draining, and 2^31 times below the Long.MAX_VALUE a folded push is allowed to
     *  ask for (clampAssemblerSize), so the admission arithmetic in admitsQuantity and enqueue cannot leave the long
     *  range.
     *  Public because the folding CPU owns the other half of this contract: it has to clamp N to a quantity this gate
     *  can still admit, or a legal push is refused for as long as the queue is not empty.
     */
    public static final long MAX_QUEUED_ITEMS = 1L << 32;
    /** Progress one recipe needs, in the same 0..100 units AE2 counts in (695
     *  tile/crafting/TileMolecularAssembler.java:392). */
    private static final int RECIPE = 100;
    /** Cards -> progress per tick, and the power multiplier AE2 charges that row (695
     *  tile/crafting/TileMolecularAssembler.java:382-390). Both live in one pair of arrays indexed by the same card
     *  count, so a speed row can never drift from the price AE2 bills for it. */
    private static final int[] SPEED = { 10, 13, 17, 20, 25, 50 };
    private static final double[] MULT = { 1.0, 1.3, 1.7, 2.0, 2.5, 5.0 };
    /** AE2's five upgrade slots (695 tile/crafting/TileMolecularAssembler.java:98-100). */
    private static final int UPGRADE_SLOTS = 5;
    /** Slots in one row of the library: the nine AE2's own pattern grid has in a row (695
     *  container/implementations/ContainerInterface.java:101-102). */
    private static final int PATTERN_ROW = 9;
    /** Rows the library can grow to. 24 * 9 = 216 is the whole slot array, and there is no 25th row. */
    private static final int PATTERN_ROWS = 24;
    private static final int PATTERN_SLOTS = PATTERN_ROW * PATTERN_ROWS;
    /** Name the library answers to on {@link #getInventoryByName}, next to "upgrades" (695
     *  tile/crafting/TileMolecularAssembler.java:268-279). */
    private static final String PATTERN_INVENTORY = "patterns";
    /** NBT key of the library. Distinct from the "peJobs" this tile writes for its queue and from the "upgrades"
     *  helper AE2's own tile also uses. */
    private static final String PATTERN_TAG = "pePatterns";

    private final AppEngInternalInventory buffer = new AppEngInternalInventory(this, 9);
    private final UpgradeSlots upgrades = new UpgradeSlots();
    /** The sample library. Deliberately not {@link #getInternalInventory()}: that answer is what a storage bus or a
     *  hopper standing next to this block wraps (695 tile/AEBaseInvTile.java:57-80), and the library must not become a
     *  network or machine destination - the only way in is the container's pattern slots. */
    private final AppEngInternalInventory patterns = new PatternSlots();
    /** The two settings AE2's upgradeable container reads back on every server tick (695
     *  container/implementations/ContainerUpgradeable.java:233-240); an unregistered one makes that read throw (695
     *  util/ConfigManager.java:44-53). Both keep AE2's own defaults: RedstoneMode.IGNORE, the value its molecular
     *  assembler registers (695 tile/crafting/TileMolecularAssembler.java:91), and FuzzyMode.IGNORE_ALL, the value every
     *  AE2 inventory that registers one starts from (695 parts/automation/PartImportBus.java:63-64). Nothing acts on
     *  them: this block has no redstone mode and no fuzzy filter, and the GUI adds no button for either, so they exist
     *  to keep that container path legal and to be written to NBT like any other AE2 setting. */
    private final IConfigManager settings = new ConfigManager(this);
    private final List<Job> jobs = new ArrayList<>();
    /** Index runJobs resumes at, so a long queue is rotated through rather than the head starving the tail. */
    private int cursor;
    /** Who the network writes are attributed to: this block, not a player (695
     *  api/networking/security/MachineSource.java). */
    private final MachineSource source = new MachineSource(this);
    /** Re-entrancy guard on {@link #injectIntoGrid}: a write into the grid can come back to this very block - a storage
     *  bus on the buffer above, or another interface of the same network - and an unguarded recursion would push the
     *  same job twice. The nested push lands on the ejection face instead, and the outer call owns the accounting. */
    private boolean injecting;
    /** The 3x3 table a pushed pattern is resolved against: one per tile, refilled from slot 0 on every push. The table
     *  it replaces was allocated per push - an InventoryCrafting plus the ItemStack[9] its constructor fills (MC
     *  inventory/InventoryCrafting.java:16-22) - for a value that has exactly two readers, both inside {@link #offer}:
     *  {@code getOutput} (695 api/networking/crafting/ICraftingPatternDetails.java:87, whose only implementation - 695
     *  helpers/PatternHelper.java:235-251 - walks the slots and returns the decoded output without keeping the table)
     *  and the container-return scan, which is done before the first push.
     *
     *  <p>Deliberately not the caller's table: CraftingCPUCluster keeps reading the table it passed in at :904 and
     *  :906-914, i.e. after pushPattern has returned, so the loop below only reads it and copies what it finds to here.
     *  Re-entry is covered by the same argument: injectIntoGrid can reach this tile again, but that nested push refills
     *  all nine slots before reading any, and the outer call has read its last slot by then. Every slot is rewritten on
     *  every push, empty ones included, because a leftover ingredient would validate as a different recipe rather than
     *  read as stale data. */
    private final InventoryCrafting scratch = new InventoryCrafting(new ContainerNull(), 3, 3);
    /** Set when this tile changed something {@link #saveJobs} would serialize: a job's progress, its outputs, or the
     *  queue itself. {@link #runJobs} turns it into at most one markDirty per tick, because a visit that only counts a
     *  cooldown down writes nothing the tag reads back, and a blocked face must not cost a chunk save every tick. */
    private boolean dirty;
    /** Recipes the caller's next CPU push carries, and the tick it was set on. Set by {@link #setAssemblerSize} and
     *  read exactly once, by the very next push: the folding CPU announces a batch and then hands it over immediately,
     *  so the value has no life of its own and must not survive a second push.
     *
     *  <p>Why a plain field is enough, and what it is not: every grid, every crafting CPU and therefore every
     *  pushPattern runs on the server thread (AE2 ticks its grids from the server tick), so there is no concurrent
     *  caller and no need for a ThreadLocal or a stack. Several lanes of one split CPU can reach this tile within the
     *  same tick (CraftingClusterMixin.java:114-118 creates them, :132 gives each its own operation budget), but the
     *  grid ticks machines one after another, so those calls are sequential, not concurrent. What a field cannot do is
     *  tell two interleaved set/push pairs apart: if a caller ever sets the size and then does something else before
     *  pushing, another lane's set lands in between and this push multiplies by the wrong number. The contract is
     *  therefore "set immediately before the push it belongs to" - and the tick stamp plus the consume-on-read in
     *  takeAssemblerSize keep a value that nobody consumed from multiplying an unrelated push later on. A carrier that
     *  cannot be interleaved at all exists, and is the one science uses: attach N to the InventoryCrafting argument
     *  (science LargeInventoryCrafting.java:5-7, read back at AssemblerMatrixPatternState.java:109) instead of to the
     *  tile. That needs a mixin on the table's class, i.e. work on the CPU side, so it is not this segment's. */
    private long assemblerSize = 1;
    /** World time {@link #assemblerSize} was set at; Long.MIN_VALUE once it has been consumed or was never set. */
    private long assemblerSizeTick = Long.MIN_VALUE;
    /** What every queued job still owes, in long units: the metered quantity {@link #MAX_QUEUED_ITEMS} is checked
     *  against, kept in step by enqueue (the only way a job gets in) and by advance (the only way a queued job shrinks).
     *  Exact, not saturated: a job is clamped by clampAssemblerSize and admission keeps the total under
     *  MAX_QUEUED_ITEMS, so this sum cannot leave the long range on any path this tile writes itself.
     *  {@link #queuedJobs()} stays the job count, which is what the GUI shows. */
    private long queuedItems;
    /** Visible rows of the library, 1..PATTERN_ROWS, kept for the container to sample: recomputed on every library
     *  change (see patternsChanged) so that no tick ever walks the 216 slots. */
    private int rows = 1;
    /** Decoded patterns of the library, one entry per slot and null for an empty one, rebuilt lazily. Index keyed, and
     *  a single move rewrites two indices at once, so an entry can never be patched in place: the whole table is
     *  dropped on every change ({@link #patternsChanged}) and rebuilt on the next provideCrafting. */
    private ICraftingPatternDetails[] patternTable;
    /** Set while {@link #compactPatterns()} moves a stack: those writes fire onChangeInventory like any other, and the
     *  outer call is the one that has to finish the bookkeeping. */
    private boolean compacting;
    public TileParallelAssembler() {
        getProxy().setIdlePowerUsage(0);
        settings.registerSetting(Settings.REDSTONE_CONTROLLED, RedstoneMode.IGNORE);
        settings.registerSetting(Settings.FUZZY_MODE, FuzzyMode.IGNORE_ALL);
    }
    @Override protected ItemStack getItemFromTile(Object obj) { return AEBlock.stack(this, "assembler"); }
    /** The proxy resolves its item in the constructor, before this tile has a world (AEBlock.tier falls back to DARK);
     *  onReady is the first point where the placed block's tier is readable, mirroring TileCraftingTile.java:126-130. */
    @Override public void onReady() { super.onReady(); getProxy().setVisualRepresentation(AEBlock.stack(this, "assembler")); }
    @Override public AECableType getCableConnectionType(ForgeDirection side) { return AECableType.COVERED; }
    @Override public appeng.api.util.DimensionalCoord getLocation() { return new appeng.api.util.DimensionalCoord(this); }
    @Override public IInventory getInternalInventory() { return buffer; }
    @Override public int[] getAccessibleSlotsBySide(ForgeDirection side) { return new int[0]; }
    /** Every write to the block bumps the chunk; a write to the library is also what the crafting cache has to hear
     *  about, because the patterns this block answers with have changed with it (695
     *  helpers/DualityInterface.java:414-418 posts the same event after rebuilding its own pattern list). */
    @Override public void onChangeInventory(IInventory inv, int slot, InvOperation op, ItemStack removed, ItemStack added) {
        markDirty();
        if (inv != patterns || worldObj == null || worldObj.isRemote || compacting) return;
        patternsChanged();
    }
    /** 695 tile/crafting/TileMolecularAssembler.java:268-279: the segmented name AE2's containers, the memory card and
     *  the upgrade item all reach the five slots through. The sneak-click install path in 695
     *  items/materials/ItemMultiMaterial.java:290-313 is what a block without a GUI actually has. */
    @Override public IInventory getInventoryByName(String name) {
        if ("upgrades".equals(name)) return upgrades;
        return PATTERN_INVENTORY.equals(name) ? patterns : null;
    }
    /** The sample library, for the container that builds its slots. The name based route above is the one AE2's own
     *  containers use for "mac" and "config"; this accessor spares ours the string. */
    public IInventory patternLibrary() { return patterns; }
    @Override public IConfigManager getConfigManager() { return settings; }
    /** Neither registered setting changes what this block does, so there is never one to apply (695
     *  util/ConfigManager.java:55-61 is the only caller, reached from readFromNBT :98 and from a GUI setting button,
     *  which this GUI does not add). */
    @Override public void updateSetting(IConfigManager manager, Enum settingName, Enum newValue) {}
    /** Cards of this tier's own type, at most one per slot. A foreign card, a card left over from another tier and
     *  the cardless assembly line all read as zero (695 tile/crafting/TileMolecularAssembler.java:165-168). */
    @Override public int getInstalledUpgrades(Upgrades u) {
        Upgrades card = AEBlock.tier(this).upgrade;
        return card != null && u == card ? installedCards() : 0;
    }
    /** Cards this tier's slots currently hold: the same filter the slots enforce on every write, with the tier
     *  resolved once for the whole scan instead of once per slot. Resolving it is a world.getBlock on the placed block
     *  (AEBlock.tier), so this is the number AssemblerContainer samples once per tick to fill its synced field, and
     *  that is what keeps the GUI from taking that read every frame. */
    public int installedCards() { return installedCards(AEBlock.tier(this)); }
    /** The same scan with the tier in hand, for a caller that has just resolved it: a resolution is a world.getBlock on
     *  the placed block (AEBlock.tier:349-351), so one push and one tick must not pay two of them for one count. */
    private int installedCards(AETier tier) {
        Upgrades card = tier.upgrade;
        if (card == null) return 0;
        int count = 0;
        for (int i = 0; i < upgrades.getSizeInventory(); i++)
            if (upgrades.accepts(card, upgrades.getStackInSlot(i))) count++;
        return count;
    }
    /** Row of SPEED / MULT this tier runs at: its own cards, clamped to the five AE2 supports. Takes the tier instead of
     *  resolving it, the same number getInstalledUpgrades reports, at one world read per push and per tick. */
    private int speedRow(AETier tier) { return Math.min(installedCards(tier), SPEED.length - 1); }
    /** Metered tiers admit while their declared depth is free; the assembly line admits without limit and is bounded
     *  only by the output buffer guard in pushPattern and by the per-tick budget, never by a queue length.
     *
     *  <p>Refusing plans while some job is stuck is deliberately not done here. A job's outputs go to the single face
     *  its own side points at, and the six sides are independent, so one blocked face says nothing about the other
     *  five: a global refusal would stop work that could still leave the block, and on a base that keeps one face
     *  permanently full it would hold the block shut even though every other face is free. It would also save nothing:
     *  the part that can be expensive is the retry pass, and that is bounded by ASSEMBLY_LINE_RETRY_BUDGET and the
     *  per-job backoff whatever arrives. What a caller can accumulate is bounded where it always was, in pushPattern:
     *  by jobCap, and now by MAX_QUEUED_ITEMS as well, so a job standing for a billion crafts weighs as much as a
     *  billion crafts instead of as much as one. Both live in the admission, not in this answer, because only the
     *  admission knows what a push is about to carry. */
    @Override public boolean acceptsPlans() { return acceptsPlans(AEBlock.tier(this)); }
    /** The admission itself, for the push that has already resolved the tier: {@link #offer} asks this and then needs
     *  that same answer for four more decisions, and every resolution is a world.getBlock. */
    private boolean acceptsPlans(AETier tier) { return tier.instant || jobs.size() < tier.queue; }
    /**
     * The patterns of this block's own library, handed to the crafting cache on every rebuild (695
     * me/cache/CraftingGridCache.java:249-251 calls this once per registered provider, and the list it builds is what a
     * crafting CPU looks up: 695 me/cache/CraftingGridCache.java:340-348).
     *
     * <p>Registration itself needs no call from here: the grid finds us because this tile is its own IGridHost and now
     * an ICraftingProvider - 695 me/cache/CraftingGridCache.java:195-198 adds such a machine when its node joins and
     * :169-172 drops it when the node leaves, so a network change re-registers us on its own.
     *
     * <p>Only the assembly line has a library: the metered tiers contribute nothing and their crafting options stay
     * exactly what they were. A pattern that does not decode, or that is not a crafting-table recipe, is skipped here
     * as well as refused at the slot - a tag written by an older build or edited by hand must not reach the cache.
     */
    @Override public void provideCrafting(ICraftingProviderHelper craftingTracker) {
        if (!AEBlock.tier(this).instant) return;
        ICraftingPatternDetails[] table = patternTable();
        for (int i = 0; i < table.length; i++) {
            if (table[i] != null) craftingTracker.addCraftingOption(this, table[i]);
        }
    }
    /** Rows of the library the player may use, 1 to 24. Server side only: the container samples this once per tick and
     *  the client never computes it. */
    public int visibleRows() { return rows; }
    /** True on the instant tier, the assembly line. A crafting CPU asks this once every 20 ticks while deciding its own
     *  per-tick operation budget, so it is the tile's placed block that answers (AEBlock.tier), never a cached tier: the
     *  answer follows a tier change or a block swap without any invalidation. Only the instant tier ever registers as a
     *  crafting provider ({@link #provideCrafting}), so a metered tile cannot currently appear in a CPU's medium list at
     *  all; this guard is what keeps a future change to that gate from handing an assembly-line-sized per-tick budget
     *  to a metered block. */
    public boolean isAssemblyLine() { return AEBlock.tier(this).instant; }
    /** 695 api/networking/crafting/ICraftingMedium.java:37-39: false lets the crafting engine send new work here, and the
     *  admission that matters is the one pushPattern applies (acceptsPlans plus the jobCap and quantity gates). */
    @Override public boolean isBusy() { return !acceptsPlans(); }
    /**
     * How many copies of one recipe the caller's next push carries, i.e. how many crafting operations a folded batch
     * stands for. One set feeds exactly one push; the default and the value used whenever nothing is set is 1, which
     * is byte for byte what this block did before it could fold.
     *
     *  <p>Contract, in full: {@code setAssemblerSize(n); pushPattern(pattern, table);} in that order, in the same tick,
     *  once per push. A value below 1 (and a value that was never set) reads as 1. A push that is refused, or that
     *  never happens, loses the value - the caller sets it again for its next attempt - and one set on an earlier tick
     *  is ignored outright, so a fold that aborted cannot multiply something else a tick later. See the field for why
     *  a plain field is safe here (single server thread, sequential lanes) and what a carrier that cannot be
     *  interleaved would cost. The size is honoured on the CPU entry point only: an interface pushing through
     *  ICraftingMachine sends one recipe per call by definition, and its pushPattern forces 1.
     */
    public void setAssemblerSize(long n) {
        assemblerSize = n < 1 ? 1 : n;
        assemblerSizeTick = worldObj == null ? Long.MIN_VALUE : worldObj.getTotalWorldTime();
    }
    /** Takes the pending size: read once, reset to the default, and stale (set on an earlier tick) reads as 1. */
    private long takeAssemblerSize() {
        boolean fresh = worldObj != null && assemblerSizeTick == worldObj.getTotalWorldTime();
        long n = fresh && assemblerSize > 1 ? assemblerSize : 1;
        assemblerSize = 1;
        assemblerSizeTick = Long.MIN_VALUE;
        return n;
    }
    /**
     * A pattern from this block's own library, pushed by a crafting CPU through 695
     * me/cache/CraftingGridCache.java:340-348. There is no ejection face: what cannot leave through the network stays
     * in the queue, where runJobs retries it under the same backoff a blocked face gets.
     *
     * <p>This is the entry point that carries a folded batch ({@link #setAssemblerSize}); the three-argument overload
     * below is the ICraftingMachine one and always sends a single recipe.
     */
    @Override public boolean pushPattern(ICraftingPatternDetails pattern, InventoryCrafting table) {
        return offer(pattern, table, null);
    }
    @Override public boolean pushPattern(ICraftingPatternDetails pattern, InventoryCrafting table, ForgeDirection side) {
        if (side == null || side == ForgeDirection.UNKNOWN) return false;
        return offer(pattern, table, side);
    }
    /**
     * One admission for both entry points: a neighbouring interface pushing through ICraftingMachine (side set, the
     * path this block has always had) and a crafting CPU pushing one of our own patterns (side null, possible only on
     * the assembly line). Everything the metered tiers do is unchanged: they are reachable only with a face, and they
     * never inject into the network.
     */
    private boolean offer(ICraftingPatternDetails pattern, InventoryCrafting table, ForgeDirection side) {
        if (worldObj == null || worldObj.isRemote || table == null
                || pattern == null || !pattern.isCraftable()) return false;
        // One tier read for the whole push. The admission, the library-only rule and the power row each resolved it
        // again, three world.getBlock calls (AEBlock.tier:349-351) for an answer that cannot change inside one call;
        // the refusals that need no world stay ahead of it, so a push that is not a push still reads nothing.
        AETier tier = AEBlock.tier(this);
        if (!acceptsPlans(tier)) return false;
        // A pattern that came out of our own library is only ever accepted by the tier that has one.
        if (side == null && !tier.instant) return false;
        if (jobs.size() >= tier.jobCap) return false;
        // The reuse is only safe because this table never leaves this call: see the field. All nine slots are written,
        // so a push whose table is shorter than the previous one cannot inherit its leftovers.
        InventoryCrafting input = scratch;
        int slots = table.getSizeInventory();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = i < slots ? table.getStackInSlot(i) : null;
            input.setInventorySlotContents(i, stack == null ? null : stack.copy());
        }
        // The output still comes from the pattern, and with substitution on that is the whole point: which stand-in
        // the caller actually put in the table decides what comes out, so no output can be decoded once and cached.
        // The price is one call per push, not per craft. PatternHelper.getOutput runs no recipe search: it validates
        // at most nine slots (an NBT-free item answers from a lookup cache, 695 helpers/PatternHelper.java:266-274)
        // and then hands back the pattern's own decoded output stack (695 helpers/PatternHelper.java:234-251). It is
        // a pure function of the table, the world and the pattern - none of which it mutates - and it rebuilds the
        // returned stack from the decoded definition on every call (:246-248), so asking it once for N crafts equals
        // asking it N times, for a substituted pattern (what it validates holds a copy of every caller slot) exactly as
        // for a plain one. What that rules out is the next segment's "pre-resolve the details" idea: a cached
        // output has to keep a recompute path for canSubstitute() patterns or the block would deliver the sample's
        // output instead of the stand-in's.
        ItemStack output = pattern.getOutput(input, worldObj);
        if (output == null) return false;
        // Read after every refusal that costs nothing and before any work: one push takes one set (see
        // setAssemblerSize for why the value may not outlive this call). The ICraftingMachine entry point sends one
        // recipe per call, so a pending size never leaks into a face push.
        long n = side == null ? takeAssemblerSize() : 1;
        // Container returns are collected before they are sized, because the clamp below needs the whole per-craft
        // vector: one craft's material vector times N has to fit in a long as a whole, or the entries of one job
        // could not be summed into one quantity.
        ItemStack[] returns = new ItemStack[9];
        long perCraft = Math.max(1, output.stackSize);
        for (int i = 0; i < 9; i++) {
            returns[i] = containerReturn(input.getStackInSlot(i));
            if (returns[i] != null) perCraft = perCraft > Long.MAX_VALUE - returns[i].stackSize
                    ? Long.MAX_VALUE : perCraft + returns[i].stackSize;
        }
        n = clampAssemblerSize(n, perCraft);
        Job job = new Job();
        job.side = side;
        add(job.outputs, fold(output, output.stackSize * n));
        for (ItemStack remainder : returns) {
            if (remainder != null) add(job.outputs, fold(remainder, remainder.stackSize * n));
        }
        // One sum for what used to be three separate walks of the same vector: the quantity gate, the before-image
        // the push is measured against, and the enqueue. Nothing touches the entries in between.
        long total = remaining(job);
        // The quantity gate, the half of the back-pressure tier.jobCap cannot supply. Refused before the recipe is
        // paid for: a job that cannot be admitted now would be admitted later at exactly the same price, and every
        // tick it sat in a queue at 100 would pay a push attempt that provably cannot finish it.
        if (!admitsQuantity(total)) return false;
        boolean queued = false;
        if (tier.instant) {
            // The assembly line bills the whole recipe up front and finishes the job now: the CPU pushes a
            // sub-task, the pattern exists, the result is handed over. Only blocked outputs stay behind, and runJobs
            // retries them like any other queued job. It accepts no card, so this is always the cardless row.
            if (!drawPower(recipePower(speedRow(tier)))) return false;
            job.progress = RECIPE;
            if (!push(job, true)) {
                // This tick has already paid for one blocked attempt, so the job enters the queue with its first
                // backoff set instead of being re-probed on the very next tick.
                long after = remaining(job);
                backOff(job, after < total);
                enqueue(job, after);
                queued = true;
            }
        } else {
            enqueue(job, total);
            queued = true;
        }
        // One markDirty per push that changed the queue, and none for a push the grid swallowed whole: that one leaves
        // jobs and queuedItems exactly as they were, so there is nothing a chunk save could write back. Deferred to
        // runJobs instead of taken here, it would depend on this tile's tick still running before the save.
        if (queued) markDirty();
        return true;
    }
    /**
     * Whether a built job still fits under the queue's quantity ceiling. An empty queue always admits, which is what
     * keeps a single legal giant push from being refused for good: a caller that is refused forever retries forever,
     * whereas one giant job that is allowed in drains and reopens the gate as it goes. Every other push has to fit
     * under the ceiling, and that is also what keeps the addition in {@link #enqueue} inside the long range.
     */
    private boolean admitsQuantity(long incoming) {
        return jobs.isEmpty() || incoming <= MAX_QUEUED_ITEMS - queuedItems;
    }
    /** The only way a job enters the queue, and the only place queuedItems grows: the counter cannot drift from the
     *  list because there is nowhere else to add to it. */
    private void enqueue(Job job) { enqueue(job, remaining(job)); }
    /** The same admission for the callers that already hold the sum: a push sums its own vector once for the gate and
     *  the before-image, so making the enqueue walk it a third time was three scans of up to ten entries per blocked
     *  push. Queued from a tag (loadJobs) there is no sum to inherit, hence the overload above. */
    private void enqueue(Job job, long total) {
        if (jobs.isEmpty()) queuedItems = total;
        else queuedItems = queuedItems > Long.MAX_VALUE - total ? Long.MAX_VALUE : queuedItems + total;
        jobs.add(job);
    }
    /**
     * Clamps N so that one craft's whole material vector times N still fits in a long, which is the bound science
     * applies before it multiplies (science MixinCraftingCPUCluster.java:103-104: {@code Long.MAX_VALUE /
     * details.getCondensedOutputs()[0].getStackSize()}). Clamping N is preferred to splitting the batch into several
     * jobs because a push reports nothing back: pushPattern answers true or false, so a split would leave the caller
     * believing it handed over N crafts while only part of them landed. The clamp is unreachable in practice - it
     * needs N near 9.2e18 - but it is what makes every multiplication below provably exact.
     *
     * <p>The division is the guard, not {@code Math.multiplyHigh}: that is a Java 9 API that returns only the high
     * half of the 128 bit product, so it would still need a low-word test on top, while for positive operands
     * {@code a > Long.MAX_VALUE / b} answers exactly and costs one division per push.
     */
    private static long clampAssemblerSize(long n, long perCraft) {
        long limit = Long.MAX_VALUE / Math.max(1, perCraft);
        return n < limit ? n : limit;
    }
    /** One per-craft stack as a job entry: the same item, sized for the whole folded batch. */
    private static IAEItemStack fold(ItemStack stack, long count) {
        IAEItemStack folded = AEItemStack.create(stack);
        return folded == null ? null : folded.setStackSize(count);
    }
    /**
     * Appends one entry to a job, folding it into an identical entry already there. The merge key is the item
     * identity AE2 compares - item, damage and NBT (695 api/storage/data/IAEItemStack.java:78-84,
     * 695 util/item/AEItemStack.java:407-414) - which is exactly the key the grid injection has to aggregate by, so a
     * job is already one entry per identity before it is handed over. At most ten entries per job (one product plus
     * nine returns), so a linear probe is cheaper than a map that would allocate a key per entry.
     *
     *  <p>Counted, because "cheaper" is the whole argument: ten inserts cost at most 45 {@code isSameType} calls
     *  (0+1+...+9), each a field compare on the shared definition every entry already carries (695
     *  util/item/AEItemStack.java:408-414), and that is the worst case - every entry a different item. AEItemStack is
     *  itself a usable map key (:426-433), so a lookup map would need no key class and would still lose: one HashMap
     *  with its nodes, or a fastutil LongArrayList / Object2LongOpenHashMap with its 16-slot tables, is ten-plus
     *  allocations and one hash per entry to save a constant 45 compares that a one-product pattern never runs at all.
     *  The term stays O(k^2) with k a compile-time constant, so it does not grow with the batch: N crafts of one recipe
     *  pay it once.
     */
    private static void add(List<IAEItemStack> outputs, IAEItemStack stack) {
        if (stack == null || stack.getStackSize() <= 0) return;
        for (IAEItemStack present : outputs) {
            if (present.isSameType(stack)) {
                present.setStackSize(present.getStackSize() + stack.getStackSize());
                return;
            }
        }
        outputs.add(stack);
    }
    /** What a job still owes, in long units. Its entries are disjoint by identity and the whole vector was clamped by
     *  clampAssemblerSize, so this sum cannot leave the long range for anything this tile builds; loadJobs guards the
     *  one path where the numbers come from a tag. */
    private static long remaining(Job job) {
        long total = 0;
        for (IAEItemStack stack : job.outputs) total += stack.getStackSize();
        return total;
    }
    /**
     * What the recipe gives back for one input slot, or null when it gives back nothing.
     *
     * <p>Platform.getContainerItem cannot be used as-is: next to the item's own container item (:1664-1669) it has a
     * second branch answering "the rest of this stack" for any stack above size 1 (:1657-1661). In a pushed pattern
     * that is not a return at all - the whole stack is the recipe's input, already taken from the network by the CPU
     * that pushed it (695 me/cluster/implementations/CraftingCPUCluster.java:836-846) - so it would hand the job
     * items nobody paid for, and a folded batch would hand out N times as many. Gated on the item's own answer, which
     * is the same test science applies (science AssemblerMatrix.java:310-321), and the damage clamp at :1665-1667 is
     * kept because it is AE2's own.
     *
     *  <p>What the gate costs: the scan asks this for all nine slots, an empty one returns on the null at the top
     *  without a single call, and a non-empty one pays one {@code hasContainerItem} - a field compare behind two
     *  virtual calls (MC item/Item.java:1053-1056 delegating to :660-663), no cache to consult, nothing allocated -
     *  plus, only when it answers true, AE2's own re-check at Platform:1656 and the item's third at Item.java:1041
     *  before one ItemStack is built (:1045). A slot that returns nothing never reaches Platform.getContainerItem, so
     *  the two extra calls a returning slot pays belong to that path, not to this scan.
     */
    private static ItemStack containerReturn(ItemStack slot) {
        if (slot == null) return null;
        if (slot.getItem() == null || !slot.getItem().hasContainerItem(slot)) return null;
        return Platform.getContainerItem(slot);
    }
    /** Walks at most one budget of jobs, each at most once, starting where the previous tick stopped: with a queue
     *  longer than the budget a job is revisited every jobs.size()/budget ticks and still needs 10 visits on the
     *  cardless row, so tick cost stays bounded while throughput degrades gracefully instead of spiking.
     *
     *  <p>The walk itself is free -- a cooldown compare per job -- but a push is not, so pushes through the queue are
     *  rationed separately (ASSEMBLY_LINE_RETRY_BUDGET) and each job adds its own backoff on top once its output face
     *  refuses a delivery. Together they are what keeps a blocked assembly line from paying a world read and nine
     *  inventory writes for every queued job on every tick. */
    @TileEvent(TileEventType.TICK) public void runJobs() {
        if (worldObj.isRemote || jobs.isEmpty()) return;
        // Resolved once per tick: the tier decides both the budget and whether a finished job may go to the network.
        AETier tier = AEBlock.tier(this);
        int budget = tier.instant ? ASSEMBLY_LINE_BUDGET : TICK_BUDGET;
        // Resolved once per tick from the tier above, so the card count costs one slot scan and one world read per
        // tick instead of one per visit.
        int row = speedRow(tier);
        // The scan below is bounded by the visit budget and touches no world state, so it may walk the whole queue;
        // what it may not do is push more often than this, because only a push reaches the neighbouring inventory.
        int attempts = ASSEMBLY_LINE_RETRY_BUDGET;
        int visits = Math.min(budget, jobs.size());
        int index = cursor % jobs.size();
        for (int i = 0; i < visits && !jobs.isEmpty(); i++) {
            if (index >= jobs.size()) index = 0;
            Job job = jobs.get(index);
            // Counted down on every visit, which on the assembly line is every tick: its budget equals jobCap, so no
            // job can be skipped by the budget and hold its own backoff up.
            if (job.cooldown > 0) { job.cooldown--; index++; continue; }
            // A job at 100 has nothing left to do but push, and that is the kind of visit attempts pays for. A metered
            // job only reaches this branch once its recipe is done, so progress visits are never rationed here.
            if (job.progress >= RECIPE) {
                if (attempts == 0) { index++; continue; }
                attempts--;
            }
            if (advance(job, row, tier.instant)) jobs.remove(index); else index++;
        }
        cursor = index;
        // At most one markDirty per tick, and none for a walk that only counted cooldowns down: a job sitting at 100
        // with its backoff unexpired changes nothing the tag would read back.
        if (dirty) {
            dirty = false;
            markDirty();
        }
    }
    /** Jobs still in flight; the only queue this tile has, and the number the GUI shows against jobCap. */
    public int queuedJobs() { return jobs.size(); }
    /** Progress of the job at the head of the queue in AE2's 0..100 recipe units (695
     *  tile/crafting/TileMolecularAssembler.java:392), 0 when the queue is empty. The assembly line finishes on push,
     *  so its jobs only linger at 100 while their outputs are blocked. */
    public int craftingProgress() { return jobs.isEmpty() ? 0 : jobs.get(0).progress; }
    /** Advances one job by at most one recipe tick and returns true once it has nothing left to push (caller drops it).
     *  A card row buys progress per tick at AE2's price for that row, so a faster recipe costs more energy, never less. */
    private boolean advance(Job job, int row, boolean toGrid) {
        if (job.progress < RECIPE) {
            if (!drawPower(tickPower(row))) return false;
            job.progress += SPEED[row];
            // Progress is serialized (saveJobs), so moving it is a change a chunk save has to see.
            dirty = true;
        }
        if (job.progress < RECIPE) return false;
        long before = remaining(job);
        push(job, toGrid);
        long after = remaining(job);
        // The job is in the queue while this runs, so this is the one place what a queued job owes leaves the counter:
        // a drained job is down to zero here, which is why the removal in runJobs has nothing left to subtract. The
        // floor covers a queue restored from a hand-edited tag, where the counter may have had to saturate.
        queuedItems = Math.max(0, queuedItems - (before - after));
        if (!job.outputs.isEmpty()) backOff(job, after < before);
        // Either the job shrank - its remaining vector is what the tag holds - or it drained, and runJobs drops it.
        if (after != before || job.outputs.isEmpty()) dirty = true;
        return job.outputs.isEmpty();
    }
    /** Schedules the next attempt of a job whose push did not finish it. A face that took at least one stack is
     *  draining, just slowly, so that job stays eligible on every visit; a face that took nothing is blocked, so the
     *  wait doubles up to RETRY_BACKOFF_MAX visits. Both directions matter: the doubling is what stops a jammed face
     *  from being re-probed once per visit, and the reset is what lets a slowly draining one finish promptly. */
    private static void backOff(Job job, boolean movedSomething) {
        if (movedSomething) { job.backoff = 0; job.cooldown = 0; return; }
        job.backoff = Math.min(Math.max(job.backoff * 2, 1), RETRY_BACKOFF_MAX);
        job.cooldown = job.backoff;
    }
    /** Price of one visit: AE2 bills speed x mult per tick (695 tile/crafting/TileMolecularAssembler.java:459-468),
     *  divided by the cardless speed of 10 so the cardless row keeps the 1 AE/tick this block has always charged while
     *  every card row keeps AE2's ratio to it. */
    private static double tickPower(int row) { return (double) SPEED[row] * MULT[row] / SPEED[0]; }
    /** Price of a whole recipe, for the tier that pays up front. The cardless row is 10 AE, exactly what the assembly
     *  line billed before it had an upgrade table. */
    private static double recipePower(int row) { return (double) RECIPE * MULT[row] / SPEED[0]; }
    /** Hands every remaining stack over, in the order the tiers have always used plus the network on top of it: the
     *  network first when the caller's tier delivers there, then the adjacent inventory on the job's side, and whatever
     *  neither takes stays for the next attempt. Returns true once nothing is left, which is what lets the assembly line
     *  skip the queue entirely - a job whose face has no adaptor is never emptied by that face. */
    private boolean push(Job job, boolean toGrid) {
        if (toGrid) injectIntoGrid(job);
        if (!job.outputs.isEmpty() && job.side != null && job.side != ForgeDirection.UNKNOWN) pushToNeighbour(job);
        return job.outputs.isEmpty();
    }
    /**
     * W59 结算诊断开关：与 CPU 侧（mixins/ae2/CraftingClusterMixin 的 pe$settle）读同一个系统属性，
     * -Dprojecte.settleDiag=false 一次关掉两边，日志前缀也一致，便于一次 grep。
     */
    private static Boolean settleDiag;

    private static boolean settleDiag() {
        if (settleDiag == null) {
            settleDiag = Boolean.valueOf(!"false".equalsIgnoreCase(System.getProperty("projecte.settleDiag", "true")));
        }
        return settleDiag.booleanValue();
    }

    /** 与 CPU 侧 pe$id 完全同一个格式（id#damage/nbt:hex），两份日志可以直接并排比较。 */
    private static String settleId(IAEItemStack stack) {
        if (stack == null) return "null";
        ItemStack is = stack.getItemStack();
        if (is == null || is.getItem() == null) return "empty";
        NBTTagCompound tag = is.getTagCompound();
        return is.getItem().getUnlocalizedName() + "#" + is.getItemDamage()
                + (tag == null ? "/-" : "/nbt:" + Integer.toHexString(tag.hashCode()));
    }

    /**
     * Offers every remaining stack to the grid's item storage - the call a terminal makes on a shift click (695
     * api/storage/IStorageMonitorable.java:30 hands out the monitor, 695 api/storage/IMEInventory.injectItems is the
     * write). What it refuses comes back as a stack and stays in the job.
     *
     * <p>One call per entry, i.e. per item identity, and that is what makes a folded push affordable: 10^9 items of
     * one kind are one insert, not 10^9 inserts, and the count travels as a long because IAEItemStack's size is one
     * (695 api/storage/data/IAEStack.java:38-45). Science's assembler matrix inserts its cached identities exactly
     * the same way, once each (science AssemblerMatrix.java:1230-1250), and its queue records what is left in long
     * units too (AssemblerMatrixPatternState.java:25-26). Nothing here truncates to an int: the stack AE2 hands back
     * as refused is stored as it came.
     *
     * <p>This block is not part of that storage, which is what keeps the write from returning to its own sender: nothing
     * here calls 695 api/networking/storage/IStorageGrid.java:50 registerCellProvider, and the tile implements neither
     * ICellProvider nor IMEInventoryProvider, so the storage grid can only answer with cells and storage buses. The
     * {@link #injecting} flag covers the remaining route - a storage bus pointed at this block's own buffer - by letting
     * the nested push fall through to the ejection face while this call keeps the accounting.
     */
    private void injectIntoGrid(Job job) {
        if (injecting || job.outputs.isEmpty()) return;
        IMEMonitor<IAEItemStack> network;
        try {
            IStorageGrid storage = getProxy().getGrid().getCache(IStorageGrid.class);
            network = storage == null ? null : storage.getItemInventory();
        } catch (GridAccessException ignored) {
            return;
        }
        if (network == null) return;
        injecting = true;
        try {
            for (int i = job.outputs.size() - 1; i >= 0; i--) {
                // A copy goes in, so the entry itself is untouched if the monitor decides to shrink what it was given
                // (IMEInventory.injectItems is documented to answer with what it did not take, 695
                // api/storage/IMEInventory.java:40-48), and exactly what came back is what stays queued.
                final IAEItemStack offered = job.outputs.get(i);
                IAEItemStack refused = network.injectItems(offered.copy(), Actionable.MODULATE, source);
                // W59：只读局部变量的对比日志。网络没全收下时把"投出多少 / 退回多少"打出来，与 CPU 侧
                // injectItems 的到达行按身份对齐，就能判定产物是没进网络、还是进了别处。
                if (settleDiag() && refused != null && refused.getStackSize() > 0L) {
                    PELogger.getLogger().info("[PE-SETTLE] asm 投递被退：投出 " + settleId(offered) + " x"
                            + offered.getStackSize() + "，网络退回 x" + refused.getStackSize() + "，留下继续排队");
                }
                if (refused == null || refused.getStackSize() <= 0) job.outputs.remove(i);
                else job.outputs.set(i, refused);
            }
        } finally {
            injecting = false;
        }
    }
    /** Hands what the grid refused to the adjacent inventory on the job's side; leftovers stay for the next attempt.
     *
     *  <p>One insert per entry, and at most one stack's worth of it per attempt. InventoryAdaptor.addItems takes an
     *  ItemStack (695 util/InventoryAdaptor.java:121), whose size is an int, so a long quantity can only leave through
     *  a face in MC-sized chunks; taking one chunk per visit keeps the tick cost of a jammed face exactly what it was
     *  (one getAdaptor, and one insert per entry of a job that holds at most ten) instead of asking for 10^9/64
     *  inserts. It is also unreachable in practice: a folded batch is a CPU push, which has no ejection face at all
     *  (side null), so only single recipes, whose leftovers fit one stack, ever reach a face - and for those the
     *  arithmetic below is the old one, since moved is then the whole entry.
     */
    private void pushToNeighbour(Job job) {
        InventoryAdaptor target = InventoryAdaptor.getAdaptor(worldObj.getTileEntity(xCoord + job.side.offsetX,
                yCoord + job.side.offsetY, zCoord + job.side.offsetZ), job.side.getOpposite());
        if (target == null) return;
        for (int i = job.outputs.size() - 1; i >= 0; i--) {
            IAEItemStack entry = job.outputs.get(i);
            // Not a truncation: the chunk is what this face is offered, and the entry keeps the rest.
            ItemStack offered = entry.getItemStack();
            // The offered size is captured before the insert, never read back after it. The one adaptor AE2 ships for
            // plain inventories does not need that courtesy - it works on its own copy (695
            // util/inv/AdaptorIInventory.java:237) and hands the rest back (:257-258) - but addItems is an abstract
            // method with several subclasses (695 util/InventoryAdaptor.java:121,:49-101), and nothing in its contract
            // says the argument survives the call.
            int wanted = (int) Math.min(entry.getStackSize(), offered.getMaxStackSize());
            offered.stackSize = wanted;
            ItemStack left = target.addItems(offered);
            long moved = wanted - (left == null ? 0 : left.stackSize);
            long rest = entry.getStackSize() - moved;
            if (rest <= 0) job.outputs.remove(i); else job.outputs.set(i, entry.setStackSize(rest));
        }
    }
    /** Draws one job's worth of AE2 power; false when the grid cannot supply it, so the caller keeps the job queued. */
    private boolean drawPower(double amount) {
        try {
            return getProxy().getEnergy().extractAEPower(amount, Actionable.MODULATE, PowerMultiplier.CONFIG) >= amount - .001;
        } catch (GridAccessException ignored) { return false; }
    }
    @TileEvent(TileEventType.WORLD_NBT_WRITE) public void saveJobs(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        // Capped at NBT_JOB_LIMIT: everything past it is dropped rather than serialized, so the chunk tag stays
        // bounded no matter how deep the queue or how large a queue the tier declares.
        for (int i = 0, count = Math.min(jobs.size(), NBT_JOB_LIMIT); i < count; i++) {
            Job job = jobs.get(i);
            NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger("progress", job.progress);
            // A job the network pushed has no ejection face: ForgeDirection.UNKNOWN is written for it and reads back as
            // a face no neighbour push uses (pushToNeighbour skips it), so the retry keeps aiming at the grid.
            entry.setInteger("side", job.side == null ? ForgeDirection.UNKNOWN.ordinal() : job.side.ordinal());
            // cooldown and backoff are deliberately absent: they describe the output face as it was at the last
            // attempt, not the job itself. A reload is a queue change, so every job starts eligible again, one probe
            // per tick is paid for it at most (ASSEMBLY_LINE_RETRY_BUDGET), and the backoff is re-measured from there.
            NBTTagList outputs = new NBTTagList();
            for (IAEItemStack stack : job.outputs) {
                NBTTagCompound value = new NBTTagCompound();
                // AE2's own item tag, which is the format that can carry a long: "Cnt" is an NBTTagLong beside the
                // short id, the short damage and the item's own tag (695 util/item/AEItemStack.java:196-247), and it
                // reads back through setStackSize (695 api/storage/data/IAEStack.java:38-45) in :100-118. Count is
                // forced back to 1 because that writer leaves it at 0, and 0 is what a build without the "Cnt" reader
                // would hand to ItemStack.loadItemStackFromNBT (MC ItemStack.java:192-196): one item per entry is the
                // honest answer to a count that build cannot represent, and it cannot become a size-0 stack either.
                stack.writeToNBT(value);
                value.setByte("Count", (byte) 1);
                outputs.appendTag(value);
            }
            entry.setTag("outputs", outputs);
            list.appendTag(entry);
        }
        tag.setTag("peJobs", list);
    }
    @TileEvent(TileEventType.WORLD_NBT_READ) public void loadJobs(NBTTagCompound tag) {
        jobs.clear();
        cursor = 0;
        queuedItems = 0;
        NBTTagList list = tag.getTagList("peJobs", 10);
        // Same ceiling as the write side; a hand-edited or stale tag past it is truncated instead of loaded.
        for (int i = 0, count = Math.min(list.tagCount(), NBT_JOB_LIMIT); i < count; i++) {
            NBTTagCompound entry = list.getCompoundTagAt(i);
            Job job = new Job();
            job.progress = entry.getInteger("progress");
            job.side = ForgeDirection.getOrientation(entry.getInteger("side"));
            // cooldown and backoff stay 0 on purpose: see saveJobs. A hostile or stale tag cannot turn the load into a
            // retry storm either, because the retry pass is capped per tick whatever the queue holds.
            NBTTagList outputs = entry.getTagList("outputs", 10);
            for (int j = 0; j < outputs.tagCount(); j++) {
                NBTTagCompound value = outputs.getCompoundTagAt(j);
                // Two formats, one reader. A tag this build wrote carries "Cnt" and reads back as a long count; a tag
                // written before the queue could fold keeps its count in "Count", a byte, and is read the old way, so
                // an old save loads with exactly the quantities it was saved with.
                IAEItemStack stack;
                if (value.hasKey("Cnt")) {
                    stack = AEItemStack.loadItemStackFromNBT(value);
                } else {
                    ItemStack legacy = ItemStack.loadItemStackFromNBT(value);
                    stack = legacy == null ? null : AEItemStack.create(legacy);
                }
                // A hand-edited count is dropped rather than allowed to leave the long range the counter relies on.
                if (stack == null || stack.getStackSize() <= 0
                        || remaining(job) > Long.MAX_VALUE - stack.getStackSize()) continue;
                add(job.outputs, stack);
            }
            enqueue(job);
        }
    }
    /** The sample library, under this tile's own key: 36 slots of encoded patterns, written and read with the same
     *  helper AE2's own inventories use, so the array bounds are the ones AppEngInternalInventory enforces. */
    @TileEvent(TileEventType.WORLD_NBT_WRITE) public void savePatterns(NBTTagCompound tag) {
        patterns.writeToNBT(tag, PATTERN_TAG);
    }
    @TileEvent(TileEventType.WORLD_NBT_READ) public void loadPatterns(NBTTagCompound tag) {
        patterns.readFromNBT(tag, PATTERN_TAG);
        // The tag is written after a change, so it is already compacted; the row count and the decoded table are ours to
        // rebuild, and a tile being read has no grid yet, which makes the post below a no-op on a normal load.
        patternTable = null;
        rows = computeRows();
        postPatternChange();
    }
    /** Same key and the same helper AE2 uses (695 tile/crafting/TileMolecularAssembler.java:194/:215), so a tag written
     *  for either block reads back in the other. */
    @TileEvent(TileEventType.WORLD_NBT_WRITE) public void saveUpgrades(NBTTagCompound tag) {
        upgrades.writeToNBT(tag, "upgrades");
    }
    @TileEvent(TileEventType.WORLD_NBT_READ) public void loadUpgrades(NBTTagCompound tag) {
        for (int i = 0; i < upgrades.getSizeInventory(); i++) upgrades.setInventorySlotContents(i, null);
        upgrades.readFromNBT(tag, "upgrades");
    }
    @Override public void getDrops(net.minecraft.world.World world, int x, int y, int z, List<ItemStack> drops) {
        super.getDrops(world, x, y, z, drops);
        // One MC-sized chunk per entry, because a drop is an ItemStack and an ItemStack cannot hold a long: a folded
        // job that is broken while its outputs are blocked drops a stack of each item it owed and no more. There is no
        // alternative that is not worse - the only other shape is 10^9/64 separate stacks in one drop list.
        for (Job job : jobs) for (IAEItemStack stack : job.outputs) {
            ItemStack drop = stack.getItemStack();
            drop.stackSize = (int) Math.min(stack.getStackSize(), drop.getMaxStackSize());
            drops.add(drop);
        }
        // Cards are inventory, not progress: AE2 drops its upgrade slots the same way (695
        // tile/crafting/TileMolecularAssembler.java:333-343) rather than losing them with the block.
        for (int i = 0; i < upgrades.getSizeInventory(); i++) {
            ItemStack card = upgrades.getStackInSlot(i);
            if (card != null) drops.add(card);
        }
        // The library is inventory too: a broken block drops the patterns it was carrying.
        for (int i = 0; i < patterns.getSizeInventory(); i++) {
            ItemStack pattern = patterns.getStackInSlot(i);
            if (pattern != null) drops.add(pattern);
        }
    }
    /** The five slots this tier lets a card into. DefinitionUpgradeInventory cannot be reused here: it caps every card
     *  by Upgrades.getSupported(), which AE2 fills from its own registration (695 core/Registration.java:770), so a
     *  block of ours reads back a maximum of zero and would refuse every card (695
     *  parts/automation/DefinitionUpgradeInventory.java:19-31). The filter therefore lives here, on both halves every
     *  insertion path uses: isItemValidForSlot is what the inventory adaptors ask before writing (695
     *  util/inv/AdaptorIInventory.java:250,:273) and setInventorySlotContents is the write itself, so a caller that
     *  skips the first check still cannot put the wrong card in. */
    private final class UpgradeSlots extends AppEngInternalInventory {
        /** One card per slot, like AE2's upgrade inventory (695 parts/automation/UpgradeInventory.java:58-62): the slot
         *  count is then the card count the speed table reads. */
        UpgradeSlots() { super(TileParallelAssembler.this, UPGRADE_SLOTS, 1); }
        /** The one card this tier installs, or null for the cardless assembly line. */
        private Upgrades card() { return AEBlock.tier(TileParallelAssembler.this).upgrade; }
        @Override public boolean isItemValidForSlot(int slot, ItemStack stack) { return accepts(card(), stack); }
        /** The filter itself, taking the card as an argument so a caller that already resolved the tier once can scan
         *  all five slots without resolving it five more times (installedCards). */
        private boolean accepts(Upgrades card, ItemStack stack) {
            return card != null && stack != null && stack.getItem() instanceof IUpgradeModule
                    && ((IUpgradeModule) stack.getItem()).getType(stack) == card;
        }
        /** An illegal stack leaves the slot exactly as it was, so the player keeps the card it tried to install. */
        @Override public void setInventorySlotContents(int slot, ItemStack stack) {
            if (stack != null && (stack.stackSize != 1 || !isItemValidForSlot(slot, stack))) return;
            super.setInventorySlotContents(slot, stack);
        }
    }
    /**
     * Everything one library change costs, in one place and once: the empty holes are pushed to the tail, the decoded
     * table is dropped, the visible row count is recomputed and the grid is told to rebuild its list of our patterns.
     * Run on the server only, from onChangeInventory (:@see) - never from a tick.
     */
    private void patternsChanged() {
        compactPatterns();
        patternTable = null;
        rows = computeRows();
        postPatternChange();
    }
    /**
     * Fills every hole with the stack from the last occupied slot, one move at a time: the caller's rules are that the
     * library keeps its contents in the front of the array rather than moving N stacks by one, and that every move is a
     * single slot write. The two cursors make the "smallest gap" and "largest occupied" searches incremental, so the
     * whole pass is one walk of the array and at most one move per hole.
     *
     * <p>This is what makes a shrinking row count safe: when it returns, every empty slot sits after every occupied one,
     * so no row that holds a pattern can ever be the one that disappears (the rule that a later row must not vanish just
     * because an earlier one was emptied).
     */
    private void compactPatterns() {
        if (compacting) return;
        compacting = true;
        try {
            int gap = 0;
            int last = patterns.getSizeInventory() - 1;
            while (true) {
                while (gap < last && patterns.getStackInSlot(gap) != null) gap++;
                while (last > gap && patterns.getStackInSlot(last) == null) last--;
                if (gap >= last) return;
                ItemStack stack = patterns.getStackInSlot(last);
                // Into the hole first, and the source only once that write stuck: the slot refuses a stack it would not
                // accept, and clearing the source first would destroy such a stack instead of leaving it where it was.
                patterns.setInventorySlotContents(gap, stack);
                if (patterns.getStackInSlot(gap) != stack) return;
                patterns.setInventorySlotContents(last, null);
                gap++;
                last--;
            }
        } finally {
            compacting = false;
        }
    }
    /**
     * Rows the player may use: the row that holds the last pattern, plus one spare row so that the next write has a slot
     * (that spare is what makes a full row grow the library by one), and never more than PATTERN_ROWS. An empty library
     * still shows one row. Because compaction leaves every hole at the tail, the spare row is always empty, and because
     * the count never drops below the last occupied row, a pattern can never end up in a row nobody can see.
     */
    private int computeRows() {
        int last = -1;
        for (int i = patterns.getSizeInventory() - 1; i >= 0; i--) {
            if (patterns.getStackInSlot(i) != null) { last = i; break; }
        }
        if (last < 0) return 1;
        int lastRow = last / PATTERN_ROW;
        int count = lastRow + 1;
        if (count < PATTERN_ROWS && rowFull(lastRow)) count++;
        return count;
    }
    /** True when all nine slots of {@code row} hold a pattern. Non-null is the content test: the two guards on this
     *  inventory refuse every write that is not a decodable crafting pattern, so nothing else can sit there, and asking
     *  for a decode here would put NBT parsing on the path of every library change for no answer it could change. */
    private boolean rowFull(int row) {
        for (int i = row * PATTERN_ROW, end = i + PATTERN_ROW; i < end; i++) {
            if (patterns.getStackInSlot(i) == null) return false;
        }
        return true;
    }
    /** The decoded patterns, rebuilt on the next call after a change: 216 decodes once, then none until the library
     *  moves again. A network change does not invalidate it - the table depends on the slots, not on the grid - so a
     *  grid rebuild is served without touching NBT. */
    private ICraftingPatternDetails[] patternTable() {
        ICraftingPatternDetails[] table = patternTable;
        if (table == null) {
            table = new ICraftingPatternDetails[patterns.getSizeInventory()];
            for (int i = 0; i < table.length; i++) table[i] = patternOf(patterns.getStackInSlot(i));
            patternTable = table;
        }
        return table;
    }
    /** The sample library's slots. Same two guards the upgrade slots use, for the same reason: isItemValidForSlot is what
     *  an inventory adaptor asks before writing and setInventorySlotContents is the write itself, so a caller that skips
     *  the first check still cannot store what this block cannot run. One pattern per slot, like AE2's own pattern slots
     *  (695 container/implementations/ContainerInterface.java:104 gives every one of them a stack limit of one). */
    private final class PatternSlots extends AppEngInternalInventory {
        PatternSlots() { super(TileParallelAssembler.this, PATTERN_SLOTS, 1); }
        @Override public boolean isItemValidForSlot(int slot, ItemStack stack) { return acceptsPattern(slot, stack); }
        /** An illegal stack leaves the slot exactly as it was, so the player keeps the pattern it tried to install. */
        @Override public void setInventorySlotContents(int slot, ItemStack stack) {
            if (stack != null && (stack.stackSize != 1 || !isItemValidForSlot(slot, stack))) return;
            super.setInventorySlotContents(slot, stack);
        }
    }
    /**
     * What one library slot accepts: a decodable crafting-table pattern, on the assembly line only, and only in a row the
     * library is currently showing. The last condition is what keeps the growth honest - a shift click into the player
     * inventory cannot drop a pattern into a row nobody can see, it can only fill the spare row that is already on
     * screen, and filling that one is what makes the next row appear.
     */
    private boolean acceptsPattern(int slot, ItemStack stack) {
        return AEBlock.tier(this).instant && slot / PATTERN_ROW < rows && patternOf(stack) != null;
    }
    /** The pattern an encoded pattern item carries, or null when the item is not one, when its tag does not decode, or
     *  when the recipe is not one a crafting table can run - 695 items/misc/ItemEncodedPattern.java:188-194 turns every
     *  decode failure into null, a null world included, so this is safe to call before the tile has a world. */
    private ICraftingPatternDetails patternOf(ItemStack stack) {
        if (stack == null || !(stack.getItem() instanceof ICraftingPatternItem)) return null;
        ICraftingPatternDetails details = ((ICraftingPatternItem) stack.getItem()).getPatternForItem(stack, worldObj);
        return details != null && details.isCraftable() ? details : null;
    }
    /**
     * Tells this grid's crafting cache that the patterns this provider offers have changed: 695
     * me/cache/CraftingGridCache.java:334-337 answers the event by rebuilding the list, and that rebuild is where
     * provideCrafting is read again. 695 helpers/DualityInterface.java:414-418 posts this very event after rebuilding
     * its own pattern list, for the same reason.
     *
     * <p>No pauseRebuilds / unpauseRebuilds pair here, on purpose: 695 me/cache/CraftingGridCache.java:230-235 uses that
     * counter to coalesce the rebuilds of changes made *during a grid traversal*, whereas one library write is one
     * rebuild and there is nothing to coalesce. A move of several patterns writes one slot at a time and pays one
     * rebuild each, which is the price AE2's own interface pays per change as well.
     */
    private void postPatternChange() {
        if (worldObj == null || worldObj.isRemote) return;
        try {
            if (!getProxy().isActive()) return;
            getProxy().getGrid().postEvent(new MENetworkCraftingPatternChange(this, getProxy().getNode()));
        } catch (GridAccessException ignored) {
            // Not on a grid: joining one registers this provider and rebuilds the list by itself (695
            // me/cache/CraftingGridCache.java:195-198).
        }
    }
    private static final class Job {
        int progress;
        /** Visits left to wait before the next push attempt; 0 means eligible now. */
        int cooldown;
        /** The backoff last applied, in visits: 0, 1, 2, 4, 8, 16, 20. Not persisted, see saveJobs. */
        int backoff;
        /** The ejection face the pattern was pushed towards, or null for a pattern the network pushed from this block's
         *  own library - that job has no face and is delivered to the grid alone. */
        ForgeDirection side;
        /** What this job still owes, one entry per item identity and never a truncated count: IAEItemStack's stack size
         *  is a long (695 api/storage/data/IAEStack.java:38-45), so a folded push of 10^9 items is one entry instead of
         *  10^9 stacks. Science keeps its queue in the same form (AssemblerMatrixPatternState.java:25-26 keeps
         *  ArrayDeque&lt;IAEItemStack&gt; and books entirely in longs). The entries are disjoint by identity (see add)
         *  and the whole vector is clamped by clampAssemblerSize, so summing them cannot leave the long range. */
        final List<IAEItemStack> outputs = new ArrayList<>();
    }
}
