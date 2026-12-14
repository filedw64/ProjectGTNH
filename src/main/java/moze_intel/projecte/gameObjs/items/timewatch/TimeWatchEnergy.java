package moze_intel.projecte.gameObjs.items.timewatch;

import java.math.BigInteger;

/**
 * 额度显示工具：把 BigInteger 额度变成可读文本与百分比。
 * <p>
 * 这里只做格式化，不碰 ItemStack、NBT 或玩家数据 —— 额度的读写全部在 {@link TimeWatchPlayerData}。
 */
public final class TimeWatchEnergy {

	private static final BigInteger THOUSAND = BigInteger.valueOf(1000L);
	private static final BigInteger TEN_THOUSAND = BigInteger.valueOf(10_000L);
	private static final BigInteger HUNDRED = BigInteger.valueOf(100L);
	private static final String[] SUFFIX = {"", "k", "M", "G", "T", "P", "E", "Z", "Y"};
	/** 怀表缓存的显示后缀：与 {@link #SUFFIX} 同一套量级，只是不带 k（需求给的是 K/M/G） */
	private static final String[] CACHE_SUFFIX = {"", "K", "M", "G", "T", "P", "E"};

	// ---------------------------------------------------------------- EMC 抵电费（纯整数，热路径）

	/**
	 * 1 EMC 抵多少 EU 的整数形态：<b>5/2 = 2.5</b>。
	 * 与 {@code TimeWatch.EU_PER_EMC}（AEGU 那条路）是同一个汇率，但两边不许互相引用：
	 * 那边是 AEGU 缓存 → EU 额度，这边是怀表缓存 → 电费，改一边不该动另一边。
	 */
	private static final long EU_EMC_NUM = 5L;
	private static final long EU_EMC_DEN = 2L;
	/** 1 EMC 抵多少蒸汽内部点（1 点 = 2 mB，见 {@code TimeWatchPaymentContext.STEAM_MB_PER_POINT}） */
	public static final long STEAM_POINTS_PER_EMC = 5L;

	/**
	 * 一笔账单最多能被怀表缓存抵掉多少，单位与 {@code steampowered} 同口径（EU 或蒸汽内部点）。
	 * <p>
	 * <b>只抵一半</b>：上限就是 {@code amount / 2}，多出来的部分玩家照旧用自己的额度 / 蒸汽罐付。
	 * 全程 long 整数、无分配 —— 这是「每条目标每 tick」都会走的路径。
	 * <p>
	 * 取整口径：先用 {@code ceil(cap/5)*2} 估「抵满上限要多少 EMC」（比精确值略大，
	 * 只是为了让下面的 clamped 计算有机会达到上限），真正扣多少由
	 * {@link #emcNeededForCredit(long, boolean)} 精算，所以既不会多扣也不会越过一半。
	 */
	public static long emcCredit(long amount, boolean steampowered, long cache) {
		if (amount <= 0L || cache <= 0L) return 0L;

		long cap = amount / 2L;

		if (cap <= 0L) return 0L;

		long need = ceilDiv(cap, STEAM_POINTS_PER_EMC);

		// EU 侧 1 EMC = 2.5：抵满 cap 的 EMC 需要量约为上面的两倍
		if (!steampowered) need *= 2L;

		long avail = Math.min(cache, need);
		long credit = steampowered ? avail * STEAM_POINTS_PER_EMC : avail * EU_EMC_NUM / EU_EMC_DEN;

		return Math.min(cap, credit);
	}

	/** 抵掉 {@code credit}（EU 或蒸汽点）实际要花多少 EMC（向上取整，绝不白送）。 */
	public static long emcNeededForCredit(long credit, boolean steampowered) {
		if (credit <= 0L) return 0L;

		return steampowered
			? ceilDiv(credit, STEAM_POINTS_PER_EMC)
			: ceilDiv(credit * EU_EMC_DEN, EU_EMC_NUM);
	}

	/**
	 * 账单减半（六级终焉之星的固定 50% 抵扣）。
	 * 与 {@link #emcCredit} 的区别：这条不看缓存、不算汇率、不扣任何东西，只把单子对折。
	 */
	public static long halfBill(long amount) {
		return amount <= 0L ? 0L : amount - amount / 2L;
	}

	private static long ceilDiv(long value, long divisor) {
		return value <= 0L || divisor <= 0L ? 0L : (value + divisor - 1L) / divisor;
	}

	// ---------------------------------------------------------------- 缓存显示

	/**
	 * 怀表缓存的可读化：<b>两位小数 + K/M/G/T/P/E 后缀</b>（{@code 1710 -> 1.71K}）。
	 * <p>
	 * 为什么不复用 {@link #formatEU(BigInteger)}：那个只有一位小数，而且入参是 BigInteger ——
	 * 面板每帧都要读这个值，装箱与除法都落在渲染路径上。这里全程 long 整数除法，
	 * 连 double 都不经过（1e18 在 double 里只剩 15 位有效数字，末两位小数会乱跳）。
	 */
	public static String formatCache(long value) {
		if (value <= 0L) return "0";
		if (value < 1000L) return Long.toString(value);

		long divisor = 1L;
		int tier = 0;

		while (tier < CACHE_SUFFIX.length - 1 && value / (divisor * 1000L) > 0L) {
			divisor *= 1000L;
			tier++;
		}

		// 百分之一单位：divisor 至少 1000，除完仍是整数
		long hundredths = value / (divisor / 100L);
		long fraction = hundredths % 100L;

		StringBuilder out = new StringBuilder(16);

		out.append(hundredths / 100L).append('.');

		if (fraction < 10L) out.append('0');

		return out.append(fraction).append(CACHE_SUFFIX[tier]).toString();
	}

	private TimeWatchEnergy() {}

	public static int percent(BigInteger stored, BigInteger capacity) {
		if (stored == null || capacity == null || stored.signum() <= 0 || capacity.signum() <= 0) return 0;

		BigInteger value = stored.multiply(HUNDRED).divide(capacity);

		return value.compareTo(HUNDRED) > 0 ? 100 : value.intValue();
	}

	/**
	 * 长数字可读化：小于一万原样输出，其余缩到 k/M/G/T/P/E/Z/Y 并保留一位小数。
	 */
	public static String formatEU(BigInteger value) {
		if (value == null || value.signum() <= 0) return "0";

		if (value.compareTo(TEN_THOUSAND) < 0) return value.toString();

		int tier = 0;
		BigInteger divisor = BigInteger.ONE;

		while (tier < SUFFIX.length - 1 && value.compareTo(divisor.multiply(THOUSAND)) >= 0) {
			divisor = divisor.multiply(THOUSAND);
			tier++;
		}

		BigInteger tenths = value.multiply(BigInteger.TEN).divide(divisor);

		return tenths.divide(BigInteger.TEN) + "." + tenths.mod(BigInteger.TEN) + SUFFIX[tier];
	}
}
