package moze_intel.projecte.utils;

import java.util.ArrayList;
import java.util.List;

import moze_intel.projecte.api.item.IModeSelectable;
import moze_intel.projecte.gameObjs.ObjHandler;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;

/**
 * 手持工具的设置项：值写在<b>工具自己的 NBT</b> 上，面板（{@code GUIGemConfig} 的手持物品页签）里调。
 *
 * <h2>与 {@link GemArmorSetting} 的关系</h2>
 * 那一套按「护甲槽 0..3」分组——一件装备一页。工具没有槽位这一层：同样的 NBT 换到另一把工具上就该是另一份设置，
 * 而且"这把工具支持哪几项"取决于它是什么工具。所以这里是独立的一套，分组依据换成<b>物品身份</b>
 * （{@link #appliesTo}），而不是槽位。两套互不读取，也不共享 NBT 键。
 *
 * <h2>面板只发"哪一项、改成多少"</h2>
 * 与护甲那套一样，<b>合法值由服务端裁决</b>：面板发 {@code ToolSettingPKT} / {@code ToolSettingValuePKT}，
 * 夹取与写 NBT 都在服务端（{@link #clampValue} / {@link #setValue}），写完之后靠背包同步把新 NBT 推回客户端。
 *
 * <h2>为什么模式不在这里</h2>
 * 模式是"从 N 个里选一个"，选中的值不在本枚举的字节里而是在物品自己的 {@code Mode} 键 /
 * {@code itemDamage} 上。模式选择走 {@link IModeSelectable} + {@code ToolModePKT}，本枚举只管
 * 布尔开关与连续数值。
 */
public enum ToolSetting
{
	// ==================== 红物质钉头锤 · 数值 ====================
	/**
	 * 左键挖掘的深度（沿"挖进去"的方向数方块，1 = 只挖命中的那一个）。
	 * 方向见 {@code RedStar#digCustomVolume}：命中面法线的反方向，从命中方块起往深处数。
	 */
	STAR_DEPTH(Type.VALUE, Unit.INT, 1.0D, 15.0D, 1.0D, "StarDigDepth", "pe.tool.star.dig_depth"),
	/** 左键挖掘的宽度：**半宽 n**，实际跨度 2n-1 格，以命中方块为中心两侧对称（n=1 → 1 格，n=2 → 3 格）。 */
	STAR_WIDTH(Type.VALUE, Unit.INT, 1.0D, 7.0D, 1.0D, "StarDigWidth", "pe.tool.star.dig_width"),
	/** 左键挖掘的高度：**半宽 n**，实际跨度 2n-1 格（挖水平面时为玩家朝向轴，挖竖直面时为 Y 轴）。 */
	STAR_HEIGHT(Type.VALUE, Unit.INT, 1.0D, 7.0D, 1.0D, "StarDigHeight", "pe.tool.star.dig_height"),
	/** 流体湮灭的半径（格）：以玩家为中心的一个立方体。 */
	STAR_FLUID_RADIUS(Type.VALUE, Unit.INT, 1.0D, 16.0D, 4.0D, "StarFluidRadius", "pe.tool.star.fluid_radius"),
	/** 红物质拳剑的范围攻击倍率：最终半径 = 本值 × 充能等级（充能为 0 时不打任何东西，与旧行为一致）。 */
	KATAR_ATTACK_RANGE(Type.VALUE, Unit.BLOCKS, 1.0D, 16.0D, 2.5D, "KatarAttackRange", "pe.tool.katar.attack_range"),

	// ==================== 红物质钉头锤 · 开关 ====================
	/** 精确挖掘：每次挖掘携带 0.5s 无法破坏期，并禁用右键批量挖掘 / 区段清理 / 流体湮灭 / 强制破坏。 */
	STAR_PRECISION(Type.TOGGLE, Unit.NONE, 0D, 1D, 0D, "StarPrecision", "pe.tool.star.precision"),
	/** 流体湮灭：贴身蒸发半径内的所有流体方块。 */
	STAR_FLUID_ANNIHILATION(Type.TOGGLE, Unit.NONE, 0D, 1D, 0D, "StarFluidAnnihilation", "pe.tool.star.fluid_annihilation"),
	/** 强制破坏：任何非技术方块都能在固定 1.0s 后挖下来。 */
	STAR_FORCE_BREAK(Type.TOGGLE, Unit.NONE, 0D, 1D, 0D, "StarForceBreak", "pe.tool.star.force_break"),
	/** 精准采集：开 = 给工具挂上精准采集附魔，关 = 摘掉。 */
	STAR_SILK_TOUCH(Type.TOGGLE, Unit.NONE, 0D, 1D, 0D, "StarSilkTouch", "pe.tool.star.silk_touch"),

	// ==================== 红物质拳剑 · 开关 ====================
	/**
	 * 连被动生物一起打：原来这是拳剑的第二个模式（{@code Mode=1}），现在与范围调参并列为开关。
	 *
	 * <p>默认关 = 只打敌对生物，与旧版 {@code Mode=0} 的行为一致。老存档的 {@code Mode=1} 由
	 * {@code RedKatar} 一次性迁成这个开关，玩家不会"升级后突然只打敌对生物"。</p>
	 *
	 * <p>标签直接复用旧的模式名键 {@code pe.katar.mode2}（"虐杀一切生物"）：模式表清空后那两个键本来会变成孤儿键，
	 * 而这句话正是这个开关要说的事。</p>
	 */
	KATAR_SLAY_ALL(Type.TOGGLE, Unit.NONE, 0D, 1D, 0D, "KatarSlayAll", "pe.katar.mode2"),
	// ==================== 2026-11-30 · 追加（一律追加在末尾，不得插入既有项之间） ====================
	/**
	 * 富集模式：把 GT 的贫瘠矿（small ore，方块 meta ≥ 16000）当作普通矿处理，掉落对应材料的粗矿。
	 * 判据与取值见 {@code PeGtOreDropMixin}；非 GT 矿石不受影响。
	 */
	STAR_ENRICH(Type.TOGGLE, Unit.NONE, 0D, 1D, 0D, "StarEnrich", "pe.tool.star.enrich"),
	/**
	 * 区段清理：右键把所在的 16³ 区段一次性挖空。原来这是钉头锤模式表第 5 项，
	 * 模式表移除后改为独立开关。
	 */
	STAR_SECTION_DIG(Type.TOGGLE, Unit.NONE, 0D, 1D, 0D, "StarSectionDig", "pe.tool.star.section_dig"),
	/**
	 * 戮神模式：左键与范围攻击直接走 {@code setHealth(0)} + {@code setDead()}，
	 * 绕过全部伤害计算。对穿齐宝石套装且开着「死亡免疫」的玩家无效（由 {@code RedKatar} 判定）。
	 */
	KATAR_GODSLAY(Type.TOGGLE, Unit.NONE, 0D, 1D, 0D, "KatarGodslay", "pe.tool.katar.godslay");

	public enum Type
	{
		VALUE, TOGGLE
	}

	/** 数值怎么读、怎么显示：整数（挖掘尺寸/半径）、带单位的小数（倍率/格数），或与数值无关。 */
	public enum Unit
	{
		INT, BLOCKS, NONE
	}

	public final Type type;
	public final Unit unit;
	private final double minValue;
	private final double maxValue;
	private final double defaultValue;
	public final String nbtKey;
	public final String langKey;

	ToolSetting(Type type, Unit unit, double minValue, double maxValue, double defaultValue, String nbtKey, String langKey)
	{
		this.type = type;
		this.unit = unit;
		this.minValue = minValue;
		this.maxValue = maxValue;
		this.defaultValue = defaultValue;
		this.nbtKey = nbtKey;
		this.langKey = langKey;
	}

	// ==================== 归属 ====================

	/** 这一项挂在哪个物品上：钉头锤还是拳剑。 */
	public Item owner()
	{
		switch (this)
		{
			case KATAR_ATTACK_RANGE:
			case KATAR_SLAY_ALL:
			case KATAR_GODSLAY:
				return ObjHandler.rmKatar;
			default:
				return ObjHandler.rmStar;
		}
	}

	/** 这个栈是不是本项的主人。{@code owner()} 还没初始化时返回 false，而不是抛异常。 */
	public boolean appliesTo(ItemStack stack)
	{
		if (stack == null)
			return false;

		final Item owner = owner();
		return owner != null && stack.getItem() == owner;
	}

	// ==================== 取值范围 ====================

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

	/** 夹取：非有限值退回默认值，其余夹到 {@link #minValue()} ~ {@link #maxValue()}。 */
	public double clampValue(double value)
	{
		if (Double.isNaN(value) || Double.isInfinite(value))
			return defaultValue;

		return Math.max(minValue, Math.min(maxValue, value));
	}

	// ==================== 数值 ====================

	/** 连续数值：没写过就按默认值回答，越界一律夹回范围内。 */
	public double getValue(ItemStack stack)
	{
		if (stack == null || stack.stackTagCompound == null || !stack.stackTagCompound.hasKey(nbtKey))
			return defaultValue;

		return clampValue(stack.stackTagCompound.getFloat(nbtKey));
	}

	/** 整数读数：{@link Unit#INT} 的项用它（挖掘尺寸、半径），四舍五入后不再受小数影响。 */
	public int getInt(ItemStack stack)
	{
		return (int) Math.round(getValue(stack));
	}

	/**
	 * 面板/tooltip 上"这个数字到底是多少格"：宽度与高度存的是<b>半宽 n</b>，实际跨度是 <b>2n-1</b>
	 * （以命中方块为中心两侧对称）；深度、半径这些项 n 本身就是格数。
	 *
	 * <p>存在的理由：同一个输入框里，深度填 3 是 3 格，宽度填 3 是 5 格——不把换算结果显式写出来，
	 * 玩家（和下一个改这段代码的人）一定会理解错一次。</p>
	 */
	public int spanOf(int value)
	{
		return this == STAR_WIDTH || this == STAR_HEIGHT ? 2 * value - 1 : value;
	}

	public void setValue(ItemStack stack, double value)
	{
		if (stack == null)
			return;

		final double clamped = clampValue(value);

		if (stack.stackTagCompound == null)
			stack.stackTagCompound = new NBTTagCompound();

		// 整数项直接落成整数，免得 NBT 里留一个 4.999999 让下一次显示与判定对不上
		stack.stackTagCompound.setFloat(nbtKey, (float) (unit == Unit.INT ? Math.round(clamped) : clamped));
	}

	// ==================== 开关 ====================

	/** 开关型：0 关 1 开；老物品把开关存成 byte 也认。 */
	public boolean isEnabled(ItemStack stack)
	{
		if (stack == null || stack.stackTagCompound == null)
			return defaultValue > 0.5D;

		final NBTBase tag = stack.stackTagCompound.getTag(nbtKey);

		if (tag == null)
			return defaultValue > 0.5D;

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

	// ==================== 分组 ====================

	/** 这个栈支持的全部设置项（顺序即面板里的顺序，也是网络包里的序号）。 */
	public static List<ToolSetting> forStack(ItemStack stack)
	{
		List<ToolSetting> list = new ArrayList<>();

		for (ToolSetting setting : values())
			if (setting.appliesTo(stack))
				list.add(setting);

		return list;
	}

	/** 开关区只有 {@link Type#TOGGLE}。 */
	public static List<ToolSetting> togglesFor(ItemStack stack)
	{
		List<ToolSetting> list = new ArrayList<>();

		for (ToolSetting setting : forStack(stack))
			if (setting.type == Type.TOGGLE)
				list.add(setting);

		return list;
	}

	/** 调参区只有 {@link Type#VALUE}（模式选择不在本枚举里，由面板自己单独画一页）。 */
	public static List<ToolSetting> tunablesFor(ItemStack stack)
	{
		List<ToolSetting> list = new ArrayList<>();

		for (ToolSetting setting : forStack(stack))
			if (setting.type == Type.VALUE)
				list.add(setting);

		return list;
	}

	/**
	 * 按网络包里的序号取设置项；越界返回 {@code null}（伪造包不会被当成合法设置）。
	 *
	 * <p>序号是 {@link Enum#ordinal()}，<b>新项只能追加在末尾</b>：中间插一项会让老客户端发的序号整体错位。</p>
	 */
	public static ToolSetting byIndex(int index)
	{
		final ToolSetting[] all = values();
		return index >= 0 && index < all.length ? all[index] : null;
	}

	/** 手持物品有没有可调的东西：要么有本枚举的设置项，要么能选模式。 */
	public static boolean isSupported(ItemStack stack)
	{
		return stack != null && (!forStack(stack).isEmpty() || stack.getItem() instanceof IModeSelectable);
	}
}
