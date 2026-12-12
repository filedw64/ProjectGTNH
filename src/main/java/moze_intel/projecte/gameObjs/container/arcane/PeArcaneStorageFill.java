package moze_intel.projecte.gameObjs.container.arcane;

import moze_intel.projecte.gameObjs.container.ArcaneTransmutationContainer;
import moze_intel.projecte.gameObjs.container.inventory.ArcaneExtraInventory;
import moze_intel.projecte.gameObjs.container.inventory.TransmutationInventory;
import moze_intel.projecte.integration.helpers.GTItemHelper;
import moze_intel.projecte.utils.ItemHelper;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * 奥术转化桌存储区的配方转移填充：服务端按 ingredients 逐格写入存储区并结算（原子：要么全落、要么一格不动），
 * 客户端只用 pe$canFill 做只读预检。
 * <p>
 * 客户端递过来的每一格是一串候选，不是结论 —— 候选顺序和数量都可能被改包伪造，所以「挑哪一件」「收多少钱」
 * 全部在服务端重算；{@link #plan} 是两侧共用的唯一判据，fill 与 canFill 因此不可能出现口径差异。
 * <p>
 * 每格的结算分两步：先扣背包里已有的料（记 0 EMC），不够的差额再按 EMC 买；一件都凑不齐的格子留空，
 * 其余照填 —— 半份料也是料，整份放弃会让「缺一样就一格都不填」，比留空更坏。
 */
public final class PeArcaneStorageFill {

	/** 算完但还没落地的结果：整份存储区（长度 = 页数 × 20）最终内容 + 该收的 EMC + 该从背包扣的槽位。 */
	private static final class Plan {
		final ItemStack[] storage;
		final double cost;
		/** 要扣的主背包槽位下标与件数，两者等长且只含非零项。plan 只算，扣由 pe$fill 执行。 */
		final int[] invSlot;
		final int[] invTake;

		Plan(ItemStack[] storage, double cost, int[] takeTotal) {
			this.storage = storage;
			this.cost = cost;

			int used = 0;
			for (int n : takeTotal) if (n > 0) used++;

			this.invSlot = new int[used];
			this.invTake = new int[used];
			for (int i = 0, at = 0; i < takeTotal.length; i++) {
				if (takeTotal[i] <= 0) continue;
				invSlot[at] = i;
				invTake[at] = takeTotal[i];
				at++;
			}
		}
	}

	/**
	 * 服务端：原子填充存储区，成功返回 true。返回 false 时不得留下任何已扣的 EMC、已扣的背包物品或已写入的格子。
	 * <p>
	 * multiplier 是存储区填充倍率（服务端字段的权威值，见 {@code ArcaneTransmutationContainer#transferMultiplier}）：
	 * 每格需求 = 配方件数 × 它，流体件数也跟着放大。
	 */
	public static boolean pe$fill(EntityPlayer player, TransmutationInventory transmutation, ArcaneExtraInventory extra,
								  List<List<ItemStack>> ingredients, int multiplier) {
		// 只由服务端结算：客户端那份 transmutation.emc 是同步下来的镜像，扣了也会被下一次下发覆盖
		if (player == null || player.worldObj == null || player.worldObj.isRemote) return false;
		if (transmutation == null || extra == null || ingredients == null || ingredients.isEmpty()) return false;
		if (player.inventory == null) return false;

		Plan plan = plan(player, storageOf(extra), transmutation.emc, ingredients, multiplier);
		if (plan == null) return false;

		// 走到这里已经没有任何可能失败的步骤了，扣费、扣背包与写格之间不允许再插判定
		transmutation.removeEmc(plan.cost);
		// 背包扣除只能在这里做：plan 被客户端只读的 pe$canFill 共用，在 plan 里扣就是客户端幻觉性丢件
		for (int i = 0; i < plan.invSlot.length; i++)
			player.inventory.decrStackSize(plan.invSlot[i], plan.invTake[i]);
		// 整份替换：方案是原子算完的，落地也必须是一次性的，中途不写半份，页数随方案长度一起定
		extra.replaceStorage(plan.storage);
		return true;
	}

	/**
	 * 客户端：只读预检，判断这份配料在给定 EMC 与背包下填不填得进去，供界面提前把按钮置灰。
	 */
	public static boolean pe$canFill(EntityPlayer player, double emc, List<List<ItemStack>> ingredients, int multiplier) {
		if (player == null || ingredients == null || ingredients.isEmpty()) return false;
		return plan(player, openStorage(player), emc, ingredients, multiplier) != null;
	}

	/**
	 * 只算不写：返回整份存储区（页数 × 20 格）的最终内容、总价与要扣的背包槽位，一格都填不出来时返回 null，
	 * 调用方据此保证原子性。全程只碰自己复制出来的数组，storage 参数与玩家背包都只读。
	 * <p>
	 * 放不下时不是直接失败，而是按页加：种类数或需要的格数超过现有页容量就补一页，直到
	 * {@link ArcaneExtraInventory#MAX_PAGES}；到顶还装不下才算「这份填充装不下」，与超容量同属整份失败。
	 */
	private static Plan plan(EntityPlayer player, ItemStack[] storage, double emc, List<List<ItemStack>> ingredients,
							 int multiplier) {
		// 知识库索引只建一次：每格每候选都线性扫一遍知识库会把 NEI 摆料拖出可见卡顿
		Set<String> knowledgeIndex = ArcaneTransmutationContainer.knowledgeIndexOf(player);
		int mult = multiplier < 1 ? 1 : multiplier;

		// 主背包可用量的镜像：plan 全程只在这个副本上「预扣」，真正的 decrStackSize 只发生在 pe$fill
		ItemStack[] main = player == null || player.inventory == null
			? new ItemStack[0] : player.inventory.mainInventory;
		int[] available = inventorySnapshot(main);
		int[] takeTotal = new int[available.length];

		// 同种物品先并成一条（数量累加），后面才不会把一样的东西摊到两个格子里
		List<ItemStack> merged = new ArrayList<>();
		double cost = 0;

		for (List<ItemStack> candidates : ingredients) {
			// 包载荷固定 20 行（ArcaneStorageFillPKT 两边都会补齐），所以空行是「这一格没有配料」而不是「这一格失败」：
			// 当成失败会让所有不足 20 项的配方永远填不进去
			if (candidates == null || candidates.isEmpty()) continue;

			ItemStack chosen = null;
			int[] chosenTake = null;
			int chosenCount = 0;
			double chosenCost = 0;

			for (ItemStack candidate : candidates) {
				if (candidate == null || candidate.getItem() == null) continue;

				// 流体配料在 NEI 里是 GT 的展示物品：既没有能入格的身份，也没有自己的 EMC。
				// 先折成等量的流体单元物品，折算不出来就当这件候选不可用（该格留空，不是整份失败）
				boolean fluid = GTItemHelper.isGTfluidDisplay(candidate);
				// 倍率在这里就进折算入参：件数 = ceil(mB × 倍率 / 144)，折算口径本身不变
				ItemStack target = fluid ? ArcaneTransmutationContainer.pe$fluidCell(candidate, mult) : candidate;
				if (target == null || target.getItem() == null) continue;

				// 流体件数由 pe$fluidCell 按 ceil(mB×倍率/144) 算好，可能超过一组的组上限，不能被这里夹回组上限；
				// 普通候选的数量来自客户端，先夹到该物品自身的堆叠上限，再乘倍率
				int base = Math.max(1, Math.min(candidate.stackSize, candidate.getMaxStackSize()));
				int required = fluid
					? Math.max(1, target.stackSize)
					: scaled(base, mult, Integer.MAX_VALUE);

				// 第一步：背包优先。takeFrom 只算「哪些槽各扣几件」，扣的动作留给 pe$fill
				int[] take = takeFrom(availability(main, available, target), required);
				int missing = missingOf(required, take);

				// 第二步：欠额（含一件都没有）用 EMC 补，候选必须自己可买且单价为正
				double unitCost = 0;
				if (missing > 0) {
					// 候选顺序由客户端给，但「有 EMC 且玩家已学」这条判定必须在服务端自己再做一遍
					if (!ArcaneTransmutationContainer.isCreatableFromEmc(knowledgeIndex, target)) continue;
					unitCost = ArcaneTransmutationContainer.emcValueOf(target);
					if (!(unitCost > 0)) continue;
				}

				chosen = target;
				chosenTake = take;
				chosenCount = required;
				chosenCost = costOf(unitCost, missing);
				break;
			}

			// 这一格一件都挑不出来：留空继续，其余格照填
			if (chosen == null) continue;

			// 落格的身份必须是归一化后的那件（通配符损伤归到 0），否则存储区会多出一种 damage = 32767 的幽灵物品
			ItemStack unit = ArcaneTransmutationContainer.cleanForEmc(chosen);
			if (unit == null) continue;
			unit.stackSize = chosenCount;

			int found = indexOfSame(merged, unit);
			if (found < 0) merged.add(unit);
			else merged.get(found).stackSize += chosenCount;

			cost += chosenCost;
			// 这一格用掉的背包料要从镜像里扣掉，后面同种物品的格子才不会重复占用同一批
			for (int i = 0; i < takeTotal.length; i++) {
				takeTotal[i] += chosenTake[i];
				available[i] -= chosenTake[i];
			}
		}

		// 一行料都填不出来（空载荷 / 读坏的包 / 什么都没有）：按失败处理，绝不收钱也不写格
		if (merged.isEmpty()) return null;

		// 页数硬顶：倍率 != 1 时一份配方可能要几十页，到 MAX_PAGES 还装不下就整份失败（与超容量同类）；
		// 倍率为 1 时这条上限本来就在，所以口径逐字不变。
		final int pageCap = ArcaneExtraInventory.MAX_PAGES;

		// 合并后种类数超过总容量必然装不下，先做这条最便宜的判据（按页数上限算，不是按一页 20 格）
		if (ArcaneExtraInventory.pagesNeeded(merged.size()) > pageCap) return null;

		ItemStack[] result = new ItemStack[storage.length];
		for (int i = 0; i < result.length; i++)
			result[i] = storage[i] == null ? null : storage[i].copy();

		for (ItemStack unit : merged) {
			int remaining = unit.stackSize;
			int max = unit.getMaxStackSize();

			// 第一遍：并入已有同种格，单格不超过该物品自己的组上限（绝不写死 64）
			for (int i = 0; i < result.length && remaining > 0; i++) {
				ItemStack slot = result[i];
				if (slot == null || !ItemHelper.areItemStacksEqual(slot, unit)) continue;
				int space = max - slot.stackSize;
				if (space <= 0) continue;
				int put = Math.min(space, remaining);
				slot.stackSize += put;
				remaining -= put;
			}

			// 第二遍：剩下的依次填空格，一格最多一组；现有页放不下了就补一页（种类多、或同种多组都靠这条）
			while (remaining > 0) {
				int empty = -1;
				for (int i = 0; i < result.length; i++) {
					if (result[i] == null) {
						empty = i;
						break;
					}
				}

				if (empty < 0) {
					// 到页数上限还装不下：此时 result 只是内部副本，存储区一格都没动
					if (result.length / ArcaneExtraInventory.STORAGE_COUNT >= pageCap) return null;
					result = Arrays.copyOf(result, result.length + ArcaneExtraInventory.STORAGE_COUNT);
					continue;
				}

				ItemStack placed = unit.copy();
				placed.stackSize = Math.min(max, remaining);
				result[empty] = placed;
				remaining -= placed.stackSize;
			}
		}

		// 恰好等于允许：EMC 正好付清是合法的一次填充
		if (cost > emc) return null;

		return new Plan(result, cost, takeTotal);
	}

	/**
	 * 背包优先的取料算术：返回与 available 等长的数组，元素是该槽该扣几件，总和 = min(required, 可用总量)。
	 * <p>
	 * 抽成纯 int[] 函数是为了能在裸 JVM 里钉住语义（{@code PeArcaneStorageFillTest}）：它不动传入的数组，
	 * 也不碰背包，真正的扣除只有 pe$fill 会做 —— 客户端误扣背包就是幻觉性丢件。
	 */
	static int[] takeFrom(int[] available, int required) {
		int[] take = new int[available == null ? 0 : available.length];
		if (available == null || required <= 0) return take;

		int left = required;
		for (int i = 0; i < available.length && left > 0; i++) {
			int got = Math.min(left, Math.max(0, available[i]));
			if (got <= 0) continue;
			take[i] = got;
			left -= got;
		}
		return take;
	}

	/** takeFrom 的结果还缺几件（负数一律归 0：多取了不该反过来当成余额）。 */
	static int missingOf(int required, int[] take) {
		int got = 0;
		if (take != null) for (int n : take) if (n > 0) got += n;
		int missing = required - got;
		return missing > 0 ? missing : 0;
	}

	/** 一份填充的 EMC：单位价 × 缺额件数。背包补上的部分不计费，缺额为 0 时价格必然是 0。 */
	static double costOf(double unitEmc, int missing) {
		if (missing <= 0 || !(unitEmc > 0)) return 0;
		return unitEmc * missing;
	}

	// ---------- 倍率算术：与存储区填充、3x3 摆料共用的纯函数 ----------
	// 放在这里而不是 ArcaneTransmutationContainer：那个类在裸 JVM 里静态初始化就抛（见 #CONTAINER-17），
	// 放进去这些数字就再也测不到；cellCountFor 本来就是因为同一个理由留在这。

	/**
	 * 3x3 摆料倍率的<b>输入框产品上限</b>：这是玩家在界面上能填到的最大值，与「一组有多少件」无关。
	 * 一格实际能落多少由 {@code ItemStack#getMaxStackSize()} 决定（InfiniStack 一类模组下它可以是 1e9），
	 * 两件事不要混：倍率被夹到 64 不代表一格只放 64 件。
	 */
	public static final int CRAFT_MULTIPLIER_MAX = 64;
	/** 存储区填充的倍率上限：只是防溢出的硬顶，不是产品上限（16 页装不下会整份失败）。 */
	public static final int TRANSFER_MULTIPLIER_MAX = 1000000;

	/** 夹到 1..CRAFT_MULTIPLIER_MAX：空串/0/负数都按 1 处理。 */
	public static int clampCraftMultiplier(int requested) {
		if (requested < 1) return 1;
		return requested > CRAFT_MULTIPLIER_MAX ? CRAFT_MULTIPLIER_MAX : requested;
	}

	/** 夹到 1..TRANSFER_MULTIPLIER_MAX：同样把空串/0/负数按 1 处理。 */
	public static int clampTransferMultiplier(int requested) {
		if (requested < 1) return 1;
		return requested > TRANSFER_MULTIPLIER_MAX ? TRANSFER_MULTIPLIER_MAX : requested;
	}

	/**
	 * 数量 × 倍率，再夹到 stackLimit（一格物理上放得下的上限）。
	 * <p>
	 * 先乘后夹，乘法走 long：倍率放大后乘积溢出 int 会绕回成一个小数，那等于少收钱还少给料。
	 * 倍率为 1 时结果是 {@code min(amount, stackLimit)}，与未引入倍率前逐字一致。
	 */
	public static int scaled(int amount, int multiplier, int stackLimit) {
		if (amount <= 0) return 0;
		int mult = multiplier < 1 ? 1 : multiplier;
		int limit = stackLimit < 1 ? 1 : stackLimit;
		long product = (long) amount * mult;
		return product > limit ? limit : (int) product;
	}

	/**
	 * 流体量 → 流体单元物品件数：一律 {@code ceil(mB × 倍率 / 144)}。
	 * <p>
	 * 144 是熔融金属一个单元的量，气体一个单元是 1000mB —— 统一按 144 算只会多给不会少给，
	 * 少给会让配方匹配不上，多给只是多收 EMC。
	 * <p>
	 * public 是因为 {@code ArcaneTransmutationContainer.pe$fluidCell} 在上一层包里要复用它 ——
	 * GT 类引用只能待在那个带 {@code GT_PRESENT} 门卫的类里，算术留在这里才测得到。
	 */
	public static int cellCountFor(long milliBuckets, int multiplier) {
		if (milliBuckets <= 0) return 0;
		int mult = multiplier < 1 ? 1 : multiplier;
		// 倍率先乘进来，再「先除后补余数」：`(mB + 143) / 144` 在 milliBuckets 接近 Long.MAX_VALUE 时会溢出成负数
		long scaledMb = milliBuckets > Long.MAX_VALUE / mult ? Long.MAX_VALUE : milliBuckets * mult;
		long count = scaledMb / 144L + (scaledMb % 144L == 0L ? 0L : 1L);
		return count > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) count;
	}

	/** 倍率为 1 的折算：倍率未启用时所有既有调用点都走这条，口径与引入倍率前完全一致。 */
	public static int cellCountFor(long milliBuckets) {
		return cellCountFor(milliBuckets, 1);
	}

	/** 主背包各槽的可用件数镜像；空槽与坏栈一律记 0。 */
	private static int[] inventorySnapshot(ItemStack[] main) {
		int[] out = new int[main.length];
		for (int i = 0; i < main.length; i++) {
			ItemStack stack = main[i];
			out[i] = stack == null || stack.getItem() == null ? 0 : Math.max(0, stack.stackSize);
		}
		return out;
	}

	/**
	 * 该候选在背包里各槽的可用量。只认「与第一件命中的堆身份相同」的槽（通配符候选才会出现不同身份），
	 * 免得把 damage 或 NBT 不同的两堆混着扣进同一格。
	 */
	private static int[] availability(ItemStack[] main, int[] remaining, ItemStack target) {
		int[] out = new int[remaining.length];
		ItemStack identity = null;

		for (int i = 0; i < remaining.length; i++) {
			if (remaining[i] <= 0) continue;
			ItemStack inv = main[i];
			if (inv == null || inv.getItem() == null) continue;
			// 与本工程其它取料路径同口径（3x3 摆料的 takeFromInventory 也是它）
			if (!ArcaneTransmutationContainer.matchesStack(target, inv)) continue;
			if (identity == null) identity = inv;
			else if (!ItemHelper.areItemStacksEqual(identity, inv)) continue;
			out[i] = Math.min(remaining[i], inv.stackSize);
		}
		return out;
	}

	/**
	 * canFill 的签名里没有 extra，只能从玩家当前打开的容器现取存储区。客户端那侧的格位内容由槽位同步下发，
	 * 是界面上真正看到的那份（玩家数据里的副本不含存储区，见契约第 5 节）。
	 * 没开着转化桌就按空的一页算 —— 只可能更乐观（视作还能加页），不会把能填的页误判成不能填。
	 */
	private static ItemStack[] openStorage(EntityPlayer player) {
		if (player.openContainer instanceof ArcaneTransmutationContainer)
			return storageOf(((ArcaneTransmutationContainer) player.openContainer).arcaneExtra);
		return new ItemStack[ArcaneExtraInventory.STORAGE_COUNT];
	}

	/** 存储段全部页的只读视图；元素是容器里的活引用，plan 用之前一律 copy。 */
	private static ItemStack[] storageOf(ArcaneExtraInventory extra) {
		return extra.storage();
	}

	private static int indexOfSame(List<ItemStack> stacks, ItemStack target) {
		for (int i = 0; i < stacks.size(); i++) {
			if (ItemHelper.areItemStacksEqual(stacks.get(i), target)) return i;
		}
		return -1;
	}

	private PeArcaneStorageFill() {}
}
