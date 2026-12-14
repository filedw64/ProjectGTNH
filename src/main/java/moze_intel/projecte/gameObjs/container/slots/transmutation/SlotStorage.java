package moze_intel.projecte.gameObjs.container.slots.transmutation;

import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

/**
 * 奥术转化桌的存储区：只出不进。内容由服务端的配方转移填进来（Phase 2），
 * 任何「玩家主动放进去」的路径（放入、拖拽、Q 键丢弃）都必须在容器层被挡住，否则会变成免费仓库。
 */
public class SlotStorage extends Slot {
	public SlotStorage(IInventory inv, int index, int x, int y) {
		super(inv, index, x, y);
	}

	@Override
	public boolean isItemValid(ItemStack stack) {
		return false;
	}

	/**
	 * 不按 64 截断：本包有 InfiniStack，组上限由物品自己决定，容器层只做上限放开。
	 */
	@Override
	public int getSlotStackLimit() {
		return Integer.MAX_VALUE;
	}
}
