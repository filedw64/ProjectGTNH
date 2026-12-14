package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

/** Bounded, write-through view of the pattern slots. Slot numbers match the persistent inventory. */
abstract class PePatternTerminalRows implements IInventory {

    static final int COLUMNS = 9;

    /** Preserve sparse legacy indices and expose one additional row only after the visible capacity is occupied. */
    static int rows(int lastOccupied, int occupiedCount, int capacity) {
        if (capacity <= 0) return 0;
        final int maximumRows = Math.max(1, (capacity + COLUMNS - 1) / COLUMNS);
        final int rowsForLegacyIndex = lastOccupied < 0 ? 1 : (lastOccupied + COLUMNS) / COLUMNS;
        final int rowsForSequentialUse = Math.max(1, (occupiedCount + COLUMNS) / COLUMNS);
        return Math.min(maximumRows, Math.max(rowsForLegacyIndex, rowsForSequentialUse));
    }

    abstract ItemStack read(int index);

    abstract void write(int index, ItemStack stack);

    abstract boolean accepts(ItemStack stack);

    private boolean visible(int index) {
        return index >= 0 && index < getSizeInventory();
    }

    @Override
    public final ItemStack getStackInSlot(int index) {
        return visible(index) ? read(index) : null;
    }

    @Override
    public final boolean isItemValidForSlot(int index, ItemStack stack) {
        return visible(index) && stack != null && accepts(stack);
    }

    final boolean replaceIfUnchanged(int index, ItemStack expected, ItemStack replacement) {
        return ItemStack.areItemStacksEqual(expected, getStackInSlot(index)) && replace(index, replacement);
    }

    private boolean replace(int index, ItemStack stack) {
        if (!visible(index)) return false;
        if (stack == null ? read(index) == null : stack.stackSize != 1 || !accepts(stack)) return false;
        write(index, stack == null ? null : stack.copy());
        return true;
    }

    @Override
    public final void setInventorySlotContents(int index, ItemStack stack) {
        replace(index, stack);
    }

    @Override
    public final ItemStack decrStackSize(int index, int amount) {
        final ItemStack stored = getStackInSlot(index);
        if (stored == null || amount <= 0 || stored.stackSize <= 0) return null;
        if (amount >= stored.stackSize) {
            write(index, null);
            return stored;
        }
        final ItemStack taken = stored.splitStack(amount);
        write(index, stored);
        return taken;
    }

    @Override
    public final ItemStack getStackInSlotOnClosing(int index) {
        return decrStackSize(index, Integer.MAX_VALUE);
    }

    @Override
    public final int getInventoryStackLimit() { return 1; }

    @Override
    public final boolean hasCustomInventoryName() { return true; }

    @Override
    public final boolean isUseableByPlayer(EntityPlayer player) { return getSizeInventory() > 0; }

    @Override
    public final void openInventory() {}

    @Override
    public final void closeInventory() {}
}
