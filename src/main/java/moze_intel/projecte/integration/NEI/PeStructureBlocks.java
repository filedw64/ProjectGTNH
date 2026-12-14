package moze_intel.projecte.integration.NEI;

import cpw.mods.fml.common.Loader;
import gregtech.api.GregTechAPI;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 结构 → 「方块 × 数量」的聚合：把 blockrenderer6343 已经算好的那张「结构位置 → 结构元素」表翻译成
 * 存储区填充要的那份候选表（{@code List<List<ItemStack>>}，与 {@code PeArcaneStorageFill.pe$fill} 同形）。
 *
 * <h2>为什么不是自己扫一遍结构</h2>
 * 「结构需要哪些方块」只有读 {@code IConstructable} 的结构定义才知道，而扫结构要求一个 {@code blockExists}
 * 恒为真的假世界、一个假玩家、以及一条 GT 的 survivalConstruct 循环 —— blockrenderer 自己在
 * {@code GuiMultiblockHandler.initializeSceneRenderer} 里已经完整做过一次：开
 * {@code StructureLibAPI.enableInstrument("blockrenderer6343")}、清表、{@code placeMultiblock}、关仪表，
 * 每个被访问到的结构位置都往 {@code structureElementMap}（键 = 打包坐标）里写一条「位置 → 元素」。
 * 那个页面开着的时候这张表就是当前结构的现成结果，本类只读它，不重建。
 *
 * <h2>数量口径：一个结构位置一件</h2>
 * 表是<b>按位置</b>建的（键是坐标），所以「同一种方块出现几次」= 表里有几个位置解析到它 —— 天然就是
 * 「每个结构位置一件」，不依赖任何「consumer 是逐方块还是逐种类回调」的猜测。
 *
 * <h2>软依赖</h2>
 * blockrenderer6343 不在构建里（{@code dependencies.gradle} 没有它，真实 jar 只有整合包提供），因此
 * 这个类对它的每一个引用都是 {@code Class.forName}/{@code getDeclaredField} 的字符串，编译期不需要那个 jar；
 * 拿不到就返回 null，绝不抛到调用方。GT 的两个类型只出现在 {@link #isFunctionalBlockUncached} 里，
 * 而它只在 {@code Loader.isModLoaded("gregtech")} 为真时被调用。
 */
public final class PeStructureBlocks {

	/** 载荷行上限，与 {@code ArcaneStructureFillPKT.MAX_SLOTS} 同值：超过了整份放弃，绝不截断。 */
	public static final int MAX_ROWS = 128;

	/** 一行里的候选上限：同一个位置可能有多个可接受身份（分级外壳的各 tier、矿物词典变体）。 */
	public static final int MAX_CANDIDATES = 8;

	/** 单行最多几件：{@code PeArcaneStorageFill.plan} 会把候选的 stackSize 夹到该物品自己的组上限，超过 64 的部分由本类拆行带走。 */
	private static final int MAX_PER_ROW = 64;

	private static final String CLS_MULTIBLOCK_HANDLER = "blockrenderer6343.integration.nei.MultiblockHandler";
	private static final String CLS_GUI_HANDLER = "blockrenderer6343.integration.nei.GuiMultiblockHandler";
	private static final String CLS_STRUCTURE_HACKS = "blockrenderer6343.integration.nei.StructureHacks";

	private static final boolean BR = Loader.isModLoaded("blockrenderer6343");
	private static final boolean SL = Loader.isModLoaded("structurelib");
	private static final boolean GT = Loader.isModLoaded("gregtech");

	private static final ItemStack[] EMPTY = new ItemStack[0];

	/** 反射失败只记一次日志：这个类会被 GUI 线程反复调用，刷屏比丢一条调试信息更坏。 */
	private static boolean warned;

	private static Method stacksForElement;

	// ------------------------------------------------------------------ 入口

	/**
	 * 当前页的结构 → 候选表；拿不到结构、一个方块都解析不出来、或行数超过 {@link #MAX_ROWS} 时返回 null
	 * （调用方据此什么都不做，而不是发一份半截的载荷）。
	 */
	public static List<List<ItemStack>> collect(Object handler, int recipeIndex) {
		// structurelib 的门卫在这里：只有这个入口会真的加载 StructureHacks（它的签名里是 structurelib 的类型），
		// 而「按类名反射」本身不需要那个 jar —— 门卫是为了「缺 structurelib 时整条不生效」而不是为了编译
		if (!BR || !SL || handler == null || recipeIndex < 0) return null;

		Object constructable = constructableAt(handler, recipeIndex);
		if (constructable == null) return null;

		Map<?, ?> positions = structureElementMap();
		if (positions == null || positions.isEmpty()) return null;

		Method resolve = stacksForElement();
		if (resolve == null) return null;

		// 分级元素（ofBlocksTiered 那一类）要靠这份 tier 数据才知道各 tier 的方块，见 StructureHacks.extractTieredBlocks
		Object tierData = constructableData(handler);

		List<String> positionKeys = new ArrayList<>(positions.size());
		Map<String, List<ItemStack>> candidatesOf = new LinkedHashMap<>();

		for (Map.Entry<?, ?> entry : positions.entrySet()) {
			ItemStack[] candidates = candidatesAt(resolve, constructable, entry.getValue(), tierData);
			// 空气、错误占位这类元素没有方块身份（StructureHacks.SKIP_ELEMENTS），这一位置不进表
			if (candidates.length == 0) continue;
			// 仓室、总线、总成、消声器、维护仓与控制器是多方块的功能件，不是要备的料
			if (isFunctionalBlock(candidates[0])) continue;

			String key = candidateKey(candidates);
			if (key.length() == 0) continue;
			if (!candidatesOf.containsKey(key)) candidatesOf.put(key, asList(candidates));
			positionKeys.add(key);
		}

		return buildRows(positionKeys, candidatesOf);
	}

	/** 该页的结构身份（{@code IConstructable}）；反射失败、越界、该位置为空一律 null。 */
	public static Object constructableAt(Object handler, int recipeIndex) {
		if (!BR || handler == null || recipeIndex < 0) return null;

		Field field = field(CLS_MULTIBLOCK_HANDLER, "currentMultiblocks");
		if (field == null) return null;

		try {
			Object value = field.get(handler);
			if (!(value instanceof Object[])) return null;
			Object[] multiblocks = (Object[]) value;
			return recipeIndex < multiblocks.length ? multiblocks[recipeIndex] : null;
		} catch (Throwable t) {
			warnOnce("read currentMultiblocks", t);
			return null;
		}
	}

	/** handler 是不是 blockrenderer 的多方块页 handler（按类名判，不引它的类型）。 */
	public static boolean isMultiblockHandler(Object handler) {
		if (!BR || handler == null) return false;
		Class<?> type = clazz(CLS_MULTIBLOCK_HANDLER);
		return type != null && type.isInstance(handler);
	}

	// ------------------------------------------------------------------ 纯算术（不碰 ItemStack，可在裸 JVM 里钉住）

	/**
	 * 结构位置 → 方块键，一个位置一条：折成「键 → 数量」并保持首次出现的顺序。
	 * 数量就是「有多少个结构位置解析到了它」，即每个位置一件。
	 */
	static LinkedHashMap<String, Integer> countByKey(List<String> positionKeys) {
		LinkedHashMap<String, Integer> counts = new LinkedHashMap<>();
		if (positionKeys == null) return counts;

		for (String key : positionKeys) {
			if (key == null) continue;
			Integer had = counts.get(key);
			counts.put(key, Integer.valueOf(had == null ? 1 : had.intValue() + 1));
		}
		return counts;
	}

	/** 一个 count 要拆成几行：每行最多 perRow 件；0 件或非法下界时 0 行。 */
	static int rowsFor(int count, int perRow) {
		if (count <= 0 || perRow <= 0) return 0;
		return count / perRow + (count % perRow == 0 ? 0 : 1);
	}

	// ------------------------------------------------------------------ 组装

	private static List<List<ItemStack>> buildRows(List<String> positionKeys, Map<String, List<ItemStack>> candidatesOf) {
		LinkedHashMap<String, Integer> counts = countByKey(positionKeys);
		if (counts.isEmpty()) return null;

		// 先算总行数再动手：超过上限整份放弃 —— 截断会让玩家备一半料，比什么都不做更坏
		int total = 0;
		for (Map.Entry<String, Integer> entry : counts.entrySet()) {
			total += rowsFor(entry.getValue().intValue(), perRowOf(candidatesOf.get(entry.getKey())));
		}
		if (total > MAX_ROWS) {
			PELogger.logDebug("PE structure fill: %d rows over the %d cap, giving up", Integer.valueOf(total), Integer.valueOf(MAX_ROWS));
			return null;
		}

		List<List<ItemStack>> rows = new ArrayList<>(total);
		for (Map.Entry<String, Integer> entry : counts.entrySet()) {
			List<ItemStack> candidates = candidatesOf.get(entry.getKey());
			if (candidates == null || candidates.isEmpty()) continue;

			int perRow = perRowOf(candidates);
			int left = entry.getValue().intValue();
			while (left > 0) {
				int put = Math.min(perRow, left);
				List<ItemStack> row = new ArrayList<>(candidates.size());
				for (ItemStack candidate : candidates) {
					ItemStack copy = candidate.copy();
					copy.stackSize = put;
					row.add(copy);
				}
				rows.add(row);
				left -= put;
			}
		}
		return rows.isEmpty() ? null : rows;
	}

	/** 每行能放几件：候选自己的组上限与 64 取小（不同候选组上限不同，按第一件算）。 */
	private static int perRowOf(List<ItemStack> candidates) {
		if (candidates == null || candidates.isEmpty()) return MAX_PER_ROW;
		ItemStack first = candidates.get(0);
		if (first == null || first.getItem() == null) return MAX_PER_ROW;
		return Math.max(1, Math.min(MAX_PER_ROW, first.getMaxStackSize()));
	}

	/** 一个位置的可接受身份 → 排序去重后的键串，用来判「两个位置要的是不是同一批候选」。 */
	private static String candidateKey(ItemStack[] candidates) {
		List<String> keys = new ArrayList<>(candidates.length);
		for (ItemStack candidate : candidates) {
			String key = keyOf(candidate);
			if (key != null && !keys.contains(key)) keys.add(key);
		}
		// 顺序无关：同一位置的候选列表只是排列不同时要并成一类
		Collections.sort(keys);

		StringBuilder builder = new StringBuilder();
		for (String key : keys) {
			if (builder.length() > 0) builder.append('\u0001');
			builder.append(key);
		}
		return builder.toString();
	}

	/** 方块身份：注册名 + 损伤值。NBT 不进键 —— 结构里的料按种类备，NBT 差异由 pe$fill 的 cleanForEmc 归一。 */
	private static String keyOf(ItemStack stack) {
		if (stack == null || stack.getItem() == null) return null;
		Item item = stack.getItem();
		String name;
		try {
			name = Item.itemRegistry.getNameForObject(item);
		} catch (Throwable t) {
			// 注册表还没建好（理论上不会走到这里）：退回类名，至少还能区分种类
			name = null;
		}
		if (name == null) name = item.getClass().getName();
		return name + '@' + stack.getItemDamage();
	}

	private static List<ItemStack> asList(ItemStack[] stacks) {
		List<ItemStack> list = new ArrayList<>(stacks.length);
		for (ItemStack stack : stacks) list.add(stack);
		return list;
	}

	// ------------------------------------------------------------------ 仓室过滤

	/** GT 的功能件（仓/总线/总成/消声器/维护仓/控制器）不该出现在备料表里。 */
	public static boolean isFunctionalBlock(ItemStack stack) {
		if (!GT) return false;
		try {
			return isFunctionalBlockUncached(stack);
		} catch (Throwable t) {
			// 缺 GT 的类、GT 还没注册完都会到这里：判不了就不排除，让 pe$fill 自己按「有没有 EMC」兜
			return false;
		}
	}

	private static boolean isFunctionalBlockUncached(ItemStack stack) {
		if (stack == null || stack.getItem() == null) return false;

		// 只对 GT 的机器方块判：拿别的方块的损伤值去查 METATILEENTITIES 会读到不相干的条目
		Block machines = GregTechAPI.sBlockMachines;
		if (machines == null) return false;
		if (stack.getItem() != Item.getItemFromBlock(machines)) return false;

		int damage = stack.getItemDamage();
		Object[] meta = GregTechAPI.METATILEENTITIES;
		if (meta == null || damage < 0 || damage >= meta.length) return false;

		Object entity = meta[damage];
		return entity instanceof MTEHatch || entity instanceof MTEMultiBlockBase;
	}

	// ------------------------------------------------------------------ 反射底座

	/** 一个位置的可接受身份；一个都拿不到时返回空数组（该位置不进表）。 */
	private static ItemStack[] candidatesAt(Method resolve, Object constructable, Object element, Object tierData) {
		if (element == null) return EMPTY;
		try {
			Object stacks = resolve.invoke(null, constructable, element, tierData);
			if (!(stacks instanceof Iterable)) return EMPTY;

			List<ItemStack> out = new ArrayList<>();
			for (Object stack : (Iterable<?>) stacks) {
				if (!(stack instanceof ItemStack)) continue;
				ItemStack cast = (ItemStack) stack;
				// 与 StructureHacks.isSafeStack 同一判据：拿到手但不是物品的一律丢
				if (cast.getItem() == null) continue;
				out.add(cast);
				if (out.size() >= MAX_CANDIDATES) break;
			}
			return out.isEmpty() ? EMPTY : out.toArray(new ItemStack[0]);
		} catch (Throwable t) {
			// 单个元素解析失败只丢这一个位置，不能让整页按钮失效
			return EMPTY;
		}
	}

	private static Map<?, ?> structureElementMap() {
		Field field = field(CLS_GUI_HANDLER, "structureElementMap");
		if (field == null) return null;
		try {
			Object value = field.get(null);
			return value instanceof Map ? (Map<?, ?>) value : null;
		} catch (Throwable t) {
			warnOnce("read structureElementMap", t);
			return null;
		}
	}

	/** 页面自己那份 tier 数据（分级元素的方块要靠它）；拿不到就当 null —— 非分级元素不读它。 */
	private static Object constructableData(Object handler) {
		Field gui = field(CLS_MULTIBLOCK_HANDLER, "guiHandler");
		if (gui == null) return null;
		try {
			Object guiHandler = gui.get(handler);
			if (guiHandler == null) return null;
			Field data = field(CLS_GUI_HANDLER, "constructableData");
			return data == null ? null : data.get(guiHandler);
		} catch (Throwable t) {
			return null;
		}
	}

	/** {@code StructureHacks.getStacksForElement(T, IStructureElement<T>, ConstructableData)}：按名字 + 元数取，签名里没有我们的类型。 */
	private static Method stacksForElement() {
		if (stacksForElement != null) return stacksForElement;
		Class<?> hacks = clazz(CLS_STRUCTURE_HACKS);
		if (hacks == null) return null;

		try {
			for (Method method : hacks.getMethods()) {
				if (!"getStacksForElement".equals(method.getName())) continue;
				if (method.getParameterTypes().length != 3) continue;
				method.setAccessible(true);
				stacksForElement = method;
				return method;
			}
		} catch (Throwable t) {
			warnOnce("find StructureHacks.getStacksForElement", t);
		}
		return null;
	}

	private static Class<?> clazz(String name) {
		try {
			return Class.forName(name);
		} catch (Throwable t) {
			return null;
		}
	}

	/** 声明字段（含 protected）；找不到或拿不到访问权返回 null，绝不抛。 */
	private static Field field(String className, String fieldName) {
		Class<?> type = clazz(className);
		if (type == null) return null;
		try {
			Field field = type.getDeclaredField(fieldName);
			field.setAccessible(true);
			return field;
		} catch (Throwable t) {
			warnOnce("field " + className + '.' + fieldName, t);
			return null;
		}
	}

	private static void warnOnce(String what, Throwable t) {
		if (warned) return;
		warned = true;
		PELogger.logDebug("PE structure fill: cannot %s (%s)", what, t.toString());
	}

	private PeStructureBlocks() {}
}
