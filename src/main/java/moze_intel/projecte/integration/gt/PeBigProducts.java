package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import gregtech.api.util.GTRecipe;
import gregtech.api.objects.XSTR;

/** Explicit output semantics for standard GT recipes and QFT's converted/focused channels. */
public final class PeBigProducts {
    private static final class Channel {
        ItemStack item; FluidStack fluid; BigInteger quantity; int chance;
    }
    private final List<Channel> channels = new ArrayList<>();
    public PeBigProducts(GTRecipe recipe, int itemLimit, int fluidLimit, double chanceMultiplier) {
        for (int i = 0; i < Math.min(itemLimit, recipe.mOutputs.length); i++) {
            ItemStack stack = recipe.mOutputs[i];
            if (stack != null) add(stack, null, BigInteger.valueOf(stack.stackSize),
                (int) Math.min(10000, recipe.getOutputChance(i) * chanceMultiplier));
        }
        for (int i = 0; i < Math.min(fluidLimit, recipe.mFluidOutputs.length); i++) {
            FluidStack stack = recipe.mFluidOutputs[i];
            if (stack != null) add(null, stack, BigInteger.valueOf(stack.amount),
                10000);
        }
    }
    private PeBigProducts() {}
    private void add(ItemStack item, FluidStack fluid, BigInteger quantity, int chance) {
        if (quantity.signum() <= 0 || chance <= 0) return;
        Channel channel = new Channel(); channel.item = item == null ? null : item.copy();
        channel.fluid = fluid == null ? null : fluid.copy(); channel.quantity = quantity;
        channel.chance = Math.min(chance, 10000); channels.add(channel);
    }
    public static PeBigProducts qft(GTRecipe recipe, int[] chances, FluidStack[] converted) {
        PeBigProducts products = new PeBigProducts();
        for (int i = 0; i < recipe.mOutputs.length; i++) {
            ItemStack stack = recipe.mOutputs[i]; if (stack == null) continue;
            FluidStack fluid = converted[i];
            products.add(fluid == null ? stack : null, fluid,
                BigInteger.valueOf(stack.stackSize).multiply(BigInteger.valueOf(fluid == null ? 1 : fluid.amount)), chances[i]);
        }
        for (int i = 0; i < recipe.mFluidOutputs.length; i++) {
            FluidStack fluid = recipe.mFluidOutputs[i]; if (fluid == null) continue;
            products.add(null, fluid, BigInteger.valueOf(fluid.amount), chances[i + recipe.mOutputs.length]);
        }
        return products;
    }
    public void certain() { for (Channel channel : channels) channel.chance = 10000; }
    public int exactMultiple() {
        int lcm = 1;
        for (Channel channel : channels) {
            int residue = channel.quantity.multiply(BigInteger.valueOf(channel.chance)).mod(BigInteger.valueOf(10000)).intValue();
            int denominator = 10000 / PeChanceCollapseMath.gcd(residue, 10000);
            lcm = PeChanceCollapseMath.lcmOf(lcm, denominator);
        }
        return lcm;
    }
    public boolean hasItems() { for (Channel c : channels) if (c.item != null) return true; return false; }
    public boolean hasFluids() { for (Channel c : channels) if (c.fluid != null) return true; return false; }
    public PeBatchOutputs calculate(BigInteger parallel, boolean exact) {
        PeBatchOutputs result = new PeBatchOutputs();
        for (Channel channel : channels) {
            BigInteger count = PeBigOutputMath.count(parallel, channel.quantity, channel.chance, exact, XSTR.XSTR_INSTANCE);
            if (channel.item != null) result.add(channel.item, count); else result.add(channel.fluid, count);
        }
        return result;
    }
}
