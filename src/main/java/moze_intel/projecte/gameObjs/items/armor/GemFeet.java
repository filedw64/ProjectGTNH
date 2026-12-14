package moze_intel.projecte.gameObjs.items.armor;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.gameObjs.items.IFlightProvider;
import moze_intel.projecte.gameObjs.items.IStepAssister;
import moze_intel.projecte.utils.ClientKeyHelper;
import moze_intel.projecte.utils.EnumArmorType;
import moze_intel.projecte.utils.GemArmorSetting;
import moze_intel.projecte.utils.PEKeybind;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import java.util.List;
import java.util.Locale;

public class GemFeet extends GemArmorBase implements IFlightProvider, IStepAssister
{
	public GemFeet() {
		super(EnumArmorType.FEET);
	}

	private final static float SPEEDBOOST = 0.1F;

	/** 原版飞行时每 tick 的竖直增量（{@code EntityPlayerSP} 里那个 0.15D）。 */
	private static final double VANILLA_FLY_ASCENT_STEP = 0.15D;

	/** 惯性消除的每 tick 保留系数：0.35 约 3 tick 刹停，比旧版固定 0.75 干脆得多。 */
	private static final double INERTIA_RETAIN = 0.35D;

	/**
	 * 「走路减弱」（{@link GemArmorSetting#WALK_WEAKEN_BOOTS}）把超额倍率压缩到 20%：
	 * 设垂直加速度倍率为 a，减弱后是 {@code 1 + (a − 1) × 0.2}。
	 *
	 * <p>为什么压的是 {@code (a − 1)} 而不是 {@code a}：a = 1 恰好是原版最快爬升速度，
	 * 玩家不开这个功能时那份"原版手感"必须完整保留；压 {@code (a − 1)} 才能让 a = 1 在减弱后仍然是 1。
	 * a = 8 的极端档减弱后是 1 + 7 × 0.2 = 2.4 倍，仍是原版的两倍多——走也能感觉到，跑才给满。</p>
	 */
	private static final double WEAKEN_FACTOR = 0.2D;

	@Override
	public void onArmorTick(World world, EntityPlayer player, ItemStack stack)
	{
		if (!world.isRemote) {
			if (player instanceof EntityPlayerMP playerMP)
				playerMP.fallDistance = 0;
			return;
		}

		if (player instanceof EntityPlayerSP playerSP) // 不通过 proxy 获取，降低开销
			if (!player.capabilities.isFlying && playerSP.movementInput.jump)
				player.motionY = 0.3D; // 比爬梯快一点，模拟启用飞行时的瞬间悬停

		// 「跳跃强化」顺带放大飞行上升速度。原版每 tick 加 0.15，而 EntityPlayer.moveEntityWithHeading
		// 又把 motionY 乘 0.6，所以每 tick 补 0.15×(mult−1)，稳态上升速度就正好线性变成 mult 倍。
		// 不要直接乘 motionY：那个量每 tick 都在被衰减，乘下去会变成指数增长（mult>1.67 就发散）。
		if (player.capabilities.isFlying && player instanceof EntityPlayerSP flyer && flyer.movementInput.jump)
			player.motionY += VANILLA_FLY_ASCENT_STEP * (GemArmorSetting.JUMP_BOOST.getValue(stack) - 1.0D);

		// 「垂直加速度」（面板里的 VERTICAL_ACCEL）：独立于跳跃强化，按倍率整体缩放上升/下降。
		// 稳态速度的换算见 verticalAccel 的注释；倍率为 0（默认值）时 accel 恒为 0，下面这个 if 是死分支。
		// 蹲下（sneak）时取负号，于是下降同样是 accel 倍——上升/下降共用一条曲线，手感对称。
		final double accel = verticalAccel(player, stack);

		if (accel > 0.0D && player.capabilities.isFlying && player instanceof EntityPlayerSP sp
			&& (sp.movementInput.jump || sp.movementInput.sneak))
			player.motionY += VANILLA_FLY_ASCENT_STEP * (accel - 1.0D) * (sp.movementInput.jump ? 1.0D : -1.0D);

		// 惯性消除（面板里的 INERTIA_CANCEL）：空中松开方向键就把水平速度按住。
		// 旧版是"松手 ×0.75"且不分地面/空中，落地后连原版摩擦一起叠；现在只作用于空中，
		// 地面交回原版摩擦，空中是 0.35 的强阻尼，等于飞行/喷气悬停时的急停。
		if (GemArmorSetting.INERTIA_CANCEL.isEnabled(stack) && !player.onGround
			&& player.moveForward == 0 && player.moveStrafing == 0) {
			player.motionX *= INERTIA_RETAIN;
			player.motionZ *= INERTIA_RETAIN;
		}

		if (player.onGround) return;

		if (player.motionY <= 0)
			player.motionY *= 0.95D; // 削弱缓降

		player.moveFlying(player.moveStrafing, player.moveForward, SPEEDBOOST); // 在空中时按玩家方向提供动力
	}

	/**
	 * 把面板里的「垂直加速度倍率」折算成"能不能动手"，返回 0 表示完全不介入（回到原版曲线）。
	 *
	 * <p><b>为什么是"加一项 0.15×(a−1)"而不是"乘 motionY"</b>：原版飞行每 tick 先
	 * {@code motionY += 0.15}，再由 {@code EntityPlayer.moveEntityWithHeading} 把它乘 0.6。
	 * 于是稳态速度满足 {@code v = 0.6 × (v_上一tick + 0.15)}，解出来 {@code v = 0.15 × 0.6 / (1 − 0.6) = 0.225}。
	 * 每 tick 再补一项 {@code 0.15 × (a − 1)} 之后，稳态速度变成 {@code 0.225 × a}——
	 * 所以 a = 1 恰好等于原版最快、a = 0.5 是原版一半、a = 8 是 8 倍，线性可控。
	 * 反过来直接乘 motionY 会让"每 tick 衰减"也被乘进去，a &gt; 1.67 就指数发散。</p>
	 *
	 * <p><b>为什么按疾跑门控</b>：{@link GemArmorSetting#SPRINT_ONLY_BOOST} 打开时，这个倍率只在疾跑时生效，
	 * 平时（悬停、慢慢飘）保持原版手感——高倍率平时生效会让人觉得"没法精细控制高度"。</p>
	 *
	 * <p><b>为什么会返回 1 + (a − 1) × 0.2 这种怪值</b>：见 {@link #WEAKEN_FACTOR}。</p>
	 */
	private static double verticalAccel(EntityPlayer player, ItemStack boots)
	{
		double value = GemArmorSetting.VERTICAL_ACCEL.getValue(boots);

		if (value <= 0.0D)
			return 0.0D;

		if (GemArmorSetting.SPRINT_ONLY_BOOST.isEnabled(boots) && !player.isSprinting())
			return 0.0D;

		if (weakenedByWalk(player, boots))
			value = 1.0D + (value - 1.0D) * WEAKEN_FACTOR;

		return value;
	}

	/**
	 * 要不要按「走路」把倍率压回二成。
	 *
	 * <p>判据是"既没疾跑也没潜行"：潜行在飞行时是下降键（见 {@code onArmorTick} 里那个取负号的写法），
	 * 所以潜行同样属于"主动控制而非赶路"，压掉的话下降也会一起变肉。疾跑与潜行互斥，
	 * 两个 {@code !} 串起来就是"纯粹在走"。</p>
	 */
	private static boolean weakenedByWalk(EntityPlayer player, ItemStack boots)
	{
		return GemArmorSetting.WALK_WEAKEN_BOOTS.isEnabled(boots)
			&& !player.isSprinting() && !player.isSneaking();
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void addInformation(ItemStack stack, EntityPlayer player, List<String> tooltips, boolean unused)
	{
		//tooltips.add(StatCollector.translateToLocal("pe.gem.feet.lorename"));
		final boolean step = canStep(stack);
		final EnumChatFormatting e = step ? EnumChatFormatting.GREEN : EnumChatFormatting.RED;
		final String s = step ? "pe.gem.enabled" : "pe.gem.disabled";
		tooltips.add(StatCollector.translateToLocal("pe.gem.setting.step_assist") + ": "
			+ e + StatCollector.translateToLocal(s));

		// 两档速度都是物品 NBT 上的档位，界面里调
		tooltips.add(String.format(StatCollector.translateToLocal("pe.gem.config.prompt"),
			ClientKeyHelper.getKeyName(PEKeybind.ARMOR_CONFIG)));
		tooltips.add(StatCollector.translateToLocal("pe.gem.config.speed_tooltip") + " "
			+ String.format(Locale.ROOT, "x%.2f", GemArmorSetting.MOVE_SPEED.getValue(stack))
			+ " / " + String.format(Locale.ROOT, "x%.2f", GemArmorSetting.FLY_SPEED.getValue(stack))
			+ " / " + String.format(Locale.ROOT, "x%.2f", GemArmorSetting.JUMP_BOOST.getValue(stack)));
	}

	private boolean canStep(ItemStack stack) {
		return GemArmorSetting.STEP_ASSIST.isEnabled(stack);
	}

	// 移速不在这里做。1.7.10 的 FOV 乘数是 (movementSpeed 属性值 / capabilities.walkSpeed + 1) / 2
	// （EntityPlayerSP#getFOVMultiplier:322），所以任何"加大 movementSpeed 属性"的写法都会把视角一起拉宽/压窄。
	// 现在改由 PlayerChecks 每 tick 把档位写进 capabilities.walkSpeed：EntityPlayer.onLivingUpdate:613-618
	// 在服务端把属性基值同步写成 walkSpeed，稳态下属性值相对 walkSpeed 的比值只剩修饰符（疾跑等）那一份，
	// 而 setAIMoveSpeed 拿到的属性值照旧变大，移速正常生效。

	// FOV 的瞬态不在这里修，也修不了：walkSpeed 由 S39 立即到达客户端（NetHandlerPlayClient:1573），
	// 属性基值却只在服务端写、客户端靠 S20 追赶 1~2 tick（NetHandlerPlayClient:1848-1856，:1849 先 removeAllModifiers）
	// ⇒ 换档瞬间必然先按错的比值采样一次，再在 EntityRenderer#updateFovModifierHand:457 的 0.5 平滑里逐 tick 回弹。
	// 这是两条同步通道的到达顺序问题，与本类 tick 打在哪个阶段无关。
	// 校正放在客户端的 FOVUpdateEvent 里（events/GemFeetFovHandler：把分母换成属性基值），
	// 稳态校正量恒为 1，疾跑广角（修饰符 +0.30 ⇒ 1.15 倍）等原版视野变化一律保留。

	@Override
	public boolean canProvideFlight(ItemStack stack, EntityPlayerMP player) {
		return player.getCurrentArmor(0) == stack;
	}

	@Override
	public boolean canAssistStep(ItemStack stack, EntityPlayerMP player) {
		return player.getCurrentArmor(0) == stack && canStep(stack);
	}
}
