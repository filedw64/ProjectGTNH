package moze_intel.projecte.gameObjs.container;

import cpw.mods.fml.common.Loader;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.gameObjs.container.inventory.TransmutationInventory;
import moze_intel.projecte.gameObjs.container.slots.transmutation.SlotConsume;
import moze_intel.projecte.gameObjs.container.slots.transmutation.SlotInput;
import moze_intel.projecte.gameObjs.container.slots.transmutation.SlotLock;
import moze_intel.projecte.gameObjs.container.slots.transmutation.SlotOutput;
import moze_intel.projecte.gameObjs.container.slots.transmutation.SlotUnlearn;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.SearchUpdatePKT;
import moze_intel.projecte.utils.EMCHelper;
import moze_intel.projecte.utils.ItemHelper;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

public class TransmutationContainer extends Container
{
	public TransmutationInventory transmutationInventory;

	private final boolean portable;

	public TransmutationContainer(InventoryPlayer invPlayer, TransmutationInventory inventory, boolean portable)
	{
		this.portable = portable;
		transmutationInventory = inventory;
		// 同一句的第二个入口：打开转化桌这一刻再问一次。函数是幂等的（字段只写一次），所以 postInit 已经写过时这里
		// 什么都不做；它的作用只在 postInit 那条路没跑到（其它加载器 / 半途重启）时，让第一次打开就没被别人截断。
		moze_intel.projecte.integration.gt.PeInfiniStackCompat.unclampTransmutationLimit();

		// Transmutation Inventory
		addSlotToContainer(new SlotInput(transmutationInventory, 0, 43, 23));
		addSlotToContainer(new SlotInput(transmutationInventory, 1, 34, 41));
		addSlotToContainer(new SlotInput(transmutationInventory, 2, 52, 41));
		addSlotToContainer(new SlotInput(transmutationInventory, 3, 16, 50));
		addSlotToContainer(new SlotInput(transmutationInventory, 4, 70, 50));
		addSlotToContainer(new SlotInput(transmutationInventory, 5, 34, 59));
		addSlotToContainer(new SlotInput(transmutationInventory, 6, 52, 59));
		addSlotToContainer(new SlotInput(transmutationInventory, 7, 43, 77));
		addSlotToContainer(new SlotLock(transmutationInventory, 8, 158, 50));
		addSlotToContainer(new SlotConsume(transmutationInventory, 9, 107, 97));
		addSlotToContainer(new SlotOutput(transmutationInventory, 10, 123, 30));
		addSlotToContainer(new SlotOutput(transmutationInventory, 11, 140, 13));
		addSlotToContainer(new SlotOutput(transmutationInventory, 12, 158, 9));
		addSlotToContainer(new SlotOutput(transmutationInventory, 13, 176, 13));
		addSlotToContainer(new SlotOutput(transmutationInventory, 14, 193, 30));
		addSlotToContainer(new SlotOutput(transmutationInventory, 15, 199, 50));
		addSlotToContainer(new SlotOutput(transmutationInventory, 16, 193, 70));
		addSlotToContainer(new SlotOutput(transmutationInventory, 17, 176, 87));
		addSlotToContainer(new SlotOutput(transmutationInventory, 18, 158, 91));
		addSlotToContainer(new SlotOutput(transmutationInventory, 19, 140, 87));
		addSlotToContainer(new SlotOutput(transmutationInventory, 20, 123, 70));
		addSlotToContainer(new SlotOutput(transmutationInventory, 21, 116, 50));
		addSlotToContainer(new SlotOutput(transmutationInventory, 22, 158, 31));
		addSlotToContainer(new SlotOutput(transmutationInventory, 23, 139, 50));
		addSlotToContainer(new SlotOutput(transmutationInventory, 24, 177, 50));
		addSlotToContainer(new SlotOutput(transmutationInventory, 25, 158, 69));
		addSlotToContainer(new SlotUnlearn(transmutationInventory, 26, 89, 97));

		//Player Inventory
		for (int i = 0; i < 3; i++)
			for (int j = 0; j < 9; j++)
				addSlotToContainer(new Slot(invPlayer, j + i * 9 + 9, 35 + j * 18, 117 + i * 18));

		//Player Hotbar
		for (int i = 0; i < 9; i++)
			addSlotToContainer(new Slot(invPlayer, i, 35 + i * 18, 175));

		transmutationInventory.openInventory();
	}

	@Override
	public boolean canInteractWith(EntityPlayer var1)
	{
		return true;
	}

	@Override
	public ItemStack transferStackInSlot(EntityPlayer player, int slotIndex) {
		Slot slot = getSlot(slotIndex);

		if (slot == null || !slot.getHasStack())
			return null;

		ItemStack stack = slot.getStack();
		ItemStack newStack = stack.copy();

		if (slotIndex <= 8 || slotIndex == 26) // Input Slots, Lock Slot, and Unlearn Slot
		{
			if (ItemHelper.hasSpaceForSingle(player.inventory.mainInventory, stack)) {
				ItemHelper.pushStackInInv(player.inventory, newStack);
				transmutationInventory.setInventorySlotContents(slotIndex, null);
			}
		}
		else if (slotIndex >= 10 && slotIndex <= 25) // Output Slots
		{
			double unitEmc = EMCHelper.getEmcValue(stack);

			// 一组的上限问物品自己：InfiniStack 把 getMaxStackSize() 抬到 1e9，并在这里的调用点用 @Redirect
			// 夹到它的配置项 transmutationLimit（本机 32768）。写死 64 会少拿 3 个数量级。
			int maxStackSize = stack.getMaxStackSize();
			int count = EMCHelper.getAffordableCount(maxStackSize, transmutationInventory.emc, unitEmc);

			// 容量也要夹：InfiniStack 下 getSpaceFor 的逐格累加会溢出 int（详见 ItemHelper.getSpaceFor）
			count = Math.min(count, ItemHelper.getSpaceFor(player.inventory.mainInventory, stack));

			// 再夹一次单格上限：setInventorySlotContents 会按 getInventoryStackLimit() 截断，
			// 截断发生在 pushStackInInv 内部且不回传，截掉多少就白扣多少 EMC
			int slotLimit = player.inventory.getInventoryStackLimit();
			if (slotLimit > 0)
				count = Math.min(count, slotLimit);

			if (count <= 0) return null; // 一件都拿不出去：EMC、背包、输出槽都不许动

			newStack.stackSize = count;
			ItemStack leftover = ItemHelper.pushStackInInv(player.inventory, newStack);
			// 按真正落进背包的件数扣费：pushStackInInv 放不下的余量会退回（非 null），不能按 count 计费
			int moved = leftover == null ? count : count - Math.max(0, leftover.stackSize);
			if (moved <= 0) return null;

			transmutationInventory.removeEmc(unitEmc * moved);
			transmutationInventory.updateOutputs();
		}
		else if (slotIndex >= 27) // Player Inventory
		{
			double emc = EMCHelper.getEmcValue(stack);

			if (emc == 0 && stack.getItem() != ObjHandler.tome)
				return null;

			transmutationInventory.addEmc(emc * stack.stackSize);
			transmutationInventory.handleKnowledge(stack);
			slot.putStack(null);
		}
		return null;
	}

	@Override
	public void onContainerClosed(EntityPlayer player)
	{
		super.onContainerClosed(player);
		transmutationInventory.closeInventory();

		if (!player.worldObj.isRemote) {
			// 将遗忘槽(26)内可能存在的物品退还给玩家
			ItemStack unlearnStack = transmutationInventory.getStackInSlotOnClosing(26);
			if (unlearnStack != null)
				player.dropPlayerItemWithRandomChoice(unlearnStack, false);
		}
	}

	// 未安装 NEI 时整段判断短路，省掉每次点击的栈回溯
	private static final boolean NEI_PRESENT = Loader.isModLoaded("NotEnoughItems");

	private static boolean isCalledByNEI() {
		if (!NEI_PRESENT)
			return false;

		StackTraceElement[] stack = Thread.currentThread().getStackTrace();
		// 跳过 getStackTrace(), isCalledByNEI(), slotClick()，只看最近 10 帧：NEI 的入口都在上方 3-6 帧内
		final int depth = Math.min(stack.length, 13);
		for (int i = 3; i < depth; i++) {
			String className = stack[i].getClassName(), methodName = stack[i].getMethodName();
			if ((className.equals("codechicken.nei.guihook.GuiContainerManager") && methodName.equals("handleSlotClick"))
				|| className.equals("codechicken.nei.FastTransferManager"))
				return true;
		}
		return false;
	}

	@Override
	public ItemStack slotClick(int slot, int button, int clickType, EntityPlayer player) {
		if (isCalledByNEI())
			return null;

		Slot theSlot = null;
		if (slot >= 0)
			theSlot = getSlot(slot); // 被点击的槽位对象

		if (player.worldObj.isRemote && 10 <= slot && slot <= 25)
			PacketHandler.sendToServer(new SearchUpdatePKT(slot, theSlot.getStack()));

		if (clickType == 4 && theSlot instanceof SlotOutput)
			return null; // 禁止从输出槽位中丢弃物品（又来？）

		if (portable) {
			// 如果这个页面是由便携式转化桌打开的
			if (clickType == 2 && button == player.inventory.currentItem)
				return null; // 禁止物品与快捷栏中的便携式转化桌交换
			if (slot - 54 == player.inventory.currentItem && clickType != 3) // 如果槽位数发生改变，这行代码就要改（可读性极低的写法）
				return null; // 允许鼠标中键复制，禁止任何移动便携式转化桌的行为
		}

		ItemStack result = super.slotClick(slot, button, clickType, player);

		// 如果玩家手动点击交互的是 Input 或 Lock 槽位 (0~8)，主动触发一次知识学习。
		// 这样即使 putStack 层面因为 isSame 拦截了自动学习，手动互换依然能被正确记录。
		if (slot >= 0 && slot <= 8) {
			ItemStack stack = theSlot.getStack();
			if (EMCHelper.doesItemHaveEmc(stack) && stack.getItem() != ObjHandler.tome)
				transmutationInventory.handleKnowledge(stack); // 知识之书不需要在此处学习
		}

		return result;
	}

	@Override
	public boolean canDragIntoSlot(Slot slot)
	{
		/* 不允许通过拖拽的方式将物品分到这些槽位中 */
		return !(slot instanceof SlotConsume) && !(slot instanceof SlotUnlearn) && !(slot instanceof SlotInput) && !(slot instanceof SlotLock) && !(slot instanceof SlotOutput);
	}
}
