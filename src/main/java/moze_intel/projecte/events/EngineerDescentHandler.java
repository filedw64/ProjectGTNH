package moze_intel.projecte.events;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import moze_intel.projecte.utils.EngineerMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;

/**
 * 仅客户端：工程师模式的飞行控制，两件事共用一条 ClientTickEvent 状态机。
 *
 * <h2>潜行悬停（工程师模式 4/5）</h2>
 * 飞行中按住 Shift 不下降。判定本身在 {@link EngineerMode#shouldBlockSneakDescent}（飞行 + 潜行 + 模式开 +
 * 未解锁下降）；真正把玩家"钉"住的是 {@code END} 阶段的位置锚定：{@code START} 记下当 tick 的 {@code posY}，
 * 移动逻辑跑完后再按回原高度。
 *
 * <p><b>为什么是位置锚定，而不是把 {@code motionY} 钳成 0。</b>上一版用 mixin 在原版
 * {@code EntityPlayer.moveEntityWithHeading} 的 {@code HEAD} 把 {@code motionY} 归零，效果依赖"归零那一刻
 * 正好早于 {@code EntityLivingBase.moveEntityWithHeading} 里的 {@code moveEntity} 调用"，任何一处顺序变化
 * （或原版方法的 MCP 名在生产环境重映射不上导致注入静默失效）都会让下降照样发生。位置锚定不问下降来自哪里——
 * 原版飞行潜行每 tick 的 -0.15、重力、别的模组塞进来的 motionY、碰撞回弹——跑完这一 tick 直接把高度放回去，
 * 只依赖本模组自己的代码和客户端自己的玩家实体，没有需要重映射的原版方法。</p>
 *
 * <p>锚定只在这一 tick 结束时 {@link EngineerMode#shouldBlockSneakDescent} 仍为真才生效，所以落地（原版会把
 * {@code isFlying} 清掉）、双击 Shift 解锁下降、关掉工程师模式这三种情况都会自然放行，不需要额外判断。</p>
 *
 * <h2>保持飞行（工程师模式 5/5）</h2>
 * 模式开启时，落地被原版取消的飞行在下一个 tick {@code START} 恢复。{@code START} 分支在玩家更新之前执行，
 * 所以恢复出来的 {@code isFlying} 会被这一 tick 的移动逻辑直接用上，而不是慢一 tick。
 *
 * <p>已知代价：站在地面且模式开、未潜行时，原版每 tick 取消飞行、我们每 tick 恢复，约 20 个/秒 C13 冗余包。</p>
 */
@SideOnly(Side.CLIENT)
public class EngineerDescentHandler
{
	private static final long DOUBLE_TAP_MS = 300L;

	private boolean locked;
	private boolean prevSneak;
	private long lastPressTime;

	/** 本 tick 的悬停锚点（{@code START} 记下，{@code END} 用来把高度放回去）。 */
	private double hoverY;
	private boolean hoverPending;

	public EngineerDescentHandler()
	{
		EngineerMode.setDescendLockedTest(this::isLocked);
	}

	@SubscribeEvent
	public void onClientTick(TickEvent.ClientTickEvent event)
	{
		if (event.phase != TickEvent.Phase.START)
			return;

		Minecraft mc = Minecraft.getMinecraft();
		EntityPlayerSP player = mc.thePlayer;

		// 退出世界：本机玩家不存在，立即复位
		if (player == null) {
			reset();
			return;
		}

		// 模式关闭或不再飞行：立即复位，避免状态残留到落地/关闭模式之后
		if (locked && (!player.capabilities.isFlying || !EngineerMode.isEnabled(player)))
			locked = false;

		boolean sneak = player.movementInput != null && player.movementInput.sneak;

		if (sneak && !prevSneak) {
			long now = Minecraft.getSystemTime();
			if (now - lastPressTime <= DOUBLE_TAP_MS && player.capabilities.isFlying && EngineerMode.isEnabled(player))
				locked = true;
			lastPressTime = now;
		}
		else if (!sneak && prevSneak) {
			// Shift 松开：立即复位（lastPressTime 保留，松开后的第二次按下仍算双击）
			locked = false;
		}

		// 保持飞行：落地后原版取消 isFlying，这里在玩家更新之前重新置位并同步服务端。
		// player 已是 EntityPlayerSP；sendPlayerAbilities 虚分派到 EntityClientPlayerMP 的实现（发 C13），
		// EntityPlayer 上的同名方法是空壳。
		EntityPlayerSP self = player;
		if (!self.isSneaking() && !self.capabilities.isFlying && self.capabilities.allowFlying && EngineerMode.isEnabled(self)) {
			self.capabilities.isFlying = true;
			self.sendPlayerAbilities();
		}

		prevSneak = sneak;
	}

	/**
	 * 悬停的两个阶段。挂 {@code PlayerTickEvent} 而不是 {@code ClientTickEvent}，因为 Forge 在
	 * {@code EntityPlayer.onUpdate} 的开头/结尾各发一次（{@code FMLCommonHandler.onPlayerPreTick/PostTick}），
	 * 而 {@code EntityClientPlayerMP.onUpdate} 是在 {@code super.onUpdate()} 返回之后才把 C03 位置包发出去的——
	 * 也就是说这里 {@code END} 阶段的锚定发生在位置包之前，服务端看到的高度和客户端一致，不会每 tick 抖一下。
	 */
	@SubscribeEvent
	public void onPlayerTick(TickEvent.PlayerTickEvent event)
	{
		EntityPlayerSP self = Minecraft.getMinecraft().thePlayer;

		if (self == null || event.player != self)
			return;

		if (event.phase == TickEvent.Phase.START) {
			// 锚点本身不看潜行：movementInput 直到 EntityPlayerSP.onLivingUpdate 里才更新，比这里晚，
			// 第一次按下 Shift 的那一 tick 在这里 sneak 还是 false。所以要按"飞行 + 工程师模式"无条件记高度，
			// 是否真正钉住留到 END 用已经更新过的状态判断——否则单点 Shift 会漏掉一 tick，掉 -0.15×0.95。
			hoverPending = self.ridingEntity == null && self.capabilities.isFlying && EngineerMode.isEnabled(self);
			if (hoverPending)
				hoverY = self.posY;
			return;
		}

		applyHover(self);
	}

	/** 把这一 tick 的高度放回锚点，并清掉垂直速度与坠落距离。 */
	private void applyHover(EntityPlayerSP player)
	{
		if (!hoverPending)
			return;

		hoverPending = false;

		if (player.ridingEntity != null || !EngineerMode.shouldBlockSneakDescent(player))
			return;

		// setPosition 会连 boundingBox 一起按新高度重建，直接改 posY 会留下一个错位的碰撞箱
		if (player.posY != hoverY)
			player.setPosition(player.posX, hoverY, player.posZ);

		player.motionY = 0.0D;
		player.fallDistance = 0.0F;
	}

	public boolean isLocked(EntityPlayer player)
	{
		EntityPlayerSP self = Minecraft.getMinecraft().thePlayer;
		return locked && self != null && self == player;
	}

	private void reset()
	{
		locked = false;
		prevSneak = false;
		lastPressTime = 0L;
		hoverPending = false;
	}
}
