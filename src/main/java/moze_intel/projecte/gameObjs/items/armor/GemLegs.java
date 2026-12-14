package moze_intel.projecte.gameObjs.items.armor;

import com.google.common.collect.Multimap;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.utils.EngineerMode;
import moze_intel.projecte.utils.ClientKeyHelper;
import moze_intel.projecte.utils.EnumArmorType;
import moze_intel.projecte.utils.GemArmorSetting;
import moze_intel.projecte.utils.PEKeybind;
import moze_intel.projecte.utils.WorldHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.IProjectile;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import java.util.List;
import java.util.Locale;

public class GemLegs extends GemArmorBase
{
	public GemLegs() {
		super(EnumArmorType.LEGS);
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltips, boolean unused) {
		//tooltips.add(StatCollector.translateToLocal("pe.gem.legs.lorename"));

		final boolean repel = GemArmorSetting.REPEL_ENABLED.isEnabled(stack);
		tooltips.add(StatCollector.translateToLocal("pe.gem.setting.repel_enabled") + ": "
			+ color(repel) + StatCollector.translateToLocal(repel ? "pe.gem.enabled" : "pe.gem.disabled"));

		if (repel)
		{
			tooltips.add(StatCollector.translateToLocal("pe.gem.setting.repel_radius") + ": "
				+ EnumChatFormatting.GREEN
				+ String.format(Locale.ROOT, "%.1f", GemArmorSetting.REPEL_RADIUS.getValue(stack))
				+ " " + StatCollector.translateToLocal("pe.gem.unit.blocks")
				+ EnumChatFormatting.RESET + " · "
				+ StatCollector.translateToLocal(GemArmorSetting.REPEL_ALL_MOBS.isEnabled(stack)
					? "pe.gem.setting.repel_all" : "pe.gem.setting.repel_hostile_only"));
		}

		tooltips.add(StatCollector.translateToLocal("pe.gem.setting.phase_lock") + ": "
			+ color(GemArmorSetting.PHASE_LOCK.isEnabled(stack))
			+ StatCollector.translateToLocal(GemArmorSetting.PHASE_LOCK.isEnabled(stack) ? "pe.gem.enabled" : "pe.gem.disabled"));
		tooltips.add(StatCollector.translateToLocal("pe.gem.setting.gravity_fall") + ": "
			+ color(GemArmorSetting.GRAVITY_FALL.isEnabled(stack))
			+ StatCollector.translateToLocal(GemArmorSetting.GRAVITY_FALL.isEnabled(stack) ? "pe.gem.enabled" : "pe.gem.disabled"));
		tooltips.add(String.format(StatCollector.translateToLocal("pe.gem.config.prompt"),
			ClientKeyHelper.getKeyName(PEKeybind.ARMOR_CONFIG)));
	}

	private static EnumChatFormatting color(boolean value) {
		return value ? EnumChatFormatting.GREEN : EnumChatFormatting.RED;
	}

	/** 加速下坠的系数：对齐上游 ProjectE 的 {@code motionY *= 2}。乘性而不是固定减量，速度才调得动。 */
	private static final double GRAVITY_FALL_FACTOR = 2.0D;

	@Override
	public void onArmorTick(World world, EntityPlayer player, ItemStack stack) {
		if (player.posY <= -12.0D) // 当玩家Y坐标小于等于 -12 时触发
		{
			player.posY = -12.0D; // 将玩家强行托在 y=-12 的高度
			if (player.motionY < 0.0D)
				player.motionY = 0.0D; // 消除向下的速度
			player.fallDistance = 0.0F; // 清空坠落距离
			player.onGround = true; // 让系统认为玩家踩在方块上
		}

		// 相位锁定（客户端那一半，先于所有门控执行，潜不潜行都生效）。
		// knockbackResistance 属性只挡得住走 attackEntityFrom 的击退；1.7.10 的爆炸是直接在
		// Explosion.doExplosionA 里给 entity.motionX/Z += 推力，客户端那边则是 S27 包直接写本地玩家的 motion，
		// 两条都不经过属性。所以这里再补一层：没给移动输入时把水平速度按回 0——S27 的推力在 tick 之前就写进
		// motion，这一步正好在移动积分之前把它抹掉；站在地上时连竖直推力一起抹（起跳在 armor tick 之后才发生，
		// 不受影响）。骑乘时不碰，免得和载具打架。
		if (GemArmorSetting.PHASE_LOCK.isEnabled(stack) && world.isRemote
			&& player.ridingEntity == null && player.moveForward == 0 && player.moveStrafing == 0)
		{
			player.motionX = 0.0D;
			player.motionZ = 0.0D;

			if (player.onGround)
				player.motionY = 0.0D;
		}

		// 落地箭清理：<b>不管驱散开没开</b>都生效。落地的箭是持久实体，堆在脚边既占实体列表、又会被
		// 每一次邻域查询反复扫到，是实打实的卡顿来源，所以进了范围直接原地蒸发（不掉落、不拾取）。
		// 只在服务端做：客户端删了没用，实体归服务器管。
		if (!world.isRemote && player.ticksExisted % ARROW_SWEEP_INTERVAL == 0)
			sweepSpentArrows(player, GemArmorSetting.REPEL_RADIUS.getValue(stack));

		// 常驻驱散：开了就每 tick 都推，和潜行没有任何关系（旧版是"潜行才推"）；关了就是常闭。
		// 默认只推敌对生物与飞行中的投掷物，牧场动物/村民/宠物不会被赶飞；
		// 想连它们一起推，把面板里的"对所有生物驱散"打开。
		if (GemArmorSetting.REPEL_ENABLED.isEnabled(stack))
		{
			final double radius = GemArmorSetting.REPEL_RADIUS.getValue(stack);
			final boolean allMobs = GemArmorSetting.REPEL_ALL_MOBS.isEnabled(stack);
			final AxisAlignedBB box = player.boundingBox.expand(radius, radius, radius);

			WorldHelper.repelEntitiesInAABB(world, box, player.posX, player.posY, player.posZ,
				entity -> shouldRepel(player, entity, allMobs));
		}

		// 重力护腿的加速下坠：对齐上游 ProjectE 的 GemLegs（`motionY *= 2`）。
		// 旧版两个毛病：一是条件里带了 `!capabilities.isFlying`，飞行时整个失效——而宝石靴子让人一直在飞，
		// 所以功能等于不存在；二是用固定 -0.4 覆盖速度，下降快慢就成了写死的常量、调不动。
		// 工程师模式的"潜行悬停"和本效果都由「潜行 + 飞行」触发，交给 shouldBlockSneakDescent 裁决：
		// 悬停生效时这里自动让位，两个效果不会互相打架。
		if (GemArmorSetting.GRAVITY_FALL.isEnabled(stack) && world.isRemote
			&& player.isSneaking() && !player.onGround && player.motionY <= 0
			&& !EngineerMode.shouldBlockSneakDescent(player))
			player.motionY *= GRAVITY_FALL_FACTOR;
	}

	/**
	 * 谁能被推开。玩家本人与其它玩家永远不推；默认只推敌对生物（{@link IMob}），
	 * 打开"对所有生物"后才推所有活物；投掷物一律推，但落定的箭不推——它们会被
	 * {@link #sweepSpentArrows} 直接清掉。
	 */
	private static boolean shouldRepel(EntityPlayer wearer, Entity entity, boolean allMobs)
	{
		if (entity == wearer || entity instanceof EntityPlayer)
			return false;

		if (entity instanceof EntityArrow arrow)
			return !isSpent(arrow);

		if (entity instanceof IProjectile)
			return true;

		if (!(entity instanceof EntityLiving))
			return false;

		return allMobs || entity instanceof IMob;
	}

	/** 落地箭清理的扫描间隔（tick）：箭是持久实体，4Hz 足够，逐 tick 扫纯属浪费。 */
	private static final int ARROW_SWEEP_INTERVAL = 5;

	/**
	 * 把范围内已经落定的箭清掉（原地消失，不掉落）。
	 *
	 * <p>不管驱散开关，戴着护腿就一直生效：箭的数量没有上限，一地的箭会让邻域实体查询变贵，
	 * 这是这类护甲最容易被忽略的卡顿源。</p>
	 */
	private static void sweepSpentArrows(EntityPlayer player, double radius)
	{
		final List<EntityArrow> arrows = player.worldObj.getEntitiesWithinAABB(EntityArrow.class,
			player.boundingBox.expand(radius, radius, radius));

		for (EntityArrow arrow : arrows)
		{
			if (arrow != null && !arrow.isDead && isSpent(arrow))
				arrow.setDead();
		}
	}

	/**
	 * 箭是不是已经"落定"。
	 *
	 * <p>{@code EntityArrow#inGround} 是私有字段，改用它落定后的表现：三轴速度全归零——地上、墙里、天花板上
	 * 钉住的箭原版都会把 motion 清零，飞行中的箭不可能三轴同时为零。{@code onGround} 直接采信，覆盖刚落地
	 * 还留着一点余速的那一 tick。</p>
	 */
	private static boolean isSpent(EntityArrow arrow)
	{
		if (arrow.onGround)
			return true;

		final double epsilon = 1.0E-4D;
		return Math.abs(arrow.motionX) < epsilon && Math.abs(arrow.motionY) < epsilon && Math.abs(arrow.motionZ) < epsilon;
	}

	/**
	 * 相位锁定：开着的护腿挂满格击退抗性，被怪/箭推不动。
	 *
	 * <p>用 {@code knockbackResistance} 属性而不是每 tick 抹 motion：1.7.10 的击退在
	 * {@code EntityLivingBase} 里就是乘 {@code (1 - 抗性)} 算的，抗性 1.0 直接免掉，比事后抵消稳，
	 * 也不会把玩家正常的位移一起吃掉。这个属性不会牵动 FOV（那条只和 movementSpeed 有关）。
	 * 修饰符由装备扫描挂上，NBT 一变（面板里开关）就会重新挂。</p>
	 */
	@Override
	public Multimap<String, AttributeModifier> getAttributeModifiers(ItemStack stack)
	{
		Multimap<String, AttributeModifier> multimap = super.getAttributeModifiers(stack);

		if (GemArmorSetting.PHASE_LOCK.isEnabled(stack))
			multimap.put(SharedMonsterAttributes.knockbackResistance.getAttributeUnlocalizedName(),
				new AttributeModifier(field_111210_e, "Armor modifier", 1.0D, 0));

		return multimap;
	}
}
