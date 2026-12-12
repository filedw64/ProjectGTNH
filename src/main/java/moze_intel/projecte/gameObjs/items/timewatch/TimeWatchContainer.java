package moze_intel.projecte.gameObjs.items.timewatch;

import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.ObjHandler;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.Constants;

/**
 * 怀表的两个槽位：<b>电池槽</b>（能量之星）与<b>燃料槽</b>（炼金燃料）。
 * <p>
 * <b>为什么不挂在 {@code player.openContainer} 上。</b>面板是「潜行 + 右键空气」在客户端直接
 * {@code displayGuiScreen} 打开的，服务端从来没有开过这个窗口；把容器塞进 openContainer 就要走
 * {@code player.openGui} + C0E 点击包那一整套，等于把「一个物品的 NBT」升级成一条网络通道。
 * 这里反过来：容器只做两件事 ——
 * <ol>
 *   <li><b>当判据</b>：{@link #accepts(int, ItemStack)} 决定一格收不收，{@link Slot#isItemValid}
 *       与 {@link #isItemValidForSlot} 都从它出发，Shift-click 走的是同一套判定；</li>
 *   <li><b>当操作台</b>：服务端收到一次「点了某个槽」的包，就临时 new 一个本类、对玩家背包做一次
 *       整组搬移（{@link #transferStackInSlot} / {@link #putFromInventory}），做完即丢。</li>
 * </ol>
 * 因此它<b>不注册玩家背包槽</b>，也不参与 {@code detectAndSendChanges} 的槽位同步 ——
 * 槽里的东西存在怀表物品的 NBT 上，跟着物品自己的同步走（和蒸汽罐完全同一条路）。
 * <p>
 * <b>为什么整组搬移而不是「鼠标上拖着一组」。</b>拖拽要有一个两端同步的「光标物品」，
 * 而那正是 C0E 包里 {@code clickedItem} 的内容；自己造一个的代价是关窗时那组东西要么复制要么蒸发
 * （1.7.10 里这类事故的经典形态）。整组搬移每次要么全部落地、要么原样留下，不存在第三种结局。
 */
public class TimeWatchContainer extends Container {

	/** 电池槽：只收能量之星，把星里的 EMC 抽进怀表缓存 */
	public static final int SLOT_BATTERY = 0;
	/** 燃料槽：只收 {@link moze_intel.projecte.gameObjs.items.AlchemicalFuel}，烧成 EMC 进缓存 */
	public static final int SLOT_FUEL = 1;
	public static final int SLOT_COUNT = 2;

	/**
	 * 槽位物品在怀表 NBT 里的键，一格一个复合标签（就是 {@code ItemStack.writeToNBT} 的结果）。
	 * 与蒸汽罐（{@code SteamMB}）平级，都在物品自己身上：换手、重登、掉落都不会丢，
	 * 因为跟着走的正是那个 ItemStack。
	 */
	private static final String[] NBT_SLOTS = { "WatchBattery", "WatchFuel" };

	private final SlotInventory inventory;

	public TimeWatchContainer(ItemStack watch) {
		this.inventory = new SlotInventory(watch);

		// 坐标只是占位：面板是纯自绘的，两格由 GUITimeWatch 按自己的版式画（见 drawSlots），
		// Container 的 xDisplayPosition 不参与任何渲染。传 0,0 而不是编一组假坐标，是为了避免
		// 后来者以为这两个数字对得上屏幕。
		this.addSlotToContainer(new StarSlot(inventory, SLOT_BATTERY, 0, 0));
		this.addSlotToContainer(new FuelSlot(inventory, SLOT_FUEL, 0, 0));
	}

	// ---------------------------------------------------------------- 判据

	/**
	 * 一格收不收这个物品 —— <b>全类唯一的判据</b>。
	 * {@link Slot#isItemValid}（原版换位 / shift-click 的入口）与 {@link #isItemValidForSlot}
	 * （{@code IInventory} 侧）都只调它，所以「能放进 GUI」和「能被 shift-click 塞进来」不可能有两种答案。
	 */
	public static boolean accepts(int slot, ItemStack stack) {
		if (stack == null || stack.getItem() == null || stack.stackSize <= 0) return false;

		if (slot == SLOT_BATTERY) return isEnergyStar(stack.getItem());
		if (slot == SLOT_FUEL) return stack.getItem() == ObjHandler.fuels;

		return false;
	}

	/**
	 * 能量之星：本工程一共 <b>24 种</b> = 4 个物品 × 6 档
	 * （{@code kleinStars} 6 档 + {@code magnumStar} / {@code gargantuanStar} / {@code colossalStar} 各 6 档）。
	 * <p>
	 * 三族 ExtensionStar 由 {@link ProjectEConfig#enableExpansionStar} 决定存不存在，关掉时那几个字段是
	 * <b>null</b>，所以每个都先判空再比 —— 直接 {@code item == ObjHandler.colossalStar} 在配置关掉时
	 * 会把「任意物品」和 null 比，永远 false（不崩，但会静默变成「一个都收不了」，更难查）。
	 * 档位不在这里判：同一物品的 6 档都是星，收与不收只看物品本身。
	 */
	/**
	 * 电池槽里那颗星的全局档位（见 {@link TimeWatchTemporal#bindingLimitForTier}）：空槽/非星 = 0。
	 * <p>
	 * 四族都是"一个物品 + damage 0..5"，所以档位 = 族基址 + damage + 1。三族扩展星在
	 * {@code enableExpansionStar} 关掉时是 {@code null}，这里必须判空。
	 */
	public static int batteryTier(ItemStack watch) {
		ItemStack star = readSlot(watch, SLOT_BATTERY);

		if (star == null || star.getItem() == null) return 0;

		int damage = star.getItemDamage();

		if (damage < 0 || damage > 5) return 0;

		Item item = star.getItem();

		if (item == ObjHandler.kleinStars) return 1 + damage;
		if (ObjHandler.magnumStar != null && item == ObjHandler.magnumStar) return 7 + damage;
		if (ObjHandler.gargantuanStar != null && item == ObjHandler.gargantuanStar) return 13 + damage;
		if (ObjHandler.colossalStar != null && item == ObjHandler.colossalStar) return 19 + damage;

		return 0;
	}

	public static boolean isEnergyStar(Item item) {
		if (item == null) return false;
		if (item == ObjHandler.kleinStars) return true;

		return (ObjHandler.magnumStar != null && item == ObjHandler.magnumStar)
			|| (ObjHandler.gargantuanStar != null && item == ObjHandler.gargantuanStar)
			|| (ObjHandler.colossalStar != null && item == ObjHandler.colossalStar);
	}

	/**
	 * 电池槽里是不是<b>六级终焉之星</b>（无限 EMC）。
	 * <p>
	 * 零分配：直接读 NBT 里的 {@code id}/{@code Damage}，不构造 ItemStack。这是付款口那条短路的
	 * 唯一来源，每 tick 只问一次（在 {@code TimeWatch.applyAcceleration} 里），绝不在每次付款里重算。
	 */
	public static boolean batteryIsInfiniteStar(ItemStack watch) {
		// 配置关掉时 colossalStar 是 null，先挡掉：否则下面的比较就是「拿 Item 和 null 比」
		if (!ProjectEConfig.enableExpansionStar || ObjHandler.colossalStar == null) return false;

		NBTTagCompound tag = slotTag(watch, SLOT_BATTERY);

		if (tag == null) return false;

		return Item.getItemById(tag.getShort("id")) == ObjHandler.colossalStar
			&& (tag.getShort("Damage") & 0xFFFF) == 5;
	}

	// ---------------------------------------------------------------- 槽位 NBT（读写都走这里）

	/** 读一格（会构造 ItemStack：只在「真要动那件物品」时调，别在渲染循环里每帧调）。 */
	public static ItemStack readSlot(ItemStack watch, int slot) {
		NBTTagCompound tag = slotTag(watch, slot);

		return tag == null ? null : ItemStack.loadItemStackFromNBT(tag);
	}

	/** 写一格；{@code stack} 为 null / 空堆时删键，NBT 里不留空壳。 */
	public static void writeSlot(ItemStack watch, int slot, ItemStack stack) {
		if (watch == null || slot < 0 || slot >= SLOT_COUNT) return;

		if (!watch.hasTagCompound()) watch.setTagCompound(new NBTTagCompound());

		if (stack == null || stack.getItem() == null || stack.stackSize <= 0) {
			watch.getTagCompound().removeTag(NBT_SLOTS[slot]);
			return;
		}

		NBTTagCompound out = new NBTTagCompound();

		stack.writeToNBT(out);
		watch.getTagCompound().setTag(NBT_SLOTS[slot], out);
	}

	/**
	 * 一格内容的指纹（零分配）：GUI 用它判断「要不要重建那一格的 ItemStack 缓存」。
	 * 打包 id/Damage/Count 三个字段；放进这两格的物品（星、燃料）Damage 都是 0，
	 * 所以 16/16/8 位的排布在这里不会撞。
	 */
	public static int slotSignature(ItemStack watch, int slot) {
		NBTTagCompound tag = slotTag(watch, slot);

		if (tag == null) return 0;

		return ((tag.getShort("id") & 0xFFFF) << 16)
			| ((tag.getShort("Damage") & 0x3FF) << 8)
			| (tag.getByte("Count") & 0xFF);
	}

	private static NBTTagCompound slotTag(ItemStack watch, int slot) {
		if (watch == null || !watch.hasTagCompound() || slot < 0 || slot >= SLOT_COUNT) return null;

		NBTTagCompound root = watch.getTagCompound();

		if (!root.hasKey(NBT_SLOTS[slot], Constants.NBT.TAG_COMPOUND)) return null;

		return root.getCompoundTag(NBT_SLOTS[slot]);
	}

	// ---------------------------------------------------------------- 操作

	/** 某一格现在装着什么（客户端渲染用；服务端判定用）。 */
	public ItemStack getSlotStack(int slotIndex) {
		Slot slot = getSlotOf(slotIndex);

		return slot == null ? null : slot.getStack();
	}

	/**
	 * Shift+点击 / 点击有物品的槽：<b>整组取出</b>到玩家背包，装不下的留在槽里。
	 * <p>
	 * 不用 {@code mergeItemStack}：本容器没有玩家背包槽，原版那套「按区间合并」的路由在这里没有目的地。
	 * {@code InventoryPlayer.addItemStackToInventory} 会把装不下的余量写回传进去的那一份，
	 * 所以「槽里留下余量」是原版行为，不是这里补的。
	 */
	@Override
	public ItemStack transferStackInSlot(EntityPlayer player, int slotIndex) {
		if (player == null) return null;
		// 燃料槽不可取出：燃料的语义是"投入即焚"（烧成 EMC 进缓存），它不是一个存储格。
		// 一旦允许取出，玩家就能"投入→取出→再投入"地反复触发结算路径，也会出现"格子里有燃料但我拿不走"的错觉。
		if (slotIndex == SLOT_FUEL) return null;

		Slot slot = getSlotOf(slotIndex);

		if (slot == null || !slot.getHasStack()) return null;

		ItemStack inSlot = slot.getStack();
		ItemStack moved = inSlot.copy();

		player.inventory.addItemStackToInventory(inSlot);
		slot.putStack(inSlot.stackSize > 0 ? inSlot : null);
		slot.onSlotChanged();

		return moved;
	}

	/**
	 * 点击空槽：把背包里<b>第一组</b>该格接受的物品整组放进去（燃料就是一整组 64，星就是 1 颗）。
	 * 找不到就什么都不做 —— 绝不拿错物品去试。
	 */
	public ItemStack putFromInventory(EntityPlayer player, int slotIndex) {
		if (player == null) return null;

		Slot slot = getSlotOf(slotIndex);

		if (slot == null || slot.getHasStack()) return null;

		ItemStack[] main = player.inventory.mainInventory;

		for (int i = 0; i < main.length; i++) {
			ItemStack candidate = main[i];

			if (!accepts(slotIndex, candidate)) continue;

			slot.putStack(candidate.copy());
			player.inventory.setInventorySlotContents(i, null);
			slot.onSlotChanged();

			return slot.getStack();
		}

		return null;
	}

	private Slot getSlotOf(int slotIndex) {
		if (slotIndex < 0 || slotIndex >= SLOT_COUNT) return null;

		return this.getSlot(slotIndex);
	}

	// ---------------------------------------------------------------- Container 契约

	@Override
	public boolean canInteractWith(EntityPlayer player) {
		// 这个容器从来不是 player.openContainer，原版没有任何地方会拿它做距离判定；
		// 真正的手里有没有怀表已经由 TimeWatchActionPKT 在入口处判过。
		return true;
	}

	/** {@code IInventory} 侧的同一套判据（详见 {@link #accepts(int, ItemStack)} 上的说明）。 */
	public boolean isItemValidForSlot(int slot, ItemStack stack) {
		return accepts(slot, stack);
	}

	// ---------------------------------------------------------------- 内部：NBT 支撑的 IInventory

	/**
	 * 两格的 {@code IInventory} 视图：每次读写都直接落到怀表 NBT，中间不存第二份状态。
	 * 一份状态就没有「关窗时把内存里的东西写回去」这一步，也就没有那一步失败后的丢件。
	 */
	private static final class SlotInventory implements IInventory {
		private final ItemStack watch;

		private SlotInventory(ItemStack watch) {
			this.watch = watch;
		}

		@Override
		public int getSizeInventory() {
			return SLOT_COUNT;
		}

		@Override
		public ItemStack getStackInSlot(int slot) {
			return readSlot(watch, slot);
		}

		@Override
		public ItemStack decrStackSize(int slot, int amount) {
			ItemStack current = readSlot(watch, slot);

			if (current == null || amount <= 0) return null;

			if (current.stackSize <= amount) {
				writeSlot(watch, slot, null);

				return current;
			}

			ItemStack taken = current.splitStack(amount);

			writeSlot(watch, slot, current);

			return taken;
		}

		@Override
		public ItemStack getStackInSlotOnClosing(int slot) {
			// 没有「关窗时再取走」的语义：东西本来就一直在 NBT 里
			return null;
		}

		@Override
		public void setInventorySlotContents(int slot, ItemStack stack) {
			writeSlot(watch, slot, stack);
		}

		@Override
		public String getInventoryName() {
			return "container.timewatch";
		}

		@Override
		public boolean hasCustomInventoryName() {
			return false;
		}

		@Override
		public int getInventoryStackLimit() {
			return 64;
		}

		@Override
		public void markDirty() {
			// 每次 setInventorySlotContents 已经写进 NBT 了，这里没有待刷的脏数据
		}

		@Override
		public boolean isUseableByPlayer(EntityPlayer player) {
			return true;
		}

		@Override
		public void openInventory() {}

		@Override
		public void closeInventory() {}

		@Override
		public boolean isItemValidForSlot(int slot, ItemStack stack) {
			return accepts(slot, stack);
		}
	}

	/** 电池槽：只收能量之星，且不可堆叠（星本身 maxStackSize = 1）。 */
	private static final class StarSlot extends Slot {
		private StarSlot(IInventory inventory, int index, int x, int y) {
			super(inventory, index, x, y);
		}

		@Override
		public boolean isItemValid(ItemStack stack) {
			return accepts(SLOT_BATTERY, stack);
		}

		@Override
		public int getSlotStackLimit() {
			return 1;
		}
	}

	/** 燃料槽：只收炼金燃料，可堆叠。 */
	private static final class FuelSlot extends Slot {
		private FuelSlot(IInventory inventory, int index, int x, int y) {
			super(inventory, index, x, y);
		}

		@Override
		public boolean isItemValid(ItemStack stack) {
			return accepts(SLOT_FUEL, stack);
		}
	}
}
