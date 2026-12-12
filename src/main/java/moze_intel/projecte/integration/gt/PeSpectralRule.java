package moze_intel.projecte.integration.gt;

/**
 * The outcome of one spectral arbitration: which role owns the bonus, which exponent it must be paid with and in which
 * order the parallel factor is applied.
 *
 * <p><b>Why a value object instead of five lookups.</b> Five boundaries amplify an amount - the cached read
 * boundary, the batch settle, the AE deposit, the wide-lane ledger and the big-recipe ledger - and each of them
 * used to resolve the role and then read the exponent off the block by itself. Resolving the triple once in
 * {@link PeCelestialModules#spectralRule} means those five can disagree only about <em>when</em> they amplify, never
 * about which formula, which exponent or which order, and a block that is broken, reloaded or replaced between two
 * reads cannot hand a different answer to the second one. It also keeps the "one arbitration, one bonus" rule intact:
 * the object carries exactly one role, so there is no field in which a second bonus could be stored.
 *
 * <p><b>Why it is immutable and compares by value.</b> The cached read boundary keys its memo on the output array
 * identity <em>and</em> on this rule: an exponent change on the panel has to invalidate that memo even though the
 * output array is still the same object, so value equality is what makes "the rule changed" observable. A freshly
 * built instance per query rules out identity comparison - it would rebuild on every tick - while field equality
 * rebuilds exactly when the role, the exponent or the order actually moved.
 *
 * <p><b>Why the order is part of that identity.</b> {@link #order()} selects between two genuinely different totals
 * for the same inputs - {@code n^E} and {@code (n/P)^E * P} - so a memo that compared role and exponent only would keep
 * serving the previous order's number after the player flips the switch, and the flip would look broken. Being in
 * {@link #equals} is what makes it invalidate.
 *
 * <p>{@code null} means "no spectral bonus at all": {@link #of} returns {@code null} rather than a neutral instance
 * so that a missing hatch block can never be mistaken for an enabled one carrying the default exponent. Callers
 * test it first and return their input untouched, which is what "no bonus" has always meant at these boundaries.
 */
public final class PeSpectralRule {
    /** 1.25: the exponent the pan-galactic row shipped with, the red-matter row's fixed value and the safe fallback. */
    public static final int DEFAULT_EXPONENT_MILLI = 1250;

    private final HatchRole role;
    private final int exponentMilli;
    private final int order;

    private PeSpectralRule(HatchRole role, int exponentMilli, int order) {
        this.role = role;
        this.exponentMilli = exponentMilli;
        this.order = order;
    }

    /**
     * The rule for a role, a panel exponent and a panel order, or {@code null} when no role applies.
     *
     * <p>The exponent is normalised through {@link PeHatchArithmetic#snapExponent} here instead of at every read:
     * a raw panel value and its snapped neighbour produce identical amounts, so normalising at construction makes
     * {@link #equals} mean "same effective exponent" and stops the cached boundary from rebuilding for a change
     * that cannot move a single item. The order is normalised the same way for the same reason: the wire carries an
     * {@code int} and a corrupted or future value must degrade to the historical order instead of reaching the
     * formula as a third case.
     */
    public static PeSpectralRule of(HatchRole role, int exponentMilli, int order) {
        if (role == null) return null;
        return new PeSpectralRule(role, PeHatchArithmetic.snapExponent(exponentMilli), clampOrder(order));
    }

    /**
     * The same rule at {@link MTEHatchProjectEBase#PE_SPECTRAL_PARALLEL_FIRST}.
     *
     * <p>For the rows whose formula cannot express an order - the red-matter row is the linear ceil(5n/4) - and for
     * the boundaries that read an amount outside any batch and therefore have no parallel factor to place.
     */
    public static PeSpectralRule of(HatchRole role, int exponentMilli) {
        return of(role, exponentMilli, MTEHatchProjectEBase.PE_SPECTRAL_PARALLEL_FIRST);
    }

    /** {@code order} if it names a real order, {@link MTEHatchProjectEBase#PE_SPECTRAL_PARALLEL_FIRST} otherwise. */
    public static int clampOrder(int order) {
        return order == MTEHatchProjectEBase.PE_SPECTRAL_AMPLIFY_FIRST
            ? MTEHatchProjectEBase.PE_SPECTRAL_AMPLIFY_FIRST
            : MTEHatchProjectEBase.PE_SPECTRAL_PARALLEL_FIRST;
    }

    public HatchRole role() {
        return role;
    }

    /** The effective exponent in milli: always a multiple of 50 inside [500, 1500], default {@value #DEFAULT_EXPONENT_MILLI}. */
    public int exponentMilli() {
        return exponentMilli;
    }

    /** Always one of the two orders: {@code 0} pays the batch total, {@code 1} pays one copy and then the parallel factor. */
    public int order() {
        return order;
    }

    /**
     * Whether the bonus is paid per copy before the parallel factor is applied, i.e. whether this rule needs to know
     * how many copies the batch made. Only the pan-galactic row can answer yes; the red-matter row is linear and its
     * two orders coincide, so asking its callers for a parallel count would buy nothing.
     */
    public boolean amplifyFirst() {
        return role == HatchRole.SPECTRAL_DECOMPOSITION && order == MTEHatchProjectEBase.PE_SPECTRAL_AMPLIFY_FIRST;
    }

    @Override public int hashCode() {
        return 31 * (31 * role.hashCode() + exponentMilli) + order;
    }

    @Override public boolean equals(Object object) {
        if (this == object) return true;
        if (!(object instanceof PeSpectralRule)) return false;
        final PeSpectralRule other = (PeSpectralRule) object;
        return role == other.role && exponentMilli == other.exponentMilli && order == other.order;
    }

    @Override public String toString() {
        return "PeSpectralRule[" + role + ", " + exponentMilli + ", order " + order + "]";
    }
}
