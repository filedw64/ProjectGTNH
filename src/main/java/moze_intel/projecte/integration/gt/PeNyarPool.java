package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.ToLongFunction;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.fluids.FluidStack;

import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import appeng.util.item.FluidList;
import appeng.util.item.ItemList;
import moze_intel.projecte.integration.ae2.ExactAmounts;

/** Server-thread stock and reflow whitelist for a frequency. AE stacks identify materials; counts live in the maps. */
public final class PeNyarPool {

    private static final String NBT_ITEMS = "items";
    private static final String NBT_FLUIDS = "fluids";
    private static final String NBT_FILTER = "filter";
    private static final String NBT_ITEM = "item";
    private static final String NBT_FLUID = "fluid";
    private static final String NBT_STACK = "stackSize";
    private static final String NBT_EXACT_STACK = "peExactCount";

    private final PeNyarFilter pe$filter = new PeNyarFilter();
    private final Map<IAEItemStack, BigInteger> pe$itemCounts = new LinkedHashMap<>();
    private final Map<IAEFluidStack, BigInteger> pe$fluidCounts = new LinkedHashMap<>();

    PeNyarPool() {}

    public boolean pe$storeItem(ItemStack s, boolean simulate) {
        return s == null || pe$storeItem(s, BigInteger.valueOf(s.stackSize), simulate);
    }

    public boolean pe$storeFluid(FluidStack s, boolean simulate) {
        return s == null || pe$storeFluid(s, BigInteger.valueOf(s.amount), simulate);
    }

    boolean pe$storeItem(ItemStack template, BigInteger count, boolean simulate) {
        if (count.signum() <= 0) return true;
        final IAEItemStack key = pe$itemKey(template);
        if (key == null) return false;
        if (!simulate && pe$merge(pe$itemCounts, key, count)) PeNyarNet.pe$touch();
        return true;
    }

    boolean pe$storeFluid(FluidStack template, BigInteger count, boolean simulate) {
        if (count.signum() <= 0) return true;
        final IAEFluidStack key = pe$fluidKey(template);
        if (key == null) return false;
        if (!simulate && pe$merge(pe$fluidCounts, key, count)) PeNyarNet.pe$touch();
        return true;
    }

    long pe$takeItem(ItemStack marker, long want, boolean simulate) {
        if (want <= 0) return 0L;
        return pe$take(pe$itemCounts, pe$itemKey(marker), want, simulate);
    }

    long pe$takeFluid(FluidStack marker, long want, boolean simulate) {
        if (want <= 0) return 0L;
        return pe$take(pe$fluidCounts, pe$fluidKey(marker), want, simulate);
    }

    private static IAEItemStack pe$itemKey(ItemStack template) {
        if (template == null || template.getItem() == null) return null;
        final ItemStack stack = template.copy();
        stack.stackSize = 1;
        return AEItemStack.create(stack);
    }

    private static IAEFluidStack pe$fluidKey(FluidStack template) {
        if (template == null || template.getFluid() == null) return null;
        final FluidStack stack = template.copy();
        stack.amount = 1;
        return AEFluidStack.create(stack);
    }

    static <S> boolean pe$merge(Map<S, BigInteger> counts, S key, BigInteger count) {
        if (key == null || count.signum() <= 0) return false;
        counts.merge(key, count, BigInteger::add);
        return true;
    }

    static <S> long pe$take(Map<S, BigInteger> counts, S key, long want, boolean simulate) {
        if (key == null || want <= 0) return 0L;
        final BigInteger available = counts.get(key);
        if (available == null) return 0L;
        final BigInteger taken = available.min(BigInteger.valueOf(want));
        if (!simulate) {
            pe$debit(counts, key, available, taken);
            PeNyarNet.pe$touch();
        }
        return taken.longValue();
    }

    private static <S> void pe$debit(Map<S, BigInteger> counts, S key, BigInteger available, BigInteger taken) {
        final BigInteger left = available.subtract(taken);
        if (left.signum() == 0) counts.remove(key);
        else counts.put(key, left);
    }

    /** Detached positive long views for GT declarations. The pool remains authoritative for every withdrawal. */
    public IItemList<IAEItemStack> pe$items() {
        return pe$longView(pe$itemCounts, new ItemList());
    }

    /** Detached positive long view of fluid variants. */
    public IItemList<IAEFluidStack> pe$fluids() {
        return pe$longView(pe$fluidCounts, new FluidList());
    }

    private static <S extends IAEStack<S>> IItemList<S> pe$longView(Map<S, BigInteger> counts, IItemList<S> view) {
        counts.forEach((key, amount) -> view.add(key.copy().setStackSize(ExactAmounts.saturated(amount))));
        return view;
    }

    void pe$forEachItem(BiConsumer<ItemStack, BigInteger> action) {
        pe$itemCounts.forEach((key, amount) -> action.accept(key.getItemStack(), amount));
    }

    void pe$forEachFluid(BiConsumer<FluidStack, BigInteger> action) {
        pe$fluidCounts.forEach((key, amount) -> action.accept(key.getFluidStack().copy(), amount));
    }

    int pe$kinds(boolean fluids) {
        return (fluids ? pe$fluidCounts : pe$itemCounts).size();
    }

    BigInteger pe$total(boolean fluids) {
        BigInteger total = BigInteger.ZERO;
        for (BigInteger amount : (fluids ? pe$fluidCounts : pe$itemCounts).values()) total = total.add(amount);
        return total;
    }

    public PeNyarFilter pe$filter() {
        return pe$filter;
    }

    boolean pe$isEmpty() {
        return pe$itemCounts.isEmpty() && pe$fluidCounts.isEmpty() && pe$filter.pe$isBlank();
    }

    boolean pe$hasReflowRules() {
        for (int i = 0; i < PeNyarFilter.PE_CELLS; i++) {
            if (pe$filter.pe$item(i) != null || pe$filter.pe$fluid(i) != null) return true;
        }
        return false;
    }

    BigInteger pe$reflowItems(IMEInventory<IAEItemStack> inventory, BaseActionSource source) {
        for (int i = 0; i < PeNyarFilter.PE_CELLS; i++) {
            if (pe$filter.pe$item(i) != null) {
                return pe$reflow(pe$itemCounts, key -> pe$filter.pe$keepOfItem(key.getItemStack()), inventory, source);
            }
        }
        return BigInteger.ZERO;
    }

    BigInteger pe$reflowFluids(IMEInventory<IAEFluidStack> inventory, BaseActionSource source) {
        for (int i = 0; i < PeNyarFilter.PE_CELLS; i++) {
            if (pe$filter.pe$fluid(i) != null) {
                return pe$reflow(pe$fluidCounts, key -> pe$filter.pe$keepOfFluid(key.getFluidStack()), inventory, source);
            }
        }
        return BigInteger.ZERO;
    }

    static <S extends IAEStack<S>> BigInteger pe$reflow(Map<S, BigInteger> counts, ToLongFunction<S> keep,
        IMEInventory<S> inventory, BaseActionSource source) {
        BigInteger total = BigInteger.ZERO;
        for (S key : new ArrayList<>(counts.keySet())) {
            final long retain = keep.applyAsLong(key);
            final BigInteger available = counts.get(key);
            if (retain < 0 || available == null) continue;
            // ME inventories can be long-only. Each pass offers one representable batch per material.
            final BigInteger offered = available.subtract(BigInteger.valueOf(retain)).min(ExactAmounts.MAX);
            if (offered.signum() <= 0) continue;

            // Reserve surplus during the ME call, which may synchronously notify listeners that read the pool.
            pe$debit(counts, key, available, offered);
            BigInteger accepted = BigInteger.ZERO;
            try {
                accepted = BigInteger.valueOf(PeNyarOperations.offer(key, offered.longValue(), inventory, source));
            } finally {
                pe$merge(counts, key, offered.subtract(accepted));
                if (accepted.signum() > 0) PeNyarNet.pe$touch();
            }
            total = total.add(accepted);
        }
        return total;
    }

    public void pe$writeNBT(NBTTagCompound tag) {
        final NBTTagList items = new NBTTagList();
        pe$forEachItem((stack, amount) -> pe$writeEntry(items, NBT_ITEM, stack::writeToNBT, amount));
        tag.setTag(NBT_ITEMS, items);

        final NBTTagList fluids = new NBTTagList();
        pe$forEachFluid((stack, amount) -> pe$writeEntry(fluids, NBT_FLUID, stack::writeToNBT, amount));
        tag.setTag(NBT_FLUIDS, fluids);

        final NBTTagCompound filter = new NBTTagCompound();
        pe$filter.pe$writeNBT(filter);
        tag.setTag(NBT_FILTER, filter);
    }

    static void pe$writeEntry(NBTTagList list, String key, Consumer<NBTTagCompound> writer, BigInteger count) {
        final NBTTagCompound cell = new NBTTagCompound();
        final NBTTagCompound material = new NBTTagCompound();
        writer.accept(material);
        cell.setTag(key, material);
        cell.setLong(NBT_STACK, ExactAmounts.saturated(count));
        if (!ExactAmounts.fits(count)) cell.setByteArray(NBT_EXACT_STACK, count.toByteArray());
        list.appendTag(cell);
    }

    static BigInteger pe$readCount(NBTTagCompound cell) {
        final byte[] exact = cell.getByteArray(NBT_EXACT_STACK);
        return exact.length == 0 ? BigInteger.valueOf(cell.getLong(NBT_STACK)) : new BigInteger(exact);
    }

    public void pe$readNBT(NBTTagCompound tag) {
        pe$itemCounts.clear();
        pe$fluidCounts.clear();

        final NBTTagList items = tag.getTagList(NBT_ITEMS, Constants.NBT.TAG_COMPOUND);
        for (int index = 0; index < items.tagCount(); index++) {
            final NBTTagCompound cell = items.getCompoundTagAt(index);
            final ItemStack stack = ItemStack.loadItemStackFromNBT(cell.getCompoundTag(NBT_ITEM));
            if (stack != null && stack.getItem() != null) pe$merge(pe$itemCounts, pe$itemKey(stack), pe$readCount(cell));
        }

        final NBTTagList fluids = tag.getTagList(NBT_FLUIDS, Constants.NBT.TAG_COMPOUND);
        for (int index = 0; index < fluids.tagCount(); index++) {
            final NBTTagCompound cell = fluids.getCompoundTagAt(index);
            final FluidStack stack = FluidStack.loadFluidStackFromNBT(cell.getCompoundTag(NBT_FLUID));
            if (stack != null && stack.getFluid() != null) pe$merge(pe$fluidCounts, pe$fluidKey(stack), pe$readCount(cell));
        }

        pe$filter.pe$readNBT(tag.getCompoundTag(NBT_FILTER));
    }
}
