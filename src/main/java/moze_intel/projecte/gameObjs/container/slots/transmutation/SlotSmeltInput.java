package moze_intel.projecte.gameObjs.container.slots.transmutation;

import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

/**
 * 奥术转化桌的熔炼槽：接受任何物品，包括没有 EMC 的矿石与产物本身——
 * 检索是按「熔炉能烧出什么」判定的，先卡 EMC 会把真正要检索的东西挡在门外。
 */
public class SlotSmeltInput extends Slot {
	public SlotSmeltInput(IInventory inv, int index, int x, int y) {
		super(inv, index, x, y);
	}

	@Override
	public boolean isItemValid(ItemStack stack) {
		return true;
	}

	/**
	 * 不按 64 截断：本包有 InfiniStack，组上限由物品自己决定，容器层只做上限放开。
	 */
	@Override
	public int getSlotStackLimit() {
		return Integer.MAX_VALUE;
	}
}
