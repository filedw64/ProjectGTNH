package moze_intel.projecte.utils;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;

/**
 * {@code @mod} 搜索的模组名解析：一个物品属于哪个模组，以及一个查询词是否指向那个模组。
 *
 * <p>要单独一个类，是因为「模组」在搜索结果里有两种写法。天权终端一直只认 mod id（{@code TConstruct}），而 NEI
 * 时代的转化桌认的是模组的人可读名（{@code Tinkers' Construct}）——两者都不是对方的子串，所以必须同时接受。用户
 * 实测的原始诉求就是「打 {@code @tinker} 要能搜出 Tinkers' Construct」。
 *
 * <p>Forge 的模组表只有在游戏加载后才有内容，裸 JVM 里取不到，所以整个访问都包在 {@code try} 里：任何异常（包括
 * {@code Loader} 静态初始化失败抛出的 {@code Error}）都降级成「只比 mod id」，并且**失败一次就不再重试**——模组表
 * 只在启动时建一次，重试没有意义，而每次搜索都会走到这里，反复重试等于把异常当成常态。形状照抄 {@link NeCharBridge}。
 */
public final class ModNames {

	/** modKey → 人可读名。值可以是 null，表示「查过，这个模组没有可读名」，这样每次 @ 查询不必再摸一遍模组表。 */
	private static final Map<String, String> NAME_BY_MOD_KEY = new HashMap<String, String>();
	private static final Object CACHE_LOCK = new Object();

	private static volatile boolean degraded;

	private ModNames() {}

	/** 物品所属模组键：注册名冒号前那一段（如 {@code TConstruct}）；取不到返回 null。 */
	public static String ofItem(ItemStack stack) {
		if (stack == null || stack.getItem() == null) return null;
		String registryName = Item.itemRegistry.getNameForObject(stack.getItem());
		if (registryName == null) return null;
		int colon = registryName.indexOf(':');
		return colon < 0 ? registryName : registryName.substring(0, colon);
	}

	/**
	 * needle 是否指向 modKey 这个模组：命中 id 本身，或命中该模组的人可读名（都是忽略大小写的子串）。
	 *
	 * <p>modKey 为 null 时视为不命中：{@link ItemQuery#containsIgnoreCase} 把 null 干草堆当作「处处命中」，那会让
	 * 每一条查不到所属模组的物品都被任意 {@code @} 查询放进来。
	 */
	public static boolean matches(String modKey, String needle) {
		if (needle == null || needle.isEmpty()) return true;
		if (modKey == null) return false;
		if (ItemQuery.containsIgnoreCase(modKey, needle)) return true;
		String readable = readableName(modKey);
		return readable != null && ItemQuery.containsIgnoreCase(readable, needle);
	}

	/** 查模组表拿人可读名；查不到、或模组表已经降级时返回 null。 */
	private static String readableName(String modKey) {
		synchronized (CACHE_LOCK) {
			if (NAME_BY_MOD_KEY.containsKey(modKey)) return NAME_BY_MOD_KEY.get(modKey);
		}

		String name = null;
		if (!degraded) {
			try {
				Map<String, ModContainer> mods = Loader.instance().getIndexedModList();
				ModContainer container = mods == null ? null : mods.get(modKey);
				name = container == null ? null : container.getName();
			} catch (Throwable t) {
				degrade(t);
				// 降级之后这个答案不再可信，不写进缓存占位。
				return null;
			}
		}

		synchronized (CACHE_LOCK) {
			NAME_BY_MOD_KEY.put(modKey, name);
		}
		return name;
	}

	/** 永久停用模组表查询，并把原因写进 debug 日志恰好一次。 */
	private static synchronized void degrade(Throwable cause) {
		if (degraded) return;
		degraded = true;
		try {
			PELogger.logDebug("@ search compares mod id only, mod table unusable: %s: %s",
					cause.getClass().getName(), String.valueOf(cause.getMessage()));
		} catch (Throwable ignored) {
			// 日志坏掉不能让搜索框跟着坏。
		}
	}
}
