package moze_intel.projecte.gameObjs.items.timewatch;

/**
 * 世界时间页与临时加速页的<b>纯算术</b>：五态互斥、跳转增量、减速/倒流速率、时长档与计费。
 * <p>
 * 单独一个类的理由是这些数字要能被单元测试直接钉住：这里不 import 任何 {@code net.minecraft.*}，
 * 所以 {@code src/test} 里的用例不需要起游戏就能跑。凡是需要世界对象才能算的（真正写 worldTime、
 * 真正找方块）都留在 {@link moze_intel.projecte.gameObjs.items.TimeWatch} 里。
 * <p>
 * 世界时间页的五态是<b>一个 int</b>：互斥不是靠五个布尔量互相清，而是靠「同一个槽里只能放一个值」。
 * 因此「点当前这一档」= 写回 {@link #WORLD_OFF}，这是唯一的退出方式（否则点了加速就再也停不下来）。
 */
public final class TimeWatchTemporal {

	// ---------------------------------------------------------------- 世界时间：五态

	/** 不干预世界时间（默认）。它必须存在：四个效果态里没有一个能表达「什么都别做」。 */
	public static final int WORLD_OFF = 0;
	/** 倒流：世界时间每 tick 减 N × 基数 */
	public static final int WORLD_REWIND = 1;
	/** 静止：每 tick 把 worldTime 写回冻结值 */
	public static final int WORLD_STILL = 2;
	/** 减速：每 tick 加 基数 / N（向下取整，最小 1） */
	public static final int WORLD_SLOW = 3;
	/** 加速：每 tick 加 N × 基数 */
	public static final int WORLD_FAST = 4;
	public static final int WORLD_MODE_COUNT = 5;

	/** 一整天（tick）：跳转增量按 worldTime % 这个数算 */
	public static final long DAY_LENGTH = 24000L;

	/** 跳转目标：下个日出 / 下个正午 / 下个黄昏 / 下个夜晚 */
	public static final int JUMP_DAWN = 0;
	public static final int JUMP_NOON = 1;
	public static final int JUMP_DUSK = 2;
	public static final int JUMP_NIGHT = 3;
	public static final int JUMP_COUNT = 4;

	/**
	 * 四个跳转目标在一天里的时刻。0 = 日出、6000 = 正午、12000 = 黄昏、18000 = 午夜，
	 * 与 {@code WorldProvider.getSkyLightValue}/{@code calculateCelestialAngle} 用的是同一套刻度。
	 */
	private static final long[] JUMP_MARKS = new long[] { 0L, 6000L, 12000L, 18000L };

	private TimeWatchTemporal() {}

	public static int clampWorldMode(int mode) {
		return mode < WORLD_OFF || mode >= WORLD_MODE_COUNT ? WORLD_OFF : mode;
	}

	/** 四个效果态（不含 {@link #WORLD_OFF}）的下标 0..3，面板按这个顺序画按钮。 */
	public static int worldModeAt(int index) {
		return clampWorldMode(index + 1);
	}

	public static boolean isWorldEffect(int mode) {
		return clampWorldMode(mode) != WORLD_OFF;
	}

	/**
	 * 加速一 tick 的世界时间增量：<b>N × 基数</b>。N 是通用倍率（1..256），基数由调用方给
	 * —— 就是 {@code TimeWatch.onUpdate} 里那行 {@code (charge + 1) * 4}。
	 */
	public static long fastStep(int base, int speed) {
		return Math.max(0, base) * (long) TimeWatchBindings.clampGlobal(speed);
	}

	/** 倒流一 tick 的减量：与加速对称，也是 N × 基数。 */
	public static long rewindStep(int base, int speed) {
		return fastStep(base, speed);
	}

	/**
	 * 减速一 tick 的增量：{@code 基数 / N} 向下取整，<b>最小 1</b>。
	 * 最小 1 是为了让「减速」不会退化成「静止」——那是另一个按钮，两个按钮得有两个不同的效果。
	 */
	public static long slowStep(int base, int speed) {
		int divisor = TimeWatchBindings.clampGlobal(speed);

		return Math.max(1L, Math.max(0, base) / divisor);
	}

	/**
	 * 把当前世界时间推到「下一个该时刻」所需的增量（只向前）。
	 * <pre>
	 * 当天时刻 = worldTime % 24000
	 * 增量     = 目标时刻 - 当天时刻；&lt;= 0 时再加一整天
	 * </pre>
	 * 「&lt;= 0 才加一天」的含义：<b>恰好等于目标时刻也算已过</b>，跳到明天的同一时刻（增量 24000）；
	 * 否则增量为 0 就等于「没有跳」，与「只向前」矛盾。
	 * <p>
	 * {@code Math.floorMod} 而不是 {@code %}：负的 worldTime 在旧存档/调试指令里是可能的，
	 * {@code %} 会给出负余数，算出来的增量会往回跳。
	 */
	public static long jumpDelta(long worldTime, int mark) {
		long target = markTime(mark);
		long dayTime = Math.floorMod(worldTime, DAY_LENGTH);
		long delta = target - dayTime;

		return delta <= 0L ? delta + DAY_LENGTH : delta;
	}

	/** 跳转目标在一天里的时刻；越界的 mark 折到日出。 */
	public static long markTime(int mark) {
		return JUMP_MARKS[mark < 0 || mark >= JUMP_COUNT ? JUMP_DAWN : mark];
	}

	// ---------------------------------------------------------------- 临时加速：时长档与计费

	/** 时长档（秒）：15 / 30 / 60 / 120 / 300 / 600，面板上按这个顺序画六格。 */
	private static final int[] TEMP_DURATION_SECONDS = new int[] { 15, 30, 60, 120, 300, 600 };
	public static final int TEMP_TIER_COUNT = 6;
	/** 一整秒的 tick 数：时长档按它折算成 tick */
	public static final long TICKS_PER_SECOND = 20L;

	/**
	 * 临时加速的单价：<b>每 tick 256 EMC</b>，上车时一次付清（时长 tick 数 × 256），
	 * 所以 600 秒 = 12000 tick = 3,072,000 EMC。付款口是玩家自己的转化 EMC 余额，不是怀表充能。
	 */
	public static final long TEMP_EMC_PER_TICK = 256L;

	/**
	 * 同时存在的临时加速目标上限。<b>按条数算，不按格子算</b>：每条是独立的
	 * {@code (dim,x,y,z,remainingTicks)}，各自到时各自消失，所以这 8 条可以互不相干地分布在
	 * 不同维度、不同格子。第 9 条直接拒绝并提示，绝不"顶掉最早的一条"——
	 * 顶掉等于把玩家已经付过钱的那几条悄悄退掉。
	 */
	public static final int MAX_TEMP_BOOSTS = 8;

	public static int clampTier(int tier) {
		return tier < 0 || tier >= TEMP_TIER_COUNT ? 0 : tier;
	}

	public static int tempDurationSeconds(int tier) {
		return TEMP_DURATION_SECONDS[clampTier(tier)];
	}

	/** 时长档折算成 tick（15s = 300 tick）。 */
	public static long tempTicks(int tier) {
		return tempDurationSeconds(tier) * TICKS_PER_SECOND;
	}

	/**
	 * 一次性的 EMC 价钱 = 时长(tick) × 256。
	 * 乘法在 long 里做：最大一档 12000 × 256 只有 300 万，离溢出还远，但乘法的<b>形状</b>必须
	 * 与规格一致（先 tick 再乘单价），否则以后改单价或加档位就要动两处。
	 */
	public static long tempCostEmc(int tier) {
		return tempTicks(tier) * TEMP_EMC_PER_TICK;
	}

	/**
	 * 临时加速的倍率 = <b>通用倍率原样</b>（1..256）。
	 * 不走 {@link TimeWatchBindings#effectiveSpeed}：那条会给没开极限的条目夹到 16，
	 * 而临时加速没有「极限」这个开关，夹到 16 等于让通用倍率 16 以上的部分对它失效。
	 */
	public static int tempRate(int globalSpeed) {
		return TimeWatchBindings.clampGlobal(globalSpeed);
	}

	/** 临时加速倍率的输入范围（面板输入框）：1..256，与绑定倍率的存储上限同一个数。 */
	public static final int MIN_TEMP_RATE = 1;
	public static final int MAX_TEMP_RATE = 256;

	/**
	 * 夹取临时加速倍率：1..256。<b>下限是 1 而不是 0</b> —— 0 在这套语义里代表「未指定/跟随」，
	 * 而临时加速的倍率是逐条记录自己填的，没有「跟随」可言；允许 0 会让玩家填个 0 就悄悄变成通用倍率。
	 */
	/**
	 * 电池槽里那颗星的<b>全局档位</b> 1..24：卡莱恩 1..6、马格南 7..12、葛甘图 13..18、终焉 19..24。
	 * 0 = 空槽或不是能量之星。
	 */
	public static final int STAR_TIERS = 24;

	/** 六级终焉之星的档位（它的绑定上限特殊：int32）。 */
	public static final int TIER_COLOSSIUM_VI = 24;

	/**
	 * 绑定上限：{@code 32 × 2^⌈N/3⌉}（N 是星档位），六级终焉直接给 int32。
	 * <p>
	 * <b>为什么是每三级翻一倍</b>：32 条 -> 每跨一族的半族（3 档）翻倍，于是"换一颗更好的星"是有感的台阶，
	 * 而不会像 {@code 32×2^N} 那样第 19 档就到 1.6e7（那不是上限，那是让玩家把服务器绑死）。
	 * 终焉六是唯一例外（int32），因为它是这条链的终点。
	 * <p>
	 * 无星（tier &lt;= 0）由调用方决定回落值，这里只管"有星时是多少"——把它做成纯函数是为了能在没有
	 * Minecraft 运行时的 JVM 里被单测逐档钉住。
	 */
	public static int bindingLimitForTier(int tier) {
		if (tier <= 0 || tier > STAR_TIERS) return 0;
		if (tier >= TIER_COLOSSIUM_VI) return Integer.MAX_VALUE;

		// ⌈32 × 2^(N/3)⌉：天花板套在整个乘积外面（N=1 -> ⌈40.317⌉ = 41，N=23 -> ⌈6501.99⌉ = 6502）。
		// 用 double 是因为 N/3 不是整数；值域最大 6502，double 的相对误差 ~1e-16 距离最近的整数边界还有
		// 2.6e-3（N=20），所以 ceil 不会因为浮点误差跳档 —— 相邻档位的精确值由单测逐档钉住。
		return (int) Math.ceil(32.0D * Math.pow(2.0D, tier / 3.0D));
	}

	public static int clampTempRate(int rate) {
		return Math.max(MIN_TEMP_RATE, Math.min(MAX_TEMP_RATE, rate));
	}

	/**
	 * 一条临时加速<b>自己的</b>倍率（规格：每条记录带 {@code (dim,x,y,z,remainingTicks,rate)}）。
	 * <p>
	 * {@code ownRate} 是那条记录上存的值；0 = 旧存档里没有这个键，退回通用倍率（旧行为）。
	 * 不做 16 那一层夹取（临时加速没有「极限」开关），但<b>封顶 256</b>是硬上限。
	 * <p>
	 * 这里只放行「录进去的值」，与时间预算无关：预算不足时由付款上下文 / 重放窗口当场少跑几轮，
	 * <b>不再额外加一层固定上限</b>——那会让玩家填 256 却只跑 16，且与预算刹车重复。
	 */
	public static int tempRate(int ownRate, int globalSpeed) {
		return ownRate > 0 ? Math.min(MAX_TEMP_RATE, ownRate) : tempRate(globalSpeed);
	}

	/**
	 * 一条临时加速：被点中的那一个方块 + 还剩多少 tick + 这条自己的倍率。
	 * <p>
	 * 用<b>剩余 tick</b> 而不是绝对结束时刻：绝对时刻要靠某个世界的 {@code getTotalWorldTime()}
	 * 来比较，而玩家跨维度时那个计数会跳到另一个世界的值上，剩余时间就跟着忽长忽短。
	 * 递减没有这个问题，代价是只在服务端 tick 里推进（临时加速本来就只存在于服务端）。
	 * <p>
	 * 倍率逐条存（不是全局一个数）：同一玩家可以给砖高炉开 256、给另一台开 8，
	 * 而这个值在<b>上车那一刻</b>定下来，之后改面板上的输入框不会回头改已经付过钱的那几条。
	 */
	public static final class TempBoost {
		private final int dimension;
		private final int x;
		private final int y;
		private final int z;
		private final int remainingTicks;
		/** 这条自己的倍率；0 = 旧存档没有这个键，退回通用倍率（见 {@link TimeWatchTemporal#tempRate(int, int)}） */
		private final int rate;

		public TempBoost(int dimension, int x, int y, int z, int remainingTicks) {
			this(dimension, x, y, z, remainingTicks, 0);
		}

		public TempBoost(int dimension, int x, int y, int z, int remainingTicks, int rate) {
			this.dimension = dimension;
			this.x = x;
			this.y = y;
			this.z = z;
			this.remainingTicks = Math.max(0, remainingTicks);
			// 存 0 是有意义的（= 未指定），所以这里只挡负数与超过硬上限的值
			this.rate = rate <= 0 ? 0 : Math.min(MAX_TEMP_RATE, rate);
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

		public int getRemainingTicks() {
			return remainingTicks;
		}

		/** 这条记录的倍率；0 表示旧存档没记过（运行时退回通用倍率）。 */
		public int getRate() {
			return rate;
		}

		public TempBoost withRemainingTicks(int ticks) {
			return new TempBoost(dimension, x, y, z, ticks, rate);
		}

		/** 同一格才叫同一条：重新对同一格应用是「续时长」，不是新增一条。 */
		public boolean matches(int otherDimension, int otherX, int otherY, int otherZ) {
			return dimension == otherDimension && x == otherX && y == otherY && z == otherZ;
		}

		/** 界面上显示的剩余秒数（向上取整：剩 1 tick 也该显示 1 秒，而不是 0）。 */
		public int getRemainingSeconds() {
			return (int) ((remainingTicks + TICKS_PER_SECOND - 1L) / TICKS_PER_SECOND);
		}
	}
}
