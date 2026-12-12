package moze_intel.projecte.integration;

import cpw.mods.fml.common.Loader;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.integration.NEI.NEIInit;
import moze_intel.projecte.integration.TConstruct.TConstructInit;
import moze_intel.projecte.integration.galaxyspace.PeGalaxySpaceSuitWhitelist;
import moze_intel.projecte.integration.mappers.ChiselMapper;
import moze_intel.projecte.integration.mappers.GTMapper;
import moze_intel.projecte.utils.PELogger;

// Single class to initiate different mod compatibilities. Idea came from Avaritia by SpitefulFox
public final class Integration
{
	public static boolean NEI = false, PHC = false, PHN = false, CCC = false,
		EFR = false, natura = false, gregtech = false, forestry = false,
		chisel = false, duraDisplay = false, avaritia = false,
		botania = false, thaumcraft = false, TConstruct = false,
		galacticraft = false, galaxyspace = false, waila = false;

	public static void modChecks()
	{
		NEI = Loader.isModLoaded("NotEnoughItems");
        PHC = Loader.isModLoaded("harvestcraft");
        PHN = Loader.isModLoaded("harvestthenether");
        CCC = Loader.isModLoaded("CodeChickenCore");
        EFR = Loader.isModLoaded("etfuturum");
        natura = Loader.isModLoaded("Natura");
        gregtech = Loader.isModLoaded("gregtech");
        forestry = Loader.isModLoaded("Forestry");
		chisel = Loader.isModLoaded("chisel");
		duraDisplay = Loader.isModLoaded("duradisplay");
		avaritia = Loader.isModLoaded("Avaritia");
		botania = Loader.isModLoaded("Botania");
		thaumcraft = Loader.isModLoaded("Thaumcraft");
		TConstruct = Loader.isModLoaded("TConstruct");
		galacticraft = Loader.isModLoaded("GalacticraftCore");
		galaxyspace = Loader.isModLoaded("GalaxySpace");
		waila = Loader.isModLoaded("Waila");
	}

	public static void init()
	{
		modChecks();

		if (NEI) {
            PELogger.logInfo("Try to integrate with NotEnoughItems");
			try {
				NEIInit.init();
			} catch (NoClassDefFoundError e) {
                NEI = false;
				PELogger.logWarn("NEI integration not loaded due to server side being detected");
			} catch (Throwable e) {
                NEI = false;
				e.printStackTrace();
			}
		}

        if (CCC) {
            PELogger.logInfo("Try to integrate with CodeChicken Core");
            try {
                CCCInit.init();
            } catch (Throwable e) {
                CCC = false;
                e.printStackTrace();
            }
        }

        if (gregtech) {
            PELogger.logInfo("Try to integrate with gregtech");
            try {
                GTMapper.init();
            } catch (NoClassDefFoundError e) {
                gregtech = false;
                PELogger.logWarn("Integration with gregtech failed");
            } catch (Throwable e) {
                gregtech = false;
                e.printStackTrace();
            }

			// 切割机的多产物配方（硅锭 -> 晶圆 + 多晶硅粉）只能靠求解后解方程，见 PeCutterResidualHook。
			// 注册失败不能连累下面任何一块，所以单独 try/catch。
			try {
				moze_intel.projecte.integration.gt.PeCutterResidualHook.register();
			} catch (Throwable e) {
				PELogger.logWarn("Cutter residual solver not registered");
				e.printStackTrace();
			}

			// 暗流质 / 红流质：两个流体 + 各自那条流体提取机配方。独立的 try/catch —— 流体注册失败既不该带走下面的
			// 工具配方，也不该把 gregtech 标志位打掉（打掉会让整块 GT 集成被判定成"没装 GT"，牵连更远）。
			try {
				moze_intel.projecte.integration.gt.PeMatterFluids.register();
				PELogger.logInfo("Dark Flux / Red Flux registered (only the GT fluid extractor produces them)");
			} catch (Throwable e) {
				PELogger.logWarn("Dark Flux / Red Flux not registered");
				e.printStackTrace();
			}

            // BW 的 ToolLoader 自动生成了一整批 GT 工具表，但不生成研钵；这里单独补上。
            // 独立的 try/catch：这一步失败不能连累上面的 GTMapper，也不该把 gregtech 整个标志位打掉。
            try {
                moze_intel.projecte.integration.gt.PeGtMaterials.registerTools();
            } catch (Throwable e) {
                PELogger.logWarn("Dark/Red Matter mortar recipes not added");
                e.printStackTrace();
            }
        }

		if (chisel) {
			PELogger.logInfo("Try to integrate with Chisel");
			try {
				ChiselMapper.init();
			} catch (NoClassDefFoundError e) {
				chisel = false;
				PELogger.logWarn("Integration with Chisel failed");
			} catch (Throwable e) {
				chisel = false;
				e.printStackTrace();
			}
		}

		if (duraDisplay) {
			PELogger.logInfo("Try to **hack** DuraDisplay!");
			try {
				DuraDisplayInit.init();
			} catch (Throwable e) {
				duraDisplay = false;
				e.printStackTrace();
				PELogger.logInfo("Cannot **hack** DuraDisplay! I hate it!");
			}
		}

		if (TConstruct) {
			PELogger.logInfo("Try to integrate with Tinkers' Construct");
			try {
				TConstructInit.init();
				PELogger.logInfo("Tinkers' Construct integration initialised (each failed step above is its own warning)");
			} catch (Throwable e) {
				TConstruct = false;
				e.printStackTrace();
				PELogger.logWarn("Tinkers' Construct integration FAILED (the four steps are independent, the rest still ran)");
			}
		} else {
			// 这两个流体的存在跟匠魂无关：它们由 gregtech 分支的 PeMatterFluids 注册（GT 流体提取机是唯一来源）。
			// 这行只说明"没有匠魂就没有物质的匠魂材料/部件"，别说成"流体没注册"。
			PELogger.logInfo("Tinkers' Construct not loaded: no dark / red matter tool material or parts (by design)");
		}

		// 宝石套装的宇航服：GalaxySpace 那边的白名单。正常由 PeGalaxySpaceSuitMixin 在 GS 自己的 init 里追加，
		// 这里再补一遍——mixin 万一没应用，这条兜底会把四件补上；两条都跑也不会重复（各自查重）。
		// 走到这里时所有模组的 init 都跑完了，GS 的四个名单一定已经建好。
		if (galaxyspace && ProjectEConfig.gemArmorSpacesuit) {
			PeGalaxySpaceSuitWhitelist.apply();
		}
	}
}
