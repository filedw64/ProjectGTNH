package moze_intel.projecte.events;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import moze_intel.projecte.gameObjs.ObjHandler;
import moze_intel.projecte.utils.ToolSetting;
import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerEvent;

/**
 * 红物质钉头锤「强制破坏」：把任意非技术方块压到 1.0s 挖穿。
 *
 * <h2>为什么不在 {@code RedStar.getDigSpeed} 里做</h2>
 * 那条路拿不到世界与坐标，只能 {@code block.getBlockHardness(null, 0, 0, 0)}，而 GT 的方块真的会用这个参数：
 * {@code BlockOresAbstract#getBlockHardness} 无条件 deref world（传 null 直接 NPE），
 * {@code BlockReinforced#getBlockHardness} 在 world == null 时返回 0.0F（于是强制速度恒小于原速，需求等于没实现）。
 *
 * <p>{@code PlayerEvent.BreakSpeed} 是 1.7.10 里唯一同时带着<b>真实世界</b>与<b>真实坐标</b>的挖掘入口：
 * 原版 {@code ForgeHooks.blockStrength} → {@code EntityPlayer#getBreakSpeed} → 发这个事件，
 * 所以 {@code event.entityPlayer.worldObj} 与 {@code event.x/y/z} 都是可以交给 {@code getBlockHardness} 的真值。</p>
 *
 * <h2>为什么用 max 而不是覆盖</h2>
 * {@code originalSpeed} 已经把效率附魔、药水、水下、悬空这些原版修正算进去了，直接取 max 就等于
 * "只把挖不动的方块提速到 1.0s，原本更快的方块一格都不许变慢"。1.5 × 硬度 配 canHarvestBlock 的 30 除数
 * 正好是 20 tick（{@code RedStar.canHarvestBlock} 在开关开时返回 true 提供这个除数与正常掉落）。</p>
 */
public class RedStarBreakSpeedHandler
{
	/** 20 tick 挖穿 = 每 tick 伤害 1/20，配 30 除数反解出来就是 1.5 × 硬度。 */
	private static final float FORCE_BREAK_SPEED_FACTOR = 1.5F;
	/** 硬度下限：0 硬度的方块（火把、草）用 0 会算出 0 速，给个下限保证它们也是瞬间掉。 */
	private static final float MIN_HARDNESS = 0.05F;

	@SubscribeEvent
	public void onBreakSpeed(PlayerEvent.BreakSpeed event)
	{
		final ItemStack held = event.entityPlayer.getCurrentEquippedItem();

		if (held == null || held.getItem() != ObjHandler.rmStar)
			return;

		// 精确挖掘要"慢而稳"，强制破坏在它开时失效
		if (!ToolSetting.STAR_FORCE_BREAK.isEnabled(held) || ToolSetting.STAR_PRECISION.isEnabled(held))
			return;

		final Block block = event.block;

		if (block == null)
			return;

		final float hardness = block.getBlockHardness(event.entityPlayer.worldObj, event.x, event.y, event.z);

		// 硬度 < 0 是技术方块（基岩、传送门块一类），强制破坏也不碰
		if (hardness < 0.0F)
			return;

		event.newSpeed = Math.max(event.originalSpeed, FORCE_BREAK_SPEED_FACTOR * Math.max(hardness, MIN_HARDNESS));
	}
}
