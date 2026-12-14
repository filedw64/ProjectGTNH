package moze_intel.projecte.utils;

import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.ObjHandler;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/**
 * 宝石头盔的 RF 太阳能板升级：消耗能量收集器换等级。
 *
 * <h2>等级与倍率</h2>
 * 0 级就是基准出力（{@code gemArmorRfPerTick}，默认 4000 RF/t），三个前置档各乘一次：
 * <ul>
 *   <li>0 → 1：消耗能量收集器 MK1，×1.5</li>
 *   <li>1 → 2：消耗能量收集器 MK2，×1.5（累计 ×2.25）</li>
 *   <li>2 → 3：消耗能量收集器 MK3，×2.5（累计 ×5.625）</li>
 *   <li>3 → 之后每级：消耗一个 MK3，额外 ×1.01</li>
 * </ul>
 * 上限默认 66 级 = MK1 一枚 + MK2 一枚 + MK3 一整组（64 枚）。
 *
 * <h2>能量从哪来</h2>
 * 需求写明"由游离的 EMC 发电"，所以这里既不看白天、不看是否露天、也不消耗玩家自己的 EMC：
 * 戴着就发，纯出力。
 */
public final class GemArmorUpgrade
{
	/** 前三级的独立乘数。 */
	private static final double[] TIER_MULTIPLIER = {1.5D, 1.5D, 2.5D};
	/** 三级之后每级额外的乘数。 */
	private static final double EXTRA_STEP = 1.01D;

	private GemArmorUpgrade() {}

	public static double multiplier(int level)
	{
		double multiplier = 1.0D;
		final int tiers = Math.min(level, TIER_MULTIPLIER.length);

		for (int i = 0; i < tiers; i++)
			multiplier *= TIER_MULTIPLIER[i];

		if (level > TIER_MULTIPLIER.length)
			multiplier *= Math.pow(EXTRA_STEP, level - TIER_MULTIPLIER.length);

		return multiplier;
	}

	/** 当前等级升下一级要消耗的收集器（方块要取它的 ItemBlock；背包里存的是 ItemBlock）。 */
	public static Item requiredCollector(int currentLevel)
	{
		if (currentLevel <= 0)
			return Item.getItemFromBlock(ObjHandler.energyCollector);

		if (currentLevel == 1)
			return Item.getItemFromBlock(ObjHandler.collectorMK2);

		return Item.getItemFromBlock(ObjHandler.collectorMK3);
	}

	/**
	 * 服务端尝试升级一次：先扣道具、再写 NBT。扣不到道具就什么都不改。
	 * 客户端发来的只是"我要升一级"这个意图，等级与上限都在这里裁决。
	 */
	public static boolean tryUpgrade(EntityPlayer player, ItemStack helmet)
	{
		if (player == null || helmet == null || GemArmorSetting.RF_UPGRADE.getLevel(helmet) >= ProjectEConfig.gemArmorRfMaxLevel)
			return false;

		final int level = GemArmorSetting.RF_UPGRADE.getLevel(helmet);
		final Item required = requiredCollector(level);

		if (required == null || !player.inventory.consumeInventoryItem(required))
			return false;

		GemArmorSetting.RF_UPGRADE.setLevel(helmet, level + 1);
		return true;
	}
}
