package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The only diagnostic channel the GregTech integration may use while the game starts: one line on {@code System.err},
 * assembled from {@link String} values only.
 *
 * <p><b>Why not {@code PELogger}.</b> Every {@code PELogger} call ends in Log4j, and the first thing Log4j does with a
 * {@code Throwable} is walk its stack frames and resolve the declaring class of each one ({@code ThrowableProxy}). Under
 * RFB a frame class whose bytes cannot be produced fails with {@code ClassNotFoundException: Class bytes are null}, the
 * formatter dies with it, and the exception that was actually being reported is replaced by that failure: the log then
 * shows a {@code NoClassDefFoundError} about some unrelated class, no {@code Caught exception from <mod>} line at all and
 * {@code Suspected Mods: Unknown}. That is precisely the shape of the crash this channel exists to see through, so
 * nothing here hands an exception to Log4j, prints a stack trace, or calls {@code String.format} with a {@code Throwable}
 * as an argument: {@link #note} prints the class name and the message and stops there.</p>
 *
 * <p><b>Bounded output.</b> The hatch collectors run inside GregTech's structure check, i.e. once per candidate slot and
 * again on every block change; an unbounded print would bury the one line that matters. Each distinct {@code where} is
 * therefore reported {@value #REPEATS} times and then goes quiet with a single closing line - enough to answer "was this
 * reached", which is the only question these marks exist to answer.</p>
 *
 * <p><b>Off is a fast path.</b> {@code gt_hatch.cfg: diagnostics=false} makes {@link #mark} and {@link #note} return on
 * their first statement, after one {@code boolean} read. The switch lives in {@link GTHatchConfig}, which is only read
 * once the registration hook runs - i.e. <i>after</i> the first marks have already been made - so nothing is printed while
 * the answer is still unknown: those lines wait in {@link #PE_PENDING} and are released, or dropped, by the single
 * {@link #setEnabled} call that resolves the switch. A start with {@code diagnostics=false} therefore prints no
 * {@code [PEDiag]} line at all, not even one produced before the config file was read.</p>
 *
 * <p><b>Never fatal.</b> Both methods swallow their own failures: a diagnostic must not be able to abort a start that
 * would otherwise have succeeded.</p>
 */
public final class PEDiagnostics {

    private static final String PREFIX = "[PEDiag] ";
    /** How often one {@code where} is reported before it goes quiet. */
    private static final int REPEATS = 3;
    /**
     * Upper bound of the hold-back buffer. Only the startup hooks can report before {@link GTHatchConfig} is read - a
     * handful of marks - so this is never reached in practice; it is here so that a diagnostic channel cannot grow without
     * bound if a hook ever did report early and often.
     */
    private static final int PENDING_MAX = 64;

    private static final Map<String, Integer> PE_SEEN = new HashMap<>();
    private static final List<String> PE_PENDING = new ArrayList<>();

    /** {@link GTHatchConfig}'s answer; the initial true is the default the config itself falls back to. */
    private static volatile boolean pe$enabled = true;
    /** False until {@link #setEnabled}: while false nothing is printed and every line waits in {@link #PE_PENDING}. */
    private static volatile boolean pe$resolved = false;

    private PEDiagnostics() {}

    /** Records that execution arrived at {@code where}: {@code [PEDiag] reached <where>}. */
    public static void mark(String where) {
        if (!pe$enabled) return;
        try {
            if (!pe$report(where)) return;
            pe$emit(PREFIX + "reached " + where);
        } catch (Throwable ignored) {
            // A diagnostic must never be the reason a start fails.
        }
    }

    /**
     * Records that {@code t} escaped {@code where}: {@code [PEDiag] <where>: <class name>: <message>}.
     *
     * <p>Only the class name and the message are printed, so no stack frame is ever resolved on the way out.</p>
     */
    public static void note(String where, Throwable t) {
        if (!pe$enabled) return;
        String detail;
        try {
            detail = t == null ? "null throwable" : t.getClass()
                .getName() + ": " + t.getMessage();
        } catch (Throwable ignored) {
            detail = "<class name or message unavailable>";
        }
        try {
            if (!pe$report(where)) return;
            pe$emit(PREFIX + where + ": " + detail);
        } catch (Throwable ignored) {
            // See mark(String).
        }
    }

    /**
     * Resolves the switch; called once, from {@link GTHatchConfig#load}.
     *
     * <p>Lines held in {@link #PE_PENDING} are released here in the order they were produced if the switch is on, and
     * dropped if it is off. Dropping them is what makes "off means no output" true for the whole start rather than only
     * for the part of it that runs after the config file has been read.</p>
     */
    static void setEnabled(boolean on) {
        synchronized (PE_PENDING) {
            pe$enabled = on;
            pe$resolved = true;
            if (on) {
                for (final String line : PE_PENDING) {
                    System.err.println(line);
                }
            }
            PE_PENDING.clear();
        }
    }

    /**
     * Prints {@code line}, or holds it while the switch is still unknown.
     *
     * <p>Once {@link #setEnabled} has run this is one volatile read and a {@code println}; the lock is only taken while the
     * answer is still missing.</p>
     */
    private static void pe$emit(String line) {
        if (pe$resolved) {
            if (pe$enabled) System.err.println(line);
            return;
        }
        synchronized (PE_PENDING) {
            if (pe$resolved) {
                // setEnabled ran between the check above and this lock: its answer already covers this line.
                if (pe$enabled) System.err.println(line);
            } else if (PE_PENDING.size() < PENDING_MAX) {
                PE_PENDING.add(line);
            }
        }
    }

    /** True while this {@code where} still has reporting budget; the last true one announces the silence that follows. */
    private static boolean pe$report(String where) {
        final int seen;
        synchronized (PE_SEEN) {
            final Integer old = PE_SEEN.get(where);
            seen = old == null ? 0 : old.intValue();
            if (seen > REPEATS) return false;
            PE_SEEN.put(where, Integer.valueOf(seen + 1));
        }
        if (seen == REPEATS) {
            pe$emit(PREFIX + "quiet from here on: " + where + " was reported " + REPEATS + " times");
            return false;
        }
        return true;
    }
}
