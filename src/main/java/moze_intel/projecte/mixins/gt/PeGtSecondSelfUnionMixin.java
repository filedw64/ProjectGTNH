package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import javax.annotation.Nullable;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.enums.GTValues;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.ParallelHelper;
import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;
import moze_intel.projecte.integration.gt.GTHatchConfig;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PeBigParallel;
import moze_intel.projecte.integration.gt.PeSecondSelf;
import moze_intel.projecte.integration.gt.PeSecondSelfMergeMath;
import moze_intel.projecte.utils.PELogger;

/**
 * Role 29's one injection point: <b>the host's own recipe search is replaced by a single virtual recipe that runs the
 * recipe tables the second-self blocks of the same machine have claimed, in one progress</b>. Nothing else runs a recipe
 * for role 29 any more - there is no second executor on the block, no EU account of its own and no output delivery of its
 * own - so the union below is the only mechanism the role has, and the machine cannot reach one recipe along two paths
 * because there is only one machine searching.
 *
 * <p><b>What it hooks.</b> {@code ProcessingLogic.findRecipeMatches(RecipeMap)} is the single place where a recipe is
 * picked out of a {@code RecipeMap}: {@code MTEMultiBlockBase}'s own loop hands the logic one dual-input inventory at a
 * time ({@code setInputItems}/{@code setInputFluids} out of {@code IDualInputInventory#getItemInputs}, seen in the host's
 * bytecode), and GregTech then asks this method once per inventory. Hooking its {@code RETURN} therefore reaches every
 * inventory the machine holds - a manual slot, a stocking port, a cached pattern set - with the inputs of that inventory
 * already in {@code inputItems}/{@code inputFluids}, which is exactly the state a claimed map has to be matched
 * against.</p>
 *
 * <p><b>Why the extra match is a lazy {@code Stream} and why the guard is shaped the way it is.</b> The rows of a claimed
 * map are produced by calling this very method again under that map, and the call returns GregTech's own lazy stream; the
 * handler re-enters itself at that point. The busy flag is therefore raised around the call and dropped the moment the call
 * returns - <b>not</b> around the method and not around the consumption of the stream: the flag only has to stop the
 * re-entered handler from appending a second union, and the re-entry happens at the call, not later. Holding the flag for
 * the whole method (the shape the stocking hook used, with the swap-and-restore window) would leave it clear again while
 * the inner stream is still being consumed, and a second union reached from there would append the same tables again.</p>
 *
 * <p><b>Silent during the pattern cache build.</b> {@code tryCachePossibleRecipesFromPattern} matches once and stores the
 * result under a pattern slot; a set built there is later applied with the <i>pattern's</i> inputs, so a row contributed by
 * a sibling's claim would run a recipe nobody has. {@code AEMixinPlugin.pe$secondSelfCacheBuild} is set for exactly the
 * length of that build, and the check sits before the sibling lookup, so a machine without a role 29 block on it costs one
 * field read here and never reaches the list. See {@link #pe$skipPatternCache} for why a role 29 host never builds such a
 * set in the first place - this guard is the second line, not the first.</p>
 *
 * <p><b>Which maps a block may contribute.</b> Only the ones its own arbitration awarded it
 * ({@link PeSecondSelf#arbitrate}): two blocks claiming one map must add that map once, not twice, and a block that lost the
 * arbitration adds nothing. The same map reached twice through two winners is impossible by construction (one winner per
 * name), and an identity set still guards the list because the same {@code RecipeMap} can legitimately be named by two
 * different claims only if a name is duplicated - in which case the arbitration already picked one block for both.</p>
 *
 * <p><b>Why {@code findRecipeMatches} is a {@code @Shadow} and not a plain call.</b> It is {@code protected} in
 * {@code gregtech.api.logic} and this class lives in another package, so an unqualified call through a
 * {@code ProcessingLogic} reference does not compile; the shadow is the declaration that makes the call legal while keeping
 * GregTech's own implementation - subclasses' overrides included - the one that runs.</p>
 */
@Mixin(value = ProcessingLogic.class, remap = false)
public abstract class PeGtSecondSelfUnionMixin {

    /** {@code ProcessingLogic.java:38}, {@code protected IVoidable machine}; set once per machine through {@code setMachine}. */
    @Shadow protected IVoidable machine;
    @Shadow protected GTRecipe lastRecipe;
    @Shadow protected IDualInputInventoryWithPattern activeDualInv;
    @Shadow protected java.util.Map<IDualInputInventoryWithPattern, Set<GTRecipe>> dualInvWithPatternToRecipeCache;

    @Unique private List<RecipeMap<?>> pe$claimMaps;
    @Unique private List<Object> pe$claimState;
    @Unique private long pe$mergeStarted;
    @Unique private int pe$mergeSearches;
    @Unique private boolean pe$budgetActive;

    /** Refresh derived recipe caches before either native matching or cached-pattern playback can run. */
    @Inject(method = "process", at = @At("HEAD"), require = 1)
    private void pe$refreshClaimCaches(
        CallbackInfoReturnable<gregtech.api.recipe.check.CheckRecipeResult> cir) {
        if (!(machine instanceof MTEMultiBlockBase host)) return;
        final List<RecipeMap<?>> maps = pe$extraMaps(host, null);
        final List<Object> state = new ArrayList<>();
        state.add(host.getRecipeMap());
        for (MTEHatchProjectEBase hatch : PeBigParallel.pe$siblings(host)) {
            if (hatch == null || !hatch.isValid()) continue;
            state.add(hatch);
            state.add(hatch.pe$roleEnabled(HatchRole.SECOND_SELF_STACK));
            state.add(hatch.pe$secondSelfMapName());
            state.add(hatch.pe$secondSelfClaimRevision());
        }
        if (maps.equals(pe$claimMaps) && state.equals(pe$claimState)) return;
        if (pe$claimMaps != null || !maps.isEmpty()) {
            lastRecipe = null;
            activeDualInv = null;
            dualInvWithPatternToRecipeCache.clear();
            pe$mergedRecipe = null;
        }
        pe$claimMaps = maps;
        pe$claimState = state;
    }

    /** {@code ProcessingLogic.java:41}, the item inputs of the inventory being searched right now. */
    @Shadow protected ItemStack[] inputItems;

    /** {@code ProcessingLogic.java:42}, the fluid inputs of the inventory being searched right now. */
    @Shadow protected FluidStack[] inputFluids;

    /** {@code ProcessingLogic.java:40}; a locked logic takes its recipe from a {@code SingleRecipeCheck} and never asks this file. */
    @Shadow protected boolean isRecipeLocked;

    /** The match this file re-runs for every claimed map, declared rather than reimplemented - a copy of GT's body would lose every override. */
    @Shadow protected abstract Stream<GTRecipe> findRecipeMatches(@Nullable RecipeMap<?> map);

    /** Set while this file is re-running the method it is injected into, so the re-entered handler adds nothing. */
    @Unique private boolean pe$unionBusy;

    /**
     * The virtual recipe the last merge built, kept only so {@link #pe$clampParallel} can recognise it by identity.
     *
     * <p>Identity and not a flag on the recipe, because the recipe is GregTech's own class and role 29 must not have to
     * subclass it to be recognised. It pins one recipe (and its arrays) per machine until the next merge, which is the same
     * order of memory GregTech itself keeps in {@code lastRecipe}.</p>
     */
    @Unique private GTRecipe pe$mergedRecipe;

    /**
     * The state of the last merge diagnosis this logic reported, {@code conclusion/extras/members}: the log is a state and
     * not a call tracer, so a machine whose answer has not moved says it once.
     *
     * <p>{@link #pe$mergeLogAt} is the other half of the same rule and the hard ceiling - one line per machine per second.
     * One recipe check reaches several exits (the re-entered handler once per claimed table, then the answer of the outer
     * call), and a state flickering between two answers would otherwise speak on every check. A line the window drops is
     * not lost: the state stays different from {@code pe$mergeLogState} and is written as soon as the second has passed.</p>
     *
     * <p>Both fields are per logic instance, i.e. per machine, and are written only while {@code debug} is on. Nothing
     * reads them for a decision.</p>
     */
    @Unique private String pe$mergeLogState;

    @Unique private long pe$mergeLogAt;

    /**
     * How many rotated searches the merge in flight spent, written by {@link #pe$memberOf} and by the top-up's
     * {@link #pe$freshMatch} and read only by {@link #pe$logMerge} - the number that tells a report whether the per-item
     * retry was needed or not even tried. The top-up counts here because it pays for the same retry on the same merge; with
     * the top-up off ({@code secondSelfSameTableMembers == 1}) this counter is written by {@code pe$memberOf} alone, i.e.
     * exactly as it was.
     */
    @Unique private int pe$mergeTries;

    /** {@link #pe$logMerge}'s {@code own} code for "this exit never searched the host's own table". */
    private static final int PE_OWN_UNKNOWN = -1;

    /** {@link #pe$logMerge}'s {@code own} code for "the host's own table threw while it was being searched". */
    private static final int PE_OWN_ERROR = -2;

    /**
     * How many rows of the host's own table {@link #pe$ownProbe} reads for the refusal line: the two counts it feeds
     * separate "no row at all" from "rows that every one of them failed the usable test", and a table longer than this
     * reports the cap instead of being walked to its end for a log line.
     */
    private static final int PE_OWN_PROBE_LIMIT = 8;

    /**
     * How many searches one claimed table may cost, the plain one included: a view of <i>N</i> stacks is asked
     * {@code min(N, this)} times, so an outsized inventory cannot turn one recipe check into a quadratic scan.
     */
    private static final int PE_REORDER_TRIES = 8;

    /**
     * Builds the virtual recipe for every claimed map of this machine's siblings, or falls back to appending their rows.
     *
     * <p>The first statement is the recursion guard, the second the {@code null} check on the value GregTech returned, the
     * third the cache-build marker, and the {@code instanceof} comes fourth: an ordinary machine of another mod pays one
     * boolean read, one return-value read, one weak-set lookup and one type test, and its stream is handed back untouched
     * (never cancelled, never re-wrapped) so nothing about it changes.</p>
     *
     * <p><b>Why the fallback is the append, bit for bit.</b> A merge is a bigger claim than an append - it decides the
     * whole match - so every case that cannot be answered exactly falls back to the pre-merge behaviour: no claimed map at
     * all ({@code extra.isEmpty()} returns before anything is built, so the native stream is not even wrapped), a locked
     * logic (its recipe comes from the single-recipe check instead), a member that is not independently satisfiable, one
     * member too few, a special-slot member, an EU/t that {@code mEUt} cannot hold, or a duration the weighting cannot
     * produce. The last statement of this method is then textually the append that ran before this file learned to
     * merge.</p>
     *
     * <p><b>Why the single recipes still follow the merged one.</b> The merged recipe is offered first and GregTech stops at
     * the first recipe that consumes its inputs ({@code ProcessingLogic.process}, the {@code successfullyConsumedInputs}
     * return), so a successful merge is one progress for all tables. On the failure path nothing has been consumed yet -
     * {@code validateAndCalculateRecipe} answers {@code successfullyConsumedInputs == false} for every non-applied recipe -
     * so the tail is reached exactly when the merge could not run, and the machine behaves as it does today.</p>
     *
     * <p><b>Why every exit speaks.</b> A merge that does not happen looks, from the outside, exactly like a merge that was
     * never implemented: the tables simply run one after another and the product does not double. Each exit above therefore
     * reports itself through {@link #pe$logMerge} while {@code debug} is on - the conditions, their order and every return
     * value are the ones that were here, and with the gate off the whole diagnosis is one field read per call.</p>
     */
    @Inject(method = "findRecipeMatches", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$unionMatch(@Nullable RecipeMap<?> map, CallbackInfoReturnable<Stream<GTRecipe>> cir) {
        if (pe$unionBusy) {
            pe$logMerge("busy", 0, 0, null, PE_OWN_UNKNOWN, null);
            return;
        }
        // Only now, so a re-entered call cannot zero the count of the merge that called it.
        pe$mergeTries = 0;
        final Stream<GTRecipe> nativeOut = cir.getReturnValue();
        if (nativeOut == null || map == null) {
            pe$logMerge("no-stream", 0, 0, null, PE_OWN_UNKNOWN, null);
            return;
        }
        // The pattern cache build window must stay single-table, or a hatch's patterns would match other maps.
        if (AEMixinPlugin.pe$secondSelfCacheBuild(this)) {
            pe$logMerge("cache-window", 0, 0, null, PE_OWN_UNKNOWN, null);
            return;
        }
        if (!(machine instanceof MTEMultiBlockBase host)) {
            pe$logMerge("not-multiblock", 0, 0, null, PE_OWN_UNKNOWN, null);
            return;
        }
        final List<RecipeMap<?>> extra = pe$extraMaps(host, map);
        if (extra.isEmpty()) {
            pe$logMerge("no-extra-tables", 0, 0, null, PE_OWN_UNKNOWN, pe$extraText(extra, null));
            return;
        }
        if (!isRecipeLocked) {
            final GTRecipe merged;
            pe$mergeStarted = System.nanoTime();
            pe$mergeSearches = 0;
            pe$budgetActive = true;
            try {
                final GTRecipe candidate = pe$merge(host, map, extra);
                merged = PeSecondSelf.withinSearchBudget(pe$mergeStarted, System.nanoTime(),
                    Math.max(0, pe$mergeSearches - 1)) ? candidate : null;
            } finally {
                pe$budgetActive = false;
            }
            if (merged != null) {
                cir.setReturnValue(
                    Stream.concat(
                        Stream.of(merged),
                        Stream.concat(nativeOut, extra.stream().flatMap(this::pe$guardedMatch))));
                return;
            }
        } else {
            // GregTech's own answer for a locked logic: no merge is built, and the line reports the exit as it stands.
            pe$logMerge("locked", extra.size(), 0, null, PE_OWN_UNKNOWN, pe$extraText(extra, null));
        }
        cir.setReturnValue(Stream.concat(nativeOut, extra.stream().flatMap(this::pe$guardedMatch)));
    }

    /**
     * One line of merge diagnosis when {@code debug} is on: which exit this search took, and the numbers that decided it.
     *
     * <p><b>The line.</b> {@code [PEHatch] merge: <conclusion> | at=<x>/<y>/<z> | extras= members= viewItems= viewFluids=
     * own= extra= eu= dur=}, one shape for every conclusion, so a report can be grepped by {@code [PEHatch] merge:} and
     * read by {@code conclusion}. {@code at} is the position of the machine this logic searches for, in the {@code x/y/z}
     * shape the {@code [PEOut] attach} line already uses, and {@code ?} when the logic holds no multiblock or its base tile
     * is gone ({@link #pe$atText}). A log in which several machines search at the same moment cannot otherwise say which
     * line belongs to which machine, and the position is deliberately not part of the state below: a machine does not
     * move. {@code extras} is how many tables {@link #pe$extraMaps} answered - {@code 0} on every exit that
     * returns before that call, where the conclusion itself ({@code busy}, {@code no-stream}, {@code cache-window},
     * {@code not-multiblock}) is what says why it was not counted. {@code members} counts the member recipes that really
     * matched, so {@code too-few-members} covers both "fewer than two" and "one table had nothing to contribute", and the
     * count against {@code extras + 1} tells the two apart. {@code viewItems}/{@code viewFluids} are the lengths of the
     * two arrays this search is looking at - the point of the line: material sitting in two different input views of one
     * search cannot be merged, and only these numbers separate that from a merge lost for any other reason.
     * {@code eu}/{@code dur} are the merged recipe's own numbers, {@code -} whenever nothing was merged.
     * {@code tries} is how many rotated searches {@link #pe$memberOf} spent on this merge (see there): {@code 0} means the
     * first stack of the view was enough for every claimed table, which is what the search always did before the retry
     * existed, and a number up to {@code PE_REORDER_TRIES - 1} means a claimed table was only reached at that pivot. It is
     * the trailing segment of the line and is added nowhere else, so every field written before it keeps its place, and it
     * is deliberately not part of the state above: the throttle must not start speaking because a pivot moved.</p>
     *
     * <p><b>Which table answered what.</b> {@code own} is what the search of this call's own table - the {@code map}
     * GregTech asked about - put into the merge, and {@code extra} the same for every claimed table, in the order
     * {@link #pe$extraMaps} returned them and named by {@code RecipeMap.unlocalizedName}
     * ({@code own=1 extra=[gt.recipe.blast_furnace:1, gt.recipe.furnace:0]}). A count is what the collecting loop of
     * {@link #pe$merge} actually took out of that table - {@code 1} for the table that contributed the member, {@code 0}
     * for one that contributed none, so {@code own} plus the counts of {@code extra} is exactly {@code members} while
     * {@code ownFallback} is {@code -} - and short of it by exactly one when a fallback table is named, because that member
     * is the one {@link #pe$fallbackBase} took out of a table {@code own} does not count. It is
     * deliberately not "how many rows this table holds": the loop stops at the first usable row ({@code findFirst}), so
     * counting rows would mean walking a table nobody otherwise walks, and this line is built out of numbers the merge had
     * already computed. The pair is what the totals cannot answer - {@code extras=1 members=1} is either "the host's own
     * table 0, the claimed table 1" or the reverse, and only {@code own}/{@code extra} say which. A table the loop never
     * reached is written {@code name:skip} (it was not searched, so nothing is claimed about it), a table whose search
     * threw {@code name:err} - written before the throw is passed on - and either text is {@code -} on an exit that never
     * looked at a table at all.</p>
     *
     * <p><b>What {@code ownMap}/{@code ownRaw}/{@code ownFiltered} add.</b> {@code own=0} says only that
     * {@link #pe$memberOf} took nothing out of the host's own table, and several very different facts answer that the same
     * way: <em>which</em> table was searched at all (a machine offering several tables searches only the one its mode
     * selects), the table holding no row for this view, or the table holding rows that every one of them failed
     * {@link #pe$usableMember} - a {@code maxParallelCalculatedByInputs} below one, a special-slot row, a row a previous
     * merge owns. The three fields separate them ({@code ownMap=gt.recipe.blast_furnace} against
     * {@code gt.recipe.furnace}, {@code ownRaw=0} against {@code ownRaw=5 ownFiltered=0}), they are written on that one
     * exit and nowhere else, and both counts stop at
     * {@link #PE_OWN_PROBE_LIMIT} rows. {@link #pe$ownProbe} is where those three fields come from, including what keeps
     * the main search out of them. Because the very {@code findFirst} that refused this table took the first row passing
     * that filter, a non-zero {@code ownFiltered} here means the table changed under the search or a row threw, so the
     * number doubles as a check on the filter itself. The three are part of the state below, because a table whose rows
     * moved while the totals stood still is a different fact about the same line.</p>
     *
     * <p><b>Why a state and not a counter.</b> A second-self host searches on every recipe check; a call tracer would
     * bury the log. The answer moves only when the machine moves (a table claimed, a member stopped matching, the EU
     * budget crossed), and that is when the line is worth writing. {@code own}/{@code extra} are part of that state: a
     * table whose content moved while the totals stood still (one row stopped matching, another started) speaks again
     * because its count moved. The gate is read first, so with {@code debug} off this costs one field read per exit and
     * no allocation at all - {@link #pe$extraText} answers {@code null} before it builds anything.</p>
     */
    @Unique private void pe$logMerge(String conclusion, int extras, int members, @Nullable GTRecipe merged, int own,
        @Nullable String extraText) {
        pe$logMerge(conclusion, extras, members, merged, own, extraText, null);
    }

    /**
     * The same line carrying {@link #pe$ownProbe}'s {@code ownMap}/{@code ownRaw}/{@code ownFiltered} - written by the one
     * exit that can report them, which is why the overload above still exists for every other exit.
     */
    @Unique private void pe$logMerge(String conclusion, int extras, int members, @Nullable GTRecipe merged, int own,
        @Nullable String extraText, @Nullable String ownProbe) {
        pe$logMerge(conclusion, extras, members, merged, own, extraText, ownProbe, null);
    }

    /**
     * The same line with its one new trailing segment, {@code ownFallback=<table>}: which of the host's <i>other</i> tables
     * supplied the base member when the host's own table had none ({@link #pe$fallbackBase}), or {@code -} when the own
     * table answered and on every exit that never looked at a second table.
     *
     * <p>It is written after {@code | tries=} and nowhere else, so every field an older build wrote keeps both its order and
     * its text - only a segment is appended. The table arrives as the map itself rather than as text, so the name is read
     * once per line that is really built, i.e. behind the gate this method starts with.</p>
     *
     * <p>The exits that never ran the top-up - and the {@code member-error} lines, which are written about a throw and not
     * about members - reach this overload: it passes {@code null} down, so their line still carries the segment as
     * {@code | topup=-} and no line of this file is ever written without it.</p>
     */
    @Unique private void pe$logMerge(String conclusion, int extras, int members, @Nullable GTRecipe merged, int own,
        @Nullable String extraText, @Nullable String ownProbe, @Nullable RecipeMap<?> ownFallback) {
        pe$logMerge(conclusion, extras, members, merged, own, extraText, ownProbe, ownFallback, null);
    }

    /**
     * The same line with the one segment {@link #pe$topUp} adds, {@code | topup=<table>:<count>[, <table>:<count>]} - which
     * table fed the same-table top-up and how many members it really added - or {@code | topup=-} when no table did.
     *
     * <p><b>Why the segment is appended here and not in the fields above.</b> Every field an older build wrote keeps its
     * order and its text, so a log written by an older build still reads by the same offsets; only a segment is added at
     * the very end, after {@code | ownFallback=}. The token list is built by {@link #pe$topUp} - and only while
     * {@code debug} is on - so the names are read there, once per table that really fed a member, which is also why the
     * segment text is assembled by {@link #pe$topupSegment} rather than by string concatenation in this method: that keeps
     * this method's own constant list (the one the bytecode assertions read) byte for byte what it was.</p>
     *
     * <p>{@code topup} is part of the throttle state, because a merge whose top-up moved while the counts stood still (two
     * tables exchanging a member) is a different fact about the same line.</p>
     */
    @Unique private void pe$logMerge(String conclusion, int extras, int members, @Nullable GTRecipe merged, int own,
        @Nullable String extraText, @Nullable String ownProbe, @Nullable RecipeMap<?> ownFallback,
        @Nullable List<String> topped) {
        if (!GTHatchConfig.debug()) return;
        final String ownText = own == PE_OWN_UNKNOWN ? "-" : own == PE_OWN_ERROR ? "err" : String.valueOf(own);
        final String extraList = extraText == null ? "-" : extraText;
        final String fallbackText = ownFallback == null ? "-" : pe$tableName(ownFallback);
        final String topupText = pe$topupSegment(topped);
        final String state = conclusion + '/' + extras + '/' + members + '/' + ownText + '/' + extraList
            + (ownProbe == null ? "" : "/" + ownProbe) + '/' + fallbackText + topupText;
        if (state.equals(pe$mergeLogState)) return;
        final long now = System.currentTimeMillis();
        if (now - pe$mergeLogAt < 1000L) return;
        pe$mergeLogState = state;
        pe$mergeLogAt = now;
        PELogger.logInfo(
            "[PEHatch] merge: " + conclusion
                + " | at=" + pe$atText()
                + " | extras=" + extras
                + " members=" + members
                + " viewItems=" + (inputItems == null ? 0 : inputItems.length)
                + " viewFluids=" + (inputFluids == null ? 0 : inputFluids.length)
                + " own=" + ownText
                + (ownProbe == null ? "" : " " + ownProbe)
                + " extra=" + extraList
                + " eu=" + (merged == null ? "-" : String.valueOf(merged.mEUt))
                + " dur=" + (merged == null ? "-" : String.valueOf(merged.mDuration))
                + " | tries=" + pe$mergeTries
                + " | ownFallback=" + fallbackText
                + topupText);
    }

    /**
     * The position of the machine this logic searches for, {@code x/y/z}, or {@code "?"} when there is none to name - the
     * field that lets a log in which several machines search at once say which line is whose.
     *
     * <p>Read from the multiblock's own base tile ({@code MTEMultiBlockBase#getBaseMetaTileEntity()}, then
     * {@code getXCoord}/{@code getYCoord}/{@code getZCoord}), the same three reads {@code HatchRoles.pe$debugOutput} prints
     * for an attach. {@code machine} is an {@code IVoidable}, so only a multiblock answers a position at all: a logic whose
     * machine is a single block, or has lost its tile, says {@code ?} rather than a coordinate that belongs to nobody.</p>
     *
     * <p>Guarded as a whole and evaluated after the throttle has already let the line through, so a machine moving does not
     * speak and a dropped line costs nothing. A diagnostic must not be able to change what the search is told.</p>
     */
    @Unique private String pe$atText() {
        try {
            if (machine instanceof MTEMultiBlockBase host) {
                final IGregTechTileEntity base = host.getBaseMetaTileEntity();
                if (base != null) return base.getXCoord() + "/" + base.getYCoord() + "/" + base.getZCoord();
            }
        } catch (Throwable ignored) {
            // A diagnostic must never be able to change what the search is told.
        }
        return "?";
    }

    /**
     * The facts about the {@code own=0} refusal that the totals cannot carry: <b>which</b> table the host searched
     * ({@code ownMap}, the name {@link #pe$tableName} reads, {@code ?} for a map that names nothing), how many rows that
     * table answers for this view ({@code ownRaw}) and how many of those pass {@link #pe$usableMember}
     * ({@code ownFiltered}), each counted up to {@link #PE_OWN_PROBE_LIMIT} rows.
     *
     * <p><b>Why the name is worth a field.</b> A multiblock can offer several tables and search only the one its mode
     * currently selects ({@code getRecipeMap()} against {@code getAvailableRecipeMaps()}), so "the host's own table had no
     * row" is not a fact about the material until the table is named: a machine switched to blast furnaces while holding
     * furnace-only material reads {@code ownMap=gt.recipe.blast_furnace ownRaw=0}, and the refusal is then a mode, not a
     * recipe gap. The name is one field read of the map, taken on this exit only.
     *
     * <p><b>Why it cannot move the merge.</b> It is called from one place - the {@code ownMember == false} branch of
     * {@link #pe$merge}, and only when no other table of the host answered either, i.e. exactly the exit that used to refuse
     * there - so it runs only after {@link #pe$memberOf} has already answered {@code false}, and it takes a stream of
     * its own through {@link #pe$guardedMatch} instead of the one {@code findFirst} consumed. The {@code filter}/{@code
     * findFirst} statement of {@code pe$memberOf} is therefore the one it always was, no table is searched before the
     * decision, and nothing here writes to {@code out}, to {@code pe$mergedRecipe} or to any GregTech state: the counts are
     * read out of a fresh stream and dropped. The walk stops at {@link #PE_OWN_PROBE_LIMIT} rows, so the price is a
     * handful of rows of a table that has just answered "nothing usable", and a throw is folded into the text rather than
     * passed on - the search that reads the answer has already returned by then.</p>
     *
     * <p>{@code null} while {@code debug} is off: one static field read per call, no stream and no allocation, because
     * this whole diagnosis is invisible with the gate closed.</p>
     */
    @Unique @Nullable private String pe$ownProbe(RecipeMap<?> own) {
        if (!GTHatchConfig.debug()) return null;
        final String name = "ownMap=" + pe$tableName(own);
        int raw = 0;
        int usable = 0;
        try {
            final Iterator<GTRecipe> rows = pe$guardedMatch(own).iterator();
            while (raw < PE_OWN_PROBE_LIMIT && rows.hasNext()) {
                final GTRecipe row = rows.next();
                raw++;
                if (pe$usableMember(row)) usable++;
            }
        } catch (RuntimeException | Error e) {
            // The name survives a search that threw: it is the one fact that does not depend on consuming a stream.
            return name + " ownRaw=err ownFiltered=err";
        }
        return name + " ownRaw=" + raw + " ownFiltered=" + usable;
    }

    /**
     * The name a table is reported by, {@code RecipeMap.unlocalizedName} ({@code gt.recipe.blast_furnace} in the log's
     * example line), or {@code "?"} for a table that answers none. A read of a field the map already carries, not a
     * lookup, and it happens only while a line is being built.
     */
    @Unique private static String pe$tableName(@Nullable RecipeMap<?> map) {
        try {
            final String name = map == null ? null : map.unlocalizedName;
            return name == null || name.isEmpty() ? "?" : name;
        } catch (RuntimeException | Error e) {
            return "?";
        }
    }

    /**
     * The {@code extra=[...]} text of {@code maps}, one token per table in the order {@link #pe$extraMaps} returned them:
     * {@code name:1} or {@code name:0} as the collecting loop of {@link #pe$merge} found it, and {@code name:skip} for
     * every table {@code reached} does not cover, i.e. one the loop never got to.
     *
     * <p>{@code null} while {@code debug} is off, so a search with the gate off builds neither the text nor the tokens for
     * a line nobody writes: the {@code reached} list is left {@code null} on that path too.</p>
     */
    @Unique private static String pe$extraText(List<RecipeMap<?>> maps, @Nullable List<String> reached) {
        if (!GTHatchConfig.debug()) return null;
        final StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < maps.size(); i++) {
            if (i > 0) out.append(", ");
            if (reached != null && i < reached.size()) {
                out.append(reached.get(i));
            } else {
                out.append(pe$tableName(maps.get(i))).append(":skip");
            }
        }
        return out.append(']').toString();
    }

    /**
     * The trailing {@code | topup=...} segment of a merge line: {@code name:count} per table that fed the same-table
     * top-up, in the order {@link #pe$topUp} asked them, comma separated; {@code | topup=-} when no table added a member.
     *
     * <p>The segment is built here - with its own separator and its own {@code -} - and never inside the method that
     * writes the line, so that method's constant list stays exactly the fields it always wrote (the
     * {@code SecondSelfUnionDiagnosticsTest} assertions read it) while the line grows one trailing segment, appended last
     * like {@code ownFallback} before it.</p>
     *
     * <p>A list rather than one name, because the top-up asks every table and more than one of them can answer; the
     * one-table case - the shape the report asks for - is therefore still {@code topup=gt.recipe.furnace:1}. A token is
     * only ever written for a table that added at least one member, so {@code topup=-} really means "nothing was added"
     * and not "the top-up did not run".</p>
     */
    @Unique private static String pe$topupSegment(@Nullable List<String> tokens) {
        final StringBuilder out = new StringBuilder(" | topup=");
        if (tokens == null || tokens.isEmpty()) return out.append('-').toString();
        for (int i = 0; i < tokens.size(); i++) {
            if (i > 0) out.append(", ");
            out.append(tokens.get(i));
        }
        return out.toString();
    }

    /**
     * Pins the parallel count of a merged recipe to one, so the content the merge multiplied is not multiplied again.
     *
     * <p>A merged recipe already carries every member's own amounts added together, so "one parallel" is what one batch of
     * the union costs; GregTech's parallel count is meant for a recipe that runs <i>N</i> identical batches and would scale
     * the merged content instead. The clamp is written as a {@code RETURN} on GregTech's own factory rather than as an
     * {@code @Overwrite}: the stock body stays the one that runs, every setting it applies is kept, and only the one number
     * this feature owns is replaced.</p>
     *
     * <p>Any other recipe - including every recipe of a machine without role 29 - is left exactly as GregTech built it,
     * because the identity test is the last merged instance and nothing else can be equal to it.</p>
     */
    @Inject(method = "createParallelHelper", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$clampParallel(GTRecipe recipe, CallbackInfoReturnable<ParallelHelper> cir) {
        if (recipe == null || recipe != pe$mergedRecipe) return;
        final ParallelHelper helper = cir.getReturnValue();
        if (helper == null) return;
        cir.setReturnValue(helper.setMaxParallel(1));
    }

    /**
     * <b>Role 29's host never builds the per-pattern recipe cache.</b> A set built by
     * {@code tryCachePossibleRecipesFromPattern} is replayed by {@code ProcessingLogic.process()} through the
     * {@code activeDualInv} branch, which reads the stored recipes directly and never calls {@code findRecipeMatches} - so
     * while a pattern-owned inventory has a cached set, the union above is not consulted at all and the merged recipe can
     * never be offered. Answering "this inventory is not cacheable" here is what keeps the host on the ordinary
     * search path.
     *
     * <p><b>What this changes and what it does not.</b> It is the only writer of {@code activeDualInv}, so skipping it
     * leaves that field {@code null} for every call and the branch above unreachable - no other code reads either the field
     * or the map. The samples themselves are untouched: what a pattern <i>is</i>, which items a slot extracts and what a
     * recipe consumes all come from {@code MTEHatchCraftingInputME}, not from this cache, and GregTech's own matching of
     * {@code slot.getItemInputs()} against the map is the path every machine without a pattern port already runs. The price
     * is the one the feature accepts: a role 29 host searches its map once per slot per recipe check instead of reusing a
     * set, and a slot whose extracted contents are only part of the pattern now answers "no recipe" for this check instead
     * of a cached recipe that could not have been consumed either.</p>
     *
     * <p>Nothing outside a role 29 host reaches the {@code true} below: a machine whose siblings claim no table keeps the
     * cache it has today, which is every machine in the pack that has no second-self block on it.</p>
     */
    @Inject(method = "tryCachePossibleRecipesFromPattern", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$skipPatternCache(IDualInputInventoryWithPattern inv, CallbackInfoReturnable<Boolean> cir) {
        if (pe$unionBusy) return;
        if (!(machine instanceof MTEMultiBlockBase host)) return;
        if (pe$extraMaps(host, null).isEmpty()) return;
        // "true" is GregTech's own word for "do not cache this inventory": the caller then searches as it always does.
        cir.setReturnValue(Boolean.TRUE);
    }

    /**
     * Runs GregTech's own match for {@code m} with the inputs the machine currently holds, and adds nothing itself.
     *
     * <p>The flag covers the call and only the call: the inner call's own {@code RETURN} handler is what it has to silence,
     * and that handler runs while the call is on the stack. The stream handed back is GregTech's, unevaluated, and is
     * consumed later by whoever consumes the outer union - at which point this method is not on the stack at all, which is
     * the property that keeps the union from expanding again.</p>
     */
    @Unique private Stream<GTRecipe> pe$guardedMatch(RecipeMap<?> m) {
        if (pe$budgetActive && !PeSecondSelf.withinSearchBudget(
            pe$mergeStarted, System.nanoTime(), pe$mergeSearches++)) return Stream.empty();
        pe$unionBusy = true;
        try {
            final Stream<GTRecipe> matches = findRecipeMatches(m);
            if (!pe$budgetActive) return matches;
            // Check between rows as well as searches. A single backend call itself cannot be interrupted safely.
            return matches.limit(256).filter(recipe -> PeSecondSelf.withinSearchBudget(
                pe$mergeStarted, System.nanoTime(), Math.max(0, pe$mergeSearches - 1)));
        } finally {
            pe$unionBusy = false;
        }
    }

    /**
     * The claimed maps of this machine's siblings, in sibling order, without the map {@code own} (or without any map when
     * {@code own} is {@code null}), without duplicates, and only while the claim won its arbitration.
     *
     * <p>A block whose role 29 row is off holds no claim the machine may use, and a block that lost the arbitration for its
     * name must not add a table the winner already adds - the same rule {@link PeSecondSelf#arbitrate} answers for the
     * panel, read here on the one path that turns a claim into recipes. An unclaimed block contributes nothing because
     * {@code pe$claimedRecipeMap()} answers {@code null} for it (it also answers {@code null} for the map the host itself is
     * switched to, so a claim can never be the host's own table).</p>
     *
     * <p>{@code own} is {@code null} on the cache question, where the answer wanted is "does this machine have any claimed
     * table at all", and the map being searched on the match path, where a claim equal to it must not be added twice.</p>
     */
    @Unique private static List<RecipeMap<?>> pe$extraMaps(MTEMultiBlockBase host, @Nullable RecipeMap<?> own) {
        final List<MTEHatchProjectEBase> sib = PeBigParallel.pe$siblings(host);
        if (sib == null || sib.isEmpty()) return Collections.emptyList();
        final List<RecipeMap<?>> out = new ArrayList<>(sib.size());
        final Set<RecipeMap<?>> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (MTEHatchProjectEBase h : sib) {
            if (h == null || !h.pe$roleEnabled(HatchRole.SECOND_SELF_STACK)) continue;
            final RecipeMap<?> claimed = h.pe$claimedRecipeMap();
            if (claimed == null || claimed == own) continue;
            if (PeSecondSelf.arbitrate(sib, h.pe$secondSelfMapName()) != h) continue;
            if (seen.add(claimed)) out.add(claimed);
        }
        return out;
    }

    /**
     * Builds the virtual recipe out of the host's own table and every claimed table, or answers {@code null} when this
     * machine's inputs cannot be described as one recipe.
     *
     * <p>A claimed table is asked again with another stack of the view in front when its plain search finds nothing, which
     * is what a backend reading only {@code items[0]} needs and the host's own table is deliberately spared (see
     * {@link #pe$memberOf} for the window, the cap and the restore).</p>
     *
     * <p>Members are taken the way GregTech takes a match: the first recipe of the table that the machine's current inputs
     * can actually run for one parallel ({@code maxParallelCalculatedByInputs}, the same call GregTech's cached-pattern path
     * makes, see {@code ProcessingLogic.process}). That second test is what keeps the merge honest - two recipes that each
     * match on their own may still compete for the same stack, and their sum then has nothing to consume.</p>
     *
     * <p>Its three refusals and its one success report through {@link #pe$logMerge}: {@code too-few-members} for a table
     * that contributed nothing or a group below two, {@code eu-overflow} for a sum {@link #pe$combined} refuses to build,
     * {@code merged} for the recipe that goes out, {@code member-error} for a table whose search threw (the exception is
     * rethrown untouched, the line is the only thing added). The statements that decide any of them are unchanged.</p>
     *
     * <p><b>Where {@code own}/{@code extra} come from.</b> The loop below already asks every table for its one member, so
     * the count reported for a table is what the member list grew by, read right after that table's own call: no table is
     * searched a second time and no stream is walked past the {@code findFirst} it already ran. {@code own} is the size
     * after the host's own table and each {@code extra} entry is the difference the loop's own step produced, which is why
     * {@code own} plus those differences is exactly {@code members}. A table the loop never reaches is not added to
     * {@code reached} and {@link #pe$extraText} prints it as {@code :skip}; a table whose search throws is written
     * {@code :err} before the throw is passed on.</p>
     *
     * <p>The {@code !ownMember} branch is also the only one that reports {@link #pe$ownProbe}'s three fields, and it takes
     * them without asking the loop for anything: the probe is a search of its own, taken after {@code pe$memberOf} has
     * answered, so the {@code filter}/{@code findFirst} statement that decided this branch is the same one it was before the
     * fields existed. It runs on the one condition it always ran on - the own table answered nothing <i>and</i> no other
     * table of the host did either - and the text is then handed to whichever line this merge ends on, because that exit is
     * no longer a place that returns (see the next paragraph).</p>
     *
     * <p><b>When the own table has nothing, the base member is looked for elsewhere.</b> {@code ownMember == false} is not a
     * refusal by itself: the machine may run several tables ({@code getAvailableRecipeMaps}) and its mode's table is only the
     * one the machine is <i>switched to</i>. {@link #pe$fallbackBase} therefore tries the host's other tables - never
     * {@code own} again, never a table the claimed loop is about to search - and the first member it finds becomes the base
     * member, after which this method's flow is the one it always was. The own table itself is searched exactly once on
     * every path, and the line names the substituting table as {@code ownFallback}.</p>
     *
     * <p><b>A failed own search does not end the merge here any more.</b> It used to {@code return} the moment
     * {@code pe$fallbackBase} answered {@code null}, i.e. before a single claimed table had been searched - the reported
     * diagnosis <code>own=0 ownFallback=- extra=[gt.recipe.furnace:skip]</code> is exactly that path, and it made the
     * simplest real case unreachable: a machine whose mode selects the blast furnace holding furnace material, with the
     * furnace table claimed by a sibling. The claimed tables are searched on that path now, and the refusal moves down to
     * the one {@code members.size() < 2} test every other path already ends on - after the claimed loop, after the top-up,
     * and therefore with the counts the line reports instead of with a {@code :skip} for tables nobody asked. A group
     * below two is still refused, with the same conclusion; the one case that stops being refused is the case this phase
     * exists for - a second recipe of a table (of the claimed table itself, or of the own table once the top-up below found
     * one) that makes the group two.</p>
     *
     * <p><b>The top-up, and why it may only add.</b> One member per table is what the collecting loop takes - it stops at
     * {@code findFirst} - so a view one table can serve in two different ways reaches this point with only one of them.
     * {@link #pe$topUp} therefore asks every table (own first, then each claimed one) again, on a view the collected members'
     * own consumption has been taken out of, for up to {@link GTHatchConfig#secondSelfSameTableMembers()} members of that
     * table. Two properties keep that from being a second, sloppier merge: the remaining view is a copy and is only ever
     * debited locally ({@link #pe$remainingItems}), and a candidate must be new by content ({@link #pe$sameSignature}), so
     * one recipe can never be counted twice. And because a top-up member is the only thing that can make
     * {@link #pe$combined} refuse a group the collecting phase could have merged, the members it added are dropped again
     * when the sum turns out to be unbuildable - the merge the tables had without them is rebuilt and offered as before.
     * At {@code secondSelfSameTableMembers == 1} none of this runs: {@code want > 1} is false, no view is copied, no table
     * is searched a second time, and the members, the arithmetic and the line are the ones this file produced before.</p>
     */
    @Unique private GTRecipe pe$merge(MTEMultiBlockBase host, RecipeMap<?> own, List<RecipeMap<?>> extra) {
        final List<GTRecipe> members = new ArrayList<>(extra.size() + 1);
        // One token per table, filled by the loop below; not even allocated while the gate is off.
        final List<String> reached = GTHatchConfig.debug() ? new ArrayList<>(extra.size()) : null;
        // One token per table the top-up really fed, filled by it alone; not even allocated while the gate is off.
        final List<String> topped = GTHatchConfig.debug() ? new ArrayList<>(extra.size() + 1) : null;
        final boolean ownMember;
        try {
            // The host's own table is searched exactly once, on the view as it is: nothing about its answer may move.
            ownMember = pe$memberOf(members, own, false);
        } catch (RuntimeException | Error e) {
            pe$logMerge("member-error", extra.size(), 0, null, PE_OWN_ERROR, pe$extraText(extra, reached));
            throw e;
        }
        // A machine that runs several tables keeps running them when its mode's table has no row for this view
        // (getAvailableRecipeMaps), so the base member may come from one of the others; own is never searched twice.
        RecipeMap<?> ownFallback = null;
        // The own=0 refusal's three fields, taken on the branch that can report them and handed to the line this merge
        // ends on: the refusal itself now sits after the claimed tables and the top-up (see this method's documentation).
        String ownProbe = null;
        if (!ownMember) {
            try {
                ownFallback = pe$fallbackBase(members, host, own, extra);
            } catch (RuntimeException | Error e) {
                pe$logMerge("member-error", extra.size(), members.size(), null, PE_OWN_ERROR,
                    pe$extraText(extra, reached));
                throw e;
            }
            // Only when no other table of the host answered either, i.e. on exactly the exit that used to refuse here.
            if (ownFallback == null) ownProbe = pe$ownProbe(own);
        }
        // own counts only what the host's own table put in; a member from another table is named as ownFallback.
        final int ownCount = ownMember ? members.size() : 0;
        final int[] extraCount = new int[extra.size()];
        for (int i = 0; i < extra.size(); i++) {
            final RecipeMap<?> m = extra.get(i);
            final int before = members.size();
            final boolean found;
            try {
                found = pe$memberOf(members, m, true);
            } catch (RuntimeException | Error e) {
                if (reached != null) reached.add(pe$tableName(m) + ":err");
                pe$logMerge("member-error", extra.size(), members.size(), null, ownCount,
                    pe$extraText(extra, reached), null, ownFallback);
                throw e;
            }
            extraCount[i] = members.size() - before;
            if (reached != null) reached.add(pe$tableName(m) + ':' + extraCount[i]);
            if (!found) {
                pe$logMerge("too-few-members", extra.size(), members.size(), null, ownCount,
                    pe$extraText(extra, reached), ownProbe, ownFallback);
                return null;
            }
        }
        // Everything above is the merge this file has always built. Below it: the top-up, which may only add.
        final int collected = members.size();
        final int want = GTHatchConfig.secondSelfSameTableMembers();
        if (want > 1) {
            try {
                pe$topUp(members, own, ownCount, extra, extraCount, want, topped);
            } catch (RuntimeException | Error e) {
                // The same policy as the two searches above: report the table, then pass the throw on untouched.
                pe$logMerge("member-error", extra.size(), members.size(), null, ownCount,
                    pe$extraText(extra, reached), ownProbe, ownFallback);
                throw e;
            }
        }
        if (members.size() < 2) {
            pe$logMerge("too-few-members", extra.size(), members.size(), null, ownCount,
                pe$extraText(extra, reached), ownProbe, ownFallback, topped);
            return null;
        }
        GTRecipe merged = pe$combined(members);
        // A top-up member may be the one that made the sum unbuildable (an EU/t or a duration the arithmetic refuses).
        // The union the tables had without it is not part of that failure, so it is rebuilt and offered as before.
        if (merged == null && members.size() > collected) {
            members.subList(collected, members.size()).clear();
            if (topped != null) topped.clear();
            if (members.size() < 2) {
                pe$logMerge("too-few-members", extra.size(), members.size(), null, ownCount,
                    pe$extraText(extra, reached), ownProbe, ownFallback, topped);
                return null;
            }
            merged = pe$combined(members);
        }
        if (merged != null) pe$mergedRecipe = merged;
        pe$logMerge(merged == null ? "eu-overflow" : "merged", extra.size(), members.size(), merged, ownCount,
            pe$extraText(extra, reached), ownProbe, ownFallback, topped);
        return merged;
    }

    /**
     * <b>The top-up driver: how many more members each table may still add.</b> The collection above takes exactly one
     * recipe per table, so a view that one table can serve in two different ways - magnesium dust and beryllium dust in
     * one furnace table, the case this phase exists for - only ever reached the merge with one of them. This asks every
     * table again, with the material the collected members already own taken out of the view (see
     * {@link #pe$moreMembers}), and stops each table at {@code want} members.
     *
     * <p><b>Order: the host's own table first, then every claimed table</b>, which is the order
     * {@link #pe$fallbackBase} and the collecting loop use, so a log line reads the same way top to bottom. The own
     * table's target is {@code want - ownCount} and a claimed table's is {@code want - extraCount[i]}, i.e. the number
     * of members <i>that table</i> is still short of the cap - the counts the line already reports as {@code own=}
     * {@code extra=[...]}. {@code want} is clamped into {@code 1..8} by {@link GTHatchConfig#secondSelfSameTableMembers}
     * and this method is not called at {@code 1} at all, so {@code want > 1} here and every target is at least one.</p>
     *
     * <p><b>What it never does.</b> It never removes a member, never touches {@code own}/{@code extra} (those numbers keep
     * describing the collection phase, which is what makes a line written by an older build comparable), and it appends
     * its own tokens to {@code topped} - {@code name:count}, one per table that really fed the top-up, in this same
     * order. The exception policy is the collecting loop's: a table whose search throws is not caught here, and
     * {@link #pe$merge} reports it as {@code member-error} and passes the throw on untouched.</p>
     */
    @Unique private void pe$topUp(List<GTRecipe> members, RecipeMap<?> own, int ownCount, List<RecipeMap<?>> extra,
        int[] extraCount, int want, @Nullable List<String> topped) {
        final int mine = pe$moreMembers(members, own, want - ownCount);
        if (mine > 0 && topped != null) topped.add(pe$tableName(own) + ':' + mine);
        for (int i = 0; i < extra.size(); i++) {
            final RecipeMap<?> table = extra.get(i);
            final int gain = pe$moreMembers(members, table, want - extraCount[i]);
            if (gain > 0 && topped != null) topped.add(pe$tableName(table) + ':' + gain);
        }
    }

    /**
     * Adds up to {@code want} further recipes of one table to {@code out}, each one paid for out of the material the
     * members already collected leave over, and answers how many it added.
     *
     * <p><b>The view it searches.</b> {@code inputItems} is replaced for the whole call - and restored in a
     * {@code finally} to the very reference that was there on entry - by a <b>copy</b> of the entry view with every
     * collected member's own consumption taken out of it ({@link #pe$remainingItems}). Nothing GregTech holds is touched:
     * the array is new, every stack in it is {@code ItemStack#copy}, and the debits land on those copies. Without that
     * subtraction the second candidate would be a recipe competing for the very stack the first member already spends,
     * and the merged recipe would then ask for more than the machine holds - i.e. it would be built and never run.</p>
     *
     * <p><b>Why it loops instead of taking one row.</b> {@code want} is the cap of one table (the config's
     * {@code secondSelfSameTableMembers}), so a table holding three distinct recipes the view can serve contributes
     * three. Each accepted member is debited from the view before the next search, so the N-th candidate competes only
     * with what the first N-1 left ({@link #pe$debitItems}), and the loop ends when the table has nothing fresh to add
     * (see {@link #pe$freshMatch}).</p>
     *
     * <p><b>The cap and the duplicate test are both exact.</b> At most {@code want} searches succeed and at most
     * {@link #PE_REORDER_TRIES} are spent per candidate (see {@link #pe$freshMatch}); a candidate is accepted only if
     * {@link #pe$usableMember} admits it and no member already in {@code out} has the same signature. The signature test
     * is on content, not on the instance: {@code FurnaceBackend} builds a fresh {@code GTRecipe} for every search, so
     * identity would let the same recipe in twice and the batch would consume one dust for two ingots.</p>
     *
     * <p><b>A {@code null} view adds nothing.</b> {@code inputItems == null} is GregTech's empty view; there is nothing
     * to copy, nothing to debit and no recipe a backend could match, so the call answers {@code 0} before it allocates
     * anything - which is also why the {@code finally} below never has to be reached with a {@code null} reference.</p>
     */
    @Unique private int pe$moreMembers(List<GTRecipe> out, RecipeMap<?> table, int want) {
        if (want <= 0 || inputItems == null) return 0;
        final ItemStack[] original = inputItems;
        final ItemStack[] view = pe$remainingItems(out);
        int taken = 0;
        try {
            inputItems = view;
            while (taken < want) {
                final GTRecipe found = pe$freshMatch(table, out);
                if (found == null) break;
                out.add(found);
                taken++;
                // Our own copy, so the next candidate competes with what this member left instead of with the view again.
                pe$debitItems(view, found);
            }
        } finally {
            inputItems = original;
        }
        return taken;
    }

    /**
     * The first row of {@code table} that is usable <i>and</i> not already a member: the plain search first, then the
     * same pivot rotation {@link #pe$memberOf} offers a claimed table, because the backends that read only
     * {@code items[0]} need the second stack of the view in front to see it at all.
     *
     * <p>{@code inputItems} is restored to the reference this call found on entry - on the hit, on every miss and on a
     * throw - so the caller's remaining view is the one the next iteration rotates and debits. {@link #pe$mergeTries} is
     * incremented per rotated search, the same counter {@link #pe$memberOf} writes, because the line's {@code tries=} is
     * meant to say how much per-stack retrying this merge cost, wherever it was spent.</p>
     */
    @Unique @Nullable private GTRecipe pe$freshMatch(RecipeMap<?> table, List<GTRecipe> taken) {
        final ItemStack[] view = inputItems;
        GTRecipe found = pe$firstFresh(table, taken);
        if (found != null || view == null) return found;
        try {
            final int tries = Math.min(view.length, PE_REORDER_TRIES);
            for (int pivot = 1; pivot < tries; pivot++) {
                inputItems = pe$rotatedItems(view, pivot);
                pe$mergeTries++;
                found = pe$firstFresh(table, taken);
                if (found != null) return found;
            }
            return null;
        } finally {
            inputItems = view;
        }
    }

    /**
     * The first row of one search of {@code table} that {@link #pe$freshMember} admits, or {@code null} - the same answer
     * {@code filter(...).findFirst()} gives, walked by hand for the reason {@link #pe$ownProbe} walks its stream by hand:
     * the guard is then a call this file makes, not a lambda body the compiler moves into a synthetic method, which is what
     * keeps the bytecode assertions able to see it. The stream is abandoned the moment a row passes, exactly as
     * {@code findFirst} would leave it.
     */
    @Unique @Nullable private GTRecipe pe$firstFresh(RecipeMap<?> table, List<GTRecipe> taken) {
        final Iterator<GTRecipe> rows = pe$guardedMatch(table).iterator();
        while (rows.hasNext()) {
            final GTRecipe row = rows.next();
            if (pe$freshMember(row, taken)) return row;
        }
        return null;
    }

    /**
     * Whether {@code recipe} may join the top-up: {@link #pe$usableMember} admits it (one parallel, no special slot, no
     * negative EU/t, a positive duration, not a previous merge) <b>and</b> no member in {@code taken} carries the same
     * signature ({@link #pe$sameSignature}).
     *
     * <p>The duplicate test is the one guard a top-up cannot exist without. The collecting loop asks every table once,
     * so a repeat was impossible there; here the same table is asked again on a view the previous member has just been
     * debited from, and a backend that rebuilds its {@code GTRecipe} per search (the furnace and microwave backends do)
     * would otherwise hand the very same recipe back and get it counted twice - one dust consumed, two ingots out.</p>
     */
    @Unique private boolean pe$freshMember(@Nullable GTRecipe recipe, List<GTRecipe> taken) {
        if (!pe$usableMember(recipe)) return false;
        for (GTRecipe have : taken) {
            if (pe$sameSignature(have, recipe)) return false;
        }
        return true;
    }

    /**
     * The remaining view: a <b>copy</b> of {@code inputItems} with the members' own item consumption taken out of it.
     *
     * <p><b>Copied, never edited in place.</b> {@code process} reads {@code inputItems} after a recipe has been chosen to
     * take that recipe's inputs out of the machine, so a debit written into the view GregTech handed this search would
     * have the machine consume from material it does not have. The array is new ({@link #pe$copyItems}) and every stack
     * in it is a copy, so {@link #pe$debitItems} can only ever move the copies.</p>
     *
     * <p><b>What a debit is.</b> One {@code amount > 0} ingredient per pass, first-fit over the view (see
     * {@link #pe$debitItems}); {@code amount == 0} ingredients - circuits, lenses, moulds, i.e. the catalysts a recipe
     * requires but does not consume - are skipped, because debiting one would remove the stack the second recipe of the
     * same table needs to see at all. Fluids are not debited: this view is the item view, and a fluid-only overlap is
     * left to GregTech's own consumption test on the merged recipe.</p>
     */
    @Unique private ItemStack[] pe$remainingItems(List<GTRecipe> members) {
        final ItemStack[] view = pe$copyItems(inputItems);
        for (GTRecipe member : members) {
            pe$debitItems(view, member);
        }
        return view;
    }

    /** {@code items} with every stack copied, one slot for one slot; an absent view answers an empty one. */
    @Unique private static ItemStack[] pe$copyItems(@Nullable ItemStack[] items) {
        if (items == null) return new ItemStack[0];
        final ItemStack[] out = new ItemStack[items.length];
        for (int i = 0; i < items.length; i++) {
            out[i] = items[i] == null ? null : items[i].copy();
        }
        return out;
    }

    /**
     * Takes {@code member}'s own item consumption out of {@code view} - <b>in place, on a copy the caller owns</b> - so the
     * next candidate competes only with the material nothing has claimed yet.
     *
     * <p><b>Which ingredients.</b> The recipe's own combined input rows
     * ({@code PeGtRecipeInputsAccess#pe$combinedInputs}, i.e. {@code getCachedCombinedItemInputs}), because that is the
     * list GregTech itself charges - it resolves the ore dictionary and merges the rows, so a debit derived from
     * {@code mInputs} would miss exactly the oredict inputs that matter. A row with {@code inputAmount <= 0} is a
     * <b>catalyst</b> (a circuit, a lens, a mould): it is required but not consumed, so debiting it would empty the stack
     * the second recipe of the same table has to see - the reason it is skipped here and nowhere else.</p>
     *
     * <p><b>First fit, and the stack disappears at zero.</b> Each row walks the view in slot order and takes from the
     * first stack the row matches until the amount is paid, {@code stackSize} reduced by what it took and the slot
     * cleared once it reaches zero. A row the view cannot pay in full is still debited by what it can - "the view has
     * less than the recipe wants" is a fact about the next search, and {@link #pe$usableMember} is what decides it, not
     * this method. Nothing here throws: a row whose test throws is treated as unmatched, so a broken ingredient can only
     * leave the view richer, never turn a search into an exception.</p>
     */
    @Unique private static void pe$debitItems(@Nullable ItemStack[] view, @Nullable GTRecipe member) {
        if (view == null || member == null) return;
        final GTRecipe.RecipeItemInput[] ingredients;
        try {
            ingredients = ((PeGtRecipeInputsAccess) member).pe$combinedInputs();
        } catch (RuntimeException | Error e) {
            return;
        }
        if (ingredients == null) return;
        for (GTRecipe.RecipeItemInput ingredient : ingredients) {
            if (ingredient == null) continue;
            // A catalyst is required but never consumed: debiting it would hide the stack the next candidate needs.
            long remaining = ingredient.inputAmount;
            if (remaining <= 0) continue;
            for (int i = 0; i < view.length && remaining > 0; i++) {
                final ItemStack stack = view[i];
                if (stack == null || stack.stackSize <= 0) continue;
                if (!pe$ingredientMatches(ingredient, stack)) continue;
                final int take = (int) Math.min(remaining, stack.stackSize);
                stack.stackSize -= take;
                remaining -= take;
                if (stack.stackSize <= 0) view[i] = null;
            }
        }
    }

    /**
     * Whether one combined input row of a recipe accepts {@code stack} - GregTech's own test, the one its recipe map and
     * its batch arithmetic both use ({@code matchesRecipe} against the stack's ore-dictionary association), so a debit
     * can never take something the recipe would not have accepted. A throw answers {@code false}.
     */
    @Unique private static boolean pe$ingredientMatches(GTRecipe.RecipeItemInput ingredient, ItemStack stack) {
        try {
            return ingredient.matchesRecipe(GTOreDictUnificator.getAssociation(stack), stack);
        } catch (RuntimeException | Error e) {
            return false;
        }
    }

    /**
     * <b>Two members with the same signature</b>: the same item and fluid inputs and the same item and fluid outputs, item
     * by item and amount by amount - the test that keeps one recipe from being counted twice in one merge.
     *
     * <p><b>Why content and not identity.</b> A table's backend is free to build its {@code GTRecipe} per search
     * ({@code FurnaceBackend} does), so the instance the second search hands back is not the instance the first one did
     * even when the recipe is the same. Counting it again would consume one dust and produce two ingots, i.e. a dupe.</p>
     *
     * <p><b>Why the comparison is structural rather than a token.</b> A hash or a name can collide, and a collision would
     * either skip a legitimate member (harmless) or admit a duplicate (the dupe above); comparing the four arrays entry by
     * entry has neither failure mode and is what "逐项相等" means. Chances and durations are deliberately not part of it:
     * two rows with the same items but a different duration are the same recipe as far as a merge is concerned, and
     * {@link #pe$combined} takes each member's duration into the batch anyway.</p>
     */
    @Unique private static boolean pe$sameSignature(@Nullable GTRecipe a, @Nullable GTRecipe b) {
        if (a == null || b == null) return a == b;
        return pe$sameItems(a.mInputs, b.mInputs)
            && pe$sameItems(a.mOutputs, b.mOutputs)
            && pe$sameFluids(a.mFluidInputs, b.mFluidInputs)
            && pe$sameFluids(a.mFluidOutputs, b.mFluidOutputs);
    }

    /** {@code a} and {@code b} hold the same item stacks, slot by slot, amount and tag included. */
    @Unique private static boolean pe$sameItems(@Nullable ItemStack[] a, @Nullable ItemStack[] b) {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (!pe$sameItem(a[i], b[i])) return false;
        }
        return true;
    }

    /**
     * Two stacks of one slot: same item, same damage, same NBT (when the stack is tag-sensitive) and - unlike
     * {@code ItemStack#isItemEqual} - the same {@code stackSize}. A throw answers {@code false}, so a broken stack can only
     * ever cost a member, never produce a duplicate.
     */
    @Unique private static boolean pe$sameItem(@Nullable ItemStack a, @Nullable ItemStack b) {
        if (a == null || b == null) return a == b;
        try {
            return a.stackSize == b.stackSize && a.isItemEqual(b) && ItemStack.areItemStackTagsEqual(a, b);
        } catch (RuntimeException | Error e) {
            return false;
        }
    }

    /** {@code a} and {@code b} hold the same fluids, slot by slot, amount included. */
    @Unique private static boolean pe$sameFluids(@Nullable FluidStack[] a, @Nullable FluidStack[] b) {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            final FluidStack left = a[i];
            final FluidStack right = b[i];
            if (left == null || right == null) {
                if (left != right) return false;
                continue;
            }
            if (left.amount != right.amount || !left.isFluidEqual(right)) return false;
        }
        return true;
    }

    /**
     * The base member's table when the host's own table has nothing: the first of the host's <b>other</b> available tables
     * that contributes a member, or {@code null} when none does.
     *
     * <p><b>Why the search moves at all.</b> A multiblock may offer several tables and GregTech keeps running every one of
     * them ({@code MTESmeltingModule} answers {@code [blastFurnaceRecipes, furnaceRecipes]} to
     * {@code getAvailableRecipeMaps()} while {@code getRecipeMap()} answers the one its mode selects), so a view the own
     * table has no row for is not a view the machine cannot run: furnace-only material in a machine switched to blast
     * furnaces read {@code own=0 viewItems=2} and the merge refused before it had looked at the second table at all. The
     * base member is therefore taken from the own table when it has one and from the first other table that has one
     * otherwise - the shape of the merge, the claimed tables and everything {@code own} counts stay as they were, and
     * {@link #pe$logMerge} names the exchanging table as {@code ownFallback} so the substitution is visible in the line.
     *
     * <p><b>Why the rotation is offered here.</b> A candidate is a table the host runs <i>beside</i> its own, which is
     * exactly the case {@link #pe$memberOf} describes: {@code FurnaceBackend} reads {@code items[0]} alone, so the second
     * stack of a view is reached only through the rotation. The own table keeps its single plain search - that caller passes
     * {@code false} - so the path that answered before this method existed is the path it still takes.
     *
     * <p>{@code members} is filled in place by the attempt that succeeds, which is what lets the caller continue with an
     * unchanged merge; an exception from one candidate is passed on untouched (the caller reports and rethrows it). The
     * identity of the returned map is what the line prints, so the caller never has to name the table twice.</p>
     */
    @Unique @Nullable private RecipeMap<?> pe$fallbackBase(List<GTRecipe> members, MTEMultiBlockBase host,
        RecipeMap<?> own, List<RecipeMap<?>> extra) {
        for (RecipeMap<?> candidate : pe$otherTables(host, own, extra)) {
            if (pe$memberOf(members, candidate, true)) return candidate;
        }
        return null;
    }

    /**
     * The tables {@link #pe$fallbackBase} may try: {@code host.getAvailableRecipeMaps()}, minus {@code own}, minus every
     * table a sibling has already claimed, without duplicates, in the host's own order.
     *
     * <p><b>One table must never stand on both sides of one merge.</b> {@code own} is not a candidate because its answer is
     * already the {@code own} count the line reports, and searching it here would also be the retry the own table is
     * deliberately spared (see {@link #pe$memberOf}). A claimed table is not a candidate because the loop of
     * {@link #pe$merge} searches it once as an extra table: letting it also supply the base member would add two rows of the
     * same table to one recipe, which is not a union of tables but one table counted twice. Both skips and the duplicate
     * guard are one identity set, because the maps compared here are the very instances the host and the blocks hold
     * ({@code MTEMultiBlockBase#getRecipeMap()} hands out the object the machine matches against, the same identity
     * {@code MTEHatchProjectEBase.pe$hostOwned} relies on) and a name is not an identity, and the code that fills
     * {@code pe$extraMaps} marks them the same way.</p>
     *
     * <p><b>Never throws, and costs nothing on a one-table host.</b> A list that cannot be read ({@code null} or a throw)
     * leaves no candidate, so the merge refuses exactly as it did before this method existed; the interface default answers
     * the host's single {@code getRecipeMap()}, which is removed as {@code own}, so a machine with one table never reaches a
     * second search. The list is resolved per call and cached nowhere, because a mode change moves it.</p>
     */
    @Unique private static List<RecipeMap<?>> pe$otherTables(MTEMultiBlockBase host, RecipeMap<?> own,
        List<RecipeMap<?>> extra) {
        final Collection<RecipeMap<?>> available;
        try {
            available = host.getAvailableRecipeMaps();
        } catch (Throwable t) {
            return Collections.emptyList();
        }
        // Only explicitly claimed tables may extend the host's selected mode. This helper has no unclaimed candidates.
        if (available == null || available.isEmpty() || !extra.isEmpty()) return Collections.emptyList();
        final Set<RecipeMap<?>> taken = Collections.newSetFromMap(new IdentityHashMap<>());
        taken.add(own);
        taken.addAll(extra);
        final List<RecipeMap<?>> out = new ArrayList<>(available.size());
        for (RecipeMap<?> map : available) {
            if (map != null && taken.add(map)) out.add(map);
        }
        return out;
    }

    /**
     * Adds the first usable recipe of {@code m} to {@code out}; {@code false} when the table contributes nothing.
     *
     * <p><b>Why a claimed table is asked once per stack and the host's own table is not.</b> Several of GregTech's backends
     * read only {@code items[0]}. {@code FurnaceBackend.overwriteFindRecipe} rejects a view whose first stack is not an
     * item an ordinary furnace smelts and then asks {@code GTModHandler.getSmeltingOutput} about that first stack alone
     * ({@code FurnaceBackend.java:30-36}); {@code MicrowaveBackend}, {@code RecyclerBackend}, {@code UnpackagerBackend} and
     * {@code PrinterBackend} read {@code items[0]} the same way for their own recipe. A view holding
     * {@code [aluminium, magnesium]} therefore never asks the furnace table about magnesium at all, and a claimed furnace
     * table then contributes nothing for a view whose second stack is the one it could smelt - the diagnosis reported it as
     * {@code merge: too-few-members | extras=1 members=1 viewItems=2}, with the host's table contributing the one member.
     * The plain search stays the first attempt, statement for statement; only when it found nothing does {@code reorder}
     * put one other stack of the view in front and search the same table again, so the backend sees the stack it reads at
     * {@code items[0]} while every other stack is still in the view, in its own relative order. The retry is paid only for
     * a table that is about to be refused, and it is <b>not</b> offered to the host's own table: {@link #pe$merge} passes
     * {@code false} there, so a machine without a claim - and the host's own contribution on every machine - is decided by
     * the same single search it has always been decided by.
     *
     * <p><b>The window, and why it is a {@code finally}.</b> {@code inputItems} is a field of {@code ProcessingLogic}, and
     * {@code process} reads it <i>after</i> a recipe has been chosen to take that recipe's inputs out of the machine. A
     * temporary array that outlived this call would therefore have the machine consume its inputs from a view it does not
     * have, so it is restored in a {@code finally} to the very array reference that was there on entry - the reference, not
     * an equal copy - on the path that finds a member, on the path that runs out of pivots, and on the path where the
     * search throws (the exception is passed on untouched, see {@link #pe$merge}). The rotated array is the only new object
     * and the {@code ItemStack}s in it are the view's own instances: nothing of GregTech's is copied, rebuilt or mutated,
     * and the plain first search does not touch the field at all.
     *
     * <p><b>The cap.</b> A claimed table costs {@code min(inputItems.length, PE_REORDER_TRIES)} searches at most, the
     * plain one included, so at most seven rotations for any view; the number actually spent is counted in
     * {@link #pe$mergeTries} and printed as {@code tries=} by {@link #pe$logMerge}.
     */
    @Unique private boolean pe$memberOf(List<GTRecipe> out, RecipeMap<?> m, boolean reorder) {
        final GTRecipe found = pe$guardedMatch(m).filter(this::pe$usableMember)
            .findFirst()
            .orElse(null);
        if (found != null) {
            out.add(found);
            return true;
        }
        final ItemStack[] original = inputItems;
        // A view of one stack has nothing to rotate, and the field is left alone entirely unless the retry runs.
        if (!reorder || original == null) return false;
        final int tries = Math.min(original.length, PE_REORDER_TRIES);
        try {
            for (int pivot = 1; pivot < tries; pivot++) {
                inputItems = pe$rotatedItems(original, pivot);
                pe$mergeTries++;
                final GTRecipe rotated = pe$guardedMatch(m).filter(this::pe$usableMember)
                    .findFirst()
                    .orElse(null);
                if (rotated != null) {
                    out.add(rotated);
                    return true;
                }
            }
        } finally {
            inputItems = original;
        }
        return false;
    }

    /**
     * {@code items} with the entry at {@code pivot} moved to the front, every other entry keeping its own relative order -
     * the shape a backend that only reads {@code items[0]} can see, with nothing else about the view changed.
     *
     * <p>The array is new; its entries are the instances {@code items} already held, {@code null}s included, so no
     * {@code ItemStack} is copied and no amount is touched. The caller owns the result and GregTech never sees it beyond
     * the {@code finally} of {@link #pe$memberOf}.</p>
     */
    @Unique private static ItemStack[] pe$rotatedItems(ItemStack[] items, int pivot) {
        final ItemStack[] out = new ItemStack[items.length];
        out[0] = items[pivot];
        int at = 1;
        for (int i = 0; i < items.length; i++) {
            if (i != pivot) out[at++] = items[i];
        }
        return out;
    }

    /**
     * Whether one matched recipe may become part of a merge.
     *
     * <p>The tests are the ones a virtual recipe cannot survive being wrong about. A special-slot member is refused because
     * one merged recipe can carry only one {@code mSpecialItems} and GregTech's special-slot test runs inside the map
     * search, which a virtual recipe never enters - so the requirement would silently disappear. A negative EU/t is
     * refused because the arithmetic has no rule for a member that produces power, while an EU/t of <b>zero is
     * admitted</b>: a recipe that draws nothing still owns its duration, and {@code PeSecondSelfMergeMath.pe$batch} has a
     * rule for that batch (see {@link #pe$combined}). A non-positive duration stays refused, because the two rules both
     * take a length from it and neither has a meaning for zero ticks. The instance test refuses a previously merged recipe:
     * it cannot be reached while {@code mCanBeBuffered} is {@code false} (see {@link #pe$combined}), and the check stays
     * because a merge of a merge would consume every member twice.</p>
     */
    @Unique private boolean pe$usableMember(@Nullable GTRecipe recipe) {
        if (recipe == null || recipe == pe$mergedRecipe) return false;
        if (recipe.mSpecialItems != null) return false;
        if (recipe.mEUt < 0 || recipe.mDuration <= 0) return false;
        try {
            final ItemStack[] items = inputItems == null ? GTValues.emptyItemStackArray : inputItems;
            final FluidStack[] fluids = inputFluids == null ? GTValues.emptyFluidStackArray : inputFluids;
            return recipe.maxParallelCalculatedByInputs(1, fluids, items) >= 1D;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * <b>The merged recipe itself.</b> Inputs, outputs and fluids are the members' own arrays in member order, every stack
     * copied first.
     *
     * <p><b>Why the constructor is given {@code aOptimize = false}.</b> The optimizing constructor divides every amount by
     * the largest common divisor it can find and shortens the duration to match ({@code GTRecipe.java}, the
     * {@code if (aOptimize && aDuration >= 32)} block). Every member was already optimized by its own map, and dividing the
     * union again would hand back amounts no member asked for.</p>
     *
     * <p><b>Why every stack is copied.</b> The constructor runs {@code GTOreDictUnificator.setStackArray} on the item arrays
     * and {@code GTUtility.updateItemStack} on every output - in place, on the arrays it is given - so passing a member's own
     * stacks would rewrite the recipe table itself. A new recipe is built on every match and never stored anywhere: the
     * identity of {@code mInputs} is what {@code getCachedCombinedItemInputs} compares against, so a reused instance whose
     * input array is rebuilt would throw at the next match.</p>
     *
     * <p><b>Chances line up with the outputs.</b> {@code mChances} is read by index against {@code mOutputs}, and an index
     * past its end (or a {@code null} array) means 100%. The merged array is therefore built one entry per output through
     * {@code getOutputChance}, which answers 10000 for a member that had no chance there - a member's chanceless segment is
     * never turned into "no chance" or into somebody else's percentage.</p>
     *
     * <p><b>The duration and the EU/t come out of one call.</b> Both are
     * {@link PeSecondSelfMergeMath#pe$batch}'s answer, so the pair can never be taken from two different rules. With every
     * member paying that call is the formula this file always used - the sum of the members' EU/t
     * ({@link PeSecondSelfMergeMath#pe$euSum}) and the EU/t-weighted mean of their durations rounded up
     * ({@link PeSecondSelfMergeMath#pe$weightedDuration}), because the members run side by side and the batch lasts as
     * long as a share of the work given to it, weighted by how much power each member draws. With a member that draws
     * nothing the weighing has no weight to work with, so the batch takes the flat rule instead: as long as its longest
     * member, at the EU/t that pays that span back. {@code mSpecialValue} is the largest of the members', which
     * is what a heat check reads ({@code MTEElectricBlastFurnace} compares it against the coil heat and
     * {@code MTEPlasmaForge} does the same) - the union has to cook at the hardest heat any of its members needs.
     * {@code mNeedsEmptyOutput} is the members' OR.</p>
     *
     * <p><b>{@code mCanBeBuffered} is {@code false}, deliberately.</b> GregTech stores an applied recipe in
     * {@code ProcessingLogic.lastRecipe} when that flag is set and offers it to the next search as the first row
     * ({@code RecipeMapBackend.matchRecipeStream}'s {@code cachedRecipe} source). A buffered virtual recipe would come back
     * as the host's own match on the following check and would then be merged <i>again</i> with the same claimed table -
     * each member consumed twice. The instance test in {@link #pe$usableMember} is the second guard, this flag is the
     * first.</p>
     */
    @Unique private static GTRecipe pe$combined(List<GTRecipe> members) {
        final int count = members.size();
        final int[] eus = new int[count];
        final int[] ticks = new int[count];
        int itemsIn = 0, itemsOut = 0, fluidsIn = 0, fluidsOut = 0;
        int specialValue = members.get(0).mSpecialValue;
        boolean needsEmptyOutput = false;
        boolean nbtSensitive = false;
        for (int i = 0; i < count; i++) {
            final GTRecipe r = members.get(i);
            eus[i] = r.mEUt;
            ticks[i] = r.mDuration;
            specialValue = Math.max(specialValue, r.mSpecialValue);
            needsEmptyOutput |= r.mNeedsEmptyOutput;
            nbtSensitive |= r.isNBTSensitive;
            itemsIn += r.mInputs.length;
            itemsOut += r.mOutputs.length;
            fluidsIn += r.mFluidInputs.length;
            fluidsOut += r.mFluidOutputs.length;
        }
        // Duration and EU/t in one call, so a batch cannot take one rule's length with the other rule's draw.
        final PeSecondSelfMergeMath.Batch batch = PeSecondSelfMergeMath.pe$batch(eus, ticks);
        // An EU/t no int can hold is exactly what MTEMultiBlockBase rejects after the fact; refuse to build it instead.
        if (batch == null) return null;
        final int duration = batch.duration;
        final int eu = batch.eu;

        final ItemStack[] ins = new ItemStack[itemsIn];
        final ItemStack[] outs = new ItemStack[itemsOut];
        final int[] chances = new int[itemsOut];
        final FluidStack[] fluidIns = new FluidStack[fluidsIn];
        final FluidStack[] fluidOuts = new FluidStack[fluidsOut];
        int atIn = 0, atOut = 0, atFluidIn = 0, atFluidOut = 0;
        for (GTRecipe r : members) {
            for (ItemStack s : r.mInputs) ins[atIn++] = s == null ? null : s.copy();
            for (int i = 0; i < r.mOutputs.length; i++) {
                chances[atOut] = r.getOutputChance(i);
                outs[atOut++] = r.mOutputs[i] == null ? null : r.mOutputs[i].copy();
            }
            for (FluidStack f : r.mFluidInputs) fluidIns[atFluidIn++] = f == null ? null : f.copy();
            for (FluidStack f : r.mFluidOutputs) fluidOuts[atFluidOut++] = f == null ? null : f.copy();
        }

        final GTRecipe merged = new GTRecipe(
            false,
            ins,
            outs,
            null,
            chances,
            fluidIns,
            fluidOuts,
            duration,
            eu,
            specialValue);
        merged.mEnabled = true;
        merged.mFakeRecipe = false;
        merged.mNeedsEmptyOutput = needsEmptyOutput;
        merged.isNBTSensitive = nbtSensitive;
        merged.mCanBeBuffered = false;
        return merged;
    }

}
