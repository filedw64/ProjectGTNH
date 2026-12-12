package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The <b>display</b> order of the role rail ({@link PEGTHatchRail}), which is not the enum's own order.
 *
 * <p><b>Why not just move the constants.</b> {@link HatchRole#ordinal()} is a <b>save format</b>: {@link HatchRole#bit()}
 * is {@code 1L << (ordinal & 63)} and the block's two role masks are {@code long[]} indexed by
 * {@link HatchRole#word()} - so reordering the constants would rewrite every existing save's mask, silently, into a set of
 * different roles. The three rows wave 25 added (64 wireless send bus, 65 manual fluid input, 66 wireless send hatch) were
 * appended for that reason and therefore sit at the end of {@link HatchRole#values()}.</p>
 *
 * <p><b>So the order is written out here instead.</b> The player asked for those three rows to sit right under role 2
 * ({@link HatchRole#MANUAL_INPUT_4X4}) in the overview rail: they are the manual-input family of the dark matter hatch and
 * reading them forty rows below it is what the request was about. This class is the one place that order is stated, and
 * {@link PEGTHatchRail} builds its cells from it - the enum keeps its ordinals, the tests that pin
 * {@code HatchRole.values()} keep passing, and the rail still filters by the block's supported mask on its own.</p>
 */
final class PeRoleDisplayOrder {

    /** The row the three moved ones follow: role 2, the manual input bus they belong with. */
    private static final HatchRole PE_AFTER = HatchRole.MANUAL_INPUT_4X4;

    /**
     * The rows shown right after {@link #PE_AFTER}, in their own order: 64 (the item half), 65 (manual fluid), 66 (the
     * fluid half). Written as an array rather than a {@code List.of} because this build may not use Java 9+ stdlib - the
     * classes are there at compile time and throw {@code NoSuchMethodError} at runtime.
     */
    private static final HatchRole[] PE_MOVED = { HatchRole.WIRELESS_SEND_BUS, HatchRole.MANUAL_FLUID_INPUT,
        HatchRole.WIRELESS_SEND_HATCH };

    private PeRoleDisplayOrder() {}

    /**
     * Every role, in the order the rail draws it: {@link HatchRole#values()} with {@link #PE_MOVED} hoisted to sit directly
     * under {@link #PE_AFTER}. A caller filters this by its own supported mask, exactly as it filtered {@code values()}.
     */
    static List<HatchRole> displayOrder() {
        final List<HatchRole> order = new ArrayList<>(HatchRole.values().length);
        for (HatchRole role : HatchRole.values()) {
            if (pe$moved(role)) continue;
            order.add(role);
            if (role == PE_AFTER) order.addAll(Arrays.asList(PE_MOVED));
        }
        return order;
    }

    /** Whether that role is one of the three drawn under {@link #PE_AFTER} instead of in its enum position. */
    private static boolean pe$moved(HatchRole role) {
        for (HatchRole moved : PE_MOVED) {
            if (moved == role) return true;
        }
        return false;
    }
}
