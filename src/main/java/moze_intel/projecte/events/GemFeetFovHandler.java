package moze_intel.projecte.events;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.gameObjs.ObjHandler;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.IAttributeInstance;
import net.minecraft.item.ItemStack;
import net.minecraftforge.client.event.FOVUpdateEvent;

/**
 * 穿宝石靴子走动时，抹掉「行走速度已改、属性基值还没跟上」这个窗口造成的 FOV 闪跳。
 *
 * <h2>1. 成因：公式的分母先到、分子后到</h2>
 * 原版 FOV 乘数只有一条公式（{@code EntityPlayerSP#getFOVMultiplier}，:322）：
 * <pre>
 *   f *= (movementSpeed 属性值 / capabilities.getWalkSpeed() + 1) / 2;
 * </pre>
 * 这两个量走两条<b>不同延迟</b>的同步通道：
 * <ul>
 *   <li>{@code walkSpeed}：服务端 {@code EntityPlayerMP#sendPlayerAbilities()} 走 S39 立即同步，
 *       客户端落点 {@code NetHandlerPlayClient.java:1573}（{@code setPlayerWalkSpeed}）；</li>
 *   <li>属性<b>基值</b>：只在<b>服务端</b> {@code EntityPlayer#onLivingUpdate()}（:613-618）里写成
 *       {@code capabilities.getWalkSpeed()}，那一段被 {@code if (!worldObj.isRemote)} 包着
 *       ⇒ 客户端只能靠 S20 追赶（{@code NetHandlerPlayClient.java:1848-1856}，其中 :1849 先
 *       {@code removeAllModifiers()} 再逐条重放），比 S39 晚 1~2 tick。</li>
 * </ul>
 * 于是换档/起停疾跑的瞬间必然出现「分母已是新值、分子还是旧值」的窗口：FOV 先按错的比值被采样一次。
 *
 * <p>而且这一次错采样会被记住：{@code EntityRenderer#updateFovModifierHand}（:445-468）每 tick 先取乘数
 * （:450），再 {@code fovModifierHand += (fovModifierTemp - fovModifierHand) * 0.5F}（:457），
 * 最后钳位 {@code [0.1, 1.5]}（:459-467）；帧与帧之间只是用 {@code partialTicks} 在两个 tick 采样间插值。
 * 所以表现是「猛跳一下，然后每 tick 减半回弹」，不是一帧的毛刺。</p>
 *
 * <h2>2. 为什么这样修</h2>
 * <ul>
 *   <li><b>不锁成 1</b>：疾跑广角来自 {@code movementSpeed} 上的 op2（乘法）修饰符 +0.30
 *       （{@code EntityLivingBase.java:57} 定义，:1450-1457 施加），稳态下它让
 *       {@code (属性值/基值 + 1)/2 = (1.3 + 1)/2 = 1.15} —— 这正是<b>要保留</b>的原版疾跑广角。锁 1 会把它一起抹掉，
 *       同段的飞行 ×1.1 与拉弓缩小视野也会被一起削掉。本条 bug 只要求「分母用对」，不要求「比值恒为 1」。</li>
 *   <li><b>把分母换成属性基值</b>：基值就是<b>那个本应等于 walkSpeed 的量</b>（服务端每 tick 做的正是
 *       {@code setBaseValue(walkSpeed)}）。两者的差只出现在追赶窗口里，那正是这条 bug 本身；
 *       换成基值后比值变成「属性值相对基值放大了多少」，于是疾跑、速度药水、靴子自身档位等
 *       <b>所有</b>修饰符天然全部保留，不需要逐条枚举。稳态下 {@code 基值 == walkSpeed} ⇒
 *       校正系数 {@code (值/基值)/(值/walkSpeed)} 恒为 1 ⇒ <b>零副作用</b>。
 *       （校正只是换分母，不依赖属性值的具体构成：{@code computeValue} 里 op0 加法 / op1 总乘 /
 *       op2 乘法三段都可能参与，公式里并不需要化简成 {@code 基值 × ∏modifier}。）</li>
 *   <li><b>放在 {@code FOVUpdateEvent} 这一层</b>：它由 {@code EntityPlayerSP#getFOVMultiplier} 末尾的
 *       {@code ForgeHooksClient#getOffsetFOV} 构造并 post 到 {@code MinecraftForge.EVENT_BUS}，
 *       随后把 {@code event.newfov} 原样返回（对 forge 1.7.10-10.13.4.1614 的 {@code ForgeHooksClient}
 *       字节码核过：{@code new FOVUpdateEvent} → {@code EventBus.post} → {@code getfield newfov} → {@code freturn}）。
 *       位置正好在 {@code updateFovModifierHand} 取完乘数（:450）之后、0.5 平滑（:457）与钳位（:459）之前
 *       —— 也就是<b>误差进入平滑器之前的最后一层</b>：修在这里是修源头，不是在末端补锅。</li>
 *   <li><b>乘上去，而不是重算覆盖</b>：本类要做的事只是把原版用的 {@code actual} 换成 {@code intended}，
 *       即 {@code f = f_other * actual} 要变成 {@code f_other * intended} ⇒ 正确值 = {@code f * intended / actual}，
 *       是一个<b>纯乘性误差因子</b>。所以乘在 {@code event.newfov} 上：别人的 FOV 调整原样保留，
 *       我们只把自己的误差因子施加一次。若拿 {@code event.fov} 重算再覆盖 {@code newfov}，
 *       任何在同一个事件上改过 {@code newfov} 的模组（视野缩放、冲刺、OptiFine 系补丁等）的效果都会被整体丢弃。
 *       超限巡航在世界相机投影时读取最终角度，其中已包含本事件的校正。</li>
 *   <li><b>{@code EventPriority.LOWEST}</b>：FML 的排序是 {@code HIGHEST} 最先、{@code LOWEST} 最后
 *       （{@code EventPriority.java:9-13}：{@code HIGHEST, //First to execute … LOWEST //Last to execute}）。
 *       本类做的是<b>最终误差修正</b>，取最后执行 ⇒ 作用在别人都改完之后的最终值上；
 *       配合上面的乘性组合，与其它处理器的先后顺序无关。</li>
 * </ul>
 *
 * <p><b>为什么不再用 mixin</b>：原来那条客户端 mixin（锁死 FOV 的那条，已在本轮删除）目标是原版类
 * {@code EntityPlayerSP}，判定落在 {@code AEMixinPlugin#shouldApplyMixin} 的兜底分支
 * （{@code AEMixinPlugin.java:160}：{@code getResource(target.replace('.', '/') + ".class") != null}）。
 * 而 {@code target} 由 {@code MixinInfo$DeclaredTarget.of} 对类字面量直接取
 * {@code ((Type) target).getClassName()}（不经 refmap），因此恒为 MCP 名
 * {@code net.minecraft.client.entity.EntityPlayerSP}；生产 classpath 上不存在这个资源名
 * （审计口径：扫 298 个 jar 命中 0）⇒ 兜底答 false ⇒ 该 mixin 的唯一 target 被移除 ⇒ 整条静默不应用。
 * 本条改用纯 Forge 事件后不经过那层门卫，客户端一定收得到。</p>
 *
 * <p>判据用 {@code boots.getItem() != ObjHandler.gemFeet} 而不是 {@code instanceof GemFeet}：
 * 与服务端权威判据（{@code PlayerChecks#updateGemBootsSpeed}）保持一致——两者当前等价，
 * 但一旦出现 {@code GemFeet} 子类就会分岔。</p>
 */
@SideOnly(Side.CLIENT)
public final class GemFeetFovHandler
{
	/**
	 * {@link EventPriority#LOWEST}：FML 里 {@code HIGHEST} 最先执行、{@code LOWEST} 最后执行
	 * （{@code EventPriority.java:9-13}）。本类是<b>最终误差修正</b>，要作用在别人都改完之后的
	 * {@code event.newfov} 上；而校正本身是纯乘性因子（{@code intended / actual}），
	 * 所以它与其它处理器谁先谁后都不受影响，取最后执行只是让语义与「最终修正」一致。
	 */
	@SubscribeEvent(priority = EventPriority.LOWEST)
	public void onFovUpdate(FOVUpdateEvent event)
	{
		final EntityPlayerSP player = event.entity;
		if (player == null)
			return;

		// 判据与服务端一致（PlayerChecks#updateGemBootsSpeed 用的就是 getItem() == ObjHandler.gemFeet）
		final ItemStack boots = player.getCurrentArmor(0);
		if (boots == null || boots.getItem() != ObjHandler.gemFeet)
			return;

		final float walkSpeed = player.capabilities.getWalkSpeed();
		// walkSpeed 非正 / 异常时交回原版：原版只在 == 0.0F 或乘数 NaN/Inf 时兜成 1.0F（getFOVMultiplier:324-327），
		// 这种状态下没有「基值追上 walkSpeed」这回事，插一脚只会更错
		if (!(walkSpeed > 0.0F))
			return;

		final IAttributeInstance attr = player.getEntityAttribute(SharedMonsterAttributes.movementSpeed);
		final double value = attr.getAttributeValue();
		final double base = attr.getBaseValue();
		if (!(base > 0.0D))
			return;

		// 原版实际用的乘数（分母是已由 S39 同步过来的 walkSpeed）
		final double actual = (value / (double) walkSpeed + 1.0D) / 2.0D;
		// 本该用的乘数（分母是「本应等于 walkSpeed」的基值）；稳态下两者相等，校正量为 1
		final double intended = (value / base + 1.0D) / 2.0D;

		if (!(actual > 0.0D) || Double.isNaN(actual) || Double.isInfinite(actual))
			return;
		if (Double.isNaN(intended) || Double.isInfinite(intended))
			return;

		// 纯乘性误差因子：原版用的是 actual，正确值该用 intended ⇒ 系数 = intended / actual。
		// 乘在 newfov 上、不拿 event.fov 重算覆盖 —— 别人在同一个事件里做过的 FOV 调整必须原样保留
		final double ratio = intended / actual;
		if (Double.isNaN(ratio) || Double.isInfinite(ratio))
			return;

		final float corrected = (float) ((double) event.newfov * ratio);
		if (Float.isNaN(corrected) || Float.isInfinite(corrected))
			return;

		event.newfov = corrected;
	}
}
