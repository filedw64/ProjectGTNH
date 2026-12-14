package moze_intel.projecte.integration.gt;

import java.util.List;

import net.minecraft.item.ItemStack;

import bartworks.common.loaders.RadioHatchMaterialLoader;
import bartworks.common.loaders.RadioHatchMaterialLoader.RadioHatchMaterial;

/**
 * <b>Role 61's one question: how many sievert does the item in the slot stand for?</b> Row 61
 * ({@link HatchRole#BIOSPHERE_RED}) keeps a real item in a slot of its own and supplies that material's radioactivity to
 * the Bacterial Vat forever - nothing is consumed and nothing decays - so the whole rule of the row is one lookup in
 * Bartworks' own radioactive material table.
 *
 * <p><b>The table is Bartworks', and this class invents nothing.</b> {@code RadioHatchMaterialLoader} is what the
 * radioactive hatch itself consults ({@code MTERadioHatch.java:218-219}), its list is reachable through the public
 * {@code getRadioHatchMaterialList()} ({@code RadioHatchMaterialLoader.java:212-214}) and its single entry test is
 * {@code getRadioHatchMaterialFromInput} (:204-210). The amount is the entry's own {@code recipeSievert} field (:32) -
 * the same number the hatch displays and the vat's {@code SIEVERT} metadata is checked against
 * ({@code MTEBioVat.java:254-260}) - so "bismuth rod = 83 Sv / 198 seconds in vanilla" is table data and never a
 * constant of this mod.</p>
 *
 * <p><b>The comparison is the loader's, not a copy of it.</b> {@code getRadioHatchMaterialFromInput} answers with
 * {@code isItemEqual}, i.e. item and damage and <em>not</em> NBT. Writing the comparison out again here would be a second
 * rule that drifts the day Bartworks changes the first one, so the loader's own method is called and only the
 * {@code null} answer is interpreted.</p>
 *
 * <p><b>Why the table is a parameter.</b> The two argument overload is the rule; the one argument overload is the
 * production call. Keeping the table out of the method body is what makes the rule testable without a game - the test
 * builds a two entry list and a stack and asks for the answer, which is exactly the hit / miss pair
 * {@code PeBioVatModuleTest} pins.</p>
 */
public final class PeBioVatSievert {

    private PeBioVatSievert() {}

    /**
     * The sievert of {@code stack} per {@code table}, or {@code 0} when the stack is empty or harmless. The <b>first</b>
     * matching entry wins, which is the loader's own order - the same answer the radioactive hatch gives for the same
     * stack, because it walks the same list the same way.
     */
    public static int pe$sievertOf(ItemStack stack, List<RadioHatchMaterial> table) {
        if (stack == null || stack.stackSize <= 0 || stack.getItem() == null || table == null) return 0;
        for (RadioHatchMaterial material : table) {
            if (material == null) continue;
            if (RadioHatchMaterialLoader.getRadioHatchMaterialFromInput(material, stack) != null) {
                return material.recipeSievert;
            }
        }
        return 0;
    }

    /**
     * The same question against Bartworks' live table - the one the radioactive hatch itself reads. {@code 0} also covers
     * "Bartworks is not installed": the table is then simply never filled, and row 61 supplies nothing, which is what the
     * line's other soft seams answer for a missing mod.
     */
    public static int pe$sievertOf(ItemStack stack) {
        return pe$sievertOf(stack, RadioHatchMaterialLoader.getRadioHatchMaterialList());
    }
}
