package moze_intel.projecte.integration.ae2;

import appeng.api.config.Actionable;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEFluidStack;
import appeng.util.item.AEFluidStack;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidContainerItem;

/** Container conversion on copies only; network operations always settle before inventory replacement. */
final class TerminalFluidTransfer {
    private TerminalFluidTransfer() {}

    static FluidStack contents(ItemStack stack) {
        if (stack == null) return null;
        ItemStack one = stack.copy();
        one.stackSize = 1;
        return one.getItem() instanceof IFluidContainerItem
                ? ((IFluidContainerItem) one.getItem()).getFluid(one)
                : FluidContainerRegistry.getFluidForFilledItem(one);
    }

    static void transfer(EntityPlayer player, int slot, IMEMonitor<IAEFluidStack> monitor,
            IAEFluidStack selected, boolean batch, boolean inject, boolean extract, BaseActionSource source) {
        ItemStack held = slot < 0 ? player.inventory.getItemStack() : player.inventory.getStackInSlot(slot);
        if (held == null || held.stackSize <= 0 || monitor == null) return;
        FluidStack contained = contents(held);
        boolean depositing = contained != null && contained.amount > 0;
        if (depositing ? !inject : !extract || selected == null) return;
        if (batch && held.stackSize > 1) {
            transferBatch(player, slot, held, monitor, selected, depositing, source);
            player.inventory.markDirty();
            return;
        }
        ItemStack one = held.copy();
        one.stackSize = 1;
        ItemStack result = depositing ? drain(one, monitor, source) : fill(one, selected, monitor, source);
        if (result != null) replaceContainers(player, slot, held, 1, result);
        player.inventory.markDirty();
    }

    /** Settle identical full containers in one long-sized ME operation, then at most one partial container. */
    private static void transferBatch(EntityPlayer player, int slot, ItemStack held,
            IMEMonitor<IAEFluidStack> monitor, IAEFluidStack selected, boolean depositing, BaseActionSource source) {
        ItemStack converted = held.copy();
        converted.stackSize = 1;
        boolean variable = converted.getItem() instanceof IFluidContainerItem;
        FluidStack fluid;
        int perContainer;
        if (depositing) {
            fluid = contents(converted);
            if (variable) {
                FluidStack drained = ((IFluidContainerItem) converted.getItem()).drain(converted, Integer.MAX_VALUE, true);
                if (drained == null || drained.amount <= 0) return;
                fluid = drained;
            } else converted = FluidContainerRegistry.drainFluidContainer(converted);
            if (fluid == null || converted == null) return;
            perContainer = fluid.amount;
        } else {
            if (selected == null) return;
            fluid = selected.getFluidStack().copy();
            fluid.amount = Integer.MAX_VALUE;
            if (variable) {
                perContainer = ((IFluidContainerItem) converted.getItem()).fill(converted, fluid, true);
            } else {
                converted = FluidContainerRegistry.fillFluidContainer(fluid, converted);
                FluidStack filled = contents(converted);
                if (filled == null) return;
                perContainer = filled.amount;
            }
        }
        if (perContainer <= 0) return;
        IAEFluidStack request = AEFluidStack.create(fluid);
        long wanted = (long) perContainer * held.stackSize;
        request.setStackSize(wanted);
        IAEFluidStack simulated = depositing ? monitor.injectItems(request.copy(), Actionable.SIMULATE, source)
                : monitor.extractItems(request.copy(), Actionable.SIMULATE, source);
        long available = depositing ? wanted - (simulated == null ? 0 : simulated.getStackSize())
                : simulated == null ? 0 : simulated.getStackSize();
        long inventoryRoom = resultRoom(player, slot, converted);
        int sourceLimit = converted.getMaxStackSize();
        if (slot >= 0) sourceLimit = Math.min(sourceLimit, player.inventory.getInventoryStackLimit());
        int count = convertibleCount(held.stackSize, available, perContainer, inventoryRoom, sourceLimit);
        if (count > 0) {
            long total = (long) count * perContainer;
            request.setStackSize(total);
            IAEFluidStack answer = depositing ? monitor.injectItems(request.copy(), Actionable.MODULATE, source)
                    : monitor.extractItems(request.copy(), Actionable.MODULATE, source);
            long moved = depositing ? total - (answer == null ? 0 : answer.getStackSize())
                    : answer == null ? 0 : answer.getStackSize();
            count = (int) Math.min(count, Math.max(0, moved) / perContainer);
            long residue = moved - (long) count * perContainer;
            if (residue > 0) {
                request.setStackSize(residue);
                if (depositing) monitor.extractItems(request, Actionable.MODULATE, source);
                else monitor.injectItems(request, Actionable.MODULATE, source);
            }
            if (count > 0) {
                converted.stackSize = count;
                replaceContainers(player, slot, held, count, converted);
            }
        }
        // The remaining container may accept a partial amount. Never iterate over the rest of a billion-item stack.
        ItemStack remaining = slot < 0 ? player.inventory.getItemStack() : player.inventory.getStackInSlot(slot);
        if (variable && count < held.stackSize && remaining != null
                && remaining.isItemEqual(held) && ItemStack.areItemStackTagsEqual(remaining, held)) {
            transfer(player, slot, monitor, selected, false, true, true, source);
        }
    }

    /**
     * How many containers one batch may convert: as many as the stack holds, the network can pay for and the bag can
     * take. Three answers, and each of them is a bound somebody measured:
     *
     * <ul>
     *   <li>{@code sourceCount} - every container of the clicked stack is convertible, so the converted stack can take
     *       the source's place: that is the "the whole stack was converted" gesture, and the result stays on the
     *       cursor (or in the slot it came from) instead of being pushed into the bag.</li>
     *   <li>{@code available / unit} - what the network will actually hand out. Counted in containers, never in
     *       millibuckets, so a network holding 5000 L with 1000 L per container converts five and leaves the sixth
     *       alone even when the stack holds eight.</li>
     *   <li>{@code bagRoom} - what the player can still hold. A conversion whose result has nowhere to go would either
     *       be dropped or overwrite the source, so the count is cut to the room instead. The source slot's own room
     *       ({@code sourceLimit}) only counts when the whole stack converts, because a partial conversion keeps the
     *       remainder there.</li>
     * </ul>
     *
     * <p>Everything is a long on the way in: a stack of a billion containers against a billion millibuckets is
     * {@code 10^9 * 1000}, which does not fit an int, and the conversion count itself stays an int because it can never
     * exceed the stack size it was cut from.</p>
     */
    static int convertibleCount(int sourceCount, long available, int unit, long bagRoom, int sourceLimit) {
        long count = Math.min(sourceCount, Math.max(0, available) / unit);
        if (count == sourceCount && count <= bagRoom + sourceLimit) return sourceCount;
        return (int) Math.min(count, bagRoom);
    }

    /**
     * The two stacks one conversion produces, in this order: what the source keeps (the cursor, or the slot the click
     * came from) and what goes into the player's bag. Nothing is ever dropped here - the bag stack is whatever did not
     * fit on the cursor, the caller has to place it or hand it to the player.
     */
    static ItemStack[] splitConversion(ItemStack original, int count, int limit, ItemStack result) {
        ItemStack kept;
        if (count >= original.stackSize) {
            // The whole stack converted, so the result takes its place up to what one stack of it may hold; a result
            // that stacks to less than the source did spills the rest into the bag.
            kept = result.copy();
            kept.stackSize = Math.min(limit, result.stackSize);
            result.stackSize -= kept.stackSize;
        } else {
            kept = original.copy();
            kept.stackSize = original.stackSize - count;
        }
        return new ItemStack[] {kept, result};
    }

    private static long resultRoom(EntityPlayer player, int sourceSlot, ItemStack sample) {
        long room = 0;
        int limit = Math.min(sample.getMaxStackSize(), player.inventory.getInventoryStackLimit());
        for (int i = 0; i < player.inventory.mainInventory.length; i++) {
            if (i == sourceSlot) continue;
            ItemStack stack = player.inventory.mainInventory[i];
            if (stack == null) room += limit;
            else if (sample.isStackable() && stack.isItemEqual(sample) && ItemStack.areItemStackTagsEqual(stack, sample))
                room += Math.max(0, limit - stack.stackSize);
        }
        return room;
    }

    private static void replaceContainers(EntityPlayer player, int slot, ItemStack original, int count, ItemStack result) {
        int limit = result.getMaxStackSize();
        if (slot >= 0) limit = Math.min(limit, player.inventory.getInventoryStackLimit());
        ItemStack[] split = splitConversion(original, count, limit, result);
        if (slot < 0) player.inventory.setItemStack(split[0]);
        else player.inventory.setInventorySlotContents(slot, split[0]);
        if (split[1].stackSize > 0) {
            player.inventory.addItemStackToInventory(split[1]);
            // Vanilla may return true after inserting only part of a stack, so the remainder is read off the stack
            // itself instead of being trusted to the answer - a dropped container is a container the player still has.
            if (split[1].stackSize > 0) player.dropPlayerItemWithRandomChoice(split[1], false);
        }
    }

    private static ItemStack drain(ItemStack one, IMEMonitor<IAEFluidStack> monitor, BaseActionSource source) {
        FluidStack fluid = contents(one);
        if (fluid == null || fluid.amount <= 0) return null;
        boolean variable = one.getItem() instanceof IFluidContainerItem;
        IAEFluidStack offer = AEFluidStack.create(fluid);
        IAEFluidStack refused = monitor.injectItems(offer.copy(), Actionable.SIMULATE, source);
        long capacity = fluid.amount - (refused == null ? 0 : refused.getStackSize());
        if (capacity <= 0 || !variable && capacity < fluid.amount) return null;
        int amount = (int) Math.min(fluid.amount, capacity);
        ItemStack result;
        if (variable) {
            FluidStack drained = ((IFluidContainerItem) one.getItem()).drain(one, amount, true);
            if (drained == null || drained.amount <= 0) return null;
            amount = drained.amount;
            result = one;
        } else {
            result = FluidContainerRegistry.drainFluidContainer(one);
            if (result == null) return null;
        }
        offer.setStackSize(amount);
        refused = monitor.injectItems(offer, Actionable.MODULATE, source);
        int left = refused == null ? 0 : (int) Math.min(amount, refused.getStackSize());
        if (left > 0 && variable) {
            ((IFluidContainerItem) result.getItem()).fill(result, new FluidStack(fluid, left), true);
        } else if (left > 0) {
            // A fixed container cannot represent partial acceptance. Return accepted fluid before leaving it intact.
            offer.setStackSize(amount - left);
            if (amount > left) monitor.extractItems(offer, Actionable.MODULATE, source);
            return null;
        }
        return left == amount ? null : result;
    }

    private static ItemStack fill(ItemStack one, IAEFluidStack selected,
            IMEMonitor<IAEFluidStack> monitor, BaseActionSource source) {
        FluidStack fluid = selected.getFluidStack().copy();
        fluid.amount = Integer.MAX_VALUE;
        boolean variable = one.getItem() instanceof IFluidContainerItem;
        ItemStack result = one;
        int capacity;
        if (variable) {
            capacity = ((IFluidContainerItem) one.getItem()).fill(one, fluid, false);
        } else {
            result = FluidContainerRegistry.fillFluidContainer(fluid, one);
            FluidStack filled = contents(result);
            if (filled == null) return null;
            capacity = filled.amount;
        }
        if (capacity <= 0) return null;
        IAEFluidStack request = selected.copy();
        request.setStackSize(capacity);
        IAEFluidStack simulated = monitor.extractItems(request, Actionable.SIMULATE, source);
        int available = simulated == null ? 0 : (int) Math.min(capacity, simulated.getStackSize());
        if (available <= 0 || !variable && available < capacity) return null;
        request.setStackSize(available);
        IAEFluidStack taken = monitor.extractItems(request, Actionable.MODULATE, source);
        if (taken == null || taken.getStackSize() <= 0) return null;
        int amount = (int) Math.min(available, taken.getStackSize());
        if (variable) {
            fluid.amount = amount;
            int filled = ((IFluidContainerItem) one.getItem()).fill(one, fluid, true);
            if (filled < amount) {
                taken.setStackSize(amount - filled);
                monitor.injectItems(taken, Actionable.MODULATE, source);
            }
            return filled > 0 ? one : null;
        }
        if (amount != capacity) {
            monitor.injectItems(taken, Actionable.MODULATE, source);
            return null;
        }
        return result;
    }
}
