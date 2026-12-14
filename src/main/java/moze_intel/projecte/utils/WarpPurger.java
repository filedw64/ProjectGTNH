package moze_intel.projecte.utils;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;

import cpw.mods.fml.common.Loader;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;

/**
 * 扭曲清除：临时 10s / 粘性 30s / 永久 60s 各清 1 点，全部走反射——Thaumcraft 不在时整类沉默。
 *
 * <p>句柄是<b>惰性</b>解析的：第一次 {@link #tick} 才动手，失败最多重试 {@link #MAX_ATTEMPTS} 次，每次打一行警告；
 * 这几次用完就彻底停用并沉默——既不会"一次失败就永久失效、现场无从排查"，也不会每 tick 刷日志。
 * TC 没装时既不解析也不打日志。</p>
 */
public final class WarpPurger
{
	/** {@code thaumcraft.common.Thaumcraft}：{@code proxy} 字段和两个加 warp 的静态方法都在它上面。 */
	private static final String THAUMCRAFT = "thaumcraft.common.Thaumcraft";
	private static final String PROXY_FIELD = "proxy";
	/** TC4 的知识对象；TC5 的 {@code IPlayerKnowledge} 在这里不存在。 */
	private static final String PLAYER_KNOWLEDGE = "thaumcraft.common.lib.research.PlayerKnowledge";
	private static final String GET_KNOWLEDGE = "getPlayerKnowledge";
	private static final String PACKET_SYNC_WARP = "thaumcraft.common.lib.network.playerdata.PacketSyncWarp";
	private static final String PACKET_HANDLER = "thaumcraft.common.lib.network.PacketHandler";

	/** 三类扭曲的间隔（tick）：0 临时 / 1 粘性 / 2 永久。 */
	private static final int[] PERIOD = {200, 600, 1200};

	/** 每类的"下次可清时刻"，键弱引用玩家，下线自然回收。 */
	private static final Map<EntityPlayer, long[]> NEXT = new WeakHashMap<EntityPlayer, long[]>();

	/** 反射解析的容忍次数：用完就彻底停用，此后连日志都不再打。 */
	private static final int MAX_ATTEMPTS = 3;

	private static boolean resolved;
	private static boolean disabled;
	private static int attempts;

	private static Object proxy;
	private static Method getKnowledge;
	private static Method getTemp;
	private static Method getSticky;
	private static Method setSticky;
	private static Method getPerm;
	private static Method setPerm;
	/** 计数同步是可选的：TC 侧没有这两个方法时只清扭曲，不清计数。 */
	private static Method getTotal;
	private static Method setCounter;
	private static Method addWarp;
	private static Object packetHandler;
	private static Method sendTo;
	private static Constructor<?> syncWarp;

	/**
	 * 惰性解析：第一次 tick 才动手，失败最多重试 {@link #MAX_ATTEMPTS} 次，每次打一行警告，用完即沉默。
	 *
	 * <p>用 {@code Throwable} 兜底是有意的：缺依赖时 {@code Class.forName} 抛的是
	 * {@code NoClassDefFoundError}，不是 {@code Exception}。</p>
	 */
	private static boolean ensureResolved()
	{
		if (disabled)
			return false;

		if (resolved)
			return true;

		if (attempts >= MAX_ATTEMPTS)
			return false;

		// 没装 TC 就一次都不解析、一行日志都不打（未装的可选模组必须静默）
		if (!Loader.isModLoaded("Thaumcraft"))
		{
			disabled = true;
			return false;
		}

		attempts++;

		try
		{
			resolve();
			resolved = true;
			return true;
		}
		catch (Throwable broken)
		{
			PELogger.logWarn("[ProjectE] WarpPurger: Thaumcraft reflection unavailable (%d/%d): %s",
				Integer.valueOf(attempts), Integer.valueOf(MAX_ATTEMPTS),
				broken.getClass().getName() + ": " + broken.getMessage());

			if (attempts >= MAX_ATTEMPTS)
				disabled = true;

			return false;
		}
	}

	/** 解析全部句柄；任何一步缺失都抛给 {@link #ensureResolved} 去计数重试。 */
	private static void resolve() throws Throwable
	{
		final Class<?> main = Class.forName(THAUMCRAFT);
		proxy = main.getField(PROXY_FIELD).get(null);
		getKnowledge = proxy.getClass().getMethod(GET_KNOWLEDGE);

		final Class<?> knowledge = Class.forName(PLAYER_KNOWLEDGE);
		getTemp = knowledge.getMethod("getWarpTemp", String.class);
		getSticky = knowledge.getMethod("getWarpSticky", String.class);
		getPerm = knowledge.getMethod("getWarpPerm", String.class);
		setPerm = knowledge.getMethod("setWarpPerm", String.class, int.class);
		setSticky = knowledge.getMethod("setWarpSticky", String.class, int.class);

		// 只有临时扭曲还走官方通道（它对负值不弹聊天消息）；粘性/永久都写回知识对象
		addWarp = main.getMethod("addWarpToPlayer", EntityPlayer.class, int.class, boolean.class);

		final Class<?> packet = Class.forName(PACKET_SYNC_WARP);

		for (Constructor<?> ctor : packet.getConstructors())
		{
			final Class<?>[] args = ctor.getParameterTypes();

			if (args.length == 2 && args[1] == byte.class && args[0].isAssignableFrom(EntityPlayerMP.class))
				syncWarp = ctor;
		}

		packetHandler = Class.forName(PACKET_HANDLER).getField("INSTANCE").get(null);

		for (Method method : packetHandler.getClass().getMethods())
		{
			final Class<?>[] args = method.getParameterTypes();

			if ("sendTo".equals(method.getName()) && args.length == 2 && args[0].isAssignableFrom(packet)
				&& args[1].isAssignableFrom(EntityPlayerMP.class))
				sendTo = method;
		}

		try
		{
			getTotal = knowledge.getMethod("getWarpTotal", String.class);
			setCounter = knowledge.getMethod("setWarpCounter", String.class, int.class);
		}
		catch (Throwable missing)
		{
			// 可选：没有这两个方法就只清扭曲，不同步计数
			getTotal = null;
			setCounter = null;
		}

		if (syncWarp == null || sendTo == null)
			throw new NoSuchMethodException("PacketSyncWarp/PacketHandler handles not found");
	}

	/** 服务端每 tick 一次，由戴着头盔且开着 {@code WARP_PURGE} 的玩家走进来。 */
	public static void tick(EntityPlayerMP player)
	{
		if (!ensureResolved())
			return;

		final long now = player.worldObj.getTotalWorldTime();
		long[] next = NEXT.get(player);

		if (next == null)
		{
			// 第一次戴上来只记起点：三类各等满一个周期才动第一手
			NEXT.put(player, new long[] {now + PERIOD[0], now + PERIOD[1], now + PERIOD[2]});
			return;
		}

		final String name = player.getCommandSenderName();

		try
		{
			final Object knowledge = getKnowledge.invoke(proxy);

			if (knowledge == null)
				return;

			if (now >= next[0])
			{
				next[0] = now + PERIOD[0];

				// 官方通道自己发包，递减到 0 由它自己夹住
				if (warp(knowledge, getTemp, name) > 0)
					addWarp.invoke(null, player, Integer.valueOf(-1), Boolean.TRUE);
			}

			if (now >= next[1])
			{
				next[1] = now + PERIOD[1];
				purgeSticky(player, knowledge, name);
			}

			if (now >= next[2])
			{
				next[2] = now + PERIOD[2];
				purgePerm(player, knowledge, name);
			}
		}
		catch (Throwable broken)
		{
			// 运行期异常也只报一次：报完就停用，绝不每 tick 抛一次
			disabled = true;
			PELogger.logWarn("[ProjectE] WarpPurger: disabled after runtime failure: %s",
				broken.getClass().getName() + ": " + broken.getMessage());
		}
	}

	/** 永久扭曲：没有减 API，只能写回知识对象，再由一个包把客户端数字拉下来。 */
	private static void purgePerm(EntityPlayerMP player, Object knowledge, String name) throws Exception
	{
		final int perm = warp(knowledge, getPerm, name);

		if (perm <= 0)
			return;

		setPerm.invoke(knowledge, name, Integer.valueOf(perm - 1));
		syncCounter(knowledge, name);

		// 0 = 永久；setWarp* 只写服务端，不发这一包客户端 UI 不会变
		sendTo.invoke(packetHandler, syncWarp.newInstance(player, Byte.valueOf((byte) 0)), player);
	}

	/**
	 * 粘性扭曲：和永久一样静默写回知识对象。
	 *
	 * <p>不能用官方那个"加粘性"方法：它内部发的 {@code PacketWarpMessage((byte) 1, -1)} 对负值
	 * <b>无条件</b>弹一条 {@code tc.removewarpsticky} 聊天消息，玩家每 30 秒被刷一条。</p>
	 */
	private static void purgeSticky(EntityPlayerMP player, Object knowledge, String name) throws Exception
	{
		final int sticky = warp(knowledge, getSticky, name);

		if (sticky <= 0)
			return;

		setSticky.invoke(knowledge, name, Integer.valueOf(sticky - 1));
		syncCounter(knowledge, name);

		// 1 = 粘性；同样不发包客户端 UI 不会变
		sendTo.invoke(packetHandler, syncWarp.newInstance(player, Byte.valueOf((byte) 1)), player);
	}

	/** 计数同步：TC 侧没有这两个方法时跳过，只清扭曲不清计数。 */
	private static void syncCounter(Object knowledge, String name) throws Exception
	{
		if (getTotal != null && setCounter != null)
			setCounter.invoke(knowledge, name, getTotal.invoke(knowledge, name));
	}

	/** 某一类扭曲的当前值，取不到就当 0（不清）。 */
	private static int warp(Object knowledge, Method getter, String name) throws Exception
	{
		final Object amount = getter.invoke(knowledge, name);

		return amount instanceof Integer ? ((Integer) amount).intValue() : 0;
	}

	private WarpPurger()
	{
	}
}
