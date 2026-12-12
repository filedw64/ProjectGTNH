package moze_intel.projecte.integration.gt;

import cpw.mods.fml.common.Loader;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTRecipe;
import moze_intel.projecte.emc.EMCMapper;
import moze_intel.projecte.emc.NormalizedSimpleStack;
import moze_intel.projecte.emc.collector.IMappingCollector;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 多产物配方的方程补救：用一次方程解出「唯一没有 EMC 的那个产物」。
 *
 * <p>覆盖两张配方表：板材切割机（{@link RecipeMaps#cutterRecipes}，晶圆/芯片那条线）与
 * Twist Space Technology 的深度化学扭曲仪（{@code GTCMRecipe.IntensifyChemicalDistorterRecipes}，
 * 两种高性能塑料各有唯一副产物）。TST 缺失时自动只保留切割机。</p>
 *
 * <p>为什么需要它：切割机里最要紧的一批配方都是「主产物 + 残渣粉」的双产出，例如
 * {@code CuttingRecipes} 的「硅锭 ×1 → 晶圆 ×16 + 多晶硅粉 ×4」。{@code GTMapper} 的
 * {@code out.size() != 1} 会把这类配方整条丢弃，于是<b>晶圆和芯片永远没有 EMC</b>。
 * ProjectE 的转换语法只有加法（「输出 ← 输入」），表达不了「减去副产物」，所以只能等求解
 * 结束后反过来解方程：{@code 主产物 = (Σ输入价 − Σ其它产物价) / 数量}。</p>
 *
 * <p>安全边界（任何一条不满足就跳过该配方，宁可不给值也不给错值）：</p>
 * <ul>
 *   <li>概率配方一律跳过——产出不确定，方程无意义。</li>
 *   <li>未知产物恰好一个；零个（都已知）或多个都不解。</li>
 *   <li>所有输入都必须已有价，否则方程左边也未知。</li>
 *   <li>未知产物不能同时是输入（自引用）。</li>
 *   <li>解出来必须 &gt; 0，否则跳过（负值意味着副产物比原料还贵，这是数据问题不是定价问题）。</li>
 * </ul>
 *
 * <p>写进去用的是 {@code setValueBefore}（冻结）：解出来的就是盈亏平衡价，按这个价买卖不赚不亏，
 * 因此不会造出套利链。</p>
 */
public final class PeCutterResidualHook implements EMCMapper.PostSolveHook {

	/** 由 {@code Integration} 在 GT 存在时调用；核心模块不认识这个类。 */
	public static void register() {
		EMCMapper.postSolveHooks.add(new PeCutterResidualHook());
	}

	@Override
	public int solve(IMappingCollector<NormalizedSimpleStack, Double> mapper, Map<NormalizedSimpleStack, Double> solved) {
		// 同一个未知产物可能出现在多条配方里（晶圆 1/2/3/4/5 级各一条），取最小成本那个
		Map<NormalizedSimpleStack, Double> best = new HashMap<>();

		// 1) 板材切割机：晶圆/芯片那条线（硅锭 -> 晶圆 + 多晶硅粉）
		scan(RecipeMaps.cutterRecipes, solved, best);
		// 2) TST 深度化学扭曲仪：两种高性能塑料的化扭配方各只有一个副产物，正是本规则的形状
		RecipeMap<?> tstDistorter = resolveTstDistorterMap();
		if (tstDistorter != null) scan(tstDistorter, solved, best);

		int added = 0;
		for (Map.Entry<NormalizedSimpleStack, Double> e : best.entrySet()) {
			mapper.setValueBefore(e.getKey(), e.getValue());
			added++;
		}
		return added;
	}

	private void scan(RecipeMap<?> map, Map<NormalizedSimpleStack, Double> solved,
		Map<NormalizedSimpleStack, Double> best) {
		for (GTRecipe recipe : map.getAllRecipes()) {
			if (recipe == null || hasChance(recipe)) continue;

			Map<NormalizedSimpleStack, Double> in = new HashMap<>();
			collectItems(recipe.mInputs, in);
			collectFluids(recipe.mFluidInputs, in);
			if (in.isEmpty()) continue;

			Map<NormalizedSimpleStack, Double> out = new HashMap<>();
			collectItems(recipe.mOutputs, out);
			collectFluids(recipe.mFluidOutputs, out);
			if (out.isEmpty()) continue;

			NormalizedSimpleStack unknown = null;
			double unknownAmount = 0;
			for (Map.Entry<NormalizedSimpleStack, Double> e : out.entrySet()) {
				if (hasValue(solved, e.getKey())) continue;
				if (unknown != null) { // 第二个未知产物：这条方程解不了
					unknown = null;
					break;
				}
				unknown = e.getKey();
				unknownAmount = e.getValue();
			}
			if (unknown == null || unknownAmount <= 0) continue;
			if (in.containsKey(unknown)) continue; // 自引用

			double inputCost = 0;
			boolean inputKnown = true;
			for (Map.Entry<NormalizedSimpleStack, Double> e : in.entrySet()) {
				Double v = solved.get(e.getKey());
				if (v == null || v <= 0) {
					inputKnown = false;
					break;
				}
				inputCost += v * e.getValue();
			}
			if (!inputKnown) continue;

			double otherOutputCost = 0;
			for (Map.Entry<NormalizedSimpleStack, Double> e : out.entrySet()) {
				if (e.getKey() == unknown) continue;
				otherOutputCost += solved.get(e.getKey()) * e.getValue();
			}

			double unit = (inputCost - otherOutputCost) / unknownAmount;
			if (unit <= 0) continue;

			Double prev = best.get(unknown);
			if (prev == null || unit < prev) best.put(unknown, unit);
		}

	}

	/**
	 * 反射取 TST 的深度化学扭曲仪表（{@code GTCMRecipe.IntensifyChemicalDistorterRecipes}）。
	 *
	 * <p>不能直接引用：本工程对 TST 零编译依赖（{@code dependencies.gradle} 里没有它），
	 * 所以走 {@code Class.forName} + {@code getField}。字段类型是 GT 自己的 {@link RecipeMap}，
	 * 因此转型安全。TST 未安装、字段改名、或类加载失败都只是「这张表不参与」，不影响切割机那条。</p>
	 */
	private static RecipeMap<?> resolveTstDistorterMap() {
		if (!Loader.isModLoaded("TwistSpaceTechnology")) return null;
		try {
			Class<?> holder = Class.forName("com.Nxer.TwistSpaceTechnology.common.recipeMap.GTCMRecipe");
			Object map = holder.getField("IntensifyChemicalDistorterRecipes").get(null);
			return map instanceof RecipeMap<?> ? (RecipeMap<?>) map : null;
		} catch (Throwable t) {
			PELogger.logWarn("TST IntensifyChemicalDistorter recipe map unavailable: %s", t.toString());
			return null;
		}
	}

	private static boolean hasChance(GTRecipe recipe) {
		if (recipe.mChances == null) return false;
		for (int chance : recipe.mChances)
			if (chance != 10000) return true;
		return false;
	}

	private static boolean hasValue(Map<NormalizedSimpleStack, Double> solved, NormalizedSimpleStack nss) {
		Double v = solved.get(nss);
		return v != null && v > 0;
	}

	private static void collectItems(ItemStack[] stacks, Map<NormalizedSimpleStack, Double> into) {
		if (stacks == null) return;
		for (ItemStack stack : stacks) {
			if (stack == null || stack.stackSize <= 0) continue;
			NormalizedSimpleStack nss = NormalizedSimpleStack.forItem(stack);
			if (nss == null) continue;
			Double old = into.get(nss);
			into.put(nss, (old == null ? 0 : old) + stack.stackSize);
		}
	}

	private static void collectFluids(FluidStack[] stacks, Map<NormalizedSimpleStack, Double> into) {
		if (stacks == null) return;
		for (FluidStack stack : stacks) {
			if (stack == null || stack.amount <= 0) continue;
			NormalizedSimpleStack nss = NormalizedSimpleStack.forFluid(stack);
			if (nss == null) continue;
			Double old = into.get(nss);
			into.put(nss, (old == null ? 0 : old) + stack.amount);
		}
	}
}
