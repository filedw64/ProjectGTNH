package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.gameObjs.items.TimeWatch;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchBindings;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchContainer;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchPlayerData;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.utils.PeTargetNav;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.item.ItemStack;

/**
 * 客户端 -> 服务端：怀表配置面板的操作。服务端处理完一律回一份 {@link TimeWatchSyncPKT}，
 * 面板只信服务端下发的数据。
 * <p>
 * 绑定与额度存在玩家身上（{@link TimeWatchPlayerData}），所以操作直接改玩家数据；
 * 入口仍然要求手里拿着怀表，避免任意客户端在没物品时就能改玩家存档。
 */
public class TimeWatchActionPKT implements IMessage, IMessageHandler<TimeWatchActionPKT, IMessage> {

	public static final byte ACTION_REQUEST_SYNC = 0;
	public static final byte ACTION_SET_GLOBAL = 1;
	public static final byte ACTION_SET_SPEED = 2;
	public static final byte ACTION_REMOVE = 3;
	/** 切换某条绑定的「极限加速」开关；value != 0 为开 */
	public static final byte ACTION_SET_EXTREME = 4;
	/** 改普通方块加速的全局「加速上限」；value = 1..10（整数毫秒），服务端再夹一次 */
	public static final byte ACTION_SET_BUDGET = 5;
	/** 切换某条绑定的 [汲取] 开关；value != 0 为开。打开后服务端每秒抽干该方块一次 */
	public static final byte ACTION_SET_SIPHON = 6;
	/**
	 * 直接跳到某个模式（点页签）：value = 0..3。写的是物品 damage，也就是「这台怀表现在是哪个模式」。
	 * 与 {@link moze_intel.projecte.api.item.IModeChanger#changeMode}（G 键，+1 循环）是同一个状态的两个入口。
	 */
	public static final byte ACTION_SET_MODE = 7;
	/** 世界时间页的五态：value = 0 不干预 / 1 倒流 / 2 静止 / 3 减速 / 4 加速（见 TimeWatchTemporal） */
	public static final byte ACTION_SET_WORLD_MODE = 8;
	/** 世界时间跳转（一次性）：value = 0 下个日出 / 1 下个正午 / 2 下个黄昏 / 3 下个夜晚 */
	public static final byte ACTION_WORLD_JUMP = 9;
	/** 临时加速页选中的时长档：value = 0..5（15s / 30s / 60s / 120s / 300s / 600s） */
	public static final byte ACTION_SET_TEMP_TIER = 10;
	/**
	 * 点某个槽位：{@code index} = 0 电池槽 / 1 燃料槽，{@code value} != 0 表示 Shift+点击。
	 * <p>
	 * 语义（服务端判定，客户端只报「点了哪一格」）：
	 * 格里有东西 → 整组取出到背包（走 {@code transferStackInSlot}）；格是空的 → 从背包放进去
	 * （走 {@code putFromInventory}）。判定口径全在 {@code TimeWatchContainer} 一处，
	 * 所以「Shift-click 塞不进不该收的东西」不是这里的分支写对了，而是那一处判据只有一个。
	 */
	public static final byte ACTION_SLOT_CLICK = 11;
	/** 点绑定行的「维度+坐标」文字：把玩家传送到那个方块（坐标由服务端从绑定表解析，客户端不传坐标） */
	public static final byte ACTION_TELEPORT_ROW = 14;
	/**
	 * 切换某条绑定的「加速方式」（三态）：{@code value} = 0 自动 / 1 强制跳进度 / 2 强制逐 tick。
	 * <p>
	 * <b>id 顺延，不重排既有 id</b>：action id 是线上协议的一部分，中间插一个会让旧 id 在新客户端/新服务端上
	 * 指向另一个动作（改倍率变成删绑定那种事故）。所以新动作一律加在末尾。
	 */
	public static final byte ACTION_SET_ACCEL_MODE = 12;
	/**
	 * 临时加速页输入框的倍率：{@code value} = 1..256（服务端 {@code clampTempRate} 再夹一次）。
	 * 它只影响<b>下一条</b>上车的临时加速，已经付过钱的那几条各自保留自己上车时的倍率。
	 */
	public static final byte ACTION_SET_TEMP_RATE = 13;

	private byte action;
	private int index;
	private int value;

	public TimeWatchActionPKT() {}

	public TimeWatchActionPKT(byte action) {
		this(action, 0, 0);
	}

	public TimeWatchActionPKT(byte action, int index, int value) {
		this.action = action;
		this.index = index;
		this.value = value;
	}

	@Override
	public void fromBytes(ByteBuf buf) {
		action = buf.readByte();
		index = buf.readInt();
		value = buf.readInt();
	}

	@Override
	public void toBytes(ByteBuf buf) {
		buf.writeByte(action);
		buf.writeInt(index);
		buf.writeInt(value);
	}

	@Override
	public IMessage onMessage(TimeWatchActionPKT message, MessageContext ctx) {
		EntityPlayerMP player = ctx.getServerHandler().playerEntity;

		if (player == null) return null;

		ItemStack held = player.getHeldItem();

		// 面板只认手里那只怀表：切换物品后的陈旧操作直接丢弃
		if (held == null || !(held.getItem() instanceof TimeWatch)) return null;

		// 按条目的操作（改倍率/移除/极限/汲取）的 index 是「当前这一页里的第几条」，
		// 所以两头必须用同一个模式来解析；模式就是手里这只怀表的 damage
		int mode = held.getItemDamage();

		switch (message.action) {
			case ACTION_SET_GLOBAL:
				TimeWatchPlayerData.setGlobalSpeed(player, message.value);
				break;
			case ACTION_SET_SPEED:
				TimeWatchPlayerData.updateSpeed(player, mode, message.index, message.value);
				break;
			case ACTION_REMOVE:
				TimeWatchPlayerData.removeBinding(player, mode, message.index);
				break;
			case ACTION_SET_EXTREME:
				TimeWatchPlayerData.updateExtreme(player, mode, message.index, message.value != 0);
				break;
			case ACTION_SET_BUDGET:
				// 1..10 之外的值在 PlayerData 的 clampBudgetMs 里被夹住（它只是上限，MSPT 余量仍会往下压）
				TimeWatchPlayerData.setBudgetMs(player, message.value);
				break;
			case ACTION_SET_SIPHON:
				TimeWatchPlayerData.updateSiphon(player, mode, message.index, message.value != 0);
				break;
			case ACTION_SET_MODE:
				// 只改 damage（模式索引），不碰任何绑定：模式只决定显示哪一页
				held.setItemDamage(TimeWatchBindings.clampMode(message.value));
				mode = held.getItemDamage();
				break;
			case ACTION_SET_WORLD_MODE:
				TimeWatchPlayerData.setWorldMode(player, message.value);
				break;
			case ACTION_WORLD_JUMP:
				// 一次性跳转：服务端在玩家所在世界里立刻推 worldTime（客户端只发「我要下个正午」）
				TimeWatch.jumpWorldTime(player, message.value);
				break;
			case ACTION_SET_TEMP_TIER:
				TimeWatchPlayerData.setTempTier(player, message.value);
				break;
			case ACTION_SLOT_CLICK:
				clickWatchSlot(player, held, message.index, message.value != 0);
				break;
			case ACTION_TELEPORT_ROW:
				teleportToBinding(player, message.index);
				break;
			case ACTION_SET_ACCEL_MODE:
				// 三态：越界值在 PlayerData 里折回「自动」，坏包改不动任何一台机器的行为
				TimeWatchPlayerData.updateAccelMode(player, mode, message.index, message.value);
				break;
			case ACTION_SET_TEMP_RATE:
				TimeWatchPlayerData.setTempRate(player, message.value);
				break;
			default:
				break;
		}

		// 数据在玩家身上，改完补一份快照；槽位操作改的是物品 NBT，由下面那次容器同步推回客户端
		PacketHandler.sendTo(new TimeWatchSyncPKT(player, mode), player);

		return null;
	}

	/**
	 * 一次槽位点击。<b>容器只活这一下</b>：临时 new 一个、对玩家背包搬一次、丢掉 ——
	 * 槽里的东西本来就存在怀表物品 NBT 上，没有「关窗时再写回」这一步，也就没有写回失败丢件的窗口。
	 * <p>
	 * 搬完立刻 {@code inventoryContainer.detectAndSendChanges()}：物品 NBT 变了，
	 * 客户端的怀表副本得当场刷新，否则面板要等下一次库存同步才看到新内容（工程里
	 * {@code BuildersWandEventHandler:130}、{@code GemChest:154} 都是这么收尾的）。
	 */
	/**
	 * 把玩家传送到第 {@code index} 条「方块加速页」绑定所在的方块。
	 * <p>
	 * 坐标只在服务端解析：客户端包里只有行号，坏包最多把自己传到一条<b>自己已经绑过的</b>坐标上，
	 * 不存在「任意坐标传送」的口子。跨维度与落点安全由 {@code PeTargetNav.teleport} 负责
	 * （它会先在目标世界预检落点，查不到就一步都不搬）。
	 */
	private static void teleportToBinding(EntityPlayerMP player, int index) {
		java.util.List<TimeWatchBindings.Binding> list =
			TimeWatchPlayerData.getBindings(player, TimeWatchBindings.MODE_TILE);

		if (index < 0 || index >= list.size()) return;

		TimeWatchBindings.Binding binding = list.get(index);
		boolean moved = PeTargetNav.teleport(player, binding.getDimension(),
			binding.getX(), binding.getY(), binding.getZ());

		long now = player.worldObj.getTotalWorldTime();

		player.addChatComponentMessage(new ChatComponentTranslation(
			moved ? "pe.timewatch.locate.done" : "pe.timewatch.locate.failed", binding.getX(), binding.getY(), binding.getZ()));

		if (moved && PeTargetNav.sameDimension(player, binding.getDimension()))
			PeTargetNav.faceTarget(player, binding.getX() + 0.5D, binding.getY() + 0.5D, binding.getZ() + 0.5D);

		if (moved) player.inventoryContainer.detectAndSendChanges();
	}

	private static void clickWatchSlot(EntityPlayerMP player, ItemStack held, int slotIndex, boolean shift) {
		TimeWatchContainer container = new TimeWatchContainer(held);
		boolean changed = false;

		if (shift || container.getSlotStack(slotIndex) != null) {
			changed = container.transferStackInSlot(player, slotIndex) != null;
		} else {
			changed = container.putFromInventory(player, slotIndex) != null;

			// 燃料槽"投入即焚"：放进去的整组立刻烧成 EMC，格子随即清空（用户口径，不做逐件循环）。
			// 放在这里而不是等下一次 serviceFuelSlot（每 10 tick 一轮）：投燃料是玩家动作，要他马上看到缓存涨。
			if (changed && slotIndex == TimeWatchContainer.SLOT_FUEL
				&& TimeWatch.burnFuelSlot(held))
			{
				player.addChatComponentMessage(new ChatComponentTranslation("pe.timewatch.slot.fuel.full"));
			}
		}

		if (changed) player.inventoryContainer.detectAndSendChanges();
	}
}
