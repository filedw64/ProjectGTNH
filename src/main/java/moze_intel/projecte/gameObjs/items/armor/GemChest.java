package moze_intel.projecte.gameObjs.items.armor;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.gameObjs.items.IFireProtector;
import moze_intel.projecte.handlers.PlayerChecks;
import moze_intel.projecte.handlers.PlayerTimers;
import moze_intel.projecte.utils.ClientKeyHelper;
import moze_intel.projecte.utils.EngineerMode;
import moze_intel.projecte.utils.EnumArmorType;
import moze_intel.projecte.utils.GemArmorSetting;
import moze_intel.projecte.utils.PEKeybind;
import net.minecraft.block.Block;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityXPOrb;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MathHelper;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import java.util.List;

public class GemChest extends GemArmorBase implements IFireProtector
{
	public GemChest() {
		super(EnumArmorType.CHEST);
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltips, boolean unused) {
		//tooltips.add(StatCollector.translateToLocal("pe.gem.chest.lorename"));
		final boolean enabled = EngineerMode.isEnabled(stack);
		final EnumChatFormatting e = enabled ? EnumChatFormatting.GREEN : EnumChatFormatting.RED;
		final String s = enabled ? "pe.gem.enabled" : "pe.gem.disabled";
		tooltips.add(StatCollector.translateToLocal("pe.gem.setting.engineer_mode") + ": "
			+ e + StatCollector.translateToLocal(s));

		// 掉落物吸附：开关 + 半径
		final boolean magnet = GemArmorSetting.MAGNET_ENABLED.isEnabled(stack);
		tooltips.add(StatCollector.translateToLocal("pe.gem.setting.magnet_enabled") + ": "
			+ (magnet ? EnumChatFormatting.GREEN : EnumChatFormatting.RED)
			+ StatCollector.translateToLocal(magnet ? "pe.gem.enabled" : "pe.gem.disabled"));

		if (magnet)
			tooltips.add(StatCollector.translateToLocal("pe.gem.setting.magnet_radius") + ": "
				+ EnumChatFormatting.GREEN
				+ String.format(java.util.Locale.ROOT, "%.1f", GemArmorSetting.MAGNET_RADIUS.getValue(stack))
				+ " " + StatCollector.translateToLocal("pe.gem.unit.blocks"));
		// 磁吸连带收经验球，是吸附开着时才有的事，所以只在开着时提一句
		if (magnet)
			tooltips.add(EnumChatFormatting.GREEN + StatCollector.translateToLocal("pe.gem.setting.magnet_xp"));
		tooltips.add(String.format(StatCollector.translateToLocal("pe.gem.config.prompt"),
			ClientKeyHelper.getKeyName(PEKeybind.ARMOR_CONFIG)));
	}

	@Override
	public void onArmorTick(World world, EntityPlayer player, ItemStack chest)
	{
		if (world.isRemote)
		{
			final int x = MathHelper.floor_double(player.posX);
			final int y = MathHelper.floor_double(player.posY - player.getYOffset());
			final int z = MathHelper.floor_double(player.posZ);

			if (world.blockExists(x, y - 1, z))
			{
				Block b = world.getBlock(x, y - 1, z);
				if ((b == Blocks.lava || b == Blocks.flowing_lava) && world.getBlock(x, y, z) == Blocks.air)
				{
					if (!player.isSneaking())
					{
						player.motionY = 0.0d;
						player.fallDistance = 0.0f;
						player.onGround = true;
					}
				}
			}
		}
		else if (player instanceof EntityPlayerMP playerMP) {
			PlayerTimers.activateFeed(playerMP);
			// 玩家已经死了就不要再往 FoodStats 里喂数据：AppleCore 的 appleCore$getEntityPlayer 只为
			// EntityPlayer 构造器造出的那个实例认主（反射替换实例的归属补登记见 StoneFoodStats.claimForAppleCore），
			// 解析不到就抛 "Cannot find non-null EntityPlayer that should belong to FoodStats"，而这一段跑在
			// 玩家 tick 上，一抛就是服务端崩。血魔法献祭匕首把血打到 0 时踩过这里（实测崩溃报告：Ticking player）。
			if (player.getHealth() > 0.0f && !player.isDead
				&& PlayerChecks.isHungerBarNotFull(player) && PlayerTimers.canFeed(playerMP))
			{
				try
				{
					player.getFoodStats().addStats(2, 10);
				}
				catch (Throwable ignored)
				{
					// 一条护甲 tick 不该有能力崩掉整个服务端 tick：喂食只是舒适性功能，失败就这一 tick 不喂。
				}
			}

			collectDrops(playerMP, chest);
		}
	}

	/** 吸附扫描间隔（tick）：每 tick 扫一遍实体列表才是真的卡，5Hz 已经"按一下就到手"。 */
	private static final int MAGNET_INTERVAL = 4;

	/**
	 * 掉落物吸附：把半径内的掉落物<b>直接塞进背包</b>，塞不进去的（背包满）原样留在地上。
	 *
	 * <p>不走"给速度把物品拽过来"那套：那需要在多个 tick 里持续追踪、和方块碰撞较劲，既慢又容易把物品
	 * 顶进墙里。直接 {@code addItemStackToInventory} 一次到位：它会就地扣减传入的栈，全收下时栈量归零，
	 * 只收下一部分时剩下的继续留在地上。</p>
	 */
	private static void collectDrops(EntityPlayerMP player, ItemStack chest)
	{
		if (!GemArmorSetting.MAGNET_ENABLED.isEnabled(chest) || player.ticksExisted % MAGNET_INTERVAL != 0)
			return;

		final double radius = GemArmorSetting.MAGNET_RADIUS.getValue(chest);
		final List<EntityItem> drops = player.worldObj.getEntitiesWithinAABB(EntityItem.class,
			player.boundingBox.expand(radius, radius, radius));
		boolean picked = false;

		for (EntityItem drop : drops)
		{
			if (drop == null || drop.isDead || drop.delayBeforeCanPickup > 0)
				continue;

			final ItemStack stack = drop.getEntityItem();

			if (stack == null || stack.stackSize <= 0)
				continue;

			// 返回 false = 一点空间都没有，留在原地
			if (!player.inventory.addItemStackToInventory(stack))
				continue;

			picked = true;

			if (stack.stackSize <= 0)
				drop.setDead();
			else
				drop.setEntityItemStack(stack); // 只收下一部分，剩下的继续坐着
		}

		// 经验球跟着掉落物一起吸：同一半径、同一节流，一次 tick 内收干净
		if (collectXpOrbs(player, radius))
			picked = true;

		if (picked)
			player.inventoryContainer.detectAndSendChanges();
	}

	/**
	 * 把半径内的经验球收进玩家：与 {@link #collectDrops} 同一半径、同一 {@code MAGNET_INTERVAL} 节流。
	 *
	 * <p>不自己发经验同步包：{@code EntityPlayerMP.onUpdateEntity} 每 tick 比对
	 * {@code experienceTotal} 与 {@code lastExperience}，不等就发 {@code S1FPacketSetExperience}。
	 * 这里只负责把球"交给 vanilla"，同步与等级重算都走原路。</p>
	 *
	 * @return 真的收掉了至少一颗球
	 */
	private static boolean collectXpOrbs(EntityPlayerMP player, double radius)
	{
		final List<EntityXPOrb> orbs = player.worldObj.getEntitiesWithinAABB(EntityXPOrb.class,
			player.boundingBox.expand(radius, radius, radius));
		boolean picked = false;

		for (EntityXPOrb orb : orbs)
		{
			if (orb == null || orb.isDead)
				continue;

			// vanilla 的 onCollideWithPlayer 头一行就要求 player.xpCooldown == 0，而它自己收完一颗会把它设成 2
			// （2 tick 防连吸）。不手动清零的话这个循环一个 tick 只能吸走一颗球，一堆经验球要排队等好几十 tick，
			// 看起来就像"吸了一半停住了"。所以每颗之前把冷却归零；本 tick 结束时它会被最后一颗设回 2，原语义不破。
			player.xpCooldown = 0;
			// PlayerPickupXpEvent、delayBeforeCanPickup、音效、addExperience、setDead 全在 vanilla 方法里
			orb.onCollideWithPlayer(player);

			if (orb.isDead)
				picked = true;
		}

		return picked;
	}

	@Override
	public boolean canProtectAgainstFire(ItemStack stack, EntityPlayerMP player) {
		return player.getCurrentArmor(2) == stack;
	}
}
