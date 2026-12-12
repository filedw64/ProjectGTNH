package moze_intel.projecte.utils;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

import java.util.function.Predicate;

/**
 * 宝石胸甲"工程师模式"的物品侧状态入口。
 * 本类必须能在专用服务端加载：不得引用任何客户端类（EntityPlayerSP / Minecraft 等）。
 */
public final class EngineerMode
{
	public static final String NBT_KEY = "EngineerMode";

	// 下降锁由客户端事件处理器注入；专用服务端上保持 null，因此 isDescendLocked 恒为 false
	private static Predicate<EntityPlayer> descendLockedTest;

	private EngineerMode() {}

	public static boolean isEnabled(EntityPlayer player)
	{
		if (player == null)
			return false;

		return isEnabled(player.getCurrentArmor(2));
	}

	public static boolean isEnabled(ItemStack chestStack)
	{
		return GemArmorSetting.ENGINEER_MODE.isEnabled(chestStack);
	}

	public static boolean isDescendLocked(EntityPlayer player)
	{
		Predicate<EntityPlayer> test = descendLockedTest;
		return test != null && test.test(player);
	}

	public static boolean shouldBlockSneakDescent(EntityPlayer player)
	{
		// 服务端（含专用服务端）立即返回 false：这里每个飞行玩家每 tick 都会被调一次
		if (player == null || player.worldObj == null || !player.worldObj.isRemote)
			return false;

		// 与重力护腿的加速下坠不再需要在这里二选一：那条效果自己会调用 shouldBlockSneakDescent，
		// 悬停生效时它自动让位。这里只回答"潜行是否该被解释成悬停"。
		return player.capabilities.isFlying && player.isSneaking() && isEnabled(player) && !isDescendLocked(player);
	}

	/** 仅供客户端事件处理器在注册时注入下降锁判定。 */
	public static void setDescendLockedTest(Predicate<EntityPlayer> test)
	{
		descendLockedTest = test;
	}
}
