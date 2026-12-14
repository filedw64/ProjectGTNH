package moze_intel.projecte.utils;

import java.lang.reflect.Method;
import java.util.Locale;

import cpw.mods.fml.common.Loader;

/**
 * Pinyin search for the Tianquan terminal through NECh's public API, reached by reflection only, so the terminal keeps
 * compiling and running when NECh is absent (modid "nech", nech-v0.1.5.jar).
 *
 * <p>Used surface, read out of the jar with javap: {@code public static API INSTANCE} and
 * {@code public boolean contains(CharSequence, CharSequence)}, which delegates straight to
 * {@code Match.contains(CharSequence, CharSequence)}.
 *
 * <p>Argument order is (searched text, user query), not (query, text): Match.contains runs textMiddleware over
 * argument 0 and inputMiddleware over argument 1, then calls PinIn.contains(text, query), which feeds argument 0 into
 * Accelerator.setProvider and argument 1 into Accelerator.search. Should a live test ever show the order reversed, swap
 * the two arguments of the single {@code invoke} in {@link #matches(String, String)}.
 *
 * <p>Thread safety: the probe runs once under a lock and the cached members are published through volatile fields; the
 * cached {@link Method} is immutable, so a client GUI and a server refresh may search concurrently.
 */
public final class NeCharBridge {

    private static final String MOD_ID = "nech";
    private static final String API_CLASS = "com.asdflj.nech.API";
    private static final String INSTANCE_FIELD = "INSTANCE";
    private static final String CONTAINS_METHOD = "contains";

    private static final Object PROBE_LOCK = new Object();
    private static volatile boolean probed;
    private static volatile boolean degraded;
    private static volatile Object apiInstance;
    private static volatile Method containsMethod;

    private NeCharBridge() {}

    /**
     * Whether a terminal entry named {@code displayName} matches the user search {@code query}. An empty query matches
     * everything. With NECh installed its pinyin aware check answers first; without NECh, after a failure of it, or
     * when it says no, the plain case-insensitive substring test answers, which is the pre-NECh behaviour.
     */
    public static boolean matches(String displayName, String query) {
        if (query == null || query.isEmpty()) return true;
        if (displayName == null) return false;
        probe();
        Method method = containsMethod;
        Object instance = apiInstance;
        if (method != null && instance != null) {
            try {
                if (Boolean.TRUE.equals(method.invoke(instance, displayName, query))) return true;
            } catch (Throwable t) {
                degrade(t);
            }
        }
        // Reached when NECh is absent, after its failure, and on a NECh miss. Plain matching stays authoritative for
        // latin text: NECh's semantics come from Lua middleware (PinInPlugin), so it may be stricter than the old
        // check, and ORing it here can only add matches, never take one away.
        return displayName.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT));
    }

    /** The one-time availability check. Any failure is permanent and never reaches the caller. */
    private static void probe() {
        if (probed) return;
        synchronized (PROBE_LOCK) {
            if (probed) return;
            try {
                if (!Loader.isModLoaded(MOD_ID)) {
                    PELogger.logDebug("NECh (%s) not installed, terminal search uses plain matching", MOD_ID);
                    return;
                }
                Class<?> api = Class.forName(API_CLASS);
                Object instance = api.getField(INSTANCE_FIELD).get(null);
                if (instance == null) throw new IllegalStateException(API_CLASS + '.' + INSTANCE_FIELD + " is null");
                apiInstance = instance;
                containsMethod = api.getMethod(CONTAINS_METHOD, CharSequence.class, CharSequence.class);
                PELogger.logDebug("NECh (%s) found through %s, pinyin search enabled", MOD_ID, API_CLASS);
            } catch (Throwable t) {
                // NoClassDefFoundError and friends included: NECh ships its own shaded matcher, which may be absent or
                // renamed in another version.
                degrade(t);
            } finally {
                probed = true;
            }
        }
    }

    /** Drops the cached members for good and writes the reason to the debug log exactly once. */
    private static synchronized void degrade(Throwable cause) {
        containsMethod = null;
        apiInstance = null;
        if (degraded) return;
        degraded = true;
        try {
            PELogger.logDebug("NECh (%s) unusable, terminal search uses plain matching: %s: %s", MOD_ID,
                    cause.getClass().getName(), String.valueOf(cause.getMessage()));
        } catch (Throwable ignored) {
            // A broken logger must not break the search bar.
        }
    }
}
