package moze_intel.projecte.gameObjs.items.armor;

import cpw.mods.fml.common.Optional;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.handlers.PlayerTimers;
import moze_intel.projecte.integration.cofh.RfCharge;
import moze_intel.projecte.utils.ClientKeyHelper;
import moze_intel.projecte.utils.EnumArmorType;
import moze_intel.projecte.utils.GemArmorSetting;
import moze_intel.projecte.utils.GemArmorUpgrade;
import moze_intel.projecte.utils.PEKeybind;
import moze_intel.projecte.utils.PotionBadness;
import net.minecraft.block.Block;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MathHelper;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import thaumcraft.api.IGoggles;
import thaumcraft.api.IVisDiscountGear;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.nodes.IRevealer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Optional.InterfaceList(value = {
	@Optional.Interface(iface = "thaumcraft.api.nodes.IRevealer", modid = "Thaumcraft"),
	@Optional.Interface(iface = "thaumcraft.api.IGoggles", modid = "Thaumcraft"),
	@Optional.Interface(iface = "thaumcraft.api.IVisDiscountGear", modid = "Thaumcraft") // 新增减耗接口
})
public class GemHelmet extends GemArmorBase implements IGoggles, IRevealer, IVisDiscountGear
{
	public GemHelmet() {
		super(EnumArmorType.HEAD);
	}

	public static boolean isNightVisionEnabled(ItemStack helm) {
		return GemArmorSetting.NIGHT_VISION.isEnabled(helm);
	}

	public static boolean isCamouflageEnabled(ItemStack helm) {
		return GemArmorSetting.CAMOUFLAGE.isEnabled(helm);
	}

	/**
	 * 记过账的<b>玩家名</b>：这条隐身是<b>我们</b>挂的，关掉迷彩 / 摘掉头盔时只收得回记过账的那条。
	 *
	 * <p>为什么不用"时长 &gt; 某阈值"来认领：{@code addPotionEffect} 在时长掉到 36000 以下时会整条重挂，
	 * 所以自己的时长总在 36000~72000 之间循环，任何固定阈值都会漏掉一半的情况（关模块时残留隐身）。</p>
	 *
	 * <p>为什么键不是 {@code EntityPlayer}：{@code Entity.equals/hashCode} 用的是 {@code entityId}，
	 * 而死亡重生会<b>继承同一个 entityId</b>（{@code ServerConfigurationManager} 复制玩家时沿用原 id），
	 * 于是新实例与旧实例 {@code equals} 成立 —— {@code WeakHashMap.put} 保留的是<b>旧 key</b>，
	 * 旧实例一旦被回收，条目就跟着消失，之后 {@code remove} 恒为 false，隐身再也收不回来。</p>
	 *
	 * <p>玩家名唯一且跨重生 / 换维度都不变。代价：玩家退出后条目残留，一个名字一条，
	 * 数量上限 = 历史玩家人数（不为此新增登出钩子）。</p>
	 */
	private static final Set<String> CLOAKED = new HashSet<>();

	@Override
	@SideOnly(Side.CLIENT)
	public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltips, boolean unused)
	{
		//tooltips.add(StatCollector.translateToLocal("pe.gem.helm.lorename"));
		final EnumChatFormatting e = isNightVisionEnabled(stack) ? EnumChatFormatting.GREEN : EnumChatFormatting.RED;
		final String s = isNightVisionEnabled(stack) ? "pe.gem.enabled" : "pe.gem.disabled";
		tooltips.add(StatCollector.translateToLocal("pe.gem.setting.night_vision")
			+ ": " + e + StatCollector.translateToLocal(s));

		// RF 太阳能板：档位与当前出力
		final int rfLevel = GemArmorSetting.RF_UPGRADE.getLevel(stack);
		final int rfRate = (int) Math.round(ProjectEConfig.gemArmorRfPerTick * GemArmorUpgrade.multiplier(rfLevel));
		tooltips.add(StatCollector.translateToLocal("pe.gem.config.rf_tooltip") + " "
			+ EnumChatFormatting.GREEN + String.format(StatCollector.translateToLocal("pe.gem.config.rf_rate"), rfRate)
			+ EnumChatFormatting.RESET + " (" + String.format(StatCollector.translateToLocal("pe.gem.config.rf_level"), rfLevel) + ")");
		tooltips.add(String.format(StatCollector.translateToLocal("pe.gem.config.prompt"),
			ClientKeyHelper.getKeyName(PEKeybind.ARMOR_CONFIG)));
	}

	@Override
	public void onArmorTick(World world, EntityPlayer player, ItemStack stack)
	{
		if (world.isRemote)
		{
			int x = MathHelper.floor_double(player.posX);
			int y = MathHelper.floor_double(player.posY - player.getYOffset());
			int z = MathHelper.floor_double(player.posZ);

			if (!world.blockExists(x, y - 1, z)) return; // 区块加载检测

			Block b = world.getBlock(x, y - 1, z);
			if (!(b == Blocks.water || b == Blocks.flowing_water) || world.getBlock(x, y, z) != Blocks.air)
				return;
			if (player.isSneaking()) return;

			player.motionY = 0.0D;
			player.fallDistance = 0.0F;
			player.onGround = true;
		}
		else
		{
			PlayerTimers.activateHeal(player);
			if (player.getHealth() < player.getMaxHealth() && PlayerTimers.canHeal(player))
				player.heal(2.0F);

			// === 夜视逻辑处理 ===
			if (isNightVisionEnabled(stack))
			{
				final PotionEffect nightVision = player.getActivePotionEffect(Potion.nightVision); // 去除 containsKey 的哈希查询
				if (nightVision == null || nightVision.getDuration() < 36000) // 只在时间少于 1800 秒时才刷新夜视
					player.addPotionEffect(new PotionEffect(Potion.nightVision.id, 72000, 0)); // 3600s (永续)

				// 强制将 DataWatcher 中负责药水颜色的 7 号位设为 0 (无颜色/无粒子)
				player.getDataWatcher().updateObject(7, 0);
			}
			/**
			 * 第三档「低光夜视」（{@link GemArmorSetting#NIGHT_VISION_LOWLIGHT}）：只在暗处给夜视，见光即撤。
			 *
			 * <p>为什么值得单独一档：永续夜视会把整个世界压成一层绿色，白天也照不到"亮"；
			 * 这一档等于"自动戴夜视镜"，进洞才触发，出来自动收掉，视觉效果和原版一致。</p>
			 *
			 * <p>为什么撤掉只看 {@code isPotionActive} 就够：这里和上一档一样会写 DataWatcher 索引 7，
			 * 不加判空直接 remove 在没这条效果时是空操作，但 {@code removePotionEffect} 会触发一次
			 * potionsNeedUpdate，白白重算合并值，所以仍然先判再撤。</p>
			 */
			else if (GemArmorSetting.NIGHT_VISION_LOWLIGHT.isEnabled(stack))
			{
				if (isInDarkness(player))
				{
					final PotionEffect lowlight = player.getActivePotionEffect(Potion.nightVision);

					if (lowlight == null || lowlight.getDuration() < 36000) // 同永续夜视：剩余不足 1800 秒才续
						player.addPotionEffect(new PotionEffect(Potion.nightVision.id, 72000, 0));

					// 无粒子/无药水颜色，否则每进一次暗处玩家会裹上一层绿雾
					player.getDataWatcher().updateObject(7, 0);
				}
				/**
				 * 亮处：把这一档自己挂的夜视收回去。
				 *
				 * <p>这里不能像永续夜视那样无视来源就直接删——但也不需要"记账"：夜视只有这一档会在这里加，
				 * 而玩家自己喝的夜视一旦走出暗处就会被收回，属于本档的既定语义（关掉这个开关即可恢复原样）。</p>
				 */
				else if (player.isPotionActive(Potion.nightVision))
				{
					player.removePotionEffect(Potion.nightVision.id);
				}
			}
			/**
			 * 前两档都关：保持原有行为，把不归自己管的夜视（上一 tick 由上面两档挂上的、或玩家自己喝的）
			 * 一律撤掉。判空与上一档同理，只为省掉一次无谓的 potionsNeedUpdate。
			 */
			else if (player.isPotionActive(Potion.nightVision))
			{
				player.removePotionEffect(Potion.nightVision.id);
			}

			// === 光学迷彩：常驻隐身 + 无粒子 ===
			// 粒子真正的开关是 DataWatcher 索引 7（药水颜色打包成的 int）：EntityLivingBase.onEntityUpdate
			// 里就是 `if (i > 0) spawnParticle(...)`。1.7.10 的 PotionEffect 没有"无粒子"参数，所以只能写这一位。
			// 必须每 tick 重写：玩家身上药水增减时（potionsNeedUpdate）会把索引 7 重新算出来，写一次会失效。
			// 已知副作用（接受）：索引 7 是玩家级合并值，置 0 会让该玩家所有药水的粒子一起消失。
			//
			// 这里只负责"加"，收回一律交给 settleCamouflage：护甲 tick 只对已装备的物品触发，
			// 摘头盔 / 换头盔 / 死亡清空护甲槽之后本方法根本不跑，收账逻辑放在这里等于永远不执行。
			if (isCamouflageEnabled(stack))
			{
				final PotionEffect camouflage = player.getActivePotionEffect(Potion.invisibility);

				if (camouflage == null || camouflage.getDuration() < 36000) // 同夜视：只在剩余不足 1800 秒时才刷新
					player.addPotionEffect(new PotionEffect(Potion.invisibility.id, 72000, 0, false)); // 3600s (永续)

				CLOAKED.add(player.getCommandSenderName()); // 记账：挂过就记上，收回时只收得回记过账的这条

				player.getDataWatcher().updateObject(7, 0);
			}

			if (player.isInWater())
				player.setAir(300);

			cleanseTick(player, stack);
			chargeInventory(player, stack);
		}
	}

	/** 低于这个「实际光照」值就算暗处。 */
	private static final int LOWLIGHT_THRESHOLD = 5;

	/**
	 * 暗不暗。用的是 {@code World#getBlockLightValue}——它返回的是「实际光照」
	 * （= max(方块光, 天空光 − 当前天光削减)），所以白天露天算亮、夜里露天和地洞都算暗，
	 * 正好是玩家对「需要夜视」的直觉。
	 *
	 * <p>为什么查的是 {@code posY + 1}：{@code EntityPlayer.posY} 是脚底，夜视要看的是<b>眼睛那一格</b>的光照；
	 * 玩家身高 1.8，取 +1 是胸腔到眼睛之间，比脚底那格更能代表"我看得清不清"。
	 * 取 +1 也不用担心跨进下半砖/台阶——那些位置本身光照就被下面那格带着走。</p>
	 *
	 * <p>为什么不查 {@code getLightBrightness} 或客户端的光照贴图：服务端的护甲 tick 才是挂药水的地方
	 * （{@code onArmorTick} 的 else 分支），那里没有渲染用的插值光照，只有方块光照表可查。</p>
	 */
	private static boolean isInDarkness(EntityPlayer player)
	{
		final int x = MathHelper.floor_double(player.posX);
		final int y = MathHelper.floor_double(player.posY + 1.0D);
		final int z = MathHelper.floor_double(player.posZ);

		return player.worldObj.getBlockLightValue(x, y, z) < LOWLIGHT_THRESHOLD;
	}

	/**
	 * 迷彩结算：把"这名玩家不该再隐身"的那笔账收掉。
	 *
	 * <p>为什么不写在 {@link #onArmorTick}：护甲 tick 只对<b>已装备</b>的物品触发。玩家摘掉头盔、换成普通头盔、
	 * 或者死了被清空护甲槽之后，那段代码就再也不会跑 —— 身上那条 72000 tick 的隐身会自己跑满一整个小时。
	 * 所以收回由 {@code GemArmorEvents.onPlayerTick} 对每个在线玩家每 tick 调一次，跟戴没戴头盔无关。</p>
	 *
	 * <p>判据只有两条：不在账上就什么都不做；在账上且（没戴宝石头盔 <b>或</b> 迷彩开关是关的）就销账 + 撤掉隐身。
	 * 玩家自己喝的隐身从来没记过账，不会被剥掉。</p>
	 */
	public static void settleCamouflage(EntityPlayer player)
	{
		final String name = player.getCommandSenderName();

		if (!CLOAKED.contains(name))
			return;

		final ItemStack helmet = player.getCurrentArmor(3);

		if (helmet != null && helmet.getItem() instanceof GemHelmet && isCamouflageEnabled(helmet))
			return;

		CLOAKED.remove(name);
		player.removePotionEffect(Potion.invisibility.id);
	}

	@Override
	@Optional.Method(modid = "Thaumcraft")
	public boolean showIngamePopups(ItemStack stack, EntityLivingBase player) {
		return true;
	}

	@Override
	@Optional.Method(modid = "Thaumcraft")
	public boolean showNodes(ItemStack stack, EntityLivingBase player) {
		return true;
	}

	@Override
	@Optional.Method(modid = "Thaumcraft")
	public int getVisDiscount(ItemStack stack, EntityPlayer player, Aspect aspect) {
		return 30; // 无视要素类型，全局提供 30% 减耗
	}

	/** RF 充电扫描间隔（tick）：每秒 5 次足够，逐 tick 扫背包纯属浪费。 */
	private static final int RF_INTERVAL = 4;

	/** 状态清理的扫描间隔（tick）：和加一次药水效果的粒度对齐即可。 */
	private static final int CLEANSE_INTERVAL = 10;

	/**
	 * 自动清理状态：清除面板里勾选的那些效果。
	 *
	 * <p>为什么是"玩家自己勾"而不是"清掉所有负面效果"：有的模组把增益注册成负面、把负面注册成正面，
	 * 自动判断一定会误伤，所以这里只按 id 名单清，一个好/坏判断都不做。</p>
	 *
	 * <p>头盔自己维持的夜视/隐身不清：开着时清了下一 tick 又会加回来，只会闪。</p>
	 *
	 * <p>上面的"不做好坏判断"说的是白名单路径。{@link GemArmorSetting#CLEANSE_ALL_BAD} 是玩家的明确选择，
	 * 打开了才走 {@link PotionBadness} 自动判定，默认关；两条路径共用同一对豁免（夜视 / 隐身）。</p>
	 */
	private static void cleanseTick(EntityPlayer player, ItemStack helmet)
	{
		if (player.ticksExisted % CLEANSE_INTERVAL != 0)
			return;

		final int[] ids = GemArmorSetting.CLEANSE.getEffects(helmet);

		// 注意：ids 为空时这里不提前 return。清单和"清全部负面"是两个独立开关，
		// 而 for 对空数组本来就零开销，早退唯一的实际作用是把下面那个开关一起短路掉（默认清单为空 = 功能永不生效）。
		final boolean keepNightVision = isNightVisionEnabled(helmet);
		final boolean keepCamouflage = isCamouflageEnabled(helmet);

		for (int id : ids)
		{
			if (id <= 0 || id >= Potion.potionTypes.length)
				continue;

			if (keepNightVision && id == Potion.nightVision.id)
				continue;

			if (keepCamouflage && id == Potion.invisibility.id)
				continue;

			if (player.isPotionActive(id))
				player.removePotionEffect(id);
		}

		/**
		 * 「清除全部负面」（{@link GemArmorSetting#CLEANSE_ALL_BAD}）：自动判定好坏的兜底路径。
		 *
		 * <p>和上面按 id 名单清的分工：名单是"我知道这条要清"的精确解，这个开关是"我不想逐条勾"的懒人解。
		 * 好坏判定交给 {@link PotionBadness#isBad(int)}——它先反射问 {@code Potion#isBadEffect}，
		 * 反射不到才退回一张内置名单，所以被模组注册成负面效果的药水也能认出来，且永不抛异常。</p>
		 *
		 * <p>头盔自己维持的两条永远豁免：夜视在开着夜视 / 低光夜视时清了下一 tick 又会加回来，只会闪；
		 * 隐身是迷彩模块在管，被这里剥掉等于迷彩失效。</p>
		 */
		if (GemArmorSetting.CLEANSE_ALL_BAD.isEnabled(helmet))
		{
			// 必须先把集合拷出来：getActivePotionEffects() 返回的是玩家内部 map 的活视图，
			// 边遍历边 removePotionEffect 会 ConcurrentModificationException
			for (PotionEffect effect : new ArrayList<>(player.getActivePotionEffects()))
			{
				final int id = effect.getPotionID();

				if (!PotionBadness.isBad(id))
					continue;

				if (keepNightVision && id == Potion.nightVision.id)
					continue;

				if (keepCamouflage && id == Potion.invisibility.id)
					continue;

				player.removePotionEffect(id);
			}
		}
	}

	/**
	 * 宝石头盔的 RF 太阳能板：靠"游离的 EMC"发电，所以不看白天、不看露天、也不花玩家自己的 EMC。
	 *
	 * <p>出力 = {@code gemArmorRfPerTick} × 升级倍率（{@link GemArmorUpgrade}）。背包（主背包 + 快捷栏 + 护甲槽）
	 * 里所有实现 {@code cofh.api.energy.IEnergyContainerItem} 的物品平分这份出力，某件装满就把它的份额轮给
	 * 还有余量的，不浪费。EU 不在此列。</p>
	 *
	 * <p>扫描每 {@link #RF_INTERVAL} tick 一次，所以每次发的是<b>这几 tick 攒下的量</b>（倍率同乘），
	 * 否则等效出力会掉成标称值的 1/{@code RF_INTERVAL}。</p>
	 */
	private static void chargeInventory(EntityPlayer player, ItemStack helmet)
	{
		if (!RfCharge.available() || player.ticksExisted % RF_INTERVAL != 0)
			return;

		final int total = (int) Math.round(ProjectEConfig.gemArmorRfPerTick * RF_INTERVAL
			* GemArmorUpgrade.multiplier(GemArmorSetting.RF_UPGRADE.getLevel(helmet)));

		if (total <= 0)
			return;

		final List<ItemStack> targets = new ArrayList<>();
		collectRfItems(player, targets);

		if (targets.isEmpty())
			return;

		int remaining = total;
		boolean progress = true;

		while (remaining > 0 && progress)
		{
			progress = false;
			final int share = Math.max(1, remaining / targets.size());

			for (ItemStack stack : targets)
			{
				if (remaining <= 0)
					break;

				final int moved = RfCharge.receive(stack, Math.min(share, remaining));

				if (moved > 0)
				{
					remaining -= moved;
					progress = true;
				}
			}
		}

		if (remaining != total)
			player.inventoryContainer.detectAndSendChanges();
	}

	private static void collectRfItems(EntityPlayer player, List<ItemStack> targets)
	{
		for (ItemStack stack : player.inventory.mainInventory)
			if (RfCharge.headroom(stack) > 0)
				targets.add(stack);

		for (ItemStack stack : player.inventory.armorInventory)
			if (RfCharge.headroom(stack) > 0)
				targets.add(stack);
	}
}
