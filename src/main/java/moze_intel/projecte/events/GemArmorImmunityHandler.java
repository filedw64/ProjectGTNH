package moze_intel.projecte.events;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import moze_intel.projecte.gameObjs.items.armor.GemArmorBase;
import moze_intel.projecte.utils.GemArmorSetting;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.DamageSource;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;

/**
 * 宝石套装"伤害免疫"的统一入口：取消 {@link LivingAttackEvent} 等于让整次 {@code attackEntityFrom} 直接不成立。
 * 跨模组识别只用 damageType 与类名字符串，所以对应模组缺席时这些分支永不命中，本类也不持有任何它的类。
 *
 * <p>{@code attackEntityFrom} 的第一句就是 {@code ForgeHooks.onLivingAttack}，所以这里 cancel 之后不掉血、
 * 不触发无敌帧、也不进 {@code damageEntity}；{@code EntityPlayer} 同样是这个首句。</p>
 */
public class GemArmorImmunityHandler
{
	/** Galacticraft 的失温/过热伤害源 {@code DamageSourceGC}：只比对类名字符串，不持有该类。 */
	private static final String GC_PACKAGE = "micdoodle8";
	private static final String GC_DAMAGE_CLASS = "DamageSourceGC";

	@SubscribeEvent
	public void onLivingAttack(LivingAttackEvent event)
	{
		if (!(event.entityLiving instanceof EntityPlayer player))
			return;

		// 一票全免疫：必须排在所有分支之前，且这一支不许看 event.source 的任何内容
		// （不看 damageType、不看类名、不看 amount）——"连未命名的伤害也一起挡"只有这种写法成立，
		// 一旦这里对 source 做判断，就必然有某个伤害源从这个分支漏出去。
		if (fullSetImmune(player))
		{
			event.setCanceled(true);
			return;
		}

		final DamageSource source = event.source;
		final boolean immune =
			immune(player, 2, GemArmorSetting.CHAOS_RESIST,
				"Chaos".equalsIgnoreCase(source.damageType) || isChaosDamage(source))
			|| immune(player, 2, GemArmorSetting.THERMAL, typeIs(source, "thermal") && isGalacticraftDamage(source))
			|| immune(player, 0, GemArmorSetting.INSULATION, typeIs(source, "electricity"))
			|| immune(player, 2, GemArmorSetting.BEE_GUARD, source.damageType != null && source.damageType.startsWith("bee."))
			|| immune(player, 3, GemArmorSetting.MAGIC_IMMUNITY, source.isMagicDamage() || typeIs(source, "magic") || typeIs(source, "indirectMagic"));

		if (immune)
			event.setCanceled(true);
	}

	/** 第二层：万一有代码绕过 LivingAttackEvent 直接进 damageEntity，这里把伤害归零。 */
	@SubscribeEvent
	public void onLivingHurt(LivingHurtEvent event)
	{
		if (!(event.entityLiving instanceof EntityPlayer player))
			return;

		if (fullSetImmune(player))
			event.setCanceled(true);
	}

	/**
	 * 免死：cancel 在 onDeath 第一行生效，死亡本身不发生。
	 * 但此时 damageEntity 已经把血扣到 <=0，必须自己补回满血，否则实体停在"活着但血 <=0"的状态，
	 * 下一次伤害会立刻再触发一次 onDeath。
	 */
	@SubscribeEvent
	public void onLivingDeath(LivingDeathEvent event)
	{
		if (!(event.entityLiving instanceof EntityPlayer player))
			return;

		if (!deathImmune(player))
			return;

		event.setCanceled(true);
		player.setHealth(player.getMaxHealth());
	}

	/** 四件齐全 + 胸甲上的开关：任何伤害源一律免掉，不做任何 source 判断。 */
	private static boolean fullSetImmune(EntityPlayer player)
	{
		if (!GemArmorBase.hasFullSet(player))
			return false;

		final ItemStack chest = player.getCurrentArmor(2);
		return chest != null && GemArmorSetting.FULL_IMMUNITY.isEnabled(chest);
	}

	/** 同上，但读的是"免死"开关。 */
	private static boolean deathImmune(EntityPlayer player)
	{
		if (!GemArmorBase.hasFullSet(player))
			return false;

		final ItemStack chest = player.getCurrentArmor(2);
		return chest != null && GemArmorSetting.DEATH_IMMUNITY.isEnabled(chest);
	}

	/** 该槽位上确实是宝石护甲、对应开关开着，且判据命中。 */
	private static boolean immune(EntityPlayer player, int armorSlot, GemArmorSetting setting, boolean matched)
	{
		if (!matched)
			return false;

		final ItemStack armor = player.getCurrentArmor(armorSlot);
		return armor != null && armor.getItem() instanceof GemArmorBase && setting.isEnabled(armor);
	}

	private static boolean typeIs(DamageSource source, String type)
	{
		return type.equals(source.damageType);
	}

	private static boolean isGalacticraftDamage(DamageSource source)
	{
		final String name = source.getClass().getName();
		return name.startsWith(GC_PACKAGE) && name.endsWith(GC_DAMAGE_CLASS);
	}

	/** 兜底：damageType 字面量对不上时按类的全名认一次（Draconic Evolution 的 {@code DamageSourceChaos}）。 */
	private static boolean isChaosDamage(DamageSource source)
	{
		return source.getClass().getName().endsWith("DamageSourceChaos");
	}
}
