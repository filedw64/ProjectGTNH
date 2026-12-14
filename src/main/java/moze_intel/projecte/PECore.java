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
import moze_intel.projecte.primordial.PrimordialConfig;
import moze_intel.projecte.primordial.PrimordialEvents;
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

@Mod(modid = PECore.MODID, name = "ProjectE", version = "1.11.1-GTNH")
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
		PrimordialConfig.init(CONFIG_DIR);

		// 修改点：使用 Forge Event Bus 注册原生 BetterQuesting 事件监听器
		if (Loader.isModLoaded("betterquesting"))
			MinecraftForge.EVENT_BUS.register(new QuestLoader());

		CustomEMCParser.init();

		PacketHandler.register();

		NetworkRegistry.INSTANCE.registerGuiHandler(PECore.instance, new GuiHandler());

		PlayerEvents pe = new PlayerEvents();
		MinecraftForge.EVENT_BUS.register(pe);

		// gameevent.* 事件只在 FML 总线上派发，Forge 总线上永远收不到：
		// 这两个处理器同时订阅两条总线的事件，所以照 PlayerEvents 的做法，同一实例各注册一次
		BuildersWandEventHandler wandHandler = new BuildersWandEventHandler();
		WandUndoProps.Handler undoHandler = new WandUndoProps.Handler();
		MinecraftForge.EVENT_BUS.register(wandHandler);
		MinecraftForge.EVENT_BUS.register(undoHandler);

		EventBus FMLBus = FMLCommonHandler.instance().bus();
		FMLBus.register(pe);
		FMLBus.register(wandHandler);
		FMLBus.register(undoHandler);
		FMLBus.register(new TickEvents());
		FMLBus.register(new PrimordialEvents());
		FMLBus.register(new ConnectionHandler());
		FMLBus.register(new WandPlacementQueue.TickHandler());

		proxy.registerClientOnlyEvents();

		ObjHandler.register();
		ObjHandler.addRecipes();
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
	}

	@EventHandler
	public void loadComplete(FMLLoadCompleteEvent event) {
		ObjHandler.registerPhiloStoneSmelting();
		PELogger.logInfo("Registered PhiloStone Smelting Recipe!");
	}

	@EventHandler
	public void serverStarting(FMLServerStartingEvent event) {
		event.registerServerCommand(new ProjectECMD());

		if (!ThreadCheckUpdate.hasRunServer())
			new ThreadCheckUpdate(true).start();

		if (!ThreadCheckUUID.hasRunServer())
			new ThreadCheckUUID(true).start();

		long start = System.currentTimeMillis();
		CustomEMCParser.readUserData();
		PELogger.logInfo("Starting server-side EMC mapping.");
		EMCMapper.map();
		PELogger.logInfo("Registered %d EMC values. (took %.3fs)", EMCMapper.emc.size(), (System.currentTimeMillis() - start) / 1e3);
	}

	@EventHandler
	public void serverStopping(FMLServerStoppingEvent event) {
		PrimordialEvents.clear();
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
