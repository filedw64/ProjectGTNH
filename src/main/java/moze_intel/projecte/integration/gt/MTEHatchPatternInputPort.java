package moze_intel.projecte.integration.gt;

import java.lang.reflect.Method;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidStack;

import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.events.MENetworkCraftingPatternChange;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.MachineSource;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.util.DimensionalCoord;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.util.Platform;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.objects.GTDualInputPattern;
import gregtech.api.util.GTUtility;
import gregtech.common.items.ItemIntegratedCircuit;
import gregtech.common.tileentities.machines.IDualInputHatchWithPattern;
import gregtech.common.tileentities.machines.IDualInputInventory;
import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;
import moze_intel.projecte.integration.ae2.NcSlotLease;
import moze_intel.projecte.utils.PELogger;

/**
 * Role 1 of {@link HatchRole}: a pattern input bus whose pattern count and fluid capability are both <b>block
 * parameters</b>, 576 items-only patterns on the red matter hatch and 1152 fluid-capable ones on the pan-galactic one,
 * with the same code path for both. The dark matter hatch carries no pattern row at all since wave 25.
 *
 * <p><b>Why a port and not the main tile.</b> GT's collectors are typed to concrete hatch families, and Java allows one
 * superclass, which the main tile already spends on {@code MTEHatchOutputBus} (its ME output role). So this class is a
 * real, unregistered {@code MTEHatchInputBus} owned by {@link MTEHatchProjectEBase}, sharing its block, its base tile
 * and its AE2 node, and never ticked by GT: the host ticks it from {@link MTEHatchProjectEBase#onPostTick}
 * ({@link #pe$tick}).</p>
 *
 * <p><b>A dual input hatch, exactly like GT's own crafting input.</b> This port is an
 * {@link IDualInputHatchWithPattern}, the interface GT's {@code MTEHatchCraftingInputME} implements
 * (MTEHatchCraftingInputME.java:113-115). GT only ever tests {@code instanceof} - there is no requirement to extend a
 * particular class - so the port keeps {@code MTEHatchInputBus} and gains the pattern semantics on top:
 * {@code MTEMultiBlockBase.addInputBusToMachineList} diverts an {@code IDualInputHatch} into {@code mDualInputHatches}
 * and returns before {@code mInputBusses.add} (MTEMultiBlockBase.java:2076-2081), which is what makes
 * {@code doCheckRecipe} (:1040-1068), {@code getAllStoredInputs} (:1814-1821) and {@code drain} (:1740-1754) read this
 * bus through the dual path instead of the plain input path. The {@code instanceof} GT tests is on the <b>base tile's
 * MTE</b>, i.e. on {@link MTEHatchProjectEBase}, which therefore implements {@code IDualInputHatch} and forwards every
 * call here.</p>
 *
 * <p><b>Two stores per pattern, as in GT.</b> A pushed recipe lives in the pattern's item list and fluid list - plain
 * lists, not inventory slots, exactly like {@code MTEHatchCraftingInputME.PatternSlot} (:118-141,
 * {@code insertItemsAndFluids} :385-398) - and GT consumes it through {@link PatternSlot#getItemInputs()} (:1055) and
 * {@link PatternSlot#getFluidInputs()} (:1056). The nine real slots per pattern stay, as the region {@link NcSlotLease} borrows not-consumed items into;
 * they take part in the recipe <em>search</em> through {@link PatternSlot#getPatternInputs()} (GT :232-253, SNL
 * {@code SuperCraftingInputHatchME.java:295-326}) and are never consumed.</p>
 *
 * <p><b>The slot formula</b> (P = {@link #pe$patternCount()}, everything absolute, 0 based):</p>
 *
 * <pre>
 *   patterns            0        .. P-1         one encoded pattern each
 *   circuit             P
 *   shared NC           P+1      .. P+81        9x9, the catalogue of not-consumed inputs shared by all patterns
 *   per pattern NC      P+82 + i*9 .. P+82 + i*9 + 8   nine slots that belong to pattern i alone
 * </pre>
 *
 * <p>P=576 gives {@code mInventory.length} 5842, P=1152 gives 11602 ({@link #pe$inventorySize}). The shared 81 plus the
 * circuit slot are {@link #getSharedItems()} (GT :974-979), the per-pattern nine are the lease's region.</p>
 *
 * <p><b>Not consumed inputs.</b> {@link NcSlotLease} borrows such an item from the ME network, writes it into the nine
 * slots of the pushing pattern and gives it back when the batch is over. This class is its {@link NcSlotLease.Host} and
 * answers the questions the component cannot answer itself: which absolute slots belong to that pattern
 * ({@link #pe$ncSlots}), whether a pattern that wants that item is still being fed ({@link #pe$ncBusy}, the GT signal
 * {@code PatternSlot.isItemEmpty()}, MTEHatchCraftingInputME.java:200-203) and whether a set of NC items may be placed at
 * all ({@link #pe$ncMayPlace}; {@link #pe$ncSharedSlots()} is {@code false} - these nine slots are invisible to every
 * other pattern).</p>
 *
 * <p><b>Virtual integrated circuit.</b> A pattern that configures an integrated circuit
 * ({@code gregtech.api.util.GTUtility#getIntegratedCircuit}, GTUtility.java:3957-3958 carrying a size 0 stack by
 * ItemList:2930-2933) does <b>not</b> spend one of its nine slots on it and never leases one from the network. The
 * circuit is a per pattern value ({@link PatternSlot#pe$circuitConfig}, NBT key {@link #NBT_PATTERN_CIRCUIT},
 * derived by {@link #pe$circuitOf} from the pattern item itself), and GT is shown a freshly synthesised stack of it
 * for exactly the moment it checks that pattern's recipe: in {@link PatternSlot#getPatternInputs()} - the list
 * {@code ProcessingLogic.tryCachePossibleRecipesFromPattern} builds the per pattern recipe cache from (:145-174,
 * caching because {@code IDualInputInventoryWithPattern.shouldBeCached} defaults to true) - and in
 * {@link PatternSlot#getItemInputs()}, the list GT actually matches (MTEMultiBlockBase:1055 hands
 * {@code sharedItems + getItemInputs()} to {@code ProcessingLogic.setInputItems}). Both are needed, and both are
 * provable: a zero cost ingredient must be <b>present</b> or the recipe is rejected outright
 * ({@code GTRecipe}:612-614 via {@code isRecipeInputEqual} :469-481 and {@code filterFindRecipe}
 * {@code RecipeMapBackend}:473-481), while it is never consumed because its remaining cost is zero
 * ({@code GTRecipe}:520-542). The circuit <em>slot</em> is deliberately not used: a ghost circuit written there is
 * stored as a size 0 stack (MetaTileEntity:543-554), which {@link #getSharedItems()} filters out like every other
 * empty stack, and one slot could only ever hold one value for all patterns anyway.
 *
 * <p><b>AE2 half.</b> The AE2 node belongs to the main tile, because that is the tile AE2 sees as the grid host
 * ({@code BaseMetaTileEntity} implements {@code IGridProxyable} and delegates to its MTE). AE2 therefore asks the
 * <em>main tile</em> for patterns, so {@link MTEHatchProjectEBase} implements {@code ICraftingProvider} and
 * {@code IInterfaceViewable} and forwards every call here; this class does the work and is the object the interface
 * terminal reads through {@link #pe$patternsView()}.</p>
 */
public class MTEHatchPatternInputPort extends MTEHatchInputBus
    implements HatchPort, ICraftingProvider, IDualInputHatchWithPattern, NcSlotLease.Host {

    /** Nine not-consumed item slots per pattern - the Tianquan/Yuheng contract: one pattern, its own nine slots. */
    public static final int PE_PER_PATTERN_SLOTS = 9;
    /** The shared not-consumed catalogue is 9x9, the same shape the SNL super crafting input uses. */
    public static final int PE_SHARED_COLUMNS = 9;
    public static final int PE_SHARED_ROWS = 9;
    public static final int PE_SHARED_SLOTS = PE_SHARED_COLUMNS * PE_SHARED_ROWS;
    /** Everything between the pattern region and the per-pattern regions: the circuit slot plus the shared 81. */
    public static final int PE_FLAT_AFTER_PATTERNS = 1 + PE_SHARED_SLOTS;
    /**
     * The pattern region itself, named the way the GUI names a region: the encoded patterns, one slot per pattern index.
     * It travels in the same message field as {@code -1} (the shared 81) and {@code index} (one pattern's nine slots), so
     * the list window can address a pattern slot with the very field the other two windows use for an NC slot - and a
     * client can never reach a slot the formula below does not name.
     */
    public static final int PE_REGION_PATTERNS = -2;

    /** GT's pattern NBT layout (MTEHatchCraftingInputME.java:400-416 and :133-173), so a reader that knows GT finds the same keys. */
    public static final String NBT_PATTERNS = "internalInventory";
    public static final String NBT_PATTERN_SLOT = "patternSlot";
    public static final String NBT_PATTERN_SLOT_NBT = "patternSlotNBT";
    public static final String NBT_PATTERN = "pattern";
    public static final String NBT_PATTERN_INVENTORY = "inventory";
    public static final String NBT_PATTERN_FLUIDS = "fluidInventory";
    /**
     * The pattern's virtual integrated circuit, beside {@link #NBT_PATTERN_INVENTORY}/{@link #NBT_PATTERN_FLUIDS} in
     * the same per-pattern compound; written only when the pattern configures one. See {@link #pe$circuitOf}.
     */
    public static final String NBT_PATTERN_CIRCUIT = "peCircuit";
    /**
     * The override key on the <b>pattern item's own tag</b>, which is the one copy of that value that travels with the
     * pattern when the player moves it to another bus or another machine. Only this mod writes it.
     */
    public static final String NBT_VIRTUAL_CIRCUIT = "peVirtualCircuit";
    /** Flat slots: only the non-empty ones are written, see {@link #pe$writeToNBT}. */
    public static final String NBT_FLAT = "pePatternFlat";
    public static final String NBT_FLAT_SLOT = "slot";
    public static final String NBT_FLAT_ITEM = "item";
    /** The P the tag was written with; a mismatch means the block now carries another pattern count. */
    public static final String NBT_PATTERN_COUNT = "pePatternCount";

    /** AE2FC's fluid packet and fluid drop, read by name so the mod staying absent cannot break this class. */
    private static final String PE_FLUID_PACKET = "com.glodblock.github.common.item.ItemFluidPacket";
    private static final String PE_FLUID_DROP = "com.glodblock.github.common.item.ItemFluidDrop";
    /** Both classes decode a packet with a static {@code getFluidStack(ItemStack)}; looked up per call, never cached. */
    private static final String PE_FLUID_GETTER = "getFluidStack";

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;
    /**
     * <b>Whether this bus accepts fluid patterns</b>, answered by the block it belongs to and by nothing else
     * ({@link MTEHatchProjectEBase#pe$patternFluids()}): {@code true} on the celestial hatch, {@code false} on the red
     * matter one, which is GT5u's {@code supportFluids} parameter (MTEHatchCraftingInputME.java:443-475 - the field and
     * the description text; {@code :1250-1254} is the getter that reports it).
     *
     * <p>A property of the block class, exactly like {@link #pe$patternCount}: not persisted, not synced, and therefore
     * unable to disagree with the tier that set it. A port with no host answers {@code false}, because a bus that has no
     * block behind it has no reason to claim the more capable tier.</p>
     */
    private final boolean pe$supportsFluids;
    private final int pe$patternCount;
    /** One slot per pattern index, created on demand; the slot owns the pattern and everything pushed into it. */
    private final PatternSlot[] pe$slots;
    private final NcSlotLease pe$lease = new NcSlotLease();
    /** Stable inventory shared by the interface terminals. */
    private final PatternView pe$patternsView = new PatternView();
    /** The recipe caches GT might hand us (MTEHatchCraftingInputME.java:982-986); see {@link #setProcessingLogic}. */
    private final List<ProcessingLogic> pe$logics = new ArrayList<>();
    /**
     * The ghost dishes of the block as of the last time GT's per-pattern recipe caches were dropped. GT keys its cache by the
     * pattern slot ({@code ProcessingLogic:84}) and stores the recipe set the pattern <em>first</em> resolved to
     * ({@code :167-173}); nothing on the pattern changes when the player swaps a dish on the block, so without this the
     * machine would keep answering with the recipe set of a dish that is no longer there.
     */
    private final ItemStack[] pe$dishesSeen = new ItemStack[MTEHatchProjectEBase.PE_HEAVEN_CULTURE_SLOTS];
    private BaseActionSource pe$source;
    private boolean pe$needSync = true;
    /** Set by a push, polled and cleared by {@link #justUpdated()} (GT :1120-1124, polled at MTEMultiBlockBase:700-703). */
    private boolean pe$justHadNewItems;
    /**
     * The filtered shared catalogue and the generation it was built at - see {@link #getSharedItems()}. Bumped by
     * {@link #pe$slotWritten} (the one choke point every inventory write goes through, including the load) and by
     * {@link #pe$invalidate()}.
     */
    private ItemStack[] pe$sharedCache;
    private int pe$sharedGen;
    private int pe$sharedGenSeen = -1;
    /** Last line {@link #pe$debugInputs} printed and how often it was called; only touched while patternDebug is on. */
    private String pe$inputsLine;
    private long pe$inputsCalls;

    /**
     * The sparse index of the <b>non-empty</b> slots - ascending absolute indices and nothing else - split in two, one
     * per region: {@link #pe$patternIdx} for the pattern region {@code [0, P)}, which {@link #inventories()} walks, and
     * {@link #pe$flatIdx} for the flat region {@code [P, size)}, which {@link #updateSlots()} prunes and
     * {@link #pe$writeToNBT} persists.
     *
     * <p><b>Why they are kept exact at the write point instead of rebuilt on read.</b> A lazily rebuilt index has to
     * rescan the whole inventory whenever anything was written since the last rebuild, and this bus is written on the
     * <em>crafting</em> path: {@link NcSlotLease} writes nine slots per push. On a machine that pushes every tick the
     * rebuild - not the scan it removes - becomes the per tick cost: measured on this exact model, a lazily rebuilt
     * index cost 4.6x / 4.5x the code it was meant to speed up at P=240 / P=720 on a bus pushing every two ticks,
     * because every rebuild is a full inventory pass. Maintaining the two indices
     * in place costs {@code O(log k)} when a slot lands in order (the shape of a push: its nine slots rise) and
     * {@code O(k)} when entries have to shift, with {@code k} the non-empty slots of <b>that region only</b>. So the
     * frequent write - a flat slot - never pays for 240 or 720 patterns, and a pattern write (installing a pattern,
     * loading the block) never pays for the flat region.</p>
     *
     * <p><b>Why the split also makes the readers cheap.</b> Each reader now walks one contiguous region of indices that
     * all hold something, so {@code updateSlots} visits no pattern slot at all and the pattern list never has to filter
     * the flat regions out.</p>
     *
     * <p><b>The generation check.</b> {@link #pe$idxGen} is bumped by every write these indices cannot follow -
     * {@link #pe$readFromNBT} writing {@code mInventory} slot by slot, a replaced or resized inventory - and the indices
     * remember the generation they are exact at ({@link #pe$idxBuiltGen}) together with the array and length they were
     * built from ({@link #pe$idxArray}, {@link #pe$idxLength}). Any mismatch means "rebuild before the next read", and
     * that rebuild is one forward pass, i.e. never more than the single scan whose two callers this replaces.</p>
     *
     * <p><b>The one writer that cannot be seen at all</b> is GregTech lowering {@code stackSize} in place on the live
     * {@link #getSharedItems()} references. It does not change <b>membership</b>: the slot stays non-null, stays in the
     * index, and {@link #updateSlots()} finds and prunes it exactly as it always did. Membership only changes through
     * {@link #setInventorySlotContents}, {@link #decrStackSize} or the load path, and all three are wired.</p>
     */
    private final Sparse pe$patternIdx = new Sparse();
    private final Sparse pe$flatIdx = new Sparse();
    /** Bumped by every write that can change the pattern list {@link #inventories()} caches. O(1) and idempotent. */
    private int pe$writeGen;
    /** Bumped by every write the indices cannot follow; what they are exact at is {@link #pe$idxBuiltGen}. */
    private int pe$idxGen;
    private int pe$idxBuiltGen = -1;
    /** The array and length the indices were built from: a replaced inventory rebuilds them whatever the generation says. */
    private ItemStack[] pe$idxArray;
    private int pe$idxLength = -1;
    /** The immutable pattern list {@link #inventories()} hands out, with the generation and array it was built from. */
    private List<IDualInputInventoryWithPattern> pe$patternList = Collections.emptyList();
    private ItemStack[] pe$patternListArray;
    private int pe$patternListGen = -1;
    /** False while the last build could not read every installed pattern yet; see {@link #pe$patternSlots()}. */
    private boolean pe$patternListReady;

    /**
     * The two lookups that used to walk every pattern slot, each as a map plus the generation it is exact at and the
     * inventory array it was built from.
     *
     * <p><b>{@link #pe$detailIdx}</b> answers {@link #pe$indexOf} by the <b>identity</b> of the parsed pattern: pattern
     * details object to the lowest pattern index holding it. A push hands back the very object
     * {@link #provideCrafting} received from {@link #pe$details(int)}, so the common lookup becomes one hash and one
     * field read instead of two passes over the whole pattern region.</p>
     *
     * <p><b>{@link #pe$busyIdx}</b> answers {@link #pe$ncBusy}: not-consumed item to the ascending pattern indices whose
     * not-consumed list wants it. The lease asks that question on its tick for every record that came due, and the old
     * answer - one installed-pattern loop per record - made a single question cost all 240 or 720 patterns. It is built
     * from {@code pe$ncWanted}, i.e. from the parsed details alone, so the nine slots a push fills never touch it and
     * only a pattern change does.</p>
     *
     * <p><b>Why {@link #pe$writeGen} is the right stamp for both.</b> That generation is already raised by every event
     * that can change which pattern a slot holds - a write to a pattern slot ({@link #pe$slotWritten}), the slot
     * {@link #pe$slot(int)} installs next to such a write, {@link #pe$readFromNBT} and {@link #pe$invalidate()} - so a
     * map can only be served while it still describes the slots. What a write cannot announce is a <b>replaced
     * inventory</b>, which is why each map also remembers {@code mInventory} itself; the pair of checks costs four field
     * reads, the same guard {@link #pe$patternSlots()} uses.</p>
     *
     * <p><b>Why a stale map cannot answer.</b> A build never edits a live map: it fills a fresh one and stamps and
     * swaps it at the end, so a lookup that already holds the old map finishes on it and the next one rebuilds. Both
     * maps are rebuilt from the sparse pattern index, i.e. one {@link #pe$slot(int)} per <b>installed</b> pattern and
     * none for the empty slots.</p>
     */
    private Map<ICraftingPatternDetails, Integer> pe$detailIdx = Collections.emptyMap();
    private int pe$detailIdxGen = -1;
    private ItemStack[] pe$detailIdxArray;
    private Map<WantedKey, int[]> pe$busyIdx = Collections.emptyMap();
    private int pe$busyIdxGen = -1;
    private ItemStack[] pe$busyIdxArray;
    /**
     * Perf counters behind {@link #pe$debugPerf}. Plain increments and no allocation, so a build with
     * {@link GTHatchConfig#patternDebug()} off pays no string for them; the four {@code pe$perf*At} fields are the last
     * line's totals, because the line prints deltas.
     */
    private long pe$slotScans;
    private long pe$viewBuilds;
    private long pe$viewHits;
    private long pe$indexBuilds;
    private long pe$perfScansAt;
    private long pe$perfBuildsAt;
    private long pe$perfHitsAt;
    private long pe$perfIndexAt;
    /** The same, for the two lookup maps; see {@link #pe$debugPerf2}. */
    private long pe$indexLookups;
    private long pe$idxMapBuilds;
    private long pe$busySlotScans;
    private long pe$perf2LookupsAt;
    private long pe$perf2BuildsAt;
    private long pe$perf2BusyAt;

    public MTEHatchPatternInputPort(MTEHatchProjectEBase host, int patternCount, int aTier, String[] aDescription) {
        super(
            "pe.pattern_input." + patternCount,
            aTier,
            pe$inventorySize(patternCount),
            aDescription,
            new ITexture[0][0][0]);
        this.pe$host = host;
        // Read once, at construction: the answer is a property of the block class, so it cannot change under a live port
        // and does not need to be re-asked on every push, tick or recipe check.
        this.pe$supportsFluids = host != null && host.pe$patternFluids();
        this.pe$patternCount = patternCount;
        this.pe$slots = new PatternSlot[patternCount];
        // Sorting an input bus compacts its stacks into the first slots (MTEHatchInputBus.java:179-210). On this bus that
        // would overwrite the pattern region with item stacks and break every slot index the GUI and the lease use, which
        // is why GT's own crafting input sets the same flag (MTEHatchCraftingInputME.java:458).
        this.disableSort = true;
    }

    // ---------------------------------------------------------------- the slot formula

    /** First slot of the pattern region; always 0, spelled out so the formula reads as one piece. */
    public static int pe$patternStart() {
        return 0;
    }

    /** The circuit slot, right behind the patterns ({@code MTEHatchInputBus#getCircuitSlot} is overridden to point here). */
    public static int pe$circuitSlot(int patternCount) {
        return patternCount;
    }

    /** First slot of the shared not-consumed catalogue: P+1. */
    public static int pe$sharedStart(int patternCount) {
        return patternCount + 1;
    }

    /** First slot of pattern {@code index}'s own nine slots: P+82 + index*9. */
    public static int pe$perPatternStart(int patternCount, int index) {
        return patternCount + PE_FLAT_AFTER_PATTERNS + index * PE_PER_PATTERN_SLOTS;
    }

    /** Total inventory length: 5842 for P=576, 11602 for P=1152. */
    public static int pe$inventorySize(int patternCount) {
        return patternCount + PE_FLAT_AFTER_PATTERNS + patternCount * PE_PER_PATTERN_SLOTS;
    }

    /** The pattern whose nine slots that absolute index belongs to, or -1 for every other region. */
    public static int pe$patternIndexOf(int patternCount, int slot) {
        final int first = patternCount + PE_FLAT_AFTER_PATTERNS;
        if (slot < first) return -1;
        final int relative = slot - first;
        if (relative >= patternCount * PE_PER_PATTERN_SLOTS) return -1;
        return relative / PE_PER_PATTERN_SLOTS;
    }

    public final int pe$patternCount() {
        return pe$patternCount;
    }

    public final int pe$inventorySize() {
        return pe$inventorySize(pe$patternCount);
    }

    public final int pe$circuitSlot() {
        return pe$circuitSlot(pe$patternCount);
    }

    public final int pe$sharedStart() {
        return pe$sharedStart(pe$patternCount);
    }

    public final int pe$perPatternStart(int index) {
        return pe$perPatternStart(pe$patternCount, index);
    }

    public final int pe$patternIndexOf(int slot) {
        return pe$patternIndexOf(pe$patternCount, slot);
    }

    /** The nine absolute slots of one pattern, or {@code null} for an index outside the region. */
    public final int[] pe$perPatternSlots(int index) {
        if (index < 0 || index >= pe$patternCount) return null;
        final int base = pe$perPatternStart(index);
        final int[] slots = new int[PE_PER_PATTERN_SLOTS];
        for (int i = 0; i < PE_PER_PATTERN_SLOTS; i++) slots[i] = base + i;
        return slots;
    }

    /**
     * First slot of a region: {@link #PE_REGION_PATTERNS} is the patterns themselves, -1 is the shared 81, any other
     * value is that pattern's nine.
     */
    public final int pe$regionStart(int region) {
        if (region == PE_REGION_PATTERNS) return pe$patternStart();
        return region < 0 ? pe$sharedStart() : pe$perPatternStart(region);
    }

    /** Size of a region; 0 for a pattern index that does not exist. */
    public final int pe$regionSize(int region) {
        if (region == PE_REGION_PATTERNS) return pe$patternCount;
        if (region < 0) return PE_SHARED_SLOTS;
        return region < pe$patternCount ? PE_PER_PATTERN_SLOTS : 0;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.PATTERN_INPUT;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.PATTERN_INPUT);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchPatternInputPort(pe$host, pe$patternCount, mTier, mDescriptionArray);
    }

    @Override
    public ITexture[] getTexturesActive(ITexture aBaseTexture) {
        return new ITexture[0];
    }

    @Override
    public ITexture[] getTexturesInactive(ITexture aBaseTexture) {
        return new ITexture[0];
    }

    /** The real base tile behind the host; the tile this port is attached to is a forwarding view. */
    private IGregTechTileEntity pe$realBase() {
        return pe$host == null ? null : pe$host.getBaseMetaTileEntity();
    }

    // ---------------------------------------------------------------- pattern storage

    /** The encoded pattern in that pattern slot, or {@code null}. */
    public final ItemStack pe$patternAt(int index) {
        return index < 0 || index >= pe$patternCount ? null : mInventory[index];
    }

    /**
     * Whether that stack may be installed in the pattern region: an encoded pattern. The details are not parsed here -
     * a pattern item whose recipe cannot be read yet is still a pattern, and {@link #pe$slot} upgrades it when it can.
     */
    public final boolean pe$acceptsPattern(ItemStack stack) {
        return stack != null && stack.stackSize > 0 && stack.getItem() instanceof ICraftingPatternItem;
    }

    /**
     * The slot of that pattern index, created on demand, or {@code null} when the slot holds no readable pattern.
     *
     * <p>One object per pattern, kept until the pattern item changes: GT keys its recipe cache by this very object
     * ({@code ProcessingLogic.java:84} and :151), so a fresh object on every call would grow that map without bound.
     * A slot whose pattern item is gone keeps its contents and is simply not handed out, so the next pattern installed
     * at this index inherits them (nothing is voided, see the class doc).</p>
     */
    public final PatternSlot pe$slot(int index) {
        if (index < 0 || index >= pe$patternCount) return null;
        final ItemStack stack = mInventory[index];
        final PatternSlot known = pe$slots[index];
        if (stack == null) return null;
        if (known != null && known.pe$isFor(stack) && known.pe$details() != null) return known;
        final ICraftingPatternDetails details = pe$parse(stack);
        if (details == null) return null;
        final PatternSlot slot = new PatternSlot(index, stack, details, null);
        if (known != null) slot.pe$inherit(known);
        pe$slots[index] = slot;
        // A slot object that did not exist a moment ago changes what inventories() walks, and it is installed without any
        // inventory write: a pattern that could not be parsed yet - no world during a load, for one - becomes readable
        // right here. Without this bump the cached pattern list would keep hiding it.
        pe$touchSlots();
        return slot;
    }

    /** The parsed details of that pattern slot; parsed once per stored pattern, see {@link PatternSlot}. */
    public final ICraftingPatternDetails pe$details(int index) {
        final PatternSlot slot = pe$slot(index);
        return slot == null ? null : slot.pe$details();
    }

    private ICraftingPatternDetails pe$parse(ItemStack stack) {
        if (!(stack.getItem() instanceof ICraftingPatternItem)) return null;
        final IGregTechTileEntity base = pe$realBase();
        final World world = base == null ? null : base.getWorld();
        if (world == null) return null;
        try {
            return ((ICraftingPatternItem) stack.getItem()).getPatternForItem(stack, world);
        } catch (Throwable t) {
            PELogger.logWarn("Could not read an encoded pattern in the ProjectE pattern input bus: " + t);
            return null;
        }
    }

    /** Drops every pattern slot with its contents; the caller re-installs both (see {@link #pe$readFromNBT}). */
    public final void pe$invalidate() {
        for (int i = 0; i < pe$slots.length; i++) pe$slots[i] = null;
        pe$touchSlots();
        // A reload or an inventory replacement is exactly the event no write reports, so the shared catalogue is rebuilt
        // from scratch here as well.
        pe$sharedGen++;
        pe$needSync = true;
    }

    /**
     * The pattern index holding exactly that details object, or -1.
     *
     * <p><b>The identity map first, and why that answer is exact.</b> {@link #pe$detailIdx} is keyed by object identity
     * and recorded in ascending slot order, so a hit answers the index the identity pass below would have answered -
     * including the "lowest index wins" rule when one object somehow sits in two slots. A miss cannot be answered by
     * the map at all, because the second pass compares with the pattern's own {@link Object#equals} rather than with
     * identity; both passes therefore still run, unchanged. That is also what keeps a <b>replaced</b> pattern unable to
     * answer here: even if a map were served one write too long, the passes read {@code mInventory} itself.</p>
     *
     * <p><b>What it costs.</b> A hit: one hash and one field read. A miss: exactly what every call cost before, and it
     * is booked into {@code slotScans} so a bus that misses on every push cannot look cheap in the perf line.</p>
     */
    public final int pe$indexOf(ICraftingPatternDetails wanted) {
        if (wanted == null) return -1;
        pe$indexLookups++;
        final Integer found = pe$detailIdx().get(wanted);
        if (found != null) return found.intValue();
        pe$slotScans += pe$patternCount;
        for (int i = 0; i < pe$patternCount; i++) {
            final ICraftingPatternDetails details = pe$details(i);
            if (details == wanted) return i;
        }
        pe$slotScans += pe$patternCount;
        for (int i = 0; i < pe$patternCount; i++) {
            final ICraftingPatternDetails details = pe$details(i);
            if (details != null && details.equals(wanted)) return i;
        }
        return -1;
    }

    /**
     * The identity map, rebuilt when a pattern slot can have changed; see {@link #pe$detailIdx}.
     *
     * <p>It walks the sparse pattern index rather than all P indices, so a build pays one {@link #pe$slot(int)} per
     * <b>installed</b> pattern - the same calls, in the same ascending order, that the two passes above make - and
     * nothing for a slot that holds no pattern item. The stamp is the generation read <b>before</b> the build, for the
     * reason given on {@link #pe$patternSlots()}: a slot installed inside the loop raises it, and the map is then stale
     * at once instead of hiding that slot.</p>
     */
    private Map<ICraftingPatternDetails, Integer> pe$detailIdx() {
        if (pe$detailIdxGen == pe$writeGen && pe$detailIdxArray == mInventory) return pe$detailIdx;
        final int gen = pe$writeGen;
        pe$ensureIdx();
        final Map<ICraftingPatternDetails, Integer> built = new IdentityHashMap<>();
        final Sparse pattern = pe$patternIdx;
        final int named = pattern.count();
        for (int k = 0; k < named; k++) {
            final int slot = pattern.at(k);
            final PatternSlot known = pe$slot(slot);
            if (known == null) continue;
            // Ascending slots, and the first slot holding an identity keeps it, which is the index the identity pass
            // of pe$indexOf answers for an object that somehow appears twice.
            final ICraftingPatternDetails details = known.pe$details();
            if (!built.containsKey(details)) built.put(details, Integer.valueOf(slot));
        }
        pe$slotScans += named;
        pe$idxMapBuilds++;
        pe$detailIdx = built;
        pe$detailIdxArray = mInventory;
        pe$detailIdxGen = gen;
        return built;
    }

    /** How many pattern slots currently hold something; the info text and the GUI header show it. */
    public final int pe$installedCount() {
        int count = 0;
        for (int i = 0; i < pe$patternCount; i++) {
            if (mInventory[i] != null) count++;
        }
        return count;
    }

    /** Every installed pattern, in slot order. */
    public final List<ICraftingPatternDetails> pe$installed() {
        final List<ICraftingPatternDetails> all = new ArrayList<>();
        for (int i = 0; i < pe$patternCount; i++) {
            final ICraftingPatternDetails details = pe$details(i);
            if (details != null) all.add(details);
        }
        return all;
    }

    /**
     * Slot writes land here - from the AE2 push, from the lease and from the player's own 3x3 window. A write below
     * {@code P} is a pattern change: the parsed details of that slot are dropped and the network is told on the next
     * post (GT does the same in {@code setInventorySlotContents}, MTEHatchCraftingInputME.java:1220-1226).
     */
    @Override
    public void setInventorySlotContents(int aIndex, ItemStack aStack) {
        super.setInventorySlotContents(aIndex, aStack);
        if (aIndex < 0 || aIndex >= getSizeInventory()) return;
        pe$slotWritten(aIndex);
        if (aIndex < pe$patternCount) {
            if (pe$host != null) pe$host.pe$terminalPatternChanged();
            pe$needSync = true;
            final PatternSlot known = pe$slots[aIndex];
            if (known != null && known.pattern != mInventory[aIndex]) {
                for (ProcessingLogic logic : pe$logics) logic.removeInventoryRecipeCache(known);
                // A pattern can be removed between an AE push and GT consumption. Its pending inputs stay at this index.
                PatternSlot pending = null;
                if (!known.isEmpty()) {
                    pending = new PatternSlot(aIndex, mInventory[aIndex], null, null);
                    pending.pe$inherit(known);
                }
                pe$slots[aIndex] = pending;
            }
        }
    }

    /**
     * The other write this inventory has: {@code super.decrStackSize} lowers or clears a slot without going through
     * {@link #setInventorySlotContents}, so it has to raise the index itself or the flat half of
     * {@link #pe$writeToNBT} - the only copy of a not-consumed item outside the world save - would persist nothing.
     *
     * <p>A removed pattern also invalidates the terminal snapshot and the advertised crafting list.</p>
     */
    @Override
    public ItemStack decrStackSize(int aIndex, int aAmount) {
        final ItemStack taken = super.decrStackSize(aIndex, aAmount);
        pe$slotWritten(aIndex);
        if (taken != null && aIndex >= 0 && aIndex < pe$patternCount) {
            pe$needSync = true;
            if (pe$host != null) pe$host.pe$terminalPatternChanged();
        }
        return taken;
    }

    /** A pattern bus never takes items from its faces; the player fills the NC slots in the block GUI (cf. GT :831-835). */
    @Override
    public boolean allowPutStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        return false;
    }

    @Override
    public boolean allowPullStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        return false;
    }

    @Override
    public int getCircuitSlot() {
        return pe$circuitSlot();
    }

    /**
     * Only the flat regions are compacted: the pattern region and the nine slots of every pattern keep their indices, or
     * every number in this class becomes a lie. Mirrors GT's own override (MTEHatchCraftingInputME.java:930-937).
     */
    @Override
    public void updateSlots() {
        pe$ensureIdx();
        // The flat region only, and only the slots that hold something: a slot the flat index does not name holds
        // nothing, so there was never anything to prune there, and the pattern region is not read at all - its slots
        // were never pruned before either, they are not handed to GregTech live, and nothing outside this class can
        // empty one. Walked from the end because dropping an entry shifts the ones behind it, which is where this walk
        // has already been.
        final Sparse flat = pe$flatIdx;
        final int named = flat.count();
        for (int k = named - 1; k >= 0; k--) {
            final int slot = flat.at(k);
            final ItemStack stack = mInventory[slot];
            if (stack == null) {
                flat.remove(slot);
                continue;
            }
            if (stack.stackSize <= 0) {
                mInventory[slot] = null;
                flat.remove(slot);
            }
        }
        pe$slotScans += named;
        disableSort = true;
    }

    // ---------------------------------------------------------------- the sparse indices

    /**
     * One region's ascending list of non-empty slots. Both operations are idempotent - adding a slot that is already
     * there, or removing one that is not, is a no-op - which is why a write can report the slot it touched without
     * knowing what the index already held, and why two writes to the same slot in one tick cost one entry, not two.
     *
     * <p>{@code slots} is capacity, {@link #count} is the truth, and {@code slots[0..count)} is always ascending, so a
     * reader can iterate its region without filtering. Appending at the end - the shape a push has, its nine slots
     * rising - costs one binary search and no move at all.</p>
     */
    private static final class Sparse {

        private int[] slots = new int[0];
        private int count;

        int count() {
            return count;
        }

        int at(int position) {
            return slots[position];
        }

        void add(int slot) {
            final int probe = Arrays.binarySearch(slots, 0, count, slot);
            if (probe >= 0) return;
            final int insert = -probe - 1;
            if (count == slots.length) slots = Arrays.copyOf(slots, Math.max(16, count * 2));
            System.arraycopy(slots, insert, slots, insert + 1, count - insert);
            slots[insert] = slot;
            count++;
        }

        void remove(int slot) {
            final int probe = Arrays.binarySearch(slots, 0, count, slot);
            if (probe < 0) return;
            System.arraycopy(slots, probe + 1, slots, probe, count - probe - 1);
            count--;
        }

        void clear() {
            count = 0;
        }
    }

    /**
     * Identity of a not-consumed item, in exactly the terms {@link NcSlotLease#wants} compares with
     * ({@link Platform#isSameItemPrecise}: item, damage and NBT) - the same notion {@code NcSlotLease.ItemKey} uses for
     * its availability cache, repeated here because that one is private to the lease.
     *
     * <p>The hash names the item instance and the damage only, so two stacks that differ in NBT share a bucket and are
     * separated by {@link #equals}. Equality implies an equal hash, because both fields the hash is built from are part
     * of equality, so a collision can only cost one comparison and never a wrong answer. Hashing a whole pattern tag on every
     * lookup is the one thing this avoids.</p>
     */
    private static final class WantedKey {

        private final ItemStack stack;

        private WantedKey(ItemStack stack) {
            this.stack = stack;
        }

        /** The key of that stack, or null when it cannot name an item, which no pattern can want. */
        private static WantedKey of(ItemStack stack) {
            return stack == null || stack.getItem() == null ? null : new WantedKey(stack);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof WantedKey && Platform.isSameItemPrecise(stack, ((WantedKey) other).stack);
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(stack.getItem()) * 31 + stack.getItemDamage();
        }
    }

    /**
     * Marks the cached pattern list stale. <b>O(1) and idempotent</b>: it only bumps a counter, so two writes in one
     * tick - or a slot installed by {@link #pe$slot(int)} next to a write that caused it - leave exactly one rebuild
     * pending, and no call scans anything.
     */
    private void pe$touchSlots() {
        pe$writeGen++;
    }

    /** The same, for the writes that reach {@code mInventory} without passing a setter: the indices are stale too. */
    private void pe$touchInventory() {
        pe$writeGen++;
        pe$idxGen++;
    }

    /** Whether the indices still describe {@code mInventory}; three field reads, no scan. */
    private boolean pe$idxStale() {
        return pe$idxBuiltGen != pe$idxGen || pe$idxArray != mInventory
            || pe$idxLength != (mInventory == null ? -1 : mInventory.length);
    }

    /**
     * Applies one written slot to the index of its region. Called <b>after</b> the write, so the answer is read from
     * {@code mInventory} itself and no caller has to describe what it did; idempotent, so two reports for the same slot
     * cost one entry.
     */
    private void pe$slotWritten(int slot) {
        // Any write can change what the shared catalogue answers (the circuit slot and the 9x9 region both live in
        // mInventory), so the cached array is dropped here - the one choke point every writer goes through, including the
        // NBT load (pe$readFromNBT ends in pe$invalidate).
        pe$sharedGen++;
        // Only a pattern slot can change the pattern list - a flat write moves items that list never contains - so only a
        // pattern write drops it. The indices hear about both; that is the rest of this method.
        if (slot >= 0 && slot < pe$patternCount) pe$writeGen++;
        if (pe$idxStale() || slot < 0 || slot >= pe$idxLength) return;
        final Sparse index = slot < pe$patternCount ? pe$patternIdx : pe$flatIdx;
        if (mInventory[slot] != null) index.add(slot);
        else index.remove(slot);
    }

    /**
     * Rebuilds both indices if, and only if, they are stale. One forward pass over {@code mInventory} - exactly the
     * pass {@link #updateSlots()} used to make every twenty ticks - and only after a load or an inventory replacement,
     * which are the two events a write cannot report.
     */
    private void pe$ensureIdx() {
        if (!pe$idxStale()) return;
        final ItemStack[] inventory = mInventory;
        final int size = inventory == null ? 0 : inventory.length;
        pe$patternIdx.clear();
        pe$flatIdx.clear();
        for (int i = 0; i < size; i++) {
            if (inventory[i] == null) continue;
            if (i < pe$patternCount) pe$patternIdx.add(i);
            else pe$flatIdx.add(i);
        }
        pe$slotScans += size;
        pe$indexBuilds++;
        pe$idxArray = inventory;
        pe$idxLength = size;
        pe$idxBuiltGen = pe$idxGen;
    }

    // ---------------------------------------------------------------- AE2 crafting provider

    /**
     * Advertises every installed pattern to the network. The main tile forwards this call, because the node - and
     * therefore the grid host - is the main tile; see the class doc.
     */
    @Override
    public void provideCrafting(ICraftingProviderHelper craftingTracker) {
        if (!functional() || craftingTracker == null) return;
        for (int i = 0; i < pe$patternCount; i++) {
            final ICraftingPatternDetails details = pe$details(i);
            if (details == null) continue;
            craftingTracker.addCraftingOption(this, details);
        }
    }

    /**
     * The CPU's push: the pattern's not-consumed inputs are borrowed from the network into its nine slots first
     * ({@link NcSlotLease#place}), then the recipe's items and fluids go into the pattern's own lists (GT :1073-1090).
     *
     * <p>The order is GT's contract: a {@code false} answer means <b>nothing was inserted</b>, so the CPU retries the same
     * push (MTEHatchCraftingInputME:1073-1090 inserts last and can no longer refuse). Borrowing first is the only way to
     * keep that promise, because that is the one step that can fail for a reason outside this bus - the network cannot
     * hand out a copy of a catalyst. Inserting first left the batch in the slot while the CPU still saw a failed push and
     * re-sent it, so every refused push duplicated the whole batch.</p>
     *
     * <p>The one refusal that comes after the borrow (a fluid packet that cannot be decoded) leaves the borrowed copy in
     * its nine slots; the lease recalls it on its own tick as soon as this pattern is quiet
     * ({@code NcSlotLease#tick} calls {@code pe$ncStillNeeded}/{@code pe$ncBusy}), so nothing is lost.</p>
     *
     * <p><b>An items-only bus refuses a fluid batch first of all</b> ({@link #pe$supportsFluids} {@code false}): the
     * table is scanned for GT's fluid carriers before the borrow, so such a batch costs one pass over nine stacks and
     * leaves the bus exactly as it was. This is the semantic GT5u gives its {@code supportFluids = false} crafting input
     * (MTEHatchCraftingInputME.java:1077-1085), and it is enforced here rather than there because AE2 calls
     * <b>this</b> {@code pushPattern}: this port names itself as the medium in {@code addCraftingOption}. The block's own
     * forwarding ({@code MTEHatchProjectEBase#pushPattern}) reaches the same gate by calling this method.</p>
     */
    @Override
    public boolean pushPattern(ICraftingPatternDetails patternDetails, InventoryCrafting table) {
        if (!functional() || patternDetails == null || table == null) {
            if (GTHatchConfig.patternDebug()) {
                pe$debugInputs(
                    "pushPattern refused: pattern role off or empty argument (functional=" + functional() + ", details="
                        + (patternDetails != null) + ", table=" + (table != null) + ")");
            }
            return false;
        }
        if (pe$realBase() == null || !pe$realBase().isAllowedToWork()) {
            if (GTHatchConfig.patternDebug()) pe$debugInputs("pushPattern refused: the block is not allowed to work");
            return false;
        }
        if (!pe$supportsFluids && pe$containsFluidPacket(table)) {
            // GT5u's check and GT5u's position (MTEHatchCraftingInputME:1077-1085): it runs before the batch is touched
            // at all. That order is this class's whole contract with the CPU - a false answer must mean "nothing was
            // inserted", or the CPU re-sends the same batch - so the fluid is caught here, ahead of the lease borrow and
            // ahead of the first item reaching the pattern's lists. Refusing, not dropping: a silently swallowed fluid
            // would leave a pattern with its items and without the fluid it asked for.
            if (GTHatchConfig.patternDebug()) {
                pe$debugInputs("pushPattern refused: this bus does not accept patterns that carry fluids");
            }
            return false;
        }
        final int index = pe$indexOf(patternDetails);
        final PatternSlot slot = pe$slot(index);
        if (slot == null) {
            if (GTHatchConfig.patternDebug()) {
                pe$debugInputs("pushPattern refused: no pattern slot for that pattern (index=" + index + ")");
            }
            return false;
        }
        if (!pe$lease.place(patternDetails, this)) {
            if (GTHatchConfig.patternDebug()) {
                pe$debugInputs("pushPattern refused: a not-consumed input cannot be handed out (pattern " + index + ")");
            }
            return false;
        }
        if (!slot.pe$insertItemsAndFluids(table)) {
            PELogger.logWarn(
                "A pushed pattern carried something the ProjectE pattern input bus cannot store as item or fluid; the push is refused");
            return false;
        }
        pe$justHadNewItems = true;
        markDirty();
        if (GTHatchConfig.patternDebug()) {
            pe$debugInputs(
                "pushPattern(pattern " + index + ") accepted: table=" + table.getSizeInventory() + " -> items="
                    + slot.pe$itemCount() + " fluids=" + slot.pe$fluidCount());
        }
        return true;
    }

    /** Never busy: every pattern owns its slot list, so a second push cannot collide with the first (GT :1092-1095). */
    @Override
    public boolean isBusy() {
        return false;
    }

    // ---------------------------------------------------------------- IDualInputHatch

    /**
     * Whether a push landed since the last poll, which is how the machine knows it has to check the recipe this tick
     * (GT :1120-1124, polled at MTEMultiBlockBase.java:700-703 - and polled means cleared).
     */
    @Override
    public boolean justUpdated() {
        final boolean had = pe$justHadNewItems;
        pe$justHadNewItems = false;
        if (GTHatchConfig.patternDebug()) pe$debugInputs("justUpdated() -> " + had);
        return had;
    }

    /** Only pushed material. The chamber already reads the physical pattern and shared-item slots. */
    void pe$collectStoredInputs(PeBatchOutputs contents, boolean items) {
        for (PatternSlot slot : pe$slots) {
            if (slot == null) continue;
            if (items) {
                for (ItemStack stack : slot.itemInventory) contents.add(stack, BigInteger.valueOf(stack.stackSize));
            } else {
                for (FluidStack stack : slot.fluidInventory) contents.add(stack, BigInteger.valueOf(stack.amount));
            }
        }
    }

    /** Every installed pattern slot, in index order; the machine's recipe check walks exactly this (GT :1098-1102). */
    @Override
    public Iterator<? extends IDualInputInventoryWithPattern> inventories() {
        if (!functional()) {
            // The one answer that makes a formed machine look blind: the block keeps its place in GT's list while its
            // pattern role is off, so the machine walks an empty iterator and never checks a recipe.
            if (GTHatchConfig.patternDebug()) pe$debugInputs("inventories() -> empty, the pattern role is switched off");
            return Collections.<IDualInputInventoryWithPattern>emptyList()
                .iterator();
        }
        final List<IDualInputInventoryWithPattern> all = pe$patternSlots();
        // Before GT is handed these slots: if the block's dishes changed since the last walk, the recipe sets it cached for
        // them no longer describe this machine (see pe$dropCachesIfDishesChanged).
        pe$dropCachesIfDishesChanged();
        if (GTHatchConfig.patternDebug()) {
            int filled = 0;
            for (IDualInputInventoryWithPattern slot : all) {
                if (!slot.isEmpty()) filled++;
            }
            pe$debugInputs("inventories() -> " + all.size() + " pattern slot(s), " + filled + " not empty");
        }
        return all.iterator();
    }

    /**
     * The pattern slots GT walks, as one immutable list that is rebuilt only when the set can have changed - a write to
     * a pattern slot ({@link #setInventorySlotContents}, {@link #decrStackSize}), a slot installed by
     * {@link #pe$slot(int)} once its pattern became readable, {@link #pe$readFromNBT} or {@link #pe$invalidate()}. The
     * machine calls {@code inventories()} once per recipe check (GT {@code doCheckRecipe}:1040-1068) and
     * {@code getAllItems()} on every one of those checks walks it again through this same method, so the old build - a
     * 240 or 720 iteration loop, a list and an iterator per call - was the per-tick cost this cache removes.
     *
     * <p><b>The elements are the same objects on every call.</b> That identity is not a side effect, it is the design:
     * GT keys its per pattern recipe cache by the {@code PatternSlot} object itself ({@code ProcessingLogic:84}), so a
     * rebuilt list must hold the very slots {@link #pe$slot(int)} has been handing out, never fresh copies. A rebuild
     * therefore <em>reuses</em> those objects and only re-collects them, which is why a pattern edit is visible at once
     * while a pattern that did not change keeps its identity and its cached recipe set.</p>
     *
     * <p><b>A list built while a pattern could not be read yet is not cached.</b> {@link #pe$slot(int)} answers
     * {@code null} for an encoded pattern whose details cannot be parsed <em>yet</em> - the tag of a chunk is loaded
     * before the world it is in, so {@code pe$readFromNBT} builds its slots with a null pattern and
     * {@link #pe$slot(int)} upgrades them on the first call that can parse. The machine calls this method every tick, so
     * the upgrade happens by itself; a cached list would have to be stamped stale at the exact moment the parse starts
     * working, and nothing announces that moment. Such a build is therefore published but <b>not stamped</b>, and the
     * next call builds again - which is what the code did before the cache existed, so the price of the rare
     * unreadable-pattern state is the old cost and never a wrong answer.</p>
     *
     * <p><b>No {@code ConcurrentModificationException} by construction.</b> The published list is unmodifiable and no
     * rebuild ever mutates it: a rebuild builds a new list and then swaps the field. An iterator taken before a write
     * therefore keeps walking its own snapshot, and a write landing inside GT's for-each - the lease writing the nine
     * not-consumed slots through {@link #setInventorySlotContents} - only raises the generation, so the next call builds
     * a new list and the running iteration finishes on the old one.</p>
     */
    /**
     * How many pattern slots this port carries and how many of them are not empty, as {@code slots/filled}, or
     * {@code ?/?} when the role is off and the iterator would be empty. One read for the role 24 lane diagnostic: a
     * lane pass that never applies anything has to be told apart from a port that holds one usable pattern.
     */
    public final String pe$slotCounts() {
        if (!functional()) return "?/?";
        final List<IDualInputInventoryWithPattern> all = pe$patternSlots();
        int filled = 0;
        for (int i = 0, size = all.size(); i < size; i++) {
            if (!all.get(i).isEmpty()) filled++;
        }
        return all.size() + "/" + filled;
    }

    private List<IDualInputInventoryWithPattern> pe$patternSlots() {
        if (pe$patternListReady && pe$patternListGen == pe$writeGen && pe$patternListArray == mInventory) {
            pe$viewHits++;
            return pe$patternList;
        }
        // Captured before the build: if pe$slot() installs a slot inside the loop it bumps the generation, and stamping
        // the list with the pre-build value is what makes that list stale again at once instead of hiding the slot.
        final int gen = pe$writeGen;
        pe$ensureIdx();
        final List<IDualInputInventoryWithPattern> built = new ArrayList<>();
        final Sparse pattern = pe$patternIdx;
        final int named = pattern.count();
        int pending = 0;
        for (int k = 0; k < named; k++) {
            final int slot = pattern.at(k);
            final PatternSlot known = pe$slot(slot);
            if (known != null) built.add(known);
            // A real encoded pattern that cannot be parsed yet: it may become readable with no write at all, so this
            // list must not be stamped fresh (see the class comment above). Anything else in a pattern slot is not a
            // pattern and can only become one by a write, which raises the generation.
            else if (pe$acceptsPattern(mInventory[slot])) pending++;
        }
        pe$slotScans += named;
        pe$patternList = Collections.unmodifiableList(built);
        pe$patternListArray = mInventory;
        pe$patternListGen = gen;
        pe$patternListReady = pending == 0;
        pe$viewBuilds++;
        return pe$patternList;
    }

    /**
     * The first slot that still holds something, which is what {@code drain} reads the fluids of
     * (GT :1244-1249, used at :1743-1747). Without it a fluid pattern of this bus could never be drained.
     */
    @Override
    public Optional<IDualInputInventory> getFirstNonEmptyInventory() {
        if (!functional()) return Optional.empty();
        for (int i = 0; i < pe$patternCount; i++) {
            final PatternSlot slot = pe$slot(i);
            if (slot != null && !slot.isEmpty()) return Optional.<IDualInputInventory>of(slot);
        }
        return Optional.empty();
    }

    /**
     * Whether this dual input inventory can carry fluids - the only question GT ever asks about a dual input hatch
     * ({@code MTEMultiBlockBase#drain}, GT :1742), answered here from {@link #pe$supportsFluids} exactly as GT's own
     * crafting input answers it from its {@code supportFluids} field (MTEHatchCraftingInputME.java:1250-1254).
     *
     * <p>An items-only bus says {@code false}, because its pattern fluid lists can never hold anything: telling GT
     * otherwise would let {@code drain} hunt for fluids in an inventory that structurally has none. Items are untouched
     * by this - {@link #functional()} stays the role switch and this flag is only the tier.</p>
     */
    @Override
    public boolean supportsFluids() {
        return functional() && pe$supportsFluids;
    }

    /**
     * The circuit slot plus the shared 9x9 catalogue, nulls removed - the region every installed pattern sees as extra
     * inputs (GT :974-979, fed into the recipe search at :1041 and :1055).
     */
    @Override
    public ItemStack[] getSharedItems() {
        if (!functional()) return new ItemStack[0];
        return pe$sharedCached();
    }

    /**
     * The filtered shared catalogue <b>whether or not the role is switched on</b> - {@code getPatternInputs} has always
     * read the catalogue without that test, so the test stays where it was (in {@code getSharedItems} only).
     *
     * <p><b>The cache, and why it cannot answer stale.</b> Its key is {@link #pe$sharedGen}, which
     * {@link #pe$slotWritten} raises on <em>every</em> inventory write (the circuit slot and the 9x9 region both live in
     * {@code mInventory}, and that method is the choke point both writers and the load go through) and which
     * {@link #pe$invalidate()} raises on a reload or an inventory replacement. Between two raises the set of present stacks
     * cannot change; their {@code stackSize} can, and that is fine - the array holds the live objects, so a size moved by
     * GregTech's in-place consumption is visible through it. Nothing here is a copy, so this is not the "cached a
     * decremented array" trap.</p>
     */
    private ItemStack[] pe$sharedCached() {
        if (pe$sharedCache != null && pe$sharedGenSeen == pe$sharedGen) return pe$sharedCache;
        pe$sharedCache = pe$buildShared();
        pe$sharedGenSeen = pe$sharedGen;
        return pe$sharedCache;
    }

    // ---------------------------------------------------------------- diagnostics (GTHatchConfig#patternDebug)

    /**
     * One line per <b>change</b> of what this bus answers, plus every two hundredth identical call.
     *
     * <p>Why not simply once per call: GregTech polls {@code justUpdated()} on every tick it considers a recipe check
     * (MTEMultiBlockBase:700-703) and walks {@code inventories()}/{@code getItemInputs()} inside
     * {@code doCheckRecipe} (:1040-1068), so a steady bus would write thousands of identical lines and hide the one line
     * that changed. The counter in front of every line is the answer to "did the machine ever ask?": a value that stops
     * growing means GT never came back to this bus.</p>
     */
    private void pe$debugInputs(String line) {
        final long calls = ++pe$inputsCalls;
        if (calls % 200 != 0 && line.equals(pe$inputsLine)) return;
        pe$inputsLine = line;
        if (GTHatchConfig.debug()) PELogger.logInfo("[PEPattern] asks=" + calls + " " + line);
    }

    /** The first stack of that array, so a log line can name what the machine was offered. */
    private static String pe$describe(ItemStack[] items) {
        if (items != null) {
            for (ItemStack stack : items) {
                if (stack != null) return stack.getDisplayName() + " x" + stack.stackSize;
            }
        }
        return "none";
    }

    /**
     * The filtered shared catalogue, rebuilt only when {@link #pe$sharedGen} moved. Javadoc for the invalidation rule is on
     * {@code getSharedItems}; the staging array itself is filled in one pass here rather than through the previous
     * "allocate 82, filter into a list, toArray" shape.
     */
    private ItemStack[] pe$buildShared() {
        final ItemStack[] raw = new ItemStack[1 + PE_SHARED_SLOTS];
        raw[0] = mInventory[pe$circuitSlot()];
        System.arraycopy(mInventory, pe$sharedStart(), raw, 1, PE_SHARED_SLOTS);
        return PePatternInputs.pe$present(raw);
    }

    /**
     * GT hands a dual input hatch the machine's {@code ProcessingLogic} so the hatch can drop the recipe sets it cached
     * for a pattern when that pattern's surroundings change (GT :1948-1950, impl :982-995) - and so that
     * {@link #pe$dropRecipeCaches} has a target at all.
     *
     * <p><b>It can only ever arrive through the host.</b> GT hands it to the object it put into
     * {@code mDualInputHatches}, i.e. to {@link MTEHatchProjectEBase} (the base tile's MTE, :2076-2081 /
     * :1944-1956), never to a port: {@code addInputBusToMachineList} :2072-2093 does not hand it out at all, and the
     * generic {@code addToMachineList} :1944-1956 is the one place that does - which our own collector intercepts before
     * it runs. So the host implements {@code IDualInputHatchWithPattern} and forwards, and {@link #pe$logics} is
     * still usually empty: GT's keying and clearing (see below) is what bounds a stale entry, not this list.</p>
     *
     * <p>What does bound it: the cache is keyed by the slot object ({@code ProcessingLogic:84}), a replaced pattern gets a
     * fresh slot, and GT drops the whole map when the machine's recipe map changes
     * ({@code ProcessingLogic.getCurrentRecipeMap} :359-362).</p>
     */
    @Override
    public void setProcessingLogic(ProcessingLogic pl) {
        if (pl != null && !pe$logics.contains(pl)) pe$logics.add(pl);
    }

    /** Drops the recipe set every known {@code ProcessingLogic} cached for any of this bus's slots (GT :988-995). */
    private void pe$dropRecipeCaches() {
        for (ProcessingLogic pl : pe$logics) {
            for (PatternSlot slot : pe$slots) {
                if (slot != null) pl.removeInventoryRecipeCache(slot);
            }
        }
    }

    /**
     * <b>The ghost dishes are part of what a pattern resolves to, so a change of dishes invalidates GT's per-pattern recipe
     * cache.</b> GT caches "this pattern slot resolves to that recipe set" the first time the pattern matches
     * ({@code ProcessingLogic:139-173}) and only drops it when the pattern itself changes
     * ({@code IDualInputHatchWithPattern#setProcessingLogic}'s javadoc names {@code MTEHatchCraftingInputME#onPatternChange}
     * as the model). A dish lives on the <em>block</em>, not on the pattern, so the model case never fires here: put dish A
     * in, let the machine cache its recipe, then swap to dish B - or add the first dish after a tick in which the block had
     * none - and the machine keeps answering with the old set, which reads as "no recipe" the moment the two disagree.
     *
     * <p>Called once per {@link #inventories()} walk, i.e. once per recipe check, and it allocates nothing while the dishes
     * are unchanged: the comparison reads the block's live stacks and only copies them when they differ. A block that
     * carries no dishes (the red matter row, or an unswitched heaven row) has an all-null signature and never trips this,
     * so a machine without the module pays one four-iteration comparison per check and nothing else.</p>
     */
    private void pe$dropCachesIfDishesChanged() {
        if (pe$host == null) return;
        boolean changed = false;
        for (int i = 0; i < pe$dishesSeen.length; i++) {
            final ItemStack live = pe$host.pe$heavenCulture(i);
            if (!ItemStack.areItemStacksEqual(live, pe$dishesSeen[i])) {
                changed = true;
                pe$dishesSeen[i] = live == null ? null : live.copy();
            }
        }
        if (changed) pe$dropRecipeCaches();
    }

    // ---------------------------------------------------------------- one pattern slot

    /**
     * One pattern of this bus: the encoded pattern, its parsed details and everything the CPU has pushed for it.
     *
     * <p>Modelled on {@code MTEHatchCraftingInputME.PatternSlot} (MTEHatchCraftingInputME.java:118-417): the pushed
     * items and fluids live in {@code ArrayList}s, GT consumes them through {@link #getItemInputs()}/{@link
     * #getFluidInputs()} (GT :1055-1056 - the stack objects handed out here are the live ones, because GT lowers their
     * size in place when the recipe runs), and the recipe <em>search</em> additionally sees the shared catalogue, the
     * pattern's own declared inputs and this pattern's nine not-consumed slots ({@link #getPatternInputs()}).</p>
     */
    public final class PatternSlot implements IDualInputInventoryWithPattern, NcSlotLease.SlotOwner {

        private final int index;
        private final ItemStack pattern;
        private final ICraftingPatternDetails details;
        private final List<ItemStack> itemInventory = new ArrayList<>();
        private final List<FluidStack> fluidInventory = new ArrayList<>();
        /** The integrated circuit this pattern configures (1..{@code ItemIntegratedCircuit.MAX_CIRCUIT_NUMBER}), or 0. */
        private int circuitConfig;

        private PatternSlot(int index, ItemStack pattern, ICraftingPatternDetails details, NBTTagCompound saved) {
            this.index = index;
            this.pattern = pattern;
            this.details = details;
            if (saved != null) pe$load(saved);
            this.circuitConfig = pe$circuitOf(pattern, details);
            if (this.circuitConfig == 0 && saved != null && saved.hasKey(NBT_PATTERN_CIRCUIT)) {
                // The pattern item could not be read when this slot was loaded (no world yet, for one), so the value
                // this bus wrote last time is the only answer available - and the same one the item would give once it
                // parses, because that is where it came from.
                this.circuitConfig = pe$clampCircuit(saved.getInteger(NBT_PATTERN_CIRCUIT));
            }
        }

        /** The pattern index of this slot, which is also what {@link NcSlotLease.SlotOwner} reports. */
        public int pe$index() {
            return index;
        }

        /** The encoded pattern item this slot was created for. */
        public ItemStack pe$pattern() {
            return pattern;
        }

        /** The parsed pattern; never null for a slot that exists. */
        public ICraftingPatternDetails pe$details() {
            return details;
        }

        /** The integrated circuit this pattern configures, or 0 when it configures none; see {@link #pe$circuitOf}. */
        public int pe$circuitConfig() {
            return circuitConfig;
        }

        /**
         * Sets this pattern's integrated circuit, 0 meaning "no circuit", and records it <b>on the pattern item</b>.
         *
         * <p>Why on the item: the value has to survive the player pulling the pattern out and pushing it into another
         * bus of another machine, and the pattern item is the only thing that travels. Nothing in this mod rewrites the
         * item's {@code in}/{@code out} lists to get there - the key is written beside them (see
         * {@link #NBT_VIRTUAL_CIRCUIT}), so a reader that knows nothing about this feature still sees the pattern it
         * encoded.</p>
         *
         * <p>The written value is authoritative even when it is 0: an explicit "this pattern uses no circuit" has to
         * win over the circuit the pattern's own NC list carries, or a pattern could never be told to use another one.
         * Callers wanting "derive it again" have to drop the key rather than write 0.</p>
         */
        public void pe$setCircuitConfig(int config) {
            final int clamped = pe$clampCircuit(config);
            this.circuitConfig = clamped;
            if (pattern == null) return;
            NBTTagCompound tag = pattern.getTagCompound();
            if (tag == null) {
                tag = new NBTTagCompound();
                pattern.setTagCompound(tag);
            }
            tag.setInteger(NBT_VIRTUAL_CIRCUIT, clamped);
        }

        /** The circuit stack GT has to see for this pattern, or {@code null} when it configures none. */
        public ItemStack pe$virtualCircuit() {
            return circuitConfig <= 0 ? null : GTUtility.getIntegratedCircuit(circuitConfig);
        }

        /** Whether this slot was created for that exact pattern item (id, damage and NBT). */
        public boolean pe$isFor(ItemStack stack) {
            return stack != null && pattern != null && Platform.isSameItemPrecise(pattern, stack);
        }

        /** Takes over what a replaced pattern left behind, so a pattern edit never voids a batch in flight. */
        private void pe$inherit(PatternSlot previous) {
            for (ItemStack stack : previous.itemInventory) {
                if (stack != null && stack.stackSize > 0) pe$insertItem(stack.copy());
            }
            for (FluidStack fluid : previous.fluidInventory) {
                if (fluid != null && fluid.amount > 0) pe$insertFluid(fluid.copy());
            }
        }

        @Override
        public ICraftingPatternDetails pe$ncPattern() {
            return details;
        }

        @Override
        public int pe$ncSlotIndex() {
            return index;
        }

        @Override
        public boolean isEmpty() {
            return isItemEmpty() && isFluidEmpty();
        }

        /** GT's own signal for "this pattern is being fed" (MTEHatchCraftingInputME.java:200-203). */
        public boolean isItemEmpty() {
            pe$pruneItems();
            return itemInventory.isEmpty();
        }

        public boolean isFluidEmpty() {
            pe$pruneFluids();
            return fluidInventory.isEmpty();
        }

        /** How many pushed item stacks that batch consists of; the debug line of {@code pushPattern} reports it. */
        public boolean pe$ownsConsumedView(Object view) {
            for (ItemStack item : itemInventory) if (item == view) return true;
            for (FluidStack fluid : fluidInventory) if (fluid == view) return true;
            return false;
        }

        public int pe$itemCount() {
            return itemInventory.size();
        }

        /** How many pushed fluid stacks that batch consists of. */
        public int pe$fluidCount() {
            return fluidInventory.size();
        }

        /**
         * Everything GregTech consumes for this pattern: the stacks the CPU pushed, handed out <b>live</b>, plus this
         * pattern's nine not-consumed slots as <b>copies</b>.
         *
         * <p><b>Why the nine belong here.</b> GT checks a cached recipe set against exactly
         * {@code sharedItems + getItemInputs()} (MTEMultiBlockBase:1055-1056, walked at ProcessingLogic:388-392 with
         * {@code matchedRecipe.maxParallelCalculatedByInputs(1, inputFluids, inputItems)}), and that method rejects the
         * recipe when a cost entry is provided by nothing ({@code GTRecipe}:612-614, and :586-589 for a provided list
         * shorter than the recipe). A catalyst that only {@link #getPatternInputs()} knows about therefore makes the
         * machine answer NO_RECIPE for ever - the pattern is installed, the pushed batch sits in the slot and GT never
         * starts, which is exactly the "machine does not see its inputs" picture. {@link NcSlotLease}'s own class doc
         * records the same reading (:33-41) for the two hosts it was written for, where the borrowed item lands in a
         * slot region that {@code getSharedItems()} hands to the check; the nine slots of this bus are per pattern, so
         * they have to be handed out from here instead.</p>
         *
         * <p><b>Why copies.</b> GT lowers {@code stackSize} in place on every object of this array
         * (ProcessingLogic:108-118 keeps the array; ParallelHelper:492 consumes through
         * GTRecipe.consumeInput:520-541, which does {@code providedItem.stackSize -= remainingCost}), which is what makes
         * the pushed batch disappear - but the same
         * in-place write would eat the item {@link NcSlotLease} borrowed from the network. "Not consumed" is implemented
         * as "a copy is consumed", the way GT's own crafting input offers its manual slots on every check.</p>
         */
        @Override
        public ItemStack[] getItemInputs() {
            if (isItemEmpty()) return new ItemStack[0];
            final int base = pe$perPatternStart(index);
            int borrowed = 0;
            for (int i = 0; i < PE_PER_PATTERN_SLOTS; i++) {
                final ItemStack there = mInventory[base + i];
                if (there != null && there.stackSize > 0) borrowed++;
            }
            final ItemStack circuit = pe$virtualCircuit();
            final ItemStack[] all = new ItemStack[itemInventory.size() + borrowed + (circuit == null ? 0 : 1)];
            int at = 0;
            for (ItemStack pushed : itemInventory) all[at++] = pushed;
            for (int i = 0; i < PE_PER_PATTERN_SLOTS; i++) {
                final ItemStack there = mInventory[base + i];
                if (there != null && there.stackSize > 0) all[at++] = there.copy();
            }
            // The circuit is the pattern's own configuration, not an item it owns: GTUtility.getIntegratedCircuit
            // (GTUtility.java:3957-3958, a size 0 stack by ItemList:2930-2933 / GTUtility:2862-2870) hands out a fresh
            // copy, exactly what a recipe carries for a zero cost ingredient - present so the recipe matches
            // (GTRecipe:595-616), and untouched by the consumption (GTRecipe:520-542, remainingCost stays 0).
            if (circuit != null) all[at] = circuit;
            if (GTHatchConfig.patternDebug()) {
                pe$debugInputs(
                    "getItemInputs(pattern " + index + ") len=" + all.length + " pushed=" + itemInventory.size()
                        + " notConsumed=" + borrowed + " circuit=" + circuitConfig + " first=" + pe$describe(all));
            }
            return all;
        }

        /**
         * The fluids GT consumes, handed out as the live objects of {@link #fluidInventory}. Nothing has to be drained
         * here, because both of GT's consumption paths work on these objects in place:
         *
         * <ul>
         * <li>{@code doCheckRecipe} passes this array straight into {@code ProcessingLogic.setInputFluids} (GT
         * :1055-1056), and {@code ProcessingLogic} keeps that array rather than a copy of it
         * (ProcessingLogic:120-127) - the very same path the item list above takes.</li>
         * <li>the {@code drain} overload that lowers a fluid amount out of an inventory has a dedicated
         * {@code IDualInputHatch} + {@code supportsFluids()} branch that rewrites the amounts of
         * {@code getFirstNonEmptyInventory().getFluidInputs()}, i.e. of these objects (GT :1742-1753). See
         * {@link #getFirstNonEmptyInventory()} for what that branch reads.</li>
         * </ul>
         *
         * <p>GT's own {@code MTEHatchCraftingInputME} supports fluid patterns on exactly these two paths. A fluid
         * packet that cannot be decoded is still refused when it is pushed ({@link #pe$insertItemsAndFluids}) rather
         * than stored as the wrong thing.</p>
         */
        @Override
        public FluidStack[] getFluidInputs() {
            if (isFluidEmpty()) {
                // <b>Nothing was pushed for this pattern, so the machine's own hatches are what it actually has.</b> GT
                // checks a cached recipe against {@code matchedRecipe.maxParallelCalculatedByInputs(1, inputFluids,
                // inputItems)} (ProcessingLogic:388-392) and on this path {@code inputFluids} is <em>only</em> what this
                // method returns (MTEMultiBlockBase:1056) - the real input hatches are not part of it. A pattern that
                // declares no fluid of its own (the catalyst is in the NC slots, the water comes from a normal fluid hatch)
                // therefore made the gate compute zero parallels and the machine answered NO_RECIPE for ever, which is the
                // "all the numbers are right but it does not start" report.
                //
                // <b>Live stacks, not copies.</b> {@code getStoredFluids()} hands out the hatches' own FluidStacks
                // (MTEMultiBlockBase:1696-1732, {@code MTEHatchInput#getFillableStack}), so the consumption GT performs
                // through {@code GTRecipe.consumeInput} lowers the real tank: one round really costs its 72 L. Nothing is
                // invented and nothing is duplicated - this array is the same water the hatch holds, not a second copy of
                // it.
                final MTEMultiBlockBase controller = pe$host == null ? null : pe$host.pe$host();
                if (controller == null) return new FluidStack[0];
                final java.util.ArrayList<FluidStack> stored = controller.getStoredFluids();
                final java.util.List<FluidStack> live = new java.util.ArrayList<>(stored.size());
                for (FluidStack fluid : stored) {
                    if (fluid != null) live.add(fluid);
                }
                return live.toArray(new FluidStack[live.size()]);
            }
            // The pattern's own fluid list - the list GT5u returns from this method (MTEHatchCraftingInputME:222-228).
            // On an items-only bus it is empty by construction, not by luck: pe$insertFluid refuses every write, pe$load
            // restores none, and pushPattern never gets that far. The branch above is something else and stays: those are
            // the multiblock's own input hatches (live stacks), so an items-only pattern whose recipe needs water still
            // runs off a normal fluid hatch instead of computing zero parallels.
            return fluidInventory.toArray(new FluidStack[fluidInventory.size()]);
        }

        /**
         * The inputs this pattern is searched with: the shared catalogue ({@code getSharedItems}), the pattern's own
         * declared inputs - fluid drops split out of the item list - and this pattern's nine not-consumed slots.
         * Nothing here is consumed; the recipe that matches is served from {@link #getItemInputs()}.
         */
        @Override
        public GTDualInputPattern getPatternInputs() {
            final List<ItemStack> items = new ArrayList<>();
            final List<FluidStack> fluids = new ArrayList<>();
            // The same cached catalogue getSharedItems answers with (it is already filtered, in slot order), instead of
            // rebuilding the 82 element staging array for every pattern. Nothing here is consumed - this list is the
            // search's view - so handing out the already-filtered array costs nothing.
            for (ItemStack shared : pe$sharedCached()) {
                if (shared != null && shared.stackSize > 0) items.add(shared);
            }
            final IAEItemStack[] declared = details == null ? null : details.getInputs();
            if (declared != null) {
                for (IAEItemStack single : declared) {
                    if (single == null) continue;
                    final ItemStack stack = single.getItemStack();
                    if (stack == null) continue;
                    // The circuit entry the pattern carries is replaced, not removed: the item keeps it (that is what
                    // makes the value derivable in another bus), but the search sees this pattern's configuration.
                    if (circuitConfig > 0 && pe$isCircuit(stack)) continue;
                    // An items-only bus does not search with the pattern's own fluid demand: the pushed batch can never
                    // satisfy it (pushPattern refuses it), so a recipe cached against that fluid could only be found and
                    // then fail. The carrier goes nowhere rather than into the item list - it is a fluid drop, not an item.
                    if (!pe$supportsFluids && pe$isFluidPacket(stack)) continue;
                    final FluidStack asFluid = pe$fluidOf(stack);
                    if (asFluid != null) fluids.add(asFluid);
                    else items.add(stack);
                }
            }
            final ItemStack circuit = pe$virtualCircuit();
            if (circuit != null) items.add(circuit);
            final int base = pe$perPatternStart(index);
            for (int i = 0; i < PE_PER_PATTERN_SLOTS; i++) {
                final ItemStack there = mInventory[base + i];
                if (there != null && there.stackSize > 0) items.add(there);
            }
            final GTDualInputPattern dual = new GTDualInputPattern();
            dual.inputItems = items.toArray(new ItemStack[items.size()]);
            dual.inputFluid = fluids.toArray(new FluidStack[fluids.size()]);
            return dual;
        }

        /**
         * Stores what the CPU pushed: a fluid packet becomes a {@link FluidStack}, everything else an {@link ItemStack}
         * (GT :385-398). A fluid packet that cannot be decoded is refused rather than stored as an item, so nothing is
         * silently turned into the wrong thing.
         */
        public boolean pe$insertItemsAndFluids(InventoryCrafting table) {
            for (int i = 0; i < table.getSizeInventory(); i++) {
                final ItemStack stack = table.getStackInSlot(i);
                if (stack == null || stack.stackSize <= 0) continue;
                final FluidStack fluid = pe$fluidOf(stack);
                if (fluid != null) {
                    pe$insertFluid(fluid);
                } else if (pe$isFluidPacket(stack)) {
                    PELogger.logWarn("A pushed pattern carried a fluid packet that cannot be decoded: " + stack);
                    return false;
                } else {
                    pe$insertItem(stack.copy());
                }
            }
            return true;
        }

        /** Merges by identity and appends what does not merge - a list has no per-item cap (GT :351-366). */
        private void pe$insertItem(ItemStack inserted) {
            for (ItemStack there : itemInventory) {
                if (there == null || there.stackSize <= 0) continue;
                if (!Platform.isSameItemPrecise(there, inserted)) continue;
                final int room = there.getMaxStackSize() - there.stackSize;
                if (room <= 0) continue;
                final int moved = Math.min(room, inserted.stackSize);
                there.stackSize += moved;
                inserted.stackSize -= moved;
                if (inserted.stackSize <= 0) return;
            }
            if (inserted.stackSize > 0) itemInventory.add(inserted);
        }

        /** The fluid twin of {@link #pe$insertItem} (GT :368-383; a fluid has no stack cap). */
        private void pe$insertFluid(FluidStack inserted) {
            // An items-only bus has no fluid list at all. pushPattern refuses such a batch before it is stored and says
            // so in the log, so a fluid arriving here is a path that should not have had one; refuse the write rather
            // than trust the caller. Together with {@link #pe$load} this makes the list structurally empty.
            if (!pe$supportsFluids) return;
            for (FluidStack there : fluidInventory) {
                if (there == null || there.amount <= 0) continue;
                if (!there.isFluidEqual(inserted)) continue;
                final int moved = Math.min(Integer.MAX_VALUE - there.amount, inserted.amount);
                there.amount += moved;
                inserted.amount -= moved;
                if (inserted.amount <= 0) return;
            }
            if (inserted.amount > 0) fluidInventory.add(inserted);
        }

        private void pe$pruneItems() {
            for (int i = itemInventory.size() - 1; i >= 0; i--) {
                final ItemStack there = itemInventory.get(i);
                if (there == null || there.stackSize <= 0) itemInventory.remove(i);
            }
        }

        private void pe$pruneFluids() {
            for (int i = fluidInventory.size() - 1; i >= 0; i--) {
                final FluidStack there = fluidInventory.get(i);
                if (there == null || there.amount <= 0) fluidInventory.remove(i);
            }
        }

        /** GT's per-pattern NBT (MTEHatchCraftingInputME.java:400-416): pattern, item list, fluid list, circuit. */
        public NBTTagCompound pe$writeToNBT(NBTTagCompound nbt) {
            if (pattern != null) nbt.setTag(NBT_PATTERN, pattern.writeToNBT(new NBTTagCompound()));
            pe$pruneItems();
            pe$pruneFluids();
            final NBTTagList items = new NBTTagList();
            for (ItemStack stack : itemInventory) {
                items.appendTag(stack.writeToNBT(new NBTTagCompound()));
            }
            nbt.setTag(NBT_PATTERN_INVENTORY, items);
            final NBTTagList fluids = new NBTTagList();
            for (FluidStack fluid : fluidInventory) {
                fluids.appendTag(fluid.writeToNBT(new NBTTagCompound()));
            }
            nbt.setTag(NBT_PATTERN_FLUIDS, fluids);
            if (circuitConfig > 0) nbt.setInteger(NBT_PATTERN_CIRCUIT, circuitConfig);
            return nbt;
        }

        /** Reads back what {@link #pe$writeToNBT} wrote, GT's layout with GT's keys (GT :133-173). */
        private void pe$load(NBTTagCompound saved) {
            final NBTTagList items = saved.getTagList(NBT_PATTERN_INVENTORY, Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < items.tagCount(); i++) {
                final ItemStack stack = ItemStack.loadItemStackFromNBT(items.getCompoundTagAt(i));
                if (stack != null && stack.stackSize > 0) itemInventory.add(stack);
            }
            final NBTTagList fluids = saved.getTagList(NBT_PATTERN_FLUIDS, Constants.NBT.TAG_COMPOUND);
            // Only a fluid-capable bus restores fluids: an items-only one never stored any (see pe$insertFluid), and a
            // save written by a build that did must not put them back into a list the push path refuses to fill.
            for (int i = 0; pe$supportsFluids && i < fluids.tagCount(); i++) {
                final FluidStack fluid = FluidStack.loadFluidStackFromNBT(fluids.getCompoundTagAt(i));
                if (fluid != null && fluid.amount > 0) fluidInventory.add(fluid);
            }
        }
    }

    /**
     * Whether a batch the CPU wants to push carries a fluid at all, i.e. GT5u's scan over the crafting table
     * (MTEHatchCraftingInputME:1077-1085) expressed against this bus's two carriers instead of GT5u's one class.
     *
     * <p>Reads nothing but the table: it runs before the pattern's slot is touched, so an items-only bus can refuse a
     * fluid batch without leaving anything behind. A carrier whose decoder is unreachable still counts as a fluid - the
     * caller refuses it either way, which is what keeps such a packet from being stored as an item (the alternative
     * {@link PatternSlot#pe$insertItemsAndFluids} would pick).</p>
     */
    private static boolean pe$containsFluidPacket(InventoryCrafting table) {
        for (int i = 0; i < table.getSizeInventory(); i++) {
            final ItemStack stack = table.getStackInSlot(i);
            if (stack != null && pe$isFluidPacket(stack)) return true;
        }
        return false;
    }

    /** Whether that stack is one of AE2FC's fluid carriers; the class is matched by name, no hard dependency. */
    private static boolean pe$isFluidPacket(ItemStack stack) {
        if (stack.getItem() == null) return false;
        final String name = stack.getItem()
            .getClass()
            .getName();
        return PE_FLUID_PACKET.equals(name) || PE_FLUID_DROP.equals(name);
    }

    /**
     * The {@link FluidStack} a fluid carrier stands for, or null when that stack is no carrier.
     *
     * <p>AE2FC decodes both carriers with a static {@code getFluidStack(ItemStack)}; the method is looked up by name so
     * the mod staying absent cannot break this class. A carrier whose decoder cannot be reached answers null, and the
     * caller refuses the push instead of storing the packet as an item.</p>
     */
    private static FluidStack pe$fluidOf(ItemStack stack) {
        if (stack == null || !pe$isFluidPacket(stack)) return null;
        try {
            final Method getter = stack.getItem()
                .getClass()
                .getMethod(PE_FLUID_GETTER, ItemStack.class);
            final Object decoded = getter.invoke(null, stack);
            return decoded instanceof FluidStack ? (FluidStack) decoded : null;
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------------------------------------------------------- virtual integrated circuit

    /**
     * The integrated circuit a pattern configures: 1..{@code ItemIntegratedCircuit.MAX_CIRCUIT_NUMBER}
     * ({@code ItemIntegratedCircuit.java:52}), or 0 for "none".
     *
     * <p>Three answers, in this order, and the order is the point:</p>
     * <ol>
     * <li>the override on the <b>pattern item</b> ({@link #NBT_VIRTUAL_CIRCUIT}), when the player set one: it is
     * authoritative even when it says 0, and it is the only copy that travels with the pattern;</li>
     * <li>otherwise the circuit entry the pattern already carries as a not-consumed input, whose damage is the
     * configuration - this is what makes the value re-derivable in <b>another</b> bus of another machine, with no
     * block NBT involved at all;</li>
     * <li>otherwise 0.</li>
     * </ol>
     *
     * <p><b>The pattern item is only read here.</b> Its {@code in} list is never rewritten - not to drop the circuit,
     * not to set one - because that list is what a second bus derives the same answer from; the override above is the
     * one place this feature writes to the item, and it writes beside the list rather than into it.</p>
     */
    public static int pe$circuitOf(ItemStack pattern, ICraftingPatternDetails details) {
        final NBTTagCompound tag = pattern == null ? null : pattern.getTagCompound();
        if (tag != null && tag.hasKey(NBT_VIRTUAL_CIRCUIT)) return pe$clampCircuit(tag.getInteger(NBT_VIRTUAL_CIRCUIT));
        for (IAEItemStack single : NcSlotLease.wantedOf(details)) {
            final ItemStack stack = single == null ? null : single.getItemStack();
            if (pe$isCircuit(stack)) return pe$clampCircuit(stack.getItemDamage());
        }
        return 0;
    }

    /** Clamps a circuit number into what a circuit item can express; anything below 1 means "no circuit". */
    public static int pe$clampCircuit(int config) {
        if (config < 1) return 0;
        return config > ItemIntegratedCircuit.MAX_CIRCUIT_NUMBER ? ItemIntegratedCircuit.MAX_CIRCUIT_NUMBER : config;
    }

    /** Whether that stack is one of GregTech's configuration circuits ({@code gt.integrated_circuit}, damage 1..24). */
    public static boolean pe$isCircuit(ItemStack stack) {
        return stack != null && stack.getItem() instanceof ItemIntegratedCircuit;
    }

    /** The {@link IAEItemStack} twin of {@link #pe$isCircuit(ItemStack)}. */
    public static boolean pe$isCircuit(IAEItemStack item) {
        return item != null && pe$isCircuit(item.getItemStack());
    }

    /**
     * Sets the integrated circuit of one installed pattern, 0 for "none", and drops the recipe caches so the next check
     * sees it.
     *
     * <p>The value is written onto the pattern item ({@link PatternSlot#pe$setCircuitConfig}), which is what makes it
     * survive the pattern being pulled out and pushed into another bus. Nothing else has to be cleared: unlike a slot,
     * a circuit configuration owns no inventory state, so there is nothing that could leak into the next pattern
     * installed at this index - {@link PatternSlot} derives its own value from its own item.</p>
     *
     * @return false when that index holds no readable pattern, i.e. when there was nothing to configure
     */
    public final boolean pe$setCircuitConfig(int index, int config) {
        final PatternSlot slot = pe$slot(index);
        if (slot == null) return false;
        slot.pe$setCircuitConfig(config);
        if (pe$host != null) pe$host.pe$terminalPatternChanged();
        pe$needSync = true;
        markDirty();
        pe$dropRecipeCaches();
        return true;
    }

    // ---------------------------------------------------------------- NcSlotLease.Host

    @Override
    public IInventory pe$ncContainer() {
        return this;
    }

    @Override
    public int[] pe$ncSlots(ICraftingPatternDetails details) {
        final int index = pe$indexOf(details);
        if (index < 0) return new int[0];
        return pe$perPatternSlots(index);
    }

    @Override
    public List<ICraftingPatternDetails> pe$ncPatterns() {
        return pe$installed();
    }

    @Override
    public IMEInventory<IAEItemStack> pe$ncNetwork() {
        final AENetworkProxy proxy = pe$host == null ? null : pe$host.getProxy();
        if (proxy == null || !proxy.isActive()) return null;
        try {
            return proxy.getStorage()
                .getItemInventory();
        } catch (GridAccessException e) {
            return null;
        }
    }

    @Override
    public BaseActionSource pe$ncSource() {
        if (pe$source == null) {
            final IGregTechTileEntity base = pe$realBase();
            if (base instanceof IActionHost) pe$source = new MachineSource((IActionHost) base);
        }
        return pe$source;
    }

    /** The nine slots of a pattern belong to that pattern alone, so no other pattern can ever see them. */
    @Override
    public boolean pe$ncSharedSlots() {
        return false;
    }

    /** With one pattern per region there is nothing to serialise: every set of NC items is acceptable. */
    @Override
    public boolean pe$ncMayPlace(IAEItemStack[] wanted) {
        return functional();
    }

    @Override
    public boolean pe$ncStillNeeded(int slot, IAEItemStack item) {
        // A port whose role is switched off is not a host any more: nothing it installed is being fed, so nothing it
        // borrowed may be kept - this is the sticky contract's "the host is gone" branch, and on a host that is not
        // sticky it only restores the answer of an empty pattern list.
        if (!functional()) return false;
        final int index = pe$patternIndexOf(slot);
        if (index < 0) return false;
        final ICraftingPatternDetails details = pe$details(index);
        if (details == null) return false;
        return NcSlotLease.wants(pe$ncWanted(details), item);
    }

    /**
     * What the lease has to put into this pattern's nine slots: its not-consumed entries <b>without the integrated
     * circuit</b>.
     *
     * <p>The circuit is not an item this bus owns. It is a per pattern configuration
     * ({@link PatternSlot#pe$circuitConfig}) that GT is shown only while it checks that pattern's recipe, synthesised
     * in {@link PatternSlot#getItemInputs()}. Leaving it in the set would cost one of the nine slots, one network lease
     * and one entry of the busy scan for something that can be produced for free, and it would be the only reason an
     * otherwise slot free pattern competes for slots at all.</p>
     */
    @Override
    public IAEItemStack[] pe$ncWanted(ICraftingPatternDetails details) {
        final IAEItemStack[] all = NcSlotLease.wantedOf(details);
        int kept = 0;
        for (IAEItemStack entry : all) {
            if (!pe$isCircuit(entry)) kept++;
        }
        if (kept == all.length) return all;
        final IAEItemStack[] rest = new IAEItemStack[kept];
        int at = 0;
        for (IAEItemStack entry : all) {
            if (!pe$isCircuit(entry)) rest[at++] = entry;
        }
        return rest;
    }

    /**
     * These nine slots belong to that pattern alone, so a borrowed copy may stay there for as long as the pattern is
     * installed - the sticky contract of {@link NcSlotLease.Host#pe$ncSticky()}; {@code ncSticky} turns it back off.
     */
    @Override
    public boolean pe$ncSticky() {
        return GTHatchConfig.ncSticky();
    }

    /**
     * Quiet ticks before even a sticky copy is given back: {@code ncIdleTicks} (400 = 20 s) while
     * {@link GTHatchConfig#ncSticky()} is on, and the one second of {@link NcSlotLease#FINISH_IDLE_TICKS} while it is
     * off - "off" has to mean the timing the GregTech and SNL hosts have, not a mix of both.
     */
    @Override
    public int pe$ncIdleTicks() {
        return GTHatchConfig.ncSticky() ? GTHatchConfig.ncIdleTicks() : NcSlotLease.FINISH_IDLE_TICKS;
    }

    /** Ticks one successful extraction is trusted; {@code ncAvailabilityTicks}, 100 = 5 s by default. */
    @Override
    public int pe$ncAvailabilityTicks() {
        return GTHatchConfig.ncAvailabilityTicks();
    }

    /**
     * Whether a pattern that wants that item still has a batch in flight: its own item or fluid list is not empty.
     *
     * <p>That is GT's signal - {@code PatternSlot.isItemEmpty()} (MTEHatchCraftingInputME.java:200-203), the same
     * reading SNL's {@code itemInventory} gives (SuperCraftingInputHatchME.java:258-261) - and deliberately not "are the
     * nine slots empty": the lease itself is what fills those, so they stay occupied for as long as the lease is alive.
     * Asked for every installed pattern that needs the item, not only the one the record came from, because a sibling
     * pattern can still be running the same catalyst.</p>
     *
     * <p><b>Only the patterns that want that item are visited</b> ({@link #pe$busyIdx}), because this is the lease's
     * per tick question and one item must not cost every installed pattern. The bucket holds exactly the slots
     * {@link NcSlotLease#wants} would have accepted, in ascending slot order, and the emptiness test is the same two
     * calls in the same order, so the answer - including "the first busy pattern decides" - is the one it always was;
     * only the width of the walk changed.</p>
     */
    @Override
    public boolean pe$ncBusy(IAEItemStack item) {
        if (item == null) return false;
        // The item half of wants(): an entry that names no stack is wanted by no pattern, and the old loop said so by
        // failing isSameItemPrecise for every slot.
        final WantedKey key = WantedKey.of(item.getItemStack());
        if (key == null) return false;
        final int[] holders = pe$busyIdx().get(key);
        if (holders == null) return false;
        pe$busySlotScans += holders.length;
        for (int index : holders) {
            final PatternSlot slot = pe$slot(index);
            if (slot == null) continue;
            if (!slot.isItemEmpty() || !slot.isFluidEmpty()) return true;
        }
        return false;
    }

    /**
     * The inverted index behind {@link #pe$ncBusy}: not-consumed item to the ascending pattern indices whose
     * not-consumed list contains it; see {@link #pe$busyIdx}.
     *
     * <p>It is built from {@link #pe$ncWanted} - the list the query used to test slot by slot, i.e. what the pattern
     * <em>declares</em> and not what a slot currently holds - so a push, which writes nine slots, cannot make it stale.
     * Only a pattern change or a replaced inventory can, and both raise what the stamp compares. Two entries of one
     * pattern naming the same catalyst collapse to one index, exactly as "does this list contain it" answers.</p>
     */
    private Map<WantedKey, int[]> pe$busyIdx() {
        if (pe$busyIdxGen == pe$writeGen && pe$busyIdxArray == mInventory) return pe$busyIdx;
        final int gen = pe$writeGen;
        pe$ensureIdx();
        final Map<WantedKey, List<Integer>> built = new HashMap<>();
        final Sparse pattern = pe$patternIdx;
        final int named = pattern.count();
        for (int k = 0; k < named; k++) {
            final int slot = pattern.at(k);
            final PatternSlot known = pe$slot(slot);
            if (known == null) continue;
            for (IAEItemStack wanted : pe$ncWanted(known.pe$details())) {
                final WantedKey key = WantedKey.of(wanted == null ? null : wanted.getItemStack());
                if (key == null) continue;
                List<Integer> holders = built.get(key);
                if (holders == null) {
                    holders = new ArrayList<>();
                    built.put(key, holders);
                }
                // Ascending slots, one index per slot: the list is a set.
                if (holders.isEmpty() || holders.get(holders.size() - 1).intValue() != slot) {
                    holders.add(Integer.valueOf(slot));
                }
            }
        }
        final Map<WantedKey, int[]> frozen = new HashMap<>(Math.max(16, built.size() * 2));
        for (Map.Entry<WantedKey, List<Integer>> entry : built.entrySet()) {
            final List<Integer> from = entry.getValue();
            final int[] to = new int[from.size()];
            for (int i = 0; i < to.length; i++) to[i] = from.get(i).intValue();
            frozen.put(entry.getKey(), to);
        }
        pe$slotScans += named;
        pe$idxMapBuilds++;
        pe$busyIdx = frozen;
        pe$busyIdxArray = mInventory;
        pe$busyIdxGen = gen;
        return frozen;
    }

    /**
     * The lease calls this after every placement and recall, i.e. on the crafting path. What changes then is only the
     * nine not-consumed slots, which the recipe <em>search</em> reads through
     * {@link PatternSlot#getPatternInputs()}: the recipe sets GT cached for a slot are dropped here, exactly as GT does
     * when a manual slot is edited (MTEHatchCraftingInputME.java:988-995, reached from :1214), and the network is told
     * about the medium again on the next post.
     */
    @Override
    public void pe$ncInvalidate() {
        pe$needSync = true;
        pe$dropRecipeCaches();
    }

    @Override
    public long pe$ncNow() {
        final IGregTechTileEntity base = pe$realBase();
        final World world = base == null ? null : base.getWorld();
        return world == null ? 0L : world.getTotalWorldTime();
    }

    // ---------------------------------------------------------------- tick, called by the host

    /**
     * The host's tick. A port is not the base tile's MTE, so GT never ticks it: everything periodic happens here, in the
     * host's {@code onPostTick}, which also means the world and the node are already in a sane state.
     */
    public void pe$tick(long timer) {
        if (pe$realBase() == null || !pe$realBase().isServerSide()) return;
        pe$lease.tick(this);
        if (GTHatchConfig.patternDebug() && timer % 200 == 0) {
            pe$debugLease();
            pe$debugPerf();
            pe$debugPerf2();
        }
        if (timer % 20 == 0) updateSlots();
        if (!pe$needSync || timer % 10 != 0) return;
        pe$needSync = !pe$postPatternChange();
    }

    /**
     * One line per two hundred ticks with what the lease has done since this bus was created: copies placed, records
     * given back, and network round trips the availability cache spared.
     *
     * <p>That is the jitter counter the sticky lease exists for: a machine that keeps borrowing and returning the same
     * catalyst shows {@code placed} and {@code recalled} climbing together, one that settled shows {@code placed}
     * standing still while {@code skipped} takes the pushes.</p>
     */
    private void pe$debugLease() {
        PELogger.logInfo(
            "[PEPattern] lease: placed=" + pe$lease.pe$placedCount() + " recalled=" + pe$lease.pe$recalledCount()
                + " skipped=" + pe$lease.pe$skippedCount() + " sticky=" + GTHatchConfig.ncSticky());
    }

    /**
     * The four counters as <b>deltas since the previous line</b>, so each number is the cost of the last two hundred
     * ticks and can be read against the same line from a build without the sparse index.
     *
     * <ul>
     * <li>{@code slotScans} - every inventory slot this class looked at: the prune pass of {@link #updateSlots()}, the
     * flat half of {@link #pe$writeToNBT}, the pattern list build, every index rebuild, and the two lookup maps of
     * {@link #pe$debugPerf2} (their builds, plus the pattern region a missed {@link #pe$indexOf} still walks). Before
     * the index this was 2481 / 7281 per twenty ticks from {@code updateSlots} alone, plus a full pattern region per
     * recipe check from {@code inventories()}.</li>
     * <li>{@code viewBuilds} / {@code cacheHits} - how often {@link #inventories()} had to build the pattern list
     * against how often it served the one it already had. A bus whose patterns do not change shows a handful of builds
     * and a {@code cacheHits} that climbs with every recipe check.</li>
     * <li>{@code indexBuilds} - how often the index had to be rebuilt, i.e. one scan per write window rather than one
     * per twenty ticks.</li>
     * </ul>
     *
     * <p>Only called while {@link GTHatchConfig#patternDebug()} is on: with it off no counter is ever formatted, which is
     * the whole of the "no string when debug is off" requirement, since the counters themselves are plain field
     * increments on paths that already write.</p>
     */
    private void pe$debugPerf() {
        final long scans = pe$slotScans - pe$perfScansAt;
        final long builds = pe$viewBuilds - pe$perfBuildsAt;
        final long hits = pe$viewHits - pe$perfHitsAt;
        final long rebuilds = pe$indexBuilds - pe$perfIndexAt;
        pe$perfScansAt = pe$slotScans;
        pe$perfBuildsAt = pe$viewBuilds;
        pe$perfHitsAt = pe$viewHits;
        pe$perfIndexAt = pe$indexBuilds;
        PELogger.logInfo(
            "[PEPattern] perf: slotScans=" + scans + " viewBuilds=" + builds + " cacheHits=" + hits + " indexBuilds="
                + rebuilds);
    }

    /**
     * The two lookup maps' counters as <b>deltas since the previous line</b>, next to the same line from a build
     * without them, so one two hundred tick window compares directly with the other:
     *
     * <ul>
     * <li>{@code indexLookups} - calls to {@link #pe$indexOf}, i.e. one per {@code pushPattern} and one per
     * {@code pe$ncSlots}. Before the map every one of them was two passes over the pattern region; a lookup the map
     * does not hold still is, and it books that scan into {@code slotScans} of the line above.</li>
     * <li>{@code mapBuilds} - how often a lookup map had to be <b>built</b>, both maps together, because both are
     * rebuilt by the same event. A bus whose patterns do not change shows a handful against thousands of lookups; a
     * number that climbs with {@code indexLookups} means something invalidates the pattern slots every tick and the map
     * is not paying for itself.</li>
     * <li>{@code busyScans} - pattern slots {@link #pe$ncBusy} examined in this window, i.e. the width of the buckets it
     * was asked about, summed. Before the inverted index the same window cost 240 or 720 per question whatever the
     * answer was.</li>
     * </ul>
     *
     * <p>Only called while {@link GTHatchConfig#patternDebug()} is on: with it off none of these counters is ever
     * formatted, which is the whole of "no string when debug is off", because they are plain field increments on paths
     * that already run.</p>
     */
    private void pe$debugPerf2() {
        final long lookups = pe$indexLookups - pe$perf2LookupsAt;
        final long builds = pe$idxMapBuilds - pe$perf2BuildsAt;
        final long busy = pe$busySlotScans - pe$perf2BusyAt;
        pe$perf2LookupsAt = pe$indexLookups;
        pe$perf2BuildsAt = pe$idxMapBuilds;
        pe$perf2BusyAt = pe$busySlotScans;
        if (GTHatchConfig.debug()) PELogger.logInfo("[PEPattern] perf2: indexLookups=" + lookups + " mapBuilds=" + builds + " busyScans=" + busy);
    }

    /** Tells the network that this medium's pattern list changed (GT's {@code postMEPatternChange}, :1181-1191). */
    private boolean pe$postPatternChange() {
        final AENetworkProxy proxy = pe$host == null ? null : pe$host.getProxy();
        if (proxy == null || !proxy.isActive()) return false;
        try {
            proxy.getGrid()
                .postEvent(new MENetworkCraftingPatternChange(this, proxy.getNode()));
            return true;
        } catch (GridAccessException ignored) {
            return false;
        }
    }

    // ---------------------------------------------------------------- interface terminal

    /** Rows the AE2 interface terminal draws: an empty row stays available, and a full row opens its successor. */
    public int pe$rows() {
        if (pe$host == null || !pe$host.shouldDisplay()) return 0;
        pe$ensureIdx();
        final int occupied = pe$patternIdx.count();
        final int last = occupied == 0 ? -1 : pe$patternIdx.at(occupied - 1);
        return PePatternTerminalRows.rows(last, occupied, pe$patternCount);
    }

    /** Current active row capacity; bounded by the tier's fixed inventory and never compacts existing slots. */
    private int pe$visiblePatternLimit() {
        return Math.min(pe$patternCount, pe$rows() * pe$rowSize());
    }

    boolean pe$replaceTerminalPattern(int index, ItemStack expected, ItemStack replacement) {
        return pe$patternsView.replaceIfUnchanged(index, expected, replacement);
    }

    public int pe$rowSize() {
        return PE_SHARED_COLUMNS;
    }

    /** The pattern region as the terminal reads it; {@link #getSizeInventory()} would hand it the NC regions too. */
    public IInventory pe$patternsView() {
        return pe$patternsView;
    }

    public DimensionalCoord pe$location() {
        final IGregTechTileEntity base = pe$realBase();
        if (base == null || base.getWorld() == null) return null;
        return new DimensionalCoord(base.getWorld(), base.getXCoord(), base.getYCoord(), base.getZCoord());
    }

    public TileEntity pe$tileEntity() {
        return (TileEntity) pe$realBase();
    }

    /** What the terminal prints above the pattern grid: the host's name plus the pattern count. */
    public String pe$displayName() {
        final MetaTileEntity host = pe$host;
        final String base = host == null ? mName : host.getLocalName();
        return base + " (" + pe$patternCount + ")";
    }

    private final class PatternView extends PePatternTerminalRows {

        @Override
        public int getSizeInventory() {
            return pe$visiblePatternLimit();
        }

        @Override
        ItemStack read(int index) {
            return pe$patternAt(index);
        }

        @Override
        void write(int index, ItemStack stack) {
            MTEHatchPatternInputPort.this.setInventorySlotContents(index, stack);
            markDirty();
        }

        @Override
        boolean accepts(ItemStack stack) {
            return pe$acceptsPattern(stack);
        }

        @Override
        public void markDirty() {
            if (pe$host != null) pe$host.markDirty();
        }

        @Override
        public String getInventoryName() {
            return pe$displayName();
        }
    }

    // ---------------------------------------------------------------- persistence

    /**
     * Writes this port into <b>the host's</b> tag - a port has no tile of its own, so GT never calls {@code saveNBTData}
     * on it. Patterns keep GT's layout ({@link #NBT_PATTERNS}/{@link #NBT_PATTERN_SLOT}/{@link #NBT_PATTERN_SLOT_NBT}
     * with {@link #NBT_PATTERN}/{@link #NBT_PATTERN_INVENTORY}/{@link #NBT_PATTERN_FLUIDS} inside, GT :400-416); every
     * flat slot is written <b>only when it is not empty</b>, because 11602 mostly empty slots would otherwise put a few
     * hundred kilobytes of air into every chunk save.
     */
    public void pe$writeToNBT(NBTTagCompound tag) {
        tag.setInteger(NBT_PATTERN_COUNT, pe$patternCount);

        final NBTTagList patterns = new NBTTagList();
        for (int i = 0; i < pe$patternCount; i++) {
            final ItemStack stack = mInventory[i];
            // A slot whose pattern went away is still written, contents and all, so a replaced pattern can never void a
            // batch that was in flight: the next pattern installed at this index inherits those contents.
            final PatternSlot stored = pe$slots[i];
            final PatternSlot known = stored != null && (stack == null || stored.pe$isFor(stack)) ? stored : pe$slot(i);
            if (stack == null && known == null) continue;
            final NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger(NBT_PATTERN_SLOT, i);
            final NBTTagCompound slot = new NBTTagCompound();
            if (known == null) {
                slot.setTag(NBT_PATTERN, stack.writeToNBT(new NBTTagCompound()));
                slot.setTag(NBT_PATTERN_INVENTORY, new NBTTagList());
                slot.setTag(NBT_PATTERN_FLUIDS, new NBTTagList());
            } else {
                known.pe$writeToNBT(slot);
            }
            entry.setTag(NBT_PATTERN_SLOT_NBT, slot);
            patterns.appendTag(entry);
        }
        tag.setTag(NBT_PATTERNS, patterns);

        // Required, not defensive: a save can follow a load in the same tick, and the load only raises the generation.
        pe$ensureIdx();
        final NBTTagList flat = new NBTTagList();
        final Sparse filled = pe$flatIdx;
        final int named = filled.count();
        // Ascending, so the tag list keeps the slot order it always had; a slot the flat index does not name holds
        // nothing and was never written anyway.
        for (int k = 0; k < named; k++) {
            final int i = filled.at(k);
            final ItemStack stack = mInventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            final NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger(NBT_FLAT_SLOT, i);
            entry.setTag(NBT_FLAT_ITEM, stack.writeToNBT(new NBTTagCompound()));
            flat.appendTag(entry);
        }
        pe$slotScans += named;
        tag.setTag(NBT_FLAT, flat);
    }

    /** Reads back what {@link #pe$writeToNBT} wrote; a tag with another pattern count is refused slot by slot. */
    public void pe$readFromNBT(NBTTagCompound tag) {
        pe$invalidate();
        final int saved = tag.hasKey(NBT_PATTERN_COUNT) ? tag.getInteger(NBT_PATTERN_COUNT) : pe$patternCount;
        if (saved != pe$patternCount) {
            PELogger.logWarn(
                "A ProjectE pattern input bus was saved with " + saved + " pattern slots but this block now has "
                    + pe$patternCount
                    + "; only the slots that exist in both layouts are restored");
        }

        final NBTTagList patterns = tag.getTagList(NBT_PATTERNS, Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < patterns.tagCount(); i++) {
            final NBTTagCompound entry = patterns.getCompoundTagAt(i);
            final int slot = entry.getInteger(NBT_PATTERN_SLOT);
            if (slot < 0 || slot >= pe$patternCount) continue;
            final NBTTagCompound savedSlot = entry.getCompoundTag(NBT_PATTERN_SLOT_NBT);
            final ItemStack pattern = ItemStack.loadItemStackFromNBT(savedSlot.getCompoundTag(NBT_PATTERN));
            if (pattern == null) {
                // An entry without a pattern is what a replaced pattern left behind: no slot is handed out for it (see
                // pe$slot) and the next pattern installed at this index inherits the contents.
                pe$slots[slot] = new PatternSlot(slot, null, null, savedSlot);
                continue;
            }
            mInventory[slot] = pattern;
            // The slot object owns the pattern, its parsed details and everything pushed for it, so it is built from the
            // tag rather than from the inventory - one place, whether the pattern was pushed or loaded. It is built even
            // when the pattern cannot be parsed yet (no world during a load, for one) so the contents survive; pe$slot
            // upgrades it as soon as the parse succeeds.
            pe$slots[slot] = new PatternSlot(slot, pattern, pe$parse(pattern), savedSlot);
        }

        final NBTTagList flat = tag.getTagList(NBT_FLAT, Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < flat.tagCount(); i++) {
            final NBTTagCompound entry = flat.getCompoundTagAt(i);
            final int slot = entry.getInteger(NBT_FLAT_SLOT);
            if (slot < pe$circuitSlot() || slot >= getSizeInventory()) continue;
            final ItemStack stack = ItemStack.loadItemStackFromNBT(entry.getCompoundTag(NBT_FLAT_ITEM));
            if (stack == null) continue;
            mInventory[slot] = stack;
        }
        disableSort = true;
        pe$touchInventory();
        if (pe$host != null) pe$host.pe$terminalPatternChanged();
        pe$needSync = true;
        markDirty();
    }

    /** The lease ledger; the host writes it at its own top level, next to GregTech's keys (see {@code NcSlotLease}). */
    public NcSlotLease pe$lease() {
        return pe$lease;
    }

    // ---------------------------------------------------------------- GUI support

    /**
     * The label the pattern list shows and the search matches: the pattern's first output, or - when the pattern carries
     * no readable output - the encoded pattern's own name. Search over outputs is what makes "jump to the pattern that
     * makes X" work, since every encoded pattern is called "Encoded Pattern".
     */
    public String pe$labelOf(int index) {
        final ItemStack stack = pe$patternAt(index);
        if (stack == null) return "";
        final ICraftingPatternDetails details = pe$details(index);
        if (details != null) {
            try {
                final IAEItemStack[] outputs = details.getCondensedOutputs();
                if (outputs != null && outputs.length > 0 && outputs[0] != null
                    && outputs[0].getItemStack() != null) {
                    return outputs[0].getItemStack()
                        .getDisplayName();
                }
            } catch (Throwable ignored) {
                // A malformed pattern must not break the list; the stack name below is the fallback.
            }
        }
        return stack.getDisplayName();
    }

    /** Whether that pattern matches a search string: its label, its own name or its absolute index. */
    public boolean pe$matches(int index, String query) {
        if (query == null || query.isEmpty()) return true;
        final ItemStack stack = pe$patternAt(index);
        if (stack == null) return false;
        final String needle = query.toLowerCase(java.util.Locale.ROOT);
        if (pe$labelOf(index).toLowerCase(java.util.Locale.ROOT)
            .contains(needle)) return true;
        if (stack.getDisplayName()
            .toLowerCase(java.util.Locale.ROOT)
            .contains(needle)) return true;
        return String.valueOf(index)
            .equals(needle);
    }

    /** First pattern index at or after {@code from} that matches, or -1. */
    public int pe$find(String query, int from) {
        for (int i = Math.max(0, from); i < pe$patternCount; i++) {
            if (pe$matches(i, query)) return i;
        }
        return -1;
    }
}
