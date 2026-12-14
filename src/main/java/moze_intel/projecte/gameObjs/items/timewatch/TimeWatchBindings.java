package moze_intel.projecte.gameObjs.items.timewatch;

/**
 * 一条无线绑定记录（不可变值对象）与倍率常量的定义处。
 * <p>
 * 这里不存任何东西：绑定表属于玩家，读写一律走 {@link TimeWatchPlayerData}
 * （阶段二起同一玩家的所有怀表共享同一份绑定与额度，怀表物品 NBT 里不再有绑定）。
 * <p>
 * 倍率语义（规格第十七节，取代阶段 A 的乘法）：一机一速，未指定走通用。
 * 绑定速度为 {@link #FOLLOW_SPEED} 表示「跟随通用倍率」，1..{@link #MAX_SPEED} 表示覆写，<b>不做乘法</b>。
 * <p>
 * 上限分两层：<b>存储</b>允许 0..{@link #MAX_SPEED}（玩家填的 200 原样留着），<b>生效</b>时才按该机器的
 * 极限开关夹到 {@link #NORMAL_MAX_SPEED} 或 {@link #MAX_SPEED}。关掉极限只是降到 16 跑，再打开又回到 200，
 * 绝不在读档/存储时把大值改写掉。
 */
public final class TimeWatchBindings {

	/** 绑定速度为 0 = 未指定，跟随通用倍率（规格 17.1） */
	public static final int FOLLOW_SPEED = 0;
	/** 通用倍率的下限：通用倍率本身不允许为 0，否则整块怀表就没有加速了 */
	public static final int MIN_SPEED = 1;
	/** 倍率存储上限，也是「极限加速」打开后的生效上限（规格 17.2 放宽：16 -> 256） */
	public static final int MAX_SPEED = 256;
	/** 未开极限时的生效上限：16 是放宽前的旧上限，现在只在用时夹，存储仍允许更大的值 */
	public static final int NORMAL_MAX_SPEED = 16;
	/** 被加速的机器 */
	public static final int TYPE_ACCELERATE = 0;
	/** 被抽电的动力仓 */
	public static final int TYPE_POWER_SOURCE = 1;

	/**
	 * 加速方式（三条），也叫「三态」。它<b>只对 GT 注入宿主有意义</b>：
	 * 非 GT 方块走的是兜底重放（{@code MeasuredPollAccelerator}），根本没有「跳进度 / 逐 tick」这件事，
	 * 所以面板对它们整条置灰（见 {@code TimeWatchSyncPKT} 里那个 {@code gtHost} 字节）。
	 * <p>
	 * 语义：
	 * <ul>
	 *   <li>{@link #ACCEL_AUTO} = 现状语义，与加这个字段之前<b>逐字节等价</b>：没开极速 → 跳进度；
	 *       开了极速 → 先跳到 {@code max-1} 再逐轮重入；</li>
	 *   <li>{@link #ACCEL_JUMP} 强制「跳进度」：只推 {@code mProgresstime}，<b>不重入</b>，
	 *       即使这条开了极速也一样（玩家嫌重入卡 MSPT 时用）；</li>
	 *   <li>{@link #ACCEL_STEP} 强制「逐 tick 重入」：每轮一次真实 tick，<b>绝不跳进度</b>，
	 *       即使没开极速也一样（想让每一条配方都真的过一遍 GT 的完成/输出路径时用）。</li>
	 * </ul>
	 */
	public static final int ACCEL_AUTO = 0;
	/** 强制跳进度（不重入），见 {@link #ACCEL_AUTO} 的说明 */
	public static final int ACCEL_JUMP = 1;
	/** 强制逐 tick 重入（不跳进度），见 {@link #ACCEL_AUTO} 的说明 */
	public static final int ACCEL_STEP = 2;
	public static final int ACCEL_MODE_COUNT = 3;
	/**
	 * 四个模式，值与怀表的 item damage 完全相同（0..3），也与面板的四页一一对应。
	 * 模式<b>只决定绑定归哪张表、面板画哪一页</b>，不决定加速是否生效：四张表各自的加速状态
	 * 同时生效（见 {@code TimeWatch.onUpdate}）。所以这里没有「关闭」这个模式。
	 */
	public static final int MODE_WORLD = 0;
	public static final int MODE_TILE = 1;
	public static final int MODE_AE = 2;
	public static final int MODE_TEMP = 3;
	public static final int MODE_COUNT = 4;

	private TimeWatchBindings() {}

	/** damage 只承载模式索引 0..3：越界一律折到 Tile（1），读坏存档也不会出现第 5 页。 */
	public static int clampMode(int mode) {
		return mode < MODE_WORLD || mode >= MODE_COUNT ? MODE_TILE : mode;
	}

	/**
	 * 一条不可变绑定记录。
	 */
	public static final class Binding {
		/**
		 * 这条件绑定属于哪个模式（{@link #MODE_TILE} / {@link #MODE_AE}）。
		 * 唯一键是 {@code (mode, dim, x, y, z)}：同一坐标允许在 Tile 页和 AE 页各有一条，
		 * 因为两页的加速语义将来不同（Tile 走重放/注入，AE 走 AE 自己的通道）。
		 * <p>
		 * 旧存档没有这个键，读出来一律按 {@link #MODE_TILE}——本模组尚未发布，不做迁移。
		 */
		private final int mode;
		private final int dimension;
		private final int x;
		private final int y;
		private final int z;
		private final int speed;
		private final int type;
		/** 极限加速开关：逐机器，默认关（规格 9.1 / 15.1） */
		private final boolean extreme;
		/**
		 * [汲取] 开关：每 20 tick 把这条坐标上的方块抽干一次（蒸汽 / EU / EMC）。
		 * 默认关，旧存档里没有这个键时读出来也是关。
		 */
		private final boolean siphon;
		/** 加速方式（{@link #ACCEL_AUTO} / {@link #ACCEL_JUMP} / {@link #ACCEL_STEP}），缺省 AUTO */
		private final int accelMode;

		public Binding(int dimension, int x, int y, int z, int speed, int type) {
			this(dimension, x, y, z, speed, type, false);
		}

		public Binding(int dimension, int x, int y, int z, int speed, int type, boolean extreme) {
			this(dimension, x, y, z, speed, type, extreme, false);
		}

		/** 不带模式的构造器一律落在 Tile 表：既有调用方（同步包、旧档读取）都只见过这一张表。 */
		public Binding(int dimension, int x, int y, int z, int speed, int type, boolean extreme, boolean siphon) {
			this(MODE_TILE, dimension, x, y, z, speed, type, extreme, siphon);
		}

		public Binding(int mode, int dimension, int x, int y, int z, int speed, int type, boolean extreme, boolean siphon) {
			this(mode, dimension, x, y, z, speed, type, extreme, siphon, ACCEL_AUTO);
		}

		/**
		 * 全参构造器。<b>加速方式排在最后</b>：既有调用方（NBT 读取、同步包、临时加速页合出来的那几条）
		 * 全都只见过前九个参数，多给一个重载就不用去改它们的每一行。
		 */
		public Binding(int mode, int dimension, int x, int y, int z, int speed, int type, boolean extreme,
			boolean siphon, int accelMode) {
			this.mode = clampMode(mode);
			this.dimension = dimension;
			this.x = x;
			this.y = y;
			this.z = z;
			this.speed = clamp(speed);
			this.type = clampType(type);
			this.extreme = extreme;
			this.siphon = siphon;
			this.accelMode = clampAccelMode(accelMode);
		}

		public int getMode() {
			return mode;
		}

		public int getDimension() {
			return dimension;
		}

		public int getX() {
			return x;
		}

		public int getY() {
			return y;
		}

		public int getZ() {
			return z;
		}

		public int getSpeed() {
			return speed;
		}

		public int getType() {
			return type;
		}

		public boolean isExtreme() {
			return extreme;
		}

		public boolean isSiphon() {
			return siphon;
		}

		public int getAccelMode() {
			return accelMode;
		}

		/** 改倍率时保留 [汲取] 开关与模式，否则面板上改一下倍率就把开关/归属模式改掉了 */
		public Binding withSpeed(int newSpeed) {
			return new Binding(mode, dimension, x, y, z, newSpeed, type, extreme, siphon, accelMode);
		}

		public Binding withExtreme(boolean newExtreme) {
			return new Binding(mode, dimension, x, y, z, speed, type, newExtreme, siphon, accelMode);
		}

		public Binding withSiphon(boolean newSiphon) {
			return new Binding(mode, dimension, x, y, z, speed, type, extreme, newSiphon, accelMode);
		}

		/** 改加速方式时同样保留倍率 / 极限 / 汲取：三态只是一个字段，不该顺手改掉别的 */
		public Binding withAccelMode(int newMode) {
			return new Binding(mode, dimension, x, y, z, speed, type, extreme, siphon, newMode);
		}

		/** 唯一键是 {@code (mode, dim, x, y, z)}：模式相同的同一坐标才算同一条。 */
		public boolean matches(int otherMode, int otherDimension, int otherX, int otherY, int otherZ) {
			return mode == clampMode(otherMode)
				&& dimension == otherDimension && x == otherX && y == otherY && z == otherZ;
		}
	}

	/**
	 * 绑定速度的<b>存储</b>范围是 0..256：0 表示未指定（跟随通用）；上界是 256，
	 * 因为玩家填的 200 必须原样留在存档里，关掉极限时只是按 16 生效。
	 */
	public static int clamp(int speed) {
		return Math.max(FOLLOW_SPEED, Math.min(MAX_SPEED, speed));
	}

	/**
	 * 通用倍率的存储范围是 1..256：通用倍率是「跟随」的兜底值，它自己不能是 0。
	 */
	public static int clampGlobal(int speed) {
		return Math.max(MIN_SPEED, Math.min(MAX_SPEED, speed));
	}

	/**
	 * 生效范围（用时夹）：0..16，开了极限才是 0..256。与 {@link #clamp} 分开是这套改动的核心——
	 * 存进去的 200 不被改写，只是没开极限时按 16 跑。
	 */
	public static int clampEffective(int speed, boolean extreme) {
		return Math.max(FOLLOW_SPEED, Math.min(extreme ? MAX_SPEED : NORMAL_MAX_SPEED, clamp(speed)));
	}

	/**
	 * 有效倍率 = 绑定指定速度 &gt; 0 时取绑定值，否则取通用倍率（**不是相乘**，规格 17.1），
	 * 最后按该机器的极限开关夹到 16 或 256。
	 * <p>
	 * 极限开关是<b>逐机器</b>的，所以夹取必须发生在这里、由调用方传进来：同一份玩家数据、
	 * 同一个通用倍率，开了极限的机器跑 256、没开的跑 16。
	 */
	public static int effectiveSpeed(int bindingSpeed, int globalSpeed, boolean extreme) {
		int own = clamp(bindingSpeed);
		int want = own > FOLLOW_SPEED ? own : clampGlobal(globalSpeed);
		int limit = extreme ? MAX_SPEED : NORMAL_MAX_SPEED;

		return Math.min(want, limit);
	}

	public static int clampType(int type) {
		return type == TYPE_POWER_SOURCE ? TYPE_POWER_SOURCE : TYPE_ACCELERATE;
	}

	/** 加速方式只认 0..2：读坏存档/收到坏包一律折回 {@link #ACCEL_AUTO}（= 旧语义，绝不改变行为）。 */
	public static int clampAccelMode(int mode) {
		return mode < ACCEL_AUTO || mode >= ACCEL_MODE_COUNT ? ACCEL_AUTO : mode;
	}
}
