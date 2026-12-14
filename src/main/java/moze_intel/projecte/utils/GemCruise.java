package moze_intel.projecte.utils;

import moze_intel.projecte.gameObjs.ObjHandler;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

/** 宝石靴超限巡航的装备和飞行资格。 */
public final class GemCruise
{
	private GemCruise() {}

	public static boolean isActive(EntityPlayer player)
	{
		return canCruise(player) && player.capabilities.allowFlying && player.capabilities.isFlying;
	}

	/** 远端客户端玩家没有飞行权限同步，可用此判据筛选表现候选。 */
	public static boolean canCruise(EntityPlayer player)
	{
		if (player == null || !player.isEntityAlive() || player.isPlayerSleeping() || player.ridingEntity != null)
			return false;

		final ItemStack boots = player.getCurrentArmor(GemArmorSetting.OVERLIMIT_CRUISE.armorSlot);
		return boots != null && boots.getItem() == ObjHandler.gemFeet && GemArmorSetting.OVERLIMIT_CRUISE.isEnabled(boots);
	}
}
