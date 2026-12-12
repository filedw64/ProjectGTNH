package moze_intel.projecte.gameObjs.items.timewatch;

import moze_intel.projecte.config.ProjectEConfig;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * C1 玩家数据层。
 * <p>
 * 额度、容量与绑定列表一律挂在玩家身上：{@code ForgeData -> PlayerPersisted -> "timewatch"}。
 * 同一玩家的所有怀表共享这一份数据，怀表物品自己的 NBT 里不存这两类数据（D2 / D3）。
 * <p>
 * 持久化链路：{@link EntityPlayer#PERSISTED_NBT_TAG} 活在 Forge 的 customEntityData 里，
 * 写盘时作为 "ForgeData" 落下，{@code EntityPlayer#clonePlayer} 又会显式复制它，所以死亡重生不丢。
 * <p>
 * 额度全程 BigInteger；NBT 只认基础类型，所以额度写成十进制字符串（D4）。
 * 读一律返回不可变视图或副本，绝不把内部列表交给调用方。
 */
public final class TimeWatchPlayerData {

	public static final String NBT_ROOT = "timewatch";
	/** 十进制字符串，BigInteger */
	public static final String NBT_STORED_EU = "storedEU";
	/** 十进制字符串，BigInteger；缺省取配置 */
	public static final String NBT_CAPACITY = "capacity";
	public static final String NBT_BINDINGS = "bindings";
	/** 全局倍率：与绑定一起放玩家身上，同一玩家的怀表共享同一倍率 */
	public static final String NBT_GLOBAL_SPEED = "globalSpeed";
	/** 玩家在面板里选的普通方块加速预算档位（毫秒，规格 21.4） */
	public static final String NBT_BUDGET_MS = "budgetMs";
	/**
	 * 世界时间页的五态（倒流/静止/减速/加速 + 不干预），见 {@link TimeWatchTemporal}。
	 * 与怀表的 mode（item damage）<b>无关</b>：切到哪一页都不影响世界时间的效果，反之亦然。
	 */
	public static final String NBT_WORLD_MODE = "worldMode";
	/** 临时加速页选中的时长档（0..5）。客户端那份是显示用的，服务端这份是应用时的权威副本。 */
	public static final String NBT_TEMP_TIER = "tempTier";
	/**
	 * 临时加速页输入框里那个倍率（1..256）。它只是「下一条上车时用的值」：
	 * 真正生效的是每条记录自己存的那个 {@code rate}（见 {@link #NBT_TEMP_BOOSTS}），
	 * 所以改这个值不会回头改已经付过钱的那几条。
	 */
	public static final String NBT_TEMP_RATE = "tempRate";
	/** 临时加速目标表：每条 {dim,x,y,z,ticks,rate}，最多 {@link TimeWatchTemporal#MAX_TEMP_BOOSTS} 条 */
	public static final String NBT_TEMP_BOOSTS = "tempBoosts";
	/**
	 * 「加速上限」输入框的范围（毫秒）。<b>1..10</b>：它只是<b>上限</b>，
	 * 真正生效的是 {@code TimeWatch.budgetNanos} 里那个按 MSPT 余量算出来的软刹车结果，
	 * 所以放宽上限不会让服务器多吃一份预算——MSPT 一高，预算照样被压下去。
	 */
	public static final int MIN_BUDGET_MS = 1;
	public static final int MAX_BUDGET_MS = 10;

	private static final String KEY_MODE = "mode";
	private static final String KEY_DIM = "dim";
	private static final String KEY_X = "x";
	private static final String KEY_Y = "y";
	private static final String KEY_Z = "z";
	private static final String KEY_SPEED = "speed";
	private static final String KEY_TYPE = "type";
	private static final String KEY_TICKS = "ticks";
	/** 极限加速开关：逐机器，缺省 false（规格 9.1） */
	private static final String KEY_EXTREME = "extreme";
	/** [汲取] 开关：逐机器，缺省 false（旧档没有这个键，getBoolean 缺省就返回 false） */
	private static final String NBT_SIPHON = "siphon";
	/** 加速方式（0 自动 / 1 跳进度 / 2 逐 tick）：逐机器，缺省 0 = 旧语义 */
	private static final String KEY_ACCEL_MODE = "accelMode";
	/** 一条临时加速记录自己的倍率（1..256）；缺省 0 = 旧档没记过，运行时退回通用倍率 */
	private static final String KEY_RATE = "rate";
	// NBTTagCompound.hasKey/getTagList 的类型参数
	private static final int TAG_COMPOUND = 10;
	private static final int TAG_LIST = 9;

	private TimeWatchPlayerData() {}

	/**
	 * 只读访问：数据不存在时返回 null，避免仅仅读一次就给每个玩家塞两个空复合标签。
	 */
	private static NBTTagCompound peek(EntityPlayer player) {
		if (player == null) return null;

		NBTTagCompound data = player.getEntityData();

		if (!data.hasKey(EntityPlayer.PERSISTED_NBT_TAG, TAG_COMPOUND)) return null;

		NBTTagCompound persisted = data.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);

		return persisted.hasKey(NBT_ROOT, TAG_COMPOUND) ? persisted.getCompoundTag(NBT_ROOT) : null;
	}

	/**
	 * 可写访问：把 {@code ForgeData -> PlayerPersisted -> timewatch} 这条链补全并返回最内层的标签。
	 * 返回值是玩家数据树里那个真实对象，改它就是改存档。
	 */
	private static NBTTagCompound root(EntityPlayer player) {
		NBTTagCompound data = player.getEntityData();

		if (!data.hasKey(EntityPlayer.PERSISTED_NBT_TAG, TAG_COMPOUND))
			data.setTag(EntityPlayer.PERSISTED_NBT_TAG, new NBTTagCompound());

		NBTTagCompound persisted = data.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);

		if (!persisted.hasKey(NBT_ROOT, TAG_COMPOUND))
			persisted.setTag(NBT_ROOT, new NBTTagCompound());

		return persisted.getCompoundTag(NBT_ROOT);
	}

	// ---------------------------------------------------------------- 额度

	public static BigInteger getStoredEU(EntityPlayer player) {
		return readAmount(peek(player), NBT_STORED_EU, BigInteger.ZERO);
	}

	/**
	 * 写回额度，clamp 到 [ZERO, capacity]。
	 */
	public static void setStoredEU(EntityPlayer player, BigInteger amount) {
		if (player == null || amount == null) return;

		BigInteger clamped = amount.max(BigInteger.ZERO).min(getCapacity(player));

		root(player).setString(NBT_STORED_EU, clamped.toString());
	}

	public static BigInteger getCapacity(EntityPlayer player) {
		return readAmount(peek(player), NBT_CAPACITY, configCapacity());
	}

	public static void setCapacity(EntityPlayer player, BigInteger capacity) {
		if (player == null || capacity == null) return;

		root(player).setString(NBT_CAPACITY, capacity.max(BigInteger.ZERO).toString());
	}

	/**
	 * 注入能量，返回实际接受量（受容量余量限制）。amount <= 0 不接受。
	 */
	public static BigInteger acceptEU(EntityPlayer player, BigInteger amount) {
		if (player == null || amount == null || amount.signum() <= 0) return BigInteger.ZERO;

		BigInteger stored = getStoredEU(player);
		BigInteger room = getCapacity(player).subtract(stored).max(BigInteger.ZERO);
		BigInteger accepted = amount.min(room);

		if (accepted.signum() <= 0) return BigInteger.ZERO;

		setStoredEU(player, stored.add(accepted));

		return accepted;
	}

	private static BigInteger configCapacity() {
		BigInteger capacity = ProjectEConfig.timeWatchCapacityEU;

		return capacity == null || capacity.signum() < 0 ? BigInteger.ZERO : capacity;
	}

	/**
	 * 读十进制字符串。键缺失或内容损坏按 fallback 处理，负数归零，绝不抛异常。
	 */
	private static BigInteger readAmount(NBTTagCompound tag, String key, BigInteger fallback) {
		if (tag == null || !tag.hasKey(key)) return fallback;

		String raw = tag.getString(key);

		if (raw == null || raw.isEmpty()) return fallback;

		try {
			BigInteger value = new BigInteger(raw.trim());

			return value.signum() < 0 ? BigInteger.ZERO : value;
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	// ---------------------------------------------------------------- 全局倍率

	public static int getGlobalSpeed(EntityPlayer player) {
		NBTTagCompound tag = peek(player);

		if (tag == null || !tag.hasKey(NBT_GLOBAL_SPEED)) return TimeWatchBindings.MIN_SPEED;

		// 通用倍率自身只能是 1..16：0 是「跟随」的标记，不能拿来当兜底值（规格 17.1/17.2）
		return TimeWatchBindings.clampGlobal(tag.getInteger(NBT_GLOBAL_SPEED));
	}

	public static void setGlobalSpeed(EntityPlayer player, int speed) {
		if (player == null) return;

		root(player).setInteger(NBT_GLOBAL_SPEED, TimeWatchBindings.clampGlobal(speed));
	}

	// ---------------------------------------------------------------- 全局预算（规格 21.4）

	/**
	 * 普通方块加速的全局预算（毫秒）。玩家没选过就跟随配置；选过的值一律夹到 1..10。
	 * <p>
	 * <b>为什么不再用 {@code snapBudgetMs} 折档位</b>：预算是输入框（1..10 任意整数），
	 * 折到 {1,2,5} 会让玩家填的 3 静默变成 2、填的 10 变成 5。夹取点只有 {@link #clampBudgetMs} 一处，
	 * 面板与服务端读的是同一个函数，不会出现「填 7 显示 7、实际按 5 跑」。
	 */
	public static int getBudgetMs(EntityPlayer player) {
		NBTTagCompound tag = peek(player);

		if (tag == null || !tag.hasKey(NBT_BUDGET_MS)) {
			// 没选过：配置里那个默认值本身仍是 1/2/5 三档之一，直接夹一道防止手改配置文件
			return clampBudgetMs(ProjectEConfig.timeWatchBudgetMs);
		}

		return clampBudgetMs(tag.getInteger(NBT_BUDGET_MS));
	}

	public static void setBudgetMs(EntityPlayer player, int millis) {
		if (player == null) return;

		root(player).setInteger(NBT_BUDGET_MS, clampBudgetMs(millis));
	}

	/** 预算夹取：1..10 毫秒。它只是上限，MSPT 余量仍会把它往下压（软刹车）。 */
	public static int clampBudgetMs(int millis) {
		return Math.max(MIN_BUDGET_MS, Math.min(MAX_BUDGET_MS, millis));
	}

	// ---------------------------------------------------------------- 世界时间页（五态）

	public static int getWorldMode(EntityPlayer player) {
		NBTTagCompound tag = peek(player);

		if (tag == null || !tag.hasKey(NBT_WORLD_MODE)) return TimeWatchTemporal.WORLD_OFF;

		// 读坏的值一律折回「不干预」：宁可不干预，也不能变成某个玩家看不懂的加速
		return TimeWatchTemporal.clampWorldMode(tag.getInteger(NBT_WORLD_MODE));
	}

	public static void setWorldMode(EntityPlayer player, int mode) {
		if (player == null) return;

		root(player).setInteger(NBT_WORLD_MODE, TimeWatchTemporal.clampWorldMode(mode));
	}

	// ---------------------------------------------------------------- 临时加速页

	public static int getTempTier(EntityPlayer player) {
		NBTTagCompound tag = peek(player);

		if (tag == null || !tag.hasKey(NBT_TEMP_TIER)) return 0;

		return TimeWatchTemporal.clampTier(tag.getInteger(NBT_TEMP_TIER));
	}

	public static void setTempTier(EntityPlayer player, int tier) {
		if (player == null) return;

		root(player).setInteger(NBT_TEMP_TIER, TimeWatchTemporal.clampTier(tier));
	}

	/** 临时加速页输入框里那个倍率（下一条上车时写进记录）。缺省 1 = 最保守。 */
	public static int getTempRate(EntityPlayer player) {
		NBTTagCompound tag = peek(player);

		if (tag == null || !tag.hasKey(NBT_TEMP_RATE)) return TimeWatchTemporal.MIN_TEMP_RATE;

		return TimeWatchTemporal.clampTempRate(tag.getInteger(NBT_TEMP_RATE));
	}

	public static void setTempRate(EntityPlayer player, int rate) {
		if (player == null) return;

		root(player).setInteger(NBT_TEMP_RATE, TimeWatchTemporal.clampTempRate(rate));
	}

	/** 不可变视图：调用方拿不到内部列表。 */
	public static List<TimeWatchTemporal.TempBoost> getTempBoosts(EntityPlayer player) {
		List<TimeWatchTemporal.TempBoost> list = readTempBoosts(peek(player));

		return list.isEmpty()
			? Collections.<TimeWatchTemporal.TempBoost>emptyList()
			: Collections.unmodifiableList(list);
	}

	public static TimeWatchTemporal.TempBoost findTempBoost(EntityPlayer player, int dimension, int x, int y, int z) {
		for (TimeWatchTemporal.TempBoost boost : readTempBoosts(peek(player))) {
			if (boost.matches(dimension, x, y, z)) return boost;
		}

		return null;
	}

	/**
	 * 写一条临时加速。同一格再点一次是<b>续时长</b>（替换那一条），不占新名额。
	 * <p>
	 * 满 {@link TimeWatchTemporal#MAX_TEMP_BOOSTS} 条且不是续时长时返回 false，
	 * 调用方据此拒绝并提示——绝不顶掉已有的一条（那等于把玩家付过的钱悄悄退掉）。
	 * <p>
	 * {@code rate} 是<b>这一条自己的</b>倍率（上车那一刻定下来）：续时长时用新的 rate 覆盖，
	 * 因为玩家又付了一次钱、这一次是他现在填的那个数。
	 */
	public static boolean putTempBoost(EntityPlayer player, int dimension, int x, int y, int z, int ticks, int rate) {
		if (player == null || ticks <= 0) return false;

		List<TimeWatchTemporal.TempBoost> list = readTempBoosts(peek(player));

		for (int i = 0; i < list.size(); i++) {
			if (!list.get(i).matches(dimension, x, y, z)) continue;

			list.set(i, new TimeWatchTemporal.TempBoost(dimension, x, y, z, ticks, rate));
			writeTempBoosts(player, list);

			return true;
		}

		if (list.size() >= TimeWatchTemporal.MAX_TEMP_BOOSTS) return false;

		list.add(new TimeWatchTemporal.TempBoost(dimension, x, y, z, ticks, rate));
		writeTempBoosts(player, list);

		return true;
	}

	/** 旧签名（不带倍率）：倍率按「未指定」= 0 存，运行时退回通用倍率。 */
	public static boolean putTempBoost(EntityPlayer player, int dimension, int x, int y, int z, int ticks) {
		return putTempBoost(player, dimension, x, y, z, ticks, 0);
	}

	/** 收回某一格的临时加速（Shift+右键那一格）。没有这一条返回 false。 */
	public static boolean removeTempBoost(EntityPlayer player, int dimension, int x, int y, int z) {
		if (player == null) return false;

		List<TimeWatchTemporal.TempBoost> list = readTempBoosts(peek(player));

		for (int i = 0; i < list.size(); i++) {
			if (!list.get(i).matches(dimension, x, y, z)) continue;

			list.remove(i);
			writeTempBoosts(player, list);

			return true;
		}

		return false;
	}

	/** 整表写回（每 tick 递减剩余时间用）。空表不留在 NBT 里。 */
	public static void setTempBoosts(EntityPlayer player, List<TimeWatchTemporal.TempBoost> boosts) {
		if (player == null) return;

		writeTempBoosts(player, boosts == null
			? new ArrayList<TimeWatchTemporal.TempBoost>()
			: new ArrayList<>(boosts));
	}

	// ---------------------------------------------------------------- 绑定

	/**
	 * 不可变视图：调用方拿不到内部列表。
	 */
	public static List<TimeWatchBindings.Binding> getBindings(EntityPlayer player) {
		List<TimeWatchBindings.Binding> list = readBindings(peek(player));

		return list.isEmpty()
			? Collections.<TimeWatchBindings.Binding>emptyList()
			: Collections.unmodifiableList(list);
	}

	/**
	 * 某一个模式的绑定（不可变视图）。面板与同步包只认这一份：
	 * 它们给服务端的下标是「该模式里的第几条」，与本方法返回的列表下标一致。
	 */
	public static List<TimeWatchBindings.Binding> getBindings(EntityPlayer player, int mode) {
		List<TimeWatchBindings.Binding> all = readBindings(peek(player));
		int wanted = TimeWatchBindings.clampMode(mode);
		List<TimeWatchBindings.Binding> list = new ArrayList<>();

		for (TimeWatchBindings.Binding binding : all) {
			if (binding.getMode() == wanted) list.add(binding);
		}

		return list.isEmpty()
			? Collections.<TimeWatchBindings.Binding>emptyList()
			: Collections.unmodifiableList(list);
	}

	public static int size(EntityPlayer player) {
		return readBindings(peek(player)).size();
	}

	/** 某一个模式里有多少条（面板显示「加速目标 (n)」用）。 */
	public static int size(EntityPlayer player, int mode) {
		int wanted = TimeWatchBindings.clampMode(mode);
		int count = 0;

		for (TimeWatchBindings.Binding binding : readBindings(peek(player))) {
			if (binding.getMode() == wanted) count++;
		}

		return count;
	}

	public static TimeWatchBindings.Binding find(EntityPlayer player, int mode, int dimension, int x, int y, int z) {
		for (TimeWatchBindings.Binding binding : readBindings(peek(player))) {
			if (binding.matches(mode, dimension, x, y, z)) return binding;
		}

		return null;
	}

	/**
	 * 新增一条绑定。
	 * <p>
	 * 上限 {@code maxBindings} 是<b>全局</b>的（四个模式合计），不是每个模式各算一份：
	 * 一个数字更好向玩家解释，也更好向整合包作者解释——「这只能绑 N 个方块」而不是
	 * 「N 个方块乘以你切到过几个模式」。模式只决定这条绑定显示在哪一页。
	 * <p>
	 * 同一 {@code (mode, dim, x, y, z)} 已经绑过直接失败。
	 */
	public static boolean addBinding(EntityPlayer player, int mode, int dimension, int x, int y, int z, int speed, int type, int maxBindings) {
		if (player == null) return false;

		List<TimeWatchBindings.Binding> list = readBindings(peek(player));

		if (list.size() >= Math.max(1, maxBindings)) return false;

		for (TimeWatchBindings.Binding binding : list) {
			if (binding.matches(mode, dimension, x, y, z)) return false;
		}

		list.add(new TimeWatchBindings.Binding(mode, dimension, x, y, z, speed, type, false, false));
		writeBindings(player, list);

		return true;
	}

	/**
	 * 把「第 {@code mode} 个模式的第 index 条」翻译成整张表的绝对下标；越界返回 -1。
	 * <p>
	 * 面板只看得见自己那一页，它发的下标是页内序号，所以所有按条目的操作都必须先过这一层，
	 * 否则在有两条模式的表里会改到另一页的条目上。
	 */
	private static int absoluteIndex(List<TimeWatchBindings.Binding> all, int mode, int index) {
		if (index < 0) return -1;

		int wanted = TimeWatchBindings.clampMode(mode);
		int seen = 0;

		for (int i = 0; i < all.size(); i++) {
			if (all.get(i).getMode() != wanted) continue;

			if (seen == index) return i;

			seen++;
		}

		return -1;
	}

	/**
	 * 切换某条绑定的「极限加速」开关（逐机器，默认关）。
	 */
	public static boolean updateExtreme(EntityPlayer player, int mode, int index, boolean extreme) {
		if (player == null) return false;

		List<TimeWatchBindings.Binding> list = readBindings(peek(player));
		int at = absoluteIndex(list, mode, index);

		if (at < 0) return false;

		list.set(at, list.get(at).withExtreme(extreme));
		writeBindings(player, list);

		return true;
	}

	/**
	 * 切换某条绑定的 [汲取] 开关（逐机器，默认关）。打开后由服务端每秒把该方块抽干一次。
	 */
	public static boolean updateSiphon(EntityPlayer player, int mode, int index, boolean siphon) {
		if (player == null) return false;

		List<TimeWatchBindings.Binding> list = readBindings(peek(player));
		int at = absoluteIndex(list, mode, index);

		if (at < 0) return false;

		list.set(at, list.get(at).withSiphon(siphon));
		writeBindings(player, list);

		return true;
	}

	/**
	 * 切换某条绑定的加速方式（{@link TimeWatchBindings#ACCEL_AUTO} / JUMP / STEP）。
	 * 越界值在 {@link TimeWatchBindings#clampAccelMode} 折回 AUTO，所以坏包改不动任何一台机器的行为。
	 */
	public static boolean updateAccelMode(EntityPlayer player, int mode, int index, int accelMode) {
		if (player == null) return false;

		List<TimeWatchBindings.Binding> list = readBindings(peek(player));
		int at = absoluteIndex(list, mode, index);

		if (at < 0) return false;

		list.set(at, list.get(at).withAccelMode(accelMode));
		writeBindings(player, list);

		return true;
	}

	public static boolean removeBinding(EntityPlayer player, int mode, int index) {
		if (player == null) return false;

		List<TimeWatchBindings.Binding> list = readBindings(peek(player));
		int at = absoluteIndex(list, mode, index);

		if (at < 0) return false;

		list.remove(at);
		writeBindings(player, list);

		return true;
	}

	public static boolean updateSpeed(EntityPlayer player, int mode, int index, int speed) {
		if (player == null) return false;

		List<TimeWatchBindings.Binding> list = readBindings(peek(player));
		int at = absoluteIndex(list, mode, index);

		if (at < 0) return false;

		list.set(at, list.get(at).withSpeed(speed));
		writeBindings(player, list);

		return true;
	}

	public static boolean updateSpeed(EntityPlayer player, int mode, int dimension, int x, int y, int z, int speed) {
		if (player == null) return false;

		List<TimeWatchBindings.Binding> list = readBindings(peek(player));

		for (int i = 0; i < list.size(); i++) {
			if (!list.get(i).matches(mode, dimension, x, y, z)) continue;

			list.set(i, list.get(i).withSpeed(speed));
			writeBindings(player, list);

			return true;
		}

		return false;
	}

	private static List<TimeWatchBindings.Binding> readBindings(NBTTagCompound tag) {
		List<TimeWatchBindings.Binding> list = new ArrayList<>();

		if (tag == null || !tag.hasKey(NBT_BINDINGS, TAG_LIST)) return list;

		// getTagList 的第二个参数是「元素」类型，不是列表自身的类型：列表元素是复合标签，
		// 传 TAG_LIST(9) 会与 NBTTagList.getTagType()==10 不等而返回空表（读取永远为空）
		NBTTagList nbt = tag.getTagList(NBT_BINDINGS, TAG_COMPOUND);

		for (int i = 0; i < nbt.tagCount(); i++) {
			NBTTagCompound entry = nbt.getCompoundTagAt(i);

			// 旧数据没有 type 键，getInteger 缺省返回 0，即按「被加速的机器」读取；
			// 旧数据也没有 extreme 键，getBoolean 缺省返回 false，即「极限加速关」，正是默认值。
			// [汲取] 同理：NBTTagCompound.getBoolean 对缺失的键返回 false（它不是抛异常也不是读 0），
			// 所以旧档读出来一定是「关」，不需要任何版本迁移代码。
			// 旧数据里的 speed 若是阶段 A 写进去的通用倍率(1..16)，按「自定义」读取，仍然可用。
			// 旧数据也没有 mode 键：getInteger 缺省 0，但 0 是「世界时间页」，而旧档里的绑定全都
			// 属于 Tile 页，所以这里必须显式回退成 MODE_TILE（本模组未发布，不做迁移，只保证不读错页）。
			int mode = entry.hasKey(KEY_MODE)
				? entry.getInteger(KEY_MODE)
				: TimeWatchBindings.MODE_TILE;

			list.add(new TimeWatchBindings.Binding(
				mode,
				entry.getInteger(KEY_DIM),
				entry.getInteger(KEY_X),
				entry.getInteger(KEY_Y),
				entry.getInteger(KEY_Z),
				entry.getInteger(KEY_SPEED),
				entry.getInteger(KEY_TYPE),
				entry.getBoolean(KEY_EXTREME),
				entry.getBoolean(NBT_SIPHON),
				// 加速方式缺省 0 = 自动 = 加这个字段之前的语义（getInteger 对缺失的键返回 0）
				entry.getInteger(KEY_ACCEL_MODE)));
		}

		return list;
	}

	private static void writeBindings(EntityPlayer player, List<TimeWatchBindings.Binding> list) {
		NBTTagCompound tag = root(player);

		// 空列表不留在 NBT 里：没有该键就是未绑定
		if (list.isEmpty()) {
			tag.removeTag(NBT_BINDINGS);
			return;
		}

		NBTTagList nbt = new NBTTagList();

		for (TimeWatchBindings.Binding binding : list) {
			NBTTagCompound entry = new NBTTagCompound();
			entry.setInteger(KEY_MODE, binding.getMode());
			entry.setInteger(KEY_DIM, binding.getDimension());
			entry.setInteger(KEY_X, binding.getX());
			entry.setInteger(KEY_Y, binding.getY());
			entry.setInteger(KEY_Z, binding.getZ());
			entry.setInteger(KEY_SPEED, binding.getSpeed());
			entry.setInteger(KEY_TYPE, binding.getType());
			entry.setBoolean(KEY_EXTREME, binding.isExtreme());
			entry.setBoolean(NBT_SIPHON, binding.isSiphon());
			entry.setInteger(KEY_ACCEL_MODE, binding.getAccelMode());
			nbt.appendTag(entry);
		}

		tag.setTag(NBT_BINDINGS, nbt);
	}

	private static List<TimeWatchTemporal.TempBoost> readTempBoosts(NBTTagCompound tag) {
		List<TimeWatchTemporal.TempBoost> list = new ArrayList<>();

		if (tag == null || !tag.hasKey(NBT_TEMP_BOOSTS, TAG_LIST)) return list;

		NBTTagList nbt = tag.getTagList(NBT_TEMP_BOOSTS, TAG_COMPOUND);
		// 上限在读取这一侧再挡一次：存档被外部改过也不会有第 9 条跑起来
		int count = Math.min(nbt.tagCount(), TimeWatchTemporal.MAX_TEMP_BOOSTS);

		for (int i = 0; i < count; i++) {
			NBTTagCompound entry = nbt.getCompoundTagAt(i);
			int ticks = entry.getInteger(KEY_TICKS);

			// 已经到期的条目读出来直接丢掉，不留一条永远不生效的僵尸记录
			if (ticks <= 0) continue;

			list.add(new TimeWatchTemporal.TempBoost(
				entry.getInteger(KEY_DIM),
				entry.getInteger(KEY_X),
				entry.getInteger(KEY_Y),
				entry.getInteger(KEY_Z),
				ticks,
				// 旧档没有 rate 键：getInteger 缺省 0 = 「未指定」，运行时退回通用倍率
				entry.getInteger(KEY_RATE)));
		}

		return list;
	}

	private static void writeTempBoosts(EntityPlayer player, List<TimeWatchTemporal.TempBoost> list) {
		NBTTagCompound tag = root(player);

		if (list == null || list.isEmpty()) {
			tag.removeTag(NBT_TEMP_BOOSTS);
			return;
		}

		NBTTagList nbt = new NBTTagList();

		for (TimeWatchTemporal.TempBoost boost : list) {
			NBTTagCompound entry = new NBTTagCompound();
			entry.setInteger(KEY_DIM, boost.getDimension());
			entry.setInteger(KEY_X, boost.getX());
			entry.setInteger(KEY_Y, boost.getY());
			entry.setInteger(KEY_Z, boost.getZ());
			entry.setInteger(KEY_TICKS, boost.getRemainingTicks());
			entry.setInteger(KEY_RATE, boost.getRate());
			nbt.appendTag(entry);
		}

		tag.setTag(NBT_TEMP_BOOSTS, nbt);
	}
}
