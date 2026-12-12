package moze_intel.projecte.gameObjs.items.tools;

import moze_intel.projecte.utils.AchievementHandler;
import moze_intel.projecte.config.ProjectEConfig;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

public class RedBow extends PEBowBase {
	public RedBow() {
		super("rm_bow");
	}

	@Override
	public float getVelocityMultiplier() { return 3.5F; }

	@Override
	public int getDrawTime() { return 12; }

	@Override
	public boolean ignoresGravity() { return true; }

	@Override
	public int getEmcCost() { return 1024; }

	@Override
	public int getHomingTier() { return 0; }

	@Override
	public String getSpecialKey() { return "pe.rm_bow.special"; }

	@Override
	public int getAbilityTier() { return 2; }

	@Override
	public int getOverlayColor() { return 0x8E1620; } // 红物质 #8E1620

	// 红物质弓的定位是"一发穿多"：命中活物不停，沿原方向继续飞，每穿一次伤害递减
	@Override
	public int getPierceCount() { return ProjectEConfig.bowPierceCount; }

	@Override
	public float getPierceDamageScale() { return ProjectEConfig.bowPierceDamageScale; }

	@Override
	public void onCreated(ItemStack stack, World world, EntityPlayer player) {
		if (!world.isRemote) player.addStat(AchievementHandler.RM_BOW, 1);
	}
}
