package moze_intel.projecte.integration.NEI;

import codechicken.nei.PositionedStack;
import codechicken.nei.api.IOverlayHandler;
import codechicken.nei.recipe.GuiOverlayButton.ItemOverlayState;
import codechicken.nei.recipe.IRecipeHandler;
import moze_intel.projecte.gameObjs.container.ArcaneTransmutationContainer;
import moze_intel.projecte.gameObjs.container.arcane.PeArcaneStorageFill;
import moze_intel.projecte.gameObjs.container.inventory.ArcaneExtraInventory;
import moze_intel.projecte.integration.helpers.GTItemHelper;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.ArcaneRecipeTransferPKT;
import moze_intel.projecte.network.packets.ArcaneStorageFillPKT;
import moze_intel.projecte.playerData.Transmutation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class NEIArcaneTransmutationHandler implements IOverlayHandler {

	// NEI 标准 3x3 合成网格原点与格宽
	private static final int GRID_X = 25;
	private static final int GRID_Y = 6;
	private static final int CELL = 18;
	private static final int SLOTS = 9;
	private static final int MAX_CANDIDATES = 8;

	@Override
	public void overlayRecipe(GuiContainer firstGui, IRecipeHandler recipe, int recipeIndex, boolean maxTransfer) {
		// maxTransfer 一律忽略：只填一份配方，不做 shift 批量填充
		EntityPlayer player = Minecraft.getMinecraft().thePlayer;
		if (player == null) return;

		List<PositionedStack> ingredients = recipe.getIngredientStacks(recipeIndex);
		if (ingredients == null || ingredients.isEmpty()) return;

		// 3x3 合成页：填左侧合成网格（判据与发包沿用原路径，只是挪进方法，好让「该页不适用」有个返回值）。
		// 按住 Ctrl 时这一页不走合成网格，改走下面的存储区填充：整份料按转移倍率换进存储区，
		// 不必占着 9 个只放得下一组的格子。松手回到原路径。
		if (!GuiScreen.isCtrlKeyDown()) {
			List<List<ItemStack>> grid = craftingGridSlots(player, ingredients);
			if (grid != null) {
				PacketHandler.sendToServer(new ArcaneRecipeTransferPKT(grid));
				return;
			}
		}

		// 其余配方页（熔炉 / 燃料 / 酿造 / GT 机器页，以及 getOverlayIdentifier 返回 null 的页）没有 3x3 网格可填：
		// 改成用 EMC 把原料换进存储区。包里只有候选表，最终挑哪一件由服务端按同一条判据重新决定。
		List<List<ItemStack>> storage = storageSlots(player, ingredients);
		if (storage == null) return;

		PacketHandler.sendToServer(new ArcaneStorageFillPKT(storage));
	}

	/**
	 * 该页是不是标准 3x3 合成页：判据与 {@link #craftingGridSlots} 完全相同（整页坐标都落在标准网格上），
	 * 只是不建候选表 —— 预览每帧都要问一次，不必为判一个布尔付整页候选的开销。
	 */
	private static boolean isCraftingGridPage(List<PositionedStack> ingredients) {
		if (ingredients == null || ingredients.isEmpty()) return false;

		for (PositionedStack positioned : ingredients) {
			if (positioned == null) return false;
			int col = positioned.relx - GRID_X;
			int row = positioned.rely - GRID_Y;
			if (col % CELL != 0 || row % CELL != 0) return false;
			col /= CELL;
			row /= CELL;
			if (col < 0 || col >= 3 || row < 0 || row >= 3) return false;
		}
		return true;
	}

	/**
	 * 把整页配料摆到 3x3 网格坐标上；只要有一格不是标准网格坐标就返回 null（该页不是 3x3 合成页）。
	 * 方法体原本是 overlayRecipe 的前半段，逐行未改，只有失败分支从 {@code return} 变成 {@code return null}。
	 */
	private static List<List<ItemStack>> craftingGridSlots(EntityPlayer player, List<PositionedStack> ingredients) {
		List<List<ItemStack>> slots = new ArrayList<>();
		for (int i = 0; i < SLOTS; i++)
			slots.add(new ArrayList<ItemStack>());

		Set<String> knowledgeIndex = ArcaneTransmutationContainer.knowledgeIndexOf(player);

		for (PositionedStack positioned : ingredients) {
			if (positioned == null) return null;

			int col = positioned.relx - GRID_X;
			int row = positioned.rely - GRID_Y;
			// 任一格不是标准网格坐标，整包不发，绝不灌错料
			if (col % CELL != 0 || row % CELL != 0) return null;

			col /= CELL;
			row /= CELL;
			if (col < 0 || col >= 3 || row < 0 || row >= 3) return null;
			if (positioned.items == null || positioned.items.length == 0) return null;

			appendCandidates(player, knowledgeIndex, positioned.items, requiredOf(positioned.items), slots.get(row * 3 + col));
		}

		return slots;
	}

	/**
	 * 存储区路径的候选表：外层一格一项，最多 {@link ArcaneExtraInventory#STORAGE_COUNT} 项（包载荷也只有这么多格）。
	 * 一格给不出候选时<b>照常留一行空表</b>，不再整页放弃：服务端 {@code PeArcaneStorageFill.plan()} 遇到
	 * 空的候选行本来就是「这一格留空、其余照填」，而载荷是固定 20 行
	 * （{@code ArcaneStorageFillPKT} 两边都会补齐），空行表达的就是「这一格没有可填的候选」而不是「这一格失败」。
	 * 旧写法（空候选即 {@code return null}）会让「一半配料已学」和「配方里有流体」的页干脆不发包，
	 * 服务端那份更宽松的口径永远收不到包 —— 实机就表现为一键填充完全没反应。
	 */
	private static List<List<ItemStack>> storageSlots(EntityPlayer player, List<PositionedStack> ingredients) {
		// 超过包能表达的行数就没法整份下发，多出来的丢掉等于发半份，所以直接视为该页不支持
		if (ingredients.size() > ArcaneExtraInventory.STORAGE_COUNT) return null;

		Set<String> knowledgeIndex = null;
		List<List<ItemStack>> slots = new ArrayList<>();

		for (PositionedStack positioned : ingredients) {
			if (positioned == null) return null;
			if (positioned.items == null || positioned.items.length == 0) return null;

			// 知识库索引按需只建一次：整页都用背包里的料时就不必付这份开销
			if (knowledgeIndex == null) knowledgeIndex = ArcaneTransmutationContainer.knowledgeIndexOf(player);

			// 候选取舍沿用 3x3 路径的同一套（背包里有的优先，再按 EMC 升序补），服务端只会重挑，不会采信这里的结论
			List<ItemStack> candidates = new ArrayList<>();
			appendCandidates(player, knowledgeIndex, positioned.items, requiredOf(positioned.items), candidates);
			// 空候选也入列：一格挑不出东西只是这一格留空，不构成「整页不支持」。
			// 判据挪到服务端（plan() 遇到空的候选行直接跳过），客户端只提供候选、不做权威判定。
			slots.add(candidates);
		}

		return slots.isEmpty() ? null : slots;
	}

	@Override
	public List<ItemOverlayState> presenceOverlay(GuiContainer firstGui, IRecipeHandler recipe, int recipeIndex) {
		EntityPlayer player = Minecraft.getMinecraft().thePlayer;
		if (player == null) return IOverlayHandler.super.presenceOverlay(firstGui, recipe, recipeIndex);

		// 打开奥数转化平板时 EMC 的权威值在容器里，其余情况退回玩家数据
		ArcaneTransmutationContainer container = firstGui.inventorySlots instanceof ArcaneTransmutationContainer
			? (ArcaneTransmutationContainer) firstGui.inventorySlots : null;
		double[] emcBudget = { container != null ? container.transmutationInventory.emc : Transmutation.getEmc(player) };

		// 预览的件数必须与服务端结算同口径：3x3 页吃合成倍率、其余页吃转移倍率。
		// 不同口径的后果很具体：倍率 > 1 时预览按「一份」算钱、服务端按「倍率份」收，玩家看到绿勾却点了没反应。
		List<PositionedStack> pageIngredients = recipe.getIngredientStacks(recipeIndex);
		boolean gridPage = isCraftingGridPage(pageIngredients);
		int multiplier = container == null ? 1 : (gridPage ? container.pe$craftMultiplier() : container.pe$transferMultiplier());

		// 背包镜像：所有模拟都在副本上做，模拟成功才提交
		List<ItemStack> invMirror = new ArrayList<>();
		for (ItemStack stack : player.inventory.mainInventory) {
			if (stack != null && stack.stackSize > 0)
				invMirror.add(stack.copy());
		}

		// 预览每帧都会走一遍：知识库索引惰性构建，只有真要用 EMC 补料时才付 O(知识库) 的代价
		@SuppressWarnings("unchecked")
		Set<String>[] knowledgeIndex = new Set[1];
		List<ItemOverlayState> states = new ArrayList<>();
		for (PositionedStack positioned : pageIngredients) {
			// slot 为 null 的 ItemOverlayState 会让 NEI 的 draw() 读 relx/rely 时 NPE，遇到就整只交回默认实现
			if (positioned == null) return IOverlayHandler.super.presenceOverlay(firstGui, recipe, recipeIndex);

			if (positioned.items == null || positioned.items.length == 0) {
				states.add(new ItemOverlayState(positioned, false));
				continue;
			}

			int required = requiredOf(positioned.items);
			boolean present = false;
			for (ItemStack candidate : positioned.items) {
				if (candidate == null || present) continue;
				// 候选是 GT 流体展示物品时先折成等量的流体单元物品再判：展示物品本身不在背包、没有 EMC 也没有
				// 知识条目，直接 consume 必然判红叉，而服务端恰恰是折成单元物品之后才结算的，那样预览与填充
				// 口径不一致。折算不出来（无 GT / 查不到材质 / 量 <= 0）就是填不进去 —— present 保持 false，
				// pe$fluidCell 对缺 GT 返回 null 而不抛异常。
				ItemStack target = candidate;
				int need = required;
				if (GTItemHelper.isGTfluidDisplay(candidate)) {
					// 流体件数先按倍率折算（ceil(mB×倍率/144)），不受配方栈大小影响
					target = ArcaneTransmutationContainer.pe$fluidCell(candidate, multiplier);
					if (target == null || target.getItem() == null) continue;
					need = Math.max(1, target.stackSize);
				}
				else {
					// 3x3 一格只放得下一组，存储区则只受页数上限约束 —— 与服务端两条路径各自的夹紧点一致
					need = PeArcaneStorageFill.scaled(required, multiplier,
						gridPage ? target.getMaxStackSize() : Integer.MAX_VALUE);
				}
				// consume 自己负责失败回滚，成功才保留扣除结果，不再每候选复制整份背包
				double[] budget = { emcBudget[0] };
				if (consume(player, knowledgeIndex, invMirror, budget, target, need)) {
					emcBudget[0] = budget[0];
					present = true;
				}
			}
			states.add(new ItemOverlayState(positioned, present));
		}
		return states;
	}

	/**
	 * 背包里有的优先（保持 NEI 给出的候选顺序），再用「已解锁知识 + EMC 价值 > 0」按 EMC 升序补齐。
	 * GT 流体展示物品不参与这两道判据，直接入列（见方法内的说明）。
	 */
	private static void appendCandidates(EntityPlayer player, Set<String> knowledgeIndex, ItemStack[] items, int required, List<ItemStack> out) {
		for (ItemStack item : items) {
			if (out.size() >= MAX_CANDIDATES) return;
			if (item == null || containsItem(out, item)) continue;
			// GT 流体配料在 NEI 里是展示物品（gregtech:gt.GregTech_FluidDisplay）：它既不会出现在背包、也没有
			// EMC 与知识条目，下面两道判据必然把它筛掉 —— 整格于是没有候选，服务端那份「折成流体单元再结算」的
			// 逻辑永远收不到这一行。所以流体展示物品在这里无条件收下（只仍受 MAX_CANDIDATES 与去重约束），
			// 能不能折成单元物品、需要多少件、EMC 够不够，全部由服务端重挑时自己判（客户端仍然不做权威判定）。
			if (GTItemHelper.isGTfluidDisplay(item)) {
				out.add(withSize(item, required));
				continue;
			}
			if (!hasInInventory(player, item)) continue;
			out.add(withSize(item, required));
		}

		List<ItemStack> creatable = new ArrayList<>();
		for (ItemStack item : items) {
			if (item == null || containsItem(out, item) || containsItem(creatable, item)) continue;
			if (ArcaneTransmutationContainer.isCreatableFromEmc(knowledgeIndex, item))
				creatable.add(item);
		}
		creatable.sort((a, b) -> Double.compare(ArcaneTransmutationContainer.emcValueOf(a), ArcaneTransmutationContainer.emcValueOf(b)));

		for (ItemStack item : creatable) {
			if (out.size() >= MAX_CANDIDATES) return;
			out.add(withSize(item, required));
		}
	}

	/**
	 * 与服务端 fillRecipe 同口径：背包能凑满就只用背包；凑不满则这笔取料整笔退回，
	 * 改由 EMC 全额支付（服务端第一遍取不满时也是整笔退回背包、第二遍按全额扣 EMC）。
	 * 失败时自行回滚，成功才把扣除结果留在 inv 上。
	 */
	private static boolean consume(EntityPlayer player, Set<String>[] knowledgeIndex, List<ItemStack> inv,
		double[] emcBudget, ItemStack target, int required) {
		List<int[]> taken = new ArrayList<>(2);
		int collected = 0;
		for (int i = 0; i < inv.size() && collected < required; i++) {
			ItemStack stack = inv.get(i);
			if (stack == null || stack.stackSize <= 0 || !ArcaneTransmutationContainer.matchesStack(target, stack)) continue;
			int take = Math.min(required - collected, stack.stackSize);
			stack.stackSize -= take;
			taken.add(new int[] { i, take });
			collected += take;
		}
		if (collected >= required) return true;

		restore(inv, taken);
		if (knowledgeIndex[0] == null)
			knowledgeIndex[0] = ArcaneTransmutationContainer.knowledgeIndexOf(player);
		if (!ArcaneTransmutationContainer.isCreatableFromEmc(knowledgeIndex[0], target)) return false;

		double cost = ArcaneTransmutationContainer.emcValueOf(target) * required;
		if (cost > emcBudget[0]) return false;

		emcBudget[0] -= cost;
		return true;
	}

	private static void restore(List<ItemStack> inv, List<int[]> taken) {
		for (int i = taken.size() - 1; i >= 0; i--) {
			int[] entry = taken.get(i);
			inv.get(entry[0]).stackSize += entry[1];
		}
	}

	private static int requiredOf(ItemStack[] items) {
		for (ItemStack stack : items) {
			if (stack != null) return Math.max(1, Math.min(stack.stackSize, stack.getMaxStackSize()));
		}
		return 1;
	}

	private static boolean hasInInventory(EntityPlayer player, ItemStack target) {
		for (ItemStack stack : player.inventory.mainInventory) {
			if (stack != null && stack.stackSize > 0 && ArcaneTransmutationContainer.matchesStack(target, stack))
				return true;
		}
		return false;
	}

	private static boolean containsItem(List<ItemStack> list, ItemStack stack) {
		for (ItemStack other : list) {
			if (other.getItem() == stack.getItem() && other.getItemDamage() == stack.getItemDamage()
				&& ItemStack.areItemStackTagsEqual(other, stack))
				return true;
		}
		return false;
	}

	private static ItemStack withSize(ItemStack stack, int size) {
		ItemStack copy = stack.copy();
		copy.stackSize = Math.max(1, Math.min(size, copy.getMaxStackSize()));
		return copy;
	}

}
