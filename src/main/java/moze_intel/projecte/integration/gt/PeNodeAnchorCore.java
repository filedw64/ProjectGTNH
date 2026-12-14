package moze_intel.projecte.integration.gt;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>Role 55's arithmetic, and the only place its three formulas live</b>
 * ({@link HatchRole#NODE_ANCHOR_CELESTIAL}, the celestial node anchor): the cap cut of one forced type switch
 * ({@link #pe$scaledCap}), the refill of one refining second ({@link #pe$refill}) and the two switch linkages the user ruled
 * ({@link #pe$advancedAllowed}, {@link #pe$radiusAllowed}).
 *
 * <p><b>Why a class of its own.</b> A port is a GregTech {@code MTEHatch*}, and this build compiles against GregTech, AE2 and
 * Thaumcraft with {@code compileOnly}: the test JVM has no {@code MTEHatchInputBus} and no {@code INode} to load. Nothing here
 * names a Minecraft, GregTech or Thaumcraft type - every argument and answer is an {@code int}, a {@code boolean} or a
 * {@link String} - so the suite loads this class and exercises each rule directly instead of reading bytes for it.</p>
 *
 * <p><b>Only the five types the panel may force.</b> {@code thaumcraft.api.nodes.NodeType} also carries {@code DARK}, which the
 * user's ruling leaves out on purpose: it is the one type a player can only reach by feeding a node a sinister thing, so it is
 * never a button. {@link #pe$isType} is therefore the gate the seam's setter asks before it writes anything.</p>
 */
public final class PeNodeAnchorCore {

    /** {@code NodeType.NORMAL}: the plain node. */
    public static final String PE_TYPE_NORMAL = "NORMAL";
    /** {@code NodeType.UNSTABLE}: the node that throws flux on every draw. */
    public static final String PE_TYPE_UNSTABLE = "UNSTABLE";
    /** {@code NodeType.PURE}: the node that cleanses the aura around it. */
    public static final String PE_TYPE_PURE = "PURE";
    /** {@code NodeType.TAINTED}: the node that spreads taint. */
    public static final String PE_TYPE_TAINTED = "TAINTED";
    /** {@code NodeType.HUNGRY}: the node that eats the blocks around it - the one {@link #pe$radiusAllowed} asks about. */
    public static final String PE_TYPE_HUNGRY = "HUNGRY";

    /**
     * <b>The five types the panel lists, in its order</b>, spelled as {@code NodeType#name()} answers them. Every consumer
     * walks this array instead of listing types of its own, so "the panel forces five and not six" is a fact about one
     * constant.
     */
    public static final String[] PE_TYPES = { PE_TYPE_NORMAL, PE_TYPE_UNSTABLE, PE_TYPE_PURE, PE_TYPE_TAINTED,
        PE_TYPE_HUNGRY };

    /** Numerator of one switch's cap cut: {@code 4/5}, i.e. the 0.8 the user ruled, held as a ratio so the cut is exact. */
    public static final int PE_SCALE_NUM = 4;
    /** Denominator of the cap cut. */
    public static final int PE_SCALE_DEN = 5;
    /** Denominator of the refining refill: one point per thousand of the cap, i.e. 0.1%, never less than one. */
    public static final int PE_REFINE_DEN = 1000;

    /**
     * <b>The view radius of a hungry node.</b> {@link #PE_RADIUS_NATIVE} is Thaumcraft's own sixteen - the value a fresh row
     * starts on, and the one value at which this mod <b>does not interfere</b> ({@link #pe$radiusIntervenes}). {@code 0} is
     * the off switch of the bite itself ({@link #pe$radiusOff}): the block eating and the entity pull both stop. There is no
     * {@code -1} and no other negative: the row's value is a radius, not a switch, and {@link #pe$radius} is the only clamp.
     */
    public static final int PE_RADIUS_NATIVE = 16;
    /** Smallest settable radius: zero, i.e. "do not eat". */
    public static final int PE_RADIUS_MIN = 0;
    /** Largest settable radius: eight times the native reach, and the number the panel steps up to. */
    public static final int PE_RADIUS_MAX = 32;
    /**
     * <b>The lookup answer "no row speaks for this node"</b> - never a settable value and never stored: it is what
     * {@link #pe$radiusAt} says about a node no chamber has leased, and the mixin reads it as "let Thaumcraft do what it
     * always did".
     */
    public static final int PE_RADIUS_NONE = -1;
    /**
     * <b>How long one lease survives without a renewal, in milliseconds.</b> The port renews it once a second, so three
     * seconds means a row that stops ticking (chunk unloaded, block broken, role switched off) loses its grip on the node
     * after at most three missed renewals instead of leaving a radius behind forever.
     */
    public static final long PE_RADIUS_LEASE_MS = 3000L;

    /** One leased radius per node, keyed by dimension and then by packed block position; value is stamp + radius. */
    private static final Map<Integer, Map<Long, Long>> PE_RADIUS_LEASES = new ConcurrentHashMap<Integer, Map<Long, Long>>();

    /** The three answers of {@link #pe$nodeState} that a switch may not be driven from - all but {@link #PE_STATE_BOUND}. */
    public static final String PE_STATE_BOUND = "node bound";
    /** Nothing is bound to the block, so there is no coordinate to read and nothing to write. */
    public static final String PE_STATE_UNBOUND = "no node bound";
    /** Bound, but the chunk that holds the node is not resident: the node is unknown rather than gone. */
    public static final String PE_STATE_UNLOADED = "node not loaded";
    /** Bound and resident, but no node stands there any more. */
    public static final String PE_STATE_MISSING = "node gone";

    private PeNodeAnchorCore() {}

    /** Whether {@code type} is one of the five a switch may force; {@code DARK} and every spelling mistake answer false. */
    public static boolean pe$isType(String type) {
        if (type == null) return false;
        for (int i = 0; i < PE_TYPES.length; i++) {
            if (PE_TYPES[i].equals(type)) return true;
        }
        return false;
    }

    /**
     * <b>Whether asking for {@code wanted} is a real switch.</b> The same type is not: a call that names the type the node
     * already has performs no write at all and therefore costs no cap - the user's ruling, and the reason the seam's setter
     * asks this before it touches anything.
     */
    public static boolean pe$switches(String current, String wanted) {
        return pe$isType(wanted) && !wanted.equals(current);
    }

    /** <b>One real switch's new cap:</b> {@code floor(base * 4 / 5)}, never below zero. */
    public static int pe$scaledCap(int base) {
        if (base <= 0) return 0;
        final long scaled = (long) base * PE_SCALE_NUM / PE_SCALE_DEN;
        return scaled > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) scaled;
    }

    /**
     * <b>How much of {@code current} a cap of {@code cap} no longer allows</b>; zero while it still fits. This is the figure
     * the seam hands to {@code takeFromContainer}, so "the vis a node already held is clipped to the new cap" is one
     * subtraction rather than a loop at the call site.
     */
    public static int pe$excess(int current, int cap) {
        final int room = cap < 0 ? 0 : cap;
        return current > room ? current - room : 0;
    }

    /**
     * <b>One refining second's refill for one aspect:</b> {@code max(1, ceil(base * 0.001))} - 0.1% of the cap, at least one
     * point. The {@code ceil} is integer arithmetic ({@code (base + 999) / 1000}) so no float rounding can turn a thousandth
     * into zero, and the floor of one is what makes a small node refill at all.
     */
    public static int pe$refill(int base) {
        final long cap = base < 0 ? 0L : base;
        final long thousandth = (cap + PE_REFINE_DEN - 1L) / PE_REFINE_DEN;
        return (int) Math.max(1L, thousandth);
    }

    /**
     * <b>Whether the advanced stabilisation may be set to {@code requested}.</b> Switching it <em>on</em> needs the plain
     * stabilisation already on; switching it off is always allowed, because a switch that cannot be turned off is a trap.
     */
    public static boolean pe$advancedAllowed(boolean stabilised, boolean requested) {
        return !requested || stabilised;
    }

    /**
     * <b>Whether the view radius may be set to {@code requested}.</b> Switching it <em>on</em> needs a {@code HUNGRY} node -
     * the only type that eats what stands inside a radius - and switching it off is always allowed, on the same rule as
     * {@link #pe$advancedAllowed}.
     */
    public static boolean pe$radiusAllowed(boolean hungry, boolean requested) {
        return !requested || hungry;
    }

    /**
     * <b>The node lock the two stabilisation switches ask for:</b> {@code 2} for the advanced stabiliser, {@code 1} for the
     * plain one, and {@code 0} - unlocked - when neither is on. The advanced switch needs the plain one
     * ({@link #pe$advancedAllowed}), so the two can never disagree about which of them wins; turning both off restores the
     * node's own {@code 0} instead of leaving the last value behind.
     */
    public static int pe$nodeLock(boolean stabilised, boolean advanced) {
        if (advanced && stabilised) return 2;
        return stabilised ? 1 : 0;
    }

    /** <b>The only clamp of a radius:</b> {@code requested} cut into {@code [0, 32]}; both ends are settable, nothing else is. */
    public static int pe$radius(int requested) {
        if (requested < PE_RADIUS_MIN) return PE_RADIUS_MIN;
        return requested > PE_RADIUS_MAX ? PE_RADIUS_MAX : requested;
    }

    /** <b>One step of the panel's {@code -}/{@code +} pair:</b> {@code current + delta}, clamped by {@link #pe$radius}. */
    public static int pe$radiusStep(int current, int delta) {
        final long stepped = (long) pe$radius(current) + delta;
        if (stepped < PE_RADIUS_MIN) return PE_RADIUS_MIN;
        return stepped > PE_RADIUS_MAX ? PE_RADIUS_MAX : (int) stepped;
    }

    /**
     * <b>Whether the radius switches the bite off</b>: {@code 0} is the one value that cancels both hungry-node passes.
     * {@link #PE_RADIUS_NONE} - the lookup's "nobody claims this node" - is never a radius and therefore never off.
     */
    public static boolean pe$radiusOff(int radius) {
        return radius >= PE_RADIUS_MIN && pe$radius(radius) == PE_RADIUS_MIN;
    }

    /**
     * <b>Whether this mod has to eat the block itself.</b> Every radius except the native sixteen differs from what
     * Thaumcraft would do, so the mixin takes the pass over; at {@link #PE_RADIUS_NATIVE} it steps out of the way and the
     * original method runs untouched, which is what keeps "radius 16" bit-for-bit the behaviour of before this wave.
     */
    public static boolean pe$radiusIntervenes(int radius) {
        return radius >= PE_RADIUS_MIN && pe$radius(radius) != PE_RADIUS_NATIVE;
    }

    // ---------------------------------------------------------------- the radius registry

    /**
     * <b>Renews one node's lease</b>: from now on, for {@link #PE_RADIUS_LEASE_MS}, the hungry node at those coordinates eats
     * inside {@code radius}. Called by the port's once-a-second tick - the same clock that renews the binding - so a node
     * whose chamber is gone stops being governed at the same rate the binding is lost, and <b>the mixin never walks a world
     * to find out</b>.
     */
    public static void pe$radiusLease(int dim, int x, int y, int z, int radius, long now) {
        Map<Long, Long> inner = PE_RADIUS_LEASES.get(Integer.valueOf(dim));
        if (inner == null) {
            inner = new ConcurrentHashMap<Long, Long>();
            PE_RADIUS_LEASES.put(Integer.valueOf(dim), inner);
        }
        inner.put(Long.valueOf(pe$posKey(x, y, z)), Long.valueOf((now << 8) | (pe$radius(radius) & 0xFF)));
    }

    /**
     * <b>The radius a chamber is holding that node at</b>, {@link #PE_RADIUS_NONE} when none is - which is also the answer for
     * a lease that ran out. An expired entry is dropped on the way out, so the table cannot grow without bound.
     */
    public static int pe$radiusAt(int dim, int x, int y, int z, long now) {
        final Map<Long, Long> inner = PE_RADIUS_LEASES.get(Integer.valueOf(dim));
        if (inner == null) return PE_RADIUS_NONE;
        final Long key = Long.valueOf(pe$posKey(x, y, z));
        final Long value = inner.get(key);
        if (value == null) return PE_RADIUS_NONE;
        final long packed = value.longValue();
        final long stamp = packed >>> 8;
        if (now - stamp > PE_RADIUS_LEASE_MS) {
            inner.remove(key);
            return PE_RADIUS_NONE;
        }
        return (int) (packed & 0xFFL);
    }

    /** <b>Drops one node's lease</b>, which the port does the moment the node stops being hungry or the binding goes. */
    public static void pe$radiusRelease(int dim, int x, int y, int z) {
        final Map<Long, Long> inner = PE_RADIUS_LEASES.get(Integer.valueOf(dim));
        if (inner != null) inner.remove(Long.valueOf(pe$posKey(x, y, z)));
    }

    /** One block position packed into a key: 26 bits of x, 12 of y and 26 of z - the world border fits with room to spare. */
    private static long pe$posKey(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (y & 0xFFF) << 26) | (z & 0x3FFFFFF);
    }

    /**
     * <b>What the panel's first row says about the binding</b>, from the three facts the port can really see: whether a triple
     * is stored, whether its chunk is resident, and whether a node still stands there. "Not loaded" and "gone" are kept apart
     * on purpose - only "gone" may drop a binding, and a chunk the server has unloaded must never cost one.
     */
    public static String pe$nodeState(boolean bound, boolean resident, boolean present) {
        if (!bound) return PE_STATE_UNBOUND;
        if (!resident) return PE_STATE_UNLOADED;
        return present ? PE_STATE_BOUND : PE_STATE_MISSING;
    }
}
