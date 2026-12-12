package moze_intel.projecte.integration.gt;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * <b>Role 54's arithmetic and its vocabulary</b> ({@link HatchRole#INFUSION_MATRIX_CELESTIAL}): the nine structure slots,
 * the two structural counters, the stability figure and the lines the status row prints.
 *
 * <p><b>Nothing here is a Minecraft, GregTech, AE2 or Thaumcraft type.</b> Every item and block comparison lives in
 * {@link MTEHatchInfusionMatrixPort}; this class only does numbers and strings, so {@code PeInfusionMatrixCoreTest} can
 * exercise all of it on a bare JVM - which matters, because the test JVM compiles against GregTech and Thaumcraft with
 * {@code compileOnly} and cannot load a single one of their classes.</p>
 *
 * <p><b>Why every rule below has exactly one home.</b> The structure gate, the two counter caps and the stability
 * comparison are asked from three places each (the port's slot gate, the craft body and the once-a-second status line
 * {@code provideCrafting} pays for). Two copies of any of them would be two numbers that can disagree, and the one the
 * player reads would be the one that cannot be trusted - so the port only ever <em>asks</em> this class.</p>
 *
 * <p><b>Stability is an integer in tenths, never a float.</b> One stabiliser is one tenth
 * ({@link #STABILITY_TENTHS_PER_STABILISER}), and one point of a recipe's instability is ten of those tenths
 * ({@link #TENTHS_PER_INSTABILITY}), so the recipe's permission is a plain {@code int} comparison with the equal sign
 * included: {@link #pe$stable(int, int)}. 1024 stabilisers - the cap - are 10240 tenths of stability, i.e. 102.4, and no
 * float rounding sits between the count the player loaded and the decision.</p>
 */
public final class PeInfusionMatrixCore {

    // ---------------------------------------------------------------- the structure

    /** Structure slots of the page, in the order the altar is built: the matrix, four stones, four bricks. */
    public static final int STRUCTURE_SLOTS = 9;
    /** Slot {@code 0}: the runic matrix, i.e. the item of {@code blockStoneDevice} meta {@code 2}. */
    public static final int MATRIX_SLOT = 0;
    /** First of the four arcane-stone slots: {@code 1..4}. */
    public static final int STONE_FIRST = MATRIX_SLOT + 1;
    /** How many arcane stone blocks the altar needs. */
    public static final int STONE_SLOTS = 4;
    /** First of the four arcane-brick slots: {@code 5..8}. */
    public static final int BRICK_FIRST = STONE_FIRST + STONE_SLOTS;
    /** How many arcane stone brick blocks the altar needs. */
    public static final int BRICK_SLOTS = 4;

    // ---------------------------------------------------------------- the two counters

    /** Upper bound of the arcane-pedestal counter; the one place the number 49 exists. */
    public static final int PEDESTALS_MAX = 49;
    /** Upper bound of the stabiliser counter; the one place the number 1024 exists. */
    public static final int STABILISERS_MAX = 1024;

    /** Tenths of stability one stabiliser contributes: {@code 0.1} a piece, stored as {@code 1}. */
    public static final int STABILITY_TENTHS_PER_STABILISER = 1;
    /** Tenths one point of a recipe's instability is worth, i.e. the two sides of the comparison share a unit. */
    public static final int TENTHS_PER_INSTABILITY = 10;
    /** The most stability the counter can ever reach, in tenths: {@code 1024 * 1 = 1024}, i.e. {@code 102.4}. */
    public static final int STABILITY_TENTHS_MAX = STABILISERS_MAX * STABILITY_TENTHS_PER_STABILISER;

    // ---------------------------------------------------------------- what the status row says

    /** No runic matrix in slot {@link #MATRIX_SLOT}. */
    public static final String PE_NO_MATRIX = "no matrix";
    /** The four arcane-stone slots are not all filled. */
    public static final String PE_NEED_STONE = "need " + STONE_SLOTS + " stone";
    /** The four arcane-brick slots are not all filled. */
    public static final String PE_NEED_BRICK = "need " + BRICK_SLOTS + " brick";
    /** The offered centre has no infusion row, or no row of it this altar can settle. */
    public static final String PE_NO_RECIPE = "no recipe";
    /** This block is on no essentia network, so nothing can be drawn from it. */
    public static final String PE_NO_ESSENTIA_NETWORK = "no essentia network";

    private PeInfusionMatrixCore() {}

    // ---------------------------------------------------------------- the counters: add only

    /** The pedestal count clamped into {@code 0..}{@link #PEDESTALS_MAX} - the reader half of the one cap. */
    public static int pe$clampPedestals(int pedestals) {
        return pe$clamp(pedestals, PEDESTALS_MAX);
    }

    /** The stabiliser count clamped into {@code 0..}{@link #STABILISERS_MAX} - the reader half of the one cap. */
    public static int pe$clampStabilisers(int stabilisers) {
        return pe$clamp(stabilisers, STABILISERS_MAX);
    }

    /**
     * <b>The only way either counter ever changes: it goes up and is clamped, and it can never come down.</b> There is no
     * subtract, no setter and no "give the item back" path anywhere in this class or in the port - the user's rule for
     * this wave is that a loaded pedestal or stabiliser is spent, and the shape of this method is that rule.
     *
     * @param current the counter as it stands, clamped first so a hand-edited save cannot start outside the range
     * @param amount  how many items the caller is loading; zero or less changes nothing
     * @param cap     {@link #PEDESTALS_MAX} or {@link #STABILISERS_MAX}
     * @return {@code min(cap, current + amount)}, never below {@code current}
     */
    public static int pe$add(int current, int amount, int cap) {
        final int base;
        final int bound = cap <= 0 ? 0 : cap;
        base = pe$clamp(current, bound);
        if (amount <= 0) return base;
        final long sum = (long) base + (long) amount;
        return sum >= bound ? bound : (int) sum;
    }

    private static int pe$clamp(int value, int cap) {
        if (value <= 0) return 0;
        return value >= cap ? cap : value;
    }

    // ---------------------------------------------------------------- stability against instability

    /** The stability of {@code stabilisers} stabilisers, in tenths: {@code min(cap, count) * 1}. */
    public static int pe$stabilityTenths(int stabilisers) {
        return pe$clampStabilisers(stabilisers) * STABILITY_TENTHS_PER_STABILISER;
    }

    /** A recipe's instability in the same tenths, so the two sides of the comparison can be added up. */
    public static int pe$instabilityTenths(int instability) {
        return instability <= 0 ? 0 : instability * TENTHS_PER_INSTABILITY;
    }

    /**
     * <b>Whether the altar may run a recipe of this instability: {@code stability >= instability}, equal sign
     * included.</b> Both sides are tenths of one unit - the left from {@link #pe$stabilityTenths(int)}, the right from
     * {@link #pe$instabilityTenths(int)} - so this is one integer comparison and no float is ever near it.
     */
    public static boolean pe$stable(int stabilityTenths, int instability) {
        return stabilityTenths >= pe$instabilityTenths(instability);
    }

    /** {@code instability 3 > stability 2.5} while the altar is short, {@code null} once it may run the recipe. */
    public static String pe$instabilityShortfall(int stabilityTenths, int instability) {
        if (pe$stable(stabilityTenths, instability)) return null;
        return "instability " + Math.max(0, instability) + " > stability " + pe$tenthsText(stabilityTenths);
    }

    /** Tenths as one decimal - {@code 1024 -> "102.4"}, {@code 40 -> "4"} - integer arithmetic, no formatting library. */
    public static String pe$tenthsText(int tenths) {
        final int clamped = tenths <= 0 ? 0 : tenths;
        final int whole = clamped / TENTHS_PER_INSTABILITY;
        final int fraction = clamped % TENTHS_PER_INSTABILITY;
        return fraction == 0 ? Integer.toString(whole) : whole + "." + fraction;
    }

    /** {@code need N pedestals} while the altar has fewer pedestals than the offer has items, else {@code null}. */
    public static String pe$pedestalShortfall(int pedestals, int offerings) {
        final int needed = offerings <= 0 ? 0 : offerings;
        return pe$clampPedestals(pedestals) >= needed ? null : "need " + needed + " pedestals";
    }

    /**
     * <b>Which structure piece is missing, or {@code null} when the altar is complete</b> - the one place the order
     * "matrix, then stone, then brick" is decided, asked by the slot audit, the craft body and the status line alike.
     */
    public static String pe$structureProblem(boolean matrix, int stone, int brick) {
        if (!matrix) return PE_NO_MATRIX;
        if (stone < STONE_SLOTS) return PE_NEED_STONE;
        if (brick < BRICK_SLOTS) return PE_NEED_BRICK;
        return null;
    }

    // ---------------------------------------------------------------- the config list

    /**
     * The stabiliser whitelist read as text: comma-separated item registry names, trimmed, lower-cased and de-duplicated.
     * An empty or blank string - the default - is an empty set, which is the whole point of the key: with it empty,
     * <em>only</em> Thaumcraft's own {@code IInfusionStabiliser} blocks, the vanilla head and anything carrying the
     * {@code peInfusionStabilizer} ore dictionary entry count.
     */
    /**
     * <b>One absorption slot's arithmetic: how many items a counter takes right now, and how many stay in the slot.</b>
     *
     * <p>This is the only place that split is decided, and it is a pure function so the answer can be tested without a game:
     * the counter takes what it still has room for and <b>nothing else ever happens to the rest</b>. A full counter leaves
     * every item where it is, so "the altar is full" can never destroy a player's pedestals or stabilisers.</p>
     *
     * @param count the counter as it stands; clamped into {@code 0..cap} before anything is decided
     * @param cap   {@link #PEDESTALS_MAX} or {@link #STABILISERS_MAX}; zero or less absorbs nothing
     * @param stack the stack size sitting in the absorption slot; zero or less absorbs nothing and keeps nothing
     * @return {@code {absorbed, remainder}}, both non-negative, with {@code absorbed + remainder == max(0, stack)} and
     *         {@code absorbed <= cap - clamp(count)} - the remainder is the part the caller must leave in the slot
     */
    public static int[] pe$absorb(int count, int cap, int stack) {
        final int bound = cap <= 0 ? 0 : cap;
        final int have = pe$clamp(count, bound);
        final int want = stack <= 0 ? 0 : stack;
        final int room = bound - have;
        if (want == 0 || room <= 0) return new int[] { 0, want };
        final int absorbed = want <= room ? want : room;
        return new int[] { absorbed, want - absorbed };
    }

    public static Set<String> pe$parseNames(String raw) {
        if (raw == null) return Collections.emptySet();
        final String text = raw.trim();
        if (text.isEmpty()) return Collections.emptySet();
        final Set<String> names = new LinkedHashSet<String>();
        for (String part : text.split(",")) {
            if (part == null) continue;
            final String name = part.trim();
            if (!name.isEmpty()) names.add(name.toLowerCase(Locale.ROOT));
        }
        return names.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(names);
    }
}
