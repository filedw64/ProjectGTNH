package moze_intel.projecte.integration.ae2;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * The two NEI lookups the terminal's own grids need: "show recipes for this" and "show usages for this", for an item and
 * for a fluid.
 *
 * <p>Deliberately a class of its own rather than methods on {@link NeiTerminalBridge}: that bridge names GregTech types in
 * its declarations (it implements the GT NEI transfer overlay), so in a pack with NEI but without GT it cannot even be
 * initialised - and the lookups would die with it. Nothing here has a GregTech type in a signature; the one GT call sits
 * inside a {@code try} behind a mod-loaded check, so a missing GT costs the fluid path nothing but its preferred route.</p>
 *
 * <p>Everything is wrapped: the NEI classes are resolved when these methods first run, and a lookup that cannot be served
 * doing nothing is the right failure - the player keeps their screen.</p>
 */
@SideOnly(Side.CLIENT)
final class NeiLookup {

    /** Overlay identifier both recipe views expect for a plain item (see {@link #showRecipe}). */
    private static final String RECIPE_HANDLER = "item";

    private NeiLookup() {}

    /**
     * NEI's recipe lookup for one stack - the same two calls NEI's own R and U keys make
     * ({@code codechicken.nei.api.ShortcutInputHandler} calls {@code GuiCraftingRecipe.openRecipeGui("item", copy)} for R
     * and the usage pair for U), on a copy so the view can never alias the terminal's snapshot.
     *
     * <p>The grids are self-drawn and have no container slot for NEI to hover, so NEI's key handler can never see the
     * cell under the cursor; the terminal has to forward the key itself.</p>
     */
    static void showRecipe(ItemStack stack, boolean usage) {
        if (stack == null) return;
        try {
            if (usage) codechicken.nei.recipe.GuiUsageRecipe.openRecipeGui(RECIPE_HANDLER, stack.copy());
            else codechicken.nei.recipe.GuiCraftingRecipe.openRecipeGui(RECIPE_HANDLER, stack.copy());
        } catch (Throwable ignored) {
            // No NEI, or a handler that threw: a key that does nothing is the right failure for a lookup.
        }
    }

    /**
     * The same lookup for a fluid. NEI has no fluid entry point of its own ({@code GuiCraftingRecipe} takes items), and
     * GregTech's handler is the one that bridges the gap: it accepts either a filled container or its own fluid display
     * item and resolves both back to the fluid before matching recipes
     * ({@code GTNEIDefaultHandler.addFluidStacks} calls {@code GTUtility.getFluidFromDisplayStack}). So the fluid lookup
     * is a fluid display item handed to the ordinary item path - no GT-specific NEI class is involved.
     */
    static void showFluid(FluidStack fluid, boolean usage) {
        ItemStack lookup = fluidLookup(fluid);
        if (lookup != null) showRecipe(lookup, usage);
    }

    /** The item NEI can resolve back to {@code fluid}: GT's display item first, a registered container as fallback. */
    private static ItemStack fluidLookup(FluidStack fluid) {
        if (fluid == null || fluid.getFluid() == null) return null;
        if (Loader.isModLoaded("gregtech")) {
            try {
                ItemStack display = gregtech.api.util.GTUtility.getFluidDisplayStack(fluid, false);
                if (display != null) return display;
            } catch (Throwable ignored) {
                // A GT build without that helper falls through to the container form below.
            }
        }
        try {
            FluidStack one = fluid.copy();
            one.amount = 1000;
            return net.minecraftforge.fluids.FluidContainerRegistry
                    .fillFluidContainer(one, new ItemStack(net.minecraft.init.Items.bucket));
        } catch (Throwable ignored) {
            return null;
        }
    }
}
