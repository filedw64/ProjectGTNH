package moze_intel.projecte.integration.cofh;

import java.lang.reflect.Method;

import moze_intel.projecte.utils.PELogger;
import net.minecraft.item.ItemStack;

/**
 * RF（Redstone Flux）充电桥：把宝石头盔发的电灌进背包里所有"用电器"。
 *
 * <h2>为什么用反射，而不是 compileOnly 依赖</h2>
 * 整合包里的 {@code CoFHCore-3.1.4} 是开发期（反混淆）构建的 jar，它的 {@code cofh.api.energy.IEnergyContainerItem}
 * 描述符里直接写着 {@code net.minecraft.item.ItemStack}，当 {@code compileOnly} 依赖会和本工程的编译期名字对不上；
 * 换 {@code rfg.deobf} 又要多一条构建依赖。反射两头都能跑：接口缺席时整条链自动关闭，接口在场时按运行期真正的
 * 类去解析方法，不需要重新混淆。
 *
 * <h2>只认 RF</h2>
 * 这里只碰 {@code cofh.api.energy.IEnergyContainerItem}（Draconic Evolution 的装备/电容、EnderIO 的电容都是它）。
 * {@code ic2.api.item.IElectricItem}（EU）一律不管，这是需求里明确划掉的。
 */
public final class RfCharge
{
	/** {@code cofh.api.energy.IEnergyContainerItem}；CoFH 缺席时为 null。 */
	private static final Class<?> CONTAINER;
	private static final Method RECEIVE;
	private static final Method STORED;
	private static final Method MAX;

	static
	{
		Class<?> container = null;
		Method receive = null;
		Method stored = null;
		Method max = null;

		try
		{
			container = Class.forName("cofh.api.energy.IEnergyContainerItem");
			receive = container.getMethod("receiveEnergy", ItemStack.class, int.class, boolean.class);
			stored = container.getMethod("getEnergyStored", ItemStack.class);
			max = container.getMethod("getMaxEnergyStored", ItemStack.class);
		}
		catch (Throwable t)
		{
			// CoFH 不在场：整条充电链关闭，不抛、不刷屏
			container = null;
			PELogger.logInfo("[GemArmor] 未找到 cofh.api.energy.IEnergyContainerItem，头盔的 RF 充电功能关闭");
		}

		CONTAINER = container;
		RECEIVE = receive;
		STORED = stored;
		MAX = max;
	}

	private RfCharge() {}

	public static boolean available()
	{
		return CONTAINER != null;
	}

	/** 这件物品收不收 RF。 */
	public static boolean isRfItem(ItemStack stack)
	{
		return CONTAINER != null && stack != null && stack.getItem() != null && CONTAINER.isInstance(stack.getItem());
	}

	/** 还能装多少 RF；读不出来按 0 算，免得一发就是负数。 */
	public static int headroom(ItemStack stack)
	{
		if (!isRfItem(stack))
			return 0;

		try
		{
			final Object item = stack.getItem();
			final int max = (Integer) MAX.invoke(item, stack);
			final int stored = (Integer) STORED.invoke(item, stack);
			return Math.max(0, max - stored);
		}
		catch (Throwable t)
		{
			return 0;
		}
	}

	/** 灌电，返回真正进去了多少。 */
	public static int receive(ItemStack stack, int amount)
	{
		if (amount <= 0 || !isRfItem(stack))
			return 0;

		try
		{
			final int moved = (Integer) RECEIVE.invoke(stack.getItem(), stack, amount, false);
			return Math.max(0, moved);
		}
		catch (Throwable t)
		{
			return 0;
		}
	}
}
