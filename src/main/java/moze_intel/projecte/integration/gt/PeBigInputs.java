package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import appeng.util.Platform;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTOreDictUnificator;

/** Authoritative finite source snapshot. Network sources implement reservation and compensating rollback. */
public final class PeBigInputs {
    public interface Source extends PeInputReservation.Resource {
        BigInteger amount();
        ItemStack item();
        FluidStack fluid();
        boolean reserve(BigInteger amount);
        void rollback();
        void commit();
    }
    private final List<Source> sources = new ArrayList<>();
    private final PeBigAllocation allocation;

    public PeBigInputs(GTRecipe recipe, ItemStack[] items, FluidStack[] fluids,
        MTEHatchStockingInputPort network, MTEHatchPatternInputPort.PatternSlot pattern) {
        IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        if (items != null) for (ItemStack item : items) if (item != null && seen.put(item, true) == null) {
            Source source = network == null ? null : network.pe$bigSource(item);
            if (source == null) source = pattern != null && !pattern.pe$ownsConsumedView(item)
                ? catalystView(item) : physical(item, null);
            sources.add(source);
        }
        if (fluids != null) for (FluidStack fluid : fluids) if (fluid != null && seen.put(fluid, true) == null) {
            Source source = network == null ? null : network.pe$bigSource(fluid);
            if (source == null) source = physical(null, fluid);
            sources.add(source);
        }
        List<BigInteger> costs = new ArrayList<>(); List<boolean[]> matching = new ArrayList<>();
        for (GTRecipe.RecipeItemInput ingredient : ((moze_intel.projecte.mixins.ae2.PeGtRecipeInputsAccess) recipe).pe$combinedInputs()) {
            boolean[] row = new boolean[sources.size()]; boolean present = false;
            for (int j = 0; j < row.length; j++) {
                ItemStack type = sources.get(j).item();
                if (type != null && ingredient.matchesRecipe(GTOreDictUnificator.getAssociation(type), type)) {
                    row[j] = true; present = true;
                }
            }
            if (ingredient.inputAmount == 0) {
                if (!present) throw new IllegalArgumentException("Missing catalyst");
            } else { costs.add(BigInteger.valueOf(ingredient.inputAmount)); matching.add(row); }
        }
        if (recipe.mFluidInputs != null) for (FluidStack ingredient : recipe.mFluidInputs) {
            if (ingredient == null || ingredient.amount <= 0) continue;
            boolean[] row = new boolean[sources.size()];
            for (int j = 0; j < row.length; j++) {
                FluidStack type = sources.get(j).fluid(); row[j] = type != null && ingredient.isFluidEqual(type);
            }
            costs.add(BigInteger.valueOf(ingredient.amount)); matching.add(row);
        }
        BigInteger[] stock = new BigInteger[sources.size()];
        for (int j = 0; j < stock.length; j++) stock[j] = sources.get(j).amount();
        final int[] group = new int[stock.length];
        groups(sources, group);
        allocation = new PeBigAllocation(stock, costs.toArray(new BigInteger[0]),
            matching.toArray(new boolean[0][]), group);
    }

    /**
     * Fills {@code group} with one code per source: sources sharing a code hold the same item (or the same fluid) with the
     * same tag, so paying an ingredient from any of them spends the same thing. The allocation folds such a run into one
     * node and splits the debit back over the real stacks (see {@link PeBigAllocation}); without this the pattern of a
     * 5 TB batch - thousands of stacks of one item, because one {@code ItemStack} cannot hold more than
     * {@code Integer.MAX_VALUE} - costs one graph node per stack.
     *
     * <p>The bucketing below is the only part of that fold the allocation cannot check for itself, so it is deliberately
     * coarse: {@code (kind, type identity, meta)} selects the bucket and the precise test decides, which means the map
     * holds one entry per distinct type, not one per stack. A type that the bucketing separates is simply never folded -
     * folding less is always safe, and the allocation additionally requires the two match columns to agree.</p>
     */
    private static void groups(List<Source> sources, int[] group) {
        Map<Long, List<Integer>> buckets = new HashMap<>();
        for (int j = 0; j < group.length; j++) {
            Source source = sources.get(j);
            Long key = Long.valueOf(typeKey(source));
            List<Integer> candidates = buckets.get(key);
            if (candidates == null) { candidates = new ArrayList<>(2); buckets.put(key, candidates); }
            int code = -1;
            for (int candidate : candidates) if (sameType(sources.get(candidate), source)) {
                code = group[candidate]; break;
            }
            // A new run is coded by its first member, so a code is the index of exactly one source and codes never collide.
            if (code < 0) { code = j; candidates.add(j); }
            group[j] = code;
        }
    }

    /** Bucket key: the channel, the type's identity and an item's meta - never the tag, which {@link #sameType} compares. */
    private static long typeKey(Source source) {
        ItemStack item = source.item();
        if (item != null) {
            return (1L << 60) | ((long) System.identityHashCode(item.getItem()) << 20) | (item.getItemDamage() & 0xFFFFFL);
        }
        FluidStack fluid = source.fluid();
        return (2L << 60) | ((long) System.identityHashCode(fluid == null ? null : fluid.getFluid()) << 20);
    }

    /** The precise "same item with the same tag" test of the two channels; {@code isFluidEqual} is what the matrix uses. */
    private static boolean sameType(Source a, Source b) {
        if (a.item() != null) return b.item() != null && Platform.isSameItemPrecise(a.item(), b.item());
        return a.fluid() != null && b.fluid() != null && a.fluid().isFluidEqual(b.fluid());
    }

    public PeBigAllocation allocation() { return allocation; }
    public boolean reserve(BigInteger parallels) {
        BigInteger[] debit = allocation.allocate(parallels);
        return debit != null && new PeInputReservation(sources).reserve(debit);
    }
    public void rollback() { new PeInputReservation(sources).rollback(); }
    public void commit() { new PeInputReservation(sources).commit(); }

    private static Source catalystView(final ItemStack item) {
        return new Source() {
            public BigInteger amount() { return BigInteger.ZERO; }
            public ItemStack item() { return item; }
            public FluidStack fluid() { return null; }
            public boolean reserve(BigInteger amount) { return amount.signum() == 0; }
            public void rollback() {}
            public void commit() {}
        };
    }

    private static Source physical(final ItemStack item, final FluidStack fluid) {
        final int saved = Math.max(0, item == null ? fluid.amount : item.stackSize);
        return new Source() {
            private int held;
            public BigInteger amount() { return BigInteger.valueOf(saved); }
            public ItemStack item() { return item; }
            public FluidStack fluid() { return fluid; }
            public boolean reserve(BigInteger count) {
                int actual = item == null ? fluid.amount : item.stackSize;
                if (held != 0 || actual != saved || count.signum() < 0 || count.compareTo(amount()) > 0) return false;
                held = count.intValueExact();
                if (item == null) fluid.amount -= held; else item.stackSize -= held;
                return true;
            }
            public void rollback() {
                if (item == null) fluid.amount += held; else item.stackSize += held;
                held = 0;
            }
            public void commit() { held = 0; }
        };
    }
}
