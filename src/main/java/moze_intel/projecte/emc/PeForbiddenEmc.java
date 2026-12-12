package moze_intel.projecte.emc;

import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

import net.minecraft.item.Item;

import moze_intel.projecte.config.ProjectEConfig;

/**
 * 强制没有 EMC 的物品类别（黑名单），在 EMC 表<b>全部算完、过滤之后</b>再剔一遍。
 *
 * <p>为什么必须在最后剔、而不是早点拦：{@code /projecte setEMC} 与 {@code custom_emc.cfg} 走的是
 * {@code CustomEMCMapper.setValueBefore}，那是「冻结值」，任何 mapper 都改不动它。只有等
 * {@code generateValues()} 结束、把表拿到手里之后再删，才能保证「手动定价也拿不到 EMC」。</p>
 *
 * <p>为什么按<b>类名前缀</b>判、不按注册名或 damage 判：AE2 的存储元件是一个类族
 * （{@code appeng.items.storage.ItemBasicStorageCell} 用 damage 区分 1k/4k/16k/64k，
 * 另有 {@code ItemAdvancedStorageCell}/{@code ItemExtremeStorageCell}/{@code ItemViewCell}/
 * {@code ItemSpatialStorageCell}/{@code ItemCreativeStorageCell}/{@code ItemVoidStorageCell}），
 * 还会随 GTNH 版本增删。类名前缀在版本间最稳，也不给本工程引入 AE2 编译期依赖。</p>
 *
 * <p>为什么这些物品不能有 EMC：存储元件是「容器」，转化桌复制一个元件等于连带复制它整个内容物；
 * 一旦元件有价，就等于一个可无限放大的物品复制器。</p>
 */
public final class PeForbiddenEmc {

	/** 兜底前缀：配置读不到时仍然生效，避免玩家误删配置后失去保护。 */
	private static final String[] BUILTIN_PREFIXES = { "appeng.items.storage.", "appeng.items.tools.powered.ToolPortableCell" };

	private PeForbiddenEmc() {}

	public static boolean isForbidden(Item item) {
		if (item == null) return false;
		String className = item.getClass().getName();
		String[] prefixes = ProjectEConfig.forbiddenEmcClassPrefixes;
		if (prefixes == null || prefixes.length == 0) prefixes = BUILTIN_PREFIXES;
		for (String prefix : prefixes) {
			if (prefix == null) continue;
			String p = prefix.trim();
			if (p.isEmpty()) continue;
			if (className.startsWith(p) || className.toLowerCase(Locale.ROOT).equals(p.toLowerCase(Locale.ROOT))) return true;
		}
		return false;
	}

	/** @return 被剔掉的条目数。 */
	public static int prune(Map<NormalizedSimpleStack, Double> values) {
		if (values == null || values.isEmpty()) return 0;
		int removed = 0;
		for (Iterator<Map.Entry<NormalizedSimpleStack, Double>> it = values.entrySet().iterator(); it.hasNext();) {
			Map.Entry<NormalizedSimpleStack, Double> entry = it.next();
			if (!(entry.getKey() instanceof NormalizedSimpleStack.NSSItem nssItem)) continue;
			Item item = (Item) Item.itemRegistry.getObject(nssItem.itemName);
			if (isForbidden(item)) {
				it.remove();
				removed++;
			}
		}
		return removed;
	}
}
