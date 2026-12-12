package moze_intel.projecte.utils;

import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.entity.EntityLootBall;
import moze_intel.projecte.integration.helpers.GTItemHelper;
import net.minecraft.block.Block;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.oredict.OreDictionary;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Helpers for Inventories, ItemStacks, Items, and the Ore Dictionary.
 * Notice: Please try to keep methods tidy and alphabetically ordered. Thanks!
 */
public final class ItemHelper {

	// Hash 包装器，用于 O(1) 的物品身份比对，避免深度 NBT 比较
	private static class ItemKey {
		public final Item item;
		public final int damage;
		public final NBTTagCompound nbt;
		private final int hash;

		public ItemKey(ItemStack stack) {
			this.item = stack.getItem();
			this.damage = stack.getItemDamage();
			this.nbt = stack.stackTagCompound;
			int h = Item.getIdFromItem(item);
			h = 31 * h + damage;
			if (nbt != null) h = 31 * h + nbt.hashCode();
			this.hash = h;
		}

		@Override
		public boolean equals(Object obj) {
			if (this == obj) return true;
			if (!(obj instanceof ItemKey)) return false;
			ItemKey other = (ItemKey) obj;
			return this.item == other.item
				&& this.damage == other.damage
				&& (this.nbt == null ? other.nbt == null : this.nbt.equals(other.nbt));
		}

		@Override
		public int hashCode() {
			return hash;
		}

		public ItemStack createStack(int size) {
			ItemStack s = new ItemStack(item, size, damage);
			if (nbt != null) s.stackTagCompound = (NBTTagCompound) nbt.copy();
			return s;
		}
	}

	/**
	 * @return True if the only aspect these stacks differ by is stack size, false if item, meta, or nbt differ.
	 */
	public static boolean areItemStacksEqual(ItemStack stack1, ItemStack stack2) {
		if (stack1 == stack2) return true;
		if (stack1 == null || stack2 == null) return false;
		return stack1.isItemEqual(stack2) && ItemStack.areItemStackTagsEqual(stack1, stack2);
	}

	public static boolean basicAreStacksEqual(ItemStack stack1, ItemStack stack2) {
		if (stack1 == stack2) return true;
		if (stack1 == null || stack2 == null) return false;
		// Item 在 MC 中是单例，直接使用 == 比较地址更快
		return (stack1.getItem() == stack2.getItem()) && (stack1.getItemDamage() == stack2.getItemDamage());
	}

	public static void compactItemList(List<ItemStack> list) {
		if (list.size() <= 1) return;

		// HashMap 聚合
		Map<ItemKey, Long> itemCounts = new HashMap<>(list.size());
		for (ItemStack stack : list) {
			if (stack == null || stack.getItem() == null || stack.stackSize <= 0) continue;
			ItemKey key = new ItemKey(stack);
			itemCounts.put(key, itemCounts.getOrDefault(key, 0L) + stack.stackSize);
		}

		list.clear();

		// 重组 ItemStack
		for (Map.Entry<ItemKey, Long> entry : itemCounts.entrySet()) {
			ItemKey key = entry.getKey();
			long totalAmount = entry.getValue();
			int maxStackSize = key.item.getItemStackLimit(key.createStack(1));

			while (totalAmount > 0) {
				int toAdd = (int) Math.min(totalAmount, maxStackSize);
				list.add(key.createStack(toAdd));
				totalAmount -= toAdd;
			}
		}
		list.sort(Comparators.ITEMSTACK_ASCENDING);
	}

	/**
	 * Compacts and sorts list of items, without regard for stack sizes
	 */
	public static void compactItemListIgnoreStacksize(List<ItemStack> list) {
		if (list.size() <= 1) return;

		// HashMap 聚合
		Map<ItemKey, Long> itemCounts = new HashMap<>(list.size());
		for (ItemStack stack : list) {
			if (stack == null || stack.getItem() == null || stack.stackSize <= 0) continue;
			ItemKey key = new ItemKey(stack);
			itemCounts.put(key, itemCounts.getOrDefault(key, 0L) + stack.stackSize);
		}

		list.clear();

		for (Map.Entry<ItemKey, Long> entry : itemCounts.entrySet()) {
			long totalAmount = entry.getValue();
			int toAdd = (int) Math.min(totalAmount, Integer.MAX_VALUE); // 无视堆叠上限
			list.add(entry.getKey().createStack(toAdd));
		}
		list.sort(Comparators.ITEMSTACK_ASCENDING);
	}

	public static boolean containsItemStack(List<ItemStack> list, ItemStack toSearch) {
		Item itemToSearch;
		if (toSearch == null || (itemToSearch = toSearch.getItem()) == null) return false;
		boolean hasSubtypes = toSearch.getHasSubtypes();
		int damage = toSearch.getItemDamage();
		for (int i = 0, size = list.size(); i < size; i++) {
			ItemStack stack = list.get(i);
			Item item;
			if (stack == null || (item = stack.getItem()) == null) continue;
			// 优化
			if (item == itemToSearch && (!hasSubtypes || stack.getItemDamage() == damage))
				return true;
		}
		return false;
	}

	public static boolean containsItemStack(ItemStack[] stacks, ItemStack toSearch) {
		Item itemToSearch;
		if (toSearch == null || (itemToSearch = toSearch.getItem()) == null) return false;
		boolean hasSubtypes = toSearch.getHasSubtypes();
		int damage = toSearch.getItemDamage();
		for (int i = 0, stacksLength = stacks.length; i < stacksLength; i++) {
			ItemStack stack = stacks[i];
			Item item;
			if (stack == null || (item = stack.getItem()) == null) continue;
			// 优化
			if (item == itemToSearch && (!hasSubtypes || stack.getItemDamage() == damage))
				return true;
		}
		return false;
	}

	/**
	 * Copy an NBTTagList that has inventory indices into the appropriate positions of provided array.
	 */
	public static ItemStack[] copyIndexedNBTToArray(NBTTagList list, ItemStack[] dest) {
		for (int i = 0, tagCount = list.tagCount(); i < tagCount; i++) {
			NBTTagCompound entry = list.getCompoundTagAt(i);
			dest[entry.getByte("index")] = ItemStack.loadItemStackFromNBT(entry);
		}
		return dest;
	}

	/**
	 * Filter nbt tags that truly differ items.
	 *
	 * @param stack The ItemStack needs to filter nbt for
	 * @return filtered nbt from stack.stackTagCompound
	 */
	public static NBTTagCompound filterNBT(ItemStack stack) {
		if (stack == null || stack.getItem() == null) return null;
		NBTTagCompound original = stack.stackTagCompound; // 优化
		if (original == null || original.hasNoTags()) return null;

		NBTTagCompound result = new NBTTagCompound();

		// 白名单 NBT
		// 使用一次 get 替代 containsKey + get 避免双重哈希查找
		List<String> nbtList = ProjectEConfig.nbtDistinctlist.get(stack.getItem());
		if (nbtList != null) {
			for (int i = 0, size = nbtList.size(); i < size; i++) {
				String key = nbtList.get(i);
				NBTBase tag = original.getTag(key);
				if (tag != null)
					result.setTag(key, tag.copy());
			}
		}

		// 整合 GT 工具核心 NBT
		// 先判断 hasKey 快速失败，避免不必要的 isGTtool 检查
		if (original.hasKey("GT.ToolStats") && GTItemHelper.isGTtool(stack)) {
			NBTTagCompound toolStats = original.getCompoundTag("GT.ToolStats");
			NBTTagCompound newStats = new NBTTagCompound();

			NBTBase tag;
			// 主材料与副材料
			if ((tag = toolStats.getTag("PrimaryMaterial")) != null)
				newStats.setTag("PrimaryMaterial", tag.copy());
			if ((tag = toolStats.getTag("SecondaryMaterial")) != null)
				newStats.setTag("SecondaryMaterial", tag.copy());

			// MaxDamage
			if ((tag = toolStats.getTag("MaxDamage")) != null)
				newStats.setTag("MaxDamage", tag.copy());

			if (!newStats.hasNoTags())
				result.setTag("GT.ToolStats", newStats);
		}

		return result.hasNoTags() ? null : result;
	}

	/**
	 * Returns an ItemStack with stacksize = 1.
	 */
	public static ItemStack getNormalizedStack(ItemStack stack) {
		ItemStack result = stack.copy();
		result.stackSize = 1;
		return result;
	}

	/**
	 * Get a List of itemstacks from an OD name.<br>
	 * It also makes sure that no items with damage 32767 are included, to prevent errors.
	 */
	public static List<ItemStack> getODItems(String oreName) {
		List<ItemStack> result = new ArrayList<>();

		for (ItemStack stack : OreDictionary.getOres(oreName)) {
			if (stack == null) continue;

			if (stack.getItemDamage() == OreDictionary.WILDCARD_VALUE) {
				List<ItemStack> list = new ArrayList<>();
				ItemStack copy = stack.copy();
				copy.setItemDamage(0);

				list.add(copy.copy());
				String startName = copy.getUnlocalizedName();

				for (int i = 1; i <= 128; i++) {
					try {
						copy.setItemDamage(i);
						if (copy.getUnlocalizedName() == null || copy.getUnlocalizedName().equals(startName)) {
							result.addAll(list);
							break;
						}
					} catch (Exception e) {
						PELogger.logFatal("Couldn't retrieve OD items for: " + oreName);
						PELogger.logFatal("Caused by: " + e);
						result.addAll(list);
						break;
					}

					list.add(copy.copy());

					if (i == 128) {
						copy.setItemDamage(0);
						result.add(copy);
					}
				}
			} else {
				result.add(stack.copy());
			}
		}

		return result;
	}

	public static String getOreDictionaryName(ItemStack stack) {
		int[] oreIds = OreDictionary.getOreIDs(stack);
		if (oreIds.length == 0) return "Unknown";
		return OreDictionary.getOreName(oreIds[0]);
	}

	public static ItemStack getStackFromInv(IInventory inv, ItemStack stack) {
		for (int i = 0, size = inv.getSizeInventory(); i < size; i++) {
			ItemStack s = inv.getStackInSlot(i);
			if (s != null && basicAreStacksEqual(stack, s)) {
				return s;
			}
		}
		return null;
	}

	public static ItemStack getStackFromInv(ItemStack[] inv, ItemStack stack) {
		for (ItemStack s : inv) {
			if (s != null && basicAreStacksEqual(stack, s)) {
				return s;
			}
		}
		return null;
	}

	public static ItemStack getStackFromString(String internal, int metaData) {
		Item item = (Item) Item.itemRegistry.getObject(internal);
		if (item == null) return null;
		return new ItemStack(item, 1, metaData);
	}

	/**
	 * Ignore stack size.
	 *
	 * <p><b>容量必须按 {@code long} 求和。</b>InfiniStack 把 {@code getMaxStackSize()} 抬到 1e9：玩家背包
	 * （{@code InventoryPlayer.getSizeInventory()} = 40 格 = 主区 36 + 护甲 4）的真实容量是 4e10，
	 * 按 {@code int} 累加会翻成负数（36 格的数组版：7 个空格 = {@code -1589934592}、8 个空格 = {@code -589934592}）。
	 * 调用方一律把"容量 ≤ 0"当成"装不下"（{@code TransmutationContainer} 的 Shift 取组直接 {@code return null}），
	 * 于是**空格数恰好落在这些值上时，Shift+LMB 一件都拿不出来**，换一个空格数又好——这就是"时好时坏"的来源。
	 * 溢出后的正数同样不可信（36 格空 = {@code 1640261632}，比真实值小一个数量级），所以出口统一夹到
	 * {@link Integer#MAX_VALUE}：它表示"远大于任何调用方会取的数量"，不是真实容量。</p>
	 *
	 * @return space in the inv for the stack，夹在 {@code [0, Integer.MAX_VALUE]}
	 */
	public static int getSpaceFor(IInventory inv, ItemStack stack) {
		long stackable = 0;
		final int maxStack = stack.getMaxStackSize();
		if (maxStack <= 0) return 0; // 坏物品：容量不可定义，按 0 处理
		for (int i = 0, size = inv.getSizeInventory(); i < size; i++) {
			ItemStack invStack = inv.getStackInSlot(i);
			// 原逻辑空槽固定 +64，如果是不可堆叠物品可能会导致超量吞件（可能吗？）
			if (invStack == null) {
				stackable += maxStack;
			} else if (invStack.stackSize < maxStack && areItemStacksEqual(stack, invStack)) {
				stackable += maxStack - invStack.stackSize;
			}
		}
		return clampSpace(stackable);
	}

	/**
	 * Ignore stack size.
	 * @return space in the inv for the stack，夹在 {@code [0, Integer.MAX_VALUE]}；{@code long} 求和的原因见
	 * {@link #getSpaceFor(IInventory, ItemStack)}
	 */
	public static int getSpaceFor(ItemStack[] inv, ItemStack stack) {
		long stackable = 0;
		final int maxStack = stack.getMaxStackSize();
		if (maxStack <= 0) return 0; // 修复 Bug: 同上
		for (ItemStack invStack : inv) {
			// 修复 Bug: 同上
			if (invStack == null) {
				stackable += maxStack;
			} else if (invStack.stackSize < maxStack && areItemStacksEqual(stack, invStack)) {
				stackable += maxStack - invStack.stackSize;
			}
		}
		return clampSpace(stackable);
	}

	/** 容量出口：真实容量可能超过 {@code int}（InfiniStack 下 36 格 = 3.6e10），夹到上限而不是回绕。 */
	private static int clampSpace(long space) {
		if (space <= 0) return 0;
		return space >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) space;
	}

	@Deprecated
	public static boolean hasSpace(IInventory inv, ItemStack stack) {
		return hasSpaceForSingle(inv, stack);
	}

	@Deprecated
	public static boolean hasSpace(ItemStack[] inv, ItemStack stack) {
		return hasSpaceForSingle(inv, stack);
	}

	/**
	 * Ignore stack size.
	 * @return does inv have space for one item in stack
	 */
	public static boolean hasSpaceForSingle(IInventory inv, ItemStack stack) {
		for (int i = 0, size = inv.getSizeInventory(); i < size; i++) {
			ItemStack invStack = inv.getStackInSlot(i);
			if (invStack == null) return true;
			if (invStack.stackSize < invStack.getMaxStackSize() && areItemStacksEqual(stack, invStack)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Ignore stack size.
	 * @return does inv have space for one item in stack
	 */
	public static boolean hasSpaceForSingle(ItemStack[] inv, ItemStack stack) {
		for (ItemStack invStack : inv) {
			if (invStack == null) return true;
			if (invStack.stackSize < invStack.getMaxStackSize() && areItemStacksEqual(stack, invStack)) {
				return true;
			}
		}
		return false;
	}

	public static boolean invContainsItem(IInventory inv, ItemStack toSearch) {
		for (int i = 0, size = inv.getSizeInventory(); i < size; i++) {
			ItemStack stack = inv.getStackInSlot(i);
			if (stack != null && basicAreStacksEqual(stack, toSearch)) return true;
		}
		return false;
	}

	public static boolean invContainsItem(ItemStack[] inv, ItemStack toSearch) {
		for (ItemStack stack : inv) {
			if (stack != null && basicAreStacksEqual(stack, toSearch)) return true;
		}
		return false;
	}

	public static boolean invContainsItem(ItemStack[] inv, Item toSearch) {
		for (ItemStack stack : inv) {
			if (stack != null && stack.getItem() == toSearch) return true; // 优化
		}
		return false;
	}

	public static boolean isOre(Block block, int meta) {
		if (block == Blocks.lit_redstone_ore) return true;
		String oreDictName = getOreDictionaryName(new ItemStack(block, 1, meta));
		return oreDictName.startsWith("ore") || oreDictName.startsWith("denseore");
	}

	public static boolean isOre(ItemStack stack) {
		final int[] oreIds = OreDictionary.getOreIDs(stack);
		for (int oreId : oreIds)
			if (isOreOD(OreDictionary.getOreName(oreId)))
				return true;
		return false;
	}

	public static boolean isOreOD(String s) {
		return s != null && !s.startsWith("oreberry") && !s.equals("crushedPineMaterial") && (s.startsWith("ore") || s.startsWith("rawOre")
			|| s.startsWith("crushed") || s.startsWith("dustPure") || s.startsWith("dustImpure"));
	}

	public static ItemStack[] nbtToArray(NBTTagList list) {
		ItemStack[] stacks = new ItemStack[list.tagCount()];
		for (int i = 0, tagCount = list.tagCount(); i < tagCount; i++) {
			stacks[i] = ItemStack.loadItemStackFromNBT(list.getCompoundTagAt(i));
		}
		return stacks;
	}

	public static void pushLootBallInInv(IInventory inv, EntityLootBall ball) {
		List<ItemStack> results = new ArrayList<>();
		for (ItemStack s : ball.getItemList()) {
			ItemStack result = pushStackInInv(inv, s);
			if (result != null) {
				results.add(result);
			}
		}
		ball.setItemList(results);
	}

	/**
	 * Returns an itemstack if the stack passed could not entirely fit in the inventory, otherwise returns null.
	 */
	public static ItemStack pushStackInInv(IInventory inv, ItemStack stack) {
		int limit = (inv instanceof InventoryPlayer) ? ((InventoryPlayer) inv).mainInventory.length : inv.getSizeInventory();

		for (int i = 0; i < limit; i++) {
			ItemStack invStack = inv.getStackInSlot(i);

			if (invStack == null) {
				// 原版空槽塞入缺乏槽位类型验证，如果这是只能塞入特定物品的机器槽可能会出问题（？）
				if (inv.isItemValidForSlot(i, stack)) {
					inv.setInventorySlotContents(i, stack);
					return null;
				}
				continue;
			}

			if (invStack.stackSize < invStack.getMaxStackSize() && inv.isItemValidForSlot(i, stack)
				&& areItemStacksEqual(stack, invStack))
			{
				int remaining = invStack.getMaxStackSize() - invStack.stackSize;

				if (remaining >= stack.stackSize) {
					invStack.stackSize += stack.stackSize;
					inv.setInventorySlotContents(i, invStack);
					return null;
				}

				invStack.stackSize += remaining;
				inv.setInventorySlotContents(i, invStack);
				stack.stackSize -= remaining;
			}
		}

		return stack.copy();
	}

	/**
	 * Returns an itemstack if the stack passed could not entirely fit in the inventory, otherwise returns null.
	 */
	public static ItemStack pushStackInInv(ItemStack[] inv, ItemStack stack) {
		for (int i = 0; i < inv.length; i++) {
			ItemStack invStack = inv[i];

			if (invStack == null) {
				inv[i] = stack;
				return null;
			}

			if (invStack.stackSize < invStack.getMaxStackSize() && areItemStacksEqual(stack, invStack)) {
				int remaining = invStack.getMaxStackSize() - invStack.stackSize;

				if (remaining >= stack.stackSize) {
					invStack.stackSize += stack.stackSize;
					inv[i] = invStack;
					return null;
				}

				invStack.stackSize += remaining;
				inv[i] = invStack;
				stack.stackSize -= remaining;
			}
		}

		return stack.copy();
	}

	/**
	 * Takes an array of ItemStacks and turns it into an NBTTaglist.
	 */
	public static NBTTagList toIndexedNBTList(ItemStack[] stacks) {
		NBTTagList list = new NBTTagList();
		for (int i = 0; i < stacks.length; i++) {
			if (stacks[i] != null) {
				NBTTagCompound entry = new NBTTagCompound();
				entry.setByte("index", ((byte) i));
				stacks[i].writeToNBT(entry);
				list.appendTag(entry);
			}
		}
		return list;
	}

	public static void trimItemList(List<ItemStack> list) {
		list.removeIf(s -> s == null || s.stackSize <= 0); // 加入非空校验
	}
}
