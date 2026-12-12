package moze_intel.projecte.network.packets;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.gui.GUITimeWatch;
import moze_intel.projecte.gameObjs.items.TimeWatch;
import moze_intel.projecte.gameObjs.items.timewatch.MeasuredPollAccelerator;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchBindings;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchPlayerData;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchTemporal;
import net.minecraft.entity.player.EntityPlayer;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 服务端 -> 客户端：怀表当前的额度、容量、全局倍率与绑定列表。
 * 数据源是玩家数据（{@link TimeWatchPlayerData}），不是物品 NBT。
 * 处理器只写静态快照，GUI 每帧自行读取，绝不在网络线程里碰 Minecraft 状态。
 */
public class TimeWatchSyncPKT implements IMessage, IMessageHandler<TimeWatchSyncPKT, IMessage> {

	// 一次同步最多接受的条目数，防止异常包把客户端内存打满
	private static final int MAX_ENTRIES = 4096;
	// 十进制额度字符串的长度上限（1e20 只有 21 位，96 已经非常宽松）
	private static final int MAX_AMOUNT_CHARS = 96;
	// 单条显示名的长度上限（TimeWatch.NAME_MAX_CHARS 同一口径，这里再兜一次底）
	private static final int MAX_NAME_CHARS = 64;

	private int globalSpeed = TimeWatchBindings.MIN_SPEED;
	/**
	 * 怀表当前的模式（0..3），等于物品 damage，也就是面板要画的那一页。
	 * 面板只显示<b>这一页</b>的绑定，所以 mode 与 bindings 是同一份快照的两半，必须同包下发。
	 */
	private int mode = TimeWatchBindings.MODE_TILE;
	/** 世界时间页的五态（见 {@link TimeWatchTemporal}） */
	private int worldMode = TimeWatchTemporal.WORLD_OFF;
	/** 临时加速页选中的时长档（服务端那份，应用时以它为准） */
	private int tempTier;
	private BigInteger storedEU = BigInteger.ZERO;
	private BigInteger capacityEU = BigInteger.ZERO;
	private List<TimeWatchBindings.Binding> bindings = Collections.emptyList();
	/** 正在生效的临时加速（最多 {@link TimeWatchTemporal#MAX_TEMP_BOOSTS} 条） */
	private List<TimeWatchTemporal.TempBoost> tempBoosts = Collections.emptyList();
	// 逐条绑定的显示名，与 bindings 同下标（服务器不留区块给客户端查方块，名字必须随包发下去）：
	// nameKeys 是未本地化 key（GT 机器名，客户端用自己的语言翻），nameTexts 是服务端算好的文本兜底
	private List<String> nameKeys = Collections.emptyList();
	private List<String> nameTexts = Collections.emptyList();
	/**
	 * 逐条绑定的「是不是 GT 注入宿主」，与 bindings 同下标。客户端据此决定「加速方式」下拉能不能点
	 * （非 GT 方块走的是兜底重放，没有跳进度 / 逐 tick 之分，整条置灰）。
	 * <p>
	 * 为什么这个结论必须由服务端算：判定要读那一格的 TileEntity 并问
	 * {@code TimeWatchPaymentContext.Accelerable}（GT 侧接口），而客户端可能站在没加载那块区块的地方
	 * —— 它自己查只会拿到 null，于是所有行都被误判成「非 GT」而全部置灰。
	 */
	private List<Boolean> gtHosts = Collections.emptyList();
	// 规格 22.5：下发布「加速上限 + 当前实际预算」以及熔断状态，面板才能解释为什么没跑满
	private int budgetMs = 1;
	private float budgetCurrentMs;
	private float mspt;
	// 规格 22.9：熔断判据是上一 tick 的瞬时耗时，与软刹车用的 100 tick 平均值分开下发
	private float lastTickMs;
	private float targetMspt;
	private int overloadTicks;
	private boolean tripped;
	private float cooldownMs;
	/** 临时加速页输入框里的倍率（服务端那份，上车时以它为准） */
	private int tempRate = TimeWatchTemporal.MIN_TEMP_RATE;
	/**
	 * 服务端要求客户端<b>打开面板并定位到这一条</b>（潜行 + 右键一个已绑定方块时下发）；-1 = 不打开。
	 * <p>
	 * 复用它而不是新造一个包：面板要显示的一切（行序、名字、状态）都在这份快照里，
	 * 分成两个包反而要求客户端在「收到定位请求但快照还是旧的」时自己等一帧，
	 * 而这个字段和快照是同一个原子的（见 {@code onMessage}）。
	 */
	private int focusIndex = -1;

	private static int clientGlobalSpeed = TimeWatchBindings.MIN_SPEED;
	private static int clientMode = TimeWatchBindings.MODE_TILE;
	private static int clientWorldMode = TimeWatchTemporal.WORLD_OFF;
	private static int clientTempTier;
	private static BigInteger clientStoredEU = BigInteger.ZERO;
	private static BigInteger clientCapacityEU = BigInteger.ZERO;
	private static List<TimeWatchBindings.Binding> clientBindings = Collections.emptyList();
	private static List<TimeWatchTemporal.TempBoost> clientTempBoosts = Collections.emptyList();
	private static List<String> clientNameKeys = Collections.emptyList();
	private static List<String> clientNameTexts = Collections.emptyList();
	private static List<Boolean> clientGtHosts = Collections.emptyList();
	private static int clientTempRate = TimeWatchTemporal.MIN_TEMP_RATE;
	private static int clientBudgetMs = 1;
	private static float clientBudgetCurrentMs;
	private static float clientMspt;
	private static float clientLastTickMs;
	private static float clientTargetMspt;
	private static int clientOverloadTicks;
	private static boolean clientTripped;
	private static float clientCooldownMs;
	// 快照由网络线程写、渲染线程每帧读：revision 是 onMessage 里最后一个写操作，
	// 声明 volatile 才能把它之前的整份快照安全发布给渲染线程（无 volatile 时读旧值/空列表是合法行为）
	private static volatile int clientRevision = 0;

	public TimeWatchSyncPKT() {}

	public TimeWatchSyncPKT(EntityPlayer player, int mode) {
		this(player, mode, -1);
	}

	/**
	 * @param focusIndex 服务端要求客户端打开面板并定位到<b>这一页的第几条</b>；-1 = 只更新数据、不开面板
	 *                   （每秒一次的后台快照走的就是这一条）
	 */
	public TimeWatchSyncPKT(EntityPlayer player, int mode, int focusIndex) {
		this.mode = TimeWatchBindings.clampMode(mode);
		this.focusIndex = focusIndex;
		globalSpeed = TimeWatchPlayerData.getGlobalSpeed(player);
		worldMode = TimeWatchPlayerData.getWorldMode(player);
		tempTier = TimeWatchPlayerData.getTempTier(player);
		tempRate = TimeWatchPlayerData.getTempRate(player);
		storedEU = TimeWatchPlayerData.getStoredEU(player);
		capacityEU = TimeWatchPlayerData.getCapacity(player);
		// 只发当前这一页的绑定：面板发的下标是「页内第几条」，两端必须看同一份过滤后的列表
		bindings = TimeWatchPlayerData.getBindings(player, this.mode);
		tempBoosts = TimeWatchPlayerData.getTempBoosts(player);
		// 显示名只能在服务端算（客户端可能没加载那块区块），逐条算好随包下去
		List<String> keys = new ArrayList<>(bindings.size());
		List<String> texts = new ArrayList<>(bindings.size());
		List<Boolean> hosts = new ArrayList<>(bindings.size());

		for (TimeWatchBindings.Binding binding : bindings) {
			String[] name = TimeWatch.bindingDisplayName(player, binding);

			keys.add(name[0]);
			texts.add(name[1]);
			// 三态下拉能不能点，由这里一处决定（判不出 → false → 客户端置灰）
			hosts.add(Boolean.valueOf(TimeWatch.isGtInjectionHost(player, binding)));
		}

		nameKeys = Collections.unmodifiableList(keys);
		nameTexts = Collections.unmodifiableList(texts);
		gtHosts = Collections.unmodifiableList(hosts);
		budgetMs = TimeWatchPlayerData.getBudgetMs(player);
		// 当前实际预算就是软刹车的结果（规格 22.1），换算成毫秒给面板显示
		budgetCurrentMs = (float) (TimeWatch.budgetNanos(player) / (double) TimeWatch.TICK_BUDGET_NANOS);
		mspt = (float) MeasuredPollAccelerator.Safety.getMspt();
		lastTickMs = (float) MeasuredPollAccelerator.Safety.getLastTickMs();
		targetMspt = (float) ProjectEConfig.timeWatchTargetMspt;
		overloadTicks = MeasuredPollAccelerator.Safety.getOverloadTicks();
		tripped = MeasuredPollAccelerator.Safety.isTripped();
		cooldownMs = (float) MeasuredPollAccelerator.Safety.getRemainingCooldownMs();
	}

	@Override
	public void fromBytes(ByteBuf buf) {
		globalSpeed = buf.readInt();
		budgetMs = buf.readInt();
		budgetCurrentMs = buf.readFloat();
		mspt = buf.readFloat();
		lastTickMs = buf.readFloat();
		targetMspt = buf.readFloat();
		overloadTicks = buf.readInt();
		tripped = buf.readBoolean();
		cooldownMs = buf.readFloat();
		storedEU = readAmount(buf);
		capacityEU = readAmount(buf);
		// 新增的字段一律追加在既有字段之后：两端同一个 jar，不需要兼容层，
		// 但把新字段插在中间会让「行号对得上」的线下排查全部失效
		mode = TimeWatchBindings.clampMode(buf.readByte());
		worldMode = TimeWatchTemporal.clampWorldMode(buf.readByte());
		tempTier = TimeWatchTemporal.clampTier(buf.readByte());

		int boostCount = buf.readInt();

		if (boostCount < 0 || boostCount > TimeWatchTemporal.MAX_TEMP_BOOSTS) boostCount = 0;

		List<TimeWatchTemporal.TempBoost> boosts = new ArrayList<>(boostCount);

		for (int i = 0; i < boostCount; i++) {
			int dimension = buf.readInt();
			int x = buf.readInt();
			int y = buf.readInt();
			int z = buf.readInt();
			int ticks = buf.readInt();
			// 这一条自己的倍率（1..256；0 = 旧档没记过 → 运行时退回通用倍率）。
			// 追加在每条记录末尾，与前五个字段不交叉。
			int rate = buf.readInt();

			if (ticks <= 0) continue;

			boosts.add(new TimeWatchTemporal.TempBoost(dimension, x, y, z, ticks, rate));
		}

		tempBoosts = Collections.unmodifiableList(boosts);

		int size = buf.readInt();

		if (size < 0 || size > MAX_ENTRIES) size = 0;

		List<TimeWatchBindings.Binding> list = new ArrayList<>(size);
		List<String> keys = new ArrayList<>(size);
		List<String> texts = new ArrayList<>(size);
		List<Boolean> hosts = new ArrayList<>(size);

		for (int i = 0; i < size; i++) {
			int dimension = buf.readInt();
			int x = buf.readInt();
			int y = buf.readInt();
			int z = buf.readInt();
			// 倍率走 short：上限抬到 256 之后 byte（有符号，最大 127）装不下，
			// 其他字段的类型与顺序一律不动，两端同一个 jar，不需要兼容层
			int speed = buf.readShort();
			// 模式紧跟倍率之后：一条绑定「属于哪一页」是它自己的属性，紧挨着倍率比塞在名字后面好读
			int bindingMode = TimeWatchBindings.clampMode(buf.readByte());
			int type = buf.readByte();
			boolean extreme = buf.readByte() != 0;
			boolean siphon = buf.readByte() != 0;
			String key = readName(buf);
			String text = readName(buf);
			// 两个新字节追加在每条绑定的末尾：
			// accelMode = 加速方式（0 自动 / 1 跳进度 / 2 逐 tick），gtHost = 这条是不是 GT 注入宿主
			int accelMode = buf.readByte();
			boolean gtHost = buf.readByte() != 0;
			list.add(new TimeWatchBindings.Binding(bindingMode, dimension, x, y, z, speed, type, extreme, siphon, accelMode));
			keys.add(key);
			texts.add(text);
			hosts.add(Boolean.valueOf(gtHost));
		}

		bindings = Collections.unmodifiableList(list);
		nameKeys = Collections.unmodifiableList(keys);
		nameTexts = Collections.unmodifiableList(texts);
		gtHosts = Collections.unmodifiableList(hosts);

		// 包级新字段追加在整份绑定列表之后（与上面的老字段不交叉）
		focusIndex = buf.readInt();
		tempRate = TimeWatchTemporal.clampTempRate(buf.readInt());
	}

	@Override
	public void toBytes(ByteBuf buf) {
		buf.writeInt(globalSpeed);
		buf.writeInt(budgetMs);
		buf.writeFloat(budgetCurrentMs);
		buf.writeFloat(mspt);
		buf.writeFloat(lastTickMs);
		buf.writeFloat(targetMspt);
		buf.writeInt(overloadTicks);
		buf.writeBoolean(tripped);
		buf.writeFloat(cooldownMs);
		writeAmount(buf, storedEU);
		writeAmount(buf, capacityEU);

		buf.writeByte(mode);
		buf.writeByte(worldMode);
		buf.writeByte(tempTier);
		buf.writeInt(tempBoosts.size());

		for (TimeWatchTemporal.TempBoost boost : tempBoosts) {
			buf.writeInt(boost.getDimension());
			buf.writeInt(boost.getX());
			buf.writeInt(boost.getY());
			buf.writeInt(boost.getZ());
			buf.writeInt(boost.getRemainingTicks());
			buf.writeInt(boost.getRate());
		}

		buf.writeInt(bindings.size());

		for (int i = 0; i < bindings.size(); i++) {
			TimeWatchBindings.Binding binding = bindings.get(i);
			buf.writeInt(binding.getDimension());
			buf.writeInt(binding.getX());
			buf.writeInt(binding.getY());
			buf.writeInt(binding.getZ());
			buf.writeShort(binding.getSpeed());
			buf.writeByte(binding.getMode());
			buf.writeByte(binding.getType());
			buf.writeByte(binding.isExtreme() ? 1 : 0);
			buf.writeByte(binding.isSiphon() ? 1 : 0);
			writeName(buf, i < nameKeys.size() ? nameKeys.get(i) : null);
			writeName(buf, i < nameTexts.size() ? nameTexts.get(i) : null);
			// 追加在每条末尾：加速方式 + 「是不是 GT 注入宿主」
			buf.writeByte(binding.getAccelMode());
			buf.writeByte(Boolean.TRUE.equals(getGtHost(i)) ? 1 : 0);
		}

		// 包级新字段：面板定位目标 + 临时加速输入框的倍率
		buf.writeInt(focusIndex);
		buf.writeInt(tempRate);
	}

	/** 逐条取「是不是 GT 宿主」；越界按 false（宁可置灰，也不给出一个点了没反应的开关）。 */
	private Boolean getGtHost(int index) {
		return index < 0 || index >= gtHosts.size() ? Boolean.FALSE : gtHosts.get(index);
	}

	/**
	 * 显示名：(名字长度上限 + 余量)。两端都截断，异常包塞不进超长字符串。
	 */
	private static void writeName(ByteBuf buf, String name) {
		if (name == null || name.length() > MAX_NAME_CHARS) name = "";

		ByteBufUtils.writeUTF8String(buf, name);
	}

	private static String readName(ByteBuf buf) {
		String name = ByteBufUtils.readUTF8String(buf);

		if (name == null) return "";

		return name.length() > MAX_NAME_CHARS ? name.substring(0, MAX_NAME_CHARS) : name;
	}

	/**
	 * BigInteger 不能直接进包：写十进制字符串，读回来再解析。
	 */
	private static void writeAmount(ByteBuf buf, BigInteger amount) {
		String text = amount == null ? "0" : amount.toString();

		if (text.length() > MAX_AMOUNT_CHARS) text = "0";

		ByteBufUtils.writeUTF8String(buf, text);
	}

	private static BigInteger readAmount(ByteBuf buf) {
		String text = ByteBufUtils.readUTF8String(buf);

		if (text == null || text.isEmpty() || text.length() > MAX_AMOUNT_CHARS) return BigInteger.ZERO;

		try {
			BigInteger value = new BigInteger(text.trim());

			return value.signum() < 0 ? BigInteger.ZERO : value;
		} catch (NumberFormatException e) {
			return BigInteger.ZERO;
		}
	}

	@Override
	public IMessage onMessage(TimeWatchSyncPKT message, MessageContext ctx) {
		clientGlobalSpeed = message.globalSpeed;
		clientMode = message.mode;
		clientWorldMode = message.worldMode;
		clientTempTier = message.tempTier;
		clientTempRate = message.tempRate;
		clientStoredEU = message.storedEU;
		clientCapacityEU = message.capacityEU;
		clientBindings = message.bindings;
		clientTempBoosts = message.tempBoosts;
		clientNameKeys = message.nameKeys;
		clientNameTexts = message.nameTexts;
		clientGtHosts = message.gtHosts;
		clientBudgetMs = message.budgetMs;
		clientBudgetCurrentMs = message.budgetCurrentMs;
		clientMspt = message.mspt;
		clientLastTickMs = message.lastTickMs;
		clientTargetMspt = message.targetMspt;
		clientOverloadTicks = message.overloadTicks;
		clientTripped = message.tripped;
		clientCooldownMs = message.cooldownMs;
		clientRevision++;

		// ★ 必须排在最后：面板一打开就按 revision 去读上面这一整份快照，早一步调用会读到上一份数据
		//   （行序、名字、gtHost 全是旧的，于是「定位到第 3 行」定到别人身上）。
		if (message.focusIndex >= 0 && ctx.side == Side.CLIENT) {
			GUITimeWatch.openFromServer(message.mode, message.focusIndex);
		}

		return null;
	}

	public static int getClientGlobalSpeed() {
		return clientGlobalSpeed;
	}

	/** 这份快照对应怀表的哪个模式（= 面板该显示哪一页 = 物品 damage）。 */
	public static int getClientMode() {
		return clientMode;
	}

	/** 世界时间页的五态（{@link TimeWatchTemporal#WORLD_OFF} 等）。 */
	public static int getClientWorldMode() {
		return clientWorldMode;
	}

	/** 服务端记的时长档；面板自己那份是点下去时的即时反馈，两者用同一个 clamp。 */
	public static int getClientTempTier() {
		return clientTempTier;
	}

	/** 临时加速页输入框里的倍率（服务端那份）。 */
	public static int getClientTempRate() {
		return clientTempRate;
	}

	/**
	 * 第 {@code index} 条绑定是不是 GT 注入宿主。false = 走兜底重放，「加速方式」下拉必须整条置灰。
	 */
	public static boolean getClientGtHost(int index) {
		return index >= 0 && index < clientGtHosts.size() && Boolean.TRUE.equals(clientGtHosts.get(index));
	}

	/** 正在生效的临时加速（最多 8 条），只读。 */
	public static List<TimeWatchTemporal.TempBoost> getClientTempBoosts() {
		return clientTempBoosts;
	}

	public static BigInteger getClientStoredEU() {
		return clientStoredEU;
	}

	public static BigInteger getClientCapacityEU() {
		return clientCapacityEU;
	}

	public static List<TimeWatchBindings.Binding> getClientBindings() {
		return clientBindings;
	}

	/**
	 * 第 {@code index} 条绑定的未本地化名 key（GT 机器名），没有就返回空串。
	 * 客户端优先拿它去 {@code StatCollector} 翻，翻不出来再用 {@link #getClientNameText(int)}。
	 */
	public static String getClientNameKey(int index) {
		return index < 0 || index >= clientNameKeys.size() ? "" : clientNameKeys.get(index);
	}

	/**
	 * 第 {@code index} 条绑定的服务端本地化文本。客户端翻不出 key 时用它兜底，
	 * 两者都为空就只剩坐标。
	 */
	public static String getClientNameText(int index) {
		return index < 0 || index >= clientNameTexts.size() ? "" : clientNameTexts.get(index);
	}

	public static int getClientRevision() {
		return clientRevision;
	}

	public static int getClientBudgetMs() {
		return clientBudgetMs;
	}

	/** 当前实际预算（毫秒）：软刹车算出来的值，会随 MSPT 浮动（规格 22.5）。 */
	public static float getClientBudgetCurrentMs() {
		return clientBudgetCurrentMs;
	}

	public static boolean getClientTripped() {
		return clientTripped;
	}

	public static float getClientMspt() {
		return clientMspt;
	}

	/**
	 * 上一 tick 的实测耗时（毫秒，规格 22.9）。这是熔断的<b>判据量</b>：面板熔断行必须显示它，
	 * 否则会出现「面板说已熔断、可见的 100 tick 平均值却只有 20 多毫秒」的自相矛盾。
	 */
	public static float getClientLastTickMs() {
		return clientLastTickMs;
	}

	/** 软刹车目标 tick 时间（毫秒，规格 22.1）。 */
	public static float getClientTargetMspt() {
		return clientTargetMspt;
	}

	/** 连续超过硬上限的 tick 数（规格 22.4 的 GUI 报告之一）。 */
	public static int getClientOverloadTicks() {
		return clientOverloadTicks;
	}

	public static float getClientCooldownMs() {
		return clientCooldownMs;
	}
}
