package moze_intel.projecte.integration.gt;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.world.World;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.metatileentity.implementations.MTEHatchOutputBus;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.RecipeMaps;
import gtnhintergalactic.tile.multi.elevator.TileEntitySpaceElevator;
import moze_intel.projecte.utils.PELogger;
import tectech.thing.metaTileEntity.multi.godforge.MTEForgeOfGods;

/**
 * <b>The parent/child seam, and the one place that decides what a submodule may inherit.</b> Live controller lists supply
 * the parent links, so no world scan and no reflective lookup ever runs on a recipe path.
 *
 * <p><b>Resolution in three steps, cached at each.</b> {@link #refresh} writes {@link #PARENTS} for every module of an
 * adapted controller on that controller's structure check, and that map answers the whole tree on every recipe check
 * afterwards. A module can still be younger than the last check of its controller - a module placed, a controller
 * re-formed, two chunks reloaded in either order - so a miss falls back to the registry of live controllers
 * ({@link #LIVE_PARENTS}) and scans their own module lists for this very module, which is what removes the dependency on
 * refresh timing. A refusal is remembered too ({@link #PARENT_MISSES}), for {@value #PE_PARENT_MISS_TICKS} ticks, so a
 * machine that has no controller pays one map read per check and not one scan. Every mutation of all four tables happens
 * inside the existing {@code synchronized (PARENTS)} blocks; this class owns no second lock.</p>
 *
 * <p><b>The submodule switch is a single gate.</b> {@code PeBigParallel.moduleHost} asks the machine's own hatches first
 * and only then asks {@link #inheritedHost}, so a role used by the block that physically sits in the machine never
 * passes through the gate. Every role that does pass through it is refused when the controller's block switched
 * inheritance off ({@link MTEHatchProjectEBase#pe$childInherit()}). The gate is deliberately role-blind: a rule that
 * named roles would let a row added later escape it, and rows 27/28 keep the one arbitration they already have in
 * {@link #spectralRule} instead of gaining a second priority rule.</p>
 */
public final class PeCelestialModules {

    /** Module to controller, written by {@link #refresh} and by the one scan of {@link #pe$scanParents}. */
    private static final Map<MTEMultiBlockBase, WeakReference<MTEMultiBlockBase>> PARENTS = new WeakHashMap<>();
    private static final Map<MTEMultiBlockBase, List<WeakReference<MTEMultiBlockBase>>> CHILDREN = new WeakHashMap<>();

    private static final Map<MTEMultiBlockBase, List<MTEHatchProjectEBase>> SHARED = new WeakHashMap<>();

    /**
     * The controllers whose module list is worth scanning: filled by {@link #refresh} for every adapted controller, weak
     * keyed like the three tables above so a controller dropped from the world takes its entry with it. Read only on a
     * {@link #PARENTS} miss - a module whose parent is already known never iterates it, which is what keeps the fast path
     * at two map reads.
     */
    private static final Map<MTEMultiBlockBase, Boolean> LIVE_PARENTS = new WeakHashMap<>();

    /** Ticks a refused parent lookup is remembered before the live controllers may be scanned again; see {@link #parentOf}. */
    private static final int PE_PARENT_MISS_TICKS = 20;

    /**
     * Module to the tick its refusal stops counting at, as a one element array for the reason {@code PeBigParallel.PE_SEEN}
     * gives: the table is written on the recipe path, and a boxed {@code Long} per module would be one allocation per
     * refused check instead of one per refusal.
     */
    private static final Map<MTEMultiBlockBase, long[]> PARENT_MISSES = new WeakHashMap<>();

    /**
     * 已经报过「两个热锭角色同时为真」的机器。
     *
     * <p>这条异常每次结算都会被重新读到（两个位就在存档里），所以日志只能出现一次，否则一台坏机器的存档会每 tick
     * 刷一行。弱键与上面几张表同构：机器没了记录跟着消失；值不与键互相引用，没有条目能钉住自己的机器。</p>
     */
    private static final Map<MTEMultiBlockBase, Boolean> PE_HOT_RIVAL_REPORTED = new WeakHashMap<>();

    /**
     * <b>Which controllers can hand their modules to this class</b> - the whole answer to "which submodules are
     * discovered, and does a hand written or third party module have to be registered by hand".
     *
     * <p><b>A module of a listed family is discovered automatically, with no per-module switch.</b> An entry reads the
     * controller's <em>own</em> live module list: {@code MTEForgeOfGods.moduleHatches}, a public
     * {@code ArrayList<MTEBaseModule>} (verified against the reference jar:
     * {@code javap tectech.thing.metaTileEntity.multi.godforge.MTEForgeOfGods} prints
     * {@code public java.util.ArrayList<tectech...MTEBaseModule> moduleHatches;}), and
     * {@code TileEntitySpaceElevator.mProjectModuleHatches}, a public {@code ArrayList<TileEntityModuleBase>} (same
     * check: {@code public java.util.ArrayList<gtnhintergalactic...TileEntityModuleBase> mProjectModuleHatches;}). Both
     * element types extend {@code TTMultiblockBase}, which extends {@code MTEMultiBlockBase}. Neither list is filtered by
     * class: whatever a controller puts in its own list - a module of this mod, a module another mod adds, or a class a
     * future GT wave introduces - is inherited the moment that list holds it and stops being inherited the moment it
     * leaves. Nothing registers a module, and no block has to be switched on to be found; the only per block decision is
     * the switch of the block <em>whose role is inherited</em>.</p>
     *
     * <p><b>A controller family that is not listed here is not adapted at all.</b> {@link #parentOf} has no way to learn
     * the parent, so {@link #inheritedHost} answers {@code null} for its modules and every lookup falls back to the
     * hatches of the machine itself: such a machine behaves exactly like one that never had a controller.</p>
     *
     * <p><b>What a third family owes.</b> One entry in this array and nothing else: (a) a test that claims the controller
     * class with a typed cast - the two entries below are the template - and (b) a getter that returns that controller's
     * own live module list as {@code Iterable<? extends MTEMultiBlockBase>}. Turning the list into a parent relation,
     * sharing the ports and cleaning both up are {@link #refresh}'s job and need no code per family. There is deliberately
     * no registration method: a public one would be an API nothing in the tree calls, and a place where the registered
     * list and the controller's own list could disagree about what "the modules of this controller" means.</p>
     *
     * <p>The table is walked once per structure check of a controller, in declaration order, and the first match wins;
     * an entry's test therefore sits on the same path as the {@code instanceof} it replaces and costs the same.</p>
     */
    private static final PeModuleSource[] PE_MODULE_SOURCES = { new PeForgeOfGodsModules(),
        new PeSpaceElevatorModules() };

    /**
     * The roles whose lookup actually reaches {@link #inheritedHost}, i.e. the rows a submodule can inherit; see
     * {@link #pe$inheritsToSubmodules} for where this list comes from and why it exists next to a role-blind gate.
     */
    private static final HatchRole[] PE_INHERITED_ROLES = { HatchRole.ATOM_SPECTRAL,
        HatchRole.SPECTRAL_DECOMPOSITION, HatchRole.HYPERSPACETIME_BOOST, HatchRole.SPACETIME_STASIS,
        HatchRole.PROBABILITY_COLLAPSE, HatchRole.MULTIVERSE_COLLAPSE, HatchRole.BOUNDLESS_HARMONY,
        HatchRole.CELESTIAL_DIVERGENCE, HatchRole.COSMIC_ENERGY, HatchRole.INFINITE_PARALLEL };

    /**
     * The last debug line printed per module and role, so the {@link #inheritedHost} channel prints one line per
     * <em>answer</em> instead of one per lookup; see {@link #pe$noteInherit}. Weak keyed, written only while
     * {@code GTHatchConfig.debug()} is on, and sized by the role count so it cannot grow a map per call.
     */
    private static final Map<MTEMultiBlockBase, String[]> PE_LAST_ANSWER = new WeakHashMap<>();
    /** {@link HatchRole#values()} length, resolved once: the arrays above are indexed by {@link HatchRole#ordinal()}. */
    private static final int PE_ROLE_COUNT = HatchRole.values().length;

    private PeCelestialModules() {}

    /**
     * Records a controller that a structure check just collected a block for, so its modules resolve their parent
     * without waiting for the controller's own tick hook.
     *
     * <p>{@code HatchRoles.pe$attach} is the one place that runs on every structure check of every host and already knows
     * both the machine and the block it collected, which makes it the earliest point at which a formed controller's
     * module list exists. {@link #refresh} is idempotent - it rebuilds the links of exactly this controller and returns
     * at once when the set is unchanged - so one extra call per structure check costs one list walk.</p>
     */
    public static void pe$registerController(MTEMultiBlockBase machine) {
        if (machine == null || pe$modulesOf(machine) == null) return;
        refresh(machine);
    }

    /**
     * Gives one controller's module list its parent links, port shares and cleanup, and registers the controller as a
     * scan candidate for modules whose fast path entry is missing; see {@link #parentOf}.
     *
     * <p>The cleanup half is what keeps the tables honest: a module that left the list, or a controller that stopped
     * being formed, drops its link here, so no module keeps inheriting a hatch of a controller it is no longer part
     * of.</p>
     */
    public static void refresh(MTEMultiBlockBase parent) {
        final Iterable<? extends MTEMultiBlockBase> modules = pe$modulesOf(parent);
        if (modules == null) return;
        synchronized (PARENTS) {
            LIVE_PARENTS.put(parent, Boolean.TRUE);
            final List<WeakReference<MTEMultiBlockBase>> previous = CHILDREN.remove(parent);
            if (previous != null) for (WeakReference<MTEMultiBlockBase> ref : previous) {
                final MTEMultiBlockBase child = ref.get();
                final WeakReference<MTEMultiBlockBase> link = PARENTS.get(child);
                if (link != null && link.get() == parent) {
                    PARENTS.remove(child);
                    clearShared(child);
                }
            }
            if (!parent.mMachine) return;
            final List<WeakReference<MTEMultiBlockBase>> current = new ArrayList<>();
            final WeakReference<MTEMultiBlockBase> link = new WeakReference<>(parent);
            for (MTEMultiBlockBase child : modules) {
                if (child == null || child == parent) continue;
                PARENTS.put(child, link);
                PARENT_MISSES.remove(child);
                current.add(new WeakReference<>(child));
                sharePorts(child);
            }
            if (!current.isEmpty()) CHILDREN.put(parent, current);
        }
    }

    /**
     * The live module list of {@code controller}, through the first {@link #PE_MODULE_SOURCES} entry that claims it, or
     * {@code null} when this class adapts no family the controller belongs to.
     */
    private static Iterable<? extends MTEMultiBlockBase> pe$modulesOf(MTEMultiBlockBase controller) {
        if (controller == null) return null;
        for (PeModuleSource source : PE_MODULE_SOURCES) {
            if (source.pe$isController(controller)) return source.pe$modules(controller);
        }
        return null;
    }

    /**
     * Hard cap on the rows {@link #pe$panelModules} hands the role panel: the panel draws eight per page and reads the
     * list only to count pages, so a controller would have to hold 64 modules before this truncates anything - and
     * neither family comes close (the Forge of the Gods bounds {@code moduleHatches} with {@code maxModuleCount}, the
     * space elevator bounds {@code mProjectModuleHatches} with {@code ElevatorUtil.getModuleSlotsUnlocked(motorTier)}).
     */
    private static final int PE_PANEL_MODULES_MAX = 64;

    /**
     * The modules {@code controller} lists right now, for the role panel's submodule section - <b>the same list</b>
     * {@link #refresh} turns into parent links and the gate resolves a controller through, read again instead of cached
     * so the section never shows a module that has left.
     *
     * <p>Server thread only: it is called while one open packet is built, on the thread that forms the machine and
     * mutates that list, so no monitor is taken here. Copied into at most {@link #PE_PANEL_MODULES_MAX} entries because
     * the result is what a packet carries.</p>
     */
    public static List<MTEMultiBlockBase> pe$panelModules(MTEMultiBlockBase controller) {
        final Iterable<? extends MTEMultiBlockBase> modules = pe$modulesOf(controller);
        if (modules == null) return Collections.emptyList();
        final List<MTEMultiBlockBase> listed = new ArrayList<>();
        for (MTEMultiBlockBase module : modules) {
            if (module == null || module == controller) continue;
            listed.add(module);
            if (listed.size() >= PE_PANEL_MODULES_MAX) break;
        }
        return listed;
    }

    public static void clearShared(MTEMultiBlockBase child) {
        final List<MTEHatchProjectEBase> previous = SHARED.remove(child);
        if (previous == null) return;
        for (MTEHatchProjectEBase hatch : previous) {
            child.mOutputBusses.remove(hatch);
            child.mDualInputHatches.remove(hatch);
            for (Object port : hatch.pe$ports().values()) {
                child.mInputBusses.remove(port);
                child.mInputHatches.remove(port);
                child.mOutputBusses.remove(port);
                child.mOutputHatches.remove(port);
                child.mEnergyHatches.remove(port);
                child.mMaintenanceHatches.remove(port);
                child.mMufflerHatches.remove(port);
            }
        }
    }

    /**
     * The runtime half of the port share: resolves the controller through the gate, writes its blocks into the
     * module's lists, and drops the share once the module belongs to no controller any more.
     *
     * <p><b>Why "not connected" is not on its own a reason to clear.</b> This method is also called from the return of
     * {@code TTMultiblockBase.structureCheck_EM} ({@code PeGtTTHatchRoleMixin:107-111}), i.e. from inside the very
     * {@code checkMachine_EM} call whose head already performed the structure-time share
     * ({@link #pe$sharePortsForStructure}). The two differ in exactly one input: the connection flag that
     * {@link #parentOf} reads and that the <em>controller's own tick</em> writes
     * ({@code MTEForgeOfGods.java:570-589} and {@code TileEntitySpaceElevator.java:550-599} calling
     * {@code MTEBaseModule.java:135-141}), so on the first form of a module it is still off while the module is
     * already listed by a formed controller. Clearing on that answer alone would undo the share the same call depends
     * on - the exotic module's test at {@code MTEBaseModule.java:306-311} runs two lines after that return - and the
     * module would fail on a list it had just been given. The clear is therefore skipped while the
     * <em>structural</em> answer still names a formed controller, the same answer the structure-time path uses, so the
     * two halves cannot disagree about who belongs to whom.</p>
     *
     * <p><b>What still cleans up.</b> A module that really leaves the controller resolves to no structural parent:
     * {@link #refresh} drops its link and calls {@link #clearShared} when the controller's own list no longer holds it,
     * the next call here clears it once nothing structural answers, and {@code PeGtTTHatchRoleMixin:100-105} clears it
     * at the head of every {@code clearHatches_EM} regardless. When an inherited <em>role</em> stops applying is
     * untouched: that is {@link #parentOf}, which still refuses a disconnected module before any list is read.</p>
     */
    public static void sharePorts(MTEMultiBlockBase child) {
        final MTEMultiBlockBase parent = parentOf(child);
        if (parent != null) {
            pe$shareInto(child, parent, false);
            return;
        }
        // Only the connection veto can have answered "no controller" for a module that still belongs to a formed one.
        // That is not a structural reason, so it must not cost the share this same check was just given (see above).
        if (pe$structuralParent(child) != null) return;
        if (SHARED.containsKey(child)) clearShared(child);
    }

    /**
     * <b>The structure-time half of the port share: the same work as {@link #sharePorts}, resolved without the
     * connection veto.</b> Called from the head of a module's own {@code checkMachine_EM} so that the controller's
     * chamber block is already in the module's GregTech lists when the module's own "do I have an output" test runs.
     *
     * <p><b>Why the veto cannot be asked here.</b> {@link #parentOf} refuses a module whose
     * {@link PeCelestialConnection#pe$celestialConnected()} is off, and that flag is written by the <em>controller's
     * own tick</em> - {@code MTEForgeOfGods.java:570-589} and {@code TileEntitySpaceElevator.java:550-599} call
     * {@code connect()} / {@code disconnect()} ({@code MTEBaseModule.java:135-141}, the field at :71) - while the
     * module's structure check is driven by the module's own tick or by a block update. The two events are therefore
     * not ordered: on the first form of a module the controller has not marked it yet, so the veto would answer "no
     * controller" for exactly the machine that does have one. The test that reads the lists is not a later event
     * either: {@code MTEBaseModule.checkMachine_EM} (:300-314) runs the exotic module's {@code mOutputHatches.isEmpty()
     * || mOutputBusses.isEmpty()} shape at :306-311 <em>inside</em> the same call whose structure check would have
     * shared the ports, and {@code TileEntityModulePump.checkMachine_EM} (:189-202) reads {@code mOutputHatches} at
     * :192-199 to decide {@code hasMeOutputHatch}, which its recipe path (:138-153) then uses to pick the output
     * route. A share that only happens afterwards cannot answer either question.</p>
     *
     * <p><b>What is still refused, and why the answer cannot drift.</b> Only the <em>connection</em> veto is dropped;
     * both structural vetoes of {@link #parentOf} are applied here unchanged - the controller must be formed
     * ({@code mMachine}) and its base tile alive and not dead - so a module of an unformed controller still gets
     * nothing, exactly as through the gate. The resolution is {@link #resolveParent}, the same three step resolution
     * the gate uses (cached link, then one scan of the live controllers, then an expiring refusal), so a module the
     * runtime path cannot resolve is not resolved here either. The write itself is {@link #pe$shareInto}, one body
     * shared with {@link #sharePorts}: the lists are only ever appended to ({@code HatchRoles#share}, :298-311) and
     * {@link #clearShared} still removes every entry of both, so nothing here can make the runtime path answer
     * differently from what it answered before.</p>
     *
     * <p><b>Why it does nothing when nothing is resolvable.</b> A module whose controller is younger than the last
     * {@link #refresh} - or which is being checked while its controller is unformed - returns here and keeps whatever
     * {@link #SHARED} says: no clear, no exception. Clearing instead would drop a working share on the one structure
     * check that happens to run before the controller has finished forming, and the next
     * {@code structureCheck_EM} would have to rebuild it.</p>
     *
     * <p><b>Cost.</b> One structure check of one module, not a tick: GregTech clears the lists and re-checks at :509
     * of {@code MTEMultiBlockBase} only when the structure changed or a force reset was asked, and TecTech's own
     * cycle at {@code TTMultiblockBase}:960-969 runs on the {@code mUpdate} countdown. The body is the one
     * {@link #sharePorts} already runs and allocates the same short candidate list. This half writes even when the set
     * is unchanged, because it cannot trust the bookkeeping to be in step with the lists: GregTech's own
     * {@code clearHatches()} ({@code MTEMultiBlockBase}:484-499, called at :509) empties them and is <em>not</em>
     * {@code clearHatches_EM}, so the only hook that could have dropped {@link #SHARED} with them
     * ({@code PeGtTTHatchRoleMixin:100-105}) does not run on that path - and an unchanged-set answer would then leave a
     * module with empty lists and a table that says it is served. Server thread only, by the callers' own guards
     * ({@code MTEMultiBlockBase}:506, {@code TTMultiblockBase}:954), so no lock is taken beyond the one
     * {@link #resolveParent} already takes.</p>
     */
    public static void pe$sharePortsForStructure(MTEMultiBlockBase child) {
        final MTEMultiBlockBase parent = pe$structuralParent(child);
        if (parent == null) return;
        try {
            pe$shareInto(child, parent, true);
        } catch (Throwable t) {
            // A share that fails costs the share, never the structure check it was asked from: an escaping throwable
            // here would abort checkMachine_EM and void a machine that is structurally complete (see PEDiagnostics).
            PEDiagnostics.note("PeCelestialModules.pe$sharePortsForStructure", t);
        }
    }

    /**
     * The one body of the share, entered from both halves: the runtime gate ({@link #sharePorts}) and the structure
     * check ({@link #pe$sharePortsForStructure}), so the two cannot put different blocks into the same lists.
     *
     * <p>The candidate set is read from the <em>controller's</em> lists, which is what keeps a block that is no longer
     * part of the controller out of a module: {@code PeBigParallel.attached} (:101-110) answers only for a block the
     * controller itself holds, and {@code isValid()} drops a removed one. An unchanged set returns at once, so the
     * cleanup below only runs when the answer really changed - except for {@code force}, which
     * {@link #pe$sharePortsForStructure} passes because its caller has just been handed emptied lists and cannot read
     * the set back (see the cost paragraph there).</p>
     */
    private static void pe$shareInto(MTEMultiBlockBase child, MTEMultiBlockBase parent, boolean force) {
        final List<MTEHatchProjectEBase> shared = new ArrayList<>();
        for (MTEHatchProjectEBase hatch : PeBigParallel.hatches(parent)) {
            if (hatch.isValid() && PeBigParallel.attached(parent, hatch)) shared.add(hatch);
        }
        if (!force && shared.equals(SHARED.get(child))) return;
        clearShared(child);
        for (MTEHatchProjectEBase hatch : shared) HatchRoles.share(child, hatch);
        if (!shared.isEmpty()) SHARED.put(child, shared);
    }

    /**
     * The controller {@code child} belongs to <em>structurally</em>: the resolution of {@link #resolveParent} with both
     * vetoes of {@link #parentOf} applied and the connection veto left out. One helper so the structure-time share and
     * {@link #sharePorts}'s cleanup question cannot answer differently.
     *
     * <p>Not a relaxation of the gate: {@code mMachine} and a live, non-dead base tile are still required, so an
     * unformed controller is never a structural parent, and a module it does not list resolves to {@code null} exactly
     * as through {@code parentOf}. Returns {@code null} when the feature is off, which keeps the master switch ahead of
     * every read this class does.</p>
     */
    private static MTEMultiBlockBase pe$structuralParent(MTEMultiBlockBase child) {
        if (child == null || !GTHatchConfig.enabled()) return null;
        final MTEMultiBlockBase parent = resolveParent(child);
        if (parent == null || !parent.mMachine) return null;
        final IGregTechTileEntity base = parent.getBaseMetaTileEntity();
        if (base == null || base.isDead()) return null;
        return parent;
    }

    /**
     * The controller {@code machine} belongs to, or {@code null}; the resolution itself is {@link #resolveParent} and the
     * rules that decide whether a resolved controller counts are applied here, once, for every caller.
     *
     * <p>Both vetoes are the ones this class has always applied and neither is relaxed by the scan added below: a
     * {@link PeCelestialConnection} that reports itself disconnected is not a child at all, and a controller that is not
     * formed, or whose tile is dead, is not a parent - the scan may <em>find</em> such a controller, it can never admit
     * one the fast path would have refused.</p>
     */
    private static MTEMultiBlockBase parentOf(IVoidable machine) {
        if (!(machine instanceof MTEMultiBlockBase) || !GTHatchConfig.enabled()) return null;
        if (machine instanceof PeCelestialConnection && !((PeCelestialConnection) machine).pe$celestialConnected())
            return null;
        final MTEMultiBlockBase parent = resolveParent((MTEMultiBlockBase) machine);
        if (parent == null || !parent.mMachine) return null;
        if (parent.getBaseMetaTileEntity() == null || parent.getBaseMetaTileEntity().isDead()) return null;
        return parent;
    }

    /**
     * The three step resolution: {@link #PARENTS}, then one scan of the live controllers, then a refusal that expires.
     *
     * <p><b>Why the fallback exists at all.</b> {@link #refresh} is the only writer of {@link #PARENTS} and it runs on a
     * structure check of the <em>controller</em>. A module placed after that check - or a controller whose chunk loaded
     * after the module's - is a module {@code PARENTS} has never heard of, and before this fallback every inherited role
     * silently vanished until the player re-formed the controller. That is a timing dependency, so a miss now asks the
     * controllers themselves, whose module lists are the same data {@code refresh} reads.</p>
     *
     * <p><b>Why the scan is bounded twice.</b> It runs only on a miss (a hit returns above it), and a miss costs at most
     * one scan per {@value #PE_PARENT_MISS_TICKS} ticks per module ({@link #PARENT_MISSES}). A hit is cached in
     * {@code PARENTS} and listed in {@code CHILDREN} of the controller it was found under, so the cleanup of
     * {@link #refresh} treats it exactly like a link it had written itself and the next cycle needs no scan at all.</p>
     */
    private static MTEMultiBlockBase resolveParent(MTEMultiBlockBase child) {
        synchronized (PARENTS) {
            final WeakReference<MTEMultiBlockBase> link = PARENTS.get(child);
            final MTEMultiBlockBase known = link == null ? null : link.get();
            if (known != null) return known;
            final long now = pe$tick(child);
            final long[] miss = PARENT_MISSES.get(child);
            if (miss != null && now < miss[0]) return null;
            final MTEMultiBlockBase found = pe$scanParents(child);
            if (found == null) {
                PARENT_MISSES.put(child, new long[] { now + PE_PARENT_MISS_TICKS });
                return null;
            }
            PARENT_MISSES.remove(child);
            PARENTS.put(child, new WeakReference<>(found));
            final List<WeakReference<MTEMultiBlockBase>> siblings = CHILDREN.get(found);
            // A null list cannot happen for a controller the scan just found this module in: refresh stores the list it
            // walked, so the list exists whenever a module is in it.
            if (siblings != null) siblings.add(new WeakReference<>(child));
            return found;
        }
    }

    /**
     * Looks for {@code child} in the own module lists of the live controllers; the fallback of {@link #resolveParent},
     * which calls it inside {@code synchronized (PARENTS)} - the only context this method may run in, because it walks a
     * table that {@link #refresh} writes.
     *
     * <p>Bounded by construction: the outer loop walks one entry per controller that was ever refreshed, the inner loop
     * one iteration per module of that controller's own list, and there is no nesting beyond that.</p>
     */
    private static MTEMultiBlockBase pe$scanParents(MTEMultiBlockBase child) {
        for (MTEMultiBlockBase controller : LIVE_PARENTS.keySet()) {
            if (controller == null || controller == child) continue;
            final Iterable<? extends MTEMultiBlockBase> modules = pe$modulesOf(controller);
            if (modules == null) continue;
            for (MTEMultiBlockBase module : modules) {
                if (module == child) return controller;
            }
        }
        return null;
    }

    /** The world time a refusal is measured against; a module with no world answers 0, which keeps its refusal alive. */
    private static long pe$tick(MTEMultiBlockBase child) {
        final IGregTechTileEntity base = child.getBaseMetaTileEntity();
        if (base == null) return 0L;
        final World world = base.getWorld();
        return world == null ? 0L : world.getTotalWorldTime();
    }

    /**
     * The block of the controller that carries {@code role} for {@code machine} - <b>the one inherited-role gate</b>.
     *
     * <p><b>Local use never passes through here.</b> {@code PeBigParallel.moduleHost} asks
     * {@link PeBigParallel#localModuleHost} first, which reads the blocks physically attached to {@code machine}; only when
     * that answers {@code null} does the lookup continue into this method, which reads the controller's list. A block
     * sitting in the machine that uses its own role is therefore paid exactly as it was before this gate existed, whatever
     * its switch says - the switch is a function gate and never a role or structure gate.</p>
     *
     * <p><b>Every role is gated, by the parent block's switch and its exclusion list and by nothing else.</b> There is
     * no list of inheritable roles here: whatever role a caller asks for is inherited while
     * {@link MTEHatchProjectEBase#pe$childInherit()} is on (NBT {@code peChildInherit}, on when the key is absent) and
     * this module is not excluded ({@link MTEHatchProjectEBase#pe$childExcluded}), and refused otherwise. One gate is what keeps the rule
     * from drifting per row, and rows 27/28 keep their existing single arbitration in {@link #spectralRule}: switching
     * inheritance off removes one of the two candidates there instead of introducing a second priority rule.</p>
     */
    public static MTEHatchProjectEBase inheritedHost(IVoidable machine, HatchRole role) {
        // The whole feature off is not a refusal to explain: nothing is inherited because nothing of this mod exists.
        if (!GTHatchConfig.enabled()) return null;
        final MTEMultiBlockBase parent = pe$parentForInheritance(machine);
        if (parent == null) {
            pe$noteInherit(machine, role, null, null, "no live controller lists this module");
            return null;
        }
        final MTEHatchProjectEBase host = PeBigParallel.localModuleHost(parent, role);
        if (host == null) {
            pe$noteInherit(machine, role, parent, null, "the controller lists no block carrying this role");
            return null;
        }
        // parentOf only answers a controller for a child that is an MTEMultiBlockBase, so this cast is total here.
        if (!pe$childAllowed(host, (MTEMultiBlockBase) machine)) {
            pe$noteInherit(
                machine,
                role,
                parent,
                host,
                "the block carrying this role does not serve this submodule: switch off or excluded");
            return null;
        }
        pe$noteInherit(machine, role, parent, host, "inherited");
        return host;
    }

    /**
     * The controller a role lookup may inherit from: the runtime relation first, then the structural one.
     *
     * <p><b>Why the structural fallback is not optional.</b> {@link #parentOf} refuses a module whose
     * {@link PeCelestialConnection#pe$celestialConnected()} is still false, and that flag is written by the
     * <em>controller's own tick</em> - {@code MTEForgeOfGods.java:570-589} and {@code TileEntitySpaceElevator.java:550-599}
     * call {@code connect()} / {@code disconnect()}. A module's recipe check is driven by the module's tick, so on the
     * very tick a controller re-connects its modules, or on the first join of a reloaded structure, the recipe of a module
     * is already running while the flag still reads false for it. Refusing there costs a whole bonus on a machine that is
     * running, which is the failure this method exists to remove. The structural relation is the same one the port share
     * already trusts ({@link #pe$sharePortsForStructure}), and it keeps both structural vetoes: the controller must be
     * formed and its base tile alive. Inheriting a role into a module that is <em>not</em> running cannot be observed:
     * a disconnected module executes no recipe, so nothing consumes the role.</p>
     */
    private static MTEMultiBlockBase pe$parentForInheritance(IVoidable machine) {
        final MTEMultiBlockBase runtime = parentOf(machine);
        if (runtime != null) return runtime;
        return machine instanceof MTEMultiBlockBase ? pe$structuralParent((MTEMultiBlockBase) machine) : null;
    }

    /**
     * <b>The one place that decides whether a controller's block serves one particular submodule</b>, and the reason
     * {@link #inheritedHost} asks nothing else.
     *
     * <p>The answer is two conditions and no third: the block's master switch is on
     * ({@link MTEHatchProjectEBase#pe$childInherit()}, NBT {@code peChildInherit}, on when the key is absent) <b>and</b>
     * this one submodule is not on the block's exclusion list
     * ({@link MTEHatchProjectEBase#pe$childExcluded(MTEMultiBlockBase)}, NBT {@code peChildExclude}). That is what lets an
     * owner keep a controller's chamber working for every module but one without placing a chamber in that module and
     * without a per-module block: the exclusion is a property of the chamber, decided per submodule, and nothing about
     * the submodule itself is read, stored on it or changed.</p>
     *
     * <p><b>Why it is handed the child and not a boolean.</b> The per-submodule decision is taken on the submodule's
     * identity, and a submodule is identified by its controller block's coordinates, which survive a save, a restart and
     * a reload where object identity does not - so the predicate receives the module itself and reads those coordinates
     * from its base tile. The exclusion lookup is one set lookup ({@code MTEHatchProjectEBase#pe$childExcluded}) with no
     * allocation, and a block that excludes nothing pays one array length test.</p>
     *
     * <p>One call site on purpose: {@link #inheritedHost} asks this once, after the local lookup has already answered
     * {@code null}, so no role can be gated twice and none can escape the gate. A hatch that physically sits in the
     * machine never reaches this method at all, which is why the exclusion can never affect local use.</p>
     */
    private static boolean pe$childAllowed(MTEHatchProjectEBase hatch, MTEMultiBlockBase child) {
        return hatch.pe$childInherit() && !hatch.pe$childExcluded(child);
    }

    /**
     * Prints the one debug line of an inheritance answer - module class, controller class, role, the parent block's switch
     * state and the reason - and prints it <b>once per answer</b>, not once per lookup.
     *
     * <p>The dedupe is what makes the sentence "one line per newly resolved or newly refused inheritance" true on a
     * server that runs for weeks: {@link #inheritedHost} is asked on every recipe check of every module, so an
     * unthrottled line would be the leak the diagnostic exists to avoid. The last line is remembered per module and role
     * ({@link #PE_LAST_ANSWER}), so the channel speaks when an answer changes - a module resolved, a switch flipped, a
     * controller lost - and stays silent while it does not. The table is written under the same monitor as every other
     * table of this class and only while {@code debug} is on; the log call itself is made outside it, so a slow disk never
     * holds a recipe check.</p>
     */
    private static void pe$noteInherit(IVoidable machine, HatchRole role, MTEMultiBlockBase parent,
        MTEHatchProjectEBase host, String reason) {
        if (!GTHatchConfig.debug() || role == null || !(machine instanceof MTEMultiBlockBase)) return;
        final String line = "[PEInherit] " + role.name() + " module=" + pe$className(machine) + " parent="
            + pe$className(parent) + " switch=" + (host == null ? "-" : (host.pe$childInherit() ? "on" : "off"))
            + " answer=" + reason;
        synchronized (PARENTS) {
            String[] answers = PE_LAST_ANSWER.get(machine);
            if (answers == null) {
                answers = new String[PE_ROLE_COUNT];
                PE_LAST_ANSWER.put((MTEMultiBlockBase) machine, answers);
            }
            if (line.equals(answers[role.ordinal()])) return;
            answers[role.ordinal()] = line;
        }
        PELogger.logInfo(line);
    }

    private static String pe$className(Object of) {
        return of == null ? "-" : of.getClass().getName();
    }

    public static boolean enabled(IVoidable machine, HatchRole role) {
        return PeBigParallel.moduleHost(machine, role) != null || inheritedHost(machine, role) != null;
    }

    /**
     * Whether {@code supportedMask} holds at least one role whose lookup reaches {@link #inheritedHost}, i.e. whether the
     * panel's submodule row has anything to switch on a block carrying that mask.
     *
     * <p><b>Why a list exists here when the gate has none.</b> The gate must not name roles - a row added to the tree
     * later would otherwise escape it - but the panel has to decide whether to draw the row at all, and that needs the
     * opposite answer: which roles a module ever asks a controller's block for. The array is read by the panel and by
     * nothing else; no inheritance decision consults it, so a newly inheritable row that is missing here still works, it
     * only does not make the panel offer the switch on a block that carries that row alone.</p>
     *
     * <p>The ten entries are the rows the tree reads through {@code PeBigParallel.moduleHost} (local, then inherited)
     * today: {@code ATOM_SPECTRAL} and {@code SPECTRAL_DECOMPOSITION} through {@link #spectralRule},
     * {@code HYPERSPACETIME_BOOST} through {@link #boost}, {@code SPACETIME_STASIS} through {@link #enabled},
     * {@code INFINITE_PARALLEL} through {@code PeBigParallel.hostOf}, and {@code PROBABILITY_COLLAPSE},
     * {@code MULTIVERSE_COLLAPSE}, {@code BOUNDLESS_HARMONY}, {@code CELESTIAL_DIVERGENCE} and {@code COSMIC_ENERGY}
     * through the recipe mixins that ask {@code moduleHost} directly.</p>
     */
    public static boolean pe$inheritsToSubmodules(long[] supportedMask) {
        for (HatchRole role : PE_INHERITED_ROLES) {
            if (HatchRole.has(supportedMask, role)) return true;
        }
        return false;
    }

    /**
     * The single arbitration point for the two spectral bonuses: pan-galactic wins, then atom, else none.
     *
     * <p>Priority lives here and nowhere else, so every caller asks one question instead of re-deriving an order
     * that could drift between the recipe, ledger and read boundaries. Because a single rule is returned, the
     * bonuses never stack: a machine that somehow hosts both hatches is paid through
     * {@link HatchRole#SPECTRAL_DECOMPOSITION} only, and no caller may apply the other formula afterwards - that
     * would apply a bonus on a bonus. {@code null} means "no spectral bonus at all"; callers treat it as "leave the
     * amount untouched", which is why it is a distinct answer and not a default formula.
     *
     * <p><b>Why the exponent and the order are resolved here too.</b> The pan-galactic row is the adjustable one, so
     * both of its parameters are read from the block that carries it and travel with the role in a
     * {@link PeSpectralRule}. Reading them at each of the five amplifying boundaries would let two of them see
     * different panel values for the same settlement, and the two parameters would be free to disagree with each
     * other; the red-matter row is fixed and takes {@link PeSpectralRule#DEFAULT_EXPONENT_MILLI} and the historical
     * order, because its formula is still the linear ceil(5n/4) and a panel must not be able to move it.
     *
     * <p><b>Why one host lookup serves both.</b> {@code moduleHost} walks the local block, then the controller the
     * machine inherits from, so asking it twice per settlement would be two walks that could answer differently if a
     * block is broken or replaced in between. The block is therefore looked up once and both fields are read off the
     * same object, which is the same argument value equality makes for the rule itself.
     *
     * <p><b>Why the fallbacks are the historical values.</b> Falling back is safe because the caller has already
     * established that row 27 is enabled on this machine: the only way {@code moduleHost} is still null here is an
     * enablement inherited from a controller module whose own block is not local to this machine, and 1250 plus the
     * parallel-first order is exactly what such a machine paid before either parameter became settable. So an
     * unreadable block keeps the settled behaviour instead of failing the settlement or silently paying the panel's
     * minimum.
     */
    public static PeSpectralRule spectralRule(IVoidable machine) {
        if (enabled(machine, HatchRole.SPECTRAL_DECOMPOSITION)) {
            final MTEHatchProjectEBase host = PeBigParallel.moduleHost(machine, HatchRole.SPECTRAL_DECOMPOSITION);
            // Both answers are spelled through the block form below, so "row 27 wins and row 28 is then not paid" is
            // written once; the unreadable-block case keeps the historical values it always fell back to.
            return host == null
                ? spectralRule(true, PeSpectralRule.DEFAULT_EXPONENT_MILLI,
                    MTEHatchProjectEBase.PE_SPECTRAL_PARALLEL_FIRST, false)
                : spectralRule(true, host.pe$spectralExponent(), host.pe$spectralOrder(), false);
        }
        return spectralRule(false, PeSpectralRule.DEFAULT_EXPONENT_MILLI,
            MTEHatchProjectEBase.PE_SPECTRAL_PARALLEL_FIRST, enabled(machine, HatchRole.ATOM_SPECTRAL));
    }

    /**
     * The same arbitration for a boundary whose hatch <em>is</em> the block carrying the row, i.e. one that has no
     * controller to ask: pan-galactic first with its own exponent and order, then atom at its fixed formula, else
     * {@code null}.
     *
     * <p>{@link #spectralRule(IVoidable)} is the machine form and resolves which block owns the row before asking it;
     * this form takes that answer as four arguments. It exists because {@code PeBigParallel.moduleHost} needs an
     * {@link IVoidable}, while the private ports of one block ({@code HatchRole#PURE_DAISY_FIELD},
     * {@code GAIA_NIGHTMARE}, {@code VIOLENT_MOON}, the two alchemy rows) hold nothing but their own
     * {@code MTEHatchProjectEBase} - and that block carries the row itself when the structure has one on the same
     * hatch, which is the case this answers. It is deliberately <em>not</em> a second priority rule: the machine form
     * is spelled through it, so the two can never order rows 27 and 28 differently.</p>
     */
    public static PeSpectralRule spectralRule(boolean panGalactic, int exponentMilli, int order, boolean atom) {
        if (panGalactic) return PeSpectralRule.of(HatchRole.SPECTRAL_DECOMPOSITION, exponentMilli, order);
        if (atom) return PeSpectralRule.of(HatchRole.ATOM_SPECTRAL, PeSpectralRule.DEFAULT_EXPONENT_MILLI);
        return null;
    }

    /**
     * 这台机器该用哪种热锭转换模式，或 null（不转换）。
     *
     * <p><b>为什么按配方表身份判定主机。</b>高炉这一族在 GTNH 里有好几支——GT 自己的工业高炉、GT++ 的进阶高炉、
     * Bartworks 的巨型高炉、TecTech 的熔炼模块——它们共同的东西只有一个：同一个配方表对象。
     * {@code MTEMultiBlockBase#getRecipeMap()} 交出的正是这台机器当前选中的那张表（同一个 {@code RecipeMap} 引用，见
     * {@code MTEHatchProjectEBase#pe$hostOwned}），所以 {@code == RecipeMaps.blastFurnaceRecipes} 一句就覆盖全部，并且
     * 连玩家自己切过模式的熔炼模块也自动算在内。按机器类名判定要维护一张名单，漏一个就是「角色的开关亮着，产物却
     * 没换」；而配方表本身一个字节都不动——NEI 仍然显示热锭，改写只发生在结算边界
     * （{@code PeGtSpectralBatchMixin#pe$settleSpectral}）。</p>
     *
     * <p><b>为什么扫自己的输出总线，而不是走 {@link #enabled}。</b>这两个角色都是 {@code Target.OUTPUT_BUS} 行，只由
     * 泛银河天界仓室携带（{@code MTEHatchPanGalactic#pe$supportedRoles}），所以 {@code mOutputBusses} 就是它们的权威
     * 列表；{@code enabled} 走的是 {@code PeBigParallel.moduleHost}，那条路读 {@code PE_HOSTS} 这张由挂载事件填的表，
     * 一个还没登记过的仓室会让角色静默失效，而且它会把控制器的同名角色继承给子模块——一个没有高炉配方表的模块不该
     * 因为站在高炉里就获得这个模式。这里读的是仓室自己的位（{@code pe$roleEnabled}），判定与所有其它读者一致，包括
     * {@code gt_hatch.cfg} 里的总开关。</p>
     *
     * <p><b>为什么两个都为真时取 ordinal 较小的那个。</b>互斥由 {@code pe$rival} 在切换时强制，正常路径到不了这里；
     * 但存档来自玩家（改过的 NBT、删掉一半的配置），所以「两个位同时亮」必须有一个确定的答案，而不是由
     * {@code mOutputBusses} 的遍历顺序决定。ordinal 较小的 {@link HatchRole#HOT_INGOT_ZERO_COOLING} 胜出，并把这
     * 条异常记一次日志（见 {@link #PE_HOT_RIVAL_REPORTED}）。</p>
     *
     * <p><b>成本。</b>先比配方表：非高炉的主机每次早退在一次虚拟调用加一次引用比较上，一秒也走不到总线扫描；高炉则
     * 走一遍自己的输出总线表（通常一到两个元素），每个元素只做一次 {@code instanceof} 和一次位与。</p>
     */
    public static PeHotIngotConversion.Mode hotIngotMode(IVoidable machine) {
        if (!(machine instanceof MTEMultiBlockBase)) return null;
        final MTEMultiBlockBase host = (MTEMultiBlockBase) machine;
        if (host.getRecipeMap() != RecipeMaps.blastFurnaceRecipes) return null;
        if (host.mOutputBusses == null) return null;
        boolean cooling = false;
        boolean transfer = false;
        for (MTEHatchOutputBus bus : host.mOutputBusses) {
            if (!(bus instanceof MTEHatchProjectEBase)) continue;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) bus;
            cooling |= hatch.pe$roleEnabled(HatchRole.HOT_INGOT_ZERO_COOLING);
            transfer |= hatch.pe$roleEnabled(HatchRole.HOT_INGOT_HEAT_TRANSFER);
            // 两个都亮了就没有更多可学的：剩下的仓室改变不了下面的仲裁
            if (cooling && transfer) break;
        }
        if (cooling && transfer) {
            pe$reportHotRival(host);
            return PeHotIngotConversion.Mode.ZERO_COOLING;
        }
        if (cooling) return PeHotIngotConversion.Mode.ZERO_COOLING;
        if (transfer) return PeHotIngotConversion.Mode.HEAT_TRANSFER;
        return null;
    }

    /**
     * 两个热锭角色同时为真：每台机器只报一行，取 ordinal 较小者的决定在 {@link #hotIngotMode} 的调用点。
     *
     * <p>用 warn 而不是 info，是因为这是数据异常而不是诊断：{@code [PE} 开头的 info 会被
     * {@code gt_hatch.cfg: diagnostics=false} 吞掉，而一条「存档里两个互斥角色同时开着」的记录恰恰是关掉诊断时也
     * 应该留下的。锁只护住这一次写入，日志在锁外打（与 {@code PeSpectralLedger} 的约定一致：不持锁调用外部代码）。</p>
     */
    private static void pe$reportHotRival(MTEMultiBlockBase host) {
        final boolean first;
        synchronized (PE_HOT_RIVAL_REPORTED) {
            first = PE_HOT_RIVAL_REPORTED.put(host, Boolean.TRUE) == null;
        }
        if (!first) return;
        final IGregTechTileEntity base = host.getBaseMetaTileEntity();
        if (GTHatchConfig.debug()) PELogger.logWarn("[PEHot] " + (base == null ? "unplaced"
            : base.getXCoord() + "/" + base.getYCoord() + "/" + base.getZCoord())
            + ": role 29 (zero cooling) and role 30 (heat transfer) are both on; using ZERO_COOLING, the lower ordinal");
    }

    public static boolean boost(IVoidable machine) {
        if (!(machine instanceof MTEMultiBlockBase) || !enabled(machine, HatchRole.HYPERSPACETIME_BOOST)) return false;
        for (Class<?> type = machine.getClass(); type != null; type = type.getSuperclass()) {
            final String name = type.getName();
            if (name.equals("gregtech.common.tileentities.machines.multi.MTEPlasmaForge")
                || name.equals("gtnhintergalactic.tile.multi.elevator.TileEntitySpaceElevator")
                || name.equals("gtnhintergalactic.tile.multi.elevatormodules.TileEntityModuleBase")
                || name.equals("tectech.thing.metaTileEntity.multi.godforge.MTEForgeOfGods")
                || name.equals("tectech.thing.metaTileEntity.multi.godforge.MTEBaseModule")) return true;
        }
        return false;
    }

    /** One adapted controller family; see {@link #PE_MODULE_SOURCES} for what an entry is and what a new one owes. */
    private interface PeModuleSource {

        /** Whether this entry adapts {@code controller}'s family. */
        boolean pe$isController(MTEMultiBlockBase controller);

        /** The controller's own live module list, or {@code null} when its family keeps none. */
        Iterable<? extends MTEMultiBlockBase> pe$modules(MTEMultiBlockBase controller);
    }

    /** The Forge of the Gods, read from {@code MTEForgeOfGods.moduleHatches}. */
    private static final class PeForgeOfGodsModules implements PeModuleSource {

        @Override
        public boolean pe$isController(MTEMultiBlockBase controller) {
            return controller instanceof MTEForgeOfGods;
        }

        @Override
        public Iterable<? extends MTEMultiBlockBase> pe$modules(MTEMultiBlockBase controller) {
            return ((MTEForgeOfGods) controller).moduleHatches;
        }
    }

    /** The space elevator, read from {@code TileEntitySpaceElevator.mProjectModuleHatches}. */
    private static final class PeSpaceElevatorModules implements PeModuleSource {

        @Override
        public boolean pe$isController(MTEMultiBlockBase controller) {
            return controller instanceof TileEntitySpaceElevator;
        }

        @Override
        public Iterable<? extends MTEMultiBlockBase> pe$modules(MTEMultiBlockBase controller) {
            return ((TileEntitySpaceElevator) controller).mProjectModuleHatches;
        }
    }
}
