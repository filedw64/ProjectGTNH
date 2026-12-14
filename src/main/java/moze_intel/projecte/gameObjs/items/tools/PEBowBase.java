package moze_intel.projecte.gameObjs.items.tools;

import cpw.mods.fml.common.network.NetworkRegistry.TargetPoint;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.gameObjs.entity.EntityPEArrow;
import moze_intel.projecte.network.PacketHandler;
import moze_intel.projecte.network.packets.ParticlePKT;
import moze_intel.projecte.playerData.Transmutation;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.EnumAction;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.DamageSource;
import net.minecraft.util.IIcon;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.StatCollector;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.ArrowLooseEvent;
import net.minecraftforge.event.entity.player.ArrowNockEvent;

import java.util.List;

/**
 * 三把 PE 弓的公共基类。
 *
 * <h2>两种射击方式</h2>
 * <ul>
 *   <li><b>弹道型</b>（暗物质弓 / 红物质弓）：走原版流程，松开右键时生成 {@link EntityPEArrow}。
 *       暗物质弓一次扇形齐射多支，红物质弓的箭可以穿透目标。</li>
 *   <li><b>命中扫描型</b>（星辰长弓）：{@link #isHitscan()} 为真时完全不生成箭矢实体——
 *       蓄力一满就沿视线做一次射线检测，直接对命中的第一个目标结算伤害，没有飞行过程。
 *       自动发射由 {@link #onUsingTick} 负责，松开右键也会补一发。</li>
 * </ul>
 *
 * <h2>伤害怎么来的</h2>
 * 弹道型沿用原版：箭的伤害 = {@code ceil(箭速 × damage 系数)}，其中系数由弓自带的力量梯度给出
 * （{@code 力量 n → 0.5n + 0.5}）。命中扫描型没有箭速，直接由子类声明一个基础伤害
 * （{@link #getHitscanDamage()}），再乘服务端配置的倍率。
 */
public abstract class PEBowBase extends ItemBow
{
	/** 命中扫描的最大距离（格）：方块遮挡另行计算，不会穿墙。 */
	private static final double HITSCAN_RANGE = 64.0D;
	/** 玩家站立眼高：1.7.10 里身高固定 1.8、眼高 1.62；不用 getEyeHeight()，避免环境差异把起点挪到脚底。 */
	private static final double PLAYER_EYE_HEIGHT = 1.62D;
	/** 构建标记：只出现在命中扫描的诊断行里，用来确认实机跑的就是这份源码。 */
	private static final String HITSCAN_BUILD = "pe-bow-r5-primitive";
	/** 命中扫描的碰撞余量，给边界一点宽容。 */
	private static final double HITSCAN_PADDING = 0.3D;
	/** 星轨点数：每点一个 ParticlePKT，6 个够看又不刷包。 */
	private static final int BEAM_STEPS = 6;
	/** 星轨发包半径（格）。 */
	private static final double BEAM_PACKET_RANGE = 48.0D;
	/** 蓄满之后的发射间隔（tick）：等于蓄力时间就是"蓄满即发"，按住即连射。 */
	private static final int FIRE_INTERVAL = 2;
	/** 空放反馈的间隔（tick）：一直按在墙上时每 10 tick 才喷一次星轨、响一声。 */
	private static final int EMPTY_FEEDBACK_PERIOD = 10;
	/** 空放时星轨画到多远的空气里，纯粹是"这一发确实出去了"的视觉反馈。 */
	private static final double EMPTY_BEAM_LENGTH = 24.0D;
	/** 视线检测：眼位这么近之内的方块命中不算遮挡（玩家贴着/陷在方块里时射线会在距离 0 处返回命中）。 */
	private static final double LOS_EYE_CLEARANCE = 0.5D;
	/** 视线检测：挡路的方块必须比目标再近这么多，才算真的挡住了这一箭。 */
	private static final double LOS_TARGET_MARGIN = 0.5D;

	private enum HitscanResult
	{
		NO_TARGET, FIRED, NO_EMC
	}

	@SideOnly(Side.CLIENT)
	private IIcon[] pullIcons;
	@SideOnly(Side.CLIENT)
	private IIcon overlayIcon;
	@SideOnly(Side.CLIENT)
	private IIcon[] overlayPullIcons;

	public PEBowBase(String unlocalizedName)
	{
		this.setUnlocalizedName("pe_" + unlocalizedName);
		this.setMaxDamage(0);
		this.setNoRepair();
	}

	// 属性定义方法由子类实现
	public abstract float getVelocityMultiplier();
	public abstract int getDrawTime();
	public abstract boolean ignoresGravity();
	public abstract int getEmcCost(); // 每次射击满蓄力的EMC消耗
	public abstract int getHomingTier(); // 0 = 不追踪
	public abstract String getSpecialKey(); // 特殊能力描述的翻译键
	public abstract int getAbilityTier(); // 自带效果梯度 n：暗物质 1、红物质 2、星辰 3
	public abstract int getOverlayColor(); // 罩层颜色 0xRRGGBB

	// 自带效果数值：抢夺 n、冲击 2n-1、力量 2n+1
	public int getPowerLevel() { return getAbilityTier() * 2 + 1; }
	public int getPunchLevel() { return getAbilityTier() * 2 - 1; }
	public int getLootingLevel() { return getAbilityTier(); }

	// ==================== 各把弓自己的机制（子类按需覆盖） ====================

	/** 是不是命中扫描型：不生成箭矢、蓄满自动发射。 */
	public boolean isHitscan() { return false; }
	/** 命中扫描的单发基础伤害；只有星辰长弓覆盖。 */
	public float getHitscanDamage() { return 0.0F; }
	/** 每次射击放几支箭；只有暗物质弓覆盖成扇形齐射。 */
	public int getMultishotCount() { return 1; }
	/** 相邻两支箭的夹角（度）。 */
	public float getMultishotSpreadDegrees() { return 0.0F; }
	/** 齐射时每支箭的伤害倍率。 */
	public float getMultishotDamageScale() { return 1.0F; }
	/** 可以穿透几个目标；只有红物质弓覆盖。 */
	public int getPierceCount() { return 0; }
	/** 每穿一次之后的伤害倍率。 */
	public float getPierceDamageScale() { return 1.0F; }

	// ==================== 射击 ====================

	@Override
	public void onPlayerStoppedUsing(ItemStack stack, World world, EntityPlayer player, int useTime)
	{
		// 命中扫描型松手也算一次射击：2 tick 的弓任何一次点击都已经蓄满，
		// 顺带覆盖"服务端没进入使用中状态"这种边角情况
		if (isHitscan())
		{
			if (!world.isRemote)
				tryHitscan(player, stack, true);

			return;
		}

		int charge = this.getMaxItemUseDuration(stack) - useTime;

		ArrowLooseEvent event = new ArrowLooseEvent(player, stack, charge);
		MinecraftForge.EVENT_BUS.post(event);
		if (event.isCanceled()) return;
		charge = event.charge;

		float f = (float) charge / (float) getDrawTime();
		f = (f * f + f * 2.0F) / 3.0F;
		if (f < 0.1F) return;
		if (f > 1.0F) f = 1.0F;

		// 按蓄力比例扣除使用者 EMC 网络中的余额，创造模式跳过
		if (world.isRemote) return;
		if (!chargeEmc(player, f)) return;

		world.playSoundAtEntity(player, "random.bow", 1.0F, 1.0F / (itemRand.nextFloat() * 0.4F + 1.2F) + f * 0.5F);

		final int count = Math.max(1, getMultishotCount());
		final float spread = getMultishotSpreadDegrees();
		final float damageScale = count > 1 ? getMultishotDamageScale() : 1.0F;

		for (int i = 0; i < count; i++)
		{
			// 扇形：以射手视线为中心，第 i 支往左/右偏，最左到最右正好张开 (count-1)*spread 度
			final float yawOffset = count <= 1 ? 0.0F : (i - (count - 1) / 2.0F) * spread;
			final EntityPEArrow arrow = createArrow(world, player, stack, f, yawOffset);

			if (damageScale != 1.0F)
				arrow.setDamage(arrow.getDamage() * damageScale);

			world.spawnEntityInWorld(arrow);
		}
	}

	/** 造一支箭并把它该带的参数全部挂好（齐射时循环调用，参数彼此独立）。 */
	private EntityPEArrow createArrow(World world, EntityPlayer player, ItemStack stack, float chargePower, float yawOffset)
	{
		EntityPEArrow arrow = new EntityPEArrow(world, player, chargePower * 2.0F * getVelocityMultiplier());
		arrow.setIgnoreGravity(ignoresGravity());
		arrow.setHomingTier(getHomingTier());
		arrow.setPierce(getPierceCount(), getPierceDamageScale());

		// 满蓄力
		if (chargePower >= 1.0F) arrow.setIsCritical(true);

		// 力量/冲击只由弓自带梯度决定，忽略弓上的对应附魔
		arrow.setDamage(arrow.getDamage() + (double) getPowerLevel() * 0.5D + 0.5D);
		arrow.setKnockbackStrength(getPunchLevel());
		arrow.setLootingLevel(getLootingLevel());

		if (EnchantmentHelper.getEnchantmentLevel(Enchantment.flame.effectId, stack) > 0)
			arrow.setFire(100);

		// 设置为无法拾取，因为不再消耗实体箭矢
		arrow.canBePickedUp = 0;

		if (yawOffset != 0.0F)
			aim(arrow, player, yawOffset);

		return arrow;
	}

	/** 把箭的初速方向按射手的视线再偏一个 yaw 角；速度大小沿用构造时给的值。 */
	private static void aim(EntityPEArrow arrow, EntityPlayer player, float yawOffsetDegrees)
	{
		final double yaw = Math.toRadians(player.rotationYaw + yawOffsetDegrees);
		final double pitch = Math.toRadians(player.rotationPitch);
		final double dirX = -Math.sin(yaw) * Math.cos(pitch);
		final double dirY = -Math.sin(pitch);
		final double dirZ = Math.cos(yaw) * Math.cos(pitch);
		final double speed = Math.sqrt(arrow.motionX * arrow.motionX + arrow.motionY * arrow.motionY + arrow.motionZ * arrow.motionZ);
		arrow.setThrowableHeading(dirX, dirY, dirZ, (float) speed, 0.0F);
	}

	// ==================== 命中扫描型 ====================

	/**
	 * 自动发射：拉弓满 {@link #getDrawTime()} tick 就立刻结算一次，不需要松手。
	 *
	 * <p><b>为什么挂 {@code onUsingTick} 而不是 {@code onUpdate}。</b>后者要自己读
	 * {@code player.getItemInUse()} / {@code getItemInUseCount()}，而这两个方法在 1.7.10 里带
	 * {@code @SideOnly(Side.CLIENT)}——服务端那条路不可靠（实机表现就是"按住右键毫无反应"）。
	 * {@code EntityPlayer.onUpdate} 在使用中每 tick 会调用
	 * {@code itemInUse.getItem().onUsingTick(itemInUse, this, itemInUseCount)}，双端都跑、参数直接给出剩余
	 * tick 数，所以这里只用 {@code player.isUsingItem()}（非 client-only）和这个回调就够，不再依赖任何
	 * 客户端专属访问器。</p>
	 *
	 * <p>发射节奏靠"已蓄力 tick 数对 {@code FIRE_INTERVAL} 取模"，不去清空再重设使用计时器，
	 * 避免双端状态抖动。空放只在每 10 tick 给一次视觉/听觉反馈，按在墙上时不会刷屏。</p>
	 */
	@Override
	public void onUsingTick(ItemStack stack, EntityPlayer player, int count)
	{
		if (!isHitscan() || player.worldObj.isRemote)
			return;

		final int elapsed = this.getMaxItemUseDuration(stack) - count;

		if (elapsed < getDrawTime())
			return;

		// 蓄满之后每 FIRE_INTERVAL tick 打一发，按住即连射
		if ((elapsed - getDrawTime()) % FIRE_INTERVAL != 0)
			return;

		// 空放反馈每 10 tick 一次；EMC 不足也不清 using 状态，否则服务端松手路径会被一起废掉
		tryHitscan(player, stack, elapsed % EMPTY_FEEDBACK_PERIOD == 0);
	}

	/**
	 * 视线用的方块射线：<b>忽略没有碰撞箱的方块</b>（高草、花、火把之类）。
	 *
	 * <p>这是这次"对准铁傀儡打不出伤害"的真正原因：{@code world.rayTraceBlocks(from, to)} 的两参重载等价于
	 * {@code func_147447_a(from, to, false, false, false)}，第二个 flag 是
	 * {@code ignoreBlockWithoutBoundingBox=false}，也就是<b>没有碰撞箱的方块照样算命中</b>。玩家一旦站在高草/花里，
	 * 射线在距离 0 处就返回那一格草方块，所有目标都被判成"中间有墙"。日志里 {@code block=0.00} 就是这个现象。</p>
	 *
	 * <p>所以这里走 5 参重载，把 {@code ignoreBlockWithoutBoundingBox} 打开：能挡视线的是真正有碰撞箱的方块。</p>
	 */
	private static MovingObjectPosition lineOfSight(World world, Vec3 from, Vec3 to)
	{
		return world.func_147447_a(from, to, false, true, false);
	}

	/**
	 * 纯判定：一次方块射线命中，算不算"视线被挡住"。
	 *
	 * <p><b>为什么不能"射线撞到方块就否决"。</b>实机日志里 41 次空放有 40 次是 {@code block=0.00}：
	 * 玩家眼位贴着（或陷在）方块里时，{@code World.func_147447_a} 在换格之前就返回了一个距离 0 的命中
	 * （见该方法的入口：先查起点所在的那一格）。于是<b>每一个</b>候选目标都被判成"中间有墙"，
	 * 明明 35 个候选、最近 6.65 格，也一箭都打不出去——玩家看到的就是"星辰长弓按了没反应"。</p>
	 *
	 * <p>所以改成按距离判：眼位自身附近的命中一律放过，只有确实比目标更近的方块才算遮挡。
	 * 抽成静态方法是为了能直接单元测试——它不碰世界、不碰实体查询。</p>
	 *
	 * @param blockHit    眼睛到目标中心这条射线的方块命中；{@code null} 表示一路没撞到方块
	 * @param eyeToBlock  眼睛到命中点的距离（{@code blockHit} 为 {@code null} 时不使用）
	 * @param eyeToTarget 眼睛到目标中心的距离
	 */
	public static boolean isShotPathClear(MovingObjectPosition blockHit, double eyeToBlock, double eyeToTarget)
	{
		if (blockHit == null)
			return true;

		// 眼位本身就贴在方块上（台阶、半砖、站在草里、节点方块）：这段距离挡不住任何东西
		if (eyeToBlock <= LOS_EYE_CLEARANCE)
			return true;

		// 墙在目标后面（或正好在目标身上）：这一箭还能打到它
		return eyeToBlock >= eyeToTarget - LOS_TARGET_MARGIN;
	}

	private HitscanResult tryHitscan(EntityPlayer player, ItemStack stack, boolean feedbackOnMiss)
	{
		final World world = player.worldObj;
		// 全程只拿 double：这个环境会回收复用 Vec3 实例，跨调用保存的引用会被后续 createVectorHelper 改写
		final double eyeX = player.posX;
		final double feetY = player.posY;
		final double eyeY = feetY + PLAYER_EYE_HEIGHT;
		final double eyeZ = player.posZ;
		final Vec3 lookVec = player.getLookVec();
		final double lookX = lookVec.xCoord;
		final double lookY = lookVec.yCoord;
		final double lookZ = lookVec.zCoord;

		// 方块遮挡只用来给"空放"的星轨找终点；命中判定不再依赖它，免得射线擦到地面就把目标误判成不存在
		final MovingObjectPosition blockHit = lineOfSight(world,
			Vec3.createVectorHelper(eyeX, eyeY, eyeZ),
			Vec3.createVectorHelper(eyeX + lookX * HITSCAN_RANGE, eyeY + lookY * HITSCAN_RANGE, eyeZ + lookZ * HITSCAN_RANGE));

		final EntityLivingBase target = findHitscanTarget(player, eyeX, eyeY, eyeZ, lookX, lookY, lookZ);

		if (target == null)
		{
			if (feedbackOnMiss)
			{
				final double blockDistance = blockHit == null ? Double.MAX_VALUE
					: distance(eyeX, eyeY, eyeZ, blockHit.hitVec.xCoord, blockHit.hitVec.yCoord, blockHit.hitVec.zCoord);

				// 空放也要有交代：沿射线喷一小段星光 + 一声轻响，玩家才不会以为弓没反应。
				// 眼位贴着方块时（日志里的 block=0.00）方块命中在 0 格处，别把星轨长度也算成 0，
				// 否则玩家看到的是"什么都没发生"——那正是旧版被当成"弓不能发射"的现象之一。
				final double reach = blockDistance <= LOS_EYE_CLEARANCE || blockHit == null
					? EMPTY_BEAM_LENGTH
					: Math.min(EMPTY_BEAM_LENGTH, blockDistance);

				drawBeam(world, eyeX, eyeY, eyeZ,
					eyeX + lookX * reach, eyeY + lookY * reach, eyeZ + lookZ * reach, BEAM_STEPS);
				// 1.0 是 playSoundEffect 的音量上限，原来 0.4 在实机上等于没有
				world.playSoundEffect(player.posX, player.posY, player.posZ, "random.bow", 1.0F, 0.5F);

				// 诊断：不带 [PE 前缀，PELogger 的诊断总闸吞不掉它；每 10 tick 一条，够定位又不刷屏
				final String blockDesc = blockHit == null
					? "none"
					: String.format(java.util.Locale.ROOT, "(%d,%d,%d)@(%.2f,%.2f,%.2f) d=%.2f",
						blockHit.blockX, blockHit.blockY, blockHit.blockZ,
						blockHit.hitVec.xCoord, blockHit.hitVec.yCoord, blockHit.hitVec.zCoord, blockDistance);

				PELogger.logInfo(String.format(java.util.Locale.ROOT,
					"ProjectE bow hitscan miss: build=%s eye=(%.2f,%.2f,%.2f) feetY=%.2f posY=%.2f eyeY=%.2f eyeH=%.2f"
						+ " look=(%.2f,%.2f,%.2f) candidates=%d blocked=%d nearest=%.2f bestCenter=(%.2f,%.2f,%.2f)"
						+ " block=%s nearestPerp=%.2f tol=%.2f",
					HITSCAN_BUILD, eyeX, eyeY, eyeZ, feetY, player.posY,
					eyeY, player.getEyeHeight(),
					lookX, lookY, lookZ,
					debugCandidates, debugBlocked, debugNearest,
					debugNearestCenterX, debugNearestCenterY, debugNearestCenterZ,
					blockDesc, debugNearestPerp, debugPerpTol));
			}

			return HitscanResult.NO_TARGET;
		}

		if (!chargeEmc(player, 1.0F, feedbackOnMiss))
		{
			if (feedbackOnMiss)
				world.playSoundAtEntity(player, "random.fizz", 1.0F, 0.8F);
			return HitscanResult.NO_EMC;
		}

		// 不放箭也要有"这一击是这支弓打的"凭证：掉落结算里的抢夺等级是从 EntityPEArrow 上读的
		final EntityPEArrow mark = new EntityPEArrow(world);
		mark.shootingEntity = player;
		mark.setLootingLevel(getLootingLevel());

		final float damage = (float) Math.ceil(getHitscanDamage() * ProjectEConfig.bowStarlightDamageScale);

		target.attackEntityFrom(DamageSource.causeArrowDamage(mark, player), damage);

		if (EnchantmentHelper.getEnchantmentLevel(Enchantment.flame.effectId, stack) > 0)
			target.setFire(100);

		// 命中每发只发 1 个粒子：2 tick 一发，连星轨一起发会到 60 包/秒
		sendParticle(world, "crit", target.posX, target.posY + (double) target.height * 0.5D, target.posZ);
		world.playSoundAtEntity(player, "random.bow", 1.0F, 1.0F / (itemRand.nextFloat() * 0.4F + 1.2F) + 0.5F);
		world.playSoundEffect(target.posX, target.posY, target.posZ, "random.bowhit", 1.0F, 1.2F);
		return HitscanResult.FIRED;
	}

	/**
	 * 找视线上最近的活体。
	 *
	 * <p><b>为什么不用 {@code AxisAlignedBB.calculateIntercept}。</b>那条路要先把射线截断到"方块命中点"，
	 * 再和每个实体的碰撞箱求交；只要射线擦到地面、或者截断距离算得偏小，近在眼前的目标就会被判成"不存在"。
	 * 这里改成两步，依赖的东西少得多：</p>
	 * <ol>
	 *   <li><b>候选</b>：直接取玩家周围 {@link #HITSCAN_RANGE} 立方体内的活体，不做任何射线截断；</li>
	 *   <li><b>瞄准判定</b>：目标中心与视线的夹角要落在"目标半宽 + 余量"对应的张角内
	 *       （距离越近容差越大，等价于射线从目标外一个圆柱里穿过），再用一次从眼睛到目标中心的方块射线
	 *       确认中间没有墙。</li>
	 * </ol>
	 */
	private EntityLivingBase findHitscanTarget(EntityPlayer player,
		double eyeX, double eyeY, double eyeZ, double lookX, double lookY, double lookZ)
	{
		final World world = player.worldObj;
		final AxisAlignedBB search = player.boundingBox.expand(HITSCAN_RANGE, HITSCAN_RANGE, HITSCAN_RANGE);
		EntityLivingBase best = null;
		double bestDistance = Double.MAX_VALUE;

		debugCandidates = 0;
		debugNearest = -1.0D;
		debugBlocked = 0;
		debugNearestPerp = -1.0D;
		debugPerpTol = 0.0D;
		debugNearestCenterX = 0.0D;
		debugNearestCenterY = 0.0D;
		debugNearestCenterZ = 0.0D;

		for (Entity entity : world.getEntitiesWithinAABB(EntityLivingBase.class, search))
		{
			final EntityLivingBase living = (EntityLivingBase) entity;

			if (living == player || !living.isEntityAlive() || !living.canBeCollidedWith())
				continue;

			// 玩家只有在服务端允许时才吃这一箭；自己骑着的/骑着自己的都不打
			if (entity instanceof EntityPlayer && !ProjectEConfig.bowTargetsPlayers)
				continue;

			if (entity == player.ridingEntity || entity.ridingEntity == player)
				continue;

			debugCandidates++;

			final double centerX = living.posX;
			final double centerY = living.posY + (double) living.height * 0.5D;
			final double centerZ = living.posZ;
			final double deltaX = centerX - eyeX;
			final double deltaY = centerY - eyeY;
			final double deltaZ = centerZ - eyeZ;
			final double distance = Math.sqrt(deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ);

			if (debugNearest < 0.0D || distance < debugNearest)
			{
				debugNearest = distance;
				debugNearestCenterX = centerX;
				debugNearestCenterY = centerY;
				debugNearestCenterZ = centerZ;
			}

			if (distance <= 0.0D || distance > HITSCAN_RANGE || distance >= bestDistance)
				continue;

			// 射线×盒子：生物是竖直 AABB，中心点球判定会把头和脚判在球外（铁傀儡各差 0.45 格）
			final AxisAlignedBB box = living.boundingBox.expand(HITSCAN_PADDING, HITSCAN_PADDING, HITSCAN_PADDING);

			if (!isRayHittingBox(eyeX, eyeY, eyeZ, lookX, lookY, lookZ, HITSCAN_RANGE, box))
			{
				// 记录最接近判中的那个：垂直偏差 + 它当时的容差，差多少一看便知
				final double along = deltaX * lookX + deltaY * lookY + deltaZ * lookZ;
				final double perpX = deltaX - along * lookX;
				final double perpY = deltaY - along * lookY;
				final double perpZ = deltaZ - along * lookZ;
				final double perp = Math.sqrt(perpX * perpX + perpY * perpY + perpZ * perpZ);

				if (debugNearestPerp < 0.0D || perp < debugNearestPerp)
				{
					debugNearestPerp = perp;
					debugPerpTol = (double) living.width * 0.5D + HITSCAN_PADDING;
				}

				continue;
			}

			// 视线遮挡：只有比目标更近的方块才算挡住（眼位距离 0 的那种命中一律放过，见 isShotPathClear）
			// 入参 Vec3 现造现用：绝不把一个 Vec3 引用留到下一次 createVectorHelper 之后
			final MovingObjectPosition blockHit = lineOfSight(world,
				Vec3.createVectorHelper(eyeX, eyeY, eyeZ),
				Vec3.createVectorHelper(centerX, centerY, centerZ));
			final double blockedAt = blockHit == null ? -1.0D
				: distance(eyeX, eyeY, eyeZ, blockHit.hitVec.xCoord, blockHit.hitVec.yCoord, blockHit.hitVec.zCoord);

			if (!isShotPathClear(blockHit, blockedAt, distance))
			{
				debugBlocked++;
				continue;
			}

			bestDistance = distance;
			best = living;
		}

		return best;
	}

	/**
	 * 纯几何判定：射线 {@code start + look * t, t ∈ [0, range]} 与盒子是否相交（逐轴 slab 收窄）。
	 *
	 * <p>生物是竖直的 AABB：用"中心点 + 半径"的球判定会把头和脚判在球外（铁傀儡头脚各差 0.45 格），
	 * 准心压在腿上或头上就会被判成没瞄上。这里直接和盒子求交，并允许起点落在盒内。</p>
	 *
	 * @param look 单位视线向量
	 */
	public static boolean isRayHittingBox(Vec3 start, Vec3 look, double range, AxisAlignedBB box)
	{
		return isRayHittingBox(start.xCoord, start.yCoord, start.zCoord,
			look.xCoord, look.yCoord, look.zCoord, range, box);
	}

	/**
	 * 原语版本。**不要跨调用持有 {@code Vec3} 引用**：GTNH 的性能 coremod 会回收复用 Vec3 实例，
	 * 下一次 {@code createVectorHelper} 之后旧引用的字段就被改写了——实机日志里 {@code eye.y} 每次都不一样、
	 * 以及 {@code block=...d=0.00} 永远精确等于起点，都是这个原因。
	 */
	public static boolean isRayHittingBox(double sx, double sy, double sz,
		double lx, double ly, double lz, double range, AxisAlignedBB box)
	{
		// 起点在盒内（贴脸、或站在目标身体里）
		if (sx >= box.minX && sx <= box.maxX
			&& sy >= box.minY && sy <= box.maxY
			&& sz >= box.minZ && sz <= box.maxZ)
			return true;

		double tEnter = 0.0D;
		double tExit = range;

		// 逐轴收窄 [tEnter, tExit]；某轴平行且在平板之外就没命中
		if (Math.abs(lx) < 1.0E-9D)
		{
			if (sx < box.minX || sx > box.maxX) return false;
		}
		else
		{
			final double inv = 1.0D / lx;
			double t1 = (box.minX - sx) * inv;
			double t2 = (box.maxX - sx) * inv;
			if (t1 > t2) { final double swap = t1; t1 = t2; t2 = swap; }
			tEnter = Math.max(tEnter, t1);
			tExit = Math.min(tExit, t2);
			if (tEnter > tExit) return false;
		}

		if (Math.abs(ly) < 1.0E-9D)
		{
			if (sy < box.minY || sy > box.maxY) return false;
		}
		else
		{
			final double inv = 1.0D / ly;
			double t1 = (box.minY - sy) * inv;
			double t2 = (box.maxY - sy) * inv;
			if (t1 > t2) { final double swap = t1; t1 = t2; t2 = swap; }
			tEnter = Math.max(tEnter, t1);
			tExit = Math.min(tExit, t2);
			if (tEnter > tExit) return false;
		}

		if (Math.abs(lz) < 1.0E-9D)
		{
			if (sz < box.minZ || sz > box.maxZ) return false;
		}
		else
		{
			final double inv = 1.0D / lz;
			double t1 = (box.minZ - sz) * inv;
			double t2 = (box.maxZ - sz) * inv;
			if (t1 > t2) { final double swap = t1; t1 = t2; t2 = swap; }
			tEnter = Math.max(tEnter, t1);
			tExit = Math.min(tExit, t2);
		}

		return tEnter <= tExit;
	}

	// 最近一次扫描的诊断快照：只为"空放日志"服务
	private int debugCandidates;
	private double debugNearest;
	/** 上面那次扫描里被"视线遮挡"否决掉的候选数；只用来区分"没瞄上"和"被墙挡住"。 */
	private int debugBlocked;
	/** 被瞄准判定否决的候选里最小的垂直偏差，和那一个的容差；还剩多少偏一目了然。 */
	private double debugNearestPerp;
	private double debugPerpTol;
	/** 最近的那个候选的中心，和 eye= 并排就能手算偏差来源。 */
	private double debugNearestCenterX;
	private double debugNearestCenterY;
	private double debugNearestCenterZ;

	/** 原语距离：不碰 Vec3。 */
	private static double distance(double ax, double ay, double az, double bx, double by, double bz)
	{
		final double dx = ax - bx;
		final double dy = ay - by;
		final double dz = az - bz;
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	/** 空放星轨：沿射线打一串火花。 */
	private static void drawBeam(World world, double startX, double startY, double startZ,
		double endX, double endY, double endZ, int steps)
	{
		for (int i = 1; i <= steps; i++)
		{
			final double t = (double) i / (double) steps;
			sendParticle(world, "magicCrit",
				startX + (endX - startX) * t,
				startY + (endY - startY) * t,
				startZ + (endZ - startZ) * t);
		}
	}

	/** 1.7.10 的 World.spawnParticle 只有 WorldClient 有实现，服务端调用等于没调，必须走包。 */
	private static void sendParticle(World world, String name, double x, double y, double z)
	{
		PacketHandler.sendToAllAround(new ParticlePKT(name, x, y, z),
			new TargetPoint(world.provider.dimensionId, x, y, z, BEAM_PACKET_RANGE));
	}

	/** 扣 EMC；不够就提示并返回 false。创造模式与客户端直接放行。 */
	private boolean chargeEmc(EntityPlayer player, float chargePower)
	{
		return chargeEmc(player, chargePower, true);
	}

	/** @param announce EMC 不足时是否提示；命中扫描按反馈节奏传，避免每 2 tick 刷屏。 */
	private boolean chargeEmc(EntityPlayer player, float chargePower, boolean announce)
	{
		if (player.worldObj.isRemote || player.capabilities.isCreativeMode)
			return true;

		final int cost = (int) Math.ceil(getEmcCost() * chargePower);
		final double currentEmc = Transmutation.getEmc(player);

		if (currentEmc < cost)
		{
			if (announce)
				player.addChatMessage(new ChatComponentTranslation("pe.bow.no_emc"));
			return false;
		}

		Transmutation.setEmc(player, currentEmc - cost);

		if (player instanceof EntityPlayerMP)
			Transmutation.sync(player);

		return true;
	}

	// ==================== 原版交接 ====================

	@Override
	public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player)
	{
		ArrowNockEvent event = new ArrowNockEvent(player, stack);
		MinecraftForge.EVENT_BUS.post(event);
		if (event.isCanceled()) return stack;

		// 不再判断背包是否有箭矢，直接允许拉弓
		player.setItemInUse(stack, this.getMaxItemUseDuration(stack));
		return stack;
	}

	@Override
	public EnumAction getItemUseAction(ItemStack stack)
	{
		return EnumAction.bow;
	}

	@Override
	public int getItemEnchantability()
	{
		return 20; // 让弓在附魔台更容易出高级附魔
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void registerIcons(IIconRegister register)
	{
		// pass0 用原版弓贴图（无 domain 前缀即 minecraft），pass1 用本 MOD 的罩层贴图
		this.itemIcon = register.registerIcon("bow_standby");
		this.pullIcons = new IIcon[3];
		this.pullIcons[0] = register.registerIcon("bow_pulling_0");
		this.pullIcons[1] = register.registerIcon("bow_pulling_1");
		this.pullIcons[2] = register.registerIcon("bow_pulling_2");

		this.overlayIcon = register.registerIcon("projecte:bow_overlay_standby");
		this.overlayPullIcons = new IIcon[3];
		this.overlayPullIcons[0] = register.registerIcon("projecte:bow_overlay_pulling_0");
		this.overlayPullIcons[1] = register.registerIcon("projecte:bow_overlay_pulling_1");
		this.overlayPullIcons[2] = register.registerIcon("projecte:bow_overlay_pulling_2");
	}

	@Override
	public boolean requiresMultipleRenderPasses() { return true; }

	@Override
	public int getRenderPasses(int metadata) { return 2; }

	@Override
	@SideOnly(Side.CLIENT)
	public IIcon getIconFromDamageForRenderPass(int meta, int pass) {
		return pass == 1 ? this.overlayIcon : this.itemIcon;
	}

	@Override
	@SideOnly(Side.CLIENT)
	public int getColorFromItemStack(ItemStack stack, int pass) {
		return pass == 1 ? getOverlayColor() : 0xFFFFFF;
	}

	@Override
	@SideOnly(Side.CLIENT)
	public IIcon getIcon(ItemStack stack, int renderPass, EntityPlayer player, ItemStack usingItem, int useRemaining) {
		// idx: -1 = 没在拉弓（用 standby 图），0..2 = 拉弓帧；两个 pass 共用同一帧下标
		int idx = -1;
		if (usingItem != null) {
			int time = usingItem.getMaxItemUseDuration() - useRemaining;
			float ratio = (float) time / (float) getDrawTime();
			if (ratio >= 0.9F) idx = 2;
			else if (ratio > 0.65F) idx = 1;
			else if (ratio > 0.0F) idx = 0;
		}

		if (renderPass == 1) return idx < 0 ? this.overlayIcon : this.overlayPullIcons[idx];
		return idx < 0 ? this.itemIcon : this.pullIcons[idx];
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void addInformation(ItemStack stack, EntityPlayer player, List<String> list, boolean advanced) {
		list.add(StatCollector.translateToLocalFormatted("pe.bow.tooltip1", getEmcCost()));
		list.add(StatCollector.translateToLocalFormatted("pe.bow.tooltip2", getDrawTime()));
		list.add(StatCollector.translateToLocalFormatted("pe.bow.tooltip3", StatCollector.translateToLocal(getSpecialKey())));
		list.add(StatCollector.translateToLocalFormatted("pe.bow.tooltip4", getLootingLevel(), getPunchLevel(), getPowerLevel()));
	}
}
