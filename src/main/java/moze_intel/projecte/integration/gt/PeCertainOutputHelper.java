package moze_intel.projecte.integration.gt;

import java.util.ArrayList;

import net.minecraft.item.ItemStack;

import gregtech.api.util.ParallelHelper;

/** Per-machine output policy; never mutates the shared recipe or its probability table. */
public final class PeCertainOutputHelper extends PeBigParallelHelper {

    public PeCertainOutputHelper(MTEHatchProjectEBase host, int ceiling) {
        super(host, ceiling);
    }

    @Override
    protected void pe$installOutputPolicy() {
        setCustomItemOutputCalculation(parallels -> {
            final ArrayList<ItemStack> result = new ArrayList<>();
            final int count = recipe.mOutputs == null ? 0 : Math.min(recipe.mOutputs.length,
                machine == null ? Integer.MAX_VALUE : machine.getItemOutputLimit());
            for (int i = 0; i < count; i++) {
                final ItemStack output = recipe.getOutput(i);
                if (output != null && output.stackSize > 0) {
                    ParallelHelper.addItemsLong(result, output.copy(), (long) output.stackSize * parallels);
                }
            }
            return result.toArray(new ItemStack[0]);
        });
    }
}
