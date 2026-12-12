package moze_intel.projecte.gameObjs.customRecipes;

import java.util.ArrayList;
import java.util.List;

import moze_intel.projecte.gameObjs.items.FluidBucket;
import moze_intel.projecte.integration.crafting.WaterBucketCrafting;
import moze_intel.projecte.utils.MultiFluidStorage;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.world.World;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.oredict.OreDictionary;

/**
 * 「水桶 + 石粉四件套 → 同一只桶，水换混凝土」的无序配方，三档桶各注册一条。
 * <p>
 * 之所以手写 {@link IRecipe} 而不是用 {@code ShapelessOreRecipe}：这条配方的输入里含着输出本身（桶），
 * 交给 EMC 求解器就是一个自引用环。{@code CraftingMapper} 只认领
 * {@code ShapedRecipes}/{@code ShapelessRecipes}（{@code VanillaRecipeMapper.canHandle}）、
 * {@code ShapedOreRecipe}/{@code ShapelessOreRecipe}（{@code VanillaOreRecipeMapper.canHandle}）与
 * {@code RecipeShapelessHidden}/{@code RecipeAlchemyBag}（{@code PECustomRecipeMapper.canHandle}），
 * 这个类一个都不沾——于是 {@code CraftingMapper} 在 {@code canNotMap.add(clazz)} 处把它整类跳过，
 * 三条配方对 EMC 完全透明（代价是 NEI 也不会列出它们，{@code RecipeShapelessHidden} 的类注释记的是同一性质）。
 * <p>
 * <b>Shift 批量为什么是「网格原地结算」而不是放大结果 stack。</b>Shift 点击走
 * {@code ContainerWorkbench.transferStackInSlot}：它<b>先</b> {@code mergeItemStack} 把结果放进背包
 * （{@code Container.mergeItemStack} 用的是 {@code slot.putStack(stack.copy())}，NBT 深拷贝），
 * <b>再</b> {@code slot.onPickupFromSlot}。所以在 {@code onPickupFromSlot} 里改 {@code result} 的 NBT，
 * 改不到玩家背包里那一份——材料扣了、混凝土不会出现。于是批量改成：两个容器 mixin 在
 * {@code transferStackInSlot(index == 0)} 的 HEAD 处直接取消原版动作、由 {@link #applyBatch} 在网格里原地结算
 * （桶留在格子里、只换 NBT），{@code cir.setReturnValue(null)} 同时让 {@code Container.slotClick} 的
 * mode==1 分支不再进 {@code retrySlotClick}（判据是返回值非 null，{@code Container.java:274-288}）。
 * <p>
 * 前置条件、转形与批量结算全在纯静态方法里，且只用 {@link MultiFluidStorage} 的按名 API：
 * 这个仓库的 JUnit JVM 造不出 {@code FluidStack}（见 {@code MultiFluidStorage} 类注释）。
 */
public class RecipeConcreteFromWaterBucket implements IRecipe
{
	/** 一次转形的体积：扣 1000 mB 水，加 1000 mB 混凝土。 */
	public static final int COST = 1000;

	/**
	 * 注册过的实例。三个静态批量入口拿到的只是网格/桶，必须靠这里的实例才知道那四个 oreDict 名，
	 * 所以构造器把自己登记进来（三条配方共用同一批名字，但口径仍取「这只桶所属的那条配方」）。
	 */
	private static final List<RecipeConcreteFromWaterBucket> REGISTERED = new ArrayList<>();

	private final FluidBucket tier;
	private final String oreCalcite;
	private final String oreStone;
	private final String oreQuartzSand;
	private final String oreClay;
	private final int maxTypes;
	private final int capacityPerType;
	private final String waterName;
	private final String concreteName;

	public RecipeConcreteFromWaterBucket(FluidBucket tier, String oreCalcite, String oreStone, String oreQuartzSand,
		String oreClay, String concreteFluidName)
	{
		this.tier = tier;
		this.oreCalcite = oreCalcite;
		this.oreStone = oreStone;
		this.oreQuartzSand = oreQuartzSand;
		this.oreClay = oreClay;
		this.maxTypes = tier.getMaxTypes();
		this.capacityPerType = tier.getCapacityPerType();
		this.waterName = FluidRegistry.WATER.getName();
		this.concreteName = concreteFluidName;
		REGISTERED.add(this);
	}

	/**
	 * 两条前置条件：水够 {@code cost}；并且还能再收下 {@code cost} 的混凝土。
	 * <p>
	 * 混凝土已有就走「加在原来那一条」，只要不超每种容量；没有就必须还有空闲种类位。
	 * 全程只看名字与数量，不碰流体注册表。
	 */
	public static boolean canTakeConcrete(ItemStack bucket, int maxTypes, int capacityPerType, String waterName,
		String concreteName, int cost)
	{
		if (bucket == null || waterName == null || concreteName == null || cost <= 0) return false;
		if (MultiFluidStorage.amountByName(bucket, waterName) < cost) return false;

		return concreteSpace(MultiFluidStorage.amountByName(bucket, concreteName), capacityPerType,
			MultiFluidStorage.typeCount(bucket), maxTypes) >= cost;
	}

	/**
	 * 混凝土的剩余空间（mB）。{@link #canTakeConcrete} 与 {@link #batchUnits(int, int, int, int, int, int, int, int, int, int)}
	 * 共用这一个口径：已有混凝土 → 每种容量 − 已装；没有混凝土 → 有空种类位就整份容量，种类满就 0。
	 */
	private static long concreteSpace(int concreteMb, int capacityPerType, int typeCount, int maxTypes)
	{
		if (concreteMb > 0) return (long) capacityPerType - (long) concreteMb;
		if (typeCount < maxTypes) return capacityPerType;

		return 0;
	}

	/**
	 * 一次 Shift 能结算几个单位：
	 * {@code units = min(water/cost, space/cost, calcite/2, stone, quartz, clay)}，下界 0。
	 * <p>
	 * 纯算术、只吃原始类型，不碰 NBT 也不碰注册表。{@code calcite/2} 是整数除法（向下取整）。
	 */
	public static int batchUnits(int waterMb, int concreteMb, int capacityPerType, int typeCount, int maxTypes,
		int calcite, int stone, int quartz, int clay, int cost)
	{
		if (cost <= 0) return 0;

		long units = (long) waterMb / cost;

		if (units <= 0) return 0;

		units = Math.min(units, concreteSpace(concreteMb, capacityPerType, typeCount, maxTypes) / cost);
		units = Math.min(units, (long) calcite / 2);
		units = Math.min(units, stone);
		units = Math.min(units, quartz);
		units = Math.min(units, clay);

		if (units <= 0) return 0;

		return (int) Math.min(units, Integer.MAX_VALUE);
	}

	/** 从桶的 NBT 取水量/混凝土量/种类数，再交给 {@link #batchUnits(int, int, int, int, int, int, int, int, int, int)}。只读，不碰注册表。 */
	public static int unitsFromBucket(ItemStack bucket, int maxTypes, int capacityPerType, String waterName,
		String concreteName, int calcite, int stone, int quartz, int clay, int cost)
	{
		if (bucket == null) return 0;

		return batchUnits(MultiFluidStorage.amountByName(bucket, waterName),
			MultiFluidStorage.amountByName(bucket, concreteName), capacityPerType,
			MultiFluidStorage.typeCount(bucket), maxTypes, calcite, stone, quartz, clay, cost);
	}

	/**
	 * 在桶的 NBT 上结算 {@code units} 个单位：水 −units×cost、混凝土 +units×cost，其它流体与 {@code Selected} 不动。
	 * <p>
	 * 只改 NBT、只调 {@link MultiFluidStorage} 的按名 API，所以能被单测直接驱动。水不够就<b>什么都不做</b>
	 * （{@code drainFluidByName} 失败即返回，混凝土也不会凭空多出来）。
	 */
	public static void applyToBucket(ItemStack bucket, int maxTypes, int capacityPerType, String waterName,
		String concreteName, int units, int cost)
	{
		if (bucket == null || units <= 0 || cost <= 0) return;

		long volume = (long) units * (long) cost;

		if (volume <= 0 || volume > Integer.MAX_VALUE) return;

		int amount = (int) volume;

		// 先扣水：水扣到 0 时那一条会被删掉，正好给混凝土腾出种类位。
		if (!MultiFluidStorage.drainFluidByName(bucket, waterName, amount, true)) return;

		MultiFluidStorage.fillByName(bucket, concreteName, amount, maxTypes, capacityPerType, true);
	}

	/**
	 * 网格形状是这条配方（6 格、2 份方解石 + 各 1 份、1 只桶）时返回能结算的单位数，否则 0。
	 * <p>
	 * 形状与 {@link #matches} 同一口径（按<b>槽</b>数），而 {@code units} 按<b>件</b>数算：一格 64 个方解石仍是「1 份方解石槽」，
	 * 但能支持 32 个单位。档位参数从网格里那只桶自己取，不假设是哪一个实例。
	 */
	public static int batchUnits(InventoryCrafting grid)
	{
		if (grid == null) return 0;

		int bucketSlot = -1;
		ItemStack bucket = null;
		int filled = 0;

		for (int i = 0; i < grid.getSizeInventory(); i++)
		{
			ItemStack stack = grid.getStackInSlot(i);

			if (stack == null || stack.stackSize <= 0) continue;

			filled++;

			if (stack.getItem() instanceof FluidBucket)
			{
				if (bucket != null) return 0; // 两只桶：不是这条配方

				bucket = stack;
				bucketSlot = i;
			}
		}

		if (filled != 6 || bucket == null) return 0;

		RecipeConcreteFromWaterBucket recipe = forTier(bucket.getItem());

		if (recipe == null) return 0;

		int[] items = new int[4];
		int[] slots = new int[4];

		if (!recipe.classify(grid, bucketSlot, items, slots)) return 0;
		if (slots[0] != 2 || slots[1] != 1 || slots[2] != 1 || slots[3] != 1) return 0;

		FluidBucket tierOfBucket = (FluidBucket) bucket.getItem();

		return unitsFromBucket(bucket, tierOfBucket.getMaxTypes(), tierOfBucket.getCapacityPerType(), recipe.waterName,
			recipe.concreteName, items[0], items[1], items[2], items[3], COST);
	}

	/**
	 * 一次点击结算 {@code units} 个单位：桶 NBT 原地换、材料从网格里扣、被改动的每一格推给客户端。
	 * <p>
	 * 桶<b>留在网格里</b>，所以原版不能再发任何产物（调用方 cancel 掉 {@code transferStackInSlot} 并返回 null）。
	 * 末尾一次 {@code setInventorySlotContents} 会触发 {@code onCraftMatrixChanged}，让结果槽按新 NBT 重算。
	 */
	public static void applyBatch(InventoryCrafting grid, int units, EntityPlayer player)
	{
		if (grid == null || units <= 0) return;

		int bucketSlot = -1;
		ItemStack bucket = null;

		for (int i = 0; i < grid.getSizeInventory(); i++)
		{
			ItemStack stack = grid.getStackInSlot(i);

			if (stack != null && stack.stackSize > 0 && stack.getItem() instanceof FluidBucket)
			{
				bucket = stack;
				bucketSlot = i;
				break;
			}
		}

		if (bucket == null) return;

		RecipeConcreteFromWaterBucket recipe = forTier(bucket.getItem());

		if (recipe == null) return;

		// 以网格现状为上限：调用方给的 units 若大于眼前真扣得到的量，绝不白送转换。
		int use = Math.min(units, batchUnits(grid));

		if (use <= 0) return;

		FluidBucket tierOfBucket = (FluidBucket) bucket.getItem();

		applyToBucket(bucket, tierOfBucket.getMaxTypes(), tierOfBucket.getCapacityPerType(), recipe.waterName,
			recipe.concreteName, use, COST);

		boolean[] touched = new boolean[grid.getSizeInventory()];

		recipe.take(grid, recipe.oreCalcite, use * 2, touched);
		recipe.take(grid, recipe.oreStone, use, touched);
		recipe.take(grid, recipe.oreQuartzSand, use, touched);
		recipe.take(grid, recipe.oreClay, use, touched);

		for (int i = 0; i < touched.length; i++)
			if (touched[i]) WaterBucketCrafting.pe$pushSlot(player, grid, i);

		// 同一只桶放回原槽：只是为了让 onCraftMatrixChanged 重算结果槽（否则界面停在旧 NBT 的结果上）。
		grid.setInventorySlotContents(bucketSlot, bucket);

		// 桶最后推：这一格里是刚换过 NBT 的那只桶。
		WaterBucketCrafting.pe$pushSlot(player, grid, bucketSlot);
	}

	/**
	 * 转形：{@code bucket.copy()} 上扣 {@code cost} 水、加 {@code cost} 混凝土，其余流体与 {@code Selected} 原样保留。
	 * <p>
	 * 失败返回 null 且<b>不改</b>入参（原版把 null 当「没有结果」，不会给出半个物品）。
	 */
	public static ItemStack withConcrete(ItemStack bucket, int maxTypes, int capacityPerType, String waterName,
		String concreteName, int cost)
	{
		if (!canTakeConcrete(bucket, maxTypes, capacityPerType, waterName, concreteName, cost)) return null;

		ItemStack result = bucket.copy();

		if (!MultiFluidStorage.drainFluidByName(result, waterName, cost, true)) return null;
		if (MultiFluidStorage.fillByName(result, concreteName, cost, maxTypes, capacityPerType, true) < cost) return null;

		return result;
	}

	@Override
	public boolean matches(InventoryCrafting inv, World world)
	{
		ItemStack bucket = null;
		int bucketSlot = -1;
		int filled = 0;

		for (int i = 0; i < inv.getSizeInventory(); i++)
		{
			ItemStack stack = inv.getStackInSlot(i);

			if (stack == null) continue;

			filled++;

			if (stack.getItem() instanceof FluidBucket)
			{
				if (bucket != null) return false; // 两只桶：不是这条配方

				bucket = stack;
				bucketSlot = i;
			}
		}

		// 恰好 6 格：1 桶 + 2 方解石 + 1 石头 + 1 石英矿砂 + 1 粘土
		if (filled != 6 || bucket == null) return false;

		int[] items = new int[4];
		int[] slots = new int[4];

		if (!classify(inv, bucketSlot, items, slots)) return false;
		if (slots[0] != 2 || slots[1] != 1 || slots[2] != 1 || slots[3] != 1) return false;

		return canTakeConcrete(bucket, maxTypes, capacityPerType, waterName, concreteName, COST);
	}

	@Override
	public ItemStack getCraftingResult(InventoryCrafting inv)
	{
		ItemStack bucket = findBucket(inv);

		if (bucket == null) return null;

		return withConcrete(bucket, maxTypes, capacityPerType, waterName, concreteName, COST);
	}

	@Override
	public int getRecipeSize()
	{
		return 6;
	}

	@Override
	public ItemStack getRecipeOutput()
	{
		// 只是给匹配/工具看的「形状」，EMC 侧不会认领这个类（见类注释）。
		return new ItemStack(tier);
	}

	/**
	 * 按槽统计四种原料：{@code items[i]} 是件数、{@code slots[i]} 是槽数，顺序为
	 * 方解石 / 石头 / 石英矿砂 / 粘土。遇到分不清的槽（含第二只桶）返回 false。
	 */
	private boolean classify(InventoryCrafting grid, int bucketSlot, int[] items, int[] slots)
	{
		for (int i = 0; i < grid.getSizeInventory(); i++)
		{
			if (i == bucketSlot) continue;

			ItemStack stack = grid.getStackInSlot(i);

			if (stack == null || stack.stackSize <= 0) continue;

			int index = indexOfOre(stack);

			if (index < 0) return false;

			items[index] += stack.stackSize;
			slots[index]++;
		}

		return true;
	}

	/** 这个 stack 属于第几种原料；分不清答 -1。 */
	private int indexOfOre(ItemStack stack)
	{
		if (matchesOre(oreCalcite, stack)) return 0;
		if (matchesOre(oreStone, stack)) return 1;
		if (matchesOre(oreQuartzSand, stack)) return 2;
		if (matchesOre(oreClay, stack)) return 3;

		return -1;
	}

	/** 从网格里扣掉 {@code amount} 件某种原料；一种可能分散在多个槽，扣空的槽继续下一个。 */
	private void take(InventoryCrafting grid, String oreName, int amount, boolean[] touched)
	{
		int remaining = amount;

		for (int i = 0; i < grid.getSizeInventory() && remaining > 0; i++)
		{
			ItemStack stack = grid.getStackInSlot(i);

			if (stack == null || stack.stackSize <= 0 || !matchesOre(oreName, stack)) continue;

			int take = Math.min(remaining, stack.stackSize);

			grid.decrStackSize(i, take);
			touched[i] = true;
			remaining -= take;
		}
	}

	private ItemStack findBucket(InventoryCrafting inv)
	{
		for (int i = 0; i < inv.getSizeInventory(); i++)
		{
			ItemStack stack = inv.getStackInSlot(i);

			if (stack != null && stack.getItem() == tier) return stack;
		}

		return null;
	}

	/** 这只桶属于哪条已注册的配方；没注册过答 null（此时一切批量动作都不做）。 */
	private static RecipeConcreteFromWaterBucket forTier(Item item)
	{
		for (int i = 0; i < REGISTERED.size(); i++)
			if (REGISTERED.get(i).tier == item) return REGISTERED.get(i);

		return null;
	}

	/** 一种 oreDict 名的全部条目里，有一个能对上就算命中：同种粉允许多个模组各注册一份。 */
	private static boolean matchesOre(String oreName, ItemStack stack)
	{
		if (oreName == null) return false;

		for (ItemStack candidate : OreDictionary.getOres(oreName))
			if (OreDictionary.itemMatches(candidate, stack, false)) return true;

		return false;
	}
}
