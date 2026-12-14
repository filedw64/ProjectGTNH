package moze_intel.projecte.integration.gt;

import java.io.File;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import cpw.mods.fml.common.Loader;

import gregtech.api.GregTechAPI;
import gregtech.api.enums.MetaTileEntityIDs;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import moze_intel.projecte.utils.PELogger;

/**
 * Registration channel of the ProjectE GregTech hatches.
 *
 * <p>Called from a mixin on GregTech's own meta tile entity loader ({@code LoaderMetaTileEntities.run()}), i.e. inside
 * the only window in which GT accepts MTE construction at all: {@code CommonMetaTileEntity.java:79-94} throws unless
 * {@code GregTechAPI.sPreloadStarted && !GregTechAPI.sPostloadStarted} ({@code GTProxy.java:786} starts it,
 * {@code GTProxy.java:1065} ends it), and {@code LoaderGTBlockFluid.java:724} has already created
 * {@code GregTechAPI.sBlockMachines}, which {@code MetaTileEntity.getStackForm} needs ({@code MetaTileEntity.java:186}).</p>
 *
 * <p>Ids are taken from the top of GT's id space downwards rather than from {@code MetaTileEntityIDs}, which is a
 * closed enum: an addon cannot add a constant to it, so all it can do is stay out of the ids the enum has already
 * claimed - collected once by {@link #pe$reservedIds()} and skipped by the allocator. Skipping them is not bookkeeping:
 * GT registers its own entries at those ids in {@code init}, i.e. <i>after</i> the preload hook this class runs in, so
 * a slot that is empty when we allocate is exactly a slot GT is about to overwrite with its own MTE. Our block would
 * then point at somebody else's class, and the crash surfaces in a call path that never mentions ids. The MTE
 * constructor registers itself into {@code GregTechAPI.METATILEENTITIES[id]} and throws if the id is taken, so the
 * allocator only ever hands out a free one and gives up with a log line instead of a crash.</p>
 */
public final class GTContent {

    /** Bottom of the band this mod allocates in; far above anything GT or the GTNH addons use today. */
    private static final int PE_ID_FLOOR = 32000;
    /** Candidate ids one hatch may burn before it is left unregistered: a collision is rare, a loop is not worth it. */
    private static final int PE_ID_ATTEMPTS = 3;
    /**
     * Ids {@link MetaTileEntityIDs} already claims, i.e. the ones this mod must never take; built once by
     * {@link #pe$reservedIds()}.
     *
     * <p>Not a static initialiser: one that throws turns every later touch of this class into a
     * {@code NoClassDefFoundError}, and this class is reached from inside GT's own loader.</p>
     */
    private static volatile Set<Integer> PE_RESERVED_IDS;

    /**
     * Top of the band this mod allocates in, resolved from {@link GTHatchConfig#idCeiling()} during {@link #register()},
     * deliberately <b>not</b> the top of GT's id space any more.
     *
     * <p><b>Basis of the number (the config key's default, 32700).</b> {@code GregTechAPI.MAXIMUM_METATILE_IDS} is
     * {@code Short.MAX_VALUE - 1} (= 32766) and {@code GregTechAPI.METATILEENTITIES} is allocated with exactly that value,
     * so the legal indices are {@code 0..32765}. The allocator below ({@link #pe$allocateId(int)}) used to start at
     * {@code MAXIMUM_METATILE_IDS - 1}, i.e. at the last legal index with zero slack, and a real start really did take
     * 32765 (dark matter), 32764 (red matter) and 32763 (pan-galactic) and crashed on 100% of starts - with {@code enabled}
     * true and false alike. The same authoritative run with the band stopping at 32700 starts cleanly and logs no note at
     * all, i.e. nothing threw. The default therefore leaves 65 free indices above it, in an array GT and its addons also
     * walk with arithmetic such as {@code id + 1}. (The GT sources are a compile dependency and are not part of this
     * workspace, so no GT file/line is cited here; the bound is the constant the previous code already used and the three
     * ids are the ones the game logged.)</p>
     *
     * <p><b>Why this is a field and not a constant.</b> The value is the config key {@code gt_hatch.cfg: idCeiling}, so the
     * 32765 run that crashed can be repeated - and the difference confirmed or refuted - by editing that file, without a
     * recompile.</p>
     */
    private static int pe$idCeiling = GTHatchConfig.DEFAULT_ID_CEILING;

    private static boolean pe$registered;
    private static int pe$darkMatterId = -1;
    private static int pe$redMatterId = -1;
    private static int pe$panGalacticId = -1;

    private GTContent() {}

    /** Idempotent; safe to call from more than one hook. */
    public static synchronized void register() {
        if (pe$registered) return;
        pe$registered = true;
        PEDiagnostics.mark("gtcontent.begin");

        // Everything before the first id is its own failure domain - the config file, the packet channel, AE2's registries -
        // and each of those is an optional ingredient: none of them may cost the start. It used to run outside any catch,
        // which is the shortest path from a failed AE2 lookup into FML's exception formatter (see PEDiagnostics).
        try {
            final File configDir = Loader.instance()
                .getConfigDir();
            GTHatchConfig.load(configDir);
            // Resolved here, before any id is taken: the config is the only source, and the field's initial value is the
            // same default the config falls back to, so a file that cannot be read costs nothing but the key.
            pe$idCeiling = GTHatchConfig.idCeiling();
            PEDiagnostics.mark("gtcontent.config");
            PEGTHatchNetwork.register();
            PEDiagnostics.mark("gtcontent.network");
            // Role 1 makes the block show up in AE2's interface terminal; AE2 may not be up this early, so the call is
            // guarded and retried from HatchRoles.pe$attach, which runs on every structure check.
            MTEHatchProjectEBase.pe$registerInterfaceTerminal();
            PEDiagnostics.mark("gtcontent.terminal");
            // TEMP-DIAG (W3a bisect): the state of the three switches, once, so the log says which build was run. Remove
            // together with the switches.
            PEDiagnostics.mark(
                "diag.flags idCeiling=" + pe$idCeiling + " skipWave3Ports=" + GTHatchConfig.diagSkipWave3Ports()
                    + " omitActionHost=" + GTHatchConfig.diagOmitActionHost() + " skipMufflerCollect="
                    + GTHatchConfig.diagSkipMufflerCollect());
        } catch (Throwable t) {
            PEDiagnostics.note("gtcontent.preflight", t);
        }

        try {
            // Each id is checked against the registry right after its block is built (pe$registerVerified): a free slot at
            // allocation time is not the same as our instance still being there when GT walks the array.
            pe$darkMatterId = pe$registerVerified(
                "dark matter hatch",
                id -> new MTEHatchDarkMatterSuper(
                    id,
                    MTEHatchDarkMatterSuper.PE_META_NAME,
                    MTEHatchDarkMatterSuper.PE_DISPLAY_NAME,
                    MTEHatchDarkMatterSuper.PE_TIER));

            pe$redMatterId = pe$registerVerified(
                "red matter hatch",
                id -> new MTEHatchRedMatterUltimate(
                    id,
                    MTEHatchRedMatterUltimate.PE_META_NAME,
                    MTEHatchRedMatterUltimate.PE_DISPLAY_NAME,
                    MTEHatchRedMatterUltimate.PE_TIER));

            pe$panGalacticId = pe$registerVerified(
                "pan-galactic hatch",
                id -> new MTEHatchPanGalactic(
                    id,
                    MTEHatchPanGalactic.PE_META_NAME,
                    MTEHatchPanGalactic.PE_DISPLAY_NAME,
                    MTEHatchPanGalactic.PE_TIER));

            PEDiagnostics.mark(
                "gtcontent.ids " + pe$darkMatterId + "/" + pe$redMatterId + "/" + pe$panGalacticId);
            // The summary says exactly what happened: a partly registered set must not read as a clean one.
            if (pe$darkMatterId >= 0 && pe$redMatterId >= 0 && pe$panGalacticId >= 0) {
                PELogger.logInfo(
                    "Registered the ProjectE super hatches as GregTech meta tile entities, ids " + pe$darkMatterId + " (dark"
                        + " matter), " + pe$redMatterId + " (red matter), " + pe$panGalacticId + " (pan-galactic)");
            } else {
                PELogger.logWarn(
                    "ProjectE super hatches partly registered, ids " + pe$darkMatterId + " (dark matter), " + pe$redMatterId
                        + " (red matter), " + pe$panGalacticId + " (pan-galactic); -1 means unregistered");
            }
        } catch (Throwable t) {
            // Never take the game down over a hatch: a wrong GT id or an AE2 that is not ready yet is not fatal.
            PELogger.logWarn("Could not register the ProjectE GregTech hatches: " + t);
            // No printStackTrace: a stack trace is resolved frame by frame, and under RFB that resolution can fail exactly
            // where the original exception came from (see PEDiagnostics). The note carries class name and message.
            PEDiagnostics.note("gtcontent.register", t);
        }
        GTRecipes.pe$schedule();
    }

    /**
     * The ids reserved by GT's closed {@link MetaTileEntityIDs} enum, built once and cached.
     *
     * <p>{@code MetaTileEntityIDs.ID} is the enum's {@code public final int} payload, so {@code values()} is the only
     * supported way to read the whole reservation table without copying numbers into this class - and it keeps working
     * after a GT version bump, where a hand-copied list of ids would silently go stale and restore the old collision. A
     * failure to load the enum is not fatal: the array check and {@link #pe$registerVerified} still hold.</p>
     */
    private static Set<Integer> pe$reservedIds() {
        Set<Integer> ids = PE_RESERVED_IDS;
        if (ids != null) return ids;
        synchronized (GTContent.class) {
            if (PE_RESERVED_IDS == null) {
                final Set<Integer> built = new HashSet<>();
                try {
                    for (MetaTileEntityIDs entry : MetaTileEntityIDs.values()) built.add(entry.ID);
                } catch (Throwable t) {
                    PELogger.logWarn("Could not read gregtech.api.enums.MetaTileEntityIDs, so its reserved ids are not"
                        + " skipped: " + t);
                }
                PE_RESERVED_IDS = Collections.unmodifiableSet(built);
            }
            return PE_RESERVED_IDS;
        }
    }

    /** The lowest id at or below {@code from} that is free and not reserved, or -1 when the band is exhausted. */
    private static int pe$allocateId(int from) {
        // The config clamp in GTHatchConfig is the contract; the array length is the belt. Another GT build could size
        // METATILEENTITIES differently, and one out-of-bounds read here would cost all three hatches for no reason.
        final int ceiling = Math.min(Math.min(from, pe$idCeiling), GregTechAPI.METATILEENTITIES.length - 1);
        // Resolved once per scan, not per candidate: the set is built once, the scan stays bounded by the band.
        final Set<Integer> reserved = pe$reservedIds();
        for (int id = ceiling; id >= PE_ID_FLOOR; id--) {
            if (GregTechAPI.METATILEENTITIES[id] == null && !reserved.contains(id)) return id;
        }
        return -1;
    }

    /**
     * Builds one hatch and proves the registry slot really holds it.
     *
     * <p>Second line of defence: skipping the ids {@link MetaTileEntityIDs} reserves (see {@link #pe$reservedIds()})
     * only covers GT's own table, and another addon can just as well squat on a hardcoded high id - this check is what
     * covers every other writer, GT's init phase included.</p>
     *
     * <p>A free slot at allocation time is not the same as our instance being there when GT walks the array: the
     * allocator only ever proves {@code METATILEENTITIES[id] == null} inside the preload window, and an MTE registered
     * afterwards can take that index away again. GT then loads whatever class ended up at the id - the observed shape is
     * a start failing in {@code NoClassDefFoundError: appeng/api/crafting/ICraftingIconProvider}, a class that belongs
     * to nobody in that call path. The identity check below is what makes "registered" mean ours; when somebody else's
     * MTE sits at the id, the next candidate one step lower is tried, at most {@value #PE_ID_ATTEMPTS} ids in total, and
     * a hatch that keeps none stays unregistered with a warning rather than squatting on an id it does not own. An empty
     * slot after a successful construction is only reported, never retried: that is not a collision, and walking away
     * from it would cost a hatch that has every right to exist there.</p>
     *
     * @return the id this hatch really owns, or -1 when no candidate could be kept
     */
    private static int pe$registerVerified(String role, MTEFactory factory) {
        int from = pe$idCeiling;
        for (int attempt = 0; attempt < PE_ID_ATTEMPTS; attempt++) {
            final int id = pe$allocateId(from);
            if (id < 0) break;
            from = id - 1;
            final MetaTileEntity created;
            try {
                created = factory.create(id);
            } catch (Throwable t) {
                // GT refuses an id it considers taken; that is one candidate gone, not a reason to lose the hatch.
                PELogger.logWarn("ProjectE " + role + " could not be built on meta tile entity id " + id + ": " + t);
                continue;
            }
            // METATILEENTITIES is typed IMetaTileEntity while the factory hands back a MetaTileEntity, so the slot
            // is read through the interface and compared by identity.
            final IMetaTileEntity actual = GregTechAPI.METATILEENTITIES[id];
            if (actual == created) return id;
            if (actual == null) {
                // Built, but GT recorded nothing at that id: no slot of ours or of anybody else's is at stake, so the id
                // is kept and only the anomaly is reported - retrying would walk away from a working registration.
                PELogger.logWarn(
                    "gt hatch id self-check: id=" + id + " expected=" + created.getClass().getName()
                        + " actual=null (the MTE constructor did not record this id)");
                return id;
            }
            PELogger.logWarn(
                "gt hatch id collision: id=" + id + " expected=" + created.getClass().getName() + " actual="
                    + actual.getClass().getName());
        }
        PELogger.logWarn("No free GregTech meta tile entity id for the ProjectE " + role + "; it stays unregistered");
        return -1;
    }

    /** Creates the hatch that should occupy a given meta id; a lambda, so the retry above can try another id. */
    private interface MTEFactory {
        MetaTileEntity create(int id);
    }

    public static boolean isRegistered() {
        return pe$registered;
    }

    /** Meta id of the dark matter super hatch, or -1 when registration failed. */
    public static int darkMatterId() {
        return pe$darkMatterId;
    }

    /** Meta id of the red matter ultimate hatch, or -1 when it was not registered. */
    public static int redMatterId() {
        return pe$redMatterId;
    }

    /** Meta id of the pan-galactic hatch, or -1 when it was not registered. */
    public static int panGalacticId() {
        return pe$panGalacticId;
    }
}
