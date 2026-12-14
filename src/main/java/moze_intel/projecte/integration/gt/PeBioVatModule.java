package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;

/**
 * Frozen contract (coordinator) implemented by exactly two blocks of the line: {@code MTEHatchRedMatterUltimate}
 * (row 61, 人造生物圈) and {@code MTEHatchPanGalactic} (row 62, 天国计划).
 *
 * <p>The host side never looks at a role bit, an NBT key or a class of this mod: it asks the attached blocks through
 * this interface, which is why the host injections work for <b>any</b> machine running the Bacterial Vat recipe map and
 * not just for the class it was written against. Every method is cheap and side effect free - it is called once per
 * recipe check, from the server thread, on the block's own tile entity.</p>
 */
public interface PeBioVatModule {

    /**
     * What this block asks of the host right now. A row that is registered but switched off, or whose own precondition
     * is not met (no radioactive item in the slot / no culture dish picked), answers {@link PeBioVatMode#NONE}.
     */
    PeBioVatMode pe$bioVatMode();

    /**
     * The sievert the red matter module keeps supplying: the {@code recipeSievert} of the radioactive material in its
     * slot, unchanged forever (no consumption, no decay). {@code 0} unless the mode is
     * {@link PeBioVatMode#BIOSPHERE}.
     */
    int pe$bioVatSievert();

    /**
     * The pan galactic module's culture dishes in slot order, empty slots as {@code null}. Length is at most
     * {@code MTEHatchPanGalactic.PE_HEAVEN_CULTURE_SLOTS}. The array is a copy: mutating it changes nothing, and the
     * host must only ever read it (a recipe's {@code mSpecialItems} is compared against these stacks, never against the
     * copies).
     */
    ItemStack[] pe$bioVatCultures();
}
