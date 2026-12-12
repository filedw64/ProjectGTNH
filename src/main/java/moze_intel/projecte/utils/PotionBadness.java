package moze_intel.projecte.utils;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import net.minecraft.potion.Potion;

/**
 * 判断一个药水 id 是不是「负面」，给「清除全部负面效果」用。
 *
 * <h2>为什么不直接调 API</h2>
 * 1.7.10 的 {@code Potion#isBadEffect()} 标了 {@code @SideOnly(Side.CLIENT)}，专用服务端上不能调；
 * {@code PotionEffect} 上也没有 {@code getIsPotionBad()}，只有 id / 时长 / 等级。
 * 服务端手里能用的只有 {@code Potion.potionTypes} 这张表，于是负面标记只能反射读 {@code Potion} 里那个
 * 没标 {@code @SideOnly} 的 {@code private final boolean isBadEffect}。
 *
 * <h2>反射拿不到时</h2>
 * 先按名字命中，名字对不上再扫 boolean 字段（只认名字里带 {@code bad} 的唯一一个）；两条都失败就退回内置名单
 * （原版 1.7.10 的 9 个负面 id），降级那一次留一条日志。{@link #usingFallback()} 可以看走的哪条路。
 */
public final class PotionBadness
{
	/** 原版 1.7.10 的负面药水 id：反射不可用时的兜底名单。 */
	private static final Set<Integer> FALLBACK_BAD = new HashSet<>();
	/**
	 * 按名字找的候选，按序尝试：MCP 名在前，SRG 名在后。
	 * 生产的 1.7.10 运行期字段叫 SRG 名——{@code unpacked/srgs/mcp-srg.srg} 第 2544 行
	 * {@code Potion/isBadEffect → Potion/field_76418_K}——只认 MCP 名在生产上必然命中不到，
	 * 会一路降级到内置名单。
	 */
	private static final String[] NAME_CANDIDATES = { "isBadEffect", "field_76418_K" };

	// 字段只解析一次，之后只读这两个静态量
	private static Field badField;
	private static boolean resolved;
	private static boolean fallback;

	static
	{
		final int[] vanillaBad = { 2, 4, 6, 9, 15, 17, 18, 19, 20 };

		for (int id : vanillaBad)
			FALLBACK_BAD.add(id);
	}

	private PotionBadness()
	{
	}

	/** 这个药水 id 是不是负面效果。越界、负数、空位一律 false，不抛异常。 */
	public static boolean isBad(int potionId)
	{
		if (potionId < 0)
			return false;

		final Potion[] types = Potion.potionTypes;

		if (types == null || potionId >= types.length)
			return false;

		final Potion potion = types[potionId];

		// 空位：这个 id 上没有药水，谈不上负面
		if (potion == null)
			return false;

		final Field field = resolve();

		if (field == null)
		{
			degrade();
			return FALLBACK_BAD.contains(potionId);
		}

		try
		{
			return field.getBoolean(potion);
		}
		catch (Throwable t)
		{
			// 字段找得到却读不动：当作反射不可用，改走名单，之后不再重试
			badField = null;
			degrade();
			return FALLBACK_BAD.contains(potionId);
		}
	}

	/** 是不是已经降级到内置名单了（验收时观察走哪条路用）。 */
	public static boolean usingFallback()
	{
		return fallback;
	}

	/** 字段解析一次就缓存，失败也算解析过，不再反复扫反射。 */
	private static Field resolve()
	{
		if (resolved)
			return badField;

		resolved = true;
		badField = findField();
		return badField;
	}

	/** 先按名字命中；名字对不上再扫 boolean 字段，只认「名字里带 bad」的唯一一个。 */
	private static Field findField()
	{
		for (String name : NAME_CANDIDATES)
		{
			try
			{
				final Field named = Potion.class.getDeclaredField(name);
				named.setAccessible(true);
				return named;
			}
			catch (Throwable ignored)
			{
				// 换下一个候选名
			}
		}

		Field found = null;

		for (Field field : Potion.class.getDeclaredFields())
		{
			if (field.getType() != boolean.class)
				continue;

			if (!field.getName().toLowerCase(Locale.ROOT).contains("bad"))
				continue;

			// 出现第二个候选就不猜了，交给名单
			if (found != null)
				return null;

			found = field;
		}

		if (found == null)
			return null;

		try
		{
			found.setAccessible(true);
		}
		catch (Throwable t)
		{
			return null;
		}

		return found;
	}

	/** 降级只留一条日志，之后不再刷。 */
	private static void degrade()
	{
		if (fallback)
			return;

		fallback = true;
		PELogger.logInfo("PotionBadness: 反射未命中 Potion 的负面标记字段，改用内置的原版负面名单（模组药水可能漏判）。");
	}
}
