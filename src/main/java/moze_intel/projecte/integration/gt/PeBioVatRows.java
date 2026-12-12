package moze_intel.projecte.integration.gt;

/**
 * <b>Which of the two bacterial vat rows a block carries, as one testable rule.</b> {@link HatchRole#BIOSPHERE_RED} and
 * {@link HatchRole#HEAVEN_PLAN_PAN} share a window id ({@code Constants#PEGT_BIOVAT_GUI}) and
 * {@code PEGTHatchGuiHandler#roleOf(int)} cannot answer with the real one - it is handed an id and no block, so it answers a
 * default. Every gate that asks the block "do you have this row?" must therefore normalise first, and this class is that
 * normalisation.
 *
 * <p><b>Why it is a separate, pure class.</b> The bug this exists for was a <em>value</em> error, not an ordering error: the
 * gate asked a pan-galactic block whether it supports the red matter row, which is always {@code false}, so the page never
 * opened. A pure function over two booleans can be asserted directly in a test JVM, while the gate itself cannot - it lives
 * on a GregTech tile that no test can build. Testing the rule where it is testable is what keeps this from happening a
 * third time.</p>
 *
 * <p><b>Both true cannot happen, and has an answer anyway.</b> A block carries exactly one of the two rows
 * ({@code MTEHatchRedMatterUltimate#PE_SUPPORTED} names 61, {@code MTEHatchPanGalactic#PE_SUPPORTED} names 62), so the
 * fourth combination is unreachable in game. It is answered with the celestial row, on the same preference
 * {@link PeBioVatMode#strongest} states - the heaven plan is the more specific module - so that an impossible state still has
 * one documented answer instead of an accidental one.</p>
 */
public final class PeBioVatRows {

    private PeBioVatRows() {}

    /**
     * The row this block carries, or {@code null} for a block that carries neither (which opens no page: a window over a
     * module that does not exist is the failure this answer exists to prevent).
     */
    public static HatchRole pick(boolean supportsBiosphere, boolean supportsHeaven) {
        if (supportsHeaven) return HatchRole.HEAVEN_PLAN_PAN;
        return supportsBiosphere ? HatchRole.BIOSPHERE_RED : null;
    }

    /**
     * The normalisation the gate applies: a role outside this pair is returned untouched (every other row names exactly one
     * window and needs no normalising), and one of the pair is replaced by the row this block really carries.
     */
    public static HatchRole pick(HatchRole asked, boolean supportsBiosphere, boolean supportsHeaven) {
        if (asked != HatchRole.BIOSPHERE_RED && asked != HatchRole.HEAVEN_PLAN_PAN) return asked;
        return pick(supportsBiosphere, supportsHeaven);
    }
}
