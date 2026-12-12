package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Arrays;
import java.math.BigInteger;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.energy.IEnergySource;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.me.GridAccessException;
import appeng.me.helpers.AENetworkProxy;
import appeng.util.Platform;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.objects.GTDualInputPattern;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.SimpleCheckRecipeResult;
import gregtech.api.util.GTUtility;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;
import gregtech.common.tileentities.machines.MTEHatchOutputME;

import moze_intel.projecte.utils.PELogger;

/**
 * Role 3 of {@link HatchRole}: the block's <b>stocking input assembly (ME)</b> - items <em>and</em> fluids taken from the
 * network on demand, on the same block that plays every other role of the line.
 *
 * <p><b>Which blocks carry the row.</b> Only the red matter hatch (64) and the pan-galactic one (256) - the two tiers
 * {@link MTEHatchProjectEBase#pe$stockingSlots()} answers. Wave 25 removed role 3 from the dark matter hatch, whose scope
 * shrank to an early-game block, so the former 16-slot tier is gone and there is no third number any more.</p>
 *
 * <p><b>The shape of the role.</b> <b>Each side gets that whole number</b>: 64 item slots <em>and</em> 64 fluid slots on the
 * red matter block, 256 and 256 on the pan-galactic one. Items and fluids are two different AE2 channels
 * ({@code IMEMonitor<IAEItemStack>} and {@code IMEMonitor<IAEFluidStack>}), so halving the number would make the documented
 * tier number mean nothing on either side.</p>
 *
 * <p><b>A slot is a declaration, not a container.</b> {@code mInventory[i]} and {@link #pe$fluidMarkers}{@code [i]} hold
 * <em>one sample</em> of a type - "this block may feed that" - and never any material: the item marker is a
 * {@code stackSize == 1} stack, the fluid marker a {@code amount == 1} stack. Nothing is taken out of the network until a
 * recipe has really consumed it, so this block holds no stock, has nothing to give back when the role is switched off or
 * the block is broken, and cannot strand 64 real items per slot in a buffer (see {@link #pe$settlePending()}). The one
 * thing it does carry is the <b>pay-back</b> of a save written by the pre-marker version: material on its way <em>back</em>
 * into the network, never stock and never an input ({@link #pe$refund}).</p>
 *
 * <p><b>Why the settlement sits in an injected window, with the GT line numbers.</b> The pattern is GregTech's own ME
 * stocking bus: {@code MTEHatchInputBusME.getStackInSlot} (:509-548) <em>simulates</em> an extraction of what the network
 * has and hands the recipe check a live stack, {@code startRecipeProcessing} (:563-567) freezes those sizes, and
 * {@code endRecipeProcessing} (:605-643) extracts the difference between the frozen size and what is left. That needs two
 * calls around the check. {@code MTEMultiBlockBase.startRecipeProcessing}/{@code endRecipeProcessing} (:1904-1936) walk
 * {@code mInputBusses} and {@code mInputHatches} only and never {@code mDualInputHatches} - whose only polled hook,
 * {@code justUpdated()} (:700-703), runs <em>before</em> the check - so a dual input hatch has no such pair of its own.
 * {@link moze_intel.projecte.mixins.ae2.PeGtMultiBlockStockingMixin} therefore injects at the head of both methods and
 * calls {@link PEStockingRecipeHook#pe$beginRecipe()} / {@link PEStockingRecipeHook#pe$endRecipe} on the members of
 * {@code mDualInputHatches} that implement that interface - which is this block's host and nothing else in the game.</p>
 *
 * <p><b>The accounting, in three steps.</b></p>
 * <ol>
 * <li>{@link #pe$beginRecipe()} asks the network for up to {@link #pe$itemCapLong()} of every declared item and
 * {@link #pe$fluidCapLong()} of every declared fluid - truncated at the {@code int} width of the stack that is handed out -
 * <em>simulated</em> ({@code Actionable.SIMULATE}: no item moves, no AE
 * power is spent), and keeps the returned stacks. Their sizes are remembered in {@link #pe$savedItems} /
 * {@link #pe$savedFluids}. Offline or out of power, the grid throws and the sizes stay zero - the machine sees no input at
 * all, which is the honest answer.</li>
 * <li>GregTech consumes from exactly those stacks, in place ({@code GTRecipe.consumeInput} :520-541 for items and
 * :490-508 for fluids, both reached from {@code ParallelHelper}). It does not matter which of GT's paths eats them -
 * {@code doCheckRecipe} (:1055-1058), {@code getAllStoredInputs} (:1814-1821) or {@code drain} (:1740-1754) - the
 * bookkeeping is the same object either way.</li>
 * <li>{@link #pe$endRecipe} charges the network the <b>difference</b>: {@code saved - left}. Nothing consumed means a
 * difference of zero and nothing is charged, so a check that failed, a recipe that was rolled back or an interrupted tick
 * costs the network nothing. A short extraction means the network lost the material between the simulation and the
 * settlement; the machine is then stopped the way GT's own stocking bus stops it
 * ({@code MTEHatchInputBusME.endRecipeProcessing} :623-632) instead of producing output nobody paid for.</li>
 * </ol>
 *
 * <p><b>Why this cannot dupe.</b> Every number charged is a number GregTech took off a stack we handed out, and each of
 * those stacks is charged exactly once: the window is closed (sizes zeroed, stacks emptied) as soon as it settles, so a
 * second settlement of the same window is a zero difference, and a stale stack a machine still holds cannot be consumed
 * after the settlement - its size is zero. The opposite error, charging without the machine consuming, cannot happen
 * either: a difference of zero is charged as zero.</p>
 *
 * <p><b>A marker is a ghost, and the four places that make it one.</b> The type in a slot is a template the player or the
 * network put there - {@code stackSize == 1}, no material - so <b>no path may hand that stack to anyone</b>:
 * {@link #canExtractItem} answers {@code false}, {@link #decrStackSize} answers {@code null} (the one choke point every
 * {@code IInventory} extraction goes through), {@link #getStackInSlot} answers a <b>copy</b> (so a caller that keeps the
 * object it read cannot mutate this port's marker, and a drag cannot carry the internal object out), and the page's
 * {@code ContentSlot.canTakeStack} answers {@code false} for this family. Those four are also why the declaration pass below
 * may fill slots from the network's type list: an auto-declared marker is an {@code ItemStack} the network never gave
 * anyone, and with the four gates shut there is no click, no shift-click, no drop key and no automated pull that can turn it
 * into a real item.</p>
 *
 * <p><b>Who declares what.</b> An <b>item</b> slot is declared by the player with a left click that carries a stack: the
 * slot keeps {@code stackSize == 1} of that type and <b>the held stack is not consumed</b> (the click returns before vanilla
 * moves anything, so the sample stays in the player's hand) - the same gesture sciencenotleisure's virtual slots use. A
 * {@code Shift + left click} on a marker <b>clears</b> it; on an empty slot it still rotates that slot's group, and
 * {@code Shift + right click} rotates it in either case, so the group gesture of {@link #pe$cycleSlotCode} survives the
 * reassignment. The <b>fluid</b> half has no player gesture at all: it is filled from the network's fluid type list on the
 * refresh clock ({@link #pe$declare}), the same rule as GT's auto-pull stocking hatch
 * ({@code MTEHatchInputME.refreshFluidList} :193-225).</p>
 *
 * <p><b>Automatic declaration, and why it cannot overwrite the player.</b> Every
 * {@link #pe$refreshTicks()} ticks the free slots of the active group are filled with types out of
 * {@code IMEMonitor#getStorageList()} - types only, never an amount: an item marker is a {@code copyAmount(1, ...)} of what
 * the network says it holds, a fluid marker {@code amount == 1}. Each slot carries a per-channel flag
 * ({@link #NBT_AUTO_ITEMS} / {@link #NBT_AUTO_FLUIDS}, in memory {@link #pe$autoItems} / {@link #pe$autoFluids}) that is
 * {@code true} while the slot has never been touched by the player; a player write (declare or clear) sets it to
 * {@code false} and the pass then never fills that slot again. The flag is persisted, so a slot the player cleared does not
 * refill itself on the next load.</p>
 *
 * <p><b>How much one slot may supply, and why that number is a long in two places and an int in one.</b></p>
 * <ul>
 * <li><b>GregTech sees an int.</b> An {@code ItemStack.stackSize} and a {@code FluidStack.amount} are {@code int}s, so
 * <b>one recipe check can be handed at most 2,147,483,647</b> of a slot's type - the 9.2e18 a {@code long} reaches lives on
 * AE2's storage side ({@code IAEItemStack.getStackSize()} is a {@code long} whose {@code getItemStack()} truncates), never in
 * an input array here. This is a physical limit of GT's input path, not a configuration: nothing in this port can raise it,
 * and nothing pretends to.</li>
 * <li><b>The cap is a {@code long}, in "x int32" units.</b> {@code gt.super_hatch.stockingCapMultiplier} (a block may
 * override it on its own page) multiplies the base cap of {@code stockingItemCap} / {@code stockingFluidCap}, both of which
 * default to {@code 2147483647}: multiplier {@code 1} is the int width, {@code 3} is about {@code 6.4e9}, and
 * {@code 4294967296} reaches {@code 9.22e18} - see {@link GTHatchConfig#stockingCapAmount}.</li>
 * <li><b>The cap bounds one check's exposure, and what one check cannot carry stays in the network.</b> Each window offers
 * {@code min(network availability, cap, 2147483647)}. Below the int width that is exactly the old behaviour of
 * {@code stockingItemCap}; above it the extra digits change nothing about a single stack, because the part the stack could not
 * carry was only ever <em>simulated</em> - it never left the network, so the next check offers it again. That is how a
 * long-running operation draws far more than 2.1e9 out of one slot, and it is why the multiplier is a way to express "no
 * artificial cap" at the 9.2e18 scale (and the unit sciencenotleisure's page calls "x int32") rather than a second wall behind
 * the int one. A cumulative budget was considered and rejected: it would expose nothing at all once spent, so a block with the
 * old default cap of 64 would stall its machine for one check after every two, and a cap reached at the end of a recipe
 * would look like a broken input.</li>
 * <li>The per-slot minimum ({@link #pe$minPerSlot()}) is the other end of the same dial: a declaration the network holds
 * less of than that is not exposed at all, so a page full of nearly-empty declarations costs the machine no check.</li>
 * <li>Exposing more input is not free - GregTech's parallel and power arithmetic sees the whole exposure, so a machine whose
 * EU buffer cannot pay for that many operations lowers its own parallelism, which is GT's behaviour and not a limit of this
 * port.</li>
 * </ul>
 *
 * <p><b>A declaration is sticky.</b> An item marker stays until the player clears it, a fluid marker until the player clears
 * the block; nothing already declared is re-aimed behind the player's back, and the automatic pass only ever fills a slot
 * that is empty <em>and</em> still marked automatic.</p>
 *
 * <p><b>Groups: one slot set, eight of them.</b> Every slot carries a group code ({@link #PE_GROUPS},
 * {@link #NBT_SLOT_CODES}, {@link #pe$slotCode}) and the item and the fluid marker of one index always share it. A window
 * exposes <b>only</b> the group the cursor stands on ({@link #pe$activeCode}), so a machine set up for one recipe sees
 * exactly that recipe's declarations and nothing else: no slot of another group is exposed, measured, charged or counted by
 * {@code isEmpty()}. The cursor is picked by {@link #pe$selectGroup} (a group with no marker is stepped over, so an empty
 * group costs no check), moved by the player's Shift click ({@link #pe$cycleSlotCode}), and rotated after each settlement by
 * {@link #pe$advance}: a check that found a recipe and was charged for something hands over to the next non-empty group, and
 * so does a check that found nothing - a group that does not match the machine must not keep the machine from reaching a
 * group that does. It is one cursor, so the groups share one machine's cycle rather than running in parallel: what the block
 * gains is a different recipe every cycle, not twice the throughput.</p>
 *
 * <p><b>{@code isEmpty()} and {@code shouldBeCached()} keep GT's caches honest.</b> {@code isEmpty()} is GT's gate of the
 * recipe check for this inventory (:1045) and answers for the <em>exposure</em> of the current window, so an offline
 * network is "no input" rather than "input nobody can see". {@code shouldBeCached()} is {@code false}: GT only caches a
 * recipe set for an inventory whose contents a pattern fixes ({@code ProcessingLogic.tryCachePossibleRecipesFromPattern}
 * :145-174), and this inventory changes under the machine's feet (:387-396).</p>
 */
public class MTEHatchStockingInputPort extends MTEHatchInputBus implements HatchPort, IDualInputInventoryWithPattern {

    /**
     * The pair of calls a recipe check owes this port. Implemented by the <b>host block</b>
     * ({@link MTEHatchProjectEBase}), because that is the object GregTech puts into {@code mDualInputHatches}: the
     * controller never sees a port. The injected callback tests for this interface and nothing else, so a block that is not
     * ours - and specifically every {@code IDualInputHatch} of another mod - is untouched by it.
     */
    public interface PEStockingRecipeHook {

        /** Opens the exposure window: simulated availability becomes the live input, sizes are frozen. */
        void pe$beginRecipe();

        /**
         * Closes the window, charges the network for what GregTech consumed, and moves the group cursor on - the rotation
         * rule of {@link #pe$advance}, run after the settlement.
         *
         * @param controller      the machine that ran the check; enough to stop it when the settlement cannot be paid, which
         *                        is the one case where the machine must not keep running (see the class doc)
         * @param recipeSucceeded whether the check that just ran found a recipe, i.e.
         *                        {@code MTEMultiBlockBase#checkRecipeResult.wasSuccessful()} as it stands at the head of
         *                        {@code endRecipeProcessing()} - {@code checkRecipe()} writes that field (:690) before it
         *                        calls {@code endRecipeProcessing()} (:691), so this is the very result of this check and not
         *                        a guess
         * @return {@code null} when nothing was consumed, and a failure result when the charge could not be paid in full
         */
        CheckRecipeResult pe$endRecipe(MTEMultiBlockBase controller, boolean recipeSucceeded);
    }

    /**
     * Pay-back attempts the network may refuse before the rest is dropped, in ticks: long enough for a cell that is still
     * loading or an AE power buffer that has to refill, short enough that a network which will never take the stack does
     * not keep it in limbo forever. Ten seconds at 20 TPS.
     */
    private static final int PE_REFUND_STALLS = 200;
    /** One deferral line per this many attempts, i.e. every ten seconds - a dead network must not flood the log. */
    private static final int PE_REFUND_LOG_EVERY = 200;

    /** Markers of the item half: {@code slot} plus {@code item}, one entry per declared slot. */
    public static final String NBT_MARKERS = "markers";
    /** Markers of the fluid half: {@code slot} plus {@code fluid}. */
    public static final String NBT_FLUID_MARKERS = "fluidMarkers";
    public static final String NBT_SLOT = "slot";
    public static final String NBT_ITEM = "item";
    public static final String NBT_FLUID = "fluid";
    /**
     * The two per-block exposure caps, see {@link #pe$itemCap()}: written <b>only</b> when this block carries an override,
     * i.e. when someone called {@link #pe$setItemCap} / {@link #pe$setFluidCap}. Absent, the config value
     * ({@code gt.super_hatch.stockingItemCap} / {@code stockingFluidCap}) governs.
     */
    public static final String NBT_ITEM_CAP = "itemCap";
    public static final String NBT_FLUID_CAP = "fluidCap";
    /**
     * Marks a tag whose two cap keys are a real override. A tag <b>without</b> it was written by a build whose caps were
     * constants mirrored into every save, so those numbers were never chosen by anyone; reading them as overrides would pin
     * every stocked block to the old 64 / 64,000 and make the config keys look dead. See {@link #pe$readFromNBT}.
     */
    public static final String NBT_CAP_OVERRIDE = "capOverride";
    /** The N the block had when the tag was written; the same guard the manual region writes (see that class). */
    public static final String NBT_SLOT_COUNT = "slotCount";
    /**
     * How many groups the markers of a slot can be split into. A slot carries one code {@code 0..PE_GROUPS - 1}, and a
     * recipe check only ever sees the markers of the group the cursor stands on (see the class doc).
     */
    public static final int PE_GROUPS = 24;

    /** Tier-local group count; item and fluid slots at the same index share a group. */
    public int pe$groupCount() {
        return pe$host instanceof MTEHatchPanGalactic ? 24
            : pe$host instanceof MTEHatchRedMatterUltimate ? 8 : 4;
    }

    public void pe$setAutomatic(boolean enabled) {
        Arrays.fill(pe$autoItems, enabled);
        Arrays.fill(pe$autoFluids, enabled);
        pe$justHadNewItems = true;
        markDirty();
    }

    public boolean pe$automatic() {
        for (boolean enabled : pe$autoItems) if (enabled) return true;
        for (boolean enabled : pe$autoFluids) if (enabled) return true;
        return false;
    }

    public boolean pe$supportsOreFilter() {
        return pe$host instanceof MTEHatchRedMatterUltimate || pe$host instanceof MTEHatchPanGalactic;
    }

    private String pe$oreFilter = "";

    /**
     * The filter, compiled once per setting instead of once per ore name. Rebuilt wherever {@link #pe$oreFilter} is written
     * ({@link #pe$setOreFilter} and the NBT load), so the two can never disagree; the empty filter is
     * {@link PeOreFilter#PE_ACCEPT_ALL} and never reaches a {@code Pattern} at all.
     */
    private PeOreFilter.Compiled pe$orePatterns = PeOreFilter.PE_ACCEPT_ALL;

    public String pe$oreFilter() { return pe$oreFilter; }

    /** Comma separated ore names, with * as a wildcard; an empty filter accepts all items. */
    public void pe$setOreFilter(String filter) {
        if (!pe$supportsOreFilter()) return;
        pe$oreFilter = filter == null ? "" : filter.trim().substring(0, Math.min(128, filter.trim().length()));
        // Compile once here: the old code rebuilt and recompiled the expression for every (ore id, entry) pair of every
        // match, and this method then walks every slot, which is the most expensive of its callers.
        pe$orePatterns = PeOreFilter.pe$compile(pe$oreFilter);
        for (int i = 0; i < pe$slotCount; i++) {
            if (pe$autoItems[i] && mInventory[i] != null && !pe$matchesOre(mInventory[i])) mInventory[i] = null;
        }
        pe$justHadNewItems = true;
        markDirty();
    }

    /**
     * Whether this item passes the filter, through the one compiled rule ({@link PeOreFilter}): the item's ore names are
     * probed against patterns that were compiled when the filter was set, not rebuilt per name.
     */
    private boolean pe$matchesOre(ItemStack item) {
        if (!pe$supportsOreFilter() || pe$orePatterns.pe$acceptsAll()) return true;
        final int[] ids = OreDictionary.getOreIDs(item);
        for (int id : ids) {
            if (PeOreFilter.pe$matches(pe$orePatterns, OreDictionary.getOreName(id))) return true;
        }
        return false;
    }

    private long pe$tierLimit() {
        return pe$host instanceof MTEHatchPanGalactic ? Long.MAX_VALUE
            : pe$host instanceof MTEHatchRedMatterUltimate ? Integer.MAX_VALUE : 1L << 24;
    }
    /** The group of every slot: {@code PE_GROUPS} values, one per slot, absent in a tag written before grouping. */
    public static final String NBT_SLOT_CODES = "slotCodes";
    /** The group the exposure window opens on, i.e. the cursor {@link #pe$advance} moves. */
    public static final String NBT_ACTIVE_CODE = "activeCode";
    /**
     * Rotations per debug line. A rotation happens once per recipe check, so logging every one of them would write a line
     * per check on a machine that never matches; the first rotation is always printed and every
     * {@value}th one after that.
     */
    private static final int PE_ADVANCE_LOG_EVERY = 200;
    /**
     * The pre-marker format of this role, which buffered real material: the same two lists, only under the names the
     * buffering implementation wrote. {@link #pe$readFromNBT} reads each entry twice over - its <b>type</b> becomes the
     * declaration of that slot (what a slot means from now on) and its <b>count</b> becomes the pay-back of
     * {@link #pe$refund}: that version filled the buffer by extracting these very stacks out of this very network, so
     * writing them back is an extraction's inverse and not a copy.
     */
    private static final String NBT_BUFFER_ITEMS = "slots";
    private static final String NBT_BUFFER_FLUIDS = "fluidSlots";
    /**
     * The pay-back of {@link #NBT_BUFFER_ITEMS} / {@link #NBT_BUFFER_FLUIDS} that has not reached the network yet
     * ({@link #pe$refundItems} / {@link #pe$refundFluids}). Persisted, because a chunk unload taken while the network is
     * offline must not turn the returned material into a loss.
     */
    public static final String NBT_REFUND_ITEMS = "refundItems";
    public static final String NBT_REFUND_FLUIDS = "refundFluids";
    /**
     * Which slots the automatic declaration pass may still fill, one byte per slot and one key per channel ({@code 1} =
     * automatic, {@code 0} = the player has touched it). Both arrays are indexed like the markers, so a slot's flag says
     * that <em>this half</em> of it is untouched - a player who declares an item in slot 3 does not thereby freeze the fluid
     * the pass put in slot 3, and the other way round.
     */
    public static final String NBT_AUTO_ITEMS = "autoItems";
    public static final String NBT_AUTO_FLUIDS = "autoFluids";
    /**
     * The block's own "x int32" multiplier of both caps (see {@link GTHatchConfig#stockingCapAmount}) and its two page
     * settings. Written only when the block carries an override - {@code gt.super_hatch.stockingCapMultiplier} /
     * {@code stockingRefreshTicks} / {@code stockingMinPerSlot} govern otherwise, so editing the file still reaches every
     * block that never touched its own page.
     */
    public static final String NBT_CAP_MULTIPLIER = "capMultiplier";
    public static final String NBT_REFRESH_TICKS = "refreshTicks";
    public static final String NBT_MIN_PER_SLOT = "minPerSlot";

    /** The block this port belongs to: its switch, its slot count, and its AE2 node. */
    private final MTEHatchProjectEBase pe$host;
    private final int pe$slotCount;
    /** The fluid half of the declarations; the item half is {@code mInventory}, so both sides use the same slot indices. */
    private final FluidStack[] pe$fluidMarkers;
    /** The stacks handed to the recipe check, indexed like the markers; {@code null} where nothing is exposed. */
    private final ItemStack[] pe$exposedItems;
    private final FluidStack[] pe$exposedFluids;
    /** The size each exposed stack had when the window opened, i.e. the number the settlement is measured against. */
    private final int[] pe$savedItems;
    private final int[] pe$savedFluids;
    /** What the last window exposed, kept for the stocking page after the window closed (see {@link #pe$fluidSnapshot}). */
    private final int[] pe$availableFluids;
    /**
     * The open window's network availability per slot in the wide type, captured by the exposure pass - the item half is
     * new, the fluid half is the long twin of {@link #pe$availableFluids} (whose {@code int} is the page's number).
     *
     * <p>This is what {@link #pe$bigSource} answers from. It exists because the exposure pass <b>already</b> asked the grid
     * for that slot; asking again inside the allocation was the same question a second time, and it made one recipe check
     * cost one grid walk per input on top of the one walk per declaration the window itself needs. Cleared with the window;
     * {@code 0} where the slot exposed nothing or is not part of this window's group.</p>
     */
    private final long[] pe$availableItems;
    private final long[] pe$availableFluidsWide;
    private final long[] pe$lastItems;
    private final long[] pe$lastFluids;
    /**
     * The group of every slot, indexed exactly like the two marker arrays - an item marker and a fluid marker of the same
     * index always share one group, because the page addresses them by that same index.
     */
    private final int[] pe$slotCodes;
    /** The group the window opens on, {@code 0..PE_GROUPS - 1}; persisted, see {@link #NBT_ACTIVE_CODE}. */
    private int pe$activeCode;
    /** Whether the settlement of the window just closed charged the network anything - the rotation's "consumed" test. */
    private boolean pe$windowCharged;
    /** Rotations so far, the throttle of {@link #PE_ADVANCE_LOG_EVERY}. */
    private long pe$advanceCalls;
    /** Whether a window is open, i.e. whether {@link #pe$savedItems} / {@link #pe$savedFluids} hold anything to settle. */
    private boolean pe$window;
    /**
     * Per-block override of the two caps, {@code 0} when this block has none and the config value governs. Not the live
     * cap: read it through {@link #pe$itemCap()} / {@link #pe$fluidCap()}, which fill in the config value.
     */
    private int pe$itemOverride;
    private int pe$fluidOverride;
    /** Set by a declaration pass, polled and cleared by {@link #pe$justUpdated()} (GT :700-703). */
    private boolean pe$justHadNewItems;
    /**
     * The material a pre-marker save buffered, on its way back into the network: filled by {@link #pe$readFromNBT},
     * drained by {@link #pe$refund}, {@code null} once nothing is left. Not stock - every entry is already the network's,
     * it has simply not arrived yet - and never exposed as input, which is why paying it back cannot duplicate anything.
     */
    private List<ItemStack> pe$refundItems;
    private List<FluidStack> pe$refundFluids;

    /** Pending refunds are locally held. Declarations and recipe-window views represent network stock. */
    void pe$collectRefunds(PeBatchOutputs contents, boolean items) {
        if (items && pe$refundItems != null) {
            for (ItemStack stack : pe$refundItems) contents.add(stack, BigInteger.valueOf(stack.stackSize));
        } else if (!items && pe$refundFluids != null) {
            for (FluidStack stack : pe$refundFluids) contents.add(stack, BigInteger.valueOf(stack.amount));
        }
    }
    /** Attempts on which the network was reachable but took nothing back, see {@link #PE_REFUND_STALLS}. */
    private int pe$refundStalls;
    /** Attempts that could not reach the network at all, for the log throttle of {@link #pe$refundDeferred}. */
    private int pe$refundWaits;
    /**
     * Which half of which slot the automatic declaration may still fill; {@code true} until the player touches that half
     * (see {@link #NBT_AUTO_ITEMS}). Not the same question as "is it empty": a slot the player deliberately cleared is empty
     * and stays empty.
     */
    private final boolean[] pe$autoItems;
    private final boolean[] pe$autoFluids;
    /** The block's own "x int32" multiplier, {@code 0} while the config value governs (see {@link #NBT_CAP_MULTIPLIER}). */
    private long pe$capMultiplier;
    /** The block's own declaration interval in ticks, {@code 0} while the config value governs. */
    private int pe$refreshTicks;
    /** The block's own per-slot minimum, {@code -1} while the config value governs (0 is a legal value, hence the sentinel). */
    private int pe$minPerSlot = -1;

    public MTEHatchStockingInputPort(MTEHatchProjectEBase host, int slotCount, int aTier, String[] aDescription) {
        // MTEHatchInputBus.java:85-87 again: the item half of the declarations is this inventory, one slot per type.
        super("pe.stocking_input." + slotCount, aTier, slotCount, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$slotCount = slotCount;
        this.pe$fluidMarkers = new FluidStack[slotCount];
        this.pe$exposedItems = new ItemStack[slotCount];
        this.pe$exposedFluids = new FluidStack[slotCount];
        this.pe$savedItems = new int[slotCount];
        this.pe$savedFluids = new int[slotCount];
        this.pe$availableFluids = new int[slotCount];
        this.pe$availableItems = new long[slotCount];
        this.pe$availableFluidsWide = new long[slotCount];
        this.pe$lastItems = new long[slotCount];
        this.pe$lastFluids = new long[slotCount];
        // Every slot starts in group 0, which is also what a save written before grouping means.
        this.pe$slotCodes = new int[slotCount];
        // Every slot starts automatic: the player has touched nothing yet, so the declaration pass may fill any empty slot.
        this.pe$autoItems = new boolean[slotCount];
        this.pe$autoFluids = new boolean[slotCount];
        Arrays.fill(this.pe$autoItems, false);
        Arrays.fill(this.pe$autoFluids, false);
        // See the manual port: sorting would compact the declarations out of the absolute regions below.
        this.disableSort = true;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.DUAL_INPUT_ME;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.DUAL_INPUT_ME);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchStockingInputPort(pe$host, pe$slotCount, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the two regions

    /** First absolute item slot of the declarations; always 0, spelled out like the manual port's. */
    public int pe$regionStart() {
        return 0;
    }

    /** Size of the item region; the fluid region has the same indices and the same size. */
    public int pe$regionSize() {
        return pe$slotCount;
    }

    public final int pe$slotCount() {
        return pe$slotCount;
    }

    /** No circuit slot inside the region; see {@link MTEHatchManualInputPort#getCircuitSlot()} for the reason. */
    @Override
    public int getCircuitSlot() {
        return pe$slotCount;
    }

    @Override
    public boolean isValidSlot(int aIndex) {
        return aIndex >= 0 && aIndex < pe$slotCount;
    }

    /**
     * One item per slot: a slot is a declaration, and a player placing a stack must not leave 63 items parked in the block.
     * This is the limit vanilla's placement and merge paths honour ({@code Container.slotClick} consults
     * {@code Slot.getSlotStackLimit()}, which reads exactly this method), so the page can only ever install a single
     * marker - see also {@code ContentSlot.putStack}, which hands a whole stack's remainder back instead of dropping it.
     */
    @Override
    public int getInventoryStackLimit() {
        return 1;
    }

    /**
     * Every write into the region is reduced to a marker. The page's declaration path already installs a single type, so the
     * copy here only fires for a writer that ignores the limit; it is a guard, not the normal path.
     *
     * <p>A write is also the one event that says "this slot is no longer the automatic pass's": the flag is cleared here
     * rather than at the call sites, because every route into the region - the page, a hand-written setter, a client sync -
     * arrives at this method, while the pass itself writes {@code mInventory} directly (see {@link #pe$declareItems}) and
     * therefore keeps the flag it just set.</p>
     */
    @Override
    public void setInventorySlotContents(int aIndex, ItemStack aStack) {
        if (aStack != null && aStack.stackSize > 1 && isValidSlot(aIndex)) {
            aStack = GTUtility.copyAmount(1, aStack);
        }
        if (isValidSlot(aIndex)) pe$autoItems[aIndex] = false;
        super.setInventorySlotContents(aIndex, aStack);
        if (aStack != null) pe$justHadNewItems = true;
        markDirty();
    }

    // ---------------------------------------------------------------- the ghost markers

    /**
     * <b>Ghost gate 1 of 4.</b> Nothing may be pulled out of this port: a marker is a type, not material, so any
     * {@code IInventory} extraction - a hopper, a pipe, a machine's {@code decrStackSize} loop - must be refused here as well
     * as in {@link #decrStackSize}, because some callers ask this method first and never reach the other one.
     */
    @Override
    public boolean canExtractItem(int aIndex, ItemStack aItemStack, int aSide) {
        return false;
    }

    /**
     * <b>Ghost gate 2 of 4.</b> {@code null} for every index: the single choke point every {@code IInventory} extraction goes
     * through ({@code Slot.decrStackSize} included), and the reason a marker can never become an item in someone's hands. The
     * recipe path does not need it - GregTech is fed by {@link #getItemInputs()} and charged through the settlement - so
     * answering {@code null} costs the machine nothing.
     */
    @Override
    public ItemStack decrStackSize(int aIndex, int aAmount) {
        return null;
    }

    /**
     * <b>Ghost gate 3 of 4.</b> The marker itself, so {@code getStackInSlot} never hands out the live object: a caller that
     * kept what it read could otherwise lower its size and leave the port without a declaration, and the page's drag handling
     * would carry this very {@code ItemStack} to the cursor. A copy has the same type and the same one-item size, which is
     * everything any reader is entitled to.
     */
    @Override
    public ItemStack getStackInSlot(int aIndex) {
        if (!isValidSlot(aIndex)) return null;
        final ItemStack marker = mInventory[aIndex];
        return marker == null ? null : marker.copy();
    }

    /**
     * The player's declaration of one item slot - the ghost's only writing gesture
     * ({@code PEGTHatchPatternContainer#pe$stockingClick}). Only the <b>type</b> is kept: the marker is
     * {@code stackSize == 1} and the caller hands the sample back, so declaring costs the player nothing.
     *
     * <p>Writes {@code false} into the slot's automatic flag: whatever the pass had put there, the player has now decided,
     * and the pass must not touch that half of that slot again until the block is newly placed.</p>
     *
     * @return whether the slot now declares {@code sample}'s type
     */
    public boolean pe$declareItem(int aSlot, ItemStack sample) {
        if (!isValidSlot(aSlot) || sample == null || sample.getItem() == null) return false;
        final ItemStack marker = GTUtility.copyAmount(1, sample);
        if (marker == null) return false;
        mInventory[aSlot] = marker;
        pe$autoItems[aSlot] = false;
        pe$justHadNewItems = true;
        markDirty();
        return true;
    }

    /**
     * Clears one item slot's declaration - {@code Shift + left click} on a marker. The slot stays empty <b>and stays empty</b>:
     * the automatic flag is cleared with it, or the next declaration pass would undo the click within a second.
     *
     * @return whether there was a marker to clear
     */
    public boolean pe$clearItemMarker(int aSlot) {
        if (!isValidSlot(aSlot)) return false;
        if (mInventory[aSlot] == null) return false;
        mInventory[aSlot] = null;
        pe$autoItems[aSlot] = false;
        pe$justHadNewItems = true;
        markDirty();
        return true;
    }

    /** Whether the item half of {@code slot} may still be filled by the automatic pass, i.e. the player never touched it. */
    public boolean pe$autoItem(int aSlot) {
        return isValidSlot(aSlot) && pe$autoItems[aSlot];
    }

    /** This role offers fluids as well as items (GT asks at :1252-1254 and reads them at :1056 and :1742-1753). */
    public boolean pe$supportsFluids() {
        return true;
    }

    /** A fluid declaration never stores or consumes the sample container. */
    public void pe$declareFluid(int slot, FluidStack sample) {
        if (slot < 0 || slot >= pe$slotCount) return;
        pe$fluidMarkers[slot] = sample == null ? null : GTUtility.copyAmount(1, sample);
        pe$autoFluids[slot] = false;
        pe$justHadNewItems = true;
        markDirty();
    }

    public long pe$lastConsumed(int slot, boolean fluid) {
        return slot < 0 || slot >= pe$slotCount ? 0L : (fluid ? pe$lastFluids[slot] : pe$lastItems[slot]);
    }

    public FluidStack pe$fluidMarker(int slot) {
        return slot < 0 || slot >= pe$slotCount || pe$fluidMarkers[slot] == null
            ? null : pe$fluidMarkers[slot].copy();
    }

    /** Read-only preview. It does not open a recipe window or move its group cursor. */
    public long pe$previewAmount(int slot, boolean fluid) {
        if (slot < 0 || slot >= pe$slotCount || !functional()) return 0L;
        final AENetworkProxy proxy = pe$host.getProxy();
        final BaseActionSource source = pe$host.pe$actionSource();
        // 组网：页面上的数字要和窗口给出的数字同源，所以预览也先算池、再算主网；不是锚点时主网那一半为 0。
        final boolean nyar = pe$host.pe$nyarActive();
        final boolean net = proxy != null && proxy.isActive() && source != null && pe$host.pe$nyarMayUseMainNet();
        if (proxy == null || (!net && !nyar)) return 0L;
        try {
            if (fluid) {
                final FluidStack marker = pe$fluidMarkers[slot];
                if (marker == null) return 0L;
                final long limit = pe$fluidCapLong();
                long amount = nyar ? pe$host.pe$nyarTakeFluid(marker, limit, true) : 0L;
                if (net && amount < limit) {
                    final IAEFluidStack request = AEApi.instance()
                        .storage()
                        .createFluidStack(marker);
                    request.setStackSize(limit - amount);
                    final IAEFluidStack found = proxy.getStorage()
                        .getFluidInventory()
                        .extractItems(request, Actionable.SIMULATE, source);
                    if (found != null) amount += Math.min(limit - amount, found.getStackSize());
                }
                return amount < pe$minPerSlot() ? 0L : amount;
            }
            final ItemStack marker = mInventory[slot];
            if (marker == null || !pe$matchesOre(marker)) return 0L;
            final long limit = pe$itemCapLong();
            long amount = nyar ? pe$host.pe$nyarTakeItem(marker, limit, true) : 0L;
            if (net && amount < limit) {
                final IAEItemStack request = AEApi.instance()
                    .storage()
                    .createItemStack(marker);
                request.setStackSize(limit - amount);
                final IAEItemStack found = proxy.getStorage()
                    .getItemInventory()
                    .extractItems(request, Actionable.SIMULATE, source);
                if (found != null) amount += Math.min(limit - amount, found.getStackSize());
            }
            return amount < pe$minPerSlot() ? 0L : amount;
        } catch (GridAccessException ignored) {
            return 0L;
        }
    }

    // ---------------------------------------------------------------- the groups

    /** The group the window opens on right now, {@code 0..PE_GROUPS - 1}. */
    public int pe$activeCode() {
        return pe$activeCode;
    }

    /** The group of one slot, item and fluid half alike; {@code 0} for an index this block does not have. */
    public int pe$slotCode(int slot) {
        return slot >= 0 && slot < pe$slotCount ? pe$slotCodes[slot] : 0;
    }

    /**
     * The player's Shift click on a marker slot: that slot's group goes one step up, {@code 7} wrapping to {@code 0}.
     *
     * <p>A slot belongs to its group whatever it holds, so an empty slot can be assigned before the first marker is put
     * in it. The machine is told to look again ({@link #pe$justHadNewItems}): whether that slot is visible to it may have
     * just changed.</p>
     *
     * @return the new code, {@code 0} for an index this block does not have
     */
    public int pe$cycleSlotCode(int slot) {
        if (slot < 0 || slot >= pe$slotCount) return 0;
        pe$slotCodes[slot] = (pe$slotCodes[slot] + 1) % pe$groupCount();
        pe$justHadNewItems = true;
        markDirty();
        return pe$slotCodes[slot];
    }

    /** A code from a click, a packet or an old save is always {@code 0..PE_GROUPS - 1}, whatever it was. */
    private int pe$clampCode(int code) {
        if (code < 0) return 0;
        return Math.min(code, pe$groupCount() - 1);
    }

    /** Whether group {@code code} declares anything at all, either half. */
    private boolean pe$groupHasMarkers(int code) {
        for (int i = 0; i < pe$slotCount; i++) {
            if (pe$slotCodes[i] != code) continue;
            final ItemStack stack = mInventory[i];
            if (stack != null && stack.stackSize > 0) return true;
            final FluidStack fluid = pe$fluidMarkers[i];
            if (fluid != null && fluid.amount > 0) return true;
        }
        return false;
    }

    /** Whether the block declares anything at all, in any group; a block that declares nothing must not rotate. */
    private boolean pe$hasAnyMarkers() {
        for (int i = 0; i < pe$slotCount; i++) {
            final ItemStack stack = mInventory[i];
            if (stack != null && stack.stackSize > 0) return true;
            final FluidStack fluid = pe$fluidMarkers[i];
            if (fluid != null && fluid.amount > 0) return true;
        }
        return false;
    }

    /**
     * Picks the group the window is about to open on: the cursor itself while it holds any marker, else the next group
     * that does.
     *
     * <p>Skipping the empty ones here is the point of the whole cursor: a machine with three declared groups and a cursor
     * parked on a fourth would otherwise spend a recipe check - and, with a pattern bus on the same line, a whole failed
     * cycle - learning that the group it was pointed at has nothing to offer. A block with no marker in any group stays
     * where it is: there is nowhere better to be, and staying keeps the save honest.</p>
     */
    private void pe$selectGroup() {
        if (pe$groupHasMarkers(pe$activeCode)) return;
        for (int step = 1; step <= pe$groupCount(); step++) {
            final int next = (pe$activeCode + step) % pe$groupCount();
            if (!pe$groupHasMarkers(next)) continue;
            pe$moveCursor(next, "no marker in the active group");
            return;
        }
    }

    /**
     * The rotation, run by {@link #pe$endRecipe} once the window has been settled - what the check really cost is the fact
     * it reads, so it cannot run before the settlement.
     *
     * <p>The rule, and why the second half of it is not optional: a check that found a recipe <em>and</em> was charged for
     * something means this group did its job, so the next one gets its turn; a check that found nothing means this group
     * does not match the machine, and staying on it would block every other group for as long as the machine keeps asking -
     * the "starvation" failure this whole mechanism exists to avoid. Nothing is rotated when the role is off, when no window
     * was opened (an offline network, an interrupted check) or when no slot declares anything at all: those are not answers
     * about a group.</p>
     *
     * @param why the reason, only ever used by the debug line
     */
    private void pe$advance(String why) {
        if (!functional()) return;
        if (!pe$hasAnyMarkers()) return;
        for (int step = 1; step <= pe$groupCount(); step++) {
            final int next = (pe$activeCode + step) % pe$groupCount();
            if (!pe$groupHasMarkers(next)) continue;
            pe$moveCursor(next, why);
            return;
        }
    }

    /**
     * Moves the cursor and writes it down. A move to the group it is already on is not a move: a block whose only declared
     * group is the active one rotates onto itself every check, and that must cost neither a chunk save nor a log line.
     */
    private void pe$moveCursor(int code, String why) {
        final int from = pe$activeCode;
        final int next = pe$clampCode(code);
        if (next == from) return;
        pe$activeCode = next;
        pe$justHadNewItems = true;
        markDirty();
        if (!GTHatchConfig.debug()) return;
        if (++pe$advanceCalls != 1 && pe$advanceCalls % PE_ADVANCE_LOG_EVERY != 0) return;
        PELogger.logInfo(
            "[PEStocking] group " + from + " -> " + next + " (" + why + ", move #" + pe$advanceCalls + ")");
    }

    // ---------------------------------------------------------------- the caps

    /**
     * How much of one declared item a single check may expose, and therefore the most one recipe tick can consume.
     *
     * <p>Two sources, in this order: the block's own override ({@link #NBT_ITEM_CAP}, set through {@link #pe$setItemCap}, so
     * one block can differ from the file), else {@code gt.super_hatch.stockingItemCap} - {@code Integer.MAX_VALUE} by default,
     * i.e. no artificial cap, and never above {@link GTHatchConfig#MAX_STOCKING_CAP}, the width of an {@code int} stack (see the
     * class doc). This is the <b>base</b> cap; the live one is {@link #pe$itemCapLong()}, which multiplies it.</p>
     */
    public int pe$itemCap() {
        return (int) Math.min(pe$tierLimit(), pe$itemOverride > 0 ? pe$itemOverride : GTHatchConfig.stockingItemCap());
    }

    /**
     * The live cap of one item slot, in items: {@code base cap * multiplier}, clamped to {@code 1..Long.MAX_VALUE} by
     * {@link GTHatchConfig#stockingCapAmount}.
     *
     * <p>This is the number the exposure compares the network against. It is <b>not</b> what one recipe check receives: that
     * is {@code min(this, availability, Integer.MAX_VALUE)}, because an {@code ItemStack.stackSize} is an {@code int} (see the
     * class doc - what does not fit stays in the network and is offered again next check).</p>
     */
    public long pe$itemCapLong() {
        return Math.min(pe$tierLimit(), GTHatchConfig.stockingCapAmount(pe$itemCap(), pe$capMultiplier()));
    }

    /** The fluid counterpart of {@link #pe$itemCapLong()}, in mB. */
    public long pe$fluidCapLong() {
        return Math.min(pe$tierLimit(), GTHatchConfig.stockingCapAmount(pe$fluidCap(), pe$capMultiplier()));
    }

    /**
     * The block's "x int32" multiplier: its own value when the page set one, else {@code gt.super_hatch.stockingCapMultiplier}.
     * One recipe check still sees an {@code int}; this number is the <b>cumulative</b> supply budget of one drain (see the
     * class doc).
     */
    public long pe$capMultiplier() {
        return pe$host instanceof MTEHatchPanGalactic
            ? (pe$capMultiplier > 0L ? pe$capMultiplier : GTHatchConfig.stockingCapMultiplier()) : 1L;
    }

    /** Bounds the multiplier rather than trusting a caller: the range lives in {@link GTHatchConfig#clampStockingMultiplier}. */
    public void pe$setCapMultiplier(long aMultiplier) {
        pe$capMultiplier = GTHatchConfig.clampStockingMultiplier(aMultiplier);
        markDirty();
    }

    /** Ticks between two automatic declaration passes: the block's own, else {@code gt.super_hatch.stockingRefreshTicks}. */
    public int pe$refreshTicks() {
        return pe$refreshTicks > 0 ? pe$refreshTicks : GTHatchConfig.stockingRefreshTicks();
    }

    /** Bounds the interval into {@link GTHatchConfig#MIN_STOCKING_REFRESH}..{@link GTHatchConfig#MAX_STOCKING_REFRESH}. */
    public void pe$setRefreshTicks(int aTicks) {
        pe$refreshTicks = GTHatchConfig.clampStockingRefresh(aTicks);
        markDirty();
    }

    /** Least of a type a slot exposes; the block's own value, else {@code gt.super_hatch.stockingMinPerSlot}. */
    public int pe$minPerSlot() {
        return pe$minPerSlot >= 0 ? pe$minPerSlot : GTHatchConfig.stockingMinPerSlot();
    }

    /** Bounds the minimum into {@link GTHatchConfig#MIN_STOCKING_MIN_PER_SLOT}..{@link GTHatchConfig#MAX_STOCKING_MIN_PER_SLOT}. */
    public void pe$setMinPerSlot(int aAmount) {
        pe$minPerSlot = GTHatchConfig.clampStockingMin(aAmount);
        markDirty();
    }

    /**
     * Bounds the <b>base</b> cap rather than trusting a caller: 1..{@code Integer.MAX_VALUE}, the width of
     * {@code ItemStack.stackSize}. The multiplier is applied afterwards, in {@code long} arithmetic
     * ({@link GTHatchConfig#stockingCapAmount}), so no value that fits here can overflow on the way to the live cap.
     */
    public void pe$setItemCap(int aCap) {
        pe$itemOverride = GTHatchConfig.clampStockingCap(aCap);
        markDirty();
    }

    /** The fluid counterpart of {@link #pe$itemCap()}, overridden in NBT as {@link #NBT_FLUID_CAP}. */
    public int pe$fluidCap() {
        return (int) Math.min(pe$tierLimit(), pe$fluidOverride > 0 ? pe$fluidOverride : GTHatchConfig.stockingFluidCap());
    }

    /** Bounds the override rather than trusting a caller: 1..{@code Integer.MAX_VALUE}, as {@link #pe$setItemCap}. */
    public void pe$setFluidCap(int aCap) {
        pe$fluidOverride = GTHatchConfig.clampStockingCap(aCap);
        markDirty();
    }

    // ---------------------------------------------------------------- IDualInputInventoryWithPattern

    /** {@code false}, and that is a correctness requirement here - see the class doc. */
    @Override
    public boolean shouldBeCached() {
        return false;
    }

    /** Never read while {@link #shouldBeCached()} is {@code false}; the interface still requires an answer. */
    @Override
    public GTDualInputPattern getPatternInputs() {
        return new GTDualInputPattern(getItemInputs(), getFluidInputs());
    }

    /**
     * GT's gate of the recipe check for this inventory ({@code doCheckRecipe} :1045): the exposure of the current window,
     * both channels. A block whose declarations the network cannot fill answers {@code true}, so GT skips it instead of
     * running a recipe against input nobody can see.
     */
    @Override
    public boolean isEmpty() {
        for (int i = 0; i < pe$slotCount; i++) {
            final ItemStack stack = pe$exposedItems[i];
            if (stack != null && stack.stackSize > 0) return false;
            final FluidStack fluid = pe$exposedFluids[i];
            if (fluid != null && fluid.amount > 0) return false;
        }
        return true;
    }

    /** Whether the fluid half exposes anything right now; {@code drain} reads the fluids of the first non-empty inventory. */
    public boolean pe$fluidEmpty() {
        for (int i = 0; i < pe$slotCount; i++) {
            final FluidStack fluid = pe$exposedFluids[i];
            if (fluid != null && fluid.amount > 0) return false;
        }
        return true;
    }

    /**
     * The live item stacks of the current window, declarations the network could not fill skipped. These are the objects
     * GregTech lowers in place, and the settlement measures them, so they are handed out as they are - never a copy.
     *
     * <p>A controller that does not call {@code super.startRecipeProcessing()} never reaches the injected window, so the
     * first read opens one itself; the next tick or the next check settles it (see {@link #pe$settle}).</p>
     */
    @Override
    public ItemStack[] getItemInputs() {
        if (!functional()) return new ItemStack[0];
        if (!pe$window) pe$beginRecipe();
        int filled = 0;
        for (int i = 0; i < pe$slotCount; i++) {
            if (pe$exposedItems[i] != null) filled++;
        }
        final ItemStack[] all = new ItemStack[filled];
        int at = 0;
        for (int i = 0; i < pe$slotCount; i++) {
            final ItemStack stack = pe$exposedItems[i];
            if (stack != null) all[at++] = stack;
        }
        return all;
    }

    /**
     * <b>The frozen item exposure of the open window, as one wide number - read only.</b>
     *
     * <p>A pure accessor: it writes no field, performs no network operation and does <em>not</em> open a window. If no
     * window is open it answers {@link BigInteger#ZERO}, because "nothing is exposed right now" is the truthful answer and
     * opening one from a getter would start network work from a call site that only meant to look.</p>
     *
     * <p><b>Why this exists and why it is not a ledger.</b> The numbers behind the exposure are
     * {@code pe$exposedItems}/{@code pe$exposedFluids}, the very stacks GregTech lowers in place and
     * {@link #pe$endRecipe} measures as {@code saved - left}. This method only <em>reads</em> them, in the wide type, so a
     * report can print them. It deliberately has no counterpart that debits: the debit stays GregTech's own
     * {@code inputConsumer} call and the settlement stays this port's {@code saved - left}. A second debit path here would
     * be a second set of books over one window and would break the identity "debit = P x per-input, exactly once".</p>
     */
    public BigInteger pe$exposedItemsBigger() {
        return pe$exposedBigger(true);
    }

    /** The fluid half of {@link #pe$exposedItemsBigger()}; same rules, same read-only contract. */
    public BigInteger pe$exposedFluidsBigger() {
        return pe$exposedBigger(false);
    }

    private BigInteger pe$exposedBigger(boolean items) {
        if (!pe$window) return BigInteger.ZERO;
        BigInteger total = BigInteger.ZERO;
        for (int i = 0; i < pe$slotCount; i++) {
            if (items) {
                if (pe$exposedItems[i] != null) total = total.add(BigInteger.valueOf(pe$exposedItems[i].stackSize));
            } else if (pe$exposedFluids[i] != null) {
                total = total.add(BigInteger.valueOf(pe$exposedFluids[i].amount));
            }
        }
        return total;
    }

    /** The live fluid stacks of the current window; the same rule as {@link #getItemInputs()}. */
    @Override
    public FluidStack[] getFluidInputs() {
        if (!functional()) return new FluidStack[0];
        if (!pe$window) pe$beginRecipe();
        int filled = 0;
        for (int i = 0; i < pe$slotCount; i++) {
            if (pe$exposedFluids[i] != null) filled++;
        }
        final FluidStack[] all = new FluidStack[filled];
        int at = 0;
        for (int i = 0; i < pe$slotCount; i++) {
            final FluidStack fluid = pe$exposedFluids[i];
            if (fluid != null) all[at++] = fluid;
        }
        return all;
    }

    /**
     * The declared fluids and how much of each the last window exposed - the read-only view the stocking page prints, one
     * row per <b>declaration</b> and never a buffer. A declaration the network had nothing of prints {@code 0 mB} rather
     * than disappearing, which is exactly the difference between "declared" and "available" the page has to show.
     *
     * <p>Deliberately passive: nothing is refreshed, extracted or settled here, so a screen that reads the list can never
     * move material. Switched off, the role answers an empty list - the gate {@link #getItemInputs()} already carries.</p>
     */
    public List<FluidStack> pe$fluidSnapshot() {
        if (!functional()) return new ArrayList<>(0);
        final List<FluidStack> out = new ArrayList<>(pe$slotCount);
        for (int i = 0; i < pe$slotCount; i++) {
            // Only the group the machine is looking at: the page lists what this block offers right now, and another group
            // is not offered - printing its declarations here would claim input the machine cannot see.
            if (pe$slotCodes[i] != pe$activeCode) continue;
            final FluidStack marker = pe$fluidMarkers[i];
            if (marker == null || marker.amount <= 0) continue;
            boolean duplicate = false;
            for (int prior = 0; prior < i; prior++) {
                if (pe$exposedFluids[prior] != null && pe$exposedFluids[prior].isFluidEqual(marker)) {
                    duplicate = true;
                    break;
                }
            }
            if (duplicate) continue;
            final FluidStack row = marker.copy();
            if (row == null) continue;
            row.amount = Math.max(0, pe$availableFluids[i]);
            out.add(row);
        }
        return out;
    }

    /** Polled once per tick by the host and cleared here: a new declaration has to trigger a recipe check (GT :700-703). */
    public boolean pe$justUpdated() {
        final boolean had = pe$justHadNewItems;
        pe$justHadNewItems = false;
        return had;
    }

    // ---------------------------------------------------------------- tick, called by the host

    /**
     * The host's tick. A port is not the base tile's MTE, so GregTech never ticks it, and this role needs a clock twice
     * over: the free slots are declared from the network on the refresh interval, and a window that never got its end call
     * (an interrupted check) is settled here instead of waiting for the next one.
     */
    public void pe$tick(long aTick) {
        // The migration's pay-back comes first and before the role switch: material on its way back into the network is
        // not role state, and a switched-off role must not hold it hostage. One attempt per tick is exactly this call.
        pe$refund();
        if (!functional()) {
            // Switched off there is nothing to give back; a window still open is settled so that material GregTech really
            // consumed before the switch was thrown is still paid for.
            if (pe$window) pe$settle(null);
            return;
        }
        if (pe$window) pe$settle(null);
        // The interval is the block's (its own page setting, else gt.super_hatch.stockingRefreshTicks): a page that wants a
        // slower declaration pass than the old constant costs one long read per tick.
        if (aTick % pe$refreshTicks() == 0) pe$declare();
    }

    // ---------------------------------------------------------------- the window: expose, then charge the difference

    /**
     * Opens the window: the declarations <b>of the active group</b> are filled with what the network can give, capped,
     * simulated - and frozen. A window that is still open is settled first, so no exposure can ever be forgotten (the
     * difference it charges is by construction only what GregTech really took). Called by the host, which owns the declared
     * interface. The group is chosen before a slot is touched ({@link #pe$selectGroup}), so what a check costs is decided
     * by a group that has something to offer.
     */
    /** Reopen only when this logic owns exactly this port's live exposure. */
    public boolean pe$ownsExposure(ItemStack[] items, FluidStack[] fluids) {
        if (!pe$window) return false;
        boolean found = false;
        if (items != null) for (ItemStack item : items) {
            if (item == null) continue;
            boolean owned = false;
            for (ItemStack live : pe$exposedItems) if (live == item) { owned = true; break; }
            if (!owned) return false;
            found = true;
        }
        if (fluids != null) for (FluidStack fluid : fluids) {
            if (fluid == null) continue;
            boolean owned = false;
            for (FluidStack live : pe$exposedFluids) if (live == fluid) { owned = true; break; }
            if (!owned) return false;
            found = true;
        }
        return found;
    }

    /** Settle this batch before exposing the next int-sized view of the same ME group. */
    public CheckRecipeResult pe$nextWideWindow(MTEMultiBlockBase controller) {
        final CheckRecipeResult failure = pe$settle(controller);
        if (failure == null) pe$beginRecipe();
        return failure;
    }

    /** Resolve a native int view back to the full ME stock without opening another exposure window. */
    public PeBigInputs.Source pe$bigSource(Object view) {
        if (!pe$window || pe$host == null || !(pe$host instanceof MTEHatchPanGalactic)) return null;
        for (int slot = 0; slot < pe$slotCount; slot++) {
            if (view != pe$exposedItems[slot] && view != pe$exposedFluids[slot]) continue;
            final boolean itemChannel = view instanceof ItemStack;
            final int index = slot;
            final ItemStack item = itemChannel ? (ItemStack) view : null;
            final FluidStack fluid = itemChannel ? null : (FluidStack) view;
            try {
                final AENetworkProxy proxy = pe$host.getProxy();
                // 组网：池里那一半根本不需要主网，所以这里不再一律要求 proxy 在线；能不能问主网由 pe$nyarMayUseMainNet 决定
                // （不是锚点时主网一格也拿不到，可用量本来就只剩池子那一份）。
                final boolean online = proxy != null && proxy.isActive();
                final boolean nyar = pe$host.pe$nyarActive();
                final boolean net = online && pe$host.pe$nyarMayUseMainNet();
                if (!net && !nyar) return null;
                final IStorageGrid grid = net ? proxy.getStorage() : null;
                final BaseActionSource source = net ? pe$host.pe$actionSource() : null;
                final IAEItemStack itemRequest = itemChannel ? AEApi.instance().storage().createItemStack(item) : null;
                final IAEFluidStack fluidRequest = itemChannel ? null : AEApi.instance().storage().createFluidStack(fluid);
                // No query here, and that is the whole point of this method: the exposure pass asked the grid exactly
                // this question for this slot (`extractItems` simulated with the full cap) and froze the answer in
                // pe$availableItems / pe$availableFluidsWide. The old body re-asked it per slot - one simulated
                // extraction per input on top of the one per declaration the window already pays - and re-ran the
                // duplicate scan to cap it at 0, which is now decided once, at the moment the numbers are captured.
                //
                // Equivalent by construction: same request size (the cap), same source, same clamping, so the number read
                // here is the number that query returned. What changed is the instant, and the window is frozen by design
                // (see the class doc) - the exposure is not re-read while the check runs, so the availability the
                // allocation spends can no longer disagree with the stacks GregTech is holding. The debit itself is
                // still the real withdrawal below, and it still fails if the network really lost the material.
                final long available = Math.max(0L, itemChannel ? pe$availableItems[index] : pe$availableFluidsWide[index]);
                return new PeBigInputs.Source() {
                    private IAEItemStack heldItem;
                    private IAEFluidStack heldFluid;
                    /** 这一笔预留里由池子付出的量；主网那一半记在 heldItem/heldFluid 上。 */
                    private long pooled;
                    public BigInteger amount() { return BigInteger.valueOf(Math.max(0L, available)); }
                    public ItemStack item() { return item; }
                    public FluidStack fluid() { return fluid; }
                    public boolean reserve(BigInteger count) {
                        if (count.signum() < 0 || count.compareTo(amount()) > 0) return false;
                        if (count.signum() == 0) return true;
                        final long exact = count.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
                        // 组网：先取池（含自己这台产出的），缺口才问主网——与暴露窗口里的先后顺序完全一致。
                        // 不是锚点时这里只可能拿到池的那一半，主网部分为零，于是预留按实际能拿到的量照原样失败。
                        pooled = nyar ? (itemChannel ? pe$host.pe$nyarTakeItem(item, exact, false)
                            : pe$host.pe$nyarTakeFluid(fluid, exact, false)) : 0L;
                        final long fromNet = exact - pooled;
                        if (fromNet <= 0L) return true;
                        if (grid == null) {
                            giveBackPooled();
                            return false;
                        }
                        if (itemChannel) {
                            heldItem = grid.getItemInventory().extractItems(itemRequest.copy().setStackSize(fromNet),
                                Actionable.MODULATE, source);
                            if (heldItem == null || heldItem.getStackSize() != fromNet) { giveBackPooled(); return false; }
                            return true;
                        }
                        heldFluid = grid.getFluidInventory().extractItems(fluidRequest.copy().setStackSize(fromNet),
                            Actionable.MODULATE, source);
                        if (heldFluid == null || heldFluid.getStackSize() != fromNet) { giveBackPooled(); return false; }
                        return true;
                    }
                    /** 预留失败时把池子付出的那一半原样还回去；主网那一半照旧由 rollback 负责。 */
                    private void giveBackPooled() {
                        if (pooled <= 0L) return;
                        if (itemChannel) pe$host.pe$nyarGiveBackItem(item, pooled);
                        else pe$host.pe$nyarGiveBackFluid(fluid, pooled);
                        pooled = 0L;
                    }
                    public void rollback() {
                        giveBackPooled();
                        // A rejected reinsertion goes to the persistent celestial cache, never disappears.
                        if (heldItem != null) {
                            final IAEItemStack returned = heldItem;
                            heldItem = null;
                            IAEItemStack rest;
                            try { rest = grid.getItemInventory().injectItems(returned, Actionable.MODULATE, source); }
                            catch (RuntimeException failure) {
                                pe$host.pe$recoverBigItem(returned.getItemStack(), returned.getStackSize());
                                throw failure;
                            }
                            if (rest != null && rest.getStackSize() > 0)
                                pe$host.pe$recoverBigItem(rest.getItemStack(), rest.getStackSize());
                        }
                        if (heldFluid != null) {
                            final IAEFluidStack returned = heldFluid;
                            heldFluid = null;
                            IAEFluidStack rest;
                            try { rest = grid.getFluidInventory().injectItems(returned, Actionable.MODULATE, source); }
                            catch (RuntimeException failure) {
                                pe$host.pe$recoverBigFluid(returned.getFluidStack(), returned.getStackSize());
                                throw failure;
                            }
                            if (rest != null && rest.getStackSize() > 0)
                                pe$host.pe$recoverBigFluid(rest.getFluidStack(), rest.getStackSize());
                        }
                    }
                    public void commit() {
                        // The exact debit is already paid. Close the compatibility view without a second ME withdrawal.
                        if (itemChannel) { pe$lastItems[index] = (heldItem == null ? 0 : heldItem.getStackSize()) + pooled; pe$savedItems[index] = 0; item.stackSize = 0; }
                        else { pe$lastFluids[index] = (heldFluid == null ? 0 : heldFluid.getStackSize()) + pooled; pe$savedFluids[index] = 0; fluid.amount = 0; }
                        heldItem = null; heldFluid = null; pooled = 0L;
                        pe$host.markDirty();
                    }
                };
            } catch (GridAccessException error) { throw new IllegalStateException("ME snapshot unavailable", error); }
        }
        return null;
    }

    public void pe$beginRecipe() {
        if (pe$window) pe$settle(null);
        for (int i = 0; i < pe$slotCount; i++) {
            pe$exposedItems[i] = null;
            pe$exposedFluids[i] = null;
            pe$savedItems[i] = 0;
            pe$savedFluids[i] = 0;
            // Cleared here rather than in the exposure pass, so a window that cannot open at all (offline, no channel)
            // leaves the page showing 0 - the same "no input" the machine sees.
            pe$availableFluids[i] = 0;
            pe$availableItems[i] = 0L;
            pe$availableFluidsWide[i] = 0L;
        }
        if (!functional()) return;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.isClientSide()) return;
        // Which group this window is about, decided before a single slot is exposed: an active group without a marker is
        // stepped over here rather than paid for by the check (see pe$selectGroup). After the side test, because the cursor
        // is persisted state and only the side that writes the tag may move it - and before the network is asked, because
        // whether a group declares anything has nothing to do with whether the network can fill it.
        pe$selectGroup();
        if (pe$host == null) return;
        final AENetworkProxy proxy = pe$host.getProxy();
        // 组网开启时窗口照样要开：池里的料是本地的，主网没接上时它就是这台唯一的来源（不是锚点则主网那一半为零）。
        final boolean nyar = pe$host.pe$nyarActive();
        final boolean net = proxy != null && proxy.isActive() && pe$host.pe$nyarMayUseMainNet();
        if (!net && !nyar) return;
        final BaseActionSource source = net ? pe$host.pe$actionSource() : null;
        if (net && source == null) return;
        try {
            final IStorageGrid grid = net ? proxy.getStorage() : null;
            pe$exposeItems(grid == null ? null : grid.getItemInventory(), source);
            pe$exposeFluids(grid == null ? null : grid.getFluidInventory(), source);
            pe$window = true;
        } catch (GridAccessException ignored) {
            // No grid (unloaded chunk, cable cut): every declaration stays empty, so the machine sees no input at all.
            // Nothing was exposed, so there is nothing to settle either.
            for (int i = 0; i < pe$slotCount; i++) {
                pe$exposedItems[i] = null;
                pe$exposedFluids[i] = null;
            }
        }
    }

    /**
     * Closes the window, charges what GregTech consumed, and rotates the group cursor - see the class doc.
     *
     * @param controller      the machine that ran the check, for the one case it has to be stopped (see below)
     * @param recipeSucceeded the result of the check this window belongs to; {@code true} with a charged window means this
     *                        group did its job, {@code false} means it did not match (see {@link #pe$advance})
     * @return {@code null} when the charge was paid or nothing was consumed, and GT's own stocking-bus failure result when
     *         the network could not pay - the machine is stopped in that case, because its recipe is already accepted and
     *         would otherwise run on material nobody paid for
     */
    public CheckRecipeResult pe$endRecipe(MTEMultiBlockBase controller, boolean recipeSucceeded) {
        if (!pe$window) return null;
        final CheckRecipeResult failure = pe$settle(controller);
        // The rotation reads the settlement's own answer: pe$windowCharged is only set by a slot that was really charged.
        if (!recipeSucceeded) pe$advance("the check found no recipe");
        else if (pe$windowCharged) pe$advance("the check consumed this group");
        return failure;
    }

    /**
     * The settlement itself: charge {@code saved - left} of every declaration, then close the window whatever happened.
     *
     * @param controller used to stop the machine when the charge cannot be paid in full; {@code null} when the caller has no
     *                   machine at hand (a tick, a role switch), in which case only the diagnostic is written
     */
    private CheckRecipeResult pe$settle(MTEMultiBlockBase controller) {
        CheckRecipeResult failure = null;
        pe$windowCharged = false;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        final AENetworkProxy proxy = pe$host == null ? null : pe$host.getProxy();
        final BaseActionSource source = pe$host == null ? null : pe$host.pe$actionSource();
        // 组网：结算同样先池后主网，所以"能不能付"不再等于"主网在不在线"——池里的料是本地就有的。
        final boolean nyar = pe$host != null && pe$host.pe$nyarActive();
        final boolean canPay = base != null && !base.isClientSide()
            && ((proxy != null && proxy.isActive() && source != null) || nyar);
        IStorageGrid grid = null;
        IEnergySource energy = null;
        // canPay 仍然是原来的那三个条件（服务端 + 主网在线 + 有 action source），组网只是给它多开一道门；
        // 主网那一半的句柄仍然只在主网真的在线时才取。
        if (canPay && proxy != null && proxy.isActive() && source != null) {
            try {
                grid = proxy.getStorage();
                energy = proxy.getEnergy();
            } catch (GridAccessException ignored) {
                grid = null;
                energy = null;
            }
        }
        for (int i = 0; i < pe$slotCount; i++) {
            final int consumed = pe$savedItems[i] - (pe$exposedItems[i] == null ? 0 : pe$exposedItems[i].stackSize);
            if (consumed > 0) {
                pe$lastItems[i] = consumed;
                // Something of this group was really taken, which is the rotation's success half (see pe$endRecipe).
                pe$windowCharged = true;
                if (!pe$chargeItem(grid == null ? null : grid.getItemInventory(), energy, source, i, consumed)) {
                    failure = pe$fail(controller, "item", i, consumed);
                }
            }
            final int drained = pe$savedFluids[i] - (pe$exposedFluids[i] == null ? 0 : pe$exposedFluids[i].amount);
            if (drained > 0) {
                pe$lastFluids[i] = drained;
                pe$windowCharged = true;
                if (!pe$chargeFluid(grid == null ? null : grid.getFluidInventory(), energy, source, i, drained)) {
                    failure = pe$fail(controller, "fluid", i, drained);
                }
            }
            // The window is closed for this slot whatever happened: a charge that could not be paid is not retried behind
            // the machine's back (that would be a second charge), and a stack GregTech still holds cannot be consumed
            // again once its size is zero.
            pe$savedItems[i] = 0;
            pe$savedFluids[i] = 0;
            if (pe$exposedItems[i] != null) {
                pe$exposedItems[i].stackSize = 0;
                pe$exposedItems[i] = null;
            }
            if (pe$exposedFluids[i] != null) {
                pe$exposedFluids[i].amount = 0;
                pe$exposedFluids[i] = null;
            }
        }
        pe$window = false;
        return failure;
    }

    /**
     * Shapes the failure of one slot: GT's own message and shutdown ({@code MTEHatchInputBusME} :623-632), plus one
     * diagnostic line naming the shortfall, because "the network could not pay" has to be visible in the log as well as in
     * the machine's status.
     */
    private CheckRecipeResult pe$fail(MTEMultiBlockBase controller, String channel, int slot, int amount) {
        PEDiagnostics.note(
            "stocking.settle." + channel,
            new IllegalStateException(
                "network could not pay " + amount + " of slot " + slot + " after the recipe consumed it"));
        if (controller != null) controller.stopMachine(ShutDownReasonRegistry.CRITICAL_NONE);
        return SimpleCheckRecipeResult
            .ofFailurePersistOnShutdown("item".equals(channel) ? "stocking_bus_fail_extraction"
                : "stocking_hatch_fail_extraction");
    }

    /**
     * Takes {@code amount} of the type declared in {@code slot} out of the network, with the AE power for it - the same two
     * calls GT's stocking bus makes ({@code MTEHatchInputBusME.endRecipeProcessing} :614-621).
     *
     * @return whether the network gave everything that was asked for
     */
    private boolean pe$chargeItem(IMEMonitor<IAEItemStack> monitor, IEnergySource energy, BaseActionSource source,
        int slot, int amount) {
        final ItemStack marker = pe$exposedItems[slot];
        if (marker == null) return false;
        // 组网：窗口里给出去的量可能一部分来自池，扣账就按同一个顺序扣——先池，池不够才向主网要。池里那份不花电，
        // 因为它从来没离开过这台方块所在的同频组（也只有锚点会去碰主网的那一半）。
        int fromNet = amount;
        if (pe$host != null && pe$host.pe$nyarActive()) {
            final long pooled = pe$host.pe$nyarTakeItem(marker, amount, false);
            fromNet = amount - (int) Math.min(amount, Math.max(0L, pooled));
            if (fromNet <= 0) return true;
        }
        if (monitor == null || energy == null || source == null) return false;
        final IAEItemStack request = AEApi.instance()
            .storage()
            .createItemStack(marker);
        if (request == null) return false;
        request.setStackSize(fromNet);
        final IAEItemStack got = monitor.extractItems(request, Actionable.MODULATE, source);
        if (got == null || got.getStackSize() <= 0) return false;
        energy.extractAEPower(got.getStackSize(), Actionable.MODULATE, PowerMultiplier.CONFIG);
        return got.getStackSize() >= fromNet;
    }

    /** The fluid counterpart of {@link #pe$chargeItem}. */
    private boolean pe$chargeFluid(IMEMonitor<IAEFluidStack> monitor, IEnergySource energy, BaseActionSource source,
        int slot, int amount) {
        final FluidStack marker = pe$fluidMarkers[slot];
        if (marker == null) return false;
        // Same order as the item half: the pool pays first, the main network pays the rest (see pe$chargeItem).
        int fromNet = amount;
        if (pe$host != null && pe$host.pe$nyarActive()) {
            final long pooled = pe$host.pe$nyarTakeFluid(marker, amount, false);
            fromNet = amount - (int) Math.min(amount, Math.max(0L, pooled));
            if (fromNet <= 0) return true;
        }
        if (monitor == null || energy == null || source == null) return false;
        final IAEFluidStack request = AEApi.instance()
            .storage()
            .createFluidStack(marker);
        if (request == null) return false;
        request.setStackSize(fromNet);
        final IAEFluidStack got = monitor.extractItems(request, Actionable.MODULATE, source);
        if (got == null || got.getStackSize() <= 0) return false;
        energy.extractAEPower(got.getStackSize(), Actionable.MODULATE, PowerMultiplier.CONFIG);
        return got.getStackSize() >= fromNet;
    }

    /**
     * Fills every declaration of the active group with what the network has, bounded by three numbers (see the class doc):
     * the network's availability, {@link #pe$itemCapLong()} and {@code Integer.MAX_VALUE} - the last one because the stack
     * handed to GregTech carries an {@code int} size whatever the cap says.
     *
     * <p>One simulated extraction per declaration, whose answer is a fresh stack of its own: that object is what GregTech
     * consumes from and what the settlement measures, so its size is frozen into {@link #pe$savedItems} here. A declaration
     * the network holds less of than {@link #pe$minPerSlot()} is not exposed at all.</p>
     */
    private void pe$exposeItems(IMEMonitor<IAEItemStack> monitor, BaseActionSource source) {
        final int floor = pe$minPerSlot();
        for (int i = 0; i < pe$slotCount; i++) {
            // A slot of another group is not part of this window at all - the machine cannot see it, ask for it, or
            // measure anything against it.
            if (pe$slotCodes[i] != pe$activeCode) continue;
            final ItemStack marker = mInventory[i];
            if (marker == null || marker.stackSize <= 0 || !pe$matchesOre(marker)) continue;
            boolean duplicate = false;
            for (int prior = 0; prior < i; prior++) {
                if (pe$exposedItems[prior] != null && Platform.isSameItemPrecise(pe$exposedItems[prior], marker)) {
                    duplicate = true;
                    break;
                }
            }
            if (duplicate) continue;
            // The request is the player's cap in full (a long, so it can be expressed at the 9.2e18 scale), not shortened
            // to an int: the network's answer is captured below in the wide type, because pe$bigSource spends that same
            // number and a request truncated to an int could not report what was really there. Asking for more never
            // changes the answer - extractItems returns min(stock, request) - and the int clamp of the stack handed to
            // GregTech still happens two statements down, unchanged.
            final long want = pe$itemCapLong();
            // 组网：先向同频池取（含自己这台产出的），缺口才向主网问。不是锚点时主网那一半为零——组网里只有锚点碰主网。
            final long pooled = pe$host == null ? 0L : pe$host.pe$nyarTakeItem(marker, want, true);
            long have = pooled;
            IAEItemStack available = null;
            if (pooled < want && monitor != null) {
                final IAEItemStack request = AEApi.instance()
                    .storage()
                    .createItemStack(marker);
                if (request != null) {
                    request.setStackSize(want - pooled);
                    available = monitor.extractItems(request, Actionable.SIMULATE, source);
                    if (available != null && available.getStackSize() > 0L) have += available.getStackSize();
                }
            }
            if (have <= 0L) continue;
            if (have < floor) continue;
            // The wide answer of this window, frozen like the stack below it: pe$bigSource hands this to the allocation
            // instead of asking the grid the same question again. min(have, want) is have by construction, since want is
            // the size of the request that produced it.
            pe$availableItems[i] = Math.min(have, want);
            final ItemStack live = available != null ? available.getItemStack() : marker.copy();
            if (live == null || live.getItem() == null) continue;
            // The network's answer is a long, the stack is an int: this is the one place the truncation happens. What does not
            // fit is not lost - it was only simulated, so it is still in the network for the next check.
            live.stackSize = (int) Math.min(Math.min(have, want), Integer.MAX_VALUE);
            if (live.stackSize <= 0) continue;
            pe$exposedItems[i] = live;
            pe$savedItems[i] = live.stackSize;
        }
    }

    /** The fluid counterpart of {@link #pe$exposeItems}; the last exposure is kept for the page as well. */
    private void pe$exposeFluids(IMEMonitor<IAEFluidStack> monitor, BaseActionSource source) {
        final int floor = pe$minPerSlot();
        for (int i = 0; i < pe$slotCount; i++) {
            // Cleared for every slot, not only this group's: the page reads the number of whatever group it lists.
            pe$availableFluids[i] = 0;
            pe$availableFluidsWide[i] = 0L;
            if (pe$slotCodes[i] != pe$activeCode) continue;
            final FluidStack marker = pe$fluidMarkers[i];
            if (marker == null || marker.amount <= 0) continue;
            // Same rule as pe$exposeItems: the full cap in the request, the int clamp only on the stack handed out.
            final long want = pe$fluidCapLong();
            // 与 pe$exposeItems 同一个顺序：先池，缺口再问主网（不是锚点时主网那一半为零）。
            final long pooled = pe$host == null ? 0L : pe$host.pe$nyarTakeFluid(marker, want, true);
            long have = pooled;
            IAEFluidStack available = null;
            if (pooled < want && monitor != null) {
                final IAEFluidStack request = AEApi.instance()
                    .storage()
                    .createFluidStack(marker);
                if (request != null) {
                    request.setStackSize(want - pooled);
                    available = monitor.extractItems(request, Actionable.SIMULATE, source);
                    if (available != null && available.getStackSize() > 0L) have += available.getStackSize();
                }
            }
            if (have <= 0L) continue;
            if (have < floor) continue;
            final FluidStack live = available != null ? available.getFluidStack() : marker.copy();
            if (live == null || live.getFluid() == null) continue;
            live.amount = (int) Math.min(Math.min(have, want), Integer.MAX_VALUE);
            if (live.amount <= 0) continue;
            pe$exposedFluids[i] = live;
            pe$savedFluids[i] = live.amount;
            pe$availableFluids[i] = live.amount;
            // The wide twin, with the duplicate rule pe$bigSource used to apply to itself: of two slots declaring the same
            // fluid, only the earlier one is offered to the allocation, exactly as the old per-slot query answered 0 for
            // the later one (its own uniqueLimit). The item half needs no such rule - pe$exposeItems never exposes the
            // same item twice (the duplicate test above skips it), so the item branch of that rule could never fire.
            pe$availableFluidsWide[i] = pe$fluidDuplicateInWindow(i, live) ? 0L : Math.min(have, want);
        }
    }

    /** Whether an earlier slot of this open window already exposes the same fluid (see {@link #pe$availableFluidsWide}). */
    private boolean pe$fluidDuplicateInWindow(int slot, FluidStack fluid) {
        for (int prior = 0; prior < slot; prior++) {
            if (pe$exposedFluids[prior] != null && pe$exposedFluids[prior].isFluidEqual(fluid)) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- the declarations

    /**
     * Declares the free slots of the active group from the available <b>type</b> lists, both channels
     * ({@link #pe$declareItems} / {@link #pe$declareFluids}) - types only, nothing is taken. GT's auto-pull stocking hatch
     * fills its slots the same way ({@code MTEHatchInputME.refreshFluidList} :193-225); the difference is that a declaration
     * costs the network nothing and, since the markers are ghosts (see the class doc), nothing can be taken out of them
     * either.
     *
     * <p><b>With the group on, the pool is a second source, and it has to be.</b> The pool's content is invisible to the
     * main network on purpose, so it never appears in a network type list - reading that list alone would systematically
     * skip exactly the material the group produced and the machine would sit there with empty markers and no error at all.
     * The two lists are therefore read as a <b>union</b> (the pool is not skipped when the network lacks a type, and a
     * marker is a ghost either way, so nothing is written back into the main network). A member that is not the anchor has
     * no main net to speak of ({@link MTEHatchProjectEBase#pe$nyarMayUseMainNet}), and its only source is the pool.</p>
     */
    public void pe$declare() {
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.isClientSide()) return;
        if (pe$host == null) return;
        final AENetworkProxy proxy = pe$host.getProxy();
        // 组网：池里的料主网看不见，只看网络类型表就系统性漏掉最该声明的那批；所以组网开启时池也是来源，两者取并集。
        final boolean nyar = pe$host.pe$nyarActive();
        final boolean net = proxy != null && proxy.isActive() && pe$host.pe$nyarMayUseMainNet();
        if (!net && !nyar) return;
        final BaseActionSource source = net ? pe$host.pe$actionSource() : null;
        if (net && source == null) return;
        boolean declared = false;
        try {
            final IStorageGrid grid = net ? proxy.getStorage() : null;
            if (grid != null) {
                declared = pe$declareItems(grid.getItemInventory().getStorageList());
                declared |= pe$declareFluids(grid.getFluidInventory().getStorageList());
            }
        } catch (GridAccessException ignored) {
            // No grid: the declarations stay as they are and the next interval tries again. With the group on the pool
            // below still declares, which needs no grid at all.
        }
        if (nyar) {
            final PeNyarPool pool = pe$host.pe$nyarPool();
            if (pool != null) {
                declared |= pe$declareItems(pool.pe$items());
                declared |= pe$declareFluids(pool.pe$fluids());
            }
        }
        if (declared) {
            pe$justHadNewItems = true;
            markDirty();
        }
    }

    /**
     * Fills the empty item slots of the active group from the network's item types - <b>types only</b>, a
     * {@code copyAmount(1, ...)} per slot and never a count. The four ghost gates of the class doc are what makes this safe:
     * the marker is an {@code ItemStack} the network never handed anyone, and no click, pull or shift-click can turn it into
     * a real one.
     *
     * <p>Three filters, each with a reason: the slot must be <b>in the active group</b> (a group completes itself, exactly
     * like the fluid half), it must be <b>empty</b> (a declaration already made is never re-aimed), and its
     * {@link #pe$autoItems} flag must still be set (the player never touched it). A type the group already declares is
     * skipped, so the pass cannot spend every slot on the same item.</p>
     *
     * @return whether a slot was declared
     */
    private boolean pe$declareItems(Iterable<IAEItemStack> source) {
        boolean declared = false;
        int free = pe$freeItemSlot();
        for (IAEItemStack stored : source) {
            if (free < 0) break;
            if (stored == null || stored.getStackSize() <= 0) continue;
            final ItemStack held = stored.getItemStack();
            if (held == null || held.getItem() == null) continue;
            final ItemStack type = GTUtility.copyAmount(1, held);
            if (type == null || !pe$matchesOre(type) || pe$findItemSlot(type) >= 0) continue;
            // Written straight into the array, not through setInventorySlotContents: that setter is the "the player did
            // this" hook and would clear the very flag this pass is honouring.
            mInventory[free] = type;
            free = pe$freeItemSlot();
            declared = true;
        }
        return declared;
    }

    /** @return whether a slot was declared */
    private boolean pe$declareFluids(Iterable<IAEFluidStack> source) {
        boolean declared = false;
        int free = pe$freeFluidSlot();
        for (IAEFluidStack stored : source) {
            if (free < 0) break;
            if (stored == null || stored.getStackSize() <= 0) continue;
            final FluidStack type = GTUtility.copyAmount(1, stored.getFluidStack());
            if (type == null || pe$findFluidSlot(type) >= 0) continue;
            pe$fluidMarkers[free] = type;
            free = pe$freeFluidSlot();
            declared = true;
        }
        return declared;
    }

    /**
     * Settles a window that is still open and clears the declarations' exposure - what the host calls when the role is
     * switched off or the block is broken. The window itself returns nothing, because nothing was ever taken out of the
     * network for it: only a consumption GregTech really made is charged, and the difference is zero otherwise. What can
     * still be owed is the migration's pay-back, which gets its last attempt here.
     */
    public void pe$settlePending() {
        if (pe$window) pe$settle(null);
        // This is also the last call a block that is being broken makes (MTEHatchProjectEBase#onBlockDestroyed), and a
        // broken block takes the port - and whatever is still pending in it - with it. So the amount is named instead of
        // disappearing in silence. A role switch is not a loss: the pending set stays, and the tick keeps retrying for as
        // long as the block exists.
        pe$refund();
        final int pending = pe$refundPending();
        if (pending <= 0) return;
        final String detail = "stocking.migrate: " + pending
            + " entries of the pre-marker buffer are still waiting for the network and could not be paid back";
        PEDiagnostics.note("stocking.migrate", new IllegalStateException(detail));
        if (GTHatchConfig.debug()) PELogger.logWarn("[PEStocking] " + detail);
    }

    /**
     * The slot already declaring {@code type} <b>in the active group</b>, or -1.
     *
     * <p>Group scoped on purpose: the automatic declaration is what fills the free slots of the group being checked, and
     * each group therefore ends up with its own complete set. Looking across groups instead would let the first group
     * claim every type and leave the others with nothing to declare.</p>
     */
    private int pe$findFluidSlot(FluidStack type) {
        for (int i = 0; i < pe$slotCount; i++) {
            if (pe$slotCodes[i] != pe$activeCode) continue;
            final FluidStack there = pe$fluidMarkers[i];
            if (there != null && there.amount > 0 && there.isFluidEqual(type)) return i;
        }
        return -1;
    }

    /**
     * The first free fluid slot <b>of the active group</b>, or -1.
     *
     * <p>A declaration the network makes for us joins the group that is being checked, which is the one that needs it -
     * and it is why the slot's code is never rewritten here: a slot that already belongs to a group, and possibly already
     * holds the player's item marker, keeps that group. Filling only free slots of the active group is what makes each
     * group complete itself, one refresh interval after the cursor arrives.</p>
     */
    private int pe$freeFluidSlot() {
        for (int i = 0; i < pe$slotCount; i++) {
            if (pe$slotCodes[i] != pe$activeCode) continue;
            if (!pe$autoFluids[i]) continue;
            if (pe$fluidMarkers[i] == null || pe$fluidMarkers[i].amount <= 0) return i;
        }
        return -1;
    }

    /** The item half of {@link #pe$findFluidSlot}: the slot already declaring {@code type} in the active group, or -1. */
    private int pe$findItemSlot(ItemStack type) {
        for (int i = 0; i < pe$slotCount; i++) {
            if (pe$slotCodes[i] != pe$activeCode) continue;
            final ItemStack there = mInventory[i];
            if (there == null || there.stackSize <= 0) continue;
            if (pe$sameItemType(there, type)) return i;
        }
        return -1;
    }

    /** The item half of {@link #pe$freeFluidSlot}: the first empty, still automatic slot of the active group, or -1. */
    private int pe$freeItemSlot() {
        for (int i = 0; i < pe$slotCount; i++) {
            if (pe$slotCodes[i] != pe$activeCode) continue;
            if (!pe$autoItems[i]) continue;
            if (mInventory[i] == null || mInventory[i].stackSize <= 0) return i;
        }
        return -1;
    }

    /**
     * Whether two markers are the same <b>type</b>: item, damage and NBT. Deliberately not "same stack": a marker is always
     * one item, so its size says nothing, while the NBT that distinguishes two GregTech circuits says everything.
     */
    private static boolean pe$sameItemType(ItemStack a, ItemStack b) {
        if (a == null || b == null) return false;
        if (a.getItem() != b.getItem()) return false;
        if (a.getItemDamage() != b.getItemDamage()) return false;
        return ItemStack.areItemStackTagsEqual(a, b);
    }

    // ---------------------------------------------------------------- the migration's pay-back

    /**
     * Pays the material of the pre-marker buffer back into the network, one attempt per call: the host calls this once per
     * tick ({@link #pe$tick}) and once more when the port is closed ({@link #pe$settlePending()}).
     *
     * <p><b>Why writing it back is safe and not a copy.</b> The buffering version filled that buffer by extracting exactly
     * these stacks out of this very network, so inserting them is an extraction's inverse - it puts the network back where
     * it was. The only construction that could still duplicate is an insertion <em>plus</em> a second exposure of the same
     * material as input; the current implementation has no such second copy, because a slot is a declaration and holds no
     * stock (see the class doc). What arrives here is therefore only ever offered to the network, never to a recipe.</p>
     *
     * <p><b>Why it runs in the tick and not in {@link #pe$readFromNBT}.</b> A load does not promise a live node: the chunk
     * holding the controller usually comes in after this one, the proxy is filled later in the same load, and the load runs
     * on the client too. So the load only records the stacks ({@link #pe$refundItems}) and the tick pays them back as soon
     * as the node answers.</p>
     *
     * <p><b>Idempotence.</b> An entry leaves the list only after the network has taken it, and a list that ran empty is set
     * to {@code null}, so no entry is offered twice in one session. Across a save/load the tag decides: the migration
     * removes the old keys as it reads them ({@link #NBT_BUFFER_ITEMS}), and the pending entries are written under
     * {@link #NBT_REFUND_ITEMS}, which is what a later load reads instead of the buffer.</p>
     */
    private void pe$refund() {
        if (pe$refundItems == null && pe$refundFluids == null) return;
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.isClientSide() || pe$host == null) return;
        final AENetworkProxy proxy = pe$host.getProxy();
        if (proxy == null || !proxy.isActive()) {
            pe$refundDeferred("the network is offline");
            return;
        }
        final BaseActionSource source = pe$host.pe$actionSource();
        if (source == null) {
            pe$refundDeferred("the network has no action source");
            return;
        }
        final IStorageGrid grid;
        final IEnergySource energy;
        try {
            grid = proxy.getStorage();
            energy = proxy.getEnergy();
        } catch (GridAccessException ignored) {
            pe$refundDeferred("the storage grid is unreachable");
            return;
        }
        boolean moved = false;
        if (pe$refundItems != null) {
            final IMEMonitor<IAEItemStack> monitor = grid.getItemInventory();
            for (int i = 0; i < pe$refundItems.size(); i++) {
                final ItemStack stack = pe$refundItems.get(i);
                if (stack == null || stack.stackSize <= 0) {
                    pe$refundItems.remove(i--);
                    moved = true;
                    continue;
                }
                final IAEItemStack request = AEApi.instance()
                    .storage()
                    .createItemStack(stack);
                if (request == null) continue;
                request.setStackSize(stack.stackSize);
                // The repository's own return path (MTEHatchProjectEBase#pe$flushCache): poweredInsert answers the
                // remainder, and null or zero means the network took all of it.
                final IAEItemStack rest = Platform.poweredInsert(energy, monitor, request, source);
                final long left = rest == null ? 0L : rest.getStackSize();
                if (left <= 0) {
                    pe$refundItems.remove(i--);
                    moved = true;
                    continue;
                }
                // A partial insert (a cell still loading, an AE power buffer that has to refill) keeps what is left for
                // the next attempt; only a network that keeps refusing reaches PE_REFUND_STALLS below.
                if (left < stack.stackSize) moved = true;
                stack.stackSize = (int) Math.min(Integer.MAX_VALUE, left);
            }
        }
        if (pe$refundFluids != null) {
            final IMEMonitor<IAEFluidStack> monitor = grid.getFluidInventory();
            for (int i = 0; i < pe$refundFluids.size(); i++) {
                final FluidStack stack = pe$refundFluids.get(i);
                if (stack == null || stack.amount <= 0) {
                    pe$refundFluids.remove(i--);
                    moved = true;
                    continue;
                }
                final IAEFluidStack request = AEApi.instance()
                    .storage()
                    .createFluidStack(stack);
                if (request == null) continue;
                request.setStackSize(stack.amount);
                // GT's own fluid insertion (MTEHatchOutputME.java:732-780): it mutates the stack it is handed in the
                // partial branch (:750-755), so it gets a copy, and it answers the remainder exactly like poweredInsert.
                final IAEFluidStack rest = MTEHatchOutputME.fluidAEInsert(energy, monitor, request.copy(), source);
                final long left = rest == null ? 0L : rest.getStackSize();
                if (left <= 0) {
                    pe$refundFluids.remove(i--);
                    moved = true;
                    continue;
                }
                if (left < stack.amount) moved = true;
                stack.amount = (int) Math.min(Integer.MAX_VALUE, left);
            }
        }
        if (pe$refundItems != null && pe$refundItems.isEmpty()) pe$refundItems = null;
        if (pe$refundFluids != null && pe$refundFluids.isEmpty()) pe$refundFluids = null;
        if (pe$refundItems == null && pe$refundFluids == null) {
            pe$refundStalls = 0;
            pe$refundWaits = 0;
            // Nothing is left to write into the tag, so the next save cannot replay it (see NBT_REFUND_ITEMS).
            markDirty();
            if (GTHatchConfig.debug()) PELogger.logInfo("[PEStocking] stocking.migrate: the pre-marker buffer is back in the network");
            return;
        }
        if (moved) {
            pe$refundStalls = 0;
        } else if (++pe$refundStalls >= PE_REFUND_STALLS) {
            pe$refundLost("the network refused it for " + PE_REFUND_STALLS + " ticks");
        }
    }

    /** How many pay-back entries are still pending; zero once {@link #pe$refund} settled them all. */
    private int pe$refundPending() {
        return (pe$refundItems == null ? 0 : pe$refundItems.size())
            + (pe$refundFluids == null ? 0 : pe$refundFluids.size());
    }

    /**
     * Drops what the network will not take and names it once: how much, in how many types, and why. The only caller is
     * the stall budget of {@link #pe$refund}, so this is reached only when a <em>reachable</em> network kept refusing the
     * same pay-back for {@link #PE_REFUND_STALLS} ticks - an unreachable one defers instead and loses nothing.
     */
    private void pe$refundLost(String why) {
        long items = 0L;
        int itemTypes = 0;
        if (pe$refundItems != null) {
            for (ItemStack stack : pe$refundItems) {
                if (stack == null || stack.stackSize <= 0) continue;
                items += stack.stackSize;
                itemTypes++;
            }
            pe$refundItems = null;
        }
        long fluid = 0L;
        int fluidTypes = 0;
        if (pe$refundFluids != null) {
            for (FluidStack stack : pe$refundFluids) {
                if (stack == null || stack.amount <= 0) continue;
                fluid += stack.amount;
                fluidTypes++;
            }
            pe$refundFluids = null;
        }
        pe$refundStalls = 0;
        pe$refundWaits = 0;
        if (itemTypes == 0 && fluidTypes == 0) return;
        final String detail = "stocking.migrate: dropped " + items + " item(s) in " + itemTypes + " type(s) and " + fluid
            + " mB in " + fluidTypes + " type(s) of the pre-marker buffer: " + why;
        PEDiagnostics.note("stocking.migrate", new IllegalStateException(detail));
        if (GTHatchConfig.debug()) PELogger.logWarn("[PEStocking] " + detail);
    }

    /**
     * The network is not up yet: nothing is lost, and nothing is printed more often than once per
     * {@link #PE_REFUND_LOG_EVERY} attempts - a network that stays dead for an hour must not write a line per tick.
     */
    private void pe$refundDeferred(String why) {
        if (++pe$refundWaits != 1 && pe$refundWaits % PE_REFUND_LOG_EVERY != 0) return;
        PELogger.logInfo(
            "[PEStocking] stocking.migrate: " + pe$refundPending() + " entries still to pay back (" + why + ")");
    }

    // ---------------------------------------------------------------- persistence (the host writes the tag)

    /**
     * Writes the declarations - the marker types and, when this block carries them, the cap overrides - plus the pay-back
     * of a pre-marker save while it is still pending ({@link #NBT_REFUND_ITEMS}); the slots themselves carry no amount of
     * material, because the block holds none, and the pay-back is material on its way <em>out</em> of the block. The old
     * buffering implementation wrote the same two lists under {@link #NBT_BUFFER_ITEMS} / {@link #NBT_BUFFER_FLUIDS};
     * {@link #pe$readFromNBT} still reads those, so a save from that version opens as declarations plus that pay-back.
     */
    public void pe$writeToNBT(NBTTagCompound aNBT) {
        aNBT.setInteger(NBT_SLOT_COUNT, pe$slotCount);
        // The groups and the cursor: written in full on every save, a copy because the tag keeps the array it is handed
        // and this one is live. A tag from before grouping has neither key, which reads back as "everything in group 0".
        aNBT.setIntArray(NBT_SLOT_CODES, Arrays.copyOf(pe$slotCodes, pe$slotCount));
        aNBT.setInteger(NBT_ACTIVE_CODE, pe$activeCode);
        // Only an override is written: the config value is not this block's to remember, and a block that stored it would
        // ignore every later edit of the config keys.
        if (pe$itemOverride > 0) aNBT.setInteger(NBT_ITEM_CAP, pe$itemOverride);
        if (pe$fluidOverride > 0) aNBT.setInteger(NBT_FLUID_CAP, pe$fluidOverride);
        if (pe$capMultiplier > 0L) aNBT.setLong(NBT_CAP_MULTIPLIER, pe$capMultiplier);
        if (pe$refreshTicks > 0) aNBT.setInteger(NBT_REFRESH_TICKS, pe$refreshTicks);
        if (pe$minPerSlot >= 0) aNBT.setInteger(NBT_MIN_PER_SLOT, pe$minPerSlot);
        // The multiplier is part of the same "this block carries its own caps" statement as the two overrides above: a tag
        // whose marker is missing must not be read as "multiplier 1, freeze it".
        aNBT.setBoolean(
            NBT_CAP_OVERRIDE,
            pe$itemOverride > 0 || pe$fluidOverride > 0 || pe$capMultiplier > 0L);
        // Which slots the automatic pass may still fill; one byte per slot per channel, so a player's decision survives the
        // load instead of being undone by the next declaration pass.
        aNBT.setByteArray(NBT_AUTO_ITEMS, pe$pack(pe$autoItems));
        aNBT.setByteArray(NBT_AUTO_FLUIDS, pe$pack(pe$autoFluids));
        aNBT.setString("oreFilter", pe$oreFilter);
        final NBTTagList markers = new NBTTagList();
        final NBTTagList fluidMarkers = new NBTTagList();
        for (int i = 0; i < pe$slotCount; i++) {
            final ItemStack stack = mInventory[i];
            if (stack != null && stack.stackSize > 0) {
                final NBTTagCompound entry = new NBTTagCompound();
                entry.setInteger(NBT_SLOT, i);
                final ItemStack marker = stack.copy();
                marker.stackSize = 1;
                entry.setTag(NBT_ITEM, marker.writeToNBT(new NBTTagCompound()));
                markers.appendTag(entry);
            }
            final FluidStack fluid = pe$fluidMarkers[i];
            if (fluid != null && fluid.amount > 0) {
                final NBTTagCompound entry = new NBTTagCompound();
                entry.setInteger(NBT_SLOT, i);
                final FluidStack marker = fluid.copy();
                marker.amount = 1;
                entry.setTag(NBT_FLUID, marker.writeToNBT(new NBTTagCompound()));
                fluidMarkers.appendTag(entry);
            }
        }
        aNBT.setTag(NBT_MARKERS, markers);
        aNBT.setTag(NBT_FLUID_MARKERS, fluidMarkers);
        // The pay-back is state of this port: a save taken while the network is offline has to survive the next load, or
        // the material the migration is returning would vanish with the chunk (see pe$refund).
        if (pe$refundItems != null && !pe$refundItems.isEmpty()) {
            final NBTTagList refunds = new NBTTagList();
            for (ItemStack stack : pe$refundItems) {
                if (stack == null || stack.stackSize <= 0) continue;
                final NBTTagCompound entry = new NBTTagCompound();
                entry.setTag(NBT_ITEM, stack.writeToNBT(new NBTTagCompound()));
                refunds.appendTag(entry);
            }
            aNBT.setTag(NBT_REFUND_ITEMS, refunds);
        }
        if (pe$refundFluids != null && !pe$refundFluids.isEmpty()) {
            final NBTTagList refunds = new NBTTagList();
            for (FluidStack stack : pe$refundFluids) {
                if (stack == null || stack.amount <= 0) continue;
                final NBTTagCompound entry = new NBTTagCompound();
                entry.setTag(NBT_FLUID, stack.writeToNBT(new NBTTagCompound()));
                refunds.appendTag(entry);
            }
            aNBT.setTag(NBT_REFUND_FLUIDS, refunds);
        }
    }

    /**
     * Reads the declarations back; entries outside the region this block now has are dropped rather than clamped
     * elsewhere.
     *
     * <p><b>An old buffer opens as declarations plus a pay-back.</b> A tag written by the buffering implementation is
     * recognised by its keys ({@link #NBT_BUFFER_ITEMS} / {@link #NBT_BUFFER_FLUIDS}) and read in two steps per entry: the
     * <b>type</b> becomes the declaration of that slot - what a slot means from now on - and the <b>count</b> goes to
     * {@link #pe$refundItems} / {@link #pe$refundFluids}, from where {@link #pe$refund} writes it back into the network.
     * Nothing is inserted here, because a load promises no live grid; and the old keys are removed from the tag as they are
     * migrated, so reading the same tag twice cannot pay the same buffer back twice.</p>
     *
     * <p><b>The caps follow their own rule.</b> A cap key is honoured as this block's override only when
     * {@link #NBT_CAP_OVERRIDE} marks it as one; a number outside {@code 1..Integer.MAX_VALUE} is clamped exactly like a
     * caller's ({@link #pe$setItemCap}). A tag without that marker - anything a build before the config keys wrote - is
     * ignored here, so those blocks follow the config instead of freezing the caps they happened to be saved with.</p>
     */
    public void pe$readFromNBT(NBTTagCompound aNBT) {
        pe$oreFilter = pe$supportsOreFilter() ? aNBT.getString("oreFilter") : "";
        if (pe$oreFilter.length() > 128) pe$oreFilter = pe$oreFilter.substring(0, 128);
        // The compiled form follows the string at every write point, so a loaded filter is never one reload behind.
        pe$orePatterns = PeOreFilter.pe$compile(pe$oreFilter);
        for (int i = 0; i < pe$slotCount; i++) {
            mInventory[i] = null;
            pe$fluidMarkers[i] = null;
            pe$exposedItems[i] = null;
            pe$exposedFluids[i] = null;
            pe$savedItems[i] = 0;
            pe$savedFluids[i] = 0;
            pe$availableFluids[i] = 0;
            // The wide twins are only reachable through an open window, which this method closes below; cleared anyway so
            // that "the wide number mirrors the int one" stays true of the object and not only of the code paths.
            pe$availableItems[i] = 0L;
            pe$availableFluidsWide[i] = 0L;
        }
        pe$window = false;
        pe$windowCharged = false;
        pe$itemOverride = 0;
        pe$fluidOverride = 0;
        pe$capMultiplier = 0L;
        pe$refreshTicks = 0;
        pe$minPerSlot = -1;
        // Group codes are read the way the caps are: clamped on the way in, so neither a tag written by hand nor one from a
        // build with a different group count can point a slot at a group that does not exist. A missing or short array
        // leaves the remaining slots in group 0, which is the pre-grouping meaning of every slot.
        final int[] codes = aNBT.getIntArray(NBT_SLOT_CODES);
        for (int i = 0; i < pe$slotCount; i++) {
            pe$slotCodes[i] = pe$clampCode(i < codes.length ? codes[i] : 0);
        }
        pe$activeCode = pe$clampCode(aNBT.getInteger(NBT_ACTIVE_CODE));
        // Only a marked tag carries an override, and an out-of-range number is clamped exactly like a caller's would be.
        if (aNBT.getBoolean(NBT_CAP_OVERRIDE)) {
            if (aNBT.hasKey(NBT_ITEM_CAP)) {
                pe$itemOverride = GTHatchConfig.clampStockingCap(aNBT.getInteger(NBT_ITEM_CAP));
            }
            if (aNBT.hasKey(NBT_FLUID_CAP)) {
                pe$fluidOverride = GTHatchConfig.clampStockingCap(aNBT.getInteger(NBT_FLUID_CAP));
            }
            if (aNBT.hasKey(NBT_CAP_MULTIPLIER)) {
                pe$capMultiplier = GTHatchConfig.clampStockingMultiplier(aNBT.getLong(NBT_CAP_MULTIPLIER));
            }
        }
        // The two page settings are read whether or not the caps are overridden: they are written only when the page set
        // them, so their presence already says whose value it is.
        if (aNBT.hasKey(NBT_REFRESH_TICKS)) {
            pe$refreshTicks = GTHatchConfig.clampStockingRefresh(aNBT.getInteger(NBT_REFRESH_TICKS));
        }
        if (aNBT.hasKey(NBT_MIN_PER_SLOT)) {
            pe$minPerSlot = GTHatchConfig.clampStockingMin(aNBT.getInteger(NBT_MIN_PER_SLOT));
        }
        pe$refundItems = null;
        pe$refundFluids = null;
        pe$refundStalls = 0;
        pe$refundWaits = 0;
        final boolean legacy = !aNBT.hasKey(NBT_MARKERS) && aNBT.hasKey(NBT_BUFFER_ITEMS);
        pe$readItemMarkers(aNBT.getTagList(legacy ? NBT_BUFFER_ITEMS : NBT_MARKERS, 10), legacy);
        pe$readFluidMarkers(aNBT.getTagList(legacy ? NBT_BUFFER_FLUIDS : NBT_FLUID_MARKERS, 10), legacy);
        pe$readAutoFlags(aNBT);
        pe$readRefund(aNBT);
        if (legacy) {
            // The counts now live in pe$refundItems / pe$refundFluids and are paid back from the tick. Dropping the old keys
            // here is what makes the migration run once even if this tag were read twice: the second read sees a marker
            // format and finds no buffer left to migrate.
            aNBT.removeTag(NBT_BUFFER_ITEMS);
            aNBT.removeTag(NBT_BUFFER_FLUIDS);
        }
    }

    /**
     * Reads one half of the declarations. In the {@code legacy} case every entry is read twice over - the migration's first
     * two steps: the <b>type</b> (one item / one milli-bucket, i.e. the marker itself) goes into the slot, and the
     * <b>count</b> the buffer held goes to {@link #pe$refundItems} / {@link #pe$refundFluids} for {@link #pe$refund}.
     */
    private void pe$readItemMarkers(NBTTagList list, boolean legacy) {
        for (int k = 0; k < list.tagCount(); k++) {
            final NBTTagCompound entry = list.getCompoundTagAt(k);
            final int slot = entry.getInteger(NBT_SLOT);
            final ItemStack stack = ItemStack.loadItemStackFromNBT(entry.getCompoundTag(NBT_ITEM));
            if (stack == null || stack.stackSize <= 0) continue;
            if (legacy) {
                if (pe$refundItems == null) pe$refundItems = new ArrayList<>();
                pe$refundItems.add(stack);
            }
            if (slot < 0 || slot >= pe$slotCount) continue;
            final ItemStack marker = stack.copy();
            marker.stackSize = 1;
            mInventory[slot] = marker;
        }
    }

    private void pe$readFluidMarkers(NBTTagList list, boolean legacy) {
        for (int k = 0; k < list.tagCount(); k++) {
            final NBTTagCompound entry = list.getCompoundTagAt(k);
            final int slot = entry.getInteger(NBT_SLOT);
            final FluidStack fluid = FluidStack.loadFluidStackFromNBT(entry.getCompoundTag(NBT_FLUID));
            if (fluid == null || fluid.amount <= 0) continue;
            if (legacy) {
                if (pe$refundFluids == null) pe$refundFluids = new ArrayList<>();
                pe$refundFluids.add(fluid);
            }
            if (slot < 0 || slot >= pe$slotCount) continue;
            final FluidStack marker = fluid.copy();
            marker.amount = 1;
            pe$fluidMarkers[slot] = marker;
        }
    }

    /**
     * Reads the two automatic-declaration flag arrays ({@link #NBT_AUTO_ITEMS} / {@link #NBT_AUTO_FLUIDS}).
     *
     * <p>A tag that does not carry a key - anything written before the ghost rework, or by hand - derives the flag from the
     * slot itself: <b>occupied</b> reads as the player's own declaration, which the pass must leave alone, and <b>empty</b> as a
     * slot the pass may still fill. That is the conservative direction on the occupied half (a marker nobody can attribute is
     * treated as deliberate) and the useful one on the empty half (an old block starts declaring itself again one interval
     * after it is loaded).</p>
     */
    private void pe$readAutoFlags(NBTTagCompound aNBT) {
        final byte[] items = aNBT.getByteArray(NBT_AUTO_ITEMS);
        final byte[] fluids = aNBT.getByteArray(NBT_AUTO_FLUIDS);
        for (int i = 0; i < pe$slotCount; i++) {
            pe$autoItems[i] = i < items.length ? items[i] != 0 : mInventory[i] == null;
            pe$autoFluids[i] = i < fluids.length ? fluids[i] != 0 : pe$fluidMarkers[i] == null;
        }
    }

    /** The write half of {@link #pe$readAutoFlags}: one byte per slot, {@code 1} meaning "still automatic". */
    private static byte[] pe$pack(boolean[] flags) {
        final byte[] out = new byte[flags.length];
        for (int i = 0; i < flags.length; i++) out[i] = (byte) (flags[i] ? 1 : 0);
        return out;
    }

    /**
     * Reads the pay-back a previous save left pending ({@link #NBT_REFUND_ITEMS} / {@link #NBT_REFUND_FLUIDS}) and adds it
     * to whatever the migration of this same tag produced. The two cannot describe the same entry: a tag that still carries
     * a pay-back was written by this version, which always writes {@link #NBT_MARKERS} next to it, so {@code legacy} is
     * false for it.
     */
    private void pe$readRefund(NBTTagCompound aNBT) {
        final NBTTagList items = aNBT.getTagList(NBT_REFUND_ITEMS, 10);
        for (int k = 0; k < items.tagCount(); k++) {
            final ItemStack stack = ItemStack.loadItemStackFromNBT(items.getCompoundTagAt(k).getCompoundTag(NBT_ITEM));
            if (stack == null || stack.stackSize <= 0) continue;
            if (pe$refundItems == null) pe$refundItems = new ArrayList<>();
            pe$refundItems.add(stack);
        }
        final NBTTagList fluids = aNBT.getTagList(NBT_REFUND_FLUIDS, 10);
        for (int k = 0; k < fluids.tagCount(); k++) {
            final FluidStack stack = FluidStack.loadFluidStackFromNBT(
                fluids.getCompoundTagAt(k)
                    .getCompoundTag(NBT_FLUID));
            if (stack == null || stack.amount <= 0) continue;
            if (pe$refundFluids == null) pe$refundFluids = new ArrayList<>();
            pe$refundFluids.add(stack);
        }
    }
}
