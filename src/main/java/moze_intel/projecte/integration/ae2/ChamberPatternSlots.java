package moze_intel.projecte.integration.ae2;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

/** Uses the loaded AE node's machine class name so an AE-only install never resolves a GT class. */
final class ChamberPatternSlots {
    private ChamberPatternSlots() {}

    static boolean supports(String machineClass) {
        return "moze_intel.projecte.integration.gt.MTEHatchRedMatterUltimate".equals(machineClass)
                || "moze_intel.projecte.integration.gt.MTEHatchPanGalactic".equals(machineClass);
    }

    interface Replace {
        boolean replace(int slot, ItemStack expected, ItemStack replacement);
    }

    static boolean click(IInventory patterns, int slot, String gesture, InventoryPlayer playerInventory, Replace edit) {
        if (slot < 0 || slot >= patterns.getSizeInventory()) return false;
        ItemStack held = playerInventory.getItemStack();
        ItemStack existing = patterns.getStackInSlot(slot);
        if (held == null) {
            if (existing == null || "one".equals(gesture)) return false;
            boolean toInventory = "take".equals(gesture);
            if (toInventory && !fits(playerInventory, existing)) return false;
            ItemStack taken = existing.copy();
            if (!edit.replace(slot, existing, null)) return false;
            if (!toInventory) playerInventory.setItemStack(taken);
            else {
                playerInventory.addItemStackToInventory(taken);
                if (taken.stackSize > 0) playerInventory.setItemStack(taken);
            }
            return true;
        }
        if ("take".equals(gesture) || (existing != null && (held.stackSize != 1 || "one".equals(gesture)))) return false;
        if (held.stackSize <= 0) return false;
        ItemStack offered = held.copy();
        offered.stackSize = 1;
        if (!patterns.isItemValidForSlot(slot, offered) || !edit.replace(slot, existing, offered)) return false;
        if (--held.stackSize == 0) playerInventory.setItemStack(existing);
        return true;
    }

    private static boolean fits(InventoryPlayer inventory, ItemStack stack) {
        int left = stack.stackSize;
        int limit = Math.min(stack.getMaxStackSize(), inventory.getInventoryStackLimit());
        for (ItemStack entry : inventory.mainInventory) {
            if (entry == null) left -= limit;
            else if (entry.isStackable() && entry.isItemEqual(stack) && ItemStack.areItemStackTagsEqual(entry, stack))
                left -= Math.max(0, limit - entry.stackSize);
            if (left <= 0) return true;
        }
        return false;
    }
}
