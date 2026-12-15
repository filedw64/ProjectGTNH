package moze_intel.projecte.network;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.NetworkRegistry.TargetPoint;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import moze_intel.projecte.emc.EMCMapper;
import moze_intel.projecte.emc.FluidSimpleStack;
import moze_intel.projecte.emc.NBTSimpleStack;
import moze_intel.projecte.emc.SimpleStack;
import moze_intel.projecte.network.packets.ArcaneMultiplierPKT;
import moze_intel.projecte.network.packets.ArcaneRecipeTransferPKT;
import moze_intel.projecte.network.packets.ArcaneSmeltSearchPKT;
import moze_intel.projecte.network.packets.ArcaneStorageFillPKT;
import moze_intel.projecte.network.packets.ArcaneStoragePagePKT;
import moze_intel.projecte.network.packets.ArcaneStructureFillPKT;
import moze_intel.projecte.network.packets.ArcaneTabletButtonPKT;
import moze_intel.projecte.network.packets.ArcaneTransmutationEmcPKT;
import moze_intel.projecte.network.packets.CheckUpdatePKT;
import moze_intel.projecte.network.packets.CollectorSyncPKT;
import moze_intel.projecte.network.packets.CondenserSyncPKT;
import moze_intel.projecte.network.packets.GuiSlotPickPKT;
import moze_intel.projecte.network.packets.HistoryRequestPKT;
import moze_intel.projecte.network.packets.HistorySyncPKT;
import moze_intel.projecte.network.packets.KeyPressPKT;
import moze_intel.projecte.network.packets.KnowledgeClearPKT;
import moze_intel.projecte.network.packets.KnowledgeSyncPKT;
import moze_intel.projecte.network.packets.MercurialNotifyPKT;
import moze_intel.projecte.network.packets.MercurialShapePKT;
import moze_intel.projecte.network.packets.MercurialTransformPKT;
import moze_intel.projecte.network.packets.MercurialUndoPKT;
import moze_intel.projecte.network.packets.OrientationSyncPKT;
import moze_intel.projecte.network.packets.ParticlePKT;
import moze_intel.projecte.network.packets.PeIndustrialChoicePKT;
import moze_intel.projecte.network.packets.PeIndustrialMultiplierPKT;
import moze_intel.projecte.network.packets.PeIndustrialPatternsPKT;
import moze_intel.projecte.network.packets.PeIndustrialRitePKT;
import moze_intel.projecte.network.packets.PickBlockPKT;
import moze_intel.projecte.network.packets.RelaySyncPKT;
import moze_intel.projecte.network.packets.SearchUpdatePKT;
import moze_intel.projecte.network.packets.SetFlyPKT;
import moze_intel.projecte.network.packets.StepHeightPKT;
import moze_intel.projecte.network.packets.SwingItemPKT;
import moze_intel.projecte.network.packets.SyncBagDataPKT;
import moze_intel.projecte.network.packets.SyncEmcPKT;
import moze_intel.projecte.network.packets.SyncPedestalPKT;
import moze_intel.projecte.network.packets.TimeWatchActionPKT;
import moze_intel.projecte.network.packets.TimeWatchSyncPKT;
import moze_intel.projecte.network.packets.GemCruiseInputPKT;
import moze_intel.projecte.network.packets.GemCruisePositionPKT;
import moze_intel.projecte.network.packets.GemConfigPKT;
import moze_intel.projecte.network.packets.GemConfigListPKT;
import moze_intel.projecte.network.packets.GemConfigValuePKT;
import moze_intel.projecte.network.packets.StarSectionDigPKT;
import moze_intel.projecte.network.packets.ToolModePKT;
import moze_intel.projecte.network.packets.ToolSettingPKT;
import moze_intel.projecte.network.packets.ToolSettingValuePKT;
import moze_intel.projecte.network.packets.TomeRecipeSyncPKT;
import moze_intel.projecte.network.packets.UpdateGemModePKT;
import moze_intel.projecte.network.packets.WandFocusPKT;
import moze_intel.projecte.network.packets.WandModePKT;
import moze_intel.projecte.network.packets.WandUndoPKT;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.Packet;
import net.minecraftforge.common.util.FakePlayer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

public final class PacketHandler
{
	private static final int MAX_PKT_SIZE = 256;
	private static final SimpleNetworkWrapper HANDLER = NetworkRegistry.INSTANCE.newSimpleChannel("projecte");

	public static void register()
	{
		HANDLER.registerMessage(SyncEmcPKT.Handler.class, SyncEmcPKT.class, 0, Side.CLIENT);
		HANDLER.registerMessage(KeyPressPKT.Handler.class, KeyPressPKT.class, 1, Side.SERVER);
		HANDLER.registerMessage(ParticlePKT.Handler.class, ParticlePKT.class, 2, Side.CLIENT);
		HANDLER.registerMessage(SwingItemPKT.Handler.class, SwingItemPKT.class, 3, Side.CLIENT);
		HANDLER.registerMessage(StepHeightPKT.Handler.class, StepHeightPKT.class, 4, Side.CLIENT);
		HANDLER.registerMessage(SetFlyPKT.Handler.class, SetFlyPKT.class, 5, Side.CLIENT);
		HANDLER.registerMessage(KnowledgeSyncPKT.Handler.class, KnowledgeSyncPKT.class, 6, Side.CLIENT);
		HANDLER.registerMessage(CondenserSyncPKT.Handler.class, CondenserSyncPKT.class, 8, Side.CLIENT);
		HANDLER.registerMessage(CollectorSyncPKT.Handler.class, CollectorSyncPKT.class, 9, Side.CLIENT);
		HANDLER.registerMessage(RelaySyncPKT.Handler.class, RelaySyncPKT.class, 10, Side.CLIENT);
		HANDLER.registerMessage(CheckUpdatePKT.Handler.class, CheckUpdatePKT.class, 11, Side.CLIENT);
		HANDLER.registerMessage(SyncBagDataPKT.Handler.class, SyncBagDataPKT.class, 12, Side.CLIENT);
		HANDLER.registerMessage(SearchUpdatePKT.Handler.class, SearchUpdatePKT.class, 13, Side.SERVER);
		HANDLER.registerMessage(KnowledgeClearPKT.Handler.class, KnowledgeClearPKT.class, 14, Side.CLIENT);
		HANDLER.registerMessage(OrientationSyncPKT.Handler.class, OrientationSyncPKT.class, 15, Side.CLIENT);
		HANDLER.registerMessage(UpdateGemModePKT.Handler.class, UpdateGemModePKT.class, 16, Side.SERVER);
		HANDLER.registerMessage(SyncPedestalPKT.Handler.class, SyncPedestalPKT.class, 17, Side.CLIENT);
		HANDLER.registerMessage(ArcaneTabletButtonPKT.class, ArcaneTabletButtonPKT.class, 18, Side.SERVER);
		HANDLER.registerMessage(ArcaneRecipeTransferPKT.class, ArcaneRecipeTransferPKT.class, 19, Side.SERVER);
		HANDLER.registerMessage(MercurialShapePKT.Handler.class, MercurialShapePKT.class, 20, Side.SERVER);
		HANDLER.registerMessage(MercurialUndoPKT.class, MercurialUndoPKT.class, 21, Side.SERVER);
		HANDLER.registerMessage(HistoryRequestPKT.class, HistoryRequestPKT.class, 22, Side.SERVER);
		HANDLER.registerMessage(HistorySyncPKT.class, HistorySyncPKT.class, 23, Side.CLIENT);
		HANDLER.registerMessage(MercurialTransformPKT.class, MercurialTransformPKT.class, 24, Side.SERVER);
		HANDLER.registerMessage(MercurialNotifyPKT.class, MercurialNotifyPKT.class, 25, Side.CLIENT);
		HANDLER.registerMessage(TomeRecipeSyncPKT.class, TomeRecipeSyncPKT.class, 27, Side.CLIENT);
		HANDLER.registerMessage(ArcaneTransmutationEmcPKT.class, ArcaneTransmutationEmcPKT.class, 26, Side.CLIENT);
		HANDLER.registerMessage(PickBlockPKT.Handler.class, PickBlockPKT.class, 27, Side.SERVER);
		HANDLER.registerMessage(GuiSlotPickPKT.Handler.class, GuiSlotPickPKT.class, 28, Side.SERVER);
		HANDLER.registerMessage(WandModePKT.class, WandModePKT.class, 29, Side.SERVER);
		HANDLER.registerMessage(WandUndoPKT.class, WandUndoPKT.class, 30, Side.SERVER);
		HANDLER.registerMessage(WandFocusPKT.class, WandFocusPKT.class, 31, Side.SERVER);
		HANDLER.registerMessage(TimeWatchActionPKT.class, TimeWatchActionPKT.class, 32, Side.SERVER);
		HANDLER.registerMessage(TimeWatchSyncPKT.class, TimeWatchSyncPKT.class, 33, Side.CLIENT);
		HANDLER.registerMessage(GemConfigPKT.Handler.class, GemConfigPKT.class, 34, Side.SERVER);
		HANDLER.registerMessage(GemConfigListPKT.Handler.class, GemConfigListPKT.class, 35, Side.SERVER);
		HANDLER.registerMessage(GemConfigValuePKT.Handler.class, GemConfigValuePKT.class, 36, Side.SERVER);
		// 手持工具面板（宝石套装面板的第 5 个页签）与钉头锤的区段清理：46 翻开关、47 改数值、48 点选模式。
		// 三个包都不带物品，服务端自己读手上那件再用 ToolSetting#appliesTo 判定归属，伪造包改不到别的东西。
		HANDLER.registerMessage(ToolSettingPKT.Handler.class, ToolSettingPKT.class, 46, Side.SERVER);
		HANDLER.registerMessage(ToolSettingValuePKT.Handler.class, ToolSettingValuePKT.class, 47, Side.SERVER);
		HANDLER.registerMessage(ToolModePKT.Handler.class, ToolModePKT.class, 48, Side.SERVER);
		// 49 是区段清理的"发车"包：载荷三个 int（段坐标，客户端发段原点、服务端再对齐一次）。
		// 清 4096 个方块不可撤销，能不能清全在 StarSectionDigPKT.Handler 里裁决，这里只负责把包送到。
		HANDLER.registerMessage(StarSectionDigPKT.Handler.class, StarSectionDigPKT.class, 49, Side.SERVER);
		// 工业转化桌的全局样板清单（全量、分片）：登录与新增样板时重发，客户端镜像由清单自己接收。
		HANDLER.registerMessage(PeIndustrialPatternsPKT.Handler.class, PeIndustrialPatternsPKT.class, 37, Side.CLIENT);
		// 工业转化桌的那场仪式（每个存档只播一次）：38 下去告诉客户端"播"，39 回来告诉服务端"他点了"。
		HANDLER.registerMessage(PeIndustrialRitePKT.Handler.class, PeIndustrialRitePKT.class, 38, Side.CLIENT);
		HANDLER.registerMessage(PeIndustrialChoicePKT.Handler.class, PeIndustrialChoicePKT.class, 39, Side.SERVER);
		// 工业转化桌的放大倍数按钮（C -> S）：翻一格，值在方块的 NBT 里，界面只显示进度条通道下来的镜像。
		HANDLER.registerMessage(PeIndustrialMultiplierPKT.Handler.class, PeIndustrialMultiplierPKT.class, 40, Side.SERVER);
		// 奥术转化桌的两个按钮包（C -> S）：41 检索 4 个熔炼槽，42 把配方产物填进存储区。
		HANDLER.registerMessage(ArcaneSmeltSearchPKT.class, ArcaneSmeltSearchPKT.class, 41, Side.SERVER);
		HANDLER.registerMessage(ArcaneStorageFillPKT.class, ArcaneStorageFillPKT.class, 42, Side.SERVER);
		// 奥术转化桌存储区的页码（页数只能由服务端决定）：43 下发权威页码，44 接受翻页请求。
		HANDLER.registerMessage(ArcaneStoragePagePKT.Handler.class, ArcaneStoragePagePKT.class, 43, Side.CLIENT);
		HANDLER.registerMessage(ArcaneStoragePagePKT.RequestHandler.class, ArcaneStoragePagePKT.Request.class, 44, Side.SERVER);
		// 奥术转化桌存储区：NEI 多方块结构页「按结构填料」（C -> S）。结构方块种类常超过 20，所以不复用
		// ArcaneStorageFillPKT 那套固定 20 行的载荷，行数上限 128 见 ArcaneStructureFillPKT。
		HANDLER.registerMessage(ArcaneStructureFillPKT.class, ArcaneStructureFillPKT.class, 45, Side.SERVER);
		// 奥术转化桌的两个倍率（合成倍率 / 转移倍率）：50 下发权威值，51 接受「我想设成多少」。
		// 7 号在旧版被弃用后一直空着，但那一格是历史空洞，按新号往上加更省事
		HANDLER.registerMessage(ArcaneMultiplierPKT.Handler.class, ArcaneMultiplierPKT.class, 50, Side.CLIENT);
		HANDLER.registerMessage(ArcaneMultiplierPKT.RequestHandler.class, ArcaneMultiplierPKT.Request.class, 51, Side.SERVER);
		HANDLER.registerMessage(GemCruiseInputPKT.class, GemCruiseInputPKT.class, 52, Side.SERVER);
		HANDLER.registerMessage(GemCruisePositionPKT.class, GemCruisePositionPKT.class, 53, Side.CLIENT);
		// 同一个按钮的订阅端（多方块页上加按钮）也在这里一次性注册：NEIInit 不在本片可改范围，
		// 而这条入口本来就只在启动时走一次。缺 NEI 时这一行不执行，PeStructureFillHandler 也就不会被解析
		// ——它引用的全是 NEI 客户端类型。
		if (Loader.isModLoaded("NotEnoughItems"))
			moze_intel.projecte.integration.NEI.PeStructureFillHandler.register();
	}

	public static Packet getMCPacket(IMessage message)
	{
		return HANDLER.getPacketFrom(message);
	}

	public static void sendFragmentedEmcPacket(EntityPlayerMP player)
	{
		ArrayList<Object[]> list = new ArrayList<>();
		int counter = 0;

		// Copy constructor to prevent race condition CME in SP
		for (Map.Entry<SimpleStack, Double> entry : new HashMap<>(EMCMapper.emc).entrySet()) {
			SimpleStack stack = entry.getKey();

			if (stack == null)
				continue;

            Object[] data;
            if (stack instanceof NBTSimpleStack nbtss)
                data = new Object[] {stack.id, stack.damage, entry.getValue(), nbtss.nbt};
			else if (stack instanceof FluidSimpleStack)
				data = new Object[] {stack.id, entry.getValue()};
            else data = new Object[] {stack.id, stack.damage, entry.getValue()};

            list.add(data);

			if (list.size() >= MAX_PKT_SIZE)
			{
				PacketHandler.sendTo(new SyncEmcPKT(counter, list), player);
				list.clear();
				counter++;
			}
		}

        PacketHandler.sendTo(new SyncEmcPKT(-1, list), player);
        list.clear();
        counter++;

		PELogger.logInfo("Sent EMC data packets to: " + player.getCommandSenderName());
		PELogger.logDebug("Total packets: " + counter);
	}

	public static void sendFragmentedEmcPacketToAll()
	{
		ArrayList<Object[]> list = new ArrayList<>();
		int counter = 0;

		// Copy constructor to prevent race condition CME in SP
		for (Map.Entry<SimpleStack, Double> entry : new HashMap<>(EMCMapper.emc).entrySet()) {
			SimpleStack stack = entry.getKey();

			if (stack == null)
				continue;

            Object[] data;
			if (stack instanceof NBTSimpleStack nbtss)
				data = new Object[] {stack.id, stack.damage, entry.getValue(), nbtss.nbt};
			else if (stack instanceof FluidSimpleStack)
				data = new Object[] {stack.id, entry.getValue()};
            else data = new Object[] {stack.id, stack.damage, entry.getValue()};

			list.add(data);

			if (list.size() >= MAX_PKT_SIZE)
			{
				PacketHandler.sendToAll(new SyncEmcPKT(counter, list));
				list.clear();
				counter++;
			}
		}

		PacketHandler.sendToAll(new SyncEmcPKT(-1, list));
		list.clear();
		counter++;

		PELogger.logInfo("Sent EMC data packets to all players.");
		PELogger.logDebug("Total packets per player: " + counter);
	}

	/**
	 * Sends a packet to the server.<br>
	 * Must be called Client side.
	 */
	public static void sendToServer(IMessage msg) {
		HANDLER.sendToServer(msg);
	}

	/**
	 * Sends a packet to all the clients.<br>
	 * Must be called Server side.
	 */
	public static void sendToAll(IMessage msg) {
		HANDLER.sendToAll(msg);
	}

	/**
	 * Send a packet to all players around a specific point.<br>
	 * Must be called Server side.
	 */
	public static void sendToAllAround(IMessage msg, TargetPoint point) {
		HANDLER.sendToAllAround(msg, point);
	}

	/**
	 * Send a packet to a specific player.<br>
	 * Must be called Server side.
	 */
	public static void sendTo(IMessage msg, EntityPlayerMP player) {
		if (!(player instanceof FakePlayer))
			HANDLER.sendTo(msg, player);
	}

	/**
	 * Send a packet to all the players in the specified dimension.<br>
	 * Must be called Server side.
	 */
	public static void sendToDimension(IMessage msg, int dimension) {
		HANDLER.sendToDimension(msg, dimension);
	}
}
