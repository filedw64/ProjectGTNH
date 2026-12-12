package moze_intel.projecte.integration.NEI;

import codechicken.nei.api.API;
import cpw.mods.fml.common.Loader;
import moze_intel.projecte.gameObjs.gui.GUIArcaneTransmutation;
import moze_intel.projecte.integration.gt.PeStarCrushing;
import moze_intel.projecte.utils.PELogger;

import java.util.LinkedHashSet;
import java.util.Set;

public class NEIInit
{
	// NEI 内置的非 3x3 ident：熔炉、燃料、酿造。它们由 NEI 自己注册 positioner 给原版 GUI，
	// 我们只是把同名的 overlay handler 挂到自己的容器上（OverlayKey 用 guiClass == 精确匹配，互不影响）
	private static final String[] ARCANE_OVERLAY_OTHER_IDENTS = { "smelting", "fuel", "brewing" };

	public static void init()
	{
		API.registerRecipeHandler(new NEIWorldTransmuteHandler());
		API.registerUsageHandler(new NEIWorldTransmuteHandler());
		API.registerRecipeHandler(new NEIPhiloSmeltingHandler());
		API.registerUsageHandler(new NEIPhiloSmeltingHandler());
		API.registerRecipeHandler(new NEIKleinStarHandler());
		API.registerUsageHandler(new NEIKleinStarHandler());
		API.registerRecipeHandler(new NEIAlchBagHandler());
		API.registerUsageHandler(new NEIAlchBagHandler());

		// 秘典台的「来源」：贤者之石 → 任意有 EMC 的物品，一行一张，按被查看的物品现算。
		// 只注册 recipe 方向 —— usage 方向等于列出全部有 EMC 的物品，画不出来，合成链也不需要
		// （链要的是「这个东西从哪来」）。详见 NEIArcaneTableChainHandler 的类注释。
		API.registerRecipeHandler(new NEIArcaneTableChainHandler());

		// 注册奥数转化桌的 NEI ? 号自动填充功能
		API.registerGuiOverlayHandler(GUIArcaneTransmutation.class, new NEIArcaneTransmutationHandler(), "crafting");
		API.registerGuiOverlayHandler(GUIArcaneTransmutation.class, new NEIArcaneTransmutationHandler(), "crafting2x2");

		registerArcaneOverlayExtras();

		// 粉碎星辰：页面由 NEIStarCrushingHandler 手绘（一行一颗流星、产物按网格翻页），所以这里不再需要先建一张 GT 的
		// 私有配方表去等 NEI 的分类扫描 —— 那一页的表格前端会把一行产物排出窗口，并且在没有 EU 的仪式上打 EU 行。
		// 行数据在页面构建时从 MeteorRegistry.meteorList 现取，因此任何模组注册的流星都会自动出现在这一页，无需改代码。
		if (Loader.isModLoaded("gregtech") && Loader.isModLoaded("AWWayofTime"))
		{
			API.registerRecipeHandler(new NEIStarCrushingHandler());
			API.registerUsageHandler(new NEIStarCrushingHandler());
			// 仪式接管（Rituals.ritualMap 里的下落塔条目）仍然要尽早装：这一步比仓室的时钟更早，装不上会在下一次时钟重试。
			PeStarCrushing.pe$initNei();
		}

		// 工业转化桌的「非等价交换」分类页。判据与开桌、建端口是同一份（PeIndustrialTable#pe$enabled），所以缺 GT、缺 AE2、
		// 配置关掉这三种情形都不会多出一个页签。清单是全局的、随时会长，而 NEI 每次查询都新建 handler 重建 arecipes，
		// 所以页内直接读实时镜像即可，这里不需要任何刷新钩子。
		if (Loader.isModLoaded("gregtech") && Loader.isModLoaded("appliedenergistics2")
			&& moze_intel.projecte.integration.gt.PeIndustrialTable.pe$enabled())
		{
			API.registerRecipeHandler(new NEIIndustrialTransmutationHandler());
			API.registerUsageHandler(new NEIIndustrialTransmutationHandler());
		}
	}

	/**
	 * 让「+」出现在所有非 3x3 合成页上：熔炉/燃料/酿造用 NEI 内置 ident，GT 机器页用各自的配方类别 id，
	 * 没覆写 {@code getOverlayIdentifier()} 的页（TemplateRecipeHandler 默认返回 null）走 null 这一档。
	 * <p>
	 * {@code API.registerGuiOverlayHandler} 落到 {@code RecipeInfo.overlayMap.put}，同一个 (GUI 类, ident) 重复注册
	 * 天然幂等，所以这里不需要去重以外的任何状态。
	 */
	private static void registerArcaneOverlayExtras()
	{
		// null 必须占一档：那批页没有 ident 可挂，少了它就永远点不出「+」
		Set<String> idents = new LinkedHashSet<>();
		idents.add(null);
		for (String ident : ARCANE_OVERLAY_OTHER_IDENTS) idents.add(ident);

		int gt = 0;
		if (Loader.isModLoaded("gregtech"))
		{
			try
			{
				// GT 的类型只出现在守卫类的静态方法里，这里连一个 gregtech 类名的符号都没有：
				// 类解析因此推迟到这条分支真的执行，catch (Throwable) 再兜住 NoClassDefFoundError / 类别表异常
				for (String ident : PeArcaneOverlayIdents.gtRecipeCategoryIdents())
				{
					if (ident != null && idents.add(ident)) gt++;
				}
			}
			catch (Throwable ignored)
			{
				// 版本对不上、类别表还没建好都会到这里：静默降级，非 GT 的那几条注册照旧生效
			}
		}

		NEIArcaneTransmutationHandler handler = new NEIArcaneTransmutationHandler();
		for (String ident : idents)
			API.registerGuiOverlayHandler(GUIArcaneTransmutation.class, handler, ident);

		PELogger.logInfo("PE arcane overlay registered: %d idents (gt=%d)", idents.size(), gt);
	}
}
