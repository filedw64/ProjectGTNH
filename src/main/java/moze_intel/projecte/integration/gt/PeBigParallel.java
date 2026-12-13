package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.utils.PELogger;
import tectech.thing.metaTileEntity.multi.godforge.MTEBaseModule;
import tectech.thing.metaTileEntity.multi.godforge.MTEExoticModule;

/**
 * <b>The policy of the big parallel path.</b> Three questions have exactly one answer here, and the rest of the tree asks
 * this class instead of deciding for itself:
 * <ul>
 * <li><i>Which block of this mod owns a machine's parallel ceiling?</i> {@link #hostOf} - a block that carries
 * {@link HatchRole#INFINITE_PARALLEL} and whose role is switched on. The block announces itself in {@link #remember} from
 * {@code HatchRoles.pe$attach}, which is the one place every structure check of every host already passes through, so no
 * machine has to be searched and no GT list has to be re-read on a hot path.</li>
 * <li><i>How many parallels is that block allowed to ask for?</i> {@link #ceiling} - one number, in parallels. Phase 1 of
 * this feature settles it at the {@code int} ceiling, which is the widest figure GregTech itself can carry; phase 2
 * replaces the arithmetic behind it with a {@code BigInteger} and this method becomes the clamped view of that number, so
 * both phases share this one seam.</li>
 * <li><i>Where does the batch's EU come from?</i> {@link #power} - off, the host's own EU buffer, or the wireless EU
 * network. Decided by two config switches and by nothing else.</li>
 * </ul>
 *
 * <p><b>Why a registry and not a scan of the machine's lists.</b> A block of this mod reaches exactly one typed GT list
 * when its roles say so: {@code mOutputBusses} for role 4, {@code mMaintenanceHatches} for role 8, and nothing at all for
 * this role - the parallel ceiling is not a hatch family, so there is no {@code HatchElement} to be collected through and
 * no list that would hold the block. Scanning the lists that <em>may</em> hold it would therefore find a block that
 * happens to also run the item output and miss one that runs only this row, which is the opposite of what the row is for.
 * {@link #remember} is called with the machine and the block on every attach, i.e. on every structure check, so the
 * table is rebuilt by the same event that forms the machine. Keys are weak: a controller that is removed from the world
 * takes its entry with it, and nothing here keeps a chunk loaded.</p>
 *
 * <p><b>Nothing in this class decides anything while the switch is off.</b> {@link #wanted} returns on its first
 * statement after one config read, and {@link #power} answers {@link Power#OFF} for the same reason, so a server with
 * {@code gt_hatch.cfg: bigParallel=false} never registers a block, never builds a helper and never prints a line:
 * the injected call site of {@code ProcessingLogic} hands back exactly the object GregTech's own
 * {@code createParallelHelper} produced.</p>
 *
 * <p><b>The diagnostic channel is bounded and separate from {@link PEDiagnostics}.</b> {@code PEDiagnostics} exists for
 * the start-up window and keeps one counter per distinct {@code where} that is <em>never</em> released; a per-recipe-check
 * line must not grow that table with a number in its key. This class therefore counts one entry per distinct
 * <em>answer</em> (a small fixed vocabulary - {@code selected}, {@code machineOverride}, {@code roleOff}, ...), prints the
 * first {@value #PE_REPEATS} of each and then every {@value #PE_INTERVAL}th, and refuses to add a {@value #PE_MAX_KEYS}th
 * answer. A long running server pays a bounded amount of memory and a bounded number of lines for it.</p>
 */
public final class PeBigParallel {

    /** Where a big parallel batch's EU comes from. Decided by the two config switches, never per machine. */
    public enum Power {

        /** {@code bigParallel=false}: this whole feature is off and no helper of ours is ever built. */
        OFF,
        /** The default: the host machine's own EU buffer, the figure GregTech already hands to the helper. */
        HOST
    }

    // ---------------------------------------------------------------- the registry

    /**
     * Which blocks of this mod sit in which machine, written by {@code HatchRoles.pe$attach} on every structure check.
     * Weak keys on purpose: the controller is the identity the game owns, and a dead one must not be retained.
     */
    private static final Map<MTEMultiBlockBase, List<MTEHatchProjectEBase>> PE_HOSTS = new WeakHashMap<>();

    private PeBigParallel() {}

    /**
     * Records that {@code hatch} is part of {@code machine}. Idempotent, so the repeated attach of a structure re-check
     * costs one {@code contains} on a list that holds one or two entries; nothing is allocated after the first call.
     */
    public static void remember(MTEMultiBlockBase machine, MTEHatchProjectEBase hatch) {
        if (machine == null || hatch == null) return;
        try {
            synchronized (PE_HOSTS) {
                List<MTEHatchProjectEBase> list = PE_HOSTS.get(machine);
                if (list == null) {
                    list = new ArrayList<>(2);
                    PE_HOSTS.put(machine, list);
                }
                if (list.contains(hatch)) return;
                list.add(hatch);
            }
        } catch (Throwable t) {
            // A registry write that fails costs the feature, never the structure check it was made from.
            PEDiagnostics.note("PeBigParallel.remember", t);
        }
    }

    static List<MTEHatchProjectEBase> hatches(MTEMultiBlockBase machine) {
        synchronized (PE_HOSTS) {
            final List<MTEHatchProjectEBase> list = PE_HOSTS.get(machine);
            return list == null ? new ArrayList<>() : new ArrayList<>(list);
        }
    }

    /**
     * The blocks of this mod that are really in {@code machine}, as an <b>immutable copy</b>: role 29 asks this question to
     * decide which sibling serves a claimed recipe map, and that answer must not be read off a list another thread is
     * appending to - nor may a caller be handed the live list and quietly keep a block that has since left the structure.
     *
     * <p>Copied first and filtered afterwards, the way {@link #hatches} copies: the registry lock is held for the copy only,
     * so the {@code isValid}/{@link #attached} pair runs on an array nobody else can touch. Two tests and not one, because
     * a block can still be in the registry of a machine its structure check has already dropped it from; the free ones are
     * exactly the siblings a second-self claim may be arbitrated against.</p>
     */
    public static List<MTEHatchProjectEBase> pe$siblings(MTEMultiBlockBase host) {
        if (host == null) return Collections.emptyList();
        final List<MTEHatchProjectEBase> all = hatches(host);
        final List<MTEHatchProjectEBase> live = new ArrayList<>(all.size());
        for (int i = 0, size = all.size(); i < size; i++) {
            final MTEHatchProjectEBase hatch = all.get(i);
            if (hatch != null && hatch.isValid() && attached(host, hatch)) live.add(hatch);
        }
        return Collections.unmodifiableList(live);
    }

    /**
     * Every live block of this mod that sits in {@code machine}, for readers outside the parallel path. The PCB grant
     * lookup ({@code PePcbGrants#maskFor}) is the first one: it wants all of them, not only the blocks carrying a parallel
     * row, because a grant is a property of the factory rather than of the role that bought it.
     *
     * <p><b>Why this does not filter on {@link #attached}.</b> {@code checkStructure} empties every hatch list of the
     * machine a moment before it calls {@code checkMachine} ({@code MTEMultiBlockBase.java:505-517}), so a lookup that
     * asked "is this block in {@code mInputBusses}/... right now" answered nobody at the head of a structure check - and
     * the PCB grant mask read there was zero on every machine, every check, which made all five grants no-ops. The block's
     * own last attachment ({@link MTEHatchProjectEBase#pe$host()}, written by the very pass that fills those lists) answers
     * "which machine is this block in" without depending on whether this check has refilled them yet. A block that moved
     * is corrected by the next structure check's attach, and a grant is a permanent unlock of the factory rather than a
     * property of one placement.</p>
     *
     * <p>{@link #pe$siblings} keeps the stricter test: the readers that arbitrate between two blocks of one machine need
     * "is it in the machine <em>now</em>", which is exactly the question this method is not allowed to ask.</p>
     */
    public static List<MTEHatchProjectEBase> pe$allHatches(MTEMultiBlockBase machine) {
        if (machine == null) return Collections.emptyList();
        final List<MTEHatchProjectEBase> all = hatches(machine);
        final List<MTEHatchProjectEBase> live = new ArrayList<>(all.size());
        for (int i = 0, size = all.size(); i < size; i++) {
            final MTEHatchProjectEBase hatch = all.get(i);
            if (hatch != null && hatch.isValid() && hatch.pe$host() == machine) live.add(hatch);
        }
        return Collections.unmodifiableList(live);
    }

    static boolean attached(MTEMultiBlockBase machine, MTEHatchProjectEBase hatch) {
        if (machine.mOutputBusses.contains(hatch) || machine.mOutputBusses.contains(hatch.pe$celestialOutputPort())
            || machine.mDualInputHatches.contains(hatch) || PeNyarInputs.attached(machine, hatch)) return true;
        for (Object port : hatch.pe$ports().values()) {
            if (machine.mInputBusses.contains(port) || machine.mInputHatches.contains(port)
                || machine.mOutputHatches.contains(port) || machine.mEnergyHatches.contains(port)
                || machine.mMaintenanceHatches.contains(port) || machine.mMufflerHatches.contains(port)) return true;
        }
        return false;
    }

    /**
     * <b>The stocking window this machine runs on, wherever in the structure its block stands.</b> {@code owner} is the
     * block the caller has already resolved (role 19 for the big path, role 24 for the divergence lane) and its own port
     * answers first, so a machine whose window sits on the block that was asked behaves exactly as it did before this
     * lookup existed. Only when that block holds no port - its own role 3 is switched off, or was never switched on - does
     * the question move to the rest of the structure.
     *
     * <p><b>Why another block of the same machine may answer.</b> Roles 1 and 3 are rivals
     * ({@code MTEHatchProjectEBase:948-949}) and the panel refuses to switch either one on next to the other
     * ({@code :1114-1121}, the {@code PE_OP_ENABLE} branch), so one block can never serve patterns <em>and</em> stocking;
     * a machine that wants both needs two
     * blocks. The port itself is created for a registered role 3 only ({@code :2229}), so a sibling that carries the row
     * holds the machine's one window while the asked block's own field stays null for good - which is why a lookup that
     * reads that field alone reports "no stocking port" on a machine that has one.</p>
     *
     * <p><b>What a candidate has to be.</b> A block of this mod that is still {@link #attached} to this machine - for role 3
     * that means the block sitting in {@code mDualInputHatches}, which is also the list {@code PeGtMultiBlockStockingMixin}
     * sweeps to open the exposure window of the coming check, so a candidate's window is open by the time a caller asks -
     * and whose role 3 is switched on ({@code pe$roleEnabled}), a switched-off role being exactly what its port answers
     * {@code functional() == false} to.</p>
     *
     * <p><b>The port that owns the current view wins.</b> GregTech reads the <em>first non-empty</em> dual-input
     * inventory, so a structure with two input blocks has one window inside this check's view and the other beside it; the
     * candidate whose exposure {@code items}/{@code fluids} really is answers, which is the same reference test the caller
     * applies one statement later. When none of them owns it, the block that was asked keeps its own port (else the first
     * candidate), so the caller still reports "not owning the exposure" instead of "no stocking port at all". A
     * {@code null} answer therefore means what it says: no stocking port anywhere in this machine.</p>
     *
     * <p><b>Never fatal.</b> The scan walks the same registry {@link #pe$siblings} does, and a registry that throws costs
     * the feature, never the recipe check it was asked from - the block's own port is then the answer.</p>
     */
    public static MTEHatchStockingInputPort pe$stockingPortFor(IVoidable machine, MTEHatchProjectEBase owner,
        ItemStack[] items, FluidStack[] fluids) {
        final MTEHatchStockingInputPort own = owner == null ? null : owner.pe$stockingInputPortIfAny();
        try {
            if (own != null && own.pe$ownsExposure(items, fluids)) return own;
            MTEHatchStockingInputPort first = own;
            if (GTHatchConfig.enabled() && machine instanceof MTEMultiBlockBase) {
                final List<MTEHatchProjectEBase> siblings = pe$siblings((MTEMultiBlockBase) machine);
                for (int i = 0, size = siblings.size(); i < size; i++) {
                    final MTEHatchProjectEBase hatch = siblings.get(i);
                    if (hatch == owner || !hatch.pe$roleEnabled(HatchRole.DUAL_INPUT_ME)) continue;
                    final MTEHatchStockingInputPort port = hatch.pe$stockingInputPortIfAny();
                    if (port == null) continue;
                    if (port.pe$ownsExposure(items, fluids)) return port;
                    if (first == null) first = port;
                }
            }
            return first;
        } catch (Throwable t) {
            PEDiagnostics.note("PeBigParallel.pe$stockingPortFor", t);
            return own;
        }
    }

    /**
     * <b>What a caller that got {@code null} from {@link #pe$stockingPortFor} was actually looking at.</b> That method
     * answers null for exactly one reason - no port anywhere in the structure - which a log line cannot separate from
     * "a block carries the role and something else refuses it". The counts do: {@code role3} is the blocks that
     * registered the role at all, {@code on} the ones that also switched it on, and {@code port} the ones holding a
     * port, so {@code siblings=1 role3=1 on=0 port=1} says "flip the switch" while {@code siblings=1 role3=0} says
     * "add a second block" - two answers a player cannot tell apart from {@code blocked=no-stocking} alone.
     *
     * <p>Counting only: it never creates a port, and a throwing registry - the case the caller already tolerates -
     * costs the detail, never the recipe check.</p>
     */
    /**
     * <b>The block whose pattern slots may drive role 24's lanes.</b> The stocking input and the pattern input cannot
     * both feed one machine ({@code MTEHatchProjectEBase.pe$rival}), so a machine carrying the pattern role has no
     * stocking window at all and the lane loop has nothing to re-open - one lane per pattern slot is that machine's
     * equivalent, and this is the block it comes from: the owner first, then a sibling that carries the role.
     *
     * <p>Null while {@code divergencePatternLanes} is off, which is the whole switch: the caller then refuses exactly
     * as it did before the pattern source existed.</p>
     */
    public static MTEHatchProjectEBase pe$patternLaneHost(IVoidable machine, MTEHatchProjectEBase owner) {
        if (!GTHatchConfig.divergencePatternLanes()) return null;
        try {
            if (owner != null && owner.pe$roleEnabled(HatchRole.PATTERN_INPUT) && owner.pe$patternPortIfAny() != null)
                return owner;
            if (!(machine instanceof MTEMultiBlockBase)) return null;
            final List<MTEHatchProjectEBase> siblings = pe$siblings((MTEMultiBlockBase) machine);
            for (int i = 0, size = siblings.size(); i < size; i++) {
                final MTEHatchProjectEBase hatch = siblings.get(i);
                if (hatch == owner || !hatch.pe$roleEnabled(HatchRole.PATTERN_INPUT)) continue;
                if (hatch.pe$patternPortIfAny() != null) return hatch;
            }
        } catch (Throwable t) {
            PEDiagnostics.note("PeBigParallel.pe$patternLaneHost", t);
        }
        return null;
    }

    public static String pe$stockingScan(IVoidable machine, MTEHatchProjectEBase owner) {
        final StringBuilder out = new StringBuilder("own=")
            .append(owner != null && owner.pe$stockingInputPortIfAny() != null ? 1 : 0);
        if (!(machine instanceof MTEMultiBlockBase)) return out.append(" siblings=-").toString();
        try {
            final List<MTEHatchProjectEBase> siblings = pe$siblings((MTEMultiBlockBase) machine);
            int role3 = 0, on = 0, port = 0;
            for (int i = 0, size = siblings.size(); i < size; i++) {
                final MTEHatchProjectEBase hatch = siblings.get(i);
                if (hatch.pe$isRegistered(HatchRole.DUAL_INPUT_ME)) role3++;
                if (hatch.pe$roleEnabled(HatchRole.DUAL_INPUT_ME)) on++;
                if (hatch.pe$stockingInputPortIfAny() != null) port++;
            }
            return out.append(" siblings=").append(siblings.size()).append(" role3=").append(role3)
                .append(" on=").append(on).append(" port=").append(port).toString();
        } catch (Throwable t) {
            PEDiagnostics.note("PeBigParallel.pe$stockingScan", t);
            return out.append(" siblings=err").toString();
        }
    }

    public static void forget(MTEMultiBlockBase machine) {
        synchronized (PE_HOSTS) {
            PE_HOSTS.remove(machine);
        }
    }

    /**
     * The block that owns {@code machine}'s parallel ceiling, or {@code null} when there is none: no block of this mod,
     * or a block whose {@link HatchRole#INFINITE_PARALLEL} row is switched off. Both answers mean "leave GregTech alone".
     */
    public static MTEHatchProjectEBase hostOf(MTEMultiBlockBase machine) {
        if (machine == null) return null;
        final List<MTEHatchProjectEBase> list;
        synchronized (PE_HOSTS) {
            list = PE_HOSTS.get(machine);
        }
        if (list == null) return PeCelestialModules.inheritedHost(machine, HatchRole.INFINITE_PARALLEL);
        // The list is only ever appended to and never mutated outside remember(), and every element is a live MTE at the
        // time it was written; a stale one simply answers false to the role test below.
        MTEHatchProjectEBase selected = null;
        for (int i = 0, size = list.size(); i < size; i++) {
            final MTEHatchProjectEBase hatch = list.get(i);
            if (hatch != null && hatch.isValid() && attached(machine, hatch)
                && hatch.pe$roleEnabled(HatchRole.INFINITE_PARALLEL)
                && (selected == null || rank(hatch) > rank(selected))) selected = hatch;
        }
        return selected != null ? selected : PeCelestialModules.inheritedHost(machine, HatchRole.INFINITE_PARALLEL);
    }

    /**
     * The highest {@link #rank} among the blocks of this mod that stand in {@code machine} and carry {@code role}
     * switched on, or {@code 0} when none does.
     *
     * <p><b>Why this exists next to {@link #hostOf}.</b> Role 60 needs a <em>grade</em> rather than a block, and it needs
     * it on the same hot path {@code hostOf} runs on (once per recipe check), so it cannot afford {@link #hatches}'s copy
     * of the list. The walk below is {@code hostOf}'s, term for term - live tile, really attached, row supported, row
     * switched on - with the rank kept as a maximum instead of a selected block, so two blocks of the line in one
     * structure are settled by the rule that row already documents: the highest installed tier wins and nothing stacks.
     * {@code 0} is the "no block of ours" answer, which is what every machine without a block of the line returns after
     * one map lookup.</p>
     */
    static int highestRank(MTEMultiBlockBase machine, HatchRole role) {
        if (machine == null || role == null) return 0;
        final List<MTEHatchProjectEBase> list;
        synchronized (PE_HOSTS) {
            list = PE_HOSTS.get(machine);
        }
        if (list == null) return 0;
        int best = 0;
        for (int i = 0, size = list.size(); i < size; i++) {
            final MTEHatchProjectEBase hatch = list.get(i);
            if (hatch == null || !hatch.isValid() || !hatch.pe$supportsRole(role) || !hatch.pe$roleEnabled(role)) continue;
            if (!attached(machine, hatch)) continue;
            best = Math.max(best, rank(hatch));
        }
        return best;
    }

    // ---------------------------------------------------------------- the two switches

    /**
     * Whether the injected {@code ProcessingLogic} call site may replace GregTech's helper for {@code machine}.
     *
     * <p>The three conditions of the brief, in the order that costs least to answer: the config switch (one
     * {@code boolean} read), the machine being a multiblock at all, and a block of this mod that carries the row switched
     * on. Anything else answers {@code false}, which the call site translates into "return GregTech's own object".</p>
     */
    /**
     * The one lookup the injected call site performs: the block that owns {@code machine}'s ceiling, or {@code null}
     * meaning "leave GregTech alone".
     *
     * <p><b>Zero work on the common path.</b> A server with {@code bigParallel=false} - the default - returns on the
     * first statement after one {@code boolean} field read: no {@code instanceof}, no map, no allocation. With the switch
     * on but no block of ours in the machine, the cost is one {@code instanceof} and one {@code WeakHashMap.get}, and
     * {@link #hostOf} returns {@code null} without iterating anything, because an absent key has no list to walk. A
     * machine that does carry a block walks a list that holds one or two entries and returns on the first hit.</p>
     *
     * <p>Returning the block rather than a boolean is what keeps that at one lookup: the caller needs the block anyway,
     * and a {@code wanted()} that answered true only for the caller to ask again would double the map traffic on the one
     * path that runs on every recipe check.</p>
     */
    /** Module lookup is independent of the parallel switch. */
    public static MTEHatchProjectEBase moduleHost(IVoidable machine, HatchRole role) {
        final MTEHatchProjectEBase local = localModuleHost(machine, role);
        return local != null ? local : PeCelestialModules.inheritedHost(machine, role);
    }

    static MTEHatchProjectEBase localModuleHost(IVoidable machine, HatchRole role) {
        if (!GTHatchConfig.enabled() || !(machine instanceof MTEMultiBlockBase)) return null;
        synchronized (PE_HOSTS) {
            final List<MTEHatchProjectEBase> hatches = PE_HOSTS.get(machine);
            if (hatches == null) return null;
            for (MTEHatchProjectEBase hatch : hatches) {
                if (hatch == null || !hatch.isValid() || !hatch.pe$supportsRole(role) || !hatch.pe$roleEnabled(role))
                    continue;
                final MTEMultiBlockBase host = (MTEMultiBlockBase) machine;
                if (role == HatchRole.COSMIC_ENERGY) {
                    if (containsEnergyPort(host, hatch)) return hatch;
                } else if (attached(host, hatch)) return hatch;
            }
        }
        return null;
    }

    private static boolean containsEnergyPort(MTEMultiBlockBase machine, MTEHatchProjectEBase hatch) {
        return machine.mEnergyHatches.contains(hatch.pe$ports().get(HatchRole.COSMIC_ENERGY));
    }

    public static MTEHatchProjectEBase hostFor(IVoidable machine) {
        if (!GTHatchConfig.enabled() || !(machine instanceof MTEMultiBlockBase)) return null;
        return hostOf((MTEMultiBlockBase) machine);
    }

    /**
     * Whether the helper GregTech is building for the <b>current</b> recipe check was replaced by this mod's.
     *
     * <p>Set by the {@code ProcessingLogic} redirect on every check - {@code false} first, {@code true} only on the path
     * that really returns our helper - and read by {@link PeBigParallelDuration} when the duration floor changed a value,
     * so a player whose machine kept its own helper can be told why the batch got longer while the parallel count did not
     * move. Nothing else reads it and nothing caches it.</p>
     *
     * <p><b>Per thread, not per machine.</b> The two readers live in one {@code validateAndCalculateRecipe} call on one
     * thread: the redirect builds the helper, the duration hook runs a few statements later for the same check. A thread
     * local is therefore exactly the right lifetime - a field keyed by machine would have to be cleared by hand and would
     * be wrong the moment a check threw between the two.</p>
     */
    private static final class PeCheckFlag {

        boolean replaced;
    }

    private static final ThreadLocal<PeCheckFlag> PE_CHECK = new ThreadLocal<PeCheckFlag>() {

        @Override
        protected PeCheckFlag initialValue() {
            return new PeCheckFlag();
        }
    };

    /** Called by the redirect: {@code false} at its first statement, {@code true} only where our helper is returned. */
    public static void pe$markHelperReplaced(boolean replaced) {
        PE_CHECK.get().replaced = replaced;
    }

    /** Whether this check is running on a helper of ours; see {@link #pe$markHelperReplaced}. */
    public static boolean pe$helperReplaced() {
        return PE_CHECK.get().replaced;
    }

    /** Which EU source this server is configured for; see {@link Power}. */
    public static Power power() {
        // One answer beyond OFF, and it is the figure GregTech already hands the helper. The wireless EU network was
        // evaluated and rejected: it never enters availableVoltage/availableAmperage, so it cannot raise the parallel
        // ceiling - see docs/super_hatch_status.md section 4 for the line numbers.
        return GTHatchConfig.bigParallel() ? Power.HOST : Power.OFF;
    }

    /**
     * The parallel ceiling this build hands to a helper, in parallels.
     *
     * <p><b>Phase 1 answer: the {@code int} ceiling.</b> It is not a throughput limit but the widest number GregTech's own
     * settlement can carry, because {@code ParallelHelper.currentParallel} is an {@code int}; every term that really
     * bounds a batch - EU per tick, the inputs actually present, void protection, the off-by-one-tick overclock, batch
     * mode - is still computed by {@code ParallelHelper} itself, so this number is an <em>upper bound</em> and never a
     * promise. A machine that answers {@code getTrueParallel() == 64} can therefore run far more than 64 parallels, and
     * can never run more than its resources allow.</p>
     */
    /** Highest installed tier wins; modifiers never multiply each other. */
    static int rank(MTEHatchProjectEBase hatch) {
        return hatch instanceof MTEHatchPanGalactic ? 3 : hatch instanceof MTEHatchRedMatterUltimate ? 2 : 1;
    }

    /** Exact rational scaling, with a saturating conversion only at GT's int boundary. */
    public static int ceiling(MTEHatchProjectEBase hatch, int nativeParallel) {
        if (hatch instanceof MTEHatchPanGalactic) return Integer.MAX_VALUE;
        return scaledCeiling(nativeParallel, hatch instanceof MTEHatchRedMatterUltimate ? 235 : 150, 100);
    }

    public static int scaledCeiling(int nativeParallel, int numerator, int denominator) {
        return PeHatchArithmetic.scaledCeiling(nativeParallel, numerator, denominator);
    }

    public static int ceiling() {
        return Integer.MAX_VALUE;
    }

    // ---------------------------------------------------------------- the godforge family

    /**
     * Whether the <b>Exotic</b> module may take the big parallel path. <b>Off</b>, and deliberately a {@code final}
     * constant rather than a config key: what it guards is a correctness question, not a taste, and the answer has to
     * change together with the module it is about.
     *
     * <p><b>Why this one module and not the family.</b> Melting, Molten and Plasma all hand their batch to
     * {@code ProcessingLogic} and let it decide both the count and the products ({@code MTESmeltingModule:141-150} is
     * the shape all three share), which is exactly what a {@code ParallelHelper} replaces. The Exotic module does not:
     * {@code MTEExoticModule.validateRecipe} makes its own products - {@code dumpFluid(mOutputHatches, ...)} and
     * {@code addOutput(itemStack)} for the randomized inputs it rolled - scaled by its own {@code actualParallel}
     * field ({@code MTEExoticModule:218,251}, i.e. the panel number), and {@code onRecipeStart} charges the wireless
     * network that same figure ({@code :175-189}). Neither reads {@code calculatedEut}, so the {@code calculatedEut = 0}
     * guard at {@code PeGtPrepaidProcessingMixin:121} cannot stop that charge, while this mod's helper withdraws its own
     * batch cost from the same wallet: the player would pay twice and still receive panel-count goods. That is a wrong
     * number, not a missing feature, which is why the answer stays "no" until that module computes its products from
     * the batch it was given.
     */
    public static final boolean PE_EXOTIC_BIG_PARALLEL = false;

    /** {@link BigInteger} view of {@link Long#MAX_VALUE}, the widest count {@code addToRecipeTally(long)} can carry. */
    private static final BigInteger PE_LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    /**
     * The one place this mod decides whether <b>this</b> machine may be served by {@link PeBigRecipeHelper}.
     *
     * <p><b>A class literal, not a package prefix.</b> The godforge family is judged by
     * {@code instanceof MTEBaseModule}, so the answer is "these classes" rather than "whatever happens to live in that
     * package today" - a new module that extends the base gets the same treatment as its siblings, and a class moved to
     * another package keeps the one it has. Nothing about the family disqualifies it: {@code MTEBaseModule} extends
     * {@code TTMultiblockBase}, i.e. a real {@code MTEMultiBlockBase}, with the same output lists, the same
     * {@code ProcessingLogic} seam and the same wireless wallet the other big-parallel hosts use.</p>
     *
     * <p><b>The one exception is a switch about products, not capability.</b> See
     * {@link #PE_EXOTIC_BIG_PARALLEL}; a module it excludes is answered with {@code false} and falls back to GregTech's
     * own helper (see {@link PeUnsupportedBigHelper#pe$degrade}).</p>
     *
     * <p><b>What the panel then shows.</b> A godforge module keeps {@code getActualParallel()} (the
     * {@code min(maxParallel, panel)} figure {@code MTESmeltingModule:147} hands to {@code setMaxParallel}) as its
     * display and as its native ceiling, while a batch served here runs at the count its inputs and the wireless
     * balance allow - which is the point of the feature and also why the two numbers no longer agree. Said out loud
     * once per distinct answer, the way {@link PeBigParallelDuration} explains a raised duration, so the panel reading
     * is not mistaken for a bug.</p>
     */
    public static boolean pe$bigParallelAllowed(IVoidable machine) {
        if (!(machine instanceof MTEBaseModule)) return true;
        if (!PE_EXOTIC_BIG_PARALLEL && machine instanceof MTEExoticModule) return false;
        note(
            "godforgePanel",
            "godforge module on the big parallel path: its panel parallel (getActualParallel) is now a display and the"
                + " native ceiling only, while this batch runs at the count its inputs and the wireless balance allow");
        return true;
    }

    /**
     * Books a <b>settled</b> batch into the godforge module's own statistics: {@code MTEBaseModule.addToPowerTally}
     * ({@code :243-245}) and {@code addToRecipeTally} ({@code :255-257}).
     *
     * <p><b>Why this mod has to do it and the module cannot.</b> Each godforge module books its own batch in
     * {@code onRecipeStart} from {@code calculatedEut} and {@code calculatedParallels}
     * ({@code MTESmeltingModule:111-119}). On this path both figures belong to the helper, not to GregTech: the
     * processing mixin zeroes {@code calculatedEut} before {@code onRecipeStart} runs
     * ({@code PeGtPrepaidProcessingMixin:117-122}, because the EU was already withdrawn here), and
     * {@link PeBigRecipeHelper} deliberately reports {@code currentParallel = 1}. Left alone, every module would add
     * {@code 0} EU and {@code 1} recipe to a panel whose upgrades are driven by those two numbers.</p>
     *
     * <p><b>What is added, and in what unit.</b> {@code power} is the EU this settlement actually withdrew
     * ({@code PeBigRecipeHelper.charge}), which is the same quantity the native path books as {@code EU/t x ticks};
     * {@code parallels} is the batch size, which is what {@code addToRecipeTally} counts on the native path
     * ({@code MTESmeltingModule:118} passes {@code calculatedParallels}). A count above {@code Long.MAX_VALUE}
     * saturates instead of wrapping, because a truncated tally is a wrong number the player cannot tell from a right
     * one.</p>
     *
     * <p><b>Never fatal.</b> A statistics write must not be able to undo a settlement that already happened, so the
     * whole body is guarded; the equality test is the only thing that makes this a godforge concern at all, which is
     * why it lives here instead of in every module.</p>
     */
    public static void pe$recordGodforgeTally(MTEMultiBlockBase machine, BigInteger power, BigInteger parallels) {
        try {
            if (!(machine instanceof MTEBaseModule) || power == null || parallels == null) return;
            final MTEBaseModule module = (MTEBaseModule) machine;
            module.addToPowerTally(power);
            module.addToRecipeTally(parallels.min(PE_LONG_MAX).longValue());
        } catch (Throwable t) {
            PEDiagnostics.note("PeBigParallel.pe$recordGodforgeTally", t);
        }
    }

    // ---------------------------------------------------------------- diagnostics

    private static final String PE_PREFIX = "[PEBig] ";
    /** How often one distinct answer is printed before it goes quiet. */
    private static final int PE_REPEATS = 3;
    /** After that, every this many-th occurrence of the same answer is printed again. */
    private static final int PE_INTERVAL = 200;
    /** Upper bound of the answer table, so the channel cannot grow a map without limit on a long running server. */
    private static final int PE_MAX_KEYS = 16;
    private static final Map<String, int[]> PE_SEEN = new HashMap<>();

    /**
     * Prints one line the first {@value #PE_REPEATS} times per distinct {@code answer}, then every {@value #PE_INTERVAL}th.
     *
     * <p>The key is the answer, never the numbers: a batch of a thousand different parallel counts is one answer and must
     * cost one counter, or this table becomes the leak it exists to avoid.</p>
     */
    public static void note(String answer, String line) {
        try {
            final int seen;
            synchronized (PE_SEEN) {
                int[] counter = PE_SEEN.get(answer);
                if (counter == null) {
                    if (PE_SEEN.size() >= PE_MAX_KEYS) return;
                    counter = new int[1];
                    PE_SEEN.put(answer, counter);
                }
                seen = counter[0]++;
            }
            if (seen < PE_REPEATS || seen % PE_INTERVAL == 0) PELogger.logInfo(PE_PREFIX + line);
        } catch (Throwable ignored) {
            // A diagnostic must never be the reason a recipe check fails.
        }
    }
}
