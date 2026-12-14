package moze_intel.projecte.events;

import java.util.HashMap;
import java.util.Map;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerChangedDimensionEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import moze_intel.projecte.gameObjs.items.armor.GemArmorBase;
import moze_intel.projecte.gameObjs.items.armor.GemFeet;
import moze_intel.projecte.gameObjs.items.armor.GemHelmet;
import moze_intel.projecte.integration.witchery.PeSpiritWorldBridge;
import moze_intel.projecte.utils.GemArmorSetting;
import moze_intel.projecte.utils.GemArmorStripGuard;
import moze_intel.projecte.utils.WarpPurger;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.event.entity.living.LivingEvent;

/**
 * 宝石套装在 Forge 总线上要接的那几条事件。
 *
 * <h2>跳跃分档</h2>
 * 原版起跳是把 {@code motionY} 写成 0.42，而玩家的护甲 tick 跑在 {@code EntityLivingBase.onLivingUpdate} 之前
 * （见 {@code InventoryPlayer.decrementAnimations}），所以想在"起跳那一瞬间"改竖直初速，唯一干净的位置就是原版
 * 自己抛出的 {@link LivingEvent.LivingJumpEvent}——它正好在 {@code motionY} 写完之后。别用跳跃药水实现：
 * 那会把效果塞进药水栏，还会被"自动清理状态"勾掉。
 */
public class GemArmorEvents
{
	/** 原版起跳竖直初速。 */
	private static final double VANILLA_JUMP_VELOCITY = 0.42D;
	/** 基础高跳的额外倍数：原版初速的 25%。默认开，所以穿上就比原版高一点。 */
	private static final double BASE_JUMP_BONUS = 0.25D;
	/** 行走减弱时加成只剩 1/5。 */
	private static final double WEAKEN_FACTOR = 0.2D;

	@SubscribeEvent
	public void onLivingJump(LivingEvent.LivingJumpEvent event)
	{
		if (!(event.entityLiving instanceof EntityPlayer player))
			return;

		final ItemStack boots = player.getCurrentArmor(0);

		if (boots == null || !(boots.getItem() instanceof GemFeet))
			return;

		// 这里不能因为 JUMP_BOOST 是 1.0 就早退：基础高跳与档位是两个独立叠加项，
		// 早退会把"JUMP_BOOST 保持默认时的基础高跳"一起跳掉。
		if (GemArmorSetting.BASE_JUMP.isEnabled(boots))
		{
			double base = BASE_JUMP_BONUS;

			if (GemArmorSetting.WALK_WEAKEN_BOOTS.isEnabled(boots) && !player.isSprinting() && !player.isSneaking())
				base *= WEAKEN_FACTOR;

			player.motionY += VANILLA_JUMP_VELOCITY * base;
		}

		final double multiplier = GemArmorSetting.JUMP_BOOST.getValue(boots);

		// 倍率是竖直初速的倍率：默认 1.0 = 原版起跳，输入框里可以填到 5.0；<=1 都不加，与原来的早退等价
		if (multiplier > 1.0D)
			player.motionY += VANILLA_JUMP_VELOCITY * (multiplier - 1.0D);
	}

	/**
	 * 迷彩结算 + 扭曲清除 + 免死兜底，三件事都在服务端跑，但<b>触发条件不同</b>：
	 * 结算对每个在线玩家每 tick 都要做（摘掉头盔后就再没有别的代码会来收账），
	 * 扭曲清除只在戴着头盔且开关打开时才走 {@link WarpPurger}（节流在它自己里面）。
	 */
	@SubscribeEvent
	public void onPlayerTick(TickEvent.PlayerTickEvent event)
	{
		if (event.phase != TickEvent.Phase.END || !(event.player instanceof EntityPlayerMP player))
			return;

		// 必须在"有没有戴头盔"的判断之前：玩家摘掉头盔 / 换了头盔 / 死了被清空护甲槽之后，
		// 护甲 tick 不再执行，只有这里能把那条残留的隐身收回来。
		GemHelmet.settleCamouflage(player);

		// 免死兜底：即便有代码绕过 LivingDeathEvent 直接 setHealth(0)，也在这一 tick 拉回满血。
		// 位置必须在下面"没戴头盔就 return"之前，否则摘掉头盔后这条兜底就失效了。
		final ItemStack chest = player.getCurrentArmor(2);

		if (chest != null && chest.getItem() instanceof GemArmorBase
			&& GemArmorBase.hasFullSet(player)
			&& GemArmorSetting.DEATH_IMMUNITY.isEnabled(chest)
			&& player.getHealth() <= 0.0F)
		{
			player.setHealth(player.getMaxHealth());
		}

		// 护甲防剥离：必须在"没戴头盔就 return"之前——这条与头盔无关，
		// 而且被剥夺的可能正是头盔本身。
		GemArmorStripGuard.tick(player);

		final ItemStack helmet = player.getCurrentArmor(3);

		if (helmet == null || !(helmet.getItem() instanceof GemHelmet))
			return;

		if (GemArmorSetting.WARP_PURGE.isEnabled(helmet))
			WarpPurger.tick(player);
	}

	/**
	 * 玩家名 → 上一刻的整份背包 NBT。只在"穿齐套装且开关开"时更新，避免给所有人每 tick 写一次 NBT。
	 */
	private static final Map<String, NBTTagList> SPIRIT_SNAPSHOT = new HashMap<>();

	/**
	 * 穿梭灵界的入场备货：传送把背包整个换掉之前，先留一份原样。
	 *
	 * <p>为什么必须提前抓：{@link PlayerChangedDimensionEvent} 在
	 * {@code ServerConfigurationManager.transferPlayerToDimension} 的<b>最后一行</b>才派发
	 * （{@code ServerConfigurationManager:555}），而 Witchery 的
	 * {@code sendPlayerToSpiritWorld} 早在调 {@code changeDimension} 之前就把背包写进
	 * {@code OverworldInventory} 并 {@code clearInventory} 了（{@code WorldProviderDreamWorld:414-422}）。
	 * 也就是说事件到达时原样已经不在玩家身上，只能靠这里提前存的那一份还原。
	 *
	 * <p>条件链卡得很死：没戴宝石头盔 / 没穿齐四件 / 开关没开，一律不写——这条每 tick 都会跑，
	 * 给全服每个人每 tick 序列化一次背包是纯浪费（背包 36+4 格，还要 new 一堆 NBT）。
	 */
	@SubscribeEvent
	public void onPlayerTickStart(TickEvent.PlayerTickEvent event)
	{
		if (event.phase != TickEvent.Phase.START || !(event.player instanceof EntityPlayerMP player))
			return;

		final ItemStack helmet = player.getCurrentArmor(3);

		if (helmet == null || !(helmet.getItem() instanceof GemHelmet))
			return;

		if (!GemArmorBase.hasFullSet(player) || !GemArmorSetting.SPIRIT_SHUTTLE.isEnabled(helmet))
			return;

		SPIRIT_SNAPSHOT.put(player.getCommandSenderName(), player.inventory.writeToNBT(new NBTTagList()));
	}

	/**
	 * 进出灵界时把背包换回"我们抓的那一份"。
	 *
	 * <p><b>不变量：进出两次都是整份覆盖（{@code readFromNBT}），从不做"合并/追加"。</b>
	 * 所以主世界那批物品在结构上不可能变成两份；且每次消费完立刻删掉对方那个
	 * {@code SpiritInventory} tag，避免下次进灵界时被它的 {@code readFromNBT(SpiritInventory)} 再加一遍。
	 * <b>谁把这里改成 add/merge，谁就引入了复制物品漏洞。</b>
	 *
	 * <p>维度判断只看事件的 {@code toDim}/{@code fromDim}：事件派发时 {@code player.dimension}
	 * 已经被改成目标维度了，拿它当"从哪来"会判错。
	 */
	@SubscribeEvent
	public void onPlayerChangedDimension(PlayerChangedDimensionEvent event)
	{
		if (!(event.player instanceof EntityPlayerMP player))
			return;

		// 只认灵界；Witchery 缺席时这里是 MIN_VALUE，整条能力静默关闭
		final int dream = PeSpiritWorldBridge.dreamDimensionId();

		if (dream == Integer.MIN_VALUE)
			return;

		final NBTTagList snapshot = SPIRIT_SNAPSHOT.get(player.getCommandSenderName());

		if (snapshot == null)
			return;

		if (event.toDim == dream)
		{
			// 入场：整份覆盖塞回去。**不改动 Witchery 的任何 tag** —— 它存的 OverworldInventory 原样留着，
			// 回程由它自己还原，我们不需要也不应该去碰。
			player.inventory.readFromNBT(snapshot);
			player.inventoryContainer.detectAndSendChanges();
		}
		else if (event.fromDim == dream)
		{
			// 回程：Witchery 刚把"灵界里的整份背包（含战利品）"存进 SpiritInventory，
			// 并用 OverworldInventory 覆盖了当前背包。我们把那份读回来整份覆盖，然后删掉 tag。
			final NBTTagList carried = PeSpiritWorldBridge.readSpiritInventory(player);

			if (carried != null)
			{
				player.inventory.readFromNBT(carried);
				PeSpiritWorldBridge.clearSpiritInventory(player);
				player.inventoryContainer.detectAndSendChanges();
			}
		}
	}
}
