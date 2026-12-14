package moze_intel.projecte.integration.gt;

/**
 * Frozen contract (coordinator) between the two blocks that can drive a Bacterial Vat host and the host side
 * injections that read them. Nothing here knows about GregTech: it is the whole vocabulary the two halves share.
 *
 * <p>Arbitration is one rule and it lives here: <b>{@link #HEAVEN} beats {@link #BIOSPHERE}</b>, and {@link #NONE} loses
 * to both. A host asks every attached module for its mode and keeps {@link #strongest} of the answers, so two blocks in
 * one structure never need to find each other.</p>
 */
public enum PeBioVatMode {

    /** The block carries neither row, or its row is switched off, or its own precondition is not met right now. */
    NONE,
    /** Row 61 on the red matter block: constant sievert from a real item, 1001x on both fluid sides. */
    BIOSPHERE,
    /** Row 62 on the pan galactic block: no radioactivity at all, up to four virtual culture dishes, 1x in / 1001x out. */
    HEAVEN;

    /** The stronger of the two answers; {@code null} counts as {@link #NONE}. */
    public static PeBioVatMode strongest(PeBioVatMode a, PeBioVatMode b) {
        final PeBioVatMode left = a == null ? NONE : a;
        final PeBioVatMode right = b == null ? NONE : b;
        return left.ordinal() >= right.ordinal() ? left : right;
    }
}
