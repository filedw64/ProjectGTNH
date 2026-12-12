package moze_intel.projecte.gameObjs.items.timewatch;

import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.metatileentity.implementations.MTEExtendedPowerMultiBlockBase;
import moze_intel.projecte.gameObjs.items.TimeWatch;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.PeBigParallel;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentText;

import java.math.BigInteger;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 付款上下文（规格 12.7）。
 * <p>
 * 扣电发生在 GT 类的 mixin 里（{@code MTEBasicMachine.drainEnergyForProcess}、3 处
 * {@code drainEnergyInput}），而「谁付钱」的知识在怀表手里。两边中间就靠这一个一次性上下文：
 * {@link TimeWatch} 每个 tick 对每条 type=0 绑定 {@code begin(...)}、{@code accelerate(...)}、
 * {@code end()}（try/finally 保证成对），mixin 侧只要 {@link #isActive()} 为真就从
 * {@link #getPayer()} 的账上付这一笔。
 * <p>
 * MC 服务端是单线程，所以静态字段是安全的；{@link #begin} 每 tick 重置轮次计数器（规格 12.9-27）。
 * <p>
 * <b>2026-11-24 反转（旧口径作废）。</b>此前这里只有「轮数」一个上限，理由是「GT 加速走的是进度注入、
 * O(1)、不吃自适应预算（规格 22.7.2 / 验收 84）」。用户实测极速 256 倍之后这条理由不成立：倍率 N 意味着
 * <b>每 tick 最多 N-1 = 255 次真实 tick 重入</b>，每一轮都含一次 {@code checkRecipe} 全表扫描，
 * 一台 1 tick 配方的机器单独就能把 MSPT 顶穿。所以现在注入路径<b>也吃自适应预算</b>（不封顶：
 * 服务器吃得住就跑满，吃不住由 {@link TimeWatch#budgetNanos} 自动降），上下文里因此多了一个
 * 「本轮截止时刻」，三处 {@code PeTtTimeWatch*} 的注入循环每轮都要问一次 {@link #budgetExhausted()}。
 * <p>
 * 付款的两条铁律：
 * <ul>
 * <li><b>第 1 个 tick 永远由机器自付</b>（规格第十八节）：怀表只买第 2..N 个虚拟 tick，
 * 机身的自然 tick 走的是没被拦截的原逻辑路径，上下文不覆盖它；</li>
 * <li><b>怀表付不出就安静地降速</b>（规格 18.8 情况 B）：付款失败只是这一个额外 tick 不成立，
 * 不停机、不报警、不写日志。</li>
 * </ul>
 */
public final class TimeWatchPaymentContext {

	/**
	 * 可被怀表推进虚拟 tick 的 GT 机器。
	 * <p>
	 * 这个接口由 mixin 直接加到目标类上（{@code MTEBasicMachine} 与 {@code MTEMultiBlockBase}），
	 * 所以 {@code instanceof} 判定与调用都是运行期的真实类型；实现体只能被怀表在付款上下文里调用，
	 * 因为里面的付款全部经过被拦截的 {@code drainEnergy*}。
	 */
	public interface Accelerable {
		/**
		 * 推进 {@code virtualTicks} 个虚拟 tick，返回实际推进的 tick 数（0 表示没推进）。
		 */
		int timewatch$advance(int virtualTicks);
	}

	/** 2 mB 蒸汽流体 = 1 点内部蒸汽值（规格 14.3，来源 {@code MetaTileEntity#fill} 的 aFluid.amount / 2） */
	public static final long STEAM_MB_PER_POINT = 2L;

	private static EntityPlayer payer;
	private static ItemStack watch;
	private static boolean extreme;
	/**
	 * 这一轮绑定的加速方式（0 自动 / 1 强制跳进度 / 2 强制逐 tick 重入），由
	 * {@code TimeWatch.accelerateTargets} 从 {@link TimeWatchBindings.Binding#getAccelMode()} 取出来经
	 * {@link #begin} 带进来。
	 * <p>
	 * <b>为什么不把 {@code Binding} 本身传进来。</b>三个 {@code PeTtTimeWatch*} mixin 是打在 GT 类上的，
	 * 它们只需要「这一轮该怎么推」这一个答案；让它们认识怀表的绑定记录类型，等于把 GT 宿主的字节码
	 * 绑到 {@code moze_intel.projecte.gameObjs.items.timewatch} 这个包的内部结构上 —— 以后改 Binding 的
	 * 字段/构造器就会连带牵动 mixin（编译期就要依赖，运行期还要多解析一个类）。这里只暴露两个
	 * <b>语义化</b>的方法（{@link #acceleratesByReentry()} / {@link #jumpsProgressFirst()}），
	 * mixin 侧就只剩「重入 or 跳进度」这一个分支，三种加速方式的分派规则只写在<b>一处</b>。
	 */
	private static int accelMode = TimeWatchBindings.ACCEL_AUTO;
	/**
	 * 电池槽里是不是六级终焉之星（无限 EMC）。
	 * <p>
	 * <b>为什么它存在这里、而不是付款时现查</b>：{@link #payMachineEnergy} 是「每条目标每 tick」都走的
	 * 最热路径，判定一次要读 NBT、要比 Item 引用；而「电池槽里放的是什么」一个 tick 内不可能变。
	 * 所以由 {@link TimeWatch#applyAcceleration} 每 tick 算一次，{@link #begin} 带进来，这里只读。
	 */
	private static boolean watchInfinite;
	private static int roundsLeft;
	private static int roundsPaid;
	/**
	 * 本轮截止时刻（{@link System#nanoTime()} 口径，<b>不是</b>世界 tick）。由
	 * {@link TimeWatch#applyAcceleration} 每 tick 用 {@link #deadlineFor} 从自适应预算算一次，
	 * 经 {@link #begin} 带进来；注入循环每轮拿 {@link #budgetExhausted()} 判一次。
	 * <p>
	 * <b>为什么把截止时刻搬进上下文，而不是让 mixin 每轮重算一遍预算。</b>预算问的是「本 tick 还剩多少时间」，
	 * 答案必须是一个固定的瞬间：每轮重算永远得到「从现在起还有一份预算」，窗口被无限续期，刹车就没了。
	 * 另外它与 {@code accelerateTargets} 里重放路径用的 {@code stopTime} 是<b>同一个数</b>，
	 * 两路才共享同一份预算而不是各吃一份。
	 */
	private static long deadlineNanos;

	private TimeWatchPaymentContext() {}

	// ---------------------------------------------------------------- 生命周期

	/**
	 * 进入怀表付款窗口。{@code budget} 是本 tick 允许的额外轮数（倍率 N 就是 N-1），
	 * {@code infiniteEmc} 是本 tick 的「电池槽是六级终焉之星」结论（每 tick 只判一次），
	 * {@code deadlineNanos} 是本轮截止时刻（纳秒，{@link #deadlineFor} 的结果），
	 * {@code accelMode} 是这条绑定的加速方式（{@link TimeWatchBindings#ACCEL_AUTO} / JUMP / STEP）。
	 */
	public static void begin(EntityPlayer player, ItemStack stack, int budget, boolean extremeMode, boolean infiniteEmc,
		long deadlineNanos, int accelMode) {
		payer = player;
		watch = stack;
		extreme = extremeMode;
		watchInfinite = infiniteEmc;
		roundsLeft = Math.max(0, budget);
		roundsPaid = 0;
		TimeWatchPaymentContext.deadlineNanos = deadlineNanos;
		TimeWatchPaymentContext.accelMode = TimeWatchBindings.clampAccelMode(accelMode);
	}

	/** 退出付款窗口。{@link TimeWatch} 用 try/finally 保证一定调到。 */
	public static void end() {
		payer = null;
		watch = null;
		extreme = false;
		watchInfinite = false;
		roundsLeft = 0;
		deadlineNanos = 0L;
		accelMode = TimeWatchBindings.ACCEL_AUTO;
	}

	public static boolean isActive() {
		return payer != null;
	}

	public static EntityPlayer getPayer() {
		return payer;
	}

	/** 本 tick 正在驱动的怀表（蒸汽罐挂在它身上）。 */
	public static ItemStack getWatch() {
		return watch;
	}

	public static boolean isExtreme() {
		return payer != null && extreme;
	}

	/** 这一轮绑定的加速方式原始值（{@link TimeWatchBindings#ACCEL_AUTO} 等）。 */
	public static int accelMode() {
		return accelMode;
	}

	/**
	 * 这一轮<b>该走「逐 tick 重入」循环</b>吗？三态的判定规则只写在这里一处：
	 * <ul>
	 *   <li>{@code STEP} → 是（即使没开极速）；</li>
	 *   <li>{@code JUMP} → 否（即使开了极速）；</li>
	 *   <li>{@code AUTO} → 跟着极速开关走，与加这个字段之前<b>完全一致</b>。</li>
	 * </ul>
	 */
	public static boolean acceleratesByReentry() {
		if (payer == null) return false;

		if (accelMode == TimeWatchBindings.ACCEL_STEP) return true;
		if (accelMode == TimeWatchBindings.ACCEL_JUMP) return false;

		return extreme;
	}

	/**
	 * 走到重入循环时，<b>先把进度跳到 {@code max-1}</b> 吗？只有「自动 + 极速」这一种组合跳：
	 * <ul>
	 *   <li>{@code AUTO + 极速} = 老行为（跳进 + 重入），必须逐字节保持；</li>
	 *   <li>{@code STEP} 明确要求「不跳进度」，所以它一轮一轮真的跑；</li>
	 *   <li>{@code JUMP} 根本不进这个循环（见 {@link #acceleratesByReentry()}）。</li>
	 * </ul>
	 */
	public static boolean jumpsProgressFirst() {
		return payer != null && accelMode == TimeWatchBindings.ACCEL_AUTO && extreme;
	}

	/** 本 tick 还允许付的额外轮数。 */
	public static int remainingRounds() {
		return roundsLeft;
	}

	/** 本 tick 已经被怀表付掉的轮数（mixin 用它确认这一轮真的走了付款路径）。 */
	public static int paidRounds() {
		return roundsPaid;
	}

	/** 本轮截止时刻（{@link System#nanoTime()} 口径）；窗口没开时为 0。 */
	public static long deadlineNanos() {
		return deadlineNanos;
	}

	/**
	 * 本轮预算是不是已经用完 —— 注入循环每一轮/每一格之前问这一次，为真就 <b>break</b>（安静降速）。
	 * <p>
	 * 三种情形合并成同一个答案，这正是本方法存在的意义：
	 * <ul>
	 *   <li><b>预算为 0</b>（MSPT 已经越过目标值）：{@link #deadlineFor} 让截止时刻等于起点本身，
	 *       于是<b>第一次判定就为真</b>，机器一个虚拟 tick 都不推进——与方块重放的 {@code replayStopped}
	 *       同形，这是 2026-11-24 反转后的核心语义；</li>
	 *   <li>窗口已经跑满（轮到截止时刻）；</li>
	 *   <li>付款窗口根本没开（{@code payer == null}）：没人在为这台机器付钱，注入不该发生。</li>
	 * </ul>
	 */
	public static boolean budgetExhausted() {
		if (payer == null) return true;

		return exhaustedBy(System.nanoTime(), deadlineNanos);
	}

	/**
	 * 纯函数：截止时刻 = 起点 + 预算，<b>预算 &lt;= 0 时截止时刻就是起点本身</b>。
	 * <p>
	 * 后一条是「预算为 0 就完全不推进」的实现手段：判据永远是 {@code now >= deadline}，
	 * 于是零预算不需要在调用方多写一个分支，第一轮判定就直接成立。饱和加法保证不会绕回负数
	 * （{@code nanoTime} 的取值本来就可以任意，绕回去会让一个已经超支的窗口永远不过期）。
	 */
	public static long deadlineFor(long startNanos, long budgetNanos) {
		if (budgetNanos <= 0L) return startNanos;
		// 饱和：超过 Long.MAX_VALUE 就钉在上限，绝不绕成负数
		if (startNanos > Long.MAX_VALUE - budgetNanos) return Long.MAX_VALUE;

		return startNanos + budgetNanos;
	}

	/** 纯函数：到点了没有。{@code now == deadline} 算到点（预算刚好用尽，不再放行下一轮）。 */
	public static boolean exhaustedBy(long nowNanos, long deadlineNanos) {
		return nowNanos >= deadlineNanos;
	}

	// 极限加速曾经需要 extendBudget(int)：一次付 (R-1) 个 tick，而 R 只有机器自己知道，所以由机器侧把本轮
	// 预算抬上去。现在极限改成「跳进到 max-1 之后逐轮跑真实 tick」，每一轮都是机器自己的一次 onPostTick /
	// runMachine、付款在那一轮内部发生，轮数天然就是 begin(...) 传进来的 N-1，不再需要一次性抬预算，于是这个方法
	// 连同它的唯一调用点一起删掉（留着就是死代码，还会诱导后来者在机器侧再扣一笔，与逐轮付款双扣）。

	// ---------------------------------------------------------------- 付款

	/**
	 * 由怀表替机器付 {@code amount} 点内部能量：蒸汽机器按 2 mB/点扣蒸汽罐，其余扣 EU 额度。
	 * <p>
	 * <b>怀表的 EMC 缓存最多抵掉这笔账的一半</b>（第八节的口径）：抵账先发生，剩下的那部分才走上面
	 * 两条原有通路。缓存为 0 时行为与改造前逐位相同。
	 * <p>
	 * 付不出来返回 false —— 调用方据此把该 tick 当成「不成立」，机器按自身逻辑继续，**不是停机**
	 * （规格 18.8 情况 B）。成功时消耗一轮预算。
	 */
	public static boolean payMachineEnergy(long amount, boolean steampowered) {
		if (!isActive() || roundsLeft <= 0) return false;
		// 0 消耗的机器（空闲/免费配方）：与原逻辑一样直接放行，且不占轮次
		if (amount <= 0L) return true;

		long emcSpent = 0L;
		long bill;

		if (watchInfinite) {
			// ★ 六级终焉之星 = 账单固定减半，且短路掉一切 EMC 运算：
			//   不读缓存、不算汇率、不写 NBT（也就没有「把 Long.MAX_VALUE 递减」那类溢出与假数值）
			bill = TimeWatchEnergy.halfBill(amount);
		} else {
			// 热路径：一次 NBT 读 + 两次整数除法，零分配、零 BigInteger
			long cache = TimeWatch.getWatchEmc(watch);
			long credit = TimeWatchEnergy.emcCredit(amount, steampowered, cache);

			emcSpent = TimeWatchEnergy.emcNeededForCredit(credit, steampowered);
			bill = amount - credit;
		}

		// 先付「剩下的那一半」：付不出来就整体失败，缓存的 EMC 一分都不能动（否则等于白扔）
		if (steampowered) {
			if (!TimeWatch.drainSteam(watch, steamMbFor(bill))) return false;
		} else {
			BigInteger stored = TimeWatchPlayerData.getStoredEU(payer);
			BigInteger cost = BigInteger.valueOf(bill);

			// BigInteger 比较：20 位额度转 long 会截断成负数
			if (stored.compareTo(cost) < 0) return false;

			TimeWatchPlayerData.setStoredEU(payer, stored.subtract(cost));
		}

		if (emcSpent > 0L) TimeWatch.spendWatchEmc(watch, emcSpent);

		roundsLeft--;
		roundsPaid++;

		return true;
	}

	/**
	 * 同一笔付款的「付不付得起」预判，不扣款。
	 * mixin 用它在一轮重入之前就判定情况 B，从而根本不去触发机器的停机路径。
	 * <p>
	 * 判据必须与 {@link #payMachineEnergy} 完全同构（同样的抵扣、同样的余量），否则预判说付得起、
	 * 真扣时又说付不起，机器会走进「以为有电、其实没电」的停机分支。
	 */
	public static boolean canPayMachineEnergy(long amount, boolean steampowered) {
		if (!isActive() || roundsLeft <= 0) return false;
		if (amount <= 0L) return true;

		long bill;

		if (watchInfinite) {
			bill = TimeWatchEnergy.halfBill(amount);
		} else {
			long cache = TimeWatch.getWatchEmc(watch);
			bill = amount - TimeWatchEnergy.emcCredit(amount, steampowered, cache);
		}

		if (steampowered) return TimeWatch.getSteamMB(watch) >= steamMbFor(bill);

		return TimeWatchPlayerData.getStoredEU(payer)
			.compareTo(BigInteger.valueOf(bill)) >= 0;
	}

	/** 内部蒸汽点 -> mB，饱和到 int 上限，绝不溢出成负数。 */
	private static long steamMbFor(long amount) {
		if (amount > Integer.MAX_VALUE / STEAM_MB_PER_POINT) return Integer.MAX_VALUE;

		return amount * STEAM_MB_PER_POINT;
	}

	// ---------------------------------------------------------------- 注入路径的取证探针

	/**
	 * 极速（重入）分支的<b>原因码探针</b>，<b>默认关闭</b>。
	 * <p>
	 * 为什么需要它：实机观测到「{@code extreme=true} 的绑定返回 done=0，而同 tick 的
	 * {@code extreme=false} 绑定（砖高炉）返回 done=15」，而本模组的日志通道是死的（log4j 与
	 * System.out 都不进 latest.log），能用的只有聊天栏。所以这里的探针走聊天栏。
	 * <p>
	 * 为什么默认 false 而不是加配置项：开关在一个 {@code static final} 上时，JIT 能把整段分支当死代码，
	 * 玩家既不花开销也看不到任何多余输出；玩家不需要它，开发者要它时改一个常量重编即可。
	 * 格式固定 {@code [PE TW-X] ...}，方便在聊天栏里一眼定位。
	 */
	public static final boolean DEBUG_EXTREME = false;

	/**
	 * 打一行极速分支出口的原因码（{@code budget} / {@code norecipe} / {@code canpay} / {@code ran N}）。
	 * {@link #DEBUG_EXTREME} 为 false 时第一句就返回，不拼字符串、不碰聊天栏。
	 */
	public static void extremeProbe(String reason) {
		if (!DEBUG_EXTREME) return;
		if (payer == null) return;

		payer.addChatComponentMessage(new ChatComponentText("[PE TW-X] " + reason));
	}

	// ---------------------------------------------------------------- 机器侧判定

	/** 这台机器烧的是蒸汽而不是 EU（{@code MetaTileEntity#isSteampowered}）。 */
	public static boolean isSteamPowered(Object machine) {
		return machine instanceof MetaTileEntity mte && mte.isSteampowered();
	}

	/**
	 * 恒宇能源仓（角色 22 / {@code COSMIC_ENERGY}）是否可达。
	 * <p>
	 * 判定复用既有实现 {@link PeBigParallel#moduleHost}，不新造逻辑（规格 13.1/13.3）。
	 * 可达时怀表<b>不介入付款</b>：那条路径本来就从无线 EU 账本按次扣，本身已是严格 1:1，
	 * 怀表再付一次就是双扣。单方块机器不是多方块，挂不了这个仓角色，所以那边恒为 false。
	 */
	public static boolean cosmicReachable(Object machine) {
		if (!(machine instanceof MTEMultiBlockBase multi)) return false;

		return PeBigParallel.moduleHost(multi, HatchRole.COSMIC_ENERGY) != null;
	}

	// ---------------------------------------------------------------- 停摆后的单价缓存

	/**
	 * 「机器 -> 上一条配方的每 tick 单价」（规格 18.6 情况 A 的多方块版）。
	 * <p>
	 * 为什么非得缓存：多方块缺电时 GT 的 {@code MTEMultiBlockBase.stopMachine} 把
	 * {@code mEUt}、{@code mProgresstime}、{@code mMaxProgresstime} <b>一起清零</b>
	 * （{@code MTEMultiBlockBase.java:1289-1292}），而单价 {@code getActualEnergyUsage()}
	 * 正是从 {@code mEUt} 算出来的（{@code :940-942}）——配方一被清空，这台机器就再也算不出
	 * 「上一条配方多少 EU/t」，惩罚也就无从扣起。单方块那边 {@code mProgresstime} 置 -100 但配方
	 * （{@code mEUt}）保留，所以同一件事原本只在多方块上失效。这里补的就是那个单价。
	 * <p>
	 * 弱引用键：机器 tile 一旦被拆除/卸载，MTE 对象不再被世界引用，条目自己就消失了，
	 * 所以这里既不需要淘汰线程，也不会拖住一台已经没人认领的机器。键按对象同一性比较——
	 * {@code MetaTileEntity} 没有覆盖 {@code equals}/{@code hashCode}，用的就是默认的同一性语义。
	 * MC 服务端是单线程，但缓存是静态的，加锁只是为了让 WeakHashMap 的读写不交叉。
	 */
	private static final Map<Object, Long> LAST_UNIT_PRICE = new WeakHashMap<>();

	/**
	 * 记下这台机器当前配方的每 tick 单价（{@code perTick <= 0} 等于「没有单价」，直接清掉）。
	 * 机器重新拿到配方时用新单价覆盖旧值——这是缓存的正常寿命，不是特例。
	 */
	public static void rememberUnitPrice(Object machine, long perTick) {
		if (machine == null) return;

		synchronized (LAST_UNIT_PRICE) {
			if (perTick <= 0L) {
				LAST_UNIT_PRICE.remove(machine);
			} else {
				LAST_UNIT_PRICE.put(machine, perTick);
			}
		}
	}

	/** 这台机器上一条配方的每 tick 单价；0 表示没有（从没在怀表下跑过配方）。 */
	public static long lastUnitPrice(Object machine) {
		if (machine == null) return 0L;

		synchronized (LAST_UNIT_PRICE) {
			Long price = LAST_UNIT_PRICE.get(machine);

			return price == null ? 0L : price;
		}
	}

	/** 丢掉一台机器的缓存单价：绑定被移除、tile 失效、cosmic 接管这三种时候用。 */
	public static void forgetUnitPrice(Object machine) {
		if (machine == null) return;

		synchronized (LAST_UNIT_PRICE) {
			LAST_UNIT_PRICE.remove(machine);
		}
	}

	// ---------------------------------------------------------------- 扣电口归属

	/** 每类机器问过一次就记住答案，键同样是弱引用（类卸载不影响）。 */
	private static final Map<Class<?>, Boolean> INTERCEPTED_ENERGY_PORT = new WeakHashMap<>();

	/**
	 * 这台机器的扣电口是不是怀表拦得到的那两处（{@code MTEMultiBlockBase.drainEnergyInput}、
	 * {@code MTEExtendedPowerMultiBlockBase.drainEnergyInput}）。
	 * <p>
	 * <b>为什么必须问.</b>多方块的加速靠重入 {@code runMachine}（{@code MTEMultiBlockBase.java:727}），
	 * 而重入里机器自己的 {@code onRunningTick}（{@code :932}）会调<b>它自己那份</b>
	 * {@code drainEnergyInput}。只要那份被怀表拦到，付款就由怀表付、{@code onRunningTick} 得到 true；
	 * 而拦不到的那份（聚变堆 {@code MTEFusionComputer.drainEnergyInput} 恒 {@code return false}，
	 * {@code MTEFusionComputer.java:440-442}）拿到的是 false，GT 会当成真的缺电并
	 * {@code stopMachine(POWER_LOSS)}（{@code :933}）——<b>怀表就成了一台能替玩家停机的东西</b>。
	 * 宁可这台机器不被加速，也不能让怀表有停机能力。
	 * <p>
	 * 判据是该方法最派生的声明类：只有声明在我们打补丁的那两个类上，付款才一定经过怀表。
	 * 子类覆盖之后仍调 {@code super} 的机器因此被保守地排除在外（不加速，但也不会被停机）。
	 */
	public static boolean paysThroughIntercept(Object machine) {
		if (!(machine instanceof MTEMultiBlockBase)) return false;

		final Class<?> type = machine.getClass();
		Boolean known;

		synchronized (INTERCEPTED_ENERGY_PORT) {
			known = INTERCEPTED_ENERGY_PORT.get(type);
		}

		if (known != null) return known;

		boolean covered;

		try {
			final Class<?> owner = type.getMethod("drainEnergyInput", long.class).getDeclaringClass();

			covered = owner == MTEMultiBlockBase.class || owner == MTEExtendedPowerMultiBlockBase.class;
		} catch (NoSuchMethodException | RuntimeException notOurs) {
			covered = false;
		}

		synchronized (INTERCEPTED_ENERGY_PORT) {
			INTERCEPTED_ENERGY_PORT.put(type, covered);
		}

		return covered;
	}
}
