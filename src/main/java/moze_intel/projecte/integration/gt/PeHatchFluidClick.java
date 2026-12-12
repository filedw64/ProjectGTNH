package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidContainerItem;

/** A server-side plan for one tank and the player's main inventory. All simulations use detached stacks. */
final class PeHatchFluidClick {

    final ItemStack cursor;
    final FluidStack tank;
    private final ItemStack[] slots;

    private PeHatchFluidClick(ItemStack cursor, FluidStack tank, ItemStack[] slots) {
        this.cursor = cursor;
        this.tank = tank;
        this.slots = slots;
    }

    void applyInventory(ItemStack[] inventory) {
        System.arraycopy(slots, 0, inventory, 0, slots.length);
    }

    static PeHatchFluidClick plan(ItemStack held, FluidStack tank, long capacity, boolean batch, ItemStack[] inventory,
        int slotLimit) {
        if (held == null || held.stackSize <= 0) return null;
        ItemStack one = sized(held, 1);
        FluidStack contents = contents(one);
        boolean deposit = contents != null && contents.amount > 0;
        if (deposit && tank != null && !contents.isFluidEqual(tank)) return null;
        FluidStack fluid = deposit ? contents : tank;
        if (fluid == null || fluid.getFluid() == null) return null;
        long before = tank == null ? 0L : tank.amount;
        long available = deposit ? Math.min(capacity, Integer.MAX_VALUE) - before : before;
        if (available <= 0) return null;
        Unit unit = convert(one, fluid, (int) available, deposit);
        if (unit == null) return null;
        int requested = batch ? held.stackSize : 1;
        int count = (int) Math.min(requested, available / unit.amount);
        int residual = (int) (available - (long) count * unit.amount);
        Unit tail = null;
        if (residual > 0 && count < requested && one.getItem() instanceof IFluidContainerItem) {
            tail = convert(one, fluid, residual, deposit);
        }

        Placement placement = place(held, inventory, slotLimit, count, unit.product, tail == null ? null : tail.product);
        if (placement == null) return null;
        long moved = (long) placement.count * unit.amount + (placement.usedTail ? tail.amount : 0);
        return new PeHatchFluidClick(placement.cursor, remaining(fluid, before, moved, deposit), placement.slots);
    }

    static final class Placement {
        final ItemStack cursor;
        final ItemStack[] slots;
        final int count;
        final boolean usedTail;

        Placement(ItemStack cursor, ItemStack[] slots, int count, boolean usedTail) {
            this.cursor = cursor;
            this.slots = slots;
            this.count = count;
            this.usedTail = usedTail;
        }
    }

    static Placement place(ItemStack held, ItemStack[] inventory, int slotLimit, int count, ItemStack product,
        ItemStack tail) {
        ItemStack[] slots = inventory.clone();
        if (tail != null) {
            // The fractional last container can have different NBT. Reserve its own destination first.
            boolean lastOnCursor = count + 1 == held.stackSize;
            if ((lastOnCursor || insert(slots, tail, 1, slotLimit) == 1)
                && insert(slots, product, count, slotLimit) == count) {
                ItemStack cursor = lastOnCursor ? tail : sized(held, held.stackSize - count - 1);
                return new Placement(cursor, slots, count, true);
            }
            slots = inventory.clone();
        }
        // If all input fits, keep a legal product stack in hand. Otherwise the unprocessed input stays there.
        int cursorCount = count == held.stackSize ? Math.min(count, limit(product)) : 0;
        int stored = insert(slots, product, count - cursorCount, slotLimit);
        if (stored + cursorCount < count) cursorCount = 0;
        int processed = stored + cursorCount;
        if (processed == 0) return null;
        ItemStack cursor = cursorCount > 0 ? sized(product, cursorCount) : sized(held, held.stackSize - processed);
        return new Placement(cursor, slots, processed, false);
    }

    private static FluidStack remaining(FluidStack type, long before, long moved, boolean deposit) {
        int amount = (int) (deposit ? before + moved : before - moved);
        return amount == 0 ? null : new FluidStack(type, amount);
    }

    private static int limit(ItemStack stack) {
        return stack.isStackable() ? stack.getMaxStackSize() : 1;
    }

    private static int insert(ItemStack[] slots, ItemStack product, int count, int inventoryLimit) {
        int limit = Math.min(limit(product), inventoryLimit);
        int left = count;
        for (int pass = 0; pass < 2 && left > 0; pass++) {
            for (int i = 0; i < slots.length && left > 0; i++) {
                ItemStack old = slots[i];
                if (pass == 0) {
                    if (old == null || !old.isStackable() || !old.isItemEqual(product)
                        || !ItemStack.areItemStackTagsEqual(old, product)) continue;
                } else if (old != null) continue;
                int existing = old == null ? 0 : old.stackSize;
                int add = Math.min(left, limit - existing);
                if (add <= 0) continue;
                slots[i] = sized(product, existing + add);
                left -= add;
            }
        }
        return count - left;
    }

    private static ItemStack sized(ItemStack stack, int size) {
        ItemStack copy = stack.copy();
        copy.stackSize = size;
        return copy;
    }

    private static FluidStack contents(ItemStack one) {
        return one.getItem() instanceof IFluidContainerItem item ? item.getFluid(one)
            : FluidContainerRegistry.getFluidForFilledItem(one);
    }

    private static Unit convert(ItemStack one, FluidStack fluid, int available, boolean deposit) {
        ItemStack product = one.copy();
        int moved;
        if (one.getItem() instanceof IFluidContainerItem item) {
            if (deposit) {
                FluidStack simulated = item.drain(one.copy(), available, false);
                if (!fluid.isFluidEqual(simulated) || simulated.amount <= 0 || simulated.amount > available
                    || simulated.amount > fluid.amount) return null;
                FluidStack drained = item.drain(product, simulated.amount, true);
                if (!simulated.isFluidStackIdentical(drained)) return null;
                moved = drained.amount;
            } else {
                moved = item.fill(one.copy(), new FluidStack(fluid, available), false);
                if (moved <= 0 || moved > available || item.fill(product, new FluidStack(fluid, moved), true) != moved)
                    return null;
            }
        } else if (deposit) {
            moved = fluid.amount;
            if (moved > available) return null;
            product = FluidContainerRegistry.drainFluidContainer(product);
        } else {
            product = FluidContainerRegistry.fillFluidContainer(new FluidStack(fluid, available), product);
            if (product == null) return null;
            FluidStack filled = contents(product);
            if (!fluid.isFluidEqual(filled)) return null;
            moved = filled.amount;
        }
        if (product == null || product.stackSize != 1 || moved <= 0 || moved > available) return null;
        return new Unit(product, moved);
    }

    private static final class Unit {
        final ItemStack product;
        final int amount;

        Unit(ItemStack product, int amount) {
            this.product = product;
            this.amount = amount;
        }
    }
}
