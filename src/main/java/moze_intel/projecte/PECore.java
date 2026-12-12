package moze_intel.projecte;

import com.google.common.collect.Lists;
import com.mojang.authlib.GameProfile;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.Mod.EventHandler;
import cpw.mods.fml.common.Mod.Instance;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLInterModComms;
import cpw.mods.fml.common.event.FMLLoadCompleteEvent;
import cpw.mods.fml.common.event.FMLMissingMappingsEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import cpw.mods.fml.common.eventhandler.EventBus;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.registry.GameRegistry;
import moze_intel.projecte.config.CustomEMCParser;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.emc.EMCMapper;
import moze_intel.projecte.events.BuildersWandEventHandler;
import moze_intel.projecte.events.ConnectionHandler;
import moze_intel.projecte.events.PlayerEvents;
import moze_intel.projecte.events.TickEvents;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.handlers.PlayerChecks;
import moze_intel.projecte.handlers.TileEntityHandler;
import moze_intel.projecte.impl.IMCHandler;
import moze_intel.projecte.integration.Integration;
import moze_intel.projecte.integration.QuestLoader;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.ThreadCheckUUID;
import moze_intel.projecte.network.ThreadCheckUpdate;
import moze_intel.projecte.network.commands.ProjectECMD;
import moze_intel.projecte.playerData.Transmutation;
import moze_intel.projecte.playerData.TransmutationOffline;
import moze_intel.projecte.proxies.IProxy;
import moze_intel.projecte.utils.AchievementHandler;
import moze_intel.projecte.utils.Constants;
import moze_intel.projecte.utils.GuiHandler;
import moze_intel.projecte.utils.PELogger;
import moze_intel.projecte.utils.WandPlacementQueue;
import moze_intel.projecte.utils.WandUndoProps;
import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraftforge.common.MinecraftForge;

import java.io.File;
import java.util.List;
import java.util.UUID;

@Mod(modid = PECore.MODID, name = "ProjectE", version = "1.12.0-GTNH", dependencies = "after:appliedenergistics2;after:ae2fc")
public class PECore
{
	public static final String MODID = "ProjectE";
	public static final GameProfile FAKEPLAYER_GAMEPROFILE = new GameProfile(UUID.fromString("590e39c7-9fb6-471b-a4c2-c0e539b2423d"), "[ProjectE]");
	public static File CONFIG_DIR;

	@Instance(MODID)
	public static PECore instance;

	@SidedProxy(clientSide = "moze_intel.projecte.proxies.ClientProxy", serverSide = "moze_intel.projecte.proxies.ServerProxy")
	public static IProxy proxy;

	public static final List<String> AUTHOR_UUID = Lists.newArrayList("f8afe105-6f53-4f95-bb79-efb4662005ab", "a2449286-6fed-4d1f-9fe7-d75df67b5a76");

	@EventHandler
	public void preInit(FMLPreInitializationEvent event) {
		CONFIG_DIR = new File(event.getModConfigurationDirectory(), "ProjectE");

		if (!CONFIG_DIR.exists() && !CONFIG_DIR.mkdirs())
			PELogger.logWarn("Cannot create dir \"config/ProjectE\"!");

		ProjectEConfig.init(new File(CONFIG_DIR, "ProjectE.cfg"));
		moze_intel.projecte.integration.ae2.RemoteConfig.init(new File(CONFIG_DIR, "remote.cfg"));
		moze_intel.projecte.integration.ae2.RemoteChunkLoader.register(PECore.instance);

		// 修改点：使用 Forge Event Bus 注册原生 BetterQuesting 事件监听器
		if (Loader.isModLoaded("betterquesting"))
			MinecraftForge.EVENT_BUS.register(new QuestLoader());

		// 暗物质/红物质作为 BartWorks Werkstoff 的登记点：BW 在它自己的 init 里回调这些 adder，
		// 所以必须在这里（preInit）就交进去，晚一步材料就赶不上 BW 的前缀与 loader 扫描。
		if (Loader.isModLoaded("gregtech")) {
			try {
				moze_intel.projecte.integration.gt.PeGtMaterials.register();
			} catch (Throwable t) {
				PELogger.logWarn("Failed to register the Dark/Red Matter Werkstoff adders: " + t);
			}
		}

		CustomEMCParser.init();

		PacketHandler.register();

		NetworkRegistry.INSTANCE.registerGuiHandler(PECore.instance, new GuiHandler());

		PlayerEvents pe = new PlayerEvents();
		MinecraftForge.EVENT_BUS.register(pe);
		// 宝石套装：跳跃分档要挂在原版的 LivingJumpEvent 上（护甲 tick 早于起跳，抓不到那一瞬间）。
		// 扭曲清除订阅的是 PlayerTickEvent，gameevent.* 只在 FML 总线派发，所以同一实例在下面再注册一次。
		moze_intel.projecte.events.GemArmorEvents gemArmorEvents = new moze_intel.projecte.events.GemArmorEvents();
		MinecraftForge.EVENT_BUS.register(gemArmorEvents);
		// 五条伤害免疫（混沌/失温/电击/蜂蜇/魔法）判在 Forge 总线的 LivingAttackEvent 上
		MinecraftForge.EVENT_BUS.register(new moze_intel.projecte.events.GemArmorImmunityHandler());
		MinecraftForge.EVENT_BUS.register(new moze_intel.projecte.events.RedStarBreakSpeedHandler());

		// gameevent.* 事件只在 FML 总线上派发，Forge 总线上永远收不到：
		// 这两个处理器同时订阅两条总线的事件，所以照 PlayerEvents 的做法，同一实例各注册一次
		BuildersWandEventHandler wandHandler = new BuildersWandEventHandler();
		WandUndoProps.Handler undoHandler = new WandUndoProps.Handler();
		MinecraftForge.EVENT_BUS.register(wandHandler);
		MinecraftForge.EVENT_BUS.register(undoHandler);

		// 血魔法献祭匕首与宝石套装的联动：事件类来自 BloodMagic，所以按模组是否加载来注册。
		if (Loader.isModLoaded("AWWayOfTime"))
			MinecraftForge.EVENT_BUS.register(new moze_intel.projecte.integration.gt.PeDaggerGemBoost());

		// 宝石套装的宇航服能力：事件类来自 Galacticraft，同样按模组是否加载来注册。
		// 这里只负责取消缺氧窒息；防化服那半边是 GemArmorBase 实现 GT 的 IHazardProtector，不需要注册。
		if (Loader.isModLoaded("GalacticraftCore"))
			MinecraftForge.EVENT_BUS.register(new moze_intel.projecte.integration.galacticraft.PeSpaceSuitHandler());

		// AEGU/UEGA 的 WAILA(HWYLA) 悬停信息。WAILA 是运行期可能缺席的模组，所以这里只发一条 IMC 字符串：
		// provider 类由 Waila 自己按类名反射加载，本类不 import 它，缺 Waila 时那串类名根本不会被解析到，
		// 不会因为 NoClassDefFoundError 把整个模组拖崩（这正是「软依赖」的全部要求）。
		// 放 preInit 而不是更晚：Waila 的排干点在它自己的 loadComplete（ProxyServer.registerIMCs）
		// 与随后那次 IMCEvent 上，两者都在所有模组的 preInit/init 之后，preInit 发的消息必然赶得上。
		if (Loader.isModLoaded("Waila"))
			FMLInterModComms.sendMessage("Waila", "register",
				"moze_intel.projecte.integration.waila.PeAeguWailaProvider.register");

		EventBus FMLBus = FMLCommonHandler.instance().bus();
		FMLBus.register(pe);
		FMLBus.register(wandHandler);
		FMLBus.register(undoHandler);
		FMLBus.register(gemArmorEvents);
		moze_intel.projecte.events.GemCruiseServer cruise = new moze_intel.projecte.events.GemCruiseServer();
		MinecraftForge.EVENT_BUS.register(cruise);
		FMLBus.register(cruise);
		FMLBus.register(new TickEvents());
		FMLBus.register(new ConnectionHandler());
		FMLBus.register(new moze_intel.projecte.events.AutoEmcReloadHandler());
		FMLBus.register(new WandPlacementQueue.TickHandler());

		proxy.registerClientOnlyEvents();

		ObjHandler.register();
		ObjHandler.addRecipes();
        try {
			moze_intel.projecte.integration.ae2.AEIntegration.register();
		} catch (Throwable t) {
			// 临时诊断：AE2 集成抛的异常会被 log4j 的 ThrowableProxy 吞掉，先落盘再照实抛出
			dumpPreInitFailure(t);
			throw new RuntimeException("AE2 integration preInit failed", t);
		}
	}

	/** 临时诊断用：把 preInit 异常栈直接写文件，绕开 log4j。定位完成后连同上面的 try/catch 一起删除。 */
	private void dumpPreInitFailure(Throwable t) {
		try {
			java.io.File out = new java.io.File(new java.io.File("logs"), "projecte-ae2-preinit.txt");
			if (out.getParentFile() != null) out.getParentFile().mkdirs();
			java.io.PrintWriter writer = new java.io.PrintWriter(new java.io.FileWriter(out, true));
			writer.println("=== AE2 integration preInit failure " + new java.util.Date() + " ===");
			t.printStackTrace(writer);
			writer.close();
		} catch (Throwable ignored) {
		}
		t.printStackTrace(System.err);
	}

	@EventHandler
	public void load(FMLInitializationEvent event) {
		proxy.registerKeyBinds();
		proxy.registerRenderers();
		AchievementHandler.init();
	}

	@EventHandler
	public void postInit(FMLPostInitializationEvent event) {
		proxy.initializeManual();
		Integration.init();
		// InfiniStack 的 Configurables.init 跑在它自己的 preInit（InfiniStackMod.java:27），FML 保证所有 mod 的
		// preInit 都早于任何 mod 的 postInit，所以这里写回去不会再被它的 cfg 读值覆盖：把它的 transmutationLimit
		// 抬掉，解掉它对转化桌那两处钳制（见 PeInfiniStackCompat#unclampTransmutationLimit）。
		moze_intel.projecte.integration.gt.PeInfiniStackCompat.unclampTransmutationLimit();
		// dreamcraft 的木砖模板在它自己的 PreLoad 里注册，preInit 拿不到，升级配方只能等这里。
		ObjHandler.addBrickFormRecipes();
		// 同一理由：GT 的粉要到它自己的 postInit 才进 oreDict、混凝土流体才进 FluidRegistry，
		// 早于这里解析必然全空，缺 GT 时它自己打 warn 并整体跳过。
		ObjHandler.addConcreteRecipes();
		// AE2 deletes camouflaged ItemMultiMaterial damages in its own init (Registration.initialize), so the AE
		// recipes must be built here, not in preInit. AEContent is only touched when AE2 is present.
		if (Loader.isModLoaded("appliedenergistics2")) {
			moze_intel.projecte.integration.ae2.AEContent.registerRecipes();
			// W28: AE2 builds InterfaceTerminalRegistry inside its Api singleton, long before postInit, so this is late
			// enough for our interface subclasses to be visible to the pattern optimization matrix.
			moze_intel.projecte.integration.ae2.AEContent.registerInterfaceClasses();
		}
	}

	@EventHandler
	public void loadComplete(FMLLoadCompleteEvent event) {
		ObjHandler.registerPhiloStoneSmelting();
		PELogger.logInfo("Registered PhiloStone Smelting Recipe!");
		// EOHB 与本模组抢同一批鸿蒙之眼注入点；这里把它的三个开关压回 false（模组不在时零影响）。
		moze_intel.projecte.integration.gt.PeEyeOfHarmonyBufferCompat.enforce();
		// BW 在 init 里就按钨钢手柄把暗/红物质工具配方写进了注册表；配方不能靠改矿辞刷新，
		// 必须在所有注册落库之后删掉重建，否则只能留着钨钢手柄那批。
		if (Loader.isModLoaded("gregtech")) {
			try {
				moze_intel.projecte.integration.gt.PeGtMaterials.finalizeTools();
			} catch (Throwable t) {
				PELogger.logWarn("Failed to finalize the Dark/Red Matter tool recipes: " + t);
			}
		}
	}

	@EventHandler
	public void serverStarting(FMLServerStartingEvent event) {
		event.registerServerCommand(new ProjectECMD());
		// 每次进世界里再压一次：EOHB 的 /reload 会把它的开关刷回玩家选的值。
		moze_intel.projecte.integration.gt.PeEyeOfHarmonyBufferCompat.enforce();

		if (!ThreadCheckUpdate.hasRunServer())
			new ThreadCheckUpdate(true).start();

		if (!ThreadCheckUUID.hasRunServer())
			new ThreadCheckUUID(true).start();

		// 新世界允许再自动重算一次（每个世界一次，不是每次登录都算）
		moze_intel.projecte.events.AutoEmcReloadHandler.resetForNewWorld();
	}

	/**
	 * EMC 演算放在 {@link FMLServerStartedEvent}，不是 {@link FMLServerStartingEvent}。
	 *
	 * <p>原因是<b>同事件竞争</b>，不是"注册得晚"：ScienceNotLeisure 在自己的
	 * {@code serverStarting(FMLServerStartingEvent)} 末尾调 {@code RecipeLoader.loadServerStart()}
	 * 灌配方（{@code javap -c com.science.gtnl.ScienceNotLeisure} 可见第 88 行
	 * {@code invokestatic RecipeLoader.loadServerStart}）。两个模组挂在<b>同一个</b>事件上，
	 * 执行顺序由注册顺序决定，本月本工程只要排在它前面，那一遍演算就看不到它的配方
	 * （症状正是"进存档没 EMC、敲 reloadEMC 就有了"）。
	 * {@code FMLServerStartedEvent} 严格晚于所有 {@code FMLServerStartingEvent} 回调，
	 * 所以能覆盖到这一类同事件竞争的模组。仍晚于本事件的（世界加载阶段才注册）由
	 * {@code AutoEmcReloadHandler} 在登录后兜底（{@code emc.autoReloadEmcOnJoin}）。</p>
	 *
	 * <p>时序注意：这里仍然没有玩家在线，所以不需要发包同步；客户端那份表由
	 * {@code SyncEmcPKT} 在登录时拉取。</p>
	 */
	@EventHandler
	public void serverStarted(FMLServerStartedEvent event) {
		long start = System.currentTimeMillis();
		CustomEMCParser.readUserData();
		PELogger.logInfo("Starting server-side EMC mapping.");
		EMCMapper.map();
		PELogger.logInfo("Registered %d EMC values. (took %.3fs)", EMCMapper.emc.size(), (System.currentTimeMillis() - start) / 1e3);
	}

	@EventHandler
	public void serverStopping(FMLServerStoppingEvent event) {
		TransmutationOffline.cleanAll();
	}

	@EventHandler
	public void serverQuit(FMLServerStoppedEvent event) {
		TileEntityHandler.clearAll();
		PELogger.logDebug("Cleared tile entity maps.");

		Transmutation.clearCache();
		PELogger.logDebug("Cleared cached tome knowledge.");

		PlayerChecks.clearLists();
		PELogger.logDebug("Cleared player check-lists: server stopping.");

		WandPlacementQueue.clearAll();
		PELogger.logDebug("Cleared Builders Wand placement queues.");

		EMCMapper.clearMaps();
		PELogger.logDebug("Cleared emc value map.");
		PELogger.logInfo("Completed server-stop actions.");
	}

	@EventHandler
	public void onIMCMessage(FMLInterModComms.IMCEvent event) {
		for (FMLInterModComms.IMCMessage msg : event.getMessages())
			IMCHandler.handleIMC(msg);
	}

	@EventHandler
	public void remap(FMLMissingMappingsEvent event) {
		for (FMLMissingMappingsEvent.MissingMapping mapping : event.get()) {
			String subName = mapping.name.split(":")[1];
			if (mapping.type == GameRegistry.Type.ITEM) {
				// strip "item." off of subName
				Item remappedItem = GameRegistry.findItem(PECore.MODID, "item.pe_" + subName.substring(5));
				if (remappedItem != null)
					mapping.remap(remappedItem); // legacy remap (adding pe_ prefix)
				else {
					// Space strip remap - ItemBlocks
					String newSubName = Constants.SPACE_STRIP_NAME_MAP.get(subName);
					remappedItem = GameRegistry.findItem(PECore.MODID, newSubName);
					if (remappedItem != null) {
						mapping.remap(remappedItem);
						PELogger.logInfo(String.format("Remapped ProjectE ItemBlock from %s to %s", mapping.name, PECore.MODID + ":" + newSubName));
					}
					else PELogger.logError("Failed to remap ProjectE ItemBlock: " + mapping.name);
				}
			}
			else if (mapping.type == GameRegistry.Type.BLOCK) {
				// Space strip remap - Blocks
				String newSubName = Constants.SPACE_STRIP_NAME_MAP.get(subName);
				Block remappedBlock = GameRegistry.findBlock(PECore.MODID, newSubName);
				if (remappedBlock != null) {
					mapping.remap(remappedBlock);
					PELogger.logInfo(String.format("Remapped ProjectE Block from %s to %s", mapping.name, PECore.MODID + ":" + newSubName));
				}
				else PELogger.logError("Failed to remap PE Block: " + mapping.name);
			}
		}
	}
}
