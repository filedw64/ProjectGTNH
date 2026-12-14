package moze_intel.projecte.integration.gt;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import bartworks.common.loaders.BioItemList;

/**
 * <b>Row 62's one predicate: is this stack a culture dish?</b> The four ghost slots of
 * {@link HatchRole#HEAVEN_PLAN_PAN} are meant to hold Petri dishes and nothing else, because a slot that records a random
 * item would enable the row, make the panel say "1 dish" and then match no Bacterial Vat recipe at all - the hardest
 * failure mode there is to diagnose, since everything looks switched on. This class is the whole of the gate
 * ({@code MTEHatchProjectEBase#pe$moveCultureDish}) and of the count
 * ({@code MTEHatchProjectEBase#pe$heavenCultureCount}).
 *
 * <p><b>How the dish is identified, and why not by its field.</b> Bartworks builds a dish as
 * {@code new ItemStack(vanillaBioLabParts)} with the culture in the NBT
 * ({@code BioItemList.java:73-78}) - so the <em>identity</em> of a dish is that one item, and the NBT only says
 * <em>which</em> culture it is. That item is <b>{@code private static final} ({@code BioItemList.java:40})</b> and
 * therefore not readable from here; it is not reached by reflection either, because the class has a public factory that
 * hands the very same item back: {@link BioItemList#getPetriDish(bartworks.util.BioCulture)} with a {@code null}
 * culture answers {@code new ItemStack(vanillaBioLabParts)} with no NBT, which is the dish item and nothing else. The
 * identity test is therefore {@code stack.getItem() == that item} and never a copy of the private field.</p>
 *
 * <p><b>NBT is deliberately not part of the test.</b> A dish with no culture is the empty dish and is a legitimate thing
 * to record; a dish's culture is what a recipe matches, and {@code pe$bioVatCultures()} hands the stacks over for the host
 * to compare. Gating on "has a culture" would refuse the empty dish while still not proving the recorded culture is one
 * the vat has a recipe for - so the cheap, honest line is "it is a dish".</p>
 *
 * <p><b>Why the item is a parameter of the rule.</b> The two argument overload is the rule; the one argument overload
 * resolves Bartworks' live item. That keeps the predicate testable without a game ({@code PeBioVatModuleTest} builds two
 * bare {@code Item} instances and asks), which is the same split {@link PeBioVatSievert} uses.</p>
 */
public final class PeBioVatDish {

    /** The dish item, resolved once: the factory allocates a stack per call and this is asked on every click. */
    private static Item pe$dishItem;

    /**
     * Whether the resolution above has been attempted. A failure is remembered instead of retried: this predicate runs in
     * the panel's render and click paths, so throwing there every frame would be far worse than refusing every insertion -
     * and a pack without Bartworks' dish row refuses, which is the safe answer.
     */
    private static boolean pe$resolved;

    private PeBioVatDish() {}

    /**
     * Whether {@code stack} is a culture dish, {@code dishItem} being the item that identifies one. {@code false} for an
     * empty slot, a zero sized stack and an unresolved {@code dishItem}, so a caller never has to null check first.
     */
    public static boolean pe$isPetriDish(ItemStack stack, Item dishItem) {
        if (dishItem == null || stack == null || stack.stackSize <= 0) return false;
        return stack.getItem() == dishItem;
    }

    /**
     * The same question against Bartworks' live dish item. A pack without Bartworks has no dish item to resolve, and this
     * answers {@code false} for everything - which makes the row refuse every insertion instead of recording a specimen
     * nothing could ever match.
     */
    public static boolean pe$isPetriDish(ItemStack stack) {
        return pe$isPetriDish(stack, pe$dishItem());
    }

    /**
     * The one item that identifies a culture dish, or {@code null} where the pack has no such row. Resolved through the
     * public factory, see the class doc: {@code getPetriDish(null)} is {@code vanillaBioLabParts} with no NBT.
     */
    private static Item pe$dishItem() {
        if (pe$resolved) return pe$dishItem;
        pe$resolved = true;
        try {
            final ItemStack empty = BioItemList.getPetriDish(null);
            pe$dishItem = empty == null ? null : empty.getItem();
        } catch (Throwable refused) {
            // A dish row this pack cannot build leaves the item null, which refuses every insertion - the safe direction,
            // and it is never retried (see pe$resolved's note).
            pe$dishItem = null;
        }
        return pe$dishItem;
    }
}
