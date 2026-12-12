package moze_intel.projecte.events;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import moze_intel.projecte.config.CustomEMCParser;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.emc.EMCMapper;
import moze_intel.projecte.handlers.TileEntityHandler;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.utils.PELogger;

/**
 * 进存档后自动重算一次 EMC。
 *
 * <p>为什么需要：部分模组（实测 ScienceNotLeisure 的控制电路系列）在
 * {@code FMLLoadCompleteEvent} 之后才把配方灌进注册表，而 {@code PECore#serverStarting} 里的
 * {@code EMCMapper.map()} 早于它们，于是这些物品进存档时没有 EMC，手动
 * {@code /projecte reloadEMC} 一下才出现。本类把那次手动重载自动化，只做一次。</p>
 *
 * <p>时序：{@link PlayerEvent.PlayerLoggedInEvent} 只负责「排程」，真正干活的是
 * {@link TickEvent.ServerTickEvent}，中间隔 {@code autoReloadEmcDelayTicks} 个 tick —— 让迟到模组
 * 与客户端同步都落定。重载本身是 {@code ReloadEmcCMD} 的三连（清表 → 读用户数据 → 重算）
 * 加冷凝器校验与全量发包，必须全程 try/catch：{@code map()} 半路抛出会让整张表空掉。</p>
 *
 * <p>每个世界只做一次：{@link #resetForNewWorld()} 由 {@code PECore#serverStarting} 调用。
 * 不做成「每次进人都重算」是因为全量 {@code map()} 是同步的，人多的服会卡主线程。</p>
 */
public class AutoEmcReloadHandler {

	/** -1 = 未排程；>=0 = 剩余 tick。 */
	private static int pendingTicks = -1;

	/** 本世界是否已经重载过。 */
	private static boolean done;

	@SubscribeEvent
	public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
		if (!ProjectEConfig.autoReloadEmcOnJoin || done || pendingTicks >= 0) return;
		// 只认服务端实体：单人游戏里 integrated server 与客户端都会收到，只处理前者
		if (event.player == null || event.player.worldObj == null || event.player.worldObj.isRemote) return;

		pendingTicks = ProjectEConfig.autoReloadEmcDelayTicks;
		PELogger.logInfo("[PE-AutoReload] EMC remap scheduled in %d tick(s).", pendingTicks);
	}

	@SubscribeEvent
	public void onServerTick(TickEvent.ServerTickEvent event) {
		if (event.phase != TickEvent.Phase.END || pendingTicks < 0) return;
		if (--pendingTicks > 0) return;

		pendingTicks = -1;
		done = true;
		reloadEmc();
	}

	private static void reloadEmc() {
		long start = System.currentTimeMillis();
		try {
			EMCMapper.clearMaps();
			CustomEMCParser.readUserData();
			EMCMapper.map();
			TileEntityHandler.checkAllCondensers();
			PacketHandler.sendFragmentedEmcPacketToAll();
			PELogger.logInfo("[PE-AutoReload] Remapped %d EMC values. (took %.3fs)",
				EMCMapper.emc.size(), (System.currentTimeMillis() - start) / 1e3);
		} catch (Throwable t) {
			// map() 抛异常时表可能是半成品，这里只记录；不吞掉的前提下也不能让 tick 线程崩
			PELogger.logWarn("[PE-AutoReload] Auto EMC remap failed: " + t);
		}
	}

	/** 新世界开始：重新允许一次自动重载。 */
	public static void resetForNewWorld() {
		pendingTicks = -1;
		done = false;
	}
}
