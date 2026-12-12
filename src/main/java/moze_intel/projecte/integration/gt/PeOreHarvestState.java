package moze_intel.projecte.integration.gt;

import java.util.ArrayList;

import net.minecraft.item.ItemStack;

/**
 * <b>世界线程内的临时状态：此刻是谁在挖矿、这一次要不要强制丝触。</b>
 *
 * <h2>为什么需要这个类</h2>
 * 掉落真正算数的位置是 {@code gregtech.common.blocks.TileEntityOres#getDrops(Block, int)}，
 * 而它拿不到"谁在挖"——玩家手里的工具在那条调用链上没有任何入口。本工程的 AOE 挖掘
 * （{@code WorldHelper.getBlockDrops}）与 GT 自己的单块挖掘（{@code BlockOres#harvestBlock}）
 * 都在世界线程上同步跑到那里，于是用一对静态栈把工具与丝触开关"挂"进那段代码：
 * 挖之前 {@link #push}，挖完 {@link #pop}，GT 侧的两个 mixin 在中间读 {@link #tool()} / {@link #forceSilk()}。
 *
 * <h2>线程与生命周期</h2>
 * <b>非线程安全</b>：Minecraft 的方块破坏与掉落结算都在服务端世界线程上串行发生，这对栈只服务于那一条线程。
 * 若将来出现异步/并行的挖掘路径，这里要改成 ThreadLocal 或干脆改传参。
 *
 * <p>{@link #push} 返回上一个工具，{@link #pop} 按它复原；丝触的上一值装不进 {@code ItemStack} 这个返回值里，
 * 所以与本帧的工具一起压在同一张栈上——{@link #pop} 退掉栈顶那一帧之后，{@link #tool()} 与 {@link #forceSilk()}
 * 读到的自然就是压入前的值，两个值一起复原，不会出现"工具回去了、丝触没回去"的错位。
 */
public final class PeOreHarvestState
{
	/**
	 * 嵌套上限。正常挖掘最多一层（{@code harvestBlock} → {@code getDrops}），这里留足余量只为兜住
	 * "目标方法抛异常、{@code @At("RETURN")} 上的 {@link #pop} 没跑到"留下的残留帧。
	 */
	private static final int PE$MAX_DEPTH = 8;

	private static final ArrayList<ItemStack> PE$TOOLS = new ArrayList<ItemStack>();
	private static final ArrayList<Boolean> PE$SILKS = new ArrayList<Boolean>();

	private PeOreHarvestState() {}

	/** 推入"当前正在用哪把工具挖矿"与"本次是否要强制丝触"，返回上一个 tool 供 {@link #pop} 复原。 */
	public static ItemStack push(ItemStack tool, boolean forceSilk)
	{
		if (PE$TOOLS.size() >= PE$MAX_DEPTH)
		{
			// 有帧没能弹掉（目标方法中途抛异常）。残留的 tool 会让此后所有掉落都被乘倍率，所以这里直接回到
			// "没有人在挖"：失效方向是"这一次不乘倍率"，而不是"全服掉落永久翻 4~16 倍"。
			PE$TOOLS.clear();
			PE$SILKS.clear();
		}

		final ItemStack previous = tool();
		PE$TOOLS.add(tool);
		PE$SILKS.add(Boolean.valueOf(forceSilk));
		return previous;
	}

	/**
	 * 按 {@link #push} 的返回值复原。
	 *
	 * <p>参数 {@code previous} 不参与运算：上一帧的工具与丝触本来就还在栈上，退掉栈顶即复原。
	 * 保留这个形参是为了让调用方（{@code WorldHelper}）的写法保持"取了就还回去"的自证性。
	 */
	public static void pop(ItemStack previous)
	{
		final int last = PE$TOOLS.size() - 1;
		if (last < 0)
		{
			return;
		}

		PE$TOOLS.remove(last);
		PE$SILKS.remove(last);
	}

	/** 当前工具；没有人在挖时为 null。 */
	public static ItemStack tool()
	{
		final int last = PE$TOOLS.size() - 1;
		return last < 0 ? null : PE$TOOLS.get(last);
	}

	/** 本次是否要求丝触。 */
	public static boolean forceSilk()
	{
		final int last = PE$SILKS.size() - 1;
		return last >= 0 && PE$SILKS.get(last).booleanValue();
	}
}
