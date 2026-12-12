package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import gregtech.api.util.GTRecipe;

@Mixin(value = GTRecipe.class, remap = false)
public interface PeGtRecipeInputsAccess {
    @Invoker("getCachedCombinedItemInputs") GTRecipe.RecipeItemInput[] pe$combinedInputs();
}
