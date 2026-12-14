package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.recipe.RecipeMap;

/**
 * <b>Role 29's decisions, as functions.</b> Three questions are asked by a block that shares one machine with siblings of
 * its own kind, and every one of them is answered here rather than in the block, so it can be asserted without a world:
 * <ul>
 * <li><i>Who serves a claimed recipe map?</i> {@link #arbitrate} - the sibling with the smallest (x,y,z). Coordinates and
 * not the order of the list, because that order is the order a {@code WeakHashMap} happened to hand out, i.e. no order at
 * all: two blocks that both claimed the same map would otherwise swap the job whenever a structure check re-attached them,
 * and the machine's recipe would change under a running batch.</li>
 * <li><i>Which maps may a block offer?</i> {@link #selectable} - every map the host accepts, minus the one the block
 * already holds, so the panel's cycle button never answers with the name it just showed.</li>
 * <li><i>Which map is a stored name?</i> {@link #resolve} - the map itself, or {@code null} when the name is unknown, which
 * is what a save written on a machine that had that map installed must degrade to instead of an exception.</li>
 * </ul>
 *
 * <p><b>Why the pure overloads.</b> The three questions above are answered on plain lists (coordinates as {@code int[]},
 * names as {@code String}); the {@link MTEHatchProjectEBase}/{@link RecipeMap} versions are thin wrappers that read the
 * two fields off a block and the names off a {@code RecipeMap}. The rules - lexicographic order, dropping the current
 * claim, unknown name means no answer - are therefore testable by a unit test that never starts Minecraft.</p>
 *
 * <p><b>Nothing here writes state.</b> Every method is a question; the block that asks decides what to do with the answer,
 * which keeps "who wins" and "may the player do this now" in two places instead of tangled in one.</p>
 */
public final class PeSecondSelf {

    private PeSecondSelf() {}

    /**
     * The winner of a claim, as an index into {@code coords}/{@code claims}, or {@code -1} when nobody holds the claim.
     *
     * <p>The two lists are parallel and are filtered by the caller: {@code claims[i]} is the map name block {@code i} has
     * stored, and a block whose role is switched off never reaches this method. The winner is the <b>lexicographically
     * smallest</b> (x, then y, then z) of the entries that hold {@code modeName} - a total order on the coordinates, so the
     * answer is the same however the list is ordered and whatever order the siblings were enumerated in.</p>
     */
    static int arbitrateIndex(List<int[]> coords, List<String> claims, String modeName) {
        if (coords == null || claims == null || modeName == null || modeName.isEmpty()) return -1;
        final int size = Math.min(coords.size(), claims.size());
        int winner = -1;
        for (int i = 0; i < size; i++) {
            if (!modeName.equals(claims.get(i))) continue;
            final int[] here = coords.get(i);
            // A block without a position cannot win an order that is made of positions; it is skipped rather than given a
            // sentinel coordinate, because a sentinel would silently win or lose against a block at the world's edge.
            if (here == null || here.length < 3) continue;
            if (winner < 0 || less(here, coords.get(winner))) winner = i;
        }
        return winner;
    }

    /** Whether {@code a} sorts before {@code b} in (x,y,z) order. */
    private static boolean less(int[] a, int[] b) {
        if (a[0] != b[0]) return a[0] < b[0];
        if (a[1] != b[1]) return a[1] < b[1];
        return a[2] < b[2];
    }

    /**
     * The block that serves {@code modeName} among these siblings, or {@code null} when none of them does.
     *
     * <p>Only blocks whose {@link HatchRole#SECOND_SELF_STACK} row is switched on take part: a block that is not serving
     * the role holds no claim the machine can use, whatever its saved map name says. A block without a base tile is
     * skipped for the same reason it is skipped in {@link #arbitrateIndex}.</p>
     */
    public static MTEHatchProjectEBase arbitrate(List<MTEHatchProjectEBase> siblings, String modeName) {
        if (siblings == null || siblings.isEmpty() || modeName == null || modeName.isEmpty()) return null;
        final List<int[]> coords = new ArrayList<>(siblings.size());
        final List<String> claims = new ArrayList<>(siblings.size());
        final List<MTEHatchProjectEBase> kept = new ArrayList<>(siblings.size());
        for (int i = 0, size = siblings.size(); i < size; i++) {
            final MTEHatchProjectEBase hatch = siblings.get(i);
            if (hatch == null || !hatch.isValid() || !hatch.pe$roleEnabled(HatchRole.SECOND_SELF_STACK)) continue;
            final IGregTechTileEntity tile = hatch.getBaseMetaTileEntity();
            if (tile == null) continue;
            coords.add(new int[] { tile.getXCoord(), tile.getYCoord(), tile.getZCoord() });
            claims.add(hatch.pe$secondSelfMapName());
            kept.add(hatch);
        }
        final int winner = arbitrateIndex(coords, claims, modeName);
        return winner < 0 ? null : kept.get(winner);
    }

    /**
     * The maps a block may offer, in the order the host lists them, with {@code selfClaim} removed.
     *
     * <p>{@code selfClaim} is dropped because the panel's cycle button walks this list: offering the name the block already
     * holds would make one press of the button change nothing and read as a broken button. An empty or unknown claim drops
     * nothing, so an unclaimed block is offered every map - which is exactly the state the first press has to leave.</p>
     */
    static List<String> selectable(Collection<RecipeMap<?>> available, String selfClaim) {
        return selectableNames(unlocalizedNames(available), selfClaim);
    }

    /** {@link #selectable} on names, so the rule can be tested without a {@code RecipeMap}. */
    static List<String> selectableNames(List<String> available, String selfClaim) {
        if (available == null || available.isEmpty()) return Collections.emptyList();
        final List<String> names = new ArrayList<>(available.size());
        for (int i = 0, size = available.size(); i < size; i++) {
            final String name = available.get(i);
            if (name == null || name.isEmpty() || name.equals(selfClaim)) continue;
            names.add(name);
        }
        return Collections.unmodifiableList(names);
    }

    /**
     * {@link #selectable} with the mode the host is switched to dropped as well.
     *
     * <p>The host already serves its own mode, so that mode is occupied by the host itself and must not be offered to a
     * second-self block: a claim on it would win its arbitration and then serve nothing, because the machine was already
     * running that map. The same exclusion has to run on the read side, and does, in the block's claim resolution - a host
     * whose mode the player later flips onto a claimed map is a conflict, not a silent duplicate.</p>
     */
    static List<String> selectable(Collection<RecipeMap<?>> available, String selfClaim, String hostClaim) {
        return selectableNames(unlocalizedNames(available), selfClaim, hostClaim);
    }

    /** {@link #selectable(Collection, String, String)} on names, so the rule is testable without a {@code RecipeMap}. */
    static List<String> selectableNames(List<String> available, String selfClaim, String hostClaim) {
        if (available == null || available.isEmpty()) return Collections.emptyList();
        final List<String> names = new ArrayList<>(available.size());
        for (int i = 0, size = available.size(); i < size; i++) {
            final String name = available.get(i);
            if (name == null || name.isEmpty() || name.equals(selfClaim) || name.equals(hostClaim)) continue;
            names.add(name);
        }
        return Collections.unmodifiableList(names);
    }

    /**
     * Finds the next unclaimed name in a cyclic list. The current name is allowed as the starting point, so a block can
     * leave its own claim; every other occupied name is skipped. Returns {@code null} when no different free name exists.
     */
    static String nextAvailable(List<String> names, String current, int dir, Collection<String> occupied) {
        if (names == null || names.isEmpty() || dir == 0) return null;
        final int step = dir > 0 ? 1 : -1;
        final int start = names.indexOf(current);
        int at = start < 0 ? (step > 0 ? -1 : 0) : start;
        final Set<String> used = occupied == null || occupied.isEmpty()
            ? Collections.<String>emptySet() : new HashSet<>(occupied);
        for (int visited = 0; visited < names.size(); visited++) {
            at = ((at + step) % names.size() + names.size()) % names.size();
            final String candidate = names.get(at);
            if (candidate != null && !candidate.isEmpty() && !candidate.equals(current)
                && !used.contains(candidate)) return candidate;
        }
        return null;
    }

    /** Returns the distinct non-empty claims. */
    static Set<String> claimedNames(Collection<String> claims) {
        if (claims == null || claims.isEmpty()) return Collections.emptySet();
        final Set<String> result = new HashSet<>();
        for (String claim : claims) if (claim != null && !claim.isEmpty()) result.add(claim);
        return result;
    }

    /**
     * The next name {@code dir} steps away from {@code current}, wrapping around, or {@code null} for an empty list.
     *
     * <p>A claim the host no longer lists (the machine was changed, or the save came from a pack with other maps) is
     * treated as "before the first": a step forward then lands on the first name and a step back on the last, so a cycle
     * button can never get stuck on a name that is not on the list any more.</p>
     */
    static String step(List<String> names, String current, int dir) {
        if (names == null || names.isEmpty() || dir == 0) return null;
        final int size = names.size();
        final int step = dir > 0 ? 1 : -1;
        final int at = current == null ? -1 : names.indexOf(current);
        if (at < 0) return step > 0 ? names.get(0) : names.get(size - 1);
        return names.get(((at + step) % size + size) % size);
    }

    /**
     * The map {@code unlocalizedName} names, or {@code null} when the host does not offer it.
     *
     * <p>{@code null} is the answer the caller has to handle anyway - an unclaimed block has no map - so a name that this
     * machine cannot resolve is reported the same way and never thrown: a claim is read on every recipe check, and a save
     * from a pack that dropped a map must cost that block its role, not the machine its tick.</p>
     */
    static RecipeMap<?> resolve(Collection<RecipeMap<?>> available, String unlocalizedName) {
        if (available == null || available.isEmpty() || unlocalizedName == null || unlocalizedName.isEmpty()) return null;
        for (RecipeMap<?> map : available) {
            if (map != null && unlocalizedName.equals(map.unlocalizedName)) return map;
        }
        return null;
    }

    /**
     * {@code name}, or the empty string for {@code null}. The unclaimed state is the empty string everywhere in role 29's
     * code, so a {@code null} that came out of a tag or a packet is normalised once instead of being tested for at every
     * reader.
     */
    static String nameOrEmpty(String name) {
        return name == null ? "" : name;
    }

    /** {@link #resolve} on names, so the rule can be tested without a {@code RecipeMap}. */
    static String resolveName(List<String> available, String unlocalizedName) {
        if (available == null || available.isEmpty() || unlocalizedName == null
            || unlocalizedName.isEmpty()) return null;
        return available.contains(unlocalizedName) ? unlocalizedName : null;
    }

    /** Splits a bounded newline list used by description packets. */
    static List<String> splitNames(String raw, char separator) {
        if (raw == null || raw.isEmpty()) return Collections.emptyList();
        final List<String> result = new ArrayList<>();
        int at = 0;
        while (at <= raw.length()) {
            final int next = raw.indexOf(separator, at);
            final String name = next < 0 ? raw.substring(at) : raw.substring(at, next);
            if (!name.isEmpty()) result.add(name);
            if (next < 0) break;
            at = next + 1;
        }
        return result;
    }


    /** Exact GUI selection: empty releases; every non-empty name must be available, distinct from the host and unoccupied. */
    static boolean canSelect(List<String> available, String host, String requested, Collection<String> occupied) {
        if (requested == null || requested.length() > 256) return false;
        return requested.isEmpty() || available != null && available.contains(requested)
            && !requested.equals(host) && (occupied == null || !occupied.contains(requested));
    }

    /** Budget for optional merge work; ordinary claimed-table matching remains available after exhaustion. */
    public static boolean withinSearchBudget(long started, long now, int searches) {
        return searches < 128 && now - started < 5_000_000L;
    }

    /** The unlocalized names of {@code available}, skipping holes; the order of the collection is kept. */
    static List<String> unlocalizedNames(Collection<RecipeMap<?>> available) {
        if (available == null || available.isEmpty()) return Collections.emptyList();
        final List<String> names = new ArrayList<>(available.size());
        for (RecipeMap<?> map : available) {
            final String name = map == null ? null : map.unlocalizedName;
            if (name != null && !name.isEmpty()) names.add(name);
        }
        return names;
    }
}
