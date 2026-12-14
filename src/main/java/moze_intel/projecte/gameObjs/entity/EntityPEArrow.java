package moze_intel.projecte.gameObjs.entity;

import cpw.mods.fml.relauncher.ReflectionHelper;
import moze_intel.projecte.config.ProjectEConfig;
import moze_intel.projecte.utils.WorldHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.world.World;

import javax.vecmath.AxisAngle4d;
import javax.vecmath.Matrix4d;
import javax.vecmath.Vector3d;
import java.lang.reflect.Field;
import java.util.List;

/**
 * PE 弓射出的箭。
 *
 * <h2>它自己负责的几件事</h2>
 * <ul>
 *   <li><b>无视重力</b>：高 tier 弓的箭走直线。</li>
 *   <li><b>追踪</b>：{@code homingTier > 0} 时每 tick 朝最近的目标修正一次方向，最大转角按 tier 限制。
 *       目标筛选走 {@code bowOnlyHostileTargets} / {@code bowTargetsPlayers}——默认只锁敌对生物，
 *       不会拐弯去撞牧场动物或路人。</li>
 *   <li><b>穿透</b>：{@code pierceCount > 0} 时命中活物不会停，而是沿原方向"续飞"一支新的箭
 *       （伤害按 {@code bowPierceDamageScale} 递减），最多穿 {@code bowPierceCount} 个目标。
 *       撞到方块就正常停下——不会穿墙。</li>
 * </ul>
 *
 * <p>星辰长弓不用这个实体：它是命中扫描型，直接结算伤害（见 {@code PEBowBase}）。</p>
 */
public class EntityPEArrow extends EntityArrow
{
	private static final int DW_TARGET_ID = 31;
	private static final int NO_TARGET = -1;
	private static final int MAX_LIFE_TICKS = 1200;
	/** 穿透续飞时沿飞行方向跨出的距离（格）：足以越过常见生物的身位，又不会一步跳进方块。 */
	private static final double PIERCE_STEP = 0.75D;

	private boolean ignoreGravity = false;
	private boolean hasHit = false;

	private int homingTier = 0;
	private int newTargetCooldown = 0;
	private int lootingLevel = 0; // 弓自带抢夺等级，仅服务端掉落逻辑使用，无需同步

	private int pierceCount = 0;
	private int pierceDamageScale = 1; // 以百分比存，避免整型字段放不下小数

	// 续飞时要原样带过去的两个原版私有数值：自己记一份
	private int knockbackTracked = 0;
	private boolean criticalTracked = false;

	// 反射获取原版箭矢的飞行时间（用于穿透射出者）；取不到就静默跳过
	private static Field ticksInAirField;

	static {
		try {
			ticksInAirField = ReflectionHelper.findField(EntityArrow.class, "ticksInAir", "field_70257_an");
			ticksInAirField.setAccessible(true);
		} catch (Exception ignored) {}
	}

	public EntityPEArrow(World world) {
		super(world);
		this.canBePickedUp = 0;
	}

	public EntityPEArrow(World world, EntityLivingBase shooter, float velocity) {
		super(world, shooter, velocity);
		this.canBePickedUp = 0;
	}

	@Override
	public void entityInit() {
		super.entityInit();
		dataWatcher.addObject(DW_TARGET_ID, NO_TARGET);
	}

	public void setIgnoreGravity(boolean ignoreGravity) { this.ignoreGravity = ignoreGravity; }
	public void setHomingTier(int tier) { this.homingTier = tier; }
	public void setLootingLevel(int lootingLevel) { this.lootingLevel = lootingLevel; }
	public int getLootingLevel() { return this.lootingLevel; }

	/** 穿透配置：能穿几个目标、每穿一次伤害乘多少（1.0 = 不衰减）。 */
	public void setPierce(int count, float damageScale) {
		this.pierceCount = Math.max(0, count);
		this.pierceDamageScale = (int) Math.round(Math.max(0.05F, Math.min(1.0F, damageScale)) * 100.0F);
	}

	@Override
	public void setKnockbackStrength(int strength) {
		this.knockbackTracked = strength;
		super.setKnockbackStrength(strength);
	}

	@Override
	public void setIsCritical(boolean critical) {
		this.criticalTracked = critical;
		super.setIsCritical(critical);
	}

	@Override
	public void onUpdate() {
		if (worldObj == null) {
			return;
		}

		// ticksInAir 被常驻清零，原版靠它计数的飞行寿命判定永不触发；这里补 1200 tick（60 秒）硬上限，防止实体泄漏
		if (this.ticksExisted > MAX_LIFE_TICKS) {
			if (!this.worldObj.isRemote) {
				this.setDead();
			}
			return;
		}

		if (ticksInAirField != null) {
			try {
				ticksInAirField.setInt(this, 0);
			} catch (Exception ignored) {}
		}

		// 穿透续飞要沿"命中前"的方向走：super 命中后会把 motion 改写成命中点，得先存一份
		final double preMotionX = this.motionX;
		final double preMotionY = this.motionY;
		final double preMotionZ = this.motionZ;
		final boolean pierceArmed = this.pierceCount > 0 && !this.worldObj.isRemote && hasLivingAhead();

		super.onUpdate();

		boolean inGround = WorldHelper.isArrowInGround(this);

		// 1. 无视重力
		if (this.ignoreGravity && !inGround && this.ticksExisted > 1) {
			this.motionY += 0.05D;
		}

		// 2. 索敌与追踪（homingTier <= 0 时整段不执行）
		if (this.homingTier > 0 && !inGround) {
			updateHoming();
		}

		// 3. 落地或命中实体（命中后速度归零）：能穿透就续飞，否则消失
		if (inGround || (this.ticksExisted > 3 && this.motionX == 0 && this.motionY == 0 && this.motionZ == 0)) {
			if (!worldObj.isRemote) {
				final double speed = Math.sqrt(preMotionX * preMotionX + preMotionY * preMotionY + preMotionZ * preMotionZ);

				if (pierceArmed && speed > 1.0E-4D) {
					pierceThrough(preMotionX, preMotionY, preMotionZ);
					return;
				}

				this.hasHit = true;
				this.setDead();
			}
		}
	}

	/** 追踪：找目标、算转角、把速度方向掰过去。 */
	private void updateHoming() {
		if (!worldObj.isRemote && this.ticksExisted > 3) {
			EntityLiving current = getTarget();
			if (current != null && !current.isEntityAlive()) {
				dataWatcher.updateObject(DW_TARGET_ID, NO_TARGET);
				current = null;
			}
			if (current == null && newTargetCooldown <= 0) {
				findNewTarget();
			} else {
				newTargetCooldown--;
			}
		}

		if (this.ticksExisted <= 3) {
			return;
		}

		EntityLiving target = getTarget();

		if (target == null) {
			return;
		}

		// 追踪轨迹粒子：隔 tick 生成，降低客户端开销
		if (this.ticksExisted % 2 == 0) {
			this.worldObj.spawnParticle("flame", this.posX + this.motionX / 4.0D, this.posY + this.motionY / 4.0D, this.posZ + this.motionZ / 4.0D, -this.motionX / 2, -this.motionY / 2 + 0.2D, -this.motionZ / 2);
		}

		// setThrowableHeading 的标量参数是速度，会把箭速重设；这里沿用当前速率，避免追踪时箭速骤降
		double speed = Math.sqrt(this.motionX * this.motionX + this.motionY * this.motionY + this.motionZ * this.motionZ);

		if (speed <= 0.0D) {
			return;
		}

		Vector3d arrowLoc = new Vector3d(posX, posY, posZ);
		Vector3d targetLoc = new Vector3d(target.posX, target.boundingBox.minY + target.height / 2.0D, target.posZ);

		Vector3d lookVec = new Vector3d(targetLoc);
		lookVec.sub(arrowLoc);
		Vector3d arrowMotion = new Vector3d(this.motionX, this.motionY, this.motionZ);

		double theta = wrap180Radian(arrowMotion.angle(lookVec));

		// 根据 Tier 限制最大转角
		double maxAngle = (Math.PI / 8.0D) * this.homingTier;
		if (this.homingTier >= 3) maxAngle = Math.PI;

		theta = clampAbs(theta, maxAngle);

		Vector3d crossProduct = new Vector3d();
		crossProduct.cross(arrowMotion, lookVec);
		crossProduct.normalize();

		Matrix4d transform = new Matrix4d();
		transform.set(new AxisAngle4d(crossProduct, theta));

		Vector3d adjustedLookVec = new Vector3d(arrowMotion);
		transform.transform(arrowMotion, adjustedLookVec);

		setThrowableHeading(adjustedLookVec.x, adjustedLookVec.y, adjustedLookVec.z, (float) speed, 0);
	}

	/**
	 * 穿透续飞：从当前位置沿原方向跨出一小步另起一支箭，原箭消失。
	 *
	 * <p>为什么不原地改 {@code inGround}：那是原版的私有字段，而"命中即停"的后果（motion 归零、位置贴到命中点）
	 * 已经在 super 里写完了；换一支新箭既不用碰私有字段，也不会让原版再判一次同一 tick。</p>
	 */
	private void pierceThrough(double dirX, double dirY, double dirZ) {
		final EntityPEArrow next = new EntityPEArrow(this.worldObj);
		next.shootingEntity = this.shootingEntity;
		next.ignoreGravity = this.ignoreGravity;
		next.homingTier = this.homingTier;
		next.lootingLevel = this.lootingLevel;
		next.pierceCount = this.pierceCount - 1;
		next.pierceDamageScale = this.pierceDamageScale;
		next.ticksExisted = this.ticksExisted;

		next.setDamage(this.getDamage() * this.pierceDamageScale / 100.0D);
		next.setKnockbackStrength(this.knockbackTracked);
		next.setIsCritical(this.criticalTracked);

		final double speed = Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
		final double step = speed > 1.0E-4D ? PIERCE_STEP / speed : 0.0D;

		next.setPosition(this.posX + dirX * step, this.posY + dirY * step, this.posZ + dirZ * step);
		next.motionX = dirX;
		next.motionY = dirY;
		next.motionZ = dirZ;

		this.worldObj.spawnEntityInWorld(next);
		this.setDead();
	}

	/** 本 tick 的前方是否真的挡着一个活物（而不是墙）：只有这种情况才算"命中目标"，才允许穿透。 */
	private boolean hasLivingAhead() {
		final List<Entity> list = this.worldObj.getEntitiesWithinAABBExcludingEntity(this,
			this.boundingBox.addCoord(this.motionX, this.motionY, this.motionZ).expand(1.0D, 1.0D, 1.0D));

		for (Entity entity : list) {
			if (!(entity instanceof EntityLivingBase) || entity == this || entity == this.shootingEntity) {
				continue;
			}

			if (entity.canBeCollidedWith()) {
				return true;
			}
		}

		return false;
	}

	private void findNewTarget() {
		double radius = 16.0D * this.homingTier;
		List<Entity> nearby = worldObj.getEntitiesWithinAABB(Entity.class, this.boundingBox.expand(radius, radius, radius));

		EntityLiving nearest = null;
		double nearestDistSq = Double.MAX_VALUE;

		for (Entity candidate : nearby) {
			if (!(candidate instanceof EntityLiving) || candidate == this.shootingEntity || !candidate.isEntityAlive()) {
				continue;
			}

			// 玩家默认不吃追踪：只有服务端明确允许时才把人列为目标
			if (candidate instanceof EntityPlayer && !ProjectEConfig.bowTargetsPlayers) {
				continue;
			}

			// 默认只锁敌对生物：牧场动物、村民、宠物不会被拐弯的箭打中
			if (ProjectEConfig.bowOnlyHostileTargets && !(candidate instanceof IMob)) {
				continue;
			}

			double distSq = this.getDistanceSqToEntity(candidate);
			if (distSq < nearestDistSq) {
				nearestDistSq = distSq;
				nearest = (EntityLiving) candidate;
			}
		}

		if (nearest != null) {
			dataWatcher.updateObject(DW_TARGET_ID, nearest.getEntityId());
		}
		newTargetCooldown = 5;
	}

	private EntityLiving getTarget() {
		Entity target = worldObj.getEntityByID(dataWatcher.getWatchableObjectInt(DW_TARGET_ID));
		return target instanceof EntityLiving ? (EntityLiving) target : null;
	}

	private double wrap180Radian(double radian) {
		radian %= 2 * Math.PI;
		while (radian >= Math.PI) radian -= 2 * Math.PI;
		while (radian < -Math.PI) radian += 2 * Math.PI;
		return radian;
	}

	private double clampAbs(double param, double maxMagnitude) {
		if (Math.abs(param) > maxMagnitude) {
			if (param < 0) param = -Math.abs(maxMagnitude);
			else param = Math.abs(maxMagnitude);
		}
		return param;
	}
}
