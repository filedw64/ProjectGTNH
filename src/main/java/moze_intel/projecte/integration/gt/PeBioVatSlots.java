package moze_intel.projecte.integration.gt;

/**
 * <b>The two bacterial vat rows do not have the same slots, and this is the one table that says so.</b>
 * {@link HatchRole#BIOSPHERE_RED} (人造生物圈) owns <b>one real slot</b> - the radioactive specimen it supplies sievert
 * from - and {@link HatchRole#HEAVEN_PLAN_PAN} (天国计划) owns <b>four ghost culture dishes</b> and <b>no radioactive slot at
 * all</b>, because the heaven plan does not need a specimen: it removes the radioactivity requirement instead of paying it.
 *
 * <p><b>Why a table rather than indexes on the port.</b> The port, the container page, the page's status line and the NEI
 * drop each need to know "which index is the dish area on this block"; the first version of this code answered with one
 * shared 5 slot layout (specimen 0, dishes 1-4) for both rows, which put a radioactive slot on the celestial page and made
 * every downstream index wrong by one. Every consumer now derives its numbers from here, so the layout cannot differ
 * between the port and the page it is drawn on. All four methods are pure and total: an unknown role answers "no slots",
 * which is a page with nothing in it rather than an exception.</p>
 *
 * <p><b>A dish slot index is not a block array index.</b> The celestial page's four slots are local 0..3 and they map to
 * {@code MTEHatchProjectEBase#pe$heavenCultures[0..3]}; the red matter page has no dish slots at all, so
 * {@link #dishIndex(HatchRole, int)} answers {@code -1} for every one of its positions. That mapping is
 * {@link #dishIndex(HatchRole, int)} and nothing else may compute it.</p>
 */
public final class PeBioVatSlots {

    /** The one slot the red matter module owns: the specimen whose {@code recipeSievert} is supplied forever. */
    public static final int PE_RAD_SLOTS = 1;

    /** The four ghost dish slots of the heaven plan, i.e. {@code MTEHatchProjectEBase#PE_HEAVEN_CULTURE_SLOTS}. */
    public static final int PE_DISH_SLOTS = MTEHatchProjectEBase.PE_HEAVEN_CULTURE_SLOTS;

    private PeBioVatSlots() {}

    /**
     * How many slots this row's page shows: {@value #PE_RAD_SLOTS} for the red matter row, {@value #PE_DISH_SLOTS} for the
     * celestial one, {@code 0} for a block that carries neither (a page that can be opened but has no content).
     */
    public static int slotCount(HatchRole role) {
        if (role == HatchRole.BIOSPHERE_RED) return PE_RAD_SLOTS;
        if (role == HatchRole.HEAVEN_PLAN_PAN) return PE_DISH_SLOTS;
        return 0;
    }

    /** The index of the radioactive slot, or {@code -1} on a row that has none - which is the celestial one. */
    public static int radIndex(HatchRole role) {
        return role == HatchRole.BIOSPHERE_RED ? 0 : -1;
    }

    /** The index of the first ghost dish slot, or {@code -1} on a row that has none - which is the red matter one. */
    public static int dishStart(HatchRole role) {
        return role == HatchRole.HEAVEN_PLAN_PAN ? 0 : -1;
    }

    /** Whether {@code slot} (a position inside the page) is a ghost dish slot on this row. */
    public static boolean isDish(HatchRole role, int slot) {
        final int start = dishStart(role);
        return start >= 0 && slot >= start && slot < start + PE_DISH_SLOTS;
    }

    /**
     * Which of the block's four recorded dishes a page position addresses ({@code 0..3}), or {@code -1} for a position that
     * is not a dish slot. <b>The only place this mapping exists</b> - the celestial page's local 0 is the block's dish 0.
     */
    public static int dishIndex(HatchRole role, int slot) {
        return isDish(role, slot) ? slot - dishStart(role) : -1;
    }
}
