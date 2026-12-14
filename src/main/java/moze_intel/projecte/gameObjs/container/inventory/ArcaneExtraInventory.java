package moze_intel.projecte.gameObjs.container.inventory;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import java.util.Arrays;

/**
 * 奥术转化桌的附属库存：内部索引 0..3 是熔炼槽，4 起是存储区。
 * 存储区是「页数 × 20 格」，但界面上永远只有 20 个可见槽（容器只注册那 20 个，索引 4..23 不变），
 * 它们按当前页平移到真实数组上 —— 这样翻页、加页、压缩都只动数据，不动槽位对象。
 * <p>
 * 它自己不是持久化实体，权威值存在玩家数据里；容器构造时整体搬进来、关界面时整体搬回去，
 * 这样「开着界面掉线」和「正常关闭」走的是同一条保存路径。
 */
public class ArcaneExtraInventory implements IInventory {
	/** 一页 20 格（4 列 × 5 行）= 界面上的可见存储槽数；存储总量是 页数 × 它。 */
	public static final int MELT_COUNT = 4, STORAGE_COUNT = 20;
	/**
	 * 页数硬上限：存档长度随页数线性增长，不设上限时一份大配方就能把玩家数据撑成几 MB。
	 * 16 页 = 320 格存储；这也是存档下标必须写成 int 的原因之一（旧的 byte 下标只到 127）。
	 */
	public static final int MAX_PAGES = 16;
	/** 一页时的总格数，正是旧存档的长度（熔炼 4 + 存储 20），所以旧存档天然等于一页。 */
	public static final int TOTAL = MELT_COUNT + STORAGE_COUNT;

	/** 熔炼段 + 存储段（长度 = 页数 × 20 + MELT_COUNT），下标 0..3 恒为熔炼槽。 */
	private ItemStack[] inventory = new ItemStack[TOTAL];
	private int pages = 1;
	/** 界面当前显示的页。纯视图状态，不进存档：两侧容器构造时都归零，再由服务端下发权威值。 */
	private int page;

	// ---------- 纯函数：页数 / 页内位置 / 压缩后的落点，全部与 ItemStack 无关，可在裸 JVM 里断言 ----------

	/** 存档长度 → 页数：整页才作数，至少一页（旧存档长度 24 正好一页），最多 MAX_PAGES。 */
	public static int pagesFromLength(int length) {
		return clampPages((length - MELT_COUNT) / STORAGE_COUNT);
	}

	/** 页数 → 存档长度（含熔炼段）。 */
	public static int slotsOfPages(int pages) {
		return MELT_COUNT + clampPages(pages) * STORAGE_COUNT;
	}

	public static int clampPages(int pages) {
		if (pages < 1) return 1;
		return pages > MAX_PAGES ? MAX_PAGES : pages;
	}

	/**
	 * 存储段的第 index 格（0 起，等于槽位索引减 MELT_COUNT）落在第几页。
	 */
	public static int pageOf(int index) {
		return index < 0 ? 0 : index / STORAGE_COUNT;
	}

	/** page 页第 pos 格的绝对格位（含熔炼段）。调用方保证 page/pos 合法。 */
	public static int slotOf(int page, int pos) {
		return MELT_COUNT + page * STORAGE_COUNT + pos;
	}

	/**
	 * N 种物品（一格一种）至少要几页才装得下。可能超过 MAX_PAGES —— 调用方自己拿它和上限比，
	 * 这里不夹紧，否则「装不下」会被悄悄说成「刚好装满」。
	 */
	public static int pagesNeeded(int kinds) {
		if (kinds <= 0) return 1;
		return (kinds + STORAGE_COUNT - 1) / STORAGE_COUNT;
	}

	/**
	 * 删掉第 removed 页之后，原来的第 current 页落到第几页。
	 * 当前页有内容时也必须跟着搬家，否则压缩会让玩家眼前的格子突然换成了别页的东西。
	 */
	public static int compactedPage(int removed, int current) {
		if (current < 0) return 0;
		if (removed < 0 || current <= removed) return current;
		return current - 1;
	}

	/**
	 * 压缩的搬运核心：把 removed 页之后各页整体前移一格，多出来的尾页清空。纯搬运、不判断空页。
	 * <p>
	 * 参数是 Object[] 而不是 ItemStack[]，是为了让「前移不丢件」这条能在裸 JVM 里用普通数组钉住：
	 * 真正被搬的只有引用，算法与元素类型无关。
	 */
	static void compactPage(Object[] slots, int pages, int removed) {
		int from = MELT_COUNT + (removed + 1) * STORAGE_COUNT;
		int to = MELT_COUNT + removed * STORAGE_COUNT;
		int length = (pages - removed - 1) * STORAGE_COUNT;
		if (length > 0) System.arraycopy(slots, from, slots, to, length);
		// 尾页必须置空：数组缩容前残留的引用会被当成内容，等于凭空多出一页旧货
		Arrays.fill(slots, to + Math.max(0, length), MELT_COUNT + pages * STORAGE_COUNT, null);
	}

	// ---------- 页状态 ----------

	public int getPages() {
		return pages;
	}

	public int getPage() {
		return page;
	}

	/** 夹到 [0, pages-1]：压缩把页数变少之后，客户端记着的页码必须跟着退回来。 */
	public int clampPage(int requested) {
		if (requested < 0) return 0;
		return requested >= pages ? pages - 1 : requested;
	}

	public void setPage(int requested) {
		page = clampPage(requested);
	}

	/**
	 * 改页数（只由服务端、或服务端下发时调用）。扩页补 null、缩页丢尾页，格位下标不动，
	 * 所以加页与压缩都不需要重排任何槽位对象。
	 */
	public void setPages(int requested) {
		int wanted = clampPages(requested);
		if (wanted == pages) return;
		pages = wanted;
		inventory = Arrays.copyOf(inventory, slotsOfPages(pages));
		page = clampPage(page);
	}

	/** 存储段长度（不含熔炼段）= 页数 × 20。 */
	public int storageSize() {
		return pages * STORAGE_COUNT;
	}

	/**
	 * 存储段全部格位的活引用副本（不含熔炼段）。填充必须能一次看到所有页，
	 * 只看当前页那 20 格会把别的页上的同种物品漏掉，于是白白多加一页。
	 */
	public ItemStack[] storage() {
		ItemStack[] out = new ItemStack[storageSize()];
		for (int i = 0; i < out.length; i++)
			out[i] = inventory[MELT_COUNT + i];
		return out;
	}

	/**
	 * 用整份存储段内容替换（填充专用）：成功路径先算完整份再一次性落地，中途没有半份状态。
	 * 长度必须是 20 的整数倍，页数随之确定；熔炼段不受影响。
	 */
	public void replaceStorage(ItemStack[] storage) {
		int wanted = clampPages(storage == null ? 1 : storage.length / STORAGE_COUNT);
		ItemStack[] next = new ItemStack[slotsOfPages(wanted)];
		for (int i = 0; i < MELT_COUNT && i < inventory.length; i++)
			next[i] = inventory[i];
		if (storage != null) {
			for (int i = 0; i < storage.length && MELT_COUNT + i < next.length; i++)
				next[MELT_COUNT + i] = storage[i];
		}
		inventory = next;
		pages = wanted;
		page = clampPage(page);
	}

	/** 第 index 页的 20 格是否全空（越界一律当空页，压缩时不会因此越搬）。 */
	public boolean isPageEmpty(int index) {
		if (index < 0 || index >= pages) return true;
		int base = MELT_COUNT + index * STORAGE_COUNT;
		for (int i = 0; i < STORAGE_COUNT; i++)
			if (inventory[base + i] != null) return false;
		return true;
	}

	/**
	 * 服务端每 tick 调一次：整页拿空且不是唯一一页时立即销毁该页，后面各页整体前移、
	 * 页数 -1；当前页跟着搬到它该在的位置。删除的只是空页，前移是搬运而非覆盖，所以不丢件。
	 * 返回是否发生过压缩，调用方据此把新页码推给客户端。
	 */
	public boolean compactEmptyPages() {
		boolean changed = false;
		for (int p = 0; p < pages && pages > 1; ) {
			if (!isPageEmpty(p)) {
				p++;
				continue;
			}
			compactPage(inventory, pages, p);
			pages--;
			inventory = Arrays.copyOf(inventory, slotsOfPages(pages));
			page = clampPage(compactedPage(p, page));
			changed = true;
			// 不推进 p：压缩后第 p 页换成了原来的下一页，要重新判空
		}
		return changed;
	}

	// ---------- 持久化与槽位访问 ----------

	/**
	 * 逐格覆盖：来源短了或整份为 null 的位置都写 null，避免上一轮打开界面留下的残留件被算成本次内容。
	 * 页数由来源长度决定 —— 旧存档长度 24 正好一页，新存档多出来的页补 null。
	 */
	public void loadFrom(ItemStack[] saved) {
		int length = saved == null ? 0 : saved.length;
		pages = pagesFromLength(length);
		inventory = new ItemStack[slotsOfPages(pages)];
		for (int i = 0; i < inventory.length; i++)
			inventory[i] = i < length ? saved[i] : null;
		page = 0;
	}

	/**
	 * 返回长度 MELT_COUNT + 页数×20 的深副本，交给玩家数据长期持有：容器里的实例会被后续点击改栈大小。
	 */
	public ItemStack[] saveTo() {
		ItemStack[] saved = new ItemStack[inventory.length];
		for (int i = 0; i < inventory.length; i++)
			saved[i] = inventory[i] == null ? null : inventory[i].copy();
		return saved;
	}

	/**
	 * 长度 MELT_COUNT 的副本，服务层的熔炼检索只读不写，不能把容器里的实例递出去。
	 */
	public ItemStack[] meltSlots() {
		ItemStack[] melt = new ItemStack[MELT_COUNT];
		for (int i = 0; i < MELT_COUNT; i++)
			melt[i] = inventory[i] == null ? null : inventory[i].copy();
		return melt;
	}

	/**
	 * 槽位索引 → 真实数组下标：熔炼段原样，存储段（0..19）按当前页平移。
	 * 越界返回 -1（只有坏存档或坏包问得出越界索引）。
	 */
	private int realIndex(int slot) {
		if (slot < 0) return -1;
		if (slot < MELT_COUNT) return slot;
		int pos = slot - MELT_COUNT;
		if (pos >= STORAGE_COUNT) return -1;
		int index = MELT_COUNT + page * STORAGE_COUNT + pos;
		return index < inventory.length ? index : -1;
	}

	@Override
	public int getSizeInventory() {
		return TOTAL;
	}

	@Override
	public ItemStack getStackInSlot(int slot) {
		int index = realIndex(slot);
		return index < 0 ? null : inventory[index];
	}

	@Override
	public ItemStack decrStackSize(int slot, int qty) {
		int index = realIndex(slot);
		if (index < 0) return null;
		ItemStack stack = inventory[index];
		if (stack == null) return null;
		if (stack.stackSize <= qty) {
			inventory[index] = null;
			return stack;
		}
		return stack.splitStack(qty);
	}

	@Override
	public ItemStack getStackInSlotOnClosing(int slot) {
		int index = realIndex(slot);
		if (index < 0) return null;
		ItemStack stack = inventory[index];
		inventory[index] = null;
		return stack;
	}

	@Override
	public void setInventorySlotContents(int slot, ItemStack stack) {
		int index = realIndex(slot);
		if (index >= 0) inventory[index] = stack;
	}

	@Override
	public String getInventoryName() {
		return "container.pe_arcane_extra";
	}

	@Override
	public boolean hasCustomInventoryName() {
		return false;
	}

	/**
	 * 组上限交给每件物品自己的 getMaxStackSize()：本包有 InfiniStack，写死 64 会把它的 1e9 组截断。
	 */
	@Override
	public int getInventoryStackLimit() {
		return Integer.MAX_VALUE;
	}

	@Override
	public boolean isUseableByPlayer(EntityPlayer player) {
		return true;
	}

	@Override
	public void openInventory() {}

	@Override
	public void closeInventory() {}

	/**
	 * 逐格校验由槽位自己负责（SlotStorage 恒 false、SlotSmeltInput 恒 true），这里不做拦截。
	 */
	@Override
	public boolean isItemValidForSlot(int slot, ItemStack stack) {
		return true;
	}

	@Override
	public void markDirty() {}
}
