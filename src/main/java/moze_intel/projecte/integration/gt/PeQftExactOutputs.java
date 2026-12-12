package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.ParallelHelper;

/** QFT's already-focused chances and fluid conversion are local to this recipe check. */
public final class PeQftExactOutputs {
    private PeQftExactOutputs() {}
    public static ParallelHelper configure(ParallelHelper helper, GTRecipe recipe, int[] chances,
        FluidStack[] converted) {
        final int multiple = PeChanceCollapseMath.lcm(chances);
        long units = 0;
        for (int i = 0; i < recipe.mOutputs.length; i++) {
            if (recipe.mOutputs[i] == null) continue;
            final long quantity = recipe.mOutputs[i].stackSize;
            final long channel = converted[i] == null ? quantity
                : quantity * (long) converted[i].amount;
            units = channel > Long.MAX_VALUE - units ? Long.MAX_VALUE : units + Math.max(0L, channel);
        }
        for (FluidStack fluid : recipe.mFluidOutputs) if (fluid != null && fluid.amount > 0)
            units = fluid.amount > Long.MAX_VALUE - units ? Long.MAX_VALUE : units + fluid.amount;
        final int budget = PeHatchArithmetic.materializationCap(units);
        helper.setRecipeLocked(null, false).enableBatchMode(1);
        helper.setMaxParallelCalculator((selected, max, fluids, items) -> {
            final int limit = Math.min(max, budget);
            final int available = (int) Math.min(limit, selected.maxParallelCalculatedByInputs(limit, fluids, items));
            return PeChanceCollapseMath.alignParallels(available, multiple);
        });
        helper.setCustomItemOutputCalculation(parallels -> {
            ArrayList<ItemStack> outputs = new ArrayList<>();
            for (int i = 0; i < recipe.mOutputs.length; i++) {
                ItemStack item = recipe.getOutput(i);
                if (item == null || converted[i] != null) continue;
                long count = PeChanceCollapseMath.expectedAmount(item.stackSize, parallels, chances[i]);
                ParallelHelper.addItemsLong(outputs, item.copy(), count);
            }
            return outputs.toArray(new ItemStack[0]);
        });
        helper.setCustomFluidOutputCalculation(parallels -> {
            ArrayList<FluidStack> outputs = new ArrayList<>();
            for (int i = 0; i < converted.length; i++) {
                if (converted[i] == null || recipe.mOutputs[i] == null) continue;
                long items = PeChanceCollapseMath.expectedAmount(recipe.mOutputs[i].stackSize, parallels, chances[i]);
                long count = Math.multiplyExact(items, (long) converted[i].amount);
                ParallelHelper.addFluidsLong(outputs, converted[i].copy(), count);
            }
            for (int i = 0; i < recipe.mFluidOutputs.length; i++) {
                FluidStack fluid = recipe.getFluidOutput(i);
                if (fluid == null) continue;
                long count = PeChanceCollapseMath.expectedAmount(fluid.amount, parallels,
                    chances[i + recipe.mOutputs.length]);
                ParallelHelper.addFluidsLong(outputs, fluid.copy(), count);
            }
            return outputs.toArray(new FluidStack[0]);
        });
        return helper;
    }
}
