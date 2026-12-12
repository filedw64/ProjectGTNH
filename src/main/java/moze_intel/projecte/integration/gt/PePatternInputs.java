package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;

/**
 * <b>The one pure rule behind role 1's shared catalogue: "the stacks that are really there, in slot order".</b>
 * {@code MTEHatchPatternInputPort#getSharedItems} and its {@code PatternSlot#getPatternInputs} both answer exactly this
 * list today (circuit slot first, then the 9x9 catalogue, nulls and emptied stacks dropped, the stacks themselves never
 * copied), and both used to build it through an {@link java.util.ArrayList} after allocating an 82 element staging array.
 * Pulling the rule out here makes it testable without a GregTech tile - which is the only way to prove that the cached
 * version answers the same list.
 *
 * <p><b>What is preserved on purpose.</b> The result holds the <em>same</em> {@link ItemStack} objects as the inventory, in
 * the same order: a copy would break the not-consumed accounting (GregTech lowers {@code stackSize} on what it is handed)
 * and a reordering would move which stack of a duplicated item is charged first.</p>
 */
public final class PePatternInputs {

    private PePatternInputs() {}

    /**
     * The stacks of {@code source} that are really present, in array order - {@code null} entries and stacks with a
     * non-positive size are skipped, everything else is handed back <b>by reference</b>. A {@code null} or empty source
     * answers an empty array, never {@code null}.
     */
    public static ItemStack[] pe$present(ItemStack[] source) {
        if (source == null || source.length == 0) return new ItemStack[0];
        int count = 0;
        for (ItemStack stack : source) {
            if (stack != null && stack.stackSize > 0) count++;
        }
        if (count == 0) return new ItemStack[0];
        if (count == source.length) {
            // Nothing to filter: the array itself is the answer, which is also what makes "same instance" observable.
            return source;
        }
        final ItemStack[] present = new ItemStack[count];
        int at = 0;
        for (ItemStack stack : source) {
            if (stack != null && stack.stackSize > 0) present[at++] = stack;
        }
        return present;
    }

    /**
     * Whether two answers of {@link #pe$present(ItemStack[])} describe the same contents: same length, and the same stack
     * object in every position. Sizes are deliberately not compared - they move in place while a recipe runs, and the array
     * holds the live objects, so the sizes follow by themselves.
     */
    public static boolean pe$sameContents(ItemStack[] a, ItemStack[] b) {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) return false;
        }
        return true;
    }
}
