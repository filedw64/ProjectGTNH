package moze_intel.projecte.gameObjs.items.timewatch;

import moze_intel.projecte.api.timewatch.ITimeWatchAccelerator;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.items.TimeWatch;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * 普通方块的兜底加速器（规格第二十一 / 二十二节）：实测倍率 + 等时间片 + MSPT 硬熔断。
 * <p>
 * 取代第十九节那套「三态 + 指纹 + 20 tick 扫描」的兜底实现（已整体删除）。旧方案靠指纹猜「方块是否在干活」，
 * 而通用接口读不到内部进度 —— 原版熔炉熔炼 10 秒期间指纹纹丝不动，直接被判空闲。
 * 新方案不猜：<b>直接实测这个方块跑一次多贵</b>，贵的自动被限，便宜的多跑也不亏（规格 21.1）。
 * <p>
 * 只服务「既没有语义适配器、也不在绑定拒绝名单里」的普通方块：GT 机器由 {@link TimeWatch} 内的
 * GT 加速器先一步认领，走不到这里（规格 19.6）。
 * <p>
 * 两条重放路径：
 * <ul>
 *   <li><b>有 TileEntity</b>：重放 {@code TileEntity.updateEntity()}，按实测成本换成次数（规格 21.2 / 21.3）；</li>
 *   <li><b>没有 TileEntity</b>：重放 {@code Block.updateTick(...)}（随机 tick）。原版草方块、菌丝、作物、藤蔓
 *       这些方块的行为全写在 {@code Block.updateTick} 里，{@code updateEntity} 那条路对它们完全无效
 *       （没有 TE 就没有 updateEntity 可跑）。<b>默认对所有方块开放</b>，需要收紧时用
 *       {@link #denyBlock(Class)} 点名。</li>
 * </ul>
 * 两条路共用同一份预算、时间片与熔断：都是「真的重放」，成本不可预测，所以都归本类管。
 * <p>
 * 预算本身是自适应软刹车（规格 22.1，算在 {@link TimeWatch#budgetNanos(double)} 里），本类只负责
 * 「把拿到的时间片换成次数」。
 */
public final class MeasuredPollAccelerator implements ITimeWatchAccelerator {

	/** 兜底实例。状态全在 {@link #COSTS} 与静态字段里，本对象本身无状态，全局共用一个。 */
	public static final MeasuredPollAccelerator INSTANCE = new MeasuredPollAccelerator();

	/** 测量样本数 K（规格 21.2）。 */
	public static final int MEASURE_SAMPLES = 8;

	/**
	 * 倍率硬上限（规格 21.3）：空闲方块实测可能数千倍，不设限它会用满预算跑一堆没有产出的 tick。
	 * 抬到 256 是为了跟上极限加速的新上限——这里若仍是 64，玩家申请 255 次普通方块请求，
	 * 实测路径只会跑 64 次，面板显示与实际产能对不上。
	 */
	public static final int MAX_MULTIPLIER = 256;

	/** 重测周期：100 tick = 5 秒（规格 21.2.1）。 */
	public static final long REMEASURE_INTERVAL_TICKS = 100L;

	/**
	 * 明确禁止按随机 tick 重放的方块类。<b>默认为空：所有方块都能绑、都会重放。</b>
	 * <p>
	 * 为什么仍然留一个反向开关：1.7.10 里「随机 tick」和「调度 tick」共用 {@code Block.updateTick}，
	 * 火蔓延、冰融化、落沙、水流、岩浆、红石、活塞、门全都挂在同一个方法上，重放它们不是「加速」而是
	 * 「把世界调度逻辑交给怀表」；而这是 ProjectE，作物 / 树苗 / 甘蔗 / 仙人掌重放出来的产物都能换 EMC。
	 * 默认全开由整合包自己判断，需要收紧时用 {@link #denyBlock(Class)} 逐个点名（子类一并命中）。
	 * <p>
	 * 空气不看成可重放目标，见 {@link #allowsBlock(Block)}。
	 */
	private static final Set<Class<?>> DENIED_BLOCKS = new CopyOnWriteArraySet<>();

	/**
	 * 「这个方块的 {@code updateTick} 有没有真实现」的判定缓存，键是方块类（弱引用）。
	 * 见 {@link #hasUpdateTick(Block)}。
	 */
	private static final Map<Class<?>, Boolean> TICK_OVERRIDES = new WeakHashMap<>();

	/**
	 * 每个方块的实测成本（纳秒/次）。键是 tile 对象本身 —— {@code TileEntity} 没有覆写
	 * equals/hashCode，所以这里天然是对象同一性；弱引用保证区块卸载后不留残余条目。
	 * MC 服务端的 tick 是单线程的，因此不需要同步。
	 */
	private static final Map<TileEntity, Sample> COSTS = new WeakHashMap<>();

	/**
	 * 本轮的时间片（纳秒）= 本轮预算 B / 绑定数量 N（规格 21.3 / 22.1）。
	 * <p>
	 * 由 {@link TimeWatch} 在遍历绑定之前用 {@link #beginCycle(long, int)} 写入 —— 这就是交付说明里
	 * 选的「静态持有者」方案：加速器自己不去猜绑定数量，等时间片由调用方一次算好。
	 */
	private static long timeSliceNanos;

	private MeasuredPollAccelerator() {}

	/**
	 * 每游戏 tick 由 {@link TimeWatch} 在遍历绑定前调用一次：把「本轮预算 / 绑定数量」定成本轮时间片。
	 *
	 * @param budgetNanos 本轮真实预算（规格 22.1 的自适应软刹车结果，纳秒）
	 * @param bindings    本 tick 分享这份预算的普通方块绑定数
	 */
	public static void beginCycle(long budgetNanos, int bindings) {
		timeSliceNanos = Math.max(1L, budgetNanos / Math.max(1, bindings));
	}

	/** 本轮时间片（纳秒）。GUI 与交付说明用；未设置时回落到玩家上限档位。 */
	public static long getTimeSliceNanos() {
		return timeSliceNanos > 0L ? timeSliceNanos : TimeWatch.tickBudgetNanos();
	}

	/**
	 * 反向开关：禁止这个方块类按随机 tick 重放。整合包可以在自己的加载阶段调它，
	 * 也可以走 {@link TimeWatch#denyBlockAcceleration(Class)}。
	 * <p>
	 * 建议至少考虑：水流/岩浆（{@code BlockLiquid}）、火（{@code BlockFire}）、
	 * 会产出可换 EMC 物品的生长类（{@code BlockCrops} / {@code BlockSapling} / {@code BlockReed}）。
	 */
	public static void denyBlock(Class<? extends Block> clazz) {
		if (clazz != null) DENIED_BLOCKS.add(clazz);
	}

	/**
	 * 这个方块能不能按随机 tick 重放：空气不行，被 {@link #denyBlock(Class)} 点名的不行（子类一并命中），
	 * 其余全部放行。
	 */
	public static boolean allowsBlock(Block block) {
		if (block == null || block == Blocks.air) return false;

		for (Class<?> denied : DENIED_BLOCKS) {
			if (denied.isInstance(block)) return false;
		}

		return true;
	}

	/**
	 * 这个方块的 {@code updateTick} 是不是真的有实现，而不是 {@link Block} 里的空方法。
	 * <p>
	 * 为什么必须判一次：放开「任意方块都能绑」之后，石头 / 玻璃这类方块的 {@code updateTick} 是空方法，
	 * 重放它们不会加速任何东西，却会把「本 tick 真的花过预算」报给熔断计数（规格 22.7.1），
	 * 还会占掉预算分配里的一份。判一次类、缓存起来，之后每次绑定与每次重放都只查一次 map。
	 * <p>
	 * 方法名在运行时是 SRG 名，所以这里<b>不按字符串找方法</b>，只按「参数表 + void 返回」认描述符
	 * {@code (World, int, int, int, Random)} —— 1.7.10 全树里只有 {@code Block.updateTick} 是这个签名。
	 */
	public static boolean hasUpdateTick(Block block) {
		if (block == null) return false;

		Class<?> type = block.getClass();
		Boolean known;

		synchronized (TICK_OVERRIDES) {
			known = TICK_OVERRIDES.get(type);
		}

		if (known != null) return known;

		boolean overrides;

		try {
			overrides = declaresUpdateTick(type);
		} catch (RuntimeException e) {
			// 拿不到方法表就当作能跑：宁可多跑一次，也不要把正常方块误判成不可加速
			overrides = true;
		}

		synchronized (TICK_OVERRIDES) {
			TICK_OVERRIDES.put(type, overrides);
		}

		return overrides;
	}

	private static boolean declaresUpdateTick(Class<?> type) {
		for (Method method : type.getMethods()) {
			Class<?>[] params = method.getParameterTypes();

			if (params.length == 5 && params[0] == World.class && params[1] == int.class && params[2] == int.class
				&& params[3] == int.class && params[4] == Random.class && method.getReturnType() == void.class) {
				return method.getDeclaringClass() != Block.class;
			}
		}

		return false;
	}

	@Override
	public boolean canAccelerate(World world, int x, int y, int z) {
		TileEntity tile = world.getTileEntity(x, y, z);

		if (tile != null && !tile.isInvalid()) return true;

		// 没有 TE 的方块：空气与被点名的类不认，其余全部放行。blockExists 挡在前面，
		// 因为 getBlock 在区块没加载时会顺带加载区块
		if (!world.blockExists(x, y, z)) return false;

		Block block = world.getBlock(x, y, z);

		return allowsBlock(block) && hasUpdateTick(block);
	}

	@Override
	public long getCostPerTick(World world, int x, int y, int z) {
		// 通用重放没有 EU 结算依据，按免费处理（与原兜底加速器一致；规格 12.8 的 0 只约束 GT 加速器）
		return 0L;
	}

	@Override
	public String getId() {
		return "projecte:measured_poll";
	}

	/**
	 * 规格 21.2 / 21.3 / 21.2.1 的全过程：
	 * <ol>
	 *   <li>硬熔断期间直接返回 0 —— 一个 {@code updateEntity} 都不调用（规格 22.4 动作 1）；</li>
	 *   <li>首次绑定、或距离上次测量满 100 tick：连跑 K 次并计时，取平均纳秒成本（最近值，不平滑）；</li>
	 *   <li>maxTicks = clamp(floor(时间片 / 成本), 1, 64)，按这个次数追加真实 tick；</li>
	 *   <li>返回值 = <b>实际完成</b>的次数（测量跑掉的那 K 次也算，它们同样是真实加速）。</li>
	 * </ol>
	 * {@code times} 是 {@link ITimeWatchAccelerator} 契约里的「期望倍率」，新方案<b>故意不拿它当上限</b>：
	 * GUI 的 x1..x16 现在只决定「这条绑定要不要参与实测加速」，实际跑几次由实测成本决定（规格 21.3）。
	 * <p>
	 * 有 TileEntity 走 {@link #accelerateTile}，没有则走 {@link #accelerateBlock}。
	 */
	@Override
	public int accelerate(World world, int x, int y, int z, int times) {
		// 硬熔断期间不调用任何 updateEntity（规格 22.4 动作 1 / 验收 79）。
		// 熔断的硬切断点只在这里。注入路径（GT 机器）不走这条路，但它同样吃自适应预算：
		// 由 TimeWatchPaymentContext 的 deadline 逐轮刹车，并按 22.7.1 上报预算（2026-11-24 反转，见 32 册 E23）。
		if (Safety.isTripped()) return 0;

		TileEntity tile = world.getTileEntity(x, y, z);

		if (tile != null && !tile.isInvalid()) return accelerateTile(world, tile, times);

		return accelerateBlock(world, x, y, z, times);
	}

	/** 有 TileEntity 的方块：实测成本 + 等时间片重放 {@code updateEntity}（规格 21.2 / 21.3）。 */
	private static int accelerateTile(World world, TileEntity tile, int times) {
		long now = world.getTotalWorldTime();
		Sample sample = COSTS.get(tile);
		long start = System.nanoTime();
		int done = 0;

		// 首次绑定立即测一次；之后每 5 秒（100 tick）对仍在加速中的方块重测一次（规格 21.2 / 21.2.1）。
		// 只在「本轮轮询真的轮到这条绑定」时重测，不额外扫描闲置方块。
		if (sample == null || now - sample.measuredTick >= REMEASURE_INTERVAL_TICKS) {
			int measured = measure(tile, now);

			// 测不出来（tile 中途失效）就跳过该方块（规格 21.2），缓存里不留假数据
			if (measured <= 0) {
				COSTS.remove(tile);
				return 0;
			}

			done += measured;
			sample = COSTS.get(tile);
		}

		if (sample == null) return done;

		int target = maxTicksFor(getTimeSliceNanos(), sample.costNanos);
		// 等时间片的兜底：测量之后方块可能突然变贵，超过时间片就停手（规格 21.4「总耗时不超过预算」）
		long deadline = start + getTimeSliceNanos();

		for (int i = 0; i < target; i++) {
			// 方块可能在 updateEntity 里自毁，失效后继续调用会 NPE
			if (tile.isInvalid()) break;

			tile.updateEntity();
			done++;

			if (System.nanoTime() > deadline) break;
		}

		return done;
	}

	/**
	 * 没有 TileEntity 的方块：重放它自己的 {@code Block.updateTick(world, x, y, z, world.rand)}。
	 * <p>
	 * 原版给每个区块 section 每 tick 只发 3 个随机 tick（4096 个方块分这 3 次 = 单个方块平均约 1365 tick
	 * 才轮到一次），所以这里每多跑一次 {@code updateTick} 就是几千倍的自然频率 —— 草方块一次
	 * {@code updateTick} 会做最多 4 次随机邻居尝试，x16 就是每 tick 最多 60 次蔓延尝试。
	 * <p>
	 * 与 TE 路径的两点差别：
	 * <ul>
	 *   <li>不做实测缓存：{@code updateTick} 的价格由方块自己决定、且很便宜，用「次数 = times（倍率-1）」
	 *       更可控，玩家在面板上选的倍率对这条路是真实倍率；</li>
	 *   <li>每次调用前重取方块：草可能在 {@code updateTick} 里变成土、方块可能被玩家拆掉，
	 *       一旦目标不再是可重放的方块（空气 / 被 {@link #denyBlock(Class)} 点名）就停手，不再空转白花预算。</li>
	 * </ul>
	 * 时间片仍然是硬上限：跨过 deadline 就停，所以就算某个方块的自定义 {@code updateTick} 很贵，
	 * 也不会超出这一轮分到的时间。单个方块抛错只停它自己这一 tick，不让异常炸到调用方（别家方块的
	 * {@code updateTick} 我们控制不了）。
	 */
	private static int accelerateBlock(World world, int x, int y, int z, int times) {
		// getBlock 在区块没加载时会顺带加载区块，这一步必须先挡（与 TimeWatch 的绑定遍历同一个约定）
		if (!world.blockExists(x, y, z)) return 0;

		Block block = world.getBlock(x, y, z);

		// 空实现（石头 / 玻璃这类）重放不了任何东西：直接返回 0，既不占预算，也不给熔断报「花过预算」
		if (!hasUpdateTick(block)) return 0;

		int cap = Math.max(1, Math.min(MAX_MULTIPLIER, times));
		long deadline = System.nanoTime() + getTimeSliceNanos();
		int done = 0;

		for (int i = 0; i < cap; i++) {
			block = world.getBlock(x, y, z);

			if (!allowsBlock(block)) break;

			try {
				block.updateTick(world, x, y, z, world.rand);
			} catch (Exception | LinkageError e) {
				// 这一 tick 的效果不可信，按「没做成」处理：不计数、直接停手，下一次轮询会再试
				break;
			}

			done++;

			if (System.nanoTime() > deadline) break;
		}

		return done;
	}

	/**
	 * 测量（规格 21.2）：在当 tick 的预算窗口内连跑 {@link #MEASURE_SAMPLES} 次 {@code updateEntity} 并计时，
	 * 取平均纳秒成本写回缓存。<b>测量本身就是真实加速</b>（方块确实推进），不是空转，所以这些次数要一并
	 * 计入 {@link #accelerate} 的返回值。
	 * <p>
	 * 结果取<b>最近值，不做平滑</b>（规格 21.2.1）：同一方块空闲时可能 1 µs/次、满载时 50 µs/次，
	 * 平滑会让它在变忙之后还按便宜价跑，进而超支。
	 *
	 * @return 实际跑成功的次数；tile 中途失效时可能小于 K，全失败时为 0
	 */
	private static int measure(TileEntity tile, long now) {
		long start = System.nanoTime();
		int executed = 0;

		for (int i = 0; i < MEASURE_SAMPLES; i++) {
			if (tile.isInvalid()) break;

			tile.updateEntity();
			executed++;
		}

		long elapsed = System.nanoTime() - start;

		if (executed <= 0) return 0;

		// 平均纳秒成本；elapsed 可能因计时精度为 0，取 1 ns 兜底，避免后面除零
		COSTS.put(tile, new Sample(Math.max(1L, elapsed / executed), now));

		return executed;
	}

	/**
	 * 规格 21.3 的倍率公式，抽成方法便于指认：
	 * {@code maxTicks = clamp(floor(时间片 / costNanos), 1, MAX_MULTIPLIER)}。
	 */
	static int maxTicksFor(long sliceNanos, long costNanos) {
		if (costNanos <= 0L) return 1;

		// long 整除就是 floor
		long ticks = sliceNanos / costNanos;

		if (ticks < 1L) return 1;
		if (ticks > MAX_MULTIPLIER) return MAX_MULTIPLIER;

		return (int) ticks;
	}

	/**
	 * 一个方块的实测成本与测量时刻（<b>最近值</b>，不保存历史）。
	 */
	private static final class Sample {

		private final long costNanos;

		/** 上次测量的世界 tick。同一 100 tick 窗口内不同维度的 totalWorldTime 足够接近。 */
		private final long measuredTick;

		private Sample(long costNanos, long measuredTick) {
			this.costNanos = costNanos;
			this.measuredTick = measuredTick;
		}
	}

	/**
	 * 硬熔断（规格 22.4 / 22.9 / 22.10）—— 只兜「软刹车失控」的情形。
	 * <p>
	 * 软刹车（{@link TimeWatch#budgetNanos(double)}）已经用负反馈把 MSPT 压在目标值以下，
	 * 所以判据是绝对值式的失控检测（规格 22.9 / 22.10 修订）：
	 * {@code 连续 N 个 tick（默认 3）「上一 tick 实测耗时」都超过 HARD_CEILING（默认 55 ms）}。
	 * N 不能取大：一次单 tick 爆炸之后滚动平均立刻越过目标值、预算归零、{@code spent} 变 false、
	 * 计数器当 tick 归零，所以「连续 20」在数学上凑不满（规格 22.10.1）。
	 * 22.9 之前这里读的是 100 tick 平均值 —— 那是软刹车用的平滑量；熔断要尖锐，抓「成本被低估导致
	 * 单 tick 爆炸」这种突发，所以改用 {@code tickTimeArray} 里<b>刚结束那一 tick 的真实耗时</b>。
	 * <p>
	 * 两个量分工明确：软刹车继续用 100 tick 平均值
	 * （{@code MathHelper.average(server.tickTimeArray) * 1.0E-6}，{@code MinecraftServer.java:1128}，
	 * 每 tick 只读一次并缓存，规格 21.6.1）；熔断只看 {@link #lastTickMs}。采样由
	 * {@code events/TickEvents} 的 {@code TickEvent.ServerTickEvent(Phase.END)} 驱动。
	 * <p>
	 * 触发动作：立即切断实测轮询加速 -> GUI 报告（当前 MSPT、连续超限 tick 数、已暂停）-> 冷却 5 秒后
	 * 尝试恢复（恢复后仍走软刹车）。
	 * <p>
	 * 规格 22.7 的两处修正：<b>22.7.1</b> 连续超限只在「这一 tick 真的花过预算」时才累加 —— 预算恒为 0 的
	 * 高基线服务器本来就没在加速，不该被熔断裁决；<b>22.7.2 已作废</b>（2026-11-24 反转）：
	 * 注入路径同样吃这份预算并按 22.7.1 上报——256 倍速下单方块每 tick 最多 255 次重入，不设闸会把 tick 线程顶穿。
	 */
	public static final class Safety {

		/** 冷却 5 秒 = 100 tick（规格 22.4 动作 3）。期间继续监控但不加速。 */
		public static final long COOLDOWN_TICKS = 100L;

		/**
		 * 暖机 tick 数：开服早期 tickTimeArray 里大多是 0，平均出来会失真。
		 * 200 tick = 10 秒，远超数组填满所需的 100 tick，这期间不计连续超限次数。
		 */
		private static final int WARMUP_TICKS = 200;

		/** 当前 MSPT（毫秒），每 tick 刷新一次（规格 21.6.1：只读一次并缓存）。 */
		private static double mspt;
		/** 是否已经拿到过有效 MSPT 读数。没有读数时软刹车回落到玩家上限。 */
		private static boolean hasMspt;
		/**
		 * 上一 tick（刚刚结束的那一 tick）的实测耗时（毫秒），每 tick 刷新一次。<b>熔断判据只看它</b>
		 * （规格 22.9）：100 tick 平均值是软刹车用的平滑量，会把「单 tick 爆炸」摊薄到看不出来。
		 */
		private static double lastTickMs;
		/** 连续超过 HARD_CEILING 的 tick 数（遇到一个正常 tick 就清零）。 */
		private static int overloadTicks;
		/**
		 * 「本 tick 是否真的执行过追加」—— 由 {@link TimeWatch} 在实测轮询确实跑过 {@code updateEntity}
		 * 之后上报（规格 22.7.1）。只有它为 true 的 tick 才累加 {@link #overloadTicks}；
		 * 每 tick 在 {@link #onServerTick()} 里被读一次并清零。
		 */
		private static boolean budgetSpentThisTick;
		/** 是否处于硬熔断状态（切断中）。 */
		private static boolean tripped;
		private static long trippedAtServerTick;
		/** 触发熔断时那一 tick 的实测耗时（毫秒），GUI 报告用。 */
		private static double trippedMspt;
		/** 我们自己的服务端 tick 计数：暖机判定与冷却计时都靠它，不依赖 MinecraftServer 的字段可见性。 */
		private static long serverTicks;

		private Safety() {}

		/**
		 * 上报「本 tick 确实花掉了预算」（规格 22.7.1）：由 {@link TimeWatch} 在实测轮询真的跑过
		 * {@code updateEntity}（预算 > 0 且执行过追加）之后调用。
		 * <p>
		 * 只置位、不清零 —— 一 tick 内可能有多个玩家的多块怀表先后进入，任意一次真追加都算数；
		 * 清零统一发生在 {@link #onServerTick()} 读完它之后，所以这里不存在互相覆盖的问题。
		 */
		public static void reportBudgetSpent() {
			budgetSpentThisTick = true;
		}

		/**
		 * 上一 tick（刚刚结束的那一 tick）的真实耗时，毫秒（规格 22.9）。
		 * <p>
		 * 1.7.10 的写入点：{@code MinecraftServer.tick()} 在本 tick 开头自增 {@code tickCounter}
		 * （MinecraftServer.java:608），在本 tick 末尾把耗时写进 {@code tickTimeArray[tickCounter % 100]}
		 * （:645），而 FML 的 {@code ServerTickEvent(Phase.END)} 要到 :661 的 {@code onPostServerTick()}
		 * 才触发。本方法正是在 Phase.END 调用的，所以此刻 {@code tickCounter % 100} 恰好是刚结束这一 tick
		 * 的槽位（写 {@code (tickCounter - 1)} 会读到再往前一个 tick）。
		 * <p>
		 * {@code tickCounter} 本身是私有字段（MinecraftServer.java:114），这里用公开的
		 * {@code getTickCounter()}（:1287）读取。
		 */
		private static double lastTickMspt(MinecraftServer server) {
			long[] recent = server.tickTimeArray;

			// tickCounter 在 tick 开头自增，取值恒为非负，取模不会得到负数下标
			return recent[server.getTickCounter() % recent.length] * 1.0E-6D;
		}

		/** 上一 tick 的实测耗时（毫秒）。熔断的判据量，GUI 与日志可对照平均值使用（规格 22.9）。 */
		public static double getLastTickMs() {
			return lastTickMs;
		}

		/**
		 * 每游戏 tick 由 {@code TickEvents} 在 {@code Phase.END} 调用一次。
		 * 注册路径沿用项目既有的 {@code FMLBus.register(new TickEvents())}（PECore），
		 * 本类不自己注册事件，避免重复注册与构造期时序问题。
		 */
		public static void onServerTick() {
			MinecraftServer server = MinecraftServer.getServer();

			if (server == null) return;

			serverTicks++;

			// 「上一 tick 是否真的花过预算」（规格 22.7.1）：读一次立刻清零，下一 tick 由 TimeWatch 重新上报
			boolean spent = budgetSpentThisTick;
			budgetSpentThisTick = false;

			// 原版读法：MathHelper.average(tickTimeArray) * 1.0E-6（MinecraftServer.java:1128）
			double current = MathHelper.average(server.tickTimeArray) * 1.0E-6D;

			// 开服早期数组全是 0：既不是有效读数，也不能拿来判定
			if (current <= 0.0D) return;

			mspt = current;
			hasMspt = true;

			// 规格 22.9：熔断用「刚结束这一 tick 的真实耗时」；软刹车继续用上面那份 100 tick 平均值
			lastTickMs = lastTickMspt(server);

			// 冷却中：继续监控，但不重新判定，也不加速
			if (tripped) {
				if (serverTicks - trippedAtServerTick < COOLDOWN_TICKS) return;

				tripped = false;
				overloadTicks = 0;
			}

			// 暖机期不计连续超限次数（开服早期 tickTimeArray 未填满）
			if (serverTicks < WARMUP_TICKS) return;

			// 规格 22.9：判据是上一 tick 的实测耗时，不是 100 tick 平均值
			boolean overCeiling = lastTickMs > ProjectEConfig.timeWatchHardCeilingMspt;

			// 硬熔断（规格 22.4 + 22.7.1）：连续 N 个 tick 都超过 HARD_CEILING <b>且这些 tick 真的花过预算</b>
			// 才切断。没花预算说明软刹车早把预算算成 0、根本没在加速 —— 熔断兜的是软刹车失控，
			// 不是「服务器本来就慢」，所以这类 tick 直接归零（基线 263 ms 的基地走的就是这条分支）。
			if (overCeiling && spent) {
				overloadTicks++;

				if (overloadTicks >= ProjectEConfig.timeWatchHardCeilingTicks) trip(lastTickMs, current);
			} else {
				// 自检线索（规格 22.7.1）：本来在计数、却因为这一 tick 没花预算而停下时记一行；
				// 归零后不再重复打，不会刷屏。
				if (overloadTicks > 0 && overCeiling) {
					PELogger.logInfo("Watch of Flowing Time: last tick %.2f ms is above %.2f ms but no budget was spent this tick; overload counter reset (spec 22.7.1)",
						lastTickMs, ProjectEConfig.timeWatchHardCeilingMspt);
				}

				overloadTicks = 0;
			}
		}

		/**
		 * @param triggerMs 触发时的上一 tick 实测耗时（规格 22.9 的判据量）
		 * @param avgMspt   触发时的 100 tick 平均值（软刹车的量，一并记进日志便于对照）
		 */
		private static void trip(double triggerMs, double avgMspt) {
			tripped = true;
			trippedMspt = triggerMs;
			trippedAtServerTick = serverTicks;

			PELogger.logWarn("Watch of Flowing Time: last tick %.2f ms (100-tick avg %.2f ms) stayed above %.2f ms for %d ticks while spending budget; measured-poll acceleration paused for %d ticks (GT injection is braked by the same budget)",
				triggerMs, avgMspt, ProjectEConfig.timeWatchHardCeilingMspt,
				ProjectEConfig.timeWatchHardCeilingTicks, COOLDOWN_TICKS);
		}

		/** 熔断中 -> 一个 updateEntity 都不许调用（规格 22.4 动作 1 / 验收 79）。 */
		public static boolean isTripped() {
			return tripped;
		}

		/** 是否已经有可信的 MSPT 读数（没有时软刹车回落到玩家上限）。 */
		public static boolean hasMspt() {
			return hasMspt;
		}

		public static double getMspt() {
			return mspt;
		}

		/** 当前连续超过硬上限的 tick 数（GUI 报告用）。 */
		public static int getOverloadTicks() {
			return overloadTicks;
		}

		/** 触发熔断时那一 tick 的实测耗时（毫秒；GUI 报告用）。 */
		public static double getTrippedMspt() {
			return trippedMspt;
		}

		/** 冷却剩余毫秒（GUI 报告用）。 */
		public static double getRemainingCooldownMs() {
			if (!tripped) return 0.0D;

			long remain = COOLDOWN_TICKS - (serverTicks - trippedAtServerTick);

			return remain <= 0L ? 0.0D : remain * 50.0D;
		}
	}
}
