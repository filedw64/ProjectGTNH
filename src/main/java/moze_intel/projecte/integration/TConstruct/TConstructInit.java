package moze_intel.projecte.integration.TConstruct;

import java.util.ArrayList;
import java.util.List;

import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import tconstruct.library.TConstructRegistry;
import tconstruct.library.util.IPattern;
import tconstruct.smeltery.TinkerSmeltery;
import tconstruct.tools.TinkerTools;

import cpw.mods.fml.common.Loader;
import gregtech.api.enums.GTValues;
import gregtech.api.recipe.RecipeMaps;

/**
 * <b>匠魂集成：只做"把物质变成一种匠魂材料"，以及那个材料的特性。</b>
 *
 * <p><b>本类不注册任何流体、方块或桶。</b>曾经这里有一套熔融暗物质/红物质（流体 → 方块 → 桶 → 熔炼 → 浇铸），已经整套撤掉：
 * 那条链把两个原本简单的物品扯成了两套流体、六个贴图、四个桶，还得回答"哪种流体才算数"。现在物质件的产出只有一条路——
 * GT 压模机（见 {@code PeTiCParts}），匠魂这边只负责材料本身与它的特性。</p>
 *
 * <p><b>五步各自成败，一步倒下不带走的别步。</b>这个类曾经是一整段顺序代码，而 {@link moze_intel.projecte.integration.Integration}
 * 只在最外层捕获一次 {@code Throwable}——一次 {@code Smeltery.addMelting} 的 {@code IllegalArgumentException} 就把后面的
 * 浇铸与特性全部带走，现场表现是"匠魂里只多了一个材料，别的什么都没有"。现在每一步由 {@link #pe$step} 单独包住：失败的那一步
 * 打一行 WARN 加堆栈，其余步骤照常注册。</p>
 *
 * <p><b>材料 ID 是 256 / 257，而这意味着部件不在 NEI 的物品面板里。</b>部件的 meta 就是材料 ID，而 TiCon 的
 * {@code ToolPart#getSubItems} 硬编码 {@code for (int i = 0; i < 19; i++)}（外加 thaumcraft 的 31）：任何 ≥ 19 的材料都
 * 浇得出、装得上、配方页能看到，却不会出现在物品面板里。{@link #pe$registerNeiParts} 用 NEI 的
 * {@code setItemListEntries} 把默认枚举与这两个 meta 一起交回去，补上这一格。</p>
 */
public class TConstructInit {

	public static final int MAT_ID_DARK_MATTER = 256;
	public static final int MAT_ID_RED_MATTER = 257;

	/**
	 * 压模机配方的基准电压：LV 30 EU/t（照 Gregworks 面板上的"原始使用: 30EU/t(LV)"）。
	 *
	 * <p><b>时长按部件价格算，不用耐久。</b>TGregworks 的 {@code addGregTechPartRecipes} 里那条
	 * {@code duration(80 + m.mDurability * price)} 是<b>挤出机</b>的公式，套到物质上会得到上千万 tick——因为物质的 GT 耐久
	 * 本身就是千万级（见 {@link #GT_DURABILITY_DARK}）。它自己的"匠魂部件压模"表里大型护手（price 3）是 8 tick，说明那张表
	 * 是短配方。拟合：{@code duration = 2 + 2 * price} 在 price 3 处正好给出 8 tick，price 1（手柄）给 4 tick。</p>
	 */
	private static final long PRESS_EUT = 30L;

	/**
	 * <b>两种物质的 GT 侧耐久，由 TiCon 耐久按 ×400/3 换算而来。</b>换算取自实测的四个材料：
	 * 富集硅岩合金 852→113,600、调律源金 11,796,480→1,572,864,000 两处精确为 ×400/3，二硅化钼 287→38,300 为 ×133.45
	 * （GT 侧取整），大马士革钢 1,500→128,000 是 ×256/3 的离群值（它的 GT 耐久单独定，不参与拟合）。
	 * 记在这里是给它将来的用途（工具/材料登记、tooltip）留一个数，避免再算一遍。
	 */
	public static final long GT_DURABILITY_DARK = 76800L * 400L / 3L;
	public static final long GT_DURABILITY_RED = 78643200L * 400L / 3L;

	public static void init() {
		// 1) 匠魂材料。参数: ID, 内部名, 本地化名, 挖掘等级, 耐久, 挖掘速度, 攻击力, 手柄系数, 强化槽, 碎石系数, 样式, 颜色
		pe$step("tool material", () -> {
			TConstructRegistry.addToolMaterial(MAT_ID_DARK_MATTER, "DarkMatter", "item.pe_matter_dark.name", 7, 76800, 1500, 20, 2.5f, 2, 0f, "", 0x2E004F);
			TConstructRegistry.addToolMaterial(MAT_ID_RED_MATTER, "RedMatter", "item.pe_matter_red.name", 10, 78643200, 2000, 23, 32.0f, 3, 0f, "", 0x990000);
			// 弓
			TConstructRegistry.addBowMaterial(MAT_ID_DARK_MATTER, 5, 2.0f);
			TConstructRegistry.addBowMaterial(MAT_ID_RED_MATTER, 2, 3.0f);
		});

		// 2) 特性。
		pe$step("traits", () -> {
			final TraitHandler traitHandler = new TraitHandler();
			TConstructRegistry.registerActiveToolMod(traitHandler);
			MinecraftForge.EVENT_BUS.register(traitHandler);
		});

		// 3) 部件：GT 压模机（formingPressRecipes）。形状照 TiCon / Gregworks 那张"匠魂部件压模"表：
		//    getPatternCost(铸模) 个材料 + 该铸模 → 1 个部件，2 tick / LV 30 EU/t，铸模不消耗。
		pe$step("forming press parts", TConstructInit::pe$registerFormingPress);

		// 4) NEI 物品面板。只在客户端且装了 NEI 时做，见 pe$registerNeiParts 的注释。
		if (Loader.isModLoaded("NotEnoughItems")) {
			pe$step("nei parts", TConstructInit::pe$registerNeiParts);
		}
	}

	/**
	 * <b>两种物质的每个部件都由 GT 压模机压出来：{@code cost} 个物质 + 该部件的铸模 → 1 个部件。</b>
	 *
	 * <p><b>为什么 cost 是 {@code getPatternCost}。</b>TiCon 的每个部件类型自带材料耗费（大型护手是 3、手柄是 1……），
	 * 铸模物品的 meta 就是部件序号，{@code (IPattern) TinkerSmeltery.metalPattern} 能直接报出这个数。原来用流体浇铸时
	 * 同一个数被换算成 {@code cost * 144 / 2} 毫升；改成物品之后它就是<b>物品个数</b>——"1 份物质 = 1 份材料"。</p>
	 *
	 * <p><b>铸模不消耗。</b>GT 的压模机把第二个物品当模具（Shape_* 那一套），只消耗第一个输入。这与图上"铸模 + 3 锭 →
	 * 1 护手"完全一致，也意味着玩家一种部件只需要一个铸模。</p>
	 */
	private static void pe$registerFormingPress() {
		for (int iter = 0; iter < TinkerTools.patternOutputs.length; iter++) {
			final Item part = TinkerTools.patternOutputs[iter];
			if (part == null) continue;
			final ItemStack cast = new ItemStack(TinkerSmeltery.metalPattern, 1, iter + 1);
			final int cost = ((IPattern) TinkerSmeltery.metalPattern).getPatternCost(cast);
			if (cost <= 0) continue;
			pe$addPressRecipe(new ItemStack(part, 1, MAT_ID_DARK_MATTER), cast, cost, 0);
			pe$addPressRecipe(new ItemStack(part, 1, MAT_ID_RED_MATTER), cast, cost, 1);
		}
	}

	/** 一条压模机配方；一条失败只丢这一条。时长按部件价格算，见 {@link #PRESS_EUT} 的注释。 */
	private static void pe$addPressRecipe(ItemStack output, ItemStack cast, int cost, int matterMeta) {
		try {
			GTValues.RA.stdBuilder()
				.itemInputs(new ItemStack(ObjHandler.matter, cost, matterMeta), cast)
				.itemOutputs(output)
				.duration(2 + 2 * cost)
				.eut(PRESS_EUT)
				.addTo(RecipeMaps.formingPressRecipes);
		} catch (Throwable t) {
			PELogger.logWarn("Could not add the forming press recipe for " + output.getUnlocalizedName() + ": " + t);
		}
	}

	/**
	 * <b>把两种物质的部件补进 NEI 的物品面板。</b>
	 *
	 * <p><b>为什么默认看不到。</b>部件的 meta 就是材料 ID（{@value #MAT_ID_DARK_MATTER} / {@value #MAT_ID_RED_MATTER}），而
	 * {@code tconstruct.tools.items.ToolPart#getSubItems} 是硬编码的 {@code for (int i = 0; i < 19; i++)}：ID ≥ 19 的材料
	 * 永远不会出现在物品面板里。</p>
	 *
	 * <p><b>为什么用 {@code setItemListEntries} 而不是 {@code addItemListEntry}。</b>NEI 的 {@code ItemList#getPermutations}
	 * 先取 {@code itemOverrides}，<b>只有它为空时</b>才调 {@code getSubItems}——{@code addItemListEntry} 是"替换"而不是
	 * "追加"。只补我们那两个 meta 会把所有原版材料的同名部件一并顶掉。所以先把 TiCon 自己的默认枚举收集起来（用 NEI 自己的
	 * 方式：{@code getSubItems(item, null, list)}），再加上我们的两个，整体交给 {@code setItemListEntries}。</p>
	 */
	private static void pe$registerNeiParts() {
		for (int iter = 0; iter < TinkerTools.patternOutputs.length; iter++) {
			final Item part = TinkerTools.patternOutputs[iter];
			if (part == null) continue;
			final List<ItemStack> variants = new ArrayList<>();
			part.getSubItems(part, null, variants);
			variants.add(new ItemStack(part, 1, MAT_ID_DARK_MATTER));
			variants.add(new ItemStack(part, 1, MAT_ID_RED_MATTER));
			codechicken.nei.api.API.setItemListEntries(part, variants);
		}
	}

	/** 跑一步；失败只打一行 WARN 加堆栈，不打断后面的步骤。 */
	private static void pe$step(String name, Runnable step) {
		try {
			step.run();
		} catch (Throwable t) {
			PELogger.logWarn("Tinkers' Construct integration: step '" + name + "' failed, the rest still runs");
			t.printStackTrace();
		}
	}
}
