package moze_intel.projecte.utils;

import java.util.ArrayList;
import java.util.List;

import moze_intel.projecte.config.ProjectEConfig;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;

/**
 * 宝石套装的设置项：值写在物品自己的 NBT 上，每件各管各的，面板里调。
 *
 * <h2>四种类型</h2>
 * <ul>
 *   <li>{@link Type#VALUE}：<b>连续数值</b>。面板里是一个输入框，玩家直接键入目标值（倍率或格数），
 *       只受 {@link #minValue()}/{@link #maxValue()} 夹取，不再分档。</li>
 *   <li>{@link Type#TOGGLE}：布尔开关。</li>
 *   <li>{@link Type#UPGRADE}：升级型，{@code +} 那边是"花钱升一级"，代价由 {@link GemArmorUpgrade} 决定。</li>
 *   <li>{@link Type#LIST}：id 名单（自动清理状态），面板里点开子界面逐项勾选。</li>
 * </ul>
 *
 * <h2>为什么数值不再分档</h2>
 * 档位（1..8）是早期实现，换算出来的倍率粒度太粗、上限也被档数卡死。现在直接存目标值：
 * 想要 ×1.37 就输 1.37，想改半径到 4.2 格就输 4.2。旧版的整数档键（{@code GemMoveSpeed} 等）不再读取，
 * 换成了带 {@code Value} 后缀的新键，避免把旧的"档位 3"误解成"×3.0"。
 *
 * <h2>谁决定合法值</h2>
 * <b>服务端</b>。面板只发"哪一项、要改成多少"（{@code GemConfigValuePKT} / {@code GemConfigPKT}），
 * 夹取与写 NBT 都在服务端做，物品槽同步回客户端之后面板才显示新数字。
 */
public enum GemArmorSetting
{
	// ==================== 靴子（护甲槽 0） · 调参 ====================
	/** 移动速度倍率：1.0 = 原速。 */
	MOVE_SPEED(0, Type.VALUE, Display.MULTIPLIER, 0.1D, 8.0D, 1.0D, "GemMoveSpeedValue", "pe.gem.setting.move_speed"),
	/** 飞行速度倍率：1.0 = 原版 flySpeed。 */
	FLY_SPEED(0, Type.VALUE, Display.MULTIPLIER, 0.1D, 8.0D, 1.0D, "GemFlySpeedValue", "pe.gem.setting.fly_speed"),
	/** 跳跃竖直初速倍率：1.0 = 原版起跳；飞行时它同时放大上升速度，1.0 = 原版上升。 */
	JUMP_BOOST(0, Type.VALUE, Display.MULTIPLIER, 0.1D, 4.0D, 1.0D, "GemJumpBoostValue", "pe.gem.setting.jump_boost"),

	// ==================== 靴子 · 开关 ====================
	/** 默认开：旧版那行"松手就 ×0.75 硬砍"的制动已经并进这一项。 */
	INERTIA_CANCEL(0, Type.TOGGLE, Display.NONE, 0, 1, 1, "GemInertiaCancel", "pe.gem.setting.inertia_cancel"),
	/** 自动上坡：默认开。 */
	STEP_ASSIST(0, Type.TOGGLE, Display.NONE, 0, 1, 1, "StepAssist", "pe.gem.setting.step_assist"),
	/** 绝缘：挡住 IC2 原生电击（GT 侧触电早已被防化服 mixin 挡住）。默认开。 */
	INSULATION(0, Type.TOGGLE, Display.NONE, 0, 1, 1, "GemInsulation", "pe.gem.setting.insulation"),

	// ==================== 护腿（护甲槽 1） · 开关 ====================
	/** 常驻驱散的总闸：开了就每 tick 都推，和潜行无关；关了就是常闭。 */
	REPEL_ENABLED(1, Type.TOGGLE, Display.NONE, 0, 1, 0, "GemRepelEnabled", "pe.gem.setting.repel_enabled"),
	/** 默认只推敌对生物，牧场动物/村民/宠物不动；打开后连它们一起推。 */
	REPEL_ALL_MOBS(1, Type.TOGGLE, Display.NONE, 0, 1, 0, "GemRepelAll", "pe.gem.setting.repel_all"),
	PHASE_LOCK(1, Type.TOGGLE, Display.NONE, 0, 1, 0, "GemPhaseLock", "pe.gem.setting.phase_lock"),
	/** 重力护腿的加速下坠：潜行 + 空中 + 正在下降时，下降速度翻倍（对齐上游 ProjectE）。 */
	GRAVITY_FALL(1, Type.TOGGLE, Display.NONE, 0, 1, 1, "GemGravityFall", "pe.gem.setting.gravity_fall"),

	// ==================== 护腿 · 调参 ====================
	REPEL_RADIUS(1, Type.VALUE, Display.BLOCKS, 0.5D, 16.0D, 3.5D, "GemRepelRadiusValue", "pe.gem.setting.repel_radius"),

	// ==================== 胸甲（护甲槽 2） · 开关 ====================
	MAGNET_ENABLED(2, Type.TOGGLE, Display.NONE, 0, 1, 0, "GemMagnetEnabled", "pe.gem.setting.magnet_enabled"),
	/** 工程师模式：缺省关——旧 NBT 没有这个键时就是关。 */
	ENGINEER_MODE(2, Type.TOGGLE, Display.NONE, 0, 1, 0, "EngineerMode", "pe.gem.setting.engineer_mode"),
	/** 混沌抗性：免疫 Draconic Evolution 的混沌伤害。默认关。 */
	CHAOS_RESIST(2, Type.TOGGLE, Display.NONE, 0, 1, 0, "GemChaosResist", "pe.gem.setting.chaos_resist"),
	/** 恒温：免疫 Galacticraft 的失温/过热伤害。默认开。 */
	THERMAL(2, Type.TOGGLE, Display.NONE, 0, 1, 1, "GemThermal", "pe.gem.setting.thermal"),
	/** 防蜂：免疫 Forestry 的蜜蜂蜇伤。默认关。 */
	BEE_GUARD(2, Type.TOGGLE, Display.NONE, 0, 1, 0, "GemBeeGuard", "pe.gem.setting.bee_guard"),

	// ==================== 胸甲 · 调参 ====================
	/**
	 * 掉落物吸附半径（格）。范围 **4..64**：连锁采矿这类模组会把矿甩到几十格开外，
	 * 旧的 16 格上限够不着，背包一满玩家就找不到矿掉到哪去了。
	 *
	 * <p>老存档里小于 4 的值会在读取时被 {@link #clampValue} 抬到 4——这是刻意的，
	 * 不是数据损坏。代价见 {@code GemChest.collectDrops} 的注释：1.7.10 的
	 * {@code World#getEntitiesWithinAABB} 是按区块扫的，64 格半径会扫约 9×9 个区块
	 * （16 格时是 3×3），每 {@code MAGNET_INTERVAL}（4）tick 一次。</p>
	 */
	MAGNET_RADIUS(2, Type.VALUE, Display.BLOCKS, 4.0D, 64.0D, 4.0D, "GemMagnetRadiusValue", "pe.gem.setting.magnet_radius"),

	// ==================== 头盔（护甲槽 3） · 开关 ====================
	/** 夜视：默认开。 */
	NIGHT_VISION(3, Type.TOGGLE, Display.NONE, 0, 1, 1, "NightVision", "pe.gem.setting.night_vision"),
	/** 光学迷彩：常驻隐身，且护甲不渲染、无粒子。默认关。 */
	CAMOUFLAGE(3, Type.TOGGLE, Display.NONE, 0, 1, 0, "GemCamouflage", "pe.gem.setting.camouflage"),
	/** 扭曲清除：按 临时 10s / 普通 30s / 永久 60s 每点清除 Thaumcraft 扭曲。默认关。 */
	WARP_PURGE(3, Type.TOGGLE, Display.NONE, 0, 1, 0, "GemWarpPurge", "pe.gem.setting.warp_purge"),
	/** 魔素净化：免疫标准魔法伤害。默认关。 */
	MAGIC_IMMUNITY(3, Type.TOGGLE, Display.NONE, 0, 1, 0, "GemMagicImmunity", "pe.gem.setting.magic_immunity"),

	// ==================== 头盔 · 升级 / 列表 ====================
	RF_UPGRADE(3, Type.UPGRADE, Display.NONE, 0, 66, 0, "GemRfLevel", "pe.gem.setting.rf_upgrade"),
	/** 面板里点开一个子界面，勾选要自动清掉的状态效果（存成 int 数组）。 */
	CLEANSE(3, Type.LIST, Display.NONE, 0, 0, 0, "GemCleanse", "pe.gem.setting.cleanse"),

	// ==================== 2026-11-30 · 能力扩充（一律追加，不得插入既有项之间） ====================
	// 靴子
	/** 基础高跳：踩一下就给的那一跳。默认开（1），作用在靴子。 */
	BASE_JUMP(0, Type.TOGGLE, Display.NONE, 0, 1, 1, "GemBaseJump", "pe.gem.setting.base_jump"),
	/** 疾跑时生效：加速只在疾跑时给。默认开（1），作用在靴子。 */
	SPRINT_ONLY_BOOST(0, Type.TOGGLE, Display.NONE, 0, 1, 1, "GemSprintOnlyBoost", "pe.gem.setting.sprint_only_boost"),
	/** 行走时减弱：不疾跑就削弱加速。默认开（1），作用在靴子。 */
	WALK_WEAKEN_BOOTS(0, Type.TOGGLE, Display.NONE, 0, 1, 1, "GemWalkWeakenBoots", "pe.gem.setting.walk_weaken"),
	/** 垂直加速度：0 = 完全不介入（原版曲线）；0.1~0.9 = 比原版慢；1 = 原版最快升降速度；越大越快；上限 8。默认 0，作用在靴子。 */
	VERTICAL_ACCEL(0, Type.VALUE, Display.MULTIPLIER, 0.0D, 8.0D, 0.0D, "GemVerticalAccelValue", "pe.gem.setting.vertical_accel"),
	// 护腿
	/** 行走时减弱：不疾跑就削弱护腿能力。默认开（1），作用在护腿。 */
	WALK_WEAKEN_LEGS(1, Type.TOGGLE, Display.NONE, 0, 1, 1, "GemWalkWeakenLegs", "pe.gem.setting.walk_weaken_legs"),
	// 胸甲
	/** 伤害免疫：挡住全部伤害来源。默认开（1），作用在胸甲。 */
	FULL_IMMUNITY(2, Type.TOGGLE, Display.NONE, 0, 1, 1, "GemFullImmunity", "pe.gem.setting.full_immunity"),
	/** 死亡免疫：致命伤害不再走死亡判定。默认开（1），作用在胸甲。 */
	DEATH_IMMUNITY(2, Type.TOGGLE, Display.NONE, 0, 1, 1, "GemDeathImmunity", "pe.gem.setting.death_immunity"),
	/** 自动灭火：身上着火时自己灭掉。默认开（1），作用在胸甲。 */
	AUTO_EXTINGUISH(2, Type.TOGGLE, Display.NONE, 0, 1, 1, "GemAutoExtinguish", "pe.gem.setting.auto_extinguish"),
	// 头盔
	/** 低光夜视：只在暗处给夜视，亮处不挂效果。默认开（1），作用在头盔。 */
	NIGHT_VISION_LOWLIGHT(3, Type.TOGGLE, Display.NONE, 0, 1, 1, "GemNightVisionLowlight", "pe.gem.setting.night_vision_lowlight"),
	/** 清除全部负面效果：不必逐项勾选，一次清掉所有负面。默认开（1），作用在头盔。 */
	CLEANSE_ALL_BAD(3, Type.TOGGLE, Display.NONE, 0, 1, 1, "GemCleanseAllBad", "pe.gem.setting.cleanse_all_bad"),
	/**
	 * 穿梭灵界：穿齐套装时，进入 Witchery 的精神世界会把背包与护甲一起带过去，
	 * 在灵界里捡到的东西也会带回主世界。需要 Witchery 在场；它不在时本项静默无效。
	 */
	SPIRIT_SHUTTLE(3, Type.TOGGLE, Display.NONE, 0, 1, 1, "GemSpiritShuttle", "pe.gem.setting.spirit_shuttle"),
	/** 宝石靴超限巡航：旧靴没有这个键时保持关闭。 */
	OVERLIMIT_CRUISE(0, Type.TOGGLE, Display.NONE, 0, 1, 0, "GemOverlimitCruise", "pe.gem.setting.overlimit_cruise");

	public enum Type
	{
		VALUE, TOGGLE, UPGRADE, LIST
	}

	/** 数值怎么显示：倍率、格数，或给升级项自己算。 */
	public enum Display
	{
		MULTIPLIER, BLOCKS, NONE
	}

	/** 护甲槽位：0 靴、1 腿、2 胸、3 头（与 {@code EntityPlayer.getCurrentArmor} 一致）。 */
	public final int armorSlot;
	public final Type type;
	public final Display display;
	private final double minValue;
	private final double maxValue;
	private final double defaultValue;
	private final int maxLevel;
	public final String nbtKey;
	public final String langKey;

	/** 数值型（VALUE）：连续值范围与默认值。 */
	GemArmorSetting(int armorSlot, Type type, Display display, double minValue, double maxValue, double defaultValue, String nbtKey, String langKey)
	{
		this.armorSlot = armorSlot;
		this.type = type;
		this.display = display;
		this.minValue = minValue;
		this.maxValue = maxValue;
		this.defaultValue = defaultValue;
		this.maxLevel = 0;
		this.nbtKey = nbtKey;
		this.langKey = langKey;
	}

	/** 开关型（TOGGLE）与升级型（UPGRADE）：整数，0/1 或 0..maxLevel。 */
	GemArmorSetting(int armorSlot, Type type, Display display, int minValue, int maxLevel, int defaultValue, String nbtKey, String langKey)
	{
		this.armorSlot = armorSlot;
		this.type = type;
		this.display = display;
		this.minValue = minValue;
		this.maxValue = maxLevel;
		this.defaultValue = defaultValue;
		this.maxLevel = maxLevel;
		this.nbtKey = nbtKey;
		this.langKey = langKey;
	}

	// ==================== 取用 ====================

	public double minValue()
	{
		return minValue;
	}

	public double maxValue()
	{
		return maxValue;
	}

	public double defaultValue()
	{
		return defaultValue;
	}

	/** 升级型的上限（RF 等级上限可被服务端配置压低）。 */
	public int maxLevel()
	{
		return this == RF_UPGRADE ? Math.max(1, Math.min(maxLevel, ProjectEConfig.gemArmorRfMaxLevel)) : maxLevel;
	}

	/** 连续数值：没写过就按默认值回答，越界一律夹回范围内。 */
	public double getValue(ItemStack stack)
	{
		if (stack == null || stack.stackTagCompound == null || !stack.stackTagCompound.hasKey(nbtKey))
			return defaultValue;

		return clampValue(stack.stackTagCompound.getFloat(nbtKey));
	}

	public void setValue(ItemStack stack, double value)
	{
		if (stack == null)
			return;

		if (stack.stackTagCompound == null)
			stack.stackTagCompound = new NBTTagCompound();

		stack.stackTagCompound.setFloat(nbtKey, (float) clampValue(value));
	}

	/** 夹取：只按枚举自己声明的范围（{@link #minValue()} ~ {@link #maxValue()}），没有别的兜底。 */
	public double clampValue(double value)
	{
		if (Double.isNaN(value) || Double.isInfinite(value))
			return defaultValue;

		// 上限只由枚举的 maxValue 决定（靴子两项都是 8.0），没有可被服务端配置覆盖的余地
		return Math.max(minValue, Math.min(maxValue, value));
	}

	// ==================== 开关 ====================

	/** 开关型：默认由构造参数决定，0 关 1 开。 */
	public boolean isEnabled(ItemStack stack)
	{
		if (stack == null || stack.stackTagCompound == null)
			return defaultValue > 0.5D;

		final NBTBase tag = stack.stackTagCompound.getTag(nbtKey);

		if (tag == null)
			return defaultValue > 0.5D;

		// 老物品把开关存成 setBoolean（byte tag），两种类型都认
		return tag.getId() == 1 ? stack.stackTagCompound.getByte(nbtKey) != 0
			: stack.stackTagCompound.getInteger(nbtKey) != 0;
	}

	/** 翻一次，返回翻完之后的状态。 */
	public boolean toggle(ItemStack stack)
	{
		if (stack == null)
			return false;

		final boolean next = !isEnabled(stack);

		if (stack.stackTagCompound == null)
			stack.stackTagCompound = new NBTTagCompound();

		stack.stackTagCompound.setInteger(nbtKey, next ? 1 : 0);
		return next;
	}

	// ==================== 升级等级（int） ====================

	public int getLevel(ItemStack stack)
	{
		if (stack == null || stack.stackTagCompound == null || !stack.stackTagCompound.hasKey(nbtKey))
			return (int) defaultValue;

		return Math.max(0, Math.min(maxLevel(), stack.stackTagCompound.getInteger(nbtKey)));
	}

	public void setLevel(ItemStack stack, int level)
	{
		if (stack == null)
			return;

		if (stack.stackTagCompound == null)
			stack.stackTagCompound = new NBTTagCompound();

		stack.stackTagCompound.setInteger(nbtKey, Math.max(0, Math.min(maxLevel(), level)));
	}

	// ==================== 分组 ====================

	public static List<GemArmorSetting> forArmorSlot(int armorSlot)
	{
		List<GemArmorSetting> list = new ArrayList<>();
		for (GemArmorSetting setting : values())
			if (setting.armorSlot == armorSlot)
				list.add(setting);
		return list;
	}

	/** 某件装备的"功能开关"：面板里的开关区只有 {@link Type#TOGGLE}。 */
	public static List<GemArmorSetting> togglesForArmorSlot(int armorSlot)
	{
		List<GemArmorSetting> list = new ArrayList<>();
		for (GemArmorSetting setting : forArmorSlot(armorSlot))
			if (setting.type == Type.TOGGLE)
				list.add(setting);
		return list;
	}

	/** 某件装备的"数值调参"：连续值、升级、列表，开关不在其中。 */
	public static List<GemArmorSetting> tunablesForArmorSlot(int armorSlot)
	{
		List<GemArmorSetting> list = new ArrayList<>();
		for (GemArmorSetting setting : forArmorSlot(armorSlot))
			if (setting.type != Type.TOGGLE)
				list.add(setting);
		return list;
	}

	/** 按网络包里的序号取设置项；越界返回 {@code null}（伪造包不会被当成合法设置）。 */
	public static GemArmorSetting byIndex(int index)
	{
		final GemArmorSetting[] all = values();
		return index >= 0 && index < all.length ? all[index] : null;
	}

	// ==================== LIST 型：清理用的状态效果 id 列表 ====================

	/** 已勾选要自动清掉的状态效果 id。 */
	public int[] getEffects(ItemStack stack)
	{
		if (stack == null || stack.stackTagCompound == null || !stack.stackTagCompound.hasKey(nbtKey))
			return new int[0];

		return stack.stackTagCompound.getIntArray(nbtKey);
	}

	public boolean hasEffect(ItemStack stack, int potionId)
	{
		for (int id : getEffects(stack))
			if (id == potionId)
				return true;

		return false;
	}

	/** 勾上/取消一项，返回它现在是不是"被勾选"。 */
	public boolean toggleEffect(ItemStack stack, int potionId)
	{
		if (stack == null || potionId <= 0)
			return false;

		final int[] current = getEffects(stack);
		final boolean present = hasEffect(stack, potionId);
		final int[] next = new int[present ? current.length - 1 : current.length + 1];
		int cursor = 0;

		for (int id : current)
		{
			if (id == potionId)
				continue;

			next[cursor++] = id;
		}

		if (!present)
			next[cursor] = potionId;

		if (stack.stackTagCompound == null)
			stack.stackTagCompound = new NBTTagCompound();

		stack.stackTagCompound.setIntArray(nbtKey, next);
		return !present;
	}
}
