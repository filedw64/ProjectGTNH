package moze_intel.projecte.integration.NEI;

import java.util.List;

import net.minecraft.item.ItemStack;

/**
 * A NEI page that shows only part of its output list at a time and says so.
 *
 * <p>NEI's transfer API only reports what is on screen: {@code IRecipeHandler.getOtherStacks(recipe)} is the page's
 * current slice, so a page that cycles through several pages - the 粉碎星辰 page shows twelve products and turns the rest
 * over on a clock ({@code NEIStarCrushingHandler}) - hands a transfer one page and silently keeps the others. A handler
 * implementing this interface publishes its complete output list, and the terminal's overlay transfer
 * ({@code NeiTerminalBridge.outputs}) takes that instead of the visible slice, while the display keeps cycling.</p>
 *
 * <p>The name carries the {@code pe$} prefix of this mod's own internal contracts so it cannot collide with an NEI type,
 * and the method returns plain stacks (no positions) because a transfer has no use for coordinates.</p>
 */
public interface IPeFullOutputs {

    /** Every product of one recipe row, in the row's own order; empty when the index names no row. */
    List<ItemStack> pe$allOutputs(int recipeIndex);
}
