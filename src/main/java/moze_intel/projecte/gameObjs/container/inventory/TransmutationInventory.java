package moze_intel.projecte.gameObjs.container.inventory;

import moze_intel.projecte.emc.EMCMapper;
import moze_intel.projecte.emc.FuelMapper;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.playerData.Transmutation;
import moze_intel.projecte.utils.Comparators;
import moze_intel.projecte.utils.Constants;
import moze_intel.projecte.utils.EMCHelper;
import moze_intel.projecte.utils.ItemHelper;
import moze_intel.projecte.utils.ItemQuery;
import moze_intel.projecte.utils.ModNames;
import moze_intel.projecte.utils.NeCharBridge;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public class TransmutationInventory implements IInventory {
	private final EntityPlayer player;
	private static final int LOCK_INDEX = 8;
	private static final int[] MATTER_INDEXES = new int[] {12, 11, 13, 10, 14, 21, 15, 20, 16, 19, 17, 18};
	private static final int[] FUEL_INDEXES = new int[] {22, 23, 24, 25};

	private final ItemStack[] inventory = new ItemStack[27];
	public int learnFlag = 0, unlearnFlag = 0;
	public String filter = "";
	public int searchpage = 0;
	public double emc;

	// 双轨知识库缓存
	private List<ItemStack> cachedMatter = new ArrayList<>();
	private List<ItemStack> cachedFuel = new ArrayList<>();

	// 渐进搜索缓存
	private List<ItemStack> filteredMatter = new ArrayList<>();
	private List<ItemStack> filteredFuel = new ArrayList<>();
	private String lastFilter = null;
	private ItemQuery lastQuery = null;
	private boolean knowledgeDirty = true; // 知识库缓存标记

	public TransmutationInventory(EntityPlayer player)
	{
		this.player = player;
	}

	public void handleKnowledge(ItemStack stack) {
		if (stack == null || stack.getItem() == null) return;

		ItemStack is = stack.copy();
		is.stackSize = 1;

		if (!is.getHasSubtypes() && is.getMaxDamage() != 0)
			is.setItemDamage(0);

		processNBTTags(is);
		if (!Transmutation.hasKnowledgeForStack(is, player)) {
			learnFlag = 300;
			unlearnFlag = 0;
			knowledgeDirty = true;

			if (is.getItem() == ObjHandler.tome) {
				Transmutation.setFullKnowledge(player);
				if (!player.worldObj.isRemote)
					Transmutation.sync(player); // 只有在吃转化书这种全量修改时才发送完整包
			}
			else {
				Transmutation.addKnowledge(is, player);
			}
		}

		updateOutputs();
	}

	public static void processNBTTags(ItemStack stack) {
		if (stack == null || stack.stackTagCompound == null) return;

		if (!EMCMapper.enableNBTprocess || stack.stackTagCompound.hasNoTags()) {
			stack.stackTagCompound = null;
			return;
		}

		// 白名单过滤逻辑：只保留配置文件中允许的 NBT 键
		// 以及 ench, StoredEnchantments, RepairCost, display
		NBTTagCompound res = ItemHelper.filterNBT(stack);
		if (res == null)
			res = new NBTTagCompound();

		NBTBase tag;
		if ((tag = stack.stackTagCompound.getTag("ench")) != null)
			res.setTag("ench", tag.copy());
		if ((tag = stack.stackTagCompound.getTag("StoredEnchantments")) != null)
			res.setTag("StoredEnchantments", tag.copy());
		if ((tag = stack.stackTagCompound.getTag("RepairCost")) != null)
			res.setTag("RepairCost", tag.copy());
		if ((tag = stack.stackTagCompound.getTag("display")) != null)
			res.setTag("display", tag.copy());

		stack.stackTagCompound = res.hasNoTags() ? null : res;
	}

	public void handleUnlearn(ItemStack stack) {
		if (stack == null || stack.getItem() == null) return;

		ItemStack is = stack.copy();
		is.stackSize = 1;

		if (!is.getHasSubtypes() && is.getMaxDamage() != 0)
			is.setItemDamage(0);

		processNBTTags(is);

		if (Transmutation.hasKnowledgeForStack(is, player)) {
			unlearnFlag = 300;
			learnFlag = 0;
			knowledgeDirty = true;

			Transmutation.removeKnowledge(is, player);
		}

		updateOutputs();
	}

	// 更新搜索缓存并分类整理知识库
	private void updateSearchCache() {
		if (filter == null) filter = "";

		// 如果知识库没变，且搜索词也没变，直接返回缓存
		if (!knowledgeDirty && filter.equals(lastFilter)) return;

		if (knowledgeDirty) {
			cachedMatter.clear();
			cachedFuel.clear();
			for (ItemStack stack : Transmutation.getKnowledge(player)) {
				if (FuelMapper.isStackFuel(stack)) cachedFuel.add(stack);
				else cachedMatter.add(stack);
			}
			// 双轨严格按照 EMC 降序排序
			cachedMatter.sort(Comparators.ITEMSTACK_EMC_DESCENDING);
			cachedFuel.sort(Comparators.ITEMSTACK_EMC_DESCENDING);
			knowledgeDirty = false;
			lastFilter = null; // 强制刷新搜索
			lastQuery = null; // 知识库整个换了，上次的过滤结果不再对应任何查询
		}

		ItemQuery query = ItemQuery.parse(filter);

		if (query.isEmpty()) {
			filteredMatter = cachedMatter;
			filteredFuel = cachedFuel;
		}
		else {
			// 只有新查询是旧查询的严格收窄时才在上次结果上继续筛，否则回全量列表重扫。
			// 旧实现只判「字符串前缀延长」，于是一个筛空的中间态（例如刚打进一个 @）会被后面每一次延长继承下去，
			// 输入 @tinker 全程无结果——用户实测过这条。
			boolean narrow = canNarrow(lastQuery, query);
			List<ItemStack> sourceMatter = narrow ? filteredMatter : cachedMatter;
			List<ItemStack> sourceFuel = narrow ? filteredFuel : cachedFuel;

			filteredMatter = new ArrayList<>();
			for (ItemStack s : sourceMatter)
				if (s != null && matchesQuery(query, s.getDisplayName(), ModNames.ofItem(s), EMCHelper.getEmcValue(s)))
					filteredMatter.add(s);

			filteredFuel = new ArrayList<>();
			for (ItemStack s : sourceFuel)
				if (s != null && matchesQuery(query, s.getDisplayName(), ModNames.ofItem(s), EMCHelper.getEmcValue(s)))
					filteredFuel.add(s);
		}
		lastFilter = filter;
		lastQuery = query;
	}

	/**
	 * 能否在上一次的过滤结果上继续筛：仅当新查询是旧查询的严格收窄。
	 *
	 * <p>文本延长只是必要条件之一。{@code !} 与 {@code #} 都必须完全不变：{@code #100 → #1000} 是放宽方向，在旧
	 * 结果上筛会让本该出现的贵物品永久消失；{@code !x → !xy} 同理，取反之后延长文本是放宽而不是收窄。
	 *
	 * <p>抽成纯函数是为了能在裸 JVM 的单测里逐条钉住——这条判定坏掉不会报错，只会让搜索少几行。
	 */
	static boolean canNarrow(ItemQuery previous, ItemQuery next) {
		if (previous == null) return false;
		if (previous.negated() != next.negated()) return false;
		if (next.negated()) return false;
		if (!Objects.equals(previous.mod(), next.mod())) return false;
		if (previous.flag() != next.flag()) return false;
		if (!Arrays.equals(previous.counts(), next.counts())) return false;
		return next.text().startsWith(previous.text());
	}

	/**
	 * 单条物品是否命中查询。displayName 与 modKey 由调用方传进来，这样这条语义不必造真实 {@link ItemStack} 就能测。
	 *
	 * <p>语义是转化桌本地口径，与天权终端有一处刻意的差异：{@code #n} 在这里是「EMC 成本 ≤ n」（背包里可能付不起），
	 * 终端那边是「网络存量 ≥ n」。
	 */
	static boolean matchesQuery(ItemQuery query, String displayName, String modKey, double emc) {
		if (query == null) return true;
		String mod = query.mod();
		if (mod != null && !ModNames.matches(modKey, mod)) return false;
		double limit = emcLimit(query.counts());
		if (limit >= 0 && emc > limit) return false;
		if (query.text().isEmpty()) return true;
		boolean hit = NeCharBridge.matches(displayName, query.text());
		return query.negated() ? !hit : hit;
	}

	/**
	 * 把 {@code #} 的 payload 折叠成一个 EMC 上限：非法值吞掉并保留上一个有效值（与终端
	 * {@code TerminalContainer.Query.parse} 同形），负数忽略，一个有效值都没有时返回 -1 表示不加条件。
	 */
	private static double emcLimit(String[] counts) {
		double limit = -1;
		for (String count : counts) {
			try {
				double parsed = Double.parseDouble(count);
				if (parsed < 0) continue;
				limit = parsed;
			} catch (NumberFormatException ignored) {
				// 半个 # 不是条件：这一条什么都不加。
			}
		}
		return limit;
	}

	// 使用二分查找寻找第一个 EMC <= target 的物品索引
	private int findStartIndexByEmc(List<ItemStack> list, double targetEmc) {
		int left = 0, right = list.size() - 1;
		int ans = -1;
		while (left <= right) {
			int mid = left + (right - left) / 2;
			double midEmc = EMCHelper.getEmcValue(list.get(mid));
			if (midEmc <= targetEmc) {
				ans = mid;
				right = mid - 1; // 尝试寻找更靠左的（同 EMC 的前置项）
			}
			else left = mid + 1; // 当前项 EMC 太大，往右找更小的
		}
		return ans;
	}

	private void fillOutputs(List<ItemStack> sourceList, int[] slots, double reqEmc, int skipCount) {
		int startIndex = findStartIndexByEmc(sourceList, reqEmc);
		if (startIndex == -1) return;

		int filled = 0;
		// 结合 startIndex 与 分页 skipCount 实现偏移直接定位目标页面的物品
		for (int i = startIndex + skipCount, size = sourceList.size(); i < size && filled < slots.length; i++)
			inventory[slots[filled++]] = sourceList.get(i);
	}

	public void updateOutputs() {
		if (!player.worldObj.isRemote) return;

		updateSearchCache();

		for (int i : MATTER_INDEXES) inventory[i] = null;
		for (int i : FUEL_INDEXES) inventory[i] = null;

		double reqEmc = emc;
		if (inventory[LOCK_INDEX] != null) {
			reqEmc = EMCHelper.getEmcValue(inventory[LOCK_INDEX]);
			if (reqEmc == 0 || reqEmc > emc) reqEmc = emc;
		}

		// 极速填充输出槽
		fillOutputs(filteredMatter, MATTER_INDEXES, reqEmc, searchpage * 12);
		fillOutputs(filteredFuel, FUEL_INDEXES, reqEmc, searchpage * 4);
	}

	public boolean hasNextPage() {
		updateSearchCache();

		double reqEmc = emc;
		if (inventory[LOCK_INDEX] != null) {
			reqEmc = EMCHelper.getEmcValue(inventory[LOCK_INDEX]);
			if (reqEmc == 0 || reqEmc > emc) reqEmc = emc;
		}

		int startMatter = findStartIndexByEmc(filteredMatter, reqEmc);
		int startFuel = findStartIndexByEmc(filteredFuel, reqEmc);

		int matterAvailable = startMatter == -1 ? 0 : filteredMatter.size() - startMatter;
		int fuelAvailable = startFuel == -1 ? 0 : filteredFuel.size() - startFuel;

		// 只要可用的物品数量超出当前页面+1的容量，说明有下一页
		return matterAvailable > (searchpage + 1) * 12 || fuelAvailable > (searchpage + 1) * 4;
	}

	public void writeIntoOutputSlot(int slot, ItemStack item) {
		if (EMCHelper.doesItemHaveEmc(item) && EMCHelper.getEmcValue(item) <= this.emc && Transmutation.hasKnowledgeForStack(item, player))
			inventory[slot] = item;
		else inventory[slot] = null;
	}

	public List<ItemStack> getOutputSlots() {
		return Arrays.asList(inventory).subList(10,26);
	}

	@Override
	public int getSizeInventory() {
		return 27;
	}

	@Override
	public ItemStack getStackInSlot(int slot) {
		return inventory[slot];
	}

	@Override
	public ItemStack decrStackSize(int slot, int qty) {
		ItemStack stack = inventory[slot];
		if (stack != null) {
			if (stack.stackSize <= qty) {
				inventory[slot] = null;
			}
			else {
				stack = stack.splitStack(qty);
				if (stack.stackSize == 0)
					inventory[slot] = null;
			}
		}
		return stack;
	}

	@Override
	public ItemStack getStackInSlotOnClosing(int slot) {
		if (inventory[slot] == null)
			return null;

		ItemStack stack = inventory[slot];
		inventory[slot] = null;
		return stack;
	}

	@Override
	public void setInventorySlotContents(int slot, ItemStack stack) {
		inventory[slot] = stack;

		int maxStack;
		if (stack != null && stack.stackSize > (maxStack = this.getInventoryStackLimit()))
			stack.stackSize = maxStack;
	}

	@Override
	public String getInventoryName() {
		return "item.pe_transmutation_tablet.name";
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
	public boolean isUseableByPlayer(EntityPlayer var1) {
		return true;
	}

	@Override
	public void openInventory() {
		emc = Transmutation.getEmc(player);
		ItemStack[] inputLocks = Transmutation.getInputsAndLock(player);
		System.arraycopy(inputLocks, 0, inventory, 0, 9);

		knowledgeDirty = true;
		if (player.worldObj.isRemote)
			updateOutputs();
	}

	@Override
	public void closeInventory() {
		Transmutation.setEmc(player, emc);
		Transmutation.setInputsAndLocks(Arrays.copyOfRange(inventory, 0, 9), player);
		//Transmutation.sync(player);
	}

	@Override
	public boolean isItemValidForSlot(int slot, ItemStack stack) {
		return false;
	}

	@Override
	public void markDirty() {}

	public void addEmc(double value) {
		emc += value;
		if (emc > Constants.TILE_MAX_EMC)
			emc = Constants.TILE_MAX_EMC;
	}

	public void removeEmc(double value) {
		emc -= value;
		if (emc < 0)
			emc = 0;
	}

	public boolean hasMaxedEmc() {
		return emc >= Constants.TILE_MAX_EMC;
	}
}
