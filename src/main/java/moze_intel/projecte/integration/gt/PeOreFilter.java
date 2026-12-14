package moze_intel.projecte.integration.gt;

import java.util.regex.Pattern;

/**
 * <b>The ore dictionary filter of role 3's page, as a pure rule.</b> A filter is a comma separated list of ore names where
 * {@code *} is a wildcard and everything else is literal; an empty filter accepts every item; a name matches when it matches
 * any single filter entry <b>in full</b>.
 *
 * <p><b>Why it was extracted.</b> The rule lived inside {@code MTEHatchStockingInputPort#pe$matchesOre}, which cannot be
 * instantiated in a test (its parent is a GregTech MTE), so its exact semantics - including the odd corners: {@code ","}
 * produces no entry at all, a whitespace-only entry matches only the empty string, a trailing {@code *} keeps its empty
 * tail - were only pinned by reading the code. As a pure class they are pinned by a test matrix, which is what makes the
 * precompilation in {@link #pe$compile(String)} provably equivalent instead of hopefully equivalent.</p>
 *
 * <p><b>The compilation is the only thing that changed.</b> The regular expression a filter entry turns into is built by the
 * same walk as before ({@link Pattern#quote(String)} for the literal parts, {@code .*} for each wildcard, matched with
 * {@link java.util.regex.Matcher#matches()} so the match is anchored), and the entry list is produced by the same
 * {@code split(",")}. What is gone is doing it <em>per ore name</em>: the old code rebuilt the strings and recompiled a
 * {@link Pattern} for every (ore id, filter entry) pair, on every match, and the callers ask it for up to
 * {@code pe$slotCount} slots per refresh tick.</p>
 */
public final class PeOreFilter {

    /** A compiled filter: one pattern per comma separated entry, in the order the filter names them. */
    public static final class Compiled {

        /** The patterns of the non-empty filter, or {@code null} when the filter accepts everything. */
        private final Pattern[] pe$patterns;

        private Compiled(Pattern[] patterns) {
            this.pe$patterns = patterns;
        }

        /** Whether this filter accepts everything (the empty filter, which is the default and the "no filter" state). */
        public boolean pe$acceptsAll() {
            return pe$patterns == null;
        }

        /** How many entries the filter names; {@code 0} while it accepts everything. */
        public int pe$size() {
            return pe$patterns == null ? 0 : pe$patterns.length;
        }
    }

    /** The empty filter: accepts everything, and never compiles anything. */
    public static final Compiled PE_ACCEPT_ALL = new Compiled(null);

    private PeOreFilter() {}

    /**
     * Compiles one filter string. <b>The one place the filter syntax is interpreted</b> - the same walk the per-match code
     * used to do, done once:
     * <ol>
     * <li>{@link String#split(String)} on {@code ","} (no limit, so trailing empty entries disappear - {@code "a,"} names one
     * entry, {@code ","} names none);</li>
     * <li>each entry {@code trim()}ed, then split on {@code "*"} <b>with</b> a limit, so a trailing wildcard keeps its empty
     * tail and {@code "a*"} means "starts with a");</li>
     * <li>the parts joined with {@code .*}, each part quoted with {@link Pattern#quote(String)}.</li>
     * </ol>
     */
    public static Compiled pe$compile(String filter) {
        if (filter == null || filter.isEmpty()) return PE_ACCEPT_ALL;
        final String[] entries = filter.split(",");
        final Pattern[] patterns = new Pattern[entries.length];
        for (int i = 0; i < entries.length; i++) {
            patterns[i] = Pattern.compile(pe$regexOf(entries[i]));
        }
        return new Compiled(patterns);
    }

    /** The regular expression one filter entry stands for; the old code built this string inline for every match. */
    private static String pe$regexOf(String entry) {
        final String[] parts = entry.trim()
            .split("\\*", -1);
        final StringBuilder regex = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) regex.append(".*");
            regex.append(Pattern.quote(parts[i]));
        }
        return regex.toString();
    }

    /**
     * Whether {@code oreName} is accepted by {@code compiled}. One pattern probe per entry, anchored, first hit wins - the
     * same answer the old per-match compilation produced, without the compilation.
     */
    public static boolean pe$matches(Compiled compiled, String oreName) {
        if (compiled == null || compiled.pe$acceptsAll()) return true;
        if (oreName == null) return false;
        for (Pattern pattern : compiled.pe$patterns) {
            if (pattern.matcher(oreName)
                .matches()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether any of {@code oreNames} is accepted by {@code filter} - the whole question one item asks, filter string and all.
     * The production path compiles once and calls {@link #pe$matches(Compiled, String)} per name; this entry exists for the
     * test matrix, which pins the rule itself.
     */
    public static boolean pe$matches(String filter, String[] oreNames) {
        final Compiled compiled = pe$compile(filter);
        if (compiled.pe$acceptsAll()) return true;
        if (oreNames == null) return false;
        for (String name : oreNames) {
            if (pe$matches(compiled, name)) return true;
        }
        return false;
    }
}
